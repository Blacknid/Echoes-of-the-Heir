package data;

import java.util.Random;

import entity.Entity;
import entity.Projectile;
import main.GamePanel;

/**
 * A monster entity whose stats and AI behavior are configured from JSON data.
 * Supports melee_chase and ranged_archer AI profiles.
 */
public class DataDrivenMonster extends Entity {

    private static final Random random = new Random();
    private static final int[] DIRECTIONS = {DIR_DOWN, DIR_LEFT, DIR_RIGHT, DIR_UP};

    private final String aiBehavior;
    private final float fleeThreshold;
    private final int shootCooldownMax;
    private final int preferredDist;
    private final int fleeDist;
    private int shootCooldown = 0;

    private static final int HURT_TICKS = 16;
    private MonsterMoves moves;                 // null: it has the old sheets, one for each thing it does
    private MonsterAttack strike;               // null: it only hurts when touched
    String calls;                               // at half its life it calls this many of these, once
    int callsHowMany;
    private gfx.Sprite[][] hurtFrames, deathFrames;
    private int hurtTicks;

    /**
     * Construct from a pre-configured template entity.
     * Copies all stats/sprites from the template, then adds AI behavior.
     */
    public DataDrivenMonster(GamePanel gp, Entity template, String aiBehavior,
                             float fleeThreshold, int shootCooldownMax, int preferredDist, int fleeDist) {
        super(gp);
        this.aiBehavior = aiBehavior;
        this.fleeThreshold = fleeThreshold;
        this.shootCooldownMax = shootCooldownMax;
        this.preferredDist = preferredDist;
        this.fleeDist = fleeDist;

        // Copy all stats from template
        this.type = template.type;
        this.name = template.name;
        this.collision = template.collision;
        this.worldX = template.worldX;
        this.worldY = template.worldY;
        this.defaultSpeed = template.defaultSpeed;
        this.speed = template.speed;
        this.spriteScale = template.spriteScale;
        this.animSpeedMultiplier = template.animSpeedMultiplier;
        this.walkFrameCount = template.walkFrameCount;
        this.maxLife = template.maxLife;
        this.life = template.life;
        this.attack = template.attack;
        this.defense = template.defense;
        this.exp = template.exp;
        this.aggroRange = template.aggroRange;
        this.fleeDuration = template.fleeDuration;
        this.solidArea.x = template.solidArea.x;
        this.solidArea.y = template.solidArea.y;
        this.solidArea.width = template.solidArea.width;
        this.solidArea.height = template.solidArea.height;
        this.solidAreaDefaultX = template.solidAreaDefaultX;
        this.solidAreaDefaultY = template.solidAreaDefaultY;
        this.hurtPolygon = template.hurtPolygon;
        this.walkFrames = template.walkFrames;
        this.projectile = template.projectile;
        this.frontalArmor = template.frontalArmor;
        this.rootOnContactDuration = template.rootOnContactDuration;
        this.nuggetChance = template.nuggetChance;
        this.phasing = template.phasing;
        this.lightSource = template.lightSource;
        this.hitSound = template.hitSound;
        this.lightRadius = template.lightRadius;
        this.lightColor = template.lightColor;
        this.phasingCycleDuration = template.phasingCycleDuration;
    }

    /** The attack, and the pictures for being hit and dying, if monsters.json has them. */
    void readPoses(java.util.Map<String, String> def, MonsterSheet look) {
        strike = MonsterAttack.of(gp, this, def, look);
        if (look != null) {
            moves = new MonsterMoves(gp, this, look, def);
            hurtFrames = look.sides(MonsterSheet.Act.HIT);
            deathFrames = look.sides(MonsterSheet.Act.DIE);
            boolean big = look.scale > 2;
            dyingBlinkTicks = big ? 56 : 32;
            dyingFadeTicks = big ? 34 : 16;
            return;
        }
        if (def.get("hurtSheet") != null) hurtFrames = MonsterFactory.loadPoses(this, def.get("hurtSheet"), MonsterFactory.intVal(def, "hurtFrames", 1), def);
        if (def.get("deathSheet") != null) {
            deathFrames = MonsterFactory.loadPoses(this, def.get("deathSheet"), MonsterFactory.intVal(def, "deathFrames", 1), def);
            if (deathFrames != null) { dyingBlinkTicks = 26; dyingFadeTicks = 14; }
        }
    }

    boolean isWindingUp() { return strike != null && strike.windingUp(); }

    @Override
    public boolean strikesSoon(int ticks) { return strike != null && !remoteControlled && strike.strikesSoon(ticks); }

    @Override
    public void wasDodged() { if (strike != null) strike.dodged(); }

    /** One that attacks is only dangerous when it does. Somebody else's monster does not attack here. */
    @Override
    public boolean hurtsByTouch() { return strike == null || remoteControlled; }

    @Override
    public void update() {
        if (hurtTicks > 0) hurtTicks--;
        if (wonders > 0) wonders--;
        if (provoked > 0) provoked--;
        if (everAggroed || onPath) noise = 0;
        boolean free = !gp.player.rooted;
        super.update();
        if (moves == null) return;
        if (rootOnContactDuration > 0 && free && gp.player.rooted && isPlayerInRange(2 * gp.tileSize)) moves.grabs();
        moves.tick(strike != null && strike.running());
    }

    @Override
    public void stepRemoteInterp() {
        super.stepRemoteInterp();
        if (moves != null) moves.tick(false);
    }

    /** Whether it knows of nobody and has nothing to do. */
    boolean isBored() { return !everAggroed && !onPath && !fleeing && !guardMode && noise == 0 && provoked == 0; }

    @Override
    protected gfx.Sprite resolveCurrentSprite() {
        gfx.Sprite s = null;
        if (dying) {
            if (playsDeath()) {
                gfx.Sprite[] row = deathFrames[direction];
                s = row[Math.min(row.length - 1, dyingCounter * row.length / dyingBlinkTicks)];
            }
        } else if (showsHurt()) {
            gfx.Sprite[] row = hurtFrames[direction];
            s = row[Math.min(row.length - 1, (HURT_TICKS - hurtTicks) * row.length / HURT_TICKS)];
        } else if (strike != null) {
            s = strike.picture();
        }
        if (s == null && moves != null) s = moves.picture();
        return s != null ? s : super.resolveCurrentSprite();
    }

    private boolean showsHurt()   { return hurtTicks > 0 && hurtFrames != null && hurtFrames[direction] != null; }
    private boolean showsAttack() { return strike != null && !dying && !showsHurt() && strike.picture() != null; }

    @Override
    protected boolean playsDeath() { return deathFrames != null && deathFrames[direction] != null; }

    @Override
    protected entity.GroundShadow.Feet standsAt() { return moves == null ? null : moves.feet(); }

    @Override
    protected float poseScale() { return showsAttack() ? strike.scale : spriteScale; }

    @Override
    protected int poseX() { return strike == null || dying ? 0 : strike.leanX() * (int) Math.round(gp.scale); }

    @Override
    protected int poseY() {
        if (strike == null || dying) return 0;
        return showsAttack() ? strike.offsetY : strike.leanY() * (int) Math.round(gp.scale);
    }

    @Override
    public void setAction() {
        if (strike != null && strike.running()) {
            onPath = true;                      // so that update() does not walk it along
            strike.advance();
            if (!showsAttack()) attackWindupFlash = Math.round(14 * strike.tension()); // else its pictures show it
            return;
        }
        switch (aiBehavior) {
            case "ranged_archer"    -> setActionRanged();
            case "stationary_trap" -> setActionStationaryTrap();
            case "pack_hunter"     -> setActionPackHunter();
            case "phasing_ranged"  -> setActionPhasingRanged();
            default                -> setActionMelee();  // melee_chase
        }
    }

    @Override
    public void damageReaction() {
        actionLockCounter = 0;
        hurtTicks = HURT_TICKS;
        if (calls != null && life > 0 && life * 2 <= maxLife) callOthers();
        if (strike != null) strike.interrupt(gp.player.swingStaggers());
        switch (aiBehavior) {
            case "stationary_trap" -> { /* stationary, no flee reaction */ }
            case "ranged_archer", "phasing_ranged" -> {
                if (life <= maxLife * fleeThreshold) {
                    fleeing = true; onPath = false; fleeCounter = 0; speed = defaultSpeed + 1;
                }
            }
            default -> {
                if (!everAggroed) { everAggroed = true; onPath = true; alertTick = 60; }
                else onPath = true;
                if (life <= maxLife * fleeThreshold) {
                    fleeing = true; onPath = false; fleeCounter = 0; speed = defaultSpeed + 1;
                }
            }
        }
    }

    private void callOthers() {
        String whom = calls;
        calls = null;
        gp.playSE(audio.SFX.CHARGED, 1f, 0.5f);
        gp.screenShake.shake(5f, 16);
        gp.ui.addMessage(name + " calls for help!", new gfx.Color(255, 160, 110));
        int col = getCenterX() / gp.tileSize, row = getCenterY() / gp.tileSize, left = callsHowMany;
        for (int r = 2; r <= 4 && left > 0; r++) for (int side = 0; side < 8 && left > 0; side++) {
            int c = col + (int) Math.round(Math.cos(side * 2.4) * r), w = row + (int) Math.round(Math.sin(side * 2.4) * r);
            if (!gp.mapManager.isSpawnTileClear(c, w)) continue;
            for (int i = 0; i < gp.monster.length; i++) {
                if (gp.monster[i] != null) continue;
                Entity m = MonsterFactory.create(gp, whom, c, w);
                if (m == null) return;
                m.everAggroed = m.onPath = true;
                gp.monster[i] = m;
                m.generateParticle(m, m);
                left--;
                break;
            }
        }
    }

    private void setActionMelee() {
        if (fleeing) {
            fleeCounter++;
            runAway();
            if (fleeCounter > fleeDuration) {
                fleeing = false;
                fleeCounter = 0;
                speed = defaultSpeed;
            }
            return;
        }

        if (strike != null && strike.consider()) {
            if (!everAggroed) { everAggroed = true; alertTick = 60; }
            onPath = true;
            return;
        }

        if (onPath) {
            int loseRange = gp.tileSize * (provoked > 0 ? 14 : 8);
            if (!isPlayerInRange(loseRange)) {
                onPath = false;
                everAggroed = false;
            } else {
                searchPath(gp.player.getTileCol(), gp.player.getTileRow());
            }
        } else {
            if (notices() || provoked > 0) {
                onPath = true;
                if (!everAggroed) { everAggroed = true; alertTick = 60; }
            } else {
                everAggroed = false;
                randomMovement();
            }
        }
    }

    /** How far away it finds the player: in high grass only half as far, until it has found them. */
    private int seesAsFarAs() { return !everAggroed && gp.player.inHighGrass() ? aggroRange / 2 : aggroRange; }
    private boolean notices() { return isPlayerInRange(seesAsFarAs()); }

    private void setActionRanged() {
        if (shootCooldown > 0) shootCooldown--;

        int dx = worldX - gp.player.worldX;
        int dy = worldY - gp.player.worldY;
        double dist = Math.sqrt((double)dx * dx + (double)dy * dy) / gp.tileSize;

        if (fleeing) {
            fleeCounter++;
            runAway();
            if (fleeCounter > fleeDuration) {
                fleeing = false;
                fleeCounter = 0;
                speed = defaultSpeed;
            }
            return;
        }

        double aggroTiles = seesAsFarAs() / gp.tileSize;
        if (dist < aggroTiles) {
            if (!everAggroed) { everAggroed = true; onPath = true; alertTick = 60; }
            if (dist < fleeDist) {
                speed = defaultSpeed + 1;
                walker().head(away() + (solidArea.hashCode() % 2 == 0 ? 1 : -1) * Math.PI / 3, 30); // back and to the side
            } else if (dist < preferredDist) {
                speed = 0;
                facePlayer(dx, dy);
                tryShoot();
            } else {
                speed = defaultSpeed;
                facePlayer(dx, dy);
                searchPath(gp.player.getTileCol(), gp.player.getTileRow());
            }
        } else {
            onPath = false;
            everAggroed = false;
            speed = defaultSpeed;
            randomMovement();
        }
    }

    private void tryShoot() {
        // Telegraph: flash red in the 20 frames leading up to a ranged shot
        if (moves != null) moves.aims(shootCooldown);
        if (shootCooldown <= 20 && shootCooldown > 0) {
            if (moves == null) attackWindupFlash = 20 - shootCooldown;
        }
        if (shootCooldown <= 0 && projectile != null) {
            Projectile p = gp.projectilePool.get();
            p.name = projectile.name;
            p.speed = projectile.speed;
            p.maxLife = projectile.maxLife;
            p.attack = attack;
            p.solidArea.x = projectile.solidArea.x;
            p.solidArea.y = projectile.solidArea.y;
            p.solidArea.width = projectile.solidArea.width;
            p.solidArea.height = projectile.solidArea.height;
            p.walkFrames = projectile.walkFrames;
            p.up1 = projectile.up1; p.up2 = projectile.up2;
            p.down1 = projectile.down1; p.down2 = projectile.down2;
            p.left1 = projectile.left1; p.left2 = projectile.left2;
            p.right1 = projectile.right1; p.right2 = projectile.right2;
            p.set(worldX, worldY, direction, true, this);
            gp.projectilesList.add(p);
            shootCooldown = shootCooldownMax;
            if (moves != null) moves.shoots();
        }
    }

    private void facePlayer(int dx, int dy) {
        if (Math.abs(dx) > Math.abs(dy)) {
            direction = dx > 0 ? DIR_LEFT : DIR_RIGHT;
        } else {
            direction = dy > 0 ? DIR_UP : DIR_DOWN;
        }
    }

    private double away() { return Math.atan2(getCenterY() - gp.player.getCenterY(), getCenterX() - gp.player.getCenterX()); }
    private void runAway() { walker().head(away(), 14); }

    // ── Something made a noise ───────────────────────────────────────────────

    private static final int EARS = 5, LOOKS = 120, GOES_MOST = 330;    // tiles; ticks
    private int noise;                                                  // ticks since it heard one, 0 = nothing
    private int noiseX, noiseY, postX, postY, looksFor;
    private boolean goesBack;
    /** For the sign above its head: ticks it still shows. */
    public int wonders;

    private boolean canWonder() {
        return alive && !dying && !everAggroed && !onPath && !fleeing && !guardMode && !remoteControlled && !aiBehavior.equals("stationary_trap") && (strike == null || !strike.running());
    }

    /** Something struck here. If nobody has its attention it goes there and looks around. */
    public void hears(int x, int y) {
        if (!canWonder() || Math.hypot(x - getCenterX(), y - getCenterY()) > EARS * gp.tileSize) return;
        comesFor(x, y);
    }

    private int provoked;                                               // ticks it still comes, however far away the shooter is

    /** An arrow of the player has hit it: it knows where that came from. */
    public void wasShot() {
        if (guardMode || remoteControlled) return;
        provoked = 420;
        comesFor(gp.player.getCenterX(), gp.player.getCenterY());
    }

    /** It goes to have a look, from wherever it is. */
    private void comesFor(int x, int y) {
        if (guardMode || remoteControlled || aiBehavior.equals("stationary_trap")) return;
        if (noise == 0) {
            postX = getCenterX();
            postY = getCenterY();
            wonders = 60;
        }
        noise = 1;
        noiseX = x;
        noiseY = y;
        looksFor = 0;
        goesBack = false;
    }

    /** One tick of looking for what it heard. False if there is nothing. */
    private boolean looksAround() {
        if (noise == 0) return false;
        noise++;
        speed = defaultSpeed;
        if (noise < 24) {                                               // it stops and turns its head first
            facePlayer(getCenterX() - noiseX, getCenterY() - noiseY);
            walker().step(0, 0);
            return true;
        }
        int x = goesBack ? postX : noiseX, y = goesBack ? postY : noiseY;
        boolean there = Math.hypot(x - getCenterX(), y - getCenterY()) < gp.tileSize * (goesBack ? 0.5 : 0.9);
        if (looksFor == 0 && !there && noise < GOES_MOST && !walker().cannotGetThere()) {
            walker().go(x, y, false);
            return true;
        }
        if (goesBack) {
            noise = 0;
            return false;
        }
        if (++looksFor % 34 == 1) direction = DIRECTIONS[random.nextInt(4)];
        walker().step(0, 0);
        if (looksFor > LOOKS) {
            goesBack = true;
            noise = 24;
            looksFor = 0;
        }
        return true;
    }

    private void randomMovement() {
        if (looksAround()) return;
        boolean turn = ++actionLockCounter >= 120;
        if (turn) actionLockCounter = 0;
        walker().stroll(turn);
    }

    // Never moves. Faces the player. rootOnContactDuration handles the grab via Entity.checkCollision().
    private void setActionStationaryTrap() {
        speed  = 0;
        onPath = false;
        faceTowardPlayer();
    }

    private static final int RUNS_ALONE = 240, AT_BAY = 300;
    private int runsAlone, atBay;

    // Chases the player when a pack-mate is nearby; flees when alone, until it is tired of it.
    private void setActionPackHunter() {
        if (fleeing) {
            fleeCounter++;
            runAway();
            if (fleeCounter > fleeDuration) { fleeing = false; fleeCounter = 0; speed = defaultSpeed; }
            return;
        }

        boolean packNearby = false;
        for (Entity m : gp.monster) {
            if (m == null || m == this || !m.alive) continue;
            if (m instanceof DataDrivenMonster ddm && "pack_hunter".equals(ddm.aiBehavior)) {
                double dist = Math.hypot(m.worldX - worldX, m.worldY - worldY);
                if (dist < gp.tileSize * 4) { packNearby = true; break; }
            }
        }

        if (atBay > 0) atBay--;
        if (atBay > 0 || packNearby) {
            setActionMelee();
        } else if (notices()) {
            // Alone, flee from player
            speed = defaultSpeed;
            runAway();
            if (++runsAlone > RUNS_ALONE) {     // tired: it turns round and fights for a while
                runsAlone = 0;
                atBay = AT_BAY;
            }
        } else {
            speed = defaultSpeed;
            randomMovement();
        }
    }

    // Behaves like ranged_archer but the phasing cycle (toggling invincibility) is driven by Entity.update().
    // The AI just needs to handle standard ranged combat, phasing is transparent to the AI.
    private void setActionPhasingRanged() {
        setActionRanged();
    }
}
