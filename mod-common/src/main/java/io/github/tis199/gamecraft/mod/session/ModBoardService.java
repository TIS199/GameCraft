package io.github.tis199.gamecraft.mod.session;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameBoardService;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.ModDialogSpec;
import io.github.tis199.gamecraft.mod.ModPlatform;
import io.github.tis199.gamecraft.mod.board2d.Board2DPage;
import io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine;
import io.github.tis199.gamecraft.mod.compat.ViaProtocolSupport;
import io.github.tis199.gamecraft.mod.config.ModConfig;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.mod.stats.ModDatabaseStore;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Protocol-compatible {@link GameBoardService} for Fabric &amp; NeoForge servers.
 * Speaks the exact same {@code gamecraft:client} and {@code gamecraft:scene} JSON protocol v1 as Paper.
 */
public final class ModBoardService implements GameBoardService {
    public static final int PROTOCOL = 1;
    private static final int MAX_PAYLOAD_BYTES = 30_000;
    private static final double VIEW_DISTANCE_SQUARED = 48.0 * 48.0;

    private final ModPlatform platform;
    private final ModConfig config;
    private final ModSessionManager sessions;
    private final ModFurnitureManager furniture;
    private volatile ModDatabaseStore database;
    private final Map<UUID, Snapshot> activeScenes = new ConcurrentHashMap<>();
    private final Map<UUID, Snapshot> privateHands = new ConcurrentHashMap<>();
    private final Set<UUID> moddedClients = ConcurrentHashMap.newKeySet();
    private final Set<UUID> active2DViewers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> declinedResourcePack = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastActionNanos = new ConcurrentHashMap<>();

    public ModBoardService(ModPlatform platform, ModConfig config, ModSessionManager sessions, ModFurnitureManager furniture) {
        this.platform = platform;
        this.config = config;
        this.sessions = sessions;
        this.furniture = furniture;
    }

    public void attachDatabase(ModDatabaseStore database) {
        this.database = database;
    }

    public boolean isClientModReady(UUID playerId) {
        return moddedClients.contains(playerId);
    }

    public boolean isBedrockPlayer(UUID playerId) {
        return playerId != null && config.bedrockEnabled() && playerId.getMostSignificantBits() == 0L;
    }

    public int playerProtocol(UUID playerId) {
        if (!config.viaVersionEnabled() || !ViaProtocolSupport.isAvailable()) return -1;
        return ViaProtocolSupport.playerProtocol(playerId);
    }

    public String clientVersionLabel(UUID playerId) {
        return ViaProtocolSupport.describeProtocol(playerProtocol(playerId));
    }

    public boolean usesLegacyChatFallback(UUID playerId) {
        if (!config.viaVersionEnabled() || isBedrockPlayer(playerId)) return false;
        if ("allow-dialog".equalsIgnoreCase(config.viaVersionLegacyMode())) return false;
        if ("block".equalsIgnoreCase(config.viaVersionLegacyMode())) return false;
        return !ViaProtocolSupport.supportsNativeDialogs(playerProtocol(playerId));
    }

    public boolean isLegacyBlocked(UUID playerId) {
        if (!config.viaVersionEnabled() || isBedrockPlayer(playerId)) return false;
        return "block".equalsIgnoreCase(config.viaVersionLegacyMode())
                && !ViaProtocolSupport.supportsNativeDialogs(playerProtocol(playerId));
    }

    public boolean supportsItemModelComponent(UUID playerId) {
        return !config.viaVersionEnabled() || ViaProtocolSupport.supportsItemModelComponent(playerProtocol(playerId));
    }

    public boolean supportsAdvancementToasts(UUID playerId) {
        return !config.viaVersionEnabled() || ViaProtocolSupport.supportsAdvancementToasts(playerProtocol(playerId));
    }

    public boolean uses2DMode(UUID playerId) {
        if (playerId == null || isBedrockPlayer(playerId) || usesLegacyChatFallback(playerId)) return false;
        if (!config.enable2DMode()) return false;
        if (!moddedClients.contains(playerId)) return true;
        ModDatabaseStore db = database;
        ProfileStatsStore.RenderMode pref = db != null
                ? db.getCachedProfile(playerId, platform.playerName(playerId)).renderMode()
                : ProfileStatsStore.RenderMode.AUTO;
        if (pref == ProfileStatsStore.RenderMode.MODE_2D) return true;
        if (pref == ProfileStatsStore.RenderMode.MODE_3D) return false;
        return "2d".equalsIgnoreCase(config.defaultModdedMode());
    }

    public boolean isClientReadyOrBedrock(UUID playerId) {
        if (isLegacyBlocked(playerId)) return false;
        return isClientModReady(playerId) || isBedrockPlayer(playerId)
                || usesLegacyChatFallback(playerId) || config.enable2DMode();
    }

    public void mark2DClosed(UUID playerId) {
        if (playerId != null) active2DViewers.remove(playerId);
    }

    public void setResourcePackAccepted(UUID playerId, boolean accepted) {
        if (playerId == null) return;
        if (accepted) declinedResourcePack.remove(playerId);
        else declinedResourcePack.add(playerId);
    }

    /**
     * Returns true when {@code gamecraft:icons} custom emoji textures should be rendered for {@code playerId}.
     * Modded Fabric/NeoForge clients always bundle {@code gamecraft:icons}; vanilla Java clients get them
     * unless they declined the resource pack, are Bedrock/Geyser, or are legacy &lt;1.16.
     */
    public boolean shouldUseCustomEmojiIcons(UUID playerId) {
        if (!config.customEmojiTexturesEnabled()) return false;
        if (playerId == null) return true;
        if (moddedClients.contains(playerId)) return true;
        if (isBedrockPlayer(playerId) || usesLegacyChatFallback(playerId)) return false;
        return !declinedResourcePack.contains(playerId);
    }

    public boolean isValidChoice(UUID sessionId, UUID playerId, String actionType, String choice) {
        Snapshot snapshot = activeScenes.get(sessionId);
        if (snapshot == null || !snapshot.actionType().equals(actionType)) return false;
        GameSession session = sessions.getSession(sessionId).orElse(null);
        if (session == null || !session.players().contains(playerId)) return false;
        if ("draw-offer".equals(choice)) {
            boolean supportsDraw = session instanceof ModSession ms
                    ? ms.module().supportsDrawOffer()
                    : ("chess".equals(snapshot.gameId()) || "checkers".equals(snapshot.gameId()));
            return supportsDraw && !session.isComputerOpponent() && session.players().size() >= 2;
        }
        return snapshot.privatePlayerId() != null && snapshot.privatePlayerId().equals(playerId)
                && snapshot.options().stream().anyMatch(o -> o.id().equals(choice));
    }

    public String currentSceneTitle(UUID sessionId) {
        Snapshot s = activeScenes.get(sessionId);
        return s == null ? "" : s.title();
    }

    @Override
    public void publish(GameSession session, UUID privatePlayerId, String title, List<MenuOption> options, String actionType) {
        boolean firstPublish = !activeScenes.containsKey(session.sessionId());
        String worldKey = platform.worldKeyForId(session.origin().worldId());
        if (worldKey == null) worldKey = "minecraft:overworld";
        UUID flippedPlayerId = resolveChessBlackPlayer(session);
        Snapshot snapshot = new Snapshot(session.sessionId(), session.moduleId(), session.origin(),
                privatePlayerId, title, actionType, List.copyOf(options), worldKey, flippedPlayerId);
        activeScenes.put(session.sessionId(), snapshot);
        boolean hasPrivateHands = session instanceof ModSession ms
                ? ms.module().hasPrivateHands()
                : "uno".equals(session.moduleId());
        if (hasPrivateHands && privatePlayerId != null
                && options.stream().anyMatch(o -> o.id().startsWith("play:") || o.id().startsWith("hand:"))) {
            privateHands.put(privatePlayerId, snapshot);
        }

        sessions.updateGameHotbar(session, privatePlayerId, options, actionType);
        sessions.updateActionBar(session, privatePlayerId, title);

        if (privatePlayerId != null && isBedrockPlayer(privatePlayerId) && config.bedrockAutoOpenForms()) {
            platform.runMainThread(() -> openBoardDialog(privatePlayerId, session.sessionId()));
        }

        // Rhea 2D Interactive Dialog dispatch for Java players in 2D mode
        if (config.autoOpen2DBoard()) {
            for (UUID participantId : session.players()) {
                if (!uses2DMode(participantId)) continue;
                boolean yourTurn = privatePlayerId == null || privatePlayerId.equals(participantId);
                boolean shouldShow = yourTurn || firstPublish || active2DViewers.contains(participantId);
                if (!shouldShow) continue;
                active2DViewers.add(participantId);
                platform.runMainThread(() -> {
                    if (platform.isOnline(participantId)) {
                        show2DBoard(participantId, session, snapshot, yourTurn);
                    }
                });
            }
        }

        // Legacy ViaFabric / ViaVersion (< 1.21.6) clickable chat board fallback
        for (UUID participantId : session.players()) {
            if (!usesLegacyChatFallback(participantId)) continue;
            boolean yourTurn = privatePlayerId == null || privatePlayerId.equals(participantId);
            if (!yourTurn && !firstPublish) continue;
            platform.runMainThread(() -> {
                if (platform.isOnline(participantId)) {
                    sendLegacyChatBoard(participantId, session, snapshot, yourTurn);
                }
            });
        }

        String testPayload = scenePacket(snapshot, privatePlayerId, false).toString();
        if (testPayload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            platform.logger().warning("Game board state exceeded packet limit for " + session.sessionId());
            return;
        }
        platform.runMainThread(() -> {
            for (UUID viewerId : platform.onlinePlayerIds()) {
                sendSceneTo(viewerId, snapshot);
            }
        });
    }

    @Override
    public void clear(UUID sessionId) {
        Snapshot removed = activeScenes.remove(sessionId);
        privateHands.entrySet().removeIf(e -> e.getValue().sessionId().equals(sessionId));
        sessions.getSession(sessionId).ifPresent(s -> {
            for (UUID pid : s.players()) {
                if (active2DViewers.remove(pid)) {
                    platform.runMainThread(() -> {
                        if (platform.isOnline(pid)) platform.closeDialog(pid);
                    });
                }
            }
        });
        if (removed == null) return;
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "clear");
        packet.addProperty("session", sessionId.toString());
        String json = packet.toString();
        platform.runMainThread(() -> {
            for (UUID viewerId : platform.onlinePlayerIds()) {
                if (moddedClients.contains(viewerId)) {
                    platform.sendScenePacket(viewerId, json);
                }
            }
        });
    }

    public void sendToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
        if (playerId == null || !config.toastsEnabled()) return;
        String safeIcon = (iconModel == null || iconModel.isBlank()) ? "gamecraft-control" : iconModel;
        String safeFrame = (frame == null || frame.isBlank()) ? "info" : frame;
        String plainTitle = MiniMessageParser.plainText(titleMini);
        String plainSub = MiniMessageParser.plainText(subtitleMini);
        if (plainTitle.isBlank()) return;

        int accent = switch (safeFrame) {
            case "goal", "turn" -> 0xFF51CF66;
            case "challenge", "victory" -> 0xFFFFD43B;
            case "warning", "danger" -> 0xFFFF6B6B;
            default -> 0xFF4DABF7;
        };

        platform.runMainThread(() -> {
            if (!platform.isOnline(playerId)) return;
            if (moddedClients.contains(playerId)) {
                JsonObject packet = new JsonObject();
                packet.addProperty("protocol", PROTOCOL);
                packet.addProperty("kind", "toast");
                packet.addProperty("icon", safeIcon);
                packet.addProperty("frame", safeFrame);
                packet.addProperty("title", plainTitle);
                packet.addProperty("subtitle", plainSub);
                packet.addProperty("accent", accent);
                platform.sendScenePacket(playerId, packet.toString());
            } else if (!supportsAdvancementToasts(playerId)) {
                platform.sendActionBar(playerId, plainSub.isEmpty() ? titleMini : (titleMini + " <dark_gray>•</dark_gray> " + subtitleMini));
            } else {
                platform.sendFallbackToast(playerId, safeIcon, titleMini, subtitleMini, safeFrame);
            }
        });
    }

    /** Handles an incoming JSON string from {@code gamecraft:client}. */
    public void onClientMessage(UUID playerId, String json) {
        if (json == null || json.isBlank() || json.length() > 4096) return;
        try {
            JsonObject packet = JsonParser.parseString(json).getAsJsonObject();
            if (packet.get("protocol").getAsInt() != PROTOCOL) return;
            String kind = packet.get("kind").getAsString();
            switch (kind) {
                case "hello" -> {
                    moddedClients.add(playerId);
                    JsonObject ack = new JsonObject();
                    ack.addProperty("protocol", PROTOCOL);
                    ack.addProperty("kind", "hello_ack");
                    platform.sendScenePacket(playerId, ack.toString());
                    syncVisibleScenes(playerId);
                    furniture.sync(playerId);
                }
                case "action" -> handleAction(playerId, packet);
                case "open_hand" -> {
                    UUID sessionId = UUID.fromString(packet.get("session").getAsString());
                    openHand(playerId, sessionId);
                }
                default -> { }
            }
        } catch (RuntimeException ignored) { }
    }

    private void handleAction(UUID playerId, JsonObject packet) {
        UUID sessionId = UUID.fromString(packet.get("session").getAsString());
        Snapshot snapshot = activeScenes.get(sessionId);
        GameSession session = sessions.getSession(sessionId).orElse(null);
        if (snapshot == null || session == null || !session.players().contains(playerId)
                || !snapshot.gameId().equals(session.moduleId())
                || !moddedClients.contains(playerId)
                || !canView(playerId, snapshot.origin())) {
            return;
        }
        String actionType = packet.get("actionType").getAsString();
        String choice = packet.get("choice").getAsString();
        if (!isValidChoice(sessionId, playerId, actionType, choice)) {
            return;
        }
        long now = System.nanoTime();
        Long prev = lastActionNanos.get(playerId);
        if (prev != null && now - prev < 60_000_000L) return;
        lastActionNanos.put(playerId, now);
        session.sendAction(new GameAction(actionType, playerId, Map.of("choice", choice)));
    }

    public void open2DBoard(UUID playerId, UUID sessionId) {
        if (isBedrockPlayer(playerId)) {
            openBoardDialog(playerId, sessionId);
            return;
        }
        GameSession session = sessions.getSession(sessionId).orElse(null);
        Snapshot snap = activeScenes.get(sessionId);
        if (session == null || snap == null || !session.players().contains(playerId)) return;
        boolean yourTurn = snap.privatePlayerId() == null || snap.privatePlayerId().equals(playerId);
        if (usesLegacyChatFallback(playerId)) {
            sendLegacyChatBoard(playerId, session, snap, yourTurn);
            return;
        }
        active2DViewers.add(playerId);
        show2DBoard(playerId, session, snap, yourTurn);
    }

    private void sendLegacyChatBoard(UUID playerId, GameSession session, Snapshot snap, boolean yourTurn) {
        boolean hasActions = yourTurn && snap.options().stream().anyMatch(opt -> {
            String id = opt.id();
            return !(id.equals("status") || id.equals("board") || id.startsWith("selected:")
                    || id.startsWith("promoting:") || id.startsWith("hand:"));
        });
        String stateTag = hasActions ? "<green><bold>YOUR TURN</bold></green>"
                : (snap.privatePlayerId() == null ? "<#FFD43B><bold>UPDATE</bold></#FFD43B>" : "<yellow>Waiting…</yellow>");
        platform.sendChat(playerId, "<gold><bold>✦ " + MiniMessageParser.escape(session.moduleId().toUpperCase(java.util.Locale.ROOT))
                + "</bold></gold> " + stateTag
                + " <dark_gray>•</dark_gray> <aqua>" + MiniMessageParser.escape(snap.title()) + "</aqua>");
        MenuOption status = snap.options().stream()
                .filter(o -> o.id().equals("status") || o.id().equals("board"))
                .findFirst().orElse(null);
        if (status != null) {
            if (status.title() != null && !status.title().isBlank()) {
                platform.sendChat(playerId, "<#FFD43B>" + MiniMessageParser.escape(status.title()) + "</#FFD43B>");
            }
            boolean flipChess = "chess".equals(session.moduleId()) && session.seatOf(playerId) == 1;
            for (String line : Rhea2DBoardEngine.orientChessBoardLines(status.description(), flipChess)) {
                if (line.startsWith("Clues r") || line.startsWith("Owned:") || line.matches("Seat \\d+ pieces:.*")) continue;
                String clean = line.replaceFirst("^Seat \\d+\\s*•\\s*", "• ").replaceAll("\\s*\\[#\\d+\\]$", "");
                platform.sendChat(playerId, "<#E9ECEF>" + MiniMessageParser.escape(clean) + "</#E9ECEF>");
            }
        }
        if (!yourTurn) return;
        boolean hasDest = snap.options().stream().anyMatch(o -> o.id().startsWith("destination:"));
        int maxShown = "roulette".equals(snap.gameId()) ? 64 : 24;
        int shown = 0;
        for (MenuOption opt : snap.options()) {
            String id = opt.id();
            if (id.equals("status") || id.equals("board") || id.startsWith("selected:")
                    || id.startsWith("promoting:") || id.startsWith("hand:")) continue;
            if (hasDest && id.startsWith("move:")) continue;
            if (++shown > maxShown) break;
            String cmd = "/gc _choice " + session.sessionId() + " " + snap.actionType() + " " + id;
            platform.sendClickableChat(playerId, "  ",
                    "<yellow>[" + MiniMessageParser.escape(opt.title()) + "]</yellow>",
                    cmd,
                    opt.description().isEmpty() ? "<gray>" + MiniMessageParser.escape(opt.title()) + "</gray>"
                            : "<gray>" + MiniMessageParser.escape(opt.description().get(0)) + "</gray>");
        }
    }

    private void show2DBoard(UUID playerId, GameSession session, Snapshot snap, boolean yourTurn) {
        String playersLine = buildFlaggedMatchLine(session, playerId);
        List<MenuOption> viewerOptions = filterOptionsFor2DViewer(playerId, session, snap, yourTurn);
        boolean flipBoard = "chess".equals(session.moduleId()) && session.seatOf(playerId) == 1;
        Board2DPage page = Rhea2DBoardEngine.render(
                session.sessionId(), session.moduleId(), snap.title(), viewerOptions, snap.actionType(),
                yourTurn, isClientModReady(playerId), playersLine, flipBoard);
        platform.openBoard2DDialog(playerId, page);
    }

    private List<MenuOption> filterOptionsFor2DViewer(UUID playerId, GameSession session, Snapshot snap, boolean yourTurn) {
        if (yourTurn) return snap.options();
        List<MenuOption> filtered = new ArrayList<>();
        for (MenuOption opt : snap.options()) {
            if (opt.id().startsWith("play:") || opt.id().startsWith("hand:")
                    || ("roulette".equals(snap.gameId()) && opt.id().startsWith("r:"))) continue;
            filtered.add(opt);
        }
        if ("uno".equals(snap.gameId())) {
            Snapshot ownHand = privateHands.get(playerId);
            if (ownHand != null && ownHand.sessionId().equals(session.sessionId())) {
                for (MenuOption card : ownHand.options()) {
                    if (card.id().startsWith("play:") || card.id().startsWith("hand:")) {
                        String holdId = card.id().startsWith("play:") ? "hand:" + card.id().substring(5) : card.id();
                        String holdTitle = card.title().replaceFirst("^Play\\s+", "Hold ");
                        filtered.add(new MenuOption(holdId, holdTitle, card.description()));
                    }
                }
            }
        }
        return filtered;
    }

    private String buildFlaggedMatchLine(GameSession session, UUID viewerId) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < session.players().size(); i++) {
            UUID pid = session.players().get(i);
            if (i > 0) sb.append(" <dark_gray>vs</dark_gray> ");
            String badge = sessions.formatFlaggedPlayer(pid, session.playerName(pid), false);
            if (pid.equals(viewerId)) {
                sb.append("<#51CF66><bold>").append(badge).append(" (You)</bold></#51CF66>");
            } else {
                sb.append("<#FFD43B>").append(badge).append("</#FFD43B>");
            }
        }
        if (session.isComputerOpponent()) {
            sb.append(" <dark_gray>vs</dark_gray> <#E599F7>🤖 Computer (").append(session.difficulty()).append(")</#E599F7>");
        }
        var timerCfg = io.github.tis199.gamecraft.api.MatchTimerConfig.fromProperties(session.properties(), session.moduleId());
        if (timerCfg.isTimed()) {
            sb.append(" <dark_gray>•</dark_gray> <#FFD43B>⏱ ")
                    .append(MiniMessageParser.escape(timerCfg.summaryLabel(session.moduleId()))).append("</#FFD43B>");
        }
        return sb.toString();
    }

    public void refreshViewAfterModeSwitch(UUID playerId) {
        GameSession session = sessions.getPlayerSession(playerId).orElse(null);
        if (session == null) return;
        Snapshot snap = activeScenes.get(session.sessionId());
        if (snap == null) return;
        sessions.updateGameHotbar(session, snap.privatePlayerId(), snap.options(), snap.actionType());
        if (uses2DMode(playerId)) {
            open2DBoard(playerId, session.sessionId());
        } else {
            active2DViewers.remove(playerId);
            platform.runMainThread(() -> {
                if (platform.isOnline(playerId)) {
                    platform.closeDialog(playerId);
                    syncVisibleScenes(playerId);
                }
            });
        }
    }

    public void openHand(UUID playerId, UUID sessionId) {
        if (isBedrockPlayer(playerId)) {
            openBoardDialog(playerId, sessionId);
            return;
        }
        if (uses2DMode(playerId)) {
            open2DBoard(playerId, sessionId);
            return;
        }
        GameSession session = sessions.getSession(sessionId).orElse(null);
        Snapshot current = activeScenes.get(sessionId);
        Snapshot handSnap = privateHands.get(playerId);
        if (session == null || !session.players().contains(playerId) || !moddedClients.contains(playerId)) return;
        if (current != null && "uno".equals(current.gameId()) && !playerId.equals(current.privatePlayerId())) {
            platform.sendActionBar(playerId, "<#FFD43B>Wait for your turn to play cards from your UNO hand.</#FFD43B>");
            return;
        }
        if (handSnap == null || !"uno".equals(handSnap.gameId())
                || !playerId.equals(handSnap.privatePlayerId()) || !handSnap.sessionId().equals(sessionId)) {
            platform.sendActionBar(playerId, "<#ADB5BD>Your UNO hand is not ready right now.</#ADB5BD>");
            return;
        }
        JsonObject hand = scenePacket(handSnap, playerId, false);
        hand.addProperty("kind", "open_hand");
        platform.sendScenePacket(playerId, hand.toString());
    }

    /** Opens a native Minecraft Dialog showing legal board actions (used for Bedrock/Geyser players). */
    public void openBoardDialog(UUID playerId, UUID sessionId) {
        GameSession session = sessions.getSession(sessionId).orElse(null);
        Snapshot snap = activeScenes.get(sessionId);
        if (session == null || snap == null || !session.players().contains(playerId)) return;
        boolean yourTurn = snap.privatePlayerId() == null || snap.privatePlayerId().equals(playerId);
        boolean hasDest = snap.options().stream().anyMatch(o -> o.id().startsWith("destination:"));
        List<ModDialogSpec.ButtonSpec> buttons = new ArrayList<>();
        if (yourTurn) {
            for (MenuOption opt : snap.options()) {
                String id = opt.id();
                if (id.equals("status") || id.equals("board") || id.startsWith("selected:")
                        || id.startsWith("promoting:") || id.startsWith("hand:")) continue;
                if (hasDest && id.startsWith("move:")) continue;
                String cmd = "/gc _choice " + session.sessionId() + " " + snap.actionType() + " " + id;
                buttons.add(ModDialogSpec.ButtonSpec.runCommand(
                        "<#FFD43B>" + MiniMessageParser.escape(opt.title()) + "</#FFD43B>",
                        opt.description().isEmpty() ? "" : "<#ADB5BD>" + MiniMessageParser.escape(opt.description().get(0)) + "</#ADB5BD>",
                        160, cmd));
            }
        }
        List<String> body = new ArrayList<>();
        body.add(!buttons.isEmpty()
                ? "<bold><#51CF66>✦ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> <#74C0FC>" + MiniMessageParser.escape(snap.title()) + "</#74C0FC>"
                : snap.privatePlayerId() == null
                ? "<bold><#FFD43B>✦ " + MiniMessageParser.escape(snap.title()) + "</#FFD43B></bold>"
                : "<#FFD43B>⏳ WAITING FOR TURN</#FFD43B> <dark_gray>•</dark_gray> <#74C0FC>" + MiniMessageParser.escape(snap.title()) + "</#74C0FC>");
        MenuOption status = snap.options().stream()
                .filter(o -> o.id().equals("status") || o.id().equals("board"))
                .findFirst().orElse(null);
        if (status != null) {
            StringBuilder sb = new StringBuilder("<#FFD43B><bold>" + MiniMessageParser.escape(status.title()) + "</bold></#FFD43B>");
            boolean flipChess = "chess".equals(session.moduleId()) && session.seatOf(playerId) == 1;
            for (String line : Rhea2DBoardEngine.orientChessBoardLines(status.description(), flipChess)) {
                if (line.startsWith("Clues r") || line.startsWith("Owned:") || line.matches("Seat \\d+ pieces:.*")) continue;
                String clean = line.replaceFirst("^Seat \\d+\\s*•\\s*", "• ").replaceAll("\\s*\\[#\\d+\\]$", "");
                sb.append('\n').append("<#E9ECEF>").append(MiniMessageParser.escape(clean)).append("</#E9ECEF>");
            }
            body.add(sb.toString());
        }
        ModDialogSpec.ButtonSpec close = ModDialogSpec.ButtonSpec.close("<#ADB5BD>Close (Slot 3 to Re-open)</#ADB5BD>", 180);
        if (buttons.isEmpty()) {
            platform.openDialog(playerId, new ModDialogSpec.Notice(
                    "<gradient:#FFB703:#FB8500><bold>✦ GameCraft Board</bold></gradient>", body, List.of(), close));
        } else {
            platform.openDialog(playerId, new ModDialogSpec.MultiAction(
                    "<gradient:#FFB703:#FB8500><bold>✦ GameCraft • Make Move</bold></gradient>", body, List.of(), buttons, close, 2));
        }
    }

    public void syncVisibleScenes(UUID playerId) {
        if (!moddedClients.contains(playerId)) return;
        for (Snapshot snap : activeScenes.values()) {
            sendSceneTo(playerId, snap);
        }
    }

    /** Periodically resyncs nearby 3D scenes for all modded viewers so walking up to a table renders immediately. */
    public void syncNearbyScenesForAll() {
        if (activeScenes.isEmpty() || moddedClients.isEmpty()) return;
        for (UUID viewerId : moddedClients) {
            if (!platform.isOnline(viewerId)) continue;
            for (Snapshot snap : activeScenes.values()) {
                sendSceneTo(viewerId, snap);
            }
        }
    }

    private void sendSceneTo(UUID viewerId, Snapshot snap) {
        if (!moddedClients.contains(viewerId) || !canView(viewerId, snap.origin())) return;
        UUID recipient = snap.privatePlayerId() != null && snap.privatePlayerId().equals(viewerId) ? viewerId : null;
        boolean flipped = viewerId != null && viewerId.equals(snap.flippedPlayerId());
        platform.sendScenePacket(viewerId, scenePacket(snap, recipient, flipped).toString());
    }

    private boolean canView(UUID playerId, GameLocation origin) {
        ModPlatform.PlayerPos pos = platform.playerPosition(playerId);
        if (pos == null || !pos.worldId().equals(origin.worldId())) return false;
        double dx = pos.x() - origin.x();
        double dy = pos.y() - origin.y();
        double dz = pos.z() - origin.z();
        return dx * dx + dy * dy + dz * dz <= VIEW_DISTANCE_SQUARED;
    }

    public void onPlayerQuit(UUID playerId) {
        moddedClients.remove(playerId);
        active2DViewers.remove(playerId);
        declinedResourcePack.remove(playerId);
        lastActionNanos.remove(playerId);
        privateHands.remove(playerId);
    }

    private static UUID resolveChessBlackPlayer(GameSession session) {
        if (session == null || !"chess".equals(session.moduleId())) return null;
        for (UUID pid : session.players()) {
            if (session.seatOf(pid) == 1) return pid;
        }
        return null;
    }

    private static JsonObject scenePacket(Snapshot snap, UUID recipientId, boolean flipped) {
        JsonObject packet = new JsonObject();
        packet.addProperty("protocol", PROTOCOL);
        packet.addProperty("kind", "scene");
        packet.addProperty("session", snap.sessionId().toString());
        packet.addProperty("game", snap.gameId());
        packet.addProperty("world", snap.worldKey());
        packet.addProperty("x", snap.origin().x());
        packet.addProperty("y", snap.origin().y());
        packet.addProperty("z", snap.origin().z());
        packet.addProperty("title", snap.title());
        packet.addProperty("actionType", snap.actionType());
        if (flipped) {
            packet.addProperty("flipped", true);
        }
        JsonArray options = new JsonArray();
        boolean waiting = snap.privatePlayerId() != null && !snap.privatePlayerId().equals(recipientId);
        for (MenuOption opt : snap.options()) {
            if (waiting && (opt.id().startsWith("play:") || opt.id().startsWith("hand:")
                    || ("roulette".equals(snap.gameId()) && opt.id().startsWith("r:")))) continue;
            JsonObject item = new JsonObject();
            item.addProperty("id", opt.id());
            item.addProperty("title", opt.title());
            JsonArray desc = new JsonArray();
            opt.description().forEach(desc::add);
            item.add("description", desc);
            options.add(item);
        }
        packet.add("options", options);
        return packet;
    }

    public void close() {
        activeScenes.clear();
        privateHands.clear();
        moddedClients.clear();
        active2DViewers.clear();
        lastActionNanos.clear();
    }

    private record Snapshot(UUID sessionId, String gameId, GameLocation origin, UUID privatePlayerId, String title,
                            String actionType, List<MenuOption> options, String worldKey, UUID flippedPlayerId) { }
}
