package io.github.tis199.gamecraft.chess;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;
import io.github.tis199.gamecraft.api.EngineConfig;
import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.api.ModuleConfiguration;
import io.github.tis199.gamecraft.engine.ai.UciEngine;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Legal standard chess. Computer play requires the configured Stockfish-compatible UCI engine. */
public final class ChessModule extends AbstractGameModule {
    private static final Pattern SHA_256 = Pattern.compile("[a-fA-F0-9]{64}");
    private static final String[] SIDE_BADGES = {"♔ White", "♚ Black"};
    private static final String[] SIDE_HEX = {"#F8F9FA", "#ADB5BD"};

    private final Map<UUID, ChessMatch> matches = new ConcurrentHashMap<>();
    private final Logger logger = Logger.getLogger("GameCraft");
    private StockfishManager engines;
    private Path moduleData;
    private ModuleConfiguration moduleConfig;
    private String enginePath;
    private String engineUrl;
    private String engineSha256;
    private int maxThreads;
    private int maxMemoryMb;
    private int threads;
    private int hashMb;
    private int timeoutMs;

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("chess", "Chess", "0.2.0", 1,
                "Legal standard chess, human multiplayer, and Stockfish computer play.");
    }
    @Override public int minPlayers() { return 2; }
    @Override public int maxPlayers() { return 2; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }
    @Override public boolean supportsDrawOffer() { return true; }

    @Override
    public void onLoad(GameModuleContext context) {
        super.onLoad(context);
        moduleData = context.dataFolder();
        moduleConfig = context.configuration();
        enginePath = context.configuration().getString("engine.path").orElse("engines/stockfish-16");
        engineUrl = context.configuration().getString("engine.download-url").orElse("").trim();
        engineSha256 = context.configuration().getString("engine.download-sha256").orElse("").trim();
        Path configured = Path.of(enginePath);
        if (!configured.isAbsolute()) configured = moduleData.resolve(configured);
        if (!engineUrl.isBlank() && !SHA_256.matcher(engineSha256).matches()) {
            throw new IllegalStateException("Chess engine downloads require the exact 64-character engine.download-sha256 checksum.");
        }
        if (!Files.isRegularFile(configured) && engineUrl.isBlank()) {
            logger.warning("Stockfish executable not found at " + configured.toAbsolutePath().normalize()
                    + ". Human-vs-human Chess works normally; install Stockfish or configure engine.download-url in games/chess.yml for vs-Computer Chess.");
        }

        int availableThreads = Math.max(1, Runtime.getRuntime().availableProcessors());
        maxThreads = Math.max(1, Math.min(availableThreads,
                context.configuration().getInt("engine.max-threads", 2)));
        maxMemoryMb = Math.max(16, Math.min(65_536,
                context.configuration().getInt("engine.max-memory-mb", 128)));
        threads = Math.max(1, Math.min(maxThreads,
                context.configuration().getInt("engine.options.threads", 2)));
        hashMb = Math.max(16, Math.min(maxMemoryMb,
                context.configuration().getInt("engine.options.hash-mb", 128)));
        timeoutMs = Math.max(1000, context.configuration().getInt("engine.timeout-ms", 15000));
        engines = new StockfishManager(logger);
    }

    @Override
    public void onSessionStart(GameSession session) {
        ChessMatch match = new ChessMatch(createMatchTimer(session));
        matches.put(session.sessionId(), match);
        match.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, match.timer,
                () -> refreshTimerHud(session, match),
                seat -> handleTimeout(session, match, seat));
        broadcastPersonalized(session, viewer -> "<gradient:#FFD43B:#FF922B><bold>♟ Chess Started!</bold></gradient> "
                + coloredActor(session, 0, viewer, SIDE_BADGES[0], SIDE_HEX[0])
                + " <dark_gray>vs</dark_gray> "
                + coloredActor(session, 1, viewer, SIDE_BADGES[1], SIDE_HEX[1])
                + timerAnnouncementTag(session, match.timer));
        toastPersonalized(session, "table-chess",
                viewer -> "<#FFD43B><bold>♟ Chess Match Live</bold></#FFD43B>",
                viewer -> plainActorWithBadge(session, 0, viewer, "White") + " vs "
                        + plainActorWithBadge(session, 1, viewer, "Black")
                        + (match.timer.isEnabled() ? " • " + match.timer.config().compactRuleLabel() : ""),
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("chess") || isInactive(session)) return;
        ChessMatch match = matches.get(session.sessionId());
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
                                    + " accepted the draw! Match drawn by agreement.</#63E6BE>");
                    session.end(null);
                    return;
                }
                if (match.drawOfferedBy == null) {
                    match.drawOfferedBy = action.playerId();
                    UUID otherId = humanAt(session, 1 - offerSeat);
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>½ " + coloredActor(session, offerSeat, viewer, SIDE_BADGES[offerSeat], SIDE_HEX[offerSeat])
                                    + " offered a draw.</#FFD43B> <#ADB5BD>Click Accept Draw or use Hotbar Slot 2 to accept.</#ADB5BD>");
                    if (otherId != null) {
                        toast(session, otherId, "gamecraft-control",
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
            Side side = match.board.getSideToMove();
            if (!action.playerId().equals(humanAt(session, seat(side)))) return;
            String choice = action.data().getOrDefault("choice", "");
            if (choice.startsWith("square:")) {
                Square square = parseSquare(choice.substring("square:".length()));
                if (square == null) return;
                Piece piece = match.board.getPiece(square);
                if (match.selected == square) {
                    match.selected = null;
                    match.pendingPromotion = null;
                } else if (piece != Piece.NONE && piece.getPieceSide() == side) {
                    match.selected = square;
                    match.pendingPromotion = null;
                } else {
                    match.selected = null;
                    match.pendingPromotion = null;
                }
                changed = true;
            } else if (choice.startsWith("destination:")) {
                Square destination = parseSquare(choice.substring("destination:".length()));
                if (match.selected == null || destination == null) return;
                List<Move> candidates = legalFrom(match.board, match.selected).stream()
                        .filter(move -> move.getTo() == destination).toList();
                if (candidates.isEmpty()) return;
                if (candidates.size() == 1) {
                    applyMove(session, match, seat(side), candidates.get(0));
                } else {
                    match.pendingPromotion = destination;
                }
                changed = true;
            } else if (choice.startsWith("promote:")) {
                if (match.selected == null || match.pendingPromotion == null) return;
                String piece = choice.substring("promote:".length());
                Move promotion = legalFrom(match.board, match.selected).stream()
                        .filter(move -> move.getTo() == match.pendingPromotion)
                        .filter(move -> move.getPromotion() != Piece.NONE)
                        .filter(move -> move.getPromotion().getFenSymbol().equalsIgnoreCase(piece))
                        .findFirst().orElse(null);
                if (promotion == null) return;
                applyMove(session, match, seat(side), promotion);
                changed = true;
            } else if (choice.equals("cancel-promotion")) {
                match.pendingPromotion = null;
                changed = true;
            }
        }
        if (changed && !isInactive(session)) prompt(session);
    }

    @Override
    public void onSessionEnd(GameSession session) {
        matches.remove(session.sessionId());
        if (engines != null && session != null) engines.closeEngine(session.sessionId().toString());
        closeScene(session);
    }

    @Override
    public void onDisable() {
        if (engines != null) engines.closeAll();
        matches.clear();
        closeScenes();
    }

    private void prompt(GameSession session) {
        ChessMatch match = matches.get(session.sessionId());
        if (match == null || isInactive(session)) return;
        Side side;
        int turnSeat;
        String turnColor;
        UUID activeHuman;
        boolean inCheck;
        boolean notifyTurn;
        boolean scheduleBot = false;
        List<String> lines;
        List<MenuOption> options = new ArrayList<>();

        synchronized (match) {
            if (isInactive(session)) return;
            side = match.board.getSideToMove();
            turnSeat = seat(side);
            turnColor = side == Side.WHITE ? "White" : "Black";
            activeHuman = humanAt(session, turnSeat);
            inCheck = match.board.isKingAttacked();
            notifyTurn = activeHuman != null && match.lastNotifiedTurnSeat != turnSeat && match.movesPlayed > 0;
            match.lastNotifiedTurnSeat = turnSeat;
            lines = boardLines(match.board, match.timer);
            updateHud(session, match, turnSeat, activeHuman);

            if (activeHuman == null) {
                if (!match.botPending) {
                    match.botPending = true;
                    scheduleBot = true;
                }
            } else {
                String ownerLabel = plainActorWithBadge(session, turnSeat, activeHuman, turnColor);
                options.add(new MenuOption("status", turnColor + " • " + ownerLabel + " to move", lines));
                if (match.pendingPromotion != null) {
                    if (match.selected != null) {
                        options.add(new MenuOption("selected:" + toLower(match.selected),
                                "Selected " + toLower(match.selected), List.of()));
                    }
                    options.add(new MenuOption("promoting:" + toLower(match.pendingPromotion),
                            "Promoting on " + toLower(match.pendingPromotion), List.of("Choose piece")));
                    options.add(new MenuOption("promote:q", "Promote to Queen", List.of("Recommended")));
                    options.add(new MenuOption("promote:r", "Promote to Rook", List.of()));
                    options.add(new MenuOption("promote:b", "Promote to Bishop", List.of()));
                    options.add(new MenuOption("promote:n", "Promote to Knight", List.of()));
                    options.add(new MenuOption("cancel-promotion", "Cancel", List.of()));
                } else {
                    if (match.selected != null) {
                        options.add(new MenuOption("selected:" + toLower(match.selected),
                                "Selected " + toLower(match.selected), List.of()));
                    }
                    for (int rank = 1; rank <= 8; rank++) {
                        for (char file = 'a'; file <= 'h'; file++) {
                            Square square = parseSquare("" + file + rank);
                            Piece piece = match.board.getPiece(square);
                            if (piece != Piece.NONE && piece.getPieceSide() == side) {
                                options.add(new MenuOption("square:" + ("" + file + rank),
                                        piece.getPieceType().name() + " on " + file + rank,
                                        List.of("Select this piece")));
                            }
                        }
                    }
                    if (match.selected != null) {
                        java.util.Set<String> seenDest = new java.util.LinkedHashSet<>();
                        for (Move move : legalFrom(match.board, match.selected)) {
                            String dest = toLower(move.getTo());
                            if (seenDest.add(dest)) {
                                options.add(new MenuOption("destination:" + dest,
                                        "Legal move to " + dest, List.of("Glowing marker on the board")));
                            }
                        }
                    }
                }
                if (!session.isComputerOpponent() && humanAt(session, 0) != null && humanAt(session, 1) != null) {
                    boolean opponentOffered = match.drawOfferedBy != null && !match.drawOfferedBy.equals(activeHuman);
                    options.add(new MenuOption("draw-offer", opponentOffered ? "Accept Draw" : "Offer Draw",
                            List.of(opponentOffered ? "Accept opponent's draw offer" : "Offer a draw to your opponent")));
                }
            }
        }

        if (notifyTurn) {
            toast(session, activeHuman, "table-chess",
                    "<#51CF66><bold>✦ Your Turn (" + turnColor + ")</bold></#51CF66>",
                    inCheck
                            ? "<#FF6B6B>⚠ Your King is in Check!</#FF6B6B>"
                            : "<#E9ECEF>Click a " + turnColor + " piece on the board</#E9ECEF>",
                    inCheck ? "warning" : "turn");
        }

        if (activeHuman == null) {
            String engineLabel = botName(session, turnSeat);
            renderScene(session, null, engineLabel + " (" + turnColor + ") is thinking...",
                    List.of(new MenuOption("status", turnColor + " • " + engineLabel + " to move", lines)), "chess");
            if (scheduleBot) {
                requestComputerMove(session, match);
            }
            return;
        }
        renderScene(session, activeHuman, turnColor + " to move", options, "chess");
    }

    private void refreshTimerHud(GameSession session, ChessMatch match) {
        if (isInactive(session)) return;
        int turnSeat;
        synchronized (match) {
            if (isInactive(session)) return;
            turnSeat = seat(match.board.getSideToMove());
        }
        updateHud(session, match, turnSeat, humanAt(session, turnSeat));
    }

    void handleTimeout(GameSession session, ChessMatch match, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (match) {
            if (isInactive(session)) return;
            int currentSeat = seat(match.board.getSideToMove());
            if (currentSeat != timedOutSeat) return;
            if (match.timer.config().timeoutBehavior() == MatchTimerConfig.TimeoutBehavior.AUTO_MOVE) {
                List<Move> legal = match.board.legalMoves();
                if (!legal.isEmpty()) {
                    Move autoMove = legal.get(ThreadLocalRandom.current().nextInt(legal.size()));
                    match.timer.grantAutoMoveGrace(timedOutSeat, Math.max(2_000L, match.timer.config().incrementSeconds() * 1000L));
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, SIDE_BADGES[timedOutSeat], SIDE_HEX[timedOutSeat])
                                    + " <#ADB5BD>auto-played</#ADB5BD> <#FFD43B><bold>" + moveLabel(autoMove.toString()) + "</bold></#FFD43B>");
                    applyMove(session, match, timedOutSeat, autoMove);
                    reprompt = true;
                }
            } else {
                int winSeat = 1 - timedOutSeat;
                UUID winner = humanAt(session, winSeat);
                String winBadge = winSeat == 0 ? "White" : "Black";
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, SIDE_BADGES[timedOutSeat], SIDE_HEX[timedOutSeat])
                                + " <#ADB5BD>flagged —</#ADB5BD> "
                                + coloredActor(session, winSeat, viewer, SIDE_BADGES[winSeat], SIDE_HEX[winSeat])
                                + " <#51CF66>wins on time!</#51CF66>");
                toastPersonalized(session, "table-chess",
                        viewer -> "<#FF6B6B><bold>⏱ Flagged on Time!</bold></#FF6B6B>",
                        viewer -> plainActorWithBadge(session, winSeat, viewer, winBadge) + " wins on time!",
                        "warning");
                session.end(winner, plainActorWithBadge(session, winSeat, null, winBadge));
                return;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHud(GameSession session, ChessMatch match, int turnSeat, UUID activeHuman) {
        String lastMoveText = match.lastMoveLabel.isEmpty() ? "" : " <dark_gray>•</dark_gray> <#ADB5BD>Last: " + match.lastMoveLabel + "</#ADB5BD>";
        String checkTag = match.board.isKingAttacked() ? " <bold><#FF6B6B>⚠ CHECK!</#FF6B6B></bold>" : "";
        String clockTag = match.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + match.timer.formatHudBadge() : "";
        session.updateMatchHud(activeHuman, match.timer.activeProgress(), match.timer.isUrgent(),
                viewer -> (viewer != null && viewer.equals(activeHuman)
                        ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> " + coloredActor(session, turnSeat, viewer, SIDE_BADGES[turnSeat], SIDE_HEX[turnSeat])
                        : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turnSeat, viewer, SIDE_BADGES[turnSeat], SIDE_HEX[turnSeat]))
                        + checkTag + clockTag + lastMoveText,
                viewer -> List.of(
                        (turnSeat == 0 ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>")
                                + coloredActor(session, 0, viewer, SIDE_BADGES[0], SIDE_HEX[0])
                                + match.timer.formatSeatClockMini(0),
                        (turnSeat == 1 ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>")
                                + coloredActor(session, 1, viewer, SIDE_BADGES[1], SIDE_HEX[1])
                                + match.timer.formatSeatClockMini(1)
                ));
    }

    private void requestComputerMove(GameSession session, ChessMatch match) {
        runBot(() -> {
            String best = null;
            String position;
            boolean isFirstEngineMove;
            synchronized (match) {
                position = match.board.getFen();
                isFirstEngineMove = !match.engineInitialized;
            }
            Exception failure = null;
            try {
                UciEngine engine = engines.getOrCreateEngine(session.sessionId().toString(), engineConfig());
                String diff = session.difficulty() == null ? "medium" : session.difficulty().toLowerCase(Locale.ROOT);
                int defaultTime = switch (diff) {
                    case "easy" -> 500;
                    case "hard" -> 3000;
                    case "expert" -> 5000;
                    default -> 1500;
                };
                int moveTime = Math.min(60_000, Math.max(100, moduleConfig.getInt(
                        "engine.difficulty." + diff + ".move-time-ms", defaultTime)));
                Map<String, String> strengthOpts = isFirstEngineMove ? difficultyOptions(diff) : Map.of();
                best = engine.compute(position, "go movetime " + moveTime, strengthOpts, isFirstEngineMove)
                        .toCompletableFuture()
                        .get(timeoutMs + 1000L, TimeUnit.MILLISECONDS);
            } catch (Exception exception) {
                failure = exception;
            }
            String engineMove = best;
            Exception engineFailure = failure;
            runOnMain(() -> {
                synchronized (match) {
                    if (isInactive(session)) return;
                    match.botPending = false;
                    if (engineFailure != null) {
                        logger.severe("Stockfish failed during Chess; ending the match instead of fabricating a move: "
                                + engineFailure.getMessage());
                        session.broadcastMessage("<#FF6B6B>Stockfish is unavailable or stopped responding ("
                                + escapeMini(engineFailure.getMessage())
                                + "). Configure Stockfish in games/chess.yml for vs-Computer Chess.</#FF6B6B>");
                        session.end(null);
                        return;
                    }
                    match.engineInitialized = true;
                    if (!match.board.getFen().equals(position)) {
                        logger.warning("Discarding a stale Stockfish result for Chess session " + session.sessionId());
                        return;
                    }
                    Move move = findLegal(match.board, engineMove);
                    if (move == null) {
                        logger.severe("Stockfish returned no legal move ('" + engineMove + "'); ending the Chess match.");
                        session.broadcastMessage("<#FF6B6B>Stockfish returned an invalid move. This Chess match has been ended safely.</#FF6B6B>");
                        session.end(null);
                        return;
                    }
                    int botSeat = seat(match.board.getSideToMove());
                    applyMove(session, match, botSeat, move);
                }
                if (!isInactive(session)) prompt(session);
            });
        });
    }

    private static Map<String, String> difficultyOptions(String difficulty) {
        return switch (difficulty) {
            case "easy" -> Map.of("UCI_LimitStrength", "true", "UCI_Elo", "1320", "Skill Level", "3");
            case "medium" -> Map.of("UCI_LimitStrength", "true", "UCI_Elo", "1650", "Skill Level", "9");
            case "hard" -> Map.of("UCI_LimitStrength", "true", "UCI_Elo", "2100", "Skill Level", "15");
            default -> Map.of("UCI_LimitStrength", "false", "Skill Level", "20");
        };
    }

    private EngineConfig engineConfig() {
        Path path = Path.of(enginePath);
        if (!path.isAbsolute()) path = moduleData.resolve(path);
        return new EngineConfig(path.normalize().toString(), engineUrl, engineSha256,
                Map.of("Threads", Integer.toString(threads), "Hash", Integer.toString(hashMb)),
                maxThreads, maxMemoryMb, timeoutMs);
    }

    private void applyMove(GameSession session, ChessMatch match, int moverSeat, Move move) {
        String label = moveLabel(move.toString());
        Piece moving = match.board.getPiece(move.getFrom());
        Piece captured = match.board.getPiece(move.getTo());
        boolean enPassant = captured == Piece.NONE
                && moving != Piece.NONE
                && moving.getPieceType() == com.github.bhlangonijr.chesslib.PieceType.PAWN
                && move.getTo() == match.board.getEnPassant();
        match.board.doMove(move);
        match.timer.onMoveCompleted(moverSeat, System.nanoTime());
        match.movesPlayed++;
        match.lastMoveLabel = label;
        match.selected = null;
        match.pendingPromotion = null;
        match.drawOfferedBy = null;

        String captureInfo = captured != Piece.NONE
                ? " <dark_gray>(</dark_gray><#FF6B6B>captured " + captured.getPieceType().name().toLowerCase(Locale.ROOT) + "</#FF6B6B><dark_gray>)</dark_gray>"
                : enPassant
                ? " <dark_gray>(</dark_gray><#FF6B6B>captured pawn en passant</#FF6B6B><dark_gray>)</dark_gray>"
                : "";
        broadcastPersonalized(session, viewer ->
                coloredActor(session, moverSeat, viewer, SIDE_BADGES[moverSeat], SIDE_HEX[moverSeat])
                        + " <#ADB5BD>played</#ADB5BD> <#FFD43B><bold>" + label + "</bold></#FFD43B>" + captureInfo);

        finishIfOver(session, match);
        if (!isInactive(session)) {
            int nextSeat = seat(match.board.getSideToMove());
            match.timer.startTurn(nextSeat, humanAt(session, nextSeat) != null, System.nanoTime());
        }
        if (!isInactive(session) && match.board.isKingAttacked()) {
            int checkedSeat = seat(match.board.getSideToMove());
            broadcastPersonalized(session, viewer ->
                    "<bold><#FF6B6B>⚠ Check!</#FF6B6B></bold> "
                            + coloredActor(session, checkedSeat, viewer, SIDE_BADGES[checkedSeat], SIDE_HEX[checkedSeat])
                            + " <#FFD43B>must defend their King!</#FFD43B>");
            toastPersonalized(session, "table-chess",
                    viewer -> "<#FF6B6B><bold>⚠ Check!</bold></#FF6B6B>",
                    viewer -> plainActorWithBadge(session, checkedSeat, viewer, checkedSeat == 0 ? "White" : "Black") + " is in check!",
                    "warning");
        }
    }

    private void finishIfOver(GameSession session, ChessMatch match) {
        if (match.board.isMated()) {
            Side winnerSide = match.board.getSideToMove() == Side.WHITE ? Side.BLACK : Side.WHITE;
            int winSeat = seat(winnerSide);
            UUID winner = humanAt(session, winSeat);
            String winBadge = winSeat == 0 ? "White" : "Black";
            broadcastPersonalized(session, viewer ->
                    "<gradient:#FFD43B:#FF922B><bold>♛ Checkmate!</bold></gradient> "
                            + coloredActor(session, winSeat, viewer, SIDE_BADGES[winSeat], SIDE_HEX[winSeat])
                            + " <#51CF66>wins!</#51CF66>");
            session.end(winner, plainActorWithBadge(session, winSeat, null, winBadge));
        } else if (match.board.isDraw() || match.board.isStaleMate()) {
            session.broadcastMessage("<#FFD43B><bold>½ Stalemate / Draw!</bold></#FFD43B> <#ADB5BD>Neither side wins.</#ADB5BD>");
            session.end(null);
        }
    }

    private static Move findLegal(Board board, String uci) {
        if (uci == null || uci.isBlank()) return null;
        for (Move move : board.legalMoves()) if (move.toString().equalsIgnoreCase(uci)) return move;
        return null;
    }

    private static List<Move> legalFrom(Board board, Square square) {
        return board.legalMoves().stream().filter(move -> move.getFrom() == square).toList();
    }

    private static Square parseSquare(String value) {
        if (value == null || !value.matches("(?i)[a-h][1-8]")) return null;
        try { return Square.valueOf(value.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private static String toLower(Square square) { return square.toString().toLowerCase(Locale.ROOT); }
    private static int seat(Side side) { return side == Side.WHITE ? 0 : 1; }

    private static List<String> boardLines(Board board, MatchTimer timer) {
        List<String> lines = new ArrayList<>();
        for (int rank = 8; rank >= 1; rank--) {
            StringBuilder line = new StringBuilder().append(rank).append(" | ");
            for (char file = 'a'; file <= 'h'; file++) {
                Piece piece = board.getPiece(Square.valueOf(("" + file + rank).toUpperCase(Locale.ROOT)));
                line.append(piece == Piece.NONE ? '.' : piece.getFenSymbol()).append(' ');
            }
            lines.add(line.append('|').toString());
        }
        lines.add("Files: a b c d e f g h • Click a piece, then a glowing destination.");
        if (timer != null && timer.isEnabled()) {
            lines.add(timer.formatPlainClocks(new String[]{"White", "Black"}));
        }
        return lines;
    }

    private static String moveLabel(String uci) {
        if (uci == null || uci.length() < 4) return "Legal move";
        return uci.substring(0, 2).toUpperCase(Locale.ROOT) + " → " + uci.substring(2, 4).toUpperCase(Locale.ROOT)
                + (uci.length() == 5 ? " = " + uci.substring(4).toUpperCase(Locale.ROOT) : "");
    }

    static final class ChessMatch {
        final Board board = new Board();
        final MatchTimer timer;
        Square selected;
        Square pendingPromotion;
        boolean botPending;
        boolean engineInitialized;
        UUID drawOfferedBy;
        int movesPlayed;
        int lastNotifiedTurnSeat = -1;
        String lastMoveLabel = "";

        ChessMatch(MatchTimer timer) {
            this.timer = timer;
        }
    }
}
