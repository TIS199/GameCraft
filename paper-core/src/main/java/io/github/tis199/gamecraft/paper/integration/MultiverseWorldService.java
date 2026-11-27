package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.mod.compat.WorldPolicyRules;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Multiverse-Core (v5 &amp; v4) reflection hook and per-world/per-game policy manager.
 *
 * <ul>
 *   <li>Supports both Multiverse-Core 5 ({@code org.mvplugins.multiverse.core.MultiverseCoreApi}) and
 *       Multiverse-Core 4 ({@code com.onarandombox.MultiverseCore.MultiverseCore}) via reflection.</li>
 *   <li>Evaluates {@code worlds.mode} (blacklist/whitelist), {@code allowed-worlds}, {@code blocked-worlds},
 *       {@code allow-nether}, {@code allow-end}, and {@code per-game-worlds} against both Bukkit world names
 *       and Multiverse aliases.</li>
 *   <li>Handles late-loaded Multiverse worlds ({@link WorldLoadEvent}) and clean match termination when a
 *       player changes worlds mid-match ({@link PlayerChangedWorldEvent}).</li>
 * </ul>
 */
public final class MultiverseWorldService implements Listener {
    private final GameCraftPlugin plugin;
    private final int multiverseApiVersion; // 0 = none, 4 = v4, 5 = v5

    public MultiverseWorldService(GameCraftPlugin plugin) {
        this.plugin = plugin;
        this.multiverseApiVersion = detectMultiverse();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (multiverseApiVersion > 0) {
            plugin.getLogger().info("Multiverse-Core v" + multiverseApiVersion
                    + " detected; world alias & dynamic world-load hooks enabled.");
        }
    }

    public boolean isMultiverseHooked() {
        return multiverseApiVersion > 0;
    }

    public int multiverseMajorVersion() {
        return multiverseApiVersion;
    }

    private int detectMultiverse() {
        if (!plugin.getConfig().getBoolean("integrations.multiverse.enabled", true)) return 0;
        Plugin mv = Bukkit.getPluginManager().getPlugin("Multiverse-Core");
        if (mv == null || !mv.isEnabled()) return 0;
        ClassLoader cl = mv.getClass().getClassLoader();
        try {
            Class.forName("org.mvplugins.multiverse.core.MultiverseCoreApi", false, cl);
            return 5;
        } catch (ClassNotFoundException ignored) { }
        try {
            Class.forName("com.onarandombox.MultiverseCore.MultiverseCore", false, cl);
            return 4;
        } catch (ClassNotFoundException ignored) { }
        return 0;
    }

    /** Returns the Multiverse world alias (stripped of formatting codes), or the Bukkit world name if none. */
    public String worldAlias(World world) {
        if (world == null) return "";
        if (!plugin.getConfig().getBoolean("worlds.use-multiverse-aliases", true) || multiverseApiVersion == 0) {
            return world.getName();
        }
        Plugin mv = Bukkit.getPluginManager().getPlugin("Multiverse-Core");
        if (mv == null || !mv.isEnabled()) return world.getName();
        try {
            ClassLoader cl = mv.getClass().getClassLoader();
            if (multiverseApiVersion == 5) {
                Class<?> apiClass = Class.forName("org.mvplugins.multiverse.core.MultiverseCoreApi", false, cl);
                Object api = apiClass.getMethod("get").invoke(null);
                Object wm = api == null ? null : api.getClass().getMethod("getWorldManager").invoke(api);
                Object optWorld = wm == null ? null : wm.getClass().getMethod("getWorld", String.class).invoke(wm, world.getName());
                if (optWorld != null) {
                    Method isDefined = optWorld.getClass().getMethod("isDefined");
                    if (Boolean.TRUE.equals(isDefined.invoke(optWorld))) {
                        Object mvWorld = optWorld.getClass().getMethod("get").invoke(optWorld);
                        Object alias = mvWorld == null ? null : mvWorld.getClass().getMethod("getAlias").invoke(mvWorld);
                        if (alias instanceof String s && !s.isBlank()) {
                            return stripFormatting(s);
                        }
                    }
                }
            } else if (multiverseApiVersion == 4) {
                Object wm = mv.getClass().getMethod("getMVWorldManager").invoke(mv);
                Object mvWorld = wm == null ? null : wm.getClass().getMethod("getMVWorld", World.class).invoke(wm, world);
                Object alias = mvWorld == null ? null : mvWorld.getClass().getMethod("getAlias").invoke(mvWorld);
                if (alias instanceof String s && !s.isBlank()) {
                    return stripFormatting(s);
                }
            }
        } catch (Throwable ignored) { }
        return world.getName();
    }

    public WorldPolicyRules.Config currentPolicy() {
        var cfg = plugin.getConfig();
        boolean whitelist = "whitelist".equalsIgnoreCase(cfg.getString("worlds.mode", "blacklist"));
        List<String> allowed = cfg.getStringList("worlds.allowed-worlds");
        List<String> blocked = cfg.getStringList("worlds.blocked-worlds");
        boolean allowNether = cfg.getBoolean("worlds.allow-nether", true);
        boolean allowEnd = cfg.getBoolean("worlds.allow-end", true);
        Map<String, List<String>> perGame = new HashMap<>();
        ConfigurationSection section = cfg.getConfigurationSection("worlds.per-game-worlds");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                perGame.put(key.toLowerCase(Locale.ROOT), section.getStringList(key));
            }
        }
        return new WorldPolicyRules.Config(whitelist, allowed, blocked, allowNether, allowEnd, perGame);
    }

    public WorldPolicyRules.Decision checkWorld(World world, String gameId) {
        if (world == null) return WorldPolicyRules.Decision.ALLOWED;
        String alias = worldAlias(world);
        String env = world.getEnvironment().name();
        return WorldPolicyRules.evaluate(currentPolicy(), world.getName(), alias, env, gameId);
    }

    public WorldPolicyRules.Decision checkPlayerWorld(Player player, String gameId) {
        if (player == null) return WorldPolicyRules.Decision.ALLOWED;
        if (plugin.luckPerms() != null && plugin.luckPerms().hasPermission(player, "gamecraft.bypass.world")) {
            return WorldPolicyRules.Decision.ALLOWED;
        }
        if (plugin.luckPerms() == null && player.hasPermission("gamecraft.bypass.world")) {
            return WorldPolicyRules.Decision.ALLOWED;
        }
        return checkWorld(player.getWorld(), gameId);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldLoad(WorldLoadEvent event) {
        if (!plugin.getConfig().getBoolean("worlds.sync-furniture-on-world-load", true)) return;
        if (plugin.furniture() == null) return;
        World loaded = event.getWorld();
        for (Player p : loaded.getPlayers()) {
            if (plugin.boardService() != null && plugin.boardService().isClientModReady(p.getUniqueId())) {
                plugin.furniture().sync(p);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        if (!plugin.getConfig().getBoolean("worlds.end-match-on-world-change", true)) return;
        Player player = event.getPlayer();
        if (plugin.services() == null || plugin.services().sessions() == null) return;
        GameSession active = plugin.services().sessions().getPlayerSession(player.getUniqueId())
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS)
                .orElse(null);
        if (active == null) return;
        if (active.origin().worldId().equals(player.getWorld().getUID())) return;

        UUID winner = active.players().size() == 2 && !active.isComputerOpponent()
                ? active.players().stream().filter(id -> !id.equals(player.getUniqueId())).findFirst().orElse(null)
                : null;
        active.broadcastMessage("<yellow>" + MiniMessage.miniMessage().escapeTags(player.getName())
                + " left the match world (" + MiniMessage.miniMessage().escapeTags(worldAlias(player.getWorld())) + ").</yellow>");
        active.end(winner);
    }

    private static String stripFormatting(String raw) {
        return raw.replaceAll("(?i)[§&][0-9A-FK-ORX]", "").trim();
    }
}
