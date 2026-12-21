package editor;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import gfx.GdxRenderer;
import main.GamePanel;
import tile.TileManager;
import ui.PixelUi;

/** Looks for a word in everything the editor can place, and remembers the favourites and what was used last. */
final class Finder {

    static final String FILE = "favourites.json";
    private static final int LAST = 8, TEXT_ROW = 12;

    /** One line of the list: a few pictures, or else a text: a heading, a tileset (its number from 0) or a remark. */
    private record Line(String text, List<EditorPanel.Item> items, int tileset) {}
    private static final int HEADING = -1, REMARK = -2;

    private record Name(String type, String value) {}

    private final GamePanel gp;
    private final MapEditor editor;
    private final EditorPanel panel;
    private final StringBuilder query = new StringBuilder();
    private boolean focus, skip; // skip: the F that opened it also arrives as a letter
    private int scroll;
    private List<Name> favourites, last;

    Finder(GamePanel gp, MapEditor editor, EditorPanel panel) {
        this.gp = gp;
        this.editor = editor;
        this.panel = panel;
    }

    boolean isTyping() { return focus; }

    void start() {
        focus = skip = true;
        query.setLength(0);
        scroll = 0;
    }

    void stop() { focus = false; }
    void tick() { skip = false; }

    void type(char c) {
        if (skip) return;
        if (c == '\b') query.setLength(Math.max(0, query.length() - 1));
        else if (c >= ' ' && c != 127 && query.length() < 24) query.append(c);
        scroll = 0;
    }

    /** Enter: take the first one. */
    void takeFirst() {
        for (Line l : lines()) {
            if (l.items != null) panel.take(l.items.get(0));
            else if (l.tileset >= 0) panel.takeSheet(l.tileset);
            else continue;
            return;
        }
        editor.say("Nothing to take");
    }

    // ── What there is ────────────────────────────────────────────────────────

    /** Every word has to be in one of its names. */
    static boolean fits(String words, String... names) {
        String all = String.join(" ", names).toLowerCase().replace('_', ' ');
        for (String w : words.toLowerCase().trim().split("\\s+")) if (!all.contains(w)) return false;
        return true;
    }

    /** The word for all that a tool can place finds everything of it. */
    private static String kinds(Tool t) {
        return switch (t) {
            case FLOWER -> "plant";
            case TREE -> "tree";
            case CHEST -> "item";
            case DOOR -> "way exit";
            case SECRET -> "secret puzzle";
            default -> t.title;
        };
    }

    List<EditorPanel.Item> find(String words) {
        List<EditorPanel.Item> out = new ArrayList<>();
        for (Tool t : Tool.values()) for (EditorPanel.Item it : panel.itemsOf(t)) if (fits(words, it.label(), it.value(), kinds(t))) out.add(it);
        return out;
    }

    private List<Line> lines() {
        List<Line> out = new ArrayList<>();
        String words = query.toString();
        if (words.isBlank()) {
            section(out, "Last used", named(last()), "Nothing yet.");
            section(out, "Favourites", named(favourites()), "Click the star beside a name.");
            return out;
        }
        rows(out, find(words));
        List<TileManager.Tileset> sheets = gp.tileM.getTilesets();
        for (int i = 0; i < sheets.size(); i++) if (fits(words, sheets.get(i).name())) out.add(new Line(EditorPanel.pretty(sheets.get(i).name()), null, i));
        if (out.isEmpty()) out.add(new Line("Nothing with that name.", null, REMARK));
        return out;
    }

    private static void section(List<Line> out, String title, List<EditorPanel.Item> items, String none) {
        out.add(new Line(title, null, HEADING));
        if (items.isEmpty()) out.add(new Line(none, null, REMARK));
        rows(out, items);
    }

    private static void rows(List<Line> out, List<EditorPanel.Item> items) {
        for (int i = 0; i < items.size(); i += EditorPanel.PER_ROW) out.add(new Line(null, items.subList(i, Math.min(items.size(), i + EditorPanel.PER_ROW)), HEADING));
    }

    private List<EditorPanel.Item> named(List<Name> names) {
        List<EditorPanel.Item> out = new ArrayList<>();
        for (Name n : names) {
            EditorPanel.Item it = panel.itemNamed(n.type, n.value);
            if (it != null) out.add(it);
        }
        return out;
    }

    // ── Favourites ───────────────────────────────────────────────────────────

    private List<Name> favourites() {
        if (favourites == null) load();
        return favourites;
    }

    private List<Name> last() {
        if (last == null) load();
        return last;
    }

    boolean isFavourite(EditorPanel.Item it) { return favourites().contains(new Name(it.type(), it.value())); }

    void toggleFavourite(EditorPanel.Item it) {
        Name n = new Name(it.type(), it.value());
        if (!favourites().remove(n)) favourites.add(n);
        save();
    }

    /** It was just placed. */
    void used(EditorPanel.Item it) {
        Name n = new Name(it.type(), it.value());
        if (!last().isEmpty() && last.get(0).equals(n)) return;
        last.remove(n);
        last.add(0, n);
        while (last.size() > LAST) last.remove(LAST);
    }

    private void load() {
        favourites = new ArrayList<>();
        last = new ArrayList<>();
        File f = new File(Stamps.folder(), FILE);
        if (!f.isFile()) return;
        try {
            JsonValue in = new JsonReader().parse(Files.readString(f.toPath()));
            for (JsonValue v : in.get("favourites")) favourites.add(new Name(v.getString(0), v.getString(1)));
            for (JsonValue v : in.get("last")) last.add(new Name(v.getString(0), v.getString(1)));
        } catch (IOException | RuntimeException e) {
            System.out.println("[MapEditor] " + FILE + ": " + e);
        }
    }

    /** Also when the editor closes, for what was used last. */
    void save() {
        if (favourites == null) return;
        File f = new File(Stamps.folder(), FILE);
        if (favourites.isEmpty() && last.isEmpty() && !f.exists()) return;
        try {
            StringWriter text = new StringWriter();
            JsonWriter out = new JsonWriter(text);
            out.setOutputType(JsonWriter.OutputType.json);
            out.object().array("favourites");
            for (Name n : favourites) out.array().value(n.type).value(n.value).pop();
            out.pop().array("last");
            for (Name n : last) out.array().value(n.type).value(n.value).pop();
            out.pop().pop();
            out.flush();
            Files.createDirectories(Stamps.folder().toPath());
            Files.writeString(f.toPath(), text.toString());
        } catch (IOException e) {
            System.out.println("[MapEditor] " + FILE + ": " + e);
        }
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    void draw(GdxRenderer g2, int x, int y, int w, int bottom) {
        PixelUi ui = panel.ui;
        ui.box(x, y, w, 15, PixelUi.PANEL_LO, focus ? PixelUi.GOLD : PixelUi.EDGE);
        boolean blink = focus && gp.ticks() / 20 % 2 == 0, none = query.length() == 0;
        ui.text(none && !focus ? "Write a name" : query + (blink ? "_" : ""), x + 5, y + 4, none && !focus ? PixelUi.DIM : PixelUi.TEXT);
        ui.hot(x, y, w, 15, () -> focus = true, null);
        y += 18;

        List<Line> lines = lines();
        int room = bottom - y, end = lines.size(), sum = 0; // end: scrolled this far, the last line shows
        while (end > 0 && sum + height(lines.get(end - 1)) <= room) sum += height(lines.get(--end));
        scroll = EditorPanel.clamp(scroll, 0, end);
        ui.hot(x, y, w, room, null, dir -> scroll += dir);
        int ry = y;
        for (int i = scroll; i < lines.size() && ry + height(lines.get(i)) <= bottom + 4; i++) {
            Line l = lines.get(i);
            if (l.items != null) {
                for (int k = 0; k < l.items.size(); k++) {
                    EditorPanel.Item it = l.items.get(k);
                    panel.drawSlot(g2, it, x + k * EditorPanel.ITEM_STEP, ry, false, () -> panel.take(it));
                }
            } else if (l.tileset >= 0) {
                if (ui.hover(x, ry, w, TEXT_ROW)) ui.rect(x, ry, w, TEXT_ROW, PixelUi.BUTTON_HI);
                ui.text("Tiles", x + 3, ry + 2, PixelUi.GOLD);
                ui.text(ui.fit(l.text, w - 42), x + 38, ry + 2, PixelUi.TEXT);
                ui.hot(x, ry, w, TEXT_ROW, () -> panel.takeSheet(l.tileset), null);
            } else {
                ui.text(l.text, x, ry + 2, l.tileset == REMARK ? PixelUi.DIM : PixelUi.GOLD);
            }
            ry += height(l);
        }
        if (end > 0) panel.scrollbar(x + w + 1, y, room, scroll, lines.size() - end, lines.size());
    }

    private static int height(Line l) { return l.items != null ? 30 : TEXT_ROW + 1; }
}
