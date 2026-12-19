package entity;

import gfx.Color;
import gfx.Font;
import gfx.GdxRenderer;

import main.GamePanel;
import util.ObjectPool.Poolable;

/**
 * Lightweight floating damage/heal number that rises and fades out.
 * Pooled via ObjectPool to avoid per-hit allocation.
 */
public class DamageNumber extends Entity implements Poolable {

    private String text;
    private Color color;
    private float alpha;
    private float floatY;     // smooth Y position
    private int life;
    private int maxLife;
    private float riseSpeed;

    private static Font small, large;                           // sizes at which a pixel of the letters is one of the world
    private static final Color INK = new Color(30, 18, 24);

    private boolean critical;

    public DamageNumber(GamePanel gp) {
        super(gp);
        this.alive = false;
    }

    /** Spawn a damage number at the given world position. */
    public void set(int worldX, int worldY, String text, Color color, boolean critical) {
        this.worldX = worldX;
        this.worldY = worldY;
        this.floatY = worldY;
        this.text = text;
        this.color = color;
        this.critical = critical;
        this.maxLife = critical ? 50 : 40;
        this.life = maxLife;
        this.alpha = 1f;
        this.riseSpeed = critical ? 1.8f : 1.2f;
        this.alive = true;
    }

    @Override
    public void update() {
        floatY -= riseSpeed;
        riseSpeed *= 0.96f; // decelerate
        worldY = (int) floatY;
        life--;
        // Fade out in last 40% of life
        float fadeStart = maxLife * 0.4f;
        if (life < fadeStart) {
            alpha = Math.max(0f, life / fadeStart);
        }
        if (life <= 0) {
            alive = false;
        }
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (!alive || text == null) return;

        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = (int) floatY - gp.getCamWorldY() + gp.player.screenY;

        int px = Bits.pixel(gp);
        if (small == null || small.getSize() != 16 * px) {
            small = new Font(ui.PixelUi.FACE, Font.PLAIN, 16 * px);
            large = new Font(ui.PixelUi.FACE, Font.PLAIN, 32 * px);
        }
        // A hard blow jumps in at twice the size.
        boolean big = critical && maxLife - life < 9;
        g2.setFont(big ? large : small);
        int x = screenX + gp.tileSize / 4 - g2.getFontMetrics().stringWidth(text) / 2;
        x = Math.floorDiv(x, px) * px;
        screenY = Math.floorDiv(screenY, px) * px;
        int edge = big ? 2 * px : px;
        changeAlpha(g2, (float) Math.ceil(alpha * 4f) / 4f);
        g2.setColor(INK);
        for (int i = 0; i < 4; i++) g2.drawString(text, x + (i == 0 ? -edge : i == 1 ? edge : 0), screenY + (i == 2 ? -edge : i == 3 ? edge : 0));
        g2.setColor(critical && life / 3 % 2 == 0 ? Color.WHITE : color);
        g2.drawString(text, x, screenY);
        changeAlpha(g2, 1f);
    }

    @Override
    public void reset() {
        alive = false;
        text = null;
        color = null;
        life = 0;
        alpha = 0;
    }
}
