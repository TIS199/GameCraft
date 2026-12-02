package io.github.tis199.gamecraft.solitaire;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Klondike Solitaire, played directly on the 3D table with live HUD progress and foundation toasts. */
public final class SolitaireModule extends AbstractGameModule {
    private static final int NONE_SELECTED = -2;
    private static final int WASTE_SELECTED = -1;
    private static final String[] SUIT_NAMES = {"Clubs ♣", "Diamonds ♦", "Spades ♠", "Hearts ♥"};

    private final Map<UUID, Board> games = new ConcurrentHashMap<>();

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("solitaire", "Solitaire", "0.1.0", 1,
                "Klondike Solitaire with draw-one or draw-three difficulty.");
    }
    @Override public int minPlayers() { return 1; }
    @Override public int maxPlayers() { return 1; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }

    @Override
    public void onSessionStart(GameSession session) {
        Board board = new Board(session.difficulty(), createMatchTimer(session));
        games.put(session.sessionId(), board);
        board.timer.startTurn(0, true, System.nanoTime());
        startMatchTimer(session, board.timer,
                () -> refreshTimerHud(session, board),
                seat -> handleTimeout(session, board));
        boolean drawThree = session.difficulty().equals("hard") || session.difficulty().equals("expert");
        session.broadcastMessage("<gradient:#51CF66:#FFD43B><bold>♠ Solitaire Started!</bold></gradient> "
                + "<#74C0FC>(" + (drawThree ? "Draw-3" : "Draw-1") + ")</#74C0FC> "
                + "<#ADB5BD>Click the stock deck to draw, click face-up cards to move runs, and build all four foundations!</#ADB5BD>"
                + timerAnnouncementTag(session, board.timer));
        toast(session, null, "table-solitaire",
                "<#51CF66><bold>♠ Klondike Solitaire</bold></#51CF66>",
                "<#E9ECEF>Mode: " + (drawThree ? "Draw 3" : "Draw 1")
                        + (board.timer.isEnabled() ? " • " + board.timer.config().compactRuleLabel() : " • Build Aces to Kings!") + "</#E9ECEF>",
                "goal");
        showBoard(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("solitaire") || isInactive(session)) return;
        Board board = games.get(session.sessionId());
        if (board == null) return;
        boolean changed = false;
        boolean movedCard = false;
        int completedSuit = -1;
        synchronized (board) {
            if (isInactive(session)) return;
            String choice = action.data().getOrDefault("choice", "");
            if (choice.equals("draw")) {
                if (draw(board, session.difficulty().equals("hard") || session.difficulty().equals("expert") ? 3 : 1)) {
                    board.selectedColumn = NONE_SELECTED;
                    changed = true;
                    movedCard = true;
                } else if (board.selectedColumn != NONE_SELECTED) {
                    board.selectedColumn = NONE_SELECTED;
                    changed = true;
                }
            } else if (choice.equals("select:waste")) {
                if (board.waste.isEmpty()) return;
                board.selectedColumn = board.selectedColumn == WASTE_SELECTED ? NONE_SELECTED : WASTE_SELECTED;
                board.selectedIndex = board.waste.size() - 1;
                changed = true;
            } else if (choice.startsWith("select:")) {
                String[] parts = choice.split(":");
                if (parts.length != 3) return;
                int column = parse(parts[1], 0);
                int index = parse(parts[2], 0);
                if (column < 0 || column >= 7
                        || index < board.faceUpStart[column]
                        || index >= board.columns.get(column).size()
                        || !isValidRun(board.columns.get(column), index)) {
                    if (board.selectedColumn != NONE_SELECTED) {
                        board.selectedColumn = NONE_SELECTED;
                        changed = true;
                    }
                } else {
                    if (board.selectedColumn == column && board.selectedIndex == index) {
                        board.selectedColumn = NONE_SELECTED;
                    } else {
                        board.selectedColumn = column;
                        board.selectedIndex = index;
                    }
                    changed = true;
                }
            } else if (choice.startsWith("wt:")) {
                int target = parse(choice, 1);
                if (!canMoveToColumn(top(board.waste), target, board)) return;
                board.columns.get(target).add(board.waste.remove(board.waste.size() - 1));
                board.moves++;
                board.selectedColumn = NONE_SELECTED;
                changed = true;
                movedCard = true;
            } else if (choice.startsWith("wf:")) {
                int suit = parse(choice, 1);
                if (!canMoveToFoundation(top(board.waste), suit, board)) return;
                board.foundations.get(suit).add(board.waste.remove(board.waste.size() - 1));
                board.moves++;
                if (board.foundations.get(suit).size() == 13) completedSuit = suit;
                board.selectedColumn = NONE_SELECTED;
                changed = true;
                movedCard = true;
            } else if (choice.startsWith("tf:")) {
                int column = parse(choice, 1);
                if (column < 0 || column >= 7) return;
                List<Card> pile = board.columns.get(column);
                Card card = top(pile);
                if (card == null || !canMoveToFoundation(card, card.suit, board)) return;
                pile.remove(pile.size() - 1);
                board.foundations.get(card.suit).add(card);
                board.moves++;
                if (board.foundations.get(card.suit).size() == 13) completedSuit = card.suit;
                reveal(column, board);
                board.selectedColumn = NONE_SELECTED;
                changed = true;
                movedCard = true;
            } else if (choice.startsWith("ft:")) {
                // Klondike standard rule: moving top card from a foundation back to a tableau column
                String[] parts = choice.split(":");
                if (parts.length != 3) return;
                int suit = parse(parts[1], 0);
                int target = parse(parts[2], 0);
                if (suit < 0 || suit >= 4 || target < 0 || target >= 7) return;
                List<Card> fPile = board.foundations.get(suit);
                Card card = top(fPile);
                if (card == null || !canMoveToColumn(card, target, board)) return;
                fPile.remove(fPile.size() - 1);
                board.columns.get(target).add(card);
                board.moves++;
                board.selectedColumn = NONE_SELECTED;
                changed = true;
                movedCard = true;
            } else if (choice.startsWith("to:")) {
                int target = parse(choice, 1);
                if (target < 0 || target >= 7) return;
                if (board.selectedColumn == WASTE_SELECTED) {
                    if (!canMoveToColumn(top(board.waste), target, board)) return;
                    board.columns.get(target).add(board.waste.remove(board.waste.size() - 1));
                    board.moves++;
                    board.selectedColumn = NONE_SELECTED;
                    changed = true;
                    movedCard = true;
                } else if (board.selectedColumn >= 0 && board.selectedColumn < 7) {
                    List<Card> source = board.columns.get(board.selectedColumn);
                    if (board.selectedIndex < board.faceUpStart[board.selectedColumn]
                            || board.selectedIndex >= source.size()
                            || !isValidRun(source, board.selectedIndex)) return;
                    Card moving = source.get(board.selectedIndex);
                    if (!canMoveToColumn(moving, target, board)) return;
                    List<Card> run = new ArrayList<>(source.subList(board.selectedIndex, source.size()));
                    source.subList(board.selectedIndex, source.size()).clear();
                    board.columns.get(target).addAll(run);
                    board.moves++;
                    reveal(board.selectedColumn, board);
                    board.selectedColumn = NONE_SELECTED;
                    changed = true;
                    movedCard = true;
                }
            } else if (choice.equals("cancel")) {
                board.selectedColumn = NONE_SELECTED;
                changed = true;
            }
            if (changed && board.foundations.stream().mapToInt(List::size).sum() == 52) {
                if (completedSuit >= 0) {
                    toast(session, action.playerId(), "solitaire-deck",
                            "<#FFD43B><bold>✦ Suit Completed!</bold></#FFD43B>",
                            "<#51CF66>All 13 " + SUIT_NAMES[completedSuit] + " stacked!</#51CF66>",
                            "goal");
                }
                session.end(action.playerId());
                return;
            }
            if (movedCard && board.timer.config().mode() == MatchTimerConfig.Mode.PER_MOVE) {
                board.timer.onMoveCompleted(0, System.nanoTime());
                board.timer.startTurn(0, true, System.nanoTime());
            }
        }
        if (completedSuit >= 0) {
            toast(session, action.playerId(), "solitaire-deck",
                    "<#FFD43B><bold>✦ Suit Completed!</bold></#FFD43B>",
                    "<#51CF66>All 13 " + SUIT_NAMES[completedSuit] + " stacked!</#51CF66>",
                    "goal");
        }
        if (changed && !isInactive(session)) showBoard(session);
    }

    @Override public void onSessionEnd(GameSession session) { games.remove(session.sessionId()); closeScene(session); }

    @Override
    public void onDisable() {
        games.clear();
        closeScenes();
    }

    private void refreshTimerHud(GameSession session, Board board) {
        if (isInactive(session) || session.players().isEmpty()) return;
        UUID player = session.players().get(0);
        int foundationTotal;
        synchronized (board) {
            if (isInactive(session)) return;
            foundationTotal = board.foundations.stream().mapToInt(List::size).sum();
            updateHud(session, board, player, foundationTotal);
        }
    }

    void handleTimeout(GameSession session, Board board) {
        boolean reprompt = false;
        synchronized (board) {
            if (isInactive(session)) return;
            if (board.timer.config().mode() == MatchTimerConfig.Mode.PER_MOVE
                    && board.timer.config().timeoutBehavior() == MatchTimerConfig.TimeoutBehavior.DRAW_CARD) {
                draw(board, session.difficulty().equals("hard") || session.difficulty().equals("expert") ? 3 : 1);
                board.selectedColumn = NONE_SELECTED;
                board.timer.startTurn(0, true, System.nanoTime());
                session.broadcastMessage("<#FFD43B>⏱ Time's up! Auto-drew from stock.</#FFD43B>");
                reprompt = true;
            } else {
                int foundationTotal = board.foundations.stream().mapToInt(List::size).sum();
                session.broadcastMessage("<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> <#ADB5BD>Solitaire ended — Foundations: "
                        + foundationTotal + "/52 • Moves: " + board.moves + "</#ADB5BD>");
                toast(session, null, "table-solitaire",
                        "<#FF6B6B><bold>⏱ Time's Up!</bold></#FF6B6B>",
                        "<#E9ECEF>Foundations: " + foundationTotal + "/52</#E9ECEF>", "warning");
                session.end(null);
                return;
            }
        }
        if (reprompt && !isInactive(session)) showBoard(session);
    }

    private void updateHud(GameSession session, Board board, UUID player, int foundationTotal) {
        String clockTag = board.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + board.timer.formatHudBadge() : "";
        session.updateMatchHud(player, board.timer.activeProgress(), board.timer.isUrgent(),
                viewer -> "<bold><#51CF66>♠ Foundations: " + foundationTotal + "/52</#51CF66></bold>"
                        + " <dark_gray>•</dark_gray> <#FFD43B>Stock: " + board.stock.size() + "</#FFD43B>"
                        + " <dark_gray>•</dark_gray> <#74C0FC>Moves: " + board.moves + "</#74C0FC>" + clockTag,
                viewer -> List.of(
                        "<#51CF66>▶ </#51CF66>" + coloredActor(session, 0, viewer, "Solo", "#FFD43B") + board.timer.formatSeatClockMini(0),
                        "<#ADB5BD>Foundations:</#ADB5BD> <#E9ECEF>♣ " + cardText(top(board.foundations.get(0)))
                                + "  ♦ " + cardText(top(board.foundations.get(1)))
                                + "  ♠ " + cardText(top(board.foundations.get(2)))
                                + "  ♥ " + cardText(top(board.foundations.get(3))) + "</#E9ECEF>"
                ));
    }

    private void showBoard(GameSession session) {
        Board board = games.get(session.sessionId());
        if (board == null || isInactive(session) || session.players().isEmpty()) return;
        UUID player = session.players().get(0);
        int foundationTotal;
        List<MenuOption> options = new ArrayList<>();
        synchronized (board) {
            if (isInactive(session)) return;
            foundationTotal = board.foundations.stream().mapToInt(List::size).sum();

            updateHud(session, board, player, foundationTotal);

            options.add(new MenuOption("status",
                    "Stock: " + board.stock.size() + " • Waste: " + cardText(top(board.waste))
                            + " • Foundations: " + foundationTotal + "/52",
                    boardStateLines(board)));
            options.add(new MenuOption("draw", "Draw from stock (" + board.stock.size() + ")",
                    List.of("Click stock pile to draw or recycle")));

            if (board.selectedColumn == WASTE_SELECTED && !board.waste.isEmpty()) {
                Card wasteCard = top(board.waste);
                options.add(new MenuOption("selected:waste", "Selected " + cardText(wasteCard), List.of()));
                addIf(options, "wf:" + wasteCard.suit, "Waste → " + wasteCard.suitText() + " foundation", canMoveToFoundation(wasteCard, wasteCard.suit, board));
                for (int target = 0; target < 7; target++) {
                    addIf(options, "to:" + target, "Move to column " + (target + 1), canMoveToColumn(wasteCard, target, board));
                }
                options.add(new MenuOption("cancel", "Cancel selection", List.of()));
            } else if (board.selectedColumn >= 0 && board.selectedColumn < 7
                    && board.selectedIndex >= board.faceUpStart[board.selectedColumn]
                    && board.selectedIndex < board.columns.get(board.selectedColumn).size()) {
                Card card = board.columns.get(board.selectedColumn).get(board.selectedIndex);
                options.add(new MenuOption("selected:" + board.selectedColumn + ":" + board.selectedIndex,
                        "Selected " + cardText(card), List.of()));
                for (int target = 0; target < 7; target++) {
                    if (target != board.selectedColumn
                            && isValidRun(board.columns.get(board.selectedColumn), board.selectedIndex)
                            && canMoveToColumn(card, target, board)) {
                        options.add(new MenuOption("to:" + target, "Move to column " + (target + 1), List.of()));
                    }
                }
                if (board.selectedIndex == board.columns.get(board.selectedColumn).size() - 1
                        && canMoveToFoundation(card, card.suit, board)) {
                    options.add(new MenuOption("tf:" + board.selectedColumn, "Move to " + card.suitText() + " foundation", List.of()));
                }
                options.add(new MenuOption("cancel", "Cancel selection", List.of()));
            } else {
                board.selectedColumn = NONE_SELECTED;
                if (!board.waste.isEmpty()) {
                    Card wasteTop = top(board.waste);
                    options.add(new MenuOption("select:waste", "Select waste • " + cardText(wasteTop), List.of()));
                    addIf(options, "wf:" + wasteTop.suit, "Waste → " + wasteTop.suitText() + " foundation",
                            canMoveToFoundation(wasteTop, wasteTop.suit, board));
                    for (int target = 0; target < 7; target++) {
                        addIf(options, "wt:" + target, "Waste → column " + (target + 1),
                                canMoveToColumn(wasteTop, target, board));
                    }
                }
                for (int column = 0; column < 7; column++) {
                    List<Card> pile = board.columns.get(column);
                    if (!pile.isEmpty()) {
                        Card topCard = top(pile);
                        addIf(options, "tf:" + column, "Column " + (column + 1) + " → " + topCard.suitText() + " foundation",
                                canMoveToFoundation(topCard, topCard.suit, board));
                    }
                }
                for (int suit = 0; suit < 4; suit++) {
                    Card fTop = top(board.foundations.get(suit));
                    if (fTop == null) continue;
                    for (int target = 0; target < 7; target++) {
                        addIf(options, "ft:" + suit + ":" + target,
                                cardText(fTop) + " foundation → column " + (target + 1),
                                canMoveToColumn(fTop, target, board));
                    }
                }
            }

            if (!board.waste.isEmpty() && board.selectedColumn != NONE_SELECTED) {
                options.add(new MenuOption("select:waste", "Select waste • " + cardText(top(board.waste)), List.of()));
            }
            for (int column = 0; column < 7; column++) {
                List<Card> pile = board.columns.get(column);
                for (int index = board.faceUpStart[column]; index < pile.size(); index++) {
                    Card card = pile.get(index);
                    if (isValidRun(pile, index)) {
                        options.add(new MenuOption("select:" + column + ":" + index,
                                "Column " + (column + 1) + " • " + cardText(card),
                                List.of("Select this card")));
                    }
                }
            }
        }
        openMenu(session, player, "Solitaire • " + foundationTotal + "/52", options, "solitaire");
    }

    private static List<String> boardStateLines(Board board) {
        List<String> lines = new ArrayList<>();
        lines.add("Stock: " + board.stock.size());
        lines.add("Waste: " + cardText(top(board.waste)));
        List<String> fCards = new ArrayList<>(4);
        for (int s = 0; s < 4; s++) fCards.add(cardText(top(board.foundations.get(s))));
        lines.add("Foundations: " + String.join(", ", fCards));
        for (int col = 0; col < 7; col++) {
            List<Card> pile = board.columns.get(col);
            int hidden = Math.min(board.faceUpStart[col], pile.size());
            List<String> visible = new ArrayList<>();
            for (int i = hidden; i < pile.size(); i++) visible.add(cardText(pile.get(i)));
            lines.add("Col " + col + ": hidden=" + hidden + " | " + String.join(", ", visible));
        }
        return lines;
    }

    private static void addIf(List<MenuOption> list, String id, String title, boolean valid) {
        if (valid) list.add(new MenuOption(id, title, List.of()));
    }

    private static boolean canMoveToColumn(Card card, int target, Board board) {
        if (card == null || target < 0 || target >= 7) return false;
        List<Card> pile = board.columns.get(target);
        return pile.isEmpty() ? card.rank == 13
                : card.color() != top(pile).color() && card.rank == top(pile).rank - 1;
    }

    private static boolean isValidRun(List<Card> source, int start) {
        if (start < 0 || start >= source.size()) return false;
        for (int index = start + 1; index < source.size(); index++) {
            Card previous = source.get(index - 1);
            Card current = source.get(index);
            if (current.color() == previous.color() || current.rank != previous.rank - 1) return false;
        }
        return true;
    }

    private static boolean canMoveToFoundation(Card card, int suit, Board board) {
        if (card == null || suit < 0 || suit >= 4 || suit != card.suit) return false;
        List<Card> pile = board.foundations.get(suit);
        return card.rank == pile.size() + 1;
    }

    private static Card top(List<Card> pile) { return pile.isEmpty() ? null : pile.get(pile.size() - 1); }

    private static String cardText(Card card) { return card == null ? "empty" : card.rankText() + card.suitText(); }

    private static void reveal(int column, Board board) {
        if (board.faceUpStart[column] > 0 && board.faceUpStart[column] >= board.columns.get(column).size()) {
            board.faceUpStart[column] = Math.max(0, board.columns.get(column).size() - 1);
        }
    }

    private static boolean draw(Board board, int count) {
        if (board.stock.isEmpty()) {
            if (board.waste.isEmpty()) return false;
            while (!board.waste.isEmpty()) board.stock.add(board.waste.remove(board.waste.size() - 1));
            return true;
        }
        for (int i = 0; i < count && !board.stock.isEmpty(); i++) {
            board.waste.add(board.stock.remove(board.stock.size() - 1));
        }
        return true;
    }

    private static int parse(String value, int index) {
        try { return Integer.parseInt(value.split(":")[index]); }
        catch (RuntimeException ignored) { return -1; }
    }

    private record Card(int suit, int rank) {
        boolean color() { return suit == 1 || suit == 3; }
        String rankText() { return switch (rank) { case 1 -> "A"; case 11 -> "J"; case 12 -> "Q"; case 13 -> "K"; default -> Integer.toString(rank); }; }
        String suitText() { return switch (suit) { case 0 -> "♣"; case 1 -> "♦"; case 2 -> "♠"; default -> "♥"; }; }
    }

    static final class Board {
        final List<Card> stock = new ArrayList<>();
        final List<Card> waste = new ArrayList<>();
        final List<List<Card>> columns = new ArrayList<>();
        final List<List<Card>> foundations = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        final int[] faceUpStart = new int[7];
        final MatchTimer timer;
        int selectedColumn = NONE_SELECTED;
        int selectedIndex;
        int moves;

        Board(String difficulty, MatchTimer timer) {
            this.timer = timer;
            List<Card> deck = new ArrayList<>();
            for (int suit = 0; suit < 4; suit++) for (int rank = 1; rank <= 13; rank++) deck.add(new Card(suit, rank));
            Collections.shuffle(deck);
            for (int column = 0; column < 7; column++) {
                List<Card> pile = new ArrayList<>();
                for (int row = 0; row <= column; row++) pile.add(deck.remove(deck.size() - 1));
                columns.add(pile);
                faceUpStart[column] = column;
            }
            stock.addAll(deck);
        }
    }
}
