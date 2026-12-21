package ui;

import java.util.HashMap;
import java.util.Map;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.GdxRuntimeException;

import gfx.Sprite;
import main.GamePanel;

/**
 * The mouse pointer as pixel art: a pointer in the game (a speech bubble over
 * somebody you can talk to), the chosen tool in the map editor. It is the
 * system's own cursor with our picture, so it never lags behind the hand. Repaint the PNG to change one.
 */
public final class GameCursor {

    private static final String POINTER = "cursor/arrow", TALK = "cursor/talk";

    /** The pixel of each picture that does the pointing. The rest point with their lower left corner. */
    private static final Map<String, int[]> TIPS = Map.of(
        POINTER, new int[]{ 0, 0 }, "brush", new int[]{ 14, 3 }, "bucket", new int[]{ 7, 14 },
        "hand", new int[]{ 7, 7 }, "grab", new int[]{ 7, 7 }, "broom", new int[]{ 3, 13 },
        "dropper", new int[]{ 0, 14 }, "spot", new int[]{ 4, 14 });
    private static final int[] CORNER = { 1, 14 };

    private final GamePanel gp;
    private final Map<String, Cursor> made = new HashMap<>(); // null values: could not be made
    private String shown = "";

    public GameCursor(GamePanel gp) { this.gp = gp; }

    /** Once a frame. */
    public void update() {
        if (Gdx.app.getType() != Application.ApplicationType.Desktop) return;
        String tool = gp.mapEditor.cursor();
        String name = tool != null ? tool : gp.mouseH.personUnderMouse() != null || gp.mouseH.thingUnderMouse() != null ? TALK : POINTER;
        // One step smaller than the menus' pixels, so a tool does not hide the tile it works on.
        int size = Math.max(2, PixelUi.scaleFor(gp.screenHeight) - 1) * Math.max(1, Gdx.graphics.getHeight() / gp.screenHeight);
        String key = name + " " + size;
        if (key.equals(shown)) return;
        shown = key;
        if (!made.containsKey(key)) made.put(key, make(name, size));
        Cursor cursor = made.get(key);
        if (cursor != null) Gdx.graphics.setCursor(cursor);
        else Gdx.graphics.setSystemCursor(Cursor.SystemCursor.Arrow);
    }

    /** The pictures have changed: make them again when they are needed. */
    public void forget() {
        Gdx.graphics.setSystemCursor(Cursor.SystemCursor.Arrow);
        for (Cursor c : made.values()) if (c != null) c.dispose();
        made.clear();
        shown = "";
    }

    private static Cursor make(String name, int size) {
        Sprite s = PixelUi.iconSprite(name);
        if (s == null) return null;
        Pixmap picture = picture(s, size);
        int[] tip = TIPS.getOrDefault(name, CORNER);
        try {
            return Gdx.graphics.newCursor(picture, tip[0] * size + size / 2, tip[1] * size + size / 2);
        } catch (GdxRuntimeException e) {
            System.out.println("[GameCursor] " + name + ": " + e.getMessage());
            return null;
        } finally {
            picture.dispose();
        }
    }

    /** The sprite with every pixel {@code size} wide, on a square whose side is a power of two, as cursors need. */
    static Pixmap picture(Sprite s, int size) {
        int side = Integer.highestOneBit(Math.max(s.getWidth(), s.getHeight()) * size * 2 - 1);
        Pixmap out = new Pixmap(side, side, Pixmap.Format.RGBA8888);
        out.setBlending(Pixmap.Blending.None);
        Sprite.beginPixelBatch();
        for (int y = 0; y < s.getHeight(); y++) {
            for (int x = 0; x < s.getWidth(); x++) {
                int argb = s.getRGB(x, y);
                out.setColor(argb << 8 | argb >>> 24);
                out.fillRectangle(x * size, y * size, size, size);
            }
        }
        Sprite.endPixelBatch();
        return out;
    }
}
