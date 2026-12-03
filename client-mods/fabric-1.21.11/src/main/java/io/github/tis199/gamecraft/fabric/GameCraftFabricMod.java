package io.github.tis199.gamecraft.fabric;

import com.google.gson.JsonPrimitive;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.serialization.JsonOps;
import io.github.tis199.gamecraft.client.protocol.ClientPayload;
import io.github.tis199.gamecraft.client.protocol.FurniturePayload;
import io.github.tis199.gamecraft.client.protocol.ScenePayload;
import io.github.tis199.gamecraft.mod.ModDialogSpec;
import io.github.tis199.gamecraft.mod.ModGameEngine;
import io.github.tis199.gamecraft.mod.ModPlatform;
import io.github.tis199.gamecraft.mod.board2d.Board2DPage;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.command.DefaultPermissions;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.dialog.AfterAction;
import net.minecraft.dialog.DialogActionButtonData;
import net.minecraft.dialog.DialogButtonData;
import net.minecraft.dialog.DialogCommonData;
import net.minecraft.dialog.action.DialogAction;
import net.minecraft.dialog.action.DynamicRunCommandDialogAction;
import net.minecraft.dialog.action.ParsedTemplate;
import net.minecraft.dialog.action.SimpleDialogAction;
import net.minecraft.dialog.body.DialogBody;
import net.minecraft.dialog.body.PlainMessageDialogBody;
import net.minecraft.dialog.input.BooleanInputControl;
import net.minecraft.dialog.input.InputControl;
import net.minecraft.dialog.input.NumberRangeInputControl;
import net.minecraft.dialog.input.SingleOptionInputControl;
import net.minecraft.dialog.input.TextInputControl;
import net.minecraft.dialog.type.ConfirmationDialog;
import net.minecraft.dialog.type.Dialog;
import net.minecraft.dialog.type.DialogInput;
import net.minecraft.dialog.type.MultiActionDialog;
import net.minecraft.dialog.type.NoticeDialog;
import net.minecraft.entity.Entity;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.network.packet.s2c.common.ClearDialogS2CPacket;
import net.minecraft.network.packet.s2c.common.ResourcePackSendS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.StyleSpriteSource;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Logger;

/**
 * Universal Fabric server + common entrypoint for GameCraft (Minecraft 1.21.11, Yarn mappings).
 */
public final class GameCraftFabricMod implements ModInitializer {
    private static final Logger LOGGER = createBridgedLogger();
    private static volatile ModGameEngine engine;
    private static volatile FabricPlatform activePlatform;

    private static Logger createBridgedLogger() {
        org.slf4j.Logger slf4j = org.slf4j.LoggerFactory.getLogger("GameCraft");
        Logger jul = Logger.getLogger("GameCraft");
        jul.setUseParentHandlers(false);
        for (java.util.logging.Handler h : jul.getHandlers()) jul.removeHandler(h);
        jul.addHandler(new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                if (record == null) return;
                String msg = record.getMessage() == null ? "" : record.getMessage();
                Throwable thrown = record.getThrown();
                int lvl = record.getLevel().intValue();
                if (lvl >= java.util.logging.Level.SEVERE.intValue()) {
                    if (thrown != null) slf4j.error(msg, thrown); else slf4j.error(msg);
                } else if (lvl >= java.util.logging.Level.WARNING.intValue()) {
                    if (thrown != null) slf4j.warn(msg, thrown); else slf4j.warn(msg);
                } else {
                    if (thrown != null) slf4j.info(msg, thrown); else slf4j.info(msg);
                }
            }
            @Override public void flush() { }
            @Override public void close() { }
        });
        return jul;
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(ScenePayload.ID, ScenePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(FurniturePayload.ID, FurniturePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ClientPayload.ID, ClientPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(ClientPayload.ID, (payload, context) -> {
            ModGameEngine eng = engine;
            if (eng != null) {
                context.server().execute(() -> eng.boardService().onClientMessage(context.player().getUuid(), payload.json()));
            }
        });

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            activePlatform = new FabricPlatform(server);
            engine = new ModGameEngine(activePlatform);
            engine.startCore();
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ModGameEngine eng = engine;
            if (eng == null) {
                activePlatform = new FabricPlatform(server);
                engine = new ModGameEngine(activePlatform);
                engine.start();
                return;
            }
            eng.onServerStarted();
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ModGameEngine eng = engine;
            engine = null;
            if (eng != null) eng.close();
            activePlatform = null;
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            FabricPlatform plat = activePlatform;
            if (plat != null) {
                long tick = plat.tickScheduled();
                ModGameEngine eng = engine;
                if (eng != null && (tick % 10L) == 0L) eng.tick();
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ModGameEngine eng = engine;
            FabricPlatform plat = activePlatform;
            if (eng != null) {
                UUID pid = handler.player.getUuid();
                String name = handler.player.getGameProfile().name();
                if (plat != null) {
                    plat.rememberPlayerName(pid, name);
                    if (!eng.sessionManager().inGame(pid)) {
                        plat.restoreOrphanedInventoryOnJoin(handler.player);
                    }
                }
                eng.onPlayerJoin(pid, name);
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ModGameEngine eng = engine;
            if (eng != null) eng.onPlayerQuit(handler.player.getUuid());
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            ModGameEngine eng = engine;
            if (eng == null || !(entity instanceof ServerPlayerEntity victim)) return true;
            UUID attackerId = source != null && source.getAttacker() instanceof ServerPlayerEntity atk ? atk.getUuid() : null;
            return !eng.handlePlayerCombat(victim.getUuid(), attackerId);
        });

        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, damageAmount) -> {
            ModGameEngine eng = engine;
            FabricPlatform plat = activePlatform;
            if (eng != null && entity instanceof ServerPlayerEntity sp && eng.sessionManager().inGame(sp.getUuid())) {
                if (plat != null) plat.prepareDeathInMatch(sp);
                eng.handlePlayerDeath(sp.getUuid());
            }
            return true;
        });

        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            FabricPlatform plat = activePlatform;
            if (plat != null) plat.restoreDeferredInventoryOnRespawn(newPlayer);
        });

        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            ModGameEngine eng = engine;
            if (eng == null || sender == null) return true;
            return !eng.onPlayerChat(sender.getUuid(), message.getSignedContent());
        });

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            ModGameEngine eng = engine;
            if (eng == null || world.isClient() || !(player instanceof ServerPlayerEntity sp)) return true;
            UUID worldId = worldUuid(world.getRegistryKey().getValue().toString());
            return !eng.handleBlockBreak(sp.getUuid(), worldId, pos.getX(), pos.getY(), pos.getZ(), sp.isSneaking());
        });

        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            ModGameEngine eng = engine;
            if (eng == null || world.isClient() || !(player instanceof ServerPlayerEntity sp)) {
                return ActionResult.PASS;
            }
            if (eng.sessionManager().inGame(sp.getUuid())) {
                if (hand == Hand.MAIN_HAND && tryUseHotbarControl(eng, sp, sp.getMainHandStack())) {
                    return ActionResult.SUCCESS;
                }
                return ActionResult.FAIL;
            }
            if (hand != Hand.MAIN_HAND) return ActionResult.PASS;
            ItemStack held = sp.getMainHandStack();
            if (tryUseHotbarControl(eng, sp, held)) return ActionResult.SUCCESS;
            NbtComponent custom = held.get(DataComponentTypes.CUSTOM_DATA);
            if (custom != null) {
                NbtCompound tag = custom.copyNbt();
                String kind = tag.getString("gc_furn_kind", "");
                String game = tag.getString("gc_furn_game", "");
                if (!kind.isEmpty() && !game.isEmpty()) {
                    BlockPos placePos = hit.getBlockPos().offset(hit.getSide());
                    UUID worldId = worldUuid(world.getRegistryKey().getValue().toString());
                    eng.handleFurnitureItemUse(sp.getUuid(), kind, game, worldId, placePos.getX(), placePos.getY(), placePos.getZ());
                    return ActionResult.SUCCESS;
                }
            }
            BlockPos pos = hit.getBlockPos();
            UUID worldId = worldUuid(world.getRegistryKey().getValue().toString());
            return eng.handleBlockUse(sp.getUuid(), worldId, pos.getX(), pos.getY(), pos.getZ())
                    ? ActionResult.SUCCESS : ActionResult.PASS;
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            ModGameEngine eng = engine;
            if (eng == null || world.isClient() || !(player instanceof ServerPlayerEntity sp)) {
                return ActionResult.PASS;
            }
            if (eng.sessionManager().inGame(sp.getUuid())) {
                if (hand == Hand.MAIN_HAND && tryUseHotbarControl(eng, sp, sp.getMainHandStack())) {
                    return ActionResult.SUCCESS;
                }
                return ActionResult.FAIL;
            }
            if (hand != Hand.MAIN_HAND) return ActionResult.PASS;
            if (tryUseHotbarControl(eng, sp, sp.getMainHandStack())) {
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(buildCommand("gamecraft"));
            dispatcher.register(buildCommand("gc"));
        });
    }

    private static boolean tryUseHotbarControl(ModGameEngine eng, ServerPlayerEntity player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (custom == null) return false;
        NbtCompound tag = custom.copyNbt();
        String control = tag.getString("gc_ctrl", "");
        if (control.isEmpty()) return false;
        eng.sessionManager().useHotbarControl(player.getUuid(), control,
                tag.getString("gc_type", ""), tag.getString("gc_choice", ""));
        return true;
    }

    private static LiteralArgumentBuilder<ServerCommandSource> buildLeaderboard(String alias) {
        return CommandManager.literal(alias)
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLeaderboardDialog(p.getUuid(), "overall", "elo", 0)))
                .then(CommandManager.argument("game", StringArgumentType.word())
                        .suggests((ctx, b) -> suggestLeaderboardGames(b))
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                eng.openLeaderboardDialog(p.getUuid(), StringArgumentType.getString(ctx, "game"), "elo", 0)))
                        .then(CommandManager.argument("sort", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("elo", "wins", "winrate", "streak")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.openLeaderboardDialog(p.getUuid(),
                                                StringArgumentType.getString(ctx, "game"),
                                                StringArgumentType.getString(ctx, "sort"), 0)))));
    }

    private static LiteralArgumentBuilder<ServerCommandSource> buildModulesSubcommand(String literal) {
        return CommandManager.literal(literal)
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUuid(), "list", null)))
                .then(CommandManager.literal("list")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUuid(), "list", null))))
                .then(CommandManager.literal("official")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUuid(), "official", null))))
                .then(CommandManager.literal("thirdparty")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUuid(), "thirdparty", null))))
                .then(CommandManager.literal("info")
                        .then(CommandManager.argument("module", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdModules(p.getUuid(), "info", StringArgumentType.getString(ctx, "module"))))))
                .then(CommandManager.literal("reload")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUuid(), "reload", null))));
    }

    private static LiteralArgumentBuilder<ServerCommandSource> buildThirdPartySubcommand() {
        return CommandManager.literal("thirdparty")
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUuid(), "status", null)))
                .then(CommandManager.literal("status")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUuid(), "status", null))))
                .then(CommandManager.literal("list")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUuid(), "list", null))))
                .then(CommandManager.literal("enable")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUuid(), "enable", null))))
                .then(CommandManager.literal("disable")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUuid(), "disable", null))))
                .then(CommandManager.literal("reload")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUuid(), "reload", null))))
                .then(CommandManager.literal("allow")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .then(CommandManager.argument("id", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdThirdParty(p.getUuid(), "allow", StringArgumentType.getString(ctx, "id"))))))
                .then(CommandManager.literal("block")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .then(CommandManager.argument("id", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdThirdParty(p.getUuid(), "block", StringArgumentType.getString(ctx, "id"))))))
                .then(CommandManager.literal("unblock")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .then(CommandManager.argument("id", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdThirdParty(p.getUuid(), "unblock", StringArgumentType.getString(ctx, "id"))))));
    }

    private static LiteralArgumentBuilder<ServerCommandSource> buildCommand(String root) {
        return CommandManager.literal(root)
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdHelp(p.getUuid())))
                .then(CommandManager.literal("help").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdHelp(p.getUuid()))))
                .then(CommandManager.literal("status").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdStatus(p.getUuid()))))
                .then(buildModulesSubcommand("modules"))
                .then(buildModulesSubcommand("games"))
                .then(buildThirdPartySubcommand())
                .then(CommandManager.literal("menu").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLobbyDialog(p.getUuid()))))
                .then(CommandManager.literal("play")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLobbyDialog(p.getUuid())))
                        .then(CommandManager.argument("game", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.openGameSetupDialog(p.getUuid(), StringArgumentType.getString(ctx, "game"))))
                                .then(CommandManager.argument("mode", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestWords(b, List.of("solo", "computer", "room")))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.launchGame(p.getUuid(), StringArgumentType.getString(ctx, "game"),
                                                        StringArgumentType.getString(ctx, "mode"), "medium", "2", "0", false)))
                                        .then(CommandManager.argument("difficulty", StringArgumentType.word())
                                                .suggests((ctx, b) -> suggestWords(b, List.of("easy", "medium", "hard", "expert")))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.launchGame(p.getUuid(), StringArgumentType.getString(ctx, "game"),
                                                                StringArgumentType.getString(ctx, "mode"),
                                                                StringArgumentType.getString(ctx, "difficulty"), "2", "0", false)))
                                                .then(CommandManager.argument("seats", IntegerArgumentType.integer(1, 10))
                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                eng.launchGame(p.getUuid(), StringArgumentType.getString(ctx, "game"),
                                                                        StringArgumentType.getString(ctx, "mode"),
                                                                        StringArgumentType.getString(ctx, "difficulty"),
                                                                        Integer.toString(IntegerArgumentType.getInteger(ctx, "seats")),
                                                                        "0", false))))))))
                .then(CommandManager.literal("mode")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdMode(p.getUuid(), null)))
                        .then(CommandManager.argument("mode", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("2d", "3d", "auto")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdMode(p.getUuid(), StringArgumentType.getString(ctx, "mode"))))))
                .then(CommandManager.literal("flag")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdFlag(p.getUuid(), null)))
                        .then(CommandManager.argument("country", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestWords(b, CountryCatalog.POPULAR_CODES))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdFlag(p.getUuid(), StringArgumentType.getString(ctx, "country"))))))
                .then(buildLeaderboard("leaderboard"))
                .then(buildLeaderboard("lb"))
                .then(buildLeaderboard("top"))
                .then(CommandManager.literal("stats")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdStats(p.getUuid(), null)))
                        .then(CommandManager.argument("player", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestPlayers(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdStats(p.getUuid(), StringArgumentType.getString(ctx, "player"))))))
                .then(CommandManager.literal("chat")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdChat(p.getUuid(), null)))
                        .then(CommandManager.argument("channel", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("match", "global")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdChat(p.getUuid(), StringArgumentType.getString(ctx, "channel"))))))
                .then(CommandManager.literal("news").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdNews(p.getUuid()))))
                .then(CommandManager.literal("pack").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdPack(p.getUuid()))))
                .then(CommandManager.literal("clientmod").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openClientModDialog(p.getUuid()))))
                .then(CommandManager.literal("update")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdUpdateCheck(p.getUuid())))
                        .then(CommandManager.literal("check").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdUpdateCheck(p.getUuid()))))
                        .then(CommandManager.literal("core")
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdUpdateCore(p.getUuid(), "latest")))
                                .then(CommandManager.argument("version", StringArgumentType.word())
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdUpdateCore(p.getUuid(), StringArgumentType.getString(ctx, "version"))))))
                        .then(CommandManager.literal("module")
                                .then(CommandManager.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestUpdateModules(b))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdUpdateModule(p.getUuid(), StringArgumentType.getString(ctx, "moduleId"), "latest")))
                                        .then(CommandManager.argument("version", StringArgumentType.word())
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.cmdUpdateModule(p.getUuid(),
                                                                StringArgumentType.getString(ctx, "moduleId"),
                                                                StringArgumentType.getString(ctx, "version"))))))))
                .then(CommandManager.literal("invite")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInviteCandidatesDialog(p.getUuid())))
                        .then(CommandManager.argument("player", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestPlayers(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                                    try { eng.roomManager().invite(p.getUuid(), StringArgumentType.getString(ctx, "player")); }
                                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                                }))))
                .then(CommandManager.literal("accept")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInvitationsDialog(p.getUuid())))
                        .then(CommandManager.argument("host", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestPlayers(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                                    try {
                                        eng.roomManager().accept(p.getUuid(), StringArgumentType.getString(ctx, "host"));
                                        eng.openRoomDialog(p.getUuid());
                                    } catch (IllegalArgumentException | IllegalStateException ex) {
                                        sendMini(p, ex.getMessage());
                                    }
                                }))))
                .then(CommandManager.literal("start").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    try { eng.roomManager().start(p.getUuid()); }
                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                })))
                .then(CommandManager.literal("cancel").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    try { eng.roomManager().cancel(p.getUuid()); }
                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                })))
                .then(CommandManager.literal("room").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openRoomDialog(p.getUuid()))))
                .then(CommandManager.literal("timer")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdTimer(p.getUuid(), null, null)))
                        .then(CommandManager.argument("spec", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of(
                                        "unlimited", "off", "1+0", "2+1", "3+0", "3+2", "5+0", "5+3", "10+0", "10+5", "15+10",
                                        "15s", "20s", "30s", "45s", "60s", "90s", "5m", "10m")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdTimer(p.getUuid(), StringArgumentType.getString(ctx, "spec"), null)))
                                .then(CommandManager.argument("behavior", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestWords(b, List.of("eliminate", "auto-move", "skip-turn", "draw-card")))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdTimer(p.getUuid(),
                                                        StringArgumentType.getString(ctx, "spec"),
                                                        StringArgumentType.getString(ctx, "behavior")))))))
                .then(CommandManager.literal("forfeit").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.sessionManager().forfeit(p.getUuid()))))
                .then(CommandManager.literal("sit").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    if (!eng.furnitureManager().sitNearest(p.getUuid())) sendMini(p, "<#ADB5BD>No GameCraft chair is nearby.</#ADB5BD>");
                })))
                .then(CommandManager.literal("stand").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.furnitureManager().stand(p.getUuid()))))
                .then(CommandManager.literal("reload")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdReload(p.getUuid()))))
                .then(CommandManager.literal("enable")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .then(CommandManager.argument("module", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdToggleModule(p.getUuid(), StringArgumentType.getString(ctx, "module"), true)))))
                .then(CommandManager.literal("disable")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .then(CommandManager.argument("module", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdToggleModule(p.getUuid(), StringArgumentType.getString(ctx, "module"), false)))))
                .then(CommandManager.literal("furniture")
                        .requires(GameCraftFabricMod::hasAdminPerm)
                        .then(CommandManager.literal("table")
                                .then(CommandManager.argument("game", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestGames(b))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdPlaceFurniture(p.getUuid(), "table", StringArgumentType.getString(ctx, "game"))))))
                        .then(CommandManager.literal("chair")
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdPlaceFurniture(p.getUuid(), "chair", "")))
                                .then(CommandManager.argument("game", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestGames(b))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdPlaceFurniture(p.getUuid(), "chair", StringArgumentType.getString(ctx, "game"))))))
                        .then(CommandManager.literal("give")
                                .then(CommandManager.literal("table")
                                        .then(CommandManager.argument("game", StringArgumentType.word())
                                                .suggests((ctx, b) -> suggestGames(b))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.cmdGiveFurniture(p.getUuid(), "table", StringArgumentType.getString(ctx, "game"), "")))
                                                .then(CommandManager.argument("player", StringArgumentType.greedyString())
                                                        .suggests((ctx, b) -> suggestPlayers(b))
                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                eng.cmdGiveFurniture(p.getUuid(), "table",
                                                                        StringArgumentType.getString(ctx, "game"),
                                                                        StringArgumentType.getString(ctx, "player")))))))
                                .then(CommandManager.literal("chair")
                                        .then(CommandManager.argument("game", StringArgumentType.word())
                                                .suggests((ctx, b) -> suggestGames(b))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.cmdGiveFurniture(p.getUuid(), "chair", StringArgumentType.getString(ctx, "game"), "")))
                                                .then(CommandManager.argument("player", StringArgumentType.greedyString())
                                                        .suggests((ctx, b) -> suggestPlayers(b))
                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                eng.cmdGiveFurniture(p.getUuid(), "chair",
                                                                        StringArgumentType.getString(ctx, "game"),
                                                                        StringArgumentType.getString(ctx, "player"))))))))
                        .then(CommandManager.literal("remove")
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdRemoveFurniture(p.getUuid())))))
                // Internal Dialog callbacks
                .then(CommandManager.literal("_lobby").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLobbyDialog(p.getUuid(), true))))
                .then(CommandManager.literal("_close2d").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.handleClose2D(p.getUuid()))))
                .then(CommandManager.literal("_inv").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInvitationsDialog(p.getUuid()))))
                .then(CommandManager.literal("_invite_ui").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInviteCandidatesDialog(p.getUuid()))))
                .then(CommandManager.literal("_leave").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    try { eng.roomManager().leave(p.getUuid()); eng.openLobbyDialog(p.getUuid(), true); }
                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                })))
                .then(CommandManager.literal("_room_timer_ui").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openRoomTimerDialog(p.getUuid()))))
                .then(CommandManager.literal("_room_timer_custom_ui").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openCustomTimerDialog(p.getUuid()))))
                .then(CommandManager.literal("_room_timer")
                        .then(CommandManager.argument("spec", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.handleRoomTimerPreset(p.getUuid(), StringArgumentType.getString(ctx, "spec"))))))
                .then(CommandManager.literal("_room_timeout")
                        .then(CommandManager.argument("behavior", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.handleRoomTimeoutBehavior(p.getUuid(), StringArgumentType.getString(ctx, "behavior"))))))
                .then(CommandManager.literal("_room_timer_apply")
                        .then(CommandManager.argument("behavior", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.handleRoomTimerCustomApply(p.getUuid(), StringArgumentType.getString(ctx, "behavior"), "unlimited")))
                                .then(CommandManager.argument("spec", StringArgumentType.greedyString())
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.handleRoomTimerCustomApply(p.getUuid(),
                                                        StringArgumentType.getString(ctx, "behavior"),
                                                        StringArgumentType.getString(ctx, "spec")))))))
                .then(CommandManager.literal("_flag_ui")
                        .then(CommandManager.argument("cont", IntegerArgumentType.integer(0, 1))
                                .then(CommandManager.argument("page", IntegerArgumentType.integer(0, 100))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openCountryPickerDialog(
                                                p.getUuid(), "", IntegerArgumentType.getInteger(ctx, "page"),
                                                IntegerArgumentType.getInteger(ctx, "cont") == 1)))
                                        .then(CommandManager.argument("query", StringArgumentType.greedyString())
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openCountryPickerDialog(
                                                        p.getUuid(), StringArgumentType.getString(ctx, "query"),
                                                        IntegerArgumentType.getInteger(ctx, "page"),
                                                        IntegerArgumentType.getInteger(ctx, "cont") == 1)))))))
                .then(CommandManager.literal("_flag_set")
                        .then(CommandManager.argument("cont", IntegerArgumentType.integer(0, 1))
                                .then(CommandManager.argument("code", StringArgumentType.word())
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.applyCountry(
                                                p.getUuid(), StringArgumentType.getString(ctx, "code"),
                                                IntegerArgumentType.getInteger(ctx, "cont") == 1))))))
                .then(CommandManager.literal("_lb")
                        .then(CommandManager.argument("game", StringArgumentType.word())
                                .then(CommandManager.argument("sort", StringArgumentType.word())
                                        .then(CommandManager.argument("page", IntegerArgumentType.integer(0, 1000))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLeaderboardDialog(
                                                        p.getUuid(), StringArgumentType.getString(ctx, "game"),
                                                        StringArgumentType.getString(ctx, "sort"),
                                                        IntegerArgumentType.getInteger(ctx, "page"))))))))
                .then(CommandManager.literal("_setup")
                        .then(CommandManager.argument("game", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.openGameSetupDialog(p.getUuid(), StringArgumentType.getString(ctx, "game"))))))
                .then(CommandManager.literal("_launch")
                        .then(CommandManager.argument("game", StringArgumentType.word())
                                .then(CommandManager.argument("mode", StringArgumentType.word())
                                        .then(CommandManager.argument("difficulty", StringArgumentType.word())
                                                .then(CommandManager.argument("seats", StringArgumentType.word())
                                                        .then(CommandManager.argument("seat", StringArgumentType.word())
                                                                .then(CommandManager.argument("teams", StringArgumentType.word())
                                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                                eng.launchGame(p.getUuid(),
                                                                                        StringArgumentType.getString(ctx, "game"),
                                                                                        StringArgumentType.getString(ctx, "mode"),
                                                                                        StringArgumentType.getString(ctx, "difficulty"),
                                                                                        StringArgumentType.getString(ctx, "seats"),
                                                                                        StringArgumentType.getString(ctx, "seat"),
                                                                                        Boolean.parseBoolean(StringArgumentType.getString(ctx, "teams")))))
                                                                        .then(CommandManager.argument("timer", StringArgumentType.word())
                                                                                .then(CommandManager.argument("timeout", StringArgumentType.word())
                                                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                                                eng.launchGame(p.getUuid(),
                                                                                                        StringArgumentType.getString(ctx, "game"),
                                                                                                        StringArgumentType.getString(ctx, "mode"),
                                                                                                        StringArgumentType.getString(ctx, "difficulty"),
                                                                                                        StringArgumentType.getString(ctx, "seats"),
                                                                                                        StringArgumentType.getString(ctx, "seat"),
                                                                                                        Boolean.parseBoolean(StringArgumentType.getString(ctx, "teams")),
                                                                                                        StringArgumentType.getString(ctx, "timer"),
                                                                                                        StringArgumentType.getString(ctx, "timeout"))))
                                                                                        .then(CommandManager.argument("extras", StringArgumentType.greedyString())
                                                                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                                                        eng.launchGame(p.getUuid(),
                                                                                                                StringArgumentType.getString(ctx, "game"),
                                                                                                                StringArgumentType.getString(ctx, "mode"),
                                                                                                                StringArgumentType.getString(ctx, "difficulty"),
                                                                                                                StringArgumentType.getString(ctx, "seats"),
                                                                                                                StringArgumentType.getString(ctx, "seat"),
                                                                                                                Boolean.parseBoolean(StringArgumentType.getString(ctx, "teams")),
                                                                                                                StringArgumentType.getString(ctx, "timer"),
                                                                                                                StringArgumentType.getString(ctx, "timeout"),
                                                                                                                StringArgumentType.getString(ctx, "extras"))))))))))))))
                .then(CommandManager.literal("_choice")
                        .then(CommandManager.argument("session", StringArgumentType.word())
                                .then(CommandManager.argument("actionType", StringArgumentType.word())
                                        .then(CommandManager.argument("choice", StringArgumentType.greedyString())
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.handleChoiceCommand(p.getUuid(),
                                                                StringArgumentType.getString(ctx, "session"),
                                                                StringArgumentType.getString(ctx, "actionType"),
                                                                StringArgumentType.getString(ctx, "choice"))))))));
    }

    private static boolean isSingleplayerOwner(MinecraftServer server, ServerPlayerEntity p) {
        if (server == null || p == null || !server.isSingleplayer()) return false;
        GameProfile host = server.getHostProfile();
        if (host == null) return false;
        if (host.id() != null && host.id().equals(p.getUuid())) return true;
        return host.name() != null && host.name().equalsIgnoreCase(p.getGameProfile().name());
    }

    private static boolean hasAdminPerm(ServerCommandSource src) {
        if (src.getPermissions().hasPermission(DefaultPermissions.GAMEMASTERS)) return true;
        if (src.getEntity() instanceof ServerPlayerEntity sp) {
            if (isSingleplayerOwner(src.getServer(), sp)) return true;
            ModGameEngine eng = engine;
            return eng != null && eng.isAdmin(sp.getUuid());
        }
        return false;
    }

    private interface PlayerAction { void run(ModGameEngine engine, ServerPlayerEntity player); }

    private static int withPlayer(ServerCommandSource src, PlayerAction action) {
        ModGameEngine eng = engine;
        if (eng == null) return 0;
        if (src.getEntity() instanceof ServerPlayerEntity player) {
            action.run(eng, player);
            return Command.SINGLE_SUCCESS;
        }
        src.sendMessage(Text.literal("This command can only be used in-game."));
        return 0;
    }

    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestGames(SuggestionsBuilder b) {
        ModGameEngine eng = engine;
        List<String> games = eng != null ? eng.allKnownGameIds() : ModGameEngine.DEFAULT_OFFICIAL_GAMES;
        return suggestWords(b, games);
    }

    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestLeaderboardGames(SuggestionsBuilder b) {
        ModGameEngine eng = engine;
        List<String> out = new ArrayList<>();
        out.add("overall");
        out.addAll(eng != null ? eng.leaderboardGames() : ModGameEngine.DEFAULT_OFFICIAL_GAMES);
        return suggestWords(b, out);
    }

    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestUpdateModules(SuggestionsBuilder b) {
        List<String> out = new ArrayList<>();
        out.add("all");
        out.addAll(ModGameEngine.DEFAULT_OFFICIAL_GAMES);
        return suggestWords(b, out);
    }

    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestPlayers(SuggestionsBuilder b) {
        FabricPlatform plat = activePlatform;
        if (plat != null) {
            String pre = b.getRemainingLowerCase();
            for (UUID id : plat.onlinePlayerIds()) {
                String name = plat.playerName(id);
                if (name.toLowerCase(Locale.ROOT).startsWith(pre)) b.suggest(name);
            }
        }
        return b.buildFuture();
    }

    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestWords(SuggestionsBuilder b, List<String> words) {
        String pre = b.getRemainingLowerCase();
        for (String w : words) if (w.toLowerCase(Locale.ROOT).startsWith(pre)) b.suggest(w);
        return b.buildFuture();
    }

    private static void sendMini(ServerPlayerEntity player, String mini) {
        if (player == null) return;
        String safe = (mini == null || mini.isBlank()) ? "<#FF6B6B>An unexpected error occurred.</#FF6B6B>" : mini;
        player.sendMessage(toText(player.getUuid(), safe));
    }

    static Text toText(UUID viewerId, String mini) {
        ModGameEngine eng = engine;
        boolean useCustomIcons = eng == null || eng.boardService().shouldUseCustomEmojiIcons(viewerId);
        return toText(mini, useCustomIcons);
    }

    static Text toText(String mini, boolean useCustomIcons) {
        if (mini == null || mini.isEmpty()) return Text.empty();
        MutableText root = Text.empty();
        for (MiniMessageParser.Span span : MiniMessageParser.parseForDisplay(mini, useCustomIcons)) {
            Style style = Style.EMPTY.withItalic(span.italic());
            if (span.rgb() >= 0) style = style.withColor(span.rgb());
            if (span.bold()) style = style.withBold(true);
            if (span.font() != null && !span.font().isBlank()) {
                Identifier fid = Identifier.tryParse(span.font());
                if (fid != null) style = style.withFont(new StyleSpriteSource.Font(fid));
            }
            root.append(Text.literal(span.text()).setStyle(style));
        }
        return root;
    }

    static UUID worldUuid(String worldKey) {
        return UUID.nameUUIDFromBytes(("gamecraft-world:" + worldKey).getBytes(StandardCharsets.UTF_8));
    }

    private static final class FabricPlatform implements ModPlatform {
        private record ScheduledTask(long runAtTick, Runnable task) { }

        private final MinecraftServer server;
        private final Path configDir;
        private final Path savedInventoryDir;
        private final Map<UUID, ServerBossBar> bossBars = new ConcurrentHashMap<>();
        private final Map<UUID, List<ItemStack>> savedInventories = new ConcurrentHashMap<>();
        private final Map<UUID, String> knownPlayerNames = new ConcurrentHashMap<>();
        private final Set<UUID> deferredRespawnRestore = ConcurrentHashMap.newKeySet();
        private final Queue<ScheduledTask> delayed = new ConcurrentLinkedQueue<>();
        private volatile long tickCounter;

        FabricPlatform(MinecraftServer server) {
            this.server = server;
            this.configDir = FabricLoader.getInstance().getConfigDir().resolve("gamecraft");
            this.savedInventoryDir = this.configDir.resolve("saved-inventories");
        }

        void rememberPlayerName(UUID playerId, String name) {
            if (playerId != null && name != null && !name.isBlank()) {
                knownPlayerNames.put(playerId, name);
            }
        }

        long tickScheduled() {
            long now = ++tickCounter;
            Iterator<ScheduledTask> it = delayed.iterator();
            while (it.hasNext()) {
                ScheduledTask st = it.next();
                if (now >= st.runAtTick()) {
                    it.remove();
                    try { st.task().run(); } catch (RuntimeException ex) { LOGGER.log(java.util.logging.Level.WARNING, "[GameCraft] Scheduled task failed", ex); }
                }
            }
            return now;
        }

        private ServerPlayerEntity player(UUID id) {
            return id == null ? null : server.getPlayerManager().getPlayer(id);
        }

        private ServerWorld worldById(UUID worldId) {
            for (ServerWorld w : server.getWorlds()) {
                if (worldUuid(w.getRegistryKey().getValue().toString()).equals(worldId)) return w;
            }
            return null;
        }

        @Override public Path configDir() { return configDir; }
        @Override public Logger logger() { return LOGGER; }
        @Override public String platformName() { return "Fabric"; }
        @Override public String mcVersion() { return "1.21.11"; }
        @Override public String version() {
            return FabricLoader.getInstance().getModContainer("gamecraft")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("3.3.3");
        }

        @Override public void runMainThread(Runnable task) { server.execute(task); }
        @Override public void runDelayedTicks(long delayTicks, Runnable task) {
            delayed.add(new ScheduledTask(tickCounter + Math.max(1L, delayTicks), task));
        }

        @Override public boolean isOnline(UUID playerId) { return player(playerId) != null; }
        @Override public String playerName(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) {
                String live = p.getGameProfile().name();
                if (live != null && !live.isBlank()) {
                    knownPlayerNames.put(playerId, live);
                    return live;
                }
            }
            return playerId != null ? knownPlayerNames.getOrDefault(playerId, "Player") : "Player";
        }
        @Override public UUID findPlayerByName(String exactName) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(exactName);
            return p != null ? p.getUuid() : null;
        }
        @Override public Collection<UUID> onlinePlayerIds() {
            return server.getPlayerManager().getPlayerList().stream().map(ServerPlayerEntity::getUuid).toList();
        }
        @Override public boolean isAdmin(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return false;
            return p.getCommandSource().getPermissions().hasPermission(DefaultPermissions.GAMEMASTERS)
                    || isSingleplayerOwner(server, p);
        }

        @Override
        public PlayerPos playerPosition(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return null;
            String key = p.getEntityWorld().getRegistryKey().getValue().toString();
            HitResult hit = p.raycast(6.0, 0f, false);
            boolean hasHit = hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK;
            BlockPos bp = hasHit ? ((BlockHitResult) hit).getBlockPos() : BlockPos.ORIGIN;
            return new PlayerPos(worldUuid(key), key, p.getX(), p.getY(), p.getZ(), p.getYaw(),
                    hasHit, bp.getX(), bp.getY(), bp.getZ());
        }

        @Override
        public UUID playerWorldId(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            return p == null ? null : worldUuid(p.getEntityWorld().getRegistryKey().getValue().toString());
        }

        @Override public UUID worldIdForKey(String worldKey) {
            for (ServerWorld w : server.getWorlds()) {
                if (w.getRegistryKey().getValue().toString().equals(worldKey)) return worldUuid(worldKey);
            }
            return null;
        }
        @Override public String worldKeyForId(UUID worldId) {
            ServerWorld w = worldById(worldId);
            return w != null ? w.getRegistryKey().getValue().toString() : null;
        }

        @Override public void sendChat(UUID playerId, String miniMessage) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) p.sendMessage(toText(playerId, miniMessage));
        }

        @Override
        public void sendClickableChat(UUID playerId, String prefixMini, String buttonMini, String command, String hoverMini) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            MutableText msg = Text.empty().append(toText(playerId, prefixMini));
            Text btn = toText(playerId, buttonMini).copy().styled(style -> style
                    .withClickEvent(new ClickEvent.RunCommand(command))
                    .withHoverEvent(new HoverEvent.ShowText(toText(playerId, hoverMini))));
            p.sendMessage(msg.append(btn));
        }

        @Override
        public void sendUrlChat(UUID playerId, String prefixMini, String buttonMini, String url, String hoverMini) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            try {
                URI uri = url == null ? null : URI.create(url.trim());
                String scheme = uri == null ? null : uri.getScheme();
                if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                    sendChat(playerId, prefixMini + buttonMini);
                    return;
                }
                MutableText msg = Text.empty().append(toText(playerId, prefixMini));
                Text btn = toText(playerId, buttonMini).copy().styled(style -> style
                        .withClickEvent(new ClickEvent.OpenUrl(uri))
                        .withHoverEvent(new HoverEvent.ShowText(toText(playerId, hoverMini))));
                p.sendMessage(msg.append(btn));
            } catch (IllegalArgumentException ignored) {
                sendChat(playerId, prefixMini + buttonMini);
            }
        }

        @Override public void sendActionBar(UUID playerId, String miniMessage) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) p.networkHandler.sendPacket(new OverlayMessageS2CPacket(toText(playerId, miniMessage)));
        }

        @Override public void sendTitle(UUID playerId, String titleMini, String subtitleMini) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            p.networkHandler.sendPacket(new TitleFadeS2CPacket(5, 60, 10));
            p.networkHandler.sendPacket(new TitleS2CPacket(toText(playerId, titleMini)));
            p.networkHandler.sendPacket(new SubtitleS2CPacket(toText(playerId, subtitleMini)));
        }

        @Override public void playSound(UUID playerId, String soundId, float volume, float pitch) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            Identifier id = Identifier.tryParse(soundId);
            if (id == null) return;
            p.networkHandler.sendPacket(new PlaySoundS2CPacket(RegistryEntry.of(SoundEvent.of(id)),
                    SoundCategory.MASTER, p.getX(), p.getY(), p.getZ(), volume, pitch, 0L));
        }

        @Override public void updateBossBar(UUID playerId, String titleMini, String color) {
            updateBossBar(playerId, titleMini, color, 1.0f);
        }

        @Override public void updateBossBar(UUID playerId, String titleMini, String color, float progress) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            BossBar.Color c = switch (color) {
                case "green" -> BossBar.Color.GREEN;
                case "purple" -> BossBar.Color.PURPLE;
                case "red" -> BossBar.Color.RED;
                case "blue" -> BossBar.Color.BLUE;
                default -> BossBar.Color.YELLOW;
            };
            Text title = toText(playerId, titleMini);
            ServerBossBar bar = bossBars.computeIfAbsent(playerId, id -> {
                ServerBossBar created = new ServerBossBar(title, c, BossBar.Style.PROGRESS);
                created.addPlayer(p);
                return created;
            });
            bar.setName(title);
            bar.setColor(c);
            float clamped = !Float.isFinite(progress) ? 1.0f : Math.max(0.0f, Math.min(1.0f, progress));
            bar.setPercent(clamped);
        }

        @Override public void clearBossBar(UUID playerId) {
            ServerBossBar bar = bossBars.remove(playerId);
            if (bar != null) bar.clearPlayers();
        }

        @Override public void updateTabList(UUID playerId, String headerMini, String footerMini) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) p.networkHandler.sendPacket(new PlayerListHeaderS2CPacket(
                    toText(playerId, headerMini), toText(playerId, footerMini)));
        }

        @Override public void clearTabList(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) p.networkHandler.sendPacket(new PlayerListHeaderS2CPacket(Text.empty(), Text.empty()));
        }

        @Override public void sendScenePacket(UUID playerId, String json) {
            ServerPlayerEntity p = player(playerId);
            if (p != null && ServerPlayNetworking.canSend(p, ScenePayload.ID)) {
                try {
                    ServerPlayNetworking.send(p, new ScenePayload(json));
                } catch (RuntimeException ex) {
                    LOGGER.log(java.util.logging.Level.WARNING, "[GameCraft] Failed sending scene packet", ex);
                }
            }
        }

        @Override public void sendFurniturePacket(UUID playerId, String json) {
            ServerPlayerEntity p = player(playerId);
            if (p != null && ServerPlayNetworking.canSend(p, FurniturePayload.ID)) {
                try {
                    ServerPlayNetworking.send(p, new FurniturePayload(json));
                } catch (RuntimeException ex) {
                    LOGGER.log(java.util.logging.Level.WARNING, "[GameCraft] Failed sending furniture packet", ex);
                }
            }
        }

        @Override public void sendFallbackToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            String combined = subtitleMini == null || subtitleMini.isBlank() ? titleMini : titleMini + " <dark_gray>•</dark_gray> " + subtitleMini;
            p.networkHandler.sendPacket(new OverlayMessageS2CPacket(toText(playerId, combined)));
        }

        @Override public void openDialog(UUID playerId, ModDialogSpec spec) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            try {
                p.openDialog(RegistryEntry.of(buildDialog(playerId, spec)));
            } catch (RuntimeException ex) {
                LOGGER.warning("[GameCraft] Failed to open dialog for " + playerId + ": " + ex.getMessage());
            }
        }

        @Override
        public void openBoard2DDialog(UUID playerId, Board2DPage page) {
            ServerPlayerEntity p = player(playerId);
            if (p == null || page == null) return;
            List<DialogBody> bodies = new ArrayList<>();
            if (page.headerMini() != null && !page.headerMini().isBlank()) {
                bodies.add(new PlainMessageDialogBody(toText(playerId, page.headerMini()), Math.min(1024, Math.max(320, page.canvasWidthPx() + 90))));
            }
            if (!page.boardRows().isEmpty()) {
                MutableText boardBody = Text.empty().setStyle(Style.EMPTY.withoutShadow());
                for (int r = 0; r < page.boardRows().size(); r++) {
                    MutableText line = Text.empty();
                    for (Board2DPage.Span span : page.boardRows().get(r)) {
                        Style st = span.noShadow() ? Style.EMPTY.withoutShadow() : Style.EMPTY;
                        st = st.withColor(span.rgb() >= 0 ? span.rgb() : 0xFFFFFF);
                        if (span.fontKey() != null && !span.fontKey().isBlank()) {
                            Identifier fid = Identifier.tryParse(span.fontKey());
                            if (fid != null) st = st.withFont(new StyleSpriteSource.Font(fid));
                        }
                        if (span.hoverMini() != null && !span.hoverMini().isBlank()) {
                            st = st.withHoverEvent(new HoverEvent.ShowText(toText(playerId, span.hoverMini())));
                        }
                        if (span.clickCommand() != null && !span.clickCommand().isBlank()) {
                            st = st.withClickEvent(new ClickEvent.RunCommand(span.clickCommand()));
                        }
                        line.append(Text.literal(span.text()).setStyle(st));
                    }
                    boardBody.append(line);
                    if (r + 1 < page.boardRows().size()) boardBody.append(Text.literal("\n"));
                }
                bodies.add(new PlainMessageDialogBody(boardBody, Math.min(1024, page.canvasWidthPx() + 24)));
            }
            if (page.footerMini() != null && !page.footerMini().isBlank()) {
                bodies.add(new PlainMessageDialogBody(toText(playerId, page.footerMini()), Math.min(1024, Math.max(320, page.canvasWidthPx() + 90))));
            }

            List<DialogActionButtonData> buttons = new ArrayList<>();
            DialogActionButtonData exitBtn = null;
            for (ModDialogSpec.ButtonSpec b : page.actionButtons()) {
                if (b.command() == null || b.command().isBlank()) {
                    exitBtn = buildButton(playerId, ModDialogSpec.ButtonSpec.runCommand(b.labelMini(), b.tooltipMini(), b.width(), "/gc _close2d"));
                } else {
                    buttons.add(buildButton(playerId, b));
                }
            }
            if (exitBtn == null) {
                exitBtn = buildButton(playerId, ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>Close</#ADB5BD>", "", 120, "/gc _close2d"));
            }
            DialogCommonData common = new DialogCommonData(
                    toText(playerId, page.titleMini()), Optional.empty(), true, false, AfterAction.NONE, bodies, List.of());
            Dialog dlg = buttons.isEmpty()
                    ? new NoticeDialog(common, exitBtn)
                    : new MultiActionDialog(common, buttons, Optional.of(exitBtn), Math.min(4, Math.max(1, buttons.size())));
            try {
                p.openDialog(RegistryEntry.of(dlg));
            } catch (RuntimeException ex) {
                LOGGER.warning("[GameCraft] Failed to open 2D board dialog for " + playerId + ": " + ex.getMessage());
            }
        }

        @Override public void closeDialog(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) p.networkHandler.sendPacket(ClearDialogS2CPacket.INSTANCE);
        }

        @Override
        public void sendResourcePackPrompt(UUID playerId, String url, String sha1, boolean required, String promptMini) {
            ServerPlayerEntity p = player(playerId);
            if (p == null || url == null || url.isBlank()) return;
            UUID packId = UUID.nameUUIDFromBytes(("gamecraft-pack:" + url + ":" + (sha1 == null ? "" : sha1)).getBytes(StandardCharsets.UTF_8));
            p.networkHandler.sendPacket(new ResourcePackSendS2CPacket(
                    packId, url, sha1 == null ? "" : sha1, required,
                    promptMini == null || promptMini.isBlank() ? Optional.empty() : Optional.of(toText(playerId, promptMini))));
        }

        private Dialog buildDialog(UUID playerId, ModDialogSpec spec) {
            List<DialogBody> bodies = spec.bodyMini().stream()
                    .<DialogBody>map(line -> new PlainMessageDialogBody(toText(playerId, line), 320)).toList();
            List<DialogInput> inputs = new ArrayList<>();
            for (ModDialogSpec.InputSpec in : spec.inputs()) {
                InputControl ctrl;
                if (in instanceof ModDialogSpec.SingleOption s) {
                    List<SingleOptionInputControl.Entry> entries = s.entries().stream()
                            .map(e -> new SingleOptionInputControl.Entry(e.id(), Optional.of(toText(playerId, e.displayMini())), e.initial()))
                            .toList();
                    ctrl = new SingleOptionInputControl(s.width(), entries, toText(playerId, s.labelMini()), true);
                } else if (in instanceof ModDialogSpec.NumberRange nr) {
                    ctrl = new NumberRangeInputControl(nr.width(), toText(playerId, nr.labelMini()), "options.generic_value",
                            new NumberRangeInputControl.RangeInfo(nr.min(), nr.max(), Optional.of(nr.initial()), Optional.of(nr.step())));
                } else if (in instanceof ModDialogSpec.BoolToggle bt) {
                    ctrl = new BooleanInputControl(toText(playerId, bt.labelMini()), bt.initial(), bt.onTrue(), bt.onFalse());
                } else if (in instanceof ModDialogSpec.TextInput ti) {
                    ctrl = new TextInputControl(ti.width(), toText(playerId, ti.labelMini()), true,
                            ti.initial() == null ? "" : ti.initial(), 64, Optional.empty());
                } else {
                    continue;
                }
                inputs.add(new DialogInput(in.key(), ctrl));
            }
            DialogCommonData common = new DialogCommonData(
                    toText(playerId, spec.titleMini()), Optional.empty(), true, false, AfterAction.CLOSE, bodies, inputs);
            if (spec instanceof ModDialogSpec.MultiAction m) {
                List<DialogActionButtonData> actions = m.actions().stream().map(b -> buildButton(playerId, b)).toList();
                return new MultiActionDialog(common, actions,
                        m.exitAction() == null ? Optional.empty() : Optional.of(buildButton(playerId, m.exitAction())), m.columns());
            }
            if (spec instanceof ModDialogSpec.Confirmation c) {
                return new ConfirmationDialog(common, buildButton(playerId, c.yesButton()), buildButton(playerId, c.noButton()));
            }
            ModDialogSpec.Notice n = (ModDialogSpec.Notice) spec;
            return new NoticeDialog(common, buildButton(playerId, n.actionButton()));
        }

        private DialogActionButtonData buildButton(UUID playerId, ModDialogSpec.ButtonSpec b) {
            DialogButtonData data = new DialogButtonData(
                    toText(playerId, b.labelMini()),
                    b.tooltipMini() == null || b.tooltipMini().isBlank() ? Optional.empty() : Optional.of(toText(playerId, b.tooltipMini())),
                    b.width());
            if (b.command() == null || b.command().isBlank()) return new DialogActionButtonData(data, Optional.empty());
            DialogAction act;
            if (b.isUrl()) {
                try {
                    URI uri = URI.create(b.command().trim());
                    String scheme = uri.getScheme();
                    if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                        return new DialogActionButtonData(data, Optional.empty());
                    }
                    act = new SimpleDialogAction(new ClickEvent.OpenUrl(uri));
                } catch (IllegalArgumentException ignored) {
                    return new DialogActionButtonData(data, Optional.empty());
                }
            } else if (b.isTemplate()) {
                try {
                    act = new DynamicRunCommandDialogAction(ParsedTemplate.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(b.command())).getOrThrow());
                } catch (RuntimeException ex) {
                    LOGGER.warning("[GameCraft] Invalid command template '" + b.command() + "': " + ex.getMessage());
                    return new DialogActionButtonData(data, Optional.empty());
                }
            } else {
                act = new SimpleDialogAction(new ClickEvent.RunCommand(b.command()));
            }
            return new DialogActionButtonData(data, Optional.of(act));
        }

        void prepareDeathInMatch(ServerPlayerEntity p) {
            if (p == null) return;
            deferredRespawnRestore.add(p.getUuid());
            PlayerInventory inv = p.getInventory();
            for (int i = 0; i < inv.size(); i++) {
                ItemStack st = inv.getStack(i);
                if (!st.isEmpty()) {
                    NbtComponent cd = st.get(DataComponentTypes.CUSTOM_DATA);
                    if (cd != null && !cd.copyNbt().getString("gc_ctrl", "").isEmpty()) {
                        inv.setStack(i, ItemStack.EMPTY);
                    }
                }
            }
        }

        void restoreDeferredInventoryOnRespawn(ServerPlayerEntity sp) {
            if (sp != null && deferredRespawnRestore.remove(sp.getUuid())) {
                restoreInventory(sp.getUuid());
            }
        }

        void restoreOrphanedInventoryOnJoin(ServerPlayerEntity sp) {
            if (sp == null) return;
            Path file = savedInventoryDir.resolve(sp.getUuid() + ".dat");
            if (Files.isRegularFile(file) && !savedInventories.containsKey(sp.getUuid())) {
                List<ItemStack> loaded = loadInventoryFromDisk(sp.getUuid());
                if (loaded != null) {
                    PlayerInventory inv = sp.getInventory();
                    inv.clear();
                    for (int i = 0; i < Math.min(loaded.size(), inv.size()); i++) {
                        inv.setStack(i, loaded.get(i));
                    }
                    deleteInventoryFromDisk(sp.getUuid());
                    LOGGER.info("[GameCraft] Restored crash-saved inventory for " + sp.getGameProfile().name());
                }
            }
        }

        private void saveInventoryToDisk(UUID playerId, List<ItemStack> items) {
            try {
                Files.createDirectories(savedInventoryDir);
                var ops = server.getRegistryManager().getOps(NbtOps.INSTANCE);
                NbtList list = new NbtList();
                for (int i = 0; i < items.size(); i++) {
                    ItemStack st = items.get(i);
                    if (st == null || st.isEmpty()) continue;
                    NbtElement encoded = ItemStack.CODEC.encodeStart(ops, st).result().orElse(null);
                    if (encoded instanceof NbtCompound ct) {
                        ct.putInt("_gc_slot", i);
                        list.add(ct);
                    }
                }
                NbtCompound root = new NbtCompound();
                root.putInt("size", items.size());
                root.put("items", list);
                Path target = savedInventoryDir.resolve(playerId + ".dat");
                Path tmp = savedInventoryDir.resolve(playerId + ".dat.tmp");
                NbtIo.writeCompressed(root, tmp);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException ex) {
                LOGGER.warning("[GameCraft] Failed to persist inventory backup for " + playerId + ": " + ex.getMessage());
            }
        }

        private List<ItemStack> loadInventoryFromDisk(UUID playerId) {
            Path target = savedInventoryDir.resolve(playerId + ".dat");
            if (!Files.isRegularFile(target)) return null;
            try {
                NbtCompound root = NbtIo.readCompressed(target, NbtSizeTracker.ofUnlimitedBytes());
                int size = Math.max(41, root.getInt("size", 41));
                List<ItemStack> out = new ArrayList<>(size);
                for (int i = 0; i < size; i++) out.add(ItemStack.EMPTY);
                NbtList list = root.getListOrEmpty("items");
                var ops = server.getRegistryManager().getOps(NbtOps.INSTANCE);
                for (int i = 0; i < list.size(); i++) {
                    NbtCompound ct = list.getCompoundOrEmpty(i);
                    int slot = ct.getInt("_gc_slot", -1);
                    if (slot < 0 || slot >= size) continue;
                    NbtCompound clean = ct.copy();
                    clean.remove("_gc_slot");
                    ItemStack decoded = ItemStack.CODEC.parse(ops, clean).result().orElse(ItemStack.EMPTY);
                    out.set(slot, decoded);
                }
                return out;
            } catch (IOException | RuntimeException ex) {
                LOGGER.warning("[GameCraft] Failed to load inventory backup for " + playerId + ": " + ex.getMessage());
                return null;
            }
        }

        private void deleteInventoryFromDisk(UUID playerId) {
            try {
                Files.deleteIfExists(savedInventoryDir.resolve(playerId + ".dat"));
            } catch (IOException ignored) { }
        }

        @Override public boolean snapshotAndClearInventory(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return false;
            PlayerInventory inv = p.getInventory();
            List<ItemStack> copy = new ArrayList<>(inv.size());
            for (int i = 0; i < inv.size(); i++) copy.add(inv.getStack(i).copy());
            savedInventories.put(playerId, copy);
            saveInventoryToDisk(playerId, copy);
            inv.clear();
            p.playerScreenHandler.sendContentUpdates();
            return true;
        }

        @Override public void restoreInventory(UUID playerId) {
            if (deferredRespawnRestore.contains(playerId)) return;
            List<ItemStack> saved = savedInventories.remove(playerId);
            if (saved == null) saved = loadInventoryFromDisk(playerId);
            ServerPlayerEntity p = player(playerId);
            if (saved == null) return;
            if (p == null) {
                savedInventories.put(playerId, saved);
                return;
            }
            PlayerInventory inv = p.getInventory();
            inv.clear();
            for (int i = 0; i < Math.min(saved.size(), inv.size()); i++) inv.setStack(i, saved.get(i));
            p.playerScreenHandler.sendContentUpdates();
            deleteInventoryFromDisk(playerId);
        }

        @Override
        public void setHotbarControl(UUID playerId, int slot, String baseItem, String itemModel, String nameMini, String loreMini,
                                     String control, String actionType, String choice, boolean glint) {
            ServerPlayerEntity p = player(playerId);
            if (p == null || slot < 0 || slot >= 9) return;
            if (baseItem == null) {
                p.getInventory().setStack(slot, ItemStack.EMPTY);
                p.playerScreenHandler.sendContentUpdates();
                return;
            }
            Item item = Registries.ITEM.get(Identifier.of(baseItem));
            ItemStack stack = new ItemStack(item == Items.AIR ? Items.PAPER : item);
            if (itemModel != null && !itemModel.isBlank()) {
                stack.set(DataComponentTypes.ITEM_MODEL, Identifier.of("gamecraft", itemModel));
            }
            if (nameMini != null) stack.set(DataComponentTypes.CUSTOM_NAME, toText(playerId, nameMini));
            if (loreMini != null && !loreMini.isBlank()) stack.set(DataComponentTypes.LORE, new LoreComponent(List.of(toText(playerId, loreMini))));
            if (glint) stack.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            NbtCompound tag = new NbtCompound();
            tag.putString("gc_ctrl", control == null ? "" : control);
            tag.putString("gc_type", actionType == null ? "" : actionType);
            tag.putString("gc_choice", choice == null ? "" : choice);
            stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
            p.getInventory().setStack(slot, stack);
            p.playerScreenHandler.sendContentUpdates();
        }

        @Override
        public void giveFurnitureItem(UUID playerId, String kind, String gameId, String displayName, String itemModel) {
            ServerPlayerEntity p = player(playerId);
            if (p == null) return;
            ItemStack stack = new ItemStack(Items.PAPER);
            stack.set(DataComponentTypes.ITEM_MODEL, Identifier.of("gamecraft", itemModel));
            stack.set(DataComponentTypes.CUSTOM_NAME, toText(playerId, "<#FFD43B><bold>" + MiniMessageParser.escape(displayName) + "</bold></#FFD43B>"));
            stack.set(DataComponentTypes.LORE, new LoreComponent(List.of(toText(playerId, "<#ADB5BD>Right-click a block to place</#ADB5BD>"))));
            NbtCompound tag = new NbtCompound();
            tag.putString("gc_furn_kind", kind);
            tag.putString("gc_furn_game", gameId);
            stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
            p.getInventory().insertStack(stack);
        }

        @Override public String placeFurnitureBlock(UUID worldId, int x, int y, int z, String kind) {
            ServerWorld w = worldById(worldId);
            if (w == null) return "minecraft:air";
            BlockPos pos = new BlockPos(x, y, z);
            Block prev = w.getBlockState(pos).getBlock();
            String prevId = Registries.BLOCK.getId(prev).toString();
            BlockState target = "table_slab".equals(kind)
                    ? Blocks.SPRUCE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP)
                    : Blocks.BARRIER.getDefaultState();
            w.setBlockState(pos, target, 3);
            return prevId;
        }

        @Override public void restoreBlock(UUID worldId, int x, int y, int z, String savedBlockId) {
            ServerWorld w = worldById(worldId);
            if (w == null) return;
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = Blocks.AIR.getDefaultState();
            if (savedBlockId != null && !savedBlockId.isBlank()) {
                Identifier id = Identifier.tryParse(savedBlockId);
                if (id != null) {
                    Block b = Registries.BLOCK.get(id);
                    if (b != null) state = b.getDefaultState();
                }
            }
            w.setBlockState(pos, state, 3);
        }

        @Override public UUID spawnSeatMarker(UUID worldId, double x, double y, double z, float yaw) {
            ServerWorld w = worldById(worldId);
            if (w == null) return null;
            ArmorStandEntity stand = new ArmorStandEntity(w, x, y - 0.5, z);
            stand.setYaw(yaw);
            stand.setInvisible(true);
            stand.setNoGravity(true);
            stand.setInvulnerable(true);
            stand.setSilent(true);
            w.spawnEntity(stand);
            return stand.getUuid();
        }

        @Override public void removeEntity(UUID worldId, UUID entityId) {
            ServerWorld w = worldById(worldId);
            if (w == null || entityId == null) return;
            Entity e = w.getEntity(entityId);
            if (e != null) e.discard();
        }

        @Override public boolean sitPlayerOnMarker(UUID playerId, UUID worldId, UUID markerId) {
            ServerPlayerEntity p = player(playerId);
            ServerWorld w = worldById(worldId);
            if (p == null || w == null || markerId == null) return false;
            Entity seat = w.getEntity(markerId);
            return seat != null && p.startRiding(seat, true, true);
        }

        @Override public void standPlayer(UUID playerId) {
            ServerPlayerEntity p = player(playerId);
            if (p != null) p.stopRiding();
        }
    }
}
