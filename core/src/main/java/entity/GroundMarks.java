package entity;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

import java.util.HashMap;
import java.util.Map;

/**
 * Marks on the ground that show where a big attack is going to land. Everything is made of whole art
 * pixels, and drawn exactly as large as the attack reaches. Radii are in art pixels, px is the size of one.
 */
public final class GroundMarks {

    private static final Map<Integer, Sprite> DISCS = new HashMap<>();

    private GroundMarks() { }

    /** A dotted area with a solid edge, and a second edge that runs outwards: when they meet, it lands. */
    public static void area(GdxRenderer g2, int x, int y, int radius, float grown, int px, Color color) {
        Sprite disc = DISCS.computeIfAbsent(radius, GroundMarks::disc);
        int size = (2 * radius + 1) * px;
        g2.setAlpha(1f);
        g2.drawImageTinted(disc, x - radius * px, y - radius * px, size, size, color, 1f);
        ring(g2, x, y, Math.round(radius * Math.min(1f, grown)), 2, 0, px, color);
    }

    /** The same for a blow straight ahead: x, y is its upper left corner, w and h are in art pixels. From the side {@code from} on it fills up: Entity.DIR_... */
    public static void strip(GdxRenderer g2, int x, int y, int w, int h, float grown, int from, int px, Color color) {
        g2.setAlpha(1f);
        g2.setColor(color);
        for (int row = 2; row < h - 1; row += 2) for (int col = 2 + row / 2 % 2 * 2; col < w - 1; col += 4) g2.fillRect(x + col * px, y + row * px, px, px);
        g2.fillRect(x + px, y, (w - 2) * px, px);
        g2.fillRect(x + px, y + (h - 1) * px, (w - 2) * px, px);
        g2.fillRect(x, y + px, px, (h - 2) * px);
        g2.fillRect(x + (w - 1) * px, y + px, px, (h - 2) * px);
        float part = Math.min(1f, grown);
        if (from == Entity.DIR_UP || from == Entity.DIR_DOWN) g2.fillRect(x + px, y + Math.round((h - 2) * (from == Entity.DIR_UP ? part : 1f - part)) * px, (w - 2) * px, 2 * px);
        else g2.fillRect(x + Math.round((w - 2) * (from == Entity.DIR_LEFT ? part : 1f - part)) * px, y + px, 2 * px, (h - 2) * px);
    }

    /** A ring of pixels. With gap n, only every n-th one is there. */
    public static void ring(GdxRenderer g2, int x, int y, int radius, int thick, int gap, int px, Color color) {
        g2.setAlpha(1f);
        g2.setColor(color);
        for (int t = 0; t < thick; t++) {
            int r = radius - t;
            if (r < 1) break;
            // One pixel per column on the flat parts and one per row on the steep ones: no holes, no doubles.
            int diagonal = (int) Math.round(r * Math.sqrt(0.5));
            for (int a = 0; a <= diagonal; a++) {
                if (gap > 1 && a % gap != t % gap) continue;
                int b = (int) Math.round(Math.sqrt(r * r - a * a));
                for (int s = 0; s < (a == 0 ? 1 : 2); s++) {
                    int u = s == 0 ? a : -a;
                    g2.fillRect(x + u * px, y + b * px, px, px);
                    g2.fillRect(x + u * px, y - b * px, px, px);
                    g2.fillRect(x + b * px, y + u * px, px, px);
                    g2.fillRect(x - b * px, y + u * px, px, px);
                }
            }
        }
    }

    /** White, to be tinted: the edge is solid, the inside a loose pattern that the ground shows through. */
    private static Sprite disc(int radius) {
        int size = 2 * radius + 1;
        Pixmap out = new Pixmap(size, size, Pixmap.Format.RGBA8888);
        out.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double d = Math.hypot(x - radius, y - radius);
                boolean edge = d <= radius + 0.5 && d > radius - 1.5;
                boolean dot = d <= radius - 3 && (x + y) % 4 == 0 && (x - y & 3) == 0;
                boolean near = d <= radius - 3 && d > radius - 12 && (x + y) % 2 == 0 && x % 2 == 0;
                if (edge || dot || near) out.drawPixel(x, y, 0xFFFFFFFF);
            }
        }
        Sprite s = new Sprite(new Texture(out));
        out.dispose();
        return s;
    }

    /** A root that breaks out of the ground, its foot at x, y. grown runs from 0 to 1. */
    static void root(GdxRenderer g2, int x, int y, int height, float grown, int px, Color dark, Color bark, Color light, Color tip) {
        int h = Math.round(height * grown);
        g2.setAlpha(1f);
        for (int i = 0; i < h; i++) {
            int up = height - h + i;                               // it is pushed up: the tip comes first
            int half = Math.max(0, Math.round(6 * (1 - (float) Math.pow(up / (float) height, 1.6))));
            int row = y - i * px, from = x + ((int) Math.round(Math.sin(up * 0.22) * 2) - half) * px;
            boolean end = h - i <= 7;
            g2.setColor(dark);
            g2.fillRect(from - px, row, (2 * half + 3) * px, px);
            g2.setColor(end ? tip : bark);
            g2.fillRect(from, row, (2 * half + 1) * px, px);
            if (end || half < 2) continue;
            g2.setColor(light);
            g2.fillRect(from + px, row, px, px);
            if (up % 6 < 2) g2.fillRect(from + (half + 1) * px, row, 2 * px, px);
        }
        g2.setColor(dark);                                         // earth thrown up around the foot
        for (int i = -9; i <= 9; i++) g2.fillRect(x + i * px, y + (Math.abs(i) < 6 ? 1 : 0) * px, px, (Math.abs(i) < 5 ? 3 : 2) * px);
    }
}
