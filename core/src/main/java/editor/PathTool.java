package editor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import ui.PixelUi;

/**
 * The path tool: how wide it paints, and paths drawn from point to point. What it would paint shows before the click.
 * It works on the corners between tiles, see {@link Terrain#paintCorners}: as many rows of corners as the path is wide.
 */
class PathTool {

    static final int WIDEST = 12;
    private static final String[] WAYS = { "Free", "Line", "Curve" };

    final GamePanel gp;
    final MapEditor editor;
    private int width = 2, way = 0;
    private boolean erase = false;

    private final List<double[]> points = new ArrayList<>(); // in pixels of the layer
    private int pointLayer;

    // What the tiles would be, worked out again when something changed.
    private String shownKey = "";
    private Map<Long, Integer> shown = Map.of();
    private Collection<int[]> shownCorners = List.of();

    PathTool(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    // What the water tool does in another way
    /** What it paints with, or null. */
    Terrain.Ground ground() { return editor.ground(); }
    int layer() { return editor.pathLayer(); }
    /** Why nothing can be painted now, or null. */
    String whyNot() { return editor.layers.isUsable(layer()) ? null : editor.layers.whyNot(layer()); }
    /** Put these tiles into the map. */
    void lay(MapEditor.Edit e, Map<Long, Integer> tiles, int layer) {
        tiles.forEach((key, gid) -> editor.change(e, layer, (int) (key >> 32), (int) (long) key, gid));
    }
    /** These are about to be painted from point to point. */
    void keepCorners(Collection<int[]> corners) { }
    void drawTile(GdxRenderer g2, int gid, int x, int y) {
        tile.Tile t = gid == 0 ? null : gp.tileM.getTileByGID(gid);
        if (t != null && t.image != null) g2.drawImage(t.image, x, y - t.drawOffsetY);
    }

    void addSettings(List<MapEditor.Setting> out) {
        out.add(new MapEditor.Setting("Width", width() == 1 ? "1 tile" : width() + " tiles", this::widen));
        out.add(new MapEditor.Setting("Draw", WAYS[way], d -> { letGo(); way = Math.floorMod(way + d, 3); }));
        out.add(new MapEditor.Setting("Do", erase ? "Erase" : "Paint", d -> erase = !erase));
    }

    /** Never thinner than what there are tiles for. */
    int width() {
        Terrain.Ground g = ground();
        return g == null ? width : Math.max(width, Terrain.narrowest(g));
    }

    void widen(int dir) {
        Terrain.Ground g = ground();
        int least = g == null ? 1 : Terrain.narrowest(g);
        if (width() + dir < least && least > 1) editor.say("This ground has no tiles for a path of " + (least - 1));
        width = EditorPanel.clamp(width() + dir, least, WIDEST);
    }

    boolean erases() { return erase; }
    /** Clicks set points instead of painting. */
    boolean byPoints() { return way > 0; }
    boolean isDrawing() { return !points.isEmpty(); }

    // ── Points ───────────────────────────────────────────────────────────────

    /** A click at this place of the world; on the last point again it is finished. */
    void click(int wx, int wy) {
        if (points.isEmpty()) {
            pointLayer = layer();
            if (whyNot() != null) {
                editor.say(whyNot());
                return;
            }
        }
        double[] at = place(wx, wy);
        if (!points.isEmpty()) {
            double[] last = points.get(points.size() - 1);
            if (Math.hypot(at[0] - last[0], at[1] - last[1]) < gp.tileSize / 2.0) {
                if (points.size() > 1) keep();
                return;
            }
        }
        points.add(at);
    }

    /** The mouse in the layer; with Shift a line only goes level, upright or diagonal. */
    private double[] place(int wx, int wy) {
        double x = wx - editor.layerShiftX(pointLayer), y = wy - editor.layerShiftY(pointLayer);
        if (points.isEmpty() || way != 1 || !MapEditor.shiftDown()) return new double[] { x, y };
        return straight(points.get(points.size() - 1), x, y);
    }

    /** This place, or the one next to it that lies level, upright or diagonal from the last. */
    static double[] straight(double[] last, double x, double y) {
        double dx = x - last[0], dy = y - last[1], angle = Math.round(Math.atan2(dy, dx) / (Math.PI / 4)) * (Math.PI / 4);
        double far = dx * Math.cos(angle) + dy * Math.sin(angle);
        return new double[] { last[0] + Math.cos(angle) * far, last[1] + Math.sin(angle) * far };
    }

    void takeBack() {
        if (!points.isEmpty()) points.remove(points.size() - 1);
    }

    boolean letGo() {
        if (points.isEmpty()) return false;
        points.clear();
        return true;
    }

    /** Paint the whole path as one step. */
    void keep() {
        if (points.isEmpty() || ground() == null) return;
        MapEditor.Edit e = new MapEditor.Edit();
        Collection<int[]> corners = along(points);
        keepCorners(corners);
        lay(e, result(corners, pointLayer, erase), pointLayer);
        points.clear();
        finish(e, erase);
    }

    /** The last of a step, and the step is one to undo. */
    void finish(MapEditor.Edit e, boolean off) { editor.finish(e); }

    // ── What it covers ───────────────────────────────────────────────────────

    /** The corners under a round brush here, in pixels of the layer: a corner is named after the tile below and right of it. */
    List<int[]> corners(double x, double y) {
        int w = width(), ts = gp.tileSize;
        // An odd number of corners has one in the middle, an even one has the middle of a tile there.
        double cx = w % 2 == 1 ? Math.rint(x / ts) : Math.floor(x / ts) + 0.5, cy = w % 2 == 1 ? Math.rint(y / ts) : Math.floor(y / ts) + 0.5;
        List<int[]> out = new ArrayList<>();
        for (int r = (int) Math.ceil(cy - w / 2.0); r <= cy + w / 2.0; r++) for (int c = (int) Math.ceil(cx - w / 2.0); c <= cx + w / 2.0; c++) {
            if ((c - cx) * (c - cx) + (r - cy) * (r - cy) <= w * w / 4.0 + 0.01) out.add(new int[] { c, r });
        }
        return out;
    }

    private Collection<int[]> along(List<double[]> way) {
        Map<Long, int[]> out = new LinkedHashMap<>();
        for (double[] p : follow(way, this.way == 2, gp.tileSize / 4.0)) for (int[] c : corners(p[0], p[1])) out.putIfAbsent(key(c[0], c[1]), c);
        return out.values();
    }

    /** Places along a line through these points, no further apart than this. */
    static List<double[]> follow(List<double[]> way, boolean curve, double step) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < way.size(); i++) {
            double[] a = way.get(i);
            out.add(a);
            if (i + 1 == way.size()) break;
            double[] b = way.get(i + 1);
            int n = (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) * 1.3 / step);
            for (int k = 1; k < n; k++) {
                out.add(between(way, i, k / (double) n, curve));
            }
        }
        return out;
    }

    /** Between point i and the next: straight, or on a soft curve through all of them. */
    private static double[] between(List<double[]> way, int i, double t, boolean curve) {
        double[] a = way.get(i), b = way.get(i + 1), out = new double[2];
        if (!curve || way.size() < 3) return new double[] { a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t };
        double far = Math.hypot(b[0] - a[0], b[1] - a[1]);
        double[] from = heading(way, i), to = heading(way, i + 1);
        double t2 = t * t, t3 = t2 * t;
        for (int k = 0; k < 2; k++) {
            out[k] = (2 * t3 - 3 * t2 + 1) * a[k] + (t3 - 2 * t2 + t) * far * from[k] + (3 * t2 - 2 * t3) * b[k] + (t3 - t2) * far * to[k];
        }
        return out;
    }

    /** Which way the curve runs through this point. */
    private static double[] heading(List<double[]> way, int i) {
        double[] a = way.get(Math.max(0, i - 1)), b = way.get(Math.min(way.size() - 1, i + 1));
        double far = Math.max(1, Math.hypot(b[0] - a[0], b[1] - a[1]));
        return new double[] { (b[0] - a[0]) / far, (b[1] - a[1]) / far };
    }

    static long key(int col, int row) { return (long) col << 32 | row & 0xFFFFFFFFL; }

    /** The tiles that would change, and to what. */
    Map<Long, Integer> result(Collection<int[]> corners, int layer, boolean off) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        int[][] tiles = gp.tileM.mapLayers.get(layer);
        Terrain.paintCorners(ground(), editor.grounds(), new Terrain.Grid() {
            @Override public int get(int col, int row) {
                if (!editor.inMap(col, row)) return -1;
                Integer now = out.get(key(col, row));
                return now != null ? now : tiles[col][row];
            }
            @Override public void set(int col, int row, int gid) { out.put(key(col, row), gid); }
        }, corners, !off, width() == 1);
        out.entrySet().removeIf(e -> tiles[(int) (e.getKey() >> 32)][(int) (long) e.getKey()] == e.getValue());
        return out;
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    /** @param off erasing now, whatever is set */
    void draw(GdxRenderer g2, int wx, int wy, boolean onMap, boolean off, boolean busy) {
        if (ground() == null) return;
        boolean line = !busy && isDrawing();
        off |= erase;
        int layer = line ? pointLayer : layer(), ts = gp.tileSize;
        int ox = editor.layerShiftX(layer), oy = editor.layerShiftY(layer);
        List<double[]> way = new ArrayList<>();
        if (line) way.addAll(points);
        if (onMap) way.add(line ? place(wx, wy) : new double[] { wx - ox, wy - oy });
        if (way.isEmpty()) return;

        StringBuilder key = new StringBuilder().append(ground().name()).append(layer).append(' ').append(width()).append(this.way).append(off).append(editor.tileEdits());
        for (double[] p : way) key.append(' ').append((int) p[0]).append(',').append((int) p[1]);
        if (!key.toString().equals(shownKey)) {
            shownKey = key.toString();
            shownCorners = along(way);
            shown = busy ? Map.of() : result(shownCorners, layer, off); // while painting, the map itself shows it
        }
        for (Map.Entry<Long, Integer> e : shown.entrySet()) {
            int x = editor.sx((int) (e.getKey() >> 32) * ts + ox), y = editor.sy((int) (long) e.getKey() * ts + oy);
            if (x + ts < 0 || y + ts < 0 || x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom) continue;
            if (off) {
                g2.setColor(OFF);
                g2.fillRect(x, y, ts, ts);
            }
            g2.setAlpha(0.8f);
            drawTile(g2, e.getValue(), x, y);
            g2.setAlpha(1f);
        }
        editor.outline(g2, new ArrayList<>(shownCorners), ox - ts / 2, oy - ts / 2, off ? PixelUi.RED : PixelUi.GOLD, CLEAR);
        if (line) dots(g2, editor, points, ox, oy);
    }

    /** The points that were clicked. */
    static void dots(GdxRenderer g2, MapEditor editor, List<double[]> points, int ox, int oy) {
        int dot = editor.line(8), rim = editor.line(2);
        for (double[] p : points) {
            int x = editor.sx((int) p[0] + ox) - dot / 2, y = editor.sy((int) p[1] + oy) - dot / 2;
            g2.setColor(PixelUi.INK);
            g2.fillRect(x - rim, y - rim, dot + rim * 2, dot + rim * 2);
            g2.setColor(Color.WHITE);
            g2.fillRect(x, y, dot, dot);
        }
    }
    static final Color OFF = new Color(238, 75, 75, 90), CLEAR = new Color(0, 0, 0, 0);

    /** What the mouse buttons do now: left and right. */
    String[] hints() {
        String does = erase ? "Erase" : "Paint";
        if (!byPoints()) return new String[] { does, "Erase" };
        return isDrawing() ? new String[] { "Next point", "Take back" } : new String[] { "First point", "Erase" };
    }

    String help() { return isDrawing() ? "Enter: keep   Esc: away" : null; }
}
