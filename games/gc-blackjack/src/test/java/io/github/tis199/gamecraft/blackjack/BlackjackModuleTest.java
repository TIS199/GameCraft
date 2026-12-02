package io.github.tis199.gamecraft.blackjack;

import io.github.tis199.gamecraft.api.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class BlackjackModuleTest {

    @Test
    void soloMatchPlaysThroughCustomHostRulesToCompletion() {
        UUID player = UUID.randomUUID();
        AtomicReference<GameSessionState> stateRef = new AtomicReference<>(GameSessionState.IN_PROGRESS);
        AtomicReference<List<MenuOption>> lastOpts = new AtomicReference<>(List.of());
        Map<String, String> props = Map.of(
                "bj-rounds", "3",
                "bj-bankroll", "500",
                "bj-soft17", "hit",
                "bj-decks", "2",
                "bj-surrender", "true"
        );

        GameSession session = stubSession(List.of(player), 1, props, stateRef);
        BlackjackModule module = new BlackjackModule();
        module.onLoad(new GameModuleContext(Path.of("."), emptyConfig(), stubServices(session, lastOpts)));
        module.onSessionStart(session);

        // Verify host rules reflected in status line
        MenuOption status = lastOpts.get().stream().filter(o -> o.id().equals("status")).findFirst().orElseThrow();
        assertTrue(status.title().contains("Round 1/3"));
        assertTrue(status.title().contains("$500"));
        assertTrue(status.description().get(0).contains("H17"));
        assertTrue(status.description().get(0).contains("2D"));

        // Play all 3 rounds deterministically (bet -> decline insurance if offered -> stand -> deal)
        for (int step = 0; step < 30 && session.state() == GameSessionState.IN_PROGRESS; step++) {
            Set<String> ids = new HashSet<>();
            for (MenuOption o : lastOpts.get()) ids.add(o.id());
            if (ids.contains("bet:50")) {
                module.onPlayerAction(new GameAction("blackjack", player, Map.of("choice", "bet:50")));
            } else if (ids.contains("bet:10")) {
                module.onPlayerAction(new GameAction("blackjack", player, Map.of("choice", "bet:10")));
            } else if (ids.contains("insurance:no")) {
                module.onPlayerAction(new GameAction("blackjack", player, Map.of("choice", "insurance:no")));
            } else if (ids.contains("stand")) {
                module.onPlayerAction(new GameAction("blackjack", player, Map.of("choice", "stand")));
            } else if (ids.contains("deal")) {
                module.onPlayerAction(new GameAction("blackjack", player, Map.of("choice", "deal")));
            } else {
                fail("Unexpected blackjack option set: " + ids);
            }
        }
        assertEquals(GameSessionState.FINISHED, session.state());
        module.onSessionEnd(session);
        module.onDisable();
    }

    @Test
    void computerTablematesPlayAutomaticallyAndFinishMatch() {
        UUID human = UUID.randomUUID();
        AtomicReference<GameSessionState> stateRef = new AtomicReference<>(GameSessionState.IN_PROGRESS);
        AtomicReference<List<MenuOption>> lastOpts = new AtomicReference<>(List.of());
        Map<String, String> props = Map.of("bj-rounds", "2", "bj-bankroll", "1000");

        GameSession session = stubSession(List.of(human), 3, props, stateRef);
        BlackjackModule module = new BlackjackModule();
        module.onLoad(new GameModuleContext(Path.of("."), emptyConfig(), stubServices(session, lastOpts)));
        module.onSessionStart(session);

        for (int step = 0; step < 40 && session.state() == GameSessionState.IN_PROGRESS; step++) {
            Set<String> ids = new HashSet<>();
            for (MenuOption o : lastOpts.get()) ids.add(o.id());
            if (ids.contains("bet:100")) {
                module.onPlayerAction(new GameAction("blackjack", human, Map.of("choice", "bet:100")));
            } else if (ids.contains("bet:10")) {
                module.onPlayerAction(new GameAction("blackjack", human, Map.of("choice", "bet:10")));
            } else if (ids.contains("insurance:no")) {
                module.onPlayerAction(new GameAction("blackjack", human, Map.of("choice", "insurance:no")));
            } else if (ids.contains("surrender")) {
                module.onPlayerAction(new GameAction("blackjack", human, Map.of("choice", "surrender")));
            } else if (ids.contains("stand")) {
                module.onPlayerAction(new GameAction("blackjack", human, Map.of("choice", "stand")));
            } else if (ids.contains("deal")) {
                module.onPlayerAction(new GameAction("blackjack", human, Map.of("choice", "deal")));
            }
        }
        assertEquals(GameSessionState.FINISHED, session.state());
        module.onSessionEnd(session);
    }

    private static GameSession stubSession(List<UUID> players, int total, Map<String, String> props,
                                           AtomicReference<GameSessionState> stateRef) {
        UUID sid = UUID.randomUUID();
        return new GameSession() {
            @Override public UUID sessionId() { return sid; }
            @Override public String moduleId() { return "blackjack"; }
            @Override public GameSessionState state() { return stateRef.get(); }
            @Override public List<UUID> players() { return players; }
            @Override public int totalPlayers() { return total; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return total > players.size(); }
            @Override public Map<String, String> properties() { return props; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String miniMessage) { }
            @Override public void end(UUID winnerId) { stateRef.set(GameSessionState.FINISHED); }
        };
    }

    private static ModuleConfiguration emptyConfig() {
        return new ModuleConfiguration() {
            @Override public Optional<String> getString(String p) { return Optional.empty(); }
            @Override public boolean getBoolean(String p, boolean f) { return f; }
            @Override public int getInt(String p, int f) { return f; }
            @Override public List<String> getStringList(String p) { return List.of(); }
        };
    }

    private static GameCraftServices stubServices(GameSession session, AtomicReference<List<MenuOption>> lastOpts) {
        return new GameCraftServices() {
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
                    @Override public void publish(GameSession s, UUID p, String t, List<MenuOption> opts, String a) { lastOpts.set(List.copyOf(opts)); }
                    @Override public void clear(UUID id) { }
                };
            }
        };
    }
}
