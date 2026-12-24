package map;

import entity.Entity;
import main.GamePanel;

/** How high above the level ground somebody is: on a hill of the Cliffs tool, on one that was put together from tiles, or on a high bridge. */
public final class Heights {

    private static final int EDGE = 4;          // rows: so near the front edge of a hill made of tiles one counts as up on it

    private final GamePanel gp;

    Heights(GamePanel gp) { this.gp = gp; }

    private Decks decks() { return gp.eHandler.secrets.decks; }

    /** In tiles; 0 on the ground. */
    public int of(Entity e) {
        int x = e.worldX + e.solidArea.x + e.solidArea.width / 2, y = e.worldY + e.solidArea.y + e.solidArea.height / 2;
        Decks.Deck d = decks().isEmpty() ? null : decks().on(e);
        return d != null ? Math.max(1, d.height) : at(x, y);
    }

    /**
     * One is up on a hill and the other is not, or on a higher one: they cannot reach each other with a blow or a hand.
     * Stairs, ladders and vines belong to both. Of hills made from single tiles only the wall between the two says it.
     */
    public boolean apart(Entity a, Entity b) {
        if (a == null || b == null || a == b) return false;
        if (isPartOfAHill(a) || isPartOfAHill(b)) return false;
        if (!decks().isEmpty() && (decks().on(a) != null || decks().on(b) != null)) return false; // Decks.apart knows
        int ax = midX(a), ay = midY(a), bx = midX(b), by = midY(b), t = gp.tileSize;
        int up = onCliff(ax, ay), down = onCliff(bx, by);
        boolean cliffs = up != down;
        if (!cliffs && (up > 0 || at(ax, ay) == at(bx, by))) return false;
        if (gp.climb.of(a) != Climb.NONE || gp.climb.of(b) != Climb.NONE) return false;
        if (cliffs) return !gp.cliffs.isStair(ax / t, ay / t) && !gp.cliffs.isStair(bx / t, by / t);
        double far = Math.hypot(bx - ax, by - ay);
        for (double d = 0; d <= far; d += 6) if (gp.cChecker.wallHits(new gfx.geom.Rect((int) (ax + (bx - ax) * d / Math.max(1, far)) - 2, (int) (ay + (by - ay) * d / Math.max(1, far)) - 2, 4, 4))) return true;
        return false;
    }

    /** Those have a height of their own, or lie in the wall itself. */
    private static boolean isPartOfAHill(Entity e) { return e instanceof tile.IT_Bridge || e instanceof tile.Hole || e instanceof tile.IT_InkWall || e instanceof tile.IT_FightArea; }

    /** Of a hill of the Cliffs tool; 0 if it is none, or only a low bank. */
    private int onCliff(int x, int y) {
        Cliffs.Cliff c = gp.cliffs == null || gp.cliffs.isEmpty() ? null : gp.cliffs.upOn(x, y, gp.tileSize);
        return c == null ? 0 : gp.cliffs.total(c);
    }

    private static int midX(Entity e) { return e.worldX + e.solidArea.x + e.solidArea.width / 2; }
    private static int midY(Entity e) { return e.worldY + e.solidArea.y + e.solidArea.height / 2; }

    public int at(int x, int y) {
        int t = gp.tileSize;
        if (gp.cliffs != null && !gp.cliffs.isEmpty()) {
            Cliffs.Cliff c = gp.cliffs.upOn(x, y, t);
            if (c != null) return gp.cliffs.total(c);
            if (gp.cliffs.under(x / t, y / t) != null) return 0;
        }
        int col = x / t, row = y / t;
        for (int k = 0; k <= EDGE; k++) {
            int r = decks().face(col, row + k) ? decks().rock(col, row + k) : 0;
            if (r > 0) return k == 0 ? 0 : r;   // before the rock itself one is not up on it
            if (k > 0 && !decks().face(col, row + k + 1) && gp.cChecker.wallHits(new gfx.geom.Rect(x - 4, (row + k) * t + 8, 8, t - 16))) return 0; // a wall that is not its edge
        }
        return 0;
    }

    /** Whether something that flies off from this high up goes over the wall at this place: it is the edge or the front of a hill no higher than that. */
    public boolean passes(int height, int x, int y, double angle) {
        if (height <= 0) return false;
        int t = gp.tileSize, col = x / t, row = y / t;
        if (gp.cliffs != null && !gp.cliffs.isEmpty()) {
            for (int[] o : new int[][] { { 0, 0 }, { -10, 0 }, { 10, 0 }, { 0, -10 } }) {
                Cliffs.Cliff c = gp.cliffs.under((x + o[0]) / t, (y + o[1]) / t);
                if (c != null) return !c.room() && gp.cliffs.total(c) <= height;
            }
        }
        if (Math.sin(angle) < 0.2) return false;            // of tiles only the front is known
        for (int k = 0; k <= 1; k++) if (decks().face(col, row + k)) return decks().rock(col, row + k) <= height;
        return row > 0 && decks().face(col, row - 1);        // the last bit of it, at the foot
    }
}
