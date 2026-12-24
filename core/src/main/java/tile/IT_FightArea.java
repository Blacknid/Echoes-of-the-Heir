package tile;

import java.util.ArrayList;
import java.util.List;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import map.Ambush;

/**
 * A place, not to be seen, whose monsters must all be beaten to send the signal. They stay in it. Some may stand there from
 * the beginning, others crawl out of ink once the player is inside, in one or more waves. The fight goes on while the player
 * is inside; gates that are open at first are shut that long.
 */
public class IT_FightArea extends interactiveTile {

    private static final int LEFT = 90, BREATH = 50;               // ticks outside until all begins anew; between two waves

    public final String signal;
    private final Rect area;
    private final String monster;
    private final int count, waves;
    private final Ambush ambush;
    private List<Entity> fighters;
    private boolean running;
    private int wave, outside, breath;

    /** @param count so many of {@code monster} come in each wave; 0: only those that stand there already */
    public IT_FightArea(GamePanel gp, int worldX, int worldY, int w, int h, String signal, String monster, int count, int waves) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.signal = signal;
        this.monster = monster;
        this.count = monster.isBlank() ? 0 : Math.max(0, count);
        this.waves = Math.max(1, waves);
        area = new Rect(worldX, worldY, w, h);
        ambush = new Ambush(gp);
        solidArea.setBounds(0, 0, 0, 0);
    }

    /** @return whether they fight right now */
    public boolean tick() {
        if (!signal.isEmpty() && gp.eHandler.isMarked(signal)) return running = false;
        if (fighters == null) gather();
        if (count == 0 && fighters.isEmpty()) return false;        // there is nobody to beat
        boolean any = false;
        for (Entity m : gp.monster) any |= m != null && m.alive && !m.dying && fighters.contains(m);
        Rect a = gp.player.solidArea;
        int x = gp.player.worldX + a.x, y = gp.player.worldY + a.y;
        boolean inside = gp.player.life > 0 && area.contains(x + a.width / 2, y + a.height / 2);
        boolean whole = inside && area.contains(x, y) && area.contains(x + a.width, y + a.height);
        if (count > 0) return waves(any, inside, whole);
        if (any) return running = running ? inside : whole;
        running = false;
        gp.eHandler.secrets.send(signal);
        return false;
    }

    private boolean waves(boolean any, boolean inside, boolean whole) {
        if (wave == 0) {
            if (whole) next();
            return running = wave > 0;
        }
        outside = inside ? 0 : outside + 1;
        if (gp.player.life <= 0 || outside > LEFT) {               // it begins anew when they come back
            reset();
            return false;
        }
        ambush.tick();
        if (any || !ambush.isOver()) return true;
        if (wave < waves) {
            if (++breath > BREATH) next();
            return true;
        }
        running = false;
        gp.eHandler.secrets.send(signal);
        return false;
    }

    private void next() {
        wave++;
        breath = outside = 0;
        ambush.start(monster, count, area, true);
        if (waves > 1) gp.ui.addMessage("Wave " + wave + " / " + waves, new gfx.Color(255, 223, 122), 120);
    }

    private void reset() {
        ambush.vanish();
        wave = breath = outside = 0;
        running = false;
    }

    @Override public String signal() { return signal; }
    @Override public void unsolved() {
        reset();
        fighters = null;
    }

    public void drawPuddles(GdxRenderer g2) { ambush.draw(g2); }

    private void gather() {
        fighters = new ArrayList<>();
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying || ambush.has(m) || !area.contains(m.getCenterX(), m.getCenterY())) continue;
            fighters.add(m);
            if (m.confinementZone == null) m.confinementZone = new Rect(area.x, area.y, area.width, area.height);
        }
    }

    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(area.x, area.y, area.width, area.height); }
}
