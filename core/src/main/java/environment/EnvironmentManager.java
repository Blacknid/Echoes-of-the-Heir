package environment;

import gfx.GdxRenderer;

import main.GamePanel;

public class EnvironmentManager {

    GamePanel gp;
    public Lightning lightning;

    public int dayState = 0;
    public final int day = 0;
    public final int dusk = 1;
    public final int night = 2;
    public final int dawn = 3;

    public float filterAlpha = 0f;
    public int dayCounter = 0;

    public float lastDarkness = 0f;

    public float pinnedFilterAlpha = -1f;
    
    public final int dayDuration = 10800;      // 3 minute, timp * 60 (FPS) = cadre totale pentru ciclul zi/noapte
    public final int transitionDuration = 3600; // tranzitie 2 minute (3600 cadre la 60 FPS)

    float transitionSpeed = 1f / transitionDuration;

    /** How far into the night the day cycle is: 0 = day, 1 = night. Maps with their own fixed light leave it alone. */
    private float nightLevel = 0f;
    public static final float DEFAULT_NIGHT_DARKNESS = 0.95f;
    /** How dark the night gets on this map (Tiled: nightDarkness). */
    public float nightDarkness = DEFAULT_NIGHT_DARKNESS;
    public static final int WEATHER_CLEAR = 0;
    public static final int WEATHER_RAIN  = 1;
    public static final int WEATHER_STORM = 2;
    public static final int WEATHER_SNOW  = 3;

    public int weatherState = WEATHER_CLEAR;
    private int weatherTarget = WEATHER_CLEAR;
    public float weatherIntensity = 1f;
    private static final float WEATHER_FADE_SPEED = 0.008f;
    public int pinnedWeather = -1;

    public boolean weatherCycleEnabled = true;

    /**
     * The sky over the land: dry for a few minutes, then a shower, now and then a storm. It goes on
     * wherever the Heir is; maps with {@code weather = SHOWERS} show it, INDOORS ones only hear it.
     */
    private static final int DRY_MIN = 4 * 3600, DRY_MAX = 7 * 3600, WET_MIN = 5400, WET_MAX = 9000;
    private static final double STORM_CHANCE = 0.25;
    private int sky = WEATHER_CLEAR, skyTimer;
    private boolean underSky = false, indoors = false;

    private int envDebugCounter = 0;

    public EnvironmentManager(GamePanel gp) {
        this.gp = gp;
        skyTimer = between(DRY_MIN, DRY_MAX);
    }

    private static int between(int from, int to) { return from + (int) (Math.random() * (to - from)); }

    public void setup() {
        lightning = new Lightning(gp);
    }

    public int getPlayerLightRadius() {
        return lightning != null ? lightning.playerLightRadius : 7;
    }

    public void setPlayerLightRadius(int radiusTiles) {
        if (lightning != null) {
            lightning.playerLightRadius = Math.max(1, Math.min(30, radiusTiles));
        }
    }

    public void update() {
        if (pinnedFilterAlpha >= 0f) {
            filterAlpha = pinnedFilterAlpha;
        } else if (weatherCycleEnabled) {
            if (dayState == day) {
                dayCounter++;
                if (dayCounter > dayDuration) {
                    dayState = dusk;
                    dayCounter = 0;
                }
            }
            if (dayState == dusk) {
                nightLevel += transitionSpeed;
                if (nightLevel >= 1f) {
                    nightLevel = 1f;
                    dayState = night;
                }
            }
            if (dayState == night) {
                dayCounter++;
                if (dayCounter > dayDuration) {
                    dayState = dawn;
                    dayCounter = 0;
                }
            }
            if (dayState == dawn) {
                nightLevel -= transitionSpeed;
                if (nightLevel <= 0f) {
                    nightLevel = 0f;
                    dayState = day;
                }
            }
            filterAlpha = nightLevel * nightDarkness;
        }
        if (gp.lightCurtain.isThere()) filterAlpha = gp.lightCurtain.darkness(pinnedFilterAlpha >= 0f ? pinnedFilterAlpha : nightLevel * nightDarkness);

        if (--skyTimer <= 0) {
            boolean wet = sky != WEATHER_CLEAR;
            sky = wet ? WEATHER_CLEAR : Math.random() < STORM_CHANCE ? WEATHER_STORM : WEATHER_RAIN;
            skyTimer = wet ? between(DRY_MIN, DRY_MAX) : between(WET_MIN, WET_MAX);
        }
        if (underSky) setWeather(sky);

        if (weatherTarget != WEATHER_CLEAR) {
            weatherState = weatherTarget;
            if (weatherIntensity < 1f) {
                weatherIntensity = Math.min(1f, weatherIntensity + WEATHER_FADE_SPEED);
            }
        } else {
            if (weatherIntensity > 0f) {
                weatherIntensity = Math.max(0f, weatherIntensity - WEATHER_FADE_SPEED);
                if (weatherIntensity <= 0f) {
                    weatherState = WEATHER_CLEAR;
                }
            }
        }
    }

    public void setWeather(int type) {
        if (type == WEATHER_CLEAR) {
            weatherTarget = WEATHER_CLEAR;
        } else {
            weatherTarget = type;
        }
    }

    /** RAIN, STORM, SNOW, CLEAR, SHOWERS (dry with a shower every few minutes) or INDOORS (hears those showers). */
    public void setWeatherByName(String name) {
        underSky = indoors = false;
        switch (name.trim().toUpperCase()) {
            case "RAIN"  -> { pinnedWeather = WEATHER_RAIN;  setWeather(WEATHER_RAIN); }
            case "STORM" -> { pinnedWeather = WEATHER_STORM; setWeather(WEATHER_STORM); }
            case "SNOW"  -> { pinnedWeather = WEATHER_SNOW;  setWeather(WEATHER_SNOW); }
            case "SHOWERS" -> { pinnedWeather = -1; underSky = true; setWeather(sky); }
            case "INDOORS" -> { pinnedWeather = WEATHER_CLEAR; indoors = true; setWeather(WEATHER_CLEAR); }
            default      -> { pinnedWeather = WEATHER_CLEAR; setWeather(WEATHER_CLEAR); }
        }
    }

    /** Have the weather asked for at once instead of fading to it: for a map just entered. */
    public void settleWeather() {
        weatherState = weatherTarget;
        weatherIntensity = weatherTarget == WEATHER_CLEAR ? 0f : 1f;
    }

    /** The sky over the land from now on, for so many ticks. */
    public void setSky(int type, int ticks) { sky = type; skyTimer = Math.max(1, ticks); }

    /** True in a house while it rains outside. */
    public boolean isIndoors() { return indoors; }
    public boolean hearsRainOutside() { return indoors && sky != WEATHER_CLEAR; }

    public void setTimeOfDay(int state) {
        dayState = Math.max(day, Math.min(dawn, state));
        switch (dayState) {
            case day   -> nightLevel = 0f;
            case night -> nightLevel = 1f;
            case dusk  -> nightLevel = 0.47f;
            case dawn  -> nightLevel = 0.47f;
        }
        dayCounter = 0;
        useCycleLight();
    }

    /** True where day and night follow each other. */
    public boolean hasDayAndNight() { return pinnedFilterAlpha < 0f && weatherCycleEnabled; }

    /** True while it is dark outside, on a map with day and night. */
    /** 0 by day, 1 in the middle of the night, also on maps that are always equally dark. */
    public float nightLevel() { return hasDayAndNight() ? nightLevel : 0f; }

    public boolean isNight() { return hasDayAndNight() && nightLevel > 0.6f; }

    /** True while it rains or storms enough to notice, on a map with changing weather. */
    public boolean isRainy() { return hasDayAndNight() && weatherIntensity > 0.4f && (weatherState == WEATHER_RAIN || weatherState == WEATHER_STORM); }

    /** Show the time of day at once, unless this map has its own fixed light. */
    public void useCycleLight() { filterAlpha = pinnedFilterAlpha >= 0f ? pinnedFilterAlpha : nightLevel * nightDarkness; }

    /** 0..1: how much the low sun colours the evening or morning right now. */
    public float lowSun() {
        if (!hasDayAndNight() || dayState != dusk && dayState != dawn) return 0f;
        return (float) Math.sin(Math.PI * nightLevel);
    }

    public void reset() {
        setWeather(WEATHER_CLEAR);
        weatherState     = WEATHER_CLEAR;
        weatherIntensity = 0f;
        pinnedWeather    = -1;
        underSky = indoors = false;
        sky              = WEATHER_CLEAR;
        skyTimer         = between(DRY_MIN, DRY_MAX);
        weatherCycleEnabled = true;
        dayState         = day;
        filterAlpha      = nightLevel = 0f;
        nightDarkness    = DEFAULT_NIGHT_DARKNESS;
        dayCounter       = 0;
        pinnedFilterAlpha = -1f;
        if (lightning != null) lightning.clearShadowCaches();
    }

    public void draw(GdxRenderer g2) {
        float weatherDarkness = 0f;
        if (weatherState == WEATHER_RAIN) {
            weatherDarkness = 0.35f * weatherIntensity;
        } else if (weatherState == WEATHER_STORM) {
            weatherDarkness = 0.50f * weatherIntensity;
        }
        // Clouds take away part of the light there is: a rainy night is not pitch black.
        float effectiveAlpha = Math.min(0.95f, filterAlpha + weatherDarkness * (1f - filterAlpha));
        lastDarkness = effectiveAlpha;

        if (Lightning.DEBUG_LIGHT_PATH && (envDebugCounter++ % 60) == 0) {
            System.out.println("ENV_LIGHT effectiveAlpha=" + effectiveAlpha + " filterAlpha=" + filterAlpha
                + " pinnedFilterAlpha=" + pinnedFilterAlpha + " dayState=" + dayState
                + " weatherDarkness=" + weatherDarkness);
        }

        if (effectiveAlpha > 0.02f) {
            // Downscale adaptiv: reduce rezolutia overlay-ului sub sarcina mare
            if (lightning.lightDownscale < 4 && gp.currentFPS > 0 && gp.currentFPS < 30) {
                lightning.lightDownscale = 4;
            } else if (lightning.lightDownscale > 2 && (gp.currentFPS <= 0 || gp.currentFPS >= 45)) {
                lightning.lightDownscale = 2;
            }
            lightning.draw(g2, effectiveAlpha);
        }
    }
}
