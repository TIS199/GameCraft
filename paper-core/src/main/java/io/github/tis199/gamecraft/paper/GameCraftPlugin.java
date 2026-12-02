package io.github.tis199.gamecraft.paper;

import io.github.tis199.gamecraft.api.GameCraftServices;
import io.github.tis199.gamecraft.mod.manifest.ManifestData;
import io.github.tis199.gamecraft.mod.manifest.ManifestService;
import io.github.tis199.gamecraft.paper.ai.AiServiceImpl;
import io.github.tis199.gamecraft.paper.command.GameCraftCommand;
import io.github.tis199.gamecraft.paper.furniture.FurnitureManager;
import io.github.tis199.gamecraft.paper.integration.BStatsMetricsService;
import io.github.tis199.gamecraft.paper.integration.BedrockBridge;
import io.github.tis199.gamecraft.paper.integration.BetterChatFlagService;
import io.github.tis199.gamecraft.paper.integration.DiscordSrvHook;
import io.github.tis199.gamecraft.paper.integration.LuckPermsService;
import io.github.tis199.gamecraft.paper.integration.MatchChatService;
import io.github.tis199.gamecraft.paper.integration.MultiverseWorldService;
import io.github.tis199.gamecraft.paper.integration.PlaceholderIntegration;
import io.github.tis199.gamecraft.paper.integration.ViaVersionBridge;
import io.github.tis199.gamecraft.paper.menu.DialogMenuService;
import io.github.tis199.gamecraft.paper.menu.LegacyChatBoardRenderer;
import io.github.tis199.gamecraft.paper.menu.PaperBoard2DRenderer;
import io.github.tis199.gamecraft.paper.menu.PaperFeatureDialogs;
import io.github.tis199.gamecraft.paper.module.GameModuleManager;
import io.github.tis199.gamecraft.paper.platform.PaperGameCraftServices;
import io.github.tis199.gamecraft.paper.platform.PaperScheduler;
import io.github.tis199.gamecraft.paper.proxy.ProxyMessagingService;
import io.github.tis199.gamecraft.paper.resourcepack.ResourcePackService;
import io.github.tis199.gamecraft.paper.session.GameBoardServiceImpl;
import io.github.tis199.gamecraft.paper.session.GameRoomManager;
import io.github.tis199.gamecraft.paper.session.GameSessionManagerImpl;
import io.github.tis199.gamecraft.paper.session.MatchBehaviorGuard;
import io.github.tis199.gamecraft.paper.session.MatchHudService;
import io.github.tis199.gamecraft.paper.storage.JdbcStorageService;
import io.github.tis199.gamecraft.paper.text.GameCraftMiniMessage;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class GameCraftPlugin extends JavaPlugin implements Listener {
    private ExecutorService ioExecutor;
    private GameCraftMiniMessage miniMessage;
    private JdbcStorageService storage;
    private ManifestService manifestService;
    private AiServiceImpl aiService;
    private GameModuleManager moduleManager;
    private FurnitureManager furniture;
    private GameSessionManagerImpl sessionManager;
    private DialogMenuService dialogMenuService;
    private PaperBoard2DRenderer board2DRenderer;
    private PaperFeatureDialogs featureDialogs;
    private GameRoomManager roomManager;
    private GameBoardServiceImpl boardService;
    private MatchHudService hudService;
    private BetterChatFlagService flagService;
    private MatchChatService matchChatService;
    private BedrockBridge bedrockBridge;
    private LuckPermsService luckPerms;
    private ViaVersionBridge viaVersion;
    private MultiverseWorldService worldService;
    private MatchBehaviorGuard behaviorGuard;
    private DiscordSrvHook discordSrv;
    private LegacyChatBoardRenderer legacyChatRenderer;
    private ProxyMessagingService proxyService;
    private ResourcePackService resourcePackService;
    private PaperGameCraftServices services;
    private GameCraftCommand command;
    private PlaceholderIntegration placeholderIntegration;
    private BStatsMetricsService metricsService;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getDataFolder().mkdirs();
        ioExecutor = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "GameCraft-IO");
            thread.setDaemon(true);
            return thread;
        });

        try {
            storage = new JdbcStorageService(this, ioExecutor);
            storage.initialize();
        } catch (Exception exception) {
            getLogger().severe("Could not initialize GameCraft storage: " + exception.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        miniMessage = new GameCraftMiniMessage(this);

        String manifestUrl = getConfig().getString("manifest.url", ManifestService.DEFAULT_MANIFEST_URL);
        boolean allowCustomHosts = getConfig().getBoolean("manifest.allow-custom-hosts", false);
        manifestService = new ManifestService(manifestUrl, allowCustomHosts, ioExecutor, getLogger());

        aiService = new AiServiceImpl(this, ioExecutor);
        PaperScheduler scheduler = new PaperScheduler(this);
        luckPerms = new LuckPermsService(this);
        viaVersion = new ViaVersionBridge(this);
        bedrockBridge = new BedrockBridge(this, scheduler);
        flagService = new BetterChatFlagService(this, storage);
        hudService = new MatchHudService(this, scheduler);
        sessionManager = new GameSessionManagerImpl(this, scheduler);
        board2DRenderer = new PaperBoard2DRenderer(this, scheduler);
        boardService = new GameBoardServiceImpl(this, sessionManager, scheduler);
        furniture = new FurnitureManager(this, scheduler, sessionManager);
        dialogMenuService = new DialogMenuService(this, scheduler);
        featureDialogs = new PaperFeatureDialogs(this, dialogMenuService);
        legacyChatRenderer = new LegacyChatBoardRenderer(this);
        services = new PaperGameCraftServices(scheduler, dialogMenuService, furniture, storage, aiService, sessionManager, boardService);
        worldService = new MultiverseWorldService(this);
        behaviorGuard = new MatchBehaviorGuard(this);
        discordSrv = new DiscordSrvHook(this);
        roomManager = new GameRoomManager(this, sessionManager, furniture);
        getServer().getPluginManager().registerEvents(roomManager, this);
        matchChatService = new MatchChatService(this, scheduler);
        proxyService = new ProxyMessagingService(this, scheduler);
        resourcePackService = new ResourcePackService(this);
        getServer().getPluginManager().registerEvents(this, this);

        command = new GameCraftCommand(this, furniture, sessionManager, dialogMenuService, roomManager);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(command.buildCommand(),
                        "GameCraft core, 2D/3D dialog lobby, flags, leaderboards, furniture, modules, and updates.",
                        List.of("gc")));

        moduleManager = new GameModuleManager(this, services, ioExecutor);
        moduleManager.loadCachedModules();
        moduleManager.checkRegistryAsync();

        if (getConfig().getBoolean("manifest.enabled", true)) {
            manifestService.refreshAsync().thenAccept(opt -> opt.ifPresent(this::onManifestLoaded));
        }

        boolean papiEnabled = getServer().getPluginManager().isPluginEnabled("PlaceholderAPI");
        if (papiEnabled) {
            placeholderIntegration = new PlaceholderIntegration(this);
            placeholderIntegration.register();
            getLogger().info("PlaceholderAPI integration enabled.");
        }

        metricsService = new BStatsMetricsService(this);

        getLogger().info("GameCraft core " + getPluginMeta().getVersion()
                + " enabled [Hooks: LuckPerms=" + luckPerms.isHooked()
                + ", PAPI=" + papiEnabled
                + ", Via=" + viaVersion.summaryLabel()
                + ", Multiverse=" + (worldService.isMultiverseHooked() ? "v" + worldService.multiverseMajorVersion() : "no")
                + ", DiscordSRV=" + discordSrv.isHooked()
                + ", WorldGuard=" + behaviorGuard.isWorldGuardPresent()
                + ", VentureChat=" + matchChatService.isVentureChatHooked()
                + ", BetterChat=" + flagService.isBetterChatInstalled()
                + ", ThirdPartyModules=" + getConfig().getBoolean("modules.third-party.enabled", false) + "].");
    }

    private void onManifestLoaded(ManifestData data) {
        if (resourcePackService != null) {
            resourcePackService.onManifestLoaded();
        }
        String current = getPluginMeta().getVersion();
        if (manifestService.isUpdateAvailable(current)) {
            getLogger().info("A newer GameCraft version (" + data.latestCoreVersion()
                    + ") is available in manifest.xml! Run /gc update core to stage it.");
        }
        if (getConfig().getBoolean("updates.auto-download-modules", false)) {
            boolean reqHash = getConfig().getBoolean("updates.require-checksum", false);
            for (String id : moduleManager.enabledIds()) {
                if (GameModuleManager.isOfficialId(id) && moduleManager.getModule(id).isEmpty()) {
                    manifestService.downloadModuleAsync(id, "latest", getDataFolder().toPath().resolve("modules"), reqHash)
                            .thenAccept(res -> getLogger().info(res.message()));
                }
            }
        }
    }

    @EventHandler
    public void onPlayerJoinNotices(PlayerJoinEvent event) {
        if (!getConfig().getBoolean("manifest.enabled", true)) return;
        Player player = event.getPlayer();
        boolean isAdmin = luckPerms != null ? luckPerms.hasPermission(player, "gamecraft.admin") : player.hasPermission("gamecraft.admin");
        String current = getPluginMeta().getVersion();
        player.getScheduler().runDelayed(this, task -> {
            if (!player.isOnline()) return;
            if (isAdmin && getConfig().getBoolean("updates.remind-admins-on-join", true)
                    && manifestService.isUpdateAvailable(current)) {
                String latest = manifestService.cached().map(ManifestData::latestCoreVersion).orElse("latest");
                player.sendMessage(miniMessage.parse(
                        "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft Update</bold></gradient><dark_gray>]</dark_gray> "
                                + "<#FFD43B>Version " + miniMessage.escape(latest) + " is available</#FFD43B> <gray>(running "
                                + miniMessage.escape(current) + ")</gray> ", player)
                        .append(miniMessage.parse("<#51CF66><bold>[Download Update]</bold></#51CF66>", player)
                                .clickEvent(ClickEvent.runCommand("/gc update core"))));
            }
            if (getConfig().getBoolean("manifest.show-announcements", true)) {
                for (ManifestData.Announcement a : manifestService.activeAnnouncementsFor(current, isAdmin, player.getUniqueId(), true)) {
                    String color = switch (a.level().toLowerCase(Locale.ROOT)) {
                        case "critical" -> "#FF6B6B";
                        case "warning" -> "#FFD43B";
                        default -> "#63E6BE";
                    };
                    var msg = miniMessage.parse("<dark_gray>[</dark_gray><" + color + "><bold>✦ "
                            + miniMessage.escape(a.title().isBlank() ? "GameCraft News" : a.title())
                            + "</bold></" + color + "><dark_gray>]</dark_gray> <#E9ECEF>"
                            + miniMessage.escape(a.message()) + "</#E9ECEF>", player);
                    if (isSafeHttpUrl(a.url())) {
                        msg = msg.append(miniMessage.parse(" <#74C0FC>[Link]</#74C0FC>", player)
                                .clickEvent(ClickEvent.openUrl(a.url().trim())));
                    }
                    player.sendMessage(msg);
                }
            }
        }, null, 60L);
    }

    private static boolean isSafeHttpUrl(String url) {
        if (url == null || url.isBlank()) return false;
        String trimmed = url.trim().toLowerCase(Locale.ROOT);
        return trimmed.startsWith("https://") || trimmed.startsWith("http://");
    }

    @EventHandler
    public void onPlayerQuitNotices(PlayerQuitEvent event) {
        if (manifestService != null) manifestService.clearPlayer(event.getPlayer().getUniqueId());
    }

    @Override
    public void onDisable() {
        if (placeholderIntegration != null) {
            try { placeholderIntegration.unregister(); } catch (Throwable ignored) { }
            placeholderIntegration = null;
        }
        if (sessionManager != null) sessionManager.close();
        if (matchChatService != null) matchChatService.close();
        if (hudService != null) hudService.close();
        if (boardService != null) boardService.close();
        if (luckPerms != null) luckPerms.close();
        if (proxyService != null) proxyService.close();
        if (resourcePackService != null) resourcePackService.close();
        if (furniture != null) furniture.close();

        // Drain async IO workers before tearing down storage/HTTP/modules so in-flight writes finish cleanly.
        if (ioExecutor != null) {
            ioExecutor.shutdown();
            try {
                if (!ioExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                    ioExecutor.shutdownNow();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                ioExecutor.shutdownNow();
            }
        }

        if (moduleManager != null) moduleManager.close();
        if (aiService != null) aiService.close();
        if (storage != null) storage.close();
        if (metricsService != null) {
            metricsService.close();
            metricsService = null;
        }
    }

    public void reloadGameCraft() {
        reloadConfig();
        if (manifestService != null) {
            manifestService.reconfigure(
                    getConfig().getString("manifest.url", ManifestService.DEFAULT_MANIFEST_URL),
                    getConfig().getBoolean("manifest.allow-custom-hosts", false));
            if (getConfig().getBoolean("manifest.enabled", true)) {
                manifestService.refreshAsync().thenAccept(opt -> opt.ifPresent(this::onManifestLoaded));
            }
        }
        if (resourcePackService != null) {
            resourcePackService.reload();
        }
        if (proxyService != null) {
            proxyService.reloadSecret();
        }
        if (moduleManager != null) {
            if (sessionManager == null || sessionManager.getActiveSessions().isEmpty()) {
                moduleManager.reloadModules();
            }
            moduleManager.checkRegistryAsync();
        }
        getLogger().info("Configuration reloaded.");
    }

    public GameCraftMiniMessage miniMessage() { return miniMessage; }
    public GameModuleManager moduleManager() { return moduleManager; }
    public FurnitureManager furniture() { return furniture; }
    public GameCraftServices services() { return services; }
    public JdbcStorageService storage() { return storage; }
    public ManifestService manifestService() { return manifestService; }
    public AiServiceImpl aiService() { return aiService; }
    public GameBoardServiceImpl boardService() { return boardService; }
    public PaperBoard2DRenderer board2DRenderer() { return board2DRenderer; }
    public PaperFeatureDialogs featureDialogs() { return featureDialogs; }
    public GameCraftCommand command() { return command; }
    public BedrockBridge bedrockBridge() { return bedrockBridge; }
    public BetterChatFlagService flagService() { return flagService; }
    public MatchChatService matchChatService() { return matchChatService; }
    public ResourcePackService resourcePackService() { return resourcePackService; }
    public ProxyMessagingService proxyService() { return proxyService; }
    public GameRoomManager roomManager() { return roomManager; }
    public MatchHudService hudService() { return hudService; }
    public LuckPermsService luckPerms() { return luckPerms; }
    public ViaVersionBridge viaVersion() { return viaVersion; }
    public MultiverseWorldService worldService() { return worldService; }
    public MatchBehaviorGuard behaviorGuard() { return behaviorGuard; }
    public DiscordSrvHook discordSrv() { return discordSrv; }
    public LegacyChatBoardRenderer legacyChatRenderer() { return legacyChatRenderer; }
    public BStatsMetricsService metricsService() { return metricsService; }
    public GameSessionManagerImpl sessionManager() { return sessionManager; }
}
