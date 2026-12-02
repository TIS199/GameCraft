package io.github.tis199.gamecraft.velocity;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class GameCraftVelocityPluginTest {
    @Test
    void velocityChannelAndPacketCodecMatchPaperProtocol() {
        assertEquals("gamecraft:proxy", GameCraftVelocityPlugin.CHANNEL.getId());

        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", GameCraftVelocityPlugin.PROTOCOL);
        packet.addProperty("kind", "heartbeat");
        packet.addProperty("activeGames", 4);

        byte[] encoded = GameCraftVelocityPlugin.encodePacket(packet);
        assertNotNull(encoded);
        JsonObject decoded = GameCraftVelocityPlugin.decodePacket(encoded);
        assertNotNull(decoded);
        assertEquals(4, decoded.get("activeGames").getAsInt());

        byte[] signed = GameCraftVelocityPlugin.encodePacket(packet, "network-secret");
        assertNotNull(signed);
        assertNull(GameCraftVelocityPlugin.decodePacket(signed, "bad-secret"));
        JsonObject verified = GameCraftVelocityPlugin.decodePacket(signed, "network-secret");
        assertNotNull(verified);
        assertEquals(4, verified.get("activeGames").getAsInt());

        assertNull(GameCraftVelocityPlugin.decodePacket(null));
        assertNull(GameCraftVelocityPlugin.decodePacket(new byte[0]));
        assertNull(GameCraftVelocityPlugin.decodePacket(new byte[17_000]));
    }
}
