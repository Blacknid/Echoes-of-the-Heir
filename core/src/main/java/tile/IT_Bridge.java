package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * Planks that come out, one after the other, once their signal was sent (without one the bridge is always there).
 * Where it lies, the water and the walls below no longer count. It leads along its longer side.
 */
public class IT_Bridge extends interactiveTile {

    private static final int PLANK = 8, EDGE = 6, P = 2; // art pixels; screen pixels of one
    private static final int EACH = 5, DONE = 1_000_000; // ticks until the next plank; it has been there for long

    public final String after;
    private final int w, h;
    private static final gfx.Color SHADE = new gfx.Color(24, 24, 44);
    private int laid = -1;                               // ticks since the first plank; -1 = not yet
    private boolean known;

    public IT_Bridge(GamePanel gp, int worldX, int worldY, int w, int h, String after) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.w = w;
        this.h = h;
        this.after = after;
        solidArea.setBounds(0, 0, 0, 0);
    }

    private boolean across() { return w >= h; }
    private int planks() { return Math.max(1, (across() ? w : h) / (PLANK * P)); }
    public boolean isOpen() { return laid >= (planks() - 1) * EACH; }

    /** Goes on even when the player is far away from its corner. */
    public void tick() {
        if (laid < 0) {
            if (gp.eHandler.secrets.arrived(after)) laid = known ? 0 : DONE;
        } else if (!isOpen() || laid < planks() * EACH) {
            laid++;
            if (laid % EACH == 0) gp.playSE(SFX.WOOD, 0.5f, 0.85f + laid / EACH % 4 * 0.08f);
        }
        known = true;
    }

    @Override
    public void drawFlat(GdxRenderer g2) {
        boolean plan = gp.mapEditor.isActive();
        Sprite all = SecretArt.frame(gp, style, "bridge", 1, 0);
        if (laid < 0 && !plan || all == null) return;
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        if (x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom || x + w < 0 || y + h < 0) return;
        int lies = plan ? planks() : Math.min(planks(), laid / EACH), long0 = lies * PLANK * P;
        g2.setColor(SHADE); // it lies a little above the water
        g2.setAlpha(0.34f);
        if (across()) g2.fillRect(x, y + h, long0, 3 * P);
        else {
            g2.fillRect(x + w, y, 2 * P, long0);
            g2.fillRect(x, y + long0, w + 2 * P, 3 * P);
        }
        g2.setAlpha(1f);
        int there = plan ? planks() : Math.min(planks(), laid / EACH + 1), wide = (across() ? h : w) / P;
        for (int i = 0; i < there; i++) {
            int falls = plan ? 0 : Math.max(0, 4 - (laid - i * EACH)) * P; // it drops into place
            int at = i * PLANK * P, from = i % 4 * PLANK;
            for (int c = 0; c < wide; ) {
                int left = wide - c; // a rope on both sides, and as much wood between as needed
                int src = c == 0 ? 0 : left <= EDGE ? 32 - EDGE : EDGE, part = c == 0 || left <= EDGE ? Math.min(EDGE, left) : Math.min(20, left - EDGE);
                if (across()) g2.drawImage(all, x + at, y + c * P - falls, x + at + PLANK * P, y + (c + part) * P - falls, from, src, from + PLANK, src + part);
                else g2.drawImage(all, x + c * P, y + at - falls, x + (c + part) * P, y + at + PLANK * P - falls, 32 + src, from, 32 + src + part, from + PLANK);
                c += part;
            }
        }
    }

    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }

    @Override
    public Sprite portraitSprite() {
        Sprite s = SecretArt.frame(gp, style, "bridge", 1, 0);
        return s == null ? null : s.getSubimage(0, 0, 32, 32);
    }
}
