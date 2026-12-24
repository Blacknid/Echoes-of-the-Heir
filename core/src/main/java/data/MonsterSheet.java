package data;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import java.util.HashMap;
import java.util.Map;

import entity.Entity;
import entity.GroundShadow;
import gfx.Sprite;

/**
 * All pictures of one monster in one file ("sheet" in monsters.json). From top to bottom: stand, walk, attack,
 * hit, die, wait; each has four rows, one per side: down, left, right, up. "frames" says how many there are
 * of each if not {@link #USUAL}. A frame is as wide as the sheet divided by the longest row, and square; one of
 * 32 pixels fills a tile, a larger one shows more of the world and not larger pixels.
 *
 * <p>Below that may be one more row with small squares of 2 x 2: the first line has the colours of the drawing,
 * each line under it what they are in another version. Which one a monster gets goes by the place it starts at.
 *
 * <p>The sheet of a boss has the rows of its own moves there instead, see {@link #boss}.
 */
public final class MonsterSheet {

    public enum Act { STAND, WALK, ATTACK, HIT, DIE, WAIT }

    /** Something only this boss does: how many pictures, and in how many rows: 4 if it goes to a side, 1 if it goes all around. */
    public record Move(int pictures, int rows) { }
    private static final Move[] NONE = {};

    private static final int[] USUAL = {4, 6, 8, 3, 8, 8};
    private static final int[] SIDES = {Entity.DIR_DOWN, Entity.DIR_LEFT, Entity.DIR_RIGHT, Entity.DIR_UP};
    private static final int NORMAL = 32, SWATCH = 2, MOST = 8;

    private static final Map<String, MonsterSheet> KNOWN = new HashMap<>();
    private static final Map<String, String> TOLD = new HashMap<>();

    /** How many tiles wide it is drawn. */
    public final float scale;
    private final Sprite[][][] frames = new Sprite[Act.values().length][4][];
    private final Sprite[][][] own;
    private final int versions;
    private final GroundShadow.Feet[] feet = new GroundShadow.Feet[4];

    /** The pictures of this monster, or null if there is no such sheet or it is not as it should be. */
    static MonsterSheet of(Map<String, String> def, int seed, int tile) {
        String path = def.get("sheet");
        if (path == null || path.isBlank()) return null;
        String counts = def.getOrDefault("frames", ""), key = path + '|' + counts + '|' + tile;
        MonsterSheet first = KNOWN.get(key + "|0");
        if (first == null) {
            first = load(path, counts, NONE, 0, tile);
            if (first == null) return null;
            KNOWN.put(key + "|0", first);
        }
        int version = Math.floorMod(seed, first.versions);
        if (version == 0) return first;
        MonsterSheet other = KNOWN.get(key + '|' + version);
        if (other == null) KNOWN.put(key + '|' + version, other = load(path, counts, NONE, version, tile));
        return other == null ? first : other;
    }

    /**
     * The pictures of a boss. Below the usual rows are those of its own moves, in this order.
     * Never null: without a usable file it looks like a plain monster, this many tiles wide.
     */
    public static MonsterSheet boss(String path, int tile, float scale, Move... moves) {
        return KNOWN.computeIfAbsent(path + "||" + tile + "|0", key -> {
            MonsterSheet sheet = load(path, "", moves, 0, tile);
            return sheet != null ? sheet : new MonsterSheet(scale, moves, tile);
        });
    }

    /** The files may have changed, or the graphics card has forgotten them. */
    public static void forget() {
        KNOWN.clear();
        TOLD.clear();
    }

    private static MonsterSheet load(String path, String counts, Move[] moves, int version, int tile) {
        Sprite sheet = util.ResourceCache.loadImageIfPresent(path + ".png");
        if (sheet == null) return problem(path, "there is no such picture");
        int[] n = USUAL.clone();
        try {
            String[] parts = counts.isBlank() ? new String[0] : counts.split(",");
            for (int i = 0; i < Math.min(n.length, parts.length); i++) n[i] = Math.max(1, Integer.parseInt(parts[i].trim()));
        } catch (NumberFormatException e) {
            return problem(path, "\"frames\" should be six numbers, like \"4,6,8,3,8,8\"");
        }
        int longest = 1, rows = 4 * n.length;
        for (int i : n) longest = Math.max(longest, i);
        for (Move m : moves) {
            longest = Math.max(longest, m.pictures);
            rows += m.rows;
        }
        int size = sheet.getWidth() / longest;
        if (size < 1 || sheet.getHeight() < size * rows)
            return problem(path, "it is " + sheet.getWidth() + " x " + sheet.getHeight() + ", but " + longest + " frames in a row and " + rows + " rows need " + size * longest + " x " + size * rows);
        return new MonsterSheet(sheet, size, n, moves, version, tile);
    }

    private static MonsterSheet problem(String path, String what) {
        if (!what.equals(TOLD.put(path, what))) System.out.println("[MonsterSheet] " + path + ".png: " + what);
        return null;
    }

    private MonsterSheet(Sprite sheet, int size, int[] counts, Move[] moves, int version, int tile) {
        scale = size / (float) NORMAL;
        int below = 4 * counts.length, bottom = size * below;
        for (Move m : moves) bottom += size * m.rows;
        Sprite from = sheet;
        int found = 1;
        if (!sheet.isHeadless()) {
            Sprite.beginPixelBatch();
            try {
                while (found < MOST && bottom + (found + 1) * SWATCH <= sheet.getHeight() && sheet.getRGB(0, bottom + found * SWATCH) >>> 24 > 0) found++;
                if (version > 0 && version < found) from = recoloured(sheet, bottom, version);
                for (int s = 0; s < 4; s++) feet[SIDES[s]] = standing(sheet, s * size, size, moves.length > 0);
            } finally {
                Sprite.endPixelBatch();
            }
        }
        versions = found;
        for (int a = 0; a < counts.length; a++) for (int s = 0; s < 4; s++) frames[a][SIDES[s]] = cut(from, a * 4 + s, counts[a], size, tile);
        own = new Sprite[moves.length][4][];
        for (int m = 0; m < moves.length; below += moves[m++].rows) for (int s = 0; s < 4; s++)
            own[m][SIDES[s]] = s > 0 && moves[m].rows < 4 ? own[m][SIDES[0]] : cut(from, below + s, moves[m].pictures, size, tile);
    }

    private static Sprite[] cut(Sprite sheet, int row, int count, int size, int tile) {
        Sprite[] out = new Sprite[count];
        for (int f = 0; f < count; f++) out[f] = util.UtilityTool.scaleImage(sheet.getSubimage(f * size, row * size, size, size), tile, tile);
        return out;
    }

    /** Instead of the sheet of a boss that cannot be used. */
    private MonsterSheet(float scale, Move[] moves, int tile) {
        this.scale = scale;
        versions = 1;
        Sprite plain = util.ResourceCache.loadImageIfPresent(MonsterFactory.STAND_IN + ".png");
        int walks = USUAL[Act.WALK.ordinal()], size = plain == null ? 0 : plain.getWidth() / walks;
        own = new Sprite[moves.length][4][];
        for (int s = 0; s < 4; s++) {
            Sprite[] steps = plain == null ? new Sprite[1] : cut(plain, s, walks, size, tile);
            for (int a = 0; a < frames.length; a++) frames[a][SIDES[s]] = again(steps, USUAL[a]);
            for (int m = 0; m < moves.length; m++) own[m][SIDES[s]] = again(steps, moves[m].pictures);
        }
    }

    private static Sprite[] again(Sprite[] steps, int count) {
        Sprite[] out = new Sprite[count];
        for (int f = 0; f < count; f++) out[f] = steps[f % steps.length];
        return out;
    }

    private static Sprite recoloured(Sprite sheet, int bottom, int version) {
        Map<Integer, Integer> to = new HashMap<>();                 // as the pixels are stored: red, green, blue, alpha
        for (int x = 0; x < sheet.getWidth(); x += SWATCH) {
            int old = sheet.getRGB(x, bottom), now = sheet.getRGB(x, bottom + version * SWATCH);
            if (old >>> 24 > 0 && now >>> 24 > 0) to.put(old << 8 | old >>> 24, now << 8 | now >>> 24);
        }
        Pixmap out = sheet.copyOfPixels(bottom);
        java.nio.IntBuffer pixels = out.getPixels().duplicate().order(java.nio.ByteOrder.BIG_ENDIAN).asIntBuffer();
        for (int i = 0, n = pixels.limit(), last = 0, turned = 0; i < n; i++) {
            int rgba = pixels.get(i);
            if ((rgba & 255) == 0) continue;
            if (rgba != last) {                                     // there are long runs of the same colour
                last = rgba;
                turned = to.getOrDefault(rgba, rgba);
            }
            if (turned != rgba) pixels.put(i, turned);
        }
        Texture texture = gfx.GdxTextureUtil.managedFromPixmap(out);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        return new Sprite(texture);
    }

    /**
     * Where it stands, by its first standing picture; what is thin, like a drop or a blade, does not count.
     * @param low only what is near the ground counts, not the branches above it
     */
    private static GroundShadow.Feet standing(Sprite sheet, int top, int n, boolean low) {
        int bottom = -1, left = n, right = -1, enough = Math.max(3, n / 16);
        boolean[][] on = new boolean[n][n];
        for (int y = 0; y < n; y++) for (int x = 0, k = 0; x < n; x++) if (on[x][y] = sheet.getRGB(x, top + y) >>> 24 > 127) if (++k == enough) bottom = y;
        for (int x = 0; x < n; x++) {
            int all = 0, near = 0;
            for (int y = 0; y <= bottom; y++) if (on[x][y]) {
                all++;
                if (y > bottom - n / 10) near++;
            }
            if ((low || all < n / 7) && near < 2) continue;
            left = Math.min(left, x);
            right = x;
        }
        return right < 0 ? new GroundShadow.Feet(0.5f, 1f, 0f) : new GroundShadow.Feet((left + right + 1) / 2f / n, (bottom + 1f) / n, (right + 1f - left) / n * 0.92f);
    }

    int versions() { return versions; }

    /** Null if there are no pixels to look at. */
    GroundShadow.Feet feet(int direction) { return feet[Math.floorMod(direction, 4)]; }

    /** One pixel of the drawing, in parts of a frame. */
    float pixel() { return 1f / (NORMAL * scale); }

    Sprite[][] sides(Act act) { return frames[act.ordinal()]; }
    public Sprite[] row(Act act, int direction) { return frames[act.ordinal()][Math.floorMod(direction, 4)]; }

    /** The pictures of one of its own moves; those of its attack if this sheet does not have it. */
    public Sprite[] own(int move, int direction) { return move < own.length ? own[move][Math.floorMod(direction, 4)] : row(Act.ATTACK, direction); }

    /** One after the other, so that all have been seen after so many ticks. */
    public static Sprite at(Sprite[] row, int tick, int ticks) { return row[Math.max(0, Math.min(row.length - 1, tick * row.length / Math.max(1, ticks)))]; }

    /** Of a blow: the first half until it lands, from then on the second. */
    public static Sprite atBlow(Sprite[] row, int tick, int lands, int over) {
        int half = row.length / 2;
        return row[Math.max(0, Math.min(row.length - 1, tick < lands ? tick * half / lands : half + (tick - lands) * (row.length - half) / Math.max(1, over - lands)))];
    }
}
