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
        if (sprite == null) return;
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + drawWidth  <= gp.getCamWorldX() - gp.player.screenX ||
            worldX - drawWidth  >= gp.getCamWorldX() + (gp.screenWidth  - gp.player.screenX) ||
            worldY + drawHeight <= gp.getCamWorldY() - gp.player.screenY ||
            worldY - drawHeight >= gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) return;

        g2.drawImage(sprite, screenX, screenY, drawWidth, drawHeight);
    }

    /** Size of one art pixel of it. */
    private int pixel() { return Math.max(1, (int) Math.round(gp.scale * kind.extraScale())); }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (sprite == null || sprite.isHeadless() || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        int px = pixel(), x = worldX - gp.getCamWorldX() + gp.player.screenX, y = worldY - gp.getCamWorldY() + gp.player.screenY;
        if (kind.spritePath().contains("crate")) GroundShadow.box(g2, x + kind.left() * px, y + kind.bottom() * px, (kind.right() - kind.left()) * px, px);
        else GroundShadow.oval(g2, x + (kind.left() + kind.right()) * px / 2, y + (kind.bottom() - 2) * px, kind.right() - kind.left() + 3, 0, px, 1f);
    }

    // ── Pushing ──────────────────────────────────────────────────────────────

    /**
     * How it feels to push one.
     * @param most  its greatest speed, as a part of walking speed
     * @param gains how much of that it gets faster each tick
     * @param keeps how much of its speed it keeps each tick once nobody pushes
     * @param lean  ticks of leaning against it before it moves
     */
    public record Weight(float most, float gains, float keeps, int lean, float pitch) { }
    private static final Weight LIGHT = new Weight(0.85f, 0.09f, 0.86f, 4, 1.35f), ROUND = new Weight(0.65f, 0.035f, 0.955f, 8, 1.15f),
                                SOLID = new Weight(0.5f, 0.03f, 0.7f, 9, 1f), HEAVY = new Weight(0.28f, 0.01f, 0f, 18, 0.7f);

    private static Weight weigh(Kind k) {
        if (k.stuff() == PieceArt.Kind.CLAY) return k.extraScale() > 1.5f ? ROUND : LIGHT;
        boolean round = k.spritePath().contains("barrel");
        return k.extraScale() > 1.5f ? HEAVY : round ? ROUND : SOLID;
    }

    /** Clay breaks from any arrow, wood only from a strong one, and big crates from none. */
    public boolean givesToArrow(float power) { return !hard && !isHeavy() && (kind.stuff() == PieceArt.Kind.CLAY || power > 0.7f); }

    public Weight weight() { return weight; }
    public boolean yields() { return !hard; }
    /** Enough for a heavy plate. */
    public boolean isHeavy() { return weight == HEAVY; }

    /** Somebody leans against it. Returns by how many pixels it gave way, or -1 if it cannot. */
    public int push(int dx, int dy, float speed) {
        if (!yields()) return -1;
        if (dx != slideX || dy != slideY) pace = rest = 0f;
        slideX = dx;
        slideY = dy;
        pushedAt = gp.ticks();
        pace = Math.min(weight.most(), pace + weight.gains() * weight.most() * 3f);
        return slide(speed);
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
        if (pace <= 0f || gp.ticks() - pushedAt < 2) return;
        pace *= weight.keeps();
        if (pace * walking < 0.25f) pace = rest = 0f;
        else slide(walking);
    }

    private boolean canStand(int x, int y) {
        gfx.geom.Rect at = new gfx.geom.Rect(x + solidArea.x, y + solidArea.y, solidArea.width, solidArea.height);
        return !gp.cChecker.rectHitsCollision(this, at) && !gp.cChecker.isSolidAt(this, x, y)
            && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height) && !gp.eHandler.isByAnExit(at);
    }

    /** For one that is placed by its tile, not by its pixel. */
    void centerOnTile() { worldX = homeX = worldX + (gp.tileSize - drawWidth) / 2; }

    /** Back to where the map has it. */
    public void goHome() {
        worldX = homeX;
        worldY = homeY;
        pace = rest = 0f;
    }

    @Override
    public gfx.geom.Rect artBounds() { return new gfx.geom.Rect(worldX, worldY, drawWidth, drawHeight); }

    /** It breaks: pieces, dust, a sound, and sometimes there was gold in it. */
    public void spawnDestroyBurst() {
        // MOD BREAK HOOK: this is the moment a breakable is destroyed. Fire the "break" event with a
        // reflectable proxy of this tile so mods can react (spawn loot, trigger effects). Guarded so
        // it costs nothing with no mods and never runs on the headless server; ModEventBus catches
        // any mod error internally.
        if (!main.Headless.isEnabled() && mod.ModEventBus.has(mod.ModEventBus.BREAK)) {
            mod.ModEventBus.fire(mod.ModEventBus.BREAK, mod.LuaConv.toLua(this));
        }

        if (sprite == null || sprite.isHeadless() || gp.particlePool == null) return;
        int px = pixel(), middle = worldX + (kind.left() + kind.right()) * px / 2, foot = worldY + kind.bottom() * px;
        Bits.flash(gp, sprite, worldX, worldY, drawWidth, drawHeight);
        Bits.breakUp(gp, kind.spritePath(), sprite, kind.stuff(), middle, foot - px, (kind.right() - kind.left()) * px, (kind.bottom() - kind.left()) * px, px);
        gp.playSE(kind.stuff() == PieceArt.Kind.CLAY ? audio.SFX.BREAK_CLAY : audio.SFX.BREAK_WOOD, 0.8f, kind.extraScale() > 1.5f ? 0.85f : 1.05f);
        if (!empty && Math.random() < GOLD_CHANCE && (gp.mpClient == null || !gp.mpClient.isConnected())) {
            entity.GoldDrop.scatter(gp, 1 + (int) (Math.random() * 3), middle, foot - px);
            if (kind.extraScale() > 1.5f && kind.stuff() == PieceArt.Kind.WOOD && Math.random() < NUGGET_CHANCE) entity.GoldDrop.nugget(gp, middle, foot - px);
        }
    }

    private static final double GOLD_CHANCE = 0.25, NUGGET_CHANCE = 0.08; // of those with gold, so 2 of 100 big ones
}
