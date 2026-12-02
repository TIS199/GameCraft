package io.github.tis199.gamecraft.engine.module;

import io.github.tis199.gamecraft.api.GameCraftServices;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Platform-neutral world-scene, normalized-action, seat-identity, timer, HUD, and toast helpers for game modules. */
public abstract class AbstractGameModule implements GameModule {
    private static final String[] BOT_PERSONAS = {
            "Atlas", "Nova", "Orion", "Vega", "Lyra", "Draco", "Echo", "Zephyr", "Sol", "Cosmo"
    };
    private static final ScheduledExecutorService TIMER_POOL = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "GameCraft-Match-Timer");
        t.setDaemon(true);
        return t;
    });
    private static final ThreadLocal<Deque<Runnable>> SYNC_TRAMPOLINE = new ThreadLocal<>();

    protected GameCraftServices services;
    private final Map<UUID, ScheduledFuture<?>> activeTimerTasks = new ConcurrentHashMap<>();
    private final Map<UUID, ScheduledFuture<?>> activeDelayTasks = new ConcurrentHashMap<>();

    @Override
    public String author() {
        return "TIS199";
    }

    @Override
    public void onLoad(GameModuleContext context) {
        services = context.services();
    }

    protected boolean isInactive(GameSession session) {
        return session == null || session.state() != GameSessionState.IN_PROGRESS;
    }

    protected void openMenu(GameSession session, UUID playerId, String title,
                            List<MenuOption> options, String actionType) {
        if (playerId == null) return;
        renderScene(session, playerId, title, options, actionType);
    }

    /** Publishes authoritative board state to the installed GameCraft client renderer. */
    protected void renderScene(GameSession session, String title, List<MenuOption> options, String actionType) {
        renderScene(session, null, title, options, actionType);
    }

    protected void renderScene(GameSession session, UUID privatePlayerId, String title,
                               List<MenuOption> options, String actionType) {
        services.boards().publish(session, privatePlayerId, title, options, actionType);
    }

    protected void closeScene(GameSession session) {
        if (session != null) {
            stopMatchTimer(session.sessionId());
            cancelDelayed(session.sessionId());
            if (services != null && services.boards() != null) {
                services.boards().clear(session.sessionId());
            }
        }
    }

    protected void closeScenes() {
        for (UUID sid : List.copyOf(activeTimerTasks.keySet())) {
            stopMatchTimer(sid);
        }
        for (UUID sid : List.copyOf(activeDelayTasks.keySet())) {
            cancelDelayed(sid);
        }
        if (services != null && services.sessions() != null && services.boards() != null) {
            services.sessions().getActiveSessions().stream()
                    .filter(session -> session.moduleId().equals(descriptor().id()))
                    .forEach(session -> services.boards().clear(session.sessionId()));
        }
    }

    /** Creates a {@link MatchTimer} from this session's launch properties. */
    protected MatchTimer createMatchTimer(GameSession session) {
        MatchTimerConfig cfg = MatchTimerConfig.fromProperties(session.properties(), session.moduleId());
        return new MatchTimer(cfg, session.totalPlayers());
    }

    /** Starts a 250ms monotonic timer ticker for {@code session} if {@code timer.isEnabled()}. */
    protected void startMatchTimer(GameSession session, MatchTimer timer, Runnable onSecondTick, IntConsumer onTimeout) {
        if (session == null || timer == null || !timer.isEnabled()) return;
        UUID sid = session.sessionId();
        stopMatchTimer(sid);
        ScheduledFuture<?> future = TIMER_POOL.scheduleAtFixedRate(() -> {
            try {
                if (isInactive(session)) {
                    stopMatchTimer(sid);
                    return;
                }
                MatchTimer.TickResult res = timer.tick(System.nanoTime());
                if (!res.secondChanged() && !res.timedOutNow()) return;
                Runnable dispatch = () -> {
                    if (isInactive(session)) {
                        stopMatchTimer(sid);
                        return;
                    }
                    if (res.timedOutNow()) {
                        session.playSound(null, "minecraft:block.note_block.bass", 0.85f, 0.7f);
                        if (onTimeout != null) onTimeout.accept(res.timedOutSeat());
                        return;
                    }
                    boolean isMatchLimit = timer.config().mode() == MatchTimerConfig.Mode.MATCH_LIMIT;
                    UUID target = isMatchLimit ? null : humanAt(session, res.timedOutSeat());
                    if (isMatchLimit || target != null) {
                        if (res.warningSeconds() > 0) {
                            String warnLabel = res.warningSeconds() + " seconds remaining!";
                            session.playSound(target, "minecraft:block.note_block.pling", 0.75f, 1.35f);
                            toast(session, target, "table-" + session.moduleId(),
                                    "<#FF6B6B><bold>⏱ Low Time (" + res.warningSeconds() + "s)!</bold></#FF6B6B>",
                                    "<#FFD43B>" + warnLabel + "</#FFD43B>", "warning");
                        } else if (res.urgentTick()) {
                            session.playSound(target, "minecraft:block.note_block.hat", 0.65f, 1.45f);
                            session.sendActionBar(target, "<bold><#FF6B6B>⚠ HURRY! "
                                    + MatchTimerConfig.formatClock(res.remainingMs()) + " remaining!</#FF6B6B></bold>");
                        }
                    }
                    if (onSecondTick != null) onSecondTick.run();
                };
                runOnMain(dispatch);
            } catch (Throwable ignored) {
                // Never allow an uncaught exception to terminate the shared timer executor.
            }
        }, 250L, 250L, TimeUnit.MILLISECONDS);
        ScheduledFuture<?> prev = activeTimerTasks.put(sid, future);
        if (prev != null) prev.cancel(false);
    }

    protected void stopMatchTimer(UUID sessionId) {
        if (sessionId == null) return;
        ScheduledFuture<?> future = activeTimerTasks.remove(sessionId);
        if (future != null) future.cancel(false);
    }

    /** Schedules a single paced delayed action on the main server thread (e.g., natural bot thinking delay). */
    protected void scheduleDelayed(GameSession session, long delayMs, Runnable action) {
        if (session == null || action == null) return;
        UUID sid = session.sessionId();
        cancelDelayed(sid);
        if (delayMs <= 0L || services == null || services.scheduler() == null) {
            runTrampolined(() -> {
                if (!isInactive(session)) action.run();
            });
            return;
        }
        ScheduledFuture<?> future = TIMER_POOL.schedule(() -> {
            try {
                activeDelayTasks.remove(sid);
                if (isInactive(session)) return;
                runOnMain(() -> {
                    if (!isInactive(session)) action.run();
                });
            } catch (Throwable ignored) { }
        }, delayMs, TimeUnit.MILLISECONDS);
        ScheduledFuture<?> prev = activeDelayTasks.put(sid, future);
        if (prev != null) prev.cancel(false);
    }

    protected void cancelDelayed(UUID sessionId) {
        if (sessionId == null) return;
        ScheduledFuture<?> future = activeDelayTasks.remove(sessionId);
        if (future != null) future.cancel(false);
    }

    protected void runOnMain(Runnable task) {
        if (task == null) return;
        if (services != null && services.scheduler() != null) {
            services.scheduler().runGlobal(task);
        } else {
            runTrampolined(task);
        }
    }

    /** Formats a short start announcement tag if the timer is enabled, or empty string when unlimited. */
    protected String timerAnnouncementTag(GameSession session, MatchTimer timer) {
        if (timer == null || !timer.isEnabled()) return "";
        return " <dark_gray>•</dark_gray> <#FFD43B>⏱ "
                + escapeMini(timer.config().summaryLabel(session.moduleId())) + "</#FFD43B>";
    }

    protected void tell(GameSession session, UUID playerId, String message) {
        if (session == null || message == null) return;
        session.sendMessage(playerId, message);
    }

    protected void broadcastPersonalized(GameSession session, Function<UUID, String> messageForViewer) {
        session.broadcastPersonalized(messageForViewer);
    }

    protected void toast(GameSession session, UUID playerId, String iconModel,
                         String titleMini, String subtitleMini, String frame) {
        session.notifyToast(playerId, iconModel, titleMini, subtitleMini, frame);
    }

    protected void toastPersonalized(GameSession session, String iconModel,
                                     Function<UUID, String> titleForViewer,
                                     Function<UUID, String> subtitleForViewer,
                                     String frame) {
        for (UUID viewerId : session.players()) {
            session.notifyToast(viewerId, iconModel,
                    titleForViewer.apply(viewerId),
                    subtitleForViewer.apply(viewerId),
                    frame);
        }
    }

    protected void runBot(Runnable work) {
        if (work == null) return;
        if (services != null && services.scheduler() != null) {
            services.scheduler().runAsync(work);
        } else {
            runTrampolined(work);
        }
    }

    /** Computes bot decision off-thread, then applies the result safely on the main server thread. */
    protected <T> void runBotAsync(GameSession session, Supplier<T> computeAsync, Consumer<T> applyOnMain) {
        if (session == null || computeAsync == null || applyOnMain == null) return;
        if (services != null && services.scheduler() != null) {
            services.scheduler().runAsync(() -> {
                if (isInactive(session)) return;
                T result = computeAsync.get();
                runOnMain(() -> {
                    if (!isInactive(session)) applyOnMain.accept(result);
                });
            });
        } else {
            runTrampolined(() -> {
                if (isInactive(session)) return;
                T result = computeAsync.get();
                if (!isInactive(session)) applyOnMain.accept(result);
            });
        }
    }

    private static void runTrampolined(Runnable work) {
        Deque<Runnable> queue = SYNC_TRAMPOLINE.get();
        if (queue != null) {
            queue.addLast(work);
            return;
        }
        queue = new ArrayDeque<>();
        queue.addLast(work);
        SYNC_TRAMPOLINE.set(queue);
        try {
            int guard = 0;
            while (!queue.isEmpty() && ++guard < 256) {
                queue.pollFirst().run();
            }
        } finally {
            SYNC_TRAMPOLINE.remove();
        }
    }

    protected boolean isHumanSeat(GameSession session, int seat) {
        return humanAt(session, seat) != null;
    }

    protected UUID humanAt(GameSession session, int seat) {
        String order = session.properties().get("human-seat-order");
        if (order == null || order.isBlank()) {
            return seat >= 0 && seat < session.players().size() ? session.players().get(seat) : null;
        }
        String[] seats = order.split(",");
        for (int playerIndex = 0; playerIndex < seats.length && playerIndex < session.players().size(); playerIndex++) {
            try {
                if (Integer.parseInt(seats[playerIndex].trim()) == seat) return session.players().get(playerIndex);
            } catch (NumberFormatException ignored) {
                // Skip malformed seat index and inspect remaining mappings
            }
        }
        return null;
    }

    /** Returns a distinct, memorable bot name for a computer seat so players always know which bot is which. */
    public static String botName(GameSession session, int seat) {
        String diff = capitalizeWord(session.difficulty());
        if ("chess".equals(session.moduleId())) {
            return "Stockfish [" + diff + "]";
        }
        return "Bot " + BOT_PERSONAS[Math.floorMod(seat, BOT_PERSONAS.length)];
    }

    /** Plain-text actor label ("You", player's username, or distinct bot name). Never contains ':' to keep parsers safe. */
    protected String plainActor(GameSession session, int seat, UUID viewerId) {
        UUID human = humanAt(session, seat);
        if (human != null) {
            if (human.equals(viewerId)) return "You";
            return session.playerName(human).replace(':', '·');
        }
        return botName(session, seat);
    }

    /** Plain-text actor with optional side/color badge, e.g. "You (Red)", "Alex (Blue)", "Bot Nova (Yellow)". */
    protected String plainActorWithBadge(GameSession session, int seat, UUID viewerId, String badge) {
        String base = plainActor(session, seat, viewerId);
        return (badge == null || badge.isBlank()) ? base : base + " (" + badge + ")";
    }

    /** Rich colorful MiniMessage actor tag ("You" in emerald, human in sky-blue, bot in vivid amber) + optional color badge. */
    protected String coloredActor(GameSession session, int seat, UUID viewerId, String badge, String badgeHex) {
        UUID human = humanAt(session, seat);
        String nameTag;
        if (human != null && human.equals(viewerId)) {
            nameTag = "<bold><#51CF66>You</#51CF66></bold>";
        } else if (human != null) {
            nameTag = "<bold><#4DABF7>" + escapeMini(session.playerName(human)) + "</#4DABF7></bold>";
        } else {
            String botHex = "chess".equals(session.moduleId()) ? "#E599F7" : "#FF922B";
            nameTag = "<bold><" + botHex + ">" + escapeMini(botName(session, seat)) + "</" + botHex + "></bold>";
        }
        if (badge == null || badge.isBlank()) return nameTag;
        String hex = (badgeHex == null || badgeHex.isBlank()) ? "#FFD43B" : badgeHex;
        return nameTag + " <dark_gray>(</dark_gray><" + hex + ">" + escapeMini(badge) + "</" + hex + "><dark_gray>)</dark_gray>";
    }

    /** Pure-Java MiniMessage tag escaper (zero Adventure runtime dependency for Fabric/NeoForge compatibility). */
    protected static String escapeMini(String value) {
        if (value == null || value.isEmpty()) return "";
        return value.replace("\\", "\\\\").replace("<", "\\<");
    }

    protected static String capitalizeWord(String value) {
        if (value == null || value.isBlank()) return "Medium";
        String lower = value.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
