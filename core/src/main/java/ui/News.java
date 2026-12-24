package ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/**
 * What the game tells while one plays. Small things rise over the hero and fly to the coins or the bag; something new or
 * important gets a card at the bottom; the rest is one line at the top, one after the other; and what does not work is said
 * in red over the hero. Never more than one card and one line at a time.
 */
public final class News {

    public enum Kind {
        GEAR(PixelUi.WOOD.edge()), QUEST(PixelUi.WOOD.gold()), MEMORY(new Color(120, 184, 255)), THING(new Color(150, 190, 110));
        final Color edge;
        Kind(Color edge) { this.edge = edge; }
    }

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final Color BETTER = new Color(140, 214, 96), WORSE = T.red(), NO = new Color(255, 132, 104);
    private static final String KNOWN = "known:";                  // in GamePanel.shopStock, so that it is saved
    private static final int STAYS = 60, FLIES = 20, ROWS = 4, ROW = 13;
    private static final int CARD_W = 164, CARD_H = 34, CARD_STAYS = 150, CARD_HURRIES = 75;

    /** Something small over the hero. */
    private static final class Bit {
        String key, says;
        Sprite icon;
        int amount, age, fly = -1;                                 // fly: ticks on its way
        int fromX, fromY;                                          // where that began, in screen pixels
        float row;                                                 // its place above the hero
        boolean coins, stays;                                      // stays: it does not go into the bag
        Color c;
        boolean isMoney() { return key.equals("coins") || key.equals("nugget"); }
    }

    private record Card(Kind kind, Sprite icon, String name, String line, boolean fresh, String gain, Color gainC) { }

    /** A line at the top. */
    private static final class Line {
        String text;
        Color c;
        Sprite icon;
        int times = 1, lasts, age;
        boolean weak, done;                                        // weak: only if there is nothing better to tell
        final List<Sprite> pictures = new ArrayList<>();
        final List<String> words = new ArrayList<>();
    }

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private final List<Bit> bits = new ArrayList<>();
    private final Deque<Card> cards = new ArrayDeque<>();
    private final Deque<Line> lines = new ArrayDeque<>();
    private Card card;
    private int cardAge;
    private String no;
    private int noAge, noShake;
    private int bossSeen = 1000, bossTall;
    private int bag, bagJumps, coinJumps, shown = -1;
    private boolean counts;                                        // the counter runs up to what arrived
    private Line rewarded;

    News(GamePanel gp) { this.gp = gp; }

    public void clear() {
        bits.clear();
        cards.clear();
        lines.clear();
        card = null;
        no = null;
        rewarded = null;
        bag = 0;
        shown = -1;
        counts = false;
    }

    // ── What there is to tell ────────────────────────────────────────────────

    /** The hero has this now. Call it when it is in the bag. */
    public void got(Entity item, int amount) {
        if (item == null) return;
        String id = item.itemId != null ? item.itemId : item.name;
        if (id == null) return;
        boolean gear = item.type == Entity.TYPE_SWORD || item.type == Entity.TYPE_SHIELD || item.type == Entity.TYPE_BOOK;
        boolean fresh = !knows(item, id, amount);
        gp.shopStock.put(KNOWN + id, 1);
        Sprite icon = picture(item);
        if (!fresh && !gear && !(item instanceof object.OBJ_Key)) {
            small(id, icon, amount, null, T.text());
            return;
        }
        String gain = null;
        Color c = BETTER;
        Entity now = item.type == Entity.TYPE_SHIELD ? gp.player.currentShield : gp.player.currentWeapon;
        int worth = item.type == Entity.TYPE_SHIELD ? item.defenseValue : item.attackValue;
        if (gear && worth > 0) {
            int more = worth - (now == null || now == item ? 0 : item.type == Entity.TYPE_SHIELD ? now.defenseValue : now.attackValue);
            gain = (item.type == Entity.TYPE_SHIELD ? "Defense " : "Attack ") + worth + (now == null || now == item || more == 0 ? "" : more > 0 ? " (+" + more + ")" : " (" + more + ")");
            c = now == null || now == item || more == 0 ? T.text() : more > 0 ? BETTER : WORSE;
        }
        boolean quest = "quest".equals(data.ItemFactory.kindOf(item.itemId)) || item instanceof object.OBJ_Key;
        String name = item.name + (amount > 1 ? " x" + amount : "");
        show(new Card(gear ? Kind.GEAR : quest ? Kind.QUEST : Kind.THING, icon, name, firstLine(item.description), fresh, gain, c));
    }

    private boolean knows(Entity item, String id, int amount) {
        if (gp.shopStock.containsKey(KNOWN + id)) return true;
        for (Entity e : gp.player.inventory) if (e != null && id.equals(e.itemId != null ? e.itemId : e.name) && (e != item || e.amount > amount) && (e == item || !e.stackable || e.amount > amount)) return true;
        return false;
    }

    /** The coins are in the purse already. */
    public void coins(int n) {
        if (n <= 0) return;
        if (shown < 0) shown = gp.player.coin - n;
        small("coins", PixelUi.iconSprite("hud/coin"), n, null, T.gold()).coins = true;
    }

    /** A real nugget: so many coins with a picture of its own. */
    public void nugget(Sprite picture, int worth) {
        if (shown < 0) shown = gp.player.coin - worth;
        small("nugget", picture, worth, null, T.gold()).coins = true;
    }

    /** Words over the hero that belong to nothing in the bag, such as "+3" beside a heart. */
    public void over(String icon, String says, Color c) { small(says, PixelUi.iconSprite(icon), 1, says, c).stays = true; }

    public void card(Kind kind, Sprite icon, String name, String line) { show(new Card(kind, icon, name, line == null ? "" : line, false, null, T.text())); }

    public void memory(String name) { card(Kind.MEMORY, null, name, "A memory. It is in your journal."); }

    /** That does not work, and why. */
    public void no(String why) {
        if (!why.equals(no)) noAge = 0;
        no = why;
        noAge = Math.min(noAge, 8);
        noShake = 12;
    }

    public void say(String text, Color c, Sprite icon, int lasts) { line(text, c, icon, lasts, false); }

    /** Not worth waiting for: it is left out while there is something else to tell. */
    public void aside(String text) { line(text, T.text(), null, 80, true); }

    /** A quest is over. What it brings follows with {@link #reward}. */
    public void questDone(String name) {
        rewarded = line("Quest complete: " + name, new Color(150, 220, 110), null, 210, false);
        rewarded.done = true;
    }

    /** Something the quest that was just over brings. False if none was. */
    public boolean reward(Sprite icon, String says) {
        if (rewarded == null) return false;
        rewarded.pictures.add(icon);
        rewarded.words.add(says);
        return true;
    }

    /** ... coins; they are in the purse already. */
    public void rewardCoins(int n) {
        if (!reward(PixelUi.iconSprite("hud/coin"), "+" + n)) {
            coins(n);
            return;
        }
        if (shown < 0) shown = gp.player.coin - n;
        counts = true;
    }

    /** The bar of a boss is on the screen, this many art pixels down. */
    void bossBar(int down) {
        bossSeen = 0;
        bossTall = down;
    }

    private boolean fights() { return bossSeen < 30; }

    // ── Queues ───────────────────────────────────────────────────────────────

    private Bit small(String key, Sprite icon, int amount, String says, Color c) {
        for (Bit b : bits) if (b.key.equals(key) && b.fly < 0) {
            if (!b.stays) b.amount += amount;
            b.age = Math.min(b.age, 6);
            return b;
        }
        Bit b = new Bit();
        b.key = key;
        b.icon = icon;
        b.amount = amount;
        b.says = says;
        b.c = c;
        bits.add(b);
        int there = 0;
        for (Bit o : bits) if (o.fly < 0) there++;
        for (Bit o : bits) if (there > ROWS && o.fly < 0) {        // the oldest make room
            o.age = Math.max(o.age, STAYS);
            there--;
        }
        b.row = Math.max(0, there - 1);
        return b;
    }

    private void show(Card c) {
        if (fights()) small(c.name, c.icon, 1, c.name, c.kind.edge);
        else cards.add(c);
    }

    private Line line(String text, Color c, Sprite icon, int lasts, boolean weak) {
        for (Line l : lines) if (l.text.equals(text) && l.pictures.isEmpty()) {
            l.times++;
            l.age = Math.min(l.age, 10);
            return l;
        }
        if (weak && lines.stream().anyMatch(l -> !l.weak)) return new Line();
        if (!weak) lines.removeIf(l -> l.weak);
        else lines.clear();                                        // only the last of those
        Line l = new Line();
        l.text = text;
        l.c = c;
        l.icon = icon;
        l.lasts = Math.max(60, Math.min(300, Math.max(lasts, text.length() * 3)));
        l.weak = weak;
        lines.add(l);
        return l;
    }

    /** Sixty times a second. */
    void tick() {
        if (bossSeen < 1000) bossSeen++;
        rewarded = null;                                           // the rest of it came in the same tick
        if (gp.gameState != GamePanel.playState && gp.gameState != GamePanel.transitionState) {
            shown = -1;                                            // in a menu the purse is what it is
            for (Bit b : bits) if (b.coins) b.coins = false;
            return;
        }
        for (int i = bits.size() - 1; i >= 0; i--) {
            Bit b = bits.get(i);
            b.age++;
            if (b.fly < 0 && b.age >= STAYS) b.fly = 0;
            else if (b.fly >= 0 && ++b.fly > FLIES) {
                bits.remove(i);
                if (b.stays) continue;
                if (b.isMoney()) {
                    coinJumps = 10;
                    counts = true;
                } else bagJumps = 10;
            }
            if (b.fly >= 0 && !b.stays && !b.isMoney()) bag = 70;
        }
        if (bag > 0) bag--;
        if (bagJumps > 0) bagJumps--;
        if (coinJumps > 0) coinJumps--;
        if (noShake > 0) noShake--;
        if (no != null && ++noAge > Math.max(80, no.length() * 3)) no = null;

        if (card == null && !cards.isEmpty() && !gp.passage.isOn()) {
            card = cards.poll();
            cardAge = 0;
        }
        if (card != null && ++cardAge > (cards.size() > 2 ? CARD_HURRIES : CARD_STAYS)) card = null;

        Line l = lines.peek();
        if (l != null && ++l.age > (lines.size() > 2 ? Math.min(70, l.lasts) : l.lasts)) lines.poll();
        countUp();
    }

    private void countUp() {
        if (shown < 0) return;
        int coming = 0;
        for (Bit b : bits) if (b.coins) coming += b.amount;
        int there = gp.player.coin - coming;
        if (shown >= there || !counts) {
            shown = Math.max(0, there);
            counts = false;
        } else shown += Math.max(1, (there - shown) / 6);
        if (coming == 0 && shown >= gp.player.coin) shown = -1;
    }

    /** What the counter shows: without those that are still in the air. */
    int purse() { return shown < 0 || gp.gameState != GamePanel.playState ? gp.player.coin : shown; }
    /** How far the counter jumps, in art pixels. */
    int coinJump() { return coinJumps > 6 ? 2 : coinJumps > 0 ? 1 : 0; }

    // ── Drawing ──────────────────────────────────────────────────────────────

    void draw(GdxRenderer g2) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        drawBag();
        drawBits(g2);
        drawNo();
        drawCard(g2);
        drawLine(g2);
        px.origin(0, 0);
        g2.setAlpha(1f);
    }

    private int coinWidth() { return PixelHud.pocketWidth(px, String.valueOf(purse())); }

    private void drawBag() {
        if (bag <= 0) return;
        String s = gp.player.inventory.size() + "/" + gp.player.maxInventorySize;
        int w = px.textWidth(s) + 22, x = px.w - PixelHud.MARGIN - coinWidth() - 2 - w;
        int y = PixelHud.MARGIN - (bagJumps > 6 ? 2 : bagJumps > 0 ? 1 : 0) - Math.max(0, 8 - bag) * 3;
        px.box(x, y, w, 17, T.panel(), bagJumps > 0 ? T.gold() : T.edge());
        px.icon("hud/bag", x + 4, y + 4);
        px.text(s, x + w - 5 - px.textWidth(s), y + 5, T.text());
    }

    private int heroX() { return Math.round(gp.dlgX(gp.player.getCenterX() - gp.getCamWorldX() + gp.player.screenX)); }
    private int heroY() { return Math.round(gp.dlgY(gp.player.worldY - gp.getCamWorldY() + gp.player.screenY)); }

    private void drawBits(GdxRenderer g2) {
        int p = px.p, row = 0;
        boolean aside = gp.player.levelUpBannerTimer > 0 || gp.thoughts != null && gp.thoughts.isActive();   // there is something over the head already
        int x = heroX(), y = heroY() - (aside ? 46 : no != null ? 24 : 4) * p;
        for (int i = bits.size() - 1; i >= 0; i--) {
            Bit b = bits.get(i);
            String says = b.says != null ? b.says : b.isMoney() ? "+" + b.amount : b.amount > 1 ? "x" + b.amount : "";
            int w = 14 + (says.isEmpty() ? 0 : px.textWidth(says) + 2);
            if (b.fly < 0) {
                b.row += (row++ - b.row) * 0.25f;
                int rise = b.age < 4 ? -6 : b.age < 8 ? 2 : 0;        // it jumps out and settles
                b.fromX = Math.max(4 * p, Math.min(gp.screenWidth - (w + 4) * p, x - w * p / 2)) / p * p;
                b.fromY = Math.max(4, Math.min(px.h - 20, y / p - ROW - rise - Math.round(b.row * ROW))) * p;
                icon(b.icon, b.fromX, b.fromY, 12);
                words(says, b.fromX + 14 * p, b.fromY + 3 * p, b.age < 5 ? Color.WHITE : b.c);
                continue;
            }
            float t = Math.min(1f, b.fly / (float) FLIES);
            if (b.stays) {
                if (b.fly / 3 % 2 == 0) {
                    icon(b.icon, b.fromX, b.fromY - b.fly / 3 * p, 12);
                    words(says, b.fromX + 14 * p, b.fromY + 3 * p - b.fly / 3 * p, b.c);
                }
                continue;
            }
            int coin = coinWidth(), tx = (px.w - PixelHud.MARGIN - coin + 3 - (b.isMoney() ? 0 : 32)) * p, ty = (PixelHud.MARGIN + 3) * p;
            float k = t * t;                                        // slowly off, fast in, and on a bow
            icon(b.icon, Math.round((b.fromX + (tx - b.fromX) * k) / p) * p, Math.round((b.fromY + (ty - b.fromY) * k - (float) Math.sin(t * Math.PI) * 14 * p) / p) * p, 12);
        }
        px.origin(0, 0);
    }

    /** A picture in a square of so many art pixels, as big as fits without uneven dots. */
    private void icon(Sprite s, int x, int y, int size) {
        if (s == null) return;
        int box = size * px.p, nw = Math.max(1, s.nativeWidth()), nh = Math.max(1, s.nativeHeight()), most = Math.max(nw, nh);
        int big = most <= 12 ? Math.min(px.p, box / most) : box / most;
        int w = big > 0 ? nw * big : nw * box / most, h = big > 0 ? nh * big : nh * box / most;
        px.origin(0, 0);
        px.pixels(s, x + (box - w) / 2, y + (box - h) / 2, w, h);
    }

    private void words(String s, int x, int y, Color c) {
        if (s.isEmpty()) return;
        px.origin(x, y);
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) if (dx != 0 || dy != 0) px.flat(s, dx, dy, T.ink());
        px.flat(s, 0, 0, c);
        px.origin(0, 0);
    }

    private void drawNo() {
        if (no == null) return;
        int p = px.p;
        List<String> rows = px.wrap(no, 130);
        int shake = noShake > 0 ? noShake / 2 % 2 == 0 ? p : -p : 0;
        int top = heroY() - (2 + rows.size() * 10) * p;
        if (top < (PixelHud.MARGIN + PixelHud.LIFE_H) * p) top = heroY() + gp.tileSize + 6 * p;      // no room up there
        for (int i = 0; i < rows.size(); i++) {
            int w = px.textWidth(rows.get(i));
            int x = Math.max(4 * p, Math.min(gp.screenWidth - (w + 4) * p, heroX() - w * p / 2));
            words(rows.get(i), x + shake, top + i * 10 * p, noAge < 4 ? Color.WHITE : NO);
        }
    }

    private void drawCard(GdxRenderer g2) {
        if (card == null) return;
        int lasts = cards.size() > 2 ? CARD_HURRIES : CARD_STAYS, left = lasts - cardAge;
        int down = cardAge < 8 ? (8 - cardAge) * 6 - 2 : cardAge < 11 ? -2 : left < 8 ? (8 - Math.max(0, left)) * 6 : 0;
        int gain = card.gain == null ? 0 : px.textWidth(card.gain) + 8, nameW = px.textWidth(card.name);
        int w = Math.min(px.w - 40, Math.max(CARD_W, 38 + Math.max(nameW + (card.fresh ? 34 : 8) + gain, Math.min(200, px.textWidth(card.line)) + 8)));
        int x = (px.w - w) / 2, y = px.h - CARD_H - 8 + down;
        px.box(x, y, w, CARD_H, T.panel(), card.kind.edge);
        px.box(x + 4, y + 4, 26, 26, T.button(), card.kind == Kind.GEAR ? T.edgeLo() : card.kind.edge);
        if (card.kind == Kind.MEMORY) painting(x + 6, y + 6);
        else icon(card.icon, (x + 6) * px.p, (y + 6) * px.p, 22);
        shine(x + 6, y + 6, 22, cardAge - 12);
        int textX = x + 35;
        px.text(px.fit(card.name, w - 40 - gain - (card.fresh ? 28 : 0)), textX, y + 7, T.gold());
        if (card.gain != null) px.text(card.gain, x + w - 6 - px.textWidth(card.gain), y + 7, card.gainC);
        px.text(px.fit(card.line, w - 41), textX, y + 20, T.dim());
        if (card.fresh) {                                           // a small flag on the edge
            int fw = px.textWidth("NEW") + 8, fx = x + 34, fy = y - 7;
            px.box(fx, fy, fw, 13, T.gold(), T.edgeHi());
            px.flat("NEW", fx + 4, fy + 3, T.ink());
        }
    }

    /** What a memory looks like in the bag of a painter's son: a small picture in a frame. */
    private void painting(int x, int y) {
        String[] rows = { "ssssssssssssss", "sssssssssswwss", "ssswwsssswwwws", "sswwwwsssswwss", "ssssssssssssss", "sssssssshhhsss", "hhhssshhhhhhhs", "hhhhhhhhhhhhhh", "ggggghhhhggggg", "gggggggggggggg", "gggbgggggbgggg", "gggggggggggggg" };
        px.rect(x + 2, y + 3, 18, 16, T.ink());
        px.rect(x + 3, y + 4, 16, 14, T.gold());
        px.rect(x + 3, y + 17, 16, 1, T.edgeLo());
        for (int r = 0; r < rows.length; r++) for (int c = 0; c < 14; c++) px.rect(x + 4 + c, y + 5 + r, 1, 1, switch (rows[r].charAt(c)) {
            case 's' -> SKY; case 'w' -> CLOUD; case 'h' -> HILL; case 'g' -> GRASS; default -> FLOWER; });
    }
    private static final Color SKY = new Color(104, 164, 214), CLOUD = new Color(232, 242, 248), HILL = new Color(74, 128, 122), GRASS = new Color(120, 166, 72), FLOWER = new Color(240, 128, 150);

    /** A band of light runs over it once. */
    private void shine(int x, int y, int size, int age) {
        if (age < 0 || age > 24) return;
        int at = age * 2 - 8;
        for (int r = 0; r < size; r++) {
            int from = at + (size - r) / 3, a = Math.max(0, from), b = Math.min(size, from + 4);
            if (b > a) px.rect(x + a, y + r, b - a, 1, LIGHT);
        }
    }
    private static final Color LIGHT = new Color(255, 250, 224, 96);

    private void drawLine(GdxRenderer g2) {
        Line l = lines.peek();
        if (l == null) return;
        String text = l.text + (l.times > 1 ? "  x" + l.times : "");
        List<String> rows = px.wrap(text, 210);
        int wide = 0, more = 0, icon = l.icon != null || l.done ? 13 : 0;
        for (String s : rows) wide = Math.max(wide, px.textWidth(s));
        for (int i = 0; i < l.words.size(); i++) more += 20 + px.textWidth(l.words.get(i));
        int w = Math.max(wide + icon, more) + 14, h = 7 + rows.size() * 10 + (more > 0 ? 13 : 0);
        int left = (lines.size() > 2 ? Math.min(70, l.lasts) : l.lasts) - l.age;
        int up = l.age < 6 ? (6 - l.age) * 5 : left < 6 ? (6 - Math.max(0, left)) * 5 : 0;
        boolean fits = w <= px.w - 2 * (PixelHud.MARGIN + PixelHud.LIFE_W + 3);   // between the life and the coins
        int x = (px.w - w) / 2, y = (fights() ? bossTall : gp.games.range.isOn() ? 44 : fits ? PixelHud.MARGIN : PixelHud.MARGIN + PixelHud.LIFE_H + 3) - up;
        if (y + h < 0) return;
        px.box(x, y, w, h, T.panel(), l.done ? T.gold() : T.edge());
        int tx = x + (w - wide - icon) / 2;
        if (l.icon != null) icon(l.icon, tx * px.p, (y + 3) * px.p, 11);
        if (l.done) tick(tx, y + 5, l.age);
        for (int i = 0; i < rows.size(); i++) px.text(rows.get(i), icon > 0 ? tx + icon : x + (w - px.textWidth(rows.get(i))) / 2, y + 5 + i * 10, l.age < 5 && !l.weak ? Color.WHITE : l.c);
        int rx = x + (w - more) / 2 + 1;
        for (int i = 0; i < l.words.size(); i++) {
            icon(l.pictures.get(i), rx * px.p, (y + h - 15) * px.p, 11);
            px.text(l.words.get(i), rx + 13, y + h - 13, T.text());
            rx += 20 + px.textWidth(l.words.get(i));
        }
    }

    /** It is drawn from left to right. */
    private void tick(int x, int y, int age) {
        int[][] dots = { { 0, 3 }, { 1, 4 }, { 2, 5 }, { 3, 6 }, { 4, 5 }, { 5, 4 }, { 6, 3 }, { 7, 2 }, { 8, 1 } };
        for (int i = 0; i < dots.length && i < age / 2; i++) px.rect(x + dots[i][0], y + dots[i][1] - 1, 1, 3, BETTER);
    }

    // ── What an item is ──────────────────────────────────────────────────────

    public static Sprite picture(Entity item) { return item == null ? null : item.down1 != null ? item.down1 : item.portraitSprite(); }

    private static String firstLine(String about) {
        if (about == null) return "";
        for (String s : about.split("\n")) if (!s.isBlank() && !s.startsWith("[")) return s.trim();
        return "";
    }
}
