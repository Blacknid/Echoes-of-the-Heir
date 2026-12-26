package ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import gfx.Color;
import gfx.Font;
import gfx.GdxRenderer;
import gfx.Sprite;
import util.ResourceCache;

/**
 * Small pixel-art widget kit shared by the game screens and the map editor.
 *
 * <p>Everything is placed in whole "art pixels" of {@link #p} screen pixels each, including text and
 * icons, so the whole interface shares one pixel size. Widgets are drawn every frame and register
 * what they do when clicked; the mouse is matched against the last drawn frame, so what reacts is
 * always exactly what is on screen.
 */
public final class PixelUi {

    public static final Color INK       = new Color(12, 14, 28);
    public static final Color EDGE      = new Color(196, 221, 255);
    public static final Color PANEL     = new Color(58, 86, 152);
    public static final Color PANEL_LO  = new Color(44, 66, 122);
    public static final Color BUTTON    = new Color(30, 40, 78);
    public static final Color BUTTON_HI = new Color(50, 66, 120);
    public static final Color SLOT      = new Color(112, 152, 212);
    public static final Color SLOT_HI   = new Color(146, 184, 236);
    public static final Color CHOSEN    = new Color(150, 240, 240);
    public static final Color TEXT      = new Color(226, 238, 255);
    public static final Color DIM       = new Color(160, 184, 228);
    public static final Color GOLD      = new Color(255, 223, 122);
    public static final Color RED       = new Color(238, 75, 75);

    public static final String FACE = "m5x7"; // native size 16, so 16 * p keeps its pixels square

    /** One set of colours. edgeHi and edgeLo light a frame from above; leave them null for a flat line. */
    public record Theme(Color ink, Color edge, Color edgeHi, Color edgeLo, Color panel, Color panelLo, Color button,
                        Color buttonHi, Color slot, Color slotHi, Color text, Color dim, Color gold, Color red) { }

    /** The map editor. */
    public static final Theme BLUE = new Theme(INK, EDGE, null, null, PANEL, PANEL_LO, BUTTON, BUTTON_HI, SLOT, SLOT_HI, TEXT, DIM, GOLD, RED);

    /** The game itself: dark wood in a copper frame, taken from the village and the inventory slots. */
    public static final Theme WOOD = new Theme(
            new Color(24, 15, 14), new Color(176, 118, 72), new Color(226, 168, 104), new Color(116, 70, 46),
            new Color(66, 45, 38), new Color(50, 34, 30), new Color(40, 27, 25), new Color(96, 62, 46),
            new Color(128, 94, 68), new Color(158, 118, 84),
            new Color(250, 234, 204), new Color(196, 164, 128), new Color(255, 212, 108), new Color(236, 84, 66));

    public final Theme theme;

    public PixelUi() { this(BLUE); }
    public PixelUi(Theme theme) { this.theme = theme; }

    private record Hot(int x, int y, int w, int h, Runnable click, IntConsumer wheel) {
        boolean has(int px, int py) { return px >= x && py >= y && px < x + w && py < y + h; }
    }

    /** Screen pixels per art pixel. */
    public int p = 3;
    /** Screen size and mouse position in art pixels. */
    public int w, h, mx, my;

    /** Screen pixels added to everything drawn, for things pinned to a spot in the world. */
    private int ox, oy;

    private GdxRenderer g;
    private Font font;
    private List<Hot> hots = new ArrayList<>(), drawing = new ArrayList<>();

    /** Screen pixels per art pixel: 720p gives 3, 1080p gives 4, so a menu keeps its share of the screen. */
    public static int scaleFor(int screenH) { return Math.max(2, screenH / 240); }

    // ── Frame ────────────────────────────────────────────────────────────────

    public void begin(GdxRenderer g2, int screenW, int screenH, int mouseX, int mouseY) {
        g = g2;
        int size = scaleFor(screenH);
        if (size != p || font == null) font = new Font(FACE, Font.PLAIN, 16 * size);
        p = size;
        w = screenW / p;
        h = screenH / p;
        mx = mouseX / p;
        my = mouseY / p;
        ox = oy = 0;
        drawing.clear();
        g.setAlpha(1f);
        g.setFont(font);
    }

    public void end() {
        List<Hot> old = hots;
        hots = drawing;
        drawing = old;
    }

    /** Forget every widget, e.g. while the editor is closed. */
    public void clear() { hots.clear(); }

    /** Draw from this screen position instead of the top left corner; widgets placed this way are not clickable. */
    public void origin(int screenX, int screenY) { ox = screenX; oy = screenY; }

    private Hot at(int screenX, int screenY) {
        for (int i = hots.size() - 1; i >= 0; i--) if (hots.get(i).has(screenX / p, screenY / p)) return hots.get(i);
        return null;
    }

    public boolean covers(int screenX, int screenY) { return at(screenX, screenY) != null; }

    public void click(int screenX, int screenY) {
        Hot hot = at(screenX, screenY);
        if (hot != null && hot.click() != null) hot.click().run();
    }

    public void wheel(int screenX, int screenY, int dir) {
        for (int i = hots.size() - 1; i >= 0; i--) {
            Hot hot = hots.get(i);
            if (hot.wheel() == null || !hot.has(screenX / p, screenY / p)) continue;
            hot.wheel().accept(dir);
            return;
        }
    }

    /** Make an area react to the mouse. Either action may be null; the area still blocks the world. */
    public void hot(int x, int y, int w, int h, Runnable click, IntConsumer wheel) {
        drawing.add(new Hot(x, y, w, h, click, wheel));
    }

    /** Where the mouse is, to notice that it was moved. */
    public int mouse() { return mx * 10000 + my; }
    public boolean hover(int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    // ── Drawing ──────────────────────────────────────────────────────────────

    public void rect(int x, int y, int w, int h, Color c) {
        g.setColor(c);
        g.fillRect(ox + x * p, oy + y * p, w * p, h * p);
    }

    /** A filled box with a light line inside a dark one, corners nibbled off by a pixel. */
    public void box(int x, int y, int w, int h, Color fill, Color edge) {
        rect(x + 1, y, w - 2, h, theme.ink);
        rect(x, y + 1, w, h - 2, theme.ink);
        rect(x + 1, y + 1, w - 2, h - 2, edge);
        if (edge == theme.edge && theme.edgeHi != null) {
            rect(x + 1, y + 1, w - 2, 1, theme.edgeHi);
            rect(x + 1, y + h - 2, w - 2, 1, theme.edgeLo);
        }
        rect(x + 2, y + 2, w - 4, h - 4, fill);
        if (theme.edgeHi != null && h > 8) rect(x + 2, y + 2, w - 4, 1, SHADE); // the frame's own shadow
    }

    /** A window: a box with a darker rim and a nail in each corner. */
    public void window(int x, int y, int w, int h) {
        box(x, y, w, h, theme.panelLo, theme.edge);
        rect(x + 4, y + 4, w - 8, h - 8, theme.panel);
        if (theme.edgeHi == null) return;
        for (int nx : new int[] { x + 3, x + w - 5 }) for (int ny : new int[] { y + 3, y + h - 5 }) {
            rect(nx, ny, 2, 2, theme.edgeLo);
            rect(nx, ny, 1, 1, theme.gold);
        }
    }

    /** The same frames for screens still laid out in screen pixels; keeps their font and fade. */
    static void windowAt(GdxRenderer g2, int screenH, int x, int y, int w, int h) { at(g2, screenH, x, y).window(0, 0, w / SHARED.p, h / SHARED.p); }

    static void buttonAt(GdxRenderer g2, int screenH, int x, int y, int w, int h, boolean chosen) {
        PixelUi u = at(g2, screenH, x, y);
        u.box(0, 0, w / u.p, h / u.p, chosen ? WOOD.buttonHi : WOOD.button, chosen ? WOOD.gold : WOOD.edgeLo);
    }

    private static final PixelUi SHARED = new PixelUi(WOOD);

    /** The shared wooden kit, drawing from this screen position. Shapes and icons only, it has no font. */
    static PixelUi at(GdxRenderer g2, int screenH, int x, int y) {
        SHARED.g = g2;
        SHARED.p = scaleFor(screenH);
        SHARED.origin(x, y);
        return SHARED;
    }

    /** Swap the few characters people type that the pixel font cannot draw, instead of showing an empty box. */
    public static String clean(String s) {
        boolean plain = true;
        for (int i = 0; i < s.length() && plain; i++) plain = s.charAt(i) <= 255;
        if (plain) return s;
        return s.replace("\u2026", "...").replace('\u2014', '-').replace('\u2013', '-').replace('\uFFFD', '-')
                .replace('\u2019', '\'').replace('\u2018', '\'').replace('\u201C', '"').replace('\u201D', '"');
    }

    public int textWidth(String s) {
        s = clean(s);
        return (g.getFontMetrics(font).stringWidth(s) + p - 1) / p;
    }

    public String fit(String s, int maxW) {
        if (textWidth(s) <= maxW) return s;
        while (s.length() > 1 && textWidth(s + "..") > maxW) s = s.substring(0, s.length() - 1);
        return s.stripTrailing() + "..";
    }

    /** Break a text into lines no wider than maxW. */
    public List<String> wrap(String s, int maxW) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : clean(s).split("\n", -1)) {
            String line = "";
            for (String word : paragraph.trim().split(" +")) {
                String longer = line.isEmpty() ? word : line + " " + word;
                if (line.isEmpty() || textWidth(longer) <= maxW) { line = longer; continue; }
                lines.add(line);
                line = word;
            }
            lines.add(line);
        }
        return lines;
    }

    /** y is the top of the capital letters, which are 7 tall. */
    public void text(String s, int x, int y, Color c) {
        s = clean(s);
        g.setFont(font);
        g.setColor(theme.ink);
        g.drawString(s, ox + (x + 1) * p, oy + (y + 8) * p);
        g.setColor(c);
        g.drawString(s, ox + x * p, oy + (y + 7) * p);
    }

    /** Without the dark line below: for dark letters on something light. */
    public void flat(String s, int x, int y, Color c) {
        s = clean(s);
        g.setFont(font);
        g.setColor(c);
        g.drawString(s, ox + x * p, oy + (y + 7) * p);
    }

    public void textCentered(String s, int x, int y, int w, Color c) { text(s, x + (w - textWidth(s)) / 2, y, c); }

    /** "hud/heart" is /res/ui/hud/heart.png; a bare name is one of the editor's own icons. */
    public static Sprite iconSprite(String name) {
        return ResourceCache.loadImageIfPresent("/res/ui/" + (name.indexOf('/') < 0 ? "editor/" : "") + name + ".png");
    }

    public void icon(String name, int x, int y) {
        Sprite s = iconSprite(name);
        if (s != null) image(s, x, y, s.getWidth(), s.getHeight());
    }

    public void image(Sprite s, int x, int y, int w, int h) {
        g.drawImage(s, ox + x * p, oy + y * p, w * p, h * p);
    }

    /** A picture at screen pixels, for one that needs a size of its own. */
    public void pixels(Sprite s, int screenX, int screenY, int w, int h) { g.drawImage(s, ox + screenX, oy + screenY, w, h); }

    private static final String[] STAR = { "...#...", "..###..", "#######", ".#####.", ".##.##.", ".#...#." };
    private static final Color STAR_LO = new Color(255, 206, 90);

    /** The mark of a fine piece, 7 by 6. */
    public void star(int x, int y) {
        for (int r = -1; r < 7; r++) for (int c = -1; c < 8; c++) if (!inStar(c, r) && (inStar(c - 1, r) || inStar(c + 1, r) || inStar(c, r - 1) || inStar(c, r + 1))) rect(x + c, y + r, 1, 1, theme.ink);
        for (int r = 0; r < 6; r++) for (int c = 0; c < 7; c++) if (inStar(c, r)) rect(x + c, y + r, 1, 1, c < 4 && r < 3 ? TRAIL : STAR_LO);
    }

    private static boolean inStar(int c, int r) { return r >= 0 && r < 6 && c >= 0 && c < 7 && STAR[r].charAt(c) == '#'; }

    /** The star in the corner of its picture, if it is one. */
    void fine(entity.Entity item, int x, int y) { if (item != null && data.ItemFactory.isFine(item.itemId)) star(x, y); }

    /** A solid little triangle: dir -1 points left, 1 points right. */
    public void arrow(int x, int y, int dir, Color c) {
        for (int i = 0; i < 4; i++) rect(x + (dir < 0 ? i : 3 - i), y + 3 - i, 1, i * 2 + 1, c);
    }

    public void arrowDown(int x, int y, Color c) {
        for (int i = 0; i < 4; i++) rect(x + i, y + i, 7 - i * 2, 1, c);
    }

    private static final Color SHINE = new Color(255, 255, 255, 110), SHADE = new Color(0, 0, 0, 70);
    private static final Color TRAIL = new Color(255, 244, 214), TICK = new Color(12, 14, 28, 150);

    /**
     * A filled gauge. {@code trail} is where the fill was a moment ago (shown pale behind it) and
     * {@code parts} splits it into that many pieces when they are wide enough to count.
     */
    public void bar(int x, int y, int w, int h, float fill, float trail, int parts, Color c) {
        rect(x + 1, y, w - 2, h, theme.ink);
        rect(x, y + 1, w, h - 2, theme.ink);
        int inner = w - 2, tall = h - 2;
        rect(x + 1, y + 1, inner, tall, theme.button);
        int full = cells(fill, inner), old = cells(trail, inner);
        if (old > full) rect(x + 1 + full, y + 1, old - full, tall, TRAIL);
        if (full > 0) {
            rect(x + 1, y + 1, full, tall, c);
            rect(x + 1, y + 1, full, 1, SHINE);
            if (tall > 2) rect(x + 1, y + tall, full, 1, SHADE);
        }
        if (parts > 1 && inner / parts >= 4)
            for (int i = 1; i < parts; i++) rect(x + 1 + inner * i / parts, y + 1, 1, tall, TICK);
    }

    /** Anything above zero shows at least one pixel, and only a full gauge looks full. */
    private static int cells(float part, int size) {
        if (part <= 0.001f) return 0;
        if (part >= 0.999f) return size;
        return Math.max(1, Math.min(size - 1, Math.round(part * size)));
    }

    // ── Widgets ──────────────────────────────────────────────────────────────

    private Color face(int x, int y, int w, int h) { return hover(x, y, w, h) ? theme.buttonHi : theme.button; }

    public void textButton(String label, int x, int y, int w, int h, Color edge, Runnable click) {
        box(x, y, w, h, face(x, y, w, h), edge);
        textCentered(label, x, y + (h - 7) / 2, w, edge == theme.edge ? theme.text : edge);
        hot(x, y, w, h, click, null);
    }

    public void iconButton(String icon, int x, int y, int size, boolean lit, Runnable click) {
        box(x, y, size, size, lit ? theme.panel : face(x, y, size, size), lit ? theme.gold : theme.edge);
        icon(icon, x + (size - 16) / 2, y + (size - 16) / 2);
        hot(x, y, size, size, click, null);
    }

    /** An inventory slot; the caller draws what is in it. */
    public void slot(int x, int y, int size, boolean chosen, Runnable click) { slot(x, y, size, size, chosen, click); }

    public void slot(int x, int y, int w, int h, boolean chosen, Runnable click) {
        box(x, y, w, h, chosen ? CHOSEN : hover(x, y, w, h) ? theme.slotHi : theme.slot, chosen ? Color.WHITE : theme.edge);
        hot(x, y, w, h, click, null);
    }

    /** {@code Label [<] value [>]}, first arrow labelW from the left; the wheel works on the whole row. */
    public void stepper(String label, String value, int x, int y, int w, int labelW, IntConsumer step) {
        int size = 12;
        hot(x, y, w, size, null, dir -> step.accept(-dir)); // wheel up = more
        text(label, x, y + 2, theme.text);
        int left = x + labelW, right = x + w - size;
        box(left, y, size, size, face(left, y, size, size), theme.edge);
        arrow(left + 4, y + 2, -1, theme.text);
        hot(left, y, size, size, () -> step.accept(-1), dir -> step.accept(-dir));
        box(right, y, size, size, face(right, y, size, size), theme.edge);
        arrow(right + 4, y + 2, 1, theme.text);
        hot(right, y, size, size, () -> step.accept(1), dir -> step.accept(-dir));
        int valueX = left + size + 1, valueW = right - valueX - 1;
        textCentered(fit(value, valueW), valueX, y + 2, valueW, theme.gold);
    }
}
