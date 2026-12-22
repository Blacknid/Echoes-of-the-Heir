package map;

import gfx.geom.Rect;

/**
 * The end of a high bridge at a hill that is higher or lower than the bridge. A ladder leads up or down there, always as much along the
 * screen as it is high, because that is where the ground of the other hill is seen; or there is none and the end is shut.
 */
public final class DeckEnd {

    /** So wide is the way on the ladder. */
    static final int LANE = 56, HALF = 22;

    /** What stands there: nothing, a ladder, one that is still rolled up, or one with no room at its end. */
    public enum Kind { WALL, LADDER, ROLLED, NO_ROOM }

    public final Kind kind;
    public final boolean across;
    /** 1 if it is the right or lower end, else -1. */
    public final int dir;
    /** Tiles from the bridge up to the hill; less than zero if it is lower. */
    public final int rise;
    /** Where the hill begins, along the bridge; and as far as the planks reach. */
    public final int edge, planks;
    /** The middle of the feet: on the planks before the ladder, and on the hill after it. */
    public final int footX, footY, landX, landY;
    final Rect shaft, landing;

    DeckEnd(Kind kind, boolean across, int dir, int rise, int edge, int planks, int footX, int footY, int landX, int landY, Rect shaft, Rect landing) {
        this.kind = kind;
        this.across = across;
        this.dir = dir;
        this.rise = rise;
        this.edge = edge;
        this.planks = planks;
        this.footX = footX;
        this.footY = footY;
        this.landX = landX;
        this.landY = landY;
        this.shaft = shaft;
        this.landing = landing;
    }

    public boolean isOpen() { return kind == Kind.LADDER; }

    /** The rock it leans on faces away: one only sees where it begins. */
    public boolean isHidden() { return !across && dir > 0 == rise > 0; }

    /** The picture of it, from the top to the foot; the middle is at {@link #artX}. */
    public int artTop() { return isHidden() ? edge : across ? Math.min(footY, landY) - 14 : rise > 0 ? edge - 12 : planks - 6; }
    public int artFoot() { return isHidden() ? edge + 16 : across ? Math.max(footY, landY) + 10 : rise > 0 ? planks + 6 : edge + 22; }
    public int artX() { return across ? shaft.x + shaft.width / 2 + dir * 14 : footX; }

    /** Beside a hill it is a rope, seen from the side. Who climbs it looks this way: 1 right, -1 left, 0 up at a ladder. */
    public int facing() { return !across ? 0 : rise > 0 ? dir : -dir; }
    /** The middle of the rope: at the hands of who climbs it. */
    public int ropeX() { return artX() + facing() * 18; }

    /** Between these two heights somebody climbs: {top, foot}, or null if it is only a step. */
    int[] span() {
        if (isHidden()) return null;
        return across ? new int[] { Math.min(footY, landY), Math.max(footY, landY) } : new int[] { Math.min(edge, planks), Math.max(edge, planks) + 6 };
    }

    /** Where it lies while it is rolled up: on the higher side. */
    public int rollX() { return !across ? footX : rise > 0 ? landX : artX(); }
    public int rollY() { return across ? rise > 0 ? landY + 6 : footY : rise > 0 ? edge + (dir > 0 ? 26 : -8) : planks - dir * 14; }

    /** Somebody with the middle of their feet here is on its rungs. */
    boolean isRung(int x, int y) {
        if (!isOpen() || x < shaft.x || x >= shaft.x + shaft.width) return false;
        if (isHidden()) return Math.abs(y - edge - dir * 8) < 20;
        return across ? y > Math.min(footY, landY) + 8 && y < Math.max(footY, landY) - 8 : y > Math.min(edge, planks) && y < Math.max(edge, planks);
    }
}
