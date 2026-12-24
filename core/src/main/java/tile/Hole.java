package tile;

import gfx.geom.Rect;

/** A way through a wall that leads to another place: one that was broken into it, or one behind a waterfall. */
public interface Hole {
    /** One can go in now and gets somewhere else. */
    boolean leadsAway();
    /** The free way through the wall. */
    Rect way();
    /** Who is in here goes to the other place. */
    Rect mouth();
    /** Where the wall it is in ends, in world pixels. */
    int bottom();
    /** Who goes in is hidden by it. */
    default boolean covers() { return false; }
    String map();
    /** The arrival spot there, or empty. */
    String spot();
    int col();
    int row();
}
