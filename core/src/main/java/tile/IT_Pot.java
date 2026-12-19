package tile;

import main.GamePanel;

/** A vase that sometimes has a heart in it, see Player.damageInteractiveTile. */
public class IT_Pot extends Breakable {

    public IT_Pot(GamePanel gp, int col, int row) {
        super(gp, col, row, "small_brown_vase");
        centerOnTile();
    }
}
