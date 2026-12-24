package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A vine that hangs from above, one to five tiles long. It sways in the wind and when somebody goes through it. With berries it
 * gives light; who picks them shines for a minute. They grow again.
 */
public final class IT_Vine extends interactiveTile {

    public static final int MOST = 5, SHINES = 60 * 60, GROWS = 3 * 60 * 60; // ticks
    private static final int ART = 16, SLICE = 4;                  // rows that sway together
    private static final int[][] BERRIES = { { 9, 1 }, { 22, -5 }, { 37, 2 }, { 53, -4 } }; // rows above the tip, and how far beside it
    static final Color GLOW = new Color(255, 196, 96);

    private static Sprite[] art, berry;

    private final int len, look;
    public final boolean berries;
    private float sway, speed;                                    // art pixels at the tip

    public IT_Vine(GamePanel gp, int col, int row, int len, boolean berries) {
        super(gp, col, row);
        this.len = Math.max(1, Math.min(MOST, len));
        this.berries = berries;
        look = Math.floorMod(col * 7 + row * 5, 3);
        name = "Glow berries";
        verb = "Pick";
        interactRange = gp.tileSize;
        collision = false;
        solidArea.setBounds(gp.tileSize / 8, 0, gp.tileSize * 3 / 4, this.len * gp.tileSize);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = 0;
        depthSortYOffset = this.len * gp.tileSize;                // over who walks through it
    }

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

    @Override public void onAttackHit(Entity player) {
        push(gp.player.getCenterX() < worldX + gp.tileSize / 2 ? 1.6f : -1.6f);
        gp.playSE(SFX.RUSTLE_LEAVES, 0.4f, 1.2f);
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private int px() { return gp.tileSize / ART; }
    private int bottom() { return worldY + len * gp.tileSize; }

    private static void load() {
        if (art != null) return;
        Sprite s = SecretArt.anywhere("vine"), b = SecretArt.anywhere("vine_berry");
        if (s == null || b == null) return;
        art = new Sprite[3];
        for (int i = 0; i < 3; i++) art[i] = s.getSubimage(i * ART, 0, ART, MOST * ART);
        berry = new Sprite[] { b.getSubimage(0, 0, 7, 7), b.getSubimage(7, 0, 7, 7) };
    }

    /** How far this row hangs aside, in art pixels: the tip the most. */
    private int aside(int row) {
        float t = row / (float) (len * ART);
        return Math.round(sway * t * t);
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, len * gp.tileSize)) return;
        load();
        if (art == null) return;
        int p = px(), x = worldX - gp.viewLeft(), y = worldY - gp.viewTop(), rows = len * ART, skip = MOST * ART - rows;
        Rect body = new Rect(gp.player.worldX + 12, gp.player.worldY, gp.tileSize - 24, gp.tileSize);
        float seen = gp.gameState == GamePanel.playState && body.intersects(artBounds()) ? 0.72f : 1f;
        g2.setAlpha(seen);
        for (int r = 0; r < rows; r += SLICE) g2.drawImageRows(art[look], skip + r, SLICE, x + aside(r) * p, y + r * p, ART * p, SLICE * p, null, 1f);
        g2.setAlpha(1f);
        if (!berries) return;
        boolean ripe = isRipe() || gp.mapEditor.isActive();
        for (int[] b : BERRIES) if (b[0] < rows - 4) {
            int r = rows - b[0];
            g2.drawImage(berry[ripe ? 0 : 1], x + (ART / 2 + b[1] - 1 + aside(r)) * p, y + (r - 3) * p, 7 * p, 7 * p);
        }
    }

    public void addLight(environment.Lightning l) {
        if (!isRipe() || !gp.isEntityInViewport(this, gp.tileSize * 3)) return;
        int high = Math.min(len * ART / 2, 22) * px();
        l.addLight(worldX + gp.tileSize / 2 + aside(len * ART) * px(), bottom() - high, gp.tileSize * 5 / 2, GLOW, 0.42f + 0.05f * (float) Math.sin(gp.ticks() / 31.0 + worldX));
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, gp.tileSize, len * gp.tileSize); }

    @Override
    public Sprite portraitSprite() {
        load();
        return art == null ? null : berries ? berry[0] : art[2].getSubimage(0, (MOST - 2) * ART, ART, 2 * ART);
    }
}
