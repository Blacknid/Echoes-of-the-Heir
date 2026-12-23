package ui;

import java.util.ArrayList;
import java.util.List;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import main.input.InputBindings;

/**
 * Small pictures of keys in the world, next to the thing they are for. Placed in Tiled as {@code KeyHint} events.
 * One is gone once the player has done what it shows, and does not come back. Sizes are in art pixels, see {@link PixelUi}.
 */
public final class KeyHints {

    /** @param over it goes along above the Heir's head instead of staying where it was placed */
    private record Hint(String id, String action, String text, String after, String until, int x, int y, int range, boolean over) { }

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final int CAP_H = 13, GAP = 3;

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private final List<Hint> hints = new ArrayList<>();
    private Hint shown;
    private double since;

    public KeyHints(GamePanel gp) { this.gp = gp; }

    public void clear() { hints.clear(); shown = null; }

    /** @param x,y world position of its point; @param range tiles from which it can be seen */
    public void add(String id, String action, String text, String after, String until, int x, int y, int range, boolean over) {
        hints.add(new Hint(id, action, text, after, until, x, y, range, over));
    }

    /** The player has just done this. Only what is being shown counts as learned. */
    public void did(String action) {
        if (shown == null || !shown.action.equals(action) || now() - since < 0.4) return;
        gp.eHandler.mark(shown.id);
        shown = null;
    }

    private static double now() { return System.nanoTime() / 1e9; }

    private boolean fits(Hint h) {
        if (!h.until.isBlank() && gp.eHandler.isMarked(h.until)) return false;
        if (gp.eHandler.isMarked(h.id) || !gp.eHandler.isMarked(h.after)) return false;
        if (h.action.equals("dash") && !gp.player.dashUnlocked) return false;
        if (h.action.equals("shoot") && !gp.player.bow.isOwned()) return false;
        if (needsWeapon(h.action) && gp.player.currentWeapon == null) return false;
        return Math.hypot(h.x - gp.player.getCenterX(), h.y - gp.player.getCenterY()) < h.range * gp.tileSize;
    }

    private static boolean needsWeapon(String action) { return List.of("attack", "charge", "cut", "lever").contains(action); }

    /** Over the lit world, so that it can be read in the dark. */
    void drawOver(GdxRenderer g2) {
        Hint next = null;
        for (Hint h : hints) if (fits(h)) { next = h; break; }
        if (next != shown) since = now();
        shown = next;
        if (shown == null || shown.over && gp.player.levelUpBannerTimer > 0) return;
        int wx = shown.over ? gp.player.getCenterX() : shown.x, wy = shown.over ? gp.player.worldY - gp.tileSize / 4 : shown.y;
        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        px.origin(Math.round(gp.dlgX(wx - gp.getCamWorldX() + gp.player.screenX)), Math.round(gp.dlgY(wy - gp.getCamWorldY() + gp.player.screenY)));
        double age = now() - since;
        int up = (int) (Math.max(0, 1 - age * 5) * 6) - (age > 0.4 && now() % 1.4 < 0.2 ? 1 : 0);
        bubble(shown, up);
        px.origin(0, 0);
    }

    private void bubble(Hint h, int shift) {
        List<String> caps = touch() ? List.of() : caps(h.action);
        int keys = 0;
        for (String cap : caps) keys += width(cap) + GAP;
        int w = keys + px.textWidth(h.text) + 12, tall = caps.size() == 4 && h.action.equals("move") ? CAP_H * 2 + 10 : CAP_H + 8;
        int x = -w / 2, y = -tall - 6 + shift;
        if (tall > CAP_H + 8) { // the four of them as they lie on the keyboard
            w = 3 * 15 + px.textWidth(h.text) + 16;
            x = -w / 2;
        }
        px.box(x, y, w, tall, T.panel(), T.edge());
        for (int i = 0; i < 4; i++) {
            px.rect(-4 + i, y + tall - 1 + i, 9 - 2 * i, 1, T.ink());
            if (i < 3) px.rect(-3 + i, y + tall - 1 + i, 7 - 2 * i, 1, T.edgeLo());
        }
        int at = x + 5;
        boolean pressed = now() % 1.0 < 0.3, hold = h.action.equals("charge") && now() % 1.6 < 1.1;
        if (tall > CAP_H + 8) {
            int beat = (int) (now() * 3) % 4; // up, left, down, right
            cap(caps.get(0), at + 15, y + 4, beat == 0);
            cap(caps.get(1), at, y + 5 + CAP_H, beat == 1);
            cap(caps.get(2), at + 15, y + 5 + CAP_H, beat == 2);
            cap(caps.get(3), at + 30, y + 5 + CAP_H, beat == 3);
            px.text(h.text, at + 50, y + tall / 2 - 4, T.text());
            return;
        }
        for (String cap : caps) {
            cap(cap, at, y + 4, h.action.equals("charge") ? hold : pressed);
            at += width(cap) + GAP;
        }
        px.text(h.text, at + 1, y + 7, T.text());
    }

    private int width(String cap) { return width(px, cap); }

    public static int width(PixelUi px, String cap) { return cap.equals("+") || cap.equals("/") ? 6 : cap.equals("mouse") ? 10 : Math.max(13, px.textWidth(cap) + 7); }

    private static final Color KEY = new Color(226, 214, 190), KEY_SIDE = new Color(150, 130, 108), KEY_TEXT = new Color(48, 32, 34), LIT = new Color(255, 200, 90);

    private void cap(String cap, int x, int y, boolean down) { cap(px, cap, x, y, down); }

    public static void cap(PixelUi px, String cap, int x, int y, boolean down) {
        if (cap.equals("+") || cap.equals("/")) { px.text(cap, x, y + 3, T.dim()); return; }
        if (cap.equals("mouse")) {
            px.rect(x + 1, y, 8, 12, T.ink());
            px.rect(x, y + 1, 10, 10, T.ink());
            px.rect(x + 1, y + 1, 8, 10, KEY);
            px.rect(x + 1, y + 1, 4, 4, down ? LIT : KEY_SIDE);
            px.rect(x + 5, y + 1, 1, 4, T.ink());
            px.rect(x + 1, y + 5, 8, 1, T.ink());
            return;
        }
        int w = width(px, cap), sink = down ? 2 : 0;
        px.rect(x, y + sink, w, CAP_H - sink, T.ink());
        px.rect(x + 1, y + 1 + sink, w - 2, CAP_H - 2 - sink, KEY_SIDE);
        px.rect(x + 1, y + 1 + sink, w - 2, CAP_H - 4, down ? LIT : KEY);
        px.textCentered(cap, x + 1, y + 2 + sink, w - 1, KEY_TEXT);
    }

    public boolean touch() { return Gdx.app.getType() == Application.ApplicationType.Android && !gp.keyH.onController; }

    private List<String> caps(String action) {
        List<String> hit = new ArrayList<>(List.of(key(InputBindings.ATTACK)));
        if (!gp.keyH.onController) hit.addAll(List.of("/", "mouse"));
        return switch (action) {
            case "move" -> gp.keyH.onController ? List.of("Stick")
                    : List.of(key(InputBindings.MOVE_UP), key(InputBindings.MOVE_LEFT), key(InputBindings.MOVE_DOWN), key(InputBindings.MOVE_RIGHT));
            case "talk" -> List.of(key(InputBindings.INTERACT));
            case "attack", "lever", "charge" -> hit;
            case "dash" -> List.of(key(InputBindings.DASH));
            case "cut" -> List.of(key(InputBindings.DASH), "+", key(InputBindings.ATTACK));
            case "shoot" -> List.of(key(InputBindings.SHOOT));
            case "journal" -> List.of(key(InputBindings.JOURNAL));
            default -> List.of();
        };
    }

    /** What is written on the first key, or button, for something. */
    public String key(String action) {
        String from = gp.keyH.onController ? "controller:" : "key:";
        for (String token : InputBindings.tokensFor(action)) {
            if (!token.startsWith(from)) continue;
            String name = token.substring(from.length()).replace("button", "").replace("_LEFT", "").replace("_RIGHT", "").replace('_', ' ');
            return name.length() < 2 ? name : name.charAt(0) + name.substring(1).toLowerCase();
        }
        return "?";
    }
}
