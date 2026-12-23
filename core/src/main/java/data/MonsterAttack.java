package data;

import java.util.Locale;
import java.util.Map;

import entity.Entity;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * The attack of a monster: it winds up so that you can see it coming, strikes, and then needs a rest.
 * Set in monsters.json with "attackStyle": "burst" (all around), "breath" (straight ahead) or "lunge"
 * (a leap). Times are in ticks, 60 to the second; distances are for tiles of 64.
 */
final class MonsterAttack {

    enum Style { BURST, BREATH, LUNGE }

    /** How long before the strike it gives itself away with a glint. */
    private static final int WARNING = 11;
    /** No more than this many wind up at once, so that a crowd stays fair. */
    private static final int AT_ONCE = 2;

    private final GamePanel gp;
    private final Entity me;
    private final Style style;
    private final int windup, active, rest, pause, range, reach, speed, slows;
    private final int strikeFrame, restFrame;
    private final boolean steady, stubborn;
    private final int again;
    private final Sprite[][] frames;
    final float scale;
    final int offsetY;

    private int tick = -1, wait, done, firm;
    private boolean landed, dodged;
    private double aim;

    private MonsterAttack(GamePanel gp, Entity me, Map<String, String> def, MonsterSheet look, Style style) {
        this.gp = gp;
        this.me = me;
        this.style = style;
        boolean lunge = style == Style.LUNGE, burst = style == Style.BURST;
        windup = Math.max(WARNING + 1, MonsterFactory.intVal(def, "attackWindup", lunge ? 30 : 36));
        active = Math.max(1, MonsterFactory.intVal(def, "attackActive", lunge ? 14 : burst ? 9 : 16));
        rest = MonsterFactory.intVal(def, "attackRest", lunge ? 30 : 20);
        pause = MonsterFactory.intVal(def, "attackPause", 70);
        range = pixels(def, "attackRange", lunge ? 125 : burst ? 46 : 72);
        reach = pixels(def, "attackReach", burst ? 56 : 66);
        speed = pixels(def, "attackSpeed", 8);
        slows = MonsterFactory.intVal(def, "attackSlows", 0);
        steady = MonsterFactory.boolVal(def, "attackSteady", false);
        stubborn = MonsterFactory.boolVal(def, "attackStubborn", false);
        again = MonsterFactory.intVal(def, "attackAgain", 0);
        String sheet = def.get("attackSheet");
        int count = look != null ? look.row(MonsterSheet.Act.ATTACK, 0).length : MonsterFactory.intVal(def, "attackFrames", 0);
        frames = look != null ? look.sides(MonsterSheet.Act.ATTACK) : sheet == null || count < 1 ? null : MonsterFactory.loadPoses(me, sheet, count, def);
        strikeFrame = MonsterFactory.intVal(def, "attackStrikeFrame", count / 2);
        restFrame = MonsterFactory.intVal(def, "attackRestFrame", Math.min(count, strikeFrame + 2));
        scale = MonsterFactory.floatVal(def, "attackScale", me.spriteScale);
        offsetY = pixels(def, "attackOffsetY", 0);
        wait = 20 + (int) (Math.random() * 40);
    }

    /** The attack this definition asks for, or null for a monster that only hurts when touched. */
    static MonsterAttack of(GamePanel gp, Entity me, Map<String, String> def, MonsterSheet look) {
        String name = def.get("attackStyle");
        if (name == null || name.isBlank()) return null;
        for (Style s : Style.values()) {
            if (s.name().equals(name.trim().toUpperCase(Locale.ROOT))) return new MonsterAttack(gp, me, def, look, s);
        }
        System.out.println("MonsterFactory: unknown attackStyle '" + name + "'");
        return null;
    }

    private int pixels(Map<String, String> def, String key, int at64) {
        return MonsterFactory.intVal(def, key, at64) * gp.tileSize / 64;
    }

    boolean running()   { return tick >= 0; }
    boolean windingUp() { return tick >= 0 && tick < windup; }

    /** While the monster is free: start an attack, or keep some distance. True if it should not walk on. */
    boolean consider() {
        if (wait > 0) wait--;
        if (firm > 0) firm--;
        double dx = gp.player.getCenterX() - me.getCenterX(), dy = gp.player.getCenterY() - me.getCenterY();
        double distance = Math.hypot(dx, dy);
        boolean near = switch (style) {
            case BURST  -> inBurst(range);
            case BREATH -> distance < range * 0.8 || distance < range && Math.min(Math.abs(dx), Math.abs(dy)) < gp.tileSize * 0.4;
            case LUNGE  -> distance < range;
        };
        if (!near || gp.player.life <= 0 || distance > range / 2.0 && !me.everAggroed && gp.player.inHighGrass()) return false;
        if (gp.eHandler.secrets.decks.apart(me, gp.player)) return false;
        if (style == Style.LUNGE && !wayIsFree(dx, dy, distance)) return false; // walk around it first
        me.faceTowardPlayer();
        if (wait == 0 && windingUpElsewhere() < AT_ONCE) {
            tick = done = 0;
            landed = dodged = false;
            aim = Math.atan2(dy, dx);
        } else if (style == Style.LUNGE && distance < range * 0.55) { // take a run-up
            step(-dx / Math.max(1, distance) * me.defaultSpeed, -dy / Math.max(1, distance) * me.defaultSpeed);
        }
        return true;
    }

    /** Nothing solid between it and the player. */
    private boolean wayIsFree(double dx, double dy, double distance) {
        for (double d = 12; d < distance - 24; d += 12) {
            int x = me.worldX + (int) (dx * d / distance), y = me.worldY + (int) (dy * d / distance);
            if (gp.cChecker.isSolidAt(me, x, y, false)
                || gp.cChecker.rectHitsCollision(me, new Rect(x + me.solidArea.x, y + me.solidArea.y, me.solidArea.width, me.solidArea.height))) return false;
        }
        return true;
    }

    private int windingUpElsewhere() {
        int n = 0;
        for (Entity m : gp.monster) {
            if (m != me && m instanceof DataDrivenMonster d && m.alive && !m.dying && d.isWindingUp()) n++;
        }
        return n;
    }

    /** One tick of an attack that has started. */
    void advance() {
        int t = tick++;
        if (firm > 0) firm--;
        if (t < windup - WARNING) {
            me.faceTowardPlayer();
            aim = Math.atan2(gp.player.getCenterY() - me.getCenterY(), gp.player.getCenterX() - me.getCenterX());
        } else if (t == windup - WARNING) {
            gp.player.warnOf(me); // from here on it no longer follows the player
        }
        if (t >= windup && t < windup + active) {
            if (style == Style.LUNGE && !landed) {
                step(Math.cos(aim) * lungeSpeed(t - windup), Math.sin(aim) * lungeSpeed(t - windup));
                if ((t - windup) % 3 == 0 && gp.tileParticleEmitter != null) {
                    int row = (me.worldY + gp.tileSize - 1) / gp.tileSize;
                    gp.tileParticleEmitter.emit(me.worldX, me.worldY, gp.tileM.getTileType(me.getTileCol(), row), me.direction);
                }
            }
            if (!landed && !dodged && !gp.player.invincible && reaches(me.worldX, me.worldY)) {
                landed = true;
                gp.player.hurtBy(me);
                if (slows > 0) {
                    gp.player.slowed = true;
                    gp.player.slowedTimer = Math.max(gp.player.slowedTimer, slows);
                }
            }
        }
        if (done < again && tick >= windup + active + 4 && gp.player.life > 0) { // right on with the next one
            done++;
            tick = windup - WARNING - 5;
            landed = dodged = false;
        }
        if (tick >= windup + active + rest) stop(pause + (int) (Math.random() * 30));
    }

    /** Fast off the ground, slower into the landing. */
    private double lungeSpeed(int t) { return speed * (1.35 - 0.9 * t / active); }

    private void stop(int pause) {
        tick = -1;
        wait = Math.max(wait, pause);
    }

    /** The player got away at the last moment, so they may come back and hit it without being hurt by this. */
    void dodged() { dodged = true; }

    /** It was hit. That throws it out of its attack, but a steady one only if it was a heavy blow. A stubborn one only now and then. */
    void interrupt(boolean heavy) {
        if (!running()) wait = stubborn ? wait : Math.max(wait, 15);
        else if (firm == 0 && (!steady || heavy)) {
            stop(stubborn ? 25 : 45);
            if (stubborn) firm = 360;
        }
    }

    /** True if it will strike the player within this many ticks, where the player stands now. */
    boolean strikesSoon(int ticks) {
        if (!running() || landed || dodged || tick < windup - ticks || tick >= windup + active) return false;
        if (reaches(me.worldX, me.worldY)) return true;
        if (style != Style.LUNGE) return false;
        double x = me.worldX, y = me.worldY;
        for (int t = Math.max(0, tick - windup); t < active; t++) { // the whole leap: once off the ground it does not stop
            x += Math.cos(aim) * lungeSpeed(t);
            y += Math.sin(aim) * lungeSpeed(t);
            if (reaches((int) x, (int) y)) return true;
        }
        return false;
    }

    private boolean inBurst(double radius) {
        double dx = Math.max(0, Math.abs(gp.player.getCenterX() - me.getCenterX()) - gp.player.solidArea.width / 2.0);
        double dy = Math.max(0, Math.abs(gp.player.getCenterY() - me.getCenterY()) - gp.player.solidArea.height / 2.0) / 0.8; // seen from above
        return dx * dx + dy * dy < radius * radius;
    }

    /** Whether the strike touches the player with the monster standing at this place. */
    private boolean reaches(int worldX, int worldY) {
        if (gp.eHandler.secrets.decks.apart(me, gp.player)) return false;
        if (style == Style.BURST) return inBurst(reach);
        Rect p = gp.player.solidArea;
        int px = gp.player.worldX + p.x, py = gp.player.worldY + p.y;
        int x = worldX + me.solidArea.x, y = worldY + me.solidArea.y, w = me.solidArea.width, h = me.solidArea.height;
        if (style == Style.BREATH) {
            int cx = x + w / 2, cy = y + h / 2, half = gp.tileSize * 3 / 8;
            boolean upright = me.direction == Entity.DIR_UP || me.direction == Entity.DIR_DOWN;
            w = upright ? 2 * half : reach;
            h = upright ? reach : 2 * half;
            x = upright ? cx - half : me.direction == Entity.DIR_LEFT ? cx - reach : cx;
            y = !upright ? cy - half : me.direction == Entity.DIR_UP ? cy - reach : cy;
        } else {
            int more = gp.tileSize / 10;
            x -= more;
            y -= more;
            w += 2 * more;
            h += 2 * more;
        }
        return x < px + p.width && x + w > px && y < py + p.height && y + h > py;
    }

    /** Move, one axis at a time, unless something solid is there. */
    private void step(double dx, double dy) {
        int sx = (int) Math.round(dx), sy = (int) Math.round(dy);
        if (sx != 0 && isFree(me.worldX + sx, me.worldY)) me.worldX += sx;
        if (sy != 0 && isFree(me.worldX, me.worldY + sy)) me.worldY += sy;
    }

    private boolean isFree(int x, int y) {
        gp.cChecker.checkTileNext(me, x, y);
        boolean free = !me.collisionOn && !gp.cChecker.isSolidAt(me, x, y);
        me.collisionOn = false;
        return free;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    /** The picture for this moment, or null to keep the usual one. */
    Sprite picture() {
        if (!running() || frames == null || frames[me.direction] == null) return null;
        Sprite[] row = frames[me.direction];
        int i = tick < windup ? tick * strikeFrame / windup
              : tick < windup + active ? strikeFrame + (tick - windup) * (restFrame - strikeFrame) / active
              : restFrame + (tick - windup - active) * (row.length - restFrame) / Math.max(1, rest);
        return row[Math.max(0, Math.min(row.length - 1, i))];
    }

    /** 0..1 while winding up. */
    float tension() { return windingUp() ? tick / (float) windup : 0f; }

    /** One without attack pictures leans back before it leaps. In art pixels. */
    int leanX() { return (int) Math.round(Math.cos(aim) * lean()); }
    int leanY() { return (int) Math.round(Math.sin(aim) * lean()); }

    private int lean() {
        if (frames != null || !windingUp()) return 0;
        int shiver = tick >= windup - WARNING && tick / 2 % 2 == 0 ? 1 : 0;
        return -Math.round(4 * tension()) - shiver;
    }
}
