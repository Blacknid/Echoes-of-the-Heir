package tile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import entity.Entity;
import gfx.Color;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import util.ResourceCache;

/**
 * Every plant there is: {@code res/data/plants.json}, with a picture of the same name in {@code res/Interactive/Patches/}.
 * A picture without a line in that file is a simple tuft. {@link IT_GrassPatch} is one of them on a map.
 */
public final class Plants {

    private Plants() { }

    public static final String FOLDER = "/res/Interactive/Patches/";
    /** Side of an art pixel in the pictures: they are drawn in blocks of 2 by 2, like the tilesets. */
    static final int DOT = 2;

    /** What a plant does, besides leaning in the wind. */
    public enum Nature {
        SOFT(1f, 1f), FLOWER(1f, 0.7f), MUSHROOM(0f, 1.8f),
        /** Nobody walks through it, and only a strong blow strips it. */
        BUSH(0.4f, 0.55f),
        /** Stands before whoever is in it; monsters notice them later. */
        TALL(1f, 0.85f),
        /** Lights up when somebody comes near. */
        GLOW(0.7f, 0.7f),
        /** Loses its seeds to the wind when touched; its last look is the bare one. */
        SEEDS(1f, 0.6f),
        /** Puffs out dust when touched. */
        PUFF(0f, 1.8f),
        /** A pile of leaves on the ground, see {@link IT_LeafPile}. */
        LEAVES(0f, 1f),
        /** Lies on the water, see {@link IT_LilyPad}. */
        LILY(0f, 1f);
        final float sway, stiff;
        Nature(float sway, float stiff) {
            this.sway = sway;
            this.stiff = stiff;
        }
    }

    /** What one hears of somebody who walks into it. */
    public enum Rustle {
        NONE(-1), GRASS(audio.SFX.RUSTLE_GRASS), BUSH(audio.SFX.RUSTLE_BUSH), REEDS(audio.SFX.RUSTLE_REEDS), LEAVES(audio.SFX.RUSTLE_LEAVES);
        public final int slot;
        Rustle(int slot) { this.slot = slot; }
    }

    /** What a blow does to it: the map property "plants", and "whenHit" of a single one, which goes first. */
    public enum WhenHit {
        /** It is cut and grows again. */
        GROWS,
        /** It bends and loses leaves, and nothing more. */
        PROTECTED,
        /** Once cut it is gone for good. */
        GONE;
        /** Null for an empty name. */
        public static WhenHit of(String name) {
            if (name == null || name.isBlank()) return null;
            for (WhenHit w : values()) if (w.name().equalsIgnoreCase(name.trim())) return w;
            System.out.println("[Plants] '" + name + "' is none of grows, protected, gone");
            return null;
        }
    }

    /**
     * @param looks  how many different ones are in its picture, side by side
     * @param leaves how many rows with its leaves are below the whole plant in the picture, from back to front
     * @param heads  how many of them, the last ones, are heads: each follows the stem of the same number a moment later
     * @param solid  how wide the part is that nobody can walk through, for each look, in art pixels
     * @param fruit  chance in percent that a fruit falls out
     * @param color  of the leaves in a pile
     * @param stiff  how strongly it springs back: heavy things are below 1
     * @param picked its last look is the one without its berries
     * @param big    a large pile, or a lily pad that a frog can sit on
     * @param item   what may be in it (an id of items.json) and its chance in percent, or null
     */
    public record Kind(String id, String name, List<String> places, Nature nature, String picture, int looks, int leaves, int heads, boolean picked, int[] solid,
                       float sway, Color light, int fruit, String item, int itemChance, boolean left,
                       Rustle sound, Color color, boolean big, float stiff) {
        public boolean blocks() { return nature == Nature.BUSH; }
        public boolean growsIn(String place) { return places.contains(place); }
    }

    private static Map<String, Kind> all;
    static int coin = 4, heart = 3, critter = 5; // chances in percent

    public static Map<String, Kind> all() {
        if (all != null) return all;
        Map<String, Kind> out = new LinkedHashMap<>();
        try (InputStream in = ResourceCache.openClasspathStream("/res/data/plants.json")) {
            JsonValue file = new JsonReader().parse(in);
            coin = file.getInt("coin", 4);
            heart = file.getInt("heart", 3);
            critter = file.getInt("critter", 5);
            for (JsonValue p = file.get("plants").child; p != null; p = p.next) {
                Kind k = read(p);
                out.put(k.id, k);
            }
        } catch (Exception e) {
            System.out.println("[Plants] cannot read plants.json: " + e.getMessage());
        }
        return all = out;
    }

    private static Kind read(JsonValue p) {
        String id = p.getString("id");
        Nature nature = Nature.SOFT;
        for (Nature n : Nature.values()) if (n.name().equalsIgnoreCase(p.getString("kind", "soft"))) nature = n;
        List<String> places = new ArrayList<>();
        if (p.get("places") != null) for (JsonValue v : p.get("places")) places.add(v.asString());
        String light = p.getString("light", null);
        Rustle sound = switch (nature) {
            case BUSH -> Rustle.BUSH;
            case MUSHROOM, PUFF, LILY -> Rustle.NONE;
            case LEAVES -> Rustle.LEAVES;
            default -> Rustle.GRASS;
        };
        for (Rustle r : Rustle.values()) if (r.name().equalsIgnoreCase(p.getString("sound", ""))) sound = r;
        return new Kind(id, p.getString("name", id.replace('_', ' ')), places, nature, p.getString("picture", FOLDER + id + ".png"),
            Math.max(1, p.getInt("looks", 1)), p.getInt("leaves", 0), p.getInt("heads", 0), p.getBoolean("picked", false),
            p.get("solid") == null ? new int[] { 16 } : p.get("solid").asIntArray(), nature.sway * p.getFloat("sway", 1f),
            light == null ? null : Color.decode(light), p.getInt("fruit", 0), p.getString("item", null), p.getInt("itemChance", 100), p.getBoolean("left", false),
            sound, Color.decode(p.getString("color", "#8e603a")), p.getBoolean("big", false),
            Math.max(0.1f, Math.min(3f, p.getFloat("stiff", nature.stiff))));
    }

    /** A plant by its name; one that is only a picture is a simple tuft, and one that is nothing at all the old grass. */
    public static Kind of(String id) {
        Kind k = all().get(id);
        if (k != null) return k;
        if (ResourceCache.loadImageIfPresent(FOLDER + id + ".png") == null) return all().getOrDefault("default", plain("default"));
        return plain(id);
    }

    private static Kind plain(String id) {
        return new Kind(id, id.replace('_', ' '), List.of(), Nature.SOFT, "default".equals(id) ? "/res/Interactive/grass.png" : FOLDER + id + ".png",
            1, 0, 0, false, new int[] { 16 }, 1f, null, 0, null, 0, false, Rustle.GRASS, Color.WHITE, false, 1f);
    }

    /** What stands on the map for it. */
    public static interactiveTile make(GamePanel gp, int col, int row, String id) {
        Kind k = of(id);
        return switch (k.nature) {
            case LEAVES -> new IT_LeafPile(gp, col, row, k);
            case LILY -> new IT_LilyPad(gp, col, row, k);
            default -> new IT_GrassPatch(gp, col, row, id);
        };
    }

    /** The pictures of a lily pad rocking on the water: a column for each look. */
    static Sprite[] frames(Kind k, int look) {
        Sprite sheet = ResourceCache.loadImageIfPresent(k.picture);
        if (sheet == null) return new Sprite[0];
        Sprite[] out = new Sprite[IT_LilyPad.FRAMES];
        int w = sheet.getWidth() / k.looks, h = sheet.getHeight() / out.length;
        for (int i = 0; i < out.length; i++) out[i] = sheet.getSubimage(look % k.looks * w, i * h, w, h);
        return out;
    }

    public static void forget() {
        all = null;
        LOOKS.clear();
        ICONS.clear();
    }

    // ── Pictures ─────────────────────────────────────────────────────────────

    /**
     * What turns by itself in a look: a leaf, a stem or a head.
     * @param x,y    where its picture is in that of the whole plant; the root is measured from there too
     * @param middle how far to the side it grows: -1 = left edge of the plant, 1 = right edge
     * @param number of its rhythm; a head has that of its stem
     * @param behind lies behind all others and moves less
     */
    record Leaf(Sprite picture, int x, int y, float rootX, float rootY, float middle, int number, boolean head, boolean behind) { }

    /** One look. All in pixels of the picture. */
    static final class Look {
        final Sprite whole;
        final List<Leaf> leaves = new ArrayList<>();
        final int foot;                    // rows from the top down to the ground
        final int footLeft, footRight;     // how wide it stands there
        /** What touches the ground, in dots of the picture: the row below the leaves of each column, or -1 where they are too high up. */
        final int[] line;
        Color[] stubs;                     // see Stump
        /** The shadow as {column, row, columns, 1 if it is the dark middle}, in dots. */
        final List<int[]> shadow = new ArrayList<>();

        Look(Kind k, Sprite whole, Sprite[] rows) {
            this.whole = whole;
            Rect all = seen(whole), low = seen(whole, all.y + all.height - Math.max(3 * DOT, all.height / 5), all.y + all.height);
            Rect root = seen(whole, all.y + all.height - 3 * DOT, all.y + all.height);
            foot = all.y + all.height;
            footLeft = low.x;
            footRight = low.x + low.width;
            line = lineOf();
            shade(k);
            boolean old = k.id.equals("blades");
            int number = 0, stems = rows.length - k.heads;
            int[] numbers = new int[rows.length];
            for (int i = 0; i < rows.length; i++) {
                Rect r = seen(rows[i]);
                if (r.width == 0) continue;
                boolean head = i >= stems, behind = i == 0 && rows.length > 1 && !old && k.heads == 0 && k.nature != Nature.TALL && k.nature != Nature.FLOWER && k.nature != Nature.SEEDS;
                numbers[i] = head ? numbers[Math.max(0, i - stems)] : number++;
                boolean own = k.nature == Nature.TALL || k.nature == Nature.FLOWER || k.nature == Nature.SEEDS; // each stands for itself
                Rect stem = head ? seen(rows[i - stems]) : r, stand = own ? seen(rows[head ? i - stems : i], stem.y + stem.height - 2 * DOT, stem.y + stem.height) : root;
                int ground = own ? stem.y + stem.height : foot;
                float rx = old ? whole.getWidth() / 2f : stand.width == 0 ? r.x + r.width / 2f : stand.x + stand.width / 2f;
                float middle = old ? 0f : (r.x + r.width / 2f - rx) * 2f / Math.max(1, all.width);
                leaves.add(new Leaf(rows[i].getSubimage(r.x, r.y, r.width, r.height), r.x, r.y, rx - r.x, ground - r.y, middle, numbers[i], head, behind));
            }
        }

        private int[] lineOf() {
            int w = whole.getWidth() / DOT, ground = foot / DOT, reach = Math.max(4, Math.min(11, whole.getHeight() / DOT * 2 / 5));
            int[] out = new int[w];
            for (int c = 0; c < w; c++) {
                out[c] = -1;
                if (whole.isHeadless()) continue;
                for (int r = ground - 1; r >= 0 && r >= ground - reach && out[c] < 0; r--) if (whole.getRGB(c * DOT, r * DOT) >>> 24 >= 128) out[c] = r + 1;
            }
            return out;
        }

        /** Below every leaf that hangs near the ground there is shadow, and the hollow around the root is full of it. */
        private void shade(Kind k) {
            boolean own = k.nature == Nature.FLOWER || k.nature == Nature.SEEDS; // thin stems, each by itself
            int w = line.length, ground = foot / DOT, l = -1, r = -1;
            for (int c = 0; c < w; c++) if (line[c] >= 0) {
                if (l < 0) l = c;
                r = c;
            }
            if (l < 0) return;
            double middle = (l + r + 1) / 2.0, half = Math.max(1.5, (r - l + 1) / 2.0) + 0.5, high = own ? 1.5 : Math.max(2, Math.min(7, half * 0.42));
            for (int row = Math.max(0, ground - 12); row < ground + 2; row++) {
                int from = 0, was = 0;
                for (int c = 0; c <= w; c++) {
                    int is = 0;
                    if (c < w && c >= l && c <= r) {
                        double d = Math.min(1, Math.abs(c + 0.5 - middle) / half);
                        double bow = ground + 1 - high * (1 - Math.pow(1 - d * d, 0.8));      // the rim of the shadow towards us
                        int top = line[c] < 0 ? own ? 99 : (int) Math.round(bow) - 1 : Math.min(line[c], (int) Math.round(bow)) - 2, end = own ? line[c] + 1 : Math.min((int) Math.round(bow), Math.max(line[c] + 1, d < 0.75 ? 99 : 0));
                        if (!own) top = Math.max(top, (int) Math.round(2 * (ground + 1 - high) - bow));  // and the rim behind
                        if (row >= top && row < Math.min(end, ground + 1)) is = d < 0.62 && row < ground ? 2 : 1;
                        else if (row == line[c] && row >= ground - 4) is = 1;             // the tip of a low leaf
                    }
                    if (is == was) continue;
                    if (was > 0) shadow.add(new int[] { from, row, c - from, was - 1 });
                    from = c;
                    was = is;
                }
            }
        }

        private static Rect seen(Sprite s) { return seen(s, 0, s.getHeight()); }

        /** What is not empty between two rows. */
        private static Rect seen(Sprite s, int from, int to) {
            int w = s.getWidth(), l = w, r = -1, t = to, b = -1;
            if (s.isHeadless()) return new Rect(0, Math.max(0, from), w, to - Math.max(0, from));
            for (int y = Math.max(0, from); y < to; y++) for (int x = 0; x < w; x++) {
                if ((s.getRGB(x, y) >>> 24) < 128) continue;
                l = Math.min(l, x);
                r = Math.max(r, x);
                t = Math.min(t, y);
                b = y;
            }
            return r < 0 ? new Rect(0, Math.max(0, from), 0, 0) : new Rect(l, t, r - l + 1, b - t + 1);
        }
    }

    private static final Map<String, Look[]> LOOKS = new HashMap<>();
    private static final Map<String, Sprite[]> ICONS = new HashMap<>();
    private static final Look[] NONE = new Look[0];

    static Look[] looks(Kind k) {
        return LOOKS.computeIfAbsent(k.id, id -> {
            Sprite sheet = ResourceCache.loadImageIfPresent(k.picture);
            if (sheet == null) return NONE;
            Look[] out = new Look[k.looks];
            int w = sheet.getWidth() / k.looks, h = sheet.getHeight() / (k.leaves + 1);
            Sprite.beginPixelBatch();
            try {
                for (int i = 0; i < out.length; i++) {
                    Sprite whole = k.looks == 1 && k.leaves == 0 ? sheet : sheet.getSubimage(i * w, 0, w, h);
                    Sprite[] rows = k.leaves == 0 ? new Sprite[] { whole } : new Sprite[k.leaves];
                    for (int r = 0; r < k.leaves; r++) rows[r] = sheet.getSubimage(i * w, (r + 1) * h, w, h);
                    out[i] = new Look(k, whole, rows);
                }
            } finally {
                Sprite.endPixelBatch();
            }
            return out;
        });
    }

    /** For the menu of the map editor. */
    public static Sprite icon(String id) {
        Kind k = of(id);
        if (k.nature == Nature.LILY) {
            Sprite[] f = ICONS.computeIfAbsent(id, i -> frames(k, 0));
            return f.length == 0 ? null : f[0];
        }
        Look[] l = looks(k);
        return l.length == 0 ? null : l[0].whole;
    }

    // ── Who walks through ────────────────────────────────────────────────────

    /** The feet of somebody on the map, and how far they went in the last tick. */
    public record Feet(Entity who, Rect at, double vx, double vy) {
        public double speed() { return Math.hypot(vx, vy); }
    }

    private static final List<Feet> walkers = new ArrayList<>();
    private static Map<Entity, int[]> were = new java.util.IdentityHashMap<>(), are = new java.util.IdentityHashMap<>();
    private static int askedAt = -1;

    /** Everybody in view, worked out once a tick for all plants together. */
    public static List<Feet> walkers(GamePanel gp) {
        if (askedAt == gp.ticks()) return walkers;
        askedAt = gp.ticks();
        walkers.clear();
        Map<Entity, int[]> old = were;
        were = are;
        are = old;
        are.clear();
        if (gp.player != null) walk(gp.player);
        for (Entity e : gp.monster) if (e != null && e.alive && !e.dying && gp.isEntityInViewport(e, gp.tileSize)) walk(e);
        for (Entity e : gp.npc) if (e != null && gp.isEntityInViewport(e, gp.tileSize)) walk(e);
        for (Entity e : gp.iTile) if (e instanceof Breakable b && b.stands() && gp.isEntityInViewport(e, gp.tileSize)) walk(e);
        return walkers;
    }

    private static void walk(Entity e) {
        int[] was = were.get(e);
        are.put(e, new int[] { e.worldX, e.worldY });
        double vx = was == null ? 0 : e.worldX - was[0], vy = was == null ? 0 : e.worldY - was[1];
        if (Math.hypot(vx, vy) > 60) vx = vy = 0;                      // set down somewhere else
        walkers.add(new Feet(e, e.ground(), vx, vy));
    }
}
