package tile;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

/**
 * What stays in the ground when a plant is cut: short stubs in its own colours, always the same ones for the same place.
 * Everybody walks over them. A fresh cut is pale and darkens after a while.
 */
final class Stump {

    private static final int FRESH = 60 * 25;          // ticks until the cut has the colour of the rest
    private static final Color CUT = new Color(236, 232, 168), CUT_WOOD = new Color(232, 200, 140), WOOD = new Color(112, 76, 48), WOOD_DARK = new Color(70, 46, 36);
    private static final Color EMBER = new Color(255, 124, 44), ASH = new Color(84, 74, 74), COAL = new Color(52, 42, 44), COAL_DARK = new Color(30, 24, 28);

    /** A block of it in screen pixels, from the place of the plant. A tip has two colours: fresh and old. */
    private record Part(int x, int y, int w, int h, Color color, Color fresh) { }

    private final List<Part> parts = new ArrayList<>();
    private final int cutAt, dot;
    private final boolean burnt;
    private final int[] shadow;                        // middle, ground and width; or null for one as wide as the tile

    /**
     * @param look what it was; its picture begins at left, top
     * @param burnt black, and it glows for a while
     * @param row  how far up a second row of it stands, or 0
     */
    Stump(Plants.Kind kind, Plants.Look look, int left, int top, int dot, int row, Color tint, long place, int now, boolean burnt) {
        cutAt = now;
        this.burnt = burnt;
        this.dot = dot;
        Random r = new Random(place);
        int ground = look.foot / Plants.DOT;
        Color[] own = colorsOf(look, tint);
        double low = (look.footLeft + look.footRight) / 2.0 / Plants.DOT, wide = Math.max(3, (look.footRight - look.footLeft) / (double) Plants.DOT);
        shadow = kind.nature() == Plants.Nature.TALL ? null : new int[] { left + (int) Math.round(low * dot), top + ground * dot, 0 };
        switch (kind.nature()) {
            case TALL -> {
                int w = look.whole.getWidth() / Plants.DOT;
                for (int back = row > 0 ? 1 : 0; back >= 0; back--)
                    for (int c = r.nextInt(2); c < w; c += 1 + r.nextInt(3)) stub(left + c * dot, top + (ground - r.nextInt(3)) * dot - back * row, 1, 3 + r.nextInt(3), r.nextInt(5) - 2, own[0], own[1], own[2], CUT);
            }
            case MUSHROOM, PUFF -> {
                Color stem = new Color(214, 204, 184), dark = new Color(150, 138, 124);
                int n = wide > 12 ? 2 : 1;
                for (int i = 0; i < n; i++) stub(left + (int) Math.round(low + (n == 1 ? 0 : (i - 0.5) * wide * 0.4) - 1) * dot, top + (ground - i) * dot, 3, 3 + r.nextInt(2), 0, dark, stem, stem, new Color(250, 246, 232));
                shadow[2] = n == 1 ? 6 : (int) (wide * 0.4) + 6;
            }
            case BUSH -> {                                                           // a few twigs, and low shoots around them
                double span = Math.max(7, Math.min(16, wide * 0.6));
                for (int c = 0; c < span; c += 2 + r.nextInt(2)) {
                    double d = Math.abs(c + 0.5 - span / 2) / (span / 2);
                    stub(left + (int) Math.round(low - span / 2 + c) * dot, top + (ground - (d < 0.6 ? 1 + r.nextInt(2) : r.nextInt(2))) * dot, 1, 2 + r.nextInt(2), d < 0.3 ? 0 : c < span / 2 ? -1 : 1, own[0], own[1], own[2], own[2]);
                }
                int twigs = span > 11 ? 4 : 3;
                for (int i = 0; i < twigs; i++) {
                    double at = low + ((i + 0.5) / twigs - 0.5) * span * 0.75;
                    boolean thick = i == twigs / 2 || r.nextInt(3) == 0;
                    stub(left + (int) Math.round(at - (thick ? 1 : 0.5)) * dot, top + (ground - 1 + i % 2) * dot, thick ? 2 : 1, 3 + r.nextInt(3), 0, WOOD_DARK, WOOD, WOOD, CUT_WOOD);
                }
                shadow[2] = (int) span + 3;
            }
            default -> {
                boolean stems = kind.nature() == Plants.Nature.FLOWER || kind.nature() == Plants.Nature.SEEDS;
                double span = kind.id().equals("blades") ? 4 : Math.max(stems ? 4 : 5, Math.min(12, wide * 0.7));
                for (double c = 0; c < span; c += (stems ? 2 : 1) + r.nextInt(2)) {
                    double side = (c + 0.5 - span / 2) / (span / 2);
                    stub(left + (int) Math.round(low - span / 2 + c) * dot, top + (ground - (Math.abs(side) < 0.6 ? r.nextInt(3) : r.nextInt(2))) * dot, 1, Math.abs(side) < 0.6 ? 3 + r.nextInt(3) : 3 + r.nextInt(2),
                        side < -0.4 ? -1 : side > 0.4 ? 1 : 0, own[0], own[1], own[2], CUT);
                }
                shadow[2] = (int) span + 1;
            }
        }
    }

    /** One stub that stands on the row y; a leaning one ends a dot further to that side. */
    private void stub(int x, int y, int w, int h, int lean, Color dark, Color body, Color old, Color fresh) {
        int tip = Math.abs(lean) == 1 ? lean * dot : 0;
        if (burnt) {
            dark = COAL_DARK;
            body = COAL;
            old = (x / dot + h) % 3 == 0 ? ASH : COAL;
            fresh = EMBER;
        }
        parts.add(new Part(x, y - dot, w * dot, dot, dark, null));
        if (h > 2) parts.add(new Part(x, y - (h - 1) * dot, w * dot, (h - 2) * dot, body, null));
        parts.add(new Part(x + tip, y - h * dot, w * dot, dot, old, fresh));
    }

    /** Dark, middle and light of its leaves, without the flowers. */
    private static Color[] colorsOf(Plants.Look look, Color tint) {
        if (look.stubs == null) look.stubs = colorsOf(look);
        Color[] out = look.stubs.clone();
        if (tint != null) for (int i = 0; i < out.length; i++) out[i] = new Color(out[i].getRed() * tint.getRed() / 255, out[i].getGreen() * tint.getGreen() / 255, out[i].getBlue() * tint.getBlue() / 255);
        return out;
    }

    private static Color[] colorsOf(Plants.Look look) {
        List<int[]> seen = new ArrayList<>(), green = new ArrayList<>();         // those that are really green go first
        Sprite.beginPixelBatch();
        try {
            for (Plants.Leaf l : look.leaves) {
                if (l.head() || l.picture().isHeadless()) continue;
                Sprite p = l.picture();
                for (int y = 0; y < p.getHeight(); y += Plants.DOT) for (int x = 0; x < p.getWidth(); x += Plants.DOT) {
                    int c = p.getRGB(x, y), red = c >> 16 & 255, leaf = c >> 8 & 255, blue = c & 255;
                    if (c >>> 24 < 128) continue;
                    int[] one = { red * 3 + leaf * 6 + blue, red, leaf, blue };
                    if (leaf >= red * 0.8 && leaf >= blue * 1.15) green.add(one);
                    seen.add(one);
                }
            }
        } finally {
            Sprite.endPixelBatch();
        }
        if (green.size() > 9) seen = green;
        if (seen.isEmpty()) seen.add(new int[] { 0, 88, 130, 60 });
        seen.sort((a, b) -> a[0] - b[0]);
        Color[] out = new Color[3];
        double[] at = { 0.15, 0.5, 0.8 };
        for (int i = 0; i < 3; i++) {
            int[] c = seen.get((int) (at[i] * (seen.size() - 1)));
            out[i] = new Color(c[1], c[2], c[3]);
        }
        return out;
    }

    private static Color mix(Color a, Color b, float k) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * k), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * k), Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * k));
    }

    /** x, y is the place of the plant on the screen. */
    void drawShadow(GdxRenderer g2, int x, int y) {
        if (shadow != null) entity.GroundShadow.oval(g2, x + shadow[0], y + shadow[1], shadow[2], 0, dot, 0.55f);
    }

    void draw(GdxRenderer g2, int x, int y, int now) {
        float fresh = Math.round(Math.max(0f, 1f - Math.max(0, now - cutAt) / (burnt ? FRESH * 0.35f : FRESH)) * 5) / 5f;  // in a few steps
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            g2.drawBlock(x + p.x, y + p.y, p.w, p.h, p.fresh == null || fresh == 0f ? p.color : mix(p.color, p.fresh, fresh * 0.8f));
        }
    }
}
