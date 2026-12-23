package minigame;

import java.util.Random;

import audio.SFX;
import data.ItemFactory;
import entity.Entity;
import entity.GroundItem;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import util.ResourceCache;

/**
 * The window for {@link ForgeRules}: the forge of the Blacksmith, with what was just paid for on the anvil. It is in the bag from
 * the start and is only replaced by a fine one at the end, so whatever ends this, nothing is lost. The shop is behind it.
 */
final class Forging extends MiniGame {

    static final String ID = "forge";
    private static final int W = 300, H = 200, SW = 280, SH = 112, FALL = 7, AFTER = 40;
    private static final Color HOT = new Color(255, 132, 52), WHITE_HOT = new Color(255, 226, 150), EMBER = new Color(255, 170, 60), STEAM = new Color(226, 226, 232);
    private static final Color[] IRON = { new Color(92, 34, 34), new Color(136, 48, 36), new Color(188, 76, 38), new Color(236, 128, 48), new Color(255, 206, 90), new Color(255, 246, 200) };

    private enum Phase { AIM, BLOW, DONE }

    private final ForgeRules rules;
    private final Entity piece, fine;
    private final int again;
    private final Sprite scene, fire, anvil, hammer, smith;
    private final ForgeRules.Blow[] blows = new ForgeRules.Blow[ForgeRules.BLOWS];
    private Phase phase = Phase.AIM;
    private int t;
    private boolean leaving;
    private String says = "It is hot. Hit it where it is bright!";

    /** @param again what it costs to try once more */
    Forging(Games games, Entity piece, int again) { this(games, piece, again, new Random()); }

    Forging(Games games, Entity piece, int again, Random random) {
        super(games);
        this.piece = piece;
        this.again = again;
        rules = new ForgeRules(random);
        fine = ItemFactory.create(gp, ItemFactory.fine(piece.itemId));
        scene = picture("minigames/forge");
        fire = picture("minigames/forge_fire");
        anvil = picture("minigames/anvil");
        hammer = picture("minigames/hammer");
        smith = picture("NPC/Main/Blacksmith_forging");
    }

    static Sprite picture(String name) { return ResourceCache.loadImageIfPresent("/res/" + name + ".png"); }

    @Override public String id() { return ID; }
    @Override protected String[] rules() { return new String[] { "Three blows. Hit the bright field each time,", "and it becomes a fine piece: +1 " + (isShield() ? "defense" : "attack") + "." }; }

    private boolean isShield() { return piece.type == Entity.TYPE_SHIELD; }
    private boolean canStrike() { return phase == Phase.AIM && time > 24; }

    @Override public void tick() {
        t++;
        if (phase == Phase.AIM) {
            if (time > 24) rules.tick();
            if (time % 26 == 0) gp.playSE(SFX.CRACK + time / 26 % 2, 0.12f, 1.5f);
        } else if (phase == Phase.BLOW) {
            if (t == FALL) land();
            if (t < FALL + AFTER) return;
            rules.go();
            t = 0;
            if (rules.isDone()) finish();
            else phase = Phase.AIM;
        }
    }

    @Override public void confirm() {
        if (phase == Phase.DONE) { if (t > 20) games.end(); return; }
        if (!canStrike()) return;
        leaving = false;
        phase = Phase.BLOW;
        t = 0;
    }

    @Override public void click(int x, int y) { confirm(); }

    private void land() {
        ForgeRules.Blow b = blows[rules.blow] = rules.strike();
        switch (b) {
            case PERFECT -> { gp.playSE(SFX.METAL, 1f, 1.35f); gp.playSE(SFX.GOT_GEM, 0.35f, 1.5f); says = "Perfect! Did you hear it sing?"; }
            case GOOD    -> { gp.playSE(SFX.METAL, 0.9f, 1.1f); says = rules.blow == 0 ? "Good. Now faster." : "Yes! Keep going."; }
            default      -> { gp.playSE(SFX.THUD, 0.8f, 1.1f); says = "Hm. That one went beside it."; }
        }
    }

    private void finish() {
        phase = Phase.DONE;
        gp.playSE(SFX.DROP, 0.7f, 0.6f);
        games.add(ID, "played", 1);
        games.add(ID, "perfect", rules.perfect);
        if (rules.isFine() && fine != null && gp.player.exchange(piece, fine)) {
            games.add(ID, "fine", 1);
            games.wishes.won(ID);
            gp.playSE(SFX.VICTORY, 0.5f, 1.2f);
            says = rules.perfect == ForgeRules.BLOWS ? "Three perfect blows. I should be your pupil!" : "Look at that edge. A fine piece!";
        } else says = "Good, honest work. It will hold.";
    }

    @Override public void cancel() {
        if (phase != Phase.DONE && !leaving) { leaving = true; return; }
        games.end();
    }

    /** Back into the shop it came from. */
    @Override void over() { gp.ui.backToShop(rules.isDone() && rules.isFine() ? "A fine piece!" : ""); }

    // ── How it looks ─────────────────────────────────────────────────────────

    private GdxRenderer drawing;

    @Override public void draw(GdxRenderer g2) {
        drawing = g2;
        begin(g2);
        veil(g2);
        int x = (px.w - W) / 2, y = Math.max(4, (px.h - H) / 2);
        px.window(x, y, W, H);
        px.textCentered(px.fit(piece.name, W - 90), x, y + 8, W, T.gold());
        for (int i = 0; i < ForgeRules.BLOWS; i++) mark(x + W - 48 + i * 12, y + 6, i);

        int sx = x + 10, sy = y + 20;
        px.rect(sx - 1, sy - 1, SW + 2, SH + 2, T.ink());
        int shake = phase == Phase.BLOW && t >= FALL && t < FALL + 5 && blows[rules.blow] != ForgeRules.Blow.MISSED ? t % 2 : 0;
        scene(sx, sy + shake, sy);
        if (phase == Phase.DONE) result(x, sy + SH + 5);
        else heat(x + (W - ForgeRules.LENGTH) / 2, sy + SH + 10);

        String line = leaving ? "Stop now and it stays a normal one. Esc again to stop." : says;
        if (phase != Phase.DONE) {
            int ly = y + H - 35;
            px.textCentered(px.fit(line, W - 20), x, ly, W, leaving ? T.red() : T.text());
            if (isNew() && rules.blow == 0 && phase == Phase.AIM) { px.textCentered(rules()[0], x, ly + 11, W, T.dim()); px.textCentered(rules()[1], x, ly + 20, W, T.dim()); }
            else button("Strike", 0, x + W / 2 - 40, y + H - 22, 80, canStrike(), this::confirm);
        } else button("Take it", 0, x + W / 2 - 40, y + H - 22, 80, true, this::confirm);
        px.end();
    }

    /** One little lamp for each blow. */
    private void mark(int x, int y, int i) {
        ForgeRules.Blow b = blows[i];
        px.box(x, y, 10, 10, T.button(), b == null && i == rules.blow ? T.gold() : T.edgeLo());
        if (b == null) return;
        if (b == ForgeRules.Blow.MISSED) { px.rect(x + 3, y + 4, 4, 2, T.red()); return; }
        px.rect(x + 3, y + 3, 4, 4, EMBER);
        if (b == ForgeRules.Blow.PERFECT) { px.rect(x + 2, y + 2, 6, 6, T.gold()); px.rect(x + 4, y + 3, 2, 4, Color.WHITE); px.rect(x + 3, y + 4, 4, 2, Color.WHITE); }
    }

    private void scene(int x, int y, int top) {
        part(scene, 0, 0, SW, SH, x, top);
        part(fire, time / 9 % 6 * 96, 0, 96, SH, x + 2, top);
        for (int i = 0; i < 7; i++) {                                    // sparks out of the coals
            int age = (time + i * 23) % 80, turn = (time + i * 23) / 80;
            int ex = x + 28 + (turn * 31 + i * 17) % 46 + (int) Math.round(Math.sin(age / 9.0 + i) * 3), ey = top + 70 - age * 3 / 4;
            if (age < 66 && ey > top) px.rect(ex, ey, 1, age < 30 ? 2 : 1, age < 40 ? EMBER : IRON[3]);
        }
        int frame = phase == Phase.BLOW ? t < FALL ? t < 3 ? 1 : 2 : t < FALL + 4 ? 3 : t < FALL + 9 ? 4 : t < FALL + 16 ? 5 : 0 : phase == Phase.DONE ? 5 : canStrike() ? time / 20 % 2 : 0;
        part(smith, frame * 48, 0, 48, 42, x + 123, y + 12);
        if (anvil != null) px.image(anvil, x + 118, y + SH - anvil.getHeight() - 3, anvil.getWidth(), anvil.getHeight());
        int ix = x + 147, iy = y + 57;
        if (phase != Phase.DONE) {
            iron(piece, ix, iy, 1f - 0.12f * rules.blow);
            if (phase == Phase.BLOW && t >= FALL) sparks(ix, iy, t - FALL, blows[rules.blow]);
            return;
        }
        // cooled in water, and up where one can see it
        int up = Math.min(24, t), out = Math.max(0, Math.min(42, t * 2 - 20));    // beside the smith, not before the face
        Entity shown = rules.isFine() && fine != null ? fine : piece;
        if (t > 14 && rules.isFine()) rays(ix + out, iy - up);
        iron(shown, ix + out, iy - up, Math.max(0f, 0.6f - t * 0.03f));
        for (int i = 0; i < 9; i++) {
            int age = t - i * 2;
            if (age < 0 || age > 44) continue;
            drawing.setAlpha(0.55f * (1 - age / 45f));
            int s = 2 + age / 9;
            px.rect(ix - 20 + i * 5 + (int) Math.round(Math.sin(age / 7.0 + i) * 2), iy - age, s, s, STEAM);
            drawing.setAlpha(1f);
        }
        if (rules.isFine() && t > 20) px.star(ix + out + 10, iy - up - 16 - (time / 16 % 2));
    }

    private void part(Sprite s, int fromX, int fromY, int w, int h, int x, int y) {
        if (s != null) drawing.drawImage(s, x * px.p, y * px.p, (x + w) * px.p, (y + h) * px.p, fromX, fromY, fromX + w, fromY + h);
    }

    /** The piece lying there, glowing as much as it is hot (0 to 1). */
    private void iron(Entity e, int x, int y, float hot) {
        float beat = 0.9f + 0.1f * (float) Math.sin(time * 0.15);
        if (hot > 0) {
            drawing.setBlendMode(GdxRenderer.BLEND_ADDITIVE);
            for (int r = 3; r > 0; r--) {
                drawing.setAlpha(0.07f * hot * beat);
                px.rect(x - 14 - r * 3, y - 2 - r * 2, 28 + r * 6, 4 + r * 4, HOT);
                px.rect(x - 11 - r * 3, y - 4 - r * 2, 22 + r * 6, 8 + r * 4, HOT);
            }
            drawing.setAlpha(1f);
            drawing.setBlendMode(GdxRenderer.BLEND_NORMAL);
        }
        GroundItem.drawHot(drawing, e, x * px.p, y * px.p, isShield() ? -45 : 0, px.p, HOT, WHITE_HOT, hot * beat);
    }

    private void sparks(int x, int y, int age, ForgeRules.Blow b) {
        if (b == ForgeRules.Blow.MISSED) {
            if (age < 14) for (int i = 0; i < 5; i++) px.rect(x - 8 + i * 4, y - 2 - age / 3 * (i % 2 + 1), 2, 2, T.edgeLo());
            return;
        }
        int n = b == ForgeRules.Blow.PERFECT ? 26 : 14;
        if (age < 3) { px.rect(x - 7, y - 1, 14, 2, Color.WHITE); px.rect(x - 1, y - 7, 2, 14, Color.WHITE); }
        for (int i = 0; i < n; i++) {
            double a = -Math.PI * (0.08 + 0.84 * ((i * 7) % n) / n), v = 1.4 + (i * 13 % 10) * 0.16;
            int dx = (int) Math.round(Math.cos(a) * v * age), dy = (int) Math.round(Math.sin(a) * v * age + age * age * 0.055);
            if (dy > 40 || age > 20 + i % 14 || y + dy < 0) continue;
            px.rect(x + dx, y + dy, age < 8 ? 2 : 1, 1, age < 6 ? Color.WHITE : age < 16 ? T.gold() : EMBER);
        }
        if (b == ForgeRules.Blow.PERFECT && age < 34) px.textCentered("Perfect!", x - 40, y - 46 - age / 5, 80, T.gold());
    }

    private void rays(int x, int y) {
        drawing.setAlpha(0.35f);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + time * 0.012;
            for (int r = 14; r < 32; r += 3) px.rect(x + (int) Math.round(Math.cos(a) * r), y + (int) Math.round(Math.sin(a) * r), 2, 2, T.gold());
        }
        drawing.setAlpha(1f);
    }

    /** The bar is iron from the fire: dark where it is too cold, bright where it wants to be hit. */
    private void heat(int x, int y) {
        px.box(x - 4, y - 3, ForgeRules.LENGTH + 8, 14, T.button(), T.edge());
        float half = rules.width() / 2;
        for (int i = 0; i < ForgeRules.LENGTH; i += 2) {
            float off = Math.abs(i + 1 - rules.field);
            int k = off <= 3.5f ? 5 : off <= half ? 4 : off < half + 6 ? 2 : off < half + 26 ? 1 : 0;
            px.rect(x + i, y, 2, 8, IRON[k]);
            if (k == 4) px.rect(x + i, y, 2, 2, IRON[5]);
            else if (k < 4) px.rect(x + i, y + 6, 2, 2, IRON[Math.max(0, k - 1)]);
        }
        int at = x + Math.round(rules.at), down = phase == Phase.BLOW ? Math.min(5, t) : 0;
        px.rect(at - 1, y - 2, 3, 12, T.ink());
        px.rect(at, y - 1, 1, 10, Color.WHITE);
        if (hammer != null) px.image(hammer, at - 9, y - 27 + down, 16, 24);
    }

    private void result(int x, int y) {
        boolean good = rules.isFine() && fine != null;
        Entity e = good ? fine : piece;
        px.textCentered(good ? e.name + "!" : e.name, x, y + 2, W, good ? T.gold() : T.text());
        String what = isShield() ? "Defense " + e.defenseValue : "Attack " + e.attackValue;
        px.textCentered(good ? what + " (+1)" : what, x, y + 13, W, good ? T.gold() : T.dim());
        px.textCentered(px.fit(good || fine == null ? says : "Not a fine one yet. Try again for " + again + " coins.", W - 20), x, y + 26, W, T.text());
    }
}
