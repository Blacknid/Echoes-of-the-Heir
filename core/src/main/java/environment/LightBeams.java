package environment;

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
 * Chosen per map with the {@code lightBeams} property in Tiled: sun, moon, cave or lush. The drawing is in
 * {@code res/shaders/beams.frag}; it runs on every graphics level.
 */
public final class LightBeams {

    /**
     * @param lean   how far a beam moves sideways for each pixel down
     * @param width  of a beam, and {@code length} of the patches it is broken into, in art pixels
     * @param beam   strongest alpha of the light, {@code shade} of the dark patches
     * @param when   seen in daylight, in the dark, or always, as through a hole in the roof of a cave
     */
    private record Style(Color color, float lean, float width, float length, float drift, float beam, float shade, When when) {}
    private enum When { DAY, DARK, ALWAYS }

    private static Style style(String name) {
        return switch (name) {
            case "sun"  -> new Style(new Color(255, 236, 170), 0.55f, 34f, 130f, 0.03f, 0.26f, 0.20f, When.DAY);
            case "moon" -> new Style(new Color(130, 170, 255), 0.45f, 22f, 120f, 0.02f, 0.20f, 0f, When.DARK);
            case "cave" -> new Style(new Color(110, 225, 215), 0.28f, 20f, 90f, 0.02f, 0.24f, 0f, When.DARK);
            case "lush" -> new Style(new Color(255, 244, 178), 0.32f, 30f, 150f, 0.015f, 0.30f, 0f, When.ALWAYS);
            default     -> null;
        };
    }

    private static final float STEPS_PER_SECOND = 8f; // the light moves in small jumps, like animated pixels

    private final GamePanel gp;
    private Style style;
    private int ticks = 0;
    private ShaderProgram shader;
    private boolean failed = false;
    private Sprite white;

    // The beams are worked out on a small picture, one pixel per art pixel and a bit larger than the
    // view. It is only drawn again when the light moves a step or the view leaves it.
    private static final int MARGIN = 24; // art pixels
    private FrameBuffer layer;
    private int layerLeft, layerTop, drawnStep;
    private float drawnLow;
    private Style drawnStyle;

    public LightBeams(GamePanel gp) { this.gp = gp; }

    /** The style of the map just loaded; null or an unknown name means none. */
    public void set(String name) {
        style = name == null ? null : style(name.trim().toLowerCase());
        if (name != null && style == null) System.out.println("MapObjectLoader: unknown lightBeams '" + name + "' (sun, moon, cave, lush)");
    }

    public void update() { ticks++; }

    public void draw(GdxRenderer g2) {
        if (style == null || failed) return;
        float dark = gp.eManager.lastDarkness, rain = gp.eManager.weatherState == EnvironmentManager.WEATHER_CLEAR ? 0f : gp.eManager.weatherIntensity;
        float strength = style.when == When.ALWAYS ? 1f : style.when == When.DAY ? 1f - (dark - 0.25f) / 0.3f : dark / 0.5f;
        strength = Math.max(0f, Math.min(1f, strength)) * (1f - 0.8f * rain);
        if (strength < 0.02f) return;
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
        float low = style.when == When.DAY ? Math.round(gp.eManager.lowSun() * 32f) / 32f : 0f;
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
            drawLayer(g2);
        }
        g2.setAlpha(strength);
        g2.drawOffscreen(layer, layerLeft * px - gp.viewLeft(), layerTop * px - gp.viewTop(), layer.getWidth() * px, layer.getHeight() * px);
        g2.setAlpha(1f);
    }

    private void drawLayer(GdxRenderer g2) {
        Style s = style;
        g2.setAlpha(1f);
        g2.beginOffscreen(layer);
        g2.useShader(shader, u -> {
            u.setUniformf("u_camera", layerLeft, layerTop);
            u.setUniformf("u_time", drawnStep / STEPS_PER_SECOND);
            // golden in the evening
            u.setUniformf("u_color", s.color.getRed() / 255f, s.color.getGreen() / 255f * (1f - 0.25f * drawnLow), s.color.getBlue() / 255f * (1f - 0.45f * drawnLow));
            u.setUniformf("u_shape", s.lean, s.width, s.length, s.drift);
            u.setUniformf("u_beam", s.beam);
            u.setUniformf("u_shade", s.shade);
        });
        g2.drawImage(white, 0, 0, layer.getWidth(), layer.getHeight());
        g2.clearShader();
        g2.endOffscreen(layer);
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
