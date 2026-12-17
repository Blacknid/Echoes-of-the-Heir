package ui;

/**
 * Screen shake effect system. Add shake events and apply the resulting
 * offset to the camera each frame for juicy game-feel.
 */
public class ScreenShake {

    private float intensity;    // current shake magnitude in pixels
    private float duration;     // remaining frames
    private float decay;        // how fast it fades (multiplied each frame)
    private int offsetX, offsetY;

    // A push in one direction that swings back, for blows that have one.
    private static final int KICK_TICKS = 18;
    private float kickX, kickY;
    private int kickAge = KICK_TICKS;

    /** Trigger a new shake. Stronger shakes override weaker ones. */
    public void shake(float intensity, int durationFrames) {
        if (intensity > this.intensity) {
            this.intensity = intensity;
            this.duration = durationFrames;
            this.decay = (float) Math.pow(0.01 / Math.max(0.01, intensity), 1.0 / Math.max(1, durationFrames));
        }
    }

    /**
     * Push the camera towards something, it comes back by itself.
     *
     * @param angle atan2 convention, 0 = right, +PI/2 = down
     * @param px    how far; weaker than what is left of the last push is ignored
     */
    public void kick(double angle, float px) {
        if (px <= Math.hypot(kickX, kickY) * kickLeft()) return;
        kickX = (float) -Math.cos(angle) * px;                 // the world goes the other way
        kickY = (float) -Math.sin(angle) * px;
        kickAge = 0;
    }

    private float kickLeft() { return kickAge >= KICK_TICKS ? 0f : (float) Math.pow(0.86, kickAge); }

    /** Call once per update tick. */
    public void update() {
        if (kickAge < KICK_TICKS) kickAge++;
        if (duration > 0) {
            offsetX = (int) ((Math.random() * 2 - 1) * intensity);
            offsetY = (int) ((Math.random() * 2 - 1) * intensity);
            intensity *= decay;
            duration--;
            if (duration <= 0) {
                intensity = 0;
                offsetX = 0;
                offsetY = 0;
            }
        }
    }

    public int getOffsetX() { return whole(offsetX, kickX); }
    public int getOffsetY() { return whole(offsetY, kickY); }

    /** Shake and push together, in whole art pixels (2 on screen). */
    private int whole(int shake, float kick) {
        float back = kickLeft() * (float) Math.cos(kickAge * 0.3);
        return 2 * Math.round((shake + kick * back) / 2f);
    }
    public boolean isShaking() { return duration > 0; }

    /** Convenience presets */
    public void shakeLight()  { shake(3f, 8); }
    public void shakeMedium() { shake(6f, 12); }
    public void shakeHeavy()  { shake(10f, 18); }
}
