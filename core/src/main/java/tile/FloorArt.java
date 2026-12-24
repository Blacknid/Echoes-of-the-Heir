package tile;

import java.util.Random;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Sprite;
import main.GamePanel;

/**
 * How a cracked floor looks: old slabs in the ground, or the ground itself, with cracks in it, and the pit where it is gone.
 * Whole art pixels, 16 to a tile, one picture for the whole box; painted anew when some tile of it changes.
 */
final class FloorArt {

    private static final int ART = CrackArt.ART;
    static final int OPEN = -1;

    /** For each of SecretArt.PLACES: six tones of its stone, three of its earth, three of what grows there. */
    private static final int[][] STONE = {
        { 0x43302e, 0x6a4c45, 0x856254, 0xa98467, 0xc9a879, 0xe2c58a }, { 0x261919, 0x3d2c2d, 0x543f3f, 0x745d55, 0x917466, 0xb1957c },
        { 0x41281d, 0x6e4d3d, 0x8d6b4e, 0xa98860, 0xbfa06b, 0xd7be75 }, { 0x16151f, 0x2b2a3a, 0x3b3b50, 0x4f4e68, 0x67668a, 0x8d8bb0 },
        { 0x191c24, 0x2d343c, 0x434d53, 0x5b6768, 0x78847e, 0x98a295 } };
    private static final int[][] EARTH = { { 0x4a2a24, 0x7a4632, 0x9c6240 }, { 0x2a1e1c, 0x463430, 0x5e483e }, { 0x3a2018, 0x5e3826, 0x7c4e32 }, { 0x1c1a28, 0x302e42, 0x454460 }, { 0x23272f, 0x465055, 0x74695e } };
    private static final int[][] PLANT = { { 0x2c5a34, 0x4d843b, 0x73a84a }, { 0x516a30, 0x7d9343, 0xbdbe6e }, { 0x226845, 0x318945, 0x41a247 }, null, { 0x2f5b37, 0x578642, 0x93c04c } };
    private static final int DARK = 0x140d12;

    private final int place, cols, rows, w, h;
    private final int[][] base;                                   // 0xAARRGGBB; 0 = nothing of it there
    private final boolean slabs;
    private final int[][][] stages = new int[CrackArt.STAGES][][];
    private final int seed;
    private String shown = "";
    private Texture texture;
    private Sprite picture;

    /** @param each every tile cracks by itself */
    FloorArt(GamePanel gp, String style, int col, int row, int cols, int rows, boolean slabs, boolean each) {
        this.cols = cols;
        this.rows = rows;
        this.slabs = slabs;
        String folder = SecretArt.folder(gp, style);
        int at = 0;
        for (int i = 0; i < SecretArt.PLACES.size(); i++) if (folder.endsWith("/" + SecretArt.PLACES.get(i) + "/")) at = i;
        place = at;
        w = cols * ART;
        h = rows * ART;
        seed = col * 31 + row * 17 + cols * 5 + rows;
        base = slabs ? slabs(new Random(seed * 131L + 7)) : read(gp, col, row);
        int[][] opens = new int[h][w];
        Random r = new Random(seed * 7919L + 3);
        if (!each) opens = CrackArt.cracks(w, h, 0, h - 1, false, r);
        else for (int c = 0; c < cols; c++) for (int y = 0; y < rows; y++) {
            int[][] one = CrackArt.cracks(ART, ART, 0, ART - 1, false, r);
            for (int k = 0; k < ART; k++) System.arraycopy(one[k], 0, opens[y * ART + k], c * ART, ART);
        }
        for (int s = 0; s < stages.length; s++) CrackArt.shade(base, opens, s, stages[s] = new int[h][w]);
    }

    // ── The floor while it holds ─────────────────────────────────────────────

    /** Rows of uneven stones; the ones at the rim have lost their corners. */
    private int[][] slabs(Random r) {
        int[] s = STONE[place];
        int[][] out = new int[h][w];
        for (int y = 1; y < h - 1; ) {
            int high = h - 1 - y < 14 ? h - 1 - y < 10 ? h - 1 - y : (h - 1 - y) / 2 : 6 + r.nextInt(5);
            for (int x = 1; x < w - 1; ) {
                int wide = w - 1 - x < 15 ? w - 1 - x < 10 ? w - 1 - x : (w - 1 - x) / 2 : 6 + r.nextInt(9);
                int x0 = x + (x == 1 ? r.nextInt(2) : 0), y0 = y + (y == 1 ? r.nextInt(2) : 0);        // the rim is not straight
                int x1 = x + wide - (x + wide >= w - 1 ? r.nextInt(2) : 0), y1 = y + high - (y + high >= h - 1 ? r.nextInt(2) : 0);
                stone(out, s, x0, y0, x1 - x0, y1 - y0, r);
                x += wide;
            }
            y += high;
        }
        int[] p = PLANT[place];
        if (p == null) return out;
        for (int i = 0; i < (cols + rows) * 3; i++) {              // grass from around it, and moss in the joints
            boolean side = i % 3 == 2;
            int x = side ? r.nextBoolean() ? 0 : w - 1 : r.nextInt(w), y = side ? 2 + r.nextInt(h - 3) : i % 3 == 0 ? h - 1 : 1, tall = 1 + r.nextInt(2);
            for (int k = 0; k <= tall; k++) if (y - k >= 0) out[y - k][x] = full(p[Math.min(2, k)]);
            if (x + 1 < w) out[y][x + 1] = full(p[0]);
        }
        return out;
    }

    private void stone(int[][] out, int[] s, int x0, int y0, int wide, int high, Random r) {
        int tone = r.nextInt(5) == 0 ? 2 : 3;
        for (int y = 0; y < high; y++) for (int x = 0; x < wide; x++) {
            int px = x0 + x, py = y0 + y;
            boolean joint = x == wide - 1 || y == high - 1;
            boolean corner = (x == 0 || x == wide - 2) && (y == 0 || y == high - 2);
            boolean edge = px <= 1 || py <= 1 || px >= w - 3 || py >= h - 3;
            if (edge && (x == 0 || x == wide - 1) && (y == 0 || y == high - 1)) continue;
            int k = joint || corner ? 0 : y == 0 ? tone + (x < wide * 2 / 3 ? 2 : 1) : x == 0 ? tone + 1 : y == high - 2 || x == wide - 2 ? tone - 1 : r.nextInt(9) == 0 ? tone + 1 : r.nextInt(9) == 0 ? tone - 1 : tone;
            out[py][px] = full(s[k]);
        }
    }

    /** What the map has there. */
    private int[][] read(GamePanel gp, int col, int row) {
        int[][] out = new int[h][w];
        Sprite.beginPixelBatch();
        try {
            for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
                if (col + c < 0 || row + r < 0 || col + c >= gp.tileM.currentMapCols || row + r >= gp.tileM.currentMapRows) continue;
                Tile t = gp.tileM.getTileByGID(gp.tileM.mapLayers.get(l)[col + c][row + r]);
                if (t == null || t.image == null || t.image.isHeadless() || t.image.nativeWidth() != t.image.nativeHeight()) continue;
                long raw = gp.tileM.getRawGid(l, col + c, row + r);
                int size = t.image.nativeWidth();
                for (int y = 0; y < ART; y++) for (int x = 0; x < ART; x++) {
                    int sx = (raw & TileManager.GID_FLIP_H) != 0 ? ART - 1 - x : x, sy = (raw & TileManager.GID_FLIP_V) != 0 ? ART - 1 - y : y;
                    if ((raw & TileManager.GID_FLIP_D) != 0) {
                        int was = sx;
                        sx = sy;
                        sy = was;
                    }
                    int p = t.image.getRGB(sx * size / ART, sy * size / ART);
                    if ((p >>> 24) >= 200) out[r * ART + y][c * ART + x] = full(p);
                }
            }
        } finally {
            Sprite.endPixelBatch();
        }
        return out;
    }

    /** Whether the ground there is stone, not something that grows, earth or sand. */
    static boolean isStone(GamePanel gp, String style) { return SecretArt.folder(gp, style).endsWith("/cave/"); }

    // ── The picture ──────────────────────────────────────────────────────────

    /** @param stage of each tile, column by column: how far it has cracked, or OPEN */
    Sprite picture(int[][] stage) {
        String key = java.util.Arrays.deepToString(stage);
        if (key.equals(shown) && picture != null) return picture;
        shown = key;
        if (texture != null) {
            texture.dispose();
            texture.getTextureData().consumePixmap().dispose();
        }
        int[][] all = colours(stage);
        Pixmap pm = new Pixmap(w, h, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) pm.drawPixel(x, y, all[y][x] << 8 | all[y][x] >>> 24);
        texture = gfx.GdxTextureUtil.managedFromPixmap(pm);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        return picture = new Sprite(texture);
    }

    int[][] colours(int[][] stage) {
        int[][] out = new int[h][w];
        boolean[][] pit = new boolean[h][w];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) pit[y][x] = isPit(stage, x, y);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (pit[y][x]) {
                out[y][x] = depth(pit, x, y);
                continue;
            }
            int s = stage[x / ART][y / ART];
            boolean above = y + 1 < h && pit[y + 1][x], beside = x > 0 && pit[y][x - 1] || x + 1 < w && pit[y][x + 1], below = y > 0 && pit[y - 1][x];
            if (above || beside || below) {                        // the broken edge
                if (base[y][x] != 0) out[y][x] = CrackArt.times(base[y][x], below ? 1.22f : above ? 0.62f : 0.8f);
                continue;
            }
            int cracked = stages[s == OPEN ? 2 : Math.min(s, stages.length - 1)][y][x];
            out[y][x] = cracked != 0 ? cracked : slabs ? base[y][x] : 0;
        }
        return out;
    }

    /** Open, and not in the ragged rim that stays at its edges. */
    private boolean isPit(int[][] stage, int x, int y) {
        if (stage[x / ART][y / ART] != OPEN) return false;
        for (int d = 0; d < 4; d++) {
            int along = (d < 2 ? y : x) / 2, rim = 1 + (hash(along, d, seed) % 5 + 1) / 2;
            for (int k = 1; k <= rim; k++) {
                int nx = x + (d == 0 ? -k : d == 1 ? k : 0), ny = y + (d == 2 ? -k : d == 3 ? k : 0);
                if (nx < 0 || ny < 0 || nx >= w || ny >= h || stage[nx / ART][ny / ART] != OPEN) return false;
            }
        }
        for (int a = 0; a < 4; a++) for (int b = 0; a + b < 4; b++) for (int q = 0; q < 4; q++) {   // round corners
            boolean side = isShut(stage, x + (q % 2 == 0 ? -a - 1 : a + 1), y), end = isShut(stage, x, y + (q < 2 ? -b - 1 : b + 1));
            if (side && end) return false;
        }
        return true;
    }

    private boolean isShut(int[][] stage, int x, int y) { return x < 0 || y < 0 || x >= w || y >= h || stage[x / ART][y / ART] != OPEN; }

    private static int hash(int a, int b, int c) {
        int n = a * 374761393 + b * 668265263 + c * 69069;
        n = (n ^ n >>> 13) * 1274126177;
        return (n ^ n >>> 16) & 0x7fffffff;
    }

    /** The wall of the pit below its upper edge, with stones in the earth, and then only darkness. */
    private int depth(boolean[][] pit, int x, int y) {
        int up = 0, left = 0, right = 0;
        while (up < 12 && y - up - 1 >= 0 && pit[y - up - 1][x]) up++;
        while (left < 3 && x - left - 1 >= 0 && pit[y][x - left - 1]) left++;
        while (right < 3 && x + right + 1 < w && pit[y][x + right + 1]) right++;
        int[] e = EARTH[place];
        int deep = up + hash(x / 2, 5, seed) % 2;
        if (up == 0) return full(CrackArt.times(full(e[0]), 0.7f));  // right below the edge lies its shadow
        if (deep < 4) return full(hash(x / 3, y / 2, seed) % 6 == 0 ? STONE[place][2] : e[(x + y) % 5 == 0 ? 2 : 1]);
        if (deep < 6) return full((x + y) % 2 == 0 && deep == 5 ? DARK : e[0]);
        if (deep < 8 && (x + y) % 2 == 0 || left == 0 || right == 0) return full(CrackArt.times(full(e[0]), 0.72f));
        return full(DARK);
    }

    private static int full(int rgb) { return 255 << 24 | rgb & 0xffffff; }

    private Sprite whole;

    /** One tile of it without a crack: the colours its pieces have. */
    Sprite whole() {
        if (whole != null) return whole;
        Pixmap pm = new Pixmap(ART, ART, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < ART; y++) for (int x = 0; x < ART; x++) pm.drawPixel(x, y, base[y][x] << 8 | base[y][x] >>> 24);
        return whole = new Sprite(gfx.GdxTextureUtil.managedFromPixmap(pm));
    }

    // ── In the editor ────────────────────────────────────────────────────────

    private static final java.util.Map<String, FloorArt> ICONS = new java.util.HashMap<>();

    static Sprite icon(GamePanel gp, String style) {
        return ICONS.computeIfAbsent(SecretArt.folder(gp, style), k -> new FloorArt(gp, style, 3, 5, 1, 1, true, false)).picture(new int[][] { { 2 } });
    }
}
