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

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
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

    /** Interactive tiles this editor manages, besides those in Things.SECRETS. Spikes are left to Tiled. */
    static final Set<String> PLANTS_AND_PROPS = Set.of("IT_GrassPatch", "IT_Grass", "IT_Prop", "Breakable");

    private static final int PAN_SPEED = 12;
    private static final int SEE_RADIUS = 170; // world pixels
    private static final float[] ZOOMS = { 0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 4f };
    private static final int NORMAL_ZOOM = 2; // index into ZOOMS
    private static final int MAX_SIZE = 10;
    private static final int MAX_UNDO = 200;
    private static final int[] AMOUNTS = { 1, 2, 5, 10, 15, 25, 35, 50, 75, 100 }; // percent
    private static final String[] BROOM_TARGETS = { "Things", "Tiles", "Walls" };
    private static final String[] WALL_SNAPS = { "Tile", "Half tile", "Free" };

    private static final Color GOLD      = PixelUi.GOLD;
    private static final Color GOLD_FILL = new Color(255, 223, 122, 50);
    private static final Color RED       = PixelUi.RED;
    private static final Color RED_FILL  = new Color(238, 75, 75, 80);
    private static final Color WAY       = new Color(90, 220, 255);
    private static final Color WAY_FILL  = new Color(90, 220, 255, 60);
    private static final Color SPOT      = new Color(130, 235, 110);
    private static final Color SPOT_FILL = new Color(130, 235, 110, 60);
    /** One for each signal, so that one sees what belongs together. */
    private static final Color[] SIGNALS = { new Color(255, 223, 122), new Color(110, 220, 255), new Color(255, 130, 130), new Color(140, 240, 130),
        new Color(220, 150, 255), new Color(255, 175, 90), new Color(130, 160, 255), new Color(255, 150, 215), new Color(225, 235, 245) };
    private static final Color GRID      = new Color(255, 255, 255, 26);

    /** One row of the menu: a value with arrows. {@code step} gets -1 or 1. */
    record Setting(String label, String value, IntConsumer step) {}

    /** What the mouse button currently held down is doing. */
    private enum Action { PAINT, FILL, PLACE, BOX, WALL, MOVE, GROUND, UNGROUND, SWEEP_THINGS, SWEEP_TILES, SWEEP_WALLS, SELECT, MOVE_PART, GROW, CLIFF }

    /** An object in the map file, and its live instance. Compared by identity. */
    static final class Placed {
        String block;             // its <object> element; the id is reassigned when saved
        final String type, value, group;
        Entity live;              // null for exits and arrival spots, which are only an area
        Rect area;

        Placed(String block, String type, String value) {
            this.block = block;
            this.type = type;
            this.value = value;
            this.group = Things.groupOf(type);
        }

        boolean isEvent() { return "Events".equals(group); }

        /** Nothing to see in the game itself; the editor draws a box around it. */
        boolean isHidden() { return isEvent() || Things.isArea(type) || "Door".equals(type) && "hidden".equals(value); }

        /** A fight area is taken by its rim: there are things in it. */
        boolean isAt(int x, int y) {
            Rect r = bounds();
            int rim = 14;
            return r != null && r.contains(x, y) && (!Things.isArea(type) || x < r.x + rim || y < r.y + rim || x >= r.x + r.width - rim || y >= r.y + r.height - rim);
        }

        /** Where to click on it, or null if it could not be made. */
        Rect bounds() {
            if (WaterTool.ZONE.equals(type)) return null; // it comes and goes with the water
            if (isEvent()) return area;
            if (live == null) return null;
            if (!"Door".equals(type)) return live.artBounds();
            return new Rect(live.worldX + live.solidArea.x, live.worldY + live.solidArea.y, live.solidArea.width, live.solidArea.height);
        }
    }

    /** On the way to choose where an exit leads: where we came from, and the exit that is waiting for an answer. */
    private record Errand(String map, int exitId, int playerX, int playerY, int cameraX, int cameraY, int retryCol, int retryRow) {}

    /** A collision object in the map file, and the shapes it blocks. Compared by identity. */
    static final class Wall {
        String block;
        final Element element;
        List<Shape> shapes = List.of();

        Wall(String block) throws IOException {
            this.block = block;
            this.element = TmxPatcher.parse(block);
        }
    }

    private record CellChange(int layer, int col, int row, long before, long after) {}

    /** One of the map's own properties; a value of null means there is none. */
    private record MapChange(String name, String[] before, String[] after) {}

    /** Everything done between one mouse press and release; the unit of undo. */
    static final class Edit {
        final List<CellChange> cells = new ArrayList<>();
        final List<Placed> added = new ArrayList<>();
        final List<Placed> removed = new ArrayList<>();
        final List<Wall> wallsAdded = new ArrayList<>();
        final List<Wall> wallsRemoved = new ArrayList<>();
        final List<MapChange> map = new ArrayList<>();
        map.Cliffs cliffsBefore, cliffsAfter; // null if none changed

        boolean isEmpty() { return cliffsBefore == null && map.isEmpty() && cells.isEmpty() && added.isEmpty() && removed.isEmpty() && !touchesWalls(); }

        boolean touchesWalls() { return !wallsAdded.isEmpty() || !wallsRemoved.isEmpty(); }
    }

    private final GamePanel gp;
    private final EditorPanel panel;
    private final Things things;
    final Selection selection;
    final Stamps stamps;
    final LayerList layers;
    final Nature nature;
    final MapWindow mapWindow;
    final PathTool path;
    final WaterTool water;
    final CliffTool cliff;
    private final Trial trial;
    private final Random random = new Random();

    private boolean active = false;
    boolean fullBright = false;
    boolean showGrid = true;
    boolean seeThrough = false; // what stands before the mouse gets thin
    boolean helpOpen = false;
    private String status = "";
    private int statusTimer = 0;
    private long lastBlockMessage = 0;

    // ── Session: the state of one loaded map. Stale once that map is reloaded or left. ──
    private File file;
    private String tmxPath;
    private Object loadedLayers;                                      // identity of the tile data we edit
    final Set<Placed> objects = new LinkedHashSet<>();        // the map as edited
    private final Set<Placed> savedObjects = new LinkedHashSet<>();   // the map as last saved
    final Set<Wall> walls = new LinkedHashSet<>();
    private final Set<Wall> savedWalls = new LinkedHashSet<>();
    private final Map<String, String[]> mapNow = new java.util.TreeMap<>(), mapSaved = new java.util.TreeMap<>(); // its own properties: type, value
    private final Map<Long, Long> savedCells = new LinkedHashMap<>(); // edited cell -> gid in the file
    private final List<Edit> undo = new ArrayList<>();
    private final List<Edit> redo = new ArrayList<>();
    private boolean minimapStale = false;
    private boolean eventsStale = false; // exits or arrival spots differ from what the game has registered
    private List<Terrain.Ground> grounds = List.of();
    private Placed selected;             // its settings are in the menu
    private Errand errand;

    // ── Tool and its settings ──
    Tool tool = Tool.FLOWER;
    private final Map<Tool, Integer> sizes = new EnumMap<>(Tool.class); // brush size; 1 = a single tile
    private final Map<Tool, Integer> amounts = new EnumMap<>(Map.of(    // index into AMOUNTS
        Tool.BRUSH, 9, Tool.BUCKET, 9, Tool.FLOWER, 6, Tool.TREE, 1, Tool.CRATE, 3));
    private int zoom = NORMAL_ZOOM;   // index into ZOOMS
    private boolean snap = true;      // objects land on the tile grid
    private int wallSnap = 1;         // index into WALL_SNAPS
    private int group = 1;            // monsters placed with one click
    private String lastSignal, signalMap = ""; // what is placed next gets the same one
    private static final int ONE_PUZZLE = 20;  // tiles: further away than that a finished puzzle does not go on
    private StringBuilder typing;     // the words that are being written, for this question
    private String question = "", questionHint = "";
    private java.util.function.Consumer<String> answer;
    private int broomTarget = 0;      // index into BROOM_TARGETS
    private int chosenLayer = -1;     // -1 = use autoLayer
    private int autoLayer = 0;
    private int groundLayer = 0;      // the same for the path tool

    // ── Stroke in progress ──
    private Edit stroke;
    private Action action;
    private Tool strokeTool;
    private boolean strokeWithLeft;
    private int strokeLayer;
    private final Set<Long> strokeCells = new HashSet<>();
    private int strokeCol, strokeRow; // where it began; anchors repeating stamps
    private int startX, startY, lastWorldX, lastWorldY, lastFreeX, lastFreeY;
    private Placed grabbed;           // being moved
    private Entity grabbedLive;       // put back as it was if it is not dragged anywhere
    private int grabDx, grabDy;       // from the mouse to its position
    private boolean wasLeft, wasRight, usingPanel;

    private Entity ghost; // preview of the object about to be placed
    private String ghostBlock = "";

    // Area the bucket would fill, worked out once per cell the mouse enters.
    private List<int[]> fillArea = List.of();
    private String fillKey = "";
    private int tileEdits = 0; // part of fillKey: the area changes when the tiles do

    public MapEditor(GamePanel gp) {
        this.gp = gp;
        this.things = new Things(gp);
        this.selection = new Selection(gp, this);
        this.stamps = new Stamps(gp, this);
        this.layers = new LayerList(gp, this);
        this.nature = new Nature(gp, this);
        this.path = new PathTool(gp, this);
        this.water = new WaterTool(gp, this);
        this.cliff = new CliffTool(gp, this);
        this.mapWindow = new MapWindow(gp, this);
        this.trial = new Trial(gp, this);
        this.panel = new EditorPanel(gp, this);
        things.writeText = () -> ask("What does it say?", "Enter: done   Esc: cancel   |: new page", selected == null ? "" : Things.textOf(selected.block), text -> {
            if (selected != null) changeSelected(TmxPatcher.withProperty(selected.block, "text", null, text.isEmpty() ? null : text));
        });
    }

    public boolean isActive()     { return active; }
    /** Far out the lights are left off too: they would be slow, and the map is easier to read without. */
    public boolean isFullBright() { return active && (fullBright || ZOOMS[zoom] < 0.5f); }

    // ── Open / close ─────────────────────────────────────────────────────────

    public void open() {
        if (active || !gp.debugModeEnabled) return;
        if (trial.isRunning()) {
            trial.end();
            return;
        }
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
        layers.reset();
        stamps.forget();
        panel.refreshItems(grounds);
        panel.open = true;
        respawnObjects();
        gp.cameraWorldX = gp.player.worldX;
        gp.cameraWorldY = gp.player.worldY;
        gp.cameraLocked = true;
        releaseInput();
        active = true;
        say("Editing " + file.getName());
        if (!isDirty()) rescue = Rescue.of(file, cliffFile());
    }

    // ── After a crash ────────────────────────────────────────────────────────

    private Rescue rescue;                // found when the editor opened; it waits for an answer

    Rescue rescued() { return rescue; }

    /** The game is about to stop: keep what was not saved. Returns where, or null if there was nothing. */
    public String rescueEdits() throws IOException {
        if (!isDirty()) return null;
        String before = TmxPatcher.read(file);
        Rescue.keep(file, cliffFile(), patch(before).text, cliff.now().isEmpty() ? "" : cliff.now().write(), before);
        return Rescue.FOLDER.getAbsolutePath();
    }

    void answerRescue(boolean take) {
        Rescue r = rescue;
        rescue = null;
        if (r == null) return;
        try {
            if (!take) {
                r.throwAway();
                say("Thrown away");
                return;
            }
            String old = r.takeBack();
            endSession();
            gp.reloadCurrentMapDebug();
            say("Your edits are back. The old map: " + old);
        } catch (IOException e) {
            say("That did not work: " + e.getMessage());
            e.printStackTrace(System.out);
        }
    }

    private File cliffFile() { return new File(ResourceCache.getDevSourceDir(), map.Cliffs.fileOf(tmxPath)); }

    public void close() {
        if (!active) return;
        shut();
        layers.reset();
        if (isDirty()) gp.ui.addMessage("Map edits not saved yet: Ctrl+E, then Ctrl+S", GOLD, 300);
    }

    private void shut() {
        stopTyping(true);
        endStroke();
        nature.letGo();
        active = helpOpen = false;
        rescue = null;
        gp.tileM.seeRadius = 0;
        panel.finder.stop();
        panel.finder.save();
        mapWindow.dayAgain();
        setGhost("", "");
        panel.ui.clear();
        zoom = NORMAL_ZOOM;
        gp.viewZoom = 1f;
        gp.unlockCamera();
        releaseInput();
        refreshMinimap();
        refreshEvents();
    }

    // ── Play from here ───────────────────────────────────────────────────────

    private int viewX, viewY, viewZoom; // where the editor looked when the test began

    public boolean isTesting() { return trial.isRunning(); }

    /** F5: from the mouse, or from the middle of the view if the mouse is on the menu. */
    void playFromHere() {
        if (errand != null) return;
        stopTyping(true);
        endStroke();
        nature.letGo();
        mapWindow.dayAgain();
        if (!sessionIsCurrent()) return;
        int mx = gp.mouseH.gameX, my = gp.mouseH.gameY;
        boolean onMenu = panel.ui.covers(mx, my);
        int wx = onMenu ? gp.cameraWorldX + gp.tileSize / 2 : worldX(mx), wy = onMenu ? gp.cameraWorldY + gp.tileSize / 2 : worldY(my);
        if (!inMap(cell(wx), cell(wy))) {
            say("Point at a spot on the map");
            return;
        }
        if (isDirty()) eventsStale = true; // dying loads the things again, from the text the game knows
        refreshEvents();
        if (!trial.start(wx, wy)) return;
        viewX = gp.cameraWorldX;
        viewY = gp.cameraWorldY;
        viewZoom = zoom;
        shut();
        gp.tileM.setEditorOpacity(null);
        gp.gameState = GamePanel.playState;
        gp.player.snapCamera();
        gp.viewChanged();
        gp.playSE(audio.SFX.MENU_SELECT);
    }

    /** F5 in the test, or its end in the title screen. */
    public void endTest() { trial.end(); }

    /** Every tick, in whatever state the game is. */
    public void updateTest() { if (trial.isOver()) backFromTest(); }

    /** Everything as it was before the test, with the editor open. */
    public void backFromTest() {
        if (!trial.isRunning()) return;
        boolean elsewhere = !sessionIsCurrent();
        gp.titleScene.stop();
        gp.ui.clearMessages();
        gp.ui.closeAll();
        gp.audio.stopDialogueTyping();
        showSettings(); // weather, light and sounds of this map again, also if a boss has changed them
        trial.putBack();
        if (elsewhere) {
            gp.windField.loadForMap(gp.mapManager.currentMapId, gp.tileM.currentMapCols, gp.tileM.currentMapRows);
            gp.minimap.mapChanged();
        }
        gp.shoreline.forget();
        tile.SecretArt.forgetPlace();
        gp.eManager.lightning.clearShadowCaches();
        gp.renderPipeline.invalidateWorldCache();
        if (gp.mapManager.song >= 0) gp.audio.keepMusic(gp.mapManager.song);
        if (gp.debugMenuOpen) gp.toggleDebugMenu();
        releaseInput();
        active = true;
        layers.show();
        gp.cameraLocked = true;
        gp.cameraWorldX = viewX;
        gp.cameraWorldY = viewY;
        zoom = viewZoom;
        gp.viewZoom = ZOOMS[zoom];
        gp.viewChanged();
        say("Back. Everything is as before the test");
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
        for (String group : Things.GROUPS) {
            for (String block : TmxPatcher.objectsIn(text, Things.inGroup(group))) {
                Element el = TmxPatcher.parse(block);
                Things.Kind kind = Things.kindOf(group, el);
                if (kind == null) continue;
                Placed p = new Placed(block, kind.type(), kind.value());
                if (p.isEvent()) p.area = gp.mapObjectLoader.eventArea(el);
                objects.add(p);
            }
        }
        savedObjects.addAll(objects);
        for (String block : TmxPatcher.objectsIn(text, isWallLayer())) walls.add(new Wall(block));
        savedWalls.addAll(walls);
        rebuildWalls(); // the same shapes the map load made, but now we know which object made which
        for (String[] p : TmxPatcher.mapProperties(text)) mapNow.put(p[0], new String[] { p[1], p[2] });
        mapSaved.putAll(mapNow);
        file = f;
        tmxPath = path;
        loadedLayers = gp.tileM.mapLayers.get(0);
        chosenLayer = -1;
        things.forget();
        Element map = TmxPatcher.parse(text);
        grounds = Terrain.read(map);
        water.begin(map);
        cliff.begin(gp.cliffs);
        layers.reset();
        selection.onMapChanged();
        panel.onMapChanged();
        mapWindow.onMapChanged();
    }

    /** Object layers this map reads its collision from. */
    private Predicate<String> isWallLayer() { return gp.tileM.collisionObjectLayers::contains; }

    private void endSession() {
        nature.forget();
        path.letGo();
        water.letGo();
        cliff.letGo();
        file = null;
        loadedLayers = null;
        objects.clear();
        savedObjects.clear();
        walls.clear();
        savedWalls.clear();
        savedCells.clear();
        mapNow.clear();
        mapSaved.clear();
        undo.clear();
        redo.clear();
        stroke = null;
        action = null;
        grabbed = null;
        selected = null;
        fillKey = "";
        minimapStale = eventsStale = false;
    }

    public boolean isDirty() {
        return sessionIsCurrent()
            && (!savedCells.isEmpty() || !changedSettings().isEmpty() || !objects.equals(savedObjects) || !walls.equals(savedWalls) || cliff.isDirty());
    }

    /** True (and tells the user why) if leaving or reloading the map now would lose unsaved edits. */
    public boolean blockIfUnsaved() {
        if (!isDirty()) return false;
        long now = System.currentTimeMillis();
        if (now - lastBlockMessage > 3000) { // doors ask again every frame
            lastBlockMessage = now;
            gp.ui.addMessage(isTesting() ? "Exits work once the map is saved: F5, then Ctrl+S" : "Unsaved map edits. Press Ctrl+E, then Ctrl+S to save or Ctrl+R to discard", GOLD, 240);
        }
        return true;
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    public boolean save() {
        stopTyping(true);
        endStroke();
        if (!isDirty()) {
            say("Nothing to save");
            return true;
        }
        try {
            // Patch what is on disk now, not what we loaded, so edits saved from Tiled survive.
            Patched patched = patch(TmxPatcher.read(file));
            TmxPatcher.write(file, patched.text);
            saveCliffs();
            patched.layerIds.forEach((l, id) -> gp.tileM.layerIds.set(l, id));
            patched.blocks.forEach((p, block) -> {
                p.block = block;
                if (p.live != null) p.live.tmxId = TmxPatcher.idOf(block);
            });
            patched.wallBlocks.forEach((w, block) -> w.block = block);
            savedObjects.clear();
            savedObjects.addAll(objects);
            savedWalls.clear();
            savedWalls.addAll(walls);
            savedCells.clear();
            mapSaved.clear();
            mapSaved.putAll(mapNow);
            tile.SecretArt.forgetPlace();
            ResourceCache.invalidateXml(tmxPath); // so re-entering the map reads the new file
            gp.worldGuide.forget();
            long open = objects.stream().filter(p -> Things.isWay(p.type, p.block) && Things.destination(p.type, p.block).isEmpty()).count();
            long pieces = objects.stream().filter(p -> "IT_PaintingPiece".equals(p.type)).count();
            boolean nobody = objects.stream().anyMatch(p -> "IT_FightArea".equals(p.type) && Things.comingTo(p.block) == 0 && monstersIn(p.bounds()) == 0);
            String hint = nobody ? ". A fight area has no monsters yet" : open == 1 ? ". One exit leads nowhere yet" : open > 1 ? ". " + open + " exits lead nowhere yet"
                : pieces > 0 && pieces < map.Secrets.PIECES ? ". The painting has " + pieces + " of " + map.Secrets.PIECES + " pieces" : lonelySignal();
            say("Saved" + (hint.isEmpty() ? " " + file.getName() : hint));
            System.out.println("[MapEditor] saved " + file + ": " + patched.summary);
            return true;
        } catch (IOException | RuntimeException e) {
            say("NOT SAVED: " + e.getMessage());
            System.out.println("[MapEditor] save failed for " + file);
            e.printStackTrace(System.out);
            return false;
        }
    }

    /** What the cliffs tool drew lies beside the map. */
    private void saveCliffs() throws IOException {
        if (!cliff.isDirty()) return;
        File beside = cliffFile();
        if (!cliff.now().isEmpty()) java.nio.file.Files.writeString(beside.toPath(), cliff.now().write());
        else java.nio.file.Files.deleteIfExists(beside.toPath());
        cliff.wasSaved();
    }

    /** A word about a signal that nothing sends, or that opens nothing. */
    private String lonelySignal() {
        for (String s : signalsHere()) {
            boolean sent = false, heard = false;
            for (Placed p : objects) {
                if (!s.equals(Things.signalOf(p.type, p.block))) continue;
                if (Things.sendsSignal(p.type)) sent = true; else heard = true;
            }
            if (s.length() > 1) continue; // by name: perhaps made in Tiled, with other things
            if (!sent) return ". Nothing sends signal " + s + " yet";
            if (!heard) return ". Nothing waits for signal " + s + " yet";
        }
        return "";
    }

    Set<String> signalsHere() {
        Set<String> out = new java.util.TreeSet<>();
        for (Placed p : objects) out.add(Things.signalOf(p.type, p.block));
        out.remove("");
        return out;
    }

    /** A map's text with all unsaved edits in it, and how each added object was written down. */
    private static final class Patched {
        String text, summary;
        final Map<Placed, String> blocks = new LinkedHashMap<>();
        final Map<Wall, String> wallBlocks = new LinkedHashMap<>();
        final Map<Integer, Integer> layerIds = new java.util.TreeMap<>(); // of layers that are new
    }

    /** The file as it would be saved now, and a session without the window: both for the self test. */
    String textNow() throws IOException { return patch(TmxPatcher.read(file)).text; }

    void beginTest() throws IOException {
        beginSession();
        panel.refreshItems(grounds);
    }

    void chooseShore(int i) { panel.selectItem("Water", String.valueOf(i)); }

    private Patched patch(String text) throws IOException {
        Patched out = new Patched();
        List<TmxPatcher.TileEdit> tiles = new ArrayList<>();
        for (long key : savedCells.keySet()) {
            int l = (int) (key >> 40), col = (int) (key >> 20) & 0xFFFFF, row = (int) key & 0xFFFFF;
            int id = gp.tileM.layerIds.get(l);
            if (id < 0 && !out.layerIds.containsKey(l)) { // both of the pair, so that they come back in this order
                for (int i = 0; i < gp.tileM.layerIds.size(); i++) if (gp.tileM.layerIds.get(i) < 0) {
                    out.layerIds.put(i, TmxPatcher.nextLayerId(text));
                    int above = gp.tileM.isAbove(i);
                    text = TmxPatcher.withLayer(text, gp.tileM.layerNames.get(i), above < 0 ? -1 : gp.tileM.layerIds.get(above));
                }
            }
            tiles.add(new TmxPatcher.TileEdit(id < 0 ? out.layerIds.get(l) : id, col, row, gp.tileM.getRawGid(l, col, row)));
        }
        out.text = TmxPatcher.apply(text, tiles, List.of(), List.of()).text();
        List<String> settings = changedSettings();
        for (String name : settings) {
            String[] now = mapNow.get(name);
            out.text = TmxPatcher.withMapProperty(out.text, name, now == null ? null : now[0], now == null ? null : now[1]);
        }
        int gone = 0;
        for (String group : Things.GROUPS) {
            List<Integer> removed = new ArrayList<>();
            List<Placed> added = new ArrayList<>();
            for (Placed p : savedObjects) if (p.group.equals(group) && !objects.contains(p)) removed.add(TmxPatcher.idOf(p.block));
            for (Placed p : objects) if (p.group.equals(group) && !savedObjects.contains(p)) added.add(p);
            TmxPatcher.Result r = TmxPatcher.applyObjects(out.text, Things.inGroup(group), group, removed,
                added.stream().map(p -> p.block).toList());
            out.text = r.text();
            for (int i = 0; i < added.size(); i++) out.blocks.put(added.get(i), r.addedBlocks().get(i));
            gone += removed.size();
        }
        List<Integer> removed = new ArrayList<>();
        List<Wall> added = new ArrayList<>(walls);
        for (Wall w : savedWalls) if (!walls.contains(w)) removed.add(TmxPatcher.idOf(w.block));
        added.removeIf(savedWalls::contains);
        TmxPatcher.Result r = TmxPatcher.applyObjects(out.text, isWallLayer(),
            gp.tileM.collisionObjectLayers.iterator().next(), removed, added.stream().map(w -> w.block).toList());
        out.text = r.text();
        for (int i = 0; i < added.size(); i++) out.wallBlocks.put(added.get(i), r.addedBlocks().get(i));
        out.summary = tiles.size() + " tiles, objects +" + out.blocks.size() + " -" + gone
            + ", walls +" + added.size() + " -" + removed.size() + ", settings " + settings.size();
        return out;
    }

    /** Make new and changed exits work in the running game, saved or not. */
    private void refreshEvents() {
        if (!eventsStale || !sessionIsCurrent()) return;
        eventsStale = false;
        try {
            // The map loader reads this text as if it were the file, until the map is saved or reloaded.
            ResourceCache.preloadXml(tmxPath, patch(TmxPatcher.read(file)).text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            gp.eHandler.reset();
            gp.aSetter.loadEventsFromTMX();
            tile.SecretArt.forgetPlace();
            gp.worldGuide.forget();
        } catch (Exception e) {
            say("Exits not updated: " + e.getMessage());
            e.printStackTrace(System.out);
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

    private Entity[] liveArray(String group) {
        return switch (group) {
            case "NPCs" -> gp.npc;
            case "Monsters" -> gp.monster;
            case "Objects" -> gp.obj;
            default -> gp.iTile;
        };
    }

    /** Create the live instance of {@code p}. False if this map has no room for more of its kind. */
    private boolean spawn(Placed p) { return spawn(p, null); }

    /** {@code made}: what it is in the world, if somebody has built it already. */
    private boolean spawn(Placed p, Entity made) {
        p.live = null;
        if (p.isEvent()) {
            p.area = areaOf(p.block);
            eventsStale = true;
            return true;
        }
        return putInWorld(p, made != null ? made : build(p.group, p.block));
    }

    private boolean putInWorld(Placed p, Entity e) {
        if (e == null) return false;
        Entity[] all = liveArray(p.group);
        for (int i = 0; i < all.length; i++) {
            if (all[i] != null) continue;
            all[i] = p.live = e;
            return true;
        }
        return false;
    }

    Entity build(String group, String block) {
        try {
            return gp.mapObjectLoader.buildEntity(group, TmxPatcher.parse(block));
        } catch (IOException e) {
            System.out.println("[MapEditor] bad object: " + e.getMessage());
            return null;
        }
    }

    private Rect areaOf(String block) {
        try {
            return gp.mapObjectLoader.eventArea(TmxPatcher.parse(block));
        } catch (IOException e) {
            return new Rect(0, 0, gp.tileSize, gp.tileSize);
        }
    }

    private void despawn(Placed p) {
        if (p.isEvent()) eventsStale = true;
        if (p.live == null) return;
        Entity[] all = liveArray(p.group);
        for (int i = 0; i < all.length; i++) if (all[i] == p.live) all[i] = null;
        p.live = null;
    }

    /**
     * Make the world show our object list. Plants and crates come back whatever was cut or broken. People,
     * monsters and chests that are still there keep their state and only return to their place.
     */
    private void respawnObjects() {
        nature.forget();
        gp.mapManager.forgetCut();
        for (int i = 0; i < gp.iTile.length; i++) {
            interactiveTile t = gp.iTile[i];
            if (t == null) continue;
            String type = t instanceof tile.IT_LilyPad || t instanceof tile.IT_LeafPile ? "IT_GrassPatch" : t.getClass().getSimpleName();
            if (PLANTS_AND_PROPS.contains(type) || Things.SECRETS.contains(type)) gp.iTile[i] = null;
        }
        for (Placed p : objects) {
            if (p.isEvent()) continue;
            if ("InteractiveTiles".equals(p.group) || !stillThere(p)) spawn(p);
        }
    }

    /** These were made anew from the saved map; ours may hold changes that are not saved yet. */
    public void onEntitiesRebuilt(java.util.Collection<String> groups) {
        if (!sessionIsCurrent()) return;
        nature.forget();
        for (Placed p : objects) {
            if (p.isEvent() || !groups.contains(p.group) || !stillThere(p)) continue;
            despawn(p);
            spawn(p);
        }
    }

    private boolean stillThere(Placed p) {
        Entity[] all = liveArray(p.group);
        int id = TmxPatcher.idOf(p.block);
        for (int i = 0; i < all.length; i++) {
            Entity e = all[i];
            if (e == null || e != p.live && (id == 0 || e.tmxId != id)) continue;
            if (!e.alive || e.dying) {
                all[i] = null;
                return false;
            }
            p.live = e;
            sendHome(p, e);
            return true;
        }
        return false;
    }

    /** Back to where the map file says it stands. */
    private void sendHome(Placed p, Entity e) {
        Rect home = areaOf(p.block);
        boolean grid = "Monster".equals(p.type);
        e.worldX = grid ? cell(home.x) * gp.tileSize : home.x;
        e.worldY = grid ? cell(home.y) * gp.tileSize : home.y;
    }

    /** The names of the map's own properties that differ from the file. */
    private List<String> changedSettings() {
        Set<String> names = new java.util.TreeSet<>(mapNow.keySet());
        names.addAll(mapSaved.keySet());
        return names.stream().filter(n -> !java.util.Arrays.equals(mapNow.get(n), mapSaved.get(n))).toList();
    }

    /** What the map says about itself, or null. */
    String mapSetting(String name) {
        String[] p = mapNow.get(name);
        return p == null ? null : p[1];
    }

    /** Set some of the map's own properties (name, type, value or null), as one step. It shows at once. */
    void changeMap(String[][] settings) {
        Edit e = new Edit();
        for (String[] s : settings) {
            String[] before = mapNow.get(s[0]), after = s[2] == null ? null : new String[] { before != null ? before[0] : s[1], s[2] };
            if (!java.util.Arrays.equals(before, after)) e.map.add(new MapChange(s[0], before, after));
        }
        if (e.isEmpty()) return;
        applySettings(e, true);
        finish(e);
    }

    private void applySettings(Edit e, boolean forward) {
        if (e.map.isEmpty()) return;
        for (MapChange c : e.map) {
            String[] now = forward ? c.after() : c.before();
            if (now == null) mapNow.remove(c.name()); else mapNow.put(c.name(), now);
        }
        showSettings();
        eventsStale = true; // the game reads some of them from the file's text
    }

    private void showSettings() {
        StringBuilder all = new StringBuilder("<map><properties>");
        mapNow.forEach((name, p) -> all.append("<property name=\"").append(TmxPatcher.escape(name)).append("\" value=\"").append(TmxPatcher.escape(p[1])).append("\"/>"));
        try {
            gp.mapObjectLoader.changeMapProperties(TmxPatcher.parse(all.append("</properties></map>").toString()));
        } catch (IOException x) {
            say("Not shown: " + x.getMessage());
        }
    }

    /** True (and says so) if there is something to save first. */
    boolean hasUnsaved() {
        if (isDirty()) say("Save first (Ctrl+S)");
        return isDirty();
    }

    /** Go to another map and go on there. */
    boolean openMap(String id) {
        if (id.equals(gp.mapManager.currentMapId) || hasUnsaved()) return false;
        mapWindow.dayAgain();
        travel(id);
        gp.cameraWorldX = gp.player.worldX;
        gp.cameraWorldY = gp.player.worldY;
        if (!sessionIsCurrent()) return false;
        say("Editing " + file.getName());
        return true;
    }

    String nameOf(String map) { return things.mapLabel(map); }

    private void apply(Edit e, boolean forward) {
        steps++;
        applySettings(e, forward);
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
        if (e.cliffsBefore != null) cliff.put(forward ? e.cliffsAfter : e.cliffsBefore);
        if (e.touchesWalls()) rebuildWalls();
        if (!e.cells.isEmpty()) gp.tileM.rebuildReflectiveTilePositions();
        if (selected != null && !objects.contains(selected)) { // stay with the same thing, as it is now
            List<Placed> now = forward ? e.added : e.removed;
            selected = now.size() == 1 && (tool.placesSingles() ? tool.types().contains(now.get(0).type) : canBeCut(now.get(0))) ? now.get(0) : null;
        }
    }

    void undo() { step(undo, redo, false); }
    void redo() { step(redo, undo, true); }

    private void step(List<Edit> from, List<Edit> to, boolean forward) {
        endStroke();
        nature.letGo();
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
        if (action == Action.BOX) finishBox();
        if (action == Action.MOVE) finishMove();
        if (action == Action.CLIFF) cliff.release(stroke);
        if (action == Action.SELECT) selection.select(wallRect(startX, startY, lastWorldX, lastWorldY, gp.tileSize));
        boolean grow = action == Action.GROW;
        if (action == Action.MOVE_PART) selection.moveBy(stroke, lastWorldX - startX, lastWorldY - startY);
        Edit e = stroke;
        boolean wet = strokeTool == Tool.WATER;
        if (wet) water.complete(e, action == Action.UNGROUND);
        stroke = null;
        action = null;
        finish(e);
        if (wet) water.plant();
        if (grow) finishGrow();
    }

    /** This was done to the map just now: one step to undo. */
    void finish(Edit e) {
        if (e.isEmpty()) return;
        steps++;
        undo.add(e);
        if (undo.size() > MAX_UNDO) undo.remove(0);
        redo.clear();
        if (e.touchesWalls()) rebuildWalls();
        if (!e.cells.isEmpty()) gp.tileM.rebuildReflectiveTilePositions();
    }

    /** Change one tile as part of this step. */
    void change(Edit e, int l, int col, int row, long raw) {
        if (!inMap(col, row)) return;
        long before = gp.tileM.getRawGid(l, col, row);
        if (before == raw) return;
        gp.weather.groundChanged();
        setCell(l, col, row, raw);
        e.cells.add(new CellChange(l, col, row, before, raw));
    }

    /** False if there is no room for it, or it cannot be made. */
    boolean place(Edit e, Placed p) { return place(e, p, null); }

    boolean place(Edit e, Placed p, Entity made) {
        if (!spawn(p, made)) return false;
        objects.add(p);
        e.added.add(p);
        return true;
    }

    void remove(Edit e, Placed p) {
        despawn(p);
        objects.remove(p);
        e.removed.add(p);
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
        panel.finder.tick();
        if (!sessionIsCurrent()) { // reloaded underneath us (Ctrl+R)
            try {
                beginSession();
                panel.refreshItems(grounds);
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
        gp.tileM.seeX = wx;
        gp.tileM.seeY = wy;
        gp.tileM.seeRadius = seeThrough && !overMenu ? SEE_RADIUS : 0;

        if (rescue != null) { // first the answer
            if (newLeft) panel.press(m.gameX, m.gameY);
            wasLeft = left;
            wasRight = right;
            return;
        }
        if (helpOpen) {
            if (newLeft || newRight) helpOpen = false;
            wasLeft = left;
            wasRight = right;
            return;
        }
        if (typing != null && (newLeft || newRight)) stopTyping(true);
        if ((newLeft || newRight) && !overMenu) panel.finder.stop(); // back to work: the keys move the view again
        if (errand != null) { // on another map, only to say where an exit arrives
            setGhost("", "");
            wasLeft = left;
            wasRight = right;
            if (newLeft && inMap(cell(wx), cell(wy))) finishErrand(cell(wx), cell(wy));
            return;
        }
        if (usingPanel) {
            panel.drag(m.gameX, m.gameY);
        } else if (stroke == null && overMenu && (newLeft || newRight)) {
            usingPanel = true;
            if (newLeft) panel.press(m.gameX, m.gameY); else panel.pressRight(m.gameX, m.gameY);
        } else if (stroke == null && (newLeft || newRight)) {
            beginStroke(wx, wy, newLeft);
        } else if (stroke == null && middle) {
            if (overMenu) panel.star(m.gameX, m.gameY); else pick(wx, wy);
        }
        if (usingPanel && !left && !right) {
            usingPanel = false;
            panel.release();
        }

        if (stroke != null) {
            // Dragging on under the menu paints nothing there, but walls and moved things may pass it.
            if (!overMenu || action == Action.WALL || action == Action.BOX || action == Action.MOVE || action == Action.SELECT || action == Action.MOVE_PART || action == Action.GROW) dragTo(wx, wy);
            if (strokeWithLeft ? !left : !right) endStroke();
        }
        wasLeft = left;
        wasRight = right;
        updateGhost(wx, wy, overMenu);
    }

    private void panCamera() {
        if (ctrlDown() || isTyping()) return; // Ctrl+S is not "down"
        int dx = held(Input.Keys.D, Input.Keys.RIGHT) - held(Input.Keys.A, Input.Keys.LEFT);
        int dy = held(Input.Keys.S, Input.Keys.DOWN) - held(Input.Keys.W, Input.Keys.UP);
        if (dx == 0 && dy == 0) return;
        double speed = PAN_SPEED / gp.viewZoom; // the same on screen at every zoom
        moveCamera(gp.cameraWorldX + dx * speed, gp.cameraWorldY + dy * speed);
    }

    private void moveCamera(double x, double y) {
        gp.cameraWorldX = clamp((int) Math.round(x), 0, gp.tileM.currentMapCols * gp.tileSize);
        gp.cameraWorldY = clamp((int) Math.round(y), 0, gp.tileM.currentMapRows * gp.tileSize);
        if (zoom == NORMAL_ZOOM) return;
        int step = gp.viewZoom < 0.5f ? 4 : 2; // start on a whole screen pixel and art pixel, or it shimmers
        gp.cameraWorldX -= Math.floorMod(gp.viewLeft(), step);
        gp.cameraWorldY -= Math.floorMod(gp.viewTop(), step);
    }

    /** One step closer (1) or further away (-1). What is under the mouse stays there. */
    void zoomBy(int dir) { zoomTo(clamp(zoom + dir, 0, ZOOMS.length - 1)); }

    void resetZoom() { zoomTo(NORMAL_ZOOM); }

    private void zoomTo(int next) {
        if (next == zoom) return;
        int mx = gp.mouseH.gameX, my = gp.mouseH.gameY;
        if (panel.ui.covers(mx, my)) {
            mx = gp.screenWidth / 2;
            my = gp.screenHeight / 2;
        }
        double wx = gp.viewLeft() + mx / gp.viewZoom, wy = gp.viewTop() + my / gp.viewZoom;
        zoom = next;
        gp.viewZoom = ZOOMS[zoom];
        moveCamera(gp.cameraWorldX + wx - (gp.viewLeft() + mx / gp.viewZoom),
                   gp.cameraWorldY + wy - (gp.viewTop() + my / gp.viewZoom));
    }

    String zoomText() { return Math.round(ZOOMS[zoom] * 100) + "%"; }

    /** What pressing a mouse button on the map does with the current tool; null = no drag action. */
    private Action actionFor(boolean left) {
        if (!left) {
            return switch (tool) {
                case BRUSH, BUCKET -> Action.SWEEP_TILES;
                case WALL -> Action.SWEEP_WALLS;
                case FLOWER, TREE, CRATE, HAND, PERSON, MONSTER, CHEST, DOOR, SECRET -> Action.SWEEP_THINGS;
                case PATH, WATER -> line().isDrawing() ? null : Action.UNGROUND;
                case CLIFF -> Action.CLIFF;
                case NATURE -> nature.brushes() && nature.isShowing() ? Action.GROW : null;
                case BROOM, DROPPER, SELECT -> null;
            };
        }
        return switch (tool) {
            case BRUSH -> Action.PAINT;
            case BUCKET -> Action.FILL;
            case FLOWER, TREE, CRATE, PERSON, MONSTER, CHEST -> Action.PLACE;
            case DOOR, SECRET -> drawsBox(panel.item(tool)) ? Action.BOX : Action.PLACE;
            case PATH, WATER -> line().erases() ? Action.UNGROUND : Action.GROUND;
            case CLIFF -> Action.CLIFF;
            case WALL -> Action.WALL;
            case HAND -> Action.MOVE;
            case BROOM -> new Action[]{ Action.SWEEP_THINGS, Action.SWEEP_TILES, Action.SWEEP_WALLS }[broomTarget];
            case SELECT -> Action.SELECT;
            case NATURE -> Action.GROW;
            case DROPPER -> null;
        };
    }

    private void beginStroke(int wx, int wy, boolean left) {
        if (left && tool == Tool.DROPPER) {
            pick(wx, wy);
            return;
        }
        if (tool == Tool.SELECT) {
            if (left && selection.isPasting()) selection.putDown(wx, wy);
            if (!left) selection.letGo();
            if (!left || selection.isPasting()) return;
        }
        if (tool == Tool.NATURE && nature.brushes()) nature.startPainting(!left);
        else if (!left && tool == Tool.NATURE) nature.letGo();
        if (tool == Tool.WATER && nature.isShowing()) { // the plants on its shore
            if (left) nature.keep(); else nature.letGo();
            return;
        }
        if (line() != null && line().ground() != null && line().byPoints() && (left || line().isDrawing())) {
            if (left) line().click(wx, wy); else line().takeBack();
            return;
        }
        if (tool == Tool.CLIFF) {
            Edit e = new Edit();
            boolean go = cliff.press(e, wx, wy, left);
            finish(e);
            if (!go) return;
        }
        Action next = actionFor(left);
        if (next == null) return;
        if (next == Action.SELECT && selection.isIn(wx, wy)) next = Action.MOVE_PART;
        if (left && tool.placesSingles()) {
            selected = thingAt(wx, wy, tool);
            if (selected != null) next = Action.MOVE; // or just a click, which shows its settings
        }
        if (left && tool == Tool.HAND) {
            Placed p = thingAt(wx, wy, tool);
            selected = canBeCut(p) ? p : null;
        }
        if (tool == Tool.WATER && water.whyNot() != null) {
            say(water.whyNot());
            return;
        }
        if (tool == Tool.PATH && grounds.isEmpty()) {
            say("This map has no terrain sets yet");
            return;
        }
        if ((next == Action.PAINT || next == Action.FILL) && !panel.hasTiles()) {
            say("Choose a tile in the menu first");
            return;
        }
        strokeLayer = tool == Tool.WATER ? water.layer() : layer();
        if (tool == Tool.WATER) water.press(wx, wy, left);
        if (next == Action.SWEEP_TILES && chosenLayer < 0) {
            strokeLayer = topLayerAt(wx, wy); // rub out what is visible, and only that layer
            if (strokeLayer < 0) return;
        }
        boolean tiles = next == Action.PAINT || next == Action.FILL || next == Action.GROUND || next == Action.UNGROUND || next == Action.SWEEP_TILES;
        if (tiles && !layers.isUsable(strokeLayer)) {
            say(layers.whyNot(strokeLayer));
            return;
        }
        if (next == Action.MOVE) {
            grabbed = thingAt(wx, wy, tool);
            if (grabbed == null) {
                say("Nothing to grab here");
                return;
            }
            // Plants stand on their tile's corner, whatever the file says; everything else exactly where it says.
            boolean plant = "InteractiveTiles".equals(grabbed.group);
            grabDx = (plant ? grabbed.live.worldX : toWorld(grabbed.block, "x")) - wx;
            grabDy = (plant ? grabbed.live.worldY : toWorld(grabbed.block, "y")) - wy;
            grabbedLive = grabbed.live;
            if (!grabbed.isEvent()) despawn(grabbed); // the ghost stands in for it until it is dropped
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
            for (int[] c : fillArea(strokeCol, strokeRow)) scatterTile(stamp, c[0], c[1]);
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
                case PLACE -> { if (strokeTool.placesSingles()) placeSingle(x, y); else placeObjects(x, y); }
                case GROUND, UNGROUND -> dabGround(x, y);
                case CLIFF -> cliff.drag(stroke, x, y);
                case SWEEP_THINGS -> sweepThings(x, y);
                case SWEEP_WALLS -> sweepWall(x, y);
                case GROW -> { if (nature.brushes()) nature.paint(x, y); }
                case FILL, WALL, BOX, MOVE, SELECT, MOVE_PART -> { } // decided by where the drag starts and ends
            }
        }
        lastWorldX = wx;
        lastWorldY = wy;
    }

    boolean inMap(int col, int row) {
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
    int layerShiftX(int l) { return Math.round(gp.tileM.layerOffsetX.get(l)); }
    int layerShiftY(int l) { return Math.round(gp.tileM.layerOffsetY.get(l)); }

    /** The layer tiles are painted on. */
    int pathLayer() { return action == Action.GROUND || action == Action.UNGROUND ? strokeLayer : layer(); }
    int tileEdits() { return tileEdits; }
    private int steps;
    /** Another number after each step, done or undone. */
    int steps() { return steps; }

    private int layer() { return chosenLayer >= 0 ? chosenLayer : tool == Tool.PATH ? groundLayer : autoLayer; }

    /** The layer the menu's list shows as the one that is worked on, or -1. */
    int shownLayer() {
        if (tool == Tool.SELECT) return selection.layer();
        return tool.paintsTiles() || tool == Tool.PATH ? layer() : chosenLayer;
    }

    /** Clicked in that list: work on this layer, or choose by oneself again. */
    void workOn(int l) {
        if (tool == Tool.SELECT) selection.workOn(l);
        else chosenLayer = chosenLayer == l ? -1 : l;
        fillKey = "";
    }

    /** Topmost layer that is not hidden with a tile at this world point, or -1. */
    private int topLayerAt(int wx, int wy) {
        for (int l = gp.tileM.mapLayers.size() - 1; l >= 0; l--) {
            int col = cell(wx - layerShiftX(l)), row = cell(wy - layerShiftY(l));
            if (inMap(col, row) && !layers.isHidden(l) && gp.tileM.mapLayers.get(l)[col][row] != 0) return l;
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
        for (long gid : panel.tiles()) gids.add((int) gid);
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
        int ground = mainLayer(), n = gp.tileM.layerNames.size();
        String stem = tilesetName.toLowerCase().replaceFirst("s$", "");
        List<String> wanted = new ArrayList<>(List.of("detail", "object", "nature"));
        if (stem.length() > 2) wanted.add(0, stem);
        for (String word : wanted) {
            for (int l = ground + 1; l < n; l++) if (gp.tileM.layerNames.get(l).toLowerCase().contains(word)) return l;
        }
        return Math.min(ground + 1, n - 1);
    }

    /** The layer holding the most of these tiles, or -1 if none has any. */
    int busiestLayer(IntPredicate wanted) { return busiestLayer(wanted, false); }

    /** The layer of the ground: the one with the most tiles. Not one of the Cliffs tool, whose dark rock around a room can cover more than its floor. */
    int mainLayer() { return Math.max(0, busiestLayer(gid -> true, true)); }

    private int busiestLayer(IntPredicate wanted, boolean noCliffs) {
        int best = -1, bestCount = 0;
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            if (noCliffs && List.of(map.Cliffs.UNDER, map.Cliffs.OVER).contains(gp.tileM.layerNames.get(l))) continue;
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
            for (int[] c : brushCells(wx, wy)) scatterTile(stamp, c[0], c[1]);
            return;
        }
        if (panel.isRandom()) {
            if (inMap(cell(wx), cell(wy)) && strokeCells.add(cellKey(0, cell(wx), cell(wy)))) paintRandom(cell(wx), cell(wy));
            return;
        }
        // Step in whole stamps from where the drag began, so dragging repeats the pattern seamlessly.
        int col = strokeCol + Math.floorDiv(cell(wx) - strokeCol, w) * w;
        int row = strokeRow + Math.floorDiv(cell(wy) - strokeRow, h) * h;
        for (int c = 0; c < w; c++) {
            for (int r = 0; r < h; r++) if (stamp[c][r] != 0) paintCell(col + c, row + r, stamp[c][r]);
        }
    }

    private int fill(Tool t) { return AMOUNTS[amounts.get(t)]; }

    private void paintRandom(int col, int row) {
        paintCell(col, row, panel.tile());
        panel.shuffleTile();
    }

    /**
     * Paint one cell, or leave it out if less than 100% should be filled. Each cell gets one roll of
     * the dice per stroke. The stamp repeats endlessly from where the stroke began.
     */
    private void scatterTile(long[][] stamp, int col, int row) {
        if (!strokeCells.add(cellKey(0, col, row)) || random.nextInt(100) >= fill(strokeTool)) return;
        if (panel.isRandom()) {
            paintRandom(col, row);
            return;
        }
        long gid = stamp[Math.floorMod(col - strokeCol, stamp.length)][Math.floorMod(row - strokeRow, stamp[0].length)];
        if (gid != 0) paintCell(col, row, gid);
    }

    private void paintCell(int col, int row, long raw) {
        change(stroke, strokeLayer, col, row, raw);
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

    // ── Ground ───────────────────────────────────────────────────────────────

    /** The ground chosen for the path tool, or null if this map has none. */
    Terrain.Ground ground() {
        EditorPanel.Item it = grounds.isEmpty() ? null : panel.item(Tool.PATH);
        return it == null ? null : grounds.get(Math.min(grounds.size() - 1, Integer.parseInt(it.value())));
    }

    /** The kind of rock chosen for the cliffs tool, or null if this map has none. */
    EditorPanel.Item cliffItem() { return cliff.looks().isEmpty() ? null : panel.item(Tool.CLIFF); }
    void chooseCliffItem(String look) { panel.selectItem("Cliff", look); }
    /** A number for the map file: whole ones without a point. */
    String written(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    /** The layer this ground already lies on, else the first one above the main ground. */
    void onGroundChanged() {
        Terrain.Ground g = ground();
        if (g == null) return;
        groundLayer = busiestLayer(g.points()::containsKey);
        if (groundLayer < 0) groundLayer = decorationLayer("path");
    }

    /** The tool that draws lines from point to point, if it is one of them. */
    private PathTool line() { return tool == Tool.WATER ? water : tool == Tool.PATH ? path : null; }

    EditorPanel.Item waterItem() { return panel.item(Tool.WATER); }

    private void dabGround(int wx, int wy) {
        PathTool with = strokeTool == Tool.WATER ? water : path;
        if (with == water && water.waits(wx, wy)) return;
        List<int[]> corners = new ArrayList<>();
        for (int[] c : with.corners(wx - layerShiftX(strokeLayer), wy - layerShiftY(strokeLayer))) {
            if (strokeCells.add((long) c[0] << 32 | c[1] & 0xFFFFFFFFL)) corners.add(c);
        }
        if (corners.isEmpty()) return;
        if (with == water) {
            water.touch(corners);
            water.lay(stroke, water.result(corners, strokeLayer, action == Action.UNGROUND), strokeLayer);
            return;
        }
        int[][] tiles = gp.tileM.mapLayers.get(strokeLayer);
        Terrain.paintCorners(ground(), grounds, new Terrain.Grid() {
            @Override public int get(int col, int row) { return inMap(col, row) ? tiles[col][row] : -1; }
            @Override public void set(int col, int row, int gid) { paintCell(col, row, gid); }
        }, corners, action == Action.GROUND, path.width() == 1);
    }

    // ── Objects ──────────────────────────────────────────────────────────────

    private boolean free() { return !snap || shiftDown(); }

    private void placeObjects(int wx, int wy) {
        EditorPanel.Item item = panel.item(strokeTool); // with several chosen, a new random one after each
        int ts = gp.tileSize;
        if (size() == 1 && free()) {
            if (Math.hypot(wx - lastFreeX, wy - lastFreeY) < ts * 0.6) return;
            lastFreeX = wx;
            lastFreeY = wy;
            if (inMap(cell(wx), cell(wy)) && fits(item, wx - ts / 2, wy - ts / 2, true)) add(item, wx - ts / 2, wy - ts / 2, true);
            panel.shuffle(strokeTool);
            return;
        }
        Set<String> types = panel.chosenTypes(strokeTool);
        for (int[] c : brushCells(wx, wy)) {
            // Each cell gets one roll of the dice per stroke, so holding still does not fill it in.
            if (!strokeCells.add(cellKey(0, c[0], c[1])) || occupied(types, c[0], c[1])) continue;
            item = panel.item(strokeTool);
            int x = c[0] * ts, y = c[1] * ts;
            if (!fits(item, x, y, size() == 1)) continue;
            if (size() == 1) {
                add(item, x, y, false);
            } else if (random.nextInt(100) < fill(strokeTool)) {
                int jitter = item.scatter() || free() ? ts / 3 : 0;
                add(item, x + random.nextInt(jitter * 2 + 1) - jitter, y + random.nextInt(jitter * 2 + 1) - jitter, jitter > 0);
            } else {
                continue;
            }
            panel.shuffle(strokeTool);
        }
    }

    /** Lily pads only lie on water. */
    private boolean fits(EditorPanel.Item item, int worldX, int worldY, boolean speak) {
        if (!"variant".equals(item.prop()) || !"IT_GrassPatch".equals(item.type()) || tile.Plants.of(item.value()).nature() != tile.Plants.Nature.LILY
            || tile.IT_LilyPad.floats(gp, worldX, worldY)) return true;
        if (speak) say("Lily pads need open water");
        return false;
    }

    /** Whether an object of these types already stands in the cell. */
    private boolean occupied(Set<String> types, int col, int row) {
        int half = gp.tileSize / 2;
        for (Placed p : objects) {
            if (p.live != null && types.contains(p.type)
                && cell(p.live.worldX + half) == col && cell(p.live.worldY + half) == row) return true;
        }
        return false;
    }

    private void add(EditorPanel.Item item, int worldX, int worldY, boolean free) {
        add(item, blockFor(item, Math.max(0, worldX), Math.max(0, worldY), free));
    }

    private Placed add(EditorPanel.Item item, String block) {
        Placed p = new Placed(block, item.type(), item.value());
        if (!spawn(p)) {
            boolean full = java.util.Arrays.stream(liveArray(p.group)).noneMatch(java.util.Objects::isNull);
            say(full ? "This map is full (" + liveArray(p.group).length + " is the most)" : "Could not make this one, see the console");
            return null;
        }
        objects.add(p);
        stroke.added.add(p);
        panel.finder.used(item);
        return p;
    }

    /** One person, monster, chest or item per click; it is chosen right away so it can be set up. */
    private void placeSingle(int wx, int wy) {
        boolean row = "IT_InkWall".equals(panel.item(strokeTool).type()); // drag to make a wider one
        if (!inMap(cell(wx), cell(wy)) || row && thingAt(wx, wy, strokeTool) != null || !strokeCells.add(row ? cellKey(0, cell(wx), cell(wy)) : 0L)) return;
        EditorPanel.Item item = panel.item(strokeTool);
        int[] at = singleSpot(item, wx, wy);
        String block = blockFor(item, Math.max(0, at[0]), Math.max(0, at[1]), false);
        if ("SpawnPoint".equals(item.type())) block = TmxPatcher.withProperty(block, "id", null, freeSpotName("spot"));
        block = withStart(item.type(), block);
        if (block == null) return;
        selected = add(item, block);
        if ("Note".equals(item.type())) say("Write its text in the menu");
        if (strokeTool != Tool.MONSTER || selected == null) return;
        int left = group - 1;
        for (int[] d : new int[][]{ {1, 0}, {0, 1}, {1, 1}, {-1, 0}, {0, -1}, {-1, 1}, {1, -1}, {-1, -1} }) {
            int col = cell(wx) + d[0], line = cell(wy) + d[1], ts = gp.tileSize;
            if (left == 0 || !inMap(col, line) || occupied(Set.of("Monster"), col, line)
                || gp.cChecker.hitsWall(new Rect(col * ts + 8, line * ts + 8, ts - 16, ts - 16))) continue;
            add(item, blockFor(item, col * ts, line * ts, false));
            left--;
        }
    }

    /** The signal for a new piece here: that of the puzzle being built, or, for a new puzzle, one that nothing uses. */
    private String signalFor(String type, String block) {
        if (!signalMap.equals(gp.mapManager.currentMapId)) lastSignal = null;
        signalMap = gp.mapManager.currentMapId;
        if (lastSignal != null && !isFinishedElsewhere(lastSignal, block)) return lastSignal;
        Set<String> used = signalsHere();
        for (Placed p : objects) used.add(Things.property(p.block, "signal"));
        used.addAll(main.QuestManager.signalsFor(gp.mapManager.currentMapId));
        int n = 1;
        while (used.contains("" + n)) n++;
        lastSignal = "" + n;
        gp.eHandler.secrets.forget(lastSignal);        // of a puzzle that is long gone
        return lastSignal;
    }

    /** It has something that sends and something that waits, and none of it is near this one. */
    private boolean isFinishedElsewhere(String signal, String block) {
        boolean sent = false, heard = false;
        double[] at = placeOf(block);
        for (Placed p : objects) {
            if (!signal.equals(Things.signalOf(p.type, p.block))) continue;
            if (Things.sendsSignal(p.type)) sent = true; else heard = true;
            double[] its = placeOf(p.block);
            if (Math.hypot(its[0] - at[0], its[1] - at[1]) < ONE_PUZZLE * gp.tileSize / mapScale()) return false;
        }
        return sent && heard;
    }

    private static double[] placeOf(String block) {
        try {
            org.w3c.dom.Element e = TmxPatcher.parse(block);
            return new double[] { Double.parseDouble(e.getAttribute("x")), Double.parseDouble(e.getAttribute("y")) };
        } catch (IOException | NumberFormatException bad) {
            return new double[] { 0, 0 };
        }
    }

    /** A new puzzle piece with what it needs to work: the signal used last, the next number. Null if there are enough. */
    String withStart(String type, String block) {
        if (Things.signalKey(type) != null && !"IT_CrackedWall".equals(type) && !"IT_CrackedFloor".equals(type) && !"IT_Lamp".equals(type) && !"IT_Waterfall".equals(type)) block = TmxPatcher.withProperty(block, Things.signalKey(type), null, signalFor(type, block));
        int next = 1;
        if ("IT_Lever".equals(type)) {
            for (Placed p : objects) if (p.type.equals(type) && lastSignal.equals(Things.signalOf(type, p.block))) next = Math.max(next, Things.orderOf(p.block) + 1);
            return TmxPatcher.withProperty(block, "order", "int", "" + Math.min(9, next));
        }
        if ("IT_FightArea".equals(type) && Things.property(block, "monster").isEmpty()) {
            EditorPanel.Item who = panel.item(Tool.MONSTER);
            return who == null ? block : TmxPatcher.withProperty(TmxPatcher.withProperty(block, "monster", null, who.value()), "count", "int", "3");
        }
        if (!"IT_PaintingPiece".equals(type)) return block;
        Set<Integer> used = new HashSet<>();
        for (Placed p : objects) if (p.type.equals(type)) used.add(Things.pieceOf(p.block));
        while (used.contains(next)) next++;
        if (next > map.Secrets.PIECES) {
            say("All " + map.Secrets.PIECES + " pieces are on this map");
            return null;
        }
        return TmxPatcher.withProperty(block, "piece", "int", "" + next);
    }

    /** Where a click here puts one thing: monsters and doors always on the grid. */
    private int[] singleSpot(EditorPanel.Item item, int wx, int wy) {
        int ts = gp.tileSize;
        boolean grid = !free() || onGrid(item.type());
        return grid ? new int[]{ cell(wx) * ts, cell(wy) * ts } : new int[]{ wx - ts / 2, wy - ts / 2 };
    }

    /** An arrival spot name this map does not have yet. */
    String freeSpotName(String stem) {
        Set<String> used = new HashSet<>();
        for (Placed p : objects) if ("SpawnPoint".equals(p.type)) used.add(Things.spotName(p.block));
        String name = stem;
        for (int n = 2; used.contains(name); n++) name = stem + "_" + n;
        return name;
    }

    private static boolean onGrid(String type) {
        return "Monster".equals(type) || "Door".equals(type) || "SpawnPoint".equals(type) || Things.SECRETS.contains(type) && !"Note".equals(type);
    }

    private static final Set<String> BOXES = Set.of("IT_FightArea", "IT_Current", "IT_Bridge", "IT_CrackedWall", "IT_CrackedFloor", "IT_Waterfall");

    private static boolean drawsBox(EditorPanel.Item item) {
        return BOXES.contains(item.type()) || "MapTransition".equals(item.type()) || "Door".equals(item.type()) && "hidden".equals(item.value());
    }

    private void finishBox() {
        Rect r = boxRect(startX, startY, lastWorldX, lastWorldY);
        EditorPanel.Item item = panel.item(strokeTool);
        int ts = gp.tileSize;
        if (r.width < 8 || r.height < 8 || "IT_FightArea".equals(item.type()) && (r.width < ts * 3 || r.height < ts * 3)) {
            say("Too small: drag a bigger box");
            return;
        }
        if (item.type().startsWith("IT_Cracked") && (r.width > ts * 4 || r.height > ts * 4)) {
            say("Too big: 4 by 4 tiles at most");
            return;
        }
        String block = withStart(item.type(), Things.block(item, toMap(r.x), toMap(r.y), toMap(r.width), toMap(r.height), false));
        if ("IT_Bridge".equals(item.type())) block = TmxPatcher.withProperty(block, "from", null, startOf(r));
        if ("IT_CrackedWall".equals(item.type()) && isRock(r)) block = TmxPatcher.withProperty(block, "behind", null, "hole"); // there is no floor behind a hill
        selected = add(item, block);
        if (strokeTool == Tool.SECRET) {
            if ("IT_FightArea".equals(item.type())) say(Things.comingTo(block) + " come in. Take it by its rim");
            else if ("IT_CrackedFloor".equals(item.type())) say("Choose what is below it, in the menu");
            else if ("IT_Waterfall".equals(item.type())) say("Its lower edge is where the water comes down. The menu has a way behind it");
            else if ("IT_Current".equals(item.type())) say("Crates and barrels drift in it. Set the way it flows in the menu");
        } else if (selected != null) say("Now choose where it leads, in the menu");
    }

    /** All of it is the front of a hill or the wall of a room, made with the Cliffs tool. */
    private boolean isRock(Rect r) {
        int ts = gp.tileSize;
        for (int c = r.x / ts; c < (r.x + r.width) / ts; c++) for (int y = r.y / ts; y < (r.y + r.height) / ts; y++) {
            map.Cliffs.Cliff on = gp.cliffs == null ? null : gp.cliffs.under(c, y);
            if (on == null) return false;
        }
        return true;
    }

    /** The end of a bridge where its drawing began. */
    private String startOf(Rect r) {
        return r.width >= r.height ? lastWorldX >= startX ? "left" : "right" : lastWorldY >= startY ? "top" : "bottom";
    }

    private String bridgeKey = "";
    private map.Decks.Deck bridge;

    /** The high bridge that is being drawn or is chosen; null if there is none. */
    private map.Decks.Deck shownBridge() {
        Rect r;
        String from, end = "";
        if (action == Action.BOX && strokeTool == Tool.SECRET && "IT_Bridge".equals(panel.item(strokeTool).type())) {
            r = boxRect(startX, startY, lastWorldX, lastWorldY);
            from = startOf(r);
        } else if (selected != null && "IT_Bridge".equals(selected.type) && tool == Tool.SECRET) {
            r = shownBounds(selected);
            if (r == null) return null;
            from = Things.property(selected.block, "from");
            end = Things.property(selected.block, "end");
        } else return null;
        String key = r.x + " " + r.y + " " + r.width + " " + r.height + from + end + gp.cChecker.wallsVersion();
        if (!key.equals(bridgeKey)) {
            bridgeKey = key;
            bridge = r.width < gp.tileSize || r.height < gp.tileSize ? null : gp.eHandler.secrets.decks.wouldBe(new tile.IT_Bridge(gp, r.x, r.y, r.width, r.height, "", from, end));
        }
        return bridge;
    }

    /** Its box, also while it hangs at the mouse: it is not on the map then. Null if there is none. */
    private Rect shownBounds(Placed p) { return p != grabbed || p.isEvent() || grabbedLive == null ? p.bounds() : grabbedLive.artBounds(); }

    /** How high it and the two hills are, and what leads to the higher or lower one. */
    private void labelBridge() {
        map.Decks.Deck d = shownBridge();
        if (d == null) return;
        boolean known = d.hill0 > 0 && d.hill1 > 0;
        int starts = d.bridge.startsAt(), first = starts >= 0 ? starts : d.hill0 <= d.hill1 ? 0 : 1;
        int mx = d.box.x + d.box.width / 2, my = d.box.y + d.box.height / 2, out = gp.tileSize;
        for (int i = 0; i < 2; i++) {
            int h = i == 0 ? d.hill0 : d.hill1, dir = i == 0 ? -1 : 1;
            String s = (i == first ? "Start: " : "Hill: ") + (h > 0 ? h : "?");
            if (d.across) tagAt(s, i == 0 ? d.box.x - out : d.box.x + d.box.width + out, my, i == first ? GOLD : WAY);
            else tagAt(s, mx, i == 0 ? d.box.y - out / 2 : d.box.y + d.box.height + out, i == first ? GOLD : WAY);
        }
        String what = !known ? "Height ?: both ends count as equal" : "Bridge: " + d.height;
        if (d.lacksRoom) what += "  No room for a ladder";
        else if (d.end != null) what += switch (d.end.kind) {
            case WALL -> "  Wall";
            case ROLLED -> "  Rolled ladder " + (d.end.rise > 0 ? "up " : "down ") + Math.abs(d.end.rise);
            default -> "  Ladder " + (d.end.rise > 0 ? "up " : "down ") + Math.abs(d.end.rise);
        };
        tagAt(what, mx, my, d.lacksRoom || !known ? RED : GOLD);
    }

    private void tagAt(String s, int worldX, int worldY, Color c) {
        panel.tag(s, Math.round(sx(worldX) * gp.viewZoom), Math.round(sy(worldY) * gp.viewZoom), c);
    }

    /** The place of its ladder. */
    private void drawBridge(GdxRenderer g2) {
        map.Decks.Deck d = shownBridge();
        if (d == null || d.end == null || d.end.kind == map.DeckEnd.Kind.WALL) return;
        frame(g2, new Rect((d.end.across ? d.end.ropeX() : d.end.artX()) - 20, d.end.artTop(), 40, d.end.artFoot() - d.end.artTop()), GOLD);
    }

    /** The box of this drag; what the Secrets tool draws always covers whole tiles. */
    private Rect boxRect(int x0, int y0, int x1, int y1) { return wallRect(x0, y0, x1, y1, tool == Tool.SECRET ? gp.tileSize : 0); }

    private long monstersIn(Rect r) { return r == null ? 0 : objects.stream().filter(p -> "Monster".equals(p.type) && p.live != null && r.contains(p.live.getCenterX(), p.live.getCenterY())).count(); }

    /** Whether a tool deals with this thing. Hidden ones only with the tools that show them. */
    private static boolean reaches(Tool t, Placed p) {
        return t.types() == null ? t == Tool.HAND || !p.isHidden() : t.types().contains(p.type);
    }

    /**
     * The object whose picture is under this point. Where several overlap, the smallest wins, so
     * grass in front of a tree can still be reached; between equals, the one nearest the viewer.
     */
    private Placed thingAt(int wx, int wy, Tool with) {
        Placed best = null;
        Rect found = null;
        for (Placed p : objects) {
            Rect r = reaches(with, p) ? p.bounds() : null;
            if (r == null || !p.isAt(wx, wy)) continue;
            long area = (long) r.width * r.height, least = found == null ? 0 : (long) found.width * found.height;
            if (found == null || area < least || area == least && r.y > found.y) {
                best = p;
                found = r;
            }
        }
        return best;
    }

    private void sweepThings(int wx, int wy) {
        if (size() == 1) {
            Placed p = thingAt(wx, wy, strokeTool);
            if (p != null) remove(p);
            return;
        }
        double reach = (size() - 0.5) * gp.tileSize, half = gp.tileSize / 2.0;
        for (Placed p : new ArrayList<>(objects)) {
            if (p.live == null || !reaches(strokeTool, p)) continue;
            if (Math.hypot(p.live.worldX + half - wx, p.live.worldY + half - wy) <= reach) remove(p);
        }
    }

    private void remove(Placed p) { remove(stroke, p); }

    private String blockFor(EditorPanel.Item item, int worldX, int worldY, boolean free) {
        long size = Set.of("Chest", "Item", "Door", "Board", "SwordStone").contains(item.type()) || "HiddenChest".equals(item.type()) ? toMap(gp.tileSize) : 0;
        return Things.block(item, toMap(worldX), toMap(worldY), size, size, free);
    }

    // ── Moving ───────────────────────────────────────────────────────────────

    /** The element of {@link #grabbed}, as it would be if dropped at this point. */
    private String movedBlock(int wx, int wy) {
        int x = wx + grabDx, y = wy + grabDy, ts = gp.tileSize;
        // Crates and scattered plants already sit off the grid; snapping those would shift them.
        boolean crate = "Breakable".equals(grabbed.type), plant = "InteractiveTiles".equals(grabbed.group);
        boolean exact = free() && !"Monster".equals(grabbed.type) && (!Things.SECRETS.contains(grabbed.type) || "Note".equals(grabbed.type)) || crate || grabbed.block.contains("\"freePlace\"");
        if (!exact) {
            x = Math.round(x / (float) ts) * ts;
            y = Math.round(y / (float) ts) * ts;
        }
        x = clamp(x, 0, (gp.tileM.currentMapCols - 1) * ts);
        y = clamp(y, 0, (gp.tileM.currentMapRows - 1) * ts);
        return TmxPatcher.moved(grabbed.block, toMap(x), toMap(y), exact && plant && !crate);
    }

    private void finishMove() {
        boolean dragged = Math.hypot(lastWorldX - startX, lastWorldY - startY) >= 2;
        Placed old = grabbed, moved = dragged ? new Placed(movedBlock(lastWorldX, lastWorldY), old.type, old.value) : null;
        grabbed = null;
        if (moved == null || !spawn(moved)) { // put it back where it was
            if (old.isEvent() || "InteractiveTiles".equals(old.group)) {
                spawn(old);
            } else {
                sendHome(old, grabbedLive);
                putInWorld(old, grabbedLive);
            }
            return;
        }
        if (old.isEvent()) eventsStale = true;
        if (selected == old) selected = moved;
        objects.remove(old);
        objects.add(moved);
        stroke.removed.add(old);
        stroke.added.add(moved);
    }

    // ── Settings of one thing ────────────────────────────────────────────────

    /** Rows for the chosen thing; empty when none is chosen. */
    List<Setting> selectedSettings() {
        if (selected == null || stroke != null) return List.of();
        things.signals = signalsHere();
        return things.settings(selected.type, selected.block, selected.live, this::changeSelected, this::say);
    }

    /** The glove chooses these when it takes them: what a blow does to them can be set. */
    private static boolean canBeCut(Placed p) { return p != null && p.live instanceof tile.IT_GrassPatch; }

    /** What the chosen thing is called, or null when none is chosen. */
    String selectedName() {
        if (selected == null) return null;
        return switch (selected.type) {
            case "SpawnPoint" -> Things.spotName(selected.block).isEmpty() ? "Arrival spot" : Things.readable(Things.spotName(selected.block));
            case "MapTransition" -> "Walk through";
            case "Door" -> "hidden".equals(selected.value) ? "Press to enter" : "Visible door";
            case "Chest" -> "Chest";
            case "IT_FightArea" -> "Fight area: " + (monstersIn(shownBounds(selected)) + Things.comingTo(selected.block)) + " monsters";
            case "IT_PaintingPiece" -> "Painting piece " + Things.pieceOf(selected.block) + " of " + map.Secrets.PIECES;
            case "Board" -> "Wish board";
            case "IT_GrassPatch", "IT_Grass" -> tile.Plants.of("IT_Grass".equals(selected.type) ? "blades" : selected.value).name();
            case "HiddenChest", "Note", "SwordStone", "IT_Gate", "IT_InkWall", "IT_Lever", "IT_Plate", "IT_Statue", "IT_Target", "IT_Bridge", "IT_CrackedWall", "IT_CrackedFloor", "IT_ResetStone", "IT_Current", "IT_Lamp", "IT_Crystal",
                 "IT_Waterfall", "IT_Vine", "IT_BigLeaf", "IT_Bouncer", "IT_Animal", "IT_SunSpot" ->
                Things.secrets().stream().filter(i -> i.type().equals(selected.type)).findFirst().orElseThrow().label();
            default -> Things.readable(selected.value);
        };
    }

    /** Swap the chosen thing for the same one with other properties, as one step to undo. */
    private void changeSelected(String block) {
        Placed old = selected;
        if (old == null || block.equals(old.block)) return;
        String signal = Things.signalOf(old.type, block);
        if (!signal.isEmpty()) {
            lastSignal = signal;
            signalMap = gp.mapManager.currentMapId;
        }
        Edit e = new Edit();
        e.removed.add(old);
        e.added.add(new Placed(block, old.type, old.value));
        apply(e, true);
        finish(e);
    }

    /** True if the chosen exit leads to another map, so a spot to arrive at can be made there. */
    boolean canMakeSpot() {
        if (selected == null || !Things.isWay(selected.type, selected.block)) return false;
        String map = Things.destination(selected.type, selected.block);
        return !map.isEmpty() && !map.equals(gp.mapManager.currentMapId) && things.fileOf(map) != null;
    }

    boolean onErrand() { return errand != null; }

    /** Go to the map the chosen exit leads to, to click where the player should appear. */
    void startErrand() {
        if (!canMakeSpot() || !save()) return;
        String to = Things.destination(selected.type, selected.block);
        errand = new Errand(gp.mapManager.currentMapId, TmxPatcher.idOf(selected.block), gp.player.worldX, gp.player.worldY,
            gp.cameraWorldX, gp.cameraWorldY, gp.mapManager.retrySpawnCol, gp.mapManager.retrySpawnRow);
        travel(to);
        gp.cameraWorldX = gp.player.worldX;
        gp.cameraWorldY = gp.player.worldY;
    }

    private void finishErrand(int col, int row) {
        EditorPanel.Item spot = new EditorPanel.Item("Arrival spot", "SpawnPoint", null, "", false);
        String name = freeSpotName("from_" + errand.map);
        stroke = new Edit();
        add(spot, TmxPatcher.withProperty(blockFor(spot, col * gp.tileSize, row * gp.tileSize, false), "id", null, name));
        stroke = null;
        if (save()) comeBack(name);
    }

    private void comeBack(String spot) {
        Errand from = errand;
        errand = null;
        if (spot == null) endSession(); // leave without the spot, whatever was tried
        travel(from.map);
        gp.player.worldX = from.playerX;
        gp.player.worldY = from.playerY;
        gp.player.snapCamera();
        gp.mapManager.retrySpawnCol = from.retryCol;
        gp.mapManager.retrySpawnRow = from.retryRow;
        gp.cameraWorldX = from.cameraX;
        gp.cameraWorldY = from.cameraY;
        for (Placed p : objects) {
            if (!Things.isWay(p.type, p.block) || TmxPatcher.idOf(p.block) != from.exitId) continue;
            selected = p;
            break;
        }
        if (spot == null || selected == null) return;
        changeSelected(Things.arriveAt(selected.type, selected.block, spot));
        if (save()) say("Done: this exit now arrives there");
    }

    private void travel(String map) {
        endSession();
        gp.mapManager.changeMap(map, -1, -1);
        try {
            beginSession();
            panel.refreshItems(grounds);
            respawnObjects();
        } catch (IOException | RuntimeException e) { // update() will try again, and close the editor if it must
            endSession();
            e.printStackTrace(System.out);
        }
    }

    // ── Walls ────────────────────────────────────────────────────────────────

    double mapScale() { return (double) gp.tileSize / gp.tileM.getMapTileSize(); }
    long toMap(int world) { return Math.round(world / mapScale()); }

    /** The x or y an {@code <object>} element says, in world pixels. */
    int toWorld(String block, String axis) {
        try {
            return (int) (Double.parseDouble(TmxPatcher.parse(block).getAttribute(axis)) * mapScale());
        } catch (IOException | NumberFormatException e) {
            return 0;
        }
    }

    /** World rectangle between the two corners of a wall drag, grown outwards to the snap grid. */
    private Rect wallRect(int x0, int y0, int x1, int y1) { return wallRect(x0, y0, x1, y1, 0); }

    private Rect wallRect(int x0, int y0, int x1, int y1, int grid) {
        int step = grid > 0 ? grid : shiftDown() || wallSnap == 2 ? Math.max(1, (int) mapScale()) : gp.tileSize >> wallSnap;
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
        Placed p = thingAt(wx, wy, Tool.DROPPER);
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

    /** Stop working on the chosen thing. */
    void letGo() {
        stopTyping(true);
        selected = null;
    }

    void setTool(Tool next) {
        stopTyping(true);
        endStroke();
        panel.showTool();
        if (next == tool) return;
        nature.letGo();
        path.letGo();
        water.letGo();
        cliff.letGo();
        tool = next;
        selection.select(null);
        selected = null;
        panel.onToolChanged();
    }

    /** The current tool's settings, for the menu. */
    List<Setting> settings() {
        List<Setting> out = new ArrayList<>();
        if (tool == Tool.BROOM) {
            out.add(new Setting("Clean", BROOM_TARGETS[broomTarget], d -> broomTarget = Math.floorMod(broomTarget + d, 3)));
        }
        if (tool == Tool.NATURE) return nature.settings();
        if (tool == Tool.CLIFF) {
            if (cliffItem() != null) cliff.addSettings(out);
            return out;
        }
        if (tool == Tool.SELECT) out.add(new Setting("Layer", selection.layerName(), selection::stepLayer));
        if (tool == Tool.PATH && !grounds.isEmpty()) path.addSettings(out);
        else if (tool == Tool.WATER) { if (water.isHere()) water.addSettings(out); }
        else if (hasSize()) out.add(new Setting("Size", String.valueOf(size()), this::changeSize));
        if (amounts.containsKey(tool) && (size() > 1 || tool == Tool.BUCKET)) { // a single tile always gets its one object
            int i = amounts.get(tool);
            out.add(new Setting("Fill", AMOUNTS[i] + "%", d -> amounts.put(tool, clamp(i + d, 0, AMOUNTS.length - 1))));
        }
        if (tool.placesObjects() || tool == Tool.HAND || tool == Tool.PERSON || tool == Tool.CHEST) {
            out.add(new Setting("Snap", snap ? "Grid" : "Free", d -> snap = !snap));
        }
        if (tool == Tool.MONSTER) out.add(new Setting("Group", group == 1 ? "one" : group + " at once", d -> group = clamp(group + d, 1, 4)));
        if (tool == Tool.WALL || tool == Tool.DOOR) {
            out.add(new Setting("Snap", WALL_SNAPS[wallSnap], d -> wallSnap = Math.floorMod(wallSnap + d, 3)));
        }
        if (tool.paintsTiles() || tool == Tool.PATH && !grounds.isEmpty()) {
            int n = gp.tileM.layerNames.size();
            out.add(new Setting("Layer", chosenLayer < 0 ? "Auto" : gp.tileM.layerNames.get(chosenLayer), d -> {
                chosenLayer = Math.floorMod(chosenLayer + 1 + d, n + 1) - 1;
                fillKey = "";
            }));
        }
        return out;
    }

    private boolean hasSize() {
        return tool == Tool.BRUSH || tool == Tool.PATH || tool == Tool.WATER || tool == Tool.CLIFF || tool.placesObjects() || tool == Tool.BROOM && broomTarget != 2;
    }

    private void changeSize(int dir) {
        if (line() != null) line().widen(dir);
        else if (tool == Tool.CLIFF) cliff.widen(dir);
        else sizes.put(tool, clamp(size() + dir, 1, MAX_SIZE));
    }

    /** Where the tool's work goes, when that is not obvious from looking. */
    String targetText() {
        if (tool == Tool.NATURE) return nature.look.title;
        if (tool == Tool.WATER) return nature.isShowing() ? "R: other plants" : water.isHere() ? water.help() : null;
        if (tool == Tool.PATH && path.isDrawing()) return path.help();
        if (tool == Tool.CLIFF) return cliff.target();
        return tool.paintsTiles() || tool == Tool.PATH && !grounds.isEmpty() ? "On: " + gp.tileM.layerNames.get(layer()) : null;
    }

    String status() { return statusTimer > 0 ? status : null; }

    // ── Writing ──────────────────────────────────────────────────────────────

    public boolean isTyping() { return active && (typing != null || panel.finder.isTyping()); }
    boolean isWriting() { return typing != null; }
    String typed() { return typing.toString(); }
    String question() { return question; }
    String questionHint() { return questionHint; }

    /** Let the user write something; this gets it, without spaces around it, unless they cancel. */
    void ask(String question, String hint, String start, java.util.function.Consumer<String> answer) {
        stopTyping(true);
        this.question = question;
        this.questionHint = hint;
        this.answer = answer;
        typing = new StringBuilder(start);
    }

    /** Give the chosen part a name and keep it for all maps. */
    void keepStamp() {
        Clip c = selection.toKeep();
        if (c != null) ask("A name for this stamp", "Enter: keep it   Esc: cancel", "", name -> { if (!name.isEmpty()) stamps.keep(name, c); });
    }

    public void type(char c) {
        if (typing == null) panel.finder.type(c);
        else if (c == '\b') typing.setLength(Math.max(0, typing.length() - 1));
        else if (c >= ' ' && c != 127 && typing.length() < 600) typing.append(c);
    }

    private void stopTyping(boolean keep) {
        if (typing == null) return;
        String text = typing.toString().trim();
        typing = null;
        if (keep) answer.accept(text);
    }

    // ── Keys and wheel ───────────────────────────────────────────────────────

    public void handleKey(int code, boolean ctrl) {
        if (rescue != null) {
            if (code == Input.Keys.ENTER || code == Input.Keys.NUMPAD_ENTER) answerRescue(true);
            if (code == Input.Keys.FORWARD_DEL) answerRescue(false);
            if (code == Input.Keys.ESCAPE) rescue = null; // asked again next time
            return;
        }
        if (typing != null) {
            if (code == Input.Keys.ENTER || code == Input.Keys.NUMPAD_ENTER) stopTyping(true);
            if (code == Input.Keys.ESCAPE) stopTyping(false);
            return;
        }
        if (panel.finder.isTyping()) {
            if (code == Input.Keys.ENTER || code == Input.Keys.NUMPAD_ENTER) panel.finder.takeFirst();
            if (code == Input.Keys.ESCAPE) panel.showTool();
            return;
        }
        if (helpOpen) {
            helpOpen = false;
            return;
        }
        switch (code) {
            case Input.Keys.EQUALS, Input.Keys.PLUS, Input.Keys.NUMPAD_ADD -> { zoomBy(1); return; }
            case Input.Keys.MINUS, Input.Keys.NUMPAD_SUBTRACT -> { zoomBy(-1); return; }
            case Input.Keys.NUM_0, Input.Keys.NUMPAD_0 -> { resetZoom(); return; }
            default -> { }
        }
        if (errand != null) {
            if (code == Input.Keys.ESCAPE) comeBack(null);
            if (code == Input.Keys.L) fullBright = !fullBright;
            return;
        }
        if (ctrl) {
            switch (code) {
                case Input.Keys.E -> close();
                case Input.Keys.S -> save();
                case Input.Keys.Z -> { if (line() != null && line().isDrawing()) line().takeBack(); else if (cliff.isDrawing()) cliff.takeBack(); else if (shiftDown()) redo(); else undo(); }
                case Input.Keys.Y -> redo();
                case Input.Keys.C -> { if (stroke == null) selection.copyBox(); }
                case Input.Keys.X -> { if (stroke == null) selection.cut(); }
                case Input.Keys.V -> {
                    if (stroke != null) break;
                    if (selection.canPaste()) setTool(Tool.SELECT);
                    selection.paste();
                }
                case Input.Keys.R -> {
                    endSession(); // forget the edits, so the reload is not blocked
                    gp.reloadCurrentMapDebug();
                    say("Reloaded, unsaved edits discarded");
                }
                default -> { }
            }
            return;
        }
        if (line() != null && line().isDrawing()) {
            switch (code) {
                case Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER -> { line().keep(); return; }
                case Input.Keys.BACKSPACE -> { line().takeBack(); return; }
                case Input.Keys.ESCAPE -> { line().letGo(); return; }
                default -> { }
            }
        }
        if (tool == Tool.CLIFF && cliff.isDrawing()) {
            switch (code) {
                case Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER -> { cliff.keep(); return; }
                case Input.Keys.BACKSPACE -> { cliff.takeBack(); return; }
                default -> { }
            }
        }
        if ((tool == Tool.NATURE || tool == Tool.WATER) && nature.isShowing() && stroke == null) {
            switch (code) {
                case Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER -> { nature.keep(); return; }
                case Input.Keys.R -> { nature.other(); return; }
                case Input.Keys.ESCAPE -> { nature.letGo(); return; }
                default -> { }
            }
        }
        Tool wanted = Tool.byKey(code);
        if (wanted != null) {
            setTool(wanted);
            return;
        }
        switch (code) {
            case Input.Keys.ESCAPE -> {
                if (selected != null) letGo();
                else if (tool == Tool.CLIFF && cliff.letGo() || tool == Tool.WATER && water.letGo()) return;
                else if (!panel.showTool() && !selection.letGo()) close();
            }
            case Input.Keys.F -> panel.find();
            case Input.Keys.Y -> panel.toggleLayers();
            case Input.Keys.O -> panel.toggleMap();
            case Input.Keys.F5 -> playFromHere();
            case Input.Keys.T -> seeThrough = !seeThrough;
            case Input.Keys.F1 -> helpOpen = true;
            case Input.Keys.X -> { if (stroke == null) selection.turn(); }
            case Input.Keys.FORWARD_DEL -> { if (stroke == null) { if (tool == Tool.WATER) water.delete(); else selection.delete(); } }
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
        } else if ((tool == Tool.NATURE || tool == Tool.WATER) && nature.isShowing() && !ctrlDown()) {
            nature.thicker(-dir);
        } else if (tool == Tool.NATURE && nature.brushes() && errand == null && !ctrlDown()) {
            nature.widen(-dir);
        } else if (tool == Tool.CLIFF && shiftDown() && !ctrlDown() && stroke == null) {
            cliff.higher(-dir);
        } else if (hasSize() && errand == null && !ctrlDown()) {
            changeSize(-dir);
        } else {
            zoomBy(-dir);
        }
    }

    private static boolean isDown(int key) { return Gdx.input != null && Gdx.input.isKeyPressed(key); }
    private static int held(int key, int alt) { return isDown(key) || isDown(alt) ? 1 : 0; }
    static boolean shiftDown() { return isDown(Input.Keys.SHIFT_LEFT) || isDown(Input.Keys.SHIFT_RIGHT); }
    static boolean ctrlDown() { return isDown(Input.Keys.CONTROL_LEFT) || isDown(Input.Keys.CONTROL_RIGHT); }
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    public void say(String msg) {
        status = msg;
        statusTimer = 180;
    }

    /** A click keeps what has grown, a drag fills another box. */
    private void finishGrow() {
        boolean click = Math.hypot(lastWorldX - startX, lastWorldY - startY) < gp.tileSize / 2.0;
        if (click && strokeWithLeft && nature.isIn(cell(startX), cell(startY))) {
            nature.startPainting(false);
            nature.keep();
            return;
        }
        if (nature.brushes()) {
            nature.endPainting();
            return;
        }
        Rect r = wallRect(startX, startY, lastWorldX, lastWorldY, gp.tileSize);
        int ts = gp.tileSize;
        if (r.width < ts * 2 || r.height < ts * 2) say("Drag a bigger box");
        else nature.fill(new Rect(r.x / ts, r.y / ts, r.width / ts, r.height / ts));
    }

    List<Terrain.Ground> grounds() { return grounds; }

    /** What a new path could be made of, or null if this map has nothing for it. */
    Terrain.Ground findPathGround() {
        for (String word : new String[] { "path", "dirt", "road", "sand", "gravel", "mud" }) {
            for (Terrain.Ground g : grounds) if (g.name().toLowerCase().contains(word) && !g.name().contains("(")) return g;
        }
        return null;
    }

    /** Where it goes: the layer it already lies on, but never the main ground, which would get holes at its edges. */
    int findPathLayer(Terrain.Ground g) {
        int l = busiestLayer(g.points()::containsKey), ground = mainLayer(), n = gp.tileM.layerNames.size();
        if (l >= 0 && l != ground) return l;
        for (String word : new String[] { "path", "dirt", "mud", "spot", "detail" }) {
            for (l = ground + 1; l < n; l++) if (gp.tileM.layerNames.get(l).toLowerCase().contains(word)) return l;
        }
        return Math.min(ground + 1, n - 1);
    }

    /** Where one arrives on this map without coming from an exit, or null. */
    Rect startSpot() {
        int c = gp.mapManager.defaultSpawnCol, r = gp.mapManager.defaultSpawnRow, ts = gp.tileSize;
        return c < 0 || r < 0 ? null : new Rect(c * ts, r * ts, ts, ts);
    }

    /** The element for one more of these at this spot, in world pixels. */
    String blockAt(EditorPanel.Item item, int worldX, int worldY, boolean free) { return blockFor(item, worldX, worldY, free); }

    /** Whether this one stands before the mouse while one wants to see what is behind. */
    public boolean seesThrough(Entity e) {
        if (!active || gp.tileM.seeRadius == 0 || !(e instanceof tile.IT_Prop)) return false;
        Rect r = e.artBounds();
        int room = gp.tileSize / 2;
        return new Rect(r.x - room, r.y - room, r.width + room * 2, r.height + room * 2).contains(gp.tileM.seeX, gp.tileM.seeY);
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    // From the mouse to the world, and from the world to where drawWorld puts it. Those two only differ
    // by the zoom: everything in drawWorld is in world pixels, which are then enlarged together.
    private int worldX(int screenX) { return (int) Math.floor(screenX / gp.viewZoom) + gp.viewLeft(); }
    private int worldY(int screenY) { return (int) Math.floor(screenY / gp.viewZoom) + gp.viewTop(); }
    int sx(int worldX) { return worldX - gp.viewLeft(); }
    int sy(int worldY) { return worldY - gp.viewTop(); }

    /** Width of a line that should look this thick on screen at any zoom. */
    int line(int screenPixels) { return Math.max(1, (int) Math.ceil(screenPixels / gp.viewZoom)); }

    private void setGhost(String group, String block) {
        if (block.equals(ghostBlock) && (ghost == null) == block.isEmpty()) return;
        ghostBlock = block;
        ghost = block.isEmpty() ? null : build(group, block);
    }

    private void updateGhost(int wx, int wy, boolean overMenu) {
        int ts = gp.tileSize;
        if (action == Action.MOVE && !"InteractiveTiles".equals(grabbed.group)) {
            ghostBlock = "";
            ghost = grabbedLive; // the thing itself follows the mouse; exits have none, only their box
            int[] at = movedTo(wx, wy);
            if (ghost != null) {
                ghost.worldX = at[0];
                ghost.worldY = at[1];
            }
        } else if (action == Action.MOVE) {
            setGhost(grabbed.group, movedBlock(wx, wy));
        } else if (tool.placesSingles()) {
            EditorPanel.Item item = panel.item(tool);
            if (overMenu || stroke != null || Things.groupOf(item.type()).equals("Events") || drawsBox(item) || thingAt(wx, wy, tool) != null) {
                setGhost("", "");
                return;
            }
            setGhost(Things.groupOf(item.type()), blockFor(item, 0, 0, false)); // made once, then only moved: people take long to make
            if (ghost == null) return;
            int[] at = singleSpot(item, wx, wy);
            ghost.worldX = at[0];
            ghost.worldY = at[1];
        } else if (!tool.placesObjects() || overMenu || size() > 1 || stroke != null && action != Action.PLACE) {
            setGhost("", "");
        } else if (free()) {
            setGhost("InteractiveTiles", blockFor(panel.item(tool), wx - ts / 2, wy - ts / 2, true));
        } else {
            setGhost("InteractiveTiles", blockFor(panel.item(tool), cell(wx) * ts, cell(wy) * ts, false));
        }
    }

    /** Where a drag would put the grabbed thing, in world pixels. */
    private int[] movedTo(int wx, int wy) {
        String b = movedBlock(wx, wy);
        return new int[]{ toWorld(b, "x"), toWorld(b, "y") };
    }

    public void drawMenu(GdxRenderer g2) { panel.draw(g2); }

    /** Over everything while testing. */
    public void drawTest(GdxRenderer g2) { if (trial.isRunning()) trial.draw(g2); }

    /** Grid, boxes and previews on the map itself; zoomed along with it. */
    public void drawWorld(GdxRenderer g2) {
        g2.setAlpha(1f);
        int mx = gp.mouseH.gameX, my = gp.mouseH.gameY;
        if (sessionIsCurrent()) {
            if (showGrid) drawGrid(g2);
            if (errand != null) {
                drawMarkers(g2);
                int c = cell(worldX(mx)), r = cell(worldY(my)), ts = gp.tileSize;
                if (inMap(c, r)) frame(g2, new Rect(c * ts, r * ts, ts, ts), GOLD);
                return;
            }
            if (tool == Tool.DOOR || tool == Tool.HAND || tool == Tool.SECRET) drawMarkers(g2);
            if (tool == Tool.SECRET) drawSignals(g2);
            if (selected != null && selected.bounds() != null && action == null) frame(g2, selected.bounds(), Color.WHITE);
            if (tool == Tool.WALL || tool == Tool.BROOM && broomTarget == 2) {
                for (Wall w : walls) drawWall(g2, w);
            }
            nature.draw(g2);
            if (line() != null && !(tool == Tool.WATER && nature.isShowing())) line().draw(g2, worldX(mx), worldY(my), stroke != null || !panel.ui.covers(mx, my), action == Action.UNGROUND, stroke != null);
            if (tool == Tool.CLIFF) cliff.draw(g2, worldX(mx), worldY(my), stroke != null || !panel.ui.covers(mx, my), stroke != null);
            if (tool == Tool.SELECT) {
                selection.draw(g2, worldX(mx), worldY(my), !panel.ui.covers(mx, my), action == Action.MOVE_PART ? new int[] { lastWorldX - startX, lastWorldY - startY } : null);
            }
            if (stroke != null || !panel.ui.covers(mx, my)) {
                drawCursor(g2, worldX(mx), worldY(my));
            }
        }
    }

    /** The icon the mouse pointer should look like: what it would do here. Null for the plain pointer. */
    public String cursor() {
        if (!active || stroke == null && panel.ui.covers(gp.mouseH.gameX, gp.mouseH.gameY)) return null;
        if (errand != null) return "spot";
        if (action != null) {
            switch (action) {
                case SWEEP_THINGS, SWEEP_TILES, SWEEP_WALLS, UNGROUND -> { return Tool.BROOM.icon; }
                case MOVE, MOVE_PART -> { return "grab"; }
                default -> { }
            }
        }
        if (tool == Tool.SELECT && !selection.isPasting() && selection.isIn(worldX(gp.mouseH.gameX), worldY(gp.mouseH.gameY))) return Tool.HAND.icon;
        return tool == Tool.DOOR ? EditorPanel.wayIcon(panel.item(tool)) : tool.icon;
    }

    private void drawGrid(GdxRenderer g2) {
        int ts = gp.tileSize;
        int left = Math.max(0, sx(0)), right = Math.min(gp.screenWidth, sx(gp.tileM.currentMapCols * ts));
        int top = Math.max(0, sy(0)), bottom = Math.min(gp.screenHeight, sy(gp.tileM.currentMapRows * ts));
        int t = line(2);
        g2.setColor(GRID);
        for (int x = left + Math.floorMod(sx(0) - left, ts); x <= right; x += ts) g2.fillRect(x - t / 2, top, t, bottom - top);
        for (int y = top + Math.floorMod(sy(0) - top, ts); y <= bottom; y += ts) g2.fillRect(left, y - t / 2, right - left, t);
    }

    /** Exits and arrival spots are invisible in the game: a box for each. */
    private void drawMarkers(GdxRenderer g2) {
        drawThrows(g2);
        for (Placed p : objects) {
            Rect r = isMarked(p) ? p.bounds() : null;
            if (r == null) continue;
            if (Things.isArea(p.type)) {
                Color c = "IT_Current".equals(p.type) ? WAY : signalColor(Things.signalOf(p.type, p.block));
                g2.setColor(c);
                g2.setAlpha(0.13f);
                g2.fillRect(sx(r.x), sy(r.y), r.width, r.height);
                g2.setAlpha(1f);
                frame(g2, r, c);
                String who = "IT_FightArea".equals(p.type) ? Things.property(p.block, "monster") : "";
                if (!who.isEmpty()) panel.drawMonster(g2, who, sx(r.x + r.width / 2), sy(r.y + r.height / 2));
                continue;
            }
            boolean spot = "SpawnPoint".equals(p.type);
            g2.setColor(spot ? SPOT_FILL : WAY_FILL);
            g2.fillRect(sx(r.x), sy(r.y), r.width, r.height);
            frame(g2, r, spot ? SPOT : WAY);
        }
    }

    /** Where the bouncy mushrooms throw to; red: nobody could stand there. */
    private void drawThrows(GdxRenderer g2) {
        if (tool != Tool.SECRET || errand != null) return;
        for (Placed p : objects) {
            if (p == grabbed || !(p.live instanceof tile.IT_Bouncer b)) continue;
            Rect to = b.landing();
            Color c = b.hasRoom() ? WAY : RED;
            dotted(g2, b.worldX + gp.tileSize / 2, b.worldY + gp.tileSize / 2, to.x + to.width / 2, to.y + to.height / 2, c);
            frame(g2, to, c);
        }
    }

    /** Whether the current tool shows this as a box. */
    private boolean isMarked(Placed p) {
        if (!p.isHidden() || p == grabbed) return false;
        boolean fight = Things.isArea(p.type);
        return errand != null || tool == Tool.DOOR ? !fight : tool != Tool.SECRET || fight;
    }

    private static Color signalColor(String signal) {
        if (signal.isEmpty()) return PixelUi.DIM;
        char c = signal.charAt(0);
        return SIGNALS[signal.length() == 1 && c >= '1' && c <= '9' ? c - '1' : Math.floorMod(signal.hashCode(), SIGNALS.length)];
    }

    /** A dotted line from everything that sends a signal to everything that waits for it. */
    private void drawSignals(GdxRenderer g2) {
        for (Placed from : objects) {
            String signal = Things.signalOf(from.type, from.block);
            Rect a = signal.isEmpty() || !Things.sendsSignal(from.type) ? null : from.bounds();
            if (a == null) continue;
            for (Placed to : objects) {
                Rect b = Things.sendsSignal(to.type) || !signal.equals(Things.signalOf(to.type, to.block)) ? null : to.bounds();
                if (b != null) dotted(g2, a.x + a.width / 2, a.y + a.height / 2, b.x + b.width / 2, b.y + b.height / 2, signalColor(signal));
            }
        }
    }

    /** The dots walk the way the signal goes. */
    private void dotted(GdxRenderer g2, int x0, int y0, int x1, int y1, Color c) {
        double far = Math.hypot(x1 - x0, y1 - y0);
        int size = line(6), step = line(16), edge = line(2);
        for (double d = gp.ticks() / 3 * edge % step; d < far; d += step) {
            int x = sx((int) (x0 + (x1 - x0) * d / far)) - size / 2, y = sy((int) (y0 + (y1 - y0) * d / far)) - size / 2;
            if (x < -size || y < -size || x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom) continue;
            g2.setColor(PixelUi.INK);
            g2.fillRect(x - edge, y - edge, size + edge * 2, size + edge * 2);
            g2.setColor(c);
            g2.fillRect(x, y, size, size);
        }
    }

    /** The number of its signal over each thing. */
    private void labelSignals() {
        for (Placed p : objects) {
            String signal = Things.signalOf(p.type, p.block);
            Rect r = signal.isEmpty() || p == grabbed ? null : p.bounds();
            if (r == null) continue;
            int x = Math.round((sx(r.x) + r.width / 2) * gp.viewZoom), y = Math.round(sy(r.y) * gp.viewZoom), order = Things.orderOf(p.block);
            if (x < 0 || y < 0 || x > gp.screenWidth || y > gp.screenHeight) continue;
            panel.tag("IT_Lever".equals(p.type) && order > 0 ? signal + "-" + order : signal, x, y, signalColor(signal));
        }
    }

    /** What is written on those boxes; the menu calls this, as it has the pixel font. */
    void labelMarkers() {
        if (errand == null && tool == Tool.SECRET) {
            labelSignals();
            for (Placed p : objects) {
                Rect r = p == grabbed ? null : p.bounds();
                if (r == null) continue;
                if ("IT_FightArea".equals(p.type) && Things.comingTo(p.block) > 0) {
                    int waves = Things.wavesOf(p.block);
                    tagAt(Things.comingTo(p.block) / waves + " come" + (waves > 1 ? ", " + waves + " times" : ""), r.x + r.width / 2, r.y + r.height / 2 + gp.tileSize, GOLD);
                } else if (!Things.isWay(p.type) && Things.isWay(p.type, p.block)) {
                    String to = Things.destination(p.type, p.block);
                    tagAt(to.isEmpty() ? "To: ?" : "To: " + things.mapLabel(to), r.x + r.width / 2, r.y + r.height + gp.tileSize / 4, to.isEmpty() ? RED : WAY);
                }
            }
        }
        if (errand == null) labelBridge();
        if (errand == null && tool != Tool.DOOR && tool != Tool.HAND) return;
        for (Placed p : objects) {
            Rect r = isMarked(p) && !Things.isArea(p.type) ? p.bounds() : null;
            if (r == null) continue;
            int x = Math.round((sx(r.x) + r.width / 2) * gp.viewZoom), y = Math.round(sy(r.y) * gp.viewZoom);
            if (x < 0 || y < 0 || x > gp.screenWidth || y > gp.screenHeight) continue;
            boolean spot = "SpawnPoint".equals(p.type);
            String map = spot ? "" : Things.destination(p.type, p.block);
            String text = spot ? Things.readable(Things.spotName(p.block)) : map.isEmpty() ? "To: ?" : "To: " + things.mapLabel(map);
            if (!text.isEmpty()) panel.tag(text, x, y, spot ? SPOT : WAY);
        }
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

    void frame(GdxRenderer g2, Rect r, Color c) {
        EditorPanel.frame(g2, sx(r.x), sy(r.y), r.width, r.height, line(2), c);
    }

    /** Preview of what a click here would do. */
    private void drawCursor(GdxRenderer g2, int wx, int wy) {
        drawBridge(g2);
        if (ghost != null) {
            g2.setAlpha(action == Action.MOVE ? 0.85f : 0.6f);
            if (ghost instanceof tile.IT_Bridge b) b.drawFlat(g2);
            else ghost.draw(g2);
            g2.setAlpha(1f);
            if (ghost instanceof tile.IT_LilyPad && !tile.IT_LilyPad.floats(gp, ghost.worldX, ghost.worldY)) {
                Rect r = ghost.artBounds();
                g2.setAlpha(1f);
                g2.setColor(RED_FILL);
                g2.fillRect(sx(r.x), sy(r.y), r.width, r.height);
                frame(g2, r, RED);
            }
            g2.setAlpha(1f);
        }
        Action now = action != null ? action : actionFor(true);
        int ts = gp.tileSize;
        if (action == null && tool.placesSingles()) {
            Placed p = thingAt(wx, wy, tool);
            if (p != null) { // a click chooses it instead of placing another
                if (p != selected) frame(g2, p.bounds(), GOLD);
                return;
            }
        }
        if (now == null) { // dropper
            Placed p = thingAt(wx, wy, tool);
            if (p != null) frame(g2, p.bounds(), GOLD);
            else if (inMap(cell(wx), cell(wy))) frame(g2, new Rect(cell(wx) * ts, cell(wy) * ts, ts, ts), GOLD);
            return;
        }
        switch (now) {
            case MOVE -> {
                Placed p = action == null ? thingAt(wx, wy, tool) : null;
                if (p != null) frame(g2, p.bounds(), GOLD);
                if (action != null && grabbed.isHidden()) {
                    int[] at = movedTo(wx, wy);
                    Rect r = areaOf(grabbed.block);
                    frame(g2, new Rect(r.x + at[0] - toWorld(grabbed.block, "x"), r.y + at[1] - toWorld(grabbed.block, "y"), r.width, r.height), GOLD);
                }
            }
            case BOX -> {
                Rect r = action == null ? boxRect(wx, wy, wx, wy) : boxRect(startX, startY, wx, wy);
                g2.setColor(WAY_FILL);
                g2.fillRect(sx(r.x), sy(r.y), r.width, r.height);
                if (r.width > 4 && r.height > 4) frame(g2, r, WAY);
            }
            case GROUND, UNGROUND, CLIFF -> { } // these tools draw themselves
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
                    Placed p = thingAt(wx, wy, action == null ? tool : strokeTool);
                    if (p != null) frame(g2, p.bounds(), RED);
                }
            }
            case PLACE -> {
                if (size() > 1) outline(g2, brushCells(wx, wy), 0, 0, GOLD, GOLD_FILL);
                else if (!free() && inMap(cell(wx), cell(wy))) {
                    frame(g2, new Rect(cell(wx) * ts, cell(wy) * ts, ts, ts), GOLD);
                }
            }
            case PAINT, FILL, SWEEP_TILES -> drawTileCursor(g2, wx, wy, now);
            case SELECT -> {
                if (action != null) frame(g2, wallRect(startX, startY, wx, wy, ts), GOLD);
                else if (!selection.isPasting() && !selection.isIn(wx, wy) && inMap(cell(wx), cell(wy))) frame(g2, new Rect(cell(wx) * ts, cell(wy) * ts, ts, ts), GOLD);
            }
            case GROW -> {
                if (nature.brushes()) {
                    if (action != null || !nature.isIn(cell(wx), cell(wy))) outline(g2, nature.brush(wx, wy), 0, 0, action != null && !strokeWithLeft ? RED : GOLD, PathTool.CLEAR);
                } else if (action != null) frame(g2, wallRect(startX, startY, wx, wy, ts), GOLD);
                else if (!nature.isIn(cell(wx), cell(wy)) && inMap(cell(wx), cell(wy))) frame(g2, new Rect(cell(wx) * ts, cell(wy) * ts, ts, ts), GOLD);
            }
            case MOVE_PART -> { } // the selection draws itself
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
            long[][] stamp = panel.isRandom() ? new long[][]{ { panel.tile() } } : panel.stamp();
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
    void outline(GdxRenderer g2, List<int[]> cells, int ox, int oy, Color line, Color fill) {
        Set<Long> inside = new HashSet<>();
        for (int[] c : cells) inside.add(cellKey(0, c[0], c[1] + 1)); // +1 keeps the row above 0 valid
        int ts = gp.tileSize, t = line(4);
        for (int[] c : cells) {
            int x = sx(c[0] * ts + ox), y = sy(c[1] * ts + oy);
            if (x + ts < 0 || y + ts < 0 || x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom) continue;
            g2.setColor(fill);
            g2.fillRect(x, y, ts, ts);
            g2.setColor(line);
            if (!inside.contains(cellKey(0, c[0], c[1]))) g2.fillRect(x, y, ts, t);
            if (!inside.contains(cellKey(0, c[0], c[1] + 2))) g2.fillRect(x, y + ts - t, ts, t);
            if (c[0] <= 0 || !inside.contains(cellKey(0, c[0] - 1, c[1] + 1))) g2.fillRect(x, y, t, ts);
            if (!inside.contains(cellKey(0, c[0] + 1, c[1] + 1))) g2.fillRect(x + ts - t, y, t, ts);
        }
    }
}
