package io.github.tis199.gamecraft.mod;

import java.util.List;

/** Shared card rows and control positions for the Blackjack board renderers. */
public final class BlackjackBoard {
    public static final String HIDDEN_CARD = "Hidden";
    public static final double CONTROL_Z = 0.94;
    public static final List<Control> CONTROLS = List.of(
            new Control("hit", "solitaire-deck", -0.40),
            new Control("stand", "action-skip", 0.40),
            new Control("finish", "action-end", 0.0));

    private BlackjackBoard() { }

    public static List<Hand> hands(List<String> description) {
        return description.stream().filter(line -> line.startsWith("Dealer (") || line.startsWith("You ("))
                .map(line -> line.split(": ", 2))
                .filter(parts -> parts.length == 2 && !parts[1].isBlank())
                .map(parts -> new Hand(parts[0], List.of(parts[1].split(" +")), parts[0].startsWith("Dealer (")))
                .toList();
    }

    public record Hand(String label, List<String> cards, boolean dealer) {
        public double z() {
            return dealer ? -0.60 : 0.13;
        }

        public double cardX(int index) {
            double spacing = Math.min(0.38, 2.04 / Math.max(1, cards.size() - 1));
            return (index - (cards.size() - 1) / 2.0) * spacing;
        }
    }

    public record Control(String choice, String model, double x) { }
}
