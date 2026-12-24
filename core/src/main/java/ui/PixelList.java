package ui;

import gfx.Color;
import gfx.geom.Rect;

/**
 * The rows on the left of a book-like screen: the mouse over one lights it up, a click chooses it, the wheel and the bar only scroll.
 * Keys move the choice, and the list follows. All sizes are in art pixels, see {@link PixelUi}.
 */
final class PixelList {

    static final int NONE = -1, BAR = -2;
    private static final int BAR_W = 5;

    private final PixelUi ui;
    private int chosen, first, total, fit = 1, x, y, w, row = 1, grabbed;
    private boolean follow = true, dragging;

    PixelList(PixelUi ui) { this.ui = ui; }

    /** Once a frame, before the rows are drawn. */
    void lay(int total, int x, int y, int w, int h, int row) {
        this.total = total;
        this.x = x;
        this.y = y;
        this.w = w;
        this.row = row;
        fit = Math.max(1, h / row);
        chosen = Math.max(0, Math.min(total - 1, chosen));
        if (follow) first = Math.max(chosen - fit + 1, Math.min(chosen, first));
        first = Math.max(0, Math.min(total - fit, first));
    }

    int chosen()  { return chosen; }
    int first()   { return first; }
    int end()     { return Math.min(total, first + fit); }
    int top(int i) { return y + (i - first) * row; }
    /** How wide a row is, with room for the bar if there is one. */
    int rowW()    { return scrolls() ? w - BAR_W - 2 : w; }
    private boolean scrolls() { return total > fit; }

    void box(int i, PixelUi.Theme t) {
        boolean lit = !dragging && i == at(ui.mx, ui.my);
        ui.box(x, top(i), rowW(), row - 2, i == chosen ? t.buttonHi() : lit ? t.panelLo() : t.button(), i == chosen ? t.gold() : lit ? t.edge() : t.edgeLo());
    }

    void bar(PixelUi.Theme t) {
        if (!scrolls()) return;
        Rect b = thumb();
        ui.rect(b.x, y, BAR_W, fit * row - 2, t.ink());
        Color c = dragging || ui.hover(b.x, y, BAR_W, fit * row) ? t.gold() : t.edge();
        ui.rect(b.x + 1, b.y, BAR_W - 2, b.height, c);
    }

    private Rect thumb() {
        int room = fit * row - 4, h = Math.max(10, room * fit / Math.max(1, total)), most = Math.max(1, total - fit);
        return new Rect(x + w - BAR_W, y + 1 + (room - h) * first / most, BAR_W, h);
    }

    /** The row there, BAR or NONE. */
    int at(int mx, int my) {
        if (my < y || my >= y + fit * row || mx < x || mx >= x + w) return NONE;
        if (scrolls() && mx >= x + w - BAR_W - 1) return BAR;
        int i = first + (my - y) / row;
        return mx < x + rowW() && i < total ? i : NONE;
    }

    /** @return whether another one is chosen now */
    boolean choose(int i) {
        int was = chosen;
        chosen = Math.max(0, Math.min(total - 1, i));
        follow = true;
        return chosen != was;
    }

    boolean move(int by) { return choose(chosen + by); }

    void wheel(int by) {
        follow = false;
        first = Math.max(0, Math.min(total - fit, first + by));
    }

    void grab(int my) {
        Rect b = thumb();
        dragging = true;
        follow = false;
        grabbed = my >= b.y && my < b.y + b.height ? my - b.y : b.height / 2;
        drag(my);
    }

    void drag(int my) {
        if (!dragging) return;
        int room = fit * row - 4 - thumb().height;
        first = Math.max(0, Math.min(total - fit, Math.round((my - grabbed - y - 1) * (total - fit) / (float) Math.max(1, room))));
    }

    void letGo() { dragging = false; }
    boolean isDragged() { return dragging; }
    /** It is opened again. */
    void opened() { dragging = false; follow = true; }
}
