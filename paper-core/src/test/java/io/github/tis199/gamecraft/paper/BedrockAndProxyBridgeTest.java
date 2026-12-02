package io.github.tis199.gamecraft.paper;

import com.google.gson.JsonObject;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.paper.integration.BedrockBridge;
import io.github.tis199.gamecraft.paper.proxy.ProxyMessagingService;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BedrockAndProxyBridgeTest {
    private static final Path BEDROCK_ROOT = Path.of("..").toAbsolutePath().normalize()
            .resolve("resource-packs/src/main/packs/bedrock-compiled");

    @Test
    void floodgateXuidDetectionRecognizesZeroMsbUuidsOnly() {
        assertTrue(BedrockBridge.isFloodgateXuidUuid(new UUID(0L, 0x000901F123456789L)));
        assertFalse(BedrockBridge.isFloodgateXuidUuid(UUID.randomUUID()));
        assertFalse(BedrockBridge.isFloodgateXuidUuid(null));
    }

    @Test
    void bedrockPlayableOptionsFilterTelemetryAndFormatCleanSummaries() {
        List<MenuOption> options = List.of(
                new MenuOption("status", "Board Status", List.of(
                        "Turn: White",
                        "Seat 1 • You (Red) • $1500 • GO [#0]",
                        "Owned: 1=0 3=1",
                        "Seat 2 pieces: 4,-4 5,-4",
                        "Clues r1: 5..3.....")),
                new MenuOption("selected:e2", "Selected e2", List.of()),
                new MenuOption("move:e2e4", "Raw move", List.of()),
                new MenuOption("destination:e4", "Move to e4", List.of()),
                new MenuOption("cancel", "Cancel selection", List.of())
        );

        assertTrue(BedrockBridge.playableOptions(options, false).isEmpty());
        List<MenuOption> active = BedrockBridge.playableOptions(options, true);
        assertEquals(List.of("destination:e4", "cancel"), active.stream().map(MenuOption::id).toList());

        String summary = BedrockBridge.formatBoardSummary("monopoly", "Monopoly Match", options.get(0), true, active.size());
        assertTrue(summary.contains("YOUR TURN"));
        assertTrue(summary.contains("Turn: White"));
        assertTrue(summary.contains("You (Red) • $1500 • GO"));
        assertFalse(summary.contains("Seat 1 •"), "Generic 'Seat 1' prefix should be cleaned for Bedrock forms");
        assertFalse(summary.contains("[#0]"), "Internal square index tag should be stripped");
        assertFalse(summary.contains("Owned:"), "Internal ownership telemetry must be hidden");
        assertFalse(summary.contains("Seat 2 pieces:"), "Internal hex coordinates must be hidden");
        assertFalse(summary.contains("Clues r1"), "Internal renderer telemetry lines must be hidden on Bedrock forms");
    }

    @Test
    void everyBedrockOptionIconResolvesToAnExistingMcpackPngIncludingBlackjackAndThirdParty() {
        List<String> games = List.of("chess", "ludo", "chinese-checkers", "checkers",
                "monopoly", "uno", "solitaire", "sudoku", "blackjack", "custom-3p-game");
        List<String> sampleActionIds = List.of(
                "roll", "uno", "pass", "draw", "buy", "skip", "end", "cancel",
                "hit", "stand", "double", "split", "deal", "insurance", "surrender",
                "bet:10", "bet:25", "bet:50", "bet:100", "bet:250",
                "wild:red", "wild:yellow", "wild:green", "wild:blue",
                "promote:q", "promote:r", "promote:b", "promote:n",
                "destination:e4", "square:e2", "v9", "play:0", "custom-action"
        );
        for (String game : games) {
            for (String actionId : sampleActionIds) {
                for (boolean blackSide : new boolean[]{false, true}) {
                    String relPath = BedrockBridge.iconPathForOption(game, new MenuOption(actionId, actionId, List.of()), blackSide);
                    assertTrue(Files.isRegularFile(BEDROCK_ROOT.resolve(relPath)),
                            "Missing Bedrock form button icon for " + game + "/" + actionId + ": " + relPath);
                }
            }
        }
    }

    @Test
    void proxyMessagingPacketCodecRoundTripsWithOptionalHmacAndRejectsInvalidPayloads() {
        JsonObject original = new JsonObject();
        original.addProperty("protocol", ProxyMessagingService.PROTOCOL);
        original.addProperty("kind", "cross_invite");
        original.addProperty("hostName", "Alice");
        original.addProperty("gameId", "blackjack");

        byte[] bytes = ProxyMessagingService.encodePacket(original);
        assertNotNull(bytes);
        JsonObject decoded = ProxyMessagingService.decodePacket(bytes);
        assertNotNull(decoded);
        assertEquals("cross_invite", decoded.get("kind").getAsString());
        assertEquals("blackjack", decoded.get("gameId").getAsString());

        byte[] signed = ProxyMessagingService.encodePacket(original, "super-secret-key");
        assertNotNull(signed);
        assertNull(ProxyMessagingService.decodePacket(signed, "wrong-secret"));
        JsonObject verified = ProxyMessagingService.decodePacket(signed, "super-secret-key");
        assertNotNull(verified);
        assertEquals("Alice", verified.get("hostName").getAsString());

        assertNull(ProxyMessagingService.decodePacket(null));
        assertNull(ProxyMessagingService.decodePacket(new byte[0]));
        assertNull(ProxyMessagingService.decodePacket(new byte[20_000]));
        assertNull(ProxyMessagingService.decodePacket(new byte[]{1, 2, 3}));
    }
}
