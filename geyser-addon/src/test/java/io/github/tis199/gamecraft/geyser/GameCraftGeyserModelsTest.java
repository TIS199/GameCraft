package io.github.tis199.gamecraft.geyser;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameCraftGeyserModelsTest {
    private static final Path REPO_ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final Path JAVA_ITEMS = REPO_ROOT.resolve("resource-packs/src/main/packs/java-modern/assets/gamecraft/items");
    private static final Path BEDROCK_ITEMS = REPO_ROOT.resolve("resource-packs/src/main/packs/bedrock-compiled/textures/items");

    @Test
    void geyserCatalogMatchesEveryJavaItemAndBedrockIconTexture() {
        List<GameCraftGeyserModels.ModelSpec> specs = GameCraftGeyserModels.all();
        assertEquals(221, specs.size(), "Expected 221 custom item definitions for Geyser");

        Set<Integer> cmds = new HashSet<>();
        Set<String> bedrockNames = new HashSet<>();
        for (GameCraftGeyserModels.ModelSpec spec : specs) {
            assertTrue(cmds.add(spec.customModelData()), "Duplicate CustomModelData: " + spec.customModelData());
            assertTrue(bedrockNames.add(spec.bedrockSafeName()), "Duplicate Bedrock identifier: " + spec.bedrockSafeName());
            assertTrue(spec.bedrockSafeName().matches("[a-z0-9_]+"),
                    "Invalid Bedrock identifier characters: " + spec.bedrockSafeName());
            assertFalse(spec.displayName().isBlank(), "Blank display name for " + spec.javaModel());

            Path javaDef = JAVA_ITEMS.resolve(spec.javaModel() + ".json");
            assertTrue(Files.isRegularFile(javaDef), "Missing Java item definition for " + spec.javaModel());

            Path bedrockPng = BEDROCK_ITEMS.resolve(spec.iconKey() + ".png");
            assertTrue(Files.isRegularFile(bedrockPng), "Missing Bedrock icon PNG for " + spec.iconKey());
        }
    }
}
