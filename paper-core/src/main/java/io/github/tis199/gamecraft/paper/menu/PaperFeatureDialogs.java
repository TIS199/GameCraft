package io.github.tis199.gamecraft.paper.menu;

import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.manifest.ManifestData;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Native PaperMC Dialogs for GameCraft's Flag Picker (standalone when BetterChat is absent),
 * Database-Backed Leaderboards, Player Stats/Profile, Announcements, and Manifest Client Mod links.
 */
public final class PaperFeatureDialogs {
    private static final List<String> OFFICIAL_LEADERBOARD_GAMES = List.of(
            "overall", "chess", "checkers", "ludo", "chinese-checkers",
            "monopoly", "uno", "solitaire", "sudoku", "blackjack", "roulette");

    private final GameCraftPlugin plugin;
    private final DialogMenuService dialogs;

    public PaperFeatureDialogs(GameCraftPlugin plugin, DialogMenuService dialogs) {
        this.plugin = plugin;
        this.dialogs = dialogs;
    }

    private Component parse(UUID viewerId, String mini) {
        return plugin.miniMessage().parse(mini, viewerId);
    }

    private String escape(String text) {
        return plugin.miniMessage().escape(text);
    }

    private List<String> leaderboardGames() {
        Set<String> games = new LinkedHashSet<>(OFFICIAL_LEADERBOARD_GAMES);
        if (plugin.moduleManager() != null) {
            for (GameModule module : plugin.moduleManager().loadedModules()) {
                games.add(module.descriptor().id().toLowerCase(Locale.ROOT));
            }
        }
        return List.copyOf(games);
    }

    // -------------------------------------------------------------------------
    // Country / Flag Picker Dialog (first-time prompt + anytime /gc flag GUI)
    // -------------------------------------------------------------------------
    public void openCountryPicker(Player player, String searchQuery, int page, boolean continueToLobby) {
        UUID playerId = player.getUniqueId();
        boolean useGlyphs = plugin.flagService() != null && plugin.flagService().supportsGlyphsFor(playerId);
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) {
            player.sendMessage(parse(playerId, "<gold><bold>★ Set Your GameCraft Country Flag:</bold></gold> "
                    + "<gray>Run <yellow>/gc flag &lt;country-code-or-name&gt;</yellow> (e.g. <white>/gc flag BD</white>, <white>/gc flag US</white>, <white>/gc flag JP</white>)</gray>"));
            return;
        }
        String currentCode = plugin.flagService() != null
                ? plugin.flagService().resolveCountryCode(playerId, player.getName())
                : CountryCatalog.EARTH;

        boolean hasSearch = searchQuery != null && !searchQuery.isBlank();
        List<Map.Entry<String, String>> entries;
        if (!hasSearch) {
            if (page == 0) {
                entries = CountryCatalog.POPULAR_CODES.stream()
                        .map(code -> Map.entry(code, CountryCatalog.displayName(code)))
                        .toList();
            } else {
                entries = CountryCatalog.search("");
            }
        } else {
            entries = CountryCatalog.search(searchQuery);
        }

        int pageSize = 25;
        int offset = (!hasSearch && page > 0) ? (page - 1) * pageSize : page * pageSize;
        if (offset < 0 || offset >= entries.size()) offset = 0;
        List<Map.Entry<String, String>> slice = entries.subList(offset, Math.min(entries.size(), offset + pageSize));

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(parse(playerId, continueToLobby
                ? "<gradient:#FFD43B:#FF922B><bold>🌍 Welcome to GameCraft!</bold></gradient>\n"
                        + "<#E9ECEF>Choose your country flag for GameCraft matches, match chat, and leaderboards.\n"
                        + "<gray>(This only affects GameCraft — never other server chat or plugins. Change anytime via /gc flag.)</gray>"
                : "<#FFD43B>Current flag:</#FFD43B> " + CountryCatalog.flagBadgeMini(currentCode, useGlyphs)
                        + " <white>" + escape(CountryCatalog.displayName(currentCode)) + "</white> <gray>(" + escape(currentCode) + ")</gray>"
                        + "\n<gray>Search by country name/code below or click any flag:</gray>")));

        List<DialogInput> inputs = List.of(
                DialogInput.text("query", Component.text("Search country (e.g. Bangladesh, US, JP)", NamedTextColor.AQUA))
                        .initial(searchQuery == null ? "" : searchQuery)
                        .width(240)
                        .build());

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(ActionButton.builder(parse(playerId, "<#74C0FC><bold>🔍 Search</bold></#74C0FC>"))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    Player p = Bukkit.getPlayer(playerId);
                    if (p != null) {
                        String q = view.getText("query");
                        openCountryPicker(p, q == null ? "" : q.trim(), 0, continueToLobby);
                    }
                }, DialogMenuService.singleUseOptions())).build());

        if (!hasSearch) {
            int nextPage = (page == 0) ? 1 : ((offset + pageSize < entries.size()) ? page + 1 : 0);
            String pageLabel = page == 0 ? "<#63E6BE>Browse All 249 →</#63E6BE>"
                    : (nextPage == 0 ? "<#63E6BE>← Popular Flags</#63E6BE>" : "<#63E6BE>Next Page →</#63E6BE>");
            buttons.add(ActionButton.builder(parse(playerId, pageLabel))
                    .width(130)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player p = Bukkit.getPlayer(playerId);
                        if (p != null) openCountryPicker(p, "", nextPage, continueToLobby);
                    }, DialogMenuService.singleUseOptions())).build());
        } else {
            buttons.add(ActionButton.builder(parse(playerId, "<#63E6BE>↺ Clear Search</#63E6BE>"))
                    .width(120)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player p = Bukkit.getPlayer(playerId);
                        if (p != null) openCountryPicker(p, "", 0, continueToLobby);
                    }, DialogMenuService.singleUseOptions())).build());
            if (entries.size() > pageSize) {
                int nextPage = (offset + pageSize < entries.size()) ? (page + 1) : 0;
                String nextLbl = nextPage == 0 ? "<#74C0FC>← First Results</#74C0FC>" : "<#74C0FC>Next Results →</#74C0FC>";
                buttons.add(ActionButton.builder(parse(playerId, nextLbl))
                        .width(130)
                        .action(DialogAction.customClick((view, audience) -> {
                            Player p = Bukkit.getPlayer(playerId);
                            if (p != null) openCountryPicker(p, searchQuery, nextPage, continueToLobby);
                        }, DialogMenuService.singleUseOptions())).build());
            }
        }

        for (Map.Entry<String, String> entry : slice) {
            String code = entry.getKey();
            String name = entry.getValue();
            String shortName = name.length() > 16 ? name.substring(0, 15) + "…" : name;
            String label = CountryCatalog.flagBadgeMini(code, useGlyphs) + " <white>" + escape(shortName) + "</white>";
            buttons.add(ActionButton.builder(parse(playerId, label))
                    .tooltip(parse(playerId, "<#FFD43B>" + escape(name) + "</#FFD43B> <gray>(" + escape(code) + ")</gray>"))
                    .width(130)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player p = Bukkit.getPlayer(playerId);
                        if (p == null) return;
                        plugin.flagService().setPlayerCountry(p, code);
                        p.sendMessage(parse(playerId,
                                "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft</bold></gradient><dark_gray>]</dark_gray> "
                                        + "<#51CF66>✓ Country flag set to </#51CF66>"
                                        + CountryCatalog.flagBadgeMini(code, useGlyphs) + " <#FFD43B>"
                                        + escape(name) + "</#FFD43B>"));
                        if (continueToLobby && plugin.command() != null) {
                            plugin.command().openLobbyDialog(p, true);
                        }
                    }, DialogMenuService.singleUseOptions())).build());
        }

        ActionButton exit = ActionButton.builder(parse(playerId, continueToLobby ? "<gray>Use Global Earth Flag</gray>" : "<gray>← Back</gray>"))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    Player p = Bukkit.getPlayer(playerId);
                    if (p == null) return;
                    if (continueToLobby) {
                        plugin.flagService().setPlayerCountry(p, CountryCatalog.EARTH);
                        if (plugin.command() != null) plugin.command().openLobbyDialog(p, true);
                    } else if (plugin.command() != null) {
                        plugin.command().openLobbyDialog(p, true);
                    }
                }, DialogMenuService.singleUseOptions())).build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(playerId, "<gradient:#FFB703:#FB8500><bold>🌍 Select Country Flag</bold></gradient>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(exit).build()));
        dialogs.show(playerId, dialog);
    }

    // -------------------------------------------------------------------------
    // Database-Backed Leaderboard Dialog (shows [flag] PLAYER_NAME)
    // -------------------------------------------------------------------------
    public void openLeaderboard(Player player, String gameIdRaw, ProfileStatsStore.LeaderboardSort sortRaw, int page) {
        UUID playerId = player.getUniqueId();
        String gameId = (gameIdRaw == null || gameIdRaw.isBlank()) ? "overall" : gameIdRaw.toLowerCase(Locale.ROOT);
        ProfileStatsStore.LeaderboardSort sort = sortRaw == null ? ProfileStatsStore.LeaderboardSort.ELO : sortRaw;
        int safePage = Math.max(0, page);
        int pageSize = 10;

        boolean legacyChat = plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId);

        plugin.storage().loadLeaderboard(gameId, sort, pageSize, safePage * pageSize).thenAccept(entries ->
                plugin.services().scheduler().runForEntity(playerId, () -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current == null || !current.isOnline()) return;
                    String gameTitle = prettyGame(gameId);
                    if (legacyChat) {
                        current.sendMessage(parse(playerId, "<gold><bold>🏆 " + escape(gameTitle)
                                + " Leaderboard</bold></gold> <gray>(" + sort.name() + ")</gray>"));
                        if (entries.isEmpty()) {
                            current.sendMessage(parse(playerId, "<gray>No matches recorded yet.</gray>"));
                        } else {
                            for (int i = 0; i < entries.size(); i++) {
                                ProfileStatsStore.PlayerGameStats row = entries.get(i);
                                String badge = plugin.flagService() != null
                                        ? plugin.flagService().flagBadgeMiniForViewer(row.countryCode(), playerId) + " "
                                        : "";
                                current.sendMessage(parse(playerId, "<yellow>#" + (safePage * pageSize + i + 1) + "</yellow> "
                                        + badge + "<white>" + escape(row.playerName()) + "</white> <gray>—</gray> <gold>"
                                        + row.eloRating() + " ELO</gold> <green>" + row.wins() + "W</green>-<red>"
                                        + row.losses() + "L</red>"));
                            }
                        }
                        return;
                    }
                    List<DialogBody> body = new ArrayList<>();
                    body.add(DialogBody.plainMessage(parse(playerId,
                            "<gradient:#FFD43B:#FF922B><bold>🏆 " + escape(gameTitle) + " Leaderboard</bold></gradient> "
                                    + "<dark_gray>•</dark_gray> <#74C0FC>Sorted by " + sort.name() + "</#74C0FC> "
                                    + "<dark_gray>(Page " + (safePage + 1) + ")</dark_gray>"), 340));

                    if (entries.isEmpty()) {
                        body.add(DialogBody.plainMessage(parse(playerId,
                                "<#ADB5BD>No matches recorded for <white>" + escape(gameTitle)
                                        + "</white> yet. Play a match to claim #1!</#ADB5BD>"), 340));
                    } else {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < entries.size(); i++) {
                            ProfileStatsStore.PlayerGameStats row = entries.get(i);
                            int rank = safePage * pageSize + i + 1;
                            String medal = switch (rank) {
                                case 1 -> "<#FFD43B><bold>🥇 #1</bold></#FFD43B>";
                                case 2 -> "<#DEE2E6><bold>🥈 #2</bold></#DEE2E6>";
                                case 3 -> "<#E8590C><bold>🥉 #3</bold></#E8590C>";
                                default -> "<gray>#" + rank + "</gray>";
                            };
                            String badge = plugin.flagService() != null
                                    ? plugin.flagService().flagBadgeMiniForViewer(row.countryCode(), playerId)
                                    : "";
                            String nameCol = row.playerId().equals(playerId) ? "<#51CF66><bold>" : "<white>";
                            String nameEnd = row.playerId().equals(playerId) ? "</bold></#51CF66>" : "</white>";
                            sb.append(medal).append(' ').append(badge).append(' ')
                                    .append(nameCol).append(escape(row.playerName())).append(nameEnd)
                                    .append(" <dark_gray>—</dark_gray> <#FFD43B>").append(row.eloRating()).append(" ELO</#FFD43B>")
                                    .append(" <dark_gray>|</dark_gray> <#51CF66>").append(row.wins()).append("W</#51CF66>")
                                    .append("<gray>-</gray><#FF6B6B>").append(row.losses()).append("L</#FF6B6B>")
                                    .append("<gray>-</gray><#74C0FC>").append(row.draws()).append("D</#74C0FC>")
                                    .append(" <gray>(").append(String.format(Locale.ROOT, "%.0f%%", row.winRatePercent())).append(")</gray>");
                            if (row.bestStreak() >= 2) {
                                sb.append(" <#FF922B>🔥").append(row.bestStreak()).append("</#FF922B>");
                            }
                            if (i + 1 < entries.size()) sb.append('\n');
                        }
                        body.add(DialogBody.plainMessage(parse(playerId, sb.toString()), 420));
                    }

                    List<ActionButton> buttons = new ArrayList<>();
                    for (ProfileStatsStore.LeaderboardSort s : ProfileStatsStore.LeaderboardSort.values()) {
                        boolean active = s == sort;
                        buttons.add(ActionButton.builder(parse(playerId, (active ? "<#FFD43B><bold>● " : "<#74C0FC>") + s.name() + (active ? "</bold></#FFD43B>" : "</#74C0FC>")))
                                .width(82)
                                .action(DialogAction.customClick((v, a) -> {
                                    Player p = Bukkit.getPlayer(playerId);
                                    if (p != null) openLeaderboard(p, gameId, s, 0);
                                }, DialogMenuService.singleUseOptions())).build());
                    }
                    for (String g : leaderboardGames()) {
                        boolean active = g.equalsIgnoreCase(gameId);
                        buttons.add(ActionButton.builder(parse(playerId, (active ? "<#51CF66><bold>✦ " : "<white>") + escape(prettyGame(g)) + (active ? "</bold></#51CF66>" : "</white>")))
                                .width(108)
                                .action(DialogAction.customClick((v, a) -> {
                                    Player p = Bukkit.getPlayer(playerId);
                                    if (p != null) openLeaderboard(p, g, sort, 0);
                                }, DialogMenuService.singleUseOptions())).build());
                    }
                    if (safePage > 0) {
                        buttons.add(ActionButton.builder(parse(playerId, "<aqua>← Prev Page</aqua>")).width(108)
                                .action(DialogAction.customClick((v, a) -> {
                                    Player p = Bukkit.getPlayer(playerId);
                                    if (p != null) openLeaderboard(p, gameId, sort, safePage - 1);
                                }, DialogMenuService.singleUseOptions())).build());
                    }
                    if (entries.size() >= pageSize) {
                        buttons.add(ActionButton.builder(parse(playerId, "<aqua>Next Page →</aqua>")).width(108)
                                .action(DialogAction.customClick((v, a) -> {
                                    Player p = Bukkit.getPlayer(playerId);
                                    if (p != null) openLeaderboard(p, gameId, sort, safePage + 1);
                                }, DialogMenuService.singleUseOptions())).build());
                    }

                    ActionButton back = ActionButton.builder(parse(playerId, "<gray>← Lobby</gray>")).width(120)
                            .action(DialogAction.customClick((v, a) -> {
                                Player p = Bukkit.getPlayer(playerId);
                                if (p != null && plugin.command() != null) plugin.command().openLobbyDialog(p, true);
                            }, DialogMenuService.singleUseOptions())).build();

                    Dialog dialog = Dialog.create(factory -> factory.empty()
                            .base(DialogBase.builder(parse(playerId, "<gradient:#FFD43B:#FF922B><bold>🏆 GameCraft Leaderboards</bold></gradient>"))
                                    .canCloseWithEscape(true).pause(false)
                                    .afterAction(DialogBase.DialogAfterAction.CLOSE)
                                    .body(body).build())
                            .type(DialogType.multiAction(buttons).columns(3).exitAction(back).build()));
                    current.showDialog(dialog);
                }, () -> { }));
    }

    // -------------------------------------------------------------------------
    // Player Profile & Per-Game Stats Dialog
    // -------------------------------------------------------------------------
    public void openProfileStats(Player viewer, UUID targetId, String targetName) {
        openProfileStats(viewer, targetId, targetName, null);
    }

    public void openProfileStats(Player viewer, UUID targetId, String targetName,
                                 ProfileStatsStore.PlayerProfile knownProfile) {
        UUID viewerId = viewer.getUniqueId();
        boolean legacyChat = plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(viewerId);
        boolean canChangeFlag = hasPerm(viewer, "gamecraft.flag.change");
        boolean canSwitchMode = hasPerm(viewer, "gamecraft.mode.switch");
        plugin.storage().loadAllPlayerStats(targetId).thenAccept(list ->
                plugin.services().scheduler().runForEntity(viewerId, () -> {
                    Player current = Bukkit.getPlayer(viewerId);
                    if (current == null || !current.isOnline()) return;
                    String code = knownProfile != null
                            ? CountryCatalog.normalize(knownProfile.countryCode())
                            : (plugin.flagService() != null
                            ? plugin.flagService().resolveCountryCode(targetId, targetName)
                            : CountryCatalog.EARTH);
                    String badge = plugin.flagService() != null ? plugin.flagService().flagBadgeMiniForViewer(code, viewerId) : "";
                    if (legacyChat) {
                        current.sendMessage(parse(viewerId, badge + " <gold><bold>" + escape(targetName)
                                + "</bold></gold> <gray>(" + escape(CountryCatalog.displayName(code)) + ")</gray>"));
                        if (list.isEmpty()) {
                            current.sendMessage(parse(viewerId, "<gray>No games finished yet.</gray>"));
                        } else {
                            for (ProfileStatsStore.PlayerGameStats s : list) {
                                current.sendMessage(parse(viewerId, "<aqua>◆ " + escape(prettyGame(s.gameId())) + "</aqua> <gold>"
                                        + s.eloRating() + " ELO</gold> <green>" + s.wins() + "W</green>-<red>"
                                        + s.losses() + "L</red>-<aqua>" + s.draws() + "D</aqua>"));
                            }
                        }
                        return;
                    }
                    ProfileStatsStore.PlayerProfile prof = knownProfile != null
                            ? knownProfile
                            : plugin.storage().getCachedProfile(targetId, targetName);
                    List<DialogBody> body = new ArrayList<>();
                    body.add(DialogBody.plainMessage(parse(viewerId,
                            badge + " <gradient:#FFD43B:#FF922B><bold>" + escape(targetName) + "</bold></gradient>\n"
                                    + "<#ADB5BD>Country:</#ADB5BD> <white>" + escape(CountryCatalog.displayName(code)) + "</white> <gray>(" + escape(code) + ")</gray>\n"
                                    + "<#ADB5BD>Render Mode Preference:</#ADB5BD> <#63E6BE>" + escape(prof.renderMode().label()) + "</#63E6BE>"), 340));
                    if (list.isEmpty()) {
                        body.add(DialogBody.plainMessage(parse(viewerId, "<gray>No games finished yet.</gray>"), 340));
                    } else {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < list.size(); i++) {
                            ProfileStatsStore.PlayerGameStats s = list.get(i);
                            sb.append("<#63E6BE>◆ <bold>").append(escape(prettyGame(s.gameId()))).append("</bold></#63E6BE> ")
                                    .append("<#FFD43B>").append(s.eloRating()).append(" ELO</#FFD43B> <dark_gray>|</dark_gray> ")
                                    .append("<#51CF66>").append(s.wins()).append("W</#51CF66>-<#FF6B6B>").append(s.losses())
                                    .append("L</#FF6B6B>-<#74C0FC>").append(s.draws()).append("D</#74C0FC>")
                                    .append(" <gray>(").append(String.format(Locale.ROOT, "%.0f%%", s.winRatePercent())).append(", best 🔥")
                                    .append(s.bestStreak()).append(")</gray>");
                            if (i + 1 < list.size()) sb.append('\n');
                        }
                        body.add(DialogBody.plainMessage(parse(viewerId, sb.toString()), 380));
                    }
                    List<ActionButton> buttons = new ArrayList<>();
                    if (viewerId.equals(targetId) && canChangeFlag
                            && plugin.flagService() != null && plugin.flagService().flagsEnabled()
                            && !plugin.flagService().isBetterChatInstalled()) {
                        buttons.add(ActionButton.builder(parse(viewerId, "<#FFD43B>🌍 Change Country Flag</#FFD43B>")).width(160)
                                .action(DialogAction.customClick((v, a) -> {
                                    Player p = Bukkit.getPlayer(viewerId);
                                    if (p != null && hasPerm(p, "gamecraft.flag.change")) openCountryPicker(p, "", 0, false);
                                }, DialogMenuService.singleUseOptions())).build());
                    }
                    if (viewerId.equals(targetId) && canSwitchMode && plugin.boardService() != null
                            && plugin.boardService().isClientModReady(viewerId)
                            && plugin.boardService().is2DGameplayEnabled()) {
                        buttons.add(ActionButton.builder(parse(viewerId, "<#74C0FC>🎲 Toggle 2D / 3D Mode</#74C0FC>")).width(160)
                                .action(DialogAction.customClick((v, a) -> {
                                    Player p = Bukkit.getPlayer(viewerId);
                                    if (p != null && hasPerm(p, "gamecraft.mode.switch")
                                            && plugin.boardService().is2DGameplayEnabled()) {
                                        ProfileStatsStore.RenderMode next = plugin.boardService().uses2DMode(viewerId)
                                                ? ProfileStatsStore.RenderMode.MODE_3D
                                                : ProfileStatsStore.RenderMode.MODE_2D;
                                        plugin.storage().updateRenderMode(viewerId, p.getName(), next);
                                        p.sendMessage(parse(viewerId, "<#51CF66>✓ Switched GameCraft view mode to <bold>" + escape(next.label()) + "</bold>!</#51CF66>"));
                                        if (plugin.services().sessions().getPlayerSession(viewerId).isPresent()) {
                                            plugin.boardService().refreshViewAfterModeSwitch(p);
                                        } else {
                                            openProfileStats(p, targetId, targetName);
                                        }
                                    }
                                }, DialogMenuService.singleUseOptions())).build());
                    }
                    ActionButton back = ActionButton.builder(parse(viewerId, "<gray>← Lobby</gray>")).width(120)
                            .action(DialogAction.customClick((v, a) -> {
                                Player p = Bukkit.getPlayer(viewerId);
                                if (p != null && plugin.command() != null) plugin.command().openLobbyDialog(p, true);
                            }, DialogMenuService.singleUseOptions())).build();
                    Dialog dialog = Dialog.create(factory -> factory.empty()
                            .base(DialogBase.builder(parse(viewerId, "<gradient:#FFB703:#FB8500><bold>✦ Player Profile & Stats</bold></gradient>"))
                                    .canCloseWithEscape(true).pause(false)
                                    .afterAction(DialogBase.DialogAfterAction.CLOSE).body(body).build())
                            .type(buttons.isEmpty() ? DialogType.notice(back)
                                    : DialogType.multiAction(buttons).columns(2).exitAction(back).build()));
                    current.showDialog(dialog);
                }, () -> { }));
    }

    private boolean hasPerm(Player player, String node) {
        if (player == null) return false;
        return plugin.luckPerms() != null ? plugin.luckPerms().hasPermission(player, node) : player.hasPermission(node);
    }

    // -------------------------------------------------------------------------
    // Manifest Announcements & Client Mod Download Links Dialog
    // -------------------------------------------------------------------------
    public void openClientModDialog(Player player) {
        UUID playerId = player.getUniqueId();
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) {
            player.sendMessage(parse(playerId, "<aqua><bold>🎲 GameCraft 3D Client Mod:</bold></aqua> "
                    + "<gray>Upgrade to Minecraft 1.21.6+ for 2D Dialogs, or install the optional Fabric/NeoForge client mod for 3D Tables!</gray>"));
            return;
        }
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(parse(playerId,
                "<gradient:#74C0FC:#63E6BE><bold>🎲 Upgrade to 3D Tabletops!</bold></gradient>\n"
                        + "<#E9ECEF>Vanilla Java clients can play all games in 2D right away (accept the resource pack). "
                        + "Install the optional Fabric or NeoForge GameCraft mod to unlock full animated 3D tables, pieces, cards, chairs, and custom toasts — and switch freely between 2D and 3D!</#E9ECEF>"), 360));
        List<ActionButton> buttons = new ArrayList<>();
        ManifestData data = plugin.manifestService() != null ? plugin.manifestService().cached().orElse(null) : null;
        if (data != null && !data.clientMods().isEmpty()) {
            for (ManifestData.ClientModEntry cm : data.clientMods()) {
                if (!isSafeHttpUrl(cm.url())) continue;
                buttons.add(ActionButton.builder(parse(playerId, "<#FFD43B>" + escape(capitalize(cm.loader())) + " " + escape(cm.mcVersion()) + "</#FFD43B>"))
                        .tooltip(parse(playerId, "<gray>Download " + escape(cm.loader()) + " mod v" + escape(cm.version()) + "</gray>"))
                        .width(135)
                        .action(DialogAction.staticAction(ClickEvent.openUrl(cm.url().trim())))
                        .build());
            }
        }
        ActionButton close = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY)).width(120).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(playerId, "<gradient:#74C0FC:#63E6BE><bold>✦ GameCraft 3D Client Mods</bold></gradient>"))
                        .canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).body(body).build())
                .type(buttons.isEmpty() ? DialogType.notice(close)
                        : DialogType.multiAction(buttons).columns(2).exitAction(close).build()));
        dialogs.show(playerId, dialog);
    }

    private static boolean isSafeHttpUrl(String url) {
        if (url == null || url.isBlank()) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    private String prettyGame(String id) {
        if (id == null || id.isBlank() || id.equalsIgnoreCase("overall")) return "Overall";
        if (plugin.moduleManager() != null) {
            var m = plugin.moduleManager().getModule(id);
            if (m.isPresent()) return m.get().descriptor().displayName();
        }
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            case "blackjack" -> "Blackjack";
            case "roulette" -> "Roulette";
            default -> capitalize(id);
        };
    }

    private static String capitalize(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1).replace('-', ' ');
    }
}
