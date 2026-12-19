package object;

import entity.Entity;
import main.GamePanel;

/** A light without a picture. It can wait for a mark (see {@code EventHandler.mark}) or for somebody to come near. */
public final class LightMarker extends Entity {

    private static final int STEP = 5; // ticks for one tile more or less

    private final GamePanel gp;
    private final int full, near;
    private final String after;
    private int ticks;

    /** @param near tiles; 0 if it does not care who is there */
    public LightMarker(GamePanel gp, int radius, String after, int near) {
        super(gp);
        this.gp = gp;
        this.after = after;
        this.near = near;
        full = radius;
        name = "Light";
        type = TYPE_UTILITY;  // never picked up or interacted with
        lightSource = true;
        lightRadius = after.isBlank() && near == 0 ? radius : 0;
        collision = false;
    }

    public void tick() {
        if (near == 0 && lightRadius == full || ++ticks % STEP != 0) return;
        boolean on = gp.eHandler.isMarked(after)
                && (near == 0 || Math.hypot(worldX - gp.player.worldX, worldY - gp.player.worldY) < near * gp.tileSize);
        int want = on ? full : near > 0 && gp.eHandler.isMarked(after) ? 1 : 0;
        lightRadius += Integer.signum(want - lightRadius);
    }
}
