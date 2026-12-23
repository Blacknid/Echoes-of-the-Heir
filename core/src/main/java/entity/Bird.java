package entity;

import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;

/** A small bird that sat in a tree and was startled: up and away. */
public final class Bird extends Entity {

    private static final int W = 11, H = 9, KINDS = 2;
    private static Sprite[][] art;

    private final int kind, px;
    private float x, up, vx, vy;
    private int age, wait;

    private Bird(GamePanel gp, int x, int foot, int up, int side, int wait) {
        super(gp);
        this.x = x;
        this.up = up;
        this.wait = wait;
        kind = (int) (Math.random() * KINDS);
        px = Bits.pixel(gp);
        vx = side * (2.2f + (float) Math.random() * 1.4f);
        vy = 0.8f;
        alive = true;
        collision = false;
        worldX = x;
        worldY = foot + 4;
        solidArea.setBounds(0, gp.tileSize, 0, 0);
        depthSortYOffset = -gp.tileSize;
    }

    /** Two or three of them out of a tree that stands here; {@code high} is how far up they sat. */
    public static void flyUp(GamePanel gp, int x, int foot, int high) {
        int side = x < gp.player.getCenterX() ? -1 : 1, n = 2 + (int) (Math.random() * 2);
        for (int i = 0; i < n; i++) gp.particleList.add(new Bird(gp, x + (i - 1) * 22, foot, high + (int) (Math.random() * 40) - 20, i == 2 ? -side : side, 3 + i * 7));
    }

    @Override
    public void update() {
        if (wait > 0) { wait--; return; }
        if (age++ == 0) gp.playSE(audio.SFX.HIT_PLANT + 1, 0.4f, 1.6f);
        vy = Math.min(3.4f, vy + 0.05f);
        x += vx;
        up += vy + (float) Math.sin(age * 0.5) * 0.7f;
        worldX = Math.round(x);
        if (up > gp.screenHeight || age > 400) alive = false;
    }

    static void forget() { art = null; }

    @Override
    public void draw(GdxRenderer g2) {
        if (wait > 0) return;
        if (art == null) {
            Sprite sheet = ResourceCache.loadImageIfPresent("/res/Interactive/birds.png");
            if (sheet == null) return;
            art = new Sprite[KINDS][3];
            for (int k = 0; k < KINDS; k++) for (int f = 0; f < 3; f++) art[k][f] = sheet.getSubimage(f * W, k * H, W, H);
        }
        int beat = age / 4 % 4, sx = Math.floorDiv(worldX, px) * px - gp.viewLeft(), sy = Math.floorDiv(worldY - Math.round(up), px) * px - gp.viewTop();
        Sprite s = art[kind][beat == 3 ? 1 : beat];
        if (vx < 0) g2.drawImage(s, sx + W / 2 * px + px, sy - H / 2 * px, -W * px, H * px);
        else g2.drawImage(s, sx - W / 2 * px, sy - H / 2 * px, W * px, H * px);
    }
}
