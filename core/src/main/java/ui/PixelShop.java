package ui;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import main.input.InputBindings;

/**
 * The shop: who sells, with what they say and your purse; the goods; and what the chosen one is, compared with what you use.
 * The rules of buying and selling stay in {@link UI}; this only draws them and tells where the mouse is.
 */
final class PixelShop {

    static final int COLS = 5;
    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final int CELL = 33, ROW = 42, SLOT = 29;
    private static final Color VEIL = new Color(15, 10, 8), GOOD = new Color(140, 220, 120), BAD = new Color(240, 130, 110);
    private static final Color COIN = new Color(255, 206, 90), COIN_LO = new Color(196, 140, 52);

    /** One thing in the grid. */
    record Ware(String itemId, Entity item, int price, int stock, boolean can, Map<String, Integer> needs, boolean again) { }

    private final GamePanel gp;
    private final UI ui;
    private final PixelUi px = new PixelUi(T);
    private final Map<String, Entity> items = new HashMap<>();
    private int firstRow, open;

    PixelShop(GamePanel gp, UI ui) {
        this.gp = gp;
        this.ui = ui;
    }

    Entity item(String id) { return id == null ? null : items.computeIfAbsent(id, k -> data.ItemFactory.create(gp, k)); }

    void opened() { firstRow = 0; open = 0; }

    // ── Drawing ──────────────────────────────────────────────────────────────

    void draw(GdxRenderer g2, List<Ware> wares, int chosen, String status, int statusTicks) {
        open++;
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        g2.setAlpha(Math.min(0.5f, open * 0.04f));
        g2.setColor(VEIL);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        g2.setAlpha(1f);
        int w = Math.min(396, px.w - 10), h = Math.min(216, px.h - 12), x = (px.w - w) / 2, y = (px.h - h) / 2 + Math.max(0, 6 - open) * 2;
        px.window(x, y, w, h);
        keeper(x + 8, y + 8, 92, h - 16, status, statusTicks);
        int gx = x + 106, gw = COLS * CELL;
        goods(g2, wares, chosen, gx, y + 8, gw, h - 16);
        details(wares, chosen, gx + gw + 6, y + 8, x + w - 8 - (gx + gw + 6), h - 16);
        px.end();
    }

    private void keeper(int x, int y, int w, int h, String status, int statusTicks) {
        Entity npc = ui.shopNpc;
        px.box(x, y, w, h, T.panelLo(), T.edgeLo());
        int fs = 56, fx = x + (w - fs) / 2, fy = y + 6;
        MemoryPainting.frame(px, fx + 4, fy + 4, fs - 8, fs - 8);
        px.rect(fx + 4, fy + 4, fs - 8, fs - 8, T.button());
        Sprite face = npc == null ? null : ui.portraitOf(npc);
        if (face != null) px.image(face, fx + 4, fy + 4 - (open / 30 % 2), fs - 8, fs - 8);
        px.textCentered(px.fit(npc == null ? "Shop" : npc.name, w - 4), x, fy + fs + 3, w, T.gold());
        String says = statusTicks > 0 && !status.isEmpty() ? status : ui.shopSellTab ? "Show me what you have." : greeting();
        List<String> lines = px.wrap(says, w - 12);
        int by = fy + fs + 15, bh = Math.min(5, lines.size()) * 10 + 8;
        px.box(x + 3, by, w - 6, bh, T.button(), statusTicks > 0 ? T.gold() : T.edgeLo());
        for (int i = 0; i < Math.min(5, lines.size()); i++) px.text(lines.get(i), x + 7, by + 5 + i * 10, statusTicks > 0 ? T.gold() : T.text());
        int py = y + h - 16;
        px.rect(x + 4, py - 3, w - 8, 1, T.edgeLo());
        coin(x + 8, py + 1);
        px.text(gp.player.coin + " coins", x + 19, py + 1, T.gold());
    }

    private String greeting() {
        String g = ui.shopGreetingLine();
        return g == null || g.isBlank() ? "Take a look." : g;
    }

    private void goods(GdxRenderer g2, List<Ware> wares, int chosen, int x, int y, int w, int h) {
        tab("Buy", !ui.shopSellTab, x, y, w / 2 - 2);
        tab("Sell", ui.shopSellTab, x + w / 2 + 2, y, w / 2 - 2);
        int top = y + 20, rows = Math.max(1, (h - 32) / ROW), all = (wares.size() + COLS - 1) / COLS;
        if (chosen >= 0) {
            int r = chosen / COLS;
            if (r < firstRow) firstRow = r;
            if (r >= firstRow + rows) firstRow = r - rows + 1;
        }
        firstRow = Math.max(0, Math.min(firstRow, Math.max(0, all - rows)));
        px.hot(x, top, w, rows * ROW, null, d -> { firstRow = Math.max(0, Math.min(Math.max(0, all - rows), firstRow + d)); });
        if (wares.isEmpty()) {
            px.textCentered(ui.shopSellTab ? "Nothing they would buy." : "Sold out.", x, top + 30, w, T.dim());
        }
        for (int i = firstRow * COLS; i < wares.size() && i < (firstRow + rows) * COLS; i++) {
            Ware ware = wares.get(i);
            int cx = x + i % COLS * CELL + 2, cy = top + (i / COLS - firstRow) * ROW;
            cell(g2, ware, cx, cy, i == chosen && ui.selectionVisible);
        }
        if (firstRow > 0) px.arrowDown(x + w / 2 - 3, top - 2, T.gold());
        if (firstRow + rows < all) px.arrowDown(x + w / 2 - 3, top + rows * ROW - 2, T.gold());
        String keys = gp.keyHints.touch() ? "" : "[" + gp.keyHints.key(InputBindings.MENU_CONFIRM) + "] " + (ui.shopSellTab ? "Sell" : "Buy") + "  [Up] Tabs";
        px.textCentered(px.fit(keys, w), x, y + h - 9, w, T.dim());
    }

    private int tabX0, tabX1, tabY, tabW;

    private void tab(String label, boolean on, int x, int y, int w) {
        boolean lit = ui.shopOnTabs && on;
        px.box(x, y, w, 15, on ? T.buttonHi() : T.button(), lit ? T.gold() : on ? T.edge() : T.edgeLo());
        px.textCentered(label, x, y + 4, w, on ? T.gold() : T.dim());
        if (label.equals("Buy")) tabX0 = x; else tabX1 = x;
        tabY = y;
        tabW = w;
    }

    private void cell(GdxRenderer g2, Ware ware, int x, int y, boolean lit) {
        boolean sold = !ui.shopSellTab && ware.stock == 0 && !ware.again;
        int hop = lit ? open / 16 % 2 : 0;
        px.box(x, y, SLOT, SLOT, lit ? T.slotHi() : T.slot(), lit ? T.gold() : T.edgeLo());
        Entity item = ware.item;
        if (item != null && item.down1 != null) {
            if (!ware.can || sold) g2.setAlpha(0.45f);
            px.image(item.down1, x + 2, y + 2 - hop, SLOT - 4, SLOT - 4);
            g2.setAlpha(1f);
            px.fine(item, x + 3, y + 3);
        }
        if (ware.again) badge("again", x + SLOT - 1, y + SLOT - 9);
        if (ware.stock > 1) badge("x" + ware.stock, x + SLOT - 1, y + SLOT - 8);
        if (ui.shopSellTab && item != null && item.stackable && item.amount > 1) badge("x" + item.amount, x + SLOT - 1, y + SLOT - 8);
        if (!ui.shopSellTab && isWorn(ware.itemId)) badge("on", x + SLOT - 1, y + 1);
        if (sold) {
            px.rect(x + 2, y + SLOT / 2 - 4, SLOT - 4, 9, T.ink());
            px.textCentered(ware.needs.isEmpty() ? "Sold" : "Made", x, y + SLOT / 2 - 3, SLOT, T.dim());
        }
        String price = "" + ware.price;
        int pw = px.textWidth(price) + 9, pxl = x + (SLOT - pw) / 2;
        coin(pxl, y + SLOT + 2);
        px.text(price, pxl + 9, y + SLOT + 2, ui.shopSellTab ? T.gold() : ware.can ? T.text() : BAD);
        px.hot(x, y, SLOT, SLOT + 10, null, null);
    }

    private void badge(String s, int right, int y) {
        int w = px.textWidth(s) + 3;
        px.rect(right - w, y, w, 8, T.ink());
        px.flat(s, right - w + 2, y, T.text());
    }

    private boolean isWorn(String id) {
        return gp.player.currentWeapon != null && id.equals(data.ItemFactory.base(gp.player.currentWeapon.itemId)) || gp.player.currentShield != null && id.equals(data.ItemFactory.base(gp.player.currentShield.itemId));
    }

    private void details(List<Ware> wares, int chosen, int x, int y, int w, int h) {
        px.box(x, y, w, h, T.panelLo(), T.edgeLo());
        Ware ware = chosen >= 0 && chosen < wares.size() && ui.selectionVisible ? wares.get(chosen) : null;
        if (ware == null || ware.item == null) {
            List<String> lines = px.wrap(ui.shopSellTab ? "Choose something from your bag to sell." : "Choose something to see more.", w - 12);
            for (int i = 0; i < lines.size(); i++) px.textCentered(lines.get(i), x, y + h / 2 - 10 + i * 10, w, T.dim());
            return;
        }
        Entity item = ware.item;
        px.box(x + (w - 40) / 2, y + 6, 40, 40, T.slot(), T.edge());
        if (item.down1 != null) px.image(item.down1, x + (w - 32) / 2, y + 10, 32, 32);
        px.fine(item, x + (w - 40) / 2 + 4, y + 10);
        int at = y + 50;
        for (String line : px.wrap(item.name, w - 8)) { px.textCentered(line, x, at, w, T.gold()); at += 10; }
        at += 2;
        at = stats(item, x + 6, at, w - 12);
        int had = gp.player.countOf(ware.itemId);
        if (had > 0 && !ui.shopSellTab) { px.text("In your bag: " + had, x + 6, at, T.dim()); at += 10; }
        for (String line : px.wrap(item.description == null ? "" : item.description.replace('\n', ' '), w - 12)) {
            if (at > y + h - 36 - ware.needs.size() * 11) break;
            px.text(line, x + 6, at, T.text());
            at += 9;
        }
        at = Math.max(at + 2, y + h - 26 - ware.needs.size() * 11);
        for (var n : ware.needs.entrySet()) {
            Entity part = item(n.getKey());
            int have = gp.player.countOf(n.getKey());
            if (part != null && part.down1 != null) px.image(part.down1, x + 5, at - 2, 10, 10);
            px.text(px.fit(have + "/" + n.getValue() + " " + (part == null ? n.getKey() : part.name), w - 20), x + 17, at, have >= n.getValue() ? GOOD : BAD);
            at += 11;
        }
        int by = y + h - 20;
        String act = ui.shopSellTab ? "Sell for " + ware.price : ware.again ? "Hammer for " + ware.price : ware.stock == 0 ? (ware.needs.isEmpty() ? "Sold out" : "Already made") : (ware.needs.isEmpty() ? "Buy for " : "Forge for ") + ware.price;
        boolean can = ui.shopSellTab || ware.can;
        px.box(x + 4, by, w - 8, 15, can ? T.buttonHi() : T.button(), can ? T.gold() : T.edgeLo());
        px.textCentered(px.fit(act, w - 14), x + 4, by + 4, w - 8, can ? T.gold() : T.dim());
        actX = x + 4;
        actY = by;
        actW = w - 8;
    }

    private int actX, actY = -100, actW;

    /** What it does, beside what you carry now. */
    private int stats(Entity item, int x, int at, int w) {
        if (item.type == Entity.TYPE_SWORD) return compare("Attack", item.attackValue, gp.player.currentWeapon == null ? 0 : gp.player.currentWeapon.attackValue, x, at, w);
        if (item.type == Entity.TYPE_SHIELD) return compare("Defense", item.defenseValue, gp.player.currentShield == null ? 0 : gp.player.currentShield.defenseValue, x, at, w);
        return at;
    }

    private int compare(String what, int value, int now, int x, int at, int w) {
        px.text(what + " " + value, x, at, T.text());
        int d = value - now;
        String diff = d == 0 ? "same" : (d > 0 ? "+" : "") + d;
        px.text(diff, x + w - px.textWidth(diff), at, d > 0 ? GOOD : d < 0 ? BAD : T.dim());
        return at + 11;
    }

    private void coin(int x, int y) {
        px.rect(x, y + 1, 7, 5, T.ink());
        px.rect(x + 1, y, 5, 7, T.ink());
        px.rect(x + 1, y + 1, 5, 5, COIN);
        px.rect(x + 2, y + 2, 1, 3, Color.WHITE);
        px.rect(x + 4, y + 2, 1, 3, COIN_LO);
    }

    // ── The mouse ────────────────────────────────────────────────────────────

    /** The ware under the mouse, or -1. */
    int itemAt(int screenX, int screenY, int count) {
        int mx = screenX / px.p, my = screenY / px.p;
        int w = Math.min(396, px.w - 10), h = Math.min(216, px.h - 12), x = (px.w - w) / 2 + 106, y = (px.h - h) / 2 + 28;
        int rows = Math.max(1, (h - 48) / ROW);
        if (mx < x || my < y) return -1;
        int c = (mx - x - 2) / CELL, r = (my - y) / ROW;
        if (c >= COLS || r >= rows || (mx - x - 2) % CELL >= SLOT) return -1;
        int i = (firstRow + r) * COLS + c;
        return i < count ? i : -1;
    }

    /** 0 the buy tab, 1 the sell tab, -1 neither. */
    int tabAt(int screenX, int screenY) {
        int mx = screenX / px.p, my = screenY / px.p;
        if (my < tabY || my >= tabY + 15) return -1;
        if (mx >= tabX0 && mx < tabX0 + tabW) return 0;
        if (mx >= tabX1 && mx < tabX1 + tabW) return 1;
        return -1;
    }

    boolean buttonAt(int screenX, int screenY) {
        int mx = screenX / px.p, my = screenY / px.p;
        return mx >= actX && mx < actX + actW && my >= actY && my < actY + 15;
    }

    void wheel(int screenX, int screenY, int dir) { px.wheel(screenX, screenY, dir); }
}
