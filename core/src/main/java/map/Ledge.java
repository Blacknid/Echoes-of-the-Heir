package map;

import entity.Entity;
import gfx.geom.Rect;
import main.GamePanel;
import map.Cliffs.Cliff;

/** Where somebody or something comes down that goes over the edge of a hill of the Cliffs tool: in front of it, to the left or to the right. */
public final class Ledge {

    public static final int HIGHEST = 3;         // tiles

    private final GamePanel gp;

    public Ledge(GamePanel gp) { this.gp = gp; }

    private static Rect feet(Entity who) { return new Rect(who.worldX + who.solidArea.x, who.worldY + who.solidArea.y, who.solidArea.width, who.solidArea.height); }

    /** The hill whose top the feet are on, if one may jump off it. */
    public Cliff standsOn(Entity who) {
        Cliff c = upOn(feet(who));
        return c != null && c.jump() && c.kind().height(c.height()) >= 1 && c.kind().height(c.height()) <= HIGHEST ? c : null;
    }

    public Cliff upOn(Rect f) { return gp.cliffs.upOn(f.x + f.width / 2, f.y + f.height / 2, gp.tileSize); }

    /** Where they land in front of it, and how many tiles that is down. */
    public int[] below(Entity who, Cliff c) {
        CliffShape s = gp.cliffs.shape(c);
        Rect f = feet(who);
        int t = gp.tileSize, col = (f.x + f.width / 2) / t, row = (f.y + f.height / 2) / t, edge = row;
        while (s.isTop(col, edge + 1)) if (++edge > row + 1) return null;
        if (s.face(col, edge + 1) != 1 || !gp.cChecker.hitsWall(new Rect(f.x, f.y + 6, f.width, f.height))) return null;
        for (int y = (edge + s.height) * t; y <= (edge + s.height + 2) * t; y += 4) {
            Rect at = new Rect(f.x, y, f.width, f.height);
            if (lands(who, c, at)) return new int[] { who.worldX, y - who.solidArea.y, s.height };
        }
        Cliff low = gp.cliffs.byId(gp.cliffs.ground(c)); // no room there, as the edge of the lower hill is right below: past that one too
        int both = low == null ? 0 : s.height + gp.cliffs.shape(low).height;
        if (low == null || !low.jump() || both > HIGHEST) return null;
        for (int y = (edge + both) * t; y <= (edge + both + 2) * t; y += 4) {
            Rect at = new Rect(f.x, y, f.width, f.height);
            if (lands(who, low, at)) return new int[] { who.worldX, y - who.solidArea.y, both };
        }
        return null;
    }

    public int[] beside(Entity who, Cliff c, int dir) {
        CliffShape s = gp.cliffs.shape(c);
        Rect f = feet(who);
        int t = gp.tileSize, col = (f.x + f.width / 2) / t, row = (f.y + f.height / 2) / t, edge = col;
        while (s.isTop(edge + dir, row)) if (Math.abs((edge += dir) - col) > 1) return null;
        if (!gp.cChecker.hitsWall(new Rect(f.x + 6 * dir, f.y, f.width, f.height))) return null;
        int out = dir < 0 ? edge * t + t / 4 - f.width : (edge + 1) * t - t / 4;
        for (int up = 0; up <= t / 2; up += t / 4) for (int far = 0; far <= t; far += 4) {
            Rect at = new Rect(out + far * dir, f.y + s.height * t - up, f.width, f.height);
            if (lands(who, c, at)) return new int[] { at.x - who.solidArea.x, at.y - who.solidArea.y };
        }
        return null;
    }

    /** Free ground as high as what this hill stands on; a crate may also come down on a monster or in water. */
    private boolean lands(Entity who, Cliff c, Rect at) {
        Cliff on = upOn(at);
        if ((on == null ? 0 : on.id()) != gp.cliffs.ground(c) || gp.cliffs.isStair((at.x + at.width / 2) / gp.tileSize, (at.y + at.height / 2) / gp.tileSize)) return false;
        if (who instanceof tile.Breakable crate) return crate.mayLand(at);
        return gp.cChecker.isFree(at) && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height);
    }
}
