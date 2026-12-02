package io.github.tis199.gamecraft.ludo;

import io.github.tis199.gamecraft.api.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LudoBoardTest {
    @Test
    void startSquaresMatchQuadrantsForEachSupportedPlayerCount() {
        LudoBoard two = new LudoBoard(2);
        assertEquals(0, two.startSquare(0));
        assertEquals(26, two.startSquare(1));

        LudoBoard three = new LudoBoard(3);
        assertEquals(0, three.startSquare(0));
        assertEquals(13, three.startSquare(1));
        assertEquals(26, three.startSquare(2));

        LudoBoard four = new LudoBoard(4);
        assertEquals(0, four.startSquare(0));
        assertEquals(13, four.startSquare(1));
        assertEquals(26, four.startSquare(2));
        assertEquals(39, four.startSquare(3));
    }

    @Test
    void teamModeWinsWithoutDeadlockWhenPartnerEliminated() {
        LudoBoard board = new LudoBoard(4, true);
        boolean[] eliminated = {true, false, false, false};
        // Seat 2 (partner of eliminated seat 0) advances all 4 tokens to FINISH_PROGRESS
        for (int t = 0; t < 4; t++) {
            board.move(2, t, 6);
            for (int step = 0; step < 11; step++) board.move(2, t, 5);
            board.move(2, t, 1);
        }
        assertTrue(board.hasPlayerWon(2, eliminated));
    }

    @Test
    void twoPlayerTokenUsesTheOppositeHalfOfTheTrack() {
        LudoBoard board = new LudoBoard(2);

        assertTrue(board.legalTokens(1, 6).contains(0));
        board.move(1, 0, 6);

        assertEquals(26, board.trackSquare(1, 0));
    }

    @Test
    void rollingWithNoLegalTokensStillRepromptsAndAdvancesTurnWithoutFreezing() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        AtomicInteger sceneCount = new AtomicInteger();
        AtomicReference<UUID> activePlayer = new AtomicReference<>();
        AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>();
        GameSession session = new GameSession() {
            private GameSessionState state = GameSessionState.IN_PROGRESS;
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "ludo"; }
            @Override public GameSessionState state() { return state; }
            @Override public List<UUID> players() { return List.of(p1, p2); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return false; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public void end(UUID winnerId) { state = GameSessionState.FINISHED; }
        };

        ModuleConfiguration config = new ModuleConfiguration() {
            @Override public Optional<String> getString(String p) { return Optional.empty(); }
            @Override public boolean getBoolean(String p, boolean f) { return f; }
            @Override public int getInt(String p, int f) { return f; }
            @Override public List<String> getStringList(String p) { return List.of(); }
        };
        GameCraftServices services = new GameCraftServices() {
            @Override public GameScheduler scheduler() { return null; }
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
                        sceneCount.incrementAndGet();
                        activePlayer.set(p);
                        lastOptions.set(List.copyOf(opts));
                    }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        LudoModule module = new LudoModule();
        module.onLoad(new GameModuleContext(Path.of("."), config, services));
        module.onSessionStart(session);
        assertEquals(1, sceneCount.get());
        assertEquals(p1, activePlayer.get());

        // Play up to 20 turns: every roll must either expose token moves or immediately re-prompt the next player!
        for (int i = 0; i < 20 && session.state() == GameSessionState.IN_PROGRESS; i++) {
            UUID turnPlayer = activePlayer.get();
            int before = sceneCount.get();
            boolean hasRoll = lastOptions.get().stream().anyMatch(o -> o.id().equals("roll"));
            if (hasRoll) {
                module.onPlayerAction(new GameAction("ludo", turnPlayer, Map.of("choice", "roll")));
            } else {
                String tokenChoice = lastOptions.get().stream()
                        .map(MenuOption::id)
                        .filter(id -> id.startsWith("token:"))
                        .findFirst().orElseThrow();
                module.onPlayerAction(new GameAction("ludo", turnPlayer, Map.of("choice", tokenChoice)));
            }
            assertTrue(sceneCount.get() > before, "Every roll/move must re-prompt the board scene rather than freezing!");
        }
        module.onSessionEnd(session);
    }

    @Test
    void botTurnIsPacedAndDoesNotMoveInstantlyWhenSchedulerIsPresent() {
        UUID human = UUID.randomUUID();
        AtomicReference<String> lastTitle = new AtomicReference<>();
        AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>();
        GameSession session = new GameSession() {
            private GameSessionState state = GameSessionState.IN_PROGRESS;
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "ludo"; }
            @Override public GameSessionState state() { return state; }
            @Override public List<UUID> players() { return List.of(human); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return true; }
            @Override public Map<String, String> properties() { return Map.of("human-seat-order", "1"); }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public void end(UUID winnerId) { state = GameSessionState.FINISHED; }
        };
        ModuleConfiguration config = new ModuleConfiguration() {
            @Override public Optional<String> getString(String p) { return Optional.empty(); }
            @Override public boolean getBoolean(String p, boolean f) { return f; }
            @Override public int getInt(String p, int f) { return f; }
            @Override public long getLong(String p, long f) { return p.equals("bot-delay-ms") ? 2000L : f; }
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
            @Override public GameSessionManager sessions() { return null; }
            @Override public GameBoardService boards() {
                return new GameBoardService() {
                    @Override public void publish(GameSession s, UUID p, String t, List<MenuOption> opts, String a) {
                        lastTitle.set(t);
                        lastOptions.set(List.copyOf(opts));
                    }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        LudoModule module = new LudoModule();
        module.onLoad(new GameModuleContext(Path.of("."), config, services));
        module.onSessionStart(session);
        // Seat 0 is Bot Atlas — must pause and show rolling indicator rather than moving instantaneously!
        assertTrue(lastTitle.get().contains("is rolling"), "Bot must wait bot-delay-ms before rolling: " + lastTitle.get());
        module.onSessionEnd(session);
    }
}
