package ui;

import java.util.Map;
import java.util.WeakHashMap;

import entity.Entity;
import gfx.Sprite;
import gfx.geom.Rect;

/** Where in the world somebody's head begins, whatever empty rows and columns their picture has. Signs, tags and life bars go above it. */
public final class HeadTop {

    /** Of a picture: the first row that is not empty, and the middle of what one sees; in parts of its size. */
    private record Look(float top, float middle) { }
    private static final Look WHOLE = new Look(0f, 0.5f);
    private static final Map<Sprite, Look> LOOKS = new WeakHashMap<>();

    private HeadTop() { }

    /** Its upper edge is the top of the head, the middle of its width the middle of the body. Does not move with the steps. */
    public static Rect of(Entity e) {
        int ts = e.tileSize(), w = (int) (ts * e.spriteScale), h = w;
        Sprite s = e.standingSprite();
        if (s == null || s.getWidth() == 0) return new Rect(e.worldX, e.worldY, ts, ts);
        h = Math.round(w * (s.getHeight() / (float) s.getWidth()));
        Look look = look(s);
        int left = e.worldX - (w - ts) / 2, top = e.worldY - (h - ts); // as in Entity.draw
        return new Rect(left + Math.round(w * look.middle) - ts / 2, top + Math.round(h * look.top), ts, Math.round(h * (1 - look.top)));
    }

    private static Look look(Sprite s) {
        Look known = LOOKS.get(s);
        if (known != null) return known;
        if (s.region() == null || s.isHeadless()) return WHOLE;
        Look found = WHOLE;
        Sprite.beginPixelBatch();
        try {
            found = study(s);
        } catch (com.badlogic.gdx.utils.GdxRuntimeException e) { /* half-saved picture: do without */
        } finally {
            Sprite.endPixelBatch();
        }
        LOOKS.put(s, found);
        return found;
    }

    private static Look study(Sprite s) {
        int w = s.nativeWidth(), h = s.nativeHeight(), top = -1, left = w, right = -1;
        for (int y = 0; y < h; y++) {
            int here = 0;
            for (int x = 0; x < w; x++) {
                if (s.getRGB(x, y) >>> 24 < 128) continue;
                here++;
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
            if (top < 0 && here >= Math.max(2, w / 24)) top = y;    // the tip of a feather or a spear is no head
        }
        return top < 0 ? WHOLE : new Look(top / (float) h, (left + right + 1) / 2f / w);
    }
}
