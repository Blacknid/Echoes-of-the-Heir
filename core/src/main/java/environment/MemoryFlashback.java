package environment;

import java.util.ArrayDeque;
import java.util.List;

import data.MemoryJournal.MemoryFragment;
import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;
import main.Headless;
import main.input.InputBindings;
import ui.MemoryPainting;
import ui.PixelUi;
import audio.SFX;

/**
 * Finding a memory: a shard of light rises from the player, the world goes grey, and a canvas paints
 * itself. The world waits until the player has read it; then the picture flies into the journal while
 * the game goes on.
 */
public class MemoryFlashback {

    private enum Phase { NONE, RISE, PAINT, READ, STORED }

    private static final int RISE = 60, PAINT = 150, LETTERS_PER_TICK = 1;
    private static final int FLY = 34, STAY = 130, LEAVE = 24;
    private static final int KEY_REST = 12; // one press does not count for two things

    private static final int BIG = 2, LINE = 11;
    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final Color LIGHT = new Color(255, 244, 200), GLOW = new Color(200, 150, 255), DARK = new Color(16, 10, 20);

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);
    private final ArrayDeque<MemoryFragment> waiting = new ArrayDeque<>();

    private Phase phase = Phase.NONE;
    private int tick, sinceKey;
    private MemoryFragment fragment;
    private MemoryPainting painting;

    private List<String> lines = List.of();
    private String all = "";
    private int wrappedAt = -1;

    public MemoryFlashback(GamePanel gp) { this.gp = gp; }

    /** Show a memory, after the one that is open now. */
    public void trigger(MemoryFragment found) {
        if (found == null || Headless.isEnabled()) return; // nobody there to look at it
        if (isActive()) { waiting.add(found); return; }
        fragment = found;
        painting = null;
        wrappedAt = -1;
        StringBuilder text = new StringBuilder();
        for (String line : found.text != null ? found.text : new String[] { "..." }) {
            if (line != null) text.append(text.length() == 0 ? "" : "\n").append(line);
        }
        all = text.toString();
        go(Phase.RISE);
        gp.actions.clearAllPending(); // the step that led here is not an answer
        gp.playSE(SFX.MEMORY);
    }

    /** While this is true the world stands still and every key belongs to the memory. */
    public boolean isActive() { return phase != Phase.NONE && phase != Phase.STORED; }

    /** Throw everything away, for another game. */
    public void finish() {
        waiting.clear();
        fragment = null;
        go(Phase.NONE);
    }

    /** How grey the world is now, 0 to 1. */
    public float grey() {
        return switch (phase) {
            case RISE -> Math.min(1f, tick / (float) RISE);
            case PAINT, READ -> 1f;
            case STORED -> Math.max(0f, 1f - tick / (float) FLY);
            default -> 0f;
        } * 0.85f;
    }

    private void go(Phase next) {
        phase = next;
        tick = 0;
    }

    /** Once per game tick. */
    public void update() {
        if (phase == Phase.NONE) return;
        tick++;
        sinceKey++;
        if (phase == Phase.RISE && tick >= RISE) go(Phase.PAINT);
        else if (phase == Phase.PAINT && tick >= PAINT) go(Phase.READ);
        else if (phase == Phase.STORED && tick >= FLY + STAY + LEAVE) go(Phase.NONE);
    }

    /** A key or a click: first show everything, then close. */
    public void key() {
        if (sinceKey < KEY_REST || phase == Phase.RISE) return;
        sinceKey = 0;
        if (phase == Phase.PAINT || phase == Phase.READ && tick * LETTERS_PER_TICK < all.length()) {
            phase = Phase.READ;
            tick = all.length() + 1;
        } else if (phase == Phase.READ) {
            go(Phase.STORED);
            gp.playSE(SFX.EQUIP);
            MemoryFragment next = waiting.poll();
            if (next != null) trigger(next);
        }
    }

    // ── Drawing ──────────────────────────────────────────────────────────────

    public void draw(GdxRenderer g2) {
        if (phase == Phase.NONE || phase == Phase.STORED && gp.gameState != GamePanel.playState) return;
        if (painting == null) painting = MemoryPainting.of(fragment.id);
        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);

        float dim = phase == Phase.RISE ? tick / (float) RISE : phase == Phase.STORED ? 1f - tick / 20f : 1f;
        if (dim > 0f) {
            g2.setAlpha(step(dim) * 0.72f);
            g2.setColor(DARK);
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
            g2.setAlpha(1f);
        }
        wrap();
        int tall = MemoryPainting.H * BIG, wide = MemoryPainting.W * BIG;
        int x = (px.w - wide) / 2, y = Math.max(12, (px.h - (tall + 32 + lines.size() * LINE + 22)) / 2 + 4);
        if (phase == Phase.STORED) { stored(g2, x, y); return; }
        if (phase == Phase.RISE) { rise(g2, x + wide / 2, y + tall / 2); return; }

        boolean painting_ = phase == Phase.PAINT;
        int drop = painting_ ? Math.round((1f - settle(tick / 26f)) * -(y + tall + 20)) : 0;
        float done = painting_ ? Math.max(0f, (tick - 26) / (float) (PAINT - 34)) : 1f;
        painting.draw(g2, px, x, y + drop, BIG, done);
        if (painting_ && tick < 30) shard(g2, px.w / 2, y + tall / 2, Math.max(0, 5 - tick / 5));
        if (painting_) return;

        int at = y + tall + MemoryPainting.RIM + 6;
        px.textCentered(fragment.name == null ? "" : fragment.name, 0, at, px.w, T.gold());
        int nameW = px.textWidth(fragment.name == null ? "" : fragment.name);
        for (int side = -1; side <= 1; side += 2) {
            px.rect(px.w / 2 + side * (nameW / 2 + 22) - 14, at + 4, 28, 1, T.edgeLo());
            px.rect(px.w / 2 + side * (nameW / 2 + 8) - 1, at + 3, 3, 3, T.edge());
        }
        at += 15;
        int left = tick * LETTERS_PER_TICK;
        for (String line : lines) {
            if (left <= 0) break;
            int from = (px.w - px.textWidth(line)) / 2; // a line starts where it will stand when it is complete
            px.text(line.substring(0, Math.min(left, line.length())), from, at, T.text());
            left -= line.length();
            at += LINE;
        }
        if (left > 0 && tick % 60 < 42) {
            String go = gp.keyHints.touch() ? "Tap to go on" : "[" + gp.keyHints.key(InputBindings.INTERACT) + "] Go on";
            px.textCentered(go, 0, px.h - 13, px.w, T.dim());
        }
    }

    private void wrap() {
        if (wrappedAt == px.w) return;
        lines = px.wrap(all, Math.min(340, px.w - 24));
        wrappedAt = px.w;
    }

    /** The light leaves the player and goes to where the canvas will be. */
    private void rise(GdxRenderer g2, int toX, int toY) {
        int fromX = Math.round(gp.dlgX(gp.player.screenX + gp.tileSize / 2f)) / px.p, fromY = Math.round(gp.dlgY(gp.player.screenY + gp.tileSize / 3f)) / px.p;
        for (int i = 7; i >= 0; i--) {
            float t = Math.max(0f, Math.min(1f, (tick - 8 - i * 2) / (float) (RISE - 10)));
            t = t * t * (3 - 2 * t);
            int x = Math.round(fromX + (toX - fromX) * t + (float) Math.sin(t * 9 + i * 0.3) * 14 * (1 - t)), y = Math.round(fromY + (toY - fromY) * t);
            if (i == 0) shard(g2, x, y, Math.min(5, tick / 4));
            else if (i % 2 == 1) px.rect(x, y, i < 4 ? 2 : 1, i < 4 ? 2 : 1, i < 4 ? LIGHT : GLOW);
        }
    }

    private void shard(GdxRenderer g2, int x, int y, int size) {
        if (size <= 0) return;
        g2.setAlpha(0.35f);
        for (int i = -size - 3; i <= size + 3; i++) px.rect(x - (size + 3 - Math.abs(i)), y + i, (size + 3 - Math.abs(i)) * 2 + 1, 1, GLOW);
        g2.setAlpha(1f);
        for (int i = -size; i <= size; i++) {
            int half = (size - Math.abs(i) + 1) / 2;
            px.rect(x - half, y + i, half * 2 + 1, 1, i < 0 ? LIGHT : GLOW);
        }
        px.rect(x, y - size / 2, 1, size, Color.WHITE);
        if (tick % 16 < 8) {
            px.rect(x - size - 4, y, 3, 1, LIGHT);
            px.rect(x + size + 2, y, 3, 1, LIGHT);
        }
    }

    /** Small again, it goes to the corner and says where it can be found. */
    private void stored(GdxRenderer g2, int x, int y) {
        int w = MemoryPainting.W / 2, h = MemoryPainting.H / 2;
        String where = gp.keyHints.touch() ? "Open the journal to see it" : "[" + gp.keyHints.key(InputBindings.JOURNAL) + "] to see it again";
        int cardW = w + 26 + Math.max(px.textWidth("Added to the journal"), px.textWidth(where)), cardH = h + 18;
        int cardX = px.w - cardW - 6, cardY = px.h - cardH - 6;
        float t = Math.min(1f, tick / (float) FLY), e = t * t * (3 - 2 * t);
        if (t < 1f) {
            float size = BIG + (0.5f - BIG) * e;
            int nw = Math.round(MemoryPainting.W * size), nh = Math.round(MemoryPainting.H * size);
            int nx = Math.round(x + (cardX + 9 - x) * e), ny = Math.round(y + (cardY + 9 - y) * e - (float) Math.sin(t * Math.PI) * 14);
            MemoryPainting.frame(px, nx, ny, nw, nh);
            px.image(MemoryPainting.picture(fragment.id), nx, ny, nw, nh);
            return;
        }
        int out = Math.max(0, tick - FLY - STAY);
        cardX += (cardW + 10) * out * out / (LEAVE * LEAVE);
        px.window(cardX, cardY, cardW, cardH);
        MemoryPainting.frame(px, cardX + 9, cardY + 9, w, h);
        px.image(MemoryPainting.picture(fragment.id), cardX + 9, cardY + 9, w, h);
        px.text("Added to the journal", cardX + w + 19, cardY + 13, T.gold());
        px.text(where, cardX + w + 19, cardY + 26, T.dim());
    }

    /** Down, a little too far, and back. */
    private static float settle(float t) {
        if (t >= 1f) return 1f;
        float u = t - 1;
        return 1 + 1.9f * u * u * u + 0.9f * u * u;
    }

    private static float step(float v) { return Math.round(v * 6) / 6f; }
}
