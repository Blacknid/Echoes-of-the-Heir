package environment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import map.CliffShape;
import map.Cliffs;
import map.Cliffs.Cliff;

/** What the cliffs of the Cliffs tool throw on the ground at their foot, in whole art pixels: the higher, the longer. */
public final class CliffShadow {

    private static final Color COLOR = new Color(41, 41, 62);
    private static final float STRONG = 0.3f, WEAK = 0.14f;
    private static final int ART = 16; // art pixels of a tile

    private final GamePanel gp;
    private Cliffs of;
    private final List<int[]> strips = new ArrayList<>(); // x, y, width, height in art pixels, 1 = the soft end
    private final Map<Integer, int[]> bottoms = new HashMap<>(); // of a tile: where each of its columns ends

    public CliffShadow(GamePanel gp) { this.gp = gp; }

    public void draw(GdxRenderer g2) {
        if (gp.cliffs == null) return;
        if (of != gp.cliffs) build();
        int px = gp.tileSize / ART, left = gp.viewLeft(), top = gp.viewTop(), w = gp.screenWidth, h = gp.screenHeight;
        for (int soft = 0; soft < 2; soft++) {
            boolean any = false;
            for (int[] s : strips) {
                int x = s[0] * px - left, y = s[1] * px - top;
                if (s[4] != soft || x > w || y > h || x + s[2] * px < 0 || y + s[3] * px < 0) continue;
                if (!any) {
                    g2.setAlpha(soft == 0 ? STRONG : WEAK);
                    g2.setColor(COLOR);
                    any = true;
                }
                g2.fillRect(x, y, s[2] * px, s[3] * px);
            }
        }
        g2.setAlpha(1f);
    }

    private void build() {
        if (of == null || gp.cliffs.isEmpty()) bottoms.clear(); // perhaps another map with other tiles
        of = gp.cliffs;
        strips.clear();
        int layer = gp.tileM.layerNames.lastIndexOf(Cliffs.OVER);
        if (layer < 0) return;
        Sprite.beginPixelBatch();
        try {
            for (Cliff c : of.all) if (c.shadow() && !c.kind().shaded() && of.shape(c).height > 0) below(c, layer);
        } finally {
            Sprite.endPixelBatch();
        }
    }

    private void below(Cliff c, int layer) {
        CliffShape s = of.shape(c);
        int ground = of.ground(c), length = Math.min(13, 4 + 2 * s.height);
        int[] a = s.area();
        for (int row = a[1]; row < a[3]; row++) {
            int[] strong = null, weak = null;
            for (int col = a[0]; col < a[2]; col++) {
                if (s.face(col, row) != s.height || of.under(col, row) != c || of.isStair(col, row)) continue;
                int[] ends = bottom(gp.tileM.getRawGid(layer, col, row));
                if (ends == null) continue;
                int room = 0; // tiles below that the shadow may fall on
                while (room < 2 && row + room + 1 < of.rows && falls(col, row + room + 1, ground)) room++;
                for (int x = 0; x < ART; x++) {
                    if (ends[x] == 0) continue;
                    int from = row * ART + ends[x] - 2, to = Math.min(from + length, (row + 1 + room) * ART), soft = Math.min(to, Math.max(from, from + length - 3));
                    strong = add(strong, col * ART + x, from, soft - from, 0);
                    weak = add(weak, col * ART + x, soft, to - soft, 1);
                }
            }
        }
    }

    private boolean falls(int col, int row, int ground) {
        Cliff on = of.under(col, row);
        return on == null || on.id() == ground && of.shape(on).isTop(col, row);
    }

    /** One column more: to the last strip if it goes on there. */
    private int[] add(int[] last, int x, int y, int h, int soft) {
        if (h <= 0) return last;
        if (last != null && last[0] + last[2] == x && last[1] == y && last[3] == h) {
            last[2]++;
            return last;
        }
        int[] s = { x, y, 1, h, soft };
        strips.add(s);
        return s;
    }

    private int[] bottom(long raw) {
        tile.Tile t = gp.tileM.getTileByGID((int) raw);
        if (t == null || t.image == null) return null;
        return bottoms.computeIfAbsent((int) raw, k -> {
            int[] out = new int[ART];
            int w = t.image.nativeWidth(), h = t.image.nativeHeight();
            for (int x = 0; x < ART; x++) for (int y = ART - 1; y >= 0 && out[x] == 0; y--) if ((t.image.getRGB(x * w / ART, y * h / ART) >>> 24) > 128) out[x] = y + 1;
            return out;
        });
    }
}
