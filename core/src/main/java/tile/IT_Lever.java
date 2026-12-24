package tile;

import entity.Entity;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;

/**
 * Wall lever, sliced from a single 5-frame strip (Lever.png): frame 0 is the resting/off pose,
 * frame 4 fully pulled/on. Hitting it with an attack toggles it and opens/closes every IT_Gate
 * sharing its "targetId". Levers with the same "puzzle" have to be pulled in their "order" (1, 2, 3); that
 * raises a mark with the name of the puzzle, see EventHandler.mark.
 */
public class IT_Lever extends interactiveTile {

    private static final String SHEET_PATH = "/res/tiles/DUNGEON/Lever.png";
    private static final int FRAME_COUNT = 5;
    private static final int TICKS_PER_FRAME = 4;
    private static final int RETRIGGER_COOLDOWN = 20;

    private static Sprite[] frames;
    private static boolean loadAttempted = false;

    private final String targetId;
    public final String puzzle;
    public final int order;

    private int frameIndex = 0;
    private int frameTicks = 0;
    private boolean pulling = false;
    private boolean on = false;
    private int cooldown = 0;

    public IT_Lever(GamePanel gp, int col, int row, String targetId, String puzzle, int order) {
        super(gp, col, row);
        this.targetId = targetId;
        this.puzzle = puzzle;
        this.order = order;
        loadFramesIfNeeded();
    }

    private static void loadFramesIfNeeded() {
        if (loadAttempted) return;
        loadAttempted = true;
        Sprite sheet = ResourceCache.loadImageIfPresent(SHEET_PATH);
        if (sheet == null) return;
        int frameW = sheet.getWidth() / FRAME_COUNT;
        frames = new Sprite[FRAME_COUNT];
        for (int i = 0; i < FRAME_COUNT; i++) {
            frames[i] = sheet.getSubimage(i * frameW, 0, frameW, sheet.getHeight());
        }
    }

    @Override
    public void update() {
        super.update();
        if (cooldown > 0) cooldown--;
        if (!puzzle.isEmpty() && !on && !pulling && gp.eHandler.isMarked(puzzle)) { // solved before the game was saved
            on = true;
            frameIndex = FRAME_COUNT - 1;
        }

        if (pulling) {
            frameTicks++;
            if (frameTicks >= TICKS_PER_FRAME) {
                frameTicks = 0;
                if (on) {
                    frameIndex++;
                    if (frameIndex >= FRAME_COUNT - 1) { frameIndex = FRAME_COUNT - 1; pulling = false; }
                } else {
                    frameIndex--;
                    if (frameIndex <= 0) { frameIndex = 0; pulling = false; }
                }
            }
        }
    }

    @Override
    public void onAttackHit(Entity player) {
        if (cooldown > 0 || pulling || !puzzle.isEmpty() && on) return;
        if (gp.keyHints != null) gp.keyHints.did("lever");
        gp.playSE(audio.SFX.METAL, 0.8f, 1.3f);
        turn(!on);
        if (!puzzle.isEmpty() && !gp.eHandler.leverPulled(this)) release();

        for (int i = 0; i < gp.iTile.length; i++) {
            if (gp.iTile[i] instanceof IT_Gate gate && gate.gateId.equals(targetId)) {
                if (on) gate.open(); else gate.close();
            }
        }
    }

    private void turn(boolean down) {
        on = down;
        pulling = true;
        frameTicks = 0;
        cooldown = RETRIGGER_COOLDOWN;
    }

    public boolean isDown() { return on; }

    /** Up again, without anybody seeing it. */
    public void reset() {
        on = pulling = false;
        frameIndex = 0;
    }

    @Override public String signal() { return puzzle; }
    @Override public void unsolved() { reset(); }

    /** Back up, after a mistake. */
    public void release() { if (on) turn(false); }

    @Override
    public void draw(GdxRenderer g2) {
        if (frames == null || offscreen()) return;
        Sprite sprite = frames[frameIndex];
        if (sprite == null) return;
        g2.drawImage(sprite, screenX(), screenY(), gp.tileSize, gp.tileSize);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (!offscreen()) entity.GroundShadow.oval(g2, screenX() + 40, screenY() + gp.tileSize - 6, 14, 0, 2, 1f);
    }

    @Override public Sprite portraitSprite() { return frames == null ? null : frames[0]; }

    private int screenX() { return worldX - gp.getCamWorldX() + gp.player.screenX; }
    private int screenY() { return worldY - gp.getCamWorldY() + gp.player.screenY; }

    private boolean offscreen() {
        return worldX + gp.tileSize <= gp.getCamWorldX() - gp.player.screenX ||
               worldX - gp.tileSize >= gp.getCamWorldX() + (gp.screenWidth - gp.player.screenX) ||
               worldY + gp.tileSize <= gp.getCamWorldY() - gp.player.screenY ||
               worldY - gp.tileSize >= gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY);
    }
}
