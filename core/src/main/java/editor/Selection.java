package editor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import tile.TileManager;
import ui.PixelUi;

/** The Select tool: a box on the map, what is in it, and the copy that hangs at the mouse until it is put down. */
final class Selection {

    private static final int ALL = -2, NO_GROUND = -1;
    private static final Color FILL = new Color(120, 190, 255, 40), LINE = new Color(150, 215, 255), WALL = new Color(238, 75, 75, 90);

    private final GamePanel gp;
    private final MapEditor editor;

    boolean tiles = true, things = true, walls = true;
    /** A layer's number, or one of the two above. The ground stays where it is unless one asks for it: moving it leaves holes. */
    private int layer = NO_GROUND;
    private int ground;
    private Rect box; // in world pixels, whole tiles
    private Clip clipboard, pasting, moving;

    private String counted = "", countKey = "";

    // Pictures of the things in a copy, made a few a frame: people take long to make.
    private Clip ghostsOf;
    private final List<Entity> ghosts = new ArrayList<>();
    private final List<int[]> ghostOffsets = new ArrayList<>();

    Selection(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    /** Another map: the box means nothing there, but what was copied can be put down. */
    void onMapChanged() {
        box = null;
        layer = NO_GROUND;
        ground = Math.max(0, editor.busiestLayer(gid -> true));
        countKey = "";
        ghostsOf = null;
    }

    boolean hasBox() { return box != null; }
    boolean isPasting() { return pasting != null; }
    boolean canPaste() { return clipboard != null; }
    boolean isIn(int wx, int wy) { return box != null && box.contains(wx, wy); }

    void select(Rect r) {
        box = r;
        pasting = null;
    }

    /** Esc: first the copy at the mouse, then the box. False if there was neither. */
    boolean letGo() {
        if (pasting != null) pasting = null;
        else if (box != null) box = null;
        else return false;
        return true;
    }

    // ── What it takes ────────────────────────────────────────────────────────

    String layerName() { return layer == ALL ? "All" : layer == NO_GROUND ? "No ground" : gp.tileM.layerNames.get(layer); }

    void stepLayer(int dir) { layer = Math.floorMod(layer + 2 + dir, gp.tileM.layerNames.size() + 2) - 2; }

    void workOn(int l) { layer = layer == l ? NO_GROUND : l; }
    int layer() { return Math.max(-1, layer); }

    /** Hidden and locked layers are never touched. */
    private List<Integer> layers() {
        List<Integer> out = new ArrayList<>();
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            if ((layer == l || layer == ALL || layer == NO_GROUND && l != ground) && editor.layers.isUsable(l)) out.add(l);
        }
        return out;
    }

    // A layer may be shifted: its cell is the one that is seen here.
    private int col(int l, int worldX) { return Math.round((worldX - editor.layerShiftX(l)) / (float) gp.tileSize); }
    private int row(int l, int worldY) { return Math.round((worldY - editor.layerShiftY(l)) / (float) gp.tileSize); }

    /** Where its object element is. Plants stand on their tile's corner, whatever the file says. */
    private int[] base(MapEditor.Placed p) {
        if ("InteractiveTiles".equals(p.group) && p.live != null) return new int[] { p.live.worldX, p.live.worldY };
        return new int[] { editor.toWorld(p.block, "x"), editor.toWorld(p.block, "y") };
    }

    private int worldSize(String block, String side) {
        double size = TmxPatcher.number(block, side) * editor.mapScale();
        return size > 0 ? (int) size : gp.tileSize;
    }

    private int[] middle(String block, int x, int y) { return new int[] { x + worldSize(block, "width") / 2, y + worldSize(block, "height") / 2 }; }

    private List<MapEditor.Placed> thingsIn() {
        List<MapEditor.Placed> out = new ArrayList<>();
        if (things) for (MapEditor.Placed p : editor.objects) {
            int[] at = base(p), m = middle(p.block, at[0], at[1]);
            if (box.contains(m[0], m[1])) out.add(p);
        }
        return out;
    }

    private List<MapEditor.Wall> wallsIn() {
        List<MapEditor.Wall> out = new ArrayList<>();
        if (walls) for (MapEditor.Wall w : editor.walls) {
            if (w.shapes.isEmpty()) continue;
            int x0 = Integer.MAX_VALUE, y0 = x0, x1 = Integer.MIN_VALUE, y1 = x1;
            for (gfx.geom.Shape s : w.shapes) {
                Rect r = s.getBounds();
                x0 = Math.min(x0, r.x);
                y0 = Math.min(y0, r.y);
                x1 = Math.max(x1, r.x + r.width);
                y1 = Math.max(y1, r.y + r.height);
            }
            if (box.contains((x0 + x1) / 2, (y0 + y1) / 2)) out.add(w);
        }
        return out;
    }

    /** What is in the box, in words. */
    String says() {
        if (pasting != null) return pasting.says();
        if (box == null) return null;
        String key = box + "" + layer + tiles + things + walls + gp.ticks() / 15;
        if (!key.equals(countKey)) {
            countKey = key;
            counted = copy().says();
        }
        return counted;
    }

    private Clip copy() {
        int ts = gp.tileSize;
        Clip c = new Clip(box.width / ts, box.height / ts);
        if (tiles) for (int l : layers()) {
            long[] cells = new long[c.w * c.h];
            boolean any = false;
            int left = col(l, box.x), top = row(l, box.y);
            for (int i = 0; i < cells.length; i++) {
                int col = left + i % c.w, row = top + i / c.w;
                long raw = editor.inMap(col, row) ? gp.tileM.getRawGid(l, col, row) : 0;
                if (raw != 0) any |= (cells[i] = c.code(gp.tileM, raw)) != 0;
            }
            if (any) c.layers.add(new Clip.Layer(gp.tileM.layerNames.get(l), l, cells));
        }
        for (MapEditor.Placed p : thingsIn()) {
            int[] at = base(p);
            c.things.add(new Clip.Thing(p.type, p.value, p.block, at[0] - box.x, at[1] - box.y));
        }
        double k = editor.mapScale();
        for (MapEditor.Wall w : wallsIn()) c.walls.add(new Clip.Wall(w.block,
            TmxPatcher.number(w.block, "x") * k + gp.tileM.getMapOffsetPixelsX() - box.x,
            TmxPatcher.number(w.block, "y") * k + gp.tileM.getMapOffsetPixelsY() - box.y));
        return c;
    }

    /** Take away everything {@link #copy} finds. */
    private void takeOut(MapEditor.Edit e) {
        int ts = gp.tileSize;
        if (tiles) for (int l : layers()) {
            int left = col(l, box.x), top = row(l, box.y);
            for (int c = left; c < left + box.width / ts; c++) for (int r = top; r < top + box.height / ts; r++) editor.change(e, l, c, r, 0);
        }
        for (MapEditor.Placed p : thingsIn()) editor.remove(e, p);
        for (MapEditor.Wall w : wallsIn()) {
            editor.walls.remove(w);
            e.wallsRemoved.add(w);
        }
    }

    // ── Putting down ─────────────────────────────────────────────────────────

    /**
     * Put a copy on the map with its corner at this place.
     *
     * @param same it was only moved: everything keeps its number, signal and name
     * @return what did not work, in words, or ""
     */
    private String put(MapEditor.Edit e, Clip c, int x0, int y0, boolean same) {
        int ts = gp.tileSize, lost = 0, shut = 0, full = 0;
        for (Clip.Layer from : c.layers) {
            long[] raw = new long[from.cells().length];
            for (int i = 0; i < raw.length; i++) {
                raw[i] = c.raw(gp.tileM, from.cells()[i]);
                if (raw[i] == 0 && from.cells()[i] != 0) lost++;
            }
            int l = home(from, raw, c.layers.size() == 1);
            for (int i = 0; i < raw.length; i++) {
                if (raw[i] == 0) continue;
                if (editor.layers.isUsable(l)) editor.change(e, l, col(l, x0) + i % c.w, row(l, y0) + i / c.w, raw[i]);
                else shut++;
            }
        }
        Map<String, String> signals = same ? Map.of() : newSignals(c);
        for (Clip.Thing t : c.things) {
            int x = x0 + t.x(), y = y0 + t.y();
            int[] m = middle(t.block(), x, y);
            if (!editor.inMap(Math.floorDiv(m[0], ts), Math.floorDiv(m[1], ts))) continue;
            String b = TmxPatcher.at(t.block(), editor.toMap(x), editor.toMap(y));
            if (!same) {
                b = TmxPatcher.copied(b);
                String signal = signals.get(Things.signalOf(t.type(), b));
                if (signal != null) b = TmxPatcher.withProperty(b, Things.signalKey(t.type()), null, signal);
                if ("SpawnPoint".equals(t.type())) {
                    String name = Things.spotName(b);
                    b = TmxPatcher.withProperty(b, "id", null, editor.freeSpotName(name.isEmpty() ? "spot" : name));
                }
                if ("IT_PaintingPiece".equals(t.type())) b = editor.withStart(t.type(), b);
            }
            MapEditor.Placed p = b == null ? null : new MapEditor.Placed(b, t.type(), t.value());
            if (p == null || !editor.place(e, p)) full++;
        }
        double k = editor.mapScale();
        for (Clip.Wall w : c.walls) {
            double x = (x0 + w.x() - gp.tileM.getMapOffsetPixelsX()) / k, y = (y0 + w.y() - gp.tileM.getMapOffsetPixelsY()) / k;
            String b = TmxPatcher.at(w.block(), x, y);
            try {
                MapEditor.Wall made = new MapEditor.Wall(same ? b : TmxPatcher.copied(b));
                editor.walls.add(made);
                e.wallsAdded.add(made);
            } catch (java.io.IOException bad) {
                full++;
            }
        }
        List<String> out = new ArrayList<>();
        if (lost > 0) out.add(Clip.says(lost, 0, 0) + " left out: tileset not in this map");
        if (shut > 0) out.add(Clip.says(shut, 0, 0) + " left out: layer hidden or locked");
        if (full > 0) out.add(Clip.says(0, full, 0) + " left out: no room for more");
        if (!signals.isEmpty() && out.isEmpty()) out.add("This puzzle now has signal " + String.join(", ", signals.values()));
        return String.join(". ", out);
    }

    /** The layer of the same name, else where these tiles are used here already, else one as high up. */
    private int home(Clip.Layer from, long[] raw, boolean alone) {
        List<String> names = gp.tileM.layerNames;
        if (alone && layer >= 0) return layer;
        if (from.index() < names.size() && names.get(from.index()).equals(from.name())) return from.index();
        if (names.contains(from.name())) return names.indexOf(from.name());
        Set<Integer> gids = new java.util.HashSet<>();
        for (long r : raw) if (r != 0) gids.add((int) (r & ~TileManager.GID_FLIP_ALL));
        int l = gids.isEmpty() ? -1 : editor.busiestLayer(gids::contains);
        return l >= 0 ? l : Math.min(from.index(), names.size() - 1);
    }

    /** A whole puzzle (something that sends and something that waits) gets a signal of its own, so that two are never mixed. */
    private Map<String, String> newSignals(Clip c) {
        Set<String> sent = new java.util.TreeSet<>(), heard = new java.util.TreeSet<>(), used = editor.signalsHere();
        for (Clip.Thing t : c.things) (Things.sendsSignal(t.type()) ? sent : heard).add(Things.signalOf(t.type(), t.block()));
        sent.retainAll(heard);
        sent.remove("");
        sent.removeAll(main.QuestManager.signalsFor(gp.mapManager.currentMapId)); // a quest waits for exactly these
        Map<String, String> out = new HashMap<>();
        for (String s : sent) {
            if (!used.contains(s)) continue;
            int n = 1;
            while (used.contains("" + n) || sent.contains("" + n)) n++;
            used.add("" + n);
            out.put(s, "" + n);
        }
        return out;
    }

    // ── What the keys and buttons do ─────────────────────────────────────────

    /** What is in the box now; null, and a word about it, if that is nothing. */
    private Clip taken() {
        Clip c = box == null ? null : copy();
        if (c != null && !c.isEmpty()) return c;
        editor.say(box == null ? "Drag a box first (key B)" : "There is nothing in the box");
        return null;
    }

    void copyBox() {
        Clip c = taken();
        if (c == null) return;
        clipboard = c;
        editor.say("Copied " + c.says() + ". Ctrl+V puts it down");
    }

    void cut() {
        Clip c = delete();
        if (c == null) return;
        clipboard = c;
        editor.say("Cut " + c.says() + ". Ctrl+V puts it down");
    }

    Clip delete() {
        Clip c = taken();
        if (c == null) return null;
        MapEditor.Edit e = new MapEditor.Edit();
        takeOut(e);
        editor.finish(e);
        editor.say("Removed " + c.says());
        return c;
    }

    void paste() {
        if (clipboard == null) editor.say("Nothing copied yet");
        else hang(clipboard);
    }

    void hang(Clip c) {
        clipboard = pasting = c;
        editor.say("Click where it should go. X turns it");
    }

    /** The copy for keeping: what hangs at the mouse, else what is in the box. */
    Clip toKeep() { return pasting != null ? pasting : taken(); }

    void turn() {
        if (pasting != null) {
            clipboard = pasting = turned(pasting);
            return;
        }
        Clip c = taken();
        if (c == null) return;
        MapEditor.Edit e = new MapEditor.Edit();
        takeOut(e);
        String wrong = put(e, turned(c), box.x, box.y, true);
        editor.finish(e);
        editor.say(wrong.isEmpty() ? "Turned " + c.says() : wrong);
    }

    private Clip turned(Clip c) {
        int ts = gp.tileSize;
        return c.turned(ts, editor.mapScale(), code -> {
            tile.Tile t = gp.tileM.getTileByGID((int) (c.raw(gp.tileM, code) & ~TileManager.GID_FLIP_ALL));
            return t == null || t.image == null ? 1 : Math.max(1, t.image.getWidth() / ts);
        });
    }

    /** The corner of the copy that hangs with its middle at the mouse. */
    private int[] corner(int wx, int wy) {
        int ts = gp.tileSize;
        return new int[] { (Math.floorDiv(wx, ts) - (pasting.w - 1) / 2) * ts, (Math.floorDiv(wy, ts) - (pasting.h - 1) / 2) * ts };
    }

    void putDown(int wx, int wy) {
        int[] at = corner(wx, wy);
        MapEditor.Edit e = new MapEditor.Edit();
        String wrong = put(e, pasting, at[0], at[1], false);
        boolean any = !e.isEmpty();
        editor.finish(e);
        editor.say(!wrong.isEmpty() ? wrong : any ? "Put down " + pasting.says() : "Nothing of it fits here");
    }

    /** Where the box is after a drag this long: whole tiles, and inside the map. */
    private Rect dragged(int dx, int dy) {
        int ts = gp.tileSize;
        int x = EditorPanel.clamp(box.x + Math.round(dx / (float) ts) * ts, 0, gp.tileM.currentMapCols * ts - box.width);
        int y = EditorPanel.clamp(box.y + Math.round(dy / (float) ts) * ts, 0, gp.tileM.currentMapRows * ts - box.height);
        return new Rect(x, y, box.width, box.height);
    }

    void moveBy(MapEditor.Edit e, int dx, int dy) {
        Rect to = dragged(dx, dy);
        if (to.x == box.x && to.y == box.y) return;
        Clip c = taken();
        if (c == null) return;
        takeOut(e);
        String wrong = put(e, c, to.x, to.y, true);
        box = to;
        editor.say(wrong.isEmpty() ? "Moved " + c.says() : wrong);
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    /** The box, and what hangs at the mouse. drag: how far the box is being dragged; null if it is not. */
    void draw(GdxRenderer g2, int wx, int wy, boolean mouseOnMap, int[] drag) {
        if (box != null) {
            g2.setColor(FILL);
            g2.fillRect(editor.sx(box.x), editor.sy(box.y), box.width, box.height);
            editor.frame(g2, box, LINE);
        }
        if (drag == null) moving = null;
        else {
            if (moving == null) moving = copy();
            Rect to = dragged(drag[0], drag[1]);
            if (to.x != box.x || to.y != box.y) preview(g2, moving, to.x, to.y);
        }
        if (pasting != null && mouseOnMap) {
            int[] at = corner(wx, wy);
            preview(g2, pasting, at[0], at[1]);
        }
    }

    private void preview(GdxRenderer g2, Clip c, int x, int y) {
        g2.setAlpha(0.65f);
        drawClip(g2, c, editor.sx(x), editor.sy(y), false);
        g2.setAlpha(1f);
        editor.frame(g2, new Rect(x, y, c.w * gp.tileSize, c.h * gp.tileSize), PixelUi.GOLD);
    }

    /** A copy with the alpha that is set. For a picture: everything at once, and only what the game shows. */
    void drawClip(GdxRenderer g2, Clip c, int x, int y, boolean picture) {
        int ts = gp.tileSize;
        float alpha = g2.getAlpha();
        for (Clip.Layer l : c.layers) for (int i = 0; i < l.cells().length; i++) {
            long raw = c.raw(gp.tileM, l.cells()[i]);
            tile.Tile t = raw == 0 ? null : gp.tileM.getTileByGID((int) (raw & ~TileManager.GID_FLIP_ALL));
            if (t == null || t.image == null) continue;
            int tx = x + i % c.w * ts, ty = y + i / c.w * ts - t.drawOffsetY;
            if ((raw & TileManager.GID_FLIP_ALL) == 0) g2.drawImage(t.image, tx, ty);
            else g2.drawTileFlipped(t.image, tx, ty, t.image.getWidth(), t.image.getHeight(),
                (raw & TileManager.GID_FLIP_H) != 0, (raw & TileManager.GID_FLIP_V) != 0, (raw & TileManager.GID_FLIP_D) != 0);
        }
        makeGhosts(c, picture);
        Integer[] order = new Integer[ghosts.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, java.util.Comparator.comparingInt(i -> c.things.get(i).y()));
        int left = editor.sx(0), top = editor.sy(0);
        for (int i : order) {
            Entity e = ghosts.get(i);
            Clip.Thing t = c.things.get(i);
            if (e == null) {
                if (!picture) editor.frame(g2, new Rect(x - left + t.x(), y - top + t.y(), worldSize(t.block(), "width"), worldSize(t.block(), "height")), LINE);
                continue;
            }
            e.worldX = x - left + t.x() + ghostOffsets.get(i)[0];
            e.worldY = y - top + t.y() + ghostOffsets.get(i)[1];
            g2.setAlpha(alpha);
            e.draw(g2);
        }
        g2.setAlpha(alpha);
        if (picture) return;
        g2.setColor(WALL);
        for (Clip.Wall w : c.walls) {
            if (TmxPatcher.number(w.block(), "width") <= 0 || TmxPatcher.number(w.block(), "rotation") != 0) continue;
            g2.fillRect(x + (int) w.x(), y + (int) w.y(), worldSize(w.block(), "width"), worldSize(w.block(), "height"));
        }
    }

    private void makeGhosts(Clip c, boolean all) {
        if (ghostsOf != c) {
            ghostsOf = c;
            ghosts.clear();
            ghostOffsets.clear();
        }
        long until = System.nanoTime() + 4_000_000;
        while (ghosts.size() < c.things.size() && (all || System.nanoTime() < until)) {
            Clip.Thing t = c.things.get(ghosts.size());
            String group = Things.groupOf(t.type());
            Entity made = "Events".equals(group) ? null : editor.build(group, TmxPatcher.at(t.block(), 0, 0));
            ghosts.add(made);
            ghostOffsets.add(made == null ? new int[2] : new int[] { made.worldX, made.worldY });
        }
    }
}
