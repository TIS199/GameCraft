package io.github.tis199.gamecraft.chinesecheckers;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChineseCheckersBoardTest {
    @Test
    void starHasExactly121ValidHolesAndSixPointedTips() {
        ChineseCheckersBoard board = new ChineseCheckersBoard(2);
        Set<HexPosition> valid = board.validPositions();
        assertEquals(121, valid.size());

        // True 6-pointed Chinese Checkers star tips at radius 8 from center (0, 0).
        List<HexPosition> tips = List.of(
                new HexPosition(8, -4),
                new HexPosition(4, 4),
                new HexPosition(-4, 8),
                new HexPosition(-8, 4),
                new HexPosition(-4, -4),
                new HexPosition(4, -8)
        );
        for (HexPosition tip : tips) {
            assertTrue(valid.contains(tip), "Expected star tip " + tip + " to be valid");
        }
        // Adjacent to tip (8,-4) along depth 4 should NOT exist (row at depth 4 has only 1 hole, not 4!).
        assertFalse(valid.contains(new HexPosition(8, -3)));
        assertFalse(valid.contains(new HexPosition(8, -1)));
    }

    @Test
    void everySupportedPlayerCountStartsWithTenPiecesPerSeat() {
        for (int players = 2; players <= 6; players++) {
            ChineseCheckersBoard board = new ChineseCheckersBoard(players);
            assertEquals(players * 10, board.pieces().size());
            for (int seat = 0; seat < players; seat++) {
                int s = seat;
                long count = board.pieces().values().stream().filter(v -> v == s).count();
                assertEquals(10, count, "Seat " + seat + " should have 10 pieces");
                assertFalse(board.legalMoves(seat).isEmpty());
                assertFalse(board.hasPlayerWon(seat));
            }
        }
    }

    @Test
    void supportsSingleStepsAndHopsOverAdjacentPieces() {
        ChineseCheckersBoard board = new ChineseCheckersBoard(2);
        // Piece at (6, -3) sits behind (5, -3) and can hop over it into (4, -3) inside the center hexagon.
        HexPosition backPiece = new HexPosition(6, -3);
        assertEquals(0, board.pieces().get(backPiece));
        List<HexPosition> dests = board.legalDestinations(backPiece, 0);
        assertTrue(dests.contains(new HexPosition(4, -3)), "Expected hop from (6,-3) over (5,-3) to (4,-3), got " + dests);

        board.move(backPiece, new HexPosition(4, -3), 0);
        assertEquals(0, board.pieces().get(new HexPosition(4, -3)));
        assertFalse(board.pieces().containsKey(backPiece));
    }
}
