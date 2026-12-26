package entity;

import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import map.Shoreline;

/** The hero and the water: where swimming begins, slipping in from the edge, diving in, and climbing out onto the bank. */
final class Swim {

    private static final float BEGINS = 0.7f, ENDS = 0.3f, UNSURE = 0.35f, IN = 0.95f; // parts of the feet that are over water
    private static final int SLIPS = 20, SLIDE = 14, OUT = 20, LEAN = 6, ALONG = 14, REACH = 6;   // ticks
    private static final float FLOWS = 1f, DIVE_GLIDE = 6f;

    private enum Move { NONE, SLIDES, CLIMBS }

    private final GamePanel gp;
    private final Player hero;
    private Move move = Move.NONE;
    private int tick, unsure, leaning, fromX, fromY, toX, toY, wasX, wasY, facing, floats;
    private float drift;
    private boolean dives;

    Swim(GamePanel gp, Player hero) {
        this.gp = gp;
        this.hero = hero;
    }

    /** The hero slides in or climbs out, and nothing else. */
    boolean isBusy() { return move != Move.NONE; }

    void stop() {
        move = Move.NONE;
        unsure = leaning = 0;
        dives = false;
    }

    // ── Every tick ───────────────────────────────────────────────────────────

    private Rect feet(int x, int y) { return new Rect(x + hero.feetArea.x, y + hero.feetArea.y, hero.feetArea.width, hero.feetArea.height); }

    /** Who swims also goes below flat bridges; for who walks these are ground. */
    private Shoreline.Under under(int x, int y) { return gp.shoreline.under(feet(x, y), hero.isSwimming); }

    private boolean hasPlanks(int x, int y) { return gp.eHandler.secrets.hasPlanks(feet(x, y)); }

    /** They swim below this one, so its planks are drawn over them. */
    boolean isBelow(tile.IT_Bridge b) {
        if (!hero.isSwimming || !b.isOpen() || b.deck() != null) return false;
        Rect planks = b.artBounds(), f = feet(hero.worldX, hero.worldY);
        int y = f.y + f.height / 2, aside = gp.tileSize / 2;
        return y > planks.y && y < planks.y + planks.height && hero.getCenterX() > planks.x - aside && hero.getCenterX() < planks.x + planks.width + aside;
    }

    /** Before anything else: whether they swim now. */
    void look() {
        boolean was = hero.isSwimming;
        if (hero.isHopping() || isBusy()) {
            hero.isSwimming = false;
            return;
        }
        boolean above = !gp.eHandler.secrets.decks.isEmpty() && gp.eHandler.secrets.decks.on(hero) != null;
        float share = above ? 0 : under(hero.worldX, hero.worldY).share();
        hero.isSwimming = was ? share >= ENDS : share >= BEGINS;
        if (hero.isSwimming == was) return;
        gp.ambience.step(hero.getCenterX(), foot(), true, 1.5f);
        if (hero.isSwimming) Bits.splash(gp, hero.getCenterX(), foot(), -Math.PI / 2);
    }

    private int foot() { return hero.worldY + gp.tileSize - 8; }

    /** While {@link #isBusy()}. */
    void update(boolean left, boolean right, boolean up, boolean down) {
        if (hero.worldX != wasX || hero.worldY != wasY) { // somebody put the hero elsewhere
            stop();
            return;
        }
        tick++;
        if (move == Move.SLIDES && tick < SLIDE / 2 && backs(left, right, up, down, toX - fromX, toY - fromY)) { // caught themselves
            stop();
            return;
        }
        int lasts = move == Move.SLIDES ? SLIDE : OUT;
        float t = Math.min(1f, tick / (float) lasts);
        // Out: first the pull at the edge, then over it. In: faster and faster.
        float way = move == Move.SLIDES ? t * t : t < 0.5f ? t * 0.4f : 0.2f + (t - 0.5f) * 1.6f;
        hero.worldX = wasX = Math.round(fromX + (toX - fromX) * way);
        hero.worldY = wasY = Math.round(fromY + (toY - fromY) * way);
        if (tick < lasts) return;
        boolean in = move == Move.SLIDES;
        stop();
        if (in) {
            hero.isSwimming = true;
            hero.glide(1f, toX - fromX, toY - fromY);
            Bits.splash(gp, hero.getCenterX(), foot(), Math.atan2(fromY - toY, fromX - toX));
            gp.ambience.step(hero.getCenterX(), foot(), true, 1.6f);
        } else {
            hero.step(1.3f);
            for (int side = -8; side <= 8; side += 16) Bits.dust(gp, hero.getCenterX() + side, hero.worldY + gp.tileSize - 6, 2);
        }
    }

    private static boolean backs(boolean left, boolean right, boolean up, boolean down, float toX, float toY) {
        float x = (right ? 1 : 0) - (left ? 1 : 0), y = (down ? 1 : 0) - (up ? 1 : 0);
        return x * toX + y * toY < -0.1f;
    }

    private void starts(Move what, int x, int y) {
        move = what;
        tick = 0;
        fromX = wasX = hero.worldX;
        fromY = wasY = hero.worldY;
        toX = x;
        toY = y;
        hero.halts();
    }

    private boolean isFree(int x, int y) {
        return !gp.cChecker.hitsWall(hero, new Rect(x + hero.solidArea.x, y + hero.solidArea.y, hero.solidArea.width, hero.solidArea.height), true) && !gp.cChecker.isSolidAt(hero, x, y);
    }

    // ── At the edge ──────────────────────────────────────────────────────────

    /** On land, before the hero walks on. True once they lose their footing. */
    boolean slips(boolean left, boolean right, boolean up, boolean down, boolean may) {
        Shoreline.Under u = may && !hero.isSwimming ? under(hero.worldX, hero.worldY) : null;
        boolean above = u != null && (hasPlanks(hero.worldX, hero.worldY) || !gp.eHandler.secrets.decks.isEmpty() && gp.eHandler.secrets.decks.on(hero) != null);
        if (u == null || above || u.share() < UNSURE || u.dx() == 0 && u.dy() == 0 || backs(left, right, up, down, u.dx(), u.dy()) || gp.eHandler.isFirmAt(feet(hero.worldX, hero.worldY))) {
            unsure = 0;
            return false;
        }
        unsure++;
        if (unsure == SLIPS / 2) Bits.plop(gp, Math.round(hero.getCenterX() + u.dx() * 14), Math.round(foot() + u.dy() * 8));
        if (unsure < SLIPS) return false;
        unsure = 0;
        for (int far = 6; far <= 44; far += 2) {
            int x = hero.worldX + Math.round(u.dx() * far), y = hero.worldY + Math.round(u.dy() * far);
            if (!isFree(x, y)) return false;
            if (under(x, y).share() < IN) continue;
            starts(Move.SLIDES, x, y);
            return true;
        }
        return false;
    }

    /** Swaying before they fall, in pixels. */
    int wobble() {
        int px = (int) gp.scale;
        return unsure > 4 ? (unsure / 3 % 2 == 0 ? px : -px) : 0;
    }

    /** Whether they are still in the water after this step. */
    boolean staysIn(int dx, int dy) { return under(hero.worldX + dx, hero.worldY + dy).share() >= BEGINS; }

    /**
     * Swimming this way. Against the bank they first hold on, then climb out.
     * @return the way that is left: {x, y}, or null if they climb now
     */
    int[] leans(int dx, int dy) {
        int reach = REACH;
        if (dx == 0 && dy == 0 || staysIn(dx * reach, dy * reach)) {
            leaning = 0;
            return new int[] { dx, dy };
        }
        leaning++;
        if (dx != 0 && dy != 0 && leaning < ALONG) { // along the bank as long as one can
            if (staysIn(dx * reach, 0)) return new int[] { dx, 0 };
            if (staysIn(0, dy * reach)) return new int[] { 0, dy };
        }
        if (leaning < LEAN) return new int[] { 0, 0 };
        int[] land = bank(dx, dy);
        if (land == null && dx != 0 && dy != 0) {
            land = bank(0, dy);
            if (land == null) land = bank(dx, 0);
        }
        if (land == null) return hasPlanks(hero.worldX + dx * REACH, hero.worldY + dy * REACH) ? new int[] { 0, 0 } : new int[] { dx, dy }; // up through the planks? No. A wall, or somebody: as ever
        leaning = 0;
        starts(Move.CLIMBS, land[0], land[1]);
        facing = land[1] < fromY && Math.abs(land[1] - fromY) >= Math.abs(land[0] - fromX) ? Entity.DIR_UP : land[1] > fromY && Math.abs(land[1] - fromY) >= Math.abs(land[0] - fromX) ? Entity.DIR_DOWN
            : land[0] < fromX ? Entity.DIR_LEFT : Entity.DIR_RIGHT;
        hero.direction = facing;
        Bits.foam(gp, hero.getCenterX(), foot(), 4);
        return null;
    }

    /** Dry ground this way, close by, with nothing between. */
    private int[] bank(int dx, int dy) {
        double k = dx != 0 && dy != 0 ? 0.7071 : 1;
        for (int far = 4; far <= gp.tileSize * 5 / 4; far += 4) {
            int x = hero.worldX + (int) Math.round(dx * far * k), y = hero.worldY + (int) Math.round(dy * far * k);
            if (!isFree(x, y)) return null;
            if (under(x, y).share() < 0.01f) return hasPlanks(x, y) ? null : new int[] { x, y };
        }
        return null;
    }

    // ── Diving in ────────────────────────────────────────────────────────────

    /** A dash that comes to the water turns into a jump. */
    boolean dives(int dx, int dy) {
        if (hero.isSwimming || dx == 0 && dy == 0 || gp.eHandler.waterZonesEmpty()) return false;
        double k = dx != 0 && dy != 0 ? 0.7071 : 1;
        if (under(hero.worldX + (int) (dx * 22 * k), hero.worldY + (int) (dy * 22 * k)).share() < UNSURE) return false;
        int[] best = null;
        for (int far = 8; far <= gp.tileSize * 3 / 2; far += 8) {
            int x = hero.worldX + (int) Math.round(dx * far * k), y = hero.worldY + (int) Math.round(dy * far * k);
            if (!isFree(x, y)) break;
            if (far >= 32 && under(x, y).share() >= IN) best = new int[] { x, y };
        }
        if (best == null) return false;
        hero.halts();
        dives = true;
        hero.dive(best[0], best[1]);
        return true;
    }

    /** They have come down in the water. */
    void landed(int dx, int dy) {
        hero.isSwimming = true;
        int x = hero.getCenterX();
        Bits.splash(gp, x, foot(), -Math.PI / 2);
        if (dives) {
            Bits.splash(gp, x - 10, foot(), -Math.PI * 0.8);
            Bits.splash(gp, x + 10, foot(), -Math.PI * 0.2);
            Bits.ring(gp, x, foot(), 46);
            hero.glide(DIVE_GLIDE, dx, dy);
        }
        gp.ambience.step(x, foot(), true, dives ? 2.2f : 1.6f);
        dives = false;
    }

    // ── In the water ─────────────────────────────────────────────────────────

    /** After the hero has moved: rings, foam, and the water that runs. */
    void floats(boolean moves) {
        if (!hero.isSwimming) return;
        floats++;
        int x = hero.getCenterX(), foot = foot() - 4;
        boolean open = !hasPlanks(hero.worldX, hero.worldY);      // else the planks would lie below the foam
        if (open && (moves ? floats % 34 == 0 : floats % 62 == 0)) Bits.ring(gp, x, foot, moves ? 22 : 34);
        if (open && moves && floats % 13 == 0) Bits.foam(gp, x, foot, 2);
        tile.Flow flow = gp.eHandler.flowAt(x, feet(hero.worldX, hero.worldY).y + hero.feetArea.height / 2);
        if (flow == null) return;
        drift += FLOWS;
        for (; drift >= 1; drift--) {
            if (!staysIn(flow.dx, flow.dy) || !isFree(hero.worldX + flow.dx, hero.worldY + flow.dy)) {
                drift = 0;
                return;
            }
            hero.worldX += flow.dx;
            hero.worldY += flow.dy;
        }
    }

    // ── What one sees ────────────────────────────────────────────────────────

    /** Pulling themselves up. There is no picture of that from the front: then null. */
    Sprite picture(Sprite[][] climbing) {
        if (move != Move.CLIMBS || climbing == null || facing == Entity.DIR_DOWN) return null;
        Sprite[] those = climbing[Math.min(climbing.length - 1, facing == Entity.DIR_RIGHT ? 1 : facing == Entity.DIR_LEFT ? 2 : 0)];
        return those[Math.min(those.length - 1, tick * 4 / OUT)];
    }

    int lift() {
        if (move != Move.CLIMBS) return 0;
        float t = tick / (float) OUT;
        int px = (int) gp.scale;
        return t < 0.4f ? 0 : Math.round((float) Math.sin(Math.PI * (t - 0.4f) / 0.6f) * 5) * px;
    }
}
