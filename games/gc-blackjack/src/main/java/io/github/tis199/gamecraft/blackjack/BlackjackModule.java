package io.github.tis199.gamecraft.blackjack;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Solo Blackjack against the table's automatic dealer. */
public final class BlackjackModule extends AbstractGameModule {
    private static final String ID = "blackjack";
    private static final String ACTION_TYPE = "blackjack-move";
    private final Map<UUID, RoundState> rounds = new ConcurrentHashMap<>();

    @Override
    public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor(ID, "Blackjack", "0.1.0", 1,
                "Hit or stand against the dealer in a solo game of 21.");
    }

    @Override
    public void onSessionStart(GameSession session) {
        UUID player = session.players().getFirst();
        RoundState state = new RoundState(BlackjackRound.deal(), createMatchTimer(session));
        synchronized (state) {
            rounds.put(session.sessionId(), state);
            if (state.round().outcome() == null) {
                state.timer().startTurn(0, true, System.nanoTime());
                startMatchTimer(session, state.timer(), () -> updateClock(session, player, state),
                        seat -> updateClock(session, player, state));
            }
            showBoard(session, player, state);
        }
    }

    @Override
    public void onPlayerAction(GameAction action) {
        if (!ACTION_TYPE.equals(action.type())) return;
        UUID player = action.playerId();
        GameSession session = services.sessions().getPlayerSession(player).orElse(null);
        if (isInactive(session) || !ID.equals(session.moduleId()) || !session.players().contains(player)) return;
        RoundState state = rounds.get(session.sessionId());
        if (state == null) return;

        String choice = action.data().getOrDefault("choice", "");
        synchronized (state) {
            if (isInactive(session)) return;
            BlackjackRound round = state.round();
            BlackjackRound.Outcome outcome = round.outcome();
            if (outcome != null) {
                if (!choice.equals("finish")) return;
                if (outcome.playerWon) session.end(player);
                else if (outcome == BlackjackRound.Outcome.PUSH) session.end(null);
                else session.end(null, "Dealer");
                return;
            }

            if (!choice.equals("hit") && !choice.equals("stand")) return;
            long now = System.nanoTime();
            MatchTimer timer = state.timer();
            if (timer.activeRemainingMs(now) == 0) round.timeOut();
            else if (choice.equals("hit")) round.hit();
            else round.stand();

            if (round.outcome() != null) {
                timer.pause(now);
                stopMatchTimer(session.sessionId());
            } else {
                timer.onMoveCompleted(0, now);
                timer.startTurn(0, true, now);
            }
            showBoard(session, player, state);
        }
    }

    @Override
    public void onSessionEnd(GameSession session) {
        RoundState state = rounds.remove(session.sessionId());
        if (state == null) return;
        synchronized (state) {
            closeScene(session);
        }
    }

    @Override
    public void onDisable() {
        rounds.clear();
        closeScenes();
    }

    private void updateClock(GameSession session, UUID player, RoundState state) {
        synchronized (state) {
            if (isInactive(session) || rounds.get(session.sessionId()) != state || state.round().outcome() != null) return;
            if (state.timer().activeRemainingMs() == 0) {
                state.round().timeOut();
                state.timer().pause(System.nanoTime());
                stopMatchTimer(session.sessionId());
                showBoard(session, player, state);
            } else {
                updateHud(session, player, state);
            }
        }
    }

    private void showBoard(GameSession session, UUID player, RoundState state) {
        BlackjackRound round = state.round();
        BlackjackRound.Outcome outcome = round.outcome();
        String title = outcome == null ? "Hit or stand" : outcome.label;
        List<MenuOption> options = new ArrayList<>();
        options.add(new MenuOption("status", "Blackjack", handLines(round)));
        if (outcome == null) {
            options.add(new MenuOption("hit", "Hit", List.of("Draw another card.")));
            options.add(new MenuOption("stand", "Stand", List.of("Keep your total and let the dealer play.")));
        } else {
            options.add(new MenuOption("finish", "Finish Round", List.of("Close the table.")));
            tell(session, player, "<gold>Blackjack</gold> <gray>•</gray> <white>" + outcome.label + "</white> <gray>"
                    + String.join(" | ", handLines(round)) + "</gray>");
        }
        updateHud(session, player, state);
        openMenu(session, player, title, options, ACTION_TYPE);
    }

    private void updateHud(GameSession session, UUID player, RoundState state) {
        BlackjackRound.Outcome outcome = state.round().outcome();
        MatchTimer timer = state.timer();
        String hint = outcome != null ? outcome.label : "Hit or stand";
        String clock = outcome == null && timer.isEnabled() ? " <gray>|</gray> " + timer.formatHudBadge() : "";
        List<String> hands = handLines(state.round());
        session.updateMatchHud(player, outcome == null ? timer.activeProgress() : 1.0f, outcome == null && timer.isUrgent(),
                viewer -> "<gold>Blackjack</gold> <gray>•</gray> <white>" + hint + "</white>" + clock,
                viewer -> hands);
    }

    private static List<String> handLines(BlackjackRound round) {
        List<BlackjackRound.Card> dealerCards = round.visibleDealerCards();
        boolean hidden = round.outcome() == null;
        return List.of(handLine("Dealer", dealerCards) + (hidden ? " Hidden" : ""), handLine("You", round.playerCards()));
    }

    private static String handLine(String name, List<BlackjackRound.Card> cards) {
        return name + " (" + BlackjackRound.total(cards) + "): "
                + cards.stream().map(BlackjackRound.Card::label).collect(Collectors.joining(" "));
    }

    private record RoundState(BlackjackRound round, MatchTimer timer) { }
}
