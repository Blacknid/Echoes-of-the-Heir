package map;

import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import tile.Tile;
import tile.TileManager;

/**
 * Where the water really begins. The areas to swim in are made of boxes, but on the tiles of a shore one sees the line: where such
 * a tile is see-through, or shows foam, there is water. Without pictures (on a server) only the areas count.
 */
public final class Shoreline {

    /** How much of a place is water, 0 to 1, and which way it lies. */
    public record Under(float share, float dx, float dy) { }

    private static final Under DRY = new Under(0, 0, 0);

    private final GamePanel gp;
    private boolean known, seen;                                  // seen: there are pictures to look at
    private final Set<Integer> shore = new HashSet<>();           // cells with a shore that belongs to an area
    private final Map<Integer, BitSet> land = new HashMap<>();    // of a tile: its dots that are not water

    public Shoreline(GamePanel gp) { this.gp = gp; }

    /** The tiles or the areas are others now. */
    public void forget() { known = false; }

    public boolean isWater(int x, int y) { return isWater(x, y, false); }

    /** @param below for somebody who swims: also the water below flat bridges */
    public boolean isWater(int x, int y, boolean below) {
        EventHandler events = gp.eHandler;
        if (events.waterZones.isEmpty() || events.secrets.hasWays() && events.secrets.isOnWay(x, y, below)) return false;
        if (!known) look();
        int t = gp.tileSize, col = Math.floorDiv(x, t), row = Math.floorDiv(y, t);
        if (!shore.contains(key(col, row))) return events.isWaterThere(new Rect(x, y, 1, 1));
        TileManager tm = gp.tileM;
        for (int l = 0; l < tm.mapLayers.size(); l++) {
            if (!isGround(l)) continue;
            int gid = tm.mapLayers.get(l)[col][row];
            BitSet dots = gid == 0 ? null : land.get(gid);
            if (dots != null && dots.get((y - row * t) * 32 / t * 32 + (x - col * t) * 32 / t)) return false;
        }
        return true;
    }

    public Under under(Rect feet) { return under(feet, false); }

    public Under under(Rect feet, boolean below) {
        if (gp.eHandler.waterZones.isEmpty()) return DRY;
        int n = 0, across = 5, down = 4;
        float dx = 0, dy = 0;
        for (int a = 0; a < across; a++) for (int b = 0; b < down; b++) {
            if (!isWater(feet.x + (feet.width - 1) * a / (across - 1), feet.y + (feet.height - 1) * b / (down - 1), below)) continue;
            n++;
            dx += a / (across - 1f) - 0.5f;
            dy += b / (down - 1f) - 0.5f;
        }
        if (n == 0) return DRY;
        float far = (float) Math.hypot(dx, dy);
        return new Under(n / (float) (across * down), far < 0.01f ? 0 : dx / far, far < 0.01f ? 0 : dy / far);
    }

    private static int key(int col, int row) { return col << 16 | row & 0xFFFF; }

    /** What one walks on, or looks at the water through. */
    private boolean isGround(int layer) {
        TileManager tm = gp.tileM;
        String bucket = layer < tm.layerRenderBucket.size() ? tm.layerRenderBucket.get(layer) : null;
        if ("foreground".equals(bucket) || "depth".equals(bucket) || tm.layerForeground.get(layer) || tm.layerDepthSort.get(layer)) return false;
        String name = tm.layerNames.get(layer).toLowerCase();
        for (String word : new String[] { "ground", "floor", "mud", "coast", "path", "soil", "dirt" }) if (name.startsWith(word) || word.equals("coast") && name.contains(word)) return true;
        return false;
    }

    private void look() {
        known = true;
        shore.clear();
        land.clear();
        TileManager tm = gp.tileM;
        int t = gp.tileSize;
        Set<Integer> coasts = new HashSet<>(), others = new HashSet<>();
        for (int l = 0; l < tm.mapLayers.size(); l++) {
            if (!isGround(l)) continue;
            int[][] cells = tm.mapLayers.get(l);
            for (int c = 0; c < cells.length; c++) for (int r = 0; r < cells[c].length; r++) {
                int gid = cells[c][r];
                if (gid == 0 || others.contains(gid)) continue;
                if (!coasts.contains(gid) && !isCoast(gid)) {
                    others.add(gid);
                    continue;
                }
                coasts.add(gid);
                if (gp.eHandler.isWaterThere(new Rect(c * t, r * t, t, t))) shore.add(key(c, r));
            }
        }
        Set<Integer> needed = new HashSet<>();
        for (int l = 0; l < tm.mapLayers.size(); l++) if (isGround(l)) for (int k : shore) needed.add(tm.mapLayers.get(l)[k >> 16][k & 0xFFFF]);
        needed.remove(0);
        seen = true;
        Sprite.beginPixelBatch();
        try {
            for (int gid : needed) land.put(gid, dotsOf(gid));
        } finally {
            Sprite.endPixelBatch();
        }
        if (!seen) shore.clear();
    }

    private boolean isCoast(int gid) {
        TileManager.Tileset of = null;
        for (TileManager.Tileset s : gp.tileM.getTilesets()) if (gid >= s.firstGID() && gid < s.firstGID() + s.tileCount()) of = s;
        if (of == null) return false;
        String source = of.source().toLowerCase();
        return source.contains("coast") || source.contains("grass_water");
    }

    private BitSet dotsOf(int gid) {
        BitSet out = new BitSet(32 * 32);
        Tile t = gp.tileM.getTileByGID(gid);
        if (t == null || t.image == null) return out;
        if (t.image.isHeadless()) {
            seen = false;
            return out;
        }
        int w = t.image.nativeWidth(), h = t.image.nativeHeight();
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) if (isLand(t.image.getRGB(x * w / 32, y * h / 32))) out.set(y * 32 + x);
        return out;
    }

    /** Neither see-through nor the blue of foam and shadows on the water. */
    public static boolean isLand(int argb) {
        int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        return argb >>> 24 >= 128 && !(b > r + 36 && b > g - 24);
    }
}
