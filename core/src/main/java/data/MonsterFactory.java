package data;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import entity.BOSS_Phantom;
import entity.BOSS_WitheredTree;
import entity.Entity;
import main.GamePanel;

/**
 * Creates monster entities from JSON definitions in res/data/monsters.json.
 * Adding a new monster = add a JSON entry + spritesheet image, zero Java code.
 */
public class MonsterFactory {

    private static final ArrayList<Map<String, String>> monsterDefs = new ArrayList<>();
    private static boolean loaded = false;

    /** Load monster definitions from JSON resource. Call once at startup. */
    public static void loadDefinitions() {
        if (loaded) return;
        loaded = true;

        try (InputStream is = util.ResourceCache.openClasspathStream("/res/data/monsters.json")) {
            if (is == null) {
                System.out.println("[MonsterFactory] monsters.json not found, using hardcoded fallback");
                return;
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            parseJsonArray(sb.toString());
            System.out.println("[MonsterFactory] Loaded " + monsterDefs.size() + " monster definitions");
        } catch (Exception e) {
            System.out.println("[MonsterFactory] Error loading monsters.json: " + e.getMessage());
        }
    }

    /** Create a monster entity by its JSON id. Returns null if id not found. */
    public static Entity create(GamePanel gp, String id, int col, int row) {
        if (!loaded) loadDefinitions();

        // Mods first: a mod may add a new monster id or override a vanilla one. With no mods loaded
        // the registry is empty and this falls straight through to the bundled JSON below.
        if (mod.ModContentRegistry.hasMonster(id)) {
            return made(buildMonster(gp, mod.ModContentRegistry.monster(id), col, row), id, mod.ModContentRegistry.monster(id));
        }

        for (Map<String, String> def : monsterDefs) {
            if (id.equals(def.get("id"))) {
                return made(buildMonster(gp, def, col, row), id, def);
            }
        }
        return null;
    }

    private static Entity made(Entity m, String id, Map<String, String> def) {
        m.monsterId = id;
        m.questOnly = boolVal(def, "questOnly", false);
        m.drop = def.get("drop");
        m.dropChance = floatVal(def, "dropChance", 1f);
        return m;
    }

    private static Map<String, String> def(String id) {
        if (!loaded) loadDefinitions();
        if (mod.ModContentRegistry.hasMonster(id)) return mod.ModContentRegistry.monster(id);
        for (Map<String, String> def : monsterDefs) if (id.equals(def.get("id"))) return def;
        return Map.of();
    }

    /** Only there while a quest is after it. */
    public static boolean isQuestOnly(String id) { return boolVal(def(id), "questOnly", false); }
    /** It never touches the ground. */
    public static boolean flies(String id) { return intVal(def(id), "hover", 0) > 0; }
    public static boolean isBoss(String id) { return boolVal(def(id), "isBoss", false); }

    /** The monsters that may leave this behind. */
    public static java.util.List<String> droppers(String itemId) {
        java.util.List<String> out = new ArrayList<>();
        for (String id : getRegisteredIds()) if (itemId.equals(def(id).get("drop"))) out.add(id);
        return out;
    }

    /**
     * Read a single integer field of a monster definition without building an {@link Entity}.
     *
     * <p>The authoritative server uses this to know a monster's real {@code maxLife},
     * {@code defense} and {@code exp} reward straight from the shared JSON, so it can validate a
     * damage claim and award XP from the rulebook rather than trusting whatever number a client
     * sends. Building a full monster would need sprites (a GL path); this deliberately does not.
     *
     * @return the field value, or {@code fallback} if the monster id or field is unknown
     */
    public static int defStat(String id, String field, int fallback) {
        if (!loaded) loadDefinitions();
        if (mod.ModContentRegistry.hasMonster(id)) {
            return intVal(mod.ModContentRegistry.monster(id), field, fallback);
        }
        for (Map<String, String> def : monsterDefs) {
            if (id.equals(def.get("id"))) {
                return intVal(def, field, fallback);
            }
        }
        return fallback;
    }

    /** True once a monster with this id is defined in monsters.json or by a mod. */
    public static boolean isKnown(String id) {
        if (!loaded) loadDefinitions();
        if (mod.ModContentRegistry.hasMonster(id)) return true;
        for (Map<String, String> def : monsterDefs) {
            if (id.equals(def.get("id"))) return true;
        }
        return false;
    }

    /** Read the file again. If nothing usable is in it the old definitions stay, and this is false. */
    public static boolean reload() {
        ArrayList<Map<String, String>> old = new ArrayList<>(monsterDefs);
        loaded = false;
        loadDefinitions();
        if (!monsterDefs.isEmpty()) return true;
        monsterDefs.addAll(old);
        return false;
    }

    /** Get all registered monster definition IDs. */
    public static ArrayList<String> getRegisteredIds() {
        if (!loaded) loadDefinitions();
        ArrayList<String> ids = new ArrayList<>();
        for (Map<String, String> def : monsterDefs) {
            ids.add(def.get("id"));
        }
        return ids;
    }

    private static final gfx.Color DEFAULT_LIGHT = new gfx.Color(205, 185, 235);

    /** What it sounds like when hit (monsters.json: hitSound), and its light: every monster glows a little, so you see it coming in the dark (lightRadius, 0 = none; lightColor). */
    private static void applySoundAndLight(Entity m, Map<String, String> def, int defaultRadius) {
        m.hitSound = audio.SFX.material(def.get("hitSound"));
        m.lightRadius = intVal(def, "lightRadius", defaultRadius);
        m.lightSource = m.lightRadius > 0;
        m.lightRise = intVal(def, "lightRise", m.lightRise);
        m.lightColor = DEFAULT_LIGHT;
        String color = def.get("lightColor");
        if (color == null || color.isBlank()) return;
        try { m.lightColor = gfx.Color.decode(color.split(",")[0].trim()); }
        catch (NumberFormatException e) { System.out.println("MonsterFactory: bad lightColor '" + color + "'"); }
    }

    /** What can be set for a boss without touching its class. */
    private static void readBoss(Entity boss, Map<String, String> def) {
        boss.maxLife = boss.life = intVal(def, "maxLife", boss.maxLife);
        boss.exp = intVal(def, "exp", boss.exp);
    }

    static final String STAND_IN = "/res/monster/Monster_walking-sheet"; // for one whose sheet cannot be used

    private static Entity buildMonster(GamePanel gp, Map<String, String> def, int col, int row) {
        // Boss types get their own dedicated class
        String aiBehavior = def.getOrDefault("aiBehavior", "melee_chase");
        if ("boss_tree".equals(aiBehavior)) {
            BOSS_WitheredTree boss = new BOSS_WitheredTree(gp);
            boss.worldX = col * gp.tileSize;
            boss.worldY = row * gp.tileSize;
            applySoundAndLight(boss, def, 4);
            boss.setBase(intVal(def, "attack", boss.attack), intVal(def, "defense", boss.defense));
            boss.setLights(def.get("lightColor"));
            readBoss(boss, def);
            return boss;
        }
        if ("boss_phantom".equals(aiBehavior)) {
            BOSS_Phantom boss = new BOSS_Phantom(gp);
            boss.worldX = col * gp.tileSize;
            boss.worldY = row * gp.tileSize;
            applySoundAndLight(boss, def, 3);
            boss.attack = intVal(def, "attack", boss.attack);
            boss.defense = intVal(def, "defense", boss.defense);
            readBoss(boss, def);
            return boss;
        }

        Entity m = new Entity(gp);
        m.type = Entity.TYPE_MONSTER;
        m.collision = true;
        m.worldX = col * gp.tileSize;
        m.worldY = row * gp.tileSize;

        m.name = def.getOrDefault("name", "Monster");
        m.maxLife = intVal(def, "maxLife", 6);
        m.life = m.maxLife;
        m.attack = intVal(def, "attack", 2);
        m.defense = intVal(def, "defense", 0);
        m.exp = intVal(def, "exp", 3);
        m.defaultSpeed = intVal(def, "speed", 1);
        m.speed = m.defaultSpeed;
        m.animSpeedMultiplier = floatVal(def, "animSpeedMultiplier", 1f);
        m.walkFrameCount = intVal(def, "walkFrameCount", 6);
        // Visual size multiplier, 1.0 = normal tile size. Sprite sheet frames are already scaled
        // down/up to fit one tile regardless of their native resolution (see loadSheetVariable), so
        // this is purely for making a monster bigger/smaller than the default, not a sheet-cropping fix.
        m.spriteScale = floatVal(def, "scale", 1f);
        m.aggroRange = intVal(def, "aggroRange", 6) * gp.tileSize;
        m.fleeDuration = intVal(def, "fleeDuration", 60);

        // Solid area, JSON values are authored at 64px tile; scale to current tile size
        int ts = gp.tileSize;
        m.solidArea.x      = intVal(def, "solidArea.x",      12) * ts / 64;
        m.solidArea.y      = intVal(def, "solidArea.y",       8) * ts / 64;
        m.solidArea.width  = intVal(def, "solidArea.width",  40) * ts / 64;
        m.solidArea.height = intVal(def, "solidArea.height", 48) * ts / 64;
        m.solidAreaDefaultX = m.solidArea.x;
        m.solidAreaDefaultY = m.solidArea.y;

        // Octagon hurtbox, inscribed in the solidArea, centered on it
        int hcx = m.solidArea.x + m.solidArea.width  / 2;
        int hcy = m.solidArea.y + m.solidArea.height / 2;
        int hr  = Math.min(m.solidArea.width, m.solidArea.height) / 2;
        if (!readHurtArea(m, def, ts)) m.setOctagonHurt(hcx, hcy, hr);

        // Sprites
        MonsterSheet look = MonsterSheet.of(def, col * 7 + row * 5, gp.tileSize);
        String sheet = def.getOrDefault("spriteSheet", look == null && def.containsKey("sheet") ? STAND_IN : null);
        if (look != null) {
            m.walkFrames = look.sides(MonsterSheet.Act.WALK);
            m.walkFrameCount = look.row(MonsterSheet.Act.WALK, Entity.DIR_DOWN).length;
            m.spriteScale *= look.scale;
        } else if (sheet != null) {
            String fprStr = def.getOrDefault("framesPerRow", "6,6,6,6");
            String[] parts = fprStr.split(",");
            int[] fpr = new int[parts.length];
            for (int i = 0; i < parts.length; i++) fpr[i] = Integer.parseInt(parts[i].trim());
            m.walkFrames = m.loadSheetVariable(sheet, fpr);
        }

        // Projectile for ranged monsters
        String projType = def.get("projectileType");
        if ("arrow".equals(projType)) {
            m.projectile = new object.OBJ_Arrow(gp);
        } else if (projType != null && projType.startsWith("/")) {
            m.projectile = new object.OBJ_Shot(gp, projType);
        }

        applySoundAndLight(m, def, 2);

        // New combat properties
        m.frontalArmor = boolVal(def, "frontalArmor", false);
        m.rootOnContactDuration = intVal(def, "rootDuration", 0);
        m.nuggetChance = floatVal(def, "nuggetChance", 0f);
        int phasingCycle = intVal(def, "phasingCycleDuration", 0);
        if (phasingCycle > 0) {
            m.phasing = true;
            m.phasingCycleDuration = phasingCycle;
        }

        // Attach AI behavior
        String monsterAI = def.getOrDefault("aiBehavior", "melee_chase");
        float fleeThreshold = floatVal(def, "fleeThreshold", 0.5f);
        int shootCooldown = intVal(def, "shootCooldown", 90);
        int preferredDist = intVal(def, "preferredDist", 5);
        int fleeDist = intVal(def, "fleeDist", 2);

        // Store AI config in a behavior wrapper that overrides setAction/damageReaction
        DataDrivenMonster monster = new DataDrivenMonster(gp, m, monsterAI, fleeThreshold, shootCooldown, preferredDist, fleeDist);
        monster.readPoses(def, look);
        monster.readStyle(def);
        monster.readLines(def.get("lines"));
        monster.calls = def.get("calls");
        monster.callsHowMany = intVal(def, "callsCount", 2);
        return monster;
    }

    /** Load a sheet with a row per side. "poseRows" names the rows from top to bottom, if not down, left, right, up. */
    static gfx.Sprite[][] loadPoses(Entity m, String sheet, int count, Map<String, String> def) {
        gfx.Sprite[][] rows = m.loadSheetVariable(sheet, new int[] { count, count, count, count });
        if (rows == null || rows.length < 4) return null;
        String[] names = def.getOrDefault("poseRows", "down,left,right,up").split(",");
        gfx.Sprite[][] sides = new gfx.Sprite[4][];
        for (int i = 0; i < 4 && i < names.length; i++) {
            switch (names[i].trim()) {
                case "down"  -> sides[Entity.DIR_DOWN] = rows[i];
                case "left"  -> sides[Entity.DIR_LEFT] = rows[i];
                case "right" -> sides[Entity.DIR_RIGHT] = rows[i];
                case "up"    -> sides[Entity.DIR_UP] = rows[i];
                default      -> System.out.println("MonsterFactory: unknown side '" + names[i] + "' in poseRows");
            }
        }
        return sides;
    }

    // --- Minimal JSON parsing (flat array of objects with nested solidArea) ---

    private static void parseJsonArray(String json) {
        monsterDefs.clear();
        json = json.trim();
        if (!json.startsWith("[") || !json.endsWith("]")) return;
        json = json.substring(1, json.length() - 1).trim();

        int depth = 0;
        int start = -1;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    parseObject(json.substring(start + 1, i));
                    start = -1;
                }
            }
        }
    }

    /** Takes "name": { "x": 1, ... } out of the text and puts it into the map as name.x and so on. */
    static String flattenArea(String obj, String name, Map<String, String> map) {
        int start = obj.indexOf('"' + name + '"'), open = start < 0 ? -1 : obj.indexOf('{', start), close = open < 0 ? -1 : obj.indexOf('}', open);
        if (close < 0) return obj;
        parseKeyValues(obj.substring(open + 1, close), name + ".", map);
        return obj.substring(0, start) + obj.substring(close + 1);
    }

    /** Where somebody can be hit, from "hurtArea" (for tiles of 64). False if it is not given. */
    static boolean readHurtArea(Entity e, Map<String, String> def, int ts) {
        if (!def.containsKey("hurtArea.width")) return false;
        e.setHurtBox(intVal(def, "hurtArea.x", 0) * ts / 64, intVal(def, "hurtArea.y", 0) * ts / 64,
            intVal(def, "hurtArea.width", 40) * ts / 64, intVal(def, "hurtArea.height", 48) * ts / 64);
        return true;
    }

    private static void parseObject(String obj) {
        Map<String, String> map = new HashMap<>();
        obj = flattenArea(obj, "solidArea", map);
        obj = flattenArea(obj, "hurtArea", map);
        // Handle framesPerRow array by joining as comma string
        int fpStart = obj.indexOf("\"framesPerRow\"");
        if (fpStart >= 0) {
            int bracketStart = obj.indexOf('[', fpStart);
            int bracketEnd = obj.indexOf(']', bracketStart);
            if (bracketStart >= 0 && bracketEnd >= 0) {
                String inner = obj.substring(bracketStart + 1, bracketEnd).replaceAll("\\s+", "");
                map.put("framesPerRow", inner);
                obj = obj.substring(0, fpStart) + obj.substring(bracketEnd + 1);
            }
        }
        parseKeyValues(obj, "", map);
        if (map.containsKey("id")) {
            monsterDefs.add(map);
        }
    }

    private static void parseKeyValues(String text, String prefix, Map<String, String> map) {
        // Simple key:"value" or key:number parser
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
                int valEnd = text.indexOf('"', valStart + 1);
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

            map.put(prefix + key, value);
            i = Math.max(i, valStart + 1);
        }
    }

    static int intVal(Map<String, String> m, String key, int def) {
        String v = m.get(key);
        if (v == null) return def;
        try { return Integer.parseInt(v); } catch (NumberFormatException e) { return def; }
    }

    static float floatVal(Map<String, String> m, String key, float def) {
        String v = m.get(key);
        if (v == null) return def;
        try { return Float.parseFloat(v); } catch (NumberFormatException e) { return def; }
    }

    static boolean boolVal(Map<String, String> m, String key, boolean def) {
        String v = m.get(key);
        if (v == null) return def;
        return "true".equalsIgnoreCase(v);
    }
}
