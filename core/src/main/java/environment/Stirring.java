package environment;

import java.util.ArrayList;
import java.util.List;

import audio.SFX;
import gfx.geom.Rect;
import main.GamePanel;
import main.Headless;
import tile.IT_GrassPatch;
import tile.IT_LilyPad;
import tile.Plants;
import tile.interactiveTile;

/**
 * What a blade, a dash, a slam or a flying sword does to the plants, leaves and lily pads it passes, and what one hears
 * of somebody walking through them. Only for the eye and the ear: nothing is cut or found here.
 */
public final class Stirring {

    public static final int SHORT = 9, LONG = 34; // ticks something stays pushed

    /** How hard it pushes a thing this far away (0 = not at all), and which way. */
    private interface Force { float at(double dx, double dy, double[] way); }

    /** A slam runs over the ground. */
    private static final class Wave { double x, y, at, reach; }

    /** A plant that was pushed hard has yet to push the ones it touches. */
    private record Echo(IT_GrassPatch from, double way, float hard, int at, int left) { }

    private static final double WAVE_SPEED = 9;
    private static final float PASSED = 0.55f;
    private static final int PASS_TIME = 5, PASS_FAR = 3;
    private static final int MOST_SOUNDS = 3, SOUNDS_IN = 62; // so many at the most in this many ticks

    private final GamePanel gp;
    private final List<Wave> waves = new ArrayList<>();
    private final List<Echo> echoes = new ArrayList<>();
    private final double[] way = new double[2];
    private final int[] heardAt = new int[MOST_SOUNDS];
    private int lastTake, dashUntil;

    public Stirring(GamePanel gp) {
        this.gp = gp;
        clear();
    }

    public void clear() {
        waves.clear();
        echoes.clear();
        java.util.Arrays.fill(heardAt, -1000);
        dashUntil = -1;
    }

    public void update() {
        for (int i = waves.size() - 1; i >= 0; i--) {
            Wave w = waves.get(i);
            double from = w.at, to = w.at += WAVE_SPEED;
            each(w.x, w.y, to, SHORT + 4, (dx, dy, out) -> {
                double far = Math.hypot(dx, dy * 1.3);
                if (far < from || far >= to) return 0f;
                out[0] = dx;
                out[1] = dy;
                return (float) (1.1 - 0.6 * far / w.reach);
            });
            if (w.at >= w.reach) waves.remove(i);
        }
        for (int i = 0, n = echoes.size(); i < n; i++) {
            Echo e = echoes.get(i);
            if (gp.ticks() >= e.at) passOn(e);
        }
        echoes.removeIf(e -> gp.ticks() >= e.at);
    }

    /** The plants beside it get about half of it, and those behind them half of that. One that has just moved is left alone, so it never comes back. */
    private void passOn(Echo e) {
        int ts = gp.tileSize;
        IT_GrassPatch p = e.from;
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof IT_GrassPatch o) || o == p || Math.abs(t.worldY - p.worldY) > ts * 7 / 8 || !o.isCalm()) continue;
            int dx = o.middleX() - p.middleX();
            if (Math.abs(dx) > (Math.min(o.wide(), ts * 2) + Math.min(p.wide(), ts * 2)) / 2 + ts / 4 || Math.abs(e.way) > 0.3 && dx * e.way < -ts / 4.0) continue;
            double way = Math.abs(e.way) > 0.3 ? e.way : Math.signum(dx);
            o.push(way, dx < 0 ? -1 : 1, e.hard, SHORT / 2);
            if (e.left > 1) echoes.add(new Echo(o, way, e.hard * PASSED, gp.ticks() + PASS_TIME, e.left - 1));
        }
    }

    // ── What pushes ──────────────────────────────────────────────────────────

    /** The ground shakes: a wave runs so many tiles outwards. */
    public void slam(int x, int y, double tiles) {
        if (Headless.isEnabled()) return;
        Wave w = new Wave();
        w.x = x;
        w.y = y;
        w.reach = tiles * gp.tileSize;
        waves.add(w);
    }

    /**
     * The part of a swing that the blade has just gone through.
     * @param from,to angles from the middle of the swing, in the direction the blade moves
     * @param flip    the blade goes against the clock
     */
    public void sweep(int x, int y, double aim, double from, double to, boolean flip, double reach, float hard) {
        int side = flip ? -1 : 1;
        each(x, y, reach, SHORT, (dx, dy, out) -> {
            double far = Math.hypot(dx, dy), angle = Math.atan2(dy, dx), a = Math.IEEEremainder(angle - aim, 2 * Math.PI) * side;
            if (far > reach || a <= from || a > to) return 0f;
            out[0] = -Math.sin(angle) * side + 0.6 * Math.cos(angle);
            out[1] = Math.cos(angle) * side + 0.6 * Math.sin(angle);
            return hard * (float) (1.1 - 0.5 * far / reach);
        });
    }

    /** Something rushes by here and opens the plants to both sides. */
    public void rush(int x, int y, double angle, double reach, float hard, int hold) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        each(x, y, reach, hold, (dx, dy, out) -> {
            double far = Math.hypot(dx, dy);
            if (far > reach) return 0f;
            double side = dx * -sin + dy * cos < 0 ? -1 : 1;
            out[0] = cos * 0.75 - sin * side;
            out[1] = sin * 0.75 + cos * side;
            return hard * (float) (1.1 - 0.5 * far / reach);
        });
    }

    private void each(double x, double y, double reach, int hold, Force force) {
        if (Headless.isEnabled()) return;
        int ts = gp.tileSize;
        for (interactiveTile t : gp.iTile) {
            if (t == null || Math.abs(t.worldX + ts / 2 - x) > reach + ts || Math.abs(t.worldY + ts / 2 - y) > reach + ts) continue;
            if (t instanceof IT_GrassPatch p) {
                float hard = force.at(p.middleX() - x, p.worldY + ts * 0.7 - y, way);
                if (hard > 0f) p.push(way[0] / length(), p.middleX() < x ? -1 : 1, hard, hold);
                if (hard > 0.55f && echoes.size() < 200) echoes.add(new Echo(p, way[0] / length(), hard * PASSED, gp.ticks() + PASS_TIME, PASS_FAR));
            } else if (t instanceof IT_LilyPad p) {
                float hard = force.at(p.middleX() - x, p.middleY() - y, way);
                if (hard > 0f) p.push(way[0] / length(), way[1] / length(), hard);
            }
        }
        gp.fallenLeaves.each(x, y, reach, leaf -> {
            float hard = force.at(leaf.x - x, leaf.y - y, way);
            if (hard > 0f) leaf.fly(way[0] / length(), way[1] / length(), hard);
        });
    }

    private double length() { return Math.max(0.001, Math.hypot(way[0], way[1])); }

    // ── What one hears ───────────────────────────────────────────────────────

    /** Somebody walks into something that sounds like this, at this place. */
    public void rustle(Plants.Rustle sound, Plants.Feet who, int x) {
        if (Headless.isEnabled() || sound == Plants.Rustle.NONE || who.speed() < 0.5 || gp.gameState != GamePanel.playState) return;
        int now = gp.ticks();
        boolean own = who.who() == gp.player;
        Rect at = who.at();
        double far = Math.hypot(at.x - gp.player.worldX, at.y - gp.player.worldY) / gp.tileSize;
        if (!own && far > 5) return;
        if (own && gp.player.isDashing()) {
            if (now < dashUntil) return;
            dashUntil = now + 40;                                     // one long one for the whole dash
            gp.audio.playSE(SFX.RUSTLE_DASH, 0.55f, sound == Plants.Rustle.BUSH ? 0.8f : 1f, 0f);
            return;
        }
        if (own && now < dashUntil) return;
        int oldest = 0, last = -1000;
        for (int i = 0; i < MOST_SOUNDS; i++) {
            if (heardAt[i] < heardAt[oldest]) oldest = i;
            last = Math.max(last, heardAt[i]);
        }
        if (now - heardAt[oldest] < SOUNDS_IN || now - last < 7) return;
        heardAt[oldest] = now;
        int take = (lastTake + 1 + (int) (Math.random() * 2)) % 3;
        lastTake = take;
        float loud = (float) Math.min(1.2, 0.35 + who.speed() * 0.13) * (own ? 1f : 0.6f * (float) (1 - far / 6));
        float side = own ? 0f : (float) Math.max(-0.8, Math.min(0.8, (x - gp.player.worldX) / (gp.tileSize * 6.0)));
        gp.audio.playSE(sound.slot + take, 0.42f * loud, 0.92f + 0.16f * (float) Math.random(), side);
    }
}
