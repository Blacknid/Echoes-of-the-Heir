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
        /** The heights of the two hills, 0 where nobody can tell. */
        public final int hill0, hill1;
        /** The hill at this end is higher or lower than the bridge; else null. */
        public final DeckEnd end;
        /** There is no room for a ladder where it would end. */
        public final boolean lacksRoom;
        private final Rect[] parts;             // all of the way
        private final Rect air;                 // nobody on the bridge can go here, except on its way

        private Deck(IT_Bridge bridge, Rect box, Rect way, int gap0, int gap1, int from, int to, int height, int index, int hill0, int hill1, DeckEnd end) {
            this.hill0 = hill0;
            this.hill1 = hill1;
            this.lacksRoom = end != null && end.kind == DeckEnd.Kind.NO_ROOM;
            end = lacksRoom ? null : end;       // then it leads straight over, as between two that are equally high
            this.end = end;
            this.bridge = bridge;
            this.across = box.width >= box.height;
            this.box = box;
            this.way = way;
            parts = end != null && end.isOpen() ? new Rect[] { way, end.shaft, end.landing } : new Rect[] { way };
            this.gap0 = gap0;
            this.gap1 = gap1;
            this.from = from;
            this.to = to;
            this.height = height;
            this.index = index;
            if (end == null) {
                air = null;
                return;
            }
            int a0 = across ? box.x : box.y, a1 = a0 + (across ? box.width : box.height), out = 200; // as far as somebody could be beside it
            if (end.dir > 0) a1 = end.edge + 8; else a0 = Math.min(end.edge, end.planks) - 8;
            air = across ? new Rect(a0, box.y - out, a1 - a0, box.height + 2 * out) : new Rect(box.x - out, a0, box.width + 2 * out, a1 - a0);
        }

        private boolean holds(int x, int y, int w, int h) {
            for (Rect p : parts) if (meets(p, x, y, w, h)) return true;
            return false;
        }
        private boolean holds(Rect r) { return holds(r.x, r.y, r.width, r.height); }

        /** What of this is not over its way. */
        private List<Rect> beside(Rect r) {
            List<Rect> left = List.of(r);
            for (Rect p : parts) {
                List<Rect> next = new ArrayList<>();
                for (Rect l : left) Secrets.cut(l, p, next);
                left = next;
            }
            return left;
        }

        private boolean isInAir(List<Rect> those) {
            for (Rect r : those) if (air.intersects(r)) return true;
            return false;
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
    private int ladders, version, now, walls = -1, madeAt;
    private int late = MOST;                    // bridges from this number on came while the game went on, over whoever stood there
    private final Map<Object, Place> others = new WeakHashMap<>(); // of those who are no Entity

    Decks(GamePanel gp) { this.gp = gp; }

    void clear() {
        if (!all.isEmpty()) version++;
        all = drawn = List.of();
        known.clear();
    }

    public boolean isEmpty() { return all.isEmpty(); }
    public List<Deck> all() { return all; }

    private List<Deck> drawn = List.of();
    /** Also those that are being laid: nobody can be on them yet. */
    public List<Deck> drawn() { return drawn; }
    void coming(List<Deck> laid) {
        if (laid.isEmpty()) {
            drawn = all;
            return;
        }
        drawn = new ArrayList<>(all);
        drawn.addAll(laid);
    }
    public boolean isBelow(Entity e, Deck d) { return d.bridge.isOpen() ? level(e, d) == BELOW : true; }

    public Deck of(IT_Bridge b) {
        for (Deck d : all) if (d.bridge == b) return d;
        return null;
    }

    // ── Which bridges are high ───────────────────────────────────────────────

    /** Every tick, with all bridges that are there. */
    void tick(List<IT_Bridge> open) {
        now++;
        int state = 0;                          // of the ladders
        for (IT_Bridge b : open) state = state * 2 + (b.isLadderDown() ? 1 : 0);
        if (!known.equals(open) || state != ladders || walls != gp.cChecker.wallsVersion()) {
            known.clear();
            known.addAll(open);
            ladders = state;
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
                late = same && gp.eHandler.isSettled() ? all.size() : MOST;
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
        List<int[]> outs = new ArrayList<>();
        for (int s = 0; s <= wide - lane; s += STEP) {
            for (int i = 0; i < n; i++) wall[i] = wall(across, first + i * STEP, side + s, lane);
            int out0 = outer(wall, g0 - 1, -1), out1 = outer(wall, g1, 1);
            outs.add(new int[] { out0, out1 });
            o0 = Math.max(o0, out0);
            if (out1 >= 0 && (o1 < 0 || out1 < o1)) o1 = out1;
        }
        int f0 = o0, f1 = o1;                   // and the others as well, if their edge is only a little further
        for (int[] o : outs) {
            if (o[0] >= o0 - 4 && o[0] >= 0) f0 = Math.min(f0, o[0]);
            if (o[1] >= 0 && o[1] <= o1 + 4) f1 = Math.max(f1, o[1]);
        }
        int w0 = o0 < 0 ? start : Math.min(start, first + (f0 + 1) * STEP), w1 = o1 < 0 ? end : Math.max(end, first + f1 * STEP);
        int from = gap0 - (o0 < 0 ? STEP : (g0 - 1 - o0) * STEP / 2), to = gap1 + (o1 < 0 ? STEP : (o1 - g1) * STEP / 2);
        Rect way = across ? new Rect(w0, box.y, w1 - w0, box.height) : new Rect(box.x, w0, box.width, w1 - w0);

        int mid = side + wide / 2, valley = total(across, (gap0 + gap1) / 2, mid);
        int h0 = hill(across, from - STEP, mid, -1, valley), h1 = hill(across, to + STEP, mid, 1, valley);
        if (h0 <= 0 || h1 <= 0 || h0 == h1) return new Deck(b, box, way, gap0, gap1, from, to, h0 > 0 ? h0 : h1 > 0 ? h1 : 2, index, Math.max(0, h0), Math.max(0, h1), null);
        int starts = b.startsAt(), high = starts == 0 ? h0 : starts == 1 ? h1 : Math.min(h0, h1);
        DeckEnd e = far(b, across, box, gap0, gap1, high == h0 ? 1 : -1, (high == h0 ? h1 : h0) - high, valley);
        if (e.kind != DeckEnd.Kind.NO_ROOM) {
            if (e.dir > 0) w1 = e.planks; else w0 = e.planks;
            way = across ? new Rect(w0, box.y, w1 - w0, box.height) : new Rect(box.x, w0, box.width, w1 - w0);
        }
        return new Deck(b, box, way, gap0, gap1, from, to, high, index, h0, h1, e);
    }

    // ── The end at a hill of another height ──────────────────────────────────

    private DeckEnd far(IT_Bridge b, boolean across, Rect box, int gap0, int gap1, int dir, int rise, int valley) {
        int t = gp.tileSize, by = Math.abs(rise) * t, lane = DeckEnd.LANE, half = DeckEnd.HALF;
        DeckEnd.Kind kind = "wall".equals(b.farEnd) ? DeckEnd.Kind.WALL : b.isLadderDown() ? DeckEnd.Kind.LADDER : DeckEnd.Kind.ROLLED;
        if (across) {
            int edge = dir > 0 ? gap1 : gap0, x = dir > 0 ? edge - lane : edge, foot = rise > 0 ? box.y + 32 : box.y + box.height - 34;
            for (int off : new int[] { 0, -16, 16, -32, 32 }) {
                int land = foot - rise * t + off, out = behind(true, edge - dir * 48, dir, land - half, 2 * half);
                if (out == NOWHERE || !isHill(true, out + dir * 16, land, rise)) continue;
                Rect shaft = new Rect(x, Math.min(foot, land) - half, lane, Math.abs(foot - land) + 2 * half), at = dir > 0 ? new Rect(x, land - half, out - x, 2 * half) : new Rect(out, land - half, x + lane - out, 2 * half);
                return new DeckEnd(kind, true, dir, rise, edge, edge, x + lane / 2, foot, out + dir * 16, land, shaft, at);
            }
            return new DeckEnd(kind == DeckEnd.Kind.WALL ? kind : DeckEnd.Kind.NO_ROOM, true, dir, rise, edge, edge, x + lane / 2, foot, edge + dir * 30, foot - rise * t, new Rect(x, foot - half, lane, half), null);
        }
        int cx = box.x + box.width / 2, x = cx - lane / 2, back = dir > 0 ? gap1 : gap0, out = behind(false, back - dir * 8, dir, x, lane);
        boolean room = out != NOWHERE && isHill(false, out + dir * 16, cx, rise);
        if (out == NOWHERE) out = back + dir * 16;
        int edge = dir > 0 ? gap1 : out, planks = dir < 0 ? rise > 0 ? edge + by : edge + 24 : rise > 0 ? edge : edge - by;
        if (dir > 0 ? planks < gap0 + t / 2 : planks > gap1 - t / 2) {
            room = false;
            planks = back;
        }
        int a = Math.min(planks, out) - 12, z = Math.max(planks, out) + 12;
        Rect shaft = new Rect(x, a, lane, z - a);
        return new DeckEnd(room || kind == DeckEnd.Kind.WALL ? kind : DeckEnd.Kind.NO_ROOM, false, dir, rise, edge, planks, cx, planks - dir * 16, cx, out + dir * 16, shaft, shaft);
    }

    private static final int NOWHERE = Integer.MIN_VALUE;

    /** Along from here, first through a wall: where one can stand behind it. */
    private int behind(boolean across, int from, int dir, int side, int wide) {
        boolean through = false;
        for (int i = 0, free = 0; i < gp.tileSize * 7 / STEP; i++) {
            int at = from + dir * i * STEP - (dir < 0 ? STEP : 0);
            if (wall(across, at, side, wide)) {
                through = true;
                free = 0;
            } else if (++free == 4 && through) return from + dir * (i - 3) * STEP;
        }
        return NOWHERE;
    }

    /** With hills of the Cliffs tool it is known whether this is the top of one. */
    private boolean isHill(boolean across, int along, int side, int rise) {
        if (gp.cliffs == null || gp.cliffs.isEmpty() || rise < 0) return true;
        int t = gp.tileSize, col = (across ? along : side) / t, row = (across ? side : along) / t;
        Cliffs.Cliff c = gp.cliffs.under(col, row);
        return c == null ? !faces().isEmpty() : c.room() || gp.cliffs.shape(c).isTop(col, row);
    }

    private int total(boolean across, int along, int side) {
        int t = gp.tileSize;
        if (gp.cliffs == null || gp.cliffs.isEmpty()) return 0;
        Cliffs.Cliff c = across ? gp.cliffs.under(along / t, side / t) : gp.cliffs.under(side / t, along / t);
        return c == null ? 0 : gp.cliffs.total(c);
    }

    /** How high the hill at this end is above the ground below the bridge, 0 if nobody can tell. */
    private int hill(boolean across, int along, int side, int dir, int valley) {
        int t = gp.tileSize;
        for (int i = 0; i < 2; i++) {
            int h = total(across, along + dir * i * t, side) - valley;
            if (h > 0) return h;
        }
        int[] often = new int[13];              // of normal tiles: so many rows of rock are below its edge
        for (int i = 0; i < 4; i++) {
            int x = across ? along + dir * (i + 1) * t / 2 : side + (i % 2 == 0 ? 1 : -1) * (i + 1) / 2 * t, y = across ? side : along;
            often[rock(x / t, y / t)]++;
        }
        int best = 0;
        for (int h = 1; h < often.length; h++) if (often[h] > 0 && (best == 0 || often[h] > often[best])) best = h;
        return best;
    }

    /** Whether the front of a rock is here. */
    public boolean face(int col, int row) {
        if (col < 0 || row < 0 || col >= gp.tileM.currentMapCols || row >= gp.tileM.currentMapRows) return false;
        java.util.Set<Integer> faces = faces();
        for (int[][] l : gp.tileM.mapLayers) if (l[col][row] != 0 && faces.contains(l[col][row])) return true;
        return false;
    }

    /** The rows of face from here down the screen. */
    int rock(int col, int row) {
        java.util.Set<Integer> faces = faces();
        int n = 0;
        for (int r = Math.max(0, row), end = Math.min(gp.tileM.currentMapRows, row + 24); r < end; r++) {
            boolean is = false;
            if (col >= 0 && col < gp.tileM.currentMapCols) for (int[][] l : gp.tileM.mapLayers) is |= l[col][r] != 0 && faces.contains(l[col][r]);
            if (is) n++;
            else if (n > 0) break;
        }
        return Math.min(12, n);
    }

    private java.util.Set<Integer> faceTiles = java.util.Set.of();
    private String faceMap;

    /** The tiles of this map that are the front of a rock, as far as the Cliffs tool knows them. */
    private java.util.Set<Integer> faces() {
        String map = gp.mapManager.currentMapId;
        if (map != null && map.equals(faceMap)) return faceTiles;
        faceMap = map;
        faceTiles = new java.util.HashSet<>();
        for (Cliffs.Look look : Cliffs.looks()) for (tile.TileManager.Tileset s : gp.tileM.getTilesets()) if (s.source().endsWith(look.sheet())) {
            look.tiles().forEach((name, at) -> {
                if (name.startsWith("face") || name.startsWith("base") || name.startsWith("foot")) for (int[] p : at) faceTiles.add(s.firstGID() + p[1] * s.columns() + p[0]);
            });
        }
        return faceTiles;
    }

    /** What a bridge would be that is only being drawn; null if it would be flat. */
    public Deck wouldBe(IT_Bridge b) { return look(b, 0); }

    private boolean wall(boolean across, int along, int side, int wide) {
        return gp.cChecker.wallHits(across ? new Rect(along, side, STEP, wide) : new Rect(side, along, wide, STEP));
    }

    /** From the inner side of a wall outwards: the first free place wide enough to stand there, or -1. */
    private static int outer(boolean[] wall, int i, int dir) {
        for (int k = 0, at = i; k < 16 && at >= 0 && at < wall.length; k++, at += dir) if (wall[at]) { // not in a niche before it
            i = at;
            break;
        }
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

    // ── Who is where ─────────────────────────────────────────────────────────

    private static boolean meets(Rect r, int x, int y, int w, int h) {
        return x < r.x + r.width && x + Math.max(1, w) > r.x && y < r.y + r.height && y + Math.max(1, h) > r.y;
    }

    private static boolean isAt(Entity e, Deck d) {
        Rect a = e.solidArea;
        return d.holds(e.worldX + a.x, top(e), a.width, a.height);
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
        if (!d.holds(x, y, w, h)) {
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

    /** It has fallen off this bridge. */
    void below(Entity e, Deck d) {
        if (e.deckPlace == null) e.deckPlace = new Place();
        fresh(e.deckPlace);
        e.deckPlace.level[d.index] = BELOW;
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
        for (Deck d : all) if (d.holds(r)) return true;
        return false;
    }

    /**
     * Whether there is a wall for somebody.
     * @param ropes whether the ropes of a bridge hold them
     */
    public boolean isHit(Entity who, Rect r, boolean ropes, Predicate<Rect> wall) {
        List<Rect> parts = List.of(r);
        for (Deck d : all) {
            if (!d.holds(r) || level(who, d) == BELOW) continue;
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
            if (!up[d.index] || !d.holds(r)) continue;
            parts = over(d, parts, true, null);
            if (parts == null) return true;
        }
        for (Rect p : parts) if (wall.test(p)) return true;
        return false;
    }

    /** What is left of these beside the bridge, or null if a rope is in the way, from inside or from outside. Nobody is held by a rope they already stand in. */
    private List<Rect> over(Deck d, List<Rect> parts, boolean ropes, Entity who) {
        List<Rect> out = new ArrayList<>();
        if (d.end != null) return overWithEnd(d, parts, ropes, who);
        int side = d.across ? d.way.y : d.way.x, end = side + (d.across ? d.way.height : d.way.width);
        int a0 = d.across ? d.box.x : d.box.y, a1 = a0 + (d.across ? d.box.width : d.box.height);
        boolean low = false, high = false, near = false; // near: already at the rope on the near side
        if (who != null) {
            Rect s = who.solidArea;
            int p = d.across ? who.worldY + s.y : who.worldX + s.x, q = p + (d.across ? s.height : s.width);
            int a = d.across ? who.worldX + s.x : who.worldY + s.y;
            boolean along = a < a1 && a + (d.across ? s.width : s.height) > a0; // not only behind the end of the rope
            low = along && p < side && q > side;
            high = along && p < end && q > end;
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

    /** The same where the hill at one end has another height. */
    private static List<Rect> overWithEnd(Deck d, List<Rect> parts, boolean ropes, Entity who) {
        List<Rect> out = new ArrayList<>();
        Rect s = who == null ? null : who.solidArea, is = s == null ? null : new Rect(who.worldX + s.x, who.worldY + s.y, s.width, s.height);
        if (is != null && (is.width <= 0 || is.height <= 0)) is = null;
        boolean held = ropes && (is == null || !d.holds(is) || !d.isInAir(d.beside(is))); // who stands beside it on the hill does not get in through the railing
        int rope = d.way.y + d.way.height - ROPE;
        boolean near = is != null && is.y + is.height > rope;
        for (Rect r : parts) {
            boolean down = d.end.isOpen() && d.end.rise < 0 && r.x >= d.end.shaft.x && r.x + r.width <= d.end.shaft.x + d.end.shaft.width;
            if (ropes && d.across && !near && !down && r.y < rope + ROPE && r.y + r.height > rope && r.x < d.way.x + d.way.width && r.x + r.width > d.box.x) return null;
            List<Rect> left = d.beside(r);
            if (held && d.isInAir(left)) return null;
            out.addAll(left);
        }
        return out;
    }

    // ── Ladders ──────────────────────────────────────────────────────────────

    /** On the rungs one is slower. */
    public boolean isClimbing(Entity e) { return rungs(e) != null; }

    /** The ladder or rope somebody is on, or null. */
    public DeckEnd rungs(Entity e) {
        for (Deck d : all) if (d.end != null && d.end.isOpen() && level(e, d) == UP && d.end.isRung(middleX(e), middleY(e))) return d.end;
        return null;
    }

    private static int middleX(Entity e) { return e.worldX + e.solidArea.x + e.solidArea.width / 2; }
    private static int middleY(Entity e) { return e.worldY + e.solidArea.y + e.solidArea.height / 2; }

    /**
     * Whoever walks against the rock beside a ladder is led onto it, up or down, and off it again.
     * @param dx the way they want to go, -1, 0 or 1; so is dy
     * @return where to go in addition: {dx, dy}, or null; with a third number, only there
     */
    public int[] lead(Entity e, int dx, int dy) {
        if (dx != 0 == (dy != 0)) return null;
        for (Deck d : all) {
            DeckEnd l = d.end;
            if (l == null || !l.isOpen() || l.across != (dx != 0) || level(e, d) == BELOW) continue;
            Rect a = e.solidArea, s = l.shaft;
            int x = middleX(e), y = middleY(e), to;
            boolean on = level(e, d) == UP, there = (l.across ? dx : dy) == l.dir;
            if (l.across) {
                boolean in = on && x - a.width / 2 >= s.x - 2 && x + a.width / 2 <= s.x + s.width + 2;
                boolean hill = !there && (x - l.edge) * l.dir > 0 && (x - l.landX) * l.dir < gp.tileSize / 2 && Math.abs(y - l.landY) < 34;
                if (there && in) to = l.landY;
                else if (!there && in && (y - a.height / 2 < d.way.y || y + a.height / 2 > d.way.y + d.way.height - ROPE)) to = l.footY;
                else if (hill) to = l.landY;
                else continue;
                if (Math.abs(to - y) <= (hill ? 8 : 3)) continue;
                int down = to > y ? 1 : -1, aside = l.artX() - x;
                if (there || !on || !l.isRung(x, y)) return new int[] { 0, down };
                return new int[] { Math.abs(aside) > 4 ? Integer.signum(aside) : 0, down, 1 }; // in the middle of the rungs, until they end
            } else {
                boolean before = there ? on && (y - l.planks) * l.dir > -40 : (y - l.landY) * l.dir > -20 && (y - l.landY) * l.dir < 24;
                if (before && Math.abs(x - l.footX) > 8 && Math.abs(x - l.footX) < (there ? 200 : 46)) return new int[] { x < l.footX ? 1 : -1, 0 };
            }
        }
        return null;
    }

    /** The bridge with a rolled-up ladder that somebody on its upper side could kick down from here, or null. */
    public Deck rolledNear(Entity e) {
        for (Deck d : all) {
            if (d.end == null || d.end.kind != DeckEnd.Kind.ROLLED || (level(e, d) == UP) != d.end.rise < 0 || level(e, d) == BELOW) continue;
            if (Math.hypot(middleX(e) - d.end.rollX(), middleY(e) - d.end.rollY()) < gp.tileSize) return d;
        }
        return null;
    }

    /** They came down onto it. */
    public void put(Entity e, Deck d) {
        level(e, d);
        if (isAt(e, d)) e.deckPlace.level[d.index] = UP;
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
            if (d.end != null) {
                if (!d.end.isOpen()) to = d.end.dir > 0 ? a : b;
                else if (to == (d.end.dir > 0 ? b : a)) return new int[] { d.end.landX + (d.across ? d.end.dir * 16 : 0), d.end.landY + (d.across ? 0 : d.end.dir * 16) };
            }
            return d.across ? new int[] { to, mid } : new int[] { mid, to };
        }
        return null;
    }
}
