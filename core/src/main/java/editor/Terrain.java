package editor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Paints a ground such as a dirt road and picks the tiles whose edges and corners fit together. What fits
 * is what the map's own terrain sets say (Tiled: tileset, Terrain Sets), so there is nothing to set up here.
 *
 * <p>Around a tile lie eight points, its four edges and four corners, each covered by the ground or not.
 * Neighbours share those points, so painting covers points and every tile touching them follows.
 */
final class Terrain {

    private Terrain() {}

    private static final int FULL = 255, FOREIGN = -1;

    /** Point i lies on the side (dc, dr) of a tile. Clockwise from the top, in Tiled's order. */
    private static final int[][] SIDE = { {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1} };

    /** One ground: which points each of its tiles covers (bit i = point i), and the tiles for each combination. */
    record Ground(String name, int fullTile, Map<Integer, Integer> points, Map<Integer, List<Integer>> tiles) { }

    /** A tile layer. {@code get} gives a gid without flip bits, or -1 outside the map. */
    interface Grid {
        int get(int col, int row);
        void set(int col, int row, int gid);
    }

    // ── Reading ──────────────────────────────────────────────────────────────

    /** Every ground this map can paint. One without a tile that is covered all over is left out. */
    static List<Ground> read(Element map) {
        List<Ground> out = new ArrayList<>();
        NodeList sets = map.getElementsByTagName("wangset");
        for (int i = 0; i < sets.getLength(); i++) {
            Element set = (Element) sets.item(i);
            Element tileset = (Element) set.getParentNode().getParentNode();
            if (!tileset.hasAttribute("firstgid")) continue;
            int first = Integer.parseInt(tileset.getAttribute("firstgid"));
            NodeList colors = set.getElementsByTagName("wangcolor"), tiles = set.getElementsByTagName("wangtile");
            for (int c = 1; c <= colors.getLength(); c++) {
                Map<Integer, Integer> points = new HashMap<>();
                Map<Integer, List<Integer>> byPoints = new LinkedHashMap<>();
                for (int t = 0; t < tiles.getLength(); t++) {
                    Element tile = (Element) tiles.item(t);
                    int mask = maskOf(tile.getAttribute("wangid"), c);
                    if (mask <= 0) continue;
                    int gid = first + Integer.parseInt(tile.getAttribute("tileid"));
                    points.put(gid, mask);
                    byPoints.computeIfAbsent(mask, k -> new ArrayList<>()).add(gid);
                }
                if (!byPoints.containsKey(FULL)) continue;
                String color = ((Element) colors.item(c - 1)).getAttribute("name"), name = set.getAttribute("name");
                if (color.isBlank()) color = name;
                else if (taken(out, color)) color = color + " (" + name + ")";
                out.add(new Ground(color.replace('_', ' '), byPoints.get(FULL).get(0), points, byPoints));
            }
        }
        return out;
    }

    /**
     * The shores this map can lay around water, as grounds that are the water itself: a point is covered where it is wet. Their
     * tiles are pieces of land one can see the water through, so all over water there is none, and {@code full} stands for it.
     * Some maps mark the wet side of their tiles, others the dry one. On the large sheets the earth lies beside the grass.
     * @param dry gets the tiles of those sheets that are land all over
     */
    static List<Ground> shores(Element map, int full, java.util.Set<Integer> dry) {
        List<Ground> out = new ArrayList<>();
        NodeList sets = map.getElementsByTagName("wangset");
        for (int i = 0; i < sets.getLength(); i++) {
            Element set = (Element) sets.item(i);
            Element tileset = (Element) set.getParentNode().getParentNode();
            if (!set.getAttribute("name").toLowerCase().contains("water") || !tileset.hasAttribute("firstgid")) continue;
            int first = Integer.parseInt(tileset.getAttribute("firstgid"));
            NodeList colors = set.getElementsByTagName("wangcolor"), tiles = set.getElementsByTagName("wangtile");
            for (int c = 1; c <= colors.getLength(); c++) {
                Map<Integer, Integer> masks = new LinkedHashMap<>();
                for (int t = 0; t < tiles.getLength(); t++) {
                    Element tile = (Element) tiles.item(t);
                    int mask = maskOf(tile.getAttribute("wangid"), c);
                    if (mask > 0) masks.put(Integer.parseInt(tile.getAttribute("tileid")), mask);
                }
                boolean marksLand = masks.containsValue(FULL);
                String name = ((Element) colors.item(c - 1)).getAttribute("name").replace('_', ' ');
                if (!marksLand) out.add(shore("Grass", first, masks, full));
                else {
                    Map<Integer, Integer> wet = new LinkedHashMap<>();
                    masks.forEach((id, land) -> {
                        if (land == FULL) dry.add(first + id);
                        else if (withEdges(land & CORNERS) == land) wet.put(id, withEdges(~land & CORNERS));
                    });
                    out.add(shore(name.isBlank() ? set.getAttribute("name") : name, first, wet, full));
                }
                if (!marksLand && "39".equals(tileset.getAttribute("columns"))) {
                    Map<Integer, Integer> earth = new LinkedHashMap<>();
                    masks.forEach((id, mask) -> earth.put(id + tile.TileManager.EARTH_COAST, mask));
                    out.add(shore("Earth", first, earth, full));
                    for (int id : new int[] { 81, 81 + tile.TileManager.EARTH_COAST }) dry.add(first + id);
                }
            }
        }
        out.removeIf(g -> !g.tiles.keySet().containsAll(EDGES));
        return out;
    }

    private static Ground shore(String name, int first, Map<Integer, Integer> masks, int full) {
        Map<Integer, Integer> points = new HashMap<>();
        Map<Integer, List<Integer>> tiles = new LinkedHashMap<>();
        masks.forEach((id, mask) -> {
            points.put(first + id, mask);
            tiles.computeIfAbsent(mask, k -> new ArrayList<>()).add(first + id);
        });
        points.put(full, FULL);
        tiles.put(FULL, List.of(full));
        return new Ground(name, full, points, tiles);
    }

    /** An edge is covered if the corners at both its ends are. */
    private static int withEdges(int corners) {
        for (int i = 0; i < 8; i += 2) if ((corners >> i + 1 & 1) != 0 && (corners >> (i + 7) % 8 & 1) != 0) corners |= 1 << i;
        return corners;
    }

    private static boolean taken(List<Ground> grounds, String name) {
        return grounds.stream().anyMatch(g -> g.name.equals(name));
    }

    /** The points of a wangid that have this colour; -1 if it also has another one. */
    private static int maskOf(String wangid, int color) {
        String[] ids = wangid.split(",");
        int mask = 0;
        for (int i = 0; i < 8; i++) {
            int id = Integer.parseInt(ids[i].trim());
            if (id == color) mask |= 1 << i;
            else if (id != 0) return -1;
        }
        return mask;
    }

    // ── Painting ─────────────────────────────────────────────────────────────

    /** Cover these cells with a ground, or uncover them, and fit the cells around them. */
    static void paint(Ground ground, List<Ground> all, Grid grid, List<int[]> cells, boolean on, Random random) {
        if (on) { // another ground on this layer makes room first, also where the new edge will lie
            for (int[] c : cells) for (int dr = -1; dr <= 1; dr++) for (int dc = -1; dc <= 1; dc++) {
                int gid = grid.get(c[0] + dc, c[1] + dr);
                if (gid <= 0 || ground.points.containsKey(gid)) continue;
                for (Ground other : all) {
                    if (!other.points.containsKey(gid)) continue;
                    new Work(other, grid, random).run(List.of(new int[]{ c[0] + dc, c[1] + dr }), false);
                    break;
                }
            }
        }
        new Work(ground, grid, random).run(cells, on);
    }

    /**
     * Cover or uncover corners between tiles: {col, row} is the upper left one of that tile. One row of them is a path as wide as
     * a tile, so this can paint every width.
     * @param thin also paints over tiles of no ground at the edge; a wide path only does so where it covers them all over
     */
    static void paintCorners(Ground ground, List<Ground> all, Grid grid, java.util.Collection<int[]> corners, boolean on, boolean thin) {
        Map<Long, int[]> want = new LinkedHashMap<>(); // {col, row, corners of this tile}
        for (int[] c : corners) for (int[] at : AROUND) {
            int col = c[0] + at[0], row = c[1] + at[1];
            want.computeIfAbsent((long) col << 32 | row & 0xFFFFFFFFL, k -> new int[]{ col, row, 0 })[2] |= 1 << at[2];
        }
        if (on) for (int[] w : want.values()) {
            int gid = grid.get(w[0], w[1]);
            if (gid <= 0 || ground.points.containsKey(gid)) continue;
            for (Ground other : all) {
                if (!other.points.containsKey(gid)) continue;
                new Work(other, grid, null).run(List.of(new int[]{ w[0], w[1] }), false);
                break;
            }
        }
        new Work(ground, grid, null).run(want.values(), on, thin);
    }

    /** The four tiles at a corner, and which of their points it is. */
    private static final int[][] AROUND = { {0, 0, 7}, {-1, 0, 1}, {-1, -1, 3}, {0, -1, 5} };
    private static final int CORNERS = 0b10101010;

    /** One corner, or two beside each other: without these nothing can be painted. */
    private static final List<Integer> EDGES = List.of(1 << 1, 1 << 3, 1 << 5, 1 << 7, 0b00001110, 0b00111000, 0b11100000, 0b10000011);

    /** 1 if this ground has all tiles for a path as wide as one tile, else 2. */
    static int narrowest(Ground g) {
        return g.tiles.keySet().containsAll(EDGES) ? 1 : 2;
    }

    private static final class Work {
        final Ground ground;
        final Grid grid;
        final Random random;
        final Map<Long, int[]> cells = new LinkedHashMap<>(); // {col, row, points now, points before}
        final ArrayDeque<int[]> unchecked = new ArrayDeque<>();

        Work(Ground ground, Grid grid, Random random) {
            this.ground = ground;
            this.grid = grid;
            this.random = random;
        }

        void run(List<int[]> targets, boolean on) {
            for (int[] t : targets) {
                int[] cell = cell(t[0], t[1]);
                if (cell[2] == FOREIGN) {
                    if (!on || grid.get(t[0], t[1]) < 0) continue;
                    cell[2] = 0; // some other tile: painted over
                }
                change(cell, on ? FULL : 0);
            }
            fit(on);
        }

        /** The same with {col, row, corners}. */
        void run(java.util.Collection<int[]> targets, boolean on, boolean thin) {
            for (int[] t : targets) {
                int[] cell = cell(t[0], t[1]);
                if (cell[2] != FOREIGN) continue;
                if (on && (thin || t[2] == CORNERS) && grid.get(t[0], t[1]) >= 0) cell[2] = 0;
            }
            for (int[] t : targets) {
                int[] cell = cell(t[0], t[1]);
                if (cell[2] == FOREIGN) continue;
                int points = on ? cell[2] | t[2] : cell[2] & ~t[2];
                for (int i = 0; i < 8; i += 2) { // an edge belongs to the corners at its ends
                    boolean both = (points >> i + 1 & 1) != 0 && (points >> (i + 7) % 8 & 1) != 0;
                    if (on && both) points |= 1 << i;
                    if (!on && !both) points &= ~(1 << i);
                }
                change(cell, points);
                unchecked.add(cell);
            }
            fit(on);
        }

        private void fit(boolean on) {
            // Where no tile has exactly these points, take the closest one that has more (or fewer, when
            // erasing). That moves the neighbours again, but only ever in one direction, so it ends.
            while (!unchecked.isEmpty()) {
                int[] cell = unchecked.poll();
                int now = cell[2];
                if (now == 0 || now == FOREIGN || ground.tiles.containsKey(now)) continue;
                int best = on ? FULL : 0;
                for (int has : ground.tiles.keySet()) {
                    boolean fits = on ? (has & now) == now : (has & now) == has;
                    if (fits && Integer.bitCount(has ^ now) < Integer.bitCount(best ^ now)) best = has;
                }
                change(cell, best);
            }
            for (int[] cell : cells.values()) {
                if (cell[2] == cell[3] || cell[2] == FOREIGN) continue;
                List<Integer> fit = ground.tiles.get(cell[2]);
                grid.set(cell[0], cell[1], cell[2] == 0 ? 0 : fit.get(random != null ? random.nextInt(fit.size()) : always(cell[0], cell[1], fit.size())));
            }
        }

        /** Which of several that fit: at the same place always the same, so that one gets what was shown before. */
        private static int always(int col, int row, int count) {
            int mix = col * 73856093 ^ row * 19349663;
            mix = (mix ^ mix >>> 15) * 0x85ebca6b;
            return Math.floorMod(mix ^ mix >>> 13, count);
        }

        int[] cell(int col, int row) {
            return cells.computeIfAbsent((long) col << 32 | row & 0xFFFFFFFFL, k -> {
                int gid = grid.get(col, row), points = gid == 0 ? 0 : ground.points.getOrDefault(gid, FOREIGN);
                return new int[]{ col, row, points, points };
            });
        }

        /** Give a cell these points, and the cells that share the changed ones too. */
        void change(int[] cell, int points) {
            int changed = cell[2] ^ points;
            cell[2] = points;
            for (int i = 0; i < 8; i++) {
                if ((changed >> i & 1) == 0) continue;
                boolean covered = (points >> i & 1) != 0;
                int dc = SIDE[i][0], dr = SIDE[i][1];
                if (i % 2 == 0) {
                    share(cell[0] + dc, cell[1] + dr, (i + 4) % 8, covered);
                } else { // a corner belongs to four cells
                    share(cell[0] + dc, cell[1] + dr, (i + 4) % 8, covered);
                    share(cell[0] + dc, cell[1], point(-dc, dr), covered);
                    share(cell[0], cell[1] + dr, point(dc, -dr), covered);
                }
            }
        }

        private void share(int col, int row, int i, boolean covered) {
            int[] cell = cell(col, row);
            if (cell[2] == FOREIGN) return; // not ours to change
            int points = covered ? cell[2] | 1 << i : cell[2] & ~(1 << i);
            if (points == cell[2]) return;
            cell[2] = points;
            unchecked.add(cell);
        }

        private static int point(int dc, int dr) {
            for (int i = 0; i < 8; i++) if (SIDE[i][0] == dc && SIDE[i][1] == dr) return i;
            throw new IllegalArgumentException();
        }
    }
}
