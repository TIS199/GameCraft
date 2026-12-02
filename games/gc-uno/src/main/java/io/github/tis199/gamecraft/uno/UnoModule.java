package io.github.tis199.gamecraft.uno;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.ai.BotPolicy;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** UNO rules with paced bot turns, crystal-clear card play attribution, live TabList HUD, and card toasts. */
public final class UnoModule extends AbstractGameModule {
    private static final long DEFAULT_BOT_DELAY_MS = 1500L;
    private final Map<UUID, UnoGame> games = new ConcurrentHashMap<>();
    private volatile long botDelayMs = DEFAULT_BOT_DELAY_MS;

    @Override
    public void onLoad(GameModuleContext context) {
        super.onLoad(context);
        long configured = context.configuration().getLong("bot-delay-ms", DEFAULT_BOT_DELAY_MS);
        this.botDelayMs = Math.max(0L, Math.min(10_000L, configured));
    }

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("uno", "UNO", "0.1.0", 1,
                "Classic color and number card game for 2–10 players.");
    }
    @Override public int minPlayers() { return 2; }
    @Override public int maxPlayers() { return 10; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }
    @Override public boolean hasPrivateHands() { return true; }

    @Override
    public boolean onPlayerForfeit(GameSession session, UUID playerId) {
        UnoGame game = games.get(session.sessionId());
        if (game == null || session.totalPlayers() <= 2) return false;
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session)) return true;
            int seat = findHumanSeat(session, playerId);
            if (seat < 0 || game.eliminated[seat]) return false;
            game.eliminated[seat] = true;
            game.calledUno[seat] = false;
            List<Card> dropped = game.hands.get(seat);
            if (!dropped.isEmpty()) {
                game.drawPile.addAll(dropped);
                dropped.clear();
                Collections.shuffle(game.drawPile);
            }
            broadcastPersonalized(session, viewer ->
                    "<#FF8787>🏳</#FF8787> " + coloredActor(session, seat, viewer, null, null)
                            + " <#ADB5BD>forfeited and left the UNO table.</#ADB5BD>");
            if (checkEliminationWinner(session, game)) return true;
            if (game.turn == seat) {
                game.pendingWildIndex = -1;
                advanceTurn(session, game, 1);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
        return true;
    }

    @Override
    public void onSessionStart(GameSession session) {
        UnoGame game = new UnoGame(session.totalPlayers(), createMatchTimer(session));
        games.put(session.sessionId(), game);
        game.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, game.timer,
                () -> refreshTimerHud(session, game),
                seat -> handleTimeout(session, game, seat));
        broadcastPersonalized(session, viewer -> {
            StringBuilder roster = new StringBuilder();
            for (int s = 0; s < session.totalPlayers(); s++) {
                if (s > 0) roster.append(" <dark_gray>•</dark_gray> ");
                roster.append(coloredActor(session, s, viewer, null, null));
            }
            return "<gradient:#FF6B6B:#FFD43B><bold>🃏 UNO Started!</bold></gradient> " + roster
                    + " <dark_gray>•</dark_gray> <#ADB5BD>First card:</#ADB5BD> " + colorCardMini(game.top(), game.activeColor)
                    + timerAnnouncementTag(session, game.timer);
        });
        toastPersonalized(session, "table-uno",
                viewer -> "<#FFD43B><bold>🃏 UNO Match Live!</bold></#FFD43B>",
                viewer -> "7 cards dealt • Active color: " + game.activeColor
                        + (game.timer.isEnabled() ? " • " + game.timer.config().compactRuleLabel() : ""),
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("uno") || isInactive(session)) return;
        UnoGame game = games.get(session.sessionId());
        if (game == null) return;
        boolean changed = false;
        synchronized (game) {
            if (isInactive(session)) return;
            if (game.eliminated[game.turn] || !action.playerId().equals(humanAt(session, game.turn))) return;
            String choice = action.data().getOrDefault("choice", "");
            if (choice.equals("uno")) {
                if (game.hands.get(game.turn).size() == 2 && !game.calledUno[game.turn]) {
                    int caller = game.turn;
                    game.calledUno[caller] = true;
                    broadcastPersonalized(session, viewer ->
                            "<bold><#FFD43B>🔥 UNO!</#FFD43B></bold> "
                                    + coloredActor(session, caller, viewer, null, null)
                                    + " <#63E6BE>called UNO!</#63E6BE>");
                    toastPersonalized(session, "uno-call",
                            viewer -> "<#FFD43B><bold>🔥 UNO Called!</bold></#FFD43B>",
                            viewer -> plainActor(session, caller, viewer) + " is down to their final card!",
                            "goal");
                    changed = true;
                }
            } else if (choice.equals("draw")) {
                if (game.drewThisTurn || game.pendingWildIndex >= 0) return;
                Card drawn = draw(game);
                if (drawn == null) {
                    tell(session, action.playerId(), "<#FFD43B>The deck is empty — pass to end your turn.</#FFD43B>");
                    game.drewThisTurn = true;
                    game.drawnIndex = -1;
                } else {
                    game.drewThisTurn = true;
                    game.drawnIndex = game.hands.get(game.turn).size() - 1;
                    tell(session, action.playerId(), "<#ADB5BD>You drew</#ADB5BD> " + colorCardMini(drawn, drawn.color)
                            + (canPlay(drawn, game) ? " <#51CF66>— playable right now!</#51CF66>" : " <#ADB5BD>— click Pass to end turn.</#ADB5BD>"));
                }
                changed = true;
            } else if (choice.equals("pass")) {
                if (!game.drewThisTurn || game.pendingWildIndex >= 0) return;
                int passer = game.turn;
                if (game.drawnIndex < 0) {
                    game.consecutiveEmptyPasses++;
                    if (game.consecutiveEmptyPasses >= activeCount(game)) {
                        finishDeckStalemate(session, game);
                        return;
                    }
                } else {
                    game.consecutiveEmptyPasses = 0;
                }
                recordDrawPass(game, passer);
                broadcastPersonalized(session, viewer ->
                        "🃏 " + coloredActor(session, passer, viewer, null, null) + " <#ADB5BD>drew a card and passed.</#ADB5BD>");
                toastPersonalized(session, "uno-draw-pile",
                        viewer -> "<#ADB5BD><bold>🃏 Drew & Passed</bold></#ADB5BD>",
                        viewer -> plainActor(session, passer, viewer) + " drew a card and passed",
                        "turn");
                session.playSound(null, "minecraft:item.book.page_turn", 0.65f, 0.9f);
                advanceTurn(session, game, 1);
                changed = true;
            } else if (choice.startsWith("play:")) {
                if (game.pendingWildIndex >= 0) return;
                int index = parse(choice.substring(5));
                List<Card> hand = game.hands.get(game.turn);
                if (index < 0 || index >= hand.size() || (game.drewThisTurn && index != game.drawnIndex)) return;
                Card card = hand.get(index);
                if (!canPlay(card, game)) {
                    tell(session, action.playerId(), "<#FF6B6B>That card doesn't match " + game.activeColor + " or " + game.topKind() + ".</#FF6B6B>");
                    return;
                }
                if (card.color == Color.WILD) {
                    game.pendingWildIndex = index;
                    changed = true;
                } else {
                    playCard(session, game, index, card.color);
                    changed = true;
                }
            } else if (choice.startsWith("wild:")) {
                Color color = parseColor(choice.substring(5));
                if (color == null || game.pendingWildIndex < 0) return;
                int index = game.pendingWildIndex;
                game.pendingWildIndex = -1;
                playCard(session, game, index, color);
                changed = true;
            }
        }
        if (changed && !isInactive(session)) prompt(session);
    }

    @Override public void onSessionEnd(GameSession session) { games.remove(session.sessionId()); closeScene(session); }

    @Override
    public void onDisable() {
        games.clear();
        closeScenes();
    }

    private void prompt(GameSession session) {
        UnoGame game = games.get(session.sessionId());
        if (game == null || isInactive(session)) return;

        int turn;
        UUID activeHuman;
        Card topCard;
        Color activeColor;
        boolean pendingWild;
        boolean drewThisTurn;
        int drawnIndex;
        boolean calledUno;
        int cardsPlayed;
        boolean notifyTurn;
        List<Card> handCopy;
        List<String> standingsForBot = null;
        List<String> standingsForHuman = null;
        boolean scheduleBot = false;

        synchronized (game) {
            if (isInactive(session)) return;
            turn = game.turn;
            activeHuman = humanAt(session, turn);
            topCard = game.top();
            activeColor = game.activeColor;
            pendingWild = game.pendingWildIndex >= 0;
            drewThisTurn = game.drewThisTurn;
            drawnIndex = game.drawnIndex;
            calledUno = game.calledUno[turn];
            cardsPlayed = game.cardsPlayed;
            notifyTurn = activeHuman != null && game.lastNotifiedTurn != turn && cardsPlayed > 0;
            game.lastNotifiedTurn = turn;
            handCopy = List.copyOf(game.hands.get(turn));
            if (activeHuman == null) {
                standingsForBot = standingsLines(session, game, null);
                if (!game.botPending) {
                    game.botPending = true;
                    scheduleBot = true;
                }
            } else {
                standingsForHuman = standingsLines(session, game, activeHuman);
            }
            updateHudLocked(session, game, activeHuman);
        }

        if (notifyTurn) {
            String lastLine = lastPlayPlain(session, game, activeHuman);
            toast(session, activeHuman, "uno-wild-" + activeColor.name().toLowerCase(Locale.ROOT),
                    "<#51CF66><bold>🃏 Your Turn in UNO!</bold></#51CF66>",
                    "<#E9ECEF>" + (lastLine.isEmpty()
                            ? "Top: " + topCard.label() + " • Color: " + activeColor
                            : lastLine + " • Color: " + activeColor) + "</#E9ECEF>",
                    "turn");
        }

        if (activeHuman == null) {
            String cpu = botName(session, turn);
            renderScene(session, null, "⏳ " + cpu + " is thinking... • UNO",
                    List.of(new MenuOption("status", "Top: " + topCard.label() + " • Color: " + activeColor,
                            standingsForBot)), "uno");
            if (scheduleBot) {
                scheduleDelayed(session, botDelayMs, () -> botTurn(session, game));
            }
            return;
        }
        if (pendingWild) {
            openColorMenu(session, game, activeHuman, topCard, handCopy);
            return;
        }
        List<MenuOption> options = new ArrayList<>();
        options.add(new MenuOption("status", "Top: " + topCard.label() + " • Color: " + activeColor,
                standingsForHuman));
        boolean canPlayThisTurn = false;
        for (int i = 0; i < handCopy.size(); i++) {
            if ((!drewThisTurn || i == drawnIndex) && canPlayCard(handCopy.get(i), activeColor, topCard.kind)) {
                canPlayThisTurn = true;
                break;
            }
        }
        if (handCopy.size() == 2 && !calledUno && canPlayThisTurn) {
            options.add(new MenuOption("uno", "Call UNO!", List.of("Call before playing down to 1 card!")));
        }
        for (int i = 0; i < handCopy.size(); i++) {
            Card card = handCopy.get(i);
            boolean selectable = (!drewThisTurn || i == drawnIndex) && canPlayCard(card, activeColor, topCard.kind);
            options.add(new MenuOption((selectable ? "play:" : "hand:") + i,
                    (selectable ? "Play " : "Hold ") + card.label(),
                    List.of("Card " + (i + 1) + " of " + handCopy.size())));
        }
        if (!drewThisTurn) {
            options.add(new MenuOption("draw", "Draw a card", List.of()));
        } else {
            options.add(new MenuOption("pass", "Pass turn", List.of()));
        }
        openMenu(session, activeHuman, "UNO • Color: " + activeColor, options, "uno");
    }

    private void refreshTimerHud(GameSession session, UnoGame game) {
        if (isInactive(session)) return;
        synchronized (game) {
            if (isInactive(session)) return;
            updateHudLocked(session, game, humanAt(session, game.turn));
        }
    }

    void forceTimeoutForTest(GameSession session) {
        UnoGame game = games.get(session.sessionId());
        if (game != null) handleTimeout(session, game, game.turn);
    }

    UnoGame gameForTest(GameSession session) {
        return games.get(session.sessionId());
    }

    void handleTimeout(GameSession session, UnoGame game, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session) || game.turn != timedOutSeat || game.eliminated[timedOutSeat]) return;
            MatchTimerConfig.TimeoutBehavior behavior = game.timer.config().timeoutBehavior();
            if (behavior == MatchTimerConfig.TimeoutBehavior.ELIMINATE) {
                game.eliminated[timedOutSeat] = true;
                game.pendingWildIndex = -1;
                game.calledUno[timedOutSeat] = false;
                List<Card> dropped = game.hands.get(timedOutSeat);
                if (!dropped.isEmpty()) {
                    game.drawPile.addAll(dropped);
                    dropped.clear();
                    Collections.shuffle(game.drawPile);
                }
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, null, null)
                                + " <#FF6B6B>is OUT of the game!</#FF6B6B>");
                toastPersonalized(session, "table-uno",
                        viewer -> "<#FF6B6B><bold>⏱ Player Out!</bold></#FF6B6B>",
                        viewer -> plainActor(session, timedOutSeat, viewer) + " ran out of time and is out!",
                        "warning");
                if (checkEliminationWinner(session, game)) return;
                advanceTurn(session, game, 1);
                reprompt = true;
            } else if (behavior == MatchTimerConfig.TimeoutBehavior.AUTO_MOVE) {
                if (game.pendingWildIndex >= 0 && game.pendingWildIndex < game.hands.get(timedOutSeat).size()) {
                    int idx = game.pendingWildIndex;
                    game.pendingWildIndex = -1;
                    Color color = mostCommonColor(game.hands.get(timedOutSeat));
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, null, null)
                                    + " <#ADB5BD>auto-picked</#ADB5BD> " + colorWordMini(color));
                    playCard(session, game, idx, color);
                    reprompt = true;
                } else {
                    List<Card> hand = game.hands.get(timedOutSeat);
                    int playable = -1;
                    for (int i = 0; i < hand.size(); i++) {
                        if ((!game.drewThisTurn || i == game.drawnIndex) && canPlay(hand.get(i), game)) {
                            playable = i;
                            break;
                        }
                    }
                    if (playable >= 0) {
                        if (hand.size() == 2) game.calledUno[timedOutSeat] = true;
                        Card c = hand.get(playable);
                        Color color = c.color == Color.WILD ? mostCommonColor(hand) : c.color;
                        broadcastPersonalized(session, viewer ->
                                "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                        + coloredActor(session, timedOutSeat, viewer, null, null)
                                        + " <#ADB5BD>auto-played</#ADB5BD> " + colorCardMini(c, color));
                        playCard(session, game, playable, color);
                    } else {
                        Card drawn = game.drewThisTurn ? null : drawTo(game, timedOutSeat);
                        if (drawn == null && !game.drewThisTurn) {
                            game.consecutiveEmptyPasses++;
                            if (game.consecutiveEmptyPasses >= activeCount(game)) {
                                finishDeckStalemate(session, game);
                                return;
                            }
                        } else {
                            game.consecutiveEmptyPasses = 0;
                        }
                        recordDrawPass(game, timedOutSeat);
                        broadcastPersonalized(session, viewer ->
                                "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                        + coloredActor(session, timedOutSeat, viewer, null, null)
                                        + " <#ADB5BD>drew a card and passed.</#ADB5BD>");
                        advanceTurn(session, game, 1);
                    }
                    reprompt = true;
                }
            } else {
                // Default UNO behavior: DRAW_CARD — player receives a penalty card and loses their turn!
                game.pendingWildIndex = -1;
                Card penalty = game.drewThisTurn ? null : drawTo(game, timedOutSeat);
                if (penalty == null && !game.drewThisTurn) {
                    game.consecutiveEmptyPasses++;
                    if (game.consecutiveEmptyPasses >= activeCount(game)) {
                        finishDeckStalemate(session, game);
                        return;
                    }
                } else {
                    game.consecutiveEmptyPasses = 0;
                }
                recordDrawPass(game, timedOutSeat);
                UUID timedOutHuman = humanAt(session, timedOutSeat);
                if (timedOutHuman != null && penalty != null) {
                    tell(session, timedOutHuman, "<#FF6B6B>⏱ Time ran out!</#FF6B6B> <#ADB5BD>You received</#ADB5BD> "
                            + colorCardMini(penalty, penalty.color) + " <#ADB5BD>and lost your turn.</#ADB5BD>");
                }
                broadcastPersonalized(session, viewer ->
                        "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                + coloredActor(session, timedOutSeat, viewer, null, null)
                                + (penalty != null
                                ? " <#FF6B6B>received a penalty card and lost their turn!</#FF6B6B>"
                                : " <#ADB5BD>lost their turn!</#ADB5BD>"));
                toastPersonalized(session, "uno-draw-pile",
                        viewer -> "<#FFD43B><bold>⏱ Turn Timed Out!</bold></#FFD43B>",
                        viewer -> plainActor(session, timedOutSeat, viewer) + " received a penalty card!",
                        "warning");
                advanceTurn(session, game, 1);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHudLocked(GameSession session, UnoGame game, UUID activeHuman) {
        int turn = game.turn;
        String dirArrow = game.direction > 0 ? "↻" : "↺";
        String colorBadge = colorWordMini(game.activeColor);
        String clockTag = game.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + game.timer.formatHudBadge() : "";
        Card topCard = game.top();
        Color activeColor = game.activeColor;
        int lastActor = game.lastActorSeat;
        Card lastCard = game.lastPlayedCard;
        Color lastColor = game.lastPlayedColor;
        boolean lastDrawPass = game.lastWasDrawPass;
        String lastSuffix = game.lastEventSuffix;
        boolean[] elimSnap = game.eliminated.clone();
        int[] countsSnap = new int[session.totalPlayers()];
        for (int s = 0; s < countsSnap.length; s++) countsSnap[s] = game.hands.get(s).size();

        session.updateMatchHud(activeHuman, game.timer.activeProgress(), game.timer.isUrgent(),
                viewer -> {
                    String turnPart = viewer != null && viewer.equals(activeHuman)
                            ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold>"
                            : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turn, viewer, null, null);
                    String lastPart = formatLastPlayMini(session, lastActor, lastCard, lastColor, lastDrawPass, lastSuffix, viewer);
                    return turnPart
                            + (lastPart.isEmpty()
                            ? " <dark_gray>•</dark_gray> <#ADB5BD>Top:</#ADB5BD> " + colorCardMini(topCard, activeColor)
                            : " <dark_gray>•</dark_gray> <#ADB5BD>Last:</#ADB5BD> " + lastPart)
                            + " <dark_gray>•</dark_gray> " + colorBadge + " <dark_gray>(" + dirArrow + ")</dark_gray>" + clockTag;
                },
                viewer -> {
                    List<String> lines = new ArrayList<>();
                    String lastPart = formatLastPlayMini(session, lastActor, lastCard, lastColor, lastDrawPass, lastSuffix, viewer);
                    if (!lastPart.isEmpty()) {
                        lines.add("<#ADB5BD>Last:</#ADB5BD> " + lastPart);
                    }
                    for (int s = 0; s < session.totalPlayers(); s++) {
                        if (elimSnap[s]) {
                            lines.add("<dark_gray>✕ </dark_gray>" + coloredActor(session, s, viewer, null, null)
                                    + " <dark_gray>—</dark_gray> <#FF6B6B>OUT</#FF6B6B>");
                            continue;
                        }
                        int count = countsSnap[s];
                        String prefix = s == turn ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>";
                        String unoTag = count == 1 ? " <bold><#FFD43B>🔥 UNO!</#FFD43B></bold>" : "";
                        lines.add(prefix + coloredActor(session, s, viewer, null, null)
                                + " <dark_gray>—</dark_gray> <" + (count <= 2 ? "#FF6B6B" : "#74C0FC") + ">"
                                + count + " card" + (count == 1 ? "" : "s") + "</" + (count <= 2 ? "#FF6B6B" : "#74C0FC") + ">"
                                + unoTag + game.timer.formatSeatClockMini(s));
                    }
                    return lines;
                });
    }

    private List<String> standingsLines(GameSession session, UnoGame game, UUID viewerId) {
        List<String> lines = new ArrayList<>();
        String last = lastPlayPlain(session, game, viewerId);
        if (!last.isEmpty()) {
            lines.add("Last: " + last);
        }
        for (int s = 0; s < session.totalPlayers(); s++) {
            if (game.eliminated[s]) {
                lines.add("✕ " + plainActor(session, s, viewerId) + " — OUT");
                continue;
            }
            int count = game.hands.get(s).size();
            lines.add((s == game.turn ? "▶ " : "• ") + plainActor(session, s, viewerId)
                    + " — " + count + " card" + (count == 1 ? " (UNO!)" : "s"));
        }
        return lines;
    }

    private void openColorMenu(GameSession session, UnoGame game, UUID player, Card topCard, List<Card> handCopy) {
        List<MenuOption> options = new ArrayList<>();
        options.add(new MenuOption("status", "Top: " + topCard.label() + " • Choose wild color",
                List.of("Pick the next active color from the table or hotbar.")));
        options.add(new MenuOption("wild:red", "Choose Red", List.of()));
        options.add(new MenuOption("wild:yellow", "Choose Yellow", List.of()));
        options.add(new MenuOption("wild:green", "Choose Green", List.of()));
        options.add(new MenuOption("wild:blue", "Choose Blue", List.of()));
        for (int i = 0; i < handCopy.size(); i++) {
            options.add(new MenuOption("hand:" + i, "Hold " + handCopy.get(i).label(), List.of()));
        }
        openMenu(session, player, "Choose Wild Color", options, "uno");
    }

    private void playCard(GameSession session, UnoGame game, int index, Color chosenColor) {
        int actor = game.turn;
        List<Card> hand = game.hands.get(actor);
        if (index < 0 || index >= hand.size()) return;
        Card card = hand.remove(index);
        game.discard.add(card);
        game.cardsPlayed++;
        game.consecutiveEmptyPasses = 0;
        game.activeColor = card.color == Color.WILD ? chosenColor : card.color;

        if (card.kind.equals("REVERSE")) {
            game.direction *= -1;
        }
        int victim = nextActiveSeat(session, game, actor, 1);
        String eventSuffix = "";
        if (card.kind.equals("DRAW2") || card.kind.equals("WILD4")) {
            eventSuffix = " (+" + (card.kind.equals("WILD4") ? 4 : 2) + " to " + plainActor(session, victim, null) + ")";
        } else if (card.kind.equals("SKIP")) {
            eventSuffix = " (Skipped " + plainActor(session, victim, null) + ")";
        } else if (card.kind.equals("REVERSE")) {
            eventSuffix = " (Reversed)";
        }

        game.lastActorSeat = actor;
        game.lastPlayedCard = card;
        game.lastPlayedColor = game.activeColor;
        game.lastWasDrawPass = false;
        game.lastEventSuffix = eventSuffix;

        int remainingCards = hand.size();
        String cardModel = cardModelKey(card);
        String finalSuffix = eventSuffix;

        session.playSound(null, "minecraft:item.book.page_turn", 0.8f, 1.15f);
        broadcastPersonalized(session, viewer ->
                "🃏 " + coloredActor(session, actor, viewer, null, null)
                        + " <#ADB5BD>played</#ADB5BD> " + colorCardMini(card, chosenColor)
                        + (card.color == Color.WILD ? " <#ADB5BD>→ color set to</#ADB5BD> " + colorWordMini(chosenColor) : "")
                        + " <dark_gray>(" + remainingCards + " left)</dark_gray>");

        toastPersonalized(session, cardModel,
                viewer -> "🃏 " + colorCardMini(card, chosenColor),
                viewer -> plainActor(session, actor, viewer) + " played " + card.label()
                        + (card.color == Color.WILD ? " → " + chosenColor : "")
                        + finalSuffix,
                "turn");

        if (hand.isEmpty()) {
            UUID winner = humanAt(session, actor);
            session.end(winner, plainActor(session, actor, null));
            return;
        }
        if (hand.size() == 1 && !game.calledUno[actor]) {
            drawTo(game, actor);
            drawTo(game, actor);
            broadcastPersonalized(session, viewer ->
                    "<#FF6B6B>⚠</#FF6B6B> " + coloredActor(session, actor, viewer, null, null)
                            + " <#FFD43B>forgot to call <bold>UNO</bold> and drew <bold>+2 penalty cards</bold>!</#FFD43B>");
            toastPersonalized(session, "uno-draw-pile",
                    viewer -> "<#FF6B6B><bold>⚠ Forgot UNO! (+2 Cards)</bold></#FF6B6B>",
                    viewer -> plainActor(session, actor, viewer) + " drew 2 penalty cards!",
                    "warning");
        }
        game.calledUno[actor] = false;

        if (card.kind.equals("DRAW2") || card.kind.equals("WILD4")) {
            int penalty = card.kind.equals("WILD4") ? 4 : 2;
            drawForSeat(game, victim, penalty);
            broadcastPersonalized(session, viewer ->
                    "<#FF6B6B>💥</#FF6B6B> " + coloredActor(session, victim, viewer, null, null)
                            + " <#FF6B6B>drew <bold>+" + penalty + " cards</bold> and lost their turn!</#FF6B6B>");
            UUID victimHuman = humanAt(session, victim);
            if (victimHuman != null) {
                toast(session, victimHuman, cardModel,
                        "<#FF6B6B><bold>💥 Hit with +" + penalty + "!</bold></#FF6B6B>",
                        "<#E9ECEF>Played by " + plainActor(session, actor, victimHuman) + "</#E9ECEF>",
                        "warning");
            }
        } else if (card.kind.equals("SKIP")) {
            broadcastPersonalized(session, viewer ->
                    "<#FFD43B>⏭</#FFD43B> " + coloredActor(session, victim, viewer, null, null)
                            + " <#FFD43B>was skipped!</#FFD43B>");
        }

        int steps = card.kind.equals("SKIP") || card.kind.equals("DRAW2") || card.kind.equals("WILD4") ? 2 : 1;
        if (card.kind.equals("REVERSE") && activeCount(game) == 2) {
            steps = 2;
        }
        advanceTurn(session, game, steps);
    }

    private void recordDrawPass(UnoGame game, int actorSeat) {
        game.lastActorSeat = actorSeat;
        game.lastPlayedCard = null;
        game.lastPlayedColor = game.activeColor;
        game.lastWasDrawPass = true;
        game.lastEventSuffix = "";
    }

    private String lastPlayPlain(GameSession session, UnoGame game, UUID viewer) {
        if (game.lastActorSeat < 0) return "";
        String who = plainActor(session, game.lastActorSeat, viewer);
        if (game.lastWasDrawPass || game.lastPlayedCard == null) {
            return who + " drew & passed";
        }
        return who + " played " + game.lastPlayedCard.label()
                + (game.lastPlayedCard.color == Color.WILD ? " → " + game.lastPlayedColor : "")
                + game.lastEventSuffix;
    }

    private String formatLastPlayMini(GameSession session, int actorSeat, Card card, Color chosenColor,
                                      boolean drawPass, String suffix, UUID viewer) {
        if (actorSeat < 0) return "";
        if (drawPass || card == null) {
            return coloredActor(session, actorSeat, viewer, null, null) + " <#ADB5BD>drew & passed</#ADB5BD>";
        }
        return coloredActor(session, actorSeat, viewer, null, null) + " "
                + colorCardMini(card, chosenColor)
                + (card.color == Color.WILD ? " → " + colorWordMini(chosenColor) : "")
                + (suffix == null || suffix.isEmpty() ? "" : " <gray>" + escapeMini(suffix.trim()) + "</gray>");
    }

    private int findHumanSeat(GameSession session, UUID playerId) {
        for (int s = 0; s < session.totalPlayers(); s++) {
            if (playerId != null && playerId.equals(humanAt(session, s))) return s;
        }
        return -1;
    }

    private void advanceTurn(GameSession session, UnoGame game, int steps) {
        game.timer.onMoveCompleted(game.turn, System.nanoTime());
        game.calledUno[game.turn] = false;
        game.turn = nextActiveSeat(session, game, game.turn, steps);
        game.drewThisTurn = false;
        game.drawnIndex = -1;
        game.pendingWildIndex = -1;
        game.timer.startTurn(game.turn, humanAt(session, game.turn) != null, System.nanoTime());
    }

    private int activeCount(UnoGame game) {
        int c = 0;
        for (boolean out : game.eliminated) if (!out) c++;
        return Math.max(1, c);
    }

    private int nextActiveSeat(GameSession session, UnoGame game, int from, int steps) {
        int total = session.totalPlayers();
        int cur = from;
        int remaining = Math.max(1, steps);
        for (int tries = 0; tries < total * (remaining + 2) && remaining > 0; tries++) {
            cur = Math.floorMod(cur + game.direction, total);
            if (!game.eliminated[cur]) remaining--;
        }
        return cur;
    }

    private boolean checkEliminationWinner(GameSession session, UnoGame game) {
        int remaining = 0;
        int survivor = -1;
        for (int s = 0; s < game.eliminated.length; s++) {
            if (!game.eliminated[s]) {
                remaining++;
                survivor = s;
            }
        }
        if (remaining == 1) {
            session.end(humanAt(session, survivor), plainActor(session, survivor, null));
            return true;
        }
        if (remaining == 0) {
            session.end(null);
            return true;
        }
        return false;
    }

    private void drawForSeat(UnoGame game, int targetSeat, int count) {
        for (int i = 0; i < count; i++) drawTo(game, targetSeat);
    }

    private void botTurn(GameSession session, UnoGame game) {
        synchronized (game) {
            if (isInactive(session)) return;
            game.botPending = false;
            int seat = game.turn;
            List<Card> hand = game.hands.get(seat);
            List<Integer> legal = new ArrayList<>();
            for (int i = 0; i < hand.size(); i++) if (canPlay(hand.get(i), game)) legal.add(i);
            if (legal.isEmpty()) {
                Card drawn = draw(game);
                if (drawn == null) {
                    game.consecutiveEmptyPasses++;
                    if (game.consecutiveEmptyPasses >= activeCount(game)) {
                        finishDeckStalemate(session, game);
                        return;
                    }
                    advanceTurn(session, game, 1);
                } else {
                    game.consecutiveEmptyPasses = 0;
                    int last = hand.size() - 1;
                    if (!canPlay(hand.get(last), game)) {
                        recordDrawPass(game, seat);
                        broadcastPersonalized(session, viewer ->
                                "🃏 " + coloredActor(session, seat, viewer, null, null) + " <#ADB5BD>drew a card and passed.</#ADB5BD>");
                        toastPersonalized(session, "uno-draw-pile",
                                viewer -> "<#ADB5BD><bold>🃏 Drew & Passed</bold></#ADB5BD>",
                                viewer -> plainActor(session, seat, viewer) + " drew a card and passed",
                                "turn");
                        session.playSound(null, "minecraft:item.book.page_turn", 0.65f, 0.9f);
                        advanceTurn(session, game, 1);
                    } else {
                        legal = List.of(last);
                    }
                }
            }
            if (!legal.isEmpty()) {
                int chosen = BotPolicy.choose(legal, session.difficulty(), index -> cardScore(hand.get(index), game));
                Card card = hand.get(chosen);
                if (hand.size() == 2) {
                    game.calledUno[seat] = true;
                    broadcastPersonalized(session, viewer ->
                            "<bold><#FFD43B>🔥 UNO!</#FFD43B></bold> " + coloredActor(session, seat, viewer, null, null) + " <#63E6BE>called UNO!</#63E6BE>");
                }
                Color color = card.color == Color.WILD ? mostCommonColor(hand) : card.color;
                playCard(session, game, chosen, color);
            }
        }
        if (!isInactive(session)) prompt(session);
    }

    private void finishDeckStalemate(GameSession session, UnoGame game) {
        int bestSeat = -1;
        int minCards = Integer.MAX_VALUE;
        boolean tied = false;
        for (int s = 0; s < game.hands.size(); s++) {
            if (game.eliminated[s]) continue;
            int sz = game.hands.get(s).size();
            if (sz < minCards) {
                minCards = sz;
                bestSeat = s;
                tied = false;
            } else if (sz == minCards) {
                tied = true;
            }
        }
        if (tied || bestSeat < 0) {
            session.broadcastMessage("<#FFD43B><bold>½ UNO Stalemate!</bold></#FFD43B> <#ADB5BD>Deck exhausted with tied fewest cards.</#ADB5BD>");
            session.end(null);
        } else {
            int winSeat = bestSeat;
            session.broadcastMessage("<#FFD43B>Deck exhausted — fewest cards wins!</#FFD43B>");
            session.end(humanAt(session, winSeat), plainActor(session, winSeat, null));
        }
    }

    private static String colorWordMini(Color color) {
        return switch (color) {
            case RED -> "<bold><#FF6B6B>RED</#FF6B6B></bold>";
            case YELLOW -> "<bold><#FFD43B>YELLOW</#FFD43B></bold>";
            case GREEN -> "<bold><#51CF66>GREEN</#51CF66></bold>";
            case BLUE -> "<bold><#4DABF7>BLUE</#4DABF7></bold>";
            case WILD -> "<bold><#E599F7>WILD</#E599F7></bold>";
        };
    }

    private static String colorCardMini(Card card, Color effective) {
        String hex = switch (card.color == Color.WILD ? Color.WILD : effective) {
            case RED -> "#FF6B6B";
            case YELLOW -> "#FFD43B";
            case GREEN -> "#51CF66";
            case BLUE -> "#4DABF7";
            case WILD -> "#E599F7";
        };
        return "<bold><" + hex + ">[" + card.label() + "]</" + hex + "></bold>";
    }

    private static int cardScore(Card card, UnoGame game) {
        // Save Wild / Wild+4 for when no colored card matches instead of burning them early.
        if (card.color == Color.WILD) {
            return card.kind.equals("WILD4") ? -10 : -6;
        }
        int score = switch (card.kind) {
            case "DRAW2" -> 9;
            case "SKIP", "REVERSE" -> 7;
            default -> 4;
        };
        return score + (card.color == game.activeColor ? 2 : 0);
    }

    private static String cardModelKey(Card card) {
        if (card.color == Color.WILD) {
            return card.kind.equals("WILD4") ? "uno-card-53" : "uno-card-52";
        }
        int colorIdx = switch (card.color) {
            case RED -> 0;
            case YELLOW -> 1;
            case GREEN -> 2;
            case BLUE -> 3;
            case WILD -> 0;
        };
        int rankIdx = switch (card.kind) {
            case "SKIP" -> 10;
            case "REVERSE" -> 11;
            case "DRAW2" -> 12;
            default -> {
                int parsed = parse(card.kind);
                yield parsed >= 0 && parsed <= 9 ? parsed : 0;
            }
        };
        return "uno-card-" + (colorIdx * 13 + rankIdx);
    }

    private static Color mostCommonColor(List<Card> hand) {
        Map<Color, Integer> counts = new EnumMap<>(Color.class);
        for (Card card : hand) if (card.color != Color.WILD) counts.merge(card.color, 1, Integer::sum);
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(Color.RED);
    }

    private static boolean canPlay(Card card, UnoGame game) {
        return canPlayCard(card, game.activeColor, game.topKind());
    }

    private static boolean canPlayCard(Card card, Color activeColor, String topKind) {
        return card.color == Color.WILD || card.color == activeColor || card.kind.equals(topKind);
    }

    private static Card draw(UnoGame game) {
        return drawTo(game, game.turn);
    }

    private static Card drawTo(UnoGame game, int seat) {
        if (game.drawPile.isEmpty()) {
            if (game.discard.size() <= 1) return null;
            Card top = game.discard.remove(game.discard.size() - 1);
            game.drawPile.addAll(game.discard);
            game.discard.clear();
            game.discard.add(top);
            Collections.shuffle(game.drawPile);
        }
        if (game.drawPile.isEmpty()) return null;
        Card card = game.drawPile.remove(game.drawPile.size() - 1);
        game.hands.get(seat).add(card);
        return card;
    }

    private static Color parseColor(String value) {
        try {
            Color c = Color.valueOf(value.toUpperCase(Locale.ROOT));
            return c == Color.WILD ? null : c;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static int parse(String value) {
        try { return Integer.parseInt(value); } catch (RuntimeException ignored) { return -1; }
    }

    private enum Color { RED, YELLOW, GREEN, BLUE, WILD }
    private record Card(Color color, String kind) {
        String label() { return color == Color.WILD ? kind : color.name() + " " + kind; }
        @Override public String toString() { return label(); }
    }

    static final class UnoGame {
        final List<Card> drawPile = new ArrayList<>();
        final List<Card> discard = new ArrayList<>();
        final List<List<Card>> hands = new ArrayList<>();
        final boolean[] calledUno;
        final boolean[] eliminated;
        final MatchTimer timer;
        int turn;
        int direction = 1;
        int cardsPlayed;
        int consecutiveEmptyPasses;
        int lastNotifiedTurn = -1;
        int drawnIndex = -1;
        int pendingWildIndex = -1;
        int lastActorSeat = -1;
        Card lastPlayedCard;
        Color lastPlayedColor;
        boolean lastWasDrawPass;
        String lastEventSuffix = "";
        boolean drewThisTurn;
        boolean botPending;
        Color activeColor;

        UnoGame(int players, MatchTimer timer) {
            this.timer = timer;
            calledUno = new boolean[players];
            eliminated = new boolean[players];
            for (Color color : List.of(Color.RED, Color.YELLOW, Color.GREEN, Color.BLUE)) {
                for (int value = 0; value <= 9; value++) {
                    drawPile.add(new Card(color, Integer.toString(value)));
                    if (value > 0) drawPile.add(new Card(color, Integer.toString(value)));
                }
                for (String action : List.of("SKIP", "REVERSE", "DRAW2")) {
                    drawPile.add(new Card(color, action));
                    drawPile.add(new Card(color, action));
                }
            }
            for (int i = 0; i < 4; i++) {
                drawPile.add(new Card(Color.WILD, "WILD"));
                drawPile.add(new Card(Color.WILD, "WILD4"));
            }
            Collections.shuffle(drawPile);
            for (int i = 0; i < players; i++) hands.add(new ArrayList<>());
            for (int i = 0; i < 7; i++) for (int p = 0; p < players; p++) drawTo(this, p);
            // Official UNO rules: Wild Draw 4 cannot be the starting discard card
            Card first = drawPile.remove(drawPile.size() - 1);
            int guard = 0;
            while (first.kind.equals("WILD4") && !drawPile.isEmpty() && guard++ < 16) {
                drawPile.add(0, first);
                Collections.shuffle(drawPile);
                first = drawPile.remove(drawPile.size() - 1);
            }
            if (first.color == Color.WILD) {
                activeColor = Color.values()[ThreadLocalRandom.current().nextInt(4)];
            } else {
                activeColor = first.color;
            }
            discard.add(first);
        }

        Card top() { return discard.get(discard.size() - 1); }
        String topKind() { return top().kind; }
    }
}
