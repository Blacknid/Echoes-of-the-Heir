package environment;

import java.util.ArrayList;
import java.util.List;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import map.CliffShape;
import map.Cliffs;
import map.Cliffs.Cliff;

/** The tops of the hills of the Cliffs tool are nearer to the sky: a little lighter with every tile of height, in whole art pixels. */
public final class HillLight {

    private static final Color COLOR = new Color(255, 250, 214);
    private static final float EACH = 0.035f, MOST = 0.14f; // for a tile of height; and never more than this
    private static final int ART = 16;                      // art pixels of a tile

    private final GamePanel gp;
    private Cliffs of;
    private final List<int[]> strips = new ArrayList<>();   // x, y, width, height in art pixels, tiles of height

    private final java.util.Map<Integer, List<int[]>> rims = new java.util.HashMap<>(); // those of each cell at the rim

    public HillLight(GamePanel gp) { this.gp = gp; }

    public void draw(GdxRenderer g2) {
        if (gp.cliffs == null) return;
        if (of != gp.cliffs) build();
        if (strips.isEmpty()) return;
        int px = gp.tileSize / ART, left = gp.viewLeft(), top = gp.viewTop(), w = gp.screenWidth, h = gp.screenHeight, last = 0;
        g2.setColor(COLOR);
        for (int[] s : strips) {
            int x = s[0] * px - left, y = s[1] * px - top;
            if (x > w || y > h || x + s[2] * px < 0 || y + s[3] * px < 0) continue;
            if (s[4] != last) g2.setAlpha(Math.min(MOST, EACH * (last = s[4])));
            g2.fillRect(x, y, s[2] * px, s[3] * px);
        }
        g2.setAlpha(1f);
    }

    /** Those of its strips that lie on this piece of a rim, for {@link #draw(GdxRenderer, List)}. */
    void add(List<int[]> to, int col, int row, int y, int from, int until) {
        if (gp.cliffs == null || of != gp.cliffs) return;
        for (int[] s : rims.getOrDefault(row * of.cols + col, List.of())) {
            int a = Math.max(from, s[0] - col * ART), b = Math.min(until, s[0] + s[2] - col * ART);
            if (s[1] == row * ART + y && a < b) to.add(new int[] { col * ART + a, s[1], b - a, 1, s[4] });
        }
    }

    void draw(GdxRenderer g2, List<int[]> those) {
        if (those.isEmpty()) return;
        int px = gp.tileSize / ART;
        g2.setColor(COLOR);
        for (int[] s : those) {
            g2.setAlpha(Math.min(MOST, EACH * s[4]));
            g2.fillRect(s[0] * px - gp.viewLeft(), s[1] * px - gp.viewTop(), s[2] * px, px);
        }
        g2.setAlpha(1f);
    }

    private void build() {
        of = gp.cliffs;
        strips.clear();
        rims.clear();
        int layer = gp.tileM.layerNames.lastIndexOf(Cliffs.OVER);
        if (layer < 0) return;
        Sprite.beginPixelBatch();
        try {
            for (Cliff c : of.all) if (!c.room()) top(c, layer);
        } finally {
            Sprite.endPixelBatch();
        }
    }

    private void top(Cliff c, int layer) {
        CliffShape s = of.shape(c);
        int high = of.total(c), a[] = s.area();
        if (high <= 0) return;
        for (int row = a[1]; row < a[3]; row++) {
            int[] whole = null;
            for (int col = a[0]; col < a[2]; col++) {
                if (!s.isTop(col, row) || of.under(col, row) != c) {
                    whole = null;
                } else if (s.isInside(col, row)) {
                    if (whole == null) strips.add(whole = new int[] { col * ART, row * ART, 0, ART, high });
                    whole[2] += ART;
                } else {
                    whole = null;
                    rim(gp.tileM.getTileByGID((int) gp.tileM.getRawGid(layer, col, row)), col, row, s.isTop(col, row + 1) ? ART : ART - 6, high, s.face(col - 1, row) > 0, s.face(col + 1, row) > 0);
                }
            }
        }
    }

    private static boolean isGreen(int argb) { return (argb >>> 24) > 128 && (argb >> 8 & 255) > (argb >> 16 & 255); }

    /** Only where its tile is not empty. */
    private void rim(tile.Tile t, int col, int row, int rows, int high, boolean besideLeft, boolean besideRight) {
        if (t == null || t.image == null) return;
        int w = t.image.nativeWidth(), h = t.image.nativeHeight();
        for (int y = 0; y < rows; y++) {
            int[] open = null;
            int x0 = 0, x1 = ART;                       // not the rock that stands beside it
            if (besideLeft) while (x0 < ART && !isGreen(t.image.getRGB(x0 * w / ART, y * h / ART))) x0++;
            if (besideRight) while (x1 > x0 && !isGreen(t.image.getRGB((x1 - 1) * w / ART, y * h / ART))) x1--;
            for (int x = x0; x < x1; x++) {
                if (t.image.getRGB(x * w / ART, y * h / ART) >>> 24 <= 128) {
                    open = null;
                    continue;
                }
                if (open == null) {
                    strips.add(open = new int[] { col * ART + x, row * ART + y, 0, 1, high });
                    rims.computeIfAbsent(row * of.cols + col, k -> new ArrayList<>()).add(open);
                }
                open[2]++;
            }
        }
    }
}
