package map;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import audio.SFX;
import entity.Entity;
import entity.GoldDrop;
import gfx.Color;
import gfx.geom.Rect;
import main.GamePanel;
import main.Headless;
import object.OBJ_Chest;
import tile.Breakable;
import tile.IT_Bridge;
import tile.IT_CrackedWall;
import tile.IT_FightArea;
import tile.IT_Gate;
import tile.IT_InkWall;
import tile.IT_Lever;
import tile.IT_PaintingPiece;
import tile.IT_Plate;
import tile.IT_Statue;
import tile.interactiveTile;

/**
 * Puzzles and secrets of a map. They work with signals: plates, levers, statues and fight areas send one, gates, ink
 * walls, hidden chests and bridges wait for it. A signal is a mark (see EventHandler.mark), so it is remembered for good.
 */
public final class Secrets {

    /** Pieces of the torn painting each map can have. */
    public static final int PIECES = 5;
    private static final Color GOLD = new Color(255, 223, 122);

    private final GamePanel gp;
    private final SignalLook look;
    /** The high ones among the bridges: one can be on them or below. */
    public final Decks decks;
    public final Heights heights;
    private final List<IT_Bridge> bridges = new ArrayList<>();
    private final List<Rect> ways = new ArrayList<>();     // open bridges and broken walls: what lies below no longer counts
    private final Set<String> fights = new HashSet<>();    // signals of the fights that go on right now
    private final Set<String> seen = new HashSet<>();

    Secrets(GamePanel gp) {
        this.gp = gp;
        look = new SignalLook(gp);
        decks = new Decks(gp);
        heights = new Heights(gp);
    }

    /** Another map. */
    void clear() {
        ways.clear();
        fights.clear();
        decks.clear();
        look.stop();
    }

    public SignalLook look() { return look; }

    // ── Every tick ───────────────────────────────────────────────────────────

    void tick() {
        if (Headless.isEnabled()) return;
        ways.clear();
        fights.clear();
        bridges.clear();
        boolean plates = false;
        for (interactiveTile t : gp.iTile) {
            if (t == null) continue;
            if (t instanceof IT_Plate p) {
                p.sense();
                plates = true;
            } else if (t instanceof IT_Bridge b) {
                b.tick();
                if (b.isOpen()) bridges.add(b);
            } else if (t instanceof IT_CrackedWall w) {
                if (w.isBroken()) ways.add(w.artBounds());
            } else if (t instanceof IT_FightArea f) {
                if (f.tick()) fights.add(f.signal);
            } else if (t instanceof IT_PaintingPiece p) {
                p.tick();
            }
        }
        decks.tick(bridges);
        for (IT_Bridge b : bridges) if (decks.of(b) == null) ways.add(b.artBounds());
        for (Entity e : gp.obj) if (e instanceof OBJ_Chest c) c.tickHidden();
        if (plates) checkPlates();
    }

    private void checkPlates() {
        seen.clear();
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof IT_Plate p) || p.signal.isEmpty() || !p.isDown() || !seen.add(p.signal) || gp.eHandler.isMarked(p.signal)) continue;
            boolean all = true;
            for (interactiveTile o : gp.iTile) all &= !(o instanceof IT_Plate other) || !other.signal.equals(p.signal) || other.isDown();
            if (all) send(p.signal);
        }
    }

    /** A statue was turned: perhaps now all look the right way. */
    public void turned(IT_Statue statue) {
        for (interactiveTile t : gp.iTile) if (t instanceof IT_Statue s && s.signal.equals(statue.signal) && !s.isRight()) return;
        send(statue.signal);
    }

    // ── Signals ──────────────────────────────────────────────────────────────

    /** It is solved. What waits for this opens as soon as the player can see it. */
    public void send(String signal) {
        if (signal == null || signal.isBlank() || gp.eHandler.isMarked(signal)) return;
        gp.eHandler.mark(signal);
        gp.playSE(SFX.GOT_GEM, 0.7f, 0.75f);
        gp.screenShake.shakeLight();
        Rect at = unseenTarget(signal);
        if (at != null) look.begin(signal, at);
    }

    /** Whether something that waits for this signal may open now. */
    public boolean arrived(String signal) { return gp.eHandler.isMarked(signal) && !look.holdsBack(signal); }

    public boolean isFighting(String signal) { return !signal.isEmpty() && fights.contains(signal); }

    /** The nearest thing that opens with this signal; null if one of them can be seen from here, or there is none. */
    private Rect unseenTarget(String signal) {
        Rect best = null;
        double least = 0;
        int rim = gp.tileSize / 2;
        for (Entity[] all : new Entity[][] { gp.iTile, gp.obj }) {
            for (Entity e : all) {
                if (e == null || !signal.equals(waitsFor(e))) continue;
                Rect r = e.artBounds();
                int cx = r.x + r.width / 2, cy = r.y + r.height / 2, sx = cx - gp.viewLeft(), sy = cy - gp.viewTop();
                if (sx > rim && sy > rim && sx < gp.screenWidth - rim && sy < gp.screenHeight - rim) return null;
                double far = Math.hypot(cx - gp.player.getCenterX(), cy - gp.player.getCenterY());
                if (best != null && far >= least) continue;
                best = r;
                least = far;
            }
        }
        return best;
    }

    private static String waitsFor(Entity e) {
        if (e instanceof IT_Gate g) return g.after;
        if (e instanceof IT_InkWall w) return w.after;
        if (e instanceof IT_Bridge b) return b.after;
        return e instanceof OBJ_Chest c ? c.after : "";
    }

    public void found() {
        gp.ui.addMessage("Secret found", GOLD, 200);
        gp.playSE(SFX.MEMORY, 0.45f, 1.25f);
    }

    // ── Where a bridge or a broken wall makes a way ──────────────────────────

    public boolean hasWays() { return !ways.isEmpty(); }

    public boolean isOnWay(int x, int y) {
        for (Rect w : ways) if (w.contains(x, y)) return true;
        return false;
    }

    /** The parts of r that are on none of them, or null if it touches none at all. */
    public List<Rect> besideWays(Rect r) {
        List<Rect> out = null;
        for (Rect w : ways) {
            if (!w.intersects(r)) continue;
            List<Rect> next = new ArrayList<>();
            for (Rect p : out == null ? List.of(r) : out) cut(p, w, next);
            out = next;
        }
        return out;
    }

    static void cut(Rect r, Rect w, List<Rect> out) {
        if (!w.intersects(r)) {
            out.add(r);
            return;
        }
        int right = r.x + r.width, bottom = r.y + r.height, wr = w.x + w.width, wb = w.y + w.height;
        if (r.y < w.y) out.add(new Rect(r.x, r.y, r.width, w.y - r.y));
        if (bottom > wb) out.add(new Rect(r.x, wb, r.width, bottom - wb));
        int top = Math.max(r.y, w.y), tall = Math.min(bottom, wb) - top;
        if (r.x < w.x) out.add(new Rect(r.x, top, w.x - r.x, tall));
        if (right > wr) out.add(new Rect(wr, top, right - wr, tall));
    }

    // ── The torn painting of a map ───────────────────────────────────────────

    /** Each one is remembered as "shattered_lake#piece_3". */
    public boolean hasPiece(String map, int n) { return gp.openedGates.contains(map + "#piece_" + n); }

    public int pieces(String map) {
        int count = 0;
        for (int n = 1; n <= PIECES; n++) if (hasPiece(map, n)) count++;
        return count;
    }

    /** The maps where at least one piece was found. */
    public List<String> tornPaintings() {
        Set<String> maps = new TreeSet<>();
        for (String mark : gp.openedGates) {
            int at = mark.indexOf("#piece_");
            if (at > 0) maps.add(mark.substring(0, at));
        }
        return new ArrayList<>(maps);
    }

    public void collectPiece(int n) {
        gp.eHandler.mark("piece_" + n);
        int have = pieces(gp.mapManager.currentMapId);
        if (have < PIECES || gp.eHandler.isMarked("painting")) {
            gp.playSE(SFX.GOT_GEM, 0.8f, 1.15f);
            gp.ui.addMessage("Painting piece " + have + " / " + PIECES, GOLD, 200);
            return;
        }
        boolean alone = gp.mpClient == null || !gp.mpClient.isConnected(); // else the server counts the coins
        gp.eHandler.mark("painting");
        gp.player.skillPoints++;
        if (alone) gp.player.coin += GoldDrop.NUGGET;
        gp.playSE(SFX.MEMORY, 0.9f, 1f);
        gp.ui.addMessage("The painting is whole again!", GOLD, 260);
        gp.ui.addMessage("+1 skill point" + (alone ? "   +1 gold (+" + GoldDrop.NUGGET + " coins)" : ""), GOLD, 260);
    }

    // ── Coming back ──────────────────────────────────────────────────────────

    /** Back on a map from before: what was not solved begins anew, and crates it needs are there again. */
    void comeBack(List<Breakable> broken) {
        for (interactiveTile t : gp.iTile) {
            if (t instanceof IT_Lever l && !l.puzzle.isEmpty() && !gp.eHandler.isMarked(l.puzzle)) l.reset();
            if (t instanceof IT_Statue s) s.reset();
        }
        broken.removeIf(b -> {
            if (!isNeeded(b)) return false;
            for (int i = 0; i < gp.iTile.length; i++) {
                if (gp.iTile[i] != null) continue;
                b.goHome();
                b.empty = true; // or it would be a gold mine
                gp.iTile[i] = b;
                return true;
            }
            return false;
        });
    }

    private boolean isNeeded(Breakable b) {
        for (interactiveTile t : gp.iTile) {
            if (t instanceof IT_Plate p && !p.signal.isEmpty() && !gp.eHandler.isMarked(p.signal)
                && Math.hypot(p.worldX - b.worldX, p.worldY - b.worldY) < gp.tileSize * 16) return true;
        }
        return false;
    }
}
