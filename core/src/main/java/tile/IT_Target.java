package tile;

import audio.SFX;
import entity.Bits;
import entity.GroundShadow;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import util.ResourceCache;

/**
 * Something to shoot at: a round target, or a man of straw. The Archer sets them up for a game, see minigame.Range; one that
 * stands on a map sends its signal once all of the same signal were hit.
 */
public class IT_Target extends interactiveTile {

    public interface Hit { void on(IT_Target target, int points); }

    /** How far the line of an arrow may be from the middle, in world pixels of a 64 pixel tile, for 3, 2 and 1 points. */
    public static final int MIDDLE = 7, RING = 16, EDGE = 27;
    private static final int P = 2, CELL = 32, FACE = 14, RISES = 10, SHAKES = 14; // art pixels; ticks
    private static final Sprite[][] PARTS = new Sprite[2][CELL + 1];               // by how many rows are out of the ground
    private static Sprite sheet;

    public final String signal;
    public final boolean straw;
    private final boolean exact;
    private Hit hit;
    private int out = CELL, left, shakes;                                          // rows out of the ground; ticks it still stays up
    private boolean goes, wasHit;                                                  // goes down again
    private int from, to, way;                                                     // of a rail, in world pixels

    /** @param exact only the middle and the ring count for the signal */
    public IT_Target(GamePanel gp, int col, int row, String signal, boolean straw, boolean exact) {
        super(gp, col, row);
        this.signal = signal;
        this.straw = straw;
        this.exact = exact;
        name = "Target";
        collision = true;
        int ts = gp.tileSize;
        solidArea.setBounds(ts * 8 / 64, ts * 44 / 64, ts * 48 / 64, ts * 16 / 64);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        setHurtRect(ts * 8 / 64, 0, ts * 48 / 64, ts * 58 / 64);
    }

    // ── For the game ─────────────────────────────────────────────────────────

    public IT_Target tells(Hit hit) {
        this.hit = hit;
        out = 0;
        collision = false;                                                         // they come out of the ground, maybe below somebody
        left = Integer.MAX_VALUE;
        return this;
    }

    /** It stays up only this long. */
    public IT_Target stays(int ticks) {
        left = ticks;
        return this;
    }

    /** It goes to and fro between two columns. */
    public IT_Target slides(int fromCol, int toCol) {
        from = fromCol * gp.tileSize;
        to = toCol * gp.tileSize;
        way = Math.random() < 0.5 ? 1 : -1;
        return this;
    }

    public void goesDown() { goes = true; }
    /** Nothing of it is seen any more. */
    public boolean isGone() { return goes && out == 0; }
    public boolean isUp() { return out > CELL * 2 / 3 && !goes; }
    /** Pixels in a tick, to the right. */
    public int runs() { return way; }

    // ── Being hit ────────────────────────────────────────────────────────────

    /** The middle of what one aims at. */
    public int faceX() { return worldX + gp.tileSize / 2; }
    public int faceY() { return worldY + FACE * P * gp.tileSize / 64; }
    public int foot()  { return worldY + gp.tileSize - 4; }
    public int wide()  { return straw ? RING : EDGE; }

    /** @param off how far from the middle; @param tiles from how far it was shot */
    public void isHit(int off, double tiles) {
        int points = straw ? -2 : off <= MIDDLE ? 3 : off <= RING ? 2 : 1;
        if (points > 1 && tiles < minigame.Range.NEAR) points = 1;
        shakes = SHAKES;
        gp.playSE(straw ? SFX.HIT_PLANT : SFX.WOOD, 0.7f, straw ? 0.8f : 0.9f + points * 0.12f);
        if (hit != null) { hit.on(this, points); return; }
        if (exact && points < 2 && !straw) return;
        wasHit = true;
        if (signal.isEmpty() || gp.eHandler.isMarked(signal)) return;
        for (interactiveTile t : gp.iTile) if (t instanceof IT_Target o && o.signal.equals(signal) && !o.wasHit) return;
        gp.eHandler.secrets.send(signal);
    }

    @Override public String signal() { return signal; }
    @Override public void unsolved() { wasHit = false; }

    /** A sword only makes it shake. */
    @Override
    public void onAttackHit(entity.Entity player) {
        if (shakes > 0) return;
        shakes = SHAKES;
        gp.playSE(SFX.WOOD, 0.5f, 0.8f);
    }

    @Override
    public void update() {
        super.update();
        if (shakes > 0) shakes--;
        if (hit == null) return;
        if (goes) { out = Math.max(0, out - CELL / RISES - 1); return; }
        if (out == 0) {
            gp.playSE(SFX.WOOD, 0.35f, 1.3f);
            Bits.dust(gp, faceX(), foot(), 5);
        }
        if (out < CELL) { out = Math.min(CELL, out + CELL / RISES + 1); return; }
        if (left-- <= 0) goes = true;
        if (way == 0) return;
        worldX += way;
        if (worldX <= from || worldX >= to) way = worldX <= from ? 1 : -1;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private static Sprite part(boolean straw, int rows) {
        if (sheet == null) sheet = ResourceCache.loadImageIfPresent("/res/Interactive/targets.png");
        if (sheet == null || rows <= 0) return null;
        Sprite[] all = PARTS[straw ? 1 : 0];
        if (all[rows] == null) all[rows] = sheet.getSubimage(straw ? CELL : 0, 0, CELL, rows);
        return all[rows];
    }

    /** The rail it runs on. */
    @Override
    public void drawFlat(GdxRenderer g2) {
        if (way == 0 || out == 0) return;
        int l = from - gp.viewLeft() + 4 * P, r = to - gp.viewLeft() + gp.tileSize - 4 * P, y = foot() - gp.viewTop() - 2 * P;
        for (int x = l + 4 * P; x < r - 4 * P; x += 10 * P) {
            g2.setColor(new gfx.Color(74, 35, 39));
            g2.fillRect(x, y - 2 * P, 3 * P, 7 * P);
            g2.setColor(new gfx.Color(122, 67, 52));
            g2.fillRect(x, y - 2 * P, 2 * P, 6 * P);
        }
        for (int k = 0; k < 2; k++) {
            g2.setColor(new gfx.Color(62, 54, 66));
            g2.fillRect(l, y + k * 3 * P, r - l, P);
            g2.setColor(new gfx.Color(142, 136, 150));
            g2.fillRect(l, y + k * 3 * P - P, r - l, P);
        }
    }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = part(straw, out);
        if (s == null || !gp.isEntityInViewport(this, gp.tileSize)) return;
        int aside = shakes > 0 ? (shakes / 2 % 2 == 0 ? P : -P) * (shakes > SHAKES / 2 ? 2 : 1) / (shakes > 4 ? 1 : 2) : 0;
        g2.drawImage(s, worldX - gp.viewLeft() + aside / P * P, worldY - gp.viewTop() + (CELL - out) * P, CELL * P, out * P);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (out < CELL / 3 || !gp.isEntityInViewport(this, gp.tileSize)) return;
        GroundShadow.oval(g2, faceX() - gp.viewLeft(), foot() - gp.viewTop(), straw ? 14 : 24, 0, P, 1f);
    }

    private static final gfx.Color GLOW = new gfx.Color(255, 214, 150);

    /** So that one finds it at night too. */
    public void addLight(environment.Lightning light) {
        if (hit != null && isUp() && gp.isEntityInViewport(this, gp.tileSize * 2)) light.addLight(faceX(), faceY(), gp.tileSize * 3 / 2, GLOW, 0.45f);
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, gp.tileSize, gp.tileSize); }
    @Override public Sprite portraitSprite() { return part(straw, CELL); }
}
