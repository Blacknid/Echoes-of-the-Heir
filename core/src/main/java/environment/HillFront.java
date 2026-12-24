package environment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import map.Cliffs;
import tile.TileManager;

/**
 * Who stands behind or beside a hill is hidden by its edge: those pixels of it are drawn over them once more, with everything that lies
 * on them. Beside a hill their shadow falls on the ground and on that edge; behind it the edge hides the shadow too. The edges are known by their tiles ({@code cliffs.json}), also where they were placed by hand.
 */
public final class HillFront {

    private static final int BACK = 1, LEFT = 2, RIGHT = 4, NOTCH_LEFT = 8, NOTCH_RIGHT = 16, ROCK = 32;
    private static final int ART = 16;                        // art pixels of a tile
    private static final int DEEP = 10, WIDE = 7;             // so many of them are drawn again; further in somebody may stand on the hill

    private final GamePanel gp;
    private final HillLight light;
    private final Map<Integer, int[]> known = new HashMap<>(); // of the map: {what it is, art pixels of rock from its upper end}
    private final Map<Integer, List<int[]>> runs = new HashMap<>(); // of a tile: {row, from, to} where it is not empty
    private final List<int[]> bright = new ArrayList<>();
    private final List<int[]> drawn = new ArrayList<>();     // on the screen: what was drawn again
    private final List<Rect> planks = new ArrayList<>();
    private Object of;

    public HillFront(GamePanel gp, HillLight light) {
        this.gp = gp;
        this.light = light;
    }

    private Map<Integer, int[]> known() {
        Object sheets = gp.tileM.getTilesets().isEmpty() ? null : gp.tileM.getTilesets().get(0);
        if (sheets == of) return known;
        of = sheets;
        known.clear();
        runs.clear();
        for (Cliffs.Look look : Cliffs.looks()) for (TileManager.Tileset s : gp.tileM.getTilesets()) if (look.max() > 0 && s.source().endsWith(look.sheet())) {
            look.tiles().forEach((name, at) -> {
                if (name.equals("c")) return;
                int is = ROCK | switch (name) {
                    case "n" -> BACK;
                    case "nw" -> BACK | LEFT;
                    case "ne" -> BACK | RIGHT;
                    case "w", "sw", "wf", "wff", "swf", "swff", "faceL", "faceL2", "faceL3", "baseL", "footL" -> LEFT;
                    case "e", "se", "ef", "eff", "sef", "seff", "faceR", "faceR2", "faceR3", "baseR", "footR" -> RIGHT;
                    case "iNW", "d1" -> NOTCH_LEFT;
                    case "iNE", "d2" -> NOTCH_RIGHT;
                    default -> 0;
                };
                for (int[] p : at) known.merge(s.firstGID() + p[1] * s.columns() + p[0], new int[] { is, name.startsWith("foot") ? look.foot() / 2 : ART }, (a, b) -> new int[] { a[0] | b[0], Math.min(a[1], b[1]) });
            });
        }
        return known;
    }

    /** Right after somebody was drawn. {@code bridges}: those are there already and lie over the edge, so it must not come up through them. */
    public void cover(GdxRenderer g2, Entity e, boolean bridges) {
        boolean person = !(e instanceof tile.IT_Prop) && (e.type == Entity.TYPE_PLAYER || e.type == Entity.TYPE_NPC || e.type == Entity.TYPE_MONSTER); // a tree stands where it was put, also over an edge
        if (known().isEmpty() || e == gp.player && gp.player.isHopping()) return;
        int t = gp.tileSize, px = t / ART, x0 = e.worldX + e.solidArea.x, x1 = x0 + e.solidArea.width, foot = e.worldY + e.solidArea.y + e.solidArea.height;
        int cx = (x0 + x1) / 2, cy = foot - e.solidArea.height / 2, reach = person ? t / 4 : t / 2;
        int high = !person ? 0 : e.type == Entity.TYPE_MONSTER ? t * 3 / 2 : t * 5 / 4;
        boolean asked = false;
        bright.clear();
        drawn.clear();
        planks.clear();
        for (int row = Math.floorDiv(foot - high, t); row <= Math.floorDiv(foot + t / 4, t); row++) {
            for (int col = Math.floorDiv(x0 - reach, t); col <= Math.floorDiv(x1 + reach, t); col++) {
                int layer = layerAt(col, row);
                if (layer < 0) continue;
                int[] is = known.get(gp.tileM.mapLayers.get(layer)[col][row]);
                int x = col * t, y = row * t, u = (cx - x) / px, v = (cy - y) / px, from = Math.max(0, (foot - y) / px), first = ART, last = 0;
                boolean back = (is[0] & BACK) != 0 && v < 7 && gp.cChecker.wallHits(new Rect(Math.max(x + 6, Math.min(x + t - 8, cx)), y + t / 4, 2, t / 2));
                if (person && !back) {
                    boolean notch = v < 9 && foot - y < t / 2;
                    if (((is[0] & LEFT) != 0 && u < 7 || (is[0] & NOTCH_LEFT) != 0 && notch && u < 9) && isBehind(col, row, foot) && gp.cChecker.wallHits(new Rect(x + 4, y + 4, t / 2, 4))) {
                        first = Math.max(0, (x1 - x) / px);
                        last = WIDE;
                    }
                    if (((is[0] & RIGHT) != 0 && u >= 9 || (is[0] & NOTCH_RIGHT) != 0 && notch && u >= 7) && isBehind(col, row, foot) && gp.cChecker.wallHits(new Rect(x + t / 2 - 4, y + 4, t / 2, 4))) {
                        first = ART - WIDE;
                        last = Math.min(ART, ART - (x + t - x0) / px);
                    }
                }
                if (!back && first >= last) continue;
                if (!asked) { // on a bridge or a ladder one is in front of the rock
                    asked = true;
                    if (!gp.eHandler.secrets.decks.isEmpty() && (gp.eHandler.secrets.decks.on(e) != null || gp.eHandler.secrets.decks.isClimbing(e)) || person && gp.climb.of(e) != map.Climb.NONE) return;
                    if (bridges) for (tile.interactiveTile b : gp.iTile) if (b instanceof tile.IT_Bridge it && it.drawnBounds() != null) planks.add(it.drawnBounds());
                }
                for (int[] r : runs(gp.tileM.mapLayers.get(layer)[col][row])) {
                    if (back ? r[0] < from || r[0] >= DEEP : y + r[0] * px < foot - high || y + r[0] * px > foot + t / 4) continue; // no higher than they are
                    int a = back ? r[1] : Math.max(first, r[1]), b = back ? r[2] : Math.min(last, r[2]);
                    while (a < b) {
                        int n = a;
                        while (n < b && !isOnPlanks(x + n * px, y + r[0] * px)) n++;
                        if (a < n && gp.tileM.drawAgain(g2, col, row, layer, a, r[0], n - a)) {
                            light.add(bright, col, row, r[0], a, n);
                            if (!back) drawn.add(new int[] { x + a * px - gp.viewLeft(), y + r[0] * px - gp.viewTop(), (n - a) * px, px });
                        }
                        a = n + 1;
                    }
                }
            }
        }
        light.draw(g2, bright);
        if (!drawn.isEmpty()) entity.GroundShadow.again(g2, e, drawn);
    }

    /**
     * Draw what somebody holds or swings: it does not go through a hill they stand behind or beside, however far it reaches.
     *
     * @param e who, or null for the hero's shadow
     * @param x,foot the middle and the lower end of their feet
     * @param reach how far it goes at most
     */
    public void behind(GdxRenderer g2, Entity e, int x, int foot, int reach, Runnable draw) {
        List<int[]> holes = known().isEmpty() ? List.of() : holes(e, x, foot, reach);
        if (holes.isEmpty()) {
            draw.run();
            return;
        }
        float alpha = g2.getAlpha();
        g2.beginCut();
        draw.run();
        g2.endCut(holes);
        g2.setAlpha(alpha);
    }

    /** On the screen: where a hill is in front of them. */
    private List<int[]> holes(Entity e, int x, int foot, int reach) {
        int t = gp.tileSize, px = t / ART;
        Cliffs.Cliff on = gp.cliffs == null || gp.cliffs.isEmpty() ? null : gp.cliffs.upOn(x, foot - t / 8, t);
        int up = on == null ? 0 : gp.cliffs.total(on);
        List<int[]> out = new ArrayList<>();
        if (e != null) {
            if (e == gp.player && gp.player.isHopping() || gp.climb.of(e) != map.Climb.NONE) return out;
            if (!gp.eHandler.secrets.decks.isEmpty() && (gp.eHandler.secrets.decks.on(e) != null || gp.eHandler.secrets.decks.isClimbing(e))) return out;
        }
        int c0 = Math.floorDiv(x - reach, t), c1 = Math.floorDiv(x + reach, t), r0 = Math.floorDiv(foot - reach, t), r1 = Math.floorDiv(foot + reach, t);
        for (int col = c0; col <= c1; col++) {
            int last = Integer.MIN_VALUE;
            for (int row = r0; row <= r1; row++) {
                if (row > last) {
                    if (!rises(col, row, up)) continue;
                    last = row;
                    while (rises(col, last + 1, up)) last++;
                }
                int layer = layerAt(col, last), end = last * t + (layer < 0 ? ART : known.get(gp.tileM.mapLayers.get(layer)[col][last])[1]) * px;
                if (foot > end) row = last;               // they are before this one
                else add(out, col, row);
            }
        }
        if (up > 0 || gp.eHandler.secrets.heights.at(x, foot - t / 8) > 0) return out;
        // Hills made from single tiles: nobody knows their top, so it goes from an edge that looks towards them to the next one.
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int col = c0; col <= c1; col++) for (int row = r0; row <= r1; row++) {
            int layer = layerAt(col, row);
            if (layer < 0 || cliffAt(col, row) != null) continue;
            int is = known.get(gp.tileM.mapLayers.get(layer)[col][row])[0], middle = col * t + t / 2;
            if ((is & BACK) != 0 && foot <= row * t + t / 2) {
                boolean front = false;
                for (int r = row; r <= r1; r++) {
                    boolean rock = layerAt(col, r) >= 0;
                    if (front && !rock) break;
                    front |= rock && !is(col, r, BACK);
                    if (seen.add((long) r << 32 | col)) add(out, col, r);
                }
            }
            boolean left = (is & LEFT) != 0 && x < middle, right = (is & RIGHT) != 0 && x > middle;
            if ((left || right) && isBehind(col, row, foot)) for (int c = col; c >= c0 && c <= c1; c += left ? 1 : -1) {
                if (seen.add((long) row << 32 | c)) add(out, c, row);
                if (c != col && is(c, row, left ? RIGHT : LEFT)) break;
            }
        }
        return out;
    }

    /** The edge or the wall of a hill. */
    public boolean isRock(int col, int row) { return !known().isEmpty() && layerAt(col, row) >= 0; }

    /** Whoever goes this way over this rock leaves a hill (1), comes to one (-1), or neither can be told (0). */
    public int crosses(int col, int row, int way) {
        if (way == Entity.DIR_DOWN) return is(col, row, BACK) ? -1 : is(col, row, NOTCH_LEFT | NOTCH_RIGHT) ? 0 : 1;
        if (way == Entity.DIR_UP) return is(col, row, BACK | NOTCH_LEFT | NOTCH_RIGHT) ? 1 : -1;
        boolean left = is(col, row, LEFT | NOTCH_LEFT), right = is(col, row, RIGHT | NOTCH_RIGHT);
        return left == right ? 0 : left == (way == Entity.DIR_LEFT) ? 1 : -1;
    }

    /** What is seen of a hill on this tile. */
    private void add(List<int[]> out, int col, int row) {
        int t = gp.tileSize, px = t / ART, sx = col * t - gp.viewLeft(), sy = row * t - gp.viewTop(), layer = layerAt(col, row);
        if (layer < 0) out.add(new int[] { sx, sy, t, t });
        else for (int[] r : runs(gp.tileM.mapLayers.get(layer)[col][row])) out.add(new int[] { sx + r[1] * px, sy + r[0] * px, (r[2] - r[1]) * px, px });
    }

    private Cliffs.Cliff cliffAt(int col, int row) {
        Cliffs.Cliff c = gp.cliffs == null || gp.cliffs.isEmpty() ? null : gp.cliffs.under(col, row);
        return c == null || c.room() ? null : c;
    }

    /** Part of a hill of the Cliffs tool that rises above this height. */
    private boolean rises(int col, int row, int up) {
        Cliffs.Cliff c = cliffAt(col, row);
        return c != null && gp.cliffs.total(c) > up;
    }

    private boolean is(int col, int row, int what) {
        int layer = layerAt(col, row);
        return layer >= 0 && (known.get(gp.tileM.mapLayers.get(layer)[col][row])[0] & what) != 0;
    }

    private boolean isOnPlanks(int x, int y) {
        for (Rect r : planks) if (x >= r.x && y >= r.y && x < r.x + r.width && y < r.y + r.height) return true;
        return false;
    }

    /** The front of this part of the hill is further down the screen than their feet. */
    private boolean isBehind(int col, int row, int foot) {
        int layer = layerAt(col, row), rock = ART;
        for (; layer >= 0; layer = layerAt(col, ++row)) rock = known.get(gp.tileM.mapLayers.get(layer)[col][row])[1];
        return foot <= (row - 1) * gp.tileSize + rock * gp.tileSize / ART;
    }

    /** The topmost layer that has rock here, or -1. */
    private int layerAt(int col, int row) {
        if (col < 0 || row < 0 || col >= gp.tileM.currentMapCols || row >= gp.tileM.currentMapRows) return -1;
        for (int l = gp.tileM.mapLayers.size() - 1; l >= 0; l--) {
            int gid = gp.tileM.mapLayers.get(l)[col][row];
            if (gid != 0 && known.containsKey(gid)) return l;
        }
        return -1;
    }

    private List<int[]> runs(int gid) {
        return runs.computeIfAbsent(gid, k -> {
            List<int[]> out = new ArrayList<>();
            tile.Tile is = gp.tileM.getTileByGID(k);
            if (is == null || is.image == null) return out;
            int w = is.image.nativeWidth(), h = is.image.nativeHeight();
            Sprite.beginPixelBatch();
            try {
                for (int y = 0; y < ART; y++) {
                    int[] open = null;
                    for (int x = 0; x < ART; x++) {
                        if (is.image.getRGB(x * w / ART, y * h / ART) >>> 24 <= 128) open = null;
                        else if (open == null) out.add(open = new int[] { y, x, x + 1 });
                        else open[2]++;
                    }
                }
            } finally {
                Sprite.endPixelBatch();
            }
            return out;
        });
    }
}
