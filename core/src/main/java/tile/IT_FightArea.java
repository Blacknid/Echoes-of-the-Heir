package tile;

import java.util.ArrayList;
import java.util.List;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A place, not to be seen, whose monsters must all be beaten to send the signal. They stay in it. The fight goes on while
 * the player is inside; gates that are open at first are shut that long.
 */
public class IT_FightArea extends interactiveTile {

    public final String signal;
    private final Rect area;
    private List<Entity> fighters;
    private boolean running;
    private int waited;

    public IT_FightArea(GamePanel gp, int worldX, int worldY, int w, int h, String signal) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.signal = signal;
        area = new Rect(worldX, worldY, w, h);
        solidArea.setBounds(0, 0, 0, 0);
    }

    /** @return whether they fight right now */
    public boolean tick() {
        if (!signal.isEmpty() && gp.eHandler.isMarked(signal)) return running = false;
        if (fighters == null) gather();
        boolean any = false;
        for (Entity m : gp.monster) any |= m != null && m.alive && !m.dying && fighters.contains(m);
        Rect a = gp.player.solidArea;
        int x = gp.player.worldX + a.x, y = gp.player.worldY + a.y;
        boolean inside = area.contains(x + a.width / 2, y + a.height / 2);
        boolean whole = area.contains(x, y) && area.contains(x + a.width, y + a.height);
        if (any) return running = running ? inside : whole;
        running = false;
        if (fighters.isEmpty() && (!inside || ++waited < 60)) return false; // nobody was ever here: at least look around
        gp.eHandler.secrets.send(signal);
        return false;
    }

    private void gather() {
        fighters = new ArrayList<>();
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying || !area.contains(m.getCenterX(), m.getCenterY())) continue;
            fighters.add(m);
            if (m.confinementZone == null) m.confinementZone = new Rect(area.x, area.y, area.width, area.height);
        }
    }

    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(area.x, area.y, area.width, area.height); }
}
