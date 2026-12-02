package io.github.tis199.gamecraft.paper.menu;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.ModDialogSpec;
import io.github.tis199.gamecraft.mod.board2d.Board2DPage;
import io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PaperMC Dialog renderer for GameCraft's Rhea-engine 2D interactive board pages.
 */
public final class PaperBoard2DRenderer {
    private static final ClickCallback.Options BOARD_CLICK_OPTIONS = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES)
            .lifetime(Duration.ofMinutes(5))
            .build();

    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;
    private final Map<UUID, Long> lastClickNanos = new ConcurrentHashMap<>();

    public PaperBoard2DRenderer(GameCraftPlugin plugin, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
    }

    public void showBoard(Player player, GameSession session, String title,
                          List<MenuOption> options, String actionType, boolean yourTurn) {
        if (player == null || !player.isOnline() || session == null || session.state() != GameSessionState.IN_PROGRESS) {
            return;
        }
        UUID playerId = player.getUniqueId();
        UUID sessionId = session.sessionId();
        boolean modded = plugin.boardService() != null && plugin.boardService().isClientModReady(playerId);
        String playersLine = buildFlaggedMatchLine(session, playerId);
        boolean flipBoard = "chess".equals(session.moduleId()) && session.seatOf(playerId) == 1;
        Board2DPage page = Rhea2DBoardEngine.render(
                sessionId, session.moduleId(), title, options, actionType, yourTurn, modded, playersLine, flipBoard);

        List<DialogBody> bodies = new ArrayList<>();
        if (page.headerMini() != null && !page.headerMini().isBlank()) {
            bodies.add(DialogBody.plainMessage(parse(playerId, page.headerMini()), Math.max(320, page.canvasWidthPx() + 90)));
        }

        if (!page.boardRows().isEmpty()) {
            Component boardBody = Component.empty().shadowColor(ShadowColor.none());
            for (int r = 0; r < page.boardRows().size(); r++) {
                Component line = Component.empty();
                for (Board2DPage.Span span : page.boardRows().get(r)) {
                    Component part = Component.text(span.text(),
                            span.rgb() >= 0 ? TextColor.color(span.rgb()) : NamedTextColor.WHITE);
                    if (span.fontKey() != null && !span.fontKey().isBlank()) {
                        part = part.font(Key.key(span.fontKey()));
                    }
                    if (span.noShadow()) {
                        part = part.shadowColor(ShadowColor.none());
                    }
                    if (span.hoverMini() != null && !span.hoverMini().isBlank()) {
                        part = part.hoverEvent(HoverEvent.showText(parse(playerId, span.hoverMini())));
                    }
                    if (span.clickCommand() != null && !span.clickCommand().isBlank()) {
                        String cmd = span.clickCommand();
                        part = part.clickEvent(ClickEvent.callback(audience -> {
                            if (audience instanceof Player clicked && clicked.getUniqueId().equals(playerId)) {
                                executeBoardCommand(clicked, sessionId, cmd);
                            }
                        }, BOARD_CLICK_OPTIONS));
                    }
                    line = line.append(part);
                }
                boardBody = boardBody.append(line);
                if (r + 1 < page.boardRows().size()) {
                    boardBody = boardBody.append(Component.newline());
                }
            }
            bodies.add(DialogBody.plainMessage(boardBody, Math.min(1024, page.canvasWidthPx() + 24)));
        }

        if (page.footerMini() != null && !page.footerMini().isBlank()) {
            bodies.add(DialogBody.plainMessage(parse(playerId, page.footerMini()), Math.max(320, page.canvasWidthPx() + 90)));
        }

        List<ActionButton> buttons = new ArrayList<>();
        ActionButton exitBtn = null;
        for (ModDialogSpec.ButtonSpec b : page.actionButtons()) {
            ActionButton.Builder ab = ActionButton.builder(parse(playerId, b.labelMini())).width(b.width());
            if (b.tooltipMini() != null && !b.tooltipMini().isBlank()) {
                ab.tooltip(parse(playerId, b.tooltipMini()));
            }
            if (b.command() == null || b.command().isBlank()) {
                ab.action(DialogAction.staticAction(ClickEvent.callback(audience -> {
                    if (audience instanceof Player clicked && clicked.getUniqueId().equals(playerId)) {
                        if (plugin.boardService() != null) plugin.boardService().mark2DClosed(playerId);
                        scheduler.runForEntity(playerId, clicked::closeDialog, () -> { });
                    }
                }, BOARD_CLICK_OPTIONS)));
                exitBtn = ab.build();
            } else {
                String cmd = b.command();
                ab.action(DialogAction.staticAction(ClickEvent.callback(audience -> {
                    if (audience instanceof Player clicked && clicked.getUniqueId().equals(playerId)) {
                        executeBoardCommand(clicked, sessionId, cmd);
                    }
                }, BOARD_CLICK_OPTIONS)));
                buttons.add(ab.build());
            }
        }
        ActionButton finalExit = exitBtn != null ? exitBtn
                : ActionButton.builder(Component.text("Close", NamedTextColor.GRAY)).width(120)
                        .action(DialogAction.staticAction(ClickEvent.callback(audience -> {
                            if (audience instanceof Player clicked && clicked.getUniqueId().equals(playerId)) {
                                if (plugin.boardService() != null) plugin.boardService().mark2DClosed(playerId);
                                scheduler.runForEntity(playerId, clicked::closeDialog, () -> { });
                            }
                        }, BOARD_CLICK_OPTIONS))).build();

        DialogBase base = DialogBase.builder(parse(playerId, page.titleMini()))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(bodies)
                .build();

        Dialog dialog;
        if (buttons.isEmpty()) {
            dialog = Dialog.create(factory -> factory.empty().base(base).type(DialogType.notice(finalExit)));
        } else {
            int cols = Math.min(4, Math.max(1, buttons.size()));
            dialog = Dialog.create(factory -> factory.empty().base(base)
                    .type(DialogType.multiAction(buttons).columns(cols).exitAction(finalExit).build()));
        }
        player.showDialog(dialog);
    }

    private Component parse(UUID playerId, String mini) {
        return plugin.miniMessage().parse(mini, playerId);
    }

    private void executeBoardCommand(Player player, UUID expectedSessionId, String cmd) {
        UUID playerId = player.getUniqueId();
        long now = System.nanoTime();
        Long prev = lastClickNanos.get(playerId);
        if (prev != null && now - prev < 60_000_000L) return;
        lastClickNanos.put(playerId, now);

        if (cmd.startsWith("/gc _choice ")) {
            String[] parts = cmd.substring("/gc _choice ".length()).split(" ", 3);
            if (parts.length == 3) {
                scheduler.runGlobal(() -> {
                    try {
                        UUID sid = UUID.fromString(parts[0]);
                        if (!sid.equals(expectedSessionId)) return;
                        GameSession active = plugin.services().sessions().getSession(sid).orElse(null);
                        if (active == null || active.state() != GameSessionState.IN_PROGRESS) return;
                        if (plugin.boardService().isValidChoice(sid, playerId, parts[1], parts[2])) {
                            active.sendAction(new GameAction(parts[1], playerId, Map.of("choice", parts[2])));
                        }
                    } catch (IllegalArgumentException ignored) { }
                });
            }
            return;
        }
        if (cmd.equals("/gc forfeit")) {
            scheduler.runForEntity(playerId, () -> {
                player.closeDialog();
                if (plugin.sessionManager() != null) {
                    plugin.sessionManager().forfeitPlayer(player, "forfeited the match");
                }
            }, () -> { });
            return;
        }
        if (cmd.startsWith("/gc mode ")) {
            String mode = cmd.substring("/gc mode ".length()).trim();
            scheduler.runForEntity(playerId, () -> {
                player.closeDialog();
                if (plugin.command() != null) {
                    plugin.command().handleModeSwitch(player, mode);
                }
            }, () -> { });
        }
    }

    private String buildFlaggedMatchLine(GameSession session, UUID viewerId) {
        if (plugin.flagService() == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < session.players().size(); i++) {
            UUID pid = session.players().get(i);
            if (i > 0) sb.append(" <dark_gray>vs</dark_gray> ");
            String name = session.playerName(pid);
            String badge = plugin.flagService().formatPlayerMiniForViewer(pid, name, viewerId);
            if (pid.equals(viewerId)) {
                sb.append("<#51CF66><bold>").append(badge).append(" (You)</bold></#51CF66>");
            } else {
                sb.append("<#FFD43B>").append(badge).append("</#FFD43B>");
            }
        }
        if (session.isComputerOpponent()) {
            sb.append(" <dark_gray>vs</dark_gray> <#E599F7>🤖 Computer (")
                    .append(plugin.miniMessage().escape(session.difficulty()))
                    .append(")</#E599F7>");
        }
        var timerCfg = io.github.tis199.gamecraft.api.MatchTimerConfig.fromProperties(session.properties(), session.moduleId());
        if (timerCfg.isTimed()) {
            sb.append(" <dark_gray>•</dark_gray> <#FFD43B>⏱ ")
                    .append(plugin.miniMessage().escape(timerCfg.summaryLabel(session.moduleId()))).append("</#FFD43B>");
        }
        return sb.toString();
    }
}
