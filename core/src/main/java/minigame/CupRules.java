package minigame;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A coin under one of three cups. It really stays there: only the cups change places, faster in every round. */
final class CupRules {

    static final int ROUNDS = 4;
    private static final int[] MOVES = { 5, 7, 9, 12 }, TICKS = { 24, 19, 15, 12 };
    /** What a round found makes of five coins, besides the five. */
    private static final int[] WINS = { 2, 5, 10, 15 };

    /** Two cups change places (kind 0), all three go round (1), or two only pretend to (2). */
    record Move(int kind, int a, int b) { }

    private final Random random;
    /** The place of the coin, 0 to 2, and the round, from 0. */
    int coin, round;
    final List<Move> moves = new ArrayList<>();

    CupRules(Random random) { this.random = random; }

    void begin() {
        round = 0;
        coin = random.nextInt(3);
        shuffle();
    }

    void goOn() {
        round++;
        shuffle();
    }

    int ticks() { return TICKS[round]; }

    private void shuffle() {
        moves.clear();
        int last = -1;
        for (int i = 0; i < MOVES[round]; i++) {
            int kind = round >= 2 && random.nextInt(4) == 0 ? 1 : round == 3 && random.nextInt(5) == 0 ? 2 : 0;
            int out = random.nextInt(3);                                 // who stays; not the same three times over
            if (out == last) out = (out + 1 + random.nextInt(2)) % 3;
            last = out;
            moves.add(new Move(kind, (out + 1) % 3, (out + 2) % 3));
        }
    }

    /** Where a cup from this place stands after the move. */
    static int after(Move m, int place) {
        return switch (m.kind) {
            case 1 -> (place + 1) % 3;
            case 2 -> place;
            default -> place == m.a ? m.b : place == m.b ? m.a : place;
        };
    }

    void done(Move m) { coin = after(m, coin); }

    static int win(int bet, int round) { return round < 0 ? 0 : bet * WINS[Math.min(round, ROUNDS - 1)] / 5; }
}
