package io.github.tis199.gamecraft.neoforge.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.tis199.gamecraft.neoforge.client.GameCraftNeoForgeClient;
import io.github.tis199.gamecraft.neoforge.client.model.FurnitureState;
import io.github.tis199.gamecraft.neoforge.client.model.GameOption;
import io.github.tis199.gamecraft.neoforge.client.model.GameSceneState;
import io.github.tis199.gamecraft.mod.board2d.RouletteBoard;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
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
 * Renders GameCraft 3D furniture and game pieces in direct 1:1 world meters over physical server blocks.
 * All 8 games sit on a 3.0m x 3.0m tabletop (playable felt [-1.3125m, +1.3125m]) with uniform XYZ scaling.
 */
public final class GameBoardRenderer {
    private static final Pattern BOARD_ROW = Pattern.compile("\\|([^|]+)\\|");
    private static final Pattern SQUARE = Pattern.compile("(?i)([a-h][1-8])");
    private static final Pattern HEX = Pattern.compile("(-?\\d+),(-?\\d+)");
    private static final Pattern SOLITAIRE_COL = Pattern.compile("Col\\s+(\\d+):\\s*hidden=(\\d+)\\s*\\|\\s*(.*)");
    private static final Pattern SOLITAIRE_SYMBOL = Pattern.compile("(?i)(10|[2-9]|[ajqk])\\s*([♥♦♣♠])");
    private static final Pattern SOLITAIRE_WORDS = Pattern.compile("(?i)(ace|[2-9]|10|jack|queen|king)\\s+(?:of\\s+)?(hearts|diamonds|clubs|spades)");
    private static final Pattern LUDO_DICE = Pattern.compile("(?:Dice|Last):\\s*([1-6])");
    private static final Pattern MONOPOLY_DICE = Pattern.compile("Dice:\\s*([1-6])\\+([1-6])");
    private static final Pattern BJ_BRACKET_CARDS = Pattern.compile("\\[([^\\]]+)\\]");
    private static final Pattern BJ_BET = Pattern.compile("Bet\\s+\\$(\\d+)");
    private static final Set<String> KNOWN_TABLE_GAMES = Set.of(
            "chess", "checkers", "ludo", "chinese-checkers", "monopoly", "uno", "solitaire", "sudoku", "blackjack", "roulette");

    // Shared world-meter constants matching resource-packs/scripts/generate_java_packs.py 1:1
    public static final double TABLE_SIZE = 3.0;
    public static final double INNER_BORDER_LIMIT = 1.3125;
    private static final double CHESS_CELL = 0.26;
    private static final double CHECKERS_CELL = 0.28;
    private static final double HEX_SPACING = 0.095;
    private static final double LUDO_CELL = 0.16;
    private static final double LUDO_START = -1.20;
    private static final double MONOPOLY_OUTER = 1.24;
    private static final double MONOPOLY_INNER = 0.88;
    private static final double MONOPOLY_CORNER = 1.06;
    private static final double MONOPOLY_STEP = 1.76 / 9.0;
    private static final double SUDOKU_CELL = 0.22;
    private static final double SUDOKU_START_X = -0.99;
    private static final double SUDOKU_START_Z = -1.16;

    private static final int[][] LUDO_TRACK = buildLudoTrack();
    private static final RouletteBoard.WheelAnimation ROULETTE_WHEEL = new RouletteBoard.WheelAnimation();
    private static final Map<String, Motion> MOTIONS = new HashMap<>();
    private static final Map<UUID, Set<String>> ACTIVE_VISUALS = new HashMap<>();

    private GameBoardRenderer() { }

    public static double halfWidth(String game) { return TABLE_SIZE / 2.0; }
    public static double halfDepth(String game) { return TABLE_SIZE / 2.0; }

    public static void clearSession(UUID sessionId) {
        ROULETTE_WHEEL.clear(sessionId);
        ACTIVE_VISUALS.remove(sessionId);
        String prefix = sessionId + "/";
        MOTIONS.keySet().removeIf(key -> key.startsWith(prefix));
    }

    public static void clearAll() {
        ROULETTE_WHEEL.clearAll();
        MOTIONS.clear();
        ACTIVE_VISUALS.clear();
    }

    public static void render(RenderLevelStageEvent.AfterEntities context) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;
        PoseStack matrices = context.getPoseStack() != null ? context.getPoseStack() : new PoseStack();
        SubmitNodeCollector collector = client.gameRenderer.getSubmitNodeStorage();
        if (collector == null) return;
        Vec3 camera = context.getLevelRenderState().cameraRenderState.pos;
        long now = System.currentTimeMillis();
        String worldKey = client.level.dimension().identifier().toString();
        boolean renderedAny = false;

        for (FurnitureState furniture : GameCraftNeoForgeClient.furniture()) {
            if (!furniture.world().equals(worldKey)) continue;
            double dx = furniture.x() - camera.x;
            double dy = furniture.y() - camera.y;
            double dz = furniture.z() - camera.z;
            if (dx * dx + dy * dy + dz * dz > 64 * 64) continue;
            if (furniture.type().equals("table")) {
                if (!hasActiveScene(furniture)) {
                    renderTable(context, furniture, camera);
                    renderedAny = true;
                }
            } else if (furniture.type().equals("chair")) {
                renderChair(context, furniture, camera);
                renderedAny = true;
            }
        }
        for (GameSceneState scene : GameCraftNeoForgeClient.scenes()) {
            if (!scene.world().equals(worldKey)) continue;
            double dx = scene.x() - camera.x;
            double dy = scene.y() - camera.y;
            double dz = scene.z() - camera.z;
            if (dx * dx + dy * dy + dz * dz > 64 * 64) continue;
            List<Visual> visuals = buildScene(scene);
            Set<String> active = new HashSet<>();
            for (Visual visual : visuals) {
                String key = scene.sessionId() + "/" + visual.key();
                active.add(key);
                Motion motion = visual.key().equals("roulette-ball")
                        ? new Motion(visual.x(), visual.y(), visual.z(), visual.x(), visual.y(), visual.z(), now)
                        : motion(key, visual.x(), visual.y(), visual.z(), now);
                double progress = Math.min(1, Math.max(0, (now - motion.startedAt()) / 220.0));
                double eased = progress * progress * (3 - 2 * progress);
                double x = Mth.lerp(eased, motion.fromX(), motion.toX());
                double y = Mth.lerp(eased, motion.fromY(), motion.toY());
                double z = Mth.lerp(eased, motion.fromZ(), motion.toZ());
                renderModel(client, context, matrices, visual.model(),
                        x - camera.x, y - camera.y, z - camera.z,
                        visual.scaleX(), visual.scaleY(), visual.scaleZ(), visual.yaw());
                renderedAny = true;
            }
            Set<String> previous = ACTIVE_VISUALS.put(scene.sessionId(), active);
            if (previous != null) previous.stream().filter(key -> !active.contains(key)).forEach(MOTIONS::remove);
        }
        if (renderedAny) {
            client.gameRenderer.getFeatureRenderDispatcher().renderAllFeatures();
            client.renderBuffers().bufferSource().endBatch();
        }
    }

    private static Motion motion(String key, double x, double y, double z, long now) {
        Motion previous = MOTIONS.get(key);
        if (previous == null) {
            Motion initial = new Motion(x, y, z, x, y, z, now);
            MOTIONS.put(key, initial);
            return initial;
        }
        if (Math.abs(previous.toX() - x) + Math.abs(previous.toY() - y) + Math.abs(previous.toZ() - z) > 0.015) {
            double progress = Math.min(1, Math.max(0, (now - previous.startedAt()) / 220.0));
            double eased = progress * progress * (3 - 2 * progress);
            double currentX = Mth.lerp(eased, previous.fromX(), previous.toX());
            double currentY = Mth.lerp(eased, previous.fromY(), previous.toY());
            double currentZ = Mth.lerp(eased, previous.fromZ(), previous.toZ());
            previous = new Motion(currentX, currentY, currentZ, x, y, z, now);
            MOTIONS.put(key, previous);
        }
        return previous;
    }

    private static void renderModel(Minecraft client, RenderLevelStageEvent.AfterEntities context, PoseStack matrices,
                                    String name, double x, double y, double z,
                                    float sx, float sy, float sz, float yaw) {
        Identifier id = Identifier.fromNamespaceAndPath("gamecraft", name);
        matrices.pushPose();
        matrices.translate(x, y, z);
        matrices.mulPose(Axis.YP.rotation(yaw));
        matrices.scale(sx, sy, sz);
        // ItemStackRenderState applies ItemTransform.NO_TRANSFORM which translates (-0.5, -0.5, -0.5).
        // Translating +0.5 on Y centers X/Z at (x, z) and seats model base Y=0 cleanly at y.
        matrices.translate(0.0, 0.5, 0.0);
        ItemStack carrier = new ItemStack(Items.PAPER);
        carrier.set(DataComponents.ITEM_MODEL, id);
        ItemStackRenderState state = new ItemStackRenderState();
        client.getItemModelResolver().updateForTopItem(state, carrier, ItemDisplayContext.FIXED,
                client.level, null, 0);
        state.submit(matrices, client.gameRenderer.getSubmitNodeStorage(), 0x00F000F0, OverlayTexture.NO_OVERLAY, 0);
        matrices.popPose();
    }

    private static boolean hasActiveScene(FurnitureState furniture) {
        return GameCraftNeoForgeClient.scenes().stream().anyMatch(scene -> scene.game().equals(furniture.game())
                && scene.world().equals(furniture.world())
                && Math.abs(scene.y() - furniture.y()) < 1.5
                && Math.hypot(scene.x() - furniture.x(), scene.z() - furniture.z()) < 1.0);
    }

    private static String tableModelFor(String game, String explicitModel) {
        if (explicitModel != null && !explicitModel.isBlank() && explicitModel.matches("[a-z0-9_-]+")) {
            return explicitModel;
        }
        String g = game == null ? "" : game.toLowerCase(Locale.ROOT);
        return KNOWN_TABLE_GAMES.contains(g) ? "table-" + g : "table-generic";
    }

    private static String chairModelFor(String game, String explicitModel) {
        if (explicitModel != null && !explicitModel.isBlank() && explicitModel.matches("[a-z0-9_-]+")) {
            return explicitModel;
        }
        String g = game == null ? "" : game.toLowerCase(Locale.ROOT);
        return KNOWN_TABLE_GAMES.contains(g) ? "chair-" + g : "chair-generic";
    }

    private static void renderTable(RenderLevelStageEvent.AfterEntities context, FurnitureState table, Vec3 camera) {
        Minecraft client = Minecraft.getInstance();
        PoseStack matrices = context.getPoseStack() != null ? context.getPoseStack() : new PoseStack();
        float width = table.width();
        float depth = table.depth();
        double x = table.x() - camera.x;
        double y = table.y() - camera.y;
        double z = table.z() - camera.z;
        // Encases the server's [y-0.50 .. y] SPRUCE_SLAB across [y-0.508 .. y+0.004] with zero z-fighting.
        renderModel(client, context, matrices, tableModelFor(table.game(), table.model()),
                x, y - 0.508, z, width + 0.016f, 1.024f, depth + 0.016f, 0);
        for (int dx : new int[]{-1, 1}) {
            for (int dz : new int[]{-1, 1}) {
                renderModel(client, context, matrices, "table-leg",
                        x + dx * (width / 2.0 - 0.22), y - 1.0, z + dz * (depth / 2.0 - 0.22),
                        0.24f, 0.50f, 0.24f, 0);
            }
        }
    }

    private static void renderChair(RenderLevelStageEvent.AfterEntities context, FurnitureState chair, Vec3 camera) {
        Minecraft client = Minecraft.getInstance();
        float modelYaw = (float) Math.toRadians(180.0 - chair.yaw());
        renderModel(client, context, context.getPoseStack() != null ? context.getPoseStack() : new PoseStack(),
                chairModelFor(chairGame(chair), chair.model()), chair.x() + 0.5 - camera.x,
                chair.y() + 0.002 - camera.y, chair.z() + 0.5 - camera.z,
                0.92f, 0.96f, 0.92f, modelYaw);
    }

    private static String chairGame(FurnitureState chair) {
        if (!chair.game().isBlank()) return chair.game();
        return GameCraftNeoForgeClient.furniture().stream().filter(item -> item.type().equals("table")
                        && item.world().equals(chair.world()))
                .min(Comparator.comparingDouble(item -> Math.hypot(item.x() - chair.x(), item.z() - chair.z())))
                .map(FurnitureState::game).orElse("chess");
    }

    public static List<Visual> buildScene(GameSceneState scene) {
        List<Visual> out = new ArrayList<>();
        float width = (float) TABLE_SIZE;
        float depth = (float) TABLE_SIZE;
        double topY = scene.y() + 0.008;
        float tableYaw = ("chess".equals(scene.game()) && scene.flipped()) ? (float) Math.PI : 0.0f;
        out.add(new Visual("table", tableModelFor(scene.game(), ""), scene.x(),
                scene.y() - 0.508, scene.z(),
                width + 0.016f, 1.024f, depth + 0.016f, tableYaw));
        for (int dx : new int[]{-1, 1}) {
            for (int dz : new int[]{-1, 1}) {
                out.add(new Visual("table-leg-" + dx + "-" + dz, "table-leg",
                        scene.x() + dx * (width / 2.0 - 0.22), scene.y() - 1.0,
                        scene.z() + dz * (depth / 2.0 - 0.22), 0.24f, 0.50f, 0.24f, 0));
            }
        }

        GameOption status = scene.options().stream()
                .filter(option -> option.id().equals("status") || option.id().equals("board"))
                .findFirst().orElse(null);
        switch (scene.game()) {
            case "chess" -> addChess(scene, status, out, topY);
            case "checkers" -> addCheckers(scene, status, out, topY);
            case "chinese-checkers" -> addChinese(scene, status, out, topY);
            case "ludo" -> addLudo(scene, status, out, topY);
            case "monopoly" -> addMonopoly(scene, status, out, topY);
            case "uno" -> addUno(scene, status, out, topY);
            case "solitaire" -> addSolitaire(scene, status, out, topY);
            case "sudoku" -> addSudoku(scene, out, topY);
            case "blackjack" -> addBlackjack(scene, status, out, topY);
            case "roulette" -> {
                for (RouletteBoard.Piece piece : RouletteBoard.pieces(scene.sessionId(), rouletteOptions(scene), ROULETTE_WHEEL,
                        System.currentTimeMillis())) {
                    out.add(new Visual(piece.key(), piece.model(), scene.x() + piece.x(), topY + piece.y(),
                            scene.z() + piece.z(), piece.scaleX(), piece.scaleY(), piece.scaleZ(), piece.yaw()));
                }
            }
            default -> addGeneric(scene, out, topY);
        }
        return out;
    }

    private static void addChess(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        if (status == null) return;
        boolean flip = scene.flipped();
        double startX = scene.x() - 4.0 * CHESS_CELL;
        double startZ = scene.z() - 4.0 * CHESS_CELL;
        int rank = 7;
        for (String line : status.description()) {
            Matcher matcher = BOARD_ROW.matcher(line);
            if (!matcher.find()) continue;
            String cells = matcher.group(1).replaceAll("\\s", "");
            if (cells.length() != 8 || rank < 0) continue;
            for (int file = 0; file < 8; file++) {
                String model = chessModel(cells.charAt(file));
                if (model == null) continue;
                int dispFile = flip ? 7 - file : file;
                int dispRank = flip ? 7 - rank : rank;
                float yaw = (model.startsWith("chess-black-") ^ flip) ? (float) Math.PI : 0.0f;
                out.add(new Visual("piece-" + (char) ('a' + file) + (rank + 1), model,
                        startX + (dispFile + 0.5) * CHESS_CELL, y, startZ + (7 - dispRank + 0.5) * CHESS_CELL,
                        0.23f, 0.23f, 0.23f, yaw));
            }
            rank--;
        }
        Set<String> markers = new HashSet<>();
        for (GameOption option : scene.options()) {
            String id = option.id();
            if (id.startsWith("destination:") || id.startsWith("selected:") || id.startsWith("promoting:")) {
                String square = id.substring(id.indexOf(':') + 1).toLowerCase(Locale.ROOT);
                if (!markers.add(square) || !square.matches("[a-h][1-8]")) continue;
                int file = square.charAt(0) - 'a';
                int cellRank = square.charAt(1) - '1';
                int dispFile = flip ? 7 - file : file;
                int dispRank = flip ? 7 - cellRank : cellRank;
                boolean selected = id.startsWith("selected:") || id.startsWith("promoting:");
                out.add(new Visual("marker-" + square, selected ? "chess-selected-marker" : "chess-move-marker",
                        startX + (dispFile + 0.5) * CHESS_CELL, y + 0.002, startZ + (7 - dispRank + 0.5) * CHESS_CELL,
                        selected ? 0.25f : 0.19f, 0.10f, selected ? 0.25f : 0.19f, 0));
            }
        }
        // Promotion tray sits cleanly on the south felt apron (z = +1.17m, strictly inside +-1.3125m border)
        if (scene.option("promote:q") != null) {
            String side = status.title().toLowerCase(Locale.ROOT).contains("black") ? "black" : "white";
            String[] choices = {"queen", "rook", "bishop", "knight"};
            for (int i = 0; i < choices.length; i++) {
                double px = scene.x() + (i - 2.0) * 0.28;
                double pz = scene.z() + 1.17;
                out.add(new Visual("promote-pad-" + i, "chess-selected-marker", px, y + 0.002, pz,
                        0.23f, 0.10f, 0.23f, 0));
                out.add(new Visual("promote-piece-" + i, "chess-" + side + "-" + choices[i],
                        px, y + 0.010, pz, 0.20f, 0.20f, 0.20f, 0));
            }
            if (scene.option("cancel-promotion") != null) {
                out.add(new Visual("promote-cancel", "action-cancel",
                        scene.x() + 2.0 * 0.28, y + 0.006, scene.z() + 1.17, 0.24f, 0.24f, 0.24f, 0));
            }
        }
    }

    private static String chessModel(char piece) {
        String white = "PNBRQK";
        String black = "pnbrqk";
        int index = white.indexOf(piece);
        if (index >= 0) return "chess-white-" + new String[]{"pawn", "knight", "bishop", "rook", "queen", "king"}[index];
        index = black.indexOf(piece);
        return index < 0 ? null : "chess-black-" + new String[]{"pawn", "knight", "bishop", "rook", "queen", "king"}[index];
    }

    private static void addCheckers(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        if (status == null) return;
        double startX = scene.x() - 4.0 * CHECKERS_CELL;
        double startZ = scene.z() - 4.0 * CHECKERS_CELL;
        int rank = 7;
        for (String line : status.description()) {
            Matcher matcher = BOARD_ROW.matcher(line);
            if (!matcher.find()) continue;
            String cells = matcher.group(1).replaceAll("\\s", "");
            if (cells.length() != 8 || rank < 0) continue;
            for (int file = 0; file < 8; file++) {
                String model = switch (cells.charAt(file)) {
                    case 'r' -> "checkers-red-man";
                    case 'R' -> "checkers-red-king";
                    case 'b' -> "checkers-black-man";
                    case 'B' -> "checkers-black-king";
                    default -> null;
                };
                if (model != null) out.add(new Visual("piece-" + file + "-" + rank, model,
                        startX + (file + 0.5) * CHECKERS_CELL, y, startZ + (7 - rank + 0.5) * CHECKERS_CELL,
                        0.24f, 0.24f, 0.24f, 0));
            }
            rank--;
        }
        Set<String> markers = new HashSet<>();
        boolean hasSelection = scene.optionStarting("selected:") != null;
        for (GameOption option : scene.options()) {
            String id = option.id();
            if (id.startsWith("selected:") || id.startsWith("destination:")) {
                String sq = id.substring(id.indexOf(':') + 1).toLowerCase(Locale.ROOT);
                if (!markers.add(sq) || !squareValid(sq)) continue;
                int file = sq.charAt(0) - 'a';
                int cellRank = sq.charAt(1) - '1';
                boolean selected = id.startsWith("selected:");
                out.add(new Visual("marker-" + sq, selected ? "chess-selected-marker" : "chess-move-marker",
                        startX + (file + 0.5) * CHECKERS_CELL, y + 0.002, startZ + (7 - cellRank + 0.5) * CHECKERS_CELL,
                        selected ? 0.26f : 0.20f, 0.10f, selected ? 0.26f : 0.20f, 0));
            } else if (!hasSelection && id.startsWith("square:")) {
                String sq = id.substring(7).toLowerCase(Locale.ROOT);
                if (!markers.add("src-" + sq) || !squareValid(sq)) continue;
                int file = sq.charAt(0) - 'a';
                int cellRank = sq.charAt(1) - '1';
                out.add(new Visual("movable-" + sq, "chess-move-marker",
                        startX + (file + 0.5) * CHECKERS_CELL, y + 0.001, startZ + (7 - cellRank + 0.5) * CHECKERS_CELL,
                        0.25f, 0.07f, 0.25f, 0));
            }
        }
    }

    private static boolean squareValid(String sq) {
        return sq.length() == 2 && sq.charAt(0) >= 'a' && sq.charAt(0) <= 'h' && sq.charAt(1) >= '1' && sq.charAt(1) <= '8';
    }

    private static void addChinese(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        if (status == null) return;
        String[] colors = {"chinese-red", "chinese-yellow", "chinese-blue", "chinese-green", "chinese-purple", "chinese-orange"};
        for (String line : status.description()) {
            Matcher seat = Pattern.compile("Seat (\\d+) pieces: (.*)").matcher(line);
            if (!seat.matches()) continue;
            int player = Integer.parseInt(seat.group(1)) - 1;
            Matcher pos = HEX.matcher(seat.group(2));
            int index = 0;
            while (pos.find()) {
                int q = Integer.parseInt(pos.group(1));
                int r = Integer.parseInt(pos.group(2));
                double x = HEX_SPACING * (Math.sqrt(3.0) * q + Math.sqrt(3.0) / 2.0 * r);
                double z = HEX_SPACING * 1.5 * r;
                out.add(new Visual("seat-" + player + "-" + index++, colors[Math.floorMod(player, colors.length)],
                        scene.x() + x, y, scene.z() + z, 0.14f, 0.14f, 0.14f, 0));
            }
        }
        for (GameOption option : scene.options()) {
            String id = option.id();
            if (!id.startsWith("selected:") && !id.startsWith("to:")) continue;
            String[] pair = id.substring(id.indexOf(':') + 1).split(",");
            if (pair.length != 2) continue;
            try {
                int q = Integer.parseInt(pair[0]);
                int r = Integer.parseInt(pair[1]);
                double x = HEX_SPACING * (Math.sqrt(3.0) * q + Math.sqrt(3.0) / 2.0 * r);
                double z = HEX_SPACING * 1.5 * r;
                boolean sel = id.startsWith("selected:");
                out.add(new Visual("legal-" + id, sel ? "chess-selected-marker" : "chess-move-marker",
                        scene.x() + x, y + 0.002, scene.z() + z,
                        sel ? 0.15f : 0.12f, 0.09f, sel ? 0.15f : 0.12f, 0));
            } catch (NumberFormatException ignored) { }
        }
        if (scene.option("back") != null) {
            out.add(new Visual("cc-back", "action-cancel",
                    scene.x() + 0.98, y + 0.004, scene.z() + 0.98, 0.24f, 0.24f, 0.24f, 0));
        }
    }

    private static void addLudo(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        if (status == null) return;
        String[] colors = {"ludo-red", "ludo-yellow", "ludo-blue", "ludo-green"};
        int totalSeats = Math.max(2, (int) status.description().stream()
                .filter(line -> line.matches("(?:>\\s*)?(Red|Yellow|Blue|Green)(?:\\s+•[^:]*)?:.*"))
                .count());
        int activeSeat = activeLudoSeat(status);
        Set<Integer> legalTokens = new HashSet<>();
        for (GameOption opt : scene.options()) {
            if (opt.id().startsWith("token:")) {
                try { legalTokens.add(Integer.parseInt(opt.id().substring(6))); } catch (NumberFormatException ignored) { }
            }
        }

        int diceValue = 5;
        for (String line : status.description()) {
            Matcher dm = LUDO_DICE.matcher(line);
            if (dm.find()) diceValue = Integer.parseInt(dm.group(1));
        }
        if (scene.option("roll") != null) {
            out.add(new Visual("roll-pad", "chess-move-marker", scene.x(), y + 0.002, scene.z(), 0.28f, 0.09f, 0.28f, 0));
        }
        out.add(new Visual("roll-dice", "dice-" + diceValue, scene.x(), y + 0.012, scene.z(), 0.17f, 0.17f, 0.17f, 0.25f));

        Map<String, Integer> cellCounts = new HashMap<>();
        for (String line : status.description()) {
            Matcher seat = Pattern.compile("(?:>\\s*)?(Red|Yellow|Blue|Green)(?:\\s+•[^:]*)?:\\s*(.*)", Pattern.CASE_INSENSITIVE).matcher(line);
            if (!seat.matches()) continue;
            int player = switch (seat.group(1).toLowerCase(Locale.ROOT)) {
                case "red" -> 0; case "yellow" -> 1; case "blue" -> 2; default -> 3;
            };
            String[] pieces = seat.group(2).split(",\\s*");
            for (int token = 0; token < pieces.length; token++) {
                double[] coords = ludoTokenCoords(player, token, pieces[token].trim(), totalSeats);
                if (coords == null) continue;
                String cellKey = Math.round(coords[0] * 25) + ":" + Math.round(coords[1] * 25);
                int stackIdx = cellCounts.merge(cellKey, 1, Integer::sum) - 1;
                double ox = stackIdx == 0 ? 0.0 : ((stackIdx % 2 == 0 ? -1 : 1) * 0.028);
                double oz = stackIdx < 2 ? 0.0 : 0.028;
                out.add(new Visual("token-" + player + "-" + token, colors[player],
                        scene.x() + coords[0] + ox, y, scene.z() + coords[1] + oz, 0.15f, 0.15f, 0.15f, 0));
                if (player == activeSeat && legalTokens.contains(token)) {
                    out.add(new Visual("legal-token-" + token, "chess-selected-marker",
                            scene.x() + coords[0] + ox, y + 0.002, scene.z() + coords[1] + oz, 0.19f, 0.09f, 0.19f, 0));
                }
            }
        }
    }

    private static double[] ludoTokenCoords(int player, int token, String value, int totalSeats) {
        int[][] yardOrigins = {{0, 0}, {9, 0}, {9, 9}, {0, 9}};
        double[][] yardPads = {{1.9, 1.9}, {4.1, 1.9}, {1.9, 4.1}, {4.1, 4.1}};
        int startSq = switch (totalSeats) {
            case 2 -> player == 0 ? 0 : 26;
            case 3 -> switch (player) { case 0 -> 0; case 1 -> 13; default -> 26; };
            default -> Math.floorMod(player, 4) * 13;
        };
        int homeQuadrant = startSq / 13;

        if (value.equalsIgnoreCase("base")) {
            int[] yo = yardOrigins[homeQuadrant];
            double[] pad = yardPads[Math.floorMod(token, 4)];
            return new double[]{LUDO_START + (yo[0] + pad[0]) * LUDO_CELL, LUDO_START + (yo[1] + pad[1]) * LUDO_CELL};
        }
        if (value.equalsIgnoreCase("finished")) {
            return ludoFinishCoords(homeQuadrant, token);
        }
        int progress;
        try { progress = Integer.parseInt(value); } catch (NumberFormatException ignored) { return null; }
        if (progress >= 56) return ludoFinishCoords(homeQuadrant, token);
        if (progress >= 51) {
            int step = progress - 51; // 0..4 => 5 colored home-column cells leading to center
            int c, r;
            switch (homeQuadrant) {
                case 0 -> { c = 1 + step; r = 7; }
                case 1 -> { c = 7; r = 1 + step; }
                case 2 -> { c = 13 - step; r = 7; }
                default -> { c = 7; r = 13 - step; }
            }
            return new double[]{LUDO_START + (c + 0.5) * LUDO_CELL, LUDO_START + (r + 0.5) * LUDO_CELL};
        }
        int track = Math.floorMod(startSq + progress, 52);
        int[] cell = LUDO_TRACK[track];
        return new double[]{LUDO_START + (cell[0] + 0.5) * LUDO_CELL, LUDO_START + (cell[1] + 0.5) * LUDO_CELL};
    }

    private static double[] ludoFinishCoords(int quadrant, int token) {
        double spread = (token - 1.5) * 0.045;
        return switch (quadrant) {
            case 0 -> new double[]{-0.17, spread};
            case 1 -> new double[]{spread, -0.17};
            case 2 -> new double[]{0.17, spread};
            default -> new double[]{spread, 0.17};
        };
    }

    private static int[][] buildLudoTrack() {
        List<int[]> pts = new ArrayList<>(52);
        for (int c = 1; c <= 5; c++) pts.add(new int[]{c, 6});
        for (int r = 5; r >= 0; r--) pts.add(new int[]{6, r});
        pts.add(new int[]{7, 0});
        pts.add(new int[]{8, 0});
        for (int r = 1; r <= 5; r++) pts.add(new int[]{8, r});
        for (int c = 9; c <= 14; c++) pts.add(new int[]{c, 6});
        pts.add(new int[]{14, 7});
        pts.add(new int[]{14, 8});
        for (int c = 13; c >= 9; c--) pts.add(new int[]{c, 8});
        for (int r = 9; r <= 14; r++) pts.add(new int[]{8, r});
        pts.add(new int[]{7, 14});
        pts.add(new int[]{6, 14});
        for (int r = 13; r >= 9; r--) pts.add(new int[]{6, r});
        for (int c = 5; c >= 0; c--) pts.add(new int[]{c, 8});
        pts.add(new int[]{0, 7});
        pts.add(new int[]{0, 6});
        return pts.toArray(new int[0][]);
    }

    private static int activeLudoSeat(GameOption status) {
        String[] colors = {"Red", "Yellow", "Blue", "Green"};
        String current = status.description().stream()
                .filter(line -> line.startsWith("> "))
                .map(line -> line.substring(2).split("[ •:]", 2)[0])
                .findFirst().orElse(null);
        for (int i = 0; i < colors.length; i++) if (colors[i].equalsIgnoreCase(current)) return i;
        return -1;
    }

    private static void addMonopoly(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        if (status == null) return;
        Matcher matcher = Pattern.compile("Seat\\s+(\\d+).*?\\[#?(\\d+)\\]").matcher("");
        String[] colors = {"monopoly-token-red", "monopoly-token-blue", "monopoly-token-yellow",
                "monopoly-token-green", "monopoly-token-white", "monopoly-token-purple"};
        int die1 = 3;
        int die2 = 4;
        for (String line : status.description()) {
            Matcher dm = MONOPOLY_DICE.matcher(line);
            if (dm.find()) {
                die1 = Integer.parseInt(dm.group(1));
                die2 = Integer.parseInt(dm.group(2));
                continue;
            }
            if (line.startsWith("Owned:")) {
                for (String token : line.substring(6).trim().split("\\s+")) {
                    String[] pair = token.split("=");
                    if (pair.length != 2) continue;
                    try {
                        int sq = Integer.parseInt(pair[0]);
                        double[] pt = monopolyHouseCoords(sq);
                        out.add(new Visual("house-" + sq, "monopoly-house",
                                scene.x() + pt[0], y, scene.z() + pt[1], 0.12f, 0.12f, 0.12f, 0));
                    } catch (NumberFormatException ignored) { }
                }
                continue;
            }
            if (line.contains("[BANKRUPT]") || line.toLowerCase(Locale.ROOT).contains("• bankrupt")) continue;
            matcher.reset(line);
            if (!matcher.find()) continue;
            int seat = Integer.parseInt(matcher.group(1)) - 1;
            int position = Integer.parseInt(matcher.group(2));
            double[] pt = monopolySquareCoords(position);
            double ox = ((seat % 3) - 1) * 0.045;
            double oz = ((seat / 3) - 0.5) * 0.045;
            out.add(new Visual("token-" + seat, colors[Math.floorMod(seat, colors.length)],
                    scene.x() + pt[0] + ox, y, scene.z() + pt[1] + oz, 0.16f, 0.16f, 0.16f, 0));
        }
        out.add(new Visual("monopoly-die-1", "dice-" + die1, scene.x() - 0.14, y + 0.010, scene.z() - 0.36,
                0.16f, 0.16f, 0.16f, 0.18f));
        out.add(new Visual("monopoly-die-2", "dice-" + die2, scene.x() + 0.14, y + 0.010, scene.z() - 0.36,
                0.16f, 0.16f, 0.16f, -0.22f));
        if (scene.option("bail") != null) {
            out.add(new Visual("monopoly-bail", "action-buy", scene.x() - 0.56, y + 0.006, scene.z() + 0.36,
                    0.30f, 0.30f, 0.30f, 0));
        }
        if (scene.option("roll") != null) {
            out.add(new Visual("monopoly-roll-pad", "chess-move-marker", scene.x(), y + 0.002, scene.z() + 0.36,
                    0.36f, 0.10f, 0.36f, 0));
            out.add(new Visual("monopoly-roll-die", "dice", scene.x(), y + 0.014, scene.z() + 0.36,
                    0.20f, 0.20f, 0.20f, 0.30f));
        } else if (scene.option("buy") != null) {
            out.add(new Visual("monopoly-buy", "action-buy", scene.x() - 0.34, y + 0.006, scene.z() + 0.38,
                    0.34f, 0.34f, 0.34f, 0));
            out.add(new Visual("monopoly-skip", "action-skip", scene.x() + 0.34, y + 0.006, scene.z() + 0.38,
                    0.34f, 0.34f, 0.34f, 0));
        } else if (scene.option("end") != null) {
            out.add(new Visual("monopoly-end", "action-end", scene.x(), y + 0.006, scene.z() + 0.38,
                    0.36f, 0.36f, 0.36f, 0));
        }
    }

    private static double[] monopolySquareCoords(int position) {
        int pos = Math.floorMod(position, 40);
        if (pos == 0) return new double[]{MONOPOLY_CORNER, MONOPOLY_CORNER};
        if (pos < 10) return new double[]{MONOPOLY_INNER - (pos - 0.5) * MONOPOLY_STEP, MONOPOLY_CORNER};
        if (pos == 10) return new double[]{-MONOPOLY_CORNER, MONOPOLY_CORNER};
        if (pos < 20) return new double[]{-MONOPOLY_CORNER, MONOPOLY_INNER - (pos - 10 - 0.5) * MONOPOLY_STEP};
        if (pos == 20) return new double[]{-MONOPOLY_CORNER, -MONOPOLY_CORNER};
        if (pos < 30) return new double[]{-MONOPOLY_INNER + (pos - 20 - 0.5) * MONOPOLY_STEP, -MONOPOLY_CORNER};
        if (pos == 30) return new double[]{MONOPOLY_CORNER, -MONOPOLY_CORNER};
        return new double[]{MONOPOLY_CORNER, -MONOPOLY_INNER + (pos - 30 - 0.5) * MONOPOLY_STEP};
    }

    private static double[] monopolyHouseCoords(int position) {
        int pos = Math.floorMod(position, 40);
        double band = MONOPOLY_INNER + 0.045;
        if (pos > 0 && pos < 10) return new double[]{MONOPOLY_INNER - (pos - 0.5) * MONOPOLY_STEP, band};
        if (pos > 10 && pos < 20) return new double[]{-band, MONOPOLY_INNER - (pos - 10 - 0.5) * MONOPOLY_STEP};
        if (pos > 20 && pos < 30) return new double[]{-MONOPOLY_INNER + (pos - 20 - 0.5) * MONOPOLY_STEP, -band};
        if (pos > 30) return new double[]{band, -MONOPOLY_INNER + (pos - 30 - 0.5) * MONOPOLY_STEP};
        return monopolySquareCoords(pos);
    }

    private static void addUno(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        if (status != null) {
            String title = status.title();
            String label = title.replaceFirst("^Top:\\s*", "").split("\\s*•", 2)[0];
            out.add(new Visual("draw-pile", "uno-draw-pile", scene.x() - 0.32, y, scene.z() - 0.22,
                    0.38f, 0.38f, 0.38f, 0));
            out.add(new Visual("discard", unoModel(label), scene.x() + 0.32, y + 0.012, scene.z() - 0.22,
                    0.38f, 0.38f, 0.38f, 0.06f));
            String activeColor = activeUnoColor(title);
            if (activeColor != null) {
                out.add(new Visual("active-color", "uno-wild-" + activeColor, scene.x(), y + 0.006, scene.z() - 0.62,
                        0.22f, 0.22f, 0.22f, 0));
            }
        }
        if (scene.option("uno") != null) {
            out.add(new Visual("uno-btn", "uno-call", scene.x() + 0.82, y + 0.008, scene.z() - 0.22,
                    0.34f, 0.34f, 0.34f, 0));
        }
        if (scene.option("pass") != null) {
            out.add(new Visual("uno-pass-btn", "uno-pass", scene.x() + 0.82, y + 0.008, scene.z() - 0.62,
                    0.34f, 0.34f, 0.34f, 0));
        }
        if (scene.option("wild:red") != null) {
            String[] wildModels = {"uno-wild-red", "uno-wild-yellow", "uno-wild-green", "uno-wild-blue"};
            for (int i = 0; i < 4; i++) {
                double wx = scene.x() + (i - 1.5) * 0.36;
                out.add(new Visual("wild-pick-" + i, wildModels[i],
                        wx, y + 0.014, scene.z() + 0.24, 0.30f, 0.30f, 0.30f, 0));
            }
        }
        List<GameOption> hand = sortedUnoHand(scene);
        int shown = Math.min(12, hand.size());
        double spacing = shown <= 1 ? 0.0 : Math.min(0.24, 1.84 / (shown - 1));
        for (int i = 0; i < shown; i++) {
            GameOption card = hand.get(i);
            double x = -((shown - 1) * spacing) / 2.0 + i * spacing;
            boolean playable = card.id().startsWith("play:");
            if (playable) {
                out.add(new Visual("hand-glow-" + i, "chess-selected-marker",
                        scene.x() + x, y + 0.002 + i * 0.001, scene.z() + 0.78, 0.25f, 0.08f, 0.34f, 0));
            }
            out.add(new Visual("hand-" + i, unoModel(card.title().replaceFirst("^(Play|Hold)\\s+", "")),
                    scene.x() + x, y + (playable ? 0.022 : 0.006) + i * 0.0015, scene.z() + 0.78,
                    0.35f, 0.35f, 0.35f, 0));
        }
    }

    private static List<GameOption> sortedUnoHand(GameSceneState scene) {
        return scene.options().stream()
                .filter(option -> option.id().startsWith("play:") || option.id().startsWith("hand:"))
                .sorted(Comparator.comparingInt(opt -> opt.id().startsWith("play:") ? 0 : 1))
                .toList();
    }

    private static String activeUnoColor(String title) {
        Matcher m = Pattern.compile("Color:\\s*(RED|YELLOW|GREEN|BLUE)", Pattern.CASE_INSENSITIVE).matcher(title);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : null;
    }

    public static String unoModel(String label) {
        String normalized = label.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", " ").trim();
        if (normalized.contains("WILD")) {
            return "uno-card-" + (normalized.contains("4") ? 53 : 52);
        }
        String[] parts = normalized.split("\\s+");
        if (parts.length < 2) return "uno-card-52";
        int color = switch (parts[0]) { case "RED" -> 0; case "YELLOW" -> 1; case "GREEN" -> 2; case "BLUE" -> 3; default -> 0; };
        String rankToken = parts.length >= 3 && parts[1].equals("DRAW") ? "DRAW" + parts[2] : parts[1];
        int rank = switch (rankToken) {
            case "SKIP" -> 10; case "REVERSE" -> 11; case "DRAW2" -> 12;
            default -> { try { yield Math.min(9, Math.max(0, Integer.parseInt(rankToken))); } catch (NumberFormatException ignored) { yield 0; } }
        };
        return "uno-card-" + (color * 13 + rank);
    }

    private static void addSolitaire(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        boolean hasStock = true;
        String wasteLabel = "empty";
        String[] foundations = {"empty", "empty", "empty", "empty"};
        List<String[]> colHiddenAndVisible = new ArrayList<>();

        if (status != null) {
            for (String line : status.description()) {
                if (line.startsWith("Stock:")) {
                    try { hasStock = Integer.parseInt(line.substring(6).trim()) > 0; } catch (NumberFormatException ignored) { }
                } else if (line.startsWith("Waste:")) {
                    wasteLabel = line.substring(6).trim();
                } else if (line.startsWith("Foundations:")) {
                    String[] parts = line.substring(12).trim().split(",\\s*");
                    for (int i = 0; i < Math.min(4, parts.length); i++) foundations[i] = parts[i].trim();
                } else {
                    Matcher colMatch = SOLITAIRE_COL.matcher(line);
                    if (colMatch.matches()) {
                        colHiddenAndVisible.add(new String[]{colMatch.group(1), colMatch.group(2), colMatch.group(3).trim()});
                    }
                }
            }
        }

        double topRowZ = scene.z() - 0.96;
        double stockX = scene.x() - 3 * 0.34;
        double wasteX = scene.x() - 2 * 0.34;

        out.add(new Visual("stock", hasStock ? "solitaire-deck" : "solitaire-slot",
                stockX, y, topRowZ, 0.36f, 0.36f, 0.36f, 0));
        out.add(new Visual("waste-slot", "solitaire-slot", wasteX, y, topRowZ, 0.36f, 0.36f, 0.36f, 0));
        if (!wasteLabel.equalsIgnoreCase("empty")) {
            out.add(new Visual("waste", solitaireModel(wasteLabel),
                    wasteX, y + 0.010, topRowZ, 0.36f, 0.36f, 0.36f, 0));
            if (scene.option("selected:waste") != null) {
                out.add(new Visual("sel-waste", "chess-selected-marker",
                        wasteX, y + 0.004, topRowZ, 0.26f, 0.09f, 0.35f, 0));
            }
        }
        if (scene.option("cancel") != null) {
            out.add(new Visual("solitaire-cancel", "action-cancel",
                    scene.x() - 0.34, y + 0.008, topRowZ, 0.25f, 0.25f, 0.25f, 0));
        }
        for (int suit = 0; suit < 4; suit++) {
            double fx = scene.x() + suit * 0.34;
            out.add(new Visual("foundation-slot-" + suit, "solitaire-slot",
                    fx, y, topRowZ, 0.36f, 0.36f, 0.36f, 0));
            if (!foundations[suit].equalsIgnoreCase("empty")) {
                out.add(new Visual("foundation-" + suit, solitaireModel(foundations[suit]),
                        fx, y + 0.010, topRowZ, 0.36f, 0.36f, 0.36f, 0));
            }
            if (scene.option("wf:" + suit) != null || solitaireFoundationOption(scene, suit) != null) {
                out.add(new Visual("fmarker-" + suit, "chess-move-marker",
                        fx, y + 0.018, topRowZ, 0.18f, 0.08f, 0.18f, 0));
            }
        }

        double tabStartZ = scene.z() - 0.44;
        for (String[] colData : colHiddenAndVisible) {
            int col = Integer.parseInt(colData[0]);
            int hidden = Integer.parseInt(colData[1]);
            String visibleRaw = colData[2];
            String[] visible = visibleRaw.isEmpty() ? new String[0] : visibleRaw.split(",\\s*");
            double cx = scene.x() + (col - 3) * 0.34;
            int total = hidden + visible.length;
            if (total == 0) {
                out.add(new Visual("col-empty-" + col, "solitaire-slot",
                        cx, y, tabStartZ, 0.36f, 0.36f, 0.36f, 0));
            }
            double zStep = total <= 1 ? 0.0 : Math.min(0.105, 1.44 / (total - 1));
            for (int i = 0; i < hidden; i++) {
                out.add(new Visual("col-" + col + "-h-" + i, "solitaire-deck",
                        cx, y + 0.003 + i * 0.004, tabStartZ + i * zStep, 0.35f, 0.12f, 0.35f, 0));
            }
            for (int v = 0; v < visible.length; v++) {
                int idx = hidden + v;
                double cz = tabStartZ + idx * zStep;
                double cy = y + 0.010 + idx * 0.006;
                out.add(new Visual("col-" + col + "-v-" + idx, solitaireModel(visible[v]),
                        cx, cy, cz, 0.35f, 0.35f, 0.35f, 0));
                if (scene.option("selected:" + col + ":" + idx) != null) {
                    out.add(new Visual("sel-" + col + "-" + idx, "chess-selected-marker",
                            cx, cy + 0.003, cz, 0.25f, 0.08f, 0.34f, 0));
                }
            }
            if (scene.option("to:" + col) != null || scene.option("wt:" + col) != null) {
                double mz = total == 0 ? tabStartZ : Math.min(scene.z() + 1.02, tabStartZ + (total - 1) * zStep + 0.08);
                out.add(new Visual("target-col-" + col, "chess-move-marker",
                        cx, y + 0.025 + total * 0.006, mz, 0.19f, 0.08f, 0.19f, 0));
            }
        }
    }

    public static String solitaireModel(String label) {
        if (label == null || label.isBlank()) return "solitaire-card-0";
        Matcher sym = SOLITAIRE_SYMBOL.matcher(label);
        if (sym.find()) {
            int rank = switch (sym.group(1).toUpperCase(Locale.ROOT)) {
                case "A" -> 0; case "J" -> 10; case "Q" -> 11; case "K" -> 12;
                default -> Integer.parseInt(sym.group(1)) - 1;
            };
            int suit = switch (sym.group(2)) {
                case "♥" -> 0; case "♦" -> 1; case "♣" -> 2; default -> 3;
            };
            return "solitaire-card-" + (suit * 13 + rank);
        }
        Matcher words = SOLITAIRE_WORDS.matcher(label);
        if (words.find()) {
            int rank = switch (words.group(1).toLowerCase(Locale.ROOT)) {
                case "ace" -> 0; case "jack" -> 10; case "queen" -> 11; case "king" -> 12;
                default -> Integer.parseInt(words.group(1)) - 1;
            };
            int suit = switch (words.group(2).toLowerCase(Locale.ROOT)) {
                case "hearts" -> 0; case "diamonds" -> 1; case "clubs" -> 2; default -> 3;
            };
            return "solitaire-card-" + (suit * 13 + rank);
        }
        return "solitaire-card-0";
    }

    private static void addSudoku(GameSceneState scene, List<Visual> out, double y) {
        double startX = scene.x() + SUDOKU_START_X;
        double startZ = scene.z() + SUDOKU_START_Z;
        String[] clues = new String[9];
        String[] rows = new String[9];
        for (GameOption opt : scene.options()) {
            if (!opt.id().equals("board")) continue;
            for (String line : opt.description()) {
                Matcher gm = Pattern.compile("Grid r([0-8]):\\s*(.*)").matcher(line);
                if (gm.matches()) {
                    rows[Integer.parseInt(gm.group(1))] = gm.group(2);
                    continue;
                }
                Matcher cm = Pattern.compile("Clues r([0-8]):\\s*([01]{9})").matcher(line);
                if (cm.matches()) {
                    clues[Integer.parseInt(cm.group(1))] = cm.group(2);
                }
            }
        }
        for (int r = 0; r < 9; r++) {
            if (rows[r] == null) continue;
            String[] digits = rows[r].trim().split("\\s+");
            for (int c = 0; c < Math.min(9, digits.length); c++) {
                try {
                    int value = Integer.parseInt(digits[c]);
                    if (value >= 1 && value <= 9) {
                        boolean isClue = clues[r] != null && clues[r].charAt(c) == '1';
                        String model = (isClue ? "sudoku-clue-" : "sudoku-") + value;
                        out.add(new Visual("number-" + r + "-" + c, model,
                                startX + (c + 0.5) * SUDOKU_CELL, y, startZ + (r + 0.5) * SUDOKU_CELL,
                                0.19f, 0.19f, 0.19f, 0));
                    }
                } catch (NumberFormatException ignored) { }
            }
        }
        GameOption selected = scene.optionStarting("selected:");
        if (selected != null) {
            String[] parts = selected.id().split(":");
            if (parts.length == 3) {
                try {
                    int sr = Integer.parseInt(parts[1]);
                    int sc = Integer.parseInt(parts[2]);
                    out.add(new Visual("sudoku-selected", "chess-selected-marker",
                            startX + (sc + 0.5) * SUDOKU_CELL, y + 0.002, startZ + (sr + 0.5) * SUDOKU_CELL,
                            0.21f, 0.09f, 0.21f, 0));
                } catch (NumberFormatException ignored) { }
            }
        }
        double trayZ = scene.z() + 1.05;
        double slotStep = 1.98 / 10.0;
        for (GameOption option : scene.options()) {
            if (!option.id().matches("v[1-9]")) continue;
            int value = Integer.parseInt(option.id().substring(1));
            out.add(new Visual("enter-" + value, "sudoku-" + value,
                    startX + (value - 0.5) * slotStep, y + 0.006, trayZ,
                    0.17f, 0.17f, 0.17f, 0));
        }
        if (scene.option("vback") != null || scene.option("rback") != null) {
            out.add(new Visual("sudoku-back", "action-cancel",
                    startX + 9.5 * slotStep, y + 0.006, trayZ,
                    0.19f, 0.19f, 0.19f, 0));
        }
    }

    private static List<RouletteBoard.Option> rouletteOptions(GameSceneState scene) {
        return scene.options().stream().map(option ->
                new RouletteBoard.Option(option.id(), option.title(), option.description())).toList();
    }

    private static void addBlackjack(GameSceneState scene, GameOption status, List<Visual> out, double y) {
        out.add(new Visual("bj-shoe", "blackjack-shoe", scene.x() + 0.96, y, scene.z() - 0.86,
                0.34f, 0.34f, 0.34f, -0.35f));
        if (status != null) {
            List<String> seatLines = new ArrayList<>();
            for (String line : status.description()) {
                if (line.startsWith("Dealer:")) {
                    Matcher m = BJ_BRACKET_CARDS.matcher(line);
                    if (m.find()) {
                        String[] cards = m.group(1).split(",\\s*");
                        double step = Math.min(0.26, 1.15 / Math.max(1, cards.length));
                        for (int i = 0; i < cards.length; i++) {
                            String tok = cards[i].trim();
                            String model = tok.equals("??") ? "solitaire-deck" : solitaireModel(tok);
                            double cx = scene.x() + (i - (cards.length - 1) / 2.0) * step;
                            out.add(new Visual("bj-dealer-" + i, model, cx, y + 0.008 + i * 0.001, scene.z() - 0.72,
                                    0.34f, 0.34f, 0.34f, 0));
                        }
                    }
                } else if (line.startsWith("> Seat ") || line.startsWith("Seat ")) {
                    seatLines.add(line);
                }
            }
            int count = seatLines.size();
            for (int idx = 0; idx < count; idx++) {
                String sLine = seatLines.get(idx);
                boolean active = sLine.startsWith("> ");
                double sx = count <= 1 ? scene.x()
                        : scene.x() + ((idx / (double) (count - 1)) - 0.5) * Math.min(1.90, (count - 1) * 0.52);
                double sz = scene.z() + (count <= 2 ? 0.24 : 0.18 + Math.abs((idx / (double) Math.max(1, count - 1)) - 0.5) * 0.26);
                if (active) {
                    out.add(new Visual("bj-active-" + idx, "chess-selected-marker", sx, y + 0.002, sz,
                            0.36f, 0.08f, 0.36f, 0));
                }
                Matcher bm = BJ_BET.matcher(sLine);
                if (bm.find()) {
                    int bet = Integer.parseInt(bm.group(1));
                    out.add(new Visual("bj-chip-" + idx, blackjackChipModel(bet), sx, y + 0.006, sz - 0.24,
                            0.20f, 0.20f, 0.20f, 0));
                }
                Matcher cm = BJ_BRACKET_CARDS.matcher(sLine);
                int cardIdx = 0;
                while (cm.find()) {
                    for (String tok : cm.group(1).split(",\\s*")) {
                        String trimmed = tok.trim();
                        if (trimmed.isEmpty()) continue;
                        double cx = sx + (cardIdx - 1) * 0.095;
                        out.add(new Visual("bj-seat-" + idx + "-c" + cardIdx, solitaireModel(trimmed),
                                cx, y + 0.010 + cardIdx * 0.002, sz, 0.30f, 0.30f, 0.30f, 0));
                        cardIdx++;
                    }
                }
            }
        }
        List<GameOption> actions = blackjackTrayOptions(scene);
        int n = actions.size();
        if (n > 0) {
            double spacing = n <= 1 ? 0.0 : Math.min(0.38, 2.05 / (n - 1));
            for (int i = 0; i < n; i++) {
                GameOption opt = actions.get(i);
                double ax = scene.x() + (i - (n - 1) / 2.0) * spacing;
                double az = scene.z() + 0.96;
                out.add(new Visual("bj-pad-" + i, "chess-move-marker", ax, y + 0.002, az,
                        0.28f, 0.08f, 0.28f, 0));
                out.add(new Visual("bj-act-" + i, blackjackActionModel(opt.id()), ax, y + 0.012, az,
                        0.32f, 0.32f, 0.32f, 0));
            }
        }
    }

    private static List<GameOption> blackjackTrayOptions(GameSceneState scene) {
        List<GameOption> out = new ArrayList<>();
        for (GameOption opt : scene.options()) {
            String id = opt.id();
            if (id.startsWith("bet:") || id.startsWith("insurance:")
                    || id.equals("hit") || id.equals("stand") || id.equals("double")
                    || id.equals("split") || id.equals("surrender") || id.equals("deal")) {
                out.add(opt);
            }
        }
        return out;
    }

    private static String blackjackChipModel(int bet) {
        if (bet >= 250) return "blackjack-chip-250";
        if (bet >= 100) return "blackjack-chip-100";
        if (bet >= 50) return "blackjack-chip-50";
        if (bet >= 25) return "blackjack-chip-25";
        return "blackjack-chip-10";
    }

    private static String blackjackActionModel(String id) {
        return switch (id) {
            case "bet:10" -> "blackjack-chip-10";
            case "bet:25" -> "blackjack-chip-25";
            case "bet:50" -> "blackjack-chip-50";
            case "bet:100" -> "blackjack-chip-100";
            case "bet:250" -> "blackjack-chip-250";
            case "bet:allin", "deal" -> "action-deal";
            case "insurance:yes" -> "action-insurance";
            case "insurance:no" -> "action-skip";
            case "hit" -> "action-hit";
            case "stand" -> "action-stand";
            case "double" -> "action-double";
            case "split" -> "action-split";
            case "surrender" -> "action-surrender";
            default -> "gamecraft-control";
        };
    }

    private static boolean clickBlackjack(GameSceneState scene, double x, double z) {
        List<GameOption> actions = blackjackTrayOptions(scene);
        int n = actions.size();
        if (n == 0 || Math.abs(z - (scene.z() + 0.96)) > 0.26) return false;
        double spacing = n <= 1 ? 0.38 : Math.min(0.38, 2.05 / (n - 1));
        int idx = n == 1 ? 0 : (int) Math.round((x - scene.x()) / spacing + (n - 1) / 2.0);
        if (idx >= 0 && idx < n && Math.abs((scene.x() + (idx - (n - 1) / 2.0) * spacing) - x) <= 0.24) {
            GameCraftNeoForgeClient.sendAction(scene, actions.get(idx).id());
            return true;
        }
        return false;
    }

    private static List<GameOption> genericActionOptions(GameSceneState scene) {
        return scene.options().stream()
                .filter(o -> !o.id().equals("status") && !o.id().equals("board") && !o.id().startsWith("info:"))
                .limit(12)
                .toList();
    }

    private static void addGeneric(GameSceneState scene, List<Visual> out, double y) {
        List<GameOption> actions = genericActionOptions(scene);
        int n = actions.size();
        if (n == 0) {
            out.add(new Visual("generic-center", "gamecraft-control", scene.x(), y + 0.012, scene.z(),
                    0.42f, 0.42f, 0.42f, 0));
            return;
        }
        int cols = Math.min(4, Math.max(1, n));
        int rows = (n + cols - 1) / cols;
        double stepX = 0.56;
        double stepZ = 0.56;
        for (int i = 0; i < n; i++) {
            int c = i % cols;
            int r = i / cols;
            double ax = scene.x() + (c - (cols - 1) / 2.0) * stepX;
            double az = scene.z() + (r - (rows - 1) / 2.0) * stepZ;
            out.add(new Visual("gen-pad-" + i, "chess-move-marker", ax, y + 0.002, az, 0.36f, 0.08f, 0.36f, 0));
            out.add(new Visual("gen-act-" + i, "gamecraft-control", ax, y + 0.012, az, 0.28f, 0.28f, 0.28f, 0));
        }
    }

    private static boolean clickGeneric(GameSceneState scene, double x, double z) {
        List<GameOption> actions = genericActionOptions(scene);
        int n = actions.size();
        if (n == 0) return false;
        int cols = Math.min(4, Math.max(1, n));
        int rows = (n + cols - 1) / cols;
        double stepX = 0.56;
        double stepZ = 0.56;
        GameOption best = null;
        double bestDist = 0.26;
        for (int i = 0; i < n; i++) {
            int c = i % cols;
            int r = i / cols;
            double ax = scene.x() + (c - (cols - 1) / 2.0) * stepX;
            double az = scene.z() + (r - (rows - 1) / 2.0) * stepZ;
            double d = Math.hypot(x - ax, z - az);
            if (d < bestDist) {
                bestDist = d;
                best = actions.get(i);
            }
        }
        if (best != null) {
            GameCraftNeoForgeClient.sendAction(scene, best.id());
            return true;
        }
        return false;
    }

    /** Maps a right-click on the physical table block (in direct world coordinates) to a legal board action. */
    public static boolean click(GameSceneState scene, double x, double z) {
        String game = scene.game();
        if (game.equals("chess")) {
            if (scene.option("promote:q") != null && Math.abs(z - (scene.z() + 1.17)) < 0.16) {
                int idx = (int) Math.round((x - scene.x()) / 0.28 + 2.0);
                String[] codes = {"promote:q", "promote:r", "promote:b", "promote:n", "cancel-promotion"};
                if (idx >= 0 && idx < codes.length && scene.option(codes[idx]) != null) {
                    GameCraftNeoForgeClient.sendAction(scene, codes[idx]);
                    return true;
                }
                return false;
            }
            return clickGridBoard(scene, x, z, CHESS_CELL, false);
        }
        if (game.equals("checkers")) {
            return clickGridBoard(scene, x, z, CHECKERS_CELL, true);
        }
        if (game.equals("chinese-checkers")) {
            if (scene.option("back") != null && Math.hypot(x - (scene.x() + 0.98), z - (scene.z() + 0.98)) < 0.18) {
                GameCraftNeoForgeClient.sendAction(scene, "back");
                return true;
            }
            GameOption toTarget = scene.options().stream().filter(option -> option.id().startsWith("to:"))
                    .min(Comparator.comparingDouble(option -> hexDistance(scene, option.id(), x, z))).orElse(null);
            if (toTarget != null && hexDistance(scene, toTarget.id(), x, z) < 0.11) {
                GameCraftNeoForgeClient.sendAction(scene, toTarget.id());
                return true;
            }
            GameOption pieceTarget = scene.options().stream().filter(option -> option.id().startsWith("piece:"))
                    .min(Comparator.comparingDouble(option -> hexDistance(scene, option.id(), x, z))).orElse(null);
            if (pieceTarget != null && hexDistance(scene, pieceTarget.id(), x, z) < 0.11) {
                GameCraftNeoForgeClient.sendAction(scene, pieceTarget.id());
                return true;
            }
            return false;
        }
        if (game.equals("uno")) {
            if (scene.option("wild:red") != null && Math.abs(z - (scene.z() + 0.24)) < 0.22) {
                int idx = (int) Math.round((x - scene.x()) / 0.36 + 1.5);
                String[] choices = {"wild:red", "wild:yellow", "wild:green", "wild:blue"};
                if (idx >= 0 && idx < 4 && scene.option(choices[idx]) != null) {
                    GameCraftNeoForgeClient.sendAction(scene, choices[idx]);
                    return true;
                }
            }
            if (scene.option("uno") != null && Math.hypot(x - (scene.x() + 0.82), z - (scene.z() - 0.22)) < 0.19) {
                GameCraftNeoForgeClient.sendAction(scene, "uno");
                return true;
            }
            if (scene.option("pass") != null && Math.hypot(x - (scene.x() + 0.82), z - (scene.z() - 0.62)) < 0.19) {
                GameCraftNeoForgeClient.sendAction(scene, "pass");
                return true;
            }
            if (scene.option("draw") != null && Math.abs(x - (scene.x() - 0.32)) < 0.20
                    && Math.abs(z - (scene.z() - 0.22)) < 0.24) {
                GameCraftNeoForgeClient.sendAction(scene, "draw");
                return true;
            }
            List<GameOption> hand = sortedUnoHand(scene);
            int shown = Math.min(12, hand.size());
            if (shown == 0 || Math.abs(z - (scene.z() + 0.78)) > 0.24) return false;
            double spacing = shown <= 1 ? 0.24 : Math.min(0.24, 1.84 / (shown - 1));
            int index = shown == 1 ? 0 : (int) Math.round((x - scene.x()) / spacing + (shown - 1) / 2.0);
            if (index >= 0 && index < shown && hand.get(index).id().startsWith("play:")) {
                GameCraftNeoForgeClient.sendAction(scene, hand.get(index).id());
                return true;
            }
            return false;
        }
        if (game.equals("ludo")) {
            return clickLudo(scene, x, z);
        }
        if (game.equals("monopoly")) {
            if (scene.option("bail") != null && Math.hypot(x - (scene.x() - 0.56), z - (scene.z() + 0.36)) < 0.24) {
                GameCraftNeoForgeClient.sendAction(scene, "bail");
                return true;
            }
            if (scene.option("roll") != null && Math.hypot(x - scene.x(), z - (scene.z() + 0.36)) < 0.45) {
                GameCraftNeoForgeClient.sendAction(scene, "roll");
                return true;
            }
            if (scene.option("buy") != null && Math.hypot(x - (scene.x() - 0.34), z - (scene.z() + 0.38)) < 0.26) {
                GameCraftNeoForgeClient.sendAction(scene, "buy");
                return true;
            }
            if (scene.option("skip") != null && Math.hypot(x - (scene.x() + 0.34), z - (scene.z() + 0.38)) < 0.26) {
                GameCraftNeoForgeClient.sendAction(scene, "skip");
                return true;
            }
            if (scene.option("end") != null && Math.hypot(x - scene.x(), z - (scene.z() + 0.38)) < 0.36) {
                GameCraftNeoForgeClient.sendAction(scene, "end");
                return true;
            }
            return false;
        }
        if (game.equals("solitaire")) {
            return clickSolitaire(scene, x, z);
        }
        if (game.equals("sudoku")) {
            double startX = scene.x() + SUDOKU_START_X;
            double startZ = scene.z() + SUDOKU_START_Z;
            double slotStep = 1.98 / 10.0;
            if (Math.abs(z - (scene.z() + 1.05)) < 0.14) {
                int slot = (int) Math.floor((x - startX) / slotStep);
                if (slot >= 0 && slot <= 8 && scene.option("v" + (slot + 1)) != null) {
                    GameCraftNeoForgeClient.sendAction(scene, "v" + (slot + 1));
                    return true;
                }
                if (slot == 9) {
                    if (scene.option("vback") != null) { GameCraftNeoForgeClient.sendAction(scene, "vback"); return true; }
                    if (scene.option("rback") != null) { GameCraftNeoForgeClient.sendAction(scene, "rback"); return true; }
                }
                return false;
            }
            int col = (int) Math.floor((x - startX) / SUDOKU_CELL);
            int row = (int) Math.floor((z - startZ) / SUDOKU_CELL);
            if (col < 0 || col > 8 || row < 0 || row > 8) return false;
            if (scene.option("cell:" + row + ":" + col) != null) {
                GameCraftNeoForgeClient.sendAction(scene, "cell:" + row + ":" + col);
                return true;
            }
            if (scene.optionStarting("cell:") == null) {
                if (scene.option("r" + row) != null) {
                    GameCraftNeoForgeClient.sendAction(scene, "r" + row);
                    return true;
                }
                if (scene.option("c" + col) != null) {
                    GameCraftNeoForgeClient.sendAction(scene, "c" + col);
                    return true;
                }
            }
            return false;
        }
        if (game.equals("blackjack")) {
            return clickBlackjack(scene, x, z);
        }
        if (game.equals("roulette")) {
            String choice = RouletteBoard.choiceAt(rouletteOptions(scene), x - scene.x(), z - scene.z());
            if (choice == null) return false;
            GameCraftNeoForgeClient.sendAction(scene, choice);
            return true;
        }
        return clickGeneric(scene, x, z);
    }

    private static boolean clickGridBoard(GameSceneState scene, double x, double z, double cell, boolean checkersFallback) {
        int dispFile = (int) Math.floor((x - (scene.x() - 4.0 * cell)) / cell);
        int dispRank = 7 - (int) Math.floor((z - (scene.z() - 4.0 * cell)) / cell);
        if (dispFile < 0 || dispFile > 7 || dispRank < 0 || dispRank > 7) return false;
        boolean flip = !checkersFallback && scene.flipped();
        int file = flip ? 7 - dispFile : dispFile;
        int rank = flip ? 7 - dispRank : dispRank;
        String square = "" + (char) ('a' + file) + (rank + 1);
        if (scene.option("destination:" + square) != null) {
            GameCraftNeoForgeClient.sendAction(scene, "destination:" + square);
            return true;
        }
        if (scene.option("square:" + square) != null) {
            GameCraftNeoForgeClient.sendAction(scene, "square:" + square);
            return true;
        }
        if (checkersFallback && scene.optionStarting("square:") == null && scene.optionStarting("destination:") == null) {
            for (GameOption option : scene.options()) {
                if (!option.id().startsWith("move:")) continue;
                Matcher matcher = SQUARE.matcher(option.title());
                String last = null;
                while (matcher.find()) last = matcher.group(1).toLowerCase(Locale.ROOT);
                if (square.equals(last)) {
                    GameCraftNeoForgeClient.sendAction(scene, option.id());
                    return true;
                }
            }
        }
        return false;
    }

    private static GameOption solitaireFoundationOption(GameSceneState scene, int suit) {
        for (GameOption opt : scene.options()) {
            if (!opt.id().startsWith("tf:")) continue;
            int optSuit = solitaireTitleSuit(opt.title());
            if (optSuit == suit) return opt;
        }
        return null;
    }

    private static int solitaireTitleSuit(String title) {
        if (title == null) return -1;
        String lower = title.toLowerCase(Locale.ROOT);
        if (title.contains("♣") || lower.contains("clubs")) return 0;
        if (title.contains("♦") || lower.contains("diamonds")) return 1;
        if (title.contains("♠") || lower.contains("spades")) return 2;
        if (title.contains("♥") || lower.contains("hearts")) return 3;
        return -1;
    }

    private static boolean clickSolitaire(GameSceneState scene, double x, double z) {
        if (z < scene.z() - 0.72) {
            int topCol = (int) Math.round((x - scene.x()) / 0.34) + 3;
            if (topCol == 0 && scene.option("draw") != null) {
                GameCraftNeoForgeClient.sendAction(scene, "draw");
                return true;
            }
            if (topCol == 1 && scene.option("select:waste") != null) {
                GameCraftNeoForgeClient.sendAction(scene, "select:waste");
                return true;
            }
            if (topCol == 2 && scene.option("cancel") != null) {
                GameCraftNeoForgeClient.sendAction(scene, "cancel");
                return true;
            }
            if (topCol >= 3 && topCol <= 6) {
                int suit = topCol - 3;
                if (scene.option("wf:" + suit) != null) {
                    GameCraftNeoForgeClient.sendAction(scene, "wf:" + suit);
                    return true;
                }
                GameOption tf = solitaireFoundationOption(scene, suit);
                if (tf != null) {
                    GameCraftNeoForgeClient.sendAction(scene, tf.id());
                    return true;
                }
            }
            return false;
        }
        int col = (int) Math.round((x - scene.x()) / 0.34) + 3;
        if (col < 0 || col > 6) return false;
        if (scene.option("to:" + col) != null) {
            GameCraftNeoForgeClient.sendAction(scene, "to:" + col);
            return true;
        }
        List<GameOption> selectable = scene.options().stream()
                .filter(option -> option.id().startsWith("select:" + col + ":"))
                .sorted(Comparator.comparingInt(option -> Integer.parseInt(option.id().split(":")[2])))
                .toList();
        if (!selectable.isEmpty()) {
            // Map Z along the tableau cascade so clicking an upper face-up card selects the multi-card run!
            int total = Integer.parseInt(selectable.get(selectable.size() - 1).id().split(":")[2]) + 1;
            double zStep = total <= 1 ? 0.105 : Math.min(0.105, 1.44 / (total - 1));
            double relZ = z - (scene.z() - 0.44);
            GameOption best = selectable.get(selectable.size() - 1);
            double bestDist = Double.MAX_VALUE;
            for (GameOption candidate : selectable) {
                int idx = Integer.parseInt(candidate.id().split(":")[2]);
                double cardCenterZ = idx * zStep;
                double dist = Math.abs(relZ - cardCenterZ);
                if (dist <= bestDist) {
                    bestDist = dist;
                    best = candidate;
                }
            }
            GameCraftNeoForgeClient.sendAction(scene, best.id());
            return true;
        }
        if (scene.option("wt:" + col) != null) {
            GameCraftNeoForgeClient.sendAction(scene, "wt:" + col);
            return true;
        }
        return false;
    }

    private static boolean clickLudo(GameSceneState scene, double x, double z) {
        if (scene.option("roll") != null && Math.hypot(x - scene.x(), z - scene.z()) < 0.32) {
            GameCraftNeoForgeClient.sendAction(scene, "roll");
            return true;
        }
        GameOption status = scene.option("status");
        if (status == null) return false;
        int seat = activeLudoSeat(status);
        if (seat < 0) return false;
        String[] colors = {"Red", "Yellow", "Blue", "Green"};
        String tokenLine = status.description().stream().filter(line -> {
            String trimmed = line.replaceFirst("^>\\s*", "");
            return trimmed.regionMatches(true, 0, colors[seat], 0, colors[seat].length()) && trimmed.contains(":");
        }).findFirst().orElse(null);
        if (tokenLine == null) return false;
        int totalSeats = Math.max(2, (int) status.description().stream().filter(line ->
                line.matches("(?:>\\s*)?(Red|Yellow|Blue|Green)(?:\\s+•[^:]*)?:.*")).count());
        String[] positions = tokenLine.substring(tokenLine.indexOf(':') + 1).split(",\\s*");
        GameOption bestOption = null;
        double bestDist = 0.24;
        for (GameOption option : scene.options()) {
            if (!option.id().startsWith("token:")) continue;
            int token;
            try { token = Integer.parseInt(option.id().substring(6)); } catch (NumberFormatException ignored) { continue; }
            if (token < 0 || token >= positions.length) continue;
            double[] pt = ludoTokenCoords(seat, token, positions[token].trim(), totalSeats);
            if (pt == null) continue;
            double dist = Math.hypot(scene.x() + pt[0] - x, scene.z() + pt[1] - z);
            if (dist < bestDist) {
                bestDist = dist;
                bestOption = option;
            }
        }
        if (bestOption != null) {
            GameCraftNeoForgeClient.sendAction(scene, bestOption.id());
            return true;
        }
        return false;
    }

    private static double hexDistance(GameSceneState scene, String id, double x, double z) {
        String[] pair = id.substring(id.indexOf(':') + 1).split(",");
        if (pair.length != 2) return Double.MAX_VALUE;
        try {
            int q = Integer.parseInt(pair[0]);
            int r = Integer.parseInt(pair[1]);
            double px = scene.x() + HEX_SPACING * (Math.sqrt(3.0) * q + Math.sqrt(3.0) / 2.0 * r);
            double pz = scene.z() + HEX_SPACING * 1.5 * r;
            return Math.hypot(px - x, pz - z);
        } catch (NumberFormatException ignored) { return Double.MAX_VALUE; }
    }

    public record Visual(String key, String model, double x, double y, double z,
                         float scaleX, float scaleY, float scaleZ, float yaw) { }
    private record Motion(double fromX, double fromY, double fromZ,
                          double toX, double toY, double toZ, long startedAt) { }
}
