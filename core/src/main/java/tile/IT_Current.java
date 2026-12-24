package tile;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** Water that flows one way: what floats in it drifts along until something stops it or it comes ashore. */
public class IT_Current extends interactiveTile {

    private static final Color LIGHT = new Color(226, 246, 252);

    private final Rect area;
    final int dx, dy;

    public IT_Current(GamePanel gp, int worldX, int worldY, int w, int h, int way) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        area = new Rect(worldX, worldY, w, h);
        dx = way == DIR_LEFT ? -1 : way == DIR_RIGHT ? 1 : 0;
        dy = way == DIR_UP ? -1 : way == DIR_DOWN ? 1 : 0;
        solidArea.setBounds(0, 0, 0, 0);
    }

    boolean isIn(int x, int y) { return area.contains(x, y); }

    /** Short light strokes that run with the water. */
    @Override
    public void drawFlat(GdxRenderer g2) {
        int ts = gp.tileSize, px = Math.max(1, (int) Math.round(gp.scale)), left = gp.viewLeft(), top = gp.viewTop(), run = ts * 2, now = gp.ticks();
        g2.setColor(LIGHT);
        for (int y = area.y; y < area.y + area.height; y += ts / 2) for (int x = area.x; x < area.x + area.width; x += ts / 2) {
            int sx = x - left, sy = y - top;
            if (sx < -run || sy < -run || sx > gp.screenWidth + run || sy > gp.screenHeight + run) continue;
            int n = (x / 32 * 73856093 ^ y / 32 * 19349663) >>> 3;
            if (n % 5 > 2) continue;
            int gone = (now + n % 97) % 96, at = gone * 9 / 10 / px * px, wide = (8 + n % 9) * px;
            int wx = x + dx * at + n / 7 % 16 * dy * dy, wy = y + dy * at + n / 7 % 16 * dx * dx;
            if (!area.contains(wx, wy) || !area.contains(wx + (dx != 0 ? wide : 0), wy + (dy != 0 ? wide : 0))) continue;
            if (gp.eHandler.secrets.isOnWay(wx, wy)) continue;
            if (!gp.eHandler.isWaterThere(new Rect(wx, wy, dx != 0 ? wide : 2, dy != 0 ? wide : 2)) && !gp.weather.isWater(wx / ts, wy / ts)) continue;
            g2.setAlpha(0.6f * Math.min(1f, Math.min(gone, 96 - gone) / 18f));
            g2.fillRect(Math.floorDiv(wx - left, px) * px, Math.floorDiv(wy - top, px) * px, dx != 0 ? wide : px, dy != 0 ? wide : px);
        }
        g2.setAlpha(1f);
    }

    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(area.x, area.y, area.width, area.height); }
    @Override public Sprite portraitSprite() { return SecretArt.anywhere("current"); }
}
