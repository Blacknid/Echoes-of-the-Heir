package entity;

import audio.SFX;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Cone;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * The sword the player has thrown: it flies, hits, comes down, lies there and is taken again or called back.
 * All the while it is a thing on the map like any other that was put down (see MapManager.leave), so it cannot get lost.
 */
public final class ThrownSword {

    /** HITS: it has struck something hard and hangs there for a moment. */
    private enum Way { OUT, HITS, LIES, WAKES, BACK }

    private static final int HITS_TICKS = 4;
    private static final double[] BOUNCE = { 1.25, 1.05, 0.85, 0.65, 0.45 }, ASIDE = { 1.6, 1.4, 1.2 }; // tiles it flies off, the first that has room

    private static final int RADIUS = 20, FOOT = 20, WAKES_TICKS = 10;    // pixels; how far the ground is below its middle
    private static final float BACK_SPEED = 9f, BACK_FASTEST = 19f, BACK_DAMAGE = 0.75f;
    private static final Color PALE = new Color(255, 246, 214), INK = new Color(38, 26, 30), GOLD = new Color(255, 214, 96);

    private final GamePanel gp;
    private final Player player;
    private final java.util.Set<Entity> met = new java.util.HashSet<>();
    private Entity item;
    private Way way = Way.LIES;
    private float x, y, speed, left;                                      // its middle in the world; how far it still flies
    private double angle;
    private int turn, ticks, fromX, fromY, safeX, safeY;                  // safe: the last place where it can lie and be reached
    private boolean overWater, spent;
    private float flamesAt;

    ThrownSword(GamePanel gp, Player player) {
        this.gp = gp;
        this.player = player;
    }

    public Entity item() { return item; }
    boolean isAway() { return item != null; }
    boolean isInAir(Entity e) { return e != null && e == item && (way == Way.OUT || way == Way.HITS || way == Way.BACK); }

    /** For the save: where it lies, or would. */
    public int[] restsAt(Entity e) {
        return e == item && way != Way.LIES ? new int[] { safeX - gp.tileSize / 2, safeY - gp.tileSize * 3 / 4 } : new int[] { e.worldX, e.worldY };
    }

    void forget() { item = null; }

    /** From a save. */
    public void lies(Entity e) {
        item = e;
        way = Way.LIES;
    }

    /** Its data was read again. */
    public void swap(Entity old, Entity now) { if (old == item) item = now; }

    /** Out of the hand. False if the map has no room for one thing more. */
    boolean fly(Entity weapon, double angle) {
        weapon.tmxId = 0;
        weapon.lying = GroundItem.SETTLED;
        weapon.pull = 0;
        x = player.getCenterX();
        y = player.getCenterY();
        fromX = (int) x;
        fromY = player.worldY + player.solidArea.y + player.solidArea.height / 2;
        safeX = fromX;
        safeY = fromY;
        this.angle = angle;
        weapon.worldX = (int) x - gp.tileSize / 2;
        weapon.worldY = (int) y + FOOT - gp.tileSize * 3 / 4;
        if (!gp.mapManager.leave(weapon)) return false;
        item = weapon;
        item.deckPlace = null;
        gp.eHandler.secrets.decks.follow(item, player);
        way = Way.OUT;
        ThrowStyle style = weapon.traits.thrown();
        speed = style.speed;
        left = gp.tileSize * (style.tiles + (player.strongArmUnlocked ? 2 : 0));
        turn = ticks = 0;
        flamesAt = gp.tileSize * 0.6f;
        overWater = spent = false;
        met.clear();
        return true;
    }

    /** It has only just left the hand, or comes down this moment. */
    boolean isBusy() { return way == Way.OUT && ticks < 14 || way == Way.HITS || way == Way.LIES && item.lying < GroundItem.FLY; }

    /** Whether it comes when it is called. */
    boolean canCome() { return item != null && (player.callBackUnlocked || item.traits.thrown() == ThrowStyle.OATH); }

    void call() {
        if (item == null || way == Way.BACK || way == Way.WAKES || way == Way.LIES && item.lying < GroundItem.FLY) return;
        met.clear();
        ticks = 0;
        speed = BACK_SPEED;
        if (way == Way.OUT || way == Way.HITS) {
            way = Way.BACK;
        } else {
            way = Way.WAKES;
            item.lying = GroundItem.SETTLED;
            x = item.worldX + gp.tileSize / 2f;
            y = GroundItem.foot(item) - FOOT;
            safeX = (int) x;
            safeY = GroundItem.foot(item);
        }
        gp.playSE(SFX.CHARGED, 0.7f, 1.4f);
    }

    /** One step of the game. */
    void update() {
        if (item == null) return;
        if (!gp.mapManager.currentMapId.equals(item.leftOn)) {            // somebody else has it, or the player left without it
            item = null;
            return;
        }
        ticks++;
        switch (way) {
            case OUT   -> flies();
            case HITS  -> { if (ticks > HITS_TICKS) lands(); }
            case LIES  -> waits();
            case WAKES -> wakes();
            case BACK  -> comes();
        }
    }

    private int middle() { return item.worldX + gp.tileSize / 2; }

    private void waits() {
        if (item.lying < GroundItem.FLY || player.playerDying) return;
        double far = Math.hypot(player.getCenterX() - middle(), player.worldY + gp.tileSize * 0.75 - GroundItem.foot(item));
        if (far < gp.tileSize * 0.62 && !gp.eHandler.secrets.decks.apart(player, item)) caught();
    }

    /** It shakes, and leaves the ground. */
    private void wakes() {
        item.pull = Math.min(ticks * 2, GroundItem.FREE - 1);
        if (ticks == 2) gp.playSE(SFX.SCRAPE, 0.35f, 1.6f);
        if (ticks < WAKES_TICKS) return;
        GroundItem.leavesGround(item);
        item.pull = 0;
        way = Way.BACK;
    }

    private void flies() {
        ThrowStyle style = item.traits.thrown();
        turn += style == ThrowStyle.HEAVY ? 24 : 33;
        if (ticks % 7 == 1) gp.playSE(SFX.WEAPON_SWING, 0.28f, style == ThrowStyle.HEAVY ? 0.9f : 1.5f);
        int steps = Math.max(1, (int) Math.ceil(speed / 7));
        for (int i = 0; i < steps; i++) {
            float step = speed / steps, nx = x + (float) Math.cos(angle) * step, ny = y + (float) Math.sin(angle) * step;
            boolean water = isWater(nx, ny + FOOT);
            if (outside(nx, ny) || !water && wall(nx, ny + FOOT)) {
                boolean side = wall(nx, y + FOOT), end = wall(x, ny + FOOT);
                bounces(nx, ny, side == end ? angle + Math.PI : side ? Math.PI - angle : -angle);
                return;
            }
            x = nx;
            y = ny;
            overWater |= water;
            if (!overWater && player.roomAt(fromX, fromY, (int) x, (int) y + FOOT)) {
                safeX = (int) x;
                safeY = (int) y + FOOT;
            }
            if (!spent && hitsThings()) {
                bounces(x, y, angle + Math.PI);
                return;
            }
            if (!spent) hitsMonsters(style.damage * (player.strongArmUnlocked ? 1.2f : 1f), style);
            left -= step;
            flamesAt -= step;
            if (style == ThrowStyle.FIRE && flamesAt <= 0 && !water) {
                player.layFlame((int) x, (int) y + FOOT, item);
                flamesAt = 34;
            }
            if (left <= 0) {
                lands();
                return;
            }
        }
        place();
    }

    /** To the hand, through everything. */
    private void comes() {
        turn -= 36;
        speed = Math.min(BACK_FASTEST, speed + 0.6f);
        if (ticks % 7 == 1) gp.playSE(SFX.WEAPON_SWING, 0.28f, 1.7f);
        double dx = player.getCenterX() - x, dy = player.getCenterY() - y, far = Math.hypot(dx, dy);
        if (far <= speed + 14 || ticks > 300) {
            caught();
            return;
        }
        angle = Math.atan2(dy, dx);
        x += (float) (dx / far * speed);
        y += (float) (dy / far * speed);
        ThrowStyle style = item.traits.thrown();
        hitsMonsters(style.damage * BACK_DAMAGE, style);
        place();
    }

    private void place() {
        gp.stirring.rush(Math.round(x), Math.round(y) + FOOT, angle, gp.tileSize * 1.2, 1f, environment.Stirring.LONG);
        item.worldX = Math.round(x) - gp.tileSize / 2;
        item.worldY = Math.round(y) + FOOT - gp.tileSize * 3 / 4;
    }

    private Cone around() { return new Cone((int) x, (int) y, RADIUS, angle, Math.PI); }

    private boolean isWater(float px, float py) {
        return gp.weather.isWater((int) px / gp.tileSize, (int) py / gp.tileSize) || gp.eHandler.isInWaterZone((int) px - 4, (int) py - 4, 8, 8);
    }

    private boolean wall(float px, float py) { return gp.cChecker.hitsWall(item, new Rect((int) px - 4, (int) py - 4, 8, 8), false); }

    private boolean outside(float px, float py) {
        float half = gp.tileSize / 2f;
        return px < half || py < half || px > gp.tileM.currentMapCols * gp.tileSize - half || py > gp.tileM.currentMapRows * gp.tileSize - half;
    }

    /** Levers, crates, grass and the like. True if it goes no further. */
    private boolean hitsThings() {
        Cone cone = around();
        boolean stops = false;
        for (int i : gp.cChecker.checkEntityConeAll(item, cone, gp.iTile)) {
            if (met.add(gp.iTile[i])) stops |= player.throwHits(item, angle, i);
        }
        for (Entity e : gp.obj) {
            if (e != null && e != item && e.type == Entity.TYPE_OBSTACLE && e.collision && main.CollisionChecker.touches(cone, e) && !gp.eHandler.secrets.decks.apart(item, e)) stops = true;
        }
        return stops;
    }

    private void hitsMonsters(float damage, ThrowStyle style) {
        for (int i : gp.cChecker.checkEntityConeAll(item, around(), gp.monster)) {
            Entity m = gp.monster[i];
            if (m == null || met.contains(m) || m.isInvincibleTo(player.sessionPlayerId())) continue;
            met.add(m);
            if (!player.throwWounds(item, angle, i, damage) || way == Way.BACK || style.goesThrough()) continue;
            spent = true;                                                 // it falls a little behind them
            left = Math.min(left, gp.tileSize * 0.7f);
            return;
        }
    }

    /** It strikes something hard and will fly off it, this way if there is room, and come down in the ground. */
    private void bounces(float atX, float atY, double off) {
        if (!overWater) comesDown(off);
        way = Way.HITS;
        ticks = 0;
        place();
        gp.playSE(SFX.METAL, 0.7f, 1.1f);
        Bits.dust(gp, atX, atY + 6, 4);
        gp.screenShake.kick(angle, 5f);
        player.sparkAt(Math.round(atX), Math.round(atY));
    }

    /**
     * Where it comes down: off the wall first, else straight back, else to a side if somebody stands close before the wall.
     * If there is no room it comes back to the one who threw it, who catches it.
     */
    private void comesDown(double off) {
        double back = angle + Math.PI, turned = Math.IEEEremainder(back - off, 2 * Math.PI);
        double[] ways = { off, off + turned / 2, back }, sides = { back + 0.8, back - 0.8, back + 1, back - 1 };
        if (findsRoom(ways, BOUNCE, true) || findsRoom(sides, ASIDE, true)) return;
        findsRoom(ways, BOUNCE, false);
    }

    /** @param clear only where it is well away from what it struck, and from the one who threw it */
    private boolean findsRoom(double[] ways, double[] far, boolean clear) {
        for (double tiles : far) for (double a : ways) {
            double dx = Math.cos(a) * tiles * gp.tileSize, dy = Math.sin(a) * tiles * gp.tileSize * 0.85;
            int tx = (int) (x + dx), ty = (int) (y + FOOT + dy);
            if (clear && (Math.hypot(tx - fromX, ty - fromY) < gp.tileSize * 0.8 || -dx * Math.cos(angle) - dy * Math.sin(angle) < gp.tileSize * 0.7)) continue;
            if (!player.roomAt(safeX, safeY, tx, ty)) continue;
            safeX = tx;
            safeY = ty;
            return true;
        }
        return false;
    }

    private void lands() {
        int[] spot = safeX == fromX && safeY == fromY ? player.freeSpot() : null;
        if (spot != null) {
            safeX = spot[0];
            safeY = spot[1];
        }
        way = Way.LIES;
        item.worldX = safeX - gp.tileSize / 2;
        item.worldY = safeY - gp.tileSize * 3 / 4;
        GroundItem.toss(item, Math.round(x), Math.round(y) + FOOT);
    }

    /** Called by GroundItem when something comes down. */
    void struckGround(Entity e) {
        if (e == item && e.traits.thrown() == ThrowStyle.HEAVY) player.quakeAt(middle(), GroundItem.foot(e));
    }

    private Entity taken() {
        Entity e = item;
        item = null;
        e.pull = 0;
        e.lying = GroundItem.SETTLED;
        return e;
    }

    private void caught() { player.catches(taken()); }

    /** The player leaves the map or has to begin again: it is in the bag without a word. */
    public void bringBack() { if (item != null) player.hasAgain(taken()); }

    // ── How it looks ─────────────────────────────────────────────────────────

    private static int snap(float v, int px) { return Math.floorDiv(Math.round(v), px) * px; }

    void drawShadow(GdxRenderer g2) {
        int px = Bits.pixel(gp);
        GroundShadow.oval(g2, snap(x, px) - gp.viewLeft(), snap(y + FOOT, px) - gp.viewTop(), 15, 12, px, 1f);
    }

    void draw(GdxRenderer g2) {
        int px = Bits.pixel(gp), sx = snap(x, px) - gp.viewLeft(), sy = snap(y, px) - gp.viewTop();
        double cos = Math.cos(angle), sin = Math.sin(angle);
        Color light = item.glow != null ? item.glow : PALE;
        if (way != Way.HITS) for (int line = -1; line <= 1; line += 2) {                       // two thin lines behind the ends of the blade
            for (int d = 5; d < 26; d++) {
                if (d > 16 && (d + ticks) % 2 == 0) continue;
                double wave = Math.sin(ticks * 0.6 - d * 0.35) * 7 * line * (1 - d / 40.0);
                g2.setAlpha(d < 14 ? 0.95f : 0.6f);
                g2.setColor(d < 10 ? Color.WHITE : light);
                g2.fillRect(sx + (int) Math.round(-cos * d - sin * wave) * px, sy + (int) Math.round(-sin * d + cos * wave) * px, d < 13 ? 2 * px : px, d < 13 ? 2 * px : px);
            }
        }
        g2.setAlpha(1f);
        GroundItem.drawTurning(g2, item, sx, sy, turn * (cos < 0 ? -1 : 1), px, way == Way.HITS ? 0.8f - ticks * 0.15f : way == Way.BACK && ticks < WAKES_TICKS + 5 ? 0.6f : 0f);
    }

    /** Where to look for it when it is not on the screen: its picture at the edge, and an arrow. */
    public void drawPointer(GdxRenderer g2) {
        if (item == null || way != Way.LIES || gp.gameState != GamePanel.playState) return;
        int sx = middle() - gp.viewLeft(), sy = GroundItem.foot(item) - 20 - gp.viewTop(), edge = 54;
        if (sx > 0 && sy > 0 && sx < gp.screenWidth && sy < gp.screenHeight) return;
        int cx = Math.max(edge, Math.min(gp.screenWidth - edge, sx)), cy = Math.max(edge + 90, Math.min(gp.screenHeight - edge, sy)), px = Bits.pixel(gp);
        double a = Math.atan2(sy - cy, sx - cx), cos = Math.cos(a), sin = Math.sin(a), hop = 15 + Math.round(1 + Math.sin(System.nanoTime() / 1.4e8));
        g2.setAlpha(1f);
        g2.drawImage(item.down1, cx - 20, cy - 20, 40, 40);
        for (int pass = 0; pass < 2; pass++) {
            g2.setColor(pass == 0 ? INK : GOLD);
            for (int d = 0; d < 5; d++) {
                for (int w = d - 4; w <= 4 - d; w++) {
                    int ax = cx + (int) Math.round(cos * (hop + d) - sin * w) * px, ay = cy + (int) Math.round(sin * (hop + d) + cos * w) * px, rim = pass == 0 ? px : 0;
                    g2.fillRect(ax - rim, ay - rim, px + 2 * rim, px + 2 * rim);
                }
            }
        }
    }
}
