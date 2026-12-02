package io.github.tis199.gamecraft.engine.timer;

import io.github.tis199.gamecraft.api.MatchTimerConfig;

import java.util.Arrays;

/**
 * Deterministic, monotonic wall-clock timer engine for all GameCraft modules.
 *
 * <p>Supports {@link MatchTimerConfig.Mode#UNLIMITED}, {@link MatchTimerConfig.Mode#PER_MOVE},
 * {@link MatchTimerConfig.Mode#PLAYER_CLOCK} (Fischer clock + increment), and
 * {@link MatchTimerConfig.Mode#MATCH_LIMIT}. Safe to drive both from a real 250ms background ticker
 * and deterministically in unit tests via {@link #tick(long)}.</p>
 */
public final class MatchTimer {
    public record TickResult(
            boolean secondChanged,
            boolean timedOutNow,
            int timedOutSeat,
            int warningSeconds,
            boolean urgentTick,
            long remainingMs,
            float progress
    ) {
        public static final TickResult NO_CHANGE = new TickResult(false, false, -1, 0, false, 0L, 1.0f);
    }

    private final MatchTimerConfig config;
    private final int seatCount;
    private final long[] clockMs;
    private final int[] seatWarnedThreshold;
    private long turnRemainingMs;
    private long matchRemainingMs;
    private int activeSeat = -1;
    private boolean running;
    private boolean timedOut;
    private long lastMarkNanos;
    private int lastDisplayedSecond = -1;
    private int turnWarnedThreshold = Integer.MAX_VALUE;
    private int matchWarnedThreshold = Integer.MAX_VALUE;

    public MatchTimer(MatchTimerConfig config, int seatCount) {
        this.config = config == null ? MatchTimerConfig.unlimited() : config;
        this.seatCount = Math.max(1, seatCount);
        this.clockMs = new long[this.seatCount];
        this.seatWarnedThreshold = new int[this.seatCount];
        Arrays.fill(this.seatWarnedThreshold, Integer.MAX_VALUE);
        if (this.config.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) {
            Arrays.fill(this.clockMs, this.config.initialSeconds() * 1000L);
        } else if (this.config.mode() == MatchTimerConfig.Mode.PER_MOVE) {
            this.turnRemainingMs = this.config.moveSeconds() * 1000L;
        } else if (this.config.mode() == MatchTimerConfig.Mode.MATCH_LIMIT) {
            this.matchRemainingMs = this.config.initialSeconds() * 1000L;
        }
        this.lastMarkNanos = System.nanoTime();
    }

    public MatchTimerConfig config() {
        return config;
    }

    public boolean isEnabled() {
        return config.isTimed();
    }

    public synchronized int activeSeat() {
        return activeSeat;
    }

    public synchronized boolean isRunning() {
        return running && isEnabled();
    }

    /**
     * Starts or switches the active turn timer. Resets {@code PER_MOVE} countdown to full duration.
     * In {@code PLAYER_CLOCK} and {@code PER_MOVE} modes, only human turns tick down so bot compute time
     * does not unfairly flag players or cause bot lag timeouts.
     */
    public synchronized void startTurn(int seat, boolean isHumanTurn, long nowNanos) {
        if (!isEnabled()) return;
        flushLocked(nowNanos);
        this.activeSeat = Math.max(0, Math.min(seatCount - 1, seat));
        this.timedOut = false;
        this.lastMarkNanos = nowNanos;
        if (config.mode() == MatchTimerConfig.Mode.PER_MOVE) {
            this.turnRemainingMs = config.moveSeconds() * 1000L;
            this.running = isHumanTurn;
            this.turnWarnedThreshold = Integer.MAX_VALUE;
        } else if (config.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) {
            this.running = isHumanTurn && this.clockMs[this.activeSeat] > 0L;
        } else if (config.mode() == MatchTimerConfig.Mode.MATCH_LIMIT) {
            this.running = this.matchRemainingMs > 0L;
        }
        long rem = currentRemainingLocked();
        this.lastDisplayedSecond = (int) ((rem + 999L) / 1000L);
    }

    /**
     * Grants minimal grace time after an {@code AUTO_MOVE} timeout in {@code PLAYER_CLOCK} mode
     * so a flagged player does not infinite-loop re-flagging every 250ms.
     */
    public synchronized void grantAutoMoveGrace(int seat, long graceMs) {
        if (!isEnabled() || config.mode() != MatchTimerConfig.Mode.PLAYER_CLOCK) return;
        if (seat >= 0 && seat < seatCount && clockMs[seat] <= 0L) {
            clockMs[seat] = Math.max(1_000L, graceMs);
        }
    }

    /** Starts the turn only if not already running for {@code seat} (preserves remaining time during multi-step clicks). */
    public synchronized void ensureTurnRunning(int seat, boolean isHumanTurn, long nowNanos) {
        if (!isEnabled()) return;
        if (this.activeSeat == seat && !this.timedOut && (this.running == (isHumanTurn || config.mode() == MatchTimerConfig.Mode.MATCH_LIMIT))) {
            return;
        }
        startTurn(seat, isHumanTurn, nowNanos);
    }

    /**
     * Records a completed move by {@code seat}, flushing elapsed time and crediting any Fischer increment.
     */
    public synchronized void onMoveCompleted(int seat, long nowNanos) {
        if (!isEnabled()) return;
        flushLocked(nowNanos);
        if (config.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK
                && seat >= 0 && seat < seatCount
                && config.incrementSeconds() > 0
                && clockMs[seat] > 0L) {
            long maxBank = MatchTimerConfig.MAX_INITIAL_SECONDS * 2000L;
            clockMs[seat] = Math.min(maxBank, clockMs[seat] + config.incrementSeconds() * 1000L);
        }
        if (config.mode() != MatchTimerConfig.Mode.MATCH_LIMIT) {
            this.running = false;
        }
        this.lastMarkNanos = nowNanos;
    }

    public synchronized void pause(long nowNanos) {
        if (!isEnabled()) return;
        flushLocked(nowNanos);
        this.running = false;
    }

    /** Advances wall-clock elapsed time and reports whether HUD should refresh or a timeout occurred. */
    public synchronized TickResult tick(long nowNanos) {
        if (!isEnabled() || !running || timedOut) return TickResult.NO_CHANGE;
        flushLocked(nowNanos);
        long remaining = currentRemainingLocked();
        if (remaining <= 0L) {
            timedOut = true;
            running = false;
            int expiredSeat = activeSeat;
            return new TickResult(true, true, expiredSeat, 0, false, 0L, 0.0f);
        }
        int displaySec = (int) ((remaining + 999L) / 1000L);
        if (displaySec == lastDisplayedSecond) {
            return TickResult.NO_CHANGE;
        }
        lastDisplayedSecond = displaySec;
        long totalMs = baselineDurationLocked();
        int prevThreshold = currentWarnedThresholdLocked();
        int warn = 0;
        if (displaySec <= 10 && prevThreshold > 10 && totalMs >= 15_000L) {
            warn = displaySec;
            setWarnedThresholdLocked(10);
        } else if (config.mode() != MatchTimerConfig.Mode.PER_MOVE
                && displaySec <= 30 && prevThreshold > 30 && totalMs >= 90_000L) {
            warn = displaySec;
            setWarnedThresholdLocked(30);
        }
        boolean urgentTick = displaySec >= 1 && displaySec <= 5;
        return new TickResult(true, false, activeSeat, warn, urgentTick, remaining, progressLocked(remaining));
    }

    private int currentWarnedThresholdLocked() {
        return switch (config.mode()) {
            case PER_MOVE -> turnWarnedThreshold;
            case PLAYER_CLOCK -> (activeSeat >= 0 && activeSeat < seatCount) ? seatWarnedThreshold[activeSeat] : Integer.MAX_VALUE;
            case MATCH_LIMIT -> matchWarnedThreshold;
            default -> 0;
        };
    }

    private void setWarnedThresholdLocked(int value) {
        switch (config.mode()) {
            case PER_MOVE -> turnWarnedThreshold = value;
            case PLAYER_CLOCK -> {
                if (activeSeat >= 0 && activeSeat < seatCount) seatWarnedThreshold[activeSeat] = value;
            }
            case MATCH_LIMIT -> matchWarnedThreshold = value;
            default -> { }
        }
    }

    public synchronized long remainingMsForSeat(int seat) {
        return remainingMsForSeat(seat, System.nanoTime());
    }

    public synchronized long remainingMsForSeat(int seat, long nowNanos) {
        if (!isEnabled()) return Long.MAX_VALUE;
        long liveElapsed = livePendingElapsedMs(nowNanos);
        return switch (config.mode()) {
            case PLAYER_CLOCK -> {
                if (seat < 0 || seat >= seatCount) yield 0L;
                long base = clockMs[seat];
                yield (running && seat == activeSeat) ? Math.max(0L, base - liveElapsed) : base;
            }
            case PER_MOVE -> {
                if (seat == activeSeat) {
                    yield running ? Math.max(0L, turnRemainingMs - liveElapsed) : turnRemainingMs;
                }
                yield config.moveSeconds() * 1000L;
            }
            case MATCH_LIMIT -> running ? Math.max(0L, matchRemainingMs - liveElapsed) : matchRemainingMs;
            default -> Long.MAX_VALUE;
        };
    }

    public synchronized long activeRemainingMs() {
        return activeRemainingMs(System.nanoTime());
    }

    public synchronized long activeRemainingMs(long nowNanos) {
        if (!isEnabled()) return Long.MAX_VALUE;
        long liveElapsed = livePendingElapsedMs(nowNanos);
        long base = currentRemainingLocked();
        return running ? Math.max(0L, base - liveElapsed) : base;
    }

    public synchronized float activeProgress() {
        if (!isEnabled()) return 1.0f;
        return progressLocked(activeRemainingMs());
    }

    public synchronized boolean isUrgent() {
        if (!isEnabled() || !running) return false;
        long rem = activeRemainingMs();
        if (config.mode() == MatchTimerConfig.Mode.PER_MOVE) {
            return rem <= 10_000L;
        }
        long threshold = config.initialSeconds() >= 60 ? 15_000L : 10_000L;
        return rem <= threshold;
    }

    /** Formats a compact MiniMessage clock badge for BossBar / ActionBar HUDs (empty when unlimited). */
    public synchronized String formatHudBadge() {
        if (!isEnabled()) return "";
        long rem = activeRemainingMs();
        String timeStr = MatchTimerConfig.formatClock(rem);
        String incSuffix = (config.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK && config.incrementSeconds() > 0)
                ? " <dark_gray>(+" + config.incrementSeconds() + "s)</dark_gray>" : "";
        if (!running) {
            return "<#ADB5BD>⏱ " + timeStr + "</#ADB5BD>" + incSuffix;
        }
        if (rem <= 5_000L) {
            return "<bold><#FF6B6B>⚠ " + timeStr + "!</#FF6B6B></bold>" + incSuffix;
        }
        if (isUrgent()) {
            return "<bold><#FFD43B>⏱ " + timeStr + "</#FFD43B></bold>" + incSuffix;
        }
        return "<#63E6BE>⏱ " + timeStr + "</#63E6BE>" + incSuffix;
    }

    /** Formats a per-seat MiniMessage clock tag for TabList rosters. */
    public synchronized String formatSeatClockMini(int seat) {
        if (!isEnabled()) return "";
        if (config.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) {
            long rem = remainingMsForSeat(seat);
            String str = MatchTimerConfig.formatClock(rem);
            boolean active = running && seat == activeSeat;
            String color = active ? (rem <= 15_000L ? "#FF6B6B" : "#63E6BE") : "#ADB5BD";
            return " <dark_gray>|</dark_gray> <" + color + ">⏱ " + str + "</" + color + ">";
        }
        if (config.mode() == MatchTimerConfig.Mode.PER_MOVE && seat == activeSeat && running) {
            long rem = activeRemainingMs();
            String color = rem <= 10_000L ? "#FF6B6B" : "#FFD43B";
            return " <dark_gray>|</dark_gray> <" + color + ">⏱ " + MatchTimerConfig.formatClock(rem) + "</" + color + ">";
        }
        return "";
    }

    /** Plain-text clock summary suitable for 2D/3D board status lines. */
    public synchronized String formatPlainClocks(String[] seatLabels) {
        if (!isEnabled()) return "";
        if (config.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) {
            StringBuilder sb = new StringBuilder("Clocks: ");
            for (int i = 0; i < seatCount; i++) {
                if (i > 0) sb.append(" • ");
                String label = (seatLabels != null && i < seatLabels.length) ? seatLabels[i] : ("P" + (i + 1));
                sb.append(label).append(' ').append(MatchTimerConfig.formatClock(remainingMsForSeat(i)));
            }
            if (config.incrementSeconds() > 0) sb.append(" (+").append(config.incrementSeconds()).append("s)");
            return sb.toString();
        }
        return "Timer: " + MatchTimerConfig.formatClock(activeRemainingMs()) + " (" + config.compactRuleLabel() + ")";
    }

    private void flushLocked(long nowNanos) {
        if (!running || timedOut) {
            lastMarkNanos = nowNanos;
            return;
        }
        long diffNanos = nowNanos - lastMarkNanos;
        if (diffNanos < 1_000_000L) return;
        long elapsedMs = diffNanos / 1_000_000L;
        lastMarkNanos += elapsedMs * 1_000_000L;
        switch (config.mode()) {
            case PER_MOVE -> turnRemainingMs = Math.max(0L, turnRemainingMs - elapsedMs);
            case PLAYER_CLOCK -> {
                if (activeSeat >= 0 && activeSeat < seatCount) {
                    clockMs[activeSeat] = Math.max(0L, clockMs[activeSeat] - elapsedMs);
                }
            }
            case MATCH_LIMIT -> matchRemainingMs = Math.max(0L, matchRemainingMs - elapsedMs);
            default -> { }
        }
    }

    private long livePendingElapsedMs(long nowNanos) {
        if (!running || timedOut) return 0L;
        long diff = nowNanos - lastMarkNanos;
        return diff > 0L ? diff / 1_000_000L : 0L;
    }

    private long currentRemainingLocked() {
        return switch (config.mode()) {
            case PER_MOVE -> turnRemainingMs;
            case PLAYER_CLOCK -> (activeSeat >= 0 && activeSeat < seatCount) ? clockMs[activeSeat] : 0L;
            case MATCH_LIMIT -> matchRemainingMs;
            default -> Long.MAX_VALUE;
        };
    }

    private long baselineDurationLocked() {
        return switch (config.mode()) {
            case PER_MOVE -> config.moveSeconds() * 1000L;
            case PLAYER_CLOCK, MATCH_LIMIT -> config.initialSeconds() * 1000L;
            default -> 1L;
        };
    }

    private float progressLocked(long remainingMs) {
        long base = Math.max(1L, baselineDurationLocked());
        return Math.max(0.0f, Math.min(1.0f, (float) remainingMs / (float) base));
    }
}
