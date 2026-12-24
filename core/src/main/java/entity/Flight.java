package entity;

import main.GamePanel;

/** A monster that was thrown by a bouncy mushroom. It thinks of nothing else until it is down again. */
public final class Flight {

    private final Entity who;
    private final int fromX, fromY, toX, toY, ticks, high;
    private int tick;

    public Flight(Entity who, int toX, int toY, int ticks, int high) {
        this.who = who;
        fromX = who.worldX;
        fromY = who.worldY;
        this.toX = toX;
        this.toY = toY;
        this.ticks = ticks;
        this.high = high;
        who.knockBack = false;
    }

    public void tick(GamePanel gp) {
        float t = Math.min(1f, ++tick / (float) ticks);
        who.worldX = Math.round(fromX + (toX - fromX) * t);
        who.worldY = Math.round(fromY + (toY - fromY) * t);
        if (tick < ticks) return;
        who.flight = null;
        Bits.dust(gp, who.getCenterX(), who.worldY + gp.tileSize - 6, 5);
        if (gp.isEntityInViewport(who, 0)) gp.playSE(audio.SFX.THUD, 0.4f, 1.2f);
    }

    /** Pixels above its place. */
    public int lift() { return lift(tick / (float) ticks, high); }

    static int lift(float t, int high) { return Math.round(4 * t * (1 - t) * high / 4f) * 4; }
}
