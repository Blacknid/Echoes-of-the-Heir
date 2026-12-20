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
 * The window for {@link DiceRules}, played with somebody in the tavern. Each die is shaken in a cup, thrown, tumbles over
 * the table and stays where it lies, so the table fills up. Who wins may double: the next round for twice the coins.
 */
final class Dice extends MiniGame {

    static final int ROUNDS = 5;
    private static final int[] BETS = { 5, 10, 25, 50 };
    private static final int W = 300, H = 200, SHAKE = 14, ROLL = 30, MOST_DOUBLES = 2;

    private enum Phase { BET, MINE, HIS, END }

    private final DiceRules rules;
    private final String who, whoId;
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
        who = with == null || with.name == null ? "Drunk" : with.name;
        whoId = with == null || with.objectId == null ? "drunk" : with.objectId;
        chosen = 0;
    }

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
    private static final Color FELT = new Color(44, 62, 48), FELT_HI = new Color(54, 76, 58), FELT_LO = new Color(34, 50, 40), RIM = new Color(92, 58, 36);
    private static final Color CUP = new Color(110, 66, 40), CUP_HI = new Color(150, 96, 58), COIN = new Color(255, 206, 90), COIN_LO = new Color(196, 140, 52);

    private GdxRenderer drawing;
    @Override protected void begin(GdxRenderer g2) { drawing = g2; super.begin(g2); }

    @Override public void draw(GdxRenderer g2) {
        begin(g2);
        veil(g2);
        int x = (px.w - W) / 2, y = Math.max(4, (px.h - H) / 2);
        px.window(x, y, W, H);
        px.textCentered("Ink and Gold", x, y + 8, W, T.gold());
        px.text("Rounds left: " + games.left(id(), ROUNDS), x + 12, y + 8, T.dim());
        if (!forFun()) {
            String purse = "" + gp.player.coin;
            int pw = px.textWidth(purse);
            px.text(purse, x + W - 12 - pw, y + 8, T.text());
            coin(x + W - 22 - pw, y + 8);
        }

        int tx = x + 10, ty = y + 21, tw = W - 20, th = 120;
        px.rect(tx - 1, ty - 1, tw + 2, th + 2, T.ink());
        px.rect(tx, ty, tw, th, RIM);
        px.rect(tx + 3, ty + 3, tw - 6, th - 6, FELT);
        for (int i = 0; i < 70; i++) px.rect(tx + 5 + i * 41 % (tw - 10), ty + 5 + i * 17 % (th - 10), 2, 1, i % 3 == 0 ? FELT_HI : FELT_LO);
        px.rect(tx + 3, ty + th / 2, tw - 6, 1, FELT_LO);

        lane(who, hisFace(), rules.his, hisRolls, tx, ty + 6, phase == Phase.HIS, true);
        lane("You", myFace(), rules.mine, myRolls, tx, ty + th - 34, phase == Phase.MINE, false);
        pot(tx + tw / 2, ty + th / 2);
        if (rolling()) flying(tx, ty, th);

        String line = leaving ? "Leave now and your bet is gone. Esc again to go." : says;
        int ly = ty + th + 6;
        if (!leaving) px.text(who + ":", x + 14, ly, T.dim());
        px.text(px.fit(line, W - 70), x + (leaving ? 14 : 18 + px.textWidth(who + ":")), ly, leaving ? T.red() : T.text());
        if (isNew() && !leaving && phase != Phase.END) { px.textCentered(rules()[0], x, ly + 11, W, T.dim()); px.textCentered(rules()[1], x, ly + 20, W, T.dim()); }
        else if (phase == Phase.END && rules.result != DiceRules.Result.NONE) {
            String what = switch (rules.result) { case WON -> bet > 0 ? "+" + bet + " coins" : "You won"; case LOST -> bet > 0 ? "-" + bet + " coins" : "You lost"; default -> "Even"; };
            px.textCentered(what, x, ly + 11, W, rules.result == DiceRules.Result.LOST ? T.red() : T.gold());
        }

        String[] labels = labels();
        int n = labels.length, by = y + H - 22, bw = Math.min(86, (W - 24 - (n - 1) * 4) / n), bx = x + (W - n * bw - (n - 1) * 4) / 2;
        for (int i = 0; i < n; i++) {
            int at = i;
            button(labels[i], i, bx + i * (bw + 4), by, bw, can(i), () -> press(at));
        }
        px.end();
    }

    private Sprite hisFace() { return gp.ui.faceOf(whoId); }
    private Sprite myFace() { return gp.player.getIdleFrame(Entity.DIR_DOWN, time / 12 % 6 + 1); }

    /** A face, a name, the dice that were thrown, and the sum. */
    private void lane(String name, Sprite face, int sum, List<Integer> rolls, int x, int y, boolean turn, boolean top) {
        px.box(x + 6, y, 28, 28, T.button(), turn ? T.gold() : T.edgeLo());
        if (face != null) px.image(face, x + 8, y + 2, 24, 24);
        px.text(name, x + 38, top ? y : y + 20, turn ? T.gold() : T.dim());
        int sx = x + W - 20 - 44;
        px.box(sx, y + 4, 34, 20, T.button(), turn ? T.gold() : T.edgeLo());
        boolean blot = rolls.size() > 0 && rolls.get(rolls.size() - 1) == 1;
        if (blot) blot(sx + 10, y + 7, 14);
        else px.textCentered(sum == 0 ? "-" : "" + sum, sx, y + 10, 34, T.text());
        int shown = Math.min(rolls.size(), 11), from = rolls.size() - shown;
        for (int i = from; i < rolls.size(); i++) {
            int dx = slot(i - from, x), dy = (top ? y + 12 : y + 4) + (i * 7 + (top ? 3 : 0)) % 3 - 1;
            die(dx, dy, 14, rolls.get(i), false);
            if (blot && i < rolls.size()) {                             // ink runs over all of them
                drawing.setAlpha(0.55f);
                px.rect(dx, dy, 14, 14, INK);
                drawing.setAlpha(1f);
            }
        }
        if (blot && inked >= 0 && inked < 30) splash(slot(rolls.size() - 1 - from, x) + 7, (top ? y + 12 : y + 4) + 7, inked);
    }

    private int slot(int i, int x) { return x + 38 + i * 17; }

    /** The die on its way: shaken, thrown, it tumbles and comes to rest in the next place of its row. */
    private void flying(int tx, int ty, int th) {
        List<Integer> rolls = his ? hisRolls : myRolls;
        int toX = slot(Math.min(10, rolls.size()), tx), toY = his ? ty + 18 : ty + th - 30;
        int cupX = tx + 18, cupY = his ? ty + 40 : ty + th - 50;
        if (roll < SHAKE) {                                             // the cup shakes
            int j = roll % 4 < 2 ? 1 : -1;
            cup(cupX + j, cupY - (roll % 3 == 0 ? 1 : 0), false);
            return;
        }
        float u = (roll - SHAKE) / (float) ROLL, e = 1 - (1 - u) * (1 - u);
        cup(cupX, cupY, u < 0.3f);
        int fromX = cupX + 6, fromY = cupY;
        int dx = Math.round(fromX + (toX - fromX) * e), dy = Math.round(fromY + (toY - fromY) * e);
        int hop = (int) Math.round(Math.abs(Math.sin(u * Math.PI * 3)) * 12 * (1 - u));
        px.rect(dx + 2, dy + 12, 10, 2, FELT_LO);                         // its shadow stays on the table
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

    private void cup(int x, int y, boolean tipped) {
        if (tipped) {                                                   // lying on its side, open to the table
            px.rect(x - 2, y + 2, 12, 9, T.ink());
            px.rect(x - 1, y + 3, 10, 7, CUP);
            px.rect(x - 1, y + 3, 10, 1, CUP_HI);
            px.rect(x + 8, y + 3, 1, 7, T.ink());
            return;
        }
        px.rect(x, y - 2, 10, 13, T.ink());
        px.rect(x + 1, y - 1, 8, 11, CUP);
        px.rect(x + 1, y - 1, 8, 1, CUP_HI);
        px.rect(x + 2, y + 1, 1, 7, CUP_HI);
    }

    private void coin(int x, int y) {
        px.rect(x, y + 1, 7, 5, T.ink());
        px.rect(x + 1, y, 5, 7, T.ink());
        px.rect(x + 1, y + 1, 5, 5, COIN);
        px.rect(x + 2, y + 2, 1, 3, Color.WHITE);
        px.rect(x + 4, y + 2, 1, 3, COIN_LO);
    }

    /** The coins at stake, in the middle of the table; at the end they go to who won. */
    private void pot(int cx, int cy) {
        if (bet <= 0 || phase == Phase.BET) return;
        int stacks = Math.min(6, 1 + bet / 20), each = Math.min(8, 2 + bet / 10);
        boolean gone = phase == Phase.END && paid >= 0;
        float u = gone ? Math.min(1, paid / 26f) : 0;
        int toX = rules.result == DiceRules.Result.EVEN ? 0 : 20 - (W - 20) / 2, toY = rules.result == DiceRules.Result.WON ? 40 : -40;
        if (rules.result == DiceRules.Result.EVEN) u = 0;
        if (gone && u >= 1 && rules.result != DiceRules.Result.EVEN) return;
        for (int s = 0; s < stacks * 2; s++) {
            int sx = cx - stacks * 5 + s % stacks * 10, sy = cy + 4 - s / stacks * 6;
            float d = Math.max(0, Math.min(1, u * 1.6f - s * 0.06f));
            int fx = Math.round(sx + toX * d), fy = Math.round(sy + toY * d - (float) Math.sin(d * Math.PI) * 20);
            int h = s < stacks ? each : each / 2;
            for (int k = 0; k < h; k++) {
                px.rect(fx, fy - k * 2, 8, 2, T.ink());
                px.rect(fx + 1, fy - k * 2, 6, 1, k == h - 1 ? COIN : COIN_LO);
            }
        }
        String s = (bet > 0 ? bet * 2 : 0) + "";
        if (!gone) px.textCentered(s, cx - 20, cy - 20, 40, T.gold());
    }
}
