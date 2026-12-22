package entity;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

import java.util.ArrayList;
import java.util.List;

/**
 * What a fight looks like from the player's side: the sword in the hand or on the back, the slash and
 * the sparks where it lands. Everything is worked out per art pixel, so nothing is ever rotated or scaled
 * on screen. The sword is made from the weapon's own item picture, which must point to the upper right.
 */
public final class CombatFx {

    private static final int DIRECTIONS = 32;         // angles a sword is drawn at
    private static final int SWORD_SIZE = 72;         // art pixels, the hand is in the middle
    private static final int SLASH_SIZE = 112, STREAK_SIZE = 176;
    private static final int CHARGE_DOTS = 28;
    private static final double CHARGE_RADIUS = 21;   // of the circle that fills up around the player
    private static final float HAND_SCALE = 0.8f, BACK_SCALE = 0.65f;
    private static final double GRIP_X = 6.5, GRIP_Y = 25.5; // in the 32x32 item picture
    private static final int SHEATHE_AFTER = 240;     // ticks after the last swing
    private static final int RING_TICKS = 14;
    private static final Color WARNING = new Color(255, 96, 84), FOCUS = new Color(140, 232, 255), FOCUS_SHADE = new Color(74, 132, 232),
            SHADOW_DARK = new Color(58, 30, 110), SHADOW_LIGHT = new Color(226, 200, 255),
            INK = new Color(52, 34, 30), READY = new Color(255, 206, 84),
            FLAME_TIP = new Color(214, 62, 38), FLAME = new Color(250, 140, 44), FLAME_CORE = new Color(255, 226, 120);
    static final Color SHADOW = new Color(150, 96, 240);
    private static final Color CRACK = new Color(48, 36, 40), QUAKE = new Color(226, 210, 180), SCORCH = new Color(44, 28, 30);
    private static final int QUAKE_TICKS = 34;
    static final double HALF_ARC = Math.toRadians(70), HALF_ARC_HEAVY = Math.toRadians(85);

    private static final class Spark { boolean drawn;
        int x, y, age;
        boolean heavy, ring;
        Color color;
    }

    private final GamePanel gp;
    private final Player player;
    private final List<Spark> sparks = new ArrayList<>();
    private int sinceSwing = SHEATHE_AFTER;

    // The weapon's picture, and the angles of it that were needed so far (in the hand, on the back).
    private Sprite picture;
    private int[] pixels;
    private int pictureW, pictureH;
    private final Sprite[][] swords = new Sprite[2][DIRECTIONS];
    private Color light = Color.WHITE, shade = Color.WHITE;

    /** A picture a slash is painted into, anew every tick. The shadow needs its own: both are on screen at once. */
    private static final class Canvas {
        final int size;
        Canvas(int size) { this.size = size; }
        Pixmap pixels;
        Texture texture;
        Sprite sprite;
    }
    private final Canvas slash = new Canvas(SLASH_SIZE), shadowSlash = new Canvas(SLASH_SIZE), streak = new Canvas(STREAK_SIZE);
    private int tick;
    private int quakeX, quakeY, quakeAge = QUAKE_TICKS;

    CombatFx(GamePanel gp, Player player) {
        this.gp = gp;
        this.player = player;
    }

    void update() {
        tick++;
        stirPlants();
        if (quakeAge < QUAKE_TICKS) quakeAge++;
        sinceSwing = player.attacking || player.chargePosition() > 0f ? 0 : Math.min(SHEATHE_AFTER, sinceSwing + 1);
        for (int i = sparks.size() - 1; i >= 0; i--) {
            Spark s = sparks.get(i);
            if (++s.age > (s.ring ? RING_TICKS : s.heavy ? 9 : 6)) sparks.remove(i);
        }
    }

    /** The ground gives way under a blow. */
    void quake(int worldX, int worldY) {
        quakeX = worldX;
        quakeY = worldY;
        quakeAge = 0;
        gp.stirring.slam(worldX, worldY, 3);
    }

    private double blade = -1;                                   // how far it has pushed plants in this swing, 0..1

    /** Plants bend one after the other as the blade passes: beside a small sword, a tile further from a heavy one. */
    private void stirPlants() {
        float t = player.swingPosition();
        if (!player.attacking || t < 0f || player.isHidden()) {
            blade = -1;
            return;
        }
        int cx = player.getCenterX(), cy = player.worldY + gp.tileSize / 2 + 8, ts = gp.tileSize;
        if (player.isThrusting()) {
            blade = -1;
            if (t < 1f) gp.stirring.rush(cx + (int) (Math.cos(player.swingAngle()) * ts * 0.6), cy + (int) (Math.sin(player.swingAngle()) * ts * 0.6),
                player.swingAngle(), ts * 1.1, 0.9f, environment.Stirring.SHORT);
            return;
        }
        double now = head(t), from = blade < 0 || now < blade ? 0 : blade;
        blade = now;
        if (now <= from) return;
        boolean round = player.isSpinning(), heavy = player.swingStaggers();
        double half = round ? Math.PI : (player.swingIsHeavy() ? HALF_ARC_HEAVY : HALF_ARC) + 0.25;
        double reach = (round ? player.spinReach() : 46 * player.swingReach() / 100.0) * pixel() + (heavy ? ts * 1.3 : round ? ts : ts * 0.85);
        gp.stirring.sweep(cx, cy, player.swingAngle(), -half + 2 * half * from, -half + 2 * half * now, player.swingIsFlipped(), reach, heavy || round ? 1.1f : 0.85f);
    }

    /** Burning ground, and the cracks and the wave of a slam. */
    void drawOnGround(GdxRenderer g2) {
        int px = pixel(), camX = gp.getCamWorldX() - player.screenX, camY = gp.getCamWorldY() - player.screenY;
        if (quakeAge < QUAKE_TICKS) {
            int x = Math.floorDiv(quakeX - camX, px) * px, y = Math.floorDiv(quakeY - camY, px) * px;
            int reach = quakeAge > QUAKE_TICKS - 14 ? (QUAKE_TICKS - quakeAge) * 2 : 28;
            g2.setAlpha(1f);
            g2.setColor(CRACK);
            for (int i = 0; i < 7; i++) {                       // jagged, flat on the ground
                double a = 2 * Math.PI * i / 7 + 0.3, len = reach * (0.7 + (i * 5 % 4) * 0.12);
                for (int d = 3; d < len; d++) {
                    double bend = a + ((d / 5 + i) % 2 == 0 ? 0.13 : -0.13);
                    g2.fillRect(x + (int) Math.round(Math.cos(bend) * d) * px, y + (int) Math.round(Math.sin(bend) * d * 0.6) * px, d < len / 2 ? 2 * px : px, px);
                }
            }
            if (quakeAge < 13) {
                float t = quakeAge / 13f;
                int r = Math.round(10 + 40 * (1 - (1 - t) * (1 - t)));
                GroundMarks.ring(g2, x, y, r, t < 0.5f ? 3 : 2, t < 0.6f ? 0 : 2, px, t < 0.3f ? Color.WHITE : QUAKE);
                GroundMarks.ring(g2, x, y, r - 5, 1, 3, px, QUAKE);
            }
        }
        for (int[] f : player.flames) {
            int left = Player.FLAME_LASTS - f[2], x = Math.floorDiv(f[0] - camX, px) * px, y = Math.floorDiv(f[1] - camY, px) * px, seed = f[0] * 31 + f[1];
            int wide = Math.min(7, 2 + left / 8);
            g2.setAlpha(1f);
            g2.setColor(SCORCH);
            g2.fillRect(x - wide * px, y - px, 2 * wide * px, 3 * px);
            g2.fillRect(x - (wide - 2) * px, y - 2 * px, 2 * (wide - 2) * px, 5 * px);
            int tall = f[2] < 5 ? 2 + f[2] : left < 30 ? -(30 - left) / 5 : 3; // shoots up, dies down
            flame(g2, x - 3 * px, y + px, seed & 15, tall, px);
            flame(g2, x + 3 * px, y + 2 * px, (seed >> 3) + 5 & 15, tall - 2, px);
        }
    }

    /** One flame that flickers, so many art pixels taller than usual. */
    private void flame(GdxRenderer g2, int x, int y, int i, int taller, int px) {
        int beat = (tick + i * 3) / 4, roll = (i * 7919 + beat * 104729 + i * beat * 31) >>> 3 & 7;
        drawFlame(g2, x, y, 6 + roll % 5 + taller, (beat + i) % 2 == 0, px);
    }

    private static void drawFlame(GdxRenderer g2, int x, int y, int height, boolean sways, int px) {
        for (int h = 0; h < height; h++) {
            int half = h > 0 && h < height / 3 ? 2 : h < height * 2 / 3 ? 1 : 0, sway = h > height / 2 && sways ? 1 : 0;
            g2.setColor(h >= height - 2 ? FLAME_TIP : FLAME);
            g2.fillRect(x + (sway - half) * px, y - h * px, (2 * half + 1) * px, px);
            if (h < height / 2) {
                g2.setColor(FLAME_CORE);
                int core = h > 0 && h < height / 3 ? 1 : 0;
                g2.fillRect(x - core * px, y - h * px, (2 * core + 1) * px, px);
            }
        }
    }

    /** A star of pixels at a place in the world. */
    void spark(int worldX, int worldY, boolean heavy) {
        Spark s = new Spark();
        s.x = worldX;
        s.y = worldY;
        s.heavy = heavy;
        sparks.add(s);
    }

    /** A monster gives its strike away: a red glint above it. */
    void warn(Entity monster) {
        spark(monster.getCenterX(), monster.getCenterY() - gp.tileSize / 2, false);
        sparks.get(sparks.size() - 1).color = WARNING;
    }

    /** The shadow hits something. */
    void shadowSpark(Entity monster) {
        spark(monster.getCenterX(), monster.getCenterY(), true);
        sparks.get(sparks.size() - 1).color = SHADOW;
    }

    /** A dash at the last moment: a ring of pixels that runs outwards. */
    void ring(int worldX, int worldY) { ring(worldX, worldY, FOCUS); }

    void ring(int worldX, int worldY, Color color) {
        spark(worldX, worldY, true);
        sparks.get(sparks.size() - 1).color = color;
        sparks.get(sparks.size() - 1).ring = true;
    }

    /** The held attack is ready. */
    void charged() { spark(player.getCenterX(), player.getCenterY(), true); }

    // ── The sword when nobody is being hit ───────────────────────────────────

    /**
     * Draw the sword the player carries, if it belongs on this side of the body.
     *
     * @param x,y the player's picture on screen
     */
    void drawCarried(GdxRenderer g2, int x, int y, boolean behindBody) {
        if (player.attacking || !readPicture()) return;
        boolean inHand = sinceSwing < SHEATHE_AFTER && !player.isClimbing();
        int dir = player.direction;
        boolean front = inHand ? dir != Entity.DIR_UP : dir == Entity.DIR_UP;
        if (front == behindBody) return;
        int hx, hy, angle;
        if (inHand) {
            switch (dir) {
                case Entity.DIR_UP    -> { hx = 8;  hy = 4; angle = 65; }
                case Entity.DIR_LEFT  -> { hx = 2;  hy = 4; angle = 35; }
                case Entity.DIR_RIGHT -> { hx = -2; hy = 4; angle = 145; }
                default               -> { hx = -8; hy = 4; angle = 115; }
            }
        } else {
            switch (dir) {
                case Entity.DIR_UP    -> { hx = -7; hy = -8; angle = 55; }
                case Entity.DIR_LEFT  -> { hx = 4;  hy = -9; angle = 75; }
                case Entity.DIR_RIGHT -> { hx = -4; hy = -9; angle = 105; }
                default               -> { hx = 8;  hy = -9; angle = 125; }
            }
        }
        int px = pixel(), half = gp.tileSize / 2;
        int bob = player.isWalking() && player.spriteNum % 2 == 0 ? 1 : 0;
        drawSword(g2, x + half + hx * px, y + half + (hy + bob) * px, Math.toRadians(angle), inHand ? 0 : 1);
        float ready = player.chargePosition();
        float shine = ready >= 1f ? (tick / 4 % 2 == 0 ? 0.85f : 0.4f) : ready > 0f ? 0.5f * ready : focusShine();
        if (shine > 0f) flashSword(g2, x + half + hx * px, y + half + (hy + bob) * px, Math.toRadians(angle), inHand ? 0 : 1, shine);
    }

    // ── The swing ────────────────────────────────────────────────────────────

    /** Slash, swinging sword and sparks. Drawn after every monster, tree and wall. */
    void drawOver(GdxRenderer g2) {
        int px = pixel();
        int camX = gp.getCamWorldX() - player.screenX, camY = gp.getCamWorldY() - player.screenY;
        drawCutRest(g2, player.getCenterX() - camX, player.worldY - camY + gp.tileSize, px);
        for (Spark s : sparks) {
            if (!s.drawn) drawSpark(g2, s, s.x - camX, s.y - camY, px);
            s.drawn = false;
        }
        g2.setAlpha(1f);
    }

    /** Draw the sparks that a thing with its foot here is about to cover, so that it does. */
    void drawSparksBehind(GdxRenderer g2, int x, int y, int w, int h, int foot) {
        int feet = player.worldY + gp.tileSize; // what the player hits from in front of a tree is in front of it, too
        for (Spark s : sparks) {
            if (s.drawn || foot <= Math.max(feet, s.y + gp.tileSize / 2) || !inside(s.x, s.y, x, y, w, h)) continue;
            drawSpark(g2, s, s.x - gp.getCamWorldX() + player.screenX, s.y - gp.getCamWorldY() + player.screenY, pixel());
            s.drawn = true;
        }
    }

    /** The fire on a monster, right after the monster itself. */
    void drawFire(GdxRenderer g2, Entity m) {
        if (m.burnTicks > 0 && m.alive && !m.dying) drawFlames(g2, m, gp.getCamWorldX() - player.screenX, gp.getCamWorldY() - player.screenY, pixel());
    }

    void drawShadow(GdxRenderer g2) {
        if (player.shadowIsThere()) drawShadow(g2, gp.getCamWorldX() - player.screenX, gp.getCamWorldY() - player.screenY, pixel());
        g2.setAlpha(1f);
    }

    /** Whether a thing covering this part of the world would cover some of the swing or of who swings. */
    boolean swingReaches(int x, int y, int w, int h) {
        int px = pixel(), cx = player.getCenterX(), cy = player.worldY + gp.tileSize / 2;
        if (player.isHidden()) return false;
        if (player.isThrusting()) {
            int fromX = player.cutFromX() + gp.tileSize / 2, fromY = player.cutFromY() + gp.tileSize / 2;
            int toX = cx + (int) (Math.cos(player.swingAngle()) * 30 * px), toY = cy + (int) (Math.sin(player.swingAngle()) * 30 * px);
            for (int i = 0; i <= 12; i++) if (inside(fromX + (toX - fromX) * i / 12, fromY + (toY - fromY) * i / 12, x, y, w, h)) return true;
            return false;
        }
        boolean round = player.isSpinning() || !player.attacking;
        return arcReaches(cx, cy, player.swingAngle(), round, player.attacking ? (player.isSpinning() ? player.spinReach() : 46 * player.swingReach() / 100.0) : CHARGE_RADIUS, px, x, y, w, h);
    }

    /** The same for the shadow. */
    boolean shadowReaches(int x, int y, int w, int h) {
        return arcReaches(player.shadowX() + gp.tileSize / 2, player.shadowY() + gp.tileSize / 2, player.shadowAngle(), player.shadowSpins(), 50, pixel(), x, y, w, h);
    }

    private static boolean arcReaches(int cx, int cy, double aim, boolean round, double reach, int px, int x, int y, int w, int h) {
        if (inside(cx, cy, x, y, w, h)) return true;
        double half = round ? Math.PI : HALF_ARC_HEAVY;
        for (int i = 0; i <= 16; i++) for (int ring = 1; ring <= 3; ring++) {
            double a = aim - half + 2 * half * i / 16, r = reach * ring / 3 * px;
            if (inside(cx + (int) (Math.cos(a) * r), cy + (int) (Math.sin(a) * r), x, y, w, h)) return true;
        }
        return false;
    }

    private static boolean inside(int px, int py, int x, int y, int w, int h) { return px >= x && py >= y && px < x + w && py < y + h; }

    /** The sword in the hand and what it leaves in the air: over friend and foe, but under a tree in front of them. */
    void drawSwing(GdxRenderer g2) {
        int px = pixel();
        int camX = gp.getCamWorldX() - player.screenX, camY = gp.getCamWorldY() - player.screenY;
        float t = player.swingPosition();
        if (player.chargePosition() > 0f) drawCharge(g2, player.getCenterX() - camX, player.getCenterY() - camY, px);
        if (player.isHidden()) return;
        if (player.isThrusting() && readPicture()) {
            drawCut(g2, camX, camY, t, px);
        } else if (player.attacking && t > -2f && readPicture()) {
            double aim = player.swingAngle();
            boolean spin = player.isSpinning();
            boolean heavy = player.swingIsHeavy(), flip = player.swingIsFlipped();
            int cx = player.worldX - camX + gp.tileSize / 2 + player.leanX(), cy = player.worldY - camY + gp.tileSize / 2 + player.leanY();
            if (t >= 0f && t < 1f) {
                boolean focused = player.swingIsFocused();
                paintSlash(slash, aim, t, flip, heavy, spin ? player.spinReach() : (heavy ? 46 : 41) * player.swingReach() / 100.0, spin, Color.WHITE, focused ? FOCUS : light, focused ? FOCUS_SHADE : shade);
                int size = SLASH_SIZE * px;
                g2.setAlpha(1f);
                g2.drawImage(slash.sprite, cx - size / 2, cy - size / 2, size, size);
            }
            double half = spin ? Math.PI : heavy ? HALF_ARC_HEAVY : HALF_ARC;
            double back = t < 0f ? -half - 0.35 : -half + 2 * half * head(t); // pulled back first
            double angle = aim + (flip ? -back : back);
            // Held a little further out when swinging up, so the blade does not cover the hood.
            double reach = 8 - 4 * Math.min(0, Math.sin(angle));
            drawSword(g2, cx + (int) Math.round(Math.cos(angle) * reach) * px, cy + (int) Math.round(Math.sin(angle) * reach + 2) * px, angle, 0);
        }
        g2.setAlpha(1f);
    }

    /** The shadow of the player, striking a moment later. */
    private void drawShadow(GdxRenderer g2, int camX, int camY, int px) {
        int x = player.shadowX() - camX, y = player.shadowY() - camY, cx = x + gp.tileSize / 2, cy = y + gp.tileSize / 2;
        float t = player.shadowPosition(), strength = player.shadowStrength();
        Sprite body = player.shadowPicture();
        if (body != null) g2.drawImageFlash(body, x, y, gp.tileSize, gp.tileSize, 0.35f * strength);
        if (body != null) g2.drawImageTinted(body, x, y, gp.tileSize, gp.tileSize, SHADOW_DARK, 0.85f * strength);
        if (t >= 0f && t < 1f) {
            paintSlash(shadowSlash, player.shadowAngle(), t, player.shadowFlip(), true, player.shadowSpins() ? 53 : 46, player.shadowSpins(), SHADOW_LIGHT, SHADOW, SHADOW_DARK);
            int size = SLASH_SIZE * px;
            g2.setAlpha(1f);
            g2.drawImage(shadowSlash.sprite, cx - size / 2, cy - size / 2, size, size);
        }
    }

    /** The blade held out in front, and the streak it leaves from where the cut began. */
    private void drawCut(GdxRenderer g2, int camX, int camY, float t, int px) {
        double aim = player.bladeAngle();
        int half = gp.tileSize / 2, x = player.worldX - camX + half, y = player.worldY - camY + half;
        int fromX = player.cutFromX() - camX + half, fromY = player.cutFromY() - camY + half;
        boolean focused = player.swingIsFocused();
        if (player.isStabbing()) {                              // each stab has its own, from the body
            fromX = x - (int) Math.round(Math.cos(aim) * 4) * px;
            fromY = y - (int) Math.round(Math.sin(aim) * 4) * px;
        }
        boolean fire = player.leavesFire();
        double length = player.isStabbing() ? 22 : Math.hypot(x - fromX, y - fromY) / px;
        if (t < 1f && length > 1) {
            paintStreak(aim, length + 26, t, fire ? FLAME_CORE : Color.WHITE, focused ? FOCUS : fire ? FLAME : light, focused ? FOCUS_SHADE : fire ? FLAME_TIP : shade);
            double mid = (length + 26) / 2;
            int size = STREAK_SIZE * px;
            g2.setAlpha(1f);
            g2.drawImage(streak.sprite, fromX + (int) Math.round(Math.cos(aim) * mid) * px - size / 2, fromY + (int) Math.round(Math.sin(aim) * mid) * px - size / 2, size, size);
        }
        int out = player.bladeOut();
        drawSword(g2, x + (int) Math.round(Math.cos(aim) * out) * px, y + (int) Math.round(Math.sin(aim) * out + 2) * px, aim, 0);
    }

    /** A long blade shape of so many art pixels: pointed in front, thin behind, eaten up from behind. */
    private void paintStreak(double aim, double length, float t, Color edge, Color inside, Color fade) {
        Pixmap on = cleared(streak);
        double cos = Math.cos(aim), sin = Math.sin(aim), gone = Math.max(0, (t - 0.35) / 0.65), from = length * gone;
        int rim = rgba(edge), middle = rgba(inside), dark = rgba(fade);
        for (int y = 0; y < STREAK_SIZE; y++) {
            for (int x = 0; x < STREAK_SIZE; x++) {
                double dx = x + 0.5 - STREAK_SIZE / 2.0, dy = y + 0.5 - STREAK_SIZE / 2.0;
                double along = dx * cos + dy * sin + length / 2, off = Math.abs(dy * cos - dx * sin);
                if (along < from || along > length) continue;
                double k = (along - from) / (length - from);
                double wide = 8.5 * (k < 0.8 ? Math.pow(k / 0.8, 0.8) : 1 - Math.pow((k - 0.8) / 0.2, 1.6)) * (1 - 0.6 * gone);
                if (off > wide) continue;
                double part = off / wide;
                if (part > 0.65 && k < 0.6 && ((x + y) & 1) == 1) continue; // dotted where it fades
                on.drawPixel(x, y, part < 0.35 ? rim : part < 0.7 ? middle : dark);
            }
        }
        streak.texture.draw(on, 0, 0);
    }

    private static final int REST_W = 16;

    /** A little bar under the feet that fills while the cut rests, and blinks when it is there again. */
    private void drawCutRest(GdxRenderer g2, int x, int y, int px) {
        float rest = player.cutRest();
        if (rest < 0f || player.isCutting()) return;
        boolean ready = rest >= 1f;
        if (ready && (int) (rest - 1f) / 6 % 2 == 0) return;
        x = Math.floorDiv(x, px) * px - REST_W / 2 * px;
        y = Math.floorDiv(y, px) * px + px;
        g2.setAlpha(1f);
        g2.setColor(INK);
        g2.fillRect(x, y, REST_W * px, 4 * px);
        g2.setColor(ready ? Color.WHITE : light);
        g2.fillRect(x + px, y + px, (ready ? REST_W - 2 : Math.round((REST_W - 2) * rest)) * px, 2 * px);
    }

    /** A circle of pixels that closes while the attack is held, and specks that are drawn in. */
    private void drawCharge(GdxRenderer g2, int x, int y, int px) {
        float ready = player.chargePosition();
        x = Math.floorDiv(x, px) * px;
        y = Math.floorDiv(y, px) * px;
        int lit = (int) (CHARGE_DOTS * ready), run = tick / 3 % CHARGE_DOTS;
        g2.setAlpha(1f);
        for (int i = 0; i < CHARGE_DOTS; i++) {
            double a = 2 * Math.PI * i / CHARGE_DOTS - Math.PI / 2;
            boolean on = i < lit, bright = ready >= 1f ? (i - run + CHARGE_DOTS) % 7 < 2 : i == lit - 1;
            int dx = x + (int) Math.round(Math.cos(a) * CHARGE_RADIUS) * px, dy = y + (int) Math.round(Math.sin(a) * CHARGE_RADIUS) * px;
            if (!on) {
                if (i % 2 == 0) continue;
                g2.setColor(shade);
                g2.fillRect(dx, dy, px, px);
                continue;
            }
            g2.setColor(INK);                                   // a shade under it, readable on grass and on snow
            g2.fillRect(dx, dy + px, 2 * px, 2 * px);
            g2.setColor(bright ? Color.WHITE : ready >= 1f ? READY : light);
            g2.fillRect(dx, dy, 2 * px, 2 * px);
        }
        if (ready >= 1f) return;
        g2.setColor(light);
        for (int i = 0; i < 6; i++) {
            int age = (tick + i * 5) % 18;
            double a = i * 2.4 + (tick + i * 5) / 18 * 1.7, r = 34 - age * 1.5;
            g2.fillRect(x + (int) Math.round(Math.cos(a) * r) * px, y + (int) Math.round(Math.sin(a) * r) * px, px, px);
        }
    }

    /** Little flames along the bottom of a burning monster, pixel by pixel. */
    private void drawFlames(GdxRenderer g2, Entity m, int camX, int camY, int px) {
        int left = m.worldX - camX + m.solidArea.x, bottom = m.worldY - camY + m.solidArea.y + m.solidArea.height;
        int count = Math.max(3, m.solidArea.width / px / 5), beat = tick / 4;
        g2.setAlpha(1f);
        for (int i = 0; i < count; i++) {
            int roll = (i * 7919 + beat * 104729 + i * beat * 31) >>> 3 & 7, height = 6 + roll % 5;
            int x = left + m.solidArea.width * (2 * i + 1) / (2 * count) / px * px, y = bottom - (i % 2) * 4 * px;
            drawFlame(g2, x, y, height, (beat + i) % 2 == 0, px);
        }
    }

    /** A row of flames along the foot of something. taller: than usual, in art pixels; it may be less. */
    public static void flamesOn(GdxRenderer g2, int left, int bottom, int wide, int taller, int tick, int px) {
        int count = Math.max(2, wide / px / 6), beat = tick / 4;
        g2.setAlpha(1f);
        for (int i = 0; i < count; i++) {
            int roll = (i * 7919 + beat * 104729 + i * beat * 31) >>> 3 & 7, height = 6 + roll % 5 + taller + (i == count / 2 ? 3 : 0);
            if (height > 1) drawFlame(g2, left + wide * (2 * i + 1) / (2 * count) / px * px, bottom - (i % 2) * 3 * px, height, (beat + i) % 2 == 0, px);
        }
    }

    /** Where the blade is along its arc, 0..1: quick at first, there well before the slash has faded. */
    static double head(float t) {
        double k = Math.min(1.0, t * 1.7);
        return 1 - (1 - k) * (1 - k);
    }

    private static double tail(float t) { return Math.max(0.0, t * 1.5 - 0.5); }

    /** An empty picture to paint into. */
    private static Pixmap cleared(Canvas on) {
        if (on.sprite == null) {
            on.pixels = new Pixmap(on.size, on.size, Pixmap.Format.RGBA8888);
            on.pixels.setBlending(Pixmap.Blending.None);
            on.texture = new Texture(on.pixels);
            on.sprite = new Sprite(on.texture);
        }
        on.pixels.setColor(0f, 0f, 0f, 0f);
        on.pixels.fill();
        return on.pixels;
    }

    /** @param reach in art pixels; @param around a whole turn instead of an arc */
    private void paintSlash(Canvas on, double aim, float t, boolean flip, boolean heavy, double reach, boolean around, Color edge, Color inside, Color fade) {
        Pixmap slashPixels = cleared(on);
        double half = around ? Math.PI : heavy ? HALF_ARC_HEAVY : HALF_ARC, outer = Math.min(SLASH_SIZE / 2 - 1, reach);
        double to = -half + 2 * half * head(t), from = -half + 2 * half * tail(t);
        if (to - from < 0.02) to = from + 0.02;
        int rim = rgba(edge), middle = rgba(inside), dark = rgba(fade);
        for (int y = 0; y < SLASH_SIZE; y++) {
            for (int x = 0; x < SLASH_SIZE; x++) {
                double dx = x + 0.5 - SLASH_SIZE / 2.0, dy = y + 0.5 - SLASH_SIZE / 2.0;
                double r = Math.sqrt(dx * dx + dy * dy);
                if (r > outer || r < outer - 22) continue;
                double a = Math.IEEEremainder(Math.atan2(dy, dx) - aim, 2 * Math.PI);
                if (flip) a = -a;
                if (a < from || a > to) continue;
                double along = (a - from) / (to - from);                    // 0 where it fades, 1 at the blade
                double round = around ? 1 : Math.pow(Math.max(0, Math.sin((a + half) / (2 * half) * Math.PI)), 0.6); // thin ends
                double width = (heavy ? 17 : 12) * Math.pow(along, 0.7) * (0.35 + 0.65 * round);
                double in = outer - r - (1 - round) * 3;
                if (in < 0 || in > width) continue;
                double part = in / width;
                if (part >= 0.7 && along < 0.6 && ((x + y) & 1) == 1) continue; // dotted where it fades
                slashPixels.drawPixel(x, y, part < 0.35 ? rim : part < 0.7 ? middle : dark);
            }
        }
        on.texture.draw(slashPixels, 0, 0);
    }

    private void drawSpark(GdxRenderer g2, Spark s, int x, int y, int px) {
        int life = s.heavy ? 9 : 6, rays = s.heavy ? 8 : 4;
        float age = s.age / (float) life;
        int from = Math.round(age * (s.heavy ? 13 : 9)), to = from + Math.round((1 - age) * (s.heavy ? 8 : 6));
        x = Math.floorDiv(x, px) * px;
        y = Math.floorDiv(y, px) * px;
        g2.setAlpha(1f);
        if (s.ring) {
            float t = s.age / (float) RING_TICKS;
            double r = 10 + 34 * (1 - (1 - t) * (1 - t));
            int dots = (int) (r * 6);
            for (int i = 0; i < dots; i++) {
                if (t > 0.45f && i % 3 != 0 || t > 0.75f && i % 2 != 0) continue; // falls apart into dots
                double a = Math.PI * 2 * i / dots;
                g2.setColor(t < 0.3f ? Color.WHITE : s.color);
                g2.fillRect(x + (int) Math.round(Math.cos(a) * r) * px, y + (int) Math.round(Math.sin(a) * r) * px, px, px);
            }
            return;
        }
        Color color = s.color != null ? s.color : light;
        if (s.age < 2) {
            int r = s.heavy ? 4 : s.color != null ? 2 : 3;
            g2.setColor(Color.WHITE);
            g2.fillRect(x - r * px, y - (r - 1) * px, (2 * r + 1) * px, (2 * r - 1) * px);
            g2.fillRect(x - (r - 1) * px, y - r * px, (2 * r - 1) * px, (2 * r + 1) * px);
        }
        for (int i = 0; i < rays; i++) {
            double a = Math.PI * 2 * i / rays + Math.PI / 4 + (s.heavy ? 0.2 : 0);
            for (int d = from; d <= to; d++) {
                g2.setColor(d == to || age > 0.5f ? color : Color.WHITE);
                g2.fillRect(x + (int) Math.round(Math.cos(a) * d) * px, y + (int) Math.round(Math.sin(a) * d) * px, px, px);
            }
        }
    }

    // ── Pictures of the sword ────────────────────────────────────────────────

    private int pixel() { return Math.max(1, (int) Math.round(gp.scale)); }

    /** Take over the equipped weapon's picture. False if there is nothing to show. */
    /** This weapon on the back of somebody who walks to the right, {@code px} screen pixels for each art pixel. */
    void drawOnBack(GdxRenderer g2, Entity weapon, int centerX, int centerY, int px) {
        if (!readPicture(weapon)) return;
        int i = Math.round(105 / 360f * DIRECTIONS), size = SWORD_SIZE * px;
        if (swords[1][i] == null) swords[1][i] = turned(2 * Math.PI * i / DIRECTIONS, BACK_SCALE);
        g2.drawImage(swords[1][i], centerX - 4 * px - size / 2, centerY - 9 * px - size / 2, size, size);
    }

    private boolean readPicture() { return readPicture(player.currentWeapon); }

    private boolean readPicture(Entity weapon) {
        Sprite now = weapon == null ? null : weapon.down1;
        if (now == null || now.isHeadless()) return false;
        if (now == picture) return true;
        picture = now;
        for (Sprite[] angles : swords) {
            for (int i = 0; i < DIRECTIONS; i++) {
                if (angles[i] != null) angles[i].texture().dispose();
                angles[i] = null;
            }
        }
        pictureW = now.nativeWidth();
        pictureH = now.nativeHeight();
        pixels = new int[pictureW * pictureH];
        Sprite.beginPixelBatch();
        try {
            for (int i = 0; i < pixels.length; i++) pixels[i] = now.getRGB(i % pictureW, i / pictureW);
        } catch (com.badlogic.gdx.utils.GdxRuntimeException e) {
            java.util.Arrays.fill(pixels, 0);   // half-saved picture: no sword rather than a crash
        } finally {
            Sprite.endPixelBatch();
        }
        chooseSlashColors();
        return true;
    }

    /** The slash takes the colours of the blade: its brightest one, and a darker one under it. */
    private void chooseSlashColors() {
        int best = 0xFFFFFFFF, bestSum = -1;
        for (int p : pixels) {
            int sum = (p >> 16 & 255) + (p >> 8 & 255) + (p & 255);
            if ((p >>> 24) > 127 && sum > bestSum) { bestSum = sum; best = p; }
        }
        int r = best >> 16 & 255, g = best >> 8 & 255, b = best & 255;
        light = new Color((r + 255) / 2, (g + 255) / 2, (b + 255) / 2);
        shade = new Color(r * 3 / 4, g * 3 / 4, b * 3 / 4);
    }

    private static int rgba(Color c) { return c.getRed() << 24 | c.getGreen() << 16 | c.getBlue() << 8 | 255; }

    private void drawSword(GdxRenderer g2, int handX, int handY, double angle, int use) {
        int i = Math.floorMod((int) Math.round(angle / (2 * Math.PI) * DIRECTIONS), DIRECTIONS);
        if (swords[use][i] == null) swords[use][i] = turned(2 * Math.PI * i / DIRECTIONS, use == 0 ? HAND_SCALE : BACK_SCALE);
        int size = SWORD_SIZE * pixel();
        g2.drawImage(swords[use][i], handX - size / 2, handY - size / 2, size, size);
    }

    /** The blade shines while the next swing is a strong one, and blinks when that is nearly over. */
    private float focusShine() {
        int left = player.focus();
        return left <= 0 || left < 40 && left / 4 % 2 == 0 ? 0f : left / 6 % 2 == 0 ? 0.75f : 0.45f;
    }

    private void flashSword(GdxRenderer g2, int handX, int handY, double angle, int use, float shine) {
        int i = Math.floorMod((int) Math.round(angle / (2 * Math.PI) * DIRECTIONS), DIRECTIONS);
        int size = SWORD_SIZE * pixel();
        g2.drawImageFlash(swords[use][i], handX - size / 2, handY - size / 2, size, size, shine);
    }

    /** The item picture as it is held at this angle, the hand in the middle. */
    private Sprite turned(double angle, float scale) {
        return Turned.sprite(Turned.turn(pixels, pictureW, pictureH, SWORD_SIZE, angle + Math.PI / 4, scale, scale, GRIP_X, GRIP_Y, pictureW / 32.0, 1));
    }
}
