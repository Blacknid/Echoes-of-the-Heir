package entity;

import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import tile.IT_LilyPad;

/** By day and in dry weather it flies from lily pad to lily pad, and rests on some of them. */
public final class Dragonfly extends Entity {

    private static final int W = 11, H = 9, MOST = 2;

    private final int px;
    private IT_LilyPad goal;
    private float x, y, vx, vy, up = 24;
    private int rests, darts, age;
    private boolean left, leaves;

    private Dragonfly(GamePanel gp, IT_LilyPad to, float x, float y) {
        super(gp);
        goal = to;
        this.x = x;
        this.y = y;
        px = Bits.pixel(gp);
        alive = true;
        collision = false;
        solidArea.setBounds(0, gp.tileSize, 0, 0);
        depthSortYOffset = -gp.tileSize;
        place();
    }

    /** A pad in view asks now and then whether one could come. */
    public static void maybe(GamePanel gp, IT_LilyPad pad) {
        if (gp.particlePool == null || !isTheirTime(gp) || Math.random() > 0.12 || !gp.isEntityInViewport(pad, 0)) return;
        int there = 0;
        for (Entity e : gp.particleList) if (e instanceof Dragonfly) there++;
        if (there >= MOST) return;
        boolean fromLeft = Math.random() < 0.5;
        gp.particleList.add(new Dragonfly(gp, pad, fromLeft ? gp.viewLeft() - 30 : gp.viewLeft() + gp.screenWidth + 30, pad.middleY() - 60 + (float) Math.random() * 120));
    }

    private static boolean isTheirTime(GamePanel gp) {
        return gp.eManager != null && gp.eManager.nightLevel() < 0.3f && gp.eManager.weatherState == environment.EnvironmentManager.WEATHER_CLEAR;
    }

    private void place() {
        worldX = Math.round(x);
        worldY = Math.round(y);
    }

    @Override
    public void update() {
        age++;
        if (!leaves && !isTheirTime(gp)) leaves = true;
        double near = Math.hypot(gp.player.getCenterX() - x, gp.player.getCenterY() - y);
        if (rests > 0) {
            rests--;
            x = goal.seatX();                                          // rocks with the pad
            y = goal.seatY();
            if (near < gp.tileSize * 1.7 || leaves || goal.isTaken()) rests = 0;
            if (rests == 0) next();
        } else {
            flies();
        }
        place();
        if ((leaves || age > 5400) && !gp.isEntityInViewport(this, gp.tileSize) || !gp.isEntityInViewport(this, gp.tileSize * 8)) alive = false;
    }

    /** It darts, stands still in the air, and darts again. */
    private void flies() {
        double dx = leaves ? left ? -400 : 400 : goal.seatX() - x, dy = leaves ? -200 : goal.seatY() - y, far = Math.hypot(dx, dy);
        if (--darts <= 0) {
            darts = leaves ? 12 : far < 60 ? 10 : 22 + (int) (Math.random() * 26);
            double a = Math.atan2(dy, dx) + (far > 90 ? (Math.random() - 0.5) * 1.5 : 0), v = leaves ? 6 : Math.min(4.2, far * 0.06);
            vx = (float) (Math.cos(a) * v);
            vy = (float) (Math.sin(a) * v);
            if (Math.abs(vx) > 0.2f) left = vx < 0;
        }
        x += vx;
        y += vy;
        vx *= 0.94f;
        vy *= 0.94f;
        float high = !leaves && far < 34 ? 0 : 22 + (float) Math.sin(age * 0.13) * 3;
        up += Math.max(-0.8f, Math.min(0.8f, high - up));
        if (leaves || far > 7 || up > 1) return;
        if (goal.isTaken()) {
            next();
        } else {
            rests = 200 + (int) (Math.random() * 400);
            up = 0;
        }
    }

    /** Another pad not too far away; the same one if there is no other. */
    private void next() {
        int seen = 0;
        IT_LilyPad from = goal;
        for (tile.interactiveTile t : gp.iTile) {
            if (!(t instanceof IT_LilyPad p) || p == from || p.isTaken() || Math.hypot(p.worldX - from.worldX, p.worldY - from.worldY) > gp.tileSize * 8) continue;
            if (Math.random() * ++seen < 1) goal = p;
        }
        darts = 0;
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (up > 2) GroundShadow.oval(g2, Math.floorDiv(worldX, px) * px - gp.viewLeft(), Math.floorDiv(worldY, px) * px - gp.viewTop(), 5, up, px, 0.7f);
    }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = Critter.pond(rests > 0 ? 4 : 2 + age / 2 % 2);
        if (s == null) return;
        int sx = Math.floorDiv(worldX, px) * px - gp.viewLeft() - W / 2 * px, sy = Math.floorDiv(Math.round(y - up), px) * px - gp.viewTop() - (H - 1) * px;
        g2.drawImage(s, left ? sx + W * px : sx, sy, left ? -W * px : W * px, H * px);
    }
}
