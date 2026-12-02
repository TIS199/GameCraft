package io.github.tis199.gamecraft.mod.board2d;

/**
 * Exact PUA glyph addresses matching {@code resource-packs/scripts/generate_2d_and_flags.py} and
 * {@code assets/gamecraft/font/board2d.json} 1:1.
 *
 * <p>Uses Rhea's pixel-exact spacing glyphs ({@code U+F000..U+F017}) so multi-strip 9px rows
 * tile seamlessly inside native Minecraft Dialogs with 100% clickable hitboxes and zero gaps.
 */
public final class Board2DGlyphs {
    public static final String FONT_KEY = "gamecraft:board2d";
    public static final String FLAGS_FONT_KEY = "gamecraft:flags";
    public static final String ICONS_FONT_KEY = "gamecraft:icons";

    // Rhea spacing glyphs (exact match to Rhea.java & generate_2d_and_flags.py)
    public static final char MINUS_ONE = '\uF000';
    private static final int[] NEGATIVE_WIDTHS = {512, 256, 128, 64, 32, 16, 8, 4, 2, 1};
    private static final char[] NEGATIVE_GLYPHS = {'\uF001', '\uF002', '\uF003', '\uF004', '\uF005',
            '\uF006', '\uF007', '\uF008', '\uF009', '\uF000'};
    private static final int[] POSITIVE_WIDTHS = {512, 256, 128, 64, 32, 16, 8, 4, 2, 1};
    private static final char[] POSITIVE_GLYPHS = {'\uF013', '\uF012', '\uF011', '\uF010', '\uF00F',
            '\uF00E', '\uF00D', '\uF00C', '\uF00B', '\uF00A'};
    private static final char MINUS_HALF = '\uF014';
    private static final char PLUS_HALF = '\uF015';
    private static final char MINUS_QUARTER = '\uF016';
    private static final char PLUS_QUARTER = '\uF017';

    // 18x18 sprites -> 2 strips (strip 0 = top 18x9, strip 1 = bottom 18x9)
    public static final int CHESS_BG_BASE = 0xE000;      // 0:L, 1:D, 2:selL, 3:selD, 4:movL, 5:movD, 6:capL, 7:capD
    public static final int CHESS_PIECE_BASE = 0xE010;   // 0..5: W P,N,B,R,Q,K; 6..11: B p,n,b,r,q,k
    public static final int CHECKERS_BASE = 0xE030;      // 0:L, 1:D, 2:selD, 3:movD, 4:rMan, 5:rKing, 6:bMan, 7:bKing
    public static final int SUDOKU_BASE = 0xE040;        // 0:bg0, 1:bg1, 2:sel, 3..11:clue1..9, 12..20:play1..9, 21:keyBg, 22:keyBack, 23:keyClr
    public static final int MONOPOLY_BASE = 0xE070;      // 0..3:corners, 4..11:groups, 12..15:RR/?/CH/$, 16:felt, 17:house, 18..23:tokens, 24..29:dice1..6, 30:BUY, 31:END

    // 9x9 sprites -> 1 strip (already 9px tall)
    public static final int LUDO_BASE = 0xE0C0;          // 0:track, 1:star, 2..5:yards, 6..9:home, 10..13:pads, 14:center, 15..18:tokens, 19:legal, 20:rollGlow, 21..26:dice1..6, 27:bg
    public static final int CHINESE_BASE = 0xE0E0;       // 0:wood, 1:hole, 2..7:marbles, 8:sel, 9:hop, 10:cancel, 11:centerWood

    // 20x27 card sprites -> 3 strips (strip 0 = top 20x9, strip 1 = mid 20x9, strip 2 = bot 20x9)
    public static final int UNO_BASE = 0xE100;           // 0..53:cards, 54:back, 55:slot, 56:playGlow, 57:selGlow, 58:UNO, 59:PASS, 60..63:wild R/Y/G/B
    public static final int SOLITAIRE_BASE = 0xE200;     // 0..51:cards, 52:back, 53:slot, 54:targetGlow, 55:selGlow, 56:cancel, 57:aceSlot
    public static final int BLACKJACK_BASE = 0xE300;     // 0:felt, 1:HIT, 2:STAY, 3:2X, 4:SPLIT, 5:DEAL, 6:INS, 7:FOLD, 8..12:chips($10..$250), 13:REBET

    private Board2DGlyphs() { }

    public static char strip2(int base, int spriteIndex, int strip) {
        return (char) (base + spriteIndex * 2 + strip);
    }

    public static char strip3(int base, int spriteIndex, int strip) {
        return (char) (base + spriteIndex * 3 + strip);
    }

    public static char single(int base, int spriteIndex) {
        return (char) (base + spriteIndex);
    }

    /** Renders a single bitmap tile advancing horizontally by exactly {@code tileWidth} px (compensating MC +1 kerning). */
    public static String tile(char glyph) {
        return "" + glyph + MINUS_ONE;
    }

    /** Layers one or more overlay glyphs pixel-exact on top of {@code baseGlyph}, advancing by exactly {@code tileWidth} px. */
    public static String layered(int tileWidth, char baseGlyph, char... overlays) {
        StringBuilder sb = new StringBuilder();
        sb.append(baseGlyph);
        String back = spaces(-(tileWidth + 1));
        for (char ov : overlays) {
            if (ov == 0) continue;
            sb.append(back).append(ov);
        }
        sb.append(MINUS_ONE);
        return sb.toString();
    }

    /** Rhea quarter-pixel spacing encoder ({@code U+F000..U+F017}). */
    public static String spaces(double pixels) {
        int totalQuarters = (int) Math.round(Math.abs(pixels) * 4.0);
        if (totalQuarters == 0) return "";
        int remaining = totalQuarters / 4;
        int quarter = totalQuarters % 4;
        int[] widths = pixels < 0 ? NEGATIVE_WIDTHS : POSITIVE_WIDTHS;
        char[] glyphs = pixels < 0 ? NEGATIVE_GLYPHS : POSITIVE_GLYPHS;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < widths.length; i++) {
            while (remaining >= widths[i]) {
                out.append(glyphs[i]);
                remaining -= widths[i];
            }
        }
        if (quarter >= 2) out.append(pixels < 0 ? MINUS_HALF : PLUS_HALF);
        if ((quarter & 1) != 0) out.append(pixels < 0 ? MINUS_QUARTER : PLUS_QUARTER);
        return out.toString();
    }
}
