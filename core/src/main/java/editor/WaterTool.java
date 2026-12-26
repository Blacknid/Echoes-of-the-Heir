package editor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.IntPolygon;
import gfx.geom.Rect;
import gfx.geom.Shape;
import main.GamePanel;
import tile.TileManager;
import ui.PixelUi;

/**
 * The water tool: ponds and rivers with their shore, drawn like a path. It opens the ground, lays water below, finds the shore,
 * and makes the areas to swim in or the walls; glints and plants if one wants. All water of the map is read from its tiles, so
 * it also goes on with what was painted by hand. The areas and walls it made have names of their own; no others are touched.
 * A click chooses a lake, which is all water that hangs together: the settings change it then.
 */
final class WaterTool extends PathTool {

    static final String SWIM = "water swim", BLOCK = "water block", ZONE = "WaterZone";
    private static final String GLINTS = "Water_glints";
    private static final int FULL = 255, PLANTS_REACH = 3;
    /** The upper left, upper right, lower left and lower right corner of a tile, as points of {@link Terrain}. */
    private static final int[] QUARTERS = { 7, 1, 5, 3 };

    /** Where the glints are on their sheet, in tiles: column, row, columns, rows. */
    private static final int[][] SHAPES = { { 0, 1, 16, 3 }, { 19, 1, 10, 3 }, { 32, 2, 4, 1 }, { 25, 4, 7, 3 }, { 1, 5, 13, 3 }, { 16, 5, 8, 2 },
        { 33, 6, 2, 1 }, { 17, 8, 8, 2 }, { 27, 8, 5, 2 }, { 1, 9, 13, 2 } };
    private static final String[] MANY = { "None", "Few", "Some", "Many" };
    private static final float[] COVERED = { 0f, 0.08f, 0.18f, 0.36f }; // part of the open water

    private static final String[] FLOWS = { "None", "Left", "Right", "Up", "Down" };
    /** What a quarter of a tile is to who walks in: 0 nothing of ours, BLOCKED, or 1 + (1 if firm) + 2 * the number in FLOWS. */
    private static final byte BLOCKED = 20;

    private boolean swim = true, plants = false, firm = false;
    private int glints = 2, flow = 0;

    private long chosen = -1;                                    // a cell of the chosen lake, or -1
    private boolean waits;                                       // the button is down on a lake: perhaps only a click
    private int downX, downY;

    // This map
    private List<Terrain.Ground> shores = List.of();
    private final Map<Integer, Integer> wet = new HashMap<>();   // of every shore tile: the points under water
    private final Set<Integer> dry = new HashSet<>();            // tiles of the shore sheets that are land all over
    private final List<Integer> flat = new ArrayList<>(), base = new ArrayList<>(), solid = new ArrayList<>(); // layers
    private int water = -1, coast, main, full;
    private boolean everywhere;                                  // water lies below the land too
    private TileManager.Tileset glintSheet;
    private final List<Shape> byHand = new ArrayList<>();        // areas to swim in that somebody else made

    private final Set<Long> touched = new LinkedHashSet<>();     // cells of the step that is being made
    private boolean stopped;                                     // something solid was in the way
    private Set<Long> toPlant = Set.of();

    WaterTool(GamePanel gp, MapEditor editor) { super(gp, editor); }

    // ── The map ──────────────────────────────────────────────────────────────

    void begin(Element map) {
        letGo();
        lakeKey = kindsKey = "";
        earthKnown = false;
        touched.clear();
        wet.clear();
        dry.clear();
        flat.clear();
        base.clear();
        solid.clear();
        byHand.clear();
        shores = List.of();
        water = -1;
        TileManager tm = gp.tileM;
        for (int l = 0; l < tm.layerNames.size(); l++) {
            String name = tm.layerNames.get(l).toLowerCase(), bucket = l < tm.layerRenderBucket.size() ? tm.layerRenderBucket.get(l) : null;
            boolean high = "foreground".equals(bucket) || "depth".equals(bucket) || tm.layerForeground.get(l) || tm.layerDepthSort.get(l);
            if (name.startsWith("water")) {
                if (water < 0 && !isGlints(name) && !name.contains("ground")) water = l;
            } else if (isSolid(name)) solid.add(l);
            else if (!high && isFlat(name)) {
                flat.add(l);
                if (Nature.isBase(name)) base.add(l);
            }
        }
        if (water < 0 || base.isEmpty()) return;
        glintSheet = null;
        for (TileManager.Tileset t : tm.getTilesets()) if (TileManager.isGlintSheet(t)) glintSheet = t;
        full = most(water);
        if (full == 0 && glintSheet != null) full = glintSheet.firstGID() + (glintSheet.source().toLowerCase().contains("lake") ? 0 : TileManager.GLINT_COLUMNS - 1);
        if (full == 0) return;
        shores = Terrain.shores(map, full, dry);
        for (Terrain.Ground g : shores) g.points().forEach((gid, points) -> { if (gid != full) wet.put(gid, points); });

        main = base.get(0);
        coast = -1;
        int mostGround = -1, mostShore = 0;
        for (int l : flat) {
            int ground = 0, shore = 0;
            for (int[] column : tm.mapLayers.get(l)) for (int gid : column) {
                if (wet.containsKey(gid)) shore++; else if (gid != 0) ground++;
            }
            if (base.contains(l) && ground > mostGround) {
                mostGround = ground;
                main = l;
            }
            if (shore > mostShore) {
                mostShore = shore;
                coast = l;
            }
        }
        if (coast < 0) for (int l : flat) if (tm.layerNames.get(l).toLowerCase().contains("coast")) coast = l;
        if (coast < 0) coast = main;
        int land = 0, both = 0;
        for (int c = 0; c < tm.currentMapCols; c++) for (int r = 0; r < tm.currentMapRows; r++) {
            if (tm.mapLayers.get(main)[c][r] == 0) continue;
            land++;
            if (tm.mapLayers.get(water)[c][r] != 0) both++;
        }
        everywhere = both * 2 > land;
        NodeList things = map.getElementsByTagName("object");
        for (int i = 0; i < things.getLength(); i++) {
            Element o = (Element) things.item(i);
            if (!ZONE.equals(o.getAttribute("type")) && !ZONE.equals(o.getAttribute("class")) || isOurs(o)) continue;
            Shape s = shapeOf(o);
            if (s != null) byHand.add(s);
        }
    }

    private static boolean isGlints(String layer) { return layer.contains("glint") || layer.contains("detail"); }

    /** What water stops at. */
    private static boolean isSolid(String layer) {
        if (layer.contains("shadow")) return false;
        for (String word : new String[] { "cliff", "wall", "square", "build", "fishing", "pole", "boat", "fence" }) if (layer.contains(word)) return true;
        return false;
    }

    /** What lies on the ground and goes when water comes. */
    private static boolean isFlat(String layer) {
        for (String word : new String[] { "ground", "floor", "grass", "path", "soil", "speck", "shadow", "dirt", "mud", "spot", "coast", "details_under", "nature_under" }) {
            if (layer.startsWith(word)) return true;
        }
        return false;
    }

    static boolean isOurs(Element o) { return SWIM.equals(o.getAttribute("name")) || BLOCK.equals(o.getAttribute("name")); }

    private Shape shapeOf(Element o) {
        double k = gp.tileSize / (double) gp.tileM.getMapTileSize(), x = number(o, "x") * k, y = number(o, "y") * k;
        NodeList lines = o.getElementsByTagName("polygon");
        if (lines.getLength() == 0) return new Rect((int) x, (int) y, (int) (number(o, "width") * k), (int) (number(o, "height") * k));
        String[] points = ((Element) lines.item(0)).getAttribute("points").trim().split("\\s+");
        if (points.length < 3) return null;
        int[] xs = new int[points.length], ys = new int[points.length];
        for (int i = 0; i < points.length; i++) {
            String[] p = points[i].split(",");
            xs[i] = (int) (x + Double.parseDouble(p[0]) * k);
            ys[i] = (int) (y + Double.parseDouble(p[1]) * k);
        }
        return new IntPolygon(xs, ys, xs.length);
    }

    private static double number(Element o, String name) {
        String s = o.getAttribute(name);
        return s.isEmpty() ? 0 : Double.parseDouble(s);
    }

    /** The commonest tile of a layer that is no shore, or 0. */
    private int most(int layer) {
        Map<Integer, Integer> count = new HashMap<>();
        for (int[] column : gp.tileM.mapLayers.get(layer)) for (int gid : column) if (gid != 0 && !wet.containsKey(gid)) count.merge(gid, 1, Integer::sum);
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(0);
    }

    // ── Settings ─────────────────────────────────────────────────────────────

    /** The shores to choose from, each with a tile that shows it. */
    List<EditorPanel.Item> looks() {
        List<EditorPanel.Item> out = new ArrayList<>();
        for (int i = 0; i < shores.size(); i++) {
            out.add(new EditorPanel.Item(shores.get(i).name(), "Water", String.valueOf(shores.get(i).tiles().get(0b10000011).get(0)), String.valueOf(i), false));
        }
        return out;
    }

    boolean isHere() { return !shores.isEmpty(); }

    @Override Terrain.Ground ground() {
        EditorPanel.Item it = shores.isEmpty() ? null : editor.waterItem();
        return it == null ? null : shores.get(Math.min(shores.size() - 1, Integer.parseInt(it.value())));
    }

    @Override int layer() { return isHere() ? coast : 0; }

    @Override String whyNot() {
        if (!isHere()) return "This map has no shores for water yet";
        for (int l : new int[] { water, coast, main }) if (!editor.layers.isUsable(l)) return editor.layers.whyNot(l);
        return null;
    }

    @Override void addSettings(List<MapEditor.Setting> out) {
        super.addSettings(out);
        out.removeIf(s -> s.label().equals("Do"));                // the right button does that
        Set<Long> lake = lake();
        Set<Byte> is = lake == null ? Set.of(kind()) : kindsOf(lake);
        boolean one = is.size() == 1, swims = is.stream().anyMatch(k -> k > 0 && k != BLOCKED);
        byte its = is.iterator().next();
        out.add(new MapEditor.Setting("Walk in", !one && is.contains(BLOCKED) ? "Mixed" : its == 0 && one ? "By hand" : swims ? "Swim" : "Blocked", d -> {
            swim = !swims;
            alter(k -> kind());
        }));
        if (swims) {
            boolean firmNow = is.stream().anyMatch(k -> k > 0 && k != BLOCKED && (k - 1) % 2 == 1);
            out.add(new MapEditor.Setting("Bank", firmNow ? "Firm" : "Slippery", d -> {
                firm = !firmNow;
                alter(k -> k == 0 || k == BLOCKED ? k : (byte) (1 + (firm ? 1 : 0) + (k - 1) / 2 * 2));
            }));
            int runs = is.stream().filter(k -> k > 0 && k != BLOCKED).mapToInt(k -> (k - 1) / 2).max().orElse(0);
            out.add(new MapEditor.Setting("Flow", FLOWS[runs], d -> {
                flow = Math.floorMod(runs + d, FLOWS.length);
                alter(k -> k == 0 || k == BLOCKED ? k : (byte) (1 + (k - 1) % 2 + 2 * flow));
            }));
        }
        if (glintSheet != null) out.add(new MapEditor.Setting("Glints", MANY[glints], d -> {
            glints = Math.floorMod(glints + d, MANY.length);
            change(e -> shine(e, false, true));
        }));
        out.add(new MapEditor.Setting("Plants", plants ? "On" : "Off", d -> {
            plants = !plants;
            Set<Long> now = lake();
            if (!plants || now == null) {
                editor.nature.letGo();
                return;
            }
            toPlant = shoreAround(now);
            plant();
        }));
    }

    private byte kind() { return swim ? (byte) (1 + (firm ? 1 : 0) + 2 * flow) : BLOCKED; }

    // ── The chosen lake ──────────────────────────────────────────────────────

    private String lakeKey = "", kindsKey = "";
    private Set<Long> lakeShown;
    private Set<Byte> kindsShown = Set.of();

    private String now() { return editor.tileEdits() + " " + editor.steps(); }

    /** The cells of the chosen lake, or null. */
    Set<Long> lake() {
        if (chosen < 0) return null;
        String key = chosen + " " + now();
        if (!key.equals(lakeKey)) {
            lakeKey = key;
            lakeShown = lakeAt(col(chosen), row(chosen));
        }
        return lakeShown;
    }

    /** All water that hangs together with this cell, or null if there is none. */
    Set<Long> lakeAt(int col, int row) {
        if (!isHere() || wetAt(col, row) <= 0) return null;
        Set<Long> out = new LinkedHashSet<>();
        java.util.ArrayDeque<Long> next = new java.util.ArrayDeque<>();
        out.add(key(col, row));
        next.add(key(col, row));
        int[][] sides = { { 1, 0, 1, 3 }, { -1, 0, 7, 5 }, { 0, 1, 5, 3 }, { 0, -1, 7, 1 } }; // and the two corners there
        while (!next.isEmpty()) {
            long k = next.poll();
            int points = wetAt(col(k), row(k));
            for (int[] s : sides) {
                if ((points >> s[2] & 1) == 0 && (points >> s[3] & 1) == 0) continue;
                int c = col(k) + s[0], r = row(k) + s[1];
                if (!out.contains(key(c, r)) && wetAt(c, r) > 0) {
                    out.add(key(c, r));
                    next.add(key(c, r));
                }
            }
        }
        return out;
    }

    private Set<Byte> kindsOf(Set<Long> lake) {
        String key = chosen + " " + now();
        if (key.equals(kindsKey)) return kindsShown;
        kindsKey = key;
        byte[][] is = new byte[gp.tileM.currentMapCols * 2][gp.tileM.currentMapRows * 2];
        readOurs(is, new HashMap<>(), null);
        Set<Byte> out = new java.util.TreeSet<>();
        for (long k : lake) for (int q = 0; q < 4; q++) if ((wetAt(col(k), row(k)) >> QUARTERS[q] & 1) != 0) out.add(is[col(k) * 2 + q % 2][row(k) * 2 + q / 2]);
        return kindsShown = out;
    }

    /** Work on the lake here. The settings become those it has. */
    void choose(int col, int row) {
        Set<Long> lake = lakeAt(col, row);
        chosen = lake == null ? -1 : key(col, row);
        if (lake == null) return;
        Set<Byte> is = kindsOf(lake);
        byte its = is.iterator().next();
        if (is.size() == 1 && its != 0) {
            swim = its != BLOCKED;
            if (swim) {
                firm = (its - 1) % 2 == 1;
                flow = (its - 1) / 2;
            }
        }
        for (int i = 0; i < shores.size(); i++) {
            Terrain.Ground g = shores.get(i);
            long same = lake.stream().filter(k -> look(col(k), row(k)) != full && g.points().containsKey(look(col(k), row(k)))).count();
            long shore = lake.stream().filter(k -> look(col(k), row(k)) != full).count();
            if (same * 2 > shore) editor.chooseShore(i);
        }
    }

    boolean hasLake() { return lake() != null; }

    @Override boolean letGo() {
        boolean had = super.letGo() | chosen >= 0;
        chosen = -1;
        waits = false;
        return had;
    }

    /** Change the chosen lake, as one step. */
    private void change(java.util.function.Consumer<MapEditor.Edit> how) {
        Set<Long> lake = lake();
        if (lake == null) return;
        if (whyNot() != null) {
            editor.say(whyNot());
            return;
        }
        editor.nature.letGo();
        MapEditor.Edit e = new MapEditor.Edit();
        touched.clear();
        touched.addAll(lake);
        how.accept(e);
        touched.clear();
        editor.finish(e);
    }

    private void alter(java.util.function.UnaryOperator<Byte> how) {
        change(e -> {
            zones(e, how);
            String word = left(false);
            if (word != null) editor.say(word);
        });
    }

    /** Another shore was chosen in the menu. */
    void onShoreChanged() {
        Terrain.Ground shore = ground();
        if (shore == null) return;
        change(e -> {
            Map<Long, Integer> tiles = new LinkedHashMap<>();
            List<int[]> earthen = new ArrayList<>();
            for (long k : touched) {
                int gid = look(col(k), row(k));
                if (gid <= 0 || shore.points().containsKey(gid) || !shore.tiles().containsKey(wet.get(gid))) continue;
                if (isEarth(gid)) earthen.add(new int[] { col(k), row(k) });
                tiles.put(k, shore.tiles().get(wet.get(gid)).get(0));
            }
            rim(e, earthen, false);
            lay(e, tiles, layer());
        });
    }

    /** Take the chosen lake away. */
    void delete() {
        change(e -> {
            Map<Long, Integer> none = new LinkedHashMap<>();
            for (long k : touched) none.put(k, 0);
            lay(e, none, layer());
            complete(e, true);
        });
        chosen = -1;
    }

    // ── The mouse, when it draws freely ──────────────────────────────────────

    /** On water a click only chooses the lake; painting begins when the mouse moves. */
    void press(int wx, int wy, boolean left) {
        startStroke();
        downX = wx;
        downY = wy;
        waits = left && lakeAt(Math.floorDiv(wx, gp.tileSize), Math.floorDiv(wy, gp.tileSize)) != null;
    }

    boolean waits(int wx, int wy) {
        if (waits && Math.hypot(wx - downX, wy - downY) >= gp.tileSize / 2.0) waits = false;
        return waits;
    }

    void set(boolean swim, int glints, boolean plants) { // for the self test
        this.swim = swim;
        this.glints = glints;
        this.plants = plants;
        firm = false;
        flow = 0;
    }
    int shoreTile(int col, int row) { return look(col, row); }

    // ── What is there ────────────────────────────────────────────────────────

    private int at(int layer, int col, int row) { return gp.tileM.mapLayers.get(layer)[col][row]; }

    /** The shore tile one sees here, {@code full} for open water, 0 for land, -1 where water may not go. */
    private int look(int col, int row) {
        if (!editor.inMap(col, row)) return -1;
        for (int l : solid) if (at(l, col, row) != 0) return -1;
        for (int i = flat.size() - 1; i >= 0; i--) {
            int l = flat.get(i), gid = at(l, col, row);
            if (gid == 0) continue;
            if (wet.containsKey(gid)) {
                for (int k = 0; k < i; k++) { // land below it: then it is only the edge of one ground on another
                    int below = at(flat.get(k), col, row);
                    if (base.contains(flat.get(k)) && below != 0 && !wet.containsKey(below)) return 0;
                }
                return gid;
            }
            if (dry.contains(gid)) return 0;
            if (isOfShoreSheet(gid)) return -1; // stepping stones and the like
            if (base.contains(l)) return 0;
        }
        return at(water, col, row) != 0 ? full : 0;
    }

    private boolean isOfShoreSheet(int gid) {
        for (int one : wet.keySet()) {
            TileManager.Tileset of = null;
            for (TileManager.Tileset t : gp.tileM.getTilesets()) if (one >= t.firstGID() && one < t.firstGID() + t.tileCount()) of = t;
            return of != null && gid >= of.firstGID() && gid < of.firstGID() + of.tileCount();
        }
        return false;
    }

    /** The points of a cell that are under water, or -1 where water may not go. */
    int wetAt(int col, int row) {
        int gid = look(col, row);
        return gid <= 0 ? gid : gid == full ? FULL : wet.get(gid);
    }

    /** Only water and shore lie here. For the self test. */
    boolean isClean(int col, int row) {
        for (int l : flat) if (l != coast && at(l, col, row) != 0) return false;
        return at(water, col, row) != 0 && (at(coast, col, row) == 0 || wet.containsKey(at(coast, col, row)));
    }

    // ── Painting ─────────────────────────────────────────────────────────────

    /** As for a path, but the "tiles" are {@code full} for open water and 0 for land; {@link #lay} knows what that means. */
    @Override Map<Long, Integer> result(Collection<int[]> corners, int layer, boolean off) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        Terrain.Ground shore = ground();
        Terrain.paintCorners(shore, List.of(), new Terrain.Grid() {
            @Override public int get(int col, int row) {
                Integer now = out.get(key(col, row));
                if (now != null) return now;
                int gid = look(col, row);
                return gid <= 0 || shore.points().containsKey(gid) ? gid : shore.tiles().getOrDefault(wet.get(gid), List.of(-1)).get(0); // the same of another shore
            }
            @Override public void set(int col, int row, int gid) { out.put(key(col, row), gid); }
        }, corners, !off, width() == 1);
        if (!off) for (int[] c : corners) for (int k = 0; k < 4; k++) { // water with another shore gets this one
            int col = c[0] - k % 2, row = c[1] - k / 2, gid = look(col, row);
            if (gid > 0 && !shore.points().containsKey(gid) && shore.tiles().containsKey(wet.get(gid))) out.putIfAbsent(key(col, row), shore.tiles().get(wet.get(gid)).get(0));
        }
        out.entrySet().removeIf(e -> look(col(e.getKey()), row(e.getKey())) == e.getValue());
        return out;
    }

    private static int col(long key) { return (int) (key >> 32); }
    private static int row(long key) { return (int) key; }

    /** These corners belong to the step, also where nothing changes: that water becomes one to swim in, or not. */
    void touch(Collection<int[]> corners) {
        for (int[] c : corners) for (int k = 0; k < 4; k++) {
            int col = c[0] - k % 2, row = c[1] - k / 2;
            if (!editor.inMap(col, row)) continue;
            if (look(col, row) < 0) stopped = true;
            else touched.add(key(col, row));
        }
    }

    @Override void keepCorners(Collection<int[]> corners) { touch(corners); }

    @Override void lay(MapEditor.Edit e, Map<Long, Integer> tiles, int layer) {
        List<int[]> flooded = new ArrayList<>(), dried = new ArrayList<>();
        tiles.forEach((key, gid) -> {
            touched.add(key);
            (gid == 0 ? dried : flooded).add(new int[] { col(key), row(key) });
        });
        boolean earthen = !dried.isEmpty() && tiles.keySet().stream().anyMatch(k -> isEarth(at(coast, col(k), row(k))));
        if (!flooded.isEmpty() && ground().name().equals("Grass")) endPaths(e, flooded);
        for (int[] c : flooded) {
            int gid = tiles.get(key(c[0], c[1]));
            if (at(water, c[0], c[1]) == 0) editor.change(e, water, c[0], c[1], full);
            for (int l : flat) editor.change(e, l, c[0], c[1], l == coast && gid != full ? gid : 0);
        }
        for (int[] c : dried) {
            for (int l : flat) editor.change(e, l, c[0], c[1], 0);
            if (!everywhere) editor.change(e, water, c[0], c[1], 0);
        }
        grow(e, dried);
        if (earthen) rim(e, dried, false);
        List<int[]> shore = new ArrayList<>();
        for (int[] c : flooded) if (isEarth(at(coast, c[0], c[1]))) shore.add(c);
        if (shore.isEmpty()) return;
        rim(e, shore, true);
        if (earth() != null) for (int[] c : flooded) editor.change(e, earthLayer, c[0], c[1], 0); // seen only around the shore
    }

    private boolean isEarth(int gid) {
        for (Terrain.Ground g : shores) if (g.name().equals("Earth") && gid != full && g.points().containsKey(gid)) return true;
        return false;
    }

    /** Roads get a round end where water comes, not a cut. */
    private void endPaths(MapEditor.Edit e, List<int[]> cells) {
        for (int l : flat) {
            if (base.contains(l) || l == coast) continue;
            for (Terrain.Ground g : editor.grounds()) {
                String name = g.name().toLowerCase();
                if (name.contains("grass") || name.contains("moss") || name.contains("shad") || cells.stream().noneMatch(c -> g.points().containsKey(at(l, c[0], c[1])))) continue;
                Terrain.paint(g, List.of(), new Terrain.Grid() {
                    @Override public int get(int col, int row) { return editor.inMap(col, row) ? at(l, col, row) : -1; }
                    @Override public void set(int col, int row, int gid) { editor.change(e, l, col, row, gid); }
                }, cells, false, null);
            }
        }
    }

    /** What a shore of earth lies on, or null: then grass begins behind it in a soft line, not at the edge of a tile. */
    private Terrain.Ground earth() {
        if (earthKnown) return earth;
        earthKnown = true;                                        // to look for its layer means to count the whole map
        earth = null;
        Terrain.Ground g = editor.findPathGround();
        if (g == null || g.points().keySet().stream().anyMatch(wet::containsKey)) return null;
        earthLayer = editor.findPathLayer(g);
        return earth = flat.contains(earthLayer) && !base.contains(earthLayer) && earthLayer != coast ? g : null;
    }
    private boolean earthKnown;
    private Terrain.Ground earth;
    private int earthLayer;

    /** Earth under these cells, or no more of it; what lies next to them gets the edge. */
    private void rim(MapEditor.Edit e, List<int[]> cells, boolean on) {
        Terrain.Ground g = cells.isEmpty() ? null : earth();
        if (g == null) return;
        int l = earthLayer;
        Set<Long> its = new HashSet<>();
        for (int[] c : cells) its.add(key(c[0], c[1]));
        Terrain.paint(g, editor.grounds(), new Terrain.Grid() {
            @Override public int get(int col, int row) { 
                if (its.contains(key(col, row))) return on ? at(l, col, row) : g.fullTile(); // so that the edge next to it goes too
                return look(col, row) != 0 ? -1 : at(l, col, row); // never on other water
            }
            @Override public void set(int col, int row, int gid) { editor.change(e, l, col, row, gid); }
        }, cells, on, null);
    }

    /** A piece of land to copy: its tile on each flat layer, and what one walks on there. */
    private record Land(String what, List<Integer> tiles) {
        boolean isGreen() { return what.toLowerCase().contains("grass") || what.toLowerCase().contains("moss"); }
    }

    /** Null for water, and for the edge of one ground on another. */
    private Land landAt(int col, int row) {
        if (look(col, row) != 0 || at(main, col, row) == 0) return null;
        String what = "";
        List<Integer> tiles = new ArrayList<>();
        for (int l : flat) {
            int gid = at(l, col, row);
            tiles.add(gid);
            if (gid == 0) continue;
            if (gp.tileM.layerNames.get(l).toLowerCase().startsWith("shadow")) return null;
            int most = -1;
            String name = "";
            for (Terrain.Ground g : editor.grounds()) {
                int points = g.points().getOrDefault(gid, -1);
                if (points <= most) continue;
                most = points;
                name = g.name();
            }
            if (most >= 0 && most < FULL) return null;
            what = most == FULL ? name : base.contains(l) ? "tile " + gid : what;
        }
        return new Land(what, tiles);
    }

    /** Land again: the same as most of what lies around. Behind a green shore that is something green, if there is any. */
    private void grow(MapEditor.Edit e, List<int[]> cells) {
        Set<Long> bare = new HashSet<>();
        for (int[] c : cells) bare.add(key(c[0], c[1]));
        boolean green = ground().name().equals("Grass");
        Map<Long, java.util.Optional<Land>> known = new HashMap<>();
        Map<Long, List<Integer>> made = new LinkedHashMap<>();
        for (int[] c : cells) {
            List<Land> around = new ArrayList<>();
            for (int far = 3; far <= 12 && around.size() < 6; far *= 2) {
                around.clear();
                for (int a = c[0] - far; a <= c[0] + far; a++) for (int b = c[1] - far; b <= c[1] + far; b++) {
                    int col = a, row = b;
                    if (bare.contains(key(a, b))) continue;
                    Land land = known.computeIfAbsent(key(a, b), k -> java.util.Optional.ofNullable(landAt(col, row))).orElse(null);
                    if (land != null && (!green || far == 12 || land.isGreen())) around.add(land);
                }
            }
            if (green && around.stream().anyMatch(Land::isGreen)) around.removeIf(l -> !l.isGreen());
            String what = commonest(around.stream().map(Land::what).toList());
            List<Integer> tiles = commonest(around.stream().filter(l -> l.what.equals(what)).map(Land::tiles).toList());
            if (tiles == null) {
                tiles = new ArrayList<>();
                for (int l : flat) tiles.add(l == main ? most(l) : 0);
            }
            made.put(key(c[0], c[1]), tiles);
        }
        made.forEach((key, now) -> { for (int i = 0; i < now.size(); i++) editor.change(e, flat.get(i), col(key), row(key), now.get(i)); });
    }

    private static <T> T commonest(List<T> of) {
        Map<T, Integer> count = new LinkedHashMap<>();
        for (T t : of) count.merge(t, 1, Integer::sum);
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    // ── The end of a step ────────────────────────────────────────────────────

    /** The last of a line that was drawn from point to point. */
    @Override void finish(MapEditor.Edit e, boolean off) {
        complete(e, off);
        editor.finish(e);
        plant();
    }

    void startStroke() {
        touched.clear();
        stopped = false;
    }

    /** All tiles are laid: the areas or walls for them, and the glints. */
    void complete(MapEditor.Edit e, boolean off) {
        if (waits) {
            waits = false;
            choose(Math.floorDiv(downX, gp.tileSize), Math.floorDiv(downY, gp.tileSize));
            return;
        }
        if (touched.isEmpty()) {
            if (stopped) editor.say("Water stops at hills, walls and houses");
            stopped = false;
            return;
        }
        zones(e, off ? k -> k : k -> kind());
        shine(e, off, false);
        String word = stopped && !off ? "Water stops at hills, walls and houses" : left(off);
        if (word != null) editor.say(word);
        toPlant = plants && !off ? shoreAround(touched) : Set.of();
        if (!off) for (long k : touched) if (wetAt(col(k), row(k)) > 0) chosen = k; // go on with this one
        touched.clear();
        stopped = false;
    }

    /** After the step is done, so that throwing the plants away leaves the water. */
    void plant() {
        if (!toPlant.isEmpty()) editor.nature.fillShore(toPlant);
        toPlant = Set.of();
    }

    private Set<Long> shoreAround(Set<Long> cells) {
        Set<Long> out = new LinkedHashSet<>();
        for (long k : cells) {
            if (wetAt(col(k), row(k)) <= 0) continue;
            for (int a = -PLANTS_REACH; a <= PLANTS_REACH; a++) for (int b = -PLANTS_REACH; b <= PLANTS_REACH; b++) {
                if (editor.inMap(col(k) + a, row(k) + b)) out.add(key(col(k) + a, row(k) + b));
            }
        }
        return out;
    }

    /** A word about what other hands have left here, or null. */
    private String left(boolean off) {
        int ts = gp.tileSize, half = ts / 2;
        boolean wall = false, zone = false;
        int things = 0;
        Set<Long> open = new HashSet<>();
        int left = Integer.MAX_VALUE, top = left, right = 0, bottom = 0;
        for (long k : touched) {
            left = Math.min(left, col(k) * ts);
            top = Math.min(top, row(k) * ts);
            right = Math.max(right, col(k) * ts + ts);
            bottom = Math.max(bottom, row(k) * ts + ts);
        }
        Rect all = new Rect(left, top, right - left, bottom - top);
        List<Shape> near = new ArrayList<>();
        for (MapEditor.Wall w : editor.walls) if (!isOurs(w.element)) for (Shape s : w.shapes) if (s.getBounds().intersects(all)) near.add(s);
        for (long k : touched) {
            int points = wetAt(col(k), row(k));
            if (points == FULL) open.add(k);
            for (int q = 0; q < 4; q++) {
                boolean here = points > 0 && (points >> QUARTERS[q] & 1) != 0;
                if (here == off || here && !swim) continue;
                double x = col(k) * ts + q % 2 * half + 4, y = row(k) * ts + q / 2 * half + 4;
                for (Shape s : near) wall |= s.intersects(x, y, half - 8, half - 8);
                if (off) for (Shape s : byHand) zone |= s.intersects(x, y, half - 8, half - 8);
            }
        }
        if (wall) return "An old wall still blocks some of this. Tool 6 shows it in red";
        if (zone) return "One can still swim here: that area was made in Tiled";
        if (off) return null;
        for (MapEditor.Placed p : editor.objects) {
            if (p.live == null || !Set.of("IT_GrassPatch", "IT_Grass", "IT_Prop", "Breakable").contains(p.type) || p.live instanceof tile.IT_LilyPad) continue;
            if (open.contains(key(Math.floorDiv(p.live.worldX + half, ts), Math.floorDiv(p.live.worldY + half, ts)))) things++;
        }
        return things == 0 ? null : things + (things == 1 ? " thing stands" : " things stand") + " in the water now. The broom sweeps them away";
    }

    // ── To swim in, or not ───────────────────────────────────────────────────

    private void readOurs(byte[][] is, Map<String, Object> there, MapEditor.Edit e) {
        for (MapEditor.Placed p : new ArrayList<>(editor.objects)) if (ZONE.equals(p.type)) {
            Element o = elementOf(p.block);
            read(p, o, kindOf(o), is, there, e);
        }
        for (MapEditor.Wall w : new ArrayList<>(editor.walls)) if (BLOCK.equals(w.element.getAttribute("name"))) read(w, w.element, BLOCKED, is, there, e);
    }

    private static byte kindOf(Element zone) {
        int runs = 0;
        for (int i = 1; i < FLOWS.length; i++) if (FLOWS[i].equalsIgnoreCase(Things.property(zone, "flows"))) runs = i;
        return (byte) (1 + ("firm".equals(Things.property(zone, "bank")) ? 1 : 0) + 2 * runs);
    }

    /** @param how what a cell becomes that was this */
    private void zones(MapEditor.Edit e, java.util.function.UnaryOperator<Byte> how) {
        int cols = gp.tileM.currentMapCols * 2, rows = gp.tileM.currentMapRows * 2;
        byte[][] is = new byte[cols][rows]; // quarters of tiles
        Map<String, Object> there = new LinkedHashMap<>();
        readOurs(is, there, e);
        for (long k : touched) {
            int c = col(k) * 2, r = row(k) * 2, points = wetAt(col(k), row(k));
            byte was = 0;
            for (int q = 0; q < 4; q++) was = (byte) Math.max(was, is[c + q % 2][r + q / 2]);
            for (int q = 0; q < 4; q++) {
                boolean here = points > 0 && (points >> QUARTERS[q] & 1) != 0;
                is[c + q % 2][r + q / 2] = !here ? 0 : how.apply(was);
            }
        }
        double k = gp.tileM.getMapTileSize() / 2.0;
        for (int[] b : boxes(is)) {
            if (there.remove(b[4] + " " + b[0] + " " + b[1] + " " + b[2] + " " + b[3]) != null) continue; // as it was
            String at = "x=\"" + editor.written(b[0] * k) + "\" y=\"" + editor.written(b[1] * k) + "\"", w = editor.written(b[2] * k), h = editor.written(b[3] * k);
            if (b[4] != BLOCKED) {
                String block = "<object id=\"0\" name=\"" + SWIM + "\" type=\"" + ZONE + "\" " + at + " width=\"" + w + "\" height=\"" + h + "\"/>";
                if ((b[4] - 1) % 2 == 1) block = TmxPatcher.withProperty(block, "bank", null, "firm");
                if (b[4] > 2) block = TmxPatcher.withProperty(block, "flows", null, FLOWS[(b[4] - 1) / 2].toLowerCase());
                editor.place(e, new MapEditor.Placed(block, ZONE, ""));
                continue;
            }
            try { // a polygon, so that a light throws no hard shadow from it
                MapEditor.Wall wall = new MapEditor.Wall("<object id=\"0\" name=\"" + BLOCK + "\" " + at + "><polygon points=\"0,0 " + w + ",0 " + w + "," + h + " 0," + h + "\"/></object>");
                editor.walls.add(wall);
                e.wallsAdded.add(wall);
            } catch (IOException x) {
                editor.say("Could not block: " + x.getMessage());
            }
        }
        there.values().forEach(o -> takeAway(o, e));
    }

    private static Element elementOf(String block) {
        try {
            return TmxPatcher.parse(block);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Mark what one of our boxes covers. One that lies twice in the map goes. */
    private void read(Object of, Element o, byte kind, byte[][] is, Map<String, Object> there, MapEditor.Edit e) {
        double k = gp.tileM.getMapTileSize() / 2.0, w = number(o, "width"), h = number(o, "height");
        NodeList lines = o.getElementsByTagName("polygon");
        if (lines.getLength() > 0) for (String point : ((Element) lines.item(0)).getAttribute("points").trim().split("\\s+")) {
            String[] p = point.split(",");
            w = Math.max(w, Double.parseDouble(p[0]));
            h = Math.max(h, Double.parseDouble(p[1]));
        }
        int x = (int) Math.round(number(o, "x") / k), y = (int) Math.round(number(o, "y") / k), a = (int) Math.round(w / k), b = (int) Math.round(h / k);
        for (int c = Math.max(0, x); c < Math.min(is.length, x + a); c++) for (int r = Math.max(0, y); r < Math.min(is[0].length, y + b); r++) is[c][r] = kind;
        Object twin = there.put(kind + " " + x + " " + y + " " + a + " " + b, of);
        if (twin != null && e != null) takeAway(twin, e);
    }

    private void takeAway(Object o, MapEditor.Edit e) {
        if (o instanceof MapEditor.Placed p) {
            if (e.added.remove(p)) editor.objects.remove(p);
            else editor.remove(e, p);
        } else if (o instanceof MapEditor.Wall w) {
            editor.walls.remove(w);
            if (!e.wallsAdded.remove(w)) e.wallsRemoved.add(w);
        }
    }

    /** As few boxes as one easily finds that cover all of these: column, row, columns, rows, kind. */
    private static List<int[]> boxes(byte[][] is) {
        List<int[]> out = new ArrayList<>();
        int cols = is.length, rows = is[0].length;
        boolean[][] done = new boolean[cols][rows];
        for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
            byte kind = is[c][r];
            if (kind == 0 || done[c][r]) continue;
            int w = 1, h = 1;
            while (c + w < cols && is[c + w][r] == kind && !done[c + w][r]) w++;
            grow:
            while (r + h < rows) {
                for (int x = c; x < c + w; x++) if (is[x][r + h] != kind || done[x][r + h]) break grow;
                h++;
            }
            for (int x = c; x < c + w; x++) for (int y = r; y < r + h; y++) done[x][y] = true;
            out.add(new int[] { c, r, w, h, kind });
        }
        return out;
    }

    // ── Glints ───────────────────────────────────────────────────────────────

    /** The layer for them, or -1. */
    private int glintLayer() {
        for (int l = 0; l < gp.tileM.layerNames.size(); l++) {
            String name = gp.tileM.layerNames.get(l).toLowerCase();
            if (l != water && name.startsWith("water") && isGlints(name)) return l;
        }
        return -1;
    }

    /** @param anew take away those that are there first */
    private void shine(MapEditor.Edit e, boolean off, boolean anew) {
        if (glintSheet == null) return;
        int l = glintLayer(), first = glintSheet.firstGID();
        if (l >= 0) for (long k : touched) { // those that would now lie on land go, whole
            int gid = at(l, col(k), row(k));
            if (gid == 0 || !anew && wetAt(col(k), row(k)) == FULL) continue;
            int id = gid - first, x = id % TileManager.GLINT_COLUMNS, y = id / TileManager.GLINT_COLUMNS;
            editor.change(e, l, col(k), row(k), 0);
            for (int[] s : SHAPES) {
                if (id < 0 || x < s[0] || y < s[1] || x >= s[0] + s[2] || y >= s[1] + s[3]) continue;
                for (int a = 0; a < s[2]; a++) for (int b = 0; b < s[3]; b++) {
                    int c = col(k) - x + s[0] + a, r = row(k) - y + s[1] + b;
                    if (editor.inMap(c, r) && at(l, c, r) == first + (s[1] + b) * TileManager.GLINT_COLUMNS + s[0] + a) editor.change(e, l, c, r, 0);
                }
            }
        }
        if (off || glints == 0) return;
        List<long[]> open = new ArrayList<>(); // key and how far from the shore
        int shining = 0;
        for (long k : touched) {
            if (wetAt(col(k), row(k)) != FULL) continue;
            int far = 1;
            while (far < 4 && isOpen(col(k) - far, row(k) - far, far * 2 + 1, far * 2 + 1)) far++;
            open.add(new long[] { k, far });
            if (l >= 0 && at(l, col(k), row(k)) != 0) shining++;
        }
        Random random = new Random();
        float want = open.size() * COVERED[glints];
        for (int tries = 0; tries < open.size() * 6 && shining < want; tries++) {
            long[] spot = open.get(random.nextInt(open.size()));
            if (random.nextInt(4) >= spot[1]) continue; // more in the middle
            int[] s = SHAPES[random.nextInt(SHAPES.length)];
            int c = col(spot[0]) - s[2] / 2, r = row(spot[0]) - s[3] / 2;
            if (s[2] * s[3] > want * 1.5f + 4 || !isOpen(c, r, s[2], s[3]) || l >= 0 && !isFree(l, c - 1, r - 1, s[2] + 2, s[3] + 2)) continue;
            if (l < 0) {
                l = gp.tileM.addLayerAbove(GLINTS, water);
                editor.layers.grow();
            }
            if (!editor.layers.isUsable(l)) return;
            for (int a = 0; a < s[2]; a++) for (int b = 0; b < s[3]; b++) {
                editor.change(e, l, c + a, r + b, first + (s[1] + b) * TileManager.GLINT_COLUMNS + s[0] + a);
            }
            shining += s[2] * s[3];
        }
    }

    private boolean isOpen(int col, int row, int w, int h) {
        for (int c = col; c < col + w; c++) for (int r = row; r < row + h; r++) if (wetAt(c, r) != FULL) return false;
        return true;
    }

    private boolean isFree(int layer, int col, int row, int w, int h) {
        for (int c = col; c < col + w; c++) for (int r = row; r < row + h; r++) if (editor.inMap(c, r) && at(layer, c, r) != 0) return false;
        return true;
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    @Override void drawTile(GdxRenderer g2, int gid, int x, int y) {
        if (gid == 0) return;
        super.drawTile(g2, full, x, y);
        if (gid != full) super.drawTile(g2, gid, x, y);
    }

    private String hoverKey = "";
    private List<int[]> hovered = List.of();

    @Override void draw(GdxRenderer g2, int wx, int wy, boolean onMap, boolean off, boolean busy) {
        int col = Math.floorDiv(wx, gp.tileSize), row = Math.floorDiv(wy, gp.tileSize);
        super.draw(g2, wx, wy, onMap, off, busy);
        Set<Long> lake = lake();
        if (lake != null) editor.outline(g2, cellsOf(lake), 0, 0, PixelUi.GOLD, CLEAR);
        if (!onMap || busy || byPoints() || !isHere()) return;
        String key = col + " " + row + " " + now();
        if (!key.equals(hoverKey)) {
            hoverKey = key;
            Set<Long> over = lakeAt(col, row);
            hovered = over == null || lake != null && lake.contains(key(col, row)) ? List.of() : cellsOf(over);
        }
        if (!hovered.isEmpty()) editor.outline(g2, hovered, 0, 0, Color.WHITE, CLEAR);
    }

    private static List<int[]> cellsOf(Set<Long> keys) {
        List<int[]> out = new ArrayList<>();
        for (long k : keys) out.add(new int[] { col(k), row(k) });
        return out;
    }

    @Override String[] hints() { return byPoints() ? super.hints() : new String[] { "Paint, or click a lake", "Erase" }; }

    @Override String help() { return isDrawing() ? super.help() : hasLake() ? "Settings change this lake. Esc: new   Del: remove" : swim ? "To swim in" : "Blocked"; }
}
