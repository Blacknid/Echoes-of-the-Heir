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
import tile.IT_CrackedFloor;
import tile.IT_CrackedWall;
import tile.IT_Crystal;
import tile.Presses;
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
    public final Beams beams;
    private final List<IT_Bridge> bridges = new ArrayList<>();
    private final List<Rect> planks = new ArrayList<>();   // those of the ways that are flat bridges: one can swim below them
    private final List<Rect> ways = new ArrayList<>();     // open bridges and broken walls: what lies below no longer counts
    private final Set<String> fights = new HashSet<>();    // signals of the fights that go on right now
    private final Set<String> seen = new HashSet<>();
    private final List<Rect> steps = new ArrayList<>();    // those of the ways that are sunken crates
    private final java.util.Map<String, Integer> held = new java.util.HashMap<>(); // signals that count only until this tick

    Secrets(GamePanel gp) {
        this.gp = gp;
        look = new SignalLook(gp);
        decks = new Decks(gp);
        heights = new Heights(gp);
        beams = new Beams(gp);
    }

    /** They cannot reach each other: one is on a bridge and the other below, or a hill is between them. */
    public boolean apart(Entity a, Entity b) { return decks.apart(a, b) || heights.apart(a, b); }

    /** Another map. */
    void clear() {
        ways.clear();
        planks.clear();
        fights.clear();
        plates.clear();
        floors.clear();
        leaves.clear();
        held.clear();
        steps.clear();
        beams.clear();
        decks.clear();
        look.stop();
    }

    public SignalLook look() { return look; }

    // ── Every tick ───────────────────────────────────────────────────────────

    void tick() {
        if (Headless.isEnabled()) return;
        ways.clear();
        planks.clear();
        fights.clear();
        bridges.clear();
        steps.clear();
        leaves.clear();
        List<Decks.Deck> laid = new ArrayList<>();
        boolean plates = false;
        this.plates.clear();
        floors.clear();
        for (interactiveTile t : gp.iTile) {
            if (t == null) continue;
            if (t instanceof IT_CrackedFloor f) {
                floors.add(f);
            } else if (t instanceof IT_Plate p) {
                this.plates.add(p);
                p.sense();
                plates = true;
            } else if (t instanceof IT_Crystal) {
                plates = true;
            } else if (t instanceof IT_Bridge b) {
                b.tick();
                if (b.isOpen()) bridges.add(b);
                else if (b.isLaid() && b.deck() != null) laid.add(b.deck());
            } else if (t instanceof IT_CrackedWall w) {
                w.tick();
                if (w.isOpen()) ways.add(w.way());
            } else if (t instanceof tile.IT_Waterfall w) {
                w.tick();
                if (w.isOpen()) ways.add(w.way());
            } else if (t instanceof tile.IT_BigLeaf l) {
                if (shared()) continue;
                l.tick();
                leaves.add(l);
                if (l.isUp()) steps.add(l.way());
            } else if (t instanceof tile.IT_Bouncer b) {
                if (!shared()) b.tick();
            } else if (t instanceof IT_FightArea f) {
                if (f.tick()) fights.add(f.signal);
            } else if (t instanceof IT_PaintingPiece p) {
                p.tick();
            } else if (t instanceof Breakable b) {
                b.tick();
                if (b.isSunk()) steps.addAll(b.steps());
            }
        }
        for (IT_CrackedFloor f : floors) f.tick();
        gp.fall.tick(floors);
        decks.tick(bridges);
        decks.coming(laid);
        for (IT_Bridge b : bridges) if (decks.of(b) == null) planks.add(b.artBounds());
        ways.addAll(planks);
        ways.addAll(steps);
        for (Entity e : gp.obj) if (e instanceof OBJ_Chest c) c.tickHidden();
        beams.tick();
        if (plates) checkPlates();
        if (!held.isEmpty()) tickHeld();
    }

    // ── Plates and cracked floors ────────────────────────────────────────────

    private final List<IT_Plate> plates = new ArrayList<>();
    private final List<IT_CrackedFloor> floors = new ArrayList<>();

    private final List<tile.IT_BigLeaf> leaves = new ArrayList<>();

    /** Others play on this map too. */
    private boolean shared() { return gp.multiplayerMode || gp.bleSession != null && gp.bleSession.isActive(); }

    /** So many pixels whoever stands on a plate goes down with it. */
    public int sinks(Entity e) {
        for (IT_Plate p : plates) if (p.carries(e)) return p.sinks();
        if (e == gp.player) for (tile.IT_BigLeaf l : leaves) if (l.dips() > 0) return l.dips();
        return 0;
    }

    /** The cracked floor that is open there, or null. */
    public IT_CrackedFloor openAt(int x, int y) {
        for (IT_CrackedFloor f : floors) if (f.isOpenAt(x, y)) return f;
        return null;
    }

    /** What a monster has to walk around. */
    public void addPits(List<Rect> solid, boolean chases) { for (IT_CrackedFloor f : floors) f.addTo(solid, chases); }

    /** A monster is thrown this far: into a pit? */
    public boolean falls(Entity m, int dx, int dy) {
        if (floors.isEmpty() || Math.abs(dx) + Math.abs(dy) < 2 || !entity.Fall.canFall(m)) return false;
        Rect feet = m.ground(), next = new Rect(feet.x + dx + 6, feet.y + dy, feet.width - 12, feet.height);
        for (IT_CrackedFloor f : floors) {
            Rect at = decks.apart(f, m) ? null : f.touched(next);
            if (at == null) continue;
            gp.fall.takesSoon(m, f, at);
            return true;
        }
        return false;
    }

    /** The hero comes down here from a hill. */
    public void landed(Rect feet) {
        int x = feet.x + feet.width / 2, y = feet.y + feet.height / 2;
        for (IT_CrackedFloor f : floors) if (f.artBounds().contains(x, y)) f.crashes(x, y);
    }

    /** Ticks for which this signal still counts, or 0. */
    public int left(String signal) {
        Integer until = held.get(signal);
        return until == null ? 0 : Math.max(0, until - gp.ticks());
    }

    private void checkPlates() {
        seen.clear();
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof Presses p) || p.signal().isEmpty() || !p.isDown() || !seen.add(p.signal()) || gp.eHandler.isMarked(p.signal())) continue;
            boolean all = true;
            int stays = 0;
            for (interactiveTile o : gp.iTile) if (o instanceof Presses other && other.signal().equals(p.signal())) {
                all &= other.isDown();
                if (other.stays() != 0) stays = other.stays();
            }
            if (!all) continue;
            if (stays == 0) send(p.signal()); else hold(p.signal(), stays);
        }
    }

    /** A statue was turned: perhaps now all look the right way. */
    public void turned(IT_Statue statue) {
        for (interactiveTile t : gp.iTile) if (t instanceof IT_Statue s && !s.isMirror() && s.signal.equals(statue.signal) && !s.isRight()) return;
        send(statue.signal);
    }

    // ── Signals ──────────────────────────────────────────────────────────────

    /** It is solved. What waits for this opens as soon as the player can see it. */
    public void send(String signal) {
        if (signal == null || signal.isBlank() || gp.eHandler.isMarked(signal)) return;
        gp.eHandler.mark(signal);
        gp.playSE(SFX.GOT_GEM, 0.7f, 0.75f);
        gp.screenShake.shakeLight();
        look.begin(signal, opens(signal));
    }

    /** It counts only for now. @param seconds how long after this; -1: only as long as this is called every tick */
    public void hold(String signal, int seconds) {
        if (signal == null || signal.isBlank()) return;
        if (!isHeld(signal)) gp.playSE(SFX.METAL, 0.35f, 1.5f);
        held.put(signal, gp.ticks() + (seconds < 0 ? 2 : seconds * 60));
    }

    public boolean isHeld(String signal) {
        Integer until = held.get(signal);
        return until != null && gp.ticks() <= until;
    }

    /** The last seconds can be heard. */
    private void tickHeld() {
        for (int until : held.values()) {
            int left = until - gp.ticks();
            if (left > 2 && left <= 180 && left % 30 == 0) gp.playSE(SFX.WOOD, 0.3f, left <= 60 ? 1.8f : 1.5f);
        }
    }

    /** The reset stone: all crates from around it stand where they were, whatever has become of them. */
    public void resetCrates(int x, int y) {
        int far = gp.tileSize * 12;
        Rect feet = gp.player.ground();
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof Breakable b) || !b.isFromNear(x, y, far)) continue;
            if (b.isSunk() && b.isUnder(feet)) continue;   // the player stands on it
            b.goHome(true);
            if (new Rect(b.worldX + b.solidArea.x, b.worldY + b.solidArea.y, b.solidArea.width, b.solidArea.height).intersects(feet))
                gp.player.isThrownAside(new Rect(b.worldX + b.solidArea.x, b.worldY + b.solidArea.y, b.solidArea.width, b.solidArea.height), false);
        }
        gp.mapManager.mend(b -> b.isFromNear(x, y, far));
    }

    /** The cracked wall that is hit there, or null. */
    public IT_CrackedWall crackAt(Rect r) {
        for (interactiveTile t : gp.iTile) if (t instanceof IT_CrackedWall w && !w.isBroken() && w.artBounds().intersects(r)) return w;
        return null;
    }

    public boolean touchesStep(Rect r) {
        for (Rect s : steps) if (s.intersects(r)) return true;
        return false;
    }

    /** Whether something that waits for this signal may open now. */
    public boolean arrived(String signal) { return gp.eHandler.isMarked(signal) && !look.holdsBack(signal); }

    /** As if it had never been sent: what waited for it is shut again, what sent it can be used again. */
    public void forget(String signal) {
        if (signal == null || signal.isBlank()) return;
        gp.openedGates.remove(gp.mapManager.currentMapId + "#" + signal);
        for (interactiveTile t : gp.iTile) if (t != null && signal.equals(t.signal())) t.unsolved();
        for (Entity e : gp.obj) if (e instanceof OBJ_Chest c && signal.equals(c.after)) c.unsolved();
    }

    /** All puzzles of this map, for a test of it. */
    public void forgetAll() {
        Set<String> all = new HashSet<>();
        for (interactiveTile t : gp.iTile) if (t != null && t.signal() != null) all.add(t.signal());
        for (Entity e : gp.obj) if (e instanceof OBJ_Chest c) all.add(c.after);
        String map = gp.mapManager.currentMapId + "#";
        gp.openedGates.removeIf(m -> m.startsWith(map + "cracked") || m.startsWith(map + "ladder_") || m.startsWith(map + "chest") || m.startsWith(map + "hole") || m.startsWith(map + "sunk"));
        for (interactiveTile t : gp.iTile) if (t instanceof Breakable b && b.isSunk()) b.goHome(true);
        for (interactiveTile t : gp.iTile) if (t instanceof IT_CrackedWall w) w.heal(); else if (t instanceof IT_CrackedFloor f) f.heal();
        for (String s : all) forget(s);
    }

    public boolean isFighting(String signal) { return !signal.isEmpty() && fights.contains(signal); }

    /** All that opens with this signal, the nearest first. */
    private List<Entity> opens(String signal) {
        List<Entity> all = new ArrayList<>();
        for (Entity[] those : new Entity[][] { gp.iTile, gp.obj }) {
            for (Entity e : those) {
                if (e != null && signal.equals(waitsFor(e))) all.add(e);
            }
        }
        all.sort(java.util.Comparator.comparingDouble(this::far));
        return all;
    }

    private double far(Entity e) {
        Rect r = e.artBounds();
        return Math.hypot(r.x + r.width / 2 - gp.player.getCenterX(), r.y + r.height / 2 - gp.player.getCenterY());
    }

    private static String waitsFor(Entity e) {
        if (e instanceof IT_Gate g) return g.after;
        if (e instanceof IT_InkWall w) return w.after;
        if (e instanceof IT_Bridge b) return b.after;
        if (e instanceof tile.IT_Lamp l) return l.after;
        if (e instanceof tile.IT_Waterfall w) return w.after;
        return e instanceof OBJ_Chest c ? c.after : "";
    }

    // ── Berries, and who smells a secret ─────────────────────────────────────

    private final java.util.Map<String, Integer> grows = new java.util.HashMap<>(); // picked berries, on all maps: ripe again in this tick

    public boolean isGrown(String vine) { return grows.getOrDefault(vine, 0) <= gp.ticks(); }
    public void picked(String vine, int ticks) { grows.put(vine, gp.ticks() + ticks); }

    /** Where the nearest thing is that nobody has found yet (its foot), or null. @param not these don't count */
    public int[] nearestHidden(int x, int y, int range, Set<Object> not) {
        int[] best = null;
        double near = range;
        for (Entity e : hidden()) {
            int[] at = foot(e);
            double far = Math.hypot(at[0] - x, at[1] - y);
            if (far >= near || not.contains(e)) continue;
            near = far;
            best = at;
        }
        return best;
    }

    public List<Entity> hiddenAt(int[] foot) { return hidden().stream().filter(e -> java.util.Arrays.equals(foot(e), foot)).toList(); }

    private List<Entity> hidden() {
        List<Entity> out = new ArrayList<>();
        for (interactiveTile t : gp.iTile) if (t instanceof IT_CrackedWall w && !w.isBroken() || t instanceof IT_CrackedFloor f && !f.underFeet && !f.isBroken()
            || t instanceof IT_PaintingPiece || t instanceof tile.IT_Waterfall w2 && w2.away) out.add(t);
        for (Entity e : gp.obj) if (e instanceof OBJ_Chest c && c.isHidden()) out.add(e);
        return out;
    }

    private static int[] foot(Entity e) {
        Rect r = e.artBounds();
        return new int[] { r.x + r.width / 2, r.y + r.height + 14 };
    }

    public void found() {
        gp.ui.addMessage("Secret found", GOLD, 200);
        gp.playSE(SFX.MEMORY, 0.45f, 1.25f);
    }

    // ── Where a bridge or a broken wall makes a way ──────────────────────────

    public boolean hasWays() { return !ways.isEmpty(); }

    public boolean isOnWay(int x, int y) { return isOnWay(x, y, false); }

    /** @param below for somebody who swims: flat bridges are above them, no way to stand on */
    public boolean isOnWay(int x, int y, boolean below) {
        for (Rect w : ways) if (w.contains(x, y) && !(below && planks.contains(w))) return true;
        return false;
    }

    /** Whether the planks of a flat bridge are here. */
    public boolean hasPlanks(Rect r) {
        for (Rect p : planks) if (p.intersects(r)) return true;
        return false;
    }

    /** For tests, where nothing ticks: flat bridges, and other things in the water one can stand on. */
    public void testWays(List<Rect> bridges, List<Rect> others) {
        ways.clear();
        planks.clear();
        planks.addAll(bridges);
        ways.addAll(bridges);
        ways.addAll(others);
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
        gp.ui.news.card(ui.News.Kind.QUEST, ui.PixelUi.iconSprite("hud/skill"), "The painting is whole again!", alone ? "+1 skill point  +1 gold" : "+1 skill point");
        if (alone) gp.ui.news.coins(GoldDrop.NUGGET);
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
            if (t instanceof tile.IT_CrackedFloor f && !f.isBroken() && b.isFromNear(f.worldX, f.worldY, gp.tileSize * 16)) return true;
        }
        return false;
    }
}
