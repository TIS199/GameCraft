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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * GeyserMC extension that automatically serves the bundled All-In-One GameCraft Bedrock .mcpack,
 * maps all 217 Paper DataComponents.ITEM_MODEL items to custom Bedrock icons, and optionally loads
 * 3rd-party Bedrock packs &amp; mappings dropped into {@code extensions/gamecraft/third-party/}.
 */
public final class GameCraftGeyserExtension implements Extension {
    private static final String BUNDLED_PACK = "packs/gamecraft-bedrock.mcpack";
    private volatile int registeredItems;
    private volatile int thirdPartyPacks;
    private volatile boolean packLoaded;

    @Subscribe
    public void onDefineResourcePacks(GeyserDefineResourcePacksEvent event) {
        try {
            Files.createDirectories(dataFolder());
            Path target = dataFolder().resolve("gamecraft-bedrock.mcpack");
            Path tmp = dataFolder().resolve("gamecraft-bedrock.mcpack.tmp");
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(BUNDLED_PACK)) {
                if (in == null) {
                    logger().error("Bundled " + BUNDLED_PACK + " was not found inside gc-geyser-addon.jar!");
                    return;
                }
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            event.register(ResourcePack.create(PackCodec.path(target)));
            packLoaded = true;

            Path tpDir = dataFolder().resolve("third-party");
            if (Files.isDirectory(tpDir)) {
                int extraPacks = 0;
                try (Stream<Path> stream = Files.list(tpDir)) {
                    for (Path file : stream.filter(Files::isRegularFile).toList()) {
                        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (name.endsWith(".mcpack") || name.endsWith(".zip")) {
                            event.register(ResourcePack.create(PackCodec.path(file)));
                            extraPacks++;
                        }
                    }
                }
                thirdPartyPacks = extraPacks;
            }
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

        // Optional 3rd-party custom item definitions: extensions/gamecraft/third-party/*.properties
        // Line format: <java-model-id>=<bedrock_icon_key>|<Display Name>
        Path tpDir = dataFolder().resolve("third-party");
        if (Files.isDirectory(tpDir)) {
            try (Stream<Path> stream = Files.list(tpDir)) {
                for (Path file : stream.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".properties"))
                        .toList()) {
                    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                        String trimmed = line.trim();
                        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                        int eq = trimmed.indexOf('=');
                        if (eq <= 0 || eq + 1 >= trimmed.length()) continue;
                        String javaModelName = trimmed.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                        String rhs = trimmed.substring(eq + 1).trim();
                        String[] parts = rhs.split("\\|", 2);
                        String iconKey = parts[0].trim();
                        String displayName = parts.length > 1 && !parts[1].isBlank() ? parts[1].trim() : javaModelName;
                        String safeName = javaModelName.replaceAll("[^a-z0-9_]", "_");
                        if (safeName.isEmpty() || iconKey.isEmpty()) continue;
                        try {
                            CustomItemDefinition def = CustomItemDefinition.builder(
                                            Identifier.of("gamecraft", safeName),
                                            Identifier.of("gamecraft", javaModelName))
                                    .displayName(displayName)
                                    .bedrockOptions(CustomItemBedrockOptions.builder()
                                            .icon(iconKey)
                                            .allowOffhand(true))
                                    .build();
                            event.register(vanillaPaper, def);
                            count++;
                        } catch (RuntimeException ignored) { }
                    }
                }
            } catch (IOException ex) {
                logger().warning("Could not read 3rd-party Geyser item mappings: " + ex.getMessage());
            }
        }
        registeredItems = count;
    }

    @Subscribe
    public void onPostInitialize(GeyserPostInitializeEvent event) {
        logger().info("GameCraft Geyser extension enabled (bedrockPack=" + packLoaded
                + ", customItemModels=" + registeredItems
                + (thirdPartyPacks > 0 ? ", thirdPartyPacks=" + thirdPartyPacks : "")
                + "; Floodgate/Bedrock uses 3D tables + Cumulus Forms with bundled Bedrock pack).");
    }
}
