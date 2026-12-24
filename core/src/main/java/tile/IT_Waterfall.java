package tile;

import entity.Bits;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import util.ResourceCache;

/**
 * Water that falls down a rock, as wide and high as its box. A signal can stop it, or let it run. Behind it may be a way to
 * another place: without a signal one walks right through the water, with one it has to be stopped first.
 */
public final class IT_Waterfall extends interactiveTile implements Hole {

    private static final int ART = 16, HOLE_W = 28, HOLE_H = 30, FOAM_H = 12;
    private static final Color GLOW = new Color(150, 236, 214);
    private static final float PACE = 1 / 50f;

    private static Sprite[][] body;                               // [step][cell]
    private static Sprite[] lip, foam[];
    private static Sprite hole;

    private final int w, h;
    /** The signal that stops it, or lets it run if it is dry at first. */
    public String after = "";
    public boolean dryAtFirst, away;
    public String map = "", spot = "";
    public int col = -1, row = -1;

    private float flow = -1f;                                     // 0 dry .. 1 running
    private boolean runs = true;

    public IT_Waterfall(GamePanel gp, int worldX, int worldY, int w, int h) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.w = w;
        this.h = h;
        collision = false;
        solidArea.setBounds(0, 0, w, h);
        solidAreaDefaultX = solidAreaDefaultY = 0;
        depthSortYOffset = h - gp.tileSize;
    }

    private static void load() {
        if (body != null) return;
        Sprite s = ResourceCache.loadImageIfPresent("/res/Interactive/secrets/waterfall.png");
        if (s == null || s.isHeadless()) return;
        body = new Sprite[8][4];
        lip = new Sprite[4];
        foam = new Sprite[4][4];
        for (int c = 0; c < 4; c++) {
            for (int f = 0; f < 8; f++) body[f][c] = s.getSubimage(c * ART, f * ART, ART, ART);
            lip[c] = s.getSubimage(c * ART, 8 * ART, ART, ART);
            for (int f = 0; f < 4; f++) foam[f][c] = s.getSubimage(c * ART, 9 * ART + f * FOAM_H, ART, FOAM_H);
        }
        hole = SecretArt.anywhere("waterfall_hole");
    }

    private boolean shouldRun() {
        if (after.isEmpty()) return true;
        boolean sent = gp.eHandler.secrets.arrived(after) || gp.eHandler.secrets.isHeld(after);
        return dryAtFirst == sent;
    }

    /** Once a tick, also far away. */
    public void tick() {
        runs = shouldRun();
        if (flow < 0f) flow = runs ? 1f : 0f;
        flow = Math.max(0f, Math.min(1f, flow + (runs ? PACE : -PACE)));
    }

    public boolean isRunning() { return flow > 0f; }
    /** How loud it is: 0 dry .. 1. */
    public float flow() { return Math.max(0f, flow); }

    @Override
    public void update() {
        super.update();
        if (flow < 0.9f || !gp.isEntityInViewport(this, Math.max(w, h))) return;
        if (gp.ticks() % 9 == 0) Bits.foam(gp, worldX + (int) (Math.random() * w), bottom() + 6, 1);
        if (gp.ticks() % 34 == 0) Bits.ring(gp, worldX + w / 4 + (int) (Math.random() * w / 2), bottom() + 14, 30);
    }

    // ── The way behind it ────────────────────────────────────────────────────

    /** One can walk in. */
    public boolean isOpen() { return away && (after.isEmpty() || flow == 0f); }
    @Override public boolean leadsAway() { return isOpen() && !map.isBlank(); }
    @Override public boolean covers() { return flow > 0f; }
    @Override public int bottom() { return worldY + h; }
    @Override public String map() { return map; }
    @Override public String spot() { return spot; }
    @Override public int col() { return col; }
    @Override public int row() { return row; }

    @Override
    public Rect way() {
        int wide = Math.max(gp.tileSize, Math.min(w, (HOLE_W - 6) * px())), high = Math.min(h, HOLE_H * px());
        return new Rect(worldX + (w - wide) / 2, bottom() - high, wide, high);
    }

    @Override
    public Rect mouth() {
        Rect r = way();
        int ts = gp.tileSize;
        return new Rect(r.x + ts / 8, r.y, r.width - ts / 4, Math.max(8, r.height - ts * 9 / 16));
    }

    @Override public String signal() { return after; }

    // ── How it looks ─────────────────────────────────────────────────────────

    private int px() { return gp.tileSize / ART; }

    @Override
    public void draw(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, Math.max(w, h) + gp.tileSize)) return;
        load();
        if (body == null) return;
        int p = px(), ts = gp.tileSize, x0 = worldX - gp.viewLeft(), y0 = worldY - gp.viewTop();
        if (away && hole != null) {
            int hw = HOLE_W * p, hh = Math.min(h, HOLE_H * p);
            g2.drawImageRows(hole, 0, hh / p, x0 + (w - hw) / 2, y0 + h - hh, hw, hh, null, 1f);
        }
        float now = flow < 0f ? shouldRun() ? 1f : 0f : flow;
        if (now <= 0f) {
            if (gp.mapEditor.isActive()) now = 1f; else return;
        }
        // When it stops, the last of it falls down; when it begins, the first of it does.
        int all = h / p, from = runs ? 0 : Math.round((1 - now) * all), to = runs ? Math.round(now * all) : all;
        int step = gp.ticks() / 4 % 8;
        for (int y = 0; y < all; y += ART) {
            int a = Math.max(from, y), b = Math.min(to, Math.min(all, y + ART));
            if (a >= b) continue;
            for (int c = 0; c < w / ts; c++) part(g2, y == 0 ? lip : body[step], c, a - y, b - a, x0 + c * ts, y0 + a * p);
        }
        if (to < all) return;
        int splash = gp.ticks() / 7 % 4;
        for (int c = 0; c < w / ts; c++) part(g2, foam[splash], c, 0, FOAM_H, x0 + c * ts, y0 + h - FOAM_H * p + 3 * p);
    }

    /** One column of it: the first and last have a rim, a single one has both. */
    private void part(GdxRenderer g2, Sprite[] of, int c, int row, int rows, int x, int y) {
        int p = px(), ts = gp.tileSize, n = w / ts;
        if (n == 1) {
            g2.drawImageRows(of[0].getSubimage(0, 0, ART / 2, of[0].getHeight()), row, rows, x, y, ts / 2, rows * p, null, 1f);
            g2.drawImageRows(of[3].getSubimage(ART / 2, 0, ART / 2, of[3].getHeight()), row, rows, x + ts / 2, y, ts / 2, rows * p, null, 1f);
        } else g2.drawImageRows(of[c == 0 ? 0 : c == n - 1 ? 3 : 1 + c % 2], row, rows, x, y, ts, rows * p, null, 1f);
    }

    /** It shines a little where it comes down. */
    public void addLight(environment.Lightning l) {
        if (flow > 0f && gp.isEntityInViewport(this, gp.tileSize * 2)) l.addLight(worldX + w / 2, bottom() - gp.tileSize / 4, gp.tileSize + w, GLOW, 0.22f * flow);
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }

    @Override
    public Sprite portraitSprite() {
        load();
        return lip == null ? null : lip[1];
    }
}
