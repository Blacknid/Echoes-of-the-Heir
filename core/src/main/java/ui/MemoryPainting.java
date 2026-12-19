package ui;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import util.ResourceCache;

/**
 * The picture of a memory, "/res/memories/&lt;id&gt;.png" (96x56), hung in a wooden frame. It can be shown
 * half painted: first rough patches of colour, then the fine strokes over them.
 */
public final class MemoryPainting {

    public static final int W = 96, H = 56, RIM = 6;

    private static final int ROUGH = 4; // size of the first patches, in pixels of the picture
    private static final int ROUGH_BAND = 8, ROUGH_LONG = 32, FINE_BAND = 4, FINE_LONG = 24;
    private static final int ROUGH_COUNT = H / ROUGH_BAND * (W / ROUGH_LONG), FINE_COUNT = H / FINE_BAND * (W / FINE_LONG);
    private static final float ROUGH_SHARE = 0.35f;

    private static final Color CANVAS = new Color(232, 214, 180), WEAVE = new Color(218, 198, 162);
    private static final Color WOOD = new Color(128, 78, 48), WOOD_HI = new Color(184, 122, 72), WOOD_LO = new Color(84, 48, 36), INK = new Color(24, 15, 14);
    private static final Color GOLD = new Color(255, 212, 108), WET = new Color(255, 250, 230);

    private final Sprite picture;
    private final Color[][] rough = new Color[H / ROUGH][W / ROUGH];

    private MemoryPainting(Sprite picture) {
        this.picture = picture;
        if (picture == null || picture.isHeadless()) return;
        Sprite.beginPixelBatch();
        try {
            for (int y = 0; y < rough.length; y++) for (int x = 0; x < rough[y].length; x++) {
                int px = Math.min(picture.nativeWidth() - 1, (x * ROUGH + 2) * picture.nativeWidth() / W);
                int py = Math.min(picture.nativeHeight() - 1, (y * ROUGH + 2) * picture.nativeHeight() / H);
                rough[y][x] = new Color(picture.getRGB(px, py) & 0xFFFFFF);
            }
        } finally {
            Sprite.endPixelBatch();
        }
    }

    /** The picture of this memory, or a canvas somebody never finished. */
    public static Sprite picture(String id) {
        Sprite own = id == null ? null : ResourceCache.loadImageIfPresent("/res/memories/" + id + ".png");
        return own != null ? own : ResourceCache.loadImageIfPresent("/res/memories/unfinished.png");
    }

    public static MemoryPainting of(String id) { return new MemoryPainting(picture(id)); }

    /** A frame around a picture of w x h art pixels whose corner is at x,y. */
    public static void frame(PixelUi px, int x, int y, int w, int h) {
        px.rect(x - RIM + 1, y - RIM, w + RIM * 2 - 2, h + RIM * 2, INK);
        px.rect(x - RIM, y - RIM + 1, w + RIM * 2, h + RIM * 2 - 2, INK);
        px.rect(x - RIM + 1, y - RIM + 1, w + RIM * 2 - 2, h + RIM * 2 - 2, WOOD);
        px.rect(x - RIM + 1, y - RIM + 1, w + RIM * 2 - 2, 1, WOOD_HI);
        px.rect(x - RIM + 1, y - RIM + 1, 1, h + RIM * 2 - 2, WOOD_HI);
        px.rect(x - RIM + 1, y + h + RIM - 2, w + RIM * 2 - 2, 1, WOOD_LO);
        px.rect(x + w + RIM - 2, y - RIM + 2, 1, h + RIM * 2 - 3, WOOD_LO);
        px.rect(x - 2, y - 2, w + 4, h + 4, WOOD_LO);
        px.rect(x - 1, y - 1, w + 2, h + 2, INK);
        for (int cx : new int[] { x - RIM + 2, x + w + RIM - 5 }) for (int cy : new int[] { y - RIM + 2, y + h + RIM - 5 }) {
            px.rect(cx, cy, 3, 3, WOOD_LO);
            px.rect(cx, cy, 2, 2, GOLD);
        }
    }

    /** Draw it {@code size} times its own size; done runs from 0, an empty canvas, to 1. */
    public void draw(GdxRenderer g2, PixelUi px, int x, int y, int size, float done) {
        frame(px, x, y, W * size, H * size);
        if (done >= 1f && picture != null) {
            px.image(picture, x, y, W * size, H * size);
            return;
        }
        px.rect(x, y, W * size, H * size, CANVAS);
        for (int row = 0; row < H; row += 2) px.rect(x, y + row * size, W * size, 1, WEAVE);
        if (picture == null || rough[0][0] == null) return;

        float first = Math.min(1f, done / ROUGH_SHARE), second = Math.max(0f, (done - ROUGH_SHARE) / (1 - ROUGH_SHARE));
        for (int i = 0; i < ROUGH_COUNT; i++) {
            int far = reach(i, ROUGH_COUNT, first, ROUGH_LONG);
            if (far <= 0) break;
            int band = i / (W / ROUGH_LONG), part = i % (W / ROUGH_LONG);
            boolean back = band % 2 == 1; // the hand goes there and back again
            int left = back ? W - part * ROUGH_LONG - far : part * ROUGH_LONG;
            for (int cy = band * ROUGH_BAND / ROUGH; cy < (band + 1) * ROUGH_BAND / ROUGH; cy++) {
                for (int cx = left / ROUGH; cx < (left + far + ROUGH - 1) / ROUGH; cx++) {
                    px.rect(x + cx * ROUGH * size, y + cy * ROUGH * size, ROUGH * size, ROUGH * size, rough[cy][cx]);
                }
            }
        }
        for (int i = 0; i < FINE_COUNT && second > 0; i++) {
            int far = reach(i, FINE_COUNT, second, FINE_LONG + 4);
            if (far <= 0) break;
            int spot = i * 23 % FINE_COUNT; // all over the canvas, every place once
            int left = spot % (W / FINE_LONG) * FINE_LONG, top = spot / (W / FINE_LONG) * FINE_BAND;
            boolean back = i % 2 == 1;
            for (int row = 0; row < FINE_BAND; row++) {
                int long_ = Math.min(FINE_LONG, far - (row * 7 + i * 3) % 5); // the bristles do not end together
                if (long_ <= 0) continue;
                int from = back ? left + FINE_LONG - long_ : left;
                part(g2, px, x, y, size, from, top + row, long_);
                if (far < FINE_LONG) px.rect(x + (back ? from : from + long_ - 1) * size, y + (top + row) * size, size, size, WET);
            }
        }
    }

    /** How far stroke i has come, when they overlap a little. */
    private static int reach(int i, int count, float done, int length) {
        float time = done * (count + 3) - i;
        return Math.round(Math.max(0f, Math.min(1f, time / 3f)) * length);
    }

    private void part(GdxRenderer g2, PixelUi px, int x, int y, int size, int col, int row, int cols) {
        int nw = picture.nativeWidth(), nh = picture.nativeHeight(), p = px.p;
        g2.drawImage(picture, (x + col * size) * p, (y + row * size) * p, (x + (col + cols) * size) * p, (y + (row + 1) * size) * p,
                col * nw / W, row * nh / H, (col + cols) * nw / W, (row + 1) * nh / H);
    }
}
