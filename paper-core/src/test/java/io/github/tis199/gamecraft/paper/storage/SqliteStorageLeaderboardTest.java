package io.github.tis199.gamecraft.paper.storage;

import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteStorageLeaderboardTest {
    private static final Executor DIRECT = Runnable::run;

    @Test
    void sqliteSchemaHandlesProfilesFlagsRenderModeEloAndLeaderboards(@TempDir Path tempDir) throws Exception {
        Path dbFile = tempDir.resolve("gamecraft-test.db");
        try (JdbcStorageService db = new JdbcStorageService(dbFile, DIRECT)) {
            db.initialize();

            // Module KV storage check
            byte[] payload = "chess-state-v2".getBytes(StandardCharsets.UTF_8);
            db.put("chess", "last-fen", payload).toCompletableFuture().join();
            Optional<byte[]> loaded = db.get("chess", "last-fen").toCompletableFuture().join();
            assertTrue(loaded.isPresent());
            assertArrayEquals(payload, loaded.get());

            // Player profiles, country flags, and 2D/3D render mode
            UUID alice = UUID.randomUUID();
            UUID bob = UUID.randomUUID();
            ProfileStatsStore.PlayerProfile pAlice = db.loadOrCreateProfile(alice, "Alice").toCompletableFuture().join();
            assertFalse(pAlice.countryChosen());
            assertEquals("EARTH", pAlice.countryCode());

            db.loadOrCreateProfile(bob, "Bob").toCompletableFuture().join();
            db.updateCountry(alice, "Alice", "BD").toCompletableFuture().join();
            db.updateCountry(bob, "Bob", "JP").toCompletableFuture().join();
            db.updateRenderMode(alice, "Alice", ProfileStatsStore.RenderMode.MODE_2D).toCompletableFuture().join();

            Optional<ProfileStatsStore.PlayerProfile> foundByName = db.findPlayerByName("alice").toCompletableFuture().join();
            assertTrue(foundByName.isPresent());
            assertEquals("BD", foundByName.get().countryCode());
            assertTrue(foundByName.get().countryChosen());
            assertEquals(ProfileStatsStore.RenderMode.MODE_2D, foundByName.get().renderMode());

            // Record 2 PvP Chess wins for Alice vs Bob + duplicate matchId (must be ignored!) + 1 vs-Computer Checkers win for Bob
            long now = System.currentTimeMillis();
            UUID match1 = UUID.randomUUID();
            db.recordMatch(new ProfileStatsStore.MatchOutcome(
                    match1, "chess", true, alice, "Alice",
                    List.of(alice, bob), List.of("Alice", "Bob"), 180L, now)).toCompletableFuture().join();
            db.recordMatch(new ProfileStatsStore.MatchOutcome(
                    match1, "chess", true, alice, "Alice",
                    List.of(alice, bob), List.of("Alice", "Bob"), 180L, now)).toCompletableFuture().join();
            db.recordMatch(new ProfileStatsStore.MatchOutcome(
                    UUID.randomUUID(), "chess", true, alice, "Alice",
                    List.of(alice, bob), List.of("Alice", "Bob"), 150L, now + 1000)).toCompletableFuture().join();
            db.recordMatch(new ProfileStatsStore.MatchOutcome(
                    UUID.randomUUID(), "checkers", false, bob, "Bob",
                    List.of(bob), List.of("Bob"), 95L, now + 2000)).toCompletableFuture().join();

            // Per-game ELO leaderboard
            List<ProfileStatsStore.PlayerGameStats> chessLb = db
                    .loadLeaderboard("chess", ProfileStatsStore.LeaderboardSort.ELO, 10, 0)
                    .toCompletableFuture().join();
            assertEquals(2, chessLb.size());
            assertEquals(alice, chessLb.get(0).playerId());
            assertEquals("BD", chessLb.get(0).countryCode());
            assertEquals(2, chessLb.get(0).wins());
            assertEquals(2, chessLb.get(0).bestStreak());
            assertTrue(chessLb.get(0).eloRating() > 1020);
            assertEquals(bob, chessLb.get(1).playerId());
            assertEquals("JP", chessLb.get(1).countryCode());
            assertTrue(chessLb.get(1).eloRating() < 980);

            // Overall wins leaderboard
            List<ProfileStatsStore.PlayerGameStats> overallLb = db
                    .loadLeaderboard("overall", ProfileStatsStore.LeaderboardSort.WINS, 10, 0)
                    .toCompletableFuture().join();
            assertEquals(2, overallLb.size());
            assertEquals(alice, overallLb.get(0).playerId());
            assertEquals(2, overallLb.get(0).wins());
            assertEquals(1, overallLb.get(1).wins());
        }
    }
}
