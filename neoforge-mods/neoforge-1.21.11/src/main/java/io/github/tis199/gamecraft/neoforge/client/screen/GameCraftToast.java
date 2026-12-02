package io.github.tis199.gamecraft.neoforge.client.screen;

import io.github.tis199.gamecraft.mod.text.MiniMessageParser;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Locale;

/** Clean headerless top-right GameCraft notification toast inspired by open-toast (NeoForge 1.21.11). */
public final class GameCraftToast implements Toast {
    private static final long DISPLAY_MS = 3_800L;
    private static final int WIDTH = 196;

    private final Identifier iconTexture;
    private final Component titleComponent;
    private final Component subtitleComponent;
    private final boolean hasSubtitle;
    private final int subtitleLen;
    private final int accentColor;
    private Visibility visibility = Visibility.SHOW;

    public GameCraftToast(String iconModel, String title, String subtitle, int accentColor) {
        this.iconTexture = resolveTexture(iconModel);
        String t = title == null ? "GameCraft" : title;
        String s = subtitle == null ? "" : subtitle;
        this.accentColor = (accentColor | 0xFF000000);
        this.titleComponent = toStyled(t, this.accentColor & 0x00FFFFFF);
        this.subtitleComponent = toStyled(s, 0xE9ECEF);
        this.hasSubtitle = !s.isEmpty();
        this.subtitleLen = s.length();
    }

    @Override
    public Visibility getWantedVisibility() {
        return visibility;
    }

    @Override
    public void update(ToastManager manager, long time) {
        visibility = time >= DISPLAY_MS ? Visibility.HIDE : Visibility.SHOW;
    }

    @Override
    public int width() {
        return WIDTH;
    }

    @Override
    public int height() {
        return subtitleLen > 28 ? 44 : 32;
    }

    @Override
    public void render(GuiGraphics context, Font font, long startTime) {
        int h = height();
        context.fill(0, 0, WIDTH, h, 0xF0141A22);
        context.renderOutline(0, 0, WIDTH, h, (accentColor & 0x00FFFFFF) | 0xAA000000);
        context.fill(0, 0, 4, h, accentColor);

        int iconY = (h - 20) / 2;
        context.fill(7, iconY - 1, 29, iconY + 21, 0xFF0B0E13);
        context.blit(RenderPipelines.GUI_TEXTURED, iconTexture, 8, iconY, 0.0f, 0.0f, 20, 20, 20, 20);

        List<FormattedCharSequence> titleLines = font.split(titleComponent, WIDTH - 38);
        if (!titleLines.isEmpty()) {
            context.drawString(font, titleLines.get(0), 34, hasSubtitle ? 6 : (h - 8) / 2, accentColor, true);
        }
        if (hasSubtitle) {
            List<FormattedCharSequence> lines = font.split(subtitleComponent, WIDTH - 38);
            int maxLines = h > 32 ? 2 : 1;
            for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
                context.drawString(font, lines.get(i), 34, 18 + i * 10, 0xFFE9ECEF, true);
            }
        }
    }

    private static Component toStyled(String raw, int defaultRgb) {
        MutableComponent root = Component.empty();
        for (MiniMessageParser.Span span : MiniMessageParser.parseForDisplay(raw, true)) {
            Style style = Style.EMPTY.withItalic(span.italic())
                    .withColor(span.rgb() >= 0 ? span.rgb() : defaultRgb);
            if (span.bold()) style = style.withBold(true);
            if (span.font() != null && !span.font().isBlank()) {
                Identifier fid = Identifier.tryParse(span.font());
                if (fid != null) style = style.withFont(new FontDescription.Resource(fid));
            }
            root.append(Component.literal(span.text()).setStyle(style));
        }
        return root;
    }

    private static Identifier resolveTexture(String model) {
        String safe = (model == null || model.isBlank()) ? "gamecraft-control" : model.trim().toLowerCase(Locale.ROOT);
        if (!safe.matches("[a-z0-9_-]+")) safe = "gamecraft-control";
        if (safe.startsWith("chess-white-") || safe.startsWith("chess-black-")) {
            safe = "table-chess";
        }
        return Identifier.fromNamespaceAndPath("gamecraft", "textures/item/" + safe + ".png");
    }
}
