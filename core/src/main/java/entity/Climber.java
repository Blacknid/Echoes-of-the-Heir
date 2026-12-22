package entity;

import audio.SFX;
import gfx.Sprite;
import main.GamePanel;
import map.Climb;

/** The hero on vines, ladders and steps: one pull after the other, with the face to the rock. */
final class Climber {

    private static final int PULL = 22, REST = 24, OVER = 12; // ticks: from one hand to the other; until both hold on; over the edge

    private final GamePanel gp;
    private final Player hero;
    private int on = Climb.NONE, time, still, over;
    private boolean up;

    Climber(GamePanel gp, Player hero) {
        this.gp = gp;
        this.hero = hero;
    }

    boolean isHolding() { return Climb.isHold(on); }
    boolean isOnSteps() { return on == Climb.STEPS; }

    /** Every tick before the hero moves. */
    void look() {
        int was = on;
        on = hero.isSwimming || hero.isHopping() ? Climb.NONE : gp.climb.of(hero);
        if (over > 0) over--;
        still++;
        if (Climb.isHold(was) == isHolding() || hero.isSwimming || hero.isHopping()) return;
        if (isHolding()) {
            time = 0;
            over = 0;
            return;
        }
        // Off it: with a push over the edge, or down onto the feet.
        if (still > 2) return;
        if (up) over = OVER;
        int x = hero.getCenterX(), y = hero.worldY + gp.tileSize - 6;
        Bits.dust(gp, x - 8, y, up ? 2 : 3);
        Bits.dust(gp, x + 8, y, up ? 2 : 3);
        hero.step(up ? 1.2f : 1.5f);
    }

    /** In parts of the usual speed: it reaches up, then pulls. */
    float pace() {
        if (on == Climb.STEPS) return 0.8f;
        return 0.6f * (0.95f - 0.75f * (float) Math.sin(2 * Math.PI * Math.floorMod(time, PULL) / PULL));
    }

    /** After a step on it. */
    void moved(boolean goesDown) {
        still = 0;
        up = !goesDown;
        time += goesDown ? -1 : 1;
        if (Math.floorMod(time, PULL) != PULL / 2) return;
        int x = hero.getCenterX(), y = hero.worldY + gp.tileSize / 2;
        float pitch = 0.92f + 0.16f * (float) Math.random();
        if (on == Climb.LADDER) {
            gp.audio.playAmbient(SFX.STEP_WOOD + (int) (Math.random() * 3), 0.34f, pitch, 0f);
            return;
        }
        gp.audio.playAmbient(SFX.RUSTLE_LEAVES + (int) (Math.random() * 3), 0.4f, pitch, 0f);
        int gid = gp.climb.tileAt(x, hero.worldY + hero.solidArea.y + hero.solidArea.height / 2);
        tile.Tile t = gid == 0 ? null : gp.tileM.getTileByGID(gid);
        if (t != null && t.image != null) Bits.breakUp(gp, "vine:" + gp.mapManager.currentMapId + gid, t.image, PieceArt.Kind.PLANT, x + (frame() < 2 ? -14 : 14), y + 16, 14, 30, gp.tileSize / 16, 2);
    }

    /** Of the pictures: 0 the left hand reaches, 2 the right one, 1 and 3 both hold on. */
    int frame() { return still > REST ? 1 : Math.floorMod(time, 2 * PULL) / (PULL / 2); }

    /** How far above their place the hero is drawn. */
    int lift() {
        if (over == 0) return 0;
        int px = (int) gp.scale;
        return (int) Math.round(Math.sin(Math.PI * over / OVER) * 5) * px;
    }

    Sprite picture(Sprite[][] frames) {
        if (!isHolding() || frames == null) return null;
        int looks = facing(), row = looks == Entity.DIR_RIGHT ? 1 : looks == Entity.DIR_LEFT ? 2 : 0;
        Sprite[] those = frames[Math.min(row, frames.length - 1)];
        return those[Math.min(frame(), those.length - 1)];
    }

    /** At a rope to the side, else up to the rock. */
    int facing() { return on == Climb.LADDER ? gp.climb.facing(hero) : Entity.DIR_UP; }
}
