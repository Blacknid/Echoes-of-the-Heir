package map;

import java.util.ArrayList;
import java.util.Base64;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import main.GamePanel;

/** Where the player has been on each map, and the spot they pinned. Saved with the game. */
public class Travels {

    /** A spot on a map, in world pixels. */
    public record Pin(String map, int x, int y) { }

    private record Seen(int cols, int rows, BitSet tiles) { }

    private final GamePanel gp;
    private final Map<String, Seen> maps = new HashMap<>();
    private String lastMap;
    private int lastCol, lastRow;

    public Pin pin;

    public Travels(GamePanel gp) { this.gp = gp; }

    public void clear() {
        maps.clear();
        lastMap = null;
        pin = null;
    }

    /** Called every tick of play; only does something when the player reaches another tile. */
    public void update() {
        int ts = gp.tileSize, col = (gp.player.worldX + ts / 2) / ts, row = (gp.player.worldY + ts / 2) / ts;
        String map = gp.mapManager.currentMapId;
        if (map.equals(lastMap) && col == lastCol && row == lastRow) return;
        lastMap = map;
        lastCol = col;
        lastRow = row;
        Seen s = here();
        // About what the screen shows, with the corners rounded off.
        float wide = gp.screenWidth * 0.6f / ts, tall = gp.screenHeight * 0.6f / ts;
        for (int y = Math.max(0, row - (int) tall); y <= Math.min(s.rows - 1, row + (int) tall); y++)
            for (int x = Math.max(0, col - (int) wide); x <= Math.min(s.cols - 1, col + (int) wide); x++) {
                float dx = (x - col) / wide, dy = (y - row) / tall;
                if (dx * dx + dy * dy <= 1) s.tiles.set(y * s.cols + x);
            }
    }

    /** Has this tile of the current map been seen? */
    public boolean seen(int col, int row) {
        Seen s = here();
        return col >= 0 && row >= 0 && col < s.cols && row < s.rows && s.tiles.get(row * s.cols + col);
    }

    private Seen here() {
        int cols = gp.tileM.currentMapCols, rows = gp.tileM.currentMapRows;
        Seen s = maps.get(gp.mapManager.currentMapId);
        if (s != null && s.cols == cols && s.rows == rows) return s;
        Seen fresh = new Seen(cols, rows, new BitSet(cols * rows));
        if (s != null) { // the map was resized since
            for (int i = s.tiles.nextSetBit(0); i >= 0; i = s.tiles.nextSetBit(i + 1)) {
                int col = i % s.cols, row = i / s.cols;
                if (col < cols && row < rows) fresh.tiles.set(row * cols + col);
            }
        }
        maps.put(gp.mapManager.currentMapId, fresh);
        return fresh;
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    /** Has the player ever been on this map? */
    public boolean visited(String map) {
        for (String s : saveMaps()) if (s.startsWith(map + ":") || s.equals(map)) return true;
        return false;
    }

    public List<String> saveMaps() {
        List<String> out = new ArrayList<>();
        maps.forEach((id, s) -> out.add(id + ":" + s.cols + ":" + s.rows + ":" + Base64.getEncoder().encodeToString(s.tiles.toByteArray())));
        return out;
    }

    public String savePin() { return pin == null ? "" : pin.map + ":" + pin.x + ":" + pin.y; }

    /** Either may be null, for saves made before there was anything to remember. A broken entry is skipped. */
    public void load(List<String> savedMaps, String savedPin) {
        clear();
        if (savedMaps != null) for (String line : savedMaps) {
            try {
                String[] part = line.split(":", -1);
                maps.put(part[0], new Seen(Math.max(1, Integer.parseInt(part[1])), Math.max(1, Integer.parseInt(part[2])),
                        BitSet.valueOf(Base64.getDecoder().decode(part[3]))));
            } catch (RuntimeException ignored) { }
        }
        if (savedPin == null || savedPin.isBlank()) return;
        try {
            String[] part = savedPin.split(":", -1);
            pin = new Pin(part[0], Integer.parseInt(part[1]), Integer.parseInt(part[2]));
        } catch (RuntimeException ignored) { }
    }
}
