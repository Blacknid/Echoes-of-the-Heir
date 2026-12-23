package minigame;

import java.util.ArrayList;
import java.util.List;

import audio.SFX;
import entity.Entity;
import entity.NPC_Generic;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.input.InputBindings;
import minigame.MusicRules.Note;
import minigame.MusicRules.Tune;

/**
 * Playing along with the Flutist, out in the village: the notes come over a sheet of music at the lower edge. Every right
 * arrow plays its note, so the tune is only whole if it is played well. Tunes are in tunes.json.
 */
final class Music extends MiniGame {

    static final String ID = "music";
    static final int GOOD = 70, GREAT = 90;
    static final String PRIZE = "little_flute";
    private static final String DUET_QUEST = "the_forgotten_tune";
    private static final int W = 412, H = 76, MARK = 66, LATEST = 18;
    private static final Color LINE = new Color(172, 138, 102), BLOT = new Color(50, 36, 60), BLOT_HI = new Color(110, 92, 130), SHADE = new Color(20, 12, 24, 110);
    /** Up, right, down, left. */
    private static final Color[] INKS = { new Color(52, 104, 156), new Color(186, 118, 36), new Color(164, 56, 62), new Color(66, 124, 70) };
    private static final Color[] BLOOM = { new Color(126, 188, 236), new Color(255, 206, 90), new Color(240, 128, 122), new Color(150, 206, 122) };
    private static final String[] ARROW = { "...#...", "..###..", ".#####.", "...#...", "...#...", "...#..." };

    private enum Phase { CHOOSE, PLAY, END }

    private final List<Tune> tunes = MusicRules.read();
    private final NPC_Generic flutist;
    private final Sprite musician = Forging.picture("NPC/Main/Musician");
    private final boolean[] down = { true, true, true, true };
    private final List<int[]> rising = new ArrayList<>();                  // notes over the Flutist: age, sway, colour
    private Phase phase = Phase.CHOOSE;
    private MusicRules rules;
    private int t, nextLute, coins, beat = -1, beatAt = -99;
    private float hush = 1;
    private boolean record, prize;

    Music(Games games, NPC_Generic with) {
        super(games);
        NPC_Generic f = with;
        for (Entity e : gp.npc) if (f == null && e instanceof NPC_Generic n && "flutist".equals(n.objectId)) f = n;
        flutist = f;
        for (int slot = SFX.FLUTE; slot <= SFX.SQUEAK; slot++) gp.audio.playNote(slot, 0, 1);
        for (int i = 0; i < tunes.size(); i++) if (open(i) && best(i) < GOOD) { chosen = i; break; }
    }

    @Override public String id() { return ID; }
    @Override protected String[] rules() { return new String[] { "Press the arrow when a note", "reaches the ink line." }; }

    private int best(int i) { return games.record(ID, "best " + tunes.get(i).id); }
    private boolean open(int i) {
        if (tunes.get(i).duet) return gp.questManager.isComplete(DUET_QUEST);
        return i == 0 || best(i - 1) >= GOOD;
    }

    // ── Playing ──────────────────────────────────────────────────────────────

    private void begin(int i) {
        if (i < 0 || i >= tunes.size() || !open(i)) { gp.playSE(SFX.THUD, 0.3f, 1.4f); return; }
        chosen = i;
        phase = Phase.PLAY;
        List<Tune> fresh = MusicRules.read();                           // its notes remember what happened to them
        rules = new MusicRules(fresh.get(i), games.record(ID, "late"));
        t = nextLute = coins = 0;
        beat = -1;
        record = prize = false;
        for (int k = 0; k < 4; k++) down[k] = true;
        gp.playSE(SFX.MENU_SELECT);
    }

    @Override public void tick() {
        t++;
        float to = phase == Phase.CHOOSE ? 0.35f : 0;
        hush += Math.max(-0.03f, Math.min(0.03f, to - hush));
        gp.audio.hushMusic(hush);
        rising.removeIf(r -> ++r[0] > 50);
        if (phase != Phase.PLAY) return;
        rules.tick();
        float eighth = rules.tune.eighth;
        int b = (int) Math.floor(rules.now / (eighth * 2));
        if (b != beat) {
            beat = b;
            beatAt = time;
            if (rules.now < -1) gp.playSE(SFX.WOOD, 0.35f, 1.5f);        // counting in
            if (rules.row >= 4) dance(b);
        }
        while (nextLute < rules.tune.lute.size() && rules.now >= rules.tune.lute.get(nextLute).at) {
            Note n = rules.tune.lute.get(nextLute++);
            gp.audio.playNote(SFX.LUTE, rules.tune.duet ? 0.6f : 0.4f, (float) Math.pow(2, (n.key - 55) / 12.0));
        }
        int missed = rules.missed;
        String[][] keys = { { InputBindings.MOVE_UP, InputBindings.MENU_UP }, { InputBindings.MOVE_RIGHT, InputBindings.MENU_RIGHT }, { InputBindings.MOVE_DOWN, InputBindings.MENU_DOWN }, { InputBindings.MOVE_LEFT, InputBindings.MENU_LEFT } };
        for (int k = 0; k < 4; k++) {
            boolean is = gp.actions.isDown(keys[k][0]) || gp.actions.isDown(keys[k][1]);
            if (is && !down[k]) press(k);
            down[k] = is;
        }
        if (rules.over()) finish();
    }

    private void press(int way) {
        Note n = rules.press(way);
        if (n == null || n.state < 0) { gp.audio.playNote(SFX.SQUEAK, n == null ? 0.2f : 0.5f, 0.9f + way * 0.07f); return; }
        gp.audio.playNote(n.length > 28 ? SFX.FLUTE_LONG : SFX.FLUTE, 0.75f, (float) Math.pow(2, (n.key - 79) / 12.0));
        rising.add(new int[] { 0, n.key * 7 % 13 - 6, way });
    }

    /** Who stands near hops to the beat, one half on this one and one half on the next. */
    private void dance(int beat) {
        int near = gp.tileSize * 8;
        for (int i = 0; i < gp.npc.length; i++) {
            if (!(gp.npc[i] instanceof NPC_Generic n) || n == flutist || (i + beat) % 2 != 0) continue;
            if (Math.abs(n.worldX - gp.player.worldX) < near && Math.abs(n.worldY - gp.player.worldY) < near) n.hop();
        }
    }

    @Override int heroHop() {
        int age = time - beatAt;
        return phase != Phase.PLAY || rules.row < 2 || age > 12 ? 0 : (int) Math.round(Math.sin(age * Math.PI / 12) * 2) * (int) Math.round(gp.scale);
    }

    private void finish() {
        phase = Phase.END;
        t = 0;
        String tune = rules.tune.id;
        int p = rules.percent();
        boolean first = games.record(ID, "best " + tune) < GOOD && p >= GOOD;
        if (first) gp.player.coin += coins = rules.tune.coins;
        record = games.best(ID, "best " + tune, p);
        games.best(ID, "row", rules.longest);
        games.add(ID, "played", 1);
        if (p >= GOOD) games.wishes.won(ID);
        boolean all = true;
        for (int i = 0; i < tunes.size(); i++) if (!tunes.get(i).duet && best(i) < GREAT) all = false;
        if (all) prize = give(PRIZE);
        gp.playSE(p >= GOOD ? SFX.GOT_GEM : SFX.MENU_SELECT, 0.8f, 1f);
    }

    private void choose() {
        phase = Phase.CHOOSE;
        t = 0;
        if (rules != null && rules.percent() >= GOOD && chosen + 1 < tunes.size() && open(chosen + 1)) chosen++;
    }

    // ── Keys ─────────────────────────────────────────────────────────────────

    @Override public void move(int dx, int dy) {
        if (phase != Phase.CHOOSE) return;
        if (dy != 0) {
            chosen = Math.floorMod(chosen + dy, tunes.size());
            gp.playSE(SFX.MENU_CURSOR);
        } else if (dx != 0) late(dx);
    }

    /** Some headphones are late: then every note may be. */
    private void late(int step) {
        int now = games.record(ID, "late"), next = Math.max(0, Math.min(LATEST, now + step));
        if (next == now) return;
        games.set(ID, "late", next);
        gp.playSE(SFX.MENU_CURSOR);
    }

    @Override public void confirm() {
        if (phase == Phase.CHOOSE && time > 8 && (rules == null || t > 8)) begin(chosen);
        else if (phase == Phase.END && t > 25) choose();
    }

    @Override public void cancel() {
        if (phase == Phase.CHOOSE) games.end();
        else choose();
    }

    @Override public void click(int x, int y) {
        if (phase == Phase.END && !px.covers(x, y)) confirm();
        else super.click(x, y);
    }

    @Override void over() { gp.audio.hushMusic(1); }

    // ── How it looks ─────────────────────────────────────────────────────────

    @Override public void drawInWorld(GdxRenderer g2) {
        if (flutist == null) return;
        int s = Math.max(1, (int) Math.round(gp.scale * 2));
        for (int[] r : rising) {
            int x = flutist.worldX - gp.getCamWorldX() + gp.player.screenX + gp.tileSize * 3 / 4 + (int) Math.round((r[1] + Math.sin(r[0] / 7.0) * 3) * s), y = flutist.worldY - gp.getCamWorldY() + gp.player.screenY - r[0] * s / 2;
            g2.setAlpha(Math.min(1, (50 - r[0]) / 15f));
            for (int part = 0; part < 2; part++) {
                int o = part == 0 ? s : 0;
                g2.setColor(part == 0 ? BLOT : BLOOM[r[2]]);
                g2.fillRect(x - o, y + 5 * s - o, 3 * s + 2 * o, 2 * s + 2 * o);
                g2.fillRect(x + 2 * s - o, y - o, s + 2 * o, 6 * s + 2 * o);
                g2.fillRect(x + 3 * s - o, y - o, 2 * s + 2 * o, 2 * s + 2 * o);
            }
        }
        g2.setAlpha(1f);
    }

    @Override public void draw(GdxRenderer g2) {
        begin(g2);
        cx = px.w / 2;
        float in = Math.min(1, time / 14f);
        int x = cx - W / 2, y = px.h - H - 4 + Math.round((1 - in) * (1 - in) * (H + 8));
        sheet(x, y);
        switch (phase) {
            case CHOOSE -> list(x, y);
            case PLAY -> play(g2, x, y);
            case END -> { result(x, y); gift(cx + 120, y - 44); }
        }
        mouseWas = px.mouse();                                          // also while playing: moving it then chooses nothing
        px.end();
    }

    /** Old paper with a torn edge and rolled ends. */
    private void sheet(int x, int y) {
        px.rect(x + 3, y + 3, W, H, SHADE);
        px.rect(x, y, W, H, PAPER_LO);
        px.rect(x, y + 1, W, H - 2, PAPER);
        for (int k = 4; k < W - 6; k += 5) {
            int d = k * k * 7 / 5 % 11 % 3;
            px.rect(x + k, y + H - 1 - d, 5, 1 + d, d == 0 ? PAPER : PAPER_LO);
            if (k * 11 % 7 == 0) px.rect(x + k, y, 4, 2, PAPER_LO);
        }
        for (int side : new int[] { x - 4, x + W - 3 }) {
            px.rect(side, y - 2, 7, H + 4, T.ink());
            px.rect(side + 1, y - 1, 5, H + 2, PAPER_LO);
            px.rect(side + 2, y - 1, 2, H + 2, PAPER);
        }
    }

    private void list(int x, int y) {
        px.flat("What shall we play?", x + 12, y + 6, WORDS);
        for (int i = 0; i < tunes.size(); i++) {
            int ry = y + 19 + i * 13, at = i;
            boolean open = open(i), lit = i == chosen;
            if (px.hover(x + 8, ry - 2, 196, 12) && px.mouse() != mouseWas) chosen = i;
            if (lit) px.rect(x + 8, ry - 3, 196, 12, LINE);
            Color c = open ? WORDS : lit ? PAPER_LO : LINE;
            px.flat(tunes.get(i).name, x + 14, ry, c);
            String s = !open ? tunes.get(i).duet ? "after a quest" : "not yet" : best(i) > 0 ? best(i) + "%" : "new";
            px.flat(s, x + 198 - px.textWidth(s), ry, c);
            px.hot(x + 8, ry - 3, 196, 13, () -> { chosen = at; begin(at); }, null);
        }
        px.rect(x + 212, y + 8, 1, H - 16, LINE);
        Tune t = tunes.isEmpty() ? null : tunes.get(chosen);
        if (t == null) return;
        boolean open = open(chosen);
        String[] l = !open ? t.duet ? new String[] { "Two people have to find", "their tune again first." } : new String[] { "Play the one before well,", "then this one opens." }
                : games.record(ID, "played") == 0 ? rules() : best(chosen) < GOOD ? new String[] { "Play " + GOOD + "% right:", t.coins + " coins" } : best(chosen) < GREAT ? new String[] { "Well played!", GREAT + "% would be great." } : new String[] { "Played like a master.", "" };
        px.flat(l[0], x + 222, y + 8, WORDS);
        px.flat(l[1], x + 222, y + 18, WORDS);
        int ms = games.record(ID, "late") * 1000 / 60;
        px.flat("Sound late?", x + 222, y + 38, LINE);
        px.flat("<", x + 290, y + 38, WORDS);
        px.flat(ms + " ms", x + 301 + (32 - px.textWidth(ms + " ms")) / 2, y + 38, WORDS);
        px.flat(">", x + 338, y + 38, WORDS);
        px.hot(x + 284, y + 33, 16, 16, () -> late(-1), null);
        px.hot(x + 332, y + 33, 16, 16, () -> late(1), null);
        px.textButton("Play", x + 222, y + 54, 60, 15, open ? T.gold() : T.edgeLo(), () -> begin(chosen));
        px.textButton("Leave", x + 288, y + 54, 60, 15, T.edge(), games::end);
    }

    private int mouseWas = -1;

    private void play(GdxRenderer g2, int x, int y) {
        Tune tune = rules.tune;
        px.flat(tune.name, x + 12, y + 5, WORDS);
        String row = rules.row > 2 ? rules.row + " in a row" : "";
        px.flat(row, x + W / 2 - px.textWidth(row) / 2, y + 5, INKS[1]);
        int played = rules.hits + rules.missed;
        String p = played == 0 ? "" : Math.max(0, Math.round((rules.hits - rules.stray * 0.5f) * 100 / played)) + "%";
        px.flat(p, x + W - 14 - px.textWidth(p) - (tune.duet ? 34 : 0), y + 5, WORDS);
        for (int k = 0; k < 5; k++) px.rect(x + 8, y + 22 + k * 9, W - 16, 1, LINE);
        clef(x + 12, y + 20);
        if (tune.duet && musician != null) {
            px.box(x + W - 42, y - 12, 32, 30, T.button(), T.edge());
            frame(g2, musician, time / 12 % 6, 32, 32, x + W - 47, y - 12);
        }
        float now = rules.now - rules.late, speed = (W - 16f - MARK) / tune.travel;
        for (float b = 0; b < tune.length(); b += tune.barTicks()) {
            int bx = x + MARK + Math.round((b - now) * speed) - 8;
            if (bx > x + 34 && bx < x + W - 8) px.rect(bx, y + 22, 1, 37, LINE);
        }
        int lo = 127, hi = 0;
        for (Note n : tune.melody) { lo = Math.min(lo, n.key); hi = Math.max(hi, n.key); }
        if (tune.duet) for (Note n : tune.lute) {                       // the other part, small and below
            int nx = x + MARK + Math.round((n.at - now) * speed);
            if (nx < x + MARK || nx > x + W - 10) continue;
            px.rect(nx - 1, y + 66, 4, 3, LINE);
            px.rect(nx + 2, y + 62, 1, 5, LINE);
        }
        int beatAge = time - beatAt, wide = beatAge < 6 ? 1 : 0;           // the ink line
        px.rect(x + MARK - 1 - wide, y + 16, 3 + wide * 2, 50, BLOT);
        px.rect(x + MARK - 4, y + 14, 9, 3, BLOT);
        px.rect(x + MARK - 4, y + 65, 9, 3, BLOT);
        for (Note n : tune.melody) {
            int nx = x + MARK + Math.round((n.at - now) * speed), ny = y + 57 - Math.round((n.key - lo) * 34f / Math.max(1, hi - lo));
            if (n.state > 0) { bloom(x + MARK, ny, n, Math.round(rules.now) - n.when); continue; }
            if (nx < x + 14 || nx > x + W - 12) continue;
            if (n.state < 0) { blot(nx, ny); continue; }
            int tail = Math.round(n.length * speed) - 14;               // a long note draws a line behind it
            if (tail > 14) px.rect(nx + 7, ny, Math.min(tail, x + W - 10 - nx - 7), 2, INKS[n.way]);
            note(nx, ny, n.way);
        }
        if (rules.now < 0) {
            int left = (int) Math.ceil(-rules.now / (tune.eighth * 2));
            tag("" + left, cx, y - 22, T.gold(), true);
        }
    }

    private void clef(int x, int y) {
        px.rect(x + 5, y - 2, 2, 44, BLOT);
        px.rect(x + 7, y - 2, 4, 2, BLOT);
        px.rect(x + 10, y, 2, 8, BLOT);
        px.rect(x + 7, y + 8, 3, 2, BLOT);
        px.rect(x + 2, y + 11, 4, 2, BLOT);
        px.rect(x, y + 13, 2, 14, BLOT);
        px.rect(x + 2, y + 27, 9, 2, BLOT);
        px.rect(x + 11, y + 20, 2, 7, BLOT);
        px.rect(x + 5, y + 18, 6, 2, BLOT);
        px.rect(x + 1, y + 40, 5, 3, BLOT);
    }

    private void note(int x, int y, int way) {
        px.rect(x - 6, y - 4, 13, 9, BLOT);
        px.rect(x - 4, y - 6, 9, 13, BLOT);
        px.rect(x - 5, y - 5, 11, 11, BLOT);
        px.rect(x - 5, y - 4, 11, 9, INKS[way]);
        px.rect(x - 4, y - 5, 9, 11, INKS[way]);
        px.rect(x - 3, y - 5, 5, 1, BLOOM[way]);
        for (int r = 0; r < 6; r++) for (int c = 0; c < 7; c++) {
            if (ARROW[r].charAt(c) != '#') continue;
            int ax = c - 3, ay = r - 3, rx = way == MusicRules.UP ? ax : way == MusicRules.DOWN ? -ax : way == MusicRules.RIGHT ? -ay : ay, ry = way == MusicRules.UP ? ay : way == MusicRules.DOWN ? -ay : ax;
            px.rect(x + rx, y + ry, 1, 1, Color.WHITE);
        }
    }

    private void blot(int x, int y) {
        px.rect(x - 4, y - 2, 9, 6, BLOT);
        px.rect(x - 2, y - 4, 5, 9, BLOT);
        px.rect(x - 7, y + 3, 2, 2, BLOT);
        px.rect(x + 6, y - 4, 2, 2, BLOT);
        px.rect(x + 1, y + 6, 1, 3, BLOT);
        px.rect(x - 2, y - 2, 2, 1, BLOT_HI);
    }

    /** A right note opens like a flower; an exact one gets a ring of light as well. */
    private void bloom(int x, int y, Note n, int age) {
        if (age > 20) return;
        int far = 3 + Math.min(age, 10);
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + 0.3;
            int dx = (int) Math.round(Math.cos(a) * far), dy = (int) Math.round(Math.sin(a) * far), s = age < 12 ? 4 : 2;
            px.rect(x + dx - s / 2, y + dy - s / 2, s, s, k % 2 == 0 ? BLOOM[n.way] : INKS[n.way]);
            if (n.state == 2 && age < 14) px.rect(x + dx * 3 / 2, y + dy * 3 / 2, 1, 1, Color.WHITE);
        }
        if (age < 12) px.rect(x - 2, y - 2, 5, 5, T.gold());
    }

    private void result(int x, int y) {
        int p = rules.percent(), stars = p >= 100 ? 3 : p >= GREAT ? 2 : p >= GOOD ? 1 : 0;
        px.flat(rules.tune.name, x + 14, y + 8, WORDS);
        px.flat(rules.hits + " of " + rules.tune.melody.size() + " notes, " + rules.exact + " of them exact", x + 14, y + 24, WORDS);
        px.flat("Longest row: " + rules.longest, x + 14, y + 36, WORDS);
        if (rules.stray > 0) px.flat(rules.stray + " wrong ones between", x + 14, y + 48, INKS[2]);
        px.rect(x + 212, y + 8, 1, H - 16, LINE);
        px.flat(p + "%", x + 224, y + 8, p >= GOOD ? INKS[3] : INKS[2]);
        for (int k = 0; k < 3; k++) if (k < stars) px.star(x + 254 + k * 11, y + 8); else px.rect(x + 257 + k * 11, y + 10, 2, 2, LINE);
        String s = prize ? "Take my old flute!" : coins > 0 ? "+" + coins + " coins" : record && p >= GOOD ? "Your best so far!" : p >= GOOD ? "That was lovely." : "Listen, then try again.";
        px.flat(s, x + 224, y + 24, WORDS);
        if (prize && coins > 0) px.flat("+" + coins + " coins", x + 224, y + 36, WORDS);
        px.textButton("Go on", x + 224, y + 52, 60, 15, T.gold(), this::confirm);
        px.textButton("Leave", x + 290, y + 52, 60, 15, T.edge(), games::end);
    }
}
