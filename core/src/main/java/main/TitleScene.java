package main;

import environment.EnvironmentManager;

/**
 * The world behind the title menu: the real village at dusk, with the camera slowly drifting along
 * the market.
 *
 * <p>It borrows the one shared world. Every way out of the title rebuilds that world first
 * ({@link GamePanel#resetSession()}), which calls {@link #stop()} through resetGame(true).
 */
public final class TitleScene {

    // Change these to film another place.
    private static final String MAP = "canvas_village";
    private static final float CENTER_COL = 45f, CENTER_ROW = 30f; // middle of the shot
    private static final float DRIFT_COLS = 2.5f;                  // how far it wanders to each side
    private static final int   DRIFT_TICKS = 60 * 60;              // one full trip there and back
    private static final float DUSK = 0.42f;                       // 0 = day, 0.95 = darkest night
    private static final String PARTICLES = "pollen, petals";

    private final GamePanel gp;
    private boolean live, failed;
    private int ticks;

    TitleScene(GamePanel gp) { this.gp = gp; }

    public boolean isLive() { return live; }

    /** Each tick on the title screen. Starts itself once the world is free to use. */
    void update() {
        if (gp.multiplayerMode || Headless.isEnabled()) { stop(); return; }
        if (!live) {
            if (failed || gp.ui.continueLoading) return; // a save is about to fill the world
            start();
            if (!live) return;
        }
        ticks++;
        aim(CENTER_COL + DRIFT_COLS * (float) Math.sin(ticks * 2 * Math.PI / DRIFT_TICKS), CENTER_ROW);
        gp.tickScenery();
    }

    private void start() {
        map.MapManager maps = gp.mapManager;
        if (!maps.mapRegistry.containsKey(MAP)) { failed = true; return; }
        boolean loading = maps.loadingGame;
        maps.loadingGame = true; // no map title, message or quest news for this visit
        try {
            maps.changeMap(MAP, -1, -1);
        } finally {
            maps.loadingGame = loading;
        }
        maps.pendingActTitle = "";
        gp.questManager.clearQuests();
        gp.ui.clearMessages();

        gp.eManager.weatherCycleEnabled = false;
        gp.eManager.setWeather(EnvironmentManager.WEATHER_CLEAR);
        gp.eManager.pinnedWeather = EnvironmentManager.WEATHER_CLEAR;
        gp.eManager.pinnedFilterAlpha = gp.eManager.filterAlpha = DUSK;
        gp.fireflyLayer.spawningEnabled = true;
        gp.ambientParticles.set(PARTICLES);
        gp.cameraLocked = true;
        ticks = 0;
        aim(CENTER_COL, CENTER_ROW);
        live = true;
    }

    /** Let go of the camera and the world. Safe to call at any time. */
    public void stop() {
        if (live) gp.cameraLocked = false;
        live = false;
    }

    /** Center the view on a tile, without ever showing past the edge of the map. */
    private void aim(float col, float row) {
        int left = clamp(Math.round(col * gp.tileSize) - gp.screenWidth / 2, gp.tileM.currentMapCols * gp.tileSize - gp.screenWidth);
        int top = clamp(Math.round(row * gp.tileSize) - gp.screenHeight / 2, gp.tileM.currentMapRows * gp.tileSize - gp.screenHeight);
        gp.cameraWorldX = left + gp.player.screenX;
        gp.cameraWorldY = top + gp.player.screenY;
    }

    private static int clamp(int v, int max) { return Math.max(0, Math.min(v, Math.max(0, max))); }
}
