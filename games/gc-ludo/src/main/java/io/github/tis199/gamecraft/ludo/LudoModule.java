package io.github.tis199.gamecraft.ludo;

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
import java.util.concurrent.ThreadLocalRandom;

/** Multiplayer Ludo with optional computer-controlled seats, personalized names, HUD, and toasts. */
public final class LudoModule extends AbstractGameModule {
    private static final String[] COLORS = {"Red", "Yellow", "Blue", "Green"};
    private static final String[] BADGES = {"● Red", "● Yellow", "● Blue", "● Green"};
    private static final String[] HEX = {"#FF6B6B", "#FFD43B", "#4DABF7", "#51CF66"};

    private final Map<UUID, LudoGame> games = new ConcurrentHashMap<>();

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("ludo", "Ludo", "0.1.0", 1,
                "Classic four-token Ludo for 2–4 players.");
    }
    @Override public int minPlayers() { return 2; }
    @Override public int maxPlayers() { return 4; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }

    @Override
    public void onSessionStart(GameSession session) {
        boolean teams = Boolean.parseBoolean(session.properties().getOrDefault("team-mode", "false"));
        LudoGame game = new LudoGame(session.totalPlayers(), teams, createMatchTimer(session));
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
            return (teams
                    ? "<gradient:#FF6B6B:#4DABF7><bold>✦ 2v2 Team Ludo Live!</bold></gradient> "
                    : "<gradient:#FFD43B:#FF922B><bold>✦ Ludo Live!</bold></gradient> ")
                    + roster + timerAnnouncementTag(session, game.timer);
        });
        toastPersonalized(session, "table-ludo",
                viewer -> "<#FFD43B><bold>🎲 Ludo Started!</bold></#FFD43B>",
                viewer -> {
                    int mySeat = findSeat(session, viewer);
                    String base = mySeat >= 0 ? "You play as " + COLORS[mySeat] + " • Roll 6 to launch!" : "Watch the Ludo race!";
                    return game.timer.isEnabled() ? base + " • " + game.timer.config().compactRuleLabel() : base;
                },
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("ludo") || isInactive(session)) return;
        LudoGame game = games.get(session.sessionId());
        if (game == null) return;
        boolean changed = false;
        synchronized (game) {
            if (isInactive(session)) return;
            if (game.eliminated[game.turn] || !action.playerId().equals(humanAt(session, game.turn))) return;
            String choice = action.data().getOrDefault("choice", "");
            if (choice.equals("roll") && game.dice == 0) {
                int roller = game.turn;
                int rolled = ThreadLocalRandom.current().nextInt(1, 7);
                game.dice = rolled;
                game.lastDice = rolled;
                game.rollsPlayed++;
                game.legal = game.board.legalTokens(roller, rolled);
                if (game.legal.isEmpty()) {
                    broadcastPersonalized(session, viewer ->
                            "🎲 " + coloredActor(session, roller, viewer, BADGES[roller], HEX[roller])
                                    + " <#ADB5BD>rolled</#ADB5BD> <#FFD43B><bold>" + rolled + "</bold></#FFD43B> "
                                    + "<dark_gray>— no token can move.</dark_gray>");
                    nextTurn(session, game, false);
                } else {
                    broadcastPersonalized(session, viewer ->
                            "🎲 " + coloredActor(session, roller, viewer, BADGES[roller], HEX[roller])
                                    + " <#ADB5BD>rolled</#ADB5BD> <#51CF66><bold>" + rolled + "</bold></#51CF66>! "
                                    + (viewer != null && viewer.equals(action.playerId())
                                    ? "<#FFD43B>Click a glowing token to move.</#FFD43B>"
                                    : "<#ADB5BD>Choosing a token...</#ADB5BD>"));
                }
                changed = true;
            } else if (choice.startsWith("token:")) {
                int token = parse(choice.substring(6));
                if (!game.legal.contains(token)) return;
                move(session, game, token);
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
        LudoGame game = games.get(session.sessionId());
        if (game == null || isInactive(session)) return;
        UUID activeHuman = humanAt(session, game.turn);
        updateHud(session, game, activeHuman);

        if (activeHuman != null && game.lastNotifiedTurn != game.turn && game.rollsPlayed > 0) {
            game.lastNotifiedTurn = game.turn;
            toast(session, activeHuman, "ludo-" + COLORS[game.turn].toLowerCase(Locale.ROOT),
                    "<#51CF66><bold>🎲 Your Turn (" + COLORS[game.turn] + ")</bold></#51CF66>",
                    "<#E9ECEF>Click the center die to roll!</#E9ECEF>",
                    "turn");
        } else {
            game.lastNotifiedTurn = game.turn;
        }

        if (activeHuman == null) {
            String cpu = plainActorWithBadge(session, game.turn, null, COLORS[game.turn]);
            renderScene(session, null, cpu + "'s turn",
                    List.of(new MenuOption("status", "Ludo • " + cpu, summary(session, game, null))), "ludo");
            synchronized (game) {
                if (!game.botPending) {
                    game.botPending = true;
                    runBot(() -> botTurn(session, game));
                }
            }
            return;
        }
        List<MenuOption> options = new ArrayList<>();
        options.add(new MenuOption("status",
                "Ludo • " + plainActorWithBadge(session, game.turn, activeHuman, COLORS[game.turn]),
                summary(session, game, activeHuman)));
        if (game.dice == 0) {
            options.add(new MenuOption("roll", "Roll the die", List.of("Click the center die or use the hotbar")));
        } else {
            for (int token : game.legal) {
                String label = game.board.progress(game.turn, token) < 0
                        ? "Launch token #" + (token + 1) + " from yard"
                        : "Advance token #" + (token + 1) + " (+" + game.dice + ")";
                options.add(new MenuOption("token:" + token, label, List.of()));
            }
        }
        openMenu(session, activeHuman, game.dice == 0 ? "Roll the die (" + COLORS[game.turn] + ")"
                : "Rolled " + game.dice + " • Choose token", options, "ludo");
    }

    private void refreshTimerHud(GameSession session, LudoGame game) {
        if (isInactive(session)) return;
        int turn;
        synchronized (game) {
            if (isInactive(session)) return;
            turn = game.turn;
        }
        updateHud(session, game, humanAt(session, turn));
    }

    void handleTimeout(GameSession session, LudoGame game, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session) || game.turn != timedOutSeat || game.eliminated[timedOutSeat]) return;
            MatchTimerConfig.TimeoutBehavior behavior = game.timer.config().timeoutBehavior();
            if (behavior == MatchTimerConfig.TimeoutBehavior.ELIMINATE) {
                game.eliminated[timedOutSeat] = true;
                game.board.resetPlayer(timedOutSeat);
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                + " <#FF6B6B>is OUT of the game!</#FF6B6B>");
                toastPersonalized(session, "table-ludo",
                        viewer -> "<#FF6B6B><bold>⏱ Player Out!</bold></#FF6B6B>",
                        viewer -> plainActorWithBadge(session, timedOutSeat, viewer, COLORS[timedOutSeat]) + " ran out of time!",
                        "warning");
                if (checkEliminationWinner(session, game)) return;
                nextTurn(session, game, false);
                reprompt = true;
            } else if (behavior == MatchTimerConfig.TimeoutBehavior.SKIP_TURN) {
                broadcastPersonalized(session, viewer ->
                        "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                + " <#ADB5BD>lost their turn!</#ADB5BD>");
                nextTurn(session, game, false);
                reprompt = true;
            } else {
                // AUTO_MOVE (default for Ludo)
                if (game.dice == 0) {
                    game.dice = ThreadLocalRandom.current().nextInt(1, 7);
                    game.lastDice = game.dice;
                    game.rollsPlayed++;
                    game.legal = game.board.legalTokens(timedOutSeat, game.dice);
                }
                int rolled = game.dice;
                if (game.legal.isEmpty()) {
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                    + " <#ADB5BD>auto-rolled</#ADB5BD> <#FFD43B>" + rolled + "</#FFD43B> <dark_gray>— no legal move.</dark_gray>");
                    nextTurn(session, game, false);
                } else {
                    int token = game.legal.get(0);
                    int bestScore = Integer.MIN_VALUE;
                    for (int cand : game.legal) {
                        int sc = scoreToken(game.board, timedOutSeat, cand, rolled);
                        if (sc > bestScore) { bestScore = sc; token = cand; }
                    }
                    int chosen = token;
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, BADGES[timedOutSeat], HEX[timedOutSeat])
                                    + " <#ADB5BD>auto-moved token #" + (chosen + 1) + " (rolled " + rolled + ").</#ADB5BD>");
                    move(session, game, chosen);
                }
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHud(GameSession session, LudoGame game, UUID activeHuman) {
        int turn = game.turn;
        String stepInfo = game.dice == 0
                ? " <dark_gray>•</dark_gray> <#FFD43B>Roll Die</#FFD43B>"
                : " <dark_gray>•</dark_gray> <#63E6BE>Rolled " + game.dice + " — Pick Token</#63E6BE>";
        String clockTag = game.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + game.timer.formatHudBadge() : "";
        session.updateMatchHud(activeHuman, game.timer.activeProgress(), game.timer.isUrgent(),
                viewer -> (viewer != null && viewer.equals(activeHuman)
                        ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> " + coloredActor(session, turn, viewer, BADGES[turn], HEX[turn])
                        : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turn, viewer, BADGES[turn], HEX[turn])) + stepInfo + clockTag,
                viewer -> {
                    List<String> lines = new ArrayList<>();
                    for (int s = 0; s < session.totalPlayers(); s++) {
                        if (game.eliminated[s]) {
                            lines.add("<dark_gray>✕ </dark_gray>" + coloredActor(session, s, viewer, BADGES[s], HEX[s])
                                    + " <dark_gray>—</dark_gray> <#FF6B6B>OUT</#FF6B6B>");
                            continue;
                        }
                        int finished = game.finishedCount(s);
                        int out = game.activeCount(s);
                        String prefix = s == turn ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>";
                        lines.add(prefix + coloredActor(session, s, viewer, BADGES[s], HEX[s])
                                + " <dark_gray>—</dark_gray> <#51CF66>" + finished + "/4 home</#51CF66>"
                                + " <dark_gray>(" + out + " on track)</dark_gray>"
                                + game.timer.formatSeatClockMini(s));
                    }
                    return lines;
                });
    }

    private void botTurn(GameSession session, LudoGame game) {
        synchronized (game) {
            game.botPending = false;
            if (isInactive(session)) return;
            int seat = game.turn;
            if (game.dice == 0) {
                game.dice = ThreadLocalRandom.current().nextInt(1, 7);
                game.lastDice = game.dice;
                game.rollsPlayed++;
                game.legal = game.board.legalTokens(seat, game.dice);
            }
            int rolled = game.dice;
            if (game.legal.isEmpty()) {
                broadcastPersonalized(session, viewer ->
                        "🎲 " + coloredActor(session, seat, viewer, BADGES[seat], HEX[seat])
                                + " <#ADB5BD>rolled</#ADB5BD> <#FFD43B>" + rolled + "</#FFD43B> <dark_gray>— no legal move.</dark_gray>");
                nextTurn(session, game, false);
            } else {
                int token = BotPolicy.choose(game.legal, session.difficulty(),
                        candidate -> scoreToken(game.board, seat, candidate, rolled));
                broadcastPersonalized(session, viewer ->
                        "🎲 " + coloredActor(session, seat, viewer, BADGES[seat], HEX[seat])
                                + " <#ADB5BD>rolled</#ADB5BD> <#FFD43B><bold>" + rolled + "</bold></#FFD43B> "
                                + "<#ADB5BD>and moved token #" + (token + 1) + ".</#ADB5BD>");
                move(session, game, token);
            }
        }
        if (!isInactive(session)) prompt(session);
    }

    private void move(GameSession session, LudoGame game, int token) {
        int seat = game.turn;
        int dice = game.dice;
        int captures = game.board.move(seat, token, dice);
        if (game.board.hasPlayerWon(seat)) {
            UUID winner = humanAt(session, seat);
            if (winner == null && game.board.teamMode()) {
                winner = humanAt(session, (seat + 2) % 4);
            }
            String winnerLabel = game.board.teamMode()
                    ? (game.board.teamOf(seat) == 0
                    ? plainActor(session, 0, null) + " & " + plainActor(session, 2, null) + " (Red + Blue)"
                    : plainActor(session, 1, null) + " & " + plainActor(session, 3, null) + " (Yellow + Green)")
                    : plainActorWithBadge(session, seat, null, COLORS[seat]);
            session.end(winner, winnerLabel);
            return;
        }
        if (captures > 0) {
            broadcastPersonalized(session, viewer ->
                    "<#FF6B6B><bold>💥 Capture!</bold></#FF6B6B> "
                            + coloredActor(session, seat, viewer, BADGES[seat], HEX[seat])
                            + " <#FFD43B>sent " + captures + " opponent token" + (captures > 1 ? "s" : "")
                            + " back to base and earned a bonus roll!</#FFD43B>");
            toastPersonalized(session, "ludo-" + COLORS[seat].toLowerCase(Locale.ROOT),
                    viewer -> "<#FF6B6B><bold>💥 Token Captured!</bold></#FF6B6B>",
                    viewer -> plainActorWithBadge(session, seat, viewer, COLORS[seat]) + " knocked out " + captures + " token(s)!",
                    "warning");
        }
        if (dice == 6) game.consecutiveSixes++; else game.consecutiveSixes = 0;
        boolean seatHasUnfinished = game.finishedCount(seat) < 4;
        boolean extraRoll = seatHasUnfinished && ((dice == 6 && game.consecutiveSixes < 3) || captures > 0);
        nextTurn(session, game, extraRoll);
    }

    private void nextTurn(GameSession session, LudoGame game, boolean extraRoll) {
        game.timer.onMoveCompleted(game.turn, System.nanoTime());
        if (!extraRoll || game.eliminated[game.turn]) {
            game.consecutiveSixes = 0;
            int total = session.totalPlayers();
            for (int step = 1; step <= total; step++) {
                int candidate = (game.turn + step) % total;
                if (!game.eliminated[candidate] && (!game.board.teamMode() || game.finishedCount(candidate) < 4)) {
                    game.turn = candidate;
                    break;
                }
            }
        }
        game.dice = 0;
        game.legal = List.of();
        game.timer.startTurn(game.turn, humanAt(session, game.turn) != null, System.nanoTime());
    }

    private boolean checkEliminationWinner(GameSession session, LudoGame game) {
        if (game.board.teamMode()) {
            boolean teamAAlive = !game.eliminated[0] || !game.eliminated[2];
            boolean teamBAlive = !game.eliminated[1] || !game.eliminated[3];
            if (teamAAlive && !teamBAlive) {
                UUID winner = !game.eliminated[0] && humanAt(session, 0) != null ? humanAt(session, 0) : humanAt(session, 2);
                session.end(winner, plainActor(session, 0, null) + " & " + plainActor(session, 2, null) + " (Red + Blue)");
                return true;
            }
            if (teamBAlive && !teamAAlive) {
                UUID winner = !game.eliminated[1] && humanAt(session, 1) != null ? humanAt(session, 1) : humanAt(session, 3);
                session.end(winner, plainActor(session, 1, null) + " & " + plainActor(session, 3, null) + " (Yellow + Green)");
                return true;
            }
            if (!teamAAlive && !teamBAlive) {
                session.end(null);
                return true;
            }
            return false;
        }
        int remaining = 0;
        int survivor = -1;
        for (int s = 0; s < game.eliminated.length; s++) {
            if (!game.eliminated[s]) { remaining++; survivor = s; }
        }
        if (remaining == 1) {
            session.end(humanAt(session, survivor), plainActorWithBadge(session, survivor, null, COLORS[survivor]));
            return true;
        }
        if (remaining == 0) {
            session.end(null);
            return true;
        }
        return false;
    }

    private int findSeat(GameSession session, UUID playerId) {
        for (int s = 0; s < session.totalPlayers(); s++) {
            if (playerId != null && playerId.equals(humanAt(session, s))) return s;
        }
        return -1;
    }

    private static int scoreToken(LudoBoard board, int seat, int token, int dice) {
        int current = board.progress(seat, token);
        if (current < 0) return 60;
        int score = current + dice;
        if (current + dice == LudoBoard.FINISH_PROGRESS) score += 100;
        if (current + dice < LudoBoard.TRACK_LENGTH) {
            int destination = (board.startSquare(seat) + current + dice) % LudoBoard.TRACK_LENGTH;
            if (!board.isSafeSquare(destination)) {
                for (int other = 0; other < board.playerCount(); other++) {
                    if (other == seat || (board.teamMode() && board.teamOf(other) == board.teamOf(seat))) continue;
                    for (int piece = 0; piece < 4; piece++) {
                        if (board.progress(other, piece) >= 0 && board.progress(other, piece) < LudoBoard.TRACK_LENGTH
                                && board.trackSquare(other, piece) == destination) score += 50;
                    }
                }
            }
        }
        return score;
    }

    // Preserves "(?:>\\s*)?(Red|Yellow|Blue|Green)(?:\\s+•[^:]*)?:\\s*(.*)" for GameBoardRenderer!
    private List<String> summary(GameSession session, LudoGame game, UUID viewerId) {
        List<String> lines = new ArrayList<>();
        for (int seat = 0; seat < session.totalPlayers(); seat++) {
            String owner = plainActor(session, seat, viewerId);
            String team = game.board.teamMode() ? (game.board.teamOf(seat) == 0 ? " (Team A)" : " (Team B)") : "";
            lines.add((seat == game.turn ? "> " : "") + COLORS[seat] + " • " + owner + team + ": " + game.tokenSummary(seat));
        }
        lines.add(game.dice == 0 ? "Roll the die • Last: " + game.lastDice : "Dice: " + game.dice);
        return lines;
    }

    private static int parse(String value) {
        try { return Integer.parseInt(value); } catch (RuntimeException ignored) { return -1; }
    }

    static final class LudoGame {
        final LudoBoard board;
        final boolean[] eliminated;
        final MatchTimer timer;
        int turn;
        int dice;
        int lastDice = 6;
        int rollsPlayed;
        int consecutiveSixes;
        int lastNotifiedTurn = -1;
        List<Integer> legal = List.of();
        boolean botPending;

        LudoGame(int players, boolean teamMode, MatchTimer timer) {
            board = new LudoBoard(players, teamMode);
            eliminated = new boolean[players];
            this.timer = timer;
        }

        String tokenSummary(int player) {
            List<String> states = new ArrayList<>();
            for (int token = 0; token < 4; token++) {
                int progress = board.progress(player, token);
                states.add(progress < 0 ? "base" : progress == LudoBoard.FINISH_PROGRESS ? "finished" : Integer.toString(progress));
            }
            return String.join(", ", states);
        }

        int finishedCount(int player) {
            int c = 0;
            for (int t = 0; t < 4; t++) if (board.progress(player, t) == LudoBoard.FINISH_PROGRESS) c++;
            return c;
        }

        int activeCount(int player) {
            int c = 0;
            for (int t = 0; t < 4; t++) {
                int p = board.progress(player, t);
                if (p >= 0 && p < LudoBoard.FINISH_PROGRESS) c++;
            }
            return c;
        }
    }
}
