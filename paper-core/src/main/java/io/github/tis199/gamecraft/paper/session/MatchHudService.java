package io.github.tis199.gamecraft.paper.session;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Live in-game Match HUD (TabList roster + BossBar) and Toast notification service.
 *
 * <p>Toasts use two complementary delivery paths:
 * <ul>
 *   <li><b>Modded Java clients</b> receive a structured {@code gamecraft:scene} {@code toast} packet rendered
 *       by {@code GameCraftToast} with custom 2D/3D GameCraft icons and zero "Advancement Made!" header clutter.</li>
 *   <li><b>Unmodded lobby clients &amp; Geyser/Bedrock clients</b> receive an ephemeral hidden advancement toast
 *       packet modeled after {@code open-toast} ({@code ClientboundUpdateAdvancementsPacket} grant + immediate revoke),
 *       reflectively supporting both Paper 1.21.11 ({@code ItemStack}) and Paper 26.x ({@code ItemStackTemplate}).</li>
 * </ul>
 */
public final class MatchHudService implements Listener, AutoCloseable {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private record TabSnapshot(Component header, Component footer, Component listName) { }
    private record ToastDedupeKey(UUID playerId, String signature) { }

    private final GameCraftPlugin plugin;
    private final PaperScheduler scheduler;
    private final Map<UUID, BossBar> activeBossBars = new ConcurrentHashMap<>();
    private final Map<UUID, TabSnapshot> savedTabs = new ConcurrentHashMap<>();
    private final Map<ToastDedupeKey, Long> recentToasts = new ConcurrentHashMap<>();
    private final OpenToastPacketBridge packetBridge = new OpenToastPacketBridge();

    public MatchHudService(GameCraftPlugin plugin, PaperScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean toastsEnabled() {
        return plugin.getConfig().getBoolean("ui.toasts", true);
    }

    public boolean tablistEnabled() {
        return plugin.getConfig().getBoolean("ui.tablist", true);
    }

    public boolean bossbarEnabled() {
        return plugin.getConfig().getBoolean("ui.bossbar", true);
    }

    /** Sends an in-game toast notification to a player (safe to call from any thread). */
    public void sendToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
        if (playerId == null || !toastsEnabled()) return;
        String cleanedIcon = iconModel == null ? "" : iconModel.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._/-]", "");
        String safeIcon = cleanedIcon.isBlank() ? "gamecraft-control" : cleanedIcon;
        String safeFrame = (frame == null || frame.isBlank()) ? "info" : frame.toLowerCase(Locale.ROOT);
        Component titleComp = MINI.deserialize(titleMini == null ? "" : titleMini);
        Component subComp = (subtitleMini == null || subtitleMini.isBlank()) ? Component.empty() : MINI.deserialize(subtitleMini);
        String plainTitle = PLAIN.serialize(titleComp).trim();
        String plainSub = PLAIN.serialize(subComp).trim();
        if (plainTitle.isEmpty()) return;

        long now = System.currentTimeMillis();
        recentToasts.entrySet().removeIf(e -> now - e.getValue() > 5_000L);
        ToastDedupeKey key = new ToastDedupeKey(playerId, safeIcon + "|" + plainTitle + "|" + plainSub);
        Long prev = recentToasts.put(key, now);
        if (prev != null && now - prev < 400L) return;

        int accent = switch (safeFrame) {
            case "goal", "turn" -> 0xFF51CF66;
            case "challenge", "victory" -> 0xFFFFD43B;
            case "warning", "danger" -> 0xFFFF6B6B;
            default -> 0xFF4DABF7;
        };

        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline()) return;
            if (plugin.boardService() != null && plugin.boardService().isClientModReady(playerId)) {
                plugin.boardService().sendModToast(player, safeIcon, safeFrame, plainTitle, plainSub, accent);
                return;
            }
            if (plugin.viaVersion() != null && !plugin.viaVersion().supportsAdvancementToasts(playerId)) {
                Component bar = plainSub.isEmpty()
                        ? titleComp
                        : titleComp.append(MINI.deserialize(" <dark_gray>•</dark_gray> ")).append(subComp);
                player.sendActionBar(bar);
                return;
            }
            Component combined = plainSub.isEmpty()
                    ? titleComp
                    : titleComp.append(Component.newline()).append(subComp);
            ItemStack icon = ItemStack.of(Material.PAPER);
            if (plugin.viaVersion() == null || plugin.viaVersion().supportsItemModelComponent(playerId)) {
                icon.setData(DataComponentTypes.ITEM_MODEL, Key.key("gamecraft", safeIcon));
            }
            packetBridge.sendAdvancementToast(player, icon, combined, safeFrame);
        }, () -> { });
    }

    /** Updates the live BossBar and TabList roster for every human participant in a match. */
    public void updateSessionHud(GameSession session,
                                 UUID activePlayerId,
                                 Function<UUID, String> turnBannerForViewer,
                                 Function<UUID, List<String>> rosterLinesForViewer) {
        updateSessionHud(session, activePlayerId, 1.0f, false, turnBannerForViewer, rosterLinesForViewer);
    }

    /** Updates the live BossBar (with progress bar & urgency highlight) and TabList roster for every participant. */
    public void updateSessionHud(GameSession session,
                                 UUID activePlayerId,
                                 float progress,
                                 boolean urgent,
                                 Function<UUID, String> turnBannerForViewer,
                                 Function<UUID, List<String>> rosterLinesForViewer) {
        if (session == null) return;
        float clampedProgress = Math.max(0.0f, Math.min(1.0f, progress));
        String gameTitle = prettyGameName(session.moduleId());
        String diffTitle = session.difficulty() == null || session.difficulty().isBlank()
                ? ""
                : " <dark_gray>•</dark_gray> <#74C0FC>" + capitalize(session.difficulty()) + "</#74C0FC>";

        for (UUID viewerId : session.players()) {
            String turnMini = turnBannerForViewer != null ? turnBannerForViewer.apply(viewerId) : "<gold>" + gameTitle + "</gold>";
            List<String> rosterMini = rosterLinesForViewer != null ? rosterLinesForViewer.apply(viewerId) : List.of();
            boolean yourTurn = viewerId.equals(activePlayerId);

            scheduler.runForEntity(viewerId, () -> {
                Player player = Bukkit.getPlayer(viewerId);
                if (player == null || !player.isOnline()) return;

                if (bossbarEnabled()) {
                    BossBar bar = activeBossBars.computeIfAbsent(viewerId, ignored -> {
                        BossBar created = BossBar.bossBar(Component.empty(), 1.0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
                        player.showBossBar(created);
                        return created;
                    });
                    bar.name(MINI.deserialize(turnMini));
                    bar.color(urgent ? BossBar.Color.RED
                            : (yourTurn ? BossBar.Color.GREEN : (activePlayerId == null ? BossBar.Color.PURPLE : BossBar.Color.YELLOW)));
                    bar.progress(clampedProgress);
                }

                if (tablistEnabled()) {
                    savedTabs.computeIfAbsent(viewerId, ignored ->
                            new TabSnapshot(player.playerListHeader(), player.playerListFooter(), player.playerListName()));

                    Component header = MINI.deserialize(
                            "\n<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT • " + escape(gameTitle.toUpperCase(Locale.ROOT)) + " ✦</bold></gradient>"
                                    + diffTitle + "\n" + turnMini + "\n");

                    StringBuilder footerSb = new StringBuilder("\n<gold><bold>── Match Players & Seats ──</bold></gold>\n");
                    for (String line : rosterMini) {
                        footerSb.append(line).append('\n');
                    }
                    boolean is2D = plugin.boardService() != null && plugin.boardService().uses2DMode(viewerId);
                    boolean isBedrock = plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(viewerId);
                    boolean isLegacy = plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(viewerId);
                    String slot3Label = isBedrock ? "[3] Bedrock Board"
                            : (isLegacy ? "[3] Chat Moves" : (is2D ? "[3] 2D Board" : "[3] Cards/Help"));
                    footerSb.append("\n<dark_gray>Hotbar:</dark_gray> <#FF6B6B>[1] Forfeit</#FF6B6B> <dark_gray>•</dark_gray> ")
                            .append("<#FFD43B>[2] Status/Draw</#FFD43B> <dark_gray>•</dark_gray> <#63E6BE>")
                            .append(slot3Label).append("</#63E6BE>\n");

                    String flagPrefix = plugin.flagService() != null
                            ? plugin.flagService().flagBadgeMiniForViewer(
                                    plugin.flagService().resolveCountryCode(viewerId, player.getName()), viewerId) + " "
                            : "";
                    player.sendPlayerListHeaderAndFooter(header, MINI.deserialize(footerSb.toString()));
                    player.playerListName(MINI.deserialize(
                            "<dark_gray>[</dark_gray><#FFB703>✦ " + escape(gameTitle) + "</#FFB703><dark_gray>]</dark_gray> "
                                    + flagPrefix
                                    + (yourTurn ? "<#51CF66>" : "<#74C0FC>") + escape(player.getName())
                                    + (yourTurn ? "</#51CF66>" : "</#74C0FC>")));
                }
            }, () -> { });
        }
    }

    /** Restores TabList & hides BossBar for all players in a finished/cancelled session. */
    public void clearSession(GameSession session) {
        if (session == null) return;
        for (UUID playerId : session.players()) {
            clearPlayer(playerId);
        }
    }

    public void clearPlayer(UUID playerId) {
        if (playerId == null) return;
        if (!plugin.isEnabled()) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && Bukkit.isOwnedByCurrentRegion(player)) {
                restoreNow(player);
            }
            activeBossBars.remove(playerId);
            savedTabs.remove(playerId);
            return;
        }
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null) restoreNow(player);
            else {
                activeBossBars.remove(playerId);
                savedTabs.remove(playerId);
            }
        }, () -> {
            activeBossBars.remove(playerId);
            savedTabs.remove(playerId);
        });
    }

    private void restoreNow(Player player) {
        UUID id = player.getUniqueId();
        BossBar bar = activeBossBars.remove(id);
        if (bar != null) {
            player.hideBossBar(bar);
        }
        TabSnapshot tab = savedTabs.remove(id);
        if (tab != null) {
            player.sendPlayerListHeaderAndFooter(
                    tab.header() == null ? Component.empty() : tab.header(),
                    tab.footer() == null ? Component.empty() : tab.footer());
            player.playerListName(tab.listName());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        restoreNow(event.getPlayer());
        recentToasts.keySet().removeIf(k -> k.playerId().equals(id));
    }

    @Override
    public void close() {
        for (UUID id : Set.copyOf(activeBossBars.keySet())) {
            clearPlayer(id);
        }
        for (UUID id : Set.copyOf(savedTabs.keySet())) {
            clearPlayer(id);
        }
        activeBossBars.clear();
        savedTabs.clear();
        recentToasts.clear();
    }

    private static String prettyGameName(String moduleId) {
        if (moduleId == null || moduleId.isBlank()) return "GameCraft";
        return switch (moduleId) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> capitalize(moduleId);
        };
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1).replace('-', ' ');
    }

    private static String escape(String text) {
        return text == null ? "" : MINI.escapeTags(text);
    }

    /**
     * Reflection-backed ephemeral advancement toast dispatcher modeled on {@code open-toast}'s {@code ToastSender}.
     * Works across both Paper 1.21.11 ({@code DisplayInfo(ItemStack, ...)}) and Paper 26.x
     * ({@code DisplayInfo(ItemStackTemplate, ...)}) without compile-time NMS coupling.
     */
    private static final class OpenToastPacketBridge {
        private volatile boolean initialized;
        private volatile boolean supported;

        private Method craftItemAsNmsCopy;
        private Method itemStackTemplateFromNonEmpty; // Paper 26.x only; null on 1.21.11
        private Method paperAdventureAsVanilla;
        private Object emptyVanillaComponent;
        private Class<?> advancementTypeEnum;
        private Constructor<?> displayInfoCtor;
        private Constructor<?> advancementCtor;
        private Object emptyRewards;
        private Map<String, Object> criterionMap;
        private Object requirements;
        private Constructor<?> advancementHolderCtor;
        private Constructor<?> positionedAdvancementCtor; // Paper 26.x uses PositionedAdvancement; 1.21.11 uses AdvancementHolder
        private Constructor<?> progressCtor;
        private Method progressUpdate;
        private Method progressGetCriterion;
        private Method criterionProgressGrant;
        private Method identifierFactory;
        private Constructor<?> updatePacketCtor;
        private boolean packetUsesPositioned;

        private synchronized void initIfNeeded() {
            if (initialized) return;
            initialized = true;
            try {
                String cbPkg = Bukkit.getServer().getClass().getPackageName();
                Class<?> craftItemStack = Class.forName(cbPkg + ".inventory.CraftItemStack");
                craftItemAsNmsCopy = craftItemStack.getMethod("asNMSCopy", ItemStack.class);

                Class<?> paperAdventure = Class.forName("io.papermc.paper.adventure.PaperAdventure");
                paperAdventureAsVanilla = paperAdventure.getMethod("asVanilla", Component.class);

                Class<?> nmsComp = Class.forName("net.minecraft.network.chat.Component");
                emptyVanillaComponent = nmsComp.getMethod("empty").invoke(null);

                advancementTypeEnum = Class.forName("net.minecraft.advancements.AdvancementType");
                Class<?> displayInfoClass = Class.forName("net.minecraft.advancements.DisplayInfo");

                Class<?> iconParamType;
                try {
                    Class<?> templateClass = Class.forName("net.minecraft.world.item.ItemStackTemplate");
                    Class<?> nmsItemStack = Class.forName("net.minecraft.world.item.ItemStack");
                    itemStackTemplateFromNonEmpty = templateClass.getMethod("fromNonEmptyStack", nmsItemStack);
                    iconParamType = templateClass;
                } catch (ClassNotFoundException ignored) {
                    iconParamType = Class.forName("net.minecraft.world.item.ItemStack");
                }

                displayInfoCtor = displayInfoClass.getConstructor(
                        iconParamType, nmsComp, nmsComp, Optional.class,
                        advancementTypeEnum, boolean.class, boolean.class, boolean.class);

                Class<?> rewardsClass = Class.forName("net.minecraft.advancements.AdvancementRewards");
                emptyRewards = rewardsClass.getField("EMPTY").get(null);

                Class<?> triggersClass;
                Class<?> criterionClass;
                Class<?> impossibleClass;
                try {
                    triggersClass = Class.forName("net.minecraft.advancements.triggers.CriteriaTriggers");
                    criterionClass = Class.forName("net.minecraft.advancements.triggers.Criterion");
                    impossibleClass = Class.forName("net.minecraft.advancements.triggers.ImpossibleTrigger$TriggerInstance");
                } catch (ClassNotFoundException ignored) {
                    triggersClass = Class.forName("net.minecraft.advancements.CriteriaTriggers");
                    criterionClass = Class.forName("net.minecraft.advancements.Criterion");
                    impossibleClass = Class.forName("net.minecraft.advancements.critereon.ImpossibleTrigger$TriggerInstance");
                }
                Object impossibleTrigger = triggersClass.getField("IMPOSSIBLE").get(null);
                Object triggerInstance = impossibleClass.getConstructor().newInstance();
                Constructor<?> critCtor = criterionClass.getConstructors()[0];
                Object criterion = critCtor.newInstance(impossibleTrigger, triggerInstance);
                criterionMap = Map.of("x", criterion);

                Class<?> reqClass = Class.forName("net.minecraft.advancements.AdvancementRequirements");
                requirements = reqClass.getMethod("allOf", Collection.class).invoke(null, List.of("x"));

                Class<?> advClass = Class.forName("net.minecraft.advancements.Advancement");
                advancementCtor = advClass.getConstructor(
                        Optional.class, Optional.class, rewardsClass, Map.class, reqClass, boolean.class);

                Class<?> idClass;
                try {
                    idClass = Class.forName("net.minecraft.resources.Identifier");
                } catch (ClassNotFoundException ignored) {
                    idClass = Class.forName("net.minecraft.resources.ResourceLocation");
                }
                identifierFactory = idClass.getMethod("fromNamespaceAndPath", String.class, String.class);

                Class<?> holderClass = Class.forName("net.minecraft.advancements.AdvancementHolder");
                advancementHolderCtor = holderClass.getConstructor(idClass, advClass);

                Class<?> progressClass = Class.forName("net.minecraft.advancements.AdvancementProgress");
                progressCtor = progressClass.getConstructor();
                progressUpdate = progressClass.getMethod("update", reqClass);
                progressGetCriterion = progressClass.getMethod("getCriterion", String.class);
                Class<?> critProgClass = Class.forName("net.minecraft.advancements.CriterionProgress");
                criterionProgressGrant = critProgClass.getMethod("grant");

                Class<?> packetClass = Class.forName("net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket");
                try {
                    Class<?> posClass = Class.forName(
                            "net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket$PositionedAdvancement");
                    positionedAdvancementCtor = posClass.getConstructor(holderClass, float.class, float.class);
                    updatePacketCtor = packetClass.getConstructor(
                            boolean.class, Collection.class, Set.class, Map.class, boolean.class);
                    packetUsesPositioned = true;
                } catch (ClassNotFoundException | NoSuchMethodException ignored) {
                    for (Constructor<?> ctor : packetClass.getConstructors()) {
                        if (ctor.getParameterCount() >= 4) {
                            updatePacketCtor = ctor;
                            break;
                        }
                    }
                    packetUsesPositioned = false;
                }
                supported = updatePacketCtor != null;
            } catch (Throwable ignored) {
                supported = false;
            }
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void sendAdvancementToast(Player player, ItemStack icon, Component text, String frame) {
            initIfNeeded();
            if (!supported) return;
            try {
                Object nmsStack = craftItemAsNmsCopy.invoke(null, icon);
                Object displayIcon = itemStackTemplateFromNonEmpty != null
                        ? itemStackTemplateFromNonEmpty.invoke(null, nmsStack)
                        : nmsStack;
                Object vanillaTitle = paperAdventureAsVanilla.invoke(null, text);
                String enumName = switch (frame) {
                    case "challenge", "victory" -> "CHALLENGE";
                    case "goal", "turn" -> "GOAL";
                    default -> "TASK";
                };
                Object advType = Enum.valueOf((Class<Enum>) advancementTypeEnum, enumName);
                Object displayInfo = displayInfoCtor.newInstance(
                        displayIcon, vanillaTitle, emptyVanillaComponent, Optional.empty(),
                        advType, true, false, true);
                Object advancement = advancementCtor.newInstance(
                        Optional.empty(), Optional.of(displayInfo), emptyRewards,
                        criterionMap, requirements, false);
                Object id = identifierFactory.invoke(null, "gamecraft", UUID.randomUUID().toString());
                Object holder = advancementHolderCtor.newInstance(id, advancement);
                Object entry = packetUsesPositioned
                        ? positionedAdvancementCtor.newInstance(holder, 0f, 0f)
                        : holder;

                Object progress = progressCtor.newInstance();
                progressUpdate.invoke(progress, requirements);
                Object critProg = progressGetCriterion.invoke(progress, "x");
                if (critProg != null) criterionProgressGrant.invoke(critProg);

                Object grantPkt = updatePacketCtor.getParameterCount() == 5
                        ? updatePacketCtor.newInstance(false, List.of(entry), Set.of(), Map.of(id, progress), true)
                        : updatePacketCtor.newInstance(false, List.of(entry), Set.of(), Map.of(id, progress));
                Object removePkt = updatePacketCtor.getParameterCount() == 5
                        ? updatePacketCtor.newInstance(false, List.of(), Set.of(id), Map.of(), false)
                        : updatePacketCtor.newInstance(false, List.of(), Set.of(id), Map.of());

                Object entityPlayer = player.getClass().getMethod("getHandle").invoke(player);
                Object connection = entityPlayer.getClass().getField("connection").get(entityPlayer);
                Method send = null;
                for (Method m : connection.getClass().getMethods()) {
                    if (m.getName().equals("send") && m.getParameterCount() == 1) {
                        send = m;
                        break;
                    }
                }
                if (send != null) {
                    send.invoke(connection, grantPkt);
                    send.invoke(connection, removePkt);
                }
            } catch (Throwable ignored) {
                // Never disrupt gameplay if server internals differ.
            }
        }
    }
}
