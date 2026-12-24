package map;

import java.util.List;

import entity.Entity;
import entity.Player;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import ui.PaintWipe;

/**
 * The way from one map to the next. The Heir walks out by themselves while the picture is covered, the next
 * map is built behind that, and they walk in from the exit that leads back to the place to arrive at. That
 * place is where the game counts them to be the whole time: for saving, and for beginning again after dying.
 */
public final class Passage {

    /** How a way looks: a road is painted over, the others get dark in their own manner. */
    public enum Look { ROAD, HOUSE, CAVE, STAIRS, FALL }

    private enum Part { NONE, OUT, IN, REST }

    private static final int HOLD = 3, MUSIC = 70;
    private static final int[] OUT = { 34, 38, 34, 30, 30 }, IN = { 32, 28, 58, 26, 44 }; // ticks, for each look
    private static final double WALK = 1.6;    // tiles
    private static final int DROP = 20;        // ticks from above until they land
    private static final int THROUGH = 44;     // so far into a door or a cave, whatever the walls say

    private final GamePanel gp;
    private final PaintWipe wipe;
    private Part part = Part.NONE;
    private Look look = Look.ROAD;
    private WorldGuide.Exit exit;              // the one they leave by, or null
    private int t, dir, left;                  // left: pixels still to walk
    private int homeX, homeY;                  // where they really are
    private boolean walks, moved, fades, toDark, fromDark;
    private int musicIn;
    private boolean rain;
    /** Where a door says that one looks on arrival, or -1. */
    private int faces = -1;

    public Passage(GamePanel gp) {
        this.gp = gp;
        wipe = new PaintWipe(gp);
    }

    /** Nothing else is going on. */
    public boolean isOn() { return part == Part.OUT || part == Part.IN; }
    public boolean isArriving() { return part == Part.IN; }

    /** Ticks since they fell into a pit that leads here, or 0. */
    public int fallTick() { return part == Part.OUT && look == Look.FALL ? Math.max(1, t) : 0; }
    public int fallEdge() { return exit == null ? homeY + gp.tileSize : exit.box().y + exit.box().height; }

    /** They come from above: so many pixels to go. */
    public int fallsFrom() {
        if (part != Part.IN || look != Look.FALL || t >= HOLD + DROP) return 0;
        float k = Math.max(0, t - HOLD) / (float) DROP;
        return Math.round((1 - k * k) * gp.tileSize * 5 / 4f) * 4;
    }

    int homeX() { return homeX; }
    int homeY() { return homeY; }

    private Player hero() { return gp.player; }

    // ── Out ──────────────────────────────────────────────────────────────────

    /** @param by the exit they take; null: they are carried off, as after a boss */
    void begin(String to, WorldGuide.Exit by) {
        finish();
        exit = by;
        faces = by == null ? -1 : by.faces();
        rain = gp.eManager.isRainy() && !gp.worldGuide.isIndoors(gp.mapManager.currentMapId);
        String here = gp.mapManager.currentMapId;
        look = by == null ? Look.ROAD : look(here, to, by);
        toDark = isDark(to);
        fromDark = isDark(here);
        part = Part.OUT;
        t = 0;
        homeX = hero().worldX;
        homeY = hero().worldY;
        dir = by == null ? hero().direction : by.door() ? side(by.x() - hero().getCenterX(), by.y() - (homeY + gp.tileSize * 3 / 4)) : hero().wayGone();
        walks = by != null && look != Look.FALL;
        left = (int) (WALK * gp.tileSize);
        if (by != null && by.looks().equals("hole") && dir == Entity.DIR_UP) left = Math.max(0, Math.min(left, hero().ground().y - by.box().y - gp.tileSize / 2)); // not out of the top of it
        lock();
        hero().standReady();
        int song = gp.worldGuide.song(to);
        fades = song >= 0 && song != gp.audio.playing();
        musicIn = 0;
        wipe.colours(to, gp.worldGuide.ambience(to));
        if (look == Look.HOUSE) gp.playSE(audio.SFX.DOOR, 0.9f, 1f);
        gp.gameState = GamePanel.transitionState;
    }

    private void lock() {
        gp.cameraWorldX = homeX;
        gp.cameraWorldY = homeY;
        gp.cameraLocked = true;
    }

    /** Each tick, in every state. */
    public void update() {
        if (musicIn > 0) gp.audio.hushMusic(1f - --musicIn / (float) MUSIC);
        if (part == Part.NONE) return;
        if (isOn() && gp.gameState != GamePanel.transitionState) { // something else took over
            finish();
            return;
        }
        t++;
        switch (part) {
            case OUT -> {
                if (look == Look.FALL) slides();
                else if (look != Look.HOUSE || t > 9) walk(hero().goingSpeed(), true);
                if (fades) gp.audio.hushMusic(Math.max(0f, 1f - t / (float) (out() - 2)));
                sound();
                if (t <= out()) break;
                String from = gp.mapManager.currentMapId;
                gp.mapManager.changeMap();
                arrive(from);
            }
            case IN -> {
                if (t > HOLD) walk(hero().goingSpeed(), false);
                sound();
                if (look == Look.FALL && t == HOLD + DROP) lands();
                if (t > HOLD + (look == Look.FALL ? DROP + 8 : 12) && left <= 0) release();
            }
            default -> { if (t > HOLD + in()) part = Part.NONE; }
        }
    }

    private int out() { return OUT[look.ordinal()]; }
    private int in() { return IN[look.ordinal()]; }

    private void sound() {
        if (look == Look.ROAD && (part == Part.OUT ? t < 26 : t > HOLD && t < 20) && t % 8 == 2)
            gp.playSE(audio.SFX.BRUSH, part == Part.OUT ? 0.5f : 0.3f, 0.8f + 0.12f * (t / 8 * 3 % 5));
        if (look == Look.STAIRS && part == Part.OUT && t % 9 == 4) gp.ambience.step(hero().getCenterX(), hero().worldY + gp.tileSize - 6, false, 1.4f);
    }

    /** Some key that is not for walking. */
    public void hurry() { if (part == Part.IN && t > HOLD) t += 6; }

    /** To the middle of the pit, while they fall. */
    private void slides() {
        Rect b = exit.box(), f = hero().ground();
        if (t == 1) gp.playSE(audio.SFX.SWING_HEAVY, 0.7f, 0.5f);
        if (t > 8) return;
        hero().worldX += (b.x + b.width / 2 - f.x - f.width / 2) / (9 - t);
        hero().worldY += (b.y + b.height * 5 / 8 - f.y - f.height / 2) / (9 - t);
    }

    private void lands() {
        int foot = homeY + gp.tileSize - 6;
        entity.Bits.dust(gp, hero().getCenterX() - 12, foot, 6);
        entity.Bits.dust(gp, hero().getCenterX() + 12, foot, 6);
        gp.playSE(audio.SFX.THUD, 0.9f, 0.9f);
        gp.screenShake.shakeMedium();
    }

    // ── In ───────────────────────────────────────────────────────────────────

    private void arrive(String from) {
        part = Part.IN;
        t = 0;
        homeX = hero().worldX;
        homeY = hero().worldY;
        lock();
        WorldGuide.Exit back = walks ? nearest(from) : null;
        if (back != null) dir = opposite(sideOf(back));
        else if (faces >= 0) dir = faces;
        int far = 0, most = walks ? (int) (WALK * gp.tileSize) : 0, step = 4;
        while (far < most && isFree(homeX - dx(dir) * (far + step), homeY - dy(dir) * (far + step), back != null && far < THROUGH && look != Look.ROAD)) far += step;
        left = far;
        hero().worldX = homeX - dx(dir) * far;
        hero().worldY = homeY - dy(dir) * far;
        hero().standReady();
        hero().direction = dir;
        gp.eHandler.arrived();
        gp.exitSense.forget();
        gp.traces.arrive(gp.worldGuide.ambience(from), rain);
        if (look == Look.ROAD || look == Look.CAVE || look == Look.FALL) gp.ui.arrivedAt(gp.worldGuide.name(gp.mapManager.currentMapId));
        if (fades) musicIn = MUSIC;
        gp.viewChanged();
    }

    /** The exit back that is close by, or null. */
    private WorldGuide.Exit nearest(String map) {
        WorldGuide.Exit best = null;
        double least = 6 * gp.tileSize;
        for (WorldGuide.Exit e : gp.worldGuide.exits()) {
            double far = Math.hypot(e.x() - homeX - gp.tileSize / 2, e.y() - homeY - gp.tileSize / 2);
            if (e.map().equals(map) && far < least) {
                least = far;
                best = e;
            }
        }
        return best;
    }

    /** On which side of the arriving Heir that exit is. */
    private int sideOf(WorldGuide.Exit e) {
        int x = homeX + gp.tileSize / 2, y = homeY + gp.tileSize * 3 / 4;
        Rect b = e.box();
        int nx = Math.max(b.x, Math.min(b.x + b.width, x)) - x, ny = Math.max(b.y, Math.min(b.y + b.height, y)) - y;
        return Math.abs(nx) + Math.abs(ny) < 6 ? side(e.x() - x, e.y() - y) : side(nx, ny);
    }

    private static int side(int x, int y) { return Math.abs(x) > Math.abs(y) ? x < 0 ? Entity.DIR_LEFT : Entity.DIR_RIGHT : y <= 0 ? Entity.DIR_UP : Entity.DIR_DOWN; }
    private static int opposite(int d) { return d == Entity.DIR_UP ? Entity.DIR_DOWN : d == Entity.DIR_DOWN ? Entity.DIR_UP : d == Entity.DIR_LEFT ? Entity.DIR_RIGHT : Entity.DIR_LEFT; }
    static int dx(int d) { return d == Entity.DIR_LEFT ? -1 : d == Entity.DIR_RIGHT ? 1 : 0; }
    static int dy(int d) { return d == Entity.DIR_UP ? -1 : d == Entity.DIR_DOWN ? 1 : 0; }

    /** One step, as far as there is room. */
    private void walk(int speed, boolean out) {
        int go = Math.min(speed, left);
        if (walks && go > 0) {
            int x = hero().worldX + dx(dir) * go, y = hero().worldY + dy(dir) * go;
            int gone = Math.abs(x - homeX) + Math.abs(y - homeY);
            if (!out || isFree(x, y, look != Look.ROAD && gone < THROUGH)) {
                hero().worldX = x;
                hero().worldY = y;
                left -= go;
                moved = true;
                hero().walkOn(dir);
                return;
            }
            left = 0;
        }
        moved = false;
        hero().tickIdleWhileMenuOpen();
    }

    private boolean isFree(int x, int y, boolean through) {
        Rect a = hero().solidArea, feet = new Rect(x + a.x, y + a.y, a.width, a.height);
        int w = gp.tileM.currentMapCols * gp.tileSize, h = gp.tileM.currentMapRows * gp.tileSize;
        boolean outside = feet.x < 8 || feet.y < 8 || feet.x + feet.width > w - 8 || feet.y + feet.height > h - 8;
        if (through || outside) return true;
        return !gp.cChecker.hitsWall(hero(), feet, true) && !gp.eHandler.isInWaterZone(feet.x, feet.y, feet.width, feet.height) && !gp.cChecker.isSolidAt(hero(), x, y);
    }

    /** They may walk where they like again; what is left of the paint goes while they do. */
    private void release() {
        hero().worldX = homeX;
        hero().worldY = homeY;
        gp.cameraLocked = false;
        part = Part.REST;
        gp.gameState = GamePanel.playState;
        if (moved) hero().keepGoing();
        if (faces >= 0) hero().direction = faces;
    }

    /** At once: they are where they should be, and nothing covers the picture. */
    public void finish() {
        if (isOn()) {
            hero().worldX = homeX;
            hero().worldY = homeY;
            gp.cameraLocked = false;
            gp.viewChanged();
            if (gp.gameState == GamePanel.transitionState) gp.gameState = GamePanel.playState;
        }
        if (part != Part.NONE || musicIn > 0) gp.audio.hushMusic(1f);
        part = Part.NONE;
        musicIn = 0;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    /** What the map says about this exit, or what fits the two places. */
    Look look(String from, String to, WorldGuide.Exit by) {
        if (by.looks().equals("hole")) return Look.CAVE;
        if (by.looks().equals("fall")) return Look.FALL;
        for (Look l : Look.values()) if (l.name().equalsIgnoreCase(by.looks())) return l;
        boolean in = gp.worldGuide.isIndoors(to), out = gp.worldGuide.isIndoors(from);
        if (in && out) return Look.STAIRS;
        if (in || out) return Look.HOUSE;
        if (isDark(from) || isDark(to)) return Look.CAVE;
        return by.door() ? Look.HOUSE : Look.ROAD;
    }

    boolean isDark(String map) {
        String a = gp.worldGuide.ambience(map);
        return a != null && (a.contains("cave") || a.contains("lush") || a.contains("dungeon"));
    }

    /** How light the Heir is: they get dark in a door or a cave. */
    public float heroShade() {
        if (!isOn() || look == Look.ROAD || look == Look.FALL) return gp.exitSense.heroShade();
        int gone = (int) (Math.abs(hero().worldX - homeX) + Math.abs(hero().worldY - homeY));
        boolean dark = part == Part.OUT ? look == Look.CAVE ? toDark || !fromDark : gp.worldGuide.isIndoors(gp.mapManager.nextMapId) || look == Look.STAIRS
                : look == Look.CAVE ? fromDark && !toDark : look == Look.HOUSE && !gp.worldGuide.isIndoors(gp.mapManager.currentMapId);
        return dark ? Math.max(0.12f, Math.min(1f, 1.5f - gone / (0.8f * gp.tileSize))) : 1f;
    }

    public void draw(GdxRenderer g2) {
        if (part == Part.NONE) return;
        float k = part == Part.OUT ? Math.min(1f, t / (float) out()) : Math.max(0f, 1f - (t - HOLD) / (float) in());
        if (part != Part.OUT && t <= HOLD) k = 1f;
        int x = hero().getCenterX() - gp.getCamWorldX() + hero().screenX, y = hero().getCenterY() - gp.getCamWorldY() + hero().screenY;
        switch (look) {
            case ROAD -> wipe.strokes(g2, dir, k, part == Part.OUT);
            case HOUSE -> {
                if (part == Part.OUT) k = Math.max(0f, (t - 10) / (out() - 11f));
                wipe.circle(g2, x, y, Math.min(1f, k));
            }
            case STAIRS -> wipe.circle(g2, x, y, k);
            case FALL -> {
                if (part == Part.OUT) k = Math.max(0f, (t - 12) / (out() - 13f));
                wipe.depth(g2, x, y, Math.min(1f, k), false);
            }
            case CAVE -> wipe.depth(g2, x, y, k, fromDark && !toDark && gp.eManager.nightLevel() < 0.5f);
        }
    }

    /** Behind the Heir, in the world: the doorway they step into. */
    public void drawDoorway(GdxRenderer g2) {
        if (part != Part.OUT || look != Look.HOUSE || exit == null || !exit.door()) return;
        wipe.doorway(g2, exit.x() - gp.getCamWorldX() + hero().screenX, exit.box().y + exit.box().height - gp.getCamWorldY() + hero().screenY, Math.min(1f, t / 9f));
    }
}
