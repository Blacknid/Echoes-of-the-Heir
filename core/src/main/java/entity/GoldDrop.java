package entity;

import audio.SFX;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/**
 * A coin or a gold nugget that jumps out of something, bounces, and then lies on the ground until the player walks
 * over it. It lives among the particles; whatever still lies there when the map is left or the game is saved counts
 * as picked up.
 */
public final class GoldDrop extends Entity {

    /** What a nugget is worth. */
    public static final int NUGGET = 100;
    private static final int MOST = 12;                          // coins at once; each is worth more then
    private static final Color GLINT = new Color(255, 250, 220);

    private final int value, px;
    private final boolean nugget;
    private Entity item;                                         // something else than gold
    private final Sprite picture;
    private float fx, fy, z, vx, vy, vz;
    private int age, bounces;
    private boolean taken;
    private map.Brink brink;                                     // the hill it is up on; it only falls where one can get at it
    private int outX, outY, stuck;
    private Boolean far;                                         // it lies where one can hardly get: it comes from further away
    private final boolean wet;                                   // it was in the water from the start

    private GoldDrop(GamePanel gp, int value, boolean nugget, Sprite picture, double x, double y, double angle, double speed) {
        super(gp);
        this.value = value;
        this.nugget = nugget;
        this.picture = picture;
        px = Bits.pixel(gp);
        fx = (float) x;
        fy = (float) y;
        z = 10;
        vx = (float) (Math.cos(angle) * speed);
        vy = (float) (Math.sin(angle) * speed * 0.75);
        vz = (nugget ? 3.4f : 2.2f) + (float) Math.random() * 1.8f;
        solidArea.x = solidArea.width = solidArea.height = 0;    // sorted by the point on the ground
        solidArea.y = gp.tileSize;
        depthSortYOffset = -gp.tileSize;
        worldX = (int) fx;
        worldY = (int) fy;
        brink = map.Brink.of(gp, this, x, y);
        wet = isWater(fx, fy);
        for (int i = 0; i < 30 && staysUp(fx, fy); i++) fy -= 2;
        worldY = (int) fy;
    }

    /** One of three pictures side by side, standing on its lower edge. */
    private static Sprite picture(String name, int which) {
        Sprite sheet = util.ResourceCache.loadImageIfPresent("/res/Interactive/" + name + ".png");
        if (sheet == null || sheet.isHeadless()) return null;
        int w = sheet.nativeWidth() / 3;
        return sheet.getSubimage(which * w, 0, w, sheet.nativeHeight());
    }

    /** Let coins worth this much jump out of a place on the ground, away from the player. */
    public static void scatter(GamePanel gp, int amount, int x, int foot) {
        if (amount <= 0) return;
        if (picture("coins_ground", 0) == null) {                // nothing to show: straight into the purse
            gp.player.coin += amount;
            return;
        }
        for (int i = 0, left = amount; left > 0; i++) {
            int worth = i == MOST - 1 ? left : Math.min(left, Math.max(left / (2 * MOST), 1 + (int) (Math.random() * Math.random() * 5)));
            left -= worth;
            drop(gp, worth, false, picture("coins_ground", worth < 2 ? 0 : worth < 4 ? 1 : 2), x, foot);
        }
    }

    /** A real gold nugget. */
    public static void nugget(GamePanel gp, int x, int foot) {
        Sprite s = picture("gold_nuggets", (int) (Math.random() * 3));
        if (s == null) gp.player.coin += NUGGET;
        else drop(gp, NUGGET, true, s, x, foot);
    }

    /** Any item. It stays on the ground as long as there is no room in the bag. */
    public static void item(GamePanel gp, Entity item, int x, int foot) {
        if (item == null) return;
        if (item.down1 == null || item.down1.isHeadless()) { gp.player.canObtainItem(item); return; }
        Sprite small = GroundItem.small(item); // as it lies there
        GoldDrop g = new GoldDrop(gp, 0, true, small == null ? item.down1 : small, x, foot, Math.random() * 2 * Math.PI, 0.8);
        g.item = item;
        gp.particleList.add(g);
    }

    private static void drop(GamePanel gp, int worth, boolean nugget, Sprite s, int x, int foot) {
        double away = Math.atan2(foot - 10 - gp.player.getCenterY(), x - gp.player.getCenterX());
        double angle = away + (Math.random() + Math.random() - 1) * 2.2; // mostly with the blow, some aside, a few back
        gp.particleList.add(new GoldDrop(gp, worth, nugget, s, x, foot, angle, nugget ? 1 + Math.random() : 0.5 + Math.random() * 2.6));
    }

    /** How much still lies on the ground. */
    public static int lying(GamePanel gp) {
        int sum = 0;
        for (Entity e : gp.particleList) if (e instanceof GoldDrop g && g.alive) sum += g.value;
        return sum;
    }

    /** The map is left: take the rest along. */
    public static void collectAll(GamePanel gp) {
        for (Entity e : gp.particleList) if (e instanceof GoldDrop g && g.alive) g.give(false);
    }

    private void give(boolean heard) {
        if (item != null) {
            if (!gp.player.take(item)) { taken = false; age = -120; return; } // no room, perhaps later
            alive = false;
            return;
        }
        alive = false;
        if (nugget) gp.player.gotNugget(picture);
        else gp.player.gotGold(value, heard);
    }

    @Override
    public void update() {
        age++;
        float dx = gp.player.getCenterX() - fx, dy = gp.player.worldY + gp.tileSize - 8 - fy;
        if (taken) {                                             // up into the hand
            float far = (float) Math.hypot(dx, dy);
            z += (22 - z) * 0.3f;
            if (far <= 8 || age > 12) {
                give(true);
                return;
            }
            float pace = Math.min(far, 3 + age);
            fx += dx / far * pace;
            fy += dy / far * pace;
        } else if (z > 0f || vz > 0f) {
            if (outX != 0 || outY != 0) {                        // beside the wall it came down from
                if (stuck < 60 && solidAt(fx, fy)) {
                    stuck++;
                    fx += outX * 1.5f;
                    fy += outY * 1.5f;
                }
            }
            if (solidAt(fx + vx, fy)) vx *= -0.5f;
            if (solidAt(fx, fy + vy)) vy *= -0.5f;
            fx += vx;
            fy += vy;
            goesOver();
            z += vz;
            vz -= 0.28f;
            if (z <= 0f) {
                z = 0f;
                vz = ++bounces < 3 && vz < -1.2f ? -vz * 0.4f : 0f;
                vx *= 0.55f;
                vy *= 0.55f;
                if (vz == 0f) vx = vy = 0f;
            }
        } else if (age > 20 && !gp.player.playerDying && Math.abs(dx) < (isFar() ? 90 : nugget ? 30 : 26) && Math.abs(dy) < (isFar() ? 90 : 22) && (item == null || gp.player.hasRoomFor(item)) && !gp.eHandler.secrets.apart(this, gp.player)) {
            taken = true;
            age = 0;
        }
        worldX = (int) fx;
        worldY = (int) fy;
    }

    private boolean isFar() {
        if (far != null) return far;
        far = true;
        for (int ox = -18; ox <= 18; ox += 6) for (int oy = -12; oy <= 16; oy += 4) if (!gp.cChecker.hitsWall(this, new gfx.geom.Rect(worldX + ox - 12, worldY + oy - 10, 24, 20), false)) far = false;
        return far;
    }

    private boolean isWater(float x, float y) {
        return gp.weather.isWater(Math.floorDiv((int) x, gp.tileSize), Math.floorDiv((int) y, gp.tileSize)) && gp.eHandler.secrets.decks.on(this) == null
            && !(gp.eHandler.secrets.hasWays() && gp.eHandler.secrets.isOnWay((int) x, (int) y));
    }

    private boolean staysUp(float x, float y) { return brink != null && brink.beyond((int) x, (int) y) != null && !brink.isSafe((int) x, (int) y); }

    /** Down from a hill or a bridge, see Particle. */
    private void goesOver() {
        for (int i = 0; i < 4 && brink != null; i++) {
            map.Brink.Fall f = brink.beyond((int) fx, (int) fy);
            if (f == null || f.down() > 0 && !brink.isSafe((int) fx, (int) fy) && i == 0) return;
            map.Brink was = brink;
            brink = f.next();
            if (f.down() == 0) continue;
            fy += f.down();
            z += f.down();
            outX = f.x();
            outY = f.y();
            worldX = (int) fx;
            worldY = (int) fy;
            was.left(this);
            bounces = 0;
        }
    }

    /** Walls, and what stands around: it must not end up where nobody can get to it. */
    private boolean solidAt(float x, float y) {
        if (staysUp(x, y) || !wet && brink == null && isWater(x, y)) return true;
        boolean wall = gp.cChecker.rectHitsCollision(this, new gfx.geom.Rect((int) x - 2, (int) y - 2, 4, 4));
        if (brink == null ? wall || gp.eHandler.secrets.decks.on(this) == null && map.Brink.isRock(gp, (int) x, (int) y) : brink.stops((int) x, (int) y, wall)) return true;
        for (Entity t : gp.iTile) {
            if (t == null || !t.collision) continue;
            int left = t.worldX + t.solidArea.x, top = t.worldY + t.solidArea.y;
            if (x > left && x < left + t.solidArea.width && y > top && y < top + t.solidArea.height) return true;
        }
        return false;
    }

    private int left() { return Math.floorDiv(worldX, px) * px - gp.getCamWorldX() + gp.player.screenX; }
    private int top()  { return Math.floorDiv(worldY, px) * px - gp.getCamWorldY() + gp.player.screenY; }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        GroundShadow.Feet f = GroundShadow.feet(picture);
        GroundShadow.oval(g2, left(), top(), f.width() * picture.nativeWidth() + 1, z / px, px, 1f);
    }

    @Override
    public void draw(GdxRenderer g2) {
        int w = picture.nativeWidth() * px, h = picture.nativeHeight() * px;
        int x = left() - w / 2 / px * px, y = top() - h + px - Math.round(z / px) * px;
        g2.setAlpha(1f);
        g2.drawImage(picture, x, y, w, h);
        int glint = (age + value * 37 + (int) fx) % (nugget ? 70 : 140);
        if (z > 0f || taken || glint > 9) return;
        int arm = (glint < 3 || glint > 6 ? 0 : 1) + (nugget ? 1 : 0), cx = x + w * 3 / 5 / px * px, cy = y + h - (nugget ? 8 : 4) * px;
        g2.setColor(GLINT);
        g2.fillRect(cx - arm * px, cy, (2 * arm + 1) * px, px);
        g2.fillRect(cx, cy - arm * px, px, (2 * arm + 1) * px);
    }

    /** The sound of the n-th coin in a row. */
    static void sound(GamePanel gp, int n) { gp.playSE(SFX.GOT_GEM, 0.6f, Math.min(1.7f, 1f + n * 0.06f)); }
}
