package io.github.tis199.gamecraft.paper.session;

import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.furniture.FurnitureManager;
import io.github.tis199.gamecraft.paper.proxy.ProxyMessagingService;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory lobby rooms with host invitations, interactive Adventure chat invites, and disconnect cleanup. */
public final class GameRoomManager implements Listener {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final String PREFIX =
            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft</bold></gradient><dark_gray>]</dark_gray> ";
    private static final long EXPIRY_SECONDS = 15 * 60;
    private static final Sound INVITE_SOUND = Sound.sound(Key.key("minecraft:entity.experience_orb.pickup"), Sound.Source.MASTER, 0.7f, 1.3f);

    public record InviteView(UUID hostId, String hostName, String gameId, int joined, int capacity,
                             MatchTimerConfig timerConfig) { }
    public record InviteCandidate(UUID playerId, String name, String remoteServer) { }
    public record RoomView(UUID hostId, String gameId, int joined, int capacity, boolean host, boolean teamMode,
                           List<String> memberNames, MatchTimerConfig timerConfig) { }

    private final GameCraftPlugin plugin;
    private final GameSessionManagerImpl sessions;
    private final FurnitureManager furniture;
    private final Map<UUID, Room> byHost = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> invites = new ConcurrentHashMap<>();

    public GameRoomManager(GameCraftPlugin plugin, GameSessionManagerImpl sessions, FurnitureManager furniture) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.furniture = furniture;
    }

    public void create(Player host, GameModule module, int seats, String difficulty,
                       boolean teams, int hostSeat) {
        create(host, module, seats, difficulty, teams, hostSeat, MatchTimerConfig.unlimited());
    }

    public void create(Player host, GameModule module, int seats, String difficulty,
                       boolean teams, int hostSeat, MatchTimerConfig timerConfig) {
        expireOldRooms();
        UUID hostId = host.getUniqueId();
        if (sessions.getPlayerSession(hostId).isPresent()) {
            throw new IllegalStateException("<red>Finish your current game before hosting another.</red>");
        }
        if (plugin.behaviorGuard() != null) {
            try {
                plugin.behaviorGuard().validatePlayerCanStart(host, module.descriptor().id());
            } catch (IllegalStateException ex) {
                throw new IllegalStateException("<red>" + escape(ex.getMessage()) + "</red>");
            }
        }
        Room membership = roomFor(hostId);
        if (membership != null && !membership.host.equals(hostId)) {
            throw new IllegalStateException("<red>Leave the room you're in before hosting another.</red>");
        }
        Room previous = byHost.get(hostId);
        if (previous != null) remove(previous);
        if (seats < module.minPlayers() || seats > module.maxPlayers()) {
            throw new IllegalArgumentException("<red>Choose between " + module.minPlayers() + " and "
                    + module.maxPlayers() + " players for this game.</red>");
        }
        if (teams && (!module.descriptor().id().equals("ludo") || seats != 4)) {
            throw new IllegalArgumentException("<red>Ludo team play needs a four-player room.</red>");
        }
        if (hostSeat < 0 || hostSeat >= seats) hostSeat = 0;
        MatchTimerConfig resolvedTimer = timerConfig == null
                ? MatchTimerConfig.unlimited()
                : timerConfig.withTimeoutBehavior(module.descriptor().id(), timerConfig.timeoutBehavior());
        Room room = new Room(hostId, module.descriptor().id(), seats, difficulty, teams, hostSeat, resolvedTimer);
        synchronized (room) {
            room.players.add(hostId);
        }
        byHost.put(hostId, room);
        UUID oldInvite = invites.remove(hostId);
        Room oldInviteRoom = oldInvite == null ? null : byHost.get(oldInvite);
        if (oldInviteRoom != null) {
            synchronized (oldInviteRoom) {
                oldInviteRoom.invited.remove(hostId);
            }
        }
        tell(host, "<gradient:#FFD43B:#FF922B><bold>✦ Room Created!</bold></gradient> <#74C0FC>"
                + escape(module.descriptor().displayName())
                + "</#74C0FC> <dark_gray>•</dark_gray> <#FFD43B>" + seats + " seats</#FFD43B> <dark_gray>•</dark_gray> <#63E6BE>"
                + escape(difficulty) + "</#63E6BE>"
                + (teams ? " <dark_gray>•</dark_gray> <#E599F7>2v2 Teams</#E599F7>" : "")
                + " <dark_gray>•</dark_gray> <#FFD43B>⏱ " + escape(resolvedTimer.summaryLabel(module.descriptor().id())) + "</#FFD43B>");
        tell(host, "<#ADB5BD>Configure timer anytime via <#FFD43B>/gc timer</#FFD43B> or the Room Dialog, invite friends with <#FFD43B>/gc invite ‹player›</#FFD43B>, and start with <#51CF66>/gc start</#51CF66>.</#ADB5BD>");
        if (plugin.hudService() != null) {
            plugin.hudService().sendToast(hostId, "table-" + module.descriptor().id(),
                    "<#FFD43B><bold>★ Room Hosted: " + escape(module.descriptor().displayName()) + "</bold></#FFD43B>",
                    "<#E9ECEF>1/" + seats + " joined • ⏱ " + escape(resolvedTimer.compactRuleLabel()) + "</#E9ECEF>", "info");
        }
        if (plugin.discordSrv() != null) {
            plugin.discordSrv().announceRoomCreated(host, module.descriptor().id(), seats);
        }
    }

    /** Updates the timer configuration of the host's room before the match starts and notifies all members. */
    public MatchTimerConfig setTimer(Player host, MatchTimerConfig timerConfig) {
        expireOldRooms();
        Room room = requireHostRoom(host.getUniqueId());
        MatchTimerConfig resolved = timerConfig == null
                ? MatchTimerConfig.unlimited()
                : timerConfig.withTimeoutBehavior(room.gameId, timerConfig.timeoutBehavior());
        List<UUID> members;
        synchronized (room) {
            room.timerConfig = resolved;
            room.updatedAt = Instant.now().getEpochSecond();
            members = List.copyOf(room.players);
        }
        String label = escape(resolved.summaryLabel(room.gameId));
        for (UUID memberId : members) {
            tell(Bukkit.getPlayer(memberId), "<#FFD43B>⏱ Room timer updated:</#FFD43B> <bold><#63E6BE>" + label + "</#63E6BE></bold>");
        }
        return resolved;
    }

    public MatchTimerConfig setTimer(Player host, String specRaw, String behaviorRaw) {
        expireOldRooms();
        Room room = requireHostRoom(host.getUniqueId());
        MatchTimerConfig.TimeoutBehavior behavior = (behaviorRaw != null && !behaviorRaw.isBlank())
                ? MatchTimerConfig.TimeoutBehavior.parse(behaviorRaw)
                : room.timerConfig.timeoutBehavior();
        if (behaviorRaw != null && !behaviorRaw.isBlank() && behavior == null) {
            throw new IllegalArgumentException("<red>Unknown timeout behavior '" + escape(behaviorRaw)
                    + "'. Choose eliminate, auto-move, skip-turn, or draw-card.</red>");
        }
        MatchTimerConfig parsed = MatchTimerConfig.parseSpec(room.gameId, specRaw, behavior);
        return setTimer(host, parsed);
    }

    public MatchTimerConfig setTimeoutBehavior(Player host, MatchTimerConfig.TimeoutBehavior behavior) {
        expireOldRooms();
        Room room = requireHostRoom(host.getUniqueId());
        return setTimer(host, room.timerConfig.withTimeoutBehavior(room.gameId, behavior));
    }

    public void invite(Player host, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            Room room = requireHostRoom(host.getUniqueId());
            int joinedCount;
            synchronized (room) {
                joinedCount = room.players.size();
                if (joinedCount >= room.capacity) {
                    throw new IllegalStateException("<red>Your room is full.</red>");
                }
            }
            if (plugin.proxyService() != null && plugin.proxyService().sendCrossServerInvite(
                    host, targetName, room.gameId, joinedCount, room.capacity)) {
                return;
            }
            throw new IllegalArgumentException("<red>That player is not online.</red>");
        }
        invite(host, target.getUniqueId());
    }

    public void invite(Player host, UUID targetId) {
        expireOldRooms();
        Room room = requireHostRoom(host.getUniqueId());
        Player target = Bukkit.getPlayer(targetId);
        if (target == null) throw new IllegalArgumentException("<red>That player is not online.</red>");
        if (target.getUniqueId().equals(host.getUniqueId())) {
            throw new IllegalArgumentException("<gray>You're already in your room.</gray>");
        }
        if (roomFor(target.getUniqueId()) != null) {
            synchronized (room) {
                if (room.players.contains(target.getUniqueId())) {
                    throw new IllegalArgumentException("<yellow>That player has already joined.</yellow>");
                }
            }
            throw new IllegalStateException("<red>That player is already in a multiplayer room.</red>");
        }
        if (sessions.getPlayerSession(target.getUniqueId()).isPresent()) {
            throw new IllegalStateException("<red>That player is already in a game.</red>");
        }
        UUID existing = invites.get(target.getUniqueId());
        if (existing != null && !existing.equals(room.host)) {
            Room previousRoom = byHost.get(existing);
            if (previousRoom != null) {
                synchronized (previousRoom) {
                    previousRoom.invited.remove(target.getUniqueId());
                    previousRoom.updatedAt = Instant.now().getEpochSecond();
                }
            }
            tell(Bukkit.getPlayer(existing), "<gray>Your invitation to <white>" + escape(target.getName())
                    + "</white> was replaced by another invite.</gray>");
        }
        int currentJoined;
        synchronized (room) {
            if (room.players.contains(target.getUniqueId())) {
                throw new IllegalArgumentException("<yellow>That player has already joined.</yellow>");
            }
            if (room.players.size() >= room.capacity) {
                throw new IllegalStateException("<red>Your room is full.</red>");
            }
            invites.put(target.getUniqueId(), room.host);
            room.invited.add(target.getUniqueId());
            room.updatedAt = Instant.now().getEpochSecond();
            currentJoined = room.players.size();
        }

        String timerBadge = room.timerConfig.isTimed()
                ? " <#FFD43B>[⏱ " + escape(room.timerConfig.compactRuleLabel()) + "]</#FFD43B>" : "";
        Component acceptButton = MINI.deserialize("<bold><#51CF66>[✓ Accept Invite]</#51CF66></bold>")
                .clickEvent(ClickEvent.runCommand("/gc accept " + host.getName()))
                .hoverEvent(HoverEvent.showText(Component.text("Click to join " + host.getName() + "'s " + title(room.gameId)
                        + " room (Timer: " + room.timerConfig.summaryLabel(room.gameId) + ")", NamedTextColor.YELLOW)));
        Component inviteMessage = MINI.deserialize(PREFIX + "<#FFD43B><bold>✉ Game Invite!</bold></#FFD43B> <#4DABF7><bold>"
                + escape(host.getName()) + "</bold></#4DABF7> <#E9ECEF>invited you to</#E9ECEF> <#63E6BE><bold>"
                + escape(title(room.gameId)) + "</bold></#63E6BE>" + timerBadge + " <dark_gray>("
                + currentJoined + "/" + room.capacity + ")</dark_gray> ")
                .append(acceptButton);
        target.sendMessage(inviteMessage);
        target.playSound(INVITE_SOUND);
        if (plugin.hudService() != null) {
            plugin.hudService().sendToast(target.getUniqueId(), "table-" + room.gameId,
                    "<#FFD43B><bold>✉ Invite from " + escape(host.getName()) + "</bold></#FFD43B>",
                    "<#63E6BE>" + escape(title(room.gameId)) + " (" + currentJoined + "/" + room.capacity + ") • /gc accept</#63E6BE>",
                    "goal");
        }
        tell(host, "<#51CF66>✓ Invite sent to</#51CF66> <#4DABF7><bold>" + escape(target.getName()) + "</bold></#4DABF7><#51CF66>!</#51CF66>");
    }

    /** Returns {@code true} if joined a local room, or {@code false} if a cross-server transfer was requested. */
    public boolean accept(Player player, String hostName) {
        expireOldRooms();
        UUID hostId;
        if (hostName != null && !hostName.isBlank()) {
            Player host = Bukkit.getPlayerExact(hostName);
            if (host == null) {
                if (plugin.proxyService() != null && plugin.proxyService().requestCrossServerAccept(player, hostName)) {
                    return false;
                }
                throw new IllegalArgumentException("<red>That host is not online.</red>");
            }
            hostId = host.getUniqueId();
        } else {
            hostId = invites.get(player.getUniqueId());
            if (hostId == null && plugin.proxyService() != null && plugin.proxyService().requestCrossServerAccept(player, "")) {
                return false;
            }
        }
        accept(player, hostId);
        return true;
    }

    /** Automatically seats a player transferred here by Velocity/BungeeCord after accepting a cross-server invite. */
    public void acceptTransferredPlayer(Player player, UUID hostId) {
        expireOldRooms();
        Room room = hostId == null ? null : byHost.get(hostId);
        if (room == null || roomFor(player.getUniqueId()) != null
                || sessions.getPlayerSession(player.getUniqueId()).isPresent()) {
            return;
        }
        int currentJoined;
        synchronized (room) {
            if (room.players.size() >= room.capacity) return;
            room.invited.remove(player.getUniqueId());
            invites.remove(player.getUniqueId(), room.host);
            room.players.add(player.getUniqueId());
            room.updatedAt = Instant.now().getEpochSecond();
            currentJoined = room.players.size();
        }
        tell(player, "<#51CF66>✓ Connected and joined</#51CF66> <#4DABF7><bold>" + playerName(room.host) + "</bold></#4DABF7><#51CF66>'s room!</#51CF66>");
        if (plugin.hudService() != null) {
            plugin.hudService().sendToast(player.getUniqueId(), "table-" + room.gameId,
                    "<#51CF66><bold>✓ Joined " + playerName(room.host) + "'s Room</bold></#51CF66>",
                    "<#E9ECEF>" + title(room.gameId) + " (" + currentJoined + "/" + room.capacity + ")</#E9ECEF>", "goal");
        }
        Player hostPlayer = Bukkit.getPlayer(room.host);
        if (hostPlayer != null) {
            tell(hostPlayer, "<#63E6BE>✦ <bold>" + escape(player.getName()) + "</bold> transferred here and joined!</#63E6BE> <#FFD43B>("
                    + currentJoined + "/" + room.capacity + ")</#FFD43B>");
            hostPlayer.playSound(INVITE_SOUND);
            if (plugin.hudService() != null) {
                plugin.hudService().sendToast(hostPlayer.getUniqueId(), "table-" + room.gameId,
                        "<#63E6BE><bold>✦ " + escape(player.getName()) + " Joined!</bold></#63E6BE>",
                        "<#E9ECEF>Room seats: " + currentJoined + "/" + room.capacity + "</#E9ECEF>", "info");
            }
        }
    }

    public void accept(Player player, UUID hostId) {
        expireOldRooms();
        Room room = hostId == null ? null : byHost.get(hostId);
        if (room == null) {
            throw new IllegalStateException("<red>You don't have an active GameCraft invite from that player.</red>");
        }
        if (roomFor(player.getUniqueId()) != null) {
            throw new IllegalStateException("<red>Leave your current multiplayer room before joining another.</red>");
        }
        if (sessions.getPlayerSession(player.getUniqueId()).isPresent()) {
            throw new IllegalStateException("<red>Leave your current game before accepting an invite.</red>");
        }
        int currentJoined;
        synchronized (room) {
            if (!room.invited.contains(player.getUniqueId())) {
                throw new IllegalStateException("<red>You don't have an active GameCraft invite from that player.</red>");
            }
            if (room.players.size() >= room.capacity) {
                room.invited.remove(player.getUniqueId());
                invites.remove(player.getUniqueId(), room.host);
                throw new IllegalStateException("<red>That room is already full.</red>");
            }
            room.invited.remove(player.getUniqueId());
            invites.remove(player.getUniqueId(), room.host);
            room.players.add(player.getUniqueId());
            room.updatedAt = Instant.now().getEpochSecond();
            currentJoined = room.players.size();
        }
        tell(player, "<#51CF66>✓ You joined</#51CF66> <#4DABF7><bold>" + playerName(room.host) + "</bold></#4DABF7><#51CF66>'s " + escape(title(room.gameId)) + " room!</#51CF66>");
        if (plugin.hudService() != null) {
            plugin.hudService().sendToast(player.getUniqueId(), "table-" + room.gameId,
                    "<#51CF66><bold>✓ Joined " + playerName(room.host) + "'s Room</bold></#51CF66>",
                    "<#E9ECEF>" + title(room.gameId) + " (" + currentJoined + "/" + room.capacity + ")</#E9ECEF>", "goal");
        }
        Player hostPlayer = Bukkit.getPlayer(room.host);
        if (hostPlayer != null) {
            tell(hostPlayer, "<#63E6BE>✦ <bold>" + escape(player.getName()) + "</bold> joined your room!</#63E6BE> <#FFD43B>("
                    + currentJoined + "/" + room.capacity + ")</#FFD43B>");
            hostPlayer.playSound(INVITE_SOUND);
            if (plugin.hudService() != null) {
                plugin.hudService().sendToast(hostPlayer.getUniqueId(), "table-" + room.gameId,
                        "<#63E6BE><bold>✦ " + escape(player.getName()) + " Joined!</bold></#63E6BE>",
                        "<#E9ECEF>Room seats: " + currentJoined + "/" + room.capacity + "</#E9ECEF>", "info");
            }
        }
    }

    public List<InviteView> pendingInvites(Player player) {
        expireOldRooms();
        UUID hostId = invites.get(player.getUniqueId());
        Room room = hostId == null ? null : byHost.get(hostId);
        Player host = hostId == null ? null : Bukkit.getPlayer(hostId);
        if (room == null || host == null) return List.of();
        synchronized (room) {
            if (!room.invited.contains(player.getUniqueId())) return List.of();
            return List.of(new InviteView(hostId, host.getName(), room.gameId, room.players.size(), room.capacity, room.timerConfig));
        }
    }

    public RoomView roomView(Player player) {
        expireOldRooms();
        UUID viewerId = player.getUniqueId();
        Room room = byHost.get(viewerId);
        boolean isHost = room != null;
        if (room == null) {
            room = roomFor(viewerId);
        }
        if (room == null) return null;
        UUID hostUuid = room.host;
        List<UUID> snapshot;
        MatchTimerConfig timer;
        synchronized (room) {
            snapshot = List.copyOf(room.players);
            timer = room.timerConfig;
        }
        List<String> names = snapshot.stream().map(id -> {
            Player member = Bukkit.getPlayer(id);
            String raw = member == null ? "offline" : member.getName();
            String prefix = id.equals(hostUuid) ? "★ " : "";
            return id.equals(viewerId) ? prefix + "You (" + raw + ")" : prefix + raw;
        }).toList();
        return new RoomView(room.host, room.gameId, snapshot.size(), room.capacity, isHost, room.teamMode, names, timer);
    }

    public List<InviteCandidate> onlineInviteCandidates(Player host) {
        Room room = requireHostRoom(host.getUniqueId());
        List<UUID> currentPlayers;
        List<UUID> currentInvited;
        synchronized (room) {
            currentPlayers = List.copyOf(room.players);
            currentInvited = List.copyOf(room.invited);
        }
        List<InviteCandidate> list = new ArrayList<>();
        Bukkit.getOnlinePlayers().stream()
                .filter(candidate -> !currentPlayers.contains(candidate.getUniqueId()))
                .filter(candidate -> !currentInvited.contains(candidate.getUniqueId()))
                .filter(candidate -> roomFor(candidate.getUniqueId()) == null)
                .filter(candidate -> sessions.getPlayerSession(candidate.getUniqueId()).isEmpty())
                .map(candidate -> new InviteCandidate(candidate.getUniqueId(), candidate.getName(), null))
                .forEach(list::add);
        if (plugin.proxyService() != null && plugin.proxyService().isEnabled()) {
            for (ProxyMessagingService.NetworkPlayer np : plugin.proxyService().remotePlayers()) {
                if (!currentPlayers.contains(np.playerId())) {
                    list.add(new InviteCandidate(np.playerId(), np.name(), np.server()));
                }
            }
        }
        list.sort(java.util.Comparator.comparing(InviteCandidate::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(list);
    }

    public void leave(Player player) {
        expireOldRooms();
        Room room = roomFor(player.getUniqueId());
        if (room == null) {
            throw new IllegalStateException("<gray>You're not in a multiplayer room.</gray>");
        }
        if (room.host.equals(player.getUniqueId())) {
            throw new IllegalStateException("<yellow>Hosts should close their room with the cancel button.</yellow>");
        }
        int remaining;
        synchronized (room) {
            room.players.remove(player.getUniqueId());
            room.updatedAt = Instant.now().getEpochSecond();
            remaining = room.players.size();
        }
        tell(player, "<gray>You left the <yellow>" + title(room.gameId) + "</yellow> room.</gray>");
        tell(Bukkit.getPlayer(room.host), "<yellow>" + escape(player.getName()) + " left your room.</yellow> <gray>("
                + remaining + "/" + room.capacity + ")</gray>");
    }

    public void start(Player host) {
        expireOldRooms();
        Room room = requireHostRoom(host.getUniqueId());
        List<UUID> ordered;
        int seats = room.capacity;
        synchronized (room) {
            if (room.players.size() < room.capacity) {
                throw new IllegalStateException("<yellow>Invite " + (room.capacity - room.players.size())
                        + " more player(s) before starting.</yellow>");
            }
            if (room.teamMode && room.players.size() != 4) {
                throw new IllegalStateException("<yellow>2v2 Ludo starts when all four players have joined.</yellow>");
            }
            for (UUID memberId : room.players) {
                if (Bukkit.getPlayer(memberId) == null) {
                    throw new IllegalStateException("<red>All room players must be online to start.</red>");
                }
            }
            if (room.hostSeat >= seats) {
                throw new IllegalStateException("<yellow>Invite enough players for the side/color you selected.</yellow>");
            }
            ordered = seatOrder(room);
        }
        FurnitureManager.GameTablePlacement table = furniture.findOrPlaceGameTableForMatch(room.gameId, host);
        Map<String, String> properties = new HashMap<>();
        if (room.teamMode) properties.put("team-mode", "true");
        properties.putAll(room.timerConfig.toProperties());
        try {
            GameSession session = sessions.createSession(room.gameId, ordered, room.difficulty, table.origin(),
                    false, seats, properties);
            if (table.temporary() && table.furnitureId() != null) sessions.removeFurnitureWhenSessionEnds(session, table.furnitureId());
            remove(room);
            session.broadcastMessage("<#63E6BE>✦ Press <bold><#FFD43B>TAB</#FFD43B></bold> anytime to see every player, computer bot, and live standings!</#63E6BE>");
        } catch (RuntimeException exception) {
            if (table.temporary() && table.furnitureId() != null) sessions.removeTemporaryFurnitureIfUnused(table.furnitureId());
            throw new IllegalStateException("<red>Couldn't start the room: " + escape(message(exception)) + "</red>");
        }
    }

    public void cancel(Player host) {
        Room room = requireHostRoom(host.getUniqueId());
        List<UUID> members;
        synchronized (room) {
            members = List.copyOf(room.players);
        }
        for (UUID playerId : members) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null) tell(player, "<gray>The <yellow>" + title(room.gameId) + "</yellow> room was closed by its host.</gray>");
        }
        remove(room);
    }

    public void show(Player player) {
        expireOldRooms();
        Room own = byHost.get(player.getUniqueId());
        if (own != null) {
            int count;
            MatchTimerConfig timer;
            synchronized (own) { count = own.players.size(); timer = own.timerConfig; }
            tell(player, "<gold>✦ Your room</gold> <aqua>" + title(own.gameId) + "</aqua> <gray>• "
                    + count + "/" + own.capacity + (own.teamMode ? " • teams 2v2" : "")
                    + " • ⏱ " + escape(timer.summaryLabel(own.gameId)) + "</gray>");
            return;
        }
        Room joined = roomFor(player.getUniqueId());
        if (joined != null) {
            int count;
            MatchTimerConfig timer;
            synchronized (joined) { count = joined.players.size(); timer = joined.timerConfig; }
            tell(player, "<gold>✦ Room</gold> <aqua>" + title(joined.gameId) + "</aqua> <gray>hosted by "
                    + playerName(joined.host) + " • " + count + "/" + joined.capacity
                    + " • ⏱ " + escape(timer.summaryLabel(joined.gameId)) + "</gray>");
            return;
        }
        UUID invite = invites.get(player.getUniqueId());
        if (invite != null && byHost.containsKey(invite)) {
            tell(player, "<gold>✉ Pending invite</gold> <gray>from " + playerName(invite)
                    + ". Accept with <yellow>/gc accept</yellow>.</gray>");
        } else {
            tell(player, "<gray>You aren't in a room. Create one from <yellow>/gc play</yellow>.</gray>");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        UUID pendingHost = invites.remove(playerId);
        if (pendingHost != null) {
            Room invitedRoom = byHost.get(pendingHost);
            if (invitedRoom != null) {
                synchronized (invitedRoom) {
                    invitedRoom.invited.remove(playerId);
                }
            }
        }
        Room hosted = byHost.get(playerId);
        if (hosted != null) {
            List<UUID> members;
            synchronized (hosted) {
                members = List.copyOf(hosted.players);
            }
            for (UUID member : members) {
                if (!member.equals(playerId)) {
                    tell(Bukkit.getPlayer(member), "<yellow>The " + title(hosted.gameId) + " room closed because the host disconnected.</yellow>");
                }
            }
            remove(hosted);
            return;
        }
        Room memberOf = roomFor(playerId);
        if (memberOf != null) {
            int remaining;
            synchronized (memberOf) {
                memberOf.players.remove(playerId);
                remaining = memberOf.players.size();
            }
            tell(Bukkit.getPlayer(memberOf.host), "<yellow>" + escape(event.getPlayer().getName())
                    + " disconnected and left your room.</yellow> <gray>("
                    + remaining + "/" + memberOf.capacity + ")</gray>");
        }
    }

    private Room requireHostRoom(UUID player) {
        Room room = byHost.get(player);
        if (room == null) throw new IllegalStateException("<yellow>Host a multiplayer room first with <gold>/gc play</gold>.</yellow>");
        room.updatedAt = Instant.now().getEpochSecond();
        return room;
    }

    private Room roomFor(UUID playerId) {
        for (Room room : byHost.values()) {
            synchronized (room) {
                if (room.players.contains(playerId)) return room;
            }
        }
        return null;
    }

    private List<UUID> seatOrder(Room room) {
        List<UUID> order = new ArrayList<>(room.capacity);
        for (int i = 0; i < room.capacity; i++) order.add(null);
        order.set(room.hostSeat, room.host);
        for (UUID player : room.players) {
            if (player.equals(room.host)) continue;
            int seat = order.indexOf(null);
            if (seat < 0) break;
            order.set(seat, player);
        }
        return List.copyOf(order);
    }

    private void expireOldRooms() {
        long now = Instant.now().getEpochSecond();
        for (Room room : byHost.values()) {
            if (now - room.updatedAt > EXPIRY_SECONDS) remove(room);
        }
    }

    private void remove(Room room) {
        byHost.remove(room.host, room);
        synchronized (room) {
            for (UUID invitee : room.invited) invites.remove(invitee, room.host);
            room.invited.clear();
            room.players.clear();
        }
    }

    private static void tell(Player player, String miniMessage) {
        if (player != null) player.sendMessage(MINI.deserialize(PREFIX + miniMessage));
    }

    private static String playerName(UUID id) {
        Player player = Bukkit.getPlayer(id);
        return escape(player == null ? "offline player" : player.getName());
    }

    private static String title(String id) {
        if (id == null || id.isBlank()) return "GameCraft";
        return switch (id) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            default -> id.substring(0, 1).toUpperCase(Locale.ROOT) + id.substring(1);
        };
    }

    private static String escape(String text) {
        return text == null ? "" : MINI.escapeTags(text);
    }

    private static String message(Throwable exception) {
        String value = exception.getMessage();
        return MINI.escapeTags(value == null || value.isBlank() ? "unknown error" : value);
    }

    private static final class Room {
        private final UUID host;
        private final String gameId;
        private final int capacity;
        private final String difficulty;
        private final boolean teamMode;
        private final int hostSeat;
        private volatile MatchTimerConfig timerConfig;
        private final LinkedHashSet<UUID> players = new LinkedHashSet<>();
        private final LinkedHashSet<UUID> invited = new LinkedHashSet<>();
        private volatile long updatedAt = Instant.now().getEpochSecond();

        private Room(UUID host, String gameId, int capacity, String difficulty, boolean teamMode, int hostSeat,
                     MatchTimerConfig timerConfig) {
            this.host = host;
            this.gameId = gameId;
            this.capacity = capacity;
            this.difficulty = difficulty;
            this.teamMode = teamMode;
            this.hostSeat = hostSeat;
            this.timerConfig = timerConfig == null ? MatchTimerConfig.unlimited() : timerConfig;
        }
    }
}
