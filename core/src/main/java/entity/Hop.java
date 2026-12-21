package entity;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import map.CliffShape;
import map.Cliffs;
import map.Cliffs.Cliff;

/** Jumping down: from a cliff that was drawn with the Cliffs tool, the only ones the game knows the height of, and from a high bridge. */
final class Hop {

    private static final int LEAN = 18;          // ticks of walking against the edge before the hero dares
    private static final int HIGHEST = 3;        // tiles

    private final GamePanel gp;
    private final Player hero;
    private int leaning;
    private int tick, ticks, drop;               // drop: how far the ground is below the edge, in tiles
    private int fromX, fromY, toX, toY, wasX, wasY;

    Hop(GamePanel gp, Player hero) {
        this.gp = gp;
        this.hero = hero;
    }

    boolean isOn() { return ticks > 0; }

    void stop() { ticks = leaning = 0; }

    /** The hero walks this way. True once they jump. Never off the back, where nobody would see them. */
    boolean lean(boolean left, boolean right, boolean down, boolean up) {
        int[] land = null;
        Cliff c = up || gp.cliffs == null || gp.cliffs.isEmpty() ? null : standsOn();
        if (c != null) {
            if (down) land = below(c);
            if (land == null && left != right) land = beside(c, left ? -1 : 1);
        }
        map.Decks decks = gp.eHandler.secrets.decks;
        map.Decks.Deck d = up || decks.isEmpty() ? null : decks.on(hero);
        if (d != null) land = d.across ? down && !left && !right ? offBridge(d, 0) : null : left != right ? offBridge(d, left ? -1 : 1) : null;
        if (land == null) {
            leaning = 0;
            return false;
        }
        if (++leaning < LEAN) return false;
        leaning = 0;
        fromX = wasX = hero.worldX;
        fromY = wasY = hero.worldY;
        toX = land[0];
        toY = land[1];
        drop = d != null ? d.height : c.kind().height(c.height());
        tick = 0;
        ticks = 16 + 5 * drop;
        return true;
    }

    private Rect feet() { return new Rect(hero.worldX + hero.solidArea.x, hero.worldY + hero.solidArea.y, hero.solidArea.width, hero.solidArea.height); }

    /** The hill whose top the feet are on, if one may jump off it. */
    private Cliff standsOn() {
        Rect f = feet();
        int t = gp.tileSize, x = f.x + f.width / 2, y = f.y + f.height / 2;
        Cliff c = gp.cliffs.under(x / t, y / t);
        if (c != null && !gp.cliffs.shape(c).isTop(x / t, y / t - 1) && y % t < t * 5 / 8) return null; // still behind the hill
        return c != null && c.jump() && !c.room() && c.kind().height(c.height()) >= 1 && c.kind().height(c.height()) <= HIGHEST ? c : null;
    }

    private int[] below(Cliff c) {
        CliffShape s = gp.cliffs.shape(c);
        Rect f = feet();
        int t = gp.tileSize, col = (f.x + f.width / 2) / t, row = (f.y + f.height / 2) / t, edge = row;
        while (s.isTop(col, edge + 1)) if (++edge > row + 1) return null;
        if (s.face(col, edge + 1) != 1 || !gp.cChecker.hitsWall(new Rect(f.x, f.y + 6, f.width, f.height))) return null;
        for (int y = (edge + s.height) * t; y <= (edge + s.height + 2) * t; y += 4) {
            Rect at = new Rect(f.x, y, f.width, f.height);
            if (lands(c, at)) return new int[] { hero.worldX, y - hero.solidArea.y };
        }
        return null;
    }

    private int[] beside(Cliff c, int dir) {
        CliffShape s = gp.cliffs.shape(c);
        Rect f = feet();
        int t = gp.tileSize, col = (f.x + f.width / 2) / t, row = (f.y + f.height / 2) / t, edge = col;
        while (s.isTop(edge + dir, row)) if (Math.abs((edge += dir) - col) > 1) return null;
        if (!gp.cChecker.hitsWall(new Rect(f.x + 6 * dir, f.y, f.width, f.height))) return null;
        int out = dir < 0 ? edge * t + t / 4 - f.width : (edge + 1) * t - t / 4;
        for (int up = 0; up <= t / 2; up += t / 4) for (int far = 0; far <= t; far += 4) {
            Rect at = new Rect(out + far * dir, f.y + s.height * t - up, f.width, f.height);
            if (lands(c, at)) return new int[] { at.x - hero.solidArea.x, at.y - hero.solidArea.y };
        }
        return null;
    }

    /** Over the rope, into the ground between the hills. @param dir -1 left, 1 right, 0 down */
    private int[] offBridge(map.Decks.Deck d, int dir) {
        Rect f = feet(), b = d.box;
        int t = gp.tileSize;
        if (dir == 0 ? f.x < d.gap0 || f.x + f.width > d.gap1 || f.y + f.height + 6 < b.y + b.height - map.Decks.ROPE
            : f.y < d.gap0 || f.y + f.height > d.gap1 || (dir < 0 ? f.x - 6 > b.x : f.x + f.width + 6 < b.x + b.width)) return null;
        int x = dir == 0 ? f.x : dir < 0 ? b.x - f.width - 6 : b.x + b.width + 6, y = dir == 0 ? b.y + b.height + 4 : f.y;
        int[] land = null;
        for (int far = 0; far <= d.height * t; far += 8) { // as far down as the ground goes on
            Rect at = new Rect(x, y + far, f.width, f.height);
            if (gp.cChecker.wallHits(at)) break;
            if (gp.cChecker.isFree(at) && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height)) land = new int[] { at.x - hero.solidArea.x, at.y - hero.solidArea.y };
        }
        return land;
    }

    /** Free ground of the kind this hill stands on. */
    private boolean lands(Cliff c, Rect at) {
        Cliff on = gp.cliffs.under((at.x + at.width / 2) / gp.tileSize, (at.y + at.height / 2) / gp.tileSize);
        return (on == null || on.id() == gp.cliffs.ground(c)) && gp.cChecker.isFree(at) && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height);
    }

    void update() {
        if (hero.worldX != wasX || hero.worldY != wasY) { // somebody put the hero elsewhere
            stop();
            return;
        }
        float t = Math.min(1f, ++tick / (float) ticks);
        hero.worldX = wasX = Math.round(fromX + (toX - fromX) * t);
        hero.worldY = wasY = Math.round(fromY + (toY - fromY) * t);
        hero.invincible = true;
        hero.invincibleCounter = 0;
        if (tick < ticks) return;
        ticks = 0;
        hero.invincibleCounter = 61; // over at once, without blinking
        int x = hero.getCenterX(), y = hero.worldY + gp.tileSize - 6;
        Bits.dust(gp, x - 10, y, 2 + drop);
        Bits.dust(gp, x + 10, y, 2 + drop);
        hero.step(1.2f + 0.2f * drop);
        if (drop > 1) gp.playSE(SFX.THUD, 0.5f, 1f);
        if (drop == HIGHEST) gp.screenShake.shakeLight();
    }

    /** How far above their place the hero is drawn. */
    int lift() {
        if (!isOn()) return 0;
        float t = tick / (float) ticks;
        int px = (int) gp.scale;
        return Math.round(4 * t * (1 - t) * (gp.tileSize * 0.4f + drop * 6) / px) * px;
    }

    /** On the ground they come down to: small at first. */
    void drawShadow(GdxRenderer g2, int ground, int px) {
        int above = toY - hero.worldY + lift();
        GroundShadow.oval(g2, hero.screenX + hero.worldX - gp.getCamWorldX() + gp.tileSize / 2, hero.screenY + toY - gp.getCamWorldY() + ground, 17, above / (float) px, px, 1f);
    }
}
