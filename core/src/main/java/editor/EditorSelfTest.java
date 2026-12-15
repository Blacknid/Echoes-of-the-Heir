package editor;

import java.io.File;
import java.nio.file.Files;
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

        // Moving any real object keeps it valid XML and changes only where it is.
        for (String block : before) {
            String moved = TmxPatcher.moved(block, 12, 34, true);
            check(map, "moved object parses", "12".equals(TmxPatcher.parse(moved).getAttribute("x"))
                && moved.contains("freePlace") && TmxPatcher.idOf(moved) == TmxPatcher.idOf(block));
        }

        testThings(map, original);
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
                        Terrain.paint(ground, grounds, now, line, on, random);
                        if (on) for (int[] c : line) check(map, what + ": painted cell is covered", ground.points().getOrDefault(now.get(c[0], c[1]), 0) == 255);
                    }
                    painted++;
                    int left = gaps(now, grounds);
                    check(map, what + ": no new gaps (" + gaps + " -> " + left + ")", left <= gaps);
                }
            }
        }
        if (painted > 0) System.out.println("      " + map.getName() + ": " + grounds.size() + " grounds, " + painted + " random paintings");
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
