package editor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    /** What the Secrets tool places. A chest that waits for a signal is a type of its own here. */
    static final Set<String> SECRETS = Set.of("IT_Gate", "IT_InkWall", "IT_Lever", "IT_Plate", "IT_Statue", "IT_Target", "IT_Bridge",
        "IT_CrackedWall", "IT_FightArea", "IT_PaintingPiece", "HiddenChest", "Note", "SwordStone");
    /** Those that each place has its own picture of, see tile.SecretArt. */
    private static final Set<String> STYLED = Set.of("IT_Plate", "IT_Statue", "IT_Bridge", "IT_CrackedWall", "Note", "SwordStone");
    private static final List<String> NUMBERS = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9");

    private static final List<String> BOSSES = List.of("withered_tree", "phantom");
    private static final String[] FACING = { "down", "left", "right", "up" }; // in the order of Entity.DIR_*
    private static final String NOTHING = "Nothing", CHOOSE = "Choose", START = "Map start";

    private final GamePanel gp;
    private final Map<String, List<String>> spots = new HashMap<>(); // map id -> its named arrival spots

    Set<String> signals = Set.of(); // those in use on this map
    Runnable writeText = () -> { }; // asks for the words of the chosen note

    Things(GamePanel gp) { this.gp = gp; }

    /** Other maps may have changed since they were last read. */
    void forget() { spots.clear(); }

    // ── Recognising ──────────────────────────────────────────────────────────

    /** Null for anything the editor leaves alone: bosses, triggers, spikes and whatever it does not know. */
    static Kind kindOf(String group, Element el) {
        String type = el.getAttribute("class").isEmpty() ? el.getAttribute("type") : el.getAttribute("class");
        switch (group) {
            case "InteractiveTiles" -> {
                if (SECRETS.contains(type)) return new Kind(type, "");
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
                if ("Chest".equals(type)) return new Kind(property(el, "after").isEmpty() ? type : "HiddenChest", "");
                return "Note".equals(type) || "Board".equals(type) || "SwordStone".equals(type) ? new Kind(type, "") : null;
            }
            case "Events" -> { return "MapTransition".equals(type) || "SpawnPoint".equals(type) ? new Kind(type, "") : null; }
            default -> { return null; }
        }
    }

    static String groupOf(String type) {
        return switch (type) {
            case "NPC_Generic" -> "NPCs";
            case "Monster" -> "Monsters";
            case "Chest", "HiddenChest", "Note", "Item", "Door", "Board", "SwordStone" -> "Objects";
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

    static String property(String block, String name) {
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
        out.add(new EditorPanel.Item("Wish board", "Board", null, "", false));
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

    static List<EditorPanel.Item> secrets() {
        String[][] all = { {"Floor plate", "IT_Plate"}, {"Lever", "IT_Lever"}, {"Turning statue", "IT_Statue"}, {"Target", "IT_Target"}, {"Fight area", "IT_FightArea"},
            {"Gate", "IT_Gate"}, {"Ink wall", "IT_InkWall"}, {"Hidden chest", "HiddenChest"}, {"Bridge", "IT_Bridge"},
            {"Cracked wall", "IT_CrackedWall"}, {"Painting piece", "IT_PaintingPiece"}, {"Note", "Note"},
            {"Sword in a stone", "SwordStone"} };
        List<EditorPanel.Item> out = new ArrayList<>();
        for (String[] a : all) out.add(new EditorPanel.Item(a[0], a[1], null, "", false));
        return out;
    }

    // ── Signals ──────────────────────────────────────────────────────────────

    /** The property with the signal of such a thing, or null if it has none. */
    static String signalKey(String type) {
        return switch (type) {
            case "IT_Lever" -> "puzzle";
            case "IT_Plate", "IT_Statue", "IT_Target", "IT_FightArea", "IT_CrackedWall" -> "signal";
            case "IT_Gate", "IT_InkWall", "IT_Bridge", "HiddenChest" -> "after";
            default -> null;
        };
    }

    static boolean sendsSignal(String type) { return signalKey(type) != null && !"after".equals(signalKey(type)); }

    /** "" if it has none. */
    static String signalOf(String type, String block) {
        String key = signalKey(type);
        return key == null ? "" : property(block, key);
    }

    static int orderOf(String block) { return number(block, "order", 0); }

    static int pieceOf(String block) { return number(block, "piece", 1); }

    static String textOf(String block) { return property(block, "text"); }

    private Setting signalRow(String type, String block, Consumer<String> change) {
        String now = signalOf(type, block);
        List<String> all = new ArrayList<>(NUMBERS);
        for (String s : signals) if (!all.contains(s)) all.add(s);
        for (String s : main.QuestManager.signalsFor(gp.mapManager.currentMapId)) if (!all.contains(s)) all.add(s);
        if ("IT_CrackedWall".equals(type) || "IT_Bridge".equals(type)) all.add(0, ""); // the others are nothing without one
        return new Setting("Signal", now.isEmpty() ? "none" : now, d -> {
            String v = next(all, now, d);
            change.accept(TmxPatcher.withProperty(block, signalKey(type), null, v.isEmpty() ? null : v));
        });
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
            case "HiddenChest" -> "Chest";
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

    private static final List<String> LOOKS = List.of("", "road", "house", "cave", "stairs"); // see map.Passage.Look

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
        if (signalKey(type) != null) out.add(signalRow(type, block, change));
        switch (type) {
            case "IT_Lever" -> {
                int order = orderOf(block);
                if (!signalOf(type, block).isEmpty()) out.add(new Setting("Pulled", order == 0 ? "any order" : "as number " + order,
                    d -> change.accept(TmxPatcher.withProperty(block, "order", "int", "" + Math.floorMod(order + d, 10)))));
            }
            case "IT_Gate" -> {
                boolean open = "true".equals(property(block, "startsOpen"));
                out.add(new Setting("First", open ? "open" : "shut", d -> {
                    change.accept(TmxPatcher.withProperty(block, "startsOpen", "bool", open ? null : "true"));
                    say.accept(open ? "It opens with its signal" : "It shuts while a fight with its signal goes on");
                }));
            }
            case "IT_Plate" -> {
                boolean heavy = "true".equals(property(block, "heavy"));
                out.add(new Setting("Needs", heavy ? "a big crate" : "any weight", d -> change.accept(TmxPatcher.withProperty(block, "heavy", "bool", heavy ? null : "true"))));
            }
            case "IT_Target" -> {
                boolean straw = "straw".equals(property(block, "look")), exact = "true".equals(property(block, "exact"));
                out.add(new Setting("Looks", straw ? "straw man" : "round", d -> change.accept(TmxPatcher.withProperty(block, "look", null, straw ? null : "straw"))));
                if (!straw) out.add(new Setting("Needs", exact ? "the red ring" : "any hit", d -> change.accept(TmxPatcher.withProperty(block, "exact", "bool", exact ? null : "true"))));
            }
            case "IT_Statue" -> {
                out.add(facing("Looks", "faces", "down", block, change));
                out.add(facing("Must", "goal", "left", block, change));
            }
            case "IT_Bridge" -> {
                boolean across = wider(block) >= 0;
                List<String> ends = List.of("", across ? "left" : "top", across ? "right" : "bottom"), kinds = List.of("", "rolled", "wall");
                String from = ends.contains(property(block, "from")) ? property(block, "from") : "", end = property(block, "end");
                out.add(new Setting("Start", from.isEmpty() ? "lower hill" : from, d -> {
                    String v = next(ends, from, d);
                    change.accept(TmxPatcher.withProperty(block, "from", null, v.isEmpty() ? null : v));
                    say.accept("It is as high as the hill where it starts");
                }));
                out.add(new Setting("End", end.isEmpty() ? "ladder" : end.equals("rolled") ? "rolled up" : end, d -> {
                    String v = next(kinds, end, d);
                    change.accept(TmxPatcher.withProperty(block, "end", null, v.isEmpty() ? null : v));
                    say.accept(v.isEmpty() ? "A ladder leads to the other hill" : v.equals("rolled") ? "Kicked down from the higher side" : "Nobody gets up there");
                }));
            }
            case "IT_GrassPatch", "IT_Grass" -> {
                if (!(live instanceof tile.IT_GrassPatch)) break;            // leaves and lily pads cannot be cut
                List<String> rules = List.of("", "grows", "protected", "gone"), names = List.of("as the map", "grows back", "protected", "cut for good");
                int at = Math.max(0, rules.indexOf(property(block, "whenHit")));
                out.add(new Setting("Blows", names.get(at), d -> {
                    String v = rules.get(Math.floorMod(at + d, rules.size()));
                    change.accept(TmxPatcher.withProperty(block, "whenHit", null, v.isEmpty() ? null : v));
                }));
            }
            case "IT_CrackedWall" -> {
                boolean rock = "rock".equals(property(block, "look"));
                out.add(new Setting("Look", rock ? "rock" : "as beside it", d -> change.accept(TmxPatcher.withProperty(block, "look", null, rock ? null : "rock"))));
            }
            case "SwordStone" -> {
                int needs = number(block, "needs", 12);
                out.add(new Setting("Level", "" + needs, d -> change.accept(TmxPatcher.withProperty(block, "needs", "int", "" + Math.max(1, Math.min(50, needs + d))))));
                List<String> swords = new ArrayList<>();
                for (String id : ItemFactory.getRegisteredIds()) {
                    entity.Entity e = ItemFactory.create(gp, id);
                    if (e != null && e.type == entity.Entity.TYPE_SWORD) swords.add(id);
                }
                String sword = property(block, "sword").isEmpty() ? "heirs_oath" : property(block, "sword");
                out.add(new Setting("Sword", readable(sword), d -> change.accept(TmxPatcher.withProperty(block, "sword", null, next(swords, sword, d)))));
            }
            case "Note" -> {
                String look = property(block, "look").isEmpty() ? "paper" : property(block, "look"), text = textOf(block);
                out.add(new Setting("Look", look, d -> change.accept(TmxPatcher.withProperty(block, "look", null, next(object.OBJ_Note.LOOKS, look, d)))));
                out.add(new Setting("Text", text.isEmpty() ? "write it" : text, d -> writeText.run()));
                String sends = property(block, "signal");
                List<String> all = new ArrayList<>(List.of(""));
                all.addAll(main.QuestManager.signalsFor(gp.mapManager.currentMapId));
                for (String s : NUMBERS) if (!all.contains(s)) all.add(s);
                if (!all.contains(sends)) all.add(sends);
                out.add(new Setting("Read sends", sends.isEmpty() ? "nothing" : sends, d -> {
                    String v = next(all, sends, d);
                    change.accept(TmxPatcher.withProperty(block, "signal", null, v.isEmpty() ? null : v));
                }));
            }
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
            case "Chest", "HiddenChest" -> {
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
                boolean stays = "false".equals(property(block, "pickup"));
                out.add(new Setting("Take", stays ? "no" : "yes", d -> {
                    change.accept(TmxPatcher.withProperty(block, "pickup", "bool", stays ? null : "false"));
                    say.accept(stays ? "The player can take it" : "Only decoration: nobody can take it");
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
                String looks = property(block, "looksLike");
                out.add(new Setting("Looks like", looks.isEmpty() ? "as it fits" : looks, d -> {
                    String v = next(LOOKS, looks, d);
                    change.accept(TmxPatcher.withProperty(block, "looksLike", null, v.isEmpty() ? null : v));
                }));
                if (door) {
                    List<String> ways = new ArrayList<>(List.of(""));
                    ways.addAll(List.of(FACING));
                    String faces = property(block, "spawnDirection");
                    out.add(new Setting("Faces", faces.isEmpty() ? "as they walk" : faces, d -> {
                        String v = next(ways, faces, d);
                        change.accept(TmxPatcher.withProperty(block, "spawnDirection", null, v.isEmpty() ? null : v));
                    }));
                    boolean locked = "true".equals(property(block, "isLocked"));
                    out.add(new Setting("Locked", locked ? "yes" : "no", d -> change.accept(TmxPatcher.withProperty(block, "isLocked", "bool", locked ? null : "true"))));
                }
            }
            default -> { }
        }
        if (STYLED.contains(type)) {
            List<String> all = new ArrayList<>(List.of(""));
            all.addAll(tile.SecretArt.PLACES);
            String now = property(block, "style");
            out.add(new Setting("Style", now.isEmpty() ? "by map" : now, d -> {
                String v = next(all, now, d);
                change.accept(TmxPatcher.withProperty(block, "style", null, v.isEmpty() ? null : v));
            }));
        }
        return out;
    }

    private static Setting facing(String label, String key, String usual, String block, Consumer<String> change) {
        int dir = List.of(FACING).indexOf(property(block, key).isEmpty() ? usual : property(block, key));
        int[] turns = { 1, 3, 0, 2 }, back = { 2, 0, 3, 1 }; // a quarter, as the game turns them
        return new Setting(label, FACING[Math.max(0, dir)], d -> change.accept(TmxPatcher.withProperty(block, key, null, FACING[(d > 0 ? turns : back)[Math.max(0, dir)]])));
    }

    /** How much wider than high a box is. */
    private static double wider(String block) {
        try {
            Element e = TmxPatcher.parse(block);
            return Double.parseDouble(e.getAttribute("width")) - Double.parseDouble(e.getAttribute("height"));
        } catch (IOException | NumberFormatException e) {
            return 0;
        }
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
