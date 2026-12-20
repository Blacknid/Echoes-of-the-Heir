package ui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import map.Travels;
import map.WorldGuide;
import object.OBJ_Chest;
import tile.IT_Prop;
import tile.Tile;
import tile.TileManager;

/**
 * The map screen: the real map art in a window that can be dragged and zoomed with the mouse.
 *
 * <p>The tiles are 16x16 art saved at double size, so a picture with 16 pixels per tile loses nothing
 * and stays sharp at every whole zoom. Only a map too large for the window gets one more step out, a
 * smaller picture that shows all of it. The frame is laid out in art pixels, see {@link PixelUi}; the
 * map itself and what stands on it in screen pixels.
 */
public class Minimap {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final int ART = 16;                // art pixels per tile
    private static final int START_ZOOM = 2, MAX_ZOOM = 6; // screen pixels per art pixel; the game itself is at 4
    private static final int MARGIN = 6, SIDE = 7, TOP = 22, BOTTOM = 18; // around and inside the window
    private static final int MIN_W = 240;             // room for the title and buttons over a tiny map
    private static final int BUTTON = 13;

    private static final Color YOU    = T.gold();
    private static final Color PEOPLE = new Color(120, 214, 255);
    private static final Color ENEMY  = T.red();
    private static final Color CHEST  = new Color(255, 160, 60);
    private static final Color EXIT   = T.text();
    private static final Color NAME   = new Color(24, 15, 14, 190);
    private static final Color BEHIND = new Color(0, 0, 0, 150);
    private static final int FOG = 4;  // fog pixels per tile
    private static final int AWAY = 24; // art pixels between the player and the arrow to the pin

    private final GamePanel gp;
    private final PixelUi ui = new PixelUi(T);

    private boolean open = false;
    private boolean opening;        // pick the zoom for this map on the next draw
    private Sprite sharp, whole;    // the two pictures; null until they are needed
    private boolean fogLifted;      // debug mode only
    private Sprite fog;             // over what was not seen yet; made each time the map opens
    private List<WorldGuide.Goal> goals = List.of(); // looked up when the map opens
    private final List<int[]> names = new ArrayList<>(); // where names were written this frame
    private int wholeTile;          // pixels per tile in the small one
    private int zoom;               // screen pixels per art pixel, 0 = the whole map
    private int minZoom;
    private float centerX, centerY; // what the window looks at, in tiles
    private boolean dragging;
    private int dragX, dragY;

    private String hovered;

    // Where the map sits while drawing, in screen pixels: its visible part, and the map's own corner.
    private int viewX, viewY, viewW, viewH, mapX, mapY, tilePx = ART;

    public Minimap(GamePanel gp) { this.gp = gp; }

    /** The map is another one, or looks different now. Its pictures are made when they are next needed. */
    public void mapChanged() {
        drop(sharp);
        drop(whole);
        sharp = whole = null;
        gp.worldGuide.forget();
    }

    /** A picture made from pixels keeps them in memory next to the texture; let go of both. */
    private static void drop(Sprite made) {
        if (made == null) return;
        Pixmap pixels = made.texture().getTextureData().consumePixmap();
        made.texture().dispose();
        pixels.dispose();
    }

    public void toggleWorldMap() {
        open = !open;
        opening = open;
        dragging = false;
        ui.clear();
        findPlayer();
        drop(fog);
        fog = null;
        if (!open) return;
        gp.travels.update();
        goals = gp.worldGuide.goals();
    }

    public boolean isWorldMapOpen() { return open; }

    private void findPlayer() {
        centerX = gp.player.worldX / (float) gp.tileSize + 0.5f;
        centerY = gp.player.worldY / (float) gp.tileSize + 0.5f;
    }

    // ── Controls, all in screen pixels ───────────────────────────────────────

    /** Look somewhere else; the distances are in the frame's art pixels. */
    public void pan(int dx, int dy) {
        centerX += dx * ui.p / (float) tilePx;
        centerY += dy * ui.p / (float) tilePx;
    }

    public void press(int mx, int my) {
        if (ui.covers(mx, my)) { ui.click(mx, my); return; }
        dragging = inView(mx, my);
        dragX = mx;
        dragY = my;
    }

    /** The spot that was grabbed stays under the mouse. */
    public void drag(int mx, int my) {
        if (!dragging) return;
        centerX -= (mx - dragX) / (float) tilePx;
        centerY -= (my - dragY) / (float) tilePx;
        dragX = mx;
        dragY = my;
    }

    /** One step in (1) or out (-1); whatever is under the mouse stays there. */
    public void zoom(int step, int mx, int my) {
        int next = Math.max(minZoom, Math.min(MAX_ZOOM, zoom + step));
        if (next == zoom || opening) return;
        if (!inView(mx, my)) { mx = viewX + viewW / 2; my = viewY + viewH / 2; }
        float tileX = (mx - mapX) / (float) tilePx, tileY = (my - mapY) / (float) tilePx;
        zoom = next;
        tilePx = next == 0 ? wholeTile : next * ART;
        centerX = tileX - (mx - viewX - viewW / 2f) / tilePx;
        centerY = tileY - (my - viewY - viewH / 2f) / tilePx;
    }

    /** Pin the spot under the mouse, or take the pin away when it is already there. */
    public void pin(int mx, int my) {
        if (!inView(mx, my)) return;
        int x = (int) ((mx - mapX) / (float) tilePx * gp.tileSize), y = (int) ((my - mapY) / (float) tilePx * gp.tileSize);
        Travels.Pin old = gp.travels.pin;
        boolean same = old != null && old.map().equals(gp.mapManager.currentMapId)
                && Math.abs(screenX(old.x()) - mx) <= ui.p * 7 && Math.abs(screenY(old.y()) - ui.p * 4 - my) <= ui.p * 7;
        gp.travels.pin = same ? null : new Travels.Pin(gp.mapManager.currentMapId, x, y);
        gp.playSE(audio.SFX.MENU_SELECT);
    }

    private boolean inView(int mx, int my) { return mx >= viewX && my >= viewY && mx < viewX + viewW && my < viewY + viewH; }

    // ── Screen ───────────────────────────────────────────────────────────────

    public void drawWorldMap(GdxRenderer g2) {
        if (!open) return;
        int mouseX = gp.mouseH.gameX, mouseY = gp.mouseH.gameY;
        ui.begin(g2, gp.screenWidth, gp.screenHeight, mouseX, mouseY);
        int cols = gp.tileM.currentMapCols, rows = gp.tileM.currentMapRows, p = ui.p;
        int maxW = ui.w - 2 * (MARGIN + SIDE), maxH = ui.h - 2 * MARGIN - TOP - BOTTOM;

        // A map that fits starts as large as it can. Others start readable and can be seen whole by zooming out.
        int fit = Math.min(maxW * p / cols, maxH * p / rows);
        int start = Math.max(START_ZOOM, Math.min(fit / ART, MAX_ZOOM));
        minZoom = fit < ART ? 0 : Math.min(start, fit / ART);
        if (fit < ART && fit != wholeTile) {
            drop(whole);
            whole = null;
            wholeTile = Math.max(1, fit);
        }
        if (opening) zoom = start;
        opening = false;
        zoom = Math.max(minZoom, zoom);
        tilePx = zoom == 0 ? wholeTile : zoom * ART;

        // The window keeps its size while zooming, so the buttons stay under the mouse.
        int inW = Math.min(maxW, (cols * ART * start + p - 1) / p), inH = Math.min(maxH, (rows * ART * start + p - 1) / p);
        int w = Math.max(MIN_W, inW + 2 * SIDE), h = inH + TOP + BOTTOM;
        int left = (ui.w - w) / 2, top = (ui.h - h) / 2, inX = (ui.w - inW) / 2, inY = top + TOP;

        Sprite picture;
        if (zoom == 0) picture = whole = whole != null ? whole : paint(wholeTile, cols, rows);
        else picture = sharp = sharp != null ? sharp : paint(ART, cols, rows);
        int px = Math.max(1, zoom); // screen pixels per pixel of the picture
        int partW = Math.min(picture.getWidth(), inW * p / px), partH = Math.min(picture.getHeight(), inH * p / px);
        viewW = partW * px;
        viewH = partH * px;
        viewX = inX * p + (inW * p - viewW) / 2;
        viewY = inY * p + (inH * p - viewH) / 2;
        // Stop at the edges, and keep the center there so moving back answers at once.
        centerX = clamp(centerX, viewW / 2f / tilePx, cols - viewW / 2f / tilePx);
        centerY = clamp(centerY, viewH / 2f / tilePx, rows - viewH / 2f / tilePx);
        int fromX = Math.round((centerX * tilePx - viewW / 2f) / px), fromY = Math.round((centerY * tilePx - viewH / 2f) / px);
        fromX = Math.max(0, Math.min(picture.getWidth() - partW, fromX));
        fromY = Math.max(0, Math.min(picture.getHeight() - partH, fromY));
        mapX = viewX - fromX * px;
        mapY = viewY - fromY * px;

        g2.setColor(BEHIND);
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        ui.window(left, top, w, h);
        ui.textCentered(gp.worldGuide.name(gp.mapManager.currentMapId), left, top + 8, w, T.gold());
        ui.rect(inX - 1, inY - 1, inW + 2, inH + 2, T.ink());
        g2.drawImage(picture.getSubimage(fromX, fromY, partW, partH), viewX, viewY, viewW, viewH);
        if (fogged()) {
            if (fog == null) fog = paintFog(cols, rows);
            g2.setClip(viewX, viewY, viewW, viewH);
            g2.drawImage(fog, mapX, mapY, cols * tilePx, rows * tilePx);
            g2.clearClip();
        }

        hovered = null;
        names.clear();
        List<WorldGuide.Exit> exits = gp.worldGuide.exits();
        for (WorldGuide.Exit e : exits) exit(e, true);
        for (WorldGuide.Exit e : exits) exit(e, false);
        boolean chests = false, people = false, enemies = false;
        for (Entity e : gp.obj) if (e instanceof OBJ_Chest c && !e.opened && !c.isHidden()) chests |= mark(e, CHEST, "Chest");
        for (Entity e : gp.npc) if (e != null && e.alive) people |= mark(e, PEOPLE, e.name);
        for (Entity e : gp.monster) if (e != null && e.alive) enemies |= mark(e, ENEMY, e.name);
        player();
        Travels.Pin pin = gp.travels.pin;
        if (pin != null && pin.map().equals(gp.mapManager.currentMapId)) {
            int[] at = keepInView(screenX(pin.x()), screenY(pin.y()), 1, 10, 7, 1);
            flag(at[0], at[1]);
            if (near(at[0] + 2 * p, at[1] - 4 * p)) hovered = "Your pin";
        }
        int pointed = 0;
        for (WorldGuide.Goal goal : goals) {
            int[] at = keepInView(screenX(goal.x()), screenY(goal.y()) - 3 * p, 3, 11, 3, 1);
            bang(at[0], at[1] - bob() * p);
            if (near(at[0], at[1] - 5 * p) && pointed++ == 0) hovered = goal.step() == null ? goal.quest() : goal.step();
        }
        if (pointed > 1) hovered += "  (+" + (pointed - 1) + " more)";

        int bx = left + w - SIDE - BUTTON, by = top + 5;
        button("x", "Close", bx, by, this::toggleWorldMap);
        button("+", "Zoom in", bx -= BUTTON + 5, by, () -> zoom(1, -1, -1));
        button("-", "Zoom out", bx -= BUTTON + 1, by, () -> zoom(-1, -1, -1));
        button("", "Find me", bx -= BUTTON + 1, by, this::findPlayer);
        ui.arrowDown(bx + 3, by + 5, YOU);
        if (gp.debugModeEnabled) button("F", fogLifted ? "Fog: Off (debug)" : "Fog: On (debug)", bx - BUTTON - 5, by, () -> fogLifted = !fogLifted);

        int ky = top + h - 13, kx = key("You", YOU, left + SIDE, ky);
        if (people) kx = key("People", PEOPLE, kx, ky);
        if (enemies) kx = key("Enemies", ENEMY, kx, ky);
        if (chests) kx = key("Chests", CHEST, kx, ky);
        if (!goals.isEmpty()) {
            bang((kx + 2) * p, (ky + 9) * p);
            ui.text("Quest", kx + 8, ky, T.text());
            kx += 15 + ui.textWidth("Quest");
        }
        String hint = "";
        for (String s : new String[] { "Drag: Move   Wheel: Zoom   Right click: Pin   M: Close", "Wheel: Zoom   Right click: Pin   M: Close",
                                       "Right click: Pin   M: Close", "M: Close" }) {
            if (kx + ui.textWidth(s) > left + w - SIDE) continue;
            hint = s;
            break;
        }
        ui.text(hint, left + w - SIDE - ui.textWidth(hint), ky, T.dim());
        if (hovered != null && !dragging) label();
        ui.end();
    }

    private void button(String sign, String name, int x, int y, Runnable click) {
        ui.textButton(sign, x, y, BUTTON, BUTTON, T.edge(), click);
        if (ui.hover(x, y, BUTTON, BUTTON)) hovered = name;
    }

    public void release() { dragging = false; }

    private int key(String label, Color c, int kx, int ky) {
        square(kx + 1, ky + 2, 3, c);
        ui.text(label, kx + 8, ky, T.text());
        return kx + 8 + ui.textWidth(label) + 7;
    }

    private void square(int sx, int sy, int size, Color c) {
        ui.rect(sx - 1, sy - 1, size + 2, size + 2, T.ink());
        ui.rect(sx, sy, size, size, c);
    }

    /** Screen pixel of the middle of something in the world. */
    private int screenX(Entity e) { return screenX(e.worldX + gp.tileSize / 2); }
    private int screenY(Entity e) { return screenY(e.worldY + gp.tileSize / 2); }
    private int screenX(int worldX) { return mapX + Math.round(worldX / (float) gp.tileSize * tilePx); }
    private int screenY(int worldY) { return mapY + Math.round(worldY / (float) gp.tileSize * tilePx); }

    private boolean near(int sx, int sy) { return Math.abs(gp.mouseH.gameX - sx) <= ui.p * 5 && Math.abs(gp.mouseH.gameY - sy) <= ui.p * 5; }

    private static int bob() { return (int) (System.currentTimeMillis() / 330 % 2); }

    /** What to walk to waits at the edge of the view when it lies outside; the room it takes up on each side is in art pixels. */
    private int[] keepInView(int sx, int sy, int left, int above, int right, int below) {
        int p = ui.p;
        return new int[] { Math.max(viewX + (left + 1) * p, Math.min(viewX + viewW - (right + 1) * p, sx)),
                           Math.max(viewY + (above + 2) * p, Math.min(viewY + viewH - (below + 1) * p, sy)) };
    }

    /** Developers can lift the fog with a button that is only there in debug mode. */
    private boolean fogged() { return !(gp.debugModeEnabled && fogLifted); }

    private boolean known(int worldX, int worldY) {
        int ts = gp.tileSize; // gates often lie just outside the map
        int col = Math.max(0, Math.min(gp.tileM.currentMapCols - 1, worldX / ts)), row = Math.max(0, Math.min(gp.tileM.currentMapRows - 1, worldY / ts));
        return !fogged() || gp.travels.seen(col, row);
    }

    /** A way out: first the name of where it leads, near it and clear of the other names, later the spot itself. */
    private void exit(WorldGuide.Exit e, boolean name) {
        int cx = screenX(e.x()), cy = screenY(e.y()), p = ui.p;
        int[] at = keepInView(cx, cy, 2, 2, 2, 2);
        int slack = tilePx * 2 + 4 * p;
        if (Math.abs(at[0] - cx) > slack || Math.abs(at[1] - cy) > slack || !known(e.x(), e.y())) return;
        String place = gp.worldGuide.name(e.map());
        if (!name) {
            ui.origin(at[0] - p * 3 / 2, at[1] - p * 3 / 2);
            square(0, 0, 3, EXIT);
            ui.origin(0, 0);
            if (near(at[0], at[1])) hovered = place;
            return;
        }
        int w = (ui.textWidth(place) + 6) * p, h = 11 * p, below = at[1] + 4 * p, above = at[1] - 4 * p - h;
        for (int ly : new int[] { below, above }) for (int lx : new int[] { at[0] - w / 2, at[0] - w + 5 * p, at[0] - 5 * p }) {
            lx = Math.max(viewX, Math.min(viewX + viewW - w, lx));
            if (ly < viewY || ly + h > viewY + viewH || taken(lx, ly, w, h)) continue;
            names.add(new int[] { lx, ly, w, h });
            ui.origin(lx, ly);
            ui.rect(0, 0, w / p, 11, NAME);
            ui.text(place, 3, 2, T.text());
            ui.origin(0, 0);
            return;
        }
    }

    private boolean taken(int lx, int ly, int w, int h) {
        for (int[] n : names) if (lx < n[0] + n[2] && n[0] < lx + w && ly < n[1] + n[3] && n[1] < ly + h) return true;
        return false;
    }

    /** A little flag; its foot stands on this screen position. */
    private void flag(int sx, int sy) {
        ui.origin(sx, sy);
        ui.rect(-1, -10, 3, 11, T.ink());
        ui.rect(1, -10, 7, 6, T.ink());
        ui.rect(0, -9, 1, 9, T.text());
        ui.rect(1, -9, 5, 4, T.red());
        ui.rect(6, -9, 1, 1, T.red());
        ui.rect(6, -6, 1, 1, T.red());
        ui.origin(0, 0);
    }

    /** An exclamation mark; it ends just above this screen position. */
    private void bang(int sx, int sy) {
        ui.origin(sx - ui.p * 3 / 2, sy);
        ui.rect(-1, -10, 5, 10, T.ink());
        ui.rect(0, -9, 3, 5, YOU);
        ui.rect(0, -3, 3, 2, YOU);
        ui.origin(0, 0);
    }

    /** A colored square, unless it is outside the view. Says whether it was drawn. */
    private boolean mark(Entity e, Color c, String name) {
        int cx = screenX(e), cy = screenY(e), half = ui.p * 5 / 2;
        if (!inView(cx - half, cy - half) || !inView(cx + half, cy + half)) return false;
        if (e != gp.player && !known(e.worldX + gp.tileSize / 2, e.worldY + gp.tileSize / 2)) return false;
        ui.origin(cx - ui.p * 3 / 2, cy - ui.p * 3 / 2); // moves with the map, not in steps of the frame's pixels
        square(0, 0, 3, c);
        ui.origin(0, 0);
        if (near(cx, cy)) hovered = name;
        return true;
    }

    /** The player is a square with an arrow bobbing over it, to be found at a glance. */
    private void player() {
        if (!mark(gp.player, YOU, "You")) return;
        int up = 9 + bob(), cx = screenX(gp.player) - ui.p * 7 / 2, cy = screenY(gp.player) - ui.p * 3 / 2 - up * ui.p + ui.p;
        if (cy <= viewY) return;
        ui.origin(cx, cy);
        ui.arrowDown(0, 1, T.ink());
        ui.arrowDown(-1, 0, T.ink());
        ui.arrowDown(1, 0, T.ink());
        ui.arrowDown(0, 0, YOU);
        ui.origin(0, 0);
    }

    private void label() {
        hovered = ui.fit(hovered, ui.w - 30);
        int w = ui.textWidth(hovered) + 10;
        int lx = Math.max(2, Math.min(ui.w - w - 2, ui.mx - w / 2)), ly = ui.my - 20 < 2 ? ui.my + 14 : ui.my - 20;
        ui.box(lx, ly, w, 15, T.button(), T.edge());
        ui.text(hovered, lx + 5, ly + 4, T.text());
    }

    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(v, max)); }

    // ── The pin, while walking ───────────────────────────────────────────────

    /** The flag where it was planted, or an arrow around the player pointing to it. Taken away on arrival. */
    public void drawPinInWorld(GdxRenderer g2) {
        Travels.Pin pin = gp.travels.pin;
        if (pin == null || open || gp.bossIntroCutscene.isActive()) return;
        boolean here = pin.map().equals(gp.mapManager.currentMapId);
        int ts = gp.tileSize, px = gp.player.worldX + ts / 2, py = gp.player.worldY + ts / 2, x = pin.x(), y = pin.y();
        if (here && Math.hypot(x - px, y - py) < ts * 1.5) {
            gp.travels.pin = null;
            return;
        }
        if (!here) { // on another map: show the way out
            WorldGuide.Exit way = gp.worldGuide.wayTo(pin.map());
            if (way == null) return;
            x = way.x();
            y = way.y();
        }
        ui.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        int p = ui.p, shiftX = gp.player.screenX - gp.getCamWorldX(), shiftY = gp.player.screenY - gp.getCamWorldY();
        int sx = x + shiftX, sy = y + shiftY;
        if (sx > 4 * p && sy > 12 * p && sx < gp.screenWidth - 8 * p && sy < gp.screenHeight - 2 * p) {
            flag(sx, sy - bob() * p);
        } else {
            double turn = Math.PI / 16, angle = Math.round(Math.atan2(y - py, x - px) / turn) * turn; // whole steps keep the shape steady
            int away = AWAY + bob();
            ui.origin(px + shiftX + (int) Math.round(Math.cos(angle) * away) * p, py + shiftY + (int) Math.round(Math.sin(angle) * away) * p);
            pointer(angle, T.ink(), 1);
            pointer(angle, T.red(), 0);
            ui.origin(0, 0);
        }
        ui.end();
    }

    /** A long arrow head with a notch, drawn pixel by pixel so it stays pixel art in every direction. Grown by a pixel it is its own outline. */
    private void pointer(double angle, Color c, int grow) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        for (int j = -10; j <= 10; j++) for (int i = -10; i <= 10; i++) {
            double along = i * cos + j * sin, side = Math.abs(j * cos - i * sin);
            if (side <= (7 - along) * 0.45 && along >= -2 - side * 0.7) ui.rect(i - grow, j - grow, 1 + 2 * grow, 1 + 2 * grow, c);
        }
    }

    // ── Fog ──────────────────────────────────────────────────────────────────

    /** Covers the tiles never seen, with a ragged edge instead of a staircase of tiles. */
    private Sprite paintFog(int cols, int rows) {
        Pixmap pm = new Pixmap(cols * FOG, rows * FOG, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < rows * FOG; y++) for (int x = 0; x < cols * FOG; x++) {
            float tx = clamp((x + 0.5f) / FOG - 0.5f, 0, cols - 1), ty = clamp((y + 0.5f) / FOG - 0.5f, 0, rows - 1);
            int c = (int) tx, r = (int) ty;
            float fx = tx - c, fy = ty - r;
            float near = (seen(c, r) * (1 - fx) + seen(c + 1, r) * fx) * (1 - fy) + (seen(c, r + 1) * (1 - fx) + seen(c + 1, r + 1) * fx) * fy;
            int noise = (x * 374761393 ^ y * 668265263) * 1274126177 >>> 24; // 0 to 255, the same every time
            near += (noise - 128) / 640f;
            pm.drawPixel(x, y, near > 0.75f ? 0 : near > 0.45f ? 0x1c1312a0 : noise < 22 ? 0x2c1d1aff : 0x1c1312ff);
        }
        Texture tex = gfx.GdxTextureUtil.managedFromPixmap(pm);
        tex.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        return new Sprite(tex);
    }

    private int seen(int col, int row) {
        return gp.travels.seen(Math.min(col, gp.tileM.currentMapCols - 1), Math.min(row, gp.tileM.currentMapRows - 1)) ? 1 : 0;
    }

    // ── Picture ──────────────────────────────────────────────────────────────

    private float[] red, green, blue;
    private int picW, picH, pictureTile;
    private record Size(Sprite sprite, int w, int h) { }
    private final Map<Size, float[]> shrunk = new HashMap<>();

    /** Put every tile and tree into a picture with this many pixels per tile. */
    private Sprite paint(int tile, int cols, int rows) {
        pictureTile = tile;
        picW = cols * tile;
        picH = rows * tile;
        red = new float[picW * picH];
        green = new float[picW * picH];
        blue = new float[picW * picH];
        Color ground = gp.tileM.mapBackgroundColor;
        java.util.Arrays.fill(red, ground.getRed());
        java.util.Arrays.fill(green, ground.getGreen());
        java.util.Arrays.fill(blue, ground.getBlue());

        Sprite.beginPixelBatch(); // every sheet is decoded once instead of once per pixel
        try {
            TileManager tiles = gp.tileM;
            for (int l = 0; l < tiles.mapLayers.size(); l++) {
                int[][] layer = tiles.mapLayers.get(l);
                byte[][] flips = tiles.mapFlipLayers.get(l);
                float offX = tiles.layerOffsetX.get(l), offY = tiles.layerOffsetY.get(l), opacity = tiles.layerOpacity.get(l);
                for (int row = 0; row < rows; row++) {
                    for (int col = 0; col < cols && col < layer.length; col++) {
                        if (row >= layer[col].length || layer[col][row] == 0) continue;
                        Tile t = tiles.getTileByGID(layer[col][row]);
                        if (t == null || t.image == null) continue;
                        stamp(t.image, col * gp.tileSize + offX, row * gp.tileSize + offY - t.drawOffsetY, flips[col][row], opacity);
                    }
                }
            }
            for (Entity e : gp.iTile) {
                if (e instanceof IT_Prop prop) prop.eachPiece((s, wx, wy) -> stamp(s, wx, wy, 0, 1f));
            }
        } finally {
            Sprite.endPixelBatch();
            shrunk.clear();
        }

        Pixmap pm = new Pixmap(picW, picH, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        for (int i = 0; i < red.length; i++) {
            pm.drawPixel(i % picW, i / picW, Math.round(red[i]) << 24 | Math.round(green[i]) << 16 | Math.round(blue[i]) << 8 | 255);
        }
        red = green = blue = null;
        Texture tex = gfx.GdxTextureUtil.managedFromPixmap(pm);
        tex.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        return new Sprite(tex);
    }

    /** Lay a sprite over the picture where it stands in the world. flip has Tiled's bits: 1 = H, 2 = V, 4 = diagonal. */
    private void stamp(Sprite s, float worldX, float worldY, int flip, float opacity) {
        // Round the edges, not the sizes, so the parts of a tree meet without a gap.
        float k = pictureTile / (float) gp.tileSize;
        int left = Math.round(worldX * k), top = Math.round(worldY * k);
        int w = Math.max(1, Math.round((worldX + s.getWidth()) * k) - left), h = Math.max(1, Math.round((worldY + s.getHeight()) * k) - top);
        float[] px = shrunk.computeIfAbsent(new Size(s, w, h), key -> shrink(s, w, h, pictureTile == ART));
        for (int j = 0; j < h; j++) {
            int py = top + j;
            if (py < 0 || py >= picH) continue;
            for (int i = 0; i < w; i++) {
                int at = left + i;
                if (at < 0 || at >= picW) continue;
                int sx = (flip & 1) != 0 ? w - 1 - i : i, sy = (flip & 2) != 0 ? h - 1 - j : j;
                if ((flip & 4) != 0 && w == h) { int swap = sx; sx = sy; sy = swap; }
                int from = (sy * w + sx) * 4;
                float keep = 1f - px[from + 3] * opacity;
                at += py * picW;
                red[at] = red[at] * keep + px[from] * opacity;
                green[at] = green[at] * keep + px[from + 1] * opacity;
                blue[at] = blue[at] * keep + px[from + 2] * opacity;
            }
        }
    }

    /**
     * A sprite as w x h pixels of red, green, blue (already times alpha) and alpha 0..1. Sharp takes the
     * last native pixel of each, which is right wherever a sheet's doubled pixels start; otherwise they are averaged.
     */
    private static float[] shrink(Sprite s, int w, int h, boolean sharp) {
        int nw = s.nativeWidth(), nh = s.nativeHeight();
        float[] out = new float[w * h * 4];
        for (int j = 0; j < h; j++) {
            int y0 = j * nh / h, y1 = Math.max(y0 + 1, (j + 1) * nh / h);
            for (int i = 0; i < w; i++) {
                int x0 = i * nw / w, x1 = Math.max(x0 + 1, (i + 1) * nw / w), o = (j * w + i) * 4;
                if (sharp) { x0 = x1 - 1; y0 = y1 - 1; }
                float part = 1f / ((x1 - x0) * (y1 - y0));
                for (int sy = y0; sy < y1; sy++) for (int sx = x0; sx < x1; sx++) {
                    int argb = s.getRGB(sx, sy);
                    float a = (argb >>> 24) / 255f * part;
                    out[o] += (argb >> 16 & 255) * a;
                    out[o + 1] += (argb >> 8 & 255) * a;
                    out[o + 2] += (argb & 255) * a;
                    out[o + 3] += a;
                }
            }
        }
        return out;
    }
}

