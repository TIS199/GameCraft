package io.github.tis199.gamecraft.checkers;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckersBoardTest {
    @Test
    void initialPositionHasTwelvePiecesPerSideAndSevenOpeningMoves() {
        CheckersBoard board = new CheckersBoard();
        int red = 0;
        int black = 0;
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                CheckersPiece p = board.getPiece(r, f);
                if (p == CheckersPiece.RED) red++;
                else if (p == CheckersPiece.BLACK) black++;
            }
        }
        assertEquals(12, red);
        assertEquals(12, black);
        assertEquals(7, board.legalMoves(0).size());
        assertEquals(7, board.legalMoves(1).size());
    }

    @Test
    void capturesAreCompulsoryWhenAvailable() {
        CheckersBoard board = new CheckersBoard();
        // Dark squares satisfy (rank + file) % 2 == 1:
        // Red moves (2,3) -> (3,4)
        CheckersBoard.Move redOpening = board.legalMoves(0).stream()
                .filter(m -> m.path().get(0).equals(new CheckersBoard.Square(2, 3))
                        && m.path().get(1).equals(new CheckersBoard.Square(3, 4)))
                .findFirst().orElseThrow();
        board.move(redOpening, 0);

        // Black moves (5,6) -> (4,5) — sets up compulsory capture (3,4) x (5,6) over (4,5)
        CheckersBoard.Move blackReply = board.legalMoves(1).stream()
                .filter(m -> m.path().get(0).equals(new CheckersBoard.Square(5, 6))
                        && m.path().get(1).equals(new CheckersBoard.Square(4, 5)))
                .findFirst().orElseThrow();
        board.move(blackReply, 1);

        List<CheckersBoard.Move> redMoves = board.legalMoves(0);
        assertFalse(redMoves.isEmpty());
        assertTrue(redMoves.stream().allMatch(m -> m.captures() > 0),
                "All legal moves must be captures when a capture exists: " + redMoves);

        CheckersBoard.Move capture = redMoves.get(0);
        board.move(capture, 0);
        assertNull(board.getPiece(4, 5), "Captured black piece should be removed");
        assertNotNull(board.getPiece(5, 6), "Capturing red piece should land on (5,6)");
    }
}
