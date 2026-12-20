package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import entity.GroundShadow;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** A stone figure that turns a quarter with every hit. When all with the same signal look the right way, it is sent. */
public class IT_Statue extends interactiveTile {

    /** Clockwise, by Entity.DIR_*. */
    private static final int[] NEXT = { 1, 3, 0, 2 };
    private static final int TURNS = 18, P = 2; // ticks; screen pixels of an art pixel
    private static final Color EYES = new Color(255, 214, 110);

    public final String signal;
    private final int start, goal;
    private int looks, turning;

    public IT_Statue(GamePanel gp, int col, int row, String signal, int start, int goal) {
        super(gp, col, row);
        this.signal = signal;
        this.start = looks = start;
        this.goal = goal;
        int ts = gp.tileSize;
        collision = true;
        solidArea.setBounds(ts * 10 / 64, ts * 26 / 64, ts * 44 / 64, ts * 34 / 64);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        setHurtRect(ts * 10 / 64, -ts * 20 / 64, ts * 44 / 64, ts * 80 / 64);
    }

    public boolean isRight() { return looks == goal; }
    private boolean isSolved() { return !signal.isEmpty() && gp.eHandler.isMarked(signal); }

    /** As it stood in the beginning, or as it must stand. */
    public void reset() {
        looks = isSolved() ? goal : start;
        turning = 0;
    }

    @Override
    public void update() {
        super.update();
        if (turning > 0) {
            if (--turning == TURNS / 2) looks = NEXT[looks];
            if (turning == 0) gp.eHandler.secrets.turned(this);
        } else if (isSolved()) {
            looks = goal;
        }
    }

    @Override
    public void onAttackHit(Entity player) {
        if (turning > 0 || isSolved()) return;
        turning = TURNS;
        gp.playSE(SFX.SCRAPE, 0.8f, 0.8f);
        Bits.dust(gp, worldX + gp.tileSize / 2.0, worldY + gp.tileSize - 4, 4);
    }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = SecretArt.frame(gp, style, "statue", 4, looks);
        if (s == null || !gp.isEntityInViewport(this, gp.tileSize)) return;
        int shakes = turning > 0 ? (turning / 2 % 2 == 0 ? P : -P) : 0;
        int x = worldX - gp.viewLeft() + shakes, y = worldY - gp.viewTop() - gp.tileSize / 2;
        g2.drawImage(s, x, y, gp.tileSize, gp.tileSize * 3 / 2);
        if (!isSolved() || turning > 0 || looks == Entity.DIR_UP) return;
        g2.setColor(EYES);
        if (looks != Entity.DIR_LEFT) g2.fillRect(x + (looks == Entity.DIR_DOWN ? 17 : 22) * P, y + 12 * P, 2 * P, 2 * P);
        if (looks != Entity.DIR_RIGHT) g2.fillRect(x + (looks == Entity.DIR_DOWN ? 13 : 8) * P, y + 12 * P, 2 * P, 2 * P);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, gp.tileSize)) return;
        GroundShadow.oval(g2, worldX - gp.viewLeft() + 16 * P, worldY - gp.viewTop() + gp.tileSize - 5 * P, 28, 0, P, 1f);
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY - gp.tileSize / 2, gp.tileSize, gp.tileSize * 3 / 2); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "statue", 4, 0); }
}
