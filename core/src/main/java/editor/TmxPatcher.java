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
        return freePlace && !b.contains("\"freePlace\"") ? withProperty(b, "freePlace", "bool", "true") : b;
    }

    /**
     * The same object with one custom property set, or taken away if {@code value} is null. All others stay as written.
     *
     * @param type Tiled's type ("int", "bool"...), or null for a string
     */
    public static String withProperty(String block, String name, String type, String value) {
        String line = value == null ? "" : "\n    <property name=\"" + name + "\""
            + (type == null ? "" : " type=\"" + type + "\"") + " value=\"" + escape(value) + "\"/>";
        Matcher old = Pattern.compile("(?:\\r?\\n)?[ \\t]*<property\\s+name=\"" + Pattern.quote(name)
            + "\"(?:[^>]*/>|[^>]*>.*?</property>)", Pattern.DOTALL).matcher(block);
        if (old.find()) {
            return (block.substring(0, old.start()) + line + block.substring(old.end()))
                .replaceFirst("(?:\\r?\\n)?[ \\t]*<properties>\\s*</properties>", "");
        }
        if (value == null) return block;
        int props = block.indexOf("<properties>");
        if (props >= 0) return block.substring(0, props + 12) + line + block.substring(props + 12);
        line = "\n   <properties>" + line + "\n   </properties>";
        int tagEnd = block.indexOf('>');
        return block.charAt(tagEnd - 1) == '/'
            ? block.substring(0, tagEnd - 1) + ">" + line + "\n  </object>"
            : block.substring(0, tagEnd + 1) + line + block.substring(tagEnd + 1);
    }

    // ── The map's own properties ─────────────────────────────────────────────

    private static final Pattern PROPERTY = Pattern.compile("[ \\t]*<property\\b[^>]*?(?:/>|>.*?</property>)(?:\\r?\\n)?", Pattern.DOTALL);

    /** Where the properties of the map itself stand, from their opening tag to behind their closing one; null if there are none. */
    private static int[] mapPropertyBlock(String text) throws IOException {
        String tag = mapTag(text);
        int from = text.indexOf(tag) + tag.length(), at = from;
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
        if (!text.startsWith("<properties>", at)) return null;
        return new int[] { at, text.indexOf("</properties>", at) + 13 };
    }

    /** Each one as name, type (null for a string) and value. */
    public static List<String[]> mapProperties(String text) throws IOException {
        List<String[]> out = new ArrayList<>();
        int[] block = mapPropertyBlock(text);
        if (block == null) return out;
        org.w3c.dom.NodeList all = parse(text.substring(block[0], block[1])).getElementsByTagName("property");
        for (int i = 0; i < all.getLength(); i++) {
            Element p = (Element) all.item(i);
            out.add(new String[] { p.getAttribute("name"), p.hasAttribute("type") ? p.getAttribute("type") : null, p.hasAttribute("value") ? p.getAttribute("value") : p.getTextContent() });
        }
        return out;
    }

    /** The map with one of its own properties set, in Tiled's order by name, or taken away if {@code value} is null. */
    public static String withMapProperty(String text, String name, String type, String value) throws IOException {
        String eol = text.contains("\r\n") ? "\r\n" : "\n", line = value == null ? "" : "  <property name=\"" + name + "\"" + (type == null ? "" : " type=\"" + type + "\"") + " value=\"" + escape(value) + "\"/>" + eol;
        int[] block = mapPropertyBlock(text);
        if (block == null) {
            if (value == null) return text;
            String tag = mapTag(text);
            int at = text.indexOf(tag) + tag.length();
            return text.substring(0, at) + eol + " <properties>" + eol + line + " </properties>" + text.substring(at);
        }
        Matcher m = PROPERTY.matcher(text).region(block[0] + 12, block[1]);
        int before = -1, last = -1, count = 0;
        while (m.find()) {
            count++;
            String other = attr(m.group(), "name");
            if (name.equals(other)) {
                if (value != null) return text.substring(0, m.start()) + line + text.substring(m.end());
                int from = m.start(), to = m.end();
                if (count > 1 || m.find()) return text.substring(0, from) + text.substring(to);
                int start = block[0]; // it was the only one
                while (start > 0 && Character.isWhitespace(text.charAt(start - 1))) start--;
                return text.substring(0, start) + text.substring(block[1]);
            }
            if (before < 0 && other != null && other.compareTo(name) > 0) before = m.start();
            last = m.end();
        }
        if (value == null) return text;
        int at = before >= 0 ? before : last;
        return at < 0 ? text.substring(0, block[0] + 12) + eol + line + " " + text.substring(block[1] - 13) : text.substring(0, at) + line + text.substring(at);
    }

    /** A number of the object's own tag, or 0. */
    static double number(String block, String name) {
        String v = attr(block.substring(0, block.indexOf('>')), name);
        try {
            return v == null ? 0 : Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String written(double v) {
        double r = Math.round(v * 1000) / 1000.0;
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    /** The same object somewhere else. */
    static String at(String block, double x, double y) { return setAttr(setAttr(block, "x", written(x)), "y", written(y)); }

    /** A copy of it that is not the same object any more. */
    static String copied(String block) { return setAttr(block, "id", "0"); }

    /** Its outline turned left to right around its own position. A box still has to be moved by its width. */
    static String mirrored(String block) {
        double turn = number(block, "rotation");
        if (turn != 0) block = setAttr(block, "rotation", written(-turn));
        Matcher m = Pattern.compile("points=\"([^\"]*)\"").matcher(block);
        if (!m.find()) return block;
        StringBuilder out = new StringBuilder();
        for (String p : m.group(1).trim().split("\\s+")) {
            String[] xy = p.split(",");
            out.append(out.length() == 0 ? "" : " ").append(written(-Double.parseDouble(xy[0]))).append(',').append(xy[1]);
        }
        return block.substring(0, m.start(1)) + out + block.substring(m.end(1));
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** The map with one more empty tile layer after all others. Its id is the one that was the next before. */
    static String withLayer(String text, String name) throws IOException { return withLayer(text, name, -1); }

    /** @param above the id of the layer it comes right above, or -1 for above them all */
    static String withLayer(String text, String name, int above) throws IOException {
        String tag = mapTag(text), eol = text.contains("\r\n") ? "\r\n" : "\n";
        int id = nextLayerId(text), cols = Integer.parseInt(attr(tag, "width")), rows = Integer.parseInt(attr(tag, "height"));
        String row = "0,".repeat(cols), data = (row + eol).repeat(rows);
        StringBuilder s = new StringBuilder(eol).append(" <layer id=\"").append(id).append("\" name=\"").append(name).append("\" width=\"").append(cols).append("\" height=\"").append(rows).append("\">").append(eol)
            .append("  <properties>").append(eol).append("   <property name=\"render\" value=\"background\"/>").append(eol).append("  </properties>").append(eol)
            .append("  <data encoding=\"csv\">").append(eol).append(data, 0, data.length() - eol.length() - 1).append(eol).append("</data>").append(eol).append(" </layer>");
        int last = text.lastIndexOf("</layer>"), group = text.lastIndexOf("</group>");
        int at = group > last ? group + "</group>".length() : last + "</layer>".length();
        if (above >= 0) {
            Matcher layer = Pattern.compile("<layer\\b[^>]*\\sid=\"" + above + "\"[^>]*>").matcher(text);
            if (!layer.find()) throw new IOException("tile layer " + above + " is no longer in the file");
            at = text.indexOf("</layer>", layer.end()) + "</layer>".length();
        }
        return setMapAttr(text.substring(0, at) + s + text.substring(at), "nextlayerid", id + 1);
    }

    static int nextLayerId(String text) throws IOException { return Integer.parseInt(attr(mapTag(text), "nextlayerid")); }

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
    private static final java.util.Map<Path, String> written = new java.util.HashMap<>();

    /** True if this file holds what the editor itself last wrote there. */
    public static boolean isOurWriting(File file) {
        String ours = written.get(file.toPath().toAbsolutePath().normalize());
        try {
            return ours != null && ours.equals(read(file));
        } catch (IOException e) {
            return false;
        }
    }

    public static void write(File file, String text) throws IOException {
        parse(text);
        Path target = file.toPath();
        Path tmp = target.resolveSibling(file.getName() + ".tmp");
        try {
            Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
            written.put(target.toAbsolutePath().normalize(), text);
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
