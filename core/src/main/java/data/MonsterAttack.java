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
    private final DataDrivenMonster me;
    private final Style style;
    private final int active, rest, range, reach, speed, slows;
    private int windup, pause;                                      // shorter when it rages
    private final int strikeFrame, restFrame;
    private final boolean steady, stubborn, marks;
    private int again;
    private final int width, stab;                           // stab: how far a leap also hits ahead of it
    private Sprite[][] frames;
    final float scale;
    final int offsetY;

    private int tick = -1, wait, done, firm;
    /** Blows it takes in a row before it has had enough and strikes back. */
    private final int patience;
    private static final int IN_A_ROW = 75, SHAKEN = 180, ANGRY_WINDUP = 28, CALMS = 60; // ticks
    private int inARow, lastBlow = -1000, lightFrom, heavyFrom, calmFrom;
    private boolean angry;
    private int held, close, ready, endedAt = -1000;                // held: ticks this one still waits before it strikes, so that nobody can just count
    /** Ticks after which it strikes at once if the player stays right beside it; 0 = never. */
    private final int crowded;
    int blows;                                                      // how many it has begun
    private boolean landed, dodged;
    private double aim;

    private MonsterAttack(GamePanel gp, DataDrivenMonster me, Map<String, String> def, MonsterSheet look, Style style) {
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
        stab = lunge && def.containsKey("attackReach") ? reach : 0;
        speed = pixels(def, "attackSpeed", 8);
        slows = MonsterFactory.intVal(def, "attackSlows", 0);
        steady = MonsterFactory.boolVal(def, "attackSteady", false);
        stubborn = MonsterFactory.boolVal(def, "attackStubborn", false);
        again = MonsterFactory.intVal(def, "attackAgain", 0);
        patience = MonsterFactory.intVal(def, "patience", stubborn ? 3 : 2);
        crowded = MonsterFactory.intVal(def, "attackCrowded", 0);
        marks = MonsterFactory.boolVal(def, "attackMarks", false);
        width = pixels(def, "attackWidth", 48);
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
    static MonsterAttack of(GamePanel gp, DataDrivenMonster me, Map<String, String> def, MonsterSheet look) {
        String name = def.get("attackStyle");
        if (name == null || name.isBlank()) return null;
        for (Style s : Style.values()) {
            if (s.name().equals(name.trim().toUpperCase(Locale.ROOT))) return new MonsterAttack(gp, me, def, look, s);
        }
        System.out.println("MonsterFactory: unknown attackStyle '" + name + "'");
        return null;
    }

    /** Its second attack, for a player who stays right beside it: monsters.json has the same keys for it, with "close" in place of "attack". Or null. */
    static MonsterAttack closeOf(GamePanel gp, DataDrivenMonster me, Map<String, String> def, MonsterSheet look) {
        if (def.get("closeStyle") == null) return null;
        Map<String, String> own = new java.util.HashMap<>(def);
        for (String key : new String[] { "Again", "Active", "Rest", "Range", "Reach", "Speed", "Slows", "Marks", "Width", "Crowded" }) own.remove("attack" + key);
        def.forEach((key, value) -> { if (key.startsWith("close")) own.put("attack" + key.substring(5), value); });
        return of(gp, me, own, look);
    }

    /** This one is next, and goes on where the other attack of the same monster has got to. */
    void follows(MonsterAttack other) {
        wait = other.wait;
        firm = other.firm;
        inARow = other.inARow;
        lastBlow = other.lastBlow;
        lightFrom = other.lightFrom;
        heavyFrom = other.heavyFrom;
        calmFrom = other.calmFrom;
        angry = other.angry;
        endedAt = other.endedAt;
        blows = other.blows;
        close = 0;
    }

    /** From now on it is quicker, and leaps once more. */
    void rages() {
        windup = Math.max(WARNING + 9, windup * 4 / 5);
        pause = pause * 2 / 5;
        if (style == Style.LUNGE) again++;
    }

    private int pixels(Map<String, String> def, String key, int at64) {
        return MonsterFactory.intVal(def, key, at64) * gp.tileSize / 64;
    }

    boolean running()   { return tick >= 0; }
    /** It has had enough: blows neither push it away nor stop it. */
    boolean angry()     { return angry; }
    /** Ticks since its last attack was over. */
    int sinceEnd()      { return gp.ticks() - endedAt; }
    /** It has not struck yet, or not for a while. */
    boolean isCovered() { return running() ? tick < windup : sinceEnd() > 45; }
    /** So it can't be stopped or driven off by plain blows, and it keeps to itself: a boss. */
    boolean isBoss()    { return stubborn; }
    /** It has to wait, for its own next attack or for the others. */
    boolean holdsBack() { return !angry && (wait > 20 || windingUpElsewhere() >= AT_ONCE); }

    /** How far from the player it waits, from middle to middle. */
    int waitsAt() {
        return switch (style) {
            case BURST  -> range + (me.solidArea.width + gp.player.solidArea.width) / 2 + gp.tileSize / 4;
            case BREATH -> range * 6 / 5;
            case LUNGE  -> range * (me.circles() ? 9 : 8) / 10;
        };
    }

    boolean windingUp() { return tick >= 0 && tick < windup; }

    /** While the monster is free: start an attack, or keep some distance. True if it should not walk on. */
    boolean consider() {
        if (wait > 0) wait--;
        if (firm > 0) firm--;
        if (angry && gp.ticks() - lastBlow > 150) angry = false;
        double dx = gp.player.getCenterX() - me.getCenterX(), dy = gp.player.getCenterY() - me.getCenterY();
        double distance = Math.hypot(dx, dy);
        boolean near = switch (style) {
            case BURST  -> inBurst(range);
            case BREATH -> distance < range * 0.8 || distance < range && Math.min(Math.abs(dx), Math.abs(dy)) < Math.max(gp.tileSize * 0.4, width * 0.4);
            case LUNGE  -> distance < range;
        };
        near |= angry && distance < Math.max(range, gp.tileSize * 2.4); // it comes to the player while it winds up
        if (!near || gp.player.life <= 0 || distance > range / 2.0 && !me.everAggroed && gp.player.inHighGrass()) return false;
        if (gp.eHandler.secrets.apart(me, gp.player)) return false;
        if (style == Style.LUNGE && !wayIsFree(dx, dy, distance)) return false; // walk around it first
        if (crowded > 0 && distance < range + me.solidArea.width / 2.0 && ++close > crowded) wait = close = 0;
        if (wait == 0 && !angry && !maySpring()) return false;
        if (stubborn || angry || wait == 0) me.faceTowardPlayer();
        if (wait == 0 && windingUpElsewhere() < AT_ONCE) {
            done = ready = close = 0;
            held = !angry && Math.random() < 0.3 ? 10 + (int) (Math.random() * 16) : 0;
            tick = angry && !stubborn ? Math.max(0, windup - ANGRY_WINDUP) : 0; // a boss hits harder, so one always sees all of it coming
            blows++;
            landed = dodged = false;
            aim = Math.atan2(dy, dx);
        } else if (!stubborn && !angry) {
            return false;                                           // it circles meanwhile
        } else if (style == Style.LUNGE && distance < range * 0.55) { // take a run-up
            step(-dx / Math.max(1, distance) * me.defaultSpeed, -dy / Math.max(1, distance) * me.defaultSpeed);
        }
        return true;
    }

    /** One of several that circle leaps at the player's back; only the first one from anywhere. None waits for ever. */
    private boolean maySpring() {
        if (!me.circles() || ++ready > 130 || ai.Pack.others(gp, me, gp.tileSize * 5) == 0 || ai.Pack.isBait(gp, me, gp.tileSize * 5)) return true;
        return Math.abs(ai.Pack.turn(ai.Pack.angle(gp, me) - ai.Pack.playerLooks(gp))) > Math.toRadians(80);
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
        if (firm > 0) firm--;
        if (held > 0 && tick == windup - WARNING - 2) {
            held--;
            me.faceTowardPlayer();
            return;
        }
        int t = tick++;
        if (t < windup - WARNING) {
            int lead = me.aimsAhead() ? WARNING + active / 2 : 0;
            double dx = gp.player.getCenterX() + me.leadX() * lead - me.getCenterX(), dy = gp.player.getCenterY() + me.leadY() * lead - me.getCenterY(), far = Math.hypot(dx, dy);
            me.facePlayer(-(int) dx, -(int) dy);
            aim = Math.atan2(dy, dx);
            if (angry && !stubborn && far > 0 && style != Style.LUNGE && far > gp.tileSize * 0.7) step(dx / far * 3, dy / far * 3);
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
            blows++;
            tick = windup - WARNING - 5;
            landed = dodged = false;
        }
        if (tick >= windup + active + rest) stop(pause + (int) (Math.random() * 30));
    }

    /** Fast off the ground, slower into the landing. */
    private double lungeSpeed(int t) { return speed * (1.35 - 0.9 * t / active); }

    private void stop(int pause) {
        tick = -1;
        endedAt = gp.ticks();
        wait = Math.max(wait, pause);
        if (angry) {
            angry = false;
            inARow = 0;
            calmFrom = gp.ticks() + CALMS;
        }
    }

    /** The player got away at the last moment, so they may come back and hit it without being hurt by this. */
    void dodged() { dodged = true; }

    /**
     * It was hit. That throws it out of its attack once, then not again for a while; a steady one only by a heavy blow, a stubborn one only
     * now and then. After some blows in a row it has had enough and strikes back, so that nobody can just go on swinging.
     */
    void interrupt(boolean heavy) {
        int now = gp.ticks();
        if (stubborn) {
            inARow = now - lastBlow > IN_A_ROW ? 1 : inARow + 1;
            lastBlow = now;
            if (running() && !angry && firm == 0 && tick < windup + active && (!steady || heavy)) {
                stop(25);
                firm = 360;
                calmFrom = now + CALMS;
            }
            if (!running() && !angry && inARow >= patience && now >= calmFrom) loses();
            return;
        }
        inARow = now - lastBlow > IN_A_ROW ? 1 : inARow + 1;
        lastBlow = now;
        if (running() && tick < windup + active && now >= (heavy ? heavyFrom : lightFrom) && (heavy || !steady && !angry)) {
            int had = inARow;
            stop(heavy ? 14 : 8);
            inARow = had;                                           // it has not forgotten them
            calmFrom = now;
            lightFrom = now + SHAKEN;
            if (heavy) heavyFrom = now + SHAKEN;
        }
        if (!running() && !angry && inARow >= patience && now >= calmFrom) loses();
    }

    /** Its patience. */
    private void loses() {
        angry = true;
        wait = Math.min(wait, 6);
        me.attackWindupFlash = 18;
    }

    /** It has stopped a blow and pays it back. */
    void riposte() {
        lastBlow = gp.ticks();
        if (running() || angry) return;
        angry = true;
        wait = Math.min(wait, 4);
        me.attackWindupFlash = 18;
    }

    /** Its guard is broken. */
    void staggered(int ticks) {
        if (running()) stop(ticks);
        angry = false;
        inARow = 0;
        wait = Math.max(wait, ticks);
        calmFrom = gp.ticks() + ticks;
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
        double dy = Math.max(0, Math.abs(gp.player.getCenterY() - me.getCenterY()) - gp.player.solidArea.height / 2.0) / (marks ? 1 : 0.8); // seen from above; what is marked on the ground is round
        return dx * dx + dy * dy < radius * radius;
    }

    /** Whether the strike touches the player with the monster standing at this place. */
    private boolean reaches(int worldX, int worldY) {
        if (gp.eHandler.secrets.apart(me, gp.player)) return false;
        if (style == Style.BURST) return inBurst(reach);
        Rect p = gp.player.solidArea;
        int px = gp.player.worldX + p.x, py = gp.player.worldY + p.y;
        int x = worldX + me.solidArea.x, y = worldY + me.solidArea.y, w = me.solidArea.width, h = me.solidArea.height;
        if (style == Style.BREATH) {
            Rect ahead = ahead(x + w / 2, y + h / 2);
            x = ahead.x;
            y = ahead.y;
            w = ahead.width;
            h = ahead.height;
        } else {
            int more = gp.tileSize / 10;
            x -= more;
            y -= more;
            w += 2 * more;
            h += 2 * more;
            switch (me.direction) {
                case Entity.DIR_UP -> { y -= stab; h += stab; }
                case Entity.DIR_DOWN -> h += stab;
                case Entity.DIR_LEFT -> { x -= stab; w += stab; }
                default -> w += stab;
            }
        }
        return x < px + p.width && x + w > px && y < py + p.height && y + h > py;
    }

    /** Where a blow straight ahead lands, from its middle on. */
    private Rect ahead(int cx, int cy) {
        boolean upright = me.direction == Entity.DIR_UP || me.direction == Entity.DIR_DOWN;
        int half = width / 2;
        return new Rect(upright ? cx - half : me.direction == Entity.DIR_LEFT ? cx - reach : cx, !upright ? cy - half : me.direction == Entity.DIR_UP ? cy - reach : cy,
            upright ? 2 * half : reach, upright ? reach : 2 * half);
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

    void wears(MonsterSheet look) { frames = look.sides(MonsterSheet.Act.ATTACK); }

    private static final gfx.Color DANGER = new gfx.Color(255, 96, 84);

    /** On the ground, while it winds up: where it is going to land. */
    void drawMarks(gfx.GdxRenderer g2) {
        int since = tick - windup;
        if (!marks || !running() || style == Style.LUNGE || since > active + 5) return;
        int px = Math.max(1, (int) Math.round(gp.scale)), cx = me.getCenterX() - gp.viewLeft(), cy = me.getCenterY() - gp.viewTop();
        if (since >= 0) {                                           // it has landed: a ring runs out as far as it hurts
            if (style == Style.BURST) entity.GroundMarks.ring(g2, Math.floorDiv(cx, px) * px, Math.floorDiv(cy, px) * px, Math.round(reach / (float) px * Math.min(1f, (since + 2) / 6f)), 2, since > active ? 3 : 0, px, me.lightColor);
            return;
        }
        if (style == Style.BURST) {
            entity.GroundMarks.area(g2, Math.floorDiv(cx, px) * px, Math.floorDiv(cy, px) * px, reach / px, tension(), px, DANGER);
            return;
        }
        Rect a = ahead(cx, cy);
        int from = switch (me.direction) {
            case Entity.DIR_UP -> Entity.DIR_DOWN;
            case Entity.DIR_DOWN -> Entity.DIR_UP;
            case Entity.DIR_LEFT -> Entity.DIR_RIGHT;
            default -> Entity.DIR_LEFT;
        };
        entity.GroundMarks.strip(g2, Math.floorDiv(a.x, px) * px, Math.floorDiv(a.y, px) * px, a.width / px, a.height / px, tension(), from, px, DANGER);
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
