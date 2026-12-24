package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** A stone figure that turns a quarter with every hit. When all with the same signal look the right way, it is sent. */
public class IT_Statue extends interactiveTile {

    /** Clockwise, by Entity.DIR_*. */
    private static final int[] NEXT = { 1, 3, 0, 2 };
    private static final int TURNS = 18; // ticks

    public final String signal;
    private final int start, goal;
    /** It is not part of a statue puzzle: a beam of light that hits it goes on the way it looks. */
    private boolean mirror;
    private int looks, turning;

    public IT_Statue(GamePanel gp, int col, int row, String signal, int start, int goal) {
        super(gp, col, row);
        this.signal = signal;
        this.start = looks = start;
        this.goal = goal;
        int ts = gp.tileSize;
        collision = true;
        solidArea.setBounds(ts * 10 / 64, ts * 26 / 64, ts * 44 / 64, ts * 34 / 64);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        setHurtRect(ts * 4 / 64, -ts * 60 / 64, ts * 56 / 64, ts * 120 / 64);
    }

    public void beMirror() { mirror = true; }
    public boolean isMirror() { return mirror; }
    public int looks() { return looks; }

    // ── In the light ─────────────────────────────────────────────────────────

    private static final int WAKES = 20, SLEEPS = 34, FLASH = 9;           // ticks
    private static final Color LIGHT = new Color(255, 236, 170);
    private static final float[] STEPS = { 1f, 1.122f, 1.26f, 1.498f, 1.682f }; // so that every step sounds well after the others
    private boolean lit;
    private int litFrom, flash;                                            // which way the light goes that hits it
    private float awake;                                                   // 0 to 1

    /** While it turns the light does not go on. */
    public boolean isTurning() { return turning > 0; }
    /** How bright it is. */
    public float awake() { return awake; }

    static float pitch(int step) { return Math.min(2f, 0.8f * STEPS[step % 5] * (1 + step / 5)); }

    /**
     * Every tick, for one that turns light.
     * @param way   which way the light goes that hits it, or -1
     * @param step  how many statues it has met before
     * @param quiet it was so before anybody came
     */
    public void shone(int way, int step, boolean quiet) {
        boolean on = way >= 0;
        if (on && !lit && !quiet && gp.isEntityInViewport(this, 0)) {
            flash = FLASH;
            gp.playSE(SFX.GOT_GEM, 0.42f, pitch(step));
            int dx = way == Entity.DIR_LEFT ? 1 : way == Entity.DIR_RIGHT ? -1 : 0;
            Bits.glints(gp, worldX + gp.tileSize / 2 + dx * 28, worldY + gp.tileSize / 2 - SecretArt.FACE_HIGH + (way == Entity.DIR_DOWN ? -36 : 0), LIGHT, 7);
        }
        lit = on;
        if (on) litFrom = way;
        if (flash > 0) flash--;
        awake = quiet ? on ? 1f : 0f : Math.max(0f, Math.min(1f, awake + (on ? 1f / WAKES : -1f / SLEEPS)));
    }

    /** The side the light comes from, then the face, then the cracks from there down. */
    private void drawAwake(GdxRenderer g2, Sprite s, Rect at) {
        int tall = s.getHeight() / 5, face = tall * 17 / 36;                // the cracks begin below the face
        int row = 1 + (litFrom == Entity.DIR_RIGHT ? 0 : litFrom == Entity.DIR_LEFT ? 1 : litFrom == Entity.DIR_DOWN ? 2 : 3);
        float pulse = pulse();
        g2.setAlpha(flash > 0 ? 1f : 0.75f * awake);
        part(g2, s, at, row * tall, 0, tall);
        if (flash > FLASH / 2) part(g2, s, at, row * tall, 0, tall);
        g2.setAlpha(Math.min(1f, awake * 2.5f) * pulse);
        part(g2, s, at, 0, 0, face);
        g2.setAlpha(Math.min(1f, awake * 1.6f) * pulse);
        part(g2, s, at, 0, face, face + Math.round((tall - face) * Math.max(0f, Math.min(1f, awake * 1.3f - 0.3f))));
        g2.setAlpha(1f);
    }

    private float pulse() { return 0.86f + 0.14f * (float) Math.sin(gp.ticks() * 0.07 + worldX); }

    private static void part(GdxRenderer g2, Sprite s, Rect at, int sheet, int from, int to) {
        int px = at.width / s.getWidth();
        if (to > from) g2.drawImage(s, at.x, at.y + from * px, at.x + at.width, at.y + to * px, 0, sheet + from, s.getWidth(), sheet + to);
    }
    public boolean isRight() { return looks == goal; }
    private boolean isSolved() { return !mirror && !signal.isEmpty() && gp.eHandler.isMarked(signal); }

    /** As it stood in the beginning, or as it must stand. */
    public void reset() {
        looks = isSolved() ? goal : start;
        turning = 0;
    }

    @Override public String signal() { return signal; }
    @Override public void unsolved() { reset(); }

    @Override
    public void update() {
        super.update();
        if (turning > 0) {
            if (--turning == TURNS / 2) looks = NEXT[looks];
            if (turning == 0 && !mirror) gp.eHandler.secrets.turned(this);
        } else if (isSolved()) {
            looks = goal;
        }
    }

    @Override
    public void onAttackHit(Entity player) {
        if (turning > 0 || isSolved()) return;
        turning = TURNS;
        gp.playSE(SFX.SCRAPE, 0.8f, 0.8f);
        Bits.dust(gp, worldX + gp.tileSize / 2.0, worldY + gp.tileSize - 4, 4);
    }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = SecretArt.frame(gp, style, "statue", 4, looks);
        if (s == null || !gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        int px = SecretArt.px(s), shakes = turning > 0 ? (turning / 2 % 2 == 0 ? px : -px) : 0;
        Rect at = SecretArt.bounds(this, s);
        at.setLocation(at.x - gp.viewLeft() + shakes, at.y - gp.viewTop());
        g2.drawImage(s, at.x, at.y, at.width, at.height);
        boolean solved = isSolved() && turning == 0;
        Sprite light = awake > 0f && mirror || solved ? SecretArt.own(gp, style, "statue_light", 4, looks) : null;
        if (light == null || light.getWidth() != s.getWidth() || light.getHeight() != 5 * s.getHeight()) return;
        if (mirror) drawAwake(g2, light, at);
        else {                                                              // solved: only its face
            g2.setAlpha(0.85f * pulse());
            part(g2, light, at, 0, 0, s.getHeight() * 17 / 36);
            g2.setAlpha(1f);
        }
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        SecretArt.shadow(g2, this, 21);
    }

    @Override public Rect artBounds() { return SecretArt.bounds(this, portraitSprite()); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "statue", 4, 0); }
}
