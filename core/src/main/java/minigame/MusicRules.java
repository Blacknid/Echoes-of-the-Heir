package minigame;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import util.ResourceCache;

/** A tune from res/data/tunes.json, and how well somebody plays it. Knows no window and no sound; times are in ticks. */
final class MusicRules {

    /** How far off a press may be, and how near counts as exact. */
    static final int NEAR = 9, EXACT = 4;
    static final int UP = 0, RIGHT = 1, DOWN = 2, LEFT = 3;

    /** key: half tones, 60 is the C in the middle. way: the arrow, it follows the tune: up, down, and a leap to the side. */
    static final class Note {
        final float at, length;
        final int key, way;
        /** 0: still to come, 1: hit, 2: hit exactly, -1: missed. */
        int state;
        int when;
        Note(float at, float length, int key, int way) { this.at = at; this.length = length; this.key = key; this.way = way; }
    }

    /** beat: milliseconds of a quarter note. travel: ticks a note is on its way. */
    static final class Tune {
        String id, name;
        float eighth;
        int bar, coins, travel;
        boolean duet;
        final List<Note> melody = new ArrayList<>(), lute = new ArrayList<>();
        float length() { return melody.isEmpty() ? 0 : Math.max(end(melody), end(lute)); }
        private static float end(List<Note> l) { return l.isEmpty() ? 0 : l.get(l.size() - 1).at + l.get(l.size() - 1).length; }
        float barTicks() { return bar * eighth; }
    }

    static List<Tune> read() {
        List<Tune> out = new ArrayList<>();
        try (InputStream in = ResourceCache.openClasspathStream("/res/data/tunes.json")) {
            for (JsonValue j = new JsonReader().parse(in).child; j != null; j = j.next) {
                Tune t = new Tune();
                t.id = j.getString("id");
                t.name = j.getString("name", t.id);
                t.eighth = j.getFloat("beat", 600) * 60 / 2000f;
                t.bar = j.getInt("bar", 8);
                t.coins = j.getInt("coins", 0);
                t.travel = j.getInt("travel", 120);
                t.duet = j.getBoolean("duet", false);
                notes(t, j.get("melody"), t.melody);
                notes(t, j.get("lute"), t.lute);
                if (!t.melody.isEmpty()) out.add(t);
            }
        } catch (Exception e) {
            System.out.println("[Music] cannot read tunes.json: " + e.getMessage());
        }
        return out;
    }

    private static void notes(Tune t, JsonValue bars, List<Note> to) {
        float at = 0;
        int before = -1, way = RIGHT;
        for (JsonValue b = bars == null ? null : bars.child; b != null; b = b.next) for (String s : b.asString().trim().split(" +")) {
            String[] p = s.split(":");
            float length = (p.length > 1 ? Integer.parseInt(p[1]) : 1) * t.eighth;
            if (!p[0].equals("-")) {
                int key = key(p[0]), step = before < 0 ? 0 : key - before;
                if (step > 4) way = RIGHT; else if (step > 0) way = UP; else if (step < -4) way = LEFT; else if (step < 0) way = DOWN;
                before = key;
                to.add(new Note(at, length, key, way));
            }
            at += length;
        }
    }

    /** "F#5" */
    static int key(String s) {
        int k = "C D EF G A B".indexOf(s.charAt(0)), i = 1;
        if (s.charAt(i) == '#') { k++; i++; } else if (s.charAt(i) == 'b') { k--; i++; }
        return k + 12 * (Integer.parseInt(s.substring(i)) + 1);
    }

    final Tune tune;
    /** Where the tune is; it begins one bar early. late: how much later the player hears it. */
    float now;
    int late, hits, exact, missed, stray, row, longest;

    MusicRules(Tune tune, int late) {
        this.tune = tune;
        this.late = late;
        for (Note n : tune.melody) n.state = 0;
        now = -Math.max(tune.barTicks(), 60);
    }

    void tick() {
        now++;
        for (Note n : tune.melody) if (n.state == 0 && now - late > n.at + NEAR) miss(n);
    }

    /** An arrow was pressed. The note it hit, the note it spoiled, or null if there was none. */
    Note press(int way) {
        Note right = null, other = null;
        for (Note n : tune.melody) {
            float off = Math.abs(now - late - n.at);
            if (n.state != 0 || off > NEAR) continue;
            if (n.way == way && (right == null || off < Math.abs(now - late - right.at))) right = n;
            if (other == null || off < Math.abs(now - late - other.at)) other = n;
        }
        if (right != null) {
            right.state = Math.abs(now - late - right.at) <= EXACT ? 2 : 1;
            right.when = Math.round(now);
            hits++;
            if (right.state == 2) exact++;
            longest = Math.max(longest, ++row);
            return right;
        }
        if (other != null) miss(other);
        else { stray++; row = 0; }
        return other;
    }

    private void miss(Note n) {
        n.state = -1;
        n.when = Math.round(now);
        missed++;
        row = 0;
    }

    /** 0 to 100. Pressing between the notes costs half a note. */
    int percent() { return Math.max(0, Math.round((hits - stray * 0.5f) * 100 / tune.melody.size())); }
    boolean over() { return now > tune.length() + 40; }
}
