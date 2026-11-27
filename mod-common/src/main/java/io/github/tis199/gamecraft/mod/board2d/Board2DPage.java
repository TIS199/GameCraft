package io.github.tis199.gamecraft.mod.board2d;

import io.github.tis199.gamecraft.mod.ModDialogSpec;

import java.util.List;

/**
 * Platform-neutral Rhea-style 2D interactive board Dialog descriptor.
 * Rendered identically by Paper (Adventure + Paper Dialog) and Fabric/NeoForge (Vanilla Component + Dialog).
 */
public record Board2DPage(
        String titleMini,
        String headerMini,
        int canvasWidthPx,
        List<List<Span>> boardRows,
        String footerMini,
        List<ModDialogSpec.ButtonSpec> actionButtons
) {
    /**
     * One clickable/hoverable glyph or text run inside a 9px Rhea Dialog row.
     *
     * @param text         text or bitmap PUA glyphs
     * @param fontKey      font identifier (e.g. {@code gamecraft:board2d} or null for default font)
     * @param rgb          24-bit RGB color (-1 for white/default)
     * @param noShadow     true for bitmap sprites (matches Rhea {@code ShadowColor.none()})
     * @param clickCommand command executed when clicked (e.g. {@code /gc _choice ...}), or null
     * @param hoverMini    MiniMessage hover tooltip, or null
     */
    public record Span(
            String text,
            String fontKey,
            int rgb,
            boolean noShadow,
            String clickCommand,
            String hoverMini
    ) {
        public static Span sprite(String glyphs, String clickCommand, String hoverMini) {
            return new Span(glyphs, Board2DGlyphs.FONT_KEY, 0xFFFFFF, true, clickCommand, hoverMini);
        }

        public static Span spacer(double px) {
            return new Span(Board2DGlyphs.spaces(px), Board2DGlyphs.FONT_KEY, 0xFFFFFF, true, null, null);
        }
    }
}
