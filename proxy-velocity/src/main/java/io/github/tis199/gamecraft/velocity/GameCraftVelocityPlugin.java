package io.github.tis199.gamecraft.velocity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.slf4j.Logger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Velocity proxy companion for GameCraft.
 * Routes cross-server room invitations (with multi-invite support and safe connection callbacks),
 * supports optional HMAC-SHA256 channel authentication, and broadcasts debounced network-wide status.
 */
@Plugin(
        id = "gamecraft-velocity",
        name = "GameCraftVelocity",
        version = "3.3.2",
        description = "Velocity cross-server room & status companion for GameCraft",
        authors = {"TIS199"}
)
public final class GameCraftVelocityPlugin {
    public static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.create("gamecraft", "proxy");
    public static final int PROTOCOL = 1;
    private static final long INVITE_TTL_SECONDS = 15 * 60;

    public record BackendStatus(String serverName, int activeGames, int loadedModules, long updatedAt) { }
    public record CrossInvite(UUID hostId, String hostName, String serverName, String gameId, long createdAt) { }
    private record PendingTransferJoin(UUID hostId, UUID inviteeId, String inviteeName, String targetServer, long expiresAt) { }

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private final Map<String, BackendStatus> backendStates = new ConcurrentHashMap<>();
    private final Map<UUID, CopyOnWriteArrayList<CrossInvite>> pendingInvites = new ConcurrentHashMap<>();
    private final Map<UUID, PendingTransferJoin> pendingTransfers = new ConcurrentHashMap<>();
    private final AtomicBoolean broadcastScheduled = new AtomicBoolean(false);
    private volatile String sharedSecret = "";

    @Inject
    public GameCraftVelocityPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        this.sharedSecret = loadSecret();
        proxy.getChannelRegistrar().register(CHANNEL);
        CommandMeta meta = proxy.getCommandManager().metaBuilder("gcnetwork")
                .aliases("gcn")
                .plugin(this)
                .build();
        proxy.getCommandManager().register(meta, new NetworkCommand());
        proxy.getScheduler().buildTask(this, this::broadcastNetworkState)
                .repeat(10L, TimeUnit.SECONDS)
                .schedule();
        logger.info("GameCraft Velocity companion enabled on channel {}{}.",
                CHANNEL.getId(), sharedSecret.isEmpty() ? "" : " (HMAC signed)");
    }

    private String loadSecret() {
        try {
            if (dataDirectory != null) {
                Path file = dataDirectory.resolve("secret.txt");
                if (Files.isRegularFile(file)) {
                    String s = Files.readString(file, StandardCharsets.UTF_8).trim();
                    if (!s.isEmpty()) return s;
                }
            }
        } catch (IOException ignored) { }
        String env = System.getenv("GAMECRAFT_PROXY_SECRET");
        return env == null ? "" : env.trim();
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getIdentifier())) return;
        // Always consume gamecraft:proxy messages so clients can never forge or snoop internal packets.
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection backend)) {
            logger.warn("Blocked spoofed gamecraft:proxy packet from non-server source: {}", event.getSource());
            return;
        }
        String backendName = backend.getServerInfo().getName();
        JsonObject packet = decodePacket(event.getData(), sharedSecret);
        if (packet == null) return;
        try {
            if (!packet.has("protocol") || packet.get("protocol").getAsInt() != PROTOCOL) return;
            String kind = packet.has("kind") ? packet.get("kind").getAsString() : "";
            switch (kind) {
                case "heartbeat" -> {
                    int games = Math.max(0, packet.has("activeGames") ? packet.get("activeGames").getAsInt() : 0);
                    int modules = Math.max(0, packet.has("loadedModules") ? packet.get("loadedModules").getAsInt() : 0);
                    backendStates.put(backendName, new BackendStatus(backendName, games, modules, Instant.now().getEpochSecond()));
                    scheduleDebouncedBroadcast();
                }
                case "cross_invite" -> handleCrossInvite(backendName, packet);
                case "cross_accept_request" -> handleCrossAcceptRequest(packet);
                default -> { }
            }
        } catch (RuntimeException ignored) { }
    }

    /** Coalesces rapid backend heartbeats into a single broadcast (eliminating O(N^2) packet storms). */
    private void scheduleDebouncedBroadcast() {
        if (broadcastScheduled.compareAndSet(false, true)) {
            proxy.getScheduler().buildTask(this, () -> {
                broadcastScheduled.set(false);
                broadcastNetworkState();
            }).delay(2L, TimeUnit.SECONDS).schedule();
        }
    }

    private void handleCrossInvite(String hostServer, JsonObject packet) {
        try {
            UUID hostId = UUID.fromString(packet.get("hostId").getAsString());
            String hostName = packet.get("hostName").getAsString();
            String targetName = packet.get("targetName").getAsString();
            String gameId = packet.get("gameId").getAsString();
            int joined = packet.get("joined").getAsInt();
            int capacity = packet.get("capacity").getAsInt();

            Optional<Player> targetOpt = proxy.getPlayer(targetName);
            Optional<Player> hostOpt = proxy.getPlayer(hostId);
            if (targetOpt.isEmpty()) {
                hostOpt.ifPresent(h -> h.sendMessage(Component.text("[GameCraft] ", NamedTextColor.GOLD)
                        .append(Component.text("Player '" + targetName + "' is not online on the network.", NamedTextColor.RED))));
                return;
            }
            Player target = targetOpt.get();
            CopyOnWriteArrayList<CrossInvite> list = pendingInvites.computeIfAbsent(
                    target.getUniqueId(), ignored -> new CopyOnWriteArrayList<>());
            list.removeIf(inv -> inv.hostId().equals(hostId));
            list.add(new CrossInvite(hostId, hostName, hostServer, gameId, Instant.now().getEpochSecond()));

            Component joinBtn = Component.text("[✓ Accept & Switch to " + hostServer + "]", NamedTextColor.GREEN, TextDecoration.BOLD)
                    .clickEvent(ClickEvent.runCommand("/gcnetwork join " + hostName))
                    .hoverEvent(HoverEvent.showText(Component.text("Switch to " + hostServer + " and join " + hostName + "'s room", NamedTextColor.YELLOW)));
            target.sendMessage(Component.text("[✦ GameCraft] ", NamedTextColor.GOLD)
                    .append(Component.text("✉ ", NamedTextColor.YELLOW))
                    .append(Component.text(hostName, NamedTextColor.AQUA, TextDecoration.BOLD))
                    .append(Component.text(" invited you to ", NamedTextColor.WHITE))
                    .append(Component.text(gameId, NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(Component.text(" on " + hostServer + " (" + joined + "/" + capacity + ") ", NamedTextColor.GRAY))
                    .append(joinBtn));
            String targetServer = target.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse("network");
            hostOpt.ifPresent(h -> h.sendMessage(Component.text("[✦ GameCraft] ", NamedTextColor.GOLD)
                    .append(Component.text("✓ Cross-server invite sent to ", NamedTextColor.GREEN))
                    .append(Component.text(target.getUsername(), NamedTextColor.AQUA))
                    .append(Component.text(" (" + targetServer + ").", NamedTextColor.GRAY))));
        } catch (RuntimeException exception) {
            logger.debug("Malformed cross_invite packet: {}", exception.getMessage());
        }
    }

    private void handleCrossAcceptRequest(JsonObject packet) {
        try {
            UUID playerId = UUID.fromString(packet.get("playerId").getAsString());
            String hostName = packet.has("hostName") ? packet.get("hostName").getAsString() : "";
            proxy.getPlayer(playerId).ifPresent(player -> acceptInviteAndTransfer(player, hostName));
        } catch (RuntimeException ignored) { }
    }

    private void acceptInviteAndTransfer(Player player, String requestedHost) {
        long now = Instant.now().getEpochSecond();
        CopyOnWriteArrayList<CrossInvite> list = pendingInvites.get(player.getUniqueId());
        if (list != null) list.removeIf(inv -> now - inv.createdAt() > INVITE_TTL_SECONDS);
        CrossInvite invite = findMatchingInvite(list, requestedHost);
        if (invite == null) {
            player.sendMessage(Component.text("[GameCraft] ", NamedTextColor.GOLD)
                    .append(Component.text("You have no active cross-server GameCraft invitation.", NamedTextColor.RED)));
            return;
        }
        Optional<RegisteredServer> targetServerOpt = proxy.getServer(invite.serverName());
        if (targetServerOpt.isEmpty()) {
            player.sendMessage(Component.text("[GameCraft] ", NamedTextColor.GOLD)
                    .append(Component.text("Target server '" + invite.serverName() + "' is unavailable.", NamedTextColor.RED)));
            return;
        }
        RegisteredServer targetServer = targetServerOpt.get();
        PendingTransferJoin transfer = new PendingTransferJoin(invite.hostId(), player.getUniqueId(),
                player.getUsername(), invite.serverName(), now + 20);
        pendingTransfers.put(player.getUniqueId(), transfer);

        Optional<ServerConnection> currentConn = player.getCurrentServer();
        if (currentConn.isPresent() && currentConn.get().getServerInfo().getName().equalsIgnoreCase(invite.serverName())) {
            list.remove(invite);
            deliverCrossAccept(currentConn.get(), transfer);
            pendingTransfers.remove(player.getUniqueId());
        } else {
            player.sendMessage(Component.text("[GameCraft] ", NamedTextColor.GOLD)
                    .append(Component.text("Connecting you to " + invite.serverName() + " to join " + invite.hostName() + "'s room...", NamedTextColor.GREEN)));
            player.createConnectionRequest(targetServer).connect().whenComplete((result, err) -> {
                if (err != null || result == null || !result.isSuccessful()) {
                    pendingTransfers.remove(player.getUniqueId(), transfer);
                    player.sendMessage(Component.text("[GameCraft] ", NamedTextColor.GOLD)
                            .append(Component.text("Could not switch to " + invite.serverName() + "; your invitation is still active.", NamedTextColor.RED)));
                } else if (list != null) {
                    list.remove(invite);
                }
            });
        }
    }

    private static CrossInvite findMatchingInvite(List<CrossInvite> list, String requestedHost) {
        if (list == null || list.isEmpty()) return null;
        if (requestedHost == null || requestedHost.isBlank()) {
            return list.get(list.size() - 1);
        }
        for (int i = list.size() - 1; i >= 0; i--) {
            CrossInvite inv = list.get(i);
            if (inv.hostName().equalsIgnoreCase(requestedHost.trim())) return inv;
        }
        return null;
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        PendingTransferJoin transfer = pendingTransfers.remove(player.getUniqueId());
        if (transfer == null || Instant.now().getEpochSecond() > transfer.expiresAt()) return;
        player.getCurrentServer().ifPresent(conn -> {
            if (conn.getServerInfo().getName().equalsIgnoreCase(transfer.targetServer())) {
                deliverCrossAccept(conn, transfer);
            }
        });
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pendingInvites.remove(id);
        pendingTransfers.remove(id);
    }

    private void deliverCrossAccept(ServerConnection connection, PendingTransferJoin transfer) {
        JsonObject msg = new JsonObject();
        msg.addProperty("protocol", PROTOCOL);
        msg.addProperty("kind", "cross_accept");
        msg.addProperty("hostId", transfer.hostId().toString());
        msg.addProperty("inviteeId", transfer.inviteeId().toString());
        msg.addProperty("inviteeName", transfer.inviteeName());
        byte[] encoded = encodePacket(msg, sharedSecret);
        if (encoded != null) connection.sendPluginMessage(CHANNEL, encoded);
    }

    private void broadcastNetworkState() {
        long now = Instant.now().getEpochSecond();
        backendStates.entrySet().removeIf(e -> now - e.getValue().updatedAt() > 45);
        pendingTransfers.entrySet().removeIf(e -> now > e.getValue().expiresAt());
        pendingInvites.forEach((uid, list) -> {
            list.removeIf(inv -> now - inv.createdAt() > INVITE_TTL_SECONDS);
            if (list.isEmpty()) pendingInvites.remove(uid, list);
        });

        int totalGames = backendStates.values().stream().mapToInt(BackendStatus::activeGames).sum();

        JsonObject state = new JsonObject();
        state.addProperty("protocol", PROTOCOL);
        state.addProperty("kind", "network_state");
        state.addProperty("totalActiveGames", totalGames);
        JsonArray players = new JsonArray();
        int estimatedBytes = 96;
        for (Player online : proxy.getAllPlayers()) {
            JsonObject p = new JsonObject();
            p.addProperty("uuid", online.getUniqueId().toString());
            p.addProperty("name", online.getUsername());
            p.addProperty("server", online.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse(""));
            int entryBytes = p.toString().getBytes(StandardCharsets.UTF_8).length + 1;
            if (estimatedBytes + entryBytes > 14_000) break;
            estimatedBytes += entryBytes;
            players.add(p);
        }
        state.add("players", players);
        byte[] encoded = encodePacket(state, sharedSecret);
        if (encoded == null) return;
        for (RegisteredServer server : proxy.getAllServers()) {
            if (!server.getPlayersConnected().isEmpty()) {
                server.sendPluginMessage(CHANNEL, encoded);
            }
        }
    }

    public static byte[] encodePacket(JsonObject json) {
        return encodePacket(json, "");
    }

    public static byte[] encodePacket(JsonObject json, String secret) {
        try {
            JsonObject payload = json;
            if (secret != null && !secret.isBlank()) {
                JsonObject wrapped = new JsonObject();
                String body = json.toString();
                wrapped.addProperty("payload", body);
                wrapped.addProperty("sig", hmacHex(secret, body));
                payload = wrapped;
            }
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(raw)) {
                out.writeUTF(payload.toString());
            }
            return raw.toByteArray();
        } catch (IOException | GeneralSecurityException ignored) {
            return null;
        }
    }

    public static JsonObject decodePacket(byte[] bytes) {
        return decodePacket(bytes, "");
    }

    public static JsonObject decodePacket(byte[] bytes, String secret) {
        if (bytes == null || bytes.length == 0 || bytes.length > 16_384) return null;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            JsonElement parsed = JsonParser.parseString(in.readUTF());
            if (!parsed.isJsonObject()) return null;
            JsonObject obj = parsed.getAsJsonObject();
            if (secret != null && !secret.isBlank()) {
                if (!obj.has("payload") || !obj.has("sig")) return null;
                String body = obj.get("payload").getAsString();
                String sig = obj.get("sig").getAsString();
                String expected = hmacHex(secret, body);
                if (!MessageDigest.isEqual(sig.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
                    return null;
                }
                JsonElement inner = JsonParser.parseString(body);
                return inner.isJsonObject() ? inner.getAsJsonObject() : null;
            }
            return obj;
        } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
            return null;
        }
    }

    private static String hmacHex(String secret, String message) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    }

    private final class NetworkCommand implements SimpleCommand {
        @Override
        public void execute(Invocation invocation) {
            String[] args = invocation.arguments();
            if (args.length >= 1 && args[0].equalsIgnoreCase("join")) {
                if (!(invocation.source() instanceof Player player)) {
                    invocation.source().sendMessage(Component.text("Only players can accept room invitations.", NamedTextColor.YELLOW));
                    return;
                }
                String hostArg = args.length >= 2
                        ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))
                        : "";
                acceptInviteAndTransfer(player, hostArg);
                return;
            }
            int totalGames = backendStates.values().stream().mapToInt(BackendStatus::activeGames).sum();
            invocation.source().sendMessage(Component.text("✦ GameCraft Velocity Network", NamedTextColor.GOLD)
                    .append(Component.text(" • " + backendStates.size() + " backend(s) • "
                            + totalGames + " active game(s) • " + proxy.getPlayerCount() + " player(s)", NamedTextColor.GRAY)));
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            String[] args = invocation.arguments();
            if (args.length <= 1) {
                String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                return List.of("status", "join").stream().filter(s -> s.startsWith(prefix)).toList();
            }
            return List.of();
        }
    }
}
