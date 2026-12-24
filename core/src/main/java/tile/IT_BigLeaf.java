package tile;

import audio.SFX;
import entity.Bits;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A leaf of two by two tiles on the water. It bears the hero for a moment, then it goes under and comes up again. In the light
 * of a beam it stays up. A crate that is pushed on it sinks at once.
 */
public final class IT_BigLeaf extends interactiveTile {

    public static final int BEARS = 90, UNDER = 180;              // ticks
    private static final int W = 32, H = 28;

    private int load, under;                                      // ticks the hero stands on it; ticks until it is back
    private boolean lit, had;
    private float deep;                                           // 0 up .. 1 under water

    public IT_BigLeaf(GamePanel gp, int col, int row) {
        super(gp, col, row);
        collision = false;
        int ts = gp.tileSize;
        solidArea.setBounds(ts / 8, ts / 4, ts * 7 / 4, ts * 3 / 2);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    @Override public boolean isRooted() { return true; }

    /** One can walk here now. */
    public boolean isUp() { return under == 0; }
    public boolean isLit() { return lit; }

    public Rect way() {
        int ts = gp.tileSize;
        return new Rect(worldX + ts / 8, worldY + ts / 4, ts * 7 / 4, ts * 3 / 2);
    }

    /** Once a tick, also far away. */
    public void tick() {
        lit = gp.eHandler.secrets.beams.touches(way());
        Rect at = way(), feet = gp.player.ground();
        int x = feet.x + feet.width / 2, y = feet.y + feet.height / 2;
        boolean hero = isUp() && !gp.player.isInTheAir() && at.contains(x, y);
        if (hero && !had) {
            Bits.ring(gp, worldX + gp.tileSize, worldY + gp.tileSize, 26);
            gp.playSE(SFX.RUSTLE_LEAVES, 0.4f, 0.8f);
        }
        had = hero;
        if (under > 0) {
            if (lit) under = Math.min(under, 30);
            if (--under == 0) {
                load = 0;
                if (gp.isEntityInViewport(this, gp.tileSize)) Bits.ring(gp, worldX + gp.tileSize, worldY + gp.tileSize, 30);
            }
        } else {
            for (interactiveTile t : gp.iTile) if (t instanceof Breakable b && b.stands() && at.contains(b.worldX + b.solidArea.x + b.solidArea.width / 2, b.worldY + b.solidArea.y + b.solidArea.height / 2)) {
                b.tipsIn();
                sinks();
                return;
            }
            load = hero && !lit ? load + 1 : Math.max(0, load - 2);
            if (load >= BEARS && !monsterOn(at)) sinks();
        }
        float goal = under > 20 ? 1f : 0f;
        deep += Math.max(-0.05f, Math.min(0.07f, goal - deep));
    }

    /** It would leave them in the middle of the water. */
    private boolean monsterOn(Rect at) {
        for (entity.Entity m : gp.monster) if (m != null && m.alive && !m.dying && m.ground().intersects(at)) return true;
        return false;
    }

    private void sinks() {
        under = UNDER;
        load = 0;
        int x = worldX + gp.tileSize, y = worldY + gp.tileSize;
        if (!gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        Bits.plop(gp, x, y);
        Bits.foam(gp, x, y, 6);
        gp.playSE(SFX.STEP_WATER, 0.9f, 0.7f);
    }

    /** So many pixels who stands on it goes down with it. */
    public int dips() { return isUp() && had ? load > BEARS * 2 / 3 ? 8 : load > BEARS / 3 ? 4 : 0 : 0; }

    @Override
    public void drawFlat(GdxRenderer g2) {
        Sprite s = art(lit ? 1 : 0);
        if (s == null || !gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        int p = gp.tileSize / 16, x = worldX - gp.viewLeft(), y = worldY + (2 * gp.tileSize - H * p) / 2 - gp.viewTop();
        boolean trembles = load > BEARS * 2 / 3 && gp.ticks() / 4 % 2 == 0;
        int bob = (gp.ticks() / 40 + worldX / gp.tileSize) % 3 == 0 ? p : 0, down = Math.round(deep * 3) * p + dips() + (had ? 0 : bob);
        g2.setAlpha(1f - 0.72f * deep);
        g2.drawImage(s, x + (trembles ? p : 0), y + down, W * p, H * p);
        g2.setAlpha(1f);
    }

    private Sprite art(int i) {
        Sprite all = SecretArt.anywhere("big_leaf");
        return all == null ? null : i == 0 ? (pale == null ? pale = all.getSubimage(0, 0, W, H) : pale) : bright == null ? bright = all.getSubimage(W, 0, W, H) : bright;
    }
    private Sprite pale, bright;

    @Override public void draw(GdxRenderer g2) { if (gp.mapEditor.isActive()) drawFlat(g2); }
    @Override public Rect artBounds() { return new Rect(worldX, worldY, gp.tileSize * 2, gp.tileSize * 2); }
    @Override public Sprite portraitSprite() { return art(0); }
}
