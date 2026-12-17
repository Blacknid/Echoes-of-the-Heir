package environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.shader.ShaderPipeline;
import main.GamePanel;
import tile.IT_Prop;

/**
 * The puddles of a map: each has its own shape, always at the same place, and mirrors the sky, the
 * people and the trees behind it. A shape is a picture of how wet it must be before each art pixel is
 * under water; {@code res/shaders/puddle.frag} does the rest. {@link Weather} says how wet it is.
 */
final class Puddles {

    private static final int W = 96, H = 48;       // room for the largest, in art pixels
    private static final int DRY = 255;
    private static final float FULL = 0.86f;       // pixels that need more than this only get damp

    private static final class Puddle {
        int x, y;                                  // top left corner, in art pixels
        float rx, ry;
        int seed;
        byte[] shape;                              // made when first seen
        boolean empty;
        Sprite picture;
    }

    private final GamePanel gp;
    private final List<Puddle> all = new ArrayList<>();
    private final List<Puddle> inView = new ArrayList<>();
    private final List<Texture> old = new ArrayList<>();
    private boolean[][] bare = new boolean[0][0];  // open ground, where water may lie
    private int tileSize = 32;

    private ShaderProgram shader;
    private boolean failed = false;
    private FrameBuffer mirror;

    Puddles(GamePanel gp) { this.gp = gp; }

    void clear() {
        for (Puddle p : all) if (p.picture != null) old.add(p.picture.texture()); // thrown away while drawing
        all.clear();
        inView.clear();
    }

    /** @param bare open ground, {@code worn} = earth or stone rather than grass: more puddles there */
    void place(boolean[][] bare, boolean[][] worn, int tileSize) {
        clear();
        this.bare = bare;
        this.tileSize = tileSize;
        int cols = bare.length, rows = cols == 0 ? 0 : bare[0].length;
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            if (!bare[c][r]) continue;
            Random random = new Random(Weather.hash(c, r) * 31L + c);
            if (random.nextFloat() > (worn[c][r] ? 0.15f : 0.03f)) continue;
            float roll = random.nextFloat();
            Puddle p = new Puddle();
            p.rx = roll < 0.45f ? 7 + random.nextFloat() * 6 : roll < 0.82f ? 15 + random.nextFloat() * 9 : 27 + random.nextFloat() * 12;
            p.ry = p.rx * (0.36f + random.nextFloat() * 0.12f);
            p.x = c * tileSize + random.nextInt(tileSize) - W / 2;
            p.y = r * tileSize + random.nextInt(tileSize) - H / 2;
            p.seed = random.nextInt(4096);
            boolean room = true;
            for (int i = all.size() - 1; i >= 0 && room; i--) {
                Puddle q = all.get(i);
                room = Math.abs(p.x - q.x) > p.rx + q.rx + 12 || Math.abs(p.y - q.y) > p.ry + q.ry + 12;
            }
            if (room) all.add(p);
        }
    }

    private boolean bareAt(int x, int y) {
        int c = Math.floorDiv(x, tileSize), r = Math.floorDiv(y, tileSize);
        return c >= 0 && r >= 0 && c < bare.length && r < bare[0].length && bare[c][r];
    }

    private static final int REACH = 12;

    /** How far it is to the nearest place where no water may lie, up to {@link #REACH}. */
    private float room(int x, int y) {
        int c = Math.floorDiv(x, tileSize), r = Math.floorDiv(y, tileSize), i = x - c * tileSize, j = y - r * tileSize;
        float nearest = REACH;
        for (int dc = -1; dc <= 1; dc++) for (int dr = -1; dr <= 1; dr++) {
            if (dc == 0 && dr == 0 || bareAt(x + dc * tileSize, y + dr * tileSize)) continue;
            float dx = dc < 0 ? i : dc > 0 ? tileSize - 1 - i : 0, dy = dr < 0 ? j : dr > 0 ? tileSize - 1 - j : 0;
            nearest = Math.min(nearest, (float) Math.sqrt(dx * dx + dy * dy));
        }
        return nearest;
    }

    /** An oval pulled out of shape by noise, kept clear of walls, water and whatever lies on the ground. */
    private byte[] shape(Puddle p) {
        if (p.shape != null) return p.shape;
        byte[] shape = new byte[W * H];
        int wet = 0;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float dx = (x + 0.5f - W / 2f) / p.rx, dy = (y + 0.5f - H / 2f) / p.ry;
            float f = 1f - (float) Math.sqrt(dx * dx + dy * dy);
            int value = DRY, wx = p.x + x, wy = p.y + y;
            if (f > -1f && x > 0 && y > 0 && x < W - 1 && y < H - 1 && bareAt(wx, wy)) {
                f += (Weather.noise(wx / 13f + p.seed, wy / 7f) - 0.5f) * 0.95f + (Weather.noise(wx / 5f, wy / 3.2f + p.seed) - 0.5f) * 0.35f;
                int border = Math.min(Math.min(x, W - 1 - x), Math.min(y, H - 1 - y)); // of the picture
                f = Math.min(f, Math.min(room(wx, wy), border) / 14f - 0.34f + (Weather.noise(wx / 6f + 50, wy / 4f + p.seed) - 0.5f) * 0.55f);
                value = Math.round((1f - Math.min(0.9f, f / 0.65f)) * FULL * 254f);
            }
            if (value < FULL * 254f) wet++;
            shape[y * W + x] = (byte) Math.min(DRY, value);
        }
        p.empty = wet < 24;
        return p.shape = shape;
    }

    /** Is this spot (art pixels of the world) under water? */
    boolean at(int x, int y, float wetness) {
        for (Puddle p : inView) {
            int i = x - p.x, j = y - p.y;
            if (i >= 0 && j >= 0 && i < W && j < H && (shape(p)[j * W + i] & 255) / 255f < wetness * FULL && !p.empty) return true;
        }
        return false;
    }

    /** Which puddles are near the view (art pixels). */
    void look(int left, int top, int w, int h) {
        inView.clear();
        for (Puddle p : all) {
            if (!p.empty && p.x < left + w + 8 && p.y < top + h + 8 && p.x + W > left - 8 && p.y + H > top - 8) inView.add(p);
        }
    }

    // --- drawing ---

    void draw(GdxRenderer g2, float wetness, float rain, long ticks, float clouds, float flash) {
        for (Texture t : old) t.dispose();
        old.clear();
        if (failed || inView.isEmpty()) return;
        if (shader == null) {
            shader = ShaderPipeline.puddle();
            failed = shader == null;
            if (failed) return;
        }
        int px = Math.max(1, (int) Math.round(gp.scale));
        int left = gp.viewLeft(), top = gp.viewTop();
        drawMirror(g2, px, Math.floorDiv(left, px), Math.floorDiv(top, px));
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE1);
        mirror.getColorBufferTexture().bind();
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        g2.setAlpha(1f);
        g2.useShader(shader, u -> {
            u.setUniformi("u_mirror", 1);
            u.setUniformf("u_mirrorSize", mirror.getWidth(), mirror.getHeight());
            u.setUniformf("u_texel", 1f / W, 1f / H);
            u.setUniformf("u_view", left, top);
            u.setUniformf("u_px", px);
            u.setUniformf("u_wet", wetness * FULL);
            u.setUniformf("u_rain", rain);
            u.setUniformf("u_time", ticks % 216000 / 60f);
            u.setUniformf("u_clouds", (float) Math.floor(clouds), 0f);
            u.setUniformf("u_flash", flash);
        });
        for (Puddle p : inView) {
            if (p.picture == null) p.picture = paint(shape(p));
            if (!p.empty) g2.drawImage(p.picture, p.x * px - left, p.y * px - top, W * px, H * px);
        }
        g2.clearShader();
    }

    private static Sprite paint(byte[] shape) {
        Pixmap pm = new Pixmap(W, H, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        for (int i = 0; i < shape.length; i++) {
            int v = shape[i] & 255;
            pm.drawPixel(i % W, i / W, v == DRY ? 0 : v << 24 | 255);
        }
        Texture t = new Texture(pm);
        pm.dispose();
        return new Sprite(t);
    }

    /** Everybody near a puddle, and the trees, turned over at their feet. One pixel per art pixel. */
    private void drawMirror(GdxRenderer g2, int px, int left, int top) {
        int w = gp.screenWidth / px + 2, h = gp.screenHeight / px + 2;
        if (mirror == null || mirror.getWidth() != w || mirror.getHeight() != h) {
            if (mirror != null) mirror.dispose();
            mirror = new FrameBuffer(Pixmap.Format.RGBA8888, w, h, false);
            mirror.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        }
        g2.beginOffscreenEmpty(mirror);
        for (Entity e : gp.iTile) {
            if (!(e instanceof IT_Prop prop)) continue;
            float feet = prop.worldY + gp.tileSize - 4 * px;
            if (!near(prop.worldX + gp.tileSize / 2f, feet, gp.tileSize * 2.5f, gp.tileSize * 4.5f, px)) continue;
            prop.eachStandingPiece((s, x, y) -> turned(g2, s, x, y, s.getWidth(), s.getHeight(), feet, px, left, top));
        }
        for (Entity e : gp.npc) turned(g2, e, px, left, top);
        for (Entity e : gp.monster) turned(g2, e, px, left, top);
        if (gp.gameState != GamePanel.titleState) turned(g2, gp.player, px, left, top);
        g2.endOffscreen(mirror);
    }

    private void turned(GdxRenderer g2, Entity e, int px, int left, int top) {
        if (e == null || !e.alive || e.shown == null) return;
        float feet = e.shownY + e.shownH - 2 * px;
        if (near(e.shownX + e.shownW / 2f, feet, e.shownW / 2f, e.shownH, px)) {
            turned(g2, e.shown, e.shownX, e.shownY, e.shownW, e.shownH, feet, px, left, top);
        }
    }

    private static void turned(GdxRenderer g2, Sprite s, float x, float y, float w, float h, float feet, int px, int left, int top) {
        float below = (2 * feet - y) / px; // where the top of it ends up
        g2.drawImage(s, (float) Math.floor(x / px) - left, (float) Math.floor(below) - top, w / px, -h / px);
    }

    /** Could something this wide and tall, standing here (game pixels), be seen in one of the puddles? */
    private boolean near(float x, float feet, float halfWidth, float height, int px) {
        for (Puddle p : inView) {
            if (x + halfWidth > p.x * px && x - halfWidth < (p.x + W) * px && feet < (p.y + H) * px && feet + height > p.y * px) return true;
        }
        return false;
    }
}
