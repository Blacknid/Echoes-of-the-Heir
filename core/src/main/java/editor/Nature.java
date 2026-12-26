package editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_Prop;
import tile.Plants;
import tile.Plants.Kind;
import tile.SecretArt;
import tile.TileManager;
import tile.interactiveTile;
import ui.PixelUi;

/**
 * Fills a box of the map with plants, trees and rocks, and a path if one wants. What it makes hangs over the map as a
 * preview until it is kept; then it is one step to undo. Only open ground is used, and no way is ever closed.
 */
final class Nature {

    /** What can grow. {@code home}: the place whose plants are taken where the map's own place has none of a sort. */
    enum Look {
        MEADOW("Meadow", "tuft", "village", 1, 1), FOREST("Forest", "woods_plant", "woods", 3, 1), SHORE("Shore", "reeds", "lake", 1, 1),
        CAVE("Cave", "glow_fern", "cave", 0, 2), LUSH("Lush", "blossom_bush", "lush", 2, 1), FLOWERS("Flowers", "flower_red", "village", 0, 0);

        final String title, icon, home;
        final int trees, rocks; // to begin with
        Look(String title, String icon, String home, int trees, int rocks) {
            this.title = title;
            this.icon = icon;
            this.home = home;
            this.trees = trees;
            this.rocks = rocks;
        }
    }

    private static final String[] MANY = { "None", "Few", "Some", "Many" };
    private static final int THICKEST = 9, MARGIN = 6;
    private static final byte NOTHING = 0, OPEN = 1, ROAD = 2, WATER = 3, TAKEN = 4;
    private static final int FAR = 99;

    /** Something that is about to grow. {@code more}: what else is written into the map for it, as name, type, value, or null. */
    private record Grown(EditorPanel.Item item, int x, int y, boolean free, Entity live, String[][] more) {
        Grown(EditorPanel.Item item, int x, int y, boolean free, Entity live) { this(item, x, y, free, live, null); }
    }

    private final GamePanel gp;
    private final MapEditor editor;

    Look look = Look.MEADOW;
    private int thickness = 5;
    private boolean path = false, clearing = false;
    private final Map<Look, Integer> trees = new EnumMap<>(Look.class), rocks = new EnumMap<>(Look.class);

    private Rect box;                                             // in tiles; null while there is no preview
    private Set<Long> only;                                       // just these cells of it, or null
    private boolean shore;                                        // for the water tool: no trees and rocks, and what fits the map
    private Look before;                                          // what was chosen before that
    private boolean own = true, brushes = false;                  // plants of the preset, not of the map; the area is painted
    private int size = 4;
    private final List<Grown> kept = new ArrayList<>();           // these stay while some cells are added
    private Set<Long> fresh;                                      // ... and only in these something new grows
    private long version = new Random().nextLong();
    private final List<Grown> grown = new ArrayList<>();
    private final Map<Long, int[]> road = new LinkedHashMap<>();  // {col, row, gid}
    private int roadLayer;
    private final List<MapEditor.Placed> old = new ArrayList<>(); // to be cleared; out of sight while the preview hangs

    Nature(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
        for (Look l : Look.values()) {
            trees.put(l, l.trees);
            rocks.put(l, l.rocks);
        }
    }

    // ── What the editor asks and tells ───────────────────────────────────────

    boolean isShowing() { return box != null; }
    boolean isIn(int col, int row) { return box != null && box.contains(col, row) && (only == null || only.contains(key(col, row))); }
    private static long key(int col, int row) { return (long) col << 32 | row & 0xFFFFFFFFL; }

    List<MapEditor.Setting> settings() {
        List<MapEditor.Setting> out = new ArrayList<>();
        out.add(new MapEditor.Setting("Trees", MANY[trees.get(look)], d -> { trees.merge(look, d, (a, b) -> Math.floorMod(a + b, MANY.length)); again(); }));
        out.add(new MapEditor.Setting("Rocks", MANY[rocks.get(look)], d -> { rocks.merge(look, d, (a, b) -> Math.floorMod(a + b, MANY.length)); again(); }));
        boolean can = pathGround() != null;
        out.add(new MapEditor.Setting("Path", !can ? "None" : path ? "On" : "Off", d -> {
            if (can) path = !path;
            else editor.say("This map has no path ground. Make one in Tiled");
            again();
        }));
        out.add(new MapEditor.Setting("Clear", clearing ? "On" : "Off", d -> { clearing = !clearing; again(); }));
        out.add(new MapEditor.Setting("Thick", String.valueOf(thickness), this::thicker));
        if (brushes) out.add(new MapEditor.Setting("Size", String.valueOf(size), this::widen));
        out.add(new MapEditor.Setting("Plants", own ? "Preset" : "This map", d -> { own = !own; again(); }));
        out.add(new MapEditor.Setting("Area", brushes ? "Brush" : "Box", d -> { letGo(); brushes = !brushes; }));
        return out;
    }

    void choose(Look l) {
        look = l;
        again();
    }

    void thicker(int by) {
        int next = Math.max(1, Math.min(THICKEST, thickness + by));
        if (next == thickness) return;
        thickness = next;
        again();
    }

    /** Another one of the same sort. */
    void other() {
        version = version * 6364136223846793005L + 1442695040888963407L;
        again();
    }

    // ── A painted area ───────────────────────────────────────────────────────

    boolean brushes() { return brushes; }
    record Seen(String type, String value, int x, int y) { }
    /** What hangs over the map now. For the self test. */
    List<Seen> seen() { return grown.stream().map(g -> new Seen(g.item.type(), g.item.value(), g.x, g.y)).toList(); }
    void widen(int by) { size = Math.max(1, Math.min(12, size + by)); }
    void set(boolean own, boolean brushes, int thickness, Look look) { // for the self test
        this.own = own;
        this.brushes = brushes;
        this.thickness = thickness;
        this.look = look;
    }

    /** The cells under the round brush. */
    List<int[]> brush(int wx, int wy) {
        int ts = gp.tileSize;
        double cx = size % 2 == 1 ? Math.floorDiv(wx, ts) : Math.rint(wx / (double) ts) - 0.5, cy = size % 2 == 1 ? Math.floorDiv(wy, ts) : Math.rint(wy / (double) ts) - 0.5;
        List<int[]> out = new ArrayList<>();
        for (int r = (int) Math.floor(cy - size / 2.0); r <= cy + size / 2.0; r++) for (int c = (int) Math.floor(cx - size / 2.0); c <= cx + size / 2.0; c++) {
            if ((c - cx) * (c - cx) + (r - cy) * (r - cy) <= size * size / 4.0 + 0.01 && editor.inMap(c, r)) out.add(new int[] { c, r });
        }
        return out;
    }

    private final Set<Long> painted = new java.util.LinkedHashSet<>();
    private boolean takes;

    void startPainting(boolean takes) {
        painted.clear();
        this.takes = takes;
    }

    void paint(int wx, int wy) { for (int[] c : brush(wx, wy)) painted.add(key(c[0], c[1])); }

    /** The button is up: grow there, or no longer. */
    void endPainting() {
        Set<Long> cells = new HashSet<>(painted);
        painted.clear();
        if (takes) take(cells); else add(cells);
    }

    void add(Set<Long> cells) {
        if (cells.isEmpty()) return;
        if (box == null || only == null || shore) {
            letGo();
            only = new HashSet<>(cells);
            box = around(only);
            version = new Random().nextLong();
            again();
            return;
        }
        fresh = new HashSet<>(cells);
        fresh.removeAll(only);
        only.addAll(cells);
        box = around(only);
        if (!fresh.isEmpty()) {
            kept.addAll(grown);
            grown.clear();
            grow();
            kept.clear();
        }
        fresh = null;
    }

    /** What stands in these cells goes. A path stays, or it would end in the middle of a tile. */
    void take(Set<Long> cells) {
        if (box == null || only == null) return;
        only.removeAll(cells);
        if (only.isEmpty()) {
            letGo();
            return;
        }
        int ts = gp.tileSize, half = ts / 2;
        grown.removeIf(g -> cells.contains(key(Math.floorDiv(g.x + half, ts), Math.floorDiv(g.y + half, ts))));
        for (MapEditor.Placed p : new ArrayList<>(old)) { // and what was to be cleared there is back
            if (!cells.contains(key(Math.floorDiv(p.live.worldX + half, ts), Math.floorDiv(p.live.worldY + half, ts)))) continue;
            old.remove(p);
            bringBack(p);
        }
        box = around(only);
    }

    private static Rect around(Set<Long> cells) {
        int left = Integer.MAX_VALUE, top = left, right = 0, bottom = 0;
        for (long k : cells) {
            left = Math.min(left, (int) (k >> 32));
            right = Math.max(right, (int) (k >> 32));
            top = Math.min(top, (int) k);
            bottom = Math.max(bottom, (int) k);
        }
        return new Rect(left, top, right - left + 1, bottom - top + 1);
    }

    void fill(Rect tiles) {
        letGo();
        box = tiles;
        version = new Random().nextLong();
        again();
    }

    /** Reeds, flowers and lily pads for these cells {@code col << 32 | row}, with no trees and rocks. */
    void fillShore(Set<Long> cells) {
        letGo();
        box = around(cells);
        only = cells;
        shore = true;
        before = look;
        look = Look.SHORE;
        version = new Random().nextLong();
        again();
        if (grown.isEmpty()) letGo();
    }

    /** Done with a shore. */
    private void endShore() {
        if (shore) look = before;
        shore = false;
        only = null;
    }

    private void again() {
        if (box == null) return;
        putBack();
        grow();
    }

    /** Throw it away. False if there was nothing. */
    boolean letGo() {
        if (box == null) return false;
        putBack();
        box = null;
        endShore();
        return true;
    }

    /** The map is another one now: forget it without touching anything. */
    void forget() {
        box = null;
        endShore();
        grown.clear();
        road.clear();
        old.clear();
        plain.clear();
        pathKnown = false;
    }

    private boolean pathKnown;
    private Terrain.Ground pathGround;

    /** Null if this map has no ground for paths, or if that is its whole floor. */
    private Terrain.Ground pathGround() {
        if (pathKnown) return pathGround;
        pathKnown = true;
        pathGround = editor.findPathGround();
        if (pathGround == null) return null;
        roadLayer = editor.findPathLayer(pathGround);
        if (isFloor(roadLayer)) pathGround = null;
        return pathGround;
    }

    private int cellsOf(int layer) {
        int n = 0;
        for (int[] column : gp.tileM.mapLayers.get(layer)) for (int gid : column) if (gid != 0) n++;
        return n;
    }

    /** A layer of paths that lies on more than half of all ground is the floor itself, like in a cave. */
    private boolean isFloor(int layer) {
        int most = 0;
        for (int l = 0; l < layer; l++) if (gp.tileM.layerNames.get(l).toLowerCase().startsWith("ground")) most = Math.max(most, cellsOf(l));
        return most > 0 && cellsOf(layer) * 2 > most;
    }

    private void putBack() {
        for (MapEditor.Placed p : old) bringBack(p);
        old.clear();
        grown.clear();
        road.clear();
    }

    private void bringBack(MapEditor.Placed p) {
        for (int i = 0; i < gp.iTile.length; i++) if (gp.iTile[i] == null) {
            gp.iTile[i] = (interactiveTile) p.live;
            return;
        }
    }

    /** Make it part of the map, as one step. */
    void keep() {
        if (box == null) return;
        MapEditor.Edit e = new MapEditor.Edit();
        List<Grown> plants = new ArrayList<>(grown);
        List<int[]> tiles = new ArrayList<>(road.values());
        List<MapEditor.Placed> gone = new ArrayList<>(old);
        letGo();
        for (MapEditor.Placed p : gone) editor.remove(e, p);
        for (int[] t : tiles) editor.change(e, roadLayer, t[0], t[1], t[2]);
        int left = 0;
        for (Grown g : plants) {
            String block = with(editor.blockAt(g.item, g.x, g.y, g.free), g.more);
            if (!editor.place(e, new MapEditor.Placed(block, g.item.type(), g.item.value()), g.live)) left++;
        }
        editor.finish(e);
        int n = plants.size() - left;
        editor.say(left > 0 ? "This map is full: " + left + " did not fit" : "Kept " + n + (n == 1 ? " thing" : " things") + ". Ctrl+Z takes it back");
    }

    private static String with(String block, String[][] more) {
        if (more != null) for (String[] m : more) block = TmxPatcher.withProperty(block, m[0], m[1], m[2]);
        return block;
    }

    // ── Preview ──────────────────────────────────────────────────────────────

    void draw(GdxRenderer g2) {
        if (!painted.isEmpty()) editor.outline(g2, cellsOf(painted), 0, 0, takes ? PixelUi.RED : PixelUi.GOLD, PathTool.CLEAR);
        if (box == null) return;
        int ts = gp.tileSize;
        g2.setAlpha(0.85f);
        for (int[] t : road.values()) {
            tile.Tile tile = gp.tileM.getTileByGID(t[2]);
            if (tile == null || tile.image == null) continue;
            g2.drawImage(tile.image, editor.sx(t[0] * ts + editor.layerShiftX(roadLayer)), editor.sy(t[1] * ts + editor.layerShiftY(roadLayer)) - tile.drawOffsetY);
        }
        for (Grown g : grown) {
            g2.setAlpha(0.7f);
            if (g.live instanceof tile.IT_GrassPatch t) t.drawBack(g2);
            g.live.draw(g2);
        }
        g2.setAlpha(1f);
        if (only != null && !shore) editor.outline(g2, cellsOf(only), 0, 0, PixelUi.GOLD, PathTool.CLEAR);
        if (only == null) editor.frame(g2, new Rect(box.x * ts, box.y * ts, box.width * ts, box.height * ts), PixelUi.GOLD);
    }

    private static List<int[]> cellsOf(Set<Long> keys) {
        List<int[]> out = new ArrayList<>();
        for (long k : keys) out.add(new int[] { (int) (k >> 32), (int) k });
        return out;
    }

    // ── Looking at the land ──────────────────────────────────────────────────

    // Everything below is for the box and some tiles around it: [c][r] counts from (c0, r0).
    private int c0, r0, w, h;
    private byte[][] land;
    private boolean[][] free, keep, seen, rock; // a plant may be here; nothing solid here; must stay in sight; nobody can walk here
    private int[][] toRoad, toWater, toWall;
    private final Map<Integer, Boolean> plain = new HashMap<>();

    /** Where something may grow now. */
    private boolean inBox(int c, int r) { return fresh != null ? fresh.contains(key(c + c0, r + r0)) : isIn(c + c0, r + r0); }

    private void survey() {
        int cols = gp.tileM.currentMapCols, rows = gp.tileM.currentMapRows, ts = gp.tileSize;
        c0 = Math.max(0, box.x - MARGIN);
        r0 = Math.max(0, box.y - MARGIN);
        w = Math.min(cols, box.x + box.width + MARGIN) - c0;
        h = Math.min(rows, box.y + box.height + MARGIN) - r0;
        land = new byte[w][h];
        TileManager tm = gp.tileM;
        gfx.Sprite.beginPixelBatch();
        for (int l = 0; l < tm.mapLayers.size(); l++) {
            String name = l < tm.layerNames.size() ? tm.layerNames.get(l).toLowerCase() : "";
            int[][] tiles = tm.mapLayers.get(l);
            if (name.startsWith("path") && isFloor(l)) continue; // one walks on it everywhere anyway
            boolean floor = isBase(name);
            boolean hills = l < tm.layerNames.size() && map.Cliffs.OVER.equals(tm.layerNames.get(l)) && gp.cliffs != null;
            if (floor) readMain(tiles);
            for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) {
                int gid = tiles[c + c0][r + r0];
                if (gid != 0) land[c][r] = hills && isHilltop(c + c0, r + r0) ? OPEN : lie(land[c][r], name, gid, floor);
            }
        }
        gfx.Sprite.endPixelBatch();
        free = new boolean[w][h];
        keep = new boolean[w][h];
        seen = new boolean[w][h];
        rock = new boolean[w][h];
        boolean[][] wall = new boolean[w][h];
        Rect cell = new Rect();
        for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) {
            cell.setBounds((c + c0) * ts + 14, (r + r0) * ts + 14, ts - 28, ts - 28);
            rock[c][r] = gp.cChecker.hitsWall(cell);
            wall[c][r] = land[c][r] == TAKEN || rock[c][r];
            free[c][r] = land[c][r] == OPEN && !wall[c][r];
        }
        toRoad = far((c, r) -> land[c][r] == ROAD);
        toWater = far((c, r) -> land[c][r] == WATER);
        toWall = far((c, r) -> wall[c][r]);
        things();
    }

    /** On a hill whose rock brings its own ground, away from the rim: that ground is as good as any. */
    private boolean isHilltop(int col, int row) {
        map.Cliffs.Cliff on = gp.cliffs.under(col, row);
        return on != null && !on.room() && on.kind() != null && on.kind().fill() && gp.cliffs.shape(on).isInside(col, row);
    }

    /** Whether most of the box would be open ground, were it not for walls, which one does not see with this tool. */
    private boolean isWalledOff() {
        int n = 0;
        for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) if (inBox(c, r) && land[c][r] == OPEN && rock[c][r]) n++;
        return n * 2 > box.width * box.height;
    }

    /** What a cell is once this tile lies on it too. */
    private byte lie(byte below, String layer, int gid, boolean floor) {
        TileManager.Tileset set = tilesetOf(gid);
        String sheet = set == null ? "" : set.name().toLowerCase();
        boolean on = isOnTop(layer);
        if (set != null && layer.startsWith("cliffs") && map.Cliffs.isGrowth(set.source(), gid - set.firstGID(), set.columns())) return below;
        if (sheet.contains("stair")) return ROAD;
        if (layer.startsWith("water") && !layer.contains("ground")) return below == NOTHING ? WATER : below;
        if (layer.contains("wall") && !layer.contains("shadow")) return TAKEN;
        if (floor) return isPlain(gid) ? OPEN : TAKEN;
        if (layer.startsWith("path") || layer.contains("road") || layer.contains("dirt") && !on) return below == TAKEN ? TAKEN : ROAD;
        if (layer.startsWith("ground") && (layer.contains("square") || layer.contains("fish"))) return ROAD;
        if (!on) return TAKEN;
        return sheet.contains("coast") || isDark(gid) ? TAKEN : below;
    }

    /** Small things that lie on the ground and do not hinder a plant. */
    private static boolean isOnTop(String layer) {
        for (String word : new String[] { "detail", "grass", "spot", "shadow", "flower", "liana" }) if (layer.contains(word)) return true;
        return false;
    }

    static boolean isBase(String layer) {
        return (layer.startsWith("ground") || layer.startsWith("floor") || layer.startsWith("mud")) && !isOnTop(layer) && !layer.contains("square") && !layer.contains("fish");
    }

    private final Map<Integer, int[]> main = new HashMap<>(); // the tiles most of this ground is made of, and how they look

    private void readMain(int[][] tiles) {
        main.clear();
        plain.clear();
        Map<Integer, Integer> count = new HashMap<>();
        int all = 0;
        for (int[] column : tiles) for (int gid : column) if (gid != 0) {
            count.merge(gid, 1, Integer::sum);
            all++;
        }
        for (Map.Entry<Integer, Integer> e : count.entrySet()) if (e.getValue() * 12 >= all && pointsOf(e.getKey()) != 0) main.put(e.getKey(), look(e.getKey()));
    }

    /** 255: covered all over by a ground of the map's terrain sets, 0: an edge of one, -1: they do not know it. */
    private int pointsOf(int gid) {
        int found = -1;
        for (Terrain.Ground g : editor.grounds()) {
            Integer points = g.points().get(gid);
            if (points != null) found = Math.max(found, points == 255 ? 255 : 0);
        }
        return found;
    }

    private TileManager.Tileset tilesetOf(int gid) {
        TileManager.Tileset found = null;
        for (TileManager.Tileset t : gp.tileM.getTilesets()) if (gid >= t.firstGID() && (found == null || t.firstGID() > found.firstGID())) found = t;
        return found;
    }

    /** Ground all over, and not the edge of something. */
    private boolean isPlain(int gid) {
        Boolean known = plain.get(gid);
        if (known != null) return known;
        int points = pointsOf(gid);
        boolean is = points == 255 || main.containsKey(gid);
        if (!is && points < 0) { // another picture of the same
            int[] look = look(gid);
            for (int[] m : main.values()) is |= Math.abs(look[0] - m[0]) <= 1 && Math.abs(look[1] - m[1]) <= 5 && Math.abs(look[2] - m[2]) <= 8 && Math.abs(look[3] - m[3]) <= 8;
        }
        plain.put(gid, is);
        return is;
    }

    /** The black over what one is not to see. */
    private boolean isDark(int gid) {
        return plain.computeIfAbsent(-gid, k -> {
            int[] look = look(gid);
            return look[0] == 0 && look[1] < 24;
        });
    }

    /** Of a tile: how many of its dots one can see through, and how light, red and blue the others are (0 to 255). */
    private int[] look(int gid) {
        tile.Tile t = gp.tileM.getTileByGID(gid);
        if (t == null || t.image == null) return new int[] { 25, 0, 0, 0 };
        int holes = 0, light = 0, red = 0, blue = 0, n = 5;
        for (int i = 0; i < n * n; i++) {
            int p = t.image.getRGB((i % n * 2 + 1) * t.image.getWidth() / (n * 2), (i / n * 2 + 1) * t.image.getHeight() / (n * 2));
            if (p >>> 24 < 200) {
                holes++;
                continue;
            }
            light += ((p >> 16 & 255) + (p >> 8 & 255) + (p & 255)) / 3;
            red += p >> 16 & 255;
            blue += p & 255;
        }
        int solid = Math.max(1, n * n - holes);
        return new int[] { holes, light / solid, red / solid, blue / solid };
    }

    private interface Spot { boolean is(int c, int r); }

    /** For each cell, how many steps it is to the nearest such one, corners counting as one too. */
    private int[][] far(Spot of) {
        int[][] out = new int[w][h];
        List<int[]> next = new ArrayList<>();
        for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) {
            out[c][r] = FAR;
            if (!of.is(c, r)) continue;
            out[c][r] = 0;
            next.add(new int[] { c, r });
        }
        for (int i = 0; i < next.size(); i++) {
            int[] at = next.get(i);
            for (int dc = -1; dc <= 1; dc++) for (int dr = -1; dr <= 1; dr++) {
                int c = at[0] + dc, r = at[1] + dr;
                if (c < 0 || r < 0 || c >= w || r >= h || out[c][r] < FAR) continue;
                out[c][r] = out[at[0]][at[1]] + 1;
                next.add(new int[] { c, r });
            }
        }
        return out;
    }

    /** What stands there already, and the room it needs. */
    private void things() {
        int ts = gp.tileSize;
        for (Entity[] all : new Entity[][] { gp.npc, gp.monster, gp.obj, gp.iTile, { gp.player } }) for (Entity e : all) {
            if (e == null) continue;
            Rect body = bodyOf(e);
            if (e instanceof tile.IT_GrassPatch) {
                mark(free, new Rect(e.worldX + ts / 2 - 4, e.worldY + ts / 2 - 4, 8, 8), 0, false);
                continue;
            }
            if (e instanceof IT_Prop) {
                mark(free, body, 4, false);
                standing.add(e.artBounds());
                continue;
            }
            if (e instanceof tile.IT_BigLeaf || e instanceof tile.IT_Waterfall) mark(seen, e.artBounds(), 0, true); // no lily pads on it
            boolean crate = e instanceof tile.Breakable;
            mark(free, body, 2, false);
            mark(keep, body, crate ? ts / 2 : ts, true);
            if (!crate && e != gp.player) mark(seen, body, 8, true);
        }
        for (MapEditor.Placed p : editor.objects) {
            Rect at = p.isHidden() ? p.bounds() : null;
            if (at == null) continue;
            boolean fight = Things.isArea(p.type);
            mark(keep, at, fight ? 0 : ts * 3 / 2, true);
            if (fight) continue;
            mark(free, at, ts / 2, false);
            mark(seen, at, 8, true);
        }
        Rect start = editor.startSpot();
        if (start != null) mark(keep, start, ts, true);
    }

    private static Rect bodyOf(Entity e) { return new Rect(e.worldX + e.solidArea.x, e.worldY + e.solidArea.y, e.solidArea.width, e.solidArea.height); }

    private void mark(boolean[][] map, Rect at, int room, boolean as) {
        int ts = gp.tileSize;
        int left = Math.floorDiv(at.x - room, ts) - c0, right = Math.floorDiv(at.x + at.width + room - 1, ts) - c0;
        int top = Math.floorDiv(at.y - room, ts) - r0, bottom = Math.floorDiv(at.y + at.height + room - 1, ts) - r0;
        for (int c = Math.max(0, left); c <= Math.min(w - 1, right); c++) for (int r = Math.max(0, top); r <= Math.min(h - 1, bottom); r++) map[c][r] = as;
    }

    // ── Ways ─────────────────────────────────────────────────────────────────

    private static final int STEP = 16, AROUND = 5;
    private boolean[][] walk; // whether the Heir can stand with their corner this many steps from (c0, r0)
    private int bodyW, bodyH;

    private void readWays() {
        int ts = gp.tileSize, cols = w * ts / STEP, rows = h * ts / STEP;
        bodyW = gp.player.solidArea.width;
        bodyH = gp.player.solidArea.height;
        walk = new boolean[cols][rows];
        Rect body = new Rect();
        int maxX = gp.tileM.currentMapCols * ts, maxY = gp.tileM.currentMapRows * ts;
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            body.setBounds(c0 * ts + c * STEP, r0 * ts + r * STEP, bodyW, bodyH);
            walk[c][r] = body.x + bodyW <= maxX && body.y + bodyH <= maxY && !gp.cChecker.hitsWall(body);
        }
        for (Entity[] all : new Entity[][] { gp.obj, gp.iTile }) for (Entity e : all) if (e != null && e.collision) stand(bodyOf(e));
    }

    /** The steps from which one would touch this: first and last column, first and last row. */
    private int[] touching(Rect r) {
        int x = r.x - c0 * gp.tileSize, y = r.y - r0 * gp.tileSize;
        return new int[] { Math.max(0, Math.floorDiv(x - bodyW, STEP) + 1), Math.min(walk.length - 1, Math.floorDiv(x + r.width - 1, STEP)),
            Math.max(0, Math.floorDiv(y - bodyH, STEP) + 1), Math.min(walk[0].length - 1, Math.floorDiv(y + r.height - 1, STEP)) };
    }

    private void stand(Rect solid) {
        int[] t = touching(solid);
        for (int c = t[0]; c <= t[1]; c++) for (int r = t[2]; r <= t[3]; r++) walk[c][r] = false;
    }

    /** Whether everybody can still walk around it, close by: then no way is closed by it. */
    private boolean leavesWays(Rect solid) {
        int[] t = touching(solid);
        if (t[0] > t[1] || t[2] > t[3]) return true;
        int left = Math.max(0, t[0] - AROUND), top = Math.max(0, t[2] - AROUND);
        int cols = Math.min(walk.length - 1, t[1] + AROUND) - left + 1, rows = Math.min(walk[0].length - 1, t[3] + AROUND) - top + 1;
        int[][] before = new int[cols][rows], after = new int[cols][rows];
        parts(before, left, top, null);
        parts(after, left, top, t);
        Map<Integer, Integer> now = new HashMap<>();
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            if (after[c][r] == 0) continue;
            Integer other = now.putIfAbsent(before[c][r], after[c][r]);
            if (other != null && other != after[c][r]) return false; // these two could reach each other
        }
        return true;
    }

    /** Number the parts of a window that hang together, from 1. */
    private void parts(int[][] out, int left, int top, int[] without) {
        int n = 0, rows = out[0].length;
        int[] stack = new int[out.length * rows];
        for (int c = 0; c < out.length; c++) for (int r = 0; r < rows; r++) {
            if (out[c][r] != 0 || !canStand(c + left, r + top, without)) continue;
            int size = 0;
            out[c][r] = ++n;
            stack[size++] = c * rows + r;
            while (size > 0) {
                int at = stack[--size], x = at / rows, y = at % rows;
                for (int d = 0; d < 4; d++) {
                    int a = x + (d == 0 ? 1 : d == 1 ? -1 : 0), b = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (a < 0 || b < 0 || a >= out.length || b >= rows || out[a][b] != 0 || !canStand(a + left, b + top, without)) continue;
                    out[a][b] = n;
                    stack[size++] = a * rows + b;
                }
            }
        }
    }

    private boolean canStand(int c, int r, int[] without) {
        return walk[c][r] && (without == null || c < without[0] || c > without[1] || r < without[2] || r > without[3]);
    }

    // ── Growing ──────────────────────────────────────────────────────────────

    private final List<Rect> standing = new ArrayList<>(); // pictures of the trees and rocks, old and new
    private boolean[][] foot;                              // cells with a new tree or rock
    private int room;

    private void grow() {
        if (clearing && !shore) takeOld();
        standing.clear();
        survey();
        foot = new boolean[w][h];
        room = 0;
        for (interactiveTile t : gp.iTile) if (t == null) room++;
        boolean noPath = path && !shore && fresh == null && pathGround() != null && !lay();
        readWays();
        keepThose();
        String here = own && !shore ? look.home : SecretArt.placeOf(gp);
        if (look == Look.LUSH) {
            plantBig(here);
            overgrow(here, far((c, r) -> foot[c][r]));
            hang();
            climb(here);
        } else {
            if (!shore) {
                plantTrees(here);
                plantRocks(here);
            }
            plantRest(here, far((c, r) -> foot[c][r]));
        }
        grown.sort(Comparator.comparingInt(g -> g.live.worldY + g.live.depthSortYOffset));
        if (grown.isEmpty() && road.isEmpty()) editor.say(isWalledOff() ? "Walls block this ground. Tool 6 shows them in red" : "Nothing can grow here. It needs open ground");
        else if (noPath) editor.say("No room for a path here");
    }

    /** What has grown before and stays takes its room first. */
    private void keepThose() {
        if (fresh == null) return;
        for (int[] t : road.values()) {
            int c = t[0] - c0, r = t[1] - r0;
            if (t[2] == 0 || c < 0 || r < 0 || c >= w || r >= h) continue;
            land[c][r] = ROAD;
            free[c][r] = false;
        }
        if (!road.isEmpty()) toRoad = far((c, r) -> land[c][r] == ROAD);
        int ts = gp.tileSize;
        for (Grown g : kept) {
            grown.add(g);
            mark(free, new Rect(g.live.worldX + ts / 2 - 4, g.live.worldY + ts / 2 - 4, 8, 8), 0, false);
            if (g.live.collision) {
                mark(free, bodyOf(g.live), 0, false);
                stand(bodyOf(g.live));
            }
            if (g.live instanceof IT_Prop) {
                standing.add(g.live.artBounds());
                mark(foot, bodyOf(g.live), 0, true);
            }
        }
    }

    /** Old plants, trees and rocks whose foot is in the box go out of sight. */
    private void takeOld() {
        int ts = gp.tileSize;
        Set<Entity> gone = new HashSet<>();
        for (MapEditor.Placed p : editor.objects) {
            if (p.live == null || !Set.of("IT_GrassPatch", "IT_Grass", "IT_Prop").contains(p.type) && !(look == Look.LUSH && "IT_Vine".equals(p.type)) || "Statue".equals(p.value)) continue;
            if (old.contains(p) || !isIn(Math.floorDiv(p.live.worldX + ts / 2, ts), Math.floorDiv(p.live.worldY + ts / 2, ts))) continue;
            old.add(p);
            gone.add(p.live);
        }
        for (int i = 0; i < gp.iTile.length; i++) if (gone.contains(gp.iTile[i])) gp.iTile[i] = null;
    }

    /** Always the same number 0..1 for the same spot, version and purpose. */
    private float roll(int c, int r, int what) {
        long x = version ^ (c * 0x9E3779B97F4A7C15L) ^ (r * 0xC2B2AE3D27D4EB4FL) ^ (what * 0x165667B19E3779F9L);
        x = (x ^ x >>> 30) * 0xBF58476D1CE4E5B9L;
        x = (x ^ x >>> 27) * 0x94D049BB133111EBL;
        return ((x ^ x >>> 31) >>> 40) / (float) (1 << 24);
    }

    /** Soft hills 0..1 over the map, this many tiles wide. */
    private float hills(int c, int r, float wide, int what) {
        float x = c / wide, y = r / wide;
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        float u = soft(x - i), v = soft(y - j);
        float top = roll(i, j, what) * (1 - u) + roll(i + 1, j, what) * u, low = roll(i, j + 1, what) * (1 - u) + roll(i + 1, j + 1, what) * u;
        return top * (1 - v) + low * v;
    }

    private static float soft(float v) { return v * v * (3 - 2 * v); }
    private static float rise(float v, float from, float to) { return soft(Math.max(0, Math.min(1, (v - from) / (to - from)))); }

    /** How many of everything: 1 at the middle setting, a fifth at the lowest, nearly three at the highest. */
    private float dense() {
        int t = thickness - 1;
        return 0.2f + 0.14f * t + 0.015f * t * t;
    }

    // Trees

    private static List<String> treesOf(String place) {
        return switch (place) {
            case "woods" -> List.of("Pin", "default");
            case "cave" -> List.of("Glow", "Glow2");
            case "lush" -> IT_Prop.grownIn(place, "tree", "mushroom", "pillar");
            case "lake" -> List.of("default", "Pin");
            default -> List.of("default", "Yellow", "default", "Fruit");
        };
    }

    /** The free cells of the box in the order of the dice, so that no side is served first. */
    private List<int[]> shuffled(int what) {
        List<int[]> cells = new ArrayList<>();
        for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) if (inBox(c, r) && free[c][r]) cells.add(new int[] { c, r });
        cells.sort(Comparator.comparingDouble(a -> roll(a[0] + c0, a[1] + r0, what)));
        return cells;
    }

    private void plantTrees(String here) {
        int many = trees.get(look);
        if (many == 0) return;
        float from = new float[] { 0, 0.66f, 0.52f, 0.34f }[many] - (thickness - 5) * 0.02f;
        List<String> kinds = treesOf(here);
        for (int[] at : shuffled(1)) {
            int c = at[0], r = at[1], mc = c + c0, mr = r + r0;
            float group = hills(mc, mr, 7.5f, 2) * 0.8f + hills(mc, mr, 3f, 3) * 0.2f;
            if (group < from && roll(mc, mr, 4) > 0.012f * many) continue; // now and then one by itself
            if (toRoad[c][r] < 2 || toWater[c][r] < 2) continue;
            float which = roll(mc, mr, 6) < 0.2f ? roll(mc, mr, 7) : hills(mc, mr, 9f, 5) * 2.2f % 1f;
            put(kinds.get(Math.min(kinds.size() - 1, (int) (which * kinds.size()))), c, r, 0.88f, 2.2f - 0.06f * thickness, 3);
        }
    }

    private void plantRocks(String here) {
        int many = rocks.get(look);
        List<String> kinds = IT_Prop.rocksOf(here);
        if (many == 0 || kinds.isEmpty()) return;
        for (int[] at : shuffled(11)) {
            int c = at[0], r = at[1], mc = c + c0, mr = r + r0;
            float chance = 0.004f * many * many * (0.4f + rise(hills(mc, mr, 6f, 12), 0.4f, 0.8f) * 2f) * (toWall[c][r] <= 2 ? 2.5f : 1f);
            if (roll(mc, mr, 13) > chance * (0.6f + dense() * 0.4f) || toRoad[c][r] < 2) continue;
            put(kinds.get(Math.min(kinds.size() - 1, (int) (roll(mc, mr, 14) * kinds.size()))), c, r, 1f, 1.4f, 1);
        }
    }

    /**
     * A tree or a rock, if there is room for its foot, its picture hides nothing of worth and all can still get around it.
     *
     * @param wide   how far apart two of them are at least, as a part of their width
     * @param deep   or so many tiles one behind the other
     * @param covers how much of the picture may lie over roads and walls, in tenths
     */
    private boolean put(String kind, int c, int r, float wide, float deep, int covers) { return put(kind, c, r, wide, deep, covers, false); }

    /** @param walls whether its picture may lie over walls as much as it wants */
    private boolean put(String kind, int c, int r, float wide, float deep, int covers, boolean walls) {
        int ts = gp.tileSize, x = (c + c0) * ts, y = (r + r0) * ts;
        if (grown.size() >= room) return false;
        Rect solid = IT_Prop.footOf(gp, kind);
        solid.x += x;
        solid.y += y;
        int left = Math.floorDiv(solid.x, ts) - c0, right = Math.floorDiv(solid.x + solid.width - 1, ts) - c0;
        int top = Math.floorDiv(solid.y, ts) - r0, bottom = Math.floorDiv(solid.y + solid.height - 1, ts) - r0;
        if (left < 0 || top < 0 || right >= w || bottom >= h) return false;
        for (int a = left; a <= right; a++) for (int b = top; b <= bottom; b++) if (!free[a][b] || keep[a][b] || !inBox(a, b)) return false;
        if (gp.cChecker.hitsWall(solid)) return false;
        Rect art = IT_Prop.artOf(gp, kind, x, y);
        for (Rect s : standing) {
            int dx = Math.abs(s.x + s.width / 2 - art.x - art.width / 2), dy = Math.abs(s.y + s.height - art.y - art.height);
            if (dx < (s.width + art.width) / 2 * wide && dy < deep * ts) return false;
        }
        int bad = 0, all = 0;
        for (int a = Math.floorDiv(art.x, ts) - c0; a <= Math.floorDiv(art.x + art.width - 1, ts) - c0; a++) {
            for (int b = Math.floorDiv(art.y, ts) - r0; b <= Math.floorDiv(art.y + art.height - 1, ts) - r0; b++) {
                all++;
                if (a < 0 || b < 0 || a >= w || b >= h) continue;
                if (seen[a][b]) return false;
                if (land[a][b] == ROAD || land[a][b] == TAKEN && !walls) bad++;
            }
        }
        if (bad * 10 > all * covers || !leavesWays(solid)) return false;
        boolean tree = "default".equals(kind);
        EditorPanel.Item item = new EditorPanel.Item(tree ? "Tree" : kind, "IT_Prop", tree ? null : "variant", kind, false);
        Entity live = editor.build("InteractiveTiles", editor.blockAt(item, x, y, false));
        if (live == null) return false;
        stand(solid);
        standing.add(art);
        grown.add(new Grown(item, x, y, false, live));
        for (int a = left; a <= right; a++) for (int b = top; b <= bottom; b++) {
            free[a][b] = false;
            foot[a][b] = true;
        }
        return true;
    }

    // A cave that nature has taken over completely

    /** Trees, giant mushrooms, wood and rocks: most of them by the walls, so that the middle stays open. */
    private void plantBig(String here) {
        List<String> high = treesOf(here), low = IT_Prop.grownIn(here, "rock", "wood", "ruin");
        int manyHigh = trees.get(look), manyLow = rocks.get(look);
        String last = "";
        for (int[] at : shuffled(1)) {
            int c = at[0], r = at[1], mc = c + c0, mr = r + r0, wall = toWall[c][r];
            if (toRoad[c][r] < 2) continue;
            float group = 0.4f + 1.3f * rise(hills(mc, mr, 6f, 2), 0.35f, 0.75f), much = 0.6f + 0.4f * dense();
            float tree = high.isEmpty() ? 0 : manyHigh * (wall <= 2 ? 0.11f : wall <= 4 ? 0.055f : 0.022f) * group * much;
            float rock = low.isEmpty() ? 0 : manyLow * (wall <= 2 ? 0.055f : 0.022f) * much;
            float dice = roll(mc, mr, 4);
            if (dice >= tree + rock) continue;
            List<String> kinds = dice < tree ? high : low;
            String kind = kinds.get((int) (roll(mc, mr, 7) * kinds.size()));
            if (kind.equals(last)) kind = kinds.get((int) (roll(mc, mr, 8) * kinds.size()));
            if (put(kind, c, r, dice < tree ? 0.62f : 0.8f, dice < tree ? 1.7f : 1.2f, 3, true)) last = kind;
        }
    }

    /** How high a plant is, in art pixels. */
    private static int highOf(Kind k) {
        gfx.Sprite s = Plants.icon(k.id());
        return s == null ? 16 : s.getHeight() / 2;
    }

    /** Hardly anything stays bare: carpets by the ways, ferns behind them, the highest at walls, trees and water. */
    private void overgrow(String here, int[][] toFoot) {
        List<Kind> low = new ArrayList<>(), middle = new ArrayList<>(), high = new ArrayList<>(), glow = new ArrayList<>(), reeds = new ArrayList<>(), pads = new ArrayList<>();
        String place = Plants.all().values().stream().anyMatch(k -> k.growsIn(here)) && here.equals(look.home) ? here : look.home;
        for (Kind k : Plants.all().values()) {
            if (!k.growsIn(place) || NOT_HERE.contains(k.id())) continue;
            int tall = highOf(k);
            if (k.nature() == Plants.Nature.LILY) pads.add(k);
            else if (k.id().contains("reed")) reeds.add(k);
            else if (k.nature() == Plants.Nature.GLOW) glow.add(k);
            else if (k.blocks()) high.add(k);
            else if (k.nature() != Plants.Nature.LEAVES) (tall <= 20 ? low : middle).add(k);
        }
        if (low.isEmpty()) low = middle;
        if (low.isEmpty()) return;
        float dense = dense(), full = 1f - (float) Math.exp(-2.3f * dense);
        boolean[][] broad = new boolean[w][h];                     // where a wide one stands
        List<Wanted> wanted = new ArrayList<>();
        for (int[] at : shuffled(20)) {
            int c = at[0], r = at[1], mc = c + c0, mr = r + r0, road = toRoad[c][r], beside = Math.min(toFoot[c][r], Math.min(toWall[c][r], toWater[c][r]));
            if (roll(mc, mr, 21) > (road <= 1 ? full * 0.8f : full)) continue;
            if (toWater[c][r] <= 2 && !reeds.isEmpty() && roll(mc, mr, 26) < 0.5f * rise(hills(mc, mr, 3.5f, 25), 0.2f, 0.6f)) {
                wanted.add(new Wanted(reeds.get((int) (roll(mc, mr, 27) * reeds.size())), c, r));
                continue;
            }
            float dice = roll(mc, mr, 56), up = road <= 1 ? 0 : beside <= 1 ? 0.32f : beside == 2 ? 0.2f : 0.07f, mid = road <= 1 ? 0 : road == 2 ? 0.2f : beside <= 1 ? 0.66f : beside == 2 ? 0.52f : 0.32f;
            Kind k = null;
            if (!glow.isEmpty() && road > 1 && roll(mc, mr, 57) < 0.16f * rise(hills(mc, mr, 4f, 55), 0.35f, 0.7f)) k = ofPatch(glow, mc, mr, 5f, 58);
            else if (dice < up && !high.isEmpty() && !keep[c][r]) k = ofPatch(high, mc, mr, 5f, 22);
            else if (dice < up + mid && !middle.isEmpty()) k = ofPatch(middle, mc, mr, 4f, 30);
            if (k != null && highOf(k) > 26) {                     // two wide ones side by side would only be a heap
                for (int a = Math.max(0, c - 1); a <= Math.min(w - 1, c + 1) && k != null; a++) if (broad[a][r]) k = null;
                if (k != null) broad[c][r] = true;
            }
            Kind small = ofPatch(low, mc, mr, 3f, 62);
            wanted.add(new Wanted(k == null ? small : k, c, r, k != null && k.blocks() ? middle.isEmpty() ? small : ofPatch(middle, mc, mr, 4f, 30) : null));
        }
        floatPads(pads, wanted);
        thinOut(wanted);
    }

    /** Lily pads on open water. */
    private void floatPads(List<Kind> pads, List<Wanted> wanted) {
        float dense = dense();
        if (!pads.isEmpty()) for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) {
            if (!inBox(c, r) || land[c][r] != WATER || seen[c][r] || r > 0 && seen[c][r - 1] || gp.tileM.currentMapCols <= c + c0) continue;
            int mc = c + c0, mr = r + r0;
            Kind k = ofPatch(pads, mc, mr, 3f, 64);
            boolean wide = true;                                    // the shore is far enough for two leaves
            for (int[] d : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) wide &= c + d[0] >= 0 && r + d[1] >= 0 && c + d[0] < w && r + d[1] < h && land[c + d[0]][r + d[1]] == WATER;
            if (roll(mc, mr, 28) < (0.1f + 0.65f * rise(hills(mc, mr, 3f, 29), 0.3f, 0.65f)) * dense && (wide || Plants.icon(k.id()) != null && Plants.icon(k.id()).getWidth() <= 36)) wanted.add(new Wanted(k, c, r));
        }
    }

    private void thinOut(List<Wanted> wanted) {
        int left = Math.max(0, room - grown.size());
        if (wanted.size() > left) { // they are in the order of the dice, so it gets thinner everywhere
            editor.say("A map holds " + gp.iTile.length + " at most, so this is thinner");
            wanted = wanted.subList(0, left);
        }
        for (Wanted p : wanted) if (!sow(p.kind, p.c, p.r) && p.instead != null) sow(p.instead, p.c, p.r);
    }

    /** Vines, roots and moss from the roof, over the ground by the walls and the trees. */
    private void hang() {
        int ts = gp.tileSize;
        List<int[]> there = new ArrayList<>();
        for (interactiveTile t : gp.iTile) if (t instanceof tile.IT_Vine) there.add(new int[] { t.worldX / ts, (t.worldY + t.solidArea.height) / ts });
        for (int[] at : shuffled(90)) {
            if (grown.size() >= room) return;
            int c = at[0], r = at[1], mc = c + c0, mr = r + r0, wall = toWall[c][r];
            if (toRoad[c][r] < 1 || roll(mc, mr, 91) > 0.4f * dense()) continue;
            float which = roll(mc, mr, 92);
            String look = which < 0.36f ? "vine" : which < 0.58f ? "roots" : which < 0.82f ? "moss" : which < 0.91f ? "spike" : "blossom";
            int len = look.equals("spike") ? 1 + (int) (roll(mc, mr, 93) * 2) : look.equals("blossom") ? 2 + (int) (roll(mc, mr, 93) * 2) : 2 + (int) (roll(mc, mr, 93) * 4);
            len = Math.min(len, mr - 1);
            if (len < 1) continue;
            boolean lost = r - len < 0 || rock[c][r - len]; // its upper end is before the dark above the wall
            boolean road = r - len >= 0 && toRoad[c][r - len] < 1;
            if (roll(mc, mr, 97) > (lost ? 0.8f : road ? 0f : wall <= 2 ? 0.16f : 0.07f)) continue;
            boolean ok = true;
            for (int[] v : there) ok &= Math.abs(v[0] - mc) >= 3 || Math.abs(v[1] - mr) >= 4;
            for (int a = c - 1; a <= c + 1 && ok; a++) for (int b = r - len; b <= r; b++) if (a >= 0 && b >= 0 && a < w && b < h && seen[a][b]) ok = false;
            if (!ok) continue;
            boolean berries = look.equals("vine") && roll(mc, mr, 94) < 0.45f;
            String[][] more = { { "length", "int", String.valueOf(len) }, { "look", null, look.equals("vine") ? null : look }, { "berries", "bool", berries ? "true" : null } };
            EditorPanel.Item item = new EditorPanel.Item("Hanging vine", "IT_Vine", null, "", false);
            Entity live = editor.build("InteractiveTiles", with(editor.blockAt(item, mc * ts, (mr - len) * ts, false), more));
            if (live == null) continue;
            there.add(new int[] { mc, mr });
            grown.add(new Grown(item, mc * ts, (mr - len) * ts, false, live, more));
        }
    }

    /** Ivy, roots and springs on the walls one sees the face of. */
    private void climb(String here) {
        List<String> kinds = IT_Prop.grownIn(here, "wall");
        if (kinds.isEmpty()) return;
        int ts = gp.tileSize;
        List<int[]> there = new ArrayList<>();
        for (int c = 1; c < w - 1; c++) for (int r = 3; r < h - 1; r++) {
            if (!inBox(c, r + 1) || !isFace(c - 1, r) || !isFace(c, r) || !isFace(c + 1, r)) continue;
            int mc = c + c0, mr = r + r0;
            if (roll(mc, mr, 95) > 0.30f * dense() || seen[c][r + 1] || seen[c][r] || grown.size() >= room) continue;
            boolean ok = true;
            for (int[] v : there) ok &= Math.abs(v[0] - c) >= 4 || Math.abs(v[1] - r) >= 3;
            if (!ok) continue;
            String kind = kinds.get((int) (roll(mc, mr, 96) * kinds.size()));
            EditorPanel.Item item = new EditorPanel.Item(kind, "IT_Prop", "variant", kind, false);
            Entity live = editor.build("InteractiveTiles", editor.blockAt(item, mc * ts, mr * ts, false));
            if (live == null) continue;
            there.add(new int[] { c, r });
            grown.add(new Grown(item, mc * ts, mr * ts, false, live));
        }
    }

    /** The lowest part of a wall, with ground in front of it and two more rows of rock above. */
    private boolean isFace(int c, int r) {
        return toWall[c][r] == 0 && toWall[c][r - 1] == 0 && toWall[c][r - 2] == 0 && toWall[c][r + 1] > 0 && land[c][r] == TAKEN && land[c][r + 1] != WATER;
    }

    // Plants

    private static final int SOFT = 0, TALL = 1, FLOWER = 2, BUSH = 3, ODD = 4;
    private static final Set<String> NOT_HERE = Set.of("default", "blades", "reeds", "reed_grass"); // the old ones, and those only by the water

    /** The plants of one sort for this place; where it has none, those the look is known for. */
    private List<Kind> sort(int sort, String here) {
        List<Kind> out = new ArrayList<>();
        for (String place : new String[] { here, look.home }) {
            for (Kind k : Plants.all().values()) if (k.growsIn(place) && sortOf(k) == sort && !NOT_HERE.contains(k.id())) out.add(k);
            if (!out.isEmpty()) break;
        }
        return out;
    }

    private static int sortOf(Kind k) {
        return switch (k.nature()) {
            case SOFT -> SOFT;
            case TALL -> TALL;
            case FLOWER -> FLOWER;
            case BUSH -> BUSH;
            case GLOW, MUSHROOM, PUFF, SEEDS -> ODD;
            case LEAVES, LILY -> -1;
        };
    }

    private static Kind pick(List<Kind> kinds, float at) { return kinds.get(Math.min(kinds.size() - 1, (int) (at * kinds.size()))); }

    /** One for a whole patch, sometimes another. */
    private Kind ofPatch(List<Kind> kinds, int mc, int mr, float wide, int what) {
        return pick(kinds, roll(mc, mr, what + 1) < 0.12f ? roll(mc, mr, what + 2) : hills(mc, mr, wide, what) * 2.7f % 1f);
    }

    /** Flowers of one colour stand around the middle of their patch: how thick they are here, and which. */
    private float[] flowersAt(int mc, int mr, int patch, float share) {
        float best = 0, which = 0;
        int i = Math.floorDiv(mc, patch), j = Math.floorDiv(mr, patch);
        for (int a = i - 1; a <= i + 1; a++) for (int b = j - 1; b <= j + 1; b++) {
            if (roll(a, b, 40) > share) continue;
            float x = (a + 0.2f + 0.6f * roll(a, b, 41)) * patch, y = (b + 0.2f + 0.6f * roll(a, b, 42)) * patch;
            float size = patch * (0.32f + 0.3f * roll(a, b, 43));
            float in = 1.25f - (float) Math.hypot(mc - x, (mr - y) * 1.25f) / size - 0.35f * hills(mc, mr, 2.2f, 44);
            if (in <= best) continue;
            best = in;
            which = roll(a, b, 45);
        }
        return new float[] { Math.min(1, best * 1.6f), which };
    }

    /** @param instead what grows there if a big one would close a way */
    private record Wanted(Kind kind, int c, int r, Kind instead) {
        Wanted(Kind kind, int c, int r) { this(kind, c, r, null); }
    }

    private void plantRest(String here, int[][] toFoot) {
        List<Kind> soft = sort(SOFT, here), tall = sort(TALL, here), flowers = sort(FLOWER, here), bushes = sort(BUSH, here), odd = sort(ODD, here);
        List<Kind> reeds = new ArrayList<>();
        for (String id : new String[] { "reeds", "reed_grass" }) if (Plants.all().containsKey(id)) reeds.add(Plants.all().get(id));
        boolean cave = look == Look.CAVE, field = look == Look.FLOWERS, forest = look == Look.FOREST, shore = look == Look.SHORE;
        float dense = dense();
        List<Wanted> wanted = new ArrayList<>();
        for (int[] at : shuffled(20)) {
            int c = at[0], r = at[1], mc = c + c0, mr = r + r0;
            int nearRoad = toRoad[c][r], nearWater = toWater[c][r], beside = Math.min(toFoot[c][r], toWall[c][r]);
            // Thinner by the road, thicker by trees and walls.
            float thin = nearRoad <= 1 ? 0.3f : nearRoad == 2 ? 0.7f : 1f, cozy = beside <= 1 ? 1.9f : beside == 2 ? 1.35f : 0.8f;
            float bush = (forest ? 0.05f : cave || field ? 0f : 0.022f) * dense * (beside <= 2 ? 2f : 0.35f) * (nearRoad <= 1 ? 0 : 1);
            if (!bushes.isEmpty() && !keep[c][r] && roll(mc, mr, 21) < bush) {
                wanted.add(new Wanted(ofPatch(bushes, mc, mr, 8f, 22), c, r));
                continue;
            }
            if (shore && nearWater <= 3 && !reeds.isEmpty()) { // the edge of the water is a cell of its own
                float p = (nearWater <= 2 ? 0.55f : 0.25f) * dense * rise(hills(mc, mr, 3.5f, 25), 0.25f, 0.6f) * thin;
                if (roll(mc, mr, 26) < p) {
                    wanted.add(new Wanted(reeds.get(roll(mc, mr, 27) < 0.65f ? 0 : reeds.size() - 1), c, r));
                    continue;
                }
            }
            float high = tall.isEmpty() || cave ? 0 : hills(mc, mr, 5f, 30) * 0.75f + hills(mc, mr, 2.5f, 31) * 0.25f, line = field ? 0.86f : forest ? 0.7f : 0.76f;
            if (high > line - (thickness - 5) * 0.025f && nearRoad > 1 && !keep[c][r]) {
                wanted.add(new Wanted(pick(tall, roll(0, 0, 32)), c, r));
                continue;
            }
            if (!flowers.isEmpty() && !cave) {
                float[] f = flowersAt(mc, mr, field ? 8 : 9, field ? 0.95f : forest ? 0.2f : shore ? 0.4f : 0.5f);
                if (roll(mc, mr, 50) < f[0] * (field ? 0.62f : 0.42f) * Math.min(1.5f, 0.35f + 0.65f * dense) * thin) {
                    wanted.add(new Wanted(pick(flowers, f[1]), c, r));
                    continue;
                }
            }
            float special = (cave ? 0.14f : forest ? 0.05f : 0.02f) * dense * (cave || forest ? cozy : 1f) * thin * rise(hills(mc, mr, 4f, 55), 0.35f, 0.65f);
            if (!odd.isEmpty() && roll(mc, mr, 56) < special) {
                wanted.add(new Wanted(ofPatch(odd, mc, mr, 5f, 57), c, r));
                continue;
            }
            float grass = (cave ? 0.09f : field ? 0.13f : forest ? 0.2f : 0.22f) * dense * cozy * thin * (0.25f + 1.5f * rise(hills(mc, mr, 4.5f, 60), 0.2f, 0.8f));
            if (!soft.isEmpty() && roll(mc, mr, 61) < Math.min(0.85f, grass)) wanted.add(new Wanted(ofPatch(soft, mc, mr, 6f, 62), c, r));
        }
        if (shore || only != null && look == Look.SHORE || look == Look.SHORE && own) {
            List<Kind> pads = new ArrayList<>(Plants.all().values());
            pads.removeIf(k -> k.nature() != Plants.Nature.LILY);
            String place = pads.stream().anyMatch(k -> k.growsIn(here)) ? here : look.home;
            pads.removeIf(k -> !k.growsIn(place));
            floatPads(pads, wanted);
        }
        thinOut(wanted);
    }

    private boolean sow(Kind k, int c, int r) {
        int ts = gp.tileSize, x = (c + c0) * ts, y = (r + r0) * ts;
        boolean loose = k.nature() != Plants.Nature.TALL && k.nature() != Plants.Nature.LILY;
        if (loose) { // off the grid by whole art pixels, but not half on a road or over the water
            int dot = 4, reach = ts * 5 / 16 / dot;
            int toX = Math.max(0, x + Math.round((roll(c + c0, r + r0, 70) * 2 - 1) * reach) * dot);
            int toY = Math.max(0, y + Math.round((roll(c + c0, r + r0, 71) * 2 - 1) * reach) * dot);
            if (onOpenGround(new Rect(toX + 8, toY + ts / 2, ts - 16, ts / 2 - 6), false)) {
                x = toX;
                y = toY;
            }
        }
        EditorPanel.Item item = new EditorPanel.Item(k.name(), "IT_GrassPatch", "variant", k.id(), loose);
        Entity live = editor.build("InteractiveTiles", editor.blockAt(item, x, y, loose));
        if (live == null) return false;
        if (k.blocks()) {
            Rect solid = bodyOf(live);
            if (gp.cChecker.hitsWall(solid) || !onOpenGround(solid, true) || !leavesWays(solid)) return false;
            Rect around = new Rect(solid.x - 8, solid.y - 8, solid.width + 16, solid.height + 16);
            for (Grown g : grown) if (g.live.collision && bodyOf(g.live).intersects(around)) return false;
            stand(solid);
        }
        grown.add(new Grown(item, x, y, loose, live));
        return true;
    }

    private boolean onOpenGround(Rect at, boolean solid) {
        int ts = gp.tileSize;
        for (int a = Math.floorDiv(at.x, ts) - c0; a <= Math.floorDiv(at.x + at.width - 1, ts) - c0; a++) {
            for (int b = Math.floorDiv(at.y, ts) - r0; b <= Math.floorDiv(at.y + at.height - 1, ts) - r0; b++) {
                if (a < 0 || b < 0 || a >= w || b >= h || land[a][b] != OPEN || solid && keep[a][b]) return false;
            }
        }
        return true;
    }

    // ── The path ─────────────────────────────────────────────────────────────

    /** A small path from one side of the box to the other; it uses roads that are there. False if there is no room. */
    private boolean lay() {
        boolean wide = box.width >= box.height;
        return lay(wide) || lay(!wide);
    }

    private boolean lay(boolean across) {
        int left = box.x - c0, top = box.y - r0, right = left + box.width - 1, bottom = top + box.height - 1;
        int side = across ? box.height : box.width;
        // The cheapest way from any cell of one side to any of the other; hills make it wind.
        float[][] cost = new float[w][h];
        int[][] from = new int[w][h];
        for (float[] line : cost) Arrays.fill(line, Float.MAX_VALUE);
        PriorityQueue<float[]> next = new PriorityQueue<>((a, b) -> Float.compare(a[0], b[0]));
        float want = 0.25f + 0.5f * roll(0, 0, 80);
        for (int i = 0; i < side; i++) {
            int c = across ? left : left + i, r = across ? top + i : top;
            if (!inBox(c, r) || !wideEnough(c, r)) continue;
            cost[c][r] = 20 + 12 * Math.abs(i / (float) side - want) - (land[c][r] == ROAD ? 20 : 0);
            from[c][r] = -1;
            next.add(new float[] { cost[c][r], c, r });
        }
        int end = -1;
        while (!next.isEmpty() && end < 0) {
            float[] at = next.poll();
            int c = (int) at[1], r = (int) at[2];
            if (at[0] > cost[c][r]) continue;
            if (across ? c == right : r == bottom) end = c * h + r;
            for (int d = 0; d < 4; d++) {
                int a = c + (d == 0 ? 1 : d == 1 ? -1 : 0), b = r + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (a < left || b < top || a > right || b > bottom || !inBox(a, b) || !wideEnough(a, b)) continue;
                float hill = hills(a + c0, b + r0, 4.5f, 81), price = cost[c][r] + (land[a][b] == ROAD ? 0.4f : 1f + 9f * hill * hill);
                if (price >= cost[a][b]) continue;
                cost[a][b] = price;
                from[a][b] = c * h + r;
                next.add(new float[] { price, a, b });
            }
        }
        if (end < 0) return false;
        Set<Long> cells = new HashSet<>();
        List<int[]> way = new ArrayList<>();
        for (int at = end; at >= 0; at = from[at / h][at % h]) {
            for (int[] d : new int[][] { {0, 0}, {1, 0}, {0, 1}, {1, 1} }) { // two tiles wide
                int a = at / h + d[0], b = at % h + d[1];
                if (a < w && b < h && inBox(a, b) && land[a][b] == OPEN && cells.add((long) a << 32 | b)) way.add(new int[] { a + c0, b + r0 });
            }
        }
        int[][] tiles = gp.tileM.mapLayers.get(roadLayer);
        Terrain.paint(pathGround(), editor.grounds(), new Terrain.Grid() {
            @Override public int get(int col, int row) {
                int c = col - c0, r = row - r0;
                if (c < 0 || r < 0 || c >= w || r >= h || land[c][r] != OPEN && land[c][r] != ROAD) return -1;
                int[] now = road.get((long) col << 32 | row);
                return now != null ? now[2] : tiles[col][row];
            }
            @Override public void set(int col, int row, int gid) { road.put((long) col << 32 | row, new int[] { col, row, gid }); }
        }, way, true, new Random(version));
        road.values().removeIf(t -> tiles[t[0]][t[1]] == t[2]);
        for (int[] t : road.values()) {
            if (t[2] == 0) continue;
            land[t[0] - c0][t[1] - r0] = ROAD;
            free[t[0] - c0][t[1] - r0] = false;
        }
        toRoad = far((c, r) -> land[c][r] == ROAD);
        return true;
    }

    /** Room for the path and its edges, and nothing standing there. */
    private boolean wideEnough(int c, int r) {
        for (int a = c - 1; a <= c + 2; a++) for (int b = r - 1; b <= r + 2; b++) {
            if (a < 0 || b < 0 || a >= w || b >= h) continue;
            if (land[a][b] != OPEN && land[a][b] != ROAD) return false;
            if (a >= c && b >= r && a <= c + 1 && b <= r + 1 && !free[a][b] && land[a][b] != ROAD) return false;
        }
        return true;
    }
}
