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
                grid.set(cell[0], cell[1], cell[2] == 0 ? 0 : fit.get(random.nextInt(fit.size())));
            }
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
