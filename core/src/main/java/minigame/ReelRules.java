package minigame;

import java.util.Random;

/**
 * The fight with the fish. Hold to lift the net, let go and it sinks; while the fish is inside it comes closer.
 * It swims calmly, then bolts to one end, and now and then it leaps out of the water: who still pulls then loses a good
 * part of the line. Heights are 0 to 100.
 */
final class ReelRules {

    enum Mood { CALM, RUN, LEAP }

    static final int LEAP = 66, WARNING = 32; // ticks of a leap, and of those in which pulling does no harm yet

    private final Random random;
    final int strength;
    /** How tall the net is. */
    final float size;
    /** close: how near the fish is. 0 is gone and 100 caught. */
    float net, netSpeed, fish = 46, aim = 62, close = 32;
    Mood mood = Mood.CALM;
    /** Ticks in this mood. */
    int since;
    /** Whether the line was given free in the last leap. */
    boolean gaveLine;
    private int rest, leaps, untilRun;

    ReelRules(int strength, Random random) {
        this.strength = strength;
        this.random = random;
        size = 42 - strength * 2.6f;
        net = 46 - size / 2;
        leaps = strength < 3 ? 1 : strength < 5 ? 2 : 3;
        untilRun = 130 + random.nextInt(60);
    }

    boolean inside() { return fish >= net - 1 && fish <= net + size + 1; }
    boolean caught() { return close >= 100; }
    boolean gone()   { return close <= 0; }

    /** Where the next leap comes: evenly on the way from the start to the catch. */
    private float nextLeap() { int all = strength < 3 ? 1 : strength < 5 ? 2 : 3; return 32 + 68f * (all - leaps + 1) / (all + 1); }

    private void turn(Mood to) { mood = to; since = 0; }

    void tick(boolean hold) {
        since++;
        if (mood == Mood.LEAP) {                                    // the net waits
            if (since == LEAP) {
                close += gaveLine ? 7 : 0;
                turn(Mood.CALM);
                rest = 30;
                untilRun = 120;
            } else if (since > WARNING && hold && gaveLine) {
                gaveLine = false;
                close = Math.max(6, close - 13 - strength);
            }
            return;
        }
        netSpeed += hold ? 0.17f : -0.15f;
        netSpeed *= 0.97f;
        net += netSpeed;
        if (net < 0)          { net = 0;          netSpeed = Math.abs(netSpeed) > 1 ? -netSpeed * 0.35f : 0; }
        if (net > 100 - size) { net = 100 - size; netSpeed = Math.abs(netSpeed) > 1 ? -netSpeed * 0.35f : 0; }

        if (mood == Mood.RUN && since > 34 + strength * 4) { turn(Mood.CALM); untilRun = 150 - strength * 10 + random.nextInt(90); }
        if (mood == Mood.CALM && --untilRun <= 0) {                 // off to the other side
            turn(Mood.RUN);
            aim = fish > 50 ? 8 + random.nextInt(14) : 78 + random.nextInt(16);
            rest = 60;
        }
        if (--rest <= 0) {
            float far = 16 + strength * 8;
            float from = random.nextInt(5) == 0 ? 4 : 34;           // rarely on the ground, or one could just wait there
            aim = Math.max(from, Math.min(96, fish + (random.nextFloat() * 2 - 1) * far));
            rest = 72 - strength * 6 + random.nextInt(40);
        }
        float pace = (0.32f + strength * 0.1f) * (mood == Mood.RUN ? 1.55f : 1), way = aim - fish;
        fish += Math.max(-pace, Math.min(pace, way * 0.09f));
        close += inside() ? 0.24f - strength * 0.015f : -0.17f - strength * 0.012f;
        if (leaps > 0 && close >= nextLeap()) {
            leaps--;
            gaveLine = true;
            turn(Mood.LEAP);
        }
    }
}
