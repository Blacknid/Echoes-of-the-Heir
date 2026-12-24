package entity;

import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import tile.Plants;
import util.ResourceCache;

/** A butterfly, a glowing moth or a frog that was in a plant. It gets away, and does nothing else. */
public final class Critter extends Entity {

    private static final int W = 9, H = 8, FROG = 4, MOTH = 3, MOST = 6;
    private static Sprite[][] art;

    private final int which, px;
    private float x, y, up, vx, vy, vz;    // x, y on the ground, up above it
    private int age, wait;
    private boolean flip;

    private Critter(GamePanel gp, int which, int x, int y) {
        super(gp);
        this.which = which;
        this.x = x;
        this.y = y;
        px = Bits.pixel(gp);
        alive = true;
        collision = false;
        solidArea.setBounds(0, gp.tileSize, 0, 0);
        depthSortYOffset = -gp.tileSize;
        up = which == FROG ? 0 : 14;
        away(which == FROG ? 1.9f : 0.9f);
        place();
    }

    public static void comesOut(GamePanel gp, Plants.Kind from, int x, int y) {
        if (gp.particlePool == null) return;
        int there = 0;
        for (Entity e : gp.particleList) if (e instanceof Critter) there++;
        if (there >= MOST) return;
        boolean cave = from.growsIn("cave") || from.growsIn("lush"), lake = from.growsIn("lake");
        gp.particleList.add(new Critter(gp, cave ? MOTH : Math.random() < (lake ? 0.6 : 0.2) ? FROG : (int) (Math.random() * 3), x, y));
    }

    private void away(float speed) {
        double a = Math.atan2(y - gp.player.getCenterY(), x - gp.player.getCenterX()) + (Math.random() - 0.5) * 1.6;
        vx = (float) Math.cos(a) * speed;
        vy = (float) Math.sin(a) * speed * 0.7f;
        flip = vx < 0;
    }

    private void place() {
        worldX = Math.round(x);
        worldY = Math.round(y);
    }

    @Override
    public void update() {
        age++;
        if (which == FROG) hop();
        else flutter();
        place();
        if (age > 60 && !gp.isEntityInViewport(this, gp.tileSize) || age > 3000) alive = false;
    }

    private void flutter() {
        if (age % 26 == 0) {
            vx += (float) (Math.random() - 0.5) * 1.5f;
            vy += (float) (Math.random() - 0.5) * 1f;
        }
        if (age > 420) {                               // up and gone
            up += Math.min(2.5f, (age - 420) * 0.02f);
            if (up > gp.screenHeight) alive = false;
        }
        vx = Math.max(-1.2f, Math.min(1.2f, vx * 0.995f)) + gp.weather.lean(worldX, worldY) * 0.05f;
        vy = Math.max(-0.8f, Math.min(0.8f, vy * 0.995f));
        x += vx;
        y += vy;
        up += (float) Math.sin(age * 0.21) * 0.8f + (up < 30 ? 0.3f : 0f);
    }

    private void hop() {
        if (up <= 0 && vz <= 0) {
            if (wait > 0) {
                wait--;
                return;
            }
            away(1.9f);
            vz = 2.6f;
        }
        gfx.geom.Rect to = new gfx.geom.Rect(Math.round(x + vx) - 6, Math.round(y + vy) - 8, 12, 8);
        if (!gp.cChecker.rectHitsCollision(to)) {
            x += vx;
            y += vy;
        }
        up += vz;
        vz -= 0.2f;
        if (up <= 0) {
            up = 0;
            vz = 0;
            boolean near = Math.hypot(gp.player.getCenterX() - x, gp.player.getCenterY() - y) < gp.tileSize * 3;
            wait = near || age > 700 ? 14 + (int) (Math.random() * 20) : 90 + (int) (Math.random() * 160);
        }
    }

    private static Sprite picture(int which, int frame) {
        if (art == null) {
            Sprite sheet = ResourceCache.loadImageIfPresent("/res/Interactive/critters.png");
            if (sheet == null) return null;
            art = new Sprite[FROG + 1][2];
            for (int r = 0; r <= FROG; r++) for (int f = 0; f < 2; f++) art[r][f] = sheet.getSubimage(f * W, r * H, W, H);
        }
        return art[which][frame];
    }

    static void forget() {
        art = null;
        pond = null;
    }

    private static Sprite[] pond;

    /** pond.png: the frog sitting and blinking, the dragonfly with its wings up, down and at rest. */
    static Sprite pond(int i) {
        if (pond == null) {
            Sprite sheet = ResourceCache.loadImageIfPresent("/res/Interactive/pond.png");
            if (sheet == null) return null;
            pond = new Sprite[5];
            for (int k = 0; k < 5; k++) pond[k] = sheet.getSubimage(k * 11, 0, 11, 9);
        }
        return pond[i];
    }

    /** The frog of a lily pad, its feet here on the screen. */
    public static void drawFrog(GdxRenderer g2, GamePanel gp, int x, int foot, int face, boolean jumps) {
        Sprite s = jumps ? picture(FROG, 1) : pond(face);
        if (s == null) return;
        int px = Bits.pixel(gp), w = jumps ? W : 11, h = jumps ? H : 9;
        g2.drawImage(s, x - w / 2 * px, foot - h * px, w * px, h * px);
    }

    /** A moth here on the screen. */
    public static void drawMoth(GdxRenderer g2, GamePanel gp, int x, int y, int frame) {
        Sprite s = picture(MOTH, frame);
        int px = Bits.pixel(gp);
        if (s != null) g2.drawImage(s, x - W / 2 * px, y - H * px, W * px, H * px);
    }

    /** For the map editor: the frog, or the moth. */
    public static Sprite icon(boolean frog) { return frog ? pond(0) : picture(MOTH, 0); }

    private int left() { return Math.floorDiv(worldX, px) * px - gp.getCamWorldX() + gp.player.screenX; }
    private int top()  { return Math.floorDiv(worldY, px) * px - gp.getCamWorldY() + gp.player.screenY; }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) { GroundShadow.oval(g2, left(), top(), which == FROG ? 7 : 4, up, px, 1f); }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = picture(which, which == FROG ? up > 0 ? 1 : 0 : age / 6 % 2);
        if (s == null) return;
        int high = Math.round(up / px) * px;
        g2.drawImage(s, left() - W / 2 * px, top() - high - H * px, W * px, H * px);
    }
}
