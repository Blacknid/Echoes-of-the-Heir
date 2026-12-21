package entity;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Sprite;

/** Pictures turned and made smaller in whole pixels: each new pixel takes the colour found most under it. Colours are argb, 0 is empty. */
final class Turned {

    private Turned() { }

    /**
     * @param size  of the new picture; the point cx, cy of the old one ends up in its middle
     * @param angle in radians, clockwise on the screen
     * @param grow  pixels of the old picture for each step of cx and cy
     * @param wide  how much of the old picture counts for one new pixel: 1 is exact, more smooths thin lines away
     */
    static int[][] turn(int[] in, int w, int h, int size, double angle, double scaleX, double scaleY, double cx, double cy, double grow, double wide) {
        double a = -angle, cosX = Math.cos(a) / scaleX, sinX = Math.sin(a) / scaleX, cosY = Math.cos(a) / scaleY, sinY = Math.sin(a) / scaleY;
        int[][] out = new int[size][size];
        int[] found = new int[9];
        double[] at = new double[3];
        for (int i = 0; i < 3; i++) at[i] = wide == 1 ? (i + 0.5) / 3 : 0.5 + ((i + 0.5) / 3 - 0.5) * wide;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int n = 0;
                for (int s = 0; s < 9; s++) {
                    double dx = x + at[s % 3] - size / 2.0, dy = y + at[s / 3] - size / 2.0;
                    int u = (int) Math.floor((dx * cosX - dy * sinY + cx) * grow), v = (int) Math.floor((dx * sinX + dy * cosY + cy) * grow);
                    if (u < 0 || v < 0 || u >= w || v >= h) continue;
                    int p = in[v * w + u];
                    if ((p >>> 24) > 127) found[n++] = p;
                }
                if (n < 4) continue;
                int best = found[0], most = 0;
                for (int i = 0; i < n; i++) {
                    int same = 0;
                    for (int j = 0; j < n; j++) if (found[j] == found[i]) same++;
                    if (same > most) { most = same; best = found[i]; }
                }
                out[y][x] = best;
            }
        }
        return out;
    }

    static int light(int argb) { return (argb >> 16 & 255) * 3 + (argb >> 8 & 255) * 6 + (argb & 255); }

    static int darkest(int[] in) {
        int best = 0xFF000000, least = Integer.MAX_VALUE;
        for (int p : in) if ((p >>> 24) > 127 && light(p) < least) { least = light(p); best = p; }
        return best;
    }

    /** The picture without its dark outline: a turned one gets a new and even one, see {@link #outline}. */
    static int[] inside(int[] in, int w, int h, int ink) {
        int[] out = in.clone();
        for (int i = 0; i < in.length; i++) {
            if ((in[i] >>> 24) < 128 || light(in[i]) >= light(ink) + 260) continue;
            int x = i % w, y = i / w;
            boolean edge = x == 0 || y == 0 || x == w - 1 || y == h - 1 || (in[i - 1] >>> 24) < 128 || (in[i + 1] >>> 24) < 128
                || (in[i - w] >>> 24) < 128 || (in[i + w] >>> 24) < 128;
            if (edge) out[i] = 0;
        }
        return out;
    }

    static int[][] outline(int[][] in, int ink) {
        int h = in.length, w = in[0].length;
        int[][] out = new int[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean beside = x > 0 && in[y][x - 1] != 0 || x < w - 1 && in[y][x + 1] != 0 || y > 0 && in[y - 1][x] != 0 || y < h - 1 && in[y + 1][x] != 0;
                out[y][x] = in[y][x] != 0 ? in[y][x] : beside ? ink : 0;
            }
        }
        return out;
    }

    static Sprite sprite(int[][] argb) {
        Pixmap out = new Pixmap(argb[0].length, argb.length, Pixmap.Format.RGBA8888);
        out.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < argb.length; y++) for (int x = 0; x < argb[y].length; x++) if (argb[y][x] != 0) out.drawPixel(x, y, argb[y][x] << 8 | 255);
        Sprite s = new Sprite(new Texture(out));
        out.dispose();
        return s;
    }
}
