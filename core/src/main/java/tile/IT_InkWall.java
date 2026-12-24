package tile;

import audio.SFX;
import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/**
 * Living ink that bars the way, one tile of it. Sinks into the ground once its mark is raised (see EventHandler.mark).
 * Put several next to each other for a wider passage; they flow into one another.
 */
public class IT_InkWall extends interactiveTile {

    private static final int P = 4, SINKS = 46; // screen pixels of an art pixel; ticks to go away
    private static final Color RIM = new Color(86, 46, 128), INK = new Color(18, 11, 28), DEEP = new Color(34, 20, 52), SHINE = new Color(168, 116, 226);

    public final String after;
    private int ticks, gone;

    public IT_InkWall(GamePanel gp, int col, int row, String after) {
        super(gp, col, row);
        this.after = after;
        solidArea.setBounds(0, 0, gp.tileSize, gp.tileSize);
        solidAreaDefaultX = solidAreaDefaultY = 0;
        collision = true;
    }

    @Override
    public void update() {
        super.update();
        ticks++;
        if (gone == 0 && gp.eHandler.secrets.arrived(after)) {
            gone = ticks < 5 ? SINKS : 1; // it was open when the game was saved
            if (gone == 1 && gp.isEntityInViewport(this, 0)) gp.playSE(SFX.SPLAT, 0.8f, 0.6f);
        }
        if (gone > 0 && gone < SINKS) gone++;
        if (gone > SINKS / 2) collision = false;
    }

    @Override public String signal() { return after; }
    @Override public void unsolved() {
        gone = 0;
        ticks = 10;
        collision = true;
    }

    private static double wave(double x, double t) { return Math.sin(x * 0.55 + t) + 0.6 * Math.sin(x * 1.3 - t * 1.4) + 0.4 * Math.sin(x * 0.21 + t * 0.5); }

    @Override
    public void draw(GdxRenderer g2) {
        if (gone >= SINKS && !gp.mapEditor.isActive() || !gp.isEntityInViewport(this, gp.tileSize)) return;
        int sx = worldX - gp.getCamWorldX() + gp.player.screenX, sy = worldY - gp.getCamWorldY() + gp.player.screenY;
        double t = ticks / 26.0;
        float stands = 1f - gone / (float) SINKS;
        int first = worldX / P;
        for (int i = 0; i < gp.tileSize / P; i++) {
            int high = (int) Math.round((20 + 2.4 * wave(first + i + worldY / P * 0.37, t)) * stands);
            if (high <= 0) continue;
            int x = sx + i * P, bottom = sy + gp.tileSize, top = bottom - high * P;
            g2.setColor(RIM);
            g2.fillRect(x, top - P, P, P);
            g2.setColor(INK);
            g2.fillRect(x, top, P, high * P);
            int fold = (int) Math.round(6 + 2 * wave((first + i) * 0.8 + 40, t * 0.7));
            g2.setColor(DEEP);
            if (fold < high) g2.fillRect(x, top + fold * P, P, P);
            if ((first + i) % 7 == 3 && high > 8) { // a glint that runs down
                g2.setColor(SHINE);
                g2.fillRect(x, top + (2 + (ticks / 9 + i * 5) % 9) * P, P, P);
            }
        }
    }
}
