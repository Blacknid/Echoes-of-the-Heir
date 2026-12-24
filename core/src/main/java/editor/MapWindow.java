package editor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import main.GamePanel;
import ui.PixelUi;
import util.ResourceCache;

/**
 * The part of the editor's menu about maps as a whole: how this one looks and sounds, a list of all of them, and making
 * a new one.
 */
final class MapWindow {

    private enum Page { SETTINGS("This map"), OPEN("Open"), NEW("New");
        final String title;
        Page(String title) { this.title = title; }
    }

    private static final int ROW = 13, LABEL = 45;

    /** A property of the map with what it can be: pairs of a value and its name. The value null takes the property away. */
    private record Choice(String label, String property, String type, String... values) { }

    private static final Choice[] CHOICES = {
        new Choice("Music", "music", null, null, "As before", "0", "Main theme", "1", "Village", "2", "Awakening", "15", "Music box"),
        new Choice("Sounds", "ambience", null, null, "None", "village", "Village", "woods", "Woods", "lake", "Lake", "cave", "Cave", "lush", "Lush cave", "dungeon", "Dungeon"),
        new Choice("Weather", "weather", null, "CLEAR", "Dry", "SHOWERS", "Showers", "RAIN", "Rain", "STORM", "Storm", "SNOW", "Snow", "INDOORS", "Indoors"),
        new Choice("Light", "ambientLight", "float", null, "Day, night", "0", "Always day", "0.15", "Cloudy", "0.3", "Dim", "0.45", "Late", "0.6", "Evening",
            "0.75", "Night", "0.9", "Dark", "1", "Black"),
        new Choice("Nights", "nightDarkness", "float", null, "Black", "0.85", "Dark", "0.72", "Moonlit", "0.55", "Bright", "0.4", "Very bright"),
        new Choice("Air", "particles", null, null, "Nothing", "pollen", "Pollen", "petals", "Petals", "pollen, petals", "Pollen, petals", "spores", "Spores", "ash", "Ash",
            "mist", "Mist", "dust", "Dust", "embers", "Embers", "dust, embers", "Dust, embers",
            "leaves", "Leaves", "autumn", "Autumn leaves", "blight", "Blight leaves"),
        new Choice("Beams", "lightBeams", null, null, "None", "sun", "Sun", "moon", "Moon", "cave", "Cave", "lush", "Lush cave"),
        new Choice("Clouds", "clouds", "bool", null, "Off", "true", "On"),
        new Choice("Fog", "fog", "bool", null, "Off", "true", "On"),
        new Choice("Fireflies", "fireflies", "bool", null, "Off", "true", "On"),
        new Choice("Plants", "plants", null, null, "Grow back", "protected", "Protected", "gone", "Cut for good"),
        new Choice("Steps", "footsteps", null, null, "Grass", "dirt", "Dirt", "stone", "Stone", "wood", "Wood"),
    };

    /** How a new map begins: as an empty copy of one that is there. {@code rim}: dark tiles around the floor. */
    private enum Kind {
        VILLAGE("Village", "Canvas_Village_rework", 0), WOODS("Woods", "Ashen_Woods", 0), LAKE("Lake", "Shattered_Lake", 0), CAVE("Cave", "Cave", 3), LUSH("Lush cave", "Lush_Cave", 3), HOUSE("House", "Tavern_interior", 3);
        final String title, from;
        final int rim;
        Kind(String title, String from, int rim) {
            this.title = title;
            this.from = from;
            this.rim = rim;
        }
    }

    private static final int[][] SIZES = { { 30, 25 }, { 50, 40 }, { 80, 70 }, { 120, 100 } };
    private static final String[] SIZE_NAMES = { "Small", "Medium", "Large", "Huge" };

    private final GamePanel gp;
    private final MapEditor editor;

    private Page page = Page.SETTINGS;
    private int scroll;
    private boolean toCurrent = true; // scroll the list to this map when it is drawn next
    private String name = "";
    private Kind kind = Kind.VILLAGE;
    private int size = 1;
    private int dayBefore = -1;       // it was made night for looking at it

    MapWindow(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    /** @param tabs how much of the first row, {@code head} high, is free for the names of the pages */
    void draw(EditorPanel panel, int x, int y, int w, int tabs, int head, int bottom) {
        PixelUi ui = panel.ui;
        int tab = (tabs - 4 - 16) / 3, tx = x;
        for (Page p : Page.values()) {
            int size = p == Page.SETTINGS ? tab + 16 : tab;
            ui.textButton(p.title, tx, y, size, head, p == page ? PixelUi.GOLD : PixelUi.EDGE, () -> open(p));
            tx += size + 2;
        }
        y += head + 5;
        switch (page) {
            case SETTINGS -> drawSettings(panel, x, y, w, bottom);
            case OPEN -> drawMaps(panel, x, y, w, bottom);
            case NEW -> drawNew(panel, x, y, w);
        }
    }

    private void open(Page p) {
        page = p;
        toCurrent = true;
        editor.letGo();
        dayAgain();
    }

    /** One row whose value is written instead of chosen. */
    private void writeRow(PixelUi ui, String label, String value, int x, int y, int w, Runnable click) {
        ui.text(label, x, y + 2, PixelUi.TEXT);
        ui.textButton(ui.fit(value, w - LABEL - 6), x + LABEL, y, w - LABEL, 12, PixelUi.EDGE, click);
    }

    private void drawSettings(EditorPanel panel, int x, int y, int w, int bottom) {
        PixelUi ui = panel.ui;
        String title = title();
        writeRow(ui, "Title", title.isEmpty() ? "None" : title, x, y, w, () -> editor.ask("Title, shown when one arrives", "Enter: done   Esc: cancel", title, t -> {
            String now = t.isEmpty() ? null : t;
            editor.changeMap(editor.mapSetting("mapName") != null ? new String[][] { { "actTitle", null, now }, { "mapName", null, now } } : new String[][] { { "actTitle", null, now } });
        }));
        if (ui.hover(x, y, w, ROW)) panel.tip("Title", title.isEmpty() ? "Shown in large letters when one arrives." : title, y);
        y += ROW + 1;
        for (Choice c : CHOICES) {
            boolean night = "nightDarkness".equals(c.property);
            if (night && editor.mapSetting("ambientLight") != null) {
                ui.text(c.label, x, y + 2, PixelUi.DIM);
                ui.textCentered("no nights here", x + LABEL, y + 2, w - LABEL, PixelUi.DIM);
            } else {
                List<String> values = new ArrayList<>(), names = new ArrayList<>();
                int at = choices(c, values, names);
                ui.stepper(c.label, ui.fit(names.get(at), w - LABEL - 26), x, y, w, LABEL, d -> set(c, values.get(Math.floorMod(at + d, values.size()))));
            }
            y += ROW;
        }
        if (editor.isFullBright() && y + 11 < bottom) ui.text("Full light is on (L)", x, y + 3, PixelUi.GOLD);
    }

    private String title() {
        String s = editor.mapSetting("actTitle");
        if (s == null) s = editor.mapSetting("mapName");
        return s == null ? "" : s;
    }

    /** Fills the lists with what this can be, and says which one it is. */
    private int choices(Choice c, List<String> values, List<String> names) {
        String now = editor.mapSetting(c.property);
        if (now != null && (now.isBlank() || "bool".equals(c.type) && !"true".equals(now))) now = null;
        int at = -1;
        for (int i = 0; i < c.values.length; i += 2) {
            values.add(c.values[i]);
            names.add(c.values[i + 1]);
            if (same(c, c.values[i], now)) at = i / 2;
        }
        if (at >= 0) return at;
        if (now == null) return 0; // CLEAR is the same as nothing
        values.add(0, now); // written by hand in Tiled: keep it to go back to
        names.add(0, now);
        return 0;
    }

    private static boolean same(Choice c, String a, String b) {
        if (a == null || b == null) return a == b;
        if (!"float".equals(c.type)) return a.replace(" ", "").equalsIgnoreCase(b.replace(" ", ""));
        try {
            return Math.abs(Float.parseFloat(a) - Float.parseFloat(b)) < 0.001f;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void set(Choice c, String value) {
        boolean cycle = "ambientLight".equals(c.property) && value == null && "false".equals(editor.mapSetting("weatherCycle"));
        editor.changeMap(cycle ? new String[][] { { c.property, c.type, null }, { "weatherCycle", "bool", "true" } } : new String[][] { { c.property, c.type, value } });
        if (!"nightDarkness".equals(c.property)) return;
        if (dayBefore < 0) dayBefore = gp.eManager.dayState;
        gp.eManager.setTimeOfDay(gp.eManager.night); // or one would not see it
        editor.say("It is night for now, to see it");
    }

    /** Back to the time it was before looking at the night. */
    void dayAgain() {
        if (dayBefore >= 0) gp.eManager.setTimeOfDay(dayBefore);
        dayBefore = -1;
    }

    private void drawMaps(EditorPanel panel, int x, int y, int w, int bottom) {
        PixelUi ui = panel.ui;
        List<String> maps = new ArrayList<>(new TreeSet<>(gp.mapManager.mapRegistry.keySet()));
        int visible = (bottom - y) / ROW, here = maps.indexOf(gp.mapManager.currentMapId);
        if (toCurrent) scroll = here - visible / 2;
        toCurrent = false;
        scroll = EditorPanel.clamp(scroll, 0, Math.max(0, maps.size() - visible));
        ui.rect(x, y, w, visible * ROW, PixelUi.PANEL_LO);
        ui.hot(x, y, w, visible * ROW, null, dir -> scroll += dir * 2);
        for (int i = scroll; i < Math.min(maps.size(), scroll + visible); i++) {
            String map = maps.get(i);
            int ry = y + (i - scroll) * ROW;
            boolean over = ui.hover(x, ry, w, ROW);
            if (i == here || over) ui.rect(x, ry, w, ROW, i == here ? PixelUi.BUTTON : PixelUi.BUTTON_HI);
            ui.text(ui.fit(editor.nameOf(map), w - 8), x + 4, ry + 3, i == here ? PixelUi.GOLD : PixelUi.TEXT);
            ui.hot(x, ry, w, ROW, () -> editor.openMap(map), dir -> scroll += dir * 2);
            if (over) panel.tip(new File(gp.mapManager.mapRegistry.get(map)).getName(), i == here ? "You are here." : "Go there, still in the editor.", ry);
        }
        if (maps.size() > visible) panel.scrollbar(x + w + 1, y, visible * ROW, scroll, visible, maps.size());
    }

    private void drawNew(EditorPanel panel, int x, int y, int w) {
        PixelUi ui = panel.ui;
        writeRow(ui, "Name", name.isEmpty() ? "Write it" : name, x, y, w, () -> editor.ask("Name of the new map", "Enter: done   Esc: cancel", name, t -> name = t));
        y += ROW + 1;
        ui.stepper("Size", SIZE_NAMES[size], x, y, w, LABEL, d -> size = Math.floorMod(size + d, SIZES.length));
        y += ROW + 1;
        List<Kind> kinds = Arrays.stream(Kind.values()).filter(k -> fileOf(k.from).isFile()).toList();
        if (!kinds.isEmpty() && !kinds.contains(kind)) kind = kinds.get(0);
        ui.stepper("Look", kind.title, x, y, w, LABEL, d -> { if (!kinds.isEmpty()) kind = kinds.get(Math.floorMod(kinds.indexOf(kind) + d, kinds.size())); });
        y += ROW + 6;
        String file = fileName(name);
        List<String> lines = new ArrayList<>(List.of(SIZES[size][0] + " by " + SIZES[size][1] + " tiles", file.isEmpty() ? "" : "File: " + file + ".tmx", ""));
        lines.addAll(ui.wrap("It has ground, a wall round the edge, a spot to arrive at, and all tiles and layers of that look. The Ways tool can lead there.", w));
        for (String line : lines) {
            ui.text(ui.fit(line, w), x, y, PixelUi.DIM);
            y += 11;
        }
        ui.textButton("Make it", x, y + 6, w, 18, name.isEmpty() ? PixelUi.EDGE : PixelUi.GOLD, this::make);
    }

    // ── Making ───────────────────────────────────────────────────────────────

    private static File fileOf(String file) { return new File(ResourceCache.getDevSourceDir(), "/res/maps/" + file + ".tmx"); }

    /** "the dark wood" becomes The_Dark_Wood. */
    static String fileName(String name) {
        StringBuilder s = new StringBuilder();
        String plain = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace("'", "");
        for (String word : plain.split("[^A-Za-z0-9]+")) {
            if (word.isEmpty()) continue;
            if (s.length() > 0) s.append('_');
            s.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return s.length() > 40 ? s.substring(0, 40) : s.toString();
    }

    private void make() {
        String file = fileName(name), id = file.toLowerCase();
        if (file.isEmpty()) {
            editor.say("Write a name first");
            return;
        }
        File[] there = fileOf(file).getParentFile().listFiles();
        boolean taken = gp.mapManager.mapRegistry.containsKey(id) || there == null;
        if (there != null) for (File f : there) taken |= f.getName().equalsIgnoreCase(file + ".tmx");
        if (taken) {
            editor.say("There is a map with this name already");
            return;
        }
        if (editor.hasUnsaved()) return;
        try {
            String text = NewMap.emptied(TmxPatcher.read(fileOf(kind.from)), name, SIZES[size][0], SIZES[size][1], kind.rim);
            TmxPatcher.write(fileOf(file), text);
        } catch (IOException | RuntimeException e) {
            editor.say("Could not make it: " + e.getMessage());
            e.printStackTrace(System.out);
            return;
        }
        gp.mapManager.registerMap(id, "/res/maps/" + file + ".tmx");
        gp.worldGuide.forget();
        name = "";
        if (!editor.openMap(id)) return;
        page = Page.SETTINGS;
        editor.say("Made " + file + ".tmx");
    }

    /** The time of day must not stay changed on another map. */
    void onMapChanged() {
        dayBefore = -1;
        toCurrent = true;
    }
}
