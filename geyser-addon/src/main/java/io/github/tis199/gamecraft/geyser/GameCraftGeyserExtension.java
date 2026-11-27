package io.github.tis199.gamecraft.geyser;

import org.geysermc.event.subscribe.Subscribe;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineCustomItemsEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostInitializeEvent;
import org.geysermc.geyser.api.extension.Extension;
import org.geysermc.geyser.api.item.custom.v2.CustomItemBedrockOptions;
import org.geysermc.geyser.api.item.custom.v2.CustomItemDefinition;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.geysermc.geyser.api.util.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * GeyserMC extension that automatically serves the bundled All-In-One GameCraft Bedrock .mcpack
 * and maps all 200 Paper DataComponents.ITEM_MODEL items to custom Bedrock icons.
 */
public final class GameCraftGeyserExtension implements Extension {
    private static final String BUNDLED_PACK = "packs/gamecraft-bedrock.mcpack";
    private int registeredItems;
    private boolean packLoaded;

    @Subscribe
    public void onDefineResourcePacks(GeyserDefineResourcePacksEvent event) {
        try {
            Files.createDirectories(dataFolder());
            Path target = dataFolder().resolve("gamecraft-bedrock.mcpack");
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(BUNDLED_PACK)) {
                if (in == null) {
                    logger().error("Bundled " + BUNDLED_PACK + " was not found inside gc-geyser-addon.jar!");
                    return;
                }
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            event.register(ResourcePack.create(PackCodec.path(target)));
            packLoaded = true;
        } catch (IOException | RuntimeException exception) {
            logger().error("Failed to extract or register GameCraft Bedrock resource pack", exception);
        }
    }

    @Subscribe
    public void onDefineCustomItems(GeyserDefineCustomItemsEvent event) {
        Identifier vanillaPaper = Identifier.of("minecraft", "paper");
        int count = 0;
        for (GameCraftGeyserModels.ModelSpec spec : GameCraftGeyserModels.all()) {
            Identifier bedrockId = Identifier.of("gamecraft", spec.bedrockSafeName());
            Identifier javaModel = Identifier.of("gamecraft", spec.javaModel());
            CustomItemDefinition definition = CustomItemDefinition.builder(bedrockId, javaModel)
                    .displayName(spec.displayName())
                    .bedrockOptions(CustomItemBedrockOptions.builder()
                            .icon(spec.iconKey())
                            .allowOffhand(true))
                    .build();
            event.register(vanillaPaper, definition);
            count++;
        }
        registeredItems = count;
    }

    @Subscribe
    public void onPostInitialize(GeyserPostInitializeEvent event) {
        logger().info("GameCraft Geyser extension enabled (bedrockPack=" + packLoaded
                + ", customItemModels=" + registeredItems
                + "; Floodgate/Bedrock uses 3D tables + Cumulus Forms with bundled Bedrock pack).");
    }
}
