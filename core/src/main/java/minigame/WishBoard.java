package minigame;

import java.util.List;

import audio.SFX;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import minigame.Wishes.Wish;

/** The board with the wishes, and beside it the portrait of the village that fills with colour. */
final class WishBoard extends MiniGame {

    private static final int W = 396, H = 220;
    private static final Color CORK = new Color(150, 104, 66), CORK_LO = new Color(124, 84, 54), CORK_HI = new Color(170, 122, 80);
    private static final Color PAPER = new Color(238, 224, 190), PAPER_LO = new Color(208, 190, 150), PAPER_TAKEN = new Color(226, 232, 200);
    private static final Color INKY = new Color(52, 34, 28), FADED = new Color(120, 96, 76), PIN = new Color(206, 64, 52), PIN_TAKEN = new Color(80, 150, 210);
    private static final Color SKY = new Color(122, 150, 170), HILL = new Color(92, 122, 84), HILL_LO = new Color(70, 98, 66), SKETCH = new Color(150, 140, 126);

    private final Wishes wishes;
    private String says = "";
    private int saysFor, sure = -1;

    WishBoard(Games games, NPC_Generic host) {
        super(games);
        wishes = games.wishes;
        wishes.refill();
        Wish[] all = wishes.board();
        chosen = 0;
        for (int i = 0; i < all.length; i++) if (all[i] != null && wishes.ready(all[i])) { chosen = i; break; }
    }

    @Override public String id() { return "board"; }
    @Override protected String[] rules() { return new String[] { "Take a wish, make it come true,", "and hand it in here." }; }

    private Wish chosenWish() { Wish[] b = wishes.board(); return chosen < b.length ? b[chosen] : null; }

    @Override public void move(int dx, int dy) {
        int n = wishes.board().length, cols = 2, c = chosen % cols, r = chosen / cols;
        c = Math.max(0, Math.min(cols - 1, c + dx));
        r = Math.max(0, Math.min((n - 1) / cols, r + dy));
        if (r * cols + c < n && r * cols + c != chosen) {
            chosen = r * cols + c;
            sure = -1;
            gp.playSE(SFX.MENU_CURSOR);
        }
    }

    @Override public void confirm() { act(chosen); }

    private void say(String s) { says = s; saysFor = 200; }

    private void act(int i) {
        Wish[] b = wishes.board();
        if (i < 0 || i >= b.length) return;
        chosen = i;
        Wish w = b[i];
        if (w == null) { say("Nothing pinned here. New wishes come later."); return; }
        if (!wishes.taken(w)) {
            if (wishes.carried().size() >= 3) { say("You carry three already. Finish one first."); gp.playSE(SFX.MENU_SELECT, 0.6f, 0.7f); return; }
            wishes.take(w);
            say("You took \"" + w.title() + "\".");
            gp.playSE(SFX.MENU_SELECT, 0.8f, 1.2f);
            sure = -1;
        } else if (wishes.ready(w)) {
            String news = wishes.handIn(w);
            gp.playSE(SFX.GOT_GEM, 0.8f, 1.1f);
            if (news != null) { say("The portrait is fuller! " + news); gp.playSE(SFX.LEVEL_UP, 0.6f, 1.2f); }
            else say("Thank you! +" + w.coins() + " coins.");
        } else if (sure == i) {
            wishes.putBack(w);
            say("You pinned it back.");
            sure = -1;
        } else {
            sure = i;
            say("Not done yet. Press again to pin it back.");
        }
    }

    @Override public void tick() { if (saysFor > 0) saysFor--; }

    // ── How it looks ─────────────────────────────────────────────────────────

    @Override public void draw(GdxRenderer g2) {
        begin(g2);
        veil(g2);
        int x = (px.w - W) / 2, y = Math.max(4, (px.h - H) / 2);
        px.window(x, y, W, H);
        px.text("Wishes of the village", x + 12, y + 8, T.gold());
        String done = wishes.doneCount() + " came true";
        px.text(done, x + 236 - px.textWidth(done), y + 8, T.dim());

        int bx = x + 10, by = y + 21, bw = 230, bh = 162;
        px.box(bx, by, bw, bh, CORK, T.edgeLo());
        for (int i = 0; i < 90; i++) px.rect(bx + 3 + i * 37 % (bw - 6), by + 3 + i * 23 % (bh - 6), 1 + i % 2, 1, i % 3 == 0 ? CORK_HI : CORK_LO);
        Wish[] board = wishes.board();
        for (int i = 0; i < board.length; i++) {
            int sx = bx + 6 + i % 2 * 112, sy = by + 6 + i / 2 * 78, at = i;
            slip(board[i], sx, sy, 106, 72, i == chosen, i);
            px.hot(sx, sy, 106, 72, () -> act(at), null);
            if (mouseMoved() && px.hover(sx, sy, 106, 72)) chosen = i;
        }
        portrait(x + 246, y + 21, 140, 162);

        Wish w = chosenWish();
        String line = saysFor > 0 ? says : w == null ? "An empty place. New wishes come with the next morning or evening." : !wishes.taken(w) ? gp.ui.nameOf(w.from()) + " wishes for this. Take it?"
                : wishes.ready(w) ? "Done! Hand it in for " + gp.ui.nameOf(w.from()) + "." : "For " + gp.ui.nameOf(w.from()) + ": " + wishes.state(w) + " so far.";
        if (isNew() && saysFor == 0 && wishes.doneCount() == 0 && wishes.carried().isEmpty()) line = rules()[0] + " " + rules()[1];
        px.textCentered(px.fit(line, W - 110), x + 4, y + H - 27, W - 100, saysFor > 0 ? T.gold() : T.text());
        String act = w == null ? "" : !wishes.taken(w) ? "Take it" : wishes.ready(w) ? "Hand in" : sure == chosen ? "Pin it back" : "Not yet";
        int at = chosen;
        if (!act.isEmpty()) px.textButton(act, x + W - 96, y + H - 31, 54, 15, T.gold(), () -> act(at));
        px.textButton("Leave", x + W - 40, y + H - 31, 32, 15, T.edge(), games::end);
        px.end();
    }

    private boolean mouseMoved() { return px.mouse() != lastMouse && (lastMouse = px.mouse()) >= 0; }
    private int lastMouse = -1;

    private void slip(Wish w, int x, int y, int sw, int sh, boolean lit, int i) {
        if (w == null) {
            px.rect(x + sw / 2 - 1, y + 2, 2, 2, CORK_LO);              // only the pin hole is left
            return;
        }
        boolean taken = wishes.taken(w), ready = wishes.ready(w);
        int tilt = (i * 5 + 2) % 3 - 1;
        px.rect(x + 2, y + 3, sw, sh, CORK_LO);                         // its shadow
        px.rect(x, y, sw, sh, lit ? T.gold() : PAPER_LO);
        px.rect(x + 1, y + 1, sw - 2, sh - 2, taken ? PAPER_TAKEN : PAPER);
        px.rect(x + sw - 6, y + sh - 6, 5, 5, PAPER_LO);                // a folded corner
        Sprite face = gp.ui.faceOf(w.from());
        px.rect(x + 4, y + 5, 22, 22, PAPER_LO);
        if (face != null) px.image(face, x + 5, y + 6, 20, 20);
        List<String> head = lines(w.title(), sw - 32, 2);
        int hy = head.size() == 1 ? y + 11 : y + 6;
        for (int k = 0; k < head.size(); k++) px.flat(head.get(k), x + 29, hy + k * 9, INKY);
        List<String> lines = lines(w.text(), sw - 10, 3);
        for (int k = 0; k < lines.size(); k++) px.flat(lines.get(k), x + 5, y + 31 + k * 9, INKY);
        String reward = w.coins() + " coins";
        px.flat(reward, x + 5, y + sh - 11, FADED);
        if (taken) {
            String st = wishes.state(w);
            px.flat(st, x + sw - 8 - px.textWidth(st), y + sh - 11, ready ? new Color(60, 140, 60) : INKY);
            if (ready) {                                                // a stamp
                px.rect(x + sw - 30, y + 4, 24, 2, new Color(200, 70, 60));
            }
        }
        int pin = x + sw / 2 + tilt;
        px.rect(pin - 2, y - 2, 5, 5, T.ink());
        px.rect(pin - 1, y - 1, 3, 3, taken ? PIN_TAKEN : PIN);
        px.rect(pin - 1, y - 1, 1, 1, Color.WHITE);
    }

    /** A text in at most this many lines; what does not fit ends in "..". */
    List<String> lines(String text, int width, int most) {
        List<String> all = px.wrap(text, width);
        if (all.size() <= most) return all;
        List<String> some = new java.util.ArrayList<>(all.subList(0, most));
        some.set(most - 1, px.fit(String.join(" ", all.subList(most - 1, all.size())), width));
        return some;
    }

    /** Everybody who ever made a wish, in grey; those whose wish came true in colour. */
    private void portrait(int x, int y, int w, int h) {
        List<String> people = wishes.people();
        px.box(x, y, w, h, T.panelLo(), T.edgeLo());
        px.textCentered("The village portrait", x, y + 4, w, T.gold());
        int fx = x + 8, fy = y + 19, fw = w - 16, fh = 94;
        ui.MemoryPainting.frame(px, fx, fy, fw, fh);
        px.rect(fx, fy, fw, fh, SKY);
        for (int i = 0; i < fw; i++) {                                  // two hills behind them
            int a = (int) (Math.sin(i * 0.05) * 6 + 30), b = (int) (Math.sin(i * 0.08 + 2) * 5 + 44);
            px.rect(fx + i, fy + a, 1, fh - a, HILL_LO);
            px.rect(fx + i, fy + b, 1, fh - b, HILL);
        }
        int cols = 6, cell = fw / cols, n = people.size();
        for (int i = 0; i < n; i++) {
            String who = people.get(i);
            int row = i / cols, cx = fx + i % cols * cell + (row % 2) * cell / 2 - (row % 2 == 1 && i % cols == cols - 1 ? cell : 0), cy = fy + 8 + row * 28;
            Sprite face = gp.ui.faceOf(who);
            if (face == null) continue;
            if (wishes.painted(who)) {
                px.image(face, cx, cy, cell, cell);
            } else {
                drawGrey(face, cx, cy, cell);
            }
        }
        int done = wishes.paintedCount();
        px.textCentered(done + " of " + n + " painted", x, fy + fh + 9, w, T.text());
        Wishes.Reward next = null;
        for (Wishes.Reward r : wishes.rewards()) if (r.at() > done) { next = r; break; }
        String s = next == null ? "Everybody is in it!" : "At " + next.at() + ": " + next.coins() + " coins" + (next.skillPoints() > 0 ? ", skill point" : next.item() != null ? " and more" : "");
        px.textCentered(px.fit(s, w - 6), x, fy + fh + 21, w, T.dim());
        px.bar(x + 10, fy + fh + 33, w - 20, 6, done / (float) Math.max(1, n), done / (float) Math.max(1, n), 0, T.gold());
    }

    private GdxRenderer drawing;
    @Override protected void begin(GdxRenderer g2) { drawing = g2; super.begin(g2); }

    /** Only a sketch: their shape, pale. */
    private void drawGrey(Sprite face, int x, int y, int size) {
        drawing.drawImageTinted(face, x * px.p, y * px.p, size * px.p, size * px.p, SKETCH, 0.5f);
    }
}
