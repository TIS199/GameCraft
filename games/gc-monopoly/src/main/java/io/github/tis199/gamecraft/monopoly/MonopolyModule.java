package io.github.tis199.gamecraft.monopoly;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Turn-based Monopoly with paced multi-step bot turns, clear attribution, personalized names, HUD, and toasts. */
public final class MonopolyModule extends AbstractGameModule {
    private static final long DEFAULT_BOT_DELAY_MS = 1500L;
    private static final long DEFAULT_BOT_STEP_DELAY_MS = 1200L;
    // Matches GameBoardRenderer.addMonopoly token model order 1:1!
    private static final String[] TOKEN_COLORS = {"Red", "Blue", "Yellow", "Green", "White", "Purple"};
    private static final String[] TOKEN_BADGES = {"🎩 Red", "🎩 Blue", "🎩 Yellow", "🎩 Green", "🎩 White", "🎩 Purple"};
    private static final String[] TOKEN_HEX = {"#FF6B6B", "#4DABF7", "#FFD43B", "#51CF66", "#F8F9FA", "#CC5DE8"};

    private final Map<UUID, MonopolyGame> games = new ConcurrentHashMap<>();
    private static final Space[] BOARD = makeBoard();
    private volatile long botDelayMs = DEFAULT_BOT_DELAY_MS;
    private volatile long botStepDelayMs = DEFAULT_BOT_STEP_DELAY_MS;

    @Override
    public void onLoad(GameModuleContext context) {
        super.onLoad(context);
        long configuredDelay = context.configuration().getLong("bot-delay-ms", DEFAULT_BOT_DELAY_MS);
        long configuredStep = context.configuration().getLong("bot-step-delay-ms", DEFAULT_BOT_STEP_DELAY_MS);
        this.botDelayMs = Math.max(0L, Math.min(10_000L, configuredDelay));
        this.botStepDelayMs = Math.max(0L, Math.min(10_000L, configuredStep));
    }

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("monopoly", "Monopoly", "0.1.0", 1,
                "Buy properties, collect rent, and bankrupt the other players.");
    }
    @Override public int minPlayers() { return 2; }
    @Override public int maxPlayers() { return 6; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }
    @Override public boolean supportsComputer() { return true; }

    @Override
    public boolean onPlayerForfeit(GameSession session, UUID playerId) {
        MonopolyGame game = games.get(session.sessionId());
        if (game == null || session.totalPlayers() <= 2) return false;
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session)) return true;
            int seat = findSeat(session, playerId);
            if (seat < 0 || game.bankrupt[seat]) return false;
            recordLastAction(game, seat, "forfeited (bankrupt)");
            broadcastPersonalized(session, viewer ->
                    "<#FF8787>🏳</#FF8787> " + coloredActor(session, seat, viewer, TOKEN_BADGES[seat], TOKEN_HEX[seat])
                            + " <#ADB5BD>forfeited and declared bankruptcy.</#ADB5BD>");
            bankrupt(session, game, seat, -1);
            if (!isInactive(session) && game.turn == seat) {
                nextTurn(session, game);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
        return true;
    }

    @Override
    public void onSessionStart(GameSession session) {
        MonopolyGame game = new MonopolyGame(session.totalPlayers(), createMatchTimer(session));
        games.put(session.sessionId(), game);
        game.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, game.timer,
                () -> refreshTimerHud(session, game),
                seat -> handleTimeout(session, game, seat));
        broadcastPersonalized(session, viewer -> {
            StringBuilder roster = new StringBuilder();
            for (int s = 0; s < session.totalPlayers(); s++) {
                if (s > 0) roster.append(" <dark_gray>•</dark_gray> ");
                roster.append(coloredActor(session, s, viewer, TOKEN_BADGES[s], TOKEN_HEX[s]));
            }
            return "<gradient:#51CF66:#FFD43B><bold>🎩 Monopoly Started!</bold></gradient> " + roster
                    + timerAnnouncementTag(session, game.timer);
        });
        toastPersonalized(session, "table-monopoly",
                viewer -> "<#51CF66><bold>🎩 Monopoly Live!</bold></#51CF66>",
                viewer -> {
                    int mySeat = findSeat(session, viewer);
                    String base = mySeat >= 0 ? "You are " + TOKEN_COLORS[mySeat] + " • Starting cash: $1500" : "Starting cash: $1500";
                    return game.timer.isEnabled() ? base + " • " + game.timer.config().compactRuleLabel() : base;
                },
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("monopoly") || isInactive(session)) return;
        MonopolyGame game = games.get(session.sessionId());
        if (game == null) return;
        boolean changed = false;
        synchronized (game) {
            if (isInactive(session)) return;
            if (!action.playerId().equals(humanAt(session, game.turn)) || game.bankrupt[game.turn]) return;
            String choice = action.data().getOrDefault("choice", "");
            if (game.phase == Phase.ROLL && choice.equals("bail") && game.inJail[game.turn]) {
                if (game.cash[game.turn] >= 50) {
                    payBail(session, game, game.turn);
                    changed = true;
                } else {
                    tell(session, action.playerId(), "<#FF6B6B>You need $50 to pay bail — roll for doubles instead.</#FF6B6B>");
                }
            } else if (game.phase == Phase.ROLL && choice.equals("roll")) {
                roll(session, game);
                changed = true;
            } else if (game.phase == Phase.BUY && choice.equals("buy")) {
                buyProperty(session, game);
                game.phase = Phase.END;
                changed = true;
            } else if (game.phase == Phase.BUY && choice.equals("skip")) {
                skipProperty(session, game);
                game.phase = Phase.END;
                changed = true;
            } else if (game.phase == Phase.END && choice.equals("end")) {
                nextTurn(session, game);
                changed = true;
            }
        }
        if (changed && !isInactive(session)) prompt(session);
    }

    @Override public void onSessionEnd(GameSession session) { games.remove(session.sessionId()); closeScene(session); }

    @Override
    public void onDisable() {
        games.clear();
        closeScenes();
    }

    private void prompt(GameSession session) {
        MonopolyGame game = games.get(session.sessionId());
        if (game == null || isInactive(session)) return;
        int turn;
        int cash;
        Phase phase;
        String currentSpaceName;
        int currentSpacePrice;
        UUID activeHuman;
        boolean notifyTurn;
        boolean scheduleBot = false;
        long delayToUse = botDelayMs;
        String title = "";
        List<String> botStandings = null;
        List<MenuOption> options = new ArrayList<>();

        synchronized (game) {
            if (isInactive(session)) return;
            if (game.bankrupt[game.turn]) {
                nextTurn(session, game);
                if (isInactive(session)) return;
            }
            turn = game.turn;
            cash = game.cash[turn];
            phase = game.phase;
            Space curSpace = BOARD[game.position[turn]];
            currentSpaceName = curSpace.name;
            currentSpacePrice = curSpace.price;
            activeHuman = humanAt(session, turn);
            notifyTurn = activeHuman != null && game.lastNotifiedTurn != turn && game.turns > 0;
            game.lastNotifiedTurn = turn;
            updateHud(session, game, activeHuman);

            if (activeHuman == null) {
                botStandings = standings(session, game, null);
                if (!game.botPending) {
                    game.botPending = true;
                    scheduleBot = true;
                    delayToUse = phase == Phase.ROLL ? botDelayMs : botStepDelayMs;
                }
            } else {
                title = "Monopoly • " + TOKEN_COLORS[turn] + " • $" + cash;
                List<String> status = standings(session, game, activeHuman);
                status.add("Your Space: " + curSpace.name);
                options.add(new MenuOption("status", title, status));
                if (phase == Phase.ROLL) {
                    if (game.inJail[turn]) {
                        if (cash >= 50) {
                            options.add(new MenuOption("bail", "Pay $50 Bail", List.of("Leave Jail and roll normally")));
                        }
                        options.add(new MenuOption("roll", "Roll for Doubles (Jail " + (game.jailTurns[turn] + 1) + "/3)",
                                List.of("Roll doubles to escape Jail free")));
                    } else {
                        options.add(new MenuOption("roll", "Roll dice", List.of("Click the center die or use the hotbar")));
                    }
                } else if (phase == Phase.BUY) {
                    options.add(new MenuOption("buy", "Buy " + curSpace.name + " • $" + curSpace.price,
                            List.of("Click the left green Buy pad or use the hotbar")));
                    options.add(new MenuOption("skip", "Pass on buying", List.of("Click the right Skip pad or use the hotbar")));
                } else {
                    options.add(new MenuOption("end", "End turn", List.of("Click the center End pad or use the hotbar")));
                }
            }
        }

        if (notifyTurn) {
            String lastPlain = lastActionPlain(session, game, activeHuman);
            toast(session, activeHuman, "monopoly-token-" + TOKEN_COLORS[turn].toLowerCase(Locale.ROOT),
                    "<#51CF66><bold>🎩 Your Turn ($" + cash + ")</bold></#51CF66>",
                    "<#E9ECEF>" + (lastPlain.isEmpty()
                            ? "You are " + TOKEN_COLORS[turn] + " • Click the dice to roll!"
                            : lastPlain + " • Roll the dice!") + "</#E9ECEF>",
                    "turn");
        }

        if (activeHuman == null) {
            String cpu = plainActorWithBadge(session, turn, null, TOKEN_COLORS[turn]);
            String botTitle = switch (phase) {
                case ROLL -> "⏳ " + cpu + " is rolling the dice...";
                case BUY -> "⏳ " + cpu + " is deciding on " + currentSpaceName + " ($" + currentSpacePrice + ")...";
                case END -> "⏳ " + cpu + " finishing turn @ " + currentSpaceName + "...";
            };
            renderScene(session, null, botTitle, List.of(new MenuOption(
                    "status", "Monopoly • " + cpu, botStandings)), "monopoly");
            if (scheduleBot) {
                scheduleDelayed(session, delayToUse, () -> botTurn(session, game));
            }
            return;
        }
        openMenu(session, activeHuman, title, options, "monopoly");
    }

    private void refreshTimerHud(GameSession session, MonopolyGame game) {
        if (isInactive(session)) return;
        int turn;
        synchronized (game) {
            if (isInactive(session)) return;
            turn = game.turn;
        }
        updateHud(session, game, humanAt(session, turn));
    }

    void handleTimeout(GameSession session, MonopolyGame game, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (game) {
            if (isInactive(session) || game.turn != timedOutSeat || game.bankrupt[timedOutSeat]) return;
            MatchTimerConfig.TimeoutBehavior behavior = game.timer.config().timeoutBehavior();
            if (behavior == MatchTimerConfig.TimeoutBehavior.ELIMINATE) {
                recordLastAction(game, timedOutSeat, "timed out (bankrupt)");
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, TOKEN_BADGES[timedOutSeat], TOKEN_HEX[timedOutSeat])
                                + " <#FF6B6B>timed out and went bankrupt!</#FF6B6B>");
                bankrupt(session, game, timedOutSeat, -1);
                if (!isInactive(session)) {
                    nextTurn(session, game);
                    reprompt = true;
                }
            } else if (behavior == MatchTimerConfig.TimeoutBehavior.SKIP_TURN) {
                recordLastAction(game, timedOutSeat, "timed out (turn skipped)");
                broadcastPersonalized(session, viewer ->
                        "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                + coloredActor(session, timedOutSeat, viewer, TOKEN_BADGES[timedOutSeat], TOKEN_HEX[timedOutSeat])
                                + " <#ADB5BD>'s turn was skipped!</#ADB5BD>");
                nextTurn(session, game);
                reprompt = true;
            } else {
                // AUTO_MOVE (default): complete remaining phase automatically
                broadcastPersonalized(session, viewer ->
                        "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                + coloredActor(session, timedOutSeat, viewer, TOKEN_BADGES[timedOutSeat], TOKEN_HEX[timedOutSeat])
                                + " <#ADB5BD>auto-completed their turn.</#ADB5BD>");
                if (game.phase == Phase.ROLL) {
                    roll(session, game);
                }
                if (isInactive(session)) return;
                if (game.phase == Phase.BUY) {
                    game.phase = Phase.END;
                }
                if (!isInactive(session) && game.phase == Phase.END) {
                    nextTurn(session, game);
                }
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHud(GameSession session, MonopolyGame game, UUID activeHuman) {
        int turn = game.turn;
        String phaseHint;
        if (activeHuman == null) {
            phaseHint = switch (game.phase) {
                case ROLL -> " <dark_gray>•</dark_gray> <#FFD43B>Rolling Dice...</#FFD43B>";
                case BUY -> " <dark_gray>•</dark_gray> <#51CF66>Deciding on " + escapeMini(BOARD[game.position[turn]].name)
                        + " ($" + BOARD[game.position[turn]].price + ")...</#51CF66>";
                case END -> " <dark_gray>•</dark_gray> <#74C0FC>Finishing Turn...</#74C0FC>";
            };
        } else {
            phaseHint = switch (game.phase) {
                case ROLL -> " <dark_gray>•</dark_gray> <#FFD43B>Roll Dice</#FFD43B>";
                case BUY -> " <dark_gray>•</dark_gray> <#51CF66>Buy " + escapeMini(BOARD[game.position[turn]].name)
                        + " ($" + BOARD[game.position[turn]].price + ")?</#51CF66>";
                case END -> " <dark_gray>•</dark_gray> <#74C0FC>End Turn</#74C0FC>";
            };
        }
        String clockTag = game.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + game.timer.formatHudBadge() : "";
        int lastSeat = game.lastActorSeat;
        String lastDesc = game.lastActionDesc;
        session.updateMatchHud(activeHuman, game.timer.activeProgress(), game.timer.isUrgent(),
                viewer -> {
                    String lastTag = lastSeat >= 0 && lastDesc != null && !lastDesc.isBlank()
                            ? " <dark_gray>|</dark_gray> <#ADB5BD>Last:</#ADB5BD> "
                            + coloredActor(session, lastSeat, viewer, null, TOKEN_HEX[lastSeat])
                            + " <#E9ECEF>" + escapeMini(lastDesc) + "</#E9ECEF>"
                            : "";
                    return (viewer != null && viewer.equals(activeHuman)
                            ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> " + coloredActor(session, turn, viewer, TOKEN_BADGES[turn], TOKEN_HEX[turn])
                            : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turn, viewer, TOKEN_BADGES[turn], TOKEN_HEX[turn]))
                            + phaseHint + lastTag + clockTag;
                },
                viewer -> {
                    List<String> lines = new ArrayList<>();
                    if (lastSeat >= 0 && lastDesc != null && !lastDesc.isBlank()) {
                        lines.add("<#FFD43B>🎩 Last:</#FFD43B> " + coloredActor(session, lastSeat, viewer, TOKEN_BADGES[lastSeat], TOKEN_HEX[lastSeat])
                                + " <#E9ECEF>" + escapeMini(lastDesc) + "</#E9ECEF>");
                    }
                    for (int s = 0; s < session.totalPlayers(); s++) {
                        String prefix = s == turn ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>";
                        int propsOwned = game.countOwned(s);
                        String stateText = game.bankrupt[s]
                                ? "<#FF6B6B>BANKRUPT</#FF6B6B>"
                                : "<#51CF66>$" + game.cash[s] + "</#51CF66> <dark_gray>•</dark_gray> <#FFD43B>"
                                + propsOwned + " prop" + (propsOwned == 1 ? "" : "s") + "</#FFD43B> <dark_gray>@</dark_gray> <#E9ECEF>"
                                + escapeMini(BOARD[game.position[s]].name) + "</#E9ECEF>"
                                + game.timer.formatSeatClockMini(s);
                        lines.add(prefix + coloredActor(session, s, viewer, TOKEN_BADGES[s], TOKEN_HEX[s])
                                + " <dark_gray>—</dark_gray> " + stateText);
                    }
                    return lines;
                });
    }

    /**
     * Paced 3-phase bot turn (one phase per scheduled delay so players can watch every roll, landing, purchase, and turn handoff):
     * 1. {@code Phase.ROLL}: optionally pays bail and rolls dice, moving token onto landed space.
     * 2. {@code Phase.BUY}: decides whether to buy or pass on the unowned property.
     * 3. {@code Phase.END}: hands control to the next player.
     */
    private void botTurn(GameSession session, MonopolyGame game) {
        synchronized (game) {
            game.botPending = false;
            if (isInactive(session)) return;
            if (humanAt(session, game.turn) != null || game.bankrupt[game.turn]) return;
            if (game.phase == Phase.ROLL) {
                if (game.inJail[game.turn] && game.cash[game.turn] >= 200) {
                    payBail(session, game, game.turn);
                }
                roll(session, game);
            } else if (game.phase == Phase.BUY) {
                int available = game.cash[game.turn] - BOARD[game.position[game.turn]].price;
                boolean buy = switch (session.difficulty()) {
                    case "easy" -> available > 350;
                    case "expert" -> available >= 0;
                    case "hard" -> available > 150;
                    default -> available > 250;
                };
                if (buy) {
                    buyProperty(session, game);
                } else {
                    skipProperty(session, game);
                }
                game.phase = Phase.END;
            } else {
                nextTurn(session, game);
            }
        }
        if (!isInactive(session)) prompt(session);
    }

    private void payBail(GameSession session, MonopolyGame game, int seat) {
        game.cash[seat] -= 50;
        game.inJail[seat] = false;
        game.jailTurns[seat] = 0;
        recordLastAction(game, seat, "paid $50 bail");
        session.playSound(null, "minecraft:entity.experience_orb.pickup", 0.7f, 1.0f);
        broadcastPersonalized(session, viewer ->
                "<#FFD43B>🔓</#FFD43B> " + coloredActor(session, seat, viewer, TOKEN_BADGES[seat], TOKEN_HEX[seat])
                        + " <#63E6BE>paid <bold>$50 bail</bold> and left Jail!</#63E6BE>");
        notifyActionBar(session, seat, "paid $50 bail and left Jail");
    }

    private void roll(GameSession session, MonopolyGame game) {
        int mover = game.turn;
        game.die1 = ThreadLocalRandom.current().nextInt(1, 7);
        game.die2 = ThreadLocalRandom.current().nextInt(1, 7);
        int dice = game.die1 + game.die2;
        int d1 = game.die1;
        int d2 = game.die2;
        session.playSound(null, "minecraft:block.wood.place", 0.8f, 1.1f);
        if (game.inJail[mover]) {
            if (d1 == d2) {
                game.inJail[mover] = false;
                game.jailTurns[mover] = 0;
                broadcastPersonalized(session, viewer ->
                        "<#51CF66>🎲</#51CF66> " + coloredActor(session, mover, viewer, TOKEN_BADGES[mover], TOKEN_HEX[mover])
                                + " <#51CF66>rolled doubles (" + d1 + "+" + d2 + ") and escaped Jail!</#51CF66>");
            } else {
                game.jailTurns[mover]++;
                if (game.jailTurns[mover] >= 3) {
                    game.inJail[mover] = false;
                    game.jailTurns[mover] = 0;
                    payBank(session, game, mover, 50, "Jail bail (3rd turn)");
                    if (game.bankrupt[mover] || isInactive(session)) {
                        game.phase = Phase.END;
                        return;
                    }
                } else {
                    game.turns++;
                    int attempt = game.jailTurns[mover];
                    recordLastAction(game, mover, "rolled " + d1 + "+" + d2 + " (stayed in Jail " + attempt + "/3)");
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>🚔</#FFD43B> " + coloredActor(session, mover, viewer, TOKEN_BADGES[mover], TOKEN_HEX[mover])
                                    + " <#ADB5BD>rolled " + d1 + "+" + d2 + " — stays in Jail (" + attempt + "/3).</#ADB5BD>");
                    notifyActionBar(session, mover, "stayed in Jail (" + attempt + "/3)");
                    game.phase = Phase.END;
                    return;
                }
            }
        }
        int old = game.position[mover];
        int next = (old + dice) % BOARD.length;
        if (old + dice >= BOARD.length) {
            game.cash[mover] += 200;
            broadcastPersonalized(session, viewer ->
                    "<#51CF66>💵</#51CF66> " + coloredActor(session, mover, viewer, TOKEN_BADGES[mover], TOKEN_HEX[mover])
                            + " <#51CF66>passed <bold>GO</bold> and collected <bold>$200</bold>!</#51CF66>");
            UUID human = humanAt(session, mover);
            if (human != null) {
                toast(session, human, "action-buy",
                        "<#51CF66><bold>💵 Passed GO! +$200</bold></#51CF66>",
                        "<#E9ECEF>Balance: $" + game.cash[mover] + "</#E9ECEF>", "goal");
            }
        }
        game.position[mover] = next;
        game.turns++;
        Space space = BOARD[next];
        recordLastAction(game, mover, "rolled " + dice + " (" + d1 + "+" + d2 + ") → " + space.name);
        broadcastPersonalized(session, viewer ->
                "🎲 " + coloredActor(session, mover, viewer, TOKEN_BADGES[mover], TOKEN_HEX[mover])
                        + " <#ADB5BD>rolled</#ADB5BD> <#FFD43B><bold>" + dice + "</bold></#FFD43B> <dark_gray>(" + d1 + "+" + d2 + ")</dark_gray> "
                        + "<#ADB5BD>→</#ADB5BD> <#74C0FC><bold>" + escapeMini(space.name) + "</bold></#74C0FC>");
        notifyActionBar(session, mover, "rolled " + dice + " → " + space.name);
        toastOthers(session, mover, "monopoly-token-" + TOKEN_COLORS[mover].toLowerCase(Locale.ROOT),
                viewer -> "<#FFD43B><bold>🎲 Rolled " + dice + "</bold></#FFD43B>",
                viewer -> plainActorWithBadge(session, mover, viewer, TOKEN_COLORS[mover]) + " → " + space.name,
                "turn");
        if (space.kind == Kind.PROPERTY) {
            int owner = game.owner[next];
            if (owner == -1) game.phase = game.cash[mover] >= space.price ? Phase.BUY : Phase.END;
            else if (owner != mover && !game.bankrupt[owner]) {
                int rent = rentFor(game, next, dice);
                transfer(session, game, mover, owner, rent, space.name);
                game.phase = Phase.END;
            } else game.phase = Phase.END;
        } else if (space.kind == Kind.TAX) {
            payBank(session, game, mover, space.price, space.name);
            game.phase = Phase.END;
        } else if (space.kind == Kind.CHANCE || space.kind == Kind.COMMUNITY) {
            drawEvent(session, game, mover, space.kind == Kind.CHANCE);
            game.phase = Phase.END;
        } else if (space.kind == Kind.JAIL && next == 30) {
            game.position[mover] = 10;
            game.inJail[mover] = true;
            game.jailTurns[mover] = 0;
            game.phase = Phase.END;
            recordLastAction(game, mover, "sent to Jail!");
            broadcastPersonalized(session, viewer ->
                    "<#FF6B6B>🚔</#FF6B6B> " + coloredActor(session, mover, viewer, TOKEN_BADGES[mover], TOKEN_HEX[mover])
                            + " <#FF6B6B>was sent directly to <bold>Jail</bold>!</#FF6B6B>");
            toastPersonalized(session, "action-cancel",
                    viewer -> "<#FF6B6B><bold>🚔 Sent to Jail!</bold></#FF6B6B>",
                    viewer -> plainActorWithBadge(session, mover, viewer, TOKEN_COLORS[mover]) + " landed on Go To Jail!",
                    "warning");
        } else {
            game.phase = Phase.END;
        }
        if (!isInactive(session)) checkWinner(session, game);
    }

    private void buyProperty(GameSession session, MonopolyGame game) {
        int buyer = game.turn;
        int square = game.position[buyer];
        Space space = BOARD[square];
        if (space.kind != Kind.PROPERTY || game.owner[square] != -1 || game.cash[buyer] < space.price) return;
        game.cash[buyer] -= space.price;
        game.owner[square] = buyer;
        recordLastAction(game, buyer, "bought " + space.name + " ($" + space.price + ")");
        session.playSound(null, "minecraft:entity.experience_orb.pickup", 0.8f, 1.25f);
        broadcastPersonalized(session, viewer ->
                "<#63E6BE>🏠</#63E6BE> " + coloredActor(session, buyer, viewer, TOKEN_BADGES[buyer], TOKEN_HEX[buyer])
                        + " <#63E6BE>bought <bold>" + escapeMini(space.name) + "</bold></#63E6BE> "
                        + "<#FFD43B>($" + space.price + ")</#FFD43B>");
        notifyActionBar(session, buyer, "bought " + space.name + " ($" + space.price + ")");
        toastPersonalized(session, "monopoly-house",
                viewer -> "<#63E6BE><bold>🏠 Property Purchased</bold></#63E6BE>",
                viewer -> plainActorWithBadge(session, buyer, viewer, TOKEN_COLORS[buyer]) + " bought " + space.name + " ($" + space.price + ")",
                "info");
    }

    private void skipProperty(GameSession session, MonopolyGame game) {
        int actor = game.turn;
        Space space = BOARD[game.position[actor]];
        recordLastAction(game, actor, "passed on " + space.name);
        session.playSound(null, "minecraft:block.wooden_button.click_off", 0.65f, 0.95f);
        broadcastPersonalized(session, viewer ->
                "<#ADB5BD>⏭</#ADB5BD> " + coloredActor(session, actor, viewer, TOKEN_BADGES[actor], TOKEN_HEX[actor])
                        + " <#ADB5BD>passed on buying</#ADB5BD> <#E9ECEF>" + escapeMini(space.name) + "</#E9ECEF>.");
        notifyActionBar(session, actor, "passed on " + space.name);
    }

    private void payBank(GameSession session, MonopolyGame game, int debtor, int amount, String reason) {
        game.cash[debtor] -= amount;
        recordLastAction(game, debtor, "paid $" + amount + " (" + reason + ")");
        broadcastPersonalized(session, viewer ->
                "<#FFD43B>💸</#FFD43B> " + coloredActor(session, debtor, viewer, TOKEN_BADGES[debtor], TOKEN_HEX[debtor])
                        + " <#ADB5BD>paid</#ADB5BD> <#FF6B6B>$" + amount + "</#FF6B6B> <#ADB5BD>(" + escapeMini(reason) + ").</#ADB5BD>");
        if (game.cash[debtor] < 0) bankrupt(session, game, debtor, -1);
    }

    private void transfer(GameSession session, MonopolyGame game, int debtor, int creditor, int amount, String propName) {
        int paid = Math.min(game.cash[debtor], amount);
        game.cash[debtor] -= paid;
        game.cash[creditor] += paid;
        recordLastAction(game, debtor, "paid $" + paid + " rent at " + propName);
        broadcastPersonalized(session, viewer ->
                "<#FFD43B>💰</#FFD43B> " + coloredActor(session, debtor, viewer, TOKEN_BADGES[debtor], TOKEN_HEX[debtor])
                        + " <#ADB5BD>paid</#ADB5BD> <#FFD43B><bold>$" + paid + "</bold></#FFD43B> <#ADB5BD>rent to</#ADB5BD> "
                        + coloredActor(session, creditor, viewer, TOKEN_BADGES[creditor], TOKEN_HEX[creditor]));
        UUID creditorHuman = humanAt(session, creditor);
        if (creditorHuman != null) {
            toast(session, creditorHuman, "monopoly-hotel",
                    "<#51CF66><bold>💰 Rent Collected: +$" + paid + "</bold></#51CF66>",
                    "<#E9ECEF>From " + plainActor(session, debtor, creditorHuman) + " at " + propName + "</#E9ECEF>",
                    "goal");
        }
        UUID debtorHuman = humanAt(session, debtor);
        if (debtorHuman != null) {
            toast(session, debtorHuman, "monopoly-hotel",
                    "<#FF6B6B><bold>💸 Paid Rent: -$" + paid + "</bold></#FF6B6B>",
                    "<#E9ECEF>To " + plainActor(session, creditor, debtorHuman) + " at " + propName + "</#E9ECEF>",
                    "warning");
        }
        if (paid < amount) bankrupt(session, game, debtor, creditor);
    }

    private void bankrupt(GameSession session, MonopolyGame game, int seat, int creditor) {
        game.bankrupt[seat] = true;
        for (int square = 0; square < game.owner.length; square++) {
            if (game.owner[square] == seat) game.owner[square] = creditor;
        }
        recordLastAction(game, seat, "went BANKRUPT!");
        broadcastPersonalized(session, viewer ->
                "<bold><#FF6B6B>💥 BANKRUPT!</#FF6B6B></bold> "
                        + coloredActor(session, seat, viewer, TOKEN_BADGES[seat], TOKEN_HEX[seat])
                        + " <#ADB5BD>has been eliminated!</#ADB5BD>");
        toastPersonalized(session, "action-cancel",
                viewer -> "<#FF6B6B><bold>💥 Player Bankrupt!</bold></#FF6B6B>",
                viewer -> plainActorWithBadge(session, seat, viewer, TOKEN_COLORS[seat]) + " is out of the game!",
                "warning");
        checkWinner(session, game);
    }

    private void drawEvent(GameSession session, MonopolyGame game, int actor, boolean chance) {
        String deck = chance ? "Chance" : "Community Chest";
        int card = ThreadLocalRandom.current().nextInt(chance ? 6 : 5);
        switch (card) {
            case 0 -> {
                game.position[actor] = 0;
                game.cash[actor] += 200;
                recordLastAction(game, actor, deck + ": advanced to GO (+$200)");
                broadcastPersonalized(session, viewer -> "<#FFD43B>🃏 " + deck + ":</#FFD43B> "
                        + coloredActor(session, actor, viewer, null, null) + " <#51CF66>advanced to GO (+$200)!</#51CF66>");
            }
            case 1 -> {
                game.cash[actor] += 50;
                recordLastAction(game, actor, deck + ": +$50 dividend");
                broadcastPersonalized(session, viewer -> "<#FFD43B>🃏 " + deck + ":</#FFD43B> "
                        + coloredActor(session, actor, viewer, null, null) + " <#51CF66>collected a $50 dividend!</#51CF66>");
            }
            case 2 -> payBank(session, game, actor, 50, deck + " fee");
            case 3 -> {
                game.position[actor] = 10;
                game.inJail[actor] = true;
                game.jailTurns[actor] = 0;
                recordLastAction(game, actor, deck + ": sent to Jail");
                broadcastPersonalized(session, viewer -> "<#FFD43B>🃏 " + deck + ":</#FFD43B> "
                        + coloredActor(session, actor, viewer, null, null) + " <#FF6B6B>was sent directly to Jail!</#FF6B6B>");
            }
            case 4 -> payBank(session, game, actor, 25, deck + " repair");
            default -> {
                game.cash[actor] += 100;
                recordLastAction(game, actor, deck + ": won $100 prize");
                broadcastPersonalized(session, viewer -> "<#FFD43B>🃏 " + deck + ":</#FFD43B> "
                        + coloredActor(session, actor, viewer, null, null) + " <#51CF66>won $100 prize money!</#51CF66>");
            }
        }
    }

    private void recordLastAction(MonopolyGame game, int seat, String desc) {
        game.lastActorSeat = seat;
        game.lastActionDesc = desc;
    }

    private void notifyActionBar(GameSession session, int actorSeat, String desc) {
        for (UUID viewerId : session.players()) {
            session.sendActionBar(viewerId,
                    "🎩 " + coloredActor(session, actorSeat, viewerId, TOKEN_BADGES[actorSeat], TOKEN_HEX[actorSeat])
                            + " <#E9ECEF>" + escapeMini(desc) + "</#E9ECEF>");
        }
    }

    private void toastOthers(GameSession session, int actorSeat, String iconModel,
                             java.util.function.Function<UUID, String> titleFn,
                             java.util.function.Function<UUID, String> subFn,
                             String frame) {
        UUID actorHuman = humanAt(session, actorSeat);
        for (UUID viewerId : session.players()) {
            if (actorHuman != null && actorHuman.equals(viewerId)) continue;
            session.notifyToast(viewerId, iconModel, titleFn.apply(viewerId), subFn.apply(viewerId), frame);
        }
    }

    private String lastActionPlain(GameSession session, MonopolyGame game, UUID viewerId) {
        if (game.lastActorSeat < 0 || game.lastActionDesc == null || game.lastActionDesc.isBlank()) return "";
        return plainActorWithBadge(session, game.lastActorSeat, viewerId, TOKEN_COLORS[game.lastActorSeat])
                + " " + game.lastActionDesc;
    }

    private void nextTurn(GameSession session, MonopolyGame game) {
        game.timer.onMoveCompleted(game.turn, System.nanoTime());
        if (game.turns >= 300) {
            int winnerSeat = richest(game);
            if (winnerSeat < 0) {
                session.broadcastMessage("<#FFD43B><bold>½ Monopoly Draw!</bold></#FFD43B> <#ADB5BD>Turn limit reached with tied net worth.</#ADB5BD>");
                session.end(null);
            } else {
                UUID winner = humanAt(session, winnerSeat);
                session.end(winner, plainActorWithBadge(session, winnerSeat, null, TOKEN_COLORS[winnerSeat]));
            }
            return;
        }
        game.phase = Phase.ROLL;
        for (int i = 1; i <= session.totalPlayers(); i++) {
            int candidate = (game.turn + i) % session.totalPlayers();
            if (!game.bankrupt[candidate]) {
                game.turn = candidate;
                game.timer.startTurn(game.turn, humanAt(session, game.turn) != null, System.nanoTime());
                return;
            }
        }
        checkWinner(session, game);
    }

    private void checkWinner(GameSession session, MonopolyGame game) {
        int remaining = 0;
        int winnerSeat = -1;
        for (int i = 0; i < game.bankrupt.length; i++) if (!game.bankrupt[i]) { remaining++; winnerSeat = i; }
        if (remaining == 1) {
            UUID winner = humanAt(session, winnerSeat);
            session.end(winner, plainActorWithBadge(session, winnerSeat, null, TOKEN_COLORS[winnerSeat]));
        }
    }

    private int findSeat(GameSession session, UUID playerId) {
        for (int s = 0; s < session.totalPlayers(); s++) {
            if (playerId != null && playerId.equals(humanAt(session, s))) return s;
        }
        return -1;
    }

    private static int richest(MonopolyGame game) {
        int best = -1;
        int bestWorth = Integer.MIN_VALUE;
        boolean tied = false;
        for (int seat = 0; seat < game.cash.length; seat++) {
            if (game.bankrupt[seat]) continue;
            int worth = game.cash[seat];
            for (int square = 0; square < game.owner.length; square++) if (game.owner[square] == seat) worth += BOARD[square].price;
            if (worth > bestWorth) { bestWorth = worth; best = seat; tied = false; }
            else if (worth == bestWorth) { tied = true; }
        }
        return tied ? -1 : best;
    }

    // Preserves "Seat X ... [#pos]", "Owned:", and "Dice:" for GameBoardRenderer & MonopolyModuleTest!
    private List<String> standings(GameSession session, MonopolyGame game, UUID viewerId) {
        List<String> lines = new ArrayList<>();
        for (int seat = 0; seat < session.totalPlayers(); seat++) {
            String position = BOARD[game.position[seat]].name;
            String who = plainActorWithBadge(session, seat, viewerId, TOKEN_COLORS[seat]);
            lines.add("Seat " + (seat + 1) + " • " + who
                    + (game.bankrupt[seat] ? " • [BANKRUPT]" : " • $" + game.cash[seat])
                    + " • " + position + " [#" + game.position[seat] + "]");
        }
        StringBuilder owned = new StringBuilder("Owned:");
        for (int square = 0; square < game.owner.length; square++) {
            if (game.owner[square] >= 0) owned.append(' ').append(square).append('=').append(game.owner[square]);
        }
        lines.add(owned.toString());
        lines.add("Dice: " + game.die1 + "+" + game.die2);
        String lastPlain = lastActionPlain(session, game, viewerId);
        if (!lastPlain.isEmpty()) {
            lines.add("Last: " + lastPlain);
        }
        return lines;
    }

    private static int rentFor(MonopolyGame game, int square, int dice) {
        Space space = BOARD[square];
        int ownedInGroup = 0;
        int propertiesInGroup = 0;
        for (int i = 0; i < BOARD.length; i++) {
            if (BOARD[i].kind != Kind.PROPERTY || BOARD[i].group != space.group) continue;
            propertiesInGroup++;
            if (game.owner[i] == game.owner[square]) ownedInGroup++;
        }
        if (space.group == 9) return space.rent * (1 << Math.max(0, ownedInGroup - 1));
        if (space.group == 10) return dice * (ownedInGroup >= 2 ? 10 : 4);
        return space.rent * (propertiesInGroup == ownedInGroup ? 2 : 1);
    }

    private static Space[] makeBoard() {
        String[] names = {"GO", "Mediterranean Avenue", "Community Chest", "Baltic Avenue", "Income Tax", "Reading Railroad", "Oriental Avenue", "Chance", "Vermont Avenue", "Connecticut Avenue", "Jail / Just Visiting", "St. Charles Place", "Electric Company", "States Avenue", "Virginia Avenue", "Pennsylvania Railroad", "St. James Place", "Community Chest", "Tennessee Avenue", "New York Avenue", "Free Parking", "Kentucky Avenue", "Chance", "Indiana Avenue", "Illinois Avenue", "B. & O. Railroad", "Atlantic Avenue", "Ventnor Avenue", "Water Works", "Marvin Gardens", "Go To Jail", "Pacific Avenue", "North Carolina Avenue", "Community Chest", "Pennsylvania Avenue", "Short Line", "Chance", "Park Place", "Luxury Tax", "Boardwalk"};
        int[] prices = new int[40];
        int[] rents = new int[40];
        int[] groups = new int[40];
        int[][] props = {{1,60,2,1},{3,60,4,1},{6,100,6,2},{8,100,6,2},{9,120,8,2},{11,140,10,3},{13,140,10,3},{14,160,12,3},{16,180,14,4},{18,180,14,4},{19,200,16,4},{21,220,18,5},{23,220,18,5},{24,240,20,5},{26,260,22,6},{27,260,22,6},{29,280,24,6},{31,300,26,7},{32,300,26,7},{34,320,28,7},{37,350,35,8},{39,400,50,8},{5,200,25,9},{15,200,25,9},{25,200,25,9},{35,200,25,9},{12,150,15,10},{28,150,15,10}};
        for (int[] property : props) { prices[property[0]] = property[1]; rents[property[0]] = property[2]; groups[property[0]] = property[3]; }
        prices[4] = 200;
        prices[38] = 100;
        Space[] result = new Space[40];
        for (int i = 0; i < 40; i++) {
            Kind kind = groups[i] > 0 ? Kind.PROPERTY : i == 4 || i == 38 ? Kind.TAX
                    : i == 7 || i == 22 || i == 36 ? Kind.CHANCE
                    : i == 2 || i == 17 || i == 33 ? Kind.COMMUNITY
                    : i == 10 || i == 30 ? Kind.JAIL : Kind.SPECIAL;
            result[i] = new Space(names[i], prices[i], rents[i], groups[i], kind);
        }
        return result;
    }

    private enum Kind { PROPERTY, TAX, CHANCE, COMMUNITY, JAIL, SPECIAL }
    private enum Phase { ROLL, BUY, END }
    private record Space(String name, int price, int rent, int group, Kind kind) { }

    static final class MonopolyGame {
        final int[] cash;
        final int[] position;
        final int[] owner = new int[40];
        final boolean[] bankrupt;
        final boolean[] inJail;
        final int[] jailTurns;
        final MatchTimer timer;
        int turn;
        int turns;
        int lastNotifiedTurn = -1;
        int lastActorSeat = -1;
        String lastActionDesc = "";
        int die1 = 3;
        int die2 = 4;
        Phase phase = Phase.ROLL;
        boolean botPending;

        MonopolyGame(int players, MatchTimer timer) {
            this.timer = timer;
            cash = new int[players];
            java.util.Arrays.fill(cash, 1500);
            position = new int[players];
            bankrupt = new boolean[players];
            inJail = new boolean[players];
            jailTurns = new int[players];
            java.util.Arrays.fill(owner, -1);
        }

        int countOwned(int seat) {
            int c = 0;
            for (int o : owner) if (o == seat) c++;
            return c;
        }
    }
}
