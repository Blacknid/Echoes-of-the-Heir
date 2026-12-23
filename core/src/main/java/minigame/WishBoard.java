package minigame;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import audio.SFX;
import entity.Entity;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import minigame.Wishes.Wish;
import util.ResourceCache;

/** The wish board from close: four slips, the chosen one large, and the portrait of the village that fills with colour. */
final class WishBoard extends MiniGame {

    /** The size of res/ui/board_close.png. */
    private static final int W = 420, H = 236;
    private static final int PW = 54, PH = 62;                          // a slip
    private static final int[][] AT = { { 30, 52 }, { 91, 48 }, { 27, 118 }, { 88, 117 } };
    private static final int BX = 154, BY = 42, BW = 120, BH = 138;     // the large one
    private static final int FX = 292, FY = 54, FW = 98, FH = 84;       // the portrait
    private static final int SLIDE = 14, STAMP = 54, PAINT = 80;        // ticks

    /** Every slip is another kind of paper: a torn page, a letter, a napkin, a note. */
    private static final Color[] PAPER = { new Color(238, 224, 190), new Color(228, 232, 224), new Color(246, 236, 222), new Color(240, 226, 154) };
    private static final Color[] EDGE = { new Color(196, 172, 128), new Color(178, 184, 180), new Color(206, 112, 104), new Color(200, 176, 100) };
    private static final Color SHADE = new Color(60, 30, 26, 150), INKY = new Color(52, 34, 28), FADED = new Color(120, 96, 76), LINE = new Color(150, 170, 200, 120);
    private static final Color PIN = new Color(206, 64, 52), RIBBON = new Color(92, 132, 208), RIBBON_HI = new Color(140, 176, 236), RIBBON_LO = new Color(62, 88, 156);
    private static final Color WAX = new Color(178, 44, 48), WAX_HI = new Color(226, 96, 84), WAX_LO = new Color(124, 26, 40), GREEN = new Color(60, 130, 60);
    private static final Color COIN = new Color(255, 206, 90), COIN_LO = new Color(196, 132, 50), HOLE = new Color(84, 43, 37);
    private static final Color SKY = new Color(122, 150, 170), HILL = new Color(92, 122, 84), HILL_LO = new Color(70, 98, 66), SKETCH = new Color(150, 140, 126);

    private final Wishes wishes;
    private final Sprite wall = ResourceCache.loadImageIfPresent("/res/ui/board_close.png");
    private final Sprite lantern = ResourceCache.loadImageIfPresent("/res/objects/wish_board_lantern.png");
    private final Map<String, Sprite> pictures = new HashMap<>();
    private String says = "";
    private int saysFor, sure = -1;

    /** When the chosen slip came forward, and from which place. */
    private int cameAt;
    /** The one handed in last: it gets its stamp before it goes. */
    private Wish stamped;
    private int stampedAt = -1000, stampedFrom;
    private String fresh;                                               // just painted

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
            cameAt = time;
            gp.playSE(SFX.MENU_CURSOR);
        }
    }

    @Override public void confirm() { act(chosen); }

    private void say(String s) { says = s; saysFor = 200; }

    private void act(int i) {
        Wish[] b = wishes.board();
        if (i < 0 || i >= b.length) return;
        if (i != chosen) cameAt = time;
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
            boolean known = wishes.painted(w.from());
            String news = wishes.handIn(w);
            stamped = w;
            stampedAt = time;
            stampedFrom = i;
            fresh = known ? null : w.from();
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

    @Override public void tick() {
        if (saysFor > 0) saysFor--;
        if (stamped != null && time - stampedAt == 12) gp.playSE(SFX.THUD, 0.5f, 0.7f);
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private GdxRenderer drawing;
    private int lastMouse = -1;

    @Override public void draw(GdxRenderer g2) {
        begin(g2);
        drawing = g2;
        veil(g2);
        float in = Math.min(1f, time / (float) SLIDE);
        int x = (px.w - W) / 2, y = (px.h - H) / 2 + 2 - Math.round((1 - in) * (1 - in) * px.h);
        if (wall != null) px.image(wall, x, y, W, H);
        boolean moved = px.mouse() != lastMouse && lastMouse >= 0;
        lastMouse = px.mouse();

        Wish[] board = wishes.board();
        for (int i = 0; i < board.length && i < AT.length; i++) {
            int sx = x + AT[i][0], sy = y + AT[i][1], at = i;
            if (board[i] == null) { px.rect(sx + PW / 2, sy + 2, 2, 2, HOLE); }
            else slip(board[i], i, sx, sy);
            px.hot(sx, sy, PW, PH, () -> act(at), null);
            if (moved && px.hover(sx, sy, PW, PH) && chosen != i) { chosen = i; cameAt = time; sure = -1; }
        }
        portrait(x + FX, y + FY);

        Wish w = chosenWish();
        boolean stamping = stamped != null && time - stampedAt < STAMP;
        if (stamping) large(stamped, stampedFrom, x, y, 1f, time - stampedAt);
        else if (w != null) large(w, chosen, x, y, Math.min(1f, (time - cameAt) / 8f), -1);
        else empty(x + BX, y + BY);
        if (stamping) flying(x, y, time - stampedAt);
        plank(x, y + 200, w);
        lamp(x + 398, y + 27);
        px.end();
    }

    /** The plank below: what one has, what there is to say, and what one can do. */
    private void plank(int x, int y, Wish w) {
        px.box(x + 34, y + 8, 46, 15, T.button(), T.edgeLo());
        coin(x + 39, y + 12);
        px.text("" + gp.player.coin, x + 49, y + 12, T.gold());
        String line = saysFor > 0 ? says : w == null ? "New wishes come later."
                : !wishes.taken(w) ? isNew() && wishes.doneCount() == 0 && wishes.carried().isEmpty() ? "Take one, make it come true, hand it in here." : ""
                : wishes.ready(w) ? "It came true!" : "";
        if (!line.isEmpty()) px.textCentered(px.fit(line, 196), x + 84, y + 12, 200, saysFor > 0 ? T.gold() : T.text());
        String act = w == null ? "" : !wishes.taken(w) ? "Take it" : wishes.ready(w) ? "Hand in" : sure == chosen ? "Pin it back" : "Not yet";
        int at = chosen;
        if (!act.isEmpty()) px.textButton(act, x + 288, y + 8, 60, 15, wishes.taken(w) && !wishes.ready(w) ? T.edge() : T.gold(), () -> act(at));
        px.textButton("Leave", x + 352, y + 8, 36, 15, T.edge(), games::end);
    }

    /** One paper with a rim that belongs to its kind, a little crooked: its columns sink towards one side. */
    private void paper(int kind, int x, int y, int w, int h, int lean) {
        int part = Math.max(1, w / (Math.abs(lean) + 1));
        for (int i = 0, step = 0; i < w; i += part, step++) {
            int pw = step == Math.abs(lean) ? w - i : Math.min(part, w - i), dy = lean < 0 ? Math.abs(lean) - step : step;
            px.rect(x + i + 2, y + dy + 3, pw, h, SHADE);
        }
        for (int i = 0, step = 0; i < w; i += part, step++) {
            int pw = step == Math.abs(lean) ? w - i : Math.min(part, w - i), dy = lean < 0 ? Math.abs(lean) - step : step;
            px.rect(x + i, y + dy, pw, h, EDGE[kind]);
            px.rect(x + i, y + dy + 1, pw, h - 2, PAPER[kind]);
            switch (kind) {
                case 0 -> {                                             // torn out of a book
                    for (int k = i; k < i + pw; k += 3) px.rect(x + k, y + dy + h - 1 - (k * 7 % 5) / 2, Math.min(3, i + pw - k), 1 + (k * 7 % 5) / 2, k * 7 % 2 == 0 ? EDGE[0] : PAPER[0]);
                }
                case 1 -> px.rect(x + i, y + dy + h * 5 / 8, pw, 1, EDGE[1]); // was folded
                case 2 -> {                                             // checked border
                    for (int k = i; k < i + pw; k++) {
                        if (k / 3 % 2 == 0) { px.rect(x + k, y + dy, 1, 3, EDGE[2]); px.rect(x + k, y + dy + h - 3, 1, 3, EDGE[2]); }
                    }
                }
                default -> { for (int k = 10; k < h - 3; k += 9) px.rect(x + i, y + dy + k, pw, 1, LINE); }
            }
        }
        int drop = lean < 0 ? Math.abs(lean) : 0, end = lean < 0 ? 0 : lean;
        px.rect(x, y + drop, 1, h, EDGE[kind]);
        px.rect(x + w - 1, y + end, 1, h, EDGE[kind]);
        px.rect(x + w - 5, y + end + h - 5, 4, 4, EDGE[kind]);           // a corner that curls
    }

    private void pin(int x, int y) {
        px.rect(x - 1, y - 1, 5, 5, T.ink());
        px.rect(x, y, 3, 3, PIN);
        px.rect(x, y, 1, 1, Color.WHITE);
    }

    private void slip(Wish w, int i, int x, int y) {
        boolean taken = wishes.taken(w), ready = wishes.ready(w), lit = i == chosen;
        int lift = lit ? 2 : (time / 9 + i * 13) % 60 < 2 ? 1 : 0;       // the wind
        y -= lift;
        if (lit) {
            px.rect(x - 2, y - 1, PW + 4, PH + 4, T.gold());
        }
        paper(i, x, y, PW, PH, i % 2 == 0 ? 1 : -1);
        picture(w, x + 9, y + 8, 36);
        String n = taken ? ready ? null : wishes.state(w) : w.count() > 1 ? "x" + w.count() : w.grams() > 0 ? FishBook.kg(w.grams()) : null;
        if (n != null) {
            int nx = taken ? x + 5 : x + PW - 5 - px.textWidth(n);
            px.rect(nx - 1, y + 37, px.textWidth(n) + 1, 9, PAPER[i]);
            px.flat(n, nx, y + 38, INKY);
        }
        coin(x + 6, y + 49);
        px.flat("" + w.coins(), x + 15, y + 49, INKY);
        if (taken) ribbon(x + PW - 11, y - 1, PH + 3);
        if (ready && time / 6 % 9 < 5) {
            int r = 1 + time / 6 % 9 % 3;
            px.rect(x + 40 - r, y + 12, r * 2 + 1, 1, Color.WHITE);
            px.rect(x + 40, y + 12 - r, 1, r * 2 + 1, Color.WHITE);
        }
        pin(x + PW / 2 - 1, y - 1);
    }

    private void ribbon(int x, int y, int h) {
        px.rect(x - 1, y, 8, h, RIBBON_LO);
        px.rect(x, y, 6, h, RIBBON);
        px.rect(x + 1, y, 1, h, RIBBON_HI);
        px.rect(x - 4, y + 9, 14, 6, RIBBON_LO);                         // the bow
        px.rect(x - 3, y + 9, 5, 5, RIBBON);
        px.rect(x + 4, y + 9, 5, 5, RIBBON);
        px.rect(x + 1, y + 10, 4, 4, RIBBON_HI);
    }

    /** The chosen slip as one holds it in the hand. It grows out of its place; stamp counts the ticks since it was handed in. */
    private void large(Wish w, int i, int x, int y, float out, int stamp) {
        float t = 1 - (1 - out) * (1 - out);
        int lx = x + Math.round(AT[i][0] + (BX - AT[i][0]) * t), ly = y + Math.round(AT[i][1] + (BY - AT[i][1]) * t);
        int lw = Math.round(PW + (BW - PW) * t), lh = Math.round(PH + (BH - PH) * t);
        if (stamp > 36) ly -= (stamp - 36) * (stamp - 36) / 2;           // and off it goes
        paper(i, lx, ly, lw, lh, 0);
        if (out < 1) return;
        boolean taken = wishes.taken(w), ready = wishes.ready(w) || stamp >= 0;

        Sprite face = gp.ui.faceOf(w.from());
        px.rect(lx + 7, ly + 9, 26, 26, FADED);
        px.rect(lx + 8, ly + 10, 24, 24, EDGE[i]);
        if (face != null) px.image(face, lx + 8, ly + 10, 24, 24);
        px.flat(px.fit(gp.ui.nameOf(w.from()), BW - 44), lx + 38, ly + 8, FADED);
        List<String> title = px.wrap(w.title(), BW - (taken || stamp >= 0 ? 58 : 44));
        for (int k = 0; k < title.size() && k < 2; k++) px.flat(title.get(k), lx + 38, ly + 18 + k * 9, INKY);

        List<String> text = px.wrap(w.text(), BW - 18);
        int ty = ly + 42;
        for (int k = 0; k < text.size(); k++) px.flat(text.get(k), lx + 9, ty + k * 10, INKY);
        int py = ty + text.size() * 10 + 1, room = ly + BH - 22 - py, size = Math.min(30, room);
        if (size > 14) picture(w, lx + (BW - size) / 2, py + (room - size) / 2, size);

        px.rect(lx + 9, ly + BH - 19, BW - 18, 1, EDGE[i]);
        coin(lx + 9, ly + BH - 14);
        px.flat(w.coins() + " coins", lx + 18, ly + BH - 14, INKY);
        String st = stamp >= 0 ? "" : taken ? ready ? "Done!" : wishes.state(w) : "";
        px.flat(st, lx + BW - 9 - px.textWidth(st), ly + BH - 14, ready ? GREEN : INKY);
        if (taken || stamp >= 0) ribbon(lx + BW - 16, ly - 2, 34);
        else pin(lx + BW / 2, ly - 1);
        if (stamp >= 6) seal(lx + BW - 27, ly + BH - 42, stamp);
    }

    /** Wax, pressed on: large as it comes down, then flat. */
    private void seal(int cx, int cy, int t) {
        int r = t < 12 ? 11 + (12 - t) * 2 : 11;
        blob(cx + 1, cy + 2, r, WAX_LO);
        blob(cx, cy, r, WAX);
        if (t < 12) return;
        px.rect(cx - 6, cy - 7, 5, 1, WAX_HI);
        px.rect(cx - 8, cy - 5, 1, 4, WAX_HI);
        String[] star = { "...#...", "...#...", ".#####.", "..###..", ".##.##.", ".#...#." };
        for (int j = 0; j < star.length; j++) for (int i = 0; i < 7; i++) if (star[j].charAt(i) == '#') px.rect(cx - 3 + i, cy - 3 + j, 1, 1, WAX_LO);
        if (t < 22) for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + 0.3, far = r + (t - 12) * 1.3;
            px.rect(cx + (int) (Math.cos(a) * far), cy + (int) (Math.sin(a) * far), 2, 2, WAX);
        }
    }

    private void blob(int cx, int cy, int r, Color c) {
        for (int j = -r; j <= r; j++) {
            int half = (int) Math.round(Math.sqrt(r * r - j * j) + (j * 5 + 40) % 3 - 1);
            if (half > 0) px.rect(cx - half, cy + j, half * 2, 1, c);
        }
    }

    /** The coins, from the paper into the purse. */
    private void flying(int x, int y, int t) {
        for (int k = 0; k < 8; k++) {
            float u = (t - 14 - k * 3) / 22f;
            if (u <= 0 || u >= 1) continue;
            float e = u * u;
            int fx = Math.round(x + BX + 14 + k * 4 + (40 - BX - 14 - k * 4) * e), fy = Math.round(y + BY + BH - 16 + (212 - BY - BH + 16) * e - (float) Math.sin(u * Math.PI) * 34);
            coin(fx, fy);
        }
    }

    private void empty(int x, int y) {
        px.rect(x + BW / 2, y + 2, 2, 2, HOLE);
        for (int k = 0; k < BW; k += 6) { px.rect(x + k, y + 1, 3, 1, HOLE); px.rect(x + k, y + BH, 3, 1, HOLE); }
        for (int k = 0; k < BH; k += 6) { px.rect(x, y + k, 1, 3, HOLE); px.rect(x + BW, y + k, 1, 3, HOLE); }
        px.textCentered("Nothing pinned here", x, y + BH / 2 - 4, BW, T.dim());
    }

    private void coin(int x, int y) {
        px.rect(x + 1, y, 5, 7, T.ink());
        px.rect(x, y + 1, 7, 5, T.ink());
        px.rect(x + 1, y + 1, 5, 5, COIN_LO);
        px.rect(x + 1, y + 1, 4, 4, COIN);
        px.rect(x + 2, y + 2, 1, 2, Color.WHITE);
    }

    private void lamp(int x, int y) {
        if (lantern == null) return;
        int s = (int) Math.round(Math.sin(time / 34.0) * 1.2), k = 2;
        drawing.setAlpha(0.10f + 0.02f * (float) Math.sin(time * 0.13));
        for (int r = 30; r > 8; r -= 7) blob(x + s + 9, y + 14, r, COIN);
        drawing.setAlpha(1f);
        drawing.drawImage(lantern, (x + s) * px.p, y * px.p, (x + s + 9 * k) * px.p, (y + 12 * k) * px.p, 9, 0, 18, 12);
    }

    // ── What is wished for ───────────────────────────────────────────────────

    private void picture(Wish w, int x, int y, int size) {
        if (w.kind().equals("win")) {
            Sprite cup = w.what().equals(Cups.ID) ? Forging.picture("minigames/cup") : null;
            if (cup != null) px.image(cup, x + (size - 24) / 2, y + (size - 28) / 2, 24, 28);
            else if (w.what().equals(Music.ID)) px.image(Forging.picture("minigames/little_flute"), x + (size - 24) / 2, y + (size - 24) / 2, 24, 24);
            else if (w.what().equals(Range.ID)) px.image(Forging.picture("minigames/target_far"), x + (size - 26) / 2, y + (size - 28) / 2, 26, 28);
            else dice(x, y, size);
            return;
        }
        Sprite s = pictures.computeIfAbsent(w.id(), id -> trimmed(find(w)));
        if (s == null) return;
        float k = Math.min(size / (float) s.getWidth(), size / (float) s.getHeight());
        int pw = Math.max(1, Math.round(s.getWidth() * k)), ph = Math.max(1, Math.round(s.getHeight() * k)), dx = x + (size - pw) / 2, dy = y + (size - ph) / 2;
        boolean open = w.what().equals("any") || w.what().equals("rare") || w.what().equals("trophy");
        if (!open) { px.image(s, dx, dy, pw, ph); return; }
        drawing.drawImageTinted(s, dx * px.p, dy * px.p, pw * px.p, ph * px.p, FADED, 1f); // only a shape: which one, you decide
        px.textCentered(w.what().equals("any") ? "?" : "", x, y + size / 2 - 3, size, T.text());
        if (!w.what().equals("any")) star(x + size / 2 - 3, y + size / 2 - 3);
    }

    private void star(int x, int y) {
        String[] star = { "...#...", "..###..", "#######", ".#####.", ".##.##.", ".#...#." };
        for (int pass = 0; pass < 2; pass++) for (int j = 0; j < star.length; j++) for (int i = 0; i < 7; i++)
            if (star[j].charAt(i) == '#') px.rect(x + i + 1 - pass, y + j + 1 - pass, 1, 1, pass == 0 ? T.ink() : COIN);
    }

    private void dice(int x, int y, int size) {
        int s = size * 5 / 9;
        for (int d = 0; d < 2; d++) {
            int dx = x + d * (size - s), dy = y + (1 - d) * (size - s) / 2 + size / 8;
            px.rect(dx, dy, s, s, T.ink());
            px.rect(dx + 1, dy + 1, s - 2, s - 2, FADED);
            px.rect(dx + 1, dy + 1, s - 3, s - 3, Color.WHITE);
            for (int[] p : d == 0 ? new int[][] { { -1, -1 }, { 0, 0 }, { 1, 1 } } : new int[][] { { -1, -1 }, { 1, -1 }, { 0, 0 }, { -1, 1 }, { 1, 1 } })
                px.rect(dx + s / 2 - 1 + p[0] * s / 4, dy + s / 2 - 1 + p[1] * s / 4, 2, 2, INKY);
        }
    }

    private Sprite find(Wish w) {
        String what = w.what();
        try {
            if (w.kind().equals("kill")) {
                Entity m = data.MonsterFactory.create(gp, what.split("\\|")[0].trim(), 0, 0);
                return m == null ? null : m.portraitSprite();
            }
            String id = what.equals("any") ? "river_perch" : what.equals("rare") ? "inkfish" : what.equals("trophy") ? "old_pike" : what;
            Entity e = data.ItemFactory.create(gp, id);
            return e == null ? null : e.down1;
        } catch (RuntimeException e) {
            System.out.println("[Wishes] no picture of " + what + ": " + e);
            return null;
        }
    }

    /** Without the empty rim, so that a small monster is not a speck on the paper. */
    private static Sprite trimmed(Sprite s) {
        if (s == null || s.isHeadless()) return s;
        int w = s.nativeWidth(), h = s.nativeHeight(), x0 = w, y0 = h, x1 = -1, y1 = -1;
        Sprite.beginPixelBatch();
        try {
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                if ((s.getRGB(x, y) >>> 24) < 128) continue;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x);
                y0 = Math.min(y0, y); y1 = Math.max(y1, y);
            }
        } finally {
            Sprite.endPixelBatch();
        }
        return x1 < 0 ? s : s.getSubimage(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    // ── The portrait ─────────────────────────────────────────────────────────

    /** Everybody who ever made a wish, as a sketch; those whose wish came true in colour. */
    private void portrait(int x, int y) {
        List<String> people = wishes.people();
        px.rect(x - 4, y - 3, FW + 14, FH + 14, SHADE);
        ui.MemoryPainting.frame(px, x, y, FW, FH);
        px.rect(x, y, FW, FH, SKY);
        for (int i = 0; i < FW; i++) {                                  // two hills behind them
            int a = (int) (Math.sin(i * 0.05) * 5 + 26), b = (int) (Math.sin(i * 0.08 + 2) * 4 + 40);
            px.rect(x + i, y + a, 1, FH - a, HILL_LO);
            px.rect(x + i, y + b, 1, FH - b, HILL);
        }
        int cols = 6, cell = FW / cols, n = people.size();
        String named = null;
        for (int i = 0; i < n; i++) {
            String who = people.get(i);
            int row = i / cols, cx = x + 1 + i % cols * cell, cy = y + 5 + row * 26 + i % 2 * 3;
            Sprite face = gp.ui.faceOf(who);
            if (face == null) continue;
            int age = who.equals(fresh) ? time - stampedAt - STAMP / 2 : PAINT;
            if (wishes.painted(who) && age >= PAINT) px.image(face, cx, cy, cell, cell);
            else {
                drawing.drawImageTinted(face, cx * px.p, cy * px.p, cell * px.p, cell * px.p, SKETCH, 0.5f);
                if (wishes.painted(who) && age > 0) strokes(face, cx, cy, cell, age);
            }
            if (px.hover(cx, cy, cell, cell)) named = gp.ui.nameOf(who);
        }
        int done = wishes.paintedCount();
        Wishes.Reward next = null;
        int by = y + FH + 14, bw = FW + 4;
        px.box(x - 4, by - 3, FW + 8, 34, T.panelLo(), T.edgeLo());
        px.bar(x, by + 21, FW, 6, done / (float) Math.max(1, n), done / (float) Math.max(1, n), 0, T.gold());
        for (Wishes.Reward r : wishes.rewards()) {
            if (next == null && r.at() > done) next = r;
            int rx = x + Math.min(FW - 3, FW * r.at() / Math.max(1, n));
            px.rect(rx - 2, by + 19, 5, 10, T.ink());
            px.rect(rx - 1, by + 20, 3, 8, r.at() <= done ? T.gold() : T.edgeLo());
            if (px.hover(rx - 4, by + 16, 9, 14)) named = "At " + r.at() + ": " + gift(r);
        }
        px.textCentered(px.fit(named != null ? named : "The village portrait", bw), x - 2, by, bw, T.gold());
        String s = done + " of " + n + (next == null ? ", done!" : ", next at " + next.at());
        px.textCentered(px.fit(s, bw), x - 2, by + 10, bw, T.text());
    }

    private static String gift(Wishes.Reward r) { return r.coins() + (r.skillPoints() > 0 ? " + skill" : r.item() != null ? " + gift" : " coins"); }

    /** Painted stroke by stroke: bands that run in from both sides, one after the other. */
    private void strokes(Sprite face, int x, int y, int size, int age) {
        int bands = size / 2, sw = face.getWidth(), sh = face.getHeight();
        for (int b = 0; b < bands; b++) {
            float t = Math.max(0f, Math.min(1f, (age - b * (PAINT - 14f) / bands) / 14f));
            int cells = Math.round(size * t);
            if (cells == 0) break;
            int from = b % 2 == 0 ? 0 : size - cells, y0 = sh * b / bands, y1 = sh * (b + 1) / bands;
            drawing.drawImage(face, (x + from) * px.p, (y + b * 2) * px.p, (x + from + cells) * px.p, (y + b * 2 + 2) * px.p, sw * from / size, y0, sw * (from + cells) / size, y1);
            if (t < 1) px.rect(b % 2 == 0 ? x + cells - 1 : x + from, y + b * 2, 2, 2, Color.WHITE);
        }
    }
}
