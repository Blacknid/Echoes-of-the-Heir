package minigame;

import java.util.Random;

/**
 * "Ink and Gold": one die. 2 to 6 are added up, the 1 is an ink blot and loses the round at once.
 * Who stops first keeps the sum; the other one has to do better, and always goes on until a fixed sum.
 */
final class DiceRules {

    /** The other one stops at this sum. With it even a perfect player wins a little less than half of the coins. */
    static final int STOPS_AT = 10;

    enum Result { NONE, WON, LOST, EVEN }

    final Random dice;
    int mine, his;
    Result result = Result.NONE;

    DiceRules(Random dice) { this.dice = dice; }

    void begin() { mine = his = 0; result = Result.NONE; }

    int roll() { return 1 + dice.nextInt(6); }

    void mine(int eyes) {
        if (eyes == 1) { mine = 0; result = Result.LOST; }
        else mine += eyes;
    }

    /** True while he rolls again. */
    boolean his(int eyes) {
        if (eyes == 1) { his = 0; result = Result.WON; return false; }
        his += eyes;
        if (his < STOPS_AT) return true;
        result = mine > his ? Result.WON : mine < his ? Result.LOST : Result.EVEN;
        return false;
    }

    /** What comes back for a bet that was already paid. */
    int pays(int bet) { return result == Result.WON ? 2 * bet : result == Result.EVEN ? bet : 0; }
}
