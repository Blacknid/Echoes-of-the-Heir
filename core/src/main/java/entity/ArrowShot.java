package entity;

import java.util.HashSet;
import java.util.Set;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Cone;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_GrassPatch;
import tile.IT_Prop;
import tile.interactiveTile;

/**
 * An arrow of the hero: it flies, stays in what it hits, and waits there to be taken again. All that lie about still belong to them
 * (see {@link Bow}), so nothing is lost when the map is left.
 */
public final class ArrowShot extends Entity {

    /** HANGS: in something above the ground. */
    private enum Way { FLIES, FALLS, LIES, HANGS }

    private static final int HIGH = 20, SHAKES = 12, FOUND_LASTS = 60 * 90;   // screen pixels above the ground; ticks
    private static final double SINKS = 0.28;                                 // the last part of the way, where it comes down

    private final Bow bow;
    private final int px;
    private final Set<Entity> met = new HashSet<>();
    private Way way = Way.FLIES;
    private double angle;
    private float x, y, z, vx, vy, vz;      // on the ground; above it
    private float sx, sy;                   // where it was shot
    private float speed, left, whole;
    private float power;                    // 0..1 of a full pull
    boolean perfect;
    private boolean through, flat, over;    // goes through one more; lies on its side; has left the hill it was shot from
    private int up, age, still;             // how high the shooter stood; ticks since it came to rest
    private Entity host;                    // what it is in
    private float hx, hy;
    /** Only borrowed: nobody takes it up. */
    final boolean lent;
    /** It is not one of theirs yet. */
    final boolean found;

    private ArrowShot(GamePanel gp, Bow bow, boolean lent, boolean found) {
        super(gp);
        this.bow = bow;
        this.lent = lent;
        this.found = found;
        px = Bits.pixel(gp);
        name = "Arrow";
        alive = true;
        collision = false;
        solidArea.setBounds(0, gp.tileSize, 0, 0);
        depthSortYOffset = -gp.tileSize;
    }

    static ArrowShot fly(GamePanel gp, Bow bow, double angle, float power, float tiles, boolean perfect, int up, boolean lent) {
        ArrowShot a = new ArrowShot(gp, bow, lent, false);
        a.angle = angle;
        a.x = gp.player.getCenterX();
        a.y = gp.player.getCenterY() + HIGH;
        a.z = HIGH;
        a.sx = a.x;
        a.sy = a.y;
        a.power = power;
        a.through = a.perfect = perfect;
        a.up = up;
        a.speed = 9f + 7f * power;
        a.left = a.whole = tiles * gp.tileSize;
        a.place();
        a.deckPlace = null;
        gp.eHandler.secrets.decks.follow(a, gp.player);
        gp.particleList.add(a);
        return a;
    }

    /** One that somebody else has lost. */
    static void drop(GamePanel gp, Bow bow, int x, int y) {
        ArrowShot a = new ArrowShot(gp, bow, false, true);
        a.x = x;
        a.y = y;
        a.angle = Math.random() * 2 * Math.PI;
        a.falls((float) Math.random() - 0.5f, 0.6f);
        a.z = HIGH;
        a.place();
        gp.particleList.add(a);
    }

    boolean flies() { return way == Way.FLIES; }
    public boolean isLentAndFlying() { return lent && alive && (way == Way.FLIES || way == Way.FALLS); }
    double angle()  { return angle; }
    float power()   { return power; }
    /** Its point, as it is seen. */
    int pointX() { return Math.round(x + (float) (Math.cos(angle) * BowArt.halfLength() * px)); }
    int pointY() { return Math.round(y - z + (float) (Math.sin(angle) * BowArt.halfLength() * px)); }

    private void place() {
        worldX = Math.round(x);
        worldY = Math.round(y);
    }

    private map.Decks decks() { return gp.eHandler.secrets.decks; }

    @Override
    public void update() {
        age++;
        switch (way) {
            case FLIES -> flies(speed);
            case FALLS -> falling();
            default    -> rests();
        }
        place();
    }

    // ── In the air ───────────────────────────────────────────────────────────

    private void flies(float far) {
        int steps = Math.max(1, (int) Math.ceil(far / 6));
        float step = far / steps;
        gp.stirring.rush(Math.round(x), Math.round(y), angle, gp.tileSize * 0.6, 0.6f, environment.Stirring.SHORT);
        for (int i = 0; i < steps && way == Way.FLIES; i++) {
            float nx = x + (float) Math.cos(angle) * step, ny = y + (float) Math.sin(angle) * step;
            if (outside(nx, ny)) { sticks(null); return; }
            boolean water = isWater(nx, ny);
            over = false;
            if (!water && wall(nx, ny)) {
                over = isShore(nx, ny) || gp.eHandler.secrets.heights.passes(up, Math.round(nx), Math.round(ny), angle);
                if (!over) { sticks(null); return; }
            }
            x = nx;
            y = ny;
            left -= step;
            z = (float) (HIGH * Math.min(1, Math.max(0, left) / (whole * SINKS)));
            if (things() || people() || monsters()) return;
            if (left <= 0 && !over) { lands(); return; }
            if (left < -gp.tileSize * 5) { sticks(null); return; }
        }
    }

    private boolean isWater(float px, float py) {
        return gp.weather.isWater((int) px / gp.tileSize, (int) py / gp.tileSize) || gp.eHandler.isInWaterZone((int) px - 2, (int) py - 2, 4, 4);
    }

    /** Nobody can walk down into deep water, but an arrow flies out over it. */
    private boolean isShore(float px, float py) {
        int t = gp.tileSize;
        if (decks().face((int) px / t, (int) py / t)) return false;
        for (double d = -2; d <= 2.5; d += 0.5) if (gp.weather.isWater((int) (px / t + Math.cos(angle) * d), (int) (py / t + Math.sin(angle) * d))) return true;
        return false;
    }

    private boolean wall(float px, float py) { return gp.cChecker.hitsWall(this, new Rect((int) px - 3, (int) py - 3, 6, 6), false); }

    private boolean outside(float px, float py) {
        return px < 8 || py < 8 || px > gp.tileM.currentMapCols * gp.tileSize - 8 || py > gp.tileM.currentMapRows * gp.tileSize - 8;
    }

    private Cone around(int radius) { return new Cone(Math.round(x), Math.round(y - z), radius, angle, Math.PI); }

    /** Whether the arrow, above this place on the ground, is in the box somebody or something stands with. */
    private boolean isIn(Entity e, int more) {
        int l = e.worldX + e.solidArea.x - more, t = e.worldY + e.solidArea.y - more;
        return x > l && x < l + e.solidArea.width + 2 * more && y > t && y < t + e.solidArea.height + 2 * more;
    }

    /** The trunk goes up from its foot, and the arrow flies at the height of the chest. */
    private boolean isBeforeTrunk(Entity tree) {
        int l = tree.worldX + tree.solidArea.x, foot = tree.worldY + tree.solidArea.y;
        return x > l && x < l + tree.solidArea.width && y > foot - HIGH - 4 && y <= foot;
    }

    /** By the line it flies on: how far that is from the middle of the target, from whatever side it comes. */
    private boolean meets(tile.IT_Target target) {
        if (!target.isUp()) return false;
        double cos = Math.cos(angle), sin = Math.sin(angle), dx = x - target.faceX(), dy = y - HIGH - target.faceY();
        double along = dx * cos + dy * sin, off = dy * cos - dx * sin;
        if (along < -7 || along > 12 || Math.abs(off) > target.wide()) return false;
        way = Way.HANGS;
        still = 0;
        host = target;
        x = (float) (target.faceX() - sin * off);
        y = target.foot() + (sin > 0.5 ? -8 : 4);                           // shot from behind it is seen behind it
        z = (float) (y - target.faceY() - cos * off);
        double from = Math.hypot(x - sx, y - sy) / gp.tileSize;
        if (sin > 0.5) {                                                    // its feathers look out over the rim
            x -= (float) (cos * 16);
            z += (float) (sin * 16);
        }
        hx = x - target.worldX;
        hy = y - target.worldY;
        target.isHit((int) Math.round(Math.abs(off)), from);
        return true;
    }

    private boolean things() {
        Cone cone = null;
        int near = gp.tileSize * 5;
        for (int i = 0; i < gp.iTile.length; i++) {
            interactiveTile e = gp.iTile[i];
            if (e == null || Math.abs(e.worldX - x) > near || Math.abs(e.worldY - y) > near || met.contains(e)) continue;
            if (e instanceof tile.IT_Bridge || e instanceof tile.IT_LeafPile || e instanceof tile.IT_Coins || decks().apart(this, e)) continue;
            if (e instanceof tile.IT_Target target) {
                if (!meets(target)) continue;
                return true;
            }
            if (cone == null) cone = around(9);
            if (e instanceof IT_GrassPatch plant) {
                if (main.CollisionChecker.touches(cone, plant)) {
                    met.add(plant);
                    plant.brush(angle);
                }
            } else if (e instanceof tile.IT_Lever || e instanceof tile.IT_Statue) {
                if (!main.CollisionChecker.touches(cone, e)) continue;
                e.onAttackHit(gp.player);
                bounces(e instanceof tile.IT_Statue);
                return true;
            } else if (e instanceof tile.Breakable b) {
                if (!main.CollisionChecker.touches(cone, b)) continue;
                if (gp.player.arrowBreaks(i, this)) {
                    gp.alarm(Math.round(x), Math.round(y));
                    left = Math.min(left, gp.tileSize * 0.8f);  // a little further among the pieces
                    whole = Math.max(1, left / (float) SINKS);
                    met.add(b);
                    continue;
                }
                x += (float) Math.cos(angle) * 12;                  // it was only near enough
                y += (float) Math.sin(angle) * 12;
                sticks(b);
                return true;
            } else if (e instanceof IT_Prop tree) {
                boolean leaves = tree.leafColor() != null;
                if (!isIn(tree, 3) && !(leaves && isBeforeTrunk(tree))) continue;
                if (!leaves) bounces(true);
                else {
                    tree.shotAt();
                    sticks(null);
                }
                return true;
            } else if (e.collision && !(e instanceof tile.IT_CrackedFloor) && isIn(e, 3)) {
                sticks(e);
                return true;
            }
        }
        for (Entity e : gp.obj) {
            if (e == null || e.type != TYPE_OBSTACLE || !e.collision || !isIn(e, 2) || decks().apart(this, e)) continue;
            sticks(e);
            return true;
        }
        return false;
    }

    /** Nobody of the village is ever hurt: it goes into the ground before them. */
    private boolean people() {
        for (Entity n : gp.npc) {
            if (n == null || decks().apart(this, n)) continue;
            if (n instanceof Eye eye) {
                if (!eye.invincible && main.CollisionChecker.touches(around(12), eye)) {
                    gp.player.arrowHitsEye(eye, this);
                    falls((float) -Math.cos(angle), 2f);
                    return true;
                }
            } else if (isIn(n, 12)) {
                lands();
                return true;
            }
        }
        return false;
    }

    private boolean monsters() {
        for (int i : gp.cChecker.checkEntityConeAll(this, around(11), gp.monster)) {
            Entity m = gp.monster[i];
            if (m == null || met.contains(m)) continue;
            met.add(m);
            if (m.isInvincibleTo(gp.player.sessionPlayerId())) continue;
            if (!gp.player.arrowWounds(this, i, up)) continue;
            if (m instanceof data.DataDrivenMonster d) d.wasShot();
            if (through) {
                through = false;
                continue;
            }
            if (m.dying || !m.alive) {
                falls((float) Math.cos(angle) * 0.8f, 1.6f);
                return true;
            }
            host = m;
            float wide = m.hurtPolygon != null ? m.hurtPolygon.getBounds().width : m.solidArea.width;
            hx = Math.max(-wide * 0.3f, Math.min(wide * 0.3f, x - m.getCenterX()));
            hy = Math.max(-12, Math.min(12, y - z - m.getCenterY()));
            way = Way.HANGS;
            still = 0;
            follow();
            return true;
        }
        return false;
    }

    // ── Coming to rest ───────────────────────────────────────────────────────

    /** In something that stands: a wall, a tree, or this thing. */
    private void sticks(Entity in) {
        way = Way.HANGS;
        still = 0;
        host = in;
        if (in != null) {
            hx = x - in.worldX;
            hy = y - in.worldY;
        }
        gp.playSE(SFX.WOOD, 0.45f, 1.5f);
        Bits.dust(gp, x, y - z, 2);
        gp.alarm(Math.round(x), Math.round(y));
    }

    /** At the end of its way. */
    private void lands() {
        z = 0;
        if (isWater(x, y)) {
            Bits.plop(gp, Math.round(x), Math.round(y));
            alive = false;
            bow.lost(this);
            return;
        }
        way = Way.LIES;
        still = 0;
        gp.playSE(SFX.WOOD, 0.25f, 1.9f);
        Bits.dust(gp, x, y, 2);
        gp.alarm(Math.round(x), Math.round(y));
    }

    /** Off something hard. */
    private void bounces(boolean stone) {
        gp.playSE(stone ? SFX.METAL : SFX.WOOD, 0.5f, 1.4f);
        gp.player.sparkAt(Math.round(x), Math.round(y - z));
        gp.alarm(Math.round(x), Math.round(y));
        falls((float) -Math.cos(angle) * 1.6f, 2.2f);
        vy = (float) -Math.sin(angle) * 1.6f;
    }

    private void falls(float aside, float high) {
        way = Way.FALLS;
        host = null;
        vx = aside;
        vy = 0.3f;
        vz = high;
    }

    private void falling() {
        angle += (vx < 0 ? -1 : 1) * 0.35;
        if (!wall(x + vx, y + vy)) {
            x += vx;
            y += vy;
        }
        z += vz;
        vz -= 0.25f;
        if (z > 0) return;
        z = 0;
        if (isWater(x, y)) { lands(); return; }
        way = Way.LIES;
        flat = true;
        still = SHAKES;
        gp.playSE(SFX.WOOD, 0.2f, 2f);
    }

    /** Where it is in somebody. */
    private void follow() {
        boolean behind = Math.sin(angle) > 0.5;         // it came from above: they stand before it
        x = host.getCenterX() + hx;
        float foot = host.worldY + host.solidArea.y + host.solidArea.height + (behind ? -4 : 6);
        z = foot - (host.getCenterY() + hy);
        y = foot;
    }

    private void rests() {
        still++;
        if (host != null) {
            if (host.type == TYPE_MONSTER) {
                boolean gone = host.dying || !host.alive;
                if (!gone) follow();
                else {
                    y -= 4;
                    falls((float) Math.random() - 0.5f, 1.2f);
                }
                return;                                 // nobody pulls it out of them
            }
            if (host instanceof tile.IT_Target target && !target.isUp()) {
                if (lent) alive = false;
                else falls(0, 0);
                return;
            }
            boolean there = false;
            for (Entity[] those : new Entity[][] { gp.iTile, gp.obj }) for (Entity e : those) there |= e == host;
            if (there) {
                x = host.worldX + hx;
                y = host.worldY + hy;
            } else {
                falls(0, 0);
                return;
            }
        }
        if (found && still > FOUND_LASTS) alive = false;
        if (lent || still < 14 || gp.player.playerDying || gp.player.isHopping()) return;
        double far = Math.hypot(gp.player.getCenterX() - x, gp.player.worldY + gp.tileSize * 0.7 - y);
        if (far < gp.tileSize * (way == Way.HANGS ? 1.15 : 0.62) && !decks().apart(gp.player, this) && bow.takes(this)) alive = false;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private int sx(float wx) { return Math.floorDiv(Math.round(wx), px) * px - gp.viewLeft(); }
    private int sy(float wy) { return Math.floorDiv(Math.round(wy), px) * px - gp.viewTop(); }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (way == Way.FLIES || way == Way.FALLS) GroundShadow.oval(g2, sx(x), sy(y), 7, z / px, px, 1f);
        else if (flat) GroundShadow.oval(g2, sx(x), sy(y) + px, 9, 0, px, 0.8f);
        else if (host == null && way == Way.LIES) GroundShadow.oval(g2, sx(x), sy(y), 5, 0, px, 1f);
    }

    @Override
    public void draw(GdxRenderer g2) {
        boolean stuck = way == Way.HANGS || way == Way.LIES && !flat;
        double a = angle;
        if (way == Way.LIES && !flat) a = Math.atan2(Math.abs(Math.sin(angle)) * 0.35 + 0.75, Math.cos(angle)); // the feathers up, the point down
        if (stuck && still < SHAKES) a += (still / 2 % 2 == 0 ? 1 : -1) * 0.1 * (1 - still / (double) SHAKES);
        Sprite s = BowArt.arrow(a, stuck);
        if (s == null) return;
        double back = stuck ? BowArt.halfLength() - BowArt.HEAD * 0.8 : 0; // the end of what is seen is at the place
        int size = BowArt.SIZE * px, cx = sx(x) - (int) Math.round(Math.cos(a) * back) * px, cy = sy(y - z) - (int) Math.round(Math.sin(a) * back) * px;
        if (found && still > FOUND_LASTS - 180 && still / 6 % 2 == 0) return;
        if (way == Way.FLIES && age > 1) {                                  // two thin lines of air behind it
            g2.setColor(gfx.Color.WHITE);
            for (int d = 0; d < 9; d++) {
                g2.setAlpha(0.5f * (1 - d / 9f) * (0.5f + power / 2));
                double u = -BowArt.halfLength() - 2 - d * 2;
                g2.fillRect(cx + (int) Math.round(Math.cos(a) * u) * px, cy + (int) Math.round(Math.sin(a) * u) * px, px, px);
            }
            g2.setAlpha(1f);
        }
        g2.drawImage(s, cx - size / 2, cy - size / 2, size, size);
    }
}
