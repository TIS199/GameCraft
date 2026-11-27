package io.github.tis199.gamecraft.bungee;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * BungeeCord proxy companion for GameCraft.
 * Routes cross-server room invitations, switches accepting players to the host's lobby server,
 * and broadcasts network-wide active match & player presence to backend Paper servers.
 */
public final class GameCraftBungeePlugin extends Plugin implements Listener {
    public static final String CHANNEL = "gamecraft:proxy";
    public static final int PROTOCOL = 1;
    private static final long INVITE_TTL_SECONDS = 15 * 60;

    public record BackendStatus(String serverName, int activeGames, int loadedModules, long updatedAt) { }
    public record CrossInvite(UUID hostId, String hostName, String serverName, String gameId, long createdAt) { }
    private record PendingTransferJoin(UUID hostId, UUID inviteeId, String inviteeName, String targetServer, long expiresAt) { }

    private final Map<String, BackendStatus> backendStates = new ConcurrentHashMap<>();
    private final Map<UUID, CrossInvite> pendingInvites = new ConcurrentHashMap<>();
    private final Map<UUID, PendingTransferJoin> pendingTransfers = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        getProxy().registerChannel(CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        getProxy().getPluginManager().registerCommand(this, new NetworkCommand());
        getProxy().getScheduler().schedule(this, this::broadcastNetworkState, 10L, 10L, TimeUnit.SECONDS);
        getLogger().info("GameCraft BungeeCord companion enabled on channel " + CHANNEL + ".");
    }

    @Override
    public void onDisable() {
        getProxy().unregisterChannel(CHANNEL);
        backendStates.clear();
        pendingInvites.clear();
        pendingTransfers.clear();
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getTag())) return;
        // Always cancel forwarding so clients can never spoof or intercept internal proxy packets.
        event.setCancelled(true);
        if (!(event.getSender() instanceof Server backend)) {
            getLogger().warning("Blocked spoofed gamecraft:proxy packet from non-server sender: " + event.getSender());
            return;
        }
        String backendName = backend.getInfo().getName();
        JsonObject packet = decodePacket(event.getData());
        if (packet == null) return;
        try {
            if (!packet.has("protocol") || packet.get("protocol").getAsInt() != PROTOCOL) return;
            String kind = packet.has("kind") ? packet.get("kind").getAsString() : "";
            switch (kind) {
                case "heartbeat" -> {
                    int games = packet.has("activeGames") ? packet.get("activeGames").getAsInt() : 0;
                    int modules = packet.has("loadedModules") ? packet.get("loadedModules").getAsInt() : 0;
                    backendStates.put(backendName, new BackendStatus(backendName, games, modules, Instant.now().getEpochSecond()));
                    broadcastNetworkState();
                }
                case "cross_invite" -> handleCrossInvite(backendName, packet);
                case "cross_accept_request" -> handleCrossAcceptRequest(packet);
                default -> { }
            }
        } catch (RuntimeException ignored) { }
    }

    private void handleCrossInvite(String hostServer, JsonObject packet) {
        try {
            UUID hostId = UUID.fromString(packet.get("hostId").getAsString());
            String hostName = packet.get("hostName").getAsString();
            String targetName = packet.get("targetName").getAsString();
            String gameId = packet.get("gameId").getAsString();
            int joined = packet.get("joined").getAsInt();
            int capacity = packet.get("capacity").getAsInt();

            ProxiedPlayer target = getProxy().getPlayer(targetName);
            ProxiedPlayer host = getProxy().getPlayer(hostId);
            if (target == null) {
                if (host != null) {
                    TextComponent err = new TextComponent("[GameCraft] Player '" + targetName + "' is not online on the network.");
                    err.setColor(ChatColor.RED);
                    host.sendMessage(err);
                }
                return;
            }
            pendingInvites.put(target.getUniqueId(),
                    new CrossInvite(hostId, hostName, hostServer, gameId, Instant.now().getEpochSecond()));

            TextComponent msg = new TextComponent("[✦ GameCraft] ");
            msg.setColor(ChatColor.GOLD);
            msg.setBold(true);
            TextComponent body = new TextComponent("✉ " + hostName + " invited you to " + gameId
                    + " on " + hostServer + " (" + joined + "/" + capacity + ") ");
            body.setColor(ChatColor.AQUA);
            body.setBold(false);
            TextComponent joinBtn = new TextComponent("[✓ Accept & Switch to " + hostServer + "]");
            joinBtn.setColor(ChatColor.GREEN);
            joinBtn.setBold(true);
            joinBtn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/gcnetwork join " + hostName));
            joinBtn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new Text("Switch to " + hostServer + " and join " + hostName + "'s room")));
            msg.addExtra(body);
            msg.addExtra(joinBtn);
            target.sendMessage(msg);

            if (host != null) {
                String targetServer = target.getServer() == null ? "network" : target.getServer().getInfo().getName();
                TextComponent ok = new TextComponent("[GameCraft] Cross-server invite sent to "
                        + target.getName() + " (" + targetServer + ").");
                ok.setColor(ChatColor.GREEN);
                host.sendMessage(ok);
            }
        } catch (RuntimeException ignored) { }
    }

    private void handleCrossAcceptRequest(JsonObject packet) {
        try {
            UUID playerId = UUID.fromString(packet.get("playerId").getAsString());
            String hostName = packet.has("hostName") ? packet.get("hostName").getAsString() : "";
            ProxiedPlayer player = getProxy().getPlayer(playerId);
            if (player != null) acceptInviteAndTransfer(player, hostName);
        } catch (RuntimeException ignored) { }
    }

    private void acceptInviteAndTransfer(ProxiedPlayer player, String requestedHost) {
        long now = Instant.now().getEpochSecond();
        CrossInvite invite = pendingInvites.get(player.getUniqueId());
        if (invite == null || now - invite.createdAt() > INVITE_TTL_SECONDS
                || (!requestedHost.isBlank() && !invite.hostName().equalsIgnoreCase(requestedHost))) {
            TextComponent err = new TextComponent("[GameCraft] You have no active cross-server GameCraft invitation.");
            err.setColor(ChatColor.RED);
            player.sendMessage(err);
            return;
        }
        pendingInvites.remove(player.getUniqueId());
        ServerInfo targetServer = getProxy().getServerInfo(invite.serverName());
        if (targetServer == null) {
            TextComponent err = new TextComponent("[GameCraft] Target server '" + invite.serverName() + "' is unavailable.");
            err.setColor(ChatColor.RED);
            player.sendMessage(err);
            return;
        }
        PendingTransferJoin transfer = new PendingTransferJoin(invite.hostId(), player.getUniqueId(),
                player.getName(), invite.serverName(), now + 20);
        pendingTransfers.put(player.getUniqueId(), transfer);

        String currentServer = player.getServer() == null ? "" : player.getServer().getInfo().getName();
        if (currentServer.equalsIgnoreCase(invite.serverName())) {
            deliverCrossAccept(targetServer, transfer);
            pendingTransfers.remove(player.getUniqueId());
        } else {
            TextComponent info = new TextComponent("[GameCraft] Connecting you to " + invite.serverName()
                    + " to join " + invite.hostName() + "'s room...");
            info.setColor(ChatColor.GREEN);
            player.sendMessage(info);
            player.connect(targetServer);
        }
    }

    @EventHandler
    public void onServerSwitch(ServerSwitchEvent event) {
        ProxiedPlayer player = event.getPlayer();
        PendingTransferJoin transfer = pendingTransfers.remove(player.getUniqueId());
        if (transfer == null || Instant.now().getEpochSecond() > transfer.expiresAt()) return;
        if (player.getServer() != null && player.getServer().getInfo().getName().equalsIgnoreCase(transfer.targetServer())) {
            deliverCrossAccept(player.getServer().getInfo(), transfer);
        }
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pendingInvites.remove(id);
        pendingTransfers.remove(id);
    }

    private void deliverCrossAccept(ServerInfo server, PendingTransferJoin transfer) {
        JsonObject msg = new JsonObject();
        msg.addProperty("protocol", PROTOCOL);
        msg.addProperty("kind", "cross_accept");
        msg.addProperty("hostId", transfer.hostId().toString());
        msg.addProperty("inviteeId", transfer.inviteeId().toString());
        msg.addProperty("inviteeName", transfer.inviteeName());
        byte[] encoded = encodePacket(msg);
        if (encoded != null) server.sendData(CHANNEL, encoded, true);
    }

    private void broadcastNetworkState() {
        long now = Instant.now().getEpochSecond();
        backendStates.entrySet().removeIf(e -> now - e.getValue().updatedAt() > 45);
        int totalGames = backendStates.values().stream().mapToInt(BackendStatus::activeGames).sum();

        JsonObject state = new JsonObject();
        state.addProperty("protocol", PROTOCOL);
        state.addProperty("kind", "network_state");
        state.addProperty("totalActiveGames", totalGames);
        JsonArray players = new JsonArray();
        int estimatedBytes = 96;
        for (ProxiedPlayer online : getProxy().getPlayers()) {
            JsonObject p = new JsonObject();
            p.addProperty("uuid", online.getUniqueId().toString());
            p.addProperty("name", online.getName());
            p.addProperty("server", online.getServer() == null ? "" : online.getServer().getInfo().getName());
            int entryBytes = p.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 1;
            if (estimatedBytes + entryBytes > 14_000) break;
            estimatedBytes += entryBytes;
            players.add(p);
        }
        state.add("players", players);
        byte[] encoded = encodePacket(state);
        if (encoded == null) return;
        for (ServerInfo server : getProxy().getServers().values()) {
            if (!server.getPlayers().isEmpty()) {
                server.sendData(CHANNEL, encoded, false);
            }
        }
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

    private final class NetworkCommand extends Command {
        NetworkCommand() {
            super("gcnetwork", null, "gcn");
        }

        @Override
        public void execute(CommandSender sender, String[] args) {
            if (args.length >= 1 && args[0].equalsIgnoreCase("join")) {
                if (!(sender instanceof ProxiedPlayer player)) {
                    sender.sendMessage(new TextComponent("Only players can accept room invitations."));
                    return;
                }
                String hostArg = args.length >= 2
                        ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))
                        : "";
                acceptInviteAndTransfer(player, hostArg);
                return;
            }
            int totalGames = backendStates.values().stream().mapToInt(BackendStatus::activeGames).sum();
            TextComponent line = new TextComponent("✦ GameCraft BungeeCord Network • "
                    + backendStates.size() + " backend(s) • " + totalGames + " active game(s) • "
                    + getProxy().getOnlineCount() + " player(s)");
            line.setColor(ChatColor.GOLD);
            sender.sendMessage(line);
        }
    }
}
