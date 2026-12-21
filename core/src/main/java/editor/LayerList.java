package editor;

import java.util.List;

import gfx.Color;
import main.GamePanel;
import ui.PixelUi;

/** The map's tile layers in the editor's menu. Hiding and locking is only for the work: it is never saved and ends with the editor. */
final class LayerList {

    private static final int ROW = 12;

    private final GamePanel gp;
    private final MapEditor editor;
    private boolean[] hidden = {}, locked = {};
    private int only = -1, scroll;

    LayerList(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    /** Everything back as it was; also for a new map. */
    void reset() {
        hidden = new boolean[gp.tileM.mapLayers.size()];
        locked = new boolean[hidden.length];
        only = -1;
        scroll = 0;
        gp.tileM.setEditorOpacity(null);
    }

    /** The map has got more layers. */
    void grow() {
        hidden = java.util.Arrays.copyOf(hidden, gp.tileM.mapLayers.size());
        locked = java.util.Arrays.copyOf(locked, hidden.length);
        show();
    }

    boolean isHidden(int l) { return l < hidden.length && (only >= 0 ? only != l : hidden[l]); }
    boolean isLocked(int l) { return l < locked.length && locked[l]; }
    /** Whether anything may change on this layer: not on one you do not see. */
    boolean isUsable(int l) { return !isHidden(l) && !isLocked(l); }

    /** Why not, in words. */
    String whyNot(int l) { return "\"" + gp.tileM.layerNames.get(l) + "\" is " + (isHidden(l) ? "hidden" : "locked") + " (key Y)"; }

    /** Make the map look the way it is chosen here. */
    void show() {
        float[] opacity = new float[hidden.length];
        boolean all = true;
        for (int l = 0; l < opacity.length; l++) {
            opacity[l] = isHidden(l) ? 0f : 1f;
            all &= !isHidden(l);
        }
        gp.tileM.setEditorOpacity(all ? null : opacity);
    }

    void hide(int l) {
        if (only >= 0) { // from "only this one" to a choice of one's own
            for (int i = 0; i < hidden.length; i++) hidden[i] = i != only;
            only = -1;
        }
        hidden[l] = !hidden[l];
        show();
    }

    void lock(int l) { locked[l] = !locked[l]; }

    void only(int l) {
        only = only == l ? -1 : l;
        show();
    }

    void showAll() {
        java.util.Arrays.fill(hidden, false);
        only = -1;
        show();
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    void draw(EditorPanel panel, int x, int y, int w, int bottom) {
        PixelUi ui = panel.ui;
        List<String> names = gp.tileM.layerNames;
        int n = Math.min(names.size(), hidden.length);
        ui.textButton("Show all", x, y, 62, 14, PixelUi.EDGE, this::showAll);
        ui.textButton("See through", x + 65, y, w - 65, 14, editor.seeThrough ? PixelUi.GOLD : PixelUi.EDGE, () -> editor.seeThrough = !editor.seeThrough);
        if (ui.hover(x + 65, y, w - 65, 14)) panel.tip("See through  T", "Roofs, tree tops and trees near the mouse get thin, so that you can work behind them.", y);
        y += 18;
        int visible = (bottom - y) / ROW;
        scroll = EditorPanel.clamp(scroll, 0, Math.max(0, n - visible));
        ui.rect(x, y, w, visible * ROW, PixelUi.PANEL_LO);
        ui.hot(x, y, w, visible * ROW, null, dir -> scroll += dir * 2);
        for (int i = scroll; i < Math.min(n, scroll + visible); i++) {
            int l = n - 1 - i, ry = y + (i - scroll) * ROW; // the top one first, as in Tiled
            boolean paints = l == editor.shownLayer(), over = ui.hover(x + 40, ry, w - 40, ROW);
            if (paints || over) ui.rect(x, ry, w, ROW, paints ? PixelUi.BUTTON : PixelUi.BUTTON_HI);
            eye(ui, x + 2, ry + 3, !isHidden(l));
            padlock(ui, x + 17, ry + 2, isLocked(l));
            Color c = only == l ? PixelUi.GOLD : PixelUi.DIM;
            ui.rect(x + 29, ry + 3, 7, 7, c);
            ui.rect(x + 30, ry + 4, 5, 5, PixelUi.PANEL_LO);
            ui.rect(x + 32, ry + 6, 1, 1, c);
            ui.text(ui.fit(names.get(l), w - 44), x + 41, ry + 3, isHidden(l) ? PixelUi.EDGE : paints ? PixelUi.GOLD : PixelUi.TEXT);
            ui.hot(x, ry, 13, ROW, () -> hide(l), null);
            ui.hot(x + 13, ry, 13, ROW, () -> lock(l), null);
            ui.hot(x + 26, ry, 14, ROW, () -> only(l), null);
            ui.hot(x + 40, ry, w - 40, ROW, () -> editor.workOn(l), null);
            if (ui.hover(x, ry, 13, ROW)) panel.tip(isHidden(l) ? "Show" : "Hide", null, ry);
            else if (ui.hover(x + 13, ry, 13, ROW)) panel.tip(isLocked(l) ? "Unlock" : "Lock against changes", null, ry);
            else if (ui.hover(x + 26, ry, 14, ROW)) panel.tip(only == l ? "Show the others again" : "Only this one", null, ry);
            else if (over) panel.tip(names.get(l), paints ? "Work goes here. Click for automatic." : "Click to work on this layer.", ry);
        }
        if (n > visible) panel.scrollbar(x + w + 1, y, visible * ROW, scroll, visible, n);
    }

    private static void eye(PixelUi ui, int x, int y, boolean open) {
        Color c = open ? PixelUi.TEXT : PixelUi.EDGE;
        if (!open) {
            ui.rect(x, y + 3, 9, 1, c);
            for (int i = 1; i < 9; i += 3) ui.rect(x + i, y + 5, 1, 1, c);
            return;
        }
        ui.rect(x + 2, y, 5, 1, c);
        ui.rect(x + 2, y + 6, 5, 1, c);
        ui.rect(x + 1, y + 1, 1, 1, c);
        ui.rect(x + 7, y + 1, 1, 1, c);
        ui.rect(x + 1, y + 5, 1, 1, c);
        ui.rect(x + 7, y + 5, 1, 1, c);
        ui.rect(x, y + 2, 1, 3, c);
        ui.rect(x + 8, y + 2, 1, 3, c);
        ui.rect(x + 3, y + 2, 3, 3, PixelUi.GOLD);
    }

    private static void padlock(PixelUi ui, int x, int y, boolean shut) {
        Color c = shut ? PixelUi.RED : PixelUi.EDGE;
        ui.rect(x + 1, y, 4, 1, c);
        ui.rect(x + 1, y, 1, 4, c);
        if (shut) ui.rect(x + 4, y, 1, 4, c);
        ui.rect(x, y + 4, 6, 5, c);
        ui.rect(x + 2, y + 6, 2, 1, PixelUi.PANEL_LO);
    }
}
