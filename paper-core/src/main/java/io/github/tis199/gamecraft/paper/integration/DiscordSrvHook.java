package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.awt.Color;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Pure-reflection DiscordSRV hook (zero GPL-3.0 DiscordSRV code bundled).
 * Posts styled Discord embeds (or plain-text summaries) on match completions, win-streak milestones,
 * and optional room invitations into any configured DiscordSRV channel name or numeric Discord channel ID.
 * Supports both shaded DiscordSRV JDA ({@code github.scarsz.discordsrv.dependencies.jda.api.*}) and unshaded JDA.
 */
public final class DiscordSrvHook {
    private static final String DISCORD_SRV_CLASS = "github.scarsz.discordsrv.DiscordSRV";
    private static final String SHADED_EMBED_BUILDER = "github.scarsz.discordsrv.dependencies.jda.api.EmbedBuilder";
    private static final String UNSHADED_EMBED_BUILDER = "net.dv8tion.jda.api.EmbedBuilder";
    private static final String SHADED_MESSAGE_EMBED = "github.scarsz.discordsrv.dependencies.jda.api.entities.MessageEmbed";
    private static final String UNSHADED_MESSAGE_EMBED = "net.dv8tion.jda.api.entities.MessageEmbed";

    private final GameCraftPlugin plugin;
    private final boolean hooked;

    public DiscordSrvHook(GameCraftPlugin plugin) {
        this.plugin = plugin;
        Plugin dsrv = Bukkit.getPluginManager().getPlugin("DiscordSRV");
        this.hooked = dsrv != null && dsrv.isEnabled()
                && plugin.getConfig().getBoolean("integrations.discordsrv.enabled", true);
        if (hooked) {
            plugin.getLogger().info("DiscordSRV detected; GameCraft match/leaderboard Discord announcements enabled (channel="
                    + plugin.getConfig().getString("integrations.discordsrv.channel", "global") + ").");
        }
    }

    public boolean isHooked() {
        return hooked && plugin.getConfig().getBoolean("integrations.discordsrv.enabled", true);
    }

    /** Announces a finished match (and optional win-streak milestone) to DiscordSRV asynchronously. */
    public void announceMatchEnd(GameSession session, UUID winnerId, String winnerDisplayName,
                                 long durationSeconds, int winnerNewElo, int winnerStreak) {
        String worldName = session != null && Bukkit.getWorld(session.origin().worldId()) != null
                ? (plugin.worldService() != null
                ? plugin.worldService().worldAlias(Bukkit.getWorld(session.origin().worldId()))
                : Bukkit.getWorld(session.origin().worldId()).getName())
                : "";
        announceMatchEnd(session, winnerId, winnerDisplayName, durationSeconds, winnerNewElo, winnerStreak, worldName);
    }

    /** Overload accepting a pre-resolved world alias so async callbacks avoid touching Bukkit/Multiverse off-thread. */
    public void announceMatchEnd(GameSession session, UUID winnerId, String winnerDisplayName,
                                 long durationSeconds, int winnerNewElo, int winnerStreak, String preResolvedWorldName) {
        if (!isHooked() || session == null) return;
        if (!plugin.getConfig().getBoolean("integrations.discordsrv.announce-matches", true)) return;
        boolean pvp = !session.isComputerOpponent() && session.players().size() >= 2;
        if (plugin.getConfig().getBoolean("integrations.discordsrv.announce-pvp-only", false) && !pvp) return;
        long minDuration = plugin.getConfig().getLong("integrations.discordsrv.min-duration-seconds", 15L);
        if (durationSeconds < minDuration) return;
        if (winnerDisplayName == null || winnerDisplayName.isBlank()) return;

        String gameName = prettyGame(session.moduleId());
        String winnerEmoji = winnerId != null && plugin.flagService() != null
                ? CountryCatalog.emoji(plugin.flagService().resolveCountryCode(winnerId, winnerDisplayName)) + " "
                : "";
        String mention = winnerId != null && plugin.getConfig().getBoolean("integrations.discordsrv.mention-linked-accounts", false)
                ? resolveDiscordMention(winnerId) : "";
        String winnerField = winnerEmoji + "**" + escapeMarkdown(winnerDisplayName) + "**"
                + (mention.isEmpty() ? "" : " (" + mention + ")");

        List<String> playersDesc = session.players().stream().map(pid -> {
            String n = session.playerName(pid);
            String fl = plugin.flagService() != null
                    ? CountryCatalog.emoji(plugin.flagService().resolveCountryCode(pid, n)) + " " : "";
            return fl + escapeMarkdown(n);
        }).toList();
        String roster = String.join(" vs ", playersDesc)
                + (session.isComputerOpponent() ? " vs 🤖 Computer (" + session.difficulty() + ")" : "");
        String durationStr = formatDuration(durationSeconds);
        String worldName = preResolvedWorldName == null ? "" : preResolvedWorldName;
        String modeLabel = pvp ? "PvP"
                : session.isComputerOpponent() ? ("vs Computer (" + session.difficulty() + ")") : "Solo";

        int milestone = plugin.getConfig().getInt("integrations.discordsrv.announce-streak-milestone", 5);
        boolean hitMilestone = winnerId != null && milestone > 0 && winnerStreak >= milestone && (winnerStreak % milestone == 0);

        String title = hitMilestone
                ? "🔥 " + gameName + " • " + winnerStreak + "-Win Streak!"
                : "🏆 " + gameName + " Match Finished";
        String desc = formatMatchSummaryText(gameName, winnerField, roster, pvp, modeLabel, durationStr, winnerNewElo, winnerStreak);

        if (plugin.getConfig().getBoolean("integrations.discordsrv.use-embeds", true)) {
            Color color = parseHexColor(plugin.getConfig().getString("integrations.discordsrv.embed-color", "#FFB703"));
            String footer = "GameCraft" + (worldName.isBlank() ? "" : " • World: " + worldName);
            sendEmbed(title, winnerField + " won **" + gameName + "**!", color,
                    List.of(
                            new Field("Players", roster, false),
                            new Field("Mode", modeLabel, true),
                            new Field("Duration", durationStr, true),
                            new Field(pvp ? "Winner ELO" : "Win Streak",
                                    pvp ? (winnerNewElo + " ELO" + (winnerStreak >= 2 ? " (🔥 " + winnerStreak + ")" : ""))
                                            : ("🔥 " + Math.max(1, winnerStreak)),
                                    true)),
                    footer);
        } else {
            sendPlainText(desc);
        }
    }

    /** Optionally announces a newly hosted multiplayer room waiting for players. */
    public void announceRoomCreated(Player host, String gameId, int capacity) {
        if (!isHooked() || host == null) return;
        if (!plugin.getConfig().getBoolean("integrations.discordsrv.announce-rooms", false)) return;
        String gameName = prettyGame(gameId);
        String flag = plugin.flagService() != null
                ? CountryCatalog.emoji(plugin.flagService().resolveCountryCode(host.getUniqueId(), host.getName())) + " " : "";
        String msg = "🎲 **" + flag + escapeMarkdown(host.getName()) + "** opened a **" + gameName
                + "** multiplayer room (`1/" + capacity + "`) — ask them in-game for a `/gc invite` to join!";
        if (plugin.getConfig().getBoolean("integrations.discordsrv.use-embeds", true)) {
            sendEmbed("🎲 New " + gameName + " Room Open!", msg, new Color(0x63E6BE), List.of(), "GameCraft Lobby");
        } else {
            sendPlainText(msg);
        }
    }

    public static String formatMatchSummaryText(String gameName, String winnerFormatted, String roster,
                                                boolean pvp, String durationStr, int winnerElo, int winnerStreak) {
        return formatMatchSummaryText(gameName, winnerFormatted, roster, pvp,
                pvp ? "PvP" : "vs Computer", durationStr, winnerElo, winnerStreak);
    }

    public static String formatMatchSummaryText(String gameName, String winnerFormatted, String roster,
                                                boolean pvp, String modeLabel, String durationStr,
                                                int winnerElo, int winnerStreak) {
        StringBuilder sb = new StringBuilder();
        sb.append("🏆 **").append(gameName).append("** — Winner: ").append(winnerFormatted)
                .append(" | ").append(roster)
                .append(" | ").append(modeLabel)
                .append(" (").append(durationStr).append(")");
        if (pvp && winnerElo > 0) sb.append(" • ").append(winnerElo).append(" ELO");
        if (winnerStreak >= 2) sb.append(" 🔥").append(winnerStreak);
        return sb.toString();
    }

    public static String formatDuration(long seconds) {
        long safe = Math.max(0L, seconds);
        long mins = safe / 60;
        long secs = safe % 60;
        return mins > 0 ? (mins + "m " + secs + "s") : (secs + "s");
    }

    private record Field(String name, String value, boolean inline) { }

    private void sendEmbed(String title, String description, Color color, List<Field> fields, String footer) {
        Plugin dsrv = Bukkit.getPluginManager().getPlugin("DiscordSRV");
        if (dsrv == null || !dsrv.isEnabled()) return;
        try {
            ClassLoader cl = dsrv.getClass().getClassLoader();
            Object channel = resolveTextChannel(cl);
            if (channel == null) return;

            Class<?> builderClass = loadFirst(cl, SHADED_EMBED_BUILDER, UNSHADED_EMBED_BUILDER);
            Class<?> embedClass = loadFirst(cl, SHADED_MESSAGE_EMBED, UNSHADED_MESSAGE_EMBED);
            if (builderClass == null || embedClass == null) {
                sendPlainText(title + " — " + description);
                return;
            }
            Object builder = builderClass.getConstructor().newInstance();
            builderClass.getMethod("setTitle", String.class).invoke(builder, title);
            builderClass.getMethod("setDescription", CharSequence.class).invoke(builder, description);
            builderClass.getMethod("setColor", Color.class).invoke(builder, color);
            Method addField = builderClass.getMethod("addField", String.class, String.class, boolean.class);
            for (Field f : fields) {
                addField.invoke(builder, f.name(), f.value(), f.inline());
            }
            if (footer != null && !footer.isBlank()) {
                builderClass.getMethod("setFooter", String.class).invoke(builder, footer);
            }
            builderClass.getMethod("setTimestamp", java.time.temporal.TemporalAccessor.class).invoke(builder, Instant.now());
            Object embed = builderClass.getMethod("build").invoke(builder);

            // Try JDA 4.4+ sendMessageEmbeds(MessageEmbed, MessageEmbed...) first, fallback to sendMessage(MessageEmbed)
            Object action = null;
            try {
                Class<?> embedArrayType = Array.newInstance(embedClass, 0).getClass();
                Method sendEmbeds = channel.getClass().getMethod("sendMessageEmbeds", embedClass, embedArrayType);
                action = sendEmbeds.invoke(channel, embed, Array.newInstance(embedClass, 0));
            } catch (NoSuchMethodException ignored) {
                Method sendSingle = channel.getClass().getMethod("sendMessage", embedClass);
                action = sendSingle.invoke(channel, embed);
            }
            if (action != null) {
                action.getClass().getMethod("queue").invoke(action);
            }
        } catch (Throwable ex) {
            plugin.getLogger().fine("DiscordSRV embed dispatch skipped: " + ex.getMessage());
        }
    }

    private void sendPlainText(String message) {
        Plugin dsrv = Bukkit.getPluginManager().getPlugin("DiscordSRV");
        if (dsrv == null || !dsrv.isEnabled()) return;
        try {
            ClassLoader cl = dsrv.getClass().getClassLoader();
            Object channel = resolveTextChannel(cl);
            if (channel == null) return;
            Object action = channel.getClass().getMethod("sendMessage", CharSequence.class).invoke(channel, message);
            if (action != null) action.getClass().getMethod("queue").invoke(action);
        } catch (Throwable ex) {
            plugin.getLogger().fine("DiscordSRV text dispatch skipped: " + ex.getMessage());
        }
    }

    private Object resolveTextChannel(ClassLoader cl) throws Exception {
        Class<?> dsrvClass = Class.forName(DISCORD_SRV_CLASS, false, cl);
        Object dsrvInst = dsrvClass.getMethod("getPlugin").invoke(null);
        if (dsrvInst == null) return null;
        String cfgChannel = plugin.getConfig().getString("integrations.discordsrv.channel", "global").trim();
        if (cfgChannel.matches("\\d{16,22}")) {
            Object jda = dsrvInst.getClass().getMethod("getJda").invoke(dsrvInst);
            if (jda != null) {
                Object byId = jda.getClass().getMethod("getTextChannelById", String.class).invoke(jda, cfgChannel);
                if (byId != null) return byId;
            }
        }
        if (!cfgChannel.isEmpty()) {
            Object dest = dsrvInst.getClass().getMethod("getDestinationTextChannelForGameChannelName", String.class)
                    .invoke(dsrvInst, cfgChannel);
            if (dest != null) return dest;
            Object opt = dsrvInst.getClass().getMethod("getOptionalTextChannel", String.class).invoke(dsrvInst, cfgChannel);
            if (opt != null) return opt;
        }
        return dsrvInst.getClass().getMethod("getMainTextChannel").invoke(dsrvInst);
    }

    private String resolveDiscordMention(UUID playerId) {
        Plugin dsrv = Bukkit.getPluginManager().getPlugin("DiscordSRV");
        if (dsrv == null || !dsrv.isEnabled()) return "";
        try {
            ClassLoader cl = dsrv.getClass().getClassLoader();
            Class<?> dsrvClass = Class.forName(DISCORD_SRV_CLASS, false, cl);
            Object inst = dsrvClass.getMethod("getPlugin").invoke(null);
            Object linkMgr = inst == null ? null : inst.getClass().getMethod("getAccountLinkManager").invoke(inst);
            Object discordId = linkMgr == null ? null : linkMgr.getClass().getMethod("getDiscordId", UUID.class).invoke(linkMgr, playerId);
            return (discordId instanceof String s && !s.isBlank()) ? "<@" + s + ">" : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Class<?> loadFirst(ClassLoader cl, String... names) {
        for (String name : names) {
            try { return Class.forName(name, false, cl); } catch (ClassNotFoundException ignored) { }
        }
        return null;
    }

    private static Color parseHexColor(String hex) {
        try {
            String clean = hex == null ? "FFB703" : hex.trim().replace("#", "");
            return new Color(Integer.parseInt(clean, 16) & 0xFFFFFF);
        } catch (NumberFormatException ignored) {
            return new Color(0xFFB703);
        }
    }

    private static String prettyGame(String id) {
        if (id == null || id.isBlank()) return "GameCraft";
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> Character.toUpperCase(id.charAt(0)) + id.substring(1).replace('-', ' ');
        };
    }

    private static String escapeMarkdown(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_").replace("`", "\\`");
    }
}
