package io.github.tis199.gamecraft.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Platform-neutral match timer and timeout policy configuration.
 *
 * <p>Serialized through {@link GameSession#properties()} so Paper, Folia, Fabric, NeoForge,
 * and every downloadable game module share one identical timer model without breaking binary compatibility.</p>
 */
public record MatchTimerConfig(
        Mode mode,
        int initialSeconds,
        int incrementSeconds,
        int moveSeconds,
        TimeoutBehavior timeoutBehavior
) {
    public static final String PROP_MODE = "timer-mode";
    public static final String PROP_INITIAL = "timer-initial";
    public static final String PROP_INCREMENT = "timer-increment";
    public static final String PROP_MOVE = "timer-move";
    public static final String PROP_TIMEOUT = "timer-timeout";

    public static final int MIN_MOVE_SECONDS = 5;
    public static final int MAX_MOVE_SECONDS = 3600;
    public static final int MIN_INITIAL_SECONDS = 10;
    public static final int MAX_INITIAL_SECONDS = 14_400;
    public static final int MIN_INCREMENT_SECONDS = 0;
    public static final int MAX_INCREMENT_SECONDS = 300;

    private static final Pattern CLOCK_PLUS = Pattern.compile("^(\\d+(?:\\.\\d+)?)([ms]?)\\+(\\d+)([ms]?)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MIN_SEC = Pattern.compile("^(\\d+)m(?:(\\d+)s?)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEC_ONLY = Pattern.compile("^(\\d+)s?$", Pattern.CASE_INSENSITIVE);

    public enum Mode {
        UNLIMITED("unlimited"),
        PER_MOVE("per-move"),
        PLAYER_CLOCK("player-clock"),
        MATCH_LIMIT("match-limit");

        private final String id;

        Mode(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Mode parse(String raw) {
            if (raw == null || raw.isBlank()) return UNLIMITED;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "per-move", "move", "turn" -> PER_MOVE;
                case "player-clock", "clock", "fischer" -> PLAYER_CLOCK;
                case "match-limit", "match", "total" -> MATCH_LIMIT;
                default -> UNLIMITED;
            };
        }
    }

    public enum TimeoutBehavior {
        ELIMINATE("eliminate"),
        AUTO_MOVE("auto-move"),
        SKIP_TURN("skip-turn"),
        DRAW_CARD("draw-card");

        private final String id;

        TimeoutBehavior(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static TimeoutBehavior parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            return switch (raw.trim().toLowerCase(Locale.ROOT).replace('_', '-')) {
                case "eliminate", "out", "lose", "forfeit", "flag", "bankrupt" -> ELIMINATE;
                case "auto-move", "auto", "automove", "random", "play" -> AUTO_MOVE;
                case "skip-turn", "skip", "pass" -> SKIP_TURN;
                case "draw-card", "draw", "card", "penalty" -> DRAW_CARD;
                default -> null;
            };
        }
    }

    public record Preset(String id, String label, String shortLabel, MatchTimerConfig config) { }

    public MatchTimerConfig {
        mode = mode == null ? Mode.UNLIMITED : mode;
        timeoutBehavior = timeoutBehavior == null ? TimeoutBehavior.ELIMINATE : timeoutBehavior;
        if (mode == Mode.UNLIMITED) {
            initialSeconds = 0;
            incrementSeconds = 0;
            moveSeconds = 0;
        } else if (mode == Mode.PER_MOVE) {
            initialSeconds = 0;
            incrementSeconds = 0;
            moveSeconds = clamp(moveSeconds, MIN_MOVE_SECONDS, MAX_MOVE_SECONDS);
        } else if (mode == Mode.PLAYER_CLOCK) {
            initialSeconds = clamp(initialSeconds, MIN_INITIAL_SECONDS, MAX_INITIAL_SECONDS);
            incrementSeconds = clamp(incrementSeconds, MIN_INCREMENT_SECONDS, MAX_INCREMENT_SECONDS);
            moveSeconds = 0;
        } else {
            initialSeconds = clamp(initialSeconds, MIN_INITIAL_SECONDS, MAX_INITIAL_SECONDS);
            incrementSeconds = 0;
            moveSeconds = 0;
        }
    }

    public static MatchTimerConfig unlimited() {
        return new MatchTimerConfig(Mode.UNLIMITED, 0, 0, 0, TimeoutBehavior.ELIMINATE);
    }

    public static MatchTimerConfig perMove(int seconds, TimeoutBehavior behavior) {
        return new MatchTimerConfig(Mode.PER_MOVE, 0, 0, seconds,
                behavior == null ? TimeoutBehavior.ELIMINATE : behavior);
    }

    public static MatchTimerConfig playerClock(int initialSeconds, int incrementSeconds, TimeoutBehavior behavior) {
        return new MatchTimerConfig(Mode.PLAYER_CLOCK, initialSeconds, incrementSeconds, 0,
                behavior == null ? TimeoutBehavior.ELIMINATE : behavior);
    }

    public static MatchTimerConfig matchLimit(int initialSeconds, TimeoutBehavior behavior) {
        return new MatchTimerConfig(Mode.MATCH_LIMIT, initialSeconds, 0, 0,
                behavior == null ? TimeoutBehavior.ELIMINATE : behavior);
    }

    public boolean isTimed() {
        return mode != Mode.UNLIMITED;
    }

    public MatchTimerConfig withTimeoutBehavior(String gameId, TimeoutBehavior requested) {
        TimeoutBehavior normalized = normalizeBehavior(gameId, requested);
        return new MatchTimerConfig(mode, initialSeconds, incrementSeconds, moveSeconds, normalized);
    }

    public Map<String, String> toProperties() {
        if (!isTimed()) return Map.of();
        Map<String, String> map = new LinkedHashMap<>();
        map.put(PROP_MODE, mode.id());
        if (initialSeconds > 0) map.put(PROP_INITIAL, Integer.toString(initialSeconds));
        if (incrementSeconds > 0) map.put(PROP_INCREMENT, Integer.toString(incrementSeconds));
        if (moveSeconds > 0) map.put(PROP_MOVE, Integer.toString(moveSeconds));
        map.put(PROP_TIMEOUT, timeoutBehavior.id());
        return Map.copyOf(map);
    }

    public static MatchTimerConfig fromProperties(Map<String, String> properties, String gameId) {
        if (properties == null || properties.isEmpty()) return unlimited();
        Mode mode = Mode.parse(properties.get(PROP_MODE));
        if (mode == Mode.UNLIMITED) return unlimited();
        int initial = parseInt(properties.get(PROP_INITIAL), 0);
        int increment = parseInt(properties.get(PROP_INCREMENT), 0);
        int move = parseInt(properties.get(PROP_MOVE), 0);
        TimeoutBehavior parsedBehavior = TimeoutBehavior.parse(properties.get(PROP_TIMEOUT));
        TimeoutBehavior behavior = normalizeBehavior(gameId, parsedBehavior);
        return switch (mode) {
            case PER_MOVE -> perMove(move > 0 ? move : 30, behavior);
            case PLAYER_CLOCK -> playerClock(initial > 0 ? initial : 300, Math.max(0, increment), behavior);
            case MATCH_LIMIT -> matchLimit(initial > 0 ? initial : 300, behavior);
            default -> unlimited();
        };
    }

    public static boolean supportsPlayerClock(String gameId) {
        String id = normalizeGameId(gameId);
        return id.equals("chess") || id.equals("checkers");
    }

    public static boolean supportsMatchLimit(String gameId) {
        String id = normalizeGameId(gameId);
        return id.equals("sudoku") || id.equals("solitaire");
    }

    public static TimeoutBehavior defaultTimeoutBehavior(String gameId) {
        return switch (normalizeGameId(gameId)) {
            case "uno" -> TimeoutBehavior.DRAW_CARD;
            case "ludo", "monopoly", "blackjack" -> TimeoutBehavior.AUTO_MOVE;
            case "chinese-checkers", "sudoku" -> TimeoutBehavior.SKIP_TURN;
            default -> TimeoutBehavior.ELIMINATE;
        };
    }

    public static List<TimeoutBehavior> supportedTimeoutBehaviors(String gameId) {
        return switch (normalizeGameId(gameId)) {
            case "chess", "checkers" -> List.of(TimeoutBehavior.ELIMINATE, TimeoutBehavior.AUTO_MOVE);
            case "uno" -> List.of(TimeoutBehavior.DRAW_CARD, TimeoutBehavior.ELIMINATE, TimeoutBehavior.AUTO_MOVE);
            case "ludo" -> List.of(TimeoutBehavior.AUTO_MOVE, TimeoutBehavior.SKIP_TURN, TimeoutBehavior.ELIMINATE);
            case "chinese-checkers" -> List.of(TimeoutBehavior.SKIP_TURN, TimeoutBehavior.AUTO_MOVE, TimeoutBehavior.ELIMINATE);
            case "monopoly" -> List.of(TimeoutBehavior.AUTO_MOVE, TimeoutBehavior.SKIP_TURN, TimeoutBehavior.ELIMINATE);
            case "blackjack" -> List.of(TimeoutBehavior.AUTO_MOVE, TimeoutBehavior.ELIMINATE);
            case "sudoku" -> List.of(TimeoutBehavior.SKIP_TURN, TimeoutBehavior.ELIMINATE);
            case "solitaire" -> List.of(TimeoutBehavior.ELIMINATE, TimeoutBehavior.DRAW_CARD);
            default -> List.of(TimeoutBehavior.ELIMINATE, TimeoutBehavior.SKIP_TURN, TimeoutBehavior.AUTO_MOVE);
        };
    }

    public static TimeoutBehavior normalizeBehavior(String gameId, TimeoutBehavior requested) {
        List<TimeoutBehavior> allowed = supportedTimeoutBehaviors(gameId);
        if (requested != null && allowed.contains(requested)) return requested;
        return defaultTimeoutBehavior(gameId);
    }

    public static String timeoutBehaviorLabel(String gameId, TimeoutBehavior behavior) {
        TimeoutBehavior resolved = normalizeBehavior(gameId, behavior);
        String id = normalizeGameId(gameId);
        return switch (resolved) {
            case ELIMINATE -> switch (id) {
                case "chess" -> "Flag / Lose on Time";
                case "checkers" -> "Lose on Time";
                case "monopoly" -> "Bankrupt / Out";
                case "blackjack" -> "Fold / Sit Out";
                case "solitaire" -> "Time's Up (End)";
                default -> "Player is Out";
            };
            case DRAW_CARD -> id.equals("solitaire") ? "Auto-Draw Stock" : "Draw Card & Skip";
            case SKIP_TURN -> id.equals("monopoly") ? "Skip / End Turn" : "Skip Turn";
            case AUTO_MOVE -> switch (id) {
                case "uno" -> "Auto-Play / Draw";
                case "ludo" -> "Auto-Roll / Move";
                case "monopoly" -> "Auto-Act & End Turn";
                case "blackjack" -> "Auto-Stand / Min Bet";
                case "chinese-checkers" -> "Auto-Move Marble";
                default -> "Auto-Play Move";
            };
        };
    }

    public static List<Preset> presetsForGame(String gameId) {
        String id = normalizeGameId(gameId);
        TimeoutBehavior def = defaultTimeoutBehavior(id);
        List<Preset> list = new ArrayList<>();
        list.add(new Preset("unlimited", "∞ Unlimited Time", "∞ Unlimited", unlimited()));
        switch (id) {
            case "chess" -> {
                list.add(new Preset("clock-60-0", "⚡ Bullet 1+0 (1m)", "1+0", playerClock(60, 0, def)));
                list.add(new Preset("clock-120-1", "⚡ Bullet 2+1 (2m +1s)", "2+1", playerClock(120, 1, def)));
                list.add(new Preset("clock-180-0", "🔥 Blitz 3+0 (3m)", "3+0", playerClock(180, 0, def)));
                list.add(new Preset("clock-180-2", "🔥 Blitz 3+2 (3m +2s)", "3+2", playerClock(180, 2, def)));
                list.add(new Preset("clock-300-0", "🔥 Blitz 5+0 (5m)", "5+0", playerClock(300, 0, def)));
                list.add(new Preset("clock-300-3", "🔥 Blitz 5+3 (5m +3s)", "5+3", playerClock(300, 3, def)));
                list.add(new Preset("clock-600-0", "⏱ Rapid 10+0 (10m)", "10+0", playerClock(600, 0, def)));
                list.add(new Preset("clock-600-5", "⏱ Rapid 10+5 (10m +5s)", "10+5", playerClock(600, 5, def)));
                list.add(new Preset("clock-900-10", "⏱ Rapid 15+10 (15m +10s)", "15+10", playerClock(900, 10, def)));
                list.add(new Preset("clock-1800-0", "🏛 Classical 30+0 (30m)", "30+0", playerClock(1800, 0, def)));
                list.add(new Preset("move-30", "⏳ 30s / Move", "30s/move", perMove(30, def)));
                list.add(new Preset("move-60", "⏳ 60s / Move", "60s/move", perMove(60, def)));
            }
            case "checkers" -> {
                list.add(new Preset("clock-180-2", "🔥 Blitz 3+2 (3m +2s)", "3+2", playerClock(180, 2, def)));
                list.add(new Preset("clock-300-3", "🔥 Blitz 5+3 (5m +3s)", "5+3", playerClock(300, 3, def)));
                list.add(new Preset("clock-600-5", "⏱ Rapid 10+5 (10m +5s)", "10+5", playerClock(600, 5, def)));
                list.add(new Preset("move-15", "⚡ Fast 15s / Move", "15s/move", perMove(15, def)));
                list.add(new Preset("move-30", "⏱ Classic 30s / Move", "30s/move", perMove(30, def)));
                list.add(new Preset("move-45", "⏳ Standard 45s / Move", "45s/move", perMove(45, def)));
                list.add(new Preset("move-60", "☕ Relaxed 60s / Move", "60s/move", perMove(60, def)));
            }
            case "uno", "ludo", "blackjack" -> {
                list.add(new Preset("move-15", "⚡ Blitz 15s / Turn", "15s/turn", perMove(15, def)));
                list.add(new Preset("move-20", "🔥 Fast 20s / Turn", "20s/turn", perMove(20, def)));
                list.add(new Preset("move-30", "⏱ Classic 30s / Turn", "30s/turn", perMove(30, def)));
                list.add(new Preset("move-45", "⏳ Relaxed 45s / Turn", "45s/turn", perMove(45, def)));
                list.add(new Preset("move-60", "☕ Casual 60s / Turn", "60s/turn", perMove(60, def)));
            }
            case "chinese-checkers", "monopoly" -> {
                list.add(new Preset("move-20", "⚡ Fast 20s / Turn", "20s/turn", perMove(20, def)));
                list.add(new Preset("move-30", "⏱ Classic 30s / Turn", "30s/turn", perMove(30, def)));
                list.add(new Preset("move-45", "⏳ Standard 45s / Turn", "45s/turn", perMove(45, def)));
                list.add(new Preset("move-60", "☕ Relaxed 60s / Turn", "60s/turn", perMove(60, def)));
                list.add(new Preset("move-90", "🏛 Strategic 90s / Turn", "90s/turn", perMove(90, def)));
            }
            case "sudoku" -> {
                list.add(new Preset("move-20", "⚡ Fast 20s / Move", "20s/move", perMove(20, def)));
                list.add(new Preset("move-30", "⏱ Classic 30s / Move", "30s/move", perMove(30, def)));
                list.add(new Preset("move-45", "⏳ Relaxed 45s / Move", "45s/move", perMove(45, def)));
                list.add(new Preset("move-60", "☕ Casual 60s / Move", "60s/move", perMove(60, def)));
                list.add(new Preset("match-300", "🔥 5m Puzzle Limit", "5m Limit", matchLimit(300, TimeoutBehavior.ELIMINATE)));
                list.add(new Preset("match-600", "⏱ 10m Puzzle Limit", "10m Limit", matchLimit(600, TimeoutBehavior.ELIMINATE)));
                list.add(new Preset("match-900", "⏳ 15m Puzzle Limit", "15m Limit", matchLimit(900, TimeoutBehavior.ELIMINATE)));
            }
            case "solitaire" -> {
                list.add(new Preset("match-180", "⚡ 3m Challenge", "3m Limit", matchLimit(180, TimeoutBehavior.ELIMINATE)));
                list.add(new Preset("match-300", "🔥 5m Challenge", "5m Limit", matchLimit(300, TimeoutBehavior.ELIMINATE)));
                list.add(new Preset("match-600", "⏱ 10m Challenge", "10m Limit", matchLimit(600, TimeoutBehavior.ELIMINATE)));
                list.add(new Preset("move-15", "⚡ 15s / Move", "15s/move", perMove(15, def)));
                list.add(new Preset("move-30", "⏱ 30s / Move", "30s/move", perMove(30, def)));
            }
            default -> {
                list.add(new Preset("move-15", "⚡ 15s / Move", "15s/move", perMove(15, def)));
                list.add(new Preset("move-30", "⏱ 30s / Move", "30s/move", perMove(30, def)));
                list.add(new Preset("move-60", "⏳ 60s / Move", "60s/move", perMove(60, def)));
            }
        }
        return List.copyOf(list);
    }

    /**
     * Parses a preset ID or custom human time specification such as {@code unlimited}, {@code 5+3},
     * {@code 3+2}, {@code 90s+2s}, {@code 30s}, {@code 1m30s}, {@code 10m}, {@code clock-300-3},
     * {@code move-45}, or {@code match-600}.
     */
    public static MatchTimerConfig parseSpec(String gameId, String rawSpec, TimeoutBehavior requestedBehavior) {
        TimeoutBehavior behavior = normalizeBehavior(gameId, requestedBehavior);
        if (rawSpec == null || rawSpec.isBlank()) return unlimited();
        String s = rawSpec.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        if (s.equals("unlimited") || s.equals("off") || s.equals("none") || s.equals("0") || s.equals("inf") || s.equals("infinity")) {
            return unlimited();
        }
        String normGame = normalizeGameId(gameId);
        if (s.startsWith("clock:") || s.startsWith("clock-")) {
            if (!normGame.isEmpty() && !supportsPlayerClock(normGame)) {
                throw new IllegalArgumentException("Player clock timers are only supported for Chess and Checkers. Try e.g. 30s or move-30.");
            }
            String[] parts = s.split("[:-]", -1);
            if (parts.length < 2 || parts.length > 3 || parts[1].isEmpty() || (parts.length == 3 && parts[2].isEmpty())) {
                throw new IllegalArgumentException("Invalid clock format. Try e.g. 5+3, 10+5, or clock-300-3.");
            }
            long init = parseBoundedLong(parts[1], MIN_INITIAL_SECONDS, MAX_INITIAL_SECONDS, "Clock time must be between 10s and 240m (4 hours).");
            long inc = parts.length == 3
                    ? parseBoundedLong(parts[2], MIN_INCREMENT_SECONDS, MAX_INCREMENT_SECONDS, "Increment must be between 0s and 300s.")
                    : 0L;
            return playerClock((int) init, (int) inc, behavior);
        }
        if (s.startsWith("move:") || s.startsWith("move-")) {
            long sec = parseBoundedLong(s.substring(5), MIN_MOVE_SECONDS, MAX_MOVE_SECONDS, "Time per move must be between 5s and 3600s.");
            return perMove((int) sec, behavior);
        }
        if (s.startsWith("match:") || s.startsWith("match-")) {
            long sec = parseBoundedLong(s.substring(6), MIN_INITIAL_SECONDS, MAX_INITIAL_SECONDS, "Match limit must be between 10s and 240m (4 hours).");
            return matchLimit((int) sec, TimeoutBehavior.ELIMINATE);
        }

        Matcher plus = CLOCK_PLUS.matcher(s);
        if (plus.matches()) {
            if (!normGame.isEmpty() && !supportsPlayerClock(normGame)) {
                throw new IllegalArgumentException("Player clock timers (like 5+3) are only supported for Chess and Checkers. Try e.g. 30s.");
            }
            double mainVal;
            long incVal;
            try {
                mainVal = Double.parseDouble(plus.group(1));
                incVal = Long.parseLong(plus.group(3));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Clock time values are out of range.");
            }
            if (!Double.isFinite(mainVal) || mainVal < 0.0 || mainVal > MAX_INITIAL_SECONDS) {
                throw new IllegalArgumentException("Clock time must be between 10s and 240m (4 hours).");
            }
            String mainUnit = plus.group(2);
            String incUnit = plus.group(4);
            long initSec = mainUnit.equals("s") ? Math.round(mainVal) : Math.round(mainVal * 60.0);
            if (incVal < 0L || incVal > MAX_INCREMENT_SECONDS) {
                throw new IllegalArgumentException("Increment must be between 0s and 300s.");
            }
            long incSec = incUnit.equals("m") ? incVal * 60L : incVal;
            if (initSec < MIN_INITIAL_SECONDS || initSec > MAX_INITIAL_SECONDS) {
                throw new IllegalArgumentException("Clock time must be between 10s and 240m (4 hours).");
            }
            if (incSec < MIN_INCREMENT_SECONDS || incSec > MAX_INCREMENT_SECONDS) {
                throw new IllegalArgumentException("Increment must be between 0s and 300s.");
            }
            return playerClock((int) initSec, (int) incSec, behavior);
        }

        Matcher ms = MIN_SEC.matcher(s);
        if (ms.matches()) {
            long mins;
            long secs;
            try {
                mins = Long.parseLong(ms.group(1));
                secs = ms.group(2) != null ? Long.parseLong(ms.group(2)) : 0L;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Timer duration is out of range.");
            }
            if (mins > MAX_INITIAL_SECONDS || secs > MAX_INITIAL_SECONDS) {
                throw new IllegalArgumentException("Timer duration is out of range.");
            }
            long totalSec = mins * 60L + secs;
            if (supportsPlayerClock(normGame) && secs == 0L && totalSec >= 60L) {
                if (totalSec > MAX_INITIAL_SECONDS) {
                    throw new IllegalArgumentException("Clock time must be at most 240 minutes.");
                }
                return playerClock((int) totalSec, 0, behavior);
            }
            if (supportsMatchLimit(normGame) && totalSec >= 60L) {
                if (totalSec > MAX_INITIAL_SECONDS) {
                    throw new IllegalArgumentException("Match limit must be at most 240 minutes.");
                }
                return matchLimit((int) totalSec, TimeoutBehavior.ELIMINATE);
            }
            if (totalSec < MIN_MOVE_SECONDS || totalSec > MAX_MOVE_SECONDS) {
                throw new IllegalArgumentException("Time per move must be between 5s and 60m.");
            }
            return perMove((int) totalSec, behavior);
        }

        Matcher secOnly = SEC_ONLY.matcher(s);
        if (secOnly.matches()) {
            long secs = parseBoundedLong(secOnly.group(1), MIN_MOVE_SECONDS, MAX_MOVE_SECONDS, "Time per move must be between 5s and 3600s.");
            return perMove((int) secs, behavior);
        }

        throw new IllegalArgumentException("Invalid timer '" + rawSpec + "'. Examples: unlimited, 5+3, 3+2, 30s, 1m30s, 10m.");
    }

    public String compactRuleLabel() {
        return switch (mode) {
            case UNLIMITED -> "∞ Unlimited";
            case PER_MOVE -> formatCompactDuration(moveSeconds) + "/move";
            case PLAYER_CLOCK -> {
                String base = (initialSeconds % 60 == 0)
                        ? Integer.toString(initialSeconds / 60)
                        : initialSeconds + "s";
                yield base + "+" + incrementSeconds;
            }
            case MATCH_LIMIT -> formatCompactDuration(initialSeconds) + " limit";
        };
    }

    public String summaryLabel(String gameId) {
        if (!isTimed()) return "∞ Unlimited";
        if (mode == Mode.MATCH_LIMIT) {
            return compactRuleLabel() + " • " + timeoutBehaviorLabel(gameId, TimeoutBehavior.ELIMINATE);
        }
        return compactRuleLabel() + " • " + timeoutBehaviorLabel(gameId, timeoutBehavior);
    }

    public static String formatClock(long remainingMs) {
        long totalSec = Math.max(0L, (remainingMs + 999L) / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.ROOT, "%d:%02d", mins, secs);
    }

    public static String formatCompactDuration(int seconds) {
        if (seconds % 60 == 0 && seconds >= 60) {
            return (seconds / 60) + "m";
        }
        if (seconds >= 60) {
            return (seconds / 60) + "m" + (seconds % 60) + "s";
        }
        return seconds + "s";
    }

    private static String normalizeGameId(String gameId) {
        return gameId == null ? "" : gameId.trim().toLowerCase(Locale.ROOT);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long parseBoundedLong(String raw, long min, long max, String rangeMessage) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(rangeMessage);
        }
        try {
            long val = Long.parseLong(raw.trim());
            if (val < min || val > max) {
                throw new IllegalArgumentException(rangeMessage);
            }
            return val;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(rangeMessage);
        }
    }
}
