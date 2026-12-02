package io.github.tis199.gamecraft.geyser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Authoritative catalog of GameCraft custom item models shared between Paper (DataComponents.ITEM_MODEL)
 * and Geyser/Bedrock (CustomItemDefinition v2 + gamecraft-bedrock.mcpack).
 */
public final class GameCraftGeyserModels {
    public record ModelSpec(int customModelData, String javaModel, String bedrockSafeName, String displayName) {
        public String iconKey() {
            return "gamecraft_" + bedrockSafeName;
        }
    }

    private static final List<ModelSpec> ALL = buildCatalog();

    private GameCraftGeyserModels() { }

    public static List<ModelSpec> all() {
        return ALL;
    }

    private static List<ModelSpec> buildCatalog() {
        List<ModelSpec> entries = new ArrayList<>(221);
        String[] chessPieces = {"pawn", "knight", "bishop", "rook", "queen", "king"};
        for (int i = 0; i < chessPieces.length; i++) {
            add(entries, 100 + i, "chess-white-" + chessPieces[i]);
            add(entries, 106 + i, "chess-black-" + chessPieces[i]);
        }
        String[] checkers = {"red-man", "red-king", "black-man", "black-king"};
        for (int i = 0; i < checkers.length; i++) add(entries, 201 + i, "checkers-" + checkers[i]);

        String[] ludo = {"red", "yellow", "blue", "green"};
        for (int i = 0; i < ludo.length; i++) add(entries, 301 + i, "ludo-" + ludo[i]);

        String[] chinese = {"red", "yellow", "blue", "green", "purple", "orange"};
        for (int i = 0; i < chinese.length; i++) add(entries, 401 + i, "chinese-" + chinese[i]);

        add(entries, 501, "monopoly-house");
        add(entries, 505, "monopoly-hotel");
        String[] monopoly = {"red", "yellow", "blue", "green", "purple", "white"};
        for (int i = 0; i < monopoly.length; i++) add(entries, 506 + i, "monopoly-token-" + monopoly[i]);

        add(entries, 601, "uno-draw-pile");
        for (int v = 602; v < 656; v++) add(entries, v, "uno-card-" + (v - 602));
        add(entries, 658, "uno-call");
        add(entries, 659, "uno-pass");
        add(entries, 660, "table-wood");
        add(entries, 661, "uno-wild-red");
        add(entries, 662, "uno-wild-yellow");
        add(entries, 663, "uno-wild-green");
        add(entries, 664, "uno-wild-blue");
        add(entries, 665, "table-leg");
        add(entries, 666, "card-edge");

        add(entries, 700, "solitaire-slot");
        add(entries, 701, "solitaire-deck");
        for (int v = 702; v < 754; v++) add(entries, v, "solitaire-card-" + (v - 702));

        for (int v = 801; v < 810; v++) add(entries, v, "sudoku-" + (v - 800));
        for (int v = 811; v < 820; v++) add(entries, v, "sudoku-clue-" + (v - 810));

        add(entries, 900, "gamecraft-control");
        add(entries, 901, "dice");
        add(entries, 902, "chess-move-marker");
        add(entries, 903, "chess-selected-marker");
        add(entries, 904, "action-buy");
        add(entries, 905, "action-skip");
        add(entries, 906, "action-end");
        add(entries, 907, "action-cancel");

        String[] games = {"chess", "ludo", "chinese-checkers", "checkers", "monopoly", "uno", "solitaire", "sudoku", "blackjack", "generic"};
        for (int i = 0; i < games.length; i++) {
            add(entries, 910 + i, "table-" + games[i]);
            add(entries, 920 + i, "chair-" + games[i]);
        }
        for (int face = 1; face <= 6; face++) add(entries, 930 + face, "dice-" + face);

        // Blackjack chips, shoe, and action icons (1000..1016)
        add(entries, 1000, "blackjack-chip-10");
        add(entries, 1001, "blackjack-chip-25");
        add(entries, 1002, "blackjack-chip-50");
        add(entries, 1003, "blackjack-chip-100");
        add(entries, 1004, "blackjack-chip-250");
        add(entries, 1005, "blackjack-shoe");
        add(entries, 1010, "action-hit");
        add(entries, 1011, "action-stand");
        add(entries, 1012, "action-double");
        add(entries, 1013, "action-split");
        add(entries, 1014, "action-deal");
        add(entries, 1015, "action-insurance");
        add(entries, 1016, "action-surrender");
        add(entries, 1020, "table-roulette");
        add(entries, 1021, "chair-roulette");
        add(entries, 1022, "roulette-wheel");
        add(entries, 1023, "roulette-ball");

        entries.sort((a, b) -> Integer.compare(a.customModelData(), b.customModelData()));
        return Collections.unmodifiableList(entries);
    }

    private static void add(List<ModelSpec> out, int cmd, String javaModel) {
        String safe = javaModel.replace('-', '_');
        StringBuilder display = new StringBuilder();
        for (String part : javaModel.split("-")) {
            if (!display.isEmpty()) display.append(' ');
            if (part.equals("uno")) display.append("UNO");
            else display.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        out.add(new ModelSpec(cmd, javaModel, safe, display.toString()));
    }
}
