package ui;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/** What covers the picture between two maps, all of it in whole art pixels. See {@link map.Passage}. */
public final class PaintWipe {

    private static final Color DARK = new Color(12, 10, 16), DAY = new Color(255, 246, 214);
    private static final Color[] PLAIN = { new Color(30, 28, 40), new Color(38, 35, 50), new Color(46, 42, 58), new Color(34, 31, 44) };
    private static final int LANES = 7;
    private static final int[] ORDER = { 2, 5, 0, 3, 6, 1, 4 }; // which stroke comes when

    private final GamePanel gp;
    private Color[][] paint = {};                                 // per stroke: its colour, a darker and a lighter one
    private static JsonValue data;

    public PaintWipe(GamePanel gp) { this.gp = gp; }

    private int px() { return Math.max(1, (int) Math.round(gp.scale)) * 2; } // the world's art has 4 screen pixels in one of its own

    private static Color hex(String s) { return new Color(Integer.parseInt(s.substring(1), 16)); }

    private static Color mix(Color a, Color b, float k) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * k), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * k), Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * k));
    }

    /** The paint has the colours of the place it leads to, see res/data/landscapes.json. */
    public void colours(String map, String ambience) {
        List<Color> found = new ArrayList<>();
        try {
            if (data == null) try (InputStream in = util.ResourceCache.openClasspathStream("/res/data/landscapes.json")) { data = new JsonReader().parse(in); }
            JsonValue place = data.get("places").get(data.get("maps").getString(map, ambience == null ? "" : ambience.split(",")[0].trim()));
            if (place != null) {
                if (place.has("water")) for (JsonValue c = place.get("water").get("colors").child; c != null; c = c.next) found.add(hex(c.asString()));
                for (JsonValue c = place.get("ground").child; c != null; c = c.next) found.add(hex(c.asString()));
                for (JsonValue h = place.get("hills").child; h != null; h = h.next) found.add(hex(h.getString("color")));
            }
        } catch (Exception e) {
            System.out.println("[PaintWipe] " + e);
        }
        if (found.isEmpty()) found.addAll(List.of(PLAIN));
        Color all = found.get(0);
        for (int i = 1; i < found.size(); i++) all = mix(all, found.get(i), 1f / (i + 1));
        paint = new Color[LANES][];
        for (int i = 0; i < LANES; i++) {
            Color c = found.get(i * 2 % found.size());
            if (i * 2 >= found.size() && found.size() % 2 == 0) c = found.get((i * 2 + 1) % found.size());
            c = mix(c, all, 0.3f);
            paint[i] = new Color[] { c, mix(c, Color.BLACK, 0.13f), mix(c, Color.WHITE, 0.1f) };
        }
    }

    private static int hash(int i, int salt) {
        int h = i * 374761393 + salt * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return (h ^ h >>> 16) & 0x7fffffff;
    }

    /**
     * Wide strokes one after the other, the way the Heir walks.
     * @param k how much is covered, 0..1; @param comes else it goes, in the same direction
     */
    public void strokes(GdxRenderer g2, int dir, float k, boolean comes) {
        if (k <= 0f || paint.length == 0) return;
        int px = px();
        boolean flat = dir == Entity.DIR_LEFT || dir == Entity.DIR_RIGHT, back = dir == Entity.DIR_LEFT || dir == Entity.DIR_UP;
        int length = (flat ? gp.screenWidth : gp.screenHeight) / px + 1, wide = (flat ? gp.screenHeight : gp.screenWidth) / px + 1;
        float done = comes ? k : 1f - k;
        for (int n = 0; n < LANES; n++) {                                // the later ones lie over those before
            int lane = 0;
            while (ORDER[lane] != n) lane++;
            float late = n / (float) LANES * 0.5f, own = Math.max(0f, Math.min(1f, (done - late) / 0.5f));
            own = 1f - (1f - own) * (1f - own);
            if (comes && own <= 0f) continue;
            int from = lane * wide / LANES - OVER, size = wide / LANES + 1 + 2 * OVER;
            Color[] c = paint[lane];
            for (int hair = 0; hair < size; hair++) {
                float side = hair / (size - 1f) * 2f - 1f;               // the ends are round, and every hair of the brush ends elsewhere
                int rough = hash(hair / 2, lane) % 9 + hash(hair, lane + 7) % 5 + Math.round(side * side * 16);
                int end = Math.round(own * (length + 46)) - rough, edge = Math.min(hair, size - 1 - hair);
                for (int seg = 0; seg * SEGMENT < length; seg++) {
                    int a = seg * SEGMENT, b = Math.min(length, a + SEGMENT), row = from + hair + (int) Math.round(2.6 * Math.sin(seg * 0.42 + lane * 1.9));
                    if (row < 0 || row >= wide) continue;
                    if (edge < 4 && hash(hair + seg * 31, lane + 50) % 4 >= edge) { // it frays at its sides
                        int cut = hash(hair + seg * 17, lane + 60) % SEGMENT;
                        if (hair < size / 2) b = a + cut; else a += cut;
                    }
                    int streak = hash(hair / 2, lane + 21 + (seg + hash(hair / 2, lane + 80) % 6) / 6);
                    g2.setColor(streak % 6 == 0 ? c[1] : streak % 8 == 1 ? c[2] : c[0]);
                    if (comes) {
                        bar(g2, px, flat, back, length, row, a, Math.min(b, end));
                        if (end >= a && end < a + SEGMENT) drops(g2, px, flat, back, length, row, hair, end + 1, 1);
                    } else {
                        bar(g2, px, flat, back, length, row, own <= 0f ? a : Math.max(a, end), b);
                        if (own > 0f && end >= a && end < a + SEGMENT) drops(g2, px, flat, back, length, row, hair, end - 1, -1);
                    }
                }
            }
        }
    }

    private static final int OVER = 6, SEGMENT = 20;

    /** Where the brush was nearly dry. */
    private static void drops(GdxRenderer g2, int px, boolean flat, boolean back, int length, int row, int hair, int at, int way) {
        for (int d = 0; d < 3; d++) {
            int gap = 1 + hash(hair, 30 + d) % 4, dash = hash(hair, 40 + d) % (7 - 2 * d), a = at + way * gap, b = a + way * dash;
            bar(g2, px, flat, back, length, row, Math.min(a, b), Math.max(a, b));
            at = b;
        }
    }

    private static void bar(GdxRenderer g2, int px, boolean flat, boolean back, int length, int row, int a, int b) {
        a = Math.max(0, a);
        b = Math.min(length, b);
        if (b <= a) return;
        int at = back ? length - b : a;
        if (flat) g2.fillRect(at * px, row * px, (b - a) * px, px);
        else g2.fillRect(row * px, at * px, px, (b - a) * px);
    }

    /** All but a circle around this spot is dark. @param k 1: the circle is gone */
    public void circle(GdxRenderer g2, int x, int y, float k) {
        if (k <= 0f) return;
        float far = (float) Math.hypot(Math.max(x, gp.screenWidth - x), Math.max(y, gp.screenHeight - y));
        float r = far * (1f - k) * (1f - k * 0.35f);
        ring(g2, x, y, r + 5 * px(), DARK, 0.45f);
        ring(g2, x, y, r, DARK, 1f);
    }

    /** Darker from the outside in, or lighter: in four steps, as eyes get used to it. */
    public void depth(GdxRenderer g2, int x, int y, float k, boolean day) {
        if (k <= 0f) return;
        float far = (float) Math.hypot(Math.max(x, gp.screenWidth - x), Math.max(y, gp.screenHeight - y));
        Color c = day ? DAY : DARK;
        for (int i = 0; i < 4; i++) {
            float own = Math.max(0f, Math.min(1f, k * 1.6f - i * 0.2f));
            if (own > 0f) ring(g2, x, y, own >= 1f ? 0f : far * (1f - own), c, i == 3 ? 1f : 0.42f);
        }
    }

    private void ring(GdxRenderer g2, int x, int y, float r, Color c, float alpha) {
        int px = px(), w = gp.screenWidth, h = gp.screenHeight;
        g2.setColor(c);
        g2.setAlpha(alpha);
        if (r < px) g2.fillRect(0, 0, w, h);
        else {
            int cx = Math.floorDiv(x, px), cy = Math.floorDiv(y, px), top = Math.max(0, cy - (int) (r / px)), bottom = Math.min(h / px + 1, cy + (int) (r / px) + 1);
            if (top > 0) g2.fillRect(0, 0, w, top * px);
            for (int row = top; row < bottom; row++) {
                double dy = (row + 0.5 - cy) * px, half = Math.sqrt(Math.max(0, r * r - dy * dy));
                int left = Math.max(0, (cx - (int) Math.round(half / px)) * px), right = Math.min(w, (cx + (int) Math.round(half / px)) * px);
                if (left > 0) g2.fillRect(0, row * px, left, px);
                if (right < w) g2.fillRect(right, row * px, w - right, px);
            }
            if (bottom * px < h) g2.fillRect(0, bottom * px, w, h - bottom * px);
        }
        g2.setAlpha(1f);
    }

    /** An open door: dark, with a light from inside. x is its middle, foot its lower edge. */
    public void doorway(GdxRenderer g2, int x, int foot, float open) {
        int px = Math.max(1, (int) Math.round(gp.scale)), high = 52, half = Math.max(1, Math.round(16 * open));
        x = Math.floorDiv(x, px) * px;
        foot = Math.floorDiv(foot, px) * px;
        g2.setColor(DARK);
        for (int row = 0; row < high; row += 2) {                       // round at the top
            int up = Math.max(0, row - (high - 16)), wide = Math.min(half, (int) Math.round(16 * Math.sqrt(1 - up * up / 260.0)) / 2 * 2);
            g2.fillRect(x - wide * px, foot - (row + 2) * px, 2 * wide * px, 2 * px);
        }
    }
}
