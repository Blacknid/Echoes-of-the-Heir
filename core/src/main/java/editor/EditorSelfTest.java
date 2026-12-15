package editor;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static String added(String text) throws Exception {
        return TmxPatcher.apply(text, List.of(), List.of(), List.of(GRASS)).text();
    }

    private static void check(File map, String what, boolean ok) {
        if (ok) return;
        failures++;
        System.out.println("  " + map.getName() + ": FAILED " + what);
    }
}
