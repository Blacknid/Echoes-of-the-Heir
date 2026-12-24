package tile;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import entity.GroundShadow;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import util.ResourceCache;

/**
 * The pictures of plates, statues and the like: {@code res/Interactive/secrets/<place>/<name>.png}, frames side by side.
 * Each place has its own, made of what lies about there. Which map is which place is in {@code res/data/landscapes.json}.
 */
public final class SecretArt {

    public static final List<String> PLACES = List.of("village", "lake", "woods", "cave", "lush");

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

    /** Below the ground, where neither rain nor wind comes. */
    public static boolean isCave(GamePanel gp) { return List.of("cave", "lush").contains(placeOf(gp)); }

    /** One of {@code count} frames; null if there is no such picture. */
    public static Sprite frame(GamePanel gp, String style, String name, int count, int i) {
        Sprite s = frame(folder(gp, style) + name, count, i);
        return s != null ? s : frame("/res/Interactive/secrets/" + PLACES.get(0) + "/" + name, count, i);
    }

    // ── Things that stand ────────────────────────────────────────────────────

    /** From the middle of a tile up to the faces, the glass of a lamp and a crystal: there the light goes. */
    public static final int FACE_HIGH = 66;

    /** Screen pixels of an art pixel. The pictures were finer once (48 high, not up to 36): such a one keeps its size. */
    static int px(Sprite s) { return s.getHeight() >= 48 ? 2 : 4; }

    /** Its foot is in the middle of the lower edge of its tile. */
    static Rect bounds(interactiveTile t, Sprite s) {
        int ts = t.gp.tileSize, w = s == null ? ts : s.getWidth() * px(s), h = s == null ? ts : s.getHeight() * px(s);
        return new Rect(t.worldX + ts / 2 - w / 2, t.worldY + ts - h, w, h);
    }

    static void stand(GdxRenderer g2, interactiveTile t, Sprite s) {
        if (s == null || !t.gp.isEntityInViewport(t, t.gp.tileSize * 2)) return;
        Rect r = bounds(t, s);
        g2.drawImage(s, r.x - t.gp.viewLeft(), r.y - t.gp.viewTop(), r.width, r.height);
    }

    static void shadow(GdxRenderer g2, interactiveTile t, int wide) {
        if (t.gp.isEntityInViewport(t, t.gp.tileSize)) GroundShadow.oval(g2, t.worldX - t.gp.viewLeft() + t.gp.tileSize / 2, t.worldY - t.gp.viewTop() + t.gp.tileSize - 8, wide, 0, 4, 1f);
    }

    /** The same, but null if this place has none of its own. */
    static Sprite own(GamePanel gp, String style, String name, int count, int i) { return frame(folder(gp, style) + name, count, i); }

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
