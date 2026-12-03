package io.github.tis199.gamecraft.roulette;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;

public final class RouletteModule extends AbstractGameModule {
    private static final String ID = "roulette";
    private static final List<Integer> CHIP_VALUES = List.of(5, 10, 25, 50, 100, 250, 500);
    private static final List<String> NUMBERS = IntStream.range(0, RouletteBet.POCKETS)
            .mapToObj(n -> "n" + n).toList();
    private static final List<String> EVEN_MONEY = List.of("red", "black", "odd", "even", "low", "high");
    private static final List<String> OUTSIDE = List.of("red", "black", "odd", "even", "low", "high",
            "d1", "d2", "d3", "c1", "c2", "c3");
    private final Map<UUID, Table> tables = new ConcurrentHashMap<>();
    private final IntSupplier spinPocket;
    private Rules defaults = new Rules(5, 1000, 10, 250, 20, "all", "balanced");
    private long botDelayMs = 850;
    private int spinDurationMs = 2800;
    private int resultDisplayMs = 2800;

    public RouletteModule() {
        this(() -> ThreadLocalRandom.current().nextInt(RouletteBet.POCKETS));
    }

    RouletteModule(IntSupplier spinPocket) {
        this.spinPocket = spinPocket;
    }

    @Override
    public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor(ID, "Roulette", "0.1.0", 1,
                "Single-zero roulette with an automated dealer, optional table bots, and match-local chips.");
    }

    @Override public int maxPlayers() { return 6; }
    @Override public boolean supportsComputer() { return true; }
    @Override public String tableModelKey() { return "table-roulette"; }
    @Override public String chairModelKey() { return "chair-roulette"; }

    @Override
    public void onLoad(GameModuleContext context) {
        super.onLoad(context);
        var config = context.configuration();
        defaults = new Rules(config.getInt("rounds", 5), config.getInt("starting-bankroll", 1000),
                config.getInt("min-bet", 10), config.getInt("max-round-wager", 250),
                config.getInt("bet-time-seconds", 20), config.getString("bet-types").orElse("all"),
                config.getString("bot-risk").orElse("balanced"));
        botDelayMs = Math.clamp(config.getInt("bot-delay-ms", 850), 0, 10_000);
        spinDurationMs = Math.clamp(config.getInt("spin-duration-ms", 2800), 0, 8000);
        resultDisplayMs = Math.clamp(config.getInt("result-display-ms", 2800), 0, 10_000);
    }

    @Override
    public void onSessionStart(GameSession session) {
        Rules rules = defaults.withOverrides(session.properties());
        Table table = new Table(session.totalPlayers(), rules, spinDurationMs);
        tables.put(session.sessionId(), table);
        synchronized (table) {
            session.broadcastMessage("<gold>Roulette dealer:</gold> <gray>" + rules.summary() + "</gray>");
            startMatchTimer(session, table.timer, () -> {
                synchronized (table) {
                    if (active(session, table) && table.phase == Phase.BETTING) updateHud(session, table);
                }
            }, seat -> {
                synchronized (table) {
                    if (active(session, table) && table.phase == Phase.BETTING && table.turn == seat
                            && table.timer.remainingMsForSeat(seat) == 0) {
                        lockSeat(session, table);
                    }
                }
                flushPendingEnd(session, table);
            });
            nextSeat(session, table);
        }
        flushPendingEnd(session, table);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !ID.equals(session.moduleId())) return;
        Table table = tables.get(session.sessionId());
        if (table == null) return;
        synchronized (table) {
            if (!active(session, table) || table.phase != Phase.BETTING
                    || !action.playerId().equals(humanAt(session, table.turn))) return;
            if (table.timer.remainingMsForSeat(table.turn) == 0) {
                lockSeat(session, table);
            } else {
                String choice = action.data().getOrDefault("choice", "");
                String prefix = "r:" + table.revision + ":";
                if (!choice.startsWith(prefix)) return;
                String operation = choice.substring(prefix.length());
                Seat seat = table.seats.get(table.turn);
                if (operation.equals("confirm")) {
                    lockSeat(session, table);
                } else {
                    if (operation.equals("undo") && !seat.bets.isEmpty()) {
                        seat.bets.removeLast();
                    } else if (operation.startsWith("chip:")) {
                        int amount = Rules.number(operation.substring(5), -1);
                        if (!chipOptions(table.rules, seat).contains(amount)) return;
                        table.chip = amount;
                    } else if (operation.startsWith("bet:")) {
                        String target = operation.substring(4);
                        if (!table.targets.contains(target) || table.chip > available(table.rules, seat)) return;
                        seat.bets.add(new RouletteBet(target, table.chip));
                        session.playSound(action.playerId(), "minecraft:block.wooden_button.click_on", 0.65f, 1.2f);
                    } else {
                        return;
                    }
                    if (table.chip > available(table.rules, seat)) table.chip = table.rules.minBet();
                    table.revision++;
                    publish(session, table);
                }
            }
        }
        flushPendingEnd(session, table);
    }

    @Override
    public boolean onPlayerForfeit(GameSession session, UUID playerId) {
        Table table = tables.get(session.sessionId());
        int seatIndex = session.seatOf(playerId);
        if (table == null || seatIndex < 0 || seatIndex >= table.seats.size()) return false;
        synchronized (table) {
            if (!active(session, table)) return true;
            Seat seat = table.seats.get(seatIndex);
            if (seat.departed) return true;
            seat.departed = true;
            seat.bets.clear();
            boolean humanRemains = IntStream.range(0, table.seats.size()).anyMatch(index ->
                    !table.seats.get(index).departed && humanAt(session, index) != null);
            if (!humanRemains) {
                queueFinish(session, table);
            } else if (table.phase == Phase.BETTING && table.turn == seatIndex) {
                table.timer.onMoveCompleted(seatIndex, System.nanoTime());
                nextSeat(session, table);
            } else {
                publish(session, table);
            }
        }
        flushPendingEnd(session, table);
        return true;
    }

    @Override
    public void onSessionEnd(GameSession session) {
        tables.remove(session.sessionId());
        closeScene(session);
    }

    @Override
    public void onDisable() {
        tables.clear();
        closeScenes();
    }

    private boolean active(GameSession session, Table table) {
        return !isInactive(session) && tables.get(session.sessionId()) == table && table.phase != Phase.FINISHED;
    }

    private void nextSeat(GameSession session, Table table) {
        do {
            table.turn++;
        } while (table.turn < table.seats.size() && !canBet(table, table.seats.get(table.turn)));
        if (table.turn == table.seats.size()) {
            spin(session, table);
            return;
        }
        table.phase = Phase.BETTING;
        table.revision++;
        table.chip = table.rules.minBet();
        UUID human = humanAt(session, table.turn);
        table.timer.startTurn(table.turn, human != null, System.nanoTime());
        publish(session, table);
        if (human == null) {
            later(session, table, botDelayMs, () -> {
                Seat seat = table.seats.get(table.turn);
                seat.bets.add(botBet(table, seat));
                lockSeat(session, table);
            });
        }
    }

    private void lockSeat(GameSession session, Table table) {
        int index = table.turn;
        Seat seat = table.seats.get(index);
        int stake = seat.stake();
        seat.bankroll -= stake;
        String target = humanAt(session, index) == null && !seat.bets.isEmpty()
                ? " on " + RouletteBet.title(seat.bets.getFirst().target()) : "";
        broadcastPersonalized(session, viewer -> "<gold>Roulette dealer:</gold> " + escapeMini(plainActor(session, index, viewer))
                + (stake == 0 ? " passed." : " locked " + stake + " chips" + target + "."));
        table.timer.onMoveCompleted(index, System.nanoTime());
        nextSeat(session, table);
    }

    private void spin(GameSession session, Table table) {
        table.phase = Phase.SPINNING;
        table.revision++;
        table.pocket = spinPocket.getAsInt();
        session.broadcastMessage("<gold>Roulette dealer:</gold> Bets are closed. The wheel is spinning.");
        session.playSound(null, "minecraft:block.note_block.hat", 0.9f, 1.2f);
        publish(session, table);
        later(session, table, table.spinMs, () -> settle(session, table));
    }

    private void settle(GameSession session, Table table) {
        table.phase = Phase.RESULT;
        table.revision++;
        for (Seat seat : table.seats) {
            if (seat.departed) continue;
            long payout = 0;
            for (RouletteBet wager : seat.bets) payout += wager.payout(table.pocket);
            seat.bankroll += payout;
            seat.net = payout - seat.stake();
        }
        String result = pocketLabel(table.pocket);
        session.broadcastMessage("<gold>Roulette dealer:</gold> " + result + " won round " + table.round + ".");
        session.playSound(null, "minecraft:block.note_block.pling", 0.85f, 1.2f);
        toastPersonalized(session, "roulette-wheel", viewer -> "<gold>Roulette • " + result + "</gold>", viewer -> {
            int index = session.seatOf(viewer);
            return (index < 0 || index >= table.seats.size())
                    ? "Round " + table.round + " settled"
                    : signed(table.seats.get(index).net) + " chips";
        }, "goal");
        publish(session, table);
        later(session, table, resultDisplayMs, () -> {
            boolean anyHumanCanBet = IntStream.range(0, table.seats.size())
                    .anyMatch(index -> humanAt(session, index) != null && canBet(table, table.seats.get(index)));
            if (table.round == table.rules.rounds() || !anyHumanCanBet) {
                queueFinish(session, table);
                return;
            }
            table.round++;
            table.turn = -1;
            for (Seat seat : table.seats) {
                seat.bets.clear();
                seat.net = 0;
            }
            nextSeat(session, table);
        });
    }

    private void queueFinish(GameSession session, Table table) {
        table.phase = Phase.FINISHED;
        if (table.seats.size() == 1) {
            Seat solo = table.seats.getFirst();
            if (solo.departed || solo.bankroll == table.rules.bankroll()) {
                table.pendingEnd = new EndOutcome(null, null);
            } else if (solo.bankroll > table.rules.bankroll()) {
                table.pendingEnd = new EndOutcome(humanAt(session, 0), plainActor(session, 0, null));
            } else {
                table.pendingEnd = new EndOutcome(null, "Roulette Dealer");
            }
            return;
        }
        int leader = -1;
        long best = -1;
        boolean tied = false;
        for (int i = 0; i < table.seats.size(); i++) {
            Seat seat = table.seats.get(i);
            if (seat.departed) continue;
            if (seat.bankroll > best) {
                best = seat.bankroll;
                leader = i;
                tied = false;
            } else if (seat.bankroll == best) {
                tied = true;
            }
        }
        if (leader < 0 || tied) {
            table.pendingEnd = new EndOutcome(null, null);
        } else {
            table.pendingEnd = new EndOutcome(humanAt(session, leader), plainActor(session, leader, null));
        }
    }

    private void flushPendingEnd(GameSession session, Table table) {
        EndOutcome outcome;
        synchronized (table) {
            outcome = table.pendingEnd;
            table.pendingEnd = null;
        }
        if (outcome != null) outcome.apply(session);
    }

    private void later(GameSession session, Table table, long delayMs, Runnable action) {
        int revision = table.revision;
        scheduleDelayed(session, delayMs, () -> {
            synchronized (table) {
                if (active(session, table) && table.revision == revision) action.run();
            }
            if (!Thread.holdsLock(table)) {
                flushPendingEnd(session, table);
            }
        });
    }

    private record EndOutcome(UUID winner, String winnerName) {
        void apply(GameSession session) {
            if (winner == null && (winnerName == null || winnerName.isBlank())) {
                session.end(null);
            } else {
                session.end(winner, winnerName);
            }
        }
    }

    private void publish(GameSession session, Table table) {
        UUID human = table.phase == Phase.BETTING ? humanAt(session, table.turn) : null;
        String title = title(session, table, null);
        String round = "Round " + table.round + "/" + table.rules.rounds();
        List<String> details = new ArrayList<>();
        details.add(round + " • " + table.rules.summary());
        details.addAll(standings(session, table, null));
        List<MenuOption> options = new ArrayList<>();
        options.add(new MenuOption("status", title, details));
        int spinMs = table.phase == Phase.SPINNING ? table.spinMs : 0;
        options.add(new MenuOption("board", (table.phase == Phase.BETTING ? table.round - 1 : table.round)
                + ":" + table.pocket + ":" + spinMs, table.seats.stream().flatMap(seat -> seat.bets.stream())
                .map(RouletteBet::target).distinct().toList()));
        if (human != null) {
            Seat seat = table.seats.get(table.turn);
            String prefix = "r:" + table.revision + ":";
            options.add(new MenuOption(prefix + "confirm", seat.bets.isEmpty() ? "Pass" : "Lock " + seat.stake() + " chips", List.of()));
            if (!seat.bets.isEmpty()) options.add(new MenuOption(prefix + "undo", "Undo last wager", List.of()));
            for (int chip : chipOptions(table.rules, seat)) {
                options.add(new MenuOption(prefix + "chip:" + chip, (chip == table.chip ? "Selected: " : "Chip: ") + chip,
                        List.of("Select wager size")));
            }
            if (table.chip <= available(table.rules, seat)) {
                for (String target : table.targets) {
                    String label = RouletteBet.title(target);
                    if (target.startsWith("n")) label += " (" + RouletteBet.color(Integer.parseInt(target.substring(1))) + ")";
                    options.add(new MenuOption(prefix + "bet:" + target, label, List.of("Wager " + table.chip + " chips")));
                }
            }
        }
        updateHud(session, table);
        renderScene(session, human, title, options, ID);
    }

    private String title(GameSession session, Table table, UUID viewer) {
        return switch (table.phase) {
            case BETTING -> plainActor(session, table.turn, viewer)
                    + (viewer != null && viewer.equals(humanAt(session, table.turn)) ? " are betting" : " is betting");
            case SPINNING -> "Dealer is spinning the wheel";
            case RESULT -> "Result: " + pocketLabel(table.pocket);
            case FINISHED -> "Roulette finished";
        };
    }

    private List<String> standings(GameSession session, Table table, UUID viewer) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < table.seats.size(); i++) {
            Seat seat = table.seats.get(i);
            if (seat.departed) continue;
            String line = plainActor(session, i, viewer) + " · " + seat.bankroll + " chips";
            if (table.phase == Phase.RESULT) {
                line += " (" + signed(seat.net) + ")";
            } else if (seat.stake() > 0) {
                line += " · " + seat.stake() + (table.phase == Phase.BETTING && table.turn == i ? " pending" : " locked");
                if (viewer != null && viewer.equals(humanAt(session, i))) {
                    line += " · Last bet: " + RouletteBet.title(seat.bets.getLast().target());
                }
            }
            lines.add(line);
        }
        return lines;
    }

    private void updateHud(GameSession session, Table table) {
        UUID human = table.phase == Phase.BETTING ? humanAt(session, table.turn) : null;
        long remaining = human == null ? 0L : table.timer.remainingMsForSeat(table.turn);
        float progress = human == null ? 1.0f : Math.clamp((float) remaining / (table.rules.betTime() * 1000), 0, 1);
        session.updateMatchHud(human, progress, human != null && remaining <= 5000,
                viewer -> "<gold>Roulette " + table.round + "/" + table.rules.rounds() + "</gold> · "
                        + escapeMini(title(session, table, viewer))
                        + (human != null && human.equals(viewer)
                                ? " · Chip " + table.chip + " · " + ((remaining + 999) / 1000) + "s" : ""),
                viewer -> standings(session, table, viewer).stream().map(AbstractGameModule::escapeMini).toList());
    }

    private static RouletteBet botBet(Table table, Seat seat) {
        var random = ThreadLocalRandom.current();
        String risk = table.rules.botRisk();
        boolean straight = table.rules.betTypes().equals("straight") || (table.rules.betTypes().equals("all")
                && (risk.equals("bold") ? random.nextBoolean() : risk.equals("balanced") && random.nextInt(5) == 0));
        List<String> targets = straight ? NUMBERS : risk.equals("conservative") ? EVEN_MONEY : OUTSIDE;
        int fraction = switch (risk) { case "conservative" -> 20; case "bold" -> 4; default -> 10; };
        int amount = (int) Math.clamp(seat.bankroll / fraction, table.rules.minBet(), available(table.rules, seat));
        return new RouletteBet(targets.get(random.nextInt(targets.size())), amount);
    }

    private static List<Integer> chipOptions(Rules rules, Seat seat) {
        int available = available(rules, seat);
        TreeSet<Integer> amounts = new TreeSet<>();
        if (available >= rules.minBet()) {
            amounts.add(rules.minBet());
            for (int chip : CHIP_VALUES) {
                if (chip >= rules.minBet() && chip <= available) amounts.add(chip);
            }
        }
        return List.copyOf(amounts);
    }

    private static int available(Rules rules, Seat seat) {
        return (int) (Math.min(rules.maxRoundWager(), seat.bankroll) - seat.stake());
    }

    private static boolean canBet(Table table, Seat seat) {
        return !seat.departed && seat.bankroll >= table.rules.minBet();
    }

    private static String signed(long amount) {
        return amount > 0 ? "+" + amount : Long.toString(amount);
    }

    private static String pocketLabel(int pocket) {
        return pocket + " (" + RouletteBet.color(pocket) + ")";
    }

    private enum Phase { BETTING, SPINNING, RESULT, FINISHED }

    private static final class Seat {
        final List<RouletteBet> bets = new ArrayList<>();
        long bankroll;
        long net;
        boolean departed;

        Seat(int bankroll) {
            this.bankroll = bankroll;
        }

        int stake() {
            return bets.stream().mapToInt(RouletteBet::amount).sum();
        }
    }

    private static final class Table {
        final List<Seat> seats;
        final Rules rules;
        final List<String> targets;
        final MatchTimer timer;
        final int spinMs;
        Phase phase = Phase.BETTING;
        int round = 1;
        int turn = -1;
        int revision;
        int chip;
        int pocket = -1;
        EndOutcome pendingEnd;

        Table(int seatCount, Rules rules, int spinMs) {
            this.rules = rules;
            this.spinMs = spinMs;
            seats = IntStream.range(0, seatCount).mapToObj(i -> new Seat(rules.bankroll())).toList();
            List<String> allowed = new ArrayList<>();
            if (!rules.betTypes().equals("outside")) allowed.addAll(NUMBERS);
            if (!rules.betTypes().equals("straight")) allowed.addAll(OUTSIDE);
            targets = List.copyOf(allowed);
            timer = new MatchTimer(MatchTimerConfig.perMove(rules.betTime(), MatchTimerConfig.TimeoutBehavior.AUTO_MOVE), seatCount);
        }
    }

    private record Rules(int rounds, int bankroll, int minBet, int maxRoundWager, int betTime,
                         String betTypes, String botRisk) {
        Rules {
            rounds = Math.clamp(rounds, 1, 20);
            bankroll = Math.clamp(bankroll, 100, 100_000);
            minBet = Math.clamp(minBet, 1, Math.min(500, bankroll));
            maxRoundWager = Math.clamp(maxRoundWager, minBet, 100_000);
            betTime = Math.clamp(betTime, 5, 120);
            betTypes = allowed(betTypes, "all", List.of("all", "outside", "straight"));
            botRisk = allowed(botRisk, "balanced", List.of("conservative", "balanced", "bold"));
        }

        Rules withOverrides(Map<String, String> overrides) {
            return new Rules(number(overrides.get("roulette-rounds"), rounds),
                    number(overrides.get("roulette-bankroll"), bankroll),
                    number(overrides.get("roulette-min-bet"), minBet),
                    number(overrides.get("roulette-max-wager"), maxRoundWager),
                    number(overrides.get("roulette-bet-time"), betTime),
                    allowed(overrides.get("roulette-bet-types"), betTypes, List.of("all", "outside", "straight")),
                    allowed(overrides.get("roulette-bot-risk"), botRisk, List.of("conservative", "balanced", "bold")));
        }

        String summary() {
            return rounds + " rounds · " + bankroll + " starting chips · " + minBet + " minimum bet · "
                    + maxRoundWager + " max per round · " + betTime + "s per seat · " + betTypes + " bets · " + botRisk + " bots";
        }

        static int number(String raw, int fallback) {
            if (raw == null) return fallback;
            try {
                return Integer.parseInt(raw);
            } catch (NumberFormatException ex) {
                return fallback;
            }
        }

        private static String allowed(String raw, String fallback, List<String> choices) {
            return raw != null && choices.contains(raw) ? raw : fallback;
        }
    }
}
