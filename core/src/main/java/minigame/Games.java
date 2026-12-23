package minigame;

import java.util.HashMap;
import java.util.Map;

import entity.NPC_Generic;
import gfx.GdxRenderer;
import main.GamePanel;

/**
 * Which minigame runs, what was reached in them, and how long people want to rest after some rounds.
 * Records are kept beside the stock of the shops, as "game:dice#won", and so they are in every save.
 */
public final class Games {

    /** Somebody who had enough wants to play again when the time of day has changed, or after this many ticks. */
    private static final int REST = 60 * 240;

    final GamePanel gp;
    public final Fishing fishing;
    public final Wishes wishes;
    /** Archery, which is played out in the world. */
    public final Range range;
    private MiniGame running;
    private boolean fromKey;
    private int life;
    private int phase = -1;
    private final Map<String, Integer> resting = new HashMap<>(); // ticks until it is forgotten

    public Games(GamePanel gp) {
        this.gp = gp;
        fishing = new Fishing(this);
        wishes = new Wishes(this);
        range = new Range(this);
    }

    private MiniGame create(String id, NPC_Generic with) {
        return switch (id == null ? "" : id) {
            case "dice" -> new Dice(this, with);
            case Cups.ID -> new Cups(this, with);
            case Music.ID -> new Music(this, with);
            case "board" -> new WishBoard(this, with);
            default -> null;
        };
    }

    public MiniGame running() { return running; }

    /** Coins, and what is caught, are the server's in multiplayer, and it does not know these games. */
    public boolean allowed() {
        return !gp.multiplayerMode && (gp.mpClient == null || !gp.mpClient.isConnected()) && (gp.bleSession == null || !gp.bleSession.isActive());
    }

    public boolean has(String id) { return allowed() && ("dice".equals(id) || Cups.ID.equals(id) || Range.ID.equals(id) || Music.ID.equals(id) && com.badlogic.gdx.Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.Android || "board".equals(id)); }

    public void start(String id, NPC_Generic with) {
        if (Range.ID.equals(id)) { if (allowed()) range.start(with); return; }
        MiniGame g = allowed() ? create(id, with) : null;
        if (g != null) start(g);
    }

    /** Hammer something that lies in the bag already; at best it becomes a fine one. False if that is not possible here. */
    public boolean forge(entity.Entity piece, int again) {
        if (!canForge(piece)) return false;
        start(new Forging(this, piece, again));
        return true;
    }

    /** Swords and shields that are not fine yet. */
    public boolean canForge(entity.Entity piece) { return allowed() && piece != null && entity.GroundItem.isGear(piece) && !data.ItemFactory.isFine(piece.itemId) && data.ItemFactory.create(gp, data.ItemFactory.fine(piece.itemId)) != null; }

    void start(MiniGame g) {
        running = g;
        life = gp.player.life;
        fromKey = true;
        g.time = 0;
        gp.gameState = GamePanel.minigameState;
        gp.actions.clearAllPending();
    }

    /** Back to the world. */
    public void end() {
        if (running == null) return;
        MiniGame was = running;
        running = null;
        was.over();
        if (gp.gameState == GamePanel.minigameState) gp.gameState = GamePanel.playState;
    }

    /** Every tick, also while nothing is played. */
    public void update() {
        rest();
        range.update();
        if (gp.gameState != GamePanel.minigameState) {
            if (running != null) running.over();
            running = null;                             // the game was left for the title, or loaded
            fishing.look();
            return;
        }
        if (running == null) { gp.gameState = GamePanel.playState; return; }
        if (gp.player.life < life) { running.interrupted(); return; }
        life = gp.player.life;
        if (!held()) fromKey = false;
        running.time++;
        running.tick();
    }

    /** Whether the key is down; the press that began the game does not count. */
    boolean held() {
        return gp.mouseH.leftPressed || gp.actions.isDown(main.input.InputBindings.FISH) || gp.actions.isDown(main.input.InputBindings.MENU_CONFIRM)
            || gp.actions.isDown(main.input.InputBindings.INTERACT);
    }
    boolean stillTheFirstPress() { return fromKey; }

    public void confirm()           { if (running != null) running.confirm(); }
    public void cancel()            { if (running != null) running.cancel(); }
    public void move(int x, int y)  { if (running != null) running.move(x, y); }
    public void click(int x, int y) { if (running != null) running.click(x, y); }
    public void draw(GdxRenderer g2)        { if (running != null) running.draw(g2); }
    public void drawInWorld(GdxRenderer g2) { if (running != null) running.drawInWorld(g2); }
    public int heroHop() { return running == null ? 0 : running.heroHop(); }
    /** Words and points of the archery, over the world. */
    public void drawRange(GdxRenderer g2)    { range.draw(g2); }
    /** On the ground, under everybody. */
    public void drawOnWater(GdxRenderer g2)  { fishing.drawOnWater(g2); }
    public void drawBehindPlayer(GdxRenderer g2) { fishing.drawBehindPlayer(g2); }

    // ── Records ──────────────────────────────────────────────────────────────

    public int record(String game, String what) { return gp.shopStock.getOrDefault("game:" + game + "#" + what, 0); }
    void set(String game, String what, int value) { gp.shopStock.put("game:" + game + "#" + what, value); }
    void add(String game, String what, int more) { set(game, what, record(game, what) + more); }
    /** True if that is better than ever before. */
    boolean best(String game, String what, int value) {
        if (value <= record(game, what)) return false;
        set(game, what, value);
        return true;
    }
    public boolean any() {
        for (String key : gp.shopStock.keySet()) if (key.startsWith("game:")) return true;
        return false;
    }

    /** What can stand on the shelf in the journal, and who gives it for what. */
    public static final String[] PRIZES = { "star_cup", "bone_die", "little_flute", "golden_arrow" };
    public static String prizeName(String what) {
        return switch (what) {
            case "star_cup" -> "a star cup";
            case "bone_die" -> "a bone die";
            case "little_flute" -> "a little flute";
            default -> "a golden arrow";
        };
    }

    /** Something to keep from somebody, once. It stands on the shelf in the journal. */
    boolean prize(String what) {
        if (hasPrize(what)) return false;
        set("prize", what, 1);
        gp.playSE(audio.SFX.LEVEL_UP, 0.6f, 1.2f);
        return true;
    }
    public boolean hasPrize(String what) { return record("prize", what) > 0; }

    // ── Enough for now ───────────────────────────────────────────────────────

    /** How many rounds are left, of so many. */
    int left(String what, int of) { return Math.max(0, of - record("rest", what)); }

    void use(String what) { use(what, 1); }

    void use(String what, int n) {
        add("rest", what, n);
        resting.put(what, REST);
    }

    public boolean tired(String game) { return "dice".equals(game) && left("dice", Dice.ROUNDS) == 0 || Cups.ID.equals(game) && Cups.tired(this); }

    private void rest() {
        int now = gp.eManager == null ? 0 : gp.eManager.dayState / 2; // day and evening, or night and morning
        boolean turned = phase >= 0 && now != phase;
        phase = now;
        for (String key : gp.shopStock.keySet().toArray(new String[0])) {
            if (!key.startsWith("game:rest#")) continue;
            String what = key.substring(10);
            int ticks = resting.getOrDefault(what, REST) - 1;
            resting.put(what, ticks);
            if (!turned && ticks > 0) continue;
            gp.shopStock.remove(key);
            resting.remove(what);
        }
    }
}
