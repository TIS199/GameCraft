package io.github.tis199.gamecraft.mod.board2d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The betting grid and wheel coordinates shared by all eight 3D client builds. */
public final class RouletteBoard {
    public static final double WHEEL_X = coordinate(128);
    public static final double WHEEL_Z = coordinate(59);
    private static final double BALL_RADIUS = 0.32;
    private static final List<String> OUTSIDE = List.of("low", "even", "red", "black", "odd", "high");
    private static final List<Integer> WHEEL_ORDER = List.of(0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13,
            36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26);

    private RouletteBoard() {}

    public static String operation(String optionId) {
        if (!optionId.startsWith("r:")) return "";
        int delimiter = optionId.indexOf(':', 2);
        return delimiter < 0 ? "" : optionId.substring(delimiter + 1);
    }

    public static Area action(String operation, int chipIndex) {
        if (operation.startsWith("bet:")) return bet(operation.substring(4));
        if (operation.startsWith("chip:")) return new Area(20 + chipIndex * 17, 213, 16, 23);
        return switch (operation) {
            case "undo" -> new Area(164, 213, 30, 23);
            case "confirm" -> new Area(198, 213, 38, 23);
            default -> null;
        };
    }

    public static Area bet(String target) {
        if (target.equals("n0")) return new Area(20, 104, 18, 57);
        if (target.matches("n(?:[1-9]|[12][0-9]|3[0-6])")) {
            int number = Integer.parseInt(target.substring(1)) - 1;
            return new Area(38 + number / 3 * 15, 104 + (2 - number % 3) * 19, 15, 19);
        }
        if (target.matches("c[1-3]")) return new Area(218, 104 + (3 - (target.charAt(1) - '0')) * 19, 18, 19);
        if (target.matches("d[1-3]")) return new Area(38 + (target.charAt(1) - '1') * 60, 161, 60, 23);
        int outside = OUTSIDE.indexOf(target);
        return outside < 0 ? null : new Area(38 + outside * 30, 184, 30, 23);
    }

    public static String actionModel(String operation) {
        if (operation.startsWith("chip:")) {
            String value = operation.substring(5);
            return switch (value) {
                case "10", "25", "50", "100", "250" -> "blackjack-chip-" + value;
                default -> "gamecraft-control";
            };
        }
        return switch (operation) {
            case "confirm" -> "action-end";
            case "undo" -> "action-cancel";
            default -> null;
        };
    }

    public static String choiceAt(List<Option> options, double x, double z) {
        int chip = 0;
        for (Option option : options) {
            String operation = operation(option.id());
            Area area = action(operation, chip);
            if (operation.startsWith("chip:")) chip++;
            if (area != null && area.contains(x, z)) return option.id();
        }
        return null;
    }

    public static List<Piece> pieces(UUID scene, List<Option> options, WheelAnimation animation, long now) {
        List<Piece> pieces = new ArrayList<>();
        Option board = options.stream().filter(option -> option.id().equals("board")).findFirst().orElse(null);
        Wheel wheel = board == null ? null : animation.frame(scene, board.title(), now);
        pieces.add(new Piece("roulette-wheel", "roulette-wheel", WHEEL_X, 0, WHEEL_Z,
                0.9f, 0.9f, 0.9f, wheel == null ? 0 : wheel.yaw()));
        if (wheel != null) {
            pieces.add(new Piece("roulette-ball", "roulette-ball", wheel.ballX(), 0.094, wheel.ballZ(),
                    0.09f, 0.09f, 0.09f, 0));
        }
        if (board != null) {
            for (String wager : board.lines()) {
                Area area = bet(wager);
                if (area != null) pieces.add(new Piece("roulette-wager-" + wager, "blackjack-chip-25",
                        area.centerX(), 0, area.centerZ(), 0.14f, 0.13f, 0.14f, 0));
            }
        }
        int chip = 0;
        for (Option option : options) {
            String operation = operation(option.id());
            String model = actionModel(operation);
            if (model == null) continue;
            Area area = action(operation, chip);
            boolean isChip = operation.startsWith("chip:");
            if (isChip) chip++;
            if (isChip && option.title().startsWith("Selected:")) {
                pieces.add(new Piece("roulette-chip-selected", "chess-selected-marker", area.centerX(), 0.001, area.centerZ(),
                        0.16f, 0.03f, 0.16f, 0));
            }
            float size = isChip ? 0.24f : 0.31f;
            pieces.add(new Piece("roulette-" + operation, model, area.centerX(), 0.01, area.centerZ(), size, size, size, 0));
        }
        return pieces;
    }

    public record Option(String id, String title, List<String> lines) {}

    public record Piece(String key, String model, double x, double y, double z,
                        float scaleX, float scaleY, float scaleZ, float yaw) {}

    private static double coordinate(double pixel) {
        return (pixel - 128) * 3 / 256;
    }

    public record Area(int x, int z, int width, int height) {
        public double centerX() { return coordinate(x + width / 2.0); }
        public double centerZ() { return coordinate(z + height / 2.0); }

        public boolean contains(double dx, double dz) {
            return dx >= coordinate(x) && dx < coordinate(x + width)
                    && dz >= coordinate(z) && dz < coordinate(z + height);
        }
    }

    public record Wheel(float yaw, double ballX, double ballZ) {}

    public static final class WheelAnimation {
        private record Spin(int round, long receivedAt) {}
        private final Map<UUID, Spin> spins = new HashMap<>();

        public Wheel frame(UUID sessionId, String state, long now) {
            String[] fields = state.split(":", -1);
            if (fields.length != 3) return null;
            try {
                int round = Integer.parseInt(fields[0]);
                int pocket = Integer.parseInt(fields[1]);
                int duration = Integer.parseInt(fields[2]);
                int index = WHEEL_ORDER.indexOf(pocket);
                if (round < 1 || index < 0 || duration < 0 || duration > 8000) return null;
                Spin spin = spins.compute(sessionId, (id, old) ->
                        old != null && old.round() == round ? old : new Spin(round, now));
                double fraction = duration == 0 ? 1 : Math.clamp((double) (now - spin.receivedAt()) / duration, 0, 1);
                double remaining = Math.pow(1 - fraction, 3);
                double turn = 2 * Math.PI;
                double wheelAngle = -2 * turn * remaining;
                double ballAngle = index * turn / WHEEL_ORDER.size() - 5 * turn * remaining;
                return new Wheel((float) wheelAngle, WHEEL_X + BALL_RADIUS * Math.cos(ballAngle),
                        WHEEL_Z + BALL_RADIUS * Math.sin(ballAngle));
            } catch (NumberFormatException ex) {
                return null;
            }
        }

        public void clear(UUID sessionId) { spins.remove(sessionId); }
        public void clearAll() { spins.clear(); }
    }
}
