package io.github.tis199.gamecraft.sudoku;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SudokuPuzzleTest {
    @Test
    void generatedPuzzlesAreValidSudokuGridsWithExactHoleCounts() {
        record Case(String difficulty, int expectedHoles) { }
        List<Case> cases = List.of(
                new Case("easy", 35),
                new Case("medium", 45),
                new Case("hard", 52),
                new Case("expert", 58)
        );
        for (Case testCase : cases) {
            SudokuModule.Puzzle puzzle = new SudokuModule.Puzzle(testCase.difficulty());
            assertEquals(testCase.expectedHoles(), puzzle.emptyCells);

            int holes = 0;
            for (int r = 0; r < 9; r++) {
                Set<Integer> rowSet = new HashSet<>();
                Set<Integer> colSet = new HashSet<>();
                for (int c = 0; c < 9; c++) {
                    int sol = puzzle.solution[r][c];
                    assertTrue(sol >= 1 && sol <= 9);
                    rowSet.add(sol);
                    colSet.add(puzzle.solution[c][r]);
                    if (puzzle.board[r][c] == 0) {
                        holes++;
                        assertTrue(!puzzle.given[r][c]);
                    } else {
                        assertEquals(sol, puzzle.board[r][c]);
                        assertTrue(puzzle.given[r][c]);
                    }
                }
                assertEquals(9, rowSet.size(), "Row " + r + " must contain digits 1-9");
                assertEquals(9, colSet.size(), "Column " + r + " must contain digits 1-9");
            }
            assertEquals(testCase.expectedHoles(), holes);

            for (int br = 0; br < 3; br++) {
                for (int bc = 0; bc < 3; bc++) {
                    Set<Integer> box = new HashSet<>();
                    for (int dr = 0; dr < 3; dr++) {
                        for (int dc = 0; dc < 3; dc++) {
                            box.add(puzzle.solution[br * 3 + dr][bc * 3 + dc]);
                        }
                    }
                    assertEquals(9, box.size(), "3x3 box (" + br + "," + bc + ") must contain digits 1-9");
                }
            }
        }
    }

    @Test
    void generatesDistinctRandomizedSolutions() {
        Set<String> signatures = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            SudokuModule.Puzzle p = new SudokuModule.Puzzle("medium");
            signatures.add(Arrays.deepToString(p.solution));
        }
        assertTrue(signatures.size() > 1, "Expected randomized Sudoku solutions rather than a single static grid");
    }
}
