package tile;

import audio.SFX;
import entity.Bits;
import entity.Critter;
import entity.Dragonfly;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * Lily pads, a plant of the kind "lily". They lie on the water and rock, slide away from whoever comes near and drift back,
 * never onto land. On some of them sits a frog, until somebody comes.
 */
public final class IT_LilyPad extends interactiveTile {

    static final int FRAMES = 6;
    private static final int HOP = 26;                  // ticks a frog is in the air

    private final Plants.Kind kind;
    private final Sprite[] frames;
    private final int dot, width, height;
    private final float seed;
    private float ox, oy, vx, vy, rocks, phase;         // how far it has drifted; how hard it rocks, 0..1
    private int rings;
    private boolean flat;                               // drawn already, with the ground

    private final boolean home;                         // of a frog
    private boolean sits, leaves;
    private int hop = -1, comesBack;                    // ticks of its jump, or -1; ticks until it is back
    private float hopX, hopY;

    /** It grows here: below a high bridge, never on it. */
    @Override public boolean isRooted() { return true; }

    public IT_LilyPad(GamePanel gp, int col, int row, Plants.Kind kind) {
        super(gp, col, row);
        this.kind = kind;
        collision = false;
        int mix = (col * 73856093 ^ row * 19349663) * 0x85ebca6b;
        mix ^= mix >>> 15;
        frames = Plants.frames(kind, mix & 7);
        dot = Math.max(1, (int) Math.round(gp.scale)) * Plants.DOT;
        width = frames.length == 0 ? gp.tileSize : (int) Math.round(frames[0].getWidth() * gp.scale);
        height = frames.length == 0 ? gp.tileSize : (int) Math.round(frames[0].getHeight() * gp.scale);
        seed = mix >>> 8 & 255;
        home = sits = kind.big() && (mix >>> 17 & 3) == 0;
    }

    /** Whether one can be put here (corner of its tile, in the world). */
    public static boolean floats(GamePanel gp, int worldX, int worldY) {
        int ts = gp.tileSize;
        return gp.weather.isWater(Math.floorDiv(worldX + ts / 2, ts), Math.floorDiv(worldY + ts / 2, ts));
    }

    public int middleX() { return worldX + gp.tileSize / 2 + Math.round(ox); }
    public int middleY() { return worldY + gp.tileSize / 2 + Math.round(oy); }
    /** Where something small can sit on it: the pad on the left of the picture, or the only one. */
    public int seatX() { return left() + (kind.big() ? 5 : 4) * dot + dot / 2; }
    public int seatY() { return top() + (height > 26 * dot / 2 ? height - 7 * dot : 6 * dot); }
    public boolean isTaken() { return sits || hop >= 0; }

    /** A blade, a dash or a wave. */
    public void push(double wx, double wy, float hard) {
        vx += (float) wx * hard * 0.9f;
        vy += (float) wy * hard * 0.6f;
        rock(hard);
    }

    private void rock(float hard) {
        rocks = Math.min(1f, Math.max(rocks, hard));
        if (rings > 0) return;
        rings = 16;
        if (gp.isEntityInViewport(this, 0)) Bits.ring(gp, middleX(), middleY() + height / 4, 26);
    }

    @Override
    public void update() {
        super.update();
        float wind = gp.weather.leanPlants(worldX, worldY);
        phase += 0.05f + 0.10f * Math.min(1f, Math.abs(wind)) + 0.22f * rocks;
        rocks *= 0.985f;
        if (rings > 0) rings--;
        for (Plants.Feet f : Plants.walkers(gp)) {
            Rect at = f.at();
            double dx = middleX() - at.x - at.width / 2.0, dy = middleY() - at.y - at.height / 2.0, far = Math.hypot(dx, dy * 1.2), near = width / 2.0 + 30;
            if (far > near || f.speed() < 0.5) continue;
            float hard = (float) ((1.15 - far / near) * Math.min(1.6, f.speed() / 4));
            vx += (float) (dx / Math.max(1, far)) * hard * 0.8f;
            vy += (float) (dy / Math.max(1, far)) * hard * 0.55f;
            rock(Math.min(1f, 0.35f + hard));
        }
        slide(wind);
        if (home) frog();
        if (gp.ticks() % 50 == 0) Dragonfly.maybe(gp, this);
    }

    /** Up to half a tile away, back slowly, and only over water. */
    private void slide(float wind) {
        vx = (vx - ox * 0.0016f) * 0.955f + wind * 0.012f;
        vy = (vy - oy * 0.0016f) * 0.955f;
        float nx = ox + vx, ny = oy + vy, most = gp.tileSize / 2f, far = (float) Math.hypot(nx, ny);
        if (far > most) {
            nx *= most / far;
            ny *= most / far;
            vx *= 0.5f;
            vy *= 0.5f;
        }
        if (onWater(nx, ny)) {
            ox = nx;
            oy = ny;
        } else {
            vx *= -0.3f;
            vy *= -0.3f;
        }
    }

    /** All of its picture is over water; a side that already touches the bank where it was put may do so. */
    private boolean onWater(float dx, float dy) {
        int ts = gp.tileSize, cx = worldX + ts / 2, cy = worldY + ts / 2, w = width / 2 - dot, h = height / 2 - dot;
        for (int i = 0; i < 4; i++) {
            int sx = i % 2 == 0 ? -w : w, sy = i < 2 ? -h : h;
            if (!gp.weather.isWater(Math.floorDiv(Math.round(cx + dx) + sx, ts), Math.floorDiv(Math.round(cy + dy) + sy, ts))
                && gp.weather.isWater(Math.floorDiv(cx + sx, ts), Math.floorDiv(cy + sy, ts))) return false;
        }
        return true;
    }

    // ── The frog ─────────────────────────────────────────────────────────────

    private void frog() {
        if (hop >= 0) {
            if (++hop < HOP) return;
            hop = -1;
            if (leaves) splash();
            else {
                sits = true;
                rock(0.5f);
            }
            return;
        }
        if (sits) {
            Rect by = null;
            for (Plants.Feet f : Plants.walkers(gp)) if (toSeat(f.at()) < gp.tileSize * 1.9) by = f.at();
            if (by == null) return;
            sits = false;
            leaves = true;
            comesBack = 900 + (int) (Math.random() * 900);
            jumpsTo(Math.atan2(seatY() - by.y - by.height / 2.0, seatX() - by.x - by.width / 2.0));
            rock(0.7f);
        } else if (comesBack > 0 && --comesBack == 0) {
            if (toSeat(new Rect(gp.player.getCenterX(), gp.player.getCenterY(), 1, 1)) < gp.tileSize * 4) {
                comesBack = 120;
                return;
            }
            leaves = false;
            hop = 0;                                    // the same way back
            if (gp.isEntityInViewport(this, 0)) Bits.ring(gp, seatX() + Math.round(hopX), seatY() + Math.round(hopY), 22);
        }
    }

    private double toSeat(Rect r) { return Math.hypot(r.x + r.width / 2.0 - seatX(), r.y + r.height / 2.0 - seatY()); }

    /** Away from them, or to the next side where there is water. */
    private void jumpsTo(double angle) {
        int ts = gp.tileSize;
        for (int i = 0; i < 9; i++) {
            double a = angle + (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * 0.7;
            hopX = (float) Math.cos(a) * ts * 0.95f;
            hopY = (float) Math.sin(a) * ts * 0.7f;
            if (gp.weather.isWater(Math.floorDiv(seatX() + Math.round(hopX), ts), Math.floorDiv(seatY() + Math.round(hopY), ts))) break;
        }
        hop = 0;
    }

    private void splash() {
        if (!gp.isEntityInViewport(this, gp.tileSize)) return;
        int x = seatX() + Math.round(hopX), y = seatY() + Math.round(hopY);
        Bits.plop(gp, x, y);
        double far = Math.hypot(x - gp.player.getCenterX(), y - gp.player.getCenterY()) / gp.tileSize;
        gp.audio.playSE(SFX.STEP_WATER, 0.4f * (float) Math.max(0.2, 1 - far / 8), 1.5f, 0f);
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    private int left() { return worldX + (gp.tileSize - width) / 2 + Math.round(ox); }
    private int top() { return worldY + (gp.tileSize - height) / 2 + Math.round(oy); }
    private int snap(int v) { return Math.floorDiv(v, dot) * dot; }

    @Override
    public void drawFlat(GdxRenderer g2) {
        flat = true;
        if (!gp.isEntityInViewport(this, gp.tileSize)) return;
        paint(g2);
        if (sits) Critter.drawFrog(g2, gp, snap(seatX()) - gp.viewLeft(), snap(seatY()) + bob() - gp.viewTop(), (gp.ticks() + (int) seed * 7) % 260 < 8 ? 1 : 0, false);
    }

    /** Whole dots up and down, more the harder it rocks. */
    private int bob() {
        float wind = Math.abs(gp.weather.leanPlants(worldX, worldY));
        return Math.round((float) Math.sin(phase * 1.7 + seed) * (0.35f * Math.min(1f, wind * 2) + 1.4f * rocks + 0.2f)) * dot;
    }

    private void paint(GdxRenderer g2) {
        if (frames.length == 0) return;
        Sprite s = frames[Math.floorMod((int) (phase * 1.6f + seed), frames.length)];
        g2.drawImage(s, snap(left()) - gp.viewLeft(), snap(top()) + bob() - gp.viewTop(), width, height);
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (!flat) paint(g2);                           // at the mouse of the editor
        flat = false;
        if (hop < 0) return;
        float t = leaves ? hop / (float) HOP : 1 - hop / (float) HOP;
        int up = (int) (Math.sin(t * Math.PI) * 26);
        Critter.drawFrog(g2, gp, seatX() + Math.round(hopX * t) - gp.viewLeft(), seatY() + Math.round(hopY * t) - up - gp.viewTop(), 0, true);
    }

    @Override
    public Rect artBounds() { return new Rect(left(), top(), width, height); }
}
