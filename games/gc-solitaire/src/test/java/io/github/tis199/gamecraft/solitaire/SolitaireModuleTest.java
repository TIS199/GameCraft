package io.github.tis199.gamecraft.solitaire;

import io.github.tis199.gamecraft.api.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SolitaireModuleTest {
    @Test
    void emitsStructuredStatusAndHandlesDrawRecycleAndSelectionWithoutCrashing() {
        UUID player = UUID.randomUUID();
        AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>();
        GameSession session = new GameSession() {
            private GameSessionState state = GameSessionState.IN_PROGRESS;
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "solitaire"; }
            @Override public GameSessionState state() { return state; }
            @Override public List<UUID> players() { return List.of(player); }
            @Override public int totalPlayers() { return 1; }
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
                        lastOptions.set(List.copyOf(opts));
                    }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        SolitaireModule module = new SolitaireModule();
        module.onLoad(new GameModuleContext(Path.of("."), config, services));

        module.onSessionStart(session);
        MenuOption status = lastOptions.get().stream().filter(o -> o.id().equals("status")).findFirst().orElseThrow();
        assertTrue(status.description().stream().anyMatch(l -> l.equals("Stock: 24")));
        assertTrue(status.description().stream().anyMatch(l -> l.startsWith("Foundations:")));
        assertTrue(status.description().stream().anyMatch(l -> l.startsWith("Col 0: hidden=0 | ")));
        assertTrue(status.description().stream().anyMatch(l -> l.startsWith("Col 6: hidden=6 | ")));

        // Draw through entire 24-card stock and recycle back to 24
        for (int i = 0; i < 24; i++) {
            module.onPlayerAction(new GameAction("solitaire", player, Map.of("choice", "draw")));
        }
        status = lastOptions.get().stream().filter(o -> o.id().equals("status")).findFirst().orElseThrow();
        assertTrue(status.description().stream().anyMatch(l -> l.equals("Stock: 0")));

        // Select waste card and verify status + all columns remain visible
        module.onPlayerAction(new GameAction("solitaire", player, Map.of("choice", "select:waste")));
        assertTrue(lastOptions.get().stream().anyMatch(o -> o.id().equals("selected:waste")));
        assertTrue(lastOptions.get().stream().anyMatch(o -> o.id().equals("status")));

        // Recycle stock
        module.onPlayerAction(new GameAction("solitaire", player, Map.of("choice", "draw")));
        status = lastOptions.get().stream().filter(o -> o.id().equals("status")).findFirst().orElseThrow();
        assertTrue(status.description().stream().anyMatch(l -> l.equals("Stock: 24")));

        // Select column 0 card (1-card pile) and cancel without crashing
        module.onPlayerAction(new GameAction("solitaire", player, Map.of("choice", "select:0:0")));
        assertTrue(lastOptions.get().stream().anyMatch(o -> o.id().equals("selected:0:0")));
        module.onPlayerAction(new GameAction("solitaire", player, Map.of("choice", "cancel")));
        assertFalse(lastOptions.get().stream().anyMatch(o -> o.id().startsWith("selected:")));
        module.onSessionEnd(session);
    }
}
