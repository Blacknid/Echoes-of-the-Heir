package ui;

import java.util.List;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import main.QuestManager;
import main.input.InputBindings;

/** The quest log, built like the journal: all of them on the left, on the right how far the chosen one is. */
final class PixelQuests {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final int ROW = 22, LINE = 11, LIST_W = 150;
    private static final Color VEIL = new Color(15, 10, 8), DONE = new Color(110, 200, 100);
    private static final String[] TICK = { "......#", ".....##", "#...##.", "##.##..", ".###...", "..#...." };

    private final GamePanel gp;
    final PixelUi px = new PixelUi(T);
    final PixelList list = new PixelList(px);
    private List<QuestManager.Page> all = List.of();

    PixelQuests(GamePanel gp) { this.gp = gp; }

    /** The chosen one is shown while playing, or no longer. */
    void showChosen() {
        QuestManager.Page p = chosen();
        if (p == null || p.done()) return;
        gp.questManager.show(p.shown() ? null : p.key());
        gp.playSE(audio.SFX.MENU_SELECT);
    }

    private QuestManager.Page chosen() { return list.chosen() < all.size() && list.chosen() >= 0 ? all.get(list.chosen()) : null; }

    void draw(GdxRenderer g2) {
        if (gp.questManager == null) return;
        all = gp.questManager.pages();
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        g2.setAlpha(0.8f);
        g2.setColor(VEIL);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        g2.setAlpha(1f);
        int w = Math.min(410, px.w - 12), h = Math.min(222, px.h - 12), x = (px.w - w) / 2, y = (px.h - h) / 2, done = 0;
        for (QuestManager.Page p : all) if (p.done()) done++;
        px.window(x, y, w, h);
        px.text("Quests", x + 12, y + 9, T.gold());
        String count = (all.size() - done) + " to do, " + done + " done";
        px.text(count, x + w - 12 - px.textWidth(count), y + 9, T.dim());
        px.rect(x + 8, y + 20, w - 16, 1, T.edgeLo());

        int top = y + 25, bottom = y + h - 19;
        list.lay(all.size(), x + 8, top, LIST_W, bottom - top, ROW);
        for (int i = list.first(); i < list.end(); i++) row(all.get(i), i);
        list.bar(T);
        QuestManager.Page p = chosen();
        if (p == null) px.textCentered("Nobody has asked for anything yet.", x, y + h / 2 - 4, w, T.dim());
        else page(p, x + LIST_W + 16, top, w - LIST_W - 26, bottom - top);
        if (!gp.keyHints.touch()) {
            String keys = "[" + gp.keyHints.key(InputBindings.MENU_UP) + "/" + gp.keyHints.key(InputBindings.MENU_DOWN) + "] Choose   ["
                    + gp.keyHints.key(InputBindings.MENU_CONFIRM) + "] Show on screen   [" + gp.keyHints.key(InputBindings.QUEST_LOG) + "] Close";
            px.textCentered(keys, x, y + h - 14, w, T.dim());
        }
        px.end();
    }

    private void row(QuestManager.Page p, int i) {
        int x = listX(), y = list.top(i), w = list.rowW();
        list.box(i, T);
        if (p.done()) tick(x + 6, y + 7);
        else if (p.shown()) px.star(x + 6, y + 6);
        else px.rect(x + 8, y + 9, 2, 2, T.edge());
        String far = p.done() || p.goal() < 2 ? "" : p.now() + "/" + p.goal();
        int farW = far.isEmpty() ? 0 : px.textWidth(far) + 6;
        px.text(px.fit(p.name(), w - 24 - farW), x + 18, y + 6, p.done() ? T.dim() : T.text());
        if (farW > 0) px.text(far, x + w - farW, y + 6, T.gold());
    }

    private int listX() { return (px.w - Math.min(410, px.w - 12)) / 2 + 8; }

    private void tick(int x, int y) {
        for (int r = 0; r < TICK.length; r++) for (int c = 0; c < 7; c++) if (TICK[r].charAt(c) == '#') px.rect(x + c, y + r, 1, 1, DONE);
    }

    private void page(QuestManager.Page p, int x, int y, int w, int h) {
        int at = y + 2, floor = y + h - (p.done() ? 2 : 20);
        px.text(px.fit(p.name(), w), x, at, T.gold());
        at += 13;
        if (!p.from().isEmpty()) {
            px.text(px.fit(p.from(), w), x, at, T.dim());
            at += 13;
        }
        for (String line : px.wrap(p.text(), w)) {
            if (line.isBlank() || at + 9 > floor) continue;
            px.text(line, x, at, T.text());
            at += LINE;
        }
        at += 3;
        px.rect(x, at, w, 1, T.edgeLo());
        at += 6;

        // What was done, then what is to do now. If it is too much, the oldest is left out.
        int now = p.done() ? 0 : 2 + LINE * (p.todo().isEmpty() ? 0 : px.wrap(p.todo(), w - 14).size()) + (p.goal() > 1 ? 18 : 0), from = p.before().size(), room = floor - at - now;
        while (from > 0) {
            int need = LINE * px.wrap(p.before().get(from - 1), w - 14).size() + 2;
            if (need > room) break;
            room -= need;
            from--;
        }
        for (int i = from; i < p.before().size(); i++) {
            tick(x, at + 1);
            for (String line : px.wrap(p.before().get(i), w - 14)) {
                px.text(line, x + 13, at, T.dim());
                at += LINE;
            }
            at += 2;
        }
        if (p.done()) return;
        if (!p.todo().isEmpty()) {
            px.arrow(x + 1, at, 1, T.gold());
            for (String line : px.wrap(p.todo(), w - 14)) {
                if (at + 9 > floor) break;
                px.text(line, x + 13, at, T.text());
                at += LINE;
            }
        }
        if (p.goal() > 1 && at + 12 <= floor) {
            float part = p.now() / (float) p.goal();
            String far = p.now() + "/" + p.goal() + (p.clock().isEmpty() ? "" : "  " + p.clock());
            int farW = px.textWidth(far);
            px.bar(x + 13, at + 4, w - 20 - farW, 5, part, part, p.goal(), p.now() >= p.goal() ? DONE : T.gold());
            px.text(far, x + w - farW, at + 3, T.dim());
        }
        px.textButton(p.shown() ? "Shown on screen" : "Show on screen", x + w - 104, y + h - 17, 104, 16, p.shown() ? T.gold() : T.edge(), this::showChosen);
        if (p.shown()) px.star(x + w - 100, y + h - 12);
    }
}
