package minigame;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import entity.Entity;
import gfx.Color;
import util.ResourceCache;

/**
 * The wishes of the villagers, pinned to a board (res/data/board.json). One takes a slip, does what it asks, and hands it in
 * at the board. Everybody whose wish came true is painted into the portrait of the village.
 *
 * <p>Kept beside the stock of the shops like the records of the games: "wish:pin#id" is a slip on the board (its place + 1),
 * "wish:take#id" one that was taken (how far + 1), "wish:done#id" how often, "wish:paint#who" who is painted.
 */
public final class Wishes {

    /** @param what an item to bring, a fish (or "any", "rare", "trophy") to catch, monsters to defeat, a game to win */
    public record Wish(String id, String from, String title, String text, String kind, String what, int count, int grams, int coins, int after) {
        public boolean isBring() { return kind.equals("bring"); }
    }

    public record Reward(int at, int coins, int skillPoints, String item) { }

    private static final String REST = "wishes";
    private static final Color GREEN = new Color(140, 220, 120), GOLD = new Color(255, 212, 108);

    private final Games games;
    private final Random random = new Random();
    private final List<Wish> all = new ArrayList<>();
    private final List<Reward> rewards = new ArrayList<>();
    private final List<String> people = new ArrayList<>();
    private int slips = 4;
    private boolean read;

    Wishes(Games games) { this.games = games; }

    private void read() {
        if (read) return;
        read = true;
        try (InputStream in = ResourceCache.openClasspathStream("/res/data/board.json")) {
            JsonValue root = new JsonReader().parse(in);
            slips = Math.max(1, Math.min(4, root.getInt("slips", 4)));
            for (JsonValue w = root.get("wishes").child; w != null; w = w.next) {
                String kind = w.has("bring") ? "bring" : w.has("catch") ? "catch" : w.has("kill") ? "kill" : w.has("win") ? "win" : null;
                if (kind == null) { System.out.println("[Wishes] " + w.getString("id", "?") + " asks for nothing"); continue; }
                all.add(new Wish(w.getString("id"), w.getString("from", ""), w.getString("title", ""), w.getString("text", ""), kind, w.getString(kind),
                        Math.max(1, w.getInt("count", 1)), Math.round(w.getFloat("kg", 0) * 1000), w.getInt("coins", 0), w.getInt("after", 0)));
                if (!w.getString("from", "").isEmpty() && !people.contains(w.getString("from"))) people.add(w.getString("from"));
            }
            JsonValue r = root.get("portrait");
            for (JsonValue p = r == null ? null : r.child; p != null; p = p.next)
                rewards.add(new Reward(p.getInt("at"), p.getInt("coins", 0), p.getInt("skillPoints", 0), p.getString("item", null)));
        } catch (Exception e) {
            System.out.println("[Wishes] cannot read board.json: " + e.getMessage());
        }
    }

    // ── What is there ────────────────────────────────────────────────────────

    private int get(String key) { return games.gp.shopStock.getOrDefault("wish:" + key, 0); }
    private void put(String key, int v) { if (v == 0) games.gp.shopStock.remove("wish:" + key); else games.gp.shopStock.put("wish:" + key, v); }

    /** Everybody who can be in the portrait, in its order. */
    public List<String> people() { read(); return people; }
    public boolean painted(String who) { return get("paint#" + who) > 0; }
    public int paintedCount() { int n = 0; for (String p : people()) if (painted(p)) n++; return n; }
    public int doneCount() { return get("n"); }
    public List<Reward> rewards() { read(); return rewards; }

    /** The slips on the board, by their place; null where there is none. */
    public Wish[] board() {
        read();
        Wish[] out = new Wish[slips];
        for (Wish w : all) {
            int at = Math.max(get("pin#" + w.id), get("place#" + w.id)) - 1;
            if ((get("pin#" + w.id) > 0 || get("take#" + w.id) > 0) && at >= 0 && at < slips && out[at] == null) out[at] = w;
        }
        return out;
    }

    public boolean taken(Wish w) { return get("take#" + w.id) > 0; }

    /** What was done of it; for things to bring, what is in the bag. */
    public int progress(Wish w) {
        if (!taken(w)) return 0;
        return Math.min(w.count, w.isBring() ? games.gp.player.countOf(w.what) : get("take#" + w.id) - 1);
    }

    public boolean ready(Wish w) { return taken(w) && progress(w) >= w.count; }

    /** The slips that were taken and are not handed in yet. */
    public List<Wish> carried() {
        List<Wish> out = new ArrayList<>();
        for (Wish w : board()) if (w != null && taken(w)) out.add(w);
        return out;
    }

    /** New slips on the empty places, unless people are still resting from the last ones. */
    public void refill() {
        read();
        if (games.left(REST, 1) == 0) return;
        Wish[] now = board();
        for (int i = 0; i < now.length; i++) {
            if (now[i] != null) continue;
            Wish w = pick(now);
            if (w == null) return;
            now[i] = w;
            put("pin#" + w.id, i + 1);
        }
    }

    /** Somebody not painted yet, if possible; never two of one person on the board. */
    private Wish pick(Wish[] now) {
        List<Wish> can = new ArrayList<>();
        LinkedHashSet<String> there = new LinkedHashSet<>();
        for (Wish w : now) if (w != null) there.add(w.from);
        for (Wish w : all) if (!there.contains(w.from) && w.after <= doneCount() && possible(w)) can.add(w);
        if (can.isEmpty()) return null;
        int sum = 0;
        for (Wish w : can) sum += weight(w);
        int at = random.nextInt(sum);
        for (Wish w : can) if ((at -= weight(w)) < 0) return w;
        return can.get(0);
    }

    private int weight(Wish w) { return (painted(w.from) ? 1 : 4) * (get("done#" + w.id) == 0 ? 3 : 1); }

    /** Nobody asks for what cannot be had: the monsters must be on a map, the fish in the water. */
    private boolean possible(Wish w) {
        return switch (w.kind) {
            case "kill" -> games.gp.worldGuide.hasEnemy(w.what.split("\\|"), null);
            case "win" -> games.has(w.what);
            case "catch" -> w.what.equals("any") || w.what.equals("rare") || w.what.equals("trophy") || FishBook.isFish(w.what);
            default -> FishBook.isFish(w.what) || w.what.equals("old_boot") || !data.MonsterFactory.droppers(w.what).isEmpty()
                    && games.gp.worldGuide.hasEnemy(data.MonsterFactory.droppers(w.what).toArray(new String[0]), null);
        };
    }

    // ── Doing it ─────────────────────────────────────────────────────────────

    public void take(Wish w) {
        int at = get("pin#" + w.id);
        put("pin#" + w.id, 0);
        put("place#" + w.id, at);
        put("take#" + w.id, 1);
    }

    public void putBack(Wish w) {
        int at = get("place#" + w.id);
        put("take#" + w.id, 0);
        put("place#" + w.id, 0);
        put("pin#" + w.id, at);
    }

    /** Hand it in: what was asked for goes, the reward comes, and its wisher is painted. Null if it is not done. */
    public String handIn(Wish w) {
        if (!ready(w)) return null;
        var gp = games.gp;
        if (w.isBring()) gp.player.spend(w.what, w.count);
        put("take#" + w.id, 0);
        put("place#" + w.id, 0);
        put("done#" + w.id, get("done#" + w.id) + 1);
        put("n", doneCount() + 1);
        gp.player.coin += w.coins;
        games.use(REST);
        String news = null;
        if (!w.from.isEmpty() && !painted(w.from)) {
            put("paint#" + w.from, 1);
            int n = paintedCount();
            for (Reward r : rewards()) if (r.at == n) news = give(r);
        }
        return news;
    }

    private String give(Reward r) {
        var gp = games.gp;
        gp.player.coin += r.coins;
        gp.player.skillPoints += r.skillPoints;
        if (r.item != null) gp.player.take(r.item);
        String s = "+" + r.coins + " coins";
        if (r.skillPoints > 0) s += ", +" + r.skillPoints + " skill point";
        if (r.item != null) {
            Entity e = data.ItemFactory.create(gp, r.item);
            s += ", " + (e == null ? r.item : e.name);
        }
        return s;
    }

    // ── What happens in the world ────────────────────────────────────────────

    private void step(Wish w) {
        int now = get("take#" + w.id) - 1;
        if (now >= w.count) return;
        put("take#" + w.id, now + 2);
        var ui = games.gp.ui;
        if (now + 1 >= w.count) ui.addMessage("Wish done: " + w.title + ". Hand it in at the board.", GREEN);
        else ui.addMessage(w.title + " " + (now + 1) + "/" + w.count, GOLD);
    }

    void caught(FishBook.Fish fish, int grams) {
        for (Wish w : carried()) {
            if (!w.kind.equals("catch") || grams < w.grams) continue;
            boolean fits = switch (w.what) {
                case "any" -> true;
                case "rare" -> fish.rarity().ordinal() >= FishBook.Rarity.RARE.ordinal();
                case "trophy" -> fish.trophy(grams);
                default -> w.what.equals(fish.id());
            };
            if (fits) step(w);
        }
        for (Wish w : carried()) if (w.isBring() && w.what.equals(fish.id()) && progress(w) == w.count)
            games.gp.ui.addMessage("Wish: you have all for " + w.title + ".", GREEN);
    }

    /** A monster died by the player's hand. */
    public void killed(Entity m) {
        if (m.monsterId == null) return;
        for (Wish w : carried()) {
            if (!w.kind.equals("kill")) continue;
            for (String id : w.what.split("\\|")) if (id.trim().equalsIgnoreCase(m.monsterId)) { step(w); break; }
        }
    }

    void won(String game) {
        for (Wish w : carried()) if (w.kind.equals("win") && w.what.equals(game)) step(w);
    }

    /** "2/3", or "Done!" */
    public String state(Wish w) {
        if (!taken(w)) return "";
        return ready(w) ? "Done!" : progress(w) + "/" + w.count;
    }

    /** A wish that was taken and is not done, for the corner of the screen. */
    public Wish nextToDo() {
        for (Wish w : carried()) if (!ready(w)) return w;
        List<Wish> c = carried();
        return c.isEmpty() ? null : c.get(0);
    }
}
