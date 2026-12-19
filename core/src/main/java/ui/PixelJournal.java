package ui;

import java.util.ArrayList;
import java.util.List;

import data.MemoryJournal.MemoryFragment;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import main.input.InputBindings;

/** The memory journal: every memory on the left, the chosen one with its painting on the right. */
final class PixelJournal {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final int ROW = 22, LINE = 11;
    private static final Color VEIL = new Color(15, 10, 8);

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private final List<Rect> rows = new ArrayList<>(); // where they were drawn, for the mouse
    private int first;

    PixelJournal(GamePanel gp) { this.gp = gp; }

    void draw(GdxRenderer g2) {
        rows.clear();
        if (gp.memoryJournal == null) return;
        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        g2.setAlpha(0.8f);
        g2.setColor(VEIL);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        g2.setAlpha(1f);

        List<MemoryFragment> all = gp.memoryJournal.getAllSorted();
        int chosen = Math.max(0, Math.min(all.size() - 1, gp.ui.journalSelectedIndex));
        int w = Math.min(410, px.w - 12), h = Math.min(222, px.h - 12), x = (px.w - w) / 2, y = (px.h - h) / 2;
        int listW = 150;
        px.window(x, y, w, h);
        px.text("Memory Journal", x + 12, y + 9, T.gold());
        String count = gp.memoryJournal.getCount() + " / " + gp.memoryJournal.getTotal();
        px.text(count, x + w - 12 - px.textWidth(count), y + 9, T.dim());
        px.rect(x + 8, y + 20, w - 16, 1, T.edgeLo());

        int top = y + 25, fit = Math.max(1, (h - 44) / ROW);
        first = Math.max(0, Math.min(first, all.size() - fit));
        if (chosen < first) first = chosen;
        if (chosen >= first + fit) first = chosen - fit + 1;
        for (int i = first; i < all.size() && i < first + fit; i++) {
            MemoryFragment f = all.get(i);
            int ry = top + (i - first) * ROW;
            rows.add(new Rect((x + 8) * px.p, ry * px.p, listW * px.p, ROW * px.p));
            px.box(x + 8, ry, listW, ROW - 2, i == chosen ? T.buttonHi() : T.button(), i == chosen ? T.gold() : T.edgeLo());
            if (f.collected) px.image(MemoryPainting.picture(f.id), x + 11, ry + 3, 24, 14);
            else {
                px.rect(x + 11, ry + 3, 24, 14, T.ink());
                px.textCentered("?", x + 11, ry + 6, 24, T.edgeLo());
            }
            px.text(px.fit(f.collected ? f.name : "Not found yet", listW - 36), x + 39, ry + 6, f.collected ? T.text() : T.dim());
        }
        if (first > 0) px.rect(x + listW / 2, top - 3, 16, 1, T.gold());
        if (first + fit < all.size()) px.rect(x + listW / 2, top + fit * ROW, 16, 1, T.gold());

        if (!all.isEmpty()) page(g2, all.get(chosen), x + listW + 14, top, w - listW - 22, h - 45);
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
