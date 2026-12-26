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

    private static int onlyShore = -1;
    private static final String[] WATERS = { "harvest_road", "canvas_village_rework", "lush_cave", "shattered_lake" };

    /** Without a word all is tested. To test parts at the same time: "files 1 3" is the first third of all but the water, and the name of a map is the water on that one, with a 1 or 2 behind it for one of its shores. */
    public static void main(String[] args) throws Exception {
        String only = args.length > 0 ? args[0] : "";
        if (List.of(WATERS).contains(only)) {
            util.ResourceCache.setDevSourcePath(new File("core/assets").getAbsolutePath());
            if (args.length > 1) onlyShore = Integer.parseInt(args[1]) - 1;
            testWater(only);
            System.out.println(failures == 0 ? "ALL PASSED (" + only + ")" : failures + " FAILURES");
            System.exit(failures > 0 ? 1 : 0);
        }
        File[] maps = new File("core/assets/res/maps").listFiles((d, n) -> n.endsWith(".tmx"));
        if (maps == null || maps.length == 0) throw new IllegalStateException("no maps found; run from the project root");
        Arrays.sort(maps);
        util.ResourceCache.setDevSourcePath(new File("core/assets").getAbsolutePath());
        int part = args.length > 2 ? Integer.parseInt(args[1]) - 1 : 0, parts = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        if (part == 0) testCliffs(new File("cliffs.json"));
        for (int i = part; i < maps.length; i += parts) {
            File map = maps[i];
            int before = failures;
            try {
                testMap(map);
            } catch (Exception e) {
                check(map, "unexpected " + e, false);
            }
            System.out.println((failures == before ? "ok    " : "FAIL  ") + map.getName());
        }
        if (!only.equals("files")) testWater(WATERS);
        System.out.println(failures == 0 ? "ALL PASSED (" + maps.length + " maps)" : failures + " FAILURES");
        System.exit(failures > 0 ? 1 : 0); // the game of the water test has threads of its own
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

    // ── Water ────────────────────────────────────────────────────────────────

    /** The water tool on the real maps, in a game without a window. Nothing is saved. */
    private static void testWater(String... maps) throws Exception {
        main.GamePanel gp = main.HeadlessGame.boot(1);
        for (String id : maps) {
            File map = new File(id);
            int before = failures, strokes = 0;
            if (!gp.mapManager.mapRegistry.containsKey(id)) {
                check(map, "is a map", false);
                continue;
            }
            gp.changeMap(id, 20, 20);
            MapEditor editor = gp.mapEditor;
            editor.beginTest();
            WaterTool tool = editor.water;
            int shores = tool.looks().size();
            check(map, "has two shores (" + shores + ")", shores == 2);
            Random random = new Random(5);
            for (int shore = Math.max(0, onlyShore); shore < (onlyShore < 0 ? shores : onlyShore + 1); shore++) for (int width = 1; width <= PathTool.WIDEST; width++) for (int way = 0; way < 4; way++) {
                editor.chooseShore(shore);
                while (tool.width() != width) tool.widen(Integer.signum(width - tool.width()));
                boolean swim = way % 2 == 0;
                tool.set(swim, 3, false);
                String what = tool.ground().name() + " shore, river of " + width + ", way " + way;
                int ts = gp.tileSize, cols = gp.tileM.currentMapCols, rows = gp.tileM.currentMapRows, x = 6 + random.nextInt(cols - 12), y = 6 + random.nextInt(rows - 12);
                List<int[]> corners = new ArrayList<>();
                for (int k = 0; k < 24; k++) {
                    int px = (x * 2 + (way == 1 ? 0 : k)) * ts / 2, py = (y * 2 + (way == 0 ? 0 : way == 3 ? -k : k)) * ts / 2;
                    corners.addAll(tool.corners(px, py));
                }
                Water first = new Water(gp, editor);
                int gaps = first.gaps();

                MapEditor.Edit e = stroke(editor, corners, false);
                if (e.isEmpty()) continue; // all of it on hills or walls
                Water now = new Water(gp, editor);
                check(map, what + ": no new gaps (" + gaps + " -> " + now.gaps() + ")", now.gaps() <= gaps);
                boolean covered = true, zones = true, glints = true;
                for (int[] c : corners) for (int k = 0; k < 4; k++) {
                    int col = c[0] - k % 2, row = c[1] - k / 2;
                    int points = editor.inMap(col, row) ? now.wet[col][row] : -1;
                    if (points < 0) continue;
                    covered &= bit(points, new int[] { 7, 1, 5, 3 }[k]) == 1;
                    for (int q = 0; q < 4; q++) zones &= now.kind(col * 2 + q % 2, row * 2 + q / 2) == (bit(points, new int[] { 7, 1, 5, 3 }[q]) == 0 ? 0 : swim ? 1 : 2);
                }
                for (int l = 0; l < gp.tileM.layerNames.size(); l++) if (gp.tileM.layerNames.get(l).toLowerCase().matches("water_(glints|details)")) {
                    for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) if (gp.tileM.mapLayers.get(l)[c][r] != 0 && first.tile(l, c, r) == 0) glints &= now.wet[c][r] == 255;
                }
                boolean clean = true; // nothing of the ground lies on new water
                for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) if (now.wet[c][r] > 0 && first.wet[c][r] == 0) clean &= tool.isClean(c, r);
                check(map, what + ": the water is clean", clean);
                check(map, what + ": is wet where it was painted", covered);
                check(map, what + ": one can " + (swim ? "swim" : "not go") + " exactly in the water", zones);
                check(map, what + ": glints lie on open water", glints);
                check(map, what + ": by hand made zones and walls stay", now.foreign.equals(first.foreign));

                if (width == 5) { // what would be saved
                    Element saved = TmxPatcher.parse(editor.textNow());
                    NodeList layers = saved.getElementsByTagName("layer");
                    boolean same = true;
                    int above = -1;
                    for (int i = 0; i < layers.getLength(); i++) {
                        Element layer = (Element) layers.item(i);
                        String name = layer.getAttribute("name");
                        if (name.equals("Water")) above = i + 1;
                        if (gp.tileM.layerNames.indexOf(name) != gp.tileM.layerNames.lastIndexOf(name)) continue;
                        String[] csv = layer.getElementsByTagName("data").item(0).getTextContent().trim().split("\\s*,\\s*");
                        int l = gp.tileM.layerNames.indexOf(name);
                        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) same &= Long.parseLong(csv[r * cols + c]) == gp.tileM.getRawGid(l, c, r);
                        if (name.equals("Water_glints")) check(map, what + ": the glints are saved right above the water", i == above);
                    }
                    check(map, what + ": is saved as it is", same);
                    int objects = 0;
                    NodeList all = saved.getElementsByTagName("object");
                    for (int i = 0; i < all.getLength(); i++) if (WaterTool.isOurs((Element) all.item(i))) objects++;
                    check(map, what + ": the zones are saved", objects == now.ours && objects > 0 || corners.stream().allMatch(c -> !editor.inMap(c[0], c[1]) || now.wet[c[0]][c[1]] < 0));
                }

                editor.undo();
                Water back = new Water(gp, editor);
                check(map, what + ": undone", back.same(first));
                editor.redo();
                check(map, what + ": done again", new Water(gp, editor).same(now));

                stroke(editor, corners, true); // rub it out
                Water dry = new Water(gp, editor);
                boolean gone = true;
                for (int[] c : corners) if (editor.inMap(c[0], c[1]) && dry.wet[c[0]][c[1]] >= 0) gone &= bit(dry.wet[c[0]][c[1]], 7) == 0;
                check(map, what + ": is land again", gone);
                if (Arrays.stream(first.wet).flatMapToInt(Arrays::stream).noneMatch(v -> v > 0) || first.isDryAround(corners)) check(map, what + ": leaves no zone, wall or glint", dry.ours == first.ours && dry.glints <= first.glints);
                editor.undo();
                editor.undo();
                check(map, what + ": all undone", new Water(gp, editor).same(first));
                strokes++;
            }
            if (onlyShore <= 0) testNature(map, gp, editor, random);
            int lakes = testLakes(map, gp, editor, random);
            check(map, "has room for lakes", lakes > 0);
            System.out.println((failures == before ? "ok    " : "FAIL  ") + strokes + " rivers and " + lakes + " lakes on " + id);
        }
    }

    /** Every preset grows its own; a painted area holds it, can be made bigger and smaller, and is one step to undo. */
    private static void testNature(File map, main.GamePanel gp, MapEditor editor, Random random) throws Exception {
        Nature nature = editor.nature;
        int cols = gp.tileM.currentMapCols, rows = gp.tileM.currentMapRows, ts = gp.tileSize;
        for (int i = 0; i < Nature.Look.values().length; i++) {
            int[] at = EditorPanel.lookAt(i);
            check(map, "preset " + i + " is inside the menu", at[0] >= 0 && at[0] + EditorPanel.LOOK_W <= 150);
        }
        check(map, "the nature menu is not too high", 95 + EditorPanel.natureHigh(8) <= 240 - 12); // where it begins, and the lowest screen
        // The place with the most open ground.
        int bx = 1, by = 1, most = -1, w = Math.min(18, cols - 2), h = Math.min(14, rows - 2);
        nature.set(true, false, 9, Nature.Look.MEADOW);
        for (int k = 0; k < 14; k++) {
            int x = 1 + random.nextInt(Math.max(1, cols - w - 1)), y = 1 + random.nextInt(Math.max(1, rows - h - 1));
            nature.fill(new gfx.geom.Rect(x, y, w, h));
            if (nature.seen().size() > most) {
                most = nature.seen().size();
                bx = x;
                by = y;
            }
            nature.letGo();
        }
        check(map, "something grows", most > 10);
        Water start = new Water(gp, editor);
        for (Nature.Look look : Nature.Look.values()) {
            String what = look.title + " preset";
            nature.set(true, false, 9, look);
            nature.fill(new gfx.geom.Rect(bx, by, w, h));
            int own = 0;
            java.util.Set<String> strange = new java.util.TreeSet<>();
            for (Nature.Seen s : nature.seen()) {
                boolean is = switch (s.type()) {
                    case "IT_GrassPatch" -> tile.Plants.of(s.value()).growsIn(look.home) || s.value().startsWith("reed");
                    case "IT_Prop" -> isOf(s.value(), look.home);
                    default -> look == Nature.Look.LUSH;
                };
                if (is) own++; else strange.add(s.value());
            }
            check(map, what + ": only its own, not " + strange, strange.isEmpty() && own > 0);

            // Painted
            nature.set(true, true, 9, look);
            java.util.Set<Long> cells = new java.util.HashSet<>(), more = new java.util.HashSet<>(), less = new java.util.HashSet<>();
            for (int c = 0; c < w; c++) for (int r = 0; r < h; r++) {
                long k = (long) (bx + c) << 32 | by + r;
                if (Math.hypot(c - w * 0.35, r - h * 0.5) < h * 0.45) cells.add(k);
                if (Math.hypot(c - w * 0.7, r - h * 0.5) < h * 0.4) more.add(k);
                if (Math.hypot(c - w * 0.3, r - h * 0.3) < h * 0.2) less.add(k);
            }
            nature.add(cells);
            List<Nature.Seen> first = nature.seen();
            check(map, what + ": stays in what was painted", isIn(first, cells, ts));
            nature.add(more);
            List<Nature.Seen> second = nature.seen();
            java.util.Set<Long> both = new java.util.HashSet<>(cells);
            both.addAll(more);
            check(map, what + ": more keeps the others", second.containsAll(first) && isIn(second, both, ts));
            nature.take(less);
            List<Nature.Seen> third = nature.seen(), left = new ArrayList<>(second);
            left.removeIf(s -> less.contains((long) Math.floorDiv(s.x() + ts / 2, ts) << 32 | Math.floorDiv(s.y() + ts / 2, ts)));
            check(map, what + ": takes away just those", third.size() == left.size() && third.containsAll(left));
            check(map, what + ": nothing stands in a wall", third.stream().filter(s -> s.type().equals("IT_Prop") && !tile.IT_Prop.grownIn("lush", "wall").contains(s.value())).noneMatch(s -> {
                gfx.geom.Rect f = tile.IT_Prop.footOf(gp, s.value());
                return gp.cChecker.hitsWall(new gfx.geom.Rect(f.x + s.x(), f.y + s.y(), f.width, f.height));
            }));
            int before = editor.objects.size();
            nature.keep();
            check(map, what + ": is kept", editor.objects.size() == before + third.size() && !nature.isShowing());
            if (!third.isEmpty()) editor.undo();
            check(map, what + ": undone", new Water(gp, editor).same(start));
        }
        nature.set(false, false, 5, Nature.Look.CAVE);
        nature.fill(new gfx.geom.Rect(bx, by, w, h));
        String here = tile.SecretArt.placeOf(gp);
        check(map, "\"This map\" grows what fits it", nature.seen().stream().filter(s -> s.type().equals("IT_GrassPatch")).allMatch(s -> tile.Plants.of(s.value()).growsIn(here) || tile.Plants.of(s.value()).growsIn("cave")));
        nature.letGo();
        nature.set(true, false, 5, Nature.Look.MEADOW);
    }

    private static boolean isOf(String prop, String place) {
        return tile.IT_Prop.isFrom(prop, place) || switch (place) {
            case "woods" -> List.of("Pin", "default").contains(prop);
            case "cave" -> prop.startsWith("Glow");
            case "lake" -> List.of("Pin", "default").contains(prop);
            case "village" -> List.of("default", "Yellow", "Fruit").contains(prop);
            default -> false;
        };
    }

    private static boolean isIn(List<Nature.Seen> all, java.util.Set<Long> cells, int ts) {
        // hanging plants begin above the cell they belong to
        return all.stream().filter(s -> !s.type().equals("IT_Vine")).filter(s -> !tile.IT_Prop.grownIn("lush", "wall").contains(s.value()))
            .allMatch(s -> cells.contains((long) Math.floorDiv(s.x() + ts / 2, ts) << 32 | Math.floorDiv(s.y() + ts / 2, ts)));
    }

    /** Choose a lake with a click and change it; another one stays as it is. */
    private static int testLakes(File map, main.GamePanel gp, MapEditor editor, Random random) throws Exception {
        WaterTool tool = editor.water;
        int done = 0, ts = gp.tileSize;
        for (int round = 0; round < 6; round++) {
            Water empty = new Water(gp, editor);
            int[][] at = new int[2][];
            for (int n = 0; n < 2; n++) for (int tries = 0; tries < 4000 && at[n] == null; tries++) {
                int c = 6 + random.nextInt(empty.wet.length - 12), r = 6 + random.nextInt(empty.wet[0].length - 12);
                boolean free = n == 0 || Math.max(Math.abs(c - at[0][0]), Math.abs(r - at[0][1])) > 12;
                for (int a = c - 5; a <= c + 5; a++) for (int b = r - 5; b <= r + 5; b++) free &= empty.wet[a][b] == 0;
                if (free) at[n] = new int[] { c, r };
            }
            if (at[1] == null) continue;
            done++;
            int shore = round % 2;
            editor.chooseShore(shore);
            while (tool.width() != 5) tool.widen(Integer.signum(5 - tool.width()));
            tool.letGo();
            tool.set(true, 3, false);
            stroke(editor, tool.corners(at[1][0] * ts + 8, at[1][1] * ts + 8), false);
            tool.letGo();
            stroke(editor, tool.corners(at[0][0] * ts + 8, at[0][1] * ts + 8), false);
            tool.letGo();
            String what = "lake " + round;
            java.util.Set<Long> its = tool.lakeAt(at[0][0], at[0][1]), other = tool.lakeAt(at[1][0], at[1][1]);
            Water start = new Water(gp, editor);
            int fresh = 0;
            for (int c = 0; c < start.wet.length; c++) for (int r = 0; r < start.wet[0].length; r++) if (start.wet[c][r] > 0 && empty.wet[c][r] == 0) fresh++;
            check(map, what + ": the two lakes are all new water", its != null && other != null && its.size() + other.size() == fresh);

            MapEditor.Edit click = new MapEditor.Edit();
            tool.press(at[0][0] * ts + 20, at[0][1] * ts + 20, true);
            check(map, what + ": a click waits", tool.waits(at[0][0] * ts + 24, at[0][1] * ts + 20));
            tool.complete(click, false);
            check(map, what + ": a click chooses it and paints nothing", click.isEmpty() && its.equals(tool.lake()));

            List<String> kindsOther = kinds(editor, other, gp);
            for (String[] step : new String[][] { { "Walk in", "block" }, { "Walk in", "swim  " }, { "Bank", "swim firm " }, { "Flow", "swim firm left" }, { "Flow", "swim firm right" }, { "Bank", "swim  right" } }) {
                Water was = new Water(gp, editor);
                press(tool, step[0]);
                List<String> now = kinds(editor, its, gp);
                check(map, what + ": " + step[0] + " makes it \"" + step[1] + "\", not " + now, now.equals(List.of(step[1].trim())));
                check(map, what + ": the other one stays", kinds(editor, other, gp).equals(kindsOther));
                editor.undo();
                check(map, what + ": " + step[0] + " undone", new Water(gp, editor).same(was));
                editor.redo();
            }
            String text = editor.textNow();
            check(map, what + ": flow is saved", text.contains("name=\"flows\" value=\"right\""));
            check(map, what + ": painting next to it keeps its settings", keeps(tool, editor, gp, its));

            Water before = new Water(gp, editor);
            tool.choose(at[0][0], at[0][1]);
            editor.chooseShore(1 - shore);
            tool.onShoreChanged();
            Water turned = new Water(gp, editor);
            boolean all = true, same = Arrays.deepEquals(turned.wet, before.wet);
            for (long k : its) {
                int c = (int) (k >> 32), r = (int) k;
                if (turned.wet[c][r] != 255) all &= tool.ground().points().containsKey(tool.shoreTile(c, r));
            }
            for (long k : other) all &= turned.tilesAt((int) (k >> 32), (int) k).equals(before.tilesAt((int) (k >> 32), (int) k));
            check(map, what + ": its whole shore is another, and only its", all);
            check(map, what + ": the water stays where it is", same);
            editor.undo();
            check(map, what + ": shore undone", new Water(gp, editor).same(before));

            tool.choose(at[0][0], at[0][1]);
            press(tool, "Glints"); // from many to none
            Water dull = new Water(gp, editor);
            boolean none = true;
            for (int l = 0; l < dull.names.size(); l++) if (dull.names.get(l).toLowerCase().matches("water_(glints|details)")) for (long k : its) none &= dull.tile(l, (int) (k >> 32), (int) k) == 0;
            check(map, what + ": no glints left", none);
            if (!dull.same(before)) editor.undo(); // a small one may never have had any

            tool.choose(at[0][0], at[0][1]);
            tool.delete();
            Water gone = new Water(gp, editor);
            boolean land = true;
            for (long k : its) land &= gone.wet[(int) (k >> 32)][(int) k] == 0;
            check(map, what + ": is taken away", land && kinds(editor, its, gp).equals(List.of("none")) && !tool.hasLake());
            check(map, what + ": but not the other", kinds(editor, other, gp).equals(kindsOther) && other.equals(tool.lakeAt(at[1][0], at[1][1])));
            editor.undo();
            check(map, what + ": and is back", new Water(gp, editor).same(before));
            for (int i = 0; i < 8; i++) editor.undo();
            check(map, what + ": all undone", new Water(gp, editor).same(empty));
            tool.letGo();
        }
        return done;
    }

    private static void press(WaterTool tool, String label) {
        List<MapEditor.Setting> all = new ArrayList<>();
        tool.addSettings(all);
        for (MapEditor.Setting s : all) if (s.label().equals(label)) {
            s.step().accept(1);
            return;
        }
        throw new IllegalStateException("no setting " + label);
    }

    /** A little water with other settings that touches nothing of the lake, one tile away. */
    private static boolean keeps(WaterTool tool, MapEditor editor, main.GamePanel gp, java.util.Set<Long> its) throws Exception {
        List<String> was = kinds(editor, its, gp);
        int right = 0, row = 0;
        for (long k : its) if ((int) (k >> 32) > right) { right = (int) (k >> 32); row = (int) k; }
        tool.letGo();
        tool.set(false, 0, false);
        stroke(editor, List.of(new int[] { right + 3, row }), false);
        boolean ok = kinds(editor, its, gp).equals(was);
        editor.undo();
        tool.letGo();
        tool.set(true, 3, false);
        return ok;
    }

    /** What the wet quarters of these cells are, each kind once. */
    private static List<String> kinds(MapEditor editor, java.util.Set<Long> cells, main.GamePanel gp) throws Exception {
        List<Object[]> boxes = new ArrayList<>();
        double k = gp.tileM.getMapTileSize() / 2.0;
        for (MapEditor.Placed p : editor.objects) if (WaterTool.ZONE.equals(p.type)) {
            Element e = TmxPatcher.parse(p.block);
            boxes.add(new Object[] { Double.parseDouble(e.getAttribute("x")) / k, Double.parseDouble(e.getAttribute("y")) / k, Double.parseDouble(e.getAttribute("width")) / k, Double.parseDouble(e.getAttribute("height")) / k,
                "swim " + Things.property(e, "bank") + " " + Things.property(e, "flows") });
        }
        for (MapEditor.Wall w : editor.walls) if (WaterTool.BLOCK.equals(w.element.getAttribute("name"))) {
            String[] far = ((Element) w.element.getElementsByTagName("polygon").item(0)).getAttribute("points").split(" ")[2].split(",");
            boxes.add(new Object[] { Double.parseDouble(w.element.getAttribute("x")) / k, Double.parseDouble(w.element.getAttribute("y")) / k, Double.parseDouble(far[0]) / k, Double.parseDouble(far[1]) / k, "block" });
        }
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (long key : cells) for (int q = 0; q < 4; q++) {
            int points = editor.water.wetAt((int) (key >> 32), (int) key);
            if (points > 0 && bit(points, new int[] { 7, 1, 5, 3 }[q]) == 0) continue;
            double x = (int) (key >> 32) * 2 + q % 2, y = (int) key * 2 + q / 2;
            String is = "none";
            for (Object[] b : boxes) if (x >= (double) b[0] && y >= (double) b[1] && x < (double) b[0] + (double) b[2] && y < (double) b[1] + (double) b[3]) is = (String) b[4];
            out.add(is.trim());
        }
        return new ArrayList<>(out);
    }

    private static MapEditor.Edit stroke(MapEditor editor, List<int[]> corners, boolean off) {
        MapEditor.Edit e = new MapEditor.Edit();
        WaterTool tool = editor.water;
        tool.startStroke();
        for (int i = 0; i < corners.size(); i += 40) { // bit by bit, as with the mouse
            List<int[]> some = corners.subList(i, Math.min(corners.size(), i + 40));
            tool.touch(some);
            tool.lay(e, tool.result(some, tool.layer(), off), tool.layer());
        }
        tool.complete(e, off);
        editor.finish(e);
        return e;
    }

    /** All that the water tool may change on a map. */
    private static final class Water {
        final int[][] wet;
        final List<int[][]> tiles = new ArrayList<>();
        final List<byte[][]> flips = new ArrayList<>();
        final java.util.Set<Object> all = new java.util.HashSet<>(), foreign = new java.util.HashSet<>();
        final List<double[]> boxes = new ArrayList<>(); // of the tool, in halves of tiles, and their kind
        final List<String> names;
        int ours, glints;

        Water(main.GamePanel gp, MapEditor editor) throws Exception {
            int cols = gp.tileM.currentMapCols, rows = gp.tileM.currentMapRows;
            names = new ArrayList<>(gp.tileM.layerNames);
            wet = new int[cols][rows];
            for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) wet[c][r] = editor.water.wetAt(c, r);
            for (int l = 0; l < names.size(); l++) {
                int[][] layer = gp.tileM.mapLayers.get(l).clone();
                byte[][] flip = gp.tileM.mapFlipLayers.get(l).clone();
                for (int c = 0; c < layer.length; c++) {
                    layer[c] = layer[c].clone();
                    flip[c] = flip[c].clone();
                }
                if (names.get(l).toLowerCase().matches("water_(glints|details)")) for (int[] column : layer) for (int gid : column) if (gid != 0) glints++;
                tiles.add(layer);
                flips.add(flip);
            }
            for (MapEditor.Placed p : editor.objects) {
                if (WaterTool.ZONE.equals(p.type)) add(p, TmxPatcher.parse(p.block), gp);
                else if (all.add(p)) foreign.add(p);
            }
            for (MapEditor.Wall w : editor.walls) add(w, w.element, gp);
        }

        private void add(Object o, Element e, main.GamePanel gp) {
            all.add(o);
            if (!WaterTool.isOurs(e)) {
                foreign.add(o);
                return;
            }
            ours++;
            double k = gp.tileM.getMapTileSize() / 2.0;
            boolean wall = WaterTool.BLOCK.equals(e.getAttribute("name"));
            String[] far = wall ? ((Element) e.getElementsByTagName("polygon").item(0)).getAttribute("points").split(" ")[2].split(",") : new String[] { e.getAttribute("width"), e.getAttribute("height") };
            boxes.add(new double[] { Double.parseDouble(e.getAttribute("x")) / k, Double.parseDouble(e.getAttribute("y")) / k, Double.parseDouble(far[0]) / k, Double.parseDouble(far[1]) / k, wall ? 2 : 1 });
        }

        int kind(int x, int y) {
            for (double[] b : boxes) if (x >= b[0] && y >= b[1] && x < b[0] + b[2] && y < b[1] + b[3]) return (int) b[4];
            return 0;
        }

        List<Integer> tilesAt(int c, int r) {
            List<Integer> out = new ArrayList<>();
            for (int l = 0; l < tiles.size(); l++) out.add(tile(l, c, r));
            return out;
        }

        int tile(int l, int c, int r) { return l < tiles.size() ? tiles.get(l)[c][r] : 0; }

        /** A layer that has come since then may be there, but empty. */
        boolean same(Water o) {
            for (int l = 0; l < Math.max(tiles.size(), o.tiles.size()); l++) {
                if (l < tiles.size() && l < o.tiles.size()) {
                    if (!Arrays.deepEquals(tiles.get(l), o.tiles.get(l)) || !Arrays.deepEquals(flips.get(l), o.flips.get(l))) return false;
                } else for (int[] column : (l < tiles.size() ? tiles : o.tiles).get(l)) for (int gid : column) if (gid != 0) return false;
            }
            return all.equals(o.all);
        }

        boolean isDryAround(List<int[]> corners) {
            for (int[] at : corners) for (int c = at[0] - 3; c <= at[0] + 3; c++) for (int r = at[1] - 3; r <= at[1] + 3; r++) if (c >= 0 && r >= 0 && c < wet.length && r < wet[0].length && wet[c][r] > 0) return false;
            return true;
        }

        int gaps() {
            int n = 0;
            for (int c = 0; c < wet.length; c++) for (int r = 0; r < wet[0].length; r++) {
                int here = wet[c][r];
                if (here < 0) continue;
                if (c + 1 < wet.length && wet[c + 1][r] >= 0 && !(bit(here, 1) == bit(wet[c + 1][r], 7) && bit(here, 2) == bit(wet[c + 1][r], 6) && bit(here, 3) == bit(wet[c + 1][r], 5))) n++;
                if (r + 1 < wet[0].length && wet[c][r + 1] >= 0 && !(bit(here, 5) == bit(wet[c][r + 1], 7) && bit(here, 4) == bit(wet[c][r + 1], 0) && bit(here, 3) == bit(wet[c][r + 1], 1))) n++;
            }
            return n;
        }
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
