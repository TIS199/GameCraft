package io.github.tis199.gamecraft.paper;

import io.github.tis199.gamecraft.paper.integration.BStatsMetricsService;
import io.github.tis199.gamecraft.paper.integration.DiscordSrvHook;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntegrationsUnitTest {

    @Test
    void discordSrvHookFormatsDurationSummaryAndEscapesMarkdown() {
        assertEquals("45s", DiscordSrvHook.formatDuration(45));
        assertEquals("2m 15s", DiscordSrvHook.formatDuration(135));
        assertEquals("0s", DiscordSrvHook.formatDuration(-5));

        String summary = DiscordSrvHook.formatMatchSummaryText(
                "Chess", "🇧🇩 **Alice**", "🇧🇩 Alice vs 🇺🇸 Bob", true, "3m 10s", 1042, 5);
        assertTrue(summary.contains("Chess"));
        assertTrue(summary.contains("Alice"));
        assertTrue(summary.contains("PvP"));
        assertTrue(summary.contains("1042 ELO"));
        assertTrue(summary.contains("🔥5"));

        String escaped = DiscordSrvHook.escapeMarkdown("@everyone ||~spoiler~|| @here");
        assertFalse(escaped.contains("@everyone"));
        assertFalse(escaped.contains("@here"));
        assertTrue(escaped.contains("\\|"));
        assertTrue(escaped.contains("\\~"));
    }

    @Test
    void paperPluginMetadataDeclaresModernOptionalIntegrationsAndPermissions() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("paper-plugin.yml")) {
            assertNotNull(in, "paper-plugin.yml must be present on test classpath");
            String yml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            for (String dep : new String[]{
                    "PlaceholderAPI", "LuckPerms", "ViaVersion", "ViaBackwards", "ViaRewind",
                    "Multiverse-Core", "DiscordSRV", "WorldGuard", "VentureChat", "BetterChat",
                    "floodgate", "Geyser-Spigot"
            }) {
                assertTrue(yml.contains(dep + ":"), "paper-plugin.yml missing optional dependency: " + dep);
            }
            for (String perm : new String[]{
                    "gamecraft.use", "gamecraft.play.*", "gamecraft.mode.switch",
                    "gamecraft.flag.change", "gamecraft.chat.toggle", "gamecraft.leaderboard",
                    "gamecraft.bypass.world", "gamecraft.bypass.cooldown", "gamecraft.bypass.commands",
                    "gamecraft.admin"
            }) {
                assertTrue(yml.contains(perm + ":"), "paper-plugin.yml missing permission node: " + perm);
            }
        }
    }

    @Test
    void defaultPaperConfigHasV4ThirdPartyDisabledByDefaultAndCustomEmojiTextures() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(in, "config.yml must be present on test classpath");
            String yml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(yml.contains("config-version: 4"));
            assertTrue(yml.contains("third-party:"));
            assertTrue(yml.contains("enabled: false"), "3rd-party modules must default to false");
            assertTrue(yml.contains("custom-emoji-textures: true"));
            assertTrue(yml.contains("secret: \"\""));
            assertTrue(yml.contains("worlds:"));
            assertTrue(yml.contains("behavior:"));
            assertTrue(yml.contains("integrations:"));
        }
    }

    @Test
    void bStatsMetricsIdAndPieChartClassifiersMatchAllowlists() {
        assertEquals(35705, BStatsMetricsService.BSTATS_PLUGIN_ID);
        assertEquals("Chess", BStatsMetricsService.canonicalGameLabel("chess"));
        assertEquals("Chinese Checkers", BStatsMetricsService.canonicalGameLabel("chinese-checkers"));
        assertEquals("UNO", BStatsMetricsService.canonicalGameLabel("uno"));
        assertEquals("Blackjack", BStatsMetricsService.canonicalGameLabel("blackjack"));
        assertEquals("Other", BStatsMetricsService.canonicalGameLabel("custom-game"));

        assertEquals("Solo", BStatsMetricsService.classifyMatchType(1, false, 1));
        assertEquals("vs Computer", BStatsMetricsService.classifyMatchType(1, true, 4));
        assertEquals("Multiplayer (PvP)", BStatsMetricsService.classifyMatchType(2, false, 2));

        assertEquals("2D + 3D (Default 3D)", BStatsMetricsService.classifyGameplayMode(true, "3d"));
        assertEquals("2D + 3D (Default 2D)", BStatsMetricsService.classifyGameplayMode(true, "2d"));
        assertEquals("3D Only", BStatsMetricsService.classifyGameplayMode(false, "3d"));

        assertEquals("Velocity", BStatsMetricsService.classifyProxyType("velocity"));
        assertEquals("BungeeCord", BStatsMetricsService.classifyProxyType("bungeecord"));
        assertEquals("Standalone", BStatsMetricsService.classifyProxyType("none"));

        assertEquals("Manifest XML", BStatsMetricsService.classifyResourcePackSource(true, "manifest"));
        assertEquals("Self-Hosted", BStatsMetricsService.classifyResourcePackSource(true, "self-hosted"));
        assertEquals("Custom URL", BStatsMetricsService.classifyResourcePackSource(true, "custom"));
        assertEquals("Disabled", BStatsMetricsService.classifyResourcePackSource(false, "manifest"));
    }
}
