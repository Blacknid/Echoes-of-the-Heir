package environment;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import gfx.Sprite;
import main.GamePanel;
import map.Cliffs;
import tile.TileManager;

/** Where exactly the edge of a hill begins, pixel by pixel. What goes in below a hill ends there. */
public final class HillEdge {

    public static final int NONE = Integer.MIN_VALUE, ART = 4; // screen pixels of an art pixel
    private static final int FAR = 40;                          // art pixels: so far behind the wall it is looked for

    private final GamePanel gp;
    private final Set<Integer> known = new HashSet<>();
    private Object of;

    public HillEdge(GamePanel gp) { this.gp = gp; }

    /** The tiles of this map that belong to a rock, as far as {@code cliffs.json} knows them. */
    private Set<Integer> known() {
        Object sheets = gp.tileM.getTilesets().isEmpty() ? null : gp.tileM.getTilesets().get(0);
        if (sheets == of) return known;
        of = sheets;
        known.clear();
        for (Cliffs.Look look : Cliffs.looks()) for (TileManager.Tileset s : gp.tileM.getTilesets()) if (s.source().endsWith(look.sheet())) {
            look.tiles().forEach((name, at) -> {
                if (!name.equals("c")) for (int[] p : at) known.add(s.firstGID() + p[1] * s.columns() + p[0]);
            });
        }
        return known;
    }

    /**
     * @param across from left to right, else down the screen
     * @param dir    1 or -1, towards the hill
     * @param edge   about where it begins, in the world
     * @param side   the first of the lines; there are n of them, each an art pixel wide
     * @return for each line where the hill begins, or {@link #NONE}
     */
    public int[] find(boolean across, int dir, int edge, int side, int n) {
        int[] out = new int[n];
        Arrays.fill(out, NONE);
        if (known().isEmpty()) return out;
        Sprite.beginPixelBatch();
        try {
            int from = Math.floorDiv(edge, ART) - dir * 16 - (dir < 0 ? 1 : 0);
            for (int i = 0; i < n; i++) for (int k = 0; k < FAR + 16; k++) {
                int along = (from + dir * k) * ART + ART / 2, s = side + i * ART + ART / 2;
                if (!isRock(across ? along : s, across ? s : along)) continue;
                out[i] = (from + dir * k + (dir < 0 ? 1 : 0)) * ART;
                break;
            }
        } finally {
            Sprite.endPixelBatch();
        }
        return out;
    }

    private boolean isRock(int x, int y) {
        int t = gp.tileSize, col = Math.floorDiv(x, t), row = Math.floorDiv(y, t);
        if (col < 0 || row < 0 || col >= gp.tileM.currentMapCols || row >= gp.tileM.currentMapRows) return false;
        for (int[][] layer : gp.tileM.mapLayers) {
            int gid = layer[col][row];
            if (gid == 0 || !known.contains(gid)) continue;
            tile.Tile is = gp.tileM.getTileByGID(gid);
            if (is == null || is.image == null) continue;
            int w = is.image.nativeWidth(), h = is.image.nativeHeight();
            if (is.image.getRGB(Math.floorMod(x, t) * w / t, Math.floorMod(y, t) * h / t) >>> 24 > 128) return true;
        }
        return false;
    }
}
