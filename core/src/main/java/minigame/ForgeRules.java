package minigame;

import java.util.Random;

/** Three blows on hot iron. A marker runs to and fro over the bar; each time the bright field is smaller and the marker faster. */
final class ForgeRules {

    static final int BLOWS = 3, LENGTH = 200;
    private static final float[] WIDTH = { 46, 34, 24 }, SPEED = { 2.0f, 2.7f, 3.4f };
    private static final float HEART = 3.5f;

    enum Blow { MISSED, GOOD, PERFECT }

    private final Random random;
    int blow, good, perfect;
    float at, field;
    private int way = 1;

    ForgeRules(Random random) {
        this.random = random;
        next();
    }

    float width() { return WIDTH[Math.min(blow, BLOWS - 1)]; }
    boolean isDone() { return blow >= BLOWS; }
    /** Every blow was good: the piece is better than others of its kind. */
    boolean isFine() { return good == BLOWS; }

    /** The marker starts at the left end, the field is never right there. */
    private void next() {
        at = 0;
        way = 1;
        float half = width() / 2;
        field = 60 + half + random.nextFloat() * (LENGTH - 60 - 2 * half);
    }

    void tick() {
        at += way * SPEED[Math.min(blow, BLOWS - 1)];
        if (at >= LENGTH) { at = LENGTH; way = -1; }
        else if (at <= 0) { at = 0; way = 1; }
    }

    Blow strike() {
        float off = Math.abs(at - field);
        Blow b = off <= HEART ? Blow.PERFECT : off <= width() / 2 ? Blow.GOOD : Blow.MISSED;
        if (b != Blow.MISSED) good++;
        if (b == Blow.PERFECT) perfect++;
        return b;
    }

    void go() { if (++blow < BLOWS) next(); }
}
