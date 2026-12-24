package map;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import entity.Bits;
import entity.Entity;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;

/** Monsters that crawl out of ink, one after the other, on free ground in a box. Fight areas and cracked walls send them. */
public final class Ambush {

    private static final int PAUSE = 22, GIVE_UP = 240;            // ticks between two; so long without any room, and one fewer comes

    private final GamePanel gp;
    private final Random random = new Random();
    private final List<Entity> out = new ArrayList<>();            // those that have come
    private final List<int[]> puddles = new ArrayList<>();         // {col, row, ticks left}
    private String monster = "";
    private Rect area = new Rect();
    private boolean stay;
    private int owed, wait, stuck;

    public Ambush(GamePanel gp) { this.gp = gp; }

    /** @param stay they do not leave the box */
    public void start(String monster, int count, Rect area, boolean stay) {
        this.monster = monster;
        this.area = area;
        this.stay = stay;
        owed = count;
        wait = 0;
        stuck = 0;
        out.clear();
        puddles.clear();
    }

    public void tick() {
        out.removeIf(m -> !isThere(m));
        for (int i = puddles.size() - 1; i >= 0; i--) {
            int[] p = puddles.get(i);
            if (p[2] > 1) p[2]--;
            else if (crawlsOut(p)) puddles.remove(i);
        }
        if (owed <= 0 || --wait > 0) return;
        int[] at = place();
        if (at == null) {
            if (++stuck < GIVE_UP) return;
            System.out.println("[Ambush] no room for " + monster + " at " + area.x / gp.tileSize + "," + area.y / gp.tileSize);
            stuck = 0;
        } else {
            puddles.add(new int[] { at[0], at[1], EventHandler.PUDDLE_TICKS });
            wait = PAUSE;
        }
        owed--;
    }

    private boolean isThere(Entity m) {
        if (!m.alive || m.dying) return false;
        for (Entity e : gp.monster) if (e == m) return true;
        return false;
    }

    /** All have come, and all are beaten. */
    public boolean isOver() { return owed <= 0 && puddles.isEmpty() && out.isEmpty(); }

    public boolean has(Entity m) { return out.contains(m); }

    /** Back into the ink. */
    public void vanish() {
        for (Entity m : out) for (int i = 0; i < gp.monster.length; i++) if (gp.monster[i] == m) {
            Bits.dust(gp, m.getCenterX(), m.getCenterY(), 6);
            gp.monster[i] = null;
        }
        out.clear();
        puddles.clear();
        owed = 0;
    }

    private boolean crawlsOut(int[] p) {
        for (int i = 0; i < gp.monster.length; i++) {
            if (gp.monster[i] != null) continue;
            Entity m = gp.mapObjectLoader.createMonsterByName(monster, p[0], p[1]);
            if (m == null) return true;
            if (stay) m.confinementZone = new Rect(area.x, area.y, area.width, area.height);
            gp.monster[i] = m;
            out.add(m);
            m.generateParticle(m, m);
            gp.playSE(audio.SFX.SPLAT, 0.6f, 0.8f);
            return true;
        }
        return false;                                              // too many already: it waits
    }

    /** A free tile: at first some way off the hero, otherwise any that they do not stand on. */
    private int[] place() {
        int ts = gp.tileSize, c0 = Math.floorDiv(area.x + ts / 2, ts), r0 = Math.floorDiv(area.y + ts / 2, ts);
        int cols = Math.max(1, (area.x + area.width - ts / 2) / ts - c0 + 1), rows = Math.max(1, (area.y + area.height - ts / 2) / ts - r0 + 1);
        for (int far = 3; far >= 1; far--) {
            List<int[]> free = new ArrayList<>();
            for (int c = c0; c < c0 + cols; c++) for (int r = r0; r < r0 + rows; r++) if (isFree(c, r, far)) free.add(new int[] { c, r });
            if (!free.isEmpty()) return free.get(random.nextInt(free.size()));
        }
        return null;
    }

    private boolean isFree(int col, int row, int far) {
        int ts = gp.tileSize, x = col * ts, y = row * ts, mx = x + ts / 2, my = y + ts / 2;
        Rect feet = gp.player.ground(), all = new Rect(x + 10, y + 10, ts - 20, ts - 14);
        if (Math.hypot(feet.x + feet.width / 2 - mx, feet.y + feet.height / 2 - my) < far * ts * 0.9) return false;
        if (gp.eHandler.isWaterThere(all) || gp.weather.isWater(col, row) || !gp.cChecker.isFree(all)) return false;
        if (gp.climb.at(mx, my) != Climb.NONE) return false;
        for (int[] p : puddles) if (p[0] == col && p[1] == row) return false;
        Heights h = gp.eHandler.secrets.heights;
        return h.at(mx, my) == h.at(feet.x + feet.width / 2, feet.y + feet.height / 2);
    }

    public void draw(GdxRenderer g2) { for (int[] p : puddles) EventHandler.drawPuddle(gp, g2, p[0], p[1], p[2]); }
}
