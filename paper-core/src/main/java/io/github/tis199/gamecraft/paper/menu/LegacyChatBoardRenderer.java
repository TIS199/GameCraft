package io.github.tis199.gamecraft.paper.menu;

import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Interactive clickable-chat Lobby, Game Setup, and Gameplay UI fallback for legacy Java clients
 * (Minecraft 1.8–1.21.5 connecting through ViaBackwards / ViaRewind) that do not support 1.21.6+ Dialogs.
 */
public final class LegacyChatBoardRenderer {
    private final GameCraftPlugin plugin;

    public LegacyChatBoardRenderer(GameCraftPlugin plugin) {
        this.plugin = plugin;
    }

    public void showLegacyLobby(Player player) {
        if (player == null || !player.isOnline()) return;
        String ver = plugin.viaVersion() != null ? plugin.viaVersion().clientVersionLabel(player.getUniqueId()) : "Legacy";
        player.sendMessage(parse(player,
                "<gold><bold>════════ ✦ GAMECRAFT LOBBY (Legacy " + esc(ver) + ") ✦ ════════</bold></gold>"));
        player.sendMessage(parse(player,
                "<gray>Your client version uses interactive clickable chat menus. Click any game below to start:</gray>"));

        List<GameModule> games = plugin.moduleManager().loadedModules().stream()
                .sorted(Comparator.comparing(m -> m.descriptor().displayName())).toList();
        if (games.isEmpty()) {
            player.sendMessage(parse(player, "<yellow>No game modules are installed yet.</yellow>"));
        } else {
            Component row = Component.empty();
            int count = 0;
            for (GameModule m : games) {
                Component btn = parse(player, "<yellow><bold>[" + esc(m.descriptor().displayName()) + "]</bold></yellow> ")
                        .clickEvent(ClickEvent.runCommand("/gc play " + m.descriptor().id()))
                        .hoverEvent(HoverEvent.showText(parse(player,
                                "<white>" + esc(m.descriptor().description()) + "</white>\n<gray>Click to configure & play</gray>")));
                row = row.append(btn);
                count++;
                if (count % 4 == 0) {
                    player.sendMessage(row);
                    row = Component.empty();
                }
            }
            if (count % 4 != 0) player.sendMessage(row);
        }

        Component utils = Component.empty()
                .append(clickBtn(player, "<gold>[🏆 Leaderboard]</gold>", "/gc lb", "View top players"))
                .append(Component.text(" "))
                .append(clickBtn(player, "<aqua>[★ Set Flag]</aqua>", "/gc flag", "Pick your country flag"))
                .append(Component.text(" "))
                .append(clickBtn(player, "<green>[★ Room]</green>", "/gc room", "Manage multiplayer room"))
                .append(Component.text(" "))
                .append(clickBtn(player, "<light_purple>[✉ Invites]</light_purple>", "/gc accept", "View room invites"));
        player.sendMessage(utils);
    }

    public void showLegacyGameSetup(Player player, GameModule module) {
        if (player == null || module == null) return;
        String id = module.descriptor().id();
        player.sendMessage(parse(player, "<gold><bold>✦ " + esc(module.descriptor().displayName())
                + "</bold></gold> <gray>— " + esc(module.descriptor().description()) + "</gray>"));
        Component row = Component.empty();
        List<String> diffs = module.supportedDifficulties().stream()
                .filter(d -> d != null && !d.isBlank()).toList();
        String defaultDiff = diffs.isEmpty() ? "medium" : diffs.get(0).toLowerCase(Locale.ROOT);
        if (module.minPlayers() <= 1) {
            row = row.append(clickBtn(player, "<green><bold>[▶ Solo]</bold></green>",
                    "/gc play " + id + " solo " + defaultDiff, "Play solo")).append(Component.text(" "));
        }
        if (module.supportsComputer()) {
            List<String> cpuDiffs = diffs.isEmpty() ? List.of("easy", "medium", "hard") : diffs;
            String[] colors = {"light_purple", "yellow", "red", "gold"};
            for (int i = 0; i < cpuDiffs.size(); i++) {
                String d = cpuDiffs.get(i).toLowerCase(Locale.ROOT);
                String label = Character.toUpperCase(d.charAt(0)) + d.substring(1);
                String col = colors[i % colors.length];
                row = row.append(clickBtn(player, "<" + col + ">[vs CPU " + esc(label) + "]</" + col + ">",
                        "/gc play " + id + " computer " + d, "Play vs " + label + " computer"))
                        .append(Component.text(" "));
            }
        }
        if (module.maxPlayers() >= 2) {
            row = row.append(clickBtn(player, "<aqua>[★ Host Room]</aqua>",
                    "/gc play " + id + " room " + defaultDiff, "Host a multiplayer room"));
        }
        player.sendMessage(row);
    }

    public void sendLegacyBoard(Player player, GameSession session, String title,
                                List<MenuOption> options, String actionType, boolean yourTurn) {
        if (player == null || !player.isOnline() || session == null) return;
        String gameName = pretty(session.moduleId());
        player.sendMessage(parse(player,
                "<dark_gray>────────</dark_gray> <gold><bold>✦ " + esc(gameName) + "</bold></gold> "
                        + (yourTurn ? "<green><bold>YOUR TURN</bold></green>" : "<yellow>Waiting…</yellow>")
                        + " <dark_gray>•</dark_gray> <aqua>" + esc(title) + "</aqua> <dark_gray>────────</dark_gray>"));

        MenuOption status = options.stream()
                .filter(o -> o.id().equals("status") || o.id().equals("board"))
                .findFirst().orElse(null);
        if (status != null) {
            boolean flipChess = "chess".equals(session.moduleId()) && session.seatOf(player.getUniqueId()) == 1;
            List<String> descLines = io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine
                    .orientChessBoardLines(status.description(), flipChess);
            for (String line : descLines) {
                if (line.startsWith("Clues r") || line.startsWith("Owned:") || line.matches("Seat \\d+ pieces:.*")) continue;
                String cleaned = line
                        .replaceFirst("^Seat \\d+\\s*•\\s*", "• ")
                        .replaceAll("\\s*\\[#\\d+\\]$", "");
                player.sendMessage(parse(player, "<gray>" + esc(cleaned) + "</gray>"));
            }
        }

        if (!yourTurn) {
            player.sendMessage(parse(player, "<gray>Waiting for opponent's move… </gray>")
                    .append(clickBtn(player, "<red>[Forfeit]</red>", "/gc forfeit", "Forfeit this match")));
            return;
        }

        boolean hasDest = options.stream().anyMatch(o -> o.id().startsWith("destination:"));
        List<MenuOption> playable = new ArrayList<>();
        for (MenuOption opt : options) {
            String id = opt.id();
            if (id.equals("status") || id.equals("board")
                    || id.startsWith("selected:") || id.startsWith("promoting:")
                    || id.startsWith("hand:")) continue;
            if (hasDest && id.startsWith("move:")) continue;
            playable.add(opt);
        }

        int perRow = playable.size() > 28 ? 8 : 4;
        int maxShown = 96;
        Component line = Component.empty();
        int shown = 0;
        for (MenuOption opt : playable) {
            if (shown >= maxShown) break;
            // Compact command stays well under 1.8–1.10 ViaRewind's 100-char chat command limit!
            String cmd = "/gc _c " + opt.id();
            String hover = opt.description().isEmpty() ? opt.title() : String.join("\n", opt.description());
            String color = opt.id().startsWith("destination:") || opt.id().equals("roll")
                    || opt.id().equals("buy") || opt.id().equals("hit") || opt.id().equals("deal")
                    ? "green" : (opt.id().equals("cancel") || opt.id().equals("pass") || opt.id().equals("surrender") ? "red" : "yellow");
            line = line.append(clickBtn(player, "<" + color + ">[" + esc(opt.title()) + "]</" + color + ">", cmd, hover))
                    .append(Component.text(" "));
            shown++;
            if (shown % perRow == 0) {
                player.sendMessage(line);
                line = Component.empty();
            }
        }
        if (shown % perRow != 0) player.sendMessage(line);
        if (playable.size() > maxShown) {
            player.sendMessage(parse(player, "<dark_gray>(Showing first " + maxShown + " of " + playable.size() + " options)</dark_gray>"));
        }
        player.sendMessage(clickBtn(player, "<red>[✕ Forfeit]</red>", "/gc forfeit", "Forfeit match"));
    }

    private Component parse(Player player, String mini) {
        return plugin.miniMessage().parse(mini, player);
    }

    private Component clickBtn(Player player, String labelMini, String command, String hoverText) {
        return parse(player, labelMini)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(parse(player, "<gray>" + esc(hoverText) + "</gray>")));
    }

    private String pretty(String id) {
        if (id == null || id.isBlank()) return "GameCraft";
        if (plugin.moduleManager() != null) {
            var m = plugin.moduleManager().getModule(id);
            if (m.isPresent()) return m.get().descriptor().displayName();
        }
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            case "blackjack" -> "Blackjack";
            case "roulette" -> "Roulette";
            default -> Character.toUpperCase(id.charAt(0)) + id.substring(1).replace('-', ' ');
        };
    }

    private String esc(String s) {
        return plugin.miniMessage().escape(s);
    }
}
