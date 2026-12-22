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
 * on them. Their shadow falls on the ground and on that edge. The edges are known by their tiles ({@code cliffs.json}), also where they were placed by hand.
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
                    case "w", "sw", "wf", "wff", "swf", "swff", "faceL", "faceL2", "baseL", "footL" -> LEFT;
                    case "e", "se", "ef", "eff", "sef", "seff", "faceR", "faceR2", "baseR", "footR" -> RIGHT;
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
        boolean person = e.type == Entity.TYPE_PLAYER || e.type == Entity.TYPE_NPC || e.type == Entity.TYPE_MONSTER;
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
                            drawn.add(new int[] { x + a * px - gp.viewLeft(), y + r[0] * px - gp.viewTop(), (n - a) * px, px });
                        }
                        a = n + 1;
                    }
                }
            }
        }
        light.draw(g2, bright);
        if (!drawn.isEmpty()) entity.GroundShadow.again(g2, e, drawn);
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
