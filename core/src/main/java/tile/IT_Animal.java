package tile;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import audio.SFX;
import entity.Bits;
import entity.Critter;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * The home of a small animal. Salamanders come closer to who stands still, and flee from blows. The golden one can be fed by who
 * ate a glow berry: then it goes with the hero and stops where a secret is. Frogs hop away, moths glow, fish keep to the water.
 */
public final class IT_Animal extends interactiveTile {

    public static final List<String> KINDS = List.of("salamander", "golden", "frog", "moths", "fish");
    private static final Color GOLD = new Color(255, 214, 110), TEAL = new Color(130, 240, 220), DEEP = new Color(18, 62, 74), KOI = new Color(240, 132, 62), PALE = new Color(255, 226, 196);
    private static final int W = 26, H = 14;
    private static Sprite[] skins;

    public final String kind;
    private final float homeX, homeY;
    private float x, y, toX, toY;                                 // its feet
    private int waits, flees, still, heroX, heroY, hop = -1, gone, stuck;
    private float hopX, hopY, fromX, fromY;
    private boolean moves, flip, friend, scared;
    private final float[][] fish = new float[3][5];               // x, y, way, speed, flees
    private final Set<Object> shown = new HashSet<>();            // secrets it has led to
    private int[] secret;

    public IT_Animal(GamePanel gp, int col, int row, String kind) {
        super(gp, col, row);
        this.kind = KINDS.contains(kind) ? kind : KINDS.get(0);
        int ts = gp.tileSize;
        x = toX = homeX = worldX + ts / 2f;
        y = toY = homeY = worldY + ts * 3 / 4f;
        collision = false;
        solidArea.setBounds(ts / 4, ts / 2, ts / 2, ts / 4);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        name = "Golden salamander";
        verb = "Feed";
        interactRange = ts;
        if (is("moths")) depthSortYOffset = ts;
        for (int i = 0; i < fish.length; i++) fish[i] = new float[] { homeX + (i - 1) * 22, homeY - 10 + i * 9, i * 2.1f, 0.5f, 0 };
    }

    private boolean is(String k) { return kind.equals(k); }
    private boolean crawls() { return is("salamander") || is("golden"); }
    public boolean isFriend() { return friend; }

    // ── What it does ─────────────────────────────────────────────────────────

    @Override
    public void update() {
        super.update();
        entity.Player p = gp.player;
        int moved = Math.abs(p.worldX - heroX) + Math.abs(p.worldY - heroY);
        heroX = p.worldX;
        heroY = p.worldY;
        still = moved > 0 || p.attacking ? 0 : still + 1;
        double dx = x - p.getCenterX(), dy = y - p.worldY - gp.tileSize * 7 / 8.0, far = Math.hypot(dx, dy);
        switch (kind) {
            case "frog" -> frog(dx, dy, far);
            case "fish" -> swim();
            case "moths" -> scared = far < gp.tileSize * 1.6 && moved > 0;
            default -> crawl(dx, dy, far, moved);
        }
        if (is("fish") || is("moths")) return;
        worldX = Math.round(x) - gp.tileSize / 2;
        worldY = Math.round(y) - gp.tileSize * 3 / 4;
    }

    private void crawl(double dx, double dy, double far, int moved) {
        int ts = gp.tileSize;
        moves = false;
        if (friend) {
            follow(far);
            return;
        }
        if (far < ts * 3.5 && (gp.player.attacking || moved > 7) || far < ts * 1.3 && moved > 0 && !is("golden")) flees = 70;
        if (flees > 0) {
            flees--;
            double a = Math.atan2(dy, dx);
            if (!go((float) Math.cos(a) * 3.2f, (float) Math.sin(a) * 3.2f)) go((float) Math.cos(a + 1.2) * 3.2f, (float) Math.sin(a + 1.2) * 3.2f);
            waits = 60;
            return;
        }
        boolean comes = far < ts * 5 && far > ts * 0.95 && (still > 70 || is("golden") && gp.player.shines());
        if (comes) to(gp.player.getCenterX(), gp.player.worldY + ts * 7 / 8f, 1.1f);
        else if (far <= ts * 0.95 || --waits > 0) return;
        else if (Math.hypot(toX - x, toY - y) > 6 && to(toX, toY, 0.8f)) return;
        else {
            waits = 80 + (int) (Math.random() * 200);
            toX = homeX + (float) (Math.random() - 0.5) * ts * 3;
            toY = homeY + (float) (Math.random() - 0.5) * ts * 2;
        }
    }

    /** A friend goes with the hero, but where a secret is it stops and looks at it. */
    private void follow(double far) {
        int ts = gp.tileSize;
        if (gp.ticks() % 30 == 0) secret = gp.eHandler.secrets.nearestHidden(Math.round(x), Math.round(y), ts * 7, shown);
        if (secret != null) {
            double d = Math.hypot(secret[0] - x, secret[1] - y);
            if (d > ts * 0.9 && stuck < 40) stuck = to(secret[0], secret[1], 2.4f) ? 0 : stuck + 1;
            else if (gp.ticks() % 26 == 0) Bits.glints(gp, Math.round(x), Math.round(y) - 20, GOLD, 3);
            if (far < ts * 9) return;                             // the hero does not care
            shown.addAll(gp.eHandler.secrets.hiddenAt(secret));
            secret = null;
            stuck = 0;
        }
        if (far > ts * 1.4) stuck = to(gp.player.getCenterX(), gp.player.worldY + ts * 7 / 8f, far > ts * 3 ? 4.6f : 3f) ? 0 : stuck + 1;
        if (far > ts * 11 || stuck > 90 && far > ts * 2) {       // it finds its own ways
            Rect feet = gp.player.ground();
            x = feet.x + feet.width / 2f;
            y = feet.y + feet.height;
            stuck = 0;
            Bits.glints(gp, Math.round(x), Math.round(y) - 10, GOLD, 8);
        }
    }

    private boolean to(float tx, float ty, float speed) {
        double d = Math.hypot(tx - x, ty - y);
        if (d < 2) return true;
        float vx = (float) ((tx - x) / d * speed), vy = (float) ((ty - y) / d * speed);
        return go(vx, vy) || go(vx, 0) && Math.abs(vx) > 0.3f || go(0, vy) && Math.abs(vy) > 0.3f;
    }

    private boolean go(float vx, float vy) {
        Rect at = new Rect(Math.round(x + vx) - 10, Math.round(y + vy) - 8, 20, 8);
        if (gp.cChecker.rectHitsCollision(at) || wet(at.x + 10, at.y + 4)) return false;
        x += vx;
        y += vy;
        moves = true;
        if (Math.abs(vx) > 0.2f) flip = vx < 0;
        return true;
    }

    private boolean wet(int px, int py) { return gp.eHandler.isInWaterZone(px - 2, py - 2, 4, 4) || gp.weather.isWater(px / gp.tileSize, py / gp.tileSize) && !gp.eHandler.secrets.isOnWay(px, py); }

    private void frog(double dx, double dy, double far) {
        int ts = gp.tileSize;
        if (hop >= 0) {
            float t = Math.min(1f, ++hop / 24f);
            x = fromX + hopX * t;
            y = fromY + hopY * t;
            if (hop < 24) return;
            hop = -1;
            waits = 16;
            if (!wet(Math.round(x), Math.round(y) - 4)) return;
            Bits.plop(gp, Math.round(x), Math.round(y));
            gone = 600;
            return;
        }
        if (gone > 0) {
            if (--gone > 0 || far < ts * 4 && (gone = 60) > 0) return;
            x = homeX;
            y = homeY;
        }
        if (--waits > 0) return;
        if (far < ts * 1.9) leap(Math.atan2(dy, dx));
        else if (far > ts * 4 && Math.hypot(homeX - x, homeY - y) > ts / 2f) leap(Math.atan2(homeY - y, homeX - x));
    }

    private void leap(double angle) {
        for (int i = 0; i < 9; i++) {
            double a = angle + (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * 0.6;
            hopX = (float) Math.cos(a) * gp.tileSize * 0.9f;
            hopY = (float) Math.sin(a) * gp.tileSize * 0.7f;
            Rect at = new Rect(Math.round(x + hopX) - 8, Math.round(y + hopY) - 8, 16, 8);
            if (!wet(at.x + 8, at.y + 4) && gp.cChecker.rectHitsCollision(at)) continue;
            hop = 0;
            fromX = x;
            fromY = y;
            return;
        }
        waits = 30;
    }

    private void swim() {
        int ts = gp.tileSize;
        for (float[] f : fish) {
            double px = f[0] - gp.player.getCenterX(), py = f[1] - gp.player.getCenterY();
            if (f[4] <= 0 && Math.hypot(px, py) < ts * 1.5) {
                f[4] = 50;
                f[2] = (float) Math.atan2(py, px);
            }
            if (f[4] > 0) f[4]--;
            else {
                f[2] += (float) (Math.random() - 0.5) * 0.16f;
                if (Math.hypot(f[0] - homeX, f[1] - homeY) > ts * 1.4) f[2] = (float) Math.atan2(homeY - f[1], homeX - f[0]);
            }
            float fast = f[4] > 0 ? 2.6f : f[3];
            float nx = f[0] + (float) Math.cos(f[2]) * fast, ny = f[1] + (float) Math.sin(f[2]) * fast * 0.7f;
            if (gp.eHandler.isWaterThere(new Rect(Math.round(nx) - 12, Math.round(ny) - 6, 24, 12)) || gp.weather.isWater((int) nx / ts, (int) ny / ts)) {
                f[0] = nx;
                f[1] = ny;
            } else f[2] += 2.4f;
        }
    }

    // ── The golden one ───────────────────────────────────────────────────────

    @Override public boolean isUsable() { return is("golden") && !friend; }

    @Override
    public void interact() {
        if (!isUsable()) return;
        if (!gp.player.shines()) {
            gp.ui.news.no("It wants a glow berry");
            gp.playSE(SFX.WOOD, 0.3f, 1.6f);
            return;
        }
        friend = true;
        gp.nearbyInteractable = null;
        flees = 0;
        gp.playSE(SFX.GOT_GEM, 0.6f, 1.6f);
        Bits.glints(gp, Math.round(x), Math.round(y) - 14, GOLD, 14);
        gp.ui.news.say("It follows you. Where it stops, something is hidden.", GOLD, null, 260);
    }

    @Override public void onAttackHit(Entity player) { if (!friend) flees = 90; }

    // ── How it looks ─────────────────────────────────────────────────────────

    private static Sprite skin(int row, int frame) {
        if (skins == null) {
            Sprite s = SecretArt.anywhere("salamander");
            if (s == null) return null;
            skins = new Sprite[8];
            for (int i = 0; i < 8; i++) skins[i] = s.getSubimage(i % 4 * W, i / 4 * H, W, H);
        }
        return skins[row * 4 + frame];
    }

    private int px() { return gp.tileSize / 16; }

    @Override
    public void drawFlat(GdxRenderer g2) {
        if (!is("fish") || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        int p = px();
        for (int i = 0; i < fish.length; i++) {
            float[] f = fish[i];
            int dir = Math.cos(f[2]) < 0 ? -1 : 1, tail = gp.ticks() / (f[4] > 0 ? 4 : 10) % 2 == 0 ? 0 : p;
            int fx = Math.floorDiv(Math.round(f[0]), p) * p - gp.viewLeft(), fy = Math.floorDiv(Math.round(f[1]), p) * p - gp.viewTop();
            Color c = i == 1 ? KOI : DEEP;
            g2.setAlpha(i == 1 ? 0.8f : 0.5f);
            block(g2, fx - 2 * p, fy, 5 * p, 2 * p, c);
            block(g2, fx - p, fy - p, 3 * p, p, c);
            block(g2, fx - (dir > 0 ? 4 * p : -3 * p), fy - p + tail, 2 * p, 2 * p, c);
            if (i == 1) block(g2, fx, fy, p, p, PALE);
        }
        g2.setAlpha(1f);
    }

    private static void block(GdxRenderer g2, int x, int y, int w, int h, Color c) { g2.drawBlock(x, y, w, h, c); }

    @Override
    public void draw(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        int p = px();
        switch (kind) {
            case "fish" -> { if (gp.mapEditor.isActive()) drawFlat(g2); }
            case "moths" -> { for (int i = 0; i < 3; i++) Critter.drawMoth(g2, gp, moth(i, true) - gp.viewLeft(), moth(i, false) - gp.viewTop(), (gp.ticks() / 6 + i) % 2); }
            case "frog" -> {
                if (gone > 0) return;
                int up = hop < 0 ? 0 : (int) (Math.sin(hop / 24.0 * Math.PI) * 26);
                Critter.drawFrog(g2, gp, snap(x) - gp.viewLeft(), snap(y) - up - gp.viewTop(), hop < 0 && (gp.ticks() + worldX) % 260 < 8 ? 1 : 0, hop >= 0);
            }
            default -> {
                Sprite s = skin(is("golden") ? 1 : 0, moves ? gp.ticks() / (flees > 0 || friend ? 4 : 8) % 4 % 3 : still > 70 ? 3 : 0);
                if (s == null) return;
                int sx = snap(x) - W * p / 2 - gp.viewLeft(), sy = snap(y) - H * p - gp.viewTop();
                if (flip) g2.drawImage(s, sx + W * p, sy, -W * p, H * p);
                else g2.drawImage(s, sx, sy, W * p, H * p);
            }
        }
    }

    private int snap(float v) { return Math.floorDiv(Math.round(v), px()) * px(); }

    private int moth(int i, boolean across) {
        double t = gp.ticks() * (0.017 + i * 0.004) + i * 2.1, wide = gp.tileSize * (scared ? 1.5 : 0.8);
        return across ? snap((float) (homeX + Math.sin(t) * wide)) : snap((float) (homeY - gp.tileSize * 0.6 + Math.sin(t * 1.7 + i) * wide * 0.5));
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (is("fish") || is("moths") || gone > 0 || !gp.isEntityInViewport(this, gp.tileSize) || wet(Math.round(x), Math.round(y) - 4)) return;
        if (is("frog")) entity.GroundShadow.oval(g2, snap(x) - gp.viewLeft(), snap(y) - px() - gp.viewTop(), 8, 0, px(), 1f);
        else entity.GroundShadow.oval(g2, snap(x) + px() - gp.viewLeft(), snap(y) - 4 * px() - gp.viewTop(), 18, 0, px(), 1f); // it is seen from above, flat on the ground
    }

    public void addLight(environment.Lightning l) {
        if (!gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        if (is("moths")) l.addLight(moth(0, true), moth(0, false), gp.tileSize * 3 / 2, TEAL, 0.3f);
        else if (is("golden")) l.addLight(Math.round(x), Math.round(y) - 8, gp.tileSize * 3 / 2, GOLD, 0.28f);
    }

    @Override
    public Rect artBounds() {
        int ts = gp.tileSize;
        return crawls() ? new Rect(Math.round(x) - W * px() / 2, Math.round(y) - H * px(), W * px(), H * px()) : new Rect(worldX, worldY, ts, ts);
    }

    @Override public Sprite portraitSprite() { return switch (kind) { case "frog" -> Critter.icon(true); case "moths" -> Critter.icon(false); default -> skin(is("golden") ? 1 : 0, 0); }; }
}
