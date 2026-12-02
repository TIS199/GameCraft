package io.github.tis199.gamecraft.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

public interface GameSession {
    UUID sessionId();

    String moduleId();

    List<UUID> players();

    /** Total seats in the game, including computer-controlled seats. */
    int totalPlayers();

    String difficulty();

    GameLocation origin();

    boolean isComputerOpponent();

    /** Immutable launch options chosen in the room lobby (for example Ludo teams or seat order). */
    default Map<String, String> properties() {
        return Map.of();
    }

    GameSessionState state();

    void sendAction(GameAction action);

    void broadcastMessage(String message);

    /** Sends a private MiniMessage to a single participant (or broadcasts when playerId is null). */
    default void sendMessage(UUID playerId, String message) {
        if (playerId == null) {
            broadcastMessage(message);
        }
    }

    /** Sends a viewer-personalized MiniMessage to each human participant in this session. */
    default void broadcastPersonalized(Function<UUID, String> messageForViewer) {
        if (messageForViewer == null) return;
        if (players().isEmpty()) {
            broadcastMessage(messageForViewer.apply(null));
            return;
        }
        for (UUID playerId : players()) {
            String msg = messageForViewer.apply(playerId);
            if (msg != null && !msg.isBlank()) {
                sendMessage(playerId, msg);
            }
        }
    }

    /** Resolves the display name of a human participant in this session. */
    default String playerName(UUID playerId) {
        if (playerId == null) return "Computer";
        int idx = players().indexOf(playerId);
        return idx >= 0 ? "Player " + (idx + 1) : "Player";
    }

    /** Returns the 0-based seat index assigned to {@code playerId}, or {@code -1} if not seated in this match. */
    default int seatOf(UUID playerId) {
        if (playerId == null) return -1;
        int playerIndex = players().indexOf(playerId);
        if (playerIndex < 0) return -1;
        String order = properties().get("human-seat-order");
        if (order == null || order.isBlank()) {
            return playerIndex;
        }
        String[] seats = order.split(",");
        if (playerIndex < seats.length) {
            try {
                int parsed = Integer.parseInt(seats[playerIndex].trim());
                int maxSeat = Math.max(0, totalPlayers() - 1);
                if (parsed >= 0 && parsed <= maxSeat) {
                    return parsed;
                }
                return Math.min(playerIndex, maxSeat);
            } catch (NumberFormatException ignored) {
                return playerIndex;
            }
        }
        return playerIndex;
    }

    /** Displays an in-game toast notification to a specific participant, or all participants when playerId is null. */
    default void notifyToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {
        // Optional UI hook implemented by Paper sessions; no-op in headless tests.
    }

    /** Updates the live match BossBar and TabList roster for each participant. */
    default void updateMatchHud(UUID activePlayerId,
                                Function<UUID, String> turnBannerForViewer,
                                Function<UUID, List<String>> rosterLinesForViewer) {
        // Optional UI hook implemented by Paper/Mod sessions; no-op in headless tests.
    }

    /** Updates the live match BossBar with explicit progress (0.0–1.0) and urgency highlight, plus TabList roster. */
    default void updateMatchHud(UUID activePlayerId,
                                float progress,
                                boolean urgent,
                                Function<UUID, String> turnBannerForViewer,
                                Function<UUID, List<String>> rosterLinesForViewer) {
        updateMatchHud(activePlayerId, turnBannerForViewer, rosterLinesForViewer);
    }

    /** Sends a MiniMessage action bar message to a participant (or all participants when playerId is null). */
    default void sendActionBar(UUID playerId, String miniMessage) {
        // Optional UI hook implemented by Paper/Mod sessions; no-op in headless tests.
    }

    /** Plays a Minecraft sound event to a participant (or all participants when playerId is null). */
    default void playSound(UUID playerId, String soundId, float volume, float pitch) {
        // Optional audio hook implemented by Paper/Mod sessions; no-op in headless tests.
    }

    void end(UUID winner);

    /** Ends the session with an explicit winner display label (used for named bots or team victories). */
    default void end(UUID winner, String winnerDisplayName) {
        end(winner);
    }
}
