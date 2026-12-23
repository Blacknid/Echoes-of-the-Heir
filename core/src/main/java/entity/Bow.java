package entity;

import audio.SFX;
import gfx.Color;
import gfx.Font;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import main.input.InputBindings;

/** The bow of the hero: the key pulls it, letting go shoots. Also how many arrows they have, those that lie about included. */
public final class Bow {

    public static final String ID = "bow";
    public static final int MOST = 12;
    private static final String ARROWS = "bow:arrows";                 // in GamePanel.shopStock, so that it is saved
    static final int FULL = 34, PERFECT = 11, TIRED = 130;             // ticks
    private static final int LEAST = 5, RESTS = 11, PAUSE = 12, SHOWS = 100;
    private static final Color DOT = new Color(255, 246, 214), INK = new Color(38, 26, 30), LAST = new Color(255, 170, 120);

    private final GamePanel gp;
    private final Player player;
    private int pull, rest, shown = 1000, seen, told;                  // pull: ticks since it began, 0 = not pulling
    private boolean wants;                                             // the key went down and has not been let go yet
    private double aim, shaking;
    private boolean byMouse = true;
    private int mouseX = Integer.MIN_VALUE, mouseY;
    private int lent = -1;                                             // arrows of somebody else that are left, -1: they use their own

    Bow(GamePanel gp, Player player) {
        this.gp = gp;
        this.player = player;
    }

    // ── Arrows ───────────────────────────────────────────────────────────────

    public boolean isOwned() { return player.countOf(ID) > 0; }
    private boolean canUse() { return lent >= 0 || isOwned(); }
    /** All that belong to them, wherever they are. */
    public int owned() { return gp.shopStock.getOrDefault(ARROWS, 0); }
    private void own(int n) { gp.shopStock.put(ARROWS, Math.max(0, Math.min(MOST, n))); }

    /** In the hand. */
    public int left() {
        if (lent >= 0) return lent;
        int out = 0;
        for (Entity e : gp.particleList) if (e instanceof ArrowShot a && a.alive && !a.lent && !a.found) out++;
        return Math.max(0, owned() - out);
    }

    /** As many as they can carry. False if they had them all. */
    public boolean fill() {
        if (owned() >= MOST) return false;
        own(MOST);
        return true;
    }

    /** Somebody lends them this many, and the bow if they have none; -1 ends it. */
    public void lend(int n) {
        lent = n;
        drop();
        for (Entity e : gp.particleList) if (e instanceof ArrowShot a && a.lent) a.alive = false;
    }
    public boolean isLent() { return lent >= 0; }

    /** The player has to begin again: all of theirs are in the hand, and nothing is lent any more. */
    public void collect() {
        lend(-1);
        for (Entity e : gp.particleList) if (e instanceof ArrowShot a) a.alive = false;
    }

    boolean takes(ArrowShot a) {
        if (a.found) {
            if (!isOwned() || owned() >= MOST) return false;
            own(owned() + 1);
        }
        gp.playSE(SFX.EQUIP, 0.35f, 1.7f);
        shown = 0;
        return true;
    }

    void lost(ArrowShot a) { if (!a.lent && !a.found) own(owned() - 1); }

    /** Somebody who shot at them is dead. */
    void loot(Entity m) { if (isOwned() && owned() < MOST && Math.random() < 0.45) ArrowShot.drop(gp, this, m.getCenterX(), m.worldY + m.solidArea.y + m.solidArea.height); }

    // ── Pulling ──────────────────────────────────────────────────────────────

    public boolean isPulling() { return pull > 0; }
    /** 0..1 */
    public float power() { return Math.min(1f, pull / (float) FULL); }
    private boolean isPerfect() { return pull >= FULL && pull < FULL + PERFECT; }
    /** Where it points. */
    public double aim() { return aim + shaking; }
    boolean aimsByMouse() { return byMouse; }

    /** Nothing is shot; the arrow is kept. */
    void drop() {
        pull = 0;
        wants = false;
    }

    void swung(boolean mouse) { byMouse = mouse; }

    /** Once in every tick of the player, before they walk. */
    void update() {
        int now = gp.ticks();
        if (now - seen > PAUSE) drop();
        seen = now;
        if (rest > 0 && --rest == RESTS - 6) player.stands();
        if (told > 0) told--;
        if (shown < 1000) shown++;
        if (gp.mouseH.gameX != mouseX || gp.mouseH.gameY != mouseY) {
            if (mouseX != Integer.MIN_VALUE) byMouse = true;
            mouseX = gp.mouseH.gameX;
            mouseY = gp.mouseH.gameY;
        }
        if (gp.keyH.onController || gp.keyHints != null && gp.keyHints.touch()) byMouse = false;
        boolean down = gp.actions.isDown(InputBindings.SHOOT);
        if (gp.keyH.shotKeyPressed) wants = true;
        gp.keyH.shotKeyPressed = false;
        if (pull > 0) {
            if (!player.canShoot()) drop();
            else if (down) pulls();
            else looses();
            return;
        }
        if (!wants) return;
        if (!down && rest == 0) wants = false;                         // a short tap still counts below
        if (!player.canShoot() || rest > 0) return;
        if (!canUse()) {
            wants = false;
            tell("You have no bow. The Archer in the village has some.");
            return;
        }
        if (left() == 0) {
            wants = false;
            shown = 0;
            gp.playSE(SFX.CREAK, 0.3f, 2f);
            tell(lent >= 0 ? "No arrows left in this round." : "No arrows left. Pick them up, or ask the Archer.");
            return;
        }
        player.beginsToPull();
        aim = keysAngle(true);
        pull = 1;
        pulls();
    }

    private void tell(String s) {
        if (told > 0) return;
        gp.ui.addMessage(s, LAST);
        told = 150;
    }

    private void pulls() {
        pull++;
        shown = 0;
        aim = byMouse ? gp.mouseH.getAttackAngleFromMouse() : keysAngle(false);
        double tired = Math.max(0, Math.min(1, (pull - TIRED) / 120.0));
        shaking = tired * (Math.sin(pull * 0.55) * 0.07 + Math.sin(pull * 0.23) * 0.05);
        if (pull == 4) gp.playSE(SFX.CREAK, 0.3f, 1.6f);
        if (pull == FULL) gp.playSE(SFX.CHARGED, 0.5f, 1.6f);
        player.turnTo(aim);
    }

    private double keyWay;

    /** Eight ways with the keys, and a little help towards somebody who is about there. */
    private double keysAngle(boolean first) {
        var k = gp.keyH;
        int dx = (k.rightPressed ? 1 : 0) - (k.leftPressed ? 1 : 0), dy = (k.downPressed ? 1 : 0) - (k.upPressed ? 1 : 0);
        if (dx != 0 || dy != 0) keyWay = Math.atan2(dy, dx);
        else if (first) keyWay = main.MouseHandler.angleForDirection(player.direction);
        double to = player.towardsTarget(keyWay, tiles(), 24);
        if (player.aimsAtTarget && pull > 0) to += Math.sin((pull - FULL - PERFECT / 2) * 0.13) * 0.075; // it never holds still: let go in time
        return to;
    }

    /** How far it would fly now. */
    private float tiles() { return 3f + 6f * power() + 2f * Math.min(2, player.height()); }

    private void looses() {
        boolean perfect = isPerfect();
        if (gp.keyHints != null) gp.keyHints.did("shoot");
        float p = power();
        if (pull < LEAST) p = LEAST / (float) FULL;
        float tiles = tiles();
        ArrowShot.fly(gp, this, aim(), perfect ? 1f : p, tiles, perfect, player.height(), lent >= 0);
        if (lent > 0) lent--;
        gp.playSE(SFX.ARROW, 0.6f + 0.4f * p, perfect ? 1.25f : 0.9f + 0.2f * p);
        gp.screenShake.kick(aim(), 3f + 5f * p);
        pull = 0;
        wants = false;
        rest = RESTS;
        player.recoils(aim(), p);
    }

    /** How the shot that is being worked out compares to a plain hit. */
    static float damage(ArrowShot a) { return a.perfect ? 1.7f : 0.5f + 0.7f * a.power(); }

    // ── How it looks ─────────────────────────────────────────────────────────

    /** In the hands, or on the back. {@code x, y} is the picture of the player on the screen. */
    void draw(GdxRenderer g2, int x, int y, boolean behindBody) {
        if (!canUse()) return;
        int px = Bits.pixel(gp), half = gp.tileSize / 2, size = BowArt.SIZE * px;
        if (pull > 0 || rest > 0 || shown < 26) {
            double a = aim(), cos = Math.cos(a), sin = Math.sin(a);
            if (sin < -0.3 != behindBody) return;
            int look = pull > 0 && left() > 0 ? Math.round(power() * (BowArt.PULLS - 1)) : BowArt.EMPTY;
            Sprite s = BowArt.bow(a, look);
            if (s == null) return;
            int bx = x + half + (int) Math.round(cos * 10) * px - size / 2, by = y + half + (2 + (int) Math.round(sin * (sin < 0 ? 15 : 7))) * px - size / 2;
            if (rest > RESTS - 4) { bx -= (int) Math.round(cos) * px; by -= (int) Math.round(sin) * px; }
            g2.drawImage(s, bx, by, size, size);
            if (isPerfect() && pull / 2 % 2 == 0) g2.drawImageFlash(s, bx, by, size, size, 0.65f);
            return;
        }
        if (lent >= 0 && !isOwned() || player.isClimbing() && player.direction != Entity.DIR_UP) return;
        boolean front = player.direction == Entity.DIR_UP;             // then one sees the back
        if (front == behindBody) return;
        int hx, hy, turn;
        switch (player.direction) {
            case Entity.DIR_UP    -> { hx = 2;  hy = 1; turn = 20; }
            case Entity.DIR_LEFT  -> { hx = 6;  hy = 1; turn = 10; }
            case Entity.DIR_RIGHT -> { hx = -6; hy = 1; turn = 170; }
            default               -> { hx = -6; hy = 0; turn = 215; }
        }
        Sprite s = BowArt.bow(Math.toRadians(turn), BowArt.BACK);
        int bob = player.isWalking() && player.spriteNum % 2 == 0 ? 1 : 0;
        if (s != null) g2.drawImage(s, x + half + hx * px - size / 2, y + half + (hy + bob) * px - size / 2, size, size);
    }

    private static Font small;

    /** The way it will fly, and how many are left: over everything. */
    void drawOver(GdxRenderer g2) {
        if (!canUse()) return;
        int px = Bits.pixel(gp), cx = player.getCenterX() - gp.viewLeft(), cy = player.getCenterY() - gp.viewTop();
        if (pull > LEAST) {
            double a = aim(), cos = Math.cos(a), sin = Math.sin(a), far = tiles() * gp.tileSize;
            int up = player.height();
            for (int d = 58; d < far; d += 18) {
                int wx = (int) (player.getCenterX() + cos * d), wy = (int) (player.getCenterY() + sin * d);
                boolean water = gp.weather.isWater(wx / gp.tileSize, (wy + 20) / gp.tileSize);
                if (!water && gp.cChecker.hitsWall(player, new gfx.geom.Rect(wx - 3, wy + 17, 6, 6), false) && !gp.eHandler.secrets.heights.passes(up, wx, wy + 20, a)) break;
                double sinks = Math.max(0, d / far - 0.72) / 0.28 * 20;
                int x = snap(cx + cos * d, px), y = snap(cy + sin * d + sinks, px);
                g2.setAlpha(0.35f * power() * (float) (1 - 0.5 * d / far));
                g2.setColor(INK);
                g2.fillRect(x - px, y, 3 * px, px);
                g2.fillRect(x, y - px, px, 3 * px);
                g2.setAlpha((isPerfect() ? 1f : 0.75f) * power() * (float) (1 - 0.5 * d / far));
                g2.setColor(DOT);
                g2.fillRect(x, y, px, px);
            }
            g2.setAlpha(1f);
        }
        if (shown > SHOWS) return;
        int n = left(), x = snap(cx + 30, px), y = snap(cy + 36, px);
        g2.setAlpha(Math.min(1f, (SHOWS - shown) / 20f));
        Sprite s = BowArt.arrow(-Math.PI / 4, false);
        int size = BowArt.SIZE * px;
        if (s != null) g2.drawImage(s, x - size / 2, y - size / 2 - 2 * px, size, size);
        if (small == null || small.getSize() != 16 * px) small = new Font(ui.PixelUi.FACE, Font.PLAIN, 16 * px);
        g2.setFont(small);
        String t = String.valueOf(n);
        g2.setColor(INK);
        for (int i = 0; i < 4; i++) g2.drawString(t, x + 8 * px + (i == 0 ? -px : i == 1 ? px : 0), y + 3 * px + (i == 2 ? -px : i == 3 ? px : 0));
        g2.setColor(n == 0 ? LAST : Color.WHITE);
        g2.drawString(t, x + 8 * px, y + 3 * px);
        g2.setAlpha(1f);
    }

    private static int snap(double v, int px) { return (int) Math.floor(v / px) * px; }
}
