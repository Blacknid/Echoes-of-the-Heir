package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** Touched, it puts all crates from around it back to where they stood. What was solved stays solved. */
public class IT_ResetStone extends interactiveTile {

    private int glows;

    public IT_ResetStone(GamePanel gp, int col, int row) {
        super(gp, col, row);
        name = "Reset stone";
        verb = "Touch";
        interactRange = gp.tileSize * 3 / 4;
        collision = true;
        int ts = gp.tileSize;
        solidArea.setBounds(ts / 8, ts * 30 / 64, ts * 3 / 4, ts * 28 / 64);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    @Override public boolean isUsable() { return true; }

    @Override
    public void interact() {
        if (glows > 0) return;
        glows = 60;
        gp.playSE(SFX.MEMORY, 0.5f, 1.4f);
        gp.playSE(SFX.SCRAPE, 0.6f, 0.7f);
        gp.eHandler.secrets.resetCrates(worldX + gp.tileSize / 2, worldY + gp.tileSize / 2);
    }

    @Override
    public void update() {
        super.update();
        if (glows > 0) glows--;
    }

    @Override
    public void draw(GdxRenderer g2) {
        SecretArt.stand(g2, this, SecretArt.frame(gp, style, "reset_stone", 2, glows > 0 ? 1 : 0));
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        SecretArt.shadow(g2, this, 19);
    }

    @Override public Rect artBounds() { return SecretArt.bounds(this, portraitSprite()); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "reset_stone", 2, 0); }
}
