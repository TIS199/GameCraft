package io.github.tis199.gamecraft.sudoku;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.engine.module.AbstractGameModule;
import io.github.tis199.gamecraft.engine.timer.MatchTimer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Sudoku puzzle engine with personalized multiplayer race scoring, live TabList HUD, and toasts. */
public final class SudokuModule extends AbstractGameModule {
    private final Map<UUID, Puzzle> puzzles = new ConcurrentHashMap<>();

    @Override public GameModuleDescriptor descriptor() {
        return new GameModuleDescriptor("sudoku", "Sudoku", "0.1.0", 1,
                "Sudoku puzzles with selectable difficulty and an optional multiplayer race.");
    }
    @Override public int minPlayers() { return 1; }
    @Override public int maxPlayers() { return 9; }
    @Override public List<String> supportedDifficulties() { return List.of("easy", "medium", "hard", "expert"); }

    @Override
    public boolean onPlayerForfeit(GameSession session, UUID playerId) {
        Puzzle puzzle = puzzles.get(session.sessionId());
        if (puzzle == null || session.totalPlayers() <= 2) return false;
        boolean reprompt = false;
        synchronized (puzzle) {
            if (isInactive(session)) return true;
            int seat = -1;
            for (int s = 0; s < session.totalPlayers(); s++) {
                if (playerId != null && playerId.equals(humanAt(session, s))) { seat = s; break; }
            }
            if (seat < 0 || puzzle.eliminated[seat]) return false;
            puzzle.eliminated[seat] = true;
            int fSeat = seat;
            broadcastPersonalized(session, viewer ->
                    "<#FF8787>🏳</#FF8787> " + coloredActor(session, fSeat, viewer, null, null)
                            + " <#ADB5BD>forfeited from the Sudoku race.</#ADB5BD>");
            int remaining = 0, survivor = -1;
            for (int s = 0; s < puzzle.eliminated.length; s++) {
                if (!puzzle.eliminated[s]) { remaining++; survivor = s; }
            }
            if (remaining <= 1) {
                session.end(survivor >= 0 ? humanAt(session, survivor) : null);
                return true;
            }
            if (puzzle.currentSeat == seat) {
                advanceSeat(session, puzzle);
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
        return true;
    }

    @Override
    public void onSessionStart(GameSession session) {
        Puzzle puzzle = new Puzzle(session.difficulty(), session.totalPlayers(), createMatchTimer(session));
        puzzles.put(session.sessionId(), puzzle);
        puzzle.timer.startTurn(0, humanAt(session, 0) != null, System.nanoTime());
        startMatchTimer(session, puzzle.timer,
                () -> refreshTimerHud(session, puzzle),
                seat -> handleTimeout(session, puzzle, seat));
        broadcastPersonalized(session, viewer ->
                "<gradient:#74C0FC:#63E6BE><bold>🔢 Sudoku Started!</bold></gradient> "
                        + "<#FFD43B>(" + capitalizeWord(session.difficulty()) + " • " + puzzle.emptyCells + " empty cells)</#FFD43B> "
                        + "<#ADB5BD>Click an empty square, then pick 1–9 on the front tray.</#ADB5BD>"
                        + timerAnnouncementTag(session, puzzle.timer));
        toast(session, null, "table-sudoku",
                "<#74C0FC><bold>🔢 Sudoku (" + capitalizeWord(session.difficulty()) + ")</bold></#74C0FC>",
                "<#E9ECEF>" + puzzle.emptyCells + " cells to solve!"
                        + (puzzle.timer.isEnabled() ? " • " + puzzle.timer.config().compactRuleLabel() : "") + "</#E9ECEF>",
                "goal");
        prompt(session);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        GameSession session = services.sessions().getPlayerSession(action.playerId()).orElse(null);
        if (session == null || !session.moduleId().equals("sudoku") || isInactive(session)) return;
        Puzzle puzzle = puzzles.get(session.sessionId());
        if (puzzle == null) return;
        boolean changed = false;
        synchronized (puzzle) {
            if (isInactive(session)) return;
            if (!isCurrentHuman(session, puzzle, action.playerId())) return;
            String choice = action.data().getOrDefault("choice", "");
            if (choice.startsWith("cell:")) {
                String[] parts = choice.split(":");
                if (parts.length != 3) return;
                int row = parseInt(parts[1]);
                int col = parseInt(parts[2]);
                if (row < 0 || row > 8 || col < 0 || col > 8) return;
                if (puzzle.given[row][col]) {
                    tell(session, action.playerId(), "<#FFD43B>🔒 That cell is a locked puzzle clue.</#FFD43B>");
                } else if (puzzle.board[row][col] != 0) {
                    tell(session, action.playerId(), "<#63E6BE>✓ That cell is already solved.</#63E6BE>");
                } else {
                    puzzle.selectedRow = row;
                    puzzle.selectedColumn = col;
                    puzzle.screen = Screen.VALUE;
                    changed = true;
                }
            } else if (puzzle.screen == Screen.ROW && choice.startsWith("r")) {
                int row = number(choice);
                if (row < 0 || row > 8) return;
                puzzle.selectedRow = row;
                puzzle.screen = Screen.CELL;
                changed = true;
            } else if (choice.equals("rback") || choice.equals("vback")) {
                puzzle.selectedRow = -1;
                puzzle.selectedColumn = -1;
                puzzle.screen = Screen.ROW;
                changed = true;
            } else if (puzzle.screen == Screen.CELL && choice.startsWith("c")) {
                int column = number(choice);
                if (puzzle.selectedRow < 0 || column < 0 || column > 8) return;
                if (puzzle.given[puzzle.selectedRow][column]) {
                    tell(session, action.playerId(), "<#FFD43B>🔒 That cell is a locked puzzle clue.</#FFD43B>");
                    puzzle.screen = Screen.ROW;
                    puzzle.selectedRow = -1;
                } else if (puzzle.board[puzzle.selectedRow][column] != 0) {
                    tell(session, action.playerId(), "<#63E6BE>✓ That cell already has a correct digit.</#63E6BE>");
                    puzzle.screen = Screen.ROW;
                    puzzle.selectedRow = -1;
                } else {
                    puzzle.selectedColumn = column;
                    puzzle.screen = Screen.VALUE;
                }
                changed = true;
            } else if (puzzle.screen == Screen.VALUE && choice.startsWith("v")) {
                int value = number(choice);
                int row = puzzle.selectedRow;
                int column = puzzle.selectedColumn;
                if (row < 0 || column < 0 || value < 1 || value > 9) return;
                if (puzzle.board[row][column] != 0) {
                    puzzle.screen = Screen.ROW;
                    puzzle.selectedRow = -1;
                    puzzle.selectedColumn = -1;
                } else if (value != puzzle.solution[row][column]) {
                    int missSeat = puzzle.currentSeat;
                    puzzle.mistakes[missSeat]++;
                    tell(session, action.playerId(), "<#FF6B6B>✕ Digit <bold>" + value
                            + "</bold> conflicts with the solution at Row " + (row + 1) + ", Col " + (column + 1) + ".</#FF6B6B>");
                    toast(session, action.playerId(), "sudoku-" + value,
                            "<#FF6B6B><bold>✕ Wrong Digit (" + value + ")</bold></#FF6B6B>",
                            "<#E9ECEF>Row " + (row + 1) + ", Col " + (column + 1)
                                    + (session.totalPlayers() > 1 ? " — turn passes!" : " — try another!") + "</#E9ECEF>",
                            "warning");
                    if (session.totalPlayers() > 1) {
                        broadcastPersonalized(session, viewer ->
                                "<#FF6B6B>✕</#FF6B6B> " + coloredActor(session, missSeat, viewer, null, null)
                                        + " <#ADB5BD>missed on R" + (row + 1) + "·C" + (column + 1) + " — turn passes!</#ADB5BD>");
                        advanceSeat(session, puzzle);
                    } else {
                        puzzle.screen = Screen.VALUE;
                    }
                } else {
                    int solverSeat = puzzle.currentSeat;
                    puzzle.board[row][column] = value;
                    puzzle.solvedBySeat[solverSeat]++;
                    puzzle.moves++;
                    int remaining = puzzle.emptyCells - puzzle.moves;
                    if (session.totalPlayers() > 1) {
                        broadcastPersonalized(session, viewer ->
                                "<#51CF66>✓</#51CF66> " + coloredActor(session, solverSeat, viewer, null, null)
                                        + " <#ADB5BD>placed</#ADB5BD> <#FFD43B><bold>" + value + "</bold></#FFD43B> "
                                        + "<dark_gray>(R" + (row + 1) + "·C" + (column + 1) + " • " + remaining + " left)</dark_gray>");
                    }
                    if (puzzle.moves >= puzzle.emptyCells) {
                        int topSeat = puzzle.topScorerSeat();
                        if (topSeat < 0) {
                            session.broadcastMessage("<#FFD43B><bold>½ Sudoku Draw!</bold></#FFD43B> <#ADB5BD>Top players tied on score and accuracy.</#ADB5BD>");
                            session.end(null);
                        } else {
                            UUID winner = humanAt(session, topSeat);
                            session.end(winner != null ? winner : action.playerId());
                        }
                        return;
                    }
                    advanceSeat(session, puzzle);
                }
                changed = true;
            }
        }
        if (changed && !isInactive(session)) prompt(session);
    }

    @Override
    public void onSessionEnd(GameSession session) {
        puzzles.remove(session.sessionId());
        closeScene(session);
    }

    @Override
    public void onDisable() {
        puzzles.clear();
        closeScenes();
    }

    private void prompt(GameSession session) {
        Puzzle puzzle = puzzles.get(session.sessionId());
        if (puzzle == null || isInactive(session)) return;
        UUID player;
        int remaining;
        boolean notifyTurn;
        List<MenuOption> options = new ArrayList<>();
        synchronized (puzzle) {
            if (isInactive(session)) return;
            player = humanAt(session, puzzle.currentSeat);
            if (player == null) return;
            remaining = puzzle.emptyCells - puzzle.moves;
            updateHud(session, puzzle, player, remaining);

            notifyTurn = session.totalPlayers() > 1 && puzzle.lastNotifiedSeat != puzzle.currentSeat && puzzle.moves > 0;
            puzzle.lastNotifiedSeat = puzzle.currentSeat;

            if (puzzle.screen == Screen.ROW) {
                options.add(new MenuOption("board", "Sudoku • " + remaining + " left", boardLines(puzzle)));
                for (int row = 0; row < 9; row++) {
                    options.add(new MenuOption("r" + row, "Row " + (row + 1), List.of(rowText(puzzle, row))));
                }
            } else if (puzzle.screen == Screen.CELL && puzzle.selectedRow >= 0 && puzzle.selectedRow < 9) {
                options.add(new MenuOption("board", "Row " + (puzzle.selectedRow + 1), boardLines(puzzle)));
                for (int column = 0; column < 9; column++) {
                    int value = puzzle.board[puzzle.selectedRow][column];
                    options.add(new MenuOption("c" + column, "Cell " + (column + 1) + (value == 0 ? " • empty" : " • " + value),
                            List.of(puzzle.given[puzzle.selectedRow][column] ? "Clue" : "Select this cell")));
                }
                options.add(new MenuOption("rback", "Choose another row", List.of()));
            } else if (puzzle.selectedRow >= 0 && puzzle.selectedRow < 9
                    && puzzle.selectedColumn >= 0 && puzzle.selectedColumn < 9) {
                options.add(new MenuOption("board", "Row " + (puzzle.selectedRow + 1) + ", Col "
                        + (puzzle.selectedColumn + 1), boardLines(puzzle)));
                options.add(new MenuOption("selected:" + puzzle.selectedRow + ":" + puzzle.selectedColumn,
                        "Selected cell", List.of()));
                for (int value = 1; value <= 9; value++) {
                    options.add(new MenuOption("v" + value, "Place " + value, List.of()));
                }
                options.add(new MenuOption("vback", "Cancel selection", List.of()));
            } else {
                puzzle.screen = Screen.ROW;
                puzzle.selectedRow = -1;
                puzzle.selectedColumn = -1;
                options.add(new MenuOption("board", "Sudoku • " + remaining + " left", boardLines(puzzle)));
                for (int row = 0; row < 9; row++) {
                    options.add(new MenuOption("r" + row, "Row " + (row + 1), List.of(rowText(puzzle, row))));
                }
            }
            for (int r = 0; r < 9; r++) {
                for (int c = 0; c < 9; c++) {
                    if (puzzle.board[r][c] == 0) {
                        options.add(new MenuOption("cell:" + r + ":" + c, "Row " + (r + 1) + ", Col " + (c + 1), List.of()));
                    }
                }
            }
        }
        if (notifyTurn) {
            toast(session, player, "table-sudoku",
                    "<#51CF66><bold>🔢 Your Turn in Sudoku!</bold></#51CF66>",
                    "<#E9ECEF>" + remaining + " empty cells remaining</#E9ECEF>",
                    "turn");
        }
        openMenu(session, player, "Sudoku • " + remaining + " cells left", options, "sudoku");
    }

    private void advanceSeat(GameSession session, Puzzle puzzle) {
        puzzle.timer.onMoveCompleted(puzzle.currentSeat, System.nanoTime());
        int total = session.totalPlayers();
        for (int step = 1; step <= total; step++) {
            int candidate = (puzzle.currentSeat + step) % total;
            if (!puzzle.eliminated[candidate]) {
                puzzle.currentSeat = candidate;
                break;
            }
        }
        puzzle.screen = Screen.ROW;
        puzzle.selectedRow = -1;
        puzzle.selectedColumn = -1;
        puzzle.timer.startTurn(puzzle.currentSeat, humanAt(session, puzzle.currentSeat) != null, System.nanoTime());
    }

    private void refreshTimerHud(GameSession session, Puzzle puzzle) {
        if (isInactive(session)) return;
        int seat;
        int remaining;
        synchronized (puzzle) {
            if (isInactive(session)) return;
            seat = puzzle.currentSeat;
            remaining = puzzle.emptyCells - puzzle.moves;
        }
        updateHud(session, puzzle, humanAt(session, seat), remaining);
    }

    void handleTimeout(GameSession session, Puzzle puzzle, int timedOutSeat) {
        boolean reprompt = false;
        synchronized (puzzle) {
            if (isInactive(session)) return;
            if (puzzle.timer.config().mode() == MatchTimerConfig.Mode.MATCH_LIMIT) {
                session.broadcastMessage("<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> <#ADB5BD>Sudoku time limit reached ("
                        + puzzle.moves + "/" + puzzle.emptyCells + " solved).</#ADB5BD>");
                toast(session, null, "table-sudoku",
                        "<#FF6B6B><bold>⏱ Time's Up!</bold></#FF6B6B>",
                        "<#E9ECEF>Solved " + puzzle.moves + "/" + puzzle.emptyCells + " cells</#E9ECEF>", "warning");
                if (session.totalPlayers() > 1) {
                    int topSeat = puzzle.topScorerSeat();
                    session.end(topSeat >= 0 ? humanAt(session, topSeat) : null);
                } else {
                    session.end(null);
                }
                return;
            }
            if (puzzle.currentSeat != timedOutSeat || puzzle.eliminated[timedOutSeat]) return;
            if (puzzle.timer.config().timeoutBehavior() == MatchTimerConfig.TimeoutBehavior.ELIMINATE) {
                if (session.totalPlayers() <= 1) {
                    session.broadcastMessage("<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> <#ADB5BD>You ran out of time ("
                            + puzzle.moves + "/" + puzzle.emptyCells + " solved).</#ADB5BD>");
                    session.end(null);
                    return;
                }
                puzzle.eliminated[timedOutSeat] = true;
                broadcastPersonalized(session, viewer ->
                        "<bold><#FF6B6B>⏱ Time's Up!</#FF6B6B></bold> "
                                + coloredActor(session, timedOutSeat, viewer, null, null)
                                + " <#FF6B6B>is OUT of the Sudoku race!</#FF6B6B>");
                int remaining = 0;
                int survivor = -1;
                for (int s = 0; s < puzzle.eliminated.length; s++) {
                    if (!puzzle.eliminated[s]) { remaining++; survivor = s; }
                }
                if (remaining == 1) {
                    session.end(humanAt(session, survivor));
                    return;
                }
                if (remaining == 0) {
                    session.end(null);
                    return;
                }
                advanceSeat(session, puzzle);
                reprompt = true;
            } else {
                // SKIP_TURN
                if (session.totalPlayers() > 1) {
                    broadcastPersonalized(session, viewer ->
                            "<#FFD43B>⏱ Time's up!</#FFD43B> "
                                    + coloredActor(session, timedOutSeat, viewer, null, null)
                                    + " <#ADB5BD>lost their turn!</#ADB5BD>");
                    advanceSeat(session, puzzle);
                } else {
                    puzzle.mistakes[0]++;
                    tell(session, humanAt(session, 0), "<#FFD43B>⏱ Move timer expired! (+1 miss) — timer reset.</#FFD43B>");
                    puzzle.timer.startTurn(0, true, System.nanoTime());
                }
                reprompt = true;
            }
        }
        if (reprompt && !isInactive(session)) prompt(session);
    }

    private void updateHud(GameSession session, Puzzle puzzle, UUID activeHuman, int remaining) {
        int turn = puzzle.currentSeat;
        String clockTag = puzzle.timer.isEnabled() ? " <dark_gray>|</dark_gray> " + puzzle.timer.formatHudBadge() : "";
        session.updateMatchHud(activeHuman, puzzle.timer.activeProgress(), puzzle.timer.isUrgent(),
                viewer -> (viewer != null && viewer.equals(activeHuman)
                        ? "<bold><#51CF66>▶ YOUR TURN</#51CF66></bold>"
                        : "<#FFD43B>⏳ Turn:</#FFD43B> " + coloredActor(session, turn, viewer, null, null))
                        + " <dark_gray>•</dark_gray> <#74C0FC>Solved: " + puzzle.moves + "/" + puzzle.emptyCells + "</#74C0FC>"
                        + " <dark_gray>(" + remaining + " left)</dark_gray>" + clockTag,
                viewer -> {
                    List<String> lines = new ArrayList<>();
                    for (int s = 0; s < session.totalPlayers(); s++) {
                        if (puzzle.eliminated[s]) {
                            lines.add("<dark_gray>✕ </dark_gray>" + coloredActor(session, s, viewer, null, null)
                                    + " <dark_gray>—</dark_gray> <#FF6B6B>OUT</#FF6B6B>");
                            continue;
                        }
                        String prefix = s == turn ? "<#51CF66>▶ </#51CF66>" : "<dark_gray>• </dark_gray>";
                        lines.add(prefix + coloredActor(session, s, viewer, null, null)
                                + " <dark_gray>—</dark_gray> <#51CF66>" + puzzle.solvedBySeat[s] + " solved</#51CF66>"
                                + (puzzle.mistakes[s] > 0 ? " <dark_gray>•</dark_gray> <#FF6B6B>" + puzzle.mistakes[s] + " miss</#FF6B6B>" : "")
                                + puzzle.timer.formatSeatClockMini(s));
                    }
                    return lines;
                });
    }

    private boolean isCurrentHuman(GameSession session, Puzzle puzzle, UUID player) {
        return !puzzle.eliminated[puzzle.currentSeat] && player.equals(humanAt(session, puzzle.currentSeat));
    }

    private static String rowText(Puzzle puzzle, int row) {
        StringBuilder result = new StringBuilder();
        for (int value : puzzle.board[row]) result.append(value == 0 ? "· " : value + " ");
        return result.toString().trim();
    }

    private static List<String> boardLines(Puzzle puzzle) {
        List<String> lines = new ArrayList<>();
        for (int row = 0; row < 9; row++) {
            lines.add("Grid r" + row + ": " + rowText(puzzle, row));
            StringBuilder clues = new StringBuilder("Clues r").append(row).append(": ");
            for (int col = 0; col < 9; col++) clues.append(puzzle.given[row][col] ? '1' : '0');
            lines.add(clues.toString());
        }
        return lines;
    }

    private static int number(String value) {
        try { return Integer.parseInt(value.substring(1)); }
        catch (RuntimeException ignored) { return -1; }
    }

    private static int parseInt(String value) {
        try { return Integer.parseInt(value); }
        catch (RuntimeException ignored) { return -1; }
    }

    private enum Screen { ROW, CELL, VALUE }

    static final class Puzzle {
        final String difficulty;
        final int[][] board = new int[9][9];
        final int[][] solution = new int[9][9];
        final boolean[][] given = new boolean[9][9];
        final int[] solvedBySeat;
        final int[] mistakes;
        final boolean[] eliminated;
        final MatchTimer timer;
        final int emptyCells;
        int moves;
        int currentSeat;
        int lastNotifiedSeat = -1;
        int selectedRow = -1;
        int selectedColumn = -1;
        Screen screen = Screen.ROW;

        Puzzle(String difficulty) {
            this(difficulty, 1, new MatchTimer(MatchTimerConfig.unlimited(), 1));
        }

        Puzzle(String difficulty, int seats) {
            this(difficulty, seats, new MatchTimer(MatchTimerConfig.unlimited(), seats));
        }

        Puzzle(String difficulty, int seats, MatchTimer timer) {
            this.difficulty = difficulty;
            this.timer = timer;
            int count = Math.max(1, seats);
            this.solvedBySeat = new int[count];
            this.mistakes = new int[count];
            this.eliminated = new boolean[count];
            int holes = switch (difficulty) {
                case "easy" -> 35;
                case "hard" -> 52;
                case "expert" -> 58;
                default -> 45;
            };
            List<Integer> digits = new ArrayList<>(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9));
            Collections.shuffle(digits);
            int[] rowOrder = shuffledBands();
            int[] colOrder = shuffledBands();
            for (int r = 0; r < 9; r++) {
                for (int c = 0; c < 9; c++) {
                    int base = (rowOrder[r] * 3 + rowOrder[r] / 3 + colOrder[c]) % 9;
                    solution[r][c] = digits.get(base);
                    board[r][c] = solution[r][c];
                }
            }
            List<Integer> cells = new ArrayList<>(81);
            for (int i = 0; i < 81; i++) cells.add(i);
            int bestRemoved = -1;
            int[][] bestBoard = new int[9][9];
            for (int attempt = 0; attempt < 16; attempt++) {
                for (int r = 0; r < 9; r++) System.arraycopy(solution[r], 0, board[r], 0, 9);
                Collections.shuffle(cells);
                int removed = 0;
                for (int idx : cells) {
                    if (removed >= holes) break;
                    int r = idx / 9;
                    int c = idx % 9;
                    int backup = board[r][c];
                    board[r][c] = 0;
                    if (countSolutions(board, 2) == 1) {
                        removed++;
                    } else {
                        board[r][c] = backup;
                    }
                }
                if (removed > bestRemoved) {
                    bestRemoved = removed;
                    for (int r = 0; r < 9; r++) System.arraycopy(board[r], 0, bestBoard[r], 0, 9);
                }
                if (bestRemoved >= holes) break;
            }
            for (int row = 0; row < 9; row++) {
                System.arraycopy(bestBoard[row], 0, board[row], 0, 9);
                for (int column = 0; column < 9; column++) given[row][column] = board[row][column] != 0;
            }
            emptyCells = bestRemoved;
        }

        int topScorerSeat() {
            int best = -1;
            int bestScore = Integer.MIN_VALUE;
            boolean tied = false;
            for (int i = 0; i < solvedBySeat.length; i++) {
                if (eliminated[i]) continue;
                int score = solvedBySeat[i] - mistakes[i];
                if (best < 0 || score > bestScore || (score == bestScore && mistakes[i] < mistakes[best])) {
                    best = i;
                    bestScore = score;
                    tied = false;
                } else if (score == bestScore && mistakes[i] == mistakes[best]) {
                    tied = true;
                }
            }
            return (solvedBySeat.length > 1 && tied) ? -1 : best;
        }

        private static int countSolutions(int[][] grid, int limit) {
            int bestR = -1, bestC = -1, bestMask = 0, bestCount = 10;
            for (int r = 0; r < 9; r++) {
                for (int c = 0; c < 9; c++) {
                    if (grid[r][c] != 0) continue;
                    int used = 0;
                    for (int k = 0; k < 9; k++) {
                        if (grid[r][k] != 0) used |= 1 << grid[r][k];
                        if (grid[k][c] != 0) used |= 1 << grid[k][c];
                    }
                    int br = (r / 3) * 3, bc = (c / 3) * 3;
                    for (int dr = 0; dr < 3; dr++) {
                        for (int dc = 0; dc < 3; dc++) {
                            int v = grid[br + dr][bc + dc];
                            if (v != 0) used |= 1 << v;
                        }
                    }
                    int avail = (~used) & 0x3FE;
                    int cnt = Integer.bitCount(avail);
                    if (cnt == 0) return 0;
                    if (cnt < bestCount) {
                        bestCount = cnt;
                        bestR = r;
                        bestC = c;
                        bestMask = avail;
                        if (cnt == 1) break;
                    }
                }
                if (bestCount == 1) break;
            }
            if (bestR == -1) return 1;
            int found = 0;
            for (int d = 1; d <= 9; d++) {
                if ((bestMask & (1 << d)) == 0) continue;
                grid[bestR][bestC] = d;
                found += countSolutions(grid, limit - found);
                grid[bestR][bestC] = 0;
                if (found >= limit) return found;
            }
            return found;
        }

        private static int[] shuffledBands() {
            List<Integer> bands = new ArrayList<>(List.of(0, 1, 2));
            Collections.shuffle(bands);
            int[] result = new int[9];
            int idx = 0;
            for (int band : bands) {
                List<Integer> offsets = new ArrayList<>(List.of(0, 1, 2));
                Collections.shuffle(offsets);
                for (int offset : offsets) result[idx++] = band * 3 + offset;
            }
            return result;
        }
    }
}
