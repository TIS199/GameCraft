package io.github.tis199.gamecraft.mod.session;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionManager;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.ModDialogSpec;
import io.github.tis199.gamecraft.mod.ModPlatform;
import io.github.tis199.gamecraft.mod.compat.ModLuckPermsBridge;
import io.github.tis199.gamecraft.mod.config.ModConfig;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.mod.module.ModModuleManager;
import io.github.tis199.gamecraft.mod.stats.ModDatabaseStore;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Owns active GameCraft matches, hotbar controls, inventory protection, BossBar, and TabList HUD on Fabric &amp; NeoForge. */
public final class ModSessionManager implements GameSessionManager, AutoCloseable {
    private final ModPlatform platform;
    private final ModConfig config;
    private final ModFurnitureManager furniture;
    private volatile ModModuleManager modules;
    private volatile ModBoardService boards;
    private volatile ModDatabaseStore database;
    private volatile Consumer<GameSession> onMatchStart;
    private volatile Consumer<GameSession> onMatchEnd;
    private volatile Consumer<UUID> onPlayerDetach;

    private final Map<UUID, ModSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerToSession = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> tempFurnitureBySession = new ConcurrentHashMap<>();
    private final Set<UUID> capturedInventories = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastMatchStartMs = new ConcurrentHashMap<>();

    public ModSessionManager(ModPlatform platform, ModConfig config, ModFurnitureManager furniture) {
        this.platform = platform;
        this.config = config;
        this.furniture = furniture;
    }

    public void attach(ModModuleManager modules, ModBoardService boards) {
        this.modules = modules;
        this.boards = boards;
    }

    public void attachFeatures(ModDatabaseStore database, Consumer<GameSession> onMatchStart, Consumer<GameSession> onMatchEnd) {
        attachFeatures(database, onMatchStart, onMatchEnd, null);
    }

    public void attachFeatures(ModDatabaseStore database, Consumer<GameSession> onMatchStart,
                               Consumer<GameSession> onMatchEnd, Consumer<UUID> onPlayerDetach) {
        this.database = database;
        this.onMatchStart = onMatchStart;
        this.onMatchEnd = onMatchEnd;
        this.onPlayerDetach = onPlayerDetach;
    }

    public ModBoardService boards() { return boards; }
    public ModDatabaseStore database() { return database; }

    public String formatFlaggedPlayer(UUID playerId, String name, boolean viewerIsBedrock) {
        if (!config.flagsEnabled() || playerId == null) {
            return MiniMessageParser.escape(name == null ? "Player" : name);
        }
        String code = database != null
                ? database.getCachedProfile(playerId, name).countryCode()
                : CountryCatalog.EARTH;
        return CountryCatalog.formatPlayerMini(code, name, config.flagGlyphsEnabled() && !viewerIsBedrock);
    }

    void recordMatchOutcome(ProfileStatsStore.MatchOutcome outcome) {
        ModDatabaseStore db = database;
        if (db != null) db.recordMatch(outcome);
    }

    void notifyMatchEnded(GameSession session) {
        Consumer<GameSession> cb = onMatchEnd;
        if (cb != null) cb.accept(session);
    }

    @Override
    public GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                                     GameLocation origin, boolean computerOpponent, int totalPlayers) {
        return createSession(moduleId, players, difficulty, origin, computerOpponent, totalPlayers, Map.of());
    }

    @Override
    public GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                                     GameLocation origin, boolean computerOpponent, int totalPlayers,
                                     Map<String, String> properties) {
        if (moduleId == null || difficulty == null || origin == null || players == null || players.isEmpty()) {
            throw new IllegalArgumentException("A game, difficulty, origin, and at least one human player are required");
        }
        for (UUID id : players) {
            if (id == null) {
                throw new IllegalArgumentException("Player list must contain unique non-null player IDs");
            }
        }
        List<UUID> humans = List.copyOf(players);
        if (new HashSet<>(humans).size() != humans.size()) {
            throw new IllegalArgumentException("Player list must contain unique player IDs");
        }
        GameModule module = modules.getModule(moduleId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown or disabled game: " + moduleId));
        if (totalPlayers < module.minPlayers() || totalPlayers > module.maxPlayers()) {
            throw new IllegalArgumentException(module.descriptor().displayName() + " supports "
                    + module.minPlayers() + "–" + module.maxPlayers() + " seats");
        }
        if (totalPlayers < humans.size()
                || (computerOpponent && totalPlayers <= humans.size())
                || (!computerOpponent && totalPlayers != humans.size())) {
            throw new IllegalArgumentException("Seat count does not match human/computer players");
        }
        if (computerOpponent && !module.supportsComputer()) {
            throw new IllegalArgumentException(module.descriptor().displayName() + " has no computer opponent");
        }
        int maxGlobal = config.maxConcurrentMatches();
        if (maxGlobal > 0 && sessions.size() >= maxGlobal) {
            throw new IllegalStateException("Server match limit reached (" + maxGlobal + " active matches). Try again shortly.");
        }
        int maxPerWorld = config.maxMatchesPerWorld();
        if (maxPerWorld > 0) {
            long inWorld = sessions.values().stream().filter(s -> s.origin().worldId().equals(origin.worldId())).count();
            if (inWorld >= maxPerWorld) {
                throw new IllegalStateException("This dimension has reached its active match limit (" + maxPerWorld + ").");
            }
        }
        String originWorldKey = platform.worldKeyForId(origin.worldId());
        for (UUID id : humans) {
            if (!platform.isOnline(id)) {
                throw new IllegalArgumentException("All players must be online to start a match");
            }
            if (config.luckPermsEnabled()) {
                boolean canUse = ModLuckPermsBridge.hasPermission(id, "gamecraft.use", true);
                boolean canGame = ModLuckPermsBridge.hasPermission(id, "gamecraft.play." + moduleId.toLowerCase(Locale.ROOT),
                        ModLuckPermsBridge.hasPermission(id, "gamecraft.play.*", true));
                if (!canUse || !canGame) {
                    throw new IllegalStateException("A player does not have permission to play " + module.descriptor().displayName());
                }
            }
            if (boards != null && boards.isLegacyBlocked(id)) {
                throw new IllegalStateException("Minecraft 1.21.6+ is required to play GameCraft on this server.");
            }
            boolean bypassWorld = config.luckPermsEnabled()
                    ? ModLuckPermsBridge.hasPermission(id, "gamecraft.bypass.world", platform.isAdmin(id))
                    : platform.isAdmin(id);
            if (!bypassWorld && !config.isWorldAllowed(originWorldKey)) {
                throw new IllegalStateException("GameCraft matches are disabled in dimension " + originWorldKey + ".");
            }
            int cooldownSec = config.matchCooldownSeconds();
            boolean bypassCooldown = config.luckPermsEnabled()
                    ? ModLuckPermsBridge.hasPermission(id, "gamecraft.bypass.cooldown", platform.isAdmin(id))
                    : platform.isAdmin(id);
            if (cooldownSec > 0 && !bypassCooldown) {
                Long prev = lastMatchStartMs.get(id);
                if (prev != null) {
                    long rem = (cooldownSec * 1000L) - (System.currentTimeMillis() - prev);
                    if (rem > 0) {
                        throw new IllegalStateException("Please wait " + ((rem + 999) / 1000) + "s before starting another match.");
                    }
                }
            }
            if (boards != null && !boards.isClientReadyOrBedrock(id)) {
                throw new IllegalArgumentException("2D mode is disabled; install the GameCraft Fabric/NeoForge client mod (or join via GeyserMC on Bedrock) before playing");
            }
            if (playerToSession.containsKey(id)) {
                throw new IllegalStateException("A player is already in a game session");
            }
        }

        UUID sessionId = UUID.randomUUID();
        ModSession session = new ModSession(this, platform, sessionId, module, humans, totalPlayers,
                difficulty.toLowerCase(Locale.ROOT), origin, computerOpponent,
                properties == null ? Map.of() : properties);

        synchronized (this) {
            for (UUID id : humans) {
                if (playerToSession.putIfAbsent(id, sessionId) != null) {
                    humans.forEach(p -> playerToSession.remove(p, sessionId));
                    throw new IllegalStateException("A player is already in a game session");
                }
            }
            sessions.put(sessionId, session);
        }

        platform.runMainThread(() -> {
            for (UUID id : humans) {
                if (ensureInventoryCaptured(id)) {
                    platform.playSound(id, "minecraft:block.note_block.chime", 0.8f, 1.2f);
                }
            }
        });

        try {
            module.onSessionStart(session);
        } catch (RuntimeException exception) {
            session.cancel();
            platform.logger().log(java.util.logging.Level.WARNING,
                    "Game module '" + moduleId + "' failed onSessionStart", exception);
            throw new IllegalStateException("The game failed to start", exception);
        }
        long startNow = System.currentTimeMillis();
        if (lastMatchStartMs.size() > 512) {
            long ttlMs = Math.max(60_000L, config.matchCooldownSeconds() * 1000L);
            lastMatchStartMs.entrySet().removeIf(e -> startNow - e.getValue() > ttlMs);
        }
        for (UUID id : humans) lastMatchStartMs.put(id, startNow);
        if (humans.size() >= 2 && onMatchStart != null) {
            onMatchStart.accept(session);
        }
        return session;
    }

    private boolean ensureInventoryCaptured(UUID playerId) {
        if (!inGame(playerId)) return false;
        if (capturedInventories.contains(playerId)) return true;
        if (platform.snapshotAndClearInventory(playerId)) {
            capturedInventories.add(playerId);
            return true;
        }
        return false;
    }

    public boolean inGame(UUID playerId) {
        return getPlayerSession(playerId).filter(s -> s.state() == GameSessionState.IN_PROGRESS).isPresent();
    }

    public void attachTemporaryFurniture(UUID sessionId, UUID furnitureId) {
        tempFurnitureBySession.put(sessionId, furnitureId);
    }

    @Override public Optional<GameSession> getSession(UUID sessionId) { return Optional.ofNullable(sessions.get(sessionId)); }
    @Override public Optional<GameSession> getPlayerSession(UUID playerId) {
        UUID sid = playerToSession.get(playerId);
        return sid == null ? Optional.empty() : getSession(sid);
    }
    @Override public List<GameSession> getActiveSessions() { return List.copyOf(sessions.values()); }

    public void updateActionBar(GameSession session, UUID privatePlayerId, String title) {
        platform.runMainThread(() -> {
            for (UUID playerId : session.players()) {
                if (!inGame(playerId) || !platform.isOnline(playerId)) continue;
                boolean yourTurn = privatePlayerId != null && privatePlayerId.equals(playerId);
                String turnText = privatePlayerId == null ? title
                        : yourTurn ? title
                        : session.playerName(privatePlayerId) + "'s Turn • " + title;
                String bar = yourTurn
                        ? "<bold><#51CF66>✦ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> <#FFD43B>" + MiniMessageParser.escape(turnText) + "</#FFD43B>"
                        : "<#FF922B>⏳</#FF922B> <#74C0FC>" + MiniMessageParser.escape(turnText) + "</#74C0FC>";
                platform.sendActionBar(playerId, bar);
            }
        });
    }

    public void updateHud(GameSession session, UUID activePlayerId,
                          Function<UUID, String> turnBannerForViewer,
                          Function<UUID, List<String>> rosterLinesForViewer) {
        updateHud(session, activePlayerId, 1.0f, false, turnBannerForViewer, rosterLinesForViewer);
    }

    public void updateHud(GameSession session, UUID activePlayerId,
                          float progress, boolean urgent,
                          Function<UUID, String> turnBannerForViewer,
                          Function<UUID, List<String>> rosterLinesForViewer) {
        float safeProgress = Float.isFinite(progress) ? progress : 1.0f;
        float clampedProgress = Math.max(0.0f, Math.min(1.0f, safeProgress));
        String gameTitle = prettyName(session.moduleId());
        String diffText = session.difficulty() == null || session.difficulty().isBlank()
                ? ""
                : " <dark_gray>•</dark_gray> <#74C0FC>" + capitalize(session.difficulty()) + "</#74C0FC>";
        platform.runMainThread(() -> {
            for (UUID viewerId : session.players()) {
                if (!inGame(viewerId) || !platform.isOnline(viewerId)) continue;
                String turnMini = turnBannerForViewer != null ? turnBannerForViewer.apply(viewerId) : "<gold>" + gameTitle + "</gold>";
                List<String> roster = rosterLinesForViewer != null ? rosterLinesForViewer.apply(viewerId) : List.of();
                boolean yourTurn = viewerId.equals(activePlayerId);
                if (config.bossbarEnabled()) {
                    String barColor = urgent ? "red" : (yourTurn ? "green" : (activePlayerId == null ? "purple" : "yellow"));
                    platform.updateBossBar(viewerId, turnMini, barColor, clampedProgress);
                }
                if (config.tablistEnabled()) {
                    boolean isBedrock = boards != null && boards.isBedrockPlayer(viewerId);
                    boolean is2D = boards != null && boards.uses2DMode(viewerId);
                    String slot3 = isBedrock ? "[3] Bedrock Board" : (is2D ? "[3] 2D Board" : "[3] Cards/Help");
                    String header = "\n<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT • "
                            + MiniMessageParser.escape(gameTitle.toUpperCase(Locale.ROOT)) + " ✦</bold></gradient>"
                            + diffText + "\n" + turnMini + "\n";
                    StringBuilder footer = new StringBuilder("\n<gold><bold>── Match Players & Seats ──</bold></gold>\n");
                    for (String line : roster) footer.append(line).append('\n');
                    footer.append("\n<dark_gray>Hotbar:</dark_gray> <#FF6B6B>[1] Forfeit</#FF6B6B> <dark_gray>•</dark_gray> ")
                            .append("<#FFD43B>[2] Status/Draw</#FFD43B> <dark_gray>•</dark_gray> <#63E6BE>")
                            .append(slot3).append("</#63E6BE>\n");
                    platform.updateTabList(viewerId, header, footer.toString());
                }
            }
        });
    }

    public void updateGameHotbar(GameSession session, UUID privatePlayerId, List<MenuOption> options, String actionType) {
        platform.runMainThread(() -> {
            for (UUID playerId : session.players()) {
                if (!platform.isOnline(playerId) || !ensureInventoryCaptured(playerId)) continue;
                for (int slot = 0; slot < 8; slot++) {
                    platform.setHotbarControl(playerId, slot, null, null, null, null, null, null, null, false);
                }
                platform.setHotbarControl(playerId, 0, "minecraft:barrier", null,
                        "<#FF6B6B><bold>✕ Forfeit</bold></#FF6B6B>", "<#ADB5BD>Right-click to forfeit match</#ADB5BD>",
                        "forfeit", actionType, "", false);
                GameModule modObj = session instanceof ModSession ms ? ms.module()
                        : modules.getModule(session.moduleId()).orElse(null);
                boolean draw = modObj != null && modObj.supportsDrawOffer()
                        && !session.isComputerOpponent() && session.players().size() >= 2;
                platform.setHotbarControl(playerId, 1, draw ? "minecraft:white_banner" : "minecraft:paper",
                        draw ? null : "gamecraft-control",
                        draw ? "<#FFD43B>½ Offer Draw</#FFD43B>" : "<#FFD43B>✦ Match Status</#FFD43B>",
                        draw ? "<#ADB5BD>Offer or accept a draw</#ADB5BD>" : "<#ADB5BD>Show controls & status</#ADB5BD>",
                        draw ? "draw" : "status", actionType, "", false);
                boolean bedrock = boards != null && boards.isBedrockPlayer(playerId);
                boolean isLegacy = boards != null && boards.usesLegacyChatFallback(playerId);
                boolean supportsItemModel = boards == null || boards.supportsItemModelComponent(playerId);
                boolean is2D = boards != null && boards.uses2DMode(playerId);
                String tableModel = ModFurnitureManager.tableModelFor(session.moduleId());
                if (bedrock) {
                    platform.setHotbarControl(playerId, 2, "minecraft:paper", supportsItemModel ? tableModel : null,
                            "<#63E6BE><bold>🎮 Open Board & Move</bold></#63E6BE>",
                            "<#ADB5BD>Open interactive Bedrock board dialog</#ADB5BD>",
                            "bedrock-board", actionType, "", true);
                } else if (isLegacy) {
                    platform.setHotbarControl(playerId, 2, "minecraft:book", null,
                            "<#FFD43B><bold>💬 Show Moves (Chat)</bold></#FFD43B>",
                            "<#ADB5BD>Display clickable moves in chat</#ADB5BD>",
                            "open-2d-board", actionType, "", true);
                } else if (is2D) {
                    platform.setHotbarControl(playerId, 2, "minecraft:paper", supportsItemModel ? tableModel : null,
                            "<#63E6BE><bold>🗺 Open 2D Board</bold></#63E6BE>",
                            "<#ADB5BD>Open interactive 2D board dialog</#ADB5BD>",
                            "open-2d-board", actionType, "", true);
                } else {
                    boolean privateHands = modObj != null && modObj.hasPrivateHands();
                    platform.setHotbarControl(playerId, 2, privateHands ? "minecraft:paper" : "minecraft:writable_book",
                            (privateHands && supportsItemModel) ? "uno-draw-pile" : null,
                            privateHands ? "<#FFD43B><bold>🃏 My Cards</bold></#FFD43B>" : "<#74C0FC>✦ Controls & Help</#74C0FC>",
                            privateHands ? "<#ADB5BD>Open your private hand screen</#ADB5BD>" : "<#ADB5BD>Show match controls</#ADB5BD>",
                            privateHands ? "open-hand" : "help", actionType, "", false);
                }
                if (privatePlayerId == null || privatePlayerId.equals(playerId)) {
                    boolean blackChessSide = "chess".equals(session.moduleId()) && session.seatOf(playerId) == 1;
                    List<MenuOption> actions = options.stream().filter(o -> isHotbarAction(o.id())).limit(5).toList();
                    for (int i = 0; i < actions.size(); i++) {
                        MenuOption opt = actions.get(i);
                        String model = supportsItemModel ? controlModel(session.moduleId(), opt.id(), blackChessSide) : null;
                        platform.setHotbarControl(playerId, i + 3,
                                model != null ? "minecraft:paper" : "minecraft:lime_dye",
                                model,
                                "<#FFD43B>" + MiniMessageParser.escape(opt.title()) + "</#FFD43B>",
                                "<#ADB5BD>Right-click to perform action</#ADB5BD>",
                                "action", actionType, opt.id(), true);
                    }
                }
            }
        });
    }

    public void useHotbarControl(UUID playerId, String control, String actionType, String choice) {
        if (control == null || control.isBlank()) return;
        GameSession session = getPlayerSession(playerId).orElse(null);
        if (session == null || session.state() != GameSessionState.IN_PROGRESS) return;
        platform.playSound(playerId, "minecraft:ui.button.click", 0.65f, 1.15f);
        switch (control) {
            case "forfeit" -> openForfeitDialog(playerId);
            case "draw" -> session.sendAction(new GameAction(actionType, playerId, Map.of("choice", "draw-offer")));
            case "open-hand" -> { if (boards != null) boards.openHand(playerId, session.sessionId()); }
            case "open-2d-board" -> { if (boards != null) boards.open2DBoard(playerId, session.sessionId()); }
            case "bedrock-board" -> { if (boards != null) boards.openBoardDialog(playerId, session.sessionId()); }
            case "help", "status" -> openHelpDialog(playerId, session);
            case "action" -> {
                if (choice != null && boards != null && boards.isValidChoice(session.sessionId(), playerId, actionType, choice)) {
                    session.sendAction(new GameAction(actionType, playerId, Map.of("choice", choice)));
                }
            }
            default -> { }
        }
    }

    public void forfeit(UUID playerId) {
        GameSession session = getPlayerSession(playerId).orElse(null);
        if (session == null) {
            platform.sendChat(playerId, "<#ADB5BD>You are not in an active GameCraft match.</#ADB5BD>");
            return;
        }
        handlePlayerExit(session, playerId, "forfeited the match.");
    }

    public void onPlayerQuit(UUID playerId) {
        restorePlayer(playerId);
        getPlayerSession(playerId).ifPresent(session -> handlePlayerExit(session, playerId, "disconnected."));
    }

    public void onPlayerDeath(UUID playerId) {
        getPlayerSession(playerId).ifPresent(session -> {
            restorePlayer(playerId);
            handlePlayerExit(session, playerId, "died and left the match.");
        });
    }

    public void onPlayerLeftDimension(GameSession session, UUID playerId) {
        handlePlayerExit(session, playerId, "left the match dimension.");
    }

    private void handlePlayerExit(GameSession session, UUID playerId, String reasonText) {
        if (session == null || session.state() != GameSessionState.IN_PROGRESS) return;
        session.broadcastMessage("<#FFD43B>" + MiniMessageParser.escape(session.playerName(playerId)) + " " + reasonText + "</#FFD43B>");
        GameModule modObj = session instanceof ModSession ms ? ms.module()
                : (modules != null ? modules.getModule(session.moduleId()).orElse(null) : null);
        if (modObj != null && session.totalPlayers() >= 3 && session.players().size() >= 2) {
            boolean handled = false;
            try {
                handled = modObj.onPlayerForfeit(session, playerId);
            } catch (RuntimeException ignored) { }
            if (handled) {
                if (session.state() == GameSessionState.IN_PROGRESS) {
                    detachSinglePlayer(playerId, session.sessionId());
                }
                return;
            }
        }
        if (session.isComputerOpponent() && session.players().size() == 1) {
            session.end(null, "Computer");
            return;
        }
        if (session.players().size() == 2 && !session.isComputerOpponent()) {
            UUID winner = session.players().stream().filter(id -> !id.equals(playerId)).findFirst().orElse(null);
            session.end(winner);
            return;
        }
        session.end(null);
    }

    private void detachSinglePlayer(UUID playerId, UUID sessionId) {
        playerToSession.remove(playerId, sessionId);
        ModBoardService b = boards;
        if (b != null) b.mark2DClosed(playerId);
        Consumer<UUID> detachCb = onPlayerDetach;
        if (detachCb != null) detachCb.accept(playerId);
        platform.runMainThread(() -> {
            if (platform.isOnline(playerId)) platform.closeDialog(playerId);
            restorePlayer(playerId);
        });
    }

    private void openForfeitDialog(UUID playerId) {
        platform.openDialog(playerId, new ModDialogSpec.Confirmation(
                "<#FF6B6B><bold>Forfeit Match?</bold></#FF6B6B>",
                List.of("<#ADB5BD>Are you sure you want to forfeit? Your saved inventory will be restored immediately.</#ADB5BD>"),
                List.of(),
                ModDialogSpec.ButtonSpec.runCommand("<#FF6B6B>Forfeit Match</#FF6B6B>", "<#ADB5BD>End match now</#ADB5BD>", 140, "/gc forfeit"),
                ModDialogSpec.ButtonSpec.close("<#51CF66>Keep Playing</#51CF66>", 140)
        ));
    }

    private void openHelpDialog(UUID playerId, GameSession session) {
        String title = boards == null ? "" : boards.currentSceneTitle(session.sessionId());
        boolean is2D = boards != null && boards.uses2DMode(playerId);
        var timerCfg = io.github.tis199.gamecraft.api.MatchTimerConfig.fromProperties(session.properties(), session.moduleId());
        platform.openDialog(playerId, new ModDialogSpec.Notice(
                "<gradient:#FFB703:#FB8500><bold>✦ Match Controls</bold></gradient>",
                List.of(
                        "<#63E6BE>" + MiniMessageParser.escape(title.isBlank() ? prettyName(session.moduleId()) : title) + "</#63E6BE>",
                        "<#FFD43B>⏱ Timer: " + MiniMessageParser.escape(timerCfg.summaryLabel(session.moduleId())) + "</#FFD43B>",
                        is2D
                                ? "<#ADB5BD>Click squares, pieces, cards, or buttons inside the 2D Board Dialog to play. Use hotbar Slot 3 to re-open the 2D board, /gc chat for match/global chat, or /gc mode 3d if you have the 3D mod.</#ADB5BD>"
                                : "<#ADB5BD>Right-click pieces, cards, dice, or glowing squares on the 3D table to play. Use /gc chat to toggle match/global chat or /gc mode 2d to switch to 2D Dialog mode anytime.</#ADB5BD>"
                ),
                List.of(),
                ModDialogSpec.ButtonSpec.close("<#51CF66>Back to Game</#51CF66>", 140)
        ));
    }

    void removeSession(UUID sessionId) {
        // Clear boards FIRST while session is still retrievable so active 2D dialogs close for every player!
        ModBoardService b = boards;
        if (b != null) b.clear(sessionId);
        ModSession session = sessions.remove(sessionId);
        UUID tempFurn = tempFurnitureBySession.remove(sessionId);
        if (session != null) {
            for (UUID playerId : session.players()) {
                playerToSession.remove(playerId, sessionId);
                platform.runMainThread(() -> restorePlayer(playerId));
            }
        }
        if (tempFurn != null) {
            platform.runMainThread(() -> furniture.remove(tempFurn));
        }
    }

    private void restorePlayer(UUID playerId) {
        platform.clearBossBar(playerId);
        platform.clearTabList(playerId);
        if (capturedInventories.remove(playerId)) {
            platform.restoreInventory(playerId);
        }
    }

    public static boolean isHotbarAction(String id) {
        if (io.github.tis199.gamecraft.mod.board2d.RouletteBoard.operation(id).startsWith("bet:")) {
            return false;
        }
        return !(id.equals("status") || id.equals("board")
                || id.startsWith("selected:") || id.startsWith("promoting:")
                || id.startsWith("square:") || id.startsWith("destination:")
                || id.startsWith("hand:") || id.startsWith("play:")
                || id.startsWith("cell:") || id.startsWith("select:"));
    }

    public static String controlModel(String moduleId, String choice, boolean blackChessSide) {
        if ("roulette".equals(moduleId) || choice.startsWith("r:")) {
            String model = io.github.tis199.gamecraft.mod.board2d.RouletteBoard.actionModel(
                    io.github.tis199.gamecraft.mod.board2d.RouletteBoard.operation(choice));
            if (model != null) return model;
        }
        String chessPrefix = blackChessSide ? "chess-black-" : "chess-white-";
        return switch (choice) {
            case "roll" -> "dice";
            case "uno" -> "uno-call";
            case "pass" -> "uno-pass";
            case "draw" -> "uno".equals(moduleId) ? "uno-draw-pile" : "solitaire-deck";
            case "buy", "bail" -> "action-buy";
            case "skip" -> "action-skip";
            case "end" -> "action-end";
            case "cancel", "cancel-promotion", "vback", "rback", "back" -> "action-cancel";
            case "wild:red" -> "uno-wild-red";
            case "wild:yellow" -> "uno-wild-yellow";
            case "wild:green" -> "uno-wild-green";
            case "wild:blue" -> "uno-wild-blue";
            case "promote:q" -> chessPrefix + "queen";
            case "promote:r" -> chessPrefix + "rook";
            case "promote:b" -> chessPrefix + "bishop";
            case "promote:n" -> chessPrefix + "knight";
            case "hit" -> "action-hit";
            case "stand" -> "action-stand";
            case "double" -> "action-double";
            case "split" -> "action-split";
            case "deal" -> "action-deal";
            case "surrender" -> "action-surrender";
            case "insurance:yes" -> "action-insurance";
            case "insurance:no" -> "action-stand";
            case "bet:10" -> "blackjack-chip-10";
            case "bet:25" -> "blackjack-chip-25";
            case "bet:50" -> "blackjack-chip-50";
            case "bet:100" -> "blackjack-chip-100";
            case "bet:250", "bet:allin", "rebet" -> "blackjack-chip-250";
            default -> null;
        };
    }

    private static String prettyName(String id) {
        if (id == null || id.isBlank()) return "GameCraft";
        return switch (id) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> capitalize(id);
        };
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1).replace('-', ' ');
    }

    @Override
    public void close() {
        for (ModSession session : new ArrayList<>(sessions.values())) {
            session.cancel();
        }
        for (UUID id : new ArrayList<>(capturedInventories)) {
            restorePlayer(id);
        }
        sessions.clear();
        playerToSession.clear();
        tempFurnitureBySession.clear();
        capturedInventories.clear();
    }
}
