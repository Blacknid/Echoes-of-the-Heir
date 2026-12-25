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
 */
public final class LightCurtain {

    private static final float STEPS_PER_SECOND = 8f;
    private static final int REACH = 17;                          // tiles; from further outside nobody sees it

    private final GamePanel gp;
    private int x, y;                                             // world pixels
    private boolean there, failed;
    private ShaderProgram shader;
    private Sprite white;

    public LightCurtain(GamePanel gp) { this.gp = gp; }

    /** For the next map. */
    public void forget() { there = false; }

    public void set(int middleX, int middleY) {
        x = middleX;
        y = middleY;
        there = true;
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
            white = whitePixel();
        }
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
