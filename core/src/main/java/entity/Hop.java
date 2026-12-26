package entity;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import map.Cliffs.Cliff;

/** Jumping down: from a cliff that was drawn with the Cliffs tool, from a high bridge, and from a higher hill onto a bridge. */
final class Hop {

    private static final int LEAN = 18;          // ticks of walking against the edge before the hero dares
    private static final int HIGHEST = map.Ledge.HIGHEST;

    private final GamePanel gp;
    private final Player hero;
    private final map.Ledge ledge;
    private int leaning;
    private map.Decks.Deck onto;                 // the bridge they come down on, or null
    private int tick, ticks, drop;               // drop: how far the ground is below the edge, in tiles
    private int high;                            // thrown: so many pixels at the most, else 0
    private int fromX, fromY, toX, toY, wasX, wasY;

    Hop(GamePanel gp, Player hero) {
        this.gp = gp;
        this.hero = hero;
        ledge = new map.Ledge(gp);
    }

    /** Thrown by something to this place. */
    void throwTo(int x, int y, int lasts, int high) {
        fromX = wasX = hero.worldX;
        fromY = wasY = hero.worldY;
        toX = x;
        toY = y;
        onto = null;
        drop = tick = leaning = 0;
        ticks = lasts;
        this.high = high;
    }

    boolean isOn() { return ticks > 0; }

    void stop() { ticks = leaning = 0; }

    /** The hero walks this way. True once they jump. Never off the back, where nobody would see them. */
    boolean lean(boolean left, boolean right, boolean down, boolean up) {
        int[] land = null;
        int deep = 0;
        map.Decks.Deck target = null;
        Cliff c = up || gp.cliffs == null || gp.cliffs.isEmpty() ? null : ledge.standsOn(hero);
        if (c != null) {
            if (down) land = ledge.below(hero, c);
            if (land != null) deep = land[2];
            else if (left != right) land = ledge.beside(hero, c, left ? -1 : 1);
        }
        map.Decks decks = gp.eHandler.secrets.decks;
        map.Decks.Deck d = up || decks.isEmpty() ? null : decks.on(hero);
        if (d != null) land = d.across ? down && !left && !right ? offBridge(d, 0) : null : left != right ? offBridge(d, left ? -1 : 1) : null;
        if (d != null && land == null && (land = offEnd(d, left, right, down)) != null) deep = -d.end.rise;
        if (d == null && !up && !decks.isEmpty()) for (map.Decks.Deck o : decks.all()) {
            int[] at = ontoBridge(o, left, right, down);
            if (at == null) continue;
            land = at;
            target = o;
            deep = o.end.rise;
        }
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
        onto = target;
        high = 0;
        drop = deep > 0 ? deep : d != null ? d.height : c.kind().height(c.height());
        tick = 0;
        ticks = 16 + 5 * drop;
        return true;
    }

    private Rect feet() { return new Rect(hero.worldX + hero.solidArea.x, hero.worldY + hero.solidArea.y, hero.solidArea.width, hero.solidArea.height); }

    /** From a higher hill down onto the planks that end at its edge. */
    private int[] ontoBridge(map.Decks.Deck d, boolean left, boolean right, boolean down) {
        map.DeckEnd e = d.end;
        if (e == null || e.rise <= 0 || e.rise > HIGHEST || !e.across && e.dir > 0 || (e.across ? down || left == right || left != e.dir > 0 : !down || left || right)) return null;
        Rect f = feet(), w = d.way;
        int t = gp.tileSize, x, y, room = 16, low = w.y + w.height - map.Decks.ROPE - f.height - 2;
        if (e.across) {
            int far = e.dir > 0 ? f.x - e.edge : e.edge - f.x - f.width;
            y = f.y + e.rise * t;
            if (far < 0 || far > t * 3 / 2 || y < w.y - room || y > low + room) return null;
            y = Math.max(w.y + 2, Math.min(low, y));
            x = e.dir > 0 ? e.edge - f.width - 14 : e.edge + 14;
        } else {
            if (f.x < w.x || f.x + f.width > w.x + w.width || Math.abs(f.y + f.height - e.edge) > t) return null;
            x = f.x;
            y = e.planks + 6;
        }
        if (!gp.cChecker.hitsWall(hero, new Rect(f.x + (e.across ? -6 * e.dir : 0), f.y + (e.across ? 0 : 6), f.width, f.height), true)) return null;
        Cliff c = gp.cliffs == null ? null : ledge.upOn(f);
        if (c == null && gp.cliffs != null && gp.cliffs.under((f.x + f.width / 2) / t, (f.y + f.height / 2) / t) != null) return null; // only at its foot
        x -= hero.solidArea.x;
        y -= hero.solidArea.y;
        return c != null && !c.jump() || gp.cChecker.isSolidAt(hero, x, y) ? null : new int[] { x, y };
    }

    /** From the end of a bridge down to a hill that is lower, where no ladder leads. */
    private int[] offEnd(map.Decks.Deck d, boolean left, boolean right, boolean down) {
        map.DeckEnd e = d.end;
        if (e == null || e.isOpen() || e.rise >= 0 || -e.rise > HIGHEST || !e.across && e.dir < 0 || (e.across ? down || left == right || right != e.dir > 0 : !down || left || right)) return null;
        Rect f = feet();
        int t = gp.tileSize;
        if (e.across ? Math.abs((e.dir > 0 ? f.x + f.width : f.x) - e.edge) > 14 : f.y + f.height < e.planks - 14) return null;
        boolean over = false;
        for (int far = 0; far < t * 3; far += 8) {
            Rect at = e.across ? new Rect(e.dir > 0 ? e.edge - 24 + far : e.edge + 24 - f.width - far, f.y - e.rise * t, f.width, f.height) : new Rect(f.x, e.edge - 24 + far, f.width, f.height);
            if (gp.cChecker.wallHits(at)) over = true;
            else if (over && gp.cChecker.isFree(at)) return new int[] { at.x - hero.solidArea.x, at.y - hero.solidArea.y };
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
        if (onto != null) gp.eHandler.secrets.decks.put(hero, onto);
        onto = null;
        hero.invincibleCounter = 61; // over at once, without blinking
        if (gp.shoreline.under(hero.ground()).share() > 0.5f && gp.eHandler.secrets.decks.on(hero) == null) {
            hero.swim.landed(toX - fromX, toY - fromY);
            return;
        }
        int x = hero.getCenterX(), y = hero.worldY + gp.tileSize - 6;
        Bits.dust(gp, x - 10, y, 2 + drop);
        Bits.dust(gp, x + 10, y, 2 + drop);
        hero.step(1.2f + 0.2f * drop);
        if (drop > 1) gp.playSE(SFX.THUD, 0.5f, 1f);
        if (drop == HIGHEST) gp.screenShake.shakeLight();
        gp.eHandler.secrets.landed(hero.ground());
    }

    /** How far above their place the hero is drawn. */
    int lift() {
        if (!isOn()) return 0;
        float t = tick / (float) ticks;
        int px = (int) gp.scale;
        if (high > 0) return Flight.lift(t, high);
        return Math.round(4 * t * (1 - t) * (gp.tileSize * 0.4f + drop * 6) / px) * px;
    }

    /** On the ground they come down to: small at first. */
    void drawShadow(GdxRenderer g2, int ground, int px) {
        int above = toY - hero.worldY + lift();
        GroundShadow.oval(g2, hero.screenX + hero.worldX - gp.getCamWorldX() + gp.tileSize / 2, hero.screenY + toY - gp.getCamWorldY() + ground, 17, above / (float) px, px, 1f);
    }
}
