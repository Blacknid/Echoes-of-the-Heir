package ui;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import entity.Entity;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import main.QuestManager;

/**
 * What floats over people while you walk around: who you would talk to, who has something for you, and
 * the few words they say by themselves when you pass. Sizes are in art pixels, see {@link PixelUi}.
 */
final class NpcHints {

    private static final PixelUi.Theme T = PixelUi.WOOD;
    private static final Color WAITING = new Color(176, 168, 160);

    private static final String[] EXCLAMATION = { ".##.", "####", "####", "####", "####", ".##.", ".##.", "....", ".##.", "####", ".##." };
    private static final String[] QUESTION = { ".#####.", "#######", "##...##", "....###", "...###.", "..###..", "..##...", ".......", "..##...", "..##..." };

    /** Seconds: how long a greeting stays, and how long somebody is quiet after one. */
    private static final double SAYS_FOR = 3.2, QUIET_FOR = 45, LETTERS = 32;

    /** The words of "reactions" in npcs.json. */
    private static final String SWING = "swing", HURT = "hurt", NIGHT = "night", RAIN = "rain", TREE = "withered_tree", PHANTOM = "phantom";
    private static final double SWING_QUIET = 10, NEWS_QUIET = 7;

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);

    private Entity speaker;
    private String words = "";
    private double said;
    private final Map<Entity, Double> quietUntil = new WeakHashMap<>();
    private final Map<Entity, String> lastSaid = new WeakHashMap<>();  // about what
    private final java.util.Set<String> toldNews = new java.util.HashSet<>(); // "who:what", each once a game
    private double swingQuietUntil;
    private final Map<Entity, QuestManager.Mark> marks = new WeakHashMap<>();
    private double marksFrom = -1;

    NpcHints(GamePanel gp) { this.gp = gp; }

    void draw(GdxRenderer g2) {
        double now = System.nanoTime() / 1e9;
        boolean look = now - marksFrom > 0.3;       // looking through all quests for everybody, a few times a second
        if (look) {
            marksFrom = now;
            marks.clear();
        }
        Entity target = gp.player.talkTarget();
        listen(now, target);
        px.begin(g2, gp.screenWidth, gp.screenHeight, gp.mouseH.gameX, gp.mouseH.gameY);
        for (Entity n : gp.npc) {
            if (n == null || gp.games.range.speaks(n)) continue;
            if (look && gp.questManager != null && n.objectId != null) {
                QuestManager.Mark mark = gp.questManager.markFor(n.objectId);
                if (mark != null) marks.put(n, mark);
            }
            QuestManager.Mark mark = marks.get(n);
            boolean speaks = n == speaker;
            if (n != target && !speaks && mark == null || !gp.isEntityInViewport(n, gp.tileSize)) continue;

            int x = n.worldX + gp.tileSize / 2 - gp.getCamWorldX() + gp.player.screenX;
            int y = headTop(n) - gp.getCamWorldY() + gp.player.screenY;
            px.origin(Math.round(gp.dlgX(x)), Math.round(gp.dlgY(y)));
            int up = -3;
            if (n == target) up = tag(n, up, (int) (now * 2) % 2);
            if (speaks) up = speech(up, now);
            if (mark != null) mark(mark, up, now);
        }
        if (target == null) thing((int) (now * 2) % 2);
        px.origin(0, 0);
    }

    /** The same over a thing one can use: a board, a chest, a door. */
    private void thing(int bob) {
        Entity e = gp.nearbyInteractable;
        if (e == null || gp.gameState != GamePanel.playState) return;
        String name = e.name, verb = e.verb;
        Rect at = e.artBounds();
        if (e instanceof object.OBJ_Door door) {                        // its picture is a part of the house
            name = null;
            verb = door.promptText == null || door.promptText.equals("Enter") ? "Go in" : door.promptText;
            at = new Rect(e.worldX + e.solidArea.x, e.worldY + e.solidArea.y, Math.max(gp.tileSize, e.solidArea.width), e.solidArea.height);
        }
        if (e instanceof object.OBJ_Chest && e.opened) return;
        if (verb == null) return;
        int x = at.x + at.width / 2 - gp.getCamWorldX() + gp.player.screenX, y = at.y - gp.getCamWorldY() + gp.player.screenY;
        px.origin(Math.round(gp.dlgX(x)), Math.max(30 * px.p, Math.round(gp.dlgY(y))));
        tag(name, verb, -1, bob);
    }

    /** Who it is and how to talk to them. Returns how high it reaches. */
    private int tag(Entity n, int bottom, int bob) {
        return tag(n.name == null || n.name.isBlank() ? null : n.name, n instanceof NPC_Generic g && g.trades() ? "Trade" : "Talk", bottom, bob);
    }

    private int tag(String name, String verb, int bottom, int bob) {
        String how = gp.keyHints.touch() ? verb : gp.keyHints.key(main.input.InputBindings.INTERACT) + ": " + verb;
        int w = Math.max(name == null ? 0 : px.textWidth(name), px.textWidth(how)) + 12, h = name == null ? 15 : 25;
        int x = -w / 2, y = bottom - 4 - h - bob;
        px.box(x, y, w, h, T.panel(), T.edge());
        if (name != null) px.textCentered(name, x, y + 4, w, T.gold());
        px.textCentered(how, x, y + h - 11, w, T.text());
        tail(y + h - 2, T.edgeLo());
        return y - 1;
    }

    private int speech(int bottom, double now) {
        List<String> lines = px.wrap(words, 150);
        int w = 12, h = lines.size() * 11 + 8;
        for (String line : lines) w = Math.max(w, px.textWidth(line) + 12);
        int x = -w / 2, y = bottom - 4 - h, letters = (int) ((now - said) * LETTERS);
        px.box(x, y, w, h, T.button(), T.dim());
        for (int i = 0; i < lines.size() && letters > 0; i++) {
            String line = lines.get(i);
            px.text(letters >= line.length() ? line : line.substring(0, letters), x + 6, y + 5 + i * 11, T.text());
            letters -= line.length() + 1;
        }
        tail(y + h - 2, T.dim());
        return y - 1;
    }

    /** The little point that ties a box to the one below it. */
    private void tail(int y, Color edge) {
        for (int i = 0; i < 4; i++) {
            px.rect(-4 + i, y + 1 + i, 9 - 2 * i, 1, T.ink());
            if (i < 3) px.rect(-3 + i, y + 1 + i, 7 - 2 * i, 1, edge);
        }
    }

    private void mark(QuestManager.Mark mark, int bottom, double now) {
        String[] shape = mark == QuestManager.Mark.NEW ? EXCLAMATION : QUESTION;
        Color c = mark == QuestManager.Mark.WAITING ? WAITING : T.gold();
        double beat = now % 1.8;                    // a hop now and then, by whole pixels
        int hop = mark == QuestManager.Mark.WAITING || beat > 0.36 ? 0 : beat < 0.09 || beat > 0.27 ? 1 : 3;
        int w = shape[0].length(), x = -w / 2, y = bottom - 2 - shape.length - hop;
        for (int pass = 0; pass < 2; pass++) {
            for (int row = 0; row < shape.length; row++) {
                for (int col = 0; col < w; col++) {
                    if (shape[row].charAt(col) != '#') continue;
                    if (pass == 0) px.rect(x + col - 1, y + row - 1, 3, 3, T.ink());
                    else px.rect(x + col, y + row, 1, 1, row == 0 ? Color.WHITE : c);
                }
            }
        }
    }

    // ── A word in passing ────────────────────────────────────────────────────

    private void listen(double now, Entity target) {
        if (gp.player.attacking && now > swingQuietUntil && startle(now)) return;
        if (speaker != null && (now - said > SAYS_FOR || !near(speaker, 5) || !stillThere(speaker))) speaker = null;
        if (speaker != null) return;
        for (Entity n : gp.npc) {
            if (!(n instanceof NPC_Generic g) || g.greetings == null || g.greetings.length == 0 || n == target || !near(n, 3)) continue;
            String about = subject(g);
            // Something new may be said soon after a greeting, the same things only now and then.
            double quiet = quietUntil.getOrDefault(n, 0.0);
            if (isNews(about) && !about.equals(lastSaid.get(n))) quiet -= QUIET_FOR - NEWS_QUIET;
            if (quiet > now) continue;
            if (about.equals(TREE) || about.equals(PHANTOM)) toldNews.add(g.name + ":" + about);
            say(g, about, about.isEmpty() ? g.greetings : g.reactions.get(about), now);
            return;
        }
    }

    private void say(NPC_Generic g, String about, String[] lines, double now) {
        quietUntil.put(g, now + QUIET_FOR);
        lastSaid.put(g, about);
        speaker = g;
        words = lines[(int) (Math.random() * lines.length)];
        said = now;
    }

    private static boolean isNews(String about) { return about.equals(HURT) || about.equals(TREE) || about.equals(PHANTOM); }

    /** What somebody has on their mind: your wounds, then what you did, then the night and the rain. Empty for a plain greeting. */
    private String subject(NPC_Generic g) {
        if (!gp.boss1Defeated && !gp.boss2Defeated) toldNews.clear(); // another game
        if (g.reactions.isEmpty()) return "";
        if (gp.player.life * 5 <= gp.player.maxLife * 2 && g.reactions.containsKey(HURT)) return HURT;
        if (gp.boss2Defeated && isNewsTo(g, PHANTOM)) return PHANTOM;
        if (gp.boss1Defeated && isNewsTo(g, TREE)) return TREE;
        boolean greets = Math.random() < 0.3;       // not the weather every single time
        if (!greets && gp.eManager.isNight() && g.reactions.containsKey(NIGHT)) return NIGHT;
        if (!greets && gp.eManager.isRainy() && g.reactions.containsKey(RAIN)) return RAIN;
        return "";
    }

    private boolean isNewsTo(NPC_Generic g, String what) { return g.reactions.containsKey(what) && !toldNews.contains(g.name + ":" + what); }

    /** Swinging a sword next to people who have nothing to do with it. */
    private boolean startle(double now) {
        for (Entity m : gp.monster) if (m != null && m.alive && !m.dying && near(m, 8)) return false;
        for (Entity n : gp.npc) {
            if (!(n instanceof NPC_Generic g) || !g.reactions.containsKey(SWING) || !near(n, 2)) continue;
            swingQuietUntil = now + SWING_QUIET;
            g.hop();
            double quiet = quietUntil.getOrDefault(n, 0.0);
            say(g, SWING, g.reactions.get(SWING), now);
            quietUntil.put(n, quiet);                // a fright is no greeting
            return true;
        }
        return false;
    }

    private boolean near(Entity n, int tiles) {
        return Math.hypot(n.getCenterX() - gp.player.getCenterX(), n.getCenterY() - gp.player.getCenterY()) < tiles * gp.tileSize;
    }

    private boolean stillThere(Entity n) {
        for (Entity other : gp.npc) if (other == n) return true;
        return false;
    }

    // ── Faces ────────────────────────────────────────────────────────────────

    private static final int FACE = 32;

    /** The empty rows above the head, as a part of the picture, and the piece of the picture with the head in it. */
    private record Look(float empty, Sprite face) { }

    private final Map<Entity, Look> looks = new WeakHashMap<>();

    /** The world height at which somebody's picture really begins. */
    private int headTop(Entity n) {
        Rect art = n.artBounds();
        return art.y + Math.round(art.height * look(n).empty);
    }

    /** For the dialogue: somebody without a painted portrait shows their own picture, pixel for pixel. */
    Sprite face(Entity n) { return n instanceof NPC_Generic ? look(n).face : null; }

    private Look look(Entity n) {
        Look known = looks.get(n);
        if (known != null) return known;
        Look look = new Look(0f, null);
        Sprite s = n.portraitSprite();
        if (s == null) return look;                 // not loaded yet
        if (s.region() != null) {
            Sprite.beginPixelBatch();
            try { look = study(s); }
            catch (com.badlogic.gdx.utils.GdxRuntimeException e) { /* half-saved picture: do without */ }
            finally { Sprite.endPixelBatch(); }
        }
        looks.put(n, look);
        return look;
    }

    private static Look study(Sprite s) {
        int w = s.nativeWidth(), h = s.nativeHeight(), top = -1, left = w, right = -1;
        for (int y = 0; y < h && (top < 0 || y < top + 10); y++) {
            for (int x = 0; x < w; x++) {
                if ((s.getRGB(x, y) >>> 24) < 128) continue;
                if (top < 0) top = y;
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        if (top < 0) return new Look(0f, null);
        int side = Math.min(FACE, Math.min(w, h));
        int x = Math.max(0, Math.min(w - side, (left + right + 1 - side) / 2)), y = Math.max(0, Math.min(h - side, top - 2));
        return new Look(top / (float) h, side < FACE ? null : s.getSubimage(x, y, side, side));
    }
}
