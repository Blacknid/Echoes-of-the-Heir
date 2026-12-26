package environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/**
 * Small things floating in the air of a map: pollen, spores, ash and so on, each a few art pixels big.
 * Chosen per map with the {@code particles} property in Tiled, several separated by commas. To add a
 * kind, add it to {@link Kind}.
 */
public final class AmbientParticles {

    private enum When { ALWAYS, DAY }

    /** Sizes in art pixels, speeds in art pixels per second. */
    private enum Kind {
        //      count size  width   right  down   sway  wind  alpha  glow   when
        POLLEN (40,  1, 2,  1, 2,    3f,   -2f,   5f,  6f,  0.95f, false, When.DAY,    new Color(255, 252, 205), new Color(255, 232, 120)),
        PETALS (12,  1, 1,  2, 2,    9f,    8f,   8f, 12f,  0.95f, false, When.DAY,    new Color(255, 175, 200), new Color(255, 225, 235)),
        SPORES (44,  1, 3,  1, 3,    1f,   -5f,   6f,  0f,  0.85f, true,  When.ALWAYS, new Color(90, 235, 215), new Color(120, 200, 255), new Color(185, 125, 255)),
        ASH    (32,  1, 1,  1, 2,   -5f,   13f,   7f, 10f,  0.60f, false, When.ALWAYS, new Color(190, 200, 225), new Color(125, 135, 165)),
        MIST   (26,  3, 6, 30, 64,   5f,    0f,   2f,  3f,  0.30f, false, When.ALWAYS, new Color(205, 230, 225)),
        DUST   (22,  1, 1,  1, 1,    2f,    1.5f, 4f,  0f,  0.70f, false, When.ALWAYS, new Color(255, 240, 210)),
        EMBERS (26,  1, 2,  1, 2,    3f,  -16f,   9f,  0f,  0.90f, true,  When.ALWAYS, new Color(255, 150, 60), new Color(255, 95, 50)),
        // leaves, and what they become while the Withered Tree changes
        LEAVES (26,  3, 3,  4, 4,    7f,   14f,  13f, 12f,  0.95f, false, When.ALWAYS, new Color(186, 200, 84), new Color(132, 158, 62), new Color(222, 214, 112)),
        AUTUMN (40,  3, 3,  4, 4,    8f,   16f,  14f, 12f,  0.95f, false, When.ALWAYS, new Color(242, 158, 56), new Color(214, 104, 44), new Color(250, 204, 96)),
        BLIGHT (60,  3, 3,  4, 4,    9f,   19f,  15f, 14f,  0.95f, false, When.ALWAYS, new Color(150, 32, 62), new Color(96, 22, 54), new Color(206, 58, 74));

        final int count, minH, maxH, minW, maxW;
        final float right, down, sway, wind, alpha;
        final boolean glow; // shines in the dark; the others darken with the map
        final When when;
        final Color[] colors;

        Kind(int count, int minH, int maxH, int minW, int maxW, float right, float down, float sway, float wind,
             float alpha, boolean glow, When when, Color... colors) {
            this.count = count;
            this.minH = minH;
            this.maxH = maxH;
            this.minW = minW;
            this.maxW = maxW;
            this.right = right;
            this.down = down;
            this.sway = sway;
            this.wind = wind;
            this.alpha = alpha;
            this.glow = glow;
            this.when = when;
            this.colors = colors;
        }

        boolean isLeaf() { return ordinal() >= LEAVES.ordinal(); }
    }

    private static final class Speck {
        Kind kind;
        Color color;
        int w, h;
        float x, y;             // world position
        float pace, phase, blink;
        int age;                // of a guest
        float driftX, driftY;
    }

    private static final int GUEST = 200;  // ticks that something from the next place floats here
    private final List<Speck> guests = new ArrayList<>();

    /** One of these comes in from there, see {@link map.ExitSense}. dx, dy: away from the exit. */
    public void leak(String names, gfx.geom.Rect from, int dx, int dy) {
        String[] all = names.split(",");
        try {
            Speck s = make(Kind.valueOf(all[random.nextInt(all.length)].trim().toUpperCase()));
            if (s.kind == Kind.MIST) {
                s.w = 12 + random.nextInt(16);
                s.h = 3;
            }
            s.x = from.x + random.nextFloat() * from.width - (dx < 0 ? 0 : s.w * (float) gp.scale / 2);
            s.y = from.y + random.nextFloat() * from.height - 24;
            float push = 14f + random.nextFloat() * 16f;
            s.driftX = dx * push + (random.nextFloat() - 0.5f) * 8f;
            s.driftY = dy * push + (random.nextFloat() - 0.5f) * 8f;
            guests.add(s);
        } catch (IllegalArgumentException e) { /* said when that map is loaded */ }
    }

    private static final int MARGIN = 128; // screen pixels around the view they also live in, wider than any of them

    private final GamePanel gp;
    private final Random random = new Random();
    private final List<Speck> specks = new ArrayList<>();
    private int ticks = 0;

    public AmbientParticles(GamePanel gp) { this.gp = gp; }

    /** The kinds of the map just loaded, e.g. "pollen, petals"; null for none. */
    private String asked;
    /** What was set last. */
    public String asked() { return asked; }

    public void set(String names) {
        asked = names;
        specks.clear();
        guests.clear();
        also = null;
        add(names);
    }

    private Kind also;

    /** One kind more until the map changes, or another one is called for; what is in the air changes in the wind, not all at once. */
    public void also(String name) {
        Kind before = also;
        also = Kind.valueOf(name.toUpperCase());
        if (before != null) specks.removeIf(s -> s.kind == before);
        add(name);
    }

    private void add(String names) {
        if (names == null) return;
        for (String name : names.split(",")) {
            if (name.isBlank()) continue;
            try {
                Kind kind = Kind.valueOf(name.trim().toUpperCase());
                for (int i = 0; i < kind.count; i++) specks.add(make(kind));
            } catch (IllegalArgumentException e) {
                System.out.println("MapObjectLoader: unknown particles '" + name.trim() + "'");
            }
        }
    }

    private Speck make(Kind k) {
        Speck s = new Speck();
        s.kind = k;
        s.color = k.colors[random.nextInt(k.colors.length)];
        s.w = k.minW + random.nextInt(k.maxW - k.minW + 1);
        s.h = k.maxW <= 3 ? Math.max(k.minH, Math.min(s.w, k.maxH)) : k.minH + random.nextInt(k.maxH - k.minH + 1);
        s.x = random.nextFloat() * 8192; // anywhere: drawing brings it into view
        s.y = random.nextFloat() * 8192;
        s.pace = 0.6f + random.nextFloat() * 0.8f;
        s.phase = random.nextFloat() * 6.28f;
        s.blink = 0.4f + random.nextFloat() * 0.9f;
        return s;
    }

    public void update() {
        ticks++;
        float step = (float) gp.scale / 60f, t = ticks / 60f;
        guests.removeIf(s -> ++s.age > GUEST);
        for (Speck s : guests) {
            s.x += s.driftX * step;
            s.y += s.driftY * step;
            move(s, step, t);
        }
        for (Speck s : specks) move(s, step, t);
    }

    private void move(Speck s, float step, float t) {
        Kind k = s.kind;
        float windX = 0f, windY = 0f;
        if (k.wind > 0f && gp.windField != null) {
            windX = gp.windField.sampleX((int) s.x, (int) s.y) * k.wind;
            windY = gp.windField.sampleY((int) s.x, (int) s.y) * k.wind;
        }
        s.x += (k.right * s.pace + windX + (float) Math.sin(t * s.blink + s.phase) * k.sway) * step;
        s.y += (k.down * s.pace + windY + (float) Math.cos(t * s.blink * 0.7f + s.phase) * k.sway * 0.4f) * step;
    }

    public void draw(GdxRenderer g2) {
        if (specks.isEmpty() && guests.isEmpty()) return;
        float dark = Math.min(1f, gp.eManager.lastDarkness), t = ticks / 60f;
        float day = "lush".equals(tile.SecretArt.placeOf(gp)) ? 1f : Math.max(0f, 1f - dark / 0.4f); // there the light always falls in
        int px = Math.max(1, (int) Math.round(gp.scale)), left = gp.viewLeft(), top = gp.viewTop();
        int w = gp.screenWidth + MARGIN * 2, h = gp.screenHeight + MARGIN * 2;
        for (int i = 0; i < specks.size() + guests.size(); i++) {
            boolean guest = i >= specks.size();
            Speck s = guest ? guests.get(i - specks.size()) : specks.get(i);
            Kind k = s.kind;
            float a = k.alpha * (k.when == When.DAY ? day : 1f);
            if (guest) a = Math.max(a, k == Kind.MIST ? 0f : 0.75f * k.alpha) * Math.min(1f, Math.min(s.age / 20f, (GUEST - s.age) / 70f));
            // Slow twinkle in four steps, so it changes like drawn frames.
            float twinkle = 0.5f + 0.5f * (float) Math.sin(t * s.blink * 2f + s.phase);
            if (k != Kind.MIST && k != Kind.PETALS && !k.isLeaf()) a *= 0.25f + 0.75f * Math.round(twinkle * 3f) / 3f;
            if (a < 0.02f) continue;

            // What leaves one side of the view comes back on the other, so the air is never empty.
            if (!guest) {
                s.x = wrap(s.x, left - MARGIN, w);
                s.y = wrap(s.y, top - MARGIN, h);
            }
            int x = Math.floorDiv((int) s.x, px) * px - left, y = Math.floorDiv((int) s.y, px) * px - top;

            g2.setColor(k.glow ? s.color : dimmed(s.color, dark));
            if (k == Kind.MIST) {
                g2.setAlpha(a);
                for (int row = 0; row < s.h; row++) { // rows of different length, like a drawn wisp
                    int inset = s.w * Math.abs(row * 2 - s.h + 1) / (s.h * 4);
                    g2.fillRect(x + (inset + row) * px, y + row * px, (s.w - inset * 2) * px, px);
                }
                continue;
            }
            if (k.glow) { // a plus-shaped shine around it
                g2.setAlpha(a * 0.28f);
                g2.fillRect(x - px, y, (s.w + 2) * px, s.h * px);
                g2.fillRect(x, y - px, s.w * px, px);
                g2.fillRect(x, y + s.h * px, s.w * px, px);
            }
            g2.setAlpha(a);
            if (k.isLeaf()) { // it turns over while it falls: to one side, flat, to the other, from its edge
                int turn = Math.floorMod((int) (t * s.blink * 3f + s.phase), 4);
                if (turn == 1) {
                    g2.fillRect(x + px, y, 2 * px, px);
                    g2.fillRect(x, y + px, 4 * px, px);
                } else if (turn == 3) g2.fillRect(x + px, y, px, 3 * px);
                else {
                    g2.fillRect(x + (turn == 0 ? 0 : 2 * px), y, 2 * px, px);
                    g2.fillRect(x + (turn == 0 ? px : 0), y + px, 3 * px, px);
                    g2.fillRect(x + (turn == 0 ? 3 * px : 0), y + 2 * px, px, px);
                }
                continue;
            }
            boolean edgeOn = k == Kind.PETALS && twinkle > 0.5f; // petals turn over as they fall
            g2.fillRect(x, y, s.w * px, (edgeOn ? 1 : k == Kind.PETALS ? 2 : s.h) * px);
        }
        g2.setAlpha(1f);
    }

    private static float wrap(float v, float from, float size) {
        float d = (v - from) % size;
        return from + (d < 0 ? d + size : d);
    }

    private static Color dimmed(Color c, float dark) {
        float k = 1f - 0.65f * dark;
        return new Color((int) (c.getRed() * k), (int) (c.getGreen() * k), (int) (c.getBlue() * k));
    }
}
