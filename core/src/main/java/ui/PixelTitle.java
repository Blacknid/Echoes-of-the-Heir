package ui;

import java.util.List;

import gfx.Color;
import gfx.GdxRenderer;
import main.Config;
import main.GamePanel;

/** The first screen: logo, signpost menu and the player's name, in front of {@link main.TitleScene}. */
final class PixelTitle {

    private static final PixelUi.Theme T = PixelUi.WOOD;

    private static final int NAME_W = 110, NAME_H = 17, PLANK_W = 102, PLANK_STEP = 23;
    private static final Color WOOD_LIGHT = new Color(150, 98, 62), WOOD_MID = new Color(112, 72, 50), WOOD_DARK = new Color(82, 52, 40);
    private static final Color WOOD_EDGE = new Color(196, 140, 90), STONE = new Color(104, 100, 112), STONE_LIGHT = new Color(152, 148, 156);
    private static final int[][] GRAIN = { { 2, 4, 9 }, { 24, 15, 30 }, { 60, 3, 22 }, { 72, 15, 18 }, { 96, 10, 9 }, { 3, 15, 8 } }; // x, y, length
    private static final int[][] STONES = { { -8, 10, 6 }, { 6, 12, 7 }, { -1, 10, 4 } }; // x, width, height
    private static final Color SCRIM = new Color(12, 14, 28, 170);

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);

    PixelTitle(GamePanel gp) { this.gp = gp; }

    /** {x, y, w, h} of the name box in screen pixels. */
    int[] nameBox() {
        int p = PixelUi.scaleFor(gp.screenHeight);
        return new int[] { (gp.screenWidth / p - 4 - NAME_W) * p, 4 * p, NAME_W * p, NAME_H * p };
    }

    void draw(GdxRenderer g2, UI ui, int tick) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        logo();
        menu(ui, tick);
        name(ui, tick);

        String info = "[I] Update log   " + Config.getVersionString();
        px.text(info, px.w - 6 - px.textWidth(info), px.h - 13, T.text());

        if (ui.continueLoading || !ui.continueStatusMessage.isEmpty()) status(ui, tick);
    }

    private void logo() {
        int x = 14, y = 12;
        gfx.Sprite art = PixelUi.iconSprite("hud/logo");
        if (art == null) return;
        px.image(art, x, y, art.getWidth(), art.getHeight());
        px.text("The Canvas Realm Awaits", x + 6, y + art.getHeight() + 2, T.text());
    }

    /** A signpost: one plank per choice, the chosen one swings out and lights up. */
    private void menu(UI ui, int tick) {
        Menu menu = ui.titleMenu();
        List<MenuItem> items = menu.items();
        int x = 22, foot = px.h - 8;
        int top = Math.max(62, foot - 22 - items.size() * PLANK_STEP);

        post(x + 12, top - 7, foot);
        menu.beginRects(); // what MouseHandler tests clicks against
        for (int i = 0; i < items.size(); i++) {
            boolean chosen = ui.commandNum == i;
            int y = top + i * PLANK_STEP;
            int out = chosen ? 5 + (tick / 24) % 2 : (i % 2) * 2; // hung by hand, not quite in line
            plank(x + out, y, chosen);
            px.text(items.get(i).label, x + out + 27, y + 6, chosen ? T.gold() : T.text());
            menu.recordRect(0, (y - 1) * px.p, (x + PLANK_W + 24) * px.p, PLANK_STEP * px.p);
        }
    }

    private void post(int x, int top, int foot) {
        px.rect(x - 1, top, 10, foot - top, T.ink());
        px.rect(x, top - 1, 8, 1, T.ink());
        px.rect(x, top, 8, foot - top, WOOD_MID);
        px.rect(x, top, 8, 1, WOOD_EDGE);
        px.rect(x, top, 2, foot - top, WOOD_LIGHT);
        px.rect(x + 6, top, 2, foot - top, WOOD_DARK);
        for (int[] s : STONES) { // a few stones holding it up
            px.rect(x + s[0], foot - s[2], s[1], s[2] + 2, T.ink());
            px.rect(x + s[0] + 1, foot - s[2] + 1, s[1] - 2, s[2], STONE);
            px.rect(x + s[0] + 1, foot - s[2] + 1, s[1] - 2, 1, STONE_LIGHT);
        }
    }

    private void plank(int x, int y, boolean chosen) {
        int w = PLANK_W, h = 19, tip = 8;
        Color body = chosen ? WOOD_LIGHT : WOOD_MID, low = chosen ? WOOD_MID : WOOD_DARK, line = chosen ? T.gold() : WOOD_EDGE;
        px.rect(x, y, w, h, T.ink());
        px.rect(x - 1, y + 1, w + 1, h - 2, T.ink());
        for (int i = 0; i <= tip; i++) px.rect(x + w + i, y + i, 1, h - 2 * i, T.ink()); // pointed end
        px.rect(x, y + 1, w, h - 2, body);
        for (int i = 0; i < tip; i++) px.rect(x + w + i, y + 1 + i, 1, h - 2 - 2 * i, body);
        px.rect(x, y + 1, w, 1, line);
        for (int i = 0; i < tip; i++) px.rect(x + w + i, y + 1 + i, 1, 1, line);
        px.rect(x, y + h - 2, w, 1, low);
        for (int[] g : GRAIN) px.rect(x + g[0], y + g[1], g[2], 1, low);
        for (int ny : new int[] { y + 5, y + 12 }) { // nails into the post
            px.rect(x + 14, ny, 3, 3, T.ink());
            px.rect(x + 14, ny, 2, 2, STONE_LIGHT);
        }
    }

    private void name(UI ui, int tick) {
        String name = ui.playerUsername;
        boolean typing = ui.usernameFieldFocused, refused = ui.usernameNagTimer > 0, blink = (tick / 20) % 2 == 0;
        int x = px.w - 4 - NAME_W, y = 4;
        Color edge = refused ? T.red() : typing || name.isBlank() && blink ? T.gold() : T.edge();
        px.box(x, y, NAME_W, NAME_H, T.button(), edge);
        px.icon("hud/person", x + 4, y + 4);

        int room = NAME_W - 22;
        if (name.isEmpty() && !typing) {
            px.text("Your name?", x + 16, y + 5, T.dim());
        } else {
            if (!typing) name = px.fit(name, room);
            while (name.length() > 1 && px.textWidth(name) > room) name = name.substring(1); // keep the end in view
            px.text(name, x + 16, y + 5, T.text());
            if (typing && blink) px.rect(x + 17 + px.textWidth(name), y + 4, 1, 9, T.gold());
        }

        String hint = refused ? "Choose a name first!" : typing ? "Enter to confirm"
                : name.isBlank() || px.hover(x, y, NAME_W, NAME_H) ? "Click or press U" : null;
        if (hint == null) return;
        int w = px.textWidth(hint) + 10;
        px.box(px.w - 4 - w, y + NAME_H + 1, w, 14, T.panel(), refused ? T.red() : T.edge());
        px.text(hint, px.w + 1 - w, y + NAME_H + 4, T.text());
    }

    /** Over everything while a save loads, or to say why it did not. */
    private void status(UI ui, int tick) {
        String s = ui.continueStatusMessage;
        String widest = s;
        if (ui.continueLoading && s.startsWith("Loading")) {
            s = "Loading" + "...".substring(0, (tick / 20) % 4);
            widest = "Loading...";
        }
        px.rect(0, 0, px.w + 1, px.h + 1, SCRIM);
        List<String> lines = px.wrap(widest, 240);
        int w = 0;
        for (String line : lines) w = Math.max(w, px.textWidth(line));
        int x = (px.w - w) / 2, y = (px.h - lines.size() * 12) / 2;
        px.box(x - 12, y - 10, w + 24, lines.size() * 12 + 16, T.panel(), T.edge());
        if (lines.size() == 1) px.text(s, x, y, T.gold());
        else for (int i = 0; i < lines.size(); i++) px.text(lines.get(i), x, y + i * 12, T.gold());
    }
}
