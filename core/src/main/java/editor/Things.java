package editor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import data.ItemFactory;
import data.MonsterFactory;
import data.NPCFactory;
import entity.Entity;
import editor.MapEditor.Setting;
import main.GamePanel;
import map.MapObjectLoader;
import util.ResourceCache;

/**
 * What the map editor knows about the things in a map file: which it may touch, how a new one is written
 * down, and which of their properties can be changed in the menu.
 */
final class Things {

    /** Object layers the editor reads and writes, by the name the map loader uses for them. */
    static final List<String> GROUPS = List.of("InteractiveTiles", "NPCs", "Monsters", "Objects", "Events");

    /** What an object is to the editor. {@code value} tells two of a type apart: the look, the person, the item. */
    record Kind(String type, String value) {}

    /** Carried as their own object type instead of by an item id. */
    private static final List<String> PLAIN_ITEMS = List.of("Key", "Potion", "Coins");
    private static final List<String> BOSSES = List.of("withered_tree", "phantom");
    private static final String[] FACING = { "down", "left", "right", "up" }; // in the order of Entity.DIR_*
    private static final String NOTHING = "Nothing", CHOOSE = "Choose", START = "Map start";

    private final GamePanel gp;
    private final Map<String, List<String>> spots = new HashMap<>(); // map id -> its named arrival spots

    Things(GamePanel gp) { this.gp = gp; }

    /** Other maps may have changed since they were last read. */
    void forget() { spots.clear(); }

    // ── Recognising ──────────────────────────────────────────────────────────

    /** Null for anything the editor leaves alone: bosses, triggers, gates and whatever it does not know. */
    static Kind kindOf(String group, Element el) {
        String type = el.getAttribute("class").isEmpty() ? el.getAttribute("type") : el.getAttribute("class");
        switch (group) {
            case "InteractiveTiles" -> {
                if (!MapEditor.PLANTS_AND_PROPS.contains(type)) return null;
                String value = property(el, "Breakable".equals(type) ? "kind" : "variant");
                return new Kind(type, value.isEmpty() && !"IT_Grass".equals(type) ? "default" : value);
            }
            case "NPCs" -> { return "NPC_Generic".equals(type) ? new Kind(type, property(el, "npcId")) : null; }
            case "Monsters" -> {
                String id = MapObjectLoader.monsterId(type), boss = property(el, "bossId");
                boolean ordinary = MonsterFactory.isKnown(id) && !BOSSES.contains(id) && (boss.isEmpty() || boss.equals("0"));
                return ordinary ? new Kind("Monster", id) : null;
            }
            case "Objects" -> {
                String item = property(el, "itemId");
                if (!item.isEmpty()) return new Kind("Item", item);
                if (PLAIN_ITEMS.contains(type)) return new Kind("Item", type);
                if ("Door".equals(type)) return new Kind(type, "false".equals(property(el, "visible")) ? "hidden" : "visible");
                return "Chest".equals(type) ? new Kind(type, "") : null;
            }
            case "Events" -> { return "MapTransition".equals(type) || "SpawnPoint".equals(type) ? new Kind(type, "") : null; }
            default -> { return null; }
        }
    }

    static String groupOf(String type) {
        return switch (type) {
            case "NPC_Generic" -> "NPCs";
            case "Monster" -> "Monsters";
            case "Chest", "Item", "Door" -> "Objects";
            case "MapTransition", "SpawnPoint" -> "Events";
            default -> "InteractiveTiles";
        };
    }

    static String property(Element obj, String name) {
        NodeList props = obj.getElementsByTagName("property");
        for (int i = 0; i < props.getLength(); i++) {
            Element p = (Element) props.item(i);
            if (name.equals(p.getAttribute("name"))) return p.getAttribute("value");
        }
        return "";
    }

    private static String property(String block, String name) {
        try {
            return property(TmxPatcher.parse(block), name);
        } catch (IOException e) {
            return "";
        }
    }

    // ── What can be placed ───────────────────────────────────────────────────

    static List<EditorPanel.Item> people() {
        List<EditorPanel.Item> out = new ArrayList<>();
        for (String id : new TreeSet<>(NPCFactory.getRegisteredIds())) {
            out.add(new EditorPanel.Item(readable(id), "NPC_Generic", "npcId", id, false));
        }
        return out;
    }

    static List<EditorPanel.Item> monsters() {
        List<EditorPanel.Item> out = new ArrayList<>();
        for (String id : MonsterFactory.getRegisteredIds()) {
            if (!BOSSES.contains(id)) out.add(new EditorPanel.Item(readable(id), "Monster", null, id, false));
        }
        return out;
    }

    static List<EditorPanel.Item> chestAndItems() {
        List<EditorPanel.Item> out = new ArrayList<>();
        out.add(new EditorPanel.Item("Chest", "Chest", null, "", false));
        for (String id : items()) out.add(new EditorPanel.Item(readable(id), "Item", "itemId", id, false));
        return out;
    }

    static List<EditorPanel.Item> ways() {
        return List.of(
            new EditorPanel.Item("Walk through", "MapTransition", null, "", false),
            new EditorPanel.Item("Press to enter", "Door", null, "hidden", false),
            new EditorPanel.Item("Visible door", "Door", null, "visible", false),
            new EditorPanel.Item("Arrival spot", "SpawnPoint", null, "", false));
    }

    private static List<String> items() {
        List<String> out = new ArrayList<>(PLAIN_ITEMS);
        out.addAll(ItemFactory.getRegisteredIds());
        return out;
    }

    /** "mushroom_bundle" is written "Mushroom bundle". */
    static String readable(String id) {
        String s = id.replaceAll("_npc$", "").replace('_', ' ').trim();
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ── Writing a new one ────────────────────────────────────────────────────

    /**
     * The {@code <object>} element Tiled itself would write. Positions and sizes are in map pixels.
     *
     * @param w    0 for a point
     * @param free keep the exact position of a plant or tree instead of its tile's corner
     */
    static String block(EditorPanel.Item item, long x, long y, long w, long h, boolean free) {
        String type = switch (item.type()) {
            case "Monster" -> item.value();
            case "Item" -> PLAIN_ITEMS.contains(item.value()) ? item.value() : "Item";
            default -> item.type();
        };
        String size = w > 0 ? "\" width=\"" + w + "\" height=\"" + h : "";
        String b = "<object id=\"0\" name=\"" + TmxPatcher.escape(item.label()) + "\" type=\"" + type
            + "\" x=\"" + x + "\" y=\"" + y + size + (w > 0 ? "\"/>" : "\">\n   <point/>\n  </object>");
        if (item.prop() != null && !PLAIN_ITEMS.contains(item.value())) {
            b = TmxPatcher.withProperty(b, item.prop(), null, item.value());
        }
        if (free && !"Breakable".equals(item.type())) { // crates always use their exact position
            b = TmxPatcher.withProperty(b, "freePlace", "bool", "true");
        }
        switch (item.type()) {
            case "Door" -> {
                if ("hidden".equals(item.value())) b = TmxPatcher.withProperty(b, "visible", "bool", "false");
                b = leadTo(b, true, "", "");
            }
            case "MapTransition" -> b = leadTo(b, false, "", "");
            case "SpawnPoint" -> b = TmxPatcher.withProperty(b, "arrivalOnly", "bool", "true");
            default -> { }
        }
        return b;
    }

    // ── Ways between maps ────────────────────────────────────────────────────

    static boolean isWay(String type) { return "Door".equals(type) || "MapTransition".equals(type); }

    static String destination(String type, String block) { return property(block, "Door".equals(type) ? "destination" : "targetMap"); }

    static String spotName(String block) { return property(block, "id"); }

    private static String leadTo(String b, boolean door, String map, String spot) {
        b = TmxPatcher.withProperty(b, "spawnId", null, spot.isEmpty() ? null : spot);
        if (spot.isEmpty()) { // -1 is wherever that map starts you
            b = TmxPatcher.withProperty(b, door ? "destRow" : "targetRow", "int", "-1");
            b = TmxPatcher.withProperty(b, door ? "destCol" : "targetCol", "int", "-1");
        }
        return TmxPatcher.withProperty(b, door ? "destination" : "targetMap", null, map);
    }

    static String arriveAt(String type, String block, String spot) {
        return leadTo(block, "Door".equals(type), destination(type, block), spot);
    }

    File fileOf(String map) {
        String path = gp.mapManager.mapRegistry.get(map);
        return path == null ? null : new File(ResourceCache.getDevSourceDir(), path);
    }

    /** The named arrival spots of a map, as last saved. */
    List<String> spotsOf(String map) {
        return spots.computeIfAbsent(map, k -> {
            List<String> out = new ArrayList<>();
            File f = fileOf(map);
            if (f == null || !f.isFile()) return out;
            try {
                for (String b : TmxPatcher.objectsIn(TmxPatcher.read(f), inGroup("Events"))) {
                    Element el = TmxPatcher.parse(b);
                    Kind kind = kindOf("Events", el);
                    String id = property(el, "id");
                    if (kind != null && "SpawnPoint".equals(kind.type()) && !id.isEmpty() && !out.contains(id)) out.add(id);
                }
            } catch (IOException e) {
                System.out.println("[MapEditor] cannot read the arrival spots of " + map + ": " + e.getMessage());
            }
            return out;
        });
    }

    static java.util.function.Predicate<String> inGroup(String group) {
        return layer -> group.equals(MapObjectLoader.groupName(layer));
    }

    /** A map's name for people; its id where two maps share the name. */
    String mapLabel(String map) {
        String name = gp.worldGuide.name(map);
        for (String other : gp.mapManager.mapRegistry.keySet()) {
            if (!other.equals(map) && gp.worldGuide.name(other).equals(name)) return readable(map);
        }
        return name;
    }

    // ── Settings of a placed thing ───────────────────────────────────────────

    /** The rows for one thing; {@code change} gets its new {@code <object>} element, {@code say} a message. */
    List<Setting> settings(String type, String block, Entity live, Consumer<String> change, Consumer<String> say) {
        List<Setting> out = new ArrayList<>();
        switch (type) {
            case "NPC_Generic" -> {
                int dir = live == null ? 0 : live.idleDirection >= 0 ? live.idleDirection : live.direction;
                out.add(new Setting("Faces", FACING[Math.floorMod(dir, 4)], d -> {
                    int next = Math.floorMod(dir + d, 4);
                    String b = TmxPatcher.withProperty(block, "facing", null, FACING[next]);
                    if (live != null && live.idleDirection >= 0) b = TmxPatcher.withProperty(b, "idleDirection", "int", "" + next);
                    change.accept(b);
                }));
                boolean still = live != null && live.staticNPC;
                out.add(new Setting("Walks", still ? "no" : "yes", d -> {
                    if (still && property(block, "staticNPC").isEmpty()) say.accept("Their entry in npcs.json makes them stand still");
                    else change.accept(TmxPatcher.withProperty(block, "staticNPC", "bool", still ? null : "true"));
                }));
            }
            case "Monster" -> {
                int level = number(block, "level", 1), sees = number(block, "aggroRange", 0) / gp.tileSize;
                out.add(new Setting("Level", "" + level, d -> {
                    int v = Math.max(1, Math.min(50, level + d));
                    change.accept(TmxPatcher.withProperty(block, "level", "int", v == 1 ? null : "" + v));
                }));
                out.add(new Setting("Sees", sees == 0 ? "as usual" : sees + (sees == 1 ? " tile" : " tiles"), d -> {
                    int v = Math.max(0, Math.min(30, sees + d));
                    change.accept(TmxPatcher.withProperty(block, "aggroRange", "int", v == 0 ? null : "" + v * gp.tileSize));
                }));
            }
            case "Chest" -> {
                List<String> items = new ArrayList<>(List.of(""));
                items.addAll(items());
                String loot = property(block, "lootId"), needs = property(block, "requiredItem");
                String inside = loot.isEmpty() ? property(block, "loot") : loot;
                out.add(new Setting("Inside", inside.isEmpty() ? NOTHING : readable(inside), d -> {
                    String v = next(items, inside, d);
                    change.accept(TmxPatcher.withProperty(TmxPatcher.withProperty(block, "loot", null, null), "lootId", null, v.isEmpty() ? null : v));
                }));
                out.add(new Setting("Needs", needs.isEmpty() ? NOTHING : readable(needs), d -> {
                    String v = next(items, needs, d);
                    String b = TmxPatcher.withProperty(block, "requiredItem", null, v.isEmpty() ? null : v);
                    if (needs.isEmpty() || v.isEmpty()) b = TmxPatcher.withProperty(b, "consumeItem", "bool", v.isEmpty() ? null : "true");
                    change.accept(b);
                }));
                if (!needs.isEmpty()) {
                    boolean used = "true".equals(property(block, "consumeItem"));
                    out.add(new Setting("Uses it", used ? "yes" : "no",
                        d -> change.accept(TmxPatcher.withProperty(block, "consumeItem", "bool", used ? null : "true"))));
                }
            }
            case "Item" -> {
                int amount = number(block, "amount", 1);
                out.add(new Setting("Amount", "" + amount, d -> {
                    int v = Math.max(1, Math.min(99, amount + d));
                    change.accept(TmxPatcher.withProperty(block, "amount", "int", v == 1 ? null : "" + v));
                }));
            }
            case "Door", "MapTransition" -> {
                boolean door = "Door".equals(type);
                List<String> maps = new ArrayList<>(new TreeSet<>(gp.mapManager.mapRegistry.keySet()));
                String map = destination(type, block), spot = property(block, "spawnId");
                out.add(new Setting("To", map.isEmpty() ? CHOOSE : mapLabel(map), d -> change.accept(leadTo(block, door, next(maps, map, d), ""))));
                if (!map.isEmpty()) {
                    List<String> places = new ArrayList<>(List.of(""));
                    places.addAll(spotsOf(map));
                    out.add(new Setting("At", spot.isEmpty() ? START : readable(spot), d -> change.accept(leadTo(block, door, map, next(places, spot, d)))));
                }
                if (door) {
                    int dir = Math.max(0, List.of(FACING).indexOf(property(block, "spawnDirection")));
                    out.add(new Setting("Faces", FACING[dir], d -> change.accept(TmxPatcher.withProperty(block, "spawnDirection", null, FACING[Math.floorMod(dir + d, 4)]))));
                    boolean locked = "true".equals(property(block, "isLocked"));
                    out.add(new Setting("Locked", locked ? "yes" : "no", d -> change.accept(TmxPatcher.withProperty(block, "isLocked", "bool", locked ? null : "true"))));
                }
            }
            default -> { }
        }
        return out;
    }

    private static int number(String block, String name, int fallback) {
        try {
            return Integer.parseInt(property(block, name).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The entry d further on; from something that is not in the list, the first or last one. */
    private static String next(List<String> all, String now, int d) {
        int at = all.indexOf(now);
        if (at < 0) return d > 0 ? all.get(0) : all.get(all.size() - 1);
        return all.get(Math.floorMod(at + d, all.size()));
    }
}
