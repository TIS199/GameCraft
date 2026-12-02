package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.AdvancedPie;
import org.bstats.charts.SimplePie;
import org.bukkit.Bukkit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * GameCraft bStats 3.2.1 telemetry service (Plugin ID {@value #BSTATS_PLUGIN_ID}) with custom pie charts.
 * All chart labels match strict allowlists for spam-free aggregation on bstats.org.
 */
public final class BStatsMetricsService implements AutoCloseable {
    /** GameCraft's registered bStats project ID on bstats.org. */
    public static final int BSTATS_PLUGIN_ID = 35705;

    public static final String CHART_LOADED_GAMES = "loaded_games";
    public static final String CHART_MATCHES_BY_GAME = "matches_by_game";
    public static final String CHART_PLAYER_MODES = "player_modes";
    public static final String CHART_MATCH_TYPES = "match_types";
    public static final String CHART_INTEGRATIONS = "integrations";
    public static final String CHART_STORAGE_TYPE = "storage_type";
    public static final String CHART_GAMEPLAY_MODE = "gameplay_mode";
    public static final String CHART_PROXY_TYPE = "proxy_type";
    public static final String CHART_RESOURCE_PACK_SOURCE = "resource_pack_source";

    private final GameCraftPlugin plugin;
    private final Map<String, AtomicInteger> matchesByGame = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> playerModes = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> matchTypes = new ConcurrentHashMap<>();
    private Metrics metrics;

    public BStatsMetricsService(GameCraftPlugin plugin) {
        this.plugin = plugin;
        start();
    }

    private void start() {
        if (BSTATS_PLUGIN_ID <= 0) return;
        try {
            metrics = new Metrics(plugin, BSTATS_PLUGIN_ID);
            registerCharts(metrics);
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not initialize bStats metrics: " + exception.getMessage());
        }
    }

    private void registerCharts(Metrics m) {
        // 1. Loaded Game Modules (Advanced pie — max value 1)
        m.addCustomChart(new AdvancedPie(CHART_LOADED_GAMES, this::collectLoadedGames));

        // 2. Matches Played by Game (Advanced pie — drained each interval)
        m.addCustomChart(new AdvancedPie(CHART_MATCHES_BY_GAME, () -> drainCounters(matchesByGame)));

        // 3. Player Client Modes (Advanced pie — drained each interval)
        m.addCustomChart(new AdvancedPie(CHART_PLAYER_MODES, () -> drainCounters(playerModes)));

        // 4. Match Types (Advanced pie — drained each interval)
        m.addCustomChart(new AdvancedPie(CHART_MATCH_TYPES, () -> drainCounters(matchTypes)));

        // 5. Hooked Plugins (Advanced pie — max value 1)
        m.addCustomChart(new AdvancedPie(CHART_INTEGRATIONS, this::collectIntegrations));

        // 6. Storage Backend (Simple pie)
        m.addCustomChart(new SimplePie(CHART_STORAGE_TYPE, () ->
                (plugin.storage() != null && plugin.storage().isMariaDb()) ? "MariaDB" : "SQLite"));

        // 7. Gameplay Mode Config (Simple pie)
        m.addCustomChart(new SimplePie(CHART_GAMEPLAY_MODE, () -> classifyGameplayMode(
                plugin.getConfig().getBoolean("gameplay.enable-2d-mode", true),
                plugin.getConfig().getString("gameplay.default-modded-mode", "3d"))));

        // 8. Proxy Network Type (Simple pie)
        m.addCustomChart(new SimplePie(CHART_PROXY_TYPE, () -> classifyProxyType(
                plugin.getConfig().getString("proxy.type", "none"))));

        // 9. Resource Pack Source (Simple pie)
        m.addCustomChart(new SimplePie(CHART_RESOURCE_PACK_SOURCE, () -> classifyResourcePackSource(
                plugin.getConfig().getBoolean("resource-pack.enabled", true),
                plugin.getConfig().getString("resource-pack.source", "manifest"))));
    }

    /** Records a newly started match across the game, match-type, and participant client-mode pie charts. */
    public void recordMatchStarted(String moduleId, List<UUID> humanPlayers, boolean computerOpponent, int totalPlayers) {
        increment(matchesByGame, canonicalGameLabel(moduleId));
        increment(matchTypes, classifyMatchType(humanPlayers == null ? 0 : humanPlayers.size(), computerOpponent, totalPlayers));
        if (humanPlayers != null) {
            for (UUID playerId : humanPlayers) {
                increment(playerModes, resolvePlayerModeLabel(playerId));
            }
        }
    }

    private String resolvePlayerModeLabel(UUID playerId) {
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId)) {
            return "Bedrock (Geyser)";
        }
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) {
            return "Legacy Chat (Via)";
        }
        boolean modded = plugin.boardService() != null && plugin.boardService().isClientModReady(playerId);
        boolean is2D = plugin.boardService() != null && plugin.boardService().uses2DMode(playerId);
        if (modded) {
            return is2D ? "2D Mode (Modded)" : "3D Client Mod";
        }
        return "2D Dialog (Vanilla)";
    }

    private Map<String, Integer> collectLoadedGames() {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (plugin.moduleManager() != null) {
            for (GameModule module : plugin.moduleManager().loadedModules()) {
                map.put(canonicalGameLabel(module.descriptor().id()), 1);
            }
        }
        return map;
    }

    private Map<String, Integer> collectIntegrations() {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) map.put("PlaceholderAPI", 1);
        if (plugin.luckPerms() != null && plugin.luckPerms().isHooked()) map.put("LuckPerms", 1);
        if (plugin.viaVersion() != null) {
            if (plugin.viaVersion().isViaVersionPresent()) map.put("ViaVersion", 1);
            if (plugin.viaVersion().isViaBackwardsPresent()) map.put("ViaBackwards", 1);
            if (plugin.viaVersion().isViaRewindPresent()) map.put("ViaRewind", 1);
        }
        if (plugin.worldService() != null && plugin.worldService().isMultiverseHooked()) map.put("Multiverse-Core", 1);
        if (plugin.discordSrv() != null && plugin.discordSrv().isHooked()) map.put("DiscordSRV", 1);
        if (plugin.behaviorGuard() != null && plugin.behaviorGuard().isWorldGuardPresent()) map.put("WorldGuard", 1);
        if (plugin.matchChatService() != null && plugin.matchChatService().isVentureChatHooked()) map.put("VentureChat", 1);
        if (plugin.flagService() != null && plugin.flagService().isBetterChatInstalled()) map.put("BetterChat", 1);
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isEnabled()
                && (Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot")
                || Bukkit.getPluginManager().isPluginEnabled("floodgate"))) {
            map.put("Geyser / Floodgate", 1);
        }
        if (map.isEmpty()) map.put("Standalone", 1);
        return map;
    }

    static void increment(Map<String, AtomicInteger> counters, String key) {
        if (key == null || key.isBlank()) return;
        counters.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
    }

    static Map<String, Integer> drainCounters(Map<String, AtomicInteger> counters) {
        Map<String, Integer> snapshot = new LinkedHashMap<>();
        counters.forEach((key, counter) -> {
            int val = counter.getAndSet(0);
            if (val > 0) snapshot.put(key, val);
        });
        return snapshot;
    }

    public static String canonicalGameLabel(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) return "Other";
        return switch (moduleId.trim().toLowerCase(Locale.ROOT)) {
            case "chess" -> "Chess";
            case "checkers" -> "Checkers";
            case "ludo" -> "Ludo";
            case "chinese-checkers" -> "Chinese Checkers";
            case "monopoly" -> "Monopoly";
            case "uno" -> "UNO";
            case "solitaire" -> "Solitaire";
            case "sudoku" -> "Sudoku";
            case "blackjack" -> "Blackjack";
            case "roulette" -> "Roulette";
            default -> "Other";
        };
    }

    public static String classifyMatchType(int humanCount, boolean computerOpponent, int totalPlayers) {
        if (computerOpponent) return "vs Computer";
        if (humanCount >= 2 || totalPlayers >= 2) return "Multiplayer (PvP)";
        return "Solo";
    }

    public static String classifyGameplayMode(boolean enable2D, String defaultModdedMode) {
        if (!enable2D) return "3D Only";
        return "2d".equalsIgnoreCase(defaultModdedMode == null ? "" : defaultModdedMode.trim())
                ? "2D + 3D (Default 2D)"
                : "2D + 3D (Default 3D)";
    }

    public static String classifyProxyType(String proxyTypeRaw) {
        String norm = proxyTypeRaw == null ? "" : proxyTypeRaw.trim().toLowerCase(Locale.ROOT);
        return switch (norm) {
            case "velocity" -> "Velocity";
            case "bungeecord", "bungee", "waterfall" -> "BungeeCord";
            default -> "Standalone";
        };
    }

    public static String classifyResourcePackSource(boolean enabled, String sourceRaw) {
        if (!enabled) return "Disabled";
        String norm = sourceRaw == null ? "manifest" : sourceRaw.trim().toLowerCase(Locale.ROOT);
        return switch (norm) {
            case "disabled", "none" -> "Disabled";
            case "self-hosted", "selfhosted" -> "Self-Hosted";
            case "custom", "url" -> "Custom URL";
            default -> "Manifest XML";
        };
    }

    @Override
    public void close() {
        if (metrics != null) {
            try {
                metrics.shutdown();
            } catch (RuntimeException ignored) {
            } finally {
                metrics = null;
            }
        }
    }
}
