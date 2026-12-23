package entity;

import audio.SFX;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import tile.TileManager.Ground;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * How an item looks while it lies on the map, flies there or is pulled out again. A sword sticks in the ground,
 * something heavy at its end stands on its handle, a shield leans on what is there. All of it is made from the
 * picture the item has in the bag, so a new item needs nothing more than that.
 */
public final class GroundItem {

    /** For Entity.lying: it has been there for ages. */
    static final int SETTLED = 1000;
    /** When a fish that was put down flaps, and how long once takes. */
    private static final int[] FLAPS = { 44, 60, 76, 118, 134, 190, 262 };
    private static final int FLAP = 14;
    /** Ticks: how long gear and small things fly, and how long the pulling takes. */
    static final int FLY = 20, FLY_SMALL = 16, PULL = 34, PULL_SHIELD = 20, FREE = 20; // FREE: the sword leaves the ground
    private static final int ROLL = 18, QUIVER = 26, HOP = 12, HOP2 = 8;
    private static final int HAND = 14, DEEP = 7;             // art pixels
    private static final double SWORD = 0.8, SHIELD = 0.74, TALL = 0.66;
    private static final int[] SWAYS = { 80, 40, 58, 74, 68, 62, 67, 66 }; // how high a shield is while it tips back, in %

    private static final Color GLINT = new Color(255, 250, 220);
    private static final Color GRASS = new Color(58, 98, 52), BLADE = new Color(104, 150, 68);
    private static final int[][] SOIL = {                     // outline, dark, light
        { 0x3d2a24, 0x6b4a34, 0x8f6845 }, { 0x3a3844, 0x62606e, 0x8d8b98 }, { 0x3d2618, 0x6e472b, 0x9c6c40 } };
    private static final String[] HEAP = { "...111...", ".1122211.", "112332221", ".1111111." };
    private static final String[] TUFT = { "4..4.", ".45.4", ".5454" };
    private static final String[] MOUND = { ".....111....", "...1123311..", "..122332221.", ".12233222221", ".12222222221", "122222222221" };
    private static final String[] STONES = { "...111......", "..12331.111.", ".12332213321", ".12222212221", "..1111111111" };
    private static final String[] STRAP = { "..11..", "..121.", "...121", "...121", "....11" };

    /** A made picture, and the point of it that belongs on the ground, counted from its left edge. */
    private record Pose(Sprite sprite, int middle) { }
    /** What the bag shows: its pixels without the outline, the colour of that, and of a shield's edge (0 for a weapon). */
    private record Source(int[] inside, int w, int h, int ink, boolean blunt, int side) { }
    private static final Map<Sprite, Map<Integer, Pose>> POSES = new IdentityHashMap<>();
    private static final Map<Sprite, Source> SOURCES = new IdentityHashMap<>();
    private static final Map<String, java.util.Optional<Sprite>> SMALL = new HashMap<>();
    private static final Map<Integer, Color> COLORS = new HashMap<>();

    private GroundItem() { }

    static void forget() {
        POSES.clear();
        SOURCES.clear();
        SMALL.clear();
    }

    /** The picture of a small thing as it lies there, res/materials/(item id)_ground.png, or null. */
    static Sprite small(Entity e) {
        if (e.itemId == null || isGear(e)) return null;
        return SMALL.computeIfAbsent(e.itemId, id -> {
            Sprite s = util.ResourceCache.loadImageIfPresent("/res/materials/" + id + "_ground.png");
            return java.util.Optional.ofNullable(s == null || s.isHeadless() ? null : s);
        }).orElse(null);
    }

    /** Swords and shields: they are taken with a key, everything else by walking over it. */
    public static boolean isGear(Entity e) { return isWeapon(e) || e.type == Entity.TYPE_SHIELD; }

    private static boolean isWeapon(Entity e) { return e.type == Entity.TYPE_SWORD || e.type == Entity.TYPE_BOOK; }

    /** Is this one of the things drawn here? */
    static boolean draws(Entity e) {
        return e.down1 != null && !e.down1.isHeadless() && e.down1.region() != null
            && (isGear(e) || (e.lying < SETTLED || e.glow != null || small(e) != null) && e.type >= Entity.TYPE_CONSUMABLE && e.type != Entity.TYPE_OBSTACLE);
    }

    private static int middle(Entity e) { return e.worldX + e.gp.tileSize / 2; }
    static int foot(Entity e) { return e.worldY + e.gp.tileSize * 3 / 4; }

    private static Ground ground(Entity e) { return e.gp.tileM.groundAt(middle(e) / e.gp.tileSize, foot(e) / e.gp.tileSize); }

    /** Something of its own for each place, always the same there. */
    private static int whim(Entity e, int of) { return Math.floorMod((e.worldX * 73856093 ^ e.worldY * 19349663) >>> 11, of); }

    // ── How it moves ─────────────────────────────────────────────────────────

    /** It leaves the hand now, and will lie where the entity already is. */
    static void toss(Entity e, int handX, int foot) {
        e.lying = 0;
        e.justLeft = true;
        e.fromX = handX - middle(e);
        e.fromY = foot - foot(e);
    }

    /** One step of the game for something that was put down. */
    public static void update(Entity e) {
        GamePanel gp = e.gp;
        if (e.justLeft && Math.hypot(gp.player.getCenterX() - e.getCenterX(), gp.player.getCenterY() - e.getCenterY()) > gp.tileSize) e.justLeft = false;
        if (e.lying >= SETTLED) return;
        int t = ++e.lying;
        if (flap(e) == FLAP / 2) gp.playSE(SFX.SPLAT, 0.18f, 1.7f);
        boolean gear = isGear(e), weapon = isWeapon(e);
        Ground ground = ground(e);
        boolean hard = ground == Ground.STONE || ground == Ground.WOOD;
        if (weapon && t == FLY) {
            gp.playSE(hard ? SFX.METAL : SFX.THUD, 0.6f, e.attackValue > 5 ? 1f : 1.2f);
            Bits.dust(gp, middle(e), foot(e), 8);
            gp.player.thrown.struckGround(e);
        } else if (gear && !weapon && t == FLY / 2) {
            gp.playSE(hard ? SFX.WOOD : SFX.THUD, 0.5f, 1.1f);
            Bits.dust(gp, middle(e) + e.fromX * way(e), foot(e) + e.fromY * way(e), 3);
        } else if (gear && !weapon && t == FLY / 2 + ROLL) {
            gp.playSE(hard ? SFX.METAL : SFX.THUD, 0.5f, 0.8f);
            Bits.dust(gp, middle(e), foot(e), 5);
        } else if (!gear && (t == FLY_SMALL || t == FLY_SMALL + HOP)) {
            gp.playSE(hard ? SFX.WOOD : SFX.STEP_DIRT, t == FLY_SMALL ? 0.4f : 0.2f, 1.2f);
            if (t == FLY_SMALL) Bits.dust(gp, middle(e) + e.fromX * way(e), foot(e) + e.fromY * way(e), 3);
        }
    }

    /** One tick of pulling it out: what is heard and flies around. */
    static void pulling(Entity e, int t) {
        if (!isWeapon(e)) return;
        GamePanel gp = e.gp;
        if (t == 4 || t == 12) {
            gp.playSE(SFX.SCRAPE, 0.35f, 1.5f);
            Bits.dust(gp, middle(e), foot(e), 2);
        }
        if (t == FREE) leavesGround(e);
    }

    /** The blade is out: soil flies, and a hole stays. */
    static void leavesGround(Entity e) {
        GamePanel gp = e.gp;
        gp.playSE(SFX.METAL, 0.6f, 1.4f);
        Bits.dust(gp, middle(e), foot(e), 9);
        Bits.hole(gp, middle(e), foot(e), COLORS.computeIfAbsent(SOIL[soil(ground(e))][1], GroundItem::color));
    }

    /** How far it still has to go, 1 to 0. */
    private static float way(Entity e) {
        float all = isWeapon(e) ? FLY : isGear(e) ? FLY / 2 + ROLL : FLY_SMALL + HOP + HOP2, left = Math.max(0f, 1f - e.lying / all);
        return isWeapon(e) ? left : (float) Math.pow(left, 1.7);
    }

    /** How far above the ground it is, in art pixels. */
    private static int height(Entity e) {
        int t = e.lying, air = isWeapon(e) ? FLY : isGear(e) ? FLY / 2 : FLY_SMALL;
        if (t < air) {
            float p = t / (float) air;
            return Math.round(HAND * (1 - p) + (isWeapon(e) ? 60 : 24) * p * (1 - p));
        }
        if (isGear(e)) return 0;
        t -= air;
        float p = t < HOP ? t / (float) HOP : (t - HOP) / (float) HOP2;
        return p >= 1 ? 0 : Math.round((t < HOP ? 24 : 9) * p * (1 - p));
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    static void shadow(GdxRenderer g2, Entity e) {
        GamePanel gp = e.gp;
        if (gp.player.thrown.isInAir(e)) {
            gp.player.thrown.drawShadow(g2);
            return;
        }
        int px = Bits.pixel(gp), x = snap(middle(e) + e.fromX * way(e), px) - gp.viewLeft(), y = snap(foot(e) + e.fromY * way(e), px) - gp.viewTop();
        if (isWeapon(e) && e.lying >= FLY && e.pull < FREE) {
            GroundShadow.streak(g2, x, y, 13, px);
            return;
        }
        int wide = e.type == Entity.TYPE_SHIELD ? 23 : small(e) != null ? small(e).nativeWidth() + 1 : 14;
        GroundShadow.oval(g2, x, y, wide, height(e) + (e.pull > 0 ? 20 : 0), px, 1f);
    }

    private static int snap(float v, int px) { return Math.floorDiv(Math.round(v), px) * px; }

    private static int screenX(GamePanel gp, float worldX, int px) { return snap(worldX, px) - gp.getCamWorldX() + gp.player.screenX; }
    private static int screenY(GamePanel gp, float worldY, int px) { return snap(worldY, px) - gp.getCamWorldY() + gp.player.screenY; }

    static void draw(GdxRenderer g2, Entity e) {
        GamePanel gp = e.gp;
        if (!gp.isEntityInViewport(e, gp.tileSize * 3)) return;
        if (gp.player.thrown.isInAir(e)) {
            gp.player.thrown.draw(g2);
            return;
        }
        int px = Bits.pixel(gp), up = height(e) * px;
        int x = screenX(gp, middle(e) + e.fromX * way(e), px), y = screenY(gp, foot(e) + e.fromY * way(e), px);
        g2.setAlpha(1f);
        if (isWeapon(e)) weapon(g2, e, x, y, up, px);
        else if (isGear(e)) shield(g2, e, x, y, up, px);
        else {
            Sprite s = small(e);
            if (s != null) {
                int w = s.nativeWidth() * px, h = s.nativeHeight() * px;
                if (flap(e) >= 0) flapping(g2, s, x - w / 2 / px * px, y - h + px, flap(e), px);
                else g2.drawImage(s, x - w / 2 / px * px, y - h + px - up, w, h);
                if (flap(e) < 0) glint(g2, e, x + 2 * px, y - h / 2, px);
            } else g2.drawImage(e.down1, x - gp.tileSize / 2, y - gp.tileSize * 3 / 4 - up, gp.tileSize, gp.tileSize);
        }
        if (e.glow != null && e.lying > 60 && e.pull == 0 && !e.onlyDecoration) sparks(g2, e, x, y, px);
    }

    /** How far into a flap a fish is, or -1. */
    private static int flap(Entity e) {
        if (e.lying < FLAPS[0] || e.lying >= SETTLED || !minigame.FishBook.isFish(e.itemId) || e.type != Entity.TYPE_CONSUMABLE) return -1;
        for (int at : FLAPS) if (e.lying >= at && e.lying < at + FLAP) return e.lying - at;
        return -1;
    }

    /** Head and tail go up, then the whole fish hops with both of them down. */
    private static void flapping(GdxRenderer g2, Sprite s, int x, int y, int t, int px) {
        int w = s.nativeWidth(), h = s.nativeHeight();
        double bend = Math.sin(t * 2 * Math.PI / FLAP) * 4;
        int hop = t < FLAP / 2 ? 0 : (int) Math.round(Math.sin((t - FLAP / 2) * 2 * Math.PI / FLAP) * 5);
        for (int from = 0, to; from < w; from = to) {
            int up = rise(from, w, bend);
            for (to = from + 1; to < w && rise(to, w, bend) == up; ) to++;
            g2.drawImage(s, x + from * px, y - (up + hop) * px, x + to * px, y - (up + hop - h) * px, from, 0, to, h);
        }
    }

    private static int rise(int column, int w, double bend) {
        double off = (column + 0.5) * 2 / w - 1;
        return (int) Math.round(bend * off * off);
    }

    private static final int[] LEANS = { 18, -14, 12, -20, 22, -10 };

    private static void weapon(GdxRenderer g2, Entity e, int x, int y, int up, int px) {
        Source src = source(e.down1);
        int lean = LEANS[whim(e, LEANS.length)], stands = src.blunt ? -90 : 90;
        if (e.lying < FLY) {                                  // one turn in the air, the way it is thrown
            int turn = Math.round(360f * (1 - e.lying / (float) FLY) / 15) * 15 * (e.fromX > 0 ? 1 : -1);
            flying(g2, e, x, y - up + (DEEP - 14) * px, stands + lean + turn, px, 0f);
            return;
        }
        if (e.pull >= FREE) {                                 // out of the ground, up, and into the hand
            float p = Math.min(1f, (e.pull - FREE) / (float) (PULL - FREE - 2));
            toHand(g2, e, x, y - 14 * px, 26, p, stands + Math.round(lean * (1 - p) / 5) * 5, px, p < 0.3f ? 0.7f : p < 0.6f ? 0.35f : 0f);
            return;
        }
        int since = e.lying - FLY, sway = 0;
        if (since < QUIVER) sway = (int) Math.round(Math.sin(since * 1.25) * 3 * (1 - since / (float) QUIVER)) * 3;
        if (e.pull > 0) sway = e.pull % 8 < 2 ? 5 : e.pull % 8 >= 4 && e.pull % 8 < 6 ? -5 : 0;
        Pose p = pose(e.down1, 1, stands + lean + sway);
        int w = p.sprite.nativeWidth() * px, h = p.sprite.nativeHeight() * px;
        g2.drawImage(p.sprite, x - p.middle * px, y - h, w, h);
        Ground ground = ground(e);
        int soil = soil(ground);
        art(g2, HEAP, x - 4 * px, y - 2 * px, px, SOIL[soil], false);
        if (ground == Ground.GRASS) {
            art(g2, TUFT, x - 7 * px, y, px, SOIL[soil], false);
            art(g2, TUFT, x + 4 * px, y - px, px, SOIL[soil], false);
        }
        glint(g2, e, x + (src.blunt ? 0 : lean > 0 ? -2 : 1) * px, y - 8 * px, px);
    }

    private static void toHand(GdxRenderer g2, Entity e, int x, int y, int high, float p, int degrees, int px, float shine) {
        GamePanel gp = e.gp;
        int hx = screenX(gp, gp.player.getCenterX(), px), hy = screenY(gp, gp.player.worldY + gp.tileSize / 2f, px);
        float way = p * p;
        flying(g2, e, x + Math.round((hx - x) * way / px) * px, y + Math.round(((hy - y) * way / px - high * p * (1.4f - p) * (1 - way))) * px, degrees, px, shine);
    }

    /** For a thrown sword: turned by so many degrees. */
    static void drawTurning(GdxRenderer g2, Entity e, int x, int y, int degrees, int px, float shine) { flying(g2, e, x, y, Math.round(degrees / 15f) * 15, px, shine); }

    /** A blade that is in something, straight down; the point x, y is where it goes in. */
    public static void drawStuck(GdxRenderer g2, Entity e, int x, int y, int degrees, int px) {
        Pose p = pose(e.down1, 1, 90 + degrees);
        int h = p.sprite.nativeHeight() * px;
        g2.drawImage(p.sprite, x - p.middle * px, y - h, p.sprite.nativeWidth() * px, h);
    }

    /** Held by somebody; at 0 degrees the blade points to the right. */
    public static void drawHeld(GdxRenderer g2, Entity e, int x, int y, int degrees, int px, float shine) { flying(g2, e, x, y, degrees, px, shine); }

    /** The same, glowing from the fire: heat goes from 0, as it is, to 1. */
    public static void drawHot(GdxRenderer g2, Entity e, int x, int y, int degrees, int px, Color glow, Color bright, float heat) {
        flying(g2, e, x, y, degrees, px, 0f);
        if (heat <= 0f) return;
        Sprite s = pose(e.down1, 0, Math.floorMod(degrees, 360)).sprite;
        int size = s.nativeWidth() * px;
        g2.drawImageTinted(s, x - size / 2, y - size / 2, size, size, glow, Math.min(1f, heat * 1.4f));
        g2.setBlendMode(GdxRenderer.BLEND_ADDITIVE);
        g2.drawImageTinted(s, x - size / 2, y - size / 2, size, size, bright, heat * 0.5f);
        g2.setBlendMode(GdxRenderer.BLEND_NORMAL);
    }

    /** The whole thing, turned around its middle. */
    private static void flying(GdxRenderer g2, Entity e, int x, int y, int degrees, int px, float shine) {
        Pose p = pose(e.down1, 0, Math.floorMod(degrees, 360));
        int size = p.sprite.nativeWidth() * px;
        g2.drawImage(p.sprite, x - size / 2, y - size / 2, size, size);
        if (shine > 0f) g2.drawImageFlash(p.sprite, x - size / 2, y - size / 2, size, size, shine);
    }

    private static void shield(GdxRenderer g2, Entity e, int x, int y, int up, int px) {
        int side = whim(e, 2) == 0 ? 1 : -1, since = e.lying - FLY / 2 - ROLL;
        if (since < 0) {                                      // it rolls on its edge, slower and slower
            int degrees = Math.round(e.fromX * way(e) / (px * 12f) * 57.3f / 15) * 15;
            flying(g2, e, x, y - up - 11 * px, degrees - 45, px, 0f);
            return;
        }
        if (e.pull > 0) {
            float p = Math.min(1f, e.pull / (float) (PULL_SHIELD - 2));
            toHand(g2, e, x, y - 9 * px, 20, p, -45, px, p < 0.4f ? 0.5f : 0f);
            return;
        }
        Ground ground = ground(e);
        int soil = soil(ground), tall = since < 2 * SWAYS.length ? SWAYS[since / 2] : (int) Math.round(TALL * 100);
        String[] prop = ground == Ground.STONE ? STONES : ground == Ground.WOOD ? STRAP : MOUND;
        int out = ground == Ground.WOOD ? 8 : 2, at = side > 0 ? -prop[0].length() - out : out; // behind the side it leans to
        art(g2, prop, x + at * px, y - (prop.length - 1) * px, px, SOIL[soil], side > 0);
        Pose p = pose(e.down1, side > 0 ? 2 : 3, tall);
        int w = p.sprite.nativeWidth() * px, h = p.sprite.nativeHeight() * px;
        g2.drawImage(p.sprite, x - p.middle * px, y + 3 * px - h, w, h);
        if (ground == Ground.GRASS) {
            art(g2, TUFT, x - 9 * px, y + 2 * px, px, SOIL[soil], false);
            art(g2, TUFT, x + 5 * px, y + 2 * px, px, SOIL[soil], true);
        }
        glint(g2, e, x + 4 * px, y - 10 * px, px);
    }

    private static int soil(Ground g) { return g == Ground.STONE ? 1 : g == Ground.WOOD ? 2 : 0; }

    /** A small light on the metal now and then, so that one sees it from far. Not on what nobody can take. */
    private static void glint(GdxRenderer g2, Entity e, int x, int y, int px) {
        long t = (now() + e.worldX * 7L + e.worldY * 3L) % 170;
        if (e.lying < 60 || e.pull > 0 || t > 11 || e.onlyDecoration) return;
        int arm = t < 3 || t > 8 ? 0 : t < 5 || t > 6 ? 1 : 2;
        g2.setColor(GLINT);
        g2.fillRect(x - arm * px, y, (2 * arm + 1) * px, px);
        g2.fillRect(x, y - arm * px, px, (2 * arm + 1) * px);
    }

    private static long now() { return System.nanoTime() / 16_666_667L; }

    /** Rare gear: specks of its colour that rise slowly and go out. */
    private static void sparks(GdxRenderer g2, Entity e, int x, int y, int px) {
        for (int i = 0; i < 4; i++) {
            long t = now() + i * 37L + e.worldX;
            int age = (int) (t % 150), turn = (int) (t / 150 % 1000);
            if (age > 105 || age > 80 && age / 4 % 2 == 0) continue;
            int sx = Math.floorMod(turn * 37 + i * 53 + e.worldY, 25) - 12 + (int) Math.round(Math.sin(age / 14.0 + i));
            g2.setColor(age < 12 || age > 60 ? e.glow : GLINT);
            g2.fillRect(x + sx * px, y - (4 + age / 5) * px, px, age < 60 ? 2 * px : px);
        }
    }

    /** Its light, at night and in dark places. */
    public static void addLight(environment.Lightning lightning, Entity e) {
        if (e.glow == null || e.lightSource) return;
        float beat = 0.7f + 0.08f * (float) Math.sin(now() % 100_000 / 40.0 + e.worldX);
        lightning.addLight(middle(e), foot(e) - e.gp.tileSize / 4, e.gp.tileSize * 7 / 4, e.glow, beat);
    }

    private static Color color(int rgb) { return new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255); }

    private static void art(GdxRenderer g2, String[] rows, int x, int y, int px, int[] soil, boolean mirrored) {
        for (int r = 0; r < rows.length; r++) {
            int w = rows[r].length();
            for (int c = 0; c < w; c++) {
                int k = rows[r].charAt(mirrored ? w - 1 - c : c) - '0';
                if (k < 1) continue;
                g2.setColor(k == 4 ? GRASS : k == 5 ? BLADE : COLORS.computeIfAbsent(soil[k - 1], GroundItem::color));
                g2.fillRect(x + c * px, y + r * px, px, px);
            }
        }
    }

    // ── The pictures ─────────────────────────────────────────────────────────

    /**
     * @param kind 0: whole and turned; 1: in the ground; 2 and 3: a shield that leans to the right or left
     * @param how  where the blade points, in degrees clockwise from the right, or how high the shield is, in %
     */
    private static Pose pose(Sprite s, int kind, int how) {
        Map<Integer, Pose> known = POSES.computeIfAbsent(s, k -> new HashMap<>());
        Pose p = known.get(kind * 1000 + how);
        if (p == null) known.put(kind * 1000 + how, p = make(source(s), kind, how));
        return p;
    }

    private static Pose make(Source s, int kind, int how) {
        double grow = s.w / 32.0;
        if (kind >= 2) {
            int side = kind == 2 ? 1 : -1;
            int[][] face = Turned.turn(s.inside, s.w, s.h, 40, Math.toRadians(side * 8), SHIELD, how / 100.0, 16, 16, grow, 1.7), thick = new int[40][40];
            for (int y = 0; y < 40; y++) for (int x = 0; x < 40; x++) thick[y][x] = face[y][x] != 0 ? face[y][x] : filled(face, x + side, y) || filled(face, x + 2 * side, y) ? s.side : 0;
            int[][] out = cropped(Turned.outline(thick, s.ink), 0);
            return new Pose(Turned.sprite(out), out[0].length / 2);
        }
        boolean shield = s.side != 0;
        double scale = shield ? SHIELD : SWORD;
        int[][] turned = Turned.outline(Turned.turn(s.inside, s.w, s.h, 48, Math.toRadians(how + 45), scale, scale, 16, 16, grow, shield ? 1.7 : 1), s.ink);
        if (kind == 0) return new Pose(Turned.sprite(turned), 24);
        int[][] out = cropped(turned, DEEP);
        int sum = 0, count = 0;
        for (int x = 0; x < out[0].length; x++) if (out[out.length - 1][x] != 0) { sum += x; count++; }
        return new Pose(Turned.sprite(out), count == 0 ? out[0].length / 2 : sum / count);
    }

    private static boolean filled(int[][] in, int x, int y) { return x >= 0 && x < in[y].length && in[y][x] != 0; }

    /** Without the empty edges, and without so many rows at the bottom. */
    private static int[][] cropped(int[][] in, int less) {
        int left = in[0].length, right = -1, top = in.length, bottom = -1;
        for (int y = 0; y < in.length; y++) {
            for (int x = 0; x < in[y].length; x++) {
                if (in[y][x] == 0) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        if (bottom < 0) return new int[1][1];
        int[][] out = new int[Math.max(1, bottom + 1 - top - less)][];
        for (int y = 0; y < out.length; y++) out[y] = java.util.Arrays.copyOfRange(in[top + y], left, right + 1);
        return out;
    }

    private static Source source(Sprite s) {
        Source known = SOURCES.get(s);
        if (known == null) SOURCES.put(s, known = read(s));
        return known;
    }

    private static Source read(Sprite s) {
        int w = s.nativeWidth(), h = s.nativeHeight(), head = 0, handle = 0, all = 0;
        int[] in = new int[w * h];
        Sprite.beginPixelBatch();
        try {
            for (int i = 0; i < in.length; i++) in[i] = s.getRGB(i % w, i / w);
        } catch (com.badlogic.gdx.utils.GdxRuntimeException e) {
            java.util.Arrays.fill(in, 0);                     // half-saved picture
        } finally {
            Sprite.endPixelBatch();
        }
        Map<Integer, Integer> often = new HashMap<>();
        int most = 0, side = 0xFF503828, ink = Turned.darkest(in);
        for (int i = 0; i < in.length; i++) {
            if ((in[i] >>> 24) < 128) { in[i] = 0; continue; }
            in[i] |= 0xFF000000;
            all++;
            if (i % w >= w / 2 && i / w < h / 2) head++;
            if (i % w < w / 2 && i / w >= h / 2) handle++;
            int n = Turned.light(in[i]) < Turned.light(ink) + 260 ? 0 : often.merge(in[i], 1, Integer::sum);
            if (n > most) { most = n; side = in[i]; }
        }
        boolean blade = head + handle > all * 0.7;            // a weapon lies along the diagonal
        side = 0xFF000000 | (side >> 16 & 255) * 11 / 20 << 16 | (side >> 8 & 255) * 11 / 20 << 8 | (side & 255) * 11 / 20;
        return new Source(Turned.inside(in, w, h, ink), w, h, ink, blade && head > 2 * handle, blade ? 0 : side);
    }
}
