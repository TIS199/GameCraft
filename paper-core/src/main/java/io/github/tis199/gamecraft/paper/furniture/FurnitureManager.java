package io.github.tis199.gamecraft.paper.furniture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.tis199.gamecraft.api.FurnitureService;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import io.github.tis199.gamecraft.paper.session.GameSessionManagerImpl;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Places normal server-side collision blocks (top slabs for tables, invisible barriers for chairs)
 * while the GameCraft Fabric client mod renders full 3D custom tables, legs, and upholstered chairs.
 */
public final class FurnitureManager implements FurnitureService, Listener, AutoCloseable {
    private static final String FURNITURE_CHANNEL = "gamecraft:furniture";
    private static final int PROTOCOL = 1;
    private static final int MAX_PACKET_BYTES = 30_000;
    private static final double VIEW_DISTANCE_SQUARED = 64.0 * 64.0;
    private static final Sound PLACE_SOUND = Sound.sound(Key.key("minecraft:block.wood.place"), Sound.Source.BLOCK, 0.9f, 1.0f);

    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;
    private final GameSessionManagerImpl sessions;
    private final NamespacedKey furnitureKey;
    private final NamespacedKey kindKey;
    private final NamespacedKey tableItemKey;
    private final NamespacedKey chairItemKey;
    private final Map<UUID, GameLocation> locations = new ConcurrentHashMap<>();
    private final Map<UUID, GameLocation> tableOrigins = new ConcurrentHashMap<>();
    private final Map<UUID, String> tableGames = new ConcurrentHashMap<>();
    private final Map<UUID, int[]> tableSizes = new ConcurrentHashMap<>();
    private final Set<UUID> temporaryTables = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> chairGames = new ConcurrentHashMap<>();
    private final Map<UUID, Float> chairYaws = new ConcurrentHashMap<>();
    private final Map<UUID, Map<BlockKey, BlockRecord>> furnitureBlocks = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> seatEntities = new ConcurrentHashMap<>();
    private final Map<BlockKey, UUID> chairsByBlock = new ConcurrentHashMap<>();
    private final Map<BlockKey, UUID> tablesByBlock = new ConcurrentHashMap<>();
    private final Map<UUID, SyncCell> furnitureSyncCells = new ConcurrentHashMap<>();

    public FurnitureManager(GameCraftPlugin plugin, PaperScheduler scheduler, GameSessionManagerImpl sessions) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.sessions = sessions;
        this.furnitureKey = new NamespacedKey(plugin, "furniture-id");
        this.kindKey = new NamespacedKey(plugin, "furniture-kind");
        this.tableItemKey = new NamespacedKey(plugin, "table-item");
        this.chairItemKey = new NamespacedKey(plugin, "chair-item");
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, FURNITURE_CHANNEL);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private static String title(String id) {
        return switch (id) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> id.substring(0, 1).toUpperCase(Locale.ROOT) + id.substring(1);
        };
    }

    @Override
    public UUID placeTable(GameLocation target, int width, int depth) {
        validateDimensions(width, depth);
        UUID furnitureId = UUID.randomUUID();
        locations.put(furnitureId, target);
        tableSizes.put(furnitureId, new int[]{width, depth});
        GameLocation center = offset(target, width / 2.0, 1.0, depth / 2.0);
        tableOrigins.put(furnitureId, center);
        BlockData top = Material.DARK_OAK_SLAB.createBlockData();
        ((Slab) top).setType(Slab.Type.TOP);
        placeTableBlocks(furnitureId, target, width, depth, top);
        publishFurniture();
        return furnitureId;
    }

    /** Gives a placeable GameCraft 3D table item using Paper's DataComponent ITEM_MODEL API. */
    public void giveTableItem(Player recipient, String gameId) {
        TableStyle style = TableStyle.forGame(gameId);
        ItemStack item = ItemStack.of(Material.PAPER);
        if (plugin.viaVersion() == null || plugin.viaVersion().supportsItemModelComponent(recipient.getUniqueId())) {
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("gamecraft", ModFurnitureManager.modelId("table", style.id())));
        }
        item.setData(DataComponentTypes.CUSTOM_NAME, Component.text(title(style.id()) + " Table", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        item.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(
                Component.text("Right-click a block to place a " + style.width() + "×" + style.depth() + " game table.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Sneak + break as admin to remove.", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false))));
        item.editPersistentDataContainer(pdc -> pdc.set(tableItemKey, PersistentDataType.STRING, style.id()));
        giveOrDrop(recipient, item);
    }

    /** Gives a placeable GameCraft 3D chair item using Paper's DataComponent ITEM_MODEL API. */
    public void giveChairItem(Player recipient, String gameId) {
        TableStyle style = TableStyle.forGame(gameId);
        ItemStack item = ItemStack.of(Material.PAPER);
        if (plugin.viaVersion() == null || plugin.viaVersion().supportsItemModelComponent(recipient.getUniqueId())) {
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("gamecraft", ModFurnitureManager.modelId("chair", style.id())));
        }
        item.setData(DataComponentTypes.CUSTOM_NAME, Component.text(title(style.id()) + " Chair", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false));
        item.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(
                Component.text("Right-click a block to place a GameCraft chair.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Auto-aligns toward nearby game tables.", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false))));
        item.editPersistentDataContainer(pdc -> pdc.set(chairItemKey, PersistentDataType.STRING, style.id()));
        giveOrDrop(recipient, item);
    }

    private static void giveOrDrop(Player recipient, ItemStack item) {
        Map<Integer, ItemStack> overflow = recipient.getInventory().addItem(item);
        overflow.values().forEach(stack ->
                recipient.getWorld().dropItemNaturally(recipient.getLocation(), stack));
    }

    @Override
    public UUID placeGameTable(String gameId, GameLocation target) {
        TableStyle style = TableStyle.forGame(gameId);
        UUID furnitureId = UUID.randomUUID();
        locations.put(furnitureId, target);
        tableGames.put(furnitureId, style.id());
        tableSizes.put(furnitureId, new int[]{style.width(), style.depth()});
        tableOrigins.put(furnitureId, offset(target, style.width() / 2.0, 1.0, style.depth() / 2.0));
        BlockData top = Material.SPRUCE_SLAB.createBlockData();
        ((Slab) top).setType(Slab.Type.TOP);
        placeTableBlocks(furnitureId, target, style.width(), style.depth(), top);
        publishFurniture();
        return furnitureId;
    }

    public GameLocation findOrPlaceGameTable(String gameId, Player player) {
        return findOrPlaceGameTableForMatch(gameId, player).origin();
    }

    public GameTablePlacement findOrPlaceGameTableForMatch(String gameId, Player player) {
        GameLocation playerPosition = new GameLocation(player.getWorld().getUID(), player.getLocation().getX(),
                player.getLocation().getY(), player.getLocation().getZ());
        List<GameSession> active = sessions.getActiveSessions();
        Optional<Map.Entry<UUID, GameLocation>> existing = tableOrigins.entrySet().stream()
                .filter(entry -> gameId.equals(tableGames.get(entry.getKey())))
                .filter(entry -> entry.getValue().worldId().equals(playerPosition.worldId()))
                .filter(entry -> squaredDistance(entry.getValue(), playerPosition) <= 16.0 * 16.0)
                .filter(entry -> !isOccupied(entry.getValue(), active))
                .min(Comparator.comparingDouble(entry -> squaredDistance(entry.getValue(), playerPosition)));
        if (existing.isPresent()) {
            Map.Entry<UUID, GameLocation> table = existing.get();
            return new GameTablePlacement(table.getValue(), table.getKey(), temporaryTables.contains(table.getKey()));
        }
        return placeGameTableAhead(gameId, player, true);
    }

    private static boolean isOccupied(GameLocation origin, List<GameSession> activeSessions) {
        for (GameSession session : activeSessions) {
            GameLocation other = session.origin();
            if (other.worldId().equals(origin.worldId()) && squaredDistance(origin, other) < 2.25) {
                return true;
            }
        }
        return false;
    }

    private GameTablePlacement placeGameTableAhead(String gameId, Player player, boolean temporary) {
        TableStyle style = TableStyle.forGame(gameId);
        org.bukkit.util.Vector forward = player.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward.setZ(1); else forward.normalize();
        int centerX = player.getLocation().getBlockX();
        int centerZ = player.getLocation().getBlockZ();
        if (Math.abs(forward.getX()) > Math.abs(forward.getZ())) centerX += (int) Math.signum(forward.getX()) * 5;
        else centerZ += (int) Math.signum(forward.getZ()) * 5;
        double parityX = style.width() % 2 == 0 ? 0.0 : 0.5;
        double parityZ = style.depth() % 2 == 0 ? 0.0 : 0.5;
        GameLocation surfaceCenter = new GameLocation(player.getWorld().getUID(), centerX + parityX,
                player.getLocation().getBlockY() + 1.0, centerZ + parityZ);
        if (temporary && plugin.behaviorGuard() != null) {
            double floorY = player.getLocation().getBlockY();
            double cornerX = (centerX + parityX) - style.width() / 2.0;
            double cornerZ = (centerZ + parityZ) - style.depth() / 2.0;
            for (int dx = 0; dx < style.width(); dx++) {
                for (int dz = 0; dz < style.depth(); dz++) {
                    Location cellLoc = new Location(player.getWorld(), cornerX + dx, floorY, cornerZ + dz);
                    if (!plugin.behaviorGuard().canPlaceTemporaryTableAt(player, cellLoc)) {
                        return new GameTablePlacement(surfaceCenter, null, false);
                    }
                }
            }
        }
        return placeGameTableAtCenter(gameId, surfaceCenter, temporary);
    }

    private GameTablePlacement placeGameTableAtCenter(String gameId, GameLocation surfaceCenter, boolean temporary) {
        TableStyle style = TableStyle.forGame(gameId);
        double centerX = Math.floor(surfaceCenter.x()) + (style.width() % 2 == 0 ? 0 : 0.5);
        double centerZ = Math.floor(surfaceCenter.z()) + (style.depth() % 2 == 0 ? 0 : 0.5);
        double floorY = Math.floor(surfaceCenter.y()) - 1.0;
        GameLocation corner = new GameLocation(surfaceCenter.worldId(), centerX - style.width() / 2.0,
                floorY, centerZ - style.depth() / 2.0);
        UUID id = placeGameTable(gameId, corner);
        if (temporary) temporaryTables.add(id);
        return new GameTablePlacement(tableOrigins.getOrDefault(id, surfaceCenter), id, temporary);
    }

    private void placeTableBlocks(UUID furnitureId, GameLocation corner, int width, int depth, BlockData top) {
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                GameLocation at = offset(corner, x, 0, z);
                scheduleBlock(at, furnitureId, top, false);
            }
        }
    }

    @Override
    public UUID placeChair(GameLocation target) {
        return placeChairInternal(target, null, null);
    }

    @Override
    public UUID placeGameChair(String gameId, GameLocation target) {
        TableStyle.forGame(gameId);
        return placeChairInternal(target, gameId.toLowerCase(Locale.ROOT), null);
    }

    /** Places a chair oriented toward the nearest table (or facing away from the placing player). */
    public UUID placePlayerChair(Player placer, String gameId, GameLocation target) {
        if (gameId != null) TableStyle.forGame(gameId);
        float fallbackYaw = snapCardinalYaw(placer.getLocation().getYaw() + 180.0f);
        return placeChairInternal(target, gameId == null ? null : gameId.toLowerCase(Locale.ROOT), fallbackYaw);
    }

    private UUID placeChairInternal(GameLocation target, String gameId, Float fallbackYaw) {
        UUID furnitureId = UUID.randomUUID();
        locations.put(furnitureId, target);
        if (gameId != null) chairGames.put(furnitureId, gameId);
        float seatYaw = resolveChairYaw(target, fallbackYaw == null ? 180.0f : fallbackYaw);
        chairYaws.put(furnitureId, seatYaw);

        // Normal vanilla BARRIER block gives an invisible 1x1x1 clickable shell so the 3D 4-legged chair never clips.
        BlockData chairBlock = Material.BARRIER.createBlockData();
        scheduleBlock(target, furnitureId, chairBlock, true);

        scheduler.runAt(target, () -> {
            if (!locations.containsKey(furnitureId)) return;
            Location base = location(target);
            if (base.getWorld() == null) return;
            Location seatLoc = base.clone().add(0.5, 0.48, 0.5);
            seatLoc.setYaw(seatYaw);
            ArmorStand seat = base.getWorld().spawn(seatLoc, ArmorStand.class, stand -> {
                stand.setVisible(false);
                stand.setInvulnerable(true);
                stand.setGravity(false);
                stand.setSilent(true);
                stand.setSmall(true);
                stand.setMarker(true);
                stand.setBasePlate(false);
                stand.setCanPickupItems(false);
                stand.setPersistent(false);
                stand.setRotation(seatYaw, 0.0f);
                stand.getPersistentDataContainer().set(kindKey, PersistentDataType.STRING, "seat");
                stand.getPersistentDataContainer().set(furnitureKey, PersistentDataType.STRING, furnitureId.toString());
            });
            if (!locations.containsKey(furnitureId)) {
                seat.remove();
                return;
            }
            seatEntities.put(furnitureId, seat.getUniqueId());
            if (!locations.containsKey(furnitureId)) {
                seatEntities.remove(furnitureId, seat.getUniqueId());
                seat.remove();
            }
        });
        publishFurniture();
        return furnitureId;
    }

    private float resolveChairYaw(GameLocation chairBlock, float fallbackYaw) {
        GameLocation chairCenter = offset(chairBlock, 0.5, 0.5, 0.5);
        Optional<GameLocation> nearestTable = findTableNear(chairCenter, 5.0);
        if (nearestTable.isPresent()) {
            double dx = nearestTable.get().x() - chairCenter.x();
            double dz = nearestTable.get().z() - chairCenter.z();
            // Bukkit yaw: 0=+Z, 90=-X, 180=-Z, -90=+X => atan2(-dx, dz)
            float rawYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            return snapCardinalYaw(rawYaw);
        }
        return snapCardinalYaw(fallbackYaw);
    }

    private static float snapCardinalYaw(float yawDegrees) {
        int quarter = Math.round(yawDegrees / 90.0f);
        return Math.floorMod(quarter * 90, 360);
    }

    public UUID furnitureAt(Block block) {
        if (block == null) return null;
        BlockKey key = BlockKey.of(block);
        UUID tableId = tablesByBlock.get(key);
        return tableId != null ? tableId : chairsByBlock.get(key);
    }

    private void scheduleBlock(GameLocation at, UUID furnitureId, BlockData placed, boolean isChair) {
        scheduler.runAt(at, () -> {
            if (!locations.containsKey(furnitureId)) return;
            Location location = location(at);
            if (location.getWorld() == null) return;
            Block block = location.getBlock();
            BlockKey key = BlockKey.at(at);
            Map<BlockKey, BlockRecord> owned = furnitureBlocks.computeIfAbsent(furnitureId, ignored -> new ConcurrentHashMap<>());
            BlockRecord existing = owned.get(key);
            if (existing == null) {
                if ((!block.isEmpty() && !block.isPassable()) || block.getState() instanceof TileState) {
                    plugin.getLogger().fine("Skipped occupied furniture block at " + key);
                    return;
                }
                existing = new BlockRecord(block.getBlockData().clone(), placed.clone());
                owned.put(key, existing);
            } else {
                existing = new BlockRecord(existing.original(), placed.clone());
                owned.put(key, existing);
            }
            block.setBlockData(placed, false);
            if (isChair) {
                chairsByBlock.put(key, furnitureId);
            } else {
                tablesByBlock.put(key, furnitureId);
            }
            if (!locations.containsKey(furnitureId)) {
                chairsByBlock.remove(key, furnitureId);
                tablesByBlock.remove(key, furnitureId);
                restoreBlock(at, existing);
            }
        });
    }

    @Override
    public boolean remove(UUID furnitureId) {
        if (locations.remove(furnitureId) == null) return false;
        tableOrigins.remove(furnitureId);
        tableGames.remove(furnitureId);
        tableSizes.remove(furnitureId);
        temporaryTables.remove(furnitureId);
        chairGames.remove(furnitureId);
        chairYaws.remove(furnitureId);
        UUID seatId = seatEntities.remove(furnitureId);
        chairsByBlock.entrySet().removeIf(entry -> entry.getValue().equals(furnitureId));
        tablesByBlock.entrySet().removeIf(entry -> entry.getValue().equals(furnitureId));
        Map<BlockKey, BlockRecord> blocks = furnitureBlocks.remove(furnitureId);

        if (!plugin.isEnabled()) {
            removeSeatSync(seatId);
            restoreBlocksSync(blocks);
            return true;
        }

        if (seatId != null) {
            scheduler.runForEntity(seatId, () -> {
                Entity seat = Bukkit.getEntity(seatId);
                if (seat != null) seat.remove();
            }, () -> { });
        }
        if (blocks != null) {
            blocks.forEach((key, record) -> {
                GameLocation at = key.location();
                scheduler.runAt(at, () -> restoreBlock(at, record));
            });
        }
        publishFurniture();
        return true;
    }

    private static void removeSeatSync(UUID seatId) {
        if (seatId == null) return;
        try {
            Entity seat = Bukkit.getEntity(seatId);
            if (seat != null && Bukkit.isOwnedByCurrentRegion(seat)) seat.remove();
        } catch (RuntimeException ignored) { }
    }

    private static void restoreBlocksSync(Map<BlockKey, BlockRecord> blocks) {
        if (blocks == null) return;
        blocks.forEach((key, record) -> {
            try {
                Location loc = location(key.location());
                if (loc.getWorld() != null && Bukkit.isOwnedByCurrentRegion(loc)) {
                    restoreBlock(key.location(), record);
                }
            } catch (RuntimeException ignored) { }
        });
    }

    private static void restoreBlock(GameLocation at, BlockRecord record) {
        Location loc = location(at);
        if (loc.getWorld() == null) return;
        Block block = loc.getBlock();
        if (block.getBlockData().matches(record.placed())) {
            block.setBlockData(record.original(), false);
        }
    }

    public void sync(Player player) {
        UUID playerId = player.getUniqueId();
        furnitureSyncCells.put(playerId, syncCell(player));
        scheduler.runGlobal(() -> sendFurnitureSnapshot(playerId, furnitureSnapshots()));
    }

    @EventHandler
    public void onRegisterChannel(PlayerRegisterChannelEvent event) {
        if (!FURNITURE_CHANNEL.equals(event.getChannel())) return;
        Player player = event.getPlayer();
        if (plugin.boardService() != null && plugin.boardService().isClientModReady(player.getUniqueId())) {
            sync(player);
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (plugin.boardService() != null && plugin.boardService().isClientModReady(player.getUniqueId())) {
            sync(player);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getTo() == null) return;
        Player player = event.getPlayer();
        if (plugin.boardService() != null && plugin.boardService().isClientModReady(player.getUniqueId())) {
            sync(player);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onViewerMove(PlayerMoveEvent event) {
        if (event.getTo() == null || ((event.getFrom().getBlockX() >> 4) == (event.getTo().getBlockX() >> 4)
                && (event.getFrom().getBlockZ() >> 4) == (event.getTo().getBlockZ() >> 4)
                && event.getFrom().getWorld().equals(event.getTo().getWorld()))) return;
        Player player = event.getPlayer();
        if (plugin.boardService() == null || !plugin.boardService().isClientModReady(player.getUniqueId())) return;
        SyncCell next = syncCell(player);
        SyncCell previous = furnitureSyncCells.put(player.getUniqueId(), next);
        if (previous != null && !previous.equals(next)) {
            UUID playerId = player.getUniqueId();
            scheduler.runGlobal(() -> sendFurnitureSnapshot(playerId, furnitureSnapshots()));
        }
    }

    @EventHandler
    public void onViewerQuit(PlayerQuitEvent event) {
        furnitureSyncCells.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFurnitureBreak(BlockBreakEvent event) {
        UUID id = furnitureAt(event.getBlock());
        if (id == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        boolean isAdmin = plugin.luckPerms() != null
                ? plugin.luckPerms().hasPermission(player, "gamecraft.admin")
                : player.hasPermission("gamecraft.admin");
        if (isAdmin && player.isSneaking()) {
            GameLocation origin = tableOrigins.get(id);
            if (origin != null && isOccupied(origin, sessions.getActiveSessions())) {
                player.sendActionBar(Component.text("Cannot remove a table while a match is in progress.", NamedTextColor.RED));
                return;
            }
            remove(id);
            player.sendActionBar(Component.text("Removed GameCraft furniture.", NamedTextColor.YELLOW));
        } else {
            player.sendActionBar(Component.text(
                    isAdmin
                            ? "Sneak + break or run /gc furniture remove to remove this GameCraft furniture."
                            : "GameCraft furniture is protected.",
                    NamedTextColor.GRAY));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> furnitureAt(block) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> furnitureAt(block) != null);
    }

    private static SyncCell syncCell(Player player) {
        Location loc = player.getLocation();
        return new SyncCell(player.getWorld().getUID(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    private void publishFurniture() {
        if (!plugin.isEnabled()) return;
        scheduler.runGlobal(() -> {
            List<FurnitureSnapshot> snapshots = furnitureSnapshots();
            for (Player player : Bukkit.getOnlinePlayers()) {
                UUID playerId = player.getUniqueId();
                if (plugin.boardService() != null && !plugin.boardService().isClientModReady(playerId)) continue;
                sendFurnitureSnapshot(playerId, snapshots);
            }
        });
    }

    private List<FurnitureSnapshot> furnitureSnapshots() {
        List<FurnitureSnapshot> result = new ArrayList<>();
        for (Map.Entry<UUID, GameLocation> entry : tableOrigins.entrySet()) {
            UUID id = entry.getKey();
            String game = tableGames.getOrDefault(id, "");
            int[] dims = tableSizes.get(id);
            int width;
            int depth;
            if (dims != null && dims.length == 2) {
                width = dims[0];
                depth = dims[1];
            } else if (!game.isEmpty()) {
                TableStyle style = TableStyle.forGame(game);
                width = style.width();
                depth = style.depth();
            } else {
                width = 1;
                depth = 1;
            }
            World world = Bukkit.getWorld(entry.getValue().worldId());
            if (world == null) continue;
            GameLocation loc = entry.getValue();
            result.add(new FurnitureSnapshot(id, "table", game, world.getKey().toString(),
                    loc.x(), loc.y(), loc.z(), width, depth, 0.0f));
        }
        for (Map.Entry<UUID, Float> entry : chairYaws.entrySet()) {
            UUID id = entry.getKey();
            GameLocation loc = locations.get(id);
            if (loc == null) continue;
            World world = Bukkit.getWorld(loc.worldId());
            if (world == null) continue;
            result.add(new FurnitureSnapshot(id, "chair", chairGames.getOrDefault(id, ""),
                    world.getKey().toString(), loc.x(), loc.y(), loc.z(), 1, 1,
                    entry.getValue()));
        }
        return List.copyOf(result);
    }

    private void sendFurnitureSnapshot(UUID playerId, List<FurnitureSnapshot> all) {
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline()) return;
            String worldKey = player.getWorld().getKey().toString();
            Location pos = player.getLocation();
            List<FurnitureSnapshot> nearby = all.stream()
                    .filter(s -> s.world().equals(worldKey))
                    .filter(s -> {
                        double dx = pos.getX() - s.x();
                        double dy = pos.getY() - s.y();
                        double dz = pos.getZ() - s.z();
                        return dx * dx + dy * dy + dz * dz <= VIEW_DISTANCE_SQUARED;
                    })
                    .sorted(Comparator.comparingDouble(s -> {
                        double dx = pos.getX() - s.x();
                        double dy = pos.getY() - s.y();
                        double dz = pos.getZ() - s.z();
                        return dx * dx + dy * dy + dz * dz;
                    }))
                    .toList();

            JsonObject packet = new JsonObject();
            packet.addProperty("protocol", PROTOCOL);
            packet.addProperty("kind", "snapshot");
            JsonArray items = new JsonArray();
            int estimatedBytes = 48;
            for (FurnitureSnapshot snapshot : nearby) {
                JsonObject item = new JsonObject();
                item.addProperty("id", snapshot.id().toString());
                item.addProperty("type", snapshot.type());
                item.addProperty("game", snapshot.game());
                item.addProperty("world", snapshot.world());
                item.addProperty("x", snapshot.x());
                item.addProperty("y", snapshot.y());
                item.addProperty("z", snapshot.z());
                item.addProperty("width", snapshot.width());
                item.addProperty("depth", snapshot.depth());
                item.addProperty("yaw", snapshot.yaw());
                int itemBytes = item.toString().getBytes(StandardCharsets.UTF_8).length + 1;
                if (estimatedBytes + itemBytes > MAX_PACKET_BYTES) break;
                estimatedBytes += itemBytes;
                items.add(item);
            }
            packet.add("items", items);
            send(player, packet.toString());
        }, () -> { });
    }

    private void send(Player player, String json) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream packet = new ByteArrayOutputStream(text.length + 5);
        int remaining = text.length;
        while ((remaining & 0xFFFFFF80) != 0) {
            packet.write((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        packet.write(remaining);
        packet.writeBytes(text);
        player.sendPluginMessage(plugin, FURNITURE_CHANNEL, packet.toByteArray());
    }

    public Optional<GameLocation> findTableNear(GameLocation point, double maxDistance) {
        return findTableNear(point, maxDistance, null);
    }

    public Optional<GameLocation> findTableNear(GameLocation point, double maxDistance, String gameId) {
        double limit = maxDistance * maxDistance;
        return tableOrigins.entrySet().stream()
                .filter(entry -> gameId == null || gameId.equals(tableGames.get(entry.getKey())))
                .map(Map.Entry::getValue)
                .filter(table -> table.worldId().equals(point.worldId()))
                .filter(table -> squaredDistance(table, point) <= limit)
                .min(Comparator.comparingDouble(table -> squaredDistance(table, point)));
    }

    @Override
    public boolean sit(UUID playerId, UUID chairId) {
        if (sessions.getPlayerSession(playerId).isPresent()) return false;
        UUID seatId = seatEntities.get(chairId);
        if (seatId == null) return false;
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            Entity seat = Bukkit.getEntity(seatId);
            if (player == null || !player.isOnline() || !(seat instanceof ArmorStand)
                    || !Bukkit.isOwnedByCurrentRegion(seat)
                    || !"seat".equals(seat.getPersistentDataContainer().get(kindKey, PersistentDataType.STRING))
                    || !seat.getWorld().equals(player.getWorld())
                    || seat.getLocation().distanceSquared(player.getLocation()) > 9.0) return;
            seat.addPassenger(player);
        }, () -> { });
        return true;
    }

    @Override
    public boolean stand(UUID playerId) {
        Player immediate = Bukkit.getPlayer(playerId);
        if (immediate == null || !immediate.isOnline()) return false;
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline()) return;
            Entity vehicle = player.getVehicle();
            if (vehicle == null || !Bukkit.isOwnedByCurrentRegion(vehicle)
                    || !"seat".equals(vehicle.getPersistentDataContainer().get(kindKey, PersistentDataType.STRING))) {
                player.sendActionBar(Component.text("You are not sitting in a GameCraft chair.", NamedTextColor.GRAY));
                return;
            }
            vehicle.removePassenger(player);
        }, () -> { });
        return true;
    }

    public boolean sitNearest(Player player) {
        if (sessions.getPlayerSession(player.getUniqueId()).isPresent()) return false;
        BlockKey nearest = chairsByBlock.keySet().stream()
                .filter(key -> key.world().equals(player.getWorld().getUID()))
                .filter(key -> squaredDistance(key.location(), new GameLocation(key.world(), player.getLocation().getX(),
                        player.getLocation().getY(), player.getLocation().getZ())) <= 6.25)
                .min(Comparator.comparingDouble(key -> squaredDistance(key.location(),
                        new GameLocation(key.world(), player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ()))))
                .orElse(null);
        return nearest != null && sit(player.getUniqueId(), chairsByBlock.get(nearest));
    }

    @EventHandler(ignoreCancelled = true)
    public void onFurnitureInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        ItemStack held = event.getItem();
        if (held != null && !held.getType().isAir()) {
            var pdc = held.getPersistentDataContainer();
            String tableGame = pdc.get(tableItemKey, PersistentDataType.STRING);
            if (tableGame != null) {
                event.setCancelled(true);
                try {
                    TableStyle style = TableStyle.forGame(tableGame);
                    Block placement = event.getClickedBlock().getRelative(event.getBlockFace());
                    int cornerX = placement.getX() - style.width() / 2;
                    int cornerZ = placement.getZ() - style.depth() / 2;
                    if (!canPlaceArea(placement.getWorld(), cornerX, placement.getY(), cornerZ, style.width(), style.depth())) {
                        player.sendActionBar(Component.text("Need a clear " + style.width() + "×" + style.depth() + " space for this table.", NamedTextColor.RED));
                        return;
                    }
                    placeGameTable(tableGame, new GameLocation(placement.getWorld().getUID(),
                            cornerX, placement.getY(), cornerZ));
                    player.playSound(PLACE_SOUND);
                    consumeMainHandIfSurvival(player);
                } catch (IllegalArgumentException exception) {
                    plugin.getLogger().warning("Ignored invalid GameCraft table item: " + exception.getMessage());
                    player.sendMessage(Component.text("That GameCraft table item is invalid.", NamedTextColor.RED));
                }
                return;
            }
            String chairGame = pdc.get(chairItemKey, PersistentDataType.STRING);
            if (chairGame != null) {
                event.setCancelled(true);
                try {
                    TableStyle.forGame(chairGame);
                    Block placement = event.getClickedBlock().getRelative(event.getBlockFace());
                    if (!placement.isEmpty() && !placement.isPassable() || furnitureAt(placement) != null) {
                        player.sendActionBar(Component.text("That block is occupied.", NamedTextColor.RED));
                        return;
                    }
                    placePlayerChair(player, chairGame, new GameLocation(placement.getWorld().getUID(),
                            placement.getX(), placement.getY(), placement.getZ()));
                    player.playSound(PLACE_SOUND);
                    consumeMainHandIfSurvival(player);
                } catch (IllegalArgumentException exception) {
                    plugin.getLogger().warning("Ignored invalid GameCraft chair item: " + exception.getMessage());
                    player.sendMessage(Component.text("That GameCraft chair item is invalid.", NamedTextColor.RED));
                }
                return;
            }
        }
        BlockKey key = BlockKey.of(event.getClickedBlock());
        UUID chairId = chairsByBlock.get(key);
        UUID tableId = tablesByBlock.get(key);
        if (chairId == null && tableId == null) return;
        event.setCancelled(true);
        if (sessions.getPlayerSession(player.getUniqueId()).isPresent()) return;
        if (chairId != null) {
            sit(player.getUniqueId(), chairId);
        } else if (plugin.command() != null) {
            plugin.command().openLobbyDialog(player);
        }
    }

    private boolean canPlaceArea(World world, int cornerX, int y, int cornerZ, int width, int depth) {
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < depth; dz++) {
                Block block = world.getBlockAt(cornerX + dx, y, cornerZ + dz);
                if ((!block.isEmpty() && !block.isPassable()) || furnitureAt(block) != null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void consumeMainHandIfSurvival(Player player) {
        if (player.getGameMode() == GameMode.CREATIVE) return;
        ItemStack handItem = player.getInventory().getItemInMainHand();
        if (handItem.getAmount() <= 1) player.getInventory().setItemInMainHand(null);
        else handItem.setAmount(handItem.getAmount() - 1);
    }

    private static Location location(GameLocation target) {
        return new Location(Bukkit.getWorld(target.worldId()), target.x(), target.y(), target.z());
    }

    private static GameLocation offset(GameLocation from, double x, double y, double z) {
        return new GameLocation(from.worldId(), from.x() + x, from.y() + y, from.z() + z);
    }

    private static double squaredDistance(GameLocation first, GameLocation second) {
        double x = first.x() - second.x();
        double y = first.y() - second.y();
        double z = first.z() - second.z();
        return x * x + y * y + z * z;
    }

    private static void validateDimensions(int width, int depth) {
        if (width < 1 || width > 3 || depth < 1 || depth > 3) {
            throw new IllegalArgumentException("Game tables must be between 1 and 3 blocks wide and deep");
        }
    }

    @Override
    public void close() {
        for (UUID seatId : new ArrayList<>(seatEntities.values())) {
            removeSeatSync(seatId);
        }
        for (UUID tempId : new ArrayList<>(temporaryTables)) {
            restoreBlocksSync(furnitureBlocks.remove(tempId));
        }
        locations.clear();
        tableOrigins.clear();
        tableGames.clear();
        tableSizes.clear();
        temporaryTables.clear();
        chairGames.clear();
        chairYaws.clear();
        furnitureBlocks.clear();
        seatEntities.clear();
        chairsByBlock.clear();
        tablesByBlock.clear();
        furnitureSyncCells.clear();
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, FURNITURE_CHANNEL);
    }

    private record FurnitureSnapshot(UUID id, String type, String game, String world,
                                     double x, double y, double z, int width, int depth, float yaw) { }
    public record GameTablePlacement(GameLocation origin, UUID furnitureId, boolean temporary) { }
    private record SyncCell(UUID world, int chunkX, int chunkZ) { }

    private record TableStyle(String id, int width, int depth) {
        private static TableStyle forGame(String gameId) {
            String id = gameId == null ? "" : gameId.toLowerCase(Locale.ROOT);
            return switch (id) {
                case "chess", "checkers", "ludo", "chinese-checkers", "monopoly", "sudoku", "uno", "solitaire", "blackjack" ->
                        new TableStyle(id, 3, 3);
                default -> throw new IllegalArgumentException("No GameCraft table style is defined for '" + gameId + "'");
            };
        }
    }

    private record BlockKey(UUID world, int x, int y, int z) {
        static BlockKey at(GameLocation location) {
            return new BlockKey(location.worldId(), (int) Math.floor(location.x()),
                    (int) Math.floor(location.y()), (int) Math.floor(location.z()));
        }
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
        GameLocation location() { return new GameLocation(world, x, y, z); }
    }

    private record BlockRecord(BlockData original, BlockData placed) { }
}
