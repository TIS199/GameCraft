package io.github.tis199.gamecraft.mod.furniture;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.api.FurnitureService;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.mod.ModPlatform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Platform-neutral 3×3 table ({@code SPRUCE_SLAB}) and directional chair ({@code BARRIER} + invisible seat marker)
 * manager for Fabric & NeoForge servers. Speaks the exact same {@code gamecraft:furniture} snapshot protocol v1.
 */
public final class ModFurnitureManager implements FurnitureService, AutoCloseable {
    public static final int PROTOCOL = 1;
    public static final Set<String> SUPPORTED_GAMES = Set.of(
            "chess", "checkers", "ludo", "chinese-checkers", "monopoly", "uno", "solitaire", "sudoku", "blackjack", "roulette");
    private static final java.util.regex.Pattern GAME_ID_PATTERN = java.util.regex.Pattern.compile("[a-z][a-z0-9-]{1,31}");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record GameTablePlacement(UUID furnitureId, GameLocation origin, boolean temporary) { }

    private record BlockRecord(int x, int y, int z, String previousBlockId) { }

    private record Entry(UUID id, String type, String game, UUID worldId, String worldKey,
                         double x, double y, double z, float yaw, float width, float depth,
                         boolean temporary, UUID seatEntityId, List<BlockRecord> blocks) { }

    private final ModPlatform platform;
    private final Path persistenceFile;
    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, UUID> blockIndex = new ConcurrentHashMap<>();

    public ModFurnitureManager(ModPlatform platform) {
        this.platform = platform;
        this.persistenceFile = platform.configDir().resolve("furniture.json");
    }

    public void loadPersisted() {
        if (!Files.isRegularFile(persistenceFile)) return;
        try {
            JsonArray arr = JsonParser.parseString(Files.readString(persistenceFile, StandardCharsets.UTF_8)).getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                UUID id = UUID.fromString(o.get("id").getAsString());
                String type = o.get("type").getAsString();
                String game = o.get("game").getAsString();
                String worldKey = o.get("world").getAsString();
                UUID worldId = platform.worldIdForKey(worldKey);
                if (worldId == null) continue;
                double x = o.get("x").getAsDouble();
                double y = o.get("y").getAsDouble();
                double z = o.get("z").getAsDouble();
                float yaw = o.get("yaw").getAsFloat();
                if (type.equals("table")) {
                    placeTableInternal(id, game, worldId, worldKey, (int) Math.floor(x), (int) Math.floor(y - 0.5), (int) Math.floor(z), false, false);
                } else if (type.equals("chair")) {
                    placeChairInternal(id, game, worldId, worldKey, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), yaw, false);
                }
            }
        } catch (IOException | RuntimeException exception) {
            platform.logger().warning("Could not load persisted GameCraft furniture: " + exception.getMessage());
        }
    }

    private void savePersisted() {
        JsonArray arr = new JsonArray();
        for (Entry e : entries.values()) {
            if (e.temporary()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("id", e.id().toString());
            o.addProperty("type", e.type());
            o.addProperty("game", e.game());
            o.addProperty("world", e.worldKey());
            o.addProperty("x", e.x());
            o.addProperty("y", e.y());
            o.addProperty("z", e.z());
            o.addProperty("yaw", e.yaw());
            arr.add(o);
        }
        try {
            Files.createDirectories(persistenceFile.getParent());
            Path tmp = persistenceFile.resolveSibling(persistenceFile.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(arr), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, persistenceFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, persistenceFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            platform.logger().warning("Could not save GameCraft furniture: " + ex.getMessage());
        }
    }

    @Override
    public UUID placeChair(GameLocation location) {
        return placeChairForGame(null, location, 0f);
    }

    @Override
    public UUID placeGameChair(String gameId, GameLocation location) {
        return placeChairForGame(gameId, location, 0f);
    }

    public UUID placeChairForGame(String gameId, GameLocation location, float fallbackYaw) {
        if (location == null) throw new IllegalArgumentException("Location required");
        String worldKey = platform.worldKeyForId(location.worldId());
        if (worldKey == null) throw new IllegalArgumentException("Unknown world");
        String game = normalizeOptionalGame(gameId);
        int bx = (int) Math.floor(location.x());
        int by = (int) Math.floor(location.y());
        int bz = (int) Math.floor(location.z());
        float yaw = computeAutoChairYaw(location.worldId(), bx + 0.5, bz + 0.5, fallbackYaw);
        UUID id = UUID.randomUUID();
        placeChairInternal(id, game, location.worldId(), worldKey, bx, by, bz, yaw, true);
        return id;
    }

    @Override
    public UUID placeTable(GameLocation location, int width, int depth) {
        return placeGameTable("chess", location);
    }

    @Override
    public UUID placeGameTable(String gameId, GameLocation location) {
        String game = requireSupportedGame(gameId);
        if (location == null) throw new IllegalArgumentException("Location required");
        String worldKey = platform.worldKeyForId(location.worldId());
        if (worldKey == null) throw new IllegalArgumentException("Unknown world");
        int cx = (int) Math.floor(location.x());
        int cy = (int) Math.floor(location.y());
        int cz = (int) Math.floor(location.z());
        UUID id = UUID.randomUUID();
        placeTableInternal(id, game, location.worldId(), worldKey, cx, cy, cz, false, true);
        return id;
    }

    public GameTablePlacement findOrPlaceGameTableForMatch(String gameId, UUID hostId) {
        return findOrPlaceGameTableForMatch(gameId, hostId, List.of());
    }

    public GameTablePlacement findOrPlaceGameTableForMatch(String gameId, UUID hostId,
                                                           java.util.Collection<GameLocation> activeSessionOrigins) {
        String game = requireSupportedGame(gameId);
        ModPlatform.PlayerPos pos = platform.playerPosition(hostId);
        if (pos == null) throw new IllegalStateException("Host player is offline");

        Entry nearest = entries.values().stream()
                .filter(e -> e.type().equals("table") && e.game().equals(game) && e.worldId().equals(pos.worldId()))
                .filter(e -> Math.hypot(e.x() - pos.x(), e.z() - pos.z()) <= 16.0 && Math.abs(e.y() - pos.y()) <= 6.0)
                .filter(e -> !isOccupied(e, activeSessionOrigins))
                .min(Comparator.comparingDouble(e -> Math.hypot(e.x() - pos.x(), e.z() - pos.z())))
                .orElse(null);
        if (nearest != null) {
            return new GameTablePlacement(nearest.id(),
                    new GameLocation(nearest.worldId(), nearest.x(), nearest.y(), nearest.z()), false);
        }

        double rad = Math.toRadians(pos.yaw());
        int baseCx = (int) Math.floor(pos.x() - Math.sin(rad) * 4.5);
        int cy = (int) Math.floor(pos.y());
        int baseCz = (int) Math.floor(pos.z() + Math.cos(rad) * 4.5);
        int[][] offsets = {{0, 0}, {4, 0}, {-4, 0}, {0, 4}, {0, -4}, {4, 4}, {-4, -4}, {4, -4}, {-4, 4}};
        int chosenCx = baseCx;
        int chosenCz = baseCz;
        for (int[] off : offsets) {
            if (!overlapsFurniture(pos.worldId(), baseCx + off[0], cy, baseCz + off[1])) {
                chosenCx = baseCx + off[0];
                chosenCz = baseCz + off[1];
                break;
            }
        }
        UUID id = UUID.randomUUID();
        Entry created = placeTableInternal(id, game, pos.worldId(), pos.worldKey(), chosenCx, cy, chosenCz, true, false);
        return new GameTablePlacement(id, new GameLocation(created.worldId(), created.x(), created.y(), created.z()), true);
    }

    private boolean isOccupied(Entry table, java.util.Collection<GameLocation> activeOrigins) {
        if (activeOrigins == null || activeOrigins.isEmpty()) return false;
        for (GameLocation loc : activeOrigins) {
            if (loc != null && table.worldId().equals(loc.worldId())
                    && Math.hypot(table.x() - loc.x(), table.z() - loc.z()) < 2.0
                    && Math.abs(table.y() - loc.y()) < 2.0) {
                return true;
            }
        }
        return false;
    }

    private boolean overlapsFurniture(UUID worldId, int cx, int cy, int cz) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (blockIndex.containsKey(blockKey(worldId, cx + dx, cy, cz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private Entry placeTableInternal(UUID id, String game, UUID worldId, String worldKey,
                                     int cx, int cy, int cz, boolean temporary, boolean save) {
        if (overlapsFurniture(worldId, cx, cy, cz)) {
            throw new IllegalArgumentException("Another GameCraft table or chair already occupies that space.");
        }
        List<BlockRecord> blocks = new ArrayList<>(9);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int bx = cx + dx;
                int bz = cz + dz;
                String prev = platform.placeFurnitureBlock(worldId, bx, cy, bz, "table_slab");
                blocks.add(new BlockRecord(bx, cy, bz, prev));
                blockIndex.put(blockKey(worldId, bx, cy, bz), id);
            }
        }
        Entry entry = new Entry(id, "table", game, worldId, worldKey,
                cx + 0.5, cy + 1.0, cz + 0.5, 0f, 3.0f, 3.0f, temporary, null, List.copyOf(blocks));
        entries.put(id, entry);
        if (save) savePersisted();
        syncAll();
        return entry;
    }

    private Entry placeChairInternal(UUID id, String game, UUID worldId, String worldKey,
                                     int bx, int by, int bz, float yaw, boolean save) {
        if (blockIndex.containsKey(blockKey(worldId, bx, by, bz))) {
            throw new IllegalArgumentException("Another GameCraft table or chair already occupies that block.");
        }
        String prev = platform.placeFurnitureBlock(worldId, bx, by, bz, "chair_barrier");
        UUID seatMarker = platform.spawnSeatMarker(worldId, bx + 0.5, by + 0.48, bz + 0.5, yaw);
        BlockRecord rec = new BlockRecord(bx, by, bz, prev);
        blockIndex.put(blockKey(worldId, bx, by, bz), id);
        Entry entry = new Entry(id, "chair", game, worldId, worldKey,
                bx, by, bz, yaw, 1.0f, 1.0f, false, seatMarker, List.of(rec));
        entries.put(id, entry);
        if (save) savePersisted();
        syncAll();
        return entry;
    }

    public UUID furnitureAt(UUID worldId, int x, int y, int z) {
        return blockIndex.get(blockKey(worldId, x, y, z));
    }

    public String furnitureTypeAt(UUID worldId, int x, int y, int z) {
        UUID id = furnitureAt(worldId, x, y, z);
        Entry e = id == null ? null : entries.get(id);
        return e == null ? null : e.type();
    }

    @Override
    public boolean sit(UUID playerId, UUID furnitureId) {
        Entry entry = furnitureId == null ? null : entries.get(furnitureId);
        if (entry == null || !entry.type().equals("chair") || entry.seatEntityId() == null) return false;
        return platform.sitPlayerOnMarker(playerId, entry.worldId(), entry.seatEntityId());
    }

    public boolean sitNearest(UUID playerId) {
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos == null) return false;
        Entry nearest = entries.values().stream()
                .filter(e -> e.type().equals("chair") && e.worldId().equals(pos.worldId()))
                .filter(e -> Math.hypot(e.x() + 0.5 - pos.x(), e.z() + 0.5 - pos.z()) <= 4.0 && Math.abs(e.y() - pos.y()) <= 2.5)
                .min(Comparator.comparingDouble(e -> Math.hypot(e.x() + 0.5 - pos.x(), e.z() + 0.5 - pos.z())))
                .orElse(null);
        return nearest != null && sit(playerId, nearest.id());
    }

    @Override
    public boolean stand(UUID playerId) {
        if (playerId == null) return false;
        platform.standPlayer(playerId);
        return true;
    }

    @Override
    public boolean remove(UUID furnitureId) {
        Entry entry = furnitureId == null ? null : entries.remove(furnitureId);
        if (entry == null) return false;
        for (BlockRecord b : entry.blocks()) {
            blockIndex.remove(blockKey(entry.worldId(), b.x(), b.y(), b.z()), furnitureId);
            platform.restoreBlock(entry.worldId(), b.x(), b.y(), b.z(), entry.temporary() ? b.previousBlockId() : null);
        }
        if (entry.seatEntityId() != null) {
            platform.removeEntity(entry.worldId(), entry.seatEntityId());
        }
        if (!entry.temporary()) savePersisted();
        syncAll();
        return true;
    }

    public void sync(UUID playerId) {
        if (playerId == null || !platform.isOnline(playerId)) return;
        platform.sendFurniturePacket(playerId, buildSnapshotJson());
    }

    public void syncAll() {
        String json = buildSnapshotJson();
        for (UUID playerId : platform.onlinePlayerIds()) {
            platform.sendFurniturePacket(playerId, json);
        }
    }

    public String buildSnapshotJson() {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "snapshot");
        JsonArray items = new JsonArray();
        for (Entry e : entries.values()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", e.id().toString());
            item.addProperty("type", e.type());
            item.addProperty("game", e.game());
            item.addProperty("model", e.type().equals("table") ? tableModelFor(e.game()) : chairModelFor(e.game()));
            item.addProperty("world", e.worldKey());
            item.addProperty("x", e.x());
            item.addProperty("y", e.y());
            item.addProperty("z", e.z());
            item.addProperty("yaw", e.yaw());
            item.addProperty("width", e.width());
            item.addProperty("depth", e.depth());
            items.add(item);
        }
        packet.add("items", items);
        return packet.toString();
    }

    private float computeAutoChairYaw(UUID worldId, double cx, double cz, float fallbackYaw) {
        Entry table = entries.values().stream()
                .filter(e -> e.type().equals("table") && e.worldId().equals(worldId))
                .filter(e -> Math.hypot(e.x() - cx, e.z() - cz) <= 4.5)
                .min(Comparator.comparingDouble(e -> Math.hypot(e.x() - cx, e.z() - cz)))
                .orElse(null);
        if (table == null) return Math.round(fallbackYaw / 90f) * 90f;
        double dx = table.x() - cx;
        double dz = table.z() - cz;
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx > 0 ? -90f : 90f;
        }
        return dz > 0 ? 0f : 180f;
    }

    /** Accepts all official GameCraft games AND any valid 3rd-party module ID. */
    public static String requireSupportedGame(String gameId) {
        if (gameId == null || gameId.isBlank()) {
            throw new IllegalArgumentException("A game ID is required (e.g. chess, blackjack, or a loaded 3rd-party game ID).");
        }
        String norm = gameId.trim().toLowerCase(Locale.ROOT);
        if (!GAME_ID_PATTERN.matcher(norm).matches()) {
            throw new IllegalArgumentException("Invalid game ID '" + gameId + "'. Expected lowercase letters, digits, or hyphens.");
        }
        return norm;
    }

    public static String tableModelFor(String gameId) {
        if (gameId == null) return "table-generic";
        String norm = gameId.toLowerCase(Locale.ROOT);
        return SUPPORTED_GAMES.contains(norm) ? "table-" + norm : "table-generic";
    }

    public static String chairModelFor(String gameId) {
        if (gameId == null || gameId.isBlank()) return "chair-generic";
        String norm = gameId.toLowerCase(Locale.ROOT);
        return SUPPORTED_GAMES.contains(norm) ? "chair-" + norm : "chair-generic";
    }

    public static String normalizeOptionalGame(String gameId) {
        if (gameId == null || gameId.isBlank()) return "";
        return requireSupportedGame(gameId);
    }

    private static String blockKey(UUID worldId, int x, int y, int z) {
        return worldId + ":" + x + ":" + y + ":" + z;
    }

    @Override
    public void close() {
        for (Entry e : new ArrayList<>(entries.values())) {
            if (e.temporary()) {
                remove(e.id());
            } else if (e.seatEntityId() != null) {
                platform.removeEntity(e.worldId(), e.seatEntityId());
            }
        }
        entries.clear();
        blockIndex.clear();
    }
}
