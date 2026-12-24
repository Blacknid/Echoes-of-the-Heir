package tile;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Sprite;

/**
 * Cracks and the hole they become, painted into the wall that is there: every pixel is a darker or lighter one of the wall,
 * so it fits any rock. What is no rock, as the grass at the foot, is never painted over. One picture for the whole box.
 */
final class CrackArt {

    /** Art pixels of a tile. */
    static final int ART = 16;
    static final int STAGES = 4;                                  // of cracks; the picture after the last one is the hole
    private static final int KEPT = 40;

    private static final Map<String, Sprite[]> CACHE = new LinkedHashMap<>(16, 0.75f, true);

    private CrackArt() { }

    interface Wall { int[][] pixels(); }

    /**
     * @param wall for each art pixel its colour as 0xAARRGGBB, or 0 where nothing may be painted
     * @param foot it stands on the ground, so it is widest at the bottom; otherwise it is somewhere in the middle of a wall
     */
    static Sprite[] of(String key, int seed, boolean foot, Wall wall) {
        Sprite[] out = CACHE.get(key);
        if (out != null) return out;
        out = paint(wall.pixels(), foot, new Random(seed * 7919L + 13));
        CACHE.put(key, out);
        for (Iterator<Sprite[]> i = CACHE.values().iterator(); CACHE.size() > KEPT; ) {
            Texture old = i.next()[0].texture();
            old.dispose();
            old.getTextureData().consumePixmap().dispose();       // it was kept, to be there again after a pause on a phone
            i.remove();
        }
        return out;
    }

    private static final Map<String, Sprite> ICONS = new java.util.HashMap<>();

    /** A stone with cracks in it. */
    static Sprite icon(String key, Sprite stone) {
        return ICONS.computeIfAbsent(key, k -> {
            int[][] wall = new int[ART][ART], out = new int[ART][ART];
            Sprite.beginPixelBatch();
            try {
                for (int y = 0; y < ART; y++) for (int x = 0; x < ART; x++) wall[y][x] = stone.getRGB(x * stone.nativeWidth() / ART, y * stone.nativeHeight() / ART);
            } finally {
                Sprite.endPixelBatch();
            }
            shade(wall, cracks(ART, ART, 0, ART - 1, true, new Random(5)), 2, out);
            Pixmap pm = new Pixmap(ART, ART, Pixmap.Format.RGBA8888);
            for (int y = 0; y < ART; y++) for (int x = 0; x < ART; x++) {
                int p = out[y][x] == 0 ? wall[y][x] : out[y][x];
                pm.drawPixel(x, y, p << 8 | p >>> 24);
            }
            Texture t = gfx.GdxTextureUtil.managedFromPixmap(pm);
            return new Sprite(t);
        });
    }

    /** Half of how wide the hole is, in art pixels. */
    static int half(int wide) { return wide <= ART ? 6 : Math.min(17, wide * 5 / 16 + 1); }

    /** {picture, row, column}: the stages, and the hole. */
    private static int[][][] colours(int[][] wall, boolean foot, Random r) {
        int h = wall.length, w = wall[0].length, top = h, end = -1;
        for (int y = 0; y < h; y++) {
            int rock = 0;
            for (int x = 0; x < w; x++) if (wall[y][x] != 0) rock++;
            if (rock * 5 < w * 2) continue;
            top = Math.min(top, y);
            end = y;
        }
        int[][][] all = new int[STAGES + 1][h][w];
        if (end > top) {
            int[][] opens = cracks(w, h, top, end, foot, r);
            for (int s = 0; s < STAGES; s++) shade(wall, opens, s, all[s]);
            loose(wall, opens, all, r);
            hole(wall, opens, top, end, foot, r, all[STAGES]);
        }
        for (int[][] one : all) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (wall[y][x] == 0) one[y][x] = 0;
        return all;
    }

    private static Sprite[] paint(int[][] wall, boolean foot, Random r) {
        int h = wall.length, w = wall[0].length;
        int[][][] all = colours(wall, foot, r);
        Pixmap pm = new Pixmap(w * (STAGES + 1), h, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        for (int s = 0; s <= STAGES; s++) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = all[s][y][x];
            pm.drawPixel(s * w + x, y, p << 8 | p >>> 24);
        }
        Texture t = gfx.GdxTextureUtil.managedFromPixmap(pm);
        t.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        Sprite sheet = new Sprite(t);
        Sprite[] out = new Sprite[STAGES + 1];
        for (int s = 0; s <= STAGES; s++) out[s] = sheet.getSubimage(s * w, 0, w, h);
        return out;
    }

    // ── Cracks ───────────────────────────────────────────────────────────────

    static final int SHUT = 99;

    /** For each pixel the stage from which on it is open. */
    static int[][] cracks(int w, int h, int top, int end, boolean foot, Random r) {
        int[][] opens = new int[h][w];
        for (int[] row : opens) java.util.Arrays.fill(row, SHUT);
        int many = Math.max(1, Math.round(w / (ART * 1.7f)));
        for (int i = 0; i < many; i++) main(opens, w * (2 * i + 1) / (2 * many), top, end, foot, i > 0, r);
        return opens;
    }

    private static void main(int[][] opens, int middle, int top, int end, boolean foot, boolean second, Random r) {
        int long_ = end - top + 1, w = opens[0].length, x = middle + r.nextInt(3) - 1, way = r.nextBoolean() ? 1 : -1, run = 2, side = way, next = Math.max(2, long_ / 6);
        for (int k = 0; k < long_; k++) {
            int y = top + k;
            float t = k / (float) Math.max(1, long_ - 1), wide = foot ? t : (float) Math.sin(Math.PI * t);
            int from = foot ? t > 0.72f || t < 0.2f ? 1 : 0 : t < 0.18f || t > 0.82f ? 1 : 0;
            if (foot && (t < 0.06f || t > 0.94f) || !foot && (t < 0.08f || t > 0.92f)) from = 2;
            if (second) from++;
            open(opens, x, y, from);
            if (wide > 0.45f) open(opens, x + 1, y, from + 1);
            if (wide > 0.3f) open(opens, x - 1, y, 2 + (wide > 0.6f ? 0 : 1));
            if (wide > 0.55f) open(opens, x + 2, y, 3);
            if (wide > 0.85f) open(opens, x - 2, y, 3);
            if (k >= next && k < long_ - 2) {
                branch(opens, x, y, side, 3 + r.nextInt(4) + Math.min(5, w / ART * 2), from + (next < long_ / 2 ? 0 : 1), r);
                side = -side;
                next = k + 4 + r.nextInt(3);
            }
            if (--run > 0) continue;                               // the next kink
            run = 2 + r.nextInt(3);
            int off = x - middle;
            way = Math.abs(off) > 2 ? -Integer.signum(off) : r.nextInt(4) == 0 ? way : -way;
            int far = 1 + r.nextInt(2);
            for (int i = 1; i <= far; i++) open(opens, x + way * i, y, from);
            x += way * far;
        }
    }

    private static void branch(int[][] opens, int x, int y, int way, int far, int from, Random r) {
        int up = r.nextInt(3) == 0 ? -1 : 1, flat = 1 + r.nextInt(2);
        for (int i = 1; i <= far; i++) {
            x += way;
            if (--flat <= 0) {
                y += up;
                flat = 1 + r.nextInt(3);
            }
            open(opens, x, y, from + (i * 2 > far ? 1 : 0));
            if (i * 2 < far) open(opens, x, y + 1, 3);
            if (i == far / 2 && far > 5) for (int k = 1; k <= 2 + r.nextInt(2); k++) open(opens, x + (k > 1 ? way : 0), y - up * k, from + 2);
        }
    }

    private static void open(int[][] opens, int x, int y, int from) {
        if (y >= 0 && x >= 0 && y < opens.length && x < opens[0].length) opens[y][x] = Math.min(opens[y][x], from);
    }

    private static boolean isOpen(int[][] opens, int x, int y, int stage) { return y >= 0 && x >= 0 && y < opens.length && x < opens[0].length && opens[y][x] <= stage; }

    static void shade(int[][] wall, int[][] opens, int stage, int[][] out) {
        for (int y = 0; y < wall.length; y++) for (int x = 0; x < wall[0].length; x++) {
            if (wall[y][x] == 0) continue;
            if (isOpen(opens, x, y, stage)) {
                boolean deep = isOpen(opens, x - 1, y, stage) && isOpen(opens, x + 1, y, stage);
                out[y][x] = times(wall[y][x], deep ? 0.16f : 0.34f);
            } else if (isOpen(opens, x - 1, y, stage) || isOpen(opens, x, y - 1, stage) && (x * 7 + y * 3) % 5 < 3) out[y][x] = times(wall[y][x], 1.2f); // light from the upper left
        }
    }

    /** Some stones beside the crack are about to come out. */
    private static void loose(int[][] wall, int[][] opens, int[][][] all, Random r) {
        int h = wall.length, w = wall[0].length;
        for (int n = 0, most = h * w / 60; n < most; n++) {
            int x = 1 + r.nextInt(Math.max(1, w - 5)), y = 1 + r.nextInt(Math.max(1, h - 4)), wide = 2 + r.nextInt(2), from = 2 + n % 2;
            boolean near = false, over = false;
            for (int dy = -2; dy <= 3; dy++) for (int dx = -2; dx <= wide + 1; dx++) near |= isOpen(opens, x + dx, y + dy, 1);
            for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < wide; dx++) over |= isOpen(opens, x + dx, y + dy, 2);
            if (!near || over) continue;
            for (int s = from; s < STAGES; s++) for (int dy = 0; dy <= 2; dy++) for (int dx = 0; dx <= wide; dx++) {
                int px = x + dx, py = y + dy;
                if (px >= w || py >= h || wall[py][px] == 0 || dx == wide && dy == 2) continue;
                all[s][py][px] = times(wall[py][px], dx == wide || dy == 2 ? 0.4f : dy == 0 ? 1.28f : 1.08f);
            }
        }
    }

    // ── The hole ─────────────────────────────────────────────────────────────

    private static void hole(int[][] wall, int[][] opens, int top, int end, boolean foot, Random r, int[][] out) {
        int h = wall.length, w = wall[0].length, half = half(w), cx = w / 2, room = end - top + 1;
        int tall = Math.min(room - (room > 12 ? 2 : 0), foot ? half * 2 + 13 : half * 2), low = foot ? end : top + (room + tall) / 2 - 1, first = low - tall + 1;
        boolean[][] in = new boolean[h][w];
        int[] left = ragged(tall, r), right = ragged(tall, r);
        for (int k = 0; k < tall; k++) {
            double t = (k + 0.5) / tall, round = foot ? Math.min(1, t / 0.5) : t < 0.5 ? t * 2 : 2 - t * 2, wide = half * Math.sqrt(1 - (1 - round) * (1 - round));
            for (int x = 0; x < w; x++) in[first + k][x] = x >= cx - wide + left[k] && x < cx + wide - right[k];
        }
        long red = 0, green = 0, blue = 0, count = 0;
        for (int[] row : wall) for (int p : row) if (p != 0) {
            red += p >> 16 & 255;
            green += p >> 8 & 255;
            blue += p & 255;
            count++;
        }
        int mean = 255 << 24 | (int) (red / count) << 16 | (int) (green / count) << 8 | (int) (blue / count);
        double middle = first + tall / 2.0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (in[y][x]) {
                int thick = 0, up = 0;                             // how thick the wall is, seen from the left and from below
                while (thick < 4 && at(in, x + thick + 1, y)) thick++;
                while (up < 4 && at(in, x, y - up - 1)) up++;
                float deep = (y - first) / (float) tall;
                float k = thick == 0 ? 0.62f : thick < 3 ? 0.46f : up < 2 ? 0.34f : !at(in, x - 1, y) ? 0.24f : 0.15f;
                if (foot && k < 0.2f && y >= end - 3) k = (x * 5 + y * 3) % 7 == 0 ? 0.38f : 0.29f;             // its floor, as far as light falls in
                else if (k < 0.2f && deep > 0.6f && (x + y) % 2 == 0) k = 0.2f;
                out[y][x] = times(mean, k);
                continue;
            }
            int near = 4;                                          // broken stones along the rim, two thick, with a dark line around them
            for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) if (at(in, x + dx, y + dy)) near = Math.min(near, Math.max(1, (int) Math.round(Math.hypot(dx, dy))));
            double along = (Math.atan2(y - middle, (x + 0.5 - cx) * 1.6) + 4) * (half + tall / 2.0) / 2;
            int stone = (int) (along / 4.6);
            boolean gap = along - stone * 4.6 < 1.1, thin = stone % 3 == 1;
            if (near <= (thin ? 1 : 2)) out[y][x] = times(mean, gap ? 0.48f : near == (thin ? 1 : 2) && (y < middle || x < cx) ? 1.36f - 0.08f * (stone % 2) : 1.06f);
            else if (near == (thin ? 2 : 3)) out[y][x] = times(wall[y][x], 0.5f);
            else if (isOpen(opens, x, y, 1)) out[y][x] = times(wall[y][x], 0.36f);
            else if (isOpen(opens, x - 1, y, 1)) out[y][x] = times(wall[y][x], 1.18f);
        }
        if (!foot) return;
        int ground = end;                                          // where one still sees something above the grass
        for (int seen = 0; ground > first && seen * 2 < w; ground--) {
            seen = 0;
            for (int x = 0; x < w; x++) if (wall[ground][x] != 0) seen++;
        }
        for (int i = 0, many = 4 + w / ART; i < many; i++) {       // rubble, mostly at the sides
            int wide = i % 3 == 0 ? 5 : 3 + r.nextInt(2), high = wide - 1, side = i % 2 == 0 ? -1 : 1;
            int x0 = cx + side * (half + 1 - i / 2 * 3 - r.nextInt(2)) - wide / 2, y0 = ground - high + 2 - (i < 2 ? 1 : 0);
            for (int dy = 0; dy < high; dy++) for (int dx = 0; dx < wide; dx++) {
                int x = x0 + dx, y = y0 + dy;
                boolean corner = (dy == 0 || dy == high - 1) && (dx == 0 || dx == wide - 1);
                if (x < 0 || y < 0 || x >= w || y >= h || corner && high > 2) continue;
                out[y][x] = times(mean, dy == high - 1 || dx == wide - 1 ? 0.5f : dy == 0 || dx == 0 ? 1.4f : 1.1f);
            }
        }
    }

    /** How far the edge comes in, row by row. */
    private static int[] ragged(int long_, Random r) {
        int[] out = new int[long_];
        for (int i = 0, now = 0, run = 0; i < long_; i++) {
            if (run-- <= 0) {
                now = Math.max(-1, Math.min(2, now + r.nextInt(3) - 1));
                run = 1 + r.nextInt(3);
            }
            out[i] = now;
        }
        return out;
    }

    private static boolean at(boolean[][] in, int x, int y) { return y >= 0 && x >= 0 && y < in.length && x < in[0].length && in[y][x]; }

    static int times(int p, float k) {
        int r = Math.min(255, Math.round((p >> 16 & 255) * k)), g = Math.min(255, Math.round((p >> 8 & 255) * k)), b = Math.min(255, Math.round((p & 255) * k));
        return 255 << 24 | r << 16 | g << 8 | b;
    }
}
