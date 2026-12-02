package io.github.tis199.gamecraft.roulette;

import java.util.Locale;
import java.util.Set;

record RouletteBet(String target, int amount) {
    static final int POCKETS = 37;
    static final Set<Integer> RED = Set.of(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36);

    long payout(int pocket) {
        if (target.startsWith("n")) return target.equals("n" + pocket) ? 36L * amount : 0;
        if (pocket == 0) return 0;
        return switch (target) {
            case "red" -> RED.contains(pocket) ? 2L * amount : 0;
            case "black" -> !RED.contains(pocket) ? 2L * amount : 0;
            case "odd" -> pocket % 2 == 1 ? 2L * amount : 0;
            case "even" -> pocket % 2 == 0 ? 2L * amount : 0;
            case "low" -> pocket <= 18 ? 2L * amount : 0;
            case "high" -> pocket >= 19 ? 2L * amount : 0;
            case "d1", "d2", "d3" -> target.charAt(1) - '1' == (pocket - 1) / 12 ? 3L * amount : 0;
            case "c1", "c2", "c3" -> target.charAt(1) - '1' == (pocket - 1) % 3 ? 3L * amount : 0;
            default -> 0;
        };
    }

    static String color(int pocket) {
        return pocket == 0 ? "green" : RED.contains(pocket) ? "red" : "black";
    }

    static String title(String target) {
        return switch (target) {
            case "low" -> "1–18";
            case "high" -> "19–36";
            case "d1", "d2", "d3" -> "Dozen " + target.charAt(1);
            case "c1", "c2", "c3" -> "Column " + target.charAt(1);
            default -> target.startsWith("n") ? target.substring(1) : target.toUpperCase(Locale.ROOT);
        };
    }
}
