package map;

import entity.Entity;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * The hill or the high bridge something small lies on or flies over, so that it falls down where that ends: to all sides
 * from a hill of the Cliffs tool, only to the front from one made of single tiles, over the ropes from a bridge.
 */
public final class Brink {

    private static final int[][] NEAR = { { 0, 0 }, { 0, -12 }, { -14, 0 }, { 14, 0 }, { 0, -26 }, { -14, -14 }, { 14, -14 }, { 0, 14 } };
    private static final int LIP = 7;           // of the 16 art pixels of a front edge so many are the top, below them is rock

    private final GamePanel gp;
    private final Cliffs.Cliff hill;            // both null: a hill made of single tiles
    private final Decks.Deck deck;

    private Brink(GamePanel gp, Cliffs.Cliff hill, Decks.Deck deck) {
        this.gp = gp;
        this.hill = hill;
        this.deck = deck;
    }

    /** What happens beyond it. {@code down}: pixels to the ground there, x, y: away from the hill, {@code hidden}: it is behind the hill. */
    public record Fall(int down, int x, int y, boolean hidden, Brink next) {}

    /** Of what somebody or something stands on, or null on level ground. x, y is its foot, which may look out a little over the edge. */
    public static Brink of(GamePanel gp, Entity who, double x, double y) {
        Decks decks = gp.eHandler.secrets.decks;
        Decks.Deck d = who == null || decks.isEmpty() ? null : decks.on(who);
        return d != null ? new Brink(gp, null, d) : at(gp, x, y);
    }

    public static Brink at(GamePanel gp, double x, double y) {
        if (gp.cliffs != null && !gp.cliffs.isEmpty()) for (int[] o : NEAR) {
            Cliffs.Cliff c = top(gp, (int) x + o[0], (int) y + o[1]);
            if (c != null) return new Brink(gp, c, null);
        }
        for (int up = 8; up <= 40; up += 16) if (gp.eHandler.secrets.heights.at((int) x, (int) y - up) > 0) return new Brink(gp, null, null);
        return null;
    }

    /** The topmost hill that has a face, and its top here. */
    private static Cliffs.Cliff top(GamePanel gp, int x, int y) {
        for (int i = gp.cliffs.all.size() - 1; i >= 0; i--) {
            Cliffs.Cliff c = gp.cliffs.all.get(i);
            if (!c.room() && gp.cliffs.shape(c).height > 0 && isOn(gp, c, x, y)) return c;
        }
        return null;
    }

    private static boolean isOn(GamePanel gp, Cliffs.Cliff c, int x, int y) { return x >= 0 && y >= 0 && gp.cliffs.shape(c).isUpOn(x * 32 / gp.tileSize, y * 32 / gp.tileSize); }

    /** Whether something that flies or rolls is held up here: by a wall, but not by the edge of what it is on. */
    public boolean stops(int x, int y, boolean wall) {
        int col = Math.floorDiv(x, gp.tileSize), row = Math.floorDiv(y, gp.tileSize);
        if (deck != null) return isOnDeck(x, y) ? false : isOverGap(x, y) ? beyond(x, y) == null : wall;
        if (!wall) return false;
        if (hill == null) return !gp.eHandler.secrets.decks.face(col, row) && !gp.eHandler.secrets.decks.face(col, row + 1);
        CliffShape s = gp.cliffs.shape(hill);
        return s.covers(col, row) ? s.isInside(col, row) : isOn(gp, hill, x, y);
    }

    /** What falls behind this hill is not seen any more at this place, {@code deep} pixels below where it went over. */
    public boolean hides(Fall f, int x, int y, int deep) { return deck != null ? y > deck.way.y : f.y < 0 ? deep > 14 : deep > gp.tileSize / 2 && hill != null && isOn(gp, hill, x, y); }

    /** Null as long as it is still up at this place. */
    public Fall beyond(int x, int y) {
        int t = gp.tileSize, col = Math.floorDiv(x, t), row = Math.floorDiv(y, t);
        if (deck != null) return offDeck(x, y);
        if (hill == null) {
            Decks d = gp.eHandler.secrets.decks;
            boolean rock = d.face(col, row), rim = !rock && d.face(col, row + 1) && Math.floorMod(y, t) >= t * LIP / 16;
            return rock || rim ? new Fall(d.rock(col, rock ? row : row + 1) * t + (rim ? t - t * LIP / 16 : 0), 0, 1, false, null) : null;
        }
        CliffShape s = gp.cliffs.shape(hill);
        int u = Math.floorMod(x, t), v = Math.floorMod(y, t), dx = 0, dy = 0;
        boolean lip = s.isTop(col, row) && !s.isTop(col, row + 1) && v >= t * LIP / 16;
        if (!lip && isOn(gp, hill, x, y)) return null;
        if (lip) dy = 1;
        else if (s.isTop(col, row)) {           // on its rim
            if (!s.isTop(col, row - 1) && v < t * 5 / 8) dy = -1;
            else dx = u < t / 2 ? -1 : 1;
        } else if (s.isTop(col, row - 1)) dy = 1;
        else if (s.isTop(col + 1, row)) dx = -1;
        else if (s.isTop(col - 1, row)) dx = 1;
        else dy = s.isTop(col, row + 1) ? -1 : 1;
        int down = s.height * t + (lip ? t - t * LIP / 16 : 0);
        boolean hidden = dy < 0 || isOn(gp, hill, x, y + down);
        Cliffs.Cliff on = gp.cliffs.byId(gp.cliffs.ground(hill));
        return new Fall(down, dx, dy, hidden, on == null || gp.cliffs.shape(on).height == 0 ? null : new Brink(gp, on, null));
    }

    /** The front of a hill, also where a vine or steps lead up and so no wall is: nothing rolls up there or lies on it. */
    public static boolean isRock(GamePanel gp, int x, int y) {
        int t = gp.tileSize, col = Math.floorDiv(x, t), row = Math.floorDiv(y, t);
        if (Math.floorMod(y, t) >= t / 2) row++;        // the lower half of the last row is grass
        Cliffs.Cliff c = gp.cliffs == null || gp.cliffs.isEmpty() ? null : gp.cliffs.under(col, row);
        if (c == null) return gp.eHandler.secrets.decks.face(col, row);
        return !c.room() && gp.cliffs.shape(c).face(col, row) > 0 && gp.cliffs.shape(c).face(Math.floorDiv(x, t), Math.floorDiv(y, t)) > 0;
    }

    // ── From a bridge ────────────────────────────────────────────────────────

    /** Between the ropes: nothing lies on those. */
    private boolean isOnDeck(int x, int y) {
        Rect w = deck.way;
        return w.contains(x, y) && (deck.across ? y >= w.y + Decks.ROPE + 2 && y <= w.y + w.height - Decks.ROPE : x >= w.x + Decks.ROPE && x <= w.x + w.width - Decks.ROPE);
    }
    private boolean isOverGap(int x, int y) { int a = deck.across ? x : y; return a > deck.gap0 && a < deck.gap1; }

    private Fall offDeck(int x, int y) {
        if (isOnDeck(x, y)) return null;
        if (!isOverGap(x, y)) return new Fall(0, 0, 0, false, at(gp, x, y)); // on the hill it leads to
        int land = landing(x, y), deep = deck.height * gp.tileSize;
        if (deck.across && y < deck.way.y + deck.way.height / 2 && land < deep) return new Fall(deep, 0, -1, true, null); // between the bridge and a rock behind it
        if (land < 0) return null;
        return new Fall(Math.max(8, land), deck.across ? 0 : x < deck.box.x ? -1 : 1, deck.across ? 1 : 0, false, null);
    }

    /** Pixels down to the ground between the hills, as far as that goes; -1: only walls there. */
    private int landing(int x, int y) {
        int found = -1;
        for (int far = 0; far <= deck.height * gp.tileSize; far += 8) {
            if (!gp.cChecker.wallHits(new Rect(x - 4, y + far - 4, 8, 8)) && !isRock(gp, x, y + far) || isWater(x, y + far)) found = far;
            else if (found >= 0) break;
        }
        return found;
    }

    /** What has just fallen off a bridge is below it now, also if it comes down under the planks. */
    public void left(Entity e) { if (deck != null) gp.eHandler.secrets.decks.below(e, deck); }

    // ── For what must not get lost ───────────────────────────────────────────

    public boolean isWater(int x, int y) {
        return gp.eHandler.isWaterThere(new Rect(x - 1, y - 1, 2, 2)) || gp.weather.isWater(Math.floorDiv(x, gp.tileSize), Math.floorDiv(y, gp.tileSize));
    }

    /** Whether the hero can get at it where it comes down from here: not behind the hill, in water or in a wall. */
    public boolean isSafe(int x, int y) {
        Brink b = this;
        int dx = 0, dy = 0;
        for (int i = 0; i < 4 && b != null; i++) {
            Fall f = b.beyond(x, y);
            if (f == null) {
                if (i == 0 || b.deck != null) return false;
                break;
            }
            if (f.hidden) return false;
            y += f.down;
            dx = f.x;
            dy = f.y;
            b = f.next;
        }
        for (int out = 0; out <= gp.tileSize / 2; out += 8) {
            Rect at = new Rect(x + dx * out - 10, y + dy * out - 8, 20, 16);
            if (gp.cChecker.isFree(at) && !isWater(x + dx * out, y + dy * out)) return true;
        }
        return false;
    }
}
