package editor;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;

/**
 * Applies map-editor changes to a .tmx by editing its text in place.
 *
 * <p>Deliberately not a parse-and-rewrite: everything the editor did not touch stays byte-identical,
 * so git diffs show only the real edits and nothing Tiled stores can be lost. Because changes are
 * expressed as edits rather than a whole map, they can be applied to whatever is on disk at save
 * time, which keeps anything saved from Tiled while the game was running.
 */
public final class TmxPatcher {

    private TmxPatcher() {}

    /** One changed tile cell. {@code rawGid} includes Tiled's flip bits, as stored in the file. */
    public record TileEdit(int layerId, int col, int row, long rawGid) {}

    /** The patched text, plus the added objects as written (with their final ids), in input order. */
    public record Result(String text, List<String> addedBlocks) {}

    private static final Pattern MAP_TAG   = Pattern.compile("<map\\b[^>]*>");
    private static final Pattern GROUP_TAG = Pattern.compile("<objectgroup\\b[^>]*>");
    private static final Pattern OBJECT_TAG = Pattern.compile("<object\\b[^>]*>");
    private static final Pattern DATA_TAG  = Pattern.compile("<data\\b[^>]*>");

    // ── Reading ──────────────────────────────────────────────────────────────

    /** Source text of every {@code <object>} in the map's InteractiveTiles layers. */
    public static List<String> interactiveObjects(String text) { return objectsIn(text, INTERACTIVE); }

    /** Source text of every {@code <object>} in the object layers whose name matches. */
    public static List<String> objectsIn(String text, Predicate<String> layerName) {
        List<String> out = new ArrayList<>();
        for (int[] g : groups(text, layerName)) {
            Matcher m = OBJECT_TAG.matcher(text).region(g[0], g[1]);
            while (m.find()) out.add(text.substring(m.start(), objectEnd(text, m)));
        }
        return out;
    }

    /** The numeric id of an object block. */
    public static int idOf(String objectBlock) {
        return Integer.parseInt(attr(objectBlock.substring(0, objectBlock.indexOf('>') + 1), "id"));
    }

    public static Element parse(String xml) throws IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            return f.newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
        } catch (Exception e) {
            throw new IOException("not valid XML: " + e.getMessage(), e);
        }
    }

    /** Infinite maps store their tiles in chunks, which this class does not handle. */
    public static boolean isInfinite(String text) throws IOException {
        return "1".equals(attr(mapTag(text), "infinite"));
    }

    public static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    // ── Patching ─────────────────────────────────────────────────────────────

    /**
     * @param removedIds  InteractiveTiles object ids to delete; ids no longer in the file are ignored
     * @param addedBlocks {@code <object>} elements to insert; their ids are reassigned
     * @throws IOException if an edit no longer fits the file (layer deleted, map resized...)
     */
    public static Result apply(String text, List<TileEdit> tiles, Collection<Integer> removedIds,
                               List<String> addedBlocks) throws IOException {
        Map<Integer, List<TileEdit>> byLayer = new HashMap<>();
        for (TileEdit t : tiles) byLayer.computeIfAbsent(t.layerId(), k -> new ArrayList<>()).add(t);
        for (Map.Entry<Integer, List<TileEdit>> e : byLayer.entrySet()) {
            text = patchLayer(text, e.getKey(), e.getValue());
        }
        return applyObjects(text, INTERACTIVE, "InteractiveTiles", removedIds, addedBlocks);
    }

    /**
     * Delete and insert objects in the object layers whose name matches.
     *
     * @param newLayerName name of the layer to create if the map has no matching one
     */
    public static Result applyObjects(String text, Predicate<String> layerName, String newLayerName,
                                      Collection<Integer> removedIds, List<String> addedBlocks) throws IOException {
        for (int id : removedIds) text = removeObject(text, layerName, id);
        List<String> written = new ArrayList<>();
        if (!addedBlocks.isEmpty()) text = insertObjects(text, layerName, newLayerName, addedBlocks, written);
        return new Result(text, written);
    }

    /**
     * The same object at another position (map pixels), with everything else it stores kept.
     *
     * @param freePlace flag it to use that exact position instead of snapping to the tile grid
     */
    public static String moved(String block, long x, long y, boolean freePlace) {
        String b = setAttr(setAttr(block, "x", String.valueOf(x)), "y", String.valueOf(y));
        if (!freePlace || b.contains("\"freePlace\"")) return b;
        String prop = "\n    <property name=\"freePlace\" type=\"bool\" value=\"true\"/>";
        int props = b.indexOf("<properties>");
        if (props >= 0) return b.substring(0, props + 12) + prop + b.substring(props + 12);
        prop = "\n   <properties>" + prop + "\n   </properties>";
        int tagEnd = b.indexOf('>');
        return b.charAt(tagEnd - 1) == '/'
            ? b.substring(0, tagEnd - 1) + ">" + prop + "\n  </object>"
            : b.substring(0, tagEnd + 1) + prop + b.substring(tagEnd + 1);
    }

    private static String patchLayer(String text, int layerId, List<TileEdit> edits) throws IOException {
        Matcher layer = Pattern.compile("<layer\\b[^>]*\\sid=\"" + layerId + "\"[^>]*>").matcher(text);
        if (!layer.find()) throw new IOException("tile layer " + layerId + " is no longer in the file");
        int width = Integer.parseInt(attr(layer.group(), "width"));
        int height = Integer.parseInt(attr(layer.group(), "height"));

        int layerEnd = text.indexOf("</layer>", layer.end());
        Matcher data = DATA_TAG.matcher(text);
        if (layerEnd < 0 || !data.find(layer.end()) || data.start() > layerEnd
                || !"csv".equals(attr(data.group(), "encoding"))) {
            throw new IOException("tile layer " + layerId + " is not stored as CSV");
        }
        int start = data.end(), end = text.indexOf("</data>", start);

        Map<Integer, Long> wanted = new HashMap<>();
        for (TileEdit t : edits) {
            if (t.col() < 0 || t.row() < 0 || t.col() >= width || t.row() >= height) {
                throw new IOException("cell " + t.col() + "," + t.row() + " is outside layer " + layerId);
            }
            wanted.put(t.row() * width + t.col(), t.rawGid());
        }

        // Copy the CSV through, swapping only the numbers at the edited positions.
        StringBuilder out = new StringBuilder(text.length() + edits.size() * 4);
        out.append(text, 0, start);
        int index = 0, i = start;
        while (i < end) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') { out.append(c); i++; continue; }
            int from = i;
            while (i < end && text.charAt(i) >= '0' && text.charAt(i) <= '9') i++;
            Long gid = wanted.get(index++);
            if (gid != null) out.append(gid.longValue()); else out.append(text, from, i);
        }
        if (index != width * height) {
            throw new IOException("layer " + layerId + " has " + index + " cells, expected " + width * height);
        }
        return out.append(text, end, text.length()).toString();
    }

    private static String removeObject(String text, Predicate<String> layerName, int id) {
        for (int[] g : groups(text, layerName)) {
            Matcher m = OBJECT_TAG.matcher(text).region(g[0], g[1]);
            while (m.find()) {
                int end = objectEnd(text, m);
                if (!String.valueOf(id).equals(attr(m.group(), "id"))) continue;
                // Take the whole line(s): leading indentation and the trailing newline.
                int start = m.start();
                while (start > 0 && (text.charAt(start - 1) == ' ' || text.charAt(start - 1) == '\t')) start--;
                if (end < text.length() && text.charAt(end) == '\r') end++;
                if (end < text.length() && text.charAt(end) == '\n') end++;
                return text.substring(0, start) + text.substring(end);
            }
        }
        return text;
    }

    private static String insertObjects(String text, Predicate<String> layerName, String newLayerName,
                                        List<String> blocks, List<String> written) throws IOException {
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        int nextId = Integer.parseInt(attr(mapTag(text), "nextobjectid"));

        StringBuilder objects = new StringBuilder();
        for (String block : blocks) {
            String b = setAttr(block, "id", String.valueOf(nextId++)).replace("\r\n", "\n").replace("\n", eol);
            written.add(b);
            objects.append("  ").append(b).append(eol);
        }
        text = setMapAttr(text, "nextobjectid", nextId);

        List<int[]> groups = groups(text, layerName);
        if (groups.isEmpty()) {
            int layerId = Integer.parseInt(attr(mapTag(text), "nextlayerid"));
            text = setMapAttr(text, "nextlayerid", layerId + 1);
            int at = text.lastIndexOf("</map>");
            return text.substring(0, at) + " <objectgroup id=\"" + layerId + "\" name=\"" + newLayerName + "\">" + eol
                + objects + " </objectgroup>" + eol + text.substring(at);
        }

        int bodyStart = groups.get(0)[0], bodyEnd = groups.get(0)[1];
        if (bodyStart == bodyEnd && text.startsWith("/>", bodyStart - 2)) {
            // <objectgroup .../> has no body yet: open it up.
            return text.substring(0, bodyStart - 2) + ">" + eol + objects + " </objectgroup>"
                + text.substring(bodyStart);
        }
        int at = bodyEnd; // step back over the closing tag's own indentation
        while (at > bodyStart && (text.charAt(at - 1) == ' ' || text.charAt(at - 1) == '\t')) at--;
        return text.substring(0, at) + objects + text.substring(at);
    }

    // ── Writing ──────────────────────────────────────────────────────────────

    /** Replace {@code file}, but only once the new text is fully on disk and known to parse. */
    public static void write(File file, String text) throws IOException {
        parse(text);
        Path target = file.toPath();
        Path tmp = target.resolveSibling(file.getName() + ".tmp");
        try {
            Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ── Text helpers ─────────────────────────────────────────────────────────

    // Same aliases as MapObjectLoader.resolveObjectGroupName.
    private static final Predicate<String> INTERACTIVE = name ->
        Set.of("interactivetiles", "interacttiles", "interactive").contains(name.trim().toLowerCase());

    /** {bodyStart, bodyEnd} of each matching object layer; both equal for a self-closed one. */
    private static List<int[]> groups(String text, Predicate<String> layerName) {
        List<int[]> out = new ArrayList<>();
        Matcher m = GROUP_TAG.matcher(text);
        while (m.find()) {
            String name = attr(m.group(), "name");
            if (name == null || !layerName.test(name)) continue;
            int end = m.group().endsWith("/>") ? m.end() : text.indexOf("</objectgroup>", m.end());
            out.add(new int[]{ m.end(), end });
        }
        return out;
    }

    private static int objectEnd(String text, Matcher openTag) {
        if (openTag.group().endsWith("/>")) return openTag.end();
        return text.indexOf("</object>", openTag.end()) + "</object>".length();
    }

    private static String mapTag(String text) throws IOException {
        Matcher m = MAP_TAG.matcher(text);
        if (!m.find()) throw new IOException("no <map> element");
        return m.group();
    }

    private static String setMapAttr(String text, String name, int value) throws IOException {
        String tag = mapTag(text);
        int at = text.indexOf(tag);
        return text.substring(0, at) + setAttr(tag, name, String.valueOf(value)) + text.substring(at + tag.length());
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\s" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    private static String setAttr(String xml, String name, String value) {
        return Pattern.compile("(\\s" + name + "=\")[^\"]*\"").matcher(xml)
            .replaceFirst("$1" + Matcher.quoteReplacement(value) + "\"");
    }
}
