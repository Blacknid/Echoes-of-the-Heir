package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import entity.PieceArt;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A piece of wall with cracks in it, which a spin or a dash attack breaks for good. It looks like the wall beside it: it
 * shows the same tiles. Paint the floor of the hidden way first and put this on it; the red walls below need not be removed.
 */
public class IT_CrackedWall extends interactiveTile {

    private final int w, h;
    private final boolean rock;
    private final String signal;
    private int[][][] like;                 // for each of its tiles the cell of the wall beside it that it looks like, or null
    private int shakes;

    public IT_CrackedWall(GamePanel gp, int worldX, int worldY, int w, int h, boolean rock, String signal) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.w = w;
        this.h = h;
        this.rock = rock;
        this.signal = signal;
        solidArea.setBounds(0, 0, w, h);
        solidAreaDefaultX = solidAreaDefaultY = 0;
        setHurtRect(0, 0, w, h);
        depthSortYOffset = h - gp.tileSize;
        collision = true;
    }

    private String mark() { return "cracked" + worldX / gp.tileSize + "_" + worldY / gp.tileSize; }
    public boolean isBroken() { return gp.eHandler.isMarked(mark()); }

    @Override
    public void update() {
        super.update();
        if (shakes > 0) shakes--;
        collision = !isBroken();
    }

    @Override
    public void onAttackHit(Entity player) {
        if (isBroken()) return;
        int ts = gp.tileSize;
        if (!gp.player.breaksWalls()) {     // a hint: something trickles out of it
            shakes = 8;
            Bits.dust(gp, worldX + w / 2.0, worldY + h - 6, 4);
            return;
        }
        gp.eHandler.mark(mark());
        collision = false;
        Sprite s = SecretArt.frame(gp, style, "rock", 1, 0);
        for (int y = 0; y < h && s != null; y += ts) {
            for (int x = 0; x < w; x += ts) Bits.breakUp(gp, SecretArt.folder(gp, style) + "rock.png", s, PieceArt.Kind.CLAY, worldX + x + ts / 2, worldY + y + ts, ts, ts, 2);
        }
        gp.playSE(SFX.BREAK_CLAY, 1f, 0.6f);
        gp.playSE(SFX.THUD, 0.9f, 0.8f);
        gp.screenShake.shakeMedium();
        gp.eHandler.secrets.found();
        gp.eHandler.secrets.send(signal);
    }

    // ── Looking like the wall ────────────────────────────────────────────────

    private boolean isWall(int col, int row) {
        int ts = gp.tileSize;
        return col >= 0 && row >= 0 && col < gp.tileM.currentMapCols && row < gp.tileM.currentMapRows
            && gp.cChecker.hitsWall(new Rect(col * ts + ts / 4, row * ts + ts / 4, ts / 2, ts / 2));
    }

    private void findLook() {
        int ts = gp.tileSize, c0 = worldX / ts, r0 = worldY / ts, cols = Math.max(1, w / ts), rows = Math.max(1, h / ts);
        like = new int[cols][rows][];
        if (rock) return;
        for (int c = 0; c < cols; c++) {
            for (int r = 0; r < rows; r++) {
                int near = c * 2 < cols ? c0 - 1 : c0 + cols, other = c * 2 < cols ? c0 + cols : c0 - 1;
                int[][] beside = { { near, r0 + r }, { other, r0 + r }, { c0 + c, r0 - 1 }, { c0 + c, r0 + rows } };
                for (int[] b : beside) if (like[c][r] == null && isWall(b[0], b[1])) like[c][r] = b;
            }
        }
    }

    @Override
    public void draw(GdxRenderer g2) {
        boolean plan = gp.mapEditor.isActive();
        if (isBroken() && !plan) return;
        int ts = gp.tileSize, x0 = worldX - gp.viewLeft() + (shakes > 0 ? shakes / 2 % 2 * 4 - 2 : 0), y0 = worldY - gp.viewTop();
        if (like == null || plan) findLook(); // the walls may change meanwhile
        Sprite cracks = SecretArt.frame(gp, style, "cracks", 1, 0), stone = SecretArt.frame(gp, style, "rock", 1, 0);
        for (int c = 0; c < like.length; c++) {
            for (int r = 0; r < like[c].length; r++) {
                int x = x0 + c * ts, y = y0 + r * ts;
                if (like[c][r] != null) drawTiles(g2, like[c][r][0], like[c][r][1], x, y);
                else if (stone != null) g2.drawImage(stone, x, y, ts, ts);
                if (cracks != null) g2.drawImage(cracks, x, y, ts, ts);
            }
        }
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (!rock || isBroken()) return;
        entity.GroundShadow.box(g2, worldX - gp.viewLeft(), worldY - gp.viewTop() + h, w / 2, 2);
    }

    private void drawTiles(GdxRenderer g2, int col, int row, int x, int y) {
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            Tile t = gp.tileM.getTileByGID(gp.tileM.mapLayers.get(l)[col][row]);
            if (t == null || t.image == null) continue;
            long raw = gp.tileM.getRawGid(l, col, row);
            if ((raw & TileManager.GID_FLIP_ALL) == 0) g2.drawImage(t.image, x, y - t.drawOffsetY);
            else g2.drawTileFlipped(t.image, x, y - t.drawOffsetY, t.image.getWidth(), t.image.getHeight(),
                (raw & TileManager.GID_FLIP_H) != 0, (raw & TileManager.GID_FLIP_V) != 0, (raw & TileManager.GID_FLIP_D) != 0);
        }
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "rock", 1, 0); }
}
