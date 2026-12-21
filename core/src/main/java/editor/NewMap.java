package editor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes a new map out of the text of one that is there: the same tilesets, terrain sets, layers and settings, but empty,
 * with only ground, a wall round the edge and a spot to arrive at.
 */
final class NewMap {

    private NewMap() { }

    private static final long GID = 0x1FFFFFFFL; // without Tiled's flip bits
    /** Settings that belong to that one map and not to how it looks. */
    private static final Set<String> ITS_OWN = Set.of("actTitle", "actTitleNewGameOnly", "mapName", "mapId", "dialogueTrigger", "dialogueTriggerDuration", "spawnCol", "spawnRow",
        "tensionBeats", "lightLevel");
    private static final Set<String> WEATHERS = Set.of("CLEAR", "SHOWERS", "INDOORS", "RAIN", "STORM", "SNOW");

    private static final Pattern LAYER = Pattern.compile("<layer\\b[^>]*>.*?</layer>", Pattern.DOTALL);
    private static final Pattern DATA = Pattern.compile("(<data\\b[^>]*>)(.*?)(</data>)", Pattern.DOTALL);
    private static final Pattern GROUP = Pattern.compile("(<objectgroup\\b[^>]*?)(?:/>|>.*?</objectgroup>)", Pattern.DOTALL);

    /** @param rim this many tiles around the floor stay dark, for a cave or a house */
    static String emptied(String from, String title, int cols, int rows, int rim) throws IOException {
        if (TmxPatcher.isInfinite(from)) throw new IOException("infinite maps cannot be copied");
        String eol = from.contains("\r\n") ? "\r\n" : "\n";
        String text = settings(from, title, eol);
        String tag = text.substring(text.indexOf("<map"), text.indexOf('>', text.indexOf("<map")) + 1);
        int tile = number(tag, "tilewidth");

        // Layers
        StringBuilder out = new StringBuilder();
        Matcher m = LAYER.matcher(text);
        int at = 0;
        boolean floor = false;
        while (m.find()) {
            String layer = m.group(), open = layer.substring(0, layer.indexOf('>') + 1), name = attr(open, "name").toLowerCase();
            Matcher data = DATA.matcher(layer);
            if (!data.find() || !"csv".equals(attr(data.group(1), "encoding"))) throw new IOException("the layer " + name + " is not stored as CSV");
            long[] cells = java.util.Arrays.stream(data.group(2).trim().split("\\s*,\\s*")).mapToLong(Long::parseLong).toArray();
            boolean ground = !floor && (name.startsWith("ground") || name.startsWith("floor"));
            floor |= ground;
            boolean under = count(cells) * 20 >= cells.length * 19L; // it lies under everything
            List<Long> tiles = ground || under ? main(cells, rim > 0) : List.of();
            String body = data.group(1) + eol + csv(tiles, cols, rows, ground ? rim : 0, eol) + data.group(3);
            out.append(text, at, m.start()).append(size(open, cols, rows)).append(layer, open.length(), data.start()).append(body).append(layer.substring(data.end()));
            at = m.end();
        }
        if (!floor) throw new IOException("the map it is made from has no layer named Ground");
        text = out.append(text.substring(at)).toString();

        // Things
        out = new StringBuilder();
        m = GROUP.matcher(text);
        at = 0;
        boolean walls = false, events = false;
        while (m.find()) {
            String name = attr(m.group(1) + " ", "name");
            out.append(text, at, m.start());
            boolean wall = !walls && "Collision".equals(name), event = !events && "Events".equals(name);
            if (wall) out.append(m.group(1)).append('>').append(eol).append(edge(cols, rows, rim, tile, eol)).append(" </objectgroup>");
            else if (event) out.append(m.group(1)).append('>').append(eol).append(arrival(cols, rows, tile, eol)).append(" </objectgroup>");
            else out.append(m.group(1)).append("/>");
            walls |= wall;
            events |= event;
            at = m.end();
        }
        text = out.append(text.substring(at)).toString();
        int next = number(tag, "nextlayerid");
        String more = "";
        if (!walls) more += " <objectgroup id=\"" + next++ + "\" name=\"Collision\">" + eol + edge(cols, rows, rim, tile, eol) + " </objectgroup>" + eol;
        if (!events) more += " <objectgroup id=\"" + next++ + "\" name=\"Events\">" + eol + arrival(cols, rows, tile, eol) + " </objectgroup>" + eol;
        int end = text.lastIndexOf("</map>");
        text = text.substring(0, end) + more + text.substring(end);
        String made = set(set(size(tag, cols, rows), "nextlayerid", next), "nextobjectid", 6);
        return text.replace(tag, made);
    }

    // ── Settings ─────────────────────────────────────────────────────────────

    private static String settings(String text, String title, String eol) throws IOException {
        for (String[] p : TmxPatcher.mapProperties(text)) {
            if (ITS_OWN.contains(p[0]) || "weather".equals(p[0]) && !WEATHERS.contains(p[2].trim().toUpperCase())) text = TmxPatcher.withMapProperty(text, p[0], null, null);
        }
        text = TmxPatcher.withMapProperty(text, "actTitle", null, title);
        return TmxPatcher.withMapProperty(text, "mapName", null, title);
    }

    // ── Tiles ────────────────────────────────────────────────────────────────

    private static int count(long[] cells) {
        int n = 0;
        for (long c : cells) if ((c & GID) != 0) n++;
        return n;
    }

    /** The tile it is made of most, or for a floor of boards the few it is made of. */
    private static List<Long> main(long[] cells, boolean several) {
        Map<Long, Integer> count = new HashMap<>();
        for (long c : cells) if ((c & GID) != 0) count.merge(c, 1, Integer::sum);
        List<Map.Entry<Long, Integer>> most = new ArrayList<>(count.entrySet());
        most.sort((a, b) -> b.getValue() != a.getValue().intValue() ? b.getValue() - a.getValue() : Long.compare(a.getKey(), b.getKey()));
        List<Long> out = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : most) if (out.isEmpty() || several && e.getValue() * 3 > most.get(0).getValue() * 2) out.add(e.getKey());
        return out;
    }

    private static String csv(List<Long> tiles, int cols, int rows, int rim, String eol) {
        Random random = new Random(7);
        StringBuilder s = new StringBuilder(cols * rows * 3);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                boolean on = !tiles.isEmpty() && c >= rim && r >= rim && c < cols - rim && r < rows - rim;
                s.append(on ? tiles.get(random.nextInt(tiles.size())) : 0);
                if (r < rows - 1 || c < cols - 1) s.append(',');
            }
            s.append(eol);
        }
        return s.toString();
    }

    // ── Things ───────────────────────────────────────────────────────────────

    private static String edge(int cols, int rows, int rim, int tile, String eol) {
        int d = Math.max(1, rim), w = cols * tile, h = rows * tile, t = d * tile;
        int[][] walls = { { 0, 0, w, t }, { 0, h - t, w, t }, { 0, t, t, h - t * 2 }, { w - t, t, t, h - t * 2 } };
        StringBuilder s = new StringBuilder();
        int id = 1;
        for (int[] b : walls) {
            s.append("  <object id=\"").append(id++).append("\" name=\"edge\" x=\"").append(b[0]).append("\" y=\"").append(b[1])
                .append("\" width=\"").append(b[2]).append("\" height=\"").append(b[3]).append("\"/>").append(eol);
        }
        return s.toString();
    }

    private static String arrival(int cols, int rows, int tile, String eol) {
        return ("  <object id=\"5\" name=\"Arrival spot\" type=\"SpawnPoint\" x=\"" + cols / 2 * tile + "\" y=\"" + rows / 2 * tile + "\">\n   <properties>\n"
            + "    <property name=\"id\" value=\"start\"/>\n   </properties>\n   <point/>\n  </object>\n").replace("\n", eol);
    }

    // ── Text ─────────────────────────────────────────────────────────────────

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\s" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : "";
    }

    private static int number(String tag, String name) throws IOException {
        try {
            return Integer.parseInt(attr(tag, name));
        } catch (NumberFormatException e) {
            throw new IOException("the map says no " + name);
        }
    }

    private static String set(String tag, String name, int value) { return tag.replaceFirst("(\\s" + name + "=\")[^\"]*\"", "$1" + value + "\""); }
    private static String size(String tag, int cols, int rows) { return set(set(tag, "width", cols), "height", rows); }
}
