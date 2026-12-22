package ai;

import entity.Entity;
import main.GamePanel;

/**
 * The legs of somebody who walks by itself: straight to the goal if the way is free, else along a way from the
 * {@link PathFinder}. Goes in any direction, slides along what it touches, and looks for another way if it gets nowhere.
 */
public final class Walker {

    private static final int STUCK = 45;            // ticks without getting anywhere
    private static final double TURN = 1.3;         // how much one direction must win by, to look that way

    private final GamePanel gp;
    private final Entity me;

    private float restX, restY;                     // parts of a pixel not walked yet
    private int[] wayX = new int[16], wayY = new int[16];
    private int count, at;
    private boolean whole = true, straight;
    private int goalX, goalY, foundAt = -1000, again, lookAt, notStraight;
    private int markX, markY, markAt, calledAt = -1000, walkedAt = -1, stuckTimes;
    private double heading;
    private int headUntil, missed;

    public Walker(GamePanel gp, Entity me) {
        this.gp = gp;
        this.me = me;
    }

    /** It has done its own walking in this tick. */
    public boolean walked() { return walkedAt == gp.ticks(); }
    /** The end of the way is as near as it can get, and that is not there. */
    public boolean cannotGetThere() { return !whole && at >= count; }

    // For the hitbox view
    public boolean onTheWay() { return calledAt >= gp.ticks() - 2; }
    public int wayLeft() { return straight ? 1 : count - at; }
    public int wayX(int i) { return straight ? goalX : wayX[at + i]; }
    public int wayY(int i) { return straight ? goalY : wayY[at + i]; }

    /** One tick on the way to a point. @param chases the player is the goal */
    public void go(int x, int y, boolean chases) {
        int now = gp.ticks(), cx = me.getCenterX(), cy = me.getCenterY(), ts = gp.tileSize;
        walkedAt = now;
        if (me.speed <= 0) return;
        if (calledAt < now - 5) {                   // it did something else in between
            mark(now);
            count = at = stuckTimes = 0;
            foundAt = -1000;
            lookAt = again = 0;
        }
        calledAt = now;
        int[] round = chases ? gp.eHandler.secrets.decks.wayRound(me) : null;
        if (round != null) {                        // one is on a bridge and the other below: first to its end
            x = round[0];
            y = round[1];
            chases = false;
        }
        double far = Math.hypot(x - cx, y - cy);
        if (chases && touchesPlayer()) {
            me.faceTowardPlayer();
            mark(now);
            return;
        }
        if (Math.hypot(me.worldX - markX, me.worldY - markY) >= 10) {
            mark(now);
            stuckTimes = 0;
        }
        if (now - markAt > STUCK && !(chases && far < ts * 1.6)) getLoose(now);
        if (now < headUntil && stuckTimes > 1) {    // a few steps aside first
            if (step(Math.cos(heading) * 99, Math.sin(heading) * 99)) return;
            headUntil = 0;
        }

        if (now >= lookAt) {
            lookAt = now + 7 + (me.worldX & 3);
            straight = now >= notStraight && far < ts * 8 && gp.pFinder.clear(me, cx, cy, x, y, chases, far > ts * 1.5);
        }
        if (straight) {
            goalX = x;
            goalY = y;
            count = at = 0;
            foundAt = -1000;
            whole = true;
            if (!step(x - cx, y - cy)) lookAt = Math.min(lookAt, now + 2);
            return;
        }

        boolean old = at >= count || now - foundAt > 150 || Math.hypot(goalX - x, goalY - y) > ts * 0.6;
        if (old && now >= again && gp.pFinder.mayStart()) search(x, y, chases, now);
        while (at < count && Math.hypot(wayX[at] - cx, wayY[at] - cy) <= Math.max(2, me.speed)) at++;
        if (at < count) {
            step(wayX[at] - cx, wayY[at] - cy);
        } else if (chases) {
            me.faceTowardPlayer();
            if (!whole) mark(now);                  // it waits where it can
        }
    }

    private void mark(int now) {
        markX = me.worldX;
        markY = me.worldY;
        markAt = now;
    }

    private void search(int x, int y, boolean chases, int now) {
        PathFinder f = gp.pFinder;
        goalX = x;
        goalY = y;
        foundAt = now;
        at = count = 0;
        boolean found = f.find(me, x, y, chases);
        whole = found && f.whole;
        missed = whole ? 0 : Math.min(5, missed + 1);
        again = now + (whole ? 15 : 45 * missed);   // the longer there is no way, the more seldom it looks
        if (!whole && outOfTheWall() || !found) {   // nobody finds a way from inside a wall
            whole = false;
            return;
        }
        if (wayX.length < f.count) {
            wayX = new int[f.count * 2];
            wayY = new int[f.count * 2];
        }
        count = f.count;
        System.arraycopy(f.wayX, 0, wayX, 0, count);
        System.arraycopy(f.wayY, 0, wayY, 0, count);
    }

    /** It has not moved for a while: out of what it stands in, another way, and the second time some steps aside. */
    private void getLoose(int now) {
        stuckTimes++;
        mark(now);
        count = at = again = 0;
        foundAt = -1000;
        notStraight = now + 60;
        straight = false;
        if (!outOfTheWall() && stuckTimes > 1 && turnTo(Math.random() * 2 * Math.PI)) headUntil = now + 18;
    }

    /** One that has ended up inside something is put beside it. */
    private boolean outOfTheWall() {
        int cx = me.getCenterX(), cy = me.getCenterY();
        if (gp.pFinder.fits(me, cx, cy)) return false;
        int[] to = gp.pFinder.nearestFree(me, cx, cy);
        if (to != null) {
            me.worldX += to[0] - cx;
            me.worldY += to[1] - cy;
        }
        return true;
    }

    private boolean touchesPlayer() {
        gfx.geom.Rect p = gp.player.solidArea, b = me.solidArea;
        int x = me.worldX + b.x - 2, y = me.worldY + b.y - 2, px = gp.player.worldX + p.x, py = gp.player.worldY + p.y;
        return x < px + p.width && x + b.width + 4 > px && y < py + p.height && y + b.height + 4 > py && !gp.eHandler.secrets.decks.apart(me, gp.player);
    }

    /** One step, as long as its speed, along whatever is in the way. False if nothing gives. */
    public boolean step(double dx, double dy) {
        walkedAt = gp.ticks();
        int climbs = gp.climb.of(me);
        double far = Math.hypot(dx, dy), pace = Math.min(me.speed * map.Climb.pace(climbs), far);
        if (far < 0.5 || pace <= 0) return false;
        if (map.Climb.isHold(climbs)) me.direction = gp.climb.facing(me); // the face to the rock
        else look(dx, dy);
        float fx = restX + (float) (dx / far * pace), fy = restY + (float) (dy / far * pace);
        int ix = Math.round(fx), iy = Math.round(fy);
        restX = fx - ix;
        restY = fy - iy;
        if (ix == 0 && iy == 0) return true;
        if (!can(ix, iy)) {
            restX = restY = 0f;
            if (ix != 0 && Math.abs(dx) > 1 && can(ix, 0)) iy = 0;
            else if (iy != 0 && Math.abs(dy) > 1 && can(0, iy)) ix = 0;
            else return aroundTheCorner(dx, dy);
        }
        me.worldX += ix;
        me.worldY += iy;
        return true;
    }

    /** It only catches by a few pixels: along the edge until it is past. */
    private boolean aroundTheCorner(double dx, double dy) {
        boolean wide = Math.abs(dx) > Math.abs(dy);
        int fx = wide ? dx > 0 ? 1 : -1 : 0, fy = wide ? 0 : dy > 0 ? 1 : -1, first = (wide ? dy : dx) < 0 ? -1 : 1;
        for (int k = 1; k <= 14; k++) {
            for (int side = first, s = 0; s < 2; s++, side = -side) {
                int ox = wide ? 0 : side * k, oy = wide ? side * k : 0;
                if (!can(fx + ox, fy + oy)) continue;
                int by = side * Math.min(k, Math.max(1, me.speed));
                if (!can(wide ? 0 : by, wide ? by : 0)) continue;
                if (wide) me.worldY += by; else me.worldX += by;
                return true;
            }
        }
        return false;
    }

    private boolean can(int dx, int dy) {
        gfx.geom.Rect z = me.confinementZone, b = me.solidArea;
        if (z != null) {
            int x = me.worldX + b.x, y = me.worldY + b.y;
            if (dx < 0 && x + dx < z.x || dx > 0 && x + b.width + dx > z.x + z.width
                || dy < 0 && y + dy < z.y || dy > 0 && y + b.height + dy > z.y + z.height) return false;
        }
        return gp.cChecker.mayStep(me, dx, dy);
    }

    private void look(double dx, double dy) {
        double h = Math.abs(dx), v = Math.abs(dy);
        boolean sideways = me.direction == Entity.DIR_LEFT || me.direction == Entity.DIR_RIGHT;
        if (sideways ? h * TURN >= v : h > v * TURN) me.direction = dx > 0 ? Entity.DIR_RIGHT : Entity.DIR_LEFT;
        else me.direction = dy > 0 ? Entity.DIR_DOWN : Entity.DIR_UP;
    }

    /** Head for where there is room, as near to this direction as possible. */
    private boolean turnTo(double angle) {
        int cx = me.getCenterX(), cy = me.getCenterY(), far = gp.tileSize * 3 / 4;
        for (int k = 0; k < 8; k++) {
            double a = angle + (k % 2 == 0 ? 1 : -1) * ((k + 1) / 2) * Math.PI / 4;
            if (!gp.pFinder.clear(me, cx, cy, cx + (int) (Math.cos(a) * far), cy + (int) (Math.sin(a) * far), false, true)) continue;
            heading = a;
            return true;
        }
        outOfTheWall();
        return false;
    }

    /** Walk about this way for a while; turn where it ends. */
    public void head(double angle, int keep) {
        int now = gp.ticks();
        walkedAt = now;
        if (me.speed <= 0) return;
        if (now >= headUntil || calledAt < now - 5) headUntil = turnTo(angle) ? now + keep : 0;
        calledAt = now;
        if (headUntil > now && !step(Math.cos(heading) * 99, Math.sin(heading) * 99)) headUntil = 0;
    }

    /** Stroll: up, down, left or right, and another way when it has walked enough or something is there. */
    public void stroll(boolean turn) {
        int now = gp.ticks();
        walkedAt = now;
        if (me.speed <= 0) return;
        if (turn || calledAt < now - 5) headUntil = 0;
        calledAt = now;
        if (headUntil == 0) {
            if (now < again) return;
            again = now + 20;
            double first = (int) (Math.random() * 4) * Math.PI / 2;
            for (int k = 0; k < 4 && headUntil == 0; k++) {
                if (turnTo(first + k * Math.PI / 2) && Math.abs(heading - first - k * Math.PI / 2) < 0.1) headUntil = 1;
            }
        }
        if (headUntil != 0 && !step(Math.cos(heading) * 99, Math.sin(heading) * 99)) headUntil = 0;
    }
}
