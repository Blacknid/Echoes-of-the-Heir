package tile;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/** One of five pieces of this map's torn painting, see map.Secrets. Walk over it to take it. */
public class IT_PaintingPiece extends interactiveTile {

    private static final Color GLINT = new Color(255, 244, 200);
    private final int number;

    public IT_PaintingPiece(GamePanel gp, int col, int row, int number) {
        super(gp, col, row);
        this.number = number;
    }

    private boolean isTaken() { return gp.eHandler.isMarked("piece_" + number); }

    public void tick() {
        if (isTaken()) return;
        Rect a = gp.player.solidArea;
        int ts = gp.tileSize, x = gp.player.worldX + a.x - worldX, y = gp.player.worldY + a.y - worldY;
        if (x < ts * 3 / 4 && x + a.width > ts / 4 && y < ts * 3 / 4 && y + a.height > ts / 4) gp.eHandler.secrets.collectPiece(number);
    }

    /** How far above the ground it floats, in art pixels. */
    private int lift() { return (int) Math.round(1.5 + 1.5 * Math.sin((gp.ticks() + number * 37) / 18.0)); }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, 0) || isTaken()) return;
        entity.GroundShadow.oval(g2, worldX - gp.viewLeft() + gp.tileSize / 2, worldY - gp.viewTop() + gp.tileSize * 3 / 4 + 4, 12, lift() * 5, 2, 1f);
    }

    @Override
    public void draw(GdxRenderer g2) {
        Sprite s = SecretArt.anywhere("piece");
        if (s == null || !gp.isEntityInViewport(this, 0) || isTaken() && !gp.mapEditor.isActive()) return;
        int ts = gp.tileSize, t = gp.ticks() + number * 37, x = worldX - gp.viewLeft() + ts / 4, y = worldY - gp.viewTop() + ts / 4;
        y -= 2 * lift();
        g2.drawImage(s, x, y, 32, 32);
        int shine = t % 130, reach = (shine < 8 ? shine : 16 - shine) / 3 * 2; // a short glint now and then
        if (shine >= 16) return;
        g2.setColor(GLINT);
        g2.fillRect(x + 22 - reach, y + 6, 2 + reach * 2, 2);
        g2.fillRect(x + 22, y + 6 - reach, 2, 2 + reach * 2);
    }

    @Override public Sprite portraitSprite() { return SecretArt.anywhere("piece"); }
}
