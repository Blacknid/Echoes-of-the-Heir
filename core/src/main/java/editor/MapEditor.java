package editor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import gfx.geom.Shape;
import main.GamePanel;
import tile.TileManager;
import tile.interactiveTile;
import ui.PixelUi;
import util.ResourceCache;

/**
 * In-game map editor (developers only): decorate the live map and save it into the same .tmx Tiled
 * uses. Ctrl+D enables debug mode, Ctrl+E opens the editor; what each {@link Tool} does is shown on
 * screen. {@link EditorPanel} is the menu, this class is what happens in the world.
 *
 * <p>The editor keeps its own list of what the map file contains, separate from the live
 * {@code gp.iTile} array. Cutting grass or breaking a crate while playing therefore never deletes it
 * from the map; opening the editor brings such objects back, because it shows the map as authored.
 */
public final class MapEditor {

    /** Object types this editor manages. Spikes, gates and levers carry game logic: left to Tiled. */
    static final Set<String> MANAGED = Set.of("IT_GrassPatch", "IT_Grass", "IT_Prop", "Breakable");

    private static final int PAN_SPEED = 12;
    private static final int MAX_SIZE = 10;
    private static final int MAX_UNDO = 200;
    private static final int[] AMOUNTS = { 1, 2, 5, 10, 15, 25, 35, 50, 75, 100 }; // percent
    private static final String[] BROOM_TARGETS = { "Things", "Tiles", "Walls" };
    private static final String[] WALL_SNAPS = { "Tile", "Half tile", "Free" };

    private static final Color GOLD      = PixelUi.GOLD;
    private static final Color GOLD_FILL = new Color(255, 223, 122, 50);
    private static final Color RED       = PixelUi.RED;
    private static final Color RED_FILL  = new Color(238, 75, 75, 80);
    private static final Color GRID      = new Color(255, 255, 255, 26);

    /** One row of the menu: a value with arrows. {@code step} gets -1 or 1. */
    record Setting(String label, String value, IntConsumer step) {}

    /** What the mouse button currently held down is doing. */
    private enum Action { PAINT, FILL, PLACE, WALL, MOVE, SWEEP_THINGS, SWEEP_TILES, SWEEP_WALLS }

    /** An object in the map file, and its live instance. Compared by identity. */
    private static final class Placed {
        String block;             // its <object> element; the id is reassigned when saved
        final String type, value;
        interactiveTile live;

        Placed(String block, String type, String value) {
            this.block = block;
            this.type = type;
            this.value = value;
        }
    }

    /** A collision object in the map file, and the shapes it blocks. Compared by identity. */
    private static final class Wall {
        String block;
        final Element element;
        List<Shape> shapes = List.of();

        Wall(String block) throws IOException {
            this.block = block;
            this.element = TmxPatcher.parse(block);
        }
    }

    private record CellChange(int layer, int col, int row, long before, long after) {}

    /** Everything done between one mouse press and release; the unit of undo. */
    private static final class Edit {
        final List<CellChange> cells = new ArrayList<>();
        final List<Placed> added = new ArrayList<>();
        final List<Placed> removed = new ArrayList<>();
        final List<Wall> wallsAdded = new ArrayList<>();
        final List<Wall> wallsRemoved = new ArrayList<>();

        boolean isEmpty() { return cells.isEmpty() && added.isEmpty() && removed.isEmpty() && !touchesWalls(); }

        boolean touchesWalls() { return !wallsAdded.isEmpty() || !wallsRemoved.isEmpty(); }
    }

    private final GamePanel gp;
    private final EditorPanel panel;
    private final Random random = new Random();

    private boolean active = false;
    boolean fullBright = false;
    boolean showGrid = true;
    private String status = "";
    private int statusTimer = 0;
    private long lastBlockMessage = 0;

    // ── Session: the state of one loaded map. Stale once that map is reloaded or left. ──
    private File file;
    private String tmxPath;
    private Object loadedLayers;                                      // identity of the tile data we edit
    private final Set<Placed> objects = new LinkedHashSet<>();        // the map as edited
    private final Set<Placed> savedObjects = new LinkedHashSet<>();   // the map as last saved
    private final Set<Wall> walls = new LinkedHashSet<>();
    private final Set<Wall> savedWalls = new LinkedHashSet<>();
    private final Map<Long, Long> savedCells = new LinkedHashMap<>(); // edited cell -> gid in the file
    private final List<Edit> undo = new ArrayList<>();
    private final List<Edit> redo = new ArrayList<>();
    private boolean minimapStale = false;

    // ── Tool and its settings ──
    Tool tool = Tool.FLOWER;
    private final Map<Tool, Integer> sizes = new EnumMap<>(Tool.class); // brush size; 1 = a single tile
    private final Map<Tool, Integer> amounts = new EnumMap<>(Map.of(    // index into AMOUNTS
        Tool.FLOWER, 6, Tool.TREE, 1, Tool.CRATE, 3));
    private boolean snap = true;      // objects land on the tile grid
    private int wallSnap = 1;         // index into WALL_SNAPS
    private int broomTarget = 0;      // index into BROOM_TARGETS
    private int chosenLayer = -1;     // -1 = use autoLayer
    private int autoLayer = 0;

    // ── Stroke in progress ──
    private Edit stroke;
    private Action action;
    private Tool strokeTool;
    private boolean strokeWithLeft;
    private int strokeLayer;
    private final Set<Long> strokeCells = new HashSet<>();
    private int strokeCol, strokeRow; // where it began; anchors repeating stamps
    private int startX, startY, lastWorldX, lastWorldY, lastFreeX, lastFreeY;
    private Placed grabbed;           // being moved by the glove
    private int grabDx, grabDy;       // from the mouse to its position
    private boolean wasLeft, wasRight, usingPanel;

    private interactiveTile ghost; // preview of the object about to be placed
    private String ghostBlock = "";

    // Area the bucket would fill, worked out once per cell the mouse enters.
    private List<int[]> fillArea = List.of();
    private String fillKey = "";
    private int tileEdits = 0; // part of fillKey: the area changes when the tiles do

    public MapEditor(GamePanel gp) {
        this.gp = gp;
        this.panel = new EditorPanel(gp, this);
    }

    public boolean isActive()     { return active; }
    public boolean isFullBright() { return active && fullBright; }

    // ── Open / close ─────────────────────────────────────────────────────────

    public void open() {
        if (active || !gp.debugModeEnabled) return;
        String problem = null;
        if (ResourceCache.getDevSourceDir() == null) {
            problem = "only works when running from the project";
        } else if (gp.multiplayerMode || (gp.bleSession != null && gp.bleSession.isActive())) {
            problem = "not available in multiplayer";
        } else if (gp.cameraLocked) {
            problem = "not available during a cutscene";
        } else {
            try {
                if (!sessionIsCurrent()) beginSession();
            } catch (IOException | RuntimeException e) {
                endSession();
                problem = e.getMessage();
                e.printStackTrace(System.out);
            }
        }
        if (problem != null) {
            gp.ui.addMessage("Map editor: " + problem, RED, 240);
            return;
        }

        if (gp.debugMenuOpen) gp.toggleDebugMenu();
        if (gp.windPainter.isActive()) gp.windPainter.toggle();
        panel.refreshItems();
        panel.open = true;
        respawnObjects();
        gp.cameraWorldX = gp.player.worldX;
        gp.cameraWorldY = gp.player.worldY;
        gp.cameraLocked = true;
        releaseInput();
        active = true;
        say("Editing " + file.getName());
    }

    public void close() {
        if (!active) return;
        endStroke();
        active = false;
        setGhost("");
        panel.ui.clear();
        gp.unlockCamera();
        releaseInput();
        refreshMinimap();
        if (isDirty()) gp.ui.addMessage("Map edits not saved yet: Ctrl+E, then Ctrl+S", GOLD, 300);
    }

    /** Drop held keys and clicks so nothing leaks between the editor and the player. */
    private void releaseInput() {
        gp.keyH.upPressed = gp.keyH.downPressed = gp.keyH.leftPressed = gp.keyH.rightPressed = false;
        gp.actions.clearAllPending();
        gp.mouseH.leftClicked = gp.mouseH.rightClicked = gp.mouseH.middleClicked = false;
        wasLeft = wasRight = usingPanel = false;
    }

    // ── Session ──────────────────────────────────────────────────────────────

    /** False once the map was reloaded or changed: our undo history no longer matches the world. */
    private boolean sessionIsCurrent() {
        return file != null && !gp.tileM.mapLayers.isEmpty() && gp.tileM.mapLayers.get(0) == loadedLayers;
    }

    private void beginSession() throws IOException {
        endSession();
        String path = gp.mapManager.mapRegistry.get(gp.mapManager.currentMapId);
        File f = path == null ? null : new File(ResourceCache.getDevSourceDir(), path);
        if (f == null || !f.isFile()) throw new IOException("no .tmx file for this map");
        if (gp.tileM.mapLayers.isEmpty()) throw new IOException("this map has no tile layers");

        String text = TmxPatcher.read(f);
        if (TmxPatcher.isInfinite(text)) {
            throw new IOException("infinite maps are not supported; turn that off in Tiled");
        }
        for (String block : TmxPatcher.interactiveObjects(text)) {
            Element el = TmxPatcher.parse(block);
            String type = el.getAttribute("class").isEmpty() ? el.getAttribute("type") : el.getAttribute("class");
            if (!MANAGED.contains(type)) continue;
            String value = property(el, "Breakable".equals(type) ? "kind" : "variant");
            if (value.isEmpty() && !"IT_Grass".equals(type)) value = "default";
            objects.add(new Placed(block, type, value));
        }
        savedObjects.addAll(objects);
        for (String block : TmxPatcher.objectsIn(text, isWallLayer())) walls.add(new Wall(block));
        savedWalls.addAll(walls);
        rebuildWalls(); // the same shapes the map load made, but now we know which object made which
        file = f;
        tmxPath = path;
        loadedLayers = gp.tileM.mapLayers.get(0);
        chosenLayer = -1;
        panel.onMapChanged();
    }

    /** Object layers this map reads its collision from. */
    private Predicate<String> isWallLayer() { return gp.tileM.collisionObjectLayers::contains; }

    private void endSession() {
        file = null;
        loadedLayers = null;
        objects.clear();
        savedObjects.clear();
        walls.clear();
        savedWalls.clear();
        savedCells.clear();
        undo.clear();
        redo.clear();
        stroke = null;
        action = null;
        grabbed = null;
        fillKey = "";
        minimapStale = false;
    }

    private static String property(Element obj, String name) {
        NodeList props = obj.getElementsByTagName("property");
        for (int i = 0; i < props.getLength(); i++) {
            Element p = (Element) props.item(i);
            if (name.equals(p.getAttribute("name"))) return p.getAttribute("value");
        }
        return "";
    }

    public boolean isDirty() {
        return sessionIsCurrent()
            && (!savedCells.isEmpty() || !objects.equals(savedObjects) || !walls.equals(savedWalls));
    }

    /** True (and tells the user why) if leaving or reloading the map now would lose unsaved edits. */
    public boolean blockIfUnsaved() {
        if (!isDirty()) return false;
        long now = System.currentTimeMillis();
        if (now - lastBlockMessage > 3000) { // doors ask again every frame
            lastBlockMessage = now;
            gp.ui.addMessage("Unsaved map edits. Press Ctrl+E, then Ctrl+S to save or Ctrl+R to discard", GOLD, 240);
        }
        return true;
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    public boolean save() {
        endStroke();
        if (!isDirty()) {
            say("Nothing to save");
            return true;
        }
        try {
            List<TmxPatcher.TileEdit> tiles = new ArrayList<>();
            for (long key : savedCells.keySet()) {
                int l = (int) (key >> 40), col = (int) (key >> 20) & 0xFFFFF, row = (int) key & 0xFFFFF;
                tiles.add(new TmxPatcher.TileEdit(gp.tileM.layerIds.get(l), col, row, gp.tileM.getRawGid(l, col, row)));
            }
            List<Integer> removed = new ArrayList<>();
            for (Placed p : savedObjects) if (!objects.contains(p)) removed.add(TmxPatcher.idOf(p.block));
            List<Placed> added = new ArrayList<>(objects);
            added.removeIf(savedObjects::contains);
            List<Integer> removedWalls = new ArrayList<>();
            for (Wall w : savedWalls) if (!walls.contains(w)) removedWalls.add(TmxPatcher.idOf(w.block));
            List<Wall> addedWalls = new ArrayList<>(walls);
            addedWalls.removeIf(savedWalls::contains);

            // Patch what is on disk now, not what we loaded, so edits saved from Tiled survive.
            TmxPatcher.Result result = TmxPatcher.apply(TmxPatcher.read(file), tiles, removed,
                added.stream().map(p -> p.block).toList());
            TmxPatcher.Result walled = TmxPatcher.applyObjects(result.text(), isWallLayer(),
                gp.tileM.collisionObjectLayers.iterator().next(), removedWalls,
                addedWalls.stream().map(w -> w.block).toList());
            TmxPatcher.write(file, walled.text());

            for (int i = 0; i < added.size(); i++) added.get(i).block = result.addedBlocks().get(i);
            for (int i = 0; i < addedWalls.size(); i++) addedWalls.get(i).block = walled.addedBlocks().get(i);
            savedObjects.clear();
            savedObjects.addAll(objects);
            savedWalls.clear();
            savedWalls.addAll(walls);
            savedCells.clear();
            ResourceCache.invalidateXml(tmxPath); // so re-entering the map reads the new file
            say("Saved " + file.getName());
            System.out.println("[MapEditor] saved " + file + ": " + tiles.size() + " tiles, objects +" + added.size()
                + " -" + removed.size() + ", walls +" + addedWalls.size() + " -" + removedWalls.size());
            return true;
        } catch (IOException | RuntimeException e) {
            say("NOT SAVED: " + e.getMessage());
            System.out.println("[MapEditor] save failed for " + file);
            e.printStackTrace(System.out);
            return false;
        }
    }

    // ── Editing primitives ───────────────────────────────────────────────────

    private static long cellKey(int l, int col, int row) { return ((long) l << 40) | ((long) col << 20) | row; }

    private void setCell(int l, int col, int row, long raw) {
        long key = cellKey(l, col, row);
        savedCells.putIfAbsent(key, gp.tileM.getRawGid(l, col, row));
        if (savedCells.get(key) == raw) savedCells.remove(key); // back to what the file says
        gp.tileM.setRawGid(l, col, row, raw);
        minimapStale = true;
        tileEdits++;
    }

    /** Make the live map block exactly where our walls are. */
    private void rebuildWalls() {
        List<Wall> list = new ArrayList<>(walls);
        List<List<Shape>> shapes = gp.tileM.rebuildCollision(list.stream().map(w -> w.element).toList());
        for (int i = 0; i < list.size(); i++) list.get(i).shapes = shapes.get(i);
    }

    /** Create the live instance of {@code p}. False if the object array is full. */
    private boolean spawn(Placed p) {
        p.live = null;
        for (int i = 0; i < gp.iTile.length; i++) {
            if (gp.iTile[i] != null) continue;
            p.live = build(p.block);
            gp.iTile[i] = p.live;
            return p.live != null;
        }
        return false;
    }

    private interactiveTile build(String block) {
        try {
            return gp.mapObjectLoader.buildInteractiveTile(TmxPatcher.parse(block));
        } catch (IOException e) {
            System.out.println("[MapEditor] bad object: " + e.getMessage());
            return null;
        }
    }

    private void despawn(Placed p) {
        if (p.live == null) return;
        for (int i = 0; i < gp.iTile.length; i++) if (gp.iTile[i] == p.live) gp.iTile[i] = null;
        p.live = null;
    }

    /** Make the world show exactly our object list, whatever was cut or broken while playing. */
    private void respawnObjects() {
        for (int i = 0; i < gp.iTile.length; i++) {
            interactiveTile t = gp.iTile[i];
            if (t != null && MANAGED.contains(t.getClass().getSimpleName())) gp.iTile[i] = null;
        }
        for (Placed p : objects) spawn(p);
    }

    private void apply(Edit e, boolean forward) {
        for (int i = 0; i < e.cells.size(); i++) {
            CellChange c = e.cells.get(forward ? i : e.cells.size() - 1 - i);
            setCell(c.layer(), c.col(), c.row(), forward ? c.after() : c.before());
        }
        for (Placed p : forward ? e.removed : e.added) {
            despawn(p);
            objects.remove(p);
        }
        for (Placed p : forward ? e.added : e.removed) {
            spawn(p);
            objects.add(p);
        }
        (forward ? e.wallsRemoved : e.wallsAdded).forEach(walls::remove);
        walls.addAll(forward ? e.wallsAdded : e.wallsRemoved);
        if (e.touchesWalls()) rebuildWalls();
        if (!e.cells.isEmpty()) gp.tileM.rebuildReflectiveTilePositions();
    }

    void undo() { step(undo, redo, false); }
    void redo() { step(redo, undo, true); }

    private void step(List<Edit> from, List<Edit> to, boolean forward) {
        endStroke();
        if (from.isEmpty()) {
            say("Nothing to " + (forward ? "redo" : "undo"));
            return;
        }
        Edit e = from.remove(from.size() - 1);
        apply(e, forward);
        to.add(e);
        say(forward ? "Redone" : "Undone");
    }

    private void endStroke() {
        if (stroke == null) return;
        if (action == Action.WALL) finishWall();
        if (action == Action.MOVE) finishMove();
        Edit e = stroke;
        stroke = null;
        action = null;
        if (e.isEmpty()) return;
        undo.add(e);
        if (undo.size() > MAX_UNDO) undo.remove(0);
        redo.clear();
        if (e.touchesWalls()) rebuildWalls();
        if (!e.cells.isEmpty()) gp.tileM.rebuildReflectiveTilePositions();
    }

    private void refreshMinimap() {
        if (!minimapStale || gp.minimap == null) return;
        gp.minimap.mapChanged();
        minimapStale = false;
    }

    // ── Per-tick input ───────────────────────────────────────────────────────

    public void update() {
        if (!active) return;
        if (statusTimer > 0) statusTimer--;
        if (!sessionIsCurrent()) { // reloaded underneath us (Ctrl+R)
            try {
                beginSession();
                respawnObjects();
            } catch (IOException | RuntimeException e) {
                endSession();
                close();
                gp.ui.addMessage("Map editor: " + e.getMessage(), RED, 240);
                return;
            }
        }
        panCamera();

        main.MouseHandler m = gp.mouseH;
        // The *Clicked flags latch, so a click shorter than one tick still counts.
        boolean left = m.leftPressed || m.leftClicked;
        boolean right = m.rightPressed || m.rightClicked;
        boolean middle = m.middleClicked;
        m.leftClicked = m.rightClicked = m.middleClicked = false;
        boolean newLeft = left && !wasLeft, newRight = right && !wasRight;
        boolean overMenu = panel.ui.covers(m.gameX, m.gameY);
        int wx = worldX(m.gameX), wy = worldY(m.gameY);

        if (usingPanel) {
            panel.drag(m.gameX, m.gameY);
        } else if (stroke == null && overMenu && (newLeft || newRight)) {
            usingPanel = true;
            if (newLeft) panel.press(m.gameX, m.gameY); else panel.pressRight(m.gameX, m.gameY);
        } else if (stroke == null && (newLeft || newRight)) {
            beginStroke(wx, wy, newLeft);
        } else if (stroke == null && middle && !overMenu) {
            pick(wx, wy);
        }
        if (usingPanel && !left && !right) {
            usingPanel = false;
            panel.release();
        }

        if (stroke != null) {
            // Dragging on under the menu paints nothing there, but walls and moved things may pass it.
            if (!overMenu || action == Action.WALL || action == Action.MOVE) dragTo(wx, wy);
            if (strokeWithLeft ? !left : !right) endStroke();
        }
        wasLeft = left;
        wasRight = right;
        updateGhost(wx, wy, overMenu);
    }

    private void panCamera() {
        if (isDown(Input.Keys.CONTROL_LEFT) || isDown(Input.Keys.CONTROL_RIGHT)) return; // Ctrl+S is not "down"
        int dx = held(Input.Keys.D, Input.Keys.RIGHT) - held(Input.Keys.A, Input.Keys.LEFT);
        int dy = held(Input.Keys.S, Input.Keys.DOWN) - held(Input.Keys.W, Input.Keys.UP);
        gp.cameraWorldX = clamp(gp.cameraWorldX + dx * PAN_SPEED, 0, gp.tileM.currentMapCols * gp.tileSize);
        gp.cameraWorldY = clamp(gp.cameraWorldY + dy * PAN_SPEED, 0, gp.tileM.currentMapRows * gp.tileSize);
    }

    /** What pressing a mouse button on the map does with the current tool; null = no drag action. */
    private Action actionFor(boolean left) {
        if (!left) {
            return switch (tool) {
                case BRUSH, BUCKET -> Action.SWEEP_TILES;
                case WALL -> Action.SWEEP_WALLS;
                case FLOWER, TREE, CRATE, HAND -> Action.SWEEP_THINGS;
                case BROOM, DROPPER -> null;
            };
        }
        return switch (tool) {
            case BRUSH -> Action.PAINT;
            case BUCKET -> Action.FILL;
            case FLOWER, TREE, CRATE -> Action.PLACE;
            case WALL -> Action.WALL;
            case HAND -> Action.MOVE;
            case BROOM -> new Action[]{ Action.SWEEP_THINGS, Action.SWEEP_TILES, Action.SWEEP_WALLS }[broomTarget];
            case DROPPER -> null;
        };
    }

    private void beginStroke(int wx, int wy, boolean left) {
        if (left && tool == Tool.DROPPER) {
            pick(wx, wy);
            return;
        }
        Action next = actionFor(left);
        if (next == null) return;
        if ((next == Action.PAINT || next == Action.FILL) && !panel.hasTiles()) {
            say("Choose a tile in the menu first");
            return;
        }
        strokeLayer = layer();
        if (next == Action.SWEEP_TILES && chosenLayer < 0) {
            strokeLayer = topLayerAt(wx, wy); // rub out what is visible, and only that layer
            if (strokeLayer < 0) return;
        }
        if (next == Action.MOVE) {
            grabbed = thingAt(wx, wy, MANAGED);
            if (grabbed == null) {
                say("Nothing to grab here");
                return;
            }
            grabDx = grabbed.live.worldX - wx;
            grabDy = grabbed.live.worldY - wy;
            despawn(grabbed); // the ghost stands in for it until it is dropped
        }
        stroke = new Edit();
        action = next;
        strokeTool = tool;
        strokeWithLeft = left;
        strokeCells.clear();
        strokeCol = cell(wx - layerShiftX(strokeLayer));
        strokeRow = cell(wy - layerShiftY(strokeLayer));
        startX = lastWorldX = wx;
        startY = lastWorldY = wy;
        lastFreeX = lastFreeY = -1_000_000; // far away, so the first free placement always lands

        if (next == Action.FILL) {
            long[][] stamp = panel.stamp();
            for (int[] c : fillArea(strokeCol, strokeRow)) paintStamp(stamp, c[0], c[1]);
        }
        int top = topLayerAt(wx, wy);
        if (next == Action.PAINT && top > strokeLayer) {
            say("\"" + gp.tileM.layerNames.get(top) + "\" may hide this");
        }
    }

    /** Act along the mouse path since last tick, so fast drags leave no gaps. */
    private void dragTo(int wx, int wy) {
        double distance = Math.hypot(wx - lastWorldX, wy - lastWorldY);
        int steps = Math.max(1, (int) Math.ceil(distance / (gp.tileSize / 2.0)));
        for (int i = 1; i <= steps; i++) {
            int x = lastWorldX + (wx - lastWorldX) * i / steps, y = lastWorldY + (wy - lastWorldY) * i / steps;
            switch (action) {
                case PAINT, SWEEP_TILES -> dabTiles(x, y);
                case PLACE -> placeObjects(x, y);
                case SWEEP_THINGS -> sweepThings(x, y);
                case SWEEP_WALLS -> sweepWall(x, y);
                case FILL, WALL, MOVE -> { } // decided by where the drag starts and ends
            }
        }
        lastWorldX = wx;
        lastWorldY = wy;
    }

    private boolean inMap(int col, int row) {
        return col >= 0 && row >= 0 && col < gp.tileM.currentMapCols && row < gp.tileM.currentMapRows;
    }

    private int cell(int world) { return Math.floorDiv(world, gp.tileSize); }

    private int size() { return sizes.getOrDefault(tool, 1); }

    /** Cells under the round brush centred on this world point. */
    private List<int[]> brushCells(int wx, int wy) {
        int col = cell(wx), row = cell(wy), r = size() - 1;
        double reach = r + 0.5;
        List<int[]> out = new ArrayList<>();
        for (int dr = -r; dr <= r; dr++) {
            for (int dc = -r; dc <= r; dc++) {
                if (dc * dc + dr * dr > reach * reach || !inMap(col + dc, row + dr)) continue;
                out.add(new int[]{ col + dc, row + dr });
            }
        }
        return out;
    }

    // ── Tiles ────────────────────────────────────────────────────────────────

    // Tiled layers can be shifted by a pixel offset; tiles are edited in the layer's own grid.
    private int layerShiftX(int l) { return Math.round(gp.tileM.layerOffsetX.get(l)); }
    private int layerShiftY(int l) { return Math.round(gp.tileM.layerOffsetY.get(l)); }

    /** The layer tiles are painted on. */
    private int layer() { return chosenLayer >= 0 ? chosenLayer : autoLayer; }

    /** Topmost layer with a tile at this world point, or -1. */
    private int topLayerAt(int wx, int wy) {
        for (int l = gp.tileM.mapLayers.size() - 1; l >= 0; l--) {
            int col = cell(wx - layerShiftX(l)), row = cell(wy - layerShiftY(l));
            if (inMap(col, row) && gp.tileM.mapLayers.get(l)[col][row] != 0) return l;
        }
        return -1;
    }

    /**
     * Work out where the newly chosen tiles belong: the layer where the map already uses these tiles
     * most, else the one that uses their tileset most, else one for decoration. Saves hunting through
     * dozens of layers.
     */
    void onStampChanged() {
        fillKey = "";
        if (gp.tileM.mapLayers.isEmpty()) return;
        Set<Integer> gids = new HashSet<>();
        for (long[] column : panel.stamp()) for (long gid : column) if (gid != 0) gids.add((int) gid);
        autoLayer = busiestLayer(gids::contains);
        TileManager.Tileset ts = panel.tileset();
        if (autoLayer < 0 && ts != null) {
            autoLayer = busiestLayer(gid -> gid >= ts.firstGID() && gid < ts.firstGID() + ts.tileCount());
        }
        if (autoLayer < 0) autoLayer = decorationLayer(ts == null ? "" : ts.name());
    }

    /**
     * Home for tiles this map does not use yet: a layer named like their tileset, else the first one
     * for details. Never the ground itself if it can be helped, as see-through tiles cut holes in it.
     */
    private int decorationLayer(String tilesetName) {
        int ground = Math.max(0, busiestLayer(gid -> true)), n = gp.tileM.layerNames.size();
        String stem = tilesetName.toLowerCase().replaceFirst("s$", "");
        List<String> wanted = new ArrayList<>(List.of("detail", "object", "nature"));
        if (stem.length() > 2) wanted.add(0, stem);
        for (String word : wanted) {
            for (int l = ground + 1; l < n; l++) if (gp.tileM.layerNames.get(l).toLowerCase().contains(word)) return l;
        }
        return Math.min(ground + 1, n - 1);
    }

    /** The layer holding the most of these tiles, or -1 if none has any. */
    private int busiestLayer(IntPredicate wanted) {
        int best = -1, bestCount = 0;
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            int count = 0;
            for (int[] column : gp.tileM.mapLayers.get(l)) {
                for (int gid : column) if (gid != 0 && wanted.test(gid)) count++;
            }
            if (count > bestCount) {
                best = l;
                bestCount = count;
            }
        }
        return best;
    }

    private void dabTiles(int wx, int wy) {
        wx -= layerShiftX(strokeLayer);
        wy -= layerShiftY(strokeLayer);
        if (action == Action.SWEEP_TILES) {
            for (int[] c : brushCells(wx, wy)) paintCell(c[0], c[1], 0);
            return;
        }
        long[][] stamp = panel.stamp();
        int w = stamp.length, h = stamp[0].length;
        if (size() > 1) {
            for (int[] c : brushCells(wx, wy)) paintStamp(stamp, c[0], c[1]);
            return;
        }
        // Step in whole stamps from where the drag began, so dragging repeats the pattern seamlessly.
        int col = strokeCol + Math.floorDiv(cell(wx) - strokeCol, w) * w;
        int row = strokeRow + Math.floorDiv(cell(wy) - strokeRow, h) * h;
        for (int c = 0; c < w; c++) {
            for (int r = 0; r < h; r++) if (stamp[c][r] != 0) paintCell(col + c, row + r, stamp[c][r]);
        }
    }

    /** Paint one cell of the stamp repeated endlessly from where the stroke began. */
    private void paintStamp(long[][] stamp, int col, int row) {
        long gid = stamp[Math.floorMod(col - strokeCol, stamp.length)][Math.floorMod(row - strokeRow, stamp[0].length)];
        if (gid != 0) paintCell(col, row, gid);
    }

    private void paintCell(int col, int row, long raw) {
        if (!inMap(col, row)) return;
        long before = gp.tileM.getRawGid(strokeLayer, col, row);
        if (before == raw) return;
        setCell(strokeLayer, col, row, raw);
        stroke.cells.add(new CellChange(strokeLayer, col, row, before, raw));
    }

    /** Every cell connected to this one that holds the same tile on the current layer. */
    private List<int[]> fillArea(int col, int row) {
        String key = layer() + "," + col + "," + row + "," + tileEdits;
        if (key.equals(fillKey)) return fillArea;
        fillKey = key;
        fillArea = new ArrayList<>();
        if (!inMap(col, row)) return fillArea;
        int[][] tiles = gp.tileM.mapLayers.get(layer());
        int wanted = tiles[col][row];
        boolean[][] seen = new boolean[gp.tileM.currentMapCols][gp.tileM.currentMapRows];
        seen[col][row] = true;
        fillArea.add(new int[]{ col, row });
        for (int i = 0; i < fillArea.size(); i++) {
            int c = fillArea.get(i)[0], r = fillArea.get(i)[1];
            int[][] around = { {c + 1, r}, {c - 1, r}, {c, r + 1}, {c, r - 1} };
            for (int[] n : around) {
                if (!inMap(n[0], n[1]) || seen[n[0]][n[1]] || tiles[n[0]][n[1]] != wanted) continue;
                seen[n[0]][n[1]] = true;
                fillArea.add(n);
            }
        }
        return fillArea;
    }

    // ── Objects ──────────────────────────────────────────────────────────────

    private boolean free() { return !snap || shiftDown(); }

    private void placeObjects(int wx, int wy) {
        EditorPanel.Item item = panel.item(strokeTool);
        int ts = gp.tileSize;
        if (size() == 1 && free()) {
            if (Math.hypot(wx - lastFreeX, wy - lastFreeY) < ts * 0.6) return;
            lastFreeX = wx;
            lastFreeY = wy;
            if (inMap(cell(wx), cell(wy))) add(item, wx - ts / 2, wy - ts / 2, true);
            return;
        }
        for (int[] c : brushCells(wx, wy)) {
            // Each cell gets one roll of the dice per stroke, so holding still does not fill it in.
            if (!strokeCells.add(cellKey(0, c[0], c[1])) || occupied(item.type(), c[0], c[1])) continue;
            int x = c[0] * ts, y = c[1] * ts;
            if (size() == 1) {
                add(item, x, y, false);
            } else if (random.nextInt(100) < AMOUNTS[amounts.get(strokeTool)]) {
                int jitter = item.scatter() || free() ? ts / 3 : 0;
                add(item, x + random.nextInt(jitter * 2 + 1) - jitter, y + random.nextInt(jitter * 2 + 1) - jitter, jitter > 0);
            }
        }
    }

    /** Whether an object of this type already stands in the cell. */
    private boolean occupied(String type, int col, int row) {
        int half = gp.tileSize / 2;
        for (Placed p : objects) {
            if (p.live != null && p.type.equals(type)
                && cell(p.live.worldX + half) == col && cell(p.live.worldY + half) == row) return true;
        }
        return false;
    }

    private void add(EditorPanel.Item item, int worldX, int worldY, boolean free) {
        Placed p = new Placed(blockFor(item, Math.max(0, worldX), Math.max(0, worldY), free), item.type(), item.value());
        if (!spawn(p)) {
            say("This map is full (" + gp.iTile.length + " things)");
            return;
        }
        objects.add(p);
        stroke.added.add(p);
    }

    /**
     * The object whose picture is under this point. Where several overlap, the smallest wins, so
     * grass in front of a tree can still be reached; between equals, the one nearest the viewer.
     */
    private Placed thingAt(int wx, int wy, Set<String> types) {
        Placed best = null;
        long bestArea = 0;
        for (Placed p : objects) {
            if (p.live == null || !types.contains(p.type)) continue;
            Rect r = p.live.artBounds();
            if (!r.contains(wx, wy)) continue;
            long area = (long) r.width * r.height;
            if (best == null || area < bestArea || area == bestArea && p.live.worldY > best.live.worldY) {
                best = p;
                bestArea = area;
            }
        }
        return best;
    }

    private void sweepThings(int wx, int wy) {
        Set<String> types = strokeTool.types();
        if (size() == 1) {
            Placed p = thingAt(wx, wy, types);
            if (p != null) remove(p);
            return;
        }
        double reach = (size() - 0.5) * gp.tileSize, half = gp.tileSize / 2.0;
        for (Placed p : new ArrayList<>(objects)) {
            if (p.live == null || !types.contains(p.type)) continue;
            if (Math.hypot(p.live.worldX + half - wx, p.live.worldY + half - wy) <= reach) remove(p);
        }
    }

    private void remove(Placed p) {
        despawn(p);
        objects.remove(p);
        stroke.removed.add(p);
    }

    /** The {@code <object>} element Tiled itself would write for this item. */
    private String blockFor(EditorPanel.Item item, int worldX, int worldY, boolean free) {
        StringBuilder b = new StringBuilder("<object id=\"0\" name=\"").append(escape(item.label()))
            .append("\" type=\"").append(item.type())
            .append("\" x=\"").append(toMap(worldX))
            .append("\" y=\"").append(toMap(worldY)).append("\">\n");
        boolean flag = free && !"Breakable".equals(item.type()); // crates always use their exact position
        if (flag || item.prop() != null) {
            b.append("   <properties>\n");
            if (flag) b.append("    <property name=\"freePlace\" type=\"bool\" value=\"true\"/>\n");
            if (item.prop() != null) {
                b.append("    <property name=\"").append(item.prop())
                    .append("\" value=\"").append(escape(item.value())).append("\"/>\n");
            }
            b.append("   </properties>\n");
        }
        return b.append("   <point/>\n  </object>").toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ── Moving ───────────────────────────────────────────────────────────────

    /** The element of {@link #grabbed}, as it would be if dropped at this point. */
    private String movedBlock(int wx, int wy) {
        int x = wx + grabDx, y = wy + grabDy, ts = gp.tileSize;
        // Crates and scattered plants already sit off the grid; snapping those would shift them.
        boolean crate = "Breakable".equals(grabbed.type);
        boolean exact = free() || crate || grabbed.block.contains("\"freePlace\"");
        if (!exact) {
            x = Math.round(x / (float) ts) * ts;
            y = Math.round(y / (float) ts) * ts;
        }
        x = clamp(x, 0, (gp.tileM.currentMapCols - 1) * ts);
        y = clamp(y, 0, (gp.tileM.currentMapRows - 1) * ts);
        return TmxPatcher.moved(grabbed.block, toMap(x), toMap(y), exact && !crate);
    }

    private void finishMove() {
        boolean dragged = Math.hypot(lastWorldX - startX, lastWorldY - startY) >= 2;
        Placed old = grabbed, moved = dragged ? new Placed(movedBlock(lastWorldX, lastWorldY), old.type, old.value) : null;
        grabbed = null;
        if (moved == null || !spawn(moved)) {
            spawn(old); // put it back where it was
            return;
        }
        objects.remove(old);
        objects.add(moved);
        stroke.removed.add(old);
        stroke.added.add(moved);
    }

    // ── Walls ────────────────────────────────────────────────────────────────

    private double mapScale() { return (double) gp.tileSize / gp.tileM.getMapTileSize(); }
    private long toMap(int world) { return Math.round(world / mapScale()); }

    /** World rectangle between the two corners of a wall drag, grown outwards to the snap grid. */
    private Rect wallRect(int x0, int y0, int x1, int y1) {
        int step = shiftDown() || wallSnap == 2 ? Math.max(1, (int) mapScale()) : gp.tileSize >> wallSnap;
        int maxX = gp.tileM.currentMapCols * gp.tileSize, maxY = gp.tileM.currentMapRows * gp.tileSize;
        int left   = clamp(Math.floorDiv(Math.min(x0, x1), step) * step, 0, maxX);
        int top    = clamp(Math.floorDiv(Math.min(y0, y1), step) * step, 0, maxY);
        int right  = clamp((Math.floorDiv(Math.max(x0, x1), step) + 1) * step, 0, maxX);
        int bottom = clamp((Math.floorDiv(Math.max(y0, y1), step) + 1) * step, 0, maxY);
        return new Rect(left, top, right - left, bottom - top);
    }

    private void finishWall() {
        Rect r = wallRect(startX, startY, lastWorldX, lastWorldY);
        if (r.width < 8 || r.height < 8) {
            say("Too small: drag a bigger box");
            return;
        }
        String block = "<object id=\"0\" name=\"wall\" x=\"" + toMap(r.x - gp.tileM.getMapOffsetPixelsX())
            + "\" y=\"" + toMap(r.y - gp.tileM.getMapOffsetPixelsY())
            + "\" width=\"" + toMap(r.width) + "\" height=\"" + toMap(r.height) + "\"/>";
        try {
            Wall w = new Wall(block);
            walls.add(w);
            stroke.wallsAdded.add(w);
        } catch (IOException e) {
            say("Could not add the wall: " + e.getMessage());
        }
    }

    /** The wall under this point; the smallest one where several overlap. */
    private Wall wallAt(int wx, int wy) {
        Wall best = null;
        double bestArea = 0;
        for (Wall w : walls) {
            for (Shape s : w.shapes) {
                if (!s.intersects(wx - 5, wy - 5, 10, 10)) continue; // a little slack for thin lines
                double[] b = s.getBounds2D();
                if (best != null && b[2] * b[3] >= bestArea) continue;
                best = w;
                bestArea = b[2] * b[3];
            }
        }
        return best;
    }

    private void sweepWall(int wx, int wy) {
        Wall w = wallAt(wx, wy);
        if (w == null) return;
        walls.remove(w);
        stroke.wallsRemoved.add(w);
    }

    // ── Tools ────────────────────────────────────────────────────────────────

    /** Dropper: take whatever is under the mouse, and the tool that places it. */
    private void pick(int wx, int wy) {
        Placed p = thingAt(wx, wy, MANAGED);
        Tool owner = p == null ? null : panel.selectItem(p.type, p.value);
        if (owner != null) {
            setTool(owner);
            say("Copied " + panel.item(owner).label());
            return;
        }
        int l = topLayerAt(wx, wy);
        if (l < 0) {
            say("Nothing to copy here");
            return;
        }
        setTool(Tool.BRUSH);
        panel.selectTile(gp.tileM.mapLayers.get(l)[cell(wx - layerShiftX(l))][cell(wy - layerShiftY(l))]);
        chosenLayer = -1;
        autoLayer = l; // more of the same goes where this one came from
        say("Copied a tile from \"" + gp.tileM.layerNames.get(l) + "\"");
    }

    void setTool(Tool next) {
        endStroke();
        if (next == tool) return;
        tool = next;
        panel.onToolChanged();
    }

    /** The current tool's settings, for the menu. */
    List<Setting> settings() {
        List<Setting> out = new ArrayList<>();
        if (tool == Tool.BROOM) {
            out.add(new Setting("Clean", BROOM_TARGETS[broomTarget], d -> broomTarget = Math.floorMod(broomTarget + d, 3)));
        }
        if (hasSize()) out.add(new Setting("Size", String.valueOf(size()), this::changeSize));
        if (tool.placesObjects() && size() > 1) { // a single tile always gets its one object
            int i = amounts.get(tool);
            out.add(new Setting("Fill", AMOUNTS[i] + "%", d -> amounts.put(tool, clamp(i + d, 0, AMOUNTS.length - 1))));
        }
        if (tool.placesObjects() || tool == Tool.HAND) {
            out.add(new Setting("Snap", snap ? "Grid" : "Free", d -> snap = !snap));
        }
        if (tool == Tool.WALL) {
            out.add(new Setting("Snap", WALL_SNAPS[wallSnap], d -> wallSnap = Math.floorMod(wallSnap + d, 3)));
        }
        if (tool.paintsTiles()) {
            int n = gp.tileM.layerNames.size();
            out.add(new Setting("Layer", chosenLayer < 0 ? "Auto" : gp.tileM.layerNames.get(chosenLayer), d -> {
                chosenLayer = Math.floorMod(chosenLayer + 1 + d, n + 1) - 1;
                fillKey = "";
            }));
        }
        return out;
    }

    private boolean hasSize() {
        return tool == Tool.BRUSH || tool.placesObjects() || tool == Tool.BROOM && broomTarget != 2;
    }

    private void changeSize(int dir) { sizes.put(tool, clamp(size() + dir, 1, MAX_SIZE)); }

    /** Where the tool's work goes, when that is not obvious from looking. */
    String targetText() { return tool.paintsTiles() ? "On: " + gp.tileM.layerNames.get(layer()) : null; }

    String status() { return statusTimer > 0 ? status : null; }

    // ── Keys and wheel ───────────────────────────────────────────────────────

    public void handleKey(int code, boolean ctrl) {
        if (ctrl) {
            switch (code) {
                case Input.Keys.E -> close();
                case Input.Keys.S -> save();
                case Input.Keys.Z -> { if (shiftDown()) redo(); else undo(); }
                case Input.Keys.Y -> redo();
                case Input.Keys.R -> {
                    endSession(); // forget the edits, so the reload is not blocked
                    gp.reloadCurrentMapDebug();
                    say("Reloaded, unsaved edits discarded");
                }
                default -> { }
            }
            return;
        }
        if (code >= Input.Keys.NUM_1 && code <= Input.Keys.NUM_9) {
            setTool(Tool.values()[code - Input.Keys.NUM_1]);
            return;
        }
        switch (code) {
            case Input.Keys.ESCAPE -> close();
            case Input.Keys.TAB -> panel.open = !panel.open;
            case Input.Keys.L -> fullBright = !fullBright;
            case Input.Keys.G -> showGrid = !showGrid;
            default -> { }
        }
    }

    /** Mouse wheel; dir is +1 when rolled towards the user. */
    public void scroll(int dir) {
        if (panel.ui.covers(gp.mouseH.gameX, gp.mouseH.gameY)) {
            panel.wheel(gp.mouseH.gameX, gp.mouseH.gameY, dir, shiftDown());
        } else if (hasSize()) {
            changeSize(-dir);
        }
    }

    private static boolean isDown(int key) { return Gdx.input != null && Gdx.input.isKeyPressed(key); }
    private static int held(int key, int alt) { return isDown(key) || isDown(alt) ? 1 : 0; }
    private static boolean shiftDown() { return isDown(Input.Keys.SHIFT_LEFT) || isDown(Input.Keys.SHIFT_RIGHT); }
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private void say(String msg) {
        status = msg;
        statusTimer = 180;
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    private int worldX(int screenX) { return screenX + gp.getCamWorldX() - gp.player.screenX; }
    private int worldY(int screenY) { return screenY + gp.getCamWorldY() - gp.player.screenY; }
    private int sx(int worldX) { return worldX - gp.getCamWorldX() + gp.player.screenX; }
    private int sy(int worldY) { return worldY - gp.getCamWorldY() + gp.player.screenY; }

    private void setGhost(String block) {
        if (block.equals(ghostBlock)) return;
        ghostBlock = block;
        ghost = block.isEmpty() ? null : build(block);
    }

    private void updateGhost(int wx, int wy, boolean overMenu) {
        int ts = gp.tileSize;
        if (action == Action.MOVE) {
            setGhost(movedBlock(wx, wy));
        } else if (!tool.placesObjects() || overMenu || size() > 1 || stroke != null && action != Action.PLACE) {
            setGhost("");
        } else if (free()) {
            setGhost(blockFor(panel.item(tool), wx - ts / 2, wy - ts / 2, true));
        } else {
            setGhost(blockFor(panel.item(tool), cell(wx) * ts, cell(wy) * ts, false));
        }
    }

    public void draw(GdxRenderer g2) {
        g2.setAlpha(1f);
        int mx = gp.mouseH.gameX, my = gp.mouseH.gameY;
        if (sessionIsCurrent()) {
            if (showGrid) drawGrid(g2);
            if (tool == Tool.WALL || tool == Tool.BROOM && broomTarget == 2) {
                for (Wall w : walls) drawWall(g2, w);
            }
            if (stroke != null || !panel.ui.covers(mx, my)) {
                drawCursor(g2, worldX(mx), worldY(my));
                // The tool itself, as if held by the pointer.
                Sprite icon = PixelUi.iconSprite(tool.icon);
                if (icon != null) g2.drawImage(icon, mx + 12, my - 40, 32, 32);
            }
        }
        panel.draw(g2);
    }

    private void drawGrid(GdxRenderer g2) {
        int ts = gp.tileSize;
        int left = Math.max(0, sx(0)), right = Math.min(gp.screenWidth, sx(gp.tileM.currentMapCols * ts));
        int top = Math.max(0, sy(0)), bottom = Math.min(gp.screenHeight, sy(gp.tileM.currentMapRows * ts));
        g2.setColor(GRID);
        for (int x = left + Math.floorMod(sx(0) - left, ts); x <= right; x += ts) g2.fillRect(x - 1, top, 2, bottom - top);
        for (int y = top + Math.floorMod(sy(0) - top, ts); y <= bottom; y += ts) g2.fillRect(left, y - 1, right - left, 2);
    }

    private void drawWall(GdxRenderer g2, Wall w) {
        g2.translate(sx(0), sy(0));
        g2.setColor(RED_FILL);
        for (Shape s : w.shapes) {
            Rect r = s.getBounds();
            if (sx(r.x) < gp.screenWidth && sy(r.y) < gp.screenHeight && sx(r.x + r.width) > 0 && sy(r.y + r.height) > 0) g2.fill(s);
        }
        g2.translate(-sx(0), -sy(0));
    }

    private void frame(GdxRenderer g2, Rect r, Color c) {
        EditorPanel.frame(g2, sx(r.x), sy(r.y), r.width, r.height, 2, c);
    }

    /** Preview of what a click here would do. */
    private void drawCursor(GdxRenderer g2, int wx, int wy) {
        if (ghost != null) {
            g2.setAlpha(action == Action.MOVE ? 0.85f : 0.6f);
            ghost.draw(g2);
            g2.setAlpha(1f);
        }
        Action now = action != null ? action : actionFor(true);
        int ts = gp.tileSize;
        if (now == null) { // dropper
            Placed p = thingAt(wx, wy, MANAGED);
            if (p != null) frame(g2, p.live.artBounds(), GOLD);
            else if (inMap(cell(wx), cell(wy))) frame(g2, new Rect(cell(wx) * ts, cell(wy) * ts, ts, ts), GOLD);
            return;
        }
        switch (now) {
            case MOVE -> {
                Placed p = action == null ? thingAt(wx, wy, MANAGED) : null;
                if (p != null) frame(g2, p.live.artBounds(), GOLD);
            }
            case WALL -> {
                Rect r = action == null ? wallRect(wx, wy, wx, wy) : wallRect(startX, startY, wx, wy);
                g2.setColor(RED_FILL);
                g2.fillRect(sx(r.x), sy(r.y), r.width, r.height);
                if (r.width > 4 && r.height > 4) frame(g2, r, RED);
            }
            case SWEEP_WALLS -> {
                Wall w = wallAt(wx, wy);
                if (w != null) drawWall(g2, w);
            }
            case SWEEP_THINGS -> {
                if (size() > 1) {
                    outline(g2, brushCells(wx, wy), 0, 0, RED, RED_FILL);
                } else {
                    Placed p = thingAt(wx, wy, (action == null ? tool : strokeTool).types());
                    if (p != null) frame(g2, p.live.artBounds(), RED);
                }
            }
            case PLACE -> {
                if (size() > 1) outline(g2, brushCells(wx, wy), 0, 0, GOLD, GOLD_FILL);
                else if (!free() && inMap(cell(wx), cell(wy))) {
                    frame(g2, new Rect(cell(wx) * ts, cell(wy) * ts, ts, ts), GOLD);
                }
            }
            case PAINT, FILL, SWEEP_TILES -> drawTileCursor(g2, wx, wy, now);
        }
    }

    private void drawTileCursor(GdxRenderer g2, int wx, int wy, Action now) {
        boolean erase = now == Action.SWEEP_TILES;
        int l = action != null ? strokeLayer : erase ? Math.max(0, topLayerAt(wx, wy)) : layer();
        int ox = layerShiftX(l), oy = layerShiftY(l), ts = gp.tileSize;
        int col = cell(wx - ox), row = cell(wy - oy);
        Color line = erase ? RED : GOLD, fill = erase ? RED_FILL : GOLD_FILL;
        if (now == Action.FILL) {
            outline(g2, fillArea(col, row), ox, oy, line, fill);
            return;
        }
        if (size() > 1) {
            outline(g2, brushCells(wx - ox, wy - oy), ox, oy, line, fill);
            return;
        }
        if (!inMap(col, row)) return;
        Rect r = new Rect(col * ts + ox, row * ts + oy, ts, ts);
        if (!erase) {
            long[][] stamp = panel.stamp();
            r.setSize(stamp.length * ts, stamp[0].length * ts);
            g2.setAlpha(0.75f);
            for (int c = 0; c < stamp.length; c++) {
                for (int i = 0; i < stamp[0].length; i++) {
                    tile.Tile t = gp.tileM.getTileByGID((int) stamp[c][i]);
                    if (t != null && t.image != null) g2.drawImage(t.image, sx(r.x) + c * ts, sy(r.y) + i * ts - t.drawOffsetY);
                }
            }
            g2.setAlpha(1f);
        }
        frame(g2, r, line);
    }

    /** Tint a group of cells and draw a blocky line around its edge. */
    private void outline(GdxRenderer g2, List<int[]> cells, int ox, int oy, Color line, Color fill) {
        Set<Long> inside = new HashSet<>();
        for (int[] c : cells) inside.add(cellKey(0, c[0], c[1] + 1)); // +1 keeps the row above 0 valid
        int ts = gp.tileSize, t = 4;
        for (int[] c : cells) {
            int x = sx(c[0] * ts + ox), y = sy(c[1] * ts + oy);
            if (x + ts < 0 || y + ts < 0 || x > gp.screenWidth || y > gp.screenHeight) continue;
            g2.setColor(fill);
            g2.fillRect(x, y, ts, ts);
            g2.setColor(line);
            if (!inside.contains(cellKey(0, c[0], c[1]))) g2.fillRect(x, y, ts, t);
            if (!inside.contains(cellKey(0, c[0], c[1] + 2))) g2.fillRect(x, y + ts - t, ts, t);
            if (c[0] == 0 || !inside.contains(cellKey(0, c[0] - 1, c[1] + 1))) g2.fillRect(x, y, t, ts);
            if (!inside.contains(cellKey(0, c[0] + 1, c[1] + 1))) g2.fillRect(x + ts - t, y, t, ts);
        }
    }
}
