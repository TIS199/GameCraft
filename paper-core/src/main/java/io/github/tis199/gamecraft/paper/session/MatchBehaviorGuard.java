package io.github.tis199.gamecraft.paper.session;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.mod.compat.WorldPolicyRules;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces configurable server behavior policies around GameCraft matches:
 * command filtering, portal/teleport/combat guards, combat-tag checks, start cooldowns,
 * gamemode checks, concurrency caps, table distance tether, and optional WorldGuard region protection checks.
 */
public final class MatchBehaviorGuard implements Listener {
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final GameCraftPlugin plugin;
    private final Map<UUID, Long> lastMatchStartMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastCombatMs = new ConcurrentHashMap<>();
    private final boolean worldGuardPresent;

    public MatchBehaviorGuard(GameCraftPlugin plugin) {
        this.plugin = plugin;
        Plugin wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
        this.worldGuardPresent = wg != null && wg.isEnabled();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (worldGuardPresent) {
            plugin.getLogger().info("WorldGuard detected; temporary table placement will respect region build protection.");
        }
    }

    public boolean isWorldGuardPresent() {
        return worldGuardPresent;
    }

    /**
     * Validates all permissions, world rules, gamemode, cooldown, combat-tag, and concurrency caps
     * before allowing a player to start or join a match. Throws {@link IllegalStateException} with a
     * clear player-facing message if blocked.
     */
    public void validatePlayerCanStart(Player player, String gameId) {
        if (player == null) return;
        UUID id = player.getUniqueId();

        // 1. Permission check (LuckPerms-optimized when available)
        String specificPerm = gameId == null ? null : "gamecraft.play." + gameId.toLowerCase(Locale.ROOT);
        boolean canPlay = plugin.luckPerms() != null
                ? plugin.luckPerms().canPlayGame(player, gameId)
                : (player.hasPermission("gamecraft.use")
                && (specificPerm == null
                || (player.isPermissionSet(specificPerm)
                ? player.hasPermission(specificPerm)
                : (player.hasPermission(specificPerm) || player.hasPermission("gamecraft.play.*")))));
        if (!canPlay) {
            throw new IllegalStateException("You do not have permission to play "
                    + (gameId == null ? "GameCraft" : gameId) + ".");
        }

        // 2. ViaVersion legacy block check
        if (plugin.viaVersion() != null && plugin.viaVersion().isLegacyBlocked(id)) {
            throw new IllegalStateException("Please join on Minecraft 1.21.6+ to start GameCraft matches on this server.");
        }

        // 3. Per-world & per-game Multiverse policy
        if (plugin.worldService() != null) {
            WorldPolicyRules.Decision decision = plugin.worldService().checkPlayerWorld(player, gameId);
            if (!decision.allowed()) {
                throw new IllegalStateException(decision.reason());
            }
        }

        // 4. Allowed GameMode check
        List<String> allowedModes = plugin.getConfig().getStringList("behavior.allowed-gamemodes");
        if (!allowedModes.isEmpty()) {
            String gm = player.getGameMode().name();
            boolean ok = allowedModes.stream().anyMatch(m -> m.equalsIgnoreCase(gm));
            if (!ok) {
                throw new IllegalStateException("You cannot start a GameCraft match in " + gm + " mode.");
            }
        }

        // 5. On-ground check
        if (plugin.getConfig().getBoolean("behavior.require-on-ground", false) && !player.isOnGround()) {
            throw new IllegalStateException("Stand on solid ground before starting a GameCraft match.");
        }

        // 6. Combat-tag block
        int combatSec = plugin.getConfig().getInt("behavior.combat-tag-block-seconds", 0);
        if (combatSec > 0) {
            Long lastHit = lastCombatMs.get(id);
            if (lastHit != null) {
                long rem = (combatSec * 1000L) - (System.currentTimeMillis() - lastHit);
                if (rem > 0) {
                    throw new IllegalStateException("Wait " + ((rem + 999) / 1000) + "s after combat before starting a match.");
                }
            }
        }

        // 7. Per-player cooldown
        int cooldownSec = plugin.getConfig().getInt("behavior.match-cooldown-seconds", 0);
        boolean bypassCooldown = plugin.luckPerms() != null
                ? plugin.luckPerms().hasPermission(player, "gamecraft.bypass.cooldown")
                : player.hasPermission("gamecraft.bypass.cooldown");
        if (cooldownSec > 0 && !bypassCooldown) {
            Long lastStart = lastMatchStartMs.get(id);
            if (lastStart != null) {
                long rem = (cooldownSec * 1000L) - (System.currentTimeMillis() - lastStart);
                if (rem > 0) {
                    throw new IllegalStateException("Please wait " + ((rem + 999) / 1000) + "s before starting another match.");
                }
            }
        }

        // 8. Global & per-world active match limits
        List<GameSession> active = plugin.services().sessions().getActiveSessions();
        int maxGlobal = plugin.getConfig().getInt("behavior.max-concurrent-matches", 0);
        if (maxGlobal > 0 && active.size() >= maxGlobal) {
            throw new IllegalStateException("Server match limit reached (" + maxGlobal + " active matches). Try again shortly.");
        }
        int maxPerWorld = plugin.getConfig().getInt("behavior.max-matches-per-world", 0);
        if (maxPerWorld > 0) {
            UUID worldUid = player.getWorld().getUID();
            long inWorld = active.stream().filter(s -> s.origin().worldId().equals(worldUid)).count();
            if (inWorld >= maxPerWorld) {
                throw new IllegalStateException("This world has reached its active GameCraft match limit (" + maxPerWorld + ").");
            }
        }
    }

    public void recordMatchStarted(List<UUID> players) {
        long now = System.currentTimeMillis();
        long maxAgeMs = Math.max(60L, plugin.getConfig().getInt("behavior.match-cooldown-seconds", 0)) * 1000L;
        lastMatchStartMs.entrySet().removeIf(e -> now - e.getValue() > maxAgeMs);
        for (UUID id : players) lastMatchStartMs.put(id, now);
    }

    /**
     * Checks WorldGuard build permission via reflection before placing temporary table blocks.
     * Returns {@code true} if WorldGuard is absent, protection check is disabled, or the player can build there.
     */
    public boolean canPlaceTemporaryTableAt(Player player, Location loc) {
        if (player == null || loc == null || loc.getWorld() == null) return true;
        if (!worldGuardPresent || !plugin.getConfig().getBoolean("behavior.respect-worldguard-protection", true)) {
            return true;
        }
        if (plugin.luckPerms() != null ? plugin.luckPerms().hasPermission(player, "gamecraft.admin") : player.hasPermission("gamecraft.admin")) {
            return true;
        }
        try {
            Plugin wgPlugin = Bukkit.getPluginManager().getPlugin("WorldGuard");
            if (wgPlugin == null || !wgPlugin.isEnabled()) return true;
            ClassLoader cl = wgPlugin.getClass().getClassLoader();
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard", false, cl);
            Class<?> adapterClass = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", false, cl);
            Class<?> wgBukkitClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin", false, cl);

            Object wg = wgClass.getMethod("getInstance").invoke(null);
            Object platform = wg.getClass().getMethod("getPlatform").invoke(wg);
            Object container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Object query = container.getClass().getMethod("createQuery").invoke(container);

            Object weLoc = adapterClass.getMethod("adapt", Location.class).invoke(null, loc);
            Object wgInst = wgBukkitClass.getMethod("inst").invoke(null);
            Object localPlayer = wgInst.getClass().getMethod("wrapPlayer", Player.class).invoke(wgInst, player);

            Class<?> flagsClass = Class.forName("com.sk89q.worldguard.protection.flags.Flags", false, cl);
            Object buildFlag = flagsClass.getField("BUILD").get(null);
            Class<?> weLocationClass = Class.forName("com.sk89q.worldedit.util.Location", false, cl);
            Class<?> associableClass = Class.forName("com.sk89q.worldguard.protection.association.RegionAssociable", false, cl);
            Class<?> stateFlagClass = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag", false, cl);
            Class<?> stateFlagArrayClass = java.lang.reflect.Array.newInstance(stateFlagClass, 0).getClass();
            Object flagsArg = java.lang.reflect.Array.newInstance(stateFlagClass, 1);
            java.lang.reflect.Array.set(flagsArg, 0, buildFlag);

            Method testState = query.getClass().getMethod("testState", weLocationClass, associableClass, stateFlagArrayClass);
            Object result = testState.invoke(query, weLoc, localPlayer, flagsArg);
            if (result instanceof Boolean allowed) return allowed;
        } catch (Throwable ignored) { }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("behavior.block-commands-in-match", true)) return;
        Player player = event.getPlayer();
        if (!inActiveMatch(player.getUniqueId())) return;
        boolean bypass = plugin.luckPerms() != null
                ? plugin.luckPerms().hasPermission(player, "gamecraft.bypass.commands")
                : player.hasPermission("gamecraft.bypass.commands");
        if (bypass) return;

        String raw = event.getMessage().trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        String label = raw.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (label.contains(":")) label = label.substring(label.indexOf(':') + 1);

        List<String> allowed = plugin.getConfig().getStringList("behavior.allowed-commands-in-match");
        for (String ok : allowed) {
            if (ok != null && ok.trim().equalsIgnoreCase(label)) return;
        }
        event.setCancelled(true);
        player.sendMessage(MINI.deserialize(
                "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft</bold></gradient><dark_gray>]</dark_gray> "
                        + "<#FFD43B>Finish or <white>/gc forfeit</white> your active match before using <white>/" + MINI.escapeTags(label) + "</white>.</#FFD43B>"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        if (plugin.getConfig().getBoolean("behavior.prevent-portal-in-match", true)
                && inActiveMatch(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!plugin.getConfig().getBoolean("behavior.prevent-teleport-in-match", false)) return;
        Player player = event.getPlayer();
        if (!inActiveMatch(player.getUniqueId())) return;
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) return;
        if (plugin.luckPerms() != null ? plugin.luckPerms().hasPermission(player, "gamecraft.admin") : player.hasPermission("gamecraft.admin")) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombatDamage(EntityDamageByEntityEvent event) {
        long now = System.currentTimeMillis();
        if (event.getEntity() instanceof Player victim) lastCombatMs.put(victim.getUniqueId(), now);
        if (event.getDamager() instanceof Player attacker) {
            lastCombatMs.put(attacker.getUniqueId(), now);
        } else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            lastCombatMs.put(shooter.getUniqueId(), now);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMoveDistanceTether(PlayerMoveEvent event) {
        double maxDist = plugin.getConfig().getDouble("behavior.max-distance-from-table", 0.0);
        if (maxDist <= 0.0 || event.getTo() == null) return;
        Player player = event.getPlayer();
        GameSession active = plugin.services().sessions().getPlayerSession(player.getUniqueId())
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS).orElse(null);
        if (active == null || !active.origin().worldId().equals(event.getTo().getWorld().getUID())) return;
        double dx = event.getTo().getX() - active.origin().x();
        double dz = event.getTo().getZ() - active.origin().z();
        if (dx * dx + dz * dz > maxDist * maxDist) {
            UUID winner = active.players().size() == 2 && !active.isComputerOpponent()
                    ? active.players().stream().filter(id -> !id.equals(player.getUniqueId())).findFirst().orElse(null)
                    : null;
            active.broadcastMessage("<yellow>" + MINI.escapeTags(player.getName()) + " walked too far from the game table.</yellow>");
            active.end(winner);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastCombatMs.remove(event.getPlayer().getUniqueId());
    }

    private boolean inActiveMatch(UUID playerId) {
        return plugin.services() != null && plugin.services().sessions() != null
                && plugin.services().sessions().getPlayerSession(playerId)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS)
                .isPresent();
    }
}
