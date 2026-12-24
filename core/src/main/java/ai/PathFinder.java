package ai;

import java.util.ArrayList;
import java.util.Arrays;

import entity.Entity;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * Finds the way for whoever walks by itself: A* over dots half a tile apart, joined straight and diagonally. A dot
 * is closed if the box of the one who walks fits neither there nor a few pixels beside it. Dots that are not needed are left out of the result,
 * so that it is walked in straight lines. See {@link Walker}, which does the walking.
 */
public class PathFinder {

    private static final int MOST_DOTS = 2500;      // looked at in one search
    private static final int SEARCHES = 3;          // in one tick, for all together
    private static final int STRAIGHT = 10, DIAGONAL = 14, CROWD = 45; // what a step costs; more where a monster stands
    private static final int[] DX = {0, 1, 0, -1, 1, 1, -1, -1}, DY = {-1, 0, 1, 0, -1, 1, 1, -1};
    private static final byte FREE = 1, SHUT = 2, DONE = 4;

    private final GamePanel gp;
    private int cols, rows, dot;
    private int[] cost, from, search;
    private byte[] state, shift;                    // shift: by which of SX, SY the dot lies beside its place
    private int round;
    private static final int[] SX = {0, -8, 8, 0, 0, -8, 8, -8, 8, -13, 13, 0, 0}, SY = {0, 0, 0, -8, 8, -8, -8, 8, 8, 0, 0, -13, 13};

    private long[] heap = new long[512];
    private int heaped;

    private final ArrayList<Rect> solid = new ArrayList<>(), crowd = new ArrayList<>();
    private final Rect box = new Rect();
    private int w, h;                               // of the one who walks
    private Rect zone;
    private boolean[] over;                         // which high bridges the way may lead over; see map.Decks

    /** The way found last, from the first place to go to. */
    public int[] wayX = new int[64], wayY = new int[64];
    public int count;
    /** Whether it gets there. If not, it ends as near as one can get. */
    public boolean whole;

    private int tick = -1, started;

    public PathFinder(GamePanel gp) {
        this.gp = gp;
        instantiateNodes();
    }

    public void instantiateNodes() {
        dot = gp.tileSize / 2;
        cols = gp.maxWorldCol * 2 + 1;
        rows = gp.maxWorldRow * 2 + 1;
        cost = new int[cols * rows];
        from = new int[cols * rows];
        search = new int[cols * rows];
        state = new byte[cols * rows];
        shift = new byte[cols * rows];
        round = 0;
    }

    /** Searching is the expensive part, so only a few may in one tick; the others wait for the next. */
    boolean mayStart() {
        if (tick != gp.ticks()) {
            tick = gp.ticks();
            started = 0;
        }
        return ++started <= SEARCHES;
    }

    // ── What is in the way ───────────────────────────────────────────────────

    private void prepare(Entity walks, int x0, int y0, int x1, int y1, int room, boolean chases) {
        w = Math.max(8, walks.solidArea.width);
        h = Math.max(8, walks.solidArea.height);
        zone = walks.confinementZone;
        map.Decks decks = gp.eHandler.secrets.decks;
        over = decks.isEmpty() ? null : decks.plan(walks, chases);
        solid.clear();
        crowd.clear();
        int left = Math.min(x0, x1) - room, right = Math.max(x0, x1) + room, top = Math.min(y0, y1) - room, bottom = Math.max(y0, y1) + room;
        add(solid, gp.iTile, walks, left, top, right, bottom);
        add(solid, gp.obj, walks, left, top, right, bottom);
        add(solid, gp.npc, walks, left, top, right, bottom);
        if (entity.Fall.canFall(walks)) gp.eHandler.secrets.addPits(solid, chases);
        add(crowd, gp.monster, walks, left, top, right, bottom);
        if (!chases && !decks.apart(walks, gp.player)) solid.add(boxOf(gp.player));
    }

    private static Rect boxOf(Entity e) { return new Rect(e.worldX + e.solidArea.x, e.worldY + e.solidArea.y, e.solidArea.width, e.solidArea.height); }

    private void add(ArrayList<Rect> to, Entity[] those, Entity walks, int left, int top, int right, int bottom) {
        for (Entity e : those) {
            if (e == null || e == walks || !e.collision || those == gp.obj && e.lightSource) continue;
            if (e.type == Entity.TYPE_MONSTER && (e.dying || !e.alive)) continue;
            Rect r = boxOf(e);
            if (r.x < right && r.x + r.width > left && r.y < bottom && r.y + r.height > top && !gp.eHandler.secrets.decks.apart(walks, e)) to.add(r);
        }
    }

    /** Whether the box of the one who walks does not fit with its middle here. */
    private boolean shut(int x, int y, int more) {
        box.setBounds(x - w / 2 - more, y - h / 2 - more, w + 2 * more, h + 2 * more);
        if (box.x < 0 || box.y < 0 || box.x + box.width > gp.worldWidth || box.y + box.height > gp.worldHeight) return true;
        if (zone != null && (box.x < zone.x || box.y < zone.y || box.x + box.width > zone.x + zone.width || box.y + box.height > zone.y + zone.height)) return true;
        if (over == null ? gp.cChecker.hitsWall(box) : gp.cChecker.hitsWall(over, box)) return true;
        for (int i = 0, n = solid.size(); i < n; i++) if (solid.get(i).intersects(box)) return true;
        return false;
    }

    private boolean crowded(int x, int y) {
        box.setBounds(x - w / 2, y - h / 2, w, h);
        for (int i = 0, n = crowd.size(); i < n; i++) if (crowd.get(i).intersects(box)) return true;
        return false;
    }

    private boolean free(int x0, int y0, int x1, int y1, int more, boolean crowdToo) {
        double far = Math.hypot(x1 - x0, y1 - y0);
        int steps = Math.max(1, (int) Math.ceil(far / 9));
        for (int i = 1; i <= steps; i++) {
            int x = x0 + (x1 - x0) * i / steps, y = y0 + (y1 - y0) * i / steps;
            if (shut(x, y, more) || crowdToo && crowded(x, y)) return false;
        }
        return true;
    }

    /** Whether it can walk straight from one point to another. Points are where the middle of its box is. */
    public boolean clear(Entity walks, int x0, int y0, int x1, int y1, boolean chases, boolean crowdToo) {
        prepare(walks, x0, y0, x1, y1, gp.tileSize, chases);
        return free(x0, y0, x1, y1, 0, crowdToo);
    }

    /** The nearest place where it fits, or null. For one that has ended up inside something. */
    int[] nearestFree(Entity walks, int x, int y) {
        prepare(walks, x, y, x, y, gp.tileSize * 3, true);
        for (int far = 4; far <= gp.tileSize * 2; far += 6) {
            for (int a = 0; a < 16; a++) {
                int nx = x + (int) Math.round(Math.cos(a * Math.PI / 8) * far), ny = y + (int) Math.round(Math.sin(a * Math.PI / 8) * far);
                if (!shut(nx, ny, 0)) return new int[]{nx, ny};
            }
        }
        return null;
    }

    public boolean fits(Entity walks, int x, int y) {
        prepare(walks, x, y, x, y, gp.tileSize, true);
        return !shut(x, y, 0);
    }

    // ── The search ───────────────────────────────────────────────────────────

    private boolean isFree(int n) {
        fresh(n);
        if ((state[n] & (FREE | SHUT)) == 0) {
            int x = n % cols * dot, y = n / cols * dot;
            state[n] |= SHUT;
            for (byte s = 0; s < SX.length; s++) {
                if (shut(x + SX[s], y + SY[s], 1)) continue;
                state[n] ^= SHUT | FREE;
                shift[n] = s;
                break;
            }
        }
        return (state[n] & FREE) != 0;
    }

    private int x(int n) { return n % cols * dot + SX[shift[n]]; }
    private int y(int n) { return n / cols * dot + SY[shift[n]]; }

    private void fresh(int n) {
        if (search[n] == round) return;
        search[n] = round;
        state[n] = shift[n] = 0;
        cost[n] = Integer.MAX_VALUE;
        from[n] = -1;
    }

    private int left(int n, int gx, int gy) {
        int dx = Math.abs(n % cols * dot - gx), dy = Math.abs(n / cols * dot - gy);
        return (STRAIGHT * Math.max(dx, dy) + (DIAGONAL - STRAIGHT) * Math.min(dx, dy)) / dot;
    }

    private void open(int n, int c, int parent, int gx, int gy) {
        if (c >= cost[n]) return;
        cost[n] = c;
        from[n] = parent;
        int rest = left(n, gx, gy);
        push((long) (c + rest) << 42 | (long) Math.min(rest, (1 << 20) - 1) << 22 | n);
    }

    /**
     * Look for a way to a point in the world; the result is in {@link #wayX}, {@link #wayY}.
     * @param chases the player is the goal, and not in the way
     */
    public boolean find(Entity walks, int gx, int gy, boolean chases) {
        prepare(walks, walks.getCenterX(), walks.getCenterY(), gx, gy, gp.tileSize * 14, chases);
        boolean found = search(walks, gx, gy);
        if (whole || over == null) return found;
        boolean[] first = over, other = gp.eHandler.secrets.decks.otherwise(over, walks, chases);
        if (other == null) return found;
        over = other;                               // perhaps below a bridge instead of over it, or the other way round
        found = search(walks, gx, gy);
        if (whole) return found;
        over = first;
        return search(walks, gx, gy);
    }

    private boolean search(Entity walks, int gx, int gy) {
        int sx = walks.getCenterX(), sy = walks.getCenterY();
        if (++round == 0) {
            Arrays.fill(search, 0);
            round = 1;
        }
        heaped = count = 0;
        whole = false;

        int si = sx / dot, sj = sy / dot;
        for (int room = 1; room <= 2 && heaped == 0; room++) {  // the dots around it; any of them if it cannot get to one
            for (int j = sj + 1 - room; j <= sj + room; j++) {
                for (int i = si + 1 - room; i <= si + room; i++) {
                    int n = j * cols + i;
                    if (i < 0 || j < 0 || i >= cols || j >= rows || !isFree(n)) continue;
                    if (room == 1 && !free(sx, sy, x(n), y(n), 0, false)) continue;
                    open(n, (int) (Math.hypot(x(n) - sx, y(n) - sy) * STRAIGHT / dot) + (crowded(x(n), y(n)) ? CROWD : 0), -1, gx, gy);
                }
            }
        }
        int best = -1, bestLeft = Integer.MAX_VALUE, since = 0, looked = 0;
        while (heaped > 0 && looked < MOST_DOTS) {
            int n = (int) (pop() & (1 << 22) - 1);
            if ((state[n] & DONE) != 0) continue;
            state[n] |= DONE;
            looked++;
            since++;
            int rest = left(n, gx, gy);
            if (rest < bestLeft) {
                bestLeft = rest;
                best = n;
                since = 0;
            }
            if (rest <= STRAIGHT) break;
            if (bestLeft < 4 * STRAIGHT && since > 200) break;  // it does not fit any nearer
            int i = n % cols, j = n / cols;
            for (int d = 0; d < 8; d++) {
                int ni = i + DX[d], nj = j + DY[d];
                if (ni < 0 || nj < 0 || ni >= cols || nj >= rows) continue;
                int to = nj * cols + ni;
                if (!isFree(to) || (state[to] & DONE) != 0) continue;
                int c = cost[n] + (d >= 4 ? DIAGONAL : STRAIGHT);
                if (c >= cost[to] || !joined(n, to, d >= 4)) continue;
                open(to, c + (crowded(x(to), y(to)) ? CROWD : 0), n, gx, gy);
            }
        }
        if (best < 0) return false;
        whole = bestLeft < 4 * STRAIGHT;

        int n = 0;
        for (int at = best; at >= 0; at = from[at]) n++;
        if (n + 1 > wayX.length) {
            wayX = new int[n * 2];
            wayY = new int[n * 2];
        }
        count = n;
        for (int at = best; at >= 0; at = from[at]) {
            wayX[--n] = x(at);
            wayY[n] = y(at);
        }
        if (bestLeft <= STRAIGHT && free(wayX[count - 1], wayY[count - 1], gx, gy, 0, false)) {
            wayX[count] = gx;
            wayY[count++] = gy;
        }
        leaveOut(sx, sy);
        return true;
    }

    /** Whether it can walk from one dot to the next, not only stand on both. */
    private boolean joined(int a, int b, boolean across) {
        if (shift[a] != 0 || shift[b] != 0 || across) return free(x(a), y(a), x(b), y(b), 0, false);
        return !shut((x(a) + x(b)) / 2, (y(a) + y(b)) / 2, 1);
    }

    /** Keep only the dots where it has to turn. */
    private void leaveOut(int x, int y) {
        int kept = 0;
        for (int i = 0; i < count; ) {
            int far = i;
            while (far + 1 < count && free(x, y, wayX[far + 1], wayY[far + 1], 1, true)) far++;
            x = wayX[kept] = wayX[far];
            y = wayY[kept++] = wayY[far];
            i = far + 1;
        }
        count = kept;
    }

    // ── The smallest first ───────────────────────────────────────────────────

    private void push(long v) {
        if (heaped == heap.length) heap = Arrays.copyOf(heap, heaped * 2);
        int i = heaped++;
        for (int up; i > 0 && heap[up = (i - 1) / 2] > v; i = up) heap[i] = heap[up];
        heap[i] = v;
    }

    private long pop() {
        long top = heap[0], v = heap[--heaped];
        int i = 0;
        for (int c; (c = 2 * i + 1) < heaped; i = c) {
            if (c + 1 < heaped && heap[c + 1] < heap[c]) c++;
            if (heap[c] >= v) break;
            heap[i] = heap[c];
        }
        heap[i] = v;
        return top;
    }

    // ── For the hitbox view ──────────────────────────────────────────────────

    public int dot() { return dot; }

    /** Make {@link #isShut} answer for this one, in this part of the world. */
    public void look(Entity walks, int left, int top, int right, int bottom) { prepare(walks, left, top, right, bottom, 0, true); }
    public boolean isShut(int x, int y) { return shut(x, y, 0); }
}
