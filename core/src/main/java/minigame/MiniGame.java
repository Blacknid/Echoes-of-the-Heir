package minigame;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import ui.PixelUi;

/**
 * A small game inside the game. While it runs the player stands still and all keys belong to it; the world goes on.
 * {@link Games} starts it, gives it the time and the keys, and ends it.
 */
public abstract class MiniGame {

    protected static final PixelUi.Theme T = PixelUi.WOOD;

    protected final GamePanel gp;
    protected final Games games;
    protected final PixelUi px = new PixelUi(T);
    /** Ticks since it was started. */
    protected int time;
    /** The button chosen with the keys. */
    protected int chosen;

    protected MiniGame(Games games) {
        this.games = games;
        gp = games.gp;
    }

    /** Its name in npcs.json and in the saved records. */
    public abstract String id();
    /** Two short lines, shown until it was played once. */
    protected abstract String[] rules();

    public void tick() { }
    /** What belongs to the window, over everything else. */
    public abstract void draw(GdxRenderer g2);
    /** What stands in the world, under its light. */
    public void drawInWorld(GdxRenderer g2) { }

    /** So many screen pixels the hero is off the ground, e.g. for the beat of a tune. */
    int heroHop() { return 0; }

    /** The confirm key went down. */
    public void confirm() { }
    /** An arrow key went down, or repeats itself. */
    public void move(int dx, int dy) { }
    /** Esc. */
    public void cancel() { games.end(); }
    public void click(int x, int y) { px.click(x, y); }
    /** It has ended, for whatever reason. */
    void over() { }
    /** The player was hurt, or something else took over. */
    public void interrupted() { games.end(); }

    protected boolean isNew() { return games.record(id(), "played") == 0; }

    private int mouse = Integer.MIN_VALUE;
    private boolean mouseMoved;

    protected void begin(GdxRenderer g2) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        mouseMoved = mouse != Integer.MIN_VALUE && mouse != px.mouse();
        mouse = px.mouse();
    }

    protected void button(String label, int i, int x, int y, int w, boolean on, Runnable click) {
        if (on && mouseMoved && px.hover(x, y, w, 15)) chosen = i;  // a mouse that only lies there does not choose
        boolean lit = on && i == chosen;
        px.box(x, y, w, 15, lit ? T.buttonHi() : T.button(), lit ? T.gold() : T.edgeLo());
        px.textCentered(px.fit(label, w - 6), x, y + 4, w, !on ? T.edgeLo() : lit ? T.gold() : T.text());
        if (on) px.hot(x, y, w, 15, click, null);
    }

    protected static final Color COIN = new Color(255, 206, 90), COIN_LO = new Color(196, 140, 52);

    /** A small coin, beside a number. */
    protected void gold(int x, int y) {
        px.rect(x, y + 1, 7, 5, T.ink());
        px.rect(x + 1, y, 5, 7, T.ink());
        px.rect(x + 1, y + 1, 5, 5, COIN);
        px.rect(x + 2, y + 2, 1, 3, Color.WHITE);
        px.rect(x + 4, y + 2, 1, 3, COIN_LO);
    }

    // ── A scene that fills the screen ────────────────────────────────────────

    /** The middle of the screen, and the top of the 426 by 240 art pixels that every screen shows. */
    protected int cx, top;

    protected void beginScene(GdxRenderer g2, Color around) {
        begin(g2);
        cx = px.w / 2;
        top = (px.h - 240) / 2;
        px.rect(0, 0, px.w + 1, px.h + 1, around);
    }

    /** A picture at its own size, its left upper corner so far from the middle and the top. */
    protected void put(gfx.Sprite s, int dx, int dy) { if (s != null) px.image(s, cx + dx, top + dy, s.getWidth(), s.getHeight()); }

    /** One frame of a picture whose frames lie side by side. */
    protected void frame(GdxRenderer g2, gfx.Sprite s, int frame, int w, int h, int x, int y) {
        if (s != null) g2.drawImage(s, x * px.p, y * px.p, (x + w) * px.p, (y + h) * px.p, frame * w, 0, frame * w + w, h);
    }

    private String gift;
    private int giftAt;

    /** Something to keep, if they do not have it yet; {@link #gift} shows it for a while. */
    protected boolean give(String what) {
        if (!games.prize(what)) return false;
        gift = what;
        giftAt = time;
        return true;
    }

    /** What was given, rising over the scene with a few sparks. */
    protected void gift(int x, int y) {
        int age = time - giftAt;
        if (gift == null || age > 300) return;
        gfx.Sprite s = util.ResourceCache.loadImageIfPresent("/res/minigames/" + gift + ".png");
        int up = Math.max(0, 16 - age), at = y + up;
        for (int k = 0; k < 6; k++) {
            int far = 18 + (age / 3 + k * 5) % 12;
            double a = k * Math.PI / 3 + 0.4;
            px.rect(x + (int) Math.round(Math.cos(a) * far), at + (int) Math.round(Math.sin(a) * far), k % 2 + 1, k % 2 + 1, T.gold());
        }
        if (s != null) px.image(s, x - 12, at - 12, 24, 24);
        tag("To keep: " + Games.prizeName(gift), x, at + 17, T.gold(), true);
    }

    /** Something in the scene that can be chosen, with the keys or by pointing at it. The label shows below it. */
    protected void thing(int i, int x, int y, int w, int h, String label, boolean on, Runnable click) {
        if (on && mouseMoved && px.hover(x, y, w, h)) chosen = i;
        boolean lit = on && i == chosen;
        if (lit) for (int k = 0; k < 4; k++) px.rect(x + w / 2 - 3 + k, y - 7 + k - time / 14 % 2, 7 - k * 2, 1, T.gold());
        tag(label, x + w / 2, y + h + 2, !on ? T.edgeLo() : lit ? T.gold() : T.text(), lit);
        if (on) px.hot(x, y - 6, w, h + 20, click, null);
    }

    /** Words on a small dark plate around x. */
    protected void tag(String s, int x, int y, Color c, boolean lit) {
        if (s.isEmpty()) return;
        int w = px.textWidth(s) + 9;
        x = Math.max(2, Math.min(px.w - w - 2, x - w / 2));
        px.box(x, y, w, 13, T.button(), lit ? T.gold() : T.edgeLo());
        px.text(s, x + 5, y + 3, c);
    }

    protected static final Color PAPER = new Color(226, 204, 160), PAPER_LO = new Color(178, 146, 104), WORDS = new Color(66, 42, 38);

    /** A note pinned up somewhere: the rules, for who is new. */
    protected void note(String s, int x, int y, int w) {
        java.util.List<String> lines = px.wrap(s, w - 12);
        int h = lines.size() * 9 + 9;
        px.rect(x + 2, y + 2, w, h, new Color(20, 12, 24, 110));
        px.rect(x, y, w, h, PAPER_LO);
        px.rect(x + 1, y + 1, w - 2, h - 2, PAPER);
        px.rect(x + w - 5, y + h - 5, 4, 4, PAPER_LO);
        px.rect(x + w / 2 - 2, y - 2, 4, 4, T.ink());
        px.rect(x + w / 2 - 1, y - 1, 2, 2, T.red());
        for (int i = 0; i < lines.size(); i++) px.flat(lines.get(i), x + 6, y + 5 + i * 9, WORDS);
    }

    /** A heap of coins that stands on the ground at y; more coins, more and higher stacks. */
    protected void coins(int n, int x, int y) {
        if (n <= 0) return;
        int stacks = Math.min(5, 1 + n / 12), each = Math.min(7, 2 + n / 9);
        for (int s = 0; s < stacks; s++) {
            boolean back = s % 2 == 1;
            int sx = x + (s - stacks / 2) * 7 - (stacks % 2 == 0 ? 0 : 3), sy = y - (back ? 4 : 0), high = Math.max(1, each - s % 3);
            if (!back) px.rect(sx - 1, sy + 1, 12, 2, new Color(30, 14, 20, 90));
            for (int k = 0; k < high; k++) {
                px.rect(sx, sy - k * 2 - 2, 10, 4, T.ink());
                px.rect(sx + 1, sy - k * 2 - 1, 8, 2, COIN_LO);
                px.rect(sx + 1, sy - k * 2 - 1, 4, 1, COIN);
            }
            int t = sy - high * 2 - 1;
            px.rect(sx + 1, t - 1, 8, 1, T.ink());
            px.rect(sx, t, 10, 2, T.ink());
            px.rect(sx + 1, t, 8, 2, COIN);
            px.rect(sx + 2, t, 3, 1, COIN_HI);
        }
    }

    /** Plain buttons in the lower right corner, for what is not lying around in the scene. */
    protected void corner(String[] labels, int from, java.util.function.IntPredicate can, java.util.function.IntConsumer press) {
        int x = Math.min(px.w - 4, cx + 208);
        for (int i = labels.length - 1; i >= from; i--) {
            int at = i, w = Math.max(44, px.textWidth(labels[i]) + 14);
            button(labels[i], i, x -= w, top + 220, w, can.test(i), () -> press.accept(at));
            x -= 4;
        }
    }

    /** What somebody says who stands to the left of x. */
    protected void bubble(String s, int x, int y) {
        if (s == null || s.isEmpty()) return;
        int w = px.textWidth(s) + 11;
        x = Math.min(x, px.w - w - 3);
        px.rect(x + 1, y, w - 2, 15, T.ink());
        px.rect(x, y + 1, w, 13, T.ink());
        px.rect(x + 1, y + 1, w - 2, 13, PAPER);
        px.rect(x + 1, y + 13, w - 2, 1, PAPER_LO);
        for (int k = 1; k < 4; k++) px.rect(x - k, y + 3 + k, 1, 9 - k * 2, T.ink());
        for (int k = 0; k < 3; k++) px.rect(x - k, y + 5 + k, 1, 5 - k * 2, PAPER);
        px.flat(s, x + 6, y + 4, WORDS);
    }

    private static final Color COIN_HI = new Color(255, 240, 180);

    /** How many coins one has, in the upper left corner. */
    protected void myCoins(String below) {
        String mine = "" + gp.player.coin;
        int w = px.textWidth(mine) + 18, x = Math.max(4, cx - 208);
        px.box(x, top + 5, w, 14, T.button(), T.edgeLo());
        gold(x + 4, top + 8);
        px.text(mine, x + 13, top + 8, T.gold());
        tag(below, x + (px.textWidth(below) + 9) / 2, top + 21, T.dim(), false);
    }

    protected static final Color VEIL = new Color(15, 10, 8);

    /** Make the world behind a window a little darker. */
    protected void veil(GdxRenderer g2) {
        g2.setAlpha(Math.min(0.45f, time * 0.03f));
        g2.setColor(VEIL);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        g2.setAlpha(1f);
    }
}
