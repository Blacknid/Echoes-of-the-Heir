package tile;

import java.util.HashMap;
import java.util.Map;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;
import util.UtilityTool;

// Tiled Editor : new String variant = "nume copac / statuie / etc".
//
// Trees, statues, movable plants, anything drawn as one or more swaying canopy layers over a
// static trunk/base, with a background-anchored shadow. One PNG per variant holds every part side
// by side in a single row of `cellCount` EQUAL-WIDTH cells (cellWidth = sheetWidth / cellCount,
// full sheetHeight tall, cells are NOT assumed square, since sheetWidth/sheetHeight alone can't
// tell us how many cells there are). Cell order, from the END of the row:
//   cell N-1 (last)           = shadow
//   cell N-2 (second-to-last) = trunk / base
//   cells 0 .. N-3            = canopy layers, each swaying independently as one rigid piece
// A plain trunk+shadow prop (a statue, say) is just a 2-cell sheet with no canopy cells at all.
// This means adding a new tree/statue/plant is one image file, sized as wide as it needs to be,
// instead of two or three separate files, and the shadow is real art, not a procedural blob.

public class IT_Prop extends interactiveTile {

    // sizeInTiles is how many tiles tall/wide this variant draws at. cellCount is how many equal
    // slices the sheet is cut into (must match how the PNG was actually laid out).
    // high is how many tiles of the picture are above the lower edge of the tile it stands on.
    private record Variant(String sheetPath, int cellCount, int sizeInTiles, float high, float swayPixels,
                            float hitboxWidth, float hitboxHeight,
                            float hitboxOffsetX, float hitboxOffsetY) {
        Variant(String sheetPath, int cellCount, int sizeInTiles, float swayPixels,
                float hitboxWidth, float hitboxHeight, float hitboxOffsetX, float hitboxOffsetY) {
            this(sheetPath, cellCount, sizeInTiles, sizeInTiles, swayPixels, hitboxWidth, hitboxHeight, hitboxOffsetX, hitboxOffsetY);
        }
        // Convenience: default size of 4 tiles, hitbox centered/bottom-anchored (offset 0,0).
        Variant(String sheetPath, int cellCount, int sizeInTiles, float swayPixels,
                float hitboxWidth, float hitboxHeight) {
            this(sheetPath, cellCount, sizeInTiles, swayPixels, hitboxWidth, hitboxHeight, 0f, 0f);
        }
    }

    private static final String DEFAULT_VARIANT = "default";

    private static final Map<String, Variant> VARIANTS = new HashMap<>();
    /** Which place each rock is from. */
    private static final Map<String, String> ROCKS = new HashMap<>();
    /** Those of the file, in its order. */
    private static final Map<String, More> MORE = new java.util.LinkedHashMap<>();
    static {
        VARIANTS.put(DEFAULT_VARIANT, new Variant(
                "/res/Interactive/Tree.png",
                3, 4, 2f, 1.25f, 0.5f, 0.06f, 0.375f));
        VARIANTS.put("Fruit", new Variant(
                "/res/Interactive/Fruits_Tree.png",
                3, 4, 1f, 1.25f, 0.5f, -0.06f, 0.19f));
        VARIANTS.put("Yellow", new Variant(
                "/res/Interactive/Yellow_Tree.png",
                5, 5, 1f, 1.4f, 0.5f, 0.09f, 0.19f));
        VARIANTS.put("Pin", new Variant(
                "/res/Interactive/Pin_Tree.png",
                3, 5, 1f, 1f, 0.4f, 0.03f, -0.6f));
        VARIANTS.put("Statue", new Variant(
                "/res/Interactive/Statue.png",
                3, 3, 1f, 1.5f, 0.6f,
                -0.06f, -0.56f
            ));
        VARIANTS.put("Glow", new Variant(
                "/res/Interactive/Glow_Tree.png",
                5, 5, 1f, 1.6f, 0.5f, 0.19f, 0.31f));
        VARIANTS.put("Glow2", new Variant(
                "/res/Interactive/Glow2_Tree.png",
                4, 5, 1f, 2.2f, 0.6f, -0.12f, 0.8f));
        rock("Rock", "Rock", "village", 4, 2.4f, 1.2f, -0.3f);
        rock("Small rock", "Small_rock", "village", 2, 1.25f, 0.6f, -0.15f);
        rock("Pale rock", "Pale_rock", "woods", 3, 1.9f, 1f, -0.15f);
        rock("Brown rock", "Brown_rock", "woods", 2, 1.5f, 0.7f, -0.2f);
        rock("Mossy rock", "Mossy_rock", "lake", 4, 2.5f, 1.2f, -0.25f);
        rock("Lake rock", "Lake_rock", "lake", 3, 1.8f, 0.9f, -0.3f);
        rock("Spike rock", "Spike_rock", "cave", 4, 1.75f, 0.8f, -0.2f);
        rock("Dark rock", "Dark_rock", "cave", 3, 1.2f, 0.6f, -0.15f);
        readFile();
    }

    /**
     * What only the things of {@code res/data/props.json} know about themselves.
     *
     * @param sort  for the Nature tool: tree, mushroom and pillar are its trees, rock, wood and ruin its rocks, wall hangs on walls
     * @param often how often the Nature tool takes it, 0 = never
     * @param glow  the colour of its light or null, how many tiles it reaches and how many above the ground it is
     * @param clear one sees the hero through it
     * @param roof  it reaches the roof of the cave, so its upper end leans like all that is far above the ground, see {@link Overhead}
     * @param foot2 the other foot of an arch, like {@code foot}, or null: between the two one can walk
     * @param frames how many cells before the last one are pictures of the same thing one after the other
     */
    private record More(java.util.List<String> places, String sort, int often, Color leaf, Color glow, float glowSize, float glowUp, boolean clear, boolean roof, float[] foot2, int frames) { }

    private static void readFile() {
        try (java.io.InputStream in = ResourceCache.openClasspathStream("/res/data/props.json")) {
            for (com.badlogic.gdx.utils.JsonValue p = new com.badlogic.gdx.utils.JsonReader().parse(in).get("props").child; p != null; p = p.next) {
                String id = p.getString("id"), leaf = p.getString("leaf", null), glow = p.getString("glow", null), sort = p.getString("sort", "tree");
                int tiles = p.getInt("tiles", 4);
                float[] foot = p.get("foot") == null ? new float[4] : java.util.Arrays.copyOf(p.get("foot").asFloatArray(), 4); // wide, high, right, down
                VARIANTS.put(id, new Variant("/res/Interactive/" + p.getString("picture") + ".png", p.getInt("cells", 2), tiles, p.getFloat("high", tiles),
                    p.getFloat("sway", 0f), foot[0], foot[1], foot[2], foot[3]));
                java.util.List<String> places = new java.util.ArrayList<>();
                if (p.get("places") != null) for (com.badlogic.gdx.utils.JsonValue v : p.get("places")) places.add(v.asString());
                MORE.put(id, new More(places, sort, p.getInt("often", 0), leaf == null ? null : Color.decode(leaf), glow == null ? null : Color.decode(glow),
                    p.getFloat("glowSize", 2.5f), p.getFloat("glowUp", 1f), p.getBoolean("clear", false), p.getBoolean("roof", false),
                    p.get("foot2") == null ? null : java.util.Arrays.copyOf(p.get("foot2").asFloatArray(), 4), Math.max(1, p.getInt("frames", 1))));
                if (sort.equals("rock")) for (String place : places) ROCKS.put(id, place);
            }
        } catch (Exception e) {
            System.out.println("[IT_Prop] cannot read props.json: " + e);
        }
    }

    /** What the Nature tool may plant of these sorts in this place; what it takes more often is in it more than once. */
    public static java.util.List<String> grownIn(String place, String... sorts) {
        java.util.List<String> out = new java.util.ArrayList<>();
        MORE.forEach((id, m) -> { if (m.places.contains(place) && java.util.List.of(sorts).contains(m.sort)) for (int i = 0; i < m.often; i++) out.add(id); });
        return out;
    }

    public static boolean isFrom(String id, String place) {
        return MORE.containsKey(id) ? MORE.get(id).places.contains(place) : place.equals(ROCKS.get(id));
    }

    private static void rock(String id, String picture, String place, int tiles, float width, float height, float up) {
        VARIANTS.put(id, new Variant("/res/Interactive/" + picture + ".png", 2, tiles, 0f, width, height, 0f, up));
        ROCKS.put(id, place);
    }

    /** The rocks of a place, sorted. */
    public static java.util.List<String> rocksOf(String place) {
        java.util.List<String> known = grownIn(place, "rock");
        return known.isEmpty() ? ROCKS.keySet().stream().filter(id -> ROCKS.get(id).equals(place)).sorted().toList() : known;
    }

    /** What nobody can walk through, seen from the corner of the tile it stands on, in world pixels. */
    public static gfx.geom.Rect footOf(GamePanel gp, String id) {
        Variant v = VARIANTS.get(id);
        int w = Math.round(gp.tileSize * v.hitboxWidth()), h = Math.round(gp.tileSize * v.hitboxHeight());
        return new gfx.geom.Rect((gp.tileSize - w) / 2 + Math.round(gp.tileSize * v.hitboxOffsetX()),
            gp.tileSize - h + Math.round(gp.tileSize * v.hitboxOffsetY()), w, h);
    }

    /** Every variant name usable as the Tiled "variant" property: those of this place first, in the order of the file, then the others sorted. */
    public static java.util.List<String> variantNames(String place) {
        java.util.List<String> names = new java.util.ArrayList<>(MORE.keySet()), others = new java.util.ArrayList<>(VARIANTS.keySet());
        names.removeIf(id -> !isFrom(id, place));
        java.util.Collections.sort(others);
        for (String id : others) if (!MORE.containsKey(id) && isFrom(id, place)) names.add(id);
        for (String id : others) if (!names.contains(id)) names.add(id);
        return names;
    }

    private static PropAssets assetsFor(GamePanel gp, String id) {
        Variant v = VARIANTS.get(id);
        return ASSET_CACHE.computeIfAbsent(id,
            key -> new PropAssets(v.sheetPath(), v.cellCount(), gp.tileSize * v.sizeInTiles(), MORE.containsKey(id) ? MORE.get(id).frames : 1));
    }

    /** Draw a still, whole picture of a variant fitted into a size x size box (map editor palette). */
    public static void drawIcon(GdxRenderer g2, GamePanel gp, String id, int x, int y, int size) {
        PropAssets a = assetsFor(gp, id);
        if (a.shadow == null) return;
        float k = size / (float) Math.max(a.shadow.getWidth(), a.shadow.getHeight());
        drawFitted(g2, a.shadow, x, y, k);
        drawFitted(g2, a.trunk, x, y, k);
        for (Sprite layer : a.canopyLayers) drawFitted(g2, layer, x, y, k);
        if (a.canopyBands != null) {
            for (int b = 0; b < a.canopyBands.length; b++) {
                drawFitted(g2, a.canopyBands[b], x, y + a.canopyBandY[b] * k, k);
            }
        }
    }

    /** One sprite of a prop and the world position of its corner. */
    public interface Piece { void at(Sprite s, float worldX, float worldY); }

    /** The colour of the leaves the wind takes from it, or null if it has none. */
    public Color leafColor() {
        if (more != null) return more.leaf;
        if (ROCKS.containsKey(variantId)) return null;
        return switch (variantId) {
            case "Statue" -> null;
            case "Yellow" -> YELLOW_LEAF;
            case "Pin" -> PINE_LEAF;
            case "Glow", "Glow2" -> GLOW_LEAF;
            default -> GREEN_LEAF;
        };
    }

    private static final Color GREEN_LEAF = new Color(104, 152, 66), YELLOW_LEAF = new Color(226, 178, 70),
            PINE_LEAF = new Color(62, 108, 74), GLOW_LEAF = new Color(120, 190, 190);

    /** Everything this prop is made of, standing still, from back to front. */
    public void eachPiece(Piece out) {
        int size = gp.tileSize * variant.sizeInTiles();
        if (assets.shadow != null) out.at(assets.shadow, anchorX(size), anchorY(size));
        eachStandingPiece(out);
    }

    /** The same without the shadow on the ground. */
    public void eachStandingPiece(Piece out) {
        int size = gp.tileSize * variant.sizeInTiles();
        int x = anchorX(size), y = anchorY(size);
        if (assets.trunk != null) out.at(assets.trunk, x, y);
        for (Sprite layer : assets.canopyLayers) if (layer != null) out.at(layer, x, y);
        if (assets.canopyBands == null) return;
        for (int b = 0; b < assets.canopyBands.length; b++) out.at(assets.canopyBands[b], x, y + assets.canopyBandY[b]);
    }

    /** Side of the square a variant fills in the world, in screen pixels. */
    public static int worldSize(GamePanel gp, String id) { return gp.tileSize * VARIANTS.get(id).sizeInTiles(); }

    @Override
    public gfx.geom.Rect artBounds() {
        return artOf(gp, variantId, worldX, worldY);
    }

    /** About what its picture covers when it stands on the tile at (x, y), in world pixels. */
    public static gfx.geom.Rect artOf(GamePanel gp, String id, int x, int y) {
        Variant v = VARIANTS.get(id);
        int size = gp.tileSize * v.sizeInTiles(), up = Math.round(gp.tileSize * v.high());
        return new gfx.geom.Rect(x - (size - gp.tileSize) / 2 + size / 8, y + gp.tileSize - up + up / 16, size * 3 / 4, up * 15 / 16);
    }

    private static void drawFitted(GdxRenderer g2, Sprite s, float x, float y, float k) {
        if (s != null) g2.drawImage(s, x, y, s.getWidth() * k, s.getHeight() * k);
    }

    private static final class PropAssets {
        private static final int CANOPY_BANDS = 3;
        private static final int PIXEL_SCALE = 2;

        final Sprite[] canopyLayers; // whole-piece layers (used when there are 2+ canopy cells)
        final Sprite[] canopyBands;  // sliced bands of the single canopy cell (used when there's 1)
        final int[] canopyBandY;     // cumulative top-Y of each band, parallel to canopyBands
        final Sprite trunk;          // null if the sheet has no trunk cell (fewer than 2 cells)
        final Sprite shadow;         // null if the sheet has no shadow cell (empty sheet)

        Sprite[] frames = { };       // when it moves by itself: all its pictures; the trunk is the first of them

        PropAssets(String path, int cellCount, int drawSize, int moves) {
            Sprite sheet = ResourceCache.loadImageIfPresent(path);
            if (sheet == null) {
                canopyLayers = new Sprite[0];
                canopyBands = null;
                canopyBandY = null;
                trunk = null;
                shadow = null;
                return;
            }
            int cellH = sheet.getHeight();
            int n = Math.max(1, cellCount);
            int cellW = sheet.getWidth() / n;
            int drawH = snap(cellH * drawSize / cellW);

            int shadowIdx = n - 1;
            int trunkIdx = n - 1 - moves; // -1 (absent) if the sheet is shadow-only

            shadow = scaledCell(sheet, shadowIdx, cellW, cellH, drawSize, drawH);
            trunk = (trunkIdx >= 0) ? scaledCell(sheet, trunkIdx, cellW, cellH, drawSize, drawH) : null;

            if (moves > 1) {
                frames = new Sprite[moves];
                for (int i = 0; i < moves; i++) frames[i] = i == 0 ? trunk : scaledCell(sheet, trunkIdx + i, cellW, cellH, drawSize, drawH);
            }

            int canopyCount = Math.max(0, trunkIdx); // cells [0, trunkIdx)
            if (canopyCount == 1) {
                canopyLayers = new Sprite[0];
                Sprite canopyCell = sheet.getSubimage(0, 0, cellW, cellH);
                canopyBands = new Sprite[CANOPY_BANDS];
                canopyBandY = new int[CANOPY_BANDS];
                // Cut on whole ART-pixel rows, never mid-pixel. Art pixels are PIXEL_SCALE native px
                // tall but the grid is not always aligned to y=0 (Tree.png's rows start at y=1), so
                // detect the phase from the pixels. When the rows don't divide by 3, spread the
                // leftover so bands are as equal as possible (e.g. 100 -> 33/34/33): remainder 1 goes
                // to the middle band, remainder 2 to the outer two.
                int phase = detectRowPhase(canopyCell, cellW, cellH);
                int totalRows = (cellH - phase) / PIXEL_SCALE;
                int baseRows = totalRows / CANOPY_BANDS;
                int rem = totalRows % CANOPY_BANDS;
                int[] rows = { baseRows, baseRows, baseRows };
                if (rem == 1) { rows[1]++; }
                else if (rem == 2) { rows[0]++; rows[2]++; }
                int[] nativeCut = new int[CANOPY_BANDS + 1];
                nativeCut[1] = phase + rows[0] * PIXEL_SCALE;
                nativeCut[2] = nativeCut[1] + rows[1] * PIXEL_SCALE;
                nativeCut[CANOPY_BANDS] = cellH; // last band takes whatever remains
                // Screen cuts are rounded from the exact scale (no snapping to even px), so each band
                // keeps the same scale as the whole sprite, error under half a pixel per cut.
                int prevScreen = 0;
                for (int b = 0; b < CANOPY_BANDS; b++) {
                    int y0 = nativeCut[b];
                    int y1 = nativeCut[b + 1];
                    int screenCut = (b == CANOPY_BANDS - 1) ? drawH : Math.round(y1 * (float) drawH / cellH);
                    int scaledBandH = screenCut - prevScreen;
                    Sprite nativeBand = canopyCell.getSubimage(0, y0, cellW, y1 - y0);
                    canopyBands[b] = UtilityTool.scaleImage(nativeBand, drawSize, scaledBandH);
                    canopyBandY[b] = prevScreen;
                    prevScreen = screenCut;
                }
            } else {
                canopyBands = null;
                canopyBandY = null;
                canopyLayers = new Sprite[canopyCount];
                for (int i = 0; i < canopyCount; i++) {
                    canopyLayers[i] = scaledCell(sheet, i, cellW, cellH, drawSize, drawH);
                }
            }
        }

        private boolean[][] filled;

        /** Which squares of the picture, this many screen pixels wide, are covered by more than the half. */
        boolean[][] filled(int cell) {
            if (filled != null) return filled;
            if (shadow == null) return filled = new boolean[1][1];
            boolean[][] out = new boolean[Math.max(1, shadow.getWidth() / cell)][Math.max(1, shadow.getHeight() / cell)];
            java.util.List<Sprite> parts = new java.util.ArrayList<>(java.util.Arrays.asList(canopyLayers));
            if (trunk != null) parts.add(trunk);
            Sprite.beginPixelBatch();
            try {
                for (Sprite s : parts) if (s != null) {
                    float k = s.nativeWidth() / (float) s.getWidth();
                    for (int c = 0; c < out.length; c++) for (int r = 0; r < out[0].length; r++) {
                        int n = 0;
                        for (int i = 0; i < 9; i++) {
                            int px = (int) ((c + (i % 3 + 0.5f) / 3f) * cell * k), py = (int) ((r + (i / 3 + 0.5f) / 3f) * cell * k);
                            if (px < s.nativeWidth() && py < s.nativeHeight() && s.getRGB(px, py) >>> 24 > 128) n++;
                        }
                        out[c][r] |= n > 4;
                    }
                }
            } finally {
                Sprite.endPixelBatch();
            }
            return filled = out;
        }

        /** 0 or 1: which parity of native y rows the art-pixel row boundaries fall on. */
        private static int detectRowPhase(Sprite cell, int cellW, int cellH) {
            int[] votes = new int[2];
            Sprite.beginPixelBatch();
            try {
                for (int x = 0; x < cellW; x += PIXEL_SCALE) {
                    int prev = cell.getRGB(x, 0);
                    for (int y = 1; y < cellH; y++) {
                        int cur = cell.getRGB(x, y);
                        if (cur != prev) votes[y % PIXEL_SCALE]++;
                        prev = cur;
                    }
                }
            } finally {
                Sprite.endPixelBatch();
            }
            return votes[1] > votes[0] ? 1 : 0;
        }

        private static Sprite scaledCell(Sprite sheet, int idx, int cellW, int cellH, int drawW, int drawH) {
            return UtilityTool.scaleImage(sheet.getSubimage(idx * cellW, 0, cellW, cellH), drawW, drawH);
        }

        /** Round to the nearest multiple of PIXEL_SCALE so every cut/scale lands on a whole source pixel. */
        private static int snap(int value) {
            return Math.round(value / (float) PIXEL_SCALE) * PIXEL_SCALE;
        }
    }

    private static final Map<String, PropAssets> ASSET_CACHE = new HashMap<>();

    private final PropAssets assets;
    private final Variant variant;
    private final String variantId;
    private final More more;       // null for the older ones
    private float seen = 1f;       // less while the hero is behind it

    private static final int MAX_FRUITS_PER_TREE = 4;
    private static final int MIN_FRUITS_PER_TREE = 3;
    private final int maxFruits;
    private int fruitsDropped = 0;

    // Per-instance random starting point in the sway cycle (seeded from tile position, see ctor).
    private final float phaseSeed;
    // Radians/second, NOT radians/tick: the sway is driven by wall-clock time at draw time (see
    // drawPhase()) instead of the fixed 60Hz update() tick, so it stays perfectly smooth even when65
    // the monitor refresh rate isn't a clean multiple of 60, a fixed-tick phase only changes 60
    // times/sec, which on a 75/144/165Hz display redraws the same position for several frames in a
    // row before jumping, reading as stepped motion no matter how smooth the easing curve is.
    private final float swaySpeedPerSecond;
    private final float swayPixels;
    private final float swayParityFlip;

    public IT_Prop(GamePanel gp, int col, int row) {
        this(gp, col, row, DEFAULT_VARIANT);
    }

    public IT_Prop(GamePanel gp, int col, int row, String variantIdArg) {
        super(gp, col, row);
        collision = true; // Coliziune

        String id = (variantIdArg == null || variantIdArg.isBlank() || !VARIANTS.containsKey(variantIdArg))
                ? DEFAULT_VARIANT : variantIdArg;
        variantId = id;
        variant = VARIANTS.get(id);
        more = MORE.get(id);
        assets = assetsFor(gp, id);
        if (variant.hitboxWidth() <= 0) collision = false;

        int hitboxW = Math.round(gp.tileSize * variant.hitboxWidth());
        int hitboxH = Math.round(gp.tileSize * variant.hitboxHeight());
        solidArea.width = hitboxW;
        solidArea.height = hitboxH;
        solidArea.x = (gp.tileSize - hitboxW) / 2 + Math.round(gp.tileSize * variant.hitboxOffsetX());
        solidArea.y = gp.tileSize - hitboxH + Math.round(gp.tileSize * variant.hitboxOffsetY());
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;


        int hash = (col * 928371 + row * 68273 + 12345);
        hash ^= (hash >>> 15);

        phaseSeed = (hash & 0xFF) * 0.0245f;
        float swaySpeedPerTick = 0.03f + ((hash >>> 8) % 21 - 10) * 0.00045f; // 0.03 +/- 0.0045 (slow, gentle sway)
        swaySpeedPerSecond = swaySpeedPerTick * TARGET_UPS_FOR_SWAY;

        float swayPixelsNative = variant.swayPixels() + ((hash >>> 16) % 21 - 10) * 0.02f; // +/- 0.2px
        swayPixels = (float) (swayPixelsNative * SWAY_AMPLITUDE_BOOST * gp.scale);
        swayParityFlip = (hash & 1) == 0 ? 1f : -1f;

        int fruitRange = MAX_FRUITS_PER_TREE - MIN_FRUITS_PER_TREE + 1;
        maxFruits = MIN_FRUITS_PER_TREE + ((hash >>> 24) % fruitRange);
    }

    // Matches GamePanel.TARGET_UPS (the fixed simulation rate the old per-tick swaySpeed was tuned
    // against) so converting to radians/second preserves the exact same sway speed as before.
    private static final float TARGET_UPS_FOR_SWAY = 60f;
    // Swing multiplier (1.0 = original amplitude).
    private static final float SWAY_AMPLITUDE_BOOST = 1.0f;

    /** Wall-clock phase at draw time, see the swaySpeedPerSecond field doc for why. */
    private float drawPhase() {
        // Compute in double from a small, start-relative time. nanoTime() is ~1e15, and converting
        // it (or its seconds value) to float leaves only ~24 bits of precision, i.e. the phase
        // would advance in steps of tens of milliseconds, which is visible as stuttering sway.
        double seconds = (System.nanoTime() - SWAY_EPOCH_NANOS) * 1e-9;
        return (float) (phaseSeed + seconds * swaySpeedPerSecond);
    }

    @Override
    public void update() {
        super.update();
        if (more == null) return;
        if (more.foot2 != null && other == null) placeOther();
        if (!more.clear) return;
        float to = hidesHero() ? 0.45f : 1f;
        seen = Math.abs(to - seen) < 0.02f ? to : seen + (to - seen) * 0.13f;
    }

    private Foot other;

    private void placeOther() {
        for (int i = 0; i < gp.iTile.length; i++) if (gp.iTile[i] == null) {
            gp.iTile[i] = other = new Foot(gp, worldX / gp.tileSize, worldY / gp.tileSize, this);
            return;
        }
    }

    /** The other foot of an arch. One does not see it, for it is in the picture of the first, but it stands in the way like that one. */
    private static final class Foot extends interactiveTile {
        private final IT_Prop first;

        Foot(GamePanel gp, int col, int row, IT_Prop first) {
            super(gp, col, row);
            this.first = first;
            worldX = first.worldX;
            worldY = first.worldY;
            float[] f = first.more.foot2;
            int w = Math.round(gp.tileSize * f[0]), h = Math.round(gp.tileSize * f[1]);
            solidArea.setBounds((gp.tileSize - w) / 2 + Math.round(gp.tileSize * f[2]), gp.tileSize - h + Math.round(gp.tileSize * f[3]), w, h);
            solidAreaDefaultX = solidArea.x;
            solidAreaDefaultY = solidArea.y;
            collision = true;
        }

        @Override public void update() {
            if (gp.ticks() % 20 != 0) return;
            int mine = -1;
            for (int i = 0; i < gp.iTile.length; i++) {
                if (gp.iTile[i] == first) return;
                if (gp.iTile[i] == this) mine = i;
            }
            if (mine >= 0) gp.iTile[mine] = null;                  // somebody took the arch away
        }

        @Override public void draw(GdxRenderer g2) { }
        @Override public boolean isRooted() { return true; }
        @Override public boolean isCorrectItem(Entity entity) { return false; }
    }

    private boolean hidesHero() {
        gfx.geom.Rect feet = gp.player.ground();
        if (feet.y + feet.height >= worldY + solidArea.y + solidArea.height + depthSortYOffset) return false;
        int size = gp.tileSize * variant.sizeInTiles(), cell = gp.tileSize / 4, hidden = 0, x0 = anchorX(size), y0 = anchorY(size);
        boolean[][] full = assets.filled(cell);
        for (int a = 0; a < 3; a++) for (int b = 0; b < 4; b++) {   // twelve spots of the hero, from the hood to the knees
            int c = Math.floorDiv(gp.player.worldX + gp.tileSize / 4 + a * gp.tileSize / 4 - x0, cell), r = Math.floorDiv(gp.player.worldY + b * gp.tileSize / 4 - y0, cell);
            if (c >= 0 && r >= 0 && c < full.length && r < full[0].length && full[c][r]) hidden++;
        }
        return hidden >= 6;
    }

    public void addLight(environment.Lightning l) {
        if (more == null || more.glow == null || !gp.isEntityInViewport(this, Math.round(gp.tileSize * (more.glowSize + 1)))) return;
        l.addLight(worldX + gp.tileSize / 2, worldY + gp.tileSize - Math.round(gp.tileSize * more.glowUp), Math.round(gp.tileSize * more.glowSize), more.glow,
            0.30f + 0.05f * (float) Math.sin(gp.ticks() / 37.0 + phaseSeed));
    }

    private static final long SWAY_EPOCH_NANOS = System.nanoTime();

    private int anchorX(int drawSize) { return worldX - (drawSize - gp.tileSize) / 2; }
    private int anchorY(int drawSize) { return worldY + gp.tileSize - Math.round(gp.tileSize * variant.high()); }
    private int screenX(int drawSize) { return anchorX(drawSize) - gp.getCamWorldX() + gp.player.screenX; }
    private int screenY(int drawSize) { return anchorY(drawSize) - gp.getCamWorldY() + gp.player.screenY; }

    private boolean offscreen(int drawSize) {
        int ax = anchorX(drawSize), ay = anchorY(drawSize);
        int room = gp.tileSize / 2; // for the wind, a shaking screen and the zoom while talking
        int height = assets.shadow == null ? drawSize : Math.max(drawSize, assets.shadow.getHeight()); // often taller than wide
        return ax + drawSize + room <= gp.getCamWorldX() - gp.player.screenX ||
               ax - room >= gp.getCamWorldX() + (gp.screenWidth - gp.player.screenX) ||
               ay + height + room <= gp.getCamWorldY() - gp.player.screenY ||
               ay - room >= gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY);
    }

    @Override
    public boolean castsShadow() { return true; }


    // A plain sine's velocity peaks at the zero-crossing and drops to zero at the extremes, which
    // reads as "hold at the end, then dart through the middle" instead of a continuous slide.
    // Re-mapping the PHASE through a smoothstep (not the output) flattens the middle crossing and
    // spreads the motion evenly across the swing instead, so the branch glides from side to side at
    // a steadier speed and only truly eases right at the two extremes where it turns around.
    private static float ease(double radians) {
        double twoPi = Math.PI * 2;
        double cycle = radians / twoPi;
        double frac = cycle - Math.floor(cycle);       // 0..1 position in the cycle
        float t = (float) (frac * 2.0);                 // 0..2, two half-swings per cycle
        boolean secondHalf = t >= 1f;
        float local = secondHalf ? t - 1f : t;          // 0..1 within this half-swing
        float smooth = local * local * (3f - 2f * local); // smoothstep: steady mid, easing at ends
        float half = smooth * 2f - 1f;                  // -1..1 across this half-swing
        return secondHalf ? -half : half;
    }

    private float canopySwayOffset(int layerIndex) {
        float layerPhase = drawPhase() + layerIndex * 1.7f;
        float speedMul = 1f + (layerIndex % 3) * 0.15f; // 1.0, 1.15, 1.3, 1.0, ...
        float swayDir = ((layerIndex % 2 == 0) ? 1f : -1f) * swayParityFlip;
        return ease(layerPhase * speedMul) * swayPixels * swayDir + windPush(0.4f + layerIndex % 2 * 0.3f);
    }

    @Override
    public void drawOccluder(GdxRenderer g2) {
        int drawSize = gp.tileSize * variant.sizeInTiles();
        if (offscreen(drawSize)) return;
        int screenX = screenX(drawSize);
        int screenY = screenY(drawSize);
        if (assets.trunk != null) {
            g2.drawImageTinted(assets.trunk, screenX, screenY, assets.trunk.getWidth(), assets.trunk.getHeight(), gfx.Color.BLACK, 1f);
        }
        if (assets.canopyBands != null) {
            drawCanopyBandsOccluder(g2, screenX, screenY);
        } else {
            for (int i = 0; i < assets.canopyLayers.length; i++) {
                if (assets.canopyLayers[i] == null) continue;
                int offset = Math.round(canopySwayOffset(i));
                Sprite layer = assets.canopyLayers[i];
                g2.drawImageTinted(layer, screenX + offset, screenY, layer.getWidth(), layer.getHeight(), gfx.Color.BLACK, 1f);
            }
        }
    }

    private void drawCanopyBandsOccluder(GdxRenderer g2, int screenX, int screenY) {
        for (int b = assets.canopyBands.length - 1; b >= 0; b--) {
            Sprite band = assets.canopyBands[b];
            if (band == null) continue;
            int offset = Math.round(bandSwayOffset(b));
            g2.drawImageTinted(band, screenX + offset, screenY + assets.canopyBandY[b], band.getWidth(), band.getHeight(), gfx.Color.BLACK, 1f);
        }
    }


    /** It grows here: below a high bridge, never on it. */
    @Override public boolean isRooted() { return true; }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (assets.shadow == null) return;
        int drawSize = gp.tileSize * variant.sizeInTiles();
        if (offscreen(drawSize)) return;
        g2.drawImage(assets.shadow, screenX(drawSize), screenY(drawSize), assets.shadow.getWidth(), assets.shadow.getHeight());
    }

    @Override
    public void draw(GdxRenderer g2) {
        int drawSize = gp.tileSize * variant.sizeInTiles();
        if (offscreen(drawSize)) return;

        int screenX = screenX(drawSize);
        int screenY = screenY(drawSize);
        float was = g2.getAlpha();
        if (gp.gameState == GamePanel.playState && !gp.mapEditor.isActive()) g2.setAlpha(was * seen);

        if (assets.trunk != null) {
            if (more != null && more.roof) drawLeaning(g2, screenX, screenY);
            else {
                Sprite now = assets.frames.length == 0 ? assets.trunk : assets.frames[Math.floorMod(gp.ticks() / 9 + worldX / gp.tileSize, assets.frames.length)];
                g2.drawImage(now, screenX, screenY, now.getWidth(), now.getHeight());
            }
        }

        if (assets.canopyBands != null) {
            withSharpBilinear(g2, assets.canopyBands[0], () -> drawCanopyBands(g2, screenX, screenY));
        } else if (assets.canopyLayers.length > 0) {
            withSharpBilinear(g2, assets.canopyLayers[0], () -> {
                for (int i = 0; i < assets.canopyLayers.length; i++) {
                    if (assets.canopyLayers[i] == null) continue;
                    Sprite layer = assets.canopyLayers[i];
                    g2.drawImage(layer, screenX + canopySwayOffset(i), screenY, layer.getWidth(), layer.getHeight());
                }
            });
        }
        g2.setAlpha(was);
    }

    /** In strips of four art pixels: the higher, the further it leans away from the middle of the screen. */
    private void drawLeaning(GdxRenderer g2, int x, int y) {
        Sprite s = assets.trunk;
        int rows = s.nativeHeight(), strip = 8;
        float k = s.getHeight() / (float) rows;
        int foot = worldY + solidArea.y + solidArea.height - gp.getCamWorldY() + gp.player.screenY - y;
        for (int r = 0; r < rows; r += strip) {
            int n = Math.min(strip, rows - r), up = Math.max(0, foot - Math.round((r + n) * k));
            g2.drawImageRows(s, r, n, x + Overhead.aside(gp, worldX + gp.tileSize / 2, up), y + r * k, s.getWidth(), n * k, null, 1f);
        }
    }

    /** The wind of a rain shower pushes the canopy, the higher the further (0 = top, 1 = bottom). */
    private float windPush(float down) {
        if (leafColor() == null) return 0f;
        return gp.weather.lean(worldX, worldY - gp.tileSize * 2) * (3.2f - 2.2f * down) * (float) gp.scale;
    }

    private float bandSwayOffset(int b) {
        float swayDir = ((b % 2 == 0) ? 1f : -1f) * swayParityFlip;
        return ease(drawPhase()) * swayPixels * swayDir + windPush(b / 2f);
    }

    // Sub-pixel offsets (smooth slide). Bands are cut at exact scaled boundaries on the art grid, so
    // they butt together with no overlap/stretch needed.
    private void drawCanopyBands(GdxRenderer g2, int screenX, int screenY) {
        for (int b = assets.canopyBands.length - 1; b >= 0; b--) {
            Sprite band = assets.canopyBands[b];
            if (band == null) continue;
            g2.drawImage(band, screenX + bandSwayOffset(b), (float) (screenY + assets.canopyBandY[b]),
                         (float) band.getWidth(), (float) band.getHeight());
        }
    }

    /**
     * Draws with a "sharp bilinear" sample: texel interiors stay crisp and colours only blend across
     * ~1 screen pixel at texel edges, so sub-pixel sway slides smoothly without the whole sprite
     * going soft. The batch defers GPU work, so the filter/shader must be active when the batch is
     * flushed, hence the flushes around the draw calls.
     */
    private static void withSharpBilinear(GdxRenderer g2, Sprite anyCanopySprite, Runnable drawCalls) {
        if (anyCanopySprite == null) { drawCalls.run(); return; }
        com.badlogic.gdx.graphics.Texture tex = anyCanopySprite.texture();
        g2.flush();
        tex.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Linear,
                      com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
        com.badlogic.gdx.graphics.glutils.ShaderProgram sp = sharpShader();
        float k = Math.max(1f, anyCanopySprite.getWidth() / (float) Math.max(1, anyCanopySprite.nativeWidth()));
        boolean shaded = sp != null;
        if (shaded) {
            g2.useShader(sp, u -> {
                u.setUniformf("u_texSize", tex.getWidth(), tex.getHeight());
                u.setUniformf("u_k", k);
            });
        }
        try {
            drawCalls.run();
            if (shaded) g2.clearShader(); else g2.flush();
        } finally {
            tex.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest,
                          com.badlogic.gdx.graphics.Texture.TextureFilter.Nearest);
        }
    }

    private static com.badlogic.gdx.graphics.glutils.ShaderProgram sharpShader;
    private static boolean sharpShaderFailed;

    private static com.badlogic.gdx.graphics.glutils.ShaderProgram sharpShader() {
        if (sharpShader != null || sharpShaderFailed) return sharpShader;
        String vert =
            "attribute vec4 a_position;\n" +
            "attribute vec4 a_color;\n" +
            "attribute vec2 a_texCoord0;\n" +
            "uniform mat4 u_projTrans;\n" +
            "varying vec4 v_color;\n" +
            "varying vec2 v_texCoords;\n" +
            "void main() {\n" +
            "  v_color = a_color;\n" +
            "  v_texCoords = a_texCoord0;\n" +
            "  gl_Position = u_projTrans * a_position;\n" +
            "}\n";
        String frag =
            "#ifdef GL_ES\nprecision mediump float;\n#endif\n" +
            "varying vec4 v_color;\n" +
            "varying vec2 v_texCoords;\n" +
            "uniform sampler2D u_texture;\n" +
            "uniform vec2 u_texSize;\n" +
            "uniform float u_k;\n" +
            "void main() {\n" +
            "  vec2 t = v_texCoords * u_texSize;\n" +
            "  vec2 d = fract(t) - 0.5;\n" +
            "  float r = 0.5 - 0.5 / u_k;\n" +
            "  vec2 off = (d - clamp(d, -r, r)) * u_k;\n" +
            "  vec2 uv = (floor(t) + 0.5 + off) / u_texSize;\n" +
            "  gl_FragColor = v_color * texture2D(u_texture, uv);\n" +
            "}\n";
        com.badlogic.gdx.graphics.glutils.ShaderProgram sp =
            new com.badlogic.gdx.graphics.glutils.ShaderProgram(vert, frag);
        if (!sp.isCompiled()) {
            System.out.println("[IT_Prop] sharp-bilinear shader failed: " + sp.getLog());
            sharpShaderFailed = true;
            return null;
        }
        sharpShader = sp;
        return sp;
    }

    @Override
    public boolean isCorrectItem(Entity entity) {
        return false;
    }

    private int birdsGone = -10000;

    /** An arrow stays in it: leaves come down, a fruit, or birds fly up. */
    public void shotAt() {
        gp.weather.shakeLeaves(this, 5 + (int) (Math.random() * 4));
        gp.playSE(audio.SFX.HIT_PLANT, 0.5f, 0.9f);
        onAttackHit(gp.player);
        boolean dark = gp.eManager != null && gp.eManager.dayState >= 2;
        if (dark || gp.ticks() - birdsGone < 60 * 60 || Math.random() > 0.35) return;
        birdsGone = gp.ticks();
        int size = gp.tileSize * variant.sizeInTiles();
        entity.Bird.flyUp(gp, worldX + gp.tileSize / 2, worldY + gp.tileSize, size * 3 / 5);
    }

    /** Fruit-variant trees pop a fruit loose on each hit, up to a per-tree cap, without being
 * destroyed (destructible stays false, see class doc for why props never break). Reuses
     *  interactiveTile's invincible/invincibleCounter as a simple per-swing cooldown. */
    @Override
    public void onAttackHit(Entity player) {
        if (!"Fruit".equals(variantId) || invincible || fruitsDropped >= maxFruits) return;
        invincible = true;
        invincibleCounter = 0;
        fruitsDropped++;

        // Canopy occupies roughly the top portion of the tree's full draw height, trunk/base the
        // bottom ~1 tile, so the fall should visually start about (sizeInTiles - 1) tiles above the
        // landing spot, putting its origin up in the leaves rather than at the trunk.
        float canopyFallHeight = Math.max(1f, variant.sizeInTiles() - 1);

        // Fixed left / middle / right pattern (cycling if a tree drops more than 3), so each hit
        // visibly comes from a different part of the canopy instead of clustering together. The
        // launch origin (where the fall starts, up in the leaves) and the landing spot (beside the
        // trunk once it's down) both use the same side, so the whole fall reads as one path.
        int patternIdx = (fruitsDropped - 1) % 3; // 0 = left, 1 = middle, 2 = right
        float canopyHalfWidth = Math.max(0.5f, (variant.sizeInTiles() - 1) / 2f);
        float[] launchSideMul = { -1f, 0f, 1f };
        float launchOriginXTiles = launchSideMul[patternIdx] * canopyHalfWidth * 0.7f;

        // The trunk hitbox spans roughly -0.25..1.25 tiles from worldX (1.5-tile-wide, centered).
        // Left/right land clearly beside it with margin; middle lands just past its bottom edge
        // (still centered) rather than on the trunk art itself.
        float[] landOffsetX = { -1.1f, 0f, 1.6f };
        float[] landOffsetY = { 0.15f, 0.4f, 0.15f };

        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] == null) {
                object.OBJ_Fruit fruit = new object.OBJ_Fruit(gp, canopyFallHeight, launchOriginXTiles);
                fruit.worldX = worldX + gp.tileSize / 2 - fruit.solidArea.width / 2 - fruit.solidArea.x
                        + Math.round(landOffsetX[patternIdx] * gp.tileSize);
                fruit.worldY = worldY + gp.tileSize + Math.round(landOffsetY[patternIdx] * gp.tileSize)
                        - fruit.solidArea.height - fruit.solidArea.y;
                gp.obj[i] = fruit;
                break;
            }
        }
    }
}
