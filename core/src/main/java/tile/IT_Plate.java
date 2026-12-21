package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A stone plate in the floor. It goes down under the player, a crate, a barrel or a vase; a heavy one only under a big
 * crate. When all plates with the same signal are down at once, the signal is sent and they stay down.
 */
public class IT_Plate extends interactiveTile {

    public final String signal;
    private final boolean heavy;
    private boolean down;
    private int ticks;

    public IT_Plate(GamePanel gp, int col, int row, String signal, boolean heavy) {
        super(gp, col, row);
        this.signal = signal;
        this.heavy = heavy;
    }

    public boolean isDown() { return down; }

    /** Looks what stands on it. Not only near the player: a plate that is down stays so when one walks away. */
    public void sense() {
        boolean solved = !signal.isEmpty() && gp.eHandler.isMarked(signal), now = solved || isPressed();
        if (now != down && ticks > 2 && !solved) gp.playSE(now ? SFX.THUD : SFX.STEP_STONE, now ? 0.55f : 0.8f, now ? 1.5f : 1.2f);
        down = now;
        if (ticks < 3) ticks++;
    }

    private boolean isPressed() {
        if (!heavy && isOn(gp.player)) return true;
        for (interactiveTile t : gp.iTile) if (t instanceof Breakable b && (!heavy || b.isHeavy()) && isOn(b)) return true;
        return false;
    }

    /** The middle of where it stands counts. */
    private boolean isOn(entity.Entity e) {
        Rect a = e.solidArea;
        int x = e.worldX + a.x + a.width / 2 - worldX, y = e.worldY + a.y + a.height / 2 - worldY, rim = gp.tileSize / 16;
        return x >= rim && y >= rim && x < gp.tileSize - rim && y < gp.tileSize - rim && !gp.eHandler.secrets.decks.apart(this, e);
    }

    @Override
    public void drawFlat(GdxRenderer g2) {
        Sprite s = SecretArt.frame(gp, style, "plate", 4, (heavy ? 2 : 0) + (down ? 1 : 0));
        if (s != null) g2.drawImage(s, worldX - gp.viewLeft(), worldY - gp.viewTop(), gp.tileSize, gp.tileSize);
    }

    @Override public void draw(GdxRenderer g2) { if (gp.mapEditor.isActive()) drawFlat(g2); } // what the mouse is about to place
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "plate", 4, heavy ? 2 : 0); }
}
