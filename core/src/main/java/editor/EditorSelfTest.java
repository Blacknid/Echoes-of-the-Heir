package editor;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import editor.TmxPatcher.Result;
import editor.TmxPatcher.TileEdit;

/**
 * Checks {@link TmxPatcher} against a temporary copy of every real map; the maps themselves are only
 * read. Run: {@code ./gradlew :core:runEditorSelfTest}
 */
public final class EditorSelfTest {

    private static final String GRASS =
        "<object id=\"0\" name=\"grass\" type=\"IT_GrassPatch\" x=\"64\" y=\"96\">\n   <point/>\n  </object>";

    private static final String WALL = "<object id=\"0\" name=\"wall\" x=\"32\" y=\"64\" width=\"32\" height=\"16\"/>";

    private static int failures = 0;

    public static void main(String[] args) throws Exception {
        File[] maps = new File("core/assets/res/maps").listFiles((d, n) -> n.endsWith(".tmx"));
        if (maps == null || maps.length == 0) throw new IllegalStateException("no maps found; run from the project root");
        Arrays.sort(maps);
        util.ResourceCache.setDevSourcePath(new File("core/assets").getAbsolutePath());
        testCliffs(new File("cliffs.json"));
        for (File map : maps) {
            int before = failures;
            try {
                testMap(map);
            } catch (Exception e) {
                check(map, "unexpected " + e, false);
            }
            System.out.println((failures == before ? "ok    " : "FAIL  ") + map.getName());
        }
        System.out.println(failures == 0 ? "ALL PASSED (" + maps.length + " maps)" : failures + " FAILURES");
        if (failures > 0) System.exit(1);
    }

    private static void testMap(File map) throws Exception {
        String original = TmxPatcher.read(map);
        Matcher m = Pattern.compile("<layer\\b[^>]*\\sid=\"(\\d+)\"").matcher(original);
        check(map, "has a tile layer", m.find());
        int layerId = Integer.parseInt(m.group(1));

        // No edits: byte-identical, including through the file.
        File copy = File.createTempFile("editor-selftest", ".tmx");
        try {
            TmxPatcher.write(copy, TmxPatcher.apply(original, List.of(), List.of(), List.of()).text());
            check(map, "no edits is byte-identical",
                Arrays.equals(Files.readAllBytes(map.toPath()), Files.readAllBytes(copy.toPath())));
        } finally {
            Files.deleteIfExists(copy.toPath());
        }

        // One more layer: everything else stays, and it can be filled.
        String more = TmxPatcher.withLayer(original, "Self test");
        int its = TmxPatcher.nextLayerId(original);
        check(map, "a new layer only adds lines", onlyAdds(original.replace("nextlayerid=\"" + its + "\"", ""), more.replace("nextlayerid=\"" + (its + 1) + "\"", "")));
        check(map, "a new layer can be painted", TmxPatcher.parse(TmxPatcher.apply(more, List.of(new TileEdit(its, 3, 2, 9)), List.of(), List.of()).text()).getElementsByTagName("layer").getLength()
            == TmxPatcher.parse(original).getElementsByTagName("layer").getLength() + 1);

        // One tile, with a flip bit: exactly one line changes, and at the right place in it.
        long gid = 0x80000000L | 7;
        String tiled = TmxPatcher.apply(original, List.of(new TileEdit(layerId, 3, 2, gid)), List.of(), List.of()).text();
        String[] a = original.split("\n", -1), b = tiled.split("\n", -1);
        int changed = 0, line = -1;
        for (int i = 0; i < Math.min(a.length, b.length); i++) if (!a[i].equals(b[i])) { changed++; line = i; }
        check(map, "one tile changes one line", a.length == b.length && changed == 1);
        check(map, "the right cell changed", line >= 0 && b[line].split(",")[3].trim().equals(String.valueOf(gid)));

        // Add two objects, then remove them again.
        List<String> before = TmxPatcher.interactiveObjects(original);
        Result added = TmxPatcher.apply(original, List.of(), List.of(), List.of(GRASS, GRASS));
        TmxPatcher.parse(added.text());
        List<Integer> ids = added.addedBlocks().stream().map(TmxPatcher::idOf).toList();
        check(map, "two objects added", TmxPatcher.interactiveObjects(added.text()).size() == before.size() + 2);
        check(map, "new ids are unused", ids.stream().noneMatch(id -> original.contains("<object id=\"" + id + "\"")));
        check(map, "line endings kept", !original.contains("\r\n")
            || !Pattern.compile("(?<!\r)\n").matcher(added.text()).find()
            || Pattern.compile("(?<!\r)\n").matcher(original).find());
        String removed = TmxPatcher.apply(added.text(), List.of(), ids, List.of()).text();
        TmxPatcher.parse(removed);
        check(map, "removing restores the object list", TmxPatcher.interactiveObjects(removed).equals(before));

        // Walls: the same round trip in the collision layer, which some maps do not have yet.
        Predicate<String> walls = "Collision"::equals;
        List<String> wallsBefore = TmxPatcher.objectsIn(original, walls);
        Result walled = TmxPatcher.applyObjects(original, walls, "Collision", List.of(), List.of(WALL));
        TmxPatcher.parse(walled.text());
        check(map, "wall added", TmxPatcher.objectsIn(walled.text(), walls).size() == wallsBefore.size() + 1);
        check(map, "wall does not touch interactive objects", TmxPatcher.interactiveObjects(walled.text()).equals(before));
        String unwalled = TmxPatcher.applyObjects(walled.text(), walls, "Collision",
            List.of(TmxPatcher.idOf(walled.addedBlocks().get(0))), List.of()).text();
        check(map, "removing the wall restores the list", TmxPatcher.objectsIn(unwalled, walls).equals(wallsBefore));

        // Turning a wall left to right twice changes nothing.
        for (String block : wallsBefore) {
            String there = TmxPatcher.mirrored(block), back = TmxPatcher.mirrored(there);
            TmxPatcher.parse(there);
            check(map, "turned twice is the same", TmxPatcher.mirrored(back).equals(there) && TmxPatcher.idOf(back) == TmxPatcher.idOf(block));
            check(map, "a copy has no number of its own", TmxPatcher.idOf(TmxPatcher.copied(TmxPatcher.at(block, 5, 6.5))) == 0);
        }

        // Moving any real object keeps it valid XML and changes only where it is.
        for (String block : before) {
            String moved = TmxPatcher.moved(block, 12, 34, true);
            check(map, "moved object parses", "12".equals(TmxPatcher.parse(moved).getAttribute("x"))
                && moved.contains("freePlace") && TmxPatcher.idOf(moved) == TmxPatcher.idOf(block));
        }

        testThings(map, original);
        testSettings(map, original);
        testTerrain(map, original);

        // Tiled saved something between our load and our save: both changes must be in the result.
        String fromTiled = original.replaceFirst("<map ", "<map class=\"EditedInTiled\" ");
        fromTiled = TmxPatcher.apply(fromTiled, List.of(new TileEdit(layerId, 5, 4, 9)), List.of(), List.of()).text();
        String both = TmxPatcher.apply(fromTiled, List.of(new TileEdit(layerId, 3, 2, gid)), List.of(), List.of(GRASS)).text();
        String wanted = TmxPatcher.apply(added(tiled), List.of(new TileEdit(layerId, 5, 4, 9)), List.of(), List.of()).text()
            .replaceFirst("<map ", "<map class=\"EditedInTiled\" ");
        check(map, "edits saved from Tiled survive", both.equals(wanted));

        // A layer deleted in Tiled must stop the save, not land somewhere else.
        boolean refused = false;
        try {
            TmxPatcher.apply(original, List.of(new TileEdit(999999, 0, 0, 1)), List.of(), List.of());
        } catch (java.io.IOException e) {
            refused = true;
        }
        check(map, "missing layer is refused", refused);
    }

    /** One of every other kind of thing: adding it only adds lines, changing it keeps the rest, removing it undoes it. */
    /** The map's own properties: changed and put back, and an empty copy of the map as a new one. */
    private static void testSettings(File map, String original) throws Exception {
        List<String[]> was = TmxPatcher.mapProperties(original);
        String fresh = TmxPatcher.withMapProperty(original, "selfTest", null, "a < \"b\" & c");
        check(map, "a setting is written", TmxPatcher.mapProperties(fresh).stream().anyMatch(p -> p[0].equals("selfTest") && p[2].equals("a < \"b\" & c")));
        check(map, "the other settings stay", TmxPatcher.mapProperties(fresh).size() == was.size() + 1);
        check(map, "a setting only adds lines", onlyAdds(original, fresh));
        check(map, "a setting added and removed", TmxPatcher.withMapProperty(fresh, "selfTest", null, null).equals(original));
        for (String[] p : was) {
            String changed = TmxPatcher.withMapProperty(original, p[0], p[1], "7");
            check(map, "setting " + p[0] + " changed", TmxPatcher.mapProperties(changed).stream().anyMatch(q -> q[0].equals(p[0]) && q[2].equals("7")));
            check(map, "setting " + p[0] + " taken away", TmxPatcher.mapProperties(TmxPatcher.withMapProperty(original, p[0], null, null)).size() == was.size() - 1);
        }
        String copy;
        try {
            copy = NewMap.emptied(original, "Self \"test\" & more", 40, 30, 2);
        } catch (java.io.IOException e) {
            System.out.println("  (" + map.getName() + " cannot be the start of a new map: " + e.getMessage() + ")");
            return;
        }
        org.w3c.dom.Element made = TmxPatcher.parse(copy);
        check(map, "a new map has all layers and tilesets", made.getElementsByTagName("layer").getLength() == TmxPatcher.parse(original).getElementsByTagName("layer").getLength()
            && made.getElementsByTagName("tileset").getLength() == TmxPatcher.parse(original).getElementsByTagName("tileset").getLength());
        check(map, "a new map has four walls and a spot", made.getElementsByTagName("object").getLength() == 5);
        for (int i = 0; i < made.getElementsByTagName("data").getLength(); i++) {
            check(map, "layer " + i + " of a new map is full size", made.getElementsByTagName("data").item(i).getTextContent().trim().split("\\s*,\\s*").length == 40 * 30);
        }
    }

    private static void testThings(File map, String original) throws Exception {
        List<EditorPanel.Item> kinds = new ArrayList<>(Things.ways());
        kinds.add(new EditorPanel.Item("Dancer", "NPC_Generic", "npcId", "dancer", false));
        kinds.add(new EditorPanel.Item("Inkblot", "Monster", null, "inkblot", false));
        kinds.add(new EditorPanel.Item("Chest", "Chest", null, "", false));
        kinds.add(new EditorPanel.Item("Key", "Item", "itemId", "Key", false));
        kinds.add(new EditorPanel.Item("Wheat", "Item", "itemId", "wheat", false));
        for (EditorPanel.Item kind : kinds) {
            String group = Things.groupOf(kind.type());
            Predicate<String> layer = Things.inGroup(group);
            List<String> before = TmxPatcher.objectsIn(original, layer);
            boolean point = group.equals("NPCs") || group.equals("Monsters");
            String block = Things.block(kind, 64, 96, point ? 0 : 32, point ? 0 : 32, false);
            Result in = TmxPatcher.applyObjects(original, layer, group, List.of(), List.of(block));
            TmxPatcher.parse(in.text());
            check(map, kind.label() + " added", TmxPatcher.objectsIn(in.text(), layer).size() == before.size() + 1);
            check(map, kind.label() + " only adds lines", onlyAdds(original, in.text()));
            String written = in.addedBlocks().get(0);
            String changed = TmxPatcher.withProperty(written, "note", "int", "5");
            check(map, kind.label() + " changed and back", TmxPatcher.withProperty(changed, "note", "int", null).equals(written)
                || TmxPatcher.parse(changed).getElementsByTagName("property").getLength() == 1);
            String out = TmxPatcher.applyObjects(in.text(), layer, group, List.of(TmxPatcher.idOf(written)), List.of()).text();
            check(map, kind.label() + " removed", TmxPatcher.objectsIn(out, layer).equals(before));
        }
        for (String group : Things.GROUPS) {
            for (String block : TmxPatcher.objectsIn(original, Things.inGroup(group))) {
                Map<String, String> was = properties(block), now = properties(TmxPatcher.withProperty(block, "selfTest", null, "a < \"b\" & c"));
                check(map, "a property is added as written", "a < \"b\" & c".equals(now.remove("selfTest")));
                check(map, "the other properties stay", now.equals(was));
            }
        }
    }

    private static Map<String, String> properties(String block) throws Exception {
        Map<String, String> out = new HashMap<>();
        NodeList all = TmxPatcher.parse(block).getElementsByTagName("property");
        for (int i = 0; i < all.getLength(); i++) {
            Element p = (Element) all.item(i);
            out.put(p.getAttribute("name"), p.getAttribute("type") + ":" + p.getAttribute("value") + p.getTextContent());
        }
        String mine = out.get("selfTest");
        if (mine != null) out.put("selfTest", mine.substring(1));
        return out;
    }

    /** Every old line is still there, in order; only the map tag and an empty layer's tag may differ. */
    private static boolean onlyAdds(String before, String after) {
        String[] a = before.split("\r?\n"), b = after.split("\r?\n");
        int at = 0, lost = 0;
        for (String line : a) {
            int k = at;
            while (k < b.length && !b[k].equals(line)) k++;
            if (k == b.length) {
                if (!line.contains("<map ") && !line.contains("<objectgroup ")) return false;
                lost++;
            } else at = k + 1;
        }
        return lost <= 2;
    }

    // ── Roads ────────────────────────────────────────────────────────────────

    private record Cells(int w, int h, int[] gids) implements Terrain.Grid {
        @Override public int get(int col, int row) { return col < 0 || row < 0 || col >= w || row >= h ? -1 : gids[row * w + col]; }
        @Override public void set(int col, int row, int gid) { gids[row * w + col] = gid; }
        Cells copy() { return new Cells(w, h, gids.clone()); }
    }

    /** Roads already there may have gaps of their own; painting must not add any. */
    private static void testTerrain(File map, String original) throws Exception {
        Element root = TmxPatcher.parse(original);
        List<Terrain.Ground> grounds = Terrain.read(root);
        NodeList layers = root.getElementsByTagName("layer");
        Random random = new Random(7);
        int painted = 0;
        for (int l = 0; l < layers.getLength(); l++) {
            Element layer = (Element) layers.item(l);
            int w = Integer.parseInt(layer.getAttribute("width")), h = Integer.parseInt(layer.getAttribute("height"));
            String[] csv = layer.getElementsByTagName("data").item(0).getTextContent().trim().split("\\s*,\\s*");
            int[] gids = new int[w * h];
            for (int i = 0; i < gids.length; i++) gids[i] = (int) (Long.parseLong(csv[i]) & 0x1FFFFFFF);
            Cells cells = new Cells(w, h, gids);
            for (Terrain.Ground ground : grounds) {
                List<int[]> road = new ArrayList<>();
                for (int i = 0; i < gids.length; i++) if (gids[i] == ground.fullTile()) road.add(new int[]{ i % w, i / w });
                if (road.isEmpty()) continue;
                int gaps = gaps(cells, grounds);
                String what = "\"" + ground.name() + "\" on " + layer.getAttribute("name");

                Cells same = cells.copy();
                Terrain.paint(ground, grounds, same, road, true, random);
                check(map, what + ": painting a road over itself changes nothing", Arrays.equals(same.gids, gids) || gaps > 0);

                for (int round = 0; round < 40; round++) {
                    Cells now = cells.copy();
                    for (int stroke = 0; stroke < 6; stroke++) {
                        int[] from = road.get(random.nextInt(road.size()));
                        List<int[]> line = new ArrayList<>();
                        int dc = random.nextInt(3) - 1, dr = random.nextInt(3) - 1, size = 1 + random.nextInt(3);
                        for (int k = 0; k < 12; k++) for (int s = 0; s < size; s++) {
                            int c = from[0] + dc * k + s, r = from[1] + dr * k;
                            if (now.get(c, r) >= 0) line.add(new int[]{ c, r });
                        }
                        boolean on = random.nextInt(3) > 0;
                        if (round % 2 == 1) { // the corners of the same tiles must do the same
                            List<int[]> corners = new ArrayList<>();
                            for (int[] c : line) for (int k = 0; k < 4; k++) corners.add(new int[]{ c[0] + k % 2, c[1] + k / 2 });
                            Terrain.paintCorners(ground, grounds, now, corners, on, false);
                        } else {
                            Terrain.paint(ground, grounds, now, line, on, random);
                        }
                        if (on) for (int[] c : line) check(map, what + ": painted cell is covered", ground.points().getOrDefault(now.get(c[0], c[1]), 0) == 255);
                    }
                    painted++;
                    int left = gaps(now, grounds);
                    check(map, what + ": no new gaps (" + gaps + " -> " + left + ")", left <= gaps);
                }
            }
        }
        for (Terrain.Ground g : grounds) testWidths(map, g, grounds);
        if (painted > 0) System.out.println("      " + map.getName() + ": " + grounds.size() + " grounds, " + painted + " random paintings");
    }

    /** A straight path is as wide as it should be, fits together, and rubbing it out leaves nothing. */
    private static void testWidths(File map, Terrain.Ground g, List<Terrain.Ground> grounds) {
        for (int width = Terrain.narrowest(g); width <= PathTool.WIDEST; width++) for (int way = 0; way < 4; way++) {
            Cells cells = new Cells(60, 60, new int[3600]);
            List<int[]> corners = new ArrayList<>();
            for (int k = 0; k < 14; k++) for (int s = 0; s < width; s++) for (int thick = 0; thick < (way < 2 ? 1 : 2); thick++) {
                corners.add(way == 0 ? new int[]{ 20 + k, 20 + s } : way == 1 ? new int[]{ 20 + s, 20 + k } : way == 2 ? new int[]{ 20 + k + s + thick, 20 + k } : new int[]{ 20 + k + s + thick, 40 - k });
            }
            Terrain.paintCorners(g, grounds, cells, corners, true, width == 1);
            String what = "\"" + g.name() + "\" path of " + width + ", way " + way;
            check(map, what + " fits together", gaps(cells, List.of(g)) == 0);
            if (way < 2) { // counted in halves of a tile, across its middle
                int halves = 0;
                for (int i = 0; i < 60; i++) {
                    int m = g.points().getOrDefault(way == 0 ? cells.get(26, i) : cells.get(i, 26), 0);
                    halves += way == 0 ? (m & 1) + (m >> 4 & 1) : (m >> 2 & 1) + (m >> 6 & 1);
                }
                check(map, what + " is " + halves / 2.0 + " wide", halves == width * 2);
            }
            java.util.Set<Long> wanted = new java.util.HashSet<>();
            for (int[] c : corners) wanted.add(c[0] * 100L + c[1]);
            boolean exact = true; // where a ground has no tile that fits, a path takes more room
            for (int i = 0; i < 3600; i++) {
                int m = g.points().getOrDefault(cells.gids[i], 0);
                exact &= (m >> 7 & 1) == 0 || wanted.contains(i % 60 * 100L + i / 60);
            }
            Terrain.paintCorners(g, grounds, cells, corners, false, width == 1);
            if (exact) check(map, what + " is gone again", Arrays.stream(cells.gids).allMatch(x -> x == 0));
        }
    }

    /** Neighbours that disagree about the edge they share. An empty tile next to a covered edge counts too. */
    private static int gaps(Cells cells, List<Terrain.Ground> grounds) {
        int gaps = 0;
        for (Terrain.Ground g : grounds) {
            for (int r = 0; r < cells.h; r++) for (int c = 0; c < cells.w; c++) {
                Integer here = points(g, cells.get(c, r));
                if (here == null) continue;
                Integer right = points(g, cells.get(c + 1, r)), down = points(g, cells.get(c, r + 1));
                // Points run clockwise from the top: 1-3 are the right side, 7-5 the left, 3-5 the bottom, 1-7-0 the top.
                if (right != null && !(bit(here, 1) == bit(right, 7) && bit(here, 2) == bit(right, 6) && bit(here, 3) == bit(right, 5))) gaps++;
                if (down != null && !(bit(here, 5) == bit(down, 7) && bit(here, 4) == bit(down, 0) && bit(here, 3) == bit(down, 1))) gaps++;
            }
        }
        return gaps;
    }

    private static Integer points(Terrain.Ground g, int gid) { return gid == 0 ? Integer.valueOf(0) : g.points().get(gid); }

    /** Many random hills and rooms of every kind: no form without a tile, no hole, nothing open that should block, and the file keeps them. */
    private static void testCliffs(File file) {
        int cols = 44, rows = 34, before = failures, shapes = 0, lost = 0;
        Random random = new Random(11);
        check(file, "has looks", map.Cliffs.looks().size() >= 10);
        for (map.Cliffs.Look look : map.Cliffs.looks()) for (int height = look.max() == 0 ? 0 : 1; height <= look.max(); height++) for (int edges = 0; edges < 3; edges++) for (int n = 0; n < 24; n++) {
            boolean room = n % 2 == 1;
            java.util.BitSet cells = new java.util.BitSet();
            for (int k = 1 + random.nextInt(9); k > 0; k--) {
                int w = 1 + random.nextInt(9), h = 1 + random.nextInt(7), x = random.nextInt(cols - w), y = random.nextInt(rows - h);
                for (int r = y; r < y + h; r++) cells.set(r * cols + x, r * cols + x + w);
            }
            map.Cliffs.Cliff c = new map.Cliffs.Cliff(1, room, look.id(), height, edges, true, true, n % 4 == 1, cells, List.of());
            map.CliffShape s = map.Cliffs.none(cols, rows).with(c).shape(c);
            if (!look.ways().isEmpty() && !room) {
                List<map.Cliffs.Stair> stairs = new ArrayList<>();
                for (int r = 0; r < rows && stairs.isEmpty(); r++) for (int x = 0; x < cols && stairs.isEmpty(); x++) {
                    map.Cliffs.Stair t = s.stairAt(x, r, 2 + 2 * random.nextInt(3), look.ways().get(n / 2 % look.ways().size()).name());
                    if (t != null) stairs.add(t);
                }
                map.Cliffs.Cliff with = c.withStairs(stairs);
                map.CliffShape then = map.Cliffs.none(cols, rows).with(with).shape(with);
                if (stairs.stream().allMatch(t -> then.edgeOf(t) >= 0)) c = with;
                else lost++; // the tool does not put one there
            }
            map.Cliffs all = map.Cliffs.none(cols, rows).with(c);
            s = all.shape(c);
            String what = look.id() + " " + (room ? "room" : "hill") + " height " + height + " edges " + edges + " #" + n;
            Map<Integer, int[]> tiles = all.tiles(sheet -> 1000, sheet -> 60);
            boolean[][] solid = new boolean[cols * 4][rows * 4]; // every 8th of 32
            for (int[] b : s.blocks(all)) for (int x = b[0] / 8; x * 8 < b[0] + b[2]; x++) for (int y = b[1] / 8; y * 8 < b[1] + b[3]; y++) if (x < cols * 4 && y < rows * 4) solid[x][y] = true;
            boolean odd = false, hole = false;
            for (int r = 0; r < rows; r++) for (int x = 0; x < cols; x++) {
                odd |= s.isOdd(x, r);
                boolean rock = s.isTop(x, r) ? !s.isInside(x, r) && (r > 0 || !room) : s.face(x, r) > 0;
                int[] t = tiles.get(r * cols + x);
                if (rock && (t == null || t[1] < 1000)) hole = true;
                if (!room && !s.isTop(x, r) && s.face(x, r) == 0 && t != null && c.stairs().isEmpty() && !map.Cliffs.isGrowth(look.sheet(), t[1] - 1000, 60)) hole = true;
            }
            check(file, what + ": every form has a tile", !odd);
            check(file, what + ": no hole", !hole);
            check(file, what + ": nobody gets in or out", height == 0 && look.max() > 0 || !leaks(s, solid, cols, rows, c, room));
            check(file, what + ": the file keeps it", map.Cliffs.parse(all.write(), cols, rows).all.equals(all.all));
            shapes++;
        }
        check(file, lost + " stairs have no place", lost < 10);
        System.out.println((failures == before ? "ok    " : "FAIL  ") + shapes + " cliffs");
    }

    /** Whether one can go from the middle of the top (or of a room) to the other side without a stair. */
    private static boolean leaks(map.CliffShape s, boolean[][] solid, int cols, int rows, map.Cliffs.Cliff c, boolean room) {
        boolean[][] been = new boolean[cols * 4][rows * 4], stairs = new boolean[cols][rows];
        for (map.Cliffs.Stair t : c.stairs()) for (int r = 0; r < rows; r++) for (int x = 0; x < cols; x++) stairs[x][r] |= s.isOnStair(t, x, r);
        ArrayDeque<int[]> todo = new ArrayDeque<>();
        for (int r = 0; r < rows; r++) for (int x = 0; x < cols; x++) {
            boolean from = room ? !s.isTop(x, r) && s.face(x, r) == 0 : s.isInside(x, r) && x > 0 && r > 0 && x < cols - 1 && r < rows - 1;
            if (from && !solid[x * 4 + 2][r * 4 + 2] && !been[x * 4 + 2][r * 4 + 2]) {
                been[x * 4 + 2][r * 4 + 2] = true;
                todo.add(new int[] { x * 4 + 2, r * 4 + 2 });
            }
        }
        while (!todo.isEmpty()) {
            int[] at = todo.poll();
            for (int[] d : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
                int x = at[0] + d[0], y = at[1] + d[1];
                if (x < 0 || y < 0 || x >= cols * 4 || y >= rows * 4 || been[x][y] || solid[x][y] || stairs[x / 4][y / 4]) continue;
                been[x][y] = true;
                boolean out = room ? s.isInside(x / 4, y / 4) : !s.isTop(x / 4, y / 4) && s.face(x / 4, y / 4) == 0;
                if (out) return true;
                todo.add(new int[] { x, y });
            }
        }
        return false;
    }

    private static int bit(int mask, int i) { return mask >> i & 1; }

    private static String added(String text) throws Exception {
        return TmxPatcher.apply(text, List.of(), List.of(), List.of(GRASS)).text();
    }

    private static void check(File map, String what, boolean ok) {
        if (ok) return;
        failures++;
        System.out.println("  " + map.getName() + ": FAILED " + what);
    }
}
