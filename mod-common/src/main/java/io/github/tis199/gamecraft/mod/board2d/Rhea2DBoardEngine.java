package io.github.tis199.gamecraft.mod.board2d;

import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.ModDialogSpec;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java Rhea-engine 2D interactive board renderer for all 10 official GameCraft games plus generic 3rd-party games.
 *
 * <p>Uses Rhea's pixel-exact 9px sliced bitmap-font technique ({@code gamecraft:board2d} + {@code U+F000..U+F017})
 * so vanilla Java players on Paper, Fabric, and NeoForge servers play directly inside native Minecraft Dialogs
 * by clicking squares, pieces, cards, chips, dice, and keypad tiles — with zero client mod required.
 */
public final class Rhea2DBoardEngine {
    private static final Pattern BOARD_ROW = Pattern.compile("\\|([^|]+)\\|");
    private static final Pattern SQUARE = Pattern.compile("(?i)([a-h][1-8])");
    private static final Pattern HEX = Pattern.compile("(-?\\d+),(-?\\d+)");
    private static final Pattern LUDO_DICE = Pattern.compile("(?:Dice|Last):\\s*([1-6])");
    private static final Pattern MONOPOLY_DICE = Pattern.compile("Dice:\\s*([1-6])\\+([1-6])");
    private static final Pattern SOLITAIRE_COL = Pattern.compile("Col\\s+(\\d+):\\s*hidden=(\\d+)\\s*\\|\\s*(.*)");
    private static final Pattern SOLITAIRE_SYMBOL = Pattern.compile("(?i)(10|[2-9]|[ajqk])\\s*([♥♦♣♠])");
    private static final Pattern SOLITAIRE_WORDS = Pattern.compile("(?i)(ace|[2-9]|10|jack|queen|king)\\s+(?:of\\s+)?(hearts|diamonds|clubs|spades)");
    private static final Pattern BRACKET_CARDS = Pattern.compile("\\[([^\\]]+)\\]");
    private static final int[][] LUDO_TRACK = buildLudoTrack();

    private Rhea2DBoardEngine() { }

    public static Board2DPage render(UUID sessionId, String gameId, String title,
                                     List<MenuOption> options, String actionType,
                                     boolean yourTurn, boolean clientModInstalled,
                                     String extraHeaderMini) {
        return render(sessionId, gameId, title, options, actionType, yourTurn, clientModInstalled, extraHeaderMini, false);
    }

    public static Board2DPage render(UUID sessionId, String gameId, String title,
                                     List<MenuOption> options, String actionType,
                                     boolean yourTurn, boolean clientModInstalled,
                                     String extraHeaderMini, boolean flipBoard) {
        MenuOption status = options.stream()
                .filter(o -> o.id().equals("status") || o.id().equals("board"))
                .findFirst().orElse(null);
        String game = gameId == null ? "" : gameId.toLowerCase(Locale.ROOT);
        return switch (game) {
            case "chess" -> buildChess(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini, flipBoard);
            case "checkers" -> buildCheckers(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "ludo" -> buildLudo(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "chinese-checkers" -> buildChinese(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "monopoly" -> buildMonopoly(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "uno" -> buildUno(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "solitaire" -> buildSolitaire(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "sudoku" -> buildSudoku(sessionId, title, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "blackjack" -> buildBlackjack(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            case "roulette" -> buildRoulette(sessionId, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
            default -> buildGenericFallback(sessionId, game, title, status, options, actionType, yourTurn, clientModInstalled, extraHeaderMini);
        };
    }

    /**
     * Re-orients plain-text Chess board lines ({@code 8 | r n ... |} .. {@code 1 | R N ... |} and
     * {@code Files: a b c d e f g h}) 180° for the Black player's perspective when {@code flip} is true.
     */
    public static List<String> orientChessBoardLines(List<String> lines, boolean flip) {
        if (!flip || lines == null || lines.isEmpty()) return lines == null ? List.of() : lines;
        List<String> boardRows = new ArrayList<>(8);
        List<Integer> boardIndices = new ArrayList<>(8);
        List<String> out = new ArrayList<>(lines);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher m = BOARD_ROW.matcher(line);
            if (m.find()) {
                String cells = m.group(1).replaceAll("\\s+", "");
                if (cells.length() == 8) {
                    String prefix = line.substring(0, m.start());
                    StringBuilder reversed = new StringBuilder(prefix).append("| ");
                    for (int c = 7; c >= 0; c--) {
                        reversed.append(cells.charAt(c)).append(' ');
                    }
                    reversed.append('|');
                    boardRows.add(reversed.toString());
                    boardIndices.add(i);
                    continue;
                }
            }
            if (line.contains("Files: a b c d e f g h")) {
                out.set(i, line.replace("Files: a b c d e f g h", "Files: h g f e d c b a"));
            }
        }
        if (boardRows.size() == 8) {
            for (int i = 0; i < 8; i++) {
                out.set(boardIndices.get(i), boardRows.get(7 - i));
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // 1. CHESS (8x8 Lichess Walnut Board + Chess-Vs-Gemini Staunton Sprites)
    // -------------------------------------------------------------------------
    private static Board2DPage buildChess(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                          String actionType, boolean yourTurn, boolean modded, String extraHeader,
                                          boolean flipBoard) {
        char[][] grid = parse8x8(status);
        Set<String> selected = new HashSet<>();
        Set<String> destinations = new HashSet<>();
        Set<String> selectable = new HashSet<>();
        Map<String, MenuOption> optMap = indexOptions(options);
        for (MenuOption o : options) {
            String id = o.id();
            if (id.startsWith("selected:") || id.startsWith("promoting:")) selected.add(id.substring(id.indexOf(':') + 1).toLowerCase(Locale.ROOT));
            else if (id.startsWith("destination:")) destinations.add(id.substring(12).toLowerCase(Locale.ROOT));
            else if (id.startsWith("square:")) selectable.add(id.substring(7).toLowerCase(Locale.ROOT));
        }

        List<List<Board2DPage.Span>> rows = new ArrayList<>(16);
        for (int vr = 0; vr < 8; vr++) {
            int br = flipBoard ? 7 - vr : vr;
            int rankNum = 8 - br;
            for (int strip = 0; strip < 2; strip++) {
                List<Board2DPage.Span> row = new ArrayList<>(10);
                if (vr == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                for (int vc = 0; vc < 8; vc++) {
                    int bc = flipBoard ? 7 - vc : vc;
                    String sq = "" + (char) ('a' + bc) + rankNum;
                    boolean light = (br + bc) % 2 == 0;
                    char piece = grid[br][bc];
                    int pieceIdx = chessPieceIndex(piece);
                    int bgIdx;
                    if (selected.contains(sq)) bgIdx = light ? 2 : 3;
                    else if (destinations.contains(sq)) bgIdx = pieceIdx >= 0 ? (light ? 6 : 7) : (light ? 4 : 5);
                    else bgIdx = light ? 0 : 1;

                    char bgChar = Board2DGlyphs.strip2(Board2DGlyphs.CHESS_BG_BASE, bgIdx, strip);
                    String glyphs = pieceIdx >= 0
                            ? Board2DGlyphs.layered(18, bgChar, Board2DGlyphs.strip2(Board2DGlyphs.CHESS_PIECE_BASE, pieceIdx, strip))
                            : Board2DGlyphs.tile(bgChar);

                    String choice = null;
                    String hint = "";
                    if (yourTurn) {
                        if (destinations.contains(sq)) {
                            choice = "destination:" + sq;
                            hint = pieceIdx >= 0 ? "<#FF6B6B>Click to capture on " + sq + "</#FF6B6B>" : "<#51CF66>Click to move to " + sq + "</#51CF66>";
                        } else if (selectable.contains(sq)) {
                            choice = "square:" + sq;
                            hint = "<#FFD43B>Click to select</#FFD43B>";
                        }
                    }
                    String pieceLabel = chessPieceName(piece);
                    String hover = "<#FFD43B><bold>" + sq.toUpperCase(Locale.ROOT) + "</bold></#FFD43B>"
                            + (pieceLabel.isEmpty() ? " <gray>Empty</gray>" : " <white>" + pieceLabel + "</white>")
                            + (hint.isEmpty() ? "" : "\n" + hint);
                    row.add(Board2DPage.Span.sprite(glyphs, choice == null ? null : choiceCmd(sid, actionType, choice), hover));
                }
                if (vr == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                rows.add(row);
            }
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn && optMap.containsKey("promote:q")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B><bold>" + (flipBoard ? "♛" : "♕") + " Queen</bold></#FFD43B>", "Promote pawn to Queen", 92, choiceCmd(sid, actionType, "promote:q"), false));
            buttons.add(new ModDialogSpec.ButtonSpec("<#74C0FC>" + (flipBoard ? "♜" : "♖") + " Rook</#74C0FC>", "Promote pawn to Rook", 92, choiceCmd(sid, actionType, "promote:r"), false));
            buttons.add(new ModDialogSpec.ButtonSpec("<#63E6BE>" + (flipBoard ? "♝" : "♗") + " Bishop</#63E6BE>", "Promote pawn to Bishop", 92, choiceCmd(sid, actionType, "promote:b"), false));
            buttons.add(new ModDialogSpec.ButtonSpec("<#E599F7>" + (flipBoard ? "♞" : "♘") + " Knight</#E599F7>", "Promote pawn to Knight", 92, choiceCmd(sid, actionType, "promote:n"), false));
            if (optMap.containsKey("cancel-promotion")) {
                buttons.add(new ModDialogSpec.ButtonSpec("<#FF8787>Cancel</#FF8787>", "Cancel promotion", 92, choiceCmd(sid, actionType, "cancel-promotion"), false));
            }
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, true);

        String header = buildHeader(title, status, yourTurn, extraHeader);
        String footer = yourTurn
                ? "<#63E6BE>Click a piece, then click a highlighted target square.</#63E6BE>"
                : "<#ADB5BD>Waiting for opponent • Hotbar Slot 3 reopens anytime.</#ADB5BD>";
        return new Board2DPage("<gradient:#FFD43B:#FF922B><bold>♟ Chess • 2D Board</bold></gradient>",
                header, 168, rows, footer, buttons);
    }

    // -------------------------------------------------------------------------
    // 2. CHECKERS (8x8 Mahogany/Cream Board + Red/Black Men & Kings)
    // -------------------------------------------------------------------------
    private static Board2DPage buildCheckers(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                             String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        char[][] grid = parse8x8(status);
        Set<String> selected = new HashSet<>();
        Set<String> destinations = new HashSet<>();
        Set<String> selectable = new HashSet<>();
        Map<String, String> moveFallback = new HashMap<>();
        for (MenuOption o : options) {
            String id = o.id();
            if (id.startsWith("selected:")) selected.add(id.substring(9).toLowerCase(Locale.ROOT));
            else if (id.startsWith("destination:")) destinations.add(id.substring(12).toLowerCase(Locale.ROOT));
            else if (id.startsWith("square:")) selectable.add(id.substring(7).toLowerCase(Locale.ROOT));
            else if (id.startsWith("move:")) {
                Matcher m = SQUARE.matcher(o.title());
                String last = null;
                while (m.find()) last = m.group(1).toLowerCase(Locale.ROOT);
                if (last != null) moveFallback.putIfAbsent(last, id);
            }
        }

        List<List<Board2DPage.Span>> rows = new ArrayList<>(16);
        for (int r = 0; r < 8; r++) {
            int rankNum = 8 - r;
            for (int strip = 0; strip < 2; strip++) {
                List<Board2DPage.Span> row = new ArrayList<>(10);
                if (r == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                for (int c = 0; c < 8; c++) {
                    String sq = "" + (char) ('a' + c) + rankNum;
                    boolean light = (r + c) % 2 == 1;
                    int bgIdx = selected.contains(sq) ? 2 : destinations.contains(sq) ? 3 : (light ? 0 : 1);
                    int pieceIdx = switch (grid[r][c]) {
                        case 'r' -> 4; case 'R' -> 5; case 'b' -> 6; case 'B' -> 7; default -> -1;
                    };
                    char bgChar = Board2DGlyphs.strip2(Board2DGlyphs.CHECKERS_BASE, bgIdx, strip);
                    String glyphs = pieceIdx >= 0
                            ? Board2DGlyphs.layered(18, bgChar, Board2DGlyphs.strip2(Board2DGlyphs.CHECKERS_BASE, pieceIdx, strip))
                            : Board2DGlyphs.tile(bgChar);
                    String choice = null;
                    if (yourTurn) {
                        if (destinations.contains(sq)) choice = "destination:" + sq;
                        else if (selectable.contains(sq)) choice = "square:" + sq;
                        else if (selectable.isEmpty() && destinations.isEmpty() && moveFallback.containsKey(sq)) choice = moveFallback.get(sq);
                    }
                    String pName = switch (grid[r][c]) {
                        case 'r' -> "Red Piece"; case 'R' -> "Red King"; case 'b' -> "Black Piece"; case 'B' -> "Black King"; default -> "Empty";
                    };
                    String hover = "<#FFD43B><bold>" + sq.toUpperCase(Locale.ROOT) + "</bold></#FFD43B> <white>" + pName + "</white>"
                            + (choice != null ? "\n<#51CF66>Click to play</#51CF66>" : "");
                    row.add(Board2DPage.Span.sprite(glyphs, choice == null ? null : choiceCmd(sid, actionType, choice), hover));
                }
                if (r == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                rows.add(row);
            }
        }
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        addStandardButtons(buttons, sid, actionType, indexOptions(options), modded, true);
        return new Board2DPage("<gradient:#FF6B6B:#FFD43B><bold>⛀ Checkers • 2D Board</bold></gradient>",
                buildHeader(title, status, yourTurn, extraHeader), 168, rows,
                yourTurn ? "<#63E6BE>Forced captures apply — click a highlighted piece or target square.</#63E6BE>"
                        : "<#ADB5BD>Waiting for opponent's move...</#ADB5BD>", buttons);
    }

    // -------------------------------------------------------------------------
    // 3. LUDO (15x15 Classic Cross Board, 9px tiles -> 135x135)
    // -------------------------------------------------------------------------
    private static Board2DPage buildLudo(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                         String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        int dice = 5;
        int activeSeat = -1;
        int totalSeats = 2;
        Map<String, List<int[]>> tokensAt = new HashMap<>(); // "c:r" -> list of [seat, tokenIdx]
        Set<Integer> legalTokens = new HashSet<>();
        for (MenuOption o : options) {
            if (o.id().startsWith("token:")) {
                try { legalTokens.add(Integer.parseInt(o.id().substring(6))); } catch (NumberFormatException ignored) { }
            }
        }
        if (status != null) {
            totalSeats = Math.max(2, (int) status.description().stream()
                    .filter(l -> l.matches("(?:>\\s*)?(Red|Yellow|Blue|Green)(?:\\s+•[^:]*)?:.*")).count());
            for (String line : status.description()) {
                Matcher dm = LUDO_DICE.matcher(line);
                if (dm.find()) dice = Integer.parseInt(dm.group(1));
                Matcher sm = Pattern.compile("(>\\s*)?(Red|Yellow|Blue|Green)(?:\\s+•[^:]*)?:\\s*(.*)", Pattern.CASE_INSENSITIVE).matcher(line);
                if (!sm.matches()) continue;
                int seat = switch (sm.group(2).toLowerCase(Locale.ROOT)) {
                    case "red" -> 0; case "yellow" -> 1; case "blue" -> 2; default -> 3;
                };
                if (sm.group(1) != null) activeSeat = seat;
                String[] parts = sm.group(3).split(",\\s*");
                for (int t = 0; t < parts.length; t++) {
                    int[] cr = ludoCell(seat, t, parts[t].trim(), totalSeats);
                    if (cr != null) tokensAt.computeIfAbsent(cr[0] + ":" + cr[1], k -> new ArrayList<>()).add(new int[]{seat, t});
                }
            }
        }

        boolean canRoll = yourTurn && optMap.containsKey("roll");
        List<List<Board2DPage.Span>> rows = new ArrayList<>(15);
        for (int r = 0; r < 15; r++) {
            List<Board2DPage.Span> row = new ArrayList<>(17);
            if (r == 0) row.add(Board2DPage.Span.spacer(8));
            for (int c = 0; c < 15; c++) {
                int bg = ludoBaseTile(c, r);
                char baseCh = Board2DGlyphs.single(Board2DGlyphs.LUDO_BASE, bg);
                String choice = null;
                String hover = null;
                String glyphs;

                if (c == 7 && r == 7) {
                    char dieCh = Board2DGlyphs.single(Board2DGlyphs.LUDO_BASE, 20 + Math.clamp(dice, 1, 6));
                    glyphs = canRoll
                            ? Board2DGlyphs.layered(9, baseCh, dieCh, Board2DGlyphs.single(Board2DGlyphs.LUDO_BASE, 20))
                            : Board2DGlyphs.layered(9, baseCh, dieCh);
                    if (canRoll) {
                        choice = "roll";
                        hover = "<#51CF66><bold>🎲 Click to Roll Dice!</bold></#51CF66>";
                    } else {
                        hover = "<#FFD43B>Dice: " + dice + "</#FFD43B>";
                    }
                } else {
                    List<int[]> stack = tokensAt.get(c + ":" + r);
                    if (stack != null && !stack.isEmpty()) {
                        int[] chosen = stack.get(0);
                        boolean legal = false;
                        for (int[] st : stack) {
                            if (yourTurn && st[0] == activeSeat && legalTokens.contains(st[1])) {
                                chosen = st;
                                legal = true;
                                break;
                            }
                        }
                        char tokCh = Board2DGlyphs.single(Board2DGlyphs.LUDO_BASE, 15 + chosen[0]);
                        glyphs = legal
                                ? Board2DGlyphs.layered(9, baseCh, tokCh, Board2DGlyphs.single(Board2DGlyphs.LUDO_BASE, 19))
                                : Board2DGlyphs.layered(9, baseCh, tokCh);
                        if (legal) {
                            choice = "token:" + chosen[1];
                            hover = "<#FFD43B><bold>Click to move Token #" + (chosen[1] + 1) + "</bold></#FFD43B>";
                        } else {
                            hover = "<white>Token #" + (chosen[1] + 1) + (stack.size() > 1 ? " (+" + (stack.size() - 1) + ")" : "") + "</white>";
                        }
                    } else {
                        glyphs = Board2DGlyphs.tile(baseCh);
                    }
                }
                row.add(Board2DPage.Span.sprite(glyphs, choice == null ? null : choiceCmd(sid, actionType, choice), hover));
            }
            if (r == 0) row.add(Board2DPage.Span.spacer(8));
            rows.add(row);
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (canRoll) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#51CF66><bold>🎲 Roll Dice</bold></#51CF66>", "Roll the Ludo die", 120, choiceCmd(sid, actionType, "roll"), false));
        }
        for (MenuOption o : options) {
            if (yourTurn && o.id().startsWith("token:")) {
                buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B>" + MiniMessageParser.escape(o.title()) + "</#FFD43B>",
                        o.description().isEmpty() ? "Move this token" : o.description().get(0), 110, choiceCmd(sid, actionType, o.id()), false));
            }
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);
        String ludoHeader = buildHeader(title, status, yourTurn, extraHeader);
        if (status != null) {
            for (String line : status.description()) {
                if (line.startsWith("Move:")) {
                    ludoHeader += "\n<#FFD43B>🎲 " + MiniMessageParser.escape(line) + "</#FFD43B>";
                    break;
                }
            }
        }
        return new Board2DPage("<gradient:#FF6B6B:#51CF66><bold>🎲 Ludo • 2D Board</bold></gradient>",
                ludoHeader, 160, rows,
                canRoll ? "<#51CF66>Click the center die or Roll Dice button!</#51CF66>"
                        : yourTurn ? "<#FFD43B>Click a gold-ringed token to move it.</#FFD43B>"
                        : "<#ADB5BD>Waiting for opponent's turn...</#ADB5BD>", buttons);
    }

    // -------------------------------------------------------------------------
    // 4. CHINESE CHECKERS (17-row Hexagram Star Board, 9px tiles)
    // -------------------------------------------------------------------------
    private static Board2DPage buildChinese(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                            String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, Integer> marbles = new HashMap<>();
        if (status != null) {
            for (String line : status.description()) {
                Matcher seat = Pattern.compile("Seat (\\d+) pieces: (.*)").matcher(line);
                if (!seat.matches()) continue;
                int p = Integer.parseInt(seat.group(1)) - 1;
                Matcher pos = HEX.matcher(seat.group(2));
                while (pos.find()) marbles.put(pos.group(1) + "," + pos.group(2), Math.floorMod(p, 6));
            }
        }
        Set<String> validHoles = chineseStarCoords();
        Set<String> selected = new HashSet<>();
        Set<String> hops = new HashSet<>();
        Set<String> pieces = new HashSet<>();
        for (MenuOption o : options) {
            String id = o.id();
            if (id.startsWith("selected:")) selected.add(id.substring(9));
            else if (id.startsWith("to:")) hops.add(id.substring(3));
            else if (id.startsWith("piece:")) pieces.add(id.substring(6));
        }

        // Map axial (q,r) with r in -8..+8 to 17 rows, 25 half-step columns (9px each = 225px, or compact 17 cols)
        List<List<Board2DPage.Span>> rows = new ArrayList<>(17);
        for (int r = -8; r <= 8; r++) {
            List<Board2DPage.Span> row = new ArrayList<>();
            if (r == -8) row.add(Board2DPage.Span.spacer(8));
            // Half-step horizontal offset for hexagonal stagger: odd r shifted by +4.5px
            double xIndent = ((r & 1) != 0) ? 4.5 : 0.0;
            if (xIndent > 0) row.add(Board2DPage.Span.spacer(xIndent));
            int qStart = -6 - Math.floorDiv(r, 2);
            int qEnd = qStart + 12;
            for (int q = qStart; q <= qEnd; q++) {
                String coord = q + "," + r;
                if (!validHoles.contains(coord)) {
                    row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.single(Board2DGlyphs.CHINESE_BASE, 0)), null, null));
                    continue;
                }
                char holeCh = Board2DGlyphs.single(Board2DGlyphs.CHINESE_BASE, 1);
                Integer color = marbles.get(coord);
                char mCh = color == null ? 0 : Board2DGlyphs.single(Board2DGlyphs.CHINESE_BASE, 2 + color);
                char ovCh = selected.contains(coord) ? Board2DGlyphs.single(Board2DGlyphs.CHINESE_BASE, 8)
                        : hops.contains(coord) ? Board2DGlyphs.single(Board2DGlyphs.CHINESE_BASE, 9) : 0;
                String glyphs = (mCh == 0 && ovCh == 0)
                        ? Board2DGlyphs.tile(holeCh)
                        : Board2DGlyphs.layered(9, holeCh, mCh, ovCh);
                String choice = null;
                if (yourTurn) {
                    if (hops.contains(coord)) choice = "to:" + coord;
                    else if (pieces.contains(coord)) choice = "piece:" + coord;
                }
                String hover = "<#FFD43B>(" + coord + ")</#FFD43B>"
                        + (choice != null ? "\n<#51CF66>Click to " + (choice.startsWith("to:") ? "hop here" : "select marble") + "</#51CF66>" : "");
                row.add(Board2DPage.Span.sprite(glyphs, choice == null ? null : choiceCmd(sid, actionType, choice), hover));
            }
            if (xIndent == 0) row.add(Board2DPage.Span.spacer(4.5));
            if (r == -8) row.add(Board2DPage.Span.spacer(8));
            rows.add(row);
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        Map<String, MenuOption> optMap = indexOptions(options);
        if (yourTurn && optMap.containsKey("pass")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B><bold>⏭ Pass Turn</bold></#FFD43B>", "No legal moves available — pass turn", 120, choiceCmd(sid, actionType, "pass"), false));
        }
        if (yourTurn && optMap.containsKey("back")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#FF8787>↩ Deselect Marble</#FF8787>", "Pick another marble", 130, choiceCmd(sid, actionType, "back"), false));
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);
        return new Board2DPage("<gradient:#63E6BE:#4DABF7><bold>★ Chinese Checkers • 2D</bold></gradient>",
                buildHeader(title, status, yourTurn, extraHeader), 156, rows,
                yourTurn ? "<#63E6BE>Click one of your marbles, then click any green hop destination.</#63E6BE>"
                        : "<#ADB5BD>Waiting for opponent...</#ADB5BD>", buttons);
    }

    // -------------------------------------------------------------------------
    // 5. MONOPOLY (11x11 Perimeter Board, 18px tiles -> 198x198)
    // -------------------------------------------------------------------------
    private static Board2DPage buildMonopoly(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                             String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        int die1 = 3, die2 = 4;
        Set<Integer> owned = new HashSet<>();
        Map<Integer, List<Integer>> seatPositions = new HashMap<>();
        if (status != null) {
            Matcher posM = Pattern.compile("Seat\\s+(\\d+).*?\\[#?(\\d+)\\]").matcher("");
            for (String line : status.description()) {
                Matcher dm = MONOPOLY_DICE.matcher(line);
                if (dm.find()) { die1 = Integer.parseInt(dm.group(1)); die2 = Integer.parseInt(dm.group(2)); continue; }
                if (line.startsWith("Owned:")) {
                    for (String tok : line.substring(6).trim().split("\\s+")) {
                        String[] kv = tok.split("=");
                        if (kv.length == 2) try { owned.add(Integer.parseInt(kv[0])); } catch (NumberFormatException ignored) { }
                    }
                    continue;
                }
                if (line.contains("[BANKRUPT]") || line.toLowerCase(Locale.ROOT).contains("• bankrupt")) continue;
                posM.reset(line);
                if (posM.find()) {
                    int seat = Integer.parseInt(posM.group(1)) - 1;
                    int sq = Math.floorMod(Integer.parseInt(posM.group(2)), 40);
                    seatPositions.computeIfAbsent(sq, k -> new ArrayList<>()).add(Math.floorMod(seat, 6));
                }
            }
        }

        List<List<Board2DPage.Span>> rows = new ArrayList<>(22);
        for (int r = 0; r < 11; r++) {
            for (int strip = 0; strip < 2; strip++) {
                List<Board2DPage.Span> row = new ArrayList<>(13);
                if (r == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                for (int c = 0; c < 11; c++) {
                    int sq = monopolySquareAt(c, r);
                    String choice = null;
                    String hover = null;
                    String glyphs;
                    if (sq >= 0) {
                        int bgSprite = monopolyTileSprite(sq);
                        char bg = Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, bgSprite, strip);
                        List<Character> ov = new ArrayList<>();
                        if (owned.contains(sq)) ov.add(Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 17, strip));
                        List<Integer> seats = seatPositions.get(sq);
                        if (seats != null) {
                            for (int s : seats) ov.add(Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 18 + s, strip));
                        }
                        if (ov.isEmpty()) glyphs = Board2DGlyphs.tile(bg);
                        else {
                            char[] arr = new char[ov.size()];
                            for (int i = 0; i < arr.length; i++) arr[i] = ov.get(i);
                            glyphs = Board2DGlyphs.layered(18, bg, arr);
                        }
                        hover = "<#FFD43B>Space #" + sq + "</#FFD43B>" + (owned.contains(sq) ? " <#51CF66>(Owned)</#51CF66>" : "");
                    } else {
                        char felt = Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 16, strip);
                        if (r == 4 && c == 4) {
                            glyphs = Board2DGlyphs.layered(18, felt, Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 23 + Math.clamp(die1, 1, 6), strip));
                            if (yourTurn && optMap.containsKey("roll")) { choice = "roll"; hover = "<#51CF66>Click to Roll Dice!</#51CF66>"; }
                        } else if (r == 4 && c == 6) {
                            glyphs = Board2DGlyphs.layered(18, felt, Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 23 + Math.clamp(die2, 1, 6), strip));
                            if (yourTurn && optMap.containsKey("roll")) { choice = "roll"; hover = "<#51CF66>Click to Roll Dice!</#51CF66>"; }
                        } else if (r == 6 && c == 4 && yourTurn && optMap.containsKey("buy")) {
                            glyphs = Board2DGlyphs.tile(Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 30, strip));
                            choice = "buy";
                            hover = "<#51CF66><bold>Click to Buy Property</bold></#51CF66>";
                        } else if (r == 6 && c == 6 && yourTurn && (optMap.containsKey("skip") || optMap.containsKey("end"))) {
                            glyphs = Board2DGlyphs.tile(Board2DGlyphs.strip2(Board2DGlyphs.MONOPOLY_BASE, 31, strip));
                            choice = optMap.containsKey("skip") ? "skip" : "end";
                            hover = "<#FFD43B><bold>Click to " + (choice.equals("skip") ? "Skip Purchase" : "End Turn") + "</bold></#FFD43B>";
                        } else {
                            glyphs = Board2DGlyphs.tile(felt);
                        }
                    }
                    row.add(Board2DPage.Span.sprite(glyphs, choice == null ? null : choiceCmd(sid, actionType, choice), hover));
                }
                if (r == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                rows.add(row);
            }
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn) {
            if (optMap.containsKey("bail")) buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B><bold>🔓 Pay $50 Bail</bold></#FFD43B>", "Pay $50 to leave Jail", 120, choiceCmd(sid, actionType, "bail"), false));
            if (optMap.containsKey("roll")) buttons.add(new ModDialogSpec.ButtonSpec("<#51CF66><bold>🎲 Roll Dice</bold></#51CF66>", "Roll 2d6", 110, choiceCmd(sid, actionType, "roll"), false));
            if (optMap.containsKey("buy")) buttons.add(new ModDialogSpec.ButtonSpec("<#51CF66><bold>🏠 Buy Property</bold></#51CF66>", optMap.get("buy").title(), 120, choiceCmd(sid, actionType, "buy"), false));
            if (optMap.containsKey("skip")) buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B>Skip</#FFD43B>", "Decline buying", 90, choiceCmd(sid, actionType, "skip"), false));
            if (optMap.containsKey("end")) buttons.add(new ModDialogSpec.ButtonSpec("<#74C0FC><bold>✔ End Turn</bold></#74C0FC>", "Finish turn", 110, choiceCmd(sid, actionType, "end"), false));
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);
        String monoHeader = buildHeader(title, status, yourTurn, extraHeader);
        if (status != null) {
            for (String line : status.description()) {
                if (line.startsWith("Last:")) {
                    monoHeader += "\n<#FFD43B>🎩 " + MiniMessageParser.escape(line) + "</#FFD43B>";
                    break;
                }
            }
        }
        return new Board2DPage("<gradient:#51CF66:#FFD43B><bold>🎩 Monopoly • 2D Board</bold></gradient>",
                monoHeader, 220, rows,
                yourTurn ? "<#63E6BE>Click the center dice/pads or buttons below to play your turn.</#63E6BE>"
                        : "<#ADB5BD>Waiting for opponent's turn...</#ADB5BD>", buttons);
    }

    // -------------------------------------------------------------------------
    // 6. UNO (20x27 Real UNO Card Sprites — Table Row + Clickable Hand Fan)
    // -------------------------------------------------------------------------
    private static Board2DPage buildUno(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                        String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        int discardIdx = 52;
        if (status != null) {
            String topLabel = status.title().replaceFirst("^Top:\\s*", "").split("\\s*•", 2)[0];
            discardIdx = unoCardIndex(topLabel);
        }
        List<MenuOption> hand = options.stream()
                .filter(o -> yourTurn ? (o.id().startsWith("play:") || o.id().startsWith("hand:")) : o.id().startsWith("hand:"))
                .sorted((a, b) -> Boolean.compare(b.id().startsWith("play:"), a.id().startsWith("play:")))
                .toList();

        List<List<Board2DPage.Span>> rows = new ArrayList<>();
        // Row block 1 (3 strips = 27px): Draw Pile | Discard Top | UNO!/Pass or Wild Picker
        for (int s = 0; s < 3; s++) {
            List<Board2DPage.Span> row = new ArrayList<>();
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            // Draw pile
            boolean canDraw = yourTurn && optMap.containsKey("draw");
            char drawCh = Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 54, s);
            String drawGlyph = canDraw ? Board2DGlyphs.layered(20, drawCh, Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 56, s)) : Board2DGlyphs.tile(drawCh);
            row.add(Board2DPage.Span.sprite(drawGlyph, canDraw ? choiceCmd(sid, actionType, "draw") : null,
                    canDraw ? "<#51CF66><bold>Click to Draw a Card</bold></#51CF66>" : "<gray>Draw Pile</gray>"));
            row.add(Board2DPage.Span.spacer(8));
            // Discard top
            row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, discardIdx, s)), null,
                    status == null ? "<white>Discard Pile</white>" : "<#FFD43B>" + MiniMessageParser.escape(status.title()) + "</#FFD43B>"));
            row.add(Board2DPage.Span.spacer(8));
            // UNO call / Pass
            if (yourTurn && optMap.containsKey("uno")) {
                row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 58, s)),
                        choiceCmd(sid, actionType, "uno"), "<#FF6B6B><bold>Click to shout UNO!</bold></#FF6B6B>"));
            } else if (yourTurn && optMap.containsKey("pass")) {
                row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 59, s)),
                        choiceCmd(sid, actionType, "pass"), "<#FFD43B>Click to Pass turn</#FFD43B>"));
            } else if (yourTurn && optMap.containsKey("wild:red")) {
                String[] wildIds = {"wild:red", "wild:yellow", "wild:green", "wild:blue"};
                String[] wildLabels = {"Red", "Yellow", "Green", "Blue"};
                for (int w = 0; w < 4; w++) {
                    row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 60 + w, s)),
                            choiceCmd(sid, actionType, wildIds[w]), "<#FFD43B>Choose " + wildLabels[w] + "</#FFD43B>"));
                    if (w < 3) row.add(Board2DPage.Span.spacer(3));
                }
            } else {
                row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 55, s)), null, null));
            }
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            rows.add(row);
        }

        // Spacer row between table and player's hand
        rows.add(List.of(Board2DPage.Span.spacer(4)));

        // Hand rows (up to 9 cards per row, max 18 cards shown in 2 rows)
        int maxCards = Math.min(18, hand.size());
        for (int start = 0; start < maxCards; start += 9) {
            int end = Math.min(maxCards, start + 9);
            for (int s = 0; s < 3; s++) {
                List<Board2DPage.Span> row = new ArrayList<>();
                for (int i = start; i < end; i++) {
                    MenuOption card = hand.get(i);
                    boolean playable = yourTurn && card.id().startsWith("play:");
                    String cleanLabel = card.title().replaceFirst("^(Play|Hold)\\s+", "");
                    int idx = unoCardIndex(cleanLabel);
                    char cardCh = Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, idx, s);
                    String glyph = playable
                            ? Board2DGlyphs.layered(20, cardCh, Board2DGlyphs.strip3(Board2DGlyphs.UNO_BASE, 56, s))
                            : Board2DGlyphs.tile(cardCh);
                    String hover = (playable ? "<#51CF66><bold>Play " : "<gray>") + MiniMessageParser.escape(cleanLabel)
                            + (playable ? "</bold></#51CF66>\n<white>Click to play card</white>" : "</gray>\n<dark_gray>Not playable right now</dark_gray>");
                    row.add(Board2DPage.Span.sprite(glyph, playable ? choiceCmd(sid, actionType, card.id()) : null, hover));
                    if (i + 1 < end) row.add(Board2DPage.Span.spacer(2));
                }
                rows.add(row);
            }
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn && optMap.containsKey("draw")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#74C0FC>🃏 Draw Card</#74C0FC>", "Draw from deck", 110, choiceCmd(sid, actionType, "draw"), false));
        }
        if (yourTurn && optMap.containsKey("uno")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#FF6B6B><bold>🔔 Shout UNO!</bold></#FF6B6B>", "Call UNO before playing!", 110, choiceCmd(sid, actionType, "uno"), false));
        }
        if (yourTurn && optMap.containsKey("pass")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B><bold>⏭ Pass Turn</bold></#FFD43B>", "End turn without playing drawn card", 110, choiceCmd(sid, actionType, "pass"), false));
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);
        String unoHeader = buildHeader(title, status, yourTurn, extraHeader);
        if (status != null) {
            for (String line : status.description()) {
                if (line.startsWith("Last:")) {
                    unoHeader += "\n<#FFD43B>🃏 " + MiniMessageParser.escape(line) + "</#FFD43B>";
                    break;
                }
            }
        }
        return new Board2DPage("<gradient:#FF6B6B:#FFD43B><bold>🃏 UNO • 2D Table & Hand</bold></gradient>",
                unoHeader, 230, rows,
                yourTurn ? "<#51CF66>Click any green-bordered card in your hand to play it, or click the Draw Pile.</#51CF66>"
                        : "<#ADB5BD>Waiting for opponent's move...</#ADB5BD>", buttons);
    }

    // -------------------------------------------------------------------------
    // 7. SOLITAIRE (Klondike 7-Column 2D Playing Card Layout)
    // -------------------------------------------------------------------------
    private static Board2DPage buildSolitaire(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                              String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        boolean hasStock = true;
        String waste = "empty";
        String[] found = {"empty", "empty", "empty", "empty"};
        List<int[]> colHidden = new ArrayList<>();
        List<String[]> colVis = new ArrayList<>();
        for (int i = 0; i < 7; i++) { colHidden.add(new int[]{0}); colVis.add(new String[0]); }
        if (status != null) {
            for (String line : status.description()) {
                if (line.startsWith("Stock:")) try { hasStock = Integer.parseInt(line.substring(6).trim()) > 0; } catch (NumberFormatException ignored) { }
                else if (line.startsWith("Waste:")) waste = line.substring(6).trim();
                else if (line.startsWith("Foundations:")) {
                    String[] p = line.substring(12).trim().split(",\\s*");
                    for (int i = 0; i < Math.min(4, p.length); i++) found[i] = p[i].trim();
                } else {
                    Matcher m = SOLITAIRE_COL.matcher(line);
                    if (m.matches()) {
                        int col = Integer.parseInt(m.group(1));
                        if (col >= 0 && col < 7) {
                            colHidden.get(col)[0] = Integer.parseInt(m.group(2));
                            String raw = m.group(3).trim();
                            colVis.set(col, raw.isEmpty() ? new String[0] : raw.split(",\\s*"));
                        }
                    }
                }
            }
        }

        List<List<Board2DPage.Span>> rows = new ArrayList<>();
        // Top row: Stock | Waste | Cancel/Gap | 4 Foundations
        for (int s = 0; s < 3; s++) {
            List<Board2DPage.Span> row = new ArrayList<>();
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            // Col 0: Stock
            int stockIdx = hasStock ? 52 : 53;
            row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, stockIdx, s)),
                    optMap.containsKey("draw") ? choiceCmd(sid, actionType, "draw") : null,
                    hasStock ? "<#51CF66>Click to Draw from Stock</#51CF66>" : "<#FFD43B>Click to Recycle Waste</#FFD43B>"));
            row.add(Board2DPage.Span.spacer(4));
            // Col 1: Waste
            int wasteIdx = waste.equalsIgnoreCase("empty") ? 53 : solitaireCardIndex(waste);
            char wCh = Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, wasteIdx, s);
            String wGlyph = optMap.containsKey("selected:waste")
                    ? Board2DGlyphs.layered(20, wCh, Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, 55, s))
                    : Board2DGlyphs.tile(wCh);
            row.add(Board2DPage.Span.sprite(wGlyph,
                    optMap.containsKey("select:waste") ? choiceCmd(sid, actionType, "select:waste") : null,
                    waste.equalsIgnoreCase("empty") ? "<gray>Waste (Empty)</gray>" : "<#FFD43B>Waste: " + MiniMessageParser.escape(waste) + "</#FFD43B>"));
            row.add(Board2DPage.Span.spacer(4));
            // Col 2: Cancel or blank
            if (optMap.containsKey("cancel")) {
                row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, 56, s)),
                        choiceCmd(sid, actionType, "cancel"), "<#FF8787>Click to Cancel selection</#FF8787>"));
            } else {
                row.add(Board2DPage.Span.spacer(20));
            }
            row.add(Board2DPage.Span.spacer(4));
            // Cols 3..6: 4 Foundations (0=♣, 1=♦, 2=♠, 3=♥ matching SolitaireModule)
            String[] tfBySuit = new String[4];
            for (MenuOption o : options) {
                if (!o.id().startsWith("tf:")) continue;
                try {
                    int srcCol = Integer.parseInt(o.id().substring(3));
                    if (srcCol >= 0 && srcCol < 7) {
                        String[] vis = colVis.get(srcCol);
                        if (vis.length > 0) {
                            int suitIdx = solitaireFoundationSuit(vis[vis.length - 1]);
                            if (suitIdx >= 0 && suitIdx < 4 && tfBySuit[suitIdx] == null) {
                                tfBySuit[suitIdx] = o.id();
                            }
                        }
                    }
                } catch (NumberFormatException ignored) { }
            }
            for (int f = 0; f < 4; f++) {
                int fIdx = found[f].equalsIgnoreCase("empty") ? 57 : solitaireCardIndex(found[f]);
                String fChoice = optMap.containsKey("wf:" + f) ? ("wf:" + f) : tfBySuit[f];
                char fCh = Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, fIdx, s);
                String fGlyph = fChoice != null
                        ? Board2DGlyphs.layered(20, fCh, Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, 54, s))
                        : Board2DGlyphs.tile(fCh);
                row.add(Board2DPage.Span.sprite(fGlyph, fChoice == null ? null : choiceCmd(sid, actionType, fChoice),
                        "<#FFD43B>Foundation #" + (f + 1) + ": " + MiniMessageParser.escape(found[f]) + "</#FFD43B>"
                                + (fChoice != null ? "\n<#51CF66>Click to move card here</#51CF66>" : "")));
                if (f < 3) row.add(Board2DPage.Span.spacer(4));
            }
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            rows.add(row);
        }

        rows.add(List.of(Board2DPage.Span.spacer(4)));

        // Tableau 7 columns — show top card (with face-down count in hover) + selectable partial runs via compact buttons!
        for (int s = 0; s < 3; s++) {
            List<Board2DPage.Span> row = new ArrayList<>();
            for (int col = 0; col < 7; col++) {
                int hidden = colHidden.get(col)[0];
                String[] vis = colVis.get(col);
                int idx = vis.length > 0 ? solitaireCardIndex(vis[vis.length - 1]) : (hidden > 0 ? 52 : 53);
                String targetChoice = optMap.containsKey("to:" + col) ? "to:" + col : null;
                String selChoice = null;
                if (vis.length > 0) {
                    int topCardIdx = hidden + vis.length - 1;
                    if (optMap.containsKey("select:" + col + ":" + topCardIdx)) {
                        selChoice = "select:" + col + ":" + topCardIdx;
                    }
                }
                String activeChoice = targetChoice != null ? targetChoice : selChoice;
                String colSelPrefix = "selected:" + col + ":";
                boolean isSel = options.stream().anyMatch(o -> o.id().startsWith(colSelPrefix));
                char ch = Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, idx, s);
                String glyph = isSel
                        ? Board2DGlyphs.layered(20, ch, Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, 55, s))
                        : targetChoice != null
                        ? Board2DGlyphs.layered(20, ch, Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, 54, s))
                        : Board2DGlyphs.tile(ch);
                String stackText = vis.length == 0 ? "Empty" : String.join(" → ", vis);
                String hover = "<#FFD43B>Column " + (col + 1) + "</#FFD43B>" + (hidden > 0 ? " <gray>(" + hidden + " face-down)</gray>" : "")
                        + "\n<white>" + MiniMessageParser.escape(stackText) + "</white>"
                        + (activeChoice != null ? "\n<#51CF66>Click to " + (targetChoice != null ? "place here" : "select top card") + "</#51CF66>" : "");
                row.add(Board2DPage.Span.sprite(glyph, activeChoice == null ? null : choiceCmd(sid, actionType, activeChoice), hover));
                if (col < 6) row.add(Board2DPage.Span.spacer(4));
            }
            rows.add(row);
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        // Expose multi-card stack run starts (non-top face-up cards) so every column's run is clickable in 2D
        for (MenuOption o : options) {
            if (!o.id().startsWith("select:") || o.id().equals("select:waste")) continue;
            String[] parts = o.id().split(":");
            if (parts.length == 3) {
                try {
                    int col = Integer.parseInt(parts[1]);
                    int idx = Integer.parseInt(parts[2]);
                    if (col >= 0 && col < 7) {
                        int topIdx = colHidden.get(col)[0] + colVis.get(col).length - 1;
                        if (idx >= topIdx) continue; // top card is already directly clickable on the 2D board
                    }
                } catch (NumberFormatException ignored) { }
            }
            buttons.add(new ModDialogSpec.ButtonSpec("<#74C0FC>" + MiniMessageParser.escape(o.title()) + "</#74C0FC>",
                    "Select multi-card run", 120, choiceCmd(sid, actionType, o.id()), false));
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);
        return new Board2DPage("<gradient:#63E6BE:#FFD43B><bold>♠ Solitaire • 2D Table</bold></gradient>",
                buildHeader(title, status, yourTurn, extraHeader), 200, rows,
                "<#63E6BE>Click Stock, Waste, Foundations, or any Column card (hover a column to see its full cascade).</#63E6BE>", buttons);
    }

    // -------------------------------------------------------------------------
    // 8. SUDOKU (9x9 Grid + 1-9 Keypad, 18px tiles -> 162x189)
    // -------------------------------------------------------------------------
    private static Board2DPage buildSudoku(UUID sid, String title, List<MenuOption> options,
                                           String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        MenuOption boardOpt = optMap.get("board");
        int[][] vals = new int[9][9];
        boolean[][] clues = new boolean[9][9];
        if (boardOpt != null) {
            for (String line : boardOpt.description()) {
                Matcher gm = Pattern.compile("Grid r([0-8]):\\s*(.*)").matcher(line);
                if (gm.matches()) {
                    int r = Integer.parseInt(gm.group(1));
                    String[] toks = gm.group(2).trim().split("\\s+");
                    for (int c = 0; c < Math.min(9, toks.length); c++) {
                        try { vals[r][c] = Integer.parseInt(toks[c]); } catch (NumberFormatException ignored) { }
                    }
                    continue;
                }
                Matcher cm = Pattern.compile("Clues r([0-8]):\\s*([01]{9})").matcher(line);
                if (cm.matches()) {
                    int r = Integer.parseInt(cm.group(1));
                    for (int c = 0; c < 9; c++) clues[r][c] = cm.group(2).charAt(c) == '1';
                }
            }
        }
        int selR = -1, selC = -1;
        for (MenuOption o : options) {
            if (o.id().startsWith("selected:")) {
                String[] p = o.id().split(":");
                if (p.length == 3) {
                    try { selR = Integer.parseInt(p[1]); selC = Integer.parseInt(p[2]); } catch (NumberFormatException ignored) { }
                }
            }
        }

        List<List<Board2DPage.Span>> rows = new ArrayList<>(21);
        for (int r = 0; r < 9; r++) {
            for (int strip = 0; strip < 2; strip++) {
                List<Board2DPage.Span> row = new ArrayList<>(12);
                if (r == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                for (int c = 0; c < 9; c++) {
                    boolean altBox = (((r / 3) + (c / 3)) % 2) == 1;
                    int bgSprite = (r == selR && c == selC) ? 2 : (altBox ? 1 : 0);
                    char bgCh = Board2DGlyphs.strip2(Board2DGlyphs.SUDOKU_BASE, bgSprite, strip);
                    int v = vals[r][c];
                    String glyph;
                    if (v >= 1 && v <= 9) {
                        int dSprite = (clues[r][c] ? 2 : 11) + v;
                        glyph = Board2DGlyphs.layered(18, bgCh, Board2DGlyphs.strip2(Board2DGlyphs.SUDOKU_BASE, dSprite, strip));
                    } else {
                        glyph = Board2DGlyphs.tile(bgCh);
                    }
                    String cellId = "cell:" + r + ":" + c;
                    String choice = (yourTurn && optMap.containsKey(cellId)) ? cellId : null;
                    String hover = "<#FFD43B>R" + (r + 1) + " C" + (c + 1) + "</#FFD43B> "
                            + (v == 0 ? "<gray>Empty</gray>" : (clues[r][c] ? "<gray>Clue " + v + " (Locked)</gray>" : "<#74C0FC>Your digit " + v + "</#74C0FC>"))
                            + (choice != null ? "\n<#51CF66>Click to select cell</#51CF66>" : "");
                    row.add(Board2DPage.Span.sprite(glyph, choice == null ? null : choiceCmd(sid, actionType, choice), hover));
                }
                if (r == 0 && strip == 0) row.add(Board2DPage.Span.spacer(8));
                rows.add(row);
            }
        }
        // Keypad row (1..9 + Back/Clear)
        boolean hasKeypad = yourTurn && options.stream().anyMatch(o -> o.id().matches("v[1-9]"));
        if (hasKeypad) {
            rows.add(List.of(Board2DPage.Span.spacer(3)));
            for (int strip = 0; strip < 2; strip++) {
                List<Board2DPage.Span> row = new ArrayList<>(10);
                for (int d = 1; d <= 9; d++) {
                    String vid = "v" + d;
                    boolean avail = optMap.containsKey(vid);
                    char bg = Board2DGlyphs.strip2(Board2DGlyphs.SUDOKU_BASE, 21, strip);
                    char dig = Board2DGlyphs.strip2(Board2DGlyphs.SUDOKU_BASE, 11 + d, strip);
                    row.add(Board2DPage.Span.sprite(Board2DGlyphs.layered(18, bg, dig),
                            avail ? choiceCmd(sid, actionType, vid) : null,
                            "<#51CF66><bold>Enter " + d + "</bold></#51CF66>"));
                }
                String backId = optMap.containsKey("vback") ? "vback" : optMap.containsKey("rback") ? "rback" : null;
                if (backId != null) {
                    row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(Board2DGlyphs.strip2(Board2DGlyphs.SUDOKU_BASE, 22, strip)),
                            choiceCmd(sid, actionType, backId), "<#FF8787>Back / Cancel</#FF8787>"));
                }
                rows.add(row);
            }
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn && !hasKeypad && optMap.containsKey("rback")) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#FF8787>↩ Back to Board</#FF8787>", "Return to full grid", 120, choiceCmd(sid, actionType, "rback"), false));
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);
        return new Board2DPage("<gradient:#74C0FC:#63E6BE><bold>🔢 Sudoku • 2D Board</bold></gradient>",
                buildHeader(title, boardOpt, yourTurn, extraHeader), 200, rows,
                hasKeypad ? "<#51CF66>Click a digit 1–9 on the bottom keypad to fill the golden square.</#51CF66>"
                        : "<#63E6BE>Click any unlocked square on the 9×9 board to enter a digit.</#63E6BE>", buttons);
    }

    // -------------------------------------------------------------------------
    // 9. BLACKJACK (20x27 Playing Cards + Clickable Casino Action & Chip Pads)
    // -------------------------------------------------------------------------
    private static Board2DPage buildBlackjack(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                              String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        List<String> dealerCards = new ArrayList<>();
        List<String> activeCards = new ArrayList<>();
        String rulesLine = "";
        String dealerText = "Dealer: Waiting for bets";
        String lastLine = "";
        List<String> seatLines = new ArrayList<>();

        if (status != null) {
            for (String line : status.description()) {
                if (line.startsWith("Rules:")) {
                    rulesLine = line;
                } else if (line.startsWith("Dealer:")) {
                    dealerText = line;
                    Matcher bm = BRACKET_CARDS.matcher(line);
                    if (bm.find()) {
                        for (String tok : bm.group(1).split(",\\s*")) {
                            if (!tok.isBlank()) dealerCards.add(tok.trim());
                        }
                    }
                } else if (line.startsWith("Last:")) {
                    lastLine = line;
                } else if (line.startsWith("> Seat ") || line.startsWith("Seat ")) {
                    seatLines.add(line);
                    if (line.startsWith("> Seat ") || activeCards.isEmpty()) {
                        List<String> extracted = new ArrayList<>();
                        Matcher bm = BRACKET_CARDS.matcher(line);
                        while (bm.find()) {
                            for (String tok : bm.group(1).split(",\\s*")) {
                                if (!tok.isBlank()) extracted.add(tok.trim());
                            }
                        }
                        if (!extracted.isEmpty()) activeCards = extracted;
                    }
                }
            }
        }

        List<List<Board2DPage.Span>> rows = new ArrayList<>();
        // Row block 1 (3 strips = 27px): Dealer's Hand (card sprites or emerald felt slots)
        int dealerSlots = Math.max(2, Math.min(7, dealerCards.size()));
        for (int s = 0; s < 3; s++) {
            List<Board2DPage.Span> row = new ArrayList<>();
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            for (int i = 0; i < dealerSlots; i++) {
                String tok = i < dealerCards.size() ? dealerCards.get(i) : "";
                char ch;
                String hover;
                if (tok.isEmpty()) {
                    ch = Board2DGlyphs.strip3(Board2DGlyphs.BLACKJACK_BASE, 0, s);
                    hover = "<#ADB5BD>Dealer Card Slot</#ADB5BD>";
                } else if (tok.equals("??")) {
                    ch = Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, 52, s);
                    hover = "<#FFD43B>Dealer Hole Card (Hidden)</#FFD43B>";
                } else {
                    ch = Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, solitaireCardIndex(tok), s);
                    hover = "<#FFD43B>Dealer: " + MiniMessageParser.escape(tok) + "</#FFD43B>";
                }
                row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(ch), null, hover));
                if (i + 1 < dealerSlots) row.add(Board2DPage.Span.spacer(3));
            }
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            rows.add(row);
        }

        rows.add(List.of(Board2DPage.Span.spacer(4)));

        // Row block 2 (3 strips = 27px): Active Player's Hand
        int playerSlots = Math.max(2, Math.min(8, activeCards.size()));
        for (int s = 0; s < 3; s++) {
            List<Board2DPage.Span> row = new ArrayList<>();
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            for (int i = 0; i < playerSlots; i++) {
                String tok = i < activeCards.size() ? activeCards.get(i) : "";
                char ch = tok.isEmpty()
                        ? Board2DGlyphs.strip3(Board2DGlyphs.BLACKJACK_BASE, 0, s)
                        : Board2DGlyphs.strip3(Board2DGlyphs.SOLITAIRE_BASE, solitaireCardIndex(tok), s);
                String hover = tok.isEmpty() ? "<#ADB5BD>Your Card Slot</#ADB5BD>"
                        : "<#51CF66>Card: " + MiniMessageParser.escape(tok) + "</#51CF66>";
                row.add(Board2DPage.Span.sprite(Board2DGlyphs.tile(ch), null, hover));
                if (i + 1 < playerSlots) row.add(Board2DPage.Span.spacer(3));
            }
            if (s == 0) row.add(Board2DPage.Span.spacer(8));
            rows.add(row);
        }

        // Row block 3 (3 strips = 27px): Interactive Casino Chips or Action Pads
        List<String[]> pads = new ArrayList<>(); // [optionId, spriteIdx, hoverMini]
        if (yourTurn) {
            if (optMap.containsKey("rebet")) pads.add(new String[]{"rebet", "13", "<#CC5DE8><bold>Click: " + MiniMessageParser.escape(optMap.get("rebet").title()) + "</bold></#CC5DE8>"});
            String[][] chipPads = {{"bet:10","8"},{"bet:25","9"},{"bet:50","10"},{"bet:100","11"},{"bet:250","12"}};
            for (String[] cp : chipPads) {
                if (optMap.containsKey(cp[0])) {
                    pads.add(new String[]{cp[0], cp[1], "<#FFD43B><bold>Click: " + MiniMessageParser.escape(optMap.get(cp[0]).title()) + "</bold></#FFD43B>"});
                }
            }
            String[][] actPads = {
                    {"hit","1","#51CF66"}, {"stand","2","#FF6B6B"}, {"double","3","#FFD43B"},
                    {"split","4","#74C0FC"}, {"surrender","7","#ADB5BD"},
                    {"insurance:yes","6","#63E6BE"}, {"insurance:no","2","#FF8787"},
                    {"deal","5","#51CF66"}
            };
            for (String[] ap : actPads) {
                if (optMap.containsKey(ap[0])) {
                    pads.add(new String[]{ap[0], ap[1], "<" + ap[2] + "><bold>Click: " + MiniMessageParser.escape(optMap.get(ap[0]).title()) + "</bold></" + ap[2] + ">"});
                }
            }
        }
        if (!pads.isEmpty()) {
            rows.add(List.of(Board2DPage.Span.spacer(4)));
            for (int s = 0; s < 3; s++) {
                List<Board2DPage.Span> row = new ArrayList<>();
                if (s == 0) row.add(Board2DPage.Span.spacer(8));
                for (int i = 0; i < pads.size(); i++) {
                    String[] pad = pads.get(i);
                    int sprite = Integer.parseInt(pad[1]);
                    row.add(Board2DPage.Span.sprite(
                            Board2DGlyphs.tile(Board2DGlyphs.strip3(Board2DGlyphs.BLACKJACK_BASE, sprite, s)),
                            choiceCmd(sid, actionType, pad[0]), pad[2]));
                    if (i + 1 < pads.size()) row.add(Board2DPage.Span.spacer(3));
                }
                if (s == 0) row.add(Board2DPage.Span.spacer(8));
                rows.add(row);
            }
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn) {
            for (MenuOption o : options) {
                if (o.id().equals("status")) continue;
                String color = o.id().equals("hit") || o.id().equals("deal") ? "#51CF66"
                        : o.id().equals("stand") ? "#FF6B6B"
                        : o.id().startsWith("bet:") || o.id().equals("double") || o.id().equals("rebet") ? "#FFD43B"
                        : "#74C0FC";
                buttons.add(new ModDialogSpec.ButtonSpec(
                        "<" + color + "><bold>" + MiniMessageParser.escape(o.title()) + "</bold></" + color + ">",
                        o.description().isEmpty() ? "" : o.description().get(0),
                        115, choiceCmd(sid, actionType, o.id()), false));
            }
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, false);

        StringBuilder header = new StringBuilder(buildHeader(title, status, yourTurn, extraHeader));
        if (!rulesLine.isEmpty()) header.append("\n<#ADB5BD>").append(MiniMessageParser.escape(rulesLine)).append("</#ADB5BD>");
        header.append("\n<#FFD43B>🎰 ").append(MiniMessageParser.escape(dealerText)).append("</#FFD43B>");
        if (!lastLine.isEmpty()) header.append("\n<#63E6BE>").append(MiniMessageParser.escape(lastLine)).append("</#63E6BE>");
        for (String sl : seatLines) {
            header.append("\n<white>").append(MiniMessageParser.escape(sl)).append("</white>");
        }
        return new Board2DPage("<gradient:#51CF66:#FFD43B><bold>🎰 Blackjack • 2D Casino Table</bold></gradient>",
                header.toString(), 230, rows,
                yourTurn ? "<#51CF66>Click the chips/action pads above or buttons below to play your hand.</#51CF66>"
                        : "<#ADB5BD>Waiting for the other player / dealer...</#ADB5BD>", buttons);
    }

    private static Board2DPage buildRoulette(UUID sid, String title, MenuOption status, List<MenuOption> options,
                                            String actionType, boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> targets = new java.util.HashMap<>();
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn) {
            for (MenuOption option : options) {
                String operation = RouletteBoard.operation(option.id());
                if (operation.startsWith("bet:")) {
                    targets.put(operation.substring(4), option);
                } else if (!operation.isEmpty()) {
                    buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B>" + MiniMessageParser.escape(option.title()) + "</#FFD43B>",
                            "", 105, choiceCmd(sid, actionType, option.id()), false));
                }
            }
        }
        List<List<Board2DPage.Span>> rows = new ArrayList<>();
        if (targets.containsKey("n0")) {
            for (int row = 2; row >= 0; row--) {
                List<String> numbers = new ArrayList<>();
                if (row == 1) numbers.add("n0");
                for (int col = 0; col < 12; col++) numbers.add("n" + (1 + row + 3 * col));
                if (row != 1) {
                    List<Board2DPage.Span> line = new ArrayList<>();
                    line.add(Board2DPage.Span.spacer(18));
                    line.addAll(rouletteRow(numbers, targets, sid, actionType));
                    rows.add(line);
                } else {
                    rows.add(rouletteRow(numbers, targets, sid, actionType));
                }
            }
        }
        if (targets.containsKey("red")) {
            rows.add(rouletteRow(List.of("low", "even", "red", "black", "odd", "high"), targets, sid, actionType));
            rows.add(rouletteRow(List.of("d1", "d2", "d3"), targets, sid, actionType));
            rows.add(rouletteRow(List.of("c1", "c2", "c3"), targets, sid, actionType));
        }
        addStandardButtons(buttons, sid, actionType, indexOptions(options), modded, false);
        StringBuilder header = new StringBuilder("<#FFD43B>").append(MiniMessageParser.escape(title)).append("</#FFD43B>");
        if (extraHeader != null && !extraHeader.isBlank()) header.append('\n').append(extraHeader);
        if (status != null) {
            for (String line : status.description()) header.append('\n').append(MiniMessageParser.escape(line));
        }
        return new Board2DPage("<gold><bold>Roulette</bold></gold>", header.toString(), 300, rows,
                targets.isEmpty() ? "" : "<gray>Select a chip, choose a bet, then lock your wagers.</gray>", buttons);
    }

    private static List<Board2DPage.Span> rouletteRow(List<String> keys, Map<String, MenuOption> targets,
                                                      UUID sid, String actionType) {
        List<Board2DPage.Span> row = new ArrayList<>();
        for (String key : keys) {
            MenuOption option = targets.get(key);
            if (option == null) continue;
            boolean number = key.startsWith("n");
            String label = number ? String.format(Locale.ROOT, "%2s", key.substring(1)) : option.title();
            int color = option.title().endsWith("(green)") ? 0x69DB7C
                    : option.title().endsWith("(red)") || key.equals("red") ? 0xFF8787 : 0xE9ECEF;
            row.add(new Board2DPage.Span("[" + label + "]", null, color, false,
                    choiceCmd(sid, actionType, option.id()), String.join(" · ", option.description())));
            row.add(Board2DPage.Span.spacer(number ? 2 : 4));
        }
        return row;
    }

    private static Board2DPage buildGenericFallback(UUID sid, String game, String title, MenuOption status,
                                                    List<MenuOption> options, String actionType,
                                                    boolean yourTurn, boolean modded, String extraHeader) {
        Map<String, MenuOption> optMap = indexOptions(options);
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn) {
            for (MenuOption o : options) {
                if (o.id().equals("status") || o.id().equals("board") || o.id().equals("draw-offer")) continue;
                buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B>" + MiniMessageParser.escape(o.title()) + "</#FFD43B>",
                        o.description().isEmpty() ? "" : o.description().get(0), 140, choiceCmd(sid, actionType, o.id()), false));
            }
        }
        addStandardButtons(buttons, sid, actionType, optMap, modded, optMap.containsKey("draw-offer"));
        StringBuilder header = new StringBuilder(buildHeader(title, status, yourTurn, extraHeader));
        if (status != null && !status.description().isEmpty()) {
            int limit = Math.min(12, status.description().size());
            for (int i = 0; i < limit; i++) {
                header.append("\n<#E9ECEF>").append(MiniMessageParser.escape(status.description().get(i))).append("</#E9ECEF>");
            }
        }
        return new Board2DPage("<gradient:#FFB703:#FB8500><bold>✦ " + MiniMessageParser.escape(game) + " • 2D</bold></gradient>",
                header.toString(), 220, List.of(),
                "<#ADB5BD>Choose an action below.</#ADB5BD>", buttons);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
    private static void addStandardButtons(List<ModDialogSpec.ButtonSpec> buttons, UUID sid, String actionType,
                                           Map<String, MenuOption> optMap, boolean modded, boolean supportsDraw) {
        if (supportsDraw && optMap.containsKey("draw-offer")) {
            MenuOption drawOpt = optMap.get("draw-offer");
            String label = drawOpt.title() != null && !drawOpt.title().isBlank() ? drawOpt.title() : "Offer Draw";
            buttons.add(new ModDialogSpec.ButtonSpec("<#FFD43B>🤝 " + MiniMessageParser.escape(label) + "</#FFD43B>",
                    "Offer or accept a draw", 110, choiceCmd(sid, actionType, "draw-offer"), false));
        }
        if (modded) {
            buttons.add(new ModDialogSpec.ButtonSpec("<#74C0FC>🎲 Switch to 3D</#74C0FC>", "Switch view to 3D tabletop mode", 115, "/gc mode 3d", false));
        }
        buttons.add(new ModDialogSpec.ButtonSpec("<#FF8787>🏳 Forfeit</#FF8787>", "Forfeit the current match", 90, "/gc forfeit", false));
        buttons.add(new ModDialogSpec.ButtonSpec("<#ADB5BD>Close (Slot 3 Reopens)</#ADB5BD>", "Close this 2D window without leaving the match", 140, null, false));
    }

    private static String buildHeader(String title, MenuOption status, boolean yourTurn, String extraHeader) {
        StringBuilder sb = new StringBuilder();
        sb.append(yourTurn ? "<#51CF66><bold>✦ YOUR TURN</bold></#51CF66>" : "<#FFD43B><bold>⏳ WAITING</bold></#FFD43B>");
        if (title != null && !title.isBlank()) {
            sb.append(" <dark_gray>•</dark_gray> <#74C0FC>").append(MiniMessageParser.escape(title)).append("</#74C0FC>");
        }
        if (extraHeader != null && !extraHeader.isBlank()) {
            sb.append('\n').append(extraHeader);
        }
        if (status != null && status.title() != null && !status.title().isBlank()) {
            String st = status.title().trim();
            String stLower = st.toLowerCase(Locale.ROOT);
            String titleLower = title == null ? "" : title.toLowerCase(Locale.ROOT);
            boolean redundantTurnLine = extraHeader != null && !extraHeader.isBlank()
                    && (stLower.contains("to move") || stLower.endsWith("turn"))
                    && (titleLower.contains("to move") || titleLower.contains("turn"))
                    && !stLower.contains("check") && !stLower.contains("top:") && !stLower.contains("dice:");
            if (!redundantTurnLine) {
                sb.append("\n<white>").append(MiniMessageParser.escape(st)).append("</white>");
            }
        }
        return sb.toString();
    }

    private static String choiceCmd(UUID sid, String actionType, String choice) {
        return "/gc _choice " + sid + " " + actionType + " " + choice;
    }

    private static Map<String, MenuOption> indexOptions(List<MenuOption> options) {
        Map<String, MenuOption> map = new HashMap<>();
        for (MenuOption o : options) map.putIfAbsent(o.id(), o);
        return map;
    }

    private static char[][] parse8x8(MenuOption status) {
        char[][] grid = new char[8][8];
        if (status == null) return grid;
        int row = 0;
        for (String line : status.description()) {
            Matcher m = BOARD_ROW.matcher(line);
            if (!m.find()) continue;
            String cells = m.group(1).replaceAll("\\s", "");
            if (cells.length() != 8 || row >= 8) continue;
            for (int c = 0; c < 8; c++) grid[row][c] = cells.charAt(c);
            row++;
        }
        return grid;
    }

    private static int chessPieceIndex(char p) {
        return "PNBRQKpnbrqk".indexOf(p);
    }

    private static String chessPieceName(char p) {
        return switch (p) {
            case 'P' -> "White Pawn"; case 'N' -> "White Knight"; case 'B' -> "White Bishop";
            case 'R' -> "White Rook"; case 'Q' -> "White Queen"; case 'K' -> "White King";
            case 'p' -> "Black Pawn"; case 'n' -> "Black Knight"; case 'b' -> "Black Bishop";
            case 'r' -> "Black Rook"; case 'q' -> "Black Queen"; case 'k' -> "Black King";
            default -> "";
        };
    }

    private static int ludoBaseTile(int c, int r) {
        if (c == 7 && r == 7) return 14;
        if (c >= 6 && c <= 8 && r >= 6 && r <= 8) return 14;
        if (c < 6 && r < 6) return (c == 1 || c == 4) && (r == 1 || r == 4) ? 10 : 2;
        if (c >= 9 && r < 6) return (c == 10 || c == 13) && (r == 1 || r == 4) ? 11 : 3;
        if (c >= 9 && r >= 9) return (c == 10 || c == 13) && (r == 10 || r == 13) ? 12 : 4;
        if (c < 6 && r >= 9) return (c == 1 || c == 4) && (r == 10 || r == 13) ? 13 : 5;
        if (r == 7 && c >= 1 && c <= 5) return 6;
        if (c == 7 && r >= 1 && r <= 5) return 7;
        if (r == 7 && c >= 9 && c <= 13) return 8;
        if (c == 7 && r >= 9 && r <= 13) return 9;
        if ((c == 1 && r == 6) || (c == 8 && r == 1) || (c == 13 && r == 8) || (c == 6 && r == 13)
                || (c == 6 && r == 2) || (c == 12 && r == 6) || (c == 8 && r == 12) || (c == 2 && r == 8)) {
            return 1;
        }
        return 0;
    }

    private static int[] ludoCell(int seat, int token, String value, int totalSeats) {
        int[][] yardPads = {{1, 1}, {4, 1}, {1, 4}, {4, 4}};
        int[][] yardOff = {{0, 0}, {9, 0}, {9, 9}, {0, 9}};
        int startSq = totalSeats == 2 ? (seat == 0 ? 0 : 26) : Math.floorMod(seat * 13, 52);
        int quad = Math.floorMod(startSq / 13, 4);
        if (value.equalsIgnoreCase("base")) {
            int[] o = yardOff[quad];
            int[] p = yardPads[Math.floorMod(token, 4)];
            return new int[]{o[0] + p[0], o[1] + p[1]};
        }
        if (value.equalsIgnoreCase("finished")) {
            return switch (quad) {
                case 0 -> new int[]{6, 7}; case 1 -> new int[]{7, 6}; case 2 -> new int[]{8, 7}; default -> new int[]{7, 8};
            };
        }
        int prog;
        try { prog = Integer.parseInt(value); } catch (NumberFormatException ignored) { return null; }
        if (prog >= 56) return switch (quad) {
            case 0 -> new int[]{6, 7}; case 1 -> new int[]{7, 6}; case 2 -> new int[]{8, 7}; default -> new int[]{7, 8};
        };
        if (prog >= 51) {
            int st = prog - 51;
            return switch (quad) {
                case 0 -> new int[]{1 + st, 7}; case 1 -> new int[]{7, 1 + st}; case 2 -> new int[]{13 - st, 7}; default -> new int[]{7, 13 - st};
            };
        }
        return LUDO_TRACK[Math.floorMod(startSq + prog, 52)];
    }

    private static int[][] buildLudoTrack() {
        List<int[]> pts = new ArrayList<>(52);
        for (int c = 1; c <= 5; c++) pts.add(new int[]{c, 6});
        for (int r = 5; r >= 0; r--) pts.add(new int[]{6, r});
        pts.add(new int[]{7, 0}); pts.add(new int[]{8, 0});
        for (int r = 1; r <= 5; r++) pts.add(new int[]{8, r});
        for (int c = 9; c <= 14; c++) pts.add(new int[]{c, 6});
        pts.add(new int[]{14, 7}); pts.add(new int[]{14, 8});
        for (int c = 13; c >= 9; c--) pts.add(new int[]{c, 8});
        for (int r = 9; r <= 14; r++) pts.add(new int[]{8, r});
        pts.add(new int[]{7, 14}); pts.add(new int[]{6, 14});
        for (int r = 13; r >= 9; r--) pts.add(new int[]{6, r});
        for (int c = 5; c >= 0; c--) pts.add(new int[]{c, 8});
        pts.add(new int[]{0, 7}); pts.add(new int[]{0, 6});
        return pts.toArray(new int[0][]);
    }

    private static Set<String> chineseStarCoords() {
        Set<String> coords = new HashSet<>(121);
        for (int q = -4; q <= 4; q++) {
            for (int r = -4; r <= 4; r++) {
                if (Math.abs(q + r) <= 4) coords.add(q + "," + r);
            }
        }
        for (int dir = 0; dir < 6; dir++) {
            for (int depth = 1; depth <= 4; depth++) {
                for (int offset = -4; offset <= -depth; offset++) {
                    int q = 4 + depth, r = offset;
                    for (int rot = 0; rot < dir; rot++) {
                        int nq = -r;
                        int nr = q + r;
                        q = nq;
                        r = nr;
                    }
                    coords.add(q + "," + r);
                }
            }
        }
        return coords;
    }

    private static int monopolySquareAt(int c, int r) {
        if (r == 10) return 10 - c;        // bottom: 10 (left) .. 0 (GO right)
        if (c == 0) return 10 + (10 - r);  // left: 10 (bot) .. 20 (top)
        if (r == 0) return 20 + c;         // top: 20 (left) .. 30 (right)
        if (c == 10) return 30 + r;        // right: 30 (top) .. 40->0 (bot)
        return -1;
    }

    private static int monopolyTileSprite(int sq) {
        return switch (sq) {
            case 0 -> 0; case 10 -> 1; case 20 -> 2; case 30 -> 3;
            case 1, 3 -> 4; case 6, 8, 9 -> 5; case 11, 13, 14 -> 6; case 16, 18, 19 -> 7;
            case 21, 23, 24 -> 8; case 26, 27, 29 -> 9; case 31, 32, 34 -> 10; case 37, 39 -> 11;
            case 5, 15, 25, 35, 12, 28 -> 12;
            case 7, 22, 36 -> 13;
            case 2, 17, 33 -> 14;
            default -> 15;
        };
    }

    private static int unoCardIndex(String label) {
        String norm = label.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", " ").trim();
        if (norm.contains("WILD")) return norm.contains("4") ? 53 : 52;
        String[] parts = norm.split("\\s+");
        if (parts.length < 2) return 52;
        int color = switch (parts[0]) { case "RED" -> 0; case "YELLOW" -> 1; case "GREEN" -> 2; case "BLUE" -> 3; default -> 0; };
        String rankTok = parts.length >= 3 && parts[1].equals("DRAW") ? "DRAW" + parts[2] : parts[1];
        int rank = switch (rankTok) {
            case "SKIP" -> 10; case "REVERSE" -> 11; case "DRAW2" -> 12;
            default -> { try { yield Math.clamp(Integer.parseInt(rankTok), 0, 9); } catch (NumberFormatException ignored) { yield 0; } }
        };
        return color * 13 + rank;
    }

    private static int solitaireCardIndex(String label) {
        if (label == null || label.isBlank()) return 0;
        Matcher sym = SOLITAIRE_SYMBOL.matcher(label);
        if (sym.find()) {
            int rank = switch (sym.group(1).toUpperCase(Locale.ROOT)) {
                case "A" -> 0; case "J" -> 10; case "Q" -> 11; case "K" -> 12;
                default -> Integer.parseInt(sym.group(1)) - 1;
            };
            int suit = switch (sym.group(2)) { case "♥" -> 0; case "♦" -> 1; case "♣" -> 2; default -> 3; };
            return suit * 13 + rank;
        }
        Matcher words = SOLITAIRE_WORDS.matcher(label);
        if (words.find()) {
            int rank = switch (words.group(1).toLowerCase(Locale.ROOT)) {
                case "ace" -> 0; case "jack" -> 10; case "queen" -> 11; case "king" -> 12;
                default -> Integer.parseInt(words.group(1)) - 1;
            };
            int suit = switch (words.group(2).toLowerCase(Locale.ROOT)) { case "hearts" -> 0; case "diamonds" -> 1; case "clubs" -> 2; default -> 3; };
            return suit * 13 + rank;
        }
        return 0;
    }

    /** Maps a Solitaire card label to SolitaireModule's foundation index (0=♣, 1=♦, 2=♠, 3=♥). */
    private static int solitaireFoundationSuit(String label) {
        if (label == null || label.isBlank()) return -1;
        if (label.contains("♣") || label.toLowerCase(Locale.ROOT).contains("clubs")) return 0;
        if (label.contains("♦") || label.toLowerCase(Locale.ROOT).contains("diamonds")) return 1;
        if (label.contains("♠") || label.toLowerCase(Locale.ROOT).contains("spades")) return 2;
        if (label.contains("♥") || label.toLowerCase(Locale.ROOT).contains("hearts")) return 3;
        return -1;
    }
}
