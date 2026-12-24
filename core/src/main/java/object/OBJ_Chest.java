package object;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

import audio.SFX;
import entity.Entity;
import main.GamePanel;

public class OBJ_Chest extends Entity {

    // Requirement to open (empty string = no requirement)
    public String requiredItem = "";
    public boolean consumeItem = false;

    /** The signal that brings it here, see map.Secrets; empty if it is always here. */
    public String after = "";
    private static final int COMES = 34;
    private static final Color LIGHT = new Color(255, 236, 170);
    private int since = -1; // ticks since it came; -1 = not yet
    private boolean known;

    private boolean opening = false;
    private int openAnimFrame = 0;
    private int openAnimCounter = 0;
    private static final int OPEN_ANIM_SPEED = 8; // frames between each animation step
    private Sprite[] openFrames; // animation frames (loaded from spritesheet or built from 2 images)

    public OBJ_Chest(GamePanel gp) {
        super(gp);

        type = TYPE_OBSTACLE;
        name = "Chest";
        verb = "Open";
        collision = true;

        solidArea.x      = gp.tileSize / 8;          // 8 at 64px
        solidArea.y      = gp.tileSize * 3 / 16;     // 12 at 64px
        solidArea.width  = gp.tileSize * 3 / 4;      // 48 at 64px
        solidArea.height = gp.tileSize * 52 / 64;    // 52 at 64px
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;

        // Default 4-frame animation (closed -> opening -> opening -> opened)
        loadOpenAnimation("/res/objects/chests", 4);
        down1 = image;
    }

    /**
     * Load a multi-frame opening animation from a horizontal spritesheet, laid out left-to-right
     * with frameCount equal-width frames spanning the sheet's own native resolution (NOT assumed to
 * already be tileSize × tileSize, e.g. chests.png is 128x32 native = 32px/frame, regardless of
     * the current tileSize). Slicing must happen in native pixel space (getSubimage uses the sheet's
     * native rect), then each frame is scaled up to tileSize × tileSize for drawing. Loading the sheet
     * pre-scaled and slicing with tileSize-sized steps (the old code) reads out of the native bounds
     * once tileSize is bigger than a native frame, corrupting every frame after the first.
     */
    public void loadOpenAnimation(String sheetPath, int frameCount) {
        Sprite sheet = util.ResourceCache.loadImageIfPresent(sheetPath + ".png");
        if (sheet != null && frameCount > 1) {
            openFrames = new Sprite[frameCount];
            int fw = sheet.getWidth() / frameCount;
            int fh = sheet.getHeight();
            for (int i = 0; i < frameCount; i++) {
                openFrames[i] = sheet.getSubimage(i * fw, 0, fw, fh).withLogicalSize(gp.tileSize, gp.tileSize);
            }
            image  = openFrames[0];
            image1 = openFrames[frameCount - 1];
            down1  = image;
        }
    }

    /** Waits for its signal. The map editor shows it anyway. */
    public boolean isHidden() { return !after.isEmpty() && since < 0 && !gp.mapEditor.isActive(); }

    private String mark() { return "chest" + worldX / gp.tileSize + "_" + worldY / gp.tileSize; }

    /** Its signal does not count any more. */
    public void unsolved() { if (!after.isEmpty() && !opened) since = -1; }

    public void tickHidden() {
        boolean before = gp.eHandler.isMarked(mark());
        if (opened && !before) gp.eHandler.mark(mark());
        if (!known && !opened && before) {
            opened = true;
            loot = null;
            down1 = image1;
        }
        if (after.isEmpty()) {
            known = true;
            return;
        }
        if (since >= 0 && since < COMES) since++;
        if (since < 0) {
            int far = Math.max(Math.abs(gp.player.getCenterX() - worldX - gp.tileSize / 2), Math.abs(gp.player.getCenterY() - worldY - gp.tileSize / 2));
            boolean here = gp.eHandler.secrets.arrived(after);
            if (here && !known) {                       // it came before the game was saved
                since = COMES;
            } else if (here && far > gp.tileSize) {     // not on top of the player
                since = 0;
                gp.eHandler.secrets.found();
                entity.Bits.dust(gp, worldX + gp.tileSize / 2.0, worldY + gp.tileSize - 4, 6);
            }
            collision = since >= 0;
        }
        known = true;
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (isHidden() || !after.isEmpty() && since < COMES && !gp.mapEditor.isActive()) return;
        entity.GroundShadow.box(g2, worldX - gp.viewLeft() + 10, worldY - gp.viewTop() + gp.tileSize - 6, 44, 2);
    }

    /** A beam of light, and the chest comes down in it. */
    private void drawComing(GdxRenderer g2, Sprite s, int x, int y) {
        int ts = gp.tileSize, wide = Math.max(4, (ts - since * ts / COMES) / 4 * 4);
        g2.setColor(LIGHT);
        g2.setAlpha(0.5f * (1f - since / (float) COMES));
        g2.fillRect(x + (ts - wide) / 2, y - ts * 2, wide, ts * 3 - 8);
        g2.setAlpha(Math.min(1f, since / 12f));
        g2.drawImage(s, x, y - Math.max(0, 14 - since) * 2);
        g2.setAlpha(1f);
    }

    public void setDialogue() {
        // Dialogue set 3 is still used for the requirement check (blocks interaction)
        ensureDialogues()[3][0] = "You need a " + requiredItem + " to open this chest.";
    }

    public void setLoot(Entity loot) {
        this.loot = loot;
        setDialogue();
    }

    @Override
    public void interact() {
        if (opening) return; // another press must not begin it anew, nor ask for the key again
        if (opened) {
            gp.ui.news.no("The chest is empty.");
            return;
        }

        boolean room = loot == null || gp.player.freeSlots() > 0
            || loot.stackable && gp.player.searchItemInInventory(loot.name) != 999;
        if (!room) { // before a key is used up for nothing
            gp.ui.news.no("Your bag is full. Make some room first.");
            return;
        }

        if (!requiredItem.isEmpty()) {
            int idx = gp.player.searchItemInInventory(requiredItem);
            if (idx == 999) {
                // Player doesn't have the required item, use dialogue for this
                startDialogue(this, 3);
                return;
            }
            if (consumeItem && idx < gp.player.inventory.size()) {
                gp.player.inventory.remove(idx);
            }
        }

        gp.playSE(SFX.DOOR);
        opening = true;
        openAnimFrame = 0;
        openAnimCounter = 0;
    }

    /** Called after the opening animation finishes to give loot. */
    private void giveContents() {
        int amount = loot == null ? 0 : Math.max(1, loot.amount);
        if (loot != null && !gp.player.canObtainItem(loot)) { // it keeps it until there is room
            gp.ui.news.no("Your bag is full: no room for the " + loot.name + ".");
            down1 = openFrames != null ? openFrames[0] : image;
            return;
        }
        opened = true;
        down1 = image1;

        if (loot == null) {
            gp.ui.news.no("The chest is empty.");
            return;
        }

        gp.ui.news.got(loot, amount);
        loot = null;
    }

    @Override
    public void draw(GdxRenderer g2) {
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + gp.tileSize > gp.getCamWorldX() - gp.player.screenX &&
            worldX - gp.tileSize < gp.getCamWorldX() + (gp.screenWidth - gp.player.screenX) &&
            worldY + gp.tileSize > gp.getCamWorldY() - gp.player.screenY &&
            worldY - gp.tileSize < gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) {

            if (opening) {
                openAnimCounter++;
                if (openAnimCounter >= OPEN_ANIM_SPEED) {
                    openAnimCounter = 0;
                    openAnimFrame++;
                    if (openAnimFrame >= openFrames.length) {
                        opening = false;
                        giveContents();
                    }
                }
            }

            Sprite sprite;
            if (opening && openAnimFrame < openFrames.length) {
                sprite = openFrames[openAnimFrame];
            } else {
                sprite = down1;
            }

            if (sprite == null || isHidden()) return;
            if (after.isEmpty() || since >= COMES) {
                g2.drawImage(sprite, screenX, screenY);
            } else if (since >= 0) {
                drawComing(g2, sprite, screenX, screenY);
            } else { // in the map editor
                g2.setAlpha(0.6f);
                g2.drawImage(sprite, screenX, screenY);
                g2.setAlpha(1f);
            }
        }
    }
}
