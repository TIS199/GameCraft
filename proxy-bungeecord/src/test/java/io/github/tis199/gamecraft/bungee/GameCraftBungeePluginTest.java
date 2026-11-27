package io.github.tis199.gamecraft.bungee;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class GameCraftBungeePluginTest {
    @Test
    void bungeeChannelAndPacketCodecMatchPaperProtocol() {
        assertEquals("gamecraft:proxy", GameCraftBungeePlugin.CHANNEL);

        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", GameCraftBungeePlugin.PROTOCOL);
        packet.addProperty("kind", "network_state");
        packet.addProperty("totalActiveGames", 7);

        byte[] encoded = GameCraftBungeePlugin.encodePacket(packet);
        assertNotNull(encoded);
        JsonObject decoded = GameCraftBungeePlugin.decodePacket(encoded);
        assertNotNull(decoded);
        assertEquals(7, decoded.get("totalActiveGames").getAsInt());

        assertNull(GameCraftBungeePlugin.decodePacket(null));
        assertNull(GameCraftBungeePlugin.decodePacket(new byte[0]));
        assertNull(GameCraftBungeePlugin.decodePacket(new byte[17_000]));
    }
}
