package io.github.tis199.gamecraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.client.model.FurnitureState;
import io.github.tis199.gamecraft.client.model.GameSceneState;
import io.github.tis199.gamecraft.client.protocol.ClientPayload;
import io.github.tis199.gamecraft.client.protocol.FurniturePayload;
import io.github.tis199.gamecraft.client.protocol.ScenePayload;
import io.github.tis199.gamecraft.client.render.GameBoardRenderer;
import io.github.tis199.gamecraft.client.screen.GameCraftToast;
import io.github.tis199.gamecraft.client.screen.UnoHandScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class GameCraftClient implements ClientModInitializer {
    public static final int PROTOCOL = 1;
    private static final int MAX_HELLO_ATTEMPTS = 15;
    private static final int HELLO_RETRY_TICKS = 20;

    private static final Map<UUID, GameSceneState> SCENES = new ConcurrentHashMap<>();
    private static volatile Map<UUID, FurnitureState> furnitureMap = Map.of();
    private static volatile boolean helloAcked;
    private static int helloCooldownTicks;
    private static int helloAttempts;

    private static void resetHandshake() {
        helloAcked = false;
        helloCooldownTicks = 0;
        helloAttempts = 0;
    }

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(ScenePayload.ID, (payload, context) ->
                accept(payload.json(), context.client()));
        ClientPlayNetworking.registerGlobalReceiver(FurniturePayload.ID, (payload, context) ->
                acceptFurniture(payload.json()));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            GameBoardRenderer.clearAll();
            SCENES.clear();
            furnitureMap = Map.of();
            resetHandshake();
            sendHello(sender);
        });
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(ClientPayload.ID.id()) && !helloAcked) {
                sendHello(sender);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            GameBoardRenderer.clearAll();
            SCENES.clear();
            furnitureMap = Map.of();
            resetHandshake();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (helloAcked || helloAttempts >= MAX_HELLO_ATTEMPTS || client.getNetworkHandler() == null) return;
            if (!ClientPlayNetworking.canSend(ClientPayload.ID)) return;
            if (helloCooldownTicks > 0) {
                helloCooldownTicks--;
                return;
            }
            helloAttempts++;
            helloCooldownTicks = HELLO_RETRY_TICKS;
            try {
                ClientPlayNetworking.send(new ClientPayload(base("hello").toString()));
            } catch (RuntimeException ignored) { }
        });

        WorldRenderEvents.BEFORE_ENTITIES.register(GameBoardRenderer::render);

        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!world.isClient() || hand != net.minecraft.util.Hand.MAIN_HAND) return ActionResult.PASS;
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.currentScreen != null || isHoldingGameControl(player)) return ActionResult.PASS;
            double hx = hit.getPos().x;
            double hy = hit.getPos().y;
            double hz = hit.getPos().z;
            GameSceneState scene = nearestScene(world.getRegistryKey().getValue().toString(), hx, hy, hz);
            if (scene == null) return ActionResult.PASS;
            return GameBoardRenderer.click(scene, hx, hz) ? ActionResult.SUCCESS : ActionResult.PASS;
        });
    }

    private static boolean isHoldingGameControl(PlayerEntity player) {
        if (player == null) return false;
        ItemStack stack = player.getMainHandStack();
        if (stack.isEmpty()) return false;
        NbtComponent data = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (data == null) return false;
        String raw = data.copyNbt().toString();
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
        if (!ClientPlayNetworking.canSend(ClientPayload.ID)) return;
        JsonObject packet = base("action");
        packet.addProperty("session", scene.sessionId().toString());
        packet.addProperty("actionType", scene.actionType());
        packet.addProperty("choice", choice);
        ClientPlayNetworking.send(new ClientPayload(packet.toString()));
    }

    public static void requestHand(GameSceneState scene) {
        if (!ClientPlayNetworking.canSend(ClientPayload.ID)) return;
        JsonObject packet = base("open_hand");
        packet.addProperty("session", scene.sessionId().toString());
        ClientPlayNetworking.send(new ClientPayload(packet.toString()));
    }

    private static void sendHello(PacketSender sender) {
        if (!ClientPlayNetworking.canSend(ClientPayload.ID)) return;
        JsonObject packet = base("hello");
        sender.sendPacket(new ClientPayload(packet.toString()));
    }

    private static JsonObject base(String kind) {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", kind);
        return packet;
    }

    private static void accept(String json, MinecraftClient client) {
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
                    client.execute(() -> client.setScreen(new UnoHandScreen(scene)));
                }
                case "toast" -> {
                    String icon = packet.has("icon") ? packet.get("icon").getAsString() : "gamecraft-control";
                    String title = packet.has("title") ? packet.get("title").getAsString() : "GameCraft";
                    String subtitle = packet.has("subtitle") ? packet.get("subtitle").getAsString() : "";
                    int accent = packet.has("accent") ? packet.get("accent").getAsInt() : 0xFFFFD43B;
                    client.execute(() -> client.getToastManager().add(new GameCraftToast(icon, title, subtitle, accent)));
                }
                default -> { }
            }
        } catch (RuntimeException ignored) {
            // A malformed or mismatched protocol packet must never interrupt world rendering.
        }
    }

    private static void acceptFurniture(String json) {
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
        } catch (RuntimeException ignored) {
            // Ignore malformed furniture updates so they cannot break client rendering.
        }
    }
}
