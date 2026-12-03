package io.github.tis199.gamecraft.roulette;

import io.github.tis199.gamecraft.api.AiService;
import io.github.tis199.gamecraft.api.FurnitureService;
import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameBoardService;
import io.github.tis199.gamecraft.api.GameCraftServices;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameScheduler;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionManager;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.api.MenuService;
import io.github.tis199.gamecraft.api.ModuleConfiguration;
import io.github.tis199.gamecraft.api.StorageService;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class RouletteModuleTest {
    @Test
    void singleZeroPaysStraightUpAndEveryOutsideBetLosesOnZero() {
        for (String target : List.of("red", "black", "odd", "even", "low", "high", "c1", "c2", "c3", "d1", "d2", "d3")) {
            assertEquals(0, new RouletteBet(target, 10).payout(0), target);
        }
        assertEquals(360, new RouletteBet("n0", 10).payout(0));
        assertEquals(20, new RouletteBet("red", 10).payout(19));
        assertEquals(20, new RouletteBet("black", 10).payout(17));
        assertEquals(30, new RouletteBet("d2", 10).payout(13));
        assertEquals(30, new RouletteBet("c3", 10).payout(36));
        assertEquals(0, new RouletteBet("c1", 10).payout(36));
    }

    @Test
    void rejectsDuplicateWagersAndEnforcesTheCombinedRoundLimit() {
        try (Match match = new Match(1, 1, Map.of("roulette-max-wager", "20"), 0)) {
            String zero = match.action("bet:n0");
            match.click(match.host(), zero);
            match.click(match.host(), zero);
            assertEquals("Lock 10 chips", match.latest.getFirst().titleFor("confirm"));
            match.clickCurrent("bet:red");
            assertEquals("Lock 20 chips", match.latest.getFirst().titleFor("confirm"));
            assertFalse(match.latest.getFirst().hasAction("bet:red"));
            match.clickCurrent("undo");
            assertEquals("Lock 10 chips", match.latest.getFirst().titleFor("confirm"));
            match.clickCurrent("bet:black");
            match.clickCurrent("confirm");
            assertEquals(match.host(), match.winner);
            assertEquals(1, match.spins);
            assertTrue(match.lastResult().contains("440 chips (+340)"));
        }
    }

    @Test
    void mixedSeatsUseOneSpinAndBetsRespectHostRestrictions() {
        try (Match match = new Match(2, 3, Map.of("human-seat-order", "0,2",
                "roulette-bet-types", "outside", "roulette-bot-risk", "conservative"), 0)) {
            assertFalse(match.latest.getFirst().hasAction("bet:n0"));
            String hostPass = match.action("confirm");
            match.click(match.players.get(1), hostPass);
            assertEquals(match.host(), match.latest.getFirst().viewer());
            match.click(match.host(), hostPass);
            assertEquals(match.players.get(1), match.latest.getFirst().viewer());
            assertTrue(match.latest.getFirst().lines().stream().anyMatch(line -> line.contains("Bot") && line.contains("locked")));
            match.clickCurrent("confirm");
            assertNull(match.winner);
            assertEquals(1, match.spins);
            assertTrue(match.lastResult().contains("90 chips (-10)"));
        }
    }

    @Test
    void forfeitingAnActiveSeatAdvancesAndCancelsStateAtMatchEnd() {
        try (Match match = new Match(2, 2, Map.of("roulette-rounds", "2"), 7)) {
            match.clickCurrent("bet:n7");
            assertTrue(match.module.onPlayerForfeit(match, match.host()));
            assertEquals(match.players.get(1), match.latest.getFirst().viewer());
            match.clickCurrent("confirm");
            String pass = match.action("confirm");
            assertTrue(match.module.onPlayerForfeit(match, match.players.get(1)));
            match.click(match.players.get(1), pass);
            assertEquals(GameSessionState.FINISHED, match.state());
            assertEquals(1, match.spins);
        }
    }

    @Test
    void timeoutLocksTheEnteredWagerWithoutASecondClick() throws Exception {
        try (Match match = new Match(1, 1, Map.of("roulette-bet-time", "5"), 7)) {
            match.clickCurrent("bet:n7");
            match.finished.get(10, TimeUnit.SECONDS);
            assertEquals(1, match.spins);
            assertTrue(match.lastResult().contains("450 chips (+350)"));
        }
    }

    @Test
    void soloLossAwardsVictoryToDealerAndBreakEvenDraws() {
        try (Match loss = new Match(1, 1, Map.of("roulette-max-wager", "100"), 0)) {
            loss.clickCurrent("bet:red");
            loss.clickCurrent("confirm");
            assertEquals(GameSessionState.FINISHED, loss.state());
            assertNull(loss.winner);
            assertEquals("Roulette Dealer", loss.winnerName);
            assertTrue(loss.lastResult().contains("90 chips (-10)"));
        }
        try (Match push = new Match(1, 1, Map.of(), 17)) {
            push.clickCurrent("confirm");
            assertEquals(GameSessionState.FINISHED, push.state());
            assertNull(push.winner);
            assertNull(push.winnerName);
        }
    }

    @Test
    void bankruptHumanEndsMixedBotMatchWithoutForcingBotOnlyRounds() {
        try (Match match = new Match(1, 3, Map.of("roulette-rounds", "5", "roulette-bankroll", "100",
                "roulette-min-bet", "100", "roulette-max-wager", "100"), 0)) {
            match.clickCurrent("bet:red");
            match.clickCurrent("confirm");
            assertEquals(GameSessionState.FINISHED, match.state());
            assertEquals(1, match.spins, "Match should finish after round 1 once no human can place a minimum bet");
        }
    }

    @Test
    void readsBotDelayMsViaIntegerConfigPath() {
        List<String> intKeysRead = new ArrayList<>();
        RouletteModule module = new RouletteModule(() -> 0);
        GameCraftServices stubServices = new GameCraftServices() {
            @Override public GameScheduler scheduler() { return null; }
            @Override public MenuService menus() { return null; }
            @Override public FurnitureService furniture() { return null; }
            @Override public StorageService storage() { return null; }
            @Override public AiService ai() { return null; }
            @Override public GameSessionManager sessions() { return null; }
            @Override public GameBoardService boards() { return null; }
        };
        module.onLoad(new GameModuleContext(Path.of("."), new ModuleConfiguration() {
            @Override public Optional<String> getString(String path) { return Optional.empty(); }
            @Override public boolean getBoolean(String path, boolean fallback) { return fallback; }
            @Override public int getInt(String path, int fallback) {
                intKeysRead.add(path);
                return path.equals("bot-delay-ms") ? 450 : fallback;
            }
            @Override public List<String> getStringList(String path) { return List.of(); }
        }, stubServices));
        assertTrue(intKeysRead.contains("bot-delay-ms"), "Roulette must read bot-delay-ms via getInt for Paper YAML compatibility");
    }

    private record Board(UUID viewer, List<MenuOption> options) {
        boolean hasAction(String operation) {
            return options.stream().anyMatch(option -> matches(option, operation));
        }

        String titleFor(String operation) {
            return find(operation).title();
        }

        MenuOption find(String operation) {
            return options.stream().filter(option -> matches(option, operation)).findFirst().orElseThrow();
        }

        List<String> lines() {
            return options.getFirst().description();
        }

        private static boolean matches(MenuOption option, String operation) {
            return option.id().startsWith("r:") && option.id().split(":", 3)[2].equals(operation);
        }
    }

    private static final class Match implements GameSession, GameSessionManager, GameCraftServices, GameBoardService, AutoCloseable {
        private final UUID id = UUID.randomUUID();
        private final int seats;
        private final List<UUID> players = new ArrayList<>();
        private final Map<String, String> settings = new HashMap<>();
        private final List<Board> latest = new ArrayList<>();
        private final RouletteModule module;
        private int spins;
        private UUID winner;
        private String winnerName;
        private volatile GameSessionState state = GameSessionState.IN_PROGRESS;
        private final CompletableFuture<Void> finished = new CompletableFuture<>();

        Match(int humans, int seats, Map<String, String> settings, int pocket) {
            this.seats = seats;
            for (int i = 0; i < humans; i++) players.add(UUID.randomUUID());
            this.settings.putAll(Map.of("roulette-rounds", "1", "roulette-bankroll", "100"));
            this.settings.putAll(settings);
            module = new RouletteModule(() -> {
                spins++;
                return pocket;
            });
            module.onLoad(new GameModuleContext(Path.of("."), new ModuleConfiguration() {
                @Override public Optional<String> getString(String path) { return Optional.empty(); }
                @Override public boolean getBoolean(String path, boolean fallback) { return fallback; }
                @Override public int getInt(String path, int fallback) { return fallback; }
                @Override public List<String> getStringList(String path) { return List.of(); }
            }, this));
            module.onSessionStart(this);
        }

        UUID host() { return players.getFirst(); }
        String action(String operation) { return latest.getFirst().find(operation).id(); }
        void clickCurrent(String operation) { click(latest.getFirst().viewer(), action(operation)); }
        void click(UUID player, String id) { module.onPlayerAction(new GameAction("roulette", player, Map.of("choice", id))); }
        String lastResult() { return String.join(" ", latest.getFirst().lines()); }
        @Override public UUID sessionId() { return id; }
        @Override public String moduleId() { return "roulette"; }
        @Override public List<UUID> players() { return List.copyOf(players); }
        @Override public int totalPlayers() { return seats; }
        @Override public String difficulty() { return "medium"; }
        @Override public GameLocation origin() { return new GameLocation(id, 0, 64, 0); }
        @Override public boolean isComputerOpponent() { return seats > players.size(); }
        @Override public GameSessionState state() { return state; }
        @Override public Map<String, String> properties() { return Map.copyOf(settings); }
        @Override public void sendAction(GameAction action) {}
        @Override public void broadcastMessage(String message) {}
        @Override public void end(UUID winner) {
            end(winner, null);
        }
        @Override public void end(UUID winner, String winnerDisplayName) {
            this.winner = winner;
            this.winnerName = winnerDisplayName;
            state = GameSessionState.FINISHED;
            finished.complete(null);
        }
        @Override public GameSession createSession(String m, List<UUID> p, String d, GameLocation o, boolean cpu, int t) { throw new UnsupportedOperationException(); }
        @Override public Optional<GameSession> getSession(UUID sessionId) { return id.equals(sessionId) ? Optional.of(this) : Optional.empty(); }
        @Override public Optional<GameSession> getPlayerSession(UUID playerId) { return players.contains(playerId) ? Optional.of(this) : Optional.empty(); }
        @Override public List<GameSession> getActiveSessions() { return List.of(this); }
        @Override public GameScheduler scheduler() { return null; }
        @Override public MenuService menus() { return null; }
        @Override public FurnitureService furniture() { return null; }
        @Override public StorageService storage() { return null; }
        @Override public AiService ai() { return null; }
        @Override public GameSessionManager sessions() { return this; }
        @Override public GameBoardService boards() { return this; }
        @Override public void publish(GameSession s, UUID viewer, String title, List<MenuOption> options, String type) {
            latest.addFirst(new Board(viewer, List.copyOf(options)));
        }
        @Override public void clear(UUID sessionId) {}
        @Override public void close() { module.onSessionEnd(this); module.onDisable(); }
    }
}
