package entity;

import java.util.ArrayList;
import java.util.List;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_CrackedFloor;

/** Who falls into the pit of a cracked floor: a monster is beaten, a crate is gone, the hero stands on firm ground again. */
public final class Fall {

    private static final int LASTS = 26;

    private final GamePanel gp;
    private final List<One> all = new ArrayList<>();
    private One hero;
    private int firmX, firmY;                                     // where the hero stood last beside all such floors
    private boolean firm;

    /** One who is falling. */
    private static final class One {
        Entity who;
        int tick, fromX, fromY, toX, toY, edge, rimY;             // edge: below it nothing is seen of them
    }

    public Fall(GamePanel gp) { this.gp = gp; }

    /** Another map. */
    public void clear() {
        all.clear();
        hero = null;
        soon = null;
        firm = false;
    }

    /** Bosses are too big, and what flies does not care. */
    public static boolean canFall(Entity m) {
        if (!m.alive || m.dying || m.type != Entity.TYPE_MONSTER || m instanceof Boss || m instanceof BossMonster || m instanceof BOSS_WitheredTree) return false;
        return m.monsterId == null || !data.MonsterFactory.isBoss(m.monsterId) && !data.MonsterFactory.flies(m.monsterId);
    }

    private One begins(Entity who, Rect feet, IT_CrackedFloor floor, Rect at) {
        One o = new One();
        o.who = who;
        o.fromX = who.worldX;
        o.fromY = who.worldY;
        o.toX = who.worldX + at.x + at.width / 2 - feet.x - feet.width / 2;
        o.toY = who.worldY + at.y + at.height * 5 / 8 - feet.y - feet.height / 2;
        o.edge = floor.edgeBelow(at.x + at.width / 2, at.y + at.height / 2);
        o.rimY = o.edge - gp.tileSize + 16;
        gp.playSE(SFX.SWING_HEAVY, 0.6f, 0.6f);
        return o;
    }

    public void takes(Entity m, IT_CrackedFloor floor, Rect at) {
        for (int i = 0; i < gp.monster.length; i++) if (gp.monster[i] == m) gp.monster[i] = null;
        m.knockBack = false;
        m.hpBarOn = false;
        all.add(begins(m, m.ground(), floor, at));
    }

    /** Thrown into it in the middle of its own tick: it is taken in the next one. */
    public void takesSoon(Entity m, IT_CrackedFloor floor, Rect at) {
        soon = m;
        soonFloor = floor;
        soonAt = at;
    }

    private Entity soon;
    private IT_CrackedFloor soonFloor;
    private Rect soonAt;

    /** A crate that is taken out of the map. */
    public void shows(Entity crate, IT_CrackedFloor floor, Rect at) {
        Rect a = crate.solidArea;
        all.add(begins(crate, new Rect(crate.worldX + a.x, crate.worldY + a.y, a.width, a.height), floor, at));
    }

    // ── The hero ─────────────────────────────────────────────────────────────

    public boolean hasHero() { return hero != null; }
    public boolean mayTakeHero() { return hero == null && gp.gameState == GamePanel.playState && !gp.passage.isOn() && !gp.player.isLeaping() && !gp.player.isDead(); }

    public void takesHero(IT_CrackedFloor floor, Rect at) {
        if (!mayTakeHero()) return;
        gp.player.standReady();
        hero = begins(gp.player, gp.player.ground(), floor, at);
        gp.player.invincible = true;
    }

    /** A tick of the hero while they fall. */
    void tickHero() {
        Player p = gp.player;
        One o = hero;
        o.tick++;
        float t = Math.min(1f, o.tick / 8f);
        p.worldX = Math.round(o.fromX + (o.toX - o.fromX) * t);
        p.worldY = Math.round(o.fromY + (o.toY - o.fromY) * t);
        p.invincible = true;
        p.invincibleCounter = 0;
        if (o.tick < LASTS) return;
        hero = null;
        p.worldX = firm ? firmX : o.fromX;
        p.worldY = firm ? firmY : o.fromY;
        if (!firm) p.isThrownAside(new Rect(o.toX, o.toY, gp.tileSize, gp.tileSize), false);
        p.snapCamera();
        int foot = p.worldY + gp.tileSize - 6;
        Bits.dust(gp, p.getCenterX() - 10, foot, 4);
        Bits.dust(gp, p.getCenterX() + 10, foot, 4);
        if (p.life > 1) p.onHitByEnemy(1, p.worldX, p.worldY, 0);  // this alone never kills
        else gp.playSE(SFX.PLAYER_HIT);
    }

    // ── Every tick ───────────────────────────────────────────────────────────

    /** @param floors there are such floors on this map */
    public void tick(List<IT_CrackedFloor> floors) {
        if (soon != null && canFall(soon)) takes(soon, soonFloor, soonAt);
        soon = null;
        for (int i = all.size() - 1; i >= 0; i--) {
            One o = all.get(i);
            if (++o.tick < LASTS) continue;
            all.remove(i);
            gp.playSE(SFX.THUD, 0.4f, 0.6f);
            if (o.who.type != Entity.TYPE_MONSTER) continue;
            o.who.worldX = o.toX;
            o.who.worldY = o.rimY;                                  // what it had lies at the edge
            gp.player.fellDown(o.who);
        }
        Player p = gp.player;
        if (floors.isEmpty() || hero != null || gp.passage.isOn() || p.isInTheAir() || p.isInAMove() || p.isSwimming) return;
        Rect feet = p.ground(), near = new Rect(feet.x - 6, feet.y - 6, feet.width + 12, feet.height + 12);
        for (IT_CrackedFloor f : floors) if (f.artBounds().intersects(near)) return;
        firmX = p.worldX;
        firmY = p.worldY;
        firm = true;
    }

    public boolean isIn(Rect r) {
        if (hero != null && r.contains(hero.toX + gp.tileSize / 2, hero.edge - gp.tileSize / 2)) return true;
        for (One o : all) if (r.contains(o.toX + gp.tileSize / 2, o.edge - gp.tileSize / 2)) return true;
        return false;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private static int deep(int tick, int ts) { return Math.round(Math.max(0, tick - 5) * Math.max(0, tick - 5) * ts * 1.7f / ((LASTS - 5) * (LASTS - 5)) / 4f) * 4; }

    private static float shade(int tick) { return Math.max(0.1f, 1f - Math.max(0, tick - 7) / 15f); }

    /** In the pits, under everybody who stands. */
    public void draw(GdxRenderer g2) {
        for (One o : all) {
            Entity m = o.who;
            int x = m.worldX, y = m.worldY;
            float t = Math.min(1f, o.tick / 8f);
            m.worldX = Math.round(o.fromX + (o.toX - o.fromX) * t);
            m.worldY = Math.round(o.fromY + (o.toY - o.fromY) * t) + deep(o.tick, gp.tileSize);
            cut(g2, o.edge, o.tick, () -> m.draw(g2));
            m.worldX = x;
            m.worldY = y;
        }
    }

    /** How far below the edge the hero is, in pixels, here or on the way to another map. */
    public int heroDeep() { return hero != null ? deep(hero.tick, gp.tileSize) : gp.passage.fallTick() > 0 ? deep(gp.passage.fallTick(), gp.tileSize) : 0; }

    void drawHero(GdxRenderer g2, Runnable draw) {
        int tick = hero != null ? hero.tick : gp.passage.fallTick();
        if (tick <= 0) draw.run();
        else if (tick < LASTS) cut(g2, hero != null ? hero.edge : gp.passage.fallEdge(), tick, draw);
    }

    private void cut(GdxRenderer g2, int edge, int tick, Runnable draw) {
        int y = edge - gp.viewTop();
        g2.setShade(shade(tick));
        g2.beginCut();
        draw.run();
        g2.endCut(List.of(new int[] { -gp.tileSize, y, gp.screenWidth + 2 * gp.tileSize, gp.screenHeight * 2 }));
        g2.setShade(1f);
        g2.setAlpha(1f);
    }
}
