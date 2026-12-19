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
        PALETTES.clear();
        GroundShadow.forget();
    }
}
