package environment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_LeafPile;
import tile.IT_Prop;
import tile.Plants;
import tile.TileManager;
import tile.interactiveTile;

/**
 * Leaves on the ground: a few under every tree that has some, and the piles of the map editor. Whoever runs through them
 * makes them fly, and the wind takes them along. They are back in their place when the player comes to the map again.
 */
public final class FallenLeaves {

    // '#' in the colour of the leaf, 'o' darker. One sign is an art pixel of the tiles.
    private static final String[][] SHAPES = { {"#.", "#o"}, {"##", ".o"}, {"#o"}, {"##o"}, {".#", "#."}, {"#", "o"} };
    private static final int MOST_IN_AIR = 260;

    private final GamePanel gp;
    private final Map<Entity, Heap> heaps = new IdentityHashMap<>();
    private final Random random = new Random();
    private int inAir;

    /** The leaves of one tree or pile. */
    private static final class Heap {
        int x, y, crackled = -100;
        Leaf[] leaves;
        boolean pile;
    }

    /** One leaf: x and y on the ground, z above it. */
    final class Leaf {
        float x, y, z, vx, vy, vz, phase;
        int shape, age, sinks = -1;
        boolean flies, gone;
        Color light, dark;

        /** Something hits it from this side. */
        void fly(double wx, double wy, float hard) {
            if (gone || flies && age < 12 || !flies && inAir >= MOST_IN_AIR) return;
            float v = hard * (1.1f + random.nextFloat() * 1.5f);
            double turn = (random.nextFloat() - 0.5) * 1.3, cos = Math.cos(turn), sin = Math.sin(turn);
            vx = (float) (wx * cos - wy * sin) * v;
            vy = (float) (wx * sin + wy * cos) * v * 0.7f;
            vz = 0.7f + hard * (0.6f + random.nextFloat() * 1.4f);
            if (!flies) inAir++;
            flies = true;
            age = 0;
        }

        private void move(float wind) {
            age++;
            vz = Math.max(-0.42f, vz - 0.075f);                       // it does not fall, it sinks
            vx = vx * 0.96f + wind * 0.09f;
            vy *= 0.95f;
            x += vx + (z > 3 ? (float) Math.sin(phase + age * 0.12) * 0.5f : 0f);
            y += vy;
            z += vz;
            if (z > 0) return;
            z = 0;
            flies = false;
            inAir--;
            int col = (int) x / gp.tileSize, row = (int) y / gp.tileSize;
            if (!onMap(x, y)) gone = true;
            else if (gp.weather.isWater(col, row)) sinks = 0;
        }
    }

    public FallenLeaves(GamePanel gp) { this.gp = gp; }

    /** The next map, or this one again: all lie where they always do. */
    public void clear() {
        heaps.clear();
        inAir = 0;
    }

    private boolean onMap(float x, float y) {
        return x >= 0 && y >= 0 && x < gp.tileM.currentMapCols * gp.tileSize && y < gp.tileM.currentMapRows * gp.tileSize;
    }

    // ── Where they lie ───────────────────────────────────────────────────────

    private boolean mayHaveSome(interactiveTile t) {
        return (t instanceof IT_Prop || t instanceof IT_LeafPile) && gp.isEntityInViewport(t, gp.tileSize * 8);
    }

    private Heap of(interactiveTile t) {
        Heap h = heaps.get(t);
        if (h != null && h.x == t.worldX && h.y == t.worldY) return h;
        if (h != null) for (Leaf l : h.leaves) if (l.flies) inAir--;
        Leaf[] leaves = t instanceof IT_LeafPile p ? pile(p) : t instanceof IT_Prop p && p.leafColor() != null ? under(p) : null;
        if (leaves == null) return null;
        h = new Heap();
        h.x = t.worldX;
        h.y = t.worldY;
        h.leaves = leaves;
        h.pile = t instanceof IT_LeafPile;
        heaps.put(t, h);
        return h;
    }

    private static Random seed(Entity e) { return new Random(e.worldX * 73856093L ^ e.worldY * 19349663L); }

    /** A few in front of the tree and beside it, on grass only. */
    private Leaf[] under(IT_Prop tree) {
        if (gp.eManager.isIndoors()) return new Leaf[0];
        Random r = seed(tree);
        int ts = gp.tileSize, wide = tree.artBounds().width;
        List<Leaf> out = new ArrayList<>();
        for (int i = Math.max(9, Math.min(26, wide * 7 / ts)) + r.nextInt(6); i > 0; i--) {
            double a = r.nextDouble() * 2 * Math.PI, far = 0.45 + 0.55 * r.nextDouble(), down = Math.sin(a);
            Leaf l = leaf(r, r.nextInt(3) == 0 ? turning(tree.leafColor()) : tree.leafColor(), tree.worldX + ts / 2 + Math.cos(a) * far * wide * 0.76, tree.worldY + ts * 0.95 + down * far * wide * (down < 0 ? 0.14 : 0.42));
            int col = (int) l.x / ts, row = (int) l.y / ts;
            if (!onMap(l.x, l.y) || gp.weather.isWater(col, row) || gp.tileM.groundAt(col, row) != TileManager.Ground.GRASS
                || gp.cChecker.hitsWall(new Rect((int) l.x - 3, (int) l.y - 3, 10, 8))) continue;
            out.add(l);
        }
        return sorted(out);
    }

    private Leaf[] pile(IT_LeafPile p) {
        Random r = seed(p);
        int ts = gp.tileSize, dot = dot();
        double rx = (p.big() ? 10.5 : 5.5) * dot, ry = (p.big() ? 4.5 : 2.6) * dot, up = (p.big() ? 3 : 2) * dot;
        List<Leaf> out = new ArrayList<>();
        for (int i = p.big() ? 150 : 56; i > 0; i--) {
            double x, y;
            do {
                x = r.nextDouble() * 2 - 1;
                y = r.nextDouble() * 2 - 1;
            } while (x * x + y * y > 1);
            Leaf l = leaf(r, p.color(), p.worldX + ts / 2 + x * rx, p.worldY + ts * 0.8 + y * ry);
            l.z = (float) ((1 - x * x - y * y) * up);                  // lies on others
            out.add(l);
        }
        return sorted(out);
    }

    private static Leaf[] sorted(List<Leaf> l) {
        l.sort((a, b) -> Float.compare(a.y, b.y));
        return l.toArray(new Leaf[0]);
    }

    private Leaf leaf(Random r, Color c, double x, double y) {
        Leaf l = new Leaf();
        l.x = (float) x;
        l.y = (float) y;
        l.shape = r.nextInt(SHAPES.length);
        l.phase = r.nextFloat() * 6.28f;
        float bright = 0.82f + r.nextInt(4) * 0.12f;
        boolean dry = r.nextInt(5) == 0;
        l.light = shade(c, bright, dry);
        l.dark = shade(c, bright * 0.66f, dry);
        return l;
    }

    /** On its way to yellow and brown. */
    private static Color turning(Color c) { return new Color((c.getRed() + 3 * 226) / 4, (c.getGreen() + 3 * 142) / 4, (c.getBlue() + 3 * 48) / 4); }

    private static final Map<Integer, Color> SHADES = new HashMap<>();

    private static Color shade(Color c, float k, boolean dry) {
        int r = Math.min(255, (int) (c.getRed() * k * (dry ? 1.12f : 1f))), g = Math.min(255, (int) (c.getGreen() * k * (dry ? 0.9f : 1f))),
            b = Math.min(255, (int) (c.getBlue() * k * (dry ? 0.8f : 1f)));
        return SHADES.computeIfAbsent(r << 16 | g << 8 | b, v -> new Color(r, g, b));
    }

    private int dot() { return Math.max(1, (int) Math.round(gp.scale)) * 2; }

    // ── What happens to them ─────────────────────────────────────────────────

    /** Every leaf that may be this near. */
    void each(double x, double y, double reach, Consumer<Leaf> what) {
        double far = reach + gp.tileSize * 5;
        for (Heap h : heaps.values()) {
            if (Math.abs(h.x - x) > far || Math.abs(h.y - y) > far) continue;
            for (Leaf l : h.leaves) if (!l.gone) what.accept(l);
        }
    }

    public void update() {
        List<Plants.Feet> walkers = Plants.walkers(gp);
        for (interactiveTile t : gp.iTile) {
            if (!mayHaveSome(t)) continue;
            Heap h = of(t);
            if (h == null) continue;
            float wind = gp.weather.leanPlants(h.x, h.y);
            boolean gust = Math.abs(wind) > 0.42f;
            for (Leaf l : h.leaves) {
                if (l.gone) continue;
                if (l.flies) l.move(wind);
                else if (l.sinks >= 0 && ++l.sinks > 200) l.gone = true;
                else if (gust && random.nextInt(h.pile ? 900 : 300) == 0) l.fly(Math.signum(wind), 0.1, 0.5f);
            }
            for (Plants.Feet f : walkers) if (f.speed() > 0.5) walked(h, f);
        }
    }

    /** Slow feet move only a few, a dash all of them. */
    private void walked(Heap h, Plants.Feet f) {
        Rect at = f.at();
        int ts = gp.tileSize, cx = at.x + at.width / 2, cy = at.y + at.height;
        if (Math.abs(cx - h.x) > ts * 5 || Math.abs(cy - h.y) > ts * 5) return;
        double fast = f.speed();
        int under = 0, wide = fast > 8 ? 34 : 20;
        float chance = fast > 8 ? 0.8f : fast > 4.5 ? 0.09f : 0.03f, hard = fast > 8 ? 1.2f : fast > 4.5 ? 0.6f : 0.35f;
        for (Leaf l : h.leaves) {
            if (l.gone || l.flies || Math.abs(l.x - cx) > wide || Math.abs(l.y - cy) > wide * 0.7f) continue;
            under++;
            if (random.nextFloat() < chance) l.fly(f.vx() / fast + (l.x - cx) / wide * 0.6, f.vy() / fast + (l.y - cy) / wide * 0.6, hard);
        }
        if (under < 4 || gp.ticks() - h.crackled < 17) return;
        h.crackled = gp.ticks();
        gp.stirring.rustle(Plants.Rustle.LEAVES, f, h.x);
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    /** Those that lie: under everybody, and the shadows of the others. */
    public void drawGround(GdxRenderer g2) {
        if (gp.mapEditor.isActive() && gp.ticks() % 40 == 0) clear();  // the ground may be another now
        for (interactiveTile t : gp.iTile) {
            if (!mayHaveSome(t)) continue;
            Heap h = of(t);
            if (h == null) continue;
            if (t instanceof IT_LeafPile p) p.lies();
            for (Leaf l : h.leaves) {
                if (l.gone) continue;
                if (l.flies) shadow(g2, l);
                else draw(g2, l, dot(), l.sinks < 0 ? 1f : 1f - l.sinks / 200f);
            }
        }
        g2.setAlpha(1f);
    }

    /** Those in the air. */
    public void drawInAir(GdxRenderer g2) {
        if (inAir <= 0) return;
        for (Heap h : heaps.values()) for (Leaf l : h.leaves) if (l.flies && !l.gone) draw(g2, l, dot() / 2, 1f);
        g2.setAlpha(1f);
    }

    /** A pile that is not on the map yet, at the mouse of the editor. */
    public void drawLoose(GdxRenderer g2, IT_LeafPile p) {
        for (Leaf l : pile(p)) draw(g2, l, dot(), 0.8f);
        g2.setAlpha(1f);
    }

    private void shadow(GdxRenderer g2, Leaf l) {
        int dot = dot(), x = Math.floorDiv(Math.round(l.x), dot) * dot - gp.viewLeft(), y = Math.floorDiv(Math.round(l.y), dot) * dot - gp.viewTop();
        g2.setAlpha(0.22f);
        g2.setColor(Color.BLACK);
        g2.fillRect(x, y, dot, dot);
    }

    private void draw(GdxRenderer g2, Leaf l, int step, float alpha) {
        int dot = dot(), x = Math.floorDiv(Math.round(l.x), step) * step - gp.viewLeft(), y = Math.floorDiv(Math.round(l.y - l.z), step) * step - gp.viewTop();
        if (x < -dot * 3 || y < -dot * 3 || x > gp.screenWidth / gp.viewZoom + dot || y > gp.screenHeight / gp.viewZoom + dot) return;
        g2.setAlpha(alpha);
        String[] rows = SHAPES[l.flies ? (l.shape + l.age / 7) % SHAPES.length : l.shape];
        for (int r = 0; r < rows.length; r++) for (int c = 0; c < rows[r].length(); c++) {
            char ch = rows[r].charAt(c);
            if (ch == '.') continue;
            g2.setColor(ch == 'o' ? l.dark : l.light);
            g2.fillRect(x + c * dot, y + r * dot, dot, dot);
        }
    }
}
