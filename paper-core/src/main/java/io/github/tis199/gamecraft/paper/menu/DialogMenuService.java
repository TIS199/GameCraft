package io.github.tis199.gamecraft.paper.menu;

import io.github.tis199.gamecraft.api.GameScheduler;
import io.github.tis199.gamecraft.api.MenuDefinition;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.api.MenuService;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Native PaperMC Dialog renderer for the platform-neutral MenuService API. */
public final class DialogMenuService implements MenuService {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final ClickCallback.Options SINGLE_USE = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(Duration.ofMinutes(5))
            .build();

    private final GameScheduler scheduler;

    public DialogMenuService(GameScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public void open(UUID playerId, MenuDefinition menu, Consumer<String> selectedOption) {
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline()) return;

            List<DialogBody> bodies = new ArrayList<>();
            List<ActionButton> buttons = new ArrayList<>();
            for (MenuOption option : menu.options()) {
                if (option.id().equals("status") || option.id().equals("board") || option.id().startsWith("info:")) {
                    bodies.add(DialogBody.plainMessage(MINI.deserialize(option.title())));
                    for (String line : option.description()) {
                        bodies.add(DialogBody.plainMessage(MINI.deserialize(line)));
                    }
                    continue;
                }
                Component label = MINI.deserialize(option.title());
                Component tooltip = joinDescription(option.description());
                ActionButton.Builder buttonBuilder = ActionButton.builder(label)
                        .width(200)
                        .action(DialogAction.customClick((view, audience) -> selectedOption.accept(option.id()), SINGLE_USE));
                if (tooltip != null) buttonBuilder.tooltip(tooltip);
                buttons.add(buttonBuilder.build());
            }

            DialogBase.Builder baseBuilder = DialogBase.builder(MINI.deserialize(menu.title()))
                    .canCloseWithEscape(true)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.CLOSE);
            if (!bodies.isEmpty()) baseBuilder.body(bodies);

            Dialog dialog;
            if (buttons.isEmpty()) {
                ActionButton close = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY))
                        .width(120)
                        .build();
                dialog = Dialog.create(factory -> factory.empty()
                        .base(baseBuilder.build())
                        .type(DialogType.notice(close)));
            } else {
                ActionButton exit = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY))
                        .width(120)
                        .build();
                int columns = buttons.size() >= 6 ? 2 : 1;
                dialog = Dialog.create(factory -> factory.empty()
                        .base(baseBuilder.build())
                        .type(DialogType.multiAction(buttons)
                                .columns(columns)
                                .exitAction(exit)
                                .build()));
            }
            player.showDialog(dialog);
        }, () -> { });
    }

    /** Shows an arbitrary native Paper Dialog on the player's owning scheduler thread. */
    public void show(UUID playerId, Dialog dialog) {
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline()) {
                player.showDialog(dialog);
            }
        }, () -> { });
    }

    public static ClickCallback.Options singleUseOptions() {
        return SINGLE_USE;
    }

    private static Component joinDescription(List<String> lines) {
        if (lines == null || lines.isEmpty()) return null;
        Component result = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) result = result.append(Component.newline());
            result = result.append(MINI.deserialize(lines.get(i)));
        }
        return result;
    }
}
