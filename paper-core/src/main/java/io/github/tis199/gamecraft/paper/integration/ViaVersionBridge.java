package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.mod.compat.ViaProtocolSupport;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Paper bridge for ViaVersion, ViaBackwards, and ViaRewind.
 * Detects connected client protocol versions and exposes safe capability checks so older Java clients
 * (1.8–1.21.5) play cleanly via clickable chat menus without unsupported 1.21.6 Dialog or 1.12 Toast packets.
 */
public final class ViaVersionBridge {
    public enum LegacyMode { CHAT_FALLBACK, ALLOW_DIALOG, BLOCK }

    private final GameCraftPlugin plugin;
    private final boolean viaVersionPresent;
    private final boolean viaBackwardsPresent;
    private final boolean viaRewindPresent;

    public ViaVersionBridge(GameCraftPlugin plugin) {
        this.plugin = plugin;
        var pm = Bukkit.getPluginManager();
        var viaPlugin = pm.getPlugin("ViaVersion");
        if (viaPlugin != null && viaPlugin.isEnabled()) {
            ViaProtocolSupport.registerClassLoader(viaPlugin.getClass().getClassLoader());
        }
        this.viaVersionPresent = (viaPlugin != null && viaPlugin.isEnabled()) || ViaProtocolSupport.isAvailable();
        this.viaBackwardsPresent = pm.isPluginEnabled("ViaBackwards");
        this.viaRewindPresent = pm.isPluginEnabled("ViaRewind");
        if (isEnabled() && viaVersionPresent) {
            plugin.getLogger().info("ViaVersion suite detected (" + summaryLabel()
                    + "); legacy client compatibility mode = " + legacyMode().name().toLowerCase(Locale.ROOT) + ".");
        }
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("integrations.viaversion.enabled", true);
    }

    public boolean isViaVersionPresent() { return viaVersionPresent; }
    public boolean isViaBackwardsPresent() { return viaBackwardsPresent; }
    public boolean isViaRewindPresent() { return viaRewindPresent; }

    public LegacyMode legacyMode() {
        String raw = plugin.getConfig().getString("integrations.viaversion.legacy-mode", "chat-fallback")
                .trim().toLowerCase(Locale.ROOT);
        return switch (raw) {
            case "allow-dialog", "dialog" -> LegacyMode.ALLOW_DIALOG;
            case "block", "deny" -> LegacyMode.BLOCK;
            default -> LegacyMode.CHAT_FALLBACK;
        };
    }

    public int playerProtocol(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return -1;
        return ViaProtocolSupport.playerProtocol(playerId);
    }

    public String clientVersionLabel(UUID playerId) {
        int proto = playerProtocol(playerId);
        return ViaProtocolSupport.describeProtocol(proto);
    }

    /** True when the player's client supports Minecraft 1.21.6+ native Dialog screens (or ViaVersion is disabled/absent). */
    public boolean supportsNativeDialogs(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return true;
        if (legacyMode() == LegacyMode.ALLOW_DIALOG) return true;
        return ViaProtocolSupport.supportsNativeDialogs(playerProtocol(playerId));
    }

    /** True when this player is on a legacy client (&lt; 1.21.6) that should use clickable chat fallback. */
    public boolean usesLegacyChatFallback(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return false;
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId)) return false;
        return !ViaProtocolSupport.supportsNativeDialogs(playerProtocol(playerId))
                && legacyMode() == LegacyMode.CHAT_FALLBACK;
    }

    /** True when this player is blocked from starting games due to {@code viaversion.legacy-mode: block}. */
    public boolean isLegacyBlocked(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return false;
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId)) return false;
        return !ViaProtocolSupport.supportsNativeDialogs(playerProtocol(playerId))
                && legacyMode() == LegacyMode.BLOCK;
    }

    /** True when the client supports Minecraft 1.21.4+ {@code minecraft:item_model} DataComponents. */
    public boolean supportsItemModelComponent(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return true;
        return ViaProtocolSupport.supportsItemModelComponent(playerProtocol(playerId));
    }

    /** True when the client supports 1.16+ custom resource pack bitmap fonts &amp; 24-bit hex colors. */
    public boolean supportsCustomFonts(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return true;
        return ViaProtocolSupport.supportsHexAndCustomFonts(playerProtocol(playerId));
    }

    /** True when the client supports 1.12+ Advancement Toast packets (false on ViaRewind 1.8–1.11). */
    public boolean supportsAdvancementToasts(UUID playerId) {
        if (!isEnabled() || !viaVersionPresent) return true;
        if (!plugin.getConfig().getBoolean("integrations.viaversion.safe-legacy-toasts", true)) return true;
        return ViaProtocolSupport.supportsAdvancementToasts(playerProtocol(playerId));
    }

    public String summaryLabel() {
        List<String> parts = new ArrayList<>();
        if (viaVersionPresent) parts.add("ViaVersion");
        if (viaBackwardsPresent) parts.add("ViaBackwards");
        if (viaRewindPresent) parts.add("ViaRewind");
        return parts.isEmpty() ? "none" : String.join("+", parts);
    }
}
