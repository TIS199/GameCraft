package io.github.tis199.gamecraft.checkers;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.ai.BotPolicy;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** American checkers with complete legal move selection and a difficulty-scaled bot. */
public final class CheckersModule extends AbstractGameModule {
    private static final String[] SIDE_NAMES = {"Red", "Black"};
    private static final String[] SIDE_BADGES = {"● Red", "● Black"};
    private static final String[] SIDE_HEX = {"#FF6B6B", "#ADB5BD"};

    private final Map<UUID, Match> matches = new ConcurrentHashMap<>();

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("checkers", "Checkers", "0.1.0", 1,
                "American checkers with compulsory captures, multi-jumps, and kings.");
    }
    @Override public int minPlayers() { return 2; }
    @Override public int maxPlayers() { return 2; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }
    @Override public boolean supportsDrawOffer() { return true; }

    @Override
    public void onSessionStart(GameSession session) {
        Match match = new Match(createMatchTimer(session));
        matches.put(session.sessionId(), match);
        match.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, match.timer,
                () -> refreshTimerHud(session, match),
                seat -> handleTimeout(session, match, seat));
        broadcastPersonalized(session, viewer -> "<gradient:#FF6B6B:#FFD43B><bold>✦ Checkers Started!</bold></gradient> "
                + coloredActor(session, 0, viewer, SIDE_BADGES[0], SIDE_HEX[0])
                + " <dark_gray>vs</dark_gray> "
                + coloredActor(session, 1, viewer, SIDE_BADGES[1], SIDE_HEX[1])
                + " <dark_gray>•</dark_gray> <#ADB5BD>Captures are mandatory!</#ADB5BD>"
                + timerAnnouncementTag(session, match.timer));
        toastPersonalized(session, "table-checkers",
                viewer -> "<#FFD43B><bold>✦ Checkers Live</bold></#FFD43B>",
                viewer -> plainActorWithBadge(session, 0, viewer, "Red") + " vs "
                        + plainActorWithBadge(session, 1, viewer, "Black")
                        + (match.timer.isEnabled() ? " • " + match.timer.config().compactRuleLabel() : ""),
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("checkers") || isInactive(session)) return;
        Match match = matches.get(session.sessionId());
        if (match == null) return;
        if ("draw-offer".equals(action.data().get("choice"))) {
            if (session.isComputerOpponent() || humanAt(session, 0) == null || humanAt(session, 1) == null) {
                tell(session, action.playerId(), "<#FFD43B>Draw offers are only available in human multiplayer matches.</#FFD43B>");
                return;
            }
            synchronized (match) {
                int offerSeat = action.playerId().equals(humanAt(session, 0)) ? 0 : 1;
                if (match.drawOfferedBy != null && !match.drawOfferedBy.equals(action.playerId())) {
                    match.drawOfferedBy = null;
                    broadcastPersonalized(session, viewer ->
                            "<#63E6BE>½ " + coloredActor(session, offerSeat, viewer, SIDE_BADGES[offerSeat], SIDE_HEX[offerSeat])
                                    + " accepted the draw!</#63E6BE>");
                    session.end(null);
                    return;
                }
                if (match.drawOfferedBy == null) {
                    match.drawOfferedBy = action.playerId();
                    UUID other = humanAt(session, 1 - offerSeat);
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>½ " + coloredActor(session, offerSeat, viewer, SIDE_BADGES[offerSeat], SIDE_HEX[offerSeat])
                                    + " offered a draw.</#FFD43B> <#ADB5BD>Click Accept Draw or use Hotbar Slot 2 to accept.</#ADB5BD>");
                    if (other != null) {
                        toast(session, other, "gamecraft-control",
                                "<#FFD43B><bold>½ Draw Offered</bold></#FFD43B>",
                                "<#E9ECEF>" + escapeMini(session.playerName(action.playerId())) + " offered a draw</#E9ECEF>",
                                "info");
                    }
                } else {
                    tell(session, action.playerId(), "<#FFD43B>Your draw offer is already pending — waiting for your opponent.</#FFD43B>");
                }
            }
            if (!isInactive(session)) prompt(session);
            return;
        }
        boolean changed = false;
        synchronized (match) {
            if (isInactive(session)) return;
            if (!action.playerId().equals(humanAt(session, match.turn))) return;
            String choice = action.data().getOrDefault("choice", "");
            List<CheckersBoard.Move> legal = match.board.legalMoves(match.turn);
            if (choice.startsWith("square:")) {
                CheckersBoard.Square square = parseSquare(choice.substring("square:".length()));
                if (square == null) return;
                if (square.equals(match.selected)) {
                    match.selected = null;
                    changed = true;
                } else {
                    boolean hasMoves = legal.stream().anyMatch(m -> m.path().get(0).equals(square));
                    if (hasMoves) {
                        match.selected = square;
                        changed = true;
                    }
                }
            } else if (choice.startsWith("destination:")) {
                CheckersBoard.Square dest = parseSquare(choice.substring("destination:".length()));
                if (dest == null || match.selected == null) return;
                CheckersBoard.Square selected = match.selected;
                CheckersBoard.Move chosen = legal.stream()
                        .filter(m -> m.path().get(0).equals(selected) && m.path().get(m.path().size() - 1).equals(dest))
                        .max(Comparator.comparingInt(CheckersBoard.Move::captures))
                        .orElse(null);
                if (chosen == null) return;
                applyMove(session, match, chosen);
                changed = true;
            } else if (choice.startsWith("move:")) {
                int index = parseMoveIndex(choice);
                if (index < 0 || index >= legal.size()) return;
                applyMove(session, match, legal.get(index));
                changed = true;
            }
        }
        if (changed && !isInactive(session)) prompt(session);
    }

    @Override public void onSessionEnd(GameSession session) { matches.remove(session.sessionId()); closeScene(session); }

    @Override
    public void onDisable() {
        matches.clear();
        closeScenes();
    }

    private void prompt(GameSession session) {
        Match match = matches.get(session.sessionId());
        if (match == null || isInactive(session)) return;
        int turn;
        UUID activeHuman;
        boolean mustJump;
        boolean notifyTurn;
        boolean scheduleBot = false;
        List<String> lines;
        List<MenuOption> options = new ArrayList<>();

        synchronized (match) {
            if (isInactive(session)) return;
            turn = match.turn;
            List<CheckersBoard.Move> legal = match.board.legalMoves(turn);
            if (legal.isEmpty()) {
                int winSeat = 1 - turn;
                UUID winner = humanAt(session, winSeat);
                session.end(winner, plainActorWithBadge(session, winSeat, null, SIDE_NAMES[winSeat]));
                return;
            }
            activeHuman = humanAt(session, turn);
            mustJump = legal.stream().anyMatch(m -> m.captures() > 0);
            notifyTurn = activeHuman != null && match.lastNotifiedTurn != turn && match.movesPlayed > 0;
            match.lastNotifiedTurn = turn;
            lines = boardLines(match.board, legal.size());
            updateHud(session, match, activeHuman, mustJump);

            if (activeHuman == null) {
                if (!match.botPending) {
                    match.botPending = true;
                    scheduleBot = true;
                }
            } else {
                options.add(new MenuOption("board",
                        "Checkers • " + plainActorWithBadge(session, turn, activeHuman, SIDE_NAMES[turn]),
                        lines));

                if (match.selected != null) {
                    CheckersBoard.Square selected = match.selected;
                    boolean stillValid = legal.stream().anyMatch(m -> m.path().get(0).equals(selected));
                    if (!stillValid) match.selected = null;
                }

                if (match.selected != null) {
                    options.add(new MenuOption("selected:" + squareName(match.selected),
                            "Selected " + squareName(match.selected), List.of()));
                }

                Set<CheckersBoard.Square> movableStarts = new LinkedHashSet<>();
                for (CheckersBoard.Move move : legal) movableStarts.add(move.path().get(0));
                for (CheckersBoard.Square start : movableStarts) {
                    options.add(new MenuOption("square:" + squareName(start),
                            "Select " + squareName(start), List.of("Click to view legal moves")));
                }

                if (match.selected != null) {
                    Set<String> addedDestinations = new LinkedHashSet<>();
                    for (CheckersBoard.Move move : legal) {
                        if (!move.path().get(0).equals(match.selected)) continue;
                        String destName = squareName(move.path().get(move.path().size() - 1));
                        if (addedDestinations.add(destName)) {
                            options.add(new MenuOption("destination:" + destName,
                                    move.label(), List.of(move.captures() > 0 ? "Capture " + move.captures() + " piece(s)" : "Move")));
                        }
                    }
                }

                for (int i = 0; i < legal.size(); i++) {
                    CheckersBoard.Move move = legal.get(i);
                    options.add(new MenuOption("move:" + i, move.label(), List.of(
                            move.captures() > 0 ? "Capture " + move.captures() + " piece(s)" : "Move")));
                }
                if (!session.isComputerOpponent() && humanAt(session, 0) != null && humanAt(session, 1) != null) {
                    boolean opponentOffered = match.drawOfferedBy != null && !match.drawOfferedBy.equals(activeHuman);
                    options.add(new MenuOption("draw-offer", opponentOffered ? "Accept Draw" : "Offer Draw",
                            List.of(opponentOffered ? "Accept opponent's draw offer" : "Offer a draw to your opponent")));
                }
            }
        }

        if (notifyTurn) {
            toast(session, activeHuman, turn == 0 ? "checkers-red-king" : "checkers-black-king",
                    "<#51CF66><bold>✦ Your Turn (" + SIDE_NAMES[turn] + ")</bold></#51CF66>",
                    mustJump ? "<#FF6B6B>⚡ Mandatory jump available!</#FF6B6B>" : "<#E9ECEF>Click one of your pieces to move</#E9ECEF>",
                    mustJump ? "warning" : "turn");
        }

        if (activeHuman == null) {
            String cpu = plainActorWithBadge(session, turn, null, SIDE_NAMES[turn]);
            renderScene(session, null, cpu + " is thinking...",
                    List.of(new MenuOption("board", "Checkers • " + cpu, lines)), "checkers");
            if (scheduleBot) {
                scheduleDelayed(session, 750L, () -> botTurn(session, match));
            }
            return;
        }
        openMenu(session, activeHuman, SIDE_NAMES[turn] + " to move", options, "checkers");
    }

    private void refreshTimerHud(GameSession session, Match match) {
        if (isInactive(session)) return;
        boolean mustJump;
        int turn;
        synchronized (match) {
            if (isInactive(session)) return;
            turn = match.turn;
            mustJump = match.board.legalMoves(turn).stream().anyMatch(m -> m.captures() > 0);
        }
        updateHud(session, match, humanAt(session, turn), mustJump);
    }

    void handleTimeout(GameSession session, Match match, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (match) {
            if (isInactive(session) || match.turn != timedOutSeat) return;
            if (match.timer.config().timeoutBehavior() == MatchTimerConfig.TimeoutBehavior.AUTO_MOVE) {
                List<CheckersBoard.Move> legal = match.board.legalMoves(timedOutSeat);
                if (!legal.isEmpty()) {
                    CheckersBoard.Move choice = legal.get(ThreadLocalRandom.current().nextInt(legal.size()));
                    match.timer.grantAutoMoveGrace(timedOutSeat, Math.max(2_000L, match.timer.config().incrementSeconds() * 1000L));
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, SIDE_BADGES[timedOutSeat], SIDE_HEX[timedOutSeat])
                                    + " <#ADB5BD>auto-played</#ADB5BD> <#FFD43B>" + escapeMini(choice.label()) + "</#FFD43B>");
                    applyMove(session, match, choice);
                    reprompt = true;
                }
            } else {
                int winSeat = 1 - timedOutSeat;
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, SIDE_BADGES[timedOutSeat], SIDE_HEX[timedOutSeat])
                                + " <#ADB5BD>ran out of time —</#ADB5BD> "
                                + coloredActor(session, winSeat, viewer, SIDE_BADGES[winSeat], SIDE_HEX[winSeat])
                                + " <#51CF66>wins!</#51CF66>");
                toastPersonalized(session, "table-checkers",
                        viewer -> "<#FF6B6B><bold>⏱ Out of Time!</bold></#FF6B6B>",
                        viewer -> plainActorWithBadge(session, winSeat, viewer, SIDE_NAMES[winSeat]) + " wins on time!",
                        "warning");
                session.end(humanAt(session, winSeat), plainActorWithBadge(session, winSeat, null, SIDE_NAMES[winSeat]));
                return;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHud(GameSession session, Match match, UUID activeHuman, boolean mustJump) {
        int redCount = countPieces(match.board, true);
        int blackCount = countPieces(match.board, false);
        int turn = match.turn;
        String jumpTag = mustJump ? " <bold><#FF6B6B>⚡ Jump Required!</#FF6B6B></bold>" : "";
        String clockTag = match.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + match.timer.formatHudBadge() : "";
        session.updateMatchHud(activeHuman, match.timer.activeProgress(), match.timer.isUrgent(),
                viewer -> (viewer != null && viewer.equals(activeHuman)
                        ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> " + coloredActor(session, turn, viewer, SIDE_BADGES[turn], SIDE_HEX[turn])
                        : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turn, viewer, SIDE_BADGES[turn], SIDE_HEX[turn])) + jumpTag + clockTag,
                viewer -> List.of(
                        (turn == 0 ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>")
                                + coloredActor(session, 0, viewer, SIDE_BADGES[0], SIDE_HEX[0])
                                + " <dark_gray>—</dark_gray> <#FFD43B>" + redCount + " pieces</#FFD43B>"
                                + match.timer.formatSeatClockMini(0),
                        (turn == 1 ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>")
                                + coloredActor(session, 1, viewer, SIDE_BADGES[1], SIDE_HEX[1])
                                + " <dark_gray>—</dark_gray> <#FFD43B>" + blackCount + " pieces</#FFD43B>"
                                + match.timer.formatSeatClockMini(1)
                ));
    }

    private void botTurn(GameSession session, Match match) {
        synchronized (match) {
            match.botPending = false;
            if (isInactive(session)) return;
            List<CheckersBoard.Move> legal = match.board.legalMoves(match.turn);
            if (legal.isEmpty()) {
                int winSeat = 1 - match.turn;
                session.end(humanAt(session, winSeat), plainActorWithBadge(session, winSeat, null, SIDE_NAMES[winSeat]));
                return;
            }
            int seat = match.turn;
            CheckersBoard.Move choice = BotPolicy.choose(legal, session.difficulty(), move -> {
                CheckersBoard.Square end = move.path().get(move.path().size() - 1);
                int advance = seat == 0 ? end.rank() : 7 - end.rank();
                return move.captures() * 100 + advance + (end.file() >= 2 && end.file() <= 5 ? 2 : 0);
            });
            applyMove(session, match, choice);
        }
        if (!isInactive(session)) prompt(session);
    }

    private void applyMove(GameSession session, Match match, CheckersBoard.Move move) {
        int mover = match.turn;
        CheckersBoard.Square start = move.path().get(0);
        CheckersPiece movedBefore = match.board.getPiece(start.rank(), start.file());
        boolean wasKing = movedBefore != null && movedBefore.isKing();
        match.board.move(move, mover);
        match.timer.onMoveCompleted(mover, System.nanoTime());
        match.movesPlayed++;
        match.selected = null;
        match.drawOfferedBy = null;
        if (move.captures() > 0 || !wasKing) {
            match.pliesWithoutProgress = 0;
        } else {
            match.pliesWithoutProgress++;
        }
        if (move.captures() > 0) {
            broadcastPersonalized(session, viewer ->
                    "<#FFD43B>⚡</#FFD43B> " + coloredActor(session, mover, viewer, SIDE_BADGES[mover], SIDE_HEX[mover])
                            + " <#FF6B6B>captured <bold>" + move.captures() + "</bold> piece" + (move.captures() > 1 ? "s" : "")
                            + "!</#FF6B6B> <dark_gray>(" + escapeMini(move.label()) + ")</dark_gray>");
            if (move.captures() >= 2) {
                toastPersonalized(session, mover == 0 ? "checkers-red-king" : "checkers-black-king",
                        viewer -> "<#FFD43B><bold>⚡ Multi-Jump (" + move.captures() + "x)!</bold></#FFD43B>",
                        viewer -> plainActorWithBadge(session, mover, viewer, SIDE_NAMES[mover]) + " chained " + move.captures() + " captures!",
                        "goal");
            }
        } else if (!isHumanSeat(session, mover)) {
            broadcastPersonalized(session, viewer ->
                    coloredActor(session, mover, viewer, SIDE_BADGES[mover], SIDE_HEX[mover])
                            + " <#ADB5BD>played</#ADB5BD> <#FFD43B>" + escapeMini(move.label()) + "</#FFD43B>");
        }
        if (!hasPieces(match.board, 1 - mover) || match.board.legalMoves(1 - mover).isEmpty()) {
            UUID winner = humanAt(session, mover);
            session.end(winner, plainActorWithBadge(session, mover, null, SIDE_NAMES[mover]));
            return;
        }
        if (match.pliesWithoutProgress >= 80) {
            session.broadcastMessage("<#FFD43B><bold>½ 40-Move Rule Draw!</bold></#FFD43B> <#ADB5BD>40 consecutive king moves with no capture.</#ADB5BD>");
            session.end(null);
            return;
        }
        match.turn = 1 - match.turn;
        match.timer.startTurn(match.turn, humanAt(session, match.turn) != null, System.nanoTime());
    }

    private static int countPieces(CheckersBoard board, boolean red) {
        int count = 0;
        for (int rank = 0; rank < 8; rank++) {
            for (int file = 0; file < 8; file++) {
                CheckersPiece p = board.getPiece(rank, file);
                if (p != null && p.isRed() == red) count++;
            }
        }
        return count;
    }

    private static boolean hasPieces(CheckersBoard board, int player) {
        return countPieces(board, player == 0) > 0;
    }

    private static List<String> boardLines(CheckersBoard board, int legalMoves) {
        List<String> lines = new ArrayList<>();
        lines.add("Legal moves: " + legalMoves + " • R/B are kings");
        for (int rank = 7; rank >= 0; rank--) {
            StringBuilder line = new StringBuilder().append(rank + 1).append(" | ");
            for (int file = 0; file < 8; file++) {
                CheckersPiece piece = board.getPiece(rank, file);
                line.append(piece == null ? '.' : switch (piece) {
                    case RED -> 'r';
                    case BLACK -> 'b';
                    case RED_KING -> 'R';
                    case BLACK_KING -> 'B';
                }).append(' ');
            }
            lines.add(line.append('|').toString());
        }
        lines.add("Files: a b c d e f g h");
        return lines;
    }

    private static String squareName(CheckersBoard.Square square) {
        return "" + (char) ('a' + square.file()) + (square.rank() + 1);
    }

    private static CheckersBoard.Square parseSquare(String value) {
        if (value == null || !value.matches("(?i)[a-h][1-8]")) return null;
        String lower = value.toLowerCase(Locale.ROOT);
        return new CheckersBoard.Square(lower.charAt(1) - '1', lower.charAt(0) - 'a');
    }

    private static int parseMoveIndex(String choice) {
        if (!choice.startsWith("move:")) return -1;
        try { return Integer.parseInt(choice.substring(5)); } catch (RuntimeException ignored) { return -1; }
    }

    static final class Match {
        final CheckersBoard board = new CheckersBoard();
        final MatchTimer timer;
        int turn;
        int movesPlayed;
        int pliesWithoutProgress;
        int lastNotifiedTurn = -1;
        CheckersBoard.Square selected;
        boolean botPending;
        UUID drawOfferedBy;

        Match(MatchTimer timer) {
            this.timer = timer;
        }
    }
}
