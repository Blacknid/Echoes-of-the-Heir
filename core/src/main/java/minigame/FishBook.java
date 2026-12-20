package minigame;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import util.ResourceCache;

/** Which fish live where: res/data/fish.json. What a fish is called and worth is in items.json and npcs.json. */
public final class FishBook {

    /** How seldom one meets it. Worst first. */
    public enum Rarity {
        COMMON("Common"), UNCOMMON("Uncommon"), RARE("Rare"), LEGENDARY("Legendary");
        public final String label;
        Rarity(String label) { this.label = label; }

        static Rarity of(String name) {
            for (Rarity r : values()) if (r.name().equalsIgnoreCase(name)) return r;
            return COMMON;
        }
    }

    /**
     * @param strength 1 (a child could do it) to 5
     * @param from     what it weighs at least, in grams; for coins how many
     * @param time     "night", "day" or null for always
     * @param weather  "rain", "dry" or null
     * @param inRain   its chance while it rains
     */
    public record Fish(String id, int chance, int inRain, int strength, int from, int to, String time, String weather, Rarity rarity, boolean junk) {
        boolean bites(boolean night, boolean rain) {
            return (time == null || night == "night".equals(time)) && (weather == null || rain == "rain".equals(weather));
        }

        /** How big one of this weight is for its kind, 0 to 1. */
        public float size(int grams) { return to <= from ? 0 : Math.max(0, Math.min(1, (grams - from) / (float) (to - from))); }
        /** One of the few really big ones. */
        public boolean trophy(int grams) { return !junk && size(grams) >= 0.8f; }
    }

    private static Map<String, List<Fish>> maps;
    private static final List<Fish> JUNK = new ArrayList<>();
    private static int perMap = 6;

    private FishBook() { }

    public static void forget() { maps = null; }

    /** The fish of every map, in the order of the file. */
    public static Map<String, List<Fish>> maps() {
        if (maps != null) return maps;
        maps = new LinkedHashMap<>();
        JUNK.clear();
        try (InputStream in = ResourceCache.openClasspathStream("/res/data/fish.json")) {
            JsonValue all = new JsonReader().parse(in);
            perMap = all.getInt("perMap", 6);
            for (JsonValue map = all.get("maps").child; map != null; map = map.next) maps.put(map.name, read(map, false));
            if (all.get("junk") != null) JUNK.addAll(read(all.get("junk"), true));
        } catch (Exception e) {
            System.out.println("[Fish] cannot read fish.json: " + e.getMessage());
        }
        return maps;
    }

    private static List<Fish> read(JsonValue list, boolean junk) {
        List<Fish> out = new ArrayList<>();
        for (JsonValue f = list.child; f != null; f = f.next) {
            int chance = f.getInt("chance", 10), unit = junk ? 1 : 1000;                      // the file has kilograms
            out.add(new Fish(f.getString("id"), chance, f.getInt("rainChance", chance), Math.max(1, Math.min(5, f.getInt("strength", 1))),
                    Math.round(f.getFloat("from", 1) * unit), Math.round(f.getFloat("to", 1) * unit), f.getString("time", null), f.getString("weather", null),
                    Rarity.of(f.getString("rarity", "common")), junk));
        }
        return out;
    }

    private static int chance(Fish f, boolean rain, float far) {
        int c = rain ? f.inRain : f.chance;
        return f.rarity.ordinal() >= Rarity.RARE.ordinal() ? Math.round(c * (1 + far)) : c;
    }

    public static boolean has(String map) { return maps().containsKey(map); }
    static int perMap() { maps(); return perMap; }

    static Fish next(String map, boolean night, boolean rain, Random random) { return next(map, night, rain, 0, random); }

    /** What is on the hook this time. Far out (far = 1) the rare ones are twice as likely. */
    static Fish next(String map, boolean night, boolean rain, float far, Random random) {
        List<Fish> can = new ArrayList<>(maps().getOrDefault(map, List.of()));
        can.addAll(JUNK);
        can.removeIf(f -> !f.bites(night, rain));
        int sum = 0;
        for (Fish f : can) sum += chance(f, rain, far);
        int at = sum < 1 ? 0 : random.nextInt(sum);
        for (Fish f : can) if ((at -= chance(f, rain, far)) < 0) return f;
        return null;
    }

    /** Null if that is no fish. */
    public static Fish fish(String item) {
        for (List<Fish> list : maps().values()) for (Fish f : list) if (f.id.equals(item)) return f;
        return null;
    }

    public static boolean isFish(String item) { return fish(item) != null; }

    /** "1.4 kg" */
    public static String kg(int grams) { return String.format(java.util.Locale.ROOT, grams < 1000 ? "%.2f kg" : "%.1f kg", grams / 1000f); }
}
