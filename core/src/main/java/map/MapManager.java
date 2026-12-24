package map;

import java.util.HashMap;
import java.util.Map;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import entity.Entity;
import main.GamePanel;
import tile.interactiveTile;
import util.ResourceCache;

/**
 * Manages map registry, map transitions, and per-map entity persistence.
 * Extracted from GamePanel to reduce god-class complexity.
 */
public class MapManager {

    private final GamePanel gp;

    // Map registry: id -> tmx path
    public Map<String, String> mapRegistry = new HashMap<>();

    // Track which map is currently active (matches a key in mapRegistry)
    public String currentMapId = "awakening_cave";

    public String nextMapId;
    public int nextCol;
    public int nextRow;

    public String previousMapId = "awakening_cave";
    public int previousTriggerCol = 24;
    public int previousTriggerRow = 15;

    public int doorEntryCol = -1;
    public int doorEntryRow = -1;

    // MAP PROPERTIES (loaded from Tiled map-level <properties> block)
    public String currentMapDisplayName = "";
    public int defaultSpawnCol = -1;
    public int defaultSpawnRow = -1;
    /** True once a SpawnPoint with newGame=true has been registered for the current map load. */
    public boolean hasNewGameSpawn = false;
    public gfx.Color mapBackgroundColor = gfx.Color.BLACK;
    /** The song of this map, or of the last one that had one. */
    public int song = -1;
    /** Named spawn point to resolve after map loads. */
    public String nextSpawnId = "";
    /** Message to display once after the player spawns on this map (from dialogueTrigger TMX property). */
    public String pendingDialogueTrigger = "";
    /** How long (in frames) the spawn dialogue message stays on screen. Default 300. */
    public int pendingDialogueTriggerDuration = 300;
    /** Act title card text to show on map entry (from actTitle TMX property). */
    public String pendingActTitle = "";
    /** When true, the pending actTitle is only shown during the New Game cutscene, never on normal map transitions. */
    public boolean pendingActTitleNewGameOnly = false;
    /** Map IDs whose actTitle has already been shown this run, never shown again until New Game. */
    public final java.util.Set<String> shownActTitles = new java.util.HashSet<>();

    /** Spawn position to use when retrying after death (set on every map transition). */
    public int retrySpawnCol = -1;
    public int retrySpawnRow = -1;

    public boolean loadingGame = false;

    private final Map<String, Entity[]> savedObjects = new HashMap<>();
    private final Map<String, Entity[]> savedNPCs = new HashMap<>();
    private final Map<String, Entity[]> savedMonsters = new HashMap<>();
    private final Map<String, interactiveTile[]> savedITiles = new HashMap<>();

    public MapManager(GamePanel gp) {
        this.gp = gp;
    }

    public void registerMap(String id, String tmxPath) {
        mapRegistry.put(id, tmxPath);
    }

    /**
     * Like {@link #registerMap} but returns whatever the id previously mapped to (or null),
     * so a caller that's temporarily overriding an id, e.g. multiplayer streaming a server map
     * over a single-player id, can put the original back afterward.
     */
    public String registerMapReturningPrevious(String id, String tmxPath) {
        return mapRegistry.put(id, tmxPath);
    }

    /** Restore a registry entry, or remove it if {@code previousTmxPath} is null. */
    public void restoreMapRegistryEntry(String id, String previousTmxPath) {
        if (previousTmxPath != null) {
            mapRegistry.put(id, previousTmxPath);
        } else {
            mapRegistry.remove(id);
        }
    }

    /**
     * Auto-discover all .tmx map files in /res/maps/ and register them.
     * Map ID = filename without extension, lowercased (e.g. "Awakening_Cave.tmx" → "awakening_cave").
     * If the TMX has a map-level "mapId" property, that overrides the filename-derived ID.
     */
    public void discoverMaps() {
        mapRegistry.clear();
        String mapsDir = "/res/maps/";
        try {
            // Dev mode: scan the live source folder first so newly added maps show up
            // without a rebuild (matches ResourceCache's dev-source live-reload).
            java.io.File devSourceDir = ResourceCache.getDevSourceDir();
            if (devSourceDir != null) {
                java.io.File dir = new java.io.File(devSourceDir, mapsDir);
                java.io.File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".tmx"));
                if (files != null) {
                    for (java.io.File f : files) {
                        String tmxPath = mapsDir + f.getName();
                        String id = deriveMapId(f.getName(), tmxPath);
                        mapRegistry.put(id, tmxPath);
                    }
                }
            }

            // Packaged/runtime: libGDX's FileHandle.list() works uniformly across the desktop
            // (jar or filesystem classpath) and Android (APK asset) backends, unlike
            // Class.getResource()/URL, which returns null for Android's opaque asset scheme.
            if (mapRegistry.isEmpty()) {
                com.badlogic.gdx.files.FileHandle dir = com.badlogic.gdx.Gdx.files.internal(mapsDir.substring(1));
                if (dir.exists() && dir.isDirectory()) {
                    for (com.badlogic.gdx.files.FileHandle f : dir.list()) {
                        if (!f.extension().equalsIgnoreCase("tmx")) continue;
                        String tmxPath = mapsDir + f.name();
                        String id = deriveMapId(f.name(), tmxPath);
                        mapRegistry.put(id, tmxPath);
                    }
                }
            }

            // Classpath fallback. Gdx.files.internal() resolves against the working directory, which
            // finds nothing when the assets are only on the classpath, the case for any process
            // launched outside the packaged layout, notably the headless authoritative server
            // (main.HeadlessGame). ResourceCache.resolve() already falls back this way for single
            // files; discovery needs the same, but a classpath FileHandle cannot be list()ed, so
            // enumerate through the classloader, which works for both a jar and an exploded dir.
            if (mapRegistry.isEmpty()) {
                for (String name : listClasspathDir(mapsDir)) {
                    if (!name.toLowerCase().endsWith(".tmx")) continue;
                    String tmxPath = mapsDir + name;
                    mapRegistry.put(deriveMapId(name, tmxPath), tmxPath);
                }
            }

            if (mapRegistry.isEmpty()) {
                System.out.println("MapManager WARNING: No .tmx files discovered in " + mapsDir);
            } else {
                System.out.println("MapManager: Discovered " + mapRegistry.size() + " maps:");
                for (Map.Entry<String, String> entry : mapRegistry.entrySet()) {
                    System.out.println("  \"" + entry.getKey() + "\" -> " + entry.getValue());
                }
            }
        } catch (Exception e) {
            System.out.println("MapManager: Failed to discover maps from " + mapsDir);
            e.printStackTrace(System.out);
        }
    }

    /**
     * List the file names in a classpath directory (e.g. "/res/maps/"), working whether that
     * directory lives in a jar or in an exploded build output.
     *
     * <p>Needed because a classpath {@code FileHandle} cannot be {@code list()}ed and
 * {@code Gdx.files.internal()} only searches the working directory, so a process whose assets
     * come from the classpath rather than a packaged asset folder (the headless server) would
     * otherwise discover no maps at all.
     *
     * @return the file names found, or an empty list if the directory isn't on the classpath
     */
    private static java.util.List<String> listClasspathDir(String dirPath) {
        java.util.List<String> names = new java.util.ArrayList<>();
        String rel = dirPath.startsWith("/") ? dirPath.substring(1) : dirPath;
        try {
            java.net.URL url = MapManager.class.getClassLoader().getResource(rel);
            if (url == null) return names;

            if ("file".equals(url.getProtocol())) {
                java.io.File dir = new java.io.File(url.toURI());
                java.io.File[] files = dir.listFiles();
                if (files != null) {
                    for (java.io.File f : files) {
                        if (f.isFile()) names.add(f.getName());
                    }
                }
            } else if ("jar".equals(url.getProtocol())) {
                String spec = url.getPath();                       // file:/x/y.jar!/res/maps/
                String jarPath = spec.substring(5, spec.indexOf("!"));
                try (java.util.jar.JarFile jar =
                             new java.util.jar.JarFile(java.net.URLDecoder.decode(
                                     jarPath, java.nio.charset.StandardCharsets.UTF_8))) {
                    java.util.Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (!name.startsWith(rel) || name.endsWith("/")) continue;
                        String leaf = name.substring(rel.length());
                        if (!leaf.isEmpty() && leaf.indexOf('/') < 0) names.add(leaf);
                    }
                }
            }
        } catch (Exception e) {
            System.out.println("MapManager: classpath map scan failed for " + dirPath
                    + " (" + e.getMessage() + ")");
        }
        return names;
    }

    /**
     * Derive a map ID from a .tmx filename. Checks the TMX for an explicit "mapId" property first.
     * Falls back to filename without extension, lowercased.
     */
    private String deriveMapId(String fileName, String tmxPath) {
        // Try reading mapId from TMX properties
        try {
            Document doc = ResourceCache.loadXml(tmxPath);
            if (doc != null) {
                Element mapRoot = doc.getDocumentElement();
                NodeList propsList = mapRoot.getChildNodes();
                for (int i = 0; i < propsList.getLength(); i++) {
                    if (!(propsList.item(i) instanceof Element)) continue;
                    Element child = (Element) propsList.item(i);
                    if (!"properties".equals(child.getTagName())) continue;
                    NodeList props = child.getElementsByTagName("property");
                    for (int j = 0; j < props.getLength(); j++) {
                        Element prop = (Element) props.item(j);
                        if ("mapId".equals(prop.getAttribute("name"))) {
                            String val = prop.getAttribute("value").trim();
                            if (!val.isEmpty()) return val;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // If TMX can't be parsed for mapId, fall back to filename
        }
        // Filename without extension, lowercased
        String name = fileName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return name.toLowerCase();
    }

    /**
     * Return a collision-free tile near (col, row), searching in expanding rings.
     * Mirrors the authoritative multiplayer server's world.safe_spawn() so a map whose
     * default spawn tile happens to sit inside collision doesn't leave the player stuck
     * in a wall on new-game start. Returns {col, row}; falls back to the original tile
     * if nothing clear is found within the search radius.
     */
    public int[] safeSpawn(int col, int row) {
        if (isSpawnTileClear(col, row)) return new int[]{col, row};

        for (int radius = 1; radius <= 20; radius++) {
            for (int dc = -radius; dc <= radius; dc++) {
                for (int dr = -radius; dr <= radius; dr++) {
                    // Only the ring at exactly `radius` (perimeter), not the filled square.
                    if (Math.abs(dc) != radius && Math.abs(dr) != radius) continue;
                    if (isSpawnTileClear(col + dc, row + dr)) {
                        System.out.println("MapManager: Spawn (" + col + "," + row
                            + ") is inside collision; relocated to (" + (col + dc) + "," + (row + dr) + ")");
                        return new int[]{col + dc, row + dr};
                    }
                }
            }
        }

        System.out.println("MapManager: No collision-free spawn within 20 tiles of ("
            + col + "," + row + "); using original");
        return new int[]{col, row};
    }

    /** True if the player's solidArea would not overlap map collision when spawned at (col, row). */
    public boolean isSpawnTileClear(int col, int row) {
        if (col < 0 || row < 0
            || col >= gp.tileM.currentMapCols || row >= gp.tileM.currentMapRows) {
            return false;
        }
        gfx.geom.Rect sa = gp.player.solidArea;
        gfx.geom.Rect box = new gfx.geom.Rect(
            col * gp.tileSize + sa.x,
            row * gp.tileSize + sa.y,
            sa.width, sa.height);
        return !gp.cChecker.rectHitsCollision(box);
    }

    /**
     * Begin a smooth fade-to-black → map load → fade-from-black transition.
     */
    public void startTransition(String mapId, int spawnCol, int spawnRow) { startTransition(mapId, spawnCol, spawnRow, null); }

    /** Is there such a map? */
    public boolean knows(String map) { return mapRegistry.containsKey(map) || map.startsWith("/"); }

    private boolean byAnExit; // then somebody who has nowhere to arrive at stands before the way back

    /** @param by the exit that is taken, or null */
    public void startTransition(String mapId, int spawnCol, int spawnRow, WorldGuide.Exit by) {
        if (gp.mapEditor.blockIfUnsaved()) return; // leaving would drop unsaved map edits
        nextMapId = mapId;
        nextCol = spawnCol;
        nextRow = spawnRow;
        byAnExit = by != null;
        gp.passage.begin(mapId, by);
    }

    /** Before the way back to that map, or null. */
    private int[] beforeTheWayTo(String map) {
        WorldGuide.Exit back = gp.worldGuide.wayTo(map);
        if (back == null) return null;
        int ts = gp.tileSize, best = -1;
        int[] found = null;
        gfx.geom.Rect a = gp.player.solidArea, box = back.box();
        for (int d = 0; d < 4; d++) {                              // the side with the most room
            int dx = Passage.dx(d), dy = Passage.dy(d);
            int x = back.x() + dx * (box.width / 2 + ts) - ts / 2, y = back.y() + dy * (box.height / 2 + ts) - ts / 2;
            int col = Math.round(x / (float) ts), row = Math.round(y / (float) ts), room = 0;
            while (room < 5 && gp.cChecker.isFree(new gfx.geom.Rect((col + dx * room) * ts + a.x, (row + dy * room) * ts + a.y, a.width, a.height))
                    && !gp.eHandler.isInWaterZone((col + dx * room) * ts + a.x, (row + dy * room) * ts + a.y, a.width, a.height)) room++;
            if (room <= best) continue;
            best = room;
            found = new int[] { col, row };
        }
        return best > 0 ? found : null;
    }

    /** The map asked for last, when all is covered. */
    public void changeMap() {
        changeMap(nextMapId, nextCol, nextRow);
    }

    public void changeMap(String mapIdOrPath, int spawnCol, int spawnRow) {
        String path = mapRegistry.getOrDefault(mapIdOrPath, mapIdOrPath);
        gp.player.thrown.bringBack();

        previousMapId = currentMapId;
        previousTriggerCol = gp.eHandler.lastTriggerCol;
        previousTriggerRow = gp.eHandler.lastTriggerRow;

        if (mapRegistry.containsKey(mapIdOrPath)) {
            currentMapId = mapIdOrPath;
        } else {
            currentMapId = mapIdOrPath;
            for (Map.Entry<String, String> entry : mapRegistry.entrySet()) {
                if (entry.getValue().equals(mapIdOrPath)) {
                    currentMapId = entry.getKey();
                    break;
                }
            }
        }

        try {
        gp.tileM.mapLayers.clear();
        gp.tileM.loadMapFromTMX(path);
        gp.tileM.loadCollisionLayer(path);
        gp.tileM.initTileLitMap();
        gp.mapObjectLoader.loadMapProperties(path);
        gp.cChecker.updateCollisionRectsCache();
        if (gp.minimap != null) gp.minimap.mapChanged();

        saveMapEntities(previousMapId);
        entity.GoldDrop.collectAll(gp);

        for (int i = 0; i < gp.obj.length; i++) gp.obj[i] = null;
        for (int i = 0; i < gp.npc.length; i++) gp.npc[i] = null;
        for (int i = 0; i < gp.monster.length; i++) gp.monster[i] = null;
        for (int i = 0; i < gp.iTile.length; i++) gp.iTile[i] = null;
        gp.projectilesList.clear();
        gp.particleList.clear();
        gp.cloudLayer.clearAll();
        gp.dustFogLayer.clearAll();
        gp.fireflyLayer.clearAll();
        gp.tensionBeats.reset();

        // Invalidate torch shadow cache, torches on new map are different
        if (gp.eManager != null && gp.eManager.lightning != null) {
            gp.eManager.lightning.clearShadowCaches();
        }

        // Invalidate render pipeline world cache to prevent black ground after transitions
        if (gp.renderPipeline != null) {
            gp.renderPipeline.invalidateWorldCache();
        }

        gp.eHandler.reset();

        // Load this map's painted wind field (or code gradient fallback).
        gp.windField.loadForMap(currentMapId, gp.tileM.currentMapCols, gp.tileM.currentMapRows);

        if (savedObjects.containsKey(currentMapId)) {
            restoreMapEntities(currentMapId);
        } else {
            gp.aSetter.setObject();
            gp.aSetter.setInteractiveTile();
            gp.aSetter.setNPC();
            gp.aSetter.setMonster();
            gp.aSetter.loadEntitiesFromTMX();
            placeLeft();
        }

        gp.aSetter.loadEventsFromTMX();
        if (!loadingGame) gp.eHandler.arrivedFrom(previousMapId);

        if (nextSpawnId != null && !nextSpawnId.isEmpty()) {
            int[] sp = gp.eHandler.getNamedSpawnPoint(nextSpawnId);
            if (sp != null) {
                spawnCol = sp[0];
                spawnRow = sp[1];
                System.out.println("MapManager: Resolved spawnId '" + nextSpawnId + "' -> (" + spawnCol + "," + spawnRow + ")");
            } else {
                System.out.println("MapManager: SpawnId '" + nextSpawnId + "' not found on " + currentMapId);
                if (byAnExit) spawnCol = spawnRow = -1;
            }
            nextSpawnId = "";
        }

        if (byAnExit && (spawnCol < 0 || spawnRow < 0)) {
            int[] at = beforeTheWayTo(previousMapId);
            if (at != null) {
                spawnCol = at[0];
                spawnRow = at[1];
            }
        }
        byAnExit = false;

        // -1 means "use map default spawn" (set by SpawnPoint objects during loadEventsFromTMX)
        if (spawnCol < 0 || spawnRow < 0) {
            if (defaultSpawnCol >= 0 && defaultSpawnRow >= 0) {
                spawnCol = defaultSpawnCol;
                spawnRow = defaultSpawnRow;
            } else {
                // Last resort: map center
                spawnCol = gp.maxWorldCol / 2;
                spawnRow = gp.maxWorldRow / 2;
            }
        }

        // Nudge out of collision so a spawn tile inside a wall never leaves the player stuck.
        int[] safe = safeSpawn(spawnCol, spawnRow);
        spawnCol = safe[0];
        spawnRow = safe[1];

        gp.player.worldX = spawnCol * gp.tileSize;
        gp.player.worldY = spawnRow * gp.tileSize;
        gp.player.snapCamera();
        gp.player.sinceArrival = 0;
        gp.viewChanged();

        // Remember where the player entered so death-retry respawns here
        retrySpawnCol = spawnCol;
        retrySpawnRow = spawnRow;

        // Show map-entry dialogue trigger message if one was defined.
        // Skip during save-game loading so stale map messages don't pop up.
        if (!pendingDialogueTrigger.isEmpty()) {
            if (!loadingGame && !gp.mapEditor.isActive()) {
                gp.ui.addMessage(pendingDialogueTrigger, new gfx.Color(255, 240, 180), pendingDialogueTriggerDuration);
            }
            pendingDialogueTrigger = "";
        }

        // Show act title card if one was defined for this map, but only once per run.
        // If actTitleNewGameOnly=true, skip here, the New Game cutscene will show it instead.
        // Skip during save-game loading for the same reason.
        if (!pendingActTitle.isEmpty()) {
            if (!loadingGame && !gp.mapEditor.isActive() && !pendingActTitleNewGameOnly && !shownActTitles.contains(currentMapId)) {
                shownActTitles.add(currentMapId);
                gp.ui.showActTitle(pendingActTitle);
            }
            if (pendingActTitleNewGameOnly) {
                // Leave pendingActTitle set so the cutscene can consume it.
            } else {
                pendingActTitle = "";
            }
        }

        doorEntryCol = -1;
        doorEntryRow = -1;

        // Notify quest manager so "go" steps complete on map arrival
        if (gp.questManager != null && !gp.mapEditor.isActive()) { // the editor only visits
            gp.questManager.notifyMapEntered(currentMapId);
        }
        } catch (Throwable t) {
            // A failure here (bad TMX, missing asset, etc.) used to propagate up through the
            // render loop and kill the whole app mid-transition (black screen, music cut).
            // Log the full trace so the real cause is visible, and keep the app alive.
            System.out.println("[MapManager] changeMap FAILED for '" + mapIdOrPath + "' (path=" + path + "):");
            t.printStackTrace(System.out);
            try {
                // GameStorage.outputStream always truncates (no append mode across both
                // backends), read-modify-write to preserve prior crash entries in the file.
                byte[] prior = new byte[0];
                if (platform.GameStorage.exists("crash_log.txt")) {
                    try (java.io.InputStream is = platform.GameStorage.inputStream("crash_log.txt")) {
                        prior = is.readAllBytes();
                    }
                }
                try (java.io.OutputStream os = platform.GameStorage.outputStream("crash_log.txt");
                     java.io.PrintWriter pw = new java.io.PrintWriter(os)) {
                    os.write(prior);
                    pw.println("=== changeMap FAILED for '" + mapIdOrPath + "' (path=" + path + ") ===");
                    t.printStackTrace(pw);
                }
            } catch (Exception ignored) {}
        }
    }

    private final Map<String, java.util.List<tile.Breakable>> broken = new HashMap<>(); // a puzzle may need them again

    private final Map<String, java.util.List<tile.IT_GrassPatch>> cut = new HashMap<>(); // those that are not whole; they are when the player comes back

    /** What blows do to the plants of this map, if they do not say it themselves. */
    public tile.Plants.WhenHit plantsWhenHit = tile.Plants.WhenHit.GROWS;
    private int plantClock;
    private String lookedAt;                          // the map, and how many marks there were

    /** Ticks that the game has run, without those it was paused. */
    public int plantClock() { return plantClock; }

    /** From now on it is looked after until it is whole again. */
    public void cut(tile.IT_GrassPatch plant) {
        java.util.List<tile.IT_GrassPatch> here = cut.computeIfAbsent(currentMapId, k -> new java.util.ArrayList<>());
        if (!here.contains(plant)) here.add(plant);
    }

    /** Those that were cut come up again, those that burn fall down. */
    public void updatePlants() {
        plantClock++;
        String look = currentMapId + gp.openedGates.size();
        if (!look.equals(lookedAt) || plantClock % 60 == 0) {
            lookedAt = look;
            if (!gp.openedGates.isEmpty()) for (int i = 0; i < gp.iTile.length; i++) {
                if (!(gp.iTile[i] instanceof tile.IT_GrassPatch p) || !p.wasCutForGood()) continue;
                p.stayCut();
                gp.iTile[i] = null;
            }
        }
        java.util.List<tile.IT_GrassPatch> here = cut.get(currentMapId);
        if (here == null) return;
        boolean whole = false;
        int slot = 0;
        for (int k = 0; k < here.size(); k++) {
            tile.IT_GrassPatch p = here.get(k);
            switch (p.progress(plantClock)) {
                case BURNT_DOWN -> { for (int i = 0; i < gp.iTile.length; i++) if (gp.iTile[i] == p) gp.iTile[i] = null; }
                case COMES_UP -> {
                    while (slot < gp.iTile.length && gp.iTile[slot] != null) slot++;
                    if (slot < gp.iTile.length) gp.iTile[slot] = p;
                }
                case WHOLE -> {
                    here.set(k, null);
                    whole = true;
                }
                default -> { }
            }
        }
        if (whole) here.removeIf(java.util.Objects::isNull);
    }

    /** What is left of the plants that were cut here. */
    public void drawStumps(gfx.GdxRenderer g2) {
        java.util.List<tile.IT_GrassPatch> here = cut.get(currentMapId);
        if (here != null) for (int i = 0; i < here.size(); i++) here.get(i).drawStump(g2);
    }

    /** The map editor has set them all up again. */
    public void forgetCut() { cut.remove(currentMapId); }

    private void growAgain(String mapId) {
        java.util.List<tile.IT_GrassPatch> plants = cut.remove(mapId);
        if (plants == null) return;
        java.util.Set<interactiveTile> there = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (interactiveTile t : gp.iTile) if (t != null) there.add(t);
        int i = 0;
        for (tile.IT_GrassPatch p : plants) {
            if (p.isGone()) {
                cut.computeIfAbsent(mapId, k -> new java.util.ArrayList<>()).add(p);
                if (!p.isBurning()) continue;
            }
            if (there.contains(p)) {
                if (!p.isGone()) p.grow();
                continue;
            }
            while (i < gp.iTile.length && gp.iTile[i] != null) i++;
            if (i == gp.iTile.length) return;
            p.grow();
            gp.iTile[i] = p;
        }
    }

    public void broke(tile.Breakable b) { broken.computeIfAbsent(currentMapId, k -> new java.util.ArrayList<>()).add(b); }

    /** Put back what was broken on this map, for the reset stone. There is no gold in it any more. */
    public void mend(java.util.function.Predicate<tile.Breakable> which) {
        java.util.List<tile.Breakable> all = broken.get(currentMapId);
        if (all != null) all.removeIf(b -> {
            if (!which.test(b)) return false;
            for (int i = 0; i < gp.iTile.length; i++) {
                if (gp.iTile[i] != null) continue;
                b.goHome(true);
                b.empty = true;
                gp.iTile[i] = b;
                return true;
            }
            return false;
        });
    }

    // ── What the player put down, on every map ───────────────────────────────

    private final Map<String, java.util.List<Entity>> left = new HashMap<>();

    /** Lay something on this map. False if the map has no room for more things. */
    public boolean leave(Entity item) {
        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] != null) continue;
            gp.obj[i] = item;
            item.leftOn = currentMapId;
            left.computeIfAbsent(currentMapId, k -> new java.util.ArrayList<>()).add(item);
            return true;
        }
        return false;
    }

    /** Somebody has it again. */
    public void noLongerLeft(Entity item) {
        if (item.leftOn != null) left.getOrDefault(item.leftOn, new java.util.ArrayList<>()).remove(item);
        item.leftOn = null;
    }

    /** The same thing with new data, see util.LiveReload. */
    public void swapLeft(Entity old, Entity now) {
        if (old == now || old == null || old.leftOn == null) return;
        now.leftOn = old.leftOn;
        gp.player.thrown.swap(old, now);
        left.getOrDefault(old.leftOn, new java.util.ArrayList<>()).replaceAll(e -> e == old ? now : e);
    }

    /** The map's things were made anew: put down again what was left here. */
    public void placeLeft() {
        for (Entity item : left.getOrDefault(currentMapId, new java.util.ArrayList<>())) {
            int free = -1;
            boolean there = false;
            for (int i = gp.obj.length - 1; i >= 0; i--) {
                if (gp.obj[i] == null) free = i;
                there |= gp.obj[i] == item;
            }
            if (!there && free >= 0) gp.obj[free] = item;
        }
    }

    /** For the save: map, item, how many, x, y, and "thrown" for the sword the player threw. */
    public java.util.List<String> saveLeft(java.util.function.Function<Entity, String> id) {
        java.util.List<String> out = new java.util.ArrayList<>();
        left.forEach((map, items) -> {
            for (Entity e : items) {
                int[] at = gp.player.thrown.restsAt(e);
                out.add(map + "|" + id.apply(e) + "|" + Math.max(1, e.amount) + "|" + at[0] + "|" + at[1] + (e == gp.player.thrown.item() ? "|thrown" : ""));
            }
        });
        return out;
    }

    /** From a save. Null for one made before things could be put down; what cannot be read is skipped. */
    public void loadLeft(java.util.List<String> saved, java.util.function.Function<String, Entity> make) {
        left.clear();
        for (Entity[] things : savedObjects.values()) for (int i = 0; i < things.length; i++) if (things[i] != null && things[i].leftOn != null) things[i] = null;
        for (int i = 0; i < gp.obj.length; i++) if (gp.obj[i] != null && gp.obj[i].leftOn != null) gp.obj[i] = null;
        if (saved == null) return;
        for (String line : saved) {
            String[] part = line == null ? new String[0] : line.split("\\|");
            if (part.length < 5) continue;
            Entity e = make.apply(part[1]);
            if (e == null) continue;
            try {
                e.amount = Math.max(1, Integer.parseInt(part[2]));
                e.worldX = Integer.parseInt(part[3]);
                e.worldY = Integer.parseInt(part[4]);
            } catch (NumberFormatException broken) {
                continue;
            }
            e.leftOn = part[0];
            if (part.length > 5) gp.player.thrown.lies(e);
            left.computeIfAbsent(part[0], k -> new java.util.ArrayList<>()).add(e);
        }
        placeLeft();
    }

    private void saveMapEntities(String mapId) {
        Entity[] objCopy = new Entity[gp.obj.length];
        Entity[] npcCopy = new Entity[gp.npc.length];
        Entity[] monsterCopy = new Entity[gp.monster.length];
        interactiveTile[] iTileCopy = new interactiveTile[gp.iTile.length];

        System.arraycopy(gp.obj, 0, objCopy, 0, gp.obj.length);
        System.arraycopy(gp.npc, 0, npcCopy, 0, gp.npc.length);
        System.arraycopy(gp.monster, 0, monsterCopy, 0, gp.monster.length);
        System.arraycopy(gp.iTile, 0, iTileCopy, 0, gp.iTile.length);

        savedObjects.put(mapId, objCopy);
        savedNPCs.put(mapId, npcCopy);
        savedMonsters.put(mapId, monsterCopy);
        savedITiles.put(mapId, iTileCopy);
    }

    private void restoreMapEntities(String mapId) {
        Entity[] objCopy = savedObjects.get(mapId);
        Entity[] npcCopy = savedNPCs.get(mapId);
        Entity[] monsterCopy = savedMonsters.get(mapId);
        interactiveTile[] iTileCopy = savedITiles.get(mapId);

        if (objCopy != null) System.arraycopy(objCopy, 0, gp.obj, 0, gp.obj.length);
        if (npcCopy != null) System.arraycopy(npcCopy, 0, gp.npc, 0, gp.npc.length);
        if (monsterCopy != null) System.arraycopy(monsterCopy, 0, gp.monster, 0, gp.monster.length);
        if (iTileCopy != null) System.arraycopy(iTileCopy, 0, gp.iTile, 0, gp.iTile.length);
        growAgain(mapId);
        for (interactiveTile t : gp.iTile) if (t instanceof tile.Breakable b) b.goHome(); // nothing stays where it blocks the way
        gp.eHandler.secrets.comeBack(broken.getOrDefault(mapId, new java.util.ArrayList<>()));
    }

    public void resetGame(boolean restart) {
        gp.passage.finish(); // else it would put the Heir back where the old map had them
        gp.deathSoundPlayed = false;
        gp.player.bow.collect();
        if (!restart) gp.player.thrown.bringBack();

        if (restart) {
            gp.titleScene.stop();
            currentMapId = "awakening_cave";
            String path = mapRegistry.getOrDefault(currentMapId, "/res/maps/Awakening_Cave.tmx");
            gp.tileM.mapLayers.clear();
            gp.tileM.loadMapFromTMX(path);
            gp.tileM.loadCollisionLayer(path);
            gp.tileM.initTileLitMap();
            gp.mapObjectLoader.loadMapProperties(path);
            gp.cChecker.updateCollisionRectsCache();
            if (gp.minimap != null) gp.minimap.mapChanged();

            savedObjects.clear();
            savedNPCs.clear();
            savedMonsters.clear();
            savedITiles.clear();
            broken.clear();
            cut.clear();
            left.clear();

            for (int i = 0; i < gp.obj.length; i++) gp.obj[i] = null;
            for (int i = 0; i < gp.npc.length; i++) gp.npc[i] = null;
            for (int i = 0; i < gp.monster.length; i++) gp.monster[i] = null;
            for (int i = 0; i < gp.iTile.length; i++) gp.iTile[i] = null;
            gp.projectilesList.clear();
            gp.particleList.clear();
            gp.eHandler.reset();

            // Nothing of the map we are leaving may linger in the new game.
            gp.cloudLayer.clearAll();
            gp.dustFogLayer.clearAll();
            gp.fireflyLayer.clearAll();
            gp.tensionBeats.reset();
            gp.ui.npc = null; // or an unfinished talk would go on over the intro
            if (gp.eManager.lightning != null) gp.eManager.lightning.clearShadowCaches();
            if (gp.renderPipeline != null) gp.renderPipeline.invalidateWorldCache();
            gp.windField.loadForMap(currentMapId, gp.tileM.currentMapCols, gp.tileM.currentMapRows);

            gp.player.setDefaultValues();
            // Note: setObject() and setInteractiveTile() are called in the common block
            // below, so we skip them here to avoid spawning objects twice.

            retrySpawnCol = -1;
            retrySpawnRow = -1;
        }

        cut.remove(currentMapId);
        if (!restart) {
            gp.eHandler.reset(); // or every event of the map would be there twice
            gp.mapObjectLoader.lookAsBefore();
        }
        gp.player.restoreLifeAndMana();
        gp.aSetter.setObject();
        gp.aSetter.setInteractiveTile();
        gp.aSetter.setNPC();
        gp.aSetter.setMonster();
        gp.aSetter.loadEntitiesFromTMX();
        placeLeft();
        gp.aSetter.loadEventsFromTMX();

        if (!restart && retrySpawnCol >= 0) {
            gp.player.worldX = retrySpawnCol * gp.tileSize;
            gp.player.worldY = retrySpawnRow * gp.tileSize;
            gp.player.direction = Entity.DIR_DOWN;
        } else {
            gp.player.setDefaultPositions();
        }
    }

    /**
     * Drop the cached entity state for the given map so the next load
     * (or debug reload) spawns entities fresh from the TMX/JSON definitions
     * rather than restoring whatever state they were saved in.
     */
    /** Make the people or monsters of every visited map anew, after their art or data changed. */
    public void rebuildEntities(java.util.Collection<String> groups) {
        for (String group : groups) {
            boolean people = "NPCs".equals(group);
            gp.mapObjectLoader.rebuild(people ? gp.npc : gp.monster, group, mapRegistry.get(currentMapId));
            (people ? savedNPCs : savedMonsters).forEach((id, saved) -> {
                if (!id.equals(currentMapId) && mapRegistry.containsKey(id)) gp.mapObjectLoader.rebuild(saved, group, mapRegistry.get(id));
            });
        }
    }

    public void clearSavedMapEntities(String mapId) {
        savedObjects.remove(mapId);
        savedNPCs.remove(mapId);
        savedMonsters.remove(mapId);
        savedITiles.remove(mapId);
        broken.remove(mapId);
        cut.remove(mapId);
    }
}
