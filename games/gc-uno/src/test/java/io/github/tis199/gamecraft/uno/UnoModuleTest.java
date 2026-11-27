package io.github.tis199.gamecraft.uno;

import io.github.tis199.gamecraft.api.*;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class UnoModuleTest {
    private static final class TestHarness {
        final UUID p1 = UUID.randomUUID();
        final UUID p2 = UUID.randomUUID();
        final AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>();
        final AtomicReference<UUID> lastPrivatePlayer = new AtomicReference<>();
        final AtomicReference<UUID> winner = new AtomicReference<>();
        final Map<String, String> properties;
        final GameSession session;
        final UnoModule module;

        TestHarness(Map<String, String> props) {
            this.properties = Map.copyOf(props);
            this.session = new GameSession() {
                private GameSessionState state = GameSessionState.IN_PROGRESS;
                final UUID sid = UUID.randomUUID();
                @Override public UUID sessionId() { return sid; }
                @Override public String moduleId() { return "uno"; }
                @Override public GameSessionState state() { return state; }
                @Override public List<UUID> players() { return List.of(p1, p2); }
                @Override public int totalPlayers() { return 2; }
                @Override public String difficulty() { return "medium"; }
                @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
                @Override public boolean isComputerOpponent() { return false; }
                @Override public Map<String, String> properties() { return properties; }
                @Override public void sendAction(GameAction action) { }
                @Override public void broadcastMessage(String miniMessage) { }
                @Override public void end(UUID winnerId) {
                    winner.set(winnerId);
                    state = GameSessionState.FINISHED;
                }
            };
            ModuleConfiguration config = new ModuleConfiguration() {
                @Override public Optional<String> getString(String p) { return Optional.empty(); }
                @Override public boolean getBoolean(String p, boolean f) { return f; }
                @Override public int getInt(String p, int f) { return f; }
                @Override public List<String> getStringList(String p) { return List.of(); }
            };
            GameScheduler scheduler = new GameScheduler() {
                @Override public void runAsync(Runnable task) { task.run(); }
                @Override public void runGlobal(Runnable task) { task.run(); }
                @Override public void runAt(GameLocation l, Runnable task) { task.run(); }
                @Override public void runAtLater(GameLocation l, long d, Runnable task) { task.run(); }
                @Override public void runForEntity(UUID e, Runnable task, Runnable retired) { }
            };
            GameCraftServices services = new GameCraftServices() {
                @Override public GameScheduler scheduler() { return scheduler; }
                @Override public MenuService menus() { return (p, m, c) -> { }; }
                @Override public FurnitureService furniture() { return null; }
                @Override public StorageService storage() { return null; }
                @Override public AiService ai() { return null; }
                @Override public GameSessionManager sessions() {
                    return new GameSessionManager() {
                        @Override public GameSession createSession(String m, List<UUID> p, String d, GameLocation o, boolean cpu, int t) { return session; }
                        @Override public Optional<GameSession> getSession(UUID id) { return Optional.of(session); }
                        @Override public Optional<GameSession> getPlayerSession(UUID id) { return Optional.of(session); }
                        @Override public List<GameSession> getActiveSessions() { return List.of(session); }
                    };
                }
                @Override public GameBoardService boards() {
                    return new GameBoardService() {
                        @Override public void publish(GameSession s, UUID p, String t, List<MenuOption> opts, String a) {
                            lastPrivatePlayer.set(p);
                            lastOptions.set(List.copyOf(opts));
                        }
                        @Override public void clear(UUID id) { }
                    };
                }
            };
            this.module = new UnoModule();
            this.module.onLoad(new GameModuleContext(Path.of("."), config, services));
            this.module.onSessionStart(session);
        }
    }

    @Test
    void rendersFormattedCardLabelsAndHandlesDrawAndPass() {
        TestHarness h = new TestHarness(Map.of());
        try {
            List<MenuOption> initial = h.lastOptions.get();
            assertNotNull(initial);
            MenuOption status = initial.stream().filter(o -> o.id().equals("status")).findFirst().orElseThrow();
            assertFalse(status.title().contains("Card["), "Top card must use label(), never record toString(): " + status.title());
            assertTrue(status.title().startsWith("Top: "));
            assertTrue(initial.stream().anyMatch(o -> o.id().equals("draw")));
            assertEquals(7, initial.stream().filter(o -> o.id().startsWith("play:") || o.id().startsWith("hand:")).count());

            // Draw a card: player 1's hand grows to 8 and pass becomes available
            h.module.onPlayerAction(new GameAction("uno", h.p1, Map.of("choice", "draw")));
            List<MenuOption> afterDraw = h.lastOptions.get();
            assertEquals(8, afterDraw.stream().filter(o -> o.id().startsWith("play:") || o.id().startsWith("hand:")).count());
            assertTrue(afterDraw.stream().anyMatch(o -> o.id().equals("pass")));
            assertEquals(h.p1, h.lastPrivatePlayer.get());

            // Pass turn: active player advances to p2
            h.module.onPlayerAction(new GameAction("uno", h.p1, Map.of("choice", "pass")));
            assertEquals(h.p2, h.lastPrivatePlayer.get());
        } finally {
            h.module.onSessionEnd(h.session);
        }
    }

    @Test
    void matchTimerSupportsFischerIncrementPerMoveWarningsAndUnlimited() {
        final long sec = 1_000_000_000L;

        // 1. Unlimited timer is a strict no-op
        MatchTimer unlimited = new MatchTimer(MatchTimerConfig.unlimited(), 2);
        assertFalse(unlimited.isEnabled());
        unlimited.startTurn(0, true, 10 * sec);
        assertFalse(unlimited.isRunning());
        assertEquals(MatchTimer.TickResult.NO_CHANGE, unlimited.tick(1000 * sec));

        // 2. Chess Fischer clock 5+3: counts down active seat, adds +3s increment on move, flags on 0
        MatchTimer chess = new MatchTimer(MatchTimerConfig.playerClock(300, 3, MatchTimerConfig.TimeoutBehavior.ELIMINATE), 2);
        long t0 = 100 * sec;
        chess.startTurn(0, true, t0);
        MatchTimer.TickResult t1 = chess.tick(t0 + 10 * sec);
        assertTrue(t1.secondChanged());
        assertFalse(t1.timedOutNow());
        assertEquals(290_000L, chess.remainingMsForSeat(0, t0 + 10 * sec));
        assertEquals(300_000L, chess.remainingMsForSeat(1, t0 + 10 * sec));

        // White completes move after 10s -> credited +3s increment (290s + 3s = 293s)
        chess.onMoveCompleted(0, t0 + 10 * sec);
        assertEquals(293_000L, chess.remainingMsForSeat(0, t0 + 10 * sec));

        // Black runs out of time after 300s -> flags once and never double-fires
        chess.startTurn(1, true, t0 + 10 * sec);
        MatchTimer.TickResult warn30 = chess.tick(t0 + 280 * sec);
        assertEquals(30, warn30.warningSeconds());
        MatchTimer.TickResult flagged = chess.tick(t0 + 310 * sec);
        assertTrue(flagged.timedOutNow());
        assertEquals(1, flagged.timedOutSeat());
        assertEquals(0L, flagged.remainingMs());
        assertEquals(293_000L, chess.remainingMsForSeat(0, t0 + 310 * sec));
        assertEquals(MatchTimer.TickResult.NO_CHANGE, chess.tick(t0 + 315 * sec));

        // 3. Per-move timer: 10s warning, <=5s urgent ticks, full reset on next turn
        MatchTimer moveTimer = new MatchTimer(MatchTimerConfig.perMove(20, MatchTimerConfig.TimeoutBehavior.DRAW_CARD), 2);
        moveTimer.startTurn(0, true, t0);
        MatchTimer.TickResult warn10 = moveTimer.tick(t0 + 10 * sec);
        assertEquals(10, warn10.warningSeconds());
        assertFalse(warn10.urgentTick());
        MatchTimer.TickResult urgent = moveTimer.tick(t0 + 16 * sec);
        assertTrue(urgent.urgentTick());
        assertFalse(urgent.timedOutNow());
        moveTimer.startTurn(1, true, t0 + 16 * sec);
        assertEquals(20_000L, moveTimer.activeRemainingMs(t0 + 16 * sec));
    }

    @Test
    void unoTimeoutDrawCardAddsPenaltyCardAndAdvancesTurn() {
        MatchTimerConfig cfg = MatchTimerConfig.perMove(30, MatchTimerConfig.TimeoutBehavior.DRAW_CARD);
        TestHarness h = new TestHarness(cfg.toProperties());
        try {
            UnoModule.UnoGame game = h.module.gameForTest(h.session);
            assertNotNull(game);
            assertEquals(0, game.turn);
            assertEquals(7, game.hands.get(0).size());

            h.module.forceTimeoutForTest(h.session);

            assertEquals(GameSessionState.IN_PROGRESS, h.session.state());
            assertEquals(8, game.hands.get(0).size(), "Timed-out player must receive 1 penalty card");
            assertEquals(1, game.turn, "Turn must advance to seat 1 after DRAW_CARD timeout");
            assertEquals(h.p2, h.lastPrivatePlayer.get());
        } finally {
            h.module.onSessionEnd(h.session);
        }
    }

    @Test
    void unoTimeoutEliminateMarksPlayerOutAndAwardsWinInTwoPlayerMatch() {
        MatchTimerConfig cfg = MatchTimerConfig.perMove(20, MatchTimerConfig.TimeoutBehavior.ELIMINATE);
        TestHarness h = new TestHarness(cfg.toProperties());
        try {
            UnoModule.UnoGame game = h.module.gameForTest(h.session);
            assertNotNull(game);
            assertEquals(0, game.turn);

            h.module.forceTimeoutForTest(h.session);

            assertTrue(game.eliminated[0], "Seat 0 should be marked eliminated");
            assertEquals(GameSessionState.FINISHED, h.session.state(), "2-player match must end immediately when 1 player is eliminated");
            assertEquals(h.p2, h.winner.get(), "Remaining player p2 must win");
        } finally {
            h.module.onSessionEnd(h.session);
        }
    }

    @Test
    void unoTimeoutAutoMoveResolvesTurnWithoutStalling() {
        MatchTimerConfig cfg = MatchTimerConfig.perMove(20, MatchTimerConfig.TimeoutBehavior.AUTO_MOVE);
        TestHarness h = new TestHarness(cfg.toProperties());
        try {
            UnoModule.UnoGame game = h.module.gameForTest(h.session);
            assertNotNull(game);
            int initialHand = game.hands.get(0).size();

            h.module.forceTimeoutForTest(h.session);

            // Either played a card (hand shrank or game progressed) or drew a card and passed to seat 1
            boolean acted = game.hands.get(0).size() != initialHand || game.turn == 1 || h.session.state() == GameSessionState.FINISHED;
            assertTrue(acted, "AUTO_MOVE timeout must either play a legal card or draw and pass");
        } finally {
            h.module.onSessionEnd(h.session);
        }
    }
}
