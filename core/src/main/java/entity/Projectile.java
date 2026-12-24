package entity;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.TextureData;

import gfx.Sprite;

import audio.SFX;
import main.GamePanel;
import util.ObjectPool.Poolable;

public class Projectile extends Entity implements Poolable {

    Entity user;
    private Entity shooter;                                      // who it flies back to, once the player has struck it
    private int aside;                                           // -1 or 1: while it flies up or down, as fast to the left or right
    private float rest;
    private float drift, driftRest;                              // sideways for each pixel ahead, for one that was aimed
    private static final float SLANT = 0.7071f;

    public Projectile(GamePanel gp){
        super(gp);
    }

    public boolean isPlayers() { return user == gp.player; }

    /** True if it is about to hit the player, where they stand now. */
    @Override
    public boolean strikesSoon(int ticks) {
        if (!alive || isPlayers()) return false;
        int dx = gp.player.getCenterX() - getCenterX(), dy = gp.player.getCenterY() - getCenterY();
        boolean upright = direction == DIR_UP || direction == DIR_DOWN;
        float ahead = (upright ? dy : dx) * (direction == DIR_UP || direction == DIR_LEFT ? -1 : 1), beside = (upright ? dx : dy) - drift * Math.max(0, ahead);
        if (aside != 0) {
            float down = ahead, right = beside * aside;
            ahead = (down + right) * SLANT;
            beside = (down - right) * SLANT;
        }
        return ahead > -gp.tileSize / 4 && ahead < speed * ticks + gp.tileSize / 2 && Math.abs(beside) < gp.tileSize / 2;
    }

    public void set(int worldX, int worldY, int direction, boolean alive, Entity user) {

        this.worldX = worldX;
        this.worldY = worldY;
        this.direction = direction;
        this.alive = alive;
        this.user = user;
        aside = 0;
        rest = 0f;
        drift = driftRest = 0f;
        shooter = null;
        this.life = this.maxLife;
        deckPlace = null;
        gp.eHandler.secrets.decks.follow(this, user);
    }

    /** One that has just been sent up or down flies at an angle: also to the left (-1) or to the right (1), no faster than before. */
    public void slant(int aside) { this.aside = Integer.signum(aside); }

    /** It flies a little to the right or down as well: so much for each pixel ahead, less than 0 to the left or up. */
    public void drift(float aside) { drift = aside; }

    @Override
    protected Sprite resolveCurrentSprite() {
        int row = 4 + (direction == DIR_UP ? 2 : 0) + (aside > 0 ? 1 : 0);
        return aside != 0 && walkFrames != null && walkFrames.length > row ? walkFrames[row][spriteNum - 1] : super.resolveCurrentSprite();
    }

    /** An arrow of a monster can be struck back at it; what bosses throw cannot. */
    boolean canReturn() { return alive && user instanceof data.DataDrivenMonster; }

    /** The way it came, faster, and it is the player's now. */
    void sendBack() {
        shooter = user;
        drift = 0f;
        user = gp.player;
        direction = switch (direction) {
            case DIR_UP    -> DIR_DOWN;
            case DIR_DOWN  -> DIR_UP;
            case DIR_LEFT  -> DIR_RIGHT;
            default        -> DIR_LEFT;
        };
        speed = speed * 2 + 1;
        attack += gp.player.strenght;
        life = maxLife;
        deckPlace = null;
        gp.eHandler.secrets.decks.follow(this, gp.player);
    }

    /** One that flies back still finds them if they have stepped aside a little. */
    private void seeksShooter() {
        if (shooter == null || !shooter.alive || shooter.dying) return;
        int dx = shooter.getCenterX() - worldX - solidArea.x - solidArea.width / 2, dy = shooter.getCenterY() - worldY - solidArea.y - solidArea.height / 2, most = 4;
        if (direction == DIR_UP || direction == DIR_DOWN) worldX += Math.max(-most, Math.min(most, dx));
        else worldY += Math.max(-most, Math.min(most, dy));
    }

    public void update() {
        seeksShooter();
        int moveSpeed = speed;
        // Use current-position collision for projectiles so hitboxes match rendered sprites.
        speed = 0;
        
        if(user == gp.player) {
            int monsterIndex = gp.cChecker.checkEntity(this, gp.monster);
            if(monsterIndex != 999){
                // projectiles also impart knockback based on their speed
                gp.player.arrowComesBack(monsterIndex, this.attack, direction);
                if (monsterIndex != 999) {
                    int kb = Math.max(1, this.speed / 3);
                    gp.player.knockBack(gp.monster[monsterIndex], kb, worldX, worldY);
                }
                if (user.projectile != null) {
                    generateParticle(user.projectile, gp.monster[monsterIndex]);
                }
                alive = false;
            }
            // Check NPCs as well (Eye is implemented as an NPC). Only apply
            // projectile damage to NPCs named "Eye" so other NPCs are unaffected.
            int npcIndex = gp.cChecker.checkEntity(this, gp.npc);
            if (npcIndex != 999) {
                if (gp.npc[npcIndex].name != null && gp.npc[npcIndex].name.equals("Eye")) {
                    if (!gp.npc[npcIndex].invincible) {
                        gp.playSE(SFX.GOT_GEM);
                        int kb = Math.max(1, this.speed / 3);
                        gp.player.knockBack(gp.npc[npcIndex], kb, worldX, worldY);
                        // Floor at 1: a 0 here would leave the Eye unkillable by projectiles
                        // whenever its defense caught up with the projectile's attack.
                        int damage = Math.max(1, this.attack - gp.npc[npcIndex].defense);
                        gp.npc[npcIndex].life -= damage;
                        if (user.projectile != null) {
                            generateParticle(user.projectile, gp.npc[npcIndex]);
                        }
                        gp.npc[npcIndex].invincible = true;
                        gp.npc[npcIndex].damageReaction();
                        if (gp.npc[npcIndex].life <= 0) {
                            gp.npc[npcIndex].dying = true;
                        }
                        alive = false;
                    }
                }
            }
        }
        if(user != gp.player){
            boolean contactPlayer = gp.cChecker.checkPlayer(this);
            if(contactPlayer && !gp.player.invincible){
                int damage = gp.player.soften(this.attack);
                int knockbackPower = Math.max(1, (this.attack + 1) / 2);
                gp.player.onHitByEnemy(damage, worldX, worldY, knockbackPower);
                if (user.projectile != null) {
                    generateParticle(user.projectile, gp.player);
                }
                alive = false;
            }
        }

        speed = moveSpeed;

        int step = speed;
        if (aside != 0) {
            rest += speed * SLANT;
            step = (int) rest;
            rest -= step;
            worldX += aside * step;
        }
        if (drift != 0f) {
            driftRest += drift * step;
            int by = Math.round(driftRest);
            driftRest -= by;
            if (direction == DIR_UP || direction == DIR_DOWN) worldX += by;
            else worldY += by;
        }
        switch(direction) {
            case DIR_UP:    worldY -= step; break;
            case DIR_DOWN:  worldY += step; break;
            case DIR_LEFT:  worldX -= step; break;
            case DIR_RIGHT: worldX += step; break;
        }

        life--;
        if(life <= 0){
            alive = false;
        }

        spriteCounter++;
        if(spriteCounter > 12){
            if(spriteNum == 1) {
                spriteNum = 2;
            }
            else if(spriteNum == 2){
                spriteNum = 1;
            }
            spriteCounter = 0;
        }
    }
    public boolean haveResource(Entity user) {

        boolean haveResource = false;
        return haveResource;

    }
    /**
     * Rotate a sprite by a multiple of 90° into a new texture, the load-time GPU-native
     * replacement for the old BufferedImage+Graphics2D.rotate. Callers (Eye, OBJ_Arrow) only ever
 * use ±90/180/270, so we rotate the source Pixmap exactly by transpose/flip, no sampling blur.
     */
    public static Sprite rotateImage(Sprite img, double degrees) {
        Texture src = img.texture();
        // Headless (server): nothing to rotate and nothing to rotate it with. Return a sprite of
        // the rotated SIZE so any dimension math downstream still agrees with the client's.
        if (src == null) {
            int deg0 = ((int) Math.round(degrees) % 360 + 360) % 360;
            boolean swap = (deg0 == 90 || deg0 == 270);
            return Sprite.headless(swap ? img.getHeight() : img.getWidth(),
                                   swap ? img.getWidth()  : img.getHeight());
        }
        TextureData td = src.getTextureData();
        if (!td.isPrepared()) td.prepare();
        Pixmap in = td.consumePixmap();
        int w = in.getWidth(), h = in.getHeight();

        int deg = ((int) Math.round(degrees) % 360 + 360) % 360; // normalize to 0/90/180/270
        Pixmap out;
        if (deg == 90 || deg == 270) out = new Pixmap(h, w, Pixmap.Format.RGBA8888);
        else                         out = new Pixmap(w, h, Pixmap.Format.RGBA8888);
        out.setBlending(Pixmap.Blending.None);

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgba = in.getPixel(x, y);
                switch (deg) {
                    case 90  -> out.drawPixel(h - 1 - y, x, rgba);
                    case 180 -> out.drawPixel(w - 1 - x, h - 1 - y, rgba);
                    case 270 -> out.drawPixel(y, w - 1 - x, rgba);
                    default  -> out.drawPixel(x, y, rgba);
                }
            }
        }
        Texture tex = gfx.GdxTextureUtil.managedFromPixmap(out);
        tex.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        return new Sprite(tex);
    }
    public void subtractResource(Entity user) {}

    @Override
    public void reset() {
        alive = false;
        user = null;
        life = 0;
        worldX = 0;
        worldY = 0;
        direction = DIR_DOWN;
        aside = 0;
        spriteNum = 1;
        spriteCounter = 0;
    }
}
