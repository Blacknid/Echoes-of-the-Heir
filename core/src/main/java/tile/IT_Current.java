package tile;

import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** Water that flows one way: what floats in it drifts along until something stops it or it comes ashore. */
public class IT_Current extends interactiveTile {

    private final Rect area;
    public final Flow flow;

    public IT_Current(GamePanel gp, int worldX, int worldY, int w, int h, int way) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        area = new Rect(worldX, worldY, w, h);
        flow = new Flow(gp, java.util.List.of(area), way);
        solidArea.setBounds(0, 0, 0, 0);
    }

    @Override public void drawFlat(GdxRenderer g2) { flow.draw(g2); }
    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(area.x, area.y, area.width, area.height); }
    @Override public Sprite portraitSprite() { return SecretArt.anywhere("current"); }
}
