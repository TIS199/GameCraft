package io.github.tis199.gamecraft.chinesecheckers;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.ai.BotPolicy;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Chinese Checkers with 2–6 seats, distinct marble colors, named bots, HUD, and toasts. */
public final class ChineseCheckersModule extends AbstractGameModule {
    private static final String[] COLORS = {"Red", "Yellow", "Blue", "Green", "Purple", "Orange"};
    private static final String[] BADGES = {"★ Red", "★ Yellow", "★ Blue", "★ Green", "★ Purple", "★ Orange"};
    private static final String[] HEX = {"#FF6B6B", "#FFD43B", "#4DABF7", "#51CF66", "#CC5DE8", "#FF922B"};

    private final Map<UUID, StarGame> games = new ConcurrentHashMap<>();

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("chinese-checkers", "Chinese Checkers", "0.1.0", 1,
                "Chinese Checkers on a 121-hole star board for 2–6 players.");
    }
    @Override public int minPlayers() { return 2; }
    @Override public int maxPlayers() { return 6; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }

    @Override
    public boolean onPlayerForfeit(GameSession session, UUID playerId) {
        StarGame game = games.get(session.sessionId());
        if (game == null || session.totalPlayers() <= 2) return false;
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session)) return true;
            int seat = findSeat(session, playerId);
            if (seat < 0 || game.eliminated[seat]) return false;
            game.eliminated[seat] = true;
            game.board.removePlayer(seat);
            broadcastPersonalized(session, viewer ->
                    "<#FF8787>🏳</#FF8787> " + coloredActor(session, seat, viewer, BADGES[seat], HEX[seat])
                            + " <#ADB5BD>forfeited and left Chinese Checkers.</#ADB5BD>");
            int remaining = 0, survivor = -1;
            for (int s = 0; s < game.eliminated.length; s++) {
                if (!game.eliminated[s]) { remaining++; survivor = s; }
            }
            if (remaining <= 1) {
                session.end(survivor >= 0 ? humanAt(session, survivor) : null,
                        survivor >= 0 ? plainActorWithBadge(session, survivor, null, COLORS[survivor]) : "");
                return true;
            }
            if (game.turn == seat) {
                nextTurn(session, game);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
        return true;
    }

    @Override
    public void onSessionStart(GameSession session) {
        StarGame game = new StarGame(session.totalPlayers(), createMatchTimer(session));
        games.put(session.sessionId(), game);
        game.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, game.timer,
                () -> refreshTimerHud(session, game),
                seat -> handleTimeout(session, game, seat));
        broadcastPersonalized(session, viewer -> {
            StringBuilder roster = new StringBuilder();
            for (int s = 0; s < session.totalPlayers(); s++) {
                if (s > 0) roster.append(" <dark_gray>•</dark_gray> ");
                roster.append(coloredActor(session, s, viewer, BADGES[s], HEX[s]));
            }
            return "<gradient:#FFD43B:#CC5DE8><bold>★ Chinese Checkers Live!</bold></gradient> " + roster
                    + timerAnnouncementTag(session, game.timer);
        });
        toastPersonalized(session, "table-chinese-checkers",
                viewer -> "<#FFD43B><bold>★ Chinese Checkers</bold></#FFD43B>",
                viewer -> {
                    int mySeat = findSeat(session, viewer);
                    String base = mySeat >= 0 ? "You are " + COLORS[mySeat] + " • Hop across the star!" : "Race to the opposite star tip!";
                    return game.timer.isEnabled() ? base + " • " + game.timer.config().compactRuleLabel() : base;
                },
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("chinese-checkers") || isInactive(session)) return;
        StarGame game = games.get(session.sessionId());
        if (game == null) return;
        boolean changed = false;
        synchronized (game) {
            if (isInactive(session)) return;
            if (game.eliminated[game.turn] || !action.playerId().equals(humanAt(session, game.turn))) return;
            String choice = action.data().getOrDefault("choice", "");
            if (choice.equals("back")) {
                game.selected = null;
                changed = true;
            } else if (choice.equals("pass")) {
                if (!game.board.legalMoves(game.turn).isEmpty()) return;
                int passer = game.turn;
                broadcastPersonalized(session, viewer ->
                        coloredActor(session, passer, viewer, BADGES[passer], HEX[passer]) + " <#ADB5BD>passed their turn.</#ADB5BD>");
                nextTurn(session, game);
                changed = true;
            } else if (choice.startsWith("piece:")) {
                HexPosition clicked = parsePosition(choice.substring(6));
                if (clicked == null || !Integer.valueOf(game.turn).equals(game.board.pieces().get(clicked))) return;
                game.selected = clicked.equals(game.selected) ? null : clicked;
                changed = true;
            } else if (choice.startsWith("to:")) {
                HexPosition target = parsePosition(choice.substring(3));
                if (game.selected == null || target == null || !game.board.isValidMove(game.selected, target, game.turn)) return;
                int mover = game.turn;
                int dq = target.q() - game.selected.q();
                int dr = target.r() - game.selected.r();
                int dist = (Math.abs(dq) + Math.abs(dr) + Math.abs(dq + dr)) / 2;
                game.board.move(game.selected, target, mover);
                game.movesPlayed++;
                game.selected = null;
                if (dist >= 4) {
                    broadcastPersonalized(session, viewer ->
                            "<#63E6BE>⚡</#63E6BE> " + coloredActor(session, mover, viewer, BADGES[mover], HEX[mover])
                                    + " <#FFD43B>made a long chain hop across the star!</#FFD43B>");
                }
                if (game.board.hasPlayerWon(mover)) {
                    session.end(humanAt(session, mover), plainActorWithBadge(session, mover, null, COLORS[mover]));
                    return;
                }
                nextTurn(session, game);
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
        StarGame game = games.get(session.sessionId());
        if (game == null || isInactive(session)) return;
        int turn;
        UUID activeHuman;
        boolean notifyTurn;
        boolean scheduleBot = false;
        boolean hasSelection;
        List<String> summaryLines;
        List<MenuOption> options = new ArrayList<>();

        synchronized (game) {
            if (isInactive(session)) return;
            turn = game.turn;
            activeHuman = humanAt(session, turn);
            notifyTurn = activeHuman != null && game.lastNotifiedTurn != turn && game.movesPlayed > 0;
            game.lastNotifiedTurn = turn;
            hasSelection = game.selected != null;
            summaryLines = boardSummary(session, game.board, activeHuman);
            updateHud(session, game, activeHuman);

            if (activeHuman == null) {
                if (!game.botPending) {
                    game.botPending = true;
                    scheduleBot = true;
                }
            } else {
                options.add(new MenuOption("status",
                        "Chinese Checkers • " + plainActorWithBadge(session, turn, activeHuman, COLORS[turn]),
                        summaryLines));

                if (game.selected != null) {
                    options.add(new MenuOption("selected:" + encode(game.selected),
                            "Selected " + encode(game.selected), List.of()));
                    options.add(new MenuOption("back", "Deselect marble", List.of("Choose another piece")));
                    for (HexPosition destination : game.board.legalDestinations(game.selected, turn)) {
                        options.add(new MenuOption("to:" + encode(destination), "Hop to " + encode(destination), List.of()));
                    }
                }
                for (Map.Entry<HexPosition, Integer> piece : game.board.pieces().entrySet()) {
                    if (piece.getValue() == turn) {
                        options.add(new MenuOption("piece:" + encode(piece.getKey()),
                                COLORS[turn] + " marble at " + encode(piece.getKey()), List.of("Select marble")));
                    }
                }
                if (game.board.legalMoves(turn).isEmpty()) {
                    options.add(new MenuOption("pass", "No moves • Pass turn", List.of()));
                }
            }
        }

        if (notifyTurn) {
            toast(session, activeHuman, "chinese-" + COLORS[turn].toLowerCase(Locale.ROOT),
                    "<#51CF66><bold>★ Your Turn (" + COLORS[turn] + ")</bold></#51CF66>",
                    "<#E9ECEF>Click a " + COLORS[turn] + " marble to hop</#E9ECEF>",
                    "turn");
        }

        if (activeHuman == null) {
            String cpu = plainActorWithBadge(session, turn, null, COLORS[turn]);
            renderScene(session, null, cpu + " is thinking...",
                    List.of(new MenuOption("status", "Chinese Checkers • " + cpu, summaryLines)), "chinese-checkers");
            if (scheduleBot) {
                scheduleDelayed(session, 750L, () -> botTurn(session, game));
            }
            return;
        }
        openMenu(session, activeHuman, !hasSelection
                        ? COLORS[turn] + " to move"
                        : "Choose landing hole (" + COLORS[turn] + ")",
                options, "chinese-checkers");
    }

    private void refreshTimerHud(GameSession session, StarGame game) {
        if (isInactive(session)) return;
        int turn;
        synchronized (game) {
            if (isInactive(session)) return;
            turn = game.turn;
        }
        updateHud(session, game, humanAt(session, turn));
    }

    void handleTimeout(GameSession session, StarGame game, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session) || game.turn != timedOutSeat || game.eliminated[timedOutSeat]) return;
            MatchTimerConfig.TimeoutBehavior behavior = game.timer.config().timeoutBehavior();
            if (behavior == MatchTimerConfig.TimeoutBehavior.ELIMINATE) {
                game.eliminated[timedOutSeat] = true;
                game.selected = null;
                game.board.removePlayer(timedOutSeat);
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                + " <#FF6B6B>is OUT of the game!</#FF6B6B>");
                toastPersonalized(session, "table-chinese-checkers",
                        viewer -> "<#FF6B6B><bold>⏱ Player Out!</bold></#FF6B6B>",
                        viewer -> plainActorWithBadge(session, timedOutSeat, viewer, COLORS[timedOutSeat]) + " ran out of time!",
                        "warning");
                int remaining = 0;
                int survivor = -1;
                for (int s = 0; s < game.eliminated.length; s++) {
                    if (!game.eliminated[s]) { remaining++; survivor = s; }
                }
                if (remaining == 1) {
                    session.end(humanAt(session, survivor), plainActorWithBadge(session, survivor, null, COLORS[survivor]));
                    return;
                }
                if (remaining == 0) {
                    session.end(null);
                    return;
                }
                nextTurn(session, game);
                reprompt = true;
            } else if (behavior == MatchTimerConfig.TimeoutBehavior.AUTO_MOVE) {
                List<ChineseCheckersBoard.Move> moves = game.board.legalMoves(timedOutSeat);
                if (!moves.isEmpty()) {
                    ChineseCheckersBoard.Move best = moves.get(0);
                    int bestScore = Integer.MIN_VALUE;
                    for (ChineseCheckersBoard.Move m : moves) {
                        int sc = game.board.scoreMove(m, timedOutSeat);
                        if (sc > bestScore) { bestScore = sc; best = m; }
                    }
                    game.board.move(best.from(), best.to(), timedOutSeat);
                    game.movesPlayed++;
                    game.selected = null;
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                    + " <#ADB5BD>auto-moved a marble.</#ADB5BD>");
                    if (game.board.hasPlayerWon(timedOutSeat)) {
                        session.end(humanAt(session, timedOutSeat), plainActorWithBadge(session, timedOutSeat, null, COLORS[timedOutSeat]));
                        return;
                    }
                } else {
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                    + " <#ADB5BD>passed.</#ADB5BD>");
                }
                nextTurn(session, game);
                reprompt = true;
            } else {
                broadcastPersonalized(session, viewer ->
                        "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                + " <#ADB5BD>lost their turn!</#ADB5BD>");
                nextTurn(session, game);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHud(GameSession session, StarGame game, UUID activeHuman) {
        int turn = game.turn;
        String clockTag = game.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + game.timer.formatHudBadge() : "";
        session.updateMatchHud(activeHuman, game.timer.activeProgress(), game.timer.isUrgent(),
                viewer -> (viewer != null && viewer.equals(activeHuman)
                        ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> " + coloredActor(session, turn, viewer, BADGES[turn], HEX[turn])
                        : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turn, viewer, BADGES[turn], HEX[turn])) + clockTag,
                viewer -> {
                    List<String> lines = new ArrayList<>();
                    for (int s = 0; s < session.totalPlayers(); s++) {
                        if (game.eliminated[s]) {
                            lines.add("<dark_gray>✕ </dark_gray>" + coloredActor(session, s, viewer, BADGES[s], HEX[s])
                                    + " <dark_gray>—</dark_gray> <#FF6B6B>OUT</#FF6B6B>");
                            continue;
                        }
                        String prefix = s == turn ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>";
                        lines.add(prefix + coloredActor(session, s, viewer, BADGES[s], HEX[s]) + game.timer.formatSeatClockMini(s));
                    }
                    return lines;
                });
    }

    private void botTurn(GameSession session, StarGame game) {
        synchronized (game) {
            game.botPending = false;
            if (isInactive(session)) return;
            List<ChineseCheckersBoard.Move> moves = game.board.legalMoves(game.turn);
            if (moves.isEmpty()) {
                nextTurn(session, game);
            } else {
                int seat = game.turn;
                ChineseCheckersBoard.Move move = BotPolicy.choose(moves, session.difficulty(),
                        candidate -> game.board.scoreMove(candidate, seat));
                game.board.move(move.from(), move.to(), seat);
                game.movesPlayed++;
                if (game.board.hasPlayerWon(seat)) {
                    session.end(humanAt(session, seat), plainActorWithBadge(session, seat, null, COLORS[seat]));
                    return;
                }
                nextTurn(session, game);
            }
        }
        if (!isInactive(session)) prompt(session);
    }

    private int findSeat(GameSession session, UUID playerId) {
        for (int s = 0; s < session.totalPlayers(); s++) {
            if (playerId != null && playerId.equals(humanAt(session, s))) return s;
        }
        return -1;
    }

    private void nextTurn(GameSession session, StarGame game) {
        game.timer.onMoveCompleted(game.turn, System.nanoTime());
        game.selected = null;
        int total = session.totalPlayers();
        for (int step = 1; step <= total; step++) {
            int candidate = (game.turn + step) % total;
            if (!game.eliminated[candidate]) {
                game.turn = candidate;
                break;
            }
        }
        game.timer.startTurn(game.turn, humanAt(session, game.turn) != null, System.nanoTime());
    }

    private static HexPosition parsePosition(String value) {
        try {
            String[] parts = value.split(",");
            return parts.length == 2 ? new HexPosition(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])) : null;
        } catch (RuntimeException ignored) { return null; }
    }

    private static String encode(HexPosition position) { return position.q() + "," + position.r(); }

    // Preserves "Seat X pieces: ..." lines required by GameBoardRenderer.addChinese!
    private List<String> boardSummary(GameSession session, ChineseCheckersBoard board, UUID viewerId) {
        List<String> lines = new ArrayList<>();
        StringBuilder playersLine = new StringBuilder("Players: ");
        for (int seat = 0; seat < board.playerCount(); seat++) {
            if (seat > 0) playersLine.append(" • ");
            playersLine.append(COLORS[seat]).append('=').append(plainActor(session, seat, viewerId));
        }
        lines.add(playersLine.toString());
        for (int seat = 0; seat < board.playerCount(); seat++) {
            int player = seat;
            String positions = board.pieces().entrySet().stream()
                    .filter(entry -> entry.getValue() == player)
                    .map(entry -> encode(entry.getKey())).sorted().reduce((a, b) -> a + "  " + b).orElse("none");
            lines.add("Seat " + (seat + 1) + " pieces: " + positions);
        }
        return lines;
    }

    static final class StarGame {
        final ChineseCheckersBoard board;
        final boolean[] eliminated;
        final MatchTimer timer;
        int turn;
        int movesPlayed;
        int lastNotifiedTurn = -1;
        HexPosition selected;
        boolean botPending;

        StarGame(int players, MatchTimer timer) {
            board = new ChineseCheckersBoard(players);
            eliminated = new boolean[players];
            this.timer = timer;
        }
    }
}
