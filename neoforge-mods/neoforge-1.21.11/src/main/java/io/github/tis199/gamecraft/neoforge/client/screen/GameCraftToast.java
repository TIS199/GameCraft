package io.github.tis199.gamecraft.neoforge.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Locale;

/** Clean headerless top-right GameCraft notification toast inspired by open-toast (NeoForge 1.21.11). */
public final class GameCraftToast implements Toast {
    private static final long DISPLAY_MS = 3_800L;
    private static final int WIDTH = 188;

    private final Identifier iconTexture;
    private final String title;
    private final String subtitle;
    private final int accentColor;
    private Visibility visibility = Visibility.SHOW;

    public GameCraftToast(String iconModel, String title, String subtitle, int accentColor) {
        this.iconTexture = resolveTexture(iconModel);
        this.title = title == null ? "GameCraft" : title;
        this.subtitle = subtitle == null ? "" : subtitle;
        this.accentColor = (accentColor | 0xFF000000);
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
        return subtitle.length() > 28 ? 44 : 32;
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

        String clippedTitle = font.plainSubstrByWidth(title, WIDTH - 38);
        context.drawString(font, clippedTitle, 34, subtitle.isEmpty() ? (h - 8) / 2 : 6, accentColor, true);
        if (!subtitle.isEmpty()) {
            List<FormattedCharSequence> lines = font.split(Component.literal(subtitle), WIDTH - 38);
            int maxLines = h > 32 ? 2 : 1;
            for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
                context.drawString(font, lines.get(i), 34, 18 + i * 10, 0xFFE9ECEF, true);
            }
        }
    }

    private static Identifier resolveTexture(String model) {
        String safe = (model == null || model.isBlank()) ? "gamecraft-control" : model.toLowerCase(Locale.ROOT);
        if (safe.startsWith("chess-white-") || safe.startsWith("chess-black-")) {
            safe = "table-chess";
        }
        return Identifier.fromNamespaceAndPath("gamecraft", "textures/item/" + safe + ".png");
    }
}
