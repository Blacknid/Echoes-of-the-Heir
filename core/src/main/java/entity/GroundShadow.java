package entity;

import java.util.IdentityHashMap;
import java.util.Map;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

/**
 * The shadow on the ground below somebody or something: whole art pixels, drawn before everyone.
 * Shadows painted into the sheets are taken out while loading (see util.ResourceCache), so this is the only one.
 */
public final class GroundShadow {

    private static final Color COLOR = new Color(41, 41, 62);
    private static final float STRENGTH = 0.36f;

    /** Where the feet of a picture are, in parts of its size. */
    public record Feet(float middle, float ground, float width) { }
    private static final Map<Sprite, Feet> FEET = new IdentityHashMap<>();

    private static java.util.List<int[]> only;             // {x, y, width, height} on the screen; null = everywhere

    private GroundShadow() { }

    /** The shadow of somebody once more, but only on these pieces of the screen: {x, y, width, height}. */
    public static void again(GdxRenderer g2, Entity e, java.util.List<int[]> pieces) {
        only = pieces;
        try {
            e.drawGroundShadowPass(g2);
        } finally {
            only = null;
            g2.setAlpha(1f);
        }
    }

    private static void fill(GdxRenderer g2, int x, int y, int w, int h) {
        if (only == null) {
            g2.fillRect(x, y, w, h);
            return;
        }
        for (int[] o : only) {
            int x0 = Math.max(x, o[0]), y0 = Math.max(y, o[1]), x1 = Math.min(x + w, o[0] + o[2]), y1 = Math.min(y + h, o[1] + o[3]);
            if (x0 < x1 && y0 < y1) g2.fillRect(x0, y0, x1 - x0, y1 - y0);
        }
    }

    /**
     * A flat block with its corners taken off in one or two steps, around a point on the screen.
     * @param width  in art pixels, px is the size of one
     * @param height how far above the ground the thing is, in art pixels: the higher, the smaller the shadow
     */
    public static void oval(GdxRenderer g2, int x, int y, float width, float height, int px, float alpha) {
        float near = 1f - Math.min(0.55f, Math.max(0f, height) / 60f);
        int half = Math.max(1, Math.round(width * near / 2f)), rows = Math.max(1, Math.round(half <= 10 ? half * 0.64f : 6.4f + (half - 10) * 0.3f)); // wide ones stay flat
        int steps = half > 14 ? 3 : rows >= 5 ? 2 : rows >= 3 ? 1 : 0, top = y - rows / 2 * px;
        g2.setAlpha(STRENGTH * alpha * (0.5f + near / 2f));
        g2.setColor(COLOR);
        for (int r = 0; r < rows; r++) {
            int in = Math.max(0, steps - Math.min(r, rows - 1 - r)), w = half - (steps == 3 ? in * (in + 1) / 2 : in);
            if (w > 0) fill(g2, x - w * px, top + r * px, 2 * w * px, px);
        }
        g2.setAlpha(1f);
    }

    /** Of something thin that stands: it falls to the side and gets thinner. */
    static void streak(GdxRenderer g2, int x, int y, int length, int px) {
        g2.setAlpha(STRENGTH);
        g2.setColor(COLOR);
        for (int i = -4; i < length; i++) {
            int tall = i < 5 ? 3 : i < 9 ? 2 : 1;
            fill(g2, x + i * px, y - Math.max(0, i) / 3 * px - (tall - 2) * px, px, tall * px);
        }
        g2.setAlpha(1f);
    }

    /** For things with a flat bottom: a strip that looks out a little on every side. x, y is its lower left corner. */
    public static void box(GdxRenderer g2, int x, int y, int w, int px) {
        g2.setAlpha(STRENGTH);
        g2.setColor(COLOR);
        fill(g2, x - px, y - 5 * px, w + 2 * px, 6 * px);
        fill(g2, x, y + px, w, px);
        g2.setAlpha(1f);
    }

    /** Of somebody who climbs: it stays at the foot, and the higher they are, the smaller and weaker it gets. x, y is where it would be if they stood here. */
    static void below(GdxRenderer g2, int x, int y, float width, int[] height, int px, float alpha) {
        float up = height == null ? 0f : height[1] / 100f;
        oval(g2, x, y + (height == null ? 0 : height[0] / px * px), Math.max(4f, width * (1f - 0.65f * up)), 0f, px, alpha * (1f - 0.25f * up));
    }

    /** Of a row that goes on in the next tile: just as wide, so that two do not lie over each other. */
    public static void strip(GdxRenderer g2, int x, int y, int w, int px) {
        g2.setAlpha(STRENGTH * 0.7f);
        g2.setColor(COLOR);
        fill(g2, x, y - px, w, 4 * px);
        g2.setAlpha(1f);
    }

    /** Of leaves that hang near the ground, as {column, row, columns, 1 for the dark middle}. Only its rim moves {@code aside}. */
    public static void under(GdxRenderer g2, java.util.List<int[]> parts, int x, int y, int dot, int aside) {
        g2.setColor(COLOR);
        for (int[] p : parts) {
            g2.setAlpha(STRENGTH * (p[3] == 1 ? 1f : 0.6f));
            fill(g2, x + p[0] * dot + (p[3] == 1 ? 0 : aside), y + p[1] * dot, p[2] * dot, dot);
        }
        g2.setAlpha(1f);
    }

    /** For something small that lies there: below what one sees of its picture. x, y is its upper left corner. */
    static void lying(GdxRenderer g2, Sprite s, int x, int y, int size) {
        Feet f = feet(s, 1f);
        int px = 2;
        if (f.width() > 0f) oval(g2, x + Math.round(f.middle() * size / px) * px, y + Math.round(f.ground() * size / px) * px - px, f.width() * size / px * 0.72f, 0, px, 0.9f);
    }

    static void forget() { FEET.clear(); GroundItem.forget(); Critter.forget(); Bird.forget(); BowArt.forget(); }

    /** Look where in a picture somebody stands. */
    static Feet feet(Sprite s) { return feet(s, 0.4f); }

    /** @param part how much of the height, from below, counts as feet */
    static Feet feet(Sprite s, float part) {
        Feet known = FEET.get(s);
        if (known != null) return known;
        int w = s.nativeWidth(), h = s.nativeHeight(), left = w, right = -1, bottom = -1;
        Sprite.beginPixelBatch();
        try {
            for (int y = h - 1; y >= 0 && (bottom < 0 || y > bottom - h * part); y--) {
                for (int x = 0; x < w; x++) {
                    if ((s.getRGB(x, y) >>> 24) < 128) continue;
                    if (bottom < 0) bottom = y;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
        } finally {
            Sprite.endPixelBatch();
        }
        Feet f = bottom < 0 ? new Feet(0.5f, 1f, 0f) : new Feet((left + right + 1) / 2f / w, (bottom + 1f) / h, (right + 1f - left) / w);
        FEET.put(s, f);
        return f;
    }
}
