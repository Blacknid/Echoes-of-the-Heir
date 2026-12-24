package map;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import entity.Entity;
import main.GamePanel;
import main.QuestManager;
import object.OBJ_Chest;
import object.OBJ_Door;
import util.ResourceCache;

/**
 * Knows where things are and how to get there: which map has which people, items and enemies, and which
 * exits lead from one map to the next. It reads the maps themselves, so nothing has to be listed by hand.
 */
public class WorldGuide {

    /** A way out of the current map. x and y are its middle, in world pixels. */
    public record Exit(String map, int x, int y, gfx.geom.Rect box, String looks, boolean open, boolean door, int faces) { }

    /** Where a quest wants the player to go, on the current map. */
    public record Goal(int x, int y, String quest, String step) { }

    private static final class Place {
        String name, ambience, particles, weather, music;
        final Set<String> exits = new LinkedHashSet<>(), people = new HashSet<>(), items = new HashSet<>(), enemies = new HashSet<>(), signals = new HashSet<>();
        final Map<String, String> holes = new HashMap<>(); // the mark of a cracked wall or floor, and where it leads once that is broken
    }

    /** Where one gets to from that map, also through the walls that are broken by now. */
    private Set<String> waysOut(String map) {
        Place p = place(map);
        if (p.holes.isEmpty()) return p.exits;
        Set<String> all = new LinkedHashSet<>(p.exits);
        p.holes.forEach((mark, to) -> { if (gp.openedGates.contains(map + "#" + mark)) all.add(to); });
        return all;
    }

    private static final Place NOWHERE = new Place();

    private final GamePanel gp;
    private Map<String, Place> places;

    public WorldGuide(GamePanel gp) { this.gp = gp; }

    /** Maps may have been edited; read them again when next asked. */
    public void forget() { places = null; }

    /** The map's "mapName" property from Tiled, or its file name made readable: "tavern_interior" is the Tavern. */
    public String name(String map) {
        String given = place(map).name;
        if (given != null) return given;
        StringBuilder s = new StringBuilder();
        for (String word : map.replaceAll("_(rework|interior)$", "").split("_")) {
            if (word.isEmpty()) continue;
            if (s.length() > 0) s.append(' ');
            s.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return s.toString();
    }

    // ── Ways ─────────────────────────────────────────────────────────────────

    public List<Exit> exits() {
        List<Exit> out = new ArrayList<>(gp.eHandler.exits());
        for (Entity e : gp.obj) {
            if (e instanceof OBJ_Door d && d.portal && d.location != null && !d.location.matches("\\d+,\\d+"))
                out.add(exitOf(d));
        }
        return out;
    }

    public Exit exitOf(OBJ_Door d) {
        gfx.geom.Rect box = new gfx.geom.Rect(d.worldX + d.solidArea.x, d.worldY + d.solidArea.y, d.solidArea.width, d.solidArea.height);
        return new Exit(d.location, box.x + box.width / 2, box.y + box.height / 2, box, d.looks, !d.requiresKey || gp.player.hasKey > 0, true, d.spawnDirection);
    }

    /** The map properties of the same names, or null. */
    public String ambience(String map) { return place(map).ambience; }
    public String particles(String map) { return place(map).particles; }
    public boolean isIndoors(String map) { return "INDOORS".equalsIgnoreCase(place(map).weather); }
    /** The number of its song, or -1 if the one before goes on. */
    public int song(String map) { return MapObjectLoader.song(place(map).music); }

    /** The exit to take to reach a map the shortest way, or null if there is none. */
    public Exit wayTo(String map) { return wayToNearest(map::equalsIgnoreCase); }

    /** The exit that leads to the closest map that fits, not counting this one. */
    private Exit wayToNearest(Predicate<String> fits) {
        List<Exit> exits = exits();
        exits.sort((a, b) -> Long.compare(distance(a), distance(b))); // of two exits to the same map, take the nearer
        Map<String, Exit> first = new HashMap<>(); // map -> the exit of this map its route starts with
        ArrayDeque<String> todo = new ArrayDeque<>();
        first.put(gp.mapManager.currentMapId, null);
        for (Exit e : exits) {
            if (first.containsKey(e.map)) continue;
            first.put(e.map, e);
            todo.add(e.map);
        }
        while (!todo.isEmpty()) {
            String map = todo.poll();
            if (fits.test(map)) return first.get(map);
            for (String next : waysOut(map)) {
                if (first.containsKey(next)) continue;
                first.put(next, first.get(map));
                todo.add(next);
            }
        }
        return null;
    }

    /** Is one of these monsters on a map the player can get to, or on this one if it is named? */
    public boolean hasEnemy(String[] ids, String map) {
        if (ids == null) return anyPlace(map, p -> !p.enemies.isEmpty());
        return anyPlace(map, p -> { for (String id : ids) if (p.enemies.contains(plain(id))) return true; return false; });
    }

    /** Is there something that raises this mark ("map#word")? */
    public boolean hasSignal(String mark) {
        int at = mark.indexOf('#');
        return at < 0 || anyPlace(mark.substring(0, at), p -> p.signals.contains(mark.substring(at + 1)));
    }

    private boolean anyPlace(String map, Predicate<Place> fits) {
        if (map != null && !map.isBlank()) {
            place(map);
            for (Map.Entry<String, Place> e : places.entrySet()) if (e.getKey().equalsIgnoreCase(map)) return fits.test(e.getValue());
            return false;
        }
        Set<String> seen = new HashSet<>();
        ArrayDeque<String> todo = new ArrayDeque<>();
        todo.add(gp.mapManager.currentMapId);
        while (!todo.isEmpty()) {
            String id = todo.poll();
            if (!seen.add(id)) continue;
            if (fits.test(place(id))) return true;
            todo.addAll(waysOut(id));
        }
        return false;
    }

    private long distance(Exit e) {
        long dx = e.x - gp.player.worldX, dy = e.y - gp.player.worldY;
        return dx * dx + dy * dy;
    }

    // ── Quests ───────────────────────────────────────────────────────────────

    public List<Goal> goals() {
        List<Goal> out = new ArrayList<>();
        for (QuestManager.ActiveStep a : gp.questManager.activeSteps()) {
            QuestManager.QuestStep s = a.step();
            switch (s.action) {
                case "talk" -> person(out, a);
                case "deliver" -> { if (has(s) || !item(out, a)) person(out, a); }
                case "go" -> { if (s.map != null) exit(out, a, s.map::equalsIgnoreCase); }
                case "mark" -> mark(out, a);
                case "kill", "defeat" -> enemy(out, a);
                default -> { } // only the quest's own text knows where
            }
        }
        return out;
    }

    private boolean has(QuestManager.QuestStep s) {
        if (s.item == null) return true;
        int i = gp.player.searchItemInInventory(s.item);
        return i != 999 && Math.max(1, gp.player.inventory.get(i).amount) >= s.count;
    }

    private void person(List<Goal> out, QuestManager.ActiveStep a) {
        String id = a.step().npc;
        if (id == null) return;
        for (Entity e : gp.npc) if (e != null && e.worldX > -9000 && id.equals(e.objectId)) { add(out, a, e); return; } // not who is away
        exit(out, a, map -> place(map).people.contains(id));
    }

    /** Where the thing to bring can be found; false if no map within reach has any. */
    private boolean item(List<Goal> out, QuestManager.ActiveStep a) {
        String id = a.step().item;
        int before = out.size();
        for (Entity e : gp.obj) {
            if (e == null) continue;
            Entity what = e instanceof OBJ_Chest ? (e.opened ? null : e.loot) : e;
            if (what != null && (id.equalsIgnoreCase(what.itemId) || id.equalsIgnoreCase(what.name))) add(out, a, e);
        }
        List<String> from = data.MonsterFactory.droppers(id);
        for (Entity e : gp.monster) if (e != null && e.alive && from.contains(e.monsterId)) add(out, a, e);
        if (out.size() == before) exit(out, a, map -> place(map).items.contains(plain(id)));
        if (out.size() == before) exit(out, a, map -> from.stream().anyMatch(m -> place(map).enemies.contains(plain(m))));
        return out.size() > before;
    }

    private void enemy(List<Goal> out, QuestManager.ActiveStep a) {
        if (a.step().enemy == null) return;
        if ("kill".equals(a.step().action)) {
            QuestManager.QuestStep s = a.step();
            boolean here = s.map == null || s.map.equalsIgnoreCase(gp.mapManager.currentMapId);
            int had = out.size();
            if (here) for (Entity e : gp.monster) if (e != null && e.alive && s.wants(e.monsterId)) add(out, a, e);
            if (out.size() == had && !(here && s.map != null)) exit(out, a, map -> {
                if (s.map != null) return s.map.equalsIgnoreCase(map);
                for (String id : s.enemy.split("\\|")) if (place(map).enemies.contains(plain(id))) return true;
                return false;
            });
            return;
        }
        String id = plain(a.step().enemy);
        int before = out.size();
        for (Entity e : gp.monster) if (e != null && e.alive && e.name != null && plain(e.name).contains(id)) add(out, a, e);
        if (out.size() == before) exit(out, a, map -> place(map).enemies.contains(id));
    }

    /** A stone to read is shown; how a riddle is solved is not. */
    private void mark(List<Goal> out, QuestManager.ActiveStep a) {
        String mark = a.step().mark;
        int at = mark == null ? -1 : mark.indexOf('#');
        if (at < 0) return;
        if (!mark.substring(0, at).equalsIgnoreCase(gp.mapManager.currentMapId)) { exit(out, a, mark.substring(0, at)::equalsIgnoreCase); return; }
        for (Entity e : gp.obj) if (e instanceof object.OBJ_Note n && mark.substring(at + 1).equals(n.signal)) add(out, a, e);
    }

    private void exit(List<Goal> out, QuestManager.ActiveStep a, Predicate<String> map) {
        Exit e = wayToNearest(map);
        if (e != null) out.add(new Goal(e.x, e.y, a.quest(), a.step().describe(gp)));
    }

    private void add(List<Goal> out, QuestManager.ActiveStep a, Entity e) {
        out.add(new Goal(e.worldX + gp.tileSize / 2, e.worldY + gp.tileSize / 2, a.quest(), a.step().describe(gp)));
    }

    // ── Reading the maps ─────────────────────────────────────────────────────

    /** The same thing is written as "withered_tree", "BOSS_WitheredTree" or "Withered Tree" in different files. */
    private static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceFirst("^(boss|mon)_", "").replaceAll("[^a-z0-9]", "");
    }

    private Place place(String map) {
        if (places == null) {
            places = new HashMap<>();
            gp.mapManager.mapRegistry.forEach((id, path) -> {
                try {
                    Document doc = ResourceCache.loadXml(path);
                    if (doc != null) places.put(id, read(doc));
                } catch (Exception e) {
                    System.out.println("WorldGuide: cannot read " + path + " (" + e.getMessage() + ")");
                }
            });
        }
        return places.getOrDefault(map, NOWHERE);
    }

    private static Place read(Document doc) {
        Place p = new Place();
        Element top = doc.getDocumentElement();
        p.name = property(top, "mapName");
        p.ambience = property(top, "ambience");
        p.particles = property(top, "particles");
        p.weather = property(top, "weather");
        p.music = property(top, "music");
        NodeList objects = doc.getElementsByTagName("object");
        for (int i = 0; i < objects.getLength(); i++) {
            Element o = (Element) objects.item(i);
            String type = o.getAttribute("class").isEmpty() ? o.getAttribute("type") : o.getAttribute("class");
            put(p.signals, property(o, "signal"));
            put(p.signals, property(o, "raises"));
            if ("Mark".equals(type)) put(p.signals, property(o, "mark"));
            switch (type) {
                case "Door" -> put(p.exits, property(o, "destination"));
                case "MapTransition", "MemoryGate", "LevelGate" -> put(p.exits, property(o, "targetMap"));
                case "IT_CrackedWall" -> {
                    String to = "away".equals(property(o, "behind")) ? property(o, "targetMap") : null;
                    if (to != null) p.holes.put(tile.IT_CrackedWall.markAt(cell(top, o, "x", "tilewidth"), cell(top, o, "y", "tileheight")), to);
                }
                case "IT_Waterfall" -> {
                    String to = "away".equals(property(o, "behind")) ? property(o, "targetMap") : null, stops = property(o, "after");
                    if (to != null) if (stops == null || stops.isBlank() || "dry".equals(property(o, "first"))) put(p.exits, to); else p.holes.put(stops, to);
                }
                case "IT_CrackedFloor" -> {
                    String to = "away".equals(property(o, "below")) && !"feet".equals(property(o, "gives")) ? property(o, "targetMap") : null;
                    if (to != null) p.holes.put(tile.IT_CrackedFloor.markAt(cell(top, o, "x", "tilewidth"), cell(top, o, "y", "tileheight")), to);
                }
                case "Chest" -> { putPlain(p.items, property(o, "lootId")); putPlain(p.items, property(o, "loot")); }
                case "SpawnZone" -> { if (property(o, "raises") == null) putPlain(p.enemies, property(o, "monster")); // else they come only once
                     putPlain(p.items, property(o, "lootItem")); }
                default -> {
                    put(p.people, property(o, "npcId"));
                    putPlain(p.items, property(o, "itemId"));
                    if (((Element) o.getParentNode()).getAttribute("name").equals("Monsters")) putPlain(p.enemies, "MonsterArea".equals(type) ? property(o, "monster") : MapObjectLoader.monsterId(type));
                }
            }
        }
        return p;
    }

    private static int cell(Element map, Element o, String at, String size) {
        try {
            return Math.round(Float.parseFloat(o.getAttribute(at)) / Float.parseFloat(map.getAttribute(size)));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void put(Set<String> set, String value) { if (value != null) set.add(value); }
    private static void putPlain(Set<String> set, String value) { if (value != null) set.add(plain(value)); }

    private static String property(Element of, String name) {
        for (Node n = of.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element props) || !"properties".equals(props.getTagName())) continue;
            NodeList list = props.getElementsByTagName("property");
            for (int i = 0; i < list.getLength(); i++) {
                Element e = (Element) list.item(i);
                if (name.equals(e.getAttribute("name"))) return e.getAttribute("value").isBlank() ? null : e.getAttribute("value").trim();
            }
        }
        return null;
    }
}
