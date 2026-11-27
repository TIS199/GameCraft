package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Automatic Match Chat Channel manager for multiplayer GameCraft sessions.
 *
 * <ul>
 *   <li><b>When VentureChat is installed</b>: Uses pure reflection (zero GPL-3.0 VentureChat code bundled) to
 *       switch multiplayer participants into a configured VentureChat channel (if present) and/or scope
 *       {@code VentureChatEvent} recipients strictly to the active match, restoring each player's original
 *       VentureChat channel as soon as the match finishes.</li>
 *   <li><b>When VentureChat is NOT installed</b>: Manages private match chat channels standalone via Paper's
 *       {@code AsyncChatEvent}, touching chat ONLY for players currently in Match Chat mode during a match.</li>
 * </ul>
 */
public final class MatchChatService implements Listener, AutoCloseable {
    private static final String VENTURE_EVENT = "mineverse.Aust1n46.chat.api.events.VentureChatEvent";
    private static final String VENTURE_API = "mineverse.Aust1n46.chat.api.MineverseChatAPI";
    private static final String VENTURE_CHANNEL = "mineverse.Aust1n46.chat.channel.ChatChannel";
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;
    private final Set<UUID> matchChatEnabled = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Object> savedVentureChannel = new ConcurrentHashMap<>();
    private final boolean ventureChatHooked;

    public MatchChatService(GameCraftPlugin plugin, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        this.ventureChatHooked = registerVentureChatHook();
    }

    public boolean isVentureChatHooked() {
        return ventureChatHooked;
    }

    public boolean isAutoChannelEnabled() {
        return plugin.getConfig().getBoolean("chat.auto-match-channel", true);
    }

    public boolean isInMatchChat(UUID playerId) {
        return playerId != null && matchChatEnabled.contains(playerId);
    }

    /** Called when a multiplayer match starts (2+ human players). */
    public void onMultiplayerMatchStart(GameSession session) {
        if (!isAutoChannelEnabled() || session == null || session.players().size() < 2) return;
        String gameName = prettyGame(session.moduleId());
        String globalPrefix = plugin.getConfig().getString("chat.global-prefix", "!");
        for (UUID playerId : session.players()) {
            matchChatEnabled.add(playerId);
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null || !player.isOnline()) return;
                switchVentureChatChannel(player);
                if (plugin.luckPerms() != null) plugin.luckPerms().signalContextUpdate(player);
                player.sendMessage(MINI.deserialize(
                        "<dark_gray>[</dark_gray><#63E6BE><bold>✦ Match Chat</bold></#63E6BE><dark_gray>]</dark_gray> "
                                + "<#E9ECEF>Switched to private <#FFD43B>" + MINI.escapeTags(gameName)
                                + "</#FFD43B> match channel. Prefix with <#74C0FC>" + MINI.escapeTags(globalPrefix)
                                + "</#74C0FC> for global chat or use <#74C0FC>/gc chat</#74C0FC> to toggle.</#E9ECEF>"));
            }, () -> { });
        }
    }

    /** Called when a match ends or cancels. */
    public void onMatchEnd(GameSession session) {
        if (session == null) return;
        for (UUID playerId : session.players()) {
            leaveMatchChat(playerId, true);
        }
    }

    public boolean toggleMatchChat(Player player, Boolean explicitMatchMode) {
        UUID id = player.getUniqueId();
        boolean inMatch = plugin.services().sessions().getPlayerSession(id)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS && s.players().size() >= 2)
                .isPresent();
        if (!inMatch) {
            matchChatEnabled.remove(id);
            restoreVentureChatChannel(player);
            return false;
        }
        boolean next = explicitMatchMode != null ? explicitMatchMode : !matchChatEnabled.contains(id);
        if (next) {
            matchChatEnabled.add(id);
            switchVentureChatChannel(player);
        } else {
            matchChatEnabled.remove(id);
            restoreVentureChatChannel(player);
        }
        if (plugin.luckPerms() != null) plugin.luckPerms().signalContextUpdate(player);
        return next;
    }

    private void leaveMatchChat(UUID playerId, boolean notify) {
        boolean wasActive = matchChatEnabled.remove(playerId);
        if (!wasActive && !savedVentureChannel.containsKey(playerId)) return;
        if (!plugin.isEnabled()) {
            savedVentureChannel.remove(playerId);
            return;
        }
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline()) {
                restoreVentureChatChannel(player);
                if (plugin.luckPerms() != null) plugin.luckPerms().signalContextUpdate(player);
                if (notify) {
                    player.sendMessage(MINI.deserialize(
                            "<dark_gray>[</dark_gray><#63E6BE><bold>✦ Match Chat</bold></#63E6BE><dark_gray>]</dark_gray> "
                                    + "<#ADB5BD>Match ended — returned to your normal chat channel.</#ADB5BD>"));
                }
            } else {
                savedVentureChannel.remove(playerId);
            }
        }, () -> savedVentureChannel.remove(playerId));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        matchChatEnabled.remove(id);
        restoreVentureChatChannel(event.getPlayer());
    }

    // -------------------------------------------------------------------------
    // Paper AsyncChatEvent handler (HIGH priority: cancels before VentureChat
    // HIGHEST and DiscordSRV MONITOR so private match chat NEVER leaks to Discord)
    // -------------------------------------------------------------------------
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        boolean usesDedicatedVentureChannel = ventureChatHooked
                && !plugin.getConfig().getString("chat.venturechat-channel", "").trim().isEmpty();
        if (usesDedicatedVentureChannel) return; // Dedicated VentureChat channel handles routing
        Player sender = event.getPlayer();
        UUID senderId = sender.getUniqueId();
        if (!matchChatEnabled.contains(senderId)) return;
        GameSession session = plugin.services().sessions().getPlayerSession(senderId)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS && s.players().size() >= 2)
                .orElse(null);
        if (session == null) {
            matchChatEnabled.remove(senderId);
            return;
        }
        String raw = PLAIN.serialize(event.message());
        String globalPrefix = plugin.getConfig().getString("chat.global-prefix", "!");
        if (!globalPrefix.isEmpty() && raw.startsWith(globalPrefix) && raw.length() > globalPrefix.length()) {
            event.message(Component.text(raw.substring(globalPrefix.length()).trim()));
            return; // Let global chat plugins & DiscordSRV handle normally!
        }
        event.setCancelled(true);
        deliverMatchChat(session, sender, raw);
    }

    // -------------------------------------------------------------------------
    // VentureChat Reflection Hook
    // -------------------------------------------------------------------------
    private boolean registerVentureChatHook() {
        Plugin vc = Bukkit.getPluginManager().getPlugin("VentureChat");
        if (vc == null || !vc.isEnabled()) return false;
        try {
            Class<?> raw = Class.forName(VENTURE_EVENT, false, vc.getClass().getClassLoader());
            if (!Event.class.isAssignableFrom(raw)) return false;
            @SuppressWarnings("unchecked")
            Class<? extends Event> eventClass = (Class<? extends Event>) raw;
            EventExecutor executor = (ignored, ev) -> handleVentureChatEvent(ev);
            Bukkit.getPluginManager().registerEvent(eventClass, this, EventPriority.HIGHEST, executor, plugin, false);
            plugin.getLogger().info("VentureChat detected; GameCraft match chat channel hooks enabled.");
            return true;
        } catch (ReflectiveOperationException | IllegalArgumentException ex) {
            plugin.getLogger().warning("VentureChat was detected, but match chat hook could not be registered: " + ex.getMessage());
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private void handleVentureChatEvent(Event event) {
        // When chat.venturechat-channel is blank, onAsyncChat already owns Match Chat AND '!' global bypass.
        if (plugin.getConfig().getString("chat.venturechat-channel", "").trim().isEmpty()) return;
        try {
            Object mcp = event.getClass().getMethod("getMineverseChatPlayer").invoke(event);
            if (mcp == null) return;
            UUID senderId = (UUID) mcp.getClass().getMethod("getUUID").invoke(mcp);
            if (!matchChatEnabled.contains(senderId)) return;
            GameSession session = plugin.services().sessions().getPlayerSession(senderId)
                    .filter(s -> s.state() == GameSessionState.IN_PROGRESS && s.players().size() >= 2)
                    .orElse(null);
            if (session == null) {
                matchChatEnabled.remove(senderId);
                return;
            }
            String rawChat = String.valueOf(event.getClass().getMethod("getChat").invoke(event));
            String stripped = rawChat.replaceAll("§[0-9A-FK-ORa-fk-or]", "").trim();
            String globalPrefix = plugin.getConfig().getString("chat.global-prefix", "!");
            if (!globalPrefix.isEmpty() && stripped.startsWith(globalPrefix) && stripped.length() > globalPrefix.length()) {
                return; // Let VentureChat broadcast normally to global channel
            }
            Set<Player> recipients = (Set<Player>) event.getClass().getMethod("getRecipients").invoke(event);
            if (recipients != null) recipients.clear();
            Player sender = Bukkit.getPlayer(senderId);
            if (sender != null) {
                deliverMatchChat(session, sender, stripped);
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().fine("VentureChat match-channel intercept skipped: " + ex.getMessage());
        }
    }

    private void switchVentureChatChannel(Player player) {
        if (!ventureChatHooked || player == null) return;
        String channelName = plugin.getConfig().getString("chat.venturechat-channel", "").trim();
        if (channelName.isEmpty()) return;
        Plugin vc = Bukkit.getPluginManager().getPlugin("VentureChat");
        if (vc == null || !vc.isEnabled()) return;
        try {
            ClassLoader cl = vc.getClass().getClassLoader();
            Class<?> apiClass = Class.forName(VENTURE_API, false, cl);
            Class<?> chClass = Class.forName(VENTURE_CHANNEL, false, cl);
            Object targetChannel = chClass.getMethod("getChannel", String.class).invoke(null, channelName);
            if (targetChannel == null) return;
            Object mcp = apiClass.getMethod("getOnlineMineverseChatPlayer", Player.class).invoke(null, player);
            if (mcp == null) return;
            Object previous = mcp.getClass().getMethod("getCurrentChannel").invoke(mcp);
            if (previous != null) savedVentureChannel.putIfAbsent(player.getUniqueId(), previous);
            String realName = String.valueOf(chClass.getMethod("getName").invoke(targetChannel));
            mcp.getClass().getMethod("addListening", String.class).invoke(mcp, realName);
            mcp.getClass().getMethod("setCurrentChannel", chClass).invoke(mcp, targetChannel);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private void restoreVentureChatChannel(Player player) {
        if (player == null) return;
        Object previous = savedVentureChannel.remove(player.getUniqueId());
        if (!ventureChatHooked || previous == null) return;
        Plugin vc = Bukkit.getPluginManager().getPlugin("VentureChat");
        if (vc == null || !vc.isEnabled()) return;
        try {
            ClassLoader cl = vc.getClass().getClassLoader();
            Class<?> apiClass = Class.forName(VENTURE_API, false, cl);
            Class<?> chClass = Class.forName(VENTURE_CHANNEL, false, cl);
            Object mcp = apiClass.getMethod("getOnlineMineverseChatPlayer", Player.class).invoke(null, player);
            if (mcp != null && chClass.isInstance(previous)) {
                mcp.getClass().getMethod("setCurrentChannel", chClass).invoke(mcp, previous);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private void deliverMatchChat(GameSession session, Player sender, String plainMessage) {
        String gameName = prettyGame(session.moduleId());
        for (UUID memberId : session.players()) {
            String flaggedSender = plugin.flagService() != null
                    ? plugin.flagService().formatPlayerMiniForViewer(sender.getUniqueId(), sender.getName(), memberId)
                    : MINI.escapeTags(sender.getName());
            Component formatted = MINI.deserialize(
                    "<dark_gray>[</dark_gray><#63E6BE><bold>✦ " + MINI.escapeTags(gameName) + "</bold></#63E6BE><dark_gray>]</dark_gray> "
                            + flaggedSender + "<dark_gray>:</dark_gray> <#F8F9FA>" + MINI.escapeTags(plainMessage) + "</#F8F9FA>");
            scheduler.runForEntity(memberId, () -> {
                Player target = Bukkit.getPlayer(memberId);
                if (target != null && target.isOnline()) {
                    target.sendMessage(formatted);
                }
            }, () -> { });
        }
    }

    private static String prettyGame(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) return "Match";
        return switch (moduleId.toLowerCase(Locale.ROOT)) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> Character.toUpperCase(moduleId.charAt(0)) + moduleId.substring(1).replace('-', ' ');
        };
    }

    @Override
    public void close() {
        for (UUID id : Set.copyOf(matchChatEnabled)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) restoreVentureChatChannel(p);
        }
        matchChatEnabled.clear();
        savedVentureChannel.clear();
    }
}
