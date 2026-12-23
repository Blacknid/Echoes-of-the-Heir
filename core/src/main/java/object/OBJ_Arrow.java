package object;

import gfx.Color;
import gfx.Sprite;

import entity.Entity;
import entity.Projectile;
import main.GamePanel;

public class OBJ_Arrow extends Projectile {

    GamePanel gp;

    public OBJ_Arrow(GamePanel gp) {
        super(gp);
        this.gp = gp;
        
        name = "Arrow";
        speed = 5;
        maxLife = 80;
        life = maxLife;
        attack = 2;
        useCost = 1;
        alive = false;
        
        // HITBOX: Small arrow hitbox (16x16) for 32x32 sprite, centered
        solidArea.x      = gp.tileSize / 8;   // 8 at 64px
        solidArea.y      = gp.tileSize / 8;   // 8 at 64px
        solidArea.width  = gp.tileSize / 4;   // 16 at 64px
        solidArea.height = gp.tileSize / 4;   // 16 at 64px
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        
        getImage();
    }



    public void getImage(){
        walkFrames = new Sprite[4][2];
        for (int d = 0; d < 4; d++) walkFrames[d][0] = walkFrames[d][1] = entity.BowArt.flying(d);
    }
    public boolean haveResource(Entity user) {

        
        boolean haveResource = false;

        if ( user.mana >= useCost ) {

            haveResource = true;

        }
        return haveResource;

    }
    public void subtractResource(Entity user) {

        user.mana -= useCost;

    }
    public Color getParticleColor() {
        Color color = new Color(255, 205, 90);
        return color;
    }
    public int getParticleSize() {
        int size = 8; // pixels
        return size;
    }
    public int getParticleSpeed() {
        int speed = 2;
        return speed;
    }
    public int getParticleMaxLife() {
        int maxLife = 16;
        return maxLife;
    }

    @Override
    public int getParticleStyle() {
        return entity.Particle.STYLE_HIT;
    }



}
