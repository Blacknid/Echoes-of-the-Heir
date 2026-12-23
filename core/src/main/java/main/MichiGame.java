package main;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.controllers.Controllers;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;

import gfx.FontSystem;
import gfx.GdxRenderer;
import mobile.GamepadInputAdapter;
import mobile.TouchControlsOverlay;

/**
 * libGDX application entry point, the GPU replacement for the old Swing {@code GamePanel} game
 * loop. {@link com.badlogic.gdx.ApplicationListener#render()} is libGDX's per-frame callback,
 * driven by the LWJGL3 backend (desktop) or Android backend (later), no daemon thread or
 * {@code paintComponent}.
 *
 * <h2>Top-left pixel origin</h2>
 * The game uses Graphics2D-style coordinates: (0,0) top-left, +Y down. We flip ONCE here via an
 * {@link OrthographicCamera} sized to the window with the top edge at y=0 (see {@link #syncCamera}),
 * so every existing draw coordinate works unchanged.
 *
 * <p>Each frame: clear → {@code gp.stepUpdates(delta)} (fixed 60 UPS) → {@code gp.draw(renderer)}.
 */
public class MichiGame extends ApplicationAdapter {

    /** Design baseline resolution (legacy 1280x720); actual size follows the window. */
    public static final int BASE_W = 1280;
    public static final int BASE_H = 720;

    private OrthographicCamera camera;
    // protected (not private) so dev/screenshot harnesses in the desktop module can subclass and force
    // game state / dump debug FBOs for automated visual verification. Not used in production.
    protected GdxRenderer renderer;
    private FontSystem fonts;
    protected GamePanel gp;
    private TouchControlsOverlay touchOverlay;

    @Override
    public void create() {
        // Must run first: on Android (singleTask launch mode) a "restart" can reuse the process,
        // so util.ResourceCache's static image caches may still hold Sprites/Textures tied to the
        // previous, now-dead GL context, see ResourceCache.resetImages() for why that corrupts
        // rendering (wrong texture bound to a recycled GL id) if not cleared before anything loads.
        util.ResourceCache.resetImages();
        data.MonsterSheet.forget();
        entity.PieceArt.forget();
        tile.Plants.forget();

        // Online license activation/login, same call on every backend (desktop, Android).
        // First run on this install: ACTIVATE issues a fresh license and persists only an
        // opaque activation_id + encrypted blob (see platform.LicenseActivation). Every later
        // run: LOGIN re-confirms it. Returns null (and leaves LICENSE_KEY unset) if no save
        // server is reachable yet, the game still runs, just without cloud saves/MP this run.
        // Run on a background thread: this does a real network round trip (with multi-second
        // timeouts per fallback endpoint tried), and blocking create() on it froze the window
        // ("Not Responding") for several seconds on every launch. LICENSE_KEY is volatile and
        // only ever read later by cloud-save/friends/MP actions the player triggers manually,
        // long after the window is up, so it's safe to let this resolve in the background.
        new Thread(() -> main.Main.LICENSE_KEY = platform.LicenseActivation.ensureActivated(),
                "LicenseActivation").start();

        camera = new OrthographicCamera();
        syncCamera(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());

        // Font faces used by the game (loaded from the assets root /res/fonts).
        fonts = new FontSystem();
        registerFace("Pixeloid Sans", "res/fonts/Pixeloid Sans.ttf");
        registerFace("m5x7", "res/fonts/m5x7.ttf");
        fonts.setDefaultFace("Pixeloid Sans");

        renderer = new GdxRenderer(camera, fonts);

        // MOD PRE-INIT: discover and boot /mods once, BEFORE the world is sized, so a mod's
        // config-phase calls (e.g. ModApi.setTileDimensions) take effect before setupGame() reads
        // Config.tileSize. No-op with no /mods folder, and never runs on the headless server (see
        // mod.ModLoader). Wrapped so a broken mod can't stop the game from starting.
        try { mod.ModLoader.preInit(); }
        catch (Throwable t) { System.out.println("[ModLoader] preInit error: " + t.getMessage()); }

        // Build the game and run its one-time setup (loads maps, entities, pools, etc.).
        gp = new GamePanel();
        gp.config.loadConfig();
        gp.applyFpsTarget(gp.config.fpsTarget);
        gp.setupGame();
        if (util.ResourceCache.getDevSourceDir() != null) gp.liveReload = new util.LiveReload(gp, util.ResourceCache.getDevSourceDir());
        gp.startGameThread(); // no-op now; kept for API parity

        // MOD BOOT: fire the "ready" event with the live GamePanel so mods can do world-dependent
        // setup, and leave their per-event handlers active for the game loop to call. No-op if no
        // mods loaded during preInit.
        try { mod.ModLoader.boot(gp); }
        catch (Throwable t) { System.out.println("[ModLoader] boot error: " + t.getMessage()); }

        // Route input to both handlers (key + mouse) via a multiplexer. On Android, the touch
        // overlay's Stage goes first so it can consume taps on its own widgets (joystick/action
        // buttons) before they'd otherwise reach MouseHandler as world-taps.
        InputMultiplexer mux = new InputMultiplexer();
        boolean isAndroid = Gdx.app.getType() == Application.ApplicationType.Android;
        if (isAndroid) {
            touchOverlay = new TouchControlsOverlay(gp);
            mux.addProcessor(touchOverlay.getStage());
        }
        mux.addProcessor(gp.keyH);
        mux.addProcessor(gp.mouseH);
        Gdx.input.setInputProcessor(mux);

        // Gamepad support coexists with touch/keyboard, same shared input fields, no
        // exclusivity logic needed. Harmless no-op if no controller is paired.
        Controllers.addListener(new GamepadInputAdapter(gp));

        Gdx.app.log("MichiGame", "create() OK — GL " + Gdx.gl.glGetString(GL20.GL_VERSION)
            + ", window " + Gdx.graphics.getWidth() + "x" + Gdx.graphics.getHeight());
    }

    private void registerFace(String name, String path) {
        com.badlogic.gdx.files.FileHandle fh = Gdx.files.internal(path);
        if (fh.exists()) fonts.registerFace(name, fh);
        else Gdx.app.log("MichiGame", "Font face missing: " + path);
    }

    /**
 * Configure the camera + GL viewport for Moonshire-style integer-scaled rendering, identical for
     * windowed and fullscreen.
     *
     * <p>We pick the largest whole-number {@code pixelScale} the window can FULLY support, then the
     * world is always drawn at that exact integer magnification (crisp pixel art, no fractional
 * sampling). Any space left over because the window isn't an exact multiple is NOT letterboxed
     * it becomes extra LOGICAL pixels, which the tile culling turns into MORE visible map tiles. So a
     * window that is 2.4x wide and a clean 2x tall renders the world at a crisp 2x and the leftover
     * 0.4x of width fills with additional tiles.
     *
     * <p>Scale is {@code floor(min(widthRatio, heightRatio))}: we only step up to Nx once a COMPLETE
     * Nx of the 1280x720 baseline fits on BOTH axes, so the extra screen area only ever ADDS tiles and
     * never hides any of the baseline view. Consequence: a "2x" WINDOW often stays at 1x because the OS
 * title bar steals a few px of height (so a full 2x of 720 doesn't fit), fullscreen has no chrome,
     * so it reaches 2x/3x cleanly. This is the intended trade-off (never crop the baseline view).
     */
    private void syncCamera(int deviceW, int deviceH) {
        // Choose the integer magnification from how far the window has zoomed past the baseline. Use
        // the SMALLER axis ratio as the ceiling (so we never zoom in so far that the logical view drops
        // below the 1280x720 baseline on either axis, the extra screen must only ever ADD tiles, never
        // remove them), but FLOOR it so we step up to Nx exactly when a full Nx of baseline fits.
        double fitRatio = Math.min(deviceW / (double) BASE_W, deviceH / (double) BASE_H);
        int pixelScale = Math.max(1, (int) Math.floor(fitRatio));

        int logicalW = deviceW / pixelScale;
        int logicalH = deviceH / pixelScale;
        int usedW = logicalW * pixelScale;
        int usedH = logicalH * pixelScale;
        int marginX = (deviceW - usedW) / 2;
        int marginY = (deviceH - usedH) / 2;

        camera.setToOrtho(true, logicalW, logicalH); // yDown = true, box sized in logical px
        camera.update();
        Gdx.gl.glViewport(marginX, marginY, usedW, usedH);
        if (renderer != null) renderer.setWorldViewport(marginX, marginY, usedW, usedH);

        if (gp != null) {
            gp.applyNewResolution(logicalW, logicalH, pixelScale, marginX, marginY, deviceW, deviceH);
        }
    }

    @Override
    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        syncCamera(width, height);
        if (touchOverlay != null) touchOverlay.getStage().getViewport().update(width, height, true);
        if (touchOverlay != null) touchOverlay.layout();
    }

    @Override
    public void render() {
        try {
            frame();
        } catch (RuntimeException | Error e) {
            broke(e);
            throw e;
        }
    }

    /** What happened goes to a file, and map edits that were not saved are kept. */
    private void broke(Throwable e) {
        StringBuilder text = new StringBuilder("Echoes of the Heir broke on " + java.time.LocalDateTime.now().withNano(0) + "\n");
        try {
            text.append("Map: ").append(gp.mapManager.currentMapId).append(", state ").append(gp.gameState).append(gp.mapEditor.isActive() ? ", in the map editor" : "").append('\n');
            String kept = gp.mapEditor.rescueEdits();
            if (kept != null) text.append("Unsaved map edits are in ").append(kept).append(". The map editor offers them next time.\n");
        } catch (Exception | Error also) {
            text.append("Unsaved map edits could not be kept: ").append(also).append('\n');
        }
        java.io.StringWriter trace = new java.io.StringWriter();
        e.printStackTrace(new java.io.PrintWriter(trace));
        text.append('\n').append(trace);
        System.out.println(text);
        try {
            java.nio.file.Files.writeString(new java.io.File("crash_log.txt").toPath(), text);
        } catch (java.io.IOException | RuntimeException ignored) { } // no place to write to, as on a phone
    }

    private void frame() {
        // Clear to the current map background (or atmospheric dark), replacing the old
        // back-buffer clear in drawToTempScreen.
        gfx.Color bg = (gp != null && gp.mapManager != null && gp.mapManager.mapBackgroundColor != null)
            ? gp.mapManager.mapBackgroundColor : new gfx.Color(8, 6, 14);
        Gdx.gl.glClearColor(bg.getRed() / 255f, bg.getGreen() / 255f, bg.getBlue() / 255f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        if (gp == null) return;

        // Dancing-lights hunt: F-key kill-switches (polled here so they work regardless of game
        // state / the KeyHandler). See gfx.shader.LightDebug + ui.LightDebugHud.
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.F5))  gfx.shader.LightDebug.hud        = !gfx.shader.LightDebug.hud;
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.F6))  gfx.shader.LightDebug.freezeTime = !gfx.shader.LightDebug.freezeTime;
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.F7))  gfx.shader.LightDebug.noDetail   = !gfx.shader.LightDebug.noDetail;
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.F8))  gfx.shader.LightDebug.noBloom    = !gfx.shader.LightDebug.noBloom;
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.F9))  gfx.shader.LightDebug.noShadows  = !gfx.shader.LightDebug.noShadows;
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.F10)) gfx.shader.LightDebug.noRim      = !gfx.shader.LightDebug.noRim;

        // Touch overlay reads/writes KeyHandler/MouseHandler fields before stepUpdates() consumes
        // them this frame, exactly like a physical key/mouse event would have already arrived.
        if (touchOverlay != null) touchOverlay.act(Gdx.graphics.getDeltaTime());

        // Fixed-timestep simulation, then render this frame.
        gp.stepUpdates(Gdx.graphics.getDeltaTime());

        // Memory flashback freezes updates but must still render; gp.draw handles state internally.
        // Use the LOGICAL resolution (not device px), the camera/viewport magnify it by pixelScale.
        renderer.begin(gp.screenWidth, gp.screenHeight);
        gp.draw(renderer);
        renderer.end();

        if (touchOverlay != null) touchOverlay.draw();
        gp.cursor.update();
    }

    @Override
    public void dispose() {
        // Closing the window with X (or Android killing the Activity) used to silently drop all
        // progress since the last manual save. Disk-only, and only while actually in a run:
        // saving from the title screen would overwrite a real save with default state, the
        // game-over screen would persist a dead run, and multiplayer state belongs to the server.
        // "Quit without saving" is unaffected — that path returns to the title screen first.
        if (gp != null && gp.mapEditor.isTesting()) gp.mapEditor.backFromTest(); // the game before the test is the one to keep
        if (gp != null && gp.saveLoad != null && !gp.multiplayerMode
                && gp.gameState != GamePanel.titleState
                && gp.gameState != GamePanel.gameOverState) {
            try {
                gp.passage.finish();
                gp.saveLoad.saveOnExit();
            } catch (RuntimeException e) {
                Gdx.app.log("MichiGame", "Save-on-exit failed: " + e.getMessage());
            }
        }
        if (renderer != null) renderer.dispose();
        if (fonts != null) fonts.dispose();
        if (touchOverlay != null) touchOverlay.dispose();
    }
}
