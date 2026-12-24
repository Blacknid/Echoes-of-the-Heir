package tile;

import gfx.GdxRenderer;

import entity.Entity;
import main.GamePanel;

public class interactiveTile extends Entity {

    GamePanel gp;
    public boolean destructible = false;
    public boolean openable = false;
    /** Which of SecretArt.PLACES it looks like; empty: as the map. */
    public String style = "";

    public interactiveTile(GamePanel gp, int col, int row) {
        super(gp);
        this.gp = gp;
        this.worldX = gp.tileSize * col;
        this.worldY = gp.tileSize * row;
        
        // DEFAULT HITBOX: 48x48 centered on tile, scales with tileSize
        solidArea.x      = gp.tileSize / 8;       // 8 at 64px tile
        solidArea.y      = gp.tileSize / 8;
        solidArea.width  = gp.tileSize * 3 / 4;   // 48 at 64px tile
        solidArea.height = gp.tileSize * 3 / 4;
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    /** It can be used now, from interactRange away. */
    public boolean isUsable() { return false; }
    /** The signal it sends or waits for, or null. */
    public String signal() { return null; }
    /** Its signal does not count any more: as it was in the beginning. */
    public void unsolved() { }

    // By default, no weapon destroys it
    public boolean isCorrectItem(Entity entity) {
        return false;
    }

    // Called whenever the player's attack cone hits this tile, regardless of destructible/invincible.
    // Non-destructible tiles that react to being struck (e.g. IT_Lever) override this instead of
    // going through the destroy-on-hit path.
    public void onAttackHit(Entity player) {
    }

    public void update() {
        if (invincible) {
            invincibleCounter++;
            if (invincibleCounter > 20) {
                invincible = false;
                invincibleCounter = 0;
            }
        }
    }

    /** What lies flat on the ground is drawn here: below all shadows and everybody who walks over it. */
    public void drawFlat(GdxRenderer g2) { }

    public void draw(GdxRenderer g2) {
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + gp.tileSize > gp.getCamWorldX() - gp.player.screenX &&
            worldX - gp.tileSize < gp.getCamWorldX() + (gp.screenWidth - gp.player.screenX) &&
            worldY + gp.tileSize > gp.getCamWorldY() - gp.player.screenY &&
            worldY - gp.tileSize < gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) {

            g2.drawImage(down1, screenX, screenY, gp.tileSize, gp.tileSize);
        }
    }

    @Override public gfx.geom.Rect artBounds() { return new gfx.geom.Rect(worldX, worldY, gp.tileSize, gp.tileSize); }
}