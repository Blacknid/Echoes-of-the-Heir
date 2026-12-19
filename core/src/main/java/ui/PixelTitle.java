package ui;

import java.util.List;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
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

    // The opening, in ticks: out of the dark, the logo letter by letter, the signs one by one, the rest.
    private static final int DARK = 40, LETTERS_AT = 26, LETTER = 4, LINE_AT = 86, SIGNS_AT = 72, SIGN = 11, FALL = 10, REST_AT = 124, DONE = 146;
    private static final int[] LETTERS = { 0, 24, 44, 62, 80, 98, 119, 142, 165, 182, 200, 223, 250, 268, 274, 292 }; // where each begins in the logo
    private static final Color UNLIT = new Color(46, 36, 50);

    private Sprite[] letters;
    private boolean shown;                   // the long opening is for the start of the game
    private int age, waited, returned;       // returned: ticks left of the short fade when coming back
    private int swing = 99, lastChoice = -1; // ticks since another sign was chosen
    private float gone;                      // 0..1 while the Heir sets off and all of this makes room

    PixelTitle(GamePanel gp) { this.gp = gp; }

    void opened() {
        age = shown ? DONE : 0;
        returned = shown ? 24 : 0;
        shown = true;
    }

    boolean opening() { return age < DONE; }
    void skip() { age = DONE; }

    void tick(UI ui) {
        if (returned > 0) returned--;
        swing++;
        if (ui.commandNum != lastChoice) {
            lastChoice = ui.commandNum;
            swing = 0;
        }
        if (age >= DONE || !gp.titleScene.isLive() && waited++ < 60) return; // first the village has to be there
        age++;
        int sign = age - SIGNS_AT;
        if (sign >= 0 && sign % SIGN == 0 && sign / SIGN < ui.titleMenu().items().size()) gp.playSE(audio.SFX.WOOD, 0.35f, 0.9f + sign / SIGN * 0.06f);
    }

    /** 0 before, 1 after, as far as the opening has come. */
    private float since(int start, int length) { return Math.max(0f, Math.min(1f, (age - start) / (float) length)); }
    private static float steps(float a, int n) { return (float) Math.ceil(a * n) / n; }

    /** {x, y, w, h} of the name box in screen pixels. */
    int[] nameBox() {
        int p = PixelUi.scaleFor(gp.screenHeight);
        return new int[] { (gp.screenWidth / p - 4 - NAME_W) * p, 4 * p, NAME_W * p, NAME_H * p };
    }

    void draw(GdxRenderer g2, UI ui, int tick) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        gone = ui.loading.leaving();
        logo(g2, tick);
        menu(ui, tick);
        g2.setAlpha(steps(since(REST_AT, DONE - REST_AT) * (1f - gone), 5));
        name(ui, tick);
        String info = "[I] Update log   " + Config.getVersionString();
        px.text(info, px.w - 6 - px.textWidth(info), px.h - 13, T.text());
        g2.setAlpha(1f);

        if (!ui.continueStatusMessage.isEmpty()) status(ui);
        float dark = Math.max(1f - since(0, DARK), returned / 24f);
        if (dark > 0f) {
            g2.setAlpha(steps(dark, 6));
            px.rect(0, 0, px.w + 1, px.h + 1, DARKNESS);
            g2.setAlpha(1f);
        }
    }
    private static final Color DARKNESS = new Color(16, 12, 20);

    private void logo(GdxRenderer g2, int tick) {
        Sprite art = PixelUi.iconSprite("hud/logo");
        if (art == null) return;
        int x = 14, y = 12 - Math.round(gone * gone * 70), p = px.p, h = art.getHeight();
        if (letters == null) {
            letters = new Sprite[LETTERS.length - 1];
            for (int i = 0; i < letters.length; i++) letters[i] = art.getSubimage(LETTERS[i], 0, LETTERS[i + 1] - LETTERS[i], h);
        }
        for (int i = 0; i < letters.length; i++) {
            int lit = age - LETTERS_AT - i * LETTER, lx = x + LETTERS[i], w = LETTERS[i + 1] - LETTERS[i];
            if (lit < 0) g2.drawImageTinted(letters[i], lx * p, y * p, w * p, h * p, UNLIT, 1f);
            else px.image(letters[i], lx, y, w, h);
            if (lit >= 0 && lit < 12) g2.drawImageFlash(letters[i], lx * p, y * p, w * p, h * p, steps(1f - lit / 12f, 4) * 0.85f);
        }
        String line = "The Canvas Realm Awaits";
        px.text(line.substring(0, Math.round(since(LINE_AT, 28) * line.length())), x + 6, y + h + 2, T.text());
        if (opening() || gone > 0f) return;

        int shine = (tick % 540) * 7 - 20; // a slanted gleam runs over it every nine seconds
        for (int row = 0; row < h && shine < art.getWidth() + 40; row += 4) {
            int left = Math.max(0, shine - row / 2), right = Math.min(art.getWidth(), shine - row / 2 + 9);
            if (right > left) g2.drawImageFlash(art.getSubimage(left, row, right - left, 4), (x + left) * p, (y + row) * p, (right - left) * p, 4 * p, 0.6f);
        }
        for (int i = 0; i < 3; i++) { // and now and then a spark on an edge
            int beat = tick + i * 61, at = beat % 150, n = beat / 150 * 7 + i * 5;
            if (at >= 20) continue;
            int sx = x + LETTERS[n % 15] + 4 + n % 3 * 3, sy = y + 5 + n * 11 % 20, r = at < 5 || at > 14 ? 1 : 2;
            px.rect(sx - r, sy, r * 2 + 1, 1, SPARK);
            px.rect(sx, sy - r, 1, r * 2 + 1, SPARK);
        }
    }
    private static final Color SPARK = new Color(255, 250, 220);

    /** A signpost: one plank per choice, the chosen one swings out and lights up. */
    private void menu(UI ui, int tick) {
        Menu menu = ui.titleMenu();
        List<MenuItem> items = menu.items();
        int x = 22, foot = px.h - 8;
        int top = Math.max(62, foot - 22 - items.size() * PLANK_STEP);

        int sunk = Math.round((foot - top + 20) * Math.max(1f - since(SIGNS_AT - 30, 22), gone * gone));
        post(x + 12, top - 7 + sunk, foot + sunk);
        menu.beginRects(); // what MouseHandler tests clicks against
        for (int i = 0; i < items.size(); i++) {
            boolean chosen = ui.commandNum == i;
            int y = top + i * PLANK_STEP;
            menu.recordRect(0, (y - 1) * px.p, (x + PLANK_W + 24) * px.p, PLANK_STEP * px.p);
            int out = chosen ? 5 + (tick / 24) % 2 : (i % 2) * 2; // hung by hand, not quite in line
            int landed = age - SIGNS_AT - i * SIGN, since = chosen ? Math.min(landed, swing) : landed;
            if (landed < -FALL) continue;
            if (landed < 0) y -= landed * landed;       // it drops onto its nail
            else if (since < 30) out += Math.round(4f * (float) (Math.sin(since * 0.55) * Math.exp(-since / 9.0)));
            float off = Math.max(0f, gone * 1.7f - i * 0.12f); // and swings off it again
            out += Math.round(6 * (float) Math.sin(Math.min(1f, off * 2) * Math.PI) - off * off * 170);
            plank(x + out, y, chosen);
            px.text(items.get(i).label, x + out + 27, y + 6, chosen ? T.gold() : T.text());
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

    private static final int CLASS_W = 214, CLASS_H = 156, ROW_H = 29;
    private static final String[] ABOUT = { "Much life, strong defense", "Fast attacks, many criticals", "Powerful magic, much mana" };

    /** Choosing a class. It leaves the right side free: there the Heir stands, in the light of the choice. */
    void classes(GdxRenderer g2, UI ui, int tick) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        gone = ui.loading.leaving();
        logo(g2, tick);
        Menu menu = ui.classMenu();
        List<MenuItem> items = menu.items();
        int x = 14 - Math.round(gone * gone * (CLASS_W + 40)), y = Math.max(58, (px.h - CLASS_H) / 2 + 22);
        px.window(x, y, CLASS_W, CLASS_H);
        px.text("Choose your class", x + 12, y + 9, T.gold());
        px.rect(x + 10, y + 21, CLASS_W - 20, 1, T.edgeLo());

        menu.beginRects(); // what MouseHandler tests clicks against
        for (int i = 0; i < 3; i++) {
            boolean chosen = ui.commandNum == i;
            int bx = x + 10 + (chosen ? 2 : 0), by = y + 27 + i * (ROW_H + 4), bw = CLASS_W - 22;
            menu.recordRect((x + 10) * px.p, by * px.p, (CLASS_W - 20) * px.p, ROW_H * px.p);
            px.box(bx, by, bw, ROW_H, chosen ? T.buttonHi() : T.button(), chosen ? T.gold() : T.edgeLo());
            px.rect(bx + 5, by + 5, 3, ROW_H - 10, UI.classColor(i));
            px.text(items.get(i).label, bx + 14, by + 5, chosen ? T.gold() : T.text());
            px.text(ABOUT[i], bx + 14, by + 16, chosen ? T.text() : T.dim());
            if (chosen) px.arrow(bx + bw - 10, by + ROW_H / 2, 1, T.gold());
        }
        int by = y + CLASS_H - 25;
        boolean back = ui.commandNum == 3;
        px.box(x + 10, by, 50, 16, back ? T.buttonHi() : T.button(), back ? T.gold() : T.edgeLo());
        px.textCentered("Back", x + 10, by + 4, 50, back ? T.gold() : T.text());
        menu.recordRect((x + 10) * px.p, by * px.p, 50 * px.p, 16 * px.p);
        px.text("Enter: choose", x + CLASS_W - 12 - px.textWidth("Enter: choose"), by + 4, T.dim());
    }

    /** Over everything, to say why a save did not load. */
    private void status(UI ui) {
        px.rect(0, 0, px.w + 1, px.h + 1, SCRIM);
        List<String> lines = px.wrap(ui.continueStatusMessage, 240);
        int w = 0;
        for (String line : lines) w = Math.max(w, px.textWidth(line));
        int x = (px.w - w) / 2, y = (px.h - lines.size() * 12) / 2;
        px.box(x - 12, y - 10, w + 24, lines.size() * 12 + 16, T.panel(), T.edge());
        for (int i = 0; i < lines.size(); i++) px.text(lines.get(i), x, y + i * 12, T.gold());
    }
}
