package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Full-featured, non-blocking PlaceholderAPI expansion for GameCraft ({@code %gamecraft_*%}).
 * Supports both online and offline players ({@link #onRequest(OfflinePlayer, String)}), cached per-game
 * stats, top-10 leaderboards (for holograms/scoreboards/DiscordSRV), Multiverse world info, and ViaVersion labels.
 */
public final class PlaceholderIntegration extends PlaceholderExpansion {
    private static final long CACHE_TTL_MS = 15_000L;
    private static final int MAX_STATS_CACHE_ENTRIES = 1000;
    private static final Set<String> BUILTIN_GAME_KEYS = Set.of(
            "overall", "chess", "checkers", "ludo", "chinese-checkers", "monopoly", "sudoku", "uno", "solitaire", "blackjack", "roulette");

    private record CachedStats(ProfileStatsStore.PlayerGameStats stats, long fetchedAt) { }
    private record CachedBoard(List<ProfileStatsStore.PlayerGameStats> rows, long fetchedAt) { }

    private final GameCraftPlugin plugin;
    private final Map<String, CachedStats> statsCache = new ConcurrentHashMap<>();
    private final Map<String, CachedBoard> leaderboardCache = new ConcurrentHashMap<>();

    public PlaceholderIntegration(GameCraftPlugin plugin) {
        this.plugin = plugin;
    }

    @Override public String getIdentifier() { return "gamecraft"; }
    @Override public String getAuthor() { return String.join(",", plugin.getPluginMeta().getAuthors()); }
    @Override public String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer offlinePlayer, String params) {
        if (params == null || params.isBlank()) return "";
        String key = params.toLowerCase(Locale.ROOT).trim();

        // 1. Server-wide & leaderboard placeholders (do not require a player)
        if (key.startsWith("top_")) {
            return resolveTopPlaceholder(key.substring("top_".length()));
        }
        switch (key) {
            case "modules_loaded" -> { return Integer.toString(plugin.moduleManager().loadedModules().size()); }
            case "ai_enabled" -> { return Boolean.toString(plugin.aiService().isEnabled()); }
            case "active_games" -> { return Integer.toString(plugin.services().sessions().getActiveSessions().size()); }
            case "network_games" -> {
                return Integer.toString(plugin.proxyService() == null
                        ? plugin.services().sessions().getActiveSessions().size()
                        : plugin.proxyService().networkActiveGames());
            }
            default -> { }
        }

        if (offlinePlayer == null) return "";
        UUID playerId = offlinePlayer.getUniqueId();
        String playerName = offlinePlayer.getName() != null ? offlinePlayer.getName() : "Player";
        Player online = offlinePlayer.getPlayer();

        // 2. Player identity, flag, mode, world, & client version placeholders
        switch (key) {
            case "flag", "country_code" -> {
                return plugin.flagService() == null ? CountryCatalog.EARTH
                        : plugin.flagService().resolveCountryCode(playerId, playerName);
            }
            case "flag_glyph" -> {
                String code = plugin.flagService() == null ? CountryCatalog.EARTH
                        : plugin.flagService().resolveCountryCode(playerId, playerName);
                return CountryCatalog.glyph(code);
            }
            case "flag_emoji" -> {
                String code = plugin.flagService() == null ? CountryCatalog.EARTH
                        : plugin.flagService().resolveCountryCode(playerId, playerName);
                return CountryCatalog.emoji(code);
            }
            case "country" -> {
                String code = plugin.flagService() == null ? CountryCatalog.EARTH
                        : plugin.flagService().resolveCountryCode(playerId, playerName);
                return CountryCatalog.displayName(code);
            }
            case "mode" -> {
                if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId)) return "Bedrock 3D";
                if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) return "Legacy Chat";
                return plugin.boardService() != null && plugin.boardService().uses2DMode(playerId) ? "2D" : "3D";
            }
            case "in_game" -> {
                return Boolean.toString(activeSession(playerId) != null);
            }
            case "current_game" -> {
                GameSession s = activeSession(playerId);
                return s == null ? "none" : s.moduleId();
            }
            case "in_match_chat" -> {
                return Boolean.toString(plugin.matchChatService() != null && plugin.matchChatService().isInMatchChat(playerId));
            }
            case "player_sitting" -> {
                return Boolean.toString(online != null && online.getVehicle() != null
                        && plugin.furniture() != null && plugin.furniture().isGameCraftSeat(online.getVehicle()));
            }
            case "bedrock_player" -> {
                return Boolean.toString(plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId));
            }
            case "client_version" -> {
                return plugin.viaVersion() != null ? plugin.viaVersion().clientVersionLabel(playerId) : "Native";
            }
            case "client_protocol" -> {
                int proto = plugin.viaVersion() != null ? plugin.viaVersion().playerProtocol(playerId) : -1;
                return proto < 0 ? "native" : Integer.toString(proto);
            }
            case "world_allowed" -> {
                if (online == null || plugin.worldService() == null) return "true";
                return Boolean.toString(plugin.worldService().checkPlayerWorld(online, null).allowed());
            }
            case "world_alias" -> {
                if (online == null) return "";
                return plugin.worldService() != null ? plugin.worldService().worldAlias(online.getWorld()) : online.getWorld().getName();
            }
            case "luckperms_group" -> {
                return plugin.luckPerms() != null ? plugin.luckPerms().primaryGroup(playerId) : "";
            }
            default -> { }
        }

        // 3. Per-player overall & per-game stats: elo, wins, losses, draws, games, winrate, streak, best_streak
        return resolveStatsPlaceholder(playerId, key);
    }

    private String resolveStatsPlaceholder(UUID playerId, String key) {
        String metric;
        String game = "overall";
        if (key.equals("best_streak")) {
            metric = "best_streak";
        } else if (key.startsWith("best_streak_")) {
            metric = "best_streak";
            game = key.substring("best_streak_".length());
            if (game.isEmpty()) return "";
        } else {
            int sep = key.indexOf('_');
            if (sep > 0) {
                metric = key.substring(0, sep);
                game = key.substring(sep + 1);
                if (game.isEmpty()) return "";
            } else {
                metric = key;
            }
        }
        if (!List.of("elo", "wins", "losses", "draws", "games", "winrate", "streak", "best_streak").contains(metric)) {
            return "";
        }
        if (!isKnownGameKey(game)) {
            return "";
        }
        ProfileStatsStore.PlayerGameStats stats = getCachedPlayerStats(playerId, game);
        if (stats == null) {
            return switch (metric) {
                case "elo" -> "1000";
                case "winrate" -> "0.0%";
                default -> "0";
            };
        }
        return switch (metric) {
            case "elo" -> Integer.toString(stats.eloRating());
            case "wins" -> Integer.toString(stats.wins());
            case "losses" -> Integer.toString(stats.losses());
            case "draws" -> Integer.toString(stats.draws());
            case "games" -> Integer.toString(stats.gamesPlayed());
            case "winrate" -> String.format(Locale.ROOT, "%.1f%%", stats.winRatePercent());
            case "streak" -> Integer.toString(stats.winStreak());
            case "best_streak" -> Integer.toString(stats.bestStreak());
            default -> "";
        };
    }

    /**
     * Parses {@code <game>_<rank>_<field>}, e.g. {@code chess_1_name}, {@code overall_3_elo}, {@code chinese-checkers_1_wins}.
     */
    private String resolveTopPlaceholder(String tail) {
        // Parse from the right so hyphenated games like chinese-checkers work cleanly
        String field;
        String beforeField;
        if (tail.endsWith("_flag_emoji")) {
            field = "flag_emoji";
            beforeField = tail.substring(0, tail.length() - "_flag_emoji".length());
        } else if (tail.endsWith("_best_streak")) {
            field = "best_streak";
            beforeField = tail.substring(0, tail.length() - "_best_streak".length());
        } else {
            int lastSep = tail.lastIndexOf('_');
            if (lastSep <= 0 || lastSep + 1 >= tail.length()) return "";
            field = tail.substring(lastSep + 1);
            beforeField = tail.substring(0, lastSep);
        }
        int rankSep = beforeField.lastIndexOf('_');
        if (rankSep <= 0 || rankSep + 1 >= beforeField.length()) return "";
        String gameId = beforeField.substring(0, rankSep);
        if (!isKnownGameKey(gameId)) return "";
        int rank;
        try {
            rank = Integer.parseInt(beforeField.substring(rankSep + 1));
        } catch (NumberFormatException ignored) {
            return "";
        }
        if (rank < 1 || rank > 10) return "";

        List<ProfileStatsStore.PlayerGameStats> rows = getCachedLeaderboard(gameId);
        if (rank > rows.size()) return "---";
        ProfileStatsStore.PlayerGameStats row = rows.get(rank - 1);
        return switch (field) {
            case "name" -> row.playerName();
            case "elo" -> Integer.toString(row.eloRating());
            case "wins" -> Integer.toString(row.wins());
            case "losses" -> Integer.toString(row.losses());
            case "draws" -> Integer.toString(row.draws());
            case "winrate" -> String.format(Locale.ROOT, "%.1f%%", row.winRatePercent());
            case "streak" -> Integer.toString(row.winStreak());
            case "best_streak" -> Integer.toString(row.bestStreak());
            case "flag" -> CountryCatalog.glyph(row.countryCode());
            case "flag_emoji" -> CountryCatalog.emoji(row.countryCode());
            case "country" -> row.countryCode();
            default -> "";
        };
    }

    private boolean isKnownGameKey(String gameId) {
        if (gameId == null || gameId.isBlank()) return false;
        String norm = gameId.toLowerCase(Locale.ROOT);
        if (BUILTIN_GAME_KEYS.contains(norm)) return true;
        if (plugin.moduleManager() != null) {
            return plugin.moduleManager().getModule(norm).isPresent()
                    || plugin.moduleManager().enabledIds().contains(norm);
        }
        return false;
    }

    private ProfileStatsStore.PlayerGameStats getCachedPlayerStats(UUID playerId, String gameId) {
        String cacheKey = playerId + ":" + gameId;
        long now = System.currentTimeMillis();
        if (statsCache.size() > MAX_STATS_CACHE_ENTRIES) {
            statsCache.entrySet().removeIf(e -> now - e.getValue().fetchedAt() > CACHE_TTL_MS * 4);
            if (statsCache.size() > MAX_STATS_CACHE_ENTRIES * 2) {
                statsCache.clear();
            }
        }
        CachedStats existing = statsCache.get(cacheKey);
        if (existing == null || now - existing.fetchedAt() > CACHE_TTL_MS) {
            statsCache.put(cacheKey, new CachedStats(existing != null ? existing.stats() : null, now));
            plugin.storage().loadPlayerStats(playerId, gameId).thenAccept(opt ->
                    statsCache.put(cacheKey, new CachedStats(opt.orElse(null), System.currentTimeMillis())));
        }
        return existing != null ? existing.stats() : null;
    }

    private List<ProfileStatsStore.PlayerGameStats> getCachedLeaderboard(String gameId) {
        String norm = gameId.toLowerCase(Locale.ROOT);
        if (!isKnownGameKey(norm)) return List.of();
        long now = System.currentTimeMillis();
        CachedBoard existing = leaderboardCache.get(norm);
        if (existing == null || now - existing.fetchedAt() > CACHE_TTL_MS) {
            leaderboardCache.put(norm, new CachedBoard(existing != null ? existing.rows() : List.of(), now));
            plugin.storage().loadLeaderboard(norm, ProfileStatsStore.LeaderboardSort.ELO, 10, 0)
                    .thenAccept(rows -> leaderboardCache.put(norm, new CachedBoard(rows, System.currentTimeMillis())));
        }
        return existing != null ? existing.rows() : List.of();
    }

    private GameSession activeSession(UUID playerId) {
        return plugin.services().sessions().getPlayerSession(playerId)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS)
                .orElse(null);
    }
}
