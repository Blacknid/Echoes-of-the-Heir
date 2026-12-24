package tile;

import main.GamePanel;

/**
 * Where things high above the ground are seen. They are closer to the eye than the ground below them, so they lean outwards from the
 * middle of the screen, the more the higher they are, and move a little faster than the ground when one walks by.
 */
final class Overhead {

    private static final double LEAN = 1 / 5200.0;

    private Overhead() { }

    /**
     * World pixels to the side, always even ones: half an art pixel is not seen, but a whole one makes it jerk.
     * @param x    where it is over the ground
     * @param high world pixels above the ground
     */
    static int aside(GamePanel gp, int x, int high) {
        double middle = gp.viewLeft() + gp.screenWidth / (2.0 * gp.viewZoom);
        return 2 * (int) Math.round((x - middle) * high * LEAN / 2);
    }
}
