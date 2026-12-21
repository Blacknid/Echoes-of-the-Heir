package tile;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;

/**
 * The pictures of plates, statues and the like: {@code res/Interactive/secrets/<place>/<name>.png}, frames side by side.
 * Each place has its own, made of what lies about there. Which map is which place is in {@code res/data/landscapes.json}.
 */
public final class SecretArt {

    public static final List<String> PLACES = List.of("village", "lake", "woods", "cave");

    private static final Map<String, Sprite[]> CACHE = new HashMap<>();
    private static JsonValue maps;
    private static String knownMap, knownPlace;

    private SecretArt() { }

    /** @param style one of PLACES, or empty for the look of the map */
    public static String folder(GamePanel gp, String style) {
        return "/res/Interactive/secrets/" + (PLACES.contains(style) ? style : placeOf(gp)) + "/";
    }

    /** The map says something else about itself now. */
    public static void forgetPlace() { knownMap = null; }

    /** One of PLACES: what the map the player is on looks like. */
    public static String placeOf(GamePanel gp) {
        String map = gp.mapManager.currentMapId;
        if (map.equals(knownMap)) return knownPlace;
        knownMap = map;
        String ambience = gp.mapObjectLoader.ambienceOf(map), name = ambience == null ? "" : ambience.split(",")[0].trim();
        try {
            if (maps == null) {
                try (InputStream in = ResourceCache.openClasspathStream("/res/data/landscapes.json")) { maps = new JsonReader().parse(in).get("maps"); }
            }
            name = maps.getString(map, name);
        } catch (java.io.IOException | RuntimeException e) {
            System.out.println("[SecretArt] " + e);
        }
        knownPlace = PLACES.contains(name) ? name : name.equals("dungeon") || name.equals("awakening") ? "cave" : "village";
        return knownPlace;
    }

    /** One of {@code count} frames; null if there is no such picture. */
    public static Sprite frame(GamePanel gp, String style, String name, int count, int i) {
        Sprite s = frame(folder(gp, style) + name, count, i);
        return s != null ? s : frame("/res/Interactive/secrets/" + PLACES.get(0) + "/" + name, count, i);
    }

    /** One that looks the same everywhere. */
    static Sprite anywhere(String name) { return frame("/res/Interactive/secrets/" + name, 1, 0); }

    private static Sprite frame(String path, int count, int i) {
        Sprite[] all = CACHE.computeIfAbsent(path, p -> {
            Sprite[] out = new Sprite[count];
            Sprite sheet = ResourceCache.loadImageIfPresent(p + ".png");
            if (sheet == null || sheet.isHeadless()) return out;
            int w = sheet.getWidth() / count;
            for (int k = 0; k < count; k++) out[k] = sheet.getSubimage(k * w, 0, w, sheet.getHeight());
            return out;
        });
        return all[i];
    }
}
