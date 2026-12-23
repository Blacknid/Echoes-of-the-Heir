package ui;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import map.ExitSense;

/** The name over a way out, and the name of the place one has just come to. */
final class ExitSigns {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final Color SHUT = new Color(176, 168, 160);
    private static final String[] LOCK = { ".###.", ".#.#.", "#####", "##.##", "#####" };
    private static final int STAYS = 130, SLIDES = 12;

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private String place;
    private int left;

    ExitSigns(GamePanel gp) { this.gp = gp; }

    void arrivedAt(String name) {
        place = name;
        left = STAYS;
    }

    void update() { if (left > 0) left--; }

    void clear() { left = 0; }

    void draw(GdxRenderer g2) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        if (gp.nearbyInteractable == null && gp.player.talkTarget() == null) sign(gp.exitSense.sign());
        if (left > 0) {
            int w = px.textWidth(place) + 16, in = Math.min(SLIDES, Math.min(left, STAYS - left)), x = 6 - (w + 8) * (SLIDES - in) / SLIDES;
            px.box(x, px.h - 24, w, 17, T.panel(), T.edge());
            px.textCentered(place, x, px.h - 19, w, T.gold());
        }
        px.origin(0, 0);
    }

    private void sign(ExitSense.Sign s) {
        if (s == null) return;
        int more = s.open() ? 0 : 9, w = px.textWidth(s.name()) + 12 + more, h = 16;
        int x = gp.player.getCenterX(), y = gp.player.getCenterY(); // the place on the exit that is closest
        x = Math.max(s.box().x, Math.min(s.box().x + s.box().width, x));
        y = Math.max(s.box().y, Math.min(s.box().y + s.box().height, y));
        if (s.side() == Entity.DIR_UP || s.side() == Entity.DIR_DOWN) x = s.box().width > 3 * gp.tileSize ? x : s.box().x + s.box().width / 2;
        int sx = Math.round(gp.dlgX(x - gp.getCamWorldX() + gp.player.screenX)) / px.p - w / 2, sy = Math.round(gp.dlgY(y - gp.getCamWorldY() + gp.player.screenY)) / px.p;
        sy += s.side() == Entity.DIR_UP ? -h - 26 : s.side() == Entity.DIR_DOWN ? 14 : -h - 22;
        sx = Math.max(4, Math.min(px.w - w - 4, sx));
        sy = Math.max(4, Math.min(px.h - h - 4, sy));
        px.box(sx, sy, w, h, T.panel(), T.edge());
        px.text(s.name(), sx + 6, sy + 4, s.open() ? T.gold() : SHUT);
        if (!s.open()) for (int row = 0; row < LOCK.length; row++) for (int c = 0; c < 5; c++) if (LOCK[row].charAt(c) == '#') px.rect(sx + w - 11 + c, sy + 5 + row, 1, 1, SHUT);
    }
}
