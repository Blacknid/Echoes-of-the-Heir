package map;

import java.util.List;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/**
 * What one notices of the next place before going there: its air drifts in and its sounds are heard, a sign
 * tells its name, and who stands still and looks that way sees a little further.
 */
public final class ExitSense {

    /** What is written over an exit. side: where it is, seen from the Heir. */
    public record Sign(String name, boolean open, int side, gfx.geom.Rect box) { }

    private static final Color WARM = new Color(255, 190, 104);
    private static final double AIR = 7, NAME = 3, LOOK = 4, DEEP = 1.4; // tiles
    private static final int STILL = 32, FURTHER = 128;

    private final GamePanel gp;
    private List<WorldGuide.Exit> exits = List.of();
    private String map;
    private WorldGuide.Exit near;
    private double far;                  // tiles to it
    private int side, age, still, wasX, wasY;
    private boolean seen, came;          // came: they have just come this way, and know where it leads
    private Passage.Look look;

    public ExitSense(GamePanel gp) { this.gp = gp; }

    /** Every tick of play. */
    public void update() {
        String here = gp.mapManager.currentMapId;
        if (!here.equals(map) || age++ % 20 == 0) {
            map = here;
            exits = gp.worldGuide.exits();
        }
        Entity me = gp.player;
        still = me.worldX == wasX && me.worldY == wasY ? still + 1 : 0;
        wasX = me.worldX;
        wasY = me.worldY;

        WorldGuide.Exit was = near;
        near = null;
        far = 1000;
        int x = me.getCenterX(), y = me.worldY + gp.tileSize * 5 / 8;
        for (WorldGuide.Exit e : exits) {
            int dx = Math.max(e.box().x, Math.min(e.box().x + e.box().width, x)) - x, dy = Math.max(e.box().y, Math.min(e.box().y + e.box().height, y)) - y;
            double d = Math.hypot(dx, dy) / gp.tileSize;
            if (d >= far) continue;
            far = d;
            near = e;
            side = Math.abs(dx) > Math.abs(dy) ? dx < 0 ? Entity.DIR_LEFT : Entity.DIR_RIGHT : dy < 0 ? Entity.DIR_UP : Entity.DIR_DOWN;
        }
        if (far > NAME + 0.5) came = false;
        if (far > AIR || near == null) {
            near = null;
            gp.ambience.leak(null, 0f);
            return;
        }
        if (was == null || !was.box().equals(near.box()) || age % 60 == 0) {
            seen = gp.travels.visited(near.map());
            look = gp.passage.look(here, near.map(), near);
        }
        float strength = (float) Math.min(1, 1 - (far - 1) / (AIR - 1));
        boolean inside = gp.worldGuide.isIndoors(here) || gp.worldGuide.isIndoors(near.map());
        gp.ambience.leak(gp.worldGuide.ambience(near.map()), strength * (inside ? 0.3f : 0.55f));
        String air = gp.worldGuide.particles(near.map());
        if (!inside && air != null && !air.equals(gp.worldGuide.particles(here)) && Math.random() < strength * 0.45)
            gp.ambientParticles.leak(air, near.box(), -Passage.dx(side), -Passage.dy(side));
    }

    /** Another map, or none: nothing of this one is near any more. */
    void forget() {
        came = true;
        near = null;
        map = null;
        still = 0;
    }

    public Sign sign() {
        if (near == null || came || far > NAME || !gp.mapManager.knows(near.map()) && near.open()) return null;
        return new Sign(seen || gp.worldGuide.isIndoors(near.map()) ? gp.worldGuide.name(near.map()) : "???", near.open(), side, near.box());
    }

    /** How far the camera goes ahead of the Heir, in pixels. */
    public int lookX() { return looks() ? Passage.dx(side) * FURTHER : 0; }
    public int lookY() { return looks() ? Passage.dy(side) * FURTHER : 0; }
    private boolean looks() { return near != null && far < LOOK && !came && still > STILL && gp.player.direction == side && (look == Passage.Look.ROAD || look == Passage.Look.CAVE); }

    /** The Heir gets darker before a cave. */
    float heroShade() {
        if (near == null || look != Passage.Look.CAVE || far > DEEP || gp.passage.isDark(map) || !gp.passage.isDark(near.map())) return 1f;
        return 0.68f + 0.32f * Math.round(far / DEEP * 4) / 4f;
    }

    // ── Light below the doors of houses ──

    private float evening() { return gp.worldGuide.isIndoors(gp.mapManager.currentMapId) ? 0f : gp.eManager.nightLevel(); }
    private boolean isLit(WorldGuide.Exit e) { return e.door() && gp.worldGuide.isIndoors(e.map()); }

    public void addLights(environment.Lightning l) {
        float k = evening();
        if (k > 0.1f) for (WorldGuide.Exit e : exits) if (isLit(e)) l.addLight(e.x(), e.box().y + e.box().height + 6, gp.tileSize * 3 / 2, WARM, 0.3f * k);
    }

    public void drawOnGround(GdxRenderer g2) {
        float k = evening();
        if (k <= 0.1f) return;
        int p = Math.max(1, (int) Math.round(gp.scale)) * 2;
        for (WorldGuide.Exit e : exits) {
            if (!isLit(e)) continue;
            int x = e.x() / p * p - gp.getCamWorldX() + gp.player.screenX, y = (e.box().y + e.box().height) / p * p - gp.getCamWorldY() + gp.player.screenY;
            if (x < -80 || y < -40 || x > gp.screenWidth + 80 || y > gp.screenHeight + 40) continue;
            g2.setColor(WARM);
            int[] half = { 7, 6, 4 };
            for (int row = 0; row < half.length; row++) {
                g2.setAlpha(k * (0.85f - row * 0.3f));
                g2.fillRect(x - half[row] * p, y + row * p, 2 * half[row] * p, p);
            }
        }
        g2.setAlpha(1f);
    }
}
