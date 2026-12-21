package map;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import entity.Entity;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_Bridge;

/**
 * High bridges: those that lead from one wall to another, with ground to walk on between them. One can be on such a bridge or below it.
 * Who comes over an end is on it, who comes from the ground between is below, and it stays so until they leave. A bridge over water is
 * none of these; see {@link Secrets#besideWays}.
 */
public final class Decks {

    public static final int UP = 1, BELOW = -1;
    private static final int STEP = 8, MOST = 8;
    /** So far from the near edge the rope holds somebody, or their feet would hang over it. */
    public static final int ROPE = 12;

    /** One high bridge. "Along" is the way it leads: x if it lies across the screen, else y. */
    public static final class Deck {
        public final IT_Bridge bridge;
        public final boolean across;
        public final Rect box, way;             // the planks; and where one walks: further, if the edge of a hill lies behind an end
        public final int gap0, gap1;            // along: the ground between the walls
        public final int height;                // in tiles
        private final int from, to;             // along: between these somebody beside it is on the ground, not on a hill
        private final int index;

        private Deck(IT_Bridge bridge, Rect box, Rect way, int gap0, int gap1, int from, int to, int height, int index) {
            this.bridge = bridge;
            this.across = box.width >= box.height;
            this.box = box;
            this.way = way;
            this.gap0 = gap0;
            this.gap1 = gap1;
            this.from = from;
            this.to = to;
            this.height = height;
            this.index = index;
        }

        private boolean between(int x, int y) { int a = across ? x : y; return a > from && a < to; }

        /**
         * The planks cover something with its foot here, so it has to be drawn before them.
         * @param tall it is higher than the bridge
         */
        public boolean covers(int x, int foot, boolean tall, int tile) {
            int bottom = box.y + box.height;
            if (foot <= box.y || foot > bottom + (tall ? 0 : tile)) return false;
            return across ? x > from && x < to : x > box.x - tile * 3 / 4 && x < box.x + box.width + tile * 3 / 4 && foot > from && foot < to + tile / 4;
        }
    }

    /** What is known of somebody: for each bridge whether they are on or below it, and when they were last outside. */
    public static final class Place {
        private int version = -1, x, y;
        private final int[] level = new int[MOST], outside = new int[MOST];
    }

    private final GamePanel gp;
    private List<Deck> all = List.of();
    private final List<IT_Bridge> known = new ArrayList<>();
    private int version, now, walls = -1, madeAt, clearedAt;
    private int late = MOST;                    // bridges from this number on came while the game went on, over whoever stood there
    private final Map<Object, Place> others = new WeakHashMap<>(); // of those who are no Entity

    Decks(GamePanel gp) { this.gp = gp; }

    void clear() {
        if (!all.isEmpty()) version++;
        all = List.of();
        known.clear();
        clearedAt = now;
    }

    public boolean isEmpty() { return all.isEmpty(); }
    public List<Deck> all() { return all; }

    public Deck of(IT_Bridge b) {
        for (Deck d : all) if (d.bridge == b) return d;
        return null;
    }

    // ── Which bridges are high ───────────────────────────────────────────────

    /** Every tick, with all bridges that are there. */
    void tick(List<IT_Bridge> open) {
        now++;
        if (!known.equals(open) || walls != gp.cChecker.wallsVersion()) {
            known.clear();
            known.addAll(open);
            walls = gp.cChecker.wallsVersion();
            List<IT_Bridge> order = new ArrayList<>(open);
            order.sort(java.util.Comparator.comparingInt(b -> of(b) == null ? MOST : of(b).index)); // known ones keep their number
            List<Deck> found = new ArrayList<>();
            for (IT_Bridge b : order) {
                Deck d = found.size() < MOST ? look(b, found.size()) : null;
                if (d != null) found.add(d);
            }
            boolean same = found.size() >= all.size();
            for (int i = 0; i < all.size() && same; i++) same = found.get(i).bridge == all.get(i).bridge;
            if (!same) version++;
            if (!same || found.size() > all.size()) {
                madeAt = now;
                late = same && now > clearedAt + 60 ? all.size() : MOST;
            }
            all = List.copyOf(found);
        }
        if (all.isEmpty()) return;
        level(gp.player);
        for (Entity[] those : new Entity[][] { gp.npc, gp.monster, gp.obj, gp.iTile }) for (Entity e : those) if (e != null) level(e);
        for (Entity e : gp.projectilesList) if (e != null) level(e);
    }

    private Deck look(IT_Bridge b, int index) {
        Rect box = b.artBounds();
        boolean across = box.width >= box.height;
        int t = gp.tileSize, start = across ? box.x : box.y, end = start + (across ? box.width : box.height), side = across ? box.y : box.x, wide = across ? box.height : box.width;
        int pad = t * 2, first = start - pad, n = (end - start + 2 * pad) / STEP;
        boolean[] wall = new boolean[n];
        for (int i = 0; i < n; i++) wall[i] = wall(across, first + i * STEP, side + wide / 4, wide / 2);
        int g0 = 0, g1 = 0;                     // the longest free part between two walls
        for (int i = 0; i < n; i++) {
            if (wall[i]) continue;
            int j = i;
            while (j < n && !wall[j]) j++;
            if (i > 0 && j < n && j - i > g1 - g0) {
                g0 = i;
                g1 = j;
            }
            i = j;
        }
        if ((g1 - g0) * STEP < t * 3 / 4) return null;
        int gap0 = first + g0 * STEP, gap1 = first + g1 * STEP;
        if (gap0 < start - 2 * STEP || gap1 > end + 2 * STEP || !groundBeside(across, gap0, gap1, side, wide)) return null;
        int lane = Math.min(wide, t * 3 / 4), o0 = -1, o1 = -1; // uneven edges: enough if one gets through somewhere
        for (int s = 0; s <= wide - lane; s += STEP) {
            for (int i = 0; i < n; i++) wall[i] = wall(across, first + i * STEP, side + s, lane);
            int out0 = outer(wall, g0 - 1, -1), out1 = outer(wall, g1, 1);
            o0 = Math.max(o0, out0);
            if (out1 >= 0 && (o1 < 0 || out1 < o1)) o1 = out1;
        }
        int w0 = o0 < 0 ? start : Math.min(start, first + (o0 + 1) * STEP), w1 = o1 < 0 ? end : Math.max(end, first + o1 * STEP);
        int from = gap0 - (o0 < 0 ? STEP : (g0 - 1 - o0) * STEP / 2), to = gap1 + (o1 < 0 ? STEP : (o1 - g1) * STEP / 2);
        Rect way = across ? new Rect(w0, box.y, w1 - w0, box.height) : new Rect(box.x, w0, box.width, w1 - w0);
        return new Deck(b, box, way, gap0, gap1, from, to, height(across, from - STEP, to + STEP, side + wide / 2), index);
    }

    private boolean wall(boolean across, int along, int side, int wide) {
        return gp.cChecker.wallHits(across ? new Rect(along, side, STEP, wide) : new Rect(side, along, wide, STEP));
    }

    /** From the inner side of a wall outwards: the first free place wide enough to stand there, or -1. */
    private static int outer(boolean[] wall, int i, int dir) {
        for (; i >= 0 && i < wall.length; i += dir) {
            int free = 0;
            while (free < 4 && i + free * dir >= 0 && i + free * dir < wall.length && !wall[i + free * dir]) free++;
            if (free == 4) return i;
        }
        return -1;
    }

    /** One can walk below it from at least one side. */
    private boolean groundBeside(boolean across, int gap0, int gap1, int side, int wide) {
        int w = gp.tileSize * 5 / 8, h = gp.tileSize / 2;
        for (int a = gap0 + 2; a + w <= gap1 - 2; a += STEP) {
            for (int k = 0; k < 2; k++) {
                int out = k == 0 ? side - h : side + wide, in = k == 0 ? side : side + wide - h;
                Rect r = across ? new Rect(a, out, w, h) : new Rect(out, a, h, w), under = across ? new Rect(a, in, w, h) : new Rect(in, a, h, w);
                if (!gp.cChecker.wallHits(r) && !gp.cChecker.wallHits(under) && !isWater(r) && !isWater(under)) return true;
            }
        }
        return false;
    }

    private boolean isWater(Rect r) {
        return gp.eHandler.isWaterThere(r) || gp.weather.isWater((r.x + r.width / 2) / gp.tileSize, (r.y + r.height / 2) / gp.tileSize);
    }

    /** Of the hill at one of the ends; two tiles if it was not made with the Cliffs tool. */
    private int height(boolean across, int a, int b, int side) {
        int t = gp.tileSize;
        if (gp.cliffs != null && !gp.cliffs.isEmpty()) for (int at : new int[] { a, b, a - t, b + t }) {
            Cliffs.Cliff c = across ? gp.cliffs.under(at / t, side / t) : gp.cliffs.under(side / t, at / t);
            if (c != null) return Math.max(1, c.kind().height(c.height()));
        }
        return 2;
    }

    // ── Who is where ─────────────────────────────────────────────────────────

    private static boolean meets(Rect r, int x, int y, int w, int h) {
        return x < r.x + r.width && x + Math.max(1, w) > r.x && y < r.y + r.height && y + Math.max(1, h) > r.y;
    }

    private static boolean isAt(Entity e, Deck d) {
        Rect a = e.solidArea;
        return meets(d.way, e.worldX + a.x, top(e), a.width, a.height);
    }

    /** Of the box it stands on. What has none, like a coin, is sorted by the point where it lies. */
    private static int top(Entity e) { return e.worldY + e.solidArea.y + (e.solidArea.height == 0 ? e.depthSortYOffset : 0); }

    private void level(Entity e) { for (Deck d : all) level(e, d); }

    /** UP on this bridge, BELOW it or on the ground near it, or 0: somewhere else. */
    public int level(Entity e, Deck d) {
        if (e.deckPlace == null) e.deckPlace = new Place();
        if (e == gp.player && gp.player.isHopping()) {
            outside(e.deckPlace, d, e.worldX + e.solidArea.x, top(e));
            return 0;
        }
        Rect a = e.solidArea;
        return level(e.deckPlace, d, e.worldX + a.x, top(e), a.width, a.height, e.isRooted(), e != gp.player);
    }

    /** The same for somebody who is no Entity, with the box they stand on. */
    public int level(Object who, Deck d, int x, int y, int w, int h) {
        return level(others.computeIfAbsent(who, k -> new Place()), d, x, y, w, h, false, false);
    }

    /** @param asPlayer what appears in the middle is where the player is: they dropped it, or it fell out of what they broke */
    private int level(Place p, Deck d, int x, int y, int w, int h, boolean grows, boolean asPlayer) {
        fresh(p);
        boolean between = d.between(x + w / 2, y + h / 2);
        if (!meets(d.way, x, y, w, h)) {
            outside(p, d, x, y);
            int far = gp.tileSize * 5 / 2;
            return between && (d.across ? y + h > d.way.y - far && y < d.way.y + d.way.height + far : x + w > d.way.x - far && x < d.way.x + d.way.width + far) ? BELOW : 0;
        }
        if (p.level[d.index] == 0) {
            boolean walkedIn = p.outside[d.index] >= now - 2 && Math.abs(p.x - x) + Math.abs(p.y - y) < gp.tileSize * 2;
            Place hero = asPlayer && now > madeAt + 5 ? gp.player.deckPlace : null;
            int same = hero == null || hero.version != version ? 0 : hero.level[d.index];
            boolean before = d.index >= late && now <= madeAt + 1;
            p.level[d.index] = grows || walkedIn || before ? between ? BELOW : UP : same != 0 ? same : UP;
        }
        return p.level[d.index];
    }

    private void fresh(Place p) {
        if (p.version == version) return;
        p.version = version;
        java.util.Arrays.fill(p.level, 0);
        java.util.Arrays.fill(p.outside, -10);
    }

    private void outside(Place p, Deck d, int x, int y) {
        fresh(p);
        p.level[d.index] = 0;
        p.outside[d.index] = now;
        p.x = x;
        p.y = y;
    }

    /** Something that starts from somebody, like an arrow, begins where they are. */
    public void follow(Entity e, Entity from) {
        if (from != null) for (Deck d : all) {
            int is = level(from, d);
            if (is != 0 && isAt(e, d)) {
                level(e, d);
                e.deckPlace.level[d.index] = is;
            }
        }
    }

    /** The bridge somebody is on, or null. */
    public Deck on(Entity e) {
        for (Deck d : all) if (level(e, d) == UP) return d;
        return null;
    }

    /** One is on a bridge and the other one below: they cannot reach each other. */
    public boolean apart(Entity a, Entity b) {
        if (all.isEmpty() || a == null || b == null) return false;
        for (Deck d : all) if (level(a, d) * level(b, d) < 0) return true;
        return false;
    }

    // ── What is in the way ───────────────────────────────────────────────────

    /** Whether r touches one of them, so that {@link #isHit} has to decide. */
    public boolean concerns(Rect r) {
        for (Deck d : all) if (d.way.intersects(r)) return true;
        return false;
    }

    /**
     * Whether there is a wall for somebody.
     * @param ropes whether the ropes of a bridge hold them
     */
    public boolean isHit(Entity who, Rect r, boolean ropes, Predicate<Rect> wall) {
        List<Rect> parts = List.of(r);
        for (Deck d : all) {
            if (!d.way.intersects(r) || level(who, d) == BELOW) continue;
            parts = over(d, parts, ropes, who);
            if (parts == null) return true;
        }
        for (Rect p : parts) if (wall.test(p)) return true;
        return false;
    }

    /** The same for a way that is only looked for: {@code up} says for each bridge whether it leads over it. */
    public boolean isHit(boolean[] up, Rect r, Predicate<Rect> wall) {
        List<Rect> parts = List.of(r);
        for (Deck d : all) {
            if (!up[d.index] || !d.way.intersects(r)) continue;
            parts = over(d, parts, true, null);
            if (parts == null) return true;
        }
        for (Rect p : parts) if (wall.test(p)) return true;
        return false;
    }

    /** What is left of these beside the bridge, or null if a rope is in the way. Nobody is held by a rope they already stand in. */
    private List<Rect> over(Deck d, List<Rect> parts, boolean ropes, Entity who) {
        List<Rect> out = new ArrayList<>();
        int side = d.across ? d.way.y : d.way.x, end = side + (d.across ? d.way.height : d.way.width);
        int a0 = d.across ? d.box.x : d.box.y, a1 = a0 + (d.across ? d.box.width : d.box.height);
        boolean low = false, high = false, near = false; // near: already at the rope on the near side
        if (who != null) {
            Rect s = who.solidArea;
            int p = d.across ? who.worldY + s.y : who.worldX + s.x, q = p + (d.across ? s.height : s.width);
            low = p < side && q > side;
            high = p < end && q > end;
            near = q > end - ROPE;
        }
        for (Rect r : parts) {
            if (ropes && d.across && !near && r.y < end && r.y + r.height > end - ROPE && r.x < a1 && r.x + r.width > a0) return null;
            int first = out.size();
            Secrets.cut(r, d.way, out);
            if (!ropes || !d.way.intersects(r)) continue;
            for (int i = first; i < out.size(); i++) {
                Rect p = out.get(i);
                int s = d.across ? p.y : p.x, a = d.across ? p.x : p.y, l = d.across ? p.width : p.height;
                if (a + l > a0 && a < a1 && (s < side && !low || s >= end && !high)) return null;
            }
        }
        return out;
    }

    // ── Ways ─────────────────────────────────────────────────────────────────

    /** For each bridge whether somebody on the way to a point would go over it. */
    public boolean[] plan(Entity walks, boolean chases) {
        boolean[] up = new boolean[MOST];
        for (Deck d : all) up[d.index] = !isAt(walks, d) && chases && isAt(gp.player, d) ? level(gp.player, d) == UP : level(walks, d) != BELOW;
        return up;
    }

    /** The other way round, for those bridges where that is possible; null if there are none. */
    public boolean[] otherwise(boolean[] up, Entity walks, boolean chases) {
        boolean[] out = up.clone();
        boolean any = false;
        for (Deck d : all) {
            if (isAt(walks, d) || chases && isAt(gp.player, d)) continue;
            out[d.index] = !up[d.index];
            any = true;
        }
        return any ? out : null;
    }

    /** One of the two is on a bridge and the other below: the nearer end, where the way to the player begins. Else null. */
    public int[] wayRound(Entity me) {
        for (Deck d : all) {
            if (!isAt(me, d) || level(me, d) * level(gp.player, d) >= 0) continue;
            int off = gp.tileSize * 3 / 4, mid = d.across ? d.way.y + d.way.height / 2 : d.way.x + d.way.width / 2;
            int a = (d.across ? d.way.x : d.way.y) - off, b = a + (d.across ? d.way.width : d.way.height) + 2 * off, at = d.across ? me.getCenterX() : me.getCenterY();
            int to = Math.abs(at - a) < Math.abs(at - b) ? a : b;
            return d.across ? new int[] { to, mid } : new int[] { mid, to };
        }
        return null;
    }
}
