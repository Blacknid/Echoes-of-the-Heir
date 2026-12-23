package minigame;

import java.util.Random;

import audio.SFX;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

/**
 * {@link CupRules} in the tent of the Magic Trader. What can be chosen lies on the table. Nobody touches the cups, they glide by themselves.
 * What was won is paid at once and taken back when one goes on, so it is never lost by leaving.
 */
final class Cups extends MiniGame {

    static final String ID = "cups";
    static final int GAMES = 5;
    /** So many coins can be won until the Magic Trader has filled the purse again. */
    static final int PURSE = 100;
    private static final String PAID = "cups_paid";
    private static final int[] BETS = { 5, 10, 25, 50 };
    private static final int LIFT = 24, SHOW = 78, REVEAL = 64;
    private static final int[] PLACE = { -56, 12, 80 };
    private static final int BASE = 194, STAKE_X = 104, STAKE_Y = 208;
    private static final Color GLOW = new Color(255, 178, 96), GLOW_HI = new Color(255, 232, 178), SHADE = new Color(40, 14, 24, 110), EYES = new Color(238, 75, 75), NIGHT = new Color(36, 26, 58);

    private enum Phase { BET, SHOW, MIX, PICK, REVEAL, WON, END }

    private final CupRules rules;
    private final String who;
    private final Sprite tent, table, cup, coin, trader, ball, purse, skull;
    private Phase phase = Phase.BET;
    private int bet, t, move, picked, won;
    private boolean leaving, found;
    private String says = "Watch the coin, not my eyes.";

    Cups(Games games, NPC_Generic with) { this(games, with, new Random()); }

    Cups(Games games, NPC_Generic with, Random random) {
        super(games);
        rules = new CupRules(random);
        who = with == null || with.name == null ? "Magic Trader" : with.name;
        tent = Forging.picture("minigames/tent");
        table = Forging.picture("minigames/tent_table");
        ball = Forging.picture("minigames/crystal");
        purse = Forging.picture("minigames/purse");
        skull = Forging.picture("minigames/skull");
        cup = Forging.picture("minigames/cup");
        coin = Forging.picture("minigames/coin_flat");
        trader = Forging.picture("minigames/trader");
        if (games.record(ID, "best") >= CupRules.ROUNDS && give(PRIZE)) says = "Four times, back then! I forgot to give you this.";
    }

    @Override public String id() { return ID; }
    @Override protected String[] rules() { return new String[] { "Find the coin and take what you won,", "or go on, faster, for more. Wrong cup: all is lost." }; }

    static int purse(Games games) { return PURSE - games.record("rest", PAID); }
    static boolean tired(Games games) { return games.left(ID, GAMES) == 0 || purse(games) <= 0; }

    private boolean forFun() { return !gp.config.betting; }
    private boolean mayPlay() { return games.left(ID, GAMES) > 0 && purse(games) > 0; }

    /** What this round would bring besides the bet, never more than there is in the purse. */
    private int win(int round) { return Math.max(0, Math.min(CupRules.win(bet, round), purse(games) + won)); }
    private boolean canGoOn() { return rules.round + 1 < CupRules.ROUNDS && (bet == 0 || win(rules.round + 1) > won); }

    private String[] labels() {
        return switch (phase) {
            case BET -> forFun() ? new String[] { "Play for fun", "Leave" } : new String[] { "5", "10", "25", "50", "Leave" };
            case WON -> canGoOn() ? new String[] { bet == 0 ? "Go on" : "Go on for " + (bet + win(rules.round + 1)), bet == 0 ? "Stop" : "Take " + (bet + won) } : new String[] { bet == 0 ? "Stop" : "Take " + (bet + won) };
            case END -> new String[] { "Again", "Leave" };
            default -> new String[0];
        };
    }

    private boolean can(int i) {
        String[] l = labels();
        if (i < 0 || i >= l.length) return false;
        return switch (phase) {
            case BET -> l[i].equals("Leave") || mayPlay() && (forFun() || gp.player.coin >= BETS[i]);
            case END -> l[i].equals("Leave") || mayPlay();
            default -> t > 14;
        };
    }

    @Override public void move(int dx, int dy) {
        if (phase == Phase.PICK) {
            if (dx == 0) return;
            picked = Math.floorMod(picked + dx, 3);
            gp.playSE(SFX.MENU_CURSOR);
            return;
        }
        int step = dx != 0 ? dx : dy, n = labels().length;
        if (step == 0) return;
        for (int k = 1; k <= n; k++) {
            int i = Math.floorMod(chosen + step * k, n);
            if (!can(i)) continue;
            if (i != chosen) gp.playSE(SFX.MENU_CURSOR);
            chosen = i;
            return;
        }
    }

    @Override public void confirm() {
        if (phase == Phase.PICK) pick(picked);
        else press(chosen);
    }

    private void press(int i) {
        if (!can(i)) return;
        String label = labels()[i];
        leaving = false;
        if (label.equals("Leave")) { games.end(); return; }
        switch (phase) {
            case BET -> begin(forFun() ? 0 : BETS[i]);
            case WON -> {
                if (label.startsWith("Go on")) {
                    pay(-(bet + won), -won);
                    won = 0;
                    rules.goOn();
                    says = rules.round == 3 ? "Now I stop being polite." : "Brave. Keep your eyes on it!";
                    to(Phase.SHOW);
                } else {
                    says = "Well seen. Take it, quickly!";
                    gp.playSE(SFX.GOT_GEM, 0.6f, 1f);
                    end();
                }
            }
            case END -> {
                says = "Again? The cups are warm.";
                gp.playSE(SFX.MENU_SELECT);
                chosen = 0;
                to(Phase.BET);
            }
            default -> { }
        }
    }

    private void to(Phase next) {
        phase = next;
        t = 0;
    }

    private void begin(int coins) {
        bet = coins;
        won = 0;
        found = false;
        picked = 1;
        gp.player.coin -= bet;
        games.add(ID, "coins", -bet);
        games.add(ID, "played", 1);
        games.use(ID);
        rules.begin();
        says = "Here it is. And now...";
        gp.playSE(SFX.GOT_GEM, 0.5f, 0.9f);
        to(Phase.SHOW);
    }

    /** Coins for the player, and how many of them come out of the purse. */
    private void pay(int coins, int fromPurse) {
        if (bet == 0) return;
        gp.player.coin += coins;
        games.add(ID, "coins", coins);
        games.use(PAID, fromPurse);
    }

    @Override public void tick() {
        t++;
        switch (phase) {
            case SHOW -> {
                if (t == SHOW - 12) gp.playSE(SFX.WOOD, 0.5f, 1.3f);
                if (t >= SHOW) { move = 0; to(Phase.MIX); }
            }
            case MIX -> {
                if (t == 1) gp.playSE(SFX.WOOD, 0.22f, 1.5f + move % 3 * 0.12f);
                if (t < rules.ticks()) return;
                rules.done(rules.moves.get(move));
                if (++move < rules.moves.size()) { t = 0; return; }
                says = "So. Where is it?";
                to(Phase.PICK);
            }
            case REVEAL -> {
                if (t == 14 && found) gp.playSE(SFX.GOT_GEM, 0.8f, 1.1f + rules.round * 0.08f);
                if (t == 14 && !found) gp.playSE(SFX.THUD, 0.5f, 1.2f);
                if (t >= REVEAL) judged();
            }
            default -> { }
        }
    }

    private void pick(int place) {
        if (phase != Phase.PICK || t < 6) return;
        picked = place;
        found = place == rules.coin;
        gp.playSE(SFX.MENU_SELECT);
        says = "Hmm...";
        to(Phase.REVEAL);
    }

    private void judged() {
        if (!found) {
            says = rules.round == 0 ? "Only air. Air is free." : "So close! I will keep these.";
            end();
            return;
        }
        won = win(rules.round);
        pay(bet + won, won);
        games.add(ID, "found", 1);
        games.best(ID, "best", rules.round + 1);
        games.wishes.won(ID);
        says = !canGoOn() ? rules.round + 1 >= CupRules.ROUNDS ? "Four times! Are you a witch too?" : "That is all my purse can give." : "Good eyes. Once more?";
        if (rules.round + 1 >= CupRules.ROUNDS && give(PRIZE)) says = "Four times! Then this cup is yours. No trick.";
        to(Phase.WON);
        chosen = labels().length - 1;                                    // to go on takes a decision
    }

    static final String PRIZE = "star_cup";

    private void end() {
        to(Phase.END);
        chosen = mayPlay() ? 0 : 1;
    }

    private boolean isOpen() { return phase == Phase.SHOW || phase == Phase.MIX || phase == Phase.PICK || phase == Phase.REVEAL; }

    @Override public void cancel() {
        if (isOpen() && bet > 0 && !leaving) { leaving = true; return; }
        games.end();
    }

    @Override public void click(int x, int y) {
        if (phase != Phase.PICK) { super.click(x, y); return; }
        int at = under();
        if (at >= 0) pick(at);
    }

    /** The cup under the mouse, or -1. */
    private int under() {
        for (int i = 0; i < 3; i++) if (px.hover(cx + PLACE[i] - 21, top + BASE - 42, 42, 48)) return i;
        return -1;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private GdxRenderer drawing;
    private int mouseWas = -1;

    @Override public void draw(GdxRenderer g2) {
        drawing = g2;
        beginScene(g2, NIGHT);
        if (px.mouse() != mouseWas && phase == Phase.PICK && under() >= 0) picked = under();
        mouseWas = px.mouse();
        put(tent, -320, -30);
        int lean = phase == Phase.PICK || phase == Phase.REVEAL ? (picked - 1) * 3 : phase == Phase.MIX ? (int) Math.round(Math.sin(time / 9.0) * 2) : 0;
        frame(g2, trader, time / 12 % 8, 96, 96, cx - 48 + lean, top + 62);
        put(table, -320, 126);
        skull();
        purse();
        crystal();
        cups(cx, top);
        things();

        myCoins("Games left: " + games.left(ID, GAMES));
        if (isNewHere() && phase != Phase.WON && phase != Phase.END) note(rules()[0] + " " + rules()[1], cx + 100, top + 8, 108);
        gift(cx, top + 26);
        int ly = top + 224, lx = Math.max(6, cx - 204);
        if (leaving) px.text("Leave now and your bet is gone. Esc again to go.", lx, ly, T.red());
        else {
            px.text(who + ":", lx, ly, T.dim());
            px.text(says, lx + 4 + px.textWidth(who + ":"), ly, T.text());
        }
        px.end();
    }

    /** The rules stay until the first game is over. */
    private boolean isNewHere() { return games.record(ID, "played") <= (phase == Phase.BET ? 0 : 1); }

    /** What lies there to be chosen. */
    private void things() {
        String[] l = labels();
        for (int i = 0; i < l.length; i++) {
            int at = i;
            Runnable click = () -> press(at);
            if (phase == Phase.BET && !forFun() && i < BETS.length) {
                int x = cx - 66 + i * 52;
                coins(BETS[i], x, top + 178);
                thing(i, x - 18, top + 154, 36, 30, l[i], can(i), click);
            } else if (phase == Phase.WON && l[i].startsWith("Go on")) thing(i, cx - 208, top + 104, 100, 88, l[i], can(i), click);
            else if (phase == Phase.WON) thing(i, cx + STAKE_X - 20, top + STAKE_Y - 26, 40, 26, l[i], can(i), click);
            else { corner(l, i, this::can, this::press); break; }
        }
        if (bet > 0 && phase != Phase.BET) {                            // what is at stake moves over to one's own side
            float u = phase == Phase.SHOW && rules.round == 0 ? Math.min(1, t / 18f) : 1, e = u * (2 - u);
            int from = 0;
            for (int i = 0; i < BETS.length; i++) if (BETS[i] == bet) from = -66 + i * 52;
            boolean lost = phase == Phase.END && !found, taken = phase == Phase.END && found;
            float gone = lost || taken ? Math.min(1, t / 22f) : 0;
            int x = Math.round(from + (STAKE_X - from) * e), y = Math.round(178 + (STAKE_Y - 178) * e);
            if (gone < 1) coins(phase == Phase.WON || taken ? bet + won : bet, cx + x + Math.round(gone * (lost ? 50 : -10)), top + y + Math.round(gone * (lost ? -34 : 40)));
            if (phase == Phase.SHOW || phase == Phase.MIX || phase == Phase.PICK || phase == Phase.REVEAL)
                tag("" + bet, cx + x, top + y + 2, T.text(), false);
        }
        String what = phase == Phase.WON || phase == Phase.END && t < 90 ? found ? bet > 0 ? "+" + won : "Found it!" : bet > 0 ? "-" + bet : "Not this one." : "";
        if (!what.isEmpty()) tag(what, cx + PLACE[picked], top + BASE - LIFT - 54 - Math.min(6, t / 3), found ? T.gold() : T.red(), found);
    }

    /** A light in the ball for every round that was won, and one that wakes up for this one. */
    private void crystal() {
        put(ball, -212, 104);
        if (phase == Phase.BET) return;
        int mx = cx - 158, my = top + 140, lit = rules.round + (found && (phase == Phase.WON || phase == Phase.END) ? 1 : 0);
        int[][] at = { { -14, 6 }, { 10, -10 }, { 14, 10 }, { -8, -14 } };
        for (int k = 0; k < lit; k++) {
            drawing.setAlpha(0.05f + 0.03f * (time / 20 % 2));
            int r = 20 + k * 4;
            px.rect(mx - r, my - r + 6, r * 2, r * 2 - 12, GLOW);
            px.rect(mx - r + 6, my - r, r * 2 - 12, r * 2, GLOW);
            drawing.setAlpha(1f);
        }
        for (int k = 0; k < CupRules.ROUNDS; k++) {
            int x = mx + at[k][0], y = my + at[k][1] + (int) Math.round(Math.sin(time / 22.0 + k * 2) * 2);
            if (k < lit) {
                px.rect(x - 1, y - 3, 3, 7, GLOW);
                px.rect(x - 3, y - 1, 7, 3, GLOW);
                px.rect(x - 1, y - 1, 3, 3, Color.WHITE);
                if ((time / 5 + k * 3) % 8 == 0) { px.rect(x, y - 5, 1, 11, GLOW_HI); px.rect(x - 5, y, 11, 1, GLOW_HI); }
            } else if (k == rules.round && isOpen()) px.rect(x - 1, y - 1, 3, 3, time / 12 % 2 == 0 ? GLOW : GLOW_HI);
        }
    }

    /** The bag sinks in as it is emptied: rows of it are left out. */
    private void purse() {
        if (purse == null) return;
        int w = purse.getWidth(), h = purse.getHeight(), neck = 22, x = cx + 126, foot = top + 142 + h;
        float full = forFun() ? 1 : Math.max(0, purse(games)) / (float) PURSE;
        int body = Math.round((h - neck) * (0.35f + 0.65f * full)), y = foot - body - neck;
        drawing.drawImage(purse, x * px.p, y * px.p, (x + w) * px.p, (y + neck) * px.p, 0, 0, w, neck);
        for (int r = 0; r < body; r++) {
            int from = neck + r * (h - neck) / body;
            drawing.drawImage(purse, x * px.p, (y + neck + r) * px.p, (x + w) * px.p, (y + neck + r + 1) * px.p, 0, from, w, from + 1);
        }
        if (!forFun() && (phase == Phase.BET || px.hover(x, y, w, foot - y))) tag("In the purse: " + Math.max(0, purse(games)), cx + 124, top + 127, T.dim(), false);
    }

    private void skull() {
        put(skull, 170, 108);
        if (phase == Phase.END && !found && t < 70 && t / 5 % 4 != 3) { px.rect(cx + 180, top + 142, 5, 4, EYES); px.rect(cx + 197, top + 142, 5, 4, EYES); }
    }

    private void cups(int x, int y) {
        if (phase == Phase.BET && !forFun()) return;                    // the coins to choose lie there
        int base = y + BASE;
        int[] atX = new int[3], atY = new int[3], up = new int[3];
        boolean[] glides = new boolean[3];
        for (int i = 0; i < 3; i++) { atX[i] = x + PLACE[i]; atY[i] = base; }
        if (phase == Phase.MIX && move < rules.moves.size()) {
            CupRules.Move m = rules.moves.get(move);
            float u = Math.min(1f, t / (float) rules.ticks()), e = u * u * (3 - 2 * u);
            for (int i = 0; i < 3; i++) {
                int to = m.kind() == 2 ? i == m.a() ? m.b() : i == m.b() ? m.a() : i : CupRules.after(m, i);
                if (to == i) continue;
                float part = m.kind() == 2 ? (float) Math.sin(u * Math.PI) * 0.36f : e;
                atX[i] = x + Math.round(PLACE[i] + (PLACE[to] - PLACE[i]) * part);
                atY[i] = base + Math.round((float) Math.sin((m.kind() == 2 ? part : u) * Math.PI) * (to > i ? 10 : -14));
                glides[i] = true;
            }
        }
        boolean shows = false;
        if (phase == Phase.SHOW) { up[rules.coin] = rise(t, SHOW - 10); shows = true; }
        else if (phase == Phase.REVEAL || phase == Phase.WON || phase == Phase.END) {
            int age = phase == Phase.REVEAL ? t : 99;
            up[picked] = Math.min(LIFT, Math.max(0, age - 8) * 3);
            if (!found) up[rules.coin] = Math.min(LIFT, Math.max(0, age - 34) * 3);
            shows = true;
        } else if (phase == Phase.PICK) up[picked] = time / 14 % 2 + 1;

        if (shows && up[rules.coin] > 0 && coin != null) {
            px.image(coin, atX[rules.coin] - 7, base - 8, 14, 9);
            if (time / 6 % 9 < 2) { px.rect(atX[rules.coin] - 3, base - 8, 3, 1, Color.WHITE); px.rect(atX[rules.coin] - 2, base - 9, 1, 3, Color.WHITE); }
        }
        Integer[] order = { 0, 1, 2 };
        java.util.Arrays.sort(order, (a, b) -> atY[a] - atY[b]);
        for (int i : order) {
            int ax = atX[i], ay = atY[i];
            px.rect(ax - 17 + up[i] / 4, ay - 1, 36 - up[i] / 2, 3, SHADE);
            if (cup != null) px.image(cup, ax - 17, ay - 37 - up[i], 34, 38);
            if (glides[i]) for (int k = 0; k < 3; k++) if ((time + k * 3) % 8 < 4) px.rect(ax - 14 + (k * 11 + time) % 30, ay + 1, 2, 1, GLOW_HI);
            if (phase == Phase.PICK && i == picked) for (int k = 0; k < 4; k++) px.rect(ax - k, ay + 5 + k - time / 14 % 2, k * 2 + 1, 1, T.gold()); // from below, not before a face
        }
        if (phase == Phase.WON && t < 40) for (int k = 0; k < 10; k++) {
            double a = k * Math.PI / 5;
            int far = Math.min(t, 16) + 6;
            if (t < 28 || time / 3 % 2 == 0) px.rect(atX[picked] + (int) Math.round(Math.cos(a) * far), base - 6 + (int) Math.round(Math.sin(a) * far * 0.6), 2, 2, k % 2 == 0 ? T.gold() : GLOW_HI);
        }
    }

    /** Up, a while up, and down again. */
    private static int rise(int t, int until) { return Math.max(0, Math.min(LIFT, Math.min(t * 2, (until - t) * 3))); }
}
