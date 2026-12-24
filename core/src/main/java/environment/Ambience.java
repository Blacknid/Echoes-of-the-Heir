package environment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import audio.SFX;
import entity.Entity;
import main.GamePanel;

/**
 * What a place sounds like while nothing happens, and the steps of the Heir in it.
 *
 * <p>The map property {@code ambience} names one or more {@link #PLACES}, with commas between them. Each has
 * sounds that go round and round, and some that come now and then: at another moment, pitch, loudness and side
 * every time, so that it never repeats. Birds keep quiet in the rain and at night, crickets by day.
 *
 * <p>The steps depend on the ground, see {@link tile.TileManager#groundAt}. All of it follows the volume
 * "Ambience" in the options, as do rain and wind ({@link Weather}).
 */
public final class Ambience {

    private enum When { ALWAYS, DAY, NIGHT }

    /** Goes round and round. If shy, the rain drowns it. */
    private record Bed(int slot, float gain, When when, boolean shy) { }
    /** Comes now and then: one of these, after so many seconds at the least and at the most. */
    private record Call(int[] slots, float gain, int least, int most, When when, boolean shy) { }
    private record Place(List<Bed> beds, List<Call> calls) { }

    private static final Map<String, Place> PLACES = Map.of(
        "village", new Place(
            List.of(new Bed(SFX.BREEZE, 0.55f, When.DAY, true), new Bed(SFX.BREEZE, 0.3f, When.NIGHT, true), new Bed(SFX.CRICKETS, 0.5f, When.NIGHT, true)),
            List.of(new Call(new int[] { SFX.BIRD, SFX.BIRD + 1, SFX.BIRD + 2 }, 0.22f, 3, 11, When.DAY, true),
                    new Call(new int[] { SFX.OWL }, 0.3f, 18, 45, When.NIGHT, true))),
        "cave", new Place(
            List.of(new Bed(SFX.CAVE, 0.6f, When.ALWAYS, false)),
            List.of(new Call(new int[] { SFX.DROP, SFX.DROP + 1, SFX.DROP + 2 }, 0.4f, 2, 9, When.ALWAYS, false))),
        "lush", new Place(
            List.of(new Bed(SFX.CAVE, 0.28f, When.ALWAYS, false), new Bed(SFX.BREEZE, 0.22f, When.ALWAYS, false)),
            List.of(new Call(new int[] { SFX.DROP, SFX.DROP + 1, SFX.DROP + 2 }, 0.34f, 2, 8, When.ALWAYS, false),
                    new Call(new int[] { SFX.BIRD, SFX.BIRD + 1, SFX.BIRD + 2 }, 0.09f, 9, 26, When.ALWAYS, false))),
        "woods", new Place(
            List.of(new Bed(SFX.COLD_WIND, 0.6f, When.ALWAYS, true)),
            List.of(new Call(new int[] { SFX.OWL }, 0.32f, 14, 38, When.ALWAYS, true),
                    new Call(new int[] { SFX.CRACK, SFX.CRACK + 1 }, 0.4f, 9, 28, When.ALWAYS, false))),
        "lake", new Place(
            List.of(new Bed(SFX.WAVES, 0.6f, When.ALWAYS, false)),
            List.of(new Call(new int[] { SFX.LOON }, 0.3f, 22, 55, When.ALWAYS, false),
                    new Call(new int[] { SFX.CREAK }, 0.28f, 12, 35, When.ALWAYS, false))),
        "dungeon", new Place(
            List.of(new Bed(SFX.RUMBLE, 0.65f, When.ALWAYS, false)),
            List.of(new Call(new int[] { SFX.CHAINS }, 0.4f, 12, 35, When.ALWAYS, false),
                    new Call(new int[] { SFX.THUD }, 0.45f, 18, 50, When.ALWAYS, false))));

    private static final float SLOW = 0.02f; // a second or so from one place to the next
    private static final int TAKES = 3;        // three takes of every step

    private final GamePanel gp;
    private final Random random = new Random();
    private final List<Place> here = new ArrayList<>();
    private final Map<Integer, Float> loud = new LinkedHashMap<>(); // the sounds going round, as loud as they are now
    private final Map<Call, Integer> due = new HashMap<>();         // ticks until it comes
    private long ticks;
    private float mood = 1f, fight = 1f;
    private int lastTake = -1, sinceStep = 99;

    public Ambience(GamePanel gp) { this.gp = gp; }

    /** The value of the map property, or null. */
    public void set(String names) {
        here.clear();
        due.clear();
        if (names == null) return;
        for (String name : names.split(",")) {
            if (name.isBlank()) continue;
            Place place = PLACES.get(name.trim().toLowerCase());
            if (place == null) System.out.println("Ambience: no place called '" + name.trim() + "', known are " + PLACES.keySet());
            else here.add(place);
        }
    }

    private final List<Place> next = new ArrayList<>();
    private String nextNames;
    private float leak;

    /** The next place is heard from here, this loud. */
    public void leak(String names, float gain) {
        leak = names == null ? 0f : gain;
        if (names == null || names.equals(nextNames)) return;
        nextNames = names;
        next.clear();
        for (String name : names.split(",")) {
            Place place = PLACES.get(name.trim().toLowerCase());
            if (place != null) next.add(place);
        }
    }

    /** Every tick, in every state: what goes round has to be told to be quiet, too. */
    public void update() {
        if (gp.eManager == null || gp.player == null) return;
        ticks++;
        sinceStep++;
        int state = gp.gameState;
        if (ticks % 20 == 0) fight = fighting() ? 0.55f : 1f;
        float goal = state == GamePanel.titleState ? 0f : state == GamePanel.pauseState ? 0.35f
                : state == GamePanel.dialogueState || state == GamePanel.cutsceneState ? 0.6f
                : state == GamePanel.gameOverState ? 0.2f : fight;
        mood += (goal - mood) * 0.04f;

        float night = gp.eManager.nightLevel(), rain = rain();
        Map<Integer, Float> wanted = new HashMap<>();
        for (Place place : here) for (Bed bed : place.beds()) {
            wanted.merge(bed.slot(), bed.gain() * share(bed.when(), night) * (bed.shy() ? 1f - 0.7f * rain : 1f), Float::sum);
        }
        if (leak > 0f && gp.gameState == GamePanel.playState) for (Place place : next) for (Bed bed : place.beds()) {
            if (!here.contains(place)) wanted.merge(bed.slot(), leak * bed.gain() * share(bed.when(), night), Math::max);
        }
        if (state != GamePanel.titleState) wanted.merge(SFX.WATERFALL, falls(), Float::sum);
        for (int slot : wanted.keySet()) loud.putIfAbsent(slot, 0f);
        for (var e : loud.entrySet()) {
            float now = e.getValue() + (wanted.getOrDefault(e.getKey(), 0f) - e.getValue()) * SLOW;
            e.setValue(now < 0.001f ? 0f : now);
            float drift = (float) (Math.sin(ticks * 0.0013 + e.getKey()) + Math.sin(ticks * 0.00057)) * 0.03f;
            gp.audio.ambience(e.getKey(), now * mood, 1f + drift);
        }

        if (state != GamePanel.playState && state != GamePanel.dialogueState) return;
        for (Place place : here) for (Call call : place.calls()) {
            int left = due.computeIfAbsent(call, c -> wait(c) / 2) - 1;
            due.put(call, left > 0 ? left : wait(call));
            if (left > 0 || call.shy() && rain > 0.2f || random.nextFloat() > share(call.when(), night)) continue;
            gp.audio.playAmbient(call.slots()[random.nextInt(call.slots().length)],
                    call.gain() * mood * (0.45f + 0.55f * random.nextFloat()), 0.9f + 0.2f * random.nextFloat(), random.nextFloat() * 1.5f - 0.75f);
        }
    }

    /** How loud the nearest waterfall is here. */
    private float falls() {
        if (ticks % 10 == 0) {
            rush = 0f;
            for (tile.interactiveTile t : gp.iTile) if (t instanceof tile.IT_Waterfall w) {
                gfx.geom.Rect r = w.artBounds();
                double dx = Math.max(0, Math.abs(gp.player.getCenterX() - r.x - r.width / 2) - r.width / 2), far = Math.hypot(dx, gp.player.getCenterY() - r.y - r.height) / gp.tileSize;
                rush = Math.max(rush, w.flow() * 0.6f * (float) Math.max(0, 1 - far / 9));
            }
        }
        return rush;
    }
    private float rush;

    private int wait(Call call) { return 60 * call.least() + random.nextInt(60 * (call.most() - call.least())); }

    private static float share(When when, float night) { return when == When.ALWAYS ? 1f : when == When.NIGHT ? night : 1f - night; }

    private float rain() {
        int weather = gp.eManager.weatherState;
        return weather == EnvironmentManager.WEATHER_RAIN || weather == EnvironmentManager.WEATHER_STORM ? gp.eManager.weatherIntensity : 0f;
    }

    private boolean fighting() {
        for (Entity m : gp.monster) {
            if (m != null && m.alive && !m.dying && m.isOnPath()
                    && Math.abs(m.worldX - gp.player.worldX) < gp.tileSize * 8 && Math.abs(m.worldY - gp.player.worldY) < gp.tileSize * 6) return true;
        }
        return false;
    }

    /** A foot comes down here (world pixels), so hard: 1 = walking. */
    public void step(int x, int y, boolean wet, float hard) {
        if (sinceStep < 9) return; // tapping a key is not walking
        sinceStep = 0;
        int ground = wet ? SFX.STEP_WATER : switch (gp.tileM.groundAt(x / gp.tileSize, y / gp.tileSize)) {
            case DIRT -> SFX.STEP_DIRT;
            case STONE -> SFX.STEP_STONE;
            case WOOD -> SFX.STEP_WOOD;
            case WATER -> SFX.STEP_WATER;
            default -> SFX.STEP_GRASS;
        };
        int take = random.nextInt(TAKES);
        if (take == lastTake) take = (take + 1) % TAKES;
        lastTake = take;
        gp.audio.playAmbient(ground + take, (wet ? 0.24f : 0.3f) * hard * (0.85f + 0.3f * random.nextFloat()), 0.94f + 0.12f * random.nextFloat(), 0f);
    }
}
