package map;

import gfx.Color;
import gfx.Font;
import gfx.GdxRenderer;
import gfx.Stroke;
import gfx.geom.IntPolygon;
import gfx.geom.Rect;
import gfx.geom.Shape;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import entity.Entity;
import main.GamePanel;

/**
 * Handles all in-world events triggered by the player stepping on tiles.
 *
 * ---- EVENT TYPES -----------------------------------------------------------
 * MapTransition, step-on tile that changes map (supports spawnId)
 * HealingPool, restores HP/MP on ENTER press, saves game
 * DamageTrap, deals damage on step (optional repeatable flag)
 * DialogueTrigger, shows a one-shot (or repeatable) dialogue message
 * LevelGate, blocks below minLevel; passes above (optionally transitions)
 * Checkpoint, silent save + HP/MP restore (no prompt)
 * QuestTrigger, increments quest progress by a set amount
 * CameraShake, triggers screen shake on step
 * BossIntroTrigger, plays a camera-pan-to-boss cutscene (see ui.BossIntroCutscene) on step
 * Mark, raises a mark when stepped on
 * KeyHint, a small picture of a key, see ui.KeyHints
 * GreyZone, a place without colour until its mark is raised
 *
 * ---- MARKS -----------------------------------------------------------------
 * A mark is a word that is true from some moment on, and is saved: "fight", "gallery". Spawn zones, lever
 * puzzles and Mark events raise them; gates, lights, thoughts, hints and other zones wait for them ("after").
 *
 * ---- NAMED SPAWN POINTS ----------------------------------------------------
 *  SpawnPoint objects in the Events layer register a named {id -> col, row} entry.
 *  Doors and MapTransitions reference a spawnId instead of fixed col/row coords.
 *  GamePanel.changeMap() resolves the spawnId after events are loaded.
 */
public class EventHandler {

    GamePanel gp;
    Entity eventMaster;

    int previousEventX, previousEventY;
    boolean canTouchEvent = true;

    public final Map<String, int[]>  namedSpawnPoints = new HashMap<>();

    final List<PixelEvent<MapTransition>>    mapTransitions    = new ArrayList<>();
    final List<PixelEvent<int[]>>            healingPools      = new ArrayList<>();
    final List<PixelEvent<DamageTrapData>>   damageTraps       = new ArrayList<>();
    final List<PixelEvent<DialogueData>>     dialogueTriggers  = new ArrayList<>();
    final List<PixelEvent<LevelGateData>>    levelGates        = new ArrayList<>();
    final List<PixelEvent<CheckpointData>>   checkpoints       = new ArrayList<>();
    final List<PixelEvent<QuestTriggerData>> questTriggers     = new ArrayList<>();
    final List<PixelEvent<String>>           cameraShakes      = new ArrayList<>();
    final List<PixelEvent<MemoryGateData>>   memoryGates       = new ArrayList<>();
    final List<PixelEvent<ThoughtData>>      thoughtTriggers   = new ArrayList<>();
    final List<PixelEvent<FragmentTriggerData>> fragmentTriggers  = new ArrayList<>();
    final List<PixelEvent<BossIntroData>>    bossIntroTriggers = new ArrayList<>();

    final List<Shape> waterZones = new ArrayList<>(), firmBanks = new ArrayList<>(); // the second: those of them where nobody slips in
    private final Map<Integer, List<Rect>> flowing = new java.util.TreeMap<>();
    private final List<tile.Flow> flows = new ArrayList<>();

    final List<SpawnZoneData> spawnZones = new ArrayList<>();
    final List<PixelEvent<String>> marks = new ArrayList<>(), greyZones = new ArrayList<>();
    final List<PixelEvent<String>> retries = new ArrayList<>(); // marks that are also where one begins again after dying
    /** 0..1, how far the colour has gone out of what the Heir sees. */
    public float grey;
    private final Random spawnRnd = new Random();

    public int lastTriggerCol = 0;
    public int lastTriggerRow = 0;

    static class MapTransition {
        String mapId; int spawnCol, spawnRow; String spawnId;
        MapTransition(String id, int sc, int sr, String sid) {
            mapId = id; spawnCol = sc; spawnRow = sr; spawnId = sid;
        }
    }

    private static class DamageTrapData {
        int damage;
        boolean repeatable, triggered;
        DamageTrapData(int d, boolean rep) {
            damage=d; repeatable=rep; triggered=false;
        }
    }

    static class DialogueData {
        String message; boolean oneShot, triggered;
        DialogueData(String m, String s, boolean one) { message=m; oneShot=one; triggered=false; }
    }

    static class ThoughtData {
        String message; boolean oneShot, triggered;
        int linger, delay;
        String after = "", mark = ""; // waits for the first, raises the second and is then over for good
        boolean voice;                // somebody else's words
        ThoughtData(String m, boolean one, int linger, int delay) {
            message=m; oneShot=one; triggered=false; this.linger=linger; this.delay=delay;
        }
    }

    private static class LevelGateData {
        int col, row, minLevel;
        String blockedMessage, targetMap, spawnId;
        int targetCol, targetRow;
        String requiredItem;   // item name the player must have (empty = no item check)
        boolean consumeItem;   // if true, remove the item from inventory when passing
        String requiredFragment; // memory fragment ID required to pass (empty = no check)
        boolean permanentOpen; // once passed (with item consumed), gate stays open forever
        String gateId;         // persistent key: "mapId:col:row"
        LevelGateData(int c, int r, int ml, String msg, String tm, int tc, int tr, String sid,
                      String reqItem, boolean consume, String reqFrag,
                      boolean permOpen, String gid) {
            col=c; row=r; minLevel=ml; blockedMessage=msg;
            targetMap=tm; targetCol=tc; targetRow=tr; spawnId=sid;
            requiredItem=reqItem; consumeItem=consume;
            requiredFragment = (reqFrag != null) ? reqFrag : "";
            permanentOpen=permOpen; gateId=gid;
        }
    }

    private static class CheckpointData {
        boolean silent;
        CheckpointData(boolean s) { silent=s; }
    }

    private static class QuestTriggerData {
        String questId; int progress; boolean oneShot, triggered;
        QuestTriggerData(String qid, int p, boolean one) { questId=qid; progress=p; oneShot=one; triggered=false; }
    }

    private static class FragmentTriggerData {
        String fragmentId, skill; boolean oneShot, triggered;
        FragmentTriggerData(String fid, boolean one, String skill) { fragmentId=fid; oneShot=one; triggered=false; this.skill=skill; }
    }

    private static class BossIntroData {
        String bossName; boolean oneShot, triggered;
        BossIntroData(String bn, boolean one) { bossName=bn; oneShot=one; triggered=false; }
    }

    static class SpawnZoneData {
        int worldX, worldY, areaW, areaH;
        IntPolygon poly;  // null = rectangle, non-null = exact polygon shape for spawning
        String monsterType;
        int maxAmount, intervalFrames, spawnTimer;
        boolean confined;       // if true, spawned monsters cannot leave this zone
        int activationRange;    // tile distance from player before zone starts spawning (0 = always active)
        int totalLimit;         // total monsters to ever spawn (0 = unlimited)
        int totalSpawned;       // how many have been spawned so far
        String lootItem;        // item name to award after the last monster dies (empty = no loot)
        String lootFragment;    // memory fragment ID to collect after last monster dies (empty = none)
        boolean lootGiven;      // true once the loot has been awarded
        String after = "", raises = ""; // waits for the first mark; raises the second when all are dead, and is then over for good
        int owed;               // for mistakes in a lever puzzle
        boolean ink;            // they crawl out of a puddle
        int puddleX, puddleY, puddle; // where the next one comes out, and the ticks left until then
        /** Indices into gp.monster[] that this zone has spawned and not yet replaced. */
        final List<Integer> trackedSlots = new ArrayList<>();
        SpawnZoneData(int wx, int wy, int aw, int ah, IntPolygon poly,
                      String mt, int max, int interval,
                      boolean confined, int activationRange, int totalLimit,
                      String lootItem, String lootFragment) {
            worldX=wx; worldY=wy; areaW=aw; areaH=ah;
            this.poly=poly;
            monsterType=mt; maxAmount=max; intervalFrames=interval; spawnTimer=0;
            this.confined=confined; this.activationRange=activationRange;
            this.totalLimit=totalLimit; this.totalSpawned=0;
            this.lootItem=(lootItem != null) ? lootItem : "";
            this.lootFragment=(lootFragment != null) ? lootFragment : "";
            this.lootGiven=false;
        }
    }

    private static class MemoryGateData {
        int col, row, requiredFragments;
        String blockedMessage, targetMap, spawnId;
        int targetCol, targetRow;
        String fragment = ""; // one memory it asks for by name
        MemoryGateData(int c, int r, int req, String msg, String tm, int tc, int tr, String sid) {
            col=c; row=r; requiredFragments=req; blockedMessage=msg;
            targetMap=tm; targetCol=tc; targetRow=tr; spawnId=sid;
        }
    }

    /** Wrapper that pairs an event payload with its exact world-space hitbox. */
    static class PixelEvent<T> {
        final Rect hitbox;
        final T data;
        PixelEvent(int wx, int wy, int w, int h, T data) {
            hitbox = new Rect(wx, wy, Math.max(1, w), Math.max(1, h));
            this.data = data;
        }
    }

    public EventHandler(GamePanel gp) {
        this.gp = gp;
        secrets = new Secrets(gp);
        eventMaster = new Entity(gp);
        eventMaster.ensureDialogues()[0][0] = "You've restored your health and mana at the Campfire.";
    }

    public void reset() {
        secrets.clear();
        gp.fall.clear();
        mapTransitions.clear();
        healingPools.clear();
        damageTraps.clear();
        dialogueTriggers.clear();
        levelGates.clear();
        checkpoints.clear();
        questTriggers.clear();
        cameraShakes.clear();
        memoryGates.clear();
        thoughtTriggers.clear();
        fragmentTriggers.clear();
        bossIntroTriggers.clear();
        namedSpawnPoints.clear();
        waterZones.clear();
        firmBanks.clear();
        flowing.clear();
        flows.clear();
        gp.shoreline.forget();
        spawnZones.clear();
        exitLooks.clear();
        lastExit = null;
        marks.clear();
        retries.clear();
        sinceLoad = 0;
        greyZones.clear();
        grey = 0f;
        if (gp.keyHints != null) gp.keyHints.clear();
        canTouchEvent = true;
        previousEventX = gp.player.worldX;
        previousEventY = gp.player.worldY;
        // Clear MobSpawner zones, they are re-registered per map from Tiled
        gp.mobSpawner.clearZones();
    }

    // ---- Marks -----------------------------------------------------------------

    /** Could the Heir stand on this tile? */
    private boolean fits(int col, int row) {
        int x = col * gp.tileSize, y = row * gp.tileSize;
        Rect a = gp.player.solidArea;
        return !gp.cChecker.rectHitsCollision(new Rect(x + a.x, y + a.y, a.width, a.height)) && !gp.cChecker.isSolidAt(gp.player, x, y, false);
    }

    private String key(String mark) { return mark.indexOf('#') >= 0 ? mark : gp.mapManager.currentMapId + "#" + mark; }

    /** Is it raised? Yes for an empty one. "map#word" asks about another map, "fragments:3" for that many memories. */
    public boolean isMarked(String mark) {
        if (mark == null || mark.isBlank()) return true;
        if (mark.startsWith("fragments:")) return gp.memoryJournal != null && gp.memoryJournal.getCount() >= Integer.parseInt(mark.substring(10).trim());
        if (mark.startsWith("quest:")) return gp.questManager != null && gp.questManager.hasQuest(mark.substring(6).trim());
        return gp.openedGates.contains(key(mark));
    }

    /** One of several marks, with | between them. */
    private boolean anyMarked(String marks) {
        for (String m : marks.split("\\|")) if (!m.isBlank() && isMarked(m.trim())) return true;
        return false;
    }

    public void mark(String mark) {
        if (mark != null && !mark.isBlank()) gp.openedGates.add(key(mark));
    }

    void registerMark(int wx, int wy, int w, int h, String mark, boolean retry) {
        marks.add(new PixelEvent<>(wx, wy, w, h, mark));
        if (retry) retries.add(new PixelEvent<>(wx, wy, w, h, mark));
    }
    void registerGreyZone(int wx, int wy, int w, int h, String until) { greyZones.add(new PixelEvent<>(wx, wy, w, h, until)); }

    // ---- Levers in the right order ---------------------------------------------

    /** Plates, fight areas and everything else with a signal. */
    public final Secrets secrets;

    private static final String WRONG = "_wrong"; // a zone that waits for "gallery_wrong" sends one monster for each mistake

    /** @return true if the lever may stay down */
    public boolean leverPulled(tile.IT_Lever lever) {
        boolean tooEarly = false, all = true;
        for (Entity e : gp.iTile) {
            if (!(e instanceof tile.IT_Lever other) || !other.puzzle.equals(lever.puzzle) || other.isDown()) continue;
            all = false;
            tooEarly |= lever.order > 0 && other.order > 0 && other.order < lever.order;
        }
        if (tooEarly) {
            for (Entity e : gp.iTile) if (e instanceof tile.IT_Lever other && other.puzzle.equals(lever.puzzle)) other.release();
            gp.screenShake.shakeMedium();
            for (SpawnZoneData zone : spawnZones) if (zone.after.equals(lever.puzzle + WRONG)) zone.owed++;
            return false;
        }
        if (all) secrets.send(lever.puzzle);
        return true;
    }

    // ---- People who come and go with the story ------------------------------------

    private int sinceLoad;
    /** This map has been there for a moment: what comes now is new. */
    boolean isSettled() { return sinceLoad >= 30; }

    private void tickVisits() {
        if (sinceLoad < 30) sinceLoad++;
        for (Entity e : gp.npc) {
            if (!(e instanceof entity.NPC_Generic n) || n.visit == null) continue;
            entity.NPC_Generic.Visit v = n.visit;
            boolean here = (v.afterQuest().isBlank() || gp.questManager.isComplete(v.afterQuest())) && (v.untilQuest().isBlank() || !gp.questManager.isComplete(v.untilQuest()))
                && isMarked(v.afterMark()) && !anyMarked(v.untilMark());
            boolean away = n.worldX < -9000;
            boolean seen = sinceLoad >= 30 && Math.abs(v.x() - gp.player.worldX) < gp.screenWidth && Math.abs(v.y() - gp.player.worldY) < gp.screenHeight;
            if (here != away || seen) continue; // nobody comes or goes before the player's eyes
            n.worldX = here ? v.x() : -10000;
            n.worldY = here ? v.y() : -10000;
        }
    }

    private final Rect here = new Rect();

    private void tickScenery() {
        tickVisits();
        secrets.tick();
        fallsDown();
        for (Entity e : gp.obj) if (e instanceof object.LightMarker light) light.tick();
        if (marks.isEmpty() && greyZones.isEmpty() && retries.isEmpty()) return;
        here.setBounds(gp.player.worldX + gp.player.solidArea.x, gp.player.worldY + gp.player.solidArea.y, gp.player.solidArea.width, gp.player.solidArea.height);
        marks.removeIf(m -> {
            if (!here.intersects(m.hitbox)) return false;
            mark(m.data);
            return true;
        });
        for (PixelEvent<String> r : retries) {
            if (!here.intersects(r.hitbox)) continue; // who dies from now on begins here again
            int col = gp.player.getCenterX() / gp.tileSize, row = gp.player.getCenterY() / gp.tileSize;
            if (!fits(col, row)) continue; // one step further there will be room
            gp.mapManager.retrySpawnCol = col;
            gp.mapManager.retrySpawnRow = row;
        }
        boolean inGrey = false;
        for (PixelEvent<String> zone : greyZones) inGrey |= here.intersects(zone.hitbox) && !isMarked(zone.data);
        grey += Math.max(-0.012f, Math.min(0.02f, (inGrey ? 1f : 0f) - grey));
    }

    /** @param firm nobody slips in from its bank; @param way it flows, as Entity.DIR_, or -1 */
    public void registerWaterZone(Shape shape, boolean firm, int way) {
        waterZones.add(shape);
        gp.shoreline.forget();
        if (firm) firmBanks.add(shape);
        if (way < 0) return;
        flowing.computeIfAbsent(way, k -> new ArrayList<>()).add(shape.getBounds());
        flows.clear();
        flowing.forEach((d, parts) -> flows.add(new tile.Flow(gp, parts, d)));
    }

    public boolean waterZonesEmpty() { return waterZones.isEmpty(); }

    public boolean isFirmAt(Rect feet) {
        Rect near = new Rect(feet.x - 16, feet.y - 16, feet.width + 32, feet.height + 32);
        for (Shape s : firmBanks) if (s.intersects(near)) return true;
        return false;
    }

    public List<tile.Flow> flows() { return flows; }

    /** What carries things along here, or null: a lake that flows, or a current of a puzzle. */
    public tile.Flow flowAt(int x, int y) {
        for (tile.Flow f : flows) if (f.isIn(x, y)) return f;
        for (tile.interactiveTile t : gp.iTile) if (t instanceof tile.IT_Current c && c.flow.isIn(x, y)) return c.flow;
        return null;
    }

    public boolean isInWaterZone(int x, int y, int w, int h) {
        int pw = Math.max(1, w);
        int ph = Math.max(1, h);
        if (secrets.hasWays() && secrets.isOnWay(x + pw / 2, y + ph / 2)) return false;
        for (Shape zone : waterZones) {
            if (zone.intersects(x, y, pw, ph)) return true;
        }
        return false;
    }

    /** Water, whatever lies over it. */
    public boolean isWaterThere(Rect r) {
        for (Shape zone : waterZones) if (zone.intersects(r.x, r.y, r.width, r.height)) return true;
        return false;
    }

    /** Within a tile of a way out, or of a door. Nothing may be pushed there. */
    public boolean isByAnExit(Rect at) {
        int ts = gp.tileSize;
        Rect near = new Rect(at.x - ts / 2, at.y - ts / 2, at.width + ts, at.height + ts);
        for (var e : mapTransitions) if (near.intersects(e.hitbox)) return true;
        for (var e : memoryGates)    if (near.intersects(e.hitbox)) return true;
        for (var e : levelGates)     if (near.intersects(e.hitbox)) return true;
        for (tile.interactiveTile t : gp.iTile) if (t instanceof tile.Hole w && w.leadsAway() && near.intersects(w.mouth())) return true;
        for (entity.Entity o : gp.obj) {
            if (o instanceof object.OBJ_Door && near.intersects(new Rect(o.worldX, o.worldY, ts, ts))) return true;
        }
        return false;
    }

    public void registerMapTransition(int wx, int wy, int w, int h,
                                      String mapId, int spawnCol, int spawnRow, String spawnId) {
        PixelEvent<MapTransition> e = new PixelEvent<>(wx, wy, w, h, new MapTransition(mapId, spawnCol, spawnRow, spawnId));
        mapTransitions.add(e);
        lastExit = e.hitbox;
    }

    /** Legacy tile-based overload (no spawnId). */
    public void registerMapTransition(int col, int row, String mapId, int spawnCol, int spawnRow) {
        int ts = gp.tileSize;
        registerMapTransition(col * ts, row * ts, ts, ts, mapId, spawnCol, spawnRow, "");
    }

    public void registerHealingPool(int wx, int wy, int w, int h) {
        healingPools.add(new PixelEvent<>(wx, wy, w, h, new int[]{wx, wy}));
    }

    public void registerDamageTrap(int wx, int wy, int w, int h, int damage, boolean repeatable) {
        damageTraps.add(new PixelEvent<>(wx, wy, w, h, new DamageTrapData(damage, repeatable)));
    }

    public void registerDialogueTrigger(int wx, int wy, int w, int h,
                                        String message, String speaker, boolean oneShot) {
        dialogueTriggers.add(new PixelEvent<>(wx, wy, w, h,
            new DialogueData(message, speaker, oneShot)));
    }

    /** Package-private: registers with a pre-created (shared) DialogueData. */
    void registerDialogueTrigger(int wx, int wy, int w, int h, DialogueData shared) {
        dialogueTriggers.add(new PixelEvent<>(wx, wy, w, h, shared));
    }

    public void registerLevelGate(int wx, int wy, int w, int h, int minLevel,
                                  String blockedMessage, String targetMap,
                                  int targetCol, int targetRow, String spawnId,
                                  String requiredItem, boolean consumeItem,
                                  String requiredFragment, boolean permanentOpen) {
        int col = wx / gp.tileSize, row = wy / gp.tileSize;
        String gateId = gp.mapManager.currentMapId + ":" + col + ":" + row;
        PixelEvent<LevelGateData> e = new PixelEvent<>(wx, wy, w, h,
            new LevelGateData(col, row, minLevel, blockedMessage,
                              targetMap, targetCol, targetRow, spawnId,
                              requiredItem, consumeItem, requiredFragment,
                              permanentOpen, gateId));
        levelGates.add(e);
        lastExit = e.hitbox;
    }

    public void registerCheckpoint(int wx, int wy, int w, int h, boolean silent) {
        checkpoints.add(new PixelEvent<>(wx, wy, w, h, new CheckpointData(silent)));
    }

    public void registerQuestTrigger(int wx, int wy, int w, int h,
                                     String questId, int progress, boolean oneShot) {
        questTriggers.add(new PixelEvent<>(wx, wy, w, h,
            new QuestTriggerData(questId, progress, oneShot)));
    }

    /** Register a named spawn point (resolved by doors/transitions after the map loads). */
    public void registerNamedSpawnPoint(String id, int col, int row) {
        namedSpawnPoints.put(id, new int[]{col, row});
    }

    public void registerMemoryGate(int wx, int wy, int w, int h, int requiredFragments,
                                   String blockedMessage, String targetMap,
                                   int targetCol, int targetRow, String spawnId, String fragment) {
        int col = wx / gp.tileSize, row = wy / gp.tileSize;
        MemoryGateData gate = new MemoryGateData(col, row, requiredFragments, blockedMessage,
                               targetMap, targetCol, targetRow, spawnId);
        gate.fragment = fragment;
        PixelEvent<MemoryGateData> e = new PixelEvent<>(wx, wy, w, h, gate);
        memoryGates.add(e);
        lastExit = e.hitbox;
    }

    /** Every event on this map that leads to another one. Doors are objects, not events. */
    public List<WorldGuide.Exit> exits() {
        List<WorldGuide.Exit> out = new ArrayList<>();
        for (var e : mapTransitions) addExit(out, e.hitbox, e.data.mapId, true);
        for (var e : memoryGates)    addExit(out, e.hitbox, e.data.targetMap, opens(e.data));
        for (var e : levelGates)     addExit(out, e.hitbox, e.data.targetMap, opens(e.data));
        for (tile.interactiveTile t : gp.iTile) if (t instanceof tile.Hole w && w.leadsAway() && !w.covers()) out.add(hole(w));
        for (tile.interactiveTile t : gp.iTile) if (t instanceof tile.IT_CrackedFloor f && f.leadsAway() && f.isBroken()) out.add(pit(f, f.artBounds()));
        return out;
    }

    private WorldGuide.Exit hole(tile.Hole w) {
        Rect box = w.mouth();
        return new WorldGuide.Exit(w.map(), box.x + box.width / 2, box.y + box.height / 2, box, "hole", gp.mapManager.knows(w.map()), false, -1);
    }

    private WorldGuide.Exit pit(tile.IT_CrackedFloor f, Rect box) {
        return new WorldGuide.Exit(f.map, box.x + box.width / 2, box.y + box.height / 2, box, "fall", gp.mapManager.knows(f.map), false, -1);
    }

    /** Into the hole that was broken into a wall, and out at the other place. */
    private boolean goesIntoHole() {
        if (gp.multiplayerMode || gp.bleSession != null && gp.bleSession.isActive()) return false;
        for (tile.interactiveTile t : gp.iTile) {
            if (!(t instanceof tile.Hole w) || !w.leadsAway() || !playerRect.intersects(w.mouth())) continue;
            lastTriggerCol = t.worldX / gp.tileSize;
            lastTriggerRow = t.worldY / gp.tileSize;
            touchConsumed();
            if (!gp.mapManager.knows(w.map())) return blocked(UNPAINTED);
            gp.mapManager.nextSpawnId = w.spot();
            gp.mapManager.startTransition(w.map(), w.col(), w.row(), hole(w));
            return true;
        }
        return false;
    }

    /** Into the pit of a cracked floor; also where nothing else happens until one has gone a step. */
    private boolean fallsDown() {
        if (gp.multiplayerMode || gp.bleSession != null && gp.bleSession.isActive() || !gp.fall.mayTakeHero()) return false;
        for (tile.interactiveTile t : gp.iTile) {
            if (!(t instanceof tile.IT_CrackedFloor f) || !f.leadsAway() || secrets.decks.apart(f, gp.player)) continue;
            Rect at = f.under(gp.player.ground());
            if (at == null) continue;
            if (!gp.mapManager.knows(f.map)) return false;
            touchConsumed();
            at = new Rect(at.x, at.y, at.width, f.edgeBelow(at.x + at.width / 2, at.y + at.height / 2) - at.y);
            gp.mapManager.nextSpawnId = f.spot;
            gp.mapManager.startTransition(f.map, f.col, f.row, pit(f, at));
            return true;
        }
        return false;
    }

    private void addExit(List<WorldGuide.Exit> out, Rect box, String map, boolean open) {
        if (map != null && !map.isBlank()) out.add(exit(box, map, open && gp.mapManager.knows(map)));
    }

    private WorldGuide.Exit exit(Rect box, String map, boolean open) {
        return new WorldGuide.Exit(map, box.x + box.width / 2, box.y + box.height / 2, box, exitLooks.getOrDefault(box, ""), open, false, -1);
    }

    private Rect lastExit;
    private final Map<Rect, String> exitLooks = new java.util.IdentityHashMap<>();
    /** How the exit that was registered last looks, see {@link Passage.Look}; blank: whatever fits. */
    void looksLike(String looks) { if (lastExit != null && !looks.isBlank()) exitLooks.put(lastExit, looks.trim()); }

    private static final String UNPAINTED = "This part is not painted yet.";

    /** They have just come in, and may turn round at once, unless they stand in an exit. */
    void arrived() {
        Rect a = gp.player.solidArea;
        canTouchEvent = true;
        Rect feet = new Rect(gp.passage.homeX() + a.x, gp.passage.homeY() + a.y, a.width, a.height);
        for (WorldGuide.Exit e : exits()) if (e.box().intersects(feet)) {
            canTouchEvent = false;
            previousEventX = gp.passage.homeX();
            previousEventY = gp.passage.homeY();
        }
    }

    private boolean opens(MemoryGateData mg) {
        int collected = (gp.memoryJournal != null) ? gp.memoryJournal.getCount() : 0;
        return isMarked("gate" + mg.col + "_" + mg.row) || collected >= mg.requiredFragments
            && (mg.fragment.isBlank() || gp.memoryJournal != null && gp.memoryJournal.has(mg.fragment)
            || gp.travels.visited(mg.targetMap)); // been there when the gate still asked for something else
    }

    private boolean opens(LevelGateData gate) {
        if (gate.permanentOpen && gp.openedGates.contains(gate.gateId)) return true;
        return gp.player.level >= gate.minLevel
            && (gate.requiredItem == null || gate.requiredItem.isEmpty() || gp.player.searchItemInInventory(gate.requiredItem) != 999)
            && (gate.requiredFragment.isEmpty() || gp.memoryJournal != null && gp.memoryJournal.has(gate.requiredFragment));
    }

    /** Returns the {col, row} of a named spawn point, or null if not found. */
    public int[] getNamedSpawnPoint(String id) {
        return namedSpawnPoints.get(id);
    }

    public void registerCameraShake(int wx, int wy, int w, int h, String intensity) {
        cameraShakes.add(new PixelEvent<>(wx, wy, w, h, intensity));
    }

    public void registerThoughtTrigger(int wx, int wy, int w, int h, ThoughtData data) {
        thoughtTriggers.add(new PixelEvent<>(wx, wy, w, h, data));
    }

    /** @param skill node of the skill tree that comes back with it, or empty */
    public void registerFragmentTrigger(int wx, int wy, int w, int h, String fragmentId, boolean oneShot, String skill) {
        fragmentTriggers.add(new PixelEvent<>(wx, wy, w, h, new FragmentTriggerData(fragmentId, oneShot, skill)));
    }

    public void registerBossIntroTrigger(int wx, int wy, int w, int h, String bossName, boolean oneShot) {
        bossIntroTriggers.add(new PixelEvent<>(wx, wy, w, h, new BossIntroData(bossName, oneShot)));
    }

    public void registerSpawnZone(int worldX, int worldY, int areaW, int areaH,
                                   String monsterType, int maxAmount, int intervalFrames,
                                   boolean confined, int activationRange,
                                   int totalLimit, String lootItem, String lootFragment) {
        registerSpawnZone(worldX, worldY, areaW, areaH, null,
                          monsterType, maxAmount, intervalFrames,
                          confined, activationRange, totalLimit, lootItem, lootFragment);
    }

    public void registerSpawnZone(int worldX, int worldY, int areaW, int areaH,
                                   IntPolygon poly,
                                   String monsterType, int maxAmount, int intervalFrames,
                                   boolean confined, int activationRange,
                                   int totalLimit, String lootItem, String lootFragment) {
        spawnZones.add(new SpawnZoneData(worldX, worldY, areaW, areaH, poly,
                                         monsterType, maxAmount, intervalFrames,
                                         confined, activationRange, totalLimit,
                                         lootItem, lootFragment));
        System.out.println("EventHandler: SpawnZone registered " + monsterType
            + (poly != null ? " [polygon]" : " [rect]")
            + " max=" + maxAmount + " interval=" + intervalFrames + "f"
            + " confined=" + confined + " activationRange=" + activationRange + " tiles"
            + " totalLimit=" + totalLimit + " lootItem=" + lootItem
            + " lootFragment=" + lootFragment);
    }

    /** Called every game frame (play state) to tick spawn zone timers. */
    public void updateSpawnZones() {
        tickScenery();
        if (spawnZones.isEmpty()) return;
        for (SpawnZoneData zone : spawnZones) {
            boolean forMistakes = zone.after.endsWith(WRONG);
            if (!forMistakes && !isMarked(zone.after) || !zone.raises.isBlank() && isMarked(zone.raises)) continue;
            if (zone.puddle > 0) {
                if (--zone.puddle == 0) crawlOut(zone);
                continue;
            }
            // Purge slots whose monster has died (slot nulled by GamePanel)
            zone.trackedSlots.removeIf(idx ->
                idx < 0 || idx >= gp.monster.length || gp.monster[idx] == null);

            if (forMistakes && zone.owed <= 0) continue;

            // If totalLimit is set, check if all spawned monsters have been killed
            if (zone.totalLimit > 0 && zone.totalSpawned >= zone.totalLimit
                    && zone.trackedSlots.isEmpty() && !zone.lootGiven) {
                // All monsters from this zone are dead, award loot
                zone.lootGiven = true;
                mark(zone.raises);
                if (!zone.lootItem.isEmpty()) {
                    entity.Entity item = gp.mapObjectLoader.createEntityByName(zone.lootItem);
                    if (item != null && gp.player.canObtainItem(item)) {
                        gp.ui.news.got(item, 1);
                    } else if (item != null) {
                        gp.ui.news.no("Your bag is full: no room for the " + item.name + ".");
                    }
                }
                if (!zone.lootFragment.isEmpty() && gp.memoryJournal != null) {
                    data.MemoryJournal.MemoryFragment frag = gp.memoryJournal.collect(zone.lootFragment);
                    if (frag != null && gp.memoryFlashback != null) {
                        gp.memoryFlashback.trigger(frag);
                    }

                }
                continue; // zone is complete, nothing left to spawn
            }

            // If totalLimit reached, don't spawn more, just wait for remaining to die
            if (zone.totalLimit > 0 && zone.totalSpawned >= zone.totalLimit) {
                // used up, but somebody has a quest for them: they come again, the loot does not
                if (zone.lootGiven && zone.trackedSlots.isEmpty() && gp.questManager.wants(zone.monsterType)) zone.totalSpawned = 0;
                else continue;
            }

            // Still at cap, nothing to do yet
            if (zone.trackedSlots.size() >= zone.maxAmount) continue;

            // Activation range check: only spawn when player is within N tiles of the zone
            if (zone.activationRange > 0) {
                int px = gp.player.worldX + gp.tileSize / 2;
                int py = gp.player.worldY + gp.tileSize / 2;
                int zCenterX = zone.worldX + zone.areaW / 2;
                int zCenterY = zone.worldY + zone.areaH / 2;
                int distTiles = (int)(Math.max(Math.abs(px - zCenterX), Math.abs(py - zCenterY)) / gp.tileSize);
                if (distTiles > zone.activationRange) continue;
            }

            // Tick the respawn timer only when a slot is free
            zone.spawnTimer++;
            if (zone.spawnTimer < zone.intervalFrames) continue;
            zone.spawnTimer = 0;

            // Find a free monster slot
            int slot = -1;
            for (int i = 0; i < gp.monster.length; i++) {
                if (gp.monster[i] == null) { slot = i; break; }
            }
            if (slot < 0) continue;

            // Try up to 20 random tiles inside the zone; skip if another entity occupies it
            int ts   = gp.tileSize;
            int cols = Math.max(1, zone.areaW / ts);
            int rows = Math.max(1, zone.areaH / ts);
            Rect candidate = new Rect();
            int col = -1, row = -1;
            boolean found = false;
            for (int attempt = 0; attempt < 20; attempt++) {
                int tc = (zone.worldX / ts) + spawnRnd.nextInt(cols);
                int tr = (zone.worldY / ts) + spawnRnd.nextInt(rows);
                int wx = tc * ts;
                int wy = tr * ts;
                // For polygon zones, reject tiles whose centre falls outside the polygon
                if (zone.poly != null && !zone.poly.contains(wx + ts / 2, wy + ts / 2)) continue;
                // Use the standard monster solid area (matches MobSpawner)
                candidate.setBounds(wx + 12, wy + 8, 40, 48);
                // Reject positions too close to the player (within 3 tiles)
                int pCol = gp.player.worldX / ts;
                int pRow = gp.player.worldY / ts;
                if (Math.abs(tc - pCol) < 3 && Math.abs(tr - pRow) < 3 || !gp.mapManager.isSpawnTileClear(tc, tr)) continue;
                if (!overlapsAnyMonster(candidate)) {
                    col = tc; row = tr; found = true;
                    break;
                }
            }
            if (!found) continue; // all tiles occupied, try again next interval

            if (zone.ink) {
                zone.puddleX = col;
                zone.puddleY = row;
                zone.puddle = PUDDLE_TICKS;
                if (forMistakes) zone.owed--;
                continue;
            }
            if (forMistakes) zone.owed--;
            spawn(zone, slot, col, row);
        }
    }

    static final int PUDDLE_TICKS = 50;
    private static final Color INK = new Color(16, 10, 26), INK_RIM = new Color(74, 40, 110), INK_SHINE = new Color(150, 100, 210);

    private void crawlOut(SpawnZoneData zone) {
        for (int i = 0; i < gp.monster.length; i++) {
            if (gp.monster[i] != null) continue;
            spawn(zone, i, zone.puddleX, zone.puddleY);
            Entity m = gp.monster[i];
            if (m != null) m.generateParticle(m, m);
            gp.playSE(audio.SFX.SPLAT, 0.6f, 0.8f);
            return;
        }
    }

    /** The puddles the next ones crawl out of. Lie on the ground, under everybody. */
    public void drawPuddles(GdxRenderer g2) {
        for (SpawnZoneData zone : spawnZones) if (zone.puddle > 0) drawPuddle(gp, g2, zone.puddleX, zone.puddleY, zone.puddle);
        for (tile.interactiveTile t : gp.iTile) {
            if (t instanceof tile.IT_FightArea f) f.drawPuddles(g2);
            else if (t instanceof tile.IT_CrackedWall w) w.drawPuddles(g2);
        }
    }

    /** @param left ticks until somebody crawls out of it */
    static void drawPuddle(GamePanel gp, GdxRenderer g2, int col, int row, int left) {
        int p = 4, cx = col * gp.tileSize + gp.tileSize / 2 - gp.getCamWorldX() + gp.player.screenX;
        int cy = row * gp.tileSize + gp.tileSize * 3 / 4 - gp.getCamWorldY() + gp.player.screenY;
        float grown = Math.min(1f, (PUDDLE_TICKS - left) / 30f);
        int half = Math.round(9 * grown), high = Math.round(4 * grown), beat = left / 6 % 2;
        for (int y = -high; y <= high; y++) {
            int w = Math.round((half + beat) * (float) Math.sqrt(1 - y * y / (high * high + 1f)));
            g2.setColor(INK_RIM);
            g2.fillRect(cx - (w + 1) * p, cy + y * p, (2 * w + 2) * p, p);
            g2.setColor(INK);
            g2.fillRect(cx - w * p, cy + y * p, 2 * w * p, p);
        }
        g2.setColor(INK_SHINE);
        g2.fillRect(cx - half * 2, cy - high * 2, p * 2, p);
        g2.fillRect(cx + p * (beat + 1), cy - high * p - p * (2 + left % 12 / 4), p, p); // a bubble
    }

    private void spawn(SpawnZoneData zone, int slot, int col, int row) {
        entity.Entity m = gp.mapObjectLoader.createMonsterByName(zone.monsterType, col, row);
        if (m == null) return;
        if (zone.confined) {
            Rect confRect = (zone.poly != null)
                ? zone.poly.getBounds()
                : new Rect(zone.worldX, zone.worldY, zone.areaW, zone.areaH);
            m.confinementZone = confRect;
        }
        gp.monster[slot] = m;
        zone.trackedSlots.add(slot);
        zone.totalSpawned++;
    }

    /** Returns true if {@code rect} overlaps the solid area of any currently alive monster. */
    private boolean overlapsAnyMonster(Rect rect) {
        for (entity.Entity mon : gp.monster) {
            if (mon == null || !mon.alive || mon.dying) continue;
            Rect solid = mon.solidArea;
            int mx = mon.worldX + solid.x;
            int my = mon.worldY + solid.y;
            if (rect.intersects(mx, my, solid.width, solid.height)) return true;
        }
        return false;
    }

    // Reusable rectangle for player's world-space solid area
    private final Rect playerRect = new Rect();

    public void checkEvent() {
        int xDist = Math.abs(gp.player.worldX - previousEventX);
        int yDist = Math.abs(gp.player.worldY - previousEventY);
        if (Math.max(xDist, yDist) >= gp.tileSize) canTouchEvent = true;

        if (!canTouchEvent) return;

        // Compute player's world-space solid area once per frame
        playerRect.setBounds(
            gp.player.worldX + gp.player.solidArea.x,
            gp.player.worldY + gp.player.solidArea.y,
            gp.player.solidArea.width,
            gp.player.solidArea.height);

        for (PixelEvent<int[]> pe : healingPools) {
            if (playerRect.intersects(pe.hitbox)) {
                healingPool(GamePanel.dialogueState);
                return;
            }
        }

        for (PixelEvent<DamageTrapData> pe : damageTraps) {
            DamageTrapData trap = pe.data;
            if ((trap.repeatable || !trap.triggered) && playerRect.intersects(pe.hitbox)) {
                damageTrap(trap);
                return;
            }
        }

        // Gates checked BEFORE dialogues, blocking barriers take priority.
        for (PixelEvent<LevelGateData> pe : levelGates) {
            if (playerRect.intersects(pe.hitbox) && triggerLevelGate(pe)) return;
        }

        for (PixelEvent<MemoryGateData> pe : memoryGates) {
            if (playerRect.intersects(pe.hitbox) && triggerMemoryGate(pe)) return;
        }

        for (PixelEvent<DialogueData> pe : dialogueTriggers) {
            DialogueData dd = pe.data;
            if ((!dd.oneShot || !dd.triggered) && playerRect.intersects(pe.hitbox)) {
                triggerDialogue(dd);
                return;
            }
        }

        for (PixelEvent<ThoughtData> pe : thoughtTriggers) {
            ThoughtData td = pe.data;
            if ((!td.oneShot || !td.triggered) && playerRect.intersects(pe.hitbox) && isMarked(td.after) && (td.mark.isBlank() || !isMarked(td.mark))) {
                triggerThought(td);
            }
        }

        for (PixelEvent<CheckpointData> pe : checkpoints) {
            if (playerRect.intersects(pe.hitbox)) {
                triggerCheckpoint(pe.data);
                return;
            }
        }

        for (PixelEvent<QuestTriggerData> pe : questTriggers) {
            QuestTriggerData qt = pe.data;
            if ((!qt.oneShot || !qt.triggered) && playerRect.intersects(pe.hitbox)) {
                triggerQuestEvent(qt);
                return;
            }
        }

        for (PixelEvent<FragmentTriggerData> pe : fragmentTriggers) {
            FragmentTriggerData ft = pe.data;
            if ((!ft.oneShot || !ft.triggered) && playerRect.intersects(pe.hitbox)) {
                triggerFragmentEvent(ft);
                return;
            }
        }

        for (PixelEvent<BossIntroData> pe : bossIntroTriggers) {
            BossIntroData bi = pe.data;
            if ((!bi.oneShot || !bi.triggered) && playerRect.intersects(pe.hitbox)) {
                triggerBossIntro(bi);
                return;
            }
        }

        for (PixelEvent<String> pe : cameraShakes) {
            if (playerRect.intersects(pe.hitbox)) {
                applyCameraShake(pe.data);
                touchConsumed();
                return;
            }
        }

        // Map transitions checked last so gameplay events fire first.
        // In multiplayer the server is authoritative for map transitions: it detects the same
        // trigger server-side (world.py _build_events) and sends "trigger" + "map_change", the
        // latter forcing a reconnect to the target map's server. Firing changeMap() locally here
        // too would load whatever TMX happens to be cached under that map id, which single-player
        // exploration may have already populated with a different (non-server) copy.
        if (goesIntoHole()) return;
        for (PixelEvent<MapTransition> pe : mapTransitions) {
            if (playerRect.intersects(pe.hitbox)) {
                // BLE co-op: the host owns which map the session is on, so route the transition
                // through the session rather than changing map locally. A host changes map and
                // takes the guests with it; a guest asks the host. Without this a BLE player who
                // walked through a door silently stayed put, since the branch below only ever
                // handled the TCP path and single-player.
                if (gp.bleSession != null && gp.bleSession.isActive()) {
                    gp.bleSession.requestMapTransition(pe.data.mapId, pe.data.spawnCol, pe.data.spawnRow);
                    touchConsumed();
                    return;
                }
                if (gp.multiplayerMode) {
                    requestMultiplayerMapIfNeeded(pe.data.mapId);
                    continue;
                }
                MapTransition mt = pe.data;
                lastTriggerCol = pe.hitbox.x / gp.tileSize;
                lastTriggerRow = pe.hitbox.y / gp.tileSize;
                gp.mapManager.nextSpawnId = (mt.spawnId != null) ? mt.spawnId : "";
                touchConsumed();
                if (!gp.mapManager.knows(mt.mapId)) blocked(UNPAINTED);
                else gp.mapManager.startTransition(mt.mapId, mt.spawnCol, mt.spawnRow, exit(pe.hitbox, mt.mapId, true));
                return;
            }
        }
    }

    /**
     * Multiplayer counterpart to the single-player startTransition() calls above: instead of
     * loading a map locally, ask the server for it, so the server (authoritative for what maps
     * actually exist and which one the trigger really points to) decides what happens next.
     * Skips the request if this exact id is already streamed and cached from the server this
     * session, walking back into an already-visited area shouldn't re-trigger a fetch.
     */
    private void requestMultiplayerMapIfNeeded(String targetMapId) {
        if (targetMapId == null || targetMapId.isEmpty()) return;
        if (gp.mpClient == null || !gp.mpClient.isConnected()) return;
        if (gp.mpClient.mapStreamer.hasCachedServerMap(targetMapId)) return;
        gp.mpClient.sendMapRequest(targetMapId);
    }

    // ---- Event Actions -------------------------------------------------------

    public void healingPool(int gameState) {
        if (!gp.keyH.enterPressed) return;
        gp.gameState = gameState;
        gp.player.attackCanceled = true;
        gp.player.life  = gp.player.maxLife;
        gp.player.mana  = gp.player.maxMana;
        gp.aSetter.setMonster();
        eventMaster.startDialogue(eventMaster, 0);
        touchConsumed();
    }

    void damageTrap(DamageTrapData trap) {
        if (gp.player.invincible) return;
        int dmg = gp.player.soften(trap.damage);
        gp.player.onHitByEnemy(dmg, gp.player.worldX, gp.player.worldY, 0);
        if (!trap.repeatable) trap.triggered = true;
        touchConsumed();
    }

    private void triggerDialogue(DialogueData data) {
        // Set the eventMaster's active dialogue to the custom message and show it
        String[][] d = eventMaster.ensureDialogues();
        if (d[0] == null) d[0] = new String[1];
        d[0][0] = data.message;
        eventMaster.startDialogue(eventMaster, 0);
        gp.gameState = GamePanel.dialogueState;
        if (data.oneShot) data.triggered = true;
        touchConsumed();
    }

    private void triggerThought(ThoughtData data) {
        if (gp.thoughts == null) return;
        gp.thoughts.show(data.message, data.linger, data.delay, data.voice);
        mark(data.mark);
        if (data.oneShot) data.triggered = true;
        // No touchConsumed(), thoughts are non-blocking, player keeps walking
    }

    /** @return true if the player was blocked (consume touch), false if passed silently. */
    private boolean triggerLevelGate(PixelEvent<LevelGateData> at) {
        LevelGateData gate = at.data;
        if (!gate.targetMap.isEmpty() && !gp.multiplayerMode && !gp.mapManager.knows(gate.targetMap)) return blocked(UNPAINTED);
        // If this gate is permanently open, bypass all requirement checks
        if (gate.permanentOpen && gp.openedGates.contains(gate.gateId)) {
            if (!gate.targetMap.isEmpty()) {
                // Server-authoritative in multiplayer, see the mapTransitions loop above.
                if (gp.multiplayerMode) {
                    requestMultiplayerMapIfNeeded(gate.targetMap);
                    return false;
                }
                lastTriggerCol = gate.col;
                lastTriggerRow = gate.row;
                gp.mapManager.nextSpawnId = gate.spawnId != null ? gate.spawnId : "";
                gp.mapManager.startTransition(gate.targetMap, gate.targetCol, gate.targetRow, exit(at.hitbox, gate.targetMap, true));
                touchConsumed();
                return true;
            }
            return false;
        }

        boolean levelOk = (gate.minLevel <= 0 || gp.player.level >= gate.minLevel);
        boolean itemOk  = true;
        int itemIdx = -1;
        if (gate.requiredItem != null && !gate.requiredItem.isEmpty()) {
            itemIdx = gp.player.searchItemInInventory(gate.requiredItem);
            itemOk = (itemIdx != 999);
        }

        boolean fragmentOk = gate.requiredFragment.isEmpty()
            || (gp.memoryJournal != null && gp.memoryJournal.has(gate.requiredFragment));

        if (levelOk && itemOk && fragmentOk) {
            // Consume the item only if configured AND the gate is not permanent
            if (gate.consumeItem && !gate.permanentOpen && itemIdx >= 0 && itemIdx < gp.player.inventory.size()) {
                gp.player.inventory.remove(itemIdx);
            }
            // Mark gate as permanently open if configured
            if (gate.permanentOpen) {
                gp.openedGates.add(gate.gateId);
            }
            // Pass through (optionally transition map)
            if (!gate.targetMap.isEmpty()) {
                // Server-authoritative in multiplayer, see the mapTransitions loop above.
                if (gp.multiplayerMode) {
                    requestMultiplayerMapIfNeeded(gate.targetMap);
                    return false;
                }
                lastTriggerCol = gate.col;
                lastTriggerRow = gate.row;
                gp.mapManager.nextSpawnId = gate.spawnId != null ? gate.spawnId : "";
                gp.mapManager.startTransition(gate.targetMap, gate.targetCol, gate.targetRow, exit(at.hitbox, gate.targetMap, true));
                touchConsumed();
                return true;
            }
            // Requirements met, no transition, pass silently (don't block other events)
            return false;
        } else {
            return blocked(gate.blockedMessage);
        }
    }

    /** Not this way: two tiles back, and why. */
    private boolean blocked(String why) {
        switch (gp.player.direction) {
            case Entity.DIR_UP    -> gp.player.worldY += gp.tileSize * 2;
            case Entity.DIR_DOWN  -> gp.player.worldY -= gp.tileSize * 2;
            case Entity.DIR_LEFT  -> gp.player.worldX += gp.tileSize * 2;
            case Entity.DIR_RIGHT -> gp.player.worldX -= gp.tileSize * 2;
        }
        gp.screenShake.shakeLight();
        gp.player.hitFlashCounter = 10;
        gp.player.spriteNum = 1;
        gp.player.spriteCounter = 0;
        String[][] d = eventMaster.ensureDialogues();
        if (d[0] == null) d[0] = new String[1];
        d[0][0] = why;
        eventMaster.startDialogue(eventMaster, 0);
        gp.gameState = GamePanel.dialogueState;
        touchConsumed();
        return true;
    }

    /** Who came from there may go back there. */
    public void arrivedFrom(String map) {
        for (PixelEvent<MemoryGateData> g : memoryGates) if (map != null && map.equals(g.data.targetMap)) mark("gate" + g.data.col + "_" + g.data.row);
    }

    /** @return true if the player was blocked (consume touch), false if passed silently. */
    private boolean triggerMemoryGate(PixelEvent<MemoryGateData> at) {
        MemoryGateData mg = at.data;
        String known = "gate" + mg.col + "_" + mg.row; // who has been through it, from either side, may go again
        if (opens(mg)) {
            if (mg.targetMap != null && !mg.targetMap.isEmpty() && !gp.multiplayerMode && !gp.mapManager.knows(mg.targetMap)) return blocked(UNPAINTED);
            mark(known);
            if (mg.targetMap != null && !mg.targetMap.isEmpty()) {
                // Server-authoritative in multiplayer, see the mapTransitions loop above.
                if (gp.multiplayerMode) {
                    requestMultiplayerMapIfNeeded(mg.targetMap);
                    return false;
                }
                lastTriggerCol = mg.col;
                lastTriggerRow = mg.row;
                gp.mapManager.nextSpawnId = mg.spawnId != null ? mg.spawnId : "";
                gp.mapManager.startTransition(mg.targetMap, mg.targetCol, mg.targetRow, exit(at.hitbox, mg.targetMap, true));
                touchConsumed();
                return true;
            }
            // Requirements met, no transition, pass silently
            return false;
        } else {
            return blocked(mg.blockedMessage);
        }
    }

    private void triggerCheckpoint(CheckpointData cp) {
        if (!gp.keyH.enterPressed && !cp.silent) return;
        gp.player.life = gp.player.maxLife;
        gp.player.mana = gp.player.maxMana;
        gp.saveLoad.save(); // uncomment when SaveLoad is wired up
        if (!cp.silent) {
            String[][] d = eventMaster.ensureDialogues();
            if (d[0] == null) d[0] = new String[1];
            d[0][0] = "Checkpoint reached.\nHP and MP restored.";
            eventMaster.startDialogue(eventMaster, 0);
            gp.gameState = GamePanel.dialogueState;
        }
        touchConsumed();
    }

    private void triggerQuestEvent(QuestTriggerData qt) {
        if (gp.questManager != null) {
            gp.questManager.progress(qt.questId, qt.progress);
        }
        if (qt.oneShot) qt.triggered = true;
        touchConsumed();
    }

    private void triggerFragmentEvent(FragmentTriggerData ft) {
        if (gp.memoryJournal == null) return;
        if (!ft.skill.isBlank() && !gp.player.skillTree.isUnlocked(ft.skill)) {
            gp.player.skillTree.markUnlocked(ft.skill);
            gp.player.applySkillNodeEffect(ft.skill, true);
        }
        if (gp.memoryJournal.has(ft.fragmentId)) {
            // Already collected, mark triggered and move on silently
            ft.triggered = true;
            touchConsumed();
            return;
        }
        data.MemoryJournal.MemoryFragment frag = gp.memoryJournal.collect(ft.fragmentId);
        if (frag == null) {
            // Not registered via NPC, collect by id anyway (creates placeholder)
            gp.memoryJournal.addById(ft.fragmentId);
            frag = gp.memoryJournal.getFragment(ft.fragmentId);
        }
        if (frag != null && gp.memoryFlashback != null) {
            gp.memoryFlashback.trigger(frag);
        }
        if (ft.oneShot) ft.triggered = true;
        touchConsumed();
    }

    private void triggerBossIntro(BossIntroData bi) {
        Entity boss = gp.findBossByName(bi.bossName);
        if (boss == null) return; // boss not present/already defeated, skip silently, don't burn the trigger
        gp.bossIntroCutscene.start(boss);
        if (bi.oneShot) bi.triggered = true;
        touchConsumed();
    }

    private void applyCameraShake(String intensity) {
        switch (intensity.toLowerCase()) {
            case "light"  -> gp.screenShake.shakeLight();
            case "heavy"  -> gp.screenShake.shakeHeavy();
            default       -> gp.screenShake.shakeMedium();
        }
    }

    // ---- AABB Hit Test -------------------------------------------------------
    // (Removed: pixel-precise hitboxes are tested directly in checkEvent())

    /** Reusable return-path registration (tile-based for backward compatibility). */
    public void registerReturnTransition(int col, int row, String destinationMapId,
                                         int destCol, int destRow) {
        int ts = gp.tileSize;
        registerMapTransition(col * ts, row * ts, ts, ts,
                              destinationMapId, destCol, destRow, "");
    }

    // ---- Helpers -------------------------------------------------------------

    private void touchConsumed() {
        canTouchEvent = false;
        previousEventX = gp.player.worldX;
        previousEventY = gp.player.worldY;
    }

    // ---- Debug visualisation --------------------------------------------------

    /** Draws coloured outlines for every registered event zone. Called by RenderPipeline. */
    public void drawEventDebug(GdxRenderer g2,
                               int playerWorldX, int playerWorldY,
                               int pScreenX,     int pScreenY,
                               int tileSize) {
        Font   labelFont = new Font("Arial", Font.BOLD, 10);
        Stroke oldStroke = g2.getStroke();
        g2.setFont(labelFont);
        g2.setStroke(new Stroke(2f));
        g2.setAlpha(0.75f);

        // Map transitions, magenta
        drawEventLayer(g2, mapTransitions,   playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(255,   0, 255), "WARP");
        // Healing pools, bright green
        drawEventLayer(g2, healingPools,     playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(  0, 220,  80), "HEAL");
        // Damage traps, bright red
        drawEventLayer(g2, damageTraps,      playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(220,  40,  40), "TRAP");
        // Dialogue triggers, yellow
        drawEventLayer(g2, dialogueTriggers, playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(255, 230,   0), "DIAL");
        // Level gates, orange
        drawEventLayer(g2, levelGates,       playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(255, 140,   0), "GATE");
        // Checkpoints, cyan
        drawEventLayer(g2, checkpoints,      playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(  0, 220, 220), "SAVE");
        // Quest triggers, purple
        drawEventLayer(g2, questTriggers,    playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(180,  80, 255), "QUEST");
        // Camera shakes, white
        drawEventLayer(g2, cameraShakes,     playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color(220, 220, 220), "SHAKE");
        // Memory gates, deep blue
        drawEventLayer(g2, memoryGates,      playerWorldX, playerWorldY, pScreenX, pScreenY,
                       new Color( 60,  80, 255), "MEM");

        // Water zones, light blue filled + outline (supports both rectangles and polygons)
        int camOffX = pScreenX - playerWorldX;
        int camOffY = pScreenY - playerWorldY;
        // Save/restore the translate offset (the only transform state the gfx facade tracks).
        float savedTx = g2.getTranslateX();
        float savedTy = g2.getTranslateY();
        g2.translate(camOffX, camOffY);
        g2.setAlpha(0.25f);
        g2.setColor(new Color(80, 160, 255));
        // TODO(gfx-stage5): GdxRenderer.fill/draw(Shape) only handle Rect/Ellipse/Polygon, not
        // IntPolygon, polygon water/spawn zones won't render in debug overlay until that branch
        // is added. Rect zones render fine. Debug-only; no gameplay impact.
        for (Shape wz : waterZones) g2.fill(wz);
        g2.setAlpha(0.75f);
        g2.setColor(new Color(80, 160, 255));
        for (Shape wz : waterZones) {
            g2.draw(wz);
            Rect b = wz.getBounds();
            g2.drawString("WATER", b.x + 3, b.y + 13);
        }
        g2.setTranslate(savedTx, savedTy);

        // Spawn zones, draw exact polygon when present, otherwise fall back to AABB rect
        g2.setTranslate(savedTx, savedTy); // ensure we're back on the default transform
        g2.translate(camOffX, camOffY);    // switch to world-space camera transform
        g2.setAlpha(0.30f);
        g2.setColor(new Color(255, 160, 0));
        for (SpawnZoneData sz : spawnZones) {
            if (sz.poly != null) {
                g2.fill(sz.poly);
            } else {
                g2.fillRect(sz.worldX, sz.worldY, sz.areaW, sz.areaH);
            }
        }
        g2.setAlpha(0.85f);
        g2.setColor(new Color(255, 160, 0));
        for (SpawnZoneData sz : spawnZones) {
            if (sz.poly != null) {
                g2.draw(sz.poly);
                Rect zb = sz.poly.getBounds();
                g2.drawString("ZONE:" + sz.monsterType, zb.x + 3, zb.y + 13);
            } else {
                g2.drawRect(sz.worldX, sz.worldY, sz.areaW, sz.areaH);
                g2.drawString("ZONE:" + sz.monsterType, sz.worldX + 3, sz.worldY + 13);
            }
        }
        g2.setTranslate(savedTx, savedTy); // restore before drawing spawn points

        // Named spawn points, lime
        g2.setColor(new Color(160, 255, 80));
        for (Map.Entry<String, int[]> e : namedSpawnPoints.entrySet()) {
            int[] pos = e.getValue();  // [col, row]
            int sx = pos[0] * tileSize - playerWorldX + pScreenX;
            int sy = pos[1] * tileSize - playerWorldY + pScreenY;
            g2.drawRect(sx, sy, tileSize, tileSize);
            g2.drawString("SP:" + e.getKey(), sx + 3, sy + 13);
        }

        g2.setStroke(oldStroke);
        g2.setAlpha(1f);
    }

    /** Draws one pixel-precise event layer with a given colour and label. */
    private <T> void drawEventLayer(GdxRenderer g2, List<PixelEvent<T>> events,
                                    int playerWorldX, int playerWorldY,
                                    int pScreenX, int pScreenY,
                                    Color color, String label) {
        g2.setColor(color);
        for (PixelEvent<T> pe : events) {
            int sx = pe.hitbox.x - playerWorldX + pScreenX;
            int sy = pe.hitbox.y - playerWorldY + pScreenY;
            g2.drawRect(sx, sy, pe.hitbox.width - 1, pe.hitbox.height - 1);
            g2.drawString(label, sx + 3, sy + 13);
        }
    }

    // ---- Legacy public helpers (kept for AssetSetter / external callers) -----

    public void setDialogue() {
        eventMaster.ensureDialogues()[0][0] =
            "All your health and mana has been restored.\nYou feel refreshed.  \n( Game saved )";
    }
}
