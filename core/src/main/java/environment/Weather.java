package environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import audio.SFX;
import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import tile.IT_Prop;

/**
 * Rain, storms and snow, all in whole art pixels. Every drop has a place where it lands: there it
 * splashes on the ground, bounces off a roof or makes a ring on water. No minute of rain is like the
 * other: it changes between the {@link Mood}s, falls in curtains, and gusts of wind run across the land
 * that bend the drops, the trees and the grass, and carry leaves and spray along. What falls when is decided in {@link EnvironmentManager}.
 */
public final class Weather {

    private static final int FALL = 150;           // art pixels a drop is seen falling
    private static final int MARGIN = 48;          // art pixels around the view where it rains too
    private static final int MAX_DROPS = 2000, MAX_SPLASHES = 1200, MAX_FLAKES = 400;

    /** Far, middle and near drops: art pixels per tick, length, alpha. */
    private static final float[] SPEED = {7f, 9f, 11f}, ALPHA = {0.55f, 0.80f, 1f};
    private static final int[] LENGTH = {7, 11, 15};
    private static final Color[] DROP = {new Color(176, 206, 236), new Color(204, 228, 250), new Color(236, 247, 255)};
    private static final Color SPLASH = new Color(236, 247, 255), RING = new Color(206, 234, 244);
    private static final Color FLAKE = new Color(240, 245, 255);
    private static final Color RAIN_TINT = new Color(40, 80, 160), SNOW_TINT = new Color(180, 210, 240), FLASH = new Color(205, 220, 255);

    private static final String[][] GROUND_FRAMES = {
        {"#"},
        {".#.", "#.#"},
        {"#...#", ".....", ".#.#."},
        {"#.....#", ".......", "......."}
    };
    private static final String[][] RING_FRAMES = {
        {"##"},
        {".##.", "#..#", ".##."},
        {"..####..", "##....##", "..####.."},
        {"...####...", "##......##", "#........#", "##......##", "...####..."},
        {"....####....", "..#......#..", "#..........#", "..#......#..", "....####...."}
    };
    private static final int GROUND_TICKS = 3, RING_TICKS = 5;

    /** How it rains for the next while: how much, how hard the wind blows, ticks between gusts, speed of the drops. */
    private enum Mood {
        DRIZZLE(0.30f, 0.00f, 0.10f, 900, 0.80f), STEADY(0.85f, 0.06f, 0.24f, 520, 1.00f),
        DOWNPOUR(1.65f, 0.08f, 0.28f, 420, 1.15f), WINDY(1.00f, 0.36f, 0.60f, 170, 1.08f);
        final float amount, calm, wild, speed;
        final int gustEvery;
        Mood(float amount, float calm, float wild, int gustEvery, float speed) {
            this.amount = amount;
            this.calm = calm;
            this.wild = wild;
            this.gustEvery = gustEvery;
            this.speed = speed;
        }
    }

    private static final class Drop { float x, y, slope, speed; int landY, kind, age; }
    private static final class Splash { int x, y, age; float drift; boolean ring, small, over; }
    /** A front of wind running over the map: {@code x} is where it is at the height {@code y}. */
    private static final class Gust { float x, y, speed, strength, width, travelled; }
    /** Something the wind carries: a leaf, or a line of spray if it has a length. */
    private static final class Blown { float x, y, speed, phase; int age, life, length; Color color; }

    // What the rain falls on, for each tile of the map.
    private static final byte OPEN = 0, GROUND = 1, WATER = 2, ROOF = 3;

    private final GamePanel gp;
    private final Random random = new Random();
    private final List<Drop> drops = new ArrayList<>();
    private final List<Splash> splashes = new ArrayList<>();
    private final List<Drop> spareDrops = new ArrayList<>();
    private final List<Splash> spareSplashes = new ArrayList<>();
    private float[] flakeX, flakeY, flakePhase;

    private byte[][] surface;

    private long ticks = 0;
    private Mood mood = Mood.STEADY;
    private int moodTicks = 0, gustIn = 200;
    private float amount = 0.85f, fallSpeed = 1f;   // these drift slowly towards the mood
    private float wind = -0.15f, windGoal = -0.15f; // sideways pixels for each one down; below 0 = to the left
    private float clouds = 0f;
    private final List<Gust> gusts = new ArrayList<>();
    private final List<Gust> breezes = new ArrayList<>(); // the same in dry weather, only plants feel them
    private int breezeIn = 60;
    private final List<Blown> blown = new ArrayList<>();
    private float due = 0f;                        // drops still to be made, with fractions

    private static final float[] FLICKER = {0.75f, 0.75f, 0.2f, 0.2f, 1f, 1f, 0.7f, 0.5f, 0.5f, 0.25f, 0.25f, 0.1f};
    private int flash = -1, nextFlash = 240, thunderIn = -1;
    private float near = 1f;                       // how close the lightning was, 0..1
    private float outside = 0f, inside = 0f, howl = 0f; // loudness of the rain, of the rain from indoors, of the wind

    public Weather(GamePanel gp) {
        this.gp = gp;
    }

    // --- the map ---

    /** A map was loaded: see where water, ground and roofs are. A map where it rains is wet at once. */
    public void mapLoaded() {
        recycle(drops, spareDrops);
        recycle(splashes, spareSplashes);
        gusts.clear();
        breezes.clear();
        blown.clear();
        moodTicks = 0;
        surface = null;
        flakeX = null;
        flash = thunderIn = -1;
    }

    /** The editor has painted: see where the water is again when somebody asks. */
    public void groundChanged() {
        surface = null;
        gp.shoreline.forget();
    }

    private static <T> void recycle(List<T> used, List<T> spare) { spare.addAll(used); used.clear(); }

    private void readMap() {
        int cols = gp.maxWorldCol, rows = gp.maxWorldRow;
        surface = new byte[cols][rows];
        tile.TileManager tm = gp.tileM;
        for (int l = 0; l < tm.mapLayers.size(); l++) {
            int[][] layer = tm.mapLayers.get(l);
            String name = l < tm.layerNames.size() ? tm.layerNames.get(l).toLowerCase() : "";
            String bucket = l < tm.layerRenderBucket.size() ? tm.layerRenderBucket.get(l) : null;
            boolean high = "foreground".equals(bucket) || "depth".equals(bucket)
                    || l < tm.layerForeground.size() && tm.layerForeground.get(l)
                    || l < tm.layerDepthSort.size() && tm.layerDepthSort.get(l);
            boolean water = name.startsWith("water") && !name.contains("ground");
            for (int c = 0; c < cols && c < layer.length; c++) for (int r = 0; r < rows && r < layer[c].length; r++) {
                if (layer[c][r] == 0) continue;
                tile.Tile t = tm.getTileByGID(layer[c][r]);
                if (high || t != null && (t.foreground || t.depthSort)) surface[c][r] = ROOF;
                else if (water) { if (surface[c][r] == OPEN) surface[c][r] = WATER; }
                else if (surface[c][r] != ROOF) surface[c][r] = GROUND;
            }
        }
    }

    /** Open water, with no bridge, boat or shore on it. */
    public boolean isWater(int col, int row) { return surface(col, row) == WATER; }
    /** Ground or a roof lies there, whatever is below. */
    public boolean isCovered(int col, int row) { int s = surface(col, row); return s == GROUND || s == ROOF; }

    /** Something tall is drawn there, over whoever stands behind it. */
    public boolean isBehindSomething(int col, int row) { return surface(col, row) == ROOF; }

    private int surface(int col, int row) {
        if (surface == null) readMap();
        return col < 0 || row < 0 || col >= surface.length || row >= surface[0].length ? OPEN : surface[col][row];
    }

    static int hash(int c, int r) {
        int h = c * 374761393 + r * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return (h ^ h >>> 16) & 0x7fffffff;
    }

    /** Soft random hills, 0..1. */
    static float noise(float x, float y) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        float u = smooth(x - i), v = smooth(y - j);
        float a = hash(i, j) % 1024 / 1023f, b = hash(i + 1, j) % 1024 / 1023f;
        float c = hash(i, j + 1) % 1024 / 1023f, d = hash(i + 1, j + 1) % 1024 / 1023f;
        return (a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v;
    }

    private static float smooth(float v) { v = Math.max(0f, Math.min(1f, v)); return v * v * (3 - 2 * v); }

    private int px() { return Math.max(1, (int) Math.round(gp.scale)); }

    // --- each tick ---

    private boolean rains() { int w = gp.eManager.weatherState; return w == EnvironmentManager.WEATHER_RAIN || w == EnvironmentManager.WEATHER_STORM; }
    private boolean storms() { return gp.eManager.weatherState == EnvironmentManager.WEATHER_STORM; }
    private float strength() { return gp.eManager.weatherState == EnvironmentManager.WEATHER_CLEAR ? 0f : gp.eManager.weatherIntensity; }

    public void update() {
        if (gp.eManager == null || gp.player == null) return;
        ticks++;
        boolean rain = rains();
        float strength = strength();
        if (rain && surface == null) readMap();

        int px = px(), left = Math.floorDiv(gp.viewLeft(), px), top = Math.floorDiv(gp.viewTop(), px);
        int w = gp.screenWidth / px, h = gp.screenHeight / px;
        updateWind(rain && strength > 0.2f, left, top, w, h);
        updateBreeze(!rain && inOpenAir(), left, top, w, h);
        if (rain && strength > 0.01f) {
            // As many for each part of the view, however large it is.
            float area = (w + MARGIN * 2) * (h + MARGIN + FALL) / 100000f;
            due += area * strength * amount * 13f * (gp.currentFPS > 0 && gp.currentFPS < 40 ? 0.5f : 1f);
            for (; due >= 1f; due--) {
                Drop d = drops.size() < MAX_DROPS ? newDrop(left, top, w, h) : null;
                if (d != null) drops.add(d);
            }
        }
        for (int i = drops.size() - 1; i >= 0; i--) {
            Drop d = drops.get(i);
            float v = SPEED[d.kind] * d.speed;
            d.slope += (windAt(d.x, d.y) - d.slope) * 0.14f; // a gust bends it on its way
            d.y += v;
            d.x += v * d.slope;
            d.age++;
            if (d.y >= d.landY) {
                land(d, left, top, w, h);
                removeFast(drops, i);
                spareDrops.add(d);
            }
        }
        for (int i = splashes.size() - 1; i >= 0; i--) {
            Splash s = splashes.get(i);
            if (++s.age >= frames(s) * ticksEach(s)) { removeFast(splashes, i); spareSplashes.add(s); }
        }
        if (rain && strength > 0.3f && ticks % 7 == 0 && random.nextInt(3) > 0) { // some hit the head of the Heir
            splash((gp.player.worldX + gp.tileSize / 2) / px - 4 + random.nextInt(9), gp.player.worldY / px + 5 + random.nextInt(3), false, true, true);
        }
        if (gp.eManager.weatherState == EnvironmentManager.WEATHER_SNOW) updateSnow(strength);
        updateStorm(strength);
    }

    private static <T> void removeFast(List<T> list, int i) { // the order does not matter
        T last = list.remove(list.size() - 1);
        if (i < list.size()) list.set(i, last);
    }

    private Drop newDrop(int left, int top, int w, int h) {
        int landX = left - MARGIN + random.nextInt(w + MARGIN * 2), landY = top - MARGIN / 2 + random.nextInt(h + MARGIN / 2 + FALL);
        // It falls in curtains that pass over the land with the wind, and thickest where a gust blows.
        float here = windAt(landX, landY), gust = Math.abs(here - wind);
        float curtain = noise((landX + clouds * 2.2f) / 120f, landY / 170f);
        if (random.nextFloat() > 0.22f + 0.78f * smooth((curtain - 0.25f) / 0.5f) + gust * 1.5f) return null;
        Drop d = spareDrops.isEmpty() ? new Drop() : spareDrops.remove(spareDrops.size() - 1);
        float roll = random.nextFloat(), large = Math.min(0.5f, 0.08f + 0.22f * amount);
        d.kind = roll < large ? 2 : roll < large + 0.4f ? 1 : 0;
        d.slope = here;
        d.speed = fallSpeed * (0.9f + random.nextFloat() * 0.2f);
        d.landY = landY;
        d.y = landY - FALL - random.nextInt(8);
        d.x = landX - (landY - d.y) * here;
        d.age = 0;
        return d;
    }

    // --- the wind ---

    private void nextMood() {
        Mood before = mood;
        while (mood == before) mood = Mood.values()[random.nextInt(4)];
        if (storms() && mood != Mood.WINDY) mood = before == Mood.DOWNPOUR ? Mood.WINDY : Mood.DOWNPOUR;
        moodTicks = 480 + random.nextInt(720);
        float side = random.nextInt(4) == 0 ? -Math.signum(windGoal) : Math.signum(windGoal); // now and then it turns
        windGoal = side * (0.02f + mood.calm + random.nextFloat() * (mood.wild - mood.calm)) * (storms() ? 1.25f : 1f);
    }

    private void updateWind(boolean rain, int left, int top, int w, int h) {
        if (rain) {
            if (--moodTicks <= 0) nextMood();
            if (--gustIn <= 0) {
                gustIn = (int) (mood.gustEvery * (0.4f + random.nextFloat()) * (storms() ? 0.7f : 1f));
                Gust g = new Gust();
                float side = windGoal < 0 ? -1 : 1;
                g.width = 90 + random.nextFloat() * 190;
                g.strength = side * (0.22f + random.nextFloat() * 0.32f + (storms() ? 0.12f : 0f));
                g.speed = side * (2.6f + random.nextFloat() * 2.2f);
                g.x = side > 0 ? left - 150 : left + w + 150;
                g.y = top + h / 2f;
                gusts.add(g);
            }
        }
        wind += ((rain ? windGoal : 0f) - wind) * 0.008f;
        amount += (mood.amount * (storms() ? 1.35f : 1f) - amount) * 0.007f;
        fallSpeed += (mood.speed - fallSpeed) * 0.01f;
        clouds -= wind * 1.4f + (wind < 0 ? -0.05f : 0.05f); // a place in the sky, so it runs against the wind

        for (int i = gusts.size() - 1; i >= 0; i--) {
            Gust g = gusts.get(i);
            g.x += g.speed;
            g.travelled += Math.abs(g.speed);
            if (g.travelled > w + 700 + g.width) { gusts.remove(i); continue; }
            if (random.nextInt(3) == 0) blowSpray(g, top, h);
            if (random.nextInt(24) == 0) blowLeaf(left, top, w, h);
        }
        for (int i = blown.size() - 1; i >= 0; i--) {
            Blown b = blown.get(i);
            if (b.length > 0) b.x += b.speed;              // spray runs with its gust
            else {                                         // a leaf goes where the wind goes
                b.x += windAt(b.x, b.y) * 4.2f + (float) Math.sin(b.phase + b.age * 0.11f) * 0.35f;
                b.y += b.speed + (float) Math.sin(b.phase + b.age * 0.17f) * 0.3f;
            }
            if (++b.age > b.life) removeFast(blown, i);
        }
    }

    /** The wind at a place of the world (art pixels): what blows everywhere, its whirls, and the gusts running past. */
    private float windAt(float x, float y) {
        float force = wind * (1f + 0.45f * (float) (Math.sin(x * 0.013f + y * 0.007f - ticks * 0.021f) * Math.sin(y * 0.011f + ticks * 0.013f)));
        for (Gust g : gusts) {
            force += pushOf(g, x, y);
        }
        return Math.max(-0.95f, Math.min(0.95f, force));
    }

    private static float pushOf(Gust g, float x, float y) {
        float behind = (g.x - x + (y - g.y) * 0.35f) * Math.signum(g.speed), all = g.width + 60f; // above 0: it has reached this place
        return behind > 0f && behind < all ? g.strength * smooth(behind / 45f) * smooth((all - behind) / (g.width * 0.7f)) : 0f;
    }

    private boolean inOpenAir() { return !gp.eManager.isIndoors() && !tile.SecretArt.isCave(gp); }

    /** Every few seconds a soft one runs over the land, mostly from the same side. */
    private void updateBreeze(boolean blows, int left, int top, int w, int h) {
        if (ticks % 30 == 0) stir = inOpenAir() ? 1f : 0.35f;
        if (blows && --breezeIn <= 0) {
            breezeIn = 170 + random.nextInt(260);
            Gust g = new Gust();
            float side = random.nextInt(7) == 0 ? -1 : 1;
            g.width = 50 + random.nextFloat() * 90;
            g.strength = side * (0.32f + random.nextFloat() * 0.3f);
            g.speed = side * (2.4f + random.nextFloat() * 1.4f);
            g.x = side > 0 ? left - 130 : left + w + 130;
            g.y = top + h / 2f;
            breezes.add(g);
        }
        for (int i = breezes.size() - 1; i >= 0; i--) {
            Gust g = breezes.get(i);
            g.x += g.speed;
            g.travelled += Math.abs(g.speed);
            if (g.travelled > w + 700 + g.width) breezes.remove(i);
        }
    }

    private float stir = 1f;
    /** How much plants move by themselves here: less where no wind gets in. */
    public float stir() { return stir; }

    /** Like {@link #lean}, with the breezes of dry weather. */
    public float leanPlants(int worldX, int worldY) {
        float all = lean(worldX, worldY);
        for (Gust g : breezes) all += pushOf(g, worldX / (float) px(), worldY / (float) px());
        return Math.max(-0.95f, Math.min(0.95f, all));
    }

    /** How far the wind of the rain pushes trees and grass at this place of the world: -1 = hard to the left, 0 = not. */
    public float lean(int worldX, int worldY) {
        return gusts.isEmpty() && Math.abs(wind) < 0.002f ? 0f : windAt(worldX / (float) px(), worldY / (float) px());
    }

    private static final int MAX_BLOWN = 120;

    private void blowSpray(Gust g, int top, int h) {
        if (blown.size() > MAX_BLOWN) return;
        Blown b = new Blown();
        b.y = top + random.nextInt(h);
        b.x = g.x + (b.y - g.y) * 0.35f - Math.signum(g.speed) * random.nextFloat() * g.width * 0.6f;
        b.speed = g.speed * (1.1f + random.nextFloat() * 0.4f);
        b.length = 8 + random.nextInt(18);
        b.life = 18 + random.nextInt(16);
        b.color = SPLASH;
        blown.add(b);
    }

    private void blowLeaf(int left, int top, int w, int h) {
        int flying = 0;
        for (Blown b : blown) if (b.length == 0) flying++;
        if (flying >= 14) return;
        if (blown.size() > MAX_BLOWN) return;
        float px = px();
        IT_Prop tree = null;
        int seen = 0;
        for (tile.interactiveTile e : gp.iTile) { // any tree in or beside the view
            if (!(e instanceof IT_Prop p) || p.leafColor() == null) continue;
            float x = p.worldX / px, y = p.worldY / px;
            if (x > left - 60 && x < left + w + 60 && y > top - 10 && y < top + h + 80 && random.nextInt(++seen) == 0) tree = p;
        }
        if (tree == null) return;
        Blown b = new Blown();
        b.x = tree.worldX / px - 20 + random.nextInt(72);
        b.y = tree.worldY / px - 70 + random.nextInt(60);
        b.speed = 0.35f + random.nextFloat() * 0.35f;
        b.phase = random.nextFloat() * 6.28f;
        b.life = 110 + random.nextInt(90);
        b.color = tree.leafColor();
        blown.add(b);
    }

    /** Something hit this tree: some of its leaves come down. */
    public void shakeLeaves(IT_Prop tree, int count) {
        if (tree.leafColor() == null) return;
        float px = px();
        gfx.geom.Rect art = tree.artBounds();
        for (int i = 0; i < count && blown.size() < MAX_BLOWN; i++) {
            Blown b = new Blown();
            b.x = art.x / px + (0.2f + 0.6f * random.nextFloat()) * art.width / px;
            b.y = art.y / px + (0.25f + 0.4f * random.nextFloat()) * art.height / px;
            b.speed = (random.nextBoolean() ? 1 : -1) * (0.1f + random.nextFloat() * 0.25f);
            b.phase = random.nextFloat() * 6.28f;
            b.life = 70 + random.nextInt(60);
            b.color = tree.leafColor();
            blown.add(b);
        }
    }

    private void land(Drop d, int left, int top, int w, int h) {
        int x = Math.round(d.x), y = d.landY;
        if (x < left - 8 || y < top - 8 || x > left + w + 8 || y > top + h + 8 || d.kind == 0 && random.nextBoolean()) return;
        int tile = gp.tileSize / px(), c = Math.floorDiv(x, tile), r = Math.floorDiv(y, tile);
        if (surface == null || c < 0 || r < 0 || c >= surface.length || r >= surface[0].length) return;
        byte on = surface[c][r];
        if (on == OPEN) return; // nothing is there
        boolean water = on == WATER;
        if (water && random.nextInt(3) == 0) return; // rings last longer, so fewer of them
        splash(x, y, water, d.kind == 0, on == ROOF);
    }

    private void splash(int x, int y, boolean ring, boolean small, boolean over) {
        if (splashes.size() >= MAX_SPLASHES) return;
        Splash s = spareSplashes.isEmpty() ? new Splash() : spareSplashes.remove(spareSplashes.size() - 1);
        s.x = x;
        s.y = y;
        s.age = 0;
        s.ring = ring;
        s.small = small;
        s.over = over;
        s.drift = ring ? 0f : windAt(x, y) * 2.5f;
        splashes.add(s);
    }

    private static int frames(Splash s) { return (s.ring ? RING_FRAMES.length : GROUND_FRAMES.length) - (s.small ? s.ring ? 2 : 1 : 0); }
    private static int ticksEach(Splash s) { return s.ring ? RING_TICKS : GROUND_TICKS; }

    private void updateSnow(float strength) {
        if (flakeX == null) {
            flakeX = new float[MAX_FLAKES];
            flakeY = new float[MAX_FLAKES];
            flakePhase = new float[MAX_FLAKES];
            for (int i = 0; i < MAX_FLAKES; i++) {
                flakeX[i] = random.nextFloat() * 4096;
                flakeY[i] = random.nextFloat() * 4096;
                flakePhase[i] = random.nextFloat() * 6.28f;
            }
        }
        for (int i = 0; i < MAX_FLAKES; i++) {
            flakeY[i] += 0.45f + i % 5 * 0.14f;
            flakeX[i] += (float) Math.sin(ticks * 0.03 + flakePhase[i]) * 0.35f + wind * 0.5f;
        }
    }

    private void updateStorm(float strength) {
        if (flash >= 0 && ++flash >= FLICKER.length) flash = -1;
        if (thunderIn >= 0 && thunderIn-- == 0) {
            gp.audio.playAmbient(SFX.THUNDER, 0.35f + 0.65f * near, 0.8f + 0.25f * near, 0f);
            if (near > 0.7f) gp.screenShake.shake(2f, 14);
        }
        if (storms() && strength > 0.5f && --nextFlash <= 0) {
            nextFlash = 420 + random.nextInt(720);
            near = random.nextFloat();
            flash = 0;
            thunderIn = 8 + (int) ((1f - near) * 100); // light is faster than sound
        }
    }

    /** The sound of the rain, also while the game is paused. Indoors it is dull, from outside. */
    public void updateSound() {
        if (gp.eManager == null) return;
        boolean title = gp.gameState == GamePanel.titleState, here = rains() && !title;
        float breeze = gp.player == null ? 0f : Math.abs(lean(gp.player.worldX, gp.player.worldY));
        float storm = (storms() ? 0.45f : 0.28f) + 0.38f * Math.min(1.6f, amount) + 0.15f * breeze;
        float quiet = gp.gameState == GamePanel.pauseState ? 0.4f : 1f;
        outside += ((here ? strength() * storm * quiet : 0f) - outside) * 0.05f;
        inside += ((!title && gp.eManager.hearsRainOutside() ? 0.8f * quiet : 0f) - inside) * 0.05f;
        howl += ((here ? strength() * quiet * Math.max(0f, breeze - 0.12f) * 1.5f : 0f) - howl) * 0.04f;
        // Never quite the same speed, so that nobody hears them going round.
        float drift = (float) (Math.sin(ticks * 0.0017) + Math.sin(ticks * 0.00071)) * 0.04f;
        gp.audio.ambience(SFX.RAIN, outside, 0.93f + 0.07f * Math.min(1.6f, amount) + drift);
        gp.audio.ambience(SFX.RAIN_INSIDE, inside, 1f + drift);
        gp.audio.ambience(SFX.WIND, howl, 0.85f + 0.45f * breeze + drift);
    }

    // --- drawing ---

    private boolean hidden() { return gp.mapEditor.isFullBright() || gp.gameState == GamePanel.cutsceneState && gp.csManager.suppressAmbientLights(); }

    /** What splashes on the ground: under everybody. */
    public void drawGround(GdxRenderer g2) {
        if (hidden()) return;
        drawSplashes(g2, false);
        g2.setAlpha(1f);
    }

    /** The falling rain or snow, before the darkness is laid over it: so lamps light it up. */
    public void drawFalling(GdxRenderer g2) {
        if (hidden()) return;
        drawSplashes(g2, true);
        drawBlown(g2);
        int px = px(), left = gp.viewLeft(), top = gp.viewTop();
        for (int kind = 0; kind < DROP.length; kind++) {
            g2.setColor(DROP[kind]);
            for (int part = 0; part < 2; part++) { // a bright head and a fainter tail
                g2.setAlpha(ALPHA[kind] * (part == 0 ? 1f : 0.55f));
                for (Drop d : drops) {
                    if (d.kind != kind) continue;
                    int length = Math.min(Math.round(LENGTH[kind] * d.speed), d.age * 3), head = (length + 1) / 2;
                    drawStreak(g2, d.x, d.y, d.slope, part == 0 ? 0 : head, part == 0 ? head : length, px, left, top);
                }
            }
        }
        if (gp.eManager.weatherState == EnvironmentManager.WEATHER_SNOW && flakeX != null) drawSnow(g2, px);
        g2.setAlpha(1f);
    }

    /** Part of a slanting line of art pixels, going up from its head: as few rectangles as it has columns. */
    private static void drawStreak(GdxRenderer g2, float headX, float headY, float slope, int from, int to, int px, int left, int top) {
        int y = (int) Math.floor(headY);
        for (int i = from; i < to; ) {
            int x = (int) Math.floor(headX - i * slope), end = i + 1;
            while (end < to && (int) Math.floor(headX - end * slope) == x) end++;
            g2.fillRect(x * px - left, (y - end + 1) * px - top, px, (end - i) * px);
            i = end;
        }
    }

    private void drawSplashes(GdxRenderer g2, boolean over) {
        int px = px(), left = gp.viewLeft(), top = gp.viewTop();
        for (Splash s : splashes) {
            if (s.over != over) continue;
            int frame = Math.min(s.age / ticksEach(s), frames(s) - 1);
            String[] rows = s.ring ? RING_FRAMES[frame] : GROUND_FRAMES[frame];
            float fade = 1f - frame / (float) (s.ring ? RING_FRAMES.length : GROUND_FRAMES.length);
            g2.setColor(s.ring ? RING : SPLASH);
            g2.setAlpha((s.ring ? 0.62f : 0.95f) * (0.3f + 0.7f * fade));
            int x = (s.x + Math.round(s.drift * frame)) * px - left - rows[0].length() / 2 * px, y = s.y * px - top - (s.ring ? rows.length / 2 : rows.length - 1) * px;
            for (int r = 0; r < rows.length; r++) {
                String row = rows[r];
                for (int c = row.indexOf('#'); c >= 0; ) {
                    int end = c;
                    while (end < row.length() && row.charAt(end) == '#') end++;
                    g2.fillRect(x + c * px, y + r * px, (end - c) * px, px);
                    c = row.indexOf('#', end);
                }
            }
        }
    }

    private void drawBlown(GdxRenderer g2) {
        int px = px(), left = gp.viewLeft(), top = gp.viewTop();
        for (Blown b : blown) {
            int x = (int) Math.floor(b.x) * px - left, y = (int) Math.floor(b.y) * px - top;
            float fade = Math.min(1f, Math.min(b.age / 5f, (b.life - b.age) / 8f));
            g2.setColor(b.color);
            if (b.length > 0) { // two thin strokes, the second a row lower and shorter
                g2.setAlpha(0.30f * fade);
                g2.fillRect(x, y, b.length * px, px);
                g2.setAlpha(0.18f * fade);
                g2.fillRect(x + b.length / 3 * px, y + px, b.length / 2 * px, px);
            } else {            // a leaf turning over
                int turn = (b.age / 6 + (int) (b.phase * 3)) % 4;
                g2.setAlpha(fade);
                g2.fillRect(x, y, (turn == 1 ? 1 : 2) * px, (turn == 3 ? 2 : 1) * px);
                if (turn == 0) g2.fillRect(x + px, y - px, 2 * px, px);
            }
        }
    }

    private void drawSnow(GdxRenderer g2, int px) {
        int left = gp.viewLeft(), top = gp.viewTop(), w = gp.screenWidth / px + 8, h = gp.screenHeight / px + 8;
        int wx = Math.floorDiv(left, px) - 4, wy = Math.floorDiv(top, px) - 4, n = (int) (MAX_FLAKES * strength());
        g2.setColor(FLAKE);
        for (int i = 0; i < n; i++) {
            int x = wx + Math.floorMod((int) flakeX[i] - wx, w), y = wy + Math.floorMod((int) flakeY[i] - wy, h), size = i % 4 == 0 ? 2 : 1;
            g2.setAlpha(size == 2 ? 0.85f : 0.6f);
            g2.fillRect(x * px - left, y * px - top, size * px, size * px);
        }
    }

    /** The colour of the sky and the lightning, over the darkness. */
    public void drawSky(GdxRenderer g2) {
        float strength = strength();
        if (strength > 0f) {
            boolean snow = gp.eManager.weatherState == EnvironmentManager.WEATHER_SNOW;
            g2.setColor(snow ? SNOW_TINT : RAIN_TINT);
            g2.setAlpha((snow ? 0.03f : storms() ? 0.08f : 0.05f) * strength);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        }
        if (flash >= 0) {
            g2.setColor(FLASH);
            g2.setAlpha(FLICKER[flash] * (0.12f + 0.16f * near));
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        }
        g2.setAlpha(1f);
    }

    /** Rain on a dark screen, with no world behind it (the ending). */
    public void drawCurtain(GdxRenderer g2, float alpha) {
        int px = px(), w = gp.screenWidth / px, h = gp.screenHeight / px;
        for (int i = 0; i < 150; i++) {
            int kind = i % 3, seed = hash(i, 7);
            float fallen = ticks * SPEED[kind] * 0.8f + seed % 4096, lean = -0.2f;
            float y = fallen % (h + 20);
            float x = ((seed / 4096 % 4096 + (int) (fallen / (h + 20)) * 97) % (w + 80)) + y * lean;
            g2.setColor(DROP[kind]);
            g2.setAlpha(ALPHA[kind] * 0.8f * alpha);
            drawStreak(g2, x, y, lean, 0, LENGTH[kind], px, 0, 0);
        }
        g2.setAlpha(1f);
    }
}
