package editor;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.badlogic.gdx.utils.Disposable;
import main.GamePanel;

/**
 * The whole running game as it is now, kept in memory, to be put back later: every number, list and thing on the map.
 * Things stay the same objects, so whoever knows one of them (the editor does) still knows it afterwards.
 * Pictures, sounds and screens are not looked into.
 */
final class Snapshot {

    /** What GamePanel knows about the game itself; the rest of its fields is about the window, or never changes. */
    private static final Set<String> GAME = Set.of("tileM", "cChecker", "eHandler", "csManager", "bossIntroCutscene", "eManager", "lightCurtain", "tensionBeats", "screenShake", "mobSpawner",
        "questManager", "memoryJournal", "memoryFlashback", "thoughts", "keyHints", "boss1Defeated", "boss2Defeated", "boss3Defeated", "boss4Defeated", "storyAct", "endingChosen",
        "openedGates", "metNPCs", "heard", "travels", "worldGuide", "games", "shopStock", "mapManager", "pFinder", "globalHitstopTimer", "slowWorldTicks", "cameraLocked", "cameraWorldX",
        "cameraWorldY", "dlgZoom", "dlgZoomTarget", "dlgPanX", "dlgPanTargetX", "dlgPanY", "dlgPanTargetY", "dlgBars", "dlgBarsTarget", "damageNumberPool", "damageNumbers", "player",
        "obj", "npc", "monster", "iTile", "projectilesList", "particleList", "projectilePool", "particlePool", "nearbyInteractable", "inputLocked", "gameState", "teleportation",
        "bootsUnlocked", "deathSoundPlayed", "maxWorldCol", "maxWorldRow", "worldWidth", "worldHeight", "viewZoom");

    private static final Set<String> PACKAGES = Set.of("entity", "object", "tile", "map", "minigame", "ai", "data", "gfx.geom");
    private static final Set<String> ALSO = Set.of("main.CollisionChecker", "main.QuestManager", "main.SkillTree", "gfx.SpriteAnimation", "gfx.AnimClip", "util.ObjectPool", "ui.ShopListing",
        "ui.BossIntroCutscene", "ui.CutsceneManager", "ui.ThoughtBubble", "ui.KeyHints", "ui.ScreenShake", "environment.EnvironmentManager", "environment.MemoryFlashback",
        "environment.TensionBeats", "environment.LightCurtain");
    private static final Set<String> NOT = Set.of("entity.CombatFx", "data.SaveLoad", "data.CloudSaveService", "data.EarlyFetch");

    private record Kept(Object of, Field[] fields, Object[] values) { }
    private record KeptArray(Object array, Object copy) { }
    private record KeptList(Collection<Object> list, Object[] items) { }
    private record KeptMap(Map<Object, Object> map, Object[] keys, Object[] values) { }

    private final List<Kept> objects = new ArrayList<>();
    private final List<KeptArray> arrays = new ArrayList<>();
    private final List<KeptList> lists = new ArrayList<>();
    private final List<KeptMap> maps = new ArrayList<>();

    private final Map<Object, Object> seen = new IdentityHashMap<>();
    private final ArrayDeque<Object> open = new ArrayDeque<>();
    private final Map<Class<?>, Field[]> fieldsOf = new HashMap<>();

    Snapshot(GamePanel gp) {
        keep(gp, java.util.Arrays.stream(GamePanel.class.getDeclaredFields()).filter(f -> GAME.contains(f.getName())).peek(f -> f.setAccessible(true)).toArray(Field[]::new));
        while (!open.isEmpty()) look(open.pop());
        seen.clear();
    }

    // ── Taking ───────────────────────────────────────────────────────────────

    private void found(Object o) {
        if (o == null || o instanceof String || o instanceof Number || o instanceof Boolean || o instanceof Character || o instanceof Enum<?>) return;
        if (seen.put(o, o) == null) open.push(o);
    }

    @SuppressWarnings("unchecked")
    private void look(Object o) {
        Class<?> c = o.getClass();
        if (c.isArray()) {
            int n = Array.getLength(o);
            Object copy = Array.newInstance(c.getComponentType(), n);
            System.arraycopy(o, 0, copy, 0, n);
            arrays.add(new KeptArray(o, copy));
            if (o instanceof Object[] items) for (Object item : items) found(item);
        } else if (o instanceof Map<?, ?> m) {
            Object[] keys = m.keySet().toArray(), values = new Object[keys.length];
            for (int i = 0; i < keys.length; i++) {
                values[i] = m.get(keys[i]);
                found(keys[i]);
                found(values[i]);
            }
            maps.add(new KeptMap((Map<Object, Object>) m, keys, values));
        } else if (o instanceof Collection<?> l) {
            Object[] items = l.toArray();
            for (Object item : items) found(item);
            lists.add(new KeptList((Collection<Object>) l, items));
        } else if (isPartOfTheGame(c)) {
            keep(o, fieldsOf.computeIfAbsent(c, Snapshot::fields));
        }
    }

    private void keep(Object o, Field[] fields) {
        Object[] values = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            try {
                values[i] = fields[i].get(o);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            if (!fields[i].getType().isPrimitive()) found(values[i]);
        }
        objects.add(new Kept(o, fields, values));
    }

    private static boolean isPartOfTheGame(Class<?> c) {
        if (c.isHidden() || c.getPackageName().isEmpty()) return false; // a lambda
        String outer = c.getName().replaceAll("\\$.*", "");
        return !NOT.contains(outer) && (PACKAGES.contains(c.getPackageName()) || ALSO.contains(outer));
    }

    private static Field[] fields(Class<?> c) {
        List<Field> out = new ArrayList<>();
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || Disposable.class.isAssignableFrom(f.getType())) continue; // what is on the graphics card may be gone by then
                try {
                    f.setAccessible(true);
                    out.add(f);
                } catch (InaccessibleObjectException e) {
                    break; // one of Java's own
                }
            }
        }
        return out.toArray(Field[]::new);
    }

    // ── Putting back ─────────────────────────────────────────────────────────

    void putBack() {
        for (Kept k : objects) {
            for (int i = 0; i < k.fields.length; i++) {
                if (Modifier.isFinal(k.fields[i].getModifiers())) continue;
                try {
                    k.fields[i].set(k.of, k.values[i]);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        for (KeptArray a : arrays) System.arraycopy(a.copy, 0, a.array, 0, Array.getLength(a.copy));
        for (KeptList l : lists) {
            if (same(l.list.toArray(), l.items)) continue;
            l.list.clear();
            Collections.addAll(l.list, l.items);
        }
        for (KeptMap m : maps) {
            if (same(m.map.keySet().toArray(), m.keys) && same(m.map.values().toArray(), m.values)) continue;
            m.map.clear();
            for (int i = 0; i < m.keys.length; i++) m.map.put(m.keys[i], m.values[i]);
        }
    }

    private static boolean same(Object[] a, Object[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    int size() { return objects.size() + arrays.size() + lists.size() + maps.size(); }
}
