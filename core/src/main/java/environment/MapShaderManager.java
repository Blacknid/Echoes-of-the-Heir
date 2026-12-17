package environment;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.RadialGradient;
import gfx.Sprite;
import java.util.Random;

import main.GamePanel;

/**
 * Provides shader-like visual effects for the map using Java2D.
 * Effects: water shimmer/waves, vignette, color grading. Rain and snow are in {@link Weather}.
 */
public class MapShaderManager {

    GamePanel gp;

    public long tick = 0;

    public static final int SHIMMER_LEVELS = 36;
    public Color[] waterShimmerColors;

    // OPTIMIZATION: Pre-computed sine lookup table to avoid Math.sin/cos per tile per frame
    private static final int SIN_TABLE_SIZE = 1024;
    private static final float SIN_TABLE_SCALE = SIN_TABLE_SIZE / (float)(2 * Math.PI);
    private static final float[] SIN_TABLE = new float[SIN_TABLE_SIZE];

    static {
        for (int i = 0; i < SIN_TABLE_SIZE; i++) {
            SIN_TABLE[i] = (float) Math.sin(2 * Math.PI * i / SIN_TABLE_SIZE);
        }
    }
    // Alpha is a plain float on the GPU facade; clamp helper keeps call sites tidy.
    private static float clampAlpha(float a) {
        return a < 0f ? 0f : (a > 1f ? 1f : a);
    }

    public static float fastSin(double angle) {
        int idx = (int)(angle * SIN_TABLE_SCALE) % SIN_TABLE_SIZE;
        if (idx < 0) idx += SIN_TABLE_SIZE;
        return SIN_TABLE[idx];
    }
    
    private static float fastCos(double angle) {
        int idx = (int)((angle + Math.PI * 0.5) * SIN_TABLE_SCALE) % SIN_TABLE_SIZE;
        if (idx < 0) idx += SIN_TABLE_SIZE;
        return SIN_TABLE[idx];
    }

    private Sprite vignetteImage;
    private float vignetteStrength = 0.45f;

    private Color warmOverlay;

    public boolean sepiaMode = false;
    private static final Color SEPIA_TINT = new Color(112, 66, 20, 50);

    private static final Color EVENING_TINT = new Color(255, 100, 45), MORNING_TINT = new Color(255, 150, 150);

    private static final int PARTICLE_COUNT = 35;
    private float[] pX, pY, pVX, pVY, pAlpha, pSize, pAlphaDir;
    private Random random = new Random();
    private float windX = 0.3f;
    private float windY = -0.1f;

    public MapShaderManager(GamePanel gp) {
        this.gp = gp;
    }

    public void setup() {
        initWaterShimmer();
        createVignette();
        initParticles();
        warmOverlay = new Color(255, 220, 160, 7);
    }

    private void initWaterShimmer() {
        waterShimmerColors = new Color[SHIMMER_LEVELS];
        for (int i = 0; i < SHIMMER_LEVELS; i++) {
            float t = (float) i / (SHIMMER_LEVELS - 1);
            int alpha = (int) (t * 32); // very subtle highlight
            waterShimmerColors[i] = new Color(180, 225, 255, alpha);
        }
    }

    /** Vertical wave offset for a water tile (call from TileManager). */
    public int getWaterWaveOffset(int worldCol, int worldRow) {
        float wave = fastSin(worldCol * 0.7 + worldRow * 0.3 + tick * 0.055) * 1.5f;
        return (int) wave;
    }

    /** Shimmer color index for a water tile (call from TileManager). */
    public int getWaterShimmerIndex(int worldCol, int worldRow) {
        float phase = fastSin(worldCol * 1.2 + worldRow * 0.8 + tick * 0.09);
        int idx = (int) ((phase * 0.5f + 0.5f) * (SHIMMER_LEVELS - 1));
        return Math.max(0, Math.min(SHIMMER_LEVELS - 1, idx));
    }

    private void initParticles() {
        pX = new float[PARTICLE_COUNT];
        pY = new float[PARTICLE_COUNT];
        pVX = new float[PARTICLE_COUNT];
        pVY = new float[PARTICLE_COUNT];
        pAlpha = new float[PARTICLE_COUNT];
        pSize = new float[PARTICLE_COUNT];
        pAlphaDir = new float[PARTICLE_COUNT];

        for (int i = 0; i < PARTICLE_COUNT; i++) {
            resetParticle(i, true);
        }
    }

    private void resetParticle(int i, boolean randomizePos) {
        if (randomizePos) {
            pX[i] = random.nextFloat() * gp.screenWidth;
            pY[i] = random.nextFloat() * gp.screenHeight;
        } else {
            // Enter from screen edges
            if (random.nextBoolean()) {
                pX[i] = random.nextBoolean() ? -5 : gp.screenWidth + 5;
                pY[i] = random.nextFloat() * gp.screenHeight;
            } else {
                pX[i] = random.nextFloat() * gp.screenWidth;
                pY[i] = random.nextBoolean() ? -5 : gp.screenHeight + 5;
            }
        }
        pVX[i] = (random.nextFloat() - 0.4f) * 0.5f + windX;
        pVY[i] = (random.nextFloat() - 0.5f) * 0.3f + windY;
        pAlpha[i] = random.nextFloat() * 0.5f;
        pSize[i] = 1.5f + random.nextFloat() * 2.5f;
        pAlphaDir[i] = 0.005f + random.nextFloat() * 0.01f;
    }

    private void updateParticles() {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            pX[i] += pVX[i];
            pY[i] += pVY[i];

            // Gentle sine drift (uses fast LUT instead of Math.sin/cos)
            pX[i] += fastSin(tick * 0.02 + i) * 0.15f;
            pY[i] += fastCos(tick * 0.015 + i * 0.7) * 0.1f;

            // Fade in / out
            pAlpha[i] += pAlphaDir[i];
            if (pAlpha[i] >= 0.55f) {
                pAlpha[i] = 0.55f;
                pAlphaDir[i] = -Math.abs(pAlphaDir[i]);
            }
            if (pAlpha[i] <= 0f) {
                pAlpha[i] = 0f;
                pAlphaDir[i] = Math.abs(pAlphaDir[i]);
            }

            // Wrap around screen
            if (pX[i] < -10 || pX[i] > gp.screenWidth + 10 ||
                pY[i] < -10 || pY[i] > gp.screenHeight + 10) {
                resetParticle(i, false);
            }
        }
    }

    public void drawAmbientParticles(GdxRenderer g2) {
        /*
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            if (pAlpha[i] <= 0.01f) continue;

            float alpha = Math.min(pAlpha[i], 1.0f);
            g2.setAlpha(alpha);
            g2.setColor(Color.WHITE);
            int sz = (int) pSize[i];
            g2.fillOval((int) pX[i], (int) pY[i], sz, sz);


            // Tiny glow halo around larger particles
            if (pSize[i] > 2.5f) {
                g2.setAlpha(Math.min(alpha * 0.3f, 1.0f));
                int glowSz = sz + 3;
                g2.fillOval((int) pX[i] - 1, (int) pY[i] - 1, glowSz, glowSz);
            }
        }
        g2.setAlpha(1f);*/
    }

    private void createVignette() {
        // GPU-native: bake the radial vignette gradient to a texture once (replaces
        // RadialGradientPaint + per-frame BufferedImage), then draw it each frame.
        int w = gp.screenWidth;
        int h = gp.screenHeight;
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = (float) Math.sqrt(cx * cx + cy * cy);

        RadialGradient grad = new RadialGradient(
            cx, cy, radius,
            new float[]{0.0f, 0.5f, 0.85f, 1.0f},
            new Color[]{
                new Color(0, 0, 0, 0),
                new Color(0, 0, 0, 0),
                new Color(0, 0, 0, (int)(60 * vignetteStrength)),
                new Color(0, 0, 0, (int)(160 * vignetteStrength))
            }
        );
        vignetteImage = GdxRenderer.bakeRadialGradient(grad, w, h);
    }

    public void drawVignette(GdxRenderer g2) {
        if (vignetteImage != null) {
            g2.drawImage(vignetteImage, 0, 0, gp.screenWidth, gp.screenHeight);
        }
    }

    private static final Color SLOW_TINT = new Color(40, 78, 190);

    public void drawColorGrading(GdxRenderer g2) {
        if (sepiaMode) {
            // Desaturated sepia overlay for memory flashback sequences
            g2.setColor(SEPIA_TINT);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
            return;
        }
        float lowSun = gp.eManager != null ? gp.eManager.lowSun() : 0f;
        if (lowSun > 0.01f) {
            g2.setColor(gp.eManager.dayState == gp.eManager.dusk ? EVENING_TINT : MORNING_TINT);
            g2.setAlpha(0.17f * lowSun);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
            g2.setAlpha(1f);
        }
        float slow = gp.worldSlowness();
        if (slow > 0f) { // a dodge at the last moment
            g2.setColor(SLOW_TINT);
            g2.setAlpha(0.26f * slow);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
            g2.setAlpha(1f);
        }
        // Only apply warm overlay during daytime; let the night system handle darkness
        if (gp.eManager != null && gp.eManager.filterAlpha < 0.5f) {
            g2.setColor(warmOverlay);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        }
    }

    public void update() {
        tick++;
        // NOTE: updateParticles() removed, drawAmbientParticles() is disabled,
        // so particle computation was wasted CPU every frame.
        gp.weather.update();
    }
}
