package io.github.tis199.gamecraft.client;

import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Generated from the client mod's bundled GameCraft item-model assets (217 models). */
public final class ModelIdCatalog {
    private static final String[] MODEL_NAMES = new String[] {
            "action-buy", "action-cancel", "action-deal", "action-double", "action-end",
            "action-hit", "action-insurance", "action-skip", "action-split", "action-stand", "action-surrender",
            "blackjack-chip-10", "blackjack-chip-25", "blackjack-chip-50", "blackjack-chip-100", "blackjack-chip-250", "blackjack-shoe",
            "card-edge",
            "chair-blackjack", "chair-checkers", "chair-chess", "chair-chinese-checkers", "chair-generic", "chair-ludo", "chair-monopoly", "chair-solitaire", "chair-sudoku", "chair-uno",
            "checkers-black-king", "checkers-black-man", "checkers-red-king", "checkers-red-man",
            "chess-black-bishop", "chess-black-king", "chess-black-knight", "chess-black-pawn", "chess-black-queen", "chess-black-rook",
            "chess-move-marker", "chess-selected-marker", "chess-white-bishop", "chess-white-king", "chess-white-knight", "chess-white-pawn", "chess-white-queen", "chess-white-rook",
            "chinese-blue", "chinese-green", "chinese-orange", "chinese-purple", "chinese-red", "chinese-yellow",
            "dice", "dice-1", "dice-2", "dice-3", "dice-4", "dice-5", "dice-6", "gamecraft-control",
            "ludo-blue", "ludo-green", "ludo-red", "ludo-yellow",
            "monopoly-hotel", "monopoly-house", "monopoly-token-blue", "monopoly-token-green", "monopoly-token-purple", "monopoly-token-red", "monopoly-token-white", "monopoly-token-yellow",
            "solitaire-deck", "solitaire-slot",
            "table-blackjack", "table-checkers", "table-chess", "table-chinese-checkers", "table-generic", "table-leg", "table-ludo", "table-monopoly", "table-solitaire", "table-sudoku", "table-uno", "table-wood", "table-roulette", "chair-roulette", "roulette-wheel", "roulette-ball",
            "uno-call", "uno-draw-pile", "uno-pass", "uno-wild-blue", "uno-wild-green", "uno-wild-red", "uno-wild-yellow"
    };

    private ModelIdCatalog() { }

    public static List<Identifier> all() {
        ArrayList<Identifier> result = new ArrayList<>(217);
        for (String name : MODEL_NAMES) result.add(Identifier.fromNamespaceAndPath("gamecraft", name));
        for (int d = 1; d <= 9; d++) {
            result.add(Identifier.fromNamespaceAndPath("gamecraft", "sudoku-" + d));
            result.add(Identifier.fromNamespaceAndPath("gamecraft", "sudoku-clue-" + d));
        }
        for (int card = 0; card < 54; card++) result.add(Identifier.fromNamespaceAndPath("gamecraft", "uno-card-" + card));
        for (int card = 0; card < 52; card++) result.add(Identifier.fromNamespaceAndPath("gamecraft", "solitaire-card-" + card));
        return List.copyOf(result);
    }
}
