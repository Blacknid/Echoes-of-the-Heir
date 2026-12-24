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
 * trodden flat and gets up slowly. A blow cuts it down to a {@link Stump}, a bush only a strong one, and it grows again after a while
 * or when the player comes back to the map; {@link Plants.WhenHit} says otherwise. {@link map.MapManager} has those that are not whole.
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
    private int puffedAt = -1000, gaveAt = -EMPTY;     // the second by the clock of the plants

    private enum State { WHOLE, BURNS, CUT, GROWS }
    /** What becomes of a plant that is not whole. */
    public enum Turn { NONE, BURNT_DOWN, COMES_UP, WHOLE }

    private static final int BURN = 100;               // ticks it is on fire
    private static final int BUSH_RESTS = 60 * 72, BUSH_GROWS = 60 * 18, RESTS = 60 * 51, GROWS = 60 * 9; // until it comes up again, and until it is whole
    private State state = State.WHOLE;
    private int since, rests;                          // by the clock of the plants
    private int sunk;                                  // dots of it that are still in the ground
    private boolean gone;                              // for good
    /** Its own answer to blows, or null for that of the map. */
    public Plants.WhenHit whenHit;
    private boolean bare;                              // the seeds are gone
    private float glow;

    public IT_GrassPatch(GamePanel gp, int col, int row) { this(gp, col, row, "default"); }

    public IT_GrassPatch(GamePanel gp, int col, int row, String variant) {
        super(gp, col, row);
        kind = Plants.of(variant);
        Plants.Look[] looks = Plants.looks(kind);
        int choices = kind.nature() == Plants.Nature.SEEDS || kind.picked() ? Math.max(1, looks.length - 1) : Math.max(1, looks.length);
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

    private Plants.WhenHit rule() { return whenHit != null ? whenHit : gp.mapManager.plantsWhenHit; }

    /**
     * A blow hits it.
     * @param strong enough for a bush
     * @param fire   sets it on fire
     * @param way    where the blade goes, as an angle
     * @return true if it is cut and has to go from the map
     */
    public boolean hit(boolean strong, boolean fire, double way) {
        if (state == State.BURNS) return false;
        boolean safe = rule() == Plants.WhenHit.PROTECTED, cut = !safe && !fire && (strong || !kind.blocks());
        if (cut) {
            fall(way);
            return true;
        }
        search(true, way);
        push(Math.cos(way), Math.cos(way) < 0 ? -1 : 1, 1.2f, 10);
        shake = SHAKE;
        leaves(strong ? 9 : 5, way);
        rustle(kind.blocks() ? 0.6f : 0.45f, kind.blocks() ? 1f : 1.25f);
        if (kind.nature() == Plants.Nature.PUFF && gp.ticks() - puffedAt > 40) puff();
        if (fire) ignite();
        return false;
    }

    /** An arrow goes through it: it bends and loses a few leaves, no more. */
    public void brush(double way) {
        if (state == State.BURNS || !isUp()) return;
        push(Math.cos(way), Math.cos(way) < 0 ? -1 : 1, 0.9f, 6);
        shake = SHAKE;
        leaves(kind.blocks() ? 4 : 2, way);
        rustle(0.35f, 1.3f);
        if (kind.nature() == Plants.Nature.PUFF && gp.ticks() - puffedAt > 40) puff();
    }

    private void rustle(float loud, float high) {
        gp.playSE(SFX.HIT_PLANT + (int) (Math.random() * 3), loud, high * (0.92f + 0.16f * (float) Math.random()));
    }

    /** It catches fire, unless it is protected. */
    public void ignite() {
        if (state == State.BURNS || state == State.CUT || rule() == Plants.WhenHit.PROTECTED) return;
        state = State.BURNS;
        since = gp.mapManager.plantClock();
        if (kind.picked()) gaveAt = since;                                  // the berries burn with it
        settle();
        gp.playSE(SFX.CUT, 0.35f, 0.6f);
    }

    public boolean isBurning() { return state == State.BURNS; }

    /** From now on the map looks after it. */
    private void settle() {
        gone = rule() == Plants.WhenHit.GONE;
        if (gone) gp.eHandler.mark(mark());
        gp.mapManager.cut(this);
    }

    private String mark() { return "cut_" + worldX + "_" + worldY; }

    /** Cut for good some time ago. */
    public boolean wasCutForGood() { return state == State.WHOLE && rule() == Plants.WhenHit.GONE && gp.eHandler.isMarked(mark()); }

    /** Only the stubs of it, as if cut long ago. */
    public void stayCut() {
        settle();
        lie(false);
    }

    private void lie(boolean burnt) {
        state = State.CUT;
        since = gp.mapManager.plantClock();
        rests = (int) ((kind.blocks() ? BUSH_RESTS : RESTS) * (0.82 + Math.random() * 0.36)) * (burnt ? 3 : 1);
        sunk = 0;
        if (look != null) stump = new Stump(kind, look, left, gp.tileSize - height, dot, hides() ? halfTile() : 0, shade, worldX * 31L + worldY * 17L, gp.ticks(), burnt);
    }

    /** How many dots of it are above the ground when it is whole. */
    private int high() {
        float most = 1f;
        if (look != null) for (Plants.Leaf l : look.leaves) most = Math.max(most, l.rootY());
        return (int) Math.ceil(most / Plants.DOT);
    }

    /** One tick while it is not whole. now is the clock of the plants, which stands still when the game does. */
    public Turn progress(int now) {
        switch (state) {
            case BURNS -> {
                if ((now - since) % 14 == 7 && gp.isEntityInViewport(this, gp.tileSize)) Bits.smoke(gp, middle(), worldY + gp.tileSize - Math.min(height, gp.tileSize), SMOKE, 2);
                if (now - since < BURN) return Turn.NONE;
                if (gp.isEntityInViewport(this, gp.tileSize)) Bits.smoke(gp, middle(), worldY + gp.tileSize - Math.min(height, gp.tileSize) / 2, SMOKE, kind.blocks() ? 7 : 4);
                lie(true);
                return Turn.BURNT_DOWN;
            }
            case CUT -> {
                if (gone || now - since < rests) return Turn.NONE;
                fresh();
                state = State.GROWS;
                since = now;
                sunk = high();
                collision = false;
                return Turn.COMES_UP;
            }
            case GROWS -> {
                int all = high(), want = Math.max(0, all - (int) ((long) all * (now - since) / (kind.blocks() ? BUSH_GROWS : GROWS)));
                if (want >= sunk) return Turn.NONE;
                if (kind.blocks() && !collision && want <= all / 2) {
                    if (isOccupied()) {                                      // it waits until they are gone
                        since++;
                        return Turn.NONE;
                    }
                    collision = true;
                }
                sunk = want;
                if (sunk > 0) return Turn.NONE;
                stump = null;
                state = State.WHOLE;
                return Turn.WHOLE;
            }
            default -> { return Turn.WHOLE; }
        }
    }

    private static final Color SMOKE = new Color(92, 84, 84), CHARRED = new Color(74, 52, 46);

    /** Whether somebody, or something that is in the way, is where it wants to stand. */
    private boolean isOccupied() {
        gfx.geom.Rect r = new gfx.geom.Rect(worldX + solidArea.x - 4, worldY + solidArea.y - 4, solidArea.width + 8, solidArea.height + 8);
        if (isIn(gp.player, r)) return true;
        for (Entity e : gp.monster) if (e != null && e.alive && isIn(e, r)) return true;
        for (Entity e : gp.npc) if (isIn(e, r)) return true;
        for (Entity e : gp.obj) if (e != null && e.collision && isIn(e, r)) return true;
        for (Entity e : gp.iTile) if (e instanceof Breakable && isIn(e, r)) return true;
        return false;
    }

    private boolean isIn(Entity e, gfx.geom.Rect r) {
        return e != null && r.intersects(e == gp.player ? e.ground() : new gfx.geom.Rect(e.worldX + e.solidArea.x, e.worldY + e.solidArea.y, e.solidArea.width, e.solidArea.height)) && !gp.eHandler.secrets.decks.apart(e, this);
    }

    /** High enough to be seen as a whole one. */
    public boolean isUp() { return sunk == 0 || sunk * 3 < high(); }

    private void leaves(int count, double way) {
        if (look == null) return;
        boolean picked = kind.picked() && isEmpty();
        Bits.breakUp(gp, "plant:" + kind.id() + (picked ? -1 : lookIndex), picked ? Plants.looks(kind)[kind.looks() - 1].whole : look.whole, PieceArt.Kind.PLANT, middle(), worldY + gp.tileSize - 4, Math.min(width, gp.tileSize * 3 / 2),
            Math.min(height, gp.tileSize), Math.max(1, (int) Math.round(gp.scale)), count, way);
    }

    public int middleX() { return middle(); }
    private int middle() { return worldX + left + width / 2; }

    public void spawnDestroyBurst() { fall(Math.atan2(worldY + gp.tileSize / 2 - gp.player.getCenterY(), middle() - gp.player.getCenterX())); }

    /** It is cut: leaves in its own colours, and sometimes there was something in it. */
    private void fall(double way) {
        search(false, way);
        settle();
        lie(false);
        leaves(kind.blocks() ? 16 : 9, way);
        rustle(kind.blocks() ? 0.8f : 0.5f, kind.blocks() ? 0.8f : 1.3f);
        if (kind.nature() == Plants.Nature.SEEDS && !bare) seeds();
        if (kind.nature() == Plants.Nature.PUFF) puff();
    }

    private boolean isEmpty() { return gp.mapManager.plantClock() - gaveAt < EMPTY; }

    /** The first blow finds what is in it, if anything; then there is nothing for a while. stays: it is not cut. */
    private void search(boolean stays, double way) {
        if (isEmpty()) return;
        gaveAt = gp.mapManager.plantClock();
        if (kind.picked()) Bits.berries(gp, middle(), worldY + gp.tileSize - 6, width / 2, height / 2, way);
        if (gp.multiplayerMode) return;
        this.stays = stays;
        if (!giveSomething() && Math.random() * 100 < Plants.critter) Critter.comesOut(gp, kind, middle(), worldY + gp.tileSize - 8);
    }

    private boolean stays;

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
            if (stays && kind.blocks()) {                                    // not in it, but before the feet of the one who hit it
                int dx = gp.player.worldX - item.worldX, dy = gp.player.worldY - item.worldY;
                double far = Math.max(1, Math.hypot(dx, dy)), k = Math.min(1, gp.tileSize * 0.9 / far);
                item.worldX += (int) (dx * k);
                item.worldY += (int) (dy * k);
            }
            gp.obj[i] = item;
            return true;
        }
        return false;
    }

    /** Whole again, as the player comes back to the map. */
    public void grow() {
        fresh();
        stump = null;
        state = State.WHOLE;
        sunk = 0;
        collision = kind.blocks();
    }

    /** Whether it comes back at all. */
    public boolean isGone() { return gone; }

    /** Nothing has bent it yet. */
    private void fresh() {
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
        return r.x < mid + half && r.x + r.width > mid - half && r.y < worldY + ts + (classic() ? 0 : 4) && r.y + r.height > worldY + (classic() ? ts / 8 : ts * 3 / 8);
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
        if (kind.blocks() || kind.nature() == Plants.Nature.MUSHROOM || kind.nature() == Plants.Nature.PUFF) return;
        if (by.speed() < 0.5) {
            if (by.who() instanceof Breakable && trodden > 0f) { // as long as it stands there
                trodden = flat();
                troddenAt = gp.ticks();
            }
            return;
        }
        gfx.geom.Rect r = by.at();
        int ts = gp.tileSize, x = r.x + r.width / 2, y = r.y + r.height / 2;
        if (Math.abs(x - middle()) > Math.max(Math.max(ts / 3, Math.min(width, ts) / 2), by.who() instanceof Breakable ? r.width / 2 : 0) || y < worldY + ts / 8 || y > worldY + ts + ts / 8) return;
        float was = flat(), step = (float) by.speed() / ts;
        trodden = Math.min(1f, was + step * PRESS * (by.who() instanceof Breakable b ? b.isHeavy() ? 5 : 3 : 1));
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
        Color tint = shade;
        int burns = state == State.BURNS ? gp.mapManager.plantClock() - since : 0;
        if (burns > 0) {
            float k = Math.min(4, burns / 18) / 4f;                          // darker in steps
            Color c = shade == null ? Color.WHITE : shade;
            tint = new Color(mix(c.getRed(), CHARRED.getRed(), k), mix(c.getGreen(), CHARRED.getGreen(), k), mix(c.getBlue(), CHARRED.getBlue(), k));
        }
        paint(g2, bare || kind.picked() && isEmpty() ? Plants.looks(kind)[kind.looks() - 1] : look, x, y, tint, bright, 0);
        if (burns > 0) {
            int px = Math.max(1, dot / 2), wide = Math.max(8 * px, (look.footRight - look.footLeft) * dot / Plants.DOT + 4 * px), foot = y + look.foot * dot / Plants.DOT;
            entity.CombatFx.flamesOn(g2, x + width / 2 - wide / 2, foot, wide, Math.min(burns / 3, (BURN - burns) / 4) - 4, gp.ticks() + (int) seed, px);
        }
        Foot f = foot();
        for (int i = 0; i < f.parts.size(); i++) {
            int[] p = f.parts.get(i);
            g2.drawBlock(x - left + p[0], y + height - gp.tileSize + p[1], p[2], p[3], f.colors.get(i));
        }
    }

    private static int mix(int a, int b, float k) { return Math.round(a + (b - a) * k); }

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
        int in = sunk * dot, ground = top + Math.round(l.rootY() * size);       // what is still in the ground is not seen
        if (in > 0) {
            if (stem == 0) rows = Math.min(rows, (Math.round(high) - in) / dot);
            if (rows <= 0) return;
            top += in;
        }
        if (Math.abs(a) < 0.004f) a = 0.004f;
        if (Math.abs(a) < 0.005f && Math.abs(tilt) < 0.004f || high <= 0) {
            g2.drawImageRows(p, 0, rows * Plants.DOT, left, top, w, rows * dot, tint, bright);
            return;
        }
        if (stem > 0) {
            float s = Math.min(high, l.rootY() * size - p.getHeight() * size / 2f);
            int at = top + Math.round(s - up(s, high, tilt, a));
            if (in > 0) rows = Math.min(rows, (ground - at) / dot);
            if (rows > 0) g2.drawImageRows(p, 0, rows * Plants.DOT, left + Math.round(aside(s, high, tilt, a)), at, w, rows * dot, tint, bright);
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
        if (look == null || !isUp() || !inView(left(), top())) return;
        int foot = root + top() - gp.tileSize + height, px = Math.max(1, dot / 2);
        if (hides()) entity.GroundShadow.strip(g2, left(), foot - 2 * px, width, px);
        else {
            float lean = 0f;
            for (int i = 0; i < bent.length; i++) lean += (bent[i] + lies[i] * flat() * TILT) / bent.length;
            entity.GroundShadow.under(g2, look.shadow, left(), top(), dot, Math.round((lean + blown * GUST * kind.sway()) * dot * 1.2f));
        }
    }

    private static final Color FIRE = new Color(255, 150, 60);

    public void addLight(environment.Lightning light) {
        if (state == State.BURNS && gp.isEntityInViewport(this, gp.tileSize * 2)) {
            int age = gp.mapManager.plantClock() - since;
            light.addLight(middle(), worldY + gp.tileSize / 2, gp.tileSize * 3 / 2, FIRE, 0.6f * Math.max(0f, Math.min(1f, Math.min(age / 12f, (BURN - age) / 25f))) + (age / 5 % 2) * 0.08f);
        }
        if (kind.light() == null || glow < 0.02f && !gp.isEntityInViewport(this, gp.tileSize) || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        float beat = 0.04f * (float) Math.sin(gp.ticks() / 30.0 + worldX);
        light.addLight(middle(), worldY + gp.tileSize - Math.min(height, gp.tileSize) / 2, Math.round(gp.tileSize * (0.8f + 1.5f * glow)), kind.light(), 0.16f + (0.55f + beat) * glow);
    }

    @Override
    public gfx.geom.Rect artBounds() { return new gfx.geom.Rect(worldX + left, worldY + gp.tileSize - height, width, height); }

    @Override public Color getParticleColor() { return new Color(90, 150, 70); }
}
