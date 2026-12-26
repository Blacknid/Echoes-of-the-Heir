package map;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import util.ResourceCache;

/**
 * The cliffs of one map: hills with a height, and rooms cut into the rock. The map editor draws them and {@link CliffShape} picks their
 * tiles; the tiles and what blocks are in the .tmx like everything else. What is here is only the drawing itself, so that it can be
 * changed later, and so that the game knows how high an edge is. It lies beside the map as {@code <map>.cliffs}.
 *
 * <p>Nothing in here changes once it is made: a change makes a new one, which is what makes undo simple.
 */
public final class Cliffs {

    public static final int HIGHEST = 8;
    /** Names of the layers the tiles are on, and what the blocking shapes are called. */
    public static final String UNDER = "Cliffs_under", OVER = "Cliffs", BLOCK = "cliff";

    // ── How cliffs look: res/data/cliffs.json ────────────────────────────────

    /** Steps or vines on a face; {@code tiles} are pairs of places in the sheet. */
    public record Way(String name, String sheet, Map<String, int[][]> tiles) {}

    /**
     * One kind of rock. {@code tiles}: for each place on a cliff the tiles that fit there, as {column, row} of the sheet.
     * @param foot   so many of 32 pixels of the lowest tile are rock
     * @param fill   the top is covered with this rock's own ground; otherwise one sees what lies there
     * @param shaded its tiles have a shadow at the foot already
     * @param across places whose tiles go on in the next one to the right, by the array in {@code tiles}; the tiles of all others are mixed
     */
    public record Look(String id, String name, String sheet, int foot, boolean fill, boolean shaded, int max, Map<String, int[][]> tiles, List<Way> ways, Set<int[][]> across) {
        int[][] of(String... wanted) {
            for (String w : wanted) if (tiles.containsKey(w)) return tiles.get(w);
            return null;
        }
        public boolean has(String place) { return tiles.containsKey(place); }
        /** A tile to show in a menu. */
        public int[] sample() { return of("s")[0]; }
        /** The least rows of face. Zero if it only has a low bank. */
        public int least() { return Math.min(1, max); }
        public int height(int wanted) { return Math.max(least(), Math.min(max, wanted)); }
    }

    private static List<Look> looks;

    public static synchronized List<Look> looks() {
        if (looks != null) return looks;
        List<Look> out = new ArrayList<>();
        try (InputStream in = ResourceCache.openClasspathStream("/res/data/cliffs.json")) {
            for (JsonValue l = new JsonReader().parse(in).get("looks").child; l != null; l = l.next) {
                List<Way> ways = new ArrayList<>();
                String sheet = l.getString("sheet");
                if (l.get("stairs") != null) for (JsonValue s = l.get("stairs").child; s != null; s = s.next) {
                    Map<String, int[][]> tiles = new HashMap<>();
                    for (JsonValue v = s.child; v != null; v = v.next) if (!v.name.equals("name") && !v.name.equals("sheet")) tiles.put(v.name, places(v.asString()));
                    ways.add(new Way(s.getString("name"), s.getString("sheet", sheet), tiles));
                }
                Map<String, int[][]> tiles = new HashMap<>();
                for (JsonValue v = l.get("tiles").child; v != null; v = v.next) tiles.put(v.name, places(v.asString()));
                Set<int[][]> across = Collections.newSetFromMap(new IdentityHashMap<>());
                for (String place : l.getString("across", "").split("\\s+")) if (tiles.containsKey(place)) across.add(tiles.get(place));
                out.add(new Look(l.getString("id"), l.getString("name"), sheet, l.getInt("foot", 16), l.getBoolean("fill", false), l.getBoolean("shaded", false),
                    Math.min(HIGHEST, l.getInt("max", HIGHEST)), tiles, List.copyOf(ways), across));
            }
        } catch (Exception e) {
            System.out.println("[Cliffs] cannot read /res/data/cliffs.json: " + e);
        }
        return looks = List.copyOf(out);
    }

    /** Whether this tile is only what grows at the foot of a wall ({@code below}): the ground in that cell is as free as any. */
    public static boolean isGrowth(String source, int index, int columns) {
        for (Look l : looks()) {
            int[][] below = source.endsWith(l.sheet) ? l.of("below") : null;
            if (below != null) for (int[] at : below) if (at[1] * columns + at[0] == index) return true;
        }
        return false;
    }

    private static int[][] places(String text) {
        String[] parts = text.trim().split("\\s+");
        int[][] out = new int[parts.length][];
        for (int i = 0; i < parts.length; i++) {
            String[] at = parts[i].split(",");
            out[i] = new int[] { Integer.parseInt(at[0]), Integer.parseInt(at[1]) };
        }
        return out;
    }

    public static Look look(String id) {
        for (Look l : looks()) if (l.id.equals(id)) return l;
        return null;
    }

    // ── One cliff ────────────────────────────────────────────────────────────

    /** Steps from the top to the foot. {@code row} is the row of the edge it was put on; it follows if that moves a little. */
    public record Stair(int col, int row, int wide, String way) {}

    /**
     * @param room   {@code cells} is the floor of a room, with rock around it. Otherwise they are the top of a hill.
     * @param edges  0 straight, 1 soft, 2 wild
     * @param dark   a room: everything outside is rock, not only the wall
     * @param cells  what was painted: bit = row * columns of the map + column
     * @param shift  so many rows the top has moved up since it was painted: its uneven edges stay the same
     */
    public record Cliff(int id, boolean room, String look, int height, int edges, boolean shadow, boolean jump, boolean dark, BitSet cells, List<Stair> stairs, int shift) {
        public Cliff(int id, boolean room, String look, int height, int edges, boolean shadow, boolean jump, boolean dark, BitSet cells, List<Stair> stairs) {
            this(id, room, look, height, edges, shadow, jump, dark, cells, stairs, 0);
        }
        public Cliff withCells(BitSet c) { return new Cliff(id, room, look, height, edges, shadow, jump, dark, c, stairs, shift); }
        public Cliff withStairs(List<Stair> s) { return new Cliff(id, room, look, height, edges, shadow, jump, dark, cells, List.copyOf(s), shift); }
        /** Its top, with the stairs, so many rows further up the map. There has to be room. */
        Cliff movedUp(int by, int cols) {
            BitSet c = new BitSet();
            for (int i = cells.nextSetBit(0); i >= 0; i = cells.nextSetBit(i + 1)) c.set(i - by * cols);
            return new Cliff(id, room, look, height, edges, shadow, jump, dark, c, stairs.stream().map(s -> new Stair(s.col, s.row - by, s.wide, s.way)).toList(), shift + by);
        }
        public Look kind() { return Cliffs.look(look); }
    }

    public final int cols, rows;
    /** In the order they stand on each other. */
    public final List<Cliff> all;
    private final Map<Integer, CliffShape> shapes = new HashMap<>();

    private Cliffs(int cols, int rows, List<Cliff> all) {
        this.cols = cols;
        this.rows = rows;
        this.all = all;
    }

    public static Cliffs none(int cols, int rows) { return new Cliffs(cols, rows, List.of()); }

    public boolean isEmpty() { return all.isEmpty(); }

    public Cliff byId(int id) {
        for (Cliff c : all) if (c.id == id) return c;
        return null;
    }

    public int nextId() { return all.stream().mapToInt(Cliff::id).max().orElse(0) + 1; }

    /** The same with this one instead of the one that has its id, or added on top. One without any cells is gone. */
    public Cliffs with(Cliff now) {
        List<Cliff> list = new ArrayList<>(all);
        int at = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == now.id) at = i;
        if (now.cells.isEmpty()) {
            if (at >= 0) list.remove(at);
        } else if (at >= 0) {
            list.set(at, now);
        } else {
            list.add(now);
        }
        Cliffs out = new Cliffs(cols, rows, List.copyOf(list));
        shapes.forEach((id, s) -> { if (id != now.id && out.byId(id) != null) out.shapes.put(id, s); });
        return out;
    }

    public Cliffs without(int id) {
        Cliff c = byId(id);
        return c == null ? this : with(c.withCells(new BitSet()));
    }

    /** The finished form of a cliff: worked out once. */
    public CliffShape shape(Cliff c) {
        CliffShape s = shapes.get(c.id);
        if (s == null || s.cliff != c) shapes.put(c.id, s = new CliffShape(c, cols, rows));
        return s;
    }

    /** The topmost one that has its top (or in a room its rock wall), face or foot here, or null. */
    public Cliff at(int col, int row) {
        if (col < 0 || row < 0 || col >= cols || row >= rows) return null;
        for (int i = all.size() - 1; i >= 0; i--) if (shape(all.get(i)).covers(col, row)) return all.get(i);
        return null;
    }

    /** The topmost one whose top or face is here: what one stands on, or behind. Rooms only count with their wall. */
    public Cliff under(int col, int row) {
        for (int i = all.size() - 1; i >= 0; i--) {
            CliffShape s = shape(all.get(i));
            if (s.cliff.room() ? s.face(col, row) > 0 && s.covers(col, row) : s.covers(col, row)) return s.cliff;
        }
        return null;
    }

    /** The hill somebody with the middle of their feet here is up on, or null: on the level ground, also right at the foot of a hill, or on stairs. */
    public Cliff upOn(int x, int y, int tileSize) {
        if (isStair(x / tileSize, y / tileSize)) return null;
        for (int i = all.size() - 1; i >= 0; i--) if (shape(all.get(i)).isUpOn(x * 32 / tileSize, y * 32 / tileSize)) return all.get(i);
        return null;
    }

    /** The id of the hill this one stands on, or 0 if it stands on the ground. */
    public int ground(Cliff c) {
        int on = 0;
        if (c.room) return on;
        for (Cliff o : all) {
            if (o == c) break;
            if (o.room) continue;
            CliffShape s = shape(o);
            for (int i = c.cells.nextSetBit(0); i >= 0; i = c.cells.nextSetBit(i + 1)) if (s.isInside(i % cols, i / cols)) {
                on = o.id;
                break;
            }
        }
        return on;
    }

    /**
     * The same with another height for this hill. Its foot stays where it is: the top moves, and with it the hills that stand on it.
     * A room keeps its floor. Null if the map ends before that.
     */
    public Cliffs withHeight(int id, int height) {
        Cliff c = byId(id);
        int by = c.room ? 0 : c.kind().height(height) - c.kind().height(c.height);
        Cliff now = new Cliff(id, c.room, c.look, height, c.edges, c.shadow, c.jump, c.dark, c.cells, c.stairs, c.shift);
        if (by == 0) return with(now);
        Cliffs out = this;
        for (Cliff o : all) {
            Cliff on = o;
            while (on != null && on.id != id) on = byId(ground(on));
            if (on == null || o.room) continue;
            int[] a = shape(o).area();
            if (a[1] - by < 0 || o.cells.previousSetBit(o.cells.length()) - by * cols >= cols * rows) return null;
            out = out.with((o.id == id ? now : o).movedUp(by, cols));
        }
        return out;
    }

    /** Of the top above the level ground, with all hills it stands on; 0 for a room. */
    public int total(Cliff c) {
        int sum = 0;
        while (c != null && !c.room) {
            sum += c.kind().height(c.height);
            c = byId(ground(c));
        }
        return sum;
    }

    public boolean isStair(int col, int row) {
        for (Cliff c : all) for (Stair s : c.stairs) if (shape(c).isOnStair(s, col, row)) return true;
        return false;
    }

    // ── All tiles ────────────────────────────────────────────────────────────

    /**
     * The tiles of all cliffs: for each cell {under, over}; key = row * cols + col.
     * @param firstGid of a sheet in this map, or 0 if the map does not have it
     * @param count    so many tiles of it the map knows; the sheet may have got more since
     */
    public Map<Integer, int[]> tiles(ToIntFunction<String> firstGid, ToIntFunction<String> columns, ToIntFunction<String> count) {
        Map<Integer, int[]> out = new LinkedHashMap<>();
        Sheets sheets = new Sheets(firstGid, columns, count);
        for (Cliff c : all) if (c.room && c.dark) shape(c).darkness(this, out, sheets);
        for (Cliff c : all) shape(c).tiles(this, out, sheets);
        return out;
    }

    public Map<Integer, int[]> tiles(ToIntFunction<String> firstGid, ToIntFunction<String> columns) { return tiles(firstGid, columns, s -> Integer.MAX_VALUE); }

    /** What a map knows of the sheets. */
    record Sheets(ToIntFunction<String> first, ToIntFunction<String> columns, ToIntFunction<String> count) {
        /** The number of a tile in this map, or 0. */
        int gid(String sheet, int[] at) {
            int from = first.applyAsInt(sheet), id = at[1] * columns.applyAsInt(sheet) + at[0];
            return from <= 0 || id >= count.applyAsInt(sheet) ? 0 : from + id;
        }
    }

    // ── The file ─────────────────────────────────────────────────────────────

    public static String fileOf(String tmxPath) { return tmxPath.replaceFirst("\\.tmx$", "") + ".cliffs"; }

    /** Those of the map at this place, or none. */
    public static Cliffs load(String tmxPath, int cols, int rows) {
        String path = fileOf(tmxPath);
        java.io.File dev = ResourceCache.getDevSourceDir() == null ? null : new java.io.File(ResourceCache.getDevSourceDir(), path);
        // All its hills were taken away: do not bring them back from the copy made when the game was built.
        if (dev != null && !dev.isFile() && new java.io.File(ResourceCache.getDevSourceDir(), tmxPath).isFile()) return none(cols, rows);
        try (InputStream in = dev != null && dev.isFile() ? new java.io.FileInputStream(dev) : ResourceCache.openClasspathStream(path)) {
            return in == null ? none(cols, rows) : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), cols, rows);
        } catch (Exception e) {
            System.out.println("[Cliffs] cannot read " + path + ": " + e);
            return none(cols, rows);
        }
    }

    public String write() {
        StringBuilder s = new StringBuilder("# Hills and rooms drawn with the Cliffs tool of the map editor. Without this file they stay as normal tiles.\n");
        for (Cliff c : all) {
            s.append("cliff ").append(c.id).append(c.room ? " room " : " hill ").append(c.look).append(" height=").append(c.height).append(" edges=").append(c.edges)
                .append(" shadow=").append(c.shadow).append(" jump=").append(c.jump).append(" dark=").append(c.dark).append(c.shift == 0 ? "" : " shift=" + c.shift).append('\n');
            for (Stair t : c.stairs) s.append("stair ").append(t.col).append(' ').append(t.row).append(' ').append(t.wide).append(' ').append(t.way).append('\n');
            for (int row = 0; row < rows; row++) {
                int from = c.cells.nextSetBit(row * cols), end = (row + 1) * cols;
                if (from < 0 || from >= end) continue;
                s.append("row ").append(row);
                while (from >= 0 && from < end) {
                    int to = Math.min(end, c.cells.nextClearBit(from));
                    s.append(' ').append(from - row * cols).append('-').append(to - 1 - row * cols);
                    from = c.cells.nextSetBit(to);
                }
                s.append('\n');
            }
        }
        return s.toString();
    }

    public static Cliffs parse(String text, int cols, int rows) {
        List<Cliff> out = new ArrayList<>();
        List<Stair> stairs = new ArrayList<>();
        BitSet cells = new BitSet();
        Cliff open = null;
        for (String line : (text + "\nend").split("\\R")) {
            String[] w = line.trim().split("\\s+");
            switch (w[0]) {
                case "cliff", "end" -> {
                    if (open != null && !cells.isEmpty() && open.kind() != null) out.add(open.withCells(cells).withStairs(stairs));
                    cells = new BitSet();
                    stairs = new ArrayList<>();
                    open = null;
                    if (w[0].equals("end")) continue;
                    Map<String, String> is = new HashMap<>();
                    for (int i = 4; i < w.length; i++) is.put(w[i].split("=")[0], w[i].substring(w[i].indexOf('=') + 1));
                    open = new Cliff(Integer.parseInt(w[1]), w[2].equals("room"), w[3], Integer.parseInt(is.getOrDefault("height", "2")), Integer.parseInt(is.getOrDefault("edges", "0")),
                        "true".equals(is.get("shadow")), "true".equals(is.get("jump")), "true".equals(is.get("dark")), cells, List.of(), Integer.parseInt(is.getOrDefault("shift", "0")));
                }
                case "stair" -> stairs.add(new Stair(Integer.parseInt(w[1]), Integer.parseInt(w[2]), Integer.parseInt(w[3]), w[4]));
                case "row" -> {
                    int row = Integer.parseInt(w[1]);
                    if (row >= 0 && row < rows) for (int i = 2; i < w.length; i++) {
                        int dash = w[i].indexOf('-'), a = Integer.parseInt(w[i].substring(0, dash)), b = Math.min(cols - 1, Integer.parseInt(w[i].substring(dash + 1)));
                        if (a <= b) cells.set(row * cols + a, row * cols + b + 1);
                    }
                }
                default -> { }
            }
        }
        return new Cliffs(cols, rows, List.copyOf(out));
    }
}
