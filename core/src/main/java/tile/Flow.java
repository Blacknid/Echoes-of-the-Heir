package tile;

import java.util.List;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;

/** Water that runs one way, in one or more boxes: what floats in it drifts along. */
public final class Flow {

    private static final Color LIGHT = new Color(226, 246, 252);

    public final int dx, dy;
    private final GamePanel gp;
    private final List<Rect> parts;

    public Flow(GamePanel gp, List<Rect> parts, int way) {
        this.gp = gp;
        this.parts = parts;
        dx = way == entity.Entity.DIR_LEFT ? -1 : way == entity.Entity.DIR_RIGHT ? 1 : 0;
        dy = way == entity.Entity.DIR_UP ? -1 : way == entity.Entity.DIR_DOWN ? 1 : 0;
    }

    public boolean isIn(int x, int y) {
        for (Rect r : parts) if (r.contains(x, y)) return true;
        return false;
    }

    /** Short light strokes that run with the water. */
    public void draw(GdxRenderer g2) {
        int ts = gp.tileSize, px = Math.max(1, (int) Math.round(gp.scale)), left = gp.viewLeft(), top = gp.viewTop(), run = ts * 2, now = gp.ticks();
        g2.setColor(LIGHT);
        for (Rect area : parts) {
            int step = ts / 2, fromX = area.x + Math.max(0, Math.floorDiv(left - run - area.x, step)) * step, fromY = area.y + Math.max(0, Math.floorDiv(top - run - area.y, step)) * step;
            for (int y = fromY; y < Math.min(area.y + area.height, top + gp.screenHeight + run); y += step) for (int x = fromX; x < Math.min(area.x + area.width, left + gp.screenWidth + run); x += step) {
                int n = (x / 32 * 73856093 ^ y / 32 * 19349663) >>> 3;
                if (n % 5 > 2) continue;
                int gone = (now + n % 97) % 96, at = gone * 9 / 10 / px * px, wide = (8 + n % 9) * px;
                int wx = x + dx * at + n / 7 % 16 * dy * dy, wy = y + dy * at + n / 7 % 16 * dx * dx, toX = wx + (dx != 0 ? wide : 0), toY = wy + (dy != 0 ? wide : 0);
                if (!isIn(wx, wy) || !isIn(toX, toY) || gp.eHandler.secrets.isOnWay(wx, wy)) continue;
                boolean seen = gp.shoreline.isWater(wx, wy) && gp.shoreline.isWater(toX, toY) || gp.weather.isWater(wx / ts, wy / ts) && gp.weather.isWater(toX / ts, toY / ts);
                if (!seen) continue;
                g2.setAlpha(0.6f * Math.min(1f, Math.min(gone, 96 - gone) / 18f));
                g2.fillRect(Math.floorDiv(wx - left, px) * px, Math.floorDiv(wy - top, px) * px, dx != 0 ? wide : px, dy != 0 ? wide : px);
            }
        }
        g2.setAlpha(1f);
    }
}
