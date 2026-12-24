package map;

import java.util.List;

import entity.Entity;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_Bridge;

/** A short look at what a signal opens. The hero stands still and the world waits meanwhile. */
public final class SignalLook {

    private static final int STAYS = 85, AFTER = 40, BACK = 34, MOST = 420; // ticks; after a bridge is ready; in case it never is
    private static final float FITS = 0.7f, PACE = 0.09f;                   // of the screen; how fast it follows
    private static final float CLOSER = 2f;                                 // at most, to get something at the edge of the map into the middle

    private final GamePanel gp;
    private String signal = "";
    private int ticks = -1, there, leaves;  // -1 = none; ticks until the camera is there, and when it goes back
    private Rect at;
    private IT_Bridge bridge;               // it is laid while one looks on
    private float x, y;                     // of the world: what is in the middle
    private float zoom;

    private static final int FINISHES = 45; // ticks at most, that the hero may go on with a blow or a dash
    private record Next(String signal, List<Entity> those) {}
    private final java.util.ArrayDeque<Next> next = new java.util.ArrayDeque<>();
    private int waited;

    SignalLook(GamePanel gp) { this.gp = gp; }

    public boolean isActive() { return ticks >= 0; }

    /** It opens only once the camera is there, so that the player sees it. */
    boolean holdsBack(String which) {
        if (isActive() && ticks < there + 8 && signal.equals(which)) return true;
        for (Next n : next) if (n.signal.equals(which)) return true;
        return false;
    }

    /**
     * As soon as the hero is done with a blow or a jump, and nobody talks.
     * @param those all that open now, the nearest first
     */
    void begin(String which, List<Entity> those) {
        if (those.isEmpty() || isShared() || gp.player.life <= 0) return;
        next.add(new Next(which, those));
    }

    private boolean isShared() { return gp.multiplayerMode || gp.bleSession != null && gp.bleSession.isActive(); }

    private void beginNext() {
        if (next.isEmpty()) return;
        if (isShared() || gp.player.life <= 0) {
            next.clear();
            return;
        }
        if (gp.gameState != GamePanel.playState || gp.cameraLocked) return;
        if (gp.player.isInTheAir() || gp.player.isInAMove() && waited++ < FINISHES) return;
        waited = 0;
        Next n = next.poll();
        start(n.signal, n.those);
    }

    private void start(String which, List<Entity> those) {
        signal = which;
        bridge = null;
        at = null;
        for (Entity e : those) {
            Rect r = e.artBounds(), both = at == null ? r : at.union(r);
            if (at != null && (both.width > gp.screenWidth * FITS || both.height > gp.screenHeight * FITS)) continue;
            at = both;
            if (bridge == null && e instanceof IT_Bridge b) bridge = b;
        }
        x = goalX();
        y = goalY();
        zoom = Math.max(1f, Math.min(CLOSER, Math.max(closer(x, gp.camLeftFor(x), gp.screenWidth), closer(y, gp.camTopFor(y), gp.screenHeight))));
        zoom = Math.max(1f, Math.min(zoom, Math.min(gp.screenWidth * 0.85f / at.width, gp.screenHeight * 0.85f / at.height)));
        there = Math.max(26, Math.min(60, (int) (Math.hypot(x - gp.player.getCenterX(), y - gp.player.getCenterY()) / 30)));
        leaves = there + STAYS;
        ticks = 0;
        gp.ui.npc = null; // or the last talk would be shown again
        gp.dlgBarsTarget = 1f;
        gp.cameraLocked = true;
        gp.gameState = GamePanel.cutsceneState;
        show(0f);
    }

    // The middle of it, or if it is too long for the screen the place where it is worked on.
    private float goalX() { return goal(at.x, at.width, gp.screenWidth, bridge == null ? 0 : bridge.workX()); }
    private float goalY() { return goal(at.y, at.height, gp.screenHeight, bridge == null ? 0 : bridge.workY()); }

    private static float goal(int from, int size, int screen, int work) {
        float room = screen * FITS / 2;
        return size <= 2 * room ? from + size / 2f : Math.max(from + room, Math.min(from + size - room, work));
    }

    /** How much bigger it has to be, to be in the middle although the camera stops at the edge of the map. */
    private static float closer(float middle, int from, int screen) {
        float half = screen / 2f, off = Math.abs(middle - from - half);
        return half / Math.max(1f, half - off);
    }

    public void update() {
        if (!isActive()) {
            beginNext();
            return;
        }
        ticks++;
        if (bridge != null && ticks > there) {
            if (!bridge.isOpen() && ticks < MOST) leaves = Math.max(leaves, ticks + AFTER);
            if (ticks < leaves) {
                x += (goalX() - x) * PACE;
                y += (goalY() - y) * PACE;
            }
        }
        float k = ticks <= there ? ticks / (float) there : ticks <= leaves ? 1f : 1f - (ticks - leaves) / (float) BACK;
        if (k <= 0f) end();
        else show(k * k * (3f - 2f * k));
    }

    /** @param k 0 = as the hero sees it, 1 = there */
    private void show(float k) {
        int fromX = gp.player.worldX, fromY = gp.player.worldY, left = gp.camLeftFor(x), top = gp.camTopFor(y);
        gp.cameraWorldX = fromX + Math.round((left + gp.player.screenX - fromX) * k);
        gp.cameraWorldY = fromY + Math.round((top + gp.player.screenY - fromY) * k);
        gp.dlgZoom = gp.dlgZoomTarget = 1f + (zoom - 1f) * k;
        gp.dlgPanX = gp.dlgPanTargetX = Math.round(pan(x - left, gp.screenWidth) * k);
        gp.dlgPanY = gp.dlgPanTargetY = Math.round(pan(y - top, gp.screenHeight) * k);
        gp.viewChanged();
    }

    /** As far as nothing beyond the edge of the map can be seen. */
    private float pan(float on, int screen) {
        float half = screen / 2f, most = half * (zoom - 1f);
        return Math.max(-most, Math.min(most, (half - on) * zoom));
    }

    /** Also what still waits to be shown. */
    void stop() {
        next.clear();
        waited = 0;
        end();
    }

    private void end() {
        if (!isActive()) return;
        gp.keyH.enterPressed = gp.keyH.dashPressed = gp.mouseH.leftClicked = false; // nothing pressed meanwhile happens now
        ticks = -1;
        bridge = null;
        gp.cameraLocked = false;
        gp.dlgZoom = gp.dlgZoomTarget = 1f;
        gp.dlgPanX = gp.dlgPanTargetX = gp.dlgPanY = gp.dlgPanTargetY = 0f;
        gp.dlgBarsTarget = 0f;
        gp.viewChanged();
        if (gp.gameState == GamePanel.cutsceneState) gp.gameState = GamePanel.playState;
    }
}
