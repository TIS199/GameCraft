package io.github.tis199.gamecraft.paper.session;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameScheduler;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Thread-safe session shell with cached player identities, personalized messaging, HUD, and Toasts. */
public final class GameSessionImpl implements GameSession {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final String PREFIX =
            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GC</bold></gradient><dark_gray>]</dark_gray> ";
    private static final Sound WIN_SOUND = Sound.sound(Key.key("minecraft:ui.toast.challenge_complete"), Sound.Source.MASTER, 0.8f, 1.0f);
    private static final Sound END_SOUND = Sound.sound(Key.key("minecraft:entity.experience_orb.pickup"), Sound.Source.MASTER, 0.7f, 0.9f);
    private static final Title.Times RESULT_TIMES = Title.Times.times(
            Duration.ofMillis(250), Duration.ofSeconds(3), Duration.ofMillis(500));

    private final UUID sessionId;
    private final GameModule module;
    private final List<UUID> players;
    private final Map<UUID, String> playerNames;
    private final int totalPlayers;
    private final String difficulty;
    private final GameLocation origin;
    private final boolean computerOpponent;
    private final Map<String, String> properties;
    private final GameScheduler scheduler;
    private final GameSessionManagerImpl manager;
    private final long startedAtMs = System.currentTimeMillis();
    private volatile GameSessionState state = GameSessionState.IN_PROGRESS;

    public GameSessionImpl(GameSessionManagerImpl manager, GameScheduler scheduler, UUID sessionId,
                           GameModule module, List<UUID> players, int totalPlayers, String difficulty,
                           GameLocation origin, boolean computerOpponent, Map<String, String> properties) {
        this.manager = manager;
        this.scheduler = scheduler;
        this.sessionId = sessionId;
        this.module = module;
        this.players = List.copyOf(players);
        this.totalPlayers = totalPlayers;
        this.difficulty = difficulty;
        this.origin = origin;
        this.computerOpponent = computerOpponent;
        this.properties = Map.copyOf(properties);

        Map<UUID, String> names = new HashMap<>();
        for (UUID id : this.players) {
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                names.put(id, online.getName());
            } else {
                OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
                if (offline.getName() != null && !offline.getName().isBlank()) {
                    names.put(id, offline.getName());
                }
            }
        }
        this.playerNames = Map.copyOf(names);
    }

    @Override public UUID sessionId() { return sessionId; }
    @Override public String moduleId() { return module.descriptor().id(); }
    @Override public List<UUID> players() { return players; }
    @Override public int totalPlayers() { return totalPlayers; }
    @Override public String difficulty() { return difficulty; }
    @Override public GameLocation origin() { return origin; }
    @Override public boolean isComputerOpponent() { return computerOpponent; }
    @Override public Map<String, String> properties() { return properties; }
    @Override public GameSessionState state() { return state; }

    @Override
    public String playerName(UUID playerId) {
        if (playerId == null) return "Computer";
        String cached = playerNames.get(playerId);
        if (cached != null && !cached.isBlank()) return cached;
        Player online = Bukkit.getPlayer(playerId);
        return online != null ? online.getName() : "Player";
    }

    @Override
    public synchronized void sendAction(GameAction action) {
        if (state != GameSessionState.IN_PROGRESS || !players.contains(action.playerId())) {
            return;
        }
        try {
            module.onPlayerAction(action);
        } catch (RuntimeException exception) {
            manager.logModuleFailure(moduleId(), "process player action", exception);
            end(null);
        }
    }

    @Override
    public void broadcastMessage(String message) {
        var component = MINI.deserialize(PREFIX + message);
        for (UUID playerId : players) {
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null && player.isOnline()) {
                    player.sendMessage(component);
                }
            }, () -> { });
        }
    }

    @Override
    public void sendMessage(UUID playerId, String message) {
        if (playerId == null) {
            broadcastMessage(message);
            return;
        }
        var component = MINI.deserialize(PREFIX + message);
        scheduler.runForEntity(playerId, () -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline()) {
                player.sendMessage(component);
            }
        }, () -> { });
    }

    @Override
    public void broadcastPersonalized(Function<UUID, String> messageForViewer) {
        if (messageForViewer == null) return;
        for (UUID playerId : players) {
            String msg = messageForViewer.apply(playerId);
            if (msg == null || msg.isBlank()) continue;
            var component = MINI.deserialize(PREFIX + msg);
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null && player.isOnline()) {
                    player.sendMessage(component);
                }
            }, () -> { });
        }
    }

    @Override
    public void notifyToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
        MatchHudService hud = manager.hudService();
        if (hud == null) return;
        if (playerId != null) {
            hud.sendToast(playerId, iconModel, titleMini, subtitleMini, frame);
        } else {
            for (UUID memberId : players) {
                hud.sendToast(memberId, iconModel, titleMini, subtitleMini, frame);
            }
        }
    }

    @Override
    public void updateMatchHud(UUID activePlayerId,
                               Function<UUID, String> turnBannerForViewer,
                               Function<UUID, List<String>> rosterLinesForViewer) {
        updateMatchHud(activePlayerId, 1.0f, false, turnBannerForViewer, rosterLinesForViewer);
    }

    @Override
    public void updateMatchHud(UUID activePlayerId,
                               float progress,
                               boolean urgent,
                               Function<UUID, String> turnBannerForViewer,
                               Function<UUID, List<String>> rosterLinesForViewer) {
        MatchHudService hud = manager.hudService();
        if (hud != null) {
            hud.updateSessionHud(this, activePlayerId, progress, urgent, turnBannerForViewer, rosterLinesForViewer);
        }
    }

    @Override
    public void sendActionBar(UUID playerId, String miniMessage) {
        if (miniMessage == null || miniMessage.isBlank()) return;
        Component bar = MINI.deserialize(miniMessage);
        if (playerId != null) {
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null && player.isOnline()) player.sendActionBar(bar);
            }, () -> { });
        } else {
            for (UUID memberId : players) {
                scheduler.runForEntity(memberId, () -> {
                    Player player = Bukkit.getPlayer(memberId);
                    if (player != null && player.isOnline()) player.sendActionBar(bar);
                }, () -> { });
            }
        }
    }

    @Override
    public void playSound(UUID playerId, String soundId, float volume, float pitch) {
        if (soundId == null || soundId.isBlank()) return;
        Sound sound;
        try {
            sound = Sound.sound(Key.key(soundId), Sound.Source.MASTER, volume, pitch);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        if (playerId != null) {
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null && player.isOnline()) player.playSound(sound);
            }, () -> { });
        } else {
            for (UUID memberId : players) {
                scheduler.runForEntity(memberId, () -> {
                    Player player = Bukkit.getPlayer(memberId);
                    if (player != null && player.isOnline()) player.playSound(sound);
                }, () -> { });
            }
        }
    }

    @Override
    public synchronized void end(UUID winner) {
        end(winner, null);
    }

    @Override
    public synchronized void end(UUID winner, String winnerDisplayName) {
        if (state == GameSessionState.FINISHED || state == GameSessionState.CANCELLED) {
            return;
        }
        state = GameSessionState.FINISHED;
        String gameName = module.descriptor().displayName();
        String resolvedWinner = winner != null ? playerName(winner)
                : (winnerDisplayName != null && !winnerDisplayName.isBlank() ? winnerDisplayName : null);
        String gameIcon = ModFurnitureManager.modelId("table", moduleId().toLowerCase(Locale.ROOT));

        if (resolvedWinner != null) {
            broadcastPersonalized(viewerId -> {
                boolean youWon = viewerId != null && viewerId.equals(winner);
                String formattedWinner = winner != null
                        ? manager.formatFlaggedPlayerForViewer(winner, resolvedWinner, viewerId)
                        : MINI.escapeTags(resolvedWinner);
                String who = youWon
                        ? "<bold><#51CF66>You</#51CF66></bold>"
                        : "<bold><#FFD43B>" + formattedWinner + "</#FFD43B></bold>";
                return "<gradient:#FFD43B:#FF922B><bold>🏆 " + MINI.escapeTags(gameName) + " Finished!</bold></gradient> "
                        + "<gray>Winner:</gray> " + who;
            });
        }

        recordMatchOutcome(winner, resolvedWinner);

        for (UUID playerId : players) {
            boolean isWinner = playerId.equals(winner);
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null || !player.isOnline()) return;
                Component main = resolvedWinner == null
                        ? MINI.deserialize("<gradient:#FFB703:#FB8500><bold>" + MINI.escapeTags(gameName) + " Ended</bold></gradient>")
                        : isWinner
                        ? MINI.deserialize("<gradient:#51CF66:#FFD43B><bold>🏆 Victory!</bold></gradient>")
                        : MINI.deserialize("<gradient:#FFD43B:#FF922B><bold>Match Over</bold></gradient>");
                Component sub = resolvedWinner == null
                        ? MINI.deserialize("<#ADB5BD>Match concluded • Inventory restored</#ADB5BD>")
                        : isWinner
                        ? MINI.deserialize("<#51CF66>You won <bold>" + MINI.escapeTags(gameName) + "</bold>!</#51CF66>")
                        : MINI.deserialize("<#FFD43B>" + MINI.escapeTags(resolvedWinner) + "</#FFD43B> <#ADB5BD>won " + MINI.escapeTags(gameName) + "</#ADB5BD>");
                player.showTitle(Title.title(main, sub, RESULT_TIMES));
                player.playSound(isWinner ? WIN_SOUND : END_SOUND);

                MatchHudService hud = manager.hudService();
                if (hud != null) {
                    hud.sendToast(playerId, gameIcon,
                            isWinner ? "<#FFD43B><bold>🏆 Victory in " + MINI.escapeTags(gameName) + "!</bold></#FFD43B>"
                                    : "<#74C0FC><bold>✦ " + MINI.escapeTags(gameName) + " Ended</bold></#74C0FC>",
                            resolvedWinner == null ? "<#ADB5BD>Your inventory was restored</#ADB5BD>"
                                    : isWinner ? "<#51CF66>Congratulations — you won!</#51CF66>"
                                    : "<#FFD43B>Winner: " + MINI.escapeTags(resolvedWinner) + "</#FFD43B>",
                            isWinner ? "challenge" : "info");
                }
            }, () -> { });
        }
        try {
            module.onSessionEnd(this);
        } catch (RuntimeException exception) {
            manager.logModuleFailure(moduleId(), "end session", exception);
        } finally {
            if (manager.matchChatService() != null) manager.matchChatService().onMatchEnd(this);
            if (manager.hudService() != null) manager.hudService().clearSession(this);
            manager.removeSession(sessionId);
        }
    }

    private void recordMatchOutcome(UUID winner, String resolvedWinner) {
        if (manager.storage() == null || players.isEmpty()) return;
        long endedAtMs = System.currentTimeMillis();
        // Skip ultra-short aborted matches with no winner so accidental instant cancels don't skew stats
        if (winner == null && resolvedWinner == null && (endedAtMs - startedAtMs) < 5_000L) {
            return;
        }
        List<String> participantNames = players.stream().map(this::playerName).toList();
        boolean pvp = !computerOpponent && players.size() >= 2;
        long durationSeconds = Math.max(0L, (endedAtMs - startedAtMs) / 1000L);
        String resolvedWorldName = "";
        if (manager.plugin() != null) {
            org.bukkit.World world = Bukkit.getWorld(origin.worldId());
            if (world != null) {
                resolvedWorldName = manager.plugin().worldService() != null
                        ? manager.plugin().worldService().worldAlias(world)
                        : world.getName();
            }
        }
        final String worldNameSnapshot = resolvedWorldName;
        manager.storage().recordMatch(new ProfileStatsStore.MatchOutcome(
                sessionId, moduleId(), pvp, winner, resolvedWinner,
                players, participantNames, durationSeconds, endedAtMs)).thenRun(() -> {
            var discord = manager.plugin() != null ? manager.plugin().discordSrv() : null;
            if (discord == null || !discord.isHooked()) return;
            if (winner != null) {
                manager.storage().loadPlayerStats(winner, moduleId()).thenAccept(opt -> {
                    int elo = opt.map(ProfileStatsStore.PlayerGameStats::eloRating).orElse(1000);
                    int streak = opt.map(ProfileStatsStore.PlayerGameStats::winStreak).orElse(1);
                    discord.announceMatchEnd(this, winner, resolvedWinner, durationSeconds, elo, streak, worldNameSnapshot);
                });
            } else {
                discord.announceMatchEnd(this, null, resolvedWinner, durationSeconds, 1000, 0, worldNameSnapshot);
            }
        });
    }

    synchronized void cancel() {
        if (state == GameSessionState.FINISHED || state == GameSessionState.CANCELLED) {
            return;
        }
        state = GameSessionState.CANCELLED;
        try {
            module.onSessionEnd(this);
        } catch (RuntimeException exception) {
            manager.logModuleFailure(moduleId(), "cancel session", exception);
        } finally {
            if (manager.matchChatService() != null) manager.matchChatService().onMatchEnd(this);
            if (manager.hudService() != null) manager.hudService().clearSession(this);
            manager.removeSession(sessionId);
        }
    }
}
