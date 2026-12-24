package environment;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Sprite;
import main.GamePanel;
import tile.Tile;
import tile.TileManager;

/**
 * Where light from above reaches the ground of a map: a small picture with one dot per tile, black on the rock around a cave and
 * grey next to it, so that beams get lost before they lie on the dark.
 */
final class RoomMask {

    private static final int DARK = 26;           // a tile that is not lighter than this, of 255, is rock in the dark

    private final GamePanel gp;
    private Texture picture;
    private String map;

    RoomMask(GamePanel gp) { this.gp = gp; }

    /** The map has changed. */
    void forget() { map = null; }

    /** Smooth between the dots; row 0 is the upper one. */
    Texture picture() {
        TileManager tm = gp.tileM;
        String now = gp.mapManager.currentMapId + " " + tm.currentMapCols + " " + tm.currentMapRows;
        if (picture != null && now.equals(map)) return picture;
        int cols = Math.max(1, tm.currentMapCols), rows = Math.max(1, tm.currentMapRows);
        boolean[][] dark = new boolean[cols][rows];
        Map<Integer, Integer> known = new HashMap<>();
        Sprite.beginPixelBatch();
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) dark[c][r] = isDark(c, r, known);
        Sprite.endPixelBatch();
        Pixmap p = new Pixmap(cols, rows, Pixmap.Format.RGB888);
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            boolean near = false;
            for (int a = Math.max(0, c - 1); a <= Math.min(cols - 1, c + 1); a++) for (int b = Math.max(0, r - 1); b <= Math.min(rows - 1, r + 1); b++) near |= dark[a][b];
            float light = dark[c][r] ? 0f : near ? 0.6f : 1f;
            p.setColor(light, light, light, 1f);
            p.drawPixel(c, r);
        }
        if (picture != null) picture.dispose();
        picture = new Texture(p);
        picture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        p.dispose();
        map = now;
        return picture;
    }

    /** What one sees of this cell from above: the uppermost tile that covers it. */
    private boolean isDark(int c, int r, Map<Integer, Integer> known) {
        List<int[][]> layers = gp.tileM.mapLayers;
        for (int l = layers.size() - 1; l >= 0; l--) {
            int[][] tiles = layers.get(l);
            int gid = c < tiles.length && r < tiles[c].length ? tiles[c][r] : 0;
            if (gid == 0) continue;
            int light = known.computeIfAbsent(gid, this::light);
            if (light >= 0) return light <= DARK;
        }
        return true;
    }

    /** 0 to 255, or -1 if one sees through much of it. */
    private int light(int gid) {
        Tile t = gp.tileM.getTileByGID(gid);
        if (t == null || t.image == null) return -1;
        int holes = 0, light = 0, n = 5, w = t.image.nativeWidth(), h = t.image.nativeHeight();
        for (int i = 0; i < n * n; i++) {
            int p = t.image.getRGB((i % n * 2 + 1) * w / (n * 2), (i / n * 2 + 1) * h / (n * 2));
            if (p >>> 24 < 200) holes++;
            else light += ((p >> 16 & 255) * 3 + (p >> 8 & 255) * 6 + (p & 255)) / 10;
        }
        return holes > n * n / 3 ? -1 : light / (n * n - holes);
    }
}
