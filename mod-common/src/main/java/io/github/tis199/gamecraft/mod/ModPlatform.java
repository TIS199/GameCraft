package io.github.tis199.gamecraft.mod;

import io.github.tis199.gamecraft.mod.board2d.Board2DPage;

import java.nio.file.Path;
import java.util.Collection;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Minimal platform adapter implemented once by each Minecraft loader/ABI (Fabric 1.21.11, Fabric 26.x,
 * NeoForge 1.21.11, NeoForge 26.x). Keeps 100% of game/session/room/furniture/HUD/dialog logic in {@code mod-common}.
 */
public interface ModPlatform {
    record PlayerPos(UUID worldId, String worldKey, double x, double y, double z, float yaw,
                     boolean hasLookTarget, int lookX, int lookY, int lookZ) { }

    Path configDir();

    default Path updatesDir() {
        return configDir().resolve("updates");
    }

    Logger logger();

    String platformName();

    String version();

    default String mcVersion() {
        return "26.2";
    }

    void runMainThread(Runnable task);

    void runDelayedTicks(long delayTicks, Runnable task);

    boolean isOnline(UUID playerId);

    String playerName(UUID playerId);

    UUID findPlayerByName(String exactName);

    Collection<UUID> onlinePlayerIds();

    boolean isAdmin(UUID playerId);

    PlayerPos playerPosition(UUID playerId);

    default UUID playerWorldId(UUID playerId) {
        PlayerPos pos = playerPosition(playerId);
        return pos == null ? null : pos.worldId();
    }

    UUID worldIdForKey(String worldKey);

    String worldKeyForId(UUID worldId);

    void sendChat(UUID playerId, String miniMessage);

    void sendClickableChat(UUID playerId, String prefixMini, String buttonMini, String command, String hoverMini);

    default void sendUrlChat(UUID playerId, String prefixMini, String buttonMini, String url, String hoverMini) {
        sendChat(playerId, prefixMini + buttonMini + " <gray>(" + url + ")</gray>");
    }

    void sendActionBar(UUID playerId, String miniMessage);

    void sendTitle(UUID playerId, String titleMini, String subtitleMini);

    void playSound(UUID playerId, String soundId, float volume, float pitch);

    void updateBossBar(UUID playerId, String titleMini, String color);

    default void updateBossBar(UUID playerId, String titleMini, String color, float progress) {
        updateBossBar(playerId, titleMini, color);
    }

    void clearBossBar(UUID playerId);

    void updateTabList(UUID playerId, String headerMini, String footerMini);

    void clearTabList(UUID playerId);

    void sendScenePacket(UUID playerId, String json);

    void sendFurniturePacket(UUID playerId, String json);

    void sendFallbackToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame);

    void openDialog(UUID playerId, ModDialogSpec spec);

    void openBoard2DDialog(UUID playerId, Board2DPage page);

    void closeDialog(UUID playerId);

    void sendResourcePackPrompt(UUID playerId, String url, String sha1, boolean required, String promptMini);

    boolean snapshotAndClearInventory(UUID playerId);

    void restoreInventory(UUID playerId);

    void setHotbarControl(UUID playerId, int slot, String baseItem, String itemModel, String nameMini, String loreMini,
                          String control, String actionType, String choice, boolean glint);

    void giveFurnitureItem(UUID playerId, String kind, String gameId, String displayName, String itemModel);

    /** Places {@code "table_slab"} (SPRUCE_SLAB) or {@code "chair_barrier"} (BARRIER) and returns previous block id. */
    String placeFurnitureBlock(UUID worldId, int x, int y, int z, String kind);

    /** Restores a previously saved block id (or air when null/blank). */
    void restoreBlock(UUID worldId, int x, int y, int z, String savedBlockId);

    UUID spawnSeatMarker(UUID worldId, double x, double y, double z, float yaw);

    void removeEntity(UUID worldId, UUID entityId);

    boolean sitPlayerOnMarker(UUID playerId, UUID worldId, UUID markerId);

    void standPlayer(UUID playerId);
}
