package environment;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.shader.ShaderPipeline;
import main.GamePanel;

/**
 * Pixelated light beams falling across a map, and for sunny ones the shade drifting over the ground.
 * Chosen per map with the {@code lightBeams} property in Tiled: sun, moon, cave or lush. The light of sun spots, see
 * {@link tile.IT_SunSpot}, is drawn here too. The drawing is in {@code res/shaders/beams.frag}; it runs on every graphics level.
 */
public final class LightBeams {

    /**
     * @param lean   how far a beam moves sideways for each pixel down
     * @param width  of a beam, and {@code length} of the patches it is broken into, in dots
     * @param beam   strongest alpha of the light, {@code shade} of the dark patches
     * @param when   seen in daylight, in the dark, or always, as through a hole in the roof of a cave
     * @param inside they end where the rock around a cave begins
     * @param big    dots as big as those of the pictures, not half of that
     */
    private record Style(Color color, float lean, float width, float length, float drift, float beam, float shade, When when, boolean inside, boolean big) {}
    private enum When { DAY, DARK, ALWAYS }

    private static Style style(String name) {
        return switch (name) {
            case "sun"  -> new Style(new Color(255, 236, 170), 0.55f, 34f, 130f, 0.03f, 0.26f, 0.20f, When.DAY, false, false);
            case "moon" -> new Style(new Color(130, 170, 255), 0.45f, 22f, 120f, 0.02f, 0.20f, 0f, When.DARK, false, false);
            case "cave" -> new Style(new Color(110, 225, 215), 0.28f, 20f, 90f, 0.02f, 0.24f, 0f, When.DARK, false, false);
            case "lush" -> new Style(new Color(255, 244, 178), 0.32f, 15f, 75f, 0.015f, 0.30f, 0f, When.ALWAYS, true, true);
            default     -> null;
        };
    }

    private static final int SPOTS = 6;                // sun spots on the screen at once, see u_spots in beams.frag
    private static final float SPOT = 0.32f;           // their strongest alpha
    private static final float LEAN = 0.32f;           // of their beam, on maps without beams

    private static final float STEPS_PER_SECOND = 8f; // the light moves in small jumps, like animated pixels

    private final GamePanel gp;
    private Style style;
    private int ticks = 0;
    private ShaderProgram shader;
    private boolean failed = false;
    private Sprite white;

    // The beams are worked out on a small picture, one pixel per pixel of the sheets and a bit larger than the
    // view. It is only drawn again when the light moves a step or the view leaves it.
    private static final int MARGIN = 24; // pixels of the sheets
    private FrameBuffer layer;
    private int layerLeft, layerTop, drawnStep;
    private float drawnLow;
    private Style drawnStyle;
    private final RoomMask room;
    private final tile.IT_SunSpot[] spots = new tile.IT_SunSpot[SPOTS];
    private int seen;                                  // so many of them

    public LightBeams(GamePanel gp) {
        this.gp = gp;
        room = new RoomMask(gp);
    }

    /** The style of the map just loaded; null or an unknown name means none. */
    public void set(String name) {
        room.forget();
        style = name == null ? null : style(name.trim().toLowerCase());
        if (name != null && style == null) System.out.println("MapObjectLoader: unknown lightBeams '" + name + "' (sun, moon, cave, lush)");
    }

    public void update() {
        ticks++;
        if (ticks % 90 == 0 && gp.mapEditor.isActive()) room.forget(); // somebody may be drawing a wall
    }

    private void findSpots() {
        seen = 0;
        for (tile.interactiveTile t : gp.iTile)
            if (t instanceof tile.IT_SunSpot s && seen < SPOTS && gp.isEntityInViewport(s, s.half() * 3 + gp.tileSize * 3)) spots[seen++] = s;
    }

    public void draw(GdxRenderer g2) {
        if (failed) return;
        findSpots();
        if (style == null && seen == 0) return;
        float dark = gp.eManager.lastDarkness, rain = gp.eManager.weatherState == EnvironmentManager.WEATHER_CLEAR ? 0f : gp.eManager.weatherIntensity;
        float strength = style == null ? 0f : style.when == When.ALWAYS ? 1f : style.when == When.DAY ? 1f - (dark - 0.25f) / 0.3f : dark / 0.5f;
        strength = Math.max(0f, Math.min(1f, strength)) * (1f - 0.8f * rain);
        if (strength < 0.02f && seen == 0) return;
        if (shader == null) {
            shader = ShaderPipeline.beams();
            failed = shader == null;
            if (failed) return;
            white = whitePixel();
        }
        int px = Math.max(1, (int) Math.round(gp.scale));
        int left = Math.floorDiv(gp.viewLeft(), px), top = Math.floorDiv(gp.viewTop(), px);
        int w = gp.screenWidth / px + 2, h = gp.screenHeight / px + 2;
        int step = (int) (ticks / 60f * STEPS_PER_SECOND);
        float low = style != null && style.when == When.DAY ? Math.round(gp.eManager.lowSun() * 32f) / 32f : 0f;
        boolean fits = layer != null && layer.getWidth() == w + MARGIN * 2 && layer.getHeight() == h + MARGIN * 2;
        if (!fits || step != drawnStep || low != drawnLow || style != drawnStyle
                || left < layerLeft || top < layerTop || left > layerLeft + MARGIN * 2 || top > layerTop + MARGIN * 2) {
            if (!fits) {
                if (layer != null) layer.dispose();
                layer = new FrameBuffer(Pixmap.Format.RGBA8888, w + MARGIN * 2, h + MARGIN * 2, false);
                layer.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            }
            layerLeft = left - MARGIN;
            layerTop = top - MARGIN;
            drawnStep = step;
            drawnLow = low;
            drawnStyle = style;
            drawLayer(g2, strength);
        }
        g2.drawOffscreen(layer, layerLeft * px - gp.viewLeft(), layerTop * px - gp.viewTop(), layer.getWidth() * px, layer.getHeight() * px);
    }

    private void drawLayer(GdxRenderer g2, float strength) {
        Style s = style;
        Texture mask = s == null || s.inside ? room.picture() : null;
        g2.setAlpha(1f);
        g2.beginOffscreen(layer);
        g2.useShader(shader, u -> {
            u.setUniformf("u_camera", layerLeft, layerTop);
            u.setUniformf("u_time", drawnStep / STEPS_PER_SECOND);
            if (mask != null) {
                mask.bind(1);
                Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
            }
            u.setUniformi("u_room", mask == null ? 0 : 1);
            u.setUniformf("u_land", mask == null ? 0f : gp.tileM.currentMapCols * 16f, mask == null ? 0f : gp.tileM.currentMapRows * 16f);
            putSpots(u);
            Color c = s == null ? tile.IT_SunSpot.SUN : s.color;     // golden in the evening
            u.setUniformf("u_color", c.getRed() / 255f, c.getGreen() / 255f * (1f - 0.25f * drawnLow), c.getBlue() / 255f * (1f - 0.45f * drawnLow));
            u.setUniformf("u_coarse", s == null || s.big ? 1f : 0f);
            if (s == null) u.setUniformf("u_shape", LEAN, 15f, 75f, 0f);
            else u.setUniformf("u_shape", s.lean, s.width, s.length, s.drift);
            u.setUniformf("u_beam", s == null ? 0f : s.beam * strength);
            u.setUniformf("u_shade", s == null ? 0f : s.shade * strength);
        });
        g2.drawImage(white, 0, 0, layer.getWidth(), layer.getHeight());
        g2.clearShader();
        g2.endOffscreen(layer);
    }

    private void putSpots(ShaderProgram u) {
        float px = gp.tileSize / 16f, moon = tile.IT_SunSpot.moon(gp);
        for (int i = 0; i < SPOTS; i++) {
            tile.IT_SunSpot s = i < seen ? spots[i] : null;
            if (s == null) u.setUniformf("u_spots[" + i + "]", 0f, 0f, 0f, 0f);
            else u.setUniformf("u_spots[" + i + "]", s.middleX() / px, s.middleY() / px, s.half() / px, s.leaves ? 1f : 0f);
        }
        Color a = tile.IT_SunSpot.SUN, b = tile.IT_SunSpot.MOON;
        u.setUniformf("u_spotColor", (a.getRed() + (b.getRed() - a.getRed()) * moon) / 255f, (a.getGreen() + (b.getGreen() - a.getGreen()) * moon) / 255f,
            (a.getBlue() + (b.getBlue() - a.getBlue()) * moon) / 255f, SPOT * tile.IT_SunSpot.strength(gp));
    }

    private static Sprite whitePixel() {
        Pixmap pm = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pm.setColor(1f, 1f, 1f, 1f);
        pm.fill();
        Sprite s = new Sprite(new Texture(pm));
        pm.dispose();
        return s;
    }
}
