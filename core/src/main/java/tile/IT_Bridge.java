package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * Planks that come out, one after the other, once their signal was sent (without one the bridge is always there).
 * Where it lies, the water and the walls below no longer count. It leads along its longer side.
 * One from hill to hill is high: one can walk below it too (see {@link map.Decks}), and it is drawn after those who do.
 */
public class IT_Bridge extends interactiveTile {

    private static final int PLANK = 8, EDGE = 6, P = 2; // art pixels; screen pixels of one
    private static final int EACH = 5, DONE = 1_000_000; // ticks until the next plank; it has been there for long

    public final String after;
    private final int w, h;
    private static final gfx.Color SHADE = new gfx.Color(24, 24, 44);
    private int laid = -1;                               // ticks since the first plank; -1 = not yet
    private boolean known;
    private final Front front;
    private float seen = 1f;                             // less while the player is below it
    private static final float THROUGH = 0.5f;
    private static final int POST = 8, TALL = 16, SPAN = 72; // art pixels: a post, and about how far it is to the next

    public IT_Bridge(GamePanel gp, int worldX, int worldY, int w, int h, String after) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.w = w;
        this.h = h;
        this.after = after;
        solidArea.setBounds(0, 0, 0, 0);
        front = new Front(gp);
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

    /** The posts and the rope on the near side: in front of those who are on it. */
    private final class Front extends entity.Entity {
        Front(GamePanel gp) {
            super(gp);
            solidArea.setBounds(0, gp.tileSize, 0, 0);
        }
        @Override public void draw(GdxRenderer g2) {
            g2.setAlpha(seen);
            rail(g2, true);
            g2.setAlpha(1f);
        }
    }

    public entity.Entity front() {
        front.worldX = IT_Bridge.this.worldX;
        front.worldY = IT_Bridge.this.worldY + h + P - gp.tileSize;
        return front;
    }

    public boolean isInView() {
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop(), room = gp.tileSize * 2;
        return x < gp.screenWidth / gp.viewZoom + room && y < gp.screenHeight / gp.viewZoom + room && x + w > -room && y + h > -room;
    }

    /** Fade while the player is below. */
    public void showThrough(boolean below) { seen += Math.max(-0.05f, Math.min(0.05f, (below ? THROUGH : 1f) - seen)); }

    /** Where the shadow of a high one lies: this much further down. */
    public static int shadowDrop(int height) { return Math.min(92, 20 + 16 * height) / P * P; }

    private void highShadow(GdxRenderer g2, map.Decks.Deck d) {
        if (!isInView()) return;
        int left = gp.viewLeft(), top = gp.viewTop(), step = 8, down = shadowDrop(d.height), soft = 3 * P;
        g2.setColor(SHADE);
        int rim = 14, last = d.gap1 + rim;              // the ground is seen a little further than one can walk
        for (int a = d.gap0 - rim; a < last; a += step) {
            int far = Math.min(step, last - a), at = Math.max(d.gap0, Math.min(d.gap1 - step, a));
            if (!d.across) {
                g2.setAlpha(0.3f);
                g2.fillRect(worldX - left, a - top, w + 4 * P, far);
                g2.setAlpha(0.14f);
                g2.fillRect(worldX + w + 4 * P - left, a - top, soft, far);
                continue;
            }
            int end = worldY + h; // as far as there is free ground
            while (end < worldY + h + down + soft && !gp.cChecker.wallHits(new Rect(at, end, step, step))) end += step;
            int strong = Math.min(end, worldY + h + down);
            g2.setAlpha(0.3f);
            g2.fillRect(a - left, worldY - top, far, strong - worldY);
            if (end <= strong) continue;
            g2.setAlpha(0.14f);
            g2.fillRect(a - left, strong - top, far, Math.min(end - strong, soft));
        }
        g2.setAlpha(1f);
    }

    /** Posts with a rope between them: the far side, or the near one. One that leads down the screen has them at its two ends. */
    private void rail(GdxRenderer g2, boolean near) {
        Sprite art = SecretArt.frame(gp, style, "bridge_posts", 1, 0);
        if (art == null || !isOpen() && !gp.mapEditor.isActive()) return;
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        if (!across()) {
            int foot = near ? y + h : y + 5 * P;
            post(g2, art, x - 2 * P, foot);
            post(g2, art, x + w - (POST - 2) * P, foot);
            return;
        }
        int foot = near ? y + h + P : y + 5 * P, long0 = planks() * PLANK, spans = Math.max(1, Math.round(long0 / (float) SPAN));
        for (int i = 0; i < spans; i++) {
            int a = (long0 - POST) * i / spans + POST / 2, b = (long0 - POST) * (i + 1) / spans + POST / 2;
            for (int c = a; c < b; c++) {
                float u = (c - a) / (float) (b - a);
                int hang = Math.round(4 * u * (1 - u) * Math.min(5, (b - a) / 6f)), at = foot + (hang - TALL + 6) * P;
                g2.drawImage(art, x + c * P, at, x + (c + 1) * P, at + 3 * P, POST + c % 8, 0, POST + c % 8 + 1, 3);
            }
        }
        for (int i = 0; i <= spans; i++) post(g2, art, x + (long0 - POST) * i / spans * P, foot);
    }

    private static void post(GdxRenderer g2, Sprite art, int x, int foot) {
        g2.drawImage(art, x, foot - TALL * P, x + POST * P, foot, 0, 0, POST, TALL);
    }

    /** The planks of a high bridge, over what is below. */
    public void drawHigh(GdxRenderer g2) {
        Sprite art = SecretArt.frame(gp, style, "bridge_posts", 1, 0);
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        if (across() && art != null) {
            g2.setAlpha(seen);
            for (int c = 0; c < planks(); c++) g2.drawImage(art, x + c * PLANK * P, y + h - P, x + (c + 1) * PLANK * P, y + h + 4 * P, POST * 2, 0, POST * 3, 5);
        }
        planks(g2, seen);
        g2.setAlpha(seen);
        rail(g2, false);
        g2.setAlpha(1f);
    }

    @Override
    public void drawFlat(GdxRenderer g2) {
        map.Decks.Deck high = gp.eHandler.secrets.decks.of(this);
        if (high != null) highShadow(g2, high);
        else {
            planks(g2, 1f);
            if (isInView()) rail(g2, false);
        }
    }

    private void planks(GdxRenderer g2, float clear) {
        boolean plan = gp.mapEditor.isActive();
        Sprite all = SecretArt.frame(gp, style, "bridge", 1, 0);
        if (laid < 0 && !plan || all == null) return;
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        if (x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom || x + w < 0 || y + h < 0) return;
        int lies = plan ? planks() : Math.min(planks(), laid / EACH), long0 = lies * PLANK * P;
        boolean high = gp.eHandler.secrets.decks.of(this) != null;
        g2.setColor(SHADE); // it lies a little above the water
        g2.setAlpha(0.34f);
        if (high) { }
        else if (across()) g2.fillRect(x, y + h, long0, 3 * P);
        else {
            g2.fillRect(x + w, y, 2 * P, long0);
            g2.fillRect(x, y + long0, w + 2 * P, 3 * P);
        }
        g2.setAlpha(clear);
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
        g2.setAlpha(1f);
    }

    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }

    @Override
    public Sprite portraitSprite() {
        Sprite s = SecretArt.frame(gp, style, "bridge", 1, 0);
        return s == null ? null : s.getSubimage(0, 0, 32, 32);
    }
}
