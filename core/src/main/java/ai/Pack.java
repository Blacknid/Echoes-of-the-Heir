package ai;

import data.DataDrivenMonster;
import entity.Entity;
import main.GamePanel;

/** What monsters that fight the player do together: they call each other, and each takes a side of its own. */
public final class Pack {

    private static final double APART = Math.toRadians(75);     // so far from each other they stand around the player

    private Pack() { }

    private static DataDrivenMonster fighter(Entity m) {
        return m instanceof DataDrivenMonster d && m.alive && !m.dying && m.everAggroed && !m.fleeing ? d : null;
    }

    /** Where it should stand, as an angle seen from the player: as near as possible to where it is, but not where another one stands. */
    public static double side(GamePanel gp, DataDrivenMonster me, int most) {
        double mine = angle(gp, me), push = 0;
        boolean before = true;
        for (Entity m : gp.monster) {
            if (m == me) before = false;
            DataDrivenMonster d = m == me ? null : fighter(m);
            if (d == null || far(gp, m) > most) continue;
            double off = turn(mine - angle(gp, m));
            if (Math.abs(off) < APART) push += (off == 0 ? before ? 1 : -1 : Math.signum(off)) * (APART - Math.abs(off)) / 2;
        }
        return mine + Math.max(-1, Math.min(1, push));
    }

    /** How many others fight the player within so many pixels. */
    public static int others(GamePanel gp, DataDrivenMonster me, int most) {
        int n = 0;
        for (Entity m : gp.monster) if (m != me && fighter(m) != null && far(gp, m) < most) n++;
        return n;
    }

    /** Of those that circle, the first one keeps the player busy and the others wait for their back. */
    public static boolean isBait(GamePanel gp, DataDrivenMonster me, int most) {
        for (Entity m : gp.monster) {
            if (m == me) return true;
            DataDrivenMonster d = fighter(m);
            if (d != null && d.circles() && far(gp, m) < most) return false;
        }
        return true;
    }

    /** All that stand near it and can see it come too, one after the other. */
    public static void call(GamePanel gp, DataDrivenMonster me, int pixels) {
        if (pixels <= 0) return;
        for (Entity m : gp.monster) {
            if (m == me || !(m instanceof DataDrivenMonster d) || !d.mayJoin()) continue;
            if (Math.hypot(m.getCenterX() - me.getCenterX(), m.getCenterY() - me.getCenterY()) < pixels && Sight.isFree(gp, me, m)) d.joins();
        }
    }

    private static double far(GamePanel gp, Entity m) { return Math.hypot(m.getCenterX() - gp.player.getCenterX(), m.getCenterY() - gp.player.getCenterY()); }

    public static double angle(GamePanel gp, Entity m) { return Math.atan2(m.getCenterY() - gp.player.getCenterY(), m.getCenterX() - gp.player.getCenterX()); }

    /** The way the player looks, as an angle. */
    public static double playerLooks(GamePanel gp) {
        return switch (gp.player.direction) {
            case Entity.DIR_UP -> -Math.PI / 2;
            case Entity.DIR_DOWN -> Math.PI / 2;
            case Entity.DIR_LEFT -> Math.PI;
            default -> 0;
        };
    }

    /** The same turn, the short way round. */
    public static double turn(double a) { return Math.IEEEremainder(a, 2 * Math.PI); }
}
