package io.github.tis199.gamecraft.paper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcePackAndBoundsTest {
    private static final int EXPECTED_MODELS = 217;
    private static final Path REPO_ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final Path PACK_ROOT = REPO_ROOT.resolve("resource-packs/src/main/packs/java-modern/assets/gamecraft");
    private static final Path BEDROCK_ROOT = REPO_ROOT.resolve("resource-packs/src/main/packs/bedrock-compiled");
    private static final Path GEYSER_MAPPINGS = REPO_ROOT.resolve("resource-packs/src/main/packs/geyser-mappings/gamecraft-mappings.json");
    private static final double INNER_BORDER_M = 1.3125;

    @Test
    void everyGeneratedItemModelAndTextureIsValidSquareAndSyncedToAllClientMods() throws IOException {
        Set<String> items;
        Set<String> models;
        try (var s = Files.list(PACK_ROOT.resolve("items"))) {
            items = s.filter(p -> p.toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString().replace(".json", ""))
                    .collect(Collectors.toSet());
        }
        try (var s = Files.list(PACK_ROOT.resolve("models/item"))) {
            models = s.filter(p -> p.toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString().replace(".json", ""))
                    .collect(Collectors.toSet());
        }
        assertEquals(EXPECTED_MODELS, items.size(), "Expected " + EXPECTED_MODELS + " modern item definitions");
        assertEquals(items, models, "Every item definition must have a matching model JSON");

        try (var pngs = Files.list(PACK_ROOT.resolve("textures/item"))) {
            for (Path png : pngs.filter(p -> p.toString().endsWith(".png")).toList()) {
                BufferedImage img = ImageIO.read(png.toFile());
                assertNotNull(img, "Unreadable PNG: " + png);
                assertEquals(img.getWidth(), img.getHeight(),
                        "All Minecraft atlas textures must be 1:1 square to prevent broken-aspect missing textures: " + png);
            }
        }

        for (String target : List.of("fabric-1.21.11", "fabric-26.1.2", "fabric-26.2", "fabric-26.3")) {
            Path modItems = REPO_ROOT.resolve("client-mods/" + target + "/src/main/resources/assets/gamecraft/items");
            try (var s = Files.list(modItems)) {
                long count = s.filter(p -> p.toString().endsWith(".json")).count();
                assertEquals(items.size(), count, "Fabric mod " + target + " must bundle all item definitions");
            }
        }
        for (String target : List.of("neoforge-1.21.11", "neoforge-26.1.2", "neoforge-26.2", "neoforge-26.3")) {
            Path modItems = REPO_ROOT.resolve("neoforge-mods/" + target + "/src/main/resources/assets/gamecraft/items");
            try (var s = Files.list(modItems)) {
                long count = s.filter(p -> p.toString().endsWith(".json")).count();
                assertEquals(items.size(), count, "NeoForge mod " + target + " must bundle all item definitions");
            }
        }
    }

    @Test
    void flagsRhea2DAndCustomIconsFontsAreGeneratedValidAndSyncedToAllMods() throws IOException {
        Path flagsFont = PACK_ROOT.resolve("font/flags.json");
        Path board2dFont = PACK_ROOT.resolve("font/board2d.json");
        Path iconsFont = PACK_ROOT.resolve("font/icons.json");
        assertTrue(Files.isRegularFile(flagsFont), "Missing font/flags.json");
        assertTrue(Files.isRegularFile(board2dFont), "Missing font/board2d.json");
        assertTrue(Files.isRegularFile(iconsFont), "Missing font/icons.json");

        JsonArray flagProviders = JsonParser.parseString(Files.readString(flagsFont))
                .getAsJsonObject().getAsJsonArray("providers");
        assertTrue(flagProviders.size() >= 249, "Expected at least 249 Twemoji flag + Earth providers");

        JsonArray boardProviders = JsonParser.parseString(Files.readString(board2dFont))
                .getAsJsonObject().getAsJsonArray("providers");
        assertTrue(boardProviders.size() >= 17, "Expected spacing + 16 Rhea 2D board sprite sheets (incl. Blackjack)");
        for (JsonElement el : boardProviders) {
            JsonObject p = el.getAsJsonObject();
            if ("bitmap".equals(p.get("type").getAsString())) {
                String rel = p.get("file").getAsString().replace("gamecraft:", "");
                Path png = PACK_ROOT.resolve("textures").resolve(rel);
                assertTrue(Files.isRegularFile(png), "Missing 2D font texture: " + png);
            }
        }

        JsonArray iconProviders = JsonParser.parseString(Files.readString(iconsFont))
                .getAsJsonObject().getAsJsonArray("providers");
        assertEquals(64, iconProviders.size(), "Expected 64 custom pixel-art emoji icon providers in icons.json");
        for (JsonElement el : iconProviders) {
            JsonObject p = el.getAsJsonObject();
            assertEquals("bitmap", p.get("type").getAsString());
            String rel = p.get("file").getAsString().replace("gamecraft:", "");
            Path png = PACK_ROOT.resolve("textures").resolve(rel);
            assertTrue(Files.isRegularFile(png), "Missing custom emoji icon PNG: " + png);
            BufferedImage img = ImageIO.read(png.toFile());
            assertNotNull(img, "Unreadable custom emoji icon PNG: " + png);
            assertEquals(img.getWidth(), img.getHeight(), "Custom emoji icon PNG must be square: " + png);
        }

        for (String target : List.of("fabric-1.21.11", "fabric-26.1.2", "fabric-26.2", "fabric-26.3")) {
            Path modFontDir = REPO_ROOT.resolve("client-mods/" + target + "/src/main/resources/assets/gamecraft/font");
            assertTrue(Files.isRegularFile(modFontDir.resolve("flags.json")), "Missing flags.json in " + target);
            assertTrue(Files.isRegularFile(modFontDir.resolve("board2d.json")), "Missing board2d.json in " + target);
            assertTrue(Files.isRegularFile(modFontDir.resolve("icons.json")), "Missing icons.json in " + target);
        }
        for (String target : List.of("neoforge-1.21.11", "neoforge-26.1.2", "neoforge-26.2", "neoforge-26.3")) {
            Path modFontDir = REPO_ROOT.resolve("neoforge-mods/" + target + "/src/main/resources/assets/gamecraft/font");
            assertTrue(Files.isRegularFile(modFontDir.resolve("flags.json")), "Missing flags.json in " + target);
            assertTrue(Files.isRegularFile(modFontDir.resolve("board2d.json")), "Missing board2d.json in " + target);
            assertTrue(Files.isRegularFile(modFontDir.resolve("icons.json")), "Missing icons.json in " + target);
        }
    }

    @Test
    void bedrockPackAndGeyserV2MappingsCoverAll217ItemsWithValidSquareIcons() throws IOException {
        Path manifestPath = BEDROCK_ROOT.resolve("manifest.json");
        assertTrue(Files.isRegularFile(manifestPath), "Missing Bedrock manifest.json");
        JsonObject manifest = JsonParser.parseString(Files.readString(manifestPath)).getAsJsonObject();
        assertEquals(2, manifest.get("format_version").getAsInt());

        BufferedImage packIcon = ImageIO.read(BEDROCK_ROOT.resolve("pack_icon.png").toFile());
        assertNotNull(packIcon, "Missing or unreadable Bedrock pack_icon.png");
        assertEquals(packIcon.getWidth(), packIcon.getHeight(), "Bedrock pack_icon.png must be square");

        JsonObject itemTexture = JsonParser.parseString(
                Files.readString(BEDROCK_ROOT.resolve("textures/item_texture.json"))).getAsJsonObject();
        JsonObject textureData = itemTexture.getAsJsonObject("texture_data");
        assertEquals(EXPECTED_MODELS, textureData.size(), "Bedrock item_texture.json must define all " + EXPECTED_MODELS + " custom icons");
        for (Map.Entry<String, JsonElement> entry : textureData.entrySet()) {
            String rel = entry.getValue().getAsJsonObject().get("textures").getAsString() + ".png";
            Path iconFile = BEDROCK_ROOT.resolve(rel);
            assertTrue(Files.isRegularFile(iconFile), "Missing Bedrock icon PNG for " + entry.getKey() + ": " + iconFile);
            BufferedImage iconImg = ImageIO.read(iconFile.toFile());
            assertNotNull(iconImg, "Unreadable Bedrock icon PNG: " + iconFile);
            assertEquals(iconImg.getWidth(), iconImg.getHeight(), "Bedrock icon must be 1:1 square: " + iconFile);
        }

        assertTrue(Files.isRegularFile(GEYSER_MAPPINGS), "Missing Geyser v2 mappings JSON");
        JsonObject mappings = JsonParser.parseString(Files.readString(GEYSER_MAPPINGS)).getAsJsonObject();
        assertEquals(2, mappings.get("format_version").getAsInt());
        JsonArray paperMappings = mappings.getAsJsonObject("items").getAsJsonArray("minecraft:paper");
        assertEquals(EXPECTED_MODELS, paperMappings.size(), "Geyser v2 mappings must register all " + EXPECTED_MODELS + " items");
        Set<String> mappedIdentifiers = new HashSet<>();
        for (JsonElement element : paperMappings) {
            JsonObject def = element.getAsJsonObject();
            assertEquals("definition", def.get("type").getAsString());
            mappedIdentifiers.add(def.get("bedrock_identifier").getAsString());
            JsonObject bedrockOpts = def.getAsJsonObject("bedrock_options");
            assertNotNull(bedrockOpts, "Missing bedrock_options in Geyser v2 definition");
            String iconKey = bedrockOpts.get("icon").getAsString();
            assertTrue(textureData.has(iconKey),
                    "Geyser mapping icon missing from Bedrock item_texture.json: " + iconKey);
        }
        assertEquals(EXPECTED_MODELS, mappedIdentifiers.size(), "Every Geyser v2 bedrock_identifier must be unique");
    }

    @Test
    void allNineGamesStayStrictlyInsideTheTableWoodenBorderInWorstCaseLayouts() throws IOException {
        Map<String, double[]> halfExtents = loadModelHalfExtents();

        // 1. Chess: 8x8 squares + worst-case pawn promotion tray at z = +1.17
        assertInside("chess-board", 3.5 * 0.26, 3.5 * 0.26, 0.25, 0.25, halfExtents.get("chess-selected-marker"));
        assertInside("chess-promo-pad", 2.0 * 0.28, 1.17, 0.23, 0.23, halfExtents.get("chess-selected-marker"));
        assertInside("chess-promo-cancel", 2.0 * 0.28, 1.17, 0.24, 0.24, halfExtents.get("action-cancel"));

        // 2. Checkers: 8x8 squares at cell = 0.28
        assertInside("checkers-corner", 3.5 * 0.28, 3.5 * 0.28, 0.26, 0.26, halfExtents.get("chess-selected-marker"));

        // 3. Chinese Checkers: all 6 outer star tips at radius 8 with HEX_SPACING = 0.095
        int[][] tips = {{8, -4}, {4, 4}, {-4, 8}, {-8, 4}, {-4, -4}, {4, -8}};
        for (int[] tip : tips) {
            double x = 0.095 * (Math.sqrt(3.0) * tip[0] + Math.sqrt(3.0) / 2.0 * tip[1]);
            double z = 0.095 * 1.5 * tip[1];
            assertInside("chinese-tip-" + tip[0] + "," + tip[1], x, z, 0.15, 0.15, halfExtents.get("chess-selected-marker"));
        }

        // 4. Ludo: 15x15 cross board [-1.20 .. +1.20], outer corner cell (0,6) & yard pads
        assertInside("ludo-outer-track", -1.20 + 0.5 * 0.16, -1.20 + 6.5 * 0.16, 0.19, 0.19, halfExtents.get("chess-selected-marker"));
        assertInside("ludo-yard", -1.20 + 1.9 * 0.16, -1.20 + 1.9 * 0.16, 0.19, 0.19, halfExtents.get("chess-selected-marker"));

        // 5. Monopoly: corner square (+1.06, +1.06) with max 6-player seat offset (+0.045, +0.045)
        assertInside("monopoly-corner-token", 1.06 + 0.045, 1.06 + 0.045, 0.16, 0.16, halfExtents.get("monopoly-token-red"));

        // 6. UNO: 12-card fan at z = +0.78, x = +-0.92 + glow
        assertInside("uno-hand-outer", 0.92, 0.78, 0.35, 0.35, halfExtents.get("uno-card-0"));
        assertInside("uno-hand-glow", 0.92, 0.78, 0.25, 0.34, halfExtents.get("chess-selected-marker"));
        assertInside("uno-button", 0.82, -0.22, 0.34, 0.34, halfExtents.get("uno-call"));

        // 7. Solitaire: top row at z = -0.96, 19-card worst-case tableau stack reaching z = +1.00
        assertInside("solitaire-top-stock", -3 * 0.34, -0.96, 0.36, 0.36, halfExtents.get("solitaire-deck"));
        assertInside("solitaire-bottom-card", 3 * 0.34, 1.00, 0.35, 0.35, halfExtents.get("solitaire-card-0"));
        assertInside("solitaire-bottom-target", 3 * 0.34, 1.02, 0.19, 0.19, halfExtents.get("chess-move-marker"));

        // 8. Sudoku: top-left cell (-0.99 + 0.11, -1.16 + 0.11) and south digit tray at z = +1.05
        assertInside("sudoku-top-cell", -0.99 + 0.11, -1.16 + 0.11, 0.21, 0.21, halfExtents.get("chess-selected-marker"));
        assertInside("sudoku-south-tray", -0.99 + 9.5 * 0.198, 1.05, 0.19, 0.19, halfExtents.get("action-cancel"));

        // 9. Blackjack: shoe, dealer cards, player cards, chips & action buttons
        assertInside("blackjack-shoe", -0.82, -0.78, 0.34, 0.34, halfExtents.get("blackjack-shoe"));
        assertInside("blackjack-chip", 0.80, 0.86, 0.28, 0.28, halfExtents.get("blackjack-chip-250"));
        assertInside("blackjack-action", 0.84, 0.86, 0.30, 0.30, halfExtents.get("action-hit"));
    }

    private static void assertInside(String label, double cx, double cz, double scaleX, double scaleZ, double[] modelHalf) {
        assertNotNull(modelHalf, "Missing model bounds for " + label);
        double maxX = Math.abs(cx) + scaleX * modelHalf[0];
        double maxZ = Math.abs(cz) + scaleZ * modelHalf[1];
        assertTrue(maxX <= INNER_BORDER_M,
                label + " X edge (" + maxX + "m) exceeds inner table border (" + INNER_BORDER_M + "m)");
        assertTrue(maxZ <= INNER_BORDER_M,
                label + " Z edge (" + maxZ + "m) exceeds inner table border (" + INNER_BORDER_M + "m)");
    }

    private static Map<String, double[]> loadModelHalfExtents() throws IOException {
        Map<String, double[]> result = new HashMap<>();
        try (var files = Files.list(PACK_ROOT.resolve("models/item"))) {
            for (Path path : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String name = path.getFileName().toString().replace(".json", "");
                JsonObject json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                JsonArray elements = json.getAsJsonArray("elements");
                assertFalse(elements == null || elements.isEmpty(), "Model has no elements: " + name);
                double maxHalfX = 0.0;
                double maxHalfZ = 0.0;
                for (JsonElement el : elements) {
                    JsonObject obj = el.getAsJsonObject();
                    JsonArray from = obj.getAsJsonArray("from");
                    JsonArray to = obj.getAsJsonArray("to");
                    maxHalfX = Math.max(maxHalfX, Math.max(Math.abs(from.get(0).getAsDouble() - 8.0), Math.abs(to.get(0).getAsDouble() - 8.0)) / 16.0);
                    maxHalfZ = Math.max(maxHalfZ, Math.max(Math.abs(from.get(2).getAsDouble() - 8.0), Math.abs(to.get(2).getAsDouble() - 8.0)) / 16.0);
                }
                result.put(name, new double[]{maxHalfX, maxHalfZ});
            }
        }
        return result;
    }
}
