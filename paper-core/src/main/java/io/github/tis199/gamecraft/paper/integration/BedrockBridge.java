package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.text.GameCraftIcons;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.menu.DialogMenuService;
import io.github.tis199.gamecraft.paper.module.GameModuleManager;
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
 * Allows Bedrock players to play all official &amp; 3rd-party GameCraft games solo, vs CPU, or cross-play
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
        boolean blackChess = "chess".equals(session.moduleId()) && session.seatOf(player.getUniqueId()) == 1;
        String bodyText = formatBoardSummary(session.moduleId(), title, status, yourTurn, actions.size(), blackChess);

        if (trySendCumulusForm(player.getUniqueId(), session, title, bodyText, actions, actionType, blackChess)) {
            return;
        }
        openFallbackDialog(player, session, title, bodyText, actions, actionType);
    }

    private boolean trySendCumulusForm(UUID playerId, GameSession session, String title,
                                       String bodyText, List<MenuOption> actions, String actionType,
                                       boolean blackChessSide) {
        try {
            boolean floodgateReady = Bukkit.getPluginManager().isPluginEnabled("floodgate");
            boolean geyserReady = Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot");
            if (!floodgateReady && !geyserReady) return false;

            String cleanTitle = cleanBedrockText(title == null || title.isBlank() ? session.moduleId() : title);
            SimpleForm.Builder form = SimpleForm.builder()
                    .title("GameCraft • " + cleanTitle)
                    .content(bodyText);

            List<String> choiceIds = new ArrayList<>();
            for (MenuOption opt : actions) {
                choiceIds.add(opt.id());
                String label = cleanBedrockText(opt.title());
                if (!opt.description().isEmpty() && !opt.description().get(0).isBlank()) {
                    label = label + "\n§7" + cleanBedrockText(opt.description().get(0));
                }
                String iconPath = iconPathForOption(session.moduleId(), opt, blackChessSide);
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
        String safeTitle = cleanBedrockText((title == null || title.isBlank()) ? session.moduleId() : title);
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
            buttons.add(ActionButton.builder(Component.text(cleanBedrockText(opt.title()), NamedTextColor.YELLOW))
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
        sb.append(yourTurn ? "§a§l* YOUR TURN" : "§e§l[WAIT] WAITING FOR TURN");
        if (title != null && !title.isBlank()) sb.append(" §8• §b").append(cleanBedrockText(title));
        sb.append("§r\n\n");
        if (status != null) {
            sb.append("§6§l").append(cleanBedrockText(status.title())).append("§r\n");
            List<String> lines = "chess".equalsIgnoreCase(gameId)
                    ? io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine.orientChessBoardLines(status.description(), flipBoard)
                    : status.description();
            for (String line : lines) {
                if (line.startsWith("Clues r")
                        || line.startsWith("Owned:")
                        || line.matches("Seat \\d+ pieces:.*")) {
                    continue;
                }
                String cleaned = cleanBedrockText(line
                        .replaceFirst("^Seat \\d+\\s*•\\s*", "• ")
                        .replaceAll("\\s*\\[#\\d+\\]$", ""));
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

    private static String cleanBedrockText(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        return GameCraftIcons.toFallbackText(MiniMessageParser.plainText(raw));
    }

    public static String iconPathForOption(String gameId, MenuOption option) {
        return iconPathForOption(gameId, option, false);
    }

    public static String iconPathForOption(String gameId, MenuOption option, boolean blackChessSide) {
        String id = option.id();
        if ("roulette".equals(gameId)) {
            String model = io.github.tis199.gamecraft.mod.board2d.RouletteBoard.actionModel(
                    io.github.tis199.gamecraft.mod.board2d.RouletteBoard.operation(id));
            return "textures/items/gamecraft_" + (model == null ? "roulette_wheel" : model.replace('-', '_')) + ".png";
        }
        String chessSide = blackChessSide ? "chess_black_" : "chess_white_";
        String safe = switch (id) {
            case "roll" -> "dice";
            case "uno" -> "uno_call";
            case "pass" -> "uno_pass";
            case "draw" -> "uno".equals(gameId) ? "uno_draw_pile" : "solitaire_deck";
            case "buy" -> "action_buy";
            case "skip" -> "action_skip";
            case "end" -> "action_end";
            case "cancel", "cancel-promotion", "vback", "rback", "back" -> "action_cancel";
            case "hit" -> "action_hit";
            case "stand" -> "action_stand";
            case "double" -> "action_double";
            case "split" -> "action_split";
            case "deal" -> "action_deal";
            case "insurance" -> "action_insurance";
            case "surrender" -> "action_surrender";
            case "wild:red" -> "uno_wild_red";
            case "wild:yellow" -> "uno_wild_yellow";
            case "wild:green" -> "uno_wild_green";
            case "wild:blue" -> "uno_wild_blue";
            case "promote:q" -> chessSide + "queen";
            case "promote:r" -> chessSide + "rook";
            case "promote:b" -> chessSide + "bishop";
            case "promote:n" -> chessSide + "knight";
            default -> {
                if (id.startsWith("bet:")) {
                    String amt = id.substring(4);
                    yield switch (amt) {
                        case "10", "25", "50", "100", "250" -> "blackjack_chip_" + amt;
                        default -> "blackjack_chip_50";
                    };
                }
                if (id.startsWith("play:") && "uno".equals(gameId)) {
                    yield "uno_draw_pile";
                }
                if (id.startsWith("destination:") || id.startsWith("to:") || id.startsWith("wt:") || id.startsWith("wf:") || id.startsWith("tf:")) {
                    yield "chess_move_marker";
                }
                if (id.startsWith("square:") || id.startsWith("piece:") || id.startsWith("select:") || id.startsWith("cell:") || id.startsWith("token:")) {
                    yield "chess_selected_marker";
                }
                if (id.matches("v[1-9]")) {
                    yield "sudoku_" + id.substring(1);
                }
                String normGame = gameId == null ? "" : gameId.toLowerCase(Locale.ROOT);
                yield GameModuleManager.isOfficialId(normGame)
                        ? "table_" + normGame.replace('-', '_')
                        : "table_generic";
            }
        };
        return "textures/items/gamecraft_" + safe + ".png";
    }
}
