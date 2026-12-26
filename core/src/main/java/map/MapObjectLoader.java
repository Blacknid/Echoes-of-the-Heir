package map;

import java.util.HashMap;
import java.util.Map;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import audio.SFX;
import gfx.Color;
import gfx.geom.IntPolygon;
import data.ItemFactory;
import data.MonsterFactory;
import entity.BossMonster;
import entity.Entity;
import entity.NPC_Generic;
import main.GamePanel;
import object.OBJ_Arrow;
import object.OBJ_Chest;
import object.OBJ_Coins;
import object.OBJ_Door;
import object.OBJ_Gem;
import object.OBJ_Heart;
import object.OBJ_Key;
import object.OBJ_ManaCrystal;
import object.OBJ_Potion;
import object.OBJ_Tent;
import object.OBJ_Torch;
import object.OBJ_Tower;
import tile.IT_Coins;
import tile.IT_Gate;
import tile.IT_Grass;
import tile.IT_GrassPatch;
import tile.IT_InkWall;
import tile.IT_Lever;
import tile.IT_Pot;
import tile.IT_Spike;
import tile.IT_Prop;
import util.ResourceCache;

/**
 * Full Tiled-to-Game pipeline: loads objects, monsters, NPCs, interactive tiles,
 * events, and map-level properties from TMX files.
 *
 * MAP-LEVEL PROPERTIES (set in Tiled: Map - Properties):
 *   mapName       (String)  display name shown in UI
 *   music         (String)  "theme" | integer SFX index
 *   weather       (String)  CLEAR (default) | RAIN | STORM | SNOW | SHOWERS (dry, with rain
 *                           every few minutes) | INDOORS (hears those showers from inside)
 *   weatherCycle  (bool)    true (default) enables day/night + auto weather;
 *                           false disables both cycles for this map
 *   ambientLight  (float)   0.0 (bright) to 0.95 (very dark)
 *   nightColor    (String)  "#rrggbb" tint for this map's darkness (default: deep indigo)
 *   lightLevel    (int)     0=day 1=dusk 2=night 3=dawn
 *   spawnCol/Row  (int)     default map spawn tile
 *   bgColor       (String)  "#rrggbb" background clear color
 *   dialogueTrigger (String) Message shown to the player once when they spawn on this map
 *   clouds        (bool)    true enables drifting cloud shadows for this map (default false)
 *   fireflies     (bool)    true enables glowing fireflies for this map (default false)
 *   particles     (String)  in the air, separated by commas: pollen petals spores ash mist dust embers
 *   lightBeams    (String)  sun | moon | cave: pixelated beams of light across the map
 *   drips         (bool)    drops fall from above onto the WaterZones
 *   nightDarkness (float)   how dark nights get where ambientLight is not set (default 0.95)
 *
 * ENTITY PROPERTIES (custom Tiled properties on any object):
 *   facing        (String)  up|down|left|right
 *   id            (String)  persistent object ID for save state
 *   invisible     (bool)    skip draw (for hidden triggers)
 *   freePlace     (bool)    InteractiveTiles: use the exact x/y instead of snapping to the tile grid
 *
 * MONSTER PROPERTIES:
 *   level         (int)     scales HP (+50%/level) and ATK (+25%/level)
 *   aggroRange    (int)     aggro detection radius in pixels
 *   wanderRadius  (int)     max idle-wander offset in pixels
 *
 * NPC PROPERTIES:
 *   dialogue0-4        (String)  override first line of each built-in dialogue set (use \n for newline)
 *   wanderRadius       (int)     max idle-wander pixel offset from spawn
 *   staticNPC          (bool)    stand still forever, no wander or pathfinding
 *   guardMode          (bool)    stand still AND face the player every tick;
 *                                start walking when onPath is set to true (e.g. via speak())
 *   walkToCol/Row      (int)     single-destination: walk here after interact, re-enter guardMode on arrival
 *   walkToDialogueSet  (int)     dialogue set to use permanently once walkTo destination is reached
 *   step<N>_walkToCol  (int)     STEP CHAIN step N: walk to this column after speaking (omit = final stop)
 *   step<N>_walkToRow  (int)     step N: row partner of walkToCol
 *   step<N>_dialogue   (int)     step N: dialogue set to play (optional, defaults to N itself)
 *                                Step chain auto-advances on each arrival; re-enters guardMode between steps.
 *   speed              (int)     movement speed override in pixels per tick (default 1)
 *   collision          (bool)    whether NPC blocks player movement (default true)
 *   name               (String)  display name in the dialogue UI header
 *   onSpeakQuestId     (String)  quest ID to progress every time player talks to this NPC
 *   onSpeakQuestAmount (int)     how much to add to the quest per speak event (default 1)
 *   requiredItem       (String)  item name the player must have to trigger the alternate dialogue
 *   requiredItemDialogueSet (int) which dialogue set to use when the player has the item (default 0)
 *
 * OBJECT PROPERTIES:
 *   amount        (int)     stack count for Potion/Key/Arrow/Coins
 *   opened        (bool)    Chest starts opened
 *   lightRadius   (int)     Torch custom light radius
 *   lightColor    (String)  Torch "#rrggbb" light tint
 *   spawnId       (String)  Door: named spawn point id on target map
 *   spawnDirection(String)  Door: direction player faces on arrival
 *
 *   Light object (type="Light" or "Lighting" in Tiled):
 *   lightRadius   (int)     light radius in tiles (default 4)
 *   lightColor    (String)  "#rrggbb" hex color tint (default: warm orange)
 *
 * PER-TILE PROPERTIES (set on individual tiles inside a tileset in Tiled):
 * depthSort (bool) Depth-sort THIS tile against entities, player walks behind it
 *                           when approaching from above, and in front when coming from below.
 *                           Ideal for campfires, barrels, trees, etc.
 *                           Example: select campfire tile → Custom Properties → add bool "depthSort" = true
 *   sortYOffset   (int)     Shift the tile's depth-sort anchor in pixels (default 0 = tile bottom).
 *                           Use a NEGATIVE value to move the anchor UP (e.g. -32 moves it to tile centre).
 *                           Tiles with sortYOffset != 0 are automatically depth-sorted.
 *   foreground    (bool)    Force tile to always draw ON TOP of all entities (e.g. building roofs).
 *   background    (bool)    Force tile to never depth-sort (always behind entities).
 *
 * LAYER PROPERTIES (set on tile layers in Tiled):
 * background (bool) Force ALL tiles on this layer to background, drawn first, behind entities.
 *                           Overrides tileset-level depthSort. Use for Ground layers with mixed tilesets.
 *   depthSort     (bool)    Force ALL tiles on this layer to depth-sort against entities.
 *   foreground    (bool)    Force ALL tiles on this layer to always draw above entities.
 *
 * EVENT TYPES (Events objectgroup):
 *   MapTransition   targetMap, targetCol, targetRow, spawnId
 *   HealingPool     (no extra properties)
 *   DamageTrap      damage (int), repeatable (bool, default true)
 *   DialogueTrigger message (String), speaker (String), oneShot (bool)
 *   Lighting        point/marker-based static light with lightRadius/lightColor
 *   LevelGate       minLevel (int), message (String),
 *                   targetMap/targetCol/targetRow (optional, if passable above minLevel)
 *   Checkpoint      silent (bool)
 *   QuestTrigger    questId (String), progress (int), oneShot (bool)
 *   QuestDefinition questId (String), questName (String), questDesc (String), target (int)
 *   SpawnPoint      id (String) named spawn location referenced by door spawnId
 *                   arrivalOnly (bool) not where the map starts you by default; set by the map editor
 *   LightCurtain    the great light between a cave (below it) and the land outside on the same map
 *                   ambientLight (float, 0.7), nightColor (#0b0a1e), particles (spores): those of the cave
 *   CameraShake     intensity: "light"|"medium"|"heavy"
 *   SpawnZone       monster (String, default "MON_monster"), maxAmount (int, default 5),
 *                   interval (int frames, default 300 = 5 s at 60 fps)
 * Rectangle area, mobs spawn randomly inside it up to maxAmount.
 *
 *   Mark, GreyZone, KeyHint and the properties after / until / raises: see MODDING.md, "Marks"
 *
 * MONSTER AREA (Monsters layer, rectangle object):
 *   monster (String)  entity type to spawn (e.g. "MON_monster")
 *   count   (int)     how many to spawn randomly in the area
 *
 * TYPE DETECTION: reads Tiled 1.8 "type" attribute AND Tiled 1.9+ "class" attribute.
 * AREA EVENTS: MapTransition/HealingPool/DamageTrap on rectangles cover every tile.
 */
public class MapObjectLoader {

    // Music name to SFX index (extend when adding new music tracks to SFX.java)
    private static final Map<String, Integer> MUSIC_MAP = new HashMap<>();
    static {
        MUSIC_MAP.put("theme",   SFX.MAIN_THEME);
        MUSIC_MAP.put("dungeon", SFX.MAIN_THEME);
        MUSIC_MAP.put("boss",    SFX.MAIN_THEME);
    }

    private final GamePanel gp;

    public MapObjectLoader(GamePanel gp) {
        this.gp = gp;
    }

    /**
     * Read the map-level properties block and apply music, weather, ambient light,
     * map name, default spawn, and background colour.
     * Called automatically from GamePanel.changeMap() after loading tile layers.
     */
    public void loadMapProperties(String tmxPath) {
        try {
            Document doc = parseXmlResource(tmxPath);
            if (doc == null) return;
            applyMapProperties(doc.getDocumentElement());
        } catch (Exception e) {
            System.out.println("MapObjectLoader: Failed to load map properties: " + tmxPath);
            e.printStackTrace(System.out);
        }
    }

    /** The settings of the map one is on have changed (map editor). Where one arrives and its titles stay as they are. */
    public void changeMapProperties(Element map) {
        MapManager m = gp.mapManager;
        int col = m.defaultSpawnCol, row = m.defaultSpawnRow;
        boolean newGame = m.hasNewGameSpawn;
        applyMapProperties(map);
        m.defaultSpawnCol = col;
        m.defaultSpawnRow = row;
        m.hasNewGameSpawn = newGame;
        m.pendingDialogueTrigger = m.pendingActTitle = "";
        gp.cloudLayer.clearAll();
        gp.dustFogLayer.clearAll();
        gp.fireflyLayer.clearAll();
    }

    /** The map's property ambience, or null. */
    public String ambienceOf(String mapId) {
        try {
            String path = gp.mapManager.mapRegistry.get(mapId);
            Document doc = path == null ? null : parseXmlResource(path);
            return doc == null ? null : getStringProperty(doc.getDocumentElement(), "ambience", null);
        } catch (Exception e) {
            return null;
        }
    }

    /** What a map calls itself (its property mapName or actTitle), or its id in plain words. */
    public String mapName(String mapId) {
        try {
            String path = gp.mapManager.mapRegistry.get(mapId);
            Document doc = path == null ? null : parseXmlResource(path);
            String name = doc == null ? "" : getStringProperty(doc.getDocumentElement(), "mapName", "").trim();
            if (doc != null && name.isEmpty()) name = getStringProperty(doc.getDocumentElement(), "actTitle", "").trim();
            if (doc == null || !name.isEmpty()) return name;
            StringBuilder plain = new StringBuilder();
            for (String word : mapId.replaceAll("_(rework|interior)$", "").split("_")) {
                if (!word.isEmpty()) plain.append(plain.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            return plain.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Parse entity objectgroups (Objects, Monsters, NPCs, InteractiveTiles). */
    public void loadEntities(String tmxPath) {
        load(tmxPath, null, false);
    }

    /** Parse one kind of entity: "Objects", "Monsters", "NPCs" or "InteractiveTiles". */
    public void loadEntities(String tmxPath, String group) {
        load(tmxPath, group, false);
    }

    /** Parse only the Events objectgroup (MapTransitions, HealingPools, etc.). */
    public void loadEvents(String tmxPath) {
        clearEventLayerLights();
        gp.lightCurtain.forget(); // not with the map's settings: those are also read again on their own
        load(tmxPath, null, true);
    }

    /**
     * Resolve an objectgroup layer name to one of the standard names,
     * using case-insensitive matching with common aliases.
     * Returns the canonical name or "Unknown" if unrecognized.
     */
    private String resolveObjectGroupName(String layerName) {
        String name = groupName(layerName);
        if ("Unknown".equals(name) && layerName != null && !layerName.isEmpty()) {
            System.out.println("MapObjectLoader WARN: Unrecognized objectgroup '" + layerName + "', skipping");
        }
        return name;
    }

    public static String groupName(String layerName) {
        if (layerName == null) return "Unknown";
        return switch (layerName.trim().toLowerCase()) {
            case "objects", "object"                                -> "Objects";
            case "monsters", "monster", "mobs", "mob", "enemies"   -> "Monsters";
            case "npcs", "npc"                                     -> "NPCs";
            case "interactivetiles", "interacttiles", "interactive" -> "InteractiveTiles";
            case "events", "event", "triggers"                     -> "Events";
            case "collision"                                       -> "Collision";
            default -> "Unknown";
        };
    }

    /** Where an object lies, in world pixels. {@code shaped}: worked out from a rotation or a drawn line. */
    private record Area(int x, int y, int w, int h, boolean shaped, boolean line) { }

    private static Area areaOf(Element obj, double sf) {
        double pixelX = Double.parseDouble(obj.getAttribute("x"));
        double pixelY = Double.parseDouble(obj.getAttribute("y"));
        String wAttr = obj.getAttribute("width");
        String hAttr = obj.getAttribute("height");
        double objW = wAttr.isEmpty() ? 0 : Double.parseDouble(wAttr);
        double objH = hAttr.isEmpty() ? 0 : Double.parseDouble(hAttr);

        int worldX = (int)(pixelX * sf);
        int worldY = (int)(pixelY * sf);
        int areaW  = (int)(objW * sf);
        int areaH  = (int)(objH * sf);
        boolean shaped = false;

        // Handle rotation for rectangle objects (explicit width/height)
        if (areaW > 0 && areaH > 0) {
            String rotStr = obj.getAttribute("rotation");
            double rotDeg = (rotStr != null && !rotStr.isEmpty())
                ? Double.parseDouble(rotStr) : 0.0;
            if (rotDeg != 0.0) {
                double rad = Math.toRadians(rotDeg);
                double cosR = Math.cos(rad);
                double sinR = Math.sin(rad);
                double[][] corners = {{0,0},{objW,0},{objW,objH},{0,objH}};
                double minPX = Double.MAX_VALUE, minPY = Double.MAX_VALUE;
                double maxPX = -Double.MAX_VALUE, maxPY = -Double.MAX_VALUE;
                for (double[] c : corners) {
                    double rx = c[0] * cosR - c[1] * sinR;
                    double ry = c[0] * sinR + c[1] * cosR;
                    if (rx < minPX) minPX = rx;
                    if (rx > maxPX) maxPX = rx;
                    if (ry < minPY) minPY = ry;
                    if (ry > maxPY) maxPY = ry;
                }
                worldX += (int)(minPX * sf);
                worldY += (int)(minPY * sf);
                areaW = (int)((maxPX - minPX) * sf);
                areaH = (int)((maxPY - minPY) * sf);
                shaped = true;
            }
        }

        // Expand area from polyline/polygon child if present and no explicit size
        boolean isPolyline = false;
        if (areaW == 0 && areaH == 0) {
            String polyPoints = null;
            NodeList polylines = obj.getElementsByTagName("polyline");
            if (polylines.getLength() > 0) {
                polyPoints = ((Element) polylines.item(0)).getAttribute("points");
                isPolyline = true;
            }
            if (polyPoints == null || polyPoints.isEmpty()) {
                NodeList polygons = obj.getElementsByTagName("polygon");
                if (polygons.getLength() > 0)
                    polyPoints = ((Element) polygons.item(0)).getAttribute("points");
                isPolyline = false;
            }
            if (polyPoints != null && !polyPoints.isEmpty()) {
                // Tiled stores rotation in degrees, clockwise in screen space (y-down).
                // We need to rotate each point before computing the bounding box so
                // that rotated event objects (e.g. LevelGate rotation="270") register
                // the correct tiles instead of the unrotated axis-aligned tiles.
                String rotStr = obj.getAttribute("rotation");
                double rotDeg = (rotStr != null && !rotStr.isEmpty())
                    ? Double.parseDouble(rotStr) : 0.0;
                boolean hasRotation = rotDeg != 0.0;
                double cosR = 1, sinR = 0;
                if (hasRotation) {
                    double rad = Math.toRadians(rotDeg);
                    cosR = Math.cos(rad);
                    sinR = Math.sin(rad);
                }
                double minPX = Double.MAX_VALUE, minPY = Double.MAX_VALUE;
                double maxPX = -Double.MAX_VALUE, maxPY = -Double.MAX_VALUE;
                for (String pt : polyPoints.trim().split("\\s+")) {
                    String[] xy = pt.split(",");
                    if (xy.length < 2) continue;
                    double px = Double.parseDouble(xy[0]);
                    double py = Double.parseDouble(xy[1]);
                    if (hasRotation) {
                        // CW rotation in y-down screen space: x'=x·cos-y·sin, y'=x·sin+y·cos
                        double rx = px * cosR - py * sinR;
                        double ry = px * sinR + py * cosR;
                        px = rx; py = ry;
                    }
                    if (px < minPX) minPX = px;
                    if (px > maxPX) maxPX = px;
                    if (py < minPY) minPY = py;
                    if (py > maxPY) maxPY = py;
                }
                areaW = (int)((maxPX - minPX) * sf);
                areaH = (int)((maxPY - minPY) * sf);
                // Adjust origin to top-left of bounding box
                worldX += (int)(minPX * sf);
                worldY += (int)(minPY * sf);
                shaped = true;
            }
        }
        return new Area(worldX, worldY, areaW, areaH, shaped, isPolyline);
    }

    private void load(String tmxPath, String only, boolean events) {
        boolean entities = !events;
        try {
            Document doc = parseXmlResource(tmxPath);
            if (doc == null) {
                System.out.println("MapObjectLoader: TMX not found: " + tmxPath);
                return;
            }

            Element mapEl = doc.getDocumentElement();
            int mapTileSize = 32;
            String tw = mapEl.getAttribute("tilewidth");
            if (tw != null && !tw.isEmpty()) mapTileSize = Integer.parseInt(tw);
            double sf = (double) gp.tileSize / mapTileSize;

            // Infinite map chunk offset
            int offsetX = 0, offsetY = 0;
            if ("1".equals(mapEl.getAttribute("infinite"))) {
                int minCX = 0, minCY = 0;
                NodeList chunks = doc.getElementsByTagName("chunk");
                for (int i = 0; i < chunks.getLength(); i++) {
                    Element chunk = (Element) chunks.item(i);
                    int cx = Integer.parseInt(chunk.getAttribute("x"));
                    int cy = Integer.parseInt(chunk.getAttribute("y"));
                    if (cx < minCX) minCX = cx;
                    if (cy < minCY) minCY = cy;
                }
                offsetX = -minCX * gp.tileSize;
                offsetY = -minCY * gp.tileSize;
            }

            int objIdx   = firstFreeSlot(gp.obj);
            int monIdx   = firstFreeSlot(gp.monster);
            int npcIdx   = firstFreeSlot(gp.npc);
            int iTileIdx = firstFreeSlot(gp.iTile);

            NodeList objectGroups = doc.getElementsByTagName("objectgroup");
            for (int g = 0; g < objectGroups.getLength(); g++) {
                Element og = (Element) objectGroups.item(g);
                String layerName = og.getAttribute("name");
                if ("Collision".equalsIgnoreCase(layerName)) continue;
                if (only != null && !only.equals(groupName(layerName))) continue;

                NodeList objects = og.getElementsByTagName("object");
                for (int j = 0; j < objects.getLength(); j++) {
                    Element obj = (Element) objects.item(j);

                    // Tiled 1.9+ uses "class"; older versions use "type"
                    String type = obj.getAttribute("class");
                    if (type == null || type.isEmpty()) type = obj.getAttribute("type");
                    if (type == null || type.isEmpty()) type = getStringProperty(obj, "type", "");
                    if (type == null || type.isEmpty()) type = obj.getAttribute("name");
                    if (type == null || type.isEmpty()) continue;

                    String xAttr = obj.getAttribute("x");
                    String yAttr = obj.getAttribute("y");
                    if (xAttr.isEmpty() || yAttr.isEmpty()) continue;

                    Area area = areaOf(obj, sf);
                    boolean isPolyline = area.line();
                    int worldX = area.x() + offsetX, worldY = area.y() + offsetY;
                    int areaW = area.w(), areaH = area.h();
                    int col = area.shaped() ? worldX / gp.tileSize : (int) (Double.parseDouble(xAttr) / mapTileSize);
                    int row = area.shaped() ? worldY / gp.tileSize : (int) (Double.parseDouble(yAttr) / mapTileSize);

                    String resolvedGroup = resolveObjectGroupName(layerName);
                    switch (resolvedGroup) {
                        case "Objects" -> {
                            if (!entities) continue;
                            if (objIdx >= gp.obj.length) {
                                System.out.println("MapObjectLoader WARNING: obj[] full, skipping " + type);
                                continue;
                            }
                            Entity entity = createObject(type, obj);
                            if (entity != null) {
                                applyLoadedWorldPosition(entity, type, obj, worldX, worldY);
                                // Resize door to match the dimensions drawn in Tiled
                                if (entity instanceof object.OBJ_Door door && areaW > 0 && areaH > 0) {
                                    door.setSize(areaW, areaH);
                                }
                                applyCommonProperties(entity, obj);
                                gp.obj[objIdx++] = entity;
                            }
                        }
                        case "Monsters" -> {
                            if (!entities) continue;
                            if ("MonsterArea".equals(type)) {
                                spawnMonsterArea(obj, col, row, areaW, areaH, monIdx);
                                monIdx = firstFreeSlot(gp.monster);
                            } else {
                                if (monIdx >= gp.monster.length) {
                                    System.out.println("MapObjectLoader WARNING: monster[] full, skipping " + type);
                                    continue;
                                }
                                if (MonsterFactory.isQuestOnly(monsterId(type)) && !gp.mapEditor.isActive() && !gp.mapEditor.isTesting() && !gp.questManager.wants(monsterId(type))) continue;
                                Entity monster = createMonster(type, col, row, obj);
                                if (monster != null) {
                                    applyCommonProperties(monster, obj);
                                    gp.monster[monIdx++] = monster;
                                }
                            }
                        }
                        case "NPCs" -> {
                            if (!entities) continue;
                            // Multiplayer: the server hosts the NPCs (it reads the same objectgroup
                            // out of its own copy of the map) and pushes them to us as npc_spawn
                            // packets. Spawning them here as well would double them up, and the
                            // local copies would run their own dialogue/shop logic, which is exactly
                            // the authority we moved to the server.
                            if (gp.multiplayerMode) continue;
                            if (npcIdx >= gp.npc.length) {
                                System.out.println("MapObjectLoader WARNING: npc[] full, skipping " + type);
                                continue;
                            }
                            Entity npc = createNPC(type, obj, worldX, worldY);
                            if (npc != null) {
                                npc.worldX = worldX;
                                npc.worldY = worldY;
                                applyCommonProperties(npc, obj);
                                gp.npc[npcIdx++] = npc;
                                String comes = getStringProperty(obj, "afterQuest", ""), goes = getStringProperty(obj, "untilQuest", ""),
                                    after = getStringProperty(obj, "after", ""), until = getStringProperty(obj, "until", "");
                                if (npc instanceof NPC_Generic who && !(comes + goes + after + until).isBlank()) who.visit = new NPC_Generic.Visit(worldX, worldY, comes, goes, after, until);
                            }
                        }
                        case "InteractiveTiles" -> {
                            if (!entities) continue;
                            if (iTileIdx >= gp.iTile.length) {
                                System.out.println("MapObjectLoader WARNING: iTile[] full, skipping " + type);
                                continue;
                            }
                            tile.interactiveTile tile =
                                createInteractiveTile(type, col, row, obj, worldX, worldY, areaW, areaH);
                            if (tile != null) {
                                applyFreePlacement(tile, obj, worldX, worldY);
                                applyCommonProperties(tile, obj);
                                gp.iTile[iTileIdx++] = tile;
                            }
                        }
                        case "Events" -> {
                            if (!events) continue;
                            if (isLightMarkerType(type)) {
                                if (objIdx >= gp.obj.length) {
                                    System.out.println("MapObjectLoader WARNING: obj[] full, skipping event light " + type);
                                    continue;
                                }
                                Entity light = createLightMarker(obj, true);
                                applyLoadedWorldPosition(light, type, obj, worldX, worldY);
                                applyCommonProperties(light, obj);
                                gp.obj[objIdx++] = light;
                                continue;
                            }
                            // For polyline events, ensure the thin dimension is at
                            // least half a tile so the barrier is practical to collide with.
                            if (isPolyline) {
                                int minThickness = gp.tileSize / 2;
                                if (areaW < minThickness) {
                                    int expand = minThickness - areaW;
                                    worldX -= expand / 2;
                                    areaW = minThickness;
                                }
                                if (areaH < minThickness) {
                                    int expand = minThickness - areaH;
                                    worldY -= expand / 2;
                                    areaH = minThickness;
                                }
                            }
                            loadEvent(type, obj, col, row, worldX, worldY, areaW, areaH, sf);
                        }
                    }
                }
            }

            spawnTowerEyes();
            System.out.println("MapObjectLoader: Loaded " + tmxPath
                + " obj:" + objIdx + " mon:" + monIdx
                + " npc:" + npcIdx + " iTile:" + iTileIdx);

        } catch (Exception e) {
            System.out.println("MapObjectLoader: Failed to load " + tmxPath);
            e.printStackTrace(System.out);
        }
    }

    private boolean lookChanged;

    /** Somebody, a boss for example, has changed the light or the air of this map for now. */
    public void lookChanges() { lookChanged = true; }

    /** Light and air as the map file wants them, if somebody has changed them. */
    public void lookAsBefore() {
        if (!lookChanged) return;
        try {
            Document doc = parseXmlResource(gp.mapManager.mapRegistry.get(gp.mapManager.currentMapId));
            if (doc != null) changeMapProperties(doc.getDocumentElement());
        } catch (Exception e) {
            System.out.println("MapObjectLoader: the look of " + gp.mapManager.currentMapId + " stays changed (" + e.getMessage() + ")");
        }
    }

    private void applyMapProperties(Element mapEl) {
        lookChanged = false;
        gp.lightCurtain.settingsRead();
        // Reset per-map overrides each time a map loads
        gp.eManager.pinnedFilterAlpha = -1f;
        gp.eManager.weatherCycleEnabled = true;
        gp.cloudLayer.spawningEnabled = false;
        gp.dustFogLayer.spawningEnabled = false;
        gp.fireflyLayer.spawningEnabled = false;
        gp.ambientParticles.set(getStringProperty(mapEl, "particles", null));
        gp.lightBeams.set(getStringProperty(mapEl, "lightBeams", null));
        gp.drips.set(getBoolProperty(mapEl, "drips", false));
        gp.ambience.set(getStringProperty(mapEl, "ambience", null));
        tile.Plants.WhenHit plants = tile.Plants.WhenHit.of(getStringProperty(mapEl, "plants", null));
        gp.mapManager.plantsWhenHit = plants == null ? tile.Plants.WhenHit.GROWS : plants;
        gp.tileM.setBareGround(getStringProperty(mapEl, "footsteps", null));
        gp.eManager.nightDarkness = getFloatProperty(mapEl, "nightDarkness", environment.EnvironmentManager.DEFAULT_NIGHT_DARKNESS);
        gp.tensionBeats.enabled = false;
        gp.mapManager.defaultSpawnCol = -1;
        gp.mapManager.defaultSpawnRow = -1;
        gp.mapManager.hasNewGameSpawn = false;
        gp.mapManager.mapBackgroundColor = Color.BLACK;
        gp.eManager.lightning.resetNightColor();

        String mapName = getStringProperty(mapEl, "mapName", null);
        if (mapName != null && !mapName.isBlank()) {
            gp.mapManager.currentMapDisplayName = mapName;
            System.out.println("MapObjectLoader: mapName='" + mapName + "'");
        }

        String music = getStringProperty(mapEl, "music", null);
        if (music != null && !music.isBlank()) applyMapMusic(music.trim());

        String weather = getStringProperty(mapEl, "weather", null);
        if (weather != null && !weather.isBlank()) {
            gp.eManager.setWeatherByName(weather.trim());
            System.out.println("MapObjectLoader: weather=" + weather.trim().toUpperCase());
        } else {
            gp.eManager.setWeatherByName("CLEAR");
        }
        gp.eManager.settleWeather();
        gp.weather.mapLoaded();
        gp.fallenLeaves.clear();
        gp.stirring.clear();

        // weatherCycle: when false, there is no day and night
        if (!getBoolProperty(mapEl, "weatherCycle", true)) {
            gp.eManager.weatherCycleEnabled = false;
            System.out.println("MapObjectLoader: weatherCycle=false (cycling disabled)");
        }

        if (getBoolProperty(mapEl, "clouds", false)) {
            gp.cloudLayer.spawningEnabled = true;
            System.out.println("MapObjectLoader: clouds=true");
        }

        if (getBoolProperty(mapEl, "fog", false)) {
            gp.dustFogLayer.spawningEnabled = true;
            System.out.println("MapObjectLoader: fog=true");
        }

        if (getBoolProperty(mapEl, "fireflies", false)) {
            gp.fireflyLayer.spawningEnabled = true;
            System.out.println("MapObjectLoader: fireflies=true");
        }

        if (getBoolProperty(mapEl, "tensionBeats", false)) {
            gp.tensionBeats.enabled = true;
            System.out.println("MapObjectLoader: tensionBeats=true");
        }

        String ambStr = getStringProperty(mapEl, "ambientLight", null);
        if (ambStr != null && !ambStr.isBlank()) {
            try {
                float al = Math.max(0f, Math.min(0.99f, Float.parseFloat(ambStr.trim())));
                gp.eManager.pinnedFilterAlpha = al;
                gp.eManager.filterAlpha = al;
                System.out.println("MapObjectLoader: ambientLight=" + al);
            } catch (NumberFormatException ignored) {}
        }

        String llStr = getStringProperty(mapEl, "lightLevel", null);
        if (llStr != null && !llStr.isBlank()) {
            try {
                gp.eManager.setTimeOfDay(Integer.parseInt(llStr.trim()));
                System.out.println("MapObjectLoader: lightLevel=" + llStr.trim());
            } catch (NumberFormatException ignored) {}
        }

        gp.eManager.useCycleLight(); // the last map's fixed light must not linger

        int sc = getIntProperty(mapEl, "spawnCol", -1);
        int sr = getIntProperty(mapEl, "spawnRow", -1);
        if (sc >= 0 && sr >= 0) { gp.mapManager.defaultSpawnCol = sc; gp.mapManager.defaultSpawnRow = sr; }

        String bgColor = getStringProperty(mapEl, "bgColor", null);
        if (bgColor != null && !bgColor.isBlank()) {
            try { gp.mapManager.mapBackgroundColor = Color.decode(bgColor.trim()); }
            catch (NumberFormatException ignored) {}
        }

        // nightColor: "#rrggbb" tint the darkness mask uses for this map's night (default: deep indigo)
        String nightColorStr = getStringProperty(mapEl, "nightColor", null);
        if (nightColorStr != null && !nightColorStr.isBlank()) {
            try {
                gp.eManager.lightning.setNightColor(Color.decode(nightColorStr.trim()));
                System.out.println("MapObjectLoader: nightColor=" + nightColorStr.trim());
            } catch (NumberFormatException ignored) {}
        }

        // dialogueTrigger: message shown to the player once when they spawn on this map
        String dialogueTrigger = getStringProperty(mapEl, "dialogueTrigger", null);
        gp.mapManager.pendingDialogueTrigger = (dialogueTrigger != null && !dialogueTrigger.isBlank())
            ? dialogueTrigger.trim() : "";
        // dialogueTriggerDuration: how many frames the message stays (default 300)
        gp.mapManager.pendingDialogueTriggerDuration = getIntProperty(mapEl, "dialogueTriggerDuration", 300);

        // actTitle: large fade-in/fade-out title card shown on map entry (e.g. "Act I: The Awakening Cave")
        String actTitle = getStringProperty(mapEl, "actTitle", null);
        gp.mapManager.pendingActTitle = (actTitle != null && !actTitle.isBlank()) ? actTitle.trim() : "";
        // actTitleNewGameOnly: when true the title only shows during the New Game cutscene, not on normal transitions
        gp.mapManager.pendingActTitleNewGameOnly = getBoolProperty(mapEl, "actTitleNewGameOnly", false);
    }

    /** Number of the song that the property "music" names, or -1. */
    static int song(String value) {
        if (value == null) return -1;
        try { return Integer.parseInt(value.trim()); }
        catch (NumberFormatException e) { return MUSIC_MAP.getOrDefault(value.trim().toLowerCase(), -1); }
    }

    private void applyMapMusic(String value) {
        int idx = song(value);
        if (idx >= 0) {
            gp.audio.keepMusic(gp.mapManager.song = idx);
            System.out.println("MapObjectLoader: music '" + value + "' -> track " + idx);
        } else {
            System.out.println("MapObjectLoader: Unknown music '" + value + "'. Add to MUSIC_MAP.");
        }


        
    }

    /** The ids of everything in the map's Objects layers, as the file has them. */
    public java.util.List<Integer> objectIds(String tmxPath) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        try {
            Document doc = parseXmlResource(tmxPath);
            NodeList objects = doc == null ? null : doc.getElementsByTagName("object");
            for (int i = 0; objects != null && i < objects.getLength(); i++) {
                Element o = (Element) objects.item(i), layer = (Element) o.getParentNode();
                if ("Objects".equals(groupName(layer.getAttribute("name")))) out.add(Integer.parseInt(o.getAttribute("id")));
            }
        } catch (Exception e) {
            System.out.println("MapObjectLoader: cannot list the objects of " + tmxPath + " (" + e.getMessage() + ")");
        }
        return out;
    }

    private Entity createObject(String type, Element obj) {
        String itemId = getFirstStringProperty(obj, null, "itemId", "factoryId");
        if (itemId != null && !itemId.isBlank()) {
            Entity item = createFactoryItem(itemId, obj);
            if (item != null) return item;
        }

        switch (type) {
            case "Chest" -> {
                OBJ_Chest chest = new OBJ_Chest(gp);
                String loot = getFirstStringProperty(obj, "", "lootId", "loot");
                if (!loot.isEmpty()) {
                    Entity le = createEntityByName(loot);
                    if (le != null) chest.setLoot(le);
                }
                String reqItem = getStringProperty(obj, "requiredItem", "");
                if (!reqItem.isEmpty()) {
                    chest.requiredItem = reqItem;
                    chest.consumeItem = getBoolProperty(obj, "consumeItem", false);
                    chest.setDialogue(); // refresh dialogue with requirement name
                }
                chest.after = getStringProperty(obj, "after", "");
                String animSheet = getStringProperty(obj, "openAnimation", "");
                int animFrames = getIntProperty(obj, "openFrames", 0);
                if (!animSheet.isEmpty() && animFrames > 1) {
                    chest.loadOpenAnimation(animSheet, animFrames);
                }
                if (getBoolProperty(obj, "opened", false)) {
                    chest.opened = true;
                    chest.down1 = chest.image1;
                }
                return chest;
            }
            case "Door" -> {
                boolean vis = getBoolProperty(obj, "visible", true);
                OBJ_Door door = vis ? new OBJ_Door(gp) : new OBJ_Door(gp, true);
                String dest = getStringProperty(obj, "destination", "");
                if (!dest.isEmpty()) {
                    int dCol   = getIntProperty(obj, "destCol", 5);
                    int dRow   = getIntProperty(obj, "destRow", 7);
                    boolean lk = getBoolProperty(obj, "isLocked", false);
                    String sid = getStringProperty(obj, "spawnId", "");
                    door.setDestination(dest, dCol, dRow, lk, sid);
                    String sd = getStringProperty(obj, "spawnDirection", "");
                    if (!sd.isEmpty()) door.spawnDirection = parseDirection(sd);
                }
                door.looks = getStringProperty(obj, "looksLike", "");
                String prompt = getStringProperty(obj, "promptText", "");
                if (!prompt.isEmpty()) door.promptText = prompt;
                return door;
            }
            case "Board" -> { return new object.OBJ_Board(gp); }
            case "SwordStone" -> { return new object.OBJ_SwordStone(gp, getStringProperty(obj, "sword", "heirs_oath"), getIntProperty(obj, "needs", 12)); }
            case "Note" -> {
                object.OBJ_Note note = new object.OBJ_Note(gp, getStringProperty(obj, "look", "paper"), getStringProperty(obj, "text", "").replace("\\n", "\n"));
                note.signal = getStringProperty(obj, "signal", "");
                return note;
            }
            case "Torch" -> {
                OBJ_Torch torch = new OBJ_Torch(gp);
                torch.lightRadius = getIntProperty(obj, "lightRadius", 6);
                String lc = getStringProperty(obj, "lightColor", null);
                if (lc != null && !lc.isBlank()) {
                    try { torch.lightColor = Color.decode(lc.trim()); }
                    catch (NumberFormatException ignored) {}
                }
                return torch;
            }
            case "Coins"  -> { OBJ_Coins  c = new OBJ_Coins(gp);  c.coinValue = getIntProperty(obj, "amount", 1); return c; }
            case "Potion" -> { OBJ_Potion p = new OBJ_Potion(gp); p.amount = getIntProperty(obj, "amount", 1); return p; }
            case "Key"    -> { OBJ_Key    k = new OBJ_Key(gp);    k.amount = getIntProperty(obj, "amount", 1); return k; }
            case "Arrow"  -> { OBJ_Arrow  a = new OBJ_Arrow(gp);  a.amount = getIntProperty(obj, "amount", 1); return a; }
            case "Item"   -> { return createFactoryItem(itemId, obj); }
            case "Tent"   -> { return new OBJ_Tent(gp); }
            case "Boots"  -> { return ItemFactory.create(gp, "boots"); }
            case "Gem"    -> { return new OBJ_Gem(gp); }
            case "Book"   -> { return ItemFactory.create(gp, "spell_book"); }
            case "Tower"  -> { return new OBJ_Tower(gp); }
            case "Sword"  -> { return ItemFactory.create(gp, "wooden_sword"); }
            case "Shield" -> { return ItemFactory.create(gp, "wooden_shield"); }
            case "Heart"  -> { return new OBJ_Heart(gp); }
            case "Mana"   -> { return new OBJ_ManaCrystal(gp); }
            case "Compas" -> { return ItemFactory.create(gp, "compas"); }
            case "Light", "Lighting" -> { return createLightMarker(obj, false); }
            default -> {
                Entity e = createEntityByName(type);
                if (e != null) return e;
                System.out.println("MapObjectLoader WARNING: Unknown object type '" + type + "' — skipped");
                return null;
            }
        }
    }

    /** Accepts both legacy TMX class names (deprecated) and JSON ids. */
    public static String monsterId(String type) {
        return switch (type) {
            case "MON_monster"         -> "painted_crab";
            case "MON_SkeletonArcher"  -> "drowned_sketch";
            case "MON_Shade"           -> "shade_wolf";
            case "MON_Inkblot", "Inkblot" -> "inkblot";
            case "BOSS_WitheredTree"   -> "withered_tree";
            case "BOSS_Phantom"        -> "phantom";
            default                    -> type;
        };
    }

    private Entity createMonster(String type, int col, int row, Element obj) {
        String id = monsterId(type);
        Entity m = MonsterFactory.create(gp, id, col, row);
        if (m == null) {
            System.out.println("MapObjectLoader WARNING: Unknown monster type '" + type + "' (resolved: '" + id + "') — skipped");
            return null;
        }

        // Level scaling: +50% HP and +25% ATK per level above 1
        int level = getIntProperty(obj, "level", 1);
        if (level > 1) {
            double e = level - 1;
            m.maxLife = (int)(m.maxLife * (1 + 0.5 * e));
            m.life    = m.maxLife;
            m.attack  = (int)(m.attack  * (1 + 0.25 * e));
            System.out.println("MapObjectLoader: Monster level " + level
                + " HP=" + m.maxLife + " ATK=" + m.attack);
        }

        int aggroRange   = getIntProperty(obj, "aggroRange", -1);
        int wanderRadius = getIntProperty(obj, "wanderRadius", -1);
        if (aggroRange   > 0) m.aggroRange   = aggroRange;
        if (wanderRadius > 0) m.wanderRadius = wanderRadius;

        // Boss wrapper
        int bossId = getIntProperty(obj, "bossId", 0);
        if (bossId > 0) {
            float threshold  = getFloatProperty(obj, "phase2Threshold", 0.5f);
            int   speedBoost = getIntProperty(obj, "phase2SpeedBoost", 1);
            m = new BossMonster(gp, m, bossId, threshold, speedBoost);
            ((BossMonster) m).onDeathQuestId = getStringProperty(obj, "onDeathQuestId", "");
        }

        // Local multiplayer boss scaling: +40% HP / +15% ATK per player beyond the first, so a
        // fight stays proportionally challenging with a full BLE session (see
        // main.BleMultiplayerSession's class doc) just as it would with more human damage output.
        boolean isBoss = bossId > 0 || m instanceof entity.BOSS_WitheredTree;
        if (isBoss && gp.bleSession != null) {
            int extraPlayers = gp.bleSession.totalPlayerCount() - 1;
            if (extraPlayers > 0) {
                m.maxLife = (int) (m.maxLife * (1 + 0.4 * extraPlayers));
                m.life    = m.maxLife;
                m.attack  = (int) (m.attack  * (1 + 0.15 * extraPlayers));
                System.out.println("MapObjectLoader: Boss scaled for " + (extraPlayers + 1)
                    + " players — HP=" + m.maxLife + " ATK=" + m.attack);
            }
        }

        return m;
    }

    private Entity createNPC(String type, Element obj, int worldX, int worldY) {
        Entity npc = switch (type) {
            case "NPC_Generic", "NPC_Alucard" -> {
                // If the Tiled type is NPC_Alucard (legacy), default the npcId to "alucard"
                String npcId = getStringProperty(obj, "npcId", null);
                if (npcId == null && "NPC_Alucard".equals(type)) npcId = "alucard";
                if (npcId != null && !npcId.isBlank() && data.NPCFactory.has(npcId)) {
                    NPC_Generic g = data.NPCFactory.createAt(gp, npcId, worldX, worldY);
                    if (g != null) {
                        // Allow Tiled property overrides on top of JSON definitions
                        String overrideSprite = getStringProperty(obj, "sprite", null);
                        if (overrideSprite != null && !overrideSprite.isBlank()) {
                            g.spritePath = overrideSprite;
                            g.getImage();
                        }
                        loadDataDrivenDialogues(g, obj);  // Tiled dialogue overrides JSON
                        loadFragmentProperties(g, obj);
                        loadChoiceProperties(g, obj);
                        yield g;
                    }
                }

                NPC_Generic g = new NPC_Generic(gp);
                // sprite path (walk sheet)
                String sprite = getStringProperty(obj, "sprite", null);
                if (sprite != null && !sprite.isBlank()) g.spritePath = sprite;
                // idle sprite path
                String idleSprite = getStringProperty(obj, "idleSprite", null);
                if (idleSprite != null && !idleSprite.isBlank()) g.idleSpritePath = idleSprite;
                g.getImage();
                // data-driven dialogue: dialogue_S_L (set S, line L)
                loadDataDrivenDialogues(g, obj);
                // memory fragment
                loadFragmentProperties(g, obj);
                // choice dialogue
                loadChoiceProperties(g, obj);
                yield g;
            }
            default -> {
                System.out.println("MapObjectLoader WARNING: Unknown NPC type '" + type + "' — skipped. Use 'NPC_Generic' with npcId property.");
                yield null;
            }
        };
        if (npc == null) return null;

        // dialogue0..dialogue4 properties override first line of each dialogue set
        String[][] dialogues = npc.ensureDialogues();
        for (int i = 0; i < 5; i++) {
            String d = getStringProperty(obj, "dialogue" + i, null);
            if (d != null && !d.isBlank() && i < dialogues.length
                    && dialogues[i] != null && dialogues[i].length > 0) {
                dialogues[i][0] = d.replace("\\n", "\n");
            }
        }

        // speed: override movement speed (default 1)
        int npcSpeed = getIntProperty(obj, "speed", -1);
        if (npcSpeed > 0) npc.speed = npcSpeed;

        // staticNPC: stand still, never wander or path-follow
        if (getBoolProperty(obj, "staticNPC", false)) npc.staticNPC = true;

        // guardMode: static from spawn AND faces the player every tick; unlocked by setting onPath=true
        if (getBoolProperty(obj, "guardMode", false)) npc.guardMode = true;

        // idleDirection: force a direction while idle (0=down, 1=left, 2=right, 3=up)
        int idleDir = getIntProperty(obj, "idleDirection", -1);
        if (idleDir >= 0) npc.idleDirection = idleDir;

        // walkToCol / walkToRow: after the player interacts, NPC walks to this tile then re-enters guardMode
        int wCol = getIntProperty(obj, "walkToCol", -1);
        int wRow = getIntProperty(obj, "walkToRow", -1);
        if (wCol >= 0) npc.walkToCol = wCol;
        if (wRow >= 0) npc.walkToRow = wRow;

        // walkToDialogueSet: dialogue set index to use permanently after the NPC arrives at walkTo destination
        int wDlg = getIntProperty(obj, "walkToDialogueSet", -1);
        if (wDlg >= 0) npc.walkToDialogueSet = wDlg;

        // step<N>_dialogue is optional, defaults to N so steps 0/1/2 automatically play
        // dialogue sets 0/1/2 from the NPC class's setDialogue() without any Tiled config.
        for (int si = 0; si < 20; si++) {
            int sCol = getIntProperty(obj, "step" + si + "_walkToCol", -2);
            int sRow = getIntProperty(obj, "step" + si + "_walkToRow", -2);
            int sDlg = getIntProperty(obj, "step" + si + "_dialogue",  -2);
            // stop when none of the three properties exist for this step index
            if (sCol == -2 && sRow == -2 && sDlg == -2) break;
            // default dialogue set to the step index itself
            if (sDlg < 0) sDlg = si;
            // -1 for col/row means "no walk" (final stop)
            npc.npcSteps.add(new int[]{ sDlg, (sCol == -2 ? -1 : sCol), (sRow == -2 ? -1 : sRow) });
        }
        // If steps were defined, load the first step into the active walkTo fields
        if (!npc.npcSteps.isEmpty()) {
            int[] first = npc.npcSteps.get(0);
            npc.walkToDialogueSet = first[0];
            npc.walkToCol = first[1];
            npc.walkToRow = first[2];
            npc.npcStepIndex = 1; // next step to load on arrival
        }

        // collision: whether this NPC blocks the player (default true)
        String collisionProp = getStringProperty(obj, "collision", null);
        if (collisionProp != null && !collisionProp.isBlank()) {
            npc.collision = "true".equalsIgnoreCase(collisionProp);
        }

        // name: display name shown above dialogue box
        String npcName = getStringProperty(obj, "name", null);
        if (npcName != null && !npcName.isBlank()) npc.name = npcName;

        // onSpeakQuestId / onSpeakQuestAmount: progress a quest when the player speaks to this NPC
        String qid = getStringProperty(obj, "onSpeakQuestId", null);
        if (qid != null && !qid.isBlank()) {
            npc.onSpeakQuestId     = qid;
            npc.onSpeakQuestAmount = getIntProperty(obj, "onSpeakQuestAmount", 1);
        }

        // requiredItem / requiredItemDialogueSet: switch to a different dialogue when the player has a specific item
        String reqItem = getFirstStringProperty(obj, null, "deliveryItem", "requiredItem");
        if (reqItem != null && !reqItem.isBlank()) {
            npc.requiredItem = reqItem;
            npc.requiredItemDialogueSet = getFirstIntProperty(obj, 0, "deliveryDialogueSet", "requiredItemDialogueSet");
        }

        // requiredItemConsumed: remove the item from inventory when dialogue switches
        if (getFirstBoolProperty(obj, false, "deliveryConsumeItem", "requiredItemConsumed")) npc.requiredItemConsumed = true;

        String requiredItemQuestId = getFirstStringProperty(obj, null, "deliveryQuestId", "requiredItemQuestId");
        if (requiredItemQuestId != null && !requiredItemQuestId.isBlank()) {
            npc.requiredItemQuestId = requiredItemQuestId;
            npc.requiredItemQuestAmount = getFirstIntProperty(obj, 1, "deliveryQuestAmount", "requiredItemQuestAmount");
        }
        npc.requiredItemPostQuestSet = getFirstIntProperty(obj, -1, "deliveryPostDialogueSet", "requiredItemPostQuestSet");
        npc.requiredItemRewardCoins = getFirstIntProperty(obj, 0, "deliveryRewardCoins", "requiredItemRewardCoins");
        String deliveryRewardItem = getFirstStringProperty(obj, null, "deliveryRewardItem", "requiredItemRewardItem");
        if (deliveryRewardItem != null && !deliveryRewardItem.isBlank()) npc.requiredItemRewardItemId = deliveryRewardItem;
        String deliveryRewardFragment = getFirstStringProperty(obj, null, "deliveryRewardFragmentId", "requiredItemRewardFragmentId");
        if (deliveryRewardFragment != null && !deliveryRewardFragment.isBlank()) npc.requiredItemRewardFragmentId = deliveryRewardFragment;

        // idleAnimSpeed: ticks between idle animation frame advances (default 24; lower = faster)
        int idleAnimSpeed = getIntProperty(obj, "idleAnimSpeed", -1);
        if (idleAnimSpeed > 0) npc.idleAnimationInterval = idleAnimSpeed;

        // portrait: path to a 96×96 portrait image shown in the dialogue box
        String portrait = getStringProperty(obj, "portrait", null);
        if (portrait != null && !portrait.isBlank()) npc.portraitPath = portrait.trim();

        // giveItem / giveItemDialogueSet: give an item to the player on first interaction
        String giveItem = getFirstStringProperty(obj, null, "giftItem", "giveItem");
        if (giveItem != null && !giveItem.isBlank()) {
            npc.giveItemId         = giveItem;
            npc.giveItemDialogueSet = getFirstIntProperty(obj, 0, "giftDialogueSet", "giveItemDialogueSet");
        }

        String giveQuestId = getFirstStringProperty(obj, null, "giftQuestId", "giveItemQuestId");
        if (giveQuestId != null && !giveQuestId.isBlank()) {
            npc.giveItemQuestId = giveQuestId;
            npc.giveItemQuestName = getFirstStringProperty(obj, giveQuestId, "giftQuestName", "giveItemQuestName");
            npc.giveItemQuestDesc = getFirstStringProperty(obj, "", "giftQuestDesc", "giveItemQuestDesc");
            npc.giveItemQuestTarget = getFirstIntProperty(obj, 1, "giftQuestTarget", "giveItemQuestTarget");
        }

        // giveItem2 / giveItem2DialogueSet: give a second item after the NPC finishes walking (post-help)
        String giveItem2 = getStringProperty(obj, "giveItem2", null);
        if (giveItem2 != null && !giveItem2.isBlank()) {
            npc.giveItem2Id          = giveItem2;
            npc.giveItem2DialogueSet  = getIntProperty(obj, "giveItem2DialogueSet", -1);
        }

        int wanderRadius = getIntProperty(obj, "wanderRadius", -1);
        if (wanderRadius > 0) npc.wanderRadius = wanderRadius;

        // lightRadius / lightColor: make this NPC emit light (e.g. a glowing figure beckoning in a
        // dark cave). Mirrors the torch/light-marker props; consumed in GamePanel.addColoredGlows.
        int npcLightRadius = getIntProperty(obj, "lightRadius", -1);
        if (npcLightRadius > 0) {
            npc.lightSource = true;
            npc.lightRadius = npcLightRadius;
            String npcLightColor = getStringProperty(obj, "lightColor", null);
            if (npcLightColor != null && !npcLightColor.isBlank()) {
                try { npc.lightColor = Color.decode(npcLightColor.trim()); }
                catch (NumberFormatException ignored) {}
            }
        }

        npc.syncQuestDrivenNpcState();
        return npc;
    }

    /**
     * Load dialogue_S_L Tiled properties into the NPC's dialogue array.
     * Supports up to 10 sets × 10 lines (dialogue_0_0 .. dialogue_9_9).
     */
    private void loadDataDrivenDialogues(Entity npc, Element obj) {
        String[][] dialogues = npc.ensureDialogues();
        for (int s = 0; s < dialogues.length; s++) {
            for (int l = 0; l < dialogues[s].length; l++) {
                String val = getStringProperty(obj, "dialogue_" + s + "_" + l, null);
                if (val != null && !val.isBlank()) {
                    dialogues[s][l] = val.replace("\\n", "\n");
                }
            }
        }
    }

    /** Load memory fragment properties from Tiled. */
    private void loadFragmentProperties(Entity npc, Element obj) {
        String fid = getStringProperty(obj, "memoryFragmentId", null);
        if (fid == null || fid.isBlank()) return;
        npc.memoryFragmentId = fid;
        npc.memoryFragmentName = getStringProperty(obj, "memoryFragmentName", fid);
        // memoryText0..memoryText4
        int count = 0;
        for (int i = 0; i < 5; i++) {
            String t = getStringProperty(obj, "memoryText" + i, null);
            if (t != null && !t.isBlank()) {
                npc.memoryFragmentText[i] = t.replace("\\n", "\n");
                count++;
            }
        }
        npc.fragmentRequiredCount = getIntProperty(obj, "fragmentRequiredCount", 0);
        npc.fragmentRequiredItem  = getStringProperty(obj, "fragmentRequiredItem", null);
        npc.fragmentRequiredBoss  = getIntProperty(obj, "fragmentRequiredBoss", -1);
        npc.fragmentRequiredQuest = getStringProperty(obj, "fragmentRequiredQuest", null);

        // Register with journal
        if (gp.memoryJournal != null) {
            String[] textArr = new String[count];
            int idx = 0;
            for (int i = 0; i < 5; i++) {
                if (npc.memoryFragmentText[i] != null) textArr[idx++] = npc.memoryFragmentText[i];
            }
            int order = getIntProperty(obj, "fragmentOrder", 99);
            String source = getStringProperty(obj, "fragmentSource", npc.name);
            float displaySeconds = getFloatProperty(obj, "fragmentDisplaySeconds",
                data.MemoryJournal.MemoryFragment.DEFAULT_DISPLAY_SECONDS);
            gp.memoryJournal.registerFragment(fid, npc.memoryFragmentName, textArr, order, source, displaySeconds);
        }
    }

    /** Load choice dialogue properties from Tiled. */
    private void loadChoiceProperties(Entity npc, Element obj) {
        String choices = getStringProperty(obj, "dialogueChoices", null);
        if (choices == null || choices.isBlank()) return;
        npc.dialogueChoices = choices.split("\\|");
        String nextSets = getStringProperty(obj, "choiceNextSet", null);
        if (nextSets != null && !nextSets.isBlank()) {
            String[] parts = nextSets.split("\\|");
            npc.choiceNextSet = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                try { npc.choiceNextSet[i] = Integer.parseInt(parts[i].trim()); }
                catch (NumberFormatException e) { npc.choiceNextSet[i] = 0; }
            }
        }
        npc.choiceResultKey = getStringProperty(obj, "choiceResultKey", null);
    }

    /**
     * Build the interactive tile a single TMX {@code <object>} describes, exactly as a map load would,
     * without adding it to the world. Used by the in-game map editor. Null if the type is unknown.
     */
    public tile.interactiveTile buildInteractiveTile(Element obj) {
        String type = obj.getAttribute("class");
        if (type.isEmpty()) type = obj.getAttribute("type");
        int mapTileSize = gp.tileM.getMapTileSize();
        double sf = (double) gp.tileSize / mapTileSize;
        double px = Double.parseDouble(obj.getAttribute("x"));
        double py = Double.parseDouble(obj.getAttribute("y"));
        int worldX = (int) (px * sf), worldY = (int) (py * sf);
        Area a = areaOf(obj, sf);
        tile.interactiveTile t = createInteractiveTile(type, (int) (px / mapTileSize), (int) (py / mapTileSize),
                obj, worldX, worldY, a.w(), a.h());
        if (t != null) {
            applyFreePlacement(t, obj, worldX, worldY);
            applyCommonProperties(t, obj);
        }
        return t;
    }

    /**
     * The same for any entity: what one {@code <object>} of this object layer would become. Null if the
     * type is unknown or the layer holds no entities (events, collision).
     */
    public Entity buildEntity(String group, Element obj) {
        if ("InteractiveTiles".equals(group)) return buildInteractiveTile(obj);
        Area a = areaOf(obj, mapScale());
        String type = obj.getAttribute("class").isEmpty() ? obj.getAttribute("type") : obj.getAttribute("class");
        Entity e = switch (group) {
            case "NPCs" -> createNPC(type, obj, a.x(), a.y());
            case "Monsters" -> createMonster(type, a.x() / gp.tileSize, a.y() / gp.tileSize, obj);
            case "Objects" -> createObject(type, obj);
            default -> null;
        };
        if (e == null) return null;
        if (!"Monsters".equals(group)) applyLoadedWorldPosition(e, type, obj, a.x(), a.y());
        if (e instanceof object.OBJ_Door door && a.w() > 0 && a.h() > 0) door.setSize(a.w(), a.h());
        applyCommonProperties(e, obj);
        return e;
    }

    /**
     * Make these anew from their map file, after their art or data changed. They keep their place and
     * wounds. Bosses and whatever the map file does not know are left alone.
     */
    public void rebuild(Entity[] live, String group, String tmxPath) {
        java.util.Map<Integer, Element> byId = new java.util.HashMap<>();
        try {
            Document doc = parseXmlResource(tmxPath);
            NodeList all = doc == null ? null : doc.getElementsByTagName("object");
            for (int i = 0; all != null && i < all.getLength(); i++) {
                Element o = (Element) all.item(i);
                if (group.equals(groupName(((Element) o.getParentNode()).getAttribute("name")))) byId.put(Integer.parseInt(o.getAttribute("id")), o);
            }
        } catch (Exception e) {
            System.out.println("MapObjectLoader: cannot rebuild " + group + " of " + tmxPath + " (" + e.getMessage() + ")");
        }
        for (int i = 0; i < live.length; i++) {
            Entity old = live[i];
            if (old == null || old.dying || !old.alive || old instanceof entity.Boss || old instanceof entity.BOSS_WitheredTree || !byId.containsKey(old.tmxId)) continue;
            Entity now = buildEntity(group, byId.get(old.tmxId));
            if (now == null) continue;
            now.worldX = old.worldX;
            now.worldY = old.worldY;
            now.direction = old.direction;
            if (old.life < old.maxLife) now.life = Math.min(old.life, now.maxLife);
            live[i] = now;
        }
    }

    /** Put the monsters of this map back that a quest wants and that are gone. False if one cannot yet, because the player is close. */
    public boolean bringBack(java.util.function.Predicate<String> wanted, int cols, int rows) {
        boolean all = true;
        try {
            Document doc = parseXmlResource(gp.mapManager.mapRegistry.get(gp.mapManager.currentMapId));
            NodeList list = doc == null ? null : doc.getElementsByTagName("object");
            next:
            for (int i = 0; list != null && i < list.getLength(); i++) {
                Element o = (Element) list.item(i);
                String type = o.getAttribute("class").isEmpty() ? o.getAttribute("type") : o.getAttribute("class");
                if (!"Monsters".equals(groupName(((Element) o.getParentNode()).getAttribute("name"))) || "MonsterArea".equals(type)
                    || !wanted.test(monsterId(type)) || getIntProperty(o, "bossId", 0) > 0) continue;
                int id = Integer.parseInt(o.getAttribute("id"));
                for (Entity m : gp.monster) if (m != null && m.tmxId == id) continue next;
                int slot = firstFreeSlot(gp.monster);
                if (slot < 0 || slot >= gp.monster.length) return true;
                Area a = areaOf(o, mapScale());
                if (Math.abs(a.x() - gp.player.worldX) < cols * gp.tileSize && Math.abs(a.y() - gp.player.worldY) < rows * gp.tileSize) { all = false; continue; }
                gp.monster[slot] = buildEntity("Monsters", o);
            }
        } catch (Exception e) {
            System.out.println("MapObjectLoader: cannot bring monsters back (" + e.getMessage() + ")");
        }
        return all;
    }

    /** The world area an event object covers, one tile if it has no size of its own. */
    public gfx.geom.Rect eventArea(Element obj) {
        Area a = areaOf(obj, mapScale());
        int w = a.w(), h = a.h(), thin = a.line() ? gp.tileSize / 2 : 0;
        if (w <= 0 && h <= 0) w = h = gp.tileSize;
        int wide = Math.max(w, thin), tall = Math.max(h, thin);
        return new gfx.geom.Rect(a.x() - (wide - w) / 2, a.y() - (tall - h) / 2, wide, tall);
    }

    private double mapScale() { return (double) gp.tileSize / gp.tileM.getMapTileSize(); }

    /** Objects flagged freePlace keep their exact position; all others stay snapped to the tile grid. */
    private void applyFreePlacement(Entity entity, Element obj, int worldX, int worldY) {
        if (!getBoolProperty(obj, "freePlace", false)) return;
        entity.worldX = worldX;
        entity.worldY = worldY;
    }

    private tile.interactiveTile whenHit(tile.interactiveTile plant, Element obj) {
        if (plant instanceof IT_GrassPatch p) p.whenHit = tile.Plants.WhenHit.of(getStringProperty(obj, "whenHit", null));
        return plant;
    }

    /** "stays": how long a signal counts once nothing sends it any more; see IT_Plate.stays. */
    private int staysOf(Element obj) {
        String s = getStringProperty(obj, "stays", "");
        if (s.equals("pressed")) return -1;
        try {
            return s.isBlank() ? 0 : Math.max(0, Integer.parseInt(s.trim()));
        } catch (NumberFormatException e) {
            System.out.println("MapObjectLoader: 'stays' is pressed or a number of seconds, not " + s);
            return 0;
        }
    }

    private tile.interactiveTile createInteractiveTile(String type, int col, int row,
                                                                     Element obj,
                                                                     int worldX, int worldY,
                                                                     int areaW, int areaH) {
        switch (type) {
            case "IT_Pot"   -> { return new IT_Pot(gp, col, row); }
            case "IT_Grass" -> { return whenHit(new IT_Grass(gp, col, row), obj); }
            case "IT_Prop"  -> { return new IT_Prop(gp, col, row, getStringProperty(obj, "variant", "default")); }
            case "IT_GrassPatch" -> { return whenHit(tile.Plants.make(gp, col, row, getStringProperty(obj, "variant", "default")), obj); }
            case "Breakable" -> {
                tile.Breakable b = tile.Breakable.atPixel(gp, worldX, worldY, getStringProperty(obj, "kind", "crate_dark"));
                b.hard = "charge".equals(getStringProperty(obj, "needs", ""));
                return b;
            }
            case "IT_Spike" -> {
                return new IT_Spike(gp, col, row, getStringProperty(obj, "lockId", ""));
            }
            case "IT_SpikeTrigger" -> {
                int tw = areaW > 0 ? areaW : gp.tileSize;
                int th = areaH > 0 ? areaH : gp.tileSize;
                return new IT_Spike.SpikeTrigger(gp, worldX, worldY, tw, th,
                    getStringProperty(obj, "lockId", ""),
                    getIntProperty(obj, "bossId", 0));
            }
            case "IT_Gate" -> {
                int gw = areaW > 0 ? areaW : gp.tileSize * 2;
                int gh = areaH > 0 ? areaH : gp.tileSize * 3;
                IT_Gate gate = new IT_Gate(gp, worldX, worldY, gw, gh, getStringProperty(obj, "gateId", ""));
                gate.after = getStringProperty(obj, "after", "");
                if (getBoolProperty(obj, "startsOpen", false)) gate.startOpen();
                return gate;
            }
            case "IT_InkWall" -> { return new IT_InkWall(gp, col, row, getStringProperty(obj, "after", "")); }
            case "IT_Lever" -> {
                return new IT_Lever(gp, col, row, getStringProperty(obj, "targetId", ""),
                        getStringProperty(obj, "puzzle", ""), getIntProperty(obj, "order", 0));
            }
            case "IT_Plate" -> {
                tile.IT_Plate plate = new tile.IT_Plate(gp, col, row, getStringProperty(obj, "signal", ""), getBoolProperty(obj, "heavy", false));
                plate.stays = staysOf(obj);
                plate.monstersToo = getBoolProperty(obj, "monsters", false);
                return plate;
            }
            case "IT_CrackedFloor" -> {
                int ts = gp.tileSize, aw = Math.max(1, Math.round(areaW / (float) ts)) * ts, ah = Math.max(1, Math.round(areaH / (float) ts)) * ts;
                boolean feet = "feet".equals(getStringProperty(obj, "gives", ""));
                tile.IT_CrackedFloor floor = new tile.IT_CrackedFloor(gp, Math.round(worldX / (float) ts) * ts, Math.round(worldY / (float) ts) * ts, aw, ah, feet ? "" : getStringProperty(obj, "signal", ""));
                floor.underFeet = feet;
                floor.away = "away".equals(getStringProperty(obj, "below", ""));
                floor.map = getStringProperty(obj, "targetMap", "");
                floor.spot = getStringProperty(obj, "spawnId", "");
                floor.col = getIntProperty(obj, "targetCol", -1);
                floor.row = getIntProperty(obj, "targetRow", -1);
                floor.strong = "strong".equals(getStringProperty(obj, "breaksFrom", ""));
                floor.look = getStringProperty(obj, "look", "");
                return floor;
            }
            case "IT_Lamp" -> { return new tile.IT_Lamp(gp, col, row, getStringProperty(obj, "after", ""), parseDirection(getStringProperty(obj, "faces", "right"))); }
            case "IT_Crystal" -> { return new tile.IT_Crystal(gp, col, row, getStringProperty(obj, "signal", ""), staysOf(obj)); }
            case "IT_Waterfall" -> {
                int ts = gp.tileSize, aw = Math.max(1, Math.round(areaW / (float) ts)) * ts, ah = Math.max(1, Math.round(areaH / (float) ts)) * ts;
                tile.IT_Waterfall falls = new tile.IT_Waterfall(gp, Math.round(worldX / (float) ts) * ts, Math.round(worldY / (float) ts) * ts, aw, ah);
                falls.after = getStringProperty(obj, "after", "");
                falls.dryAtFirst = "dry".equals(getStringProperty(obj, "first", ""));
                falls.away = "away".equals(getStringProperty(obj, "behind", ""));
                falls.map = getStringProperty(obj, "targetMap", "");
                falls.spot = getStringProperty(obj, "spawnId", "");
                falls.col = getIntProperty(obj, "targetCol", -1);
                falls.row = getIntProperty(obj, "targetRow", -1);
                return falls;
            }
            case "IT_Vine" -> { return new tile.IT_Vine(gp, col, row, getIntProperty(obj, "length", 2), getBoolProperty(obj, "berries", false), getStringProperty(obj, "look", "")); }
            case "IT_SunSpot" -> { return new tile.IT_SunSpot(gp, col, row, getIntProperty(obj, "wide", tile.IT_SunSpot.USUAL), getBoolProperty(obj, "leaves", true)); }
            case "IT_BigLeaf" -> { return new tile.IT_BigLeaf(gp, col, row); }
            case "IT_Bouncer" -> { return new tile.IT_Bouncer(gp, col, row, parseDirection(getStringProperty(obj, "throws", "right")), getIntProperty(obj, "far", 3)); }
            case "IT_Animal" -> { return new tile.IT_Animal(gp, col, row, getStringProperty(obj, "kind", "salamander")); }
            case "IT_ResetStone" -> { return new tile.IT_ResetStone(gp, col, row); }
            case "IT_Current" -> {
                return new tile.IT_Current(gp, worldX, worldY, areaW > 0 ? areaW : gp.tileSize, areaH > 0 ? areaH : gp.tileSize, parseDirection(getStringProperty(obj, "flows", "right")));
            }
            case "IT_Target" -> {
                return new tile.IT_Target(gp, col, row, getStringProperty(obj, "signal", ""), "straw".equals(getStringProperty(obj, "look", "")), getBoolProperty(obj, "exact", false));
            }
            case "IT_Statue" -> {
                tile.IT_Statue statue = new tile.IT_Statue(gp, col, row, getStringProperty(obj, "signal", ""),
                        parseDirection(getStringProperty(obj, "faces", "down")), parseDirection(getStringProperty(obj, "goal", "left")));
                if (getBoolProperty(obj, "mirror", false)) statue.beMirror();
                return statue;
            }
            case "IT_Bridge", "IT_CrackedWall", "IT_FightArea" -> {
                int ts = gp.tileSize, aw = areaW > 0 ? areaW : ts, ah = areaH > 0 ? areaH : ts;
                if ("IT_FightArea".equals(type)) return new tile.IT_FightArea(gp, worldX, worldY, aw, ah, getStringProperty(obj, "signal", ""),
                        getStringProperty(obj, "monster", ""), getIntProperty(obj, "count", 3), getIntProperty(obj, "waves", 1));
                int x = Math.round(worldX / (float) ts) * ts, y = Math.round(worldY / (float) ts) * ts; // these lie on whole tiles
                aw = Math.max(1, Math.round(aw / (float) ts)) * ts;
                ah = Math.max(1, Math.round(ah / (float) ts)) * ts;
                if ("IT_Bridge".equals(type)) return new tile.IT_Bridge(gp, x, y, aw, ah, getStringProperty(obj, "after", ""),
                        getStringProperty(obj, "from", ""), getStringProperty(obj, "end", ""));
                tile.IT_CrackedWall wall = new tile.IT_CrackedWall(gp, x, y, aw, ah, "rock".equals(getStringProperty(obj, "look", "")), getStringProperty(obj, "signal", ""));
                wall.behind = tile.IT_CrackedWall.Behind.of(getStringProperty(obj, "behind", ""));
                wall.map = getStringProperty(obj, "targetMap", "");
                wall.spot = getStringProperty(obj, "spawnId", "");
                wall.col = getIntProperty(obj, "targetCol", -1);
                wall.row = getIntProperty(obj, "targetRow", -1);
                wall.strong = "strong".equals(getStringProperty(obj, "breaksFrom", ""));
                wall.monster = getStringProperty(obj, "monster", "");
                wall.count = getIntProperty(obj, "count", 2);
                wall.afterFight = "beaten".equals(getStringProperty(obj, "sends", ""));
                return wall;
            }
            case "IT_PaintingPiece" -> { return new tile.IT_PaintingPiece(gp, col, row, getIntProperty(obj, "piece", 1)); }
            case "IT_Coins" -> {
                IT_Coins ic = new IT_Coins(gp, col, row);
                ic.coinValue = getIntProperty(obj, "amount", 1);
                return ic;
            }
            default -> {
                System.out.println("MapObjectLoader: Unknown interactive tile type '" + type + "'");
                return null;
            }
        }
    }

    private void applyCommonProperties(Entity entity, Element obj) {
        String tmxId = obj.getAttribute("id");
        if (!tmxId.isEmpty()) entity.tmxId = Integer.parseInt(tmxId);
        String facing = getStringProperty(obj, "facing", null);
        if (facing != null && !facing.isBlank()) entity.direction = parseDirection(facing);
        String id = getStringProperty(obj, "id", null);
        if (id != null && !id.isBlank()) entity.objectId = id;
        if (getBoolProperty(obj, "invisible", false)) entity.invisible = true;
        if (entity instanceof tile.interactiveTile t) t.style = getStringProperty(obj, "style", "");
        if (entity instanceof object.OBJ_Note note) note.style = getStringProperty(obj, "style", "");
        if (entity instanceof object.OBJ_SwordStone stone) stone.style = getStringProperty(obj, "style", "");
        entity.onlyDecoration = entity.type != Entity.TYPE_OBSTACLE && !getBoolProperty(obj, "pickup", true);
        entity.removeOnPickup = getBoolProperty(obj, "removeOnPickup", entity.removeOnPickup);
    }

    private void loadEvent(String type, Element obj, int col, int row,
                           int worldX, int worldY, int areaW, int areaH, double sf) {
        // Default event dimensions: if no area, use one tile
        int ew = (areaW > 0) ? areaW : gp.tileSize;
        int eh = (areaH > 0) ? areaH : gp.tileSize;

        switch (type) {
            case "MapTransition" -> {
                String tMap   = getStringProperty(obj, "targetMap", "");
                int    tCol   = getIntProperty(obj, "targetCol", -1);
                int    tRow   = getIntProperty(obj, "targetRow", -1);
                String spawnId = getStringProperty(obj, "spawnId", "");
                if (!tMap.isEmpty()) {
                    gp.eHandler.registerMapTransition(worldX, worldY, ew, eh,
                        tMap, tCol, tRow, spawnId);
                    gp.eHandler.looksLike(getStringProperty(obj, "looksLike", ""));
                }
            }
            case "HealingPool" -> {
                gp.eHandler.registerHealingPool(worldX, worldY, ew, eh);
            }
            case "DamageTrap" -> {
                int     damage     = getIntProperty(obj, "damage", 1);
                boolean repeatable = getBoolProperty(obj, "repeatable", true);
                gp.eHandler.registerDamageTrap(worldX, worldY, ew, eh, damage, repeatable);
            }
            case "DialogueTrigger" -> {
                String msg    = getStringProperty(obj, "message", "...").replace("\\n", "\n");
                String speaker = getStringProperty(obj, "speaker", "");
                boolean one   = getBoolProperty(obj, "oneShot", true);
                EventHandler.DialogueData shared = new EventHandler.DialogueData(msg, speaker, one);
                gp.eHandler.registerDialogueTrigger(worldX, worldY, ew, eh, shared);
            }
            case "ThoughtTrigger" -> {
                String msg    = getStringProperty(obj, "message", "...").replace("\\n", "\n");
                boolean one   = getBoolProperty(obj, "oneShot", true);
                int linger    = getIntProperty(obj, "linger", 120);
                int delay     = getIntProperty(obj, "delay", 0);
                EventHandler.ThoughtData data = new EventHandler.ThoughtData(msg, one, linger, delay);
                data.after = getStringProperty(obj, "after", "");
                data.mark = getStringProperty(obj, "mark", "");
                data.voice = getBoolProperty(obj, "voice", false);
                gp.eHandler.registerThoughtTrigger(worldX, worldY, ew, eh, data);
            }
            case "LevelGate" -> {
                int    min   = getIntProperty(obj, "minLevel", 0);
                String msg   = getStringProperty(obj, "message",
                    "You cannot pass here.").replace("\\n", "\n");
                String tMap  = getStringProperty(obj, "targetMap", "");
                int    tCol  = getIntProperty(obj, "targetCol", -1);
                int    tRow  = getIntProperty(obj, "targetRow", -1);
                String sid   = getStringProperty(obj, "spawnId", "");
                String reqItem = getStringProperty(obj, "requiredItem", "");
                boolean consume = getBoolProperty(obj, "consumeItem", false);
                String reqFrag = getStringProperty(obj, "requiredFragment", "");
                boolean permOpen = getBoolProperty(obj, "permanentOpen", false);
                gp.eHandler.registerLevelGate(worldX, worldY, ew, eh,
                    min, msg, tMap, tCol, tRow, sid, reqItem, consume, reqFrag, permOpen);
                gp.eHandler.looksLike(getStringProperty(obj, "looksLike", ""));
            }
            case "Checkpoint" -> {
                boolean silent = getBoolProperty(obj, "silent", false);
                gp.eHandler.registerCheckpoint(worldX, worldY, ew, eh, silent);
            }
            case "QuestTrigger" -> {
                String  qId   = getStringProperty(obj, "questId", "");
                int     prog  = getIntProperty(obj, "progress", 1);
                boolean one   = getBoolProperty(obj, "oneShot", true);
                if (!qId.isEmpty())
                    gp.eHandler.registerQuestTrigger(worldX, worldY, ew, eh, qId, prog, one);
            }
            case "FragmentTrigger" -> {
                String  fId  = getStringProperty(obj, "fragmentId", "");
                boolean one  = getBoolProperty(obj, "oneShot", true);
                if (!fId.isEmpty())
                    gp.eHandler.registerFragmentTrigger(worldX, worldY, ew, eh, fId, one, getStringProperty(obj, "skill", ""));
            }
            case "BossIntroTrigger" -> {
                String  bossName = getStringProperty(obj, "bossName", "");
                boolean one      = getBoolProperty(obj, "oneShot", true);
                if (!bossName.isEmpty())
                    gp.eHandler.registerBossIntroTrigger(worldX, worldY, ew, eh, bossName, one);
            }
            case "LightCurtain" -> {
                Color night;
                try { night = Color.decode(getStringProperty(obj, "nightColor", "#0b0a1e").trim()); }
                catch (NumberFormatException e) { night = Color.decode("#0b0a1e"); }
                gp.lightCurtain.set(worldX + ew / 2, worldY + eh / 2, Math.max(0f, Math.min(0.95f, getFloatProperty(obj, "ambientLight", 0.7f))), night, getStringProperty(obj, "particles", "spores"));
            }
            case "SpawnPoint" -> {
                // If this SpawnPoint has newGame=true it is the authoritative New Game spawn.
                // Otherwise it only overwrites the default if no newGame spawn has been set yet.
                boolean isNewGameSpawn = getBoolProperty(obj, "newGame", false);
                boolean hasNewGameSpawn = gp.mapManager.hasNewGameSpawn;
                boolean arrivalOnly = getBoolProperty(obj, "arrivalOnly", false) && gp.mapManager.defaultSpawnCol >= 0;
                if (isNewGameSpawn || !hasNewGameSpawn && !arrivalOnly) {
                    gp.mapManager.defaultSpawnCol = col;
                    gp.mapManager.defaultSpawnRow = row;
                    if (isNewGameSpawn) gp.mapManager.hasNewGameSpawn = true;
                    System.out.println("MapObjectLoader: Default SpawnPoint at (" + col + "," + row + ")"
                        + (isNewGameSpawn ? " [newGame]" : ""));
                }
                // Also register as a named spawn if an 'id' is provided (for door transitions)
                String sid = getStringProperty(obj, "id", "");
                if (!sid.isEmpty()) {
                    gp.eHandler.registerNamedSpawnPoint(sid, col, row);
                    System.out.println("MapObjectLoader: SpawnPoint '" + sid + "' registered as named spawn");
                }
            }
            case "CameraShake" -> {
                String intensity = getStringProperty(obj, "intensity", "medium");
                gp.eHandler.registerCameraShake(worldX, worldY, ew, eh, intensity);
            }
            case "SpawnZone" -> {
                String monType  = getStringProperty(obj, "monster",   "MON_monster");
                int    maxAmt   = getIntProperty(obj, "maxAmount",  5);
                int    interval = getIntProperty(obj, "interval",   300);
                boolean confined = getBoolProperty(obj, "confined",   false);
                int    actRange  = getIntProperty(obj, "activationRange", 0);
                int    totalLim  = getIntProperty(obj, "totalLimit",  0);
                String lootItm  = getStringProperty(obj, "lootItem",  "");
                String lootFrag = getStringProperty(obj, "lootFragment", "");
                // Check for a <polygon> child, if present build an exact polygon zone.
                // NOTE: worldX/worldY have already been shifted to the bounding-box top-left
                // by the outer parsing block (worldX += minPX*sf). To recover the correct
                // absolute world coords for each point use (rawX - minRawX)*sf + worldX,
                // mirroring the same two-pass approach used by the WaterZone polygon case.
                IntPolygon spawnPoly = null;
                NodeList spawnPolyNodes = obj.getElementsByTagName("polygon");
                if (spawnPolyNodes.getLength() > 0) {
                    String pts = ((Element) spawnPolyNodes.item(0)).getAttribute("points");
                    if (pts != null && !pts.isEmpty()) {
                        String[] tokens = pts.trim().split("\\s+");
                        double[] rawX = new double[tokens.length];
                        double[] rawY = new double[tokens.length];
                        int n = 0;
                        double minRawX = Double.MAX_VALUE, minRawY = Double.MAX_VALUE;
                        double maxRawX = -Double.MAX_VALUE, maxRawY = -Double.MAX_VALUE;
                        for (String pt : tokens) {
                            String[] xy = pt.split(",");
                            if (xy.length < 2) continue;
                            rawX[n] = Double.parseDouble(xy[0]);
                            rawY[n] = Double.parseDouble(xy[1]);
                            if (rawX[n] < minRawX) minRawX = rawX[n];
                            if (rawY[n] < minRawY) minRawY = rawY[n];
                            if (rawX[n] > maxRawX) maxRawX = rawX[n];
                            if (rawY[n] > maxRawY) maxRawY = rawY[n];
                            n++;
                        }
                        if (n >= 3) {
                            int[] xs = new int[n];
                            int[] ys = new int[n];
                            for (int pi = 0; pi < n; pi++) {
                                // worldX is already the bounding-box top-left, so:
                                // worldX + (rawX[pi] - minRawX) * sf
                                xs[pi] = worldX + (int)((rawX[pi] - minRawX) * sf);
                                ys[pi] = worldY + (int)((rawY[pi] - minRawY) * sf);
                            }
                            spawnPoly = new IntPolygon(xs, ys, n);
                            // Override the AABB bounds so the sampling loop uses the polygon's bounds
                            areaW = (int)((maxRawX - minRawX) * sf);
                            areaH = (int)((maxRawY - minRawY) * sf);
                            // worldX/worldY are already the correct bounding-box origin
                        }
                    }
                }
                gp.eHandler.registerSpawnZone(worldX, worldY, areaW, areaH, spawnPoly,
                                               monType, maxAmt, interval,
                                               confined, actRange, totalLim, lootItm, lootFrag);
                EventHandler.SpawnZoneData zone = gp.eHandler.spawnZones.get(gp.eHandler.spawnZones.size() - 1);
                zone.after = getStringProperty(obj, "after", "");
                zone.raises = getStringProperty(obj, "raises", "");
                zone.ink = getBoolProperty(obj, "ink", false);
            }
            case "Mark" -> gp.eHandler.registerMark(worldX, worldY, ew, eh, getStringProperty(obj, "mark", ""), getBoolProperty(obj, "retry", false));
            case "GreyZone" -> gp.eHandler.registerGreyZone(worldX, worldY, ew, eh, getStringProperty(obj, "until", ""));
            case "KeyHint" -> {
                if (gp.keyHints != null) gp.keyHints.add("hint" + obj.getAttribute("id"), getStringProperty(obj, "action", ""),
                        getStringProperty(obj, "text", ""), getStringProperty(obj, "after", ""), getStringProperty(obj, "until", ""),
                        worldX + areaW / 2, worldY, getIntProperty(obj, "range", 4), getBoolProperty(obj, "over", false));
            }
            case "MobSpawnerZone" -> {
                // Registers a rectangle where the MobSpawner (time-of-day spawning) may place mobs.
                // Place a Rectangle object in the Events layer with type=MobSpawnerZone.
                gp.mobSpawner.addZone(worldX, worldY, Math.max(gp.tileSize, areaW), Math.max(gp.tileSize, areaH));
            }
            case "QuestDefinition" -> {
                // Register a new quest from Tiled map properties.
                // Properties: questId (String), questName (String), questDesc (String), target (int)
                String qId   = getStringProperty(obj, "questId", "");
                String qName = getStringProperty(obj, "questName", "");
                String qDesc = getStringProperty(obj, "questDesc", "");
                int    qTgt  = getIntProperty(obj, "target", 1);
                if (!qId.isEmpty() && !qName.isEmpty() && gp.questManager != null) {
                    gp.questManager.addQuest(qId, qName, qDesc, qTgt);
                    System.out.println("MapObjectLoader: Quest registered '" + qId + "' -> " + qName);
                }
            }
            case "WaterZone" -> {
                boolean firm = "firm".equals(getStringProperty(obj, "bank", ""));
                String way = getStringProperty(obj, "flows", "");
                int flows = way.isBlank() ? -1 : parseDirection(way);
                // Check for a polygon child, if present, register the exact polygon shape.
                // NOTE: worldX/worldY have already been shifted to the bounding-box top-left
                // by the time loadEvent is called (worldX += minPX*sf). To recover absolute
                // world coords for each point we use: worldX + (px - minPX)*sf, which requires
                // a two-pass parse (first to find minPX/minPY, then to build the polygon).
                NodeList polyNodes = obj.getElementsByTagName("polygon");
                if (polyNodes.getLength() > 0) {
                    String pts = ((org.w3c.dom.Element) polyNodes.item(0)).getAttribute("points");
                    if (pts != null && !pts.isEmpty()) {
                        String[] tokens = pts.trim().split("\\s+");
                        double[] rawX = new double[tokens.length];
                        double[] rawY = new double[tokens.length];
                        int n = 0;
                        double minPX = Double.MAX_VALUE, minPY = Double.MAX_VALUE;
                        for (String pt : tokens) {
                            String[] xy = pt.split(",");
                            if (xy.length < 2) continue;
                            rawX[n] = Double.parseDouble(xy[0]);
                            rawY[n] = Double.parseDouble(xy[1]);
                            if (rawX[n] < minPX) minPX = rawX[n];
                            if (rawY[n] < minPY) minPY = rawY[n];
                            n++;
                        }
                        if (n >= 3) {
                            int[] xs = new int[n];
                            int[] ys = new int[n];
                            for (int k = 0; k < n; k++) {
                                // worldX is bounding-box top-left: worldX + (px - minPX)*sf
                                xs[k] = worldX + (int)((rawX[k] - minPX) * sf);
                                ys[k] = worldY + (int)((rawY[k] - minPY) * sf);
                            }
                            gp.eHandler.registerWaterZone(new IntPolygon(xs, ys, n), firm, flows);
                        } else {
                            gp.eHandler.registerWaterZone(new gfx.geom.Rect(worldX, worldY, Math.max(1, ew), Math.max(1, eh)), firm, flows);
                        }
                    } else {
                        gp.eHandler.registerWaterZone(new gfx.geom.Rect(worldX, worldY, Math.max(1, ew), Math.max(1, eh)), firm, flows);
                    }
                } else {
                    gp.eHandler.registerWaterZone(new gfx.geom.Rect(worldX, worldY, Math.max(1, ew), Math.max(1, eh)), firm, flows);
                }
            }
            case "MemoryGate" -> {
                int    req  = getIntProperty(obj, "requiredFragments", 1);
                String msg  = getStringProperty(obj, "message",
                    "The path is sealed. You need more memories.").replace("\\n", "\n");
                String tMap = getStringProperty(obj, "targetMap", "");
                int    tCol = getIntProperty(obj, "targetCol", -1);
                int    tRow = getIntProperty(obj, "targetRow", -1);
                String sid  = getStringProperty(obj, "spawnId", "");
                gp.eHandler.registerMemoryGate(worldX, worldY, ew, eh,
                    req, msg, tMap, tCol, tRow, sid, getStringProperty(obj, "requiredFragment", ""));
                gp.eHandler.looksLike(getStringProperty(obj, "looksLike", ""));
            }
            default -> System.out.println("MapObjectLoader: Unknown event '" + type + "'");
        }
    }

    /**
     * Creates a monster entity by name for use in dynamic systems (e.g. SpawnZone).
 * No level scaling or property reading, uses defaults.
     */
    public Entity createMonsterByName(String type, int col, int row) {
        String id = switch (type) {
            case "MON_monster"         -> "painted_crab";
            case "MON_SkeletonArcher"  -> "drowned_sketch";
            case "MON_Shade"           -> "shade_wolf";
            case "MON_Inkblot", "Inkblot" -> "inkblot";
            case "BOSS_WitheredTree"   -> "withered_tree";
            case "BOSS_Phantom"        -> "phantom";
            default                    -> type;
        };
        Entity m = MonsterFactory.create(gp, id, col, row);
        if (m == null) System.out.println("MapObjectLoader: Unknown monster type '" + type + "'");
        return m;
    }

    private void spawnMonsterArea(Element obj, int startCol, int startRow,
                                  int areaW, int areaH, int startIdx) {
        String monType = getStringProperty(obj, "monster", "MON_monster");
        int    count   = getIntProperty(obj, "count", 3);
        int    cols    = Math.max(1, areaW / gp.tileSize);
        int    rows    = Math.max(1, areaH / gp.tileSize);
        int    pCol    = gp.player.worldX / gp.tileSize;
        int    pRow    = gp.player.worldY / gp.tileSize;
        java.util.Random rng = new java.util.Random();
        int placed = 0;
        for (int i = 0; i < count && startIdx + placed < gp.monster.length; i++) {
            int c = startCol + rng.nextInt(cols);
            int r = startRow + rng.nextInt(rows);
            // Skip positions too close to the player (within 3 tiles)
            if (Math.abs(c - pCol) < 3 && Math.abs(r - pRow) < 3) continue;
            Entity m = createMonster(monType, c, r, obj);
            if (m != null) {
                applyCommonProperties(m, obj);
                gp.monster[startIdx + placed++] = m;
            }
        }
        System.out.println("MapObjectLoader: MonsterArea -> " + placed + " x " + monType);
    }

    /**
     * Creates any game entity by name string.
     * Used for chest loot, generic object fallback, and MonsterArea monster type.
     */
    public Entity createEntityByName(String name) {
        Entity entity = switch (name) {
            case "Compas"  -> ItemFactory.create(gp, "compas");
            case "Key"     -> new OBJ_Key(gp);
            case "Potion"  -> new OBJ_Potion(gp);
            case "Boots"   -> ItemFactory.create(gp, "boots");
            case "Gem"     -> new OBJ_Gem(gp);
            case "Sword", "Normal Sword"   -> ItemFactory.create(gp, "wooden_sword");
            case "Shield", "Wood Shield"   -> ItemFactory.create(gp, "wooden_shield");
            case "Heart"   -> new OBJ_Heart(gp);
            case "Mana"    -> new OBJ_ManaCrystal(gp);
            case "Arrow"   -> new OBJ_Arrow(gp);
            case "Torch"   -> new OBJ_Torch(gp);
            case "Book"    -> ItemFactory.create(gp, "spell_book");
            case "Coins"   -> new OBJ_Coins(gp);
            case "Tower"   -> new OBJ_Tower(gp);
            case "Tent"    -> new OBJ_Tent(gp);
            case "Light"   -> {
                Entity l = new Entity(gp);
                l.name = "Light"; l.type = Entity.TYPE_UTILITY; l.lightSource = true; l.lightRadius = 4; l.collision = false;
                yield l;
            }
            default        -> null;
        };
        if (entity != null) return entity;

        entity = ItemFactory.create(gp, name);
        if (entity != null) return entity;

        return ItemFactory.create(gp, normalizeItemId(name));
    }

    private Entity createFactoryItem(String itemId, Element obj) {
        if (itemId == null || itemId.isBlank()) return null;
        Entity item = ItemFactory.create(gp, itemId);
        if (item == null) item = ItemFactory.create(gp, normalizeItemId(itemId));
        if (item == null) return null;

        int amount = getIntProperty(obj, "amount", 1);
        if (amount > 1) item.amount = amount;
        return item;
    }

    private String normalizeItemId(String raw) {
        if (raw == null) return "";
        return raw.trim().toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    private Entity createLightMarker(Element obj, boolean eventLayer) {
        Entity light = new object.LightMarker(gp, getIntProperty(obj, "lightRadius", 4),
                getStringProperty(obj, "after", ""), getIntProperty(obj, "near", 0));
        String colorHex = getStringProperty(obj, "lightColor", null);
        if (colorHex != null && !colorHex.isBlank()) {
            try { light.lightColor = Color.decode(colorHex.trim()); }
            catch (NumberFormatException ignored) {}
        }
        light.eventLayerLight = eventLayer;
        return light;
    }

    private void spawnTowerEyes() {
        for (Entity entity : gp.obj) {
            if (entity instanceof OBJ_Tower tower) tower.spawnEye();
        }
    }

    private void clearEventLayerLights() {
        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] != null && gp.obj[i].eventLayerLight) {
                gp.obj[i] = null;
            }
        }
    }

    private void applyLoadedWorldPosition(Entity entity, String type, Element obj, int worldX, int worldY) {
        entity.worldX = worldX;
        entity.worldY = worldY;
        if (entity.lightSource && isLightMarkerType(type) && isPointObject(obj)) {
            entity.worldX -= gp.tileSize / 2;
            entity.worldY -= gp.tileSize / 2;
        }
    }

    private boolean isLightMarkerType(String type) {
        return "Light".equalsIgnoreCase(type) || "Lighting".equalsIgnoreCase(type);
    }

    private boolean isPointObject(Element obj) {
        return obj.getElementsByTagName("point").getLength() > 0;
    }

    private int firstFreeSlot(Entity[] arr) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == null) return i;
        return arr.length;
    }

    private int firstFreeSlot(tile.interactiveTile[] arr) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == null) return i;
        return arr.length;
    }

    private int parseDirection(String dir) {
        return switch (dir.trim().toLowerCase()) {
            case "up"    -> Entity.DIR_UP;
            case "left"  -> Entity.DIR_LEFT;
            case "right" -> Entity.DIR_RIGHT;
            default      -> Entity.DIR_DOWN;
        };
    }

    private Document parseXmlResource(String path) throws Exception {
        Document document = ResourceCache.loadXml(path);
        if (document == null) {
            System.out.println("MapObjectLoader: XML resource not found: " + path);
            return null;
        }
        return document;
    }

    /** Reads a named property from the direct {@code <properties>} child of {@code element}. */
    private String getStringProperty(Element element, String name, String defaultValue) {
        org.w3c.dom.NodeList children = element.getChildNodes();
        for (int c = 0; c < children.getLength(); c++) {
            if (!(children.item(c) instanceof Element child)) continue;
            if (!"properties".equals(child.getTagName())) continue;
            org.w3c.dom.NodeList props = child.getChildNodes();
            for (int p = 0; p < props.getLength(); p++) {
                if (!(props.item(p) instanceof Element property)) continue;
                if (!"property".equals(property.getTagName())) continue;
                if (!name.equals(property.getAttribute("name"))) continue;
                String value = property.getAttribute("value");
                if (value == null || value.isBlank()) value = property.getTextContent();
                // Treat blank/empty the same as missing, use the caller's default.
                // This makes message="" in Tiled fall back to "You cannot pass here." etc.
                if (value == null || value.isBlank()) return defaultValue;
                return value;
            }
        }
        return defaultValue;
    }

    private String getFirstStringProperty(Element element, String defaultValue, String... names) {
        for (String name : names) {
            String value = getStringProperty(element, name, null);
            if (value != null && !value.isBlank()) return value;
        }
        return defaultValue;
    }

    private int getIntProperty(Element element, String name, int defaultValue) {
        String v = getStringProperty(element, name, null);
        if (v == null || v.isBlank()) return defaultValue;
        try { return Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return defaultValue; }
    }

    private int getFirstIntProperty(Element element, int defaultValue, String... names) {
        for (String name : names) {
            String value = getStringProperty(element, name, null);
            if (value == null || value.isBlank()) continue;
            try { return Integer.parseInt(value.trim()); } catch (NumberFormatException ignored) {}
        }
        return defaultValue;
    }

    private float getFloatProperty(Element element, String name, float defaultValue) {
        String v = getStringProperty(element, name, null);
        if (v == null || v.isBlank()) return defaultValue;
        try { return Float.parseFloat(v.trim()); } catch (NumberFormatException e) { return defaultValue; }
    }

    private boolean getBoolProperty(Element element, String name, boolean defaultValue) {
        String v = getStringProperty(element, name, null);
        if (v == null || v.isBlank()) return defaultValue;
        return Boolean.parseBoolean(v.trim());
    }

    private boolean getFirstBoolProperty(Element element, boolean defaultValue, String... names) {
        for (String name : names) {
            String value = getStringProperty(element, name, null);
            if (value == null || value.isBlank()) continue;
            return Boolean.parseBoolean(value.trim());
        }
        return defaultValue;
    }
}
