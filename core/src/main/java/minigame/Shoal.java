package minigame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/** The fish one can see from the shore: dark shapes just below the surface, that swim about and come to look at a float. */
final class Shoal {

    interface Water { boolean at(int x, int y); }

    static final class Shadow {
        double x, y, angle, wantAngle, speed, swim;
        int length;
        float seen;
        boolean leaving;
        private int turnIn;
    }

    private static final int UNIT = 2, GRID = 56;
    private static final Color DARK = new Color(10, 26, 48);

    final List<Shadow> all = new ArrayList<>();
    private final GamePanel gp;
    private final Random random = new Random();
    private final boolean[] cells = new boolean[GRID * GRID];

    Shoal(GamePanel gp) { this.gp = gp; }

    /** A new one near a place, or null if there is no water around it. */
    Shadow add(int x, int y, int near, int far, int length, Water water) {
        for (int i = 0; i < 24; i++) {
            double a = random.nextDouble() * Math.PI * 2, d = near + random.nextDouble() * (far - near);
            int sx = x + (int) (Math.cos(a) * d), sy = y + (int) (Math.sin(a) * d);
            boolean free = true;                                        // and nothing but water on the way
            for (int k = 0; k <= 6 && free; k++) free = water.at(x + (sx - x) * k / 6, y + (sy - y) * k / 6);
            if (!free) continue;
            Shadow s = new Shadow();
            s.x = sx;
            s.y = sy;
            s.angle = s.wantAngle = random.nextDouble() * Math.PI * 2;
            s.length = length;
            s.speed = 0.35;
            all.add(s);
            return s;
        }
        return null;
    }

    /** @param busy the one that somebody else steers */
    void tick(Water water, Shadow busy) {
        for (int i = all.size() - 1; i >= 0; i--) {
            Shadow s = all.get(i);
            if (s.leaving) {
                s.seen -= 0.03f;
                if (s.seen <= 0) { all.remove(i); continue; }
            } else s.seen = Math.min(1, s.seen + 0.02f);
            if (s != busy) wander(s, water);
        }
    }

    private void wander(Shadow s, Water water) {
        if (--s.turnIn <= 0) {
            s.wantAngle = s.angle + (random.nextDouble() - 0.5) * 2.2;
            s.speed = s.leaving ? s.speed : 0.2 + random.nextDouble() * 0.45;
            s.turnIn = 50 + random.nextInt(90);
        }
        int ahead = 30;
        if (!s.leaving && !water.at((int) (s.x + Math.cos(s.angle) * ahead), (int) (s.y + Math.sin(s.angle) * ahead))) {
            s.wantAngle = s.angle + 0.9;
            s.speed = 0.25;
            s.turnIn = 20;
        }
        forward(s);
    }

    /** Turn a little and swim on. */
    void forward(Shadow s) {
        double turn = Math.IEEEremainder(s.wantAngle - s.angle, Math.PI * 2);
        s.angle += Math.max(-0.06, Math.min(0.06, turn)) * (s.leaving ? 2 : 1);
        s.x += Math.cos(s.angle) * s.speed;
        s.y += Math.sin(s.angle) * s.speed;
        s.swim += 0.08 + s.speed * 0.12;
    }

    void flee(Shadow s, int fromX, int fromY) {
        s.leaving = true;
        s.wantAngle = Math.atan2(s.y - fromY, s.x - fromX);
        s.speed = 2.6;
        s.turnIn = 200;
    }

    void draw(GdxRenderer g2, Water water) {
        for (Shadow s : all) draw(g2, s, water);
        g2.setAlpha(1f);
    }

    /** Every cell once, or the see-through pieces would add up where they lie over each other. */
    private void draw(GdxRenderer g2, Shadow s, Water water) {
        Arrays.fill(cells, false);
        double cos = Math.cos(s.angle), sin = Math.sin(s.angle);
        int n = s.length;
        for (double i = 0; i < n; i += 0.5) {
            double u = i / n, wide = u < 0.72 ? n * 0.17 * Math.pow(Math.sin(Math.PI * (u / 0.72 * 0.86 + 0.14)), 0.6) : n * 0.17 * Math.max(0.16, (u - 0.72) * 3.4);
            double side = Math.sin(s.swim * 2.4 - u * 4.2) * u * n * 0.14, along = n * 0.4 - i;
            for (double w = -wide; w <= wide; w += 0.5) {
                int cx = (int) Math.round(cos * along - sin * (side + w)) + GRID / 2, cy = (int) Math.round(sin * along + cos * (side + w)) + GRID / 2;
                if (cx >= 0 && cy >= 0 && cx < GRID && cy < GRID) cells[cy * GRID + cx] = true;
            }
        }
        int ox = Math.floorDiv((int) s.x, UNIT) - GRID / 2, oy = Math.floorDiv((int) s.y, UNIT) - GRID / 2;
        g2.setColor(DARK);
        g2.setAlpha(0.42f * s.seen);
        for (int y = 0; y < GRID; y++) for (int x = 0; x < GRID; x++) {
            if (!cells[y * GRID + x]) continue;
            int from = x;
            while (x + 1 < GRID && cells[y * GRID + x + 1]) x++;
            int wx = (ox + from) * UNIT, wy = (oy + y) * UNIT;
            if (!water.at(wx, wy) || !water.at((ox + x) * UNIT, wy)) continue;
            g2.fillRect(wx - gp.viewLeft(), wy - gp.viewTop(), (x - from + 1) * UNIT, UNIT);
        }
    }
}
