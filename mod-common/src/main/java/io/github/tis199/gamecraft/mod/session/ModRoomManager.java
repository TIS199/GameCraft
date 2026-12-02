package io.github.tis199.gamecraft.mod.session;

import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.mod.config.RouletteSetup;
import io.github.tis199.gamecraft.mod.ModPlatform;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Multiplayer lobby rooms with clickable chat invitations and toast alerts for Fabric &amp; NeoForge servers. */
public final class ModRoomManager {
    private static final String PREFIX =
            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft</bold></gradient><dark_gray>]</dark_gray> ";
    private static final long EXPIRY_SECONDS = 15 * 60;

    public record InviteView(UUID hostId, String hostName, String gameId, int joined, int capacity,
                             MatchTimerConfig timerConfig) { }
    public record InviteCandidate(UUID playerId, String name) { }
    public record RoomView(UUID hostId, String gameId, int joined, int capacity, boolean host, boolean teamMode,
                           List<String> memberNames, MatchTimerConfig timerConfig, Map<String, String> rouletteSettings) {
        public String rouletteRules() {
            return RouletteSetup.GAME.equals(gameId) ? RouletteSetup.summarize(rouletteSettings) : "";
        }

        public boolean fillsBots() {
            return RouletteSetup.fillsBots(gameId, rouletteSettings);
        }
    }

    private final ModPlatform platform;
    private final ModSessionManager sessions;
    private final ModFurnitureManager furniture;
    private final ModBoardService boards;
    private final Map<UUID, Room> byHost = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> invites = new ConcurrentHashMap<>();

    public ModRoomManager(ModPlatform platform, ModSessionManager sessions, ModFurnitureManager furniture, ModBoardService boards) {
        this.platform = platform;
        this.sessions = sessions;
        this.furniture = furniture;
        this.boards = boards;
    }

    public void create(UUID hostId, GameModule module, int seats, String difficulty, boolean teams, int hostSeat) {
        create(hostId, module, seats, difficulty, teams, hostSeat, MatchTimerConfig.unlimited());
    }

    public void create(UUID hostId, GameModule module, int seats, String difficulty, boolean teams, int hostSeat,
                       MatchTimerConfig timerConfig) {
        create(hostId, module, seats, difficulty, teams, hostSeat, timerConfig, Map.of());
    }

    public void create(UUID hostId, GameModule module, int seats, String difficulty, boolean teams, int hostSeat,
                       MatchTimerConfig timerConfig, Map<String, String> customProperties) {
        expireOldRooms();
        if (sessions.getPlayerSession(hostId).isPresent()) {
            throw new IllegalStateException("<#FF6B6B>Finish your current game before hosting another.</#FF6B6B>");
        }
        Room membership = roomFor(hostId);
        if (membership != null && !membership.host.equals(hostId)) {
            throw new IllegalStateException("<#FF6B6B>Leave your current room before hosting another.</#FF6B6B>");
        }
        Room prev = byHost.get(hostId);
        if (prev != null) remove(prev);
        if (seats < module.minPlayers() || seats > module.maxPlayers()) {
            throw new IllegalArgumentException("<#FF6B6B>Choose between " + module.minPlayers() + " and "
                    + module.maxPlayers() + " players.</#FF6B6B>");
        }
        if (teams && (!module.descriptor().id().equals("ludo") || seats != 4)) {
            throw new IllegalArgumentException("<#FF6B6B>Ludo 2v2 teams require a 4-player room.</#FF6B6B>");
        }
        if (hostSeat < 0 || hostSeat >= seats) hostSeat = 0;
        MatchTimerConfig resolvedTimer = timerConfig == null
                ? MatchTimerConfig.unlimited()
                : timerConfig.withTimeoutBehavior(module.descriptor().id(), timerConfig.timeoutBehavior());
        Room room = new Room(hostId, module.descriptor().id(), seats, difficulty, teams, hostSeat, resolvedTimer, customProperties);
        synchronized (room) {
            room.players.add(hostId);
        }
        byHost.put(hostId, room);
        clearAllInvitesFor(hostId);

        tell(hostId, "<gradient:#FFD43B:#FF922B><bold>✦ Room Created!</bold></gradient> <#74C0FC>"
                + esc(module.descriptor().displayName()) + "</#74C0FC> <dark_gray>•</dark_gray> <#FFD43B>" + seats + " seats</#FFD43B>"
                + " <dark_gray>•</dark_gray> <#FFD43B>⏱ " + esc(resolvedTimer.summaryLabel(module.descriptor().id())) + "</#FFD43B>");
        tell(hostId, "<#ADB5BD>Configure timer anytime via <#FFD43B>/gc timer</#FFD43B> or the Room Dialog, then invite friends and start!</#ADB5BD>");
        boards.sendToast(hostId, ModFurnitureManager.tableModelFor(module.descriptor().id()),
                "<#FFD43B><bold>★ Room Hosted: " + esc(module.descriptor().displayName()) + "</bold></#FFD43B>",
                "<#E9ECEF>1/" + seats + " joined • ⏱ " + esc(resolvedTimer.compactRuleLabel()) + "</#E9ECEF>", "info");
    }

    public MatchTimerConfig setTimer(UUID hostId, MatchTimerConfig timerConfig) {
        expireOldRooms();
        Room room = requireHostRoom(hostId);
        MatchTimerConfig resolved = timerConfig == null
                ? MatchTimerConfig.unlimited()
                : timerConfig.withTimeoutBehavior(room.gameId, timerConfig.timeoutBehavior());
        List<UUID> members;
        synchronized (room) {
            room.timerConfig = resolved;
            room.updatedAt = Instant.now().getEpochSecond();
            members = List.copyOf(room.players);
        }
        String label = esc(resolved.summaryLabel(room.gameId));
        for (UUID memberId : members) {
            tell(memberId, "<#FFD43B>⏱ Room timer updated:</#FFD43B> <bold><#63E6BE>" + label + "</#63E6BE></bold>");
        }
        return resolved;
    }

    public MatchTimerConfig setTimer(UUID hostId, String specRaw, String behaviorRaw) {
        expireOldRooms();
        Room room = requireHostRoom(hostId);
        MatchTimerConfig.TimeoutBehavior behavior = (behaviorRaw != null && !behaviorRaw.isBlank())
                ? MatchTimerConfig.TimeoutBehavior.parse(behaviorRaw)
                : room.timerConfig.timeoutBehavior();
        if (behaviorRaw != null && !behaviorRaw.isBlank() && behavior == null) {
            throw new IllegalArgumentException("<#FF6B6B>Unknown timeout behavior '" + esc(behaviorRaw)
                    + "'. Choose eliminate, auto-move, skip-turn, or draw-card.</#FF6B6B>");
        }
        return setTimer(hostId, MatchTimerConfig.parseSpec(room.gameId, specRaw, behavior));
    }

    public MatchTimerConfig setTimeoutBehavior(UUID hostId, MatchTimerConfig.TimeoutBehavior behavior) {
        expireOldRooms();
        Room room = requireHostRoom(hostId);
        return setTimer(hostId, room.timerConfig.withTimeoutBehavior(room.gameId, behavior));
    }

    public void invite(UUID hostId, String targetName) {
        UUID targetId = platform.findPlayerByName(targetName);
        if (targetId == null) throw new IllegalArgumentException("<#FF6B6B>That player is not online.</#FF6B6B>");
        invite(hostId, targetId);
    }

    public void invite(UUID hostId, UUID targetId) {
        expireOldRooms();
        Room room = requireHostRoom(hostId);
        if (!platform.isOnline(targetId)) throw new IllegalArgumentException("<#FF6B6B>That player is not online.</#FF6B6B>");
        if (targetId.equals(hostId)) throw new IllegalArgumentException("<#ADB5BD>You are already in your room.</#ADB5BD>");
        if (roomFor(targetId) != null) throw new IllegalStateException("<#FF6B6B>That player is already in another room.</#FF6B6B>");
        if (sessions.getPlayerSession(targetId).isPresent()) throw new IllegalStateException("<#FF6B6B>That player is already in a match.</#FF6B6B>");

        int joinedCount;
        synchronized (room) {
            if (room.players.contains(targetId)) throw new IllegalArgumentException("<#FFD43B>That player already joined.</#FFD43B>");
            if (room.starting || room.players.size() >= room.capacity) throw new IllegalStateException("<#FF6B6B>Your room is full.</#FF6B6B>");
            invites.computeIfAbsent(targetId, k -> ConcurrentHashMap.newKeySet()).add(room.host);
            room.invited.add(targetId);
            room.updatedAt = Instant.now().getEpochSecond();
            joinedCount = room.players.size();
        }

        String hostName = platform.playerName(hostId);
        String targetName = platform.playerName(targetId);
        String timerBadge = room.timerConfig.isTimed()
                ? " <#FFD43B>[⏱ " + esc(room.timerConfig.compactRuleLabel()) + "]</#FFD43B>" : "";
        platform.sendClickableChat(targetId,
                PREFIX + "<#FFD43B><bold>✉ Game Invite!</bold></#FFD43B> <#4DABF7><bold>" + esc(hostName)
                        + "</bold></#4DABF7> <#E9ECEF>invited you to</#E9ECEF> <#63E6BE><bold>" + esc(title(room.gameId))
                        + "</bold></#63E6BE>" + timerBadge + " <dark_gray>(" + joinedCount + "/" + room.capacity + ")</dark_gray> ",
                "<bold><#51CF66>[✓ Accept Invite]</#51CF66></bold>",
                "/gc accept " + hostName,
                "<#FFD43B>Click to join " + esc(hostName) + "'s " + esc(title(room.gameId))
                        + " room (Timer: " + esc(room.timerConfig.summaryLabel(room.gameId)) + ")</#FFD43B>");
        platform.playSound(targetId, "minecraft:entity.experience_orb.pickup", 0.7f, 1.3f);
        boards.sendToast(targetId, "table-" + room.gameId,
                "<#FFD43B><bold>✉ Invite from " + esc(hostName) + "</bold></#FFD43B>",
                "<#63E6BE>" + esc(title(room.gameId)) + " (" + joinedCount + "/" + room.capacity + ") • /gc accept</#63E6BE>",
                "goal");
        tell(hostId, "<#51CF66>✓ Invite sent to</#51CF66> <#4DABF7><bold>" + esc(targetName) + "</bold></#4DABF7><#51CF66>!</#51CF66>");
    }

    public void accept(UUID playerId, String hostName) {
        expireOldRooms();
        UUID hostId;
        if (hostName != null && !hostName.isBlank()) {
            hostId = platform.findPlayerByName(hostName);
        } else {
            Set<UUID> hostSet = invites.get(playerId);
            hostId = (hostSet == null || hostSet.isEmpty()) ? null : hostSet.iterator().next();
        }
        accept(playerId, hostId);
    }

    public void accept(UUID playerId, UUID hostId) {
        expireOldRooms();
        Room room = hostId == null ? null : byHost.get(hostId);
        if (room == null) {
            throw new IllegalStateException("<#FF6B6B>You don't have an active GameCraft invite from that player.</#FF6B6B>");
        }
        if (roomFor(playerId) != null) throw new IllegalStateException("<#FF6B6B>Leave your current room first.</#FF6B6B>");
        if (sessions.getPlayerSession(playerId).isPresent()) throw new IllegalStateException("<#FF6B6B>Leave your current game first.</#FF6B6B>");
        int joinedCount;
        synchronized (room) {
            if (!room.invited.contains(playerId)) {
                throw new IllegalStateException("<#FF6B6B>You don't have an active GameCraft invite from that player.</#FF6B6B>");
            }
            if (room.starting || room.players.size() >= room.capacity) {
                room.invited.remove(playerId);
                removeInvite(playerId, room.host);
                throw new IllegalStateException("<#FF6B6B>That room is already full.</#FF6B6B>");
            }
            room.invited.remove(playerId);
            room.players.add(playerId);
            room.updatedAt = Instant.now().getEpochSecond();
            joinedCount = room.players.size();
        }
        clearAllInvitesFor(playerId);

        String hostName = platform.playerName(room.host);
        String joinerName = platform.playerName(playerId);
        tell(playerId, "<#51CF66>✓ You joined</#51CF66> <#4DABF7><bold>" + esc(hostName) + "</bold></#4DABF7><#51CF66>'s " + esc(title(room.gameId)) + " room!</#51CF66>");
        boards.sendToast(playerId, "table-" + room.gameId,
                "<#51CF66><bold>✓ Joined " + esc(hostName) + "'s Room</bold></#51CF66>",
                "<#E9ECEF>" + esc(title(room.gameId)) + " (" + joinedCount + "/" + room.capacity + ")</#E9ECEF>", "goal");
        if (platform.isOnline(room.host)) {
            tell(room.host, "<#63E6BE>✦ <bold>" + esc(joinerName) + "</bold> joined your room!</#63E6BE> <#FFD43B>("
                    + joinedCount + "/" + room.capacity + ")</#FFD43B>");
            platform.playSound(room.host, "minecraft:entity.experience_orb.pickup", 0.7f, 1.3f);
            boards.sendToast(room.host, "table-" + room.gameId,
                    "<#63E6BE><bold>✦ " + esc(joinerName) + " Joined!</bold></#63E6BE>",
                    "<#E9ECEF>Room seats: " + joinedCount + "/" + room.capacity + "</#E9ECEF>", "info");
        }
    }

    public void leave(UUID playerId) {
        expireOldRooms();
        Room room = roomFor(playerId);
        if (room == null) throw new IllegalStateException("<#ADB5BD>You are not in a multiplayer room.</#ADB5BD>");
        if (room.host.equals(playerId)) {
            throw new IllegalStateException("<#FFD43B>Hosts should close their room with /gc cancel.</#FFD43B>");
        }
        int remaining;
        synchronized (room) {
            room.players.remove(playerId);
            remaining = room.players.size();
        }
        tell(playerId, "<#ADB5BD>You left the <#FFD43B>" + esc(title(room.gameId)) + "</#FFD43B> room.</#ADB5BD>");
        if (platform.isOnline(room.host)) {
            tell(room.host, "<#FFD43B>" + esc(platform.playerName(playerId)) + " left your room.</#FFD43B> <dark_gray>("
                    + remaining + "/" + room.capacity + ")</dark_gray>");
        }
    }

    public void setRouletteRules(UUID hostId, Map<String, String> rules) {
        Room room = requireHostRoom(hostId);
        synchronized (room) {
            if (!RouletteSetup.GAME.equals(room.gameId) || room.starting) {
                throw new IllegalStateException("Roulette rules can be changed while your room is waiting.");
            }
            room.customProperties = Map.copyOf(rules);
            room.updatedAt = Instant.now().getEpochSecond();
        }
    }

    public void start(UUID hostId) {
        expireOldRooms();
        Room room = requireHostRoom(hostId);
        List<UUID> seating;
        synchronized (room) {
            if (room.starting) throw new IllegalStateException("This room is already starting.");
            boolean fillBots = RouletteSetup.fillsBots(room.gameId, room.customProperties);
            if (!fillBots && room.players.size() < room.capacity) {
                throw new IllegalStateException("<#FFD43B>Invite " + (room.capacity - room.players.size()) + " more player(s) before starting.</#FFD43B>");
            }
            for (UUID member : room.players) {
                if (!platform.isOnline(member)) throw new IllegalStateException("<#FF6B6B>All room players must be online.</#FF6B6B>");
            }
            seating = seatOrder(room);
            room.starting = true;
        }
        List<UUID> ordered = seating.stream().filter(java.util.Objects::nonNull).toList();
        boolean hasBots = ordered.size() < room.capacity;
        List<io.github.tis199.gamecraft.api.GameLocation> activeOrigins = sessions.getActiveSessions().stream()
                .map(GameSession::origin).toList();
        ModFurnitureManager.GameTablePlacement table = null;
        Map<String, String> props = new HashMap<>(room.customProperties);
        if (room.teamMode) props.put("team-mode", "true");
        props.putAll(room.timerConfig.toProperties());
        if (hasBots) props.put("human-seat-order", RouletteSetup.humanSeatOrder(seating));
        try {
            table = furniture.findOrPlaceGameTableForMatch(room.gameId, hostId, activeOrigins);
            GameSession session = sessions.createSession(room.gameId, ordered, room.difficulty, table.origin(),
                    hasBots, room.capacity, props);
            if (table.temporary()) sessions.attachTemporaryFurniture(session.sessionId(), table.furnitureId());
            remove(room);
            session.broadcastMessage("<#63E6BE>✦ Press <bold><#FFD43B>TAB</#FFD43B></bold> anytime to see every player, computer bot, and live standings!</#63E6BE>");
        } catch (RuntimeException exception) {
            synchronized (room) { room.starting = false; }
            if (table != null && table.temporary()) furniture.remove(table.furnitureId());
            String reason = (exception.getMessage() != null && !exception.getMessage().isBlank())
                    ? exception.getMessage()
                    : "Unexpected error (" + exception.getClass().getSimpleName() + ")";
            if (!(exception instanceof IllegalArgumentException || exception instanceof IllegalStateException)
                    || exception.getMessage() == null || exception.getMessage().isBlank() || exception.getCause() != null) {
                platform.logger().log(java.util.logging.Level.WARNING, "Failed starting room for " + room.gameId, exception);
            }
            throw new IllegalStateException("<#FF6B6B>Couldn't start room: " + esc(reason) + "</#FF6B6B>");
        }
    }

    public void cancel(UUID hostId) {
        Room room = requireHostRoom(hostId);
        List<UUID> members;
        synchronized (room) { members = List.copyOf(room.players); }
        for (UUID id : members) {
            if (platform.isOnline(id)) tell(id, "<#ADB5BD>The <#FFD43B>" + esc(title(room.gameId)) + "</#FFD43B> room was closed by its host.</#ADB5BD>");
        }
        remove(room);
    }

    public List<InviteView> pendingInvites(UUID playerId) {
        expireOldRooms();
        Set<UUID> hostIds = invites.get(playerId);
        if (hostIds == null || hostIds.isEmpty()) return List.of();
        List<InviteView> out = new ArrayList<>();
        for (UUID hostId : List.copyOf(hostIds)) {
            Room room = byHost.get(hostId);
            if (room == null || !platform.isOnline(hostId)) continue;
            synchronized (room) {
                if (!room.invited.contains(playerId)) continue;
                out.add(new InviteView(hostId, platform.playerName(hostId), room.gameId,
                        room.players.size(), room.capacity, room.timerConfig));
            }
        }
        return out;
    }

    public RoomView roomView(UUID playerId) {
        expireOldRooms();
        Room room = byHost.get(playerId);
        boolean isHost = room != null;
        if (room == null) room = roomFor(playerId);
        if (room == null) return null;
        UUID hostUuid = room.host;
        List<UUID> members;
        MatchTimerConfig timer;
        synchronized (room) {
            members = List.copyOf(room.players);
            timer = room.timerConfig;
        }
        List<String> names = members.stream().map(id -> {
            String raw = platform.isOnline(id) ? platform.playerName(id) : "offline";
            String star = id.equals(hostUuid) ? "★ " : "";
            return id.equals(playerId) ? star + "You (" + raw + ")" : star + raw;
        }).toList();
        return new RoomView(room.host, room.gameId, members.size(), room.capacity, isHost, room.teamMode, names, timer,
                RouletteSetup.GAME.equals(room.gameId) ? room.customProperties : Map.of());
    }

    public List<InviteCandidate> onlineInviteCandidates(UUID hostId) {
        Room room = requireHostRoom(hostId);
        List<UUID> existing;
        List<UUID> alreadyInvited;
        synchronized (room) {
            existing = List.copyOf(room.players);
            alreadyInvited = List.copyOf(room.invited);
        }
        return platform.onlinePlayerIds().stream()
                .filter(id -> !existing.contains(id) && !alreadyInvited.contains(id))
                .filter(id -> roomFor(id) == null && sessions.getPlayerSession(id).isEmpty())
                .map(id -> new InviteCandidate(id, platform.playerName(id)))
                .sorted(Comparator.comparing(InviteCandidate::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public void onPlayerQuit(UUID playerId) {
        clearAllInvitesFor(playerId);
        Room hosted = byHost.get(playerId);
        if (hosted != null) {
            List<UUID> members;
            synchronized (hosted) { members = List.copyOf(hosted.players); }
            for (UUID member : members) {
                if (!member.equals(playerId) && platform.isOnline(member)) {
                    tell(member, "<#FFD43B>The " + esc(title(hosted.gameId)) + " room closed because the host disconnected.</#FFD43B>");
                }
            }
            remove(hosted);
            return;
        }
        Room memberOf = roomFor(playerId);
        if (memberOf != null) {
            synchronized (memberOf) { memberOf.players.remove(playerId); }
            if (platform.isOnline(memberOf.host)) {
                tell(memberOf.host, "<#FFD43B>" + esc(platform.playerName(playerId)) + " disconnected and left your room.</#FFD43B>");
            }
        }
    }

    private Room requireHostRoom(UUID playerId) {
        Room room = byHost.get(playerId);
        if (room == null) throw new IllegalStateException("<#FFD43B>Host a multiplayer room first with <#63E6BE>/gc play</#63E6BE>.</#FFD43B>");
        room.updatedAt = Instant.now().getEpochSecond();
        return room;
    }

    private Room roomFor(UUID playerId) {
        for (Room r : byHost.values()) {
            synchronized (r) {
                if (r.players.contains(playerId)) return r;
            }
        }
        return null;
    }

    private List<UUID> seatOrder(Room room) {
        List<UUID> order = new ArrayList<>(room.capacity);
        for (int i = 0; i < room.capacity; i++) order.add(null);
        order.set(room.hostSeat, room.host);
        for (UUID p : room.players) {
            if (p.equals(room.host)) continue;
            int idx = order.indexOf(null);
            if (idx < 0) break;
            order.set(idx, p);
        }
        return order;
    }

    private void expireOldRooms() {
        long now = Instant.now().getEpochSecond();
        for (Room r : byHost.values()) {
            if (now - r.updatedAt > EXPIRY_SECONDS) remove(r);
        }
    }

    private void removeInvite(UUID playerId, UUID hostId) {
        invites.computeIfPresent(playerId, (k, set) -> {
            set.remove(hostId);
            return set.isEmpty() ? null : set;
        });
    }

    private void clearAllInvitesFor(UUID playerId) {
        Set<UUID> hosts = invites.remove(playerId);
        if (hosts == null) return;
        for (UUID hostId : hosts) {
            Room r = byHost.get(hostId);
            if (r != null) {
                synchronized (r) { r.invited.remove(playerId); }
            }
        }
    }

    private void remove(Room room) {
        byHost.remove(room.host, room);
        synchronized (room) {
            for (UUID inv : room.invited) removeInvite(inv, room.host);
            room.invited.clear();
        }
    }

    private void tell(UUID playerId, String mini) {
        if (playerId != null && platform.isOnline(playerId)) platform.sendChat(playerId, PREFIX + mini);
    }

    private static String title(String id) {
        if (id == null || id.isBlank()) return "GameCraft";
        return switch (id) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> id.substring(0, 1).toUpperCase(Locale.ROOT) + id.substring(1);
        };
    }

    private static String esc(String s) { return MiniMessageParser.escape(s == null ? "" : s); }

    private static final class Room {
        final UUID host;
        final String gameId;
        final int capacity;
        final String difficulty;
        final boolean teamMode;
        final int hostSeat;
        volatile Map<String, String> customProperties;
        volatile MatchTimerConfig timerConfig;
        final LinkedHashSet<UUID> players = new LinkedHashSet<>();
        final LinkedHashSet<UUID> invited = new LinkedHashSet<>();
        boolean starting;
        volatile long updatedAt = Instant.now().getEpochSecond();

        Room(UUID host, String gameId, int capacity, String difficulty, boolean teamMode, int hostSeat,
             MatchTimerConfig timerConfig, Map<String, String> customProperties) {
            this.host = host;
            this.gameId = gameId;
            this.capacity = capacity;
            this.difficulty = difficulty;
            this.teamMode = teamMode;
            this.hostSeat = hostSeat;
            this.timerConfig = timerConfig == null ? MatchTimerConfig.unlimited() : timerConfig;
            this.customProperties = customProperties == null ? Map.of() : Map.copyOf(customProperties);
        }
    }
}
