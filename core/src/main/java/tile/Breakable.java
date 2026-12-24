package tile;

import java.util.HashMap;
import java.util.Map;

import entity.Entity;
import entity.Bits;
import entity.GroundShadow;
import entity.PieceArt;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;

/**
 * Generic destructible prop (crate, barrel, ...) that breaks into pieces in its own colours
 * when hit by a weapon (see entity.PieceArt), and can be pushed by walking against it. One class handles every look: each "kind" is just a
 * sprite path plus an optional debris-particle image, registered in {@link #KINDS} below.
 *
 * To add a new one: put its picture in assets/res/Interactive/Breakable/ and add a line to {@link #KINDS}.
 * A picture of its pieces beside it ("crate_pieces.png", square cells in a row) is used instead of painted ones.
 */
public class Breakable extends interactiveTile {

    /** One entry per look: its picture, what it is made of, how much bigger than in the picture it is, and where in
     *  the picture it is (left, top, right, bottom; the server has no pictures to look at). */
    public record Kind(String spritePath, PieceArt.Kind stuff, float extraScale, int left, int top, int right, int bottom) { }

    public static final Map<String, Kind> KINDS = new HashMap<>();
    static {

        add("crate_dark", "dark_crate", PieceArt.Kind.WOOD, 8, 5, 25, 30);
        add("crate_light", "light_crate", PieceArt.Kind.WOOD, 8, 5, 25, 30);
        add("barrel_dark", "dark_barrel", PieceArt.Kind.WOOD, 0, 0, 16, 23);
        add("barrel_light", "light_barrel", PieceArt.Kind.WOOD, 0, 0, 16, 23);
        add("blue_vase", "blue_vase", PieceArt.Kind.CLAY, 2, 0, 14, 18);
        add("brown_vase", "brown_vase", PieceArt.Kind.CLAY, 2, 0, 14, 18);
    }

    private static void add(String id, String picture, PieceArt.Kind stuff, int left, int top, int right, int bottom) {
        String path = "/res/Interactive/Breakable/" + picture + ".png";
        KINDS.put("small_" + id, new Kind(path, stuff, 1f, left, top, right, bottom));
        KINDS.put("big_" + id, new Kind(path, stuff, 2f, left, top, right, bottom));
    }

    private static final String DEFAULT_KIND = "small_crate_dark";
    private static final Map<String, Sprite> IMAGE_CACHE = new HashMap<>();

    private static final float STANDS_ON = 0.6f;                 // how much of its height, from below, nobody can walk into

    /** Only a charged blow breaks it. */
    public boolean hard;
    /** There is no gold in it. */
    public boolean empty;
    private Sprite sprite;
    private final Kind kind;
    private int homeX, homeY;                                    // where it stood first
    private final Weight weight;
    private float pace, rest;                                    // how fast it slides now, and parts of a pixel
    private int slideX, slideY, pushedAt = -1000;
    private int drawWidth;
    private int drawHeight;

    public Breakable(GamePanel gp, int col, int row) {
        this(gp, col, row, DEFAULT_KIND);
    }

    public Breakable(GamePanel gp, int col, int row, String kindId) {
        super(gp, col, row);
        kind = KINDS.getOrDefault(kindId, KINDS.get(DEFAULT_KIND));
        weight = weigh(kind);
        init(gp);
    }

    /**
 * Places the breakable at an exact pixel position instead of snapping to the tile grid, use
     * this when a crate/barrel needs to sit at an arbitrary (x, y) rather than tile col/row.
     */
    public static Breakable atPixel(GamePanel gp, int worldX, int worldY, String kindId) {
        Breakable b = new Breakable(gp, 0, 0, kindId);
        b.worldX = b.homeX = worldX;
        b.worldY = b.homeY = worldY;
        return b;
    }

    private void init(GamePanel gp) {
        destructible = true;
        collision = true; // crates/barrels block movement until broken

        homeX = worldX;
        homeY = worldY;
        sprite = loadCached(kind.spritePath());

        if (sprite != null) {
            double totalScale = gp.scale * kind.extraScale();
            drawWidth = (int) Math.round(sprite.getWidth() * totalScale);
            drawHeight = (int) Math.round(sprite.getHeight() * totalScale);

            int px = pixel(), w = (kind.right() - kind.left()) * px, h = (kind.bottom() - kind.top()) * px, foot = Math.round(h * STANDS_ON);
            solidArea.setBounds(kind.left() * px, kind.bottom() * px - foot, w, foot);
            setHurtRect(kind.left() * px, kind.top() * px, w, h);
            solidAreaDefaultX = solidArea.x;
            solidAreaDefaultY = solidArea.y;
        } else {
            drawWidth = gp.tileSize;
            drawHeight = gp.tileSize;
        }
    }

    private static Sprite loadCached(String path) {
        return IMAGE_CACHE.computeIfAbsent(path, ResourceCache::loadImageIfPresent);
    }

    @Override
    public boolean isCorrectItem(Entity entity) {
        return entity.currentWeapon != null && (!hard || gp.player.isSpinning());
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (sprite == null || state == State.SUNK) return;
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + drawWidth  <= gp.getCamWorldX() - gp.player.screenX ||
            worldX - drawWidth  >= gp.getCamWorldX() + (gp.screenWidth  - gp.player.screenX) ||
            worldY + drawHeight <= gp.getCamWorldY() - gp.player.screenY ||
            worldY - drawHeight >= gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) return;

        int px = Math.max(1, (int) Math.round(gp.scale));
        if (jolt > JOLT / 2) {
            screenX += joltX * px;
            screenY += joltY * px;
        } else if (weight == LIGHT && gp.ticks() - pushedAt < 2 && pace > 0f) screenX += stride / 5 % 2 * px; // it wobbles
        if (state == State.MOVES) {
            if (moveTick < 0) screenX += moveTick / 2 % 2 * px;     // it rocks on the edge first
            screenY -= lift();
        }
        if (state != State.FLOATS) {
            g2.drawImage(sprite, screenX, screenY, drawWidth, drawHeight);
            return;
        }
        int big = pixel(), rows = kind.top() + (kind.bottom() - kind.top()) * 13 / 20, bob = (gp.ticks() + homeX) / 26 % 4 == 0 ? px : 0;
        g2.drawImageRows(sprite, 0, rows, screenX, screenY + (kind.bottom() - rows) * big * 2 / 3 + bob, drawWidth, rows * big, null, 1f);
        g2.setColor(FOAM);
        g2.setAlpha(0.55f);
        int line = screenY + (kind.bottom() - rows) * big * 2 / 3 + rows * big + bob, wide = (kind.right() - kind.left()) * big, grows = (gp.ticks() / 20 + homeY) % 3 * px;
        g2.fillRect(screenX + kind.left() * big - px - grows, line - px, wide + 2 * px + 2 * grows, px);
        g2.fillRect(screenX + kind.left() * big + px + grows, line + px, wide - 2 * px - 2 * grows, px);
        g2.setAlpha(1f);
    }

    /** One that has sunk: its lid is a step, just above the water. */
    @Override
    public void drawFlat(GdxRenderer g2) {
        if (inPit || state != State.SUNK || sprite == null || sprite.isHeadless() || !gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        int px = Math.max(1, (int) Math.round(gp.scale)), big = pixel(), w = (kind.right() - kind.left()) * big, h = LID * big;
        int x = worldX + kind.left() * big - gp.viewLeft(), y = sunkRow * gp.tileSize + (gp.tileSize - h) / 2 - gp.viewTop();
        g2.setColor(FOAM);
        g2.setAlpha(0.3f + 0.12f * (gp.ticks() / 24 % 3));
        g2.fillRect(x - 2 * px, y + px, w + 4 * px, h + 2 * px);
        g2.setAlpha(1f);
        g2.setColor(WET);
        g2.fillRect(x, y + h, w, 2 * px);
        gfx.Sprite lid = sprite.getSubimage(kind.left(), kind.top(), kind.right() - kind.left(), LID);
        g2.drawImageRows(lid, 0, LID, x, y, w, h, null, 0.86f);
    }

    /** In the pit of a cracked floor: level with the ground. */
    void drawLid(GdxRenderer g2, int x, int y) {
        if (sprite == null || sprite.isHeadless()) return;
        int big = pixel(), w = Math.min(gp.tileSize / big - 1, kind.right() - kind.left()), left = kind.left() + (kind.right() - kind.left() - w) / 2;
        int x0 = x + (gp.tileSize - w * big) / 2, y0 = y + (gp.tileSize - LID * big) / 2;
        g2.setColor(WET);
        g2.fillRect(x0 - big, y0 - big, (w + 2) * big, (LID + 2) * big);
        g2.drawImageRows(sprite.getSubimage(left, kind.top(), w, LID), 0, LID, x0, y0, w * big, LID * big, null, 0.94f);
    }

    /** Size of one art pixel of it. */
    private int pixel() { return Math.max(1, (int) Math.round(gp.scale * kind.extraScale())); }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (state == State.FLOATS || state == State.SUNK) return;
        if (state == State.MOVES && sprite != null && !sprite.isHeadless()) {   // where it will come down
            int p = pixel(), above = Math.max(0, toY - worldY) + lift();
            if (!isWet(toX + solidArea.x + solidArea.width / 2, toY + solidArea.y + solidArea.height / 2))
                GroundShadow.oval(g2, toX - gp.viewLeft() + (kind.left() + kind.right()) * p / 2, toY - gp.viewTop() + (kind.bottom() - 2) * p, kind.right() - kind.left() + 3, above / (float) p, p, 1f);
            return;
        }
        if (sprite == null || sprite.isHeadless() || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        int px = pixel(), x = worldX - gp.getCamWorldX() + gp.player.screenX, y = worldY - gp.getCamWorldY() + gp.player.screenY;
        if (kind.spritePath().contains("crate")) GroundShadow.box(g2, x + kind.left() * px, y + kind.bottom() * px, (kind.right() - kind.left()) * px, px);
        else GroundShadow.oval(g2, x + (kind.left() + kind.right()) * px / 2, y + (kind.bottom() - 2) * px, kind.right() - kind.left() + 3, 0, px, 1f);
    }

    // ── Pushing ──────────────────────────────────────────────────────────────

    /**
     * How it feels to push one.
     * @param most  its greatest speed, as a part of walking speed
     * @param gains ticks until it is that fast
     * @param keeps how much of its speed it keeps each tick once nobody pushes
     * @param lean  ticks of straining against it before it moves
     * @param heave how unevenly it goes, 0..1: with each step of who pushes
     */
    public record Weight(float most, int gains, float keeps, int lean, float heave, float pitch) { }
    private static final Weight LIGHT = new Weight(0.5f, 16, 0.6f, 7, 0.15f, 1.35f), ROUND = new Weight(0.45f, 55, 0.965f, 14, 0.1f, 1.15f),
                                SOLID = new Weight(0.35f, 32, 0.55f, 16, 0.3f, 1f), HEAVY = new Weight(0.18f, 42, 0f, 28, 1f, 0.7f);
    private static final int STEP = 34, JOLT = 7, FINDS = 12;      // ticks of one step; ticks it jerks; pixels: so near a plate it slides onto it
    private int stride, jolt, joltX, joltY;
    private boolean settles;

    private static Weight weigh(Kind k) {
        if (k.stuff() == PieceArt.Kind.CLAY) return k.extraScale() > 1.5f ? ROUND : LIGHT;
        boolean round = k.spritePath().contains("barrel");
        return k.extraScale() > 1.5f ? HEAVY : round ? ROUND : SOLID;
    }

    /** Clay breaks from any arrow, wood only from a strong one, and big crates from none. */
    public boolean givesToArrow(float power) { return !hard && !isHeavy() && (kind.stuff() == PieceArt.Kind.CLAY || power > 0.7f); }

    public Weight weight() { return weight; }
    public boolean yields() { return !hard && (state == State.STANDS || state == State.FLOATS); }
    public boolean stands() { return state == State.STANDS; }
    public boolean floats() { return state == State.FLOATS; }
    public boolean isSunk() { return state == State.SUNK; }
    /** Enough for a heavy plate. */
    public boolean isHeavy() { return weight == HEAVY; }

    /** Somebody leans against it. Returns by how many pixels it gave way, or -1 if it cannot. */
    public int push(int dx, int dy, float speed) {
        if (!yields()) return -1;
        if (dx != slideX || dy != slideY) pace = rest = 0f;
        slideX = dx;
        slideY = dy;
        pushedAt = gp.ticks();
        pace = Math.min(weight.most(), pace + weight.most() / weight.gains());
        settles = true;
        // it goes with the legs of who pushes: a big one stands still for a moment between two steps
        double step = Math.sin(stride++ % STEP * Math.PI / STEP);
        int far = slide(speed * (float) (1 + weight.heave() * (step * Math.PI / 2 - 1)));
        if (far >= 0) against = 0;
        else if (++against > (isHeavy() ? 34 : 20)) {               // held against an edge or a shore for long enough
            against = 0;
            if (isHeavy()) {
                IT_CrackedWall w = gp.eHandler.secrets.crackAt(new gfx.geom.Rect(worldX + solidArea.x + dx * 8, worldY + solidArea.y + dy * 8, solidArea.width, solidArea.height));
                if (w != null) {
                    w.struck(true);
                    return 0;
                }
            }
            if (goesOver(dx, dy)) return 0;
        }
        return far;
    }

    /** It does not give way: a jerk, and it stands as before. */
    public void jolt(int dx, int dy) {
        jolt = JOLT;
        joltX = dx;
        joltY = dy;
        pace = rest = 0f;
        stride = 0;
    }

    private float walking = 4f;

    private int slide(float speed) {
        walking = speed;
        rest += speed * pace;
        int far = (int) rest;
        rest -= far;
        if (far == 0) {
            if (canStand(worldX + slideX, worldY + slideY)) return 0;
        } else {
            while (far > 0 && !canStand(worldX + slideX * far, worldY + slideY * far)) far--;
            if (far > 0) {
                worldX += slideX * far;
                worldY += slideY * far;
                return far;
            }
        }
        pace = rest = 0f;
        return -1;
    }

    /** Nobody pushes any more: it slides or rolls on, as far as its weight lets it. */
    @Override
    public void update() {
        super.update();
        if (state == State.SUNK || state == State.MOVES) return;
        if (jolt > 0) jolt--;
        if (gp.ticks() - pushedAt < 2) return;
        stride = 0;
        if (pace > 0f) {
            pace *= weight.keeps();
            if (pace * walking < 0.25f) pace = rest = 0f;
            else slide(walking);
        } else if (settles) settles = state == State.STANDS && ontoPlate();
    }

    /** One pixel towards the middle of a plate that it all but stands on. False once there is nothing more to do. */
    private boolean ontoPlate() {
        int x = worldX + solidArea.x + solidArea.width / 2, y = worldY + solidArea.y + solidArea.height / 2;
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof IT_Plate p)) continue;
            int dx = p.worldX + gp.tileSize / 2 - x, dy = p.worldY + gp.tileSize / 2 - y, near = gp.tileSize / 2 - gp.tileSize / 16 + FINDS;
            if (Math.abs(dx) > near || Math.abs(dy) > near) continue;
            int sx = Integer.signum(dx), sy = Integer.signum(dy);
            if (sx != 0 && canStand(worldX + sx, worldY)) worldX += sx; else sx = 0;
            if (sy != 0 && canStand(worldX, worldY + sy)) worldY += sy; else sy = 0;
            return sx != 0 || sy != 0;
        }
        return false;
    }

    private boolean canStand(int x, int y) {
        gfx.geom.Rect at = new gfx.geom.Rect(x + solidArea.x, y + solidArea.y, solidArea.width, solidArea.height);
        if (state == State.FLOATS) return canFloat(at, x, y);
        if (gp.eHandler.secrets.touchesStep(at)) {                  // over a sunken one: it may stick out a little on both sides
            gfx.geom.Rect core = new gfx.geom.Rect(at.x + 14, at.y + 14, at.width - 28, at.height - 28);
            java.util.List<gfx.geom.Rect> beside = gp.eHandler.secrets.besideWays(core);
            for (gfx.geom.Rect p : beside == null ? java.util.List.of(core) : beside) if (gp.cChecker.wallHits(p) || gp.eHandler.isWaterThere(p) || isWet(p.x + p.width / 2, p.y + p.height / 2)) return false;
            return !gp.cChecker.isSolidAt(this, x, y) && !gp.eHandler.isByAnExit(at);
        }
        return !isWet(at.x + at.width / 2, at.y + at.height / 2) && !gp.cChecker.rectHitsCollision(this, at) && !gp.cChecker.isSolidAt(this, x, y)
            && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height) && !gp.eHandler.isByAnExit(at);
    }

    /** For one that is placed by its tile, not by its pixel. */
    void centerOnTile() { worldX = homeX = worldX + (gp.tileSize - drawWidth) / 2; }

    // ── Over the edge, and in the water ──────────────────────────────────────

    /** MOVES: it falls, or tips into the water or out of it. SUNK: a big crate that is a step now. */
    private enum State { STANDS, MOVES, FLOATS, SUNK }
    private static final int LID = 14, ROCKS = 8;                   // rows of the picture that are its lid; ticks it rocks before it falls
    private static final gfx.Color FOAM = new gfx.Color(222, 244, 250), WET = new gfx.Color(38, 46, 66);
    private static final double DRIFT = 0.9;                        // pixels a tick in a current

    private State state = State.STANDS;
    private int high;                                               // thrown by a mushroom: so many pixels up
    private int against, moveTick, moveTicks, drop, fromX, fromY, toX, toY, sunkCol, sunkRow, marksKnown = -1, stepsFor = -1;
    private double drifted;
    private java.util.List<gfx.geom.Rect> steps = java.util.List.of();

    /** Open water there, with nothing over it one can walk on. */
    private boolean isWet(int x, int y) {
        return !(gp.eHandler.secrets.hasWays() && gp.eHandler.secrets.isOnWay(x, y)) && (gp.eHandler.isWaterThere(new gfx.geom.Rect(x - 1, y - 1, 2, 2)) || gp.weather.isWater(x / gp.tileSize, y / gp.tileSize));
    }

    private boolean canFloat(gfx.geom.Rect at, int x, int y) {
        int rx = at.width / 4, ry = at.height / 4;
        for (int cx = at.x + rx; cx <= at.x + at.width - rx; cx += Math.max(1, at.width - 2 * rx))
            for (int cy = at.y + ry; cy <= at.y + at.height - ry; cy += Math.max(1, at.height - 2 * ry)) if (!isWet(cx, cy)) return false;
        return !gp.cChecker.isSolidAt(this, x, y) && !at.intersects(heroFeet());
    }

    private gfx.geom.Rect heroFeet() {
        return gp.player.ground();
    }

    /** What of it presses plants down. */
    @Override public gfx.geom.Rect ground() {
        int tall = Math.min(solidArea.height, gp.tileSize * 3 / 8);
        return new gfx.geom.Rect(worldX + solidArea.x, worldY + solidArea.y + solidArea.height - tall, solidArea.width, tall);
    }

    /** Whether it can come down here from a hill. */
    public boolean mayLand(gfx.geom.Rect at) {
        if (at.x < 0 || at.y < 0 || at.x + at.width > gp.tileM.currentMapCols * gp.tileSize || at.y + at.height > gp.tileM.currentMapRows * gp.tileSize) return false;
        if (gp.eHandler.isByAnExit(at) || gp.cChecker.isSolidAt(this, at.x - solidArea.x, at.y - solidArea.y, false)) return false;
        if (isWet(at.x + at.width / 2, at.y + at.height / 2)) return true;
        return !gp.cChecker.hitsWall(at) && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height);
    }

    /** It is held against something that way: down from a hill, into the water or out of it. False if it stays. */
    private boolean goesOver(int dx, int dy) {
        if (state == State.FLOATS) return comesAshore(dx, dy);
        for (int far = 8, most = (dx != 0 ? solidArea.width : solidArea.height) / 2 + gp.tileSize / 2; far <= most; far += 8) {
            int x = getMidX() + dx * far, y = getMidY() + dy * far, ts = gp.tileSize;
            if (gp.eHandler.secrets.openAt(x, y) == null) continue;
            moves(Math.floorDiv(x, ts) * ts + ts / 2 - solidArea.x - solidArea.width / 2, Math.floorDiv(y, ts) * ts + ts / 2 - solidArea.y - solidArea.height / 2, 0);
            return true;
        }
        map.Cliffs.Cliff c = gp.cliffs == null || gp.cliffs.isEmpty() || dy < 0 ? null : ledge().standsOn(this);
        int[] land = c == null ? null : dy > 0 ? ledge().below(this, c) : ledge().beside(this, c, dx);
        if (land != null) {
            moves(land[0], land[1], land.length > 2 ? land[2] : c.kind().height(c.height()));
            return true;
        }
        int ts = gp.tileSize, cx = worldX + solidArea.x + solidArea.width / 2, cy = worldY + solidArea.y + solidArea.height / 2;
        for (int far = 8, most = (dx != 0 ? solidArea.width : solidArea.height) / 2 + ts; far <= most; far += 8) {
            int x = cx + dx * far, y = cy + dy * far;
            if (!isWet(x, y)) continue;
            x = Math.floorDiv(x, ts) * ts + ts / 2;
            y = Math.floorDiv(y, ts) * ts + ts / 2;
            if (!isWet(x, y) || (x - cx) * dx + (y - cy) * dy < ts / 4) continue;
            int px = x - solidArea.x - solidArea.width / 2, py = y - solidArea.y - solidArea.height / 2;
            if (gp.cChecker.isSolidAt(this, px, py)) return false;
            moves(px, py, 0);
            return true;
        }
        return false;
    }

    private map.Ledge ledge;
    private map.Ledge ledge() { return ledge == null ? ledge = new map.Ledge(gp) : ledge; }

    /** A mushroom throws it. */
    void isThrownTo(int x, int y, int ticks, int high) {
        moves(x, y, 0);
        moveTicks = ticks;
        this.high = high;
    }

    /** What it stood on goes under. */
    void tipsIn() {
        int ts = gp.tileSize;
        moves(Math.floorDiv(getMidX(), ts) * ts + ts / 2 - solidArea.x - solidArea.width / 2, Math.floorDiv(getMidY(), ts) * ts + ts / 2 - solidArea.y - solidArea.height / 2, 0);
    }

    private void moves(int x, int y, int drop) {
        high = 0;
        state = State.MOVES;
        collision = destructible = false;
        this.drop = drop;
        fromX = worldX;
        fromY = worldY;
        toX = x;
        toY = y;
        pace = rest = 0f;
        moveTick = drop > 0 ? -ROCKS : 0;
        moveTicks = 14 + 6 * drop;
        gp.playSE(audio.SFX.SCRAPE, 0.7f, weight.pitch() * 0.8f);
    }

    /** Pixels above its place while it goes over. */
    private int lift() {
        if (state != State.MOVES || moveTick <= 0) return 0;
        float t = moveTick / (float) moveTicks;
        if (high > 0) return Math.round(4 * t * (1 - t) * high / 4f) * 4;
        int px = Math.max(1, (int) Math.round(gp.scale));
        return Math.round(4 * t * (1 - t) * gp.tileSize * 0.22f / px) * px;
    }

    /** Every tick, also far from the player. */
    public void tick() {
        if (marksKnown != gp.openedGates.size()) fitsMarks();
        if (state == State.MOVES) {
            if (++moveTick <= 0) return;
            float t = Math.min(1f, moveTick / (float) moveTicks), down = drop > 0 ? t * t : t;
            worldX = Math.round(fromX + (toX - fromX) * t);
            worldY = Math.round(fromY + (toY - fromY) * down);
            if (moveTick >= moveTicks) arrives();
        } else if (state == State.FLOATS) {
            for (interactiveTile o : gp.iTile) {
                if (!(o instanceof IT_Current c) || !c.isIn(getMidX(), getMidY())) continue;
                drifted += DRIFT;
                if (drifted < 1) return;
                drifted -= 1;
                if (canStand(worldX + c.dx, worldY + c.dy)) {
                    worldX += c.dx;
                    worldY += c.dy;
                } else comesAshore(c.dx, c.dy);
                return;
            }
        }
    }

    private int getMidX() { return worldX + solidArea.x + solidArea.width / 2; }
    private int getMidY() { return worldY + solidArea.y + solidArea.height / 2; }

    /** Out of the water, if there is room behind the shore. */
    private boolean comesAshore(int dx, int dy) {
        if (isWet(getMidX() + dx * gp.tileSize * 3 / 2, getMidY() + dy * gp.tileSize * 3 / 2)) return false; // something else is in its way
        state = State.STANDS;                                       // so that it looks for ground
        for (int far = 8; far <= gp.tileSize * 7 / 4; far += 4) {
            int x = worldX + dx * far, y = worldY + dy * far;
            if (!canStand(x, y) || isWet(x + solidArea.x + solidArea.width / 2, y + solidArea.y + solidArea.height / 2)
                || new gfx.geom.Rect(x + solidArea.x, y + solidArea.y, solidArea.width, solidArea.height).intersects(heroFeet())) continue;
            moves(x, y, 0);
            return true;
        }
        state = State.FLOATS;
        return false;
    }

    private void arrives() {
        worldX = toX;
        worldY = toY;
        int cx = getMidX(), cy = getMidY(), foot = worldY + kind.bottom() * pixel();
        boolean clay = kind.stuff() == PieceArt.Kind.CLAY;
        IT_CrackedFloor pit = gp.eHandler.secrets.openAt(cx, cy);
        if (pit != null) {
            pit.takes(this, cx, cy);
            return;
        }
        for (Entity m : gp.monster) if (m instanceof data.DataDrivenMonster d) d.hears(cx, cy);
        if (isWet(cx, cy)) {
            Bits.splash(gp, cx, cy + 6, -Math.PI / 2);
            gp.playSE(audio.SFX.STEP_WATER, 1.3f, isHeavy() ? 0.6f : 0.85f);
            if (clay) {
                goes();
            } else if (isHeavy()) {
                gp.playSE(audio.SFX.THUD, 0.5f, 0.8f);
                sinks(cx / gp.tileSize, cy / gp.tileSize);
                gp.eHandler.mark(mark() + sunkCol + "_" + sunkRow);
            } else {
                state = State.FLOATS;
                collision = destructible = true;
            }
            return;
        }
        state = State.STANDS;
        collision = destructible = true;
        settles = true;
        gfx.geom.Rect at = new gfx.geom.Rect(worldX + solidArea.x, worldY + solidArea.y, solidArea.width, solidArea.height);
        Bits.dust(gp, cx - solidArea.width / 2.0, foot, 2 + drop);
        Bits.dust(gp, cx + solidArea.width / 2.0, foot, 2 + drop);
        gp.playSE(audio.SFX.THUD, isHeavy() ? 1.1f : 0.7f, weight.pitch());
        if (drop > 0) {
            if (isHeavy()) gp.screenShake.shakeMedium(); else gp.screenShake.shakeLight();
            for (int i = 0; i < gp.monster.length; i++) {
                Entity m = gp.monster[i];
                if (m == null || !m.alive || m.dying || !new gfx.geom.Rect(m.worldX + m.solidArea.x - 4, m.worldY + m.solidArea.y - 4, m.solidArea.width + 8, m.solidArea.height + 8).intersects(at)) continue;
                gp.player.crushes(i, clay ? 4 * drop : !isHeavy() ? 8 * drop : m.maxLife <= 30 ? m.life : 15 + 10 * drop);
            }
            if (clay) {
                goes();
                burst(Math.PI / 2 + (Math.random() - 0.5) * 2.4);
                return;
            }
            if (isHeavy()) for (interactiveTile t : gp.iTile) if (t instanceof IT_CrackedFloor f && f.isUnder(cx, cy)) {
                f.crashes(cx, cy);
                goes();
                fallsApart(-Math.PI / 2 + (Math.random() - 0.5) * 3, 0);
                return;
            }
        }
        if (drop > 0 && isHeavy()) for (interactiveTile t : gp.iTile) if (t instanceof IT_CrackedWall w && w.isUnder(at)) w.breaks();
        if (at.intersects(heroFeet())) gp.player.isThrownAside(at, drop > 0);
        if (drop > 0 && weight == ROUND) {                          // a barrel rolls on
            pace = weight.most();
            walking = 4f;
        }
    }

    /** It is gone, until somebody needs it again. */
    private void goes() {
        for (int i = 0; i < gp.iTile.length; i++) if (gp.iTile[i] == this) gp.iTile[i] = null;
        gp.mapManager.broke(this);
    }

    /** Into a pit, and nobody sees it again. */
    void fallsInto(IT_CrackedFloor floor, int x, int y) {
        state = State.STANDS;
        goes();
        int ts = gp.tileSize;
        gp.fall.shows(this, floor, new gfx.geom.Rect(Math.floorDiv(x, ts) * ts, Math.floorDiv(y, ts) * ts, ts, ts));
    }

    /** It fits into the pit there, and one can walk over it. */
    void fills(int col, int row) {
        sinks(col, row);
        gp.eHandler.mark(mark() + col + "_" + row);
        gp.playSE(audio.SFX.THUD, 1.1f, 0.6f);
        gp.playSE(audio.SFX.WOOD, 0.8f, 0.6f);
        gp.screenShake.shakeLight();
        Bits.dust(gp, col * gp.tileSize + gp.tileSize / 2.0, (row + 1) * gp.tileSize, 8);
    }

    public boolean isSunkAt(int col, int row) { return state == State.SUNK && col == sunkCol && row == sunkRow; }

    /** Somebody stands on this one that has sunk. */
    public boolean isUnder(gfx.geom.Rect feet) {
        return new gfx.geom.Rect(sunkCol * gp.tileSize, sunkRow * gp.tileSize, gp.tileSize, gp.tileSize).intersects(feet) || steps().stream().anyMatch(s -> s.intersects(feet));
    }

    private boolean inPit;                                       // not in water

    private boolean isPit(int col, int row) {
        int x = col * gp.tileSize + gp.tileSize / 2, y = row * gp.tileSize + gp.tileSize / 2;
        for (interactiveTile t : gp.iTile) if (t instanceof IT_CrackedFloor f && f.artBounds().contains(x, y)) return true;
        return false;
    }

    private void sinks(int col, int row) {
        inPit = isPit(col, row);
        state = State.SUNK;
        collision = destructible = false;
        sunkCol = col;
        sunkRow = row;
        worldX = col * gp.tileSize + gp.tileSize / 2 - (kind.left() + kind.right()) * pixel() / 2;
        worldY = row * gp.tileSize + (gp.tileSize - LID * pixel()) / 2 - kind.top() * pixel();
        stepsFor = -1;
    }

    /** The places where one can walk now: its lid, and from there onto the shore if that is near. */
    public java.util.List<gfx.geom.Rect> steps() {
        if (stepsFor == gp.cChecker.wallsVersion()) return steps;
        stepsFor = gp.cChecker.wallsVersion();
        steps = new java.util.ArrayList<>();
        if (inPit) return steps;
        int ts = gp.tileSize, x = sunkCol * ts, y = sunkRow * ts, w = 40, h = 24;
        steps.add(new gfx.geom.Rect(x - 4, y - 4, ts + 8, ts + 8));
        for (int[] d : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) for (int far = 0; far <= ts * 13 / 16; far += 4) {
            gfx.geom.Rect p = d[0] != 0 ? new gfx.geom.Rect(d[0] > 0 ? x + ts + far : x - far - w, y + (ts - h) / 2, w, h) : new gfx.geom.Rect(x + (ts - w) / 2, d[1] > 0 ? y + ts + far : y - far - h, w, h);
            if (gp.cChecker.wallHits(p) || gp.eHandler.isWaterThere(p) || gp.weather.isWater((p.x + p.width / 2) / ts, (p.y + p.height / 2) / ts)) continue;
            steps.add(d[0] != 0 ? new gfx.geom.Rect(d[0] > 0 ? x + ts : p.x, y - 2, far + w, ts + 4) : new gfx.geom.Rect(x - 2, d[1] > 0 ? y + ts : p.y, ts + 4, far + h));
            break;
        }
        return steps;
    }

    // ── What the save remembers of it ────────────────────────────────────────

    private String mark() { return "sunk" + homeX + "_" + homeY + "_"; }

    private void fitsMarks() {
        marksKnown = gp.openedGates.size();
        if (!isHeavy()) return;
        String all = gp.mapManager.currentMapId + "#" + mark(), found = null;
        for (String m : gp.openedGates) if (m.startsWith(all)) found = m.substring(all.length());
        if (found == null) {
            if (state == State.SUNK) goHome(true);
            return;
        }
        int cut = found.indexOf('_');
        if (state != State.SUNK) sinks(Integer.parseInt(found.substring(0, cut)), Integer.parseInt(found.substring(cut + 1)));
    }

    public boolean isFromNear(int x, int y, int far) { return Math.hypot(homeX + drawWidth / 2 - x, homeY + drawHeight / 2 - y) <= far; }

    /** @param sunkToo also one that has become a step */
    public void goHome(boolean sunkToo) {
        if (state == State.SUNK) {
            if (!sunkToo) return;
            String all = gp.mapManager.currentMapId + "#" + mark();
            gp.openedGates.removeIf(m -> m.startsWith(all));
        }
        state = State.STANDS;
        collision = destructible = true;
        against = 0;
        goHome();
        settles = false;
    }

    /** Back to where the map has it, if it has not sunk. */
    public void goHome() {
        if (state == State.SUNK) return;
        state = State.STANDS;
        collision = destructible = true;
        worldX = homeX;
        worldY = homeY;
        pace = rest = 0f;
        settles = false;
    }

    @Override
    public gfx.geom.Rect artBounds() { return new gfx.geom.Rect(worldX, worldY, drawWidth, drawHeight); }

    /** It breaks: pieces, dust, a sound, and sometimes there was gold in it. */
    public void spawnDestroyBurst() {
        int middle = worldX + (kind.left() + kind.right()) * pixel() / 2, y = worldY + (kind.bottom() - 6) * pixel();
        burst(Math.atan2(y - gp.player.ground().y - gp.player.ground().height / 2.0, middle - gp.player.getCenterX()));
    }

    /** From its lid down it goes to pieces. */
    private void fallsApart(double away, int stop) {
        int front = kind.spritePath().contains("crate") ? 19 : kind.stuff() == PieceArt.Kind.WOOD ? 12 : kind.bottom();
        Bits.fallApart(gp, kind.spritePath(), sprite, kind.stuff(), worldX, worldY, front, kind.bottom(), pixel(), away, stop, this);
    }

    private void burst(double away) {
        // MOD BREAK HOOK: this is the moment a breakable is destroyed. Fire the "break" event with a
        // reflectable proxy of this tile so mods can react (spawn loot, trigger effects). Guarded so
        // it costs nothing with no mods and never runs on the headless server; ModEventBus catches
        // any mod error internally.
        if (!main.Headless.isEnabled() && mod.ModEventBus.has(mod.ModEventBus.BREAK)) {
            mod.ModEventBus.fire(mod.ModEventBus.BREAK, mod.LuaConv.toLua(this));
        }

        if (sprite == null || sprite.isHeadless() || gp.particlePool == null) return;
        int px = pixel(), middle = worldX + (kind.left() + kind.right()) * px / 2, foot = worldY + kind.bottom() * px;
        boolean big = kind.extraScale() > 1.5f, clay = kind.stuff() == PieceArt.Kind.CLAY;
        int stop = big ? clay ? 3 : 4 : clay ? 2 : 3;
        gp.triggerHitstop(stop);
        Bits.flash(gp, sprite, worldX, worldY, drawWidth, drawHeight);
        fallsApart(away, stop);
        gp.playSE(clay ? audio.SFX.BREAK_CLAY : audio.SFX.BREAK_WOOD, big ? 0.95f : 0.75f, (clay ? big ? 0.8f : 1.2f : big ? 0.72f : 1.02f) + (float) Math.random() * 0.08f);
        if (big && !clay) gp.screenShake.shakeMedium();
        if (!empty && Math.random() < GOLD_CHANCE && (gp.mpClient == null || !gp.mpClient.isConnected())) {
            entity.GoldDrop.scatter(gp, 1 + (int) (Math.random() * 3), middle, foot - px);
            if (kind.extraScale() > 1.5f && kind.stuff() == PieceArt.Kind.WOOD && Math.random() < NUGGET_CHANCE) entity.GoldDrop.nugget(gp, middle, foot - px);
        }
    }

    private static final double GOLD_CHANCE = 0.25, NUGGET_CHANCE = 0.08; // of those with gold, so 2 of 100 big ones
}
