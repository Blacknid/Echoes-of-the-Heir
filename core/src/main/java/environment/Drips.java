package environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/** Drops that fall from the roof of a cave onto still water, and the rings they leave. For maps with the property {@code drips}. */
public final class Drips {

    private static final int P = 4, FALL = 22, RINGS = 46; // screen pixels of an art pixel; ticks
    private static final Color DROP = new Color(170, 215, 240), RING = new Color(140, 190, 225);

    private static final class Drop { int x, y, age; }

    private final GamePanel gp;
    private final Random random = new Random();
    private final List<Drop> drops = new ArrayList<>();
    private boolean on;

    public Drips(GamePanel gp) { this.gp = gp; }

    public void set(boolean on) { this.on = on; drops.clear(); }

    public void update() {
        if (!on) return;
        drops.removeIf(d -> ++d.age > FALL + RINGS);
        if (drops.size() > 10 || random.nextInt(9) != 0) return;
        int x = gp.viewLeft() + random.nextInt(gp.screenWidth), y = gp.viewTop() + random.nextInt(gp.screenHeight);
        if (!gp.eHandler.isInWaterZone(x - 40, y - 20, 80, 40) || !gp.eHandler.isInWaterZone(x - 44, y, 4, 4) || !gp.eHandler.isInWaterZone(x + 40, y, 4, 4)) return;
        Drop d = new Drop();
        d.x = x / P * P;
        d.y = y / P * P;
        drops.add(d);
    }

    /** On the ground, under everybody. */
    public void draw(GdxRenderer g2) {
        for (Drop d : drops) {
            int x = d.x - gp.getCamWorldX() + gp.player.screenX, y = d.y - gp.getCamWorldY() + gp.player.screenY;
            if (d.age < FALL) {
                float left = 1f - d.age / (float) FALL;
                g2.setColor(DROP);
                g2.fillRect(x, y - Math.round(left * left * 26 + left * 8) * P, P, 2 * P);
                continue;
            }
            int age = d.age - FALL;
            g2.setColor(RING);
            for (int ring = 0; ring < 2; ring++) {
                int r = (age - ring * 12) / 5;
                if (r < 1) continue;
                g2.setAlpha(Math.max(0f, 0.7f - age / (float) RINGS * 0.7f));
                for (int i = -r; i <= r; i++) {
                    int h = (int) Math.round(Math.sqrt(r * r - i * i) * 0.45);
                    if (Math.abs(i) < r && (i + r) % 3 == 2) continue; // broken, as a ring on water is
                    g2.fillRect(x + i * P, y - h * P, P, P);
                    g2.fillRect(x + i * P, y + h * P, P, P);
                }
            }
            g2.setAlpha(1f);
        }
    }
}
