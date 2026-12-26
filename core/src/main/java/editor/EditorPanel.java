package editor;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import tile.Breakable;
import tile.IT_GrassPatch;
import tile.IT_Prop;
import tile.Plants;
import tile.SecretArt;
import tile.TileManager;
import ui.PixelUi;
import util.ResourceCache;

/**
 * The map editor's menu: tools on top, then the chosen tool's settings, then what it can place. Also
 * remembers which thing or tiles are chosen. When hidden, a toolbar at the bottom takes its place.
 */
final class EditorPanel {

    /**
     * One placeable object.
     *
     * @param prop    Tiled property that selects the look ("variant" / "kind"), or null if none is needed
     * @param value   that property's value
     * @param scatter true for small decoration that should land slightly off-grid under a wide brush
     */
    record Item(String label, String type, String prop, String value, boolean scatter) {}

    private static final int INNER = 150, PAD = 7, WIDTH = INNER + PAD * 2; // art pixels
    private static final int TOOL_SLOT = 18, PER_LINE = 7, ITEM_SLOT = 26, ROW_GAP = 4;
    static final int PER_ROW = 5, ITEM_STEP = ITEM_SLOT + 5;
    private static final int TILE = 32; // screen pixels per tile in the sheet at 1x
    private static final Color SHEET_BG = new Color(86, 112, 164);

    private final GamePanel gp;
    private final MapEditor editor;
    final PixelUi ui = new PixelUi();

    final Finder finder;

    boolean open = true;
    /** What the lower part of the menu shows. */
    private enum View { TOOL, FIND, LAYERS, MAP }
    private View view = View.TOOL;
    private Runnable tip; // drawn last, so that nothing covers it
    private final Map<Item, String> measures = new HashMap<>();
    private Stamps.Stamp doomed; // asked once whether to throw it away
    private int stampScroll;

    private final Map<Tool, List<Item>> items = new EnumMap<>(Tool.class);
    // Never empty once asked for. The tools that scatter things may have several, and take a random one each time.
    private final Map<Tool, List<Item>> chosen = new EnumMap<>(Tool.class);
    private int settingsPage;            // of the chosen thing, if it has more rows than fit
    private String settingsOf = "";
    private final Map<Tool, Item> upcoming = new EnumMap<>(Tool.class);
    private final Random random = new Random();
    private final Map<Item, Sprite> portraits = new HashMap<>();
    private boolean madePortrait; // one a frame: people take long to make
    private int itemScroll = 0; // rows
    private boolean reveal; // scroll to the chosen item when the list is drawn next

    private int tilesetIndex = 0;
    private boolean choosingSheet = false; // showing the list of tilesets instead of one
    private int sheetListScroll = 0;
    private int scrollCol = 0, scrollRow = 0; // top-left tile shown
    private int selC0 = 0, selR0 = 0, selC1 = 0, selR1 = 0;
    private boolean picked = false; // false while the selection is only where a newly opened sheet starts
    private boolean selecting = false, panning = false, slid = false;
    private int panX, panY;
    // Single tiles picked one by one, from any sheet. If there are any, they count instead of the box.
    private final Set<Long> mix = new LinkedHashSet<>();
    private boolean randomOrder = false;
    private long nextTile;

    // Where the sheet was last drawn, in screen pixels; cols is 0 while it is not shown.
    private int sheetX, sheetY, cell = TILE, cols, rows;
    private final Map<Item, int[]> shown = new HashMap<>(); // where each listed item was last drawn, in art pixels

    EditorPanel(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
        this.finder = new Finder(gp, editor, this);
    }

    // ── Finding ──────────────────────────────────────────────────────────────

    /** From finding back to what belongs to the tool. False if it was not finding. The layers stay until they are not wanted. */
    boolean showTool() {
        finder.stop();
        if (view == View.MAP) editor.mapWindow.dayAgain();
        if (view != View.FIND && view != View.MAP) return false;
        view = View.TOOL;
        return true;
    }

    void find() {
        if (view == View.FIND) {
            showTool();
            return;
        }
        open = true;
        view = View.FIND;
        finder.start();
    }

    void toggleMap() {
        if (view == View.MAP && open) {
            showTool();
            return;
        }
        finder.stop();
        view = View.MAP;
        open = true;
    }

    void toggleLayers() {
        finder.stop();
        view = view == View.LAYERS && open ? View.TOOL : View.LAYERS;
        open = true;
    }

    List<Item> itemsOf(Tool t) { return t == Tool.PATH || t == Tool.WATER || t == Tool.CLIFF || !items.containsKey(t) ? List.of() : items.get(t); }

    Item itemNamed(String type, String value) {
        for (Tool t : Tool.values()) for (Item it : itemsOf(t)) if (it.type().equals(type) && it.value().equals(value)) return it;
        return null;
    }

    /** Found: go on with this one and its tool. */
    void take(Item it) {
        Tool t = selectItem(it.type(), it.value());
        if (t != null) editor.setTool(t);
        reveal = true;
    }

    void takeSheet(int index) {
        editor.setTool(editor.tool == Tool.BUCKET ? Tool.BUCKET : Tool.BRUSH);
        mix.clear();
        showSheet(index);
    }

    /** The middle button on a small picture. */
    void star(int x, int y) {
        Item it = itemAt(x, y);
        if (it != null && !isPlain(it)) finder.toggleFavourite(it);
    }

    // ── What can be placed ───────────────────────────────────────────────────

    /** Rebuild the object lists, picking up PNGs added to the Patches folder since last time. */
    void refreshItems(List<Terrain.Ground> grounds) {
        List<Item> plants = new ArrayList<>();
        plants.add(new Item("Old grass", "IT_GrassPatch", null, "default", true));
        String here = SecretArt.placeOf(gp);
        for (boolean at : new boolean[] { true, false }) for (Plants.Kind k : Plants.all().values()) { // those of this place first
            if (k.growsIn(here) != at || "default".equals(k.id())) continue;
            plants.add("blades".equals(k.id()) ? new Item(k.name(), "IT_Grass", null, "", false)
                : new Item(k.name(), "IT_GrassPatch", "variant", k.id(), k.nature() != Plants.Nature.TALL && k.nature() != Plants.Nature.LILY));
        }
        File patches = new File(ResourceCache.getDevSourceDir(), Plants.FOLDER);
        File[] pngs = patches.listFiles((d, n) -> n.toLowerCase().endsWith(".png"));
        if (pngs != null) {
            Arrays.sort(pngs);
            for (File f : pngs) {
                String name = f.getName().substring(0, f.getName().length() - 4);
                if (!Plants.all().containsKey(name)) plants.add(new Item(name.replace('_', ' '), "IT_GrassPatch", "variant", name, true));
            }
        }
        List<Item> trees = new ArrayList<>();
        for (String v : IT_Prop.variantNames(here)) { // those of this place first
            trees.add("default".equals(v) ? new Item("Tree", "IT_Prop", null, v, false)
                                          : new Item(v, "IT_Prop", "variant", v, false));
        }
        List<Item> crates = new ArrayList<>();
        for (String k : new TreeSet<>(Breakable.KINDS.keySet())) {
            crates.add(new Item(k.replace('_', ' '), "Breakable", "kind", k, false));
        }
        items.put(Tool.FLOWER, plants);
        items.put(Tool.TREE, trees);
        items.put(Tool.CRATE, crates);
        items.put(Tool.PERSON, Things.people());
        items.put(Tool.MONSTER, Things.monsters());
        items.put(Tool.CHEST, Things.chestAndItems());
        items.put(Tool.DOOR, Things.ways());
        items.put(Tool.SECRET, Things.secrets());
        List<Item> paths = new ArrayList<>();
        for (int i = 0; i < grounds.size(); i++) {
            paths.add(new Item(grounds.get(i).name(), "Ground", String.valueOf(grounds.get(i).fullTile()), String.valueOf(i), false));
        }
        items.put(Tool.PATH, paths);
        items.put(Tool.WATER, editor.water.looks());
        items.put(Tool.CLIFF, editor.cliff.looks());
        portraits.clear();
        editor.onGroundChanged();
    }

    /** Forget tileset positions that belong to the previous map. */
    void onMapChanged() {
        chosen.remove(Tool.PATH);
        chosen.remove(Tool.WATER);
        chosen.remove(Tool.CLIFF);
        mix.clear();
        showSheet(0);
        choosingSheet = false;
    }

    private void showSheet(int index) {
        tilesetIndex = index;
        scrollCol = scrollRow = 0;
        selC0 = selR0 = selC1 = selR1 = 0;
        selecting = picked = false;
        choosingSheet = false;
        editor.onStampChanged();
    }

    /** Everything chosen for this tool. */
    private List<Item> chosen(Tool tool) {
        List<Item> list = chosen.computeIfAbsent(tool, t -> new ArrayList<>());
        list.retainAll(items.get(tool)); // the lists change with the map and the art folder
        if (list.isEmpty()) list.add(items.get(tool).get(0));
        return list;
    }

    /** What this tool places next. */
    Item item(Tool tool) {
        List<Item> list = chosen(tool);
        Item next = upcoming.get(tool);
        if (next == null || !list.contains(next)) upcoming.put(tool, next = list.get(list.size() - 1));
        return next;
    }

    /** Of the chosen things, take another random one next. */
    void shuffle(Tool tool) {
        List<Item> list = chosen(tool);
        upcoming.put(tool, list.get(random.nextInt(list.size())));
    }

    Set<String> chosenTypes(Tool tool) {
        Set<String> types = new HashSet<>();
        for (Item it : chosen(tool)) types.add(it.type());
        return types;
    }

    /** Choose only this one, or add it to the others (and take it out again). */
    private void choose(Item it, boolean several) {
        if (!items.getOrDefault(editor.tool, List.of()).contains(it)) return; // a key took another tool before this click came
        List<Item> list = chosen(editor.tool);
        if (!several || !editor.tool.placesObjects()) {
            list.clear();
            list.add(it);
        } else if (!list.remove(it)) {
            list.add(it);
        } else if (list.isEmpty()) {
            list.add(it);
        }
        if (editor.tool == Tool.PATH) editor.onGroundChanged();
        if (editor.tool == Tool.WATER) editor.water.onShoreChanged();
        if (editor.tool == Tool.CLIFF) editor.cliff.onLookChanged();
    }

    private static boolean addKey() { return MapEditor.shiftDown() || MapEditor.ctrlDown(); }

    /** Choose this object and report the tool that places it, or null if there is none. */
    Tool selectItem(String type, String value) {
        for (Map.Entry<Tool, List<Item>> e : items.entrySet()) {
            for (int i = 0; i < e.getValue().size(); i++) {
                Item it = e.getValue().get(i);
                if (!it.type().equals(type) || !it.value().equals(value)) continue;
                chosen.put(e.getKey(), new ArrayList<>(List.of(it)));
                reveal = true;
                return e.getKey();
            }
        }
        return null;
    }

    void onToolChanged() {
        itemScroll = 0;
        reveal = true;
        selecting = panning = false;
        choosingSheet = false;
    }

    TileManager.Tileset tileset() {
        List<TileManager.Tileset> all = gp.tileM.getTilesets();
        return all.isEmpty() ? null : all.get(Math.min(tilesetIndex, all.size() - 1));
    }

    /** Selected tiles as [col][row] raw GIDs; 0 where the sheet has no tile. */
    long[][] stamp() {
        TileManager.Tileset ts = tileset();
        if (ts == null) return new long[1][1];
        int c0 = Math.min(selC0, selC1), r0 = Math.min(selR0, selR1);
        int w = Math.abs(selC1 - selC0) + 1, h = Math.abs(selR1 - selR0) + 1;
        long[][] out = new long[w][h];
        for (int c = 0; c < w; c++) {
            for (int r = 0; r < h; r++) {
                int index = (r0 + r) * ts.columns() + c0 + c;
                if (ts.image(index) != null) out[c][r] = ts.firstGID() + index;
            }
        }
        return out;
    }

    /** Every selected tile, for when their order does not matter. */
    List<Long> tiles() {
        if (!mix.isEmpty()) return new ArrayList<>(mix);
        List<Long> out = new ArrayList<>();
        for (long[] column : stamp()) for (long gid : column) if (gid != 0) out.add(gid);
        return out;
    }

    /** False if only empty squares of the sheet are selected. */
    boolean hasTiles() { return !tiles().isEmpty(); }

    /** Whether each cell gets a random one of the selected tiles, instead of the selection as it is. */
    boolean isRandom() { return randomOrder || !mix.isEmpty(); }

    private void toggleRandom() {
        randomOrder = !isRandom();
        mix.clear();
        editor.onStampChanged();
    }

    /** The random tile that is painted next; 0 if nothing is selected. */
    long tile() {
        List<Long> all = tiles();
        if (!all.contains(nextTile)) nextTile = all.isEmpty() ? 0 : all.get(random.nextInt(all.size()));
        return nextTile;
    }

    void shuffleTile() {
        List<Long> all = tiles();
        nextTile = all.isEmpty() ? 0 : all.get(random.nextInt(all.size()));
    }

    /** Add the tile at this spot of the sheet to the selected ones, or take it out again. */
    private void toggleTile(int x, int y) {
        TileManager.Tileset ts = tileset();
        int index = sheetRow(y) * ts.columns() + sheetCol(x);
        if (ts.image(index) == null) return;
        long gid = ts.firstGID() + index;
        if (mix.isEmpty() && picked) mix.addAll(tiles());
        if (!mix.remove(gid) || mix.isEmpty()) mix.add(gid);
        editor.onStampChanged();
    }

    void selectTile(int gid) {
        List<TileManager.Tileset> all = gp.tileM.getTilesets();
        for (int i = all.size() - 1; i >= 0; i--) {
            int index = gid - all.get(i).firstGID();
            if (index < 0 || index >= all.get(i).tileCount()) continue;
            mix.clear();
            showSheet(i);
            picked = true;
            selC0 = selC1 = index % all.get(i).columns();
            selR0 = selR1 = index / all.get(i).columns();
            scrollCol = selC0 - Math.max(1, cols) / 2; // drawing clamps these
            scrollRow = selR0 - Math.max(1, rows) / 2;
            editor.onStampChanged();
            return;
        }
    }

    // ── Mouse ────────────────────────────────────────────────────────────────

    private boolean overSheet(int x, int y) {
        return x >= sheetX && y >= sheetY && x < sheetX + cols * cell && y < sheetY + rows * cell;
    }

    void press(int x, int y) {
        if (!overSheet(x, y)) {
            ui.click(x, y);
            return;
        }
        if (addKey()) {
            toggleTile(x, y);
            return;
        }
        mix.clear();
        selecting = picked = true;
        selC0 = selC1 = sheetCol(x);
        selR0 = selR1 = sheetRow(y);
        editor.onStampChanged();
    }

    /** Right button: choose several things, or grab the sheet and slide it. */
    void pressRight(int x, int y) {
        panning = overSheet(x, y);
        slid = false;
        Item it = panning ? null : itemAt(x, y);
        if (it != null && view == View.TOOL) choose(it, true);
        if (!panning && it == null && editor.tool == Tool.SELECT && stampHere != null && tip != null) {
            if (doomed == stampHere) editor.stamps.remove(stampHere);
            doomed = doomed == stampHere ? null : stampHere;
        }
        panX = x;
        panY = y;
    }

    void drag(int x, int y) {
        if (selecting) {
            int c = sheetCol(x), r = sheetRow(y);
            if (c == selC1 && r == selR1) return;
            selC1 = c;
            selR1 = r;
            editor.onStampChanged();
        } else if (panning) {
            int dc = (panX - x) / cell, dr = (panY - y) / cell;
            if (dc != 0 || dr != 0) slid = true;
            scrollCol += dc;
            scrollRow += dr;
            panX -= dc * cell;
            panY -= dr * cell;
        }
    }

    void release() {
        if (panning && !slid) toggleTile(panX, panY); // a click, not a drag
        selecting = panning = false;
    }

    /** The item in the list under the mouse, or null. */
    private Item itemAt(int x, int y) {
        for (Map.Entry<Item, int[]> e : shown.entrySet()) {
            int dx = x / ui.p - e.getValue()[0], dy = y / ui.p - e.getValue()[1];
            if (dx >= 0 && dy >= 0 && dx < ITEM_SLOT && dy < ITEM_SLOT) return e.getKey();
        }
        return null;
    }

    private int sheetCol(int x) {
        return clamp(Math.floorDiv(clamp(x - sheetX, 0, cols * cell - 1), cell) + scrollCol, 0, tileset().columns() - 1);
    }

    private int sheetRow(int y) {
        return clamp(Math.floorDiv(clamp(y - sheetY, 0, rows * cell - 1), cell) + scrollRow, 0, sheetRows() - 1);
    }

    private int sheetRows() {
        TileManager.Tileset ts = tileset();
        return ts == null ? 0 : (ts.tileCount() + ts.columns() - 1) / ts.columns();
    }

    void wheel(int x, int y, int dir, boolean sideways) {
        if (!overSheet(x, y)) ui.wheel(x, y, dir);
        else if (sideways) scrollCol += dir * 2;
        else scrollRow += dir * 2;
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    void draw(GdxRenderer g2) {
        ui.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        int mx = gp.mouseH.gameX, my = gp.mouseH.gameY;
        boolean overList = overSheet(mx, my) || view == View.TOOL && editor.tool.placesObjects() && itemAt(mx, my) != null;
        cols = 0;
        shown.clear();
        tip = null;
        madePortrait = false;
        stampHere = null;
        editor.labelMarkers();
        drawZoom();
        if (editor.onErrand()) {
            plaque("Click where the player should arrive", ui.w / 2, 8);
            plaque("Move: WASD   Esc: Cancel", ui.w / 2, ui.h - 22);
            ui.end();
            return;
        }
        drawHints(overList);
        if (open) drawMenu(g2); else drawToolbar();
        if (tip != null) tip.run();
        if (editor.isWriting()) drawWriting();
        if (editor.helpOpen) drawKeys();
        if (editor.rescued() != null) drawRescue();
        ui.end();
    }

    private void drawMenu(GdxRenderer g2) {
        editor.stamps.paintPicture(g2);
        int px = ui.w - WIDTH - 5, py = 5, ph = ui.h - 10, x = px + PAD, bottom = py + ph - PAD;
        ui.hot(px, py, WIDTH, ph, null, null); // the menu never lets a click through to the map
        ui.box(px, py, WIDTH, ph, PixelUi.PANEL_LO, PixelUi.EDGE);
        ui.rect(px + 4, py + 4, WIDTH - 8, ph - 8, PixelUi.PANEL);

        int y = py + PAD;
        int small = 18;
        ui.textButton("Save", x, y, 34, small, editor.isDirty() ? PixelUi.GOLD : PixelUi.EDGE, editor::save);
        if (ui.hover(x, y, 34, small)) tip("Save  Ctrl+S", editor.isDirty() ? null : "Nothing has changed.", y);
        topButton(0, "undo", "Undo  Ctrl+Z", x, y, false, editor::undo);
        topButton(1, "redo", "Redo  Ctrl+Y", x, y, false, editor::redo);
        topButton(2, "grid", "Grid  G", x, y, editor.showGrid, () -> editor.showGrid = !editor.showGrid);
        topButton(3, "light", "Full light  L", x, y, editor.fullBright, () -> editor.fullBright = !editor.fullBright);
        topButton(4, "find", "Find  F", x, y, view == View.FIND, this::find);
        topButton(5, "layers", "Layers  Y", x, y, view == View.LAYERS, this::toggleLayers);
        y += small + 4;
        if (view == View.MAP) {
            int size = TOOL_SLOT;
            ui.slot(x + INNER - size, y, size, true, this::showTool);
            ui.icon("map", x + INNER - size + 1, y + 1);
            if (ui.hover(x + INNER - size, y, size, size)) tip("Back to the tools  O", null, y);
            editor.mapWindow.draw(this, x, y, INNER, INNER - size - 3, size, bottom);
            closeButton(px, py);
            return;
        }

        for (int row = 0; row < Tool.ROWS.length; row++) {
            ui.text(Tool.ROW_NAMES[row], x - 2, y + 7, PixelUi.DIM);
            for (int i = 0; i < Tool.ROWS[row].length; i++) {
                Tool t = Tool.ROWS[row][i];
                int tx = x + INNER - (PER_LINE - i) * TOOL_SLOT;
                ui.slot(tx, y, TOOL_SLOT, t == editor.tool, () -> editor.setTool(t));
                ui.icon(t.icon, tx + 1, y + 1);
                if (ui.hover(tx, y, TOOL_SLOT, TOOL_SLOT)) tip(t.title + "  " + t.key, t.about, y);
            }
            y += TOOL_SLOT + 1;
        }
        int mx = x + INNER - (PER_LINE - Tool.ROWS[Tool.ROWS.length - 1].length) * TOOL_SLOT, my = y - TOOL_SLOT - 1; // after the last tool
        ui.slot(mx, my, TOOL_SLOT, false, this::toggleMap);
        ui.icon("map", mx + 1, my + 1);
        if (ui.hover(mx, my, TOOL_SLOT, TOOL_SLOT)) tip("Map  O", "Its light, weather and music. All maps, and new ones.", my);
        y += 4;
        if (view == View.FIND) {
            finder.draw(g2, x, y, INNER, bottom);
            closeButton(px, py);
            return;
        }
        if (view == View.LAYERS) {
            editor.layers.draw(this, x, y, INNER, bottom);
            closeButton(px, py);
            return;
        }

        // The picture of what is being placed sits next to the settings, at its size in the game.
        int settingsW = INNER;
        if (editor.tool.placesObjects()) {
            int size = 44;
            settingsW = INNER - size - 3;
            drawPreview(g2, x + INNER - size, y, size);
        }
        int rowsUsed = 0;
        if (editor.tool != Tool.NATURE) for (MapEditor.Setting s : editor.settings()) {
            ui.stepper(s.label(), s.value(), x, y + rowsUsed * 15, settingsW,
                editor.tool.placesObjects() ? 25 : editor.tool == Tool.CLIFF || editor.tool == Tool.WATER ? 38 : 32, s.step());
            rowsUsed++;
        }
        y += editor.tool.placesObjects() ? 47 : rowsUsed * 15 + 1;

        if (editor.tool.placesSingles() || editor.tool == Tool.HAND) y = drawSelected(x, y, bottom);

        if (editor.tool == Tool.SELECT) drawSelection(g2, x, y + 1, bottom);
        else if (editor.tool == Tool.NATURE) drawNature(x, y - 1);
        else if (editor.tool.paintsTiles()) drawTilePicker(g2, x, y, bottom);
        else if ((editor.tool == Tool.PATH || editor.tool == Tool.WATER || editor.tool == Tool.CLIFF) && items.get(editor.tool).isEmpty()) drawHelp(x, y + 2);
        else if (editor.tool.placesObjects() || editor.tool.placesSingles() || editor.tool == Tool.PATH || editor.tool == Tool.WATER || editor.tool == Tool.CLIFF) drawItemPicker(g2, x, y, bottom);
        else drawHelp(x, y + 2);
        closeButton(px, py);
    }

    private void topButton(int i, String icon, String name, int x, int y, boolean lit, Runnable click) {
        int size = 18, bx = x + INNER - (6 - i) * (size + 1) + 1;
        ui.iconButton(icon, bx, y, size, lit, click);
        if (ui.hover(bx, y, size, size)) tip(name, null, y);
    }

    /** Hangs off the corner. */
    private void closeButton(int px, int py) {
        int cx = px + WIDTH - 12, cy = py - 4;
        ui.box(cx, cy, 16, 16, ui.hover(cx, cy, 16, 16) ? new Color(255, 110, 100) : new Color(206, 50, 60), Color.WHITE);
        ui.icon("close", cx, cy);
        ui.hot(cx, cy, 16, 16, () -> open = false, null);
    }

    /** A few words beside the menu about what the mouse is on. */
    void tip(String title, String about, int y) {
        tip = () -> {
            List<String> lines = about == null ? List.of() : ui.wrap(about, 130);
            int w = ui.textWidth(title);
            for (String l : lines) w = Math.max(w, ui.textWidth(l));
            w += 13;
            int h = 16 + lines.size() * 11, x = ui.w - WIDTH - 9 - w, top = clamp(y, 4, ui.h - h - 4);
            ui.box(x, top, w, h, PixelUi.BUTTON, PixelUi.EDGE);
            ui.text(title, x + 6, top + 5, PixelUi.GOLD);
            for (int i = 0; i < lines.size(); i++) ui.text(lines.get(i), x + 6, top + 16 + i * 11, PixelUi.TEXT);
        };
    }

    /** The same with a big picture: a thing before it is chosen. */
    private void show(GdxRenderer g2, Item it, int y) {
        String size = "Monster".equals(it.type()) && data.MonsterFactory.isQuestOnly(it.value()) ? "Only for its quest" : measure(it);
        tip = () -> {
            int pic = 72, w = Math.max(pic + 10, Math.max(ui.textWidth(it.label()), ui.textWidth(size)) + 12), h = pic + 32;
            int x = ui.w - WIDTH - 9 - w, top = clamp(y - h / 2 + 13, 4, ui.h - h - 4);
            ui.box(x, top, w, h, PixelUi.BUTTON, PixelUi.EDGE);
            ui.box(x + (w - pic) / 2, top + 5, pic, pic, PixelUi.SLOT, PixelUi.EDGE);
            drawItem(g2, it, (x + (w - pic) / 2) * ui.p, (top + 5) * ui.p, pic * ui.p, ui.p, 4f);
            ui.textCentered(it.label(), x, top + pic + 9, w, PixelUi.GOLD);
            ui.textCentered(size, x, top + pic + 20, w, PixelUi.DIM);
        };
    }

    /** How many tiles wide and high it is in the game. */
    private String measure(Item it) {
        if (measures.containsKey(it) || isPlain(it) || Things.groupOf(it.type()).equals("Events")) return measures.getOrDefault(it, "");
        String out = "";
        try {
            Entity e = gp.mapObjectLoader.buildEntity(Things.groupOf(it.type()), TmxPatcher.parse(Things.block(it, 0, 0, 0, 0, false)));
            gfx.geom.Rect r = e == null ? null : e.artBounds();
            if (r != null) out = tiles(r.width) + " x " + tiles(r.height) + " tiles";
            if (out.equals("1 x 1 tiles")) out = "1 tile";
        } catch (java.io.IOException | RuntimeException e) {
            System.out.println("[MapEditor] no size for " + it.label() + ": " + e);
        }
        measures.put(it, out);
        return out;
    }

    private String tiles(int pixels) {
        int half = Math.max(1, Math.round(pixels * 2f / gp.tileSize));
        return half % 2 == 0 ? "" + half / 2 : half / 2 + ".5";
    }

    // ── Selecting ────────────────────────────────────────────────────────────

    private void drawSelection(GdxRenderer g2, int x, int y, int bottom) {
        Selection s = editor.selection;
        int w = 48;
        ui.textButton("Tiles", x, y, w, 14, s.tiles ? PixelUi.GOLD : PixelUi.EDGE, () -> s.tiles = !s.tiles);
        ui.textButton("Things", x + 51, y, w, 14, s.things ? PixelUi.GOLD : PixelUi.EDGE, () -> s.things = !s.things);
        ui.textButton("Walls", x + 102, y, w, 14, s.walls ? PixelUi.GOLD : PixelUi.EDGE, () -> s.walls = !s.walls);
        if (ui.hover(x, y, INNER, 14)) tip("What the box takes", null, y);
        y += 18;
        String says = s.says();
        ui.textCentered(ui.fit(says == null ? "Drag a box on the map" : says, INNER), x, y, INNER, says == null ? PixelUi.DIM : PixelUi.TEXT);
        y += 12;
        String[][] buttons = { { "Copy", "Ctrl+C" }, { "Cut", "Ctrl+X" }, { "Paste", "Ctrl+V" }, { "Turn", "X" }, { "Delete", "Del" }, { "Keep", "As a stamp, for all maps" } };
        Runnable[] does = { s::copyBox, s::cut, s::paste, s::turn, s::delete, editor::keepStamp };
        for (int i = 0; i < 6; i++) {
            int bx = x + i % 3 * 51, by = y + i / 3 * 16;
            boolean can = i == 2 ? s.canPaste() : s.hasBox() || s.isPasting() && (i == 3 || i == 5);
            ui.textButton(buttons[i][0], bx, by, w, 14, can ? PixelUi.EDGE : PixelUi.PANEL_LO, does[i]);
            if (ui.hover(bx, by, w, 14)) tip(buttons[i][0] + "  " + buttons[i][1], null, by);
        }
        y += 35;
        drawStamps(x, y, bottom);
    }

    private void drawStamps(int x, int y, int bottom) {
        List<Stamps.Stamp> all = editor.stamps.all();
        ui.text("Stamps", x, y, PixelUi.GOLD);
        y += 11;
        if (all.isEmpty()) {
            ui.text("\"Keep\" makes the first one.", x, y, PixelUi.DIM);
            return;
        }
        int pitch = ITEM_SLOT + ROW_GAP, visible = Math.max(1, (bottom - y + ROW_GAP) / pitch), total = (all.size() + PER_ROW - 1) / PER_ROW;
        stampScroll = clamp(stampScroll, 0, Math.max(0, total - visible));
        ui.hot(x, y, INNER, bottom - y, null, dir -> stampScroll += dir);
        boolean sure = false;
        for (int i = stampScroll * PER_ROW; i < Math.min(all.size(), (stampScroll + visible) * PER_ROW); i++) {
            Stamps.Stamp s = all.get(i);
            int sx = x + i % PER_ROW * ITEM_STEP, sy = y + (i / PER_ROW - stampScroll) * pitch;
            ui.slot(sx, sy, ITEM_SLOT, false, () -> {
                Clip c = editor.stamps.clip(s);
                if (c != null) editor.selection.hang(c);
            });
            picture(s, sx + 2, sy + 2, ITEM_SLOT - 4);
            if (!ui.hover(sx, sy, ITEM_SLOT, ITEM_SLOT)) continue;
            stampHere = s;
            sure = doomed == s;
            boolean ask = sure;
            tip = () -> {
                int pic = 72, w = Math.max(pic + 10, Math.max(ui.textWidth(s.name), ui.textWidth("Right click: throw away")) + 12), h = pic + 32;
                int bx = ui.w - WIDTH - 9 - w, top = clamp(sy - h / 2 + 13, 4, ui.h - h - 4);
                ui.box(bx, top, w, h, PixelUi.BUTTON, PixelUi.EDGE);
                ui.box(bx + (w - pic) / 2, top + 5, pic, pic, PixelUi.SLOT, PixelUi.EDGE);
                picture(s, bx + (w - pic) / 2 + 4, top + 9, pic - 8);
                ui.textCentered(s.name, bx, top + pic + 9, w, PixelUi.GOLD);
                ui.textCentered(ask ? "Again: throw it away" : "Right click: throw away", bx, top + pic + 20, w, ask ? PixelUi.RED : PixelUi.DIM);
            };
        }
        if (!sure) doomed = null;
        if (total > visible) scrollbar(x + INNER + 1, y, bottom - y, stampScroll, visible, total);
    }

    private Stamps.Stamp stampHere; // under the mouse

    private void picture(Stamps.Stamp s, int x, int y, int box) {
        Sprite pic = editor.stamps.picture(s);
        if (pic == null) return;
        int room = box * ui.p;
        float k = 4f;
        while (k > 0.13f && Math.max(pic.getWidth(), pic.getHeight()) * k > room) k /= 2f;
        int w = Math.round(pic.getWidth() * k), h = Math.round(pic.getHeight() * k);
        ui.pixels(pic, x * ui.p + (room - w) / 2, y * ui.p + (room - h) / 2, w, h);
    }

    // ── All keys ─────────────────────────────────────────────────────────────

    private void drawRescue() {
        boolean changed = editor.rescued().isOutdated();
        int w = 236, h = changed ? 84 : 62, x = (ui.w - w) / 2, y = (ui.h - h) / 2, by = y + h - 21;
        ui.hot(0, 0, ui.w, ui.h, null, null); // nothing else before the answer
        ui.box(x, y, w, h, PixelUi.PANEL_LO, PixelUi.GOLD);
        ui.textCentered("The game broke with unsaved edits", x, y + 8, w, PixelUi.GOLD);
        ui.textCentered("From " + editor.rescued().when() + ". Take them back?", x, y + 21, w, PixelUi.TEXT);
        if (changed) {
            ui.textCentered("This map was changed since then.", x, y + 36, w, PixelUi.DIM);
            ui.textCentered("Taking them back undoes that.", x, y + 47, w, PixelUi.DIM);
        }
        ui.textButton("Take back", x + 8, by, 70, 14, PixelUi.GOLD, () -> editor.answerRescue(true));
        ui.textButton("Throw away", x + 83, by, 70, 14, PixelUi.EDGE, () -> editor.answerRescue(false));
        ui.textButton("Later", x + 158, by, 70, 14, PixelUi.EDGE, () -> editor.handleKey(com.badlogic.gdx.Input.Keys.ESCAPE, false));
    }

    private void drawKeys() {
        int w = Math.min(400, ui.w - 16), h = 240, x = (ui.w - w) / 2, y = (ui.h - h) / 2, half = w / 2;
        ui.box(x, y, w, h, PixelUi.PANEL_LO, PixelUi.GOLD);
        ui.textCentered("All keys", x, y + 7, w, PixelUi.GOLD);
        int ry = y + 20;
        for (int r = 0; r < Tool.ROWS.length; r++) {
            ui.text(Tool.ROW_NAMES[r], x + 10, ry, PixelUi.DIM);
            ry += 10;
            for (Tool t : Tool.ROWS[r]) {
                keyRow("" + t.key, t.title, x + 10, ry);
                ry += 10;
            }
            ry += 1;
        }
        String[][] keys = { { "W A S D", "Move" }, { "Wheel", "Size, or zoom with Ctrl" }, { "Shift", "Free place. Wheel: cliff height" }, { "Enter", "Keep a line, Esc drops it" }, { "Tab", "Hide the menu" },
            { "F  Y", "Find, layers" }, { "T", "See through" }, { "G  L", "Grid, full light" }, { "O", "Maps, new map, settings" }, { "F5", "Play from here" }, null,
            { "Ctrl+C", "Copy the box" }, { "Ctrl+X", "Cut it" }, { "Ctrl+V", "Put it down" }, { "X", "Turn left to right" }, { "Del", "Delete what is in it" }, null,
            { "Ctrl+Z Y", "Undo, redo" }, { "Ctrl+S", "Save" }, { "Ctrl+R", "Load again" }, { "Esc", "Back, close" } };
        ry = y + 24;
        for (String[] k : keys) {
            if (k != null) keyRow(k[0], k[1], x + half - 20, ry);
            ry += k == null ? 5 : 10;
        }
    }

    private void keyRow(String key, String what, int x, int y) {
        ui.text(key, x, y, PixelUi.GOLD);
        ui.text(what, x + (key.length() == 1 && x < ui.w / 3 ? 16 : 50), y, PixelUi.TEXT);
    }

    /** The chosen person, chest or exit and what can be changed about it. Returns where the rest of the menu goes on. */
    private int drawSelected(int x, int y, int bottom) {
        String name = editor.selectedName();
        if (name == null) return y + 2;
        List<MapEditor.Setting> rows = editor.selectedSettings();
        boolean spot = editor.canMakeSpot();
        int room = Math.max(3, (bottom - y - 16 - (spot ? 17 : 0)) / 15);
        if (!name.equals(settingsOf)) settingsPage = 0;
        settingsOf = name;
        if (rows.size() > room) {                                  // more than fit: in pages, the last row turns them
            int each = room - 1, pages = (rows.size() + each - 1) / each, page = settingsPage = Math.min(settingsPage, pages - 1);
            rows = new ArrayList<>(rows.subList(page * each, Math.min(rows.size(), (page + 1) * each)));
            rows.add(new MapEditor.Setting("More", (page + 1) + " of " + pages, d -> settingsPage = Math.floorMod(page + d, pages)));
        }
        int h = 14 + rows.size() * 15 + (spot ? 17 : 0);
        ui.rect(x - 3, y, INNER + 6, h, PixelUi.PANEL_LO);
        int ry = y + 13;
        for (MapEditor.Setting s : rows) {
            if (ui.hover(x, ry, INNER, 14)) name = s.value(); // the rows cut long names
            ui.stepper(s.label(), s.value(), x, ry, INNER, 36, s.step());
            ry += 15;
        }
        ui.textCentered(ui.fit(name, INNER - 24), x, y + 3, INNER, PixelUi.GOLD);
        boolean over = ui.hover(x + INNER - 11, y + 1, 12, 12);
        ui.text("x", x + INNER - 7, y + 2, over ? PixelUi.TEXT : PixelUi.DIM);
        ui.hot(x + INNER - 11, y + 1, 12, 12, editor::letGo, null);
        if (spot) ui.textButton("Choose the spot there", x, ry, INNER, 14, PixelUi.GOLD, editor::startErrand);
        return y + h + 4;
    }

    /** The words of a note while they are written. */
    private void drawWriting() {
        int w = Math.min(260, ui.w - WIDTH - 30), x = (ui.w - WIDTH - w) / 2;
        List<String> lines = ui.wrap(editor.typed() + (gp.ticks() / 20 % 2 == 0 ? "_" : " "), w - 16);
        int h = Math.max(3, lines.size()) * 11 + 38, y = (ui.h - h) / 2;
        ui.box(x, y, w, h, PixelUi.BUTTON, PixelUi.GOLD);
        ui.textCentered(editor.question(), x, y + 6, w, PixelUi.GOLD);
        for (int i = 0; i < lines.size(); i++) ui.text(lines.get(i), x + 8, y + 20 + i * 11, PixelUi.TEXT);
        ui.textCentered(editor.questionHint(), x, y + h - 13, w, PixelUi.DIM);
    }

    private void drawToolbar() {
        int step = TOOL_SLOT + 1, w = (Tool.values().length + 1) * step + 7 + Tool.ROWS.length * 4, h = TOOL_SLOT + 8;
        int px = (ui.w - w) / 2, py = ui.h - h - 4;
        ui.hot(px, py, w, h, null, null);
        ui.box(px, py, w, h, PixelUi.PANEL, PixelUi.EDGE);
        int x = px + 4;
        for (Tool[] row : Tool.ROWS) {
            for (Tool t : row) {
                ui.slot(x, py + 4, TOOL_SLOT, t == editor.tool, () -> editor.setTool(t));
                ui.icon(t.icon, x + 1, py + 5);
                if (ui.hover(x, py + 4, TOOL_SLOT, TOOL_SLOT)) plaque(t.title + "  " + t.key, ui.w / 2, py - 17);
                x += step;
            }
            x += 4;
        }
        ui.slot(x, py + 4, TOOL_SLOT, false, () -> open = true);
        ui.icon("menu", x + 1, py + 5);
        if (ui.hover(x, py + 4, TOOL_SLOT, TOOL_SLOT)) plaque("Open the menu (Tab)", ui.w / 2, py - 17);
    }

    /** A small name above something on the map; x and y in screen pixels. */
    void tag(String s, int x, int y, Color c) {
        int w = ui.textWidth(s) + 6;
        ui.origin(x - w * ui.p / 2, y - 12 * ui.p);
        ui.rect(0, 0, w, 11, PixelUi.INK);
        ui.text(s, 3, 2, c);
        ui.origin(0, 0);
    }

    private void drawZoom() {
        int size = 14, w = 64, x = (open && !editor.onErrand() ? ui.w - WIDTH - 10 : ui.w - 5) - w, y = 5;
        ui.hot(x, y, w, size, null, dir -> editor.zoomBy(-dir));
        ui.textButton("-", x, y, size, size, PixelUi.EDGE, () -> editor.zoomBy(-1));
        ui.textButton(editor.zoomText(), x + size + 1, y, w - size * 2 - 2, size, PixelUi.EDGE, editor::resetZoom);
        ui.textButton("+", x + w - size, y, size, size, PixelUi.EDGE, () -> editor.zoomBy(1));
        if (!editor.onErrand()) {
            ui.iconButton("play", x - size - 5, y, size, false, editor::playFromHere);
            if (ui.hover(x - size - 5, y, size, size)) {
                String play = "Play from here  F5";
                plaque(play, x + w - (ui.textWidth(play) + 11) / 2, y + size + 2);
            }
        }
        if (!ui.hover(x, y, w, size)) return;
        String hint = "Ctrl + wheel, or + and -";
        plaque(hint, x + w - (ui.textWidth(hint) + 11) / 2, y + size + 2);
    }

    private void plaque(String s, int centerX, int y) {
        int w = ui.textWidth(s) + 11;
        ui.box(centerX - w / 2, y, w, 15, PixelUi.BUTTON, PixelUi.EDGE);
        ui.text(s, centerX - w / 2 + 6, y + 4, PixelUi.TEXT);
    }

    /** Top left: what the two mouse buttons do right now. Centre: the latest message. */
    private void drawHints(boolean overList) {
        Tool t = editor.tool;
        String target = editor.targetText(), left = t.left, right = t.right;
        if (overList) {
            left = "Choose this";
            right = "Choose several";
        } else if (t == Tool.SELECT && editor.selection.isPasting()) {
            left = "Put it here";
            right = "Stop";
        } else if (t == Tool.SELECT && editor.selection.hasBox()) {
            left = "New box, or drag this one";
        } else if (t == Tool.NATURE && editor.nature.isShowing()) {
            left = editor.nature.brushes() ? "Click: keep   Drag: more" : "Keep it, or drag a new box";
            if (editor.nature.brushes()) right = "Take some away";
        } else if (t == Tool.NATURE) {
            if (editor.nature.brushes()) left = "Paint where it grows";
            right = null;
        } else if (t == Tool.WATER && editor.nature.isShowing()) {
            left = "Keep the plants";
            right = "No plants";
        } else if (t == Tool.WATER) {
            left = editor.water.hints()[0];
            right = editor.water.hints()[1];
        } else if (t == Tool.PATH) {
            left = editor.path.hints()[0];
            right = editor.path.hints()[1];
        } else if (t == Tool.CLIFF) {
            left = editor.cliff.hints()[0];
            right = editor.cliff.hints()[1];
        }
        int w = Math.max(ui.textWidth(left), right == null ? 0 : ui.textWidth(right)) + 23;
        if (target != null) w = Math.max(w, ui.textWidth(target) + 11);
        int lines = 1 + (right == null ? 0 : 1) + (target == null ? 0 : 1);
        ui.box(5, 5, w, lines * 12 + 6, PixelUi.BUTTON, PixelUi.EDGE);
        int y = 9;
        ui.icon("mouse_left", 9, y - 1);
        ui.text(left, 21, y + 1, PixelUi.TEXT);
        y += 12;
        if (right != null) {
            ui.icon("mouse_right", 9, y - 1);
            ui.text(right, 21, y + 1, PixelUi.TEXT);
            y += 12;
        }
        if (target != null) ui.text(target, 10, y + 1, PixelUi.GOLD);

        String status = editor.status();
        int free = open ? ui.w - WIDTH - 8 : ui.w;
        if (status != null) plaque(ui.fit(status, free - 24), free / 2, ui.h - (open ? 22 : 51));
    }

    static final int LOOK_W = 73, LOOK_H = 15, NATURE_ROW = 13;

    /** Where the button of a preset is, from the corner of the first. */
    static int[] lookAt(int i) { return new int[] { i % 2 * (LOOK_W + 4), i / 2 * (LOOK_H + 1) }; }
    /** All that the nature tool shows below the tools: presets, settings (the last two have a row of their own) and buttons. */
    static int natureHigh(int settings) { return (Nature.Look.values().length + 1) / 2 * (LOOK_H + 1) + 1 + ((settings - 1) / 2 + 2) * NATURE_ROW + 1 + 16; }

    /** What can grow, and what to do with what has grown. */
    private void drawNature(int x, int y) {
        int i = 0;
        for (Nature.Look l : Nature.Look.values()) {
            int[] at = lookAt(i++);
            int lx = x + at[0], ly = y + at[1];
            ui.slot(lx, ly, LOOK_W, LOOK_H, l == editor.nature.look, () -> editor.nature.choose(l));
            Sprite s = Plants.icon(l.icon);
            if (s != null) {
                int room = 13 * ui.p, k = Math.max(1, Math.min(ui.p, room * 2 / Math.max(s.getWidth(), s.getHeight()))), pw = s.getWidth() * k / 2, ph = s.getHeight() * k / 2;
                ui.pixels(s, (lx + 9) * ui.p - pw / 2, (ly + LOOK_H / 2) * ui.p - ph / 2, pw, ph);
            }
            ui.text(l.title, lx + 18, ly + 4, PixelUi.TEXT);
        }
        y += (Nature.Look.values().length + 1) / 2 * (LOOK_H + 1) + 1;
        List<MapEditor.Setting> all = editor.settings();
        int pairs = all.size() - 2;
        for (i = 0; i < all.size(); i++) {
            MapEditor.Setting s = all.get(i);
            int sx = x + i % 2 * (LOOK_W + 4), sy = y + i / 2 * NATURE_ROW;
            if (i < pairs && Character.isDigit(s.value().charAt(0))) ui.stepper(s.label(), s.value(), sx, sy, LOOK_W, 27, s.step());
            else if (i < pairs) next(s, sx, sy, LOOK_W);
            else ui.stepper(s.label(), s.value(), x, y + ((pairs + 1) / 2 + i - pairs) * NATURE_ROW, INNER, 32, s.step());
        }
        y += ((pairs + 1) / 2 + 2) * NATURE_ROW + 1;
        if (!editor.nature.isShowing()) {
            ui.textCentered(editor.nature.brushes() ? "Paint on the map" : "Drag a box on the map", x, y + 4, INNER, PixelUi.DIM);
            return;
        }
        String[][] buttons = { { "Keep", "Enter" }, { "Other", "R" }, { "Away", "Esc" } };
        Runnable[] does = { editor.nature::keep, editor.nature::other, editor.nature::letGo };
        for (i = 0; i < 3; i++) {
            ui.textButton(buttons[i][0], x + i * 51, y, 48, 16, i == 0 ? PixelUi.GOLD : PixelUi.EDGE, does[i]);
            if (ui.hover(x + i * 51, y, 48, 16)) tip(buttons[i][0] + "  " + buttons[i][1], i == 1 ? "Another one of the same sort. The wheel makes it thicker or thinner." : null, y);
        }
    }

    /** A setting with few values and little room: a click takes the next one. */
    private void next(MapEditor.Setting s, int x, int y, int w) {
        ui.box(x, y, w, 12, ui.hover(x, y, w, 12) ? PixelUi.BUTTON_HI : PixelUi.BUTTON, PixelUi.EDGE);
        ui.text(s.label(), x + 4, y + 2, PixelUi.TEXT);
        ui.text(s.value(), x + w - 4 - ui.textWidth(s.value()), y + 2, PixelUi.GOLD);
        ui.hot(x, y, w, 12, () -> s.step().accept(1), dir -> s.step().accept(-dir));
    }

    private void drawHelp(int x, int y) {
        String[] lines = switch (editor.tool) {
            case WALL -> new String[]{ "Drag a box where", "nobody may walk.", "Red = blocked.", "", "Shift: exact size" };
            case HAND -> new String[]{ "Grab anything and", "drag it somewhere", "else.", "", "Click a plant to", "choose what blows", "do to it." };
            case PATH -> new String[]{ "This map has no", "terrain sets yet.", "", "Make one in Tiled:", "open a tileset and", "choose Terrain Sets." };
            case WATER -> new String[]{ "This map has no", "shores for water.", "", "It needs a layer", "Water, and a sheet", "of shores that has", "a terrain set with", "water in its name", "(Tiled)." };
            case CLIFF -> new String[]{ "This map has no", "cliff tiles.", "", "Make a new map from", "one that has them." };
            case BROOM -> new String[]{ "Drag over what", "should go away." };
            case DROPPER -> new String[]{ "Click anything on", "the map to get more", "of it.", "", "Middle click does", "this with any tool." };
            default -> new String[0];
        };
        for (int i = 0; i < lines.length; i++) ui.text(lines[i], x, y + i * 11, PixelUi.DIM);
    }

    // ── Things ───────────────────────────────────────────────────────────────

    private void drawPreview(GdxRenderer g2, int x, int y, int size) {
        ui.box(x, y, size, size, PixelUi.SLOT, PixelUi.EDGE);
        List<Item> mixed = chosen(editor.tool);
        int n = mixed.size() == 1 ? 1 : mixed.size() <= 4 ? 2 : 3, part = size / n;
        for (int i = 0; i < Math.min(mixed.size(), n * n); i++) {
            drawItem(g2, mixed.get(i), (x + i % n * part) * ui.p, (y + i / n * part) * ui.p, part * ui.p, 0, 2f);
        }
    }

    private void drawItemPicker(GdxRenderer g2, int x, int y, int bottom) {
        List<Item> list = items.get(editor.tool);
        int perRow = PER_ROW, pitch = ITEM_SLOT + ROW_GAP;
        List<Item> picks = chosen(editor.tool);
        Item current = picks.get(picks.size() - 1);
        int gridY = y + 12;
        if (bottom - gridY < ITEM_SLOT) return; // the chosen thing's settings need the room
        int visible = Math.max(1, (bottom - gridY + ROW_GAP) / pitch);
        int total = (list.size() + perRow - 1) / perRow;
        if (reveal) {
            int row = list.indexOf(current) / perRow;
            itemScroll = clamp(itemScroll, row - visible + 1, row);
            reveal = false;
        }
        itemScroll = clamp(itemScroll, 0, Math.max(0, total - visible));
        ui.hot(x, gridY, INNER, bottom - gridY, null, dir -> itemScroll += dir);

        for (int i = itemScroll * perRow; i < Math.min(list.size(), (itemScroll + visible) * perRow); i++) {
            Item it = list.get(i);
            drawSlot(g2, it, x + i % perRow * ITEM_STEP, gridY + (i / perRow - itemScroll) * pitch, picks.contains(it), () -> choose(it, addKey()));
        }
        String title = picks.size() > 1 ? picks.size() + " kinds, mixed" : current.label();
        ui.textCentered(ui.fit(title, INNER - 26), x, y, INNER, PixelUi.GOLD);
        if (picks.size() == 1 && !isPlain(current)) {
            int sx = x + INNER - 11;
            boolean over = ui.hover(sx - 2, y - 2, 13, 13);
            star(sx, y - 1, finder.isFavourite(current) ? PixelUi.GOLD : over ? PixelUi.TEXT : PixelUi.EDGE);
            ui.hot(sx - 2, y - 2, 13, 13, () -> finder.toggleFavourite(current), null);
            if (over) tip(finder.isFavourite(current) ? "No favourite any more" : "Favourite", "The middle button on a picture does the same.", y);
        }
        if (total > visible) scrollbar(x + INNER + 1, gridY, bottom - gridY, itemScroll, visible, total);
    }

    /** One small picture, with a big one beside the menu while the mouse is on it. */
    void drawSlot(GdxRenderer g2, Item it, int x, int y, boolean chosen, Runnable click) {
        ui.slot(x, y, ITEM_SLOT, chosen, click);
        shown.put(it, new int[]{ x, y });
        drawItem(g2, it, x * ui.p, y * ui.p, ITEM_SLOT * ui.p, ui.p, 2f);
        if (!isPlain(it) && finder.isFavourite(it)) ui.rect(x + ITEM_SLOT - 5, y + 2, 3, 3, PixelUi.GOLD);
        if (ui.hover(x, y, ITEM_SLOT, ITEM_SLOT)) show(g2, it, y);
    }

    private void star(int x, int y, Color c) {
        ui.rect(x + 4, y, 1, 9, c);
        ui.rect(x + 3, y + 2, 3, 5, c);
        ui.rect(x, y + 3, 9, 1, c);
        ui.rect(x + 1, y + 4, 7, 1, c);
        ui.rect(x + 2, y + 5, 5, 2, c);
        ui.rect(x + 1, y + 7, 2, 1, c);
        ui.rect(x + 6, y + 7, 2, 1, c);
        ui.rect(x + 4, y + 7, 1, 2, PixelUi.PANEL);
    }

    /** Not a thing, only what something is painted with. */
    private static boolean isPlain(Item it) { return it.type().equals("Ground") || it.type().equals("Water") || it.type().equals("Cliff"); }

    static String wayIcon(Item it) {
        return it.type().equals("SpawnPoint") ? "spot" : it.type().equals("MapTransition") ? "exit" : "door";
    }

    /** Draw an item centred in a box, at most this many times its art and only ever 4x, 2x, 1x, 1/2 or 1/4, so pixels stay even. */
    private void drawItem(GdxRenderer g2, Item it, int x, int y, int box, int border, float most) {
        int room = box - border * 4;
        if ("IT_Prop".equals(it.type())) {
            int size = IT_Prop.worldSize(gp, it.value());
            while (size > room + border * 2) size /= 2;
            IT_Prop.drawIcon(g2, gp, it.value(), x + (box - size) / 2, y + (box - size) / 2, size);
            return;
        }
        if (it.type().equals("MapTransition") || it.type().equals("SpawnPoint") || it.value().equals("hidden")) {
            Sprite pic = PixelUi.iconSprite(wayIcon(it));
            if (pic != null) g2.drawImage(pic, x + (box - 16 * ui.p) / 2, y + (box - 16 * ui.p) / 2, 16 * ui.p, 16 * ui.p);
            return;
        }
        if (it.type().equals("IT_FightArea") || it.type().equals("IT_InkWall")) { // these have no picture in the game
            Sprite pic = PixelUi.iconSprite(it.type().equals("IT_InkWall") ? "ink" : "fight");
            if (pic != null) g2.drawImage(pic, x + (box - 16 * ui.p) / 2, y + (box - 16 * ui.p) / 2, 16 * ui.p, 16 * ui.p);
            return;
        }
        Sprite s = switch (it.type()) {
            case "Ground", "Water", "Cliff" -> {
                tile.Tile t = gp.tileM.getTileByGID(Integer.parseInt(it.prop()));
                yield t == null ? null : t.image;
            }
            case "NPC_Generic", "Monster", "Chest", "Item", "Door", "Board" -> portrait(it);
            case "IT_Gate", "IT_Lever", "IT_Plate", "IT_Statue", "IT_Target", "IT_Bridge", "IT_CrackedWall", "IT_CrackedFloor", "IT_ResetStone", "IT_Current", "IT_Lamp", "IT_Crystal", "IT_Waterfall", "IT_Vine", "IT_BigLeaf", "IT_Bouncer", "IT_Animal", "IT_SunSpot", "IT_PaintingPiece", "HiddenChest", "Note", "SwordStone" -> portrait(it);
            case "IT_GrassPatch" -> IT_GrassPatch.spriteFor(it.value());
            case "IT_Grass" -> Plants.icon("blades");
            default -> ResourceCache.loadImageIfPresent(Breakable.KINDS.get(it.value()).spritePath());
        };
        if (s == null) return;
        float k = most;
        while (k > 0.25f && Math.max(s.getWidth(), s.getHeight()) * k > room + border * 2) k /= 2f;
        int w = Math.round(s.getWidth() * k), h = Math.round(s.getHeight() * k);
        g2.drawImage(s, x + (box - w) / 2, y + (box - h) / 2, w, h);
    }

    /** The picture of a monster that will come there, in the world. */
    void drawMonster(GdxRenderer g2, String id, int x, int y) {
        Sprite s = portrait(new Item(Things.readable(id), "Monster", null, id, false));
        if (s == null || s.isHeadless()) return;
        g2.setAlpha(0.8f);
        g2.drawImage(s, x - s.getWidth(), y - s.getHeight() * 2 + 8, s.getWidth() * 2, s.getHeight() * 2);
        g2.setAlpha(1f);
    }

    /** What this person, monster or item looks like in the game. */
    private Sprite portrait(Item it) {
        if (portraits.containsKey(it) || madePortrait) return portraits.get(it);
        madePortrait = true;
        Sprite s = null;
        try {
            Entity e = gp.mapObjectLoader.buildEntity(Things.groupOf(it.type()),
                TmxPatcher.parse(Things.block(it, 0, 0, 0, 0, false)));
            if (e != null) s = e.portraitSprite();
        } catch (java.io.IOException | RuntimeException e) {
            System.out.println("[MapEditor] no picture for " + it.label() + ": " + e);
        }
        portraits.put(it, s);
        return s;
    }

    // ── Tiles ────────────────────────────────────────────────────────────────

    private void drawTilePicker(GdxRenderer g2, int x, int y, int bottom) {
        TileManager.Tileset ts = tileset();
        if (ts == null) return;
        int n = gp.tileM.getTilesets().size(), size = 13;
        ui.hot(x, y, INNER, size, null, dir -> showSheet(Math.floorMod(tilesetIndex + dir, n)));
        ui.box(x, y, size, size, PixelUi.BUTTON, PixelUi.EDGE);
        ui.arrow(x + 4, y + 3, -1, PixelUi.TEXT);
        ui.hot(x, y, size, size, () -> showSheet(Math.floorMod(tilesetIndex - 1, n)), null);
        int next = x + INNER - size * 2 - 1;
        ui.box(next, y, size, size, PixelUi.BUTTON, PixelUi.EDGE);
        ui.arrow(next + 5, y + 3, 1, PixelUi.TEXT);
        ui.hot(next, y, size, size, () -> showSheet(Math.floorMod(tilesetIndex + 1, n)), null);
        drawDice(x + INNER - size, y, size);
        int nameW = INNER - size * 3 - 3;
        ui.textButton(ui.fit(pretty(ts.name()), nameW - 6), x + size + 1, y, nameW, size,
            choosingSheet ? PixelUi.GOLD : PixelUi.EDGE, () -> choosingSheet = !choosingSheet);
        y += size + 2;

        if (choosingSheet) drawSheetList(x, y, bottom);
        else drawSheet(g2, ts, x, y, bottom);
    }

    /** Switches between painting the selection as it is, and a random tile of it in each cell. */
    private void drawDice(int x, int y, int size) {
        boolean on = isRandom(), over = ui.hover(x, y, size, size);
        ui.box(x, y, size, size, over ? PixelUi.BUTTON_HI : PixelUi.BUTTON, on ? PixelUi.GOLD : PixelUi.EDGE);
        ui.rect(x + 3, y + 3, 7, 7, on ? Color.WHITE : PixelUi.DIM);
        for (int[] dot : new int[][]{ {1, 1}, {5, 1}, {3, 3}, {1, 5}, {5, 5} }) ui.rect(x + 3 + dot[0], y + 3 + dot[1], 1, 1, PixelUi.INK);
        ui.hot(x, y, size, size, this::toggleRandom, null);
        if (over) plaque(on ? "Random tiles: on" : "Random tiles: off", x - WIDTH, y);
    }

    static String pretty(String name) { return name.replace('_', ' '); }

    private void drawSheetList(int x, int y, int bottom) {
        List<TileManager.Tileset> all = gp.tileM.getTilesets();
        int rowH = 11, visible = (bottom - y) / rowH;
        sheetListScroll = clamp(sheetListScroll, 0, Math.max(0, all.size() - visible));
        ui.rect(x, y, INNER, bottom - y, PixelUi.BUTTON);
        ui.hot(x, y, INNER, bottom - y, null, dir -> sheetListScroll += dir * 2);
        for (int i = sheetListScroll; i < Math.min(all.size(), sheetListScroll + visible); i++) {
            int ry = y + (i - sheetListScroll) * rowH, index = i;
            boolean hover = ui.hover(x, ry, INNER, rowH);
            if (hover) ui.rect(x, ry, INNER, rowH, PixelUi.BUTTON_HI);
            ui.text(ui.fit(pretty(all.get(i).name()), INNER - 8), x + 4, ry + 2,
                i == tilesetIndex ? PixelUi.GOLD : PixelUi.TEXT);
            ui.hot(x, ry, INNER, rowH, () -> showSheet(index), null);
        }
        if (all.size() > visible) scrollbar(x + INNER + 1, y, bottom - y, sheetListScroll, visible, all.size());
    }

    private void drawSheet(GdxRenderer g2, TileManager.Tileset ts, int x, int y, int bottom) {
        int roomW = INNER * ui.p, roomH = (bottom - y) * ui.p;
        // Small sheets at their size in the game, wide ones at half that; never anything in between.
        int k = ts.columns() * TILE * 2 <= roomW ? 2 : 1;
        cell = TILE * k;
        cols = Math.min(roomW / cell, ts.columns());
        rows = Math.min(roomH / cell, sheetRows());
        scrollCol = clamp(scrollCol, 0, ts.columns() - cols);
        scrollRow = clamp(scrollRow, 0, sheetRows() - rows);
        sheetX = x * ui.p + (roomW - cols * cell) / 2;
        sheetY = y * ui.p;
        g2.setColor(PixelUi.INK);
        g2.fillRect(sheetX - ui.p, sheetY - ui.p, cols * cell + ui.p * 2, rows * cell + ui.p * 2);
        g2.setColor(SHEET_BG);
        g2.fillRect(sheetX, sheetY, cols * cell, rows * cell);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Sprite s = ts.image((scrollRow + r) * ts.columns() + scrollCol + c);
                if (s != null) g2.drawImage(s, sheetX + c * cell, sheetY + r * cell, cell, cell);
            }
        }
        if (sheetRows() > rows) scrollbar(x + INNER + 1, y, bottom - y, scrollRow, rows, sheetRows());
        if (ts.columns() > cols) {
            int w = Math.max(6, INNER * cols / ts.columns());
            ui.rect(x, bottom + 1, INNER, 2, PixelUi.PANEL_LO);
            ui.rect(x + (INNER - w) * scrollCol / Math.max(1, ts.columns() - cols), bottom + 1, w, 2, PixelUi.EDGE);
        }

        for (long gid : mix) {
            int index = (int) gid - ts.firstGID(), c = index % ts.columns() - scrollCol, r = index / ts.columns() - scrollRow;
            if (index < 0 || index >= ts.tileCount() || c < 0 || r < 0 || c >= cols || r >= rows) continue;
            frame(g2, sheetX + c * cell, sheetY + r * cell, cell, cell, ui.p, PixelUi.GOLD);
        }
        if (!mix.isEmpty()) return;

        // Selection, cut to the part of the sheet that is scrolled into view.
        int c0 = Math.max(Math.min(selC0, selC1) - scrollCol, 0);
        int c1 = Math.min(Math.max(selC0, selC1) - scrollCol, cols - 1);
        int r0 = Math.max(Math.min(selR0, selR1) - scrollRow, 0);
        int r1 = Math.min(Math.max(selR0, selR1) - scrollRow, rows - 1);
        if (c0 <= c1 && r0 <= r1) {
            frame(g2, sheetX + c0 * cell, sheetY + r0 * cell, (c1 - c0 + 1) * cell, (r1 - r0 + 1) * cell, ui.p, PixelUi.GOLD);
        }
    }

    void scrollbar(int x, int y, int h, int first, int visible, int total) {
        int bar = Math.max(6, h * visible / total);
        ui.rect(x, y, 2, h, PixelUi.PANEL_LO);
        ui.rect(x, y + (h - bar) * first / Math.max(1, total - visible), 2, bar, PixelUi.EDGE);
    }

    /** A frame around a screen area, with a dark line outside so it shows on any background. */
    static void frame(GdxRenderer g2, int x, int y, int w, int h, int t, Color c) {
        ring(g2, x - t, y - t, w + t * 2, h + t * 2, t, PixelUi.INK);
        ring(g2, x, y, w, h, t, c);
    }

    private static void ring(GdxRenderer g2, int x, int y, int w, int h, int t, Color c) {
        g2.setColor(c);
        g2.fillRect(x, y, w, t);
        g2.fillRect(x, y + h - t, w, t);
        g2.fillRect(x, y + t, t, h - t * 2);
        g2.fillRect(x + w - t, y + t, t, h - t * 2);
    }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
