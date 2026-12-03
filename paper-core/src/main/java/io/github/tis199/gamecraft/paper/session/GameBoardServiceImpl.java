package io.github.tis199.gamecraft.paper.session;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameBoardService;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Paper side of the versioned, validated GameCraft client-mod protocol. */
public final class GameBoardServiceImpl implements GameBoardService, PluginMessageListener, Listener, AutoCloseable {
    public static final String CLIENT_CHANNEL = "gamecraft:client";
    public static final String SCENE_CHANNEL = "gamecraft:scene";
    private static final int PROTOCOL = 1;
    private static final int MAX_PAYLOAD_BYTES = 30_000;
    private static final double VIEW_DISTANCE_SQUARED = 48.0 * 48.0;

    private final GameCraftPlugin plugin;
    private final GameSessionManagerImpl sessions;
    private final PaperScheduler scheduler;
    private final Map<UUID, Snapshot> activeScenes = new ConcurrentHashMap<>();
    private final Map<UUID, Snapshot> privateHands = new ConcurrentHashMap<>();
    private final Set<UUID> moddedClients = ConcurrentHashMap.newKeySet();
    private final Set<UUID> active2DViewers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastActionNanos = new ConcurrentHashMap<>();
    private final Map<UUID, SyncCell> sceneSyncCells = new ConcurrentHashMap<>();

    public GameBoardServiceImpl(GameCraftPlugin plugin, GameSessionManagerImpl sessions, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.scheduler = scheduler;
        var messenger = Bukkit.getMessenger();
        messenger.registerOutgoingPluginChannel(plugin, CLIENT_CHANNEL);
        messenger.registerIncomingPluginChannel(plugin, CLIENT_CHANNEL, this);
        messenger.registerOutgoingPluginChannel(plugin, SCENE_CHANNEL);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean isClientModReady(UUID playerId) {
        return moddedClients.contains(playerId);
    }

    public boolean is2DGameplayEnabled() {
        return plugin.getConfig().getBoolean("gameplay.enable-2d-mode", true);
    }

    public boolean uses2DMode(UUID playerId) {
        if (playerId == null) return false;
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId)) return false;
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) return false;
        if (!is2DGameplayEnabled()) return false;
        if (!moddedClients.contains(playerId)) return true;
        Player online = Bukkit.getPlayer(playerId);
        ProfileStatsStore.PlayerProfile profile = plugin.storage() != null
                ? plugin.storage().getCachedProfile(playerId, online != null ? online.getName() : "Player")
                : null;
        ProfileStatsStore.RenderMode pref = profile != null ? profile.renderMode() : ProfileStatsStore.RenderMode.AUTO;
        if (pref == ProfileStatsStore.RenderMode.MODE_2D) return true;
        if (pref == ProfileStatsStore.RenderMode.MODE_3D) return false;
        return "2d".equalsIgnoreCase(plugin.getConfig().getString("gameplay.default-modded-mode", "3d"));
    }

    public boolean isClientReadyOrBedrock(UUID playerId) {
        if (plugin.viaVersion() != null && plugin.viaVersion().isLegacyBlocked(playerId)) return false;
        return moddedClients.contains(playerId)
                || (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId))
                || (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId))
                || is2DGameplayEnabled();
    }

    public void mark2DClosed(UUID playerId) {
        if (playerId != null) active2DViewers.remove(playerId);
    }

    private boolean supportsDrawOffer(String gameId) {
        if (plugin.moduleManager() != null) {
            GameModule module = plugin.moduleManager().getModule(gameId).orElse(null);
            if (module != null) return module.supportsDrawOffer();
        }
        return "chess".equals(gameId) || "checkers".equals(gameId);
    }

    private boolean hasPrivateHands(String gameId) {
        if (plugin.moduleManager() != null) {
            GameModule module = plugin.moduleManager().getModule(gameId).orElse(null);
            if (module != null) return module.hasPrivateHands();
        }
        return "uno".equals(gameId);
    }

    public boolean isValidChoice(UUID sessionId, UUID playerId, String actionType, String choice) {
        Snapshot snapshot = activeScenes.get(sessionId);
        if (snapshot == null || !snapshot.actionType().equals(actionType)) return false;
        GameSession session = sessions.getSession(sessionId).orElse(null);
        if (session == null || !session.players().contains(playerId)) return false;
        if ("draw-offer".equals(choice) && supportsDrawOffer(snapshot.gameId())) {
            return !session.isComputerOpponent() && session.players().size() >= 2;
        }
        boolean allowedTurn = snapshot.privatePlayerId() == null || snapshot.privatePlayerId().equals(playerId);
        return allowedTurn && snapshot.options().stream().anyMatch(option -> option.id().equals(choice));
    }

    public String currentSceneTitle(UUID sessionId) {
        Snapshot snapshot = activeScenes.get(sessionId);
        return snapshot == null ? "" : snapshot.title();
    }

    @Override
    public void publish(GameSession session, UUID privatePlayerId, String title, List<MenuOption> options, String actionType) {
        boolean firstPublish = !activeScenes.containsKey(session.sessionId());
        UUID flippedPlayerId = resolveChessBlackPlayer(session);
        Snapshot snapshot = new Snapshot(session.sessionId(), session.moduleId(), session.origin(), privatePlayerId, title,
                actionType, List.copyOf(options), "", flippedPlayerId);
        activeScenes.put(session.sessionId(), snapshot);
        if (hasPrivateHands(session.moduleId()) && privatePlayerId != null
                && options.stream().anyMatch(option -> option.id().startsWith("play:") || option.id().startsWith("hand:"))) {
            privateHands.put(privatePlayerId, snapshot);
        }
        sessions.updateGameHotbar(session, privatePlayerId, options, actionType);
        sessions.updateActionBar(session, privatePlayerId, title);

        if (privatePlayerId != null
                && plugin.bedrockBridge() != null
                && plugin.bedrockBridge().isBedrockPlayer(privatePlayerId)
                && plugin.getConfig().getBoolean("bedrock.auto-open-forms", true)) {
            scheduler.runForEntity(privatePlayerId, () -> {
                Player bedrockPlayer = Bukkit.getPlayer(privatePlayerId);
                if (bedrockPlayer != null && bedrockPlayer.isOnline()) {
                    plugin.bedrockBridge().sendBoardForm(bedrockPlayer, session, title, options, actionType, true);
                }
            }, () -> { });
        }

        // Rhea 2D Interactive Dialog dispatch for Java players in 2D mode
        if (plugin.board2DRenderer() != null && plugin.getConfig().getBoolean("gameplay.auto-open-2d-board", true)) {
            for (UUID participantId : session.players()) {
                if (!uses2DMode(participantId)) continue;
                boolean yourTurn = privatePlayerId == null || privatePlayerId.equals(participantId);
                boolean shouldShow = yourTurn || firstPublish || active2DViewers.contains(participantId);
                if (!shouldShow) continue;
                active2DViewers.add(participantId);
                List<MenuOption> viewerOptions = filterOptionsFor2DViewer(participantId, session, snapshot, yourTurn);
                scheduler.runForEntity(participantId, () -> {
                    Player p = Bukkit.getPlayer(participantId);
                    if (p != null && p.isOnline()) {
                        plugin.board2DRenderer().showBoard(p, session, title, viewerOptions, actionType, yourTurn);
                    }
                }, () -> { });
            }
        }

        // Legacy ViaBackwards / ViaRewind (< 1.21.6) clickable chat board fallback
        if (plugin.legacyChatRenderer() != null && plugin.viaVersion() != null) {
            for (UUID participantId : session.players()) {
                if (!plugin.viaVersion().usesLegacyChatFallback(participantId)) continue;
                boolean yourTurn = privatePlayerId == null || privatePlayerId.equals(participantId);
                if (!yourTurn && !firstPublish) continue;
                List<MenuOption> viewerOptions = filterOptionsFor2DViewer(participantId, session, snapshot, yourTurn);
                scheduler.runForEntity(participantId, () -> {
                    Player p = Bukkit.getPlayer(participantId);
                    if (p != null && p.isOnline()) {
                        plugin.legacyChatRenderer().sendLegacyBoard(p, session, title, viewerOptions, actionType, yourTurn);
                    }
                }, () -> { });
            }
        }

        scheduler.runGlobal(() -> {
            if (activeScenes.get(snapshot.sessionId()) != snapshot) return;
            Snapshot resolved = resolveWorld(snapshot);
            if (resolved == null || !activeScenes.replace(snapshot.sessionId(), snapshot, resolved)) return;
            if (privatePlayerId != null) privateHands.replace(privatePlayerId, snapshot, resolved);
            String payload = scenePacket(resolved, privatePlayerId, false).toString();
            if (payload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
                plugin.getLogger().warning("Game board 3D packet exceeded the client limit; 3D update skipped for "
                        + session.sessionId());
                return;
            }
            for (Player viewer : Bukkit.getOnlinePlayers()) sendSceneTo(viewer.getUniqueId(), resolved);
        });
    }

    @Override
    public void clear(UUID sessionId) {
        List<UUID> participants = sessions.getSession(sessionId).map(GameSession::players).orElse(List.of());
        clear(sessionId, participants);
    }

    public void clear(UUID sessionId, List<UUID> participantIds) {
        Snapshot snapshot = activeScenes.remove(sessionId);
        privateHands.entrySet().removeIf(entry -> entry.getValue().sessionId().equals(sessionId));
        if (participantIds != null) {
            for (UUID pid : participantIds) {
                if (active2DViewers.remove(pid) && plugin.isEnabled()) {
                    scheduler.runForEntity(pid, () -> {
                        Player p = Bukkit.getPlayer(pid);
                        if (p != null && p.isOnline()) p.closeDialog();
                    }, () -> { });
                }
            }
        }
        if (snapshot == null) return;
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "clear");
        packet.addProperty("session", sessionId.toString());
        String payload = packet.toString();
        if (!plugin.isEnabled()) {
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (moddedClients.contains(viewer.getUniqueId())) {
                    try { send(viewer, SCENE_CHANNEL, payload); } catch (RuntimeException ignored) { }
                }
            }
            return;
        }
        scheduler.runGlobal(() -> {
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                UUID viewerId = viewer.getUniqueId();
                if (!moddedClients.contains(viewerId)) continue;
                scheduler.runForEntity(viewerId, () -> {
                    Player current = Bukkit.getPlayer(viewerId);
                    if (current != null && current.isOnline()) send(current, SCENE_CHANNEL, payload);
                }, () -> { });
            }
        });
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!CLIENT_CHANNEL.equals(channel) || message.length == 0 || message.length > 4096) return;
        try {
            JsonObject packet = JsonParser.parseString(decodeString(message)).getAsJsonObject();
            if (packet.get("protocol").getAsInt() != PROTOCOL) return;
            String kind = packet.get("kind").getAsString();
            if (kind.equals("hello")) {
                moddedClients.add(player.getUniqueId());
                sceneSyncCells.put(player.getUniqueId(), syncCell(player.getLocation()));
                acknowledge(player);
                syncVisibleScenes(player);
                if (plugin.furniture() != null) plugin.furniture().sync(player);
                if (plugin.luckPerms() != null) plugin.luckPerms().signalContextUpdate(player);
            } else if (kind.equals("action")) {
                handleAction(player, packet);
            } else if (kind.equals("open_hand")) {
                handleOpenHand(player, packet);
            }
        } catch (RuntimeException exception) {
            plugin.getLogger().fine("Ignored malformed GameCraft client packet from " + player.getName());
        }
    }

    private void handleAction(Player player, JsonObject packet) {
        UUID sessionId = UUID.fromString(packet.get("session").getAsString());
        Snapshot snapshot = activeScenes.get(sessionId);
        GameSession session = sessions.getSession(sessionId).orElse(null);
        if (snapshot == null || session == null || !session.players().contains(player.getUniqueId())
                || !snapshot.gameId().equals(session.moduleId()) || !moddedClients.contains(player.getUniqueId())
                || !canView(player, snapshot.origin())) return;

        String actionType = packet.get("actionType").getAsString();
        String choice = packet.get("choice").getAsString();
        if (!isValidChoice(sessionId, player.getUniqueId(), actionType, choice)) return;

        long now = System.nanoTime();
        Long previous = lastActionNanos.get(player.getUniqueId());
        if (previous != null && now - previous < 60_000_000L) return;
        lastActionNanos.put(player.getUniqueId(), now);
        session.sendAction(new GameAction(actionType, player.getUniqueId(), Map.of("choice", choice)));
    }

    private void handleOpenHand(Player player, JsonObject packet) {
        UUID sessionId = UUID.fromString(packet.get("session").getAsString());
        openHand(player, sessionId);
    }

    public void openBedrockBoard(Player player, UUID sessionId) {
        if (plugin.bedrockBridge() == null) return;
        GameSession session = sessions.getSession(sessionId).orElse(null);
        Snapshot snapshot = activeScenes.get(sessionId);
        if (session == null || snapshot == null || !session.players().contains(player.getUniqueId())) return;
        boolean yourTurn = snapshot.privatePlayerId() == null || snapshot.privatePlayerId().equals(player.getUniqueId());
        plugin.bedrockBridge().sendBoardForm(player, session, snapshot.title(), snapshot.options(), snapshot.actionType(), yourTurn);
    }

    public void open2DBoard(Player player, UUID sessionId) {
        if (player == null) return;
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(player.getUniqueId())) {
            openBedrockBoard(player, sessionId);
            return;
        }
        GameSession session = sessions.getSession(sessionId).orElse(null);
        Snapshot snapshot = activeScenes.get(sessionId);
        if (session == null || snapshot == null || !session.players().contains(player.getUniqueId())) return;
        boolean yourTurn = snapshot.privatePlayerId() == null || snapshot.privatePlayerId().equals(player.getUniqueId());
        List<MenuOption> viewerOptions = filterOptionsFor2DViewer(player.getUniqueId(), session, snapshot, yourTurn);
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(player.getUniqueId())
                && plugin.legacyChatRenderer() != null) {
            plugin.legacyChatRenderer().sendLegacyBoard(player, session, snapshot.title(), viewerOptions, snapshot.actionType(), yourTurn);
            return;
        }
        if (plugin.board2DRenderer() == null) return;
        active2DViewers.add(player.getUniqueId());
        plugin.board2DRenderer().showBoard(player, session, snapshot.title(), viewerOptions, snapshot.actionType(), yourTurn);
    }

    private List<MenuOption> filterOptionsFor2DViewer(UUID viewerId, GameSession session, Snapshot snapshot, boolean yourTurn) {
        if (yourTurn) return snapshot.options();
        List<MenuOption> filtered = new java.util.ArrayList<>();
        for (MenuOption opt : snapshot.options()) {
            if (opt.id().startsWith("play:") || opt.id().startsWith("hand:")
                    || ("roulette".equals(snapshot.gameId()) && opt.id().startsWith("r:"))) continue;
            filtered.add(opt);
        }
        if (hasPrivateHands(snapshot.gameId())) {
            Snapshot ownHand = privateHands.get(viewerId);
            if (ownHand != null && ownHand.sessionId().equals(session.sessionId())) {
                for (MenuOption card : ownHand.options()) {
                    if (card.id().startsWith("play:") || card.id().startsWith("hand:")) {
                        String holdId = card.id().startsWith("play:") ? "hand:" + card.id().substring(5) : card.id();
                        String holdTitle = card.title().replaceFirst("^Play\\s+", "Hold ");
                        filtered.add(new MenuOption(holdId, holdTitle, card.description()));
                    }
                }
            }
        }
        return filtered;
    }

    /** Immediately refreshes a player's active match UI when switching between 2D and 3D modes. */
    public void refreshViewAfterModeSwitch(Player player) {
        if (player == null) return;
        if (plugin.luckPerms() != null) plugin.luckPerms().signalContextUpdate(player);
        UUID playerId = player.getUniqueId();
        GameSession session = sessions.getPlayerSession(playerId).orElse(null);
        if (session == null) return;
        Snapshot snapshot = activeScenes.get(session.sessionId());
        if (snapshot == null) return;
        sessions.updateGameHotbar(session, snapshot.privatePlayerId(), snapshot.options(), snapshot.actionType());
        if (uses2DMode(playerId)) {
            open2DBoard(player, session.sessionId());
        } else {
            active2DViewers.remove(playerId);
            scheduler.runForEntity(playerId, () -> {
                Player current = Bukkit.getPlayer(playerId);
                if (current != null && current.isOnline()) {
                    current.closeDialog();
                    resyncPlayerScenes(current);
                }
            }, () -> { });
        }
    }

    public void openHand(Player player, UUID sessionId) {
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(player.getUniqueId())) {
            openBedrockBoard(player, sessionId);
            return;
        }
        if (uses2DMode(player.getUniqueId())) {
            open2DBoard(player, sessionId);
            return;
        }
        GameSession session = sessions.getSession(sessionId).orElse(null);
        Snapshot current = activeScenes.get(sessionId);
        Snapshot snapshot = privateHands.get(player.getUniqueId());
        if (session == null || !session.players().contains(player.getUniqueId()) || !moddedClients.contains(player.getUniqueId())) {
            return;
        }
        if (current != null && hasPrivateHands(current.gameId())
                && !player.getUniqueId().equals(current.privatePlayerId())) {
            player.sendActionBar(Component.text("Wait for your turn to play cards from your hand.", NamedTextColor.YELLOW));
            return;
        }
        if (snapshot == null || !hasPrivateHands(snapshot.gameId())
                || !player.getUniqueId().equals(snapshot.privatePlayerId()) || !snapshot.sessionId().equals(sessionId)
                || snapshot.worldKey().isBlank()) {
            player.sendActionBar(Component.text("Your hand is not ready right now.", NamedTextColor.GRAY));
            return;
        }
        JsonObject hand = scenePacket(snapshot, player.getUniqueId(), false);
        hand.addProperty("kind", "open_hand");
        send(player, SCENE_CHANNEL, hand.toString());
    }

    private void acknowledge(Player player) {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "hello_ack");
        send(player, SCENE_CHANNEL, packet.toString());
    }

    /** Sends an open-toast style custom in-game toast notification directly to a modded Java client. */
    public void sendModToast(Player player, String iconModel, String frame, String title, String subtitle, int accentArgb) {
        if (player == null || !moddedClients.contains(player.getUniqueId())) return;
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "toast");
        packet.addProperty("icon", iconModel);
        packet.addProperty("frame", frame);
        packet.addProperty("title", title);
        packet.addProperty("subtitle", subtitle);
        packet.addProperty("accent", accentArgb);
        send(player, SCENE_CHANNEL, packet.toString());
    }

    private void syncVisibleScenes(Player player) {
        UUID viewerId = player.getUniqueId();
        activeScenes.values().stream()
                .filter(snapshot -> !snapshot.worldKey().isBlank())
                .filter(snapshot -> canView(player, snapshot.origin()))
                .map(snapshot -> scenePacket(snapshot,
                        snapshot.privatePlayerId() != null && snapshot.privatePlayerId().equals(viewerId) ? viewerId : null,
                        viewerId.equals(snapshot.flippedPlayerId()))
                        .toString())
                .forEach(payload -> send(player, SCENE_CHANNEL, payload));
    }

    private static UUID resolveChessBlackPlayer(GameSession session) {
        if (session == null || !"chess".equals(session.moduleId())) return null;
        for (UUID pid : session.players()) {
            if (session.seatOf(pid) == 1) return pid;
        }
        return null;
    }

    private static JsonObject scenePacket(Snapshot snapshot, UUID recipientId, boolean flipped) {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "scene");
        packet.addProperty("session", snapshot.sessionId().toString());
        packet.addProperty("game", snapshot.gameId());
        packet.addProperty("world", snapshot.worldKey());
        packet.addProperty("x", snapshot.origin().x());
        packet.addProperty("y", snapshot.origin().y());
        packet.addProperty("z", snapshot.origin().z());
        packet.addProperty("title", snapshot.title());
        packet.addProperty("actionType", snapshot.actionType());
        if (flipped) {
            packet.addProperty("flipped", true);
        }
        JsonArray options = new JsonArray();
        boolean waiting = snapshot.privatePlayerId() != null && !snapshot.privatePlayerId().equals(recipientId);
        for (MenuOption option : snapshot.options()) {
            if (waiting && (option.id().startsWith("play:") || option.id().startsWith("hand:")
                    || ("roulette".equals(snapshot.gameId()) && option.id().startsWith("r:")))) continue;
            JsonObject item = new JsonObject();
            item.addProperty("id", option.id());
            item.addProperty("title", option.title());
            JsonArray descriptions = new JsonArray();
            option.description().forEach(descriptions::add);
            item.add("description", descriptions);
            options.add(item);
        }
        packet.add("options", options);
        return packet;
    }

    private static boolean canView(Player player, GameLocation origin) {
        if (!player.getWorld().getUID().equals(origin.worldId())) return false;
        double x = player.getLocation().getX() - origin.x();
        double y = player.getLocation().getY() - origin.y();
        double z = player.getLocation().getZ() - origin.z();
        return x * x + y * y + z * z <= VIEW_DISTANCE_SQUARED;
    }

    private void send(Player player, String channel, String json) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        if (text.length > 32_700) {
            plugin.getLogger().warning("Dropped oversized GameCraft packet (" + text.length + " bytes) to " + player.getName());
            return;
        }
        ByteArrayOutputStream packet = new ByteArrayOutputStream(text.length + 5);
        int remaining = text.length;
        while ((remaining & 0xFFFFFF80) != 0) {
            packet.write((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        packet.write(remaining);
        packet.writeBytes(text);
        player.sendPluginMessage(plugin, channel, packet.toByteArray());
    }

    private static String decodeString(byte[] packet) {
        int length = 0;
        int shift = 0;
        int cursor = 0;
        while (true) {
            if (cursor >= packet.length || shift > 21) throw new IllegalArgumentException("Invalid string length");
            int value = packet[cursor++] & 0xFF;
            length |= (value & 0x7F) << shift;
            if ((value & 0x80) == 0) break;
            shift += 7;
        }
        if (length < 0 || length > 4096 || cursor + length != packet.length) {
            throw new IllegalArgumentException("Invalid string payload size");
        }
        return new String(packet, cursor, length, StandardCharsets.UTF_8);
    }

    @EventHandler
    public void onRegisterChannel(PlayerRegisterChannelEvent event) {
        if (!SCENE_CHANNEL.equals(event.getChannel())) return;
        Player player = event.getPlayer();
        if (!moddedClients.contains(player.getUniqueId())) return;
        scheduler.runForEntity(player.getUniqueId(), () -> {
            Player current = Bukkit.getPlayer(player.getUniqueId());
            if (current != null && current.isOnline()) {
                acknowledge(current);
                syncVisibleScenes(current);
            }
        }, () -> { });
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        resyncPlayerScenes(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getTo() == null) return;
        Player player = event.getPlayer();
        if (!moddedClients.contains(player.getUniqueId())) return;
        sceneSyncCells.put(player.getUniqueId(), syncCell(event.getTo()));
        resyncPlayerScenes(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onViewerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (event.getFrom().getWorld().equals(event.getTo().getWorld())
                && (event.getFrom().getBlockX() >> 4) == (event.getTo().getBlockX() >> 4)
                && (event.getFrom().getBlockZ() >> 4) == (event.getTo().getBlockZ() >> 4)) return;

        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (!moddedClients.contains(playerId)) return;
        SyncCell next = syncCell(event.getTo());
        SyncCell previous = sceneSyncCells.put(playerId, next);
        if (next.equals(previous)) return;
        resyncPlayerScenes(player);
    }

    private void resyncPlayerScenes(Player player) {
        UUID playerId = player.getUniqueId();
        if (!moddedClients.contains(playerId)) return;
        scheduler.runForEntity(playerId, () -> {
            Player current = Bukkit.getPlayer(playerId);
            if (current == null || !current.isOnline()) return;
            sceneSyncCells.put(playerId, syncCell(current.getLocation()));
            for (Snapshot snapshot : activeScenes.values()) {
                if (!snapshot.worldKey().isBlank() && !canView(current, snapshot.origin())) {
                    sendClear(current, snapshot.sessionId());
                }
            }
            syncVisibleScenes(current);
        }, () -> { });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        moddedClients.remove(id);
        active2DViewers.remove(id);
        lastActionNanos.remove(id);
        sceneSyncCells.remove(id);
        privateHands.remove(id);
    }

    private Snapshot resolveWorld(Snapshot snapshot) {
        World world = Bukkit.getWorld(snapshot.origin().worldId());
        if (world == null) return null;
        return new Snapshot(snapshot.sessionId(), snapshot.gameId(), snapshot.origin(), snapshot.privatePlayerId(),
                snapshot.title(), snapshot.actionType(), snapshot.options(), world.getKey().toString(),
                snapshot.flippedPlayerId());
    }

    private void sendSceneTo(UUID viewerId, Snapshot snapshot) {
        if (!moddedClients.contains(viewerId)) return;
        scheduler.runForEntity(viewerId, () -> {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer == null || !canView(viewer, snapshot.origin())) return;
            UUID recipient = snapshot.privatePlayerId() != null && snapshot.privatePlayerId().equals(viewerId)
                    ? viewerId : null;
            boolean flipped = viewerId.equals(snapshot.flippedPlayerId());
            send(viewer, SCENE_CHANNEL, scenePacket(snapshot, recipient, flipped).toString());
        }, () -> { });
    }

    private void sendClear(Player player, UUID sessionId) {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "clear");
        packet.addProperty("session", sessionId.toString());
        send(player, SCENE_CHANNEL, packet.toString());
    }

    private static SyncCell syncCell(Location loc) {
        return new SyncCell(loc.getWorld().getUID(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    @Override
    public void close() {
        activeScenes.clear();
        privateHands.clear();
        moddedClients.clear();
        active2DViewers.clear();
        lastActionNanos.clear();
        sceneSyncCells.clear();
        var messenger = Bukkit.getMessenger();
        messenger.unregisterIncomingPluginChannel(plugin, CLIENT_CHANNEL, this);
        messenger.unregisterOutgoingPluginChannel(plugin, CLIENT_CHANNEL);
        messenger.unregisterOutgoingPluginChannel(plugin, SCENE_CHANNEL);
    }

    private record Snapshot(UUID sessionId, String gameId, GameLocation origin, UUID privatePlayerId, String title,
                            String actionType, List<MenuOption> options, String worldKey, UUID flippedPlayerId) { }

    private record SyncCell(UUID world, int chunkX, int chunkZ) { }
}
