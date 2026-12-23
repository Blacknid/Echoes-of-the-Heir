package minigame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import audio.SFX;
import entity.ArrowShot;
import entity.Bow;
import entity.Entity;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import main.input.InputBindings;
import tile.IT_GrassPatch;
import tile.IT_Prop;
import tile.IT_Target;
import tile.interactiveTile;
import ui.PixelUi;

/**
 * Archery with the Archer, out in the world: targets come out of the ground around the player, who walks and shoots as always,
 * with arrows that are only lent. The records are those of the game "archery".
 */
public final class Range {

    public static final String ID = "archery";
    /** So many points bring so many coins, each once. */
    public static final int[] GOALS = { 20, 30, 40 }, COINS = { 15, 25, 40 };
    public static final int ROUNDS = 3, ARROWS = 6, MOST = ROUNDS * ARROWS * 3;
    /** From nearer than this many tiles a hit is worth one point at most. */
    public static final double NEAR = 3;
    static final String PRIZE = "golden_arrow";
    private static final int LEAST_FAR = 4, WIDE = 7, HIGH = 4, LEAVES = 13;     // tiles
    private static final int POPS = 10, POP_STAYS = 165, POP_WAITS = 24, SAYS = 170, FLOATS = 50; // ticks
    private static final Color PAPER = new Color(240, 226, 196), PAPER_LO = new Color(204, 184, 150), WORDS = new Color(62, 42, 40), INK = new Color(38, 26, 30);

    private enum Phase { READY, SHOOTS, DONE, TELLS }

    /** Points that go up from a target. */
    private record Points(String text, Color color, int x, int y, int since) { }

    private final Games games;
    private final GamePanel gp;
    private final PixelUi px = new PixelUi(PixelUi.WOOD);
    private final List<IT_Target> up = new ArrayList<>();
    private final List<Points> floating = new ArrayList<>();
    private NPC_Generic archer;
    private String map;
    private Phase phase;
    private int homeX, homeY, round, points, t, now, life, pops, saidAt;
    private String says;
    private int[] lastPop;

    Range(Games games) {
        this.games = games;
        gp = games.gp;
    }

    public boolean isOn() { return archer != null; }
    /** Their words are drawn here for now. */
    public boolean speaks(Entity n) { return n == archer || n == leaving; }
    int round()  { return round; }
    int points() { return points; }
    List<IT_Target> targets() { return up; }

    // ── Beginning and end ────────────────────────────────────────────────────

    void start(NPC_Generic with) {
        if (with == null || isOn()) return;
        homeX = gp.player.getCenterX();
        homeY = gp.player.worldY + gp.tileSize * 3 / 4;
        archer = with;
        map = gp.mapManager.currentMapId;
        int n = spots().size(), x = homeX, y = homeY, ts = gp.tileSize;
        for (int[] o : new int[][] { { 2, 0 }, { -2, 0 }, { 0, 2 }, { 0, -2 } }) {         // stood in a corner: around a place beside it
            if (n >= 6) break;
            homeX = x + o[0] * ts;
            homeY = y + o[1] * ts;
            n = gp.cChecker.wallHits(new Rect(homeX - 12, homeY - 8, 24, 16)) ? 0 : spots().size();
        }
        if (n < 6) {
            says("There is no room here. Let us try it somewhere open.");
            archer = null;
            leaving = with;
            return;
        }
        points = 0;
        round = 0;
        life = gp.player.life;
        floating.clear();
        next();
    }

    private NPC_Generic leaving;                                                 // still has a last word to say

    private void next() {
        round++;
        t = 0;
        pops = 0;
        lastPop = null;
        phase = Phase.READY;
        gp.player.bow.lend(ARROWS);
        String key = gp.keyHints == null || gp.keyHints.touch() ? "SHOT" : gp.keyHints.key(InputBindings.SHOOT);
        says(round == 1 ? games.record(ID, "played") == 0 ? "Hold " + key + ", aim, let go when it blinks." : "Six arrows. You know how it goes."
            : round == 2 ? "Now they move. Leave the straw man alone!" : "Last round. Be quick, they hide again!");
    }

    /** It ends before it is over, and nothing counts. */
    public void cancel(String why) {
        if (!isOn()) return;
        NPC_Generic was = archer;
        clear();
        if (why == null) return;
        leaving = was;
        says(why);
    }

    private void clear() {
        for (IT_Target target : up) take(target);
        up.clear();
        archer = null;
        gp.player.bow.lend(-1);
    }

    private void take(IT_Target target) { for (int i = 0; i < gp.iTile.length; i++) if (gp.iTile[i] == target) gp.iTile[i] = null; }

    private void says(String s) {
        says = s;
        saidAt = now;
    }

    // ── Every tick ───────────────────────────────────────────────────────────

    void update() {
        if (!isOn() && leaving == null) return;
        if (gp.gameState == GamePanel.titleState || map != null && !map.equals(gp.mapManager.currentMapId)) {
            clear();
            leaving = null;
            return;
        }
        if (gp.gameState != GamePanel.playState) return;
        now++;
        floating.removeIf(p -> now - p.since > FLOATS);
        if (!isOn()) {
            if (now - saidAt > SAYS) leaving = null;
            return;
        }
        if (gp.player.life < life) { cancel("You are hurt. We go on another day."); return; }
        life = gp.player.life;
        if (Math.hypot(gp.player.getCenterX() - homeX, gp.player.getCenterY() - homeY) > LEAVES * gp.tileSize) { cancel("Leaving already? The targets will wait."); return; }
        t++;
        switch (phase) {
            case READY -> {
                if (t == 40) setUp();
                if (t >= 40) phase = Phase.SHOOTS;
            }
            case SHOOTS -> {
                if (round == 3) popUp();
                boolean flying = false;
                for (Entity e : gp.particleList) flying |= e instanceof ArrowShot a && a.isLentAndFlying();
                boolean none = gp.player.bow.left() == 0 && !flying && !gp.player.bow.isPulling(), hidden = round == 3 && pops >= POPS && up.isEmpty();
                if (!none && !hidden) break;
                phase = Phase.DONE;
                t = 0;
            }
            case DONE -> {
                if (t == 40) for (IT_Target target : up) target.goesDown();
                if (t < 60) break;
                sweep(true);
                if (round < ROUNDS) next();
                else {
                    phase = Phase.TELLS;
                    t = 0;
                }
            }
            case TELLS -> { if (t > 5) finish(); }
        }
        sweep(false);
    }

    private void sweep(boolean all) {
        up.removeIf(target -> {
            if (!all && !target.isGone()) return false;
            take(target);
            return true;
        });
    }

    private void setUp() {
        List<int[]> spots = spots();
        if (round == 1) {
            for (int[] s : apart(spots, 3)) add(new IT_Target(gp, s[0], s[1], "", false, false), 0);
        } else if (round == 2) {
            List<int[]> taken = new ArrayList<>();
            for (int[] rail : rails(spots)) {
                if (taken.size() == 2 || taken.stream().anyMatch(o -> Math.abs(o[1] - rail[1]) < 2 && Math.abs(o[0] - rail[0]) < 6)) continue;
                taken.add(rail);
                IT_Target target = new IT_Target(gp, rail[0] + (int) (Math.random() * 3), rail[1], "", false, false);
                add(target.slides(rail[0], rail[0] + 3), 0);
            }
            List<int[]> free = new ArrayList<>(spots);
            free.removeIf(s -> taken.stream().anyMatch(r -> Math.abs(s[1] - r[1]) < 2 && s[0] > r[0] - 2 && s[0] < r[0] + 5));
            List<int[]> stand = apart(free, 3 - taken.size());
            for (int i = 0; i < stand.size(); i++) add(new IT_Target(gp, stand.get(i)[0], stand.get(i)[1], "", i == 0, false), 0);
        }
    }

    private void popUp() {
        if (!up.isEmpty()) { t = 40; return; }
        if (t < 40 + POP_WAITS || pops >= POPS) return;
        List<int[]> spots = spots();
        if (lastPop != null && spots.size() > 3) spots.removeIf(s -> Math.hypot(s[0] - lastPop[0], s[1] - lastPop[1]) < 3);
        if (spots.isEmpty()) { pops = POPS; return; }
        lastPop = spots.get(0);
        pops++;
        add(new IT_Target(gp, lastPop[0], lastPop[1], "", false, false), POP_STAYS);
    }

    private void add(IT_Target target, int stays) {
        target.tells(this::hit);
        if (stays > 0) target.stays(stays);
        for (int i = gp.iTile.length - 1; i >= 0; i--) {
            if (gp.iTile[i] != null) continue;
            gp.iTile[i] = target;
            up.add(target);
            return;
        }
    }

    private void hit(IT_Target target, int n) {
        points = Math.max(0, points + n);
        Color c = n == 3 ? PixelUi.WOOD.gold() : n < 0 ? new Color(255, 120, 100) : Color.WHITE;
        floating.add(new Points((n > 0 ? "+" : "") + n, c, target.faceX(), target.worldY, now));
        if (n == 3) gp.playSE(SFX.GOT_GEM, 0.5f, 1.3f);
        if (n < 0) says("That was the straw man...");
        else if (n == 3) says(Math.random() < 0.5 ? "Yes! In the middle!" : "Good eyes.");
        else if (n == 1 && Math.hypot(target.faceX() - gp.player.getCenterX(), target.foot() - gp.player.getCenterY()) < NEAR * gp.tileSize) says("Not from so near! One point.");
        if (round == 3) target.goesDown();
    }

    // ── Where there is room ──────────────────────────────────────────────────

    /** All tiles around the place where it began, in any order, that can be seen, stood on and shot at from there. */
    List<int[]> spots() {
        List<int[]> out = new ArrayList<>();
        int ts = gp.tileSize, c = homeX / ts, r = homeY / ts, high = gp.eHandler.secrets.heights.at(homeX, homeY);
        List<Entity> stand = new ArrayList<>();
        for (Entity[] all : new Entity[][] { gp.iTile, gp.obj, gp.npc })
            for (Entity e : all)
                if (e != null && !(e instanceof IT_Target) && Math.abs(e.worldX / ts - c) < WIDE + 6 && Math.abs(e.worldY / ts - r) < HIGH + 6 && (!(e instanceof IT_GrassPatch) || e.collision)) stand.add(e);
        for (int row = r - HIGH; row <= r + HIGH; row++)
            for (int col = c - WIDE; col <= c + WIDE; col++)
                if (Math.hypot(col - c, row - r) >= LEAST_FAR && free(col, row, high, stand) && canBeHit(homeX, homeY, col, row, stand)) out.add(new int[] { col, row });
        if (out.size() < 14) stepAside(out, high, stand);
        Collections.shuffle(out);
        return out;
    }

    /** Too much is in the way, maybe the Archer: then a few steps to the side have to do. */
    private void stepAside(List<int[]> out, int high, List<Entity> stand) {
        int ts = gp.tileSize, c = homeX / ts, r = homeY / ts;
        List<int[]> feet = new ArrayList<>();
        for (int[] o : new int[][] { { 2, 0 }, { -2, 0 }, { 0, 2 }, { 0, -2 } }) if (free(c + o[0], r + o[1], high, stand)) feet.add(new int[] { homeX + o[0] * ts, homeY + o[1] * ts });
        for (int row = r - HIGH; row <= r + HIGH; row++)
            for (int col = c - WIDE; col <= c + WIDE; col++) {
                int x = col, y = row;
                if (Math.hypot(col - c, row - r) < LEAST_FAR || !free(col, row, high, stand) || out.stream().anyMatch(o -> o[0] == x && o[1] == y)) continue;
                if (feet.stream().anyMatch(f -> canBeHit(f[0], f[1], x, y, stand))) out.add(new int[] { col, row });
            }
    }

    private boolean free(int col, int row, int high, List<Entity> stand) {
        int ts = gp.tileSize;
        if (col < 1 || row < 1 || col >= gp.tileM.currentMapCols - 1 || row >= gp.tileM.currentMapRows - 1) return false;
        if (gp.weather.isWater(col, row) || gp.weather.isBehindSomething(col, row) || gp.cChecker.wallHits(new Rect(col * ts, row * ts, ts, ts))) return false;
        if (gp.eHandler.secrets.heights.at(col * ts + ts / 2, row * ts + ts / 2) != high) return false;
        for (Entity e : stand) {
            int dx = Math.abs(e.worldX - col * ts), dy = e.worldY - row * ts;
            if (dx < ts * 5 / 4 && Math.abs(dy) < ts * 5 / 4) return false;
            if (e instanceof IT_Prop && dx < ts * 5 / 2 && dy > -ts && dy < ts * 5) return false; // behind the crown of a tree
            Rect art = e.artBounds();
            if (art != null && art.intersects(new Rect(col * ts, row * ts, ts, ts))) return false;
        }
        return true;
    }

    private boolean canBeHit(int fromX, int fromY, int col, int row, List<Entity> stand) {
        int ts = gp.tileSize, tx = col * ts + ts / 2, ty = row * ts + ts * 3 / 4;
        double far = Math.hypot(tx - fromX, ty - fromY);
        for (double d = 20; d < far; d += 10) {
            int x = (int) (fromX + (tx - fromX) * d / far), y = (int) (fromY + (ty - fromY) * d / far);
            if (!gp.weather.isWater(x / ts, y / ts) && gp.cChecker.wallHits(new Rect(x - 6, y - 6, 12, 12))) return false;
            for (Entity e : stand) {
                if (!e.collision && !(e instanceof NPC_Generic)) continue;
                int more = e instanceof NPC_Generic ? 26 : 16;
                if (x > e.worldX + e.solidArea.x - more && x < e.worldX + e.solidArea.x + e.solidArea.width + more && y > e.worldY + e.solidArea.y - more - 10
                    && y < e.worldY + e.solidArea.y + e.solidArea.height + more) return false;
            }
        }
        return true;
    }

    /** The first ones of these that are not behind one another. */
    private List<int[]> apart(List<int[]> spots, int n) {
        List<int[]> out = new ArrayList<>();
        int c = homeX / gp.tileSize, r = homeY / gp.tileSize;
        for (double least = 0.6; least >= 0 && out.size() < n; least -= 0.3) {
            for (int[] s : spots) {
                double a = Math.atan2(s[1] - r, s[0] - c), most = least;
                if (out.size() < n && out.stream().noneMatch(o -> Math.hypot(o[0] - s[0], o[1] - s[1]) < 2
                    || Math.abs(Math.IEEEremainder(Math.atan2(o[1] - r, o[0] - c) - a, Math.PI * 2)) < most)) out.add(s);
            }
        }
        return out;
    }

    /** Four free tiles in a row. */
    private static List<int[]> rails(List<int[]> spots) {
        List<int[]> out = new ArrayList<>();
        for (int[] s : spots) {
            int n = 1;
            for (int[] o : spots) if (o[1] == s[1] && o[0] > s[0] && o[0] <= s[0] + 3) n++;
            if (n == 4) out.add(s);
        }
        return out;
    }

    // ── What it brings ───────────────────────────────────────────────────────

    private void finish() {
        NPC_Generic who = archer;
        int got = points;
        clear();
        int had = games.record(ID, "goals"), coins = 0;
        for (int i = had; i < GOALS.length && got >= GOALS[i]; i++) {
            coins += COINS[i];
            games.set(ID, "goals", i + 1);
        }
        gp.player.coin += coins;
        boolean record = games.best(ID, "best", got), prize = games.record(ID, "goals") == GOALS.length && games.prize(PRIZE);
        games.add(ID, "played", 1);
        if (got >= GOALS[0]) games.wishes.won(ID);
        List<String> lines = new ArrayList<>();
        lines.add(got + " points of " + MOST + ". " + (got >= GOALS[2] ? "I have nothing left to teach." : got >= GOALS[1] ? "That was good. I say it once." : got >= GOALS[0] ? "Not bad. The straw is afraid." : "The grass is well hit.")
            + (record && games.record(ID, "played") > 1 ? " Your best so far!" : ""));
        if (coins > 0) lines.add("Here, " + coins + " coins. You earned them.");
        if (prize) lines.add("And I kept this for somebody like you: a golden arrow. Put it on your shelf.");
        if (!gp.player.bow.isOwned()) {
            lines.add("Keep the bow. It likes you. Take " + Bow.MOST + " arrows with it.");
            lines.add("Pick them up again when you have shot. If some are lost, come to me. I always have more.");
            give();
        } else {
            gp.player.bow.fill();
            int next = games.record(ID, "goals");
            if (!prize && next < GOALS.length) lines.add("Bring me " + GOALS[next] + " points, and I give you " + COINS[next] + " coins.");
        }
        who.tells(lines.toArray(new String[0]));
        if (coins > 0) gp.playSE(SFX.GOT_GEM, 0.8f, 1f);
    }

    private void give() {
        gp.player.take(Bow.ID);
        gp.player.bow.fill();
        gp.playSE(SFX.LEVEL_UP, 0.6f, 1.2f);
    }

    /** Somebody talks to the Archer. True if that is all for now. */
    public boolean greets(NPC_Generic who) {
        if (!ID.equals(who.game) || !games.allowed()) return false;
        if (isOn()) {
            if (now - saidAt > 60) says("Shoot first, talk later.");
            return true;
        }
        if (gp.player.bow.isOwned()) {
            if (gp.player.bow.fill()) gp.ui.addMessage("The Archer fills up your arrows.", PixelUi.WOOD.gold());
            return false;
        }
        if (games.record(ID, "played") == 0) return false;
        who.tells("You have shot with my bow before. I have not forgotten it.", "Take one of your own, and " + Bow.MOST + " arrows. Pick them up again when you have shot.", "If some are lost, come to me. I always have more.");
        give();
        return true;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    void draw(GdxRenderer g2) {
        NPC_Generic who = isOn() ? archer : leaving;
        if (who == null || gp.gameState != GamePanel.playState) return;
        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        int p = px.p;
        for (Points f : floating) {
            int age = now - f.since, x = (f.x - gp.viewLeft()) / p, y = (f.y - gp.viewTop()) / p - 8 - Math.min(12, age / 2);
            if (age > FLOATS - 12 && age / 2 % 2 == 0) continue;
            text(f.text, x - px.textWidth(f.text) / 2, y, f.color);
        }
        boolean talks = says != null && now - saidAt < SAYS;
        if (!isOn() && !talks) return;
        String line = talks ? says : "Round " + round + ": " + points + (points == 1 ? " point" : " points");
        int w = px.textWidth(line) + 11, x = (who.getCenterX() - gp.viewLeft()) / p - w / 2, y = (who.worldY - gp.viewTop()) / p - 22;
        int bx = Math.max(4, Math.min(px.w - w - 4, x)), by = Math.max(44, Math.min(px.h - 20, y));
        px.rect(bx + 1, by, w - 2, 15, INK);
        px.rect(bx, by + 1, w, 13, INK);
        px.rect(bx + 1, by + 1, w - 2, 13, PAPER);
        px.rect(bx + 1, by + 13, w - 2, 1, PAPER_LO);
        if (bx == x && by == y) for (int k = 0; k < 4; k++) {                     // the point down to them
            px.rect(bx + w / 2 - 4 + k, by + 14 + k, 9 - 2 * k, 1, INK);
            if (k < 3) px.rect(bx + w / 2 - 3 + k, by + 14 + k, 7 - 2 * k, 1, PAPER_LO);
        }
        px.flat(line, bx + 6, by + 4, WORDS);
    }

    private void text(String s, int x, int y, Color c) {
        for (int[] o : new int[][] { { -1, 0 }, { 1, 0 }, { 0, -1 }, { 0, 1 } }) px.flat(s, x + o[0], y + o[1], INK);
        px.flat(s, x, y, c);
    }
}
