package tile;

import main.GamePanel;

/** The two blades of the first maps (Tiled type "IT_Grass"): a plant like the others, see {@link Plants}. */
public class IT_Grass extends IT_GrassPatch {
    public IT_Grass(GamePanel gp, int col, int row) { super(gp, col, row, "blades"); }
}
