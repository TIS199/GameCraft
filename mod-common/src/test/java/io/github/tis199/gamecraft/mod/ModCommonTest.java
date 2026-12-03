package io.github.tis199.gamecraft.mod;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.board2d.Board2DPage;
import io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine;
import io.github.tis199.gamecraft.mod.compat.ModLuckPermsBridge;
import io.github.tis199.gamecraft.mod.compat.ViaProtocolSupport;
import io.github.tis199.gamecraft.mod.compat.WorldPolicyRules;
import io.github.tis199.gamecraft.mod.config.ModConfig;
import io.github.tis199.gamecraft.mod.config.YamlModuleConfiguration;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.mod.manifest.ManifestData;
import io.github.tis199.gamecraft.mod.manifest.ManifestService;
import io.github.tis199.gamecraft.mod.stats.ModDatabaseStore;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.mod.text.GameCraftIcons;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModCommonTest {
    private static final Executor DIRECT = Runnable::run;

    @Test
    void miniMessageParserHandlesHexColorsGradientsFontsBoldAndEscapes() {
        String msg = "<gradient:#FFB703:#FB8500><bold>GC</bold></gradient> <#51CF66>You</#51CF66> \\<raw\\>";
        assertEquals("GC You <raw\\>", MiniMessageParser.plainText(msg));
        assertEquals("Line1\nLine2\nLine3", MiniMessageParser.plainText("Line1<newline>Line2<br>Line3"));

        List<MiniMessageParser.Span> spans = MiniMessageParser.parse(
                "<bold><#51CF66>You</#51CF66></bold> <font:gamecraft:flags>\uE6FF</font> <gray>rolled 6</gray>");
        assertTrue(spans.stream().anyMatch(s -> s.text().equals("You") && s.rgb() == 0x51CF66 && s.bold()));
        assertTrue(spans.stream().anyMatch(s -> s.text().equals("\uE6FF") && "gamecraft:flags".equals(s.font())));
        assertTrue(spans.stream().anyMatch(s -> s.text().equals("rolled 6") && s.rgb() == 0xAAAAAA && s.font() == null));

        // Surrogate-pair emoji must stay intact as a single code point inside <gradient>
        List<MiniMessageParser.Span> gradSpans = MiniMessageParser.parse("<gradient:#FF0000:#0000FF>\uD83C\uDFC6A</gradient>");
        assertEquals(2, gradSpans.size());
        assertEquals("\uD83C\uDFC6", gradSpans.get(0).text());
        assertEquals(0xFF0000, gradSpans.get(0).rgb());
        assertEquals("A", gradSpans.get(1).text());
        assertEquals(0x0000FF, gradSpans.get(1).rgb());
    }

    @Test
    void modConfigAndYamlModuleConfigurationReadNestedKeys(@TempDir Path tempDir) throws IOException {
        ModConfig cfg = new ModConfig(tempDir);
        assertTrue(cfg.autoLoadAllModules());
        assertTrue(cfg.enable2DMode());
        assertEquals("3d", cfg.defaultModdedMode());
        assertTrue(cfg.flagsEnabled());
        assertTrue(cfg.autoMatchChatEnabled());
        assertEquals("manifest", cfg.resourcePackSource());
        assertTrue(cfg.bedrockRequireResourcePack());
        assertTrue(cfg.toastsEnabled());
        assertTrue(cfg.tablistEnabled());
        assertTrue(cfg.bossbarEnabled());
        assertTrue(cfg.customEmojiTexturesEnabled());
        assertFalse(cfg.thirdPartyEnabled(), "3rd-party modules must default to false");
        assertEquals("third-party", cfg.thirdPartyDirectory());

        cfg.setThirdPartyEnabled(true);
        assertTrue(cfg.thirdPartyEnabled());
        cfg.setThirdPartyAllowed("connect-four", true);
        assertTrue(cfg.thirdPartyAllowedIds().contains("connect-four"));
        cfg.setThirdPartyBlocked("bad-mod", true);
        assertTrue(cfg.thirdPartyBlockedIds().contains("bad-mod"));
        cfg.setThirdPartyBlocked("bad-mod", false);
        assertFalse(cfg.thirdPartyBlockedIds().contains("bad-mod"));

        cfg.setModuleEnabled("chess", false);
        assertTrue(cfg.disabledGames().contains("chess"));
        cfg.setModuleEnabled("chess", true);
        assertFalse(cfg.disabledGames().contains("chess"));
        assertTrue(cfg.enabledGames().contains("chess"));

        Path chessYml = tempDir.resolve("chess.yml");
        Files.writeString(chessYml, """
                engine:
                  path: engines/stockfish-16
                  max-threads: 4
                  difficulty:
                    hard:
                      move-time-ms: 3200
                """);
        YamlModuleConfiguration parsed = YamlModuleConfiguration.load(chessYml);
        assertEquals("engines/stockfish-16", parsed.getString("engine.path").orElseThrow());
        assertEquals(4, parsed.getInt("engine.max-threads", 2));
        assertEquals(3200, parsed.getInt("engine.difficulty.hard.move-time-ms", 1500));
    }

    @Test
    void countryCatalogMapsBetterChatPuaGlyphsAndResolvesNames() {
        assertTrue(CountryCatalog.all().size() >= 248);
        assertEquals("BD", CountryCatalog.resolve("Bangladesh").orElseThrow());
        assertEquals("US", CountryCatalog.resolve("us").orElseThrow());
        assertEquals(CountryCatalog.EARTH, CountryCatalog.resolve("earth").orElseThrow());
        assertEquals(Character.toString(0xE6FF), CountryCatalog.glyph(CountryCatalog.EARTH));
        assertEquals(Character.toString(0xE6FF), CountryCatalog.glyph("IL"));
        assertEquals(Character.toString(0xE6FE), CountryCatalog.glyph(CountryCatalog.UNKNOWN));
        // 'B' = 1, 'D' = 3 -> 0xE000 + 26 + 3 = 0xE01D
        assertEquals(Character.toString(0xE000 + 26 + 3), CountryCatalog.glyph("BD"));
        String badge = CountryCatalog.formatPlayerMini("BD", "TIS199", true);
        assertTrue(badge.contains("<font:gamecraft:flags>"));
        assertTrue(badge.contains("TIS199"));
        String emojiBadge = CountryCatalog.formatPlayerMini("BD", "TIS199", false);
        assertFalse(emojiBadge.contains("<font:"));
        assertTrue(emojiBadge.contains("TIS199"));
    }

    @Test
    void manifestServiceParsesRootManifestXmlAndComparesVersions() throws Exception {
        Path rootManifest = Path.of("..").resolve("manifest.xml").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(rootManifest), "Repository root manifest.xml must exist");
        String xml = Files.readString(rootManifest);
        ManifestData data = ManifestService.parseXml(xml);
        assertNotNull(data);
        assertFalse(data.latestCoreVersion().isBlank());
        assertEquals(10, data.modules().size(), "manifest.xml should list all 10 official game modules");
        assertTrue(data.modules().stream().anyMatch(m -> "roulette".equals(m.id())), "manifest.xml should list roulette");
        assertFalse(data.clientMods().isEmpty(), "manifest.xml should list client mods");
        assertTrue(data.clientMods().stream().allMatch(m -> m.url().contains("%2B")),
                "manifest.xml clientMod URLs should use GitHub Releases %2B encoding");
        assertNotNull(data.javaResourcePack());
        assertNotNull(data.bedrockResourcePack());
        assertTrue(ManifestService.compareVersions("0.2.0", "0.1.0-SNAPSHOT") > 0);
        assertTrue(ManifestService.compareVersions("0.1.0", "0.1.0-SNAPSHOT") > 0);
        assertEquals("https://raw.githubusercontent.com/TIS199/GameCraft/main/manifest.xml",
                ManifestService.normalizeUrl("https://github.com/TIS199/GameCraft/manifest.xml"));
    }

    @Test
    void modDatabaseStoreTracksFlagsEloStreaksAndLeaderboardsAcrossReload(@TempDir Path tempDir) {
        ModDatabaseStore db = new ModDatabaseStore(tempDir, DIRECT);
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        db.loadOrCreateProfile(alice, "Alice").toCompletableFuture().join();
        db.loadOrCreateProfile(bob, "Bob").toCompletableFuture().join();
        assertFalse(db.getCachedProfile(alice, "Alice").countryChosen());

        db.updateCountry(alice, "Alice", "BD").toCompletableFuture().join();
        db.updateCountry(bob, "Bob", "US").toCompletableFuture().join();
        db.updateRenderMode(alice, "Alice", ProfileStatsStore.RenderMode.MODE_2D).toCompletableFuture().join();

        assertTrue(db.getCachedProfile(alice, "Alice").countryChosen());
        assertEquals("BD", db.getCachedProfile(alice, "Alice").countryCode());
        assertEquals(ProfileStatsStore.RenderMode.MODE_2D, db.getCachedProfile(alice, "Alice").renderMode());

        // PvP match: Alice beats Bob in Chess
        db.recordMatch(new ProfileStatsStore.MatchOutcome(
                UUID.randomUUID(), "chess", true, alice, "Alice",
                List.of(alice, bob), List.of("Alice", "Bob"), 120L, System.currentTimeMillis()))
                .toCompletableFuture().join();
        // Computer match: Bob beats Computer in Ludo
        db.recordMatch(new ProfileStatsStore.MatchOutcome(
                UUID.randomUUID(), "ludo", false, bob, "Bob",
                List.of(bob), List.of("Bob"), 90L, System.currentTimeMillis()))
                .toCompletableFuture().join();

        List<ProfileStatsStore.PlayerGameStats> chessLb = db.loadLeaderboard("chess", ProfileStatsStore.LeaderboardSort.ELO, 10, 0)
                .toCompletableFuture().join();
        assertEquals(2, chessLb.size());
        assertEquals(alice, chessLb.get(0).playerId());
        assertEquals("BD", chessLb.get(0).countryCode());
        assertTrue(chessLb.get(0).eloRating() > 1000);
        assertTrue(chessLb.get(1).eloRating() < 1000);

        // Reload fresh store from disk to verify atomic persistence
        ModDatabaseStore reloaded = new ModDatabaseStore(tempDir, DIRECT);
        assertEquals("BD", reloaded.getCachedProfile(alice, "Alice").countryCode());
        assertEquals(ProfileStatsStore.RenderMode.MODE_2D, reloaded.getCachedProfile(alice, "Alice").renderMode());
        List<ProfileStatsStore.PlayerGameStats> overall = reloaded.loadLeaderboard("overall", ProfileStatsStore.LeaderboardSort.ELO, 10, 0)
                .toCompletableFuture().join();
        assertEquals(2, overall.size());
        assertEquals(alice, overall.get(0).playerId());
    }

    @Test
    void rhea2DBoardEngineRendersInteractiveBoardsForAllEightGames() {
        UUID sid = UUID.randomUUID();
        // 1. Chess
        Board2DPage chess = Rhea2DBoardEngine.render(sid, "chess", "White's Turn", List.of(
                new MenuOption("status", "White to move", List.of(
                        "|r n b q k b n r|",
                        "|p p p p p p p p|",
                        "|. . . . . . . .|",
                        "|. . . . . . . .|",
                        "|. . . . P . . .|",
                        "|. . . . . . . .|",
                        "|P P P P . P P P|",
                        "|R N B Q K B N R|"
                )),
                new MenuOption("square:e2", "White Pawn e2", List.of("Select piece")),
                new MenuOption("destination:e4", "Move to e4", List.of("Legal move")),
                new MenuOption("draw-offer", "Offer Draw", List.of("Offer a draw"))
        ), "move", true, true, "[BD] Alice vs [US] Bob");
        assertEquals(16, chess.boardRows().size());
        assertTrue(chess.boardRows().stream().flatMap(List::stream)
                .anyMatch(s -> "gamecraft:board2d".equals(s.fontKey()) && s.noShadow()));
        assertTrue(chess.boardRows().stream().flatMap(List::stream)
                .anyMatch(s -> ("/gc _choice " + sid + " move destination:e4").equals(s.clickCommand())));
        assertTrue(chess.actionButtons().stream().anyMatch(b -> "/gc mode 3d".equals(b.command())));
        assertTrue(chess.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " move draw-offer").equals(b.command())));

        // 2. Checkers
        Board2DPage checkers = Rhea2DBoardEngine.render(sid, "checkers", "Red's Turn", List.of(
                new MenuOption("status", "Checkers", List.of(
                        "| b . b . b . b . |",
                        "| . b . b . b . b |",
                        "| b . b . b . b . |",
                        "| . . . . . . . . |",
                        "| . . . . . . . . |",
                        "| . r . r . r . r |",
                        "| r . r . r . r . |",
                        "| . r . r . r . r |"
                )),
                new MenuOption("square:b3", "Red piece b3", List.of("Select")),
                new MenuOption("draw-offer", "Offer Draw", List.of("Offer a draw"))
        ), "move", true, false, "");
        assertEquals(16, checkers.boardRows().size());
        assertTrue(checkers.boardRows().stream().flatMap(List::stream)
                .anyMatch(s -> ("/gc _choice " + sid + " move square:b3").equals(s.clickCommand())));
        assertFalse(checkers.actionButtons().stream().anyMatch(b -> "/gc mode 3d".equals(b.command())));
        assertTrue(checkers.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " move draw-offer").equals(b.command())));

        // 3. Ludo (2-player base tokens sit in opposite quadrants: Red top-left, Yellow bottom-right)
        Board2DPage ludo = Rhea2DBoardEngine.render(sid, "ludo", "Roll Dice", List.of(
                new MenuOption("status", "Ludo", List.of(
                        "Dice: 6",
                        "> Red • Alice: base, base, base, base",
                        "Yellow • Bob: base, base, base, base"
                )),
                new MenuOption("roll", "Roll Die", List.of("Roll 1-6")),
                new MenuOption("token:0", "Token #1", List.of("Move out of base"))
        ), "turn", true, false, "");
        assertEquals(15, ludo.boardRows().size());
        assertEquals("/gc _choice " + sid + " turn roll", ludo.boardRows().get(7).get(7).clickCommand());
        assertEquals("/gc _choice " + sid + " turn token:0", ludo.boardRows().get(1).get(1).clickCommand());
        assertNull(ludo.boardRows().get(1).get(10).hoverMini());
        assertEquals("<white>Token #1</white>", ludo.boardRows().get(10).get(10).hoverMini());

        // 4. Chinese Checkers
        Board2DPage cc = Rhea2DBoardEngine.render(sid, "chinese-checkers", "Your Turn", List.of(
                new MenuOption("status", "Chinese Checkers", List.of("Seat 1 pieces: 0,4 0,5")),
                new MenuOption("piece:0,4", "Marble", List.of("Select")),
                new MenuOption("pass", "Pass Turn", List.of("No legal moves"))
        ), "move", true, false, "");
        assertEquals(17, cc.boardRows().size());
        assertTrue(cc.boardRows().stream().flatMap(List::stream)
                .anyMatch(s -> ("/gc _choice " + sid + " move piece:0,4").equals(s.clickCommand())));
        assertTrue(cc.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " move pass").equals(b.command())));

        // 5. Monopoly (bankrupt players omitted from board; bail button surfaced when jailed)
        Board2DPage mono = Rhea2DBoardEngine.render(sid, "monopoly", "Your Turn", List.of(
                new MenuOption("status", "Monopoly", List.of(
                        "Seat 1 • Alice • $1500 • GO [#0]",
                        "Seat 2 • Bob • BANKRUPT [#5]"
                )),
                new MenuOption("bail", "Pay $50 Bail", List.of("Leave jail")),
                new MenuOption("roll", "Roll Dice", List.of("Roll"))
        ), "turn", true, false, "");
        assertEquals(22, mono.boardRows().size());
        assertTrue(mono.boardRows().get(20).get(10).text().length() > 2, "Active seat #1 should render on GO [#0]");
        assertEquals(2, mono.boardRows().get(20).get(5).text().length(), "Bankrupt seat #2 must not render on [#5]");
        assertTrue(mono.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " turn bail").equals(b.command())));
        assertTrue(mono.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " turn roll").equals(b.command())));

        // 6. UNO (active turn exposes play/pass; waiting turn hides play: options and disables clicks)
        List<MenuOption> unoOptions = List.of(
                new MenuOption("status", "Top: RED 7 • Color: RED", List.of("Turn: Alice")),
                new MenuOption("play:0", "Play RED 5", List.of("Play RED 5")),
                new MenuOption("hand:1", "Hold BLUE 2", List.of("Not playable")),
                new MenuOption("pass", "Pass Turn", List.of("End turn")),
                new MenuOption("draw", "Draw Card", List.of("Draw 1"))
        );
        Board2DPage uno = Rhea2DBoardEngine.render(sid, "uno", "Your Turn", unoOptions, "play", true, false, "");
        assertFalse(uno.boardRows().isEmpty());
        assertTrue(uno.boardRows().stream().flatMap(List::stream)
                .anyMatch(s -> ("/gc _choice " + sid + " play play:0").equals(s.clickCommand())));
        assertTrue(uno.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " play pass").equals(b.command())));
        Board2DPage unoWait = Rhea2DBoardEngine.render(sid, "uno", "Opponent's Turn", unoOptions, "play", false, false, "");
        assertTrue(unoWait.boardRows().stream().flatMap(List::stream).allMatch(s -> s.clickCommand() == null));
        assertFalse(unoWait.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " play pass").equals(b.command())));

        // 7. Solitaire (tf:<col> targets only the matching suit foundation, not all four)
        Board2DPage sol = Rhea2DBoardEngine.render(sid, "solitaire", "Solitaire", List.of(
                new MenuOption("status", "Solitaire", List.of(
                        "Stock: 24",
                        "Waste: A♥",
                        "Foundations: empty, empty, empty, empty",
                        "Col 0: hidden=0 | A♣"
                )),
                new MenuOption("draw", "Draw", List.of("Draw stock")),
                new MenuOption("tf:0", "Move A♣ to Foundation", List.of("Move to Clubs foundation"))
        ), "move", true, false, "");
        assertFalse(sol.boardRows().isEmpty());
        long tfTargetsInTopStrip = sol.boardRows().get(0).stream()
                .filter(s -> ("/gc _choice " + sid + " move tf:0").equals(s.clickCommand()))
                .count();
        assertEquals(1L, tfTargetsInTopStrip, "tf:0 (A♣) must only bind to the Clubs foundation");

        // 8. Sudoku (locked clues are non-clickable; waiting turn disables all board cell clicks)
        List<MenuOption> sudOptions = List.of(
                new MenuOption("board", "Sudoku", List.of(
                        "Grid r0: 5 3 0 0 7 0 0 0 0",
                        "Clues r0: 110010000"
                )),
                new MenuOption("cell:0:2", "Cell (1,3)", List.of("Select cell"))
        );
        Board2DPage sud = Rhea2DBoardEngine.render(sid, "sudoku", "Sudoku", sudOptions, "move", true, false, "");
        assertEquals(18, sud.boardRows().size());
        assertNull(sud.boardRows().get(0).get(1).clickCommand(), "Locked clue cell (0,0) must not be clickable");
        assertEquals("/gc _choice " + sid + " move cell:0:2", sud.boardRows().get(0).get(3).clickCommand());
        Board2DPage sudWait = Rhea2DBoardEngine.render(sid, "sudoku", "Sudoku", sudOptions, "move", false, false, "");
        assertTrue(sudWait.boardRows().stream().flatMap(List::stream).allMatch(s -> s.clickCommand() == null));
    }

    @Test
    void worldPolicyRulesEnforceBlacklistWhitelistWildcardsAliasesAndPerGameOverrides() {
        var blacklist = new WorldPolicyRules.Config(
                false,
                List.of(),
                List.of("pvp_arena", "event_*", "DungeonAlias"),
                false,
                true,
                java.util.Map.of("monopoly", List.of("arcade_world", "lobby*"))
        );
        assertTrue(WorldPolicyRules.evaluate(blacklist, "world", "Survival", "NORMAL", "chess").allowed());
        assertFalse(WorldPolicyRules.evaluate(blacklist, "pvp_arena", "PvP", "NORMAL", "chess").allowed());
        assertFalse(WorldPolicyRules.evaluate(blacklist, "event_summer", "Summer", "NORMAL", "chess").allowed());
        assertFalse(WorldPolicyRules.evaluate(blacklist, "world_dungeon", "DungeonAlias", "NORMAL", "chess").allowed());
        assertFalse(WorldPolicyRules.evaluate(blacklist, "world_nether", "Nether", "NETHER", "chess").allowed());
        assertTrue(WorldPolicyRules.evaluate(blacklist, "world_the_end", "End", "THE_END", "chess").allowed());
        assertFalse(WorldPolicyRules.evaluate(blacklist, "world", "Survival", "NORMAL", "monopoly").allowed());
        assertTrue(WorldPolicyRules.evaluate(blacklist, "lobby_main", "Hub", "NORMAL", "monopoly").allowed());

        var whitelist = new WorldPolicyRules.Config(
                true,
                List.of("lobby", "minigames_*"),
                List.of(),
                true,
                false,
                java.util.Map.of()
        );
        assertTrue(WorldPolicyRules.evaluate(whitelist, "lobby", "MainLobby", "NORMAL", "uno").allowed());
        assertTrue(WorldPolicyRules.evaluate(whitelist, "minigames_2", "MG2", "NORMAL", "uno").allowed());
        assertFalse(WorldPolicyRules.evaluate(whitelist, "survival", "Survival", "NORMAL", "uno").allowed());
        assertFalse(WorldPolicyRules.evaluate(whitelist, "minigames_end", "EndMG", "THE_END", "uno").allowed());
    }

    @Test
    void viaProtocolSupportHandlesModernAndLegacyThresholds() {
        assertTrue(ViaProtocolSupport.supportsNativeDialogs(-1));
        assertEquals("Native", ViaProtocolSupport.describeProtocol(-1));

        // 1.21.11 (774) & 1.21.6 (771): full modern feature set
        assertTrue(ViaProtocolSupport.supportsNativeDialogs(774));
        assertTrue(ViaProtocolSupport.supportsNativeDialogs(771));
        assertTrue(ViaProtocolSupport.supportsItemModelComponent(771));
        assertTrue(ViaProtocolSupport.supportsHexAndCustomFonts(771));
        assertTrue(ViaProtocolSupport.supportsAdvancementToasts(771));
        assertEquals("1.21.11", ViaProtocolSupport.describeProtocol(774));

        // 1.21.5 (770): no native dialogs, but supports item_model & fonts & toasts
        assertFalse(ViaProtocolSupport.supportsNativeDialogs(770));
        assertTrue(ViaProtocolSupport.supportsItemModelComponent(770));
        assertTrue(ViaProtocolSupport.supportsHexAndCustomFonts(770));
        assertTrue(ViaProtocolSupport.supportsAdvancementToasts(770));

        // 1.20.4 (765): no item_model component
        assertFalse(ViaProtocolSupport.supportsItemModelComponent(765));
        assertTrue(ViaProtocolSupport.supportsHexAndCustomFonts(765));

        // 1.15.2 (578): no custom bitmap fonts / hex
        assertFalse(ViaProtocolSupport.supportsHexAndCustomFonts(578));
        assertTrue(ViaProtocolSupport.supportsAdvancementToasts(578));

        // 1.8.x (47, ViaRewind): no advancement toasts
        assertFalse(ViaProtocolSupport.supportsAdvancementToasts(47));
        assertEquals("1.8.x", ViaProtocolSupport.describeProtocol(47));
    }

    @Test
    void modConfigV3AndLuckPermsFallbackWorkWithoutOptionalMods(@TempDir Path tempDir) {
        ModConfig cfg = new ModConfig(tempDir);
        assertEquals("blacklist", cfg.worldsMode());
        assertTrue(cfg.allowNether());
        assertTrue(cfg.allowEnd());
        assertTrue(cfg.isWorldAllowed("minecraft:overworld"));
        assertTrue(cfg.luckPermsEnabled());
        assertTrue(cfg.viaVersionEnabled());
        assertEquals("chat-fallback", cfg.viaVersionLegacyMode());
        assertEquals(0, cfg.matchCooldownSeconds());

        assertTrue(ModLuckPermsBridge.hasPermission(UUID.randomUUID(), "gamecraft.use", true));
        assertFalse(ModLuckPermsBridge.hasPermission(UUID.randomUUID(), "gamecraft.admin", false));
    }

    @Test
    void matchTimerConfigPresetsParsingAndSerializationCoverAllGames() {
        MatchTimerConfig unlimited = MatchTimerConfig.unlimited();
        assertFalse(unlimited.isTimed());
        assertEquals(MatchTimerConfig.Mode.UNLIMITED, unlimited.mode());
        assertTrue(unlimited.toProperties().isEmpty());
        assertEquals(unlimited, MatchTimerConfig.fromProperties(java.util.Map.of(), "chess"));

        // Every game offers Unlimited first and Brigadier-word-safe preset IDs that round-trip cleanly
        List<String> games = List.of("chess", "checkers", "uno", "ludo", "chinese-checkers", "monopoly", "sudoku", "solitaire", "blackjack");
        for (String game : games) {
            List<MatchTimerConfig.Preset> presets = MatchTimerConfig.presetsForGame(game);
            assertFalse(presets.isEmpty(), "Missing presets for " + game);
            assertEquals("unlimited", presets.get(0).id(), "First preset must be unlimited for " + game);
            assertFalse(presets.get(0).config().isTimed());
            for (MatchTimerConfig.Preset preset : presets) {
                assertTrue(preset.id().matches("[a-z0-9-]+"),
                        "Preset ID must be Brigadier word()-safe without colons: " + preset.id());
                MatchTimerConfig reparsed = MatchTimerConfig.parseSpec(game, preset.id(), preset.config().timeoutBehavior());
                assertEquals(preset.config(), reparsed, "Preset parse mismatch for " + game + " / " + preset.id());
                MatchTimerConfig fromProps = MatchTimerConfig.fromProperties(preset.config().toProperties(), game);
                assertEquals(preset.config(), fromProps, "Property round-trip mismatch for " + game + " / " + preset.id());
            }
        }

        // Chess Fischer clock + increment notation & fractional/seconds variants
        MatchTimerConfig blitz = MatchTimerConfig.parseSpec("chess", "5+3", MatchTimerConfig.TimeoutBehavior.ELIMINATE);
        assertEquals(MatchTimerConfig.Mode.PLAYER_CLOCK, blitz.mode());
        assertEquals(300, blitz.initialSeconds());
        assertEquals(3, blitz.incrementSeconds());
        assertEquals("5+3", blitz.compactRuleLabel());

        MatchTimerConfig hyper = MatchTimerConfig.parseSpec("chess", "0.5+1", null);
        assertEquals(MatchTimerConfig.Mode.PLAYER_CLOCK, hyper.mode());
        assertEquals(30, hyper.initialSeconds());
        assertEquals(1, hyper.incrementSeconds());
        assertEquals(MatchTimerConfig.TimeoutBehavior.ELIMINATE, hyper.timeoutBehavior());

        MatchTimerConfig secClock = MatchTimerConfig.parseSpec("chess", "90s+2s", MatchTimerConfig.TimeoutBehavior.AUTO_MOVE);
        assertEquals(90, secClock.initialSeconds());
        assertEquals(2, secClock.incrementSeconds());
        assertEquals(MatchTimerConfig.TimeoutBehavior.AUTO_MOVE, secClock.timeoutBehavior());

        // Legacy colon preset IDs still parse cleanly
        MatchTimerConfig legacyClock = MatchTimerConfig.parseSpec("chess", "clock:180:2", null);
        assertEquals(180, legacyClock.initialSeconds());
        assertEquals(2, legacyClock.incrementSeconds());

        // Per-move timers, UNO default DRAW_CARD, and unsupported behavior normalization
        MatchTimerConfig unoDefault = MatchTimerConfig.parseSpec("uno", "30s", null);
        assertEquals(MatchTimerConfig.Mode.PER_MOVE, unoDefault.mode());
        assertEquals(30, unoDefault.moveSeconds());
        assertEquals(MatchTimerConfig.TimeoutBehavior.DRAW_CARD, unoDefault.timeoutBehavior());

        MatchTimerConfig unoOut = MatchTimerConfig.parseSpec("uno", "1m30s", MatchTimerConfig.TimeoutBehavior.ELIMINATE);
        assertEquals(90, unoOut.moveSeconds());
        assertEquals(MatchTimerConfig.TimeoutBehavior.ELIMINATE, unoOut.timeoutBehavior());

        // DRAW_CARD is unsupported in Chess -> normalizes to Chess default (ELIMINATE)
        MatchTimerConfig normalized = MatchTimerConfig.parseSpec("chess", "3+2", MatchTimerConfig.TimeoutBehavior.DRAW_CARD);
        assertEquals(MatchTimerConfig.TimeoutBehavior.ELIMINATE, normalized.timeoutBehavior());

        // Match limits for Sudoku & Solitaire
        MatchTimerConfig sudokuMatch = MatchTimerConfig.parseSpec("sudoku", "10m", null);
        assertEquals(MatchTimerConfig.Mode.MATCH_LIMIT, sudokuMatch.mode());
        assertEquals(600, sudokuMatch.initialSeconds());

        // Unlimited aliases & invalid specs
        for (String alias : List.of("unlimited", "off", "none", "0", "inf")) {
            assertFalse(MatchTimerConfig.parseSpec("uno", alias, null).isTimed());
        }
        assertThrows(IllegalArgumentException.class, () -> MatchTimerConfig.parseSpec("chess", "not-a-time", null));
        assertThrows(IllegalArgumentException.class, () -> MatchTimerConfig.parseSpec("uno", "2s", null));

        // Clock formatting
        assertEquals("0:00", MatchTimerConfig.formatClock(0));
        assertEquals("0:05", MatchTimerConfig.formatClock(4_200));
        assertEquals("5:00", MatchTimerConfig.formatClock(300_000));
        assertEquals("1:00:00", MatchTimerConfig.formatClock(3_600_000));
    }

    @Test
    void chessBoardFlips180DegreesForBlackPlayerIn2DTextAndSeatResolution() {
        UUID whiteId = UUID.randomUUID();
        UUID blackId = UUID.randomUUID();
        UUID spectatorId = UUID.randomUUID();

        // 1. GameSession.seatOf resolves both PvP order and vs-CPU human-seat-order="1"
        GameSession pvp = new GameSession() {
            @Override public UUID sessionId() { return UUID.randomUUID(); }
            @Override public String moduleId() { return "chess"; }
            @Override public List<UUID> players() { return List.of(whiteId, blackId); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "medium"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return false; }
            @Override public GameSessionState state() { return GameSessionState.IN_PROGRESS; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String message) { }
            @Override public void end(UUID winner) { }
        };
        assertEquals(0, pvp.seatOf(whiteId));
        assertEquals(1, pvp.seatOf(blackId));
        assertEquals(-1, pvp.seatOf(spectatorId));

        GameSession vsStockfishAsBlack = new GameSession() {
            @Override public UUID sessionId() { return UUID.randomUUID(); }
            @Override public String moduleId() { return "chess"; }
            @Override public List<UUID> players() { return List.of(blackId); }
            @Override public int totalPlayers() { return 2; }
            @Override public String difficulty() { return "hard"; }
            @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
            @Override public boolean isComputerOpponent() { return true; }
            @Override public java.util.Map<String, String> properties() { return java.util.Map.of("human-seat-order", "1"); }
            @Override public GameSessionState state() { return GameSessionState.IN_PROGRESS; }
            @Override public void sendAction(GameAction action) { }
            @Override public void broadcastMessage(String message) { }
            @Override public void end(UUID winner) { }
        };
        assertEquals(1, vsStockfishAsBlack.seatOf(blackId));

        // 2. 2D Rhea board rotates 180 degrees when flipped for Black
        UUID sid = UUID.randomUUID();
        List<String> lines = List.of(
                "8 | r n b q k b n r |",
                "7 | p p p p p p p p |",
                "6 | . . . . . . . . |",
                "5 | . . . . . . . . |",
                "4 | . . . . P . . . |",
                "3 | . . . . . . . . |",
                "2 | P P P P . P P P |",
                "1 | R N B Q K B N R |",
                "Files: a b c d e f g h • Click a piece, then a glowing destination.",
                "Clocks: White 5:00 • Black 5:00 (+3s)"
        );
        List<MenuOption> opts = List.of(
                new MenuOption("status", "Black • You (Black) to move", lines),
                new MenuOption("square:e7", "PAWN on e7", List.of("Select")),
                new MenuOption("destination:e5", "Legal move to e5", List.of("Move")),
                new MenuOption("promote:q", "Promote to Queen", List.of()),
                new MenuOption("promote:r", "Promote to Rook", List.of()),
                new MenuOption("promote:b", "Promote to Bishop", List.of()),
                new MenuOption("promote:n", "Promote to Knight", List.of())
        );

        Board2DPage whiteView = Rhea2DBoardEngine.render(sid, "chess", "Black to move", opts, "chess", true, false, "", false);
        Board2DPage blackView = Rhea2DBoardEngine.render(sid, "chess", "Black to move", opts, "chess", true, false, "", true);

        // Row 0 has a leading 8px spacer at col 0, so top-left square is col 1
        assertTrue(whiteView.boardRows().get(0).get(1).hoverMini().contains("A8"));
        assertTrue(whiteView.boardRows().get(0).get(1).hoverMini().contains("Black Rook"));
        assertTrue(blackView.boardRows().get(0).get(1).hoverMini().contains("H1"));
        assertTrue(blackView.boardRows().get(0).get(1).hoverMini().contains("White Rook"));

        // Bottom-right square (row 14, col 7) is H1 for White and A8 for Black (both light squares)
        assertTrue(whiteView.boardRows().get(14).get(7).hoverMini().contains("H1"));
        assertTrue(blackView.boardRows().get(14).get(7).hoverMini().contains("A8"));
        assertTrue(blackView.boardRows().get(14).get(7).hoverMini().contains("Black Rook"));

        // Black King (E8) sits at bottom row col 3 (left of Black Queen D8 at col 4)
        assertTrue(blackView.boardRows().get(14).get(3).hoverMini().contains("E8"));
        assertTrue(blackView.boardRows().get(14).get(3).hoverMini().contains("Black King"));
        assertTrue(blackView.boardRows().get(14).get(4).hoverMini().contains("D8"));
        assertTrue(blackView.boardRows().get(14).get(4).hoverMini().contains("Black Queen"));

        // Clickable e7 & e5 move from top half (rows 2 & 6, col 4) to bottom half (rows 12 & 8, col 3)
        assertEquals("/gc _choice " + sid + " chess square:e7", whiteView.boardRows().get(2).get(4).clickCommand());
        assertEquals("/gc _choice " + sid + " chess destination:e5", whiteView.boardRows().get(6).get(4).clickCommand());
        assertEquals("/gc _choice " + sid + " chess square:e7", blackView.boardRows().get(12).get(3).clickCommand());
        assertEquals("/gc _choice " + sid + " chess destination:e5", blackView.boardRows().get(8).get(3).clickCommand());

        // Black promotion buttons show black piece glyphs
        assertTrue(blackView.actionButtons().stream().anyMatch(b -> b.labelMini().contains("♛ Queen")));
        assertTrue(whiteView.actionButtons().stream().anyMatch(b -> b.labelMini().contains("♕ Queen")));

        // 3. Plain-text board lines (Legacy Chat & Bedrock forms) flip 180 degrees and reverse files
        List<String> flippedText = Rhea2DBoardEngine.orientChessBoardLines(lines, true);
        assertEquals("1 | R N B K Q B N R |", flippedText.get(0));
        assertEquals("8 | r n b k q b n r |", flippedText.get(7));
        assertTrue(flippedText.get(8).startsWith("Files: h g f e d c b a"));
        assertEquals("Clocks: White 5:00 • Black 5:00 (+3s)", flippedText.get(9));
    }

    @Test
    void customEmojiIconsConvertToBitmapFontAndFallbackCleanly() {
        assertEquals(64, GameCraftIcons.allIcons().size());
        String custom = GameCraftIcons.toMiniMessage("<gold>🏆 Victory! ★</gold>", true);
        assertTrue(custom.contains("<white><font:gamecraft:icons>\uE700</font></white>"));
        // Tintable star keeps surrounding color without forcing <white>
        assertTrue(custom.contains("<font:gamecraft:icons>\uE73C</font>"));
        assertFalse(custom.contains("<white><font:gamecraft:icons>\uE73C"));

        String fallback = GameCraftIcons.toMiniMessage("<gold>🏆 Victory! 🎰</gold>", false);
        assertEquals("<gold>[WIN] Victory! [BJ]</gold>", fallback);

        // Must never rewrite glyphs already inside gamecraft:board2d or gamecraft:flags spans
        String preserved = GameCraftIcons.toMiniMessage("<font:gamecraft:flags>\uE6FF</font> 🎲", true);
        assertTrue(preserved.startsWith("<font:gamecraft:flags>\uE6FF</font> "));
        assertTrue(preserved.contains("\uE702"));

        // Span-level expansion for Fabric/NeoForge MiniMessageParser
        List<MiniMessageParser.Span> spans = MiniMessageParser.parseForDisplay("<#FF6B6B>⚠ Alert ★</#FF6B6B>", true);
        assertTrue(spans.stream().anyMatch(s -> "\uE707".equals(s.text()) && "gamecraft:icons".equals(s.font()) && s.rgb() == 0xFFFFFF));
        assertTrue(spans.stream().anyMatch(s -> "\uE73C".equals(s.text()) && "gamecraft:icons".equals(s.font()) && s.rgb() == 0xFF6B6B));
    }

    @Test
    void blackjack2DBoardAndGenericThirdPartyFurnitureModelsWork() {
        UUID sid = UUID.randomUUID();
        Board2DPage bj = Rhea2DBoardEngine.render(sid, "blackjack", "Your Hand • Round 1/5", List.of(
                new MenuOption("status", "Blackjack • Round 1/5 • Chips: $950 • Phase: PLAYER_TURN", List.of(
                        "Rules: 5R • $1000 • S17 • 6D • Surrender",
                        "Dealer: [A♠, ??] (11+)",
                        "Last: You wagered $50",
                        "> Seat 1 • You • $950 • *Bet $50 [K♥, 9♦] (19)"
                )),
                new MenuOption("hit", "Hit (+1 Card)", List.of("Draw card")),
                new MenuOption("stand", "Stand (19)", List.of("Hold")),
                new MenuOption("double", "Double Down (+$50)", List.of("Double"))
        ), "blackjack", true, false, "");
        assertFalse(bj.boardRows().isEmpty());
        assertTrue(bj.boardRows().stream().flatMap(List::stream)
                .anyMatch(s -> ("/gc _choice " + sid + " blackjack hit").equals(s.clickCommand())));
        assertTrue(bj.actionButtons().stream().anyMatch(b -> ("/gc _choice " + sid + " blackjack stand").equals(b.command())));

        assertEquals("table-blackjack", ModFurnitureManager.tableModelFor("blackjack"));
        assertEquals("chair-blackjack", ModFurnitureManager.chairModelFor("blackjack"));
        assertEquals("connect-four", ModFurnitureManager.requireSupportedGame("connect-four"));
        assertEquals("table-generic", ModFurnitureManager.tableModelFor("connect-four"));
        assertEquals("chair-generic", ModFurnitureManager.chairModelFor("connect-four"));
    }

    @Test
    void rouletteRoomFillsOnlyEmptySeatsAndPreservesHostRules(@TempDir Path tempDir) throws Exception {
        Path modulesDir = Files.createDirectories(tempDir.resolve("modules"));
        Files.copy(Path.of(System.getProperty("gamecraft.rouletteJar")), modulesDir.resolve("roulette.jar"));
        Files.writeString(tempDir.resolve("config.yml"), "modules:\n  enabled-games: [roulette]\n");

        UUID worldId = UUID.nameUUIDFromBytes("gamecraft-world:minecraft:overworld".getBytes());
        UUID hostId = UUID.randomUUID();
        UUID guestId = UUID.randomUUID();
        FakePlatform platform = new FakePlatform(tempDir, worldId);
        platform.addPlayer(hostId, "Host", true);
        platform.addPlayer(guestId, "Guest", false);

        try (ModGameEngine engine = new ModGameEngine(platform)) {
            engine.start();
            engine.launchGame(hostId, "roulette", "room", "medium", "4", "3", false,
                    "unlimited", "", "roulette:default:default:default:default:default:default:default:false");
            engine.roomManager().invite(hostId, "Guest");
            engine.roomManager().accept(guestId, "Host");
            assertThrows(IllegalStateException.class, () -> engine.roomManager().start(hostId));
            engine.launchGame(hostId, "roulette", "rules", "medium", "2", "0", false,
                    "unlimited", "", "roulette:10:2500:25:500:30:outside:bold:true");
            assertTrue(engine.roomManager().roomView(hostId).fillsBots());
            engine.roomManager().start(hostId);
            GameSession session = engine.sessionManager().getPlayerSession(hostId).orElseThrow();
            assertEquals(4, session.totalPlayers());
            assertEquals(2, session.players().size());
            assertTrue(session.isComputerOpponent());
            assertEquals(0, session.seatOf(guestId));
            assertEquals(3, session.seatOf(hostId));
            assertEquals("2500", session.properties().get("roulette-bankroll"));
            assertEquals("outside", session.properties().get("roulette-bet-types"));
            assertTrue(platform.board2DPages.stream().anyMatch(page -> page.headerMini().contains("2500 starting chips")));
        }
    }

    @Test
    void endToEndLaunchFlowWorksAcrossSoloCpuRoomAndNeverSendsBlankErrors(@TempDir Path tempDir) throws Exception {
        // 1. Copy all 9 built official module JARs if present in the monorepo, otherwise generate a valid test module JAR
        Path modulesDir = tempDir.resolve("modules");
        Files.createDirectories(modulesDir);
        Path gamesRoot = Path.of("..").resolve("games").toAbsolutePath().normalize();
        int copiedOfficial = 0;
        if (Files.isDirectory(gamesRoot)) {
            for (String dirName : List.of("gc-chess", "gc-checkers", "gc-ludo", "gc-chinese-checkers",
                    "gc-monopoly", "gc-uno", "gc-solitaire", "gc-sudoku", "gc-blackjack", "gc-roulette")) {
                Path libs = gamesRoot.resolve(dirName).resolve("build").resolve("libs");
                if (!Files.isDirectory(libs)) continue;
                try (var stream = Files.list(libs)) {
                    Path jar = stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar")
                            && !p.getFileName().toString().contains("-sources")
                            && !p.getFileName().toString().contains("-javadoc")).findFirst().orElse(null);
                    if (jar != null) {
                        Files.copy(jar, modulesDir.resolve(jar.getFileName()));
                        copiedOfficial++;
                    }
                }
            }
        }
        if (copiedOfficial == 0) {
            writeMinimalModuleJar(modulesDir.resolve("sudoku.jar"), SampleTestGameModule.class);
        }

        UUID worldId = UUID.nameUUIDFromBytes("gamecraft-world:minecraft:overworld".getBytes());
        UUID hostId = UUID.randomUUID();
        UUID guestId = UUID.randomUUID();
        FakePlatform platform = new FakePlatform(tempDir, worldId);
        platform.addPlayer(hostId, "TIS", true);
        platform.addPlayer(guestId, "Alex", false);

        try (ModGameEngine engine = new ModGameEngine(platform)) {
            engine.start();
            assertFalse(engine.moduleManager().loadedModules().isEmpty(), "At least one game module must load");

            // 2. Player join preserves real username and never overwrites with generic "Player"
            engine.onPlayerJoin(hostId, "TIS");
            engine.database().loadOrCreateProfile(hostId, "TIS").toCompletableFuture().join();
            engine.onPlayerJoin(hostId, "Player");
            engine.database().loadOrCreateProfile(hostId, "Player").toCompletableFuture().join();
            assertEquals("TIS", engine.database().getCachedProfile(hostId, "TIS").playerName());

            // 3. Simulate modded 3D client handshake for host (singleplayer / modded client) and vanilla 2D for guest
            engine.boardService().onClientMessage(hostId, "{\"protocol\":1,\"kind\":\"hello\"}");
            assertTrue(engine.boardService().isClientModReady(hostId));
            assertFalse(engine.boardService().uses2DMode(hostId));
            assertTrue(engine.boardService().uses2DMode(guestId));

            // 4. Null player ID guard must throw IllegalArgumentException (never null-message NPE)
            List<UUID> withNull = new java.util.ArrayList<>();
            withNull.add(null);
            String firstId = engine.moduleManager().loadedModules().get(0).descriptor().id();
            IllegalArgumentException nullEx = assertThrows(IllegalArgumentException.class, () ->
                    engine.sessionManager().createSession(firstId, withNull, "medium",
                            new GameLocation(worldId, 0.5, 65.0, 0.5), false, 1));
            assertNotNull(nullEx.getMessage());
            assertFalse(nullEx.getMessage().isBlank());

            // 5. Launch EVERY loaded game in every supported mode (Solo with float slider "2.0", vs Computer, Multiplayer Room)
            for (io.github.tis199.gamecraft.api.GameModule mod : engine.moduleManager().loadedModules()) {
                String id = mod.descriptor().id();
                String extras = id.equals("blackjack") ? "bj:5:1000:stand:6:true" : "";
                if (mod.minPlayers() <= 1) {
                    platform.clearCaptured();
                    engine.launchGame(hostId, id, "solo", "medium", "2.0", "0", false, "unlimited", "skip-turn", extras);
                    assertTrue(engine.sessionManager().inGame(hostId), "Solo match failed to start for " + id + "; chat=" + platform.chats);
                    assertFalse(platform.scenePackets.isEmpty(), "Expected 3D scene packet for " + id);
                    assertTrue(platform.furniturePackets.size() >= 1, "Expected furniture snapshot for " + id);
                    // Verify no blank "[✦ GameCraft] " error chat lines
                    assertBlankErrorsAbsent(platform.chats, id + " solo");
                    // Also test vanilla 2D client starting solo
                    engine.sessionManager().forfeit(hostId);
                    assertFalse(engine.sessionManager().inGame(hostId));

                    platform.clearCaptured();
                    engine.launchGame(guestId, id, "solo", "medium", "1.0", "0", false, "unlimited", "skip-turn", extras);
                    assertTrue(engine.sessionManager().inGame(guestId), "2D Solo match failed to start for " + id + "; chat=" + platform.chats);
                    assertFalse(platform.board2DPages.isEmpty(), "Expected 2D board dialog for vanilla player in " + id);
                    assertBlankErrorsAbsent(platform.chats, id + " 2d-solo");
                    engine.sessionManager().forfeit(guestId);
                    assertFalse(engine.sessionManager().inGame(guestId));
                }
                if (mod.supportsComputer()) {
                    platform.clearCaptured();
                    engine.launchGame(hostId, id, "computer", "medium", "2.0", "0", false, "unlimited", "auto-move", extras);
                    assertTrue(engine.sessionManager().inGame(hostId), "vs-CPU match failed to start for " + id + "; chat=" + platform.chats);
                    assertBlankErrorsAbsent(platform.chats, id + " cpu");
                    engine.sessionManager().forfeit(hostId);
                    assertFalse(engine.sessionManager().inGame(hostId));
                }
                if (mod.maxPlayers() >= 2) {
                    platform.clearCaptured();
                    engine.launchGame(hostId, id, "room", "medium", "2.0", "0", false, "unlimited", "auto-move", extras);
                    engine.roomManager().invite(hostId, "Alex");
                    engine.roomManager().accept(guestId, "TIS");
                    engine.roomManager().start(hostId);
                    assertTrue(engine.sessionManager().inGame(hostId), "Room match failed to start for host in " + id);
                    assertTrue(engine.sessionManager().inGame(guestId), "Room match failed to start for guest in " + id);
                    assertBlankErrorsAbsent(platform.chats, id + " room");
                    engine.sessionManager().forfeit(hostId);
                    assertFalse(engine.sessionManager().inGame(hostId));
                    assertFalse(engine.sessionManager().inGame(guestId));
                }
            }
        }
    }

    @Test
    void mixedHumanAndBotRouletteForfeitDetachesOnlyLeavingHuman(@TempDir Path tempDir) throws Exception {
        Path modulesDir = tempDir.resolve("modules");
        Files.createDirectories(modulesDir);
        Path rouletteJar = Path.of(System.getProperty("gamecraft.rouletteJar", "../games/gc-roulette/build/libs/roulette.jar"));
        assertTrue(Files.isRegularFile(rouletteJar), "roulette.jar must be built before mod-common tests: " + rouletteJar);
        Files.copy(rouletteJar, modulesDir.resolve("roulette.jar"));

        UUID worldId = UUID.randomUUID();
        UUID hostId = UUID.randomUUID();
        UUID guestId = UUID.randomUUID();
        FakePlatform platform = new FakePlatform(tempDir, worldId);
        platform.addPlayer(hostId, "TIS", true);
        platform.addPlayer(guestId, "Alex", false);

        try (ModGameEngine engine = new ModGameEngine(platform)) {
            engine.start();
            platform.clearCaptured();
            String token = "roulette:default:default:default:default:default:default:default:true";
            engine.launchGame(hostId, "roulette", "room", "medium", "4", "0", false, "unlimited", "auto-move", token);
            engine.roomManager().invite(hostId, "Alex");
            engine.roomManager().accept(guestId, "TIS");
            engine.roomManager().start(hostId);
            assertTrue(engine.sessionManager().inGame(hostId));
            assertTrue(engine.sessionManager().inGame(guestId));

            engine.sessionManager().forfeit(hostId);
            assertFalse(engine.sessionManager().inGame(hostId), "Forfeiting human should be detached");
            assertTrue(engine.sessionManager().inGame(guestId), "Remaining human should stay in mixed bot table");
            assertTrue(platform.chats.stream().anyMatch(c -> c.contains("forfeited")),
                    "Forfeit should be broadcast to remaining players");

            engine.sessionManager().forfeit(guestId);
            assertFalse(engine.sessionManager().inGame(guestId));
        }
    }

    private static void assertBlankErrorsAbsent(List<String> chats, String context) {
        for (String line : chats) {
            String plain = MiniMessageParser.plainText(line).trim();
            assertFalse(plain.equals("[✦ GameCraft]"), "Blank [✦ GameCraft] error emitted during " + context + ": " + line);
        }
    }

    private static void writeMinimalModuleJar(Path jarPath, Class<?> moduleClass) throws IOException {
        try (var jos = new java.util.jar.JarOutputStream(Files.newOutputStream(jarPath))) {
            jos.putNextEntry(new java.util.jar.JarEntry("META-INF/services/io.github.tis199.gamecraft.api.GameModule"));
            jos.write((moduleClass.getName() + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jos.closeEntry();
        }
    }

    public static final class SampleTestGameModule implements io.github.tis199.gamecraft.api.GameModule {
        private io.github.tis199.gamecraft.api.GameCraftServices services;

        @Override public io.github.tis199.gamecraft.api.GameModuleDescriptor descriptor() {
            return new io.github.tis199.gamecraft.api.GameModuleDescriptor("sudoku", "Sudoku", "3.3.3", 1, "Test Sudoku");
        }
        @Override public int minPlayers() { return 1; }
        @Override public int maxPlayers() { return 4; }
        @Override public boolean supportsComputer() { return true; }
        @Override public void onLoad(io.github.tis199.gamecraft.api.GameModuleContext context) { this.services = context.services(); }
        @Override public void onEnable() { }
        @Override public void onDisable() { }
        @Override public void onSessionStart(GameSession session) {
            services.boards().publish(session, session.players().get(0), "Test Turn",
                    List.of(new MenuOption("board", "Sudoku", List.of("Grid r0: 5 3 0 0 7 0 0 0 0", "Clues r0: 110010000")),
                            new MenuOption("cell:0:2", "Cell (1,3)", List.of("Select"))), "move");
        }
        @Override public void onPlayerAction(GameAction action) { }
        @Override public void onSessionEnd(GameSession session) { }
    }

    private static final class FakePlatform implements ModPlatform {
        private final Path configDir;
        private final UUID worldId;
        private final java.util.logging.Logger logger = java.util.logging.Logger.getLogger("GameCraftTest");
        private final java.util.Map<UUID, String> players = new java.util.LinkedHashMap<>();
        private final java.util.Set<UUID> admins = new java.util.HashSet<>();
        final List<String> chats = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<String> scenePackets = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<String> furniturePackets = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<Board2DPage> board2DPages = new java.util.concurrent.CopyOnWriteArrayList<>();

        FakePlatform(Path configDir, UUID worldId) {
            this.configDir = configDir;
            this.worldId = worldId;
        }

        void addPlayer(UUID id, String name, boolean admin) {
            players.put(id, name);
            if (admin) admins.add(id);
        }

        void clearCaptured() {
            chats.clear();
            scenePackets.clear();
            furniturePackets.clear();
            board2DPages.clear();
        }

        @Override public Path configDir() { return configDir; }
        @Override public java.util.logging.Logger logger() { return logger; }
        @Override public String platformName() { return "Fabric"; }
        @Override public String mcVersion() { return "26.3"; }
        @Override public String version() { return "3.3.3"; }
        @Override public void runMainThread(Runnable task) { task.run(); }
        @Override public void runDelayedTicks(long delayTicks, Runnable task) { }
        @Override public boolean isOnline(UUID playerId) { return playerId != null && players.containsKey(playerId); }
        @Override public String playerName(UUID playerId) { return players.getOrDefault(playerId, "Player"); }
        @Override public UUID findPlayerByName(String exactName) {
            return players.entrySet().stream()
                    .filter(e -> e.getValue().equalsIgnoreCase(exactName))
                    .map(java.util.Map.Entry::getKey).findFirst().orElse(null);
        }
        @Override public java.util.Collection<UUID> onlinePlayerIds() { return List.copyOf(players.keySet()); }
        @Override public boolean isAdmin(UUID playerId) { return admins.contains(playerId); }
        @Override public PlayerPos playerPosition(UUID playerId) {
            return new PlayerPos(worldId, "minecraft:overworld", 0.5, 64.0, 0.5, 0f, false, 0, 64, 0);
        }
        @Override public UUID worldIdForKey(String worldKey) { return "minecraft:overworld".equals(worldKey) ? worldId : null; }
        @Override public String worldKeyForId(UUID id) { return worldId.equals(id) ? "minecraft:overworld" : null; }
        @Override public void sendChat(UUID playerId, String miniMessage) { chats.add(miniMessage); }
        @Override public void sendClickableChat(UUID playerId, String prefixMini, String buttonMini, String command, String hoverMini) { chats.add(prefixMini + buttonMini); }
        @Override public void sendUrlChat(UUID playerId, String prefixMini, String buttonMini, String url, String hoverMini) { chats.add(prefixMini + buttonMini); }
        @Override public void sendActionBar(UUID playerId, String miniMessage) { }
        @Override public void sendTitle(UUID playerId, String titleMini, String subtitleMini) { }
        @Override public void playSound(UUID playerId, String soundId, float volume, float pitch) { }
        @Override public void updateBossBar(UUID playerId, String titleMini, String color) { }
        @Override public void clearBossBar(UUID playerId) { }
        @Override public void updateTabList(UUID playerId, String headerMini, String footerMini) { }
        @Override public void clearTabList(UUID playerId) { }
        @Override public void sendScenePacket(UUID playerId, String json) { scenePackets.add(json); }
        @Override public void sendFurniturePacket(UUID playerId, String json) { furniturePackets.add(json); }
        @Override public void sendFallbackToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) { }
        @Override public void openDialog(UUID playerId, ModDialogSpec spec) { }
        @Override public void openBoard2DDialog(UUID playerId, Board2DPage page) { board2DPages.add(page); }
        @Override public void closeDialog(UUID playerId) { }
        @Override public void sendResourcePackPrompt(UUID playerId, String url, String sha1, boolean required, String promptMini) { }
        @Override public boolean snapshotAndClearInventory(UUID playerId) { return true; }
        @Override public void restoreInventory(UUID playerId) { }
        @Override public void setHotbarControl(UUID playerId, int slot, String baseItem, String itemModel, String nameMini, String loreMini, String control, String actionType, String choice, boolean glint) { }
        @Override public void giveFurnitureItem(UUID playerId, String kind, String gameId, String displayName, String itemModel) { }
        @Override public String placeFurnitureBlock(UUID worldId, int x, int y, int z, String kind) { return "minecraft:air"; }
        @Override public void restoreBlock(UUID worldId, int x, int y, int z, String savedBlockId) { }
        @Override public UUID spawnSeatMarker(UUID worldId, double x, double y, double z, float yaw) { return UUID.randomUUID(); }
        @Override public void removeEntity(UUID worldId, UUID entityId) { }
        @Override public boolean sitPlayerOnMarker(UUID playerId, UUID worldId, UUID markerId) { return true; }
        @Override public void standPlayer(UUID playerId) { }
    }
}
