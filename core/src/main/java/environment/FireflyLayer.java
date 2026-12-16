package environment;

import java.util.Random;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/**
 * Small drifting fireflies for a "glowing night" ambience, same pooled spawn/wander/fade
 * lifecycle as {@link DustFogLayer}, but each firefly also pulses its own brightness and
 * registers a tiny real light with {@link Lightning} so it actually lights up the ground
 * around it, not just an additive sprite.
 *
 * <p>To use on another map, just set the {@code fireflies="true"} bool property on that map
 * in Tiled, no code changes needed. All tuning knobs are the public constants below.
 */
public class FireflyLayer {

    public static final int MAX_FIREFLIES = 12;
    public static final int MIN_SPAWN_GAP_TICKS = 20;
    public static final int MAX_SPAWN_GAP_TICKS = 50;
    public static final int MIN_LIFE_TICKS = 1200;   // ~20s
    public static final int MAX_LIFE_TICKS = 2400;   // ~40s
    public static final int FADE_TICKS = 90;          // ~1.5s fade in/out

    public static final float MIN_SPEED = 0.15f;
    public static final float MAX_SPEED = 0.35f;
    public static final float WANDER_STRENGTH = 0.05f;
    public static final float BOB_SPEED_MIN = 0.02f;
    public static final float BOB_SPEED_MAX = 0.05f;
    public static final float BOB_HEIGHT_PX = 3f;

    public static final float MAX_ALPHA = 0.9f;

    /**
     * Size tiers. Each firefly is one of these: a different pixel-circle sprite, glow strength, and
     * light radius/intensity, so the swarm isn't uniform. Larger tiers are rarer and brighter.
     * nativePx = sprite size in art pixels; each art pixel is drawn as a whole number of screen px.
     */
    private static final int[]   TIER_NATIVE_PX   = { 4,     5,     7    };
    private static final float[] TIER_ALPHA_MUL   = { 0.75f, 1.0f,  1.0f };
    private static final int[]   TIER_LIGHT_RADIUS = { 20,   28,    40   };
    private static final float[] TIER_LIGHT_MUL   = { 0.6f,  1.0f,  1.7f };
    /** Cumulative spawn odds: 55% small, 33% medium, 12% large. */
    private static final float[] TIER_CHANCE_CUM  = { 0.55f, 0.88f, 1.0f };

    /** Pulse: each firefly's glow breathes between dim and bright on its own random cycle. */
    public static final float PULSE_SPEED_MIN = 0.03f;
    public static final float PULSE_SPEED_MAX = 0.06f;
    public static final float PULSE_MIN_ALPHA = 0.25f;

    /** Base light strength; scaled per tier (see TIER_LIGHT_MUL). Small and soft, just enough to glow. */
    public static final float LIGHT_INTENSITY = 0.35f;

    /** Fireflies live in the visible screen expanded by this many tiles; they're seeded in the
     *  off-screen part of that band so they're already there when the camera moves toward them. */
    public static final int SPAWN_MARGIN_TILES = 3;
    /** Extra tiles past the spawn band before a firefly is recycled (hysteresis, avoids churn). */
    public static final int RECYCLE_EXTRA_TILES = 2;
    public static final int SPAWNS_PER_TICK = 2;
    public static final float MIN_SPACING_PX = 60f;

    private static final Color GLOW_COLOR = new Color(210, 255, 130);
    // Low-res pixel circles (slightly squared, superellipse), upscaled with Nearest filtering so each
    // art pixel stays a crisp square, matching the game's pixel-art look.

    public boolean spawningEnabled = false;

    private final GamePanel gp;
    private final Random random = new Random();
    private Sprite[] glowSprites;

    private final float[] worldX = new float[MAX_FIREFLIES];
    private final float[] worldY = new float[MAX_FIREFLIES];
    private final float[] baseY = new float[MAX_FIREFLIES];
    private final float[] moveAngle = new float[MAX_FIREFLIES];
    private final float[] speed = new float[MAX_FIREFLIES];
    private final int[] tier = new int[MAX_FIREFLIES];
    private final float[] bobPhase = new float[MAX_FIREFLIES];
    private final float[] bobSpeed = new float[MAX_FIREFLIES];
    private final float[] pulsePhase = new float[MAX_FIREFLIES];
    private final float[] pulseSpeed = new float[MAX_FIREFLIES];
    private final int[] age = new int[MAX_FIREFLIES];
    private final int[] lifeTicks = new int[MAX_FIREFLIES];
    private final boolean[] active = new boolean[MAX_FIREFLIES];

    private int ticksUntilNextSpawn = 0;
    /** True until the first update() after a map change has pre-filled the swarm (see prewarm()). */
    private boolean prewarmPending = true;

    public FireflyLayer(GamePanel gp) {
        this.gp = gp;
    }

    /** Called on map change so fireflies from the previous map don't linger into the new one. */
    public void clearAll() {
        for (int i = 0; i < MAX_FIREFLIES; i++) active[i] = false;
        ticksUntilNextSpawn = 0;
        prewarmPending = true;
    }

    /**
     * Fill the swarm immediately so a firefly map doesn't start empty and trickle in over ~10s.
     * Each firefly is started at a random point in its life (past the fade-in, before the fade-out),
     * so they don't all fade in or die in unison.
     */
    private void prewarm() {
        for (int attempts = 0; attempts < MAX_FIREFLIES * 8; attempts++) {
            int slot = spawnFirefly(true);
            if (slot < 0) {
                boolean full = true;
                for (int i = 0; i < MAX_FIREFLIES; i++) if (!active[i]) { full = false; break; }
                if (full) break;
                continue;
            }
            int span = Math.max(1, lifeTicks[slot] - 2 * FADE_TICKS);
            age[slot] = FADE_TICKS + random.nextInt(span);
        }
    }

    private void loadSpriteIfNeeded() {
        if (glowSprites != null) return;
        glowSprites = new Sprite[TIER_NATIVE_PX.length];
        for (int t = 0; t < glowSprites.length; t++) glowSprites[t] = generateGlowSprite(TIER_NATIVE_PX[t]);
    }

    public void update() {
        loadSpriteIfNeeded();

        for (int i = 0; i < MAX_FIREFLIES; i++) {
            if (!active[i]) continue;
            moveAngle[i] += (random.nextFloat() * 2 - 1) * WANDER_STRENGTH;
            worldX[i] += (float) Math.cos(moveAngle[i]) * speed[i];
            baseY[i] += (float) Math.sin(moveAngle[i]) * speed[i];
            bobPhase[i] += bobSpeed[i];
            worldY[i] = baseY[i] + (float) Math.sin(bobPhase[i]) * BOB_HEIGHT_PX;
            pulsePhase[i] += pulseSpeed[i];
            age[i]++;
            if (age[i] >= lifeTicks[i]) active[i] = false;
        }
        recycleFarFireflies();

        if (!spawningEnabled) return;

        if (prewarmPending) {
            prewarmPending = false;
            prewarm();
        }

        // Keep the band topped up every tick (a couple at a time) so moving never outruns the swarm.
        for (int n = 0; n < SPAWNS_PER_TICK; n++) spawnFirefly(false);
    }

    /** Visible world rect {left, top, right, bottom}, grown by {@code marginPx} on every side. */
    private float[] worldRect(float marginPx) {
        float left = gp.getCamWorldX() - gp.player.screenX;
        float top = gp.getCamWorldY() - gp.player.screenY;
        return new float[] { left - marginPx, top - marginPx,
                             left + gp.screenWidth + marginPx, top + gp.screenHeight + marginPx };
    }

    /** Drop fireflies that fell well outside the band (we walked away from them). */
    private void recycleFarFireflies() {
        float[] keep = worldRect((SPAWN_MARGIN_TILES + RECYCLE_EXTRA_TILES) * (float) gp.tileSize);
        for (int i = 0; i < MAX_FIREFLIES; i++) {
            if (!active[i]) continue;
            if (worldX[i] < keep[0] || worldX[i] > keep[2] || worldY[i] < keep[1] || worldY[i] > keep[3]) {
                active[i] = false;
            }
        }
    }

    /** Spawns one firefly; returns its slot, or -1 if the pool is full / spacing blocked it. */
    private int spawnFirefly(boolean allowOnScreen) {
        if (glowSprites == null) return -1;
        int slot = -1;
        for (int i = 0; i < MAX_FIREFLIES; i++) {
            if (!active[i]) { slot = i; break; }
        }
        if (slot == -1) return -1;

        // Pick a point in the band (screen + margin). Unless pre-filling, reject points that would
        // appear on screen so fireflies never pop in view; they only exist just beyond the edges.
        float[] band = worldRect(SPAWN_MARGIN_TILES * (float) gp.tileSize);
        float[] vis = worldRect(0f);
        float spawnX = 0f, spawnY = 0f;
        boolean found = false;
        for (int t = 0; t < 12 && !found; t++) {
            spawnX = band[0] + random.nextFloat() * (band[2] - band[0]);
            spawnY = band[1] + random.nextFloat() * (band[3] - band[1]);
            boolean onScreen = spawnX >= vis[0] && spawnX <= vis[2] && spawnY >= vis[1] && spawnY <= vis[3];
            found = allowOnScreen || !onScreen;
        }
        if (!found) return -1;
        for (int i = 0; i < MAX_FIREFLIES; i++) {
            if (!active[i]) continue;
            if (Math.hypot(worldX[i] - spawnX, worldY[i] - spawnY) < MIN_SPACING_PX) {
                return -1; // too close to an existing firefly, just wait for the next spawn attempt
            }
        }

        worldX[slot] = spawnX;
        baseY[slot] = spawnY;
        worldY[slot] = spawnY;
        moveAngle[slot] = random.nextFloat() * (float) (Math.PI * 2);
        speed[slot] = MIN_SPEED + random.nextFloat() * (MAX_SPEED - MIN_SPEED);
        float roll = random.nextFloat();
        int t = 0;
        while (t < TIER_CHANCE_CUM.length - 1 && roll > TIER_CHANCE_CUM[t]) t++;
        tier[slot] = t;
        bobPhase[slot] = random.nextFloat() * (float) (Math.PI * 2);
        bobSpeed[slot] = BOB_SPEED_MIN + random.nextFloat() * (BOB_SPEED_MAX - BOB_SPEED_MIN);
        pulsePhase[slot] = random.nextFloat() * (float) (Math.PI * 2);
        pulseSpeed[slot] = PULSE_SPEED_MIN + random.nextFloat() * (PULSE_SPEED_MAX - PULSE_SPEED_MIN);
        age[slot] = 0;
        lifeTicks[slot] = MIN_LIFE_TICKS + random.nextInt(MAX_LIFE_TICKS - MIN_LIFE_TICKS);
        active[slot] = true;
        return slot;
    }

    /** Where day and night follow each other, fireflies come out in the evening. */
    private float nightOnly() {
        if (!gp.eManager.hasDayAndNight()) return 1f;
        return Math.max(0f, Math.min(1f, gp.eManager.filterAlpha / Math.max(0.01f, gp.eManager.nightDarkness) * 2.5f - 1f));
    }

    /** Current pulse brightness (0..1) for firefly i, factoring in its life fade. */
    private float glowAlpha(int i) {
        float pulse = PULSE_MIN_ALPHA + (1f - PULSE_MIN_ALPHA)
            * (0.5f + 0.5f * (float) Math.sin(pulsePhase[i]));
        float fadeIn = Math.min(1f, age[i] / (float) FADE_TICKS);
        float fadeOut = Math.min(1f, (lifeTicks[i] - age[i]) / (float) FADE_TICKS);
        return pulse * Math.min(fadeIn, fadeOut) * nightOnly();
    }

    /** Registers each active firefly as a small light. Call after {@code lightning.clearLights()}. */
    public void addLights(Lightning lightning) {
        if (!spawningEnabled) return;
        for (int i = 0; i < MAX_FIREFLIES; i++) {
            if (!active[i]) continue;
            float glow = glowAlpha(i);
            if (glow <= 0.05f) continue;
            int t = tier[i];
            lightning.addLight(Math.round(worldX[i]), Math.round(worldY[i]),
                TIER_LIGHT_RADIUS[t], GLOW_COLOR, LIGHT_INTENSITY * TIER_LIGHT_MUL[t] * glow);
        }
    }

    public void draw(GdxRenderer g2) {
        if (glowSprites == null) return;
        int pixelScale = Math.max(1, (int) Math.round(gp.scale)); // whole screen px per art pixel
        float camWX = gp.getCamWorldX() - gp.player.getCamScreenX();
        float camWY = gp.getCamWorldY() - gp.player.getCamScreenY();

        g2.setBlendMode(GdxRenderer.BLEND_ADDITIVE);
        for (int i = 0; i < MAX_FIREFLIES; i++) {
            if (!active[i]) continue;
            float glow = glowAlpha(i);
            if (glow <= 0f) continue;

            int t = tier[i];
            int w = TIER_NATIVE_PX[t] * pixelScale;
            int h = w;
            int sx = Math.round(worldX[i] - camWX - w / 2f);
            int sy = Math.round(worldY[i] - camWY - h / 2f);

            g2.drawImageTinted(glowSprites[t], sx, sy, w, h, GLOW_COLOR, MAX_ALPHA * TIER_ALPHA_MUL[t] * glow);
        }
        g2.setBlendMode(GdxRenderer.BLEND_NORMAL);
    }

    /**
     * Low-res pixel circle with a touch of square: a superellipse (exponent between a circle's 2 and a
     * square's infinity), so the silhouette is round but the corners stay chunky. A bright core, one
     * dimmer ring, nothing beyond.
     */
    private static Sprite generateGlowSprite(int size) {
        Pixmap pm = new Pixmap(size, size, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.SourceOver);
        float c = (size - 1) / 2f, r = size / 2f, p = 2.6f;

        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float d = (float) Math.pow(Math.pow(Math.abs(x - c), p) + Math.pow(Math.abs(y - c), p), 1.0 / p);
                float a;
                if (d <= r * 0.5f) a = 1f;          // bright core
                else if (d <= r - 0.15f) a = 0.55f; // dimmer ring
                else continue;
                pm.setColor(1f, 1f, 1f, a);
                pm.drawPixel(x, y);
            }
        }

        Texture tex = new Texture(pm);
        tex.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        pm.dispose();
        return new Sprite(tex);
    }
}
