package object;

import entity.Entity;
import gfx.Color;
import gfx.Sprite;
import main.GamePanel;

/**
 * What a monster shoots that is not an arrow ("projectileType" in monsters.json is then the path of its picture): flies and hurts as an
 * arrow does. The picture has four rows, down, left, right, up, with two frames of the same size in each. What also flies at an angle has
 * four rows more: down left, down right, up left, up right.
 */
public class OBJ_Shot extends OBJ_Arrow {

    private static final int[] SIDES = {Entity.DIR_DOWN, Entity.DIR_LEFT, Entity.DIR_RIGHT, Entity.DIR_UP};

    private Color color;

    public OBJ_Shot(GamePanel gp, String path) {
        super(gp);
        Sprite[][] rows = pictures(path, 4);
        if (rows == null) return;
        walkFrames = rows;
        name = path.substring(path.lastIndexOf('/') + 1).replace('_', ' ');
        Sprite sheet = util.ResourceCache.loadImageIfPresent(path + ".png");
        int size = sheet.getWidth() / 2;
        int middle = sheet.isHeadless() ? 0 : sheet.getRGB(size / 2, size / 2);
        if (middle >>> 24 == 255) color = new Color(middle >> 16 & 255, middle >> 8 & 255, middle & 255);
    }

    /** [side][frame], the sides as in Entity and after them those at an angle; null if there is no such picture. */
    public static Sprite[][] pictures(String path, int rows) {
        Sprite sheet = util.ResourceCache.loadImageIfPresent(path + ".png");
        int size = sheet == null ? 0 : sheet.getWidth() / 2;
        if (size < 1 || sheet.getHeight() < rows * size) {
            System.out.println("[OBJ_Shot] " + path + ".png " + (sheet == null ? "is not there" : "should be two frames wide and " + rows + " high") + ", it shoots arrows");
            return null;
        }
        Sprite[][] out = new Sprite[rows][2];
        for (int r = 0; r < rows; r++) for (int f = 0; f < 2; f++) out[r < 4 ? SIDES[r] : r][f] = sheet.getSubimage(f * size, r * size, size, size);
        return out;
    }

    @Override
    public Color getParticleColor() { return color == null ? super.getParticleColor() : color; }
}
