package ai;

import entity.Entity;
import gfx.geom.Rect;
import main.GamePanel;

/** Whether one can see another: no wall and no hill is between them. Water, fences and people hide nobody. */
public final class Sight {

    private static final int STEP = 8, THICK = 28; // world pixels; a wall thinner than this does not hide anybody

    private Sight() { }

    public static boolean isFree(GamePanel gp, Entity from, Entity to) {
        return !gp.eHandler.secrets.apart(from, to) && isFree(gp, from.getCenterX(), from.getCenterY(), to.getCenterX(), to.getCenterY());
    }

    /** @return whether nothing as thick as a wall is on the line between two points of the world */
    public static boolean isFree(GamePanel gp, int x0, int y0, int x1, int y1) {
        double far = Math.hypot(x1 - x0, y1 - y0);
        int behind = 0;
        for (double d = STEP; d < far; d += STEP) {
            int x = (int) (x0 + (x1 - x0) * d / far), y = (int) (y0 + (y1 - y0) * d / far);
            boolean wall = gp.cChecker.wallHits(new Rect(x - 2, y - 2, 4, 4)) && !gp.eHandler.isInWaterZone(x - 2, y - 2, 4, 4) && !gp.weather.isWater(x / gp.tileSize, y / gp.tileSize);
            behind = wall ? behind + STEP : 0;
            if (behind >= THICK) return false;
        }
        return true;
    }
}
