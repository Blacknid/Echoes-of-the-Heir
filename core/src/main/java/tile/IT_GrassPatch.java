package tile;

import java.util.HashMap;
import java.util.Map;

import entity.Entity;
import entity.Particle;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;

/**
 * A single destructible grass sprite, rendered at its own native resolution/aspect ratio (not
 * squeezed to fill a tile) and then scaled by the game's global content scale (gp.scale, the same
 * multiplier every other tile uses, so a 32x32 grass PNG reads at the same visual scale as the rest
 * of the world). Any weapon breaks it into a small burst of grass-colored debris particles cut from
 * its own image.
 *
 * To add a new grass or flower look: drop foo.png in assets/res/Interactive/Patches/, then pick it in
 * the in-game map editor, or set the Tiled object's "variant" property to "foo" (Tiled type =
 * "IT_GrassPatch"). VARIANTS is only needed for art that lives somewhere else.
 */
public class IT_GrassPatch extends interactiveTile {

    private static final String DEFAULT_VARIANT = "default";

    // One entry per grass look: just an image path. Add more here to add more grass types.
    private static final Map<String, String> VARIANTS = new HashMap<>();
    static {
        VARIANTS.put(DEFAULT_VARIANT, "/res/Interactive/grass.png");
    }

    /** Any PNG dropped in this folder is a variant named after the file. */
    public static final String PATCH_DIR = "/res/Interactive/Patches/";

    /** The sprite for a variant, falling back to the default grass if its PNG is missing. */
    public static Sprite spriteFor(String variantId) {
        String path = VARIANTS.getOrDefault(variantId, PATCH_DIR + variantId + ".png");
        Sprite s = IMAGE_CACHE.computeIfAbsent(path, ResourceCache::loadImageIfPresent);
        return s != null ? s
            : IMAGE_CACHE.computeIfAbsent(VARIANTS.get(DEFAULT_VARIANT), ResourceCache::loadImageIfPresent);
    }

    // Loaded once per variant path and shared by every instance using it.
    private static final Map<String, Sprite> IMAGE_CACHE = new HashMap<>();

    private final Sprite image;
    // Drawn at the sprite's own native resolution, then scaled by the same global content scale as
    // every other tile in the game (gp.scale, e.g. 2x for 32px art rendered at 64px tiles), so a
    // grass sprite reads at the same visual scale as the rest of the world instead of half-size.
    private final int drawWidth;
    private final int drawHeight;

    public IT_GrassPatch(GamePanel gp, int col, int row) {
        this(gp, col, row, DEFAULT_VARIANT);
    }

    public IT_GrassPatch(GamePanel gp, int col, int row, String variantId) {
        super(gp, col, row);
        destructible = true;
        collision = false; // grass doesn't block movement

        image = spriteFor(variantId);

        if (image != null) {
            drawWidth = (int) Math.round(image.getWidth() * gp.scale);
            drawHeight = (int) Math.round(image.getHeight() * gp.scale);
        } else {
            drawWidth = 0;
            drawHeight = 0;
        }

        // Hitbox is a small footprint anchored at the sprite's visual BASE, not the whole image
        // bounds, matching IT_Prop's pattern (a tall canopy has a small trunk-sized hitbox, not a
        // hitbox spanning the whole tree). Keeps weapon-hit detection sane regardless of how wide
        // the grass art is drawn.
        if (image != null) {
            int footW = Math.max(1, Math.round(drawWidth * HITBOX_WIDTH_FRACTION));
            int footH = Math.max(1, Math.round(drawHeight * HITBOX_HEIGHT_FRACTION));
            solidArea.width = footW;
            solidArea.height = footH;
            solidArea.x = (drawWidth - footW) / 2;
            solidArea.y = drawHeight - footH;
            solidAreaDefaultX = solidArea.x;
            solidAreaDefaultY = solidArea.y;

            int targetKey = gp.tileSize * GRASS_CUTOVER_NUM / GRASS_CUTOVER_DEN;
            depthSortYOffset = targetKey - drawHeight;
        }
    }

    private static final float HITBOX_WIDTH_FRACTION = 0.85f;
    private static final float HITBOX_HEIGHT_FRACTION = 1f;
    private static final int GRASS_CUTOVER_NUM = 19;
    private static final int GRASS_CUTOVER_DEN = 20;

    @Override
    public boolean isCorrectItem(Entity entity) {
        return entity.currentWeapon != null; // any weapon cuts it down
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (image == null) return;
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + drawWidth  <= gp.getCamWorldX() - gp.player.screenX ||
            worldX - drawWidth  >= gp.getCamWorldX() + (gp.screenWidth  - gp.player.screenX) ||
            worldY + drawHeight <= gp.getCamWorldY() - gp.player.screenY ||
            worldY - drawHeight >= gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) return;

        // Drawn at the image's own native resolution, scaled by the game's global content scale
        // (same as every other tile), not the raw PNG pixel size.
        g2.drawImage(image, screenX, screenY, drawWidth, drawHeight);
    }

    @Override
    public gfx.geom.Rect artBounds() { return new gfx.geom.Rect(worldX, worldY, drawWidth, drawHeight); }

    /** Small burst of the grass's own sprite, cut into a few tumbling/fading debris particles. */
    public void spawnDestroyBurst() {
        if (image == null || gp.particlePool == null) return;
        int count = 4;
        int debrisSize = Math.max(6, Math.min(drawWidth, drawHeight) / 2);
        int cx = getCenterX(), cy = getCenterY();
        for (int i = 0; i < count; i++) {
            Particle p = gp.particlePool.get();
            float angle = (float) (Math.random() * Math.PI * 2);
            float burstSpeed = 0.6f + (float) Math.random() * 0.8f;
            int lifeTicks = 16 + (int) (Math.random() * 8);
            p.setAsImageDebris(this, image, cx, cy, debrisSize, angle, burstSpeed, lifeTicks);
            p.depthSortYOffset = -gp.tileSize * 2;
            gp.particleList.add(p);
        }
    }

    @Override public Color getParticleColor()  { return new Color(90, 150, 70); }
}
