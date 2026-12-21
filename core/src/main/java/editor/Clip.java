package editor;

import java.util.ArrayList;
import java.util.List;

import tile.TileManager;

/**
 * A piece of a map that was copied: its tiles, things and walls, measured from its top left corner. It names tilesets and layers
 * instead of counting them, so that it also fits into another map.
 */
final class Clip {

    /** A layer of it. A cell is the tile's number in its tileset with Tiled's flip bits, and above bit 32 the tileset, from 1; 0 is empty. */
    record Layer(String name, int index, long[] cells) {}
    /** x and y are the corner of its object element, in world pixels. */
    record Thing(String type, String value, String block, int x, int y) {}
    record Wall(String block, double x, double y) {}

    final int w, h;
    final List<String> tilesets = new ArrayList<>();
    final List<Layer> layers = new ArrayList<>();
    final List<Thing> things = new ArrayList<>();
    final List<Wall> walls = new ArrayList<>();

    Clip(int w, int h) {
        this.w = w;
        this.h = h;
    }

    int tiles() {
        int n = 0;
        for (Layer l : layers) for (long c : l.cells) if (c != 0) n++;
        return n;
    }

    boolean isEmpty() { return layers.isEmpty() && things.isEmpty() && walls.isEmpty(); }

    /** What was copied, for a message: "24 tiles, 3 things". */
    String says() { return says(tiles(), things.size(), walls.size()); }

    static String says(int tiles, int things, int walls) {
        List<String> out = new ArrayList<>();
        if (tiles > 0) out.add(tiles + (tiles == 1 ? " tile" : " tiles"));
        if (things > 0) out.add(things + (things == 1 ? " thing" : " things"));
        if (walls > 0) out.add(walls + (walls == 1 ? " wall" : " walls"));
        return out.isEmpty() ? "nothing" : String.join(", ", out);
    }

    /** Add a tile the way the map stores it. */
    long code(TileManager tiles, long raw) {
        int gid = (int) (raw & ~TileManager.GID_FLIP_ALL);
        TileManager.Tileset of = null;
        for (TileManager.Tileset ts : tiles.getTilesets()) if (gid >= ts.firstGID() && gid < ts.firstGID() + ts.tileCount()) of = ts;
        if (of == null) return 0;
        String name = nameOf(tiles, of);
        int at = tilesets.indexOf(name);
        if (at < 0) {
            at = tilesets.size();
            tilesets.add(name);
        }
        return (long) (at + 1) << 32 | raw & TileManager.GID_FLIP_ALL | gid - of.firstGID();
    }

    /** The other way round; 0 if this map does not have its tileset. */
    long raw(TileManager tiles, long code) {
        if (code == 0) return 0;
        String name = tilesets.get((int) (code >> 32) - 1);
        int local = (int) (code & 0x1FFFFFFFL);
        for (TileManager.Tileset ts : tiles.getTilesets())
            if (nameOf(tiles, ts).equals(name) && local < ts.tileCount()) return code & TileManager.GID_FLIP_ALL | ts.firstGID() + local;
        int again = name.indexOf(AGAIN);
        for (TileManager.Tileset ts : tiles.getTilesets()) // the second one of a name, and this map has only one
            if (again > 0 && ts.name().equals(name.substring(0, again)) && local < ts.tileCount()) return code & TileManager.GID_FLIP_ALL | ts.firstGID() + local;
        return 0;
    }

    private static final String AGAIN = " #";

    /** Some maps have two tilesets of the same name. */
    private static String nameOf(TileManager tiles, TileManager.Tileset of) {
        int n = 1;
        for (TileManager.Tileset ts : tiles.getTilesets()) {
            if (ts.firstGID() == of.firstGID()) break;
            if (ts.name().equals(of.name())) n++;
        }
        return n == 1 ? of.name() : of.name() + AGAIN + n;
    }

    /** Left becomes right. ts: a tile in world pixels; scale: world pixels for one of the map file; wide: how many cells the picture of a tile covers. */
    Clip turned(int ts, double scale, java.util.function.LongToIntFunction wide) {
        Clip out = new Clip(w, h);
        out.tilesets.addAll(tilesets);
        for (Layer l : layers) {
            long[] cells = new long[l.cells.length];
            for (int row = 0; row < h; row++) for (int col = 0; col < w; col++) {
                long c = l.cells[row * w + col];
                int to = w - 1 - col - (c == 0 ? 0 : wide.applyAsInt(c) - 1);
                if (c != 0 && to >= 0) cells[row * w + to] = c ^ TileManager.GID_FLIP_H;
            }
            out.layers.add(new Layer(l.name, l.index, cells));
        }
        for (Thing t : things) {
            double size = TmxPatcher.number(t.block, "width") * scale;
            int x = (int) Math.round(w * ts - t.x - (size > 0 ? size : ts));
            String b = t.block;
            for (String key : new String[] { "facing", "direction", "spawnDirection" }) {
                String now = Things.property(b, key);
                if (now.equals("left") || now.equals("right")) b = TmxPatcher.withProperty(b, key, null, now.equals("left") ? "right" : "left");
            }
            String idle = Things.property(b, "idleDirection");
            int d = idle.equals("" + entity.Entity.DIR_LEFT) ? entity.Entity.DIR_RIGHT : idle.equals("" + entity.Entity.DIR_RIGHT) ? entity.Entity.DIR_LEFT : -1;
            if (d >= 0) b = TmxPatcher.withProperty(b, "idleDirection", "int", "" + d);
            out.things.add(new Thing(t.type, t.value, b, x, t.y));
        }
        for (Wall a : walls) {
            // A box starts at its top left corner, which was the right one before; it may stand at an angle.
            double side = a.block.contains("points=\"") ? 0 : TmxPatcher.number(a.block, "width") * scale;
            double turn = Math.toRadians(TmxPatcher.number(a.block, "rotation"));
            out.walls.add(new Wall(TmxPatcher.mirrored(a.block), w * ts - a.x - side * Math.cos(turn), a.y + side * Math.sin(turn)));
        }
        return out;
    }
}
