import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency JDK 21+ resource pack generator & synchronizer for GameCraft.
 * Generates the 64 custom emoji icon textures (`gamecraft:icons`), the 17 new Blackjack + generic
 * 3D models & textures, the 2D Blackjack Rhea sprite atlas (`0xE300`), Roulette furniture and wheel,
 * the Bedrock pack and Geyser mappings, and syncs assets + combined NOTICE across
 * all 8 Fabric and NeoForge mod modules.
 */
public final class SyncNewAssets {
    private static final int ICONS_BASE = 0xE700;
    private static final int BLACKJACK_2D_BASE = 0xE300;

    private static final List<String> ICON_NAMES = List.of(
            "trophy", "fire", "dice", "joker", "top_hat", "stopwatch", "hourglass", "warning",
            "lightning", "boom", "map", "coffee", "numbers", "gear", "robot", "globe",
            "police", "house", "lock", "unlock", "money_bag", "gamepad", "chat", "medal_gold",
            "medal_silver", "medal_bronze", "bank", "search", "flying_money", "cash", "handshake", "bell",
            "flag_white", "envelope", "check", "cross", "play", "skip", "download", "undo",
            "refresh", "infinity", "sparkle", "chip", "suit_heart", "suit_diamond", "suit_club", "suit_spade",
            "chess_w_king", "chess_w_queen", "chess_w_rook", "chess_w_bishop", "chess_w_knight",
            "chess_b_king", "chess_b_queen", "chess_b_rook", "chess_b_bishop", "chess_b_knight",
            "chess_pawn", "checker_disc", "star", "diamond_bullet", "arrow_left", "arrow_right"
    );

    private static final Map<Integer, String> NEW_MODELS = new LinkedHashMap<>();
    static {
        NEW_MODELS.put(918, "table-blackjack");
        NEW_MODELS.put(919, "table-generic");
        NEW_MODELS.put(928, "chair-blackjack");
        NEW_MODELS.put(929, "chair-generic");
        NEW_MODELS.put(1000, "blackjack-chip-10");
        NEW_MODELS.put(1001, "blackjack-chip-25");
        NEW_MODELS.put(1002, "blackjack-chip-50");
        NEW_MODELS.put(1003, "blackjack-chip-100");
        NEW_MODELS.put(1004, "blackjack-chip-250");
        NEW_MODELS.put(1005, "blackjack-shoe");
        NEW_MODELS.put(1010, "action-hit");
        NEW_MODELS.put(1011, "action-stand");
        NEW_MODELS.put(1012, "action-double");
        NEW_MODELS.put(1013, "action-split");
        NEW_MODELS.put(1014, "action-deal");
        NEW_MODELS.put(1015, "action-insurance");
        NEW_MODELS.put(1016, "action-surrender");
        NEW_MODELS.put(1020, "table-roulette");
        NEW_MODELS.put(1021, "chair-roulette");
        NEW_MODELS.put(1022, "roulette-wheel");
        NEW_MODELS.put(1023, "roulette-ball");
    }

    private static final Map<Character, String[]> FONT5X7 = new LinkedHashMap<>();
    static {
        FONT5X7.put('0', new String[]{"01110","10001","10011","10101","11001","10001","01110"});
        FONT5X7.put('1', new String[]{"00100","01100","00100","00100","00100","00100","01110"});
        FONT5X7.put('2', new String[]{"01110","10001","00001","00110","01000","10000","11111"});
        FONT5X7.put('3', new String[]{"11110","00001","00001","01110","00001","00001","11110"});
        FONT5X7.put('4', new String[]{"00010","00110","01010","10010","11111","00010","00010"});
        FONT5X7.put('5', new String[]{"11111","10000","10000","11110","00001","00001","11110"});
        FONT5X7.put('6', new String[]{"01110","10000","10000","11110","10001","10001","01110"});
        FONT5X7.put('7', new String[]{"11111","00001","00010","00100","01000","01000","01000"});
        FONT5X7.put('8', new String[]{"01110","10001","10001","01110","10001","10001","01110"});
        FONT5X7.put('9', new String[]{"01110","10001","10001","01111","00001","00001","01110"});
        FONT5X7.put('A', new String[]{"01110","10001","10001","11111","10001","10001","10001"});
        FONT5X7.put('B', new String[]{"11110","10001","10001","11110","10001","10001","11110"});
        FONT5X7.put('C', new String[]{"01111","10000","10000","10000","10000","10000","01111"});
        FONT5X7.put('D', new String[]{"11110","10001","10001","10001","10001","10001","11110"});
        FONT5X7.put('E', new String[]{"11111","10000","10000","11110","10000","10000","11111"});
        FONT5X7.put('F', new String[]{"11111","10000","10000","11110","10000","10000","10000"});
        FONT5X7.put('G', new String[]{"01111","10000","10000","10111","10001","10001","01111"});
        FONT5X7.put('H', new String[]{"10001","10001","10001","11111","10001","10001","10001"});
        FONT5X7.put('I', new String[]{"01110","00100","00100","00100","00100","00100","01110"});
        FONT5X7.put('J', new String[]{"00111","00010","00010","00010","10010","10010","01100"});
        FONT5X7.put('K', new String[]{"10001","10010","10100","11000","10100","10010","10001"});
        FONT5X7.put('L', new String[]{"10000","10000","10000","10000","10000","10000","11111"});
        FONT5X7.put('M', new String[]{"10001","11011","10101","10001","10001","10001","10001"});
        FONT5X7.put('N', new String[]{"10001","11001","10101","10011","10001","10001","10001"});
        FONT5X7.put('O', new String[]{"01110","10001","10001","10001","10001","10001","01110"});
        FONT5X7.put('P', new String[]{"11110","10001","10001","11110","10000","10000","10000"});
        FONT5X7.put('Q', new String[]{"01110","10001","10001","10001","10101","10010","01101"});
        FONT5X7.put('R', new String[]{"11110","10001","10001","11110","10100","10010","10001"});
        FONT5X7.put('S', new String[]{"01111","10000","10000","01110","00001","00001","11110"});
        FONT5X7.put('T', new String[]{"11111","00100","00100","00100","00100","00100","00100"});
        FONT5X7.put('U', new String[]{"10001","10001","10001","10001","10001","10001","01110"});
        FONT5X7.put('V', new String[]{"10001","10001","10001","10001","10001","01010","00100"});
        FONT5X7.put('W', new String[]{"10001","10001","10001","10101","10101","11011","10001"});
        FONT5X7.put('X', new String[]{"10001","01010","00100","00100","00100","01010","10001"});
        FONT5X7.put('Y', new String[]{"10001","01010","00100","00100","00100","00100","00100"});
        FONT5X7.put('Z', new String[]{"11111","00001","00010","00100","01000","10000","11111"});
        FONT5X7.put('$', new String[]{"00100","01111","10100","01110","00101","11110","00100"});
        FONT5X7.put('+', new String[]{"00000","00100","00100","11111","00100","00100","00000"});
        FONT5X7.put('-', new String[]{"00000","00000","00000","11111","00000","00000","00000"});
        FONT5X7.put('!', new String[]{"00100","00100","00100","00100","00100","00000","00100"});
        FONT5X7.put('?', new String[]{"01110","10001","00010","00100","00100","00000","00100"});
        FONT5X7.put(' ', new String[]{"00000","00000","00000","00000","00000","00000","00000"});
    }

    private static final Color OUTLINE = new Color(24, 24, 30, 255);
    private static final Color WHITE = new Color(255, 255, 255, 255);
    private static final Color CREAM = new Color(248, 244, 232, 255);
    private static final Color GOLD = new Color(255, 212, 59, 255);
    private static final Color GOLD_DARK = new Color(212, 148, 28, 255);
    private static final Color GOLD_LIGHT = new Color(255, 240, 150, 255);
    private static final Color SILVER = new Color(214, 222, 232, 255);
    private static final Color SILVER_DARK = new Color(134, 146, 162, 255);
    private static final Color BRONZE = new Color(214, 134, 72, 255);
    private static final Color BRONZE_DARK = new Color(146, 80, 36, 255);
    private static final Color RED = new Color(232, 62, 68, 255);
    private static final Color RED_DARK = new Color(156, 30, 38, 255);
    private static final Color ORANGE = new Color(255, 146, 43, 255);
    private static final Color GREEN = new Color(81, 207, 102, 255);
    private static final Color GREEN_DARK = new Color(38, 134, 62, 255);
    private static final Color BLUE = new Color(77, 171, 247, 255);
    private static final Color BLUE_DARK = new Color(38, 98, 182, 255);
    private static final Color CYAN = new Color(99, 230, 190, 255);
    private static final Color PURPLE = new Color(204, 93, 232, 255);
    private static final Color BROWN = new Color(142, 88, 48, 255);
    private static final Color BROWN_DARK = new Color(86, 50, 26, 255);
    private static final Color DARK = new Color(44, 48, 58, 255);
    private static final Color MID = new Color(104, 114, 128, 255);

    public static void main(String[] args) throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath();
        if (!Files.isDirectory(repoRoot.resolve("resource-packs"))) {
            throw new IllegalStateException("Run from GameCraft repo root: " + repoRoot);
        }
        Path rpRoot = repoRoot.resolve("resource-packs/src/main");
        Path javaDir = rpRoot.resolve("packs/java-modern");
        Path bedrockDir = rpRoot.resolve("packs/bedrock-compiled");
        Path geyserDir = rpRoot.resolve("packs/geyser-mappings");
        Path refChess = rpRoot.resolve("reference-assets/chess-2d");
        Path licensesDir = rpRoot.resolve("licenses");

        int iconCount = generateIconsFont(javaDir, refChess);
        generateNew3DAssets(javaDir);
        TreeMap<Integer, String> allModels = updatePaperRangeDispatch(javaDir);
        generateBlackjack2DAtlas(javaDir);
        updateBedrockAndGeyser(javaDir, bedrockDir, geyserDir, licensesDir, allModels);
        int syncedMods = syncModResources(repoRoot, javaDir, licensesDir);

        System.out.println("SyncNewAssets complete: models=" + allModels.size()
                + ", customIcons=" + iconCount
                + ", syncedMods=" + syncedMods);
    }

    private static int generateIconsFont(Path javaDir, Path refChess) throws IOException {
        Path iconsDir = javaDir.resolve("assets/gamecraft/textures/icons");
        Files.createDirectories(iconsDir);
        StringBuilder json = new StringBuilder("{\n  \"providers\": [\n");
        for (int i = 0; i < ICON_NAMES.size(); i++) {
            String name = ICON_NAMES.get(i);
            BufferedImage img = renderIcon(name, refChess);
            ImageIO.write(img, "PNG", iconsDir.resolve(name + ".png").toFile());
            String hex = String.format("\\u%04X", ICONS_BASE + i);
            json.append("    {\n")
                    .append("      \"type\": \"bitmap\",\n")
                    .append("      \"file\": \"gamecraft:icons/").append(name).append(".png\",\n")
                    .append("      \"ascent\": 8,\n")
                    .append("      \"height\": 9,\n")
                    .append("      \"chars\": [\n        \"").append(hex).append("\"\n      ]\n")
                    .append("    }").append(i + 1 < ICON_NAMES.size() ? ",\n" : "\n");
        }
        json.append("  ]\n}\n");
        Path fontPath = javaDir.resolve("assets/gamecraft/font/icons.json");
        Files.createDirectories(fontPath.getParent());
        Files.writeString(fontPath, json.toString(), StandardCharsets.UTF_8);
        return ICON_NAMES.size();
    }

    private static BufferedImage newImg(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    }

    private static BufferedImage addOutline(BufferedImage src, Color outline) {
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage out = newImg(w, h);
        int outRgb = outline.getRGB();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                if (((argb >>> 24) & 0xFF) > 0) {
                    out.setRGB(x, y, argb);
                    continue;
                }
                int[][] dirs = {{-1,0},{1,0},{0,-1},{0,1}};
                for (int[] d : dirs) {
                    int nx = x + d[0], ny = y + d[1];
                    if (nx >= 0 && nx < w && ny >= 0 && ny < h && (((src.getRGB(nx, ny) >>> 24) & 0xFF) > 120)) {
                        out.setRGB(x, y, outRgb);
                        break;
                    }
                }
            }
        }
        return out;
    }

    private static BufferedImage drawGrid(String[] rows, Map<Character, Color> palette, boolean outline) {
        BufferedImage im = newImg(16, 16);
        for (int y = 0; y < Math.min(16, rows.length); y++) {
            String row = rows[y];
            for (int x = 0; x < Math.min(16, row.length()); x++) {
                Color c = palette.get(row.charAt(x));
                if (c != null) im.setRGB(x, y, c.getRGB());
            }
        }
        return outline ? addOutline(im, OUTLINE) : im;
    }

    private static BufferedImage chessSprite(Path refDir, String file, boolean white, String kind) {
        Path ref = refDir.resolve(file);
        if (Files.isRegularFile(ref)) {
            try {
                BufferedImage src = ImageIO.read(ref.toFile());
                if (src != null) {
                    int[] bb = alphaBbox(src);
                    BufferedImage cropped = src.getSubimage(bb[0], bb[1], bb[2] - bb[0] + 1, bb[3] - bb[1] + 1);
                    double scale = Math.min(14.0 / cropped.getWidth(), 14.0 / cropped.getHeight());
                    int nw = Math.max(1, (int) Math.round(cropped.getWidth() * scale));
                    int nh = Math.max(1, (int) Math.round(cropped.getHeight() * scale));
                    BufferedImage out = newImg(16, 16);
                    Graphics2D g = out.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.drawImage(cropped, (16 - nw) / 2, (16 - nh) / 2, nw, nh, null);
                    g.dispose();
                    return addOutline(out, white ? OUTLINE : new Color(230, 232, 240, 210));
                }
            } catch (IOException ignored) { }
        }
        BufferedImage im = newImg(16, 16);
        Graphics2D g = im.createGraphics();
        g.setColor(white ? CREAM : DARK);
        g.fillRect(4, 12, 8, 3);
        g.fillRect(5, 6, 6, 6);
        g.setColor(white ? GOLD : SILVER);
        switch (kind) {
            case "king" -> { g.fillRect(7, 1, 2, 5); g.fillRect(5, 2, 6, 2); }
            case "queen" -> g.fillPolygon(new int[]{4,5,7,8,10,11,11}, new int[]{6,2,5,2,5,2,6}, 7);
            case "rook" -> { g.setColor(white ? CREAM : DARK); g.fillRect(4, 2, 8, 4); }
            case "bishop" -> { g.setColor(white ? CREAM : DARK); g.fillOval(5, 2, 6, 6); }
            case "knight" -> { g.setColor(white ? CREAM : DARK); g.fillPolygon(new int[]{4,11,11,8,4,4,7}, new int[]{11,11,5,2,4,6,6}, 7); }
            default -> { g.setColor(white ? CREAM : DARK); g.fillOval(5, 3, 6, 6); }
        }
        g.dispose();
        return addOutline(im, white ? OUTLINE : new Color(220, 224, 234, 220));
    }

    private static int[] alphaBbox(BufferedImage img) {
        int minX = img.getWidth(), minY = img.getHeight(), maxX = 0, maxY = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (((img.getRGB(x, y) >>> 24) & 0xFF) > 0) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (minX > maxX) return new int[]{0, 0, img.getWidth() - 1, img.getHeight() - 1};
        return new int[]{minX, minY, maxX, maxY};
    }

    private static BufferedImage renderIcon(String name, Path refDir) {
        BufferedImage im = newImg(16, 16);
        Graphics2D g = im.createGraphics();
        switch (name) {
            case "trophy" -> { g.dispose(); return drawGrid(new String[]{
                    "................","...YYYYYYYYYY...","..YLLYYYYYYDDY..",".Y.YLLYYYYDDY.Y.",
                    ".Y.YLLYYYYDDY.Y.","..YYLYYYYYDDYY..","....YYYYYDDY....",".....YYYDDY.....",
                    "......YYDY......","......YYDY......",".....YYYYYY.....","....BBBBBBBB....",
                    "...BBBBBBBBBB...","...BBBBBBBBBB...","................","................"
            }, Map.of('Y', GOLD, 'L', GOLD_LIGHT, 'D', GOLD_DARK, 'B', BROWN), true); }
            case "fire" -> { g.dispose(); return drawGrid(new String[]{
                    "................",".......R........","......RRO.......",".....RROOR......",
                    "....RROOORR.....","...RROOYOORR....","...ROOYYYOOR....","..RROYYLYOORR...",
                    "..ROYYLLYYOOR...","..ROYYLLYYOOR...","..RROYYYYOORR...","...RROOYOORR....",
                    "....RRROORR.....",".....RRRRR......","................","................"
            }, Map.of('R', RED, 'O', ORANGE, 'Y', GOLD, 'L', GOLD_LIGHT), true); }
            case "dice" -> {
                g.setColor(CREAM); g.fillRoundRect(2, 2, 12, 12, 3, 3);
                g.setColor(OUTLINE); g.drawRoundRect(2, 2, 11, 11, 3, 3);
                g.setColor(SILVER); g.fillRect(3, 12, 10, 1);
                int[][] pips = {{5,5},{10,5},{7,7},{5,10},{10,10}};
                for (int[] p : pips) { g.setColor(p[0]==7 ? RED : DARK); g.fillRect(p[0], p[1], 2, 2); }
                g.dispose(); return im;
            }
            case "joker" -> {
                g.setColor(CREAM); g.fillRoundRect(3, 1, 10, 14, 3, 3);
                g.setColor(OUTLINE); g.drawRoundRect(3, 1, 9, 13, 3, 3);
                g.setColor(RED); g.fillRect(5, 3, 6, 10);
                g.setColor(GOLD); g.fillOval(6, 5, 4, 6);
                g.setColor(BLUE); g.fillRect(7, 7, 1, 1);
                g.setColor(GREEN); g.fillRect(8, 8, 1, 1);
                g.dispose(); return im;
            }
            case "top_hat" -> { g.dispose(); return drawGrid(new String[]{
                    "................","................","....DDDDDDDD....","....DMMDDDDD....",
                    "....DMMDDDDD....","....DMMDDDDD....","....DMMDDDDD....","....DMMDDDDD....",
                    "....RRRRRRRR....","....RRRRRRRR....",".DDDDDDDDDDDDDD.",".DDDDDDDDDDDDDD.",
                    "................","................","................","................"
            }, Map.of('D', DARK, 'M', MID, 'R', RED), true); }
            case "stopwatch" -> {
                g.setColor(GOLD); g.fillRect(6, 1, 4, 2);
                g.setColor(SILVER_DARK); g.fillRect(7, 3, 2, 1);
                g.setColor(SILVER); g.fillOval(2, 3, 12, 12);
                g.setColor(OUTLINE); g.drawOval(2, 3, 11, 11);
                g.setColor(CREAM); g.fillOval(4, 5, 8, 8);
                g.setColor(RED); g.drawLine(7, 8, 7, 5);
                g.setColor(DARK); g.drawLine(7, 8, 10, 8);
                g.dispose(); return im;
            }
            case "hourglass" -> { g.dispose(); return drawGrid(new String[]{
                    "................","...BBBBBBBBBB...","....CCCCCCCC....","....CYYYYYYC....",
                    ".....CYYYYC.....","......CYYC......",".......CY.......",".......CY.......",
                    "......CYYC......",".....C.YY.C.....","....C.YYYY.C....","....CYYYYYYC....",
                    "...BBBBBBBBBB...","................","................","................"
            }, Map.of('B', BROWN, 'C', BLUE, 'Y', GOLD), true); }
            case "warning" -> {
                g.setColor(GOLD); g.fillPolygon(new int[]{7,14,1}, new int[]{2,13,13}, 3);
                g.setColor(OUTLINE); g.drawPolygon(new int[]{7,14,1}, new int[]{2,13,13}, 3);
                g.setColor(DARK); g.fillRect(7, 6, 2, 4); g.fillRect(7, 11, 2, 2);
                g.dispose(); return im;
            }
            case "lightning" -> { g.dispose(); return drawGrid(new String[]{
                    "................","........YYY.....",".......YLLY.....","......YLLY......",
                    ".....YLLY.......","....YLLYYYYY....","....YYYYYLLY....","........YLY.....",
                    ".......YLY......","......YLY.......",".....YLY........","....YLY.........",
                    "....YY..........","................","................","................"
            }, Map.of('Y', GOLD, 'L', GOLD_LIGHT), true); }
            case "boom" -> {
                int[] xs = {7,9,14,11,14,9,7,5,1,4,1,6};
                int[] ys = {1,5,4,8,12,11,14,11,12,8,4,5};
                g.setColor(ORANGE); g.fillPolygon(xs, ys, 12);
                g.setColor(RED_DARK); g.drawPolygon(xs, ys, 12);
                g.setColor(GOLD_LIGHT); g.fillOval(5, 5, 6, 6);
                g.dispose(); return im;
            }
            case "map" -> {
                g.setColor(CREAM); g.fillRect(2, 2, 12, 12);
                g.setColor(GREEN); g.fillRect(4, 4, 4, 5);
                g.setColor(BLUE); g.fillRect(8, 6, 4, 6);
                g.setColor(GOLD); g.fillRect(5, 9, 3, 3);
                g.setColor(BROWN); g.drawLine(6, 2, 6, 13); g.drawLine(10, 2, 10, 13);
                g.setColor(BROWN_DARK); g.drawRect(2, 2, 11, 11);
                g.dispose(); return im;
            }
            case "coffee" -> {
                g.setColor(SILVER); g.drawLine(5, 2, 5, 4); g.drawLine(8, 1, 8, 4);
                g.setColor(CREAM); g.fillRoundRect(3, 6, 9, 8, 3, 3);
                g.setColor(BROWN); g.fillRect(4, 7, 7, 2);
                g.setColor(CREAM); g.drawArc(10, 7, 4, 4, -90, 180);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "numbers" -> {
                g.setColor(BLUE_DARK); g.fillRoundRect(1, 1, 14, 14, 3, 3);
                g.setColor(OUTLINE); g.drawRoundRect(1, 1, 13, 13, 3, 3);
                g.setColor(BLUE); g.fillRect(3, 3, 4, 4);
                g.setColor(CYAN); g.fillRect(9, 3, 4, 4);
                g.setColor(GOLD); g.fillRect(3, 9, 4, 4);
                g.setColor(GREEN); g.fillRect(9, 9, 4, 4);
                g.dispose(); return im;
            }
            case "gear" -> {
                g.setColor(SILVER);
                int[][] teeth = {{7,2},{7,13},{2,7},{13,7},{3,3},{12,3},{3,12},{12,12}};
                for (int[] t : teeth) g.fillRect(t[0]-1, t[1]-1, 3, 3);
                g.fillOval(3, 3, 10, 10);
                g.dispose();
                BufferedImage outlined = addOutline(im, OUTLINE);
                for (int y = 6; y <= 9; y++) for (int x = 6; x <= 9; x++) outlined.setRGB(x, y, 0);
                return outlined;
            }
            case "robot" -> {
                g.setColor(GOLD); g.fillRect(7, 1, 2, 3);
                g.setColor(SILVER); g.fillRoundRect(2, 4, 12, 10, 3, 3);
                g.setColor(OUTLINE); g.drawRoundRect(2, 4, 11, 9, 3, 3);
                g.setColor(CYAN); g.fillRect(4, 6, 3, 3); g.fillRect(9, 6, 3, 3);
                g.setColor(DARK); g.fillRect(5, 10, 6, 2);
                g.dispose(); return im;
            }
            case "globe" -> {
                g.setColor(BLUE); g.fillOval(2, 2, 12, 12);
                g.setColor(GREEN); g.fillRect(4, 4, 4, 4); g.fillRect(9, 5, 3, 4); g.fillRect(6, 9, 4, 3);
                g.setColor(OUTLINE); g.drawOval(2, 2, 11, 11);
                g.dispose(); return im;
            }
            case "police" -> {
                g.setColor(RED); g.fillRect(6, 3, 2, 2);
                g.setColor(BLUE); g.fillRect(8, 3, 2, 2);
                g.setColor(CREAM); g.fillRect(3, 5, 10, 4);
                g.setColor(DARK); g.fillRect(2, 8, 12, 4);
                g.setColor(BLUE); g.fillRect(4, 6, 8, 2);
                g.setColor(OUTLINE); g.fillRect(3, 11, 3, 3); g.fillRect(10, 11, 3, 3);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "house" -> {
                g.setColor(RED); g.fillPolygon(new int[]{7,14,1}, new int[]{2,7,7}, 3);
                g.setColor(CREAM); g.fillRect(3, 7, 10, 7);
                g.setColor(BROWN); g.fillRect(6, 9, 4, 5);
                g.setColor(OUTLINE); g.drawPolygon(new int[]{7,14,1}, new int[]{2,7,7}, 3); g.drawRect(3, 7, 9, 6);
                g.dispose(); return im;
            }
            case "lock", "unlock" -> {
                g.setColor(SILVER); g.setStroke(new BasicStroke(2f));
                if (name.equals("lock")) g.drawArc(4, 2, 7, 7, 0, 180);
                else g.drawArc(6, 1, 7, 7, 0, 180);
                g.setColor(GOLD); g.fillRoundRect(3, 7, 10, 8, 3, 3);
                g.setColor(DARK); g.fillRect(7, 9, 2, 4);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "money_bag" -> {
                g.setColor(GOLD_DARK); g.fillRect(5, 2, 6, 3);
                g.setColor(RED); g.fillRect(6, 4, 4, 2);
                g.setColor(GOLD); g.fillOval(2, 5, 12, 10);
                g.setColor(GREEN_DARK); g.fillRect(7, 7, 2, 6); g.fillRect(6, 8, 4, 2); g.fillRect(6, 10, 4, 2);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "gamepad" -> {
                g.setColor(DARK); g.fillRoundRect(1, 5, 14, 8, 4, 4);
                g.setColor(OUTLINE); g.drawRoundRect(1, 5, 13, 7, 4, 4);
                g.setColor(CREAM); g.fillRect(3, 8, 4, 2); g.fillRect(4, 7, 2, 4);
                g.setColor(RED); g.fillRect(11, 7, 1, 1);
                g.setColor(BLUE); g.fillRect(12, 8, 1, 1);
                g.setColor(GOLD); g.fillRect(10, 8, 1, 1);
                g.setColor(GREEN); g.fillRect(11, 9, 1, 1);
                g.dispose(); return im;
            }
            case "chat" -> {
                g.setColor(CREAM); g.fillRoundRect(2, 2, 12, 10, 4, 4);
                g.fillPolygon(new int[]{4,4,8}, new int[]{11,14,11}, 3);
                g.setColor(OUTLINE); g.drawRoundRect(2, 2, 11, 9, 4, 4);
                g.setColor(BLUE); g.fillRect(5, 6, 2, 2); g.fillRect(7, 6, 2, 2); g.fillRect(9, 6, 2, 2);
                g.dispose(); return im;
            }
            case "medal_gold", "medal_silver", "medal_bronze" -> {
                Color col = name.equals("medal_gold") ? GOLD : (name.equals("medal_silver") ? SILVER : BRONZE);
                Color dk = name.equals("medal_gold") ? GOLD_DARK : (name.equals("medal_silver") ? SILVER_DARK : BRONZE_DARK);
                g.setColor(RED); g.fillPolygon(new int[]{4,7,8,5}, new int[]{1,1,6,6}, 4);
                g.setColor(BLUE); g.fillPolygon(new int[]{11,8,7,10}, new int[]{1,1,6,6}, 4);
                g.setColor(col); g.fillOval(3, 5, 10, 10);
                g.setColor(dk); g.fillOval(5, 7, 6, 6);
                g.setColor(WHITE); g.fillRect(7, 8, 2, 4);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "bank" -> {
                g.setColor(SILVER); g.fillPolygon(new int[]{7,14,1}, new int[]{2,5,5}, 3);
                g.setColor(CREAM); for (int cx : new int[]{3,6,9,11}) g.fillRect(cx, 6, 2, 6);
                g.setColor(SILVER_DARK); g.fillRect(2, 12, 12, 3);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "search" -> {
                g.setColor(BLUE); g.fillOval(2, 2, 9, 9);
                g.setColor(CYAN); g.fillOval(4, 4, 5, 5);
                g.setColor(SILVER); g.setStroke(new BasicStroke(2f)); g.drawOval(2, 2, 8, 8);
                g.setColor(BROWN); g.drawLine(10, 10, 13, 13);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "flying_money" -> {
                g.setColor(CREAM);
                g.fillPolygon(new int[]{1,4,4}, new int[]{5,3,8}, 3);
                g.fillPolygon(new int[]{14,11,11}, new int[]{5,3,8}, 3);
                g.setColor(GREEN); g.fillRect(3, 5, 10, 7);
                g.setColor(GREEN_DARK); g.drawRect(3, 5, 9, 6);
                g.setColor(GOLD); g.fillOval(6, 6, 4, 5);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "cash" -> {
                g.setColor(GREEN); g.fillRoundRect(1, 4, 14, 9, 2, 2);
                g.setColor(GREEN_DARK); g.fillRect(3, 6, 10, 5);
                g.setColor(GOLD); g.fillOval(6, 6, 4, 5);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "handshake" -> {
                g.setColor(GOLD); g.fillRect(1, 6, 6, 5);
                g.setColor(ORANGE); g.fillRect(9, 6, 6, 5);
                g.setColor(GOLD_LIGHT); g.fillRect(5, 5, 6, 7);
                g.setColor(BROWN); g.drawLine(5, 8, 10, 8);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "bell" -> {
                g.setColor(GOLD); g.fillPolygon(new int[]{7,11,13,2,4}, new int[]{2,5,11,11,5}, 5);
                g.setColor(GOLD_DARK); g.fillRect(6, 12, 4, 2);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "flag_white" -> {
                g.setColor(BROWN); g.fillRect(3, 2, 2, 13);
                g.setColor(CREAM); g.fillRect(5, 2, 9, 7);
                g.setColor(SILVER_DARK); g.drawRect(5, 2, 8, 6);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "envelope" -> {
                g.setColor(CREAM); g.fillRoundRect(1, 3, 14, 10, 2, 2);
                g.setColor(OUTLINE); g.drawRoundRect(1, 3, 13, 9, 2, 2);
                g.setColor(GOLD_DARK); g.drawLine(2, 4, 7, 8); g.drawLine(13, 4, 8, 8);
                g.dispose(); return im;
            }
            case "check" -> { g.dispose(); return drawGrid(new String[]{
                    "................","................","............GG..","...........GGG..",
                    "..........GGG...",".........GGG....","..GG....GGG.....","..GGG..GGG......",
                    "...GGGGGG.......","....GGGG........",".....GG.........","................",
                    "................","................","................","................"
            }, Map.of('G', GREEN), true); }
            case "cross" -> { g.dispose(); return drawGrid(new String[]{
                    "................","................","..RR........RR..","..RRR......RRR..",
                    "...RRR....RRR...","....RRR..RRR....",".....RRRRRR.....","......RRRR......",
                    ".....RRRRRR.....","....RRR..RRR....","...RRR....RRR...","..RRR......RRR..",
                    "..RR........RR..","................","................","................"
            }, Map.of('R', RED), true); }
            case "play" -> {
                g.setColor(GREEN); g.fillPolygon(new int[]{4,13,4}, new int[]{2,7,13}, 3);
                g.setColor(OUTLINE); g.drawPolygon(new int[]{4,13,4}, new int[]{2,7,13}, 3);
                g.dispose(); return im;
            }
            case "skip" -> {
                g.setColor(GOLD); g.fillPolygon(new int[]{2,9,2}, new int[]{3,7,12}, 3);
                g.fillRect(10, 3, 3, 10);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "download" -> {
                g.setColor(CYAN); g.fillRect(6, 2, 4, 7); g.fillPolygon(new int[]{3,12,7}, new int[]{8,8,13}, 3);
                g.setColor(BLUE); g.fillRect(3, 13, 10, 2);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "undo" -> {
                g.setColor(ORANGE); g.fillPolygon(new int[]{2,6,6}, new int[]{6,2,10}, 3);
                g.fillRect(6, 5, 6, 3); g.fillRect(10, 7, 3, 6); g.fillRect(6, 11, 6, 3);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "refresh" -> {
                g.setColor(CYAN); g.setStroke(new BasicStroke(2f)); g.drawArc(2, 2, 11, 11, 30, 290);
                g.fillPolygon(new int[]{10,14,13}, new int[]{2,2,6}, 3);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "infinity" -> {
                g.setColor(CYAN); g.setStroke(new BasicStroke(2f)); g.drawOval(1, 4, 7, 7);
                g.setColor(BLUE); g.drawOval(7, 4, 7, 7);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "sparkle" -> { g.dispose(); return drawGrid(new String[]{
                    "................",".......Y........",".......Y........","......YLY.......",
                    "......YLY.......",".....YLLLY......","...YYLLLLLYY....",".YYLLLLWLLLLYY..",
                    "...YYLLLLLYY....",".....YLLLY......","......YLY.......","......YLY.......",
                    ".......Y........",".......Y........","................","................"
            }, Map.of('Y', GOLD, 'L', GOLD_LIGHT, 'W', WHITE), true); }
            case "chip" -> {
                g.setColor(RED); g.fillOval(1, 1, 14, 14);
                g.setColor(OUTLINE); g.drawOval(1, 1, 13, 13);
                g.setColor(WHITE);
                for (int[] p : new int[][]{{7,2},{7,13},{2,7},{13,7}}) g.fillRect(p[0], p[1], 2, 2);
                g.setColor(GOLD); g.fillOval(4, 4, 8, 8);
                g.setColor(CREAM); g.drawOval(4, 4, 7, 7);
                g.dispose(); return im;
            }
            case "suit_heart" -> {
                g.setColor(RED); g.fillOval(2, 3, 7, 7); g.fillOval(7, 3, 7, 7);
                g.fillPolygon(new int[]{2,13,7}, new int[]{7,7,13}, 3);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "suit_diamond" -> {
                g.setColor(RED); g.fillPolygon(new int[]{7,13,7,2}, new int[]{2,7,13,7}, 4);
                g.dispose(); return addOutline(im, OUTLINE);
            }
            case "suit_club" -> {
                g.setColor(DARK); g.fillOval(5, 2, 6, 6); g.fillOval(2, 6, 6, 6); g.fillOval(8, 6, 6, 6);
                g.fillPolygon(new int[]{7,8,10,5}, new int[]{8,8,13,13}, 4);
                g.dispose(); return addOutline(im, new Color(235, 238, 245, 230));
            }
            case "suit_spade" -> {
                g.setColor(DARK); g.fillPolygon(new int[]{7,13,2}, new int[]{2,8,8}, 3);
                g.fillOval(2, 6, 7, 6); g.fillOval(7, 6, 7, 6);
                g.fillPolygon(new int[]{7,8,10,5}, new int[]{9,9,13,13}, 4);
                g.dispose(); return addOutline(im, new Color(235, 238, 245, 230));
            }
            case "chess_w_king" -> { g.dispose(); return chessSprite(refDir, "chess-white-king.png", true, "king"); }
            case "chess_w_queen" -> { g.dispose(); return chessSprite(refDir, "chess-white-queen.png", true, "queen"); }
            case "chess_w_rook" -> { g.dispose(); return chessSprite(refDir, "chess-white-rook.png", true, "rook"); }
            case "chess_w_bishop" -> { g.dispose(); return chessSprite(refDir, "chess-white-bishop.png", true, "bishop"); }
            case "chess_w_knight" -> { g.dispose(); return chessSprite(refDir, "chess-white-knight.png", true, "knight"); }
            case "chess_b_king" -> { g.dispose(); return chessSprite(refDir, "chess-black-king.png", false, "king"); }
            case "chess_b_queen" -> { g.dispose(); return chessSprite(refDir, "chess-black-queen.png", false, "queen"); }
            case "chess_b_rook" -> { g.dispose(); return chessSprite(refDir, "chess-black-rook.png", false, "rook"); }
            case "chess_b_bishop" -> { g.dispose(); return chessSprite(refDir, "chess-black-bishop.png", false, "bishop"); }
            case "chess_b_knight" -> { g.dispose(); return chessSprite(refDir, "chess-black-knight.png", false, "knight"); }
            case "chess_pawn" -> { g.dispose(); return chessSprite(refDir, "chess-white-pawn.png", true, "pawn"); }
            case "checker_disc" -> {
                g.setColor(RED); g.fillOval(2, 3, 12, 10);
                g.setColor(OUTLINE); g.drawOval(2, 3, 11, 9);
                g.setColor(GOLD); g.drawOval(4, 5, 7, 5);
                g.dispose(); return im;
            }
            case "star" -> {
                g.setColor(WHITE);
                g.fillPolygon(new int[]{7,9,14,10,11,7,3,4,1,6}, new int[]{1,5,6,9,14,11,14,9,6,5}, 10);
                g.dispose(); return im;
            }
            case "diamond_bullet" -> {
                g.setColor(WHITE); g.fillPolygon(new int[]{7,12,7,2}, new int[]{3,8,13,8}, 4);
                g.dispose(); return im;
            }
            case "arrow_left" -> {
                g.setColor(WHITE); g.fillPolygon(new int[]{2,7,7}, new int[]{7,3,12}, 3); g.fillRect(7, 6, 7, 4);
                g.dispose(); return im;
            }
            case "arrow_right" -> {
                g.setColor(WHITE); g.fillPolygon(new int[]{13,8,8}, new int[]{7,3,12}, 3); g.fillRect(2, 6, 7, 4);
                g.dispose(); return im;
            }
            default -> throw new IllegalArgumentException("Unknown icon: " + name);
        }
    }

    private static void drawPixelText(Graphics2D g, String text, double cx, double cy, int scale, Color fg, Color shadow) {
        String up = text.toUpperCase();
        int totalW = up.length() * 6 * scale - scale;
        double startX = cx - totalW / 2.0;
        double startY = cy - 3.5 * scale;
        for (int idx = 0; idx < up.length(); idx++) {
            String[] pat = FONT5X7.get(up.charAt(idx));
            if (pat == null) continue;
            double gx = startX + idx * 6 * scale;
            for (int r = 0; r < pat.length; r++) {
                String row = pat[r];
                for (int c = 0; c < row.length(); c++) {
                    if (row.charAt(c) != '1') continue;
                    int x0 = (int) Math.round(gx + c * scale);
                    int y0 = (int) Math.round(startY + r * scale);
                    if (shadow != null) {
                        g.setColor(shadow);
                        g.fillRect(x0 + Math.max(1, scale / 2), y0 + Math.max(1, scale / 2), scale, scale);
                    }
                    g.setColor(fg);
                    g.fillRect(x0, y0, scale, scale);
                }
            }
        }
    }

    private static void generateNew3DAssets(Path javaDir) throws IOException {
        Path texDir = javaDir.resolve("assets/gamecraft/textures/item");
        Path itemsDir = javaDir.resolve("assets/gamecraft/items");
        Path modelsDir = javaDir.resolve("assets/gamecraft/models/item");
        Files.createDirectories(texDir);
        Files.createDirectories(itemsDir);
        Files.createDirectories(modelsDir);

        Path rouletteTextures = javaDir.getParent().getParent().resolve("reference-assets/roulette");
        for (String name : NEW_MODELS.values()) {
            Path texture = texDir.resolve(name + ".png");
            Path reference = rouletteTextures.resolve(name + ".png");
            if (name.contains("roulette")) {
                Files.copy(reference, texture, StandardCopyOption.REPLACE_EXISTING);
            } else {
                ImageIO.write(renderNewItemTexture(name), "PNG", texture.toFile());
            }
            Files.writeString(itemsDir.resolve(name + ".json"),
                    "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"gamecraft:item/" + name + "\"}}\n",
                    StandardCharsets.UTF_8);
            Files.writeString(modelsDir.resolve(name + ".json"), build3DModelJson(name) + "\n", StandardCharsets.UTF_8);
        }
    }

    private static BufferedImage renderNewItemTexture(String name) {
        BufferedImage im = newImg(128, 128);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        if (name.equals("table-blackjack")) {
            g.setColor(new Color(88, 52, 28)); g.fillRect(0, 0, 128, 128);
            g.setColor(new Color(18, 92, 54)); g.fillRoundRect(10, 10, 108, 108, 14, 14);
            g.setColor(new Color(224, 184, 62)); g.setStroke(new BasicStroke(3f));
            g.drawRoundRect(14, 14, 100, 100, 10, 10);
            g.drawArc(22, 16, 84, 72, 180, 180);
            drawPixelText(g, "21", 64, 52, 4, new Color(245, 218, 112), new Color(12, 48, 28));
            drawPixelText(g, "PAYS 3:2", 64, 96, 2, new Color(240, 212, 120), null);
        } else if (name.equals("table-generic")) {
            g.setColor(new Color(102, 68, 38)); g.fillRect(0, 0, 128, 128);
            g.setColor(new Color(44, 98, 72)); g.fillRoundRect(14, 14, 100, 100, 10, 10);
            g.setColor(new Color(204, 174, 110)); g.setStroke(new BasicStroke(3f));
            g.drawRoundRect(16, 16, 96, 96, 8, 8);
            g.setColor(new Color(62, 126, 94)); g.drawLine(64, 22, 64, 106); g.drawLine(22, 64, 106, 64);
        } else if (name.equals("chair-blackjack")) {
            g.setColor(new Color(20, 96, 56)); g.fillRect(0, 0, 128, 128);
            g.setColor(new Color(230, 188, 66)); g.setStroke(new BasicStroke(4f));
            g.drawRect(8, 8, 112, 112);
            for (int[] p : new int[][]{{18,18},{110,18},{18,110},{110,110}}) {
                g.fillOval(p[0]-5, p[1]-5, 10, 10);
            }
        } else if (name.equals("chair-generic")) {
            g.setColor(new Color(74, 82, 96)); g.fillRect(0, 0, 128, 128);
            g.setColor(new Color(148, 158, 174)); g.setStroke(new BasicStroke(4f));
            g.drawRect(10, 10, 108, 108);
        } else if (name.startsWith("blackjack-chip-")) {
            String denom = name.substring("blackjack-chip-".length());
            Color base = switch (denom) {
                case "10" -> new Color(46, 118, 216);
                case "25" -> new Color(38, 164, 72);
                case "50" -> new Color(212, 52, 52);
                case "100" -> new Color(42, 46, 58);
                default -> new Color(152, 58, 208);
            };
            g.setColor(base); g.fillOval(8, 8, 112, 112);
            g.setColor(WHITE); g.setStroke(new BasicStroke(7f)); g.drawOval(10, 10, 108, 108);
            g.setColor(GOLD); g.setStroke(new BasicStroke(3f)); g.drawOval(24, 24, 80, 80);
            drawPixelText(g, "$" + denom, 64, 64, denom.length() >= 3 ? 3 : 4, WHITE, OUTLINE);
        } else if (name.equals("blackjack-shoe")) {
            g.setColor(new Color(32, 34, 42)); g.fillRoundRect(16, 20, 96, 88, 12, 12);
            g.setColor(new Color(224, 184, 66)); g.setStroke(new BasicStroke(4f));
            g.drawRoundRect(16, 20, 96, 88, 12, 12);
            g.setColor(new Color(196, 46, 54)); g.fillRoundRect(28, 34, 72, 60, 8, 8);
            drawPixelText(g, "SHOE", 64, 64, 3, CREAM, OUTLINE);
        } else if (name.startsWith("action-")) {
            String act = name.substring("action-".length());
            Color bg = switch (act) {
                case "hit" -> new Color(38, 168, 76);
                case "stand" -> new Color(206, 52, 52);
                case "double" -> new Color(222, 168, 32);
                case "split" -> new Color(46, 118, 220);
                case "deal" -> new Color(34, 156, 92);
                case "insurance" -> new Color(34, 152, 166);
                default -> new Color(96, 104, 118);
            };
            String lbl = switch (act) {
                case "hit" -> "HIT";
                case "stand" -> "STAND";
                case "double" -> "2X";
                case "split" -> "SPLIT";
                case "deal" -> "DEAL";
                case "insurance" -> "INS";
                default -> "FOLD";
            };
            g.setColor(bg); g.fillRoundRect(10, 26, 108, 76, 16, 16);
            g.setColor(WHITE); g.setStroke(new BasicStroke(5f)); g.drawRoundRect(12, 28, 104, 72, 14, 14);
            drawPixelText(g, lbl, 64, 64, lbl.length() >= 5 ? 3 : 4, WHITE, OUTLINE);
        }
        g.dispose();
        return im;
    }

    private static String build3DModelJson(String name) {
        if (name.startsWith("table-")) {
            return "{\"textures\":{\"particle\":\"gamecraft:item/" + name + "\",\"piece\":\"gamecraft:item/" + name
                    + "\",\"board\":\"gamecraft:item/" + name + "\",\"side\":\"gamecraft:item/table-wood\"},"
                    + "\"elements\":[{\"from\":[0,0,0],\"to\":[16,8,16],\"faces\":{"
                    + "\"north\":{\"texture\":\"#side\",\"uv\":[0,0,16,16]},\"south\":{\"texture\":\"#side\",\"uv\":[0,0,16,16]},"
                    + "\"east\":{\"texture\":\"#side\",\"uv\":[0,0,16,16]},\"west\":{\"texture\":\"#side\",\"uv\":[0,0,16,16]},"
                    + "\"down\":{\"texture\":\"#side\",\"uv\":[0,0,16,16]},\"up\":{\"texture\":\"#board\",\"uv\":[0,0,16,16]}}}],"
                    + "\"display\":{\"gui\":{\"rotation\":[30,225,0],\"translation\":[0,1.5,0],\"scale\":[0.58,0.58,0.58]},"
                    + "\"ground\":{\"rotation\":[0,0,0],\"translation\":[0,2,0],\"scale\":[0.5,0.5,0.5]},"
                    + "\"fixed\":{\"rotation\":[0,0,0],\"translation\":[0,0,0],\"scale\":[1,1,1]}}}";
        }
        if (name.startsWith("chair-")) {
            return "{\"textures\":{\"particle\":\"gamecraft:item/" + name + "\",\"piece\":\"gamecraft:item/" + name
                    + "\",\"wood\":\"gamecraft:item/table-wood\"},\"elements\":["
                    + boxJson(2, 7.5, 2, 14, 10.5, 14, "#wood", "#piece") + ","
                    + boxJson(2.5, 10.5, 11.5, 13.5, 16, 14, "#piece", "#piece") + ","
                    + boxJson(2.5, 0, 2.5, 4.8, 7.5, 4.8, "#wood", "#wood") + ","
                    + boxJson(11.2, 0, 2.5, 13.5, 7.5, 4.8, "#wood", "#wood") + ","
                    + boxJson(2.5, 0, 11.2, 4.8, 7.5, 13.5, "#wood", "#wood") + ","
                    + boxJson(11.2, 0, 11.2, 13.5, 7.5, 13.5, "#wood", "#wood") + "],"
                    + "\"display\":{\"gui\":{\"rotation\":[30,225,0],\"translation\":[0,0,0],\"scale\":[0.62,0.62,0.62]},"
                    + "\"fixed\":{\"rotation\":[0,0,0],\"translation\":[0,0,0],\"scale\":[1,1,1]}}}";
        }
        if (name.startsWith("blackjack-chip-")) {
            return "{\"textures\":{\"particle\":\"gamecraft:item/" + name + "\",\"piece\":\"gamecraft:item/" + name
                    + "\"},\"elements\":["
                    + boxJson(4, 0, 4, 12, 2.2, 12, "#piece", "#piece") + ","
                    + boxJson(4.2, 2.2, 4.2, 11.8, 4.4, 11.8, "#piece", "#piece") + "],"
                    + "\"display\":{\"gui\":{\"rotation\":[30,225,0],\"translation\":[0,2,0],\"scale\":[0.85,0.85,0.85]},"
                    + "\"fixed\":{\"rotation\":[0,0,0],\"translation\":[0,0,0],\"scale\":[1,1,1]}}}";
        }
        if (name.equals("blackjack-shoe")) {
            return "{\"textures\":{\"particle\":\"gamecraft:item/blackjack-shoe\",\"piece\":\"gamecraft:item/blackjack-shoe\"},"
                    + "\"elements\":[" + boxJson(3, 0, 2, 13, 6.5, 14, "#piece", "#piece") + "],"
                    + "\"display\":{\"gui\":{\"rotation\":[30,225,0],\"translation\":[0,1,0],\"scale\":[0.7,0.7,0.7]},"
                    + "\"fixed\":{\"rotation\":[0,0,0],\"translation\":[0,0,0],\"scale\":[1,1,1]}}}";
        }
        if (name.startsWith("roulette-")) {
            boolean wheel = name.equals("roulette-wheel");
            String elements = wheel
                    ? boxJson(0, 0, 0, 16, 1.6, 16, "#wood", "#piece")
                    : boxJson(2, 1, 2, 14, 13, 14, "#piece", "#piece");
            return "{\"textures\":{\"particle\":\"gamecraft:item/" + name + "\",\"piece\":\"gamecraft:item/" + name
                    + "\",\"wood\":\"gamecraft:item/table-wood\"},\"elements\":[" + elements + "],"
                    + "\"display\":{\"gui\":{\"rotation\":[90,0,0],\"scale\":[0.92,0.92,0.92]}}}";
        }
        // Action buttons (raised tabletop placards)
        return "{\"textures\":{\"particle\":\"gamecraft:item/" + name + "\",\"piece\":\"gamecraft:item/" + name
                + "\"},\"elements\":[" + boxJson(1.5, 0, 3.5, 14.5, 2.5, 12.5, "#piece", "#piece") + "],"
                + "\"display\":{\"gui\":{\"rotation\":[35,0,0],\"translation\":[0,1,0],\"scale\":[0.75,0.75,0.75]},"
                + "\"fixed\":{\"rotation\":[0,0,0],\"translation\":[0,0,0],\"scale\":[1,1,1]}}}";
    }

    private static String boxJson(double x1, double y1, double z1, double x2, double y2, double z2, String side, String top) {
        return "{\"from\":[" + x1 + "," + y1 + "," + z1 + "],\"to\":[" + x2 + "," + y2 + "," + z2 + "],\"faces\":{"
                + "\"north\":{\"texture\":\"" + side + "\",\"uv\":[0,0,16,16]},"
                + "\"south\":{\"texture\":\"" + side + "\",\"uv\":[0,0,16,16]},"
                + "\"east\":{\"texture\":\"" + side + "\",\"uv\":[0,0,16,16]},"
                + "\"west\":{\"texture\":\"" + side + "\",\"uv\":[0,0,16,16]},"
                + "\"down\":{\"texture\":\"" + side + "\",\"uv\":[0,0,16,16]},"
                + "\"up\":{\"texture\":\"" + top + "\",\"uv\":[0,0,16,16]}}}";
    }

    private static TreeMap<Integer, String> updatePaperRangeDispatch(Path javaDir) throws IOException {
        Path paperJson = javaDir.resolve("assets/minecraft/items/paper.json");
        String existing = Files.readString(paperJson, StandardCharsets.UTF_8);
        TreeMap<Integer, String> all = new TreeMap<>();
        Pattern p = Pattern.compile("\"threshold\"\\s*:\\s*(\\d+).*?\"model\"\\s*:\\s*\"gamecraft:item/([^\"]+)\"", Pattern.DOTALL);
        Matcher m = p.matcher(existing);
        while (m.find()) {
            all.put(Integer.parseInt(m.group(1)), m.group(2));
        }
        all.putAll(NEW_MODELS);

        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"model\": {\n    \"type\": \"minecraft:range_dispatch\",\n")
                .append("    \"property\": \"minecraft:custom_model_data\",\n    \"index\": 0,\n    \"entries\": [\n");
        int idx = 0;
        for (Map.Entry<Integer, String> e : all.entrySet()) {
            sb.append("      {\n        \"threshold\": ").append(e.getKey()).append(",\n")
                    .append("        \"model\": {\n          \"type\": \"minecraft:model\",\n")
                    .append("          \"model\": \"gamecraft:item/").append(e.getValue()).append("\"\n        }\n      }")
                    .append(++idx < all.size() ? ",\n" : "\n");
        }
        sb.append("    ],\n    \"fallback\": {\n      \"type\": \"minecraft:model\",\n      \"model\": \"minecraft:item/paper\"\n    }\n  }\n}\n");
        Files.writeString(paperJson, sb.toString(), StandardCharsets.UTF_8);
        return all;
    }

    private static void generateBlackjack2DAtlas(Path javaDir) throws IOException {
        final int CW = 80, CH = 108, STRIPS = 3, STRIP_H = CH / STRIPS, COLS = 8;
        List<BufferedImage> sprites = new ArrayList<>();

        // 0: emerald casino felt card slot
        BufferedImage felt = newImg(CW, CH);
        Graphics2D fg = felt.createGraphics();
        fg.setColor(new Color(18, 72, 44, 215)); fg.fillRect(0, 0, CW, CH);
        fg.setColor(new Color(212, 175, 55, 220)); fg.setStroke(new BasicStroke(3f));
        fg.drawRoundRect(4, 4, CW - 9, CH - 9, 12, 12);
        fg.dispose();
        sprites.add(felt);

        // 1..7: HIT, STAY, 2X, SPLIT, DEAL, INS, FOLD
        Object[][] actions = {
                {new Color(38,168,76), new Color(180,255,200), "HIT", 3},
                {new Color(206,52,52), new Color(255,210,210), "STAY", 2},
                {new Color(222,168,32), new Color(255,245,190), "2X", 4},
                {new Color(46,118,220), new Color(200,232,255), "SPLT", 2},
                {new Color(34,156,92), new Color(255,226,112), "DEAL", 2},
                {new Color(34,152,166), new Color(200,250,255), "INS", 3},
                {new Color(96,104,118), new Color(220,226,236), "FOLD", 2}
        };
        for (Object[] a : actions) {
            BufferedImage b = newImg(CW, CH);
            Graphics2D g = b.createGraphics();
            g.setColor((Color) a[0]); g.fillRoundRect(4, 16, CW - 8, CH - 32, 16, 16);
            g.setColor((Color) a[1]); g.setStroke(new BasicStroke(4f)); g.drawRoundRect(4, 16, CW - 9, CH - 33, 16, 16);
            drawPixelText(g, (String) a[2], CW / 2.0, CH / 2.0, (int) a[3], WHITE, new Color(20, 24, 30, 200));
            g.dispose();
            sprites.add(b);
        }

        // 8..12: betting chips $10, $25, $50, $100, $250
        Object[][] chips = {
                {new Color(46,118,216), "$10", 3},
                {new Color(38,164,72), "$25", 3},
                {new Color(212,52,52), "$50", 3},
                {new Color(42,46,58), "$100", 2},
                {new Color(152,58,208), "$250", 2}
        };
        for (Object[] c : chips) {
            BufferedImage ci = newImg(CW, CH);
            Graphics2D g = ci.createGraphics();
            g.setColor((Color) c[0]); g.fillOval(6, 20, CW - 12, CH - 40);
            g.setColor(WHITE); g.setStroke(new BasicStroke(5f)); g.drawOval(6, 20, CW - 13, CH - 41);
            g.setColor(new Color(245, 212, 92, 235)); g.setStroke(new BasicStroke(3f)); g.drawOval(14, 28, CW - 29, CH - 57);
            drawPixelText(g, (String) c[1], CW / 2.0, CH / 2.0, (int) c[2], WHITE, new Color(18, 20, 26, 220));
            g.dispose();
            sprites.add(ci);
        }

        // 13: REBET pad
        BufferedImage rb = newImg(CW, CH);
        Graphics2D rg = rb.createGraphics();
        rg.setColor(new Color(128, 66, 196)); rg.fillRoundRect(4, 16, CW - 8, CH - 32, 16, 16);
        rg.setColor(new Color(255, 222, 108)); rg.setStroke(new BasicStroke(4f)); rg.drawRoundRect(4, 16, CW - 9, CH - 33, 16, 16);
        drawPixelText(rg, "SAME", CW / 2.0, CH / 2.0, 2, WHITE, new Color(24, 18, 36, 200));
        rg.dispose();
        sprites.add(rb);

        // Slice into 3 strips per sprite and pack into grid PNG atlas
        List<Integer> cps = new ArrayList<>();
        List<BufferedImage> tiles = new ArrayList<>();
        for (int i = 0; i < sprites.size(); i++) {
            BufferedImage sp = sprites.get(i);
            for (int s = 0; s < STRIPS; s++) {
                BufferedImage crop = newImg(CW, STRIP_H);
                Graphics2D cg = crop.createGraphics();
                cg.drawImage(sp, 0, 0, CW, STRIP_H, 0, s * STRIP_H, CW, (s + 1) * STRIP_H, null);
                cg.dispose();
                boolean rightOpaque = false;
                for (int py = 0; py < STRIP_H; py++) {
                    if (((crop.getRGB(CW - 1, py) >>> 24) & 0xFF) != 0) { rightOpaque = true; break; }
                }
                if (!rightOpaque) crop.setRGB(CW - 1, 0, 0x01000000);
                cps.add(BLACKJACK_2D_BASE + i * STRIPS + s);
                tiles.add(crop);
            }
        }
        int rows = (tiles.size() + COLS - 1) / COLS;
        BufferedImage atlas = newImg(COLS * CW, rows * STRIP_H);
        Graphics2D ag = atlas.createGraphics();
        List<String> charRows = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            StringBuilder rowStr = new StringBuilder();
            for (int c = 0; c < COLS; c++) {
                int i = r * COLS + c;
                if (i < tiles.size()) {
                    ag.drawImage(tiles.get(i), c * CW, r * STRIP_H, null);
                    rowStr.append(String.format("\\u%04X", cps.get(i)));
                } else {
                    rowStr.append("\\u0000");
                }
            }
            charRows.add(rowStr.toString());
        }
        ag.dispose();

        Path atlasPath = javaDir.resolve("assets/gamecraft/textures/board2d/blackjack.png");
        Files.createDirectories(atlasPath.getParent());
        ImageIO.write(atlas, "PNG", atlasPath.toFile());

        // Idempotently insert blackjack.png provider into board2d.json
        Path board2dPath = javaDir.resolve("assets/gamecraft/font/board2d.json");
        String board2d = Files.readString(board2dPath, StandardCharsets.UTF_8);
        StringBuilder provider = new StringBuilder();
        provider.append("    {\n")
                .append("      \"type\": \"bitmap\",\n")
                .append("      \"file\": \"gamecraft:board2d/blackjack.png\",\n")
                .append("      \"ascent\": 7,\n")
                .append("      \"height\": 9,\n")
                .append("      \"chars\": [\n");
        for (int r = 0; r < charRows.size(); r++) {
            provider.append("        \"").append(charRows.get(r)).append("\"")
                    .append(r + 1 < charRows.size() ? ",\n" : "\n");
        }
        provider.append("      ]\n    }");

        if (board2d.contains("\"gamecraft:board2d/blackjack.png\"")) {
            board2d = board2d.replaceAll("\\s*\\{[^{}]*\"gamecraft:board2d/blackjack\\.png\"[^{}]*\\}", "\n" + Matcher.quoteReplacement(provider.toString()));
        } else {
            int lastBracket = board2d.lastIndexOf(']');
            board2d = board2d.substring(0, lastBracket).stripTrailing() + ",\n" + provider + "\n  ]\n}\n";
        }
        Files.writeString(board2dPath, board2d, StandardCharsets.UTF_8);
    }

    private static void updateBedrockAndGeyser(Path javaDir, Path bedrockDir, Path geyserDir, Path licensesDir,
                                               TreeMap<Integer, String> allModels) throws IOException {
        Path javaTexDir = javaDir.resolve("assets/gamecraft/textures/item");
        Path bedItemsDir = bedrockDir.resolve("textures/items");
        Files.createDirectories(bedItemsDir);
        Files.createDirectories(bedrockDir.resolve("texts"));
        Files.createDirectories(bedrockDir.resolve("LICENSES"));
        Files.createDirectories(geyserDir);

        // Copy licenses into bedrock pack
        for (String notice : List.of("WannaPlayChess-MIT.txt", "BetterChat-Twemoji-NOTICE.md", "Twemoji-CC-BY-4.0.txt")) {
            Path src = licensesDir.resolve(notice);
            if (Files.isRegularFile(src)) {
                Files.copy(src, bedrockDir.resolve("LICENSES").resolve(notice), StandardCopyOption.REPLACE_EXISTING);
            }
        }

        // Bump the pack version when adding textures so Bedrock refreshes its cache.
        String manifest = """
                {
                  "format_version": 2,
                  "header": {
                    "name": "GameCraft All-In-One (Bedrock/Geyser)",
                    "description": "GameCraft tabletop textures, custom items, and UI icons for GeyserMC",
                    "uuid": "0fe9e1f9-cb0f-4a78-8e94-5a2450a4c18a",
                    "version": [1, 2, 1],
                    "min_engine_version": [1, 21, 0]
                  },
                  "modules": [
                    {
                      "type": "resources",
                      "uuid": "d7fd0dc8-8d42-49c5-b18a-d9e6c16779c4",
                      "version": [1, 2, 1]
                    }
                  ],
                  "metadata": {
                    "authors": ["TIS199"],
                    "license": "MIT"
                  }
                }
                """;
        Files.writeString(bedrockDir.resolve("manifest.json"), manifest, StandardCharsets.UTF_8);

        StringBuilder itemTexJson = new StringBuilder("{\n  \"resource_pack_name\": \"gamecraft\",\n  \"texture_name\": \"atlas.items\",\n  \"texture_data\": {\n");
        StringBuilder lang = new StringBuilder();
        StringBuilder geyser = new StringBuilder("{\n  \"format_version\": 2,\n  \"items\": {\n    \"minecraft:paper\": [\n");

        int idx = 0;
        for (Map.Entry<Integer, String> entry : allModels.entrySet()) {
            int cmd = entry.getKey();
            String name = entry.getValue();
            String slug = name.replace('-', '_');
            String key = "gamecraft_" + slug;
            String display = titleCase(name);

            // Generate/update Bedrock item PNG (preserve portrait aspect ratio for UNO/Solitaire cards!)
            Path srcPng = javaTexDir.resolve(name + ".png");
            Path dstPng = bedItemsDir.resolve(key + ".png");
            if (Files.isRegularFile(srcPng) && (NEW_MODELS.containsKey(cmd)
                    || name.startsWith("uno-card-") || name.equals("uno-draw-pile")
                    || name.startsWith("solitaire-card-") || name.equals("solitaire-deck")
                    || !Files.isRegularFile(dstPng))) {
                BufferedImage src = ImageIO.read(srcPng.toFile());
                if (src != null) {
                    boolean portraitCard = name.startsWith("uno-card-") || name.equals("uno-draw-pile")
                            || name.startsWith("solitaire-card-") || name.equals("solitaire-deck");
                    BufferedImage out = newImg(128, 128);
                    Graphics2D g = out.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    if (portraitCard) {
                        int[] bb = alphaBbox(src);
                        BufferedImage crop = src.getSubimage(bb[0], bb[1], bb[2] - bb[0] + 1, bb[3] - bb[1] + 1);
                        double scale = Math.min(90.0 / crop.getWidth(), 124.0 / crop.getHeight());
                        int nw = Math.max(1, (int) Math.round(crop.getWidth() * scale));
                        int nh = Math.max(1, (int) Math.round(crop.getHeight() * scale));
                        g.drawImage(crop, (128 - nw) / 2, (128 - nh) / 2, nw, nh, null);
                    } else {
                        g.drawImage(src, 0, 0, 128, 128, null);
                    }
                    g.dispose();
                    ImageIO.write(out, "PNG", dstPng.toFile());
                }
            }

            boolean more = ++idx < allModels.size();
            itemTexJson.append("    \"").append(key).append("\": {\n      \"textures\": \"textures/items/")
                    .append(key).append("\"\n    }").append(more ? ",\n" : "\n");
            lang.append("item.gamecraft:").append(slug).append(".name=").append(display).append('\n');

            // Geyser v2 JSON item mapping schema
            geyser.append("      {\n")
                    .append("        \"type\": \"definition\",\n")
                    .append("        \"name\": \"").append(slug).append("\",\n")
                    .append("        \"bedrock_identifier\": \"gamecraft:").append(slug).append("\",\n")
                    .append("        \"custom_model_data\": ").append(cmd).append(",\n")
                    .append("        \"display_name\": \"").append(display).append("\",\n")
                    .append("        \"bedrock_options\": {\n")
                    .append("          \"icon\": \"").append(key).append("\",\n")
                    .append("          \"allow_offhand\": false\n")
                    .append("        }\n")
                    .append("      }").append(more ? ",\n" : "\n");
        }
        itemTexJson.append("  }\n}\n");
        geyser.append("    ]\n  }\n}\n");

        Files.writeString(bedrockDir.resolve("textures/item_texture.json"), itemTexJson.toString(), StandardCharsets.UTF_8);
        Files.writeString(bedrockDir.resolve("texts/en_US.lang"), lang.toString(), StandardCharsets.UTF_8);
        Files.writeString(geyserDir.resolve("gamecraft-mappings.json"), geyser.toString(), StandardCharsets.UTF_8);
    }

    private static int syncModResources(Path repoRoot, Path javaDir, Path licensesDir) throws IOException {
        List<Path> modDirs = List.of(
                repoRoot.resolve("client-mods/fabric-1.21.11/src/main/resources"),
                repoRoot.resolve("client-mods/fabric-26.1.2/src/main/resources"),
                repoRoot.resolve("client-mods/fabric-26.2/src/main/resources"),
                repoRoot.resolve("client-mods/fabric-26.3/src/main/resources"),
                repoRoot.resolve("neoforge-mods/neoforge-1.21.11/src/main/resources"),
                repoRoot.resolve("neoforge-mods/neoforge-26.1.2/src/main/resources"),
                repoRoot.resolve("neoforge-mods/neoforge-26.2/src/main/resources"),
                repoRoot.resolve("neoforge-mods/neoforge-26.3/src/main/resources")
        );

        StringBuilder notice = new StringBuilder();
        Path chessMit = licensesDir.resolve("WannaPlayChess-MIT.txt");
        Path twemoji = licensesDir.resolve("BetterChat-Twemoji-NOTICE.md");
        if (Files.isRegularFile(chessMit)) notice.append(Files.readString(chessMit, StandardCharsets.UTF_8)).append("\n\n");
        if (Files.isRegularFile(twemoji)) notice.append(Files.readString(twemoji, StandardCharsets.UTF_8)).append('\n');

        Path srcAssets = javaDir.resolve("assets");
        int count = 0;
        for (Path modRes : modDirs) {
            if (!Files.isDirectory(modRes)) continue;
            copyTree(srcAssets, modRes.resolve("assets"));
            if (!notice.isEmpty()) {
                Path metaInf = modRes.resolve("META-INF");
                Files.createDirectories(metaInf);
                Files.writeString(metaInf.resolve("NOTICE"), notice.toString(), StandardCharsets.UTF_8);
            }
            count++;
        }
        return count;
    }

    private static void copyTree(Path src, Path dst) throws IOException {
        try (var stream = Files.walk(src)) {
            stream.forEach(p -> {
                try {
                    Path target = dst.resolve(src.relativize(p));
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(target);
                    } else {
                        Files.createDirectories(target.getParent());
                        Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    private static String titleCase(String kebab) {
        String[] parts = kebab.split("-");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        return sb.toString();
    }
}
