package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.storage.JdbcStorageService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Integrates with BetterChat when installed, and provides standalone GameCraft-only country flags otherwise.
 *
 * <p>CRITICAL GUARANTEE: When BetterChat is NOT installed, GameCraft ONLY displays flags inside GameCraft's
 * own messages, match chat channel, dialogs, match HUDs, and leaderboards. It NEVER modifies outside chat,
 * nametags, or other plugins, and NEVER translates messages.
 */
public final class BetterChatFlagService implements Listener {
    private final GameCraftPlugin plugin;
    private final JdbcStorageService storage;

    public BetterChatFlagService(GameCraftPlugin plugin, JdbcStorageService storage) {
        this.plugin = plugin;
        this.storage = storage;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean isBetterChatInstalled() {
        Plugin bc = Bukkit.getPluginManager().getPlugin("BetterChat");
        return bc != null && bc.isEnabled();
    }

    public boolean flagsEnabled() {
        return plugin.getConfig().getBoolean("flags.enabled", true);
    }

    public boolean useResourcePackGlyphs() {
        return plugin.getConfig().getBoolean("flags.use-glyphs", true);
    }

    /** True when the given viewer can render custom 1.16+ bitmap font flag glyphs cleanly. */
    public boolean supportsGlyphsFor(UUID viewerId) {
        if (!useResourcePackGlyphs()) return false;
        if (viewerId != null && plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(viewerId)) {
            return false;
        }
        if (viewerId != null && plugin.viaVersion() != null && !plugin.viaVersion().supportsCustomFonts(viewerId)) {
            return false;
        }
        if (viewerId != null && plugin.miniMessage() != null && plugin.miniMessage().hasDeclinedResourcePack(viewerId)) {
            return false;
        }
        return true;
    }

    /** Returns true if this player should be asked for their country on their first GameCraft play. */
    public boolean needsFirstTimeCountryPrompt(Player player) {
        if (player == null || !flagsEnabled()) return false;
        if (!plugin.getConfig().getBoolean("flags.prompt-on-first-play", true)) return false;
        if (isBetterChatInstalled()) return false; // BetterChat already manages their country flag
        ProfileStatsStore.PlayerProfile profile = storage.getCachedProfile(player.getUniqueId(), player.getName());
        return !profile.countryChosen();
    }

    /** Resolves a player's effective country code (preferring BetterChat if installed, else GameCraft DB). */
    public String resolveCountryCode(UUID playerId, String fallbackName) {
        if (!flagsEnabled() || playerId == null) return CountryCatalog.EARTH;
        if (isBetterChatInstalled()) {
            String fromBc = readBetterChatCountry(playerId);
            if (fromBc != null && !fromBc.isBlank()) {
                return CountryCatalog.normalize(fromBc);
            }
        }
        return storage.getCachedProfile(playerId, fallbackName).countryCode();
    }

    /** Returns {@code [flag] PLAYER_NAME} formatted in MiniMessage strictly for GameCraft contexts. */
    public String formatPlayerMini(UUID playerId, String playerName) {
        return formatPlayerMini(playerId, playerName, false);
    }

    /** Returns {@code [flag] PLAYER_NAME} formatted in MiniMessage for a specific viewer (Java 1.16+ glyph vs Bedrock/legacy emoji). */
    public String formatPlayerMiniForViewer(UUID subjectId, String subjectName, UUID viewerId) {
        if (!flagsEnabled()) {
            return io.github.tis199.gamecraft.mod.text.MiniMessageParser.escape(subjectName == null ? "Player" : subjectName);
        }
        String code = resolveCountryCode(subjectId, subjectName);
        return CountryCatalog.formatPlayerMini(code, subjectName, supportsGlyphsFor(viewerId));
    }

    /** Returns {@code [flag]} badge in MiniMessage adapted for the viewer's client capabilities. */
    public String flagBadgeMiniForViewer(String countryCode, UUID viewerId) {
        if (!flagsEnabled()) return "";
        return CountryCatalog.flagBadgeMini(countryCode, supportsGlyphsFor(viewerId));
    }

    /** Returns {@code [flag] PLAYER_NAME} formatted in MiniMessage for a specific viewer (Java glyph vs Bedrock emoji). */
    public String formatPlayerMini(UUID playerId, String playerName, boolean viewerIsBedrock) {
        if (!flagsEnabled()) {
            return io.github.tis199.gamecraft.mod.text.MiniMessageParser.escape(playerName == null ? "Player" : playerName);
        }
        String code = resolveCountryCode(playerId, playerName);
        return CountryCatalog.formatPlayerMini(code, playerName, useResourcePackGlyphs() && !viewerIsBedrock);
    }

    /** Returns {@code [flag]} badge in MiniMessage (safe for Java & Bedrock). */
    public String flagBadgeMini(String countryCode, boolean viewerIsBedrock) {
        if (!flagsEnabled()) return "";
        return CountryCatalog.flagBadgeMini(countryCode, useResourcePackGlyphs() && !viewerIsBedrock);
    }

    public void setPlayerCountry(Player player, String countryCode) {
        String norm = CountryCatalog.normalize(countryCode);
        storage.updateCountry(player.getUniqueId(), player.getName(), norm);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        storage.loadOrCreateProfile(p.getUniqueId(), p.getName()).thenAccept(profile -> {
            // If BetterChat is installed and has a real country set, mirror it into GameCraft's DB for offline leaderboards
            if (isBetterChatInstalled()) {
                String bcCountry = readBetterChatCountry(p.getUniqueId());
                if (bcCountry != null && !bcCountry.isBlank() && !bcCountry.equalsIgnoreCase(profile.countryCode())) {
                    storage.updateCountry(p.getUniqueId(), p.getName(), bcCountry);
                }
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        storage.evictProfile(event.getPlayer().getUniqueId());
    }

    private String readBetterChatCountry(UUID playerId) {
        Plugin bc = Bukkit.getPluginManager().getPlugin("BetterChat");
        if (bc == null || !bc.isEnabled()) return null;
        try {
            // Reflectively read BetterChatPaperPlugin.preferences().get(uuid).country()
            Method prefsMethod = bc.getClass().getDeclaredMethod("preferences");
            prefsMethod.setAccessible(true);
            Object cache = prefsMethod.invoke(bc);
            if (cache != null) {
                Method getMethod = cache.getClass().getDeclaredMethod("get", UUID.class);
                getMethod.setAccessible(true);
                Object prefs = getMethod.invoke(cache, playerId);
                if (prefs != null) {
                    Method countryMethod = prefs.getClass().getMethod("country");
                    Object val = countryMethod.invoke(prefs);
                    if (val instanceof String s && !s.isBlank()) return s;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        // Fallback via PlaceholderAPI if available
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
                Player online = Bukkit.getPlayer(playerId);
                if (online != null) {
                    String parsed = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(online, "%betterchat_country_code%");
                    if (parsed != null && !parsed.isBlank() && !parsed.contains("%betterchat_")) {
                        return parsed.trim();
                    }
                }
            }
        } catch (NoClassDefFoundError | RuntimeException ignored) { }
        return null;
    }
}
