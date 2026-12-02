package io.github.tis199.gamecraft.paper.furniture;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.api.FurnitureService;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.module.GameModuleManager;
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
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Places normal server-side collision blocks (top slabs for tables, invisible barriers for chairs)
 * while the GameCraft Fabric/NeoForge client mods render full 3D custom tables, legs, and upholstered chairs.
 * Permanent tables & chairs are persisted across restarts in {@code plugins/GameCraft/furniture.json}.
 */
public final class FurnitureManager implements FurnitureService, Listener, AutoCloseable {
    private static final String FURNITURE_CHANNEL = "gamecraft:furniture";
    private static final int PROTOCOL = 1;
    private static final int MAX_PACKET_BYTES = 30_000;
    private static final double VIEW_DISTANCE_SQUARED = 64.0 * 64.0;
    private static final Pattern VALID_GAME_ID = Pattern.compile("[a-z][a-z0-9-]{1,31}");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Sound PLACE_SOUND = Sound.sound(Key.key("minecraft:block.wood.place"), Sound.Source.BLOCK, 0.9f, 1.0f);

    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;
    private final GameSessionManagerImpl sessions;
    private final Path persistenceFile;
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
        this.persistenceFile = plugin.getDataFolder().toPath().resolve("furniture.json");
        this.furnitureKey = new NamespacedKey(plugin, "furniture-id");
        this.kindKey = new NamespacedKey(plugin, "furniture-kind");
        this.tableItemKey = new NamespacedKey(plugin, "table-item");
        this.chairItemKey = new NamespacedKey(plugin, "chair-item");
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, FURNITURE_CHANNEL);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        loadPersistedFurniture();
    }

    public static String tableModelFor(String gameId) {
        if (gameId == null || gameId.isBlank()) return "table-generic";
        String id = gameId.trim().toLowerCase(Locale.ROOT);
        if (GameModuleManager.isOfficialId(id)) return "table-" + id;
        return "table-generic";
    }

    public static String chairModelFor(String gameId) {
        if (gameId == null || gameId.isBlank()) return "chair-generic";
        String id = gameId.trim().toLowerCase(Locale.ROOT);
        if (GameModuleManager.isOfficialId(id)) return "chair-" + id;
        return "chair-generic";
    }

    public boolean isGameCraftSeat(Entity entity) {
        return entity instanceof ArmorStand
                && "seat".equals(entity.getPersistentDataContainer().get(kindKey, PersistentDataType.STRING));
    }

    private String title(String id) {
        if (id == null || id.isBlank()) return "GameCraft";
        if (plugin.moduleManager() != null) {
            var mod = plugin.moduleManager().getModule(id);
            if (mod.isPresent()) return mod.get().descriptor().displayName();
        }
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            case "blackjack" -> "Blackjack";
            case "roulette" -> "Roulette";
            default -> {
                String[] parts = id.split("-");
                StringBuilder sb = new StringBuilder();
                for (String p : parts) {
                    if (p.isEmpty()) continue;
                    if (!sb.isEmpty()) sb.append(' ');
                    sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
                }
                yield sb.isEmpty() ? "GameCraft" : sb.toString();
            }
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
        BlockData top = Material.SPRUCE_SLAB.createBlockData();
        ((Slab) top).setType(Slab.Type.TOP);
        placeTableBlocks(furnitureId, target, width, depth, top);
        savePersistedFurniture();
        publishFurniture();
        return furnitureId;
    }

    /** Gives a placeable GameCraft 3D table item using Paper's DataComponent ITEM_MODEL API. */
    public void giveTableItem(Player recipient, String gameId) {
        TableStyle style = TableStyle.forGame(gameId);
        ItemStack item = ItemStack.of(Material.PAPER);
        if (plugin.viaVersion() == null || plugin.viaVersion().supportsItemModelComponent(recipient.getUniqueId())) {
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("gamecraft", style.tableModel()));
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
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("gamecraft", style.chairModel()));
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
        return placeGameTableInternal(UUID.randomUUID(), gameId, target, false, true);
    }

    private UUID placeGameTableInternal(UUID furnitureId, String gameId, GameLocation target,
                                        boolean temporary, boolean persist) {
        TableStyle style = TableStyle.forGame(gameId);
        locations.put(furnitureId, target);
        tableGames.put(furnitureId, style.id());
        tableSizes.put(furnitureId, new int[]{style.width(), style.depth()});
        tableOrigins.put(furnitureId, offset(target, style.width() / 2.0, 1.0, style.depth() / 2.0));
        if (temporary) temporaryTables.add(furnitureId);
        BlockData top = Material.SPRUCE_SLAB.createBlockData();
        ((Slab) top).setType(Slab.Type.TOP);
        placeTableBlocks(furnitureId, target, style.width(), style.depth(), top);
        if (!temporary && persist) savePersistedFurniture();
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
                .filter(entry -> gameId.equalsIgnoreCase(tableGames.get(entry.getKey())))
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
        UUID id = placeGameTableInternal(UUID.randomUUID(), gameId, corner, temporary, !temporary);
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
        return placeChairInternal(UUID.randomUUID(), target, null, null, true);
    }

    @Override
    public UUID placeGameChair(String gameId, GameLocation target) {
        TableStyle.forGame(gameId);
        return placeChairInternal(UUID.randomUUID(), target, gameId.toLowerCase(Locale.ROOT), null, true);
    }

    /** Places a chair oriented toward the nearest table (or facing away from the placing player). */
    public UUID placePlayerChair(Player placer, String gameId, GameLocation target) {
        if (gameId != null) TableStyle.forGame(gameId);
        float fallbackYaw = snapCardinalYaw(placer.getLocation().getYaw() + 180.0f);
        return placeChairInternal(UUID.randomUUID(), target, gameId == null ? null : gameId.toLowerCase(Locale.ROOT), fallbackYaw, true);
    }

    private UUID placeChairInternal(UUID furnitureId, GameLocation target, String gameId, Float explicitYaw, boolean persist) {
        locations.put(furnitureId, target);
        if (gameId != null && !gameId.isBlank()) chairGames.put(furnitureId, gameId);
        float seatYaw = explicitYaw != null ? snapCardinalYaw(explicitYaw) : resolveChairYaw(target, 180.0f);
        chairYaws.put(furnitureId, seatYaw);

        BlockData chairBlock = Material.BARRIER.createBlockData();
        scheduleBlock(target, furnitureId, chairBlock, true);
        spawnSeatEntity(furnitureId, target, seatYaw);

        if (persist) savePersistedFurniture();
        publishFurniture();
        return furnitureId;
    }

    private void spawnSeatEntity(UUID furnitureId, GameLocation target, float seatYaw) {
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
            UUID old = seatEntities.put(furnitureId, seat.getUniqueId());
            if (old != null && !old.equals(seat.getUniqueId())) {
                Entity oldEntity = Bukkit.getEntity(old);
                if (oldEntity != null) oldEntity.remove();
            }
            if (!locations.containsKey(furnitureId)) {
                seatEntities.remove(furnitureId, seat.getUniqueId());
                seat.remove();
            }
        });
    }

    private float resolveChairYaw(GameLocation chairBlock, float fallbackYaw) {
        GameLocation chairCenter = offset(chairBlock, 0.5, 0.5, 0.5);
        Optional<GameLocation> nearestTable = findTableNear(chairCenter, 5.0);
        if (nearestTable.isPresent()) {
            double dx = nearestTable.get().x() - chairCenter.x();
            double dz = nearestTable.get().z() - chairCenter.z();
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
            int y = location.getBlockY();
            if (y < location.getWorld().getMinHeight() || y >= location.getWorld().getMaxHeight()) return;
            Block block = location.getBlock();
            BlockKey key = BlockKey.at(at);
            Map<BlockKey, BlockRecord> owned = furnitureBlocks.computeIfAbsent(furnitureId, ignored -> new ConcurrentHashMap<>());
            BlockRecord existing = owned.get(key);
            if (existing == null) {
                boolean alreadySamePlaced = block.getBlockData().matches(placed);
                if (!alreadySamePlaced && ((!block.isEmpty() && !block.isPassable()) || block.getState() instanceof TileState)) {
                    plugin.getLogger().fine("Skipped occupied furniture block at " + key);
                    return;
                }
                BlockData original = alreadySamePlaced ? Material.AIR.createBlockData() : block.getBlockData().clone();
                existing = new BlockRecord(original, placed.clone());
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
        boolean wasTemporary = temporaryTables.remove(furnitureId);
        tableOrigins.remove(furnitureId);
        tableGames.remove(furnitureId);
        tableSizes.remove(furnitureId);
        chairGames.remove(furnitureId);
        chairYaws.remove(furnitureId);
        UUID seatId = seatEntities.remove(furnitureId);
        chairsByBlock.entrySet().removeIf(entry -> entry.getValue().equals(furnitureId));
        tablesByBlock.entrySet().removeIf(entry -> entry.getValue().equals(furnitureId));
        Map<BlockKey, BlockRecord> blocks = furnitureBlocks.remove(furnitureId);
        if (!wasTemporary) savePersistedFurniture();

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
        furnitureSyncCells.put(playerId, syncCell(player.getLocation()));
        scheduler.runGlobal(() -> sendFurnitureSnapshot(playerId, furnitureSnapshots()));
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        UUID worldId = event.getWorld().getUID();
        BlockData slab = Material.SPRUCE_SLAB.createBlockData();
        ((Slab) slab).setType(Slab.Type.TOP);
        BlockData barrier = Material.BARRIER.createBlockData();
        boolean touched = false;
        for (Map.Entry<UUID, GameLocation> entry : locations.entrySet()) {
            UUID id = entry.getKey();
            GameLocation loc = entry.getValue();
            if (!loc.worldId().equals(worldId)) continue;
            if (tableOrigins.containsKey(id)) {
                int[] dims = tableSizes.getOrDefault(id, new int[]{3, 3});
                placeTableBlocks(id, loc, dims[0], dims[1], slab);
                touched = true;
            } else if (chairYaws.containsKey(id)) {
                scheduleBlock(loc, id, barrier, true);
                if (!seatEntities.containsKey(id)) {
                    spawnSeatEntity(id, loc, chairYaws.get(id));
                }
                touched = true;
            }
        }
        if (touched) publishFurniture();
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
            furnitureSyncCells.put(player.getUniqueId(), syncCell(event.getTo()));
            UUID playerId = player.getUniqueId();
            scheduler.runGlobal(() -> sendFurnitureSnapshot(playerId, furnitureSnapshots()));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onViewerMove(PlayerMoveEvent event) {
        if (event.getTo() == null || ((event.getFrom().getBlockX() >> 4) == (event.getTo().getBlockX() >> 4)
                && (event.getFrom().getBlockZ() >> 4) == (event.getTo().getBlockZ() >> 4)
                && event.getFrom().getWorld().equals(event.getTo().getWorld()))) return;
        Player player = event.getPlayer();
        if (plugin.boardService() == null || !plugin.boardService().isClientModReady(player.getUniqueId())) return;
        SyncCell next = syncCell(event.getTo());
        SyncCell previous = furnitureSyncCells.put(player.getUniqueId(), next);
        if (previous == null || !previous.equals(next)) {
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
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block block : event.getBlocks()) {
            if (furnitureAt(block) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block block : event.getBlocks()) {
            if (furnitureAt(block) != null) {
                event.setCancelled(true);
                return;
            }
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

    private static SyncCell syncCell(Location loc) {
        return new SyncCell(loc.getWorld().getUID(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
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
            result.add(new FurnitureSnapshot(id, "table", game, tableModelFor(game), world.getKey().toString(),
                    loc.x(), loc.y(), loc.z(), width, depth, 0.0f));
        }
        for (Map.Entry<UUID, Float> entry : chairYaws.entrySet()) {
            UUID id = entry.getKey();
            GameLocation loc = locations.get(id);
            if (loc == null) continue;
            World world = Bukkit.getWorld(loc.worldId());
            if (world == null) continue;
            String game = chairGames.getOrDefault(id, "");
            result.add(new FurnitureSnapshot(id, "chair", game, chairModelFor(game),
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
                item.addProperty("model", snapshot.model());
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
                .filter(entry -> gameId == null || gameId.equalsIgnoreCase(tableGames.get(entry.getKey())))
                .map(Map.Entry::getValue)
                .filter(table -> table.worldId().equals(point.worldId()))
                .filter(table -> squaredDistance(table, point) <= limit)
                .min(Comparator.comparingDouble(table -> squaredDistance(table, point)));
    }

    @Override
    public boolean sit(UUID playerId, UUID chairId) {
        if (chairId == null || sessions.getPlayerSession(playerId).isPresent()) return false;
        UUID seatId = seatEntities.get(chairId);
        if (seatId == null) return false;
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            Entity seat = Bukkit.getEntity(seatId);
            if (player == null || !player.isOnline() || !(seat instanceof ArmorStand)
                    || !Bukkit.isOwnedByCurrentRegion(seat)
                    || !"seat".equals(seat.getPersistentDataContainer().get(kindKey, PersistentDataType.STRING))
                    || !seat.getWorld().equals(player.getWorld())
                    || !seat.getPassengers().isEmpty()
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
        GameLocation playerPos = new GameLocation(player.getWorld().getUID(), player.getLocation().getX(),
                player.getLocation().getY(), player.getLocation().getZ());
        BlockKey nearest = chairsByBlock.keySet().stream()
                .filter(key -> key.world().equals(playerPos.worldId()))
                .filter(key -> squaredDistance(key.location(), playerPos) <= 6.25)
                .min(Comparator.comparingDouble(key -> squaredDistance(key.location(), playerPos)))
                .orElse(null);
        if (nearest == null) return false;
        UUID chairId = chairsByBlock.get(nearest);
        return chairId != null && sit(player.getUniqueId(), chairId);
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
                    if (!canPlaceArea(player, placement.getWorld(), cornerX, placement.getY(), cornerZ, style.width(), style.depth())) {
                        player.sendActionBar(Component.text("Need a clear, permitted " + style.width() + "×" + style.depth() + " space for this table.", NamedTextColor.RED));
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
                    if (!canPlaceArea(player, placement.getWorld(), placement.getX(), placement.getY(), placement.getZ(), 1, 1)) {
                        player.sendActionBar(Component.text("That block is occupied or protected.", NamedTextColor.RED));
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
            boolean canUse = plugin.luckPerms() != null
                    ? plugin.luckPerms().hasPermission(player, "gamecraft.use")
                    : player.hasPermission("gamecraft.use");
            if (!canUse) {
                player.sendActionBar(Component.text("You don't have permission to use GameCraft tables.", NamedTextColor.RED));
                return;
            }
            plugin.command().openLobbyDialog(player);
        }
    }

    private boolean canPlaceArea(Player placer, World world, int cornerX, int y, int cornerZ, int width, int depth) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) return false;
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < depth; dz++) {
                Block block = world.getBlockAt(cornerX + dx, y, cornerZ + dz);
                if ((!block.isEmpty() && !block.isPassable()) || block.getState() instanceof TileState || furnitureAt(block) != null) {
                    return false;
                }
                if (plugin.behaviorGuard() != null
                        && !plugin.behaviorGuard().canPlaceTemporaryTableAt(placer, block.getLocation())) {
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

    private synchronized void savePersistedFurniture() {
        try {
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            JsonArray arr = new JsonArray();
            for (Map.Entry<UUID, GameLocation> entry : locations.entrySet()) {
                UUID id = entry.getKey();
                if (temporaryTables.contains(id)) continue;
                GameLocation loc = entry.getValue();
                JsonObject obj = new JsonObject();
                obj.addProperty("id", id.toString());
                obj.addProperty("world", loc.worldId().toString());
                obj.addProperty("x", loc.x());
                obj.addProperty("y", loc.y());
                obj.addProperty("z", loc.z());
                if (tableOrigins.containsKey(id)) {
                    obj.addProperty("type", "table");
                    obj.addProperty("game", tableGames.getOrDefault(id, ""));
                    int[] dims = tableSizes.getOrDefault(id, new int[]{3, 3});
                    obj.addProperty("width", dims[0]);
                    obj.addProperty("depth", dims[1]);
                } else if (chairYaws.containsKey(id)) {
                    obj.addProperty("type", "chair");
                    obj.addProperty("game", chairGames.getOrDefault(id, ""));
                    obj.addProperty("yaw", chairYaws.get(id));
                } else {
                    continue;
                }
                arr.add(obj);
            }
            root.add("items", arr);
            Files.createDirectories(persistenceFile.getParent());
            Path tmp = persistenceFile.resolveSibling("furniture.json.tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, persistenceFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save GameCraft furniture.json: " + ex.getMessage());
        }
    }

    private void loadPersistedFurniture() {
        if (!Files.isRegularFile(persistenceFile)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(persistenceFile, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray items = root.getAsJsonArray("items");
            if (items == null) return;
            int loadedCount = 0;
            for (JsonElement el : items) {
                try {
                    JsonObject obj = el.getAsJsonObject();
                    UUID id = UUID.fromString(obj.get("id").getAsString());
                    UUID worldId = UUID.fromString(obj.get("world").getAsString());
                    GameLocation loc = new GameLocation(worldId,
                            obj.get("x").getAsDouble(), obj.get("y").getAsDouble(), obj.get("z").getAsDouble());
                    String type = obj.get("type").getAsString();
                    String game = obj.has("game") ? obj.get("game").getAsString() : "";
                    if ("table".equals(type)) {
                        if (!game.isBlank()) {
                            placeGameTableInternal(id, game, loc, false, false);
                        } else {
                            int w = Math.max(1, Math.min(3, obj.has("width") ? obj.get("width").getAsInt() : 3));
                            int d = Math.max(1, Math.min(3, obj.has("depth") ? obj.get("depth").getAsInt() : 3));
                            locations.put(id, loc);
                            tableSizes.put(id, new int[]{w, d});
                            tableOrigins.put(id, offset(loc, w / 2.0, 1.0, d / 2.0));
                            BlockData top = Material.SPRUCE_SLAB.createBlockData();
                            ((Slab) top).setType(Slab.Type.TOP);
                            placeTableBlocks(id, loc, w, d, top);
                        }
                        loadedCount++;
                    } else if ("chair".equals(type)) {
                        float yaw = obj.has("yaw") ? obj.get("yaw").getAsFloat() : 180.0f;
                        placeChairInternal(id, loc, game.isBlank() ? null : game, yaw, false);
                        loadedCount++;
                    }
                } catch (RuntimeException ignored) { }
            }
            if (loadedCount > 0) {
                plugin.getLogger().info("Restored " + loadedCount + " permanent GameCraft furniture piece(s) from furniture.json.");
            }
        } catch (IOException | RuntimeException ex) {
            plugin.getLogger().warning("Could not load GameCraft furniture.json: " + ex.getMessage());
        }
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
        savePersistedFurniture();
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

    private record FurnitureSnapshot(UUID id, String type, String game, String model, String world,
                                     double x, double y, double z, int width, int depth, float yaw) { }
    public record GameTablePlacement(GameLocation origin, UUID furnitureId, boolean temporary) { }
    private record SyncCell(UUID world, int chunkX, int chunkZ) { }

    private record TableStyle(String id, int width, int depth, String tableModel, String chairModel) {
        private static TableStyle forGame(String gameId) {
            String id = gameId == null ? "" : gameId.trim().toLowerCase(Locale.ROOT);
            if (!VALID_GAME_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid GameCraft table game id '" + gameId + "'");
            }
            return new TableStyle(id, 3, 3, tableModelFor(id), chairModelFor(id));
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
