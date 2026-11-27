package io.github.tis199.gamecraft.paper.platform;

import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** Uses Paper's unified schedulers, which route work safely on both Paper and Folia. */
public final class PaperScheduler implements GameScheduler {
    private final Plugin plugin;

    public PaperScheduler(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void runGlobal(Runnable task) {
        if (!plugin.isEnabled()) return;
        Bukkit.getGlobalRegionScheduler().execute(plugin, task);
    }

    @Override
    public void runAsync(Runnable task) {
        if (!plugin.isEnabled()) return;
        Bukkit.getAsyncScheduler().runNow(plugin, scheduledTask -> task.run());
    }

    @Override
    public void runAt(GameLocation location, Runnable task) {
        if (!plugin.isEnabled()) return;
        World world = Bukkit.getWorld(location.worldId());
        if (world != null) {
            Bukkit.getRegionScheduler().execute(plugin,
                    new Location(world, location.x(), location.y(), location.z()), task);
            return;
        }
        runGlobal(() -> {
            World resolved = Bukkit.getWorld(location.worldId());
            if (resolved == null) return;
            Bukkit.getRegionScheduler().execute(plugin,
                    new Location(resolved, location.x(), location.y(), location.z()), task);
        });
    }

    @Override
    public void runAtLater(GameLocation location, long delayTicks, Runnable task) {
        if (!plugin.isEnabled()) return;
        long ticks = Math.max(1L, delayTicks);
        World world = Bukkit.getWorld(location.worldId());
        if (world != null) {
            Bukkit.getRegionScheduler().runDelayed(plugin,
                    new Location(world, location.x(), location.y(), location.z()),
                    ignored -> task.run(), ticks);
            return;
        }
        runGlobal(() -> {
            World resolved = Bukkit.getWorld(location.worldId());
            if (resolved == null) return;
            Bukkit.getRegionScheduler().runDelayed(plugin,
                    new Location(resolved, location.x(), location.y(), location.z()),
                    ignored -> task.run(), ticks);
        });
    }

    @Override
    public void runForEntity(UUID entityId, Runnable task, Runnable retired) {
        if (!plugin.isEnabled()) return;
        Player player = Bukkit.getPlayer(entityId);
        if (player != null) {
            player.getScheduler().execute(plugin, task, retired, 1L);
            return;
        }
        runGlobal(() -> {
            Entity entity = Bukkit.getEntity(entityId);
            if (entity == null) {
                if (retired != null) retired.run();
                return;
            }
            entity.getScheduler().execute(plugin, task, retired, 1L);
        });
    }
}
