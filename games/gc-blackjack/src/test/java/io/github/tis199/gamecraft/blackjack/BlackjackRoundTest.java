package io.github.tis199.gamecraft.blackjack;

import io.github.tis199.gamecraft.blackjack.BlackjackRound.Card;
import io.github.tis199.gamecraft.blackjack.BlackjackRound.Outcome;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BlackjackRoundTest {
    @Test
    void countsAtMostOneAceAsElevenAndDowngradesItBeforeBusting() {
        assertEquals(12, BlackjackRound.total(List.of(card(1), card(1))));
        assertEquals(21, BlackjackRound.total(List.of(card(1), card(1), card(9))));
        assertEquals(12, BlackjackRound.total(List.of(card(1), card(1), card(13))));
    }

    @Test
    void settlesOpeningBlackjacksBeforeEitherSideDraws() {
        assertEquals(Outcome.BLACKJACK, round(1, 7, 13, 9).outcome());
        assertEquals(Outcome.DEALER_BLACKJACK, round(8, 1, 8, 12).outcome());
        assertEquals(Outcome.PUSH, round(1, 1, 13, 12).outcome());
    }

    @Test
    void hidesTheHoleCardUntilStandAndDealerStandsOnSoftSeventeen() {
        BlackjackRound round = round(10, 1, 7, 6);
        assertEquals(List.of(card(1)), round.visibleDealerCards());
        assertNull(round.outcome());

        round.stand();

        assertEquals(Outcome.PUSH, round.outcome());
        assertEquals(List.of(card(1), card(6)), round.visibleDealerCards());
    }

    @Test
    void dealerDrawsBelowSeventeenAndLosesOnBust() {
        BlackjackRound round = round(10, 9, 8, 4, 3, 12);
        round.stand();

        assertEquals(Outcome.DEALER_BUST, round.outcome());
        assertEquals(26, BlackjackRound.total(round.visibleDealerCards()));
    }

    @Test
    void playerBustEndsTheHandWithoutAnotherDealerDraw() {
        BlackjackRound round = round(10, 3, 9, 4, 5);
        round.hit();
        round.stand();
        round.hit();

        assertEquals(Outcome.PLAYER_BUST, round.outcome());
        assertEquals(3, round.playerCards().size());
        assertEquals(List.of(card(3), card(4)), round.visibleDealerCards());
    }

    @Test
    void hittingToTwentyOneAutomaticallyResolvesTheHand() {
        BlackjackRound round = round(10, 9, 5, 9, 2, 4);
        round.hit();
        assertNull(round.outcome());
        assertEquals(17, BlackjackRound.total(round.playerCards()));

        round.hit();

        assertEquals(Outcome.WIN, round.outcome());
        assertEquals(21, BlackjackRound.total(round.playerCards()));
    }

    @Test
    void timeoutRevealsTheHoleCardAndPreventsFurtherPlay() {
        BlackjackRound round = round(10, 3, 9, 4);
        round.timeOut();
        round.hit();

        assertEquals(Outcome.TIMEOUT, round.outcome());
        assertEquals(List.of(card(3), card(4)), round.visibleDealerCards());
    }

    private static BlackjackRound round(int... ranks) {
        return new BlackjackRound(Arrays.stream(ranks).mapToObj(BlackjackRoundTest::card).toList());
    }

    private static Card card(int rank) {
        return new Card(rank, '♣');
    }
}
