package io.github.tis199.gamecraft.paper.proxy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Paper backend side of the `gamecraft:proxy` channel for Velocity and BungeeCord networks.
 * Syncs network-wide player/match counts, sends cross-server invites, and auto-seats transferred invitees.
 */
public final class ProxyMessagingService implements PluginMessageListener, Listener, AutoCloseable {
    public static final String CHANNEL = "gamecraft:proxy";
    public static final int PROTOCOL = 1;

    public record NetworkPlayer(UUID playerId, String name, String server) { }
    private record PendingTransferSeat(UUID hostId, long expiresAt) { }

    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;
    private final String proxyType;
    private final Map<UUID, NetworkPlayer> networkPlayers = new ConcurrentHashMap<>();
    private final Map<UUID, PendingTransferSeat> pendingSeats = new ConcurrentHashMap<>();
    private volatile int networkActiveGames;

    public ProxyMessagingService(GameCraftPlugin plugin, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.proxyType = plugin.getConfig().getString("proxy.type", "none").trim().toLowerCase(Locale.ROOT);
        if (isEnabled()) {
            var messenger = Bukkit.getMessenger();
            messenger.registerOutgoingPluginChannel(plugin, CHANNEL);
            messenger.registerIncomingPluginChannel(plugin, CHANNEL, this);
            Bukkit.getPluginManager().registerEvents(this, plugin);
            Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> sendHeartbeat(), 60L, 200L);
            plugin.getLogger().info("GameCraft proxy bridge enabled (" + proxyType + ").");
        }
    }

    public boolean isEnabled() {
        return proxyType.equals("velocity") || proxyType.equals("bungeecord")
                || proxyType.equals("bungee") || proxyType.equals("waterfall");
    }

    public String proxyType() {
        return proxyType;
    }

    public int networkActiveGames() {
        return isEnabled() ? Math.max(networkActiveGames, plugin.services().sessions().getActiveSessions().size())
                : plugin.services().sessions().getActiveSessions().size();
    }

    public List<NetworkPlayer> remotePlayers() {
        if (!isEnabled()) return List.of();
        List<NetworkPlayer> out = new ArrayList<>();
        for (NetworkPlayer np : networkPlayers.values()) {
            if (Bukkit.getPlayer(np.playerId()) == null) out.add(np);
        }
        return out;
    }

    public boolean sendCrossServerInvite(Player host, String targetName, String gameId, int joined, int capacity) {
        if (!isEnabled() || host == null) return false;
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "cross_invite");
        packet.addProperty("hostId", host.getUniqueId().toString());
        packet.addProperty("hostName", host.getName());
        packet.addProperty("targetName", targetName);
        packet.addProperty("gameId", gameId);
        packet.addProperty("joined", joined);
        packet.addProperty("capacity", capacity);
        return sendViaPlayer(host, packet);
    }

    public boolean requestCrossServerAccept(Player player, String hostName) {
        if (!isEnabled() || player == null) return false;
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "cross_accept_request");
        packet.addProperty("playerId", player.getUniqueId().toString());
        packet.addProperty("hostName", hostName == null ? "" : hostName);
        return sendViaPlayer(player, packet);
    }

    public void sendHeartbeat() {
        if (!isEnabled()) return;
        Player carrier = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) return;
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "heartbeat");
        packet.addProperty("activeGames", plugin.services().sessions().getActiveSessions().size());
        packet.addProperty("loadedModules", plugin.moduleManager() == null ? 0 : plugin.moduleManager().loadedModules().size());
        sendViaPlayer(carrier, packet);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!CHANNEL.equals(channel) || !isEnabled()) return;
        JsonObject packet = decodePacket(message);
        if (packet == null) return;
        try {
            if (!packet.has("protocol") || packet.get("protocol").getAsInt() != PROTOCOL) return;
            String kind = packet.has("kind") ? packet.get("kind").getAsString() : "";
            switch (kind) {
                case "network_state" -> {
                    if (packet.has("totalActiveGames")) {
                        networkActiveGames = packet.get("totalActiveGames").getAsInt();
                    }
                    if (packet.has("players") && packet.get("players").isJsonArray()) {
                        Map<UUID, NetworkPlayer> fresh = new ConcurrentHashMap<>();
                        JsonArray arr = packet.getAsJsonArray("players");
                        for (JsonElement el : arr) {
                            if (!el.isJsonObject()) continue;
                            JsonObject obj = el.getAsJsonObject();
                            try {
                                UUID id = UUID.fromString(obj.get("uuid").getAsString());
                                String name = obj.get("name").getAsString();
                                String srv = obj.has("server") ? obj.get("server").getAsString() : "";
                                fresh.put(id, new NetworkPlayer(id, name, srv));
                            } catch (RuntimeException ignored) { }
                        }
                        networkPlayers.clear();
                        networkPlayers.putAll(fresh);
                    }
                }
                case "cross_accept" -> {
                    UUID hostId = UUID.fromString(packet.get("hostId").getAsString());
                    UUID inviteeId = UUID.fromString(packet.get("inviteeId").getAsString());
                    Player invitee = Bukkit.getPlayer(inviteeId);
                    if (invitee != null && invitee.isOnline()) {
                        scheduler.runForEntity(inviteeId, () -> {
                            Player current = Bukkit.getPlayer(inviteeId);
                            if (current != null && current.isOnline()) {
                                plugin.roomManager().acceptTransferredPlayer(current, hostId);
                            }
                        }, () -> { });
                    } else {
                        long now = Instant.now().getEpochSecond();
                        pendingSeats.entrySet().removeIf(e -> now > e.getValue().expiresAt());
                        pendingSeats.put(inviteeId, new PendingTransferSeat(hostId, now + 20));
                    }
                }
                default -> { }
            }
        } catch (RuntimeException ignored) { }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!isEnabled()) return;
        Player joined = event.getPlayer();
        PendingTransferSeat pending = pendingSeats.remove(joined.getUniqueId());
        if (pending != null && Instant.now().getEpochSecond() <= pending.expiresAt()) {
            scheduler.runForEntity(joined.getUniqueId(), () -> {
                if (joined.isOnline()) {
                    plugin.roomManager().acceptTransferredPlayer(joined, pending.hostId());
                }
            }, () -> { });
        }
        scheduler.runForEntity(joined.getUniqueId(), this::sendHeartbeat, () -> { });
    }

    private boolean sendViaPlayer(Player carrier, JsonObject packet) {
        byte[] encoded = encodePacket(packet);
        if (encoded == null) return false;
        carrier.sendPluginMessage(plugin, CHANNEL, encoded);
        return true;
    }

    public static byte[] encodePacket(JsonObject json) {
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(raw)) {
                out.writeUTF(json.toString());
            }
            return raw.toByteArray();
        } catch (IOException ignored) {
            return null;
        }
    }

    public static JsonObject decodePacket(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > 16_384) return null;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            JsonElement parsed = JsonParser.parseString(in.readUTF());
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    @Override
    public void close() {
        networkPlayers.clear();
        pendingSeats.clear();
        if (isEnabled()) {
            var messenger = Bukkit.getMessenger();
            messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, this);
            messenger.unregisterOutgoingPluginChannel(plugin, CHANNEL);
        }
    }
}
