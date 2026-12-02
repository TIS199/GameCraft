package io.github.tis199.gamecraft.neoforge;

import com.google.gson.JsonPrimitive;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.serialization.JsonOps;
import io.github.tis199.gamecraft.mod.ModDialogSpec;
import io.github.tis199.gamecraft.mod.ModGameEngine;
import io.github.tis199.gamecraft.mod.ModPlatform;
import io.github.tis199.gamecraft.mod.board2d.Board2DPage;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;
import io.github.tis199.gamecraft.neoforge.protocol.ClientPayload;
import io.github.tis199.gamecraft.neoforge.protocol.FurniturePayload;
import io.github.tis199.gamecraft.neoforge.protocol.ScenePayload;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.ConfirmationDialog;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.ParsedTemplate;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.BooleanInput;
import net.minecraft.server.dialog.input.InputControl;
import net.minecraft.server.dialog.input.NumberRangeInput;
import net.minecraft.server.dialog.input.SingleOptionInput;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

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
 * Universal NeoForge common/server entrypoint for GameCraft (Minecraft 26.3).
 * Client-only rendering, toasts, and client payload handlers are isolated in {@code GameCraftNeoForgeClientMod}
 * so dedicated NeoForge servers never load client classes.
 */
@Mod(GameCraftNeoForgeMod.MOD_ID)
public final class GameCraftNeoForgeMod {
    public static final String MOD_ID = "gamecraft";
    private static final Logger LOGGER = createBridgedLogger();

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

    private static volatile ModGameEngine engine;
    private static volatile NeoForgePlatform activePlatform;
    private final String modVersion;

    public GameCraftNeoForgeMod(IEventBus modBus, ModContainer container) {
        this.modVersion = container.getModInfo().getVersion().toString();
        modBus.addListener(this::registerPayloads);

        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerStarting);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onPlayerJoin);
        NeoForge.EVENT_BUS.addListener(this::onPlayerQuit);
        NeoForge.EVENT_BUS.addListener(this::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(this::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(this::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(this::onServerChat);
        NeoForge.EVENT_BUS.addListener(this::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(this::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(this::onRightClickItem);
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToClient(ScenePayload.ID, ScenePayload.CODEC);
        registrar.playToClient(FurniturePayload.ID, FurniturePayload.CODEC);
        registrar.playToServer(ClientPayload.ID, ClientPayload.CODEC, (payload, context) -> {
            ModGameEngine eng = engine;
            if (eng != null && context.player() instanceof ServerPlayer sp) {
                context.enqueueWork(() -> eng.boardService().onClientMessage(sp.getUUID(), payload.json()));
            }
        });
    }

    private void onServerStarting(ServerStartingEvent event) {
        activePlatform = new NeoForgePlatform(event.getServer(), modVersion);
        engine = new ModGameEngine(activePlatform);
        engine.startCore();
    }

    private void onServerStarted(ServerStartedEvent event) {
        ModGameEngine eng = engine;
        if (eng == null) {
            activePlatform = new NeoForgePlatform(event.getServer(), modVersion);
            engine = new ModGameEngine(activePlatform);
            engine.start();
            return;
        }
        eng.onServerStarted();
    }

    private void onServerStopping(ServerStoppingEvent event) {
        ModGameEngine eng = engine;
        engine = null;
        if (eng != null) eng.close();
        activePlatform = null;
    }

    private void onServerTick(ServerTickEvent.Post event) {
        NeoForgePlatform plat = activePlatform;
        if (plat != null) {
            long tick = plat.tickScheduled();
            ModGameEngine eng = engine;
            if (eng != null && (tick % 10L) == 0L) eng.tick();
        }
    }

    private void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        ModGameEngine eng = engine;
        NeoForgePlatform plat = activePlatform;
        if (eng != null && event.getEntity() instanceof ServerPlayer sp) {
            UUID pid = sp.getUUID();
            String name = sp.getGameProfile().name();
            if (plat != null) {
                plat.rememberPlayerName(pid, name);
                if (!eng.sessionManager().inGame(pid)) {
                    plat.restoreOrphanedInventoryOnJoin(sp);
                }
            }
            eng.onPlayerJoin(pid, name);
        }
    }

    private void onPlayerQuit(PlayerEvent.PlayerLoggedOutEvent event) {
        ModGameEngine eng = engine;
        if (eng != null && event.getEntity() instanceof ServerPlayer sp) {
            eng.onPlayerQuit(sp.getUUID());
        }
    }

    private void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        NeoForgePlatform plat = activePlatform;
        if (plat != null && event.getEntity() instanceof ServerPlayer sp) {
            plat.restoreDeferredInventoryOnRespawn(sp);
        }
    }

    private void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        ModGameEngine eng = engine;
        if (eng == null || !(event.getEntity() instanceof ServerPlayer victim)) return;
        UUID attackerId = event.getSource().getEntity() instanceof ServerPlayer attacker ? attacker.getUUID() : null;
        if (eng.handlePlayerCombat(victim.getUUID(), attackerId)) {
            event.setCanceled(true);
        }
    }

    private void onLivingDeath(LivingDeathEvent event) {
        ModGameEngine eng = engine;
        NeoForgePlatform plat = activePlatform;
        if (eng == null || !(event.getEntity() instanceof ServerPlayer sp)) return;
        if (eng.sessionManager().inGame(sp.getUUID())) {
            if (plat != null) plat.prepareDeathInMatch(sp);
            eng.handlePlayerDeath(sp.getUUID());
        }
    }

    private void onServerChat(ServerChatEvent event) {
        ModGameEngine eng = engine;
        if (eng != null && event.getPlayer() != null
                && eng.onPlayerChat(event.getPlayer().getUUID(), event.getRawText())) {
            event.setCanceled(true);
        }
    }

    private void onBlockBreak(BreakBlockEvent event) {
        ModGameEngine eng = engine;
        if (eng == null || event.getLevel().isClientSide() || !(event.getPlayer() instanceof ServerPlayer sp)) return;
        BlockPos pos = event.getPos();
        UUID worldId = worldUuid(sp.level().dimension().identifier().toString());
        if (eng.handleBlockBreak(sp.getUUID(), worldId, pos.getX(), pos.getY(), pos.getZ(), sp.isShiftKeyDown())) {
            event.setCanceled(true);
        }
    }

    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        ModGameEngine eng = engine;
        if (eng == null || event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer sp)) {
            return;
        }
        if (eng.sessionManager().inGame(sp.getUUID())) {
            if (event.getHand() == InteractionHand.MAIN_HAND && tryUseHotbarControl(eng, sp, sp.getMainHandItem())) {
                event.setCancellationResult(InteractionResult.SUCCESS);
            } else {
                event.setCancellationResult(InteractionResult.FAIL);
            }
            event.setCanceled(true);
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        ItemStack held = sp.getMainHandItem();
        if (tryUseHotbarControl(eng, sp, held)) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }
        CustomData custom = held.get(DataComponents.CUSTOM_DATA);
        if (custom != null) {
            CompoundTag tag = custom.copyTag();
            String kind = tag.getStringOr("gc_furn_kind", "");
            String game = tag.getStringOr("gc_furn_game", "");
            if (!kind.isEmpty() && !game.isEmpty()) {
                BlockPos placePos = event.getPos().relative(event.getHitVec().getDirection());
                UUID worldId = worldUuid(sp.level().dimension().identifier().toString());
                eng.handleFurnitureItemUse(sp.getUUID(), kind, game, worldId, placePos.getX(), placePos.getY(), placePos.getZ());
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
        }
        BlockPos pos = event.getPos();
        UUID worldId = worldUuid(sp.level().dimension().identifier().toString());
        if (eng.handleBlockUse(sp.getUUID(), worldId, pos.getX(), pos.getY(), pos.getZ())) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        ModGameEngine eng = engine;
        if (eng == null || event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer sp)) {
            return;
        }
        if (eng.sessionManager().inGame(sp.getUUID())) {
            if (event.getHand() == InteractionHand.MAIN_HAND && tryUseHotbarControl(eng, sp, sp.getMainHandItem())) {
                event.setCancellationResult(InteractionResult.SUCCESS);
            } else {
                event.setCancellationResult(InteractionResult.FAIL);
            }
            event.setCanceled(true);
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (tryUseHotbarControl(eng, sp, sp.getMainHandItem())) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(buildCommand("gamecraft"));
        event.getDispatcher().register(buildCommand("gc"));
    }

    private static boolean tryUseHotbarControl(ModGameEngine eng, ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) return false;
        CompoundTag tag = custom.copyTag();
        String control = tag.getStringOr("gc_ctrl", "");
        if (control.isEmpty()) return false;
        eng.sessionManager().useHotbarControl(player.getUUID(), control,
                tag.getStringOr("gc_type", ""), tag.getStringOr("gc_choice", ""));
        return true;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildLeaderboard(String alias) {
        return Commands.literal(alias)
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLeaderboardDialog(p.getUUID(), "overall", "elo", 0)))
                .then(Commands.argument("game", StringArgumentType.word())
                        .suggests((ctx, b) -> suggestLeaderboardGames(b))
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                eng.openLeaderboardDialog(p.getUUID(), StringArgumentType.getString(ctx, "game"), "elo", 0)))
                        .then(Commands.argument("sort", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("elo", "wins", "winrate", "streak")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.openLeaderboardDialog(p.getUUID(),
                                                StringArgumentType.getString(ctx, "game"),
                                                StringArgumentType.getString(ctx, "sort"), 0)))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildModulesSubcommand(String literal) {
        return Commands.literal(literal)
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUUID(), "list", null)))
                .then(Commands.literal("list")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUUID(), "list", null))))
                .then(Commands.literal("official")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUUID(), "official", null))))
                .then(Commands.literal("thirdparty")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUUID(), "thirdparty", null))))
                .then(Commands.literal("info")
                        .then(Commands.argument("module", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdModules(p.getUUID(), "info", StringArgumentType.getString(ctx, "module"))))))
                .then(Commands.literal("reload")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdModules(p.getUUID(), "reload", null))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildThirdPartySubcommand() {
        return Commands.literal("thirdparty")
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUUID(), "status", null)))
                .then(Commands.literal("status")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUUID(), "status", null))))
                .then(Commands.literal("list")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUUID(), "list", null))))
                .then(Commands.literal("enable")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUUID(), "enable", null))))
                .then(Commands.literal("disable")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUUID(), "disable", null))))
                .then(Commands.literal("reload")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdThirdParty(p.getUUID(), "reload", null))))
                .then(Commands.literal("allow")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdThirdParty(p.getUUID(), "allow", StringArgumentType.getString(ctx, "id"))))))
                .then(Commands.literal("block")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdThirdParty(p.getUUID(), "block", StringArgumentType.getString(ctx, "id"))))))
                .then(Commands.literal("unblock")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdThirdParty(p.getUUID(), "unblock", StringArgumentType.getString(ctx, "id"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildCommand(String root) {
        return Commands.literal(root)
                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdHelp(p.getUUID())))
                .then(Commands.literal("help").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdHelp(p.getUUID()))))
                .then(Commands.literal("status").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdStatus(p.getUUID()))))
                .then(buildModulesSubcommand("modules"))
                .then(buildModulesSubcommand("games"))
                .then(buildThirdPartySubcommand())
                .then(Commands.literal("menu").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLobbyDialog(p.getUUID()))))
                .then(Commands.literal("play")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLobbyDialog(p.getUUID())))
                        .then(Commands.argument("game", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.openGameSetupDialog(p.getUUID(), StringArgumentType.getString(ctx, "game"))))
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestWords(b, List.of("solo", "computer", "room")))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.launchGame(p.getUUID(), StringArgumentType.getString(ctx, "game"),
                                                        StringArgumentType.getString(ctx, "mode"), "medium", "2", "0", false)))
                                        .then(Commands.argument("difficulty", StringArgumentType.word())
                                                .suggests((ctx, b) -> suggestWords(b, List.of("easy", "medium", "hard", "expert")))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.launchGame(p.getUUID(), StringArgumentType.getString(ctx, "game"),
                                                                StringArgumentType.getString(ctx, "mode"),
                                                                StringArgumentType.getString(ctx, "difficulty"), "2", "0", false)))
                                                .then(Commands.argument("seats", IntegerArgumentType.integer(1, 10))
                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                eng.launchGame(p.getUUID(), StringArgumentType.getString(ctx, "game"),
                                                                        StringArgumentType.getString(ctx, "mode"),
                                                                        StringArgumentType.getString(ctx, "difficulty"),
                                                                        Integer.toString(IntegerArgumentType.getInteger(ctx, "seats")),
                                                                        "0", false))))))))
                .then(Commands.literal("mode")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdMode(p.getUUID(), null)))
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("2d", "3d", "auto")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdMode(p.getUUID(), StringArgumentType.getString(ctx, "mode"))))))
                .then(Commands.literal("flag")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdFlag(p.getUUID(), null)))
                        .then(Commands.argument("country", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestWords(b, CountryCatalog.POPULAR_CODES))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdFlag(p.getUUID(), StringArgumentType.getString(ctx, "country"))))))
                .then(buildLeaderboard("leaderboard"))
                .then(buildLeaderboard("lb"))
                .then(buildLeaderboard("top"))
                .then(Commands.literal("stats")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdStats(p.getUUID(), null)))
                        .then(Commands.argument("player", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestPlayers(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdStats(p.getUUID(), StringArgumentType.getString(ctx, "player"))))))
                .then(Commands.literal("chat")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdChat(p.getUUID(), null)))
                        .then(Commands.argument("channel", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("match", "global")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdChat(p.getUUID(), StringArgumentType.getString(ctx, "channel"))))))
                .then(Commands.literal("news").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdNews(p.getUUID()))))
                .then(Commands.literal("pack").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdPack(p.getUUID()))))
                .then(Commands.literal("clientmod").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openClientModDialog(p.getUUID()))))
                .then(Commands.literal("update")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdUpdateCheck(p.getUUID())))
                        .then(Commands.literal("check").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdUpdateCheck(p.getUUID()))))
                        .then(Commands.literal("core")
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdUpdateCore(p.getUUID(), "latest")))
                                .then(Commands.argument("version", StringArgumentType.word())
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdUpdateCore(p.getUUID(), StringArgumentType.getString(ctx, "version"))))))
                        .then(Commands.literal("module")
                                .then(Commands.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestUpdateModules(b))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdUpdateModule(p.getUUID(), StringArgumentType.getString(ctx, "moduleId"), "latest")))
                                        .then(Commands.argument("version", StringArgumentType.word())
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.cmdUpdateModule(p.getUUID(),
                                                                StringArgumentType.getString(ctx, "moduleId"),
                                                                StringArgumentType.getString(ctx, "version"))))))))
                .then(Commands.literal("invite")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInviteCandidatesDialog(p.getUUID())))
                        .then(Commands.argument("player", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestPlayers(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                                    try { eng.roomManager().invite(p.getUUID(), StringArgumentType.getString(ctx, "player")); }
                                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                                }))))
                .then(Commands.literal("accept")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInvitationsDialog(p.getUUID())))
                        .then(Commands.argument("host", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestPlayers(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                                    try {
                                        eng.roomManager().accept(p.getUUID(), StringArgumentType.getString(ctx, "host"));
                                        eng.openRoomDialog(p.getUUID());
                                    } catch (IllegalArgumentException | IllegalStateException ex) {
                                        sendMini(p, ex.getMessage());
                                    }
                                }))))
                .then(Commands.literal("start").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    try { eng.roomManager().start(p.getUUID()); }
                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                })))
                .then(Commands.literal("cancel").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    try { eng.roomManager().cancel(p.getUUID()); }
                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                })))
                .then(Commands.literal("room").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openRoomDialog(p.getUUID()))))
                .then(Commands.literal("timer")
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdTimer(p.getUUID(), null, null)))
                        .then(Commands.argument("spec", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of(
                                        "unlimited", "off", "1+0", "2+1", "3+0", "3+2", "5+0", "5+3", "10+0", "10+5", "15+10",
                                        "15s", "20s", "30s", "45s", "60s", "90s", "5m", "10m")))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdTimer(p.getUUID(), StringArgumentType.getString(ctx, "spec"), null)))
                                .then(Commands.argument("behavior", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestWords(b, List.of("eliminate", "auto-move", "skip-turn", "draw-card")))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdTimer(p.getUUID(),
                                                        StringArgumentType.getString(ctx, "spec"),
                                                        StringArgumentType.getString(ctx, "behavior")))))))
                .then(Commands.literal("forfeit").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.sessionManager().forfeit(p.getUUID()))))
                .then(Commands.literal("sit").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    if (!eng.furnitureManager().sitNearest(p.getUUID())) sendMini(p, "<#ADB5BD>No GameCraft chair is nearby.</#ADB5BD>");
                })))
                .then(Commands.literal("stand").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.furnitureManager().stand(p.getUUID()))))
                .then(Commands.literal("reload")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdReload(p.getUUID()))))
                .then(Commands.literal("enable")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .then(Commands.argument("module", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdToggleModule(p.getUUID(), StringArgumentType.getString(ctx, "module"), true)))))
                .then(Commands.literal("disable")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .then(Commands.argument("module", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestGames(b))
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.cmdToggleModule(p.getUUID(), StringArgumentType.getString(ctx, "module"), false)))))
                .then(Commands.literal("furniture")
                        .requires(GameCraftNeoForgeMod::hasAdminPerm)
                        .then(Commands.literal("table")
                                .then(Commands.argument("game", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestGames(b))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdPlaceFurniture(p.getUUID(), "table", StringArgumentType.getString(ctx, "game"))))))
                        .then(Commands.literal("chair")
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdPlaceFurniture(p.getUUID(), "chair", "")))
                                .then(Commands.argument("game", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestGames(b))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.cmdPlaceFurniture(p.getUUID(), "chair", StringArgumentType.getString(ctx, "game"))))))
                        .then(Commands.literal("give")
                                .then(Commands.literal("table")
                                        .then(Commands.argument("game", StringArgumentType.word())
                                                .suggests((ctx, b) -> suggestGames(b))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.cmdGiveFurniture(p.getUUID(), "table", StringArgumentType.getString(ctx, "game"), "")))
                                                .then(Commands.argument("player", StringArgumentType.greedyString())
                                                        .suggests((ctx, b) -> suggestPlayers(b))
                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                eng.cmdGiveFurniture(p.getUUID(), "table",
                                                                        StringArgumentType.getString(ctx, "game"),
                                                                        StringArgumentType.getString(ctx, "player")))))))
                                .then(Commands.literal("chair")
                                        .then(Commands.argument("game", StringArgumentType.word())
                                                .suggests((ctx, b) -> suggestGames(b))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.cmdGiveFurniture(p.getUUID(), "chair", StringArgumentType.getString(ctx, "game"), "")))
                                                .then(Commands.argument("player", StringArgumentType.greedyString())
                                                        .suggests((ctx, b) -> suggestPlayers(b))
                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                eng.cmdGiveFurniture(p.getUUID(), "chair",
                                                                        StringArgumentType.getString(ctx, "game"),
                                                                        StringArgumentType.getString(ctx, "player"))))))))
                        .then(Commands.literal("remove")
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.cmdRemoveFurniture(p.getUUID())))))
                // Internal Dialog callbacks
                .then(Commands.literal("_lobby").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLobbyDialog(p.getUUID(), true))))
                .then(Commands.literal("_close2d").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.handleClose2D(p.getUUID()))))
                .then(Commands.literal("_inv").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInvitationsDialog(p.getUUID()))))
                .then(Commands.literal("_invite_ui").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openInviteCandidatesDialog(p.getUUID()))))
                .then(Commands.literal("_leave").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> {
                    try { eng.roomManager().leave(p.getUUID()); eng.openLobbyDialog(p.getUUID(), true); }
                    catch (IllegalArgumentException | IllegalStateException ex) { sendMini(p, ex.getMessage()); }
                })))
                .then(Commands.literal("_room_timer_ui").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openRoomTimerDialog(p.getUUID()))))
                .then(Commands.literal("_room_timer_custom_ui").executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openCustomTimerDialog(p.getUUID()))))
                .then(Commands.literal("_room_timer")
                        .then(Commands.argument("spec", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.handleRoomTimerPreset(p.getUUID(), StringArgumentType.getString(ctx, "spec"))))))
                .then(Commands.literal("_room_timeout")
                        .then(Commands.argument("behavior", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.handleRoomTimeoutBehavior(p.getUUID(), StringArgumentType.getString(ctx, "behavior"))))))
                .then(Commands.literal("_room_timer_apply")
                        .then(Commands.argument("behavior", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.handleRoomTimerCustomApply(p.getUUID(), StringArgumentType.getString(ctx, "behavior"), "unlimited")))
                                .then(Commands.argument("spec", StringArgumentType.greedyString())
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                eng.handleRoomTimerCustomApply(p.getUUID(),
                                                        StringArgumentType.getString(ctx, "behavior"),
                                                        StringArgumentType.getString(ctx, "spec")))))))
                .then(Commands.literal("_flag_ui")
                        .then(Commands.argument("cont", IntegerArgumentType.integer(0, 1))
                                .then(Commands.argument("page", IntegerArgumentType.integer(0, 100))
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openCountryPickerDialog(
                                                p.getUUID(), "", IntegerArgumentType.getInteger(ctx, "page"),
                                                IntegerArgumentType.getInteger(ctx, "cont") == 1)))
                                        .then(Commands.argument("query", StringArgumentType.greedyString())
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openCountryPickerDialog(
                                                        p.getUUID(), StringArgumentType.getString(ctx, "query"),
                                                        IntegerArgumentType.getInteger(ctx, "page"),
                                                        IntegerArgumentType.getInteger(ctx, "cont") == 1)))))))
                .then(Commands.literal("_flag_set")
                        .then(Commands.argument("cont", IntegerArgumentType.integer(0, 1))
                                .then(Commands.argument("code", StringArgumentType.word())
                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.applyCountry(
                                                p.getUUID(), StringArgumentType.getString(ctx, "code"),
                                                IntegerArgumentType.getInteger(ctx, "cont") == 1))))))
                .then(Commands.literal("_lb")
                        .then(Commands.argument("game", StringArgumentType.word())
                                .then(Commands.argument("sort", StringArgumentType.word())
                                        .then(Commands.argument("page", IntegerArgumentType.integer(0, 1000))
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) -> eng.openLeaderboardDialog(
                                                        p.getUUID(), StringArgumentType.getString(ctx, "game"),
                                                        StringArgumentType.getString(ctx, "sort"),
                                                        IntegerArgumentType.getInteger(ctx, "page"))))))))
                .then(Commands.literal("_setup")
                        .then(Commands.argument("game", StringArgumentType.word())
                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                        eng.openGameSetupDialog(p.getUUID(), StringArgumentType.getString(ctx, "game"))))))
                .then(Commands.literal("_launch")
                        .then(Commands.argument("game", StringArgumentType.word())
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .then(Commands.argument("difficulty", StringArgumentType.word())
                                                .then(Commands.argument("seats", StringArgumentType.word())
                                                        .then(Commands.argument("seat", StringArgumentType.word())
                                                                .then(Commands.argument("teams", StringArgumentType.word())
                                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                                eng.launchGame(p.getUUID(),
                                                                                        StringArgumentType.getString(ctx, "game"),
                                                                                        StringArgumentType.getString(ctx, "mode"),
                                                                                        StringArgumentType.getString(ctx, "difficulty"),
                                                                                        StringArgumentType.getString(ctx, "seats"),
                                                                                        StringArgumentType.getString(ctx, "seat"),
                                                                                        Boolean.parseBoolean(StringArgumentType.getString(ctx, "teams")))))
                                                                        .then(Commands.argument("timer", StringArgumentType.word())
                                                                                .then(Commands.argument("timeout", StringArgumentType.word())
                                                                                        .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                                                eng.launchGame(p.getUUID(),
                                                                                                        StringArgumentType.getString(ctx, "game"),
                                                                                                        StringArgumentType.getString(ctx, "mode"),
                                                                                                        StringArgumentType.getString(ctx, "difficulty"),
                                                                                                        StringArgumentType.getString(ctx, "seats"),
                                                                                                        StringArgumentType.getString(ctx, "seat"),
                                                                                                        Boolean.parseBoolean(StringArgumentType.getString(ctx, "teams")),
                                                                                                        StringArgumentType.getString(ctx, "timer"),
                                                                                                        StringArgumentType.getString(ctx, "timeout"))))
                                                                                        .then(Commands.argument("extras", StringArgumentType.greedyString())
                                                                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                                                                        eng.launchGame(p.getUUID(),
                                                                                                                StringArgumentType.getString(ctx, "game"),
                                                                                                                StringArgumentType.getString(ctx, "mode"),
                                                                                                                StringArgumentType.getString(ctx, "difficulty"),
                                                                                                                StringArgumentType.getString(ctx, "seats"),
                                                                                                                StringArgumentType.getString(ctx, "seat"),
                                                                                                                Boolean.parseBoolean(StringArgumentType.getString(ctx, "teams")),
                                                                                                                StringArgumentType.getString(ctx, "timer"),
                                                                                                                StringArgumentType.getString(ctx, "timeout"),
                                                                                                                StringArgumentType.getString(ctx, "extras"))))))))))))))
                .then(Commands.literal("_choice")
                        .then(Commands.argument("session", StringArgumentType.word())
                                .then(Commands.argument("actionType", StringArgumentType.word())
                                        .then(Commands.argument("choice", StringArgumentType.greedyString())
                                                .executes(ctx -> withPlayer(ctx.getSource(), (eng, p) ->
                                                        eng.handleChoiceCommand(p.getUUID(),
                                                                StringArgumentType.getString(ctx, "session"),
                                                                StringArgumentType.getString(ctx, "actionType"),
                                                                StringArgumentType.getString(ctx, "choice"))))))));
    }

    private static boolean isSingleplayerOwner(MinecraftServer server, ServerPlayer p) {
        if (server == null || p == null || !server.isSingleplayer()) return false;
        GameProfile host = server.getSingleplayerProfile();
        if (host == null) return false;
        if (host.id() != null && host.id().equals(p.getUUID())) return true;
        return host.name() != null && host.name().equalsIgnoreCase(p.getGameProfile().name());
    }

    private static boolean hasAdminPerm(CommandSourceStack src) {
        if (src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return true;
        if (src.getEntity() instanceof ServerPlayer sp) {
            if (isSingleplayerOwner(src.getServer(), sp)) return true;
            ModGameEngine eng = engine;
            return eng != null && eng.isAdmin(sp.getUUID());
        }
        return false;
    }

    private interface PlayerAction { void run(ModGameEngine engine, ServerPlayer player); }

    private static int withPlayer(CommandSourceStack src, PlayerAction action) {
        ModGameEngine eng = engine;
        if (eng == null) return 0;
        if (src.getEntity() instanceof ServerPlayer player) {
            action.run(eng, player);
            return Command.SINGLE_SUCCESS;
        }
        src.sendSystemMessage(Component.literal("This command can only be used in-game."));
        return 0;
    }

    private static CompletableFuture<Suggestions> suggestGames(SuggestionsBuilder b) {
        ModGameEngine eng = engine;
        List<String> games = eng != null ? eng.allKnownGameIds() : ModGameEngine.DEFAULT_OFFICIAL_GAMES;
        return suggestWords(b, games);
    }

    private static CompletableFuture<Suggestions> suggestLeaderboardGames(SuggestionsBuilder b) {
        ModGameEngine eng = engine;
        List<String> out = new ArrayList<>();
        out.add("overall");
        out.addAll(eng != null ? eng.leaderboardGames() : ModGameEngine.DEFAULT_OFFICIAL_GAMES);
        return suggestWords(b, out);
    }

    private static CompletableFuture<Suggestions> suggestUpdateModules(SuggestionsBuilder b) {
        List<String> out = new ArrayList<>();
        out.add("all");
        out.addAll(ModGameEngine.DEFAULT_OFFICIAL_GAMES);
        return suggestWords(b, out);
    }

    private static CompletableFuture<Suggestions> suggestPlayers(SuggestionsBuilder b) {
        NeoForgePlatform plat = activePlatform;
        if (plat != null) {
            String pre = b.getRemainingLowerCase();
            for (UUID id : plat.onlinePlayerIds()) {
                String name = plat.playerName(id);
                if (name.toLowerCase(Locale.ROOT).startsWith(pre)) b.suggest(name);
            }
        }
        return b.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestWords(SuggestionsBuilder b, List<String> words) {
        String pre = b.getRemainingLowerCase();
        for (String w : words) if (w.toLowerCase(Locale.ROOT).startsWith(pre)) b.suggest(w);
        return b.buildFuture();
    }

    private static void sendMini(ServerPlayer player, String mini) {
        if (player == null) return;
        String safe = (mini == null || mini.isBlank()) ? "<#FF6B6B>An unexpected error occurred.</#FF6B6B>" : mini;
        player.sendSystemMessage(toComponent(player.getUUID(), safe));
    }

    static Component toComponent(UUID viewerId, String mini) {
        ModGameEngine eng = engine;
        boolean useCustomIcons = eng == null || eng.boardService().shouldUseCustomEmojiIcons(viewerId);
        return toComponent(mini, useCustomIcons);
    }

    static Component toComponent(String mini, boolean useCustomIcons) {
        if (mini == null || mini.isEmpty()) return Component.empty();
        MutableComponent root = Component.empty();
        for (MiniMessageParser.Span span : MiniMessageParser.parseForDisplay(mini, useCustomIcons)) {
            Style style = Style.EMPTY.withItalic(span.italic());
            if (span.rgb() >= 0) style = style.withColor(span.rgb());
            if (span.bold()) style = style.withBold(true);
            if (span.font() != null && !span.font().isBlank()) {
                Identifier fid = Identifier.tryParse(span.font());
                if (fid != null) style = style.withFont(new FontDescription.Resource(fid));
            }
            root.append(Component.literal(span.text()).setStyle(style));
        }
        return root;
    }

    static UUID worldUuid(String worldKey) {
        return UUID.nameUUIDFromBytes(("gamecraft-world:" + worldKey).getBytes(StandardCharsets.UTF_8));
    }

    private static final class NeoForgePlatform implements ModPlatform {
        private record ScheduledTask(long runAtTick, Runnable task) { }

        private final MinecraftServer server;
        private final Path configDir;
        private final Path savedInventoryDir;
        private final String modVersion;
        private final Map<UUID, ServerBossEvent> bossBars = new ConcurrentHashMap<>();
        private final Map<UUID, List<ItemStack>> savedInventories = new ConcurrentHashMap<>();
        private final Map<UUID, String> knownPlayerNames = new ConcurrentHashMap<>();
        private final Set<UUID> deferredRespawnRestore = ConcurrentHashMap.newKeySet();
        private final Queue<ScheduledTask> delayed = new ConcurrentLinkedQueue<>();
        private volatile long tickCounter;

        NeoForgePlatform(MinecraftServer server, String modVersion) {
            this.server = server;
            this.modVersion = modVersion;
            this.configDir = FMLPaths.CONFIGDIR.get().resolve("gamecraft");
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

        private ServerPlayer player(UUID id) {
            return id == null ? null : server.getPlayerList().getPlayer(id);
        }

        private ServerLevel levelById(UUID worldId) {
            for (ServerLevel lvl : server.getAllLevels()) {
                if (worldUuid(lvl.dimension().identifier().toString()).equals(worldId)) return lvl;
            }
            return null;
        }

        @Override public Path configDir() { return configDir; }
        @Override public Logger logger() { return LOGGER; }
        @Override public String platformName() { return "NeoForge"; }
        @Override public String mcVersion() { return "26.3"; }
        @Override public String version() { return modVersion; }

        @Override public void runMainThread(Runnable task) { server.execute(task); }
        @Override public void runDelayedTicks(long delayTicks, Runnable task) {
            delayed.add(new ScheduledTask(tickCounter + Math.max(1L, delayTicks), task));
        }

        @Override public boolean isOnline(UUID playerId) { return player(playerId) != null; }
        @Override public String playerName(UUID playerId) {
            ServerPlayer p = player(playerId);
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
            ServerPlayer p = server.getPlayerList().getPlayerByName(exactName);
            return p != null ? p.getUUID() : null;
        }
        @Override public Collection<UUID> onlinePlayerIds() {
            return server.getPlayerList().getPlayers().stream().map(ServerPlayer::getUUID).toList();
        }
        @Override public boolean isAdmin(UUID playerId) {
            ServerPlayer p = player(playerId);
            if (p == null) return false;
            return p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || isSingleplayerOwner(server, p);
        }

        @Override
        public PlayerPos playerPosition(UUID playerId) {
            ServerPlayer p = player(playerId);
            if (p == null) return null;
            String key = p.level().dimension().identifier().toString();
            HitResult hit = p.pick(6.0, 0f, false);
            boolean hasHit = hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK;
            BlockPos bp = hasHit ? ((BlockHitResult) hit).getBlockPos() : BlockPos.ZERO;
            return new PlayerPos(worldUuid(key), key, p.getX(), p.getY(), p.getZ(), p.getYRot(),
                    hasHit, bp.getX(), bp.getY(), bp.getZ());
        }

        @Override
        public UUID playerWorldId(UUID playerId) {
            ServerPlayer p = player(playerId);
            return p == null ? null : worldUuid(p.level().dimension().identifier().toString());
        }

        @Override public UUID worldIdForKey(String worldKey) {
            for (ServerLevel lvl : server.getAllLevels()) {
                if (lvl.dimension().identifier().toString().equals(worldKey)) return worldUuid(worldKey);
            }
            return null;
        }
        @Override public String worldKeyForId(UUID worldId) {
            ServerLevel lvl = levelById(worldId);
            return lvl != null ? lvl.dimension().identifier().toString() : null;
        }

        @Override public void sendChat(UUID playerId, String miniMessage) {
            ServerPlayer p = player(playerId);
            if (p != null) p.sendSystemMessage(toComponent(playerId, miniMessage));
        }

        @Override
        public void sendClickableChat(UUID playerId, String prefixMini, String buttonMini, String command, String hoverMini) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            MutableComponent msg = Component.empty().append(toComponent(playerId, prefixMini));
            Component btn = toComponent(playerId, buttonMini).copy().withStyle(style -> style
                    .withClickEvent(new ClickEvent.RunCommand(command))
                    .withHoverEvent(new HoverEvent.ShowText(toComponent(playerId, hoverMini))));
            p.sendSystemMessage(msg.append(btn));
        }

        @Override
        public void sendUrlChat(UUID playerId, String prefixMini, String buttonMini, String url, String hoverMini) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            try {
                URI uri = url == null ? null : URI.create(url.trim());
                String scheme = uri == null ? null : uri.getScheme();
                if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                    sendChat(playerId, prefixMini + buttonMini);
                    return;
                }
                MutableComponent msg = Component.empty().append(toComponent(playerId, prefixMini));
                Component btn = toComponent(playerId, buttonMini).copy().withStyle(style -> style
                        .withClickEvent(new ClickEvent.OpenUrl(uri))
                        .withHoverEvent(new HoverEvent.ShowText(toComponent(playerId, hoverMini))));
                p.sendSystemMessage(msg.append(btn));
            } catch (IllegalArgumentException ignored) {
                sendChat(playerId, prefixMini + buttonMini);
            }
        }

        @Override public void sendActionBar(UUID playerId, String miniMessage) {
            ServerPlayer p = player(playerId);
            if (p != null) p.connection.send(new ClientboundSetActionBarTextPacket(toComponent(playerId, miniMessage)));
        }

        @Override public void sendTitle(UUID playerId, String titleMini, String subtitleMini) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 60, 10));
            p.connection.send(new ClientboundSetTitleTextPacket(toComponent(playerId, titleMini)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(toComponent(playerId, subtitleMini)));
        }

        @Override public void playSound(UUID playerId, String soundId, float volume, float pitch) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            Identifier id = Identifier.tryParse(soundId);
            if (id == null) return;
            p.connection.send(new ClientboundSoundPacket(Holder.direct(SoundEvent.createVariableRangeEvent(id)),
                    SoundSource.MASTER, p.getX(), p.getY(), p.getZ(), volume, pitch, 0L));
        }

        @Override public void updateBossBar(UUID playerId, String titleMini, String color) {
            updateBossBar(playerId, titleMini, color, 1.0f);
        }

        @Override public void updateBossBar(UUID playerId, String titleMini, String color, float progress) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            BossEvent.BossBarColor c = switch (color) {
                case "green" -> BossEvent.BossBarColor.GREEN;
                case "purple" -> BossEvent.BossBarColor.PURPLE;
                case "red" -> BossEvent.BossBarColor.RED;
                case "blue" -> BossEvent.BossBarColor.BLUE;
                default -> BossEvent.BossBarColor.YELLOW;
            };
            Component title = toComponent(playerId, titleMini);
            ServerBossEvent bar = bossBars.computeIfAbsent(playerId, id -> {
                ServerBossEvent created = new ServerBossEvent(UUID.randomUUID(), title, c, BossEvent.BossBarOverlay.PROGRESS);
                created.addPlayer(p);
                return created;
            });
            bar.setName(title);
            bar.setColor(c);
            float clamped = !Float.isFinite(progress) ? 1.0f : Math.max(0.0f, Math.min(1.0f, progress));
            bar.setProgress(clamped);
        }

        @Override public void clearBossBar(UUID playerId) {
            ServerBossEvent bar = bossBars.remove(playerId);
            if (bar != null) bar.removeAllPlayers();
        }

        @Override public void updateTabList(UUID playerId, String headerMini, String footerMini) {
            ServerPlayer p = player(playerId);
            if (p != null) p.connection.send(new ClientboundTabListPacket(
                    toComponent(playerId, headerMini), toComponent(playerId, footerMini)));
        }

        @Override public void clearTabList(UUID playerId) {
            ServerPlayer p = player(playerId);
            if (p != null) p.connection.send(new ClientboundTabListPacket(Component.empty(), Component.empty()));
        }

        @Override public void sendScenePacket(UUID playerId, String json) {
            ServerPlayer p = player(playerId);
            if (p != null && p.connection.hasChannel(ScenePayload.ID)) {
                try { PacketDistributor.sendToPlayer(p, new ScenePayload(json)); } catch (RuntimeException ignored) { }
            }
        }

        @Override public void sendFurniturePacket(UUID playerId, String json) {
            ServerPlayer p = player(playerId);
            if (p != null && p.connection.hasChannel(FurniturePayload.ID)) {
                try { PacketDistributor.sendToPlayer(p, new FurniturePayload(json)); } catch (RuntimeException ignored) { }
            }
        }

        @Override public void sendFallbackToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            String combined = subtitleMini == null || subtitleMini.isBlank() ? titleMini : titleMini + " <dark_gray>•</dark_gray> " + subtitleMini;
            p.connection.send(new ClientboundSetActionBarTextPacket(toComponent(playerId, combined)));
        }

        @Override public void openDialog(UUID playerId, ModDialogSpec spec) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            try {
                p.openDialog(Holder.direct(buildDialog(playerId, spec)));
            } catch (RuntimeException ex) {
                LOGGER.warning("[GameCraft] Failed to open dialog for " + playerId + ": " + ex.getMessage());
            }
        }

        @Override
        public void openBoard2DDialog(UUID playerId, Board2DPage page) {
            ServerPlayer p = player(playerId);
            if (p == null || page == null) return;
            List<DialogBody> bodies = new ArrayList<>();
            if (page.headerMini() != null && !page.headerMini().isBlank()) {
                bodies.add(new PlainMessage(toComponent(playerId, page.headerMini()), Math.min(1024, Math.max(320, page.canvasWidthPx() + 90))));
            }
            if (!page.boardRows().isEmpty()) {
                MutableComponent boardBody = Component.empty().setStyle(Style.EMPTY.withoutShadow());
                for (int r = 0; r < page.boardRows().size(); r++) {
                    MutableComponent line = Component.empty();
                    for (Board2DPage.Span span : page.boardRows().get(r)) {
                        Style st = span.noShadow() ? Style.EMPTY.withoutShadow() : Style.EMPTY;
                        st = st.withColor(span.rgb() >= 0 ? span.rgb() : 0xFFFFFF);
                        if (span.fontKey() != null && !span.fontKey().isBlank()) {
                            Identifier fid = Identifier.tryParse(span.fontKey());
                            if (fid != null) st = st.withFont(new FontDescription.Resource(fid));
                        }
                        if (span.hoverMini() != null && !span.hoverMini().isBlank()) {
                            st = st.withHoverEvent(new HoverEvent.ShowText(toComponent(playerId, span.hoverMini())));
                        }
                        if (span.clickCommand() != null && !span.clickCommand().isBlank()) {
                            st = st.withClickEvent(new ClickEvent.RunCommand(span.clickCommand()));
                        }
                        line.append(Component.literal(span.text()).setStyle(st));
                    }
                    boardBody.append(line);
                    if (r + 1 < page.boardRows().size()) boardBody.append(Component.literal("\n"));
                }
                bodies.add(new PlainMessage(boardBody, Math.min(1024, page.canvasWidthPx() + 24)));
            }
            if (page.footerMini() != null && !page.footerMini().isBlank()) {
                bodies.add(new PlainMessage(toComponent(playerId, page.footerMini()), Math.min(1024, Math.max(320, page.canvasWidthPx() + 90))));
            }

            List<ActionButton> buttons = new ArrayList<>();
            ActionButton exitBtn = null;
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
            CommonDialogData common = new CommonDialogData(
                    toComponent(playerId, page.titleMini()), Optional.empty(), true, false, DialogAction.NONE, bodies, List.of());
            Dialog dlg = buttons.isEmpty()
                    ? new NoticeDialog(common, exitBtn)
                    : new MultiActionDialog(common, buttons, Optional.of(exitBtn), Math.min(4, Math.max(1, buttons.size())));
            try {
                p.openDialog(Holder.direct(dlg));
            } catch (RuntimeException ex) {
                LOGGER.warning("[GameCraft] Failed to open 2D board dialog for " + playerId + ": " + ex.getMessage());
            }
        }

        @Override public void closeDialog(UUID playerId) {
            ServerPlayer p = player(playerId);
            if (p != null) p.connection.send(ClientboundClearDialogPacket.INSTANCE);
        }

        @Override
        public void sendResourcePackPrompt(UUID playerId, String url, String sha1, boolean required, String promptMini) {
            ServerPlayer p = player(playerId);
            if (p == null || url == null || url.isBlank()) return;
            UUID packId = UUID.nameUUIDFromBytes(("gamecraft-pack:" + url + ":" + (sha1 == null ? "" : sha1)).getBytes(StandardCharsets.UTF_8));
            p.connection.send(new ClientboundResourcePackPushPacket(
                    packId, url, sha1 == null ? "" : sha1, required,
                    promptMini == null || promptMini.isBlank() ? Optional.empty() : Optional.of(toComponent(playerId, promptMini))));
        }

        private Dialog buildDialog(UUID playerId, ModDialogSpec spec) {
            List<DialogBody> bodies = spec.bodyMini().stream()
                    .<DialogBody>map(line -> new PlainMessage(toComponent(playerId, line), 320)).toList();
            List<Input> inputs = new ArrayList<>();
            for (ModDialogSpec.InputSpec in : spec.inputs()) {
                InputControl ctrl;
                if (in instanceof ModDialogSpec.SingleOption s) {
                    List<SingleOptionInput.Entry> entries = s.entries().stream()
                            .map(e -> new SingleOptionInput.Entry(e.id(), Optional.of(toComponent(playerId, e.displayMini())), e.initial()))
                            .toList();
                    ctrl = new SingleOptionInput(s.width(), entries, toComponent(playerId, s.labelMini()), true);
                } else if (in instanceof ModDialogSpec.NumberRange nr) {
                    ctrl = new NumberRangeInput(nr.width(), toComponent(playerId, nr.labelMini()), "options.generic_value",
                            new NumberRangeInput.RangeInfo(nr.min(), nr.max(), Optional.of(nr.initial()), Optional.of(nr.step())));
                } else if (in instanceof ModDialogSpec.BoolToggle bt) {
                    ctrl = new BooleanInput(toComponent(playerId, bt.labelMini()), bt.initial(), bt.onTrue(), bt.onFalse());
                } else if (in instanceof ModDialogSpec.TextInput ti) {
                    ctrl = new TextInput(ti.width(), toComponent(playerId, ti.labelMini()), true,
                            ti.initial() == null ? "" : ti.initial(), 64, Optional.empty());
                } else {
                    continue;
                }
                inputs.add(new Input(in.key(), ctrl));
            }
            CommonDialogData common = new CommonDialogData(
                    toComponent(playerId, spec.titleMini()), Optional.empty(), true, false, DialogAction.CLOSE, bodies, inputs);
            if (spec instanceof ModDialogSpec.MultiAction m) {
                List<ActionButton> actions = m.actions().stream().map(b -> buildButton(playerId, b)).toList();
                return new MultiActionDialog(common, actions,
                        m.exitAction() == null ? Optional.empty() : Optional.of(buildButton(playerId, m.exitAction())), m.columns());
            }
            if (spec instanceof ModDialogSpec.Confirmation c) {
                return new ConfirmationDialog(common, buildButton(playerId, c.yesButton()), buildButton(playerId, c.noButton()));
            }
            ModDialogSpec.Notice n = (ModDialogSpec.Notice) spec;
            return new NoticeDialog(common, buildButton(playerId, n.actionButton()));
        }

        private ActionButton buildButton(UUID playerId, ModDialogSpec.ButtonSpec b) {
            CommonButtonData data = new CommonButtonData(
                    toComponent(playerId, b.labelMini()),
                    b.tooltipMini() == null || b.tooltipMini().isBlank() ? Optional.empty() : Optional.of(toComponent(playerId, b.tooltipMini())),
                    b.width());
            if (b.command() == null || b.command().isBlank()) return new ActionButton(data, Optional.empty());
            Action act;
            if (b.isUrl()) {
                try {
                    URI uri = URI.create(b.command().trim());
                    String scheme = uri.getScheme();
                    if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                        return new ActionButton(data, Optional.empty());
                    }
                    act = new StaticAction(new ClickEvent.OpenUrl(uri));
                } catch (IllegalArgumentException ignored) {
                    return new ActionButton(data, Optional.empty());
                }
            } else if (b.isTemplate()) {
                try {
                    act = new CommandTemplate(ParsedTemplate.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(b.command())).getOrThrow());
                } catch (RuntimeException ex) {
                    LOGGER.warning("[GameCraft] Invalid command template '" + b.command() + "': " + ex.getMessage());
                    return new ActionButton(data, Optional.empty());
                }
            } else {
                act = new StaticAction(new ClickEvent.RunCommand(b.command()));
            }
            return new ActionButton(data, Optional.of(act));
        }

        void prepareDeathInMatch(ServerPlayer p) {
            if (p == null) return;
            deferredRespawnRestore.add(p.getUUID());
            Inventory inv = p.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack st = inv.getItem(i);
                if (!st.isEmpty()) {
                    CustomData cd = st.get(DataComponents.CUSTOM_DATA);
                    if (cd != null && !cd.copyTag().getStringOr("gc_ctrl", "").isEmpty()) {
                        inv.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
        }

        void restoreDeferredInventoryOnRespawn(ServerPlayer sp) {
            if (sp != null && deferredRespawnRestore.remove(sp.getUUID())) {
                restoreInventory(sp.getUUID());
            }
        }

        void restoreOrphanedInventoryOnJoin(ServerPlayer sp) {
            if (sp == null) return;
            Path file = savedInventoryDir.resolve(sp.getUUID() + ".dat");
            if (Files.isRegularFile(file) && !savedInventories.containsKey(sp.getUUID())) {
                List<ItemStack> loaded = loadInventoryFromDisk(sp.getUUID());
                if (loaded != null) {
                    Inventory inv = sp.getInventory();
                    inv.clearContent();
                    for (int i = 0; i < Math.min(loaded.size(), inv.getContainerSize()); i++) {
                        inv.setItem(i, loaded.get(i));
                    }
                    deleteInventoryFromDisk(sp.getUUID());
                    LOGGER.info("[GameCraft] Restored crash-saved inventory for " + sp.getGameProfile().name());
                }
            }
        }

        private void saveInventoryToDisk(UUID playerId, List<ItemStack> items) {
            try {
                Files.createDirectories(savedInventoryDir);
                var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                ListTag list = new ListTag();
                for (int i = 0; i < items.size(); i++) {
                    ItemStack st = items.get(i);
                    if (st == null || st.isEmpty()) continue;
                    Tag encoded = ItemStack.CODEC.encodeStart(ops, st).result().orElse(null);
                    if (encoded instanceof CompoundTag ct) {
                        ct.putInt("_gc_slot", i);
                        list.add(ct);
                    }
                }
                CompoundTag root = new CompoundTag();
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
                CompoundTag root = NbtIo.readCompressed(target, NbtAccounter.unlimitedHeap());
                int size = Math.max(41, root.getIntOr("size", 41));
                List<ItemStack> out = new ArrayList<>(size);
                for (int i = 0; i < size; i++) out.add(ItemStack.EMPTY);
                ListTag list = root.getListOrEmpty("items");
                var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag ct = list.getCompoundOrEmpty(i);
                    int slot = ct.getIntOr("_gc_slot", -1);
                    if (slot < 0 || slot >= size) continue;
                    CompoundTag clean = ct.copy();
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
            ServerPlayer p = player(playerId);
            if (p == null) return false;
            Inventory inv = p.getInventory();
            List<ItemStack> copy = new ArrayList<>(inv.getContainerSize());
            for (int i = 0; i < inv.getContainerSize(); i++) copy.add(inv.getItem(i).copy());
            savedInventories.put(playerId, copy);
            saveInventoryToDisk(playerId, copy);
            inv.clearContent();
            p.inventoryMenu.broadcastChanges();
            return true;
        }

        @Override public void restoreInventory(UUID playerId) {
            if (deferredRespawnRestore.contains(playerId)) return;
            List<ItemStack> saved = savedInventories.remove(playerId);
            if (saved == null) saved = loadInventoryFromDisk(playerId);
            ServerPlayer p = player(playerId);
            if (saved == null) return;
            if (p == null) {
                // Keep disk copy so it restores automatically when the player rejoins
                savedInventories.put(playerId, saved);
                return;
            }
            Inventory inv = p.getInventory();
            inv.clearContent();
            for (int i = 0; i < Math.min(saved.size(), inv.getContainerSize()); i++) inv.setItem(i, saved.get(i));
            p.inventoryMenu.broadcastChanges();
            deleteInventoryFromDisk(playerId);
        }

        @Override
        public void setHotbarControl(UUID playerId, int slot, String baseItem, String itemModel, String nameMini, String loreMini,
                                     String control, String actionType, String choice, boolean glint) {
            ServerPlayer p = player(playerId);
            if (p == null || slot < 0 || slot >= 9) return;
            if (baseItem == null) {
                p.getInventory().setItem(slot, ItemStack.EMPTY);
                p.inventoryMenu.broadcastChanges();
                return;
            }
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(baseItem));
            ItemStack stack = new ItemStack(item == Items.AIR ? Items.PAPER : item);
            if (itemModel != null && !itemModel.isBlank()) {
                stack.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("gamecraft", itemModel));
            }
            if (nameMini != null) stack.set(DataComponents.CUSTOM_NAME, toComponent(playerId, nameMini));
            if (loreMini != null && !loreMini.isBlank()) stack.set(DataComponents.LORE, new ItemLore(List.of(toComponent(playerId, loreMini))));
            if (glint) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            CompoundTag tag = new CompoundTag();
            tag.putString("gc_ctrl", control == null ? "" : control);
            tag.putString("gc_type", actionType == null ? "" : actionType);
            tag.putString("gc_choice", choice == null ? "" : choice);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            p.getInventory().setItem(slot, stack);
            p.inventoryMenu.broadcastChanges();
        }

        @Override
        public void giveFurnitureItem(UUID playerId, String kind, String gameId, String displayName, String itemModel) {
            ServerPlayer p = player(playerId);
            if (p == null) return;
            ItemStack stack = new ItemStack(Items.PAPER);
            stack.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("gamecraft", itemModel));
            stack.set(DataComponents.CUSTOM_NAME, toComponent(playerId, "<#FFD43B><bold>" + MiniMessageParser.escape(displayName) + "</bold></#FFD43B>"));
            stack.set(DataComponents.LORE, new ItemLore(List.of(toComponent(playerId, "<#ADB5BD>Right-click a block to place</#ADB5BD>"))));
            CompoundTag tag = new CompoundTag();
            tag.putString("gc_furn_kind", kind);
            tag.putString("gc_furn_game", gameId);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            p.getInventory().add(stack);
        }

        @Override public String placeFurnitureBlock(UUID worldId, int x, int y, int z, String kind) {
            ServerLevel lvl = levelById(worldId);
            if (lvl == null) return "minecraft:air";
            BlockPos pos = new BlockPos(x, y, z);
            Block prev = lvl.getBlockState(pos).getBlock();
            String prevId = BuiltInRegistries.BLOCK.getKey(prev).toString();
            BlockState target = "table_slab".equals(kind)
                    ? Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)
                    : Blocks.BARRIER.defaultBlockState();
            lvl.setBlock(pos, target, 3);
            return prevId;
        }

        @Override public void restoreBlock(UUID worldId, int x, int y, int z, String savedBlockId) {
            ServerLevel lvl = levelById(worldId);
            if (lvl == null) return;
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = Blocks.AIR.defaultBlockState();
            if (savedBlockId != null && !savedBlockId.isBlank()) {
                Identifier id = Identifier.tryParse(savedBlockId);
                if (id != null) {
                    Block b = BuiltInRegistries.BLOCK.getValue(id);
                    if (b != null) state = b.defaultBlockState();
                }
            }
            lvl.setBlock(pos, state, 3);
        }

        @Override public UUID spawnSeatMarker(UUID worldId, double x, double y, double z, float yaw) {
            ServerLevel lvl = levelById(worldId);
            if (lvl == null) return null;
            ArmorStand stand = new ArmorStand(lvl, x, y - 0.5, z);
            stand.setYRot(yaw);
            stand.setInvisible(true);
            stand.setNoGravity(true);
            stand.setPermanentlyInvulnerable(true);
            stand.setSilent(true);
            lvl.addFreshEntity(stand);
            return stand.getUUID();
        }

        @Override public void removeEntity(UUID worldId, UUID entityId) {
            ServerLevel lvl = levelById(worldId);
            if (lvl == null || entityId == null) return;
            Entity e = lvl.getEntity(entityId);
            if (e != null) e.discard();
        }

        @Override public boolean sitPlayerOnMarker(UUID playerId, UUID worldId, UUID markerId) {
            ServerPlayer p = player(playerId);
            ServerLevel lvl = levelById(worldId);
            if (p == null || lvl == null || markerId == null) return false;
            Entity seat = lvl.getEntity(markerId);
            return seat != null && p.startRiding(seat, true, true);
        }

        @Override public void standPlayer(UUID playerId) {
            ServerPlayer p = player(playerId);
            if (p != null) p.stopRiding();
        }
    }
}
