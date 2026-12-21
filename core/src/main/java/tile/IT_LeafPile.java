package tile;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;

/** A pile of leaves on the ground, a plant of the kind "leaves". {@link environment.FallenLeaves} has its single leaves. */
public final class IT_LeafPile extends interactiveTile {

    private final Plants.Kind kind;
    private boolean lies;

    /** It grows here: below a high bridge, never on it. */
    @Override public boolean isRooted() { return true; }

    public IT_LeafPile(GamePanel gp, int col, int row, Plants.Kind kind) {
        super(gp, col, row);
        this.kind = kind;
        collision = false;
    }

    public boolean big() { return kind.big(); }
    public Color color() { return kind.color(); }

    /** It has just been drawn, with all others that lie on the ground. */
    public void lies() { lies = true; }

    @Override
    public void draw(GdxRenderer g2) {
        if (!lies) gp.fallenLeaves.drawLoose(g2, this);
        lies = false;
    }

    @Override
    public Rect artBounds() {
        int ts = gp.tileSize, w = big() ? ts * 3 / 2 : ts * 3 / 4, h = big() ? ts * 3 / 4 : ts / 2;
        return new Rect(worldX + (ts - w) / 2, worldY + ts * 4 / 5 - h * 3 / 5, w, h);
    }
}
