package ui;

import java.util.ArrayList;
import java.util.List;

import data.MemoryJournal.MemoryFragment;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import main.input.InputBindings;
import map.Secrets;
import util.ResourceCache;

/** The memory journal: every memory on the left, the chosen one with its painting on the right. Then the torn paintings found so far. */
final class PixelJournal {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final int ROW = 22, LINE = 11;
    private static final Color VEIL = new Color(15, 10, 8);

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private final List<Rect> rows = new ArrayList<>(); // where they were drawn, for the mouse
    private int first;

    PixelJournal(GamePanel gp) { this.gp = gp; }

    /** How many rows there are. */
    int size() { return (gp.memoryJournal == null ? 0 : gp.memoryJournal.getAllSorted().size()) + gp.eHandler.secrets.tornPaintings().size() + (stone() ? 1 : 0) + (gp.games.any() ? 1 : 0); }

    private boolean stone() { return object.OBJ_SwordStone.wasTried(gp); }

    void draw(GdxRenderer g2) {
        rows.clear();
        if (gp.memoryJournal == null) return;
        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        g2.setAlpha(0.8f);
        g2.setColor(VEIL);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        g2.setAlpha(1f);

        List<MemoryFragment> all = gp.memoryJournal.getAllSorted();
        List<String> torn = gp.eHandler.secrets.tornPaintings();
        int oath = stone() ? all.size() + torn.size() : -1, total = all.size() + torn.size() + (oath < 0 ? 0 : 1) + (gp.games.any() ? 1 : 0), chosen = Math.max(0, Math.min(total - 1, gp.ui.journalSelectedIndex));
        int w = Math.min(410, px.w - 12), h = Math.min(222, px.h - 12), x = (px.w - w) / 2, y = (px.h - h) / 2;
        int listW = 150;
        px.window(x, y, w, h);
        px.text("Memory Journal", x + 12, y + 9, T.gold());
        String count = gp.memoryJournal.getCount() + " / " + gp.memoryJournal.getTotal();
        px.text(count, x + w - 12 - px.textWidth(count), y + 9, T.dim());
        px.rect(x + 8, y + 20, w - 16, 1, T.edgeLo());

        int top = y + 25, fit = Math.max(1, (h - 44) / ROW);
        first = Math.max(0, Math.min(first, total - fit));
        if (chosen < first) first = chosen;
        if (chosen >= first + fit) first = chosen - fit + 1;
        for (int i = first; i < total && i < first + fit; i++) {
            int ry = top + (i - first) * ROW;
            rows.add(new Rect((x + 8) * px.p, ry * px.p, listW * px.p, ROW * px.p));
            px.box(x + 8, ry, listW, ROW - 2, i == chosen ? T.buttonHi() : T.button(), i == chosen ? T.gold() : T.edgeLo());
            if (i == oath) {
                Sprite s = ResourceCache.loadImageIfPresent("/res/weapons/Heirs Oath.png");
                if (s != null) px.image(s, x + 7, ry - 6, 32, 32);
                px.text("Sword in a stone", x + 39, ry + 6, T.text());
                continue;
            }
            if (i >= all.size() + torn.size()) {
                Sprite s = ResourceCache.loadImageIfPresent("/res/fish/river_perch.png");
                if (s != null) px.image(s, x + 7, ry - 6, 32, 32);
                px.text("Games and fish", x + 39, ry + 6, T.text());
                continue;
            }
            if (i >= all.size()) {
                String map = torn.get(i - all.size());
                torn(g2, map, x + 11, ry + 3, 24, 14);
                String have = gp.eHandler.secrets.pieces(map) + "/" + Secrets.PIECES;
                px.text(px.fit(gp.worldGuide.name(map), listW - 60), x + 39, ry + 6, T.text());
                px.text(have, x + listW + 2 - px.textWidth(have), ry + 6, T.gold());
                continue;
            }
            MemoryFragment f = all.get(i);
            if (f.collected) px.image(MemoryPainting.picture(f.id), x + 11, ry + 3, 24, 14);
            else {
                px.rect(x + 11, ry + 3, 24, 14, T.ink());
                px.textCentered("?", x + 11, ry + 6, 24, T.edgeLo());
            }
            px.text(px.fit(f.collected ? f.name : "Not found yet", listW - 36), x + 39, ry + 6, f.collected ? T.text() : T.dim());
        }
        if (first > 0) px.rect(x + listW / 2, top - 3, 16, 1, T.gold());
        if (first + fit < total) px.rect(x + listW / 2, top + fit * ROW, 16, 1, T.gold());

        if (gp.games.any() && chosen == total - 1) gamesPage(x + listW + 14, top, w - listW - 22, h - 45);
        else if (chosen == oath) stonePage(g2, x + listW + 14, top, w - listW - 22);
        else if (chosen >= all.size() && !torn.isEmpty()) tornPage(g2, torn.get(chosen - all.size()), x + listW + 14, top, w - listW - 22, h - 45);
        else if (!all.isEmpty()) page(g2, all.get(chosen), x + listW + 14, top, w - listW - 22, h - 45);
        String keys = gp.keyHints.touch() ? "" : "[" + gp.keyHints.key(InputBindings.MENU_UP) + "/" + gp.keyHints.key(InputBindings.MENU_DOWN)
                + "] Choose   [" + gp.keyHints.key(InputBindings.JOURNAL) + "] Close";
        px.textCentered(keys, x, y + h - 14, w, T.dim());
    }

    private void page(GdxRenderer g2, MemoryFragment f, int x, int y, int w, int h) {
        boolean big = w >= MemoryPainting.W * 2 + 14 && h >= MemoryPainting.H * 2 + 70;
        int size = big ? 2 : 1, pw = MemoryPainting.W * size, ph = MemoryPainting.H * size;
        int left = x + (w - pw) / 2, at = y + MemoryPainting.RIM + 1;
        if (!f.collected) {
            MemoryPainting.frame(px, left, at, pw, ph);
            px.rect(left, at, pw, ph, T.button());
            px.textCentered("?", left, at + ph / 2 - 4, pw, T.dim());
            px.textCentered("You do not remember this yet.", x, at + ph + 18, w, T.dim());
            return;
        }
        MemoryPainting.frame(px, left, at, pw, ph);
        px.image(MemoryPainting.picture(f.id), left, at, pw, ph);
        at += ph + MemoryPainting.RIM + 5;
        px.textCentered(f.name, x, at, w, T.gold());
        at += 12;
        px.textCentered("Found in: " + place(f.source), x, at, w, T.dim());
        at += 15;
        for (String line : f.text) {
            if (line == null) continue;
            for (String part : px.wrap(line, w - 4)) {
                if (at + 9 > y + h) return;
                px.textCentered(part, x, at, w, T.text());
                at += LINE;
            }
        }
    }

    private void tornPage(GdxRenderer g2, String map, int x, int y, int w, int h) {
        int size = w >= MemoryPainting.W * 2 + 14 && h >= MemoryPainting.H * 2 + 70 ? 2 : 1, pw = MemoryPainting.W * size, ph = MemoryPainting.H * size;
        int left = x + (w - pw) / 2, at = y + MemoryPainting.RIM + 1, have = gp.eHandler.secrets.pieces(map);
        MemoryPainting.frame(px, left, at, pw, ph);
        torn(g2, map, left, at, pw, ph);
        at += ph + MemoryPainting.RIM + 5;
        px.textCentered(gp.worldGuide.name(map), x, at, w, T.gold());
        px.textCentered(have < Secrets.PIECES ? "Pieces found: " + have + " of " + Secrets.PIECES : "The painting is whole again.", x, at + 15, w, T.text());
        if (have < Secrets.PIECES) px.textCentered("The others are still somewhere on that map.", x, at + 15 + LINE, w, T.dim());
    }

    private entity.Entity oathSword;

    private void stonePage(GdxRenderer g2, int x, int y, int w) {
        boolean taken = object.OBJ_SwordStone.wasTaken(gp);
        Sprite sheet = ResourceCache.loadImageIfPresent("/res/Interactive/secrets/village/sword_stone.png");
        if (oathSword == null) oathSword = data.ItemFactory.create(gp, "heirs_oath");
        int at = y + 2, left = x + (w - (taken ? 164 : 96)) / 2;
        if (sheet != null) px.image(sheet.getSubimage(taken ? 48 : 0, 0, 48, 48), left, at, 96, 96);
        if (oathSword != null && taken) px.image(oathSword.down1, left + 100, at + 22, 64, 64);
        else if (oathSword != null) object.OBJ_SwordStone.drawIn(g2, oathSword, (left + 46) * px.p, (at + 44) * px.p, 0, 2 * px.p);
        at += 106;
        px.textCentered("The sword in the stone", x, at, w, T.gold());
        at += 16;
        String text = taken ? "It let go. The stone was only keeping it warm until somebody came who did not want to be a hero, just to keep a promise."
            : "It knows how strong I am. Every time I come back a little stronger, it sits a little looser.";
        for (String part : px.wrap(text, w - 8)) {
            px.textCentered(part, x, at, w, T.text());
            at += LINE;
        }
    }

    /** What was caught, map by map, and the best of every game. */
    private void gamesPage(int x, int y, int w, int h) {
        int at = y, cell = (w - 4) / 3;
        for (var map : minigame.FishBook.maps().entrySet()) {
            px.text(px.fit(gp.worldGuide.name(map.getKey()), w), x, at, T.dim());
            int i = 0;
            for (var f : map.getValue()) {
                int cx = x + i % 3 * cell, n = gp.games.record("fish", f.id());
                px.box(cx, at + 10, cell - 3, 28, n > 0 ? T.slot() : T.button(), T.edgeLo());
                if (n > 0) {
                    Sprite s = ResourceCache.loadImageIfPresent("/res/fish/" + f.id() + ".png");
                    if (s != null) px.image(s, cx + 1, at + 8, 32, 32);
                    px.text("x" + n, cx + 36, at + 15, T.text());
                    int g = gp.games.record("fishg", f.id());
                    px.text(px.fit(g > 0 ? minigame.FishBook.kg(g) : "-", cell - 38), cx + 36, at + 26, gp.games.record("fishtrophy", f.id()) > 0 ? T.gold() : T.text());
                } else px.textCentered(f.time() != null ? "? " + f.time() : "?", cx, at + 20, cell - 3, T.dim());
                i++;
            }
            at += 42;
        }
        px.rect(x, at, w, 1, T.edgeLo());
        at += 6;
        int won = gp.games.record("dice", "won"), coins = gp.games.record("dice", "coins");
        px.text("Dice", x, at, T.gold());
        px.text(gp.games.record("dice", "played") == 0 ? "Not played yet." : won + " won, " + gp.games.record("dice", "best row") + " in a row, " + (coins > 0 ? "+" : "") + coins + " coins", x + 42, at, T.text());
        var wishes = gp.games.wishes;
        px.text("Wishes", x, at + 11, T.gold());
        px.text(wishes.doneCount() + " came true, " + wishes.paintedCount() + " of " + wishes.people().size() + " painted", x + 42, at + 11, T.text());
        px.textCentered("Your heaviest fish. Gold: you caught a trophy", x, y + h - 9, w, T.dim());
    }

    private static final Color TEAR = new Color(58, 42, 40), CANVAS = new Color(104, 82, 70);

    /** The painting of a map, res/paintings/<map id>.png, with holes where pieces are missing. */
    private void torn(GdxRenderer g2, String map, int x, int y, int w, int h) {
        Sprite own = ResourceCache.loadImageIfPresent("/res/paintings/" + map + ".png");
        if (own == null) own = ResourceCache.loadImageIfPresent("/res/paintings/unknown.png");
        if (own != null) px.image(own, x, y, w, h);
        for (int n = 1; n <= Secrets.PIECES; n++) {
            if (gp.eHandler.secrets.hasPiece(map, n)) continue;
            for (int row = 0; row < h; row++) {
                int from = tear(n - 1, row, w, h), to = tear(n, row, w, h);
                px.rect(x + from, y + row, to - from, 1, CANVAS);
                if (n > 1) px.rect(x + from, y + row, 1, 1, TEAR);
                if (n < Secrets.PIECES) px.rect(x + to - 1, y + row, 1, 1, TEAR);
            }
        }
    }

    /** Where piece n ends in this row: a slanted, jagged line. */
    private static int tear(int n, int row, int w, int h) {
        if (n <= 0) return 0;
        if (n >= Secrets.PIECES) return w;
        double t = row / (double) h, slant = (n % 2 == 0 ? 1 : -1) * (t - 0.5) * 0.09;
        double jag = (Math.abs((t * 5 + n * 0.37) % 1 - 0.5) - 0.25) * 0.05 + Math.sin(t * 23 + n * 5) * 0.008;
        return (int) Math.round(w * (n / (double) Secrets.PIECES + slant + jag));
    }

    /** "shattered_lake" to "Shattered Lake". */
    private static String place(String source) {
        StringBuilder out = new StringBuilder();
        for (String word : (source == null ? "" : source).split("_")) {
            if (word.isEmpty()) continue;
            out.append(out.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.length() == 0 ? "Unknown" : out.toString();
    }

    /** The memory under the mouse, or -1. */
    int at(int screenX, int screenY) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).contains(screenX, screenY)) return first + i;
        return -1;
    }
}
