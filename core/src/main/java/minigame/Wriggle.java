package minigame;

import java.util.Map;
import java.util.WeakHashMap;

import gfx.GdxRenderer;
import gfx.Sprite;

/** Draws the still picture of a fish as if it moved: every column of it is shifted by whole pixels, so it stays crisp. */
final class Wriggle {

    private static final Map<Sprite, Sprite[]> COLUMNS = new WeakHashMap<>();

    private Wriggle() { }

    /**
     * @param x     its middle on the screen
     * @param unit  screen pixels of one pixel of the picture
     * @param right it looks to the right; the pictures look to the left
     * @param amp   how far the tail swings, in its own pixels
     * @param nose  how much the nose points up (or down, if negative): pixels for each column
     */
    static void draw(GdxRenderer g2, Sprite s, int x, int y, int unit, boolean right, double phase, double amp, double nose) {
        if (s == null) return;
        int w = s.getWidth(), h = s.getHeight();
        Sprite[] cols = COLUMNS.computeIfAbsent(s, k -> {
            Sprite[] out = new Sprite[w];
            for (int i = 0; i < w; i++) out[i] = k.getSubimage(i, 0, 1, h);
            return out;
        });
        for (int i = 0; i < w; i++) {
            double back = i / (double) w;                           // 0 at the nose
            int up = (int) Math.round(Math.sin(phase - back * 4) * amp * (0.25 + back) - (i - w / 2.0) * nose);
            int col = right ? w - 1 - i : i;
            g2.drawImage(cols[i], x + (col - w / 2) * unit, y + (up - h / 2) * unit, unit, h * unit);
        }
    }
}
