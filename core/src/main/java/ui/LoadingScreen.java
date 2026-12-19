package ui;

import java.io.InputStream;
import java.util.List;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.JsonReader;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/**
 * Shown between the title and the game: the Heir on the way to where the game goes on, see {@link Landscape}.
 * Building a map takes about a tenth of a second; what takes time is the save server. So this waits for the
 * {@link Job} to be ready, walking through mist meanwhile, lets the player see the place for a moment, runs
 * the job in one go and fades into whatever it started.
 */
public final class LoadingScreen {

    /** What is being loaded. Everything here is called on the render thread. */
    public interface Job extends Runnable {
        default boolean ready() { return true; }
        /** The id of the map it leads to; only asked when ready. */
        default String map() { return ""; }
        /** What the Heir carries there, or null; only asked when ready. */
        default Entity weapon() { return null; }
        /** How far it has come, 0..1. */
        default float part() { return 1f; }
        default String doing() { return ""; }
        /** The player does not want to wait any longer. */
        default void hurry() { }
        default void cancel() { }
    }

    private static final int LENGTH = 150;       // ticks in which the place can be seen; a key cuts it short
    private static final int PATIENCE = 5 * 60;  // then the player may go on without the server
    private static final int FADE = 24, STEP = 7, OPENS = 36;
    private static final float PACE = 0.7f;      // art pixels each tick
    private static final int LEAVING = 44, DIMS = 16; // the Heir sets off in the title picture first, see TitleScene
    private static final int BAR_W = 130, BAND = 46;

    private static final Color NIGHT = new Color(16, 12, 20), MIST = new Color(70, 76, 94), MIST_LIGHT = new Color(112, 120, 138);
    private static final Color HOOD = new Color(226, 200, 170), EYES = new Color(240, 240, 190);
    private static final PixelUi.Theme T = PixelUi.WOOD;

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private Job job;
    private Landscape land;
    private Entity weapon;
    private boolean handedOver, skipped;
    private int lead, ticks, seen, fade, lastTip = -1; // seen: ticks since the mist began to open
    private float bar;
    private String place, tip = "";
    private String[] tips;

    LoadingScreen(GamePanel gp) { this.gp = gp; }

    void open(Job job) {
        this.job = job;
        handedOver = skipped = false;
        ticks = seen = fade = 0;
        lead = gp.titleScene.isLive() ? LEAVING : 0;
        bar = 0f;
        place = null;
        weapon = null;
        tip = pickTip();
    }

    private void close() {
        job = null;
        land = null;
    }

    /** True while nothing else is to be seen, and no key or click may reach anything behind it. */
    public boolean covers() { return job != null; }

    /** 0..1 while the title is still to be seen and makes room; 0 otherwise. */
    public float leaving() { return job == null || lead == 0 ? 0f : 1f - (lead - 1f) / LEAVING; }

    private boolean late() { return job != null && ticks > PATIENCE && !job.ready(); }

    /** Some key or button; @param confirm, cancel if it was one of those. */
    public void key(boolean confirm, boolean cancel) {
        if (job == null || handedOver) return;
        if (lead > 0) { if (lead < LEAVING - 8) lead = 0; return; } // not by the key that opened this
        if (ticks < 10) return;
        if (job.ready()) skipped = true;
        else if (confirm && late()) job.hurry();
        else if (cancel) {
            Job left = job;
            close();
            fade = FADE;
            left.cancel();
        }
    }

    public void click() { key(true, false); }

    void update() {
        if (fade > 0) fade--;
        if (job == null || handedOver) return;
        if (lead > 0) { lead--; return; }
        ticks++;
        boolean ready = job.ready();
        if (ready && place == null) {
            String map = job.map();
            place = gp.mapObjectLoader.mapName(map);
            weapon = job.weapon();
            land = new Landscape(map, gp.mapObjectLoader.ambienceOf(map));
        }
        if (land != null) seen++;
        float goal = ready ? 0.4f + 0.6f * seen / LENGTH : job.part() * 0.4f;
        bar += Math.max(0f, Math.min(ready ? 0.03f : 0.01f, goal - bar));
        if (!ready || !skipped && seen < LENGTH) return;
        bar = 1f;
        handedOver = true;
        Gdx.app.postRunnable(() -> {
            try {
                job.run();
            } finally {
                close();
                fade = FADE;
            }
        });
    }

    public void draw(GdxRenderer g2) {
        if (job == null || lead > 0) {
            float dark = job == null ? fade / (float) FADE : 1f - lead / (float) DIMS;
            if (dark <= 0f) return;
            g2.setAlpha((float) Math.ceil(dark * 5f) / 5f); // in a few steps, as the rest of the game
            g2.setColor(NIGHT);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
            g2.setAlpha(1f);
            return;
        }
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        int middle = px.w * 2 / 5, bottom = px.h - BAND, floor = bottom - 24;
        boolean known = land != null && seen > 0;
        if (known) land.drawBehind(px, g2, floor, bottom, ticks * PACE, ticks);
        if (seen < OPENS) mist(g2, floor, bottom, 1f - seen / (float) OPENS);
        glow(g2, middle, floor, known ? land.light() : T.gold(), known ? land.glow() : 0.04f);
        hero(g2, middle, floor);
        if (known) land.drawBefore(ticks);
        sign();
        band(bottom);
    }

    /** Banks of mist that drift apart. */
    private void mist(GdxRenderer g2, int floor, int bottom, float thick) {
        float steps = (float) Math.ceil(thick * 6) / 6f;
        g2.setAlpha(steps);
        px.rect(0, 0, px.w + 1, bottom, MIST);
        g2.setAlpha(steps * 0.35f);
        px.rect(0, floor - 2, px.w + 1, bottom - floor + 2, NIGHT);
        g2.setAlpha(steps * 0.16f);
        for (int i = 0; i < 22; i++) {
            int w = 70 + i * 53 % 90, y = 8 + i * 47 % Math.max(1, bottom - 20);
            int x = Math.floorMod(Math.round(i * 97 - ticks * (0.25f + i % 4 * 0.14f)), px.w + w * 2) - w;
            x += (x + w / 2 < px.w / 2 ? -1 : 1) * Math.round((1f - thick) * 120);
            for (int row = 0; row < 4; row++) px.rect(x + Math.abs(row * 2 - 3) * 5, y + row * 3, w - Math.abs(row * 2 - 3) * 10, 3, MIST_LIGHT);
        }
        g2.setAlpha(1f);
    }

    private void glow(GdxRenderer g2, int middle, int floor, Color light, float strong) {
        if (strong <= 0f) return;
        g2.setAlpha(strong);
        for (int i = 1; i <= 4; i++) { // round, in a few steps, two art pixels at a time
            int r = i * 12 + ticks / 11 % 2 * 2;
            for (int y = -r; y < r; y += 2) {
                int half = (int) Math.sqrt(r * r - (y + 1) * (y + 1)) / 2 * 2;
                px.rect(middle - half, floor - 16 + y, half * 2, 2, light);
            }
        }
        g2.setAlpha(1f);
    }

    private void hero(GdxRenderer g2, int middle, int floor) {
        int frames = 1;
        while (frames < 8 && gp.player.getWalkFrame(Entity.DIR_RIGHT, frames + 1) != null) frames++;
        int frame = ticks / STEP % frames;
        g2.setAlpha(0.28f);
        px.rect(middle - 8, floor - 1, 16, 2, NIGHT);
        px.rect(middle - 6, floor + 1, 12, 1, NIGHT);
        for (int i = 0; i < 3; i++) { // dust where the feet came down
            int age = (ticks + i * 9) % 28;
            if (age > 18) continue;
            g2.setAlpha(0.45f * (1f - age / 20f));
            px.rect(middle - 8 - age / 2 - i * 2, floor - 1 - age / 6 - i, 2, 2, T.text());
        }
        g2.setAlpha(1f);
        Sprite s = gp.player.getWalkFrame(Entity.DIR_RIGHT, frame + 1);
        if (s == null) return;
        int w = s.getWidth() / 2, h = s.getHeight() / 2, top = floor - h + 1; // the sheet holds every pixel twice
        if (weapon != null) gp.player.drawOnBack(g2, weapon, middle * px.p, (top + 16 + frame % 2) * px.p, px.p);
        px.image(s, middle - w / 2, top, w, h);
    }

    /** The name of the place on a board that comes down on two ropes. */
    private void sign() {
        if (place == null || place.isEmpty() || seen == 0) return;
        float t = Math.min(1f, seen / 26f), down = 1f - (1f - t) * (1f - t);
        int w = Math.max(70, px.textWidth(place) + 34), x = (px.w - w) / 2;
        int y = Math.round(-26 + 38 * down) - (seen > 26 && seen < 34 ? 1 : 0);
        for (int rx : new int[] { x + 10, x + w - 12 }) {
            px.rect(rx - 1, 0, 4, y + 2, T.ink());
            px.rect(rx, 0, 2, y + 2, T.edge());
            for (int ry = y - 2; ry > 0; ry -= 4) px.rect(rx, ry, 2, 1, T.edgeLo());
        }
        px.window(x, y, w, 21);
        px.textCentered(place, x, y + 7, w, T.gold());
    }

    private void band(int top) {
        px.rect(0, top, px.w + 1, px.h - top + 1, T.ink());
        px.rect(0, top, px.w + 1, 1, T.edgeLo());
        int x = (px.w - BAR_W) / 2, y = top + 8, full = Math.round(Math.max(0f, Math.min(1f, bar)) * (BAR_W - 4));
        px.box(x, y, BAR_W, 7, T.button(), T.edge());
        px.rect(x + 2, y + 2, full, 3, T.gold());
        px.rect(x + 2, y + 4, full, 1, T.edge());
        hood(x + 2 + full, y - 3 - ticks / 10 % 2);

        if (seen > OPENS) {
            String s = "Press any key";
            px.text(s, px.w - 8 - px.textWidth(s), y, T.dim());
        }
        if (late()) {
            px.textCentered("The save server is slow to answer.", 0, top + 20, px.w, T.dim());
            if (ticks / 30 % 4 != 3) px.textCentered("Enter: play on with the save on this device", 0, top + 32, px.w, T.text());
            return;
        }
        if (!job.doing().isEmpty()) px.text(job.doing() + "...".substring(0, ticks / 20 % 4), 8, y, T.dim());
        List<String> lines = px.wrap(tip, px.w - 16);
        for (int i = 0; i < Math.min(2, lines.size()); i++) px.textCentered(lines.get(i), 0, top + (lines.size() == 1 ? 26 : 20 + i * 12), px.w, T.dim());
    }

    /** A little hood that goes along with the bar. */
    private void hood(int x, int y) {
        px.rect(x - 4, y, 9, 10, T.ink());
        px.rect(x - 3, y - 1, 7, 11, T.ink());
        px.rect(x - 3, y, 7, 9, HOOD);
        px.rect(x - 1, y + 2, 4, 5, T.ink());
        px.rect(x - 1, y + 4, 1, 1, EYES);
        px.rect(x + 1, y + 4, 1, 1, EYES);
    }

    private String pickTip() {
        if (tips == null) {
            try (InputStream in = util.ResourceCache.openClasspathStream("/res/data/tips.json")) {
                tips = new JsonReader().parse(in).asStringArray();
            } catch (Exception e) {
                System.out.println("[LoadingScreen] No tips: " + e);
                tips = new String[0];
            }
        }
        if (tips.length == 0) return "";
        int i = (int) (Math.random() * tips.length);
        if (i == lastTip) i = (i + 1) % tips.length;
        return tips[lastTip = i];
    }
}
