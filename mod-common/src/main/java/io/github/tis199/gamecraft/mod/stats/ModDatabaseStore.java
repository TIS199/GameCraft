package io.github.tis199.gamecraft.mod.stats;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Crash-safe atomic file-backed {@link ProfileStatsStore} for Fabric &amp; NeoForge servers
 * (and unit tests), storing profiles, flags, 2D/3D preferences, ELO ratings, leaderboards, and match history.
 */
public final class ModDatabaseStore implements ProfileStatsStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type SNAPSHOT_TYPE = new TypeToken<DbSnapshot>() { }.getType();

    private final Path dbFile;
    private final Executor io;
    private final Object writeLock = new Object();
    private final Map<UUID, PlayerProfile> profiles = new ConcurrentHashMap<>();
    private final Map<String, PlayerGameStats> stats = new ConcurrentHashMap<>(); // uuid + ":" + gameId
    private final List<MatchOutcome> history = new ArrayList<>();

    private record DbSnapshot(int schemaVersion, List<PlayerProfile> profiles, List<PlayerGameStats> stats, List<MatchOutcome> recentMatches) { }

    public ModDatabaseStore(Path configDir, Executor io) {
        this.dbFile = configDir.resolve("database").resolve("gamecraft-db.json");
        this.io = io;
        load();
    }

    private void load() {
        if (!Files.isRegularFile(dbFile)) return;
        try {
            DbSnapshot snap = GSON.fromJson(Files.readString(dbFile, StandardCharsets.UTF_8), SNAPSHOT_TYPE);
            if (snap == null) return;
            if (snap.profiles() != null) {
                for (PlayerProfile p : snap.profiles()) profiles.put(p.playerId(), p);
            }
            if (snap.stats() != null) {
                for (PlayerGameStats s : snap.stats()) stats.put(statKey(s.playerId(), s.gameId()), s);
            }
            if (snap.recentMatches() != null) {
                synchronized (history) { history.addAll(snap.recentMatches()); }
            }
        } catch (IOException | RuntimeException ignored) { }
    }

    private void saveSync() {
        synchronized (writeLock) {
            try {
                Files.createDirectories(dbFile.getParent());
                List<MatchOutcome> recent;
                synchronized (history) {
                    int from = Math.max(0, history.size() - 250);
                    recent = new ArrayList<>(history.subList(from, history.size()));
                }
                DbSnapshot snap = new DbSnapshot(2, new ArrayList<>(profiles.values()), new ArrayList<>(stats.values()), recent);
                Path tmp = dbFile.resolveSibling(dbFile.getFileName() + ".tmp");
                Files.writeString(tmp, GSON.toJson(snap), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, dbFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, dbFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ignored) { }
        }
    }

    public PlayerProfile getCachedProfile(UUID playerId, String fallbackName) {
        return profiles.computeIfAbsent(playerId, id -> new PlayerProfile(
                id, fallbackName == null ? "Player" : fallbackName, CountryCatalog.EARTH, false, RenderMode.AUTO, System.currentTimeMillis()));
    }

    public Optional<PlayerProfile> findPlayerByName(String playerName) {
        if (playerName == null || playerName.isBlank()) return Optional.empty();
        return profiles.values().stream()
                .filter(p -> p.playerName() != null && p.playerName().equalsIgnoreCase(playerName.trim()))
                .findFirst();
    }

    @Override
    public CompletionStage<PlayerProfile> loadOrCreateProfile(UUID playerId, String playerName) {
        return CompletableFuture.supplyAsync(() -> {
            String safeName = (playerName == null || playerName.isBlank()) ? "Player" : playerName.trim();
            PlayerProfile updated = profiles.compute(playerId, (id, existing) -> {
                if (existing == null) {
                    return new PlayerProfile(id, safeName, CountryCatalog.EARTH, false, RenderMode.AUTO, System.currentTimeMillis());
                }
                boolean incomingGeneric = "Player".equals(safeName);
                boolean existingReal = existing.playerName() != null && !existing.playerName().isBlank() && !"Player".equals(existing.playerName());
                if (incomingGeneric && existingReal) {
                    return existing;
                }
                if (!safeName.equals(existing.playerName())) {
                    return new PlayerProfile(id, safeName, existing.countryCode(), existing.countryChosen(), existing.renderMode(), System.currentTimeMillis());
                }
                return existing;
            });
            saveSync();
            return updated;
        }, io);
    }

    private static String pickPreferredName(String incoming, PlayerProfile existing) {
        String trimmed = incoming == null ? "" : incoming.trim();
        boolean existingReal = existing != null && existing.playerName() != null
                && !existing.playerName().isBlank() && !"Player".equals(existing.playerName());
        if (!trimmed.isEmpty() && (!"Player".equals(trimmed) || !existingReal)) {
            return trimmed;
        }
        return existingReal ? existing.playerName() : "Player";
    }

    @Override
    public CompletionStage<Void> updateCountry(UUID playerId, String playerName, String countryCode) {
        String norm = CountryCatalog.normalize(countryCode);
        profiles.compute(playerId, (id, existing) -> new PlayerProfile(
                id,
                pickPreferredName(playerName, existing),
                norm,
                true,
                existing != null ? existing.renderMode() : RenderMode.AUTO,
                System.currentTimeMillis()));
        for (Map.Entry<String, PlayerGameStats> e : stats.entrySet()) {
            if (e.getValue().playerId().equals(playerId)) {
                PlayerGameStats s = e.getValue();
                e.setValue(new PlayerGameStats(s.playerId(), s.playerName(), norm, s.gameId(),
                        s.wins(), s.losses(), s.draws(), s.gamesPlayed(), s.eloRating(), s.winStreak(), s.bestStreak(), s.lastPlayed()));
            }
        }
        return CompletableFuture.runAsync(this::saveSync, io);
    }

    @Override
    public CompletionStage<Void> updateRenderMode(UUID playerId, String playerName, RenderMode mode) {
        RenderMode safe = mode == null ? RenderMode.AUTO : mode;
        profiles.compute(playerId, (id, existing) -> new PlayerProfile(
                id,
                pickPreferredName(playerName, existing),
                existing != null ? existing.countryCode() : CountryCatalog.EARTH,
                existing != null && existing.countryChosen(),
                safe,
                System.currentTimeMillis()));
        return CompletableFuture.runAsync(this::saveSync, io);
    }

    @Override
    public CompletionStage<Void> recordMatch(MatchOutcome outcome) {
        return CompletableFuture.runAsync(() -> {
            if (outcome == null || outcome.humanPlayers() == null || outcome.humanPlayers().isEmpty()) return;
            String game = outcome.gameId().toLowerCase(Locale.ROOT);
            long now = outcome.finishedAt() > 0 ? outcome.finishedAt() : System.currentTimeMillis();

            // Compute ELO updates for 2+ human PvP matches
            Map<UUID, Integer> nextElos = new HashMap<>();
            if (outcome.pvp() && outcome.humanPlayers().size() >= 2) {
                Map<UUID, Integer> currentElos = new HashMap<>();
                for (UUID pid : outcome.humanPlayers()) {
                    PlayerGameStats cur = stats.get(statKey(pid, game));
                    currentElos.put(pid, cur != null ? cur.eloRating() : 1000);
                }
                int avgOpp = (int) Math.round(currentElos.values().stream().mapToInt(Integer::intValue).average().orElse(1000));
                for (UUID pid : outcome.humanPlayers()) {
                    int rating = currentElos.get(pid);
                    double score = outcome.winnerId() == null ? 0.5 : (pid.equals(outcome.winnerId()) ? 1.0 : 0.0);
                    int opp = outcome.humanPlayers().size() == 2
                            ? currentElos.entrySet().stream().filter(e -> !e.getKey().equals(pid)).mapToInt(Map.Entry::getValue).findFirst().orElse(1000)
                            : avgOpp;
                    nextElos.put(pid, ProfileStatsStore.computeElo(rating, opp, score)[0]);
                }
            }

            for (UUID pid : outcome.humanPlayers()) {
                PlayerProfile prof = profiles.get(pid);
                String name = prof != null ? prof.playerName() : "Player";
                String cc = prof != null ? prof.countryCode() : CountryCatalog.EARTH;
                boolean won = pid.equals(outcome.winnerId());
                boolean draw = outcome.winnerId() == null && (outcome.winnerName() == null || outcome.winnerName().isBlank());
                stats.compute(statKey(pid, game), (k, prev) -> {
                    int wins = (prev != null ? prev.wins() : 0) + (won ? 1 : 0);
                    int draws = (prev != null ? prev.draws() : 0) + (draw ? 1 : 0);
                    int losses = (prev != null ? prev.losses() : 0) + (!won && !draw ? 1 : 0);
                    int played = (prev != null ? prev.gamesPlayed() : 0) + 1;
                    int streak = won ? ((prev != null ? prev.winStreak() : 0) + 1) : 0;
                    int best = Math.max(prev != null ? prev.bestStreak() : 0, streak);
                    int elo = nextElos.getOrDefault(pid, prev != null ? prev.eloRating() : 1000);
                    return new PlayerGameStats(pid, name, cc, game, wins, losses, draws, played, elo, streak, best, now);
                });
            }
            synchronized (history) {
                history.add(outcome);
            }
            saveSync();
        }, io);
    }

    @Override
    public CompletionStage<Optional<PlayerGameStats>> loadPlayerStats(UUID playerId, String gameId) {
        return CompletableFuture.supplyAsync(() -> {
            if ("overall".equalsIgnoreCase(gameId)) {
                return aggregatePlayer(playerId);
            }
            return Optional.ofNullable(stats.get(statKey(playerId, gameId.toLowerCase(Locale.ROOT))));
        }, io);
    }

    @Override
    public CompletionStage<List<PlayerGameStats>> loadAllPlayerStats(UUID playerId) {
        return CompletableFuture.supplyAsync(() -> stats.values().stream()
                .filter(s -> s.playerId().equals(playerId))
                .sorted(Comparator.comparingInt(PlayerGameStats::wins).reversed())
                .toList(), io);
    }

    @Override
    public CompletionStage<List<PlayerGameStats>> loadLeaderboard(String gameId, LeaderboardSort sort, int limit, int offset) {
        return CompletableFuture.supplyAsync(() -> {
            List<PlayerGameStats> rows;
            if (gameId == null || gameId.isBlank() || "overall".equalsIgnoreCase(gameId)) {
                Map<UUID, List<PlayerGameStats>> byPlayer = new HashMap<>();
                for (PlayerGameStats s : stats.values()) {
                    byPlayer.computeIfAbsent(s.playerId(), k -> new ArrayList<>()).add(s);
                }
                rows = new ArrayList<>();
                for (UUID pid : byPlayer.keySet()) {
                    aggregatePlayer(pid).ifPresent(rows::add);
                }
            } else {
                String g = gameId.toLowerCase(Locale.ROOT);
                rows = stats.values().stream().filter(s -> s.gameId().equals(g)).collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
            }
            Comparator<PlayerGameStats> byEloDesc = Comparator.comparingInt(PlayerGameStats::eloRating).reversed();
            Comparator<PlayerGameStats> byWinsDesc = Comparator.comparingInt(PlayerGameStats::wins).reversed();
            Comparator<PlayerGameStats> byWinRateDesc = Comparator.comparingDouble(PlayerGameStats::winRatePercent).reversed();
            Comparator<PlayerGameStats> byStreakDesc = Comparator.comparingInt(PlayerGameStats::bestStreak).reversed();
            Comparator<PlayerGameStats> cmp = switch (sort == null ? LeaderboardSort.ELO : sort) {
                case WINS -> byWinsDesc.thenComparing(byEloDesc);
                case WINRATE -> byWinRateDesc.thenComparing(byWinsDesc);
                case STREAK -> byStreakDesc.thenComparing(byWinsDesc);
                default -> byEloDesc.thenComparing(byWinsDesc);
            };
            rows.sort(cmp);
            int safeOff = Math.max(0, offset);
            int safeLim = Math.max(1, limit);
            if (safeOff >= rows.size()) return List.of();
            return List.copyOf(rows.subList(safeOff, Math.min(rows.size(), safeOff + safeLim)));
        }, io);
    }

    private Optional<PlayerGameStats> aggregatePlayer(UUID playerId) {
        List<PlayerGameStats> list = stats.values().stream().filter(s -> s.playerId().equals(playerId)).toList();
        if (list.isEmpty()) return Optional.empty();
        PlayerProfile prof = profiles.get(playerId);
        int wins = 0, losses = 0, draws = 0, played = 0, bestStreak = 0, curStreak = 0;
        long last = 0;
        double eloSum = 0;
        for (PlayerGameStats s : list) {
            wins += s.wins();
            losses += s.losses();
            draws += s.draws();
            played += s.gamesPlayed();
            bestStreak = Math.max(bestStreak, s.bestStreak());
            curStreak = Math.max(curStreak, s.winStreak());
            last = Math.max(last, s.lastPlayed());
            eloSum += s.eloRating();
        }
        String name = prof != null ? prof.playerName() : list.get(0).playerName();
        String cc = prof != null ? prof.countryCode() : list.get(0).countryCode();
        return Optional.of(new PlayerGameStats(playerId, name, cc, "overall",
                wins, losses, draws, played, (int) Math.round(eloSum / list.size()), curStreak, bestStreak, last));
    }

    private static String statKey(UUID playerId, String gameId) {
        return playerId + ":" + gameId;
    }
}
