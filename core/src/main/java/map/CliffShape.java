package map;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;

import map.Cliffs.Cliff;
import map.Cliffs.Look;
import map.Cliffs.Sheets;
import map.Cliffs.Stair;
import map.Cliffs.Way;

/**
 * The finished form of one cliff. Every cell is top, face (1 for the row below the edge, up to the height, which is the foot) or nothing.
 * The tile of a cell only depends on what its eight neighbours are. Where the sheets have no tile for a form, for example a
 * ridge of one tile, the form grows until they do; a room gets wider instead.
 */
public final class CliffShape {

    public final Cliff cliff;
    public final int height;
    private final Look look;
    private final int cols, rows;
    private BitSet top;
    /** Cells where this cliff may have anything: from, to (without). */
    private int c0, r0, c1, r1;

    CliffShape(Cliff cliff, int cols, int rows) {
        this.cliff = cliff;
        this.cols = cols;
        this.rows = rows;
        this.look = cliff.kind();
        this.height = look.height(cliff.height());
        BitSet base = Edges.of(cliff, cols, rows, 1);
        c0 = cols; r0 = rows;
        if (cliff.room()) {
            BitSet open = (BitSet) base.clone();
            for (int i = base.nextSetBit(0); i >= 0; i = base.nextSetBit(i + 1)) {
                for (int k = 1, at = i - cols; k <= height && at >= 0 && !base.get(at); k++, at -= cols) open.set(at);
            }
            // Rock all round the map, or the wall would have no back.
            for (int c = 0; c < cols; c++) { open.clear(c); open.clear((rows - 1) * cols + c); }
            for (int r = 0; r < rows; r++) { open.clear(r * cols); open.clear(r * cols + cols - 1); }
            top = new BitSet(cols * rows);
            top.set(0, cols * rows);
            top.andNot(open);
            mend(open);
            open.set(0, cols * rows);
            open.andNot(top);
            bounds(open);
        } else {
            top = base;
            mend(top);
            // Uneven edges beside a stair may close in on it: then more of the edge is kept.
            for (int beside = 2; beside <= 5 && cliff.edges() > 0 && !cliff.stairs().stream().allMatch(s -> edgeOf(s) >= 0); beside++) {
                top = Edges.of(cliff, cols, rows, beside);
                mend(top);
            }
            bounds(top);
        }
        c0 = Math.max(0, c0 - 1);
        r0 = Math.max(0, r0 - 1);
        c1 = Math.min(cols, c1 + 1);
        r1 = Math.min(rows, r1 + height + 1);
    }

    private void bounds(BitSet of) {
        for (int i = of.nextSetBit(0); i >= 0; i = of.nextSetBit(i + 1)) {
            int c = i % cols, r = i / cols;
            c0 = Math.min(c0, c); r0 = Math.min(r0, r); c1 = Math.max(c1, c + 1); r1 = Math.max(r1, r + 1);
        }
    }

    /** Beyond the map it goes on as it is at the rim. */
    private boolean top(int c, int r) { return top.get(Math.max(0, Math.min(rows - 1, r)) * cols + Math.max(0, Math.min(cols - 1, c))); }

    public boolean isTop(int c, int r) { return c >= 0 && r >= 0 && c < cols && r < rows && top.get(r * cols + c); }

    /** Which row of the face is here, or 0. */
    public int face(int c, int r) {
        if (top(c, r)) return 0;
        for (int k = 1; k <= height; k++) if (top(c, r - k)) return k;
        return 0;
    }

    /** The row of the face that this part of the top hides, or 0: the wall behind reaches down there. */
    private int hidden(int c, int r) {
        if (top(c, r - 1)) { // through the notch in a corner one sees the wall beside
            if (!top(c - 1, r) || !top(c + 1, r) || !top(c, r + 1)) return 0;
            int k = Math.max(face(c - 1, r - 1), face(c + 1, r - 1));
            return k > 0 && k < height ? k + 1 : 0;
        }
        for (int k = 2; k <= height; k++) if (top(c, r - k)) return k;
        return 0;
    }

    /** On the top, and not at its rim. */
    public boolean isInside(int c, int r) {
        for (int dr = -1; dr <= 1; dr++) for (int dc = -1; dc <= 1; dc++) if (!top(c + dc, r + dr)) return false;
        return true;
    }

    /** This point, in 32nds of a tile, is up on the top: within its rim, not before the wall or behind it. */
    boolean isUpOn(int x, int y) {
        int c = x / 32, r = y / 32, u = x % 32, v = y % 32;
        if (cliff.room() || !isTop(c, r)) return false;
        return (top(c, r - 1) || v >= 20) && (top(c - 1, r) || u >= 12) && (top(c + 1, r) || u <= 20) && (height > 0 || top(c, r + 1) || v < 16);
    }

    boolean covers(int c, int r) {
        if (c < c0 || r < r0 || c >= c1 || r >= r1) return false;
        return cliff.room() ? top(c, r) ? !isInside(c, r) : face(c, r) > 0 : top(c, r) || face(c, r) > 0;
    }

    /** From, to (without): nothing of it lies outside. */
    public int[] area() { return new int[] { c0, r0, c1, r1 }; }

    /** Only the parts of these cells that are at least two wide and two high. */
    public static BitSet thick(BitSet cells, int cols, int rows) {
        BitSet out = new BitSet(cols * rows);
        for (int i = cells.nextSetBit(0); i >= 0; i = cells.nextSetBit(i + 1)) {
            if (i % cols == cols - 1 || i / cols == rows - 1 || !cells.get(i + 1) || !cells.get(i + cols) || !cells.get(i + cols + 1)) continue;
            out.set(i, i + 2);
            out.set(i + cols, i + cols + 2);
        }
        return out;
    }

    // ── Forms there are tiles for ────────────────────────────────────────────

    /** A hill gets more top, a room loses rock. */
    private void mend(BitSet around) {
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        BitSet waiting = new BitSet(cols * rows);
        for (int i = around.nextSetBit(0); i >= 0; i = around.nextSetBit(i + 1)) later(i % cols, i / cols, todo, waiting);
        while (!todo.isEmpty()) {
            int i = todo.poll(), c = i % cols, r = i / cols;
            waiting.clear(i);
            int[] fix = top.get(i) ? missing(c, r) : null;
            if (fix == null) continue;
            if (cliff.room()) {
                if (c == 0 || r == 0 || c == cols - 1 || r == rows - 1) continue;
                top.clear(i);
                later(c, r, todo, waiting);
            } else {
                int fc = c + fix[0], fr = r + fix[1];
                if (fc < 0 || fr < 0 || fc >= cols || fr >= rows) continue;
                top.set(fr * cols + fc);
                later(fc, fr, todo, waiting);
            }
        }
    }

    private void later(int c, int r, ArrayDeque<Integer> todo, BitSet waiting) {
        for (int dr = -1; dr <= 1; dr++) for (int dc = -1; dc <= 1; dc++) {
            int x = c + dc, y = r + dr;
            if (x < 0 || y < 0 || x >= cols || y >= rows || waiting.get(y * cols + x)) continue;
            waiting.set(y * cols + x);
            todo.add(y * cols + x);
        }
    }

    /** Null if there is a tile for the top here; otherwise which neighbour would have to be top as well. */
    private int[] missing(int c, int r) {
        boolean n = !top(c, r - 1), s = !top(c, r + 1), w = !top(c - 1, r), e = !top(c + 1, r);
        if (w && e) return new int[] { c + 1 < cols ? 1 : -1, 0 };
        if (n && s) return new int[] { 0, r > 0 ? -1 : 1 };
        boolean nw = !n && !w && !top(c - 1, r - 1), ne = !n && !e && !top(c + 1, r - 1), sw = !s && !w && !top(c - 1, r + 1), se = !s && !e && !top(c + 1, r + 1);
        boolean edge = n || s || w || e;
        if (nw && (edge || ne || sw || se && !look.has("d1"))) return new int[] { -1, -1 };
        if (ne && (edge || se || sw && !look.has("d2"))) return new int[] { 1, -1 };
        if (sw && (edge || se)) return new int[] { -1, 1 };
        if (se && edge) return new int[] { 1, 1 };
        return null;
    }

    /** For tests: a form without a tile is left over here. */
    public boolean isOdd(int c, int r) { return isTop(c, r) && missing(c, r) != null; }

    // ── Tiles ────────────────────────────────────────────────────────────────

    private int[][] topTile(int c, int r) {
        boolean n = !top(c, r - 1), s = !top(c, r + 1), w = !top(c - 1, r), e = !top(c + 1, r);
        if (n) return w ? look.of("nw") : e ? look.of("ne") : look.of("n");
        if (w || e) {
            int beside = w ? face(c - 1, r) : face(c + 1, r);
            String end = s ? w ? "sw" : "se" : w ? "w" : "e";
            if (beside == 0) return look.of(end);
            String side = end + "f"; // against another part of the wall, or its foot
            return beside == height ? look.of(side + "f", side, s ? "s" : end) : look.of(side, s ? "s" : end);
        }
        if (s) return look.of("s");
        boolean nw = !top(c - 1, r - 1), ne = !top(c + 1, r - 1), sw = !top(c - 1, r + 1), se = !top(c + 1, r + 1);
        if (nw && se) return look.of("d1");
        if (ne && sw) return look.of("d2");
        return nw ? look.of("iNW", "c") : ne ? look.of("iNE", "c") : sw ? look.of("iSW", "c") : se ? look.of("iSE", "c") : null;
    }

    private int[][] faceTile(int c, int r, int k) {
        boolean w = !top(c - 1, r) && face(c - 1, r) == 0, e = !top(c + 1, r) && face(c + 1, r) == 0;
        if (look.foot() < 8 && k < height) { // a foot that is only shadow is no wall to lean on
            w |= face(c - 1, r) == height;
            e |= face(c + 1, r) == height;
        }
        String side = w ? "L" : e ? "R" : "";
        if (k == height) return look.of("foot" + side, "foot");
        if (k == height - 1 && look.has("base")) return look.of("base" + side, "base");
        if (side.isEmpty()) {
            if (face(c - 1, r) == height && look.has("faceW")) return look.of("faceW");
            if (face(c + 1, r) == height && look.has("faceE")) return look.of("faceE");
        }
        return look.of("face" + side + (k % 2 == 0 ? "2" : k > 2 ? "3" : ""), "face" + side, "face"); // face3: the odd rows further down
    }

    /** The tile for this cell out of those that fit, or 0. A map that does not know the newer tiles of the sheet gets the first one. */
    private int pick(int[][] those, int c, int r, Sheets sheets) {
        if (those == null) return 0;
        int mix = c * 73856093 ^ r * 19349663;
        mix = (mix ^ mix >>> 15) * 0x85ebca6b;
        int gid = sheets.gid(look.sheet(), those[Math.floorMod(look.across().contains(those) ? c : mix ^ mix >>> 13, those.length)]);
        return gid > 0 ? gid : sheets.gid(look.sheet(), those[0]);
    }

    /** Everything outside a room is rock. */
    void darkness(Cliffs all, Map<Integer, int[]> out, Sheets sheets) {
        int gid = pick(look.of("c"), 0, 0, sheets);
        if (gid == 0) return;
        for (int i = top.nextSetBit(0); i >= 0; i = top.nextSetBit(i + 1)) if (isInside(i % cols, i / cols) && !openTo(all, i)) out.put(i, new int[] { 0, gid });
    }

    /** Another room is here. */
    private boolean openTo(Cliffs all, int i) {
        for (Cliff c : all.all) if (c.id() != cliff.id() && c.room() && !all.shape(c).top.get(i)) return true;
        return false;
    }

    void tiles(Cliffs all, Map<Integer, int[]> out, Sheets sheets) {
        if (sheets.first().applyAsInt(look.sheet()) <= 0) return;
        BitSet onStairs = new BitSet();
        for (Stair s : cliff.stairs()) {
            int row = edgeOf(s), its = way(s) == null ? 0 : sheets.first().applyAsInt(way(s).sheet());
            if (row < 0 || its <= 0) continue;
            Way way = way(s);
            for (int k = 0; k <= height + 1; k++) {
                int[][] pair = way.tiles().get(k == 0 ? "top" : k == height + 1 ? "below" : k == height ? "foot" : k % 2 == 0 && way.tiles().containsKey("mid2") ? "mid2" : "mid");
                if (row + k >= rows) continue;
                for (int c = s.col(); c < s.col() + s.wide(); c++) {
                    int gid = pair == null ? 0 : sheets.gid(way.sheet(), pair[(c - s.col()) % pair.length]);
                    if (gid > 0) put(out, (row + k) * cols + c, gid, false);
                    if (gid > 0 || k > height) onStairs.set((row + k) * cols + c); // nothing grows in front of it
                }
            }
        }
        int[][] ground = look.of("c"), below = look.of("below");
        for (int r = r0; r < r1; r++) for (int c = c0; c < c1; c++) {
            int i = r * cols + c;
            if (onStairs.get(i) || cliff.room() && top.get(i) && openTo(all, i)) continue;
            if (top.get(i)) {
                int behind = hidden(c, r);
                if (behind > 0) put(out, i, pick(faceTile(c, r, behind), c, r, sheets), false);
                int[][] those = topTile(c, r);
                if (those == null && look.fill() && !cliff.room()) those = ground;
                int gid = pick(those, c, r, sheets);
                if (gid > 0) put(out, i, gid, those == ground);
            } else {
                int k = face(c, r);
                if (k > 0) put(out, i, pick(faceTile(c, r, k), c, r, sheets), false);
                else if (below != null && r > 0 && face(c, r - 1) == height) { // what grows in front of it, on the ground
                    int gid = pick(below, c, r, sheets);
                    if (gid > 0) put(out, i, gid, false);
                }
            }
        }
    }

    /** Lay a tile over what is there. {@code hides}: nothing below shows. */
    private static void put(Map<Integer, int[]> out, int i, int gid, boolean hides) {
        int[] was = out.get(i);
        out.put(i, new int[] { was == null || hides ? 0 : was[1], gid });
    }

    // ── Stairs ───────────────────────────────────────────────────────────────

    private Way way(Stair s) {
        for (Way w : look.ways()) if (w.name().equalsIgnoreCase(s.way())) return w;
        return look.ways().isEmpty() ? null : look.ways().get(0);
    }

    /** The row of the edge this stair starts at now, or -1 if the edge is not straight there any more. */
    public int edgeOf(Stair s) {
        for (int d = 0; d <= 4; d++) {
            if (stairFits(s.col(), s.row() + d, s.wide())) return s.row() + d;
            if (d > 0 && stairFits(s.col(), s.row() - d, s.wide())) return s.row() - d;
        }
        return -1;
    }

    /** Straight edge above, and the whole face down to free ground. */
    private boolean stairFits(int col, int row, int wide) {
        if (look.ways().isEmpty() || row < 1 || col < 1 || col + wide >= cols || !top(col - 1, row) || !top(col + wide, row) || row + height >= rows) return false;
        for (int c = col; c < col + wide; c++) {
            if (!top(c, row) || top(c, row + 1) || !top(c, row - 1)) return false;
            for (int k = 1; k <= height; k++) if (face(c, row + k) != k) return false;
            if (row + height + 1 < rows && top(c, row + height + 1)) return false;
        }
        return true;
    }

    /** Where a stair of this width would go for this cell of the edge or face, or null. */
    public Stair stairAt(int c, int r, int wide, String way) {
        int row = r - face(c, r);
        if (!isTop(c, row) || top(c, row + 1)) return null;
        for (int shift : new int[] { 0, 1, -1, 2, -2, 3, -3 }) {
            int col = c - (wide - 1) / 2 + shift;
            if (col <= c && col + wide > c && stairFits(col, row, wide)) return new Stair(col, row, wide, way);
        }
        return null;
    }

    public boolean isOnStair(Stair s, int c, int r) {
        int row = edgeOf(s);
        return row >= 0 && c >= s.col() && c < s.col() + s.wide() && r >= row && r <= row + height;
    }

    // ── What blocks ──────────────────────────────────────────────────────────

    /** Rectangles {x, y, width, height} in 32nds of a tile: the rim, the edge and the face, but neither the top nor stairs. */
    public List<int[]> blocks(Cliffs all) {
        BitSet stairs = new BitSet();
        for (Stair s : cliff.stairs()) {
            int row = edgeOf(s);
            if (row >= 0) for (int r = row; r <= row + height; r++) stairs.set(r * cols + s.col(), r * cols + s.col() + s.wide());
        }
        List<int[]> out = new ArrayList<>();
        for (int r = r0; r < r1; r++) for (int c = c0; c < c1; c++) {
            if (stairs.get(r * cols + c) || cliff.room() && top(c, r) && openTo(all, r * cols + c)) continue;
            int x = c * 32, y = r * 32;
            if (!top(c, r)) {
                int k = face(c, r);
                if (k == 0) continue;
                boolean w = !top(c - 1, r) && face(c - 1, r) == 0, e = !top(c + 1, r) && face(c + 1, r) == 0;
                add(out, x + (w ? 8 : 0), y, x + (e ? 24 : 32), y + (k == height ? look.foot() : 32));
                continue;
            }
            boolean n = !top(c, r - 1), s = !top(c, r + 1), w = !top(c - 1, r), e = !top(c + 1, r);
            int left = w && face(c - 1, r) == 0 ? 8 : 0, right = e && face(c + 1, r) == 0 ? 24 : 32;
            if (n) add(out, x + left, y + (hidden(c, r) > 0 ? 0 : 8), x + right, y + 20);
            if (w) add(out, x + left, y + (n ? 8 : 0), x + left + 12, y + 32);
            if (e) add(out, x + right - 12, y + (n ? 8 : 0), x + right, y + 32);
            if (s) add(out, x + left, y + (height == 0 ? 8 : 16), x + right, y + (height == 0 ? 24 : 32));
            if (!n && !w && !top(c - 1, r - 1)) add(out, x, y, x + 20, y + 20);
            if (!n && !e && !top(c + 1, r - 1)) add(out, x + 12, y, x + 32, y + 20);
            if (!s && !w && !top(c - 1, r + 1)) add(out, x, y + 12, x + 12, y + 32);
            if (!s && !e && !top(c + 1, r + 1)) add(out, x + 20, y + 12, x + 32, y + 32);
        }
        join(out, true);
        join(out, false);
        return out;
    }

    private static void add(List<int[]> out, int x0, int y0, int x1, int y1) { if (x1 > x0 && y1 > y0) out.add(new int[] { x0, y0, x1 - x0, y1 - y0 }); }

    /** Make one of those that lie side by side with the same height, or below each other with the same width. */
    private static void join(List<int[]> list, boolean across) {
        int a = across ? 0 : 1, b = 1 - a;
        list.sort((p, q) -> p[b] != q[b] ? Integer.compare(p[b], q[b]) : p[b + 2] != q[b + 2] ? Integer.compare(p[b + 2], q[b + 2]) : Integer.compare(p[a], q[a]));
        List<int[]> out = new ArrayList<>();
        int[] last = null;
        for (int[] q : list) {
            if (last != null && last[b] == q[b] && last[b + 2] == q[b + 2] && q[a] <= last[a] + last[a + 2]) {
                last[a + 2] = Math.max(last[a + 2], q[a] + q[a + 2] - last[a]);
            } else {
                out.add(last = q.clone());
            }
        }
        list.clear();
        list.addAll(out);
    }

    // ── Uneven edges ─────────────────────────────────────────────────────────

    /** Moves the line a little in and out, so that it does not look drawn with a ruler. The same cliff always gets the same line. */
    private static final class Edges {

        /** @param beside so many tiles beside a stair stay as they are above it */
        static BitSet of(Cliff cliff, int cols, int rows, int beside) {
            BitSet cells = (BitSet) cliff.cells().clone();
            int far = cliff.edges();
            if (far == 0 || cells.isEmpty()) return cells;
            BitSet out = (BitSet) cells.clone();
            int reach = far + 3;
            int[][] inside = depth(cells, cols, rows, reach, true), outside = depth(cells, cols, rows, far, false);
            for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (inside[c][r] == 0 && outside[c][r] == 0) continue;
                double wave = wave(cliff.id(), c, r + cliff.shift()) * (far + 0.8);
                if (cells.get(i)) {
                    // Only where there is plenty of ground behind the edge, or narrow parts would come apart.
                    if (inside[c][r] <= far && -wave >= inside[c][r] && deepNear(inside, c, r, reach, cols, rows)) out.clear(i);
                } else if (wave >= outside[c][r]) {
                    out.set(i);
                }
            }
            for (Stair s : cliff.stairs()) { // the edge above a stair stays as it was drawn
                for (int r = Math.max(0, s.row() - 2); r <= Math.min(rows - 1, s.row() + cliff.height() + 2); r++) for (int c = Math.max(0, s.col() - beside); c < Math.min(cols, s.col() + s.wide() + beside); c++) {
                    out.set(r * cols + c, r <= s.row());
                }
            }
            return out;
        }

        private static boolean deepNear(int[][] depth, int c, int r, int reach, int cols, int rows) {
            for (int y = Math.max(0, r - reach); y <= Math.min(rows - 1, r + reach); y++) for (int x = Math.max(0, c - reach); x <= Math.min(cols - 1, c + reach); x++) {
                if (depth[x][y] >= reach) return true;
            }
            return false;
        }

        /** For each cell inside (or outside) how many steps it is to the other side, up to {@code far}. Zero for those further out, and not asked. */
        private static int[][] depth(BitSet cells, int cols, int rows, int far, boolean inside) {
            int[][] out = new int[cols][rows];
            for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
                if (cells.get(r * cols + c) != inside) continue;
                int d = 1;
                search:
                for (; d <= far; d++) {
                    for (int y = Math.max(0, r - d); y <= Math.min(rows - 1, r + d); y++) for (int x = Math.max(0, c - d); x <= Math.min(cols - 1, c + d); x++) {
                        if (cells.get(y * cols + x) != inside) break search;
                    }
                }
                out[c][r] = d <= far ? d : inside ? far : 0;
            }
            return out;
        }

        /** -1 to 1, changing softly from place to place. */
        private static double wave(int seed, int c, int r) {
            double size = 3.5, x = c / size, y = r / size;
            int cx = (int) Math.floor(x), cy = (int) Math.floor(y);
            double fx = soft(x - cx), fy = soft(y - cy);
            double a = at(seed, cx, cy) + (at(seed, cx + 1, cy) - at(seed, cx, cy)) * fx, b = at(seed, cx, cy + 1) + (at(seed, cx + 1, cy + 1) - at(seed, cx, cy + 1)) * fx;
            return a + (b - a) * fy;
        }

        private static double soft(double t) { return t * t * (3 - 2 * t); }

        private static double at(int seed, int x, int y) {
            int h = seed * 374761393 + x * 668265263 + y * 1274126177;
            h = (h ^ h >>> 13) * 1103515245;
            return ((h ^ h >>> 16) & 0xFFFF) / 32767.5 - 1;
        }
    }
}
