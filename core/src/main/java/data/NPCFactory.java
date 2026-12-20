package data;

import gfx.Sprite;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import entity.Entity;
import entity.NPC_Generic;
import main.GamePanel;

/**
 * Creates NPC entities from JSON definitions in res/data/npcs.json.
 * Adding a new NPC = add a JSON entry + spritesheets, zero Java code.
 *
 * JSON structure per NPC:
 * {
 *   "id": "smith",
 *   "name": "Gunther the Smith",
 *   "sprite": "/res/NPC/smith_walk-sheet",
 *   "idleSprite": "/res/NPC/smith_idle-sheet",
 *   "speed": 1,
 *   "walkFrameCount": 6,
 *   "staticNPC": true,
 *   "guardMode": false,
 *   "portrait": "/res/NPC/smith_portrait",
 *   "lightRadius": 4,
 *   "lightColor": "#8844ff",
 *   "activities": {
 *     "forge": { "sprite": "/res/NPC/smith_forge-sheet", "frames": [4,4,4,4], "speed": 10 },
 *     "hammer": { "sprite": "/res/NPC/smith_hammer-sheet", "frames": [6,6,6,6], "speed": 8 }
 *   },
 *   "dialogues": {
 *     "0": ["Welcome, traveler.", "Bring me iron ore."],
 *     "1": ["Good iron! Let me work.", "Come back soon."],
 *     "2": ["Your sword is ready!"]
 *   },
 *   "states": [
 *     { "id": "idle_shop", "direction": 0, "dialogueSet": 0, "stationary": true },
 *     { "id": "forging", "animation": "forge", "direction": 3, "offset": [2, 0],
 *       "dialogueSet": 1, "stationary": true, "requiredQuestComplete": "gather_iron" }
 *   ]
 * }
 */
public class NPCFactory {

    private static final HashMap<String, NPCDef> npcDefs = new HashMap<>();
    private static boolean loaded = false;

    /** Clears the cached definitions so the next call to loadDefinitions() re-reads the JSON.
     *  Also auto-syncs src/res/data/npcs.json → bin/res/data/npcs.json when running from
     *  the file system (debug mode), so pressing R picks up edits without a manual sync step. */
    public static void invalidateCache() {
        try {
            java.net.URL url = NPCFactory.class.getResource("/res/data/npcs.json");
            if (url != null && "file".equals(url.getProtocol())) {
                java.io.File binFile = new java.io.File(url.toURI());
                java.io.File srcFile = new java.io.File(
                    binFile.getAbsolutePath().replace(
                        java.io.File.separator + "bin" + java.io.File.separator,
                        java.io.File.separator + "src" + java.io.File.separator));
                if (srcFile.exists()) {
                    java.nio.file.Files.copy(srcFile.toPath(), binFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    System.out.println("[NPCFactory] Synced npcs.json from src");
                }
            }
        } catch (Exception e) {
            System.out.println("[NPCFactory] Sync warning: " + e.getMessage());
        }
        npcDefs.clear();
        loaded = false;
    }

    /** Load NPC definitions from JSON resource. Call once at startup. */
    public static void loadDefinitions() {
        if (loaded) return;
        loaded = true;

        try (InputStream is = util.ResourceCache.openClasspathStream("/res/data/npcs.json")) {
            if (is == null) {
                System.out.println("[NPCFactory] npcs.json not found — no data-driven NPCs loaded");
                return;
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            parseJsonArray(sb.toString());
            System.out.println("[NPCFactory] Loaded " + npcDefs.size() + " NPC definitions");
        } catch (Exception e) {
            System.out.println("[NPCFactory] Error loading npcs.json: " + e.getMessage());
        }
    }

    /** Read the file again. If nothing usable is in it the old definitions stay, and this is false. */
    public static boolean reload() {
        HashMap<String, NPCDef> old = new HashMap<>(npcDefs);
        loaded = false;
        loadDefinitions();
        if (!npcDefs.isEmpty()) return true;
        npcDefs.putAll(old);
        return false;
    }

    public static java.util.List<String> getRegisteredIds() {
        if (!loaded) loadDefinitions();
        return new java.util.ArrayList<>(npcDefs.keySet());
    }

    /** Check if a definition exists for the given id. */
    public static boolean has(String id) {
        if (!loaded) loadDefinitions();
        return npcDefs.containsKey(id);
    }

    /**
     * Create an NPC entity from its JSON id. Applies all JSON-defined properties
     * (sprites, dialogues, activities, states). Returns null if id not found.
     *
     * @param gp  GamePanel reference
     * @param id  NPC definition id from npcs.json
     * @param col tile column for spawn position
     * @param row tile row for spawn position
     */
    public static NPC_Generic create(GamePanel gp, String id, int col, int row) {
        return createAt(gp, id, col * gp.tileSize, row * gp.tileSize);
    }

    /**
     * Create an NPC at an exact pixel position. col/row are derived from the
     * pixel coords so spawnCol/spawnRow always match the actual world position.
     */
    public static NPC_Generic createAt(GamePanel gp, String id, int worldX, int worldY) {
        if (!loaded) loadDefinitions();

        NPCDef def = npcDefs.get(id);
        if (def == null) {
            System.out.println("[NPCFactory] Unknown NPC id: '" + id + "'");
            return null;
        }

        int col = worldX / gp.tileSize;
        int row = worldY / gp.tileSize;

        NPC_Generic npc = new NPC_Generic(gp);
        npc.worldX = worldX;
        npc.worldY = worldY;
        npc.spawnCol = col;
        npc.spawnRow = row;

        applyPresentation(gp, npc, def);

        // Dialogues, support both numeric ("0","1") and named ("intro","thanks") keys
        {
            int nextNamedIdx = 0;
            // First pass: find max numeric index so named keys start after
            for (String key : def.dialogues.keySet()) {
                try { int n = Integer.parseInt(key); if (n >= nextNamedIdx) nextNamedIdx = n + 1; }
                catch (NumberFormatException e) { /* named key */ }
            }
            for (Map.Entry<String, ArrayList<String>> entry : def.dialogues.entrySet()) {
                String key = entry.getKey();
                int setIdx;
                try { setIdx = Integer.parseInt(key); }
                catch (NumberFormatException e) { setIdx = nextNamedIdx++; }
                if (npc.dialogueNameMap == null) npc.dialogueNameMap = new java.util.HashMap<>();
                npc.dialogueNameMap.put(key, setIdx);
                ArrayList<String> lines = entry.getValue();
                String[][] dialogues = npc.ensureDialogues();
                if (setIdx >= 0 && setIdx < dialogues.length) {
                    for (int l = 0; l < lines.size() && l < dialogues[setIdx].length; l++) {
                        dialogues[setIdx][l] = lines.get(l).replace("\\n", "\n");
                    }
                }
            }
        }

        for (StateDef sd : def.states) {
            NPC_Generic.NPCActivityState state = new NPC_Generic.NPCActivityState();
            state.id = sd.id;
            state.animationKey = sd.animation;
            state.direction = sd.direction;
            state.dialogueSet = sd.dialogueSet;
            state.stationary = sd.stationary;
            // Offset-based position: relative to spawn tile
            if (sd.offsetCol != 0 || sd.offsetRow != 0) {
                state.posCol = col + sd.offsetCol;
                state.posRow = row + sd.offsetRow;
            } else {
                state.posCol = sd.posCol;
                state.posRow = sd.posRow;
            }
            state.requiredQuestComplete = sd.requiredQuestComplete;
            state.requiredQuestActive = sd.requiredQuestActive;
            state.dialogueName = sd.dialogueName;
            state.requiredFragments = sd.requiredFragments;
            state.requiredBoss = sd.requiredBoss;
            state.requiredStoryAct = sd.requiredStoryAct;
            state.requiredLevel = sd.requiredLevel;
            state.npcNotMet = sd.npcNotMet;
            state.marksNpcMet = sd.marksNpcMet;
            state.requiredFragmentId = sd.requiredFragmentId;
            state.once = sd.once;
            npc.activityStates.add(state);
        }

        npc.chat = def.chat;
        npc.game = def.props.get("game");
        npc.gameAsk = def.props.get("gameAsk");
        npc.gameTired = def.props.get("gameTired");
        npc.gameYes = def.props.get("gameYes");
        npc.gift = def.props.get("gift");

        // objectId for save state, default to npcId so Tiled 'id' property is not required
        String objId = def.props.get("objectId");
        npc.objectId = (objId != null && !objId.isBlank()) ? objId : id;

        if (def.shop != null) {
            npc.shopSellMultiplier = def.shop.sellMultiplier;
            npc.shopId = npc.objectId;
            npc.shopAfterQuest = def.shop.afterQuest;
            npc.shopBuys = def.shop.buys;
            // Rebuild fresh ShopListing instances per NPC spawn (defs are shared/cached) and
            // restore any previously-purchased stock from gp.shopStock (see UI.buyItem/sellItem).
            npc.shopItems = new ArrayList<>();
            for (ui.ShopListing src : def.shop.items) {
                ui.ShopListing listing = new ui.ShopListing(src.itemId, src.price, src.maxStock);
                listing.needs.putAll(src.needs);
                if (!listing.infinite()) {
                    Integer saved = gp.shopStock.get(npc.shopId + ":" + listing.itemId);
                    if (saved != null) listing.stock = saved;
                }
                npc.shopItems.add(listing);
            }
        }

        npc.syncQuestDrivenNpcState();
        return npc;
    }

    /**
     * Apply every "how does this NPC look and move" property: name, speed, sprites, activity
     * sheets, scale, light, portrait. Shared by the singleplayer path (createAt, reading
 * npcs.json) and the multiplayer path (createFromServer, reading an npc_spawn packet)
     * both need exactly this, and only this, to put something on screen. Dialogues, states and
     * the shop are deliberately NOT here: in multiplayer they belong to the server.
     */
    private static final gfx.Color LANTERN = new gfx.Color(255, 208, 140);

    private static void applyPresentation(GamePanel gp, NPC_Generic npc, NPCDef def) {
        String id = def.props.getOrDefault("id", def.props.getOrDefault("npcId", "?"));

        if (def.props.containsKey("name")) npc.name = def.props.get("name");
        if (def.props.containsKey("speed")) npc.speed = intVal(def.props, "speed", 1);
        if (def.props.containsKey("walkFrameCount")) npc.walkFrameCount = intVal(def.props, "walkFrameCount", 6);
        if (boolVal(def.props, "staticNPC", false)) npc.staticNPC = true;
        if (boolVal(def.props, "guardMode", false)) npc.guardMode = true;
        int idleDir = intVal(def.props, "idleDirection", -1);
        if (idleDir >= 0) npc.idleDirection = idleDir;
        int dialogueIdleDir = intVal(def.props, "dialogueIdleDirection", -1);
        if (dialogueIdleDir >= 0) npc.dialogueIdleDirection = dialogueIdleDir;
        npc.walkFramesPerRow = intArrayVal(def.props, "walkFramesPerRow", new int[]{6, 6, 6, 6});
        npc.idleFramesPerRow = intArrayVal(def.props, "idleFramesPerRow", new int[]{6, 6, 6, 6});
        float spriteScaleVal = floatVal(def.props, "spriteScale", 1.0f);
        if (spriteScaleVal > 0) npc.spriteScale = spriteScaleVal;
        // Hitbox scales with the sprite instead of staying pinned to NPC_Generic's default
        // (constructor-time, spriteScale-1.0) box: Entity.draw() grows the sprite horizontally-
        // centered but bottom-anchored (feet stay at the tile's bottom edge), so a bigger
        // spriteScale should widen/heighten the hitbox around that same base, not just leave a
        // tiny fixed box under a now much bigger sprite. Keeps the modest "near the feet"
        // proportions the box already has at scale 1.0, not a full head-to-toe hitbox.
        if (def.props.containsKey("solidArea.width")) {
            int ts = gp.tileSize;
            npc.solidArea.setBounds(intVal(def.props, "solidArea.x", 20) * ts / 64, intVal(def.props, "solidArea.y", 22) * ts / 64,
                intVal(def.props, "solidArea.width", 24) * ts / 64, intVal(def.props, "solidArea.height", 22) * ts / 64);
            npc.solidAreaDefaultX = npc.solidArea.x;
            npc.solidAreaDefaultY = npc.solidArea.y;
            if (!MonsterFactory.readHurtArea(npc, def.props, ts)) npc.setHurtBox(npc.solidArea.x, npc.solidArea.y, npc.solidArea.width, npc.solidArea.height);
        } else if (spriteScaleVal != 1.0f) {
            int baseW = npc.solidArea.width, baseH = npc.solidArea.height;
            int scaledW = Math.round(baseW * spriteScaleVal);
            int scaledH = Math.round(baseH * spriteScaleVal);
            int tileFootprint = gp.tileSize; // the sprite's horizontal center is the tile's center
            npc.solidArea.x = (tileFootprint - scaledW) / 2;
            // Bottom edge stays where the unscaled box's bottom edge was (near the feet); grow upward.
            int baseBottomY = npc.solidArea.y + baseH;
            npc.solidArea.y = baseBottomY - scaledH;
            npc.solidArea.width = scaledW;
            npc.solidArea.height = scaledH;
            npc.solidAreaDefaultX = npc.solidArea.x;
            npc.solidAreaDefaultY = npc.solidArea.y;

            int hcx = npc.solidArea.x + npc.solidArea.width  / 2;
            int hcy = npc.solidArea.y + npc.solidArea.height / 2;
            int hr  = Math.min(npc.solidArea.width, npc.solidArea.height) / 2;
            npc.setOctagonHurt(hcx, hcy, hr);
        }
        int interactRangeVal = intVal(def.props, "interactRange", 0);
        npc.interactRange = interactRangeVal > 0 ? interactRangeVal : gp.tileSize * 5 / 4;
        int depthSortYOffsetVal = intVal(def.props, "depthSortYOffset", 0);
        npc.depthSortYOffset = depthSortYOffsetVal;
        npc.standsOnProp = boolVal(def.props, "standsOnProp", false);
        // Activity key to switch to while this NPC is being talked to (e.g. blacksmith stops
        // forging and just idles mid-conversation), restored automatically when dialogue ends.
        String dialogueActivityVal = def.props.get("dialogueActivity");
        if (dialogueActivityVal != null && !dialogueActivityVal.isBlank()) {
            npc.dialogueActivity = dialogueActivityVal;
        }
        String portrait = def.props.get("portrait");
        if (portrait != null && !portrait.isBlank()) npc.portraitPath = portrait;
        if (!def.greetings.isEmpty()) npc.greetings = def.greetings.toArray(new String[0]);
        npc.reactions = def.reactions;

        // lightRadius / lightColor: make this NPC emit light so it beckons the player in dark areas.
        // Mirrors MapObjectLoader's Tiled "lightRadius"/"lightColor" NPC properties, but data-driven from npcs.json.
        // Everybody carries a little light; 0 for none.
        int npcLightRadius = intVal(def.props, "lightRadius", 2);
        if (npcLightRadius > 0) {
            npc.lightSource = true;
            npc.lightRadius = npcLightRadius;
            npc.lightColor = LANTERN;
            String npcLightColor = def.props.get("lightColor");
            if (npcLightColor != null && !npcLightColor.isBlank()) {
                try { npc.lightColor = gfx.Color.decode(npcLightColor.trim()); }
                catch (NumberFormatException ignored) {}
            }
        }

        if (def.props.containsKey("sprite")) npc.spritePath = def.props.get("sprite");
        if (def.props.containsKey("idleSprite")) npc.idleSpritePath = def.props.get("idleSprite");

        int idleAnimSpeed = intVal(def.props, "idleAnimSpeed", -1);
        if (idleAnimSpeed > 0) npc.idleAnimationInterval = idleAnimSpeed;

        for (Map.Entry<String, ActivityDef> entry : def.activities.entrySet()) {
            String actName = entry.getKey();
            ActivityDef act = entry.getValue();
            if (act.sprite == null) continue;
            try {
                Sprite[][] mapped = new Sprite[4][];
                int cellW, cellH;
                if (act.frameWidth > 0 && act.frameHeight > 0) {
                    // Explicit pixel size (e.g. "frameWidth": 48, "frameHeight": 48), simplest,
                    // least error-prone option: no aspect-ratio math, just the exact cell size.
                    cellW = act.frameWidth;
                    cellH = act.frameHeight;
                } else {
                    // Aspect-derived cell size, so non-square frames (e.g. a forging pose taller
                    // than wide) aren't squashed into a square cell before being scaled to
                    // tileSize x tileSize. -1 (unset) falls back to square (1.0).
                    float aspect = act.aspect > 0 ? act.aspect : 1.0f;
                    Sprite rawSheet = util.ResourceCache.loadImage(act.sprite + ".png");
                    int rows = act.framesPerRow.length;
                    cellH = rawSheet.getHeight() / Math.max(1, rows);
                    cellW = Math.max(1, Math.round(cellH * aspect));
                }
                Sprite[][] matrix = npc.loadSpriteMatrix(act.sprite, cellW, cellH);
                // Scale each frame to tileSize*spriteScale (matches the eventual on-screen draw
                // size, see drawW/drawH in Entity.draw/drawOccluder) instead of always a flat
                // tileSize, so a bigger spriteScale gets a sharper source crop instead of the same
                // small frame stretched further at draw time.
                int ts = Math.round(gp.tileSize * spriteScaleVal);
                // Trim/pad each row to the requested frame count (frames:[...] or frameCount).
                Sprite[][] scaled = new Sprite[matrix.length][];
                for (int r = 0; r < matrix.length; r++) {
                    int wanted = r < act.framesPerRow.length ? act.framesPerRow[r] : matrix[r].length;
                    scaled[r] = new Sprite[wanted];
                    for (int c = 0; c < wanted; c++) {
                        Sprite src = c < matrix[r].length ? matrix[r][c] : matrix[r][matrix[r].length - 1];
                        scaled[r][c] = util.UtilityTool.scaleImage(src, ts, ts);
                    }
                }
                // Map rows: 0=down, 1=left, 2=right, 3=up (standard walk sheet order)
                int[] dirMap = {Entity.DIR_DOWN, Entity.DIR_LEFT, Entity.DIR_RIGHT, Entity.DIR_UP};
                for (int r = 0; r < Math.min(scaled.length, dirMap.length); r++) {
                    mapped[dirMap[r]] = scaled[r];
                }
                // Fill missing directions from row 0 (single-row sprite sheets)
                if (mapped[Entity.DIR_DOWN] != null) {
                    if (mapped[Entity.DIR_UP]    == null) mapped[Entity.DIR_UP]    = mapped[Entity.DIR_DOWN];
                    if (mapped[Entity.DIR_LEFT]  == null) mapped[Entity.DIR_LEFT]  = mapped[Entity.DIR_DOWN];
                    if (mapped[Entity.DIR_RIGHT] == null) mapped[Entity.DIR_RIGHT] = mapped[Entity.DIR_DOWN];
                }
                if (npc.activityAnimations == null) npc.activityAnimations = new HashMap<>();
                npc.activityAnimations.put(actName, mapped);
                if (act.speed > 0) {
                    if (npc.activityAnimSpeeds == null) npc.activityAnimSpeeds = new HashMap<>();
                    npc.activityAnimSpeeds.put(actName, act.speed);
                }
            } catch (Exception e) {
                System.out.println("[NPCFactory] Failed to load activity '" + actName
                        + "' sprite for NPC '" + id + "': " + e.getMessage());
            }
        }

        // Load walk/idle sprites (after setting paths)
        npc.getImage();
    }

    /**
     * Multiplayer: build an NPC from a server npc_spawn packet.
     *
 * <p>The server hosts NPCs (SERVERS/multiplayer_server/npc.py), it owns npcs.json, the
     * activity-state machine and the shop. What it sends us is the presentation half only:
     * sprite sheets, frame counts, scale, light, portrait. So this deliberately does NOT read
     * the local npcs.json and does NOT populate dialogues, states or shopItems: those arrive
     * per-interaction, decided by the server against progress this process doesn't hold.
     *
     * <p>The packet is a flat JSON object, so it goes through the same parser the file does.
 * Must run on the render thread, sprite loading is GL work.
     *
     * @param spawnJson the raw npc_spawn message
     * @return the NPC, or null if the packet had nothing drawable in it
     */
    public static NPC_Generic createFromServer(GamePanel gp, String spawnJson) {
        NPCDef def = parseNPCDef(stripOuterBraces(spawnJson));

        int worldX = intVal(def.props, "x", 0);
        int worldY = intVal(def.props, "y", 0);
        // Server pixels are originalTileSize-based (32px); the client renders at gp.tileSize.
        int coordScale = gp.tileSize / gp.originalTileSize;
        worldX *= coordScale;
        worldY *= coordScale;

        NPC_Generic npc = new NPC_Generic(gp);
        npc.worldX = worldX;
        npc.worldY = worldY;
        npc.spawnCol = worldX / gp.tileSize;
        npc.spawnRow = worldY / gp.tileSize;

        String objId = def.props.get("objectId");
        npc.objectId = (objId != null && !objId.isBlank()) ? objId : def.props.get("npcId");

        applyPresentation(gp, npc, def);
        return npc;
    }

    /** Strip the outer {...} so a whole JSON object can be fed to parseNPCDef, which expects
     *  the body of one. */
    private static String stripOuterBraces(String json) {
        String t = json.trim();
        if (t.startsWith("{") && t.endsWith("}")) return t.substring(1, t.length() - 1);
        return t;
    }

    private static class NPCDef {
        Map<String, String> props = new HashMap<>();
        HashMap<String, ActivityDef> activities = new HashMap<>();
        LinkedHashMap<String, ArrayList<String>> dialogues = new LinkedHashMap<>();
        ArrayList<StateDef> states = new ArrayList<>();
        ArrayList<String> greetings = new ArrayList<>();
        ArrayList<NPC_Generic.Chat> chat = new ArrayList<>();
        Map<String, String[]> reactions = new HashMap<>();
        ShopDef shop = null;
    }

    private static class ShopDef {
        float sellMultiplier = 0.5f;
        String afterQuest;
        ArrayList<ui.ShopListing> items = new ArrayList<>();
        Map<String, Integer> buys = new HashMap<>();
    }

    private static class ActivityDef {
        String sprite;
        int[] framesPerRow = {6, 6, 6, 6};
        int speed = 0; // 0 = use default idle interval
        // -1 = unset: falls back to square (1.0). Set an "aspect" key on the activity itself to
        // give it non-square frames (e.g. a forging pose taller than wide).
        float aspect = -1f;
        // Simplest, least error-prone way to slice a sheet: say the frame size directly in pixels
        // (e.g. "frameWidth": 48, "frameHeight": 48) instead of deriving it from aspect ratio.
        // 0 = unset, falls back to the aspect-derived size.
        int frameWidth = 0;
        int frameHeight = 0;
    }

    private static class StateDef {
        String id;
        String animation;
        String dialogueName;  // named dialogue key (resolved at runtime via dialogueNameMap)
        int direction = -1;
        int posCol = -1, posRow = -1;
        int offsetCol = 0, offsetRow = 0;
        int dialogueSet = -1;
        boolean stationary = false;
        String requiredQuestComplete;
        String requiredQuestActive;
        int requiredFragments = -1;
        int requiredBoss = -1;
        int requiredStoryAct = -1;
        int requiredLevel = -1;
        String npcNotMet = null;
        boolean marksNpcMet = false;
        String requiredFragmentId, once;
    }

    private static void parseJsonArray(String json) {
        npcDefs.clear();
        json = json.trim();
        if (!json.startsWith("{")) return;

        // Top-level is an object: { "smith": {...}, "baker": {...} }
        // Strip outer braces
        json = json.substring(1, json.length() - 1).trim();

        // Find each top-level key-value pair
        int i = 0;
        while (i < json.length()) {
            int keyStart = json.indexOf('"', i);
            if (keyStart < 0) break;
            int keyEnd = json.indexOf('"', keyStart + 1);
            if (keyEnd < 0) break;
            String npcId = json.substring(keyStart + 1, keyEnd);

            int colon = json.indexOf(':', keyEnd);
            if (colon < 0) break;

            // Find the matching brace for the NPC object
            int braceStart = json.indexOf('{', colon);
            if (braceStart < 0) break;
            int braceEnd = findMatchingBrace(json, braceStart);
            if (braceEnd < 0) break;

            String npcJson = json.substring(braceStart + 1, braceEnd);
            NPCDef def = parseNPCDef(npcJson);
            def.props.put("id", npcId);
            npcDefs.put(npcId, def);

            i = braceEnd + 1;
        }
    }

    private static NPCDef parseNPCDef(String json) {
        NPCDef def = new NPCDef();

        // Extract "activities": { ... } block
        int actIdx = json.indexOf("\"activities\"");
        if (actIdx >= 0) {
            int actBrace = json.indexOf('{', actIdx);
            if (actBrace >= 0) {
                int actEnd = findMatchingBrace(json, actBrace);
                if (actEnd >= 0) {
                    parseActivities(json.substring(actBrace + 1, actEnd), def);
                    json = json.substring(0, actIdx) + json.substring(actEnd + 1);
                }
            }
        }

        // Extract "dialogues": { ... } block
        int dlgIdx = json.indexOf("\"dialogues\"");
        if (dlgIdx >= 0) {
            int dlgBrace = json.indexOf('{', dlgIdx);
            if (dlgBrace >= 0) {
                int dlgEnd = findMatchingBrace(json, dlgBrace);
                if (dlgEnd >= 0) {
                    parseDialogues(json.substring(dlgBrace + 1, dlgEnd), def);
                    json = json.substring(0, dlgIdx) + json.substring(dlgEnd + 1);
                }
            }
        }

        // Extract "states": [ ... ] array
        int stIdx = json.indexOf("\"states\"");
        if (stIdx >= 0) {
            int bracketStart = json.indexOf('[', stIdx);
            if (bracketStart >= 0) {
                int bracketEnd = findMatchingBracket(json, bracketStart);
                if (bracketEnd >= 0) {
                    parseStates(json.substring(bracketStart + 1, bracketEnd), def);
                    json = json.substring(0, stIdx) + json.substring(bracketEnd + 1);
                }
            }
        }

        // Extract "shop": { "sellMultiplier": 0.5, "items": [ {...}, ... ] } block
        int shopIdx = json.indexOf("\"shop\"");
        if (shopIdx >= 0) {
            int shopBrace = json.indexOf('{', shopIdx);
            if (shopBrace >= 0) {
                int shopEnd = findMatchingBrace(json, shopBrace);
                if (shopEnd >= 0) {
                    parseShop(json.substring(shopBrace + 1, shopEnd), def);
                    json = json.substring(0, shopIdx) + json.substring(shopEnd + 1);
                }
            }
        }

        // Extract "walkFramesPerRow"/"idleFramesPerRow": [n,n,n,n] arrays, flattened into a
        // comma-joined string in props (same idiom MonsterFactory uses for monsters.json's
        // "framesPerRow"), since the generic parseKeyValues below can't handle array values.
        json = extractIntArrayProp(json, "walkFramesPerRow", def.props);
        json = extractIntArrayProp(json, "idleFramesPerRow", def.props);

        json = MonsterFactory.flattenArea(json, "solidArea", def.props);
        json = MonsterFactory.flattenArea(json, "hurtArea", def.props);

        // "reactions": { "night": [ "...", "..." ], "hurt": [ ... ] }, what is said in passing at such times
        int reIdx = json.indexOf("\"reactions\""), reStart = reIdx < 0 ? -1 : json.indexOf('{', reIdx);
        int reEnd = reStart < 0 ? -1 : findMatchingBrace(json, reStart);
        if (reEnd > 0) {
            String all = json.substring(reStart + 1, reEnd);
            for (int at = all.indexOf('['); at >= 0; ) {
                int end = findMatchingBracket(all, at), from = all.lastIndexOf(']', at) + 1;
                if (end < 0) break;
                List<String> when = strings(all.substring(from, at)), lines = strings(all.substring(at, end));
                if (!when.isEmpty() && !lines.isEmpty()) def.reactions.put(when.get(0), lines.toArray(new String[0]));
                at = all.indexOf('[', end);
            }
            json = json.substring(0, reIdx) + json.substring(reEnd + 1);
        }

        // "chat": [ { "say": [ "...", "..." ], "after": "some_quest" }, ... ], small talk, see NPC_Generic.Chat
        int chIdx = json.indexOf("\"chat\""), chStart = chIdx < 0 ? -1 : json.indexOf('[', chIdx);
        int chEnd = chStart < 0 ? -1 : findMatchingBracket(json, chStart);
        if (chEnd > 0) {
            for (int at = json.indexOf('{', chStart); at >= 0 && at < chEnd; ) {
                int end = findMatchingBrace(json, at);
                if (end < 0) break;
                String one = json.substring(at + 1, end);
                int say = one.indexOf("\"say\""), open = say < 0 ? -1 : one.indexOf('[', say), close = open < 0 ? -1 : findMatchingBracket(one, open);
                if (close > 0) {
                    Map<String, String> when = new HashMap<>();
                    parseKeyValues(one.substring(0, say) + one.substring(close + 1), when);
                    def.chat.add(new NPC_Generic.Chat(def.chat.size(), strings(one.substring(open, close)).toArray(new String[0]), when));
                }
                at = json.indexOf('{', end);
            }
            json = json.substring(0, chIdx) + json.substring(chEnd + 1);
        }

        // "greetings": [ "...", "..." ], things said in passing
        int grIdx = json.indexOf("\"greetings\""), grStart = grIdx < 0 ? -1 : json.indexOf('[', grIdx);
        int grEnd = grStart < 0 ? -1 : findMatchingBracket(json, grStart);
        if (grEnd > 0) {
            def.greetings.addAll(strings(json.substring(grStart, grEnd)));
            json = json.substring(0, grIdx) + json.substring(grEnd + 1);
        }

        // Parse remaining flat keys
        parseKeyValues(json, def.props);

        return def;
    }

    private static void parseActivities(String json, NPCDef def) {
        // "forge": { "sprite": "...", "frames": [4,4,4,4], "speed": 10 }, ...
        int i = 0;
        while (i < json.length()) {
            int keyStart = json.indexOf('"', i);
            if (keyStart < 0) break;
            int keyEnd = json.indexOf('"', keyStart + 1);
            if (keyEnd < 0) break;
            String actName = json.substring(keyStart + 1, keyEnd);

            int braceStart = json.indexOf('{', keyEnd);
            if (braceStart < 0) break;
            int braceEnd = findMatchingBrace(json, braceStart);
            if (braceEnd < 0) break;

            String actJson = json.substring(braceStart + 1, braceEnd);
            ActivityDef act = new ActivityDef();

            int framesIdx = actJson.indexOf("\"frames\"");
            if (framesIdx >= 0) {
                int bStart = actJson.indexOf('[', framesIdx);
                int bEnd = actJson.indexOf(']', bStart);
                if (bStart >= 0 && bEnd >= 0) {
                    String framesStr = actJson.substring(bStart + 1, bEnd).replaceAll("\\s+", "");
                    String[] parts = framesStr.split(",");
                    act.framesPerRow = new int[parts.length];
                    for (int j = 0; j < parts.length; j++) {
                        try { act.framesPerRow[j] = Integer.parseInt(parts[j].trim()); }
                        catch (NumberFormatException e) { act.framesPerRow[j] = 6; }
                    }
                    actJson = actJson.substring(0, framesIdx) + actJson.substring(bEnd + 1);
                }
            }

            Map<String, String> actProps = new HashMap<>();
            parseKeyValues(actJson, actProps);
            act.sprite = actProps.get("sprite");
            if (actProps.containsKey("speed")) {
                try { act.speed = Integer.parseInt(actProps.get("speed")); }
                catch (NumberFormatException e) { /* keep default */ }
            }
            if (actProps.containsKey("aspect")) {
                try { act.aspect = Math.max(0.1f, Float.parseFloat(actProps.get("aspect"))); }
                catch (NumberFormatException e) { /* keep default */ }
            }
            // Simpler alternative to "frames": [n,n,n,n], one number, same frame count on every
            // direction row. Wins over "frames" if both are present (rare; last one wins by intent).
            if (actProps.containsKey("frameCount")) {
                try {
                    int n = Integer.parseInt(actProps.get("frameCount"));
                    act.framesPerRow = new int[] { n, n, n, n };
                } catch (NumberFormatException e) { /* keep default */ }
            }
            if (actProps.containsKey("frameWidth")) {
                try { act.frameWidth = Integer.parseInt(actProps.get("frameWidth")); }
                catch (NumberFormatException e) { /* keep default */ }
            }
            if (actProps.containsKey("frameHeight")) {
                try { act.frameHeight = Integer.parseInt(actProps.get("frameHeight")); }
                catch (NumberFormatException e) { /* keep default */ }
            }

            def.activities.put(actName, act);
            i = braceEnd + 1;
        }
    }

    private static void parseDialogues(String json, NPCDef def) {
        // "0": ["line1", "line2"], "1": ["line1"], ...
        int i = 0;
        while (i < json.length()) {
            int keyStart = json.indexOf('"', i);
            if (keyStart < 0) break;
            int keyEnd = json.indexOf('"', keyStart + 1);
            if (keyEnd < 0) break;
            String setKey = json.substring(keyStart + 1, keyEnd);

            int bracketStart = json.indexOf('[', keyEnd);
            if (bracketStart < 0) break;
            int bracketEnd = findMatchingBracket(json, bracketStart);
            if (bracketEnd < 0) break;

            String arrJson = json.substring(bracketStart + 1, bracketEnd);
            ArrayList<String> lines = new ArrayList<>();
            int j = 0;
            while (j < arrJson.length()) {
                int qStart = arrJson.indexOf('"', j);
                if (qStart < 0) break;
                int qEnd = findClosingQuote(arrJson, qStart);
                if (qEnd < 0) break;
                lines.add(arrJson.substring(qStart + 1, qEnd));
                j = qEnd + 1;
            }
            def.dialogues.put(setKey, lines);
            i = bracketEnd + 1;
        }
    }

    private static void parseShop(String json, NPCDef def) {
        // { "sellMultiplier": 0.5, "items": [ { "id": "iron_sword", "price": 75 }, ... ] }
        ShopDef shop = new ShopDef();

        int itemsIdx = json.indexOf("\"items\"");
        if (itemsIdx >= 0) {
            int bracketStart = json.indexOf('[', itemsIdx);
            if (bracketStart >= 0) {
                int bracketEnd = findMatchingBracket(json, bracketStart);
                if (bracketEnd >= 0) {
                    parseShopItems(json.substring(bracketStart + 1, bracketEnd), shop);
                    json = json.substring(0, itemsIdx) + json.substring(bracketEnd + 1);
                }
            }
        }

        Map<String, String> shopProps = new HashMap<>();
        parseKeyValues(json, shopProps);
        shop.sellMultiplier = floatVal(shopProps, "sellMultiplier", 0.5f);
        shop.afterQuest = shopProps.get("afterQuest");
        // "river_perch:3, golden_carp:25"
        for (String part : shopProps.getOrDefault("buys", "").split(",")) {
            String[] p = part.trim().split(":");
            if (p.length != 2) continue;
            try { shop.buys.put(p[0].trim(), Integer.parseInt(p[1].trim())); }
            catch (NumberFormatException e) { System.out.println("[NPCFactory] buys: cannot read '" + part + "'"); }
        }

        def.shop = shop;
    }

    private static void parseShopItems(String json, ShopDef shop) {
        // Array of listing objects: { "id": "iron_sword", "price": 75, "stock": 5 }, ...
        int i = 0;
        while (i < json.length()) {
            int braceStart = json.indexOf('{', i);
            if (braceStart < 0) break;
            int braceEnd = findMatchingBrace(json, braceStart);
            if (braceEnd < 0) break;

            Map<String, String> itemProps = new HashMap<>();
            parseKeyValues(json.substring(braceStart + 1, braceEnd), itemProps);
            String itemId = itemProps.get("id");
            if (itemId != null && !itemId.isBlank()) {
                int price = intVal(itemProps, "price", 0);
                // Omitted "stock" = 1 (single purchase), explicit opt-in for unlimited restock via
                // "stock": "infinite" (or the literal -1, which intVal parses fine on its own).
                String stockRaw = itemProps.get("stock");
                int stock = "infinite".equalsIgnoreCase(stockRaw) ? -1 : intVal(itemProps, "stock", 1);
                shop.items.add(new ui.ShopListing(itemId, price, stock).needing(itemProps.get("needs")));
            }
            i = braceEnd + 1;
        }
    }

    private static void parseStates(String json, NPCDef def) {
        // Array of state objects: { "id": "forging", ... }, { ... }
        int i = 0;
        while (i < json.length()) {
            int braceStart = json.indexOf('{', i);
            if (braceStart < 0) break;
            int braceEnd = findMatchingBrace(json, braceStart);
            if (braceEnd < 0) break;

            String stateJson = json.substring(braceStart + 1, braceEnd);
            StateDef sd = new StateDef();

            // Extract "offset" array: [col, row]
            int offIdx = stateJson.indexOf("\"offset\"");
            if (offIdx >= 0) {
                int bStart = stateJson.indexOf('[', offIdx);
                int bEnd = stateJson.indexOf(']', bStart);
                if (bStart >= 0 && bEnd >= 0) {
                    String[] parts = stateJson.substring(bStart + 1, bEnd).replaceAll("\\s+", "").split(",");
                    if (parts.length >= 2) {
                        try { sd.offsetCol = Integer.parseInt(parts[0]); } catch (NumberFormatException e) {}
                        try { sd.offsetRow = Integer.parseInt(parts[1]); } catch (NumberFormatException e) {}
                    }
                    stateJson = stateJson.substring(0, offIdx) + stateJson.substring(bEnd + 1);
                }
            }

            Map<String, String> stProps = new HashMap<>();
            parseKeyValues(stateJson, stProps);

            sd.id = stProps.get("id");
            sd.animation = stProps.get("animation");
            sd.dialogueName = stProps.get("dialogue");
            sd.direction = intVal(stProps, "direction", -1);
            sd.posCol = intVal(stProps, "posCol", -1);
            sd.posRow = intVal(stProps, "posRow", -1);
            sd.dialogueSet = intVal(stProps, "dialogueSet", -1);
            // If "dialogueSet" was a non-numeric string (e.g. "greeting"), treat it as a named dialogue key
            if (sd.dialogueName == null && sd.dialogueSet < 0) {
                String rawDs = stProps.get("dialogueSet");
                if (rawDs != null && !rawDs.isBlank()) {
                    try { Integer.parseInt(rawDs); } catch (NumberFormatException ignore) { sd.dialogueName = rawDs; }
                }
            }
            sd.stationary = boolVal(stProps, "stationary", false);
            sd.requiredQuestComplete = stProps.get("requiredQuestComplete");
            sd.requiredQuestActive = stProps.get("requiredQuestActive");
            sd.requiredFragments = intVal(stProps, "requiredFragments", -1);
            sd.requiredBoss = intVal(stProps, "requiredBoss", -1);
            sd.requiredStoryAct = intVal(stProps, "requiredStoryAct", -1);
            sd.requiredLevel = intVal(stProps, "requiredLevel", -1);
            sd.npcNotMet = stProps.get("npcNotMet");
            sd.marksNpcMet = boolVal(stProps, "marksNpcMet", false);
            sd.requiredFragmentId = stProps.get("requiredFragmentId");
            sd.once = stProps.get("once");

            def.states.add(sd);
            i = braceEnd + 1;
        }
    }

    /**
     * Extracts a top-level "key": [n,n,n,n] int-array property, storing it in map as a comma-joined
     * string (parsed later by intArrayVal), and returns json with that key/array removed so the
     * generic parseKeyValues pass afterward doesn't choke on the embedded commas.
     */
    private static String extractIntArrayProp(String json, String key, Map<String, String> map) {
        int idx = json.indexOf("\"" + key + "\"");
        if (idx < 0) return json;
        int bracketStart = json.indexOf('[', idx);
        if (bracketStart < 0) return json;
        int bracketEnd = json.indexOf(']', bracketStart);
        if (bracketEnd < 0) return json;
        String inner = json.substring(bracketStart + 1, bracketEnd).replaceAll("\\s+", "");
        map.put(key, inner);
        return json.substring(0, idx) + json.substring(bracketEnd + 1);
    }

    private static int[] intArrayVal(Map<String, String> m, String key, int[] def) {
        String v = m.get(key);
        if (v == null || v.isBlank()) return def;
        String[] parts = v.split(",");
        int[] arr = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { arr[i] = Integer.parseInt(parts[i].trim()); }
            catch (NumberFormatException e) { arr[i] = def.length > 0 ? def[0] : 6; }
        }
        return arr;
    }

    private static void parseKeyValues(String text, Map<String, String> map) {
        int i = 0;
        while (i < text.length()) {
            int keyStart = text.indexOf('"', i);
            if (keyStart < 0) break;
            int keyEnd = text.indexOf('"', keyStart + 1);
            if (keyEnd < 0) break;
            String key = text.substring(keyStart + 1, keyEnd);

            int colon = text.indexOf(':', keyEnd);
            if (colon < 0) break;

            int valStart = colon + 1;
            while (valStart < text.length() && text.charAt(valStart) == ' ') valStart++;

            String value;
            if (valStart < text.length() && text.charAt(valStart) == '"') {
                int valEnd = findClosingQuote(text, valStart);
                if (valEnd < 0) break;
                value = text.substring(valStart + 1, valEnd);
                i = valEnd + 1;
            } else {
                int valEnd = valStart;
                while (valEnd < text.length() && text.charAt(valEnd) != ',' && text.charAt(valEnd) != '}' && text.charAt(valEnd) != ']') {
                    valEnd++;
                }
                value = text.substring(valStart, valEnd).trim();
                i = valEnd;
            }

            map.put(key, value);
            i = Math.max(i, valStart + 1);
        }
    }

    private static int findMatchingBrace(String text, int openPos) {
        int depth = 0;
        for (int i = openPos; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') { i = findClosingQuote(text, i); if (i < 0) return -1; continue; }
            if (c == '{') depth++;
            else if (c == '}') { depth--; if (depth == 0) return i; }
        }
        return -1;
    }

    private static int findMatchingBracket(String text, int openPos) {
        int depth = 0;
        for (int i = openPos; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') { i = findClosingQuote(text, i); if (i < 0) return -1; continue; }
            if (c == '[') depth++;
            else if (c == ']') { depth--; if (depth == 0) return i; }
        }
        return -1;
    }

    private static List<String> strings(String json) {
        List<String> found = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        while (m.find()) found.add(m.group(1).replace("\\\"", "\"").replace("\\n", "\n"));
        return found;
    }

    /** Find the closing quote, handling escaped quotes with backslash. */
    private static int findClosingQuote(String text, int openPos) {
        for (int i = openPos + 1; i < text.length(); i++) {
            if (text.charAt(i) == '\\') { i++; continue; } // skip escaped char
            if (text.charAt(i) == '"') return i;
        }
        return -1;
    }

    private static int intVal(Map<String, String> m, String key, int def) {
        String v = m.get(key);
        if (v == null) return def;
        try { return Integer.parseInt(v); } catch (NumberFormatException e) { return def; }
    }

    private static boolean boolVal(Map<String, String> m, String key, boolean def) {
        String v = m.get(key);
        if (v == null) return def;
        return "true".equalsIgnoreCase(v);
    }

    private static float floatVal(Map<String, String> m, String key, float def) {
        String v = m.get(key);
        if (v == null) return def;
        try { return Float.parseFloat(v); } catch (NumberFormatException e) { return def; }
    }
}
