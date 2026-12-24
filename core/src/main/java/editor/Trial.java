package editor;

import java.util.List;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import ui.PixelUi;

/**
 * "Play from here": the game runs from a spot on the map being edited, saved or not. Going back puts everything as it
 * was before. Nothing is written to the saves meanwhile.
 */
final class Trial {

    private final GamePanel gp;
    private final MapEditor editor;
    private final PixelUi ui = new PixelUi();

    private Snapshot before;
    private boolean ending;

    Trial(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    boolean isRunning() { return before != null; }

    /** The middle of the hero's feet comes to this point, or as near to it as there is room. */
    boolean start(int wx, int wy) {
        int[] at = freeSpot(wx, wy);
        if (at == null) {
            editor.say("No room to stand here");
            return false;
        }
        before = new Snapshot(gp);
        gp.eHandler.secrets.forgetAll();
        ending = false;
        gp.player.worldX = at[0];
        gp.player.worldY = at[1];
        gp.mapManager.retrySpawnCol = Math.floorDiv(at[0] + gp.tileSize / 2, gp.tileSize);
        gp.mapManager.retrySpawnRow = Math.floorDiv(at[1] + gp.tileSize / 2, gp.tileSize);
        return true;
    }

    private int[] freeSpot(int wx, int wy) {
        Rect feet = gp.player.solidArea;
        int x = wx - feet.x - feet.width / 2, y = wy - feet.y - feet.height / 2, t = gp.tileSize;
        for (int far = 0; far <= 12; far++) {
            for (int dy = -far; dy <= far; dy++) {
                for (int dx = -far; dx <= far; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != far) continue;
                    Rect at = new Rect(x + dx * t / 2 + feet.x, y + dy * t / 2 + feet.y, feet.width, feet.height);
                    if (gp.cChecker.isFree(at)) return new int[] { at.x - feet.x, at.y - feet.y };
                }
            }
        }
        return null;
    }

    /** Go back at the next tick, not in the middle of one. */
    void end() { ending = isRunning(); }

    /** Once a tick, whatever the game shows. True if the test has just ended. */
    boolean isOver() { return isRunning() && (ending || gp.gameState == GamePanel.titleState); }

    void putBack() {
        before.putBack();
        before = null;
        ending = false;
    }

    void draw(GdxRenderer g2) {
        ui.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        String s = "Testing - F5 goes back";
        int w = ui.textWidth(s) + 12, x = (ui.w - w) / 2;
        ui.box(x, 4, w, 14, PixelUi.BUTTON, PixelUi.GOLD);
        ui.text(s, x + 6, 7, PixelUi.GOLD);
        ui.end();
    }
}
