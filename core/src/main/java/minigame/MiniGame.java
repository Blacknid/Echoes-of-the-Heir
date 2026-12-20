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

    protected static final Color VEIL = new Color(15, 10, 8);

    /** Make the world behind a window a little darker. */
    protected void veil(GdxRenderer g2) {
        g2.setAlpha(Math.min(0.45f, time * 0.03f));
        g2.setColor(VEIL);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        g2.setAlpha(1f);
    }
}
