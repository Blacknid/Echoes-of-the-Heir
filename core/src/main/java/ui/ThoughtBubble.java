package ui;

import gfx.Color;
import gfx.GdxRenderer;
import java.util.ArrayDeque;

import main.GamePanel;

/**
 * Non-blocking inner monologue / thought system.
 *
 * Unlike NPC dialogue, thoughts:
 *   - Do NOT pause the game
 *   - Do NOT require Enter to dismiss
 *   - Type out letter-by-letter, linger, then fade away
 *   - Appear near the bottom-center of the screen; a voice (somebody else's words) in trembling blue letters further up
 * - Queue up if multiple are triggered, one plays after the other
 *
 * USAGE FROM CODE:
 *   gp.thoughts.show("I can't remember anything...");
 *   gp.thoughts.show("This place... it's drawn.", 100);  // custom linger time
 *
 * USAGE FROM TILED (MapObjectLoader):
 *   Create an object with type = "ThoughtTrigger"
 *   Properties:
 *     message  (String)  "I can't remember anything..."
 *     oneShot  (bool)    true
 * delay (int) 0, frames to wait before starting (optional)
 * linger (int) 120, frames to hold after typing finishes (optional)
 */
public class ThoughtBubble {

    private final GamePanel gp;

    private final ArrayDeque<Thought> queue = new ArrayDeque<>();

    private Thought active;
    private int   charIndex;        // how many chars are visible
    private int   typeCounter;      // frame counter for typewriter tick
    private int   lingerCounter;    // frames remaining after fully typed
    private int   delayCounter;     // frames to wait before starting
    private float fadeAlpha = 1f;   // for fade-out


    private static final int   TYPE_SPEED      = 3;    // frames per character
    private static final int   DEFAULT_LINGER  = 120;  // ~2 seconds at 60 UPS
    private static final int   FADE_DURATION   = 40;   // frames to fade out
    private static final Color TEXT = new Color(230, 222, 204), VOICE = new Color(150, 205, 255), VOICE_SHADE = new Color(44, 60, 110);
    private static final Color GOLD = new Color(255, 214, 122), GOLD_SHADE = new Color(92, 56, 24);

    private final PixelUi px = new PixelUi(PixelUi.WOOD);

    // ── Inner class ─────────────────────────────────────────────────────
    private static class Thought {
        final String text;
        final int linger;
        final int delay;
        final boolean voice;
        boolean golden;

        Thought(String text, int linger, int delay, boolean voice) {
            this.voice  = voice;
            this.text   = text;
            this.linger = linger;
            this.delay  = delay;
        }
    }

    public ThoughtBubble(GamePanel gp) {
        this.gp = gp;
    }


    /** Queue an inner thought with default linger and no delay. */
    public void show(String text) {
        show(text, DEFAULT_LINGER, 0);
    }

    /** Queue an inner thought with custom linger (frames) and no delay. */
    public void show(String text, int linger) {
        show(text, linger, 0);
    }

    /** Queue an inner thought with custom linger and delay (frames before it starts). */
    public void show(String text, int linger, int delay) { show(text, linger, delay, false); }

    /** @param voice not a thought of the Heir: somebody speaks to them from somewhere */
    public void show(String text, int linger, int delay, boolean voice) {
        if (text == null || text.isEmpty()) return;
        queue.add(new Thought(text, Math.max(30, linger), Math.max(0, delay), voice));
    }

    /** Words of a monster in a fight, golden. What it still wanted to say is forgotten: the newest counts. */
    public void shout(String text, int linger) {
        if (text == null || text.isEmpty()) return;
        queue.removeIf(t -> t.golden);
        if (active != null && active.golden) active = null;
        Thought t = new Thought(text, Math.max(30, linger), 0, true);
        t.golden = true;
        queue.add(t);
    }

    /** True if a thought is currently visible or queued. */
    public boolean isActive() {
        return active != null || !queue.isEmpty();
    }

    /** Clear everything, useful when changing maps or skipping cutscenes. */
    public void clear() {
        queue.clear();
        active = null;
    }

    public void update() {
        if (active == null) {
            if (queue.isEmpty()) return;
            active        = queue.poll();
            charIndex     = 0;
            typeCounter   = 0;
            lingerCounter = active.linger;
            delayCounter  = active.delay;
            fadeAlpha     = 1f;
            return; // start next frame
        }

        if (delayCounter > 0) {
            delayCounter--;
            return;
        }

        if (charIndex < active.text.length()) {
            typeCounter++;
            if (typeCounter >= TYPE_SPEED) {
                typeCounter = 0;
                charIndex++;
                // Skip ahead through spaces so pacing feels natural
                while (charIndex < active.text.length() && active.text.charAt(charIndex) == ' ') {
                    charIndex++;
                }
                // Pause slightly on '.' ',' '!' '?' ', ' for natural rhythm
                if (charIndex > 0 && charIndex < active.text.length()) {
                    char prev = active.text.charAt(charIndex - 1);
                    if (prev == '.' || prev == '!' || prev == '?') {
                        typeCounter -= 4; // extra pause (will take 4 more frames)
                    } else if (prev == ',' || prev == '\u2014') {
                        typeCounter -= 2;
                    }
                }
            }
            return;
        }

        if (lingerCounter > 0) {
            lingerCounter--;
            if (lingerCounter < FADE_DURATION) {
                fadeAlpha = (float) lingerCounter / FADE_DURATION;
            }
            return;
        }

        active = null;
    }

    public void draw(GdxRenderer g2) {
        if (active == null || delayCounter > 0) return;
        if (fadeAlpha <= 0f) return;

        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        java.util.List<String> lines = px.wrap(active.text, Math.min(260, px.w - 40));
        int wide = 0, y = active.voice ? px.h / 4 : px.h * 4 / 5 - lines.size() * 11, left = charIndex;
        for (String line : lines) wide = Math.max(wide, px.textWidth(line));
        float alpha = (float) Math.ceil(Math.max(0f, Math.min(1f, fadeAlpha)) * 5) / 5f; // in a few steps, as everything here
        if (!active.voice) {
            for (int i = 0; i < 4; i++) { // a band that gets thinner towards both ends
                g2.setAlpha(alpha * 0.16f);
                px.rect((px.w - wide) / 2 - 24 + i * 6, y - 5, wide + 48 - i * 12, lines.size() * 11 + 7, Color.BLACK);
            }
        }
        g2.setAlpha(alpha);
        for (String line : lines) {
            String visible = line.substring(0, Math.max(0, Math.min(left, line.length())));
            left -= line.length() + 1;
            int x = (px.w - px.textWidth(line)) / 2;
            if (active.voice) { // the letters do not hold still
                for (int i = 0; i < visible.length(); i++) {
                    if (visible.charAt(i) == ' ') continue;
                    int at = x + px.textWidth(visible.substring(0, i) + visible.charAt(i)) - px.textWidth(visible.substring(i, i + 1));
                    int up = (int) Math.round(Math.sin(System.nanoTime() / 2.4e8 + i * 0.7));
                    px.text(visible.substring(i, i + 1), at + 1, y + up + 1, active.golden ? GOLD_SHADE : VOICE_SHADE);
                    px.text(visible.substring(i, i + 1), at, y + up, active.golden ? GOLD : VOICE);
                }
            } else {
                px.text(visible, x + 1, y + 1, Color.BLACK);
                px.text(visible, x, y, TEXT);
            }
            y += 11;
        }
        g2.setAlpha(1f);
    }
}
