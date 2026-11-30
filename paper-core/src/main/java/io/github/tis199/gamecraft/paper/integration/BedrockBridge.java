package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.menu.DialogMenuService;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.cumulus.util.FormImage;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.geyser.api.GeyserApi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Full Bedrock / Geyser / Floodgate gameplay bridge for Paper.
 * Allows Bedrock players to play all 8 GameCraft games solo, vs CPU, or cross-play with Java players
 * using Cumulus SimpleForms (with custom Bedrock .mcpack item icons) or Geyser-translated Paper Dialogs.
 */
public final class BedrockBridge {
    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;

    public BedrockBridge(GameCraftPlugin plugin, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("bedrock.enabled", true);
    }

    /** Bedrock / Floodgate strictly plays via 3D tables + Cumulus Forms with the Bedrock resource pack required. */
    public boolean isResourcePackRequired() {
        return plugin.getConfig().getBoolean("bedrock.require-resource-pack", true);
    }

    /**
     * Detects Bedrock players whether Geyser/Floodgate runs directly on Paper OR on a front-end Velocity/Bungee proxy.
     */
    public boolean isBedrockPlayer(UUID playerId) {
        if (playerId == null || !isEnabled()) return false;
        if (isFloodgateXuidUuid(playerId)) return true;
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("floodgate")
                    && FloodgateApi.getInstance().isFloodgatePlayer(playerId)) {
                return true;
            }
        } catch (NoClassDefFoundError | RuntimeException ignored) { }
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot")
                    && GeyserApi.api().isBedrockPlayer(playerId)) {
                return true;
            }
        } catch (NoClassDefFoundError | RuntimeException ignored) { }
        return false;
    }

    /** Standard Floodgate/Geyser XUID-derived UUIDs always have MSB == 0 (00000000-0000-0000-...). */
    public static boolean isFloodgateXuidUuid(UUID playerId) {
        return playerId != null && playerId.getMostSignificantBits() == 0L;
    }

    /** Called automatically on turn updates when bedrock.auto-open-forms is enabled, or on-demand via hotbar Slot 2. */
    public void sendBoardForm(Player player, GameSession session, String title,
                              List<MenuOption> options, String actionType, boolean yourTurn) {
        if (player == null || !player.isOnline() || session == null || session.state() != GameSessionState.IN_PROGRESS) {
            return;
        }
        MenuOption status = options.stream()
                .filter(o -> o.id().equals("status") || o.id().equals("board"))
                .findFirst().orElse(null);
        List<MenuOption> actions = playableOptions(options, yourTurn);
        boolean flipChess = "chess".equals(session.moduleId()) && session.seatOf(player.getUniqueId()) == 1;
        String bodyText = formatBoardSummary(session.moduleId(), title, status, yourTurn, actions.size(), flipChess);

        if (trySendCumulusForm(player.getUniqueId(), session, title, bodyText, actions, actionType)) {
            return;
        }
        // Fallback for proxy-only Geyser setups without Floodgate-Spigot: Geyser 2.11+ translates Paper Dialogs to Bedrock Forms!
        openFallbackDialog(player, session, title, bodyText, actions, actionType);
    }

    private boolean trySendCumulusForm(UUID playerId, GameSession session, String title,
                                       String bodyText, List<MenuOption> actions, String actionType) {
        try {
            boolean floodgateReady = Bukkit.getPluginManager().isPluginEnabled("floodgate");
            boolean geyserReady = Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot");
            if (!floodgateReady && !geyserReady) return false;

            SimpleForm.Builder form = SimpleForm.builder()
                    .title("GameCraft • " + (title == null || title.isBlank() ? session.moduleId() : title))
                    .content(bodyText);

            List<String> choiceIds = new ArrayList<>();
            for (MenuOption opt : actions) {
                choiceIds.add(opt.id());
                String label = opt.title();
                if (!opt.description().isEmpty() && !opt.description().get(0).isBlank()) {
                    label = label + "\n§7" + opt.description().get(0);
                }
                String iconPath = iconPathForOption(session.moduleId(), opt);
                if (iconPath != null) {
                    form.button(label, FormImage.Type.PATH, iconPath);
                } else {
                    form.button(label);
                }
            }
            choiceIds.add("__close__");
            form.button("Look at Table (Use Slot 3 to Re-open)");

            UUID sessionId = session.sessionId();
            form.validResultHandler(response -> {
                int idx = response.clickedButtonId();
                if (idx < 0 || idx >= choiceIds.size()) return;
                String chosen = choiceIds.get(idx);
                if ("__close__".equals(chosen)) return;
                scheduler.runGlobal(() -> {
                    GameSession active = plugin.services().sessions().getSession(sessionId).orElse(null);
                    if (active == null || active.state() != GameSessionState.IN_PROGRESS) return;
                    if (plugin.boardService().isValidChoice(sessionId, playerId, actionType, chosen)) {
                        active.sendAction(new GameAction(actionType, playerId, Map.of("choice", chosen)));
                    }
                });
            });

            if (floodgateReady && FloodgateApi.getInstance().isFloodgatePlayer(playerId)) {
                return FloodgateApi.getInstance().sendForm(playerId, form.build());
            }
            if (geyserReady && GeyserApi.api().isBedrockPlayer(playerId)) {
                return GeyserApi.api().sendForm(playerId, form.build());
            }
        } catch (NoClassDefFoundError | RuntimeException exception) {
            plugin.getLogger().fine("Cumulus form dispatch unavailable, falling back to Paper Dialog: " + exception.getMessage());
        }
        return false;
    }

    private void openFallbackDialog(Player player, GameSession session, String title,
                                    String bodyText, List<MenuOption> actions, String actionType) {
        UUID playerId = player.getUniqueId();
        UUID sessionId = session.sessionId();
        String safeTitle = (title == null || title.isBlank()) ? session.moduleId() : title;
        List<DialogBody> body = new ArrayList<>();
        for (String paragraph : bodyText.split("\n\n")) {
            if (!paragraph.isBlank()) {
                body.add(DialogBody.plainMessage(LegacyComponentSerializer.legacySection().deserialize(paragraph)));
            }
        }
        ActionButton closeBtn = ActionButton.builder(Component.text("Close (Use Slot 3 to Re-open)", NamedTextColor.GRAY))
                .width(180)
                .build();
        if (actions.isEmpty()) {
            Dialog notice = Dialog.create(factory -> factory.empty()
                    .base(DialogBase.builder(Component.text("GameCraft • " + safeTitle, NamedTextColor.GOLD))
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.CLOSE)
                            .body(body)
                            .build())
                    .type(DialogType.notice(closeBtn)));
            player.showDialog(notice);
            return;
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (MenuOption opt : actions) {
            String choice = opt.id();
            buttons.add(ActionButton.builder(Component.text(opt.title(), NamedTextColor.YELLOW))
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        GameSession active = plugin.services().sessions().getSession(sessionId).orElse(null);
                        if (active == null || active.state() != GameSessionState.IN_PROGRESS) return;
                        if (plugin.boardService().isValidChoice(sessionId, playerId, actionType, choice)) {
                            active.sendAction(new GameAction(actionType, playerId, Map.of("choice", choice)));
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        }
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("GameCraft • " + safeTitle, NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons)
                        .columns(2)
                        .exitAction(closeBtn)
                        .build()));
        player.showDialog(dialog);
    }

    public static List<MenuOption> playableOptions(List<MenuOption> options, boolean yourTurn) {
        if (!yourTurn) return List.of();
        boolean hasDestinations = options.stream().anyMatch(o -> o.id().startsWith("destination:"));
        List<MenuOption> result = new ArrayList<>();
        for (MenuOption opt : options) {
            String id = opt.id();
            if (id.equals("status") || id.equals("board")
                    || id.startsWith("selected:") || id.startsWith("promoting:")
                    || id.startsWith("hand:")) {
                continue;
            }
            if (hasDestinations && id.startsWith("move:")) continue;
            result.add(opt);
        }
        return result;
    }

    public static String formatBoardSummary(String gameId, String title, MenuOption status, boolean yourTurn, int actionCount) {
        return formatBoardSummary(gameId, title, status, yourTurn, actionCount, false);
    }

    public static String formatBoardSummary(String gameId, String title, MenuOption status, boolean yourTurn,
                                            int actionCount, boolean flipBoard) {
        StringBuilder sb = new StringBuilder();
        sb.append(yourTurn ? "§a§l✦ YOUR TURN" : "§e§l⏳ WAITING FOR TURN");
        if (title != null && !title.isBlank()) sb.append(" §8• §b").append(title);
        sb.append("§r\n\n");
        if (status != null) {
            sb.append("§6§l").append(status.title()).append("§r\n");
            List<String> lines = "chess".equalsIgnoreCase(gameId)
                    ? io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine.orientChessBoardLines(status.description(), flipBoard)
                    : status.description();
            for (String line : lines) {
                if (line.startsWith("Clues r")
                        || line.startsWith("Owned:")
                        || line.matches("Seat \\d+ pieces:.*")) {
                    continue;
                }
                String cleaned = line
                        .replaceFirst("^Seat \\d+\\s*•\\s*", "• ")
                        .replaceAll("\\s*\\[#\\d+\\]$", "");
                sb.append(cleaned.startsWith("> ") || cleaned.startsWith("▶ ") ? "§a" : "§f")
                        .append(cleaned).append("§r\n");
            }
        }
        sb.append("\n");
        sb.append(yourTurn && actionCount > 0
                ? "§eTap a move below (or press TAB to view all players):"
                : "§7Use §bSlot 3§7 in your hotbar anytime to refresh the board.");
        return sb.toString();
    }

    public static String iconPathForOption(String gameId, MenuOption option) {
        String id = option.id();
        String safe = switch (id) {
            case "roll" -> "dice";
            case "uno" -> "uno_call";
            case "pass" -> "uno_pass";
            case "draw" -> gameId.equals("uno") ? "uno_draw_pile" : "solitaire_deck";
            case "hit" -> "solitaire_deck";
            case "buy" -> "action_buy";
            case "skip", "stand" -> "action_skip";
            case "end", "finish" -> "action_end";
            case "cancel", "cancel-promotion", "vback", "rback", "back" -> "action_cancel";
            case "wild:red" -> "uno_wild_red";
            case "wild:yellow" -> "uno_wild_yellow";
            case "wild:green" -> "uno_wild_green";
            case "wild:blue" -> "uno_wild_blue";
            case "promote:q" -> "chess_white_queen";
            case "promote:r" -> "chess_white_rook";
            case "promote:b" -> "chess_white_bishop";
            case "promote:n" -> "chess_white_knight";
            default -> {
                if (id.startsWith("destination:") || id.startsWith("to:") || id.startsWith("wt:") || id.startsWith("wf:") || id.startsWith("tf:")) {
                    yield "chess_move_marker";
                }
                if (id.startsWith("square:") || id.startsWith("piece:") || id.startsWith("select:") || id.startsWith("cell:") || id.startsWith("token:")) {
                    yield "chess_selected_marker";
                }
                if (id.matches("v[1-9]")) {
                    yield "sudoku_" + id.substring(1);
                }
                yield "table_" + gameId.toLowerCase(Locale.ROOT).replace('-', '_');
            }
        };
        return "textures/items/gamecraft_" + safe + ".png";
    }
}
