package io.github.tis199.gamecraft.mod.session;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.mod.ModPlatform;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Platform-neutral {@link GameSession} implementation shared by Fabric &amp; NeoForge servers. */
public final class ModSession implements GameSession {
    private static final String PREFIX =
            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GC</bold></gradient><dark_gray>]</dark_gray> ";

    private final ModSessionManager manager;
    private final ModPlatform platform;
    private final UUID sessionId;
    private final GameModule module;
    private final List<UUID> players;
    private final Map<UUID, String> playerNames;
    private final int totalPlayers;
    private final String difficulty;
    private final GameLocation origin;
    private final boolean computerOpponent;
    private final Map<String, String> properties;
    private final long startedAtMs = System.currentTimeMillis();
    private volatile GameSessionState state = GameSessionState.IN_PROGRESS;

    public ModSession(ModSessionManager manager, ModPlatform platform, UUID sessionId, GameModule module,
                      List<UUID> players, int totalPlayers, String difficulty, GameLocation origin,
                      boolean computerOpponent, Map<String, String> properties) {
        this.manager = manager;
        this.platform = platform;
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
            String name = platform.playerName(id);
            if (name != null && !name.isBlank()) names.put(id, name);
        }
        this.playerNames = Map.copyOf(names);
    }

    @Override public UUID sessionId() { return sessionId; }
    @Override public String moduleId() { return module.descriptor().id(); }
    public GameModule module() { return module; }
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
        String live = platform.playerName(playerId);
        return (live != null && !live.isBlank()) ? live : "Player";
    }

    @Override
    public synchronized void sendAction(GameAction action) {
        if (state != GameSessionState.IN_PROGRESS || !players.contains(action.playerId())) return;
        try {
            module.onPlayerAction(action);
        } catch (RuntimeException exception) {
            platform.logger().log(java.util.logging.Level.WARNING,
                    "Game module '" + moduleId() + "' failed action", exception);
            end(null);
        }
    }

    @Override
    public void broadcastMessage(String message) {
        if (message == null || message.isBlank()) return;
        platform.runMainThread(() -> {
            for (UUID id : players) {
                if (platform.isOnline(id)) platform.sendChat(id, PREFIX + message);
            }
        });
    }

    @Override
    public void sendMessage(UUID playerId, String message) {
        if (playerId == null) {
            broadcastMessage(message);
            return;
        }
        if (message == null || message.isBlank()) return;
        platform.runMainThread(() -> {
            if (platform.isOnline(playerId)) platform.sendChat(playerId, PREFIX + message);
        });
    }

    @Override
    public void broadcastPersonalized(Function<UUID, String> messageForViewer) {
        if (messageForViewer == null) return;
        platform.runMainThread(() -> {
            for (UUID id : players) {
                if (!platform.isOnline(id)) continue;
                String msg = messageForViewer.apply(id);
                if (msg != null && !msg.isBlank()) platform.sendChat(id, PREFIX + msg);
            }
        });
    }

    @Override
    public void notifyToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
        ModBoardService boards = manager.boards();
        if (boards == null) return;
        if (playerId != null) {
            boards.sendToast(playerId, iconModel, titleMini, subtitleMini, frame);
        } else {
            for (UUID memberId : players) {
                boards.sendToast(memberId, iconModel, titleMini, subtitleMini, frame);
            }
        }
    }

    @Override
    public void updateMatchHud(UUID activePlayerId,
                               Function<UUID, String> turnBannerForViewer,
                               Function<UUID, List<String>> rosterLinesForViewer) {
        manager.updateHud(this, activePlayerId, 1.0f, false, turnBannerForViewer, rosterLinesForViewer);
    }

    @Override
    public void updateMatchHud(UUID activePlayerId,
                               float progress,
                               boolean urgent,
                               Function<UUID, String> turnBannerForViewer,
                               Function<UUID, List<String>> rosterLinesForViewer) {
        manager.updateHud(this, activePlayerId, progress, urgent, turnBannerForViewer, rosterLinesForViewer);
    }

    @Override
    public void sendActionBar(UUID playerId, String miniMessage) {
        if (miniMessage == null || miniMessage.isBlank()) return;
        platform.runMainThread(() -> {
            if (playerId != null) {
                if (platform.isOnline(playerId)) platform.sendActionBar(playerId, miniMessage);
            } else {
                for (UUID memberId : players) {
                    if (platform.isOnline(memberId)) platform.sendActionBar(memberId, miniMessage);
                }
            }
        });
    }

    @Override
    public void playSound(UUID playerId, String soundId, float volume, float pitch) {
        if (soundId == null || soundId.isBlank()) return;
        platform.runMainThread(() -> {
            if (playerId != null) {
                if (platform.isOnline(playerId)) platform.playSound(playerId, soundId, volume, pitch);
            } else {
                for (UUID memberId : players) {
                    if (platform.isOnline(memberId)) platform.playSound(memberId, soundId, volume, pitch);
                }
            }
        });
    }

    @Override
    public synchronized void end(UUID winner) {
        end(winner, null);
    }

    @Override
    public synchronized void end(UUID winner, String winnerDisplayName) {
        if (state == GameSessionState.FINISHED || state == GameSessionState.CANCELLED) return;
        state = GameSessionState.FINISHED;
        String gameName = module.descriptor().displayName();
        String resolvedWinner = winner != null ? playerName(winner)
                : (winnerDisplayName != null && !winnerDisplayName.isBlank() ? winnerDisplayName : null);
        String icon = io.github.tis199.gamecraft.mod.furniture.ModFurnitureManager.tableModelFor(moduleId());

        if (resolvedWinner != null) {
            broadcastPersonalized(viewerId -> {
                boolean youWon = viewerId != null && viewerId.equals(winner);
                boolean viewerBedrock = manager.boards() != null && manager.boards().isBedrockPlayer(viewerId);
                String formattedWinner = winner != null
                        ? manager.formatFlaggedPlayer(winner, resolvedWinner, viewerBedrock)
                        : MiniMessageParser.escape(resolvedWinner);
                String who = youWon
                        ? "<bold><#51CF66>You</#51CF66></bold>"
                        : "<bold><#FFD43B>" + formattedWinner + "</#FFD43B></bold>";
                return "<gradient:#FFD43B:#FF922B><bold>🏆 " + MiniMessageParser.escape(gameName)
                        + " Finished!</bold></gradient> <gray>Winner:</gray> " + who;
            });
        }

        long endedAt = System.currentTimeMillis();
        if (!(winner == null && resolvedWinner == null && (endedAt - startedAtMs) < 5_000L)) {
            List<String> participantNames = players.stream().map(this::playerName).toList();
            boolean pvp = !computerOpponent && players.size() >= 2;
            manager.recordMatchOutcome(new ProfileStatsStore.MatchOutcome(
                    sessionId, moduleId(), pvp, winner, resolvedWinner,
                    players, participantNames, Math.max(0L, (endedAt - startedAtMs) / 1000L), endedAt));
        }

        platform.runMainThread(() -> {
            for (UUID playerId : players) {
                if (!platform.isOnline(playerId)) continue;
                boolean isWinner = playerId.equals(winner);
                String main = resolvedWinner == null
                        ? "<gradient:#FFB703:#FB8500><bold>" + MiniMessageParser.escape(gameName) + " Ended</bold></gradient>"
                        : isWinner
                        ? "<gradient:#51CF66:#FFD43B><bold>🏆 Victory!</bold></gradient>"
                        : "<gradient:#FFD43B:#FF922B><bold>Match Over</bold></gradient>";
                String sub = resolvedWinner == null
                        ? "<#ADB5BD>Match concluded • Inventory restored</#ADB5BD>"
                        : isWinner
                        ? "<#51CF66>You won <bold>" + MiniMessageParser.escape(gameName) + "</bold>!</#51CF66>"
                        : "<#FFD43B>" + MiniMessageParser.escape(resolvedWinner) + "</#FFD43B> <#ADB5BD>won " + MiniMessageParser.escape(gameName) + "</#ADB5BD>";
                platform.sendTitle(playerId, main, sub);
                platform.playSound(playerId,
                        isWinner ? "minecraft:ui.toast.challenge_complete" : "minecraft:entity.experience_orb.pickup",
                        0.8f, 1.0f);
                if (manager.boards() != null) {
                    manager.boards().sendToast(playerId, icon,
                            isWinner ? "<#FFD43B><bold>🏆 Victory in " + MiniMessageParser.escape(gameName) + "!</bold></#FFD43B>"
                                    : "<#74C0FC><bold>✦ " + MiniMessageParser.escape(gameName) + " Ended</bold></#74C0FC>",
                            resolvedWinner == null ? "<#ADB5BD>Your inventory was restored</#ADB5BD>"
                                    : isWinner ? "<#51CF66>Congratulations — you won!</#51CF66>"
                                    : "<#FFD43B>Winner: " + MiniMessageParser.escape(resolvedWinner) + "</#FFD43B>",
                            isWinner ? "challenge" : "info");
                }
            }
        });

        try {
            module.onSessionEnd(this);
        } catch (RuntimeException exception) {
            platform.logger().log(java.util.logging.Level.WARNING,
                    "Game module '" + moduleId() + "' failed onSessionEnd", exception);
        } finally {
            manager.notifyMatchEnded(this);
            manager.removeSession(sessionId);
        }
    }

    synchronized void cancel() {
        if (state == GameSessionState.FINISHED || state == GameSessionState.CANCELLED) return;
        state = GameSessionState.CANCELLED;
        try {
            module.onSessionEnd(this);
        } catch (RuntimeException ignored) { }
        finally {
            manager.notifyMatchEnded(this);
            manager.removeSession(sessionId);
        }
    }
}
