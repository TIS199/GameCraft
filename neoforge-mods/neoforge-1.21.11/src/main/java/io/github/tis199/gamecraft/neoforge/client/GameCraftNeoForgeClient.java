package io.github.tis199.gamecraft.neoforge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.neoforge.client.model.FurnitureState;
import io.github.tis199.gamecraft.neoforge.client.model.GameSceneState;
import io.github.tis199.gamecraft.neoforge.client.render.GameBoardRenderer;
import io.github.tis199.gamecraft.neoforge.client.screen.GameCraftToast;
import io.github.tis199.gamecraft.neoforge.client.screen.UnoHandScreen;
import io.github.tis199.gamecraft.neoforge.protocol.ClientPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-only 3D tabletop, furniture, UNO hand screen, and open-toast handler for NeoForge 1.21.11.
 * Compatible with Paper, Fabric, and NeoForge GameCraft servers via protocol v1.
 */
public final class GameCraftNeoForgeClient {
    public static final int PROTOCOL = 1;
    private static final int MAX_HELLO_ATTEMPTS = 15;
    private static final int HELLO_RETRY_TICKS = 20;

    private static final Map<UUID, GameSceneState> SCENES = new ConcurrentHashMap<>();
    private static volatile Map<UUID, FurnitureState> furnitureMap = Map.of();
    private static volatile boolean helloAcked;
    private static int helloCooldownTicks;
    private static int helloAttempts;

    private GameCraftNeoForgeClient() { }

    public static void registerClientEvents() {
        NeoForge.EVENT_BUS.addListener(GameCraftNeoForgeClient::onLoggingIn);
        NeoForge.EVENT_BUS.addListener(GameCraftNeoForgeClient::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(GameCraftNeoForgeClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(GameCraftNeoForgeClient::onSubmitGeometry);
        NeoForge.EVENT_BUS.addListener(GameCraftNeoForgeClient::onRightClickBlock);
    }

    private static void resetHandshake() {
        helloAcked = false;
        helloCooldownTicks = 0;
        helloAttempts = 0;
    }

    private static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        GameBoardRenderer.clearAll();
        SCENES.clear();
        furnitureMap = Map.of();
        resetHandshake();
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        GameBoardRenderer.clearAll();
        SCENES.clear();
        furnitureMap = Map.of();
        resetHandshake();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (helloAcked || helloAttempts >= MAX_HELLO_ATTEMPTS) return;
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn == null || !conn.hasChannel(ClientPayload.ID)) return;
        if (helloCooldownTicks > 0) {
            helloCooldownTicks--;
            return;
        }
        helloAttempts++;
        helloCooldownTicks = HELLO_RETRY_TICKS;
        sendHello();
    }

    private static void onSubmitGeometry(RenderLevelStageEvent.AfterEntities event) {
        GameBoardRenderer.render(event);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) return;
        Minecraft client = Minecraft.getInstance();
        if (client.screen != null || isHoldingGameControl(event.getEntity())) return;
        double hx = event.getHitVec().getLocation().x;
        double hy = event.getHitVec().getLocation().y;
        double hz = event.getHitVec().getLocation().z;
        GameSceneState scene = nearestScene(event.getLevel().dimension().identifier().toString(), hx, hy, hz);
        if (scene == null) return;
        if (GameBoardRenderer.click(scene, hx, hz)) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private static boolean isHoldingGameControl(Player player) {
        if (player == null) return false;
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        String raw = data.copyTag().toString();
        return raw.contains("gc_ctrl") || raw.contains("game-control");
    }

    private static GameSceneState nearestScene(String world, double x, double y, double z) {
        return SCENES.values().stream()
                .filter(scene -> scene.world().equals(world))
                .filter(scene -> Math.abs(y - scene.y()) <= 1.25)
                .filter(scene -> Math.abs(x - scene.x()) <= GameBoardRenderer.halfWidth(scene.game()) + 0.15
                        && Math.abs(z - scene.z()) <= GameBoardRenderer.halfDepth(scene.game()) + 0.15)
                .min(Comparator.comparingDouble(scene -> squared(x - scene.x(), z - scene.z())))
                .orElse(null);
    }

    private static double squared(double x, double z) { return x * x + z * z; }

    public static GameSceneState scene(UUID id) { return SCENES.get(id); }

    public static Collection<GameSceneState> scenes() { return List.copyOf(SCENES.values()); }

    public static Collection<FurnitureState> furniture() { return furnitureMap.values(); }

    public static void sendAction(GameSceneState scene, String choice) {
        JsonObject packet = base("action");
        packet.addProperty("session", scene.sessionId().toString());
        packet.addProperty("actionType", scene.actionType());
        packet.addProperty("choice", choice);
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != null && conn.hasChannel(ClientPayload.ID)) {
            ClientPacketDistributor.sendToServer(new ClientPayload(packet.toString()));
        }
    }

    public static void requestHand(GameSceneState scene) {
        JsonObject packet = base("open_hand");
        packet.addProperty("session", scene.sessionId().toString());
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != null && conn.hasChannel(ClientPayload.ID)) {
            ClientPacketDistributor.sendToServer(new ClientPayload(packet.toString()));
        }
    }

    private static void sendHello() {
        try {
            ClientPacketDistributor.sendToServer(new ClientPayload(base("hello").toString()));
        } catch (RuntimeException ignored) { }
    }

    private static JsonObject base(String kind) {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", kind);
        return packet;
    }

    public static void acceptScene(String json) {
        Minecraft client = Minecraft.getInstance();
        try {
            JsonObject packet = JsonParser.parseString(json).getAsJsonObject();
            if (packet.get("protocol").getAsInt() != PROTOCOL) return;
            switch (packet.get("kind").getAsString()) {
                case "scene" -> {
                    helloAcked = true;
                    GameSceneState scene = GameSceneState.parse(json);
                    SCENES.put(scene.sessionId(), scene);
                }
                case "clear" -> {
                    UUID sessionId = UUID.fromString(packet.get("session").getAsString());
                    SCENES.remove(sessionId);
                    client.execute(() -> GameBoardRenderer.clearSession(sessionId));
                }
                case "hello_ack" -> helloAcked = true;
                case "open_hand" -> {
                    helloAcked = true;
                    GameSceneState scene = GameSceneState.parse(json);
                    SCENES.put(scene.sessionId(), scene);
                    client.execute(() -> client.setScreenAndShow(new UnoHandScreen(scene)));
                }
                case "toast" -> {
                    String icon = packet.has("icon") ? packet.get("icon").getAsString() : "gamecraft-control";
                    String title = packet.has("title") ? packet.get("title").getAsString() : "GameCraft";
                    String subtitle = packet.has("subtitle") ? packet.get("subtitle").getAsString() : "";
                    int accent = packet.has("accent") ? packet.get("accent").getAsInt() : 0xFFFFD43B;
                    client.execute(() -> client.getToastManager().addToast(new GameCraftToast(icon, title, subtitle, accent)));
                }
                default -> { }
            }
        } catch (RuntimeException ignored) { }
    }

    public static void acceptFurniture(String json) {
        try {
            JsonObject packet = JsonParser.parseString(json).getAsJsonObject();
            if (packet.get("protocol").getAsInt() != PROTOCOL
                    || !packet.get("kind").getAsString().equals("snapshot")) return;
            Map<UUID, FurnitureState> updated = new ConcurrentHashMap<>();
            var items = packet.getAsJsonArray("items");
            for (int i = 0; i < items.size(); i++) {
                FurnitureState furniture = FurnitureState.parse(items.get(i).getAsJsonObject());
                updated.put(furniture.id(), furniture);
            }
            furnitureMap = Map.copyOf(updated);
        } catch (RuntimeException ignored) { }
    }
}
