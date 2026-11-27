package io.github.tis199.gamecraft.mod.stats;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * Shared persistent player profile, country flag, render mode (2D/3D), ELO rating,
 * match history, and leaderboard contract used by Paper (SQLite/MariaDB) and Fabric/NeoForge.
 */
public interface ProfileStatsStore {
    enum RenderMode {
        AUTO, MODE_2D, MODE_3D;

        public static RenderMode parse(String raw) {
            if (raw == null) return AUTO;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "2D", "MODE_2D", "DIALOG" -> MODE_2D;
                case "3D", "MODE_3D", "MOD" -> MODE_3D;
                default -> AUTO;
            };
        }

        public String label() {
            return switch (this) {
                case MODE_2D -> "2D";
                case MODE_3D -> "3D";
                case AUTO -> "Auto";
            };
        }
    }

    enum LeaderboardSort {
        ELO, WINS, WINRATE, STREAK;

        public static LeaderboardSort parse(String raw) {
            if (raw == null) return ELO;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "wins", "w" -> WINS;
                case "winrate", "wr", "rate" -> WINRATE;
                case "streak", "best" -> STREAK;
                default -> ELO;
            };
        }
    }

    record PlayerProfile(
            UUID playerId,
            String playerName,
            String countryCode,
            boolean countryChosen,
            RenderMode renderMode,
            long updatedAt
    ) { }

    record PlayerGameStats(
            UUID playerId,
            String playerName,
            String countryCode,
            String gameId,
            int wins,
            int losses,
            int draws,
            int gamesPlayed,
            int eloRating,
            int winStreak,
            int bestStreak,
            long lastPlayed
    ) {
        public double winRatePercent() {
            return gamesPlayed <= 0 ? 0.0 : (wins * 100.0) / gamesPlayed;
        }
    }

    record MatchOutcome(
            UUID matchId,
            String gameId,
            boolean pvp,
            UUID winnerId,
            String winnerName,
            List<UUID> humanPlayers,
            List<String> participantNames,
            long durationSeconds,
            long finishedAt
    ) { }

    CompletionStage<PlayerProfile> loadOrCreateProfile(UUID playerId, String playerName);

    CompletionStage<Void> updateCountry(UUID playerId, String playerName, String countryCode);

    CompletionStage<Void> updateRenderMode(UUID playerId, String playerName, RenderMode mode);

    CompletionStage<Void> recordMatch(MatchOutcome outcome);

    CompletionStage<Optional<PlayerGameStats>> loadPlayerStats(UUID playerId, String gameId);

    CompletionStage<List<PlayerGameStats>> loadAllPlayerStats(UUID playerId);

    /**
     * Fetches a ranked leaderboard slice. Passing {@code "overall"} aggregates across all games.
     */
    CompletionStage<List<PlayerGameStats>> loadLeaderboard(String gameId, LeaderboardSort sort, int limit, int offset);

    /** Standard K=32 ELO update helper. */
    static int[] computeElo(int ratingA, int ratingB, double scoreA) {
        double expectedA = 1.0 / (1.0 + Math.pow(10.0, (ratingB - ratingA) / 400.0));
        double expectedB = 1.0 - expectedA;
        int k = 32;
        int nextA = Math.max(100, (int) Math.round(ratingA + k * (scoreA - expectedA)));
        int nextB = Math.max(100, (int) Math.round(ratingB + k * ((1.0 - scoreA) - expectedB)));
        return new int[]{nextA, nextB};
    }
}
