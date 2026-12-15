package ui;

import java.util.ArrayList;
import java.util.List;

import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/**
 * The speech box at the top of the screen, its answers, and the "Enter Shop" button. The shop
 * greeting uses the same call as normal speech, so nothing jumps when one turns into the other.
 */
final class PixelDialogue {

    private static final PixelUi.Theme T = PixelUi.WOOD;

    private static final int LINE = 12;

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);

    // What was last drawn, so clicks land exactly on it: {x, y, w, h} in screen pixels.
    private final List<int[]> answers = new ArrayList<>();
    private int[] shopButton;

    private String wrapText;
    private int wrapWidth, wrapScale;
    private List<String> lines = List.of();

    PixelDialogue(GamePanel gp) { this.gp = gp; }

    /**
     * @param full       the whole line being spoken; it is wrapped once so words never jump between rows
     * @param letters    how many of its characters have been typed so far
     * @param answerList choices to offer once the line is finished, or null
     * @param shopFade   0 for no shop button, up to 1 for fully visible
     */
    void draw(GdxRenderer g2, String name, Sprite portrait, String full, int letters,
              String[] answerList, int chosen, float shopFade, int tick) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        answers.clear();
        shopButton = null;

        int w = Math.min(344, px.w - 24), x = (px.w - w) / 2;
        boolean named = name != null && !name.isBlank();
        int tagY = (GamePanel.DLG_BAR_MAX_H + px.p - 1) / px.p + 2, y = tagY + 11;
        int textX = x + (portrait != null ? 50 : 10);
        wrap(full, x + w - 10 - textX);

        int h = Math.max(portrait != null ? 50 : 0, 10 + Math.max(2, lines.size()) * LINE + 14);
        px.window(x, y, w, h);
        if (named) {
            int tagW = px.textWidth(name) + 12;
            px.box(x + 8, tagY, tagW, 15, T.button(), T.edge());
            px.text(name, x + 14, tagY + 4, T.gold());
        }
        if (portrait != null) {
            px.box(x + 8, y + 8, 36, 36, T.slot(), T.edge());
            px.image(portrait, x + 10, y + 10, 32, 32);
        }

        boolean done = letters >= full.length();
        int left = done ? Integer.MAX_VALUE : letters;
        for (int i = 0; i < lines.size() && left > 0; i++) {
            String line = lines.get(i);
            px.text(line.length() <= left ? line : line.substring(0, left), textX, y + 10 + i * LINE, T.text());
            left -= line.length() + 1; // the space the line was broken at
        }
        if (!done) return;

        String next = "Enter";
        int nextX = x + w - 20 - px.textWidth(next), nextY = y + h - 14;
        px.text(next, nextX, nextY, T.dim());
        px.arrowDown(x + w - 16, nextY + 2 + (tick / 20) % 2, T.gold());

        if (shopFade > 0f) {
            g2.setAlpha(Math.min(1f, shopFade));
            shopButton = button("Enter Shop", textX - 2, y + h - 19, px.textWidth("Enter Shop") + 16, true);
            g2.setAlpha(1f);
        }
        if (answerList != null && answerList.length > 0) {
            int ah = answerList.length * 17 + 8, ay = y + h + 2;
            px.box(x, ay, w, ah, T.panel(), T.edge());
            for (int i = 0; i < answerList.length; i++)
                answers.add(button(answerList[i] == null ? "" : answerList[i], x + 5, ay + 5 + i * 17, w - 10, i == chosen));
        }
    }

    private int[] button(String label, int x, int y, int w, boolean chosen) {
        px.box(x, y, w, 15, chosen ? T.buttonHi() : T.button(), chosen ? T.gold() : T.edge());
        px.textCentered(px.fit(label, w - 8), x, y + 4, w, chosen ? T.gold() : T.text());
        return new int[] { x * px.p, y * px.p, w * px.p, 15 * px.p };
    }

    private void wrap(String full, int width) {
        if (full.equals(wrapText) && width == wrapWidth && px.p == wrapScale) return;
        wrapText = full;
        wrapWidth = width;
        wrapScale = px.p;
        lines = px.wrap(full, width);
    }

    int answerAt(int sx, int sy) {
        for (int i = 0; i < answers.size(); i++) if (in(answers.get(i), sx, sy)) return i;
        return -1;
    }

    boolean shopButtonAt(int sx, int sy) { return shopButton != null && in(shopButton, sx, sy); }

    private static boolean in(int[] r, int sx, int sy) {
        return sx >= r[0] && sy >= r[1] && sx < r[0] + r[2] && sy < r[1] + r[3];
    }
}
