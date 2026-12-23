package minigame;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import audio.SFX;
import entity.Entity;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

/**
 * The window for {@link DiceRules}, played with somebody in the tavern. One sits at the round table: each die is shaken in a cup,
 * thrown, tumbles over the wood and stays where it lies. Ink leaves a stain. Who wins may double: the next round for twice the coins.
 */
final class Dice extends MiniGame {

    static final int ROUNDS = 5;
    private static final int[] BETS = { 5, 10, 25, 50 };
    private static final int SHAKE = 14, ROLL = 30, MOST_DOUBLES = 2;

    private enum Phase { BET, MINE, HIS, END }

    private final DiceRules rules;
    private final Sprite room, table, drunk, bottles, papers, cup, tipped;
    private final List<int[]> stains = new ArrayList<>();                // from the middle and the top; they stay
    private Phase phase = Phase.BET;
    private int bet, eyes = 6, wait, doubles, roll = -1, inked = -1, paid = -1;
    private boolean leaving, his;
    private final List<Integer> myRolls = new ArrayList<>(), hisRolls = new ArrayList<>();
    private final Random look = new Random();
    private String says = "How much do you dare?";

    Dice(Games games, NPC_Generic with) { this(games, with, new Random()); }

    Dice(Games games, NPC_Generic with, Random dice) {
        super(games);
        rules = new DiceRules(dice);
        room = Forging.picture("minigames/tavern");
        table = Forging.picture("minigames/round_table");
        drunk = Forging.picture("minigames/drunk");
        bottles = Forging.picture("minigames/bottles");
        cup = Forging.picture("minigames/dice_cup");
        tipped = Forging.picture("minigames/dice_cup_tipped");
        papers = Forging.picture("minigames/papers");
        chosen = 0;
        if (games.record(id(), "best row") >= ROW_PRIZE && give(PRIZE)) says = "I owe you this one. *hic*";
    }

    /** For so many wins in a row the Drunk gives away their bone die. */
    static final int ROW_PRIZE = 3;
    static final String PRIZE = "bone_die";

    @Override public String id() { return "dice"; }
    @Override protected String[] rules() { return new String[] { "Roll and add up, as often as you dare.", "But an ink blot loses the round!" }; }

    private boolean forFun() { return !gp.config.betting; }
    private boolean rolling() { return roll >= 0; }
    private boolean canDouble() {
        return rules.result == DiceRules.Result.WON && bet > 0 && doubles < MOST_DOUBLES && gp.player.coin >= bet * 2 && games.left(id(), ROUNDS) > 0;
    }

    private String[] labels() {
        return switch (phase) {
            case BET -> forFun() ? new String[] { "Play for fun", "Leave" } : new String[] { "5", "10", "25", "50", "Leave" };
            case END -> canDouble() ? new String[] { "Double: " + bet * 2, "Again", "Leave" } : new String[] { "Again", "Leave" };
            default -> new String[] { "Roll", "Stop" };
        };
    }

    private boolean can(int i) {
        String[] l = labels();
        if (i >= l.length) return false;
        return switch (phase) {
            case BET  -> forFun() || i == BETS.length || gp.player.coin >= BETS[i];
            case MINE -> !rolling() && (i == 0 || rules.mine > 0);
            case HIS  -> false;
            case END  -> l[i].equals("Leave") || games.left(id(), ROUNDS) > 0;
        };
    }

    @Override public void move(int dx, int dy) {
        int step = dx != 0 ? dx : dy, n = labels().length;
        for (int i = (chosen + step + n) % n, tries = 0; tries < n; i = (i + step + n) % n, tries++) {
            if (!can(i)) continue;
            if (i != chosen) gp.playSE(SFX.MENU_CURSOR);
            chosen = i;
            return;
        }
    }

    @Override public void confirm() { press(chosen); }

    private void press(int i) {
        if (!can(i)) return;
        String label = labels()[i];
        chosen = i;
        leaving = false;
        if (label.equals("Leave")) { games.end(); return; }
        switch (phase) {
            case BET -> { doubles = 0; begin(forFun() ? 0 : BETS[i]); }
            case MINE -> {
                if (i == 0) throwDie(false);
                else {
                    phase = Phase.HIS;
                    wait = 34;
                    says = rules.mine < 9 ? "That's all? Brave. Or tired. *hic*" : "My turn! *hic*";
                    gp.playSE(SFX.MENU_SELECT);
                }
            }
            case END -> {
                if (label.startsWith("Double")) {
                    doubles++;
                    begin(bet * 2);
                    says = doubles == 1 ? "Double! You like it hot. *hic*" : "Again double?! I need a drink. Oh, I have one.";
                    return;
                }
                phase = Phase.BET;
                chosen = 0;
                says = "Once more! How much?";
                gp.playSE(SFX.MENU_SELECT);
            }
            default -> { }
        }
    }

    private void begin(int coins) {
        bet = coins;
        gp.player.coin -= bet;
        games.use(id());
        rules.begin();
        myRolls.clear();
        hisRolls.clear();
        inked = paid = -1;
        phase = Phase.MINE;
        chosen = 0;
        says = "Go on, throw!";
        gp.playSE(SFX.GOT_GEM, 0.5f, 0.9f);
        throwDie(false);
    }

    private void throwDie(boolean him) {
        his = him;
        eyes = rules.roll();
        roll = 0;
    }

    @Override public void tick() {
        if (paid >= 0) paid++;
        if (inked >= 0) inked++;
        if (rolling()) {
            roll++;
            if (roll < SHAKE && roll % 4 == 1) gp.playSE(SFX.WOOD, 0.3f, 1.8f + look.nextFloat() * 0.3f);       // the cup rattles
            else if (roll >= SHAKE && (roll - SHAKE) % 7 == 3 && roll < SHAKE + ROLL - 6) gp.playSE(SFX.WOOD, 0.45f - (roll - SHAKE) * 0.01f, 1.4f + look.nextFloat() * 0.3f);
            if (roll >= SHAKE + ROLL) landed();
            return;
        }
        if (phase == Phase.HIS && --wait <= 0) throwDie(true);
    }

    private void landed() {
        roll = -1;
        (his ? hisRolls : myRolls).add(eyes);
        if (eyes == 1) {
            gp.playSE(SFX.SPLAT, 0.9f, 0.9f);
            inked = 0;
            stains.add(new int[] { slot(Math.min(10, (his ? hisRolls : myRolls).size() - 1)) - 1 + look.nextInt(5), (his ? HIS_Y : MY_Y) - 1 + look.nextInt(5), 14 + look.nextInt(4) });
        } else gp.playSE(SFX.WOOD, 0.8f, 1f);
        if (!his) {
            rules.mine(eyes);
            if (rules.result == DiceRules.Result.LOST) finish();
            else says = rules.mine < 10 ? "Is that all? *hic*" : rules.mine < 16 ? "Stop. No, go on. No, stop." : "That's a lot of numbers.";
        } else if (rules.his(eyes)) {
            wait = 26;
            says = rules.his >= rules.mine && rules.mine > 0 ? "Ha! Look at that!" : "Come on, come on...";
        } else finish();
    }

    private void finish() {
        phase = Phase.END;
        paid = 0;
        int back = rules.pays(bet);
        gp.player.coin += back;
        switch (rules.result) {
            case WON -> {
                says = his && eyes == 1 ? "Ink! My old friend." : "You won. The die likes you.";
                games.add(id(), "won", 1);
                games.add(id(), "coins", bet);
                games.add(id(), "row", 1);
                games.best(id(), "best row", games.record(id(), "row"));
                if (games.record(id(), "row") >= ROW_PRIZE && give(PRIZE)) says = "Three in a row! Take my best die.";
                games.wishes.won(id());
                gp.playSE(SFX.GOT_GEM, 0.8f, 1.15f);
            }
            case LOST -> {
                says = his ? "Ha! More than you! *hic*" : "Ink! That's mine, then.";
                games.add(id(), "coins", -bet);
                games.set(id(), "row", 0);
            }
            default -> says = "The same! Everybody keeps their coins.";
        }
        games.add(id(), "played", 1);
        String[] l = labels();
        chosen = l.length - 1;
        for (int i = 0; i < l.length; i++) if (l[i].equals("Again") && can(i)) chosen = i;
    }

    /** In the middle of a round the bet is gone: ask once. */
    @Override public void cancel() {
        boolean open = phase == Phase.MINE || phase == Phase.HIS;
        if (open && bet > 0 && !leaving) {
            leaving = true;
            return;
        }
        if (open) interrupted();
        else games.end();
    }

    @Override public void interrupted() {
        if (phase == Phase.MINE || phase == Phase.HIS) {
            games.add(id(), "played", 1);
            games.add(id(), "coins", -bet);
            games.set(id(), "row", 0);
        }
        games.end();
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private static final Color BONE = new Color(240, 226, 196), BONE_LO = new Color(196, 168, 128), BONE_SIDE = new Color(214, 192, 152), PIP = new Color(52, 32, 34);
    private static final Color INK = new Color(58, 40, 104), INK_HI = new Color(125, 96, 196), INK_SEE = new Color(58, 40, 104, 140);
    private static final Color CHALK = new Color(238, 228, 212), CHALK_LO = new Color(196, 172, 146), WOOD_SHADE = new Color(60, 34, 30, 120), NIGHT = new Color(34, 24, 26);
    private static final int HIS_Y = 102, MY_Y = 170, ROW = -98, SUM = 104, CUP_X = -138, CUP_Y = 166;

    private GdxRenderer drawing;
    @Override protected void begin(GdxRenderer g2) { drawing = g2; super.begin(g2); }

    @Override public void draw(GdxRenderer g2) {
        beginScene(g2, NIGHT);
        drawing = g2;
        put(room, -320, -30);
        frame(g2, drunk, phase == Phase.HIS ? time / 8 % 4 : time / 24 % 4, 64, 64, cx - 32, top + 46);
        put(table, -204, 84);
        put(bottles, -170, 82);
        if (papers != null) g2.drawImage(papers, (cx + 122) * px.p, (top + 116) * px.p, (cx + 178) * px.p, (top + 116 + papers.getHeight()) * px.p, 0, 0, 56, papers.getHeight());
        for (int[] st : stains) { drawing.setAlpha(0.7f); blot(cx + st[0], top + st[1], st[2]); drawing.setAlpha(1f); }

        row(rules.his, hisRolls, HIS_Y, phase == Phase.HIS);
        row(rules.mine, myRolls, MY_Y, phase == Phase.MINE);
        if (!rolling() || his) cup(cx + CUP_X, top + CUP_Y, false);
        pot(cx, top + 150);
        things();
        if (rolling()) flying();

        bubble(says, cx + 38, top + 62);
        gift(cx - 96, top + 58);
        myCoins("Rounds left: " + games.left(id(), ROUNDS));
        if (isNew() && phase != Phase.END) note(rules()[0] + " " + rules()[1], cx + 100, top + 8, 108);
        if (leaving) tag("Leave now and your bet is gone. Esc again to go.", cx, top + 222, T.red(), false);
        px.end();
    }

    /** What lies there to be chosen. */
    private void things() {
        String[] l = labels();
        int from = 0;
        switch (phase) {
            case BET -> {
                if (forFun()) break;
                for (int i = 0; i < BETS.length; i++) {
                    int at = i, x = cx - 84 + i * 56;
                    coins(BETS[i], x, top + 152);
                    thing(i, x - 18, top + 126, 36, 32, l[i], can(i), () -> press(at));
                }
                from = BETS.length;
            }
            case MINE -> {
                if (!rolling()) {
                    thing(0, cx + CUP_X - 8, top + CUP_Y - 10, 26, 25, l[0], can(0), () -> press(0));
                    if (rules.mine > 0) thing(1, cx + ROW - 4, top + MY_Y - 4, Math.max(26, Math.min(11, myRolls.size()) * 17 + 6), 20, l[1] + " at " + rules.mine, can(1), () -> press(1));
                }
                return;
            }
            case HIS -> { return; }
            case END -> {
                if (paid < 34 || !canDouble()) { from = canDouble() ? 1 : 0; break; }
                coins(bet * 2, cx, top + 152);
                thing(0, cx - 26, top + 122, 52, 34, l[0], can(0), () -> press(0));
                from = 1;
            }
        }
        corner(l, from, this::can, this::press);
    }

    /** The dice that were thrown, and the sum in chalk. */
    private void row(int sum, List<Integer> rolls, int y, boolean turn) {
        boolean blot = !rolls.isEmpty() && rolls.get(rolls.size() - 1) == 1;
        int shown = Math.min(rolls.size(), 11), from = rolls.size() - shown;
        for (int i = from; i < rolls.size(); i++) {
            int dx = cx + slot(i - from), dy = top + y + (i * 7 + y) % 3 - 1;
            px.rect(dx + 2, dy + 13, 13, 3, WOOD_SHADE);
            die(dx, dy, 14, rolls.get(i), false);
            if (blot) {                                                 // ink runs over all of them
                drawing.setAlpha(0.55f);
                px.rect(dx, dy, 14, 14, INK);
                drawing.setAlpha(1f);
            }
        }
        if (blot && inked >= 0 && inked < 30) splash(cx + slot(rolls.size() - 1 - from) + 7, top + y + 7, inked);
        if (sum == 0 && !turn && !blot) return;
        int sx = cx + SUM, sy = top + y + 1;
        String s = blot ? "0" : sum == 0 ? "-" : "" + sum;
        px.flat(s, sx + (20 - px.textWidth(s)) / 2, sy + 2, turn ? Color.WHITE : CHALK);
        px.rect(sx + 1, sy + 13, 17, 1, turn ? CHALK : CHALK_LO);       // underlined by hand
        px.rect(sx + 4, sy + 14, 15, 1, CHALK_LO);
        if (blot) for (int k = 0; k < 14; k++) px.rect(sx + 3 + k, sy + 10 - k * 2 / 3, 2, 1, CHALK);
    }

    private static int slot(int i) { return ROW + i * 17; }

    /** The die on its way: shaken, thrown, it tumbles and comes to rest in the next place of its row. */
    private void flying() {
        List<Integer> rolls = his ? hisRolls : myRolls;
        int toX = cx + slot(Math.min(10, rolls.size())), toY = top + (his ? HIS_Y : MY_Y);
        int cupX = cx + (his ? -8 : CUP_X), cupY = top + (his ? 94 : CUP_Y);
        if (roll < SHAKE) {                                             // the cup shakes
            int j = roll % 4 < 2 ? 1 : -1;
            cup(cupX + j, cupY - (roll % 3 == 0 ? 1 : 0), false);
            return;
        }
        float u = (roll - SHAKE) / (float) ROLL, e = 1 - (1 - u) * (1 - u);
        cup(cupX, cupY, u < 0.3f);
        int fromX = cupX + 6;
        int dx = Math.round(fromX + (toX - fromX) * e), dy = Math.round(cupY + (toY - cupY) * e);
        int hop = (int) Math.round(Math.abs(Math.sin(u * Math.PI * 3)) * 12 * (1 - u));
        px.rect(dx + 2, dy + 13, 11, 2, WOOD_SHADE);                      // its shadow stays on the table
        float turns = (1 - e) * 5.5f, f = turns - (int) turns;
        int face = (int) turns == 0 ? eyes : 1 + Math.floorMod(eyes + (int) turns * 3, 6);
        int next = (int) turns <= 1 ? eyes : 1 + Math.floorMod(eyes + ((int) turns - 1) * 3, 6);
        tumble(dx, dy - hop, 14, face, next, f);
    }

    /** One face going, the next one coming over the edge. */
    private void tumble(int x, int y, int s, int face, int next, float f) {
        if (f < 0.08f || f > 0.92f) { die(x, y, s, f > 0.5f ? next : face, false); return; }
        int a = Math.max(1, Math.round(s * (1 - f))), b = s - a;
        px.rect(x, y, s, s, T.ink());
        squashed(x + 1, y + 1, a - 1, s - 2, face, BONE);
        if (b > 1) squashed(x + a, y + 1, b - 1, s - 2, next, BONE_SIDE);
    }

    private void squashed(int x, int y, int w, int h, int eyes, Color c) {
        px.rect(x, y, w, h, c);
        if (w < 3) return;
        if (eyes == 1) { px.rect(x + w / 2 - Math.max(1, w / 5), y + h / 2 - 2, Math.max(2, w * 2 / 5), 4, INK); return; }
        for (int[] p : pips(eyes)) px.rect(x + Math.min(w - 2, Math.round((p[0] + 1) * w / 4f) - 1), y + Math.round((p[1] + 1) * h / 4f) - 1, w > 6 ? 2 : 1, 2, PIP);
    }

    /** Where the eyes are, on a grid of three by three (-1 to 1). */
    private static int[][] pips(int eyes) {
        return switch (eyes) {
            case 2 -> new int[][] { { -1, 1 }, { 1, -1 } };
            case 3 -> new int[][] { { -1, 1 }, { 0, 0 }, { 1, -1 } };
            case 4 -> new int[][] { { -1, -1 }, { 1, -1 }, { -1, 1 }, { 1, 1 } };
            case 5 -> new int[][] { { -1, -1 }, { 1, -1 }, { 0, 0 }, { -1, 1 }, { 1, 1 } };
            case 6 -> new int[][] { { -1, -1 }, { 1, -1 }, { -1, 0 }, { 1, 0 }, { -1, 1 }, { 1, 1 } };
            default -> new int[][] { { 0, 0 } };
        };
    }

    private void die(int x, int y, int s, int eyes, boolean lit) {
        px.rect(x + 1, y, s - 2, s, T.ink());
        px.rect(x, y + 1, s, s - 2, T.ink());
        px.rect(x + 1, y + 1, s - 2, s - 2, BONE_LO);
        px.rect(x + 1, y + 1, s - 3, s - 3, lit ? Color.WHITE : BONE);
        if (eyes == 1) { blot(x + s / 5, y + s / 5, s * 3 / 5); return; }
        int d = Math.max(2, s / 6);
        for (int[] p : pips(eyes)) px.rect(x + s / 2 - d / 2 + p[0] * (s / 4) - (p[0] > 0 ? 1 : 0), y + s / 2 - d / 2 + p[1] * (s / 4) - (p[1] > 0 ? 1 : 0), d, d, PIP);
    }

    private void blot(int x, int y, int s) {
        px.rect(x + s / 5, y + s / 7, s * 3 / 5, s * 5 / 7, INK);
        px.rect(x + s / 10, y + s * 2 / 7, s * 4 / 5, s * 3 / 7, INK);
        px.rect(x, y + s / 8, Math.max(1, s / 9), Math.max(1, s / 9), INK);
        px.rect(x + s * 7 / 8, y + s * 5 / 6, Math.max(1, s / 8), Math.max(1, s / 8), INK);
        px.rect(x + s / 3, y + s * 2 / 7, Math.max(1, s / 6), Math.max(1, s / 9), INK_HI);
    }

    /** Ink that bursts out of a die. */
    private void splash(int cx, int cy, int t) {
        for (int i = 0; i < 9; i++) {
            double a = i * 0.7 + 0.3, far = Math.min(t, 12) * (0.9 + i % 3 * 0.35);
            int dx = (int) Math.round(Math.cos(a) * far), dy = (int) Math.round(Math.sin(a) * far * 0.7);
            px.rect(cx + dx - 1, cy + dy - 1, i % 2 + 2, i % 2 + 2, t > 20 ? INK_SEE : INK);
        }
    }

    private void cup(int x, int y, boolean over) {
        Sprite s = over ? tipped : cup;                                 // on its side it is open to the table
        if (s == null) return;
        px.rect(x - 4, y + 13, s.getWidth() - 1, 3, WOOD_SHADE);
        px.image(s, x - 6, y + 15 - s.getHeight(), s.getWidth(), s.getHeight());
    }

    /** The coins at stake, his and yours, between the two rows; at the end they go to who won. */
    private void pot(int x, int y) {
        if (phase == Phase.BET) return;
        boolean over = phase == Phase.END && paid >= 0, even = rules.result == DiceRules.Result.EVEN;
        float u = over ? Math.min(1, paid / 26f) : 0, e = u * u * (3 - 2 * u);
        if (bet > 0 && u < 1) {
            int to = rules.result == DiceRules.Result.WON ? 56 : -56;
            coins(bet, x - 26, y + Math.round((even ? -56 : to) * e));
            coins(bet, x + 26, y + Math.round((even ? 56 : to) * e));
            if (!over) tag("" + bet * 2, x, y - 8, T.gold(), false);
        }
        if (!over || paid > 110 && canDouble()) return;
        String what = switch (rules.result) { case WON -> bet > 0 ? "+" + bet + " coins" : "You won"; case LOST -> bet > 0 ? "-" + bet + " coins" : "You lost"; default -> "Even"; };
        tag(what, x, y - 38 - Math.min(5, paid / 4), rules.result == DiceRules.Result.LOST ? T.red() : T.gold(), rules.result == DiceRules.Result.WON);
    }
}
