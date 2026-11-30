package io.github.tis199.gamecraft.blackjack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/** A single hand of Blackjack, with the dealer standing on all 17s. */
final class BlackjackRound {
    enum Outcome {
        BLACKJACK("Blackjack! You win.", true),
        WIN("You win.", true),
        DEALER_BUST("Dealer busts. You win.", true),
        DEALER_BLACKJACK("Dealer has blackjack.", false),
        PLAYER_BUST("You bust. Dealer wins.", false),
        LOSS("Dealer wins.", false),
        TIMEOUT("Time's up. Dealer wins.", false),
        PUSH("Push. It's a tie.", false);

        final String label;
        final boolean playerWon;

        Outcome(String label, boolean playerWon) {
            this.label = label;
            this.playerWon = playerWon;
        }
    }

    record Card(int rank, char suit) {
        int value() {
            return Math.min(rank, 10);
        }

        String label() {
            return switch (rank) {
                case 1 -> "A" + suit;
                case 11 -> "J" + suit;
                case 12 -> "Q" + suit;
                case 13 -> "K" + suit;
                default -> Integer.toString(rank) + suit;
            };
        }
    }

    private final Deque<Card> deck;
    private final List<Card> player = new ArrayList<>();
    private final List<Card> dealer = new ArrayList<>();
    private Outcome outcome;

    static BlackjackRound deal() {
        List<Card> deck = new ArrayList<>(52);
        for (char suit : new char[]{'♥', '♦', '♣', '♠'}) {
            for (int rank = 1; rank <= 13; rank++) deck.add(new Card(rank, suit));
        }
        Collections.shuffle(deck);
        return new BlackjackRound(deck);
    }

    BlackjackRound(List<Card> deck) {
        this.deck = new ArrayDeque<>(deck);
        player.add(this.deck.removeFirst());
        dealer.add(this.deck.removeFirst());
        player.add(this.deck.removeFirst());
        dealer.add(this.deck.removeFirst());

        boolean playerBlackjack = total(player) == 21;
        boolean dealerBlackjack = total(dealer) == 21;
        if (playerBlackjack && dealerBlackjack) outcome = Outcome.PUSH;
        else if (playerBlackjack) outcome = Outcome.BLACKJACK;
        else if (dealerBlackjack) outcome = Outcome.DEALER_BLACKJACK;
    }

    List<Card> playerCards() {
        return List.copyOf(player);
    }

    List<Card> visibleDealerCards() {
        return outcome == null ? List.of(dealer.getFirst()) : List.copyOf(dealer);
    }

    Outcome outcome() {
        return outcome;
    }

    void hit() {
        if (outcome != null) return;
        player.add(deck.removeFirst());
        int score = total(player);
        if (score > 21) outcome = Outcome.PLAYER_BUST;
        else if (score == 21) stand();
    }

    void stand() {
        if (outcome != null) return;
        int dealerScore = total(dealer);
        while (dealerScore < 17) {
            dealer.add(deck.removeFirst());
            dealerScore = total(dealer);
        }
        int playerScore = total(player);
        if (dealerScore > 21) outcome = Outcome.DEALER_BUST;
        else if (playerScore > dealerScore) outcome = Outcome.WIN;
        else if (playerScore < dealerScore) outcome = Outcome.LOSS;
        else outcome = Outcome.PUSH;
    }

    void timeOut() {
        if (outcome == null) outcome = Outcome.TIMEOUT;
    }

    static int total(List<Card> hand) {
        int total = 0;
        boolean hasAce = false;
        for (Card card : hand) {
            total += card.value();
            hasAce |= card.rank() == 1;
        }
        return hasAce && total + 10 <= 21 ? total + 10 : total;
    }
}
