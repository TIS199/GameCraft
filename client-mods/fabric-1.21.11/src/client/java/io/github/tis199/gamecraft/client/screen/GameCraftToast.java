package io.github.tis199.gamecraft.client.screen;

import io.github.tis199.gamecraft.mod.text.MiniMessageParser;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.toast.Toast;
import net.minecraft.client.toast.ToastManager;
import net.minecraft.text.MutableText;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.StyleSpriteSource;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.List;
import java.util.Locale;

/** Clean headerless top-right GameCraft notification toast inspired by open-toast (Fabric 1.21.11). */
public final class GameCraftToast implements Toast {
    private static final long DISPLAY_MS = 3_800L;
    private static final int WIDTH = 196;

    private final Identifier iconTexture;
    private final Text titleText;
    private final Text subtitleText;
    private final boolean hasSubtitle;
    private final int subtitleLen;
    private final int accentColor;
    private Visibility visibility = Visibility.SHOW;

    public GameCraftToast(String iconModel, String title, String subtitle, int accentColor) {
        this.iconTexture = resolveTexture(iconModel);
        String t = title == null ? "GameCraft" : title;
        String s = subtitle == null ? "" : subtitle;
        this.accentColor = (accentColor | 0xFF000000);
        this.titleText = toStyled(t, this.accentColor & 0x00FFFFFF);
        this.subtitleText = toStyled(s, 0xE9ECEF);
        this.hasSubtitle = !s.isEmpty();
        this.subtitleLen = s.length();
    }

    @Override
    public Visibility getVisibility() {
        return visibility;
    }

    @Override
    public void update(ToastManager manager, long time) {
        visibility = time >= DISPLAY_MS ? Visibility.HIDE : Visibility.SHOW;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return subtitleLen > 28 ? 44 : 32;
    }

    @Override
    public void draw(DrawContext context, TextRenderer textRenderer, long startTime) {
        int h = getHeight();
        context.fill(0, 0, WIDTH, h, 0xF0141A22);
        context.fill(0, 0, 4, h, accentColor);
        int border = (accentColor & 0x00FFFFFF) | 0xAA000000;
        context.drawHorizontalLine(0, WIDTH - 1, 0, border);
        context.drawHorizontalLine(0, WIDTH - 1, h - 1, border);
        context.fill(WIDTH - 1, 0, WIDTH, h, border);

        int iconY = (h - 20) / 2;
        context.fill(7, iconY - 1, 29, iconY + 21, 0xFF0B0E13);
        context.drawTexture(RenderPipelines.GUI_TEXTURED, iconTexture, 8, iconY, 0.0f, 0.0f, 20, 20, 20, 20);

        List<OrderedText> titleLines = textRenderer.wrapLines(titleText, WIDTH - 38);
        if (!titleLines.isEmpty()) {
            context.drawTextWithShadow(textRenderer, titleLines.get(0), 34, hasSubtitle ? 6 : (h - 8) / 2, accentColor);
        }
        if (hasSubtitle) {
            List<OrderedText> lines = textRenderer.wrapLines(subtitleText, WIDTH - 38);
            int maxLines = h > 32 ? 2 : 1;
            for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
                context.drawTextWithShadow(textRenderer, lines.get(i), 34, 18 + i * 10, 0xFFE9ECEF);
            }
        }
    }

    private static Text toStyled(String raw, int defaultRgb) {
        MutableText root = Text.empty();
        for (MiniMessageParser.Span span : MiniMessageParser.parseForDisplay(raw, true)) {
            Style style = Style.EMPTY.withItalic(span.italic())
                    .withColor(span.rgb() >= 0 ? span.rgb() : defaultRgb);
            if (span.bold()) style = style.withBold(true);
            if (span.font() != null && !span.font().isBlank()) {
                Identifier fid = Identifier.tryParse(span.font());
                if (fid != null) style = style.withFont(new StyleSpriteSource.Font(fid));
            }
            root.append(Text.literal(span.text()).setStyle(style));
        }
        return root;
    }

    private static Identifier resolveTexture(String model) {
        String safe = (model == null || model.isBlank()) ? "gamecraft-control" : model.trim().toLowerCase(Locale.ROOT);
        if (!safe.matches("[a-z0-9_-]+")) safe = "gamecraft-control";
        if (safe.startsWith("chess-white-") || safe.startsWith("chess-black-")) {
            safe = "table-chess";
        }
        return Identifier.of("gamecraft", "textures/item/" + safe + ".png");
    }
}
