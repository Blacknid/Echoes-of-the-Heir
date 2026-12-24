package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** Sends its signal while a beam of light is on it. */
public class IT_Crystal extends interactiveTile implements Presses {

    private final String signal;
    private final int stays;
    private boolean lit;

    public IT_Crystal(GamePanel gp, int col, int row, String signal, int stays) {
        super(gp, col, row);
        this.signal = signal;
        this.stays = stays;
        collision = true;
        IT_Lamp.standsLikeAStone(this, gp.tileSize);
    }

    /**
     * Whether a beam ends on it now.
     * @param after so many statues
     * @param quiet it was so before anybody came
     */
    public void shone(boolean on, int after, boolean quiet) {
        if (on && !lit && !quiet && gp.isEntityInViewport(this, 0)) gp.playSE(SFX.GOT_GEM, 0.55f, Math.max(1.35f, IT_Statue.pitch(after + 1)));
        lit = on;
    }

    @Override public String signal() { return signal; }
    @Override public int stays() { return stays; }
    @Override public boolean isDown() { return lit || stays == 0 && !signal.isEmpty() && gp.eHandler.isMarked(signal); }

    @Override
    public void draw(GdxRenderer g2) {
        SecretArt.stand(g2, this, SecretArt.frame(gp, style, "crystal", 2, isDown() ? 1 : 0));
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        SecretArt.shadow(g2, this, 16);
    }

    @Override public Rect artBounds() { return SecretArt.bounds(this, portraitSprite()); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "crystal", 2, 1); }
}
