package tile;

import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** Sends a beam of light one way, from the start or once its signal has come. The beam itself is in {@link map.Beams}. */
public class IT_Lamp extends interactiveTile {

    /** The signal that lights it; empty: it always shines. */
    public final String after;
    public final int way;

    public IT_Lamp(GamePanel gp, int col, int row, String after, int way) {
        super(gp, col, row);
        this.after = after;
        this.way = way;
        collision = true;
        standsLikeAStone(this, gp.tileSize);
    }

    static void standsLikeAStone(interactiveTile t, int ts) {
        t.solidArea.setBounds(ts * 12 / 64, ts * 26 / 64, ts * 40 / 64, ts * 32 / 64);
        t.solidAreaDefaultX = t.solidArea.x;
        t.solidAreaDefaultY = t.solidArea.y;
    }

    @Override public String signal() { return after; }
    public boolean isOn() { return after.isEmpty() || gp.eHandler.secrets.arrived(after) || gp.eHandler.secrets.isHeld(after); }

    @Override
    public void draw(GdxRenderer g2) {
        SecretArt.stand(g2, this, SecretArt.frame(gp, style, "lamp", 8, way + (isOn() || gp.mapEditor.isActive() ? 4 : 0)));
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        SecretArt.shadow(g2, this, 16);
    }

    @Override public Rect artBounds() { return SecretArt.bounds(this, portraitSprite()); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "lamp", 8, 4); }
}
