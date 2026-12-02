package io.github.tis199.gamecraft.blackjack;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Casino Blackjack (21) for 1–6 players against the Casino Dealer.
 *
 * <p>Supports Solo vs Dealer, vs Computer tablemates, and Multiplayer rooms with host-customizable
 * rounds, starting bankroll, deck shoe size, dealer soft-17 rule (S17/H17), and late surrender.
 * Includes full betting chips, Natural Blackjack (3:2), Hit, Stand, Double Down, Split Pairs,
 * Insurance (2:1), and Late Surrender.</p>
 */
public final class BlackjackModule extends AbstractGameModule {
    private static final int[] CHIP_DENOMS = {10, 25, 50, 100, 250};

    private final Map<UUID, BlackjackTable> tables = new ConcurrentHashMap<>();
    private volatile int defaultRounds = 5;
    private volatile int defaultBankroll = 1000;
    private volatile int defaultMinBet = 10;
    private volatile int defaultDecks = 6;
    private volatile boolean defaultHitsSoft17 = false;
    private volatile boolean defaultAllowSurrender = true;
    private volatile long botDelayMs = 900L;

    @Override
    public void onLoad(GameModuleContext context) {
        super.onLoad(context);
        var cfg = context.configuration();
        defaultRounds = Math.clamp(cfg.getInt("rounds", 5), 1, 20);
        defaultBankroll = Math.clamp(cfg.getInt("starting-bankroll", 1000), 100, 100_000);
        defaultMinBet = Math.clamp(cfg.getInt("min-bet", 10), 5, 500);
        defaultDecks = Math.clamp(cfg.getInt("decks", 6), 1, 8);
        defaultHitsSoft17 = cfg.getBoolean("dealer-hits-soft-17", false);
        defaultAllowSurrender = cfg.getBoolean("allow-surrender", true);
        botDelayMs = Math.clamp(cfg.getLong("bot-delay-ms", 900L), 0L, 10_000L);
    }

    @Override
    public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("blackjack", "Blackjack", "0.1.0", 1,
                "Casino Blackjack (21) with betting, split, double down, insurance, surrender, and host-customizable rules for 1–6 players.");
    }

    @Override public int minPlayers() { return 1; }
    @Override public int maxPlayers() { return 6; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }

    @Override
    public boolean onPlayerForfeit(GameSession session, UUID playerId) {
        BlackjackTable table = tables.get(session.sessionId());
        if (table == null || session.totalPlayers() <= 1) return false;
        boolean reprompt = false;
        synchronized (table) {
            if (isInactive(session)) return true;
            int seat = findSeat(session, playerId);
            if (seat < 0 || table.eliminated[seat]) return false;
            table.eliminated[seat] = true;
            table.hands.get(seat).clear();
            broadcastPersonalized(session, viewer ->
                    "<#FF8787>🏳</#FF8787> " + coloredActor(session, seat, viewer, null, null)
                            + " <#ADB5BD>cashed out early and left the Blackjack table.</#ADB5BD>");
            if (activeSeatsCount(table) == 0) {
                session.end(null);
                return true;
            }
            if (activeHumanSeatsCount(session, table) == 0 && activeSeatsCount(table) == 1) {
                int lastSeat = firstActiveSeat(table);
                session.end(humanAt(session, lastSeat), plainActor(session, lastSeat, null));
                return true;
            }
            if (table.turn == seat) {
                advanceAfterSeatChange(session, table);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
        return true;
    }

    @Override
    public void onSessionStart(GameSession session) {
        Map<String, String> props = session.properties();
        int rounds = parseIntProp(props.get("bj-rounds"), defaultRounds, 1, 20);
        int bankroll = parseIntProp(props.get("bj-bankroll"), defaultBankroll, 100, 100_000);
        int decks = parseIntProp(props.get("bj-decks"), defaultDecks, 1, 8);
        boolean hitsSoft17 = parseSoft17Prop(props.get("bj-soft17"), defaultHitsSoft17);
        boolean allowSurrender = parseBoolProp(props.get("bj-surrender"), defaultAllowSurrender);
        int minBet = Math.min(defaultMinBet, bankroll);

        BlackjackTable table = new BlackjackTable(
                session.totalPlayers(), rounds, bankroll, minBet, decks, hitsSoft17, allowSurrender,
                createMatchTimer(session));
        tables.put(session.sessionId(), table);
        table.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, table.timer,
                () -> refreshTimerHud(session, table),
                seat -> handleTimeout(session, table, seat));

        broadcastPersonalized(session, viewer -> {
            StringBuilder roster = new StringBuilder();
            for (int s = 0; s < session.totalPlayers(); s++) {
                if (s > 0) roster.append(" <dark_gray>•</dark_gray> ");
                roster.append(coloredActor(session, s, viewer, null, null));
            }
            return "<gradient:#51CF66:#FFD43B><bold>🎰 Blackjack Started!</bold></gradient> " + roster
                    + " <dark_gray>•</dark_gray> <#FFD43B>" + table.rulesLabel() + "</#FFD43B>"
                    + timerAnnouncementTag(session, table.timer);
        });
        toastPersonalized(session, "table-blackjack",
                viewer -> "<#FFD43B><bold>🎰 Casino Blackjack!</bold></#FFD43B>",
                viewer -> table.rounds + " rounds • $" + table.startingBankroll + " chips • "
                        + (table.dealerHitsSoft17 ? "H17" : "S17"),
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("blackjack") || isInactive(session)) return;
        BlackjackTable table = tables.get(session.sessionId());
        if (table == null) return;
        boolean changed = false;
        synchronized (table) {
            if (isInactive(session)) return;
            String choice = action.data().getOrDefault("choice", "");

            if (table.phase == Phase.ROUND_END) {
                if (choice.equals("deal")) {
                    // Any active human can advance to the next round
                    int seat = findSeat(session, action.playerId());
                    if (seat < 0 || table.eliminated[seat]) return;
                    beginNextRound(session, table);
                    changed = true;
                }
            } else {
                if (table.eliminated[table.turn] || !action.playerId().equals(humanAt(session, table.turn))) return;
                changed = applySeatChoice(session, table, table.turn, choice);
            }
        }
        if (changed && !isInactive(session)) prompt(session);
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

    private boolean applySeatChoice(GameSession session, BlackjackTable table, int seat, String choice) {
        if (table.phase == Phase.BETTING) {
            int betAmount;
            if (choice.equals("rebet")) {
                betAmount = Math.min(table.chips[seat], Math.max(table.minBet, table.lastBet[seat]));
            } else if (choice.equals("bet:allin")) {
                betAmount = table.chips[seat];
            } else if (choice.startsWith("bet:")) {
                betAmount = parsePositive(choice.substring(4));
            } else {
                return false;
            }
            if (betAmount < table.minBet || betAmount > table.chips[seat]) {
                UUID h = humanAt(session, seat);
                if (h != null) tell(session, h, "<#FF6B6B>Bet must be between $" + table.minBet + " and $" + table.chips[seat] + ".</#FF6B6B>");
                return false;
            }
            placeBet(session, table, seat, betAmount);
            return true;
        }

        if (table.phase == Phase.INSURANCE) {
            if (choice.equals("insurance:yes")) {
                int cost = Math.max(1, table.hands.get(seat).get(0).bet / 2);
                if (table.chips[seat] < cost) return false;
                table.chips[seat] -= cost;
                table.insuranceBet[seat] = cost;
                table.lastActionText = plainActor(session, seat, null) + " bought $" + cost + " Insurance";
                broadcastPersonalized(session, viewer ->
                        "<#63E6BE>🎰</#63E6BE> " + coloredActor(session, seat, viewer, null, null)
                                + " <#63E6BE>took <bold>$" + cost + " Insurance</bold>.</#63E6BE>");
                advanceInsuranceSeat(session, table);
                return true;
            } else if (choice.equals("insurance:no")) {
                table.insuranceBet[seat] = 0;
                table.lastActionText = plainActor(session, seat, null) + " declined Insurance";
                advanceInsuranceSeat(session, table);
                return true;
            }
            return false;
        }

        if (table.phase == Phase.PLAYER_TURN) {
            List<Hand> seatHands = table.hands.get(seat);
            if (table.handIndex < 0 || table.handIndex >= seatHands.size()) return false;
            Hand hand = seatHands.get(table.handIndex);
            if (hand.done) return false;

            return switch (choice) {
                case "hit" -> {
                    Card drawn = table.drawCard();
                    hand.cards.add(drawn);
                    int val = hand.bestValue();
                    session.playSound(null, "minecraft:item.book.page_turn", 0.8f, 1.15f);
                    if (val > 21) {
                        hand.busted = true;
                        hand.done = true;
                        table.lastActionText = plainActor(session, seat, null) + " drew " + drawn.label() + " and BUSTED (" + val + ")";
                        broadcastPersonalized(session, viewer ->
                                "<#FF6B6B>💥</#FF6B6B> " + coloredActor(session, seat, viewer, null, null)
                                        + " <#ADB5BD>hit</#ADB5BD> " + cardMini(drawn) + " <#FF6B6B>— <bold>BUST (" + val + ")</bold>!</#FF6B6B>");
                        toastPersonalized(session, cardModelKey(drawn),
                                viewer -> "<#FF6B6B><bold>💥 BUST (" + val + ")!</bold></#FF6B6B>",
                                viewer -> plainActor(session, seat, viewer) + " drew " + drawn.label(),
                                "warning");
                        advancePlayerTurn(session, table);
                    } else if (val == 21) {
                        hand.done = true;
                        table.lastActionText = plainActor(session, seat, null) + " hit " + drawn.label() + " for 21!";
                        broadcastPersonalized(session, viewer ->
                                "<#51CF66>✦</#51CF66> " + coloredActor(session, seat, viewer, null, null)
                                        + " <#ADB5BD>hit</#ADB5BD> " + cardMini(drawn) + " <#51CF66>for <bold>21</bold>!</#51CF66>");
                        advancePlayerTurn(session, table);
                    } else {
                        table.lastActionText = plainActor(session, seat, null) + " hit " + drawn.label() + " (" + val + ")";
                        broadcastPersonalized(session, viewer ->
                                "🃏 " + coloredActor(session, seat, viewer, null, null)
                                        + " <#ADB5BD>hit</#ADB5BD> " + cardMini(drawn) + " <dark_gray>(total " + val + ")</dark_gray>");
                        table.timer.onMoveCompleted(seat, System.nanoTime());
                        table.timer.startTurn(seat, humanAt(session, seat) != null, System.nanoTime());
                    }
                    yield true;
                }
                case "stand" -> {
                    hand.done = true;
                    int val = hand.bestValue();
                    table.lastActionText = plainActor(session, seat, null) + " stood on " + val;
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>✋</#FFD43B> " + coloredActor(session, seat, viewer, null, null)
                                    + " <#ADB5BD>stood on</#ADB5BD> <#FFD43B><bold>" + val + "</bold></#FFD43B>.");
                    advancePlayerTurn(session, table);
                    yield true;
                }
                case "double" -> {
                    if (!canDouble(table, seat, hand)) yield false;
                    table.chips[seat] -= hand.bet;
                    hand.bet *= 2;
                    hand.doubled = true;
                    Card drawn = table.drawCard();
                    hand.cards.add(drawn);
                    int val = hand.bestValue();
                    if (val > 21) hand.busted = true;
                    hand.done = true;
                    session.playSound(null, "minecraft:item.book.page_turn", 0.85f, 1.25f);
                    table.lastActionText = plainActor(session, seat, null) + " doubled ($" + hand.bet + ") -> " + drawn.label() + " (" + val + (hand.busted ? " BUST" : "") + ")";
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>💰</#FFD43B> " + coloredActor(session, seat, viewer, null, null)
                                    + " <#FFD43B><bold>DOUBLED DOWN ($" + hand.bet + ")</bold></#FFD43B> <#ADB5BD>and drew</#ADB5BD> "
                                    + cardMini(drawn) + (hand.busted ? " <#FF6B6B>— BUST (" + val + ")!</#FF6B6B>" : " <#51CF66>(" + val + ")</#51CF66>"));
                    advancePlayerTurn(session, table);
                    yield true;
                }
                case "split" -> {
                    if (!canSplit(table, seat, seatHands, hand)) yield false;
                    table.chips[seat] -= hand.bet;
                    Card secondCard = hand.cards.remove(1);
                    Hand splitHand = new Hand(hand.bet);
                    splitHand.cards.add(secondCard);
                    splitHand.fromSplit = true;
                    hand.fromSplit = true;
                    hand.cards.add(table.drawCard());
                    splitHand.cards.add(table.drawCard());
                    seatHands.add(splitHand);
                    session.playSound(null, "minecraft:item.book.page_turn", 0.85f, 1.05f);
                    table.lastActionText = plainActor(session, seat, null) + " split pairs ($" + hand.bet + " x2)";
                    broadcastPersonalized(session, viewer ->
                            "<#74C0FC>🃏</#74C0FC> " + coloredActor(session, seat, viewer, null, null)
                                    + " <#74C0FC><bold>SPLIT</bold></#74C0FC> <#ADB5BD>into two $" + hand.bet + " hands!</#ADB5BD>");
                    if (hand.bestValue() == 21) {
                        hand.done = true;
                        advancePlayerTurn(session, table);
                    } else {
                        table.timer.onMoveCompleted(seat, System.nanoTime());
                        table.timer.startTurn(seat, humanAt(session, seat) != null, System.nanoTime());
                    }
                    yield true;
                }
                case "surrender" -> {
                    if (!canSurrender(table, seatHands, hand)) yield false;
                    int refund = hand.bet / 2;
                    table.chips[seat] += refund;
                    hand.surrendered = true;
                    hand.done = true;
                    table.lastActionText = plainActor(session, seat, null) + " surrendered (+$" + refund + " back)";
                    broadcastPersonalized(session, viewer ->
                            "<#ADB5BD>🏳</#ADB5BD> " + coloredActor(session, seat, viewer, null, null)
                                    + " <#ADB5BD>surrendered and recovered <bold>$" + refund + "</bold>.</#ADB5BD>");
                    advancePlayerTurn(session, table);
                    yield true;
                }
                default -> false;
            };
        }
        return false;
    }

    private void placeBet(GameSession session, BlackjackTable table, int seat, int amount) {
        table.chips[seat] -= amount;
        table.lastBet[seat] = amount;
        List<Hand> seatHands = table.hands.get(seat);
        seatHands.clear();
        seatHands.add(new Hand(amount));
        table.betPlaced[seat] = true;
        table.lastActionText = plainActor(session, seat, null) + " wagered $" + amount;
        session.playSound(null, "minecraft:entity.experience_orb.pickup", 0.65f, 1.3f);
        broadcastPersonalized(session, viewer ->
                "<#FFD43B>💰</#FFD43B> " + coloredActor(session, seat, viewer, null, null)
                        + " <#ADB5BD>wagered</#ADB5BD> <#FFD43B><bold>$" + amount + "</bold></#FFD43B>");

        int nextBetSeat = nextUnbetSeat(table, seat);
        if (nextBetSeat >= 0) {
            table.timer.onMoveCompleted(seat, System.nanoTime());
            table.turn = nextBetSeat;
            table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
        } else {
            dealRound(session, table);
        }
    }

    private void dealRound(GameSession session, BlackjackTable table) {
        table.dealerHand.clear();
        table.dealerHoleRevealed = false;
        java.util.Arrays.fill(table.insuranceBet, 0);
        java.util.Arrays.fill(table.insuranceDecided, false);

        // Deal 2 cards to each betting seat and 2 to the Dealer (classic order)
        for (int pass = 0; pass < 2; pass++) {
            for (int s = 0; s < table.seatCount; s++) {
                if (table.betPlaced[s] && !table.hands.get(s).isEmpty()) {
                    table.hands.get(s).get(0).cards.add(table.drawCard());
                }
            }
            table.dealerHand.add(table.drawCard());
        }
        session.playSound(null, "minecraft:item.book.page_turn", 0.9f, 1.0f);

        // Mark natural blackjacks immediately
        for (int s = 0; s < table.seatCount; s++) {
            if (!table.betPlaced[s] || table.hands.get(s).isEmpty()) continue;
            Hand h = table.hands.get(s).get(0);
            if (h.isNaturalBlackjack()) {
                h.done = true;
                int bjSeat = s;
                broadcastPersonalized(session, viewer ->
                        "<gradient:#FFD43B:#51CF66><bold>✦ BLACKJACK (21)!</bold></gradient> "
                                + coloredActor(session, bjSeat, viewer, null, null)
                                + " <#FFD43B>dealt " + h.cardsText() + "!</#FFD43B>");
                toastPersonalized(session, "blackjack-chip-250",
                        viewer -> "<#FFD43B><bold>✦ NATURAL BLACKJACK!</bold></#FFD43B>",
                        viewer -> plainActor(session, bjSeat, viewer) + " hit 21 on the deal (3:2 payout)!",
                        "goal");
            }
        }

        Card dealerUp = table.dealerHand.get(0);
        broadcastPersonalized(session, viewer ->
                "🎰 <#FFD43B><bold>Round " + table.round + "/" + table.rounds + " Dealt!</bold></#FFD43B> "
                        + "<#ADB5BD>Dealer shows</#ADB5BD> " + cardMini(dealerUp));

        // Offer Insurance if dealer upcard is an Ace and at least one betting seat can afford half-bet insurance
        if (dealerUp.rank == 1) {
            int firstIns = nextInsuranceSeat(table, -1);
            if (firstIns >= 0) {
                table.phase = Phase.INSURANCE;
                table.turn = firstIns;
                table.lastActionText = "Dealer shows Ace — Insurance open";
                table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
                return;
            }
        }

        // Dealer peek for natural Blackjack on Ace or 10-value upcard
        if (isDealerNaturalBlackjack(table)) {
            table.dealerHoleRevealed = true;
            table.lastActionText = "Dealer flipped Natural Blackjack (21)!";
            settleRound(session, table);
            return;
        }

        enterPlayerTurns(session, table);
    }

    private void advanceInsuranceSeat(GameSession session, BlackjackTable table) {
        table.insuranceDecided[table.turn] = true;
        int next = nextInsuranceSeat(table, table.turn);
        if (next >= 0) {
            table.timer.onMoveCompleted(table.turn, System.nanoTime());
            table.turn = next;
            table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
            return;
        }
        // All seats decided insurance -> dealer peeks
        if (isDealerNaturalBlackjack(table)) {
            table.dealerHoleRevealed = true;
            for (int s = 0; s < table.seatCount; s++) {
                if (table.insuranceBet[s] > 0) {
                    int payout = table.insuranceBet[s] * 3; // original stake + 2:1 win
                    table.chips[s] += payout;
                    int insSeat = s;
                    int won = table.insuranceBet[s] * 2;
                    broadcastPersonalized(session, viewer ->
                            "<#51CF66>💰 Insurance Paid!</#51CF66> " + coloredActor(session, insSeat, viewer, null, null)
                                    + " <#51CF66>won +$" + won + " on Insurance!</#51CF66>");
                }
            }
            table.lastActionText = "Dealer had Natural Blackjack!";
            settleRound(session, table);
            return;
        }
        // Dealer does NOT have blackjack -> insurance bets lose, continue to player turns
        boolean anyIns = false;
        for (int b : table.insuranceBet) if (b > 0) { anyIns = true; break; }
        if (anyIns) {
            session.broadcastMessage("<#ADB5BD>Dealer peeks — no Blackjack. Insurance bets collected.</#ADB5BD>");
        }
        enterPlayerTurns(session, table);
    }

    private void enterPlayerTurns(GameSession session, BlackjackTable table) {
        table.phase = Phase.PLAYER_TURN;
        table.turn = 0;
        table.handIndex = 0;
        if (!locateNextPlayableHand(table, 0, 0)) {
            playDealerAndSettle(session, table);
            return;
        }
        table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
    }

    private void advancePlayerTurn(GameSession session, BlackjackTable table) {
        table.timer.onMoveCompleted(table.turn, System.nanoTime());
        if (locateNextPlayableHand(table, table.turn, table.handIndex + 1)) {
            table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
            return;
        }
        playDealerAndSettle(session, table);
    }

    private boolean locateNextPlayableHand(BlackjackTable table, int startSeat, int startHandIdx) {
        for (int s = startSeat; s < table.seatCount; s++) {
            if (table.eliminated[s] || !table.betPlaced[s]) continue;
            List<Hand> seatHands = table.hands.get(s);
            int hStart = (s == startSeat) ? startHandIdx : 0;
            for (int h = hStart; h < seatHands.size(); h++) {
                if (!seatHands.get(h).done) {
                    table.turn = s;
                    table.handIndex = h;
                    return true;
                }
            }
        }
        return false;
    }

    private void playDealerAndSettle(GameSession session, BlackjackTable table) {
        table.dealerHoleRevealed = true;
        boolean anyLiveHand = false;
        for (int s = 0; s < table.seatCount; s++) {
            if (!table.betPlaced[s]) continue;
            for (Hand h : table.hands.get(s)) {
                if (!h.busted && !h.surrendered && !h.isNaturalBlackjack()) {
                    anyLiveHand = true;
                    break;
                }
            }
        }
        if (anyLiveHand) {
            while (dealerShouldHit(table)) {
                table.dealerHand.add(table.drawCard());
            }
        }
        settleRound(session, table);
    }

    private void settleRound(GameSession session, BlackjackTable table) {
        int dealerVal = handValue(table.dealerHand);
        boolean dealerBust = dealerVal > 21;
        boolean dealerBj = isDealerNaturalBlackjack(table);
        String dealerSummary = cardsListText(table.dealerHand) + " (" + dealerVal
                + (dealerBj ? " BLACKJACK!" : dealerBust ? " BUST!" : "") + ")";

        StringBuilder roundSummary = new StringBuilder();
        roundSummary.append("Dealer: ").append(dealerSummary);

        for (int s = 0; s < table.seatCount; s++) {
            if (!table.betPlaced[s]) continue;
            int net = 0;
            for (Hand h : table.hands.get(s)) {
                if (h.surrendered) {
                    h.outcome = "SURRENDER";
                    net -= (h.bet - h.bet / 2);
                    continue;
                }
                if (h.busted) {
                    h.outcome = "BUST";
                    net -= h.bet;
                    continue;
                }
                int val = h.bestValue();
                if (h.isNaturalBlackjack()) {
                    if (dealerBj) {
                        table.chips[s] += h.bet;
                        h.outcome = "PUSH";
                    } else {
                        int winProfit = (h.bet * 3) / 2;
                        table.chips[s] += h.bet + winProfit;
                        h.outcome = "BLACKJACK +$" + winProfit;
                        net += winProfit;
                    }
                } else if (dealerBj) {
                    h.outcome = "LOSS";
                    net -= h.bet;
                } else if (dealerBust || val > dealerVal) {
                    table.chips[s] += h.bet * 2;
                    h.outcome = "WIN +$" + h.bet;
                    net += h.bet;
                } else if (val == dealerVal) {
                    table.chips[s] += h.bet;
                    h.outcome = "PUSH";
                } else {
                    h.outcome = "LOSS";
                    net -= h.bet;
                }
            }
            int seat = s;
            int finalNet = net;
            int bal = table.chips[s];
            broadcastPersonalized(session, viewer -> {
                String delta = finalNet > 0 ? "<#51CF66><bold>+$" + finalNet + "</bold></#51CF66>"
                        : finalNet < 0 ? "<#FF6B6B>-$" + Math.abs(finalNet) + "</#FF6B6B>"
                        : "<#FFD43B>PUSH ($0)</#FFD43B>";
                return "🎰 " + coloredActor(session, seat, viewer, null, null)
                        + " <dark_gray>→</dark_gray> " + delta
                        + " <dark_gray>(</dark_gray><#FFD43B>Bankroll: $" + bal + "</#FFD43B><dark_gray>)</dark_gray>";
            });
            UUID hUuid = humanAt(session, seat);
            if (hUuid != null) {
                toast(session, hUuid, finalNet > 0 ? "blackjack-chip-100" : "blackjack-shoe",
                        finalNet > 0 ? "<#51CF66><bold>💰 Round Won (+$" + finalNet + ")</bold></#51CF66>"
                                : finalNet < 0 ? "<#FF6B6B><bold>🎰 House Wins (-$" + Math.abs(finalNet) + ")</bold></#FF6B6B>"
                                : "<#FFD43B><bold>🤝 Push (Tie)</bold></#FFD43B>",
                        "<#E9ECEF>Dealer: " + dealerVal + (dealerBust ? " BUST" : "") + " • Chips: $" + bal + "</#E9ECEF>",
                        finalNet > 0 ? "goal" : finalNet < 0 ? "warning" : "info");
            }
        }
        broadcastPersonalized(session, viewer ->
                "<#FFD43B>🃏 Dealer final hand:</#FFD43B> <#E9ECEF>" + escapeMini(dealerSummary) + "</#E9ECEF>");
        table.lastActionText = roundSummary.toString();

        // Check if match is over (final round finished OR no active player can afford minBet)
        boolean anyAffordable = false;
        for (int s = 0; s < table.seatCount; s++) {
            if (!table.eliminated[s] && table.chips[s] >= table.minBet) {
                anyAffordable = true;
                break;
            }
        }
        if (table.round >= table.rounds || !anyAffordable) {
            finishMatch(session, table);
            return;
        }
        table.phase = Phase.ROUND_END;
        int firstHuman = firstActiveHumanSeat(session, table);
        table.turn = firstHuman >= 0 ? firstHuman : firstActiveSeat(table);
        table.timer.startTurn(table.turn, firstHuman >= 0, System.nanoTime());
    }

    private void beginNextRound(GameSession session, BlackjackTable table) {
        table.round++;
        table.dealerHand.clear();
        table.dealerHoleRevealed = false;
        java.util.Arrays.fill(table.betPlaced, false);
        java.util.Arrays.fill(table.insuranceBet, 0);
        java.util.Arrays.fill(table.insuranceDecided, false);
        for (int s = 0; s < table.seatCount; s++) {
            table.hands.get(s).clear();
            if (!table.eliminated[s] && table.chips[s] < table.minBet) {
                table.eliminated[s] = true;
                int outSeat = s;
                broadcastPersonalized(session, viewer ->
                        "<#FF6B6B>💥</#FF6B6B> " + coloredActor(session, outSeat, viewer, null, null)
                                + " <#ADB5BD>ran out of chips and busted out of the table!</#ADB5BD>");
            }
        }
        int firstSeat = nextUnbetSeat(table, -1);
        if (firstSeat < 0) {
            finishMatch(session, table);
            return;
        }
        table.phase = Phase.BETTING;
        table.turn = firstSeat;
        table.handIndex = 0;
        table.lastActionText = "Round " + table.round + "/" + table.rounds + " — Place your bets!";
        table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
    }

    private void finishMatch(GameSession session, BlackjackTable table) {
        if (table.seatCount == 1) {
            int finalChips = table.chips[0];
            int profit = finalChips - table.startingBankroll;
            if (finalChips > table.startingBankroll) {
                session.broadcastMessage("<gradient:#51CF66:#FFD43B><bold>🏆 You Beat the House!</bold></gradient> "
                        + "<#E9ECEF>Finished with <bold>$" + finalChips + "</bold> (+$" + profit + " profit)!</#E9ECEF>");
                session.end(humanAt(session, 0), plainActor(session, 0, null));
            } else if (finalChips == table.startingBankroll) {
                session.broadcastMessage("<#FFD43B><bold>🤝 Break Even!</bold></#FFD43B> "
                        + "<#ADB5BD>Finished right where you started at $" + finalChips + ".</#ADB5BD>");
                session.end(null);
            } else {
                session.broadcastMessage("<#FF6B6B><bold>🎰 The House Wins!</bold></#FF6B6B> "
                        + "<#ADB5BD>Finished with $" + finalChips + " (-$" + Math.abs(profit) + ").</#ADB5BD>");
                session.end(null, "Casino Dealer");
            }
            return;
        }

        int bestSeat = -1;
        int bestChips = Integer.MIN_VALUE;
        boolean tied = false;
        for (int s = 0; s < table.seatCount; s++) {
            int score = table.eliminated[s] ? -1 : table.chips[s];
            if (score > bestChips) {
                bestChips = score;
                bestSeat = s;
                tied = false;
            } else if (score == bestChips) {
                tied = true;
            }
        }
        if (tied || bestSeat < 0) {
            session.broadcastMessage("<#FFD43B><bold>🤝 Blackjack Tie!</bold></#FFD43B> <#ADB5BD>Top players finished tied at $" + Math.max(0, bestChips) + ".</#ADB5BD>");
            session.end(null);
        } else {
            int winnerSeat = bestSeat;
            int chips = Math.max(0, bestChips);
            broadcastPersonalized(session, viewer ->
                    "<gradient:#FFD43B:#51CF66><bold>🏆 Blackjack Champion!</bold></gradient> "
                            + coloredActor(session, winnerSeat, viewer, null, null)
                            + " <#51CF66>wins the table with <bold>$" + chips + "</bold>!</#51CF66>");
            session.end(humanAt(session, winnerSeat), plainActor(session, winnerSeat, null));
        }
    }

    private void prompt(GameSession session) {
        BlackjackTable table = tables.get(session.sessionId());
        if (table == null || isInactive(session)) return;

        int turn;
        UUID activeHuman;
        Phase phase;
        int round;
        int rounds;
        int chips;
        boolean scheduleBot = false;
        List<String> statusLines;
        List<MenuOption> options = new ArrayList<>();

        synchronized (table) {
            if (isInactive(session)) return;
            turn = table.turn;
            phase = table.phase;
            round = table.round;
            rounds = table.rounds;
            chips = table.chips[turn];
            activeHuman = phase == Phase.ROUND_END ? firstActiveHumanUuid(session, table) : humanAt(session, turn);
            statusLines = statusLines(session, table, activeHuman);
            updateHudLocked(session, table, activeHuman);

            if (activeHuman == null) {
                if (!table.botPending) {
                    table.botPending = true;
                    scheduleBot = true;
                }
            } else {
                String statusTitle = "Blackjack • Round " + round + "/" + rounds
                        + " • Chips: $" + chips + " • Phase: " + phase.name();
                options.add(new MenuOption("status", statusTitle, statusLines));

                if (phase == Phase.BETTING) {
                    if (table.lastBet[turn] >= table.minBet && table.lastBet[turn] <= chips) {
                        options.add(new MenuOption("rebet", "Same Bet ($" + table.lastBet[turn] + ")",
                                List.of("Repeat your previous wager")));
                    }
                    for (int denom : CHIP_DENOMS) {
                        if (denom >= table.minBet && denom <= chips) {
                            options.add(new MenuOption("bet:" + denom, "Bet $" + denom,
                                    List.of("Wager $" + denom + " chips")));
                        }
                    }
                    if (chips >= table.minBet) {
                        options.add(new MenuOption("bet:allin", "All In ($" + chips + ")",
                                List.of("Wager your entire $" + chips + " bankroll")));
                    }
                } else if (phase == Phase.INSURANCE) {
                    int cost = Math.max(1, table.hands.get(turn).get(0).bet / 2);
                    options.add(new MenuOption("insurance:yes", "Take Insurance ($" + cost + ")",
                            List.of("Pays 2:1 if Dealer has Blackjack")));
                    options.add(new MenuOption("insurance:no", "No Insurance",
                            List.of("Decline insurance side bet")));
                } else if (phase == Phase.PLAYER_TURN) {
                    List<Hand> seatHands = table.hands.get(turn);
                    if (table.handIndex >= 0 && table.handIndex < seatHands.size()) {
                        Hand hand = seatHands.get(table.handIndex);
                        options.add(new MenuOption("hit", "Hit (+1 Card)",
                                List.of("Current hand: " + hand.cardsText() + " (" + hand.bestValue() + ")")));
                        options.add(new MenuOption("stand", "Stand (" + hand.bestValue() + ")",
                                List.of("Keep your current total")));
                        if (canDouble(table, turn, hand)) {
                            options.add(new MenuOption("double", "Double Down (+$" + hand.bet + ")",
                                    List.of("Double bet, draw 1 card, and stand")));
                        }
                        if (canSplit(table, turn, seatHands, hand)) {
                            options.add(new MenuOption("split", "Split Pair (+$" + hand.bet + ")",
                                    List.of("Play two separate hands")));
                        }
                        if (canSurrender(table, seatHands, hand)) {
                            options.add(new MenuOption("surrender", "Surrender (+$" + (hand.bet / 2) + " back)",
                                    List.of("Fold hand and recover 50% of wager")));
                        }
                    }
                } else if (phase == Phase.ROUND_END) {
                    options.add(new MenuOption("deal", "Deal Round " + (round + 1) + "/" + rounds,
                            List.of("Start the next round of Blackjack")));
                }
            }
        }

        if (activeHuman == null) {
            String cpu = botName(session, turn);
            renderScene(session, null, "⏳ " + cpu + " is acting... • Blackjack",
                    List.of(new MenuOption("status", "Blackjack • Round " + round + "/" + rounds + " • Phase: " + phase.name(),
                            statusLines)), "blackjack");
            if (scheduleBot) {
                scheduleDelayed(session, botDelayMs, () -> botTurn(session, table));
            }
            return;
        }

        String sceneTitle = switch (phase) {
            case BETTING -> "Place Your Bet • Round " + round + "/" + rounds + " ($" + chips + ")";
            case INSURANCE -> "Dealer Ace • Insurance?";
            case PLAYER_TURN -> "Your Hand • Round " + round + "/" + rounds;
            case ROUND_END -> "Round " + round + " Settled • Deal Next!";
        };
        openMenu(session, activeHuman, sceneTitle, options, "blackjack");
    }

    private void botTurn(GameSession session, BlackjackTable table) {
        synchronized (table) {
            table.botPending = false;
            if (isInactive(session)) return;
            if (table.phase == Phase.ROUND_END) {
                beginNextRound(session, table);
            } else {
                int seat = table.turn;
                String choice = chooseBotAction(session, table, seat);
                applySeatChoice(session, table, seat, choice);
            }
        }
        if (!isInactive(session)) prompt(session);
    }

    private String chooseBotAction(GameSession session, BlackjackTable table, int seat) {
        if (table.phase == Phase.BETTING) {
            int bank = table.chips[seat];
            int target = Math.max(table.minBet, Math.min(bank, (bank / 12) / 5 * 5));
            int chosen = table.minBet;
            for (int d : CHIP_DENOMS) {
                if (d <= bank && Math.abs(d - target) <= Math.abs(chosen - target)) chosen = d;
            }
            return "bet:" + Math.min(bank, Math.max(table.minBet, chosen));
        }
        if (table.phase == Phase.INSURANCE) {
            return "insurance:no";
        }
        List<Hand> seatHands = table.hands.get(seat);
        if (table.handIndex < 0 || table.handIndex >= seatHands.size()) return "stand";
        Hand hand = seatHands.get(table.handIndex);
        int total = hand.bestValue();
        boolean soft = hand.isSoft();
        int dealerUp = table.dealerHand.isEmpty() ? 10 : table.dealerHand.get(0).blackjackValue();

        // Easy bot occasionally stands early or hits greedily
        if ("easy".equalsIgnoreCase(session.difficulty()) && ThreadLocalRandom.current().nextInt(5) == 0) {
            return total <= 15 ? "hit" : "stand";
        }
        // Basic Strategy
        if (canSplit(table, seat, seatHands, hand)) {
            int pairVal = hand.cards.get(0).blackjackValue();
            if (pairVal == 11 || pairVal == 8) return "split";
            if (pairVal == 9 && dealerUp != 7 && dealerUp <= 9) return "split";
        }
        if (canDouble(table, seat, hand)) {
            if (!soft && total == 11) return "double";
            if (!soft && total == 10 && dealerUp <= 9) return "double";
            if (!soft && total == 9 && dealerUp >= 3 && dealerUp <= 6) return "double";
            if (soft && (total == 17 || total == 18) && dealerUp >= 3 && dealerUp <= 6) return "double";
        }
        if (canSurrender(table, seatHands, hand) && !soft && total == 16 && (dealerUp == 9 || dealerUp >= 10)) {
            return "surrender";
        }
        if (soft) {
            if (total >= 19) return "stand";
            if (total == 18) return dealerUp >= 9 ? "hit" : "stand";
            return "hit";
        }
        if (total >= 17) return "stand";
        if (total >= 13 && dealerUp >= 2 && dealerUp <= 6) return "stand";
        if (total == 12 && dealerUp >= 4 && dealerUp <= 6) return "stand";
        return "hit";
    }

    private void refreshTimerHud(GameSession session, BlackjackTable table) {
        if (isInactive(session)) return;
        synchronized (table) {
            if (isInactive(session)) return;
            UUID active = table.phase == Phase.ROUND_END
                    ? firstActiveHumanUuid(session, table)
                    : humanAt(session, table.turn);
            updateHudLocked(session, table, active);
        }
    }

    void handleTimeout(GameSession session, BlackjackTable table, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (table) {
            if (isInactive(session)) return;
            if (table.phase == Phase.ROUND_END) {
                beginNextRound(session, table);
                reprompt = true;
            } else if (table.turn == timedOutSeat && !table.eliminated[timedOutSeat]) {
                MatchTimerConfig.TimeoutBehavior behavior = table.timer.config().timeoutBehavior();
                if (behavior == MatchTimerConfig.TimeoutBehavior.ELIMINATE && table.seatCount > 1) {
                    table.eliminated[timedOutSeat] = true;
                    table.hands.get(timedOutSeat).clear();
                    broadcastPersonalized(session, viewer ->
                            "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                    + coloredActor(session, timedOutSeat, viewer, null, null)
                                    + " <#FF6B6B>is OUT of the Blackjack table!</#FF6B6B>");
                    if (activeSeatsCount(table) <= 1) {
                        finishMatch(session, table);
                        return;
                    }
                    advanceAfterSeatChange(session, table);
                    reprompt = true;
                } else {
                    String autoChoice = switch (table.phase) {
                        case BETTING -> "bet:" + Math.min(table.chips[timedOutSeat], Math.max(table.minBet, 25));
                        case INSURANCE -> "insurance:no";
                        case PLAYER_TURN -> "stand";
                        default -> "deal";
                    };
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, null, null)
                                    + " <#ADB5BD>auto-selected <bold>" + escapeMini(autoChoice) + "</bold>.</#ADB5BD>");
                    applySeatChoice(session, table, timedOutSeat, autoChoice);
                    reprompt = true;
                }
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void advanceAfterSeatChange(GameSession session, BlackjackTable table) {
        if (table.phase == Phase.BETTING) {
            int next = nextUnbetSeat(table, table.turn);
            if (next >= 0) {
                table.turn = next;
                table.timer.startTurn(table.turn, humanAt(session, table.turn) != null, System.nanoTime());
            } else {
                dealRound(session, table);
            }
        } else if (table.phase == Phase.INSURANCE) {
            advanceInsuranceSeat(session, table);
        } else if (table.phase == Phase.PLAYER_TURN) {
            advancePlayerTurn(session, table);
        }
    }

    private void updateHudLocked(GameSession session, BlackjackTable table, UUID activeHuman) {
        int turn = table.turn;
        int round = table.round;
        int rounds = table.rounds;
        String dealerStr = dealerLine(table);
        String clockTag = table.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + table.timer.formatHudBadge() : "";
        String phaseStr = switch (table.phase) {
            case BETTING -> "<#FFD43B>Place Bet</#FFD43B>";
            case INSURANCE -> "<#63E6BE>Insurance</#63E6BE>";
            case PLAYER_TURN -> "<#51CF66>Hit / Stand</#51CF66>";
            case ROUND_END -> "<#74C0FC>Click Deal</#74C0FC>";
        };
        boolean[] elimSnap = table.eliminated.clone();
        int[] chipsSnap = table.chips.clone();
        String[] handSummaries = new String[table.seatCount];
        for (int s = 0; s < table.seatCount; s++) {
            handSummaries[s] = seatHandsShort(table.hands.get(s));
        }

        session.updateMatchHud(activeHuman, table.timer.activeProgress(), table.timer.isUrgent(),
                viewer -> (viewer != null && viewer.equals(activeHuman)
                        ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold>"
                        : "<#FFD43B>⏳</#FFD43B> " + coloredActor(session, turn, viewer, null, null))
                        + " <dark_gray>•</dark_gray> <#FFD43B>R" + round + "/" + rounds + "</#FFD43B>"
                        + " <dark_gray>•</dark_gray> " + phaseStr
                        + " <dark_gray>•</dark_gray> <#E9ECEF>" + escapeMini(dealerStr) + "</#E9ECEF>" + clockTag,
                viewer -> {
                    List<String> lines = new ArrayList<>();
                    lines.add("<#FFD43B>🎰 " + escapeMini(dealerStr) + "</#FFD43B>");
                    for (int s = 0; s < table.seatCount; s++) {
                        if (elimSnap[s]) {
                            lines.add("<dark_gray>✕ </dark_gray>" + coloredActor(session, s, viewer, null, null) + " <#FF6B6B>OUT</#FF6B6B>");
                            continue;
                        }
                        String prefix = s == turn ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>";
                        lines.add(prefix + coloredActor(session, s, viewer, null, null)
                                + " <dark_gray>—</dark_gray> <#FFD43B>$" + chipsSnap[s] + "</#FFD43B>"
                                + (handSummaries[s].isEmpty() ? "" : " <dark_gray>•</dark_gray> <#E9ECEF>" + escapeMini(handSummaries[s]) + "</#E9ECEF>")
                                + table.timer.formatSeatClockMini(s));
                    }
                    return lines;
                });
    }

    private List<String> statusLines(GameSession session, BlackjackTable table, UUID viewerId) {
        List<String> lines = new ArrayList<>();
        lines.add("Rules: " + table.rulesLabel());
        lines.add(dealerLine(table));
        if (!table.lastActionText.isEmpty()) {
            lines.add("Last: " + table.lastActionText);
        }
        for (int s = 0; s < table.seatCount; s++) {
            String activeMark = (s == table.turn && table.phase != Phase.ROUND_END) ? "> " : "";
            String who = plainActor(session, s, viewerId);
            if (table.eliminated[s]) {
                lines.add(activeMark + "Seat " + (s + 1) + " • " + who + " • OUT");
                continue;
            }
            List<Hand> hs = table.hands.get(s);
            if (hs.isEmpty()) {
                lines.add(activeMark + "Seat " + (s + 1) + " • " + who + " • $" + table.chips[s] + " • Waiting bet");
            } else {
                StringBuilder sb = new StringBuilder();
                sb.append(activeMark).append("Seat ").append(s + 1).append(" • ").append(who)
                        .append(" • $").append(table.chips[s]).append(" • ");
                for (int hIdx = 0; hIdx < hs.size(); hIdx++) {
                    if (hIdx > 0) sb.append(" | ");
                    Hand h = hs.get(hIdx);
                    boolean curH = s == table.turn && table.phase == Phase.PLAYER_TURN && hIdx == table.handIndex;
                    sb.append(curH ? "*" : "").append("Bet $").append(h.bet)
                            .append(" [").append(h.cardsText()).append("] (").append(h.bestValue()).append(")");
                    if (!h.outcome.isEmpty()) sb.append(" ").append(h.outcome);
                }
                lines.add(sb.toString());
            }
        }
        return lines;
    }

    private static String dealerLine(BlackjackTable table) {
        if (table.dealerHand.isEmpty()) return "Dealer: Waiting for bets";
        if (!table.dealerHoleRevealed && table.dealerHand.size() >= 2) {
            Card up = table.dealerHand.get(0);
            return "Dealer: [" + up.label() + ", ??] (" + up.blackjackValue() + "+)";
        }
        int val = handValue(table.dealerHand);
        String tag = isDealerNaturalBlackjack(table) ? " • BLACKJACK!" : val > 21 ? " • BUST!" : "";
        return "Dealer: [" + cardsListText(table.dealerHand) + "] (" + val + tag + ")";
    }

    private static String seatHandsShort(List<Hand> hands) {
        if (hands.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hands.size(); i++) {
            if (i > 0) sb.append(" | ");
            Hand h = hands.get(i);
            sb.append(h.cardsText()).append(" (").append(h.bestValue()).append(")");
        }
        return sb.toString();
    }

    private static boolean canDouble(BlackjackTable table, int seat, Hand hand) {
        return hand.cards.size() == 2 && !hand.done && table.chips[seat] >= hand.bet;
    }

    private static boolean canSplit(BlackjackTable table, int seat, List<Hand> seatHands, Hand hand) {
        return seatHands.size() == 1 && hand.cards.size() == 2 && !hand.done
                && hand.cards.get(0).blackjackValue() == hand.cards.get(1).blackjackValue()
                && table.chips[seat] >= hand.bet;
    }

    private static boolean canSurrender(BlackjackTable table, List<Hand> seatHands, Hand hand) {
        return table.allowSurrender && seatHands.size() == 1 && hand.cards.size() == 2 && !hand.fromSplit && !hand.done;
    }

    private static boolean isDealerNaturalBlackjack(BlackjackTable table) {
        return table.dealerHand.size() == 2 && handValue(table.dealerHand) == 21;
    }

    private static boolean dealerShouldHit(BlackjackTable table) {
        int val = handValue(table.dealerHand);
        if (val < 17) return true;
        return val == 17 && table.dealerHitsSoft17 && isSoftHand(table.dealerHand);
    }

    private int nextUnbetSeat(BlackjackTable table, int after) {
        for (int s = after + 1; s < table.seatCount; s++) {
            if (!table.eliminated[s] && !table.betPlaced[s] && table.chips[s] >= table.minBet) return s;
        }
        return -1;
    }

    private int nextInsuranceSeat(BlackjackTable table, int after) {
        for (int s = after + 1; s < table.seatCount; s++) {
            if (table.eliminated[s] || !table.betPlaced[s] || table.insuranceDecided[s]) continue;
            List<Hand> hs = table.hands.get(s);
            if (!hs.isEmpty() && table.chips[s] >= Math.max(1, hs.get(0).bet / 2)) return s;
        }
        return -1;
    }

    private int activeSeatsCount(BlackjackTable table) {
        int c = 0;
        for (boolean e : table.eliminated) if (!e) c++;
        return c;
    }

    private int activeHumanSeatsCount(GameSession session, BlackjackTable table) {
        int c = 0;
        for (int s = 0; s < table.seatCount; s++) {
            if (!table.eliminated[s] && humanAt(session, s) != null) c++;
        }
        return c;
    }

    private int firstActiveSeat(BlackjackTable table) {
        for (int s = 0; s < table.seatCount; s++) if (!table.eliminated[s]) return s;
        return 0;
    }

    private int firstActiveHumanSeat(GameSession session, BlackjackTable table) {
        for (int s = 0; s < table.seatCount; s++) {
            if (!table.eliminated[s] && humanAt(session, s) != null) return s;
        }
        return -1;
    }

    private UUID firstActiveHumanUuid(GameSession session, BlackjackTable table) {
        int s = firstActiveHumanSeat(session, table);
        return s >= 0 ? humanAt(session, s) : null;
    }

    private int findSeat(GameSession session, UUID playerId) {
        for (int s = 0; s < session.totalPlayers(); s++) {
            if (playerId != null && playerId.equals(humanAt(session, s))) return s;
        }
        return -1;
    }

    private static int handValue(List<Card> cards) {
        int total = 0;
        int aces = 0;
        for (Card c : cards) {
            if (c.rank == 1) {
                aces++;
                total += 11;
            } else {
                total += Math.min(10, c.rank);
            }
        }
        while (total > 21 && aces > 0) {
            total -= 10;
            aces--;
        }
        return total;
    }

    private static boolean isSoftHand(List<Card> cards) {
        int total = 0;
        int aces = 0;
        for (Card c : cards) {
            if (c.rank == 1) { aces++; total += 11; }
            else total += Math.min(10, c.rank);
        }
        while (total > 21 && aces > 0) {
            total -= 10;
            aces--;
        }
        return aces > 0;
    }

    private static String cardsListText(List<Card> cards) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cards.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(cards.get(i).label());
        }
        return sb.toString();
    }

    private static String cardMini(Card card) {
        String hex = (card.suit == 0 || card.suit == 1) ? "#FF6B6B" : "#F8F9FA";
        return "<bold><" + hex + ">[" + card.label() + "]</" + hex + "></bold>";
    }

    /** Matches resource-packs solitaire-card-0..51 ordering (0=Hearts, 1=Diamonds, 2=Clubs, 3=Spades). */
    private static String cardModelKey(Card card) {
        return "solitaire-card-" + (card.suit * 13 + (card.rank - 1));
    }

    private static int parseIntProp(String raw, int fallback, int min, int max) {
        if (raw == null || raw.isBlank()) return fallback;
        try { return Math.clamp(Integer.parseInt(raw.trim()), min, max); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static boolean parseSoft17Prop(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("hit") || lower.equals("h17") || lower.equals("true")) return true;
        if (lower.equals("stand") || lower.equals("s17") || lower.equals("false")) return false;
        return fallback;
    }

    private static boolean parseBoolProp(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("true") || lower.equals("yes") || lower.equals("on")) return true;
        if (lower.equals("false") || lower.equals("no") || lower.equals("off")) return false;
        return fallback;
    }

    private static int parsePositive(String raw) {
        try { return Integer.parseInt(raw.trim()); } catch (RuntimeException ignored) { return -1; }
    }

    enum Phase { BETTING, INSURANCE, PLAYER_TURN, ROUND_END }

    // Suit ordering matches Solitaire card model textures: 0=Hearts ♥, 1=Diamonds ♦, 2=Clubs ♣, 3=Spades ♠
    record Card(int suit, int rank) {
        int blackjackValue() { return rank == 1 ? 11 : Math.min(10, rank); }
        String rankText() {
            return switch (rank) {
                case 1 -> "A"; case 11 -> "J"; case 12 -> "Q"; case 13 -> "K";
                default -> Integer.toString(rank);
            };
        }
        String suitText() {
            return switch (suit) { case 0 -> "♥"; case 1 -> "♦"; case 2 -> "♣"; default -> "♠"; };
        }
        String label() { return rankText() + suitText(); }
    }

    static final class Hand {
        final List<Card> cards = new ArrayList<>();
        int bet;
        boolean doubled;
        boolean fromSplit;
        boolean busted;
        boolean surrendered;
        boolean done;
        String outcome = "";

        Hand(int bet) {
            this.bet = bet;
        }

        int bestValue() { return handValue(cards); }
        boolean isSoft() { return isSoftHand(cards); }
        boolean isNaturalBlackjack() { return !fromSplit && cards.size() == 2 && bestValue() == 21; }
        String cardsText() { return cardsListText(cards); }
    }

    static final class BlackjackTable {
        final int seatCount;
        final int rounds;
        final int startingBankroll;
        final int minBet;
        final int decks;
        final boolean dealerHitsSoft17;
        final boolean allowSurrender;
        final MatchTimer timer;

        final List<Card> shoe = new ArrayList<>();
        final int cutThreshold;
        final List<Card> dealerHand = new ArrayList<>();
        final List<List<Hand>> hands = new ArrayList<>();
        final int[] chips;
        final int[] lastBet;
        final boolean[] betPlaced;
        final boolean[] eliminated;
        final int[] insuranceBet;
        final boolean[] insuranceDecided;

        int round = 1;
        int turn = 0;
        int handIndex = 0;
        Phase phase = Phase.BETTING;
        boolean dealerHoleRevealed;
        boolean botPending;
        String lastActionText = "";

        BlackjackTable(int seatCount, int rounds, int startingBankroll, int minBet,
                       int decks, boolean dealerHitsSoft17, boolean allowSurrender, MatchTimer timer) {
            this.seatCount = seatCount;
            this.rounds = rounds;
            this.startingBankroll = startingBankroll;
            this.minBet = minBet;
            this.decks = decks;
            this.dealerHitsSoft17 = dealerHitsSoft17;
            this.allowSurrender = allowSurrender;
            this.timer = timer;
            this.cutThreshold = Math.max(15, (decks * 52) / 4);

            this.chips = new int[seatCount];
            this.lastBet = new int[seatCount];
            this.betPlaced = new boolean[seatCount];
            this.eliminated = new boolean[seatCount];
            this.insuranceBet = new int[seatCount];
            this.insuranceDecided = new boolean[seatCount];
            java.util.Arrays.fill(chips, startingBankroll);
            for (int s = 0; s < seatCount; s++) hands.add(new ArrayList<>());
            refillShoe();
        }

        void refillShoe() {
            shoe.clear();
            for (int d = 0; d < decks; d++) {
                for (int suit = 0; suit < 4; suit++) {
                    for (int rank = 1; rank <= 13; rank++) {
                        shoe.add(new Card(suit, rank));
                    }
                }
            }
            Collections.shuffle(shoe);
        }

        Card drawCard() {
            if (shoe.size() < cutThreshold) {
                refillShoe();
            }
            return shoe.remove(shoe.size() - 1);
        }

        String rulesLabel() {
            return rounds + "R • $" + startingBankroll + " • " + (dealerHitsSoft17 ? "H17" : "S17")
                    + " • " + decks + "D" + (allowSurrender ? " • Surrender" : "");
        }
    }
}
