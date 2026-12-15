package editor;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import tile.Breakable;
import tile.IT_GrassPatch;
import tile.IT_Prop;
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

    private static final int INNER = 124, PAD = 7, WIDTH = INNER + PAD * 2; // art pixels
    private static final int TOOL_SLOT = 20, ITEM_SLOT = 26, GAP = 6, ROW_GAP = 4;
    private static final int TILE = 32; // screen pixels per tile in the sheet at 1x
    private static final Color SHEET_BG = new Color(86, 112, 164);

    private final GamePanel gp;
    private final MapEditor editor;
    final PixelUi ui = new PixelUi();

    boolean open = true;

    private final Map<Tool, List<Item>> items = new EnumMap<>(Tool.class);
    private final Map<Tool, Integer> chosen = new EnumMap<>(Tool.class);
    private int itemScroll = 0; // rows

    private int tilesetIndex = 0;
    private boolean choosingSheet = false; // showing the list of tilesets instead of one
    private int sheetListScroll = 0;
    private int scrollCol = 0, scrollRow = 0; // top-left tile shown
    private int selC0 = 0, selR0 = 0, selC1 = 0, selR1 = 0;
    private boolean selecting = false, panning = false;
    private int panX, panY;

    // Where the sheet was last drawn, in screen pixels; cols is 0 while it is not shown.
    private int sheetX, sheetY, cell = TILE, cols, rows;

    EditorPanel(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    // ── What can be placed ───────────────────────────────────────────────────

    /** Rebuild the object lists, picking up PNGs added to the Patches folder since last time. */
    void refreshItems() {
        List<Item> plants = new ArrayList<>();
        plants.add(new Item("grass", "IT_GrassPatch", null, "default", true));
        plants.add(new Item("blades", "IT_Grass", null, "", false));
        File patches = new File(ResourceCache.getDevSourceDir(), IT_GrassPatch.PATCH_DIR);
        File[] pngs = patches.listFiles((d, n) -> n.toLowerCase().endsWith(".png"));
        if (pngs != null) {
            Arrays.sort(pngs);
            for (File f : pngs) {
                String name = f.getName().substring(0, f.getName().length() - 4);
                plants.add(new Item(name, "IT_GrassPatch", "variant", name, true));
            }
        }
        List<Item> trees = new ArrayList<>();
        for (String v : IT_Prop.variantNames()) {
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
    }

    /** Forget tileset positions that belong to the previous map. */
    void onMapChanged() {
        showSheet(0);
        choosingSheet = false;
    }

    private void showSheet(int index) {
        tilesetIndex = index;
        scrollCol = scrollRow = 0;
        selC0 = selR0 = selC1 = selR1 = 0;
        selecting = false;
        choosingSheet = false;
        editor.onStampChanged();
    }

    Item item(Tool tool) {
        List<Item> list = items.get(tool);
        return list.get(Math.min(chosen.getOrDefault(tool, 0), list.size() - 1));
    }

    /** Choose this object and report the tool that places it, or null if there is none. */
    Tool selectItem(String type, String value) {
        for (Map.Entry<Tool, List<Item>> e : items.entrySet()) {
            for (int i = 0; i < e.getValue().size(); i++) {
                Item it = e.getValue().get(i);
                if (!it.type().equals(type) || !it.value().equals(value)) continue;
                chosen.put(e.getKey(), i);
                return e.getKey();
            }
        }
        return null;
    }

    void onToolChanged() {
        itemScroll = 0;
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

    /** False if only empty squares of the sheet are selected. */
    boolean hasTiles() {
        for (long[] column : stamp()) for (long gid : column) if (gid != 0) return true;
        return false;
    }

    void selectTile(int gid) {
        List<TileManager.Tileset> all = gp.tileM.getTilesets();
        for (int i = all.size() - 1; i >= 0; i--) {
            int index = gid - all.get(i).firstGID();
            if (index < 0 || index >= all.get(i).tileCount()) continue;
            showSheet(i);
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
        selecting = true;
        selC0 = selC1 = sheetCol(x);
        selR0 = selR1 = sheetRow(y);
        editor.onStampChanged();
    }

    /** Right button: grab the sheet and slide it. */
    void pressRight(int x, int y) {
        panning = overSheet(x, y);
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
            scrollCol += dc;
            scrollRow += dr;
            panX -= dc * cell;
            panY -= dr * cell;
        }
    }

    void release() { selecting = panning = false; }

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
        cols = 0;
        drawHints();
        if (open) drawMenu(g2); else drawToolbar();
        ui.end();
    }

    private void drawMenu(GdxRenderer g2) {
        int px = ui.w - WIDTH - 5, py = 5, ph = ui.h - 10, x = px + PAD, bottom = py + ph - PAD;
        ui.hot(px, py, WIDTH, ph, null, null); // the menu never lets a click through to the map
        ui.box(px, py, WIDTH, ph, PixelUi.PANEL_LO, PixelUi.EDGE);
        ui.rect(px + 4, py + 4, WIDTH - 8, ph - 8, PixelUi.PANEL);

        int y = py + PAD;
        int small = 18;
        ui.textButton("Save", x, y, 32, small, editor.isDirty() ? PixelUi.GOLD : PixelUi.EDGE, editor::save);
        int bx = x + INNER - small * 4 - 3;
        ui.iconButton("undo", bx, y, small, false, editor::undo);
        ui.iconButton("redo", bx + small + 1, y, small, false, editor::redo);
        ui.iconButton("grid", bx + (small + 1) * 2, y, small, editor.showGrid, () -> editor.showGrid = !editor.showGrid);
        ui.iconButton("light", bx + (small + 1) * 3, y, small, editor.fullBright, () -> editor.fullBright = !editor.fullBright);
        y += small + 4;

        Tool named = editor.tool;
        for (Tool t : Tool.values()) {
            int tx = x + (t.ordinal() % 5) * (TOOL_SLOT + GAP), ty = y + (t.ordinal() / 5) * (TOOL_SLOT + ROW_GAP);
            ui.slot(tx, ty, TOOL_SLOT, t == editor.tool, () -> editor.setTool(t));
            ui.icon(t.icon, tx + 2, ty + 2);
            if (ui.hover(tx, ty, TOOL_SLOT, TOOL_SLOT)) named = t;
        }
        y += (TOOL_SLOT + ROW_GAP) * 2 + 1;

        ui.textCentered(named.job, x, y, INNER, PixelUi.TEXT);
        y += 12;

        // The picture of what is being placed sits next to the settings, at its size in the game.
        int settingsW = INNER;
        if (editor.tool.placesObjects()) {
            int size = 44;
            settingsW = INNER - size - 3;
            drawPreview(g2, x + INNER - size, y, size);
        }
        int rowsUsed = 0;
        for (MapEditor.Setting s : editor.settings()) {
            ui.stepper(s.label(), s.value(), x, y + rowsUsed * 15, settingsW,
                editor.tool.placesObjects() ? 25 : 32, s.step());
            rowsUsed++;
        }
        y += editor.tool.placesObjects() ? 47 : rowsUsed * 15 + 1;

        if (editor.tool.paintsTiles()) drawTilePicker(g2, x, y, bottom);
        else if (editor.tool.placesObjects()) drawItemPicker(g2, x, y, bottom);
        else drawHelp(x, y + 2);

        // Close button, hanging off the corner.
        int cx = px + WIDTH - 12, cy = py - 4;
        ui.box(cx, cy, 16, 16, ui.hover(cx, cy, 16, 16) ? new Color(255, 110, 100) : new Color(206, 50, 60), Color.WHITE);
        ui.icon("close", cx, cy);
        ui.hot(cx, cy, 16, 16, () -> open = false, null);
    }

    private void drawToolbar() {
        Tool[] tools = Tool.values();
        int step = TOOL_SLOT + 1, w = (tools.length + 1) * step + 11, h = TOOL_SLOT + 8;
        int px = (ui.w - w) / 2, py = ui.h - h - 4;
        ui.hot(px, py, w, h, null, null);
        ui.box(px, py, w, h, PixelUi.PANEL, PixelUi.EDGE);
        for (Tool t : tools) {
            int x = px + 4 + t.ordinal() * step;
            ui.slot(x, py + 4, TOOL_SLOT, t == editor.tool, () -> editor.setTool(t));
            ui.icon(t.icon, x + 2, py + 6);
            if (ui.hover(x, py + 4, TOOL_SLOT, TOOL_SLOT)) plaque(t.title + ": " + t.job, ui.w / 2, py - 17);
        }
        int x = px + 8 + tools.length * step;
        ui.slot(x, py + 4, TOOL_SLOT, false, () -> open = true);
        ui.icon("menu", x + 2, py + 6);
        if (ui.hover(x, py + 4, TOOL_SLOT, TOOL_SLOT)) plaque("Open the menu (Tab)", ui.w / 2, py - 17);
    }

    private void plaque(String s, int centerX, int y) {
        int w = ui.textWidth(s) + 11;
        ui.box(centerX - w / 2, y, w, 15, PixelUi.BUTTON, PixelUi.EDGE);
        ui.text(s, centerX - w / 2 + 6, y + 4, PixelUi.TEXT);
    }

    /** Top left: what the two mouse buttons do right now. Centre: the latest message. */
    private void drawHints() {
        Tool t = editor.tool;
        String target = editor.targetText();
        int w = Math.max(ui.textWidth(t.left), t.right == null ? 0 : ui.textWidth(t.right)) + 23;
        if (target != null) w = Math.max(w, ui.textWidth(target) + 11);
        int lines = 1 + (t.right == null ? 0 : 1) + (target == null ? 0 : 1);
        ui.box(5, 5, w, lines * 12 + 6, PixelUi.BUTTON, PixelUi.EDGE);
        int y = 9;
        ui.icon("mouse_left", 9, y - 1);
        ui.text(t.left, 21, y + 1, PixelUi.TEXT);
        y += 12;
        if (t.right != null) {
            ui.icon("mouse_right", 9, y - 1);
            ui.text(t.right, 21, y + 1, PixelUi.TEXT);
            y += 12;
        }
        if (target != null) ui.text(target, 10, y + 1, PixelUi.GOLD);

        String status = editor.status();
        int free = open ? ui.w - WIDTH - 8 : ui.w;
        if (status != null) plaque(ui.fit(status, free - 24), free / 2, ui.h - (open ? 22 : 51));
    }

    private void drawHelp(int x, int y) {
        String[] lines = switch (editor.tool) {
            case WALL -> new String[]{ "Drag a box where", "nobody may walk.", "Red = blocked.", "", "Shift: exact size" };
            case HAND -> new String[]{ "Grab a plant, tree", "or crate and drag", "it somewhere else." };
            case BROOM -> new String[]{ "Drag over what", "should go away." };
            case DROPPER -> new String[]{ "Click anything on", "the map to get more", "of it.", "", "Middle click does", "this with any tool." };
            default -> new String[0];
        };
        for (int i = 0; i < lines.length; i++) ui.text(lines[i], x, y + i * 11, PixelUi.DIM);
    }

    // ── Things ───────────────────────────────────────────────────────────────

    private void drawPreview(GdxRenderer g2, int x, int y, int size) {
        ui.box(x, y, size, size, PixelUi.SLOT, PixelUi.EDGE);
        drawItem(g2, item(editor.tool), x * ui.p, y * ui.p, size * ui.p, 0);
    }

    private void drawItemPicker(GdxRenderer g2, int x, int y, int bottom) {
        List<Item> list = items.get(editor.tool);
        int perRow = 4, pitch = ITEM_SLOT + ROW_GAP, stepX = ITEM_SLOT + GAP;
        Item current = item(editor.tool), named = current;
        int gridY = y + 12, visible = Math.max(1, (bottom - gridY + ROW_GAP) / pitch);
        int total = (list.size() + perRow - 1) / perRow;
        itemScroll = clamp(itemScroll, 0, Math.max(0, total - visible));
        ui.hot(x, gridY, INNER, bottom - gridY, null, dir -> itemScroll += dir);

        for (int i = itemScroll * perRow; i < Math.min(list.size(), (itemScroll + visible) * perRow); i++) {
            int sx = x + 1 + i % perRow * stepX, sy = gridY + (i / perRow - itemScroll) * pitch, index = i;
            Item it = list.get(i);
            ui.slot(sx, sy, ITEM_SLOT, it == current, () -> chosen.put(editor.tool, index));
            drawItem(g2, it, sx * ui.p, sy * ui.p, ITEM_SLOT * ui.p, ui.p);
            if (ui.hover(sx, sy, ITEM_SLOT, ITEM_SLOT)) named = it;
        }
        ui.textCentered(ui.fit(named.label(), INNER), x, y, INNER, PixelUi.GOLD);
        if (total > visible) scrollbar(x + INNER + 1, gridY, bottom - gridY, itemScroll, visible, total);
    }

    /** Draw an item centred in a box, only ever at 2x, 1x, 1/2 or 1/4 of its art so pixels stay even. */
    private void drawItem(GdxRenderer g2, Item it, int x, int y, int box, int border) {
        int room = box - border * 4;
        if ("IT_Prop".equals(it.type())) {
            int size = IT_Prop.worldSize(gp, it.value());
            while (size > room + border * 2) size /= 2;
            IT_Prop.drawIcon(g2, gp, it.value(), x + (box - size) / 2, y + (box - size) / 2, size);
            return;
        }
        Sprite s = switch (it.type()) {
            case "IT_GrassPatch" -> IT_GrassPatch.spriteFor(it.value());
            case "IT_Grass" -> ResourceCache.loadImageIfPresent("/res/Interactive/Grass_Blade1.png");
            default -> ResourceCache.loadImageIfPresent(Breakable.KINDS.get(it.value()).spritePath());
        };
        if (s == null) return;
        float k = 2f;
        while (k > 0.25f && Math.max(s.getWidth(), s.getHeight()) * k > room + border * 2) k /= 2f;
        int w = Math.round(s.getWidth() * k), h = Math.round(s.getHeight() * k);
        g2.drawImage(s, x + (box - w) / 2, y + (box - h) / 2, w, h);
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
        ui.box(x + INNER - size, y, size, size, PixelUi.BUTTON, PixelUi.EDGE);
        ui.arrow(x + INNER - size + 5, y + 3, 1, PixelUi.TEXT);
        ui.hot(x + INNER - size, y, size, size, () -> showSheet(Math.floorMod(tilesetIndex + 1, n)), null);
        int nameW = INNER - size * 2 - 2;
        ui.textButton(ui.fit(pretty(ts.name()), nameW - 6), x + size + 1, y, nameW, size,
            choosingSheet ? PixelUi.GOLD : PixelUi.EDGE, () -> choosingSheet = !choosingSheet);
        y += size + 2;

        if (choosingSheet) drawSheetList(x, y, bottom);
        else drawSheet(g2, ts, x, y, bottom);
    }

    private static String pretty(String name) { return name.replace('_', ' '); }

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

        // Selection, cut to the part of the sheet that is scrolled into view.
        int c0 = Math.max(Math.min(selC0, selC1) - scrollCol, 0);
        int c1 = Math.min(Math.max(selC0, selC1) - scrollCol, cols - 1);
        int r0 = Math.max(Math.min(selR0, selR1) - scrollRow, 0);
        int r1 = Math.min(Math.max(selR0, selR1) - scrollRow, rows - 1);
        if (c0 <= c1 && r0 <= r1) {
            frame(g2, sheetX + c0 * cell, sheetY + r0 * cell, (c1 - c0 + 1) * cell, (r1 - r0 + 1) * cell, ui.p, PixelUi.GOLD);
        }
    }

    private void scrollbar(int x, int y, int h, int first, int visible, int total) {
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
