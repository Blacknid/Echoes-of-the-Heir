package object;

import audio.SFX;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import util.ResourceCache;

/** The board with the wishes of the village (see minigame.Wishes). Its slips are drawn as they really are. */
public class OBJ_Board extends Entity {

    private static final int ART_W = 48, ART_H = 46, PX = 2;
    private static final Color PAPER = new Color(238, 224, 190), PAPER_LO = new Color(196, 176, 136), PIN = new Color(206, 64, 52),
            TAKEN = new Color(80, 150, 210), INK = new Color(36, 20, 14);

    private final Sprite art = ResourceCache.loadImageIfPresent("/res/objects/wish_board.png");

    public OBJ_Board(GamePanel gp) {
        super(gp);
        type = TYPE_OBSTACLE;
        name = "Wish board";
        collision = true;
        int ts = gp.tileSize;
        solidArea.setBounds(-ts / 4, ts * 5 / 8, ts * 3 / 2, ts * 5 / 16);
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

    private int left() { return worldX + gp.tileSize / 2 - ART_W * PX / 2; }
    private int top() { return worldY + gp.tileSize - ART_H * PX + 4; }

    @Override
    public void draw(GdxRenderer g2) {
        if (art == null || !gp.isEntityInViewport(this, gp.tileSize)) return;
        int x = left() - gp.viewLeft(), y = top() - gp.viewTop();
        g2.drawImage(art, x, y, ART_W * PX, ART_H * PX);
        if (!gp.games.allowed()) return;
        var wishes = gp.games.wishes;
        var board = wishes.board();
        long now = gp.ticks();
        for (int i = 0; i < board.length; i++) {
            if (board[i] == null) continue;
            boolean taken = wishes.taken(board[i]);
            int sx = x + (9 + i % 2 * 16 + i / 2 * 3) * PX, sy = y + (19 + i / 2 * 6 - i % 2) * PX;
            boolean lifts = (now / 7 + i * 41) % 230 < 7 && !taken;     // a breeze lifts a corner now and then
            fill(g2, sx, sy + PX, 11, 7, INK);
            fill(g2, sx + PX, sy + PX, 9, lifts ? 5 : 6, taken ? PAPER_LO : PAPER);
            if (!taken) for (int k = 0; k < 2; k++) fill(g2, sx + 2 * PX, sy + (3 + k * 2) * PX, 6 - k * 2, 1, PAPER_LO);
            fill(g2, sx + 5 * PX, sy, 1, 1, taken ? TAKEN : PIN);
        }
    }

    private static void fill(GdxRenderer g2, int x, int y, int w, int h, Color c) {
        g2.setColor(c);
        g2.fillRect(x, y, w * PX, h * PX);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop() + gp.tileSize;
        entity.GroundShadow.box(g2, x - gp.tileSize / 4 + 4, y - 4, gp.tileSize * 3 / 2 - 8, 3);
    }

    @Override public Rect artBounds() { return new Rect(left(), top(), ART_W * PX, ART_H * PX); }
    @Override public Sprite portraitSprite() { return art; }
}
