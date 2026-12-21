package tile;

import audio.SFX;
import entity.Bits;
import entity.Critter;
import entity.Entity;
import entity.GoldDrop;
import entity.PieceArt;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/**
 * A plant (Tiled type "IT_GrassPatch"); which one says its property "variant", see {@link Plants}. Each of its leaves bends
 * above its root, in the wind and away from whoever walks through, stays down for a moment and springs back. Where people walk often it is
 * trodden flat and gets up slowly. Any weapon cuts it down to a {@link Stump}, and it is there again when the player comes back to the map.
 */
public class IT_GrassPatch extends interactiveTile {

    /** The sprite for the map editor. */
    public static Sprite spriteFor(String variant) { return Plants.icon(variant); }

    private static final int EMPTY = 60 * 60 * 10;     // ticks until there can be something in it again
    private static final float WAVE = 0.21f, BEND = 0.45f, GUST = 0.7f; // how far a leaf turns, about 12 and 26 degrees
    private static final int DOWN = 30;                                 // ticks it stays bent when nobody is there any more

    private static final int SHOES = 8;                // people are sorted by a line this far above the shoes one sees

    private final Plants.Kind kind;
    private final Plants.Look look;                    // null if there is no picture
    private final int lookIndex, dot, left, width, height;
    private int blows;                                 // it has taken already
    private final float seed, tall;                    // its own rhythm; high plants turn less, or their tops would fly
    private final int root;                            // below its worldY, for it may still be moved: who stands further up is behind it
    private final Color shade;                         // its own green, or null
    private float[] bent, to, speed;                   // how far each leaf is bent away, wants to be, and how fast it goes there, in radians
    private float blown, blownSpeed;                   // how far the wind has it now
    private int blownAt = -10;                         // the tick that was worked out
    private int stirredAt = -1000;                     // the last tick something hit it
    private float trodden;                             // how flat it was at that tick, 0 to 1; see flat()
    private int troddenAt;
    private final float[] lies;                        // and where to each leaf lies then, -1 to 1
    private Foot foot;
    private Stump stump;                               // what is left of it, or null
    private int down = -1, shake;                      // ticks since somebody was in it, or -1; ticks it still shakes
    private boolean touched;
    private int pushed;                                // ticks a blow still holds it
    private Back back;
    private int puffedAt = -1000, gaveAt = -EMPTY;
    private boolean bare;                              // the seeds are gone
    private float glow;

    public IT_GrassPatch(GamePanel gp, int col, int row) { this(gp, col, row, "default"); }

    public IT_GrassPatch(GamePanel gp, int col, int row, String variant) {
        super(gp, col, row);
        kind = Plants.of(variant);
        Plants.Look[] looks = Plants.looks(kind);
        int choices = kind.nature() == Plants.Nature.SEEDS ? Math.max(1, looks.length - 1) : Math.max(1, looks.length);
        int mix = col * 73856093 ^ row * 19349663;       // so that neighbours differ, and each place always has the same one
        mix = (mix ^ mix >>> 16) * 0x85ebca6b;
        mix = (mix ^ mix >>> 13) * 0xc2b2ae35;
        lookIndex = Math.floorMod(mix ^ mix >>> 16, choices);
        look = looks.length == 0 ? null : looks[lookIndex];
        dot = Math.max(1, (int) Math.round(gp.scale)) * Plants.DOT;
        width = look == null ? gp.tileSize : (int) Math.round(look.whole.getWidth() * gp.scale);
        height = look == null ? gp.tileSize : (int) Math.round(look.whole.getHeight() * gp.scale);
        left = kind.left() ? 0 : Math.floorDiv(gp.tileSize - width, 2 * dot) * dot;

        destructible = true;
        collision = kind.blocks();
        int ts = gp.tileSize, tall = Math.min(height, ts * 5 / 4), wide = width * 4 / 5;
        if (kind.blocks()) {
            int w = kind.solid()[Math.min(lookIndex, kind.solid().length - 1)] * dot, h = Math.max(ts / 4, Math.min(height, w) / 2);
            solidArea.setBounds((ts - w) / 2, ts - h - dot, w, h);
            setHurtRect(left + (width - wide) / 2, ts - tall, wide, tall);
        } else {
            solidArea.setBounds(left + (width - wide) / 2, ts - tall, wide, tall);
        }
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        int empty = look == null ? 0 : (look.whole.getHeight() - look.foot) * dot / Plants.DOT; // below it in its picture
        root = ts - empty - (hides() ? 0 : Math.min(3, height / dot / 8) * dot);  // its lowest leaves lie before the root
        depthSortYOffset = root - SHOES - solidArea.y - solidArea.height;
        seed = (col * 7 + row * 13) & 0xFF;
        this.tall = Math.min(1f, (float) Math.sqrt(16.0 * dot / height));
        shade = shadeOf(col, row, mix);
        bent = new float[look == null ? 0 : look.leaves.size()];
        to = new float[bent.length];
        speed = new float[bent.length];
        lies = new float[bent.length];
    }

    /** Neighbours are nearly the same, and further away it gets darker or warmer. */
    private Color shadeOf(int col, int row, int mix) {
        if (kind.light() != null || kind.nature() == Plants.Nature.MUSHROOM || kind.nature() == Plants.Nature.PUFF) return null;
        double wide = Math.sin(col * 0.31 + row * 0.12) * Math.sin(row * 0.37 - col * 0.09 + 1.7), own = (mix >>> 9 & 255) / 127.5 - 1;
        double v = Math.max(-1, Math.min(1, wide * 0.8 + own * 0.4)) * (kind.nature() == Plants.Nature.FLOWER ? 0.5 : 1);
        return v < 0 ? new Color(255 + (int) (v * 44), 255 + (int) (v * 30), 255 + (int) (v * 18)) : new Color(255, 255 - (int) (v * 12), 255 - (int) (v * 58));
    }

    public Plants.Kind kind() { return kind; }

    /** Whoever stands in it is hard to see, unless it is trodden {@link #flat}. */
    public boolean hides() { return kind.nature() == Plants.Nature.TALL; }

    /** Whether this point on the ground is in it. */
    public boolean isAt(int x, int y) { return x >= worldX && x < worldX + gp.tileSize && y >= worldY && y < worldY + gp.tileSize; }

    // ── Being hit ────────────────────────────────────────────────────────────

    @Override
    public boolean isCorrectItem(Entity entity) { return entity.currentWeapon != null; }

    /** A blow of this strength (1 is a normal one). True if that was the end of it. */
    public boolean falls(int strength, Entity by) {
        blows += strength;
        if (blows >= kind.hits()) return true;
        shake = SHAKE;
        if (look != null) leaves(4);
        gp.playSE(SFX.STEP_GRASS, 0.9f, 0.8f);
        return false;
    }

    private void leaves(int count) {
        Bits.breakUp(gp, "plant:" + kind.id() + lookIndex, look.whole, PieceArt.Kind.PLANT, middle(), worldY + gp.tileSize - 4, Math.min(width, gp.tileSize * 3 / 2),
            Math.min(height, gp.tileSize), Math.max(1, (int) Math.round(gp.scale)), count);
    }

    public int middleX() { return middle(); }
    private int middle() { return worldX + left + width / 2; }

    /** It is cut: leaves in its own colours, and sometimes there was something in it. */
    public void spawnDestroyBurst() {
        gp.mapManager.cut(this);
        if (look == null) return;
        stump = new Stump(kind, look, left, gp.tileSize - height, dot, hides() ? halfTile() : 0, shade, worldX * 31L + worldY * 17L, gp.ticks());
        leaves(kind.blocks() ? 14 : 9);
        gp.playSE(SFX.STEP_GRASS, kind.blocks() ? 1f : 0.7f, kind.blocks() ? 0.9f : 1.5f);
        if (kind.nature() == Plants.Nature.SEEDS && !bare) seeds();
        if (kind.nature() == Plants.Nature.PUFF) puff();
        if (gp.multiplayerMode || gp.ticks() - gaveAt < EMPTY) return;
        if (giveSomething()) gaveAt = gp.ticks();
        else if (Math.random() * 100 < Plants.critter) Critter.comesOut(gp, kind, middle(), worldY + gp.tileSize - 8);
    }

    private boolean giveSomething() {
        int foot = worldY + gp.tileSize - 4;
        double luck = Math.random() * 100;
        if (luck < kind.fruit()) return lay(new object.OBJ_Fruit(gp, 0.6f, (float) Math.random() * 0.8f - 0.4f));
        luck = Math.random() * 100;
        if (kind.item() != null && luck < kind.itemChance()) {
            Entity item = data.ItemFactory.create(gp, kind.item());
            return item != null && lay(item);
        }
        luck = Math.random() * 100;
        if (luck < Plants.coin) {
            GoldDrop.scatter(gp, 1, middle(), foot);
            return true;
        }
        return luck < Plants.coin + Plants.heart && gp.player.life < gp.player.maxLife && lay(new object.OBJ_Heart(gp));
    }

    private boolean lay(Entity item) {
        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] != null) continue;
            item.worldX = middle() - gp.tileSize / 2;
            item.worldY = worldY;
            gp.obj[i] = item;
            return true;
        }
        return false;
    }

    /** Whole again, as the player comes back to the map. */
    public void grow() {
        blows = 0;
        stump = null;
        trodden = 0f;
        java.util.Arrays.fill(bent, 0f);
        java.util.Arrays.fill(to, 0f);
        java.util.Arrays.fill(speed, 0f);
        down = -1;
        shake = pushed = 0;
        glow = 0f;
        bare = false;
    }

    // ── Moving ───────────────────────────────────────────────────────────────

    @Override
    public void update() {
        super.update();
        int ts = gp.tileSize, cx = middle();
        if (shake > 0) shake--;
        Plants.Feet in = null;
        for (Plants.Feet f : Plants.walkers(gp)) if (reaches(f.at())) { in = f; break; }
        if (in != null) {
            if (pushed == 0) aside(in.at());
            tread(in);
            down = 0;
            if (!touched) {
                feel();
                gp.stirring.rustle(kind.sound(), in, cx);
            }
        } else if (pushed > 0) {
            down = pushed == 1 ? DOWN : 0;             // and up again at once
        } else if (down >= 0 && ++down > DOWN) {
            java.util.Arrays.fill(to, 0f);
        }
        touched = in != null;
        if (pushed > 0) pushed--;
        float quick = 0.24f * (float) Math.sqrt(kind.stiff()) * (0.4f + 0.6f * tall);
        if (down >= 0) {
            float most = 0f;
            boolean free = down > DOWN;
            for (int i = 0; i < bent.length; i++) {
                Plants.Leaf l = look.leaves.get(i);
                float own = quick * (l.head() ? 0.85f : l.number() % 2 == 0 ? 1.08f : 0.94f) * (pushed > 0 ? 1.7f : 1f);
                speed[i] += (to[i] - bent[i]) * own * own - speed[i] * 2 * own * (free ? LOOSE : HELD);
                bent[i] += speed[i];
                most = Math.max(most, Math.abs(bent[i]) + Math.abs(speed[i]) * 8);
            }
            if (free && most < 0.006f) {
                java.util.Arrays.fill(bent, 0f);
                java.util.Arrays.fill(speed, 0f);
                down = -1;
            }
        }
        if (gp.isEntityInViewport(this, ts * 2)) {
            float wind = gp.weather.leanPlants(worldX, worldY);
            if (gp.ticks() - blownAt > 3) {                                  // it was out of sight
                blown = wind;
                blownSpeed = 0f;
            }
            blownAt = gp.ticks();
            float own = quick * 0.75f;
            blownSpeed += (wind - blown) * own * own - blownSpeed * 2 * own * 0.32f;
            blown += blownSpeed;
        }
        if (kind.nature() == Plants.Nature.GLOW) {
            double d = Math.hypot(gp.player.getCenterX() - cx, gp.player.getCenterY() - (worldY + ts / 2));
            glow += ((d < ts * 3 ? 1f : 0f) - glow) * 0.07f;
        }
    }

    private static final float LOOSE = 0.2f, HELD = 0.8f;              // 1 comes to rest without swinging past

    private boolean reaches(gfx.geom.Rect r) {
        int ts = gp.tileSize, half = classic() ? ts / 2 : Math.max(ts / 5, Math.min(width, ts * 5 / 4) / 2) + (kind.blocks() ? 6 : 0);
        int mid = classic() ? worldX + ts / 2 : middle();
        return r.x < mid + half && r.x + r.width > mid - half && r.y < worldY + ts + (classic() ? 0 : 4) && r.y + r.height > worldY + (classic() ? 0 : ts / 4);
    }

    /** The two blades of the first maps move as they always have. */
    private boolean classic() { return kind.id().equals("blades"); }

    private static final float PRESS = 0.34f;                              // of being flat, for each tile that somebody walks in it
    private static final int LIE = 60 * 9, RISE = 60 * 70;                 // ticks it stays flat, and until it is all up again
    private static final float TILT = 0.68f, FLAT = 1.22f, CURL = 0.3f;    // how far it lies then: from the foot on (high grass all the way), and further up

    /** How flat people have trodden it, 0 to 1. It gets up slowly, seen or not. */
    public float flat() {
        return trodden == 0f ? 0f : Math.max(0f, trodden - Math.max(0, gp.ticks() - troddenAt - LIE) / (float) RISE);
    }

    /** Each step on it presses it further down, the way they go; those who go up or down part it. */
    private void tread(Plants.Feet by) {
        if (kind.blocks() || kind.nature() == Plants.Nature.MUSHROOM || kind.nature() == Plants.Nature.PUFF || by.speed() < 0.5) return;
        gfx.geom.Rect r = by.at();
        int ts = gp.tileSize, x = r.x + r.width / 2, y = r.y + r.height / 2;
        if (Math.abs(x - middle()) > Math.max(ts / 3, Math.min(width, ts) / 2) || y < worldY + ts / 8 || y > worldY + ts + ts / 8) return;
        float was = flat(), step = (float) by.speed() / ts;
        trodden = Math.min(1f, was + step * PRESS);
        troddenAt = gp.ticks();
        boolean along = Math.abs(by.vx()) > Math.abs(by.vy()) * 0.4;
        float turn = was < 0.05f ? 1f : Math.min(1f, step * 2.5f);
        for (int i = 0; i < lies.length; i++) {
            Plants.Leaf l = look.leaves.get(i);
            if (l.head()) {
                for (int s = 0; s < i; s++) if (look.leaves.get(s).number() == l.number()) { lies[i] = lies[s]; break; }
                continue;
            }
            float own = (l.number() % 3 == 0 ? 1f : l.number() % 3 == 1 ? 0.8f : 0.9f) * (0.55f + 0.45f * tall), away = middle() + l.middle() * width * 0.3f - x;
            float to = along ? by.vx() > 0 ? own : -own : hides() ? l.number() % 2 == 0 ? own : -own : away > 0 || away == 0 && l.number() % 2 == 1 ? own : -own;
            if (!along) to *= 0.85f;
            lies[i] += (to - lies[i]) * turn;
        }
    }

    /** Every leaf turns away from these feet, the near ones most. In the middle of it they open to both sides. */
    private void aside(gfx.geom.Rect feet) {
        float at = feet.x + feet.width / 2f, ts = gp.tileSize;
        for (int i = 0; i < to.length; i++) {
            Plants.Leaf l = look.leaves.get(i);
            if (l.head()) {                                                  // where its stem goes; stems come first
                for (int s = 0; s < i; s++) if (look.leaves.get(s).number() == l.number()) { to[i] = to[s]; break; }
                continue;
            }
            float away = classic() ? worldX + ts / 2 - at : middle() + l.middle() * width * 0.3f - at;
            float much = classic() ? l.number() == 0 ? 1f : 0.75f : (1f - 0.4f * Math.min(1f, Math.abs(away) / ts)) * Math.min(1f, Math.abs(away) / 14f) * tall; // right over the feet it stays up
            if (kind.blocks()) much *= l.behind() ? 0f : 0.25f;
            else if (l.behind()) much *= 0.45f;
            if (kind.nature() == Plants.Nature.MUSHROOM || kind.nature() == Plants.Nature.PUFF) much *= 0.3f;
            to[i] = (away > 0 || away == 0 && l.number() % 2 == 1 ? BEND : -BEND) * much;
        }
    }

    /**
     * A blow goes past, or something rushes by: it bends that way, and comes back softly.
     * @param way  how far to the right (1) or left (-1) it goes; what goes up or down opens it to its own side
     * @param hard 1 is a good blow
     * @param hold ticks until it may come back
     */
    public void push(double way, int side, float hard, int hold) {
        if (look == null || hard <= 0f) return;
        double go = Math.abs(way) > 0.3 ? way : side * 0.45 + way * 0.5;
        for (int i = 0; i < to.length; i++) {
            Plants.Leaf l = look.leaves.get(i);
            if (l.head()) {
                for (int s = 0; s < i; s++) if (look.leaves.get(s).number() == l.number()) { to[i] = to[s]; break; }
                continue;
            }
            float much = tall * Math.min(1.2f, hard) * (l.number() % 2 == 0 ? 1f : 0.82f);
            if (kind.blocks()) much *= l.behind() ? 0f : 0.3f;
            else if (l.behind()) much *= 0.5f;
            if (kind.nature() == Plants.Nature.MUSHROOM || kind.nature() == Plants.Nature.PUFF) much *= 0.3f;
            to[i] = (float) go * BEND * 1.25f * much;
        }
        stirredAt = gp.ticks();
        pushed = Math.max(pushed, hold);
        down = 0;
        if (kind.blocks()) shake = SHAKE;
        if (kind.nature() == Plants.Nature.SEEDS && !bare && hard > 0.7f) seeds();
    }

    /** Nothing has hit it for a while. */
    public boolean isCalm() { return gp.ticks() - stirredAt > 24; }
    public int wide() { return look == null ? 0 : look.whole.getWidth() * dot / Plants.DOT; }

    /** Somebody has just walked into it. */
    private void feel() {
        if (kind.nature() == Plants.Nature.SEEDS && !bare) seeds();
        if (kind.nature() == Plants.Nature.PUFF && gp.ticks() - puffedAt > 100) puff();
    }

    private void seeds() {
        bare = true;
        Bits.seeds(gp, middle(), worldY + gp.tileSize, height * 3 / 4, gp.weather.lean(worldX, worldY));
    }

    private void puff() {
        puffedAt = gp.ticks();
        shake = SHAKE;
        Bits.smoke(gp, middle(), worldY + gp.tileSize - height / 2, SPORES, 11);
    }

    private static final Color SPORES = new Color(226, 140, 84);

    private static final int SHAKE = 22;
    private static final long START = System.nanoTime();

    /** How far a leaf is turned now, in radians, to the right. */
    private float angle(Plants.Leaf l, int i, int shift, float wind) {
        int n = l.number() + shift;
        double t = (System.nanoTime() - START) * 60e-9;        // ticks
        float a = turn(seed, n, l.head() ? t - 26 : t);
        float push = wind * GUST * (n % 2 == 0 ? 1f : 0.8f);
        if (!classic()) {
            float loose = kind.sway() * tall * (0.75f + 0.5f * Math.abs(l.middle()));
            if (l.behind()) loose *= kind.blocks() ? 0f : 0.45f;
            a *= loose * gp.weather.stir();
            push *= loose;
            if (shake > 0 && !(l.behind() && kind.blocks())) a += (float) Math.sin(shake * 0.9 + n) * 0.11f * tall * shake / SHAKE;
        }
        float flat = flat(), loose = 1f - 0.7f * flat;                         // what lies on the ground hardly moves
        return (a + push) * loose + (shift == 0 ? bent[i] : bent[i] * 0.6f) * (1f - 0.5f * flat) + lies[i] * flat * CURL;
    }

    /** The slow swing of leaf n in still air; t in ticks. */
    static float turn(float seed, int n, double t) {
        double speed = n % 2 == 0 ? 0.018 + seed % 17 * 0.0012 : 0.022 + seed % 11 * 0.0015;
        return (float) Math.sin(seed * 0.0245 + n * 1.1 + t * speed) * WAVE;
    }

    /** High grass has a second row in the middle of its tile: people can stand between the two. */
    private static final class Back extends Entity {
        final IT_GrassPatch plant;

        Back(GamePanel gp, IT_GrassPatch plant) {
            super(gp);
            this.plant = plant;
            solidArea.setBounds(0, gp.tileSize, 0, 0);
            depthSortYOffset = plant.root - SHOES - gp.tileSize - plant.halfTile();
        }

        @Override public boolean isRooted() { return true; }

        @Override public void draw(GdxRenderer g2) { plant.drawBack(g2); }
    }

    private int halfTile() { return gp.tileSize / 2 / dot * dot; }

    /** The row behind it, sorted by itself; null if it has none. */
    public Entity back() {
        if (look == null || !hides()) return null;
        if (back == null) back = new Back(gp, this);
        back.worldX = worldX;
        back.worldY = worldY;
        return back;
    }

    /** It grows here: below a high bridge, never on it. */
    @Override public boolean isRooted() { return true; }

    private int left() { return worldX - gp.getCamWorldX() + gp.player.screenX + left; }
    private int top() { return worldY - gp.getCamWorldY() + gp.player.screenY + gp.tileSize - height; }

    private boolean inView(int x, int y) {
        int room = gp.tileSize / 2;
        return x + width + room > 0 && x - room < gp.screenWidth && y + height > 0 && y - room < gp.screenHeight;
    }

    public void drawBack(GdxRenderer g2) {
        if (look == null || !hides()) return;
        Plants.Look[] all = Plants.looks(kind);
        int x = left(), y = top() - halfTile();
        if (inView(x, y)) paint(g2, all[(lookIndex + 1) % all.length], x, y, shade, 0.9f, 2);
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (look == null) return;
        int x = left(), y = top();
        if (!inView(x, y)) return;
        float bright = kind.nature() == Plants.Nature.GLOW ? 1f - 0.45f * (1f - glow) : 1f;
        paint(g2, bare ? Plants.looks(kind)[kind.looks() - 1] : look, x, y, shade, bright, 0);
        Foot f = foot();
        for (int i = 0; i < f.parts.size(); i++) {
            int[] p = f.parts.get(i);
            g2.drawBlock(x - left + p[0], y + height - gp.tileSize + p[1], p[2], p[3], f.colors.get(i));
        }
    }

    private void paint(GdxRenderer g2, Plants.Look look, int x, int y, Color tint, float bright, int shift) {
        float wind = gp.ticks() - blownAt > 3 ? gp.weather.leanPlants(worldX, worldY) : blown;
        int stem = 0;
        float flat = flat();
        for (int i = 0; i < look.leaves.size(); i++) {
            Plants.Leaf l = look.leaves.get(i);
            float a = Math.max(-1f, Math.min(1f, angle(l, Math.min(i, bent.length - 1), shift, wind))) * CURVE;
            if (l.head()) for (int s = 0; s < i; s++) if (look.leaves.get(s).number() == l.number()) {
                stem = Math.round(look.leaves.get(s).rootY());
                break;
            }
            float tilt = lies.length == 0 ? 0f : lies[Math.min(i, lies.length - 1)] * flat * (hides() ? FLAT : TILT);
            a = Math.max(-1.57f - tilt, Math.min(1.57f - tilt, a));             // never down into the ground
            bend(g2, l, x, y, tilt, a, l.head() ? stem : 0, tint, bright);
        }
    }

    private static final float CURVE = 1.55f;          // a bow leans less than something stiff turned as far

    /**
     * Bends a leaf by its rows: the ground holds the lowest, and each further up leans more. Every row moves by whole pixels.
     * @param tilt how far it lies from the foot on, in radians
     * @param a    how much further its tip turns
     * @param stem of a head: how high its stem is, in pixels of the picture; it is carried by the end of that
     */
    private void bend(GdxRenderer g2, Plants.Leaf l, int x, int y, float tilt, float a, int stem, Color tint, float bright) {
        Sprite p = l.picture();
        int size = dot / Plants.DOT, rows = p.getHeight() / Plants.DOT, left = x + l.x() * size, top = y + l.y() * size, w = p.getWidth() * size;
        float high = (stem > 0 ? stem : l.rootY()) * size;
        if (Math.abs(a) < 0.004f) a = 0.004f;
        if (Math.abs(a) < 0.005f && Math.abs(tilt) < 0.004f || high <= 0) {
            g2.drawImageRows(p, 0, p.getHeight(), left, top, w, p.getHeight() * size, tint, bright);
            return;
        }
        if (stem > 0) {
            float s = Math.min(high, l.rootY() * size - p.getHeight() * size / 2f);
            g2.drawImageRows(p, 0, p.getHeight(), left + Math.round(aside(s, high, tilt, a)), top + Math.round(s - up(s, high, tilt, a)), w, p.getHeight() * size, tint, bright);
            return;
        }
        int from = 0, wasX = 0, wasY = 0;
        for (int r = 0; r <= rows; r++) {                                    // rows that move alike are drawn as one
            int dx = 0, dy = 0;
            if (r < rows) {
                float s = high - (r + 1) * dot;                              // the lower edge of this row above the ground
                if (s > 0) {
                    dx = Math.round(aside(s + dot / 2f, high, tilt, a));
                    dy = Math.round(s - up(s, high, tilt, a));
                }
            }
            if (r > 0 && r < rows && dx == wasX && dy == wasY) continue;
            if (r > 0) g2.drawImageRows(p, from * Plants.DOT, (r - from) * Plants.DOT, left + wasX, top + from * dot + wasY, w, (r - from) * dot, tint, bright);
            from = r;
            wasX = dx;
            wasY = dy;
        }
    }

    /** A bow that leaves the ground at this tilt (0 is upright): how far to the side, and how high up, it is after s of its length. */
    static float aside(float s, float high, float tilt, float a) { return high * (float) (Math.cos(tilt) - Math.cos(tilt + a * s / high)) / a; }
    static float up(float s, float high, float tilt, float a) { return high * (float) (Math.sin(tilt + a * s / high) - Math.sin(tilt)) / a; }

    // ── What is left ─────────────────────────────────────────────────────────

    /** Drawn on the ground, below everybody, once it is cut. */
    public void drawStump(GdxRenderer g2) {
        if (stump == null || !gp.isEntityInViewport(this, gp.tileSize)) return;
        int x = left() - left, y = top() + height - gp.tileSize;
        stump.drawShadow(g2, x, y);
        stump.draw(g2, x, y, gp.ticks());
    }

    // ── The foot ─────────────────────────────────────────────────────────────

    /** Blades of the lawn before its foot, or crumbs of earth, as {x, y, width, height} from its place, and their colours. They never move. */
    private static final class Foot {
        int x, y, checked;
        int ground;                                    // the colour it was made for
        final java.util.List<int[]> parts = new java.util.ArrayList<>();
        final java.util.List<Color> colors = new java.util.ArrayList<>();
        void add(int x, int y, int w, int h, Color c) {
            parts.add(new int[] { x, y, w, h });
            colors.add(c);
        }
    }

    private Foot foot() {
        if (foot != null && foot.x == worldX && foot.y == worldY && !(gp.mapEditor.isActive() && gp.ticks() - foot.checked > 30)) return foot;
        Color c = gp.tileM.groundColorAt(middle(), Math.min(worldY + root, worldY + gp.tileSize) - 2 * dot);
        int rgb = c == null ? 0 : c.getRed() << 16 | c.getGreen() << 8 | c.getBlue();
        if (foot == null || foot.x != worldX || foot.y != worldY || foot.ground != rgb) {
            foot = new Foot();
            foot.x = worldX;
            foot.y = worldY;
            foot.ground = rgb;
            if (c != null && !hides()) grow(foot, c);
        }
        foot.checked = gp.ticks();
        return foot;
    }

    private static Color light(Color c, double k) {
        return new Color((int) Math.min(255, c.getRed() * k), (int) Math.min(255, c.getGreen() * k), (int) Math.min(255, c.getBlue() * k));
    }

    private void grow(Foot f, Color c) {
        TileManager.Ground on = gp.tileM.groundAt(Math.floorDiv(middle(), gp.tileSize), Math.floorDiv(worldY + gp.tileSize / 2, gp.tileSize));
        boolean grass = c.getGreen() > c.getRed() * 0.9 && c.getGreen() > c.getBlue() * 1.15;
        boolean earth = !grass && c.getRed() > c.getBlue() * 1.3;
        if (on == TileManager.Ground.STONE || on == TileManager.Ground.WOOD || on == TileManager.Ground.WATER || !grass && !earth) return;
        java.util.Random r = new java.util.Random(worldX * 31L + worldY * 17L + lookIndex);
        Color[] shades = grass ? new Color[] { light(c, 0.8), light(c, 0.9), light(c, 1.12) } : new Color[] { light(c, 0.72), light(c, 1.16) };
        int top = gp.tileSize - height, l = -1, e = -1;
        for (int i = 0; i < look.line.length; i++) if (look.line[i] >= 0) {
            if (l < 0) l = i;
            e = i;
        }
        if (l < 0) return;
        int step = grass ? Math.max(2, Math.round((e - l + 1) / 7f)) : Math.max(4, (e - l + 1) / 3);
        for (int i = l + r.nextInt(2); i <= e; i += Math.max(2, step + r.nextInt(3) - 1)) {
            boolean hollow = look.line[i] < 0;                               // between thin stems
            if (hollow && Math.abs(i - (l + e) / 2) > (e - l) / 3) continue;
            int x = left + i * dot, y = top + ((hollow ? look.foot / Plants.DOT - 1 : look.line[i]) + (r.nextInt(3) == 0 ? 1 : 0)) * dot; // the row below the leaves
            Color own = shades[r.nextInt(shades.length)];
            if (grass) {
                int high = 1 + r.nextInt(3), side = r.nextInt(3) - 1;
                f.add(x, y - (high - 1) * dot, dot, high * dot, own);
                if (high > 1 && side != 0) f.add(x + side * dot, y - high * dot, dot, dot, own);
                if (r.nextInt(2) == 0) f.add(x + dot, y, dot, dot, own);
            } else {
                f.add(x, y, r.nextInt(2) == 0 ? 2 * dot : dot, dot, own);
            }
        }
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (look == null || !inView(left(), top())) return;
        int foot = root + top() - gp.tileSize + height, px = Math.max(1, dot / 2);
        if (hides()) entity.GroundShadow.strip(g2, left(), foot - 2 * px, width, px);
        else {
            float lean = 0f;
            for (int i = 0; i < bent.length; i++) lean += (bent[i] + lies[i] * flat() * TILT) / bent.length;
            entity.GroundShadow.under(g2, look.shadow, left(), top(), dot, Math.round((lean + blown * GUST * kind.sway()) * dot * 1.2f));
        }
    }

    public void addLight(environment.Lightning light) {
        if (kind.light() == null || glow < 0.02f && !gp.isEntityInViewport(this, gp.tileSize) || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        float beat = 0.04f * (float) Math.sin(gp.ticks() / 30.0 + worldX);
        light.addLight(middle(), worldY + gp.tileSize - Math.min(height, gp.tileSize) / 2, Math.round(gp.tileSize * (0.8f + 1.5f * glow)), kind.light(), 0.16f + (0.55f + beat) * glow);
    }

    @Override
    public gfx.geom.Rect artBounds() { return new gfx.geom.Rect(worldX + left, worldY + gp.tileSize - height, width, height); }

    @Override public Color getParticleColor() { return new Color(90, 150, 70); }
}
