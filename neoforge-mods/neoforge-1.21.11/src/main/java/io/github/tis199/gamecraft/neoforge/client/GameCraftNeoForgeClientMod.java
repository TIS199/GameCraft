package io.github.tis199.gamecraft.neoforge.client;

import io.github.tis199.gamecraft.neoforge.GameCraftNeoForgeMod;
import io.github.tis199.gamecraft.neoforge.protocol.FurniturePayload;
import io.github.tis199.gamecraft.neoforge.protocol.ScenePayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

/**
 * Strictly client-only NeoForge entrypoint for GameCraft.
 * Isolated via {@code dist = Dist.CLIENT} so dedicated NeoForge servers never load client classes.
 */
@Mod(value = GameCraftNeoForgeMod.MOD_ID, dist = Dist.CLIENT)
public final class GameCraftNeoForgeClientMod {
    public GameCraftNeoForgeClientMod(IEventBus modBus) {
        modBus.addListener(this::registerClientPayloads);
        GameCraftNeoForgeClient.registerClientEvents();
    }

    private void registerClientPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(ScenePayload.ID, (payload, context) ->
                context.enqueueWork(() -> GameCraftNeoForgeClient.acceptScene(payload.json())));
        event.register(FurniturePayload.ID, (payload, context) ->
                context.enqueueWork(() -> GameCraftNeoForgeClient.acceptFurniture(payload.json())));
    }
}
