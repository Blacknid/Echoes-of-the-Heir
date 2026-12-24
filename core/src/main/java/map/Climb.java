package map;

import java.util.HashMap;
import java.util.Map;

import entity.Entity;
import main.GamePanel;
import tile.TileManager;

/**
 * Where one goes up and down a rock: vines and steps, known by their tiles ({@code stairs} in {@code res/data/cliffs.json}), no matter
 * whether they were placed by hand or with the Cliffs tool; and the ladders of high bridges.
 */
public final class Climb {

    public static final int NONE = 0, STEPS = 1, VINES = 2, LADDER = 3;

    private final GamePanel gp;
    private final Map<Integer, int[]> tiles = new HashMap<>(); // of the map: {STEPS or VINES, from, to}, in parts of a hundred of the tile
    private final java.util.Set<Integer> feet = new java.util.HashSet<>(), below = new java.util.HashSet<>(); // the lowest ones; leaves on the ground before them
    private Object of;

    public Climb(GamePanel gp) { this.gp = gp; }

    private Map<Integer, int[]> tiles() {
        Object sheets = gp.tileM.getTilesets().isEmpty() ? null : gp.tileM.getTilesets().get(0);
        if (sheets == of) return tiles;
        of = sheets;
        tiles.clear();
        feet.clear();
        below.clear();
        for (Cliffs.Look look : Cliffs.looks()) for (Cliffs.Way way : look.ways()) for (TileManager.Tileset s : gp.tileM.getTilesets()) {
            if (!s.source().endsWith(way.sheet())) continue;
            int kind = way.name().equalsIgnoreCase("vines") ? VINES : STEPS;
            way.tiles().forEach((place, those) -> {
                if (place.equals("below")) for (int[] at : those) below.add(s.firstGID() + at[1] * s.columns() + at[0]);
                if (place.equals("below")) return;
                if (place.equals("foot")) for (int[] at : those) feet.add(s.firstGID() + at[1] * s.columns() + at[0]);
                int[] is = { kind, place.equals("top") ? 45 : 0, place.equals("foot") ? 60 : 100 };
                for (int[] at : those) tiles.put(s.firstGID() + at[1] * s.columns() + at[0], is);
            });
        }
        return tiles;
    }

    /** STEPS, VINES or NONE: what this tile is. */
    public int kindOf(int gid) {
        int[] is = tiles().get(gid);
        return is == null ? NONE : is[0];
    }
    /** Its lowest tile. */
    public boolean isFoot(int gid) { return !tiles().isEmpty() && feet.contains(gid); }
    /** Leaves that lie on the ground before it. */
    public boolean kindBelow(int gid) { return gid != 0 && !tiles().isEmpty() && below.contains(gid); }

    /** STEPS or VINES if they are at this place of the world, else NONE. */
    public int at(int x, int y) {
        int tile = tileAt(x, y);
        return tile == 0 ? NONE : tiles.get(tile)[0];
    }

    /** The tile of the vines or steps here, or 0. */
    public int tileAt(int x, int y) {
        Map<Integer, int[]> known = tiles();
        if (known.isEmpty() || x < 0 || y < 0) return 0;
        int t = gp.tileSize, col = x / t, row = y / t, deep = y % t * 100 / t;
        if (col >= gp.tileM.currentMapCols || row >= gp.tileM.currentMapRows) return 0;
        for (int l = gp.tileM.mapLayers.size() - 1; l >= 0; l--) {
            int gid = gp.tileM.mapLayers.get(l)[col][row];
            int[] is = gid == 0 ? null : known.get(gid);
            if (is != null) return deep >= is[1] && deep < is[2] ? gid : 0;
        }
        return 0;
    }

    /** What somebody is climbing on. */
    public int of(Entity e) {
        Decks decks = gp.eHandler.secrets.decks;
        if (!decks.isEmpty()) {
            if (decks.isClimbing(e)) return LADDER;
            if (decks.on(e) != null) return NONE;
        }
        return at(e.worldX + e.solidArea.x + e.solidArea.width / 2, e.worldY + e.solidArea.y + e.solidArea.height / 2);
    }

    /** Where somebody who climbs looks: at the rock behind it, or to the side at a rope. */
    public int facing(Entity e) {
        DeckEnd end = gp.eHandler.secrets.decks.isEmpty() ? null : gp.eHandler.secrets.decks.rungs(e);
        int side = end == null ? 0 : end.facing();
        return side == 0 ? Entity.DIR_UP : side > 0 ? Entity.DIR_RIGHT : Entity.DIR_LEFT;
    }

    /** How far below the middle of their feet it ends, and how far up they are: {pixels, hundredths of the way}. Null if it is only a step. */
    public int[] height(Entity e) {
        int x = e.worldX + e.solidArea.x + e.solidArea.width / 2, y = e.worldY + e.solidArea.y + e.solidArea.height / 2, top = y, foot = y;
        DeckEnd end = gp.eHandler.secrets.decks.isEmpty() ? null : gp.eHandler.secrets.decks.rungs(e);
        if (end != null) {
            int[] span = end.span();
            if (span == null) return null;
            top = span[0];
            foot = span[1];
        } else {
            for (int i = 0; i < 100 && at(x, foot) != NONE; i++) foot += 8;
            for (int i = 0; i < 100 && at(x, top) != NONE; i++) top -= 8;
        }
        if (foot - top < 8) return null;
        return new int[] { Math.max(0, foot - y), Math.max(0, Math.min(100, (foot - y) * 100 / (foot - top))) };
    }

    /** Hands and feet are needed for it. */
    public static boolean isHold(int kind) { return kind >= VINES; }

    /** How fast others are on it. */
    public static double pace(int kind) { return kind == NONE ? 1 : kind == STEPS ? 0.8 : 0.5; }
}
