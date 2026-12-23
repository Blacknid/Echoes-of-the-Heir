package ui;

import entity.Entity;
import entity.Player;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;

/** The character sheet beside the inventory. All sizes are in art pixels, see {@link PixelUi}. */
final class PixelCharacter {

    private static final PixelUi.Theme T = PixelUi.WOOD;

    private final GamePanel gp;
    private final PixelUi px = new PixelUi(T);

    PixelCharacter(GamePanel gp) { this.gp = gp; }

    void draw(GdxRenderer g2, int tick) {
        px.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        Player me = gp.player;
        int x = 6, y = 4, w = 144, h = Math.min(232, px.h - 8);
        int left = x + 8, inner = w - 16, half = inner / 2;
        px.window(x, y, w, h);
        px.textCentered("Character", x, y + 8, w, T.gold());
        px.rect(left, y + 18, inner, 1, T.edgeLo());

        int cy = y + 22;
        px.box(left, cy, 36, 36, T.button(), T.edge());
        Sprite face = me.getIdleFrame(Entity.DIR_DOWN, tick / 12 % 6 + 1);
        if (face != null) px.image(face, left + 2, cy + 2, 32, 32);
        px.text("Level " + me.level, left + 41, cy + 2, T.gold());
        gauge("hud/heart", left + 41, cy + 13, inner - 41, me.life, me.maxLife, PixelHud.LIFE);
        gauge("hud/mana", left + 41, cy + 25, inner - 41, me.mana, me.maxMana, PixelHud.MANA);
        cy += 40;
        gauge("hud/xp", left, cy, inner, me.exp, me.nextLevelExp, PixelHud.XP);

        cy = header("Stats", left, cy + 14, inner);
        String[] stats = { "Strength", "Dexterity", "Attack", "Defense", "Speed", "Skill points" };
        int[] values = { me.strenght, me.dexterity, me.attack, me.defense, me.speed, me.skillPoints };
        for (int i = 0; i < stats.length; i++) row(stats[i], values[i], left, cy + i * 10, inner - 28);
        equipped(me.currentWeapon, left + inner - 21, cy + 2);
        equipped(me.currentShield, left + inner - 21, cy + 26);
        cy += stats.length * 10 + 3;

        cy = header("Items", left, cy, inner);
        row("Coins", me.coin, left, cy, half - 5);
        row("Keys", me.hasKey, left + half + 5, cy, half - 5);
        row("Gems", me.hasGem, left, cy + 10, half - 5);
        row("Relics", me.hasArtefact, left + half + 5, cy + 10, half - 5);
        cy += 23;

        cy = header("Abilities", left, cy, inner);
        ability("Dash", me.dashUnlocked, left, cy);
        ability("Shockwave", me.shockwaveUnlocked, left + half, cy);
        ability("Void Snare", me.voidSnareUnlocked, left, cy + 10);
        ability("Frost Nova", me.frostNovaUnlocked, left + half, cy + 10);
        ability("Overdrive", me.overdriveUnlocked, left, cy + 20);
        px.end();
    }

    private int header(String label, int x, int y, int w) {
        px.text(label, x, y, T.gold());
        int from = px.textWidth(label) + 4;
        px.rect(x + from, y + 4, w - from, 1, T.edgeLo());
        return y + 11;
    }

    private void row(String label, int value, int x, int y, int w) {
        String v = String.valueOf(value);
        px.text(label, x, y, T.dim());
        px.text(v, x + w - px.textWidth(v), y, T.text());
    }

    private void gauge(String icon, int x, int y, int w, int now, int max, Color c) {
        String v = now + "/" + max;
        int vw = Math.max(20, px.textWidth(v) + 2);
        float part = max > 0 ? now / (float) max : 0;
        px.icon(icon, x, y);
        px.bar(x + 11, y + 1, w - 11 - vw, 7, part, part, max, c);
        px.text(v, x + w - px.textWidth(v), y + 1, T.text());
    }

    private void ability(String name, boolean known, int x, int y) {
        px.rect(x, y + 2, 4, 4, T.ink());
        px.rect(x + 1, y + 3, 2, 2, known ? T.gold() : T.edgeLo());
        px.text(name, x + 7, y, known ? T.text() : T.edge());
    }

    /** The weapon or shield in use; an empty slot when nothing is. */
    private void equipped(Entity item, int x, int y) {
        px.box(x, y, 20, 20, T.button(), T.edgeLo());
        if (item != null && item.down1 != null) px.image(item.down1, x + 2, y + 2, 16, 16);
        px.fine(item, x + 2, y + 2);
    }
}
