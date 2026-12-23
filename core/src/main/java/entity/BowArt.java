package entity;

import java.util.HashMap;
import java.util.Map;

import gfx.Sprite;
import util.ResourceCache;

/**
 * Pictures of the bow and its arrow, made from two item pictures that point to the upper right like the swords: turned to any side, the ends
 * of the bow bent back by the pull, the string put on. Whole art pixels, colours argb, 0 is empty.
 */
public final class BowArt {

    static final int DIRECTIONS = 64, PULLS = 7, SIZE = 57;
    /** How the bow is shown: 0 to PULLS - 1 with an arrow on the string, or without one, or on the back. */
    static final int EMPTY = PULLS, BACK = PULLS + 1;
    private static final double HAND = 0.8, ON_BACK = 0.65, BENDS = 3.2, DRAWS = 5.5;
    private static final int STRING = 0xFFE6DCC8;
    static final int HEAD = 5;
    private static final String BOW = "/res/weapons/bow.png", ARROW = "/res/projectiles/bow arrow.png";

    /** One picture: the colours inside its outline, and its places along the shot (u) and across it (v), seen from the grip. */
    static final class Shape {
        final double[] u, v;
        final int[] color;
        final int ink;
        double far, back, front;        // half its length across; its ends along the shot

        Shape(int[] argb, int w, int h, boolean grip) {
            ink = Turned.darkest(argb);
            int[] in = Turned.inside(argb, w, h, ink);
            int n = 0;
            for (int p : in) if (p != 0 && p >>> 24 > 127) n++;
            u = new double[n];
            v = new double[n];
            color = new int[n];
            double grow = 32.0 / w;
            for (int i = 0, k = 0; i < in.length; i++) if (in[i] != 0 && in[i] >>> 24 > 127) {
                double x = (i % w + 0.5) * grow, y = (i / w + 0.5) * grow;
                u[k] = (x - y) / Math.sqrt(2);
                v[k] = (x + y) / Math.sqrt(2);
                color[k++] = in[i];
            }
            double lo = 1e9, hi = -1e9;
            for (double d : v) { lo = Math.min(lo, d); hi = Math.max(hi, d); }
            double middle = (lo + hi) / 2, at = 0;
            far = (hi - lo) / 2;
            int near = 0;
            for (int k = 0; k < n; k++) if (Math.abs(v[k] - middle) < 1.5) { at += u[k]; near++; }
            at = near == 0 ? 0 : at / near;
            if (!grip) {                        // an arrow is held by its end
                at = 1e9;
                for (double d : u) at = Math.min(at, d);
            }
            for (int k = 0; k < n; k++) {
                u[k] -= at;
                v[k] -= middle;
                front = Math.max(front, u[k]);
            }
            int ends = 0;
            for (int k = 0; k < n; k++) if (Math.abs(v[k]) > far - 1.2) { back += u[k]; ends++; }
            back = ends == 0 ? 0 : back / ends;
        }
    }

    private BowArt() { }

    /** Puts a shape on a square whose middle is the grip, {@code dx} further along the shot; what is beyond {@code upTo} stays away. */
    private static int[][] plot(Shape s, double angle, double scale, double bend, double dx, double upTo) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        int fine = 5;
        Map<Integer, Map<Integer, Integer>> votes = new HashMap<>();
        double cell = Math.sqrt(2) / 2;
        for (int k = 0; k < s.u.length; k++) for (int a = 0; a < fine; a++) for (int b = 0; b < fine; b++) {
            double px = (a + 0.5) / fine - 0.5, py = (b + 0.5) / fine - 0.5, u = s.u[k] + (px - py) * cell, v = s.v[k] + (px + py) * cell;
            if (u > upTo) continue;
            double out = Math.min(1.1, Math.abs(v) / Math.max(1, s.far));
            u = (u - bend * Math.pow(out, 1.7)) * scale + dx;
            v = v * (1 - bend * 0.018) * scale;
            int x = (int) Math.floor(u * cos - v * sin + SIZE / 2.0), y = (int) Math.floor(u * sin + v * cos + SIZE / 2.0);
            if (x < 1 || y < 1 || x >= SIZE - 1 || y >= SIZE - 1) continue;
            votes.computeIfAbsent(y * SIZE + x, q -> new HashMap<>()).merge(s.color[k], 1, Integer::sum);
        }
        int[][] to = new int[SIZE][SIZE];
        double full = fine * fine / (scale * scale);
        votes.forEach((at, those) -> {
            int sum = 0, best = 0, most = 0;
            for (var e : those.entrySet()) {
                sum += e.getValue();
                if (e.getValue() > most) { most = e.getValue(); best = e.getKey(); }
            }
            if (sum >= full * 0.34) to[at / SIZE][at % SIZE] = best;
        });
        return to;
    }

    private static void over(int[][] to, int[][] from) {
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) if (from[y][x] != 0) to[y][x] = from[y][x];
    }

    private static void line(int[][] to, double x0, double y0, double x1, double y1, int color) {
        int n = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= n; i++) {
            double t = n == 0 ? 0 : i / (double) n;
            int x = (int) Math.floor(x0 + (x1 - x0) * t), y = (int) Math.floor(y0 + (y1 - y0) * t);
            if (x >= 0 && y >= 0 && x < SIZE && y < SIZE) to[y][x] = color;
        }
    }

    static int[][] bow(Shape bow, Shape arrow, double angle, int look) {
        boolean back = look == BACK, empty = look >= EMPTY;
        double p = empty ? 0 : look / (double) (PULLS - 1), scale = back ? ON_BACK : HAND, bend = 1 + BENDS * p;
        double cos = Math.cos(angle), sin = Math.sin(angle), mid = SIZE / 2.0;
        double tipU = (bow.back - bend) * scale, tipV = bow.far * (1 - bend * 0.018) * scale, nock = tipU - DRAWS * p;
        int[][] out = new int[SIZE][SIZE];
        for (int side = -1; side <= 1; side += 2)
            line(out, tipU * cos - side * tipV * sin + mid, tipU * sin + side * tipV * cos + mid, nock * cos + mid, nock * sin + mid, STRING);
        if (!empty && arrow != null) over(out, Turned.outline(plot(arrow, angle, HAND, 0, nock, 1e9), arrow.ink));
        over(out, Turned.outline(plot(bow, angle, scale, bend, 0, 1e9), bow.ink));
        return out;
    }

    /** The arrow alone, its middle on the grip. Stuck: the head is in something. */
    static int[][] arrow(Shape arrow, double angle, boolean stuck) {
        double half = arrow.front * HAND / 2;
        return Turned.outline(plot(arrow, angle, HAND, 0, -half, stuck ? arrow.front - HEAD : 1e9), arrow.ink);
    }

    /** From the middle of the arrow to its point, in art pixels. */
    static double halfLength() { return arrow == null ? 8 : arrow.front * HAND / 2; }

    // ── Kept pictures ────────────────────────────────────────────────────────

    private static Shape bow, arrow;
    private static Sprite bowFrom, arrowFrom;
    private static final Sprite[][] BOWS = new Sprite[BACK + 1][DIRECTIONS], ARROWS = new Sprite[2][DIRECTIONS];

    /** False if the pictures are not there. */
    private static boolean ready() {
        Sprite b = ResourceCache.loadImageIfPresent(BOW), a = ResourceCache.loadImageIfPresent(ARROW);
        if (b == null || a == null || b.isHeadless()) return false;
        if (b == bowFrom && a == arrowFrom) return true;
        forget();
        bow = read(b, true);
        arrow = read(a, false);
        bowFrom = b;
        arrowFrom = a;
        return true;
    }

    private static Shape read(Sprite s, boolean grip) {
        int w = s.nativeWidth(), h = s.nativeHeight();
        int[] argb = new int[w * h];
        Sprite.beginPixelBatch();
        try {
            for (int i = 0; i < argb.length; i++) argb[i] = s.getRGB(i % w, i / w);
        } finally {
            Sprite.endPixelBatch();
        }
        return new Shape(argb, w, h, grip);
    }

    /** The pictures were painted anew. */
    static void forget() {
        for (Sprite[][] those : new Sprite[][][] { BOWS, ARROWS }) for (Sprite[] row : those) for (int i = 0; i < row.length; i++) {
            if (row[i] != null) row[i].texture().dispose();
            row[i] = null;
        }
        bowFrom = arrowFrom = null;
    }

    private static final Sprite[] FLYING = new Sprite[4];

    /** The arrow as others shoot it, 32x32, by Entity.DIR_*; null if its picture is not there. These are kept apart: monsters hold on to them. */
    public static Sprite flying(int direction) {
        if (FLYING[direction] == null && ready()) {
            double angle = direction == Entity.DIR_RIGHT ? 0 : direction == Entity.DIR_DOWN ? Math.PI / 2 : direction == Entity.DIR_LEFT ? Math.PI : -Math.PI / 2;
            int[][] whole = arrow(arrow, angle, false), cut = new int[32][32];
            for (int y = 0; y < 32; y++) System.arraycopy(whole[y + SIZE / 2 - 16], SIZE / 2 - 16, cut[y], 0, 32);
            FLYING[direction] = Turned.sprite(cut);
        }
        return FLYING[direction];
    }

    private static int step(double angle) { return Math.floorMod((int) Math.round(angle / (2 * Math.PI) * DIRECTIONS), DIRECTIONS); }

    static Sprite bow(double angle, int look) {
        if (!ready()) return null;
        int i = step(angle);
        if (BOWS[look][i] == null) BOWS[look][i] = Turned.sprite(bow(bow, arrow, 2 * Math.PI * i / DIRECTIONS, look));
        return BOWS[look][i];
    }

    static Sprite arrow(double angle, boolean stuck) {
        if (!ready()) return null;
        int i = step(angle), k = stuck ? 1 : 0;
        if (ARROWS[k][i] == null) ARROWS[k][i] = Turned.sprite(arrow(arrow, 2 * Math.PI * i / DIRECTIONS, stuck));
        return ARROWS[k][i];
    }
}
