package minigame;

import gfx.Color;
import gfx.GdxRenderer;
import minigame.Fishing.Phase;
import ui.PixelUi;

/** The windows of {@link Fishing}: the water with net and fish, and the card that says what it was. */
final class FishingLook {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final Color[] WATER = { new Color(74, 136, 170), new Color(58, 112, 152), new Color(46, 92, 134), new Color(36, 72, 112), new Color(28, 56, 92) };
    private static final Color WEED = new Color(40, 92, 78), WEED_HI = new Color(62, 124, 92), BUBBLE = new Color(170, 214, 236), SAND = new Color(94, 88, 92);
    private static final Color NET = new Color(138, 214, 120), NET_OFF = new Color(236, 130, 84), ROPE = new Color(214, 190, 140);
    private static final Color WOOD = new Color(122, 76, 40), WOOD_HI = new Color(168, 112, 58), DARK = new Color(36, 20, 14), WHITE = new Color(255, 244, 220);

    private final Fishing f;
    private final PixelUi px;

    FishingLook(Fishing fishing) {
        f = fishing;
        px = fishing.px;
    }

    void draw(GdxRenderer g2) {
        int cx = (f.gp.player.worldX + f.gp.tileSize / 2 - f.gp.viewLeft()) / px.p, top = (f.gp.player.worldY - f.gp.viewTop()) / px.p;
        int hint = f.dirY < 0 ? top + 30 : top - 26;                    // never over the line
        switch (f.phase) {
            case AIM -> {
                int w = 40, y = f.dirY < 0 ? top + 26 : top - 6;
                px.bar(cx - w / 2, y, w, 7, f.power, f.power, 4, f.power > 0.85f ? T.gold() : NET);
                if (f.isNew()) note(cx, f.dirY < 0 ? top + 37 : hint, "Let go to throw. Aim at a shadow!");
            }
            case WAIT, THROW -> { if (f.isNew()) note(cx, hint, f.biter == null ? "Wait for a fish..." : "Not yet. Wait until the float goes under!"); }
            case BITE -> {
                int y = top - 22 + f.t / 3 % 2;
                px.box(cx - 7, y, 14, 17, T.red(), T.ink());
                px.rect(cx - 1, y + 3, 2, 7, WHITE);
                px.rect(cx - 1, y + 12, 2, 2, WHITE);
                if (f.isNew()) note(cx, f.dirY < 0 ? top + 30 : y - 18, "Now! Press!");
            }
            case REEL -> reel(g2, cx, top);
            case SHOW -> card(cx, top);
            default -> { }
        }
    }

    private void note(int cx, int y, String s) {
        int w = px.textWidth(s) + 12;
        px.box(cx - w / 2, y, w, 15, T.panel(), T.edgeLo());
        px.textCentered(s, cx - w / 2, y + 4, w, T.text());
    }

    // ── Net and fish ─────────────────────────────────────────────────────────

    private void reel(GdxRenderer g2, int cx, int top) {
        ReelRules reel = f.reel;
        boolean leaps = reel.mood == ReelRules.Mood.LEAP, slips = !leaps && !reel.inside();
        int in = 112, h = in + 14, w = 50, side = f.dirX > 0 ? -1 : 1, x = cx + (side > 0 ? 24 : -24 - w), y = Math.max(6, Math.min(px.h - h - 8, top - 44));
        if (slips && f.t % 6 < 3) x += f.t % 12 < 6 ? 1 : -1;           // the rod shakes
        px.box(x, y, w, h, T.panelLo(), slips ? T.red() : T.edge());
        px.rect(x + 3, y + 3, w - 6, h - 6, T.panel());
        int wx = x + 7, wy = y + 7, ww = 23;
        px.rect(wx - 1, wy - 1, ww + 2, in + 2, T.ink());
        water(wx, wy, ww, in);

        int nh = Math.round(reel.size / 100 * in), ny = wy + in - Math.round((reel.net + reel.size) / 100 * in);
        Color net = reel.inside() ? NET : NET_OFF;
        g2.setAlpha(reel.inside() ? 0.4f : 0.22f);
        px.rect(wx + 1, ny + 2, ww - 2, nh - 3, net);
        g2.setAlpha(0.65f);
        for (int i = 0; i < nh - 4; i++) for (int k = 0; k < ww - 2; k++) if ((i + k) % 6 == 0 || (i - k + 120) % 6 == 0) px.rect(wx + 1 + k, ny + 2 + i, 1, 1, net);
        g2.setAlpha(1f);
        px.rect(wx - 2, ny, ww + 4, 1, WOOD_HI);
        px.rect(wx - 2, ny + 1, ww + 4, 1, WOOD);
        px.rect(wx, ny + nh - 2, ww, 1, ROPE);
        px.rect(wx + 2, ny + nh - 1, ww - 4, 1, WOOD);
        if (!leaps) swims(wx + ww / 2, wy + in - Math.round(reel.fish / 100 * in), reel.mood == ReelRules.Mood.RUN);

        int gx = x + w - 14, full = Math.round(Math.max(0, Math.min(1, reel.close / 100)) * in);    // how close it is
        px.rect(gx - 1, wy - 1, 9, in + 2, T.ink());
        px.rect(gx, wy, 7, in, T.button());
        px.rect(gx, wy + in - full, 7, full, reel.close > 66 ? NET : reel.close > 24 ? T.gold() : T.red());
        g2.setAlpha(0.35f);
        px.rect(gx, wy + in - full, 2, full, WHITE);
        g2.setAlpha(1f);
        for (int i = 1; i < 8; i++) px.rect(gx, wy + i * in / 8, i % 2 == 0 ? 4 : 2, 1, T.ink());
        px.rect(gx - 2, wy + in - full - 1, 11, 2, WHITE);

        if (leaps) leapNote(cx, top, reel);
        else if (f.isNew() && f.t < 500) {
            note(cx, px.h - 44, f.rules()[0]);
            note(cx, px.h - 28, f.rules()[1]);
        }
    }

    private void leapNote(int cx, int top, ReelRules reel) {
        boolean good = reel.gaveLine;
        String s = !good ? "The line nearly broke!" : reel.since < ReelRules.WARNING + 8 ? "It leaps! Let go!" : "Good!";
        int w = px.textWidth(s) + 16, y = (f.dirY < 0 ? top + 30 : top - 24) - (reel.since < 8 ? 2 : 0);
        px.box(cx - w / 2, y, w, 17, good ? T.buttonHi() : T.button(), good ? T.gold() : T.red());
        px.textCentered(s, cx - w / 2, y + 5, w, good ? T.gold() : T.red());
    }

    private void water(int x, int y, int w, int h) {
        int time = f.time;
        for (int i = 0; i < h; i++) px.rect(x, y + i, w, 1, WATER[Math.min(4, (i * 5 + (i % 3 == 1 ? 40 : 0)) / h)]);
        for (int i = 0; i < w; i++) if ((i + time / 9) % 6 < 3) px.rect(x + i, y, 1, 1, BUBBLE);
        px.rect(x, y + h - 4, w, 4, SAND);
        for (int k = 0; k < 4; k++) {                                   // weeds sway on the ground
            int gx = x + 2 + k * 6, tall = 9 + k * 5 % 9;
            for (int i = 0; i < tall; i++) px.rect(Math.min(x + w - 1, gx + (int) Math.round(Math.sin(time * 0.04 + i * 0.5 + k) * i * 0.12)), y + h - 4 - i, 1, 1, i % 4 == 3 ? WEED_HI : WEED);
        }
        for (int k = 0; k < 4; k++) {
            int by = h - 6 - (time / (2 + k % 2) + k * 31) % (h - 8);
            px.rect(x + 4 + k * 5 + (by / 5 + k) % 2, y + by, 1 + k % 2, 1 + k % 2, BUBBLE);
        }
    }

    /** One does not see yet what it is, only how big. */
    private void swims(int mx, int y, boolean runs) {
        int half = 4 + f.fish.strength() / 2, wag = f.t / (runs ? 3 : 7) % 2;
        boolean right = Math.sin(f.t * 0.045) > 0;
        int d = right ? 1 : -1, x = mx + (int) Math.round(Math.sin(f.t * 0.07) * 3);
        for (int i = -half - 3; i <= half; i++) {
            int tall = i < -half ? 2 + (-half - i) : (int) Math.round(Math.sqrt(1 - i * i / (double) (half * half + 1)) * (3 + f.fish.strength() * 0.4));
            px.rect(x + i * d, y - tall / 2 - 1 - (i < -half ? wag : 0), 1, tall + 2, DARK);
        }
        for (int i = -half + 1; i < half; i++) px.rect(x + i * d, y, 1, 1, i % 3 == 0 ? WOOD : WOOD_HI);
        px.rect(x + (half - 2) * d, y - 1, 1, 1, WHITE);
        if (runs && f.t / 4 % 2 == 0) for (int i = 0; i < 2; i++) px.rect(x - (half + 4) * d, y - 2 + i * 4, 1, 1, WHITE);
    }

    // ── What it is ───────────────────────────────────────────────────────────

    /** Below the player, who holds the fish over their head. */
    private void card(int cx, int top) {
        FishBook.Fish fish = f.fish;
        boolean real = fish != null && !fish.junk();
        int w = 204, h = real ? 86 : fish != null ? 56 : 44, x = Math.max(4, Math.min(px.w - w - 4, cx - w / 2)), y = top + 29 + Math.max(0, 8 - f.t) * 3;
        if (y + h > px.h - 4) y = Math.max(8, top - h - 22);
        px.window(x, y, w, h);
        int at = y + 9;
        if (real) {
            ribbon(fish.rarity(), x, y - 4, w);
            at += 3;
        }
        px.textCentered(f.title, x, at, w, fish != null ? T.gold() : T.text());
        if (!f.line.isBlank()) px.textCentered(f.line, x, at + 12, w, T.text());
        if (real) weight(fish, x, at + 12, w);

        int left = f.catchesLeft(), by = y + h - 21;
        f.button("Throw again", 0, x + 8, by, 70, left > 0, () -> f.press(0));
        f.button("Enough", 1, x + w - 60, by, 52, true, () -> f.press(1));
        if (left == 0) px.textCentered("Quiet now", x + 78, by + 4, w - 138, T.dim());
        for (int i = 0; i < Math.min(8, left); i++) small(x + 84 + i % 4 * 13, by + 1 + i / 4 * 7 + (f.time / 20 + i) % 2);
    }

    private void ribbon(FishBook.Rarity rarity, int x, int y, int w) {
        Color c = Fishing.colorOf(rarity), lo = new Color(c.getRed() * 3 / 4, c.getGreen() * 3 / 4, c.getBlue() * 3 / 4);
        int tw = px.textWidth(rarity.label) + 20, tx = x + (w - tw) / 2;
        for (int s = -1; s <= 1; s += 2) {                              // its two ends, notched
            int ex = s < 0 ? tx - 7 : tx + tw - 2;
            px.rect(ex, y + 3, 9, 9, T.ink());
            px.rect(ex + 1, y + 4, 7, 7, lo);
            px.rect(s < 0 ? ex : ex + 7, y + 6, 2, 3, T.ink());
        }
        px.rect(tx - 1, y, tw + 2, 12, T.ink());
        px.rect(tx, y + 1, tw, 10, c);
        px.rect(tx, y + 10, tw, 1, lo);
        px.flat(rarity.label, tx + 10, y + 3, DARK);
    }

    /** The scale runs up to its weight; the white mark is the best one so far, behind the golden one begin the trophies. */
    private void weight(FishBook.Fish fish, int x, int y, int w) {
        float u = Math.min(1, f.t / 34f);
        u = 1 - (1 - u) * (1 - u);
        int now = Math.round(f.grams * u), bx = x + 46, bw = w - 92;
        float part = fish.size(now);
        px.textCentered(FishBook.kg(now), x, y, w, T.text());
        y += 13;
        px.bar(bx, y, bw, 7, part, part, 0, f.trophy && f.t > 30 ? T.gold() : Fishing.colorOf(fish.rarity()));
        px.rect(bx + 1 + Math.round((bw - 2) * 0.8f), y - 2, 1, 11, T.gold());
        if (f.best > 0 && !f.first) {
            int m = bx + 1 + Math.round((bw - 3) * fish.size(f.best));
            px.rect(m, y - 2, 1, 10, WHITE);
            px.rect(m - 1, y - 3, 3, 1, WHITE);
        }
        String least = FishBook.kg(fish.from());
        px.text(least, bx - 4 - px.textWidth(least), y, T.dim());
        px.text(FishBook.kg(fish.to()), bx + bw + 4, y, T.dim());
        String stamp = f.trophy ? f.record ? "Your biggest! A trophy!" : "A trophy!" : f.record ? "Your biggest!" : f.first ? "New!" : "";
        if (f.t > 36 && !stamp.isEmpty()) px.textCentered(stamp, x, y + 12 - Math.max(0, 42 - f.t), w, T.gold());
    }

    private void small(int x, int y) {
        px.rect(x + 1, y + 1, 5, 3, T.dim());
        px.rect(x, y + 2, 1, 1, T.dim());
        px.rect(x + 6, y + 2, 1, 1, T.dim());
        px.rect(x + 7, y + 1, 1, 3, T.dim());
        px.rect(x + 2, y + 2, 1, 1, T.ink());
    }
}
