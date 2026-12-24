package data;

import java.util.Map;
import java.util.function.BooleanSupplier;

import entity.Entity;
import entity.GroundShadow;
import gfx.Sprite;
import main.GamePanel;

/**
 * Which picture of its {@link MonsterSheet} a monster or boss shows while it stands, walks, shoots or waits. Being
 * hit, dying and attacks come before this, see {@link DataDrivenMonster}, {@link MonsterAttack} and {@link entity.Boss}.
 */
public final class MonsterMoves {

    /** Ticks: one picture of breathing, one of waiting; how long the shot takes to swing out; the least and the most between two waits. */
    private static final int BREATH = 13, WAIT = 9, RELEASE = 18, AIM = 20, PAUSE = 200, MORE = 420;
    /** It has stopped once it has not moved for this long; slow ones do not move in every tick. */
    private static final int STOPPED = 4;
    private static final int WAKES_AT = 3, WAKES = 3;               // tiles; ticks for one picture

    private final GamePanel gp;
    private final Entity me;
    private final BooleanSupplier bored;                            // it has nothing to do
    private MonsterSheet look;
    private final float stride;                                     // pixels it covers in one round of its walk
    private final boolean hides;
    private final int hover;                                        // art pixels between it and its shadow
    private final GroundShadow.Feet[] feet = new GroundShadow.Feet[4];
    private final int light;

    private int lastX, lastY, still = STOPPED, clock, toWait, waits = -1, aimed = -1, sinceShot = -1, awake;
    private float walked;

    MonsterMoves(GamePanel gp, DataDrivenMonster me, MonsterSheet look, Map<String, String> def) {
        this(gp, me, look, MonsterFactory.intVal(def, "stride", 40), MonsterFactory.intVal(def, "hover", 0), MonsterFactory.boolVal(def, "hides", false), me::isBored);
    }

    /** @param stride pixels it covers in one round of its walk
     *  @param hover art pixels between it and its shadow */
    public MonsterMoves(GamePanel gp, Entity me, MonsterSheet look, int stride, int hover, boolean hides, BooleanSupplier bored) {
        this.gp = gp;
        this.me = me;
        this.look = look;
        this.stride = Math.max(4, stride) * gp.tileSize / 64f;
        this.hides = hides;
        this.hover = hover;
        this.bored = bored;
        light = me.lightRadius;
        lastX = me.worldX;
        lastY = me.worldY;
        clock = (int) (Math.random() * 1000);                       // so that a group does not breathe as one
        walked = (float) Math.random() * stride;
        toWait = nextWait();
        if (hides) showLight(false);
    }

    /** It looks like this from now on. */
    public void wears(MonsterSheet look) {
        this.look = look;
        java.util.Arrays.fill(feet, null);
        waits = -1;
    }

    private static int nextWait() { return PAUSE + (int) (Math.random() * MORE); }

    private int count(MonsterSheet.Act act) { return look.row(act, me.direction).length; }

    /** Each tick in which it is alive. */
    public void tick(boolean strikes) {
        clock++;
        double far = Math.hypot(me.worldX - lastX, me.worldY - lastY);
        lastX = me.worldX;
        lastY = me.worldY;
        if (far > 0 && far < gp.tileSize && !strikes) {
            walked += (float) far;
            still = 0;
        } else if (still < STOPPED) still++;
        if (sinceShot >= 0 && ++sinceShot >= RELEASE) sinceShot = -1;
        if (aimed >= 0 && --aimed < 0) aimedFor = 0;

        if (hides) {
            boolean up = me.life < me.maxLife || me.isPlayerInRange(WAKES_AT * gp.tileSize);
            int all = WAKES * (count(MonsterSheet.Act.WAIT) - 1);
            awake = Math.max(0, Math.min(all, awake + (up ? 1 : -1)));
            showLight(awake > all / 2);
            return;
        }
        if (strikes || still < STOPPED || sinceShot >= 0 || !bored.getAsBoolean()) {
            waits = -1;
            toWait = Math.max(toWait, 60);
        } else if (waits >= 0) {
            if (++waits >= WAIT * count(MonsterSheet.Act.WAIT)) {
                waits = -1;
                toWait = nextWait();
            }
        } else if (--toWait <= 0) waits = 0;
    }

    private void showLight(boolean on) {
        me.lightRadius = on ? light : 0;
        me.lightSource = me.lightRadius > 0;
    }

    private int aimedFor;

    /** It stands still and will shoot in so many ticks. */
    void aims(int in) {
        aimed = 2;
        aimedFor = in > AIM || in <= 0 ? 0 : AIM - in + 1;
    }

    void shoots() {
        sinceShot = 0;
        aimedFor = 0;
    }

    /** It has got hold of the player. */
    void grabs() { sinceShot = 0; }

    /** Its shadow stays the same whatever it does, also when a sword reaches lower than its feet. */
    public GroundShadow.Feet feet() {
        int side = me.direction & 3;
        if (feet[side] == null) {
            GroundShadow.Feet f = look.feet(side);
            if (f != null) feet[side] = new GroundShadow.Feet(f.middle(), f.ground() + hover * look.pixel(), f.width());
        }
        return feet[side];
    }

    /** Its blade or its claws are up. */
    Sprite guarding() {
        Sprite[] row = look.row(MonsterSheet.Act.ATTACK, me.direction);
        return sinceShot >= 0 || still < STOPPED || row.length < 2 ? null : row[1];
    }

    /** How it stands, seen from the front. */
    public Sprite standing() { return look.row(MonsterSheet.Act.STAND, Entity.DIR_DOWN)[0]; }

    public Sprite picture() {
        Sprite[] row;
        if (sinceShot >= 0) {
            row = look.row(MonsterSheet.Act.ATTACK, me.direction);
            int half = row.length / 2;
            return row[Math.min(row.length - 1, half + sinceShot * (row.length - half) / RELEASE)];
        }
        if (aimedFor > 0) {
            row = look.row(MonsterSheet.Act.ATTACK, me.direction);
            return row[Math.min(row.length / 2 - 1, aimedFor * (row.length / 2) / (AIM + 1))];
        }
        if (hides && !gp.mapEditor.isActive()) {
            row = look.row(MonsterSheet.Act.WAIT, me.direction);
            if (awake < WAKES * (row.length - 1)) return row[awake / WAKES];
        }
        if (still < STOPPED) {
            row = look.row(MonsterSheet.Act.WALK, me.direction);
            return row[(int) (walked / stride * row.length) % row.length];
        }
        if (waits >= 0) {
            row = look.row(MonsterSheet.Act.WAIT, me.direction);
            return row[Math.min(row.length - 1, waits / WAIT)];
        }
        row = look.row(MonsterSheet.Act.STAND, me.direction);
        return row[clock / BREATH % row.length];
    }
}
