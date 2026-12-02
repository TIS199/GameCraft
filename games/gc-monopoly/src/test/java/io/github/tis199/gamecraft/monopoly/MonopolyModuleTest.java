package io.github.tis199.gamecraft.monopoly;

import io.github.tis199.gamecraft.api.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MonopolyModuleTest {
    @Test
    void humanTurnIncludesStatusWithTokenPositionsAndAdvancesAfterRollAndEnd() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>();
        AtomicReference<UUID> lastPlayer = new AtomicReference<>();
        GameSession session = new GameSession() {
            private GameSessionState state = GameSessionState.IN_PROGRESS;
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "monopoly"; }
            @Override public GameSessionState state() { return state; }
            @Override public List<UUID> players() { return List.of(p1, p2); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return false; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public String playerName(UUID id) {
                return id.equals(p1) ? "Alice" : id.equals(p2) ? "Bob" : "Bot";
            }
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
                        lastPlayer.set(p);
                        lastOptions.set(List.copyOf(opts));
                    }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        MonopolyModule module = new MonopolyModule();
        module.onLoad(new GameModuleContext(Path.of("."), config, services));

        module.onSessionStart(session);
        assertEquals(p1, lastPlayer.get());
        MenuOption status = lastOptions.get().stream().filter(o -> o.id().equals("status")).findFirst()
                .orElseThrow(() -> new AssertionError("Human turn MUST include status option for client token rendering"));
        assertTrue(status.description().stream().anyMatch(l -> l.contains("Seat 1") && l.contains("You (Red)") && l.contains("[#0]")));
        assertTrue(status.description().stream().anyMatch(l -> l.contains("Seat 2") && l.contains("Bob (Blue)") && l.contains("[#0]")));
        assertTrue(status.description().stream().anyMatch(l -> l.startsWith("Owned:")));
        assertTrue(lastOptions.get().stream().anyMatch(o -> o.id().equals("roll")));

        // Roll -> handle optional buy phase -> end turn -> verify seat 2 gets the turn
        module.onPlayerAction(new GameAction("monopoly", p1, Map.of("choice", "roll")));
        if (lastOptions.get().stream().anyMatch(o -> o.id().equals("buy"))) {
            module.onPlayerAction(new GameAction("monopoly", p1, Map.of("choice", "buy")));
        }
        assertTrue(lastOptions.get().stream().anyMatch(o -> o.id().equals("end")));
        module.onPlayerAction(new GameAction("monopoly", p1, Map.of("choice", "end")));
        assertEquals(p2, lastPlayer.get());
        module.onSessionEnd(session);
    }

    @Test
    void computerSeatsReceiveDistinctNamedPersonasAndTokenColors() {
        UUID human = UUID.randomUUID();
        AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>();
        GameSession cpuSession = new GameSession() {
            private GameSessionState state = GameSessionState.IN_PROGRESS;
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "monopoly"; }
            @Override public GameSessionState state() { return state; }
            @Override public List<UUID> players() { return List.of(human); }
            @Override public int totalPlayers() { return 4; }
            @Override public String difficulty() { return "hard"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return true; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public String playerName(UUID id) { return "Tis"; }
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
            @Override public GameSessionManager sessions() { return null; }
            @Override public GameBoardService boards() {
                return new GameBoardService() {
                    @Override public void publish(GameSession s, UUID p, String t, List<MenuOption> opts, String a) {
                        lastOptions.set(List.copyOf(opts));
                    }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        MonopolyModule module = new MonopolyModule();
        module.onLoad(new GameModuleContext(Path.of("."), config, services));
        module.onSessionStart(cpuSession);

        MenuOption status = lastOptions.get().stream().filter(o -> o.id().equals("status")).findFirst().orElseThrow();
        List<String> desc = status.description();
        assertTrue(desc.stream().anyMatch(l -> l.contains("You (Red)")));
        assertTrue(desc.stream().anyMatch(l -> l.contains("Bot Nova (Blue)")));
        assertTrue(desc.stream().anyMatch(l -> l.contains("Bot Orion (Yellow)")));
        assertTrue(desc.stream().anyMatch(l -> l.contains("Bot Vega (Green)")));
        module.onSessionEnd(cpuSession);
    }

    @Test
    void botTurnIsPacedAcrossStepsAndShowsRollingIndicator() {
        UUID human = UUID.randomUUID();
        AtomicReference<String> lastTitle = new AtomicReference<>();
        GameSession cpuSession = new GameSession() {
            private GameSessionState state = GameSessionState.IN_PROGRESS;
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "monopoly"; }
            @Override public GameSessionState state() { return state; }
            @Override public List<UUID> players() { return List.of(human); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return true; }
            @Override public Map<String, String> properties() { return Map.of("human-seat-order", "1"); }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public String playerName(UUID id) { return "Tis"; }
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
                    }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        MonopolyModule module = new MonopolyModule();
        module.onLoad(new GameModuleContext(Path.of("."), config, services));
        module.onSessionStart(cpuSession);
        // Seat 0 is Bot Atlas — must show rolling indicator and pause bot-delay-ms rather than finishing immediately!
        assertTrue(lastTitle.get().contains("is rolling"), "Monopoly bot must wait bot-delay-ms before rolling: " + lastTitle.get());
        module.onSessionEnd(cpuSession);
    }
}
