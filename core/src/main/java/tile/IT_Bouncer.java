package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A mushroom that throws whoever steps on it two to four tiles, over walls, water and up onto a hill. Monsters and small crates
 * fly too; a big crate only presses it. It never throws anybody to where they could not stand.
 */
public final class IT_Bouncer extends interactiveTile {

    private static final int COUNT = 5;
    private static final int[] FRAMES = { 2, 2, 3, 3, 3, 4, 1, 1, 0, 4, 4, 0, 1 }; // after a throw, three ticks each; 0 at rest, 1 and 2 pressed, 4 and 3 stretched
    private static final int[] OFF = { 0, 12, -12, 24, -24 };

    /** The way it throws, and how many tiles. */
    public final int way, far;
    private int thrownAt = -1000, saidNo = -1000;

    public IT_Bouncer(GamePanel gp, int col, int row, int way, int far) {
        super(gp, col, row);
        this.way = way;
        this.far = Math.max(2, Math.min(4, far));
        collision = false;
        int ts = gp.tileSize;
        solidArea.setBounds(ts / 8, ts * 3 / 8, ts * 3 / 4, ts / 2);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    @Override public boolean isRooted() { return true; }

    /** The tile where it throws to. */
    public Rect landing() {
        int ts = gp.tileSize, dx = way == Entity.DIR_LEFT ? -far : way == Entity.DIR_RIGHT ? far : 0, dy = way == Entity.DIR_UP ? -far : way == Entity.DIR_DOWN ? far : 0;
        return new Rect(worldX + dx * ts, worldY + dy * ts, ts, ts);
    }

    /** Whether the hero has room there. */
    public boolean hasRoom() { return placeFor(gp.player) != null; }

    /** Where they stand when they come down (their worldX and worldY), or null. */
    private int[] placeFor(Entity who) {
        Rect to = landing();
        int cx = to.x + to.width / 2, cy = to.y + to.height / 2;
        if (!isGround(cx, cy)) return null;
        for (int oy : OFF) for (int ox : OFF) {
            Rect at = new Rect(cx + ox - who.solidArea.width / 2, cy + oy - who.solidArea.height / 2, who.solidArea.width, who.solidArea.height);
            boolean good = who instanceof Breakable b ? b.mayLand(at) : gp.cChecker.isFree(at) && !gp.eHandler.isInWaterZone(at.x, at.y, at.width, at.height)
                && !gp.weather.isWater(cx / gp.tileSize, cy / gp.tileSize);
            if (good) return new int[] { at.x - who.solidArea.x, at.y - who.solidArea.y };
        }
        return null;
    }

    /** Something is painted there: beyond the walls of a room there is nothing. */
    private boolean isGround(int x, int y) {
        int c = Math.floorDiv(x, gp.tileSize), r = Math.floorDiv(y, gp.tileSize);
        if (c < 0 || r < 0 || c >= gp.tileM.currentMapCols || r >= gp.tileM.currentMapRows) return false;
        if (inRoom(worldX / gp.tileSize, worldY / gp.tileSize) && !inRoom(c, r)) return false;
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) if (gp.tileM.mapLayers.get(l)[c][r] != 0) return true;
        return false;
    }

    private boolean inRoom(int col, int row) {
        if (gp.cliffs != null) for (map.Cliffs.Cliff c : gp.cliffs.all) if (c.room() && gp.cliffs.shape(c).isInside(col, row)) return true;
        return false;
    }

    /** Once a tick, also far away. */
    public void tick() {
        if (gp.ticks() - thrownAt < 10) return;
        int ts = gp.tileSize;
        Rect cap = new Rect(worldX + ts / 5, worldY + ts * 3 / 8, ts * 3 / 5, ts * 5 / 8);
        entity.Player p = gp.player;
        if (p.canBeThrown() && middleIn(cap, p.ground())) {
            int[] to = placeFor(p);
            if (to == null) no();
            else {
                p.throwTo(to[0], to[1], ticks(), high());
                threw();
            }
            return;
        }
        for (Entity m : gp.monster) {
            if (m == null || m.flight != null || !entity.Fall.canFall(m) || m.remoteControlled || !middleIn(cap, m.ground())) continue;
            int[] to = placeFor(m);
            if (to == null) continue;
            m.flight = new entity.Flight(m, to[0], to[1], ticks(), high());
            threw();
            return;
        }
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof Breakable b) || !b.stands() || !middleIn(cap, new Rect(b.worldX + b.solidArea.x, b.worldY + b.solidArea.y, b.solidArea.width, b.solidArea.height))) continue;
            if (b.isHeavy()) {
                thrownAt = gp.ticks() - 9;                        // only pressed
                return;
            }
            int[] to = placeFor(b);
            if (to == null) continue;
            b.isThrownTo(to[0], to[1], ticks(), high());
            threw();
            return;
        }
    }

    private static boolean middleIn(Rect r, Rect feet) { return r.contains(feet.x + feet.width / 2, feet.y + feet.height / 2); }
    private int ticks() { return 24 + 5 * far; }
    private int high() { return gp.tileSize * (10 + 3 * far) / 16; }

    private void threw() {
        thrownAt = gp.ticks();
        if (!gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        gp.playSE(SFX.BOING, 0.7f, 1.15f - 0.08f * far);
        Bits.dust(gp, worldX + gp.tileSize / 2.0, worldY + gp.tileSize * 3 / 4.0, 5);
    }

    private void no() {
        if (gp.ticks() - saidNo < 60) return;
        saidNo = gp.ticks();
        thrownAt = gp.ticks() - 15;
        gp.playSE(SFX.THUD, 0.4f, 1.5f);
    }

    private Sprite frame() {
        int i = (gp.ticks() - thrownAt) / 3;
        return art(i >= 0 && i < FRAMES.length ? FRAMES[i] : 0);
    }

    private Sprite[] frames;
    private Sprite art(int i) {
        if (frames == null) {
            Sprite all = SecretArt.anywhere("bouncer");
            if (all == null) return null;
            frames = new Sprite[COUNT];
            for (int k = 0, w = all.getWidth() / COUNT; k < COUNT; k++) frames[k] = all.getSubimage(k * w, 0, w, all.getHeight());
        }
        return frames[i];
    }

    @Override public void onAttackHit(Entity player) { if (gp.ticks() - thrownAt > 30) thrownAt = gp.ticks() - 9; }
    @Override public void draw(GdxRenderer g2) { SecretArt.stand(g2, this, frame()); }
    @Override public void drawGroundShadowPass(GdxRenderer g2) { SecretArt.shadow(g2, this, 27); }
    @Override public Rect artBounds() { return SecretArt.bounds(this, art(0)); }
    @Override public Sprite portraitSprite() { return art(0); }
}
