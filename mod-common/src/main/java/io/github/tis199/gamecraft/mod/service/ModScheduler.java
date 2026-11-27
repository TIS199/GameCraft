package io.github.tis199.gamecraft.mod.service;

import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameScheduler;
import io.github.tis199.gamecraft.mod.ModPlatform;

import java.util.UUID;
import java.util.concurrent.ExecutorService;

/** Implements {@link GameScheduler} on Fabric and NeoForge servers. */
public final class ModScheduler implements GameScheduler {
    private final ModPlatform platform;
    private final ExecutorService asyncPool;

    public ModScheduler(ModPlatform platform, ExecutorService asyncPool) {
        this.platform = platform;
        this.asyncPool = asyncPool;
    }

    @Override
    public void runAsync(Runnable task) {
        if (task == null || asyncPool.isShutdown()) return;
        asyncPool.execute(task);
    }

    @Override
    public void runGlobal(Runnable task) {
        if (task == null) return;
        platform.runMainThread(task);
    }

    @Override
    public void runAt(GameLocation location, Runnable task) {
        if (task == null) return;
        platform.runMainThread(task);
    }

    @Override
    public void runAtLater(GameLocation location, long delayTicks, Runnable task) {
        if (task == null) return;
        platform.runDelayedTicks(Math.max(1L, delayTicks), task);
    }

    @Override
    public void runForEntity(UUID entityId, Runnable task, Runnable retired) {
        if (entityId == null || task == null) return;
        platform.runMainThread(() -> {
            if (platform.isOnline(entityId)) {
                task.run();
            } else if (retired != null) {
                retired.run();
            }
        });
    }
}
