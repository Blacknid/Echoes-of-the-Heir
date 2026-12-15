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

    final List<Shape> waterZones = new ArrayList<>();

    final List<SpawnZoneData> spawnZones = new ArrayList<>();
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
        String fragmentId; boolean oneShot, triggered;
        FragmentTriggerData(String fid, boolean one) { fragmentId=fid; oneShot=one; triggered=false; }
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
        eventMaster = new Entity(gp);
        eventMaster.ensureDialogues()[0][0] = "You've restored your health and mana at the Campfire.";
    }

    public void reset() {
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
        spawnZones.clear();
        canTouchEvent = true;
        previousEventX = gp.player.worldX;
        previousEventY = gp.player.worldY;
        // Clear MobSpawner zones, they are re-registered per map from Tiled
        gp.mobSpawner.clearZones();
    }

    public void registerWaterZone(int wx, int wy, int w, int h) {
        waterZones.add(new Rect(wx, wy, Math.max(1, w), Math.max(1, h)));
    }

    public void registerWaterZone(Shape shape) {
        waterZones.add(shape);
    }

    public boolean isInWaterZone(int x, int y, int w, int h) {
        int pw = Math.max(1, w);
        int ph = Math.max(1, h);
        for (Shape zone : waterZones) {
            if (zone.intersects(x, y, pw, ph)) return true;
        }
        return false;
    }

    public void registerMapTransition(int wx, int wy, int w, int h,
                                      String mapId, int spawnCol, int spawnRow, String spawnId) {
        mapTransitions.add(new PixelEvent<>(wx, wy, w, h,
            new MapTransition(mapId, spawnCol, spawnRow, spawnId)));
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
        levelGates.add(new PixelEvent<>(wx, wy, w, h,
            new LevelGateData(col, row, minLevel, blockedMessage,
                              targetMap, targetCol, targetRow, spawnId,
                              requiredItem, consumeItem, requiredFragment,
                              permanentOpen, gateId)));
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
                                   int targetCol, int targetRow, String spawnId) {
        int col = wx / gp.tileSize, row = wy / gp.tileSize;
        memoryGates.add(new PixelEvent<>(wx, wy, w, h,
            new MemoryGateData(col, row, requiredFragments, blockedMessage,
                               targetMap, targetCol, targetRow, spawnId)));
    }

    /** Every event on this map that leads to another one. Doors are objects, not events. */
    public List<WorldGuide.Exit> exits() {
        List<WorldGuide.Exit> out = new ArrayList<>();
        for (var e : mapTransitions) addExit(out, e.hitbox, e.data.mapId);
        for (var e : memoryGates)    addExit(out, e.hitbox, e.data.targetMap);
        for (var e : levelGates)     addExit(out, e.hitbox, e.data.targetMap);
        return out;
    }

    private static void addExit(List<WorldGuide.Exit> out, Rect box, String map) {
        if (map != null && !map.isBlank()) out.add(new WorldGuide.Exit(map, box.x + box.width / 2, box.y + box.height / 2));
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

    public void registerFragmentTrigger(int wx, int wy, int w, int h, String fragmentId, boolean oneShot) {
        fragmentTriggers.add(new PixelEvent<>(wx, wy, w, h, new FragmentTriggerData(fragmentId, oneShot)));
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
        if (spawnZones.isEmpty()) return;
        for (SpawnZoneData zone : spawnZones) {
            // Purge slots whose monster has died (slot nulled by GamePanel)
            zone.trackedSlots.removeIf(idx ->
                idx < 0 || idx >= gp.monster.length || gp.monster[idx] == null);

            // If totalLimit is set, check if all spawned monsters have been killed
            if (zone.totalLimit > 0 && zone.totalSpawned >= zone.totalLimit
                    && zone.trackedSlots.isEmpty() && !zone.lootGiven) {
                // All monsters from this zone are dead, award loot
                zone.lootGiven = true;
                if (!zone.lootItem.isEmpty()) {
                    entity.Entity item = gp.mapObjectLoader.createEntityByName(zone.lootItem);
                    if (item != null && gp.player.canObtainItem(item)) {
                        gp.ui.addMessage("You obtained " + item.name + "!",
                            new Color(255, 230, 100));
                    } else if (item != null) {
                        gp.ui.addMessage("You found " + item.name + ", but your inventory is full!",
                            new Color(255, 100, 100));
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
            if (zone.totalLimit > 0 && zone.totalSpawned >= zone.totalLimit) continue;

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
                if (Math.abs(tc - pCol) < 3 && Math.abs(tr - pRow) < 3) continue;
                if (!overlapsAnyMonster(candidate)) {
                    col = tc; row = tr; found = true;
                    break;
                }
            }
            if (!found) continue; // all tiles occupied, try again next interval

            entity.Entity m = gp.mapObjectLoader.createMonsterByName(zone.monsterType, col, row);
            if (m != null) {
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
        }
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
            if (playerRect.intersects(pe.hitbox) && triggerLevelGate(pe.data)) return;
        }

        for (PixelEvent<MemoryGateData> pe : memoryGates) {
            if (playerRect.intersects(pe.hitbox) && triggerMemoryGate(pe.data)) return;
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
            if ((!td.oneShot || !td.triggered) && playerRect.intersects(pe.hitbox)) {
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
                gp.startTransition(mt.mapId, mt.spawnCol, mt.spawnRow);
                touchConsumed();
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
        int dmg = Math.max(1, trap.damage - gp.player.defense);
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
        gp.thoughts.show(data.message, data.linger, data.delay);
        if (data.oneShot) data.triggered = true;
        // No touchConsumed(), thoughts are non-blocking, player keeps walking
    }

    /** @return true if the player was blocked (consume touch), false if passed silently. */
    private boolean triggerLevelGate(LevelGateData gate) {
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
                gp.startTransition(gate.targetMap, gate.targetCol, gate.targetRow);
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
                gp.startTransition(gate.targetMap, gate.targetCol, gate.targetRow);
                touchConsumed();
                return true;
            }
            // Requirements met, no transition, pass silently (don't block other events)
            return false;
        } else {
            // Snap player back 2 tiles, reset walk frame, then show dialogue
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
            d[0][0] = gate.blockedMessage;
            eventMaster.startDialogue(eventMaster, 0);
            gp.gameState = GamePanel.dialogueState;
            touchConsumed();
            return true;
        }
    }

    /** @return true if the player was blocked (consume touch), false if passed silently. */
    private boolean triggerMemoryGate(MemoryGateData mg) {
        int collected = (gp.memoryJournal != null) ? gp.memoryJournal.getCount() : 0;
        if (collected >= mg.requiredFragments) {
            if (mg.targetMap != null && !mg.targetMap.isEmpty()) {
                // Server-authoritative in multiplayer, see the mapTransitions loop above.
                if (gp.multiplayerMode) {
                    requestMultiplayerMapIfNeeded(mg.targetMap);
                    return false;
                }
                lastTriggerCol = mg.col;
                lastTriggerRow = mg.row;
                gp.mapManager.nextSpawnId = mg.spawnId != null ? mg.spawnId : "";
                gp.startTransition(mg.targetMap, mg.targetCol, mg.targetRow);
                touchConsumed();
                return true;
            }
            // Requirements met, no transition, pass silently
            return false;
        } else {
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
            d[0][0] = mg.blockedMessage;
            eventMaster.startDialogue(eventMaster, 0);
            gp.gameState = GamePanel.dialogueState;
            touchConsumed();
            return true;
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
        gp.ui.addMessage("Memory fragment found: " + ft.fragmentId,
            new Color(180, 140, 255));
        if (ft.oneShot) ft.triggered = true;
        touchConsumed();
    }

    private void triggerBossIntro(BossIntroData bi) {
        entity.Boss boss = gp.findBossByName(bi.bossName);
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
