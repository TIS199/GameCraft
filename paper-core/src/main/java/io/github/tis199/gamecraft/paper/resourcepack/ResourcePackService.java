package io.github.tis199.gamecraft.paper.resourcepack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.tis199.gamecraft.mod.manifest.ManifestData;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Delivers the unified Java resource pack (2D Rhea board fonts + 249 country flags + 200 3D models).
 *
 * <p>Supports {@code resource-pack.source}:
 * <ul>
 *   <li>{@code manifest} (default): prompts players using the URL &amp; SHA-1 from {@code manifest.xml}
 *       (falling back to {@code custom} / {@code public-url} if configured).</li>
 *   <li>{@code custom}: uses {@code resource-pack.public-url} + {@code resource-pack.sha1}.</li>
 *   <li>{@code self-hosted}: serves the embedded {@code packs/gamecraft-resource-pack.zip} over HTTP.</li>
 *   <li>{@code disabled}: disables automatic prompting.</li>
 * </ul>
 */
public final class ResourcePackService implements Listener, AutoCloseable {
    private static final String RESOURCE = "packs/gamecraft-resource-pack.zip";
    private static final String ROUTE = "/gamecraft.zip";
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Pattern SHA1_HEX = Pattern.compile("^[a-fA-F0-9]{40}$");

    private final GameCraftPlugin plugin;
    private final byte[] embeddedPack;
    private final String embeddedSha1Hex;
    private HttpServer http;
    private ExecutorService httpExecutor;

    public ResourcePackService(GameCraftPlugin plugin) {
        this.plugin = plugin;
        byte[] loaded = readPack();
        this.embeddedPack = loaded;
        if (loaded != null) {
            try {
                this.embeddedSha1Hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(loaded));
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException("SHA-1 unavailable", impossible);
            }
        } else {
            this.embeddedSha1Hex = "";
        }
        startSelfHostIfEnabled();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public synchronized void reload() {
        stopSelfHost();
        startSelfHostIfEnabled();
    }

    private synchronized void stopSelfHost() {
        if (http != null) {
            http.stop(0);
            http = null;
        }
        if (httpExecutor != null) {
            httpExecutor.shutdownNow();
            httpExecutor = null;
        }
    }

    private synchronized void startSelfHostIfEnabled() {
        if (!plugin.getConfig().getBoolean("resource-pack.enabled", true)) return;
        String source = plugin.getConfig().getString("resource-pack.source", "manifest").trim().toLowerCase(Locale.ROOT);
        boolean hostEnabled = plugin.getConfig().getBoolean("resource-pack.host.enabled", false)
                || "self-hosted".equals(source);
        if (!hostEnabled || embeddedPack == null) return;
        try {
            String bind = plugin.getConfig().getString("resource-pack.host.bind-address", "0.0.0.0");
            int port = Math.max(1, Math.min(65535, plugin.getConfig().getInt("resource-pack.host.port", 8765)));
            HttpServer server = HttpServer.create(new InetSocketAddress(bind, port), 16);
            server.createContext(ROUTE, this::serve);
            ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
                Thread t = new Thread(runnable, "GameCraft-pack-http");
                t.setDaemon(true);
                return t;
            });
            server.setExecutor(executor);
            server.start();
            this.http = server;
            this.httpExecutor = executor;
            plugin.getLogger().info("GameCraft Java pack self-hosted on port " + port + " at " + ROUTE
                    + " (SHA-1 " + embeddedSha1Hex + ").");
            String cfgUrl = plugin.getConfig().getString("resource-pack.public-url", "").trim();
            if ("self-hosted".equals(source) && !validUrl(cfgUrl)) {
                plugin.getLogger().warning("Self-hosted GameCraft resource pack is active on port " + port
                        + ", but resource-pack.public-url is blank or invalid — players will not be prompted until it is set.");
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not start GameCraft pack HTTP host: " + ex.getMessage());
        }
    }

    public String sha1Hex() {
        return embeddedSha1Hex;
    }

    public record ResolvedPack(String url, String sha1, boolean required, String prompt) { }

    public ResolvedPack resolveEffectivePack() {
        if (!plugin.getConfig().getBoolean("resource-pack.enabled", true)) return null;
        String source = plugin.getConfig().getString("resource-pack.source", "manifest").trim().toLowerCase(Locale.ROOT);
        if ("disabled".equals(source) || "none".equals(source)) return null;

        boolean cfgRequired = plugin.getConfig().getBoolean("resource-pack.required", false);
        String cfgPrompt = plugin.getConfig().getString("resource-pack.prompt",
                "Download the GameCraft 2D Boards, Flags & 3D Pieces pack?");
        String cfgUrl = plugin.getConfig().getString("resource-pack.public-url", "").trim();
        String cfgSha1 = plugin.getConfig().getString("resource-pack.sha1", "").trim();

        if ("manifest".equals(source) && plugin.manifestService() != null) {
            ManifestData data = plugin.manifestService().cached().orElse(null);
            if (data != null && data.javaResourcePack() != null && data.javaResourcePack().hasValidUrl()) {
                ManifestData.ResourcePackSpec mp = data.javaResourcePack();
                String sha1 = SHA1_HEX.matcher(mp.sha1() == null ? "" : mp.sha1().trim()).matches()
                        ? mp.sha1().trim().toLowerCase(Locale.ROOT)
                        : (SHA1_HEX.matcher(cfgSha1).matches() ? cfgSha1.toLowerCase(Locale.ROOT) : "");
                String prompt = (cfgPrompt != null && !cfgPrompt.isBlank()) ? cfgPrompt
                        : (mp.prompt() != null && !mp.prompt().isBlank() ? mp.prompt() : "Download the GameCraft pack?");
                boolean req = cfgRequired || mp.required();
                return new ResolvedPack(mp.url().trim(), sha1, req, prompt);
            }
        }

        if (validUrl(cfgUrl)) {
            String sha1 = SHA1_HEX.matcher(cfgSha1).matches() ? cfgSha1.toLowerCase(Locale.ROOT)
                    : ("self-hosted".equals(source) ? embeddedSha1Hex : "");
            return new ResolvedPack(cfgUrl, sha1, cfgRequired, cfgPrompt);
        }
        return null;
    }

    /** Sends the configured Java resource pack prompt to a player (never to Bedrock players). */
    public boolean sendPackPrompt(Player player) {
        if (player == null || !player.isOnline()) return false;
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(player.getUniqueId())) {
            return false;
        }
        ResolvedPack resolved = resolveEffectivePack();
        if (resolved == null || !validUrl(resolved.url())) return false;
        try {
            UUID packId = UUID.nameUUIDFromBytes(("gamecraft-pack:" + resolved.url() + ":" + resolved.sha1()).getBytes(StandardCharsets.UTF_8));
            ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(packId, URI.create(resolved.url()), resolved.sha1());
            String promptText = (resolved.prompt() == null || resolved.prompt().isBlank())
                    ? "Download the GameCraft 2D Boards, Flags & 3D Pieces pack?"
                    : resolved.prompt();
            ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                    .packs(info)
                    .prompt(MINI.deserialize(promptText))
                    .required(resolved.required())
                    .build();
            player.sendResourcePacks(request);
            return true;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Could not prompt resource pack to " + player.getName() + ": " + ex.getMessage());
            return false;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.getConfig().getBoolean("resource-pack.enabled", true)) return;
        if (!plugin.getConfig().getBoolean("resource-pack.prompt-on-join", true)) return;
        Player player = event.getPlayer();
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(player.getUniqueId())) {
            return;
        }
        player.getScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline()) return;
            if (plugin.getConfig().getBoolean("resource-pack.skip-if-modded", true)
                    && plugin.boardService() != null
                    && plugin.boardService().isClientModReady(player.getUniqueId())) {
                return;
            }
            sendPackPrompt(player);
        }, null, 35L);
    }

    private byte[] readPack() {
        try (InputStream input = plugin.getResource(RESOURCE)) {
            if (input == null) return null;
            byte[] bytes = input.readNBytes(64 * 1024 * 1024 + 1);
            return bytes.length > 64 * 1024 * 1024 ? null : bytes;
        } catch (IOException ex) {
            return null;
        }
    }

    private void serve(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            if (!method.equals("GET") && !method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "public, max-age=3600");
            exchange.getResponseHeaders().set("ETag", "\"" + embeddedSha1Hex + "\"");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            if (method.equals("HEAD")) {
                exchange.sendResponseHeaders(200, -1);
            } else {
                exchange.sendResponseHeaders(200, embeddedPack.length);
                try (var out = exchange.getResponseBody()) { out.write(embeddedPack); }
            }
        } finally {
            exchange.close();
        }
    }

    private static boolean validUrl(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && (uri.getScheme().equalsIgnoreCase("https") || uri.getScheme().equalsIgnoreCase("http"));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    @Override
    public synchronized void close() {
        stopSelfHost();
    }
}
