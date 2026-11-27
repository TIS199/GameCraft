package io.github.tis199.gamecraft.neoforge.client.screen;

import io.github.tis199.gamecraft.neoforge.client.GameCraftNeoForgeClient;
import io.github.tis199.gamecraft.neoforge.client.model.GameOption;
import io.github.tis199.gamecraft.neoforge.client.model.GameSceneState;
import io.github.tis199.gamecraft.neoforge.client.render.GameBoardRenderer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Card picker that shows the player's own UNO hand using the same card art as the table (NeoForge 1.21.11). */
public final class UnoHandScreen extends Screen {
    private final GameSceneState scene;
    private final List<GameOption> cards;
    private int firstVisible;
    private int cardWidth;
    private int cardHeight;
    private int columns;
    private int top;

    public UnoHandScreen(GameSceneState scene) {
        super(Component.literal("UNO • Your hand"));
        this.scene = scene;
        this.cards = new ArrayList<>(scene.options().stream()
                .filter(option -> option.id().startsWith("play:") || option.id().startsWith("hand:"))
                .toList());
    }

    @Override
    public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        this.renderTransparentBackground(context);
        context.fill(0, 0, width, height, 0xD9101711);
        context.fill(10, 10, width - 10, height - 10, 0xE8283025);
        context.renderOutline(10, 10, width - 20, height - 20, 0xFFB97A3D);
        context.drawCenteredString(font, "UNO • Your cards", width / 2, 22, 0xFFFFD76A);
        GameOption status = scene.option("status");
        context.drawCenteredString(font,
                status == null ? "Choose a playable card" : status.title(), width / 2, 38, 0xFFF4EFE5);

        int availableWidth = Math.max(1, width - 38);
        columns = Math.max(1, Math.min(8, availableWidth / 72));
        cardWidth = Math.max(28, Math.min(72, (availableWidth - (columns - 1) * 7) / columns));
        cardHeight = (int) Math.round(cardWidth * 1.40);
        int visibleRows = Math.max(1, (height - 106) / (cardHeight + 22));
        int visibleCount = Math.min(cards.size(), columns * visibleRows);
        firstVisible = Math.min(firstVisible, Math.max(0, cards.size() - visibleCount));
        top = 60;
        for (int shown = 0; shown < visibleCount; shown++) {
            int index = firstVisible + shown;
            GameOption option = cards.get(index);
            int column = shown % columns;
            int row = shown / columns;
            int x = (width - (columns * cardWidth + (columns - 1) * 7)) / 2 + column * (cardWidth + 7);
            int y = top + row * (cardHeight + 22);
            boolean playable = option.id().startsWith("play:");
            boolean hovered = mouseX >= x && mouseX < x + cardWidth && mouseY >= y && mouseY < y + cardHeight;
            if (hovered) context.fill(x - 3, y - 3, x + cardWidth + 3, y + cardHeight + 3, 0xFFFFD76A);
            context.fill(x - 1, y - 1, x + cardWidth + 1, y + cardHeight + 1, 0xFF111111);
            Identifier texture = cardTexture(option.title());
            context.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, cardWidth, cardHeight, cardWidth, cardHeight);
            if (!playable) context.fill(x, y, x + cardWidth, y + cardHeight, 0x66000000);
            context.drawCenteredString(font, shortLabel(option.title()), x + cardWidth / 2,
                    y + cardHeight + 5, playable ? 0xFFFFFFFF : 0xFF999999);
        }
        String footer = cards.isEmpty() ? "No cards in hand"
                : "Click a bright card to play  •  Wheel to browse";
        context.drawCenteredString(font, footer, width / 2, height - 27, 0xFFE7D9BE);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubleClick) {
        double mouseX = click.x();
        double mouseY = click.y();
        if (click.button() != 0) return super.mouseClicked(click, doubleClick);
        int availableWidth = Math.max(1, width - 38);
        columns = Math.max(1, Math.min(8, availableWidth / 72));
        cardWidth = Math.max(28, Math.min(72, (availableWidth - (columns - 1) * 7) / columns));
        cardHeight = (int) Math.round(cardWidth * 1.40);
        int visibleRows = Math.max(1, (height - 106) / (cardHeight + 22));
        int visibleCount = Math.min(cards.size(), columns * visibleRows);
        firstVisible = Math.max(0, Math.min(firstVisible, Math.max(0, cards.size() - visibleCount)));
        for (int shown = 0; shown < visibleCount; shown++) {
            int index = firstVisible + shown;
            if (index < 0 || index >= cards.size()) continue;
            int column = shown % columns;
            int row = shown / columns;
            int x = (width - (columns * cardWidth + (columns - 1) * 7)) / 2 + column * (cardWidth + 7);
            int y = 60 + row * (cardHeight + 22);
            if (mouseX < x || mouseX >= x + cardWidth || mouseY < y || mouseY >= y + cardHeight) continue;
            GameOption option = cards.get(index);
            if (option.id().startsWith("play:")) {
                GameCraftNeoForgeClient.sendAction(scene, option.id());
                onClose();
            }
            return true;
        }
        return super.mouseClicked(click, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int step = Math.max(1, columns);
        firstVisible = Math.max(0, Math.min(Math.max(0, cards.size() - step), firstVisible - (int) Math.signum(verticalAmount) * step));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static Identifier cardTexture(String title) {
        String label = title.replaceFirst("^(Play|Hold)\\s+", "");
        String model = GameBoardRenderer.unoModel(label);
        return Identifier.fromNamespaceAndPath("gamecraft", "textures/item/" + model + ".png");
    }

    private static String shortLabel(String title) {
        String label = title.replaceFirst("^(Play|Hold)\\s+", "");
        return label.length() > 18 ? label.substring(0, 17) + "…" : label;
    }
}
