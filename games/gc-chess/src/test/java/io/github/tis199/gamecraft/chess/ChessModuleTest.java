package io.github.tis199.gamecraft.chess;

import io.github.tis199.gamecraft.api.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ChessModuleTest {
    @Test
    void loadsWithoutStockfishAndPlaysHumanScholarsMateAndDrawAgreement() {
        UUID white = UUID.randomUUID();
        UUID black = UUID.randomUUID();
        AtomicReference<UUID> winnerRef = new AtomicReference<>();
        AtomicReference<GameSessionState> stateRef = new AtomicReference<>(GameSessionState.IN_PROGRESS);
        AtomicReference<List<MenuOption>> lastOpts = new AtomicReference<>(List.of());

        GameSession session = new GameSession() {
            final UUID sid = UUID.randomUUID();
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "chess"; }
            @Override public GameSessionState state() { return stateRef.get(); }
            @Override public List<UUID> players() { return List.of(white, black); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return false; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public void end(UUID winnerId) { winnerRef.set(winnerId); stateRef.set(GameSessionState.FINISHED); }
        };

        ModuleConfiguration cfg = new ModuleConfiguration() {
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
                    @Override public void publish(GameSession s, UUID p, String t, List<MenuOption> opts, String a) { lastOpts.set(opts); }
                    @Override public void clear(UUID id) { }
                };
            }
        };

        ChessModule module = new ChessModule();
        // Must NOT throw when Stockfish binary is absent — human-vs-human Chess must work out of the box!
        assertDoesNotThrow(() -> module.onLoad(new GameModuleContext(Path.of("."), cfg, services)));
        assertTrue(module.supportsDrawOffer());
        module.onSessionStart(session);

        // Scholar's Mate: 1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7#
        playMove(module, white, "e2", "e4");
        playMove(module, black, "e7", "e5");
        playMove(module, white, "d1", "h5");
        playMove(module, black, "b8", "c6");
        playMove(module, white, "f1", "c4");
        playMove(module, black, "g8", "f6");
        playMove(module, white, "h5", "f7");

        assertEquals(GameSessionState.FINISHED, session.state());
        assertEquals(white, winnerRef.get());
        module.onSessionEnd(session);
        module.onDisable();
    }

    private static void playMove(ChessModule module, UUID player, String from, String to) {
        module.onPlayerAction(new GameAction("chess", player, Map.of("choice", "square:" + from)));
        module.onPlayerAction(new GameAction("chess", player, Map.of("choice", "destination:" + to)));
    }
}
