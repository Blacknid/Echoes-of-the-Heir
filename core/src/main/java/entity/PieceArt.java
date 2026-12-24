package entity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Color;
import gfx.Sprite;
import util.ResourceCache;

/**
 * The pieces something breaks into, painted in the colours of its own picture: planks, shards, leaves, scraps.
 * Every piece is there in {@link #TURNS} angles worked out per art pixel, so nothing is rotated on screen.
 * A file next to the picture, "crate_pieces.png" for "crate.png", with square cells in a row replaces them.
 */
public final class PieceArt {

    public enum Kind { WOOD, CLAY, PLANT, BODY }

    static final int TURNS = 16;
    /** ... and in these sizes: all turns of the full size first, then of the next. */
    static final float[] SIZE = {1f, 0.75f, 0.5f, 0.28f};
    static final int SIZES = SIZE.length;

    private static final Map<String, Sprite[][]> SETS = new HashMap<>();
    private static final Map<Sprite, Color[]> PALETTES = new IdentityHashMap<>();

    private PieceArt() { }

    /** Pieces, each with its angles. Null without a picture. */
    static Sprite[][] of(String key, Sprite picture, Kind kind) {
        if (picture == null || picture.isHeadless()) return null;
        return SETS.computeIfAbsent(key + kind, k -> paint(key, picture, kind));
    }

    /**
     * A part cut out of the thing's own picture.
     * @param turns  its angles and sizes, as from {@link #of}
     * @param x,y    where its middle is in the picture
     * @param weight 0 = a splinter ... 1 = the biggest
     * @param lid    it lies on top: it is as high above the ground as the thing is tall
     */
    record Part(Sprite[] turns, float x, float y, float weight, boolean lid) { }
    private record Cut(int[][] shape, float x, float y, float weight, boolean lid) { }
    private static final Map<String, List<Part>> PARTS = new HashMap<>();

    /** The parts of a crate, a barrel or a vase; null for everything else, and if there is a file with pieces for it. */
    static List<Part> parts(String key, Sprite picture) {
        if (picture == null || picture.isHeadless() || !key.endsWith(".png")) return null;
        return PARTS.computeIfAbsent(key, k -> {
            if (ResourceCache.exists(k.substring(0, k.length() - 4) + "_pieces.png")) return List.of();
            List<Cut> cuts = new ArrayList<>();
            int[][] all = pixels(picture);
            Color[] c = palette(picture);
            Random r = new Random(k.hashCode());
            if (k.contains("crate")) crate(all, r, cuts);
            else if (k.contains("barrel")) barrel(all, r, cuts);
            else if (k.contains("vase")) vase(all, r, cuts);
            if (cuts.isEmpty()) return List.of();
            List<int[][]> shapes = new ArrayList<>();
            for (Cut one : cuts) shapes.add(one.shape);
            Sprite[][] turned = turn(shapes, argb(c[0]));
            List<Part> out = new ArrayList<>();
            for (int i = 0; i < turned.length; i++) out.add(new Part(turned[i], cuts.get(i).x, cuts.get(i).y, cuts.get(i).weight, cuts.get(i).lid));
            return out;
        }).isEmpty() ? null : PARTS.get(key);
    }

    private static int[][] pixels(Sprite s) {
        int[][] out = new int[s.nativeHeight()][s.nativeWidth()];
        Sprite.beginPixelBatch();
        try {
            for (int y = 0; y < out.length; y++) for (int x = 0; x < out[0].length; x++) {
                int p = s.getRGB(x, y);
                out[y][x] = (p >>> 24) > 200 ? p : 0;
            }
        } finally {
            Sprite.endPixelBatch();
        }
        return out;
    }

    /** What is in this box of the picture, where {@code in} says so. */
    private static void cut(int[][] all, List<Cut> out, int x, int y, int w, int h, float weight, boolean lid, java.util.function.BiPredicate<Integer, Integer> in) {
        int[][] s = new int[h][w];
        boolean any = false;
        for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) {
            if (y + r >= all.length || x + c >= all[0].length || in != null && !in.test(x + c, y + r)) continue;
            s[r][c] = all[y + r][x + c];
            any |= s[r][c] != 0;
        }
        if (any) out.add(new Cut(s, x + w / 2f, y + h / 2f, weight, lid));
    }

    /** Broken off: one end is not straight. */
    private static void board(int[][] all, Random r, List<Cut> out, int x, int y, int w, int h, float weight, boolean lid) {
        int[] off = new int[Math.min(w, h)];
        for (int i = 0; i < off.length; i++) off[i] = r.nextInt(3);
        boolean last = r.nextBoolean(), tall = h > w;
        cut(all, out, x, y, w, h, weight, lid, (px, py) -> {
            int along = tall ? py - y : px - x, len = tall ? h : w, side = tall ? px - x : py - y;
            return last ? along < len - off[side % off.length] : along >= off[side % off.length];
        });
    }

    private static void crate(int[][] all, Random r, List<Cut> out) {
        board(all, r, out, 9, 6, 15, 2, 0.8f, true);                    // the frame around the lid
        board(all, r, out, 9, 8, 2, 11, 0.6f, true);
        board(all, r, out, 22, 8, 2, 11, 0.6f, true);
        for (int i = 0; i < 4; i++) board(all, r, out, 11 + i * 3, 8, 3, 9, 0.7f, true);
        board(all, r, out, 9, 18, 15, 3, 1f, false);                    // the front
        for (int i = 0; i < 3; i++) board(all, r, out, 11 + i * 4, 21, 4, 7, 0.75f, false);
        cut(all, out, 9, 25, 5, 5, 0.5f, false, (x, y) -> x < 11 || y > 27);
        cut(all, out, 19, 25, 5, 5, 0.5f, false, (x, y) -> x > 21 || y > 27);
        for (int i = 0; i < 6; i++) cut(all, out, 11 + r.nextInt(10), 10 + r.nextInt(5), i % 2 == 0 ? 1 : 2, 3 - i % 2, 0f, i < 3, null);
    }

    private static boolean isIron(int p) { return (p & 255) > (p >> 16 & 255) + 14; }

    private static void barrel(int[][] all, Random r, List<Cut> out) {
        double a = 6.2, b = 5.6;
        for (int i = 0; i < 2; i++) {                                   // the lid in two halves
            int half = i;
            int[] edge = new int[14];
            for (int k = 0; k < 14; k++) edge[k] = 7 + r.nextInt(2);
            cut(all, out, i == 0 ? 2 : 7, 2, 7, 11, 0.7f, true, (x, y) -> Math.hypot((x - 7.5) / a, (y - 7) / b) <= 1 && (half == 0 ? x < edge[y] : x >= edge[y]));
        }
        int[][] wood = new int[all.length][];
        for (int y = 0; y < all.length; y++) wood[y] = all[y].clone();
        for (int y = 1; y < all.length; y++) for (int x = 0; x < wood[0].length; x++) if (wood[y][x] != 0 && isIron(wood[y][x])) wood[y][x] = isIron(wood[y - 1][x]) || wood[y - 1][x] == 0 ? wood[Math.min(all.length - 1, 15)][8] : wood[y - 1][x];
        for (int y = 0; y < all.length; y++) for (int x = 0; x < wood[0].length; x++) if (wood[y][x] != 0 && isIron(wood[y][x])) wood[y][x] = wood[7][8];
        for (int i = 0; i < 5; i++) board(wood, r, out, 1 + i * 3, i == 0 || i == 4 ? 9 : 12, 3, 9, 0.75f, false);
        for (int i = 0; i < 2; i++) {                                   // the rings
            int top = 9 + i * 4, end = top + 7, drop = i;
            cut(all, out, 0, top, 16, 7, 0.6f, false, (x, y) -> {
                double mid = 9.5 + drop * 4 + 4 * Math.sqrt(Math.max(0, 1 - Math.pow((x - 7.5) / 8, 2)));
                return y < end && isIron(all[y][x]) && Math.abs(y - mid) < 2.2;
            });
        }
        for (int i = 0; i < 5; i++) cut(wood, out, 4 + r.nextInt(7), 5 + r.nextInt(5), i % 2 == 0 ? 1 : 2, 3 - i % 2, 0f, i < 2, null);
    }

    private static void vase(int[][] all, Random r, List<Cut> out) {
        int[] jag = new int[16];
        for (int i = 0; i < 16; i++) jag[i] = 5 + r.nextInt(2);
        cut(all, out, 3, 1, 10, 6, 0.8f, false, (x, y) -> y < jag[x] && all[y][x] != 0);
        double from = r.nextDouble();
        for (int i = 0; i < 5; i++) {                                   // the belly bursts from its middle
            int part = i;
            cut(all, out, 2, 5, 12, 11, 0.55f, false, (x, y) -> {
                if (y < jag[x] || y > 15) return false;
                double turn = (Math.atan2(y - 10.5, x - 7.5) / (2 * Math.PI) + 1 + from + ((x * 7 + y * 3) % 5 - 2) * 0.012) % 1;
                return (int) (turn * 5) == part;
            });
        }
        cut(all, out, 4, 14, 8, 4, 0.7f, false, (x, y) -> y > 15 || y > 14 && x % 3 != 0);
        for (int i = 0; i < 7; i++) cut(all, out, 5 + r.nextInt(5), 8 + r.nextInt(6), 1 + i % 2, 1 + i % 3 / 2, 0f, false, null);
        for (int i = 0; i < out.size(); i++) out.set(i, tight(out.get(i)));
    }

    /** Without empty rows and columns around it, so that it turns around its own middle. */
    private static Cut tight(Cut c) {
        int x0 = 99, y0 = 99, x1 = -1, y1 = -1;
        for (int y = 0; y < c.shape.length; y++) for (int x = 0; x < c.shape[0].length; x++) if (c.shape[y][x] != 0) {
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
        }
        int[][] s = new int[y1 - y0 + 1][x1 - x0 + 1];
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) s[y - y0][x - x0] = c.shape[y][x];
        return new Cut(s, c.x - c.shape[0].length / 2f + (x0 + x1 + 1) / 2f, c.y - c.shape.length / 2f + (y0 + y1 + 1) / 2f, c.weight, c.lid);
    }

    /** Dark to light: outline, shade, middle, light, brightest; then the bluest, or null. */
    static Color[] palette(Sprite s) {
        Color[] known = PALETTES.get(s);
        if (known != null) return known;
        List<Integer> all = new ArrayList<>();
        Sprite.beginPixelBatch();
        try {
            for (int y = 0; y < s.nativeHeight(); y++) {
                for (int x = 0; x < s.nativeWidth(); x++) {
                    int c = s.getRGB(x, y);
                    if ((c >>> 24) > 200) all.add(c);
                }
            }
        } finally {
            Sprite.endPixelBatch();
        }
        if (all.isEmpty()) all.add(0xFF808080);
        all.sort((a, b) -> Integer.compare(light(a), light(b)));
        Color[] out = new Color[6];
        float[] at = { 0.04f, 0.38f, 0.62f, 0.84f, 0.97f };
        for (int i = 0; i < at.length; i++) out[i] = new Color(all.get((int) (at[i] * (all.size() - 1))) & 0xFFFFFF);
        int best = 30;
        for (int c : all) {
            int blue = (c & 255) - (c >> 16 & 255);
            if (blue > best && light(c) > 250) {
                best = blue;
                out[5] = new Color(c & 0xFFFFFF);
            }
        }
        PALETTES.put(s, out);
        return out;
    }

    private static int light(int c) { return (c >> 16 & 255) * 2 + (c >> 8 & 255) * 3 + (c & 255); }

    private static Sprite[][] paint(String key, Sprite picture, Kind kind) {
        List<int[][]> shapes = new ArrayList<>();
        String own = key.endsWith(".png") ? key.substring(0, key.length() - 4) + "_pieces.png" : "";
        Sprite sheet = !own.isEmpty() && ResourceCache.exists(own) ? ResourceCache.loadImageIfPresent(own) : null;
        Color[] c = palette(picture);
        Random r = new Random(key.hashCode());
        if (sheet != null) {
            cells(sheet, shapes);
        } else switch (kind) {
            case WOOD -> {
                for (int len : new int[] { 10, 9, 7, 6, 5 }) shapes.add(plank(r, c, len, len > 6 ? 4 : 3));
                if (c[5] != null && key.contains("barrel")) shapes.add(strip(c[5], 8, 2));
                shapes.add(strip(c[3], 3, 1));
                shapes.add(strip(c[4], 2, 1));
            }
            case CLAY -> {
                for (int i = 0; i < 6; i++) shapes.add(shard(r, c, 7 - i % 3 - i / 4, 6 - i % 2 - i / 4));
                shapes.add(strip(c[2], 2, 1));
            }
            case PLANT -> {
                for (int i = 0; i < 3; i++) shapes.add(leaf(c, 5 - i % 2, i == 2 ? 4 : 3));
                for (int i = 0; i < 3; i++) shapes.add(strip(c[1 + i % 2], 7 - i, 1));
            }
            case BODY -> {
                for (int i = 0; i < 5; i++) shapes.add(blob(c, 2.6 - i * 0.35));
            }
        }
        return turn(shapes, sheet != null || kind == Kind.PLANT ? 0 : darker(c[0]));
    }

    private static void cells(Sprite sheet, List<int[][]> shapes) {
        int side = sheet.nativeHeight();
        Sprite.beginPixelBatch();
        try {
            for (int i = 0; i < Math.max(1, sheet.nativeWidth() / side); i++) {
                int[][] shape = new int[side][side];
                for (int y = 0; y < side; y++) {
                    for (int x = 0; x < side && i * side + x < sheet.nativeWidth(); x++) {
                        int p = sheet.getRGB(i * side + x, y);
                        shape[y][x] = (p >>> 24) > 127 ? p : 0;
                    }
                }
                shapes.add(shape);
            }
        } finally {
            Sprite.endPixelBatch();
        }
    }

    private static int argb(Color c) { return 0xFF000000 | c.getRed() << 16 | c.getGreen() << 8 | c.getBlue(); }
    private static int darker(Color c) { return argb(new Color(c.getRed() * 3 / 5, c.getGreen() * 3 / 5, c.getBlue() * 3 / 5)); }

    /** Fresh wood is brighter than what stood in the weather. */
    private static Color lighter(Color c, float by) {
        return new Color(Math.round(c.getRed() + (255 - c.getRed()) * by), Math.round(c.getGreen() + (238 - c.getGreen()) * by * 0.8f), Math.round(c.getBlue() + (200 - c.getBlue()) * by * 0.6f));
    }

    private static int[][] plank(Random r, Color[] c, int len, int thick) {
        int[][] s = new int[thick][len];
        for (int y = 0; y < thick; y++) {
            for (int x = 0; x < len; x++) s[y][x] = argb(y == 0 ? lighter(c[4], 0.3f) : y == thick - 1 ? c[2] : r.nextInt(5) == 0 ? c[3] : lighter(c[4], 0.08f));
        }
        s[r.nextInt(2) * (thick - 1)][len - 1] = 0;             // broken off, not sawn
        if (len > 6) s[thick - 1][0] = 0;
        return s;
    }

    private static int[][] strip(Color c, int len, int thick) {
        int[][] s = new int[thick][len];
        for (int[] row : s) Arrays.fill(row, argb(c));
        return s;
    }

    /** A bent piece of a wall, wide at the top, with the light from the left. */
    private static int[][] shard(Random r, Color[] c, int w, int h) {
        int[][] s = new int[h][w];
        int lean = r.nextInt(3) - 1;
        for (int y = 0; y < h; y++) {
            int wide = Math.max(1, w - y * w / h - (y == 0 ? 0 : r.nextInt(2)));
            int from = Math.max(0, Math.min(w - wide, (w - wide) / 2 + lean * y / 2));
            for (int x = 0; x < wide; x++) s[y][from + x] = argb(x == 0 ? c[4] : x < wide / 2 ? c[3] : x == wide - 1 ? c[1] : c[2]);
        }
        return s;
    }

    private static int[][] leaf(Color[] c, int w, int h) {
        int[][] s = new int[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x == 0 && y == h - 1 || x == w - 1 && y == 0) continue;
                s[y][x] = argb(x + y < w / 2 + 1 ? c[3] : x + y > w - 1 ? c[0] : c[1]);
            }
        }
        return s;
    }

    private static int[][] blob(Color[] c, double radius) {
        int n = (int) Math.ceil(radius * 2);
        int[][] s = new int[n][n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                double dx = x + 0.5 - n / 2.0, dy = y + 0.5 - n / 2.0;
                if (Math.hypot(dx, dy) <= radius) s[y][x] = argb(dx + dy < -radius * 0.7 ? c[4] : dx + dy > radius * 0.6 ? c[1] : c[2]);
            }
        }
        return s;
    }

    /** All angles of all shapes in one picture. outline 0 = none. */
    private static int[][] smaller(int[][] s, float size) {
        int h = Math.max(1, Math.round(s.length * size)), w = Math.max(1, Math.round(s[0].length * size));
        int[][] out = new int[h][w];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y][x] = s[(2 * y + 1) * s.length / (2 * h)][(2 * x + 1) * s[0].length / (2 * w)];
        return out;
    }

    private static Sprite[][] turn(List<int[][]> full, int outline) {
        List<int[][]> shapes = new java.util.ArrayList<>();
        for (int[][] s : full) for (float size : SIZE) shapes.add(size == 1f ? s : smaller(s, size));
        int side = 1;
        for (int[][] s : shapes) side = Math.max(side, (int) Math.ceil(Math.hypot(s.length, s[0].length)) + 3);
        Pixmap out = new Pixmap(side * TURNS, side * shapes.size(), Pixmap.Format.RGBA8888);
        out.setBlending(Pixmap.Blending.None);
        for (int n = 0; n < shapes.size(); n++) {
            int[][] s = shapes.get(n);
            int h = s.length, w = s[0].length;
            for (int t = 0; t < TURNS; t++) {
                double a = t * 2 * Math.PI / TURNS, cos = Math.cos(a), sin = Math.sin(a);
                int[][] got = new int[side][side];
                for (int y = 0; y < side; y++) {
                    for (int x = 0; x < side; x++) {
                        double dx = x + 0.5 - side / 2.0, dy = y + 0.5 - side / 2.0;
                        int sx = (int) Math.floor(dx * cos + dy * sin + w / 2.0), sy = (int) Math.floor(dy * cos - dx * sin + h / 2.0);
                        if (sx >= 0 && sy >= 0 && sx < w && sy < h) got[y][x] = s[sy][sx];
                    }
                }
                for (int y = 0; y < side; y++) {
                    for (int x = 0; x < side; x++) {
                        int p = got[y][x];
                        if (p == 0 && outline != 0 && (y > 0 && got[y - 1][x] != 0 || y < side - 1 && got[y + 1][x] != 0
                                || x > 0 && got[y][x - 1] != 0 || x < side - 1 && got[y][x + 1] != 0)) p = outline;
                        if (p != 0) out.drawPixel(t * side + x, n * side + y, p << 8 | 0xFF);
                    }
                }
            }
        }
        Texture tex = gfx.GdxTextureUtil.managedFromPixmap(out);
        tex.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        Sprite all = new Sprite(tex);
        Sprite[][] sprites = new Sprite[full.size()][TURNS * SIZES];
        for (int n = 0; n < sprites.length; n++) {
            for (int t = 0; t < TURNS * SIZES; t++) sprites[n][t] = all.getSubimage(t % TURNS * side, (n * SIZES + t / TURNS) * side, side, side);
        }
        return sprites;
    }

    /** The textures belong to a window that is gone: Android starts again in the same process. */
    public static void forget() {
        SETS.clear();
        PARTS.clear();
        PALETTES.clear();
        GroundShadow.forget();
    }
}
