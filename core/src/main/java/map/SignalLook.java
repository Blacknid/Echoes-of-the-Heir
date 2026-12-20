package map;

import gfx.geom.Rect;
import main.GamePanel;

/** A short look at what a signal opens, when that is too far away to be seen. The world waits meanwhile. */
public final class SignalLook {

    private static final int STAYS = 85, BACK = 34; // ticks

    private final GamePanel gp;
    private String signal = "";
    private int ticks = -1, there;          // -1 = none; ticks until the camera is there
    private int homeX, homeY, toX, toY;

    SignalLook(GamePanel gp) { this.gp = gp; }

    public boolean isActive() { return ticks >= 0; }

    /** It opens only once the camera is there, so that the player sees it. */
    boolean holdsBack(String which) { return isActive() && ticks < there + 8 && signal.equals(which); }

    void begin(String which, Rect at) {
        if (isActive() || gp.gameState != GamePanel.playState || gp.cameraLocked || gp.multiplayerMode
                || gp.bleSession != null && gp.bleSession.isActive()) return;
        signal = which;
        homeX = gp.player.worldX;
        homeY = gp.player.worldY;
        toX = at.x + (at.width - gp.tileSize) / 2;
        toY = at.y + (at.height - gp.tileSize) / 2;
        there = Math.max(26, Math.min(60, (int) (Math.hypot(toX - homeX, toY - homeY) / 30)));
        ticks = 0;
        gp.ui.npc = null; // or the last talk would be shown again
        gp.dlgZoom = gp.dlgZoomTarget = 1f;
        gp.dlgPanX = gp.dlgPanTargetX = gp.dlgPanY = gp.dlgPanTargetY = 0f;
        gp.dlgBarsTarget = 1f;
        gp.cameraWorldX = homeX;
        gp.cameraWorldY = homeY;
        gp.cameraLocked = true;
        gp.gameState = GamePanel.cutsceneState;
    }

    public void update() {
        if (!isActive()) return;
        ticks++;
        float k = ticks <= there ? ticks / (float) there : ticks <= there + STAYS ? 1f : 1f - (ticks - there - STAYS) / (float) BACK;
        if (k <= 0f) {
            stop();
            return;
        }
        k = k * k * (3f - 2f * k);
        gp.cameraWorldX = homeX + Math.round((toX - homeX) * k);
        gp.cameraWorldY = homeY + Math.round((toY - homeY) * k);
        gp.viewChanged();
    }

    void stop() {
        if (!isActive()) return;
        ticks = -1;
        gp.cameraLocked = false;
        gp.dlgBarsTarget = 0f;
        if (gp.gameState == GamePanel.cutsceneState) gp.gameState = GamePanel.playState;
    }
}
