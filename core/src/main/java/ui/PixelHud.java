package ui;

import java.util.List;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/** Everything that stays on screen while playing. All sizes are in art pixels, see {@link PixelUi}. */
final class PixelHud {

    private static final PixelUi.Theme T = PixelUi.WOOD;

    private static final int MARGIN = 4;
    private static final int LIFE_W = 100, LIFE_H = 35;
    private static final int COINS_W = 46;
    private static final int QUEST_W = 108, QUEST_MAX_W = 140;
    private static final int SKILL_W = 70;

    static final Color LIFE     = new Color(86, 190, 92);
    static final Color MANA     = new Color(79, 155, 240);
    static final Color XP       = new Color(255, 206, 92);
    private static final Color BLINK    = new Color(120, 214, 255);
    private static final Color CHARGING = new Color(140, 112, 90);

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);

    PixelHud(GamePanel gp) { this.gp = gp; }

    private void begin(GdxRenderer g2) { px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY); }

    // ── Life, mana, experience ───────────────────────────────────────────────

    /** Gauges run from 0 to 1. shake moves only the life gauge, flash whitens it when hit. */
    void life(GdxRenderer g2, float life, float oldLife, float mana, float xp, Color lifeColor, boolean flash, int shake) {
        begin(g2);
        int x = MARGIN, y = MARGIN;
        px.box(x, y, LIFE_W, LIFE_H, T.panel(), T.edge());

        px.box(x + 4, y + 4, 22, LIFE_H - 8, T.button(), T.gold());
        px.textCentered("Lv", x + 4, y + 8, 23, T.dim());
        px.textCentered(String.valueOf(gp.player.level), x + 4, y + 18, 23, T.gold());

        int bx = x + 39, bw = LIFE_W - 44;
        px.icon("hud/heart", x + 28, y + 4);
        px.icon("hud/mana",  x + 28, y + 13);
        px.icon("hud/xp",    x + 28, y + 22);
        px.origin(shake * px.p, 0);
        px.bar(bx, y + 5, bw, 8, life, oldLife, gp.player.maxLife, flash ? Color.WHITE : lifeColor);
        px.origin(0, 0);
        px.bar(bx, y + 15, bw, 6, mana, mana, gp.player.maxMana, MANA);
        px.bar(bx, y + 24, bw, 5, xp, xp, 0, gp.player.expGlow > 0 && gp.player.expGlow / 3 % 2 == 0 ? Color.WHITE : XP);
    }

    /** Top right: coins, plus bag space and skill points while a menu is open. */
    void pockets(GdxRenderer g2, boolean all) {
        begin(g2);
        pocket(0, "hud/coin", String.valueOf(gp.player.coin), T.gold());
        if (!all) return;
        pocket(1, "hud/bag", gp.player.inventory.size() + "/" + gp.player.maxInventorySize, T.text());
        pocket(2, "hud/skill", String.valueOf(gp.player.skillPoints), T.text());
    }

    private void pocket(int row, String icon, String value, Color c) {
        int w = Math.max(COINS_W, px.textWidth(value) + 24);
        int x = px.w - MARGIN - w, y = MARGIN + row * 19;
        px.box(x, y, w, 17, T.panel(), T.edge());
        px.icon(icon, x + 4, y + 4);
        px.text(value, x + w - 5 - px.textWidth(value), y + 5, c);
    }

    // ── A new level ──────────────────────────────────────────────────────────

    /** The level and what it brought, rising over somebody's head. */
    void levelUp(GdxRenderer g2, int centerX, int headY, int level, String gains, int age, int left) {
        begin(g2);
        if (left < 24 && left / 3 % 2 == 0) return;
        px.origin(centerX, headY);
        int y = -18 - Math.min(12, age / 2) - (gains.split("  ").length - 1) / 2 * 10;
        outlined("Level " + level, y, age < 12 && age / 3 % 2 == 0 ? Color.WHITE : T.gold());
        String[] each = gains.split("  ");
        if (age > 14) for (int i = 0; i < each.length; i += 2) // two in a line; the lines grow downwards, the first level has one
            outlined(i + 1 < each.length ? each[i] + "  " + each[i + 1] : each[i], y + 11 + i / 2 * 10, T.text());
        px.origin(0, 0);
    }

    private void outlined(String s, int y, Color c) {
        int x = -px.textWidth(s) / 2;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) if (dx != 0 || dy != 0) px.text(s, x + dx, y + dy, T.ink());
        px.text(s, x, y, c);
    }

    /** Beside Blink: there is something to learn, and the key for it. key null = no keys here. */
    void skillPoints(GdxRenderer g2, String key, int points, boolean besideBlink, boolean fresh) {
        begin(g2);
        String says = points + (points == 1 ? " skill point" : " skill points");
        int x = MARGIN + (besideBlink ? SKILL_W + 2 : 0), y = MARGIN + LIFE_H + 2, cap = key == null ? 9 : KeyHints.width(px, key);
        px.box(x, y, cap + px.textWidth(says) + 13, 19, T.panel(), fresh ? T.gold() : T.edge());
        if (key == null) px.icon("hud/skill", x + 4, y + 5);
        else KeyHints.cap(px, key, x + 4, y + 3, fresh);
        px.text(says, x + cap + 8, y + 6, fresh ? T.gold() : T.text());
    }

    // ── Skills ───────────────────────────────────────────────────────────────

    /** Blink sits under the life panel; the other skills stack up from the bottom left corner. */
    void blink(GdxRenderer g2, float ready) {
        begin(g2);
        skill("Blink", MARGIN, MARGIN + LIFE_H + 2, ready, BLINK);
    }

    void skill(GdxRenderer g2, int rowFromBottom, String name, float ready, Color c) {
        begin(g2);
        skill(name, MARGIN, px.h - MARGIN - 19 - rowFromBottom * 21, ready, c);
    }

    private void skill(String name, int x, int y, float ready, Color c) {
        boolean full = ready >= 1f;
        px.box(x, y, SKILL_W, 19, T.panel(), full ? T.gold() : T.edge());
        px.text(name, x + 5, y + 3, full ? T.text() : T.dim());
        px.bar(x + 4, y + 12, SKILL_W - 8, 4, ready, ready, 0, full ? c : CHARGING);
    }

    // ── A boss ───────────────────────────────────────────────────────────────

    private static final int BOSS_W = 190;

    void boss(GdxRenderer g2, String name, String says, float life, float trail, Color c, float... marks) {
        begin(g2);
        int w = Math.min(BOSS_W, px.w - 2 * (LIFE_W + MARGIN) - 24), x = (px.w - w) / 2, y = MARGIN + 6;
        px.box(x, y, w, 18, T.panel(), T.edge());
        px.bar(x + 5, y + 8, w - 10, 6, life, trail, 0, c);
        for (float m : marks) if (m > 0f) px.rect(x + 6 + Math.round((w - 12) * m), y + 8, 1, 6, T.gold());
        int tag = px.textWidth(name) + 12, tx = (px.w - tag) / 2;
        px.box(tx, y - 7, tag, 14, T.button(), T.edge());
        px.text(name, tx + 6, y - 4, T.gold());
        if (says != null) px.textCentered(says, x, y + 21, w, c);
    }

    // ── Quest tracker ────────────────────────────────────────────────────────

    void quest(GdxRenderer g2, String name, String detail) {
        begin(g2);
        int w = Math.max(QUEST_W, Math.min(QUEST_MAX_W, px.textWidth(name) + 23)), inner = w - 12;
        List<String> lines = detail == null || detail.isBlank() ? List.of() : px.wrap(detail, inner);
        int shown = Math.min(3, lines.size());
        int h = 15 + (shown == 0 ? 0 : shown * 10 + 2);
        int x = px.w - MARGIN - w, y = MARGIN + 19;
        px.box(x, y, w, h, T.panel(), T.edge());
        px.icon("hud/quest", x + 4, y + 3);
        px.text(px.fit(name, inner - 11), x + 16, y + 4, T.gold());
        for (int i = 0; i < shown; i++) {
            String line = i == shown - 1 && lines.size() > shown ? px.fit(lines.get(i) + " " + lines.get(i + 1), inner) : lines.get(i);
            px.text(line, x + 6, y + 15 + i * 10, T.text());
        }
    }

    // ── News on the left ("New quest", "Picked up ...") ──────────────────────

    /** hidden runs from 0 (in place) to 1 (fully off the left edge). Returns the height used. */
    int message(GdxRenderer g2, String text, Color c, Sprite icon, int top, float hidden) {
        begin(g2);
        int h = icon != null ? 22 : 17;
        int textX = icon != null ? 24 : 7;
        int w = textX + px.textWidth(text) + 6;
        int x = MARGIN - Math.round(hidden * (w + MARGIN)), y = MARGIN + LIFE_H + 25 + top; // below Blink, above the map title
        px.box(x, y, w, h, T.panel(), T.edge());
        if (icon != null) px.image(icon, x + 5, y + 3, 16, 16);
        px.text(text, x + textX, y + (h - 7) / 2, c);
        return h + 2;
    }

    // ── Button hint over something you can use ───────────────────────────────

    /** Centered on a screen position, so it follows its owner smoothly instead of jumping by art pixels. */
    void prompt(GdxRenderer g2, String text, int centerX, int centerY) {
        begin(g2);
        int w = px.textWidth(text) + 12, h = 15;
        px.origin(centerX - w * px.p / 2, centerY - h * px.p / 2);
        px.box(0, 0, w, h, T.button(), T.edge());
        px.textCentered(text, 1, 4, w, T.text());
    }
}
