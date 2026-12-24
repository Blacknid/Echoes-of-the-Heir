package tile;

/** What sends its signal as long as something acts on it: a plate with a weight, a crystal in the light. All with the same signal belong together. */
public interface Presses {
    String signal();
    boolean isDown();
    /** 0: for good; -1: only meanwhile; else so many seconds longer. */
    int stays();
}
