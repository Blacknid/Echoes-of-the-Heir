package editor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import map.CliffShape;
import map.Cliffs;
import map.Cliffs.Cliff;
import map.Cliffs.Look;
import map.Cliffs.Stair;
import tile.TileManager;
import ui.PixelUi;

/**
 * Hills, rooms and long walls with a height: one paints their form, and {@link Cliffs} finds the tiles. They have two layers of their own,
 * so nothing that was placed by hand is ever touched. The cliff that was made or clicked last is the chosen one: the settings change it.
 */
final class CliffTool {

    private static final int HILL = 0, ROOM = 1, WALL = 2, STAIRS = 3, WIDEST = 12;
    private static final String[] WAYS = { "Hill", "Room", "Long wall", "Stairs" }, EDGES = { "Straight", "Soft", "Wild" };
    private static final Color OFF = new Color(238, 75, 75, 90), CLEAR = new Color(0, 0, 0, 0);

    private final GamePanel gp;
    private final MapEditor editor;

    private int way = HILL, height = 2, width = 3, edges = 0, stairWidth = 2, stairKind = 0;
    private boolean curve = true, shadow = true, jump = true;
    private Boolean dark; // null: rock all round a room only if this map has no walls yet

    private Cliffs cliffs = Cliffs.none(1, 1), saved = cliffs;
    private Map<Integer, int[]> tiles = Map.of(); // of these cliffs
    private int chosen; // its id, or 0

    // While the button is down
    private boolean left, painting;
    private int target, downX, downY;
    private Cliff clicked;
    private String dabbed = "";

    private final List<double[]> points = new ArrayList<>(); // of a long wall, in world pixels

    // What a click would do, worked out again when something changed.
    private String shownKey = "";
    private Map<Integer, int[]> shown = Map.of();
    private boolean shownStairs;

    CliffTool(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    // ── Session ──────────────────────────────────────────────────────────────

    void begin(Cliffs of) {
        cliffs = saved = of;
        tiles = made(cliffs);
        chosen = 0;
        dark = null;
        points.clear();
        shownKey = "";
    }

    Cliffs now() { return cliffs; }
    boolean isDirty() { return !cliffs.all.equals(saved.all); }
    void wasSaved() { saved = cliffs; }

    private Map<Integer, int[]> made(Cliffs of) { return of.tiles(this::firstGid, this::columns, this::count); }

    private TileManager.Tileset sheet(String path) {
        for (TileManager.Tileset t : gp.tileM.getTilesets()) if (t.source().endsWith(path)) return t;
        return null;
    }
    private int firstGid(String path) { TileManager.Tileset t = sheet(path); return t == null ? 0 : t.firstGID(); }
    private int columns(String path) { TileManager.Tileset t = sheet(path); return t == null ? 1 : t.columns(); }
    private int count(String path) { TileManager.Tileset t = sheet(path); return t == null ? 0 : t.tileCount(); }

    /** The kinds of rock this map has the tiles for. */
    List<EditorPanel.Item> looks() {
        List<EditorPanel.Item> out = new ArrayList<>();
        for (Look l : Cliffs.looks()) {
            int first = firstGid(l.sheet());
            if (first > 0) out.add(new EditorPanel.Item(l.name(), "Cliff", String.valueOf(first + l.sample()[1] * columns(l.sheet()) + l.sample()[0]), l.id(), false));
        }
        return out;
    }

    private Look look() {
        EditorPanel.Item it = editor.cliffItem();
        return it == null ? null : Cliffs.look(it.value());
    }

    // ── Settings ─────────────────────────────────────────────────────────────

    void addSettings(List<MapEditor.Setting> out) {
        Look look = look();
        Cliff c = cliffs.byId(chosen);
        out.add(new MapEditor.Setting("Draw", WAYS[way], d -> { points.clear(); chosen = 0; way = Math.floorMod(way + d, 4); }));
        if (way == STAIRS) {
            out.add(new MapEditor.Setting("Width", stairWidth + " tiles", d -> stairWidth = Math.max(2, Math.min(6, stairWidth + d * 2))));
            out.add(new MapEditor.Setting("Stairs", stairName(look), d -> stairKind += d));
            return;
        }
        int tall = look.height(c != null ? c.height() : height);
        out.add(new MapEditor.Setting("Height", look.max() == 0 ? "Low bank" : tall == 1 ? "1 tile" : tall + " tiles", this::higher));
        out.add(new MapEditor.Setting("Width", width == 1 ? "1 tile" : width + " tiles", this::widen));
        out.add(new MapEditor.Setting("Edges", EDGES[c != null ? c.edges() : edges], d -> {
            edges = Math.floorMod((c != null ? c.edges() : edges) + d, 3);
            alter(b -> new Cliff(b.id(), b.room(), b.look(), b.height(), edges, b.shadow(), b.jump(), b.dark(), b.cells(), b.stairs(), b.shift()));
        }));
        if (way == WALL) out.add(new MapEditor.Setting("Line", curve ? "Curve" : "Straight", d -> curve = !curve));
        if (way == ROOM) {
            boolean is = c != null ? c.dark() : isDark();
            out.add(new MapEditor.Setting("Around", is ? "All rock" : "Only wall", d -> {
                dark = !is;
                alter(b -> new Cliff(b.id(), b.room(), b.look(), b.height(), b.edges(), b.shadow(), b.jump(), !is, b.cells(), b.stairs(), b.shift()));
            }));
        }
        if (!look.shaded()) {
            boolean is = c != null ? c.shadow() : shadow;
            out.add(new MapEditor.Setting("Shadow", is ? "On" : "Off", d -> {
                shadow = !is;
                alter(b -> new Cliff(b.id(), b.room(), b.look(), b.height(), b.edges(), !is, b.jump(), b.dark(), b.cells(), b.stairs(), b.shift()));
            }));
        }
        if (way != ROOM && look.max() > 0) {
            boolean is = c != null ? c.jump() : jump;
            out.add(new MapEditor.Setting("Jump", is ? "Yes" : "No", d -> {
                jump = !is;
                alter(b -> new Cliff(b.id(), b.room(), b.look(), b.height(), b.edges(), b.shadow(), !is, b.dark(), b.cells(), b.stairs(), b.shift()));
            }));
        }
    }

    private String stairName(Look look) { return look.ways().isEmpty() ? "None" : look.ways().get(Math.floorMod(stairKind, look.ways().size())).name(); }

    private boolean isDark() {
        if (dark != null) return dark;
        for (Cliff c : cliffs.all) if (c.room()) return c.dark();
        int walls = 0;
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            if (!isHandmade(l)) continue;
            for (int[] col : gp.tileM.mapLayers.get(l)) for (int gid : col) if (gid != 0) walls++;
        }
        return walls < 20;
    }

    /** A layer with walls that were put there one by one. */
    private boolean isHandmade(int l) { return gp.tileM.layerNames.get(l).toLowerCase().contains("wall"); }

    void widen(int dir) {
        if (way == STAIRS) stairWidth = Math.max(2, Math.min(6, stairWidth + dir * 2));
        else width = Math.max(1, Math.min(WIDEST, width + dir));
    }

    void higher(int dir) {
        Look look = look();
        if (look == null || way == STAIRS) return;
        Cliff c = cliffs.byId(chosen);
        int to = look.height(look.height(c != null ? c.height() : height) + dir);
        Cliffs next = c == null || to == look.height(c.height()) ? null : cliffs.withHeight(chosen, to);
        if (c != null && next == null) {
            if (to != look.height(c.height())) editor.say("No room for a higher top");
            return;
        }
        height = to;
        if (c == null) return;
        MapEditor.Edit e = new MapEditor.Edit();
        if (standsOn(c)) editor.say("The top moved. Things on it stayed");
        set(e, next);
        finish(e, chosen);
        editor.finish(e);
    }

    /** Something of yours is on the top of this hill. */
    private boolean standsOn(Cliff c) {
        if (c.room()) return false;
        CliffShape s = cliffs.shape(c);
        int t = gp.tileSize;
        for (MapEditor.Placed p : editor.objects) if (p.live != null && s.isInside(p.live.getCenterX() / t, (p.live.worldY + t - 6) / t)) return true;
        return false;
    }

    /** Another kind of rock was chosen in the menu. */
    void onLookChanged() {
        Look look = look();
        if (look != null) alter(b -> new Cliff(b.id(), b.room(), look.id(), b.height(), b.edges(), b.shadow(), b.jump(), b.dark(), b.cells(), b.stairs(), b.shift()));
    }

    private void alter(java.util.function.UnaryOperator<Cliff> how) {
        Cliff c = cliffs.byId(chosen);
        if (c == null) return;
        MapEditor.Edit e = new MapEditor.Edit();
        set(e, cliffs.with(how.apply(c)));
        finish(e, chosen);
        editor.finish(e);
    }

    private void choose(Cliff c) {
        chosen = c.id();
        way = c.room() ? ROOM : way == WALL ? WALL : HILL;
        height = c.height();
        edges = c.edges();
        shadow = c.shadow();
        jump = c.jump();
        editor.chooseCliffItem(c.look());
    }

    boolean letGo() {
        boolean had = chosen != 0 || !points.isEmpty();
        chosen = 0;
        points.clear();
        return had;
    }

    // ── Changing the map ─────────────────────────────────────────────────────

    /** Lay the tiles of these cliffs instead of those there are now. A tile that somebody has changed since then stays. */
    private void set(MapEditor.Edit e, Cliffs next) {
        if (next.all.equals(cliffs.all)) return;
        Map<Integer, int[]> now = made(next);
        int under = layer(Cliffs.UNDER), over = layer(Cliffs.OVER);
        if (under < 0 || over < 0) {
            if (under < 0) under = gp.tileM.addLayer(Cliffs.UNDER);
            if (over < 0) over = gp.tileM.addLayer(Cliffs.OVER);
            editor.layers.grow();
        }
        Set<Integer> cells = new LinkedHashSet<>(tiles.keySet());
        cells.addAll(now.keySet());
        for (int i : cells) {
            int[] a = tiles.getOrDefault(i, NONE), b = now.getOrDefault(i, NONE);
            int col = i % next.cols, row = i / next.cols;
            if (a[0] != b[0] && gp.tileM.getRawGid(under, col, row) == a[0]) editor.change(e, under, col, row, b[0]);
            if (a[1] != b[1] && gp.tileM.getRawGid(over, col, row) == a[1]) editor.change(e, over, col, row, b[1]);
        }
        if (e.cliffsBefore == null) e.cliffsBefore = cliffs;
        e.cliffsAfter = next;
        show(next, now);
    }
    private static final int[] NONE = { 0, 0 };

    private void show(Cliffs next, Map<Integer, int[]> its) {
        cliffs = next;
        tiles = its;
        gp.cliffs = next;
        if (cliffs.byId(chosen) == null) chosen = 0;
    }

    /** Undo and redo: the tiles and walls are already back. */
    void put(Cliffs those) { show(those, made(those)); }

    private int layer(String name) { return gp.tileM.layerNames.lastIndexOf(name); }

    /** What blocks, after the last tile of a step; and a word if something is not as one would like it. */
    private void finish(MapEditor.Edit e, int id) {
        if (e.cliffsBefore == null) return;
        Set<Integer> touched = new HashSet<>();
        boolean rooms = false;
        for (Cliffs of : List.of(e.cliffsBefore, cliffs)) for (Cliff c : of.all) {
            if (e.cliffsBefore.byId(c.id()) == cliffs.byId(c.id())) continue;
            touched.add(c.id());
            rooms |= c.room();
        }
        if (rooms) for (Cliff c : cliffs.all) if (c.room()) touched.add(c.id()); // where one ends another may begin
        for (MapEditor.Wall w : new ArrayList<>(editor.walls)) {
            String name = w.element.getAttribute("name");
            if (!name.startsWith(Cliffs.BLOCK + " ") || !touched.contains(number(name.substring(Cliffs.BLOCK.length() + 1)))) continue;
            editor.walls.remove(w);
            if (!e.wallsAdded.remove(w)) e.wallsRemoved.add(w);
        }
        double k = gp.tileM.getMapTileSize() / 32.0;
        for (Cliff c : cliffs.all) {
            if (!touched.contains(c.id())) continue;
            for (int[] b : cliffs.shape(c).blocks(cliffs)) {
                String w = editor.written(b[2] * k), h = editor.written(b[3] * k);
                // As a polygon, like the hand-drawn ones: a light in a cave does not throw a hard shadow from it.
                String block = "<object id=\"0\" name=\"" + Cliffs.BLOCK + " " + c.id() + "\" x=\"" + editor.written(b[0] * k) + "\" y=\"" + editor.written(b[1] * k)
                    + "\"><polygon points=\"0,0 " + w + ",0 " + w + "," + h + " 0," + h + "\"/></object>";
                try {
                    MapEditor.Wall wall = new MapEditor.Wall(block);
                    editor.walls.add(wall);
                    e.wallsAdded.add(wall);
                } catch (IOException ex) {
                    editor.say("Could not block: " + ex.getMessage());
                }
            }
        }
        Cliff c = cliffs.byId(id);
        String word = c == null ? null : trouble(c);
        if (word != null) editor.say(word);
    }

    private static int number(String s) {
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return -1; }
    }

    /** What may look wrong about this one, or null. */
    private String trouble(Cliff c) {
        CliffShape s = cliffs.shape(c);
        int[] a = s.area();
        for (Cliff below : cliffs.all) {
            if (below == c) break;
            if (below.room() || c.room()) continue;
            CliffShape b = cliffs.shape(below);
            boolean on = false, off = false;
            for (int r = a[1]; r < a[3]; r++) for (int x = a[0]; x < a[2]; x++) {
                boolean mine = s.isTop(x, r) || s.face(x, r) > 0;
                if (!mine) continue;
                on |= b.isTop(x, r);
                off |= !b.isTop(x, r);
            }
            if (on && off) return "The hill below is too small for this one";
        }
        for (int r = a[1]; r < a[3]; r++) for (int x = a[0]; x < a[2]; x++) if (tiles.containsKey(r * cliffs.cols + x) && isTaken(x, r)) return "There are walls of yours in the way";
        for (Stair t : c.stairs()) if (s.edgeOf(t) < 0) return "A stair has no straight edge any more";
        return null;
    }

    private boolean isTaken(int col, int row) {
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) if (isHandmade(l) && gp.tileM.mapLayers.get(l)[col][row] != 0) return true;
        return false;
    }

    // ── The mouse ────────────────────────────────────────────────────────────

    /** @return false if there is nothing to drag */
    boolean press(MapEditor.Edit e, int wx, int wy, boolean left) {
        Look look = look();
        if (look == null) {
            editor.say("This map has no cliff tiles");
            return false;
        }
        if (way == WALL && (left || !points.isEmpty())) {
            if (left) point(wx, wy); else points.remove(points.size() - 1);
            return false;
        }
        int col = Math.floorDiv(wx, gp.tileSize), row = Math.floorDiv(wy, gp.tileSize);
        this.left = left;
        painting = false;
        target = 0;
        dabbed = "";
        downX = wx;
        downY = wy;
        clicked = cliffs.at(col, row);
        if (way == STAIRS || !left && stairAt(col, row) != null) {
            if (left) addStair(e, col, row); else removeStair(e, col, row);
            return false;
        }
        if (!left) {
            Cliff c = clicked;
            if (c == null) for (Cliff r : cliffs.all) if (r.room() && r.cells().get(row * cliffs.cols + col)) c = r; // the floor of a room
            if (c == null) return false;
            target = c.id();
        }
        return true;
    }

    void drag(MapEditor.Edit e, int wx, int wy) {
        boolean moved = Math.hypot(wx - downX, wy - downY) >= gp.tileSize / 2.0;
        if (!painting) {
            if (left && clicked != null && !moved) return; // perhaps only a click to choose it
            painting = true;
            if (left) target = goesOn(downX, downY);
        }
        List<int[]> cells = brush(wx, wy);
        StringBuilder key = new StringBuilder();
        for (int[] c : cells) key.append(c[0]).append(',').append(c[1]).append(' ');
        if (key.toString().equals(dabbed)) return;
        dabbed = key.toString();
        Cliffs next = left ? painted(target, cells) : erased(target, cells);
        if (next == null) return;
        if (left && target == 0) target = next.all.get(next.all.size() - 1).id();
        set(e, next);
    }

    void release(MapEditor.Edit e) {
        if (left && !painting) {
            if (clicked != null) choose(clicked);
        } else if (left) {
            Cliff c = cliffs.byId(target);
            if (c != null) {
                target = joined(e, c.id());
                choose(cliffs.byId(target));
            }
        } else if (cliffs.byId(target) != null) {
            chosen = target;
        }
        finish(e, target);
    }

    /** The cells under the round brush. */
    private List<int[]> brush(double wx, double wy) {
        int w = width, ts = gp.tileSize;
        double cx = w % 2 == 1 ? Math.floor(wx / ts) : Math.rint(wx / ts) - 0.5, cy = w % 2 == 1 ? Math.floor(wy / ts) : Math.rint(wy / ts) - 0.5;
        List<int[]> out = new ArrayList<>();
        for (int r = (int) Math.floor(cy - w / 2.0); r <= cy + w / 2.0; r++) for (int c = (int) Math.floor(cx - w / 2.0); c <= cx + w / 2.0; c++) {
            if ((c - cx) * (c - cx) + (r - cy) * (r - cy) <= w * w / 4.0 + 0.01 && editor.inMap(c, r)) out.add(new int[] { c, r });
        }
        return out;
    }

    /**
     * The cliff that gets bigger when one paints from here, or 0 for a new one: the chosen one or one that looks the same, if the
     * brush touches it. From the middle of a hill a new one starts that stands on it.
     */
    private int goesOn(int wx, int wy) {
        Look look = look();
        int col = Math.floorDiv(wx, gp.tileSize), row = Math.floorDiv(wy, gp.tileSize);
        Cliff best = null;
        for (Cliff c : cliffs.all) {
            if (c.room() != (way == ROOM)) continue;
            boolean same = c.id() == chosen || c.look().equals(look.id()) && c.kind().height(c.height()) == look.height(height);
            if (!same || !touches(c, brush(wx, wy))) continue;
            if (!c.room() && cliffs.shape(c).isInside(col, row)) {
                best = null; // and nothing below it either
                continue;
            }
            if (best == null || best.id() != chosen) best = c;
        }
        return best == null ? 0 : best.id();
    }

    private boolean touches(Cliff c, List<int[]> cells) {
        CliffShape s = cliffs.shape(c);
        for (int[] at : cells) for (int[] d : new int[][] { { 0, 0 }, { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
            int x = at[0] + d[0], y = at[1] + d[1];
            if (editor.inMap(x, y) && (c.room() ? c.cells().get(y * cliffs.cols + x) : s.isTop(x, y))) return true;
        }
        return false;
    }

    /** The same cliffs with these cells painted. */
    private Cliffs painted(int id, List<int[]> cells) {
        Look look = look();
        Cliff c = cliffs.byId(id);
        BitSet all = c == null ? new BitSet() : (BitSet) c.cells().clone();
        for (int[] at : cells) all.set(at[1] * cliffs.cols + at[0]);
        if (all.isEmpty()) return null;
        if (c == null) c = new Cliff(cliffs.nextId(), way == ROOM, look.id(), look.height(height), edges, shadow, jump, isDark(), all, List.of());
        return cliffs.with(c.withCells(all));
    }

    /** The same with these cells taken away from this one. A ridge that gets too thin for the tiles goes too. */
    private Cliffs erased(int id, List<int[]> cells) {
        Cliff c = cliffs.byId(id);
        if (c == null) return null;
        int cols = cliffs.cols;
        CliffShape s = cliffs.shape(c);
        BitSet left = (BitSet) c.cells().clone();
        if (!c.room() && c.edges() == 0) { // what grew by itself can be cut off as well
            int[] a = s.area();
            for (int r = a[1]; r < a[3]; r++) for (int x = a[0]; x < a[2]; x++) if (s.isTop(x, r)) left.set(r * cols + x);
        }
        for (int[] at : cells) left.clear(at[1] * cols + at[0]);
        if (!c.room()) left = CliffShape.thick(left, cols, cliffs.rows);
        return cliffs.with(c.withCells(left));
    }

    /** Hills that look the same, stand on the same ground and touch now become one, and so do rooms. Returns the id it has then. */
    private int joined(MapEditor.Edit e, int id) {
        Cliffs next = joined(cliffs, id);
        int left = next.byId(id) != null ? id : lastJoined;
        if (next != cliffs) set(e, next);
        return left;
    }
    private int lastJoined;

    private Cliffs joined(Cliffs of, int id) {
        lastJoined = id;
        for (boolean again = true; again; ) {
            again = false;
            Cliff c = of.byId(lastJoined);
            if (c == null) return of;
            for (Cliff o : of.all) {
                if (o.id() == c.id() || o.room() != c.room() || !o.look().equals(c.look()) || o.height() != c.height() || o.edges() != c.edges()
                    || !touch(of, o, c) || of.ground(o) != of.ground(c)) continue;
                BitSet both = (BitSet) o.cells().clone();
                both.or(c.cells());
                List<Stair> stairs = new ArrayList<>(o.stairs());
                stairs.addAll(c.stairs());
                of = of.without(c.id()).with(o.withCells(both).withStairs(stairs));
                lastJoined = o.id();
                again = true;
                break;
            }
        }
        return of;
    }

    private static boolean touch(Cliffs of, Cliff a, Cliff b) {
        for (int i = a.cells().nextSetBit(0); i >= 0; i = a.cells().nextSetBit(i + 1)) {
            int x = i % of.cols;
            if (b.cells().get(i) || x + 1 < of.cols && b.cells().get(i + 1) || x > 0 && b.cells().get(i - 1) || b.cells().get(i + of.cols) || i >= of.cols && b.cells().get(i - of.cols)) return true;
        }
        return false;
    }

    /** Which cliff the preview has painted: the one that is not the same as now. */
    private int idAfter(Cliffs next) {
        for (Cliff c : next.all) if (cliffs.byId(c.id()) != c) return c.id();
        return 0;
    }

    // ── A long wall ──────────────────────────────────────────────────────────

    boolean isDrawing() { return !points.isEmpty(); }

    private double[] place(int wx, int wy) {
        return points.isEmpty() || curve || !MapEditor.shiftDown() ? new double[] { wx, wy } : PathTool.straight(points.get(points.size() - 1), wx, wy);
    }

    private void point(int wx, int wy) {
        double[] at = place(wx, wy), last = points.isEmpty() ? null : points.get(points.size() - 1);
        if (last != null && Math.hypot(at[0] - last[0], at[1] - last[1]) < gp.tileSize / 2.0) {
            if (points.size() > 1) keep();
            return;
        }
        points.add(at);
    }

    void takeBack() { if (!points.isEmpty()) points.remove(points.size() - 1); }

    void keep() {
        if (points.isEmpty() || look() == null) return;
        MapEditor.Edit e = new MapEditor.Edit();
        chosen = 0;
        target = cliffs.nextId();
        Cliffs next = painted(0, along(points));
        points.clear();
        if (next == null) return;
        set(e, next);
        target = joined(e, target);
        choose(cliffs.byId(target));
        finish(e, target);
        editor.finish(e);
    }

    private List<int[]> along(List<double[]> way) {
        List<int[]> out = new ArrayList<>();
        BitSet has = new BitSet();
        for (double[] p : PathTool.follow(way, curve, gp.tileSize / 4.0)) for (int[] c : brush(p[0], p[1])) {
            int i = c[1] * cliffs.cols + c[0];
            if (!has.get(i)) out.add(c);
            has.set(i);
        }
        return out;
    }

    // ── Stairs ───────────────────────────────────────────────────────────────

    private Cliff ownerOf(Stair s) {
        for (Cliff c : cliffs.all) if (c.stairs().contains(s)) return c;
        return null;
    }

    private Stair stairAt(int col, int row) {
        for (Cliff c : cliffs.all) for (Stair s : c.stairs()) if (cliffs.shape(c).isOnStair(s, col, row)) return s;
        return null;
    }

    /** The same cliffs with a stair here, or null if none fits. */
    private Cliffs withStair(int col, int row) {
        Cliff c = cliffs.at(col, row);
        if (c == null || stairAt(col, row) != null || c.kind().ways().isEmpty()) return null;
        Stair s = cliffs.shape(c).stairAt(col, row, stairWidth, stairName(c.kind()));
        if (s == null) return null;
        for (int x = s.col(); x < s.col() + s.wide(); x++) if (stairAt(x, row) != null) return null;
        List<Stair> more = new ArrayList<>(c.stairs());
        more.add(s);
        Cliffs next = cliffs.with(c.withStairs(more));
        CliffShape then = next.shape(next.byId(c.id()));
        for (Stair t : more) if (then.edgeOf(t) < 0) return null; // very uneven edges can close in on it
        return next;
    }

    private void addStair(MapEditor.Edit e, int col, int row) {
        Cliff c = cliffs.at(col, row);
        Cliffs next = withStair(col, row);
        if (next == null) {
            editor.say(c == null ? "Click on the face of a cliff" : stairAt(col, row) != null ? "There is one already. Right click removes it" : c.kind().ways().isEmpty()
                ? c.kind().name() + " has no tiles for stairs" : "It needs a straight edge of " + (stairWidth + 2) + " tiles");
            return;
        }
        set(e, next);
        finish(e, c.id());
    }

    private void removeStair(MapEditor.Edit e, int col, int row) {
        Stair s = stairAt(col, row);
        if (s == null) return;
        Cliff c = ownerOf(s);
        List<Stair> less = new ArrayList<>(c.stairs());
        less.remove(s);
        set(e, cliffs.with(c.withStairs(less)));
        finish(e, c.id());
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    void draw(GdxRenderer g2, int wx, int wy, boolean onMap, boolean busy) {
        Look look = look();
        if (look == null) return;
        Cliff c = cliffs.byId(busy ? target : chosen);
        if (c != null) frame(g2, c, left || !busy ? PixelUi.GOLD : PixelUi.RED);
        if (busy || !onMap && points.isEmpty()) return;

        int ts = gp.tileSize, col = Math.floorDiv(wx, ts), row = Math.floorDiv(wy, ts);
        List<int[]> cells = List.of();
        StringBuilder key = new StringBuilder(look.id()).append(way).append(' ').append(look.height(height)).append(width).append(edges).append(curve).append(isDark()).append(chosen).append(stairWidth)
            .append(stairName(look)).append(editor.tileEdits()).append(' ');
        if (way == STAIRS) {
            if (!editor.inMap(col, row)) return;
            key.append(col).append(',').append(row);
        } else if (way == WALL) {
            List<double[]> line = new ArrayList<>(points);
            if (onMap) line.add(place(wx, wy));
            cells = along(line);
        } else {
            cells = brush(wx, wy);
        }
        for (int[] at : cells) key.append(at[0]).append(',').append(at[1]).append(' ');
        if (!key.toString().equals(shownKey)) {
            shownKey = key.toString();
            Cliffs next = way == STAIRS ? withStair(col, row) : cells.isEmpty() ? null : painted(way == WALL ? 0 : goesOn(wx, wy), cells);
            if (next != null && way != STAIRS) next = joined(next, idAfter(next));
            shown = next == null ? Map.of() : made(next);
            shownStairs = next != null;
        }
        boolean choosing = way != STAIRS && way != WALL && cliffs.at(col, row) != null;
        if (way == STAIRS && !shownStairs) {
            Cliff on = cliffs.at(col, row);
            Stair there = stairAt(col, row);
            if (there != null) {
                List<int[]> its = new ArrayList<>();
                CliffShape s = cliffs.shape(ownerOf(there));
                int[] a = s.area();
                for (int r = a[1]; r < a[3]; r++) for (int x = there.col(); x < there.col() + there.wide(); x++) if (s.isOnStair(there, x, r)) its.add(new int[] { x, r });
                editor.outline(g2, its, 0, 0, Color.WHITE, CLEAR);
            } else if (on != null) editor.frame(g2, new gfx.geom.Rect(col * ts, row * ts, ts, ts), PixelUi.RED);
        } else if (!choosing) {
            for (Map.Entry<Integer, int[]> t : shown.entrySet()) {
                int i = t.getKey(), x = editor.sx(i % cliffs.cols * ts), y = editor.sy(i / cliffs.cols * ts);
                if (x + ts < 0 || y + ts < 0 || x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom || Arrays.equals(t.getValue(), tiles.get(i))) continue;
                g2.setAlpha(0.8f);
                for (int gid : t.getValue()) {
                    tile.Tile pic = gid == 0 ? null : gp.tileM.getTileByGID(gid);
                    if (pic != null && pic.image != null) g2.drawImage(pic.image, x, y - pic.drawOffsetY);
                }
                g2.setAlpha(1f);
                if (!isTaken(i % cliffs.cols, i / cliffs.cols)) continue;
                g2.setColor(OFF);
                g2.fillRect(x, y, ts, ts);
            }
        }
        if (choosing) frame(g2, cliffs.at(col, row), Color.WHITE);
        if (!cells.isEmpty()) editor.outline(g2, cells, 0, 0, PixelUi.GOLD, CLEAR);
        PathTool.dots(g2, editor, points, 0, 0);
    }

    private void frame(GdxRenderer g2, Cliff c, Color color) {
        CliffShape s = cliffs.shape(c);
        int[] a = s.area();
        List<int[]> cells = new ArrayList<>();
        for (int r = a[1]; r < a[3]; r++) for (int x = a[0]; x < a[2]; x++) {
            if (c.room() ? !s.isTop(x, r) : s.isTop(x, r) || s.face(x, r) > 0) cells.add(new int[] { x, r });
        }
        editor.outline(g2, cells, 0, 0, color, CLEAR);
    }

    String[] hints() {
        return switch (way) {
            case HILL -> new String[] { "Paint a hill, or click one", "Cut off" };
            case ROOM -> new String[] { "Paint the floor", "Fill up again" };
            case WALL -> new String[] { points.isEmpty() ? "First point" : "Next point", points.isEmpty() ? "Cut off" : "Take back" };
            default -> new String[] { "Put stairs on a face", "Remove" };
        };
    }

    String target() {
        if (!points.isEmpty()) return "Enter: keep   Esc: away";
        Cliff c = cliffs.byId(chosen);
        return c == null ? null : "Settings change this " + (c.room() ? "room" : "cliff") + ". Esc: new";
    }

    // For tests
    void test(int way, int height, int width, int edges) {
        this.way = way;
        this.height = height;
        this.width = width;
        this.edges = edges;
    }
    int chosen() { return chosen; }
}
