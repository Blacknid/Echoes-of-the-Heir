package object;

import audio.SFX;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import util.ResourceCache;

/**
 * The board with the wishes of the village (see minigame.Wishes). Its slips are drawn as they really are.
 * One pixel of its art is as big as one of the hero's: 2 in the world.
 */
public class OBJ_Board extends Entity {

    private static final int ART_W = 80, ART_H = 82, PX = 2;
    /** The middle of the board itself, without the lantern. */
    private static final int MIDDLE = 37, PAPER_W = 11;
    /** Where the four slips hang, in pixels of the art. */
    private static final int[][] SLIPS = { { 28, 30 }, { 45, 29 }, { 19, 43 }, { 38, 44 } };
    /** The hook of the lantern, and its two pictures, dark and lit: they hang from the middle of their top row. */
    private static final int HOOK_X = 73, HOOK_Y = 31, LANTERN_W = 13, LANTERN_H = 18;
    private static final int BIRD_W = 9, BIRD_H = 8;
    private static final Color[] PAPER = { new Color(240, 226, 192), new Color(226, 232, 226), new Color(244, 214, 176), new Color(236, 222, 150) };
    private static final Color PAPER_LO = new Color(150, 122, 96), SHADE = new Color(84, 43, 37), PIN = new Color(206, 64, 52), RIBBON = new Color(92, 132, 208),
            RIBBON_LO = new Color(62, 88, 156), DONE = new Color(255, 214, 96), GLOW = new Color(255, 190, 90);

    private final Sprite art = ResourceCache.loadImageIfPresent("/res/objects/wish_board.png");
    private final Sprite lantern = ResourceCache.loadImageIfPresent("/res/objects/wish_board_lantern.png");
    private final Sprite bird = ResourceCache.loadImageIfPresent("/res/objects/wish_board_bird.png");

    /** The bird: when it came or left, and whether it is there. */
    private long birdSince = Long.MIN_VALUE / 2;
    private boolean birdHere;
    private int birdSpot = 24, birdGoes = 1;

    /** The lantern: how far it hangs out, in radians, how fast that changes, and when that was. */
    private double hangs = 0.06, turns;
    private long swungAt = -1;
    private int walkerX;

    public OBJ_Board(GamePanel gp) {
        super(gp);
        type = TYPE_OBSTACLE;
        name = "Wish board";
        verb = "Read";
        collision = true;
        interactRange = gp.tileSize;
        int ts = gp.tileSize;
        solidArea.setBounds(-ts / 2, ts * 11 / 16, ts * 2, ts / 4);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    @Override
    public void interact() {
        if (!gp.games.allowed()) {
            gp.ui.addMessage("The board is empty today.", Color.WHITE);
            return;
        }
        gp.playSE(SFX.MENU_SELECT, 0.6f, 0.9f);
        gp.games.start("board", null);
    }

    private int left() { return worldX + gp.tileSize / 2 - MIDDLE * PX; }
    private int top() { return worldY + gp.tileSize - ART_H * PX + 4; }

    /** From the evening to the morning. */
    private boolean lit() { return gp.eManager != null && gp.eManager.dayState != 0; }

    /** The lantern is a pendulum: the wind plays with it, and who walks by gives it a push. */
    private void swing() {
        long now = gp.ticks();
        int x = gp.player.getCenterX(), push = x - walkerX;
        if (swungAt < 0 || now - swungAt > 60 || Math.abs(push) > gp.tileSize) push = 0;
        walkerX = x;
        boolean near = Math.hypot(x - left() - HOOK_X * PX, gp.player.getCenterY() - worldY - gp.tileSize / 2.0) < gp.tileSize * 1.3;
        if (near && push != 0) turns += Math.signum(push) * 0.0016;
        double blows = gp.eManager != null && gp.eManager.isRainy() ? 3 : 1;
        for (long t = Math.max(swungAt, now - 30); t < now; t++) {
            double wind = (Math.sin(t / 97.0) * 1.6 + Math.sin(t / 34.0 + 2) * 0.5 + Math.sin(t / 25.0 + Math.sin(t / 211.0) * 3) * 0.35) * 0.00008;
            turns += wind * blows - Math.sin(hangs) * 0.0016;        // about two and a half seconds there and back
            turns *= 0.992;
            hangs = Math.max(-0.4, Math.min(0.4, hangs + turns));
        }
        swungAt = now;
    }

    /** How far this row of the lantern is out, in pixels of the art. */
    private int out(int row) { return (int) Math.round(-Math.sin(hangs) * row); }

    /** For GamePanel.collectLights. */
    public void addLight(environment.Lightning light) {
        if (!lit() || !gp.isEntityInViewport(this, gp.tileSize * 4)) return;
        float flicker = 0.6f + 0.05f * (float) Math.sin(gp.ticks() * 0.11) + 0.03f * (float) Math.sin(gp.ticks() * 0.37);
        light.addLight(left() + (int) ((HOOK_X + 0.5 - Math.sin(hangs) * 12) * PX), top() + (int) ((HOOK_Y + Math.cos(hangs) * 12) * PX), gp.tileSize * 3, GLOW, flicker);
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (art == null || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        int x = left() - gp.viewLeft(), y = top() - gp.viewTop();
        g2.drawImage(art, x, y, ART_W * PX, ART_H * PX);
        slips(g2, x, y);
        swing();
        if (lantern != null) {
            int u = lit() ? LANTERN_W : 0, lx = HOOK_X - LANTERN_W / 2;   // row by row: its edges stay clean, and each step is a small one
            for (int row = 0, to; row < LANTERN_H; row = to) {
                int out = out(row);
                for (to = row + 1; to < LANTERN_H && out(to) == out; to++) { }
                g2.drawImage(lantern, x + (lx + out) * PX, y + (HOOK_Y + row) * PX, x + (lx + out + LANTERN_W) * PX, y + (HOOK_Y + to) * PX, u, row, u + LANTERN_W, to);
            }
        }
        bird(g2, x, y);
    }

    private void slips(GdxRenderer g2, int x, int y) {
        if (!gp.games.allowed()) return;
        var wishes = gp.games.wishes;
        var board = wishes.board();
        long now = gp.ticks();
        for (int i = 0; i < board.length && i < SLIPS.length; i++) {
            if (board[i] == null) continue;
            boolean taken = wishes.taken(board[i]), ready = wishes.ready(board[i]);
            int sx = x + SLIPS[i][0] * PX, sy = y + SLIPS[i][1] * PX, w = PAPER_W, h = i % 2 == 0 ? 12 : 11;
            boolean lifts = (now / 7 + i * 41) % 170 < 9;                // a breeze lifts it now and then
            fill(g2, sx + 1 * PX, sy + PX, w, h, SHADE);
            fill(g2, sx, sy, w, lifts ? h - 3 : h, PAPER[i]);
            fill(g2, sx, sy, w, 1, Color.WHITE);
            if (lifts) fill(g2, sx + PX, sy + (h - 3) * PX, w, 1, PAPER_LO);
            else {
                fill(g2, sx + (w - 1) * PX, sy + (h - 2) * PX, 1, 2, PAPER_LO);
                fill(g2, sx + (w - 2) * PX, sy + (h - 1) * PX, 1, 1, PAPER_LO);
            }
            fill(g2, sx + 3 * PX, sy + 3 * PX, 4, 3, taken ? RIBBON_LO : PAPER_LO);
            fill(g2, sx + 2 * PX, sy + 7 * PX, 6, 1, PAPER_LO);
            if (!lifts) fill(g2, sx + 2 * PX, sy + 9 * PX, 4, 1, PAPER_LO);
            fill(g2, sx + 5 * PX, sy - PX, 2, 2, PIN);
            if (taken) {
                fill(g2, sx + 8 * PX, sy - PX, 2, h + 2, RIBBON);
                fill(g2, sx + 10 * PX, sy, 1, h, RIBBON_LO);
            }
            if (ready) glint(g2, sx + 5 * PX, sy + 5 * PX, (int) ((now + i * 23) % 70));
        }
    }

    /** What can be handed in twinkles, so that it is seen from far. */
    private static void glint(GdxRenderer g2, int cx, int cy, int t) {
        if (t > 32) return;
        int r = t < 8 || t > 24 ? 1 : t < 14 || t > 18 ? 2 : 4;
        fill(g2, cx - r * PX, cy, r * 2 + 1, 1, DONE);
        fill(g2, cx, cy - r * PX, 1, r * 2 + 1, DONE);
        fill(g2, cx - PX, cy, 3, 1, Color.WHITE);
        fill(g2, cx, cy, 1, 1, Color.WHITE);
    }

    /** By day a bird rests on the roof, until somebody comes near. */
    private void bird(GdxRenderer g2, int x, int y) {
        if (bird == null) return;
        long now = gp.ticks(), age = now - birdSince;
        boolean near = Math.hypot(gp.player.getCenterX() - left() - MIDDLE * PX, gp.player.getCenterY() - worldY) < gp.tileSize * 3;
        boolean bad = lit() || gp.eManager != null && gp.eManager.isRainy();
        if (birdHere && age > 60 && (near || bad || age > 2400)) {
            birdHere = false;
            birdSince = now;
            birdGoes = gp.player.getCenterX() < left() + birdSpot * PX ? 1 : -1;
            age = 0;
        } else if (!birdHere && !near && !bad && age > 900 + worldX % 500) {
            birdHere = true;
            birdSince = now;
            birdSpot = 14 + (int) (now % 40);
            birdGoes = now % 2 == 0 ? 1 : -1;
            age = 0;
        }
        double far = birdHere ? Math.max(0, 1 - age / 50.0) : age / 50.0;
        if (far >= 1) return;
        int frame, bx = birdSpot, by = -6;
        if (far > 0) {
            frame = 3 + (int) (now / 4 % 2);
            bx += (int) Math.round(birdGoes * far * (birdHere ? -92 : 92));
            by -= (int) Math.round(far * far * 68 + far * 20);
        } else frame = now % 260 < 24 ? 2 : now % 190 < 50 ? 1 : 0;
        g2.setAlpha((float) Math.min(1, (1 - far) * 4));
        int dx = x + bx * PX, dy = y + by * PX, w = BIRD_W * PX, h = BIRD_H * PX, u = frame * BIRD_W;
        if (birdGoes > 0) g2.drawImage(bird, dx, dy, dx + w, dy + h, u, 0, u + BIRD_W, BIRD_H);
        else g2.drawImage(bird, dx, dy, dx + w, dy + h, u + BIRD_W, 0, u, BIRD_H);
        g2.setAlpha(1f);
    }

    private static void fill(GdxRenderer g2, int x, int y, int w, int h, Color c) {
        g2.setColor(c);
        g2.fillRect(x, y, w * PX, h * PX);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        int x = left() - gp.viewLeft(), y = worldY - gp.viewTop() + gp.tileSize;
        entity.GroundShadow.box(g2, x + 9 * PX, y - 6, 54 * PX, 4);
    }

    @Override public Rect artBounds() { return new Rect(left(), top(), ART_W * PX, ART_H * PX); }
    @Override public Sprite portraitSprite() { return art; }
}
