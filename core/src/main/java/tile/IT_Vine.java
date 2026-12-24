package tile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * What hangs from the roof of a cave, one to five tiles long: a vine, roots, a beard of moss, a spike of stone or a giant blossom.
 * Its upper end is far above the ground, see {@link Overhead}. It sways in the wind and when somebody goes through it. With berries
 * it gives light; who picks them shines for a minute. They grow again.
 */
public final class IT_Vine extends interactiveTile {

    /** The first is the usual one. Their pictures are secrets/vine.png and secrets/vine_(look).png. */
    public static final List<String> LOOKS = List.of("vine", "roots", "moss", "spike", "blossom");
    public static final int MOST = 5, SHINES = 60 * 60, GROWS = 3 * 60 * 60; // ticks
    private static final int ART = 16, SLICE = 4;                  // rows that sway together
    private static final int WIDE = 40, KNOT = 22, KINDS = 3;      // of a picture in art pixels; it hangs from a crown of dark leaves above its first tile
    private static final int[][] BERRIES = { { 8, 0 }, { 20, -5 }, { 34, 4 }, { 50, -5 } }; // rows above the tip, and how far beside it
    static final Color GLOW = new Color(255, 196, 96);
    private static final Color POLLEN = new Color(255, 226, 150), BLOSSOM = new Color(255, 178, 160), DROP = new Color(143, 210, 180);

    private static final Map<String, Sprite> ART_OF = new HashMap<>();
    private static Sprite[] berry;

    private final int len, kind;
    private final String look;
    public final boolean berries;
    private float sway, speed;                                    // art pixels at the tip

    public IT_Vine(GamePanel gp, int col, int row, int len, boolean berries, String look) {
        super(gp, col, row);
        this.len = Math.max(1, Math.min(MOST, len));
        this.look = LOOKS.contains(look) ? look : LOOKS.get(0);
        this.berries = berries && canBear(this.look);
        kind = Math.floorMod(col * 7 + row * 5, KINDS);
        name = "Glow berries";
        verb = "Pick";
        interactRange = gp.tileSize;
        collision = false;
        solidArea.setBounds(gp.tileSize / 8, 0, gp.tileSize * 3 / 4, this.len * gp.tileSize);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = 0;
        depthSortYOffset = this.len * gp.tileSize + above();      // over who walks through it
    }

    public static boolean canBear(String look) { return !look.equals("spike") && !look.equals("blossom"); }

    /** World pixels between its tip and the ground. */
    private int above() { return gp.tileSize * 3 / 4; }

    @Override public boolean isRooted() { return true; }

    // ── Berries ──────────────────────────────────────────────────────────────

    public boolean isRipe() { return berries && gp.eHandler.secrets.isGrown(key()); }
    private String key() { return gp.mapManager.currentMapId + "#vine" + worldX / gp.tileSize + "_" + worldY / gp.tileSize; }
    @Override public boolean isUsable() { return isRipe(); }

    @Override
    public void interact() {
        if (!isRipe()) return;
        gp.nearbyInteractable = null;
        gp.eHandler.secrets.picked(key(), GROWS);
        entity.Player p = gp.player;
        p.shinesUntil = gp.ticks() + SHINES;
        if (p.life < p.maxLife) p.life++;
        gp.ui.news.over("hud/heart", "+1", new Color(255, 170, 150));
        gp.playSE(SFX.GOT_GEM, 0.5f, 1.5f);
        push(p.getCenterX() < worldX + gp.tileSize / 2 ? 1.6f : -1.6f);
        Bits.glints(gp, worldX + gp.tileSize / 2, bottom() - 9 * px(), GLOW, 10);
    }

    // ── Swaying ──────────────────────────────────────────────────────────────

    private void push(float by) { speed = Math.max(-1.6f, Math.min(1.6f, speed + by)); }

    @Override
    public void update() {
        super.update();
        if (look.equals("spike")) {
            if (drop() == FALLS && gp.isEntityInViewport(this, gp.tileSize)) Bits.ring(gp, worldX + gp.tileSize / 2, bottom() + above(), 16);
            return;
        }
        float wind = gp.weather.leanPlants(worldX, worldY);
        speed += (wind * 3f + 0.5f * (float) Math.sin(gp.ticks() * 0.03 + worldX * 0.7) - sway) * 0.012f;
        speed *= 0.965f;
        sway = Math.max(-7f, Math.min(7f, sway + speed));
        int x = worldX + gp.tileSize / 2;
        for (Plants.Feet f : Plants.walkers(gp)) {                 // their heads and shoulders touch it
            Rect at = f.at();
            int mid = at.x + at.width / 2, foot = at.y + at.height;
            if (Math.abs(mid - x) < gp.tileSize * 5 / 8 && foot > worldY + gp.tileSize / 2 && foot - gp.tileSize < bottom() && Math.abs(f.vx()) + Math.abs(f.vy()) > 0.5)
                push((float) Math.signum(f.vx() == 0 ? mid - x : f.vx()) * 0.14f);
        }
    }

    /** Water drips from the stone: ticks since it let go of the last drop. */
    private int drop() { return Math.floorMod(gp.ticks() + worldX * 3 + worldY, 230 + kind * 41); }
    private static final int FALLS = 18;

    @Override public void onAttackHit(Entity player) {
        push(gp.player.getCenterX() < worldX + gp.tileSize / 2 ? 1.6f : -1.6f);
        gp.playSE(SFX.RUSTLE_LEAVES, 0.4f, 1.2f);
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private int px() { return gp.tileSize / ART; }
    private int bottom() { return worldY + len * gp.tileSize; }

    private Sprite art() {
        return ART_OF.computeIfAbsent(look + len + "_" + kind, k -> {
            Sprite all = SecretArt.anywhere(look.equals(LOOKS.get(0)) ? "vine" : "vine_" + look);
            int y = 0;
            for (int l = 1; l < len; l++) y += KNOT + l * ART;
            return all == null || all.getHeight() < y + KNOT + len * ART ? null : all.getSubimage(kind * WIDE, y, WIDE, KNOT + len * ART);
        });
    }

    private static Sprite berry(boolean ripe) {
        if (berry == null) {
            Sprite b = SecretArt.anywhere("vine_berry");
            if (b == null) return null;
            int w = b.getWidth() / 2;
            berry = new Sprite[] { b.getSubimage(0, 0, w, b.getHeight()), b.getSubimage(w, 0, w, b.getHeight()) };
        }
        return berry[ripe ? 0 : 1];
    }

    /** How far this row of the picture hangs aside, in world pixels: the tip sways the most, the top leans the most. */
    private int aside(int row) {
        int rows = KNOT + len * ART;
        float t = Math.max(0, row - KNOT) / (float) (len * ART);
        return Math.round(sway * t * t) * px() + Overhead.aside(gp, worldX + gp.tileSize / 2, (rows - row) * px() + above());
    }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = art();
        if (s == null || !gp.isEntityInViewport(this, (len + 2) * gp.tileSize)) return;
        int p = px(), x = worldX + gp.tileSize / 2 - WIDE / 2 * p - gp.viewLeft(), y = worldY - KNOT * p - gp.viewTop(), rows = KNOT + len * ART;
        Rect body = new Rect(gp.player.worldX + 12, gp.player.worldY, gp.tileSize - 24, gp.tileSize), feet = gp.player.ground();
        boolean before = feet.y + feet.height < bottom() + above() && body.intersects(artBounds());
        g2.setAlpha(gp.gameState == GamePanel.playState && before ? 0.72f : 1f);
        for (int r = 0; r < rows; r += SLICE) {
            int h = Math.min(SLICE, rows - r);
            g2.drawImageRows(s, r, h, x + aside(r), y + r * p, WIDE * p, h * p, null, 1f);
        }
        g2.setAlpha(1f);
        if (berries) {
            Sprite b = berry(isRipe() || gp.mapEditor.isActive());
            if (b != null) for (int[] at : BERRIES) if (at[0] < len * ART - 4) {
                int r = rows - at[0];
                g2.drawImage(b, x + (WIDE / 2 + at[1] - b.getWidth() / 2) * p + aside(r), y + (r - 3) * p, b.getWidth() * p, b.getHeight() * p);
            }
        }
        int mid = x + WIDE / 2 * p + aside(rows), tip = y + rows * p;
        if (look.equals("spike") && drop() < FALLS) g2.drawBlock(mid - p / 2, tip + above() * drop() * drop() / (FALLS * FALLS) / p * p, p, 2 * p, DROP);
        if (look.equals("blossom")) for (int i = 0; i < 7; i++) {  // pollen sinks from it to the ground
            float t = Math.floorMod(gp.ticks() + i * 61 + worldX, 320) / 320f;
            g2.setAlpha(Math.min(1f, 4f * Math.min(t, 1f - t)) * 0.8f);
            double way = 3 * p * Math.sin(i * 2.1 + gp.ticks() * 0.012 + i) + (i % 3 - 1) * 5 * p * t;
            g2.drawBlock(mid + Math.round((float) way / p) * p, tip - 2 * p + Math.round(t * (above() + 2 * p) / p) * p, p, p, POLLEN);
        }
        g2.setAlpha(1f);
    }

    /** So that one sees where it hangs. */
    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, (len + 1) * gp.tileSize)) return;
        int wide = switch (look) { case "blossom" -> 22; case "moss" -> 19; case "spike" -> 13; default -> 16; };
        entity.GroundShadow.oval(g2, worldX + gp.tileSize / 2 - gp.viewLeft(), bottom() + above() - gp.viewTop(), wide, 8, px(), 1f);
    }

    public void addLight(environment.Lightning l) {
        boolean flower = look.equals("blossom");
        if (!flower && !isRipe() || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        int high = flower ? 8 * px() : Math.min(len * ART / 2, 22) * px();
        l.addLight(worldX + gp.tileSize / 2 + aside(KNOT + len * ART), bottom() - high, gp.tileSize * 5 / 2, flower ? BLOSSOM : GLOW, (flower ? 0.34f : 0.42f) + 0.05f * (float) Math.sin(gp.ticks() / 31.0 + worldX));
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, gp.tileSize, len * gp.tileSize); }

    /** For the menu of the editor: how it hangs, with the end of its knot. */

    @Override
    public Sprite portraitSprite() {
        Sprite s = art();
        return s == null ? null : s.getSubimage(0, KNOT - 8, WIDE, s.getHeight() - KNOT + 8);
    }
}
