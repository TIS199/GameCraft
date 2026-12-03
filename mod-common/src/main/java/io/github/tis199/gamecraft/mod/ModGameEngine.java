package io.github.tis199.gamecraft.mod;

import io.github.tis199.gamecraft.api.AiService;
import io.github.tis199.gamecraft.api.FurnitureService;
import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameBoardService;
import io.github.tis199.gamecraft.api.GameCraftServices;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameScheduler;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionManager;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuService;
import io.github.tis199.gamecraft.api.StorageService;
import io.github.tis199.gamecraft.mod.config.RouletteSetup;
import io.github.tis199.gamecraft.mod.compat.ModLuckPermsBridge;
import io.github.tis199.gamecraft.mod.compat.ViaProtocolSupport;
import io.github.tis199.gamecraft.mod.config.ModConfig;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.mod.manifest.ManifestData;
import io.github.tis199.gamecraft.mod.manifest.ManifestService;
import io.github.tis199.gamecraft.mod.module.ModModuleManager;
import io.github.tis199.gamecraft.mod.service.ModAiService;
import io.github.tis199.gamecraft.mod.service.ModScheduler;
import io.github.tis199.gamecraft.mod.service.ModStorageService;
import io.github.tis199.gamecraft.mod.session.ModBoardService;
import io.github.tis199.gamecraft.mod.session.ModRoomManager;
import io.github.tis199.gamecraft.mod.session.ModSessionManager;
import io.github.tis199.gamecraft.mod.stats.ModDatabaseStore;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Central GameCraft server engine shared by Fabric and NeoForge server mods.
 * Handles modules, furniture, sessions, rooms, 2D Rhea Dialogs, 3D mod protocol, standalone
 * country flags (GameCraft-only), standalone Match Chat channels, ELO/Win Leaderboards,
 * and manifest.xml updates/announcements/resource packs.
 */
public final class ModGameEngine implements GameCraftServices, AutoCloseable {
    private static final String PREFIX =
            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft</bold></gradient><dark_gray>]</dark_gray> ";
    public static final List<String> DEFAULT_OFFICIAL_GAMES = List.of(
            "chess", "checkers", "ludo", "chinese-checkers", "monopoly", "uno", "solitaire", "sudoku", "blackjack", "roulette");

    private final ModPlatform platform;
    private final ExecutorService asyncPool;
    private final ModConfig config;
    private final ModScheduler scheduler;
    private final ModStorageService storage;
    private final ModDatabaseStore database;
    private final ManifestService manifestService;
    private final ModAiService ai;
    private final ModFurnitureManager furniture;
    private final ModSessionManager sessions;
    private final ModBoardService boards;
    private final ModRoomManager rooms;
    private final ModModuleManager modules;
    private final Set<UUID> matchChatEnabled = ConcurrentHashMap.newKeySet();
    private final Set<UUID> pendingPackPrompts = ConcurrentHashMap.newKeySet();
    private volatile boolean coreStarted;
    private volatile boolean furnitureLoaded;
    private int tickCounter;

    public ModGameEngine(ModPlatform platform) {
        this.platform = platform;
        this.asyncPool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "GameCraft-Mod-IO");
            t.setDaemon(true);
            return t;
        });
        this.config = new ModConfig(platform.configDir());
        this.scheduler = new ModScheduler(platform, asyncPool);
        this.storage = new ModStorageService(platform.configDir(), asyncPool);
        this.database = new ModDatabaseStore(platform.configDir(), asyncPool);
        this.manifestService = new ManifestService(config.manifestUrl(), config.manifestAllowCustomHosts(), asyncPool, platform.logger());
        this.ai = new ModAiService();
        this.furniture = new ModFurnitureManager(platform);
        this.sessions = new ModSessionManager(platform, config, furniture);
        this.boards = new ModBoardService(platform, config, sessions, furniture);
        this.rooms = new ModRoomManager(platform, sessions, furniture, boards);
        this.modules = new ModModuleManager(platform.configDir(), config, this, platform.logger());
        this.boards.attachDatabase(database);
        this.sessions.attach(modules, boards);
        this.sessions.attachFeatures(database, this::onMultiplayerMatchStart, this::onMatchEnd, this::onPlayerLeaveMatch);
    }

    /** Loads modules &amp; manifest immediately during SERVER_STARTING (before singleplayer/LAN clients connect). */
    public void startCore() {
        if (coreStarted) return;
        coreStarted = true;
        modules.loadAllModules();
        if (config.manifestEnabled()) {
            manifestService.refreshAsync().thenAccept(opt -> opt.ifPresent(this::onManifestLoaded));
        }
        platform.logger().info("GameCraft " + platform.platformName() + " server core ready ("
                + modules.loadedModules().size() + " module(s) loaded; 2D Rhea Dialogs + 3D Mod Protocol + Custom Icons + Flags + Leaderboards).");
    }

    /** Loads persisted world furniture once server worlds are initialized (SERVER_STARTED). */
    public void onServerStarted() {
        if (!coreStarted) startCore();
        if (furnitureLoaded) return;
        furnitureLoaded = true;
        furniture.loadPersisted();
    }

    public void start() {
        startCore();
        onServerStarted();
    }

    private void onManifestLoaded(ManifestData data) {
        if (manifestService.isUpdateAvailable(platform.version())) {
            platform.logger().info("A newer GameCraft version (" + data.latestCoreVersion()
                    + ") is available in manifest.xml! Run /gc update core to download it.");
        }
        // Fulfill any deferred resource pack prompts for unmodded players who joined before manifest finished loading
        if (!pendingPackPrompts.isEmpty() && config.resourcePackEnabled() && config.resourcePackPromptOnJoin()) {
            List<UUID> waiting = List.copyOf(pendingPackPrompts);
            pendingPackPrompts.clear();
            platform.runMainThread(() -> {
                for (UUID pid : waiting) {
                    if (!platform.isOnline(pid) || boards.isBedrockPlayer(pid)) continue;
                    if (config.resourcePackSkipIfModded() && boards.isClientModReady(pid)) continue;
                    pushConfiguredResourcePack(pid);
                }
            });
        }
        if (config.autoDownloadModules()) {
            Path modDir = platform.configDir().resolve("modules");
            Set<String> disabled = Set.copyOf(config.disabledGames().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
            List<String> targets = (!config.enabledGames().isEmpty() || !config.autoLoadAllModules())
                    ? config.enabledGames()
                    : data.modules().stream().map(ManifestData.ModuleCatalogEntry::id).filter(id -> !disabled.contains(id)).toList();
            for (String id : targets) {
                if (modules.getModule(id).isEmpty()) {
                    manifestService.downloadModuleAsync(id, "latest", modDir, config.requireUpdateChecksum())
                            .thenAccept(res -> platform.logger().info(res.message()));
                }
            }
        }
    }

    @Override public GameScheduler scheduler() { return scheduler; }
    @Override public MenuService menus() { return (p, m, c) -> { }; }
    @Override public FurnitureService furniture() { return furniture; }
    @Override public StorageService storage() { return storage; }
    @Override public AiService ai() { return ai; }
    @Override public GameSessionManager sessions() { return sessions; }
    @Override public GameBoardService boards() { return boards; }

    public ModConfig config() { return config; }
    public ModDatabaseStore database() { return database; }
    public ManifestService manifestService() { return manifestService; }
    public ModFurnitureManager furnitureManager() { return furniture; }
    public ModSessionManager sessionManager() { return sessions; }
    public ModBoardService boardService() { return boards; }
    public ModRoomManager roomManager() { return rooms; }
    public ModModuleManager moduleManager() { return modules; }

    // ---- Player Lifecycle & Standalone Match Chat ----

    public void onPlayerJoin(UUID playerId) {
        onPlayerJoin(playerId, null);
    }

    public void onPlayerJoin(UUID playerId, String playerName) {
        String resolvedName = (playerName != null && !playerName.isBlank()) ? playerName : platform.playerName(playerId);
        database.loadOrCreateProfile(playerId, resolvedName);
        platform.runDelayedTicks(20L, () -> {
            if (platform.isOnline(playerId)) furniture.sync(playerId);
        });
        // Push Java resource pack prompt (from manifest.xml by default) to unmodded Java players
        if (config.resourcePackEnabled() && config.resourcePackPromptOnJoin()) {
            platform.runDelayedTicks(35L, () -> {
                if (!platform.isOnline(playerId) || boards.isBedrockPlayer(playerId)) return;
                if (config.resourcePackSkipIfModded() && boards.isClientModReady(playerId)) return;
                if (!pushConfiguredResourcePack(playerId) && "manifest".equalsIgnoreCase(config.resourcePackSource())
                        && manifestService.cached().isEmpty()) {
                    pendingPackPrompts.add(playerId);
                }
            });
        }
        // Admin update reminder & active manifest announcements
        if (config.manifestEnabled()) {
            platform.runDelayedTicks(60L, () -> {
                if (!platform.isOnline(playerId)) return;
                boolean isAdmin = isAdmin(playerId);
                String current = platform.version();
                if (isAdmin && config.remindAdminsOnJoin() && manifestService.isUpdateAvailable(current)) {
                    String latest = manifestService.cached().map(ManifestData::latestCoreVersion).orElse("latest");
                    platform.sendClickableChat(playerId,
                            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft Update</bold></gradient><dark_gray>]</dark_gray> "
                                    + "<#FFD43B>Version " + esc(latest) + " is available</#FFD43B> <gray>(running " + esc(current) + ")</gray> ",
                            "<#51CF66><bold>[Download Update]</bold></#51CF66>",
                            "/gc update core",
                            "<#E9ECEF>Click to download GameCraft v" + esc(latest) + " from manifest.xml</#E9ECEF>");
                }
                if (config.manifestShowAnnouncements()) {
                    for (ManifestData.Announcement a : manifestService.activeAnnouncementsFor(current, isAdmin, playerId, true)) {
                        String col = switch (a.level().toLowerCase(Locale.ROOT)) {
                            case "critical" -> "#FF6B6B";
                            case "warning" -> "#FFD43B";
                            default -> "#63E6BE";
                        };
                        String line = "<dark_gray>[</dark_gray><" + col + "><bold>✦ "
                                + esc(a.title().isBlank() ? "GameCraft News" : a.title())
                                + "</bold></" + col + "><dark_gray>]</dark_gray> <#E9ECEF>" + esc(a.message()) + "</#E9ECEF>";
                        if (a.url() != null && !a.url().isBlank()) {
                            platform.sendUrlChat(playerId, line + " ", "<#74C0FC>[Link]</#74C0FC>", a.url(), "<gray>Open " + esc(a.url()) + "</gray>");
                        } else {
                            platform.sendChat(playerId, line);
                        }
                    }
                }
            });
        }
    }

    public void onPlayerQuit(UUID playerId) {
        matchChatEnabled.remove(playerId);
        pendingPackPrompts.remove(playerId);
        manifestService.clearPlayer(playerId);
        rooms.onPlayerQuit(playerId);
        sessions.onPlayerQuit(playerId);
        boards.onPlayerQuit(playerId);
    }

    /** Returns true if combat between {@code attackerId} and {@code victimId} must be cancelled. */
    public boolean handlePlayerCombat(UUID attackerId, UUID victimId) {
        if (!config.preventCombatInMatch()) return false;
        return (attackerId != null && sessions.inGame(attackerId))
                || (victimId != null && sessions.inGame(victimId));
    }

    /** Restores saved inventory and cleanly removes/forfeits a player who dies mid-match. */
    public void handlePlayerDeath(UUID playerId) {
        if (playerId == null) return;
        sessions.onPlayerDeath(playerId);
    }

    /** Tracks whether a vanilla Java player accepted or declined the GameCraft resource pack for icon fallbacks. */
    public void handleResourcePackStatus(UUID playerId, boolean accepted) {
        boards.setResourcePackAccepted(playerId, accepted);
    }

    /** Periodic main-thread tick (invoked by Fabric/NeoForge every 10 server ticks) enforcing world-change policies &amp; 3D scene sync. */
    public void tick() {
        tickCounter++;
        if (tickCounter % 4 == 0) {
            boards.syncNearbyScenesForAll();
        }
        if (!config.endMatchOnWorldChange()) return;
        List<GameSession> active = sessions.getActiveSessions();
        if (active.isEmpty()) return;
        for (GameSession session : active) {
            if (session.state() != GameSessionState.IN_PROGRESS) continue;
            UUID originWorld = session.origin().worldId();
            for (UUID pid : session.players()) {
                if (!platform.isOnline(pid)) continue;
                UUID currentWorld = platform.playerWorldId(pid);
                if (currentWorld != null && !currentWorld.equals(originWorld)) {
                    sessions.onPlayerLeftDimension(session, pid);
                    break;
                }
            }
        }
    }

    private void onMultiplayerMatchStart(GameSession session) {
        if (!config.autoMatchChatEnabled() || session == null || session.players().size() < 2) return;
        String gameName = pretty(session.moduleId());
        String globalPrefix = config.globalChatPrefix();
        for (UUID pid : session.players()) {
            matchChatEnabled.add(pid);
            platform.runMainThread(() -> {
                if (!platform.isOnline(pid)) return;
                platform.sendChat(pid,
                        "<dark_gray>[</dark_gray><#63E6BE><bold>✦ Match Chat</bold></#63E6BE><dark_gray>]</dark_gray> "
                                + "<#E9ECEF>Switched to private <#FFD43B>" + esc(gameName)
                                + "</#FFD43B> match channel. Prefix with <#74C0FC>" + esc(globalPrefix)
                                + "</#74C0FC> for global chat or use <#74C0FC>/gc chat</#74C0FC> to toggle.</#E9ECEF>");
            });
        }
    }

    private void onPlayerLeaveMatch(UUID playerId) {
        if (playerId != null && matchChatEnabled.remove(playerId)) {
            platform.runMainThread(() -> {
                if (platform.isOnline(playerId)) {
                    platform.sendChat(playerId,
                            "<dark_gray>[</dark_gray><#63E6BE><bold>✦ Match Chat</bold></#63E6BE><dark_gray>]</dark_gray> "
                                    + "<#ADB5BD>Returned to normal chat.</#ADB5BD>");
                }
            });
        }
    }

    private void onMatchEnd(GameSession session) {
        if (session == null) return;
        for (UUID pid : session.players()) {
            if (matchChatEnabled.remove(pid)) {
                platform.runMainThread(() -> {
                    if (platform.isOnline(pid)) {
                        platform.sendChat(pid,
                                "<dark_gray>[</dark_gray><#63E6BE><bold>✦ Match Chat</bold></#63E6BE><dark_gray>]</dark_gray> "
                                        + "<#ADB5BD>Match ended — returned to normal chat.</#ADB5BD>");
                    }
                });
            }
        }
    }

    /**
     * Standalone Match Chat interceptor for Fabric &amp; NeoForge.
     * Returns {@code true} if the message was intercepted and delivered strictly to the player's active
     * multiplayer match channel (so the loader should cancel global broadcast).
     * NEVER touches chat for players outside an active match or in global chat mode!
     */
    public boolean onPlayerChat(UUID senderId, String rawMessage) {
        if (senderId == null || rawMessage == null || !matchChatEnabled.contains(senderId)) return false;
        GameSession session = sessions.getPlayerSession(senderId)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS && s.players().size() >= 2)
                .orElse(null);
        if (session == null) {
            matchChatEnabled.remove(senderId);
            return false;
        }
        String globalPrefix = config.globalChatPrefix();
        if (!globalPrefix.isEmpty() && rawMessage.startsWith(globalPrefix)
                && !rawMessage.substring(globalPrefix.length()).isBlank()) {
            return false; // Let normal server chat broadcast the global message
        }
        String gameName = pretty(session.moduleId());
        String senderName = platform.playerName(senderId);
        platform.runMainThread(() -> {
            for (UUID memberId : session.players()) {
                if (!platform.isOnline(memberId)) continue;
                boolean viewerBedrock = boards.isBedrockPlayer(memberId);
                String flaggedSender = sessions.formatFlaggedPlayer(senderId, senderName, viewerBedrock);
                platform.sendChat(memberId,
                        "<dark_gray>[</dark_gray><#63E6BE><bold>✦ " + esc(gameName) + "</bold></#63E6BE><dark_gray>]</dark_gray> "
                                + flaggedSender + "<dark_gray>:</dark_gray> <#F8F9FA>" + esc(rawMessage) + "</#F8F9FA>");
            }
        });
        return true;
    }

    private boolean pushConfiguredResourcePack(UUID playerId) {
        if (!config.resourcePackEnabled() || boards.isBedrockPlayer(playerId)) return false;
        String source = config.resourcePackSource().trim().toLowerCase(Locale.ROOT);
        if ("disabled".equals(source) || "none".equals(source)) return false;
        String url = "";
        String sha1 = "";
        boolean req = config.resourcePackRequired();
        String prompt = config.resourcePackPrompt();
        if ("manifest".equals(source)) {
            ManifestData data = manifestService.cached().orElse(null);
            if (data != null && data.javaResourcePack() != null && data.javaResourcePack().hasValidUrl()) {
                url = data.javaResourcePack().url().trim();
                sha1 = data.javaResourcePack().sha1() == null ? "" : data.javaResourcePack().sha1().trim();
                req = req || data.javaResourcePack().required();
                if (prompt == null || prompt.isBlank()) prompt = data.javaResourcePack().prompt();
            }
        }
        if (url.isBlank()) {
            url = config.resourcePackPublicUrl().trim();
            sha1 = config.resourcePackSha1().trim();
        }
        if (url.isBlank() || (!url.startsWith("https://") && !url.startsWith("http://"))) return false;
        platform.sendResourcePackPrompt(playerId, url, sha1, req,
                prompt == null || prompt.isBlank() ? "Download the GameCraft 2D Boards & Flags resource pack?" : prompt);
        return true;
    }

    /** Returns true if breaking the block must be cancelled. */
    public boolean handleBlockBreak(UUID playerId, UUID worldId, int x, int y, int z, boolean sneaking) {
        if (sessions.inGame(playerId)) return true;
        UUID furnId = furniture.furnitureAt(worldId, x, y, z);
        if (furnId == null) return false;
        if (sneaking && isAdmin(playerId)) {
            furniture.remove(furnId);
            tell(playerId, "<#51CF66>✓ Removed GameCraft furniture.</#51CF66>");
            return true;
        }
        tell(playerId, "<#FFD43B>GameCraft furniture is protected. Admins can sneak-break or run /gc furniture remove.</#FFD43B>");
        return true;
    }

    /** Returns true if right-clicking a block was handled by GameCraft. */
    public boolean handleBlockUse(UUID playerId, UUID worldId, int x, int y, int z) {
        if (sessions.inGame(playerId)) return true;
        UUID furnId = furniture.furnitureAt(worldId, x, y, z);
        if (furnId == null) return false;
        String type = furniture.furnitureTypeAt(worldId, x, y, z);
        if ("chair".equals(type)) {
            furniture.sit(playerId, furnId);
            return true;
        }
        if ("table".equals(type)) {
            openLobbyDialog(playerId);
            return true;
        }
        return false;
    }

    /** Places a furniture item right-clicked on top of a block (returns true if consumed/handled). */
    public boolean handleFurnitureItemUse(UUID playerId, String kind, String gameId, UUID worldId, int x, int y, int z) {
        if (sessions.inGame(playerId)) return true;
        if (!isAdmin(playerId)) {
            tell(playerId, "<#FF6B6B>Only operators can place GameCraft furniture.</#FF6B6B>");
            return true;
        }
        try {
            ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
            GameLocation loc = new GameLocation(worldId, x, y, z);
            if ("table".equals(kind)) {
                furniture.placeGameTable(gameId, loc);
                tell(playerId, "<#51CF66>✦ Placed " + esc(pretty(gameId)) + " 3×3 table!</#51CF66>");
            } else {
                furniture.placeChairForGame(gameId, loc, pos == null ? 0f : pos.yaw());
                tell(playerId, "<#51CF66>✦ Placed " + esc(pretty(gameId)) + " chair! Right-click to sit.</#51CF66>");
            }
        } catch (IllegalArgumentException ex) {
            tell(playerId, "<#FF6B6B>" + esc(safeErrorMessage(ex)) + "</#FF6B6B>");
        }
        return true;
    }

    // ---- Commands & Native Minecraft Dialogs ----

    public void cmdHelp(UUID playerId) {
        tell(playerId, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT</bold></gradient> <dark_gray>•</dark_gray> <#63E6BE>"
                + esc(platform.platformName()) + " Edition (2D Dialogs + 3D Mod)</#63E6BE>");
        tell(playerId, "<#FFD43B>/gc play</#FFD43B> <dark_gray>—</dark_gray> <#E9ECEF>Lobby Dialog</#E9ECEF> <dark_gray>•</dark_gray> <#FFD43B>/gc mode [2d|3d|auto]</#FFD43B> <dark_gray>—</dark_gray> <#E9ECEF>Switch 2D/3D</#E9ECEF>");
        tell(playerId, "<#63E6BE>/gc flag [country]</#63E6BE> <dark_gray>•</dark_gray> <#FFD43B>/gc lb [game] [sort]</#FFD43B> <dark_gray>•</dark_gray> <#74C0FC>/gc stats [player]</#74C0FC>");
        tell(playerId, "<#4DABF7>/gc invite ‹player›</#4DABF7> <dark_gray>•</dark_gray> <#51CF66>/gc accept [host]</#51CF66> <dark_gray>•</dark_gray> <#FFD43B>/gc timer [unlimited|5+3|30s]</#FFD43B> <dark_gray>•</dark_gray> <#63E6BE>/gc start</#63E6BE> <dark_gray>•</dark_gray> <#FF6B6B>/gc forfeit</#FF6B6B>");
        tell(playerId, "<#74C0FC>/gc chat [match|global]</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc news</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc pack</#74C0FC> <dark_gray>•</dark_gray> <#E599F7>/gc clientmod</#E599F7>");
        tell(playerId, "<#74C0FC>/gc status</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc modules [list|info|official|thirdparty]</#74C0FC> <dark_gray>•</dark_gray> <#E599F7>/gc sit</#E599F7> <dark_gray>•</dark_gray> <#E599F7>/gc stand</#E599F7>");
        if (isAdmin(playerId)) {
            tell(playerId, "<#FF922B>/gc thirdparty status|enable|disable|list|allow|block|unblock|reload</#FF922B>");
            tell(playerId, "<#FF922B>/gc update [check|core [ver]|module ‹id|all› [ver]]</#FF922B>");
            tell(playerId, "<#FF922B>/gc furniture table|chair|give|remove</#FF922B> <dark_gray>•</dark_gray> <#FF922B>/gc reload</#FF922B> <dark_gray>•</dark_gray> <#FF922B>/gc enable|disable ‹id›</#FF922B>");
        }
    }

    public boolean isAdmin(UUID playerId) {
        boolean base = platform.isAdmin(playerId);
        return config.luckPermsEnabled()
                ? ModLuckPermsBridge.hasPermission(playerId, "gamecraft.admin", base)
                : base;
    }

    public boolean hasPermission(UUID playerId, String node, boolean defaultAllowed) {
        return config.luckPermsEnabled()
                ? ModLuckPermsBridge.hasPermission(playerId, node, defaultAllowed)
                : defaultAllowed;
    }

    public void cmdStatus(UUID playerId) {
        tell(playerId, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT STATUS</bold></gradient> <dark_gray>•</dark_gray> <#FFD43B>v"
                + esc(platform.version()) + "</#FFD43B>");
        tell(playerId, "<#ADB5BD>Platform:</#ADB5BD> <#E9ECEF>" + esc(platform.platformName()) + " " + esc(platform.mcVersion()) + "</#E9ECEF>");
        tell(playerId, "<#ADB5BD>Loaded modules:</#ADB5BD> <#63E6BE><bold>" + modules.loadedModules().size() + "</bold></#63E6BE>"
                + " <dark_gray>•</dark_gray> <#ADB5BD>2D Mode:</#ADB5BD> " + onOff(config.enable2DMode()));
        tell(playerId, "<#ADB5BD>Active matches:</#ADB5BD> <#4DABF7><bold>" + sessions.getActiveSessions().size() + "</bold></#4DABF7>");
        boolean mod = boards.isClientModReady(playerId);
        boolean bedrock = boards.isBedrockPlayer(playerId);
        boolean legacy = boards.usesLegacyChatFallback(playerId);
        boolean is2D = boards.uses2DMode(playerId);
        String self = sessions.formatFlaggedPlayer(playerId, platform.playerName(playerId), bedrock);
        String clientVer = boards.clientVersionLabel(playerId);
        tell(playerId, "<#ADB5BD>Your profile:</#ADB5BD> " + self + " <dark_gray>•</dark_gray> "
                + (bedrock ? "<#63E6BE><bold>✓ Bedrock / Geyser (3D + Dialogs)</bold></#63E6BE>"
                : legacy ? "<#FFD43B><bold>✓ Legacy Client (" + esc(clientVer) + " • Chat UI)</bold></#FFD43B>"
                : mod ? "<#51CF66><bold>✓ 3D Mod Connected</bold></#51CF66> <gray>(Active: " + (is2D ? "2D" : "3D") + ")</gray>"
                : "<#63E6BE><bold>✓ Vanilla Java (" + esc(clientVer) + " • 2D Dialog Mode)</bold></#63E6BE>"));
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos != null && pos.worldKey() != null) {
            boolean allowed = config.isWorldAllowed(pos.worldKey());
            tell(playerId, "<#ADB5BD>Dimension:</#ADB5BD> <#E9ECEF>" + esc(pos.worldKey()) + "</#E9ECEF> <dark_gray>•</dark_gray> "
                    + (allowed ? "<#51CF66>Games Allowed</#51CF66>" : "<#FF6B6B>Blocked by worlds policy</#FF6B6B>"));
        }
        tell(playerId, "<#ADB5BD>Integrations:</#ADB5BD> <#51CF66>LuckPerms</#51CF66>="
                + (config.luckPermsEnabled() && ModLuckPermsBridge.isAvailable() ? "<#51CF66>hooked</#51CF66>" : "<gray>vanilla</gray>")
                + " <dark_gray>•</dark_gray> <#74C0FC>ViaVersion</#74C0FC>="
                + (config.viaVersionEnabled() && ViaProtocolSupport.isAvailable() ? "<#51CF66>detected</#51CF66>" : "<gray>off</gray>")
                + " <dark_gray>•</dark_gray> <#FFD43B>Worlds</#FFD43B>=<#E9ECEF>" + esc(config.worldsMode()) + "</#E9ECEF>");
        tell(playerId, "<#ADB5BD>Standalone:</#ADB5BD> <#FFD43B>MatchChat</#FFD43B>=" + onOff(config.autoMatchChatEnabled())
                + " <dark_gray>•</dark_gray> <#74C0FC>Flags</#74C0FC>=" + onOff(config.flagsEnabled())
                + " <dark_gray>•</dark_gray> <#E599F7>Manifest</#E599F7>="
                + (manifestService.cached().isPresent() ? "<#51CF66>v" + esc(manifestService.cached().get().latestCoreVersion()) + "</#51CF66>" : "<gray>not loaded</gray>"));
        tell(playerId, "<#ADB5BD>In-Game HUD:</#ADB5BD> <#FFD43B>Toasts</#FFD43B>=" + onOff(config.toastsEnabled())
                + " <dark_gray>•</dark_gray> <#74C0FC>TabList</#74C0FC>=" + onOff(config.tablistEnabled())
                + " <dark_gray>•</dark_gray> <#E599F7>BossBar</#E599F7>=" + onOff(config.bossbarEnabled())
                + " <dark_gray>•</dark_gray> <#63E6BE>Icons</#63E6BE>=" + onOff(config.customEmojiTexturesEnabled()));
        tell(playerId, "<#ADB5BD>3rd-Party Modules:</#ADB5BD> " + onOff(config.thirdPartyEnabled())
                + " <dark_gray>(</dark_gray><#E9ECEF>" + esc(modules.thirdPartyDir().toString()) + "</#E9ECEF><dark_gray>)</dark_gray>");
    }

    public void cmdModules(UUID playerId) {
        cmdModules(playerId, "list", null);
    }

    public void cmdModules(UUID playerId, String sub, String arg) {
        String action = (sub == null || sub.isBlank()) ? "list" : sub.trim().toLowerCase(Locale.ROOT);
        if (action.equals("reload")) {
            if (!isAdmin(playerId)) {
                tell(playerId, "<#FF6B6B>Only operators can reload GameCraft modules.</#FF6B6B>");
                return;
            }
            config.reload();
            tell(playerId, "<#51CF66>✓ " + esc(modules.reloadModules()) + "</#51CF66>");
            return;
        }
        if (action.equals("info") && arg != null && !arg.isBlank()) {
            ModModuleManager.DiscoveredModule rec = modules.getDiscovered(arg).orElse(null);
            if (rec == null) {
                tell(playerId, "<#FF6B6B>No module found with ID '" + esc(arg) + "'.</#FF6B6B>");
                return;
            }
            String badge = rec.origin() == ModModuleManager.ModuleOrigin.OFFICIAL
                    ? "<#51CF66>[Official]</#51CF66>" : "<#E599F7>[3rd-Party]</#E599F7>";
            tell(playerId, "<gradient:#FFB703:#FB8500><bold>✦ " + esc(rec.displayName()) + "</bold></gradient> " + badge);
            tell(playerId, "<#ADB5BD>ID:</#ADB5BD> <#FFD43B>" + esc(rec.id()) + "</#FFD43B> <dark_gray>•</dark_gray> <#ADB5BD>Version:</#ADB5BD> <#E9ECEF>v" + esc(rec.version())
                    + "</#E9ECEF> <dark_gray>•</dark_gray> <#ADB5BD>Author:</#ADB5BD> <#74C0FC>" + esc(rec.author()) + "</#74C0FC>");
            tell(playerId, "<#ADB5BD>Status:</#ADB5BD> <#E9ECEF>" + esc(rec.status().name()) + "</#E9ECEF> <dark_gray>—</dark_gray> <gray>" + esc(rec.note()) + "</gray>");
            tell(playerId, "<#ADB5BD>JAR:</#ADB5BD> <gray>" + esc(rec.jarPath().getFileName().toString()) + "</gray>");
            tell(playerId, "<#ADB5BD>About:</#ADB5BD> <#E9ECEF>" + esc(rec.description()) + "</#E9ECEF>");
            return;
        }
        boolean onlyOfficial = action.equals("official");
        boolean onlyThirdParty = action.equals("thirdparty") || action.equals("3rdparty");
        tell(playerId, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT MODULES</bold></gradient>"
                + (onlyOfficial ? " <gray>(Official)</gray>" : onlyThirdParty ? " <gray>(3rd-Party)</gray>" : ""));
        List<ModModuleManager.DiscoveredModule> list = modules.discoveredModules().stream()
                .filter(d -> !onlyOfficial || d.origin() == ModModuleManager.ModuleOrigin.OFFICIAL)
                .filter(d -> !onlyThirdParty || d.origin() == ModModuleManager.ModuleOrigin.THIRD_PARTY)
                .toList();
        if (list.isEmpty()) {
            tell(playerId, onlyThirdParty
                    ? "<#ADB5BD>No 3rd-party module JARs found in <#FFD43B>config/gamecraft/modules/" + esc(config.thirdPartyDirectory()) + "/</#FFD43B>.</#ADB5BD>"
                    : "<#ADB5BD>No game module JARs found. Run <#FFD43B>/gc update module all</#FFD43B> or drop JARs into <#FFD43B>config/gamecraft/modules/</#FFD43B>.</#ADB5BD>");
            return;
        }
        for (ModModuleManager.DiscoveredModule d : list) {
            String originTag = d.origin() == ModModuleManager.ModuleOrigin.OFFICIAL
                    ? "<#51CF66>[Official]</#51CF66>" : "<#E599F7>[3rd-Party]</#E599F7>";
            String statusTag = d.status() == ModModuleManager.LoadStatus.LOADED
                    ? "<#51CF66>✓</#51CF66>" : "<#FF6B6B>✕ " + esc(d.status().name()) + "</#FF6B6B>";
            tell(playerId, statusTag + " " + originTag + " <#63E6BE><bold>" + esc(d.displayName()) + "</bold></#63E6BE> "
                    + "<#FFD43B>v" + esc(d.version()) + "</#FFD43B> <gray>by " + esc(d.author()) + "</gray> <dark_gray>—</dark_gray> <#E9ECEF>"
                    + esc(d.status() == ModModuleManager.LoadStatus.LOADED ? d.description() : d.note()) + "</#E9ECEF>");
        }
    }

    public void cmdThirdParty(UUID playerId, String sub, String arg) {
        if (!isAdmin(playerId)) {
            tell(playerId, "<#FF6B6B>Only operators can manage 3rd-party GameCraft modules.</#FF6B6B>");
            return;
        }
        String action = (sub == null || sub.isBlank()) ? "status" : sub.trim().toLowerCase(Locale.ROOT);
        try {
            switch (action) {
                case "status" -> {
                    long tpLoaded = modules.discoveredModules().stream()
                            .filter(d -> d.origin() == ModModuleManager.ModuleOrigin.THIRD_PARTY
                                    && d.status() == ModModuleManager.LoadStatus.LOADED).count();
                    long tpBlocked = modules.discoveredModules().stream()
                            .filter(d -> d.origin() == ModModuleManager.ModuleOrigin.THIRD_PARTY
                                    && d.status() != ModModuleManager.LoadStatus.LOADED).count();
                    tell(playerId, "<gradient:#E599F7:#74C0FC><bold>✦ 3RD-PARTY MODULES</bold></gradient>");
                    tell(playerId, "<#ADB5BD>Enabled:</#ADB5BD> " + onOff(config.thirdPartyEnabled())
                            + " <dark_gray>•</dark_gray> <#ADB5BD>Loaded:</#ADB5BD> <#51CF66>" + tpLoaded + "</#51CF66>"
                            + " <dark_gray>•</dark_gray> <#ADB5BD>Blocked/Skipped:</#ADB5BD> <#FFD43B>" + tpBlocked + "</#FFD43B>");
                    tell(playerId, "<#ADB5BD>Folder:</#ADB5BD> <#E9ECEF>" + esc(modules.thirdPartyDir().toString()) + "</#E9ECEF>");
                    tell(playerId, "<#ADB5BD>Allowlist:</#ADB5BD> <#74C0FC>" + (config.thirdPartyAllowedIds().isEmpty() ? "(any non-blocked)" : esc(String.join(", ", config.thirdPartyAllowedIds()))) + "</#74C0FC>");
                    tell(playerId, "<#ADB5BD>Blocklist:</#ADB5BD> <#FF6B6B>" + (config.thirdPartyBlockedIds().isEmpty() ? "(none)" : esc(String.join(", ", config.thirdPartyBlockedIds()))) + "</#FF6B6B>");
                }
                case "enable" -> {
                    config.setThirdPartyEnabled(true);
                    tell(playerId, "<#51CF66>✓ Enabled 3rd-party GameCraft modules in config.yml.</#51CF66>");
                    tell(playerId, "<#74C0FC>" + esc(modules.reloadModules()) + "</#74C0FC>");
                }
                case "disable" -> {
                    config.setThirdPartyEnabled(false);
                    tell(playerId, "<#FFD43B>✓ Disabled 3rd-party GameCraft modules in config.yml.</#FFD43B>");
                    tell(playerId, "<#74C0FC>" + esc(modules.reloadModules()) + "</#74C0FC>");
                }
                case "list" -> cmdModules(playerId, "thirdparty", null);
                case "reload" -> {
                    config.reload();
                    tell(playerId, "<#51CF66>✓ " + esc(modules.reloadModules()) + "</#51CF66>");
                }
                case "allow", "block", "unblock" -> {
                    if (arg == null || !arg.toLowerCase(Locale.ROOT).matches("[a-z][a-z0-9-]{1,31}")) {
                        tell(playerId, "<#FF6B6B>Provide a valid module ID (e.g. /gc thirdparty " + esc(action) + " my-game).</#FF6B6B>");
                        return;
                    }
                    String id = arg.toLowerCase(Locale.ROOT);
                    if (action.equals("allow")) {
                        config.setThirdPartyAllowed(id, true);
                        tell(playerId, "<#51CF66>✓ Added <#FFD43B>" + esc(id) + "</#FFD43B> to 3rd-party allowlist.</#51CF66>");
                    } else if (action.equals("block")) {
                        config.setThirdPartyBlocked(id, true);
                        tell(playerId, "<#FF6B6B>✓ Blocked 3rd-party module <#FFD43B>" + esc(id) + "</#FFD43B>.</#FF6B6B>");
                    } else {
                        config.setThirdPartyBlocked(id, false);
                        tell(playerId, "<#51CF66>✓ Unblocked 3rd-party module <#FFD43B>" + esc(id) + "</#FFD43B>.</#51CF66>");
                    }
                    tell(playerId, "<#74C0FC>" + esc(modules.reloadModules()) + "</#74C0FC>");
                }
                default -> tell(playerId, "<#FFD43B>Usage: /gc thirdparty <status|enable|disable|list|allow <id>|block <id>|unblock <id>|reload></#FFD43B>");
            }
        } catch (IOException ex) {
            tell(playerId, "<#FF6B6B>Failed updating config.yml: " + esc(ex.getMessage()) + "</#FF6B6B>");
        }
    }

    public void cmdMode(UUID playerId, String modeArg) {
        if (boards.isBedrockPlayer(playerId)) {
            tell(playerId, "<#63E6BE>Bedrock / Floodgate players strictly use 3D Tabletop + Forms/Dialogs with the Bedrock resource pack.</#63E6BE>");
            return;
        }
        boolean modded = boards.isClientModReady(playerId);
        if (modeArg == null || modeArg.isBlank()) {
            boolean is2D = boards.uses2DMode(playerId);
            tell(playerId, "<#ADB5BD>Current view mode:</#ADB5BD> <#FFD43B><bold>" + (is2D ? "2D Dialog" : "3D Tabletop") + "</bold></#FFD43B> "
                    + (modded ? "<gray>— Use /gc mode 2d, /gc mode 3d, or /gc mode auto.</gray>"
                    : "<gray>— Install the optional 3D client mod (/gc clientmod) to unlock 3D switching.</gray>"));
            return;
        }
        if (!hasPermission(playerId, "gamecraft.mode.switch", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to switch render modes.</#FF6B6B>");
            return;
        }
        String modeLower = modeArg.trim().toLowerCase(Locale.ROOT);
        if (!modeLower.equals("2d") && !modeLower.equals("3d") && !modeLower.equals("auto")) {
            tell(playerId, "<#FFD43B>Unknown view mode. Use /gc mode 2d, /gc mode 3d, or /gc mode auto.</#FFD43B>");
            return;
        }
        ProfileStatsStore.RenderMode next = ProfileStatsStore.RenderMode.parse(modeLower);
        if (next == ProfileStatsStore.RenderMode.MODE_3D && !modded) {
            tell(playerId, "<#FFD43B>3D mode requires the GameCraft client mod. You are currently in 2D Dialog mode — run /gc clientmod for downloads!</#FFD43B>");
            openClientModDialog(playerId);
            return;
        }
        if (next == ProfileStatsStore.RenderMode.MODE_2D && !config.enable2DMode()) {
            tell(playerId, "<#FF6B6B>2D Dialog gameplay is disabled by server config.</#FF6B6B>");
            return;
        }
        database.updateRenderMode(playerId, platform.playerName(playerId), next);
        tell(playerId, "<#51CF66>✓ GameCraft render mode set to <bold>" + next.label() + "</bold>!</#51CF66>");
        boards.refreshViewAfterModeSwitch(playerId);
    }

    public void cmdFlag(UUID playerId, String query) {
        if (!config.flagsEnabled()) {
            tell(playerId, "<gray>Country flags are disabled on this server.</gray>");
            return;
        }
        if (!hasPermission(playerId, "gamecraft.flag.change", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to change your country flag.</#FF6B6B>");
            return;
        }
        if (query == null || query.isBlank()) {
            openCountryPickerDialog(playerId, "", 0, false);
            return;
        }
        String resolved = CountryCatalog.resolve(query).orElse(null);
        if (resolved == null) {
            openCountryPickerDialog(playerId, query.trim(), 0, false);
            return;
        }
        applyCountry(playerId, resolved, false);
    }

    public void applyCountry(UUID playerId, String code, boolean continueToLobby) {
        if (!config.flagsEnabled() || !hasPermission(playerId, "gamecraft.flag.change", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to change your country flag.</#FF6B6B>");
            return;
        }
        String norm = CountryCatalog.normalize(code);
        database.updateCountry(playerId, platform.playerName(playerId), norm);
        boolean bedrock = boards.isBedrockPlayer(playerId);
        String badge = CountryCatalog.flagBadgeMini(norm, config.flagGlyphsEnabled() && !bedrock);
        tell(playerId, "<#51CF66>✓ Country flag set to </#51CF66>" + badge + " <#FFD43B>"
                + esc(CountryCatalog.displayName(norm)) + "</#FFD43B> <gray>(GameCraft-only)</gray>");
        if (continueToLobby) {
            openLobbyDialog(playerId, true);
        }
    }

    public void cmdChat(UUID playerId, String channelArg) {
        boolean inMatch = sessions.getPlayerSession(playerId)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS && s.players().size() >= 2)
                .isPresent();
        if (!inMatch) {
            matchChatEnabled.remove(playerId);
            tell(playerId, "<gray>Match chat is only active during multiplayer GameCraft matches.</gray>");
            return;
        }
        boolean next;
        if (channelArg != null && channelArg.equalsIgnoreCase("match")) next = true;
        else if (channelArg != null && channelArg.equalsIgnoreCase("global")) next = false;
        else next = !matchChatEnabled.contains(playerId);
        if (next) matchChatEnabled.add(playerId);
        else matchChatEnabled.remove(playerId);
        tell(playerId, next
                ? "<#63E6BE>✓ Switched to private Match Chat channel.</#63E6BE> <gray>(Prefix with " + esc(config.globalChatPrefix()) + " for global chat)</gray>"
                : "<#FFD43B>✓ Switched to Global Chat.</#FFD43B> <gray>(Use /gc chat match to return to Match Chat)</gray>");
    }

    public void cmdNews(UUID playerId) {
        List<ManifestData.Announcement> list = manifestService.activeAnnouncementsFor(
                platform.version(), isAdmin(playerId), playerId, false);
        tell(playerId, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT ANNOUNCEMENTS</bold></gradient>");
        if (list.isEmpty()) {
            tell(playerId, "<#ADB5BD>No announcements in manifest.xml right now.</#ADB5BD>");
            return;
        }
        for (ManifestData.Announcement a : list) {
            String col = switch (a.level().toLowerCase(Locale.ROOT)) {
                case "critical" -> "#FF6B6B";
                case "warning" -> "#FFD43B";
                default -> "#63E6BE";
            };
            String line = "<" + col + "><bold>◆ " + esc(a.title().isBlank() ? "Notice" : a.title())
                    + "</bold></" + col + "> <dark_gray>—</dark_gray> <#E9ECEF>" + esc(a.message()) + "</#E9ECEF>";
            if (a.url() != null && !a.url().isBlank()) {
                platform.sendUrlChat(playerId, PREFIX + line + " ", "<#74C0FC>[Link]</#74C0FC>", a.url(), "<gray>Open link</gray>");
            } else {
                tell(playerId, line);
            }
        }
    }

    public void cmdPack(UUID playerId) {
        if (boards.isBedrockPlayer(playerId)) {
            tell(playerId, "<#63E6BE>Bedrock resource packs are pushed automatically by GeyserMC when you join.</#63E6BE>");
            return;
        }
        if (pushConfiguredResourcePack(playerId)) {
            tell(playerId, "<#51CF66>✓ Sent GameCraft resource pack prompt (flags + 2D boards + 3D models)!</#51CF66>");
        } else {
            tell(playerId, "<#FFD43B>No Java resource pack URL is configured yet in manifest.xml or config/gamecraft/config.yml.</#FFD43B>");
        }
    }

    public void cmdStats(UUID viewerId, String targetName) {
        if (targetName == null || targetName.isBlank()) {
            openProfileStatsDialog(viewerId, viewerId, platform.playerName(viewerId));
            return;
        }
        UUID onlineId = platform.findPlayerByName(targetName);
        if (onlineId != null) {
            openProfileStatsDialog(viewerId, onlineId, platform.playerName(onlineId));
            return;
        }
        database.findPlayerByName(targetName).ifPresentOrElse(
                prof -> openProfileStatsDialog(viewerId, prof.playerId(), prof.playerName(), prof),
                () -> tell(viewerId, "<#FFD43B>No GameCraft stats found for <white>" + esc(targetName) + "</white>.</#FFD43B>"));
    }

    public void cmdUpdateCheck(UUID playerId) {
        if (!isAdmin(playerId)) {
            tell(playerId, "<#FF6B6B>Only operators can run /gc update.</#FF6B6B>");
            return;
        }
        tell(playerId, "<#74C0FC>Checking manifest.xml…</#74C0FC>");
        String current = platform.version();
        manifestService.refreshAsync().thenAccept(opt -> platform.runMainThread(() -> {
            if (!platform.isOnline(playerId)) return;
            if (opt.isEmpty()) {
                tell(playerId, "<#FFD43B>Could not fetch manifest.xml (check URL & connectivity in config.yml).</#FFD43B>");
                return;
            }
            ManifestData data = opt.get();
            boolean newer = manifestService.isUpdateAvailable(current);
            tell(playerId, "<gradient:#FFB703:#FB8500><bold>✦ Manifest Status</bold></gradient> "
                    + "<#ADB5BD>Installed:</#ADB5BD> <#E9ECEF>" + esc(current) + "</#E9ECEF> "
                    + "<dark_gray>•</dark_gray> <#ADB5BD>Latest:</#ADB5BD> "
                    + (newer ? "<#51CF66><bold>" : "<#FFD43B>") + esc(data.latestCoreVersion())
                    + (newer ? "</bold> (Update available!)</#51CF66>" : " (Up to date)</#FFD43B>"));
            tell(playerId, "<gray>Use /gc update core [version] or /gc update module ‹id|all› [version] to download.</gray>");
        }));
    }

    public void cmdUpdateCore(UUID playerId, String version) {
        if (!isAdmin(playerId)) {
            tell(playerId, "<#FF6B6B>Only operators can run /gc update.</#FF6B6B>");
            return;
        }
        String loaderKey = platform.platformName().toLowerCase(Locale.ROOT);
        String mc = platform.mcVersion();
        tell(playerId, "<#74C0FC>Downloading GameCraft " + esc(loaderKey) + " " + esc(mc) + " (" + esc(version) + ")…</#74C0FC>");
        manifestService.downloadCoreAsync(loaderKey, mc, version, platform.updatesDir(), config.requireUpdateChecksum())
                .thenAccept(res -> platform.runMainThread(() -> {
                    if (!platform.isOnline(playerId)) return;
                    tell(playerId, (res.success() ? "<#51CF66>✓ " : "<#FF6B6B>✕ ") + esc(res.message())
                            + (res.success() ? " Copy from " + esc(platform.updatesDir().toString()) + " into mods/ and restart.</#51CF66>" : "</#FF6B6B>"));
                }));
    }

    public void cmdUpdateModule(UUID playerId, String moduleId, String version) {
        if (!isAdmin(playerId)) {
            tell(playerId, "<#FF6B6B>Only operators can run /gc update.</#FF6B6B>");
            return;
        }
        Path modDir = platform.configDir().resolve("modules");
        if ("all".equalsIgnoreCase(moduleId)) {
            List<String> targets = manifestService.cached()
                    .map(d -> d.modules().stream().map(ManifestData.ModuleCatalogEntry::id).toList())
                    .filter(l -> !l.isEmpty())
                    .orElse(DEFAULT_OFFICIAL_GAMES);
            tell(playerId, "<#74C0FC>Downloading all " + targets.size() + " game modules (" + esc(version) + ")…</#74C0FC>");
            for (String id : targets) {
                manifestService.downloadModuleAsync(id, version, modDir, config.requireUpdateChecksum())
                        .thenAccept(res -> platform.runMainThread(() -> {
                            if (platform.isOnline(playerId)) {
                                tell(playerId, (res.success() ? "<#51CF66>✓ " : "<#FF6B6B>✕ ") + esc(res.message())
                                        + (res.success() ? "</#51CF66>" : "</#FF6B6B>"));
                            }
                        }));
            }
            return;
        }
        tell(playerId, "<#74C0FC>Downloading module '" + esc(moduleId) + "' (" + esc(version) + ")…</#74C0FC>");
        manifestService.downloadModuleAsync(moduleId, version, modDir, config.requireUpdateChecksum())
                .thenAccept(res -> platform.runMainThread(() -> {
                    if (platform.isOnline(playerId)) {
                        tell(playerId, (res.success() ? "<#51CF66>✓ " : "<#FF6B6B>✕ ") + esc(res.message())
                                + (res.success() ? " Restart to load the updated module.</#51CF66>" : "</#FF6B6B>"));
                    }
                }));
    }

    public void handleClose2D(UUID playerId) {
        boards.mark2DClosed(playerId);
        platform.closeDialog(playerId);
    }

    // ---- Native Dialogs: Lobby, Country Picker, Leaderboards, Profile Stats, Client Mod ----

    public void openLobbyDialog(UUID playerId) {
        openLobbyDialog(playerId, false);
    }

    public void openLobbyDialog(UUID playerId, boolean skipCountryPrompt) {
        if (!hasPermission(playerId, "gamecraft.use", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to use GameCraft.</#FF6B6B>");
            return;
        }
        if (boards.isLegacyBlocked(playerId)) {
            tell(playerId, "<#FF6B6B>Please join on Minecraft 1.21.6+ to play GameCraft on this server.</#FF6B6B>");
            return;
        }
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos != null && !config.isWorldAllowed(pos.worldKey())
                && !hasPermission(playerId, "gamecraft.bypass.world", isAdmin(playerId))) {
            tell(playerId, "<#FF6B6B>GameCraft matches are disabled in dimension " + esc(pos.worldKey()) + ".</#FF6B6B>");
            return;
        }
        if (boards.usesLegacyChatFallback(playerId)) {
            tell(playerId, "<gold><bold>✦ GAMECRAFT LOBBY (Legacy " + esc(boards.clientVersionLabel(playerId)) + ")</bold></gold>");
            for (GameModule m : modules.loadedModules()) {
                platform.sendClickableChat(playerId, "  ",
                        "<#FFD43B><bold>[" + esc(m.descriptor().displayName()) + "]</bold></#FFD43B>",
                        "/gc _setup " + m.descriptor().id(),
                        "<gray>" + esc(m.descriptor().description()) + "</gray>");
            }
            return;
        }
        if (!skipCountryPrompt && config.flagsEnabled() && config.promptFlagOnFirstPlay()
                && hasPermission(playerId, "gamecraft.flag.change", true)) {
            ProfileStatsStore.PlayerProfile prof = database.getCachedProfile(playerId, platform.playerName(playerId));
            if (!prof.countryChosen()) {
                openCountryPickerDialog(playerId, "", 0, true);
                return;
            }
        }
        List<GameModule> available = modules.loadedModules();
        int pending = rooms.pendingInvites(playerId).size();
        ModRoomManager.RoomView room = rooms.roomView(playerId);
        boolean mod = boards.isClientModReady(playerId);
        boolean bedrock = boards.isBedrockPlayer(playerId);
        boolean using2D = boards.uses2DMode(playerId);
        String self = sessions.formatFlaggedPlayer(playerId, platform.playerName(playerId), bedrock);

        List<String> body = new ArrayList<>();
        body.add("<#ADB5BD>Player:</#ADB5BD> " + self + "\n"
                + (bedrock
                ? "<#63E6BE>✓ Bedrock / Geyser 3D + Dialogs ready.</#63E6BE> <gray>(Bedrock resource pack required)</gray>"
                : mod
                ? "<#51CF66>✓ 3D Mod connected</#51CF66> <dark_gray>•</dark_gray> <#FFD43B>Active View: "
                + (using2D ? "2D Dialog" : "3D Tabletop") + "</#FFD43B> <gray>(Switch anytime via /gc mode)</gray>"
                : "<#63E6BE>✓ 2D Dialog Mode ready!</#63E6BE> <gray>No client mod needed — play in 2D, or install the optional 3D mod via /gc clientmod.</gray>"));
        if (room != null) {
            body.add("<#63E6BE>Active room:</#63E6BE> <#E9ECEF>" + esc(pretty(room.gameId()))
                    + "</#E9ECEF> <dark_gray>(" + room.joined() + "/" + room.capacity() + ")</dark_gray>");
        }
        if (available.isEmpty()) {
            body.add("<#ADB5BD>Use <#FFD43B>/gc update module all</#FFD43B> or drop module JARs into <#FFD43B>config/gamecraft/modules/</#FFD43B> and restart.</#ADB5BD>");
        }

        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                pending == 0 ? "<#63E6BE>✉ Invitations</#63E6BE>" : "<#FFD43B>✉ Invitations (" + pending + ")</#FFD43B>",
                "<#ADB5BD>View multiplayer room invitations</#ADB5BD>", 150, "/gc _inv"));
        buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                room == null ? "<#FFD43B>★ Room & Lobby</#FFD43B>" : "<#51CF66>★ My Room (" + room.joined() + "/" + room.capacity() + ")</#51CF66>",
                "<#ADB5BD>Manage your multiplayer room</#ADB5BD>", 150, "/gc room"));
        if (hasPermission(playerId, "gamecraft.leaderboard", true)) {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                    "<#FFD43B>🏆 Leaderboards</#FFD43B>",
                    "<#ADB5BD>ELO rankings, wins, streaks, and flags</#ADB5BD>", 150, "/gc _lb overall elo 0"));
        }
        buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                "<#63E6BE>🏳 Flag & Profile</#63E6BE>",
                "<#ADB5BD>View your stats or change country flag</#ADB5BD>", 150, "/gc stats"));
        if (mod && !bedrock && hasPermission(playerId, "gamecraft.mode.switch", true) && (using2D || config.enable2DMode())) {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                    using2D ? "<#74C0FC>🎲 Switch to 3D</#74C0FC>" : "<#74C0FC>🗺 Switch to 2D</#74C0FC>",
                    "<#ADB5BD>Toggle between 2D Dialogs and 3D Tabletops</#ADB5BD>", 150,
                    using2D ? "/gc mode 3d" : "/gc mode 2d"));
        } else if (!mod && !bedrock) {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                    "<#E599F7>⬇ Get 3D Mod</#E599F7>",
                    "<#ADB5BD>Optional Fabric/NeoForge client mod for 3D tables</#ADB5BD>", 150, "/gc clientmod"));
        }
        for (GameModule m : available) {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                    "<#FFD43B><bold>" + esc(m.descriptor().displayName()) + "</bold></#FFD43B>",
                    "<#E9ECEF>" + esc(m.descriptor().description()) + "</#E9ECEF>",
                    150, "/gc _setup " + m.descriptor().id()));
        }
        platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                "<gradient:#FFB703:#FB8500><bold>✦ GameCraft Lobby</bold></gradient>",
                body, List.of(), buttons, ModDialogSpec.ButtonSpec.close("<#ADB5BD>Close</#ADB5BD>", 120), 2));
    }

    public void openCountryPickerDialog(UUID playerId, String query, int page, boolean continueToLobby) {
        boolean bedrock = boards.isBedrockPlayer(playerId);
        boolean useGlyphs = config.flagGlyphsEnabled() && !bedrock;
        String currentCode = database.getCachedProfile(playerId, platform.playerName(playerId)).countryCode();
        String safeQuery = query == null ? "" : query.trim();

        List<Map.Entry<String, String>> entries;
        if (safeQuery.isEmpty()) {
            entries = (page == 0)
                    ? CountryCatalog.POPULAR_CODES.stream().map(c -> Map.entry(c, CountryCatalog.displayName(c))).toList()
                    : CountryCatalog.search("");
        } else {
            entries = CountryCatalog.search(safeQuery);
        }
        int pageSize = 25;
        int offset = safeQuery.isEmpty() && page > 0 ? (page - 1) * pageSize : page * pageSize;
        if (offset >= entries.size()) offset = 0;
        List<Map.Entry<String, String>> slice = entries.subList(offset, Math.min(entries.size(), offset + pageSize));

        List<String> body = List.of(continueToLobby
                ? "<gradient:#FFD43B:#FF922B><bold>🌍 Welcome to GameCraft!</bold></gradient>\n"
                        + "<#E9ECEF>Choose your country flag for GameCraft matches, match chat, and leaderboards.\n"
                        + "<gray>(GameCraft-only — never touches outside server chat. Change anytime via /gc flag.)</gray>"
                : "<#FFD43B>Current flag:</#FFD43B> " + CountryCatalog.flagBadgeMini(currentCode, useGlyphs)
                        + " <white>" + esc(CountryCatalog.displayName(currentCode)) + "</white> <gray>(" + currentCode + ")</gray>");

        List<ModDialogSpec.InputSpec> inputs = List.of(
                new ModDialogSpec.TextInput("query", "<#74C0FC>Search country (e.g. Bangladesh, US, JP)</#74C0FC>", 240, safeQuery));

        String contFlag = continueToLobby ? "1" : "0";
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        buttons.add(ModDialogSpec.ButtonSpec.commandTemplate(
                "<#74C0FC><bold>🔍 Search</bold></#74C0FC>", "", 120,
                "/gc _flag_ui " + contFlag + " 0 $(query)"));
        if (safeQuery.isEmpty()) {
            int nextPage = (page == 0) ? 1 : ((offset + pageSize < entries.size()) ? page + 1 : 0);
            String label = page == 0 ? "<#63E6BE>Browse All 249 →</#63E6BE>"
                    : (nextPage == 0 ? "<#63E6BE>← Popular Flags</#63E6BE>" : "<#63E6BE>Next Page →</#63E6BE>");
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(label, "", 130, "/gc _flag_ui " + contFlag + " " + nextPage));
        } else {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#63E6BE>↺ Clear Search</#63E6BE>", "", 130,
                    "/gc _flag_ui " + contFlag + " 0"));
            if (offset + pageSize < entries.size()) {
                buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#63E6BE>Next Page →</#63E6BE>", "", 130,
                        "/gc _flag_ui " + contFlag + " " + (page + 1) + " " + safeQuery));
            }
        }

        for (Map.Entry<String, String> e : slice) {
            String code = e.getKey();
            String name = e.getValue();
            String shortName = name.length() > 16 ? name.substring(0, 15) + "…" : name;
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                    CountryCatalog.flagBadgeMini(code, useGlyphs) + " <white>" + esc(shortName) + "</white>",
                    "<#FFD43B>" + esc(name) + "</#FFD43B> <gray>(" + code + ")</gray>",
                    130, "/gc _flag_set " + contFlag + " " + code));
        }

        ModDialogSpec.ButtonSpec exit = continueToLobby
                ? ModDialogSpec.ButtonSpec.runCommand("<gray>Use Global Earth Flag</gray>", "", 150, "/gc _flag_set 1 EARTH")
                : ModDialogSpec.ButtonSpec.runCommand("<gray>← Lobby</gray>", "", 120, "/gc _lobby");

        platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                "<gradient:#FFB703:#FB8500><bold>🏳 Select Country Flag</bold></gradient>",
                body, inputs, buttons, exit, 2));
    }

    public void openLeaderboardDialog(UUID playerId, String gameIdRaw, String sortRaw, int page) {
        if (!hasPermission(playerId, "gamecraft.leaderboard", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to view GameCraft leaderboards.</#FF6B6B>");
            return;
        }
        String gameId = (gameIdRaw == null || gameIdRaw.isBlank()) ? "overall" : gameIdRaw.toLowerCase(Locale.ROOT);
        ProfileStatsStore.LeaderboardSort sort = ProfileStatsStore.LeaderboardSort.parse(sortRaw);
        int safePage = Math.max(0, page);
        int pageSize = 10;
        boolean bedrock = boards.isBedrockPlayer(playerId);
        boolean useGlyphs = config.flagGlyphsEnabled() && !bedrock;

        database.loadLeaderboard(gameId, sort, pageSize, safePage * pageSize).thenAccept(entries ->
                platform.runMainThread(() -> {
                    if (!platform.isOnline(playerId)) return;
                    List<String> body = new ArrayList<>();
                    body.add("<gradient:#FFD43B:#FF922B><bold>🏆 " + esc(pretty(gameId)) + " Leaderboard</bold></gradient> "
                            + "<dark_gray>•</dark_gray> <#74C0FC>" + sort.name() + "</#74C0FC> <dark_gray>(Page " + (safePage + 1) + ")</dark_gray>");
                    if (entries.isEmpty()) {
                        body.add("<#ADB5BD>No matches recorded for <white>" + esc(pretty(gameId)) + "</white> yet!</#ADB5BD>");
                    } else {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < entries.size(); i++) {
                            ProfileStatsStore.PlayerGameStats row = entries.get(i);
                            int rank = safePage * pageSize + i + 1;
                            String medal = switch (rank) {
                                case 1 -> "<#FFD43B><bold>🥇 #1</bold></#FFD43B>";
                                case 2 -> "<#DEE2E6><bold>🥈 #2</bold></#DEE2E6>";
                                case 3 -> "<#E8590C><bold>🥉 #3</bold></#E8590C>";
                                default -> "<gray>#" + rank + "</gray>";
                            };
                            String badge = config.flagsEnabled() ? CountryCatalog.flagBadgeMini(row.countryCode(), useGlyphs) + " " : "";
                            String nameWrap = row.playerId().equals(playerId) ? "<#51CF66><bold>" : "<white>";
                            String nameEnd = row.playerId().equals(playerId) ? "</bold></#51CF66>" : "</white>";
                            sb.append(medal).append(' ').append(badge)
                                    .append(nameWrap).append(esc(row.playerName())).append(nameEnd)
                                    .append(" <dark_gray>—</dark_gray> <#FFD43B>").append(row.eloRating()).append(" ELO</#FFD43B> ")
                                    .append("<#51CF66>").append(row.wins()).append("W</#51CF66>-<#FF6B6B>").append(row.losses())
                                    .append("L</#FF6B6B>-<#74C0FC>").append(row.draws()).append("D</#74C0FC>");
                            if (row.bestStreak() >= 2) sb.append(" <#FF922B>🔥").append(row.bestStreak()).append("</#FF922B>");
                            if (i + 1 < entries.size()) sb.append('\n');
                        }
                        body.add(sb.toString());
                    }

                    List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
                    for (ProfileStatsStore.LeaderboardSort s : ProfileStatsStore.LeaderboardSort.values()) {
                        boolean active = s == sort;
                        buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                                (active ? "<#FFD43B><bold>● " : "<#74C0FC>") + s.name() + (active ? "</bold></#FFD43B>" : "</#74C0FC>"),
                                "", 84, "/gc _lb " + gameId + " " + s.name().toLowerCase(Locale.ROOT) + " 0"));
                    }
                    for (String g : leaderboardGames()) {
                        boolean active = g.equalsIgnoreCase(gameId);
                        buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                                (active ? "<#51CF66><bold>✦ " : "<white>") + pretty(g) + (active ? "</bold></#51CF66>" : "</white>"),
                                "", 108, "/gc _lb " + g + " " + sort.name().toLowerCase(Locale.ROOT) + " 0"));
                    }
                    if (safePage > 0) {
                        buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#74C0FC>← Prev</#74C0FC>", "", 108,
                                "/gc _lb " + gameId + " " + sort.name().toLowerCase(Locale.ROOT) + " " + (safePage - 1)));
                    }
                    if (entries.size() >= pageSize) {
                        buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#74C0FC>Next →</#74C0FC>", "", 108,
                                "/gc _lb " + gameId + " " + sort.name().toLowerCase(Locale.ROOT) + " " + (safePage + 1)));
                    }
                    platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                            "<gradient:#FFD43B:#FF922B><bold>🏆 GameCraft Leaderboards</bold></gradient>",
                            body, List.of(), buttons,
                            ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Lobby</#ADB5BD>", "", 120, "/gc _lobby"), 3));
                }));
    }

    public void openProfileStatsDialog(UUID viewerId, UUID targetId, String targetName) {
        openProfileStatsDialog(viewerId, targetId, targetName, null);
    }

    public void openProfileStatsDialog(UUID viewerId, UUID targetId, String targetName,
                                       ProfileStatsStore.PlayerProfile knownProfile) {
        boolean bedrock = boards.isBedrockPlayer(viewerId);
        boolean useGlyphs = config.flagGlyphsEnabled() && !bedrock;
        database.loadAllPlayerStats(targetId).thenAccept(list -> platform.runMainThread(() -> {
            if (!platform.isOnline(viewerId)) return;
            ProfileStatsStore.PlayerProfile prof = knownProfile != null
                    ? knownProfile
                    : database.getCachedProfile(targetId, targetName);
            String badge = config.flagsEnabled() ? CountryCatalog.flagBadgeMini(prof.countryCode(), useGlyphs) + " " : "";
            List<String> body = new ArrayList<>();
            body.add(badge + "<gradient:#FFD43B:#FF922B><bold>" + esc(targetName) + "</bold></gradient>\n"
                    + "<#ADB5BD>Country:</#ADB5BD> <white>" + esc(CountryCatalog.displayName(prof.countryCode())) + "</white> <gray>(" + prof.countryCode() + ")</gray>\n"
                    + "<#ADB5BD>Render Mode:</#ADB5BD> <#63E6BE>" + prof.renderMode().label() + "</#63E6BE>");
            if (list.isEmpty()) {
                body.add("<gray>No games finished yet.</gray>");
            } else {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < list.size(); i++) {
                    ProfileStatsStore.PlayerGameStats s = list.get(i);
                    sb.append("<#63E6BE>◆ <bold>").append(pretty(s.gameId())).append("</bold></#63E6BE> ")
                            .append("<#FFD43B>").append(s.eloRating()).append(" ELO</#FFD43B> ")
                            .append("<#51CF66>").append(s.wins()).append("W</#51CF66>-<#FF6B6B>").append(s.losses())
                            .append("L</#FF6B6B>-<#74C0FC>").append(s.draws()).append("D</#74C0FC> <gray>(🔥")
                            .append(s.bestStreak()).append(")</gray>");
                    if (i + 1 < list.size()) sb.append('\n');
                }
                body.add(sb.toString());
            }
            List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
            if (viewerId.equals(targetId) && config.flagsEnabled() && hasPermission(viewerId, "gamecraft.flag.change", true)) {
                buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#FFD43B>🏳 Change Country Flag</#FFD43B>", "", 160, "/gc flag"));
            }
            if (viewerId.equals(targetId) && boards.isClientModReady(viewerId)
                    && hasPermission(viewerId, "gamecraft.mode.switch", true)) {
                boolean is2D = boards.uses2DMode(viewerId);
                if (is2D || config.enable2DMode()) {
                    buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                            is2D ? "<#74C0FC>🎲 Switch to 3D</#74C0FC>" : "<#74C0FC>🗺 Switch to 2D</#74C0FC>",
                            "", 160, is2D ? "/gc mode 3d" : "/gc mode 2d"));
                }
            }
            ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Lobby</#ADB5BD>", "", 120, "/gc _lobby");
            if (buttons.isEmpty()) {
                platform.openDialog(viewerId, new ModDialogSpec.Notice(
                        "<gradient:#FFB703:#FB8500><bold>✦ Player Profile & Stats</bold></gradient>", body, List.of(), back));
            } else {
                platform.openDialog(viewerId, new ModDialogSpec.MultiAction(
                        "<gradient:#FFB703:#FB8500><bold>✦ Player Profile & Stats</bold></gradient>", body, List.of(), buttons, back, 2));
            }
        }));
    }

    public void openClientModDialog(UUID playerId) {
        List<String> body = List.of(
                "<gradient:#74C0FC:#63E6BE><bold>🎲 Upgrade to 3D Tabletops!</bold></gradient>\n"
                        + "<#E9ECEF>Vanilla Java clients can play all 10 official games (plus 3rd-party modules) in 2D right away. "
                        + "Install the optional Fabric or NeoForge GameCraft mod to unlock full animated 3D tables, pieces, cards & toasts — and switch freely between 2D and 3D!</#E9ECEF>");
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        ManifestData data = manifestService.cached().orElse(null);
        if (data != null) {
            for (ManifestData.ClientModEntry cm : data.clientMods()) {
                if (cm.url() == null || cm.url().isBlank()) continue;
                buttons.add(ModDialogSpec.ButtonSpec.openUrl(
                        "<#FFD43B>" + pretty(cm.loader()) + " " + esc(cm.mcVersion()) + "</#FFD43B>",
                        "<gray>Download v" + esc(cm.version()) + "</gray>", 135, cm.url()));
            }
        }
        ModDialogSpec.ButtonSpec close = ModDialogSpec.ButtonSpec.close("<#ADB5BD>Close</#ADB5BD>", 120);
        if (buttons.isEmpty()) {
            platform.openDialog(playerId, new ModDialogSpec.Notice(
                    "<gradient:#74C0FC:#63E6BE><bold>✦ GameCraft 3D Client Mods</bold></gradient>", body, List.of(), close));
        } else {
            platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                    "<gradient:#74C0FC:#63E6BE><bold>✦ GameCraft 3D Client Mods</bold></gradient>", body, List.of(), buttons, close, 2));
        }
    }

    public void openGameSetupDialog(UUID playerId, String gameId) {
        GameModule module = modules.getModule(gameId).orElse(null);
        if (module == null) {
            tell(playerId, "<#FF6B6B>Game not found.</#FF6B6B>");
            return;
        }
        String id = module.descriptor().id();
        if (!hasPermission(playerId, "gamecraft.play." + id, hasPermission(playerId, "gamecraft.play.*", true))) {
            tell(playerId, "<#FF6B6B>You do not have permission to play " + esc(module.descriptor().displayName()) + ".</#FF6B6B>");
            return;
        }
        if (boards.usesLegacyChatFallback(playerId)) {
            tell(playerId, "<gold><bold>✦ " + esc(module.descriptor().displayName()) + "</bold></gold> <gray>— Click a mode:</gray>");
            if (module.minPlayers() <= 1) {
                platform.sendClickableChat(playerId, "  ", "<#51CF66>[▶ Solo]</#51CF66>",
                        "/gc _launch " + id + " solo medium 1 0 false", "<gray>Play solo</gray>");
            }
            if (module.supportsComputer()) {
                platform.sendClickableChat(playerId, "  ", "<#FFD43B>[vs CPU Medium]</#FFD43B>",
                        "/gc _launch " + id + " computer medium " + Math.max(2, module.minPlayers()) + " 0 false",
                        "<gray>Play vs computer</gray>");
            }
            if (module.maxPlayers() >= 2) {
                platform.sendClickableChat(playerId, "  ", "<#63E6BE>[★ Host Room]</#63E6BE>",
                        "/gc _launch " + id + " room medium " + Math.max(2, module.minPlayers()) + " 0 false",
                        "<gray>Host multiplayer room</gray>");
            }
            return;
        }
        List<ModDialogSpec.InputSpec> inputs = new ArrayList<>();

        List<ModDialogSpec.OptionEntry> modeEntries = new ArrayList<>();
        if (module.minPlayers() <= 1) modeEntries.add(new ModDialogSpec.OptionEntry("solo", "<#51CF66>Solo</#51CF66>", modeEntries.isEmpty()));
        if (module.supportsComputer()) modeEntries.add(new ModDialogSpec.OptionEntry("computer", "<#E599F7>vs Computer</#E599F7>", modeEntries.isEmpty()));
        if (module.maxPlayers() >= 2) modeEntries.add(new ModDialogSpec.OptionEntry("room", "<#63E6BE>Multiplayer Room</#63E6BE>", modeEntries.isEmpty()));
        if (modeEntries.isEmpty()) {
            modeEntries.add(new ModDialogSpec.OptionEntry("solo", "<#51CF66>Solo</#51CF66>", true));
        }
        String defaultMode = modeEntries.get(0).id();
        boolean hasModeInput = modeEntries.size() > 1;
        if (hasModeInput) {
            inputs.add(new ModDialogSpec.SingleOption("mode", "<#FFD43B>Mode</#FFD43B>", 220, modeEntries));
        }

        boolean hasSeatsInput = module.maxPlayers() > module.minPlayers();
        int defaultSeats = Math.min(module.maxPlayers(), Math.max(2, module.minPlayers()));
        if (hasSeatsInput) {
            inputs.add(new ModDialogSpec.NumberRange("seats", "<#FFD43B>Total Seats</#FFD43B>", 220,
                    module.minPlayers(), module.maxPlayers(), 1.0f, defaultSeats));
        }

        List<String> diffs = module.supportedDifficulties().isEmpty() ? List.of("medium") : module.supportedDifficulties();
        String defaultDiff = diffs.contains("medium") ? "medium" : diffs.get(0);
        boolean hasDiffInput = diffs.size() > 1;
        if (hasDiffInput) {
            List<ModDialogSpec.OptionEntry> diffEntries = diffs.stream()
                    .map(d -> new ModDialogSpec.OptionEntry(d, "<#74C0FC>" + pretty(d) + "</#74C0FC>", d.equalsIgnoreCase(defaultDiff)))
                    .toList();
            inputs.add(new ModDialogSpec.SingleOption("difficulty", "<#74C0FC>Difficulty</#74C0FC>", 220, diffEntries));
        }

        boolean hasSeatColor = id.equals("chess") || id.equals("checkers") || id.equals("ludo")
                || id.equals("chinese-checkers") || id.equals("monopoly");
        if (hasSeatColor) {
            List<ModDialogSpec.OptionEntry> colors = new ArrayList<>();
            colors.add(new ModDialogSpec.OptionEntry("random", "<#E599F7>🎲 Random</#E599F7>", true));
            switch (id) {
                case "chess" -> {
                    colors.add(new ModDialogSpec.OptionEntry("0", "<white>♔ White</white>", false));
                    colors.add(new ModDialogSpec.OptionEntry("1", "<gray>♚ Black</gray>", false));
                }
                case "checkers" -> {
                    colors.add(new ModDialogSpec.OptionEntry("0", "<#FF6B6B>● Red</#FF6B6B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("1", "<gray>● Black</gray>", false));
                }
                case "ludo" -> {
                    colors.add(new ModDialogSpec.OptionEntry("0", "<#FF6B6B>● Red</#FF6B6B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("1", "<#FFD43B>● Yellow</#FFD43B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("2", "<#4DABF7>● Blue</#4DABF7>", false));
                    colors.add(new ModDialogSpec.OptionEntry("3", "<#51CF66>● Green</#51CF66>", false));
                }
                case "chinese-checkers" -> {
                    colors.add(new ModDialogSpec.OptionEntry("0", "<#FF6B6B>★ Red</#FF6B6B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("1", "<#FFD43B>★ Yellow</#FFD43B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("2", "<#4DABF7>★ Blue</#4DABF7>", false));
                    colors.add(new ModDialogSpec.OptionEntry("3", "<#51CF66>★ Green</#51CF66>", false));
                    colors.add(new ModDialogSpec.OptionEntry("4", "<#CC5DE8>★ Purple</#CC5DE8>", false));
                    colors.add(new ModDialogSpec.OptionEntry("5", "<#FF922B>★ Orange</#FF922B>", false));
                }
                case "monopoly" -> {
                    colors.add(new ModDialogSpec.OptionEntry("0", "<#FF6B6B>🎩 Red</#FF6B6B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("1", "<#4DABF7>🎩 Blue</#4DABF7>", false));
                    colors.add(new ModDialogSpec.OptionEntry("2", "<#FFD43B>🎩 Yellow</#FFD43B>", false));
                    colors.add(new ModDialogSpec.OptionEntry("3", "<#51CF66>🎩 Green</#51CF66>", false));
                    colors.add(new ModDialogSpec.OptionEntry("4", "<white>🎩 White</white>", false));
                    colors.add(new ModDialogSpec.OptionEntry("5", "<#CC5DE8>🎩 Purple</#CC5DE8>", false));
                }
                default -> { }
            }
            inputs.add(new ModDialogSpec.SingleOption("seat", "<#FFD43B>Your Side / Color</#FFD43B>", 220, colors));
        }

        boolean hasTeams = id.equals("ludo");
        if (hasTeams) {
            inputs.add(new ModDialogSpec.BoolToggle("teams", "<#FFD43B>2 vs 2 Team Mode (4 seats)</#FFD43B>", false, "true", "false"));
        }

        boolean isBlackjack = id.equals("blackjack");
        if (isBlackjack) {
            inputs.add(new ModDialogSpec.SingleOption("bj_rounds", "<#FFD43B>🎰 Match Rounds</#FFD43B>", 220, List.of(
                    new ModDialogSpec.OptionEntry("3", "<#74C0FC>3 Rounds (Quick)</#74C0FC>", false),
                    new ModDialogSpec.OptionEntry("5", "<#51CF66>5 Rounds (Standard)</#51CF66>", true),
                    new ModDialogSpec.OptionEntry("7", "<#FFD43B>7 Rounds (Extended)</#FFD43B>", false),
                    new ModDialogSpec.OptionEntry("10", "<#FF922B>10 Rounds (High Roller)</#FF922B>", false)
            )));
            inputs.add(new ModDialogSpec.SingleOption("bj_bankroll", "<#FFD43B>💰 Starting Bankroll</#FFD43B>", 220, List.of(
                    new ModDialogSpec.OptionEntry("500", "<#74C0FC>$500 Chips</#74C0FC>", false),
                    new ModDialogSpec.OptionEntry("1000", "<#51CF66>$1,000 Chips (Standard)</#51CF66>", true),
                    new ModDialogSpec.OptionEntry("2500", "<#FFD43B>$2,500 Chips</#FFD43B>", false),
                    new ModDialogSpec.OptionEntry("5000", "<#FF922B>$5,000 VIP Stack</#FF922B>", false)
            )));
            inputs.add(new ModDialogSpec.SingleOption("bj_soft17", "<#74C0FC>🃏 Dealer Soft 17 Rule</#74C0FC>", 220, List.of(
                    new ModDialogSpec.OptionEntry("stand", "<#51CF66>Stand on Soft 17 (S17)</#51CF66>", true),
                    new ModDialogSpec.OptionEntry("hit", "<#FFD43B>Hit on Soft 17 (H17)</#FFD43B>", false)
            )));
            inputs.add(new ModDialogSpec.SingleOption("bj_decks", "<#74C0FC>🃏 Casino Shoe Size</#74C0FC>", 220, List.of(
                    new ModDialogSpec.OptionEntry("1", "<#FFD43B>1 Deck</#FFD43B>", false),
                    new ModDialogSpec.OptionEntry("2", "<#74C0FC>2 Decks</#74C0FC>", false),
                    new ModDialogSpec.OptionEntry("6", "<#51CF66>6 Decks (Casino Shoe)</#51CF66>", true)
            )));
            inputs.add(new ModDialogSpec.BoolToggle("bj_surrender", "<#63E6BE>Allow Late Surrender (50% back)</#63E6BE>", true, "true", "false"));
        }

        boolean roulette = RouletteSetup.GAME.equals(id);
        if (roulette) inputs.addAll(rouletteInputs(Map.of()));

        List<MatchTimerConfig.Preset> timerPresets = MatchTimerConfig.presetsForGame(id);
        List<ModDialogSpec.OptionEntry> timerEntries = new ArrayList<>();
        for (int i = 0; i < timerPresets.size(); i++) {
            MatchTimerConfig.Preset p = timerPresets.get(i);
            timerEntries.add(new ModDialogSpec.OptionEntry(p.id(),
                    (i == 0 ? "<#51CF66>" : "<#FFD43B>") + esc(p.label()) + (i == 0 ? "</#51CF66>" : "</#FFD43B>"),
                    i == 0));
        }
        if (!roulette) inputs.add(new ModDialogSpec.SingleOption("timer", "<#FFD43B>⏱ Timer / Clock</#FFD43B>", 220, timerEntries));

        List<MatchTimerConfig.TimeoutBehavior> timeoutBehaviors = MatchTimerConfig.supportedTimeoutBehaviors(id);
        MatchTimerConfig.TimeoutBehavior defaultBehavior = MatchTimerConfig.defaultTimeoutBehavior(id);
        boolean hasTimeoutInput = !roulette && timeoutBehaviors.size() > 1;
        if (hasTimeoutInput) {
            List<ModDialogSpec.OptionEntry> behaviorEntries = timeoutBehaviors.stream()
                    .map(b -> new ModDialogSpec.OptionEntry(b.id(),
                            "<#74C0FC>" + esc(MatchTimerConfig.timeoutBehaviorLabel(id, b)) + "</#74C0FC>",
                            b == defaultBehavior))
                    .toList();
            inputs.add(new ModDialogSpec.SingleOption("timeout", "<#FF6B6B>On Time Out</#FF6B6B>", 220, behaviorEntries));
        }

        String extrasToken = isBlackjack
                ? " bj:$(bj_rounds):$(bj_bankroll):$(bj_soft17):$(bj_decks):$(bj_surrender)"
                : roulette ? RouletteSetup.commandToken() : "";
        String template = "/gc _launch " + id
                + " " + (hasModeInput ? "$(mode)" : defaultMode)
                + " " + (hasDiffInput ? "$(difficulty)" : defaultDiff)
                + " " + (hasSeatsInput ? "$(seats)" : defaultSeats)
                + " " + (hasSeatColor ? "$(seat)" : "0")
                + " " + (hasTeams ? "$(teams)" : "false")
                + (roulette ? " unlimited" : " $(timer)")
                + " " + (hasTimeoutInput ? "$(timeout)" : defaultBehavior.id())
                + extrasToken;

        ModDialogSpec.ButtonSpec confirm = inputs.isEmpty()
                ? ModDialogSpec.ButtonSpec.runCommand("<#51CF66>▶ Play / Create Room</#51CF66>", "", 150, template)
                : ModDialogSpec.ButtonSpec.commandTemplate("<#51CF66>▶ Play / Create Room</#51CF66>", "", 150, template);
        ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Back</#ADB5BD>", "", 120, "/gc _lobby");

        platform.openDialog(playerId, new ModDialogSpec.Confirmation(
                "<gradient:#FFB703:#FB8500><bold>✦ " + esc(module.descriptor().displayName()) + " Setup</bold></gradient>",
                List.of("<#E9ECEF>" + esc(module.descriptor().description()) + "</#E9ECEF>"),
                inputs, confirm, back));
    }

    public void launchGame(UUID playerId, String gameId, String modeRaw, String difficultyRaw,
                           String seatsRaw, String seatRaw, boolean teamMode) {
        launchGame(playerId, gameId, modeRaw, difficultyRaw, seatsRaw, seatRaw, teamMode, "unlimited", "", "");
    }

    public void launchGame(UUID playerId, String gameId, String modeRaw, String difficultyRaw,
                           String seatsRaw, String seatRaw, boolean teamMode,
                           String timerRaw, String timeoutRaw) {
        launchGame(playerId, gameId, modeRaw, difficultyRaw, seatsRaw, seatRaw, teamMode, timerRaw, timeoutRaw, "");
    }

    public void launchGame(UUID playerId, String gameId, String modeRaw, String difficultyRaw,
                           String seatsRaw, String seatRaw, boolean teamMode,
                           String timerRaw, String timeoutRaw, String extrasRaw) {
        if (!hasPermission(playerId, "gamecraft.use", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to use GameCraft.</#FF6B6B>");
            return;
        }
        if (boards.isLegacyBlocked(playerId)) {
            tell(playerId, "<#FF6B6B>Please join on Minecraft 1.21.6+ to play GameCraft on this server.</#FF6B6B>");
            return;
        }
        GameModule module = modules.getModule(gameId).orElse(null);
        if (module == null) {
            tell(playerId, "<#FF6B6B>Game not found: " + esc(gameId) + "</#FF6B6B>");
            return;
        }
        String id = module.descriptor().id();
        if (!hasPermission(playerId, "gamecraft.play." + id, hasPermission(playerId, "gamecraft.play.*", true))) {
            tell(playerId, "<#FF6B6B>You do not have permission to play " + esc(module.descriptor().displayName()) + ".</#FF6B6B>");
            return;
        }
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos != null && !config.isWorldAllowed(pos.worldKey())
                && !hasPermission(playerId, "gamecraft.bypass.world", isAdmin(playerId))) {
            tell(playerId, "<#FF6B6B>GameCraft matches are disabled in dimension " + esc(pos.worldKey()) + ".</#FF6B6B>");
            return;
        }
        String mode = modeRaw == null ? "computer" : modeRaw.trim().toLowerCase(Locale.ROOT);
        if (RouletteSetup.GAME.equals(id) && mode.equals("rules")) {
            try {
                rooms.setRouletteRules(playerId, RouletteSetup.fromCommandToken(extrasRaw));
                openRoomDialog(playerId);
            } catch (IllegalStateException ex) {
                tell(playerId, safeRawOrError(ex));
            }
            return;
        }
        boolean isSolo = mode.equals("solo");
        boolean isRoom = mode.equals("room") || mode.equals("multiplayer") || mode.equals("pvp");
        boolean computer = mode.equals("computer") || mode.equals("ai") || mode.equals("cpu");
        if (!isSolo && !isRoom && !computer) {
            tell(playerId, "<#FFD43B>Unknown mode '" + esc(modeRaw) + "'. Use solo, computer, or room.</#FFD43B>");
            return;
        }
        if (isSolo && module.minPlayers() > 1) {
            tell(playerId, "<#FF6B6B>" + esc(module.descriptor().displayName()) + " requires at least "
                    + module.minPlayers() + " players. Use computer or room mode.</#FF6B6B>");
            return;
        }
        if (computer && !module.supportsComputer()) {
            tell(playerId, "<#FF6B6B>" + esc(module.descriptor().displayName()) + " does not have a computer opponent.</#FF6B6B>");
            return;
        }
        String difficulty = difficultyRaw == null ? "medium" : difficultyRaw.toLowerCase(Locale.ROOT);
        int seats = parseRoundedInt(seatsRaw, Math.max(2, module.minPlayers()));
        boolean teams = teamMode && !isSolo && module.descriptor().id().equals("ludo");
        if (teams) seats = 4;
        if (isSolo) seats = 1;
        else seats = Math.max(Math.max(2, module.minPlayers()), Math.min(module.maxPlayers(), seats));

        int hostSeat = 0;
        if ("random".equalsIgnoreCase(seatRaw)) {
            hostSeat = ThreadLocalRandom.current().nextInt(Math.max(1, seats));
        } else {
            hostSeat = Math.max(0, Math.min(seats - 1, parseRoundedInt(seatRaw, 0)));
        }
        teams = teams && seats == 4;
        MatchTimerConfig timerConfig = MatchTimerConfig.unlimited();
        try {
            timerConfig = MatchTimerConfig.parseSpec(id, timerRaw, MatchTimerConfig.TimeoutBehavior.parse(timeoutRaw));
        } catch (IllegalArgumentException ignored) { }

        Map<String, String> customProps = RouletteSetup.GAME.equals(id)
                ? RouletteSetup.fromCommandToken(extrasRaw) : parseLaunchExtras(extrasRaw);

        if (isRoom) {
            try {
                rooms.create(playerId, module, seats, difficulty, teams, hostSeat, timerConfig, customProps);
                openRoomDialog(playerId);
            } catch (IllegalArgumentException | IllegalStateException ex) {
                tell(playerId, safeRawOrError(ex));
            }
            return;
        }
        Map<String, String> props = new HashMap<>(customProps);
        if (computer) props.put("human-seat-order", Integer.toString(hostSeat));
        if (teams) props.put("team-mode", "true");
        props.putAll(timerConfig.toProperties());

        ModFurnitureManager.GameTablePlacement table;
        try {
            List<GameLocation> activeOrigins = sessions.getActiveSessions().stream()
                    .map(GameSession::origin).toList();
            table = furniture.findOrPlaceGameTableForMatch(module.descriptor().id(), playerId, activeOrigins);
        } catch (RuntimeException ex) {
            logIfUnexpected("placing table for " + module.descriptor().id(), ex);
            tell(playerId, "<#FF6B6B>" + esc(safeErrorMessage(ex)) + "</#FF6B6B>");
            return;
        }
        try {
            GameSession session = sessions.createSession(module.descriptor().id(), List.of(playerId),
                    difficulty, table.origin(), computer, seats, props);
            if (table.temporary()) sessions.attachTemporaryFurniture(session.sessionId(), table.furnitureId());
            session.broadcastMessage("<#63E6BE>✦ Press <bold><#FFD43B>TAB</#FFD43B></bold> anytime to see every player, computer bot, and live standings!</#63E6BE>");
        } catch (RuntimeException ex) {
            if (table.temporary()) furniture.remove(table.furnitureId());
            logIfUnexpected("starting match " + module.descriptor().id(), ex);
            tell(playerId, "<#FF6B6B>" + esc(safeErrorMessage(ex)) + "</#FF6B6B>");
        }
    }

    public void openInvitationsDialog(UUID playerId) {
        List<ModRoomManager.InviteView> invites = rooms.pendingInvites(playerId);
        ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Lobby</#ADB5BD>", "", 120, "/gc _lobby");
        if (invites.isEmpty()) {
            platform.openDialog(playerId, new ModDialogSpec.Notice(
                    "<gradient:#FFB703:#FB8500><bold>✦ Invitations</bold></gradient>",
                    List.of("<#ADB5BD>You have no pending room invitations.</#ADB5BD>"), List.of(), back));
            return;
        }
        List<ModDialogSpec.ButtonSpec> buttons = invites.stream().map(inv ->
                ModDialogSpec.ButtonSpec.runCommand(
                        "<#51CF66>✓ Join " + esc(inv.hostName()) + "'s " + esc(pretty(inv.gameId())) + " (" + inv.joined() + "/" + inv.capacity() + ")</#51CF66>",
                        "", 220, "/gc accept " + inv.hostName())).toList();
        platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                "<gradient:#FFB703:#FB8500><bold>✦ Invitations</bold></gradient>",
                List.of("<#ADB5BD>Click an invitation to join the room:</#ADB5BD>"), List.of(), buttons, back, 1));
    }

    public void openRoomDialog(UUID playerId) {
        ModRoomManager.RoomView room = rooms.roomView(playerId);
        ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Lobby</#ADB5BD>", "", 120, "/gc _lobby");
        if (room == null) {
            platform.openDialog(playerId, new ModDialogSpec.Notice(
                    "<gradient:#FFB703:#FB8500><bold>✦ Multiplayer Room</bold></gradient>",
                    List.of("<#ADB5BD>You aren't in a room yet. Choose a game in /gc play and select Multiplayer Room.</#ADB5BD>"),
                    List.of(), back));
            return;
        }
        List<String> body = List.of(
                "<#63E6BE><bold>" + esc(pretty(room.gameId())) + "</bold></#63E6BE> <dark_gray>•</dark_gray> <#FFD43B>"
                        + room.joined() + "/" + room.capacity() + " seats</#FFD43B>" + (room.teamMode() ? " <dark_gray>•</dark_gray> <#E599F7>2v2</#E599F7>" : ""),
                "<#ADB5BD>Players:</#ADB5BD> <#E9ECEF>" + esc(String.join(", ", room.memberNames())) + "</#E9ECEF>",
                room.rouletteRules().isBlank()
                        ? "<#ADB5BD>Timer:</#ADB5BD> <#FFD43B>⏱ " + esc(room.timerConfig().summaryLabel(room.gameId())) + "</#FFD43B>"
                        : "<#ADB5BD>Rules:</#ADB5BD> <#FFD43B>" + esc(room.rouletteRules()) + "</#FFD43B>");
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (room.host()) {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#51CF66>✉ Invite Online Players</#51CF66>", "", 200, "/gc _invite_ui"));
            boolean rouletteRoom = RouletteSetup.GAME.equals(room.gameId());
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                    rouletteRoom ? "<#FFD43B>Configure Roulette</#FFD43B>"
                            : "<#FFD43B>⏱ Configure Timer (" + esc(room.timerConfig().compactRuleLabel()) + ")</#FFD43B>",
                    rouletteRoom ? "Change the house rules and bot seats" : "Choose a timer and timeout behavior",
                    200, "/gc _room_timer_ui"));
            buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#FFD43B>▶ Start Multiplayer Match</#FFD43B>",
                    room.fillsBots() ? "Fill open seats with bots" : "", 200, "/gc start"));
            buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#FF6B6B>✕ Cancel Room</#FF6B6B>", "", 200, "/gc cancel"));
        } else {
            buttons.add(ModDialogSpec.ButtonSpec.runCommand("<#FF6B6B>✕ Leave Room</#FF6B6B>", "", 200, "/gc _leave"));
        }
        platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                "<gradient:#FFB703:#FB8500><bold>✦ Multiplayer Room</bold></gradient>", body, List.of(), buttons, back, 1));
    }

    public void cmdTimer(UUID playerId, String specRaw, String behaviorRaw) {
        if (!hasPermission(playerId, "gamecraft.use", true)) {
            tell(playerId, "<#FF6B6B>You do not have permission to use GameCraft.</#FF6B6B>");
            return;
        }
        ModRoomManager.RoomView room = rooms.roomView(playerId);
        if (room != null && RouletteSetup.GAME.equals(room.gameId())) {
            if (room.host() && !boards.usesLegacyChatFallback(playerId)) {
                openRoomTimerDialog(playerId);
            } else {
                tell(playerId, "<gold>Roulette rules:</gold> " + esc(room.rouletteRules()));
            }
            return;
        }
        if (specRaw == null || specRaw.isBlank()) {
            if (room != null && room.host()) {
                if (boards.usesLegacyChatFallback(playerId)) {
                    tell(playerId, "<#FFD43B>⏱ Room Timer:</#FFD43B> <white>" + esc(room.timerConfig().summaryLabel(room.gameId())) + "</white>");
                    tell(playerId, "<gray>Use /gc timer unlimited, /gc timer 5+3, /gc timer 30s draw-card, or /gc timer 20s eliminate.</gray>");
                } else {
                    openRoomTimerDialog(playerId);
                }
                return;
            }
            if (room != null) {
                tell(playerId, "<#FFD43B>⏱ Room Timer:</#FFD43B> <white>"
                        + esc(room.timerConfig().summaryLabel(room.gameId())) + "</white> <gray>(Only the host can change it.)</gray>");
                return;
            }
            GameSession active = sessions.getPlayerSession(playerId).orElse(null);
            if (active != null) {
                if (RouletteSetup.GAME.equals(active.moduleId())) {
                    tell(playerId, "<gold>The Roulette HUD shows the active seat's betting countdown.</gold>");
                    return;
                }
                MatchTimerConfig cfg = MatchTimerConfig.fromProperties(active.properties(), active.moduleId());
                tell(playerId, "<#FFD43B>⏱ Active Match Timer:</#FFD43B> <white>" + esc(cfg.summaryLabel(active.moduleId())) + "</white>");
                return;
            }
            tell(playerId, "<#FFD43B>⏱ Timer Usage:</#FFD43B> <gray>Host a room first (/gc play), then run:</gray>");
            tell(playerId, "<#63E6BE>/gc timer unlimited</#63E6BE> <dark_gray>•</dark_gray> <#63E6BE>/gc timer 5+3</#63E6BE> <dark_gray>•</dark_gray> <#63E6BE>/gc timer 30s draw-card</#63E6BE> <dark_gray>•</dark_gray> <#63E6BE>/gc timer 20s eliminate</#63E6BE>");
            return;
        }
        try {
            rooms.setTimer(playerId, specRaw, behaviorRaw);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            tell(playerId, safeRawOrError(ex));
        }
    }

    private static List<ModDialogSpec.InputSpec> rouletteInputs(Map<String, String> settings) {
        List<ModDialogSpec.InputSpec> inputs = new ArrayList<>();
        for (RouletteSetup.Field field : RouletteSetup.FIELDS) {
            String selected = field.selected(settings);
            List<ModDialogSpec.OptionEntry> choices = field.choices().stream()
                    .map(value -> new ModDialogSpec.OptionEntry(value, field.display(value), value.equals(selected)))
                    .toList();
            inputs.add(new ModDialogSpec.SingleOption(field.inputId(), field.label(), 220, choices));
        }
        return inputs;
    }

    public void openRoomTimerDialog(UUID hostId) {
        ModRoomManager.RoomView room = rooms.roomView(hostId);
        if (room == null || !room.host()) {
            tell(hostId, "<#FFD43B>Host a multiplayer room first to configure timer settings.</#FFD43B>");
            return;
        }
        String gameId = room.gameId();
        if (RouletteSetup.GAME.equals(gameId)) {
            var save = ModDialogSpec.ButtonSpec.commandTemplate("Save rules", "", 140,
                    "/gc _launch roulette rules medium 2 0 false unlimited auto-move" + RouletteSetup.commandToken());
            var back = ModDialogSpec.ButtonSpec.runCommand("Back", "", 120, "/gc room");
            platform.openDialog(hostId, new ModDialogSpec.Confirmation("<gold>Roulette room rules</gold>", List.of(),
                    rouletteInputs(room.rouletteSettings()), save, back));
            return;
        }
        MatchTimerConfig cur = room.timerConfig();
        List<String> body = List.of(
                "<#FFD43B>Current Timer:</#FFD43B> <white><bold>" + esc(cur.summaryLabel(gameId)) + "</bold></white>\n"
                        + "<#ADB5BD>Pick Unlimited, a preset, custom time/increment, or timeout behavior:</#ADB5BD>");
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                "<#E599F7><bold>⚙ Custom Time & Behavior…</bold></#E599F7>",
                "<#ADB5BD>Enter any custom clock+increment (e.g. 7+4), move time (e.g. 25s), or unlimited</#ADB5BD>",
                155, "/gc _room_timer_custom_ui"));
        for (MatchTimerConfig.Preset preset : MatchTimerConfig.presetsForGame(gameId)) {
            boolean selected = (!cur.isTimed() && !preset.config().isTimed())
                    || (cur.mode() == preset.config().mode()
                    && cur.initialSeconds() == preset.config().initialSeconds()
                    && cur.incrementSeconds() == preset.config().incrementSeconds()
                    && cur.moveSeconds() == preset.config().moveSeconds());
            String lbl = (selected ? "<#51CF66><bold>✓ " : "<#FFD43B>") + esc(preset.label()) + (selected ? "</bold></#51CF66>" : "</#FFD43B>");
            buttons.add(ModDialogSpec.ButtonSpec.runCommand(lbl, "", 155, "/gc _room_timer " + preset.id()));
        }
        List<MatchTimerConfig.TimeoutBehavior> behaviors = MatchTimerConfig.supportedTimeoutBehaviors(gameId);
        if (behaviors.size() > 1) {
            for (MatchTimerConfig.TimeoutBehavior b : behaviors) {
                boolean active = cur.timeoutBehavior() == b;
                String lbl = (active ? "<#63E6BE><bold>● " : "<#74C0FC>") + "Timeout: "
                        + esc(MatchTimerConfig.timeoutBehaviorLabel(gameId, b)) + (active ? "</bold></#63E6BE>" : "</#74C0FC>");
                buttons.add(ModDialogSpec.ButtonSpec.runCommand(lbl, "", 155, "/gc _room_timeout " + b.id()));
            }
        }
        ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Back to Room</#ADB5BD>", "", 140, "/gc room");
        platform.openDialog(hostId, new ModDialogSpec.MultiAction(
                "<gradient:#FFB703:#FB8500><bold>⏱ Configure Room Timer</bold></gradient>", body, List.of(), buttons, back, 2));
    }

    public void openCustomTimerDialog(UUID hostId) {
        ModRoomManager.RoomView room = rooms.roomView(hostId);
        if (room == null || !room.host()) return;
        String gameId = room.gameId();
        MatchTimerConfig cur = room.timerConfig();
        String initialSpec = !cur.isTimed() ? "unlimited"
                : cur.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK ? cur.compactRuleLabel()
                : cur.mode() == MatchTimerConfig.Mode.PER_MOVE ? cur.moveSeconds() + "s"
                : MatchTimerConfig.formatCompactDuration(cur.initialSeconds());
        String examples = MatchTimerConfig.supportsPlayerClock(gameId)
                ? "unlimited, 5+3, 10+5, 2+1, 90s+2s, 30s, 45s"
                : MatchTimerConfig.supportsMatchLimit(gameId)
                ? "unlimited, 30s, 45s, 5m, 10m, 15m"
                : "unlimited, 15s, 25s, 45s, 1m30s, 2m";
        List<String> body = List.of("<#E9ECEF>Enter any custom timer format or <#51CF66>unlimited</#51CF66>:\n"
                + "<#ADB5BD>Examples: <#FFD43B>" + esc(examples) + "</#FFD43B></#ADB5BD>");
        List<ModDialogSpec.InputSpec> inputs = new ArrayList<>();
        inputs.add(new ModDialogSpec.TextInput("custom_time", "<#FFD43B>Custom Time / Clock</#FFD43B>", 240, initialSpec));
        List<MatchTimerConfig.TimeoutBehavior> behaviors = MatchTimerConfig.supportedTimeoutBehaviors(gameId);
        boolean hasTimeout = behaviors.size() > 1;
        if (hasTimeout) {
            List<ModDialogSpec.OptionEntry> entries = behaviors.stream()
                    .map(b -> new ModDialogSpec.OptionEntry(b.id(),
                            "<#74C0FC>" + esc(MatchTimerConfig.timeoutBehaviorLabel(gameId, b)) + "</#74C0FC>",
                            b == cur.timeoutBehavior()))
                    .toList();
            inputs.add(new ModDialogSpec.SingleOption("timeout", "<#FF6B6B>On Time Out</#FF6B6B>", 240, entries));
        }
        String template = "/gc _room_timer_apply " + (hasTimeout ? "$(timeout)" : cur.timeoutBehavior().id()) + " $(custom_time)";
        ModDialogSpec.ButtonSpec confirm = ModDialogSpec.ButtonSpec.commandTemplate("<#51CF66>✓ Apply Timer</#51CF66>", "", 140, template);
        ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Presets</#ADB5BD>", "", 120, "/gc _room_timer_ui");
        platform.openDialog(hostId, new ModDialogSpec.Confirmation(
                "<gradient:#FFB703:#FB8500><bold>⚙ Custom Room Timer</bold></gradient>", body, inputs, confirm, back));
    }

    public void handleRoomTimerPreset(UUID hostId, String specRaw) {
        try {
            rooms.setTimer(hostId, specRaw, null);
            openRoomTimerDialog(hostId);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            tell(hostId, safeRawOrError(ex));
        }
    }

    public void handleRoomTimeoutBehavior(UUID hostId, String behaviorRaw) {
        MatchTimerConfig.TimeoutBehavior b = MatchTimerConfig.TimeoutBehavior.parse(behaviorRaw);
        if (b == null) {
            tell(hostId, "<#FF6B6B>Unknown timeout behavior.</#FF6B6B>");
            return;
        }
        try {
            rooms.setTimeoutBehavior(hostId, b);
            openRoomTimerDialog(hostId);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            tell(hostId, safeRawOrError(ex));
        }
    }

    public void handleRoomTimerCustomApply(UUID hostId, String behaviorRaw, String specRaw) {
        try {
            rooms.setTimer(hostId, specRaw == null ? "unlimited" : specRaw.trim(), behaviorRaw);
            openRoomDialog(hostId);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            tell(hostId, "<#FF6B6B>" + esc(safeErrorMessage(ex)) + "</#FF6B6B>");
            openCustomTimerDialog(hostId);
        }
    }

    public void openInviteCandidatesDialog(UUID playerId) {
        ModDialogSpec.ButtonSpec back = ModDialogSpec.ButtonSpec.runCommand("<#ADB5BD>← Room</#ADB5BD>", "", 120, "/gc room");
        List<ModRoomManager.InviteCandidate> candidates;
        try {
            candidates = rooms.onlineInviteCandidates(playerId);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            tell(playerId, safeRawOrError(ex));
            return;
        }
        if (candidates.isEmpty()) {
            platform.openDialog(playerId, new ModDialogSpec.Notice(
                    "<gradient:#FFB703:#FB8500><bold>✦ Invite Players</bold></gradient>",
                    List.of("<#ADB5BD>No eligible online players available to invite.</#ADB5BD>"), List.of(), back));
            return;
        }
        List<ModDialogSpec.ButtonSpec> buttons = candidates.stream().map(c ->
                ModDialogSpec.ButtonSpec.runCommand("<#FFD43B>" + esc(c.name()) + "</#FFD43B>",
                        "<#ADB5BD>Invite " + esc(c.name()) + "</#ADB5BD>", 150, "/gc invite " + c.name())).toList();
        platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                "<gradient:#FFB703:#FB8500><bold>✦ Invite Players</bold></gradient>",
                List.of("<#ADB5BD>Click a player to send an invite:</#ADB5BD>"), List.of(), buttons, back, 2));
    }

    public void handleChoiceCommand(UUID playerId, String sessionIdRaw, String actionType, String choice) {
        try {
            UUID sid = UUID.fromString(sessionIdRaw);
            GameSession session = sessions.getSession(sid).orElse(null);
            if (session != null && boards.isValidChoice(sid, playerId, actionType, choice)) {
                session.sendAction(new GameAction(actionType, playerId, Map.of("choice", choice)));
            }
        } catch (IllegalArgumentException ignored) { }
    }

    public void cmdPlaceFurniture(UUID playerId, String kind, String gameId) {
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos == null || !pos.hasLookTarget()) {
            tell(playerId, "<#FFD43B>Look at a block within 6 blocks first.</#FFD43B>");
            return;
        }
        handleFurnitureItemUse(playerId, kind, gameId, pos.worldId(), pos.lookX(), pos.lookY() + 1, pos.lookZ());
    }

    public void cmdGiveFurniture(UUID senderId, String kind, String gameId, String targetName) {
        UUID target = (targetName == null || targetName.isBlank()) ? senderId : platform.findPlayerByName(targetName);
        if (target == null) {
            tell(senderId, "<#FF6B6B>That player is not online.</#FF6B6B>");
            return;
        }
        try {
            String game = ModFurnitureManager.requireSupportedGame(gameId);
            String label = pretty(game) + ("table".equals(kind) ? " Table" : " Chair");
            String model = "table".equals(kind) ? ModFurnitureManager.tableModelFor(game) : ModFurnitureManager.chairModelFor(game);
            platform.giveFurnitureItem(target, kind, game, label, model);
            tell(senderId, "<#51CF66>✦ Gave " + esc(label) + " to <#4DABF7>" + esc(platform.playerName(target)) + "</#4DABF7>.</#51CF66>");
        } catch (IllegalArgumentException ex) {
            tell(senderId, "<#FF6B6B>" + esc(safeErrorMessage(ex)) + "</#FF6B6B>");
        }
    }

    public void cmdRemoveFurniture(UUID playerId) {
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos == null || !pos.hasLookTarget()) {
            tell(playerId, "<#FFD43B>Look at a GameCraft table or chair within 6 blocks first.</#FFD43B>");
            return;
        }
        UUID id = furniture.furnitureAt(pos.worldId(), pos.lookX(), pos.lookY(), pos.lookZ());
        if (id == null) {
            tell(playerId, "<#ADB5BD>That block is not part of a GameCraft table or chair.</#ADB5BD>");
            return;
        }
        if (furniture.remove(id)) tell(playerId, "<#51CF66>✓ Removed GameCraft furniture.</#51CF66>");
    }

    public void cmdToggleModule(UUID senderId, String moduleId, boolean enable) {
        String id = moduleId.toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z][a-z0-9-]{1,31}")) {
            tell(senderId, "<#FF6B6B>Invalid module ID.</#FF6B6B>");
            return;
        }
        try {
            config.setModuleEnabled(id, enable);
            tell(senderId, "<#51CF66>✓ Marked <#FFD43B>" + esc(id) + "</#FFD43B> as "
                    + (enable ? "enabled" : "disabled") + ". Restart the server to apply.</#51CF66>");
        } catch (IOException ex) {
            tell(senderId, "<#FF6B6B>Failed to save config.yml: " + esc(ex.getMessage()) + "</#FF6B6B>");
        }
    }

    public void cmdReload(UUID senderId) {
        config.reload();
        manifestService.reconfigure(config.manifestUrl(), config.manifestAllowCustomHosts());
        if (config.manifestEnabled()) manifestService.refreshAsync();
        String modMsg = modules.reloadModules();
        tell(senderId, "<#51CF66>✓ GameCraft config.yml & manifest reloaded.</#51CF66> <#74C0FC>" + esc(modMsg) + "</#74C0FC>");
    }

    public List<String> leaderboardGames() {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        set.add("overall");
        set.addAll(DEFAULT_OFFICIAL_GAMES);
        for (GameModule m : modules.loadedModules()) set.add(m.descriptor().id().toLowerCase(Locale.ROOT));
        return List.copyOf(set);
    }

    public List<String> allKnownGameIds() {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>(DEFAULT_OFFICIAL_GAMES);
        for (GameModule m : modules.loadedModules()) set.add(m.descriptor().id().toLowerCase(Locale.ROOT));
        return List.copyOf(set);
    }

    private static Map<String, String> parseLaunchExtras(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        Map<String, String> out = new HashMap<>();
        String trimmed = raw.trim();
        if (trimmed.startsWith("bj:")) {
            String[] p = trimmed.split(":");
            if (p.length >= 2 && !p[1].isBlank()) out.put("bj-rounds", p[1]);
            if (p.length >= 3 && !p[2].isBlank()) out.put("bj-bankroll", p[2]);
            if (p.length >= 4 && !p[3].isBlank()) out.put("bj-soft17", p[3]);
            if (p.length >= 5 && !p[4].isBlank()) out.put("bj-decks", p[4]);
            if (p.length >= 6 && !p[5].isBlank()) out.put("bj-surrender", p[5]);
        }
        return out;
    }

    private void tell(UUID playerId, String mini) {
        if (playerId != null && platform.isOnline(playerId)) platform.sendChat(playerId, PREFIX + mini);
    }

    private static String onOff(boolean b) { return b ? "<#51CF66>on</#51CF66>" : "<dark_gray>off</dark_gray>"; }

    private static int parseRoundedInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try { return Math.round(Float.parseFloat(raw.trim())); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static String pretty(String s) {
        if (s == null || s.isBlank()) return "GameCraft";
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "overall" -> "Overall";
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> Character.toUpperCase(s.charAt(0)) + s.substring(1).replace('-', ' ');
        };
    }

    private void logIfUnexpected(String context, Throwable ex) {
        boolean expectedUserError = (ex instanceof IllegalArgumentException || ex instanceof IllegalStateException)
                && ex.getMessage() != null && !ex.getMessage().isBlank() && ex.getCause() == null;
        if (!expectedUserError) {
            platform.logger().log(java.util.logging.Level.WARNING, "Unexpected error while " + context, ex);
        }
    }

    private static String safeErrorMessage(Throwable ex) {
        if (ex == null) return "An unexpected error occurred.";
        String msg = ex.getMessage();
        if (msg != null && !msg.isBlank()) return msg;
        Throwable cause = ex.getCause();
        if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }
        return "Unexpected error (" + ex.getClass().getSimpleName() + "). Check server logs for details.";
    }

    private static String safeRawOrError(Throwable ex) {
        if (ex != null && ex.getMessage() != null && !ex.getMessage().isBlank()) return ex.getMessage();
        return "<#FF6B6B>" + esc(safeErrorMessage(ex)) + "</#FF6B6B>";
    }

    private static String esc(String s) { return MiniMessageParser.escape(s == null ? "" : s); }

    @Override
    public void close() {
        matchChatEnabled.clear();
        sessions.close();
        modules.close();
        boards.close();
        furniture.close();
        asyncPool.shutdown();
        try {
            if (!asyncPool.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS)) {
                asyncPool.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            asyncPool.shutdownNow();
        }
    }
}
