package io.github.tis199.gamecraft.paper.text;

import io.github.tis199.gamecraft.mod.text.GameCraftIcons;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Paper-side MiniMessage renderer that transparently maps every GameCraft emoji and symbol to
 * GameCraft's custom pixel-art bitmap font ({@code gamecraft:icons}), while automatically
 * falling back to crisp non-tofu symbols for Bedrock, &lt;1.16 ViaVersion clients, players who
 * declined the resource pack, console senders, or when {@code ui.custom-emoji-textures: false}.
 */
public final class GameCraftMiniMessage implements Listener {
    private final GameCraftPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Set<UUID> declinedResourcePack = ConcurrentHashMap.newKeySet();

    public GameCraftMiniMessage(GameCraftPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("ui.custom-emoji-textures", true);
    }

    public boolean hasDeclinedResourcePack(UUID playerId) {
        return playerId != null && declinedResourcePack.contains(playerId);
    }

    /**
     * Returns true when {@code viewerId} can display the {@code gamecraft:icons} custom bitmap font.
     */
    public boolean supportsCustomIcons(UUID viewerId) {
        if (!isEnabled() || viewerId == null) return false;
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(viewerId)) {
            return false;
        }
        if (plugin.viaVersion() != null && !plugin.viaVersion().supportsCustomFonts(viewerId)) {
            return false;
        }
        // Fabric/NeoForge client mods bundle assets/gamecraft/font/icons.json locally.
        if (plugin.boardService() != null && plugin.boardService().isClientModReady(viewerId)) {
            return true;
        }
        if (declinedResourcePack.contains(viewerId)) {
            return false;
        }
        // Vanilla Java clients need the GameCraft resource pack enabled to resolve gamecraft:icons.
        return plugin.getConfig().getBoolean("resource-pack.enabled", true)
                && !"disabled".equalsIgnoreCase(plugin.getConfig().getString("resource-pack.source", "manifest"))
                && !"none".equalsIgnoreCase(plugin.getConfig().getString("resource-pack.source", "manifest"));
    }

    public String preprocess(String miniMessage, UUID viewerId) {
        return GameCraftIcons.toMiniMessage(miniMessage, supportsCustomIcons(viewerId));
    }

    public Component parse(String miniMessage, UUID viewerId) {
        return mm.deserialize(preprocess(miniMessage, viewerId));
    }

    public Component parse(String miniMessage, CommandSender sender) {
        UUID viewerId = sender instanceof Player player ? player.getUniqueId() : null;
        return parse(miniMessage, viewerId);
    }

    public Component parseFallback(String miniMessage) {
        return mm.deserialize(GameCraftIcons.toMiniMessage(miniMessage, false));
    }

    public String fallbackPlain(String text) {
        return GameCraftIcons.toFallbackText(text);
    }

    public String escape(String literal) {
        return mm.escapeTags(literal == null ? "" : literal);
    }

    @EventHandler
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        switch (event.getStatus()) {
            case ACCEPTED, SUCCESSFULLY_LOADED -> declinedResourcePack.remove(playerId);
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED ->
                    declinedResourcePack.add(playerId);
            default -> { }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        declinedResourcePack.remove(event.getPlayer().getUniqueId());
    }
}
