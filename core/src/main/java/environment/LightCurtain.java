package environment;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;

import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.shader.ShaderPipeline;
import main.GamePanel;

/**
 * The great light in the mouth of a cave that is on the same map as the land outside: whoever is on one side sees
 * nothing of the other. Set in Tiled with an object {@code LightCurtain} in the layer Events: its middle is where the
 * light stands, the cave is below it. There can be one on a map. Nothing happens over time here, only the hero's place
 * counts, so they can stop or turn around in it. The drawing is in {@code res/shaders/curtain.frag}.
 *
 * <p>The cave has a light and an air of its own, whatever the map says; it changes while the hero is in the great light. In Tiled the
 * object can say {@code ambientLight}, {@code nightColor} and {@code particles}, like a map.
 */
public final class LightCurtain {

    private static final float STEPS_PER_SECOND = 8f;
    private static final float DARK_AT = 3.4f, OPEN_AT = -1f;     // tiles into the cave: from here on it is as dark as it gets, and up to here as light as outside
    private static final int REACH = 17;                          // tiles; from further outside nobody sees it

    private final GamePanel gp;
    private int x, y;                                             // world pixels
    private float dark;
    private gfx.Color night, nightOutside;                        // the second one while the first one is used, else null
    private String air, airOutside;
    private boolean there, failed, inside;
    private ShaderProgram shader;
    private Sprite white;

    public LightCurtain(GamePanel gp) { this.gp = gp; }

    /** Before the events of a map are loaded. */
    public void forget() { there = false; }

    /** The settings of a map have been read, this one's again or those of the next: they are what is outside now. */
    public void settingsRead() { inside = false; }

    /** @param dark how dark the cave is, 0 to 1; @param air its particles */
    public void set(int middleX, int middleY, float dark, gfx.Color night, String air) {
        x = middleX;
        y = middleY;
        this.dark = dark;
        this.night = night;
        this.air = air;
        there = true;
    }

    /** How many tiles the one we look at is in the cave; less than 0 outside. */
    private float deep() {
        int at = gp.mapEditor.isActive() ? gp.cameraWorldY : gp.player.worldY;
        return (at + gp.tileSize / 2f - y) / gp.tileSize;
    }

    public boolean isThere() { return there; }

    /** The darkness of the map, or that of the cave for who is in there. Every tick. */
    public float darkness(float ofMap) {
        float k = Math.max(0f, Math.min(1f, (deep() - OPEN_AT) / (DARK_AT - OPEN_AT)));
        if (k > 0.5f) goIn(); else goOut();
        return ofMap + (Math.max(ofMap, dark) - ofMap) * k * k * (3 - 2 * k);
    }

    private void goIn() {
        Lightning light = gp.eManager.lightning;
        if (light != null && light.nightColor() != night) { // also if the map has set its own again meanwhile
            nightOutside = light.nightColor();
            light.setNightColor(night);
        }
        if (!inside || !java.util.Objects.equals(gp.ambientParticles.asked(), air)) {
            airOutside = gp.ambientParticles.asked();
            gp.ambientParticles.set(air);
        }
        inside = true;
    }

    private void goOut() {
        if (!inside) return;
        inside = false;
        Lightning light = gp.eManager.lightning;
        if (light != null && light.nightColor() == night) light.setNightColor(nightOutside);
        if (java.util.Objects.equals(gp.ambientParticles.asked(), air)) gp.ambientParticles.set(airOutside);
    }

    /** Over the finished world, below the HUD. */
    public void draw(GdxRenderer g2) {
        if (!there || failed || gp.mapEditor.isActive()) return;
        int heroX = gp.player.worldX + gp.tileSize / 2, heroY = gp.player.worldY + gp.tileSize / 2;
        if (y - heroY > REACH * gp.tileSize) return;
        if (shader == null) {
            shader = ShaderPipeline.curtain();
            failed = shader == null;
            if (failed) return;
        }
        if (white == null) white = whitePixel();
        float s = 64f / gp.tileSize;
        gp.beginDialogueCamera(g2);
        g2.setAlpha(1f);
        g2.setBlendMode(GdxRenderer.BLEND_OVER_LIT);
        g2.useShader(shader, u -> {
            u.setUniformf("u_view", (gp.viewLeft() - x) * s, (gp.viewTop() - y) * s);
            u.setUniformf("u_hero", (heroX - x) * s, (heroY - y) * s);
            u.setUniformf("u_scale", s);
            u.setUniformf("u_time", (int) (gp.ticks() / 60f * STEPS_PER_SECOND) / STEPS_PER_SECOND % 1000f);
        });
        int m = gp.tileSize;                                      // the dialogue camera may look a bit further
        g2.drawImage(white, -m, -m, gp.screenWidth + m * 2, gp.screenHeight + m * 2);
        g2.clearShader();
        g2.setBlendMode(GdxRenderer.BLEND_NORMAL);
        gp.endDialogueCamera(g2);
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
