package tile;

import environment.Lightning;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * The sun falls through a hole in the roof: a patch of light with an uneven edge on the ground, a beam above it, pollen in it, and the
 * moving shadows of leaves. At night, on maps that have one, it is the moon. The light itself is drawn by {@link environment.LightBeams}.
 */
public final class IT_SunSpot extends interactiveTile {

    public static final int USUAL = 4, MOST = 9;                  // tiles wide
    public static final Color SUN = new Color(255, 240, 176), MOON = new Color(150, 190, 255);
    private static final double LOW = 0.62;                       // one looks at it from the side

    public final int wide;
    public final boolean leaves;

    public IT_SunSpot(GamePanel gp, int col, int row, int wide, boolean leaves) {
        super(gp, col, row);
        this.wide = Math.max(1, Math.min(MOST, wide));
        this.leaves = leaves;
        collision = false;
    }

    /** Its middle on the ground. */
    public int middleX() { return worldX + gp.tileSize / 2; }
    public int middleY() { return worldY + gp.tileSize / 2; }
    /** World pixels from the middle to its side. */
    public int half() { return wide * gp.tileSize / 2; }

    public static float moon(GamePanel gp) { return gp.eManager.nightLevel(); }

    /** How strong it is now: weaker in the rain and at night. */
    public static float strength(GamePanel gp) {
        float rain = gp.eManager.hasDayAndNight() ? gp.eManager.weatherIntensity : 0f;
        return (1f - 0.7f * rain) * (1f - 0.35f * moon(gp));
    }

    public void addLight(Lightning lightning) {
        if (!gp.isEntityInViewport(this, half() + gp.tileSize * 3)) return;
        float m = moon(gp);
        Color c = new Color(Math.round(SUN.getRed() + (MOON.getRed() - SUN.getRed()) * m), Math.round(SUN.getGreen() + (MOON.getGreen() - SUN.getGreen()) * m),
            Math.round(SUN.getBlue() + (MOON.getBlue() - SUN.getBlue()) * m));
        lightning.addLight(middleX(), middleY() - gp.tileSize / 4, half() * 5 / 4 + gp.tileSize, c, 0.70f * strength(gp));
    }

    /** In the editor its edge can be seen, so that one can take hold of it. */
    @Override
    public void draw(GdxRenderer g2) {
        if (!gp.mapEditor.isActive()) return;
        int p = gp.tileSize / 16, x = middleX() - gp.viewLeft(), y = middleY() - gp.viewTop(), dots = wide * 12;
        g2.setAlpha(0.75f);
        for (int i = 0; i < dots; i++) {
            double a = Math.PI * 2 * i / dots;
            g2.drawBlock(x + Math.round(Math.cos(a) * half() / p) * p, y + Math.round(Math.sin(a) * half() * LOW / p) * p, p * (1 + i % 2), p, SUN);
        }
        g2.setAlpha(1f);
    }

    @Override public Rect artBounds() { return new Rect(middleX() - half(), middleY() - (int) (half() * LOW), half() * 2, (int) (half() * 2 * LOW)); }
    @Override public Sprite portraitSprite() { return SecretArt.anywhere("sun_spot"); }
}
