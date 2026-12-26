package entity;

import java.util.ArrayList;

 import audio.SFX;
 import gfx.Color;
 import gfx.GdxRenderer;
 import gfx.Sprite;
 import gfx.geom.Rect;
 import main.GamePanel;
 import main.KeyHandler;
 import main.SkillTree;
 import object.OBJ_Arrow;

public class Player extends Entity {

    // Pre-allocated Color constants (avoid per-frame GC pressure)
    private static final Color COLOR_OVERDRIVE_AURA = new Color(255, 160, 90);
    private static final Color COLOR_COMBO_GOLDEN = new Color(255, 200, 80);
    private static final Color COLOR_COMBO_FIERY = new Color(255, 120, 50);
    private static final Color COLOR_COMBO_PALE = new Color(255, 220, 100);
    private static final Color COLOR_SHOCKWAVE_SPARK = new Color(255, 190, 90);
    private static final Color COLOR_VOID_SNARE = new Color(140, 110, 220);
    private static final Color COLOR_FROST_NOVA = new Color(150, 210, 255);
    private static final Color COLOR_OVERDRIVE_MSG = new Color(255, 185, 100);
    private static final Color COLOR_BLOOD_A = new Color(220, 35, 45);
    private static final Color COLOR_BLOOD_B = new Color(150, 20, 30);
    private static final Color COLOR_TELEPORT = new Color(100, 180, 255);
    private static final Color COLOR_DUST_LIGHT = new Color(165, 140, 105);
    private static final Color COLOR_DUST_DARK = new Color(140, 120, 90);
    private static final Color COLOR_DUST_WARM = new Color(180, 155, 120);
    private static final Color COLOR_DUST_PUFF = new Color(155, 135, 105);
    private static final Color COLOR_DUST_LAND = new Color(150, 130, 100);
    private static final Color COLOR_DMG_RED = new Color(255, 80, 60);
    private static final Color COLOR_DMG_GRAY = new Color(180, 180, 180);
    private static final Color COLOR_LEVELUP_MSG = new Color(255, 220, 110);
    private static final Color COLOR_LEVELUP_RING = new Color(160, 200, 255);

    private Sprite[][] hitFrames;    // getHit sprite sheet [dir][frame]
    private Sprite[][] deathFrames;  // death sprite sheet  [dir][frame]
    private Sprite[][] swimFrames;   // swimming sheet [dir][frame], only 2 frames/direction
    public boolean isSwimming = false; // see Swim
    public boolean playerDying = false;     // death animation in progress
    public int playerDeathCounter = 0;      // tick counter for death anim
    public int playerDeathFrame = 0;        // current death frame index
    private int hitAnimCounter = 0;          // tick counter for hit anim
    private int hitAnimFrame = 0;            // current hit frame index
    private int hitAnimDirection = DIR_DOWN;  // locked facing direction for hit anim
    public int deathDirection = DIR_DOWN;    // locked facing direction for death anim
    private static final int DEATH_HOLD_DELAY = 60;   // hold last frame before game over
    private static final int DEATH_TOTAL_FRAMES = 5;  // frames in death sheet per direction
    private static final int HIT_TOTAL_FRAMES = 4;    // frames in hit sheet per direction

    public final int maxInventorySize = 20;

    KeyHandler keyH;
    public int screenX;
    public int screenY;
    // Smooth camera: camScreenX/Y lerp toward the clamped target screenX/Y each tick
    private float camScreenX;
    private float camScreenY;
    private float camRestX, camRestY;                            // the same without the lean below

    // In a fight the camera leans a little towards the monsters and where the mouse aims.
    private static final float LEAN_X = 58f, LEAN_Y = 40f, LEAN_PACE = 0.075f;
    private static final int LEAN_TILES = 8;
    private float leanGoalX, leanGoalY, leanX, leanY;
    private boolean aimsByMouse;

    public int sinceArrival = 1000; // ticks since this map was entered
    private static final float CAM_LERP = 0.15f;
    public float getCamScreenX() { return camScreenX; }
    public float getCamScreenY() { return camScreenY; }

    /** Move the spot on screen the camera position is drawn at, while the world is drawn at another size. */
    public void setAnchor(int x, int y, float camX, float camY) {
        screenX = x;
        screenY = y;
        camScreenX = camX;
        camScreenY = camY;
    }
    public ArrayList<Entity> inventory = new ArrayList<>();
    public int hasKey = 0;
    public int hasArtefact = 0;
    public int hasGem = 0;
    public boolean attackCanceled = false;

    private int comboStep = 0;
    private int comboWindow = 0;     // frames remaining to chain next attack
    private static final int COMBO_WINDOW_MAX = 24;

    // A swing in ticks (60 a second), for each of the three steps of the combo. The blade hurts from
    // SWING_HIT for SWING_ACTIVE ticks, anything once; the next swing may start at SWING_CHAIN; walking
    // off ends it from SWING_FREE. A dash breaks it off at any time.
    private static final int[] SWING_HIT = {3, 3, 7}, SWING_ACTIVE = {5, 5, 6}, SWING_CHAIN = {13, 13, 21},
                               SWING_FREE = {11, 11, 18}, SWING_END = {18, 18, 26};
    private static final float[] SWING_LUNGE = {12f, 12f, 26f};  // px forward

    private enum Move { SWING, CUT, SPIN, THROW }
    private Move move = Move.SWING;

    // Attacking out of a dash. What it does depends on the weapon (DashAttack); the cut carries on through everything that is no wall.
    private static final int CUT_AFTER = 3, CUT_LATE = 8;        // ticks into a dash from which, and after it until which, an attack is a cut
    private static final int KILL_SAVES = 60;                    // ticks of its rest that a kill with it saves
    private static final int SECOND_STAB = 8;                    // ticks after the first
    private static final double SLAM_REACH = 1.45;               // tiles
    private DashAttack cut = DashAttack.CUT;                     // the one that is going on, or was last
    private int cutRests = 180;
    private double cutAngle;                                     // the way it goes; it strikes along attackAngle
    private boolean cutLanded;                                   // it has hit something
    private int flamesLaid;                                      // px of its way that burn already
    private static final int MISS_SLOWS = 20, READY_BLINKS = 24;
    private static final float HASTY_DAMAGE = 0.7f;              // of a swing out of a dash while the cut still rests
    private int cutCooldown = 0, readyBlink = 0;
    private int missSlow = 0;                                    // ticks left of stumbling after a cut that hit nothing
    private boolean hastySwing = false;
    private int cutFromX, cutFromY, cutPx;                       // where it began (worldX/worldY) and how far it goes
    private int sinceDash = 1000;

    // The spin: hold the attack, let go when the circle is full.
    private static final int CHARGE_TICKS = 34, CHARGE_SHOWS = 7;
    private static final int SPIN_HIT = 3, SPIN_ACTIVE = 12, SPIN_CHAIN = 21, SPIN_FREE = 19, SPIN_END = 27;
    private static final float SPIN_DAMAGE = 2.5f, SPIN_REACH = 1.25f;
    private Attack holding = Attack.NONE;                        // the attack whose button has been down since it was made
    private int charge = 0;
    private long chargeSeen;                                     // when that was last looked at: not across menus

    private enum Attack { NONE, KEY, MOUSE }
    private Attack nextAttack = Attack.NONE;                     // pressed early, done as soon as it can
    private WeaponTraits swing = WeaponTraits.PLAIN;             // of the weapon this swing began with; stretches the times above

    // A dash away from a blow that was about to land: the world slows down and the next swing hits twice as hard.
    private static final int CLOSE_CALL_TICKS = 13, SLOW_WORLD_TICKS = 48, FOCUS_TICKS = 110;
    private int focus = 0;                                       // ticks left to use it
    private boolean focusedSwing = false;
    private int swingStop = 0;                                   // ticks this swing has frozen the world for
    private boolean swingFlip = true;                            // every other swing goes the other way
    private float swingWalkX = 0f, swingWalkY = 0f;              // part of a pixel still to walk
    private float lungeDone = 0f, lungeStep = 0f;                // how far the swing has pushed, and how far in this tick
    private final java.util.Set<Entity> swingHits = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final CombatFx combatFx;

    // Free-aim attack angle (radians, atan2 convention), independent of the cardinal `direction`
    // field. `direction` stays cardinal for body sprite/frontal-armor/knockback/AI; `attackAngle`
    // drives the cone hitbox, the rotated slice VFX, and the attack kick.
    private double attackAngle = 0.0;
    public gfx.geom.Cone attackCone;
    private static final double ATTACK_CONE_RADIUS_SCALE = 1.35; // × tileSize
    private static final double ATTACK_CONE_HALF_ANGLE = Math.toRadians(55);
    // Knockback power cap for melee hits: total slide distance = power * 16px (see Entity's
    // KNOCKBACK_BURST_MULTIPLIER/KNOCKBACK_DECAY). Keeping it well under the attack cone's own
    // reach (ATTACK_CONE_RADIUS_SCALE * tileSize) means spamming hits on one target can't shove it
    // out of range between swings.
    private static final int MAX_KNOCKBACK_POWER = 2;

    /** Nearest-cardinal snap of a continuous angle, for body-sprite `direction` selection. */
    private static int angleToCardinal(double angleRad) {
        double deg = Math.toDegrees(angleRad);
        int sector = Math.floorMod(Math.round((float) (deg / 90f)), 4);
        return switch (sector) {
            case 0 -> DIR_RIGHT;
            case 1 -> DIR_DOWN;
            case 2 -> DIR_LEFT;
            default -> DIR_UP; // 3
        };
    }

    // Attack "kick", a brief forward impulse along attackAngle during the swing, collision-checked.
    private float kickOffsetX = 0f, kickOffsetY = 0f;

    public int levelUpChoice = 0;
    public String[] levelUpOptions;
    private int[] levelUpValues;
    public int skillPoints = 20;
    public final SkillTree skillTree = new SkillTree();

    public float meleeDamageMultiplier = 1f;
    public float damageTakenMultiplier = 1f;
    public boolean dashUnlocked = true;
    public int dashCooldownBonus = 0;
    public int teleportCooldownBonus = 0;
    public boolean shockwaveUnlocked = false;
    public boolean voidSnareUnlocked = false;
    public boolean frostNovaUnlocked = false;
    public boolean overdriveUnlocked = false;
    public boolean soulReaperUnlocked = false;
    public boolean berserkerFuryUnlocked = false;
    public boolean shadowStepUnlocked = false;
    public boolean manaSiphonUnlocked = false;
    public boolean manaShieldUnlocked = false;
    public boolean thornsUnlocked = false;
    public boolean secondWindUnlocked = false;
    public boolean secondWindAvailable = true;
    public boolean vampiricStrikeUnlocked = false;
    public boolean lastStandUnlocked = false;
    public boolean undyingWillUnlocked = false;
    public boolean thickSkinUnlocked = false;
    public int undyingWillCooldown = 0;

    public int levelUpBannerTimer = 0;
    public String levelUpBannerText = "";


    private boolean dashing = false;
    private int dashCounter = 0;
    private final int dashDuration = 10;  // frames (~0.17s, snappy burst)
    private int dashCooldown = 0;
    private final int dashCooldownMax = 72; // 1s once Windstep has taken its share
    private boolean dashParticle = false;
    private int evadeRecovery = 0;         // brief post-evade slowdown (footing)
    private static final int EVADE_RECOVERY_FRAMES = 3;
    private int shockwaveCooldown = 0;
    private int voidSnareCooldown = 0;
    private int frostNovaCooldown = 0;
    private int overdriveCooldown = 0;
    private int overdriveTimer = 0;

    private static final int SHOCKWAVE_COOLDOWN_MAX = 150;
    private static final int VOID_SNARE_COOLDOWN_MAX = 220;
    private static final int FROST_NOVA_COOLDOWN_MAX = 200;
    private static final int OVERDRIVE_COOLDOWN_MAX = 420;
    private static final int OVERDRIVE_DURATION = 180;

    // Visual-only offset during attacks (lean into the swing without moving hitbox)
    private int animOffsetX = 0;
    private int animOffsetY = 0;

    private final int idleStartDelayFrames = 120;

    // ── Player animations: frames + ms-per-frame bundled in AnimClip (built in get*Images()). ──
    // Player drives its own spriteNum for both walk and idle (draw reads spriteNum), so these are
    // Player-local. walk = LOOP (wrap), idle = LOOP_PINGPONG (bounce), matching the old counters.
    private gfx.AnimClip walkClip, idleClip, hitClip, deathClip;
    private float pWalkStateTime = 0f, pIdleStateTime = 0f;
    private static final float PDT = 1f / 60f;
    private int idleDelayCounter = 0;
    private boolean movingThisFrame = false;
    private boolean wasMovingLastFrame = false;

    // Wind-down: play 2 more walk frames after keys released before going idle
    private boolean windingDown = false;
    private int windDownFramesLeft = 0;
    private int windDownCounter = 0;
    private static final int WIND_DOWN_FRAMES = 2;

    // Physics-based movement: F_D = 0.5 * rho * v^2 * C_D * A
    // rho=1.225 kg/m^3, C_D=1.0, A=0.5 m^2, mass=60 kg, scaled to pixel/frame units.
    private static final float PLAYER_MASS  = 60f;    // kg
    private static final float DRAG_K       = 1.44f;  // 0.5 * rho * C_D * A, tuned to pixel space
    private static final float DRIVE_ACCEL  = 0.4f;   // px/frame^2 drive force per unit mass while key held
    // Pure quadratic drag (k*v^2) vanishes as v->0, so the glide never actually finishes decelerating
    // and the player coasts for seconds. A flat minimum brake keeps the stop crisp at low speed.
    private static final float MIN_STOP_DRAG = 0.18f;  // px/frame^2 floor applied only while coasting
    private float currentSpeed = 0f;
    private float inertiaVelX = 0f;
    private float inertiaVelY = 0f;

    // Wind: a real force vector sampled from the map's WindField, applied as F/mass per frame.
    // Only the component along the player's movement axis is used (tailwind faster / headwind
    // slower), the sideways component is discarded so the player is never pushed off-course.
    private static final float WIND_FORCE_SCALE = 9.0f; // converts WindField strength (0..1) to px/frame^2 force
    // The "inertia hitbox", the body area the wind pushes on. Larger than the collision solidArea
    // so it is visually balanced with the on-screen player sprite (a person-sized sail, not just feet).
    private final Rect inertiaArea = new Rect();

    public Player(GamePanel gp, KeyHandler keyH) {
        super(gp);
        combatFx = new CombatFx(gp, this);
        this.keyH = keyH;
        screenX = gp.screenWidth / 2 - (gp.tileSize / 2);
        screenY = gp.screenHeight / 2 - (gp.tileSize / 2);
        solidArea = new Rect();
        solidArea.x = gp.tileSize * 20 / 64;   // 20px at 64px tile, scales proportionally
        solidArea.y = gp.tileSize * 22 / 64;   // 22px at 64px tile
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        solidArea.width  = gp.tileSize * 24 / 64;  // 24px at 64px tile
        solidArea.height = gp.tileSize * 22 / 64;  // 22px at 64px tile
        feetArea.setBounds(solidArea.x, gp.tileSize * 44 / 64, solidArea.width, gp.tileSize * 18 / 64);
        // Inertia/wind hitbox: covers most of the on-screen body so wind pushes on a
        // person-sized area, not just the feet. ~44px wide × ~52px tall at a 64px tile.
        inertiaArea.x = gp.tileSize * 10 / 64;
        inertiaArea.y = gp.tileSize *  8 / 64;
        inertiaArea.width  = gp.tileSize * 44 / 64;
        inertiaArea.height = gp.tileSize * 52 / 64;
        setDefaultValues();
    }

    public void setDefaultValues() {
        letGo();
        thrown.forget();
        strongArmUnlocked = callBackUnlocked = quickHandsUnlocked = false;
        wantsThrow = throwRests = quickRests = 0;
        worldX = 0;
        worldY = 0;
        defaultSpeed = 5;
        speed = defaultSpeed;
        currentSpeed = 0f;
        inertiaVelX = 0f;
        inertiaVelY = 0f;
        direction = DIR_DOWN;
        level = 1;
        maxLife = 10;
        life = maxLife;
        strenght = 2;
        dexterity = 1;
        exp = 0;
        nextLevelExp = 5;
        coin = 0;
        maxMana = 3;
        mana = maxMana;
        // The whole tree costs 50 points and each level-up grants +1, so the starting budget has
        // to stay well under 50 or every node is unlockable at once and the build choices vanish.
        skillPoints = 5;
        meleeDamageMultiplier = 1f;
        damageTakenMultiplier = 1f;
        dashUnlocked = false;
        dashCooldownBonus = 0;
        teleportCooldownBonus = 0;
        shockwaveUnlocked = false;
        voidSnareUnlocked = false;
        frostNovaUnlocked = false;
        overdriveUnlocked = false;
        soulReaperUnlocked = false;
        berserkerFuryUnlocked = false;
        shadowStepUnlocked = false;
        manaSiphonUnlocked = false;
        manaShieldUnlocked = false;
        thornsUnlocked = false;
        secondWindUnlocked = false;
        secondWindAvailable = true;
        vampiricStrikeUnlocked = false;
        lastStandUnlocked = false;
        undyingWillUnlocked = false;
        thickSkinUnlocked = false;
        hurtRest = 0.5f;
        cutCooldown = readyBlink = missSlow = 0;
        flames.clear();
        undyingWillCooldown = 0;
        levelUpBannerTimer = 0;
        levelUpBannerText = "";
        shockwaveCooldown = 0;
        voidSnareCooldown = 0;
        frostNovaCooldown = 0;
        overdriveCooldown = 0;
        overdriveTimer = 0;
        currentWeapon = null;
        currentShield = null;
        inventory.clear();
        skillTree.reset();
        projectile = new OBJ_Arrow(gp);
        attack = getAttack();
        defense = getDefense();
        getPlayerImages();
        getPlayerIdleImages();
        getPlayerAttackImages();
        getPlayerHitImages();
        getPlayerDeathImages();
        getPlayerSwimImages();
        getPlayerClimbImages();
        getPlayerPushImages();
        setItems();
        setDialogue();
    }

    private void setItems() {
        // Equipment is set but not added to inventory at game start
    }

    private void setDialogue() {
        ensureDialogues()[0][0] = "You are level " + level + " now!\n" + "Your stats have increased, keep going!";
    }

    public void setDefaultPositions() {
        if (gp.mapManager.defaultSpawnCol >= 0 && gp.mapManager.defaultSpawnRow >= 0) {
            // Nudge out of collision if the map's default spawn tile sits inside a wall,
            // so new-game start never leaves the player stuck (matches the MP server).
            int[] sp = gp.mapManager.safeSpawn(
                gp.mapManager.defaultSpawnCol, gp.mapManager.defaultSpawnRow);
            worldX = sp[0] * gp.tileSize;
            worldY = sp[1] * gp.tileSize;
        } else {
            worldX = (int)(gp.tileSize * 24.5);
            worldY = (int)(gp.tileSize * 15.5);
        }
        direction = DIR_DOWN;
        currentSpeed = 0f;
        inertiaVelX = 0f;
        inertiaVelY = 0f;
        snapCamera();
    }

    /** Instantly snaps the smooth camera to its default position, call after a window resize
 * to avoid the camera lerping from the old position to the new screen centre. */
    public void snapCamera() {
        int mapPixelW = gp.tileM.currentMapCols * gp.tileSize;
        int mapPixelH = gp.tileM.currentMapRows * gp.tileSize;
        int defaultScreenX = gp.screenWidth  / 2 - gp.tileSize / 2;
        int defaultScreenY = gp.screenHeight / 2 - gp.tileSize / 2;

        if (mapPixelW <= gp.screenWidth) {
            camScreenX = worldX + (gp.screenWidth - mapPixelW) / 2f;
        } else {
            int offX = worldX - defaultScreenX;
            if (offX < 0)                               camScreenX = worldX;
            else if (offX > mapPixelW - gp.screenWidth) camScreenX = worldX - (mapPixelW - gp.screenWidth);
            else                                         camScreenX = defaultScreenX;
        }

        if (mapPixelH <= gp.screenHeight) {
            camScreenY = worldY + (gp.screenHeight - mapPixelH) / 2f;
        } else {
            int offY = worldY - defaultScreenY;
            if (offY < 0)                                camScreenY = worldY;
            else if (offY > mapPixelH - gp.screenHeight) camScreenY = worldY - (mapPixelH - gp.screenHeight);
            else                                          camScreenY = defaultScreenY;
        }

        camRestX = camScreenX;
        camRestY = camScreenY;
        leanGoalX = leanGoalY = leanX = leanY = 0f;
        screenX = Math.round(camScreenX);
        screenY = Math.round(camScreenY);
    }

    public void setPlayerStats(int life, int strenght, int dexterity, int speed, int mana) {
        this.maxLife = life;
        this.life = this.maxLife;
        this.strenght = strenght;
        this.dexterity = dexterity;
        this.speed = speed;
        this.maxMana = mana;
        this.mana = this.maxMana;
        this.attack = getAttack();
        this.defense = getDefense();
    }

    public void restoreLifeAndMana() {
        life = maxLife;
        mana = maxMana;
        playerDying = false;
        playerDeathCounter = 0;
        playerDeathFrame = 0;
        hitAnimCounter = 0;
        hitAnimFrame = 0;
    }

    /**
     * Adaugam un sistem de incarcare a unui spritesheet cu un numar variabil de cadre pe rand.
     */
    private void getPlayerImages() {
        int[] framesPerRow = {8, 8, 8, 7};
        walkFrames = loadSheetVariable("/res/player/player_walking-sheet_test", framesPerRow);
        walkClip = new gfx.AnimClip(walkFrames, 200, com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP);
    }

    public void getPlayerAttackImages() {
        int[] a = {5, 5, 5, 5};
        Sprite[][] raw = loadSheetVariable("/res/player/player_attacking_test", a);
        attackFrames = new Sprite[4][];
        attackFrames[DIR_DOWN]  = raw[0];
        attackFrames[DIR_LEFT]  = raw[1];
        attackFrames[DIR_RIGHT] = raw[2];
        attackFrames[DIR_UP]    = raw[3];
        attackFrames2 = attackFrames;
        attackFrames3 = attackFrames;

    }

    private void getPlayerHitImages() {
        int[] framesPerRow = {4, 4, 4, 4};
        Sprite[][] frames = loadSheetVariable("/res/player/Player_getHit", framesPerRow);
        hitFrames = new Sprite[4][];
        hitFrames[DIR_UP]    = frames[0];
        hitFrames[DIR_RIGHT] = frames[3];
        hitFrames[DIR_DOWN]  = frames[1];
        hitFrames[DIR_LEFT]  = frames[2];
        hitClip = new gfx.AnimClip(hitFrames, 100, com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP);
    }

    private int hitTicksPerFrame() { return Math.max(1, Math.round(hitClip.frameMs * 60f / 1000f)); }

    private void getPlayerDeathImages() {
        int[] framesPerRow = {5, 5, 5, 5};
        Sprite[][] frames = loadSheetVariable("/res/player/Player_death", framesPerRow);
        deathFrames = new Sprite[4][];
        deathFrames[DIR_DOWN]  = frames[0];
        deathFrames[DIR_RIGHT] = frames[2];
        deathFrames[DIR_UP]    = frames[1];
        deathFrames[DIR_LEFT]  = frames[3];
        deathClip = new gfx.AnimClip(deathFrames, 167, com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP);
    }

    private int deathTicksPerFrame() { return Math.max(1, Math.round(deathClip.frameMs * 60f / 1000f)); }

    private void getPlayerSwimImages() {
        int[] framesPerRow = {2, 2, 2, 2};
        Sprite[][] frames = loadSheetVariable("/res/player/player_swimming", framesPerRow);
        swimFrames = new Sprite[4][];
        swimFrames[DIR_DOWN]  = frames[1];
        swimFrames[DIR_UP]    = frames[0];
        swimFrames[DIR_LEFT]  = frames[2];
        swimFrames[DIR_RIGHT] = frames[3];
    }

    /** One that was painted for it is used if it is there: rows as in the walking sheet. */
    private void getPlayerPushImages() {
        String path = "/res/player/player_pushing";
        Sprite sheet = util.ResourceCache.loadImageIfPresent(path + ".png");
        int n = sheet == null ? 0 : Math.max(1, sheet.getWidth() * 4 / Math.max(1, sheet.getHeight()));
        pushFrames = sheet == null ? null : loadSheetVariable(path, new int[] { n, n, n, n });
    }

    private void getPlayerClimbImages() { climbFrames = loadSheetVariable("/res/player/player_climbing", new int[] { 4, 4, 4 }); }

    private Sprite getSwimFrame(int dir, int frame) {
        if (swimFrames == null || dir < 0 || dir >= swimFrames.length || swimFrames[dir] == null
                || swimFrames[dir].length == 0) return null;
        int len = swimFrames[dir].length;
        int idx = Math.floorMod(frame - 1, len);
        return swimFrames[dir][idx];
    }

    private void getPlayerIdleImages() {
        int[] framesPerRow = {6, 6, 6, 6};
        Sprite[][] frames = loadSheetVariable("/res/player/Player_idle-sheet", framesPerRow);
        idleFrames = new Sprite[4][];
        idleFrames[DIR_UP]    = frames[0];
        idleFrames[DIR_DOWN]  = frames[1];
        idleFrames[DIR_LEFT]  = frames[2];
        idleFrames[DIR_RIGHT] = frames[3];
        idleClip = new gfx.AnimClip(idleFrames, 175, com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP_PINGPONG);
    }

    @Override
    public void update() {
        if (levelUpBannerTimer > 0) levelUpBannerTimer--;

        swim.look();

        if (updateDeathAnimation()) return;   // death consumes the frame
        updateHitAnimation();
        updateInvincibility();                // here, so that it also runs out in the middle of a swing
        combatFx.update();
        tickFires();
        tickShadow();
        freezeForDialogueOrCutscene();
        if (gp.fall.hasHero()) {
            tickCooldownsAndTimers();
            thrown.update();
            keyH.enterPressed = keyH.dashPressed = gp.mouseH.leftClicked = false;
            gp.fall.tickHero();
            updateCamera();
            return;
        }
        if (hop.isOn()) {
            tickCooldownsAndTimers();
            thrown.update();
            keyH.enterPressed = keyH.dashPressed = gp.mouseH.leftClicked = false;
            movingThisFrame = true;
            hop.update();
            updateCamera();
            return;
        }
        if (swim.isBusy()) {
            tickCooldownsAndTimers();
            thrown.update();
            keyH.enterPressed = keyH.dashPressed = gp.mouseH.leftClicked = false;
            movingThisFrame = true;
            swim.update(keyH.leftPressed, keyH.rightPressed, keyH.upPressed, keyH.downPressed);
            updateCamera();
            return;
        }
        if (tickKnockback()) return;          // knockback burst consumes the frame, smooth decay
        tickEnvironmentRecoil();
        updateDashAndEvade();
        updateCharge();
        tickCooldownsAndTimers();
        handleAbilityInputs();
        tickComboWindow();
        lookForHighGrass();
        thrown.update();
        updateThrow();
        bow.update();
        if (updateAttackingOrMovement()) return; // returns true when input is locked mid-frame
        if (bow.isPulling()) turnTo(bow.aim());
        updateCamera();
    }

    private tile.IT_GrassPatch hiddenIn;   // the high grass they stand in, or null
    private int shownAt = -1000;           // when they last drew a weapon

    /** In high grass, and it is a while since the last blow: monsters notice them later. */
    public boolean inHighGrass() { return hiddenIn != null && gp.ticks() - shownAt > 90; }

    /** Where the feet are, like {@link #solidArea}, which is at the waist: for all things that stand on the ground, but not for walls (maps are drawn for those). */
    public final gfx.geom.Rect feetArea = new gfx.geom.Rect();
    /** Walking into a hole in a wall: the line right before that wall. Otherwise 0. */
    public int inHole() {
        gfx.geom.Rect feet = ground();
        for (tile.interactiveTile t : gp.iTile) if (t instanceof tile.Hole w && w.leadsAway() && !w.covers() && w.way().intersects(feet)) return w.bottom() + 1;
        return 0;
    }

    @Override public gfx.geom.Rect ground() { return new gfx.geom.Rect(worldX + feetArea.x, worldY + feetArea.y, feetArea.width, feetArea.height); }

    /** Whether the feet are in high grass. */
    private void lookForHighGrass() {
        if (attacking || thrown.isAway() && thrown.isBusy()) shownAt = gp.ticks();
        hiddenIn = null;
        int x = getCenterX(), y = worldY + feetArea.y + feetArea.height / 2;
        for (Entity e : gp.iTile) if (e instanceof tile.IT_GrassPatch plant && plant.hides() && plant.isAt(x, y) && plant.isUp() && plant.flat() < 0.75f && !gp.eHandler.secrets.decks.apart(this, plant)) hiddenIn = plant;
    }

    /** Advances the death animation and triggers game-over. Returns true while dying (frame consumed). */
    private boolean updateDeathAnimation() {
        if (!playerDying) return false;
        hop.stop();
        swim.stop();
        playerDeathCounter++;
        int frameIndex = playerDeathCounter / deathTicksPerFrame();
        if (frameIndex < DEATH_TOTAL_FRAMES) {
            playerDeathFrame = frameIndex;
        } else {
            playerDeathFrame = DEATH_TOTAL_FRAMES - 1; // hold last frame
            // After holding the last frame for DEATH_HOLD_DELAY, trigger game over
            int holdTick = playerDeathCounter - (DEATH_TOTAL_FRAMES * deathTicksPerFrame());
            if (holdTick >= DEATH_HOLD_DELAY) {
                if (gp.gameState != GamePanel.gameOverState) {
                    gp.ui.commandNum = 0;
                }
                gp.gameState = GamePanel.gameOverState;
                gp.stopMusic();
                if (!gp.deathSoundPlayed) {
                    gp.playSE(4);
                    gp.deathSoundPlayed = true;
                }
            }
        }
        return true; // block all movement/combat during death
    }

    private void updateHitAnimation() {
        if (hitAnimCounter <= 0) return;
        hitAnimCounter--;
        int spd = hitTicksPerFrame();
        hitAnimFrame = (HIT_TOTAL_FRAMES - 1) - (hitAnimCounter / spd);
        if (hitAnimFrame >= HIT_TOTAL_FRAMES) hitAnimFrame = HIT_TOTAL_FRAMES - 1;
        if (hitAnimFrame < 0) hitAnimFrame = 0;
    }

    private void freezeForDialogueOrCutscene() {
        if (gp.gameState != GamePanel.dialogueState && gp.gameState != GamePanel.cutsceneState) return;
        endSwing();
        spriteNum = 1;
        idleDelayCounter = 0;
        movingThisFrame = false;
    }

    /**
     * Keeps the player's idle animation playing while dialogue or the inventory/character screen
 * has locked out input, {@link #update()} (and thus {@link #freezeForDialogueOrCutscene()}
     * and {@link #updateIdleSprite()}) doesn't run in those states, so without this the sprite
     * would hold whatever frame it was on the instant the menu opened. Safe to call every frame;
     * does not touch movement/attack state.
     */
    public void tickIdleWhileMenuOpen() {
        if (attacking) endSwing();
        movingThisFrame = false;
        updateIdleSprite();
    }

    /** Dash trigger, dash physics (with shadow-step strike), and the post-dash evade recovery. */
    private void updateDashAndEvade() {
        if (worldX != wasX || worldY != wasY) wayAngle = Math.atan2(worldY - wasY, worldX - wasX);
        wasX = worldX;
        wasY = worldY;
        if (dashUnlocked && keyH.dashPressed && dashCooldown == 0 && !dashing && evadeRecovery == 0 && !climber.isHolding()) {
            if (attacking) endSwing(); // a dash gets you out of any swing
            dashing = true;
            letGo();
            learned("dash");
            dashCounter = dashDuration;
            dashCooldown = getDashCooldownMax();
            invincible = true;
            keyH.dashPressed = false;
            if (isCloseCall()) perfectDodge();
            if (isSwimming) spawnSplashBurst(); else spawnBobBurst();
            gp.playSE(SFX.DASH, 1f, isSwimming ? 0.75f : 1f);
            currentSpeed = defaultSpeed; // start dash from full speed, bypassing ramp-up
            inertiaVelX = 0f;
            inertiaVelY = 0f;
        }
        if (dashing) {
            float t = Math.max(0f, Math.min(1f, (dashDuration - dashCounter) / (float)Math.max(1, dashDuration)));
            float burstStrength = isSwimming ? 1.4f : 3.2f; // dashing through water is much weaker
            float speedMultiplier = burstStrength * (1f - t * t);  // burst → decel
            speed = Math.max(defaultSpeed + 1, Math.round(defaultSpeed * speedMultiplier));
            invincible = true;
            invincibleCounter = 0;  // hold i-frames during evade
            dashCounter = climber.isHolding() ? 0 : dashCounter - 1;
            gp.stirring.rush(getCenterX(), worldY + gp.tileSize - 10, wayAngle, gp.tileSize * 0.95, 1f, environment.Stirring.SHORT + 10);
            if (isSwimming && dashCounter % 3 == 0) Bits.foam(gp, getCenterX(), worldY + gp.tileSize - 14, 3);
            if (keyH.enterPressed) { // do not let it stop the dash, strike out of it
                nextAttack = Attack.KEY;
                keyH.enterPressed = false;
            }
            sinceDash = 0;
            boolean strike = dashDuration - dashCounter >= (cutCooldown == 0 ? CUT_AFTER : dashDuration) && currentWeapon != null && (nextAttack != Attack.NONE || gp.mouseH.leftClicked);
            if (dashCounter <= 0 || strike) {
                dashing = false;
                if (!strike) step(1.5f);
                speed = Math.max(1, defaultSpeed - 1); // brief heavy landing
                evadeRecovery = EVADE_RECOVERY_FRAMES;
                invincibleCounter = 54;
                if (shadowStepUnlocked) applyShadowStepStrike();
                if (strike) {
                    Attack by = nextAttack != Attack.NONE ? nextAttack : Attack.MOUSE;
                    gp.mouseH.leftClicked = false;
                    startSwing(by);              // becomes a cut
                }
                nextAttack = Attack.NONE;
            }
        } else if (sinceDash < 1000) {
            sinceDash++;
        }
        if (evadeRecovery > 0) {
            evadeRecovery--;
            if (evadeRecovery == 0) {
                speed = defaultSpeed;
            }
        }
    }

    private boolean isCloseCall() {
        boolean close = false;
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying || !m.strikesSoon(CLOSE_CALL_TICKS)) continue;
            m.wasDodged();
            close = true;
        }
        for (Entity p : gp.projectilesList) if (p != null && p.strikesSoon(CLOSE_CALL_TICKS)) close = true;
        return close;
    }

    private void perfectDodge() {
        focus = FOCUS_TICKS;
        dashCooldown = Math.min(dashCooldown, 20);
        if (sessionPlayerId() < 0) gp.slowWorld(SLOW_WORLD_TICKS); // not while others play along
        combatFx.ring(getCenterX(), getCenterY());
        gp.playSE(SFX.DODGE, 1.2f, 1f);
    }

    /** A monster is about to strike: show it. */
    public void warnOf(Entity monster) {
        combatFx.warn(monster);
        double far = Math.hypot(monster.getCenterX() - getCenterX(), monster.getCenterY() - getCenterY()) / gp.tileSize;
        if (far < 7) gp.playSE(SFX.WARN, 1f - (float) far / 9f, 1f);
    }

    /** On dash end (if unlocked), strike any monsters within 2 tiles of the player. */
    private void applyShadowStepStrike() {
        for (int si = 0; si < gp.monster.length; si++) {
            Entity m = gp.monster[si];
            if (m != null && m.alive && !m.dying && !m.isInvincibleTo(sessionPlayerId())) {
                int sdx = Math.abs(getCenterX() - m.getCenterX());
                int sdy = Math.abs(getCenterY() - m.getCenterY());
                if (sdx < gp.tileSize * 2 && sdy < gp.tileSize * 2) {
                    int dmg = Math.max(1, Math.round(attack * 0.6f * getTotalMeleeMultiplier()) - m.defense);
                    m.life -= dmg;
                    m.invincible = true;
                    m.invincibleOwnerPid = sessionPlayerId();
                    m.hitFlashCounter = 6;
                    m.damageReaction();
                    spawnDamageNumber(m, dmg, false);
                    if (m.life <= 0) killMonster(m);
                    // Sync mob damage to other players in multiplayer
                    if (gp.mpClient != null && gp.mpClient.isConnected()) {
                        gp.mpClient.sendMobDamage(si, dmg, m.life, m.maxLife, m.name);
                    }
                    if (gp.bleSession != null && gp.bleSession.isActive()) {
                        gp.bleSession.sendMobDamage(si, dmg, m.life, m.maxLife);
                    }
                }
            }
        }
        gp.screenShake.shakeLight();
    }

    /** Decrement all per-frame cooldowns/timers and apply the overdrive aura + speed reset. */
    private void tickCooldownsAndTimers() {
        if (dashCooldown > 0) dashCooldown--;
        if (readyBlink > 0) readyBlink--;
        if (missSlow > 0) missSlow--;
        if (cutCooldown > 0 && --cutCooldown == 0) readyBlink = READY_BLINKS;
        if (focus > 0) focus--;
        if (sinceArrival < 1000) sinceArrival++;
        if (expGlow > 0) expGlow--;
        tickGold();

        // (invincibility alpha handled in draw)

        if (shockwaveCooldown > 0) shockwaveCooldown--;
        if (voidSnareCooldown > 0) voidSnareCooldown--;
        if (frostNovaCooldown > 0) frostNovaCooldown--;
        if (overdriveCooldown > 0) overdriveCooldown--;
        if (undyingWillCooldown > 0) undyingWillCooldown--;

        if (slowedTimer > 0 && --slowedTimer == 0) slowed = false;
        if (rootedTimer > 0 && --rootedTimer == 0) rooted = false;

        if (overdriveTimer > 0) {
            overdriveTimer--;
            if (!dashing) {
                speed = defaultSpeed + 1 + bootSpeed();
            }
            if (overdriveTimer % 20 == 0) {
                Particle aura = gp.particlePool.get();
                aura.setWithPosition(this, this, COLOR_OVERDRIVE_AURA, 4, 2, 14, 0, -1, Particle.STYLE_SPARK);
                gp.particleList.add(aura);
            }
        } else if (!dashing) {
            speed = defaultSpeed + bootSpeed();
        }
    }

    /** Boots work as long as they are in the bag. */
    private int bootSpeed() { return countOf("boots") > 0 ? 1 : 0; }

    private void tickComboWindow() {
        if (comboWindow > 0) comboWindow--;
        if (comboWindow <= 0 && !attacking) comboStep = 0;
    }

    /**
     * The main combat/movement branch. When mid-attack, runs the lunge + coin scan; otherwise runs
     * the full movement/wind/inertia physics, interaction, and mouse/projectile actions.
     * Returns true when input is locked (frame consumed before the camera update).
     */
    private boolean updateAttackingOrMovement() {
        if (attacking && !attackCanceled) {
            updateAttackingState();
            return false;
        }

        if (gp.inputLocked) return true;
        if (pulling != null) {
            updatePull();
            return false;
        }

        climber.look();
        if (climber.isHolding()) keyH.dashPressed = false;
        boolean canMove = !rooted;
        boolean movingUp    = canMove && keyH.upPressed;
        boolean movingDown  = canMove && keyH.downPressed;
        boolean movingLeft  = canMove && keyH.leftPressed;
        boolean movingRight = canMove && keyH.rightPressed;
        // During a dash the burst must propel the player even if they've released the movement key
        // (a dash is a committed lunge, not a hold-to-move). Force motion in the facing direction
        // so the dash always travels; without this the speed boost applied above did nothing when
        // no direction key was held, which is why the dash "did nothing".
        if (dashing && canMove && !movingUp && !movingDown && !movingLeft && !movingRight) {
            switch (direction) {
                case DIR_UP    -> movingUp    = true;
                case DIR_DOWN  -> movingDown  = true;
                case DIR_LEFT  -> movingLeft  = true;
                case DIR_RIGHT -> movingRight = true;
            }
        }
        if (!gp.eHandler.secrets.decks.isEmpty() && !dashing && canMove) { // along the rock to a ladder
            int[] lead = gp.eHandler.secrets.decks.lead(this, movingRight == movingLeft ? 0 : movingRight ? 1 : -1, movingDown == movingUp ? 0 : movingDown ? 1 : -1);
            if (lead != null) {
                if (lead.length > 2) movingLeft = movingRight = false;
                if (lead[0] != 0) { movingLeft = lead[0] < 0; movingRight = lead[0] > 0; }
                if (lead[1] != 0) { movingUp = lead[1] < 0; movingDown = lead[1] > 0; }
            }
        }
        if (isSwimming && !dashing) {
            int[] way = swim.leans((movingRight ? 1 : 0) - (movingLeft ? 1 : 0), (movingDown ? 1 : 0) - (movingUp ? 1 : 0));
            if (way == null) return false;
            movingLeft = way[0] < 0;
            movingRight = way[0] > 0;
            movingUp = way[1] < 0;
            movingDown = way[1] > 0;
        } else if (dashing ? swim.dives((movingRight ? 1 : 0) - (movingLeft ? 1 : 0), (movingDown ? 1 : 0) - (movingUp ? 1 : 0))
            : swim.slips(movingLeft, movingRight, movingUp, movingDown, canMove && !climber.isHolding() && gp.games.running() == null && gp.gameState == GamePanel.playState)) return false;
        boolean movingH = movingLeft || movingRight;
        boolean movingV = movingUp   || movingDown;
        boolean moving  = movingH    || movingV;
        movingThisFrame = moving;
        if (moving) learned("move");

        if (moving) {
            // Vertical direction takes priority for diagonals (walk up/down anim while strafing)
            if      (movingUp)    direction = DIR_UP;
            else if (movingDown)  direction = DIR_DOWN;
            else if (movingLeft)  direction = DIR_LEFT;
            else if (movingRight) direction = DIR_RIGHT;
        }

        if (moving || keyH.enterPressed) {
            windingDown = false;
            idleDelayCounter = 0;

            // Accelerate currentSpeed toward target speed
            float targetSpeed = speed;
            if (slowed && !dashing) targetSpeed *= 0.5f;
            if (isCharging() && !dashing) targetSpeed *= 0.65f;
            if (missSlow > 0 && !dashing) targetSpeed *= 0.4f;
            if (bow.isPulling() && !dashing) targetSpeed *= 0.45f;
            if (!dashing && climber.isOnSteps()) targetSpeed *= climber.pace();
            if (!dashing && isSwimming) {
                targetSpeed *= 0.6f;
            }
            if (dashing) {
                // Dash is a burst, not a driven walk: snap straight to the dash speed. The quadratic
                // air-drag model below has a terminal velocity of ~4 px/frame (0.4 = 0.024*v²), which
                // is BELOW walking speed, so ramping toward it made the dash feel like normal walking.
                // Bypassing drag here is what makes the dash actually lunge forward.
                currentSpeed = targetSpeed;
            } else if (climber.isHolding()) {
                currentSpeed = targetSpeed * climber.pace(); // from hold to hold, it does not glide
            } else if (isSwimming) {               // water gives way slowly, and lets one glide on
                currentSpeed = currentSpeed > targetSpeed ? Math.max(targetSpeed, currentSpeed - 0.09f) : Math.min(targetSpeed, currentSpeed + 0.11f);
            } else {
                // Drive force accelerates toward target; air drag (quadratic) opposes motion.
                float drag = DRAG_K * currentSpeed * currentSpeed / PLAYER_MASS;
                currentSpeed = Math.min(targetSpeed, currentSpeed + DRIVE_ACCEL - drag);
            }

            // Wind: project the wind force onto the player's movement direction only.
            // Tailwind (force aligned with motion) adds speed; headwind subtracts it.
            // The perpendicular component is discarded, no sideways shove.
            float windAccel = climber.isHolding() ? 0f : windForceAlongMovement(movingLeft, movingRight, movingUp, movingDown);
            currentSpeed = Math.max(0.5f, currentSpeed + windAccel);
            // Allow tailwind to push the player past their normal top speed (capped).
            currentSpeed = Math.min(currentSpeed, targetSpeed + Math.max(0f, windAccel) * 6f);

            // Diagonal: scale each axis by 1/√2 so total speed equals cardinal
            boolean diagonal = movingH && movingV;
            int sx = diagonal ? Math.max(1, Math.round(currentSpeed * 0.7071f)) : Math.max(1, Math.round(currentSpeed));
            int sy = sx;

            // Build velocity vector from current keys
            float csX = currentSpeed;
            float csY = currentSpeed;
            if (diagonal) {
                csX = Math.max(0.5f, csX * 0.7071f);
                csY = Math.max(0.5f, csY * 0.7071f);
            }

            inertiaVelX = movingLeft ? -csX : movingRight ? csX : 0f;
            inertiaVelY = movingUp   ? -csY : movingDown  ? csY : 0f;

            int wasX = worldX, wasY = worldY;
            if (movingH && !keyH.enterPressed) moveAxis(movingLeft ? DIR_LEFT : DIR_RIGHT, movingLeft ? -sx : sx, 0);
            else if (!movingH) { inertiaVelX = 0f; }

            if (movingV && !keyH.enterPressed) moveAxis(movingUp ? DIR_UP : DIR_DOWN, 0, movingUp ? -sy : sy);
            else if (!movingV) { inertiaVelY = 0f; }

            if (movingH != movingV && !keyH.enterPressed && worldX == wasX && worldY == wasY && !climber.isHolding()) slip(movingLeft ? -sx : movingRight ? sx : 0, movingUp ? -sy : movingDown ? sy : 0);

            // Restore final facing direction after axis checks
            if      (movingUp)    direction = DIR_UP;
            else if (movingDown)  direction = DIR_DOWN;
            else if (movingLeft)  direction = DIR_LEFT;
            else if (movingRight) direction = DIR_RIGHT;
            if (climber.isHolding()) {
                direction = climber.facing();
                if (moving) climber.moved(movingDown);
            }

            if (!dashing && !isSwimming && !isCharging() && !keyH.enterPressed && gp.ticks() - pushedAt > 40 && hop.lean(movingLeft, movingRight, movingDown, movingUp)) {
                currentSpeed = 0f;
                return false;
            }

            collisionOn = false;
            gp.cChecker.checkTile(this);
            int objIndex = gp.cChecker.checkObject(this, true);
            gp.nearbyInteractable = null;
            pickUpObject(objIndex);
            if (gp.nearbyInteractable == null) reachObject();
            int npcIndex = gp.cChecker.checkEntity(this, gp.npc);
            interactNPC(npcIndex);
            int monsterIndex = gp.cChecker.checkEntity(this, gp.monster);
            contactMonster(monsterIndex);
            gp.cChecker.checkEntity(this, gp.iTile);
            gp.eHandler.checkEvent();

            if (keyH.enterPressed && !attackCanceled && !dashing && currentWeapon != null) startSwing(Attack.KEY);
            attackCanceled = false;
            keyH.enterPressed = false;
            if (!wasMovingLastFrame) {
                if (!isSwimming && !climber.isHolding()) spawnBobParticle(1);
                footstepParticleCounter = 0;
                pWalkStateTime = 0f; // restart the walk cycle cleanly on movement start
            }
            wasMovingLastFrame = true;
            if (!isPushing()) updateSprite();
            if (!isPushing() && !dashing && !isSwimming && !climber.isHolding()) {
                footstepParticleCounter++;
                int bobInterval = Math.max(2, 48 / Math.max(1, speed)) * 4;
                if (footstepParticleCounter >= bobInterval) {
                    footstepParticleCounter = 0;
                    spawnBobParticle(1);
                }
            }

        } else {
            footstepParticleCounter = 0;
            if (climber.isHolding()) currentSpeed = 0f;
            applyInertiaGlide();
            updateWindDownOrIdle();
        }

        swim.floats(moving);
        fireMouseAttackIfRequested();
        return false;
    }

    /** Mid-attack: remember the next press, swing, and let the player keep walking slowly. */
    private void updateAttackingState() {
        if (keyH.enterPressed) {
            nextAttack = Attack.KEY;
            keyH.enterPressed = false;
        }
        if (gp.mouseH.leftClicked) {
            nextAttack = Attack.MOUSE;
            gp.mouseH.leftClicked = false;
        }
        attacking();
        walkWhileSwinging();
        // Going back to walking starts from this, not from a standstill.
        currentSpeed = Math.min(currentSpeed, defaultSpeed * 0.6f);
        movingThisFrame = false;
        // Still scan the tile/entity the player is standing on so pickups/coins under the lunge
        // register, but don't apply any positional key movement.
        collisionOn = false;
        int iTileIndex = gp.cChecker.checkEntity(this, gp.iTile);
        if (iTileIndex != 999 && gp.iTile[iTileIndex] != null
                && gp.iTile[iTileIndex] instanceof tile.IT_Coins) {
            tile.IT_Coins coinTile = (tile.IT_Coins) gp.iTile[iTileIndex];
            coin += coinTile.coinValue;
            gp.playSE(SFX.GOT_GEM);
            generateParticle(coinTile, coinTile);
            gp.iTile[iTileIndex] = null;
        }
    }

    /** When not pressing a direction: coast on air-drag using the last inertia vector, collision-checked. */
    private void applyInertiaGlide() {
        // Air-drag deceleration: F_D = k*v^2, a = -F_D/m
        if (currentSpeed <= 0f) return;
        float drag = isSwimming ? 0.06f : Math.max(MIN_STOP_DRAG, DRAG_K * currentSpeed * currentSpeed / PLAYER_MASS);
        currentSpeed = Math.max(0f, currentSpeed - drag);
        if (currentSpeed > 0f && (Math.abs(inertiaVelX) > 0f || Math.abs(inertiaVelY) > 0f)) {
            float mag = (float) Math.sqrt(inertiaVelX * inertiaVelX + inertiaVelY * inertiaVelY);
            float nx = inertiaVelX / mag;
            float ny = inertiaVelY / mag;
            int ivx = Math.round(nx * currentSpeed);
            int ivy = Math.round(ny * currentSpeed);
            if (isSwimming && !swim.staysIn(ivx, ivy)) { // it does not carry them onto the bank
                currentSpeed = 0f;
                return;
            }

            if (ivx != 0) {
                int savedDir = direction;
                direction = ivx < 0 ? DIR_LEFT : DIR_RIGHT;
                collisionOn = false;
                gp.cChecker.checkTile(this);
                gp.cChecker.checkObject(this, false);
                gp.cChecker.checkEntity(this, gp.npc);
                gp.cChecker.checkEntity(this, gp.monster);
                gp.cChecker.checkEntity(this, gp.iTile);
                if (!collisionOn) worldX += ivx;
                else { inertiaVelX = 0f; }
                direction = savedDir;
            }
            if (ivy != 0) {
                int savedDir = direction;
                direction = ivy < 0 ? DIR_UP : DIR_DOWN;
                collisionOn = false;
                gp.cChecker.checkTile(this);
                gp.cChecker.checkObject(this, false);
                gp.cChecker.checkEntity(this, gp.npc);
                gp.cChecker.checkEntity(this, gp.monster);
                gp.cChecker.checkEntity(this, gp.iTile);
                if (!collisionOn) worldY += ivy;
                else { inertiaVelY = 0f; }
                direction = savedDir;
            }
        }
    }

    /** After stopping: play the brief wind-down walk frames, then fall into the delayed idle bounce. */
    private void updateWindDownOrIdle() {
        // Wind-down: trigger whenever we just stopped moving, regardless of which frame we're on
        if (!windingDown && wasMovingLastFrame) {
            windingDown = true;
            windDownFramesLeft = WIND_DOWN_FRAMES;
            windDownCounter = 0;
        }
        wasMovingLastFrame = false;

        if (windingDown) {
            int interval = Math.max(1, 32 / Math.max(1, speed));
            windDownCounter++;
            if (windDownCounter > interval) {
                windDownCounter = 0;
                int frameCount = (walkFrames != null && walkFrames[direction] != null)
                        ? walkFrames[direction].length : 7;
                spriteNum = (spriteNum % frameCount) + 1;
                windDownFramesLeft--;
            }
            if (windDownFramesLeft <= 0) {
                windingDown = false;
                spriteNum = 1;
                idleDelayCounter = 0;
            }
        } else {
            idleDelayCounter++;
            if (idleDelayCounter >= idleStartDelayFrames) {
                updateIdleSprite();
            } else {
                spriteNum = 1;
            }
        }
    }

    /** Left-click free-aim attack (suppressed while the wind painter is active). */
    private void fireMouseAttackIfRequested() {
        // Mouse left-click attack, fires whether standing still or moving
        // (suppressed while the wind painter is active: the mouse is painting, not attacking)
        boolean windPainting = gp.windPainter != null && gp.windPainter.isActive();
        if (windPainting) gp.mouseH.leftClicked = false;
        if (gp.mouseH.leftClicked && !attacking && !dashing && currentWeapon != null) {
            gp.mouseH.leftClicked = false;
            windingDown = false;
            startSwing(Attack.MOUSE);
        }
    }

    // Debug-menu cheat: holds invincible true indefinitely, bypassing the normal i-frame timeout.
    public boolean godMode = false;

    private void updateInvincibility() {
        if (godMode) {
            invincible = true;
            invincibleCounter = 0;
            return;
        }
        if (invincible) {
            invincibleCounter++;
            if (invincibleCounter > 60) {
                invincible = false;
                invincibleCounter = 0;
            }
        }
    }

    /** Follow the player with a dead-zone lerp, clamped to the map bounds; writes screenX/screenY. */
    private void updateCamera() {
        int mapPixelW = gp.tileM.currentMapCols * gp.tileSize;
        int mapPixelH = gp.tileM.currentMapRows * gp.tileSize;
        int defaultScreenX = gp.screenWidth / 2 - (gp.tileSize / 2);
        int defaultScreenY = gp.screenHeight / 2 - (gp.tileSize / 2);

        int targetScreenX, targetScreenY;
        if (mapPixelW <= gp.screenWidth) {
            targetScreenX = worldX + (gp.screenWidth - mapPixelW) / 2;
        } else {
            int offX = worldX - defaultScreenX;
            if (offX < 0)                              targetScreenX = worldX;
            else if (offX > mapPixelW - gp.screenWidth) targetScreenX = worldX - (mapPixelW - gp.screenWidth);
            else                                        targetScreenX = defaultScreenX;
        }
        if (mapPixelH <= gp.screenHeight) {
            targetScreenY = worldY + (gp.screenHeight - mapPixelH) / 2;
        } else {
            int offY = worldY - defaultScreenY;
            if (offY < 0)                               targetScreenY = worldY;
            else if (offY > mapPixelH - gp.screenHeight) targetScreenY = worldY - (mapPixelH - gp.screenHeight);
            else                                         targetScreenY = defaultScreenY;
        }

        final float CAM_DEADZONE = 24f;
        float dxCam = targetScreenX - camRestX;
        float dyCam = targetScreenY - camRestY;
        if (Math.abs(dxCam) > CAM_DEADZONE) {
            camRestX += (dxCam - Math.signum(dxCam) * CAM_DEADZONE) * CAM_LERP;
        }
        if (Math.abs(dyCam) > CAM_DEADZONE) {
            camRestY += (dyCam - Math.signum(dyCam) * CAM_DEADZONE) * CAM_LERP;
        }

        updateLean();
        if (mapPixelW >= gp.screenWidth) {
            float minCamX = worldX - (mapPixelW - gp.screenWidth);
            float maxCamX = worldX;
            camRestX = Math.max(minCamX, Math.min(maxCamX, camRestX));
            camScreenX = Math.max(minCamX, Math.min(maxCamX, camRestX - Math.round(leanX)));
        } else {
            camScreenX = camRestX;
        }
        if (mapPixelH >= gp.screenHeight) {
            float minCamY = worldY - (mapPixelH - gp.screenHeight);
            float maxCamY = worldY;
            camRestY = Math.max(minCamY, Math.min(maxCamY, camRestY));
            camScreenY = Math.max(minCamY, Math.min(maxCamY, camRestY - Math.round(leanY)));
        } else {
            camScreenY = camRestY;
        }

        screenX = Math.round(camScreenX);
        screenY = Math.round(camScreenY);
    }

    /** Eased twice, so that it neither starts nor stops with a jerk. */
    private void updateLean() {
        double x = 0, y = 0, weight = 0;
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying) continue;
            double dx = m.getCenterX() - getCenterX(), dy = m.getCenterY() - getCenterY(), far = Math.hypot(dx, dy) / gp.tileSize;
            if (far >= LEAN_TILES) continue;
            double w = 1 - far / LEAN_TILES;                    // fades in and out with the distance
            x += dx * w;
            y += dy * w;
            weight += w;
        }
        if (weight > 0) {
            double fight = Math.min(1, weight * 2);
            x = x / Math.max(1, weight) * 0.3;
            y = y / Math.max(1, weight) * 0.3;
            if (aimsByMouse) {
                // Measured from the middle of the screen, not from the player: the lean must not feed itself.
                x += fight * 0.09 * (gp.mouseH.gameX - gp.screenWidth / 2.0);
                y += fight * 0.09 * (gp.mouseH.gameY - gp.screenHeight / 2.0);
            }
        }
        if (bow.isPulling()) {                                   // look where the arrow will go
            x += bow.aimsByMouse() ? 0.13 * (gp.mouseH.gameX - gp.screenWidth / 2.0) : Math.cos(bow.aim()) * 60;
            y += bow.aimsByMouse() ? 0.13 * (gp.mouseH.gameY - gp.screenHeight / 2.0) : Math.sin(bow.aim()) * 44;
        }
        float goalX = (float) Math.max(-LEAN_X, Math.min(LEAN_X, x)), goalY = (float) Math.max(-LEAN_Y, Math.min(LEAN_Y, y));
        if (weight == 0 && !bow.isPulling()) {
            goalX += gp.exitSense.lookX();
            goalY += gp.exitSense.lookY();
        }
        leanGoalX += (goalX - leanGoalX) * LEAN_PACE;
        leanGoalY += (goalY - leanGoalY) * LEAN_PACE;
        leanX += (leanGoalX - leanX) * LEAN_PACE;
        leanY += (leanGoalY - leanY) * LEAN_PACE;
    }

    private void moveAxis(int axisDir, int dx, int dy) {
        if (pushes(axisDir)) return;
        int savedDir = direction;
        direction = axisDir;
        collisionOn = false;
        gp.cChecker.checkTile(this);
        gp.cChecker.checkObject(this, false);
        gp.cChecker.checkEntity(this, gp.npc);
        gp.cChecker.checkEntity(this, gp.monster);
        gp.cChecker.checkEntity(this, gp.iTile);
        if (!collisionOn) {
            worldX += dx;
            worldY += dy;
        } else {
            if (dx != 0) inertiaVelX = 0f;
            if (dy != 0) inertiaVelY = 0f;
        }
        direction = savedDir;
    }

    private static final int SLIP = 12;

    /** Only a corner of a wall is in the way: a little to the side, and on. */
    private void slip(int dx, int dy) {
        gfx.geom.Rect feet = new gfx.geom.Rect(worldX + solidArea.x, worldY + solidArea.y, solidArea.width, solidArea.height);
        if (!gp.cChecker.hitsWall(this, new gfx.geom.Rect(feet.x + dx, feet.y + dy, feet.width, feet.height), true)) return; // somebody, or a thing
        boolean[] shut = { false, false };
        for (int far = 1; far <= SLIP; far++) for (int s = 0; s < 2; s++) {
            int side = s == 0 ? far : -far, x = dy != 0 ? side : 0, y = dx != 0 ? side : 0;
            if (shut[s] || (shut[s] = gp.cChecker.hitsWall(this, new gfx.geom.Rect(feet.x + x, feet.y + y, feet.width, feet.height), true) || gp.cChecker.isSolidAt(this, worldX + x, worldY + y))) continue;
            if (gp.cChecker.hitsWall(this, new gfx.geom.Rect(feet.x + x + dx, feet.y + y + dy, feet.width, feet.height), true)) continue;
            int step = Math.min(far, 3) * Integer.signum(side);
            worldX += dy != 0 ? step : 0;
            worldY += dx != 0 ? step : 0;
            return;
        }
    }

    /**
     * Returns the wind force (as a per-frame acceleration, px/frame²) projected onto the
     * player's current movement direction. Positive = tailwind (speed up), negative = headwind
     * (slow down). The perpendicular component is intentionally dropped so wind never pushes the
     * player sideways. Force is sampled over the enlarged {@link #inertiaArea} and divided by mass.
     */
    private float windForceAlongMovement(boolean left, boolean right, boolean up, boolean down) {
        if (gp.windField == null) return 0f;
        // Sample wind at the centre of the inertia hitbox (the body, not the feet).
        int sampleX = worldX + inertiaArea.x + inertiaArea.width  / 2;
        int sampleY = worldY + inertiaArea.y + inertiaArea.height / 2;
        float wfx = gp.windField.sampleX(sampleX, sampleY);
        float wfy = gp.windField.sampleY(sampleX, sampleY);
        if (wfx == 0f && wfy == 0f) return 0f;

        // Unit movement vector from current keys.
        float mvx = (left ? -1f : 0f) + (right ? 1f : 0f);
        float mvy = (up   ? -1f : 0f) + (down  ? 1f : 0f);
        float mag = (float) Math.sqrt(mvx * mvx + mvy * mvy);
        if (mag == 0f) return 0f;
        mvx /= mag; mvy /= mag;

        // Dot product = component of the wind force along the movement direction.
        float along = wfx * mvx + wfy * mvy;           // in WindField strength units
        return (along * WIND_FORCE_SCALE) / PLAYER_MASS; // F/m → acceleration
    }

    public boolean isDashing() { return dashing; }
    /** Jumping or thrown back: cannot stand still now. */
    public boolean isInTheAir()  { return hop.isOn() || knockBack; }
    /** In the middle of something that should not be cut off. */
    public boolean isInAMove()   { return attacking || dashing; }
    private int wasX, wasY;                                      // a tick ago
    private double wayAngle;                                     // where they went since then

    // ── On the way from one map to the next, see map.Passage ──

    /** Whatever they were doing, now they only walk. */
    public void standReady() {
        hop.stop();
        endSwing();
        letGo();
        dashing = false;
        dashCounter = evadeRecovery = 0;
        charge = 0;
        knockBack = false;
        speed = defaultSpeed + bootSpeed();
        keyH.enterPressed = keyH.dashPressed = gp.mouseH.leftClicked = false;
        gp.nearbyInteractable = null;
    }

    /** The side they were really going to, not the one they look at. */
    public int wayGone() {
        boolean gone = Math.abs(inertiaVelX) + Math.abs(inertiaVelY) > 0.1f;
        if (!gone) return direction;
        if (Math.abs(inertiaVelX) == Math.abs(inertiaVelY)) return direction;
        return Math.abs(inertiaVelX) > Math.abs(inertiaVelY) ? inertiaVelX < 0 ? DIR_LEFT : DIR_RIGHT : inertiaVelY < 0 ? DIR_UP : DIR_DOWN;
    }

    public int goingSpeed() { return Math.max(4, Math.min(6, Math.round(Math.max(currentSpeed, speed)))); }

    /** One tick of walking; where to is not decided here. */
    public void walkOn(int way) {
        direction = way;
        movingThisFrame = true;
        updateSprite();
    }

    /** The keys take over without a stop. */
    public void keepGoing() {
        currentSpeed = speed;
        wasMovingLastFrame = true;
    }

    void step(float hard) { gp.ambience.step(getCenterX(), worldY + gp.tileSize - 6, isSwimming, hard); }

    private void updateSprite() {
        // Walk cadence tied to movement speed so feet never slide (baseline 150 ms at speed 5).
        walkClip.setFrameMs(walkMsForSpeed());
        pWalkStateTime += PDT;
        int before = spriteNum;
        spriteNum = walkClip.frameIndex(direction, pWalkStateTime) + 1;
        if (spriteNum != before && !dashing && !climber.isHolding() && (spriteNum == 2 || spriteNum == 6)) {
            step(1f);
            gp.traces.step(this);
        } // where a foot comes down
    }

    /** Walk baseline 150 ms at speed 5 (=9 ticks). Scale inversely with speed, same law as before. */
    private int walkMsForSpeed() {
        int ticks = Math.max(2, 48 / Math.max(1, speed));
        return Math.round(ticks * 1000f / 60f);
    }

    private void updateIdleSprite() {
        // Idle cycle: LOOP_PINGPONG = the old 1..6..1 bounce.
        if (idleClip == null || idleClip.frameCount(direction) == 0) return;
        pIdleStateTime += PDT;
        spriteNum = idleClip.frameIndex(direction, pIdleStateTime) + 1;
    }

    /** Begin the next swing of the combo, towards the mouse or the way the keys point. */
    private void startSwing(Attack by) { startSwing(by, false); }

    private void startSwing(Attack by, boolean spins) {
        if (climber.isHolding() && !attacking) { // no hand free
            letGo();
            return;
        }
        if (by == Attack.MOUSE) {
            attackAngle = gp.mouseH.getAttackAngleFromMouse();
        } else {
            if      (keyH.upPressed)    direction = DIR_UP;
            else if (keyH.downPressed)  direction = DIR_DOWN;
            else if (keyH.leftPressed)  direction = DIR_LEFT;
            else if (keyH.rightPressed) direction = DIR_RIGHT;
            attackAngle = towardsNearestMonster(main.MouseHandler.angleForDirection(direction));
        }
        direction = angleToCardinal(attackAngle); // the body has four sides only
        // 0 -> 1 -> 2 -> 0 while chained fast enough, or it starts again at 0.
        comboStep = attacking || comboWindow > 0 ? (comboStep + 1) % 3 : 0;
        boolean fromDash = sinceDash <= CUT_LATE && !isSwimming, cuts = fromDash && cutCooldown == 0;
        sinceDash = 1000;
        endSwing();
        attacking = true;
        letGo();
        holding = by;
        charge = 0;
        swing = currentWeapon == null ? WeaponTraits.PLAIN : currentWeapon.traits;
        if (cuts) beginCut();
        else learned("attack");
        swingStop = 0;
        focusedSwing = focus > 0;
        hastySwing = fromDash && !cuts && !focusedSwing;
        focus = 0;
        swingFlip = !swingFlip;
        aimsByMouse = by == Attack.MOUSE;
        bow.swung(aimsByMouse);
        pull = 0f;
        if (!cuts && !spins) lookForPull();
        // Slow weapons sound deeper, fast ones higher.
        float tone = (float) Math.sqrt(swing.speed() / 100f);
        if (cuts) soundOfCut(tone);
        else if (!spins) gp.playSE(comboStep == 2 ? SFX.SWING_HEAVY : SFX.WEAPON_SWING, comboStep == 2 ? 1f : 0.75f, tone * (comboStep == 1 ? 1.1f : 1f));
    }

    // ── The pull: somebody just out of reach is worth a step ─────────────────

    private static final double PULL_RADIUS_SCALE = 1.6, PULL_HALF_ANGLE = ATTACK_CONE_HALF_ANGLE; // the grey zone of the hitbox view
    private static final float PULL_MOST = 0.9f;                 // tiles
    private float pull = 0f;                                     // px this swing carries the player forward to its target, 0 = none

    /** Nothing in reach, but a monster or else a crate in the zone beyond: turn to it and take the step. */
    private void lookForPull() {
        if (rooted) return;
        gfx.geom.Cone near = reachCone(), far = pullZone();
        for (Entity m : gp.monster) if (canBeTarget(m) && main.CollisionChecker.touches(near, m)) return;
        for (Entity t : gp.iTile) if (canBeTarget(t) && main.CollisionChecker.touches(near, t)) return;
        if (!pullTo(gp.monster, far)) pullTo(gp.iTile, far);
    }

    private gfx.geom.Cone reachCone() {
        return new gfx.geom.Cone(getCenterX(), getCenterY(), gp.tileSize * ATTACK_CONE_RADIUS_SCALE * swing.reach() / 100, attackAngle, ATTACK_CONE_HALF_ANGLE);
    }

    /** The zone a swing is pulled in, a little beyond what it reaches. */
    public gfx.geom.Cone pullZone() {
        return new gfx.geom.Cone(getCenterX(), getCenterY(), gp.tileSize * PULL_RADIUS_SCALE * swing.reach() / 100, attackAngle, PULL_HALF_ANGLE);
    }

    private boolean canBeTarget(Entity e) {
        if (e instanceof tile.Breakable b) return b.isCorrectItem(this);
        return e != null && e.type == TYPE_MONSTER && e.alive && !e.dying;
    }

    private boolean pullTo(Entity[] those, gfx.geom.Cone zone) {
        double best = Double.MAX_VALUE, toX = 0, toY = 0;
        for (Entity e : those) {
            if (!canBeTarget(e) || !main.CollisionChecker.touches(zone, e)) continue;
            gfx.geom.Rect b = e.hurtPolygon != null ? e.hurtPolygon.getBounds() : e.solidArea;
            int left = e.worldX + b.x, top = e.worldY + b.y;
            double x = Math.max(left, Math.min(left + b.width, getCenterX())), y = Math.max(top, Math.min(top + b.height, getCenterY()));
            double d = Math.hypot(x - getCenterX(), y - getCenterY());
            if (d >= best || !wayIsFree(x, y, d)) continue;
            best = d;
            toX = x;
            toY = y;
        }
        if (best == Double.MAX_VALUE) return false;
        double reach = gp.tileSize * ATTACK_CONE_RADIUS_SCALE * swing.reach() / 100;
        attackAngle = Math.atan2(toY - getCenterY(), toX - getCenterX());
        direction = angleToCardinal(attackAngle);
        pull = (float) Math.max(0, Math.min(gp.tileSize * PULL_MOST, best - reach * 0.72));
        return true;
    }

    /** No wall and no water on the way to a point. */
    private boolean wayIsFree(double x, double y, double far) { return wayIsFree(getCenterX(), getCenterY(), x, y); }

    private boolean wayIsFree(double fromX, double fromY, double x, double y) {
        double far = Math.hypot(x - fromX, y - fromY);
        for (double d = 8; d < far - 4; d += 8) {
            int px = (int) (fromX + (x - fromX) * d / far), py = (int) (fromY + (y - fromY) * d / far);
            if (gp.cChecker.rectHitsCollision(this, new gfx.geom.Rect(px - 4, py - 4, 8, 8))) return false;
            if (!isSwimming && gp.eHandler.isInWaterZone(px - 4, py - 4, 8, 8)) return false;
        }
        return true;
    }

    /** Carried by a pull at this moment: then walking adds nothing. */
    private boolean isPulled() { return pull > 0f && move == Move.SWING && spriteCounter <= swing.ticks(SWING_HIT[comboStep]) + 4; }

    // ── Attacks out of a dash ────────────────────────────────────────────────

    private void learned(String what) { if (gp.keyHints != null) gp.keyHints.did(what); }

    private void beginCut() {
        move = Move.CUT;
        learned("cut");
        cut = swing.dash();
        cutCooldown = cutRests = cut.rests;
        cutLanded = false;
        flamesLaid = 0;
        // A dash only goes four ways, so the aim is a little off after it: help it onto somebody close to the line.
        attackAngle = cutAngle = towardsNearestMonster(attackAngle, cut.length + 1.35f, 28);
        direction = angleToCardinal(attackAngle);
        comboStep = 2;                            // looks and weighs like the third swing, the next one is the first again
        evadeRecovery = 0;
        speed = defaultSpeed;
        cutFromX = worldX;
        cutFromY = worldY;
        if (cut == DashAttack.SHADOW_STEP && stepBehindSomebody()) return;
        // Look for the place to end up first: never inside somebody.
        boolean stops = cut.further == 0f;        // in front of the first one
        int wanted = (int) (cut.length * gp.tileSize), most = wanted + (int) (cut.further * gp.tileSize), free = 0;
        for (int d = 2; d <= most; d += 2) {
            int x = cutX(d), y = cutY(d);
            gp.cChecker.checkTileNext(this, x, y);
            if (collisionOn || gp.cChecker.isSolidAt(this, x, y, false)) break;
            if (!isInsideMonster(x, y)) free = d;
            else if (stops) break;
            if (d >= wanted && free == d) break;
        }
        collisionOn = false;
        cutPx = free;
    }

    private int cutX(double px) { return cutFromX + (int) Math.round(Math.cos(cutAngle) * px); }
    private int cutY(double px) { return cutFromY + (int) Math.round(Math.sin(cutAngle) * px); }

    private Entity steppedTo;                                    // who the shadow step went behind, null = nobody was there

    /** Find a free place on the far side of the nearest monster ahead. */
    private boolean stepBehindSomebody() {
        steppedTo = null;
        double best = gp.tileSize * 4.5;
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying) continue;
            double dx = m.getCenterX() - getCenterX(), dy = m.getCenterY() - getCenterY(), far = Math.hypot(dx, dy), to = Math.atan2(dy, dx);
            if (far >= best || Math.abs(Math.IEEEremainder(to - attackAngle, 2 * Math.PI)) > Math.toRadians(far < gp.tileSize * 2 ? 100 : 65)) continue;
            if (!wayIsFree(getCenterX(), getCenterY(), m.getCenterX(), m.getCenterY())) continue;
            int[] place = placeBehind(m, to);
            if (place == null) continue;
            best = far;
            steppedTo = m;
            cutAngle = Math.atan2(place[1] - worldY, place[0] - worldX);
            cutPx = (int) Math.round(Math.hypot(place[0] - worldX, place[1] - worldY));
        }
        return steppedTo != null;
    }

    /** Where the player can stand behind a monster, or beside it if there is no room, as worldX and worldY. */
    private int[] placeBehind(Entity m, double to) {
        for (int turn : new int[] {0, 25, -25, 50, -50, 80, -80}) {
            double a = to + Math.toRadians(turn);
            for (int r = 28; r <= 150; r += 4) {
                int x = m.getCenterX() + (int) (Math.cos(a) * r) - getCenterX() + worldX, y = m.getCenterY() + (int) (Math.sin(a) * r) - getCenterY() + worldY;
                if (isInsideMonster(x, y)) continue;
                gp.cChecker.checkTileNext(this, x, y);
                boolean free = !collisionOn && !gp.cChecker.isSolidAt(this, x, y, false);
                collisionOn = false;
                int cx = x - worldX + getCenterX(), cy = y - worldY + getCenterY();
                if (free && wayIsFree(m.getCenterX(), m.getCenterY(), cx, cy)) return new int[] {x, y};
                break;                                           // further out is no longer behind it
            }
        }
        return null;
    }

    private boolean isInsideMonster(int x, int y) {
        int room = 6;
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying || !m.collision) continue;
            gfx.geom.Rect b = m.solidArea;
            int left = m.worldX + b.x - room, top = m.worldY + b.y - room;
            if (x + solidArea.x < left + b.width + 2 * room && x + solidArea.x + solidArea.width > left
                    && y + solidArea.y < top + b.height + 2 * room && y + solidArea.y + solidArea.height > top) return true;
        }
        return false;
    }

    private void cutting() {
        int t = ++spriteCounter;
        int travels = cut.travels, after = t - travels;
        spriteNum = after <= 0 ? 3 : Math.min(5, 4 + after / 4);
        if (after <= 0) {
            double k = 1 - t / (double) travels, gone = cutPx * (cut == DashAttack.SLAM ? t / (double) travels : 1 - k * k);
            worldX = cutX(gone);
            worldY = cutY(gone);
            invincible = true;
            invincibleCounter = after < 0 ? 0 : cut == DashAttack.SLAM ? 40 : 48;
            if (cut == DashAttack.FIRE) for (; flamesLaid <= gone; flamesLaid += 22) layFlame(cutX(flamesLaid) + gp.tileSize / 2, cutY(flamesLaid) + gp.tileSize - 8, this);
            if (after == 0 && swing.shadow() && cut != DashAttack.SHADOW_STEP) castShadow();
        }
        switch (cut) {
            case STAB        -> stabbing(t);
            case SLAM        -> slamming(t, after);
            case SHADOW_STEP -> steppingOut(t, after);
            default          -> { if (after <= 0) performAttackHitbox(false); }
        }
        if (nextAttack != Attack.NONE && t >= cut.chain && currentWeapon != null) startSwing(nextAttack);
        else if (t >= cut.end || t >= cut.free && wantsToWalk() && nextAttack == Attack.NONE) endSwing();
    }

    private void stabbing(int t) {
        int own = t < SECOND_STAB ? t : t - SECOND_STAB;
        spriteNum = own < 2 ? 2 : own < 5 ? 3 : 4;
        if (t == SECOND_STAB) {
            cutLanded |= !swingHits.isEmpty();
            for (Entity m : swingHits) if (m.invincibleOwnerPid == sessionPlayerId()) m.invincible = false; // or the first would shield it
            swingHits.clear();
            swingStop = 0;
            gp.playSE(SFX.WEAPON_SWING, 0.9f, 1.35f);
        }
        if (own >= 2 && own <= 5) performAttackHitbox(false);
    }

    /** Up, and down on them with everything. */
    private void slamming(int t, int after) {
        if (after < 0) {
            double k = t / (double) cut.travels;
            animOffsetY = -(int) Math.round(Math.sin(Math.pow(k, 0.8) * Math.PI) * 17) * (int) Math.round(gp.scale);
            spriteNum = k < 0.75 ? 1 : 2;
            return;
        }
        animOffsetY = 0;
        if (after == 0) {
            combatFx.quake(getCenterX(), worldY + gp.tileSize - 10);
            Bits.kick(gp, getCenterX(), worldY + gp.tileSize - 10, 0, 8);
            Bits.kick(gp, getCenterX(), worldY + gp.tileSize - 10, Math.PI, 8);
            gp.playSE(SFX.THUD, 1f, 0.8f);
            gp.screenShake.shake(7f, 13);
        }
        if (after < 4) performAttackHitbox(false);
    }

    /** Not to be seen on the way; then the blow from behind, and the shadow's from the other side. */
    private void steppingOut(int t, int after) {
        if (t == 1) Bits.smoke(gp, getCenterX(), getCenterY(), CombatFx.SHADOW, 12);
        if (after < 0) return;
        if (after == 0) {
            if (steppedTo != null) {
                attackAngle = Math.atan2(steppedTo.getCenterY() - getCenterY(), steppedTo.getCenterX() - getCenterX());
                direction = angleToCardinal(attackAngle);
            }
            Bits.smoke(gp, getCenterX(), getCenterY(), CombatFx.SHADOW, 12);
            if (swing.shadow()) castShadow();
        }
        spriteNum = after < 2 ? 2 : Math.min(5, 3 + (after - 2) / 3);
        if (after >= 2 && after < 7) performAttackHitbox(false);
    }

    /** On the way between two places in a shadow step. */
    boolean isHidden() { return attacking && move == Move.CUT && cut == DashAttack.SHADOW_STEP && spriteCounter > 0 && spriteCounter < cut.travels; }

    private void soundOfCut(float tone) {
        switch (cut) {
            case STAB        -> gp.playSE(SFX.WEAPON_SWING, 0.9f, 1.2f);
            case SLAM        -> gp.playSE(SFX.SWING_HEAVY, 1f, 0.75f);
            case FIRE        -> gp.playSE(SFX.CUT, 1f, 0.8f);
            case SHADOW_STEP -> gp.playSE(SFX.GHOST, 0.8f, 1.3f);
            default          -> gp.playSE(SFX.CUT, 1f, tone);
        }
    }

    // ── Burning ground ───────────────────────────────────────────────────────

    static final int FLAME_LASTS = 120;
    /** One place that burns: x, y (its foot, in the world) and age in ticks. */
    final java.util.List<int[]> flames = new java.util.ArrayList<>();
    private Object flamesOn;                                     // the map they are on

    /** @param by who or what lays it; plants below the bridge it is on do not catch fire */
    void layFlame(int x, int y, Entity by) {
        flamesOn = gp.mapManager.currentMapId;
        flames.add(new int[] {x, y, 0});
        for (Entity e : gp.iTile) {
            if (e instanceof tile.IT_GrassPatch plant && Math.abs(plant.middleX() - x) < gp.tileSize / 2 && y > plant.worldY + gp.tileSize / 4 && y < plant.worldY + gp.tileSize * 5 / 4
                && !gp.eHandler.secrets.decks.apart(by, plant)) plant.ignite();
        }
    }

    private void tickFlames() {
        if (flames.isEmpty()) return;
        if (!java.util.Objects.equals(flamesOn, gp.mapManager.currentMapId)) {
            flames.clear();
            return;
        }
        flames.removeIf(f -> ++f[2] >= FLAME_LASTS);
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying) continue;
            gfx.geom.Rect b = m.solidArea;
            int left = m.worldX + b.x - 8, top = m.worldY + b.y - 8;
            for (int[] f : flames) {
                if (f[0] < left || f[1] < top || f[0] > left + b.width + 16 || f[1] > top + b.height + 24) continue;
                ignite(m);
                break;
            }
        }
    }

    // ── The spin ─────────────────────────────────────────────────────────────

    /** 0..1 while the cut rests, above 1 for a moment when it is there again, else -1. */
    float cutRest() {
        if (!dashUnlocked || currentWeapon == null) return -1f;
        return cutCooldown > 0 ? 1f - cutCooldown / (float) cutRests : readyBlink > 0 ? 1f + readyBlink : -1f;
    }

    private boolean isCharging() { return charge > CHARGE_SHOWS && !attacking; }

    /** Keep the attack button down and the next one gathers; let go of it full and it is a spin. A blow taken starts it over. */
    private void updateCharge() {
        if (holding == Attack.NONE) return;
        long now = System.nanoTime();
        boolean interrupted = now - chargeSeen > 250_000_000L && charge > 0;
        chargeSeen = now;
        if (interrupted || currentWeapon == null || isSwimming || gp.inputLocked) {
            dropCharge();
            return;
        }
        boolean held = holding == Attack.MOUSE ? gp.mouseH.leftPressed : gp.actions.isDown(main.input.InputBindings.ATTACK);
        if (attacking || dashing) {
            if (!held && charge < chargeTicks()) dropCharge();   // a full one may wait for the end of a dash
            return;
        }
        if (held) {
            if (charge < chargeTicks() && ++charge == chargeTicks()) {
                combatFx.charged();
                gp.playSE(SFX.CHARGED, 1f, 1f);
            }
            return;
        }
        boolean full = charge >= chargeTicks();
        Attack by = holding;
        dropCharge();
        if (full) startSpin(by);
    }

    private int chargeTicks() { return currentWeapon == null ? CHARGE_TICKS : currentWeapon.traits.ticks(CHARGE_TICKS); }

    private void dropCharge() {
        holding = Attack.NONE;
        charge = 0;
    }

    private void startSpin(Attack by) {
        startSwing(by, true);
        dropCharge();
        move = Move.SPIN;
        learned("charge");
        comboStep = 2;
    }

    private void spinning() {
        int t = ++spriteCounter, hit = swing.ticks(SPIN_HIT);
        spriteNum = t < hit ? 1 : 3;
        // The body has four sides: show the one the blade is at.
        direction = angleToCardinal(attackAngle + (swingFlip ? -1 : 1) * (Math.PI + 2 * Math.PI * CombatFx.head(Math.max(0f, swingPosition()))));
        if (t == hit) {
            gp.playSE(SFX.SPIN, 1f, (float) Math.sqrt(swing.speed() / 100f));
            if (swing.shadow()) castShadow();
        }
        if (t >= hit && t < hit + swing.ticks(SPIN_ACTIVE)) {
            performAttackHitbox(false);
            swatProjectiles();
        }
        if (nextAttack != Attack.NONE && t >= swing.ticks(SPIN_CHAIN) && currentWeapon != null) startSwing(nextAttack);
        else if (t >= swing.ticks(SPIN_END) || t >= swing.ticks(SPIN_FREE) && wantsToWalk() && nextAttack == Attack.NONE) endSwing();
    }

    private double spinRadius() { return gp.tileSize * Math.min(1.72, ATTACK_CONE_RADIUS_SCALE * SPIN_REACH * swing.reach() / 100); }

    /** Arrows and the like do not get through a spin. */
    private void swatProjectiles() {
        for (Entity p : gp.projectilesList) {
            if (!(p instanceof Projectile shot) || !shot.alive || shot.isPlayers()) continue;
            if (Math.hypot(shot.getCenterX() - getCenterX(), shot.getCenterY() - getCenterY()) > spinRadius() + gp.tileSize / 4.0) continue;
            shot.alive = false;
            combatFx.spark(shot.getCenterX(), shot.getCenterY(), false);
        }
    }

    private static final double RETURNS = 1.25;                  // tiles: nearer than that the blade meets it

    /** The blade meets an arrow just before it arrives: back with it. */
    private void returnArrows() {
        for (Entity p : gp.projectilesList) {
            if (!(p instanceof Projectile shot) || shot.isPlayers() || !shot.canReturn() || gp.eHandler.secrets.apart(this, shot)) continue;
            int x = shot.worldX + shot.solidArea.x + shot.solidArea.width / 2, y = shot.worldY + shot.solidArea.y + shot.solidArea.height / 2;
            double dx = x - getCenterX(), dy = y - getCenterY();
            if (Math.hypot(dx, dy) > gp.tileSize * RETURNS || !attackCone.contains(x, y) && Math.hypot(dx, dy) > gp.tileSize * 0.4) continue;
            shot.sendBack();
            invincible = true;                                   // it does not hit in the same moment
            invincibleCounter = Math.max(invincibleCounter, 52);
            combatFx.spark(x, y, true);
            combatFx.ring(x, y);
            gp.playSE(SFX.METAL, 1.1f, 1.7f);
            gp.screenShake.kick(attackAngle, 9f);
            gp.triggerHitstop(4);
        }
    }

    /** One of them hits a monster: as strong as it was sent, whatever the player does by now. */
    void arrowComesBack(int i, int power, int way) {
        if (gp.monster[i] != null) asBlow(arrowAsBlow(), main.MouseHandler.angleForDirection(way), 1f, () -> damageMonster(i, power));
    }

    private boolean wantsToWalk() { return !rooted && (keyH.upPressed || keyH.downPressed || keyH.leftPressed || keyH.rightPressed); }

    /** Stop swinging, whether it was finished or broken off. */
    private void endSwing() {
        if (attacking) comboWindow = comboStep == 2 ? 10 : COMBO_WINDOW_MAX;
        attacking = false;
        if (move == Move.SPIN) direction = angleToCardinal(attackAngle);
        if (move == Move.CUT && swingHits.isEmpty() && !cutLanded) missSlow = MISS_SLOWS;
        if (isHidden() && Math.abs(worldX - cutFromX) + Math.abs(worldY - cutFromY) <= 2 * cutPx) { // broken off: not halfway in somebody
            worldX = cutX(cutPx);
            worldY = cutY(cutPx);
        }
        move = Move.SWING;
        nextAttack = Attack.NONE;
        swingHits.clear();
        spriteCounter = 0;
        animOffsetX = animOffsetY = 0;
        kickOffsetX = kickOffsetY = 0f;
        swingWalkX = swingWalkY = 0f;
        lungeDone = lungeStep = 0f;
        attackCone = null; // clear so debug draw never shows a stale cone after the swing ends
    }

    /** Keys only know four directions: turn to a monster that stands about there. */
    private double towardsNearestMonster(double angle) { return towardsNearestMonster(angle, 2.2, 60); }

    private double towardsNearestMonster(double angle, double tiles, double degrees) {
        double best = gp.tileSize * tiles, result = angle;
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying) continue;
            double dx = m.getCenterX() - getCenterX(), dy = m.getCenterY() - getCenterY(), d = Math.hypot(dx, dy);
            double a = Math.atan2(dy, dx);
            if (d >= best || Math.abs(Math.IEEEremainder(a - angle, Math.PI * 2)) > Math.toRadians(degrees)) continue;
            best = d;
            result = a;
        }
        return result;
    }

    /** One tick of the swing. */
    private void attacking() {
        if (move == Move.CUT) { cutting(); return; }
        if (move == Move.THROW) { throwing(); return; }
        if (move == Move.SPIN) { spinning(); return; }
        int step = comboStep, hit = swing.ticks(SWING_HIT[step]), t = ++spriteCounter;
        spriteNum = t < hit ? 1 : Math.min(5, 2 + (t - hit) / 2);

        // Lean back, then into it, by whole art pixels.
        int lean = (int) Math.round(gp.scale) * (t < hit ? -1 : t < hit + 8 ? (step == 2 ? 2 : 1) : 0);
        animOffsetX = (int) Math.round(Math.cos(attackAngle)) * lean;
        animOffsetY = (int) Math.round(Math.sin(attackAngle)) * lean;

        // The lunge goes off with the blade and slows down into its end.
        float lunge = Math.max(0f, Math.min(1f, (t - hit + 2) / 8f));
        lunge = SWING_LUNGE[step] * (1f - (1f - lunge) * (1f - lunge));
        if (pull > 0f) { // all the way while the blade still bites
            float way = Math.min(1f, t / (float) (hit + swing.ticks(SWING_ACTIVE[step]) - 1));
            lunge = pull * way * way * (3f - 2f * way);
        }
        lungeStep = lunge - lungeDone;
        lungeDone = lunge;
        if (wantsToWalk() && pull <= 0f) {                       // then walkWhileSwinging does it, or the two would add up
            kickOffsetX = (float) (Math.cos(attackAngle) * lunge);
            kickOffsetY = (float) (Math.sin(attackAngle) * lunge);
        } else applyAttackKick(lunge);

        if (t == hit && swing.shadow() && step == 2) castShadow();
        if (t >= hit && t < hit + swing.ticks(SWING_ACTIVE[step])) performAttackHitbox(t == hit);

        boolean walks = wantsToWalk();
        if (nextAttack != Attack.NONE && t >= swing.ticks(SWING_CHAIN[step]) && currentWeapon != null) startSwing(nextAttack);
        else if (t >= swing.ticks(SWING_END[step]) || walks && nextAttack == Attack.NONE && t >= swing.ticks(SWING_FREE[step])) endSwing();
    }

    private static final float WALKS = (float) Math.sqrt(DRIVE_ACCEL * PLAYER_MASS / DRAG_K); // as fast as the drag lets anybody walk
    private static final float SWING_WALK_MOST = 0.6f;                                        // of that, push of the swing included

    /** Walking on and the push of the swing: the stronger of the two counts, and never more than a part of walking. */
    private void walkWhileSwinging() {
        if (!attacking || rooted || gp.inputLocked || move == Move.CUT || isPulled()) return;
        int mx = (keyH.rightPressed ? 1 : 0) - (keyH.leftPressed ? 1 : 0), my = (keyH.downPressed ? 1 : 0) - (keyH.upPressed ? 1 : 0);
        if (mx == 0 && my == 0) return;
        float most = Math.min(speed, WALKS) * SWING_WALK_MOST * (slowed || missSlow > 0 ? 0.5f : 1f) * (isSwimming ? 0.6f : 1f);
        float v = Math.min(1f, swing.walk() / 60f) * most * (mx != 0 && my != 0 ? 0.7071f : 1f);
        float vx = mx * v, vy = my * v, ax = (float) Math.cos(attackAngle), ay = (float) Math.sin(attackAngle);
        float push = move == Move.SWING && pull <= 0f ? lungeStep - Math.max(0f, vx * ax + vy * ay) : 0f;
        if (push > 0f) {
            vx += ax * push;
            vy += ay * push;
            float far = (float) Math.hypot(vx, vy);
            if (far > most) {
                vx *= most / far;
                vy *= most / far;
            }
        }
        swingWalkX += vx;
        swingWalkY += vy;
        int dx = (int) swingWalkX, dy = (int) swingWalkY;
        swingWalkX -= dx;
        swingWalkY -= dy;
        if (dx != 0) moveAxis(dx < 0 ? DIR_LEFT : DIR_RIGHT, dx, 0);
        if (dy != 0) moveAxis(dy < 0 ? DIR_UP : DIR_DOWN, 0, dy);
    }

    // What CombatFx needs to draw the swing.
    /** Below 0 while the sword is pulled back, 0..1 while it sweeps, 1 until the swing is over. */
    float swingPosition() {
        if (move == Move.CUT) {
            if (cut == DashAttack.STAB) return Math.min(1f, (spriteCounter < SECOND_STAB ? spriteCounter : spriteCounter - SECOND_STAB) / 10f);
            if (cut.thrusts()) return Math.min(1f, spriteCounter / 18f);
            int since = spriteCounter - cut.travels - (cut == DashAttack.SLAM ? 0 : 1);
            return since < 0 ? -1f : Math.min(1f, (since + 1) / 12f);
        }
        if (move == Move.THROW) return spriteCounter < THROW_LETS_GO ? -1f : -3f;
        if (move == Move.SPIN) return spriteCounter < swing.ticks(SPIN_HIT) ? -1f : Math.min(1f, (spriteCounter - swing.ticks(SPIN_HIT) + 1) / (float) swing.ticks(17));
        int since = spriteCounter - swing.ticks(SWING_HIT[comboStep]) + 1;
        return since < 0 ? -1f : Math.min(1f, since / (float) swing.ticks(comboStep == 2 ? 11 : 9));
    }
    double swingAngle()      { return attackAngle; }
    /** A charged blow that is just being struck. */
    public boolean blowIsCharged() { return flung == null && attacking && focusedSwing; }
    /** More than plain swinging: charged, a dash attack, a spin or a heavy throw. Only that stops a boss. */
    public boolean blowBreaks() { return flung != null ? swingStaggers() : attacking && (focusedSwing || move == Move.CUT || move == Move.SPIN); }
    public boolean swingIsHeavy() { return attacking && (comboStep == 2 || focusedSwing); }
    /** Whether a hit of this swing also stops the attack of a steady monster. */
    public boolean swingStaggers() { return flung != null ? flung.traits.heavy() || flung.traits.thrown() == ThrowStyle.HEAVY || flung.traits.thrown() == ThrowStyle.FAR : attacking && (swing.heavy() || swingIsHeavy()); }
    int swingReach()         { return swing.reach(); }
    /** In one of the plain swings, not in a dash attack or spin. */
    public boolean isSwinging()     { return attacking && move == Move.SWING; }
    public boolean isSpinning()     { return attacking && move == Move.SPIN; }
    /** What the blade reaches while spinning, in art pixels. */
    double spinReach()       { return spinRadius() / gp.scale; }
    // â”€â”€ Throwing the sword â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    private static final int THROW_LETS_GO = 6, THROW_FREE = 12, THROW_END = 18, THROW_RESTS = 34, THROW_WAITS = 24, QUICK_HANDS = 60, QUICK_RESTS = 180;
    public final ThrownSword thrown = new ThrownSword(gp, this);
    public boolean strongArmUnlocked, callBackUnlocked, quickHandsUnlocked;
    private int wantsThrow, throwRests, quickRests, saidAway;
    private boolean throwsByMouse;
    private Entity flung;                                       // while a hit of the thrown sword is worked out: that sword
    private float flungDamage;

    /** The throw button. It is remembered for a moment, in case a swing has to end first. */
    public void askThrow(boolean byMouse) {
        if (gp.inputLocked || playerDying) return;
        wantsThrow = THROW_WAITS;
        throwsByMouse = byMouse;
    }

    private void updateThrow() {
        if (throwRests > 0) throwRests--;
        if (quickRests > 0) quickRests--;
        if (saidAway > 0) saidAway--;
        if (wantsThrow <= 0) return;
        wantsThrow--;
        if (thrown.isAway()) {
            if (thrown.canCome() && thrown.isBusy()) return;
            wantsThrow = 0;
            if (thrown.canCome()) thrown.call();
            else if (saidAway == 0 && currentWeapon == null) {
                gp.ui.news.no("Walk over your sword to take it again.");
                saidAway = 150;
            }
            return;
        }
        boolean blow = attacking && spriteCounter < (move == Move.CUT ? cut.chain : move == Move.SPIN ? swing.ticks(SPIN_CHAIN) : swing.ticks(SWING_CHAIN[comboStep]));
        if (currentWeapon == null || currentWeapon.type != TYPE_SWORD || isSwimming || dashing || blow || move == Move.THROW || throwRests > 0 || pulling != null || rooted || gp.inputLocked) return;
        wantsThrow = 0;
        endSwing();
        if (throwsByMouse) attackAngle = gp.mouseH.getAttackAngleFromMouse();
        else {
            if      (keyH.upPressed)    direction = DIR_UP;
            else if (keyH.downPressed)  direction = DIR_DOWN;
            else if (keyH.leftPressed)  direction = DIR_LEFT;
            else if (keyH.rightPressed) direction = DIR_RIGHT;
            attackAngle = towardsNearestMonster(main.MouseHandler.angleForDirection(direction), 6, 38);
        }
        direction = angleToCardinal(attackAngle);
        aimsByMouse = throwsByMouse;
        swing = currentWeapon.traits;
        comboStep = 0;
        comboWindow = 0;
        focusedSwing = hastySwing = false;
        pull = 0f;
        dropCharge();
        attacking = true;
        move = Move.THROW;
    }

    /** One tick of it: back with the arm, and off. */
    private void throwing() {
        int t = ++spriteCounter, lean = (int) Math.round(gp.scale) * (t < THROW_LETS_GO ? -2 : t < THROW_FREE ? 2 : 0);
        spriteNum = t < THROW_LETS_GO ? 1 : Math.min(5, 3 + (t - THROW_LETS_GO) / 4);
        animOffsetX = (int) Math.round(Math.cos(attackAngle)) * lean;
        animOffsetY = (int) Math.round(Math.sin(attackAngle)) * lean;
        if (t == THROW_LETS_GO && currentWeapon != null) {
            Entity sword = currentWeapon;
            int slot = inventory.indexOf(sword);
            if (slot >= 0 && thrown.fly(sword, attackAngle)) {
                inventory.remove(slot);
                currentWeapon = null;
                getAttack();
                getPlayerAttackImages();
                gp.playSE(SFX.SWING_HEAVY, 0.9f, sword.traits.thrown() == ThrowStyle.HEAVY ? 0.8f : 1.25f);
                gp.screenShake.kick(attackAngle, 5f);
            }
        }
        if (t >= THROW_END || t >= THROW_FREE && wantsToWalk()) endSwing();
    }

    /** As if it were in the hand for this one hit: works out what it does with the angle it flies at. */
    private void asBlow(Entity sword, double angle, float damage, Runnable blow) {
        Entity held = currentWeapon;
        double aim = attackAngle;
        WeaponTraits traits = swing;
        Move doing = move;
        int step = comboStep, stop = swingStop;
        boolean focused = focusedSwing, hasty = hastySwing;
        currentWeapon = sword;
        attackAngle = angle;
        swing = sword.traits;
        move = Move.SWING;
        comboStep = swingStop = 0;
        focusedSwing = hastySwing = false;
        flung = sword;
        flungDamage = damage;
        try {
            blow.run();
        } finally {
            currentWeapon = held;
            attackAngle = aim;
            swing = traits;
            move = doing;
            comboStep = step;
            swingStop = stop;
            focusedSwing = focused;
            hastySwing = hasty;
            flung = null;
        }
    }

    /** The thrown sword meets a thing of the map. True if it does not get past it. */
    boolean throwHits(Entity sword, double angle, int i) {
        Entity thing = gp.iTile[i];
        asBlow(sword, angle, 1f, () -> {
            damageInteractiveTile(i);
            if (gp.iTile[i] == thing) gp.iTile[i].onAttackHit(this);
        });
        return gp.iTile[i] == thing && !(thing instanceof tile.IT_GrassPatch plant && plant.isBurning()) && !(thing instanceof tile.IT_CrackedFloor) && (thing.collision || thing instanceof tile.IT_Lever || thing instanceof tile.IT_Statue);
    }

    /** The thrown sword meets a monster. False if that one got out of its way. */
    boolean throwWounds(Entity sword, double angle, int i, float damage) {
        Entity m = gp.monster[i];
        int before = m.life;
        asBlow(sword, angle, damage, () -> damageMonster(i, strenght + sword.attackValue));
        return m.life < before;
    }

    // ── The bow ──────────────────────────────────────────────────────────────

    public final Bow bow = new Bow(gp, this);
    private static Entity ARROW;                                 // stands in for the sword while a hit of an arrow is worked out

    private Entity arrowAsBlow() {
        if (ARROW == null || ARROW.gp != gp) {
            ARROW = new Entity(gp);
            ARROW.name = "Arrow";
            ARROW.type = TYPE_SWORD;
            ARROW.knockBackPower = 2;
        }
        return ARROW;
    }

    boolean canShoot() {
        return !attacking && !dashing && !hop.isOn() && !isSwimming && !climber.isHolding() && pulling == null && !gp.inputLocked && !playerDying && !isPulled();
    }

    void beginsToPull() {
        dropCharge();
        idleDelayCounter = 0;
        shownAt = gp.ticks();
    }

    void turnTo(double angle) { direction = angleToCardinal(angle); }

    /** How many tiles above the ground they stand. */
    int height() { return gp.eHandler.secrets.heights.of(this); }

    /** A step back with the shot, seen only. */
    void recoils(double angle, float hard) {
        int px = (int) Math.round(gp.scale) * (hard > 0.6f ? 2 : 1);
        animOffsetX = -(int) Math.round(Math.cos(angle)) * px;
        animOffsetY = -(int) Math.round(Math.sin(angle)) * px;
        shownAt = gp.ticks();
    }

    void stands() { if (!attacking) animOffsetX = animOffsetY = 0; }

    /** With keys the bow finds somebody who is about there: monsters first, else a target. */
    boolean aimsAtTarget;
    double towardsTarget(double angle, double tiles, double degrees) {
        double to = towardsNearestMonster(angle, tiles, degrees);
        aimsAtTarget = false;
        if (to != angle) return to;
        double best = Math.toRadians(degrees);
        for (tile.interactiveTile e : gp.iTile) {
            if (!(e instanceof tile.IT_Target t) || !t.isUp() || t.straw) continue;
            double dx = t.faceX() - getCenterX(), dy = t.faceY() - getCenterY(), far = Math.hypot(dx, dy);
            if (far > tiles * gp.tileSize) continue;
            double a = Math.atan2(dy, dx + t.runs() * far / 15), off = Math.abs(Math.IEEEremainder(a - angle, Math.PI * 2));
            if (off >= best) continue;
            best = off;
            to = a;
            aimsAtTarget = true;
        }
        return to;
    }

    /** What a plain arrow does: never as much in the same time as the sword, but from afar. */
    int arrowPower() { return strenght + 2 + (currentWeapon == null ? 0 : currentWeapon.attackValue / 2); }

    /** An arrow meets a monster. False if that one got out of its way. @param up how high the shooter stood */
    boolean arrowWounds(ArrowShot a, int i, int up) {
        Entity m = gp.monster[i];
        int before = m.life, above = Math.max(0, Math.min(2, up - gp.eHandler.secrets.heights.of(m)));
        asBlow(arrowAsBlow(), a.angle(), Bow.damage(a) * (1f + 0.2f * above), () -> damageMonster(i, arrowPower()));
        return m.life < before || m.dying || !m.alive;
    }

    /** An arrow meets a crate, a barrel or a vase. True if that broke. */
    boolean arrowBreaks(int i, ArrowShot a) {
        tile.interactiveTile thing = gp.iTile[i];
        if (!(thing instanceof tile.Breakable b) || !b.givesToArrow(a.power())) return false;
        asBlow(arrowAsBlow(), a.angle(), 1f, () -> damageInteractiveTile(i));
        return gp.iTile[i] != thing;
    }

    void arrowHitsEye(Eye eye, ArrowShot a) {
        gp.playSE(SFX.GOT_GEM);
        eye.life -= Math.max(1, Math.round(arrowPower() * Bow.damage(a)) - eye.defense);
        generateParticle(this, eye);
        eye.invincible = true;
        eye.damageReaction();
        if (eye.life <= 0) eye.dying = true;
    }

    void sparkAt(int x, int y) { combatFx.spark(x, y, true); }

    void quakeAt(int x, int y) {
        combatFx.quake(x, y);
        gp.playSE(SFX.THUD, 1f, 0.8f);
        gp.screenShake.shake(5f, 10);
    }

    /** The sword is in the hand again. */
    void catches(Entity sword) {
        hasAgain(sword);
        throwRests = THROW_RESTS;
        gp.playSE(SFX.EQUIP, 0.9f, 1.25f);
        combatFx.spark(getCenterX(), getCenterY(), false);
        if (!quickHandsUnlocked || currentWeapon != sword || quickRests > 0) return;
        focus = Math.max(focus, QUICK_HANDS);
        quickRests = QUICK_RESTS;
    }

    void hasAgain(Entity sword) {
        for (int i = 0; i < gp.obj.length; i++) if (gp.obj[i] == sword) gp.obj[i] = null;
        gp.mapManager.noLongerLeft(sword);
        inventory.add(sword);                                   // its place was kept
        if (currentWeapon != null) return;
        currentWeapon = sword;
        getAttack();
        getPlayerAttackImages();
    }

    /** Whether this blow brings a cracked wall down. */
    public boolean breaksWalls() { return flung != null ? flung.traits.thrown() == ThrowStyle.HEAVY : isSpinning() || isCutting(); }
    boolean isCutting()      { return attacking && move == Move.CUT; }
    /** In a dash attack with the blade pointing ahead. */
    boolean isThrusting()    { return isCutting() && cut.thrusts(); }
    boolean isStabbing()     { return isCutting() && cut == DashAttack.STAB; }
    boolean leavesFire()     { return isCutting() && cut == DashAttack.FIRE; }
    /** How far the blade is held out, in art pixels. */
    int bladeOut() {
        if (!isStabbing()) return 8;
        int own = spriteCounter < SECOND_STAB ? spriteCounter : spriteCounter - SECOND_STAB;
        return own < 2 ? 2 : own < 6 ? 14 : 8;
    }
    /** The second stab goes in a little beside the first. */
    double bladeAngle()      { return isStabbing() ? attackAngle + (spriteCounter < SECOND_STAB ? -0.09 : 0.09) : attackAngle; }
    int cutFromX()           { return cutFromX; }
    int cutFromY()           { return cutFromY; }
    /** 0..1 while an attack is held, 0 for a short press. */
    float chargePosition()   { return isCharging() && !dashing ? Math.min(1f, (charge - CHARGE_SHOWS) / (float) Math.max(1, chargeTicks() - CHARGE_SHOWS)) : 0f; }
    boolean swingIsFocused() { return focusedSwing; }
    int focus()              { return focus; }
    boolean swingIsFlipped() { return swingFlip; }
    boolean isWalking()      { return movingThisFrame; }
    boolean isClimbing()     { return climber.isHolding(); }
    int leanX()              { return animOffsetX; }
    int leanY()              { return animOffsetY; }

    /** The slash and the sparks; RenderPipeline calls this after the monsters and the scenery. */
    public void drawCombatFx(GdxRenderer g2) {
        if (playerDying) return;
        combatFx.drawOver(g2);
        if (gp.gameState == GamePanel.playState) bow.drawOver(g2);
    }
    public void drawSwing(GdxRenderer g2) {
        if (playerDying) return;
        int far = !isThrusting() ? 0 : (int) Math.hypot(worldX - cutFromX(), worldY - cutFromY());
        if (attacking || chargePosition() > 0f) behindHills(g2, gp.tileSize * 7 / 2 + far, () -> combatFx.drawSwing(g2));
    }

    /** What the hero holds or swings, but not where a hill is in front of it. */
    void behindHills(GdxRenderer g2, int reach, Runnable draw) {
        gp.renderPipeline.hillFront().behind(g2, this, worldX + solidArea.x + solidArea.width / 2, worldY + solidArea.y + solidArea.height, reach, draw);
    }

    public void drawShadowSwing(GdxRenderer g2) {
        if (playerDying || !shadowIsThere()) return;
        gp.renderPipeline.hillFront().behind(g2, null, shadowX() + solidArea.x + solidArea.width / 2, shadowY() + solidArea.y + solidArea.height, gp.tileSize * 7 / 2, () -> combatFx.drawShadow(g2));
    }
    public void drawSparksBehind(GdxRenderer g2, gfx.geom.Rect thing, int foot) { if (!playerDying) combatFx.drawSparksBehind(g2, thing.x, thing.y, thing.width, thing.height, foot); }
    public void drawOnBack(GdxRenderer g2, Entity weapon, int centerX, int centerY, int px) { combatFx.drawOnBack(g2, weapon, centerX, centerY, px); }
    public void drawFire(GdxRenderer g2, Entity monster) { combatFx.drawFire(g2, monster); }
    /** What the player's attacks leave on the ground; under everybody. */
    public void drawOnGround(GdxRenderer g2) { combatFx.drawOnGround(g2); }
    /** Whether a thing covering this part of the world would cover some of the swing. */
    public boolean swingReaches(int x, int y, int w, int h) { return (attacking || chargePosition() > 0f) && combatFx.swingReaches(x, y, w, h); }
    public boolean shadowReaches(int x, int y, int w, int h) { return shadowIsThere() && combatFx.shadowReaches(x, y, w, h); }
    /** Where the shadow stands, for what is in front of it. */
    public int shadowFeet() { return shadowY() + gp.tileSize; }

    private static final Color FIRE_LIGHT = new Color(255, 150, 60);

    /** A swing lights up what is in front of the player, and so does a burning monster. Call after {@code lightning.clearLights()}. */
    public void addSwingLight(environment.Lightning lightning) {
        for (Entity m : gp.monster) {
            if (m == null || m.burnTicks <= 0 || !m.alive || m.dying) continue;
            lightning.addLight(m.getCenterX(), m.getCenterY(), gp.tileSize * 3 / 2, FIRE_LIGHT, 0.65f + (m.burnTicks / 5 % 2) * 0.1f);
        }
        for (int i = 0; i < flames.size(); i += 3) {
            int[] f = flames.get(i);
            lightning.addLight(f[0], f[1], gp.tileSize * 3 / 2, FIRE_LIGHT, 0.6f * Math.min(1f, (FLAME_LASTS - f[2]) / 30f) + (f[2] / 5 % 2) * 0.08f);
        }
        int shone = LEVEL_UP_SHOWS - levelUpBannerTimer;
        if (levelUpBannerTimer > 0 && shone < 60) lightning.addLight(getCenterX(), getCenterY(), gp.tileSize * 4, COLOR_LEVELUP_MSG, 0.9f * (1f - shone / 60f));
        float ready = chargePosition();
        if (ready > 0f) lightning.addLight(getCenterX(), getCenterY(), gp.tileSize * 2, COLOR_COMBO_PALE, ready >= 1f ? 0.5f : 0.3f * ready);
        float t = attacking ? swingPosition() : 1f;
        if (t < 0f || t >= 1f) return;
        if (move == Move.SPIN) {
            lightning.addLight(getCenterX(), getCenterY(), gp.tileSize * 3, COLOR_COMBO_PALE, 0.65f * (1f - t));
            return;
        }
        lightning.addLight(getCenterX() + (int) (Math.cos(attackAngle) * gp.tileSize), getCenterY() + (int) (Math.sin(attackAngle) * gp.tileSize),
                gp.tileSize * 2, COLOR_COMBO_PALE, 0.55f * (1f - t));
    }

    /** Eases the player a few px forward along attackAngle during the swing, wall-checked.
     *  Uses checkTileNext (tests a hypothetical position without depending on cardinal
     *  `direction`) since the kick vector is a free angle, not one of the 4 cardinals. */
    private void applyAttackKick(float targetPx) {
        float kx = (float) (Math.cos(attackAngle) * targetPx);
        float ky = (float) (Math.sin(attackAngle) * targetPx);
        int dxPx = Math.round(kx - kickOffsetX);
        int dyPx = Math.round(ky - kickOffsetY);
        // Also block the lunge against solid entities (objects/interactive tiles/NPCs/monsters), not
        // just static map tiles, checkTileNext alone let the lunge push the player straight through
        // e.g. a chest or an unbroken destructible it was attacking, since only tile geometry was
        // guarded against.
        if (dxPx != 0) {
            gp.cChecker.checkTileNext(this, worldX + dxPx, worldY);
            if (!collisionOn && !gp.cChecker.isSolidAt(this, worldX + dxPx, worldY)) {
                worldX += dxPx; kickOffsetX += dxPx;
            }
        }
        if (dyPx != 0) {
            gp.cChecker.checkTileNext(this, worldX, worldY + dyPx);
            if (!collisionOn && !gp.cChecker.isSolidAt(this, worldX, worldY + dyPx)) {
                worldY += dyPx; kickOffsetY += dyPx;
            }
        }
        collisionOn = false;
    }

    // Lazily loaded so nothing breaks before the asset exists, ResourceCache.loadImageIfPresent
    // already tolerates a missing file (returns null), same pattern as sliceAnim.png above.
    private static Sprite[] strikeImpactFrames;
    private static boolean strikeImpactLoadAttempted = false;

    // Fixed visual size/lifetime for the wall-impact stamp, same punch on every hit, no distance
    // scaling, so it always reads clearly.
    private static final float IMPACT_SIZE_SCALE = 1.5f;
    private static final int IMPACT_LIFE_TICKS = 18;

    // The debug cone-visual (drawAttackConeDebug) draws the swing as a fan of 17 ticks spanning the
    // full ATTACK_CONE_HALF_ANGLE spread. Only a graze near the outer edge of that fan shouldn't be
    // "enough" to trigger the wall impact/recoil, narrow the check to roughly the middle 3 of those
    // 17 ticks (so only a near-direct hit on the aim direction counts), by running the environment-hit
    // test against a slimmer cone. Tune by changing this one fraction.
    private static final double ENVIRONMENT_HIT_HALF_ANGLE_FRACTION = 3.0 / 16.0;

    private void performAttackHitbox(boolean first) {
        double radius = gp.tileSize * ATTACK_CONE_RADIUS_SCALE * swing.reach() / 100;
        boolean around = move == Move.SPIN;
        if (around) radius = spinRadius();
        double wide = ATTACK_CONE_HALF_ANGLE;
        if (move == Move.CUT) switch (cut) {
            case CUT, FIRE -> radius *= 0.72;     // one after the other, as it gets to them
            case STAB      -> { radius *= 1.05; wide *= 0.82; }
            case SLAM      -> { radius = Math.min(1.75, SLAM_REACH * swing.reach() / 100) * gp.tileSize; around = true; }
            default        -> { }
        }
        attackCone = new gfx.geom.Cone(getCenterX(), getCenterY(), radius, attackAngle, around ? Math.PI : wide);
        returnArrows();

        // Everything in the arc, each thing once per swing.
        boolean landed = false;
        for (int idx : gp.cChecker.checkEntityConeAll(attackCone, gp.iTile)) {
            if (!swingHits.add(gp.iTile[idx])) continue;
            boolean gives = gp.iTile[idx] instanceof tile.Breakable;
            damageInteractiveTile(idx);
            landed |= gives && gp.iTile[idx] == null;
            if (gp.iTile[idx] != null) gp.iTile[idx].onAttackHit(this);
        }
        for (int idx : gp.cChecker.checkEntityConeAll(attackCone, gp.monster)) {
            Entity m = gp.monster[idx];
            if (swingHits.contains(m) || m.isInvincibleTo(sessionPlayerId())) continue;
            swingHits.add(m);
            damageMonster(idx, attack);
            landed = true;
        }
        if (!first || landed) return; // what it hit took the blow, so nothing throws the player back

        // Swinging into a solid, non-monster collision (a wall, Tiled collision shape, object, NPC)
        // bounces the player back and stamps the strike-impact animation at the tip of the attack
        // cone. Monsters are excluded, hitting one already knocks THEM back via damageMonster above;
        // this is purely for "you swung into something solid that didn't take the hit". Checked
        // against a narrower cone than the actual swing (see ENVIRONMENT_HIT_HALF_ANGLE_FRACTION)
        // so only a hit near the aim direction counts, not a graze at the swing's outer edge.
        gfx.geom.Cone environmentHitCone = new gfx.geom.Cone(getCenterX(), getCenterY(), radius,
                attackAngle, ATTACK_CONE_HALF_ANGLE * ENVIRONMENT_HIT_HALF_ANGLE_FRACTION);
        gfx.geom.Rect contact = new gfx.geom.Rect();
        if (gp.cChecker.checkAttackEnvironmentHit(environmentHitCone, contact)) {
            spawnStrikeImpact(contact.x, contact.y);
            startEnvironmentRecoil();
            gp.screenShake.kick(attackAngle + Math.PI, 6f);
            gp.playSE(SFX.METAL, 0.7f, 0.7f);
            gp.playSE(SFX.WOOD, 0.8f, 0.8f);
            gp.triggerHitstop(2);
        }
    }

    // Environment-recoil state: a short, eased multi-frame push away from whatever the swing hit,
    // instead of one instant worldX/Y snap (which read as a teleport, not a "bounced off it" push).
    private double recoilTotalPx = 0;
    private double recoilAngle = 0;
    private int recoilTicksTotal = 0;
    private int recoilTicksLeft = 0;
    private double recoilPxDoneSoFar = 0;

    /**
 * Kick off a short recoil away from the attack direction, same push on every hit, regardless of
     * how far into the swing's reach it landed. This is a separate, simpler linear-ease push (see
     * tickEnvironmentRecoil) used only for "swung into a wall" feedback; actual hit knockback (being
     * struck by a monster/hazard) goes through the shared knockBackVectorX/Y + tickKnockback() burst
     * instead (see Player.knockBack() / Entity.tickKnockback()).
     */
    private void startEnvironmentRecoil() {
        recoilTotalPx = gp.tileSize * 0.34;
        recoilAngle = attackAngle + Math.PI; // straight back, away from the swing direction
        recoilTicksTotal = 10;
        recoilTicksLeft = recoilTicksTotal;
        recoilPxDoneSoFar = 0;
    }

    /** Advances the environment-recoil push by one frame, smootherstep (fast start, soft settle). */
    private void tickEnvironmentRecoil() {
        if (recoilTicksLeft <= 0) return;
        int elapsed = recoilTicksTotal - recoilTicksLeft;
        float tPrev = elapsed / (float) recoilTicksTotal;
        float tNow = (elapsed + 1) / (float) recoilTicksTotal;
        // Smootherstep (6t^5-15t^4+10t^3), same curve the attack lunge itself uses (applyAttackKick)
        // so this recoil reads consistently with the rest of the combat feel, flatter start AND
        // flatter arrival than a plain cubic ease-out, settling without any abrupt stop.
        double easedPrev = tPrev * tPrev * tPrev * (tPrev * (tPrev * 6f - 15f) + 10f);
        double easedNow = tNow * tNow * tNow * (tNow * (tNow * 6f - 15f) + 10f);
        int stepPx = (int) Math.round(recoilTotalPx * (easedNow - easedPrev) + recoilPxDoneSoFar);
        recoilPxDoneSoFar = recoilTotalPx * (easedNow - easedPrev) + recoilPxDoneSoFar - stepPx;

        int dxPx = (int) Math.round(Math.cos(recoilAngle) * stepPx);
        int dyPx = (int) Math.round(Math.sin(recoilAngle) * stepPx);
        if (dxPx != 0) {
            gp.cChecker.checkTileNext(this, worldX + dxPx, worldY);
            if (!collisionOn && !gp.cChecker.isSolidAt(this, worldX + dxPx, worldY)) worldX += dxPx;
        }
        if (dyPx != 0) {
            gp.cChecker.checkTileNext(this, worldX, worldY + dyPx);
            if (!collisionOn && !gp.cChecker.isSolidAt(this, worldX, worldY + dyPx)) worldY += dyPx;
        }
        collisionOn = false;
        recoilTicksLeft--;
    }

    private static final int STRIKE_IMPACT_FRAME_COUNT = 3;

    /** Stamps the Strike_impact.png flipbook at a fixed world point (attack cone tip), fixed size. */
    private void spawnStrikeImpact(int worldPx, int worldPy) {
        if (!strikeImpactLoadAttempted) {
            strikeImpactLoadAttempted = true;
            Sprite sheet = util.ResourceCache.loadImageIfPresent("/res/effects/Strike_impact.png");
            if (sheet != null) {
                int frameW = sheet.getWidth() / STRIKE_IMPACT_FRAME_COUNT;
                strikeImpactFrames = new Sprite[STRIKE_IMPACT_FRAME_COUNT];
                for (int i = 0; i < STRIKE_IMPACT_FRAME_COUNT; i++) {
                    strikeImpactFrames[i] = sheet.getSubimage(i * frameW, 0, frameW, sheet.getHeight());
                }
            }
        }
        if (strikeImpactFrames == null || gp.particlePool == null) return;
        Particle p = gp.particlePool.get();
        int size = Math.max(1, Math.round(gp.tileSize * IMPACT_SIZE_SCALE));
        p.setAsImpact(null, strikeImpactFrames, worldPx, worldPy, size, IMPACT_LIFE_TICKS);
        // As near as the player: in front of what the player stands in front of, and hidden by a tree that is
        // hit from behind. Its own height says nothing, a cliff or a tree is sorted by its foot.
        int feet = solidArea.y + solidArea.height - p.solidArea.y - p.solidArea.height;
        p.depthSortYOffset = worldY + depthSortYOffset - p.worldY + 1 + Math.max(0, feet);
        gp.particleList.add(p);
    }

    // Combat methods
    /**
     * This player's id within the active multiplayer session, or -1 in single-player. Used to make
     * monster i-frames per-attacker (see Entity#invincibleOwnerPid) so two players swinging at the
     * same mob don't cancel each other's hits.
     */
    public int sessionPlayerId() {
        if (gp.mpClient != null && gp.mpClient.isConnected()) return gp.mpClient.localId;
        if (gp.bleSession != null && gp.bleSession.isActive()) return gp.bleSession.getLocalId();
        return -1;
    }

    /** How the player is hitting right now, for quests that ask for it: dash, spin, focus, finish (the third hit) or swing. */
    private String way() {
        if (flung != null) return flung == ARROW ? "bow" : "throw";
        if (!attacking) return "";
        return move == Move.CUT ? "dash" : move == Move.SPIN ? "spin" : focusedSwing ? "focus" : comboStep == 2 ? "finish" : "swing";
    }

    public void damageMonster(int i, int attack) {        if (i != 999) {
            if (gp.monster[i].tryDodgeIncomingHit()) return;
            if (!gp.monster[i].isInvincibleTo(sessionPlayerId())) {
                boolean isHeavy = flung == null && swingIsHeavy();
                boolean pierces = isHeavy && swing.piercing() || flung != null && flung.traits.thrown() == ThrowStyle.PIERCE;
                boolean fromFront = isInFrontOf(gp.monster[i]);
                int shield = pierces && gp.monster[i].frontalArmor ? 0 : gp.monster[i].shields(fromFront, pierces || swingStaggers() || move == Move.CUT || move == Move.SPIN);
                if (shield == 2) {
                    isBlockedBy(gp.monster[i]);
                    return;
                }
                gp.monster[i].slainBy = way();
                gp.questManager.struck(gp.monster[i]);
                float comboMultiplier = flung != null ? flungDamage : move == Move.CUT ? cut.damage : move == Move.SPIN ? SPIN_DAMAGE : switch (comboStep) {
                    case 1  -> 1.15f;
                    case 2  -> 1.6f;
                    default -> 1.0f;
                };
                int effectiveAttack = Math.max(1, Math.round(attack * comboMultiplier * getTotalMeleeMultiplier() * (focusedSwing ? 2f : hastySwing ? HASTY_DAMAGE : 1f)));
                int kb = (currentWeapon != null) ? currentWeapon.knockBackPower / 2 : 1;
                if (kb < 1) kb = 1;
                if (isHeavy) kb = (int)(kb * 2.0f);
                if (flung != null) kb = Math.max(1, Math.round(kb * flung.traits.thrown().push));
                kb = Math.min(kb, MAX_KNOCKBACK_POWER);
                knockBack(gp.monster[i], kb, worldX, worldY);
                // the way the sword points, not just one of the four sides
                double blow = blowAngle(gp.monster[i]);
                gp.monster[i].knockBackVectorX = (int) Math.round(Math.cos(blow) * kb);
                gp.monster[i].knockBackVectorY = (int) Math.round(Math.sin(blow) * kb);
                if (isStabbing() && spriteCounter < SECOND_STAB) { // it has to be there for the second one
                    gp.monster[i].knockBackVectorX = gp.monster[i].knockBackVectorY = 0;
                    gp.monster[i].knockBackRemaining = 0;
                    gp.monster[i].knockBack = false;
                }
                int damage = Math.max(1, effectiveAttack - (pierces ? 0 : gp.monster[i].defense));
                boolean blocked = shield == 1;
                if (blocked) damage = Math.max(1, damage / 2);
                gp.monster[i].life -= damage;
                generateParticle(this, gp.monster[i]);

                Color sparkColor = switch (comboStep) {
                    case 1  -> COLOR_COMBO_GOLDEN;  // golden
                    case 2  -> COLOR_COMBO_FIERY;  // fiery orange
                    default -> COLOR_COMBO_PALE; // pale yellow
                };
                generateComboSparks(gp.monster[i], sparkColor, comboStep);
                spawnDamageNumber(gp.monster[i], damage, isHeavy);
                gp.monster[i].hitFlashCounter = isHeavy ? 10 : 7;
                boolean kills = gp.monster[i].life <= 0;
                soundOfHit(gp.monster[i], isHeavy, kills, blocked);
                combatFx.spark(gp.monster[i].getCenterX(), gp.monster[i].getCenterY(), isHeavy || kills);

                // A push with the blow; only what comes from all sides at once still shakes.
                if (move == Move.SPIN) gp.screenShake.shake(6f, 11);
                else gp.screenShake.kick(attackAngle, (move == Move.CUT ? 14f : comboStep == 2 ? 15f : comboStep == 1 ? 11f : 9f) + (kills ? 4f : 0f));
                if (kills || focusedSwing) gp.screenShake.shake(3f, 8);

                // The world holds its breath once per swing, or a crowd would feel like glue.
                int stop = kills || focusedSwing ? 6 : comboStep == 0 ? 2 : comboStep == 1 ? 3 : 5;
                if (stop > swingStop) {
                    gp.triggerHitstop(stop - swingStop);
                    swingStop = stop;
                }

                gp.monster[i].invincible = true;
                gp.monster[i].invincibleOwnerPid = sessionPlayerId();
                gp.monster[i].damageReaction();
                if (swing.burning()) ignite(gp.monster[i]);
                // Mana Siphon: restore 1 mana on a heavy hit
                if (manaSiphonUnlocked && isHeavy && mana < maxMana) {
                    mana++;
                }
                // Vampiric Strike: 15% chance to heal 1 HP on melee hit
                if (vampiricStrikeUnlocked && Math.random() < 0.15 && life < maxLife) {
                    life++;
                }
                if (gp.monster[i].life <= 0) {
                    killMonster(gp.monster[i]);
                    if (move == Move.CUT) cutCooldown = Math.max(1, cutCooldown - KILL_SAVES);
                }
                tellOthersOfDamage(i, damage);
            }
        }
    }

    /** The player stands where it looks, also a little to the side of that. */
    private boolean isInFrontOf(Entity m) {
        int dx = getCenterX() - m.getCenterX(), dy = getCenterY() - m.getCenterY();
        int ahead = switch (m.direction) { case DIR_UP -> -dy; case DIR_DOWN -> dy; case DIR_LEFT -> -dx; default -> dx; };
        return ahead > 0 && ahead >= 0.55 * Math.hypot(dx, dy);
    }

    /** A guard has stopped it: it rings, and throws the sword back a little. */
    private void isBlockedBy(Entity m) {
        m.invincible = true;
        m.invincibleOwnerPid = sessionPlayerId();
        m.hasBlocked();
        gp.playSE(SFX.METAL, 1.6f, 1.1f);
        combatFx.spark((getCenterX() + 2 * m.getCenterX()) / 3, (getCenterY() + 2 * m.getCenterY()) / 3, false);
        gp.screenShake.kick(attackAngle + Math.PI, 7f);
        if (swingStop < 3) {
            gp.triggerHitstop(3 - swingStop);
            swingStop = 3;
        }
    }

    /** The blow, and what it lands on. Each further one hit by the same swing sounds a little higher. */
    private void soundOfHit(Entity m, boolean heavy, boolean kills, boolean blocked) {
        float rise = 1f + 0.06f * Math.min(6, Math.max(0, swingHits.size() - 1)) + (move == Move.SWING && comboStep == 1 ? 0.08f : 0f);
        gp.playSE(heavy || kills ? SFX.HIT_HEAVY : SFX.HIT_LIGHT, blocked ? 0.6f : 1f, rise);
        if (kills) gp.playSE(SFX.KILL, 0.9f, rise);
        if (blocked) gp.playSE(SFX.METAL, 1.4f, 0.8f);
        else if (m.hitSound >= 0) gp.playSE(m.hitSound, kills ? 0.6f : 0.9f, rise * (heavy ? 0.88f : 1f));
    }

    /** Which way a hit throws: with the swing, outwards from a spin, aside from a cut. */
    private double blowAngle(Entity m) {
        boolean throwsAhead = move == Move.CUT && (cut == DashAttack.STAB || cut == DashAttack.SHADOW_STEP);
        if (move == Move.SWING || throwsAhead) return attackAngle;
        double dx = m.getCenterX() - getCenterX(), dy = m.getCenterY() - getCenterY();
        if (move == Move.SPIN || cut == DashAttack.SLAM) return Math.atan2(dy, dx);
        double side = Math.cos(attackAngle) * dy - Math.sin(attackAngle) * dx;
        return attackAngle + (side < 0 ? -1 : 1) * Math.PI / 2;
    }

    /** Sync mob damage to other players in multiplayer. */
    private void tellOthersOfDamage(int i, int damage) {
        Entity m = gp.monster[i];
        if (gp.mpClient != null && gp.mpClient.isConnected()) gp.mpClient.sendMobDamage(i, damage, m.life, m.maxLife, m.name);
        if (gp.bleSession != null && gp.bleSession.isActive()) gp.bleSession.sendMobDamage(i, damage, m.life, m.maxLife);
    }

    /** Damage that is not a blow of the sword itself: fire, or the shadow. */
    private void wound(int i, int damage) {
        Entity m = gp.monster[i];
        gp.questManager.struck(m);
        m.life -= damage;
        m.hpBarOn = true;
        m.hpBarCounter = 0;
        m.hitFlashCounter = Math.max(m.hitFlashCounter, 4);
        spawnDamageNumber(m, damage, false);
        if (m.life <= 0) killMonster(m);
        tellOthersOfDamage(i, damage);
    }

    // ── Fire (burning weapons) ───────────────────────────────────────────────

    private static final int BURN_TICKS = 120, BURN_EVERY = 30;

    private void ignite(Entity m) {
        if (!m.alive || m.dying) return;
        int phase = m.burnTicks % BURN_EVERY;                   // hitting it again must not put off the next burn
        m.burnTicks = phase == 0 ? BURN_TICKS : BURN_TICKS - BURN_EVERY + phase;
        m.burnDamage = Math.max(1, attack / 4);
    }

    private void tickFires() {
        tickFlames();
        for (int i = 0; i < gp.monster.length; i++) {
            Entity m = gp.monster[i];
            if (m == null || m.burnTicks <= 0 || !m.alive || m.dying) continue;
            if (--m.burnTicks % BURN_EVERY == 0) wound(i, m.burnDamage);
        }
    }

    /** One that dies on fire passes it on to those around it. */
    private void spreadFire(Entity from) {
        for (Entity m : gp.monster) {
            if (m == null || m == from || !m.alive || m.dying) continue;
            if (Math.hypot(m.getCenterX() - from.getCenterX(), m.getCenterY() - from.getCenterY()) < gp.tileSize * 2.2) ignite(m);
        }
    }

    // ── The shadow (shadow weapons): it stays behind and strikes the same place once more ───

    private static final int SHADOW_WAITS = 11, SHADOW_STRIKES = 6, SHADOW_LASTS = 26;
    private int shadowAge = -1;
    private int shadowX, shadowY, shadowSide;                    // worldX/worldY and direction of the player then
    private double shadowAngle;
    private boolean shadowFlip, shadowSpin;
    private float shadowReach = 1f;
    private final java.util.Set<Entity> shadowHits = new java.util.HashSet<>();

    private void castShadow() {
        shadowAge = 0;
        shadowX = worldX;
        shadowY = worldY;
        shadowSide = direction;
        shadowAngle = attackAngle;
        shadowSpin = move == Move.SPIN;
        if (move == Move.CUT && cut == DashAttack.SHADOW_STEP) {
            if (steppedTo == null) return;
            // It stands where the player would have, and strikes towards them.
            shadowAngle = Math.IEEEremainder(attackAngle + Math.PI, 2 * Math.PI);
            shadowSide = angleToCardinal(shadowAngle);
            int far = 52 + steppedTo.solidArea.width / 2;
            shadowX = steppedTo.getCenterX() - getCenterX() + worldX - (int) (Math.cos(shadowAngle) * far);
            shadowY = steppedTo.getCenterY() - getCenterY() + worldY - (int) (Math.sin(shadowAngle) * far);
        } else if (move == Move.CUT) {                           // it comes back the way the cut went
            shadowAngle = Math.IEEEremainder(attackAngle + Math.PI, 2 * Math.PI);
            shadowSide = angleToCardinal(shadowAngle);
        }
        shadowFlip = !swingFlip;                                 // it cuts back the other way
        shadowReach = swing.reach() / 100f;
        shadowHits.clear();
    }

    private void tickShadow() {
        if (shadowAge < 0) return;
        if (++shadowAge >= SHADOW_LASTS) {
            shadowAge = -1;
            return;
        }
        if (shadowAge == SHADOW_WAITS) gp.playSE(SFX.SWING_HEAVY, 0.6f, 0.75f);
        if (shadowAge < SHADOW_WAITS || shadowAge >= SHADOW_WAITS + SHADOW_STRIKES) return;
        gfx.geom.Cone cone = new gfx.geom.Cone(shadowX() + solidArea.x + solidArea.width / 2, shadowY() + solidArea.y + solidArea.height / 2,
                gp.tileSize * ATTACK_CONE_RADIUS_SCALE * shadowReach * (shadowSpin ? 1.3 : 1), shadowAngle, shadowSpin ? Math.PI : ATTACK_CONE_HALF_ANGLE);
        for (int i : gp.cChecker.checkEntityConeAll(cone, gp.monster)) {
            Entity m = gp.monster[i];
            if (!m.alive || m.dying || m.isInvincibleTo(sessionPlayerId()) || !shadowHits.add(m) || m.tryDodgeIncomingHit()) continue;
            gp.playSE(SFX.HIT_LIGHT, 0.8f, 0.7f);
            combatFx.shadowSpark(m);
            m.knockBackVectorX = (int) Math.round(Math.cos(shadowAngle) * 2);
            m.knockBackVectorY = (int) Math.round(Math.sin(shadowAngle) * 2);
            m.knockBack = true;
            m.invincible = true;
            m.invincibleOwnerPid = sessionPlayerId();
            m.damageReaction();
            wound(i, Math.max(1, attack / 2 - m.defense));
        }
    }

    boolean shadowIsThere()  { return shadowAge >= 0; }
    /** Below 0 while it waits, 0..1 while it strikes. */
    float shadowPosition()   { return shadowAge < SHADOW_WAITS ? -1f : Math.min(1f, (shadowAge - SHADOW_WAITS + 1) / 10f); }
    float shadowStrength()   { return Math.min(1f, Math.min(shadowAge / 5f, (SHADOW_LASTS - shadowAge) / 6f)); }
    int shadowX()            { return shadowX + (int) Math.round(Math.cos(shadowAngle) * shadowStep()) * (int) Math.round(gp.scale); }
    int shadowY()            { return shadowY + (int) Math.round(Math.sin(shadowAngle) * shadowStep()) * (int) Math.round(gp.scale); }
    /** It waits a step behind and leaps in with its blow, as what it hits has been pushed back. In art pixels. */
    private double shadowStep() {
        if (shadowSpin) return 0;
        double t = Math.max(0, Math.min(1, (shadowAge - SHADOW_WAITS + 3) / 6.0));
        return -13 + 47 * (1 - (1 - t) * (1 - t));
    }
    double shadowAngle()     { return shadowAngle; }
    boolean shadowFlip()     { return shadowFlip; }
    boolean shadowSpins()    { return shadowSpin; }
    Sprite shadowPicture()   {
        Sprite[][] frames = attackFrames3 != null ? attackFrames3 : attackFrames;
        if (frames == null || frames[shadowSide] == null || frames[shadowSide].length == 0) return null;
        int i = shadowAge < SHADOW_WAITS ? 0 : 1 + (shadowAge - SHADOW_WAITS) / 2;
        return frames[shadowSide][Math.min(i, frames[shadowSide].length - 1)];
    }

    /** Emit directional sparks with count/size scaling by combo step. */
    private void generateComboSparks(Entity target, Color color, int step) {
        int count = 4 + step * 2; // 4, 6, 8 sparks
        int baseSize = 3 + step;   // 3, 4, 5
        int baseX = 0, baseY = 0;
        switch (direction) {
            case DIR_UP    -> baseY = -1;
            case DIR_DOWN  -> baseY = 1;
            case DIR_LEFT  -> baseX = -1;
            case DIR_RIGHT -> baseX = 1;
        }
        for (int i = 0; i < count; i++) {
            Particle spark = gp.particlePool.get();
            int dx = baseX + (int)((Math.random() - 0.5) * 3);
            int dy = baseY + (int)((Math.random() - 0.5) * 3);
            if (dx == 0 && dy == 0) dx = 1;
            spark.setWithPosition(this, target, color, baseSize, 3, 12 + step * 2, dx, dy, Particle.STYLE_SPARK);
            gp.particleList.add(spark);
        }
    }

    private void handleAbilityInputs() {
        if (keyH.shockwavePressed) {
            if (shockwaveUnlocked && shockwaveCooldown == 0 && mana >= 1 && !attacking && !dashing) {
                castShockwave();
            }
            keyH.shockwavePressed = false;
        }

        if (keyH.voidSnarePressed) {
            if (voidSnareUnlocked && voidSnareCooldown == 0 && mana >= 1 && !attacking && !dashing) {
                castVoidSnare();
            }
            keyH.voidSnarePressed = false;
        }

        if (keyH.frostNovaPressed) {
            if (frostNovaUnlocked && frostNovaCooldown == 0 && mana >= 2 && !attacking && !dashing) {
                castFrostNova();
            }
            keyH.frostNovaPressed = false;
        }

        if (keyH.overdrivePressed) {
            if (overdriveUnlocked && overdriveCooldown == 0 && mana >= 2 && !attacking) {
                castOverdrive();
            }
            keyH.overdrivePressed = false;
        }
    }

    private void castShockwave() {
        mana -= 1;
        shockwaveCooldown = getShockwaveCooldownMax();
        gp.playSE(SFX.LEVEL_UP);
        gp.screenShake.shakeLight();
        gp.stirring.slam(getCenterX(), worldY + gp.tileSize - 10, 4);

        int radius = gp.tileSize * 2;
        for (int i = 0; i < gp.monster.length; i++) {
            Entity m = gp.monster[i];
            if (m == null || !m.alive || m.dying) continue;

            int dx = m.getCenterX() - getCenterX();
            int dy = m.getCenterY() - getCenterY();
            if (dx * dx + dy * dy > radius * radius) continue;

            if (!m.isInvincibleTo(sessionPlayerId())) {
                int damage = Math.max(1, (int)(attack * 0.9f * getTotalMeleeMultiplier()) - m.defense);
                m.life -= damage;
                m.invincible = true;
                m.invincibleOwnerPid = sessionPlayerId();
                m.hitFlashCounter = 6;
                m.damageReaction();
                applyRadialKnockback(m, 3);
                generateParticle(this, m);
                generateSparks(m);
                spawnDamageNumber(m, damage, false);
                if (m.life <= 0) {
                    killMonster(m);
                }
                // Sync mob damage to other players in multiplayer
                if (gp.mpClient != null && gp.mpClient.isConnected()) {
                    gp.mpClient.sendMobDamage(i, damage, m.life, m.maxLife, m.name);
                }
                if (gp.bleSession != null && gp.bleSession.isActive()) {
                    gp.bleSession.sendMobDamage(i, damage, m.life, m.maxLife);
                }
            }
        }

        for (int i = 0; i < 16; i++) {
            double angle = (Math.PI * 2.0 * i) / 16.0;
            int dx = (int)Math.round(Math.cos(angle) * 2);
            int dy = (int)Math.round(Math.sin(angle) * 2);
            Particle p = gp.particlePool.get();
            p.setWithPosition(this, this, COLOR_SHOCKWAVE_SPARK, 6, 3, 20, dx, dy, Particle.STYLE_SPARK);
            gp.particleList.add(p);
        }
    }

    private void castVoidSnare() {
        mana -= 1;
        voidSnareCooldown = getVoidSnareCooldownMax();
        gp.playSE(SFX.MENU_SELECT);

        int radius = gp.tileSize * 3;
        for (int i = 0; i < gp.monster.length; i++) {
            Entity m = gp.monster[i];
            if (m == null || !m.alive || m.dying) continue;

            int dx = getCenterX() - m.getCenterX();
            int dy = getCenterY() - m.getCenterY();
            int distSq = dx * dx + dy * dy;
            if (distSq > radius * radius) continue;

            double dist = Math.max(1.0, Math.sqrt(distSq));
            int pullX = (int)Math.round((dx / dist) * 22.0);
            int pullY = (int)Math.round((dy / dist) * 22.0);
            m.worldX += pullX;
            m.worldY += pullY;
            m.applyCrowdControl(30);

            Particle p = gp.particlePool.get();
            p.setWithPosition(this, m, COLOR_VOID_SNARE, 5, 2, 18, pullX == 0 ? 0 : pullX / Math.abs(pullX), pullY == 0 ? 0 : pullY / Math.abs(pullY), Particle.STYLE_SPARK);
            gp.particleList.add(p);
        }
    }

    private void castFrostNova() {
        mana -= 2;
        frostNovaCooldown = getFrostNovaCooldownMax();
        gp.playSE(SFX.MENU_SELECT);

        int radius = (int)(gp.tileSize * 2.4);
        for (int i = 0; i < gp.monster.length; i++) {
            Entity m = gp.monster[i];
            if (m == null || !m.alive || m.dying) continue;

            int dx = m.getCenterX() - getCenterX();
            int dy = m.getCenterY() - getCenterY();
            if (dx * dx + dy * dy > radius * radius) continue;

            m.applyCrowdControl(95);
            m.hitFlashCounter = 4;

            if (!m.isInvincibleTo(sessionPlayerId())) {
                int damage = Math.max(1, (int)(attack * 0.45f) - m.defense / 2);
                m.life -= damage;
                m.invincible = true;
                m.invincibleOwnerPid = sessionPlayerId();
                spawnDamageNumber(m, damage, false);
                if (m.life <= 0) {
                    killMonster(m);
                }
                // Sync mob damage to other players in multiplayer
                if (gp.mpClient != null && gp.mpClient.isConnected()) {
                    gp.mpClient.sendMobDamage(i, damage, m.life, m.maxLife, m.name);
                }
                if (gp.bleSession != null && gp.bleSession.isActive()) {
                    gp.bleSession.sendMobDamage(i, damage, m.life, m.maxLife);
                }
            }

            Particle p = gp.particlePool.get();
            p.setWithPosition(this, m, COLOR_FROST_NOVA, 6, 2, 22, 0, -1, Particle.STYLE_HIT);
            gp.particleList.add(p);
        }
    }

    private void castOverdrive() {
        mana -= 2;
        overdriveCooldown = getOverdriveCooldownMax();
        overdriveTimer = OVERDRIVE_DURATION;
        gp.playSE(SFX.LEVEL_UP);
        gp.ui.addMessage("OVERDRIVE engaged!", COLOR_OVERDRIVE_MSG);
    }

    private void applyRadialKnockback(Entity target, int power) {
        int dx = target.getCenterX() - getCenterX();
        int dy = target.getCenterY() - getCenterY();
        double dist = Math.max(1.0, Math.sqrt(dx * dx + dy * dy));

        int vx = (int)Math.round((dx / dist) * power);
        int vy = (int)Math.round((dy / dist) * power);
        if (vx == 0 && vy == 0) vx = 1;

        target.knockBackVectorX = vx;
        target.knockBackVectorY = vy;
        target.knockBackRemaining = power * (gp.tileSize / 3.0);
        target.knockBackPower = power;
        target.knockBack = true;
    }

    private void killMonster(Entity monster) {
        if (monster == null || monster.dying || !monster.alive) return;
        if (monster.burnTicks > 0) spreadFire(monster);
        int coinDrop = Math.max(1, monster.exp / 2);
        monster.beginDeath(monster.exp, 1, coinDrop);
        if (monster.projectile instanceof OBJ_Arrow) bow.loot(monster);
        gp.screenShake.shakeMedium();
        // Soul Reaper: heal 1 HP on kill
        if (soulReaperUnlocked && life < maxLife) {
            life++;
        }
        // Find monster index and sync death to other players in multiplayer
        if ((gp.mpClient != null && gp.mpClient.isConnected())
                || (gp.bleSession != null && gp.bleSession.isActive())) {
            for (int i = 0; i < gp.monster.length; i++) {
                if (gp.monster[i] == monster) {
                    if (gp.mpClient != null && gp.mpClient.isConnected()) gp.mpClient.sendMobDeath(i, monster.name);
                    if (gp.bleSession != null && gp.bleSession.isActive()) gp.bleSession.sendMobDeath(i);
                    break;
                }
            }
        }
    }

    /**
     * Apply knockback to a target entity: pushed in the direction the player is currently facing,
     * at a speed equal to `power` pixels per frame, travelling a distance proportional to power.
     * Same push on every hit regardless of how far into the attack's reach it landed.
     *
     * @param entity victim
     * @param power  strength (larger means farther/longer)
     * @param srcX   unused (kept for call-site compatibility)
     * @param srcY   unused (kept for call-site compatibility)
     */
    public void knockBack(Entity entity, int power, int srcX, int srcY) {
        int vx = 0, vy = 0;
        switch(direction) {
            case DIR_UP:    vy = -power; break;
            case DIR_DOWN:  vy = power;  break;
            case DIR_LEFT:  vx = -power; break;
            case DIR_RIGHT: vx = power;  break;
        }
        // assign vector and travel distance (quarter tile per power unit)
        entity.knockBackVectorX = vx;
        entity.knockBackVectorY = vy;
        entity.knockBackRemaining = power * (gp.tileSize / 4);
        entity.knockBackPower = power; // debug value
        entity.knockBack = true;
    }

    private void contactMonster(int i) {
        if (i != 999 && !invincible) {
            // ignore dying/dead monsters entirely
            if (gp.monster[i].dying || !gp.monster[i].alive) {
                return;
            }
            if (gp.monster[i].hurtsByTouch() && !gp.eHandler.secrets.apart(this, gp.monster[i])) hurtBy(gp.monster[i]);
        }
    }

    /** A monster got through to the player: what is left of its attack, and what comes back. */
    public void hurtBy(Entity monster) { hurtBy(monster, monster.attack); }

    /** The same, for one whose attacks are not all equally strong. */
    public void hurtBy(Entity monster, int power) {
            int damage = soften(power);

            // monster hit power is roughly its attack value (smaller)
            int kb = (power + 1) / 2;
            if (kb < 1) kb = 1;
            // Last Stand: immune to knockback when below 20% HP
            if (lastStandUnlocked && life > 0 && life <= maxLife * 0.2f) {
                kb = 0;
            }

            onHitByEnemy(damage, monster.worldX, monster.worldY, kb);

            // Thorns: reflect 4 damage to attacker
            if (thornsUnlocked) {
                monster.life -= 4;
                monster.hitFlashCounter = 4;
                if (monster.life <= 0) {
                    killMonster(monster);
                }
            }
    }

    /**
     * Everything that should happen, in one place, whenever ANY enemy source damages the player:
     * sound, blood, floating damage number, hit-flash + hit-pose animation, screen shake, hitstop,
     * and a knockback away from where the hit came from. The player keeps looking where they looked. Called from every player-damage path
     * (monster contact, generic Entity.checkCollision, projectiles, traps, boss attacks) so tuning
     * "how a hit feels" only ever needs to change here.
     *
     * @param damage        already-final damage amount (defense/perks already applied)
     * @param sourceWorldX  world X the hit came from, used to knock the player away from it
     * @param sourceWorldY  world Y the hit came from
     * @param knockbackPower 0 to skip knockback entirely (e.g. traps, or Last Stand immunity)
     */
    public void onHitByEnemy(int damage, int sourceWorldX, int sourceWorldY, int knockbackPower) {
        gp.playSE(SFX.PLAYER_HIT);
        letGo();
        bleed();
        spawnDamageNumber(this, damage, false);
        life -= damage;
        invincible = true;

        charge = 0;
        hitFlashCounter = 6;
        hitAnimCounter = HIT_TOTAL_FRAMES * hitTicksPerFrame(); // start hit sprite animation
        hitAnimFrame = 0;
        hitAnimDirection = direction; // lock current facing for hit animation
        gp.screenShake.kick(Math.atan2(worldY - sourceWorldY, worldX - sourceWorldX), 15f);
        gp.screenShake.shake(4f, 10);
        gp.triggerHitstop(3);

        // Knockback always pushes straight away from the source point, independent of facing.
        if (knockbackPower > 0) knockBackAwayFrom(sourceWorldX, sourceWorldY, knockbackPower);
    }

    /** Pushes the player directly away from (srcX, srcY), at any angle, unlike knockBack(), which
 * only pushes along the player's current cardinal facing. */
    private void knockBackAwayFrom(int srcX, int srcY, int power) {
        double dx = worldX - srcX;
        double dy = worldY - srcY;
        double dist = Math.hypot(dx, dy);
        if (dist < 0.01) { dx = 1; dy = 0; dist = 1; } // degenerate case: same point, pick a direction
        knockBackVectorX = (int) Math.round(dx / dist * power);
        knockBackVectorY = (int) Math.round(dy / dist * power);
        knockBackRemaining = power * (gp.tileSize / 4);
        knockBackPower = power;
        knockBack = true;
    }

    /**
     * Generate extra blood particles when player takes damage
     */
    public void bleed() {
        Color bloodColorA = COLOR_BLOOD_A;
        Color bloodColorB = COLOR_BLOOD_B;
        
        Particle p1 = gp.particlePool.get();
        p1.setWithPosition(this, this, bloodColorA, 9, 2, 24, -1, -2, Particle.STYLE_BLOOD);
        gp.particleList.add(p1);
        
        Particle p2 = gp.particlePool.get();
        p2.setWithPosition(this, this, bloodColorA, 9, 2, 24, 1, -2, Particle.STYLE_BLOOD);
        gp.particleList.add(p2);
        
        Particle p3 = gp.particlePool.get();
        p3.setWithPosition(this, this, bloodColorB, 7, 2, 20, 0, -1, Particle.STYLE_BLOOD);
        gp.particleList.add(p3);

        Particle p4 = gp.particlePool.get();
        p4.setWithPosition(this, this, bloodColorB, 6, 1, 18, -1, -1, Particle.STYLE_BLOOD);
        gp.particleList.add(p4);
    }

    /** Emit directional spark particles at the target hit point. */
    private void generateSparks(Entity target) {
        Color sparkColor = COLOR_COMBO_PALE;
        // Determine spark direction based on player facing
        int baseX = 0, baseY = 0;
        switch (direction) {
            case DIR_UP    -> baseY = -1;
            case DIR_DOWN  -> baseY = 1;
            case DIR_LEFT  -> baseX = -1;
            case DIR_RIGHT -> baseX = 1;
        }
        for (int i = 0; i < 6; i++) {
            Particle spark = gp.particlePool.get();
            int dx = baseX + (int)((Math.random() - 0.5) * 3);
            int dy = baseY + (int)((Math.random() - 0.5) * 3);
            if (dx == 0 && dy == 0) dx = 1;
            spark.setWithPosition(this, target, sparkColor, 4, 3, 14, dx, dy, Particle.STYLE_SPARK);
            gp.particleList.add(spark);
        }
    }

    /** Spawn teleport particles, called from KeyHandler. */
    public void spawnTeleportParticles(boolean implode) {
        Color tpColor = COLOR_TELEPORT;
        int count = 10;
        int half = gp.tileSize / 2;
        for (int i = 0; i < count; i++) {
            double angle = (2 * Math.PI / count) * i;
            int dx = (int) Math.round(Math.cos(angle));
            int dy = (int) Math.round(Math.sin(angle));
            if (implode) { dx = -dx; dy = -dy; }
            if (dx == 0 && dy == 0) dx = 1;

            Particle p = gp.particlePool.get();
            p.setWithPosition(this, this, tpColor, 5 + (int)(Math.random() * 3),
                implode ? 2 : 3, implode ? 12 : 18, dx, dy, Particle.STYLE_SPARK);
            // Offset from center
            p.fx = worldX + half + (float)((Math.random() - 0.5) * 16);
            p.fy = worldY + half + (float)((Math.random() - 0.5) * 16);
            p.worldX = (int) p.fx;
            p.worldY = (int) p.fy;
            gp.particleList.add(p);
        }
    }


    /** The way dust or water is thrown: to where the player comes from. */
    private double backwards() {
        return switch (direction) {
            case DIR_UP    -> Math.PI / 2;
            case DIR_DOWN  -> -Math.PI / 2;
            case DIR_LEFT  -> 0;
            default        -> Math.PI;
        };
    }

    private void spawnBobBurst() { Bits.kick(gp, getCenterX(), worldY + gp.tileSize - 12, backwards(), 7); }

    private void spawnSplashBurst() { Bits.splash(gp, getCenterX(), worldY + gp.tileSize - 14, backwards()); }

    private void spawnBobParticle(int count) { Bits.dust(gp, worldX + gp.tileSize / 2.0, worldY + gp.tileSize - 8, count); }

    // ── Gold ─────────────────────────────────────────────────────────────────

    private int sinceGold;

    /** A real one. */
    void gotNugget(gfx.Sprite picture) {
        coin += GoldDrop.NUGGET;
        gp.playSE(SFX.GOT_GEM, 0.9f, 0.7f);
        gp.ui.news.nugget(picture, GoldDrop.NUGGET);
    }

    /** Some more coins. */
    public void gotGold(int value, boolean heard) {
        coin += value;
        if (heard) GoldDrop.sound(gp, nuggets++);
        gp.ui.news.coins(value);
        sinceGold = 0;
    }
    private int nuggets;

    private void tickGold() {
        if (nuggets > 0 && ++sinceGold >= 40) nuggets = 0;     // the row of sounds begins anew
    }

    /** Ticks the experience bar is still bright after light has reached the player. */
    public int expGlow;
    void gotExperience() { expGlow = 14; }

    // ── Pushing crates and pots ──────────────────────────────────────────────

    private int pushHeld, pushedAt = -1000, pushDir = -1, pushGone;
    private tile.Breakable pushed;
    private boolean pushStuck;
    private Sprite[][] pushFrames;

    /** Leaning against a crate or pot right now. */
    public boolean isPushing() { return pushed != null && gp.ticks() - pushedAt < 3; }

    /**
     * Leans against a crate or pot. First up to it, then some straining, then it gives way, slowly at first. True if there was one, so that
     * the step is made.
     */
    private boolean pushes(int axisDir) {
        if (dashing || attacking || sessionPlayerId() >= 0) return false;
        if (isPushing() && pushDir != axisDir) return false;         // one way at a time
        int dx = axisDir == DIR_LEFT ? -1 : axisDir == DIR_RIGHT ? 1 : 0, dy = axisDir == DIR_UP ? -1 : axisDir == DIR_DOWN ? 1 : 0;
        int reach = speed + 3, x = worldX + feetArea.x, y = worldY + feetArea.y, wide = feetArea.width, tall = feetArea.height, gap = 0, most = 0, aside = 0;
        tile.Breakable found = null;
        for (tile.interactiveTile t : gp.iTile) {
            if (!(t instanceof tile.Breakable b) || !b.yields() || isSwimming && !b.floats() || gp.eHandler.secrets.apart(this, b)) continue;
            int bx = b.worldX + b.solidArea.x, by = b.worldY + b.solidArea.y, bw = b.solidArea.width, bh = b.solidArea.height;
            int over = dx != 0 ? Math.min(y + tall, by + bh) - Math.max(y, by) : Math.min(x + wide, bx + bw) - Math.max(x, bx);
            int far = dx > 0 ? bx - x - wide : dx < 0 ? x - bx - bw : dy > 0 ? by - y - tall : y - by - bh;
            if (far < -2 || far > reach || over <= most) continue;   // of two, the one that is more in the way
            found = b;
            gap = far;
            most = over;
            aside = dx != 0 ? y + tall / 2 < by + bh / 2 ? -1 : 1 : x + wide / 2 < bx + bw / 2 ? -1 : 1;
        }
        if (found == null) return false;
        if (most <= CORNER && !(isPushing() && pushed == found) && roundCorner(dx, dy, aside, most)) return true;
        if (gap > 0) return comesUpTo(dx * Math.min(gap, speed), dy * Math.min(gap, speed));
        if (found != pushed || pushDir != axisDir || gp.ticks() - pushedAt > 12) {
            pushHeld = 0;
            pushStuck = false;
        }
        pushed = found;
        pushDir = axisDir;
        pushedAt = gp.ticks();
        currentSpeed = Math.min(currentSpeed, defaultSpeed * found.weight().most()); // no leap once it is out of the way
        if (++pushHeld < found.weight().lean()) return true;
        int far = found.push(dx, dy, defaultSpeed);
        if (far < 0) {
            if (!pushStuck) {
                found.jolt(dx, dy);
                gp.playSE(SFX.THUD, 0.5f, found.weight().pitch());
            }
            pushStuck = true;
            return true;
        }
        pushStuck = false;
        boolean heavy = found.isHeavy();
        if ((pushHeld - found.weight().lean()) % (heavy ? 34 : 17) == 0) {
            gp.playSE(SFX.SCRAPE, heavy ? 0.75f : 0.45f, found.weight().pitch());
            Bits.dust(gp, found.getCenterX() - dx * found.solidArea.width / 2.0, found.worldY + found.solidArea.y + found.solidArea.height, heavy ? 4 : 1);
        }
        if (far > 0) {
            if (heavy && (pushGone + far) / 10 != pushGone / 10) traces().scrape(found, dx != 0);
            pushGone += far;
            comesUpTo(dx * far, dy * far);
        }
        return true;
    }

    private static final int CORNER = 6;                         // pixels

    /** Only a corner of it is in the way: past it, if there is room. */
    private boolean roundCorner(int dx, int dy, int aside, int most) {
        int sx = dx != 0 ? 0 : aside * most, sy = dx != 0 ? aside * most : 0;
        if (isShut(worldX + sx, worldY + sy) || isShut(worldX + sx + dx * 8, worldY + sy + dy * 8)) return false;
        int step = Math.min(most, 2);
        return comesUpTo(Integer.signum(sx) * step, Integer.signum(sy) * step);
    }

    private boolean isShut(int x, int y) {
        return gp.cChecker.rectHitsCollision(this, new gfx.geom.Rect(x + solidArea.x, y + solidArea.y, solidArea.width, solidArea.height)) || gp.cChecker.isSolidAt(this, x, y);
    }

    /** Something fell on a monster. */
    public void crushes(int monster, int damage) {
        gp.monster[monster].slainBy = "crush";
        gp.playSE(SFX.HIT_HEAVY, 0.9f, 0.8f);
        wound(monster, damage);
    }

    /** A monster has fallen into a pit: it counts as beaten. */
    void fellDown(Entity m) {
        m.slainBy = "fall";
        gp.questManager.struck(m);
        killMonster(m);
        m.isGone();
    }

    /** In the middle of a jump or a dash: over a pit, not in it. */
    /** Something may throw the hero through the air now. */
    public boolean canBeThrown() {
        return gp.gameState == GamePanel.playState && !hop.isOn() && !climber.isHolding() && !isSwimming && !playerDying && !gp.fall.hasHero() && !gp.passage.isOn() && !gp.inputLocked;
    }

    public void throwTo(int x, int y, int ticks, int high) {
        standReady();
        hop.throwTo(x, y, ticks, high);
    }

    /** Glow berries: until this tick the hero gives light. */
    public int shinesUntil;
    public boolean shines() { return shinesUntil > gp.ticks(); }

    boolean isLeaping() { return hop.isOn() || dashing || climber.isHolding(); }
    boolean isDead() { return playerDying; }

    /** Something heavy comes down where the player stands: they are put beside it. */
    public void isThrownAside(gfx.geom.Rect by, boolean hurts) {
        for (int far = 4; far <= gp.tileSize * 3 / 2; far += 4) for (int k = 0; k < 8; k++) {
            double a = Math.PI / 2 + (k % 2 == 0 ? 1 : -1) * ((k + 1) / 2) * Math.PI / 4;
            int x = worldX + (int) Math.round(Math.cos(a) * far), y = worldY + (int) Math.round(Math.sin(a) * far);
            gfx.geom.Rect feet = new gfx.geom.Rect(x + solidArea.x, y + solidArea.y, solidArea.width, solidArea.height);
            if (new gfx.geom.Rect(x + feetArea.x, y + feetArea.y, feetArea.width, feetArea.height).intersects(by) || gp.cChecker.hitsWall(feet) || gp.cChecker.isSolidAt(this, x, y)) continue;
            worldX = x;
            worldY = y;
            if (hurts && !invincible) onHitByEnemy(1, by.x + by.width / 2, by.y + by.height / 2, 2);
            return;
        }
    }

    private Traces traces() { return gp.traces; }

    /** So many pixels on, if there is room. */
    private boolean comesUpTo(int dx, int dy) {
        int nx = worldX + dx, ny = worldY + dy;
        gfx.geom.Rect me = new gfx.geom.Rect(nx + solidArea.x, ny + solidArea.y, solidArea.width, solidArea.height);
        if (gp.cChecker.rectHitsCollision(this, me) || gp.cChecker.isSolidAt(this, nx, ny)) return false;
        worldX = nx;
        worldY = ny;
        return true;
    }

    /** Drawn while pushing: the legs go as far as the crate does, and the body leans on it. */
    private void drawPushing(GdxRenderer g2, int x, int y) {
        int px = Math.max(1, (int) Math.round(gp.scale)), dir = pushDir;
        boolean strains = pushStuck || pushHeld < pushed.weight().lean();
        Sprite[] steps = pushFrames != null && dir < pushFrames.length ? pushFrames[dir] : null;
        boolean own = steps != null && steps.length > 0 && steps[0] != null;
        int count = own ? steps.length : walkFrames != null && dir < walkFrames.length && walkFrames[dir] != null ? walkFrames[dir].length : 1, i = strains ? 0 : pushGone / 9 % count;
        Sprite s = own ? steps[i] : getWalkFrameImage(dir, i + 1);
        if (s == null) return;
        if (strains && pushHeld / 5 % 2 == 0) x += px * (dir == DIR_LEFT ? -1 : dir == DIR_RIGHT ? 1 : 0);
        int size = gp.tileSize, side = dir == DIR_LEFT ? -1 : dir == DIR_RIGHT ? 1 : 0;
        if (own || side == 0) {
            g2.drawImage(s, x, y + (own ? 0 : dir == DIR_UP ? -px : px), size, size);
            return;
        }
        int rows = s.nativeHeight(), parts = 4;
        for (int p = 0; p < parts; p++) g2.drawImageRows(s, p * rows / parts, rows / parts, x + side * px * new int[] { 3, 2, 1, 0 }[p], y + p * size / parts, size, size / parts, null, 1f);
    }

    /** Spawn a floating damage number above the target. */
    private void spawnDamageNumber(Entity target, int damage, boolean critical) {
        DamageNumber dn = gp.damageNumberPool.get();
        int x = target.worldX + gp.tileSize / 4;
        int y = target.worldY - 8;
        Color color = damage > 0 ? COLOR_DMG_RED : COLOR_DMG_GRAY;
        dn.set(x, y, String.valueOf(damage), color, critical);
        gp.damageNumbers.add(dn);
    }

    // Interaction methods
    private void pickUpObject(int i) {
        if (i != 999) {
            // Non-interactive technical entities (light sources, markers) are never pickable
            if (gp.obj[i].lightSource || gp.obj[i] instanceof object.OBJ_Chest c && c.isHidden()) return;

            // PICKUP ONLY OBJECTS
            if (gp.obj[i].type == TYPE_PICKUP_ONLY) {
                attackCanceled = true;
                if (gp.obj[i].use(this)) {
                    gp.obj[i] = null;
                } else return;
            }
            // INTERACTABLE OBJECTS (chests, doors, etc.), and a sword that sticks in the ground
            else if (gp.obj[i].type == TYPE_OBSTACLE || GroundItem.isGear(gp.obj[i])) {
                gp.nearbyInteractable = gp.obj[i]; // track for UI prompt
                if(keyH.enterPressed) {
                    attackCanceled = true;
                    gp.obj[i].interact();
                    keyH.enterPressed = false; // consume input so attack doesn't also trigger
                }
            }
            else if (gp.obj[i] instanceof object.OBJ_Coins coins) { // money goes into the purse, not into the bag
                attackCanceled = true;
                gp.playSE(SFX.GOT_GEM);
                coin += coins.coinValue;
                gp.ui.news.coins(coins.coinValue);
                gp.obj[i] = null;
            }
            else if (gp.obj[i].justLeft) return;
            // OBTAINABLE OBJECTS
            else if (canObtainItem(gp.obj[i])) {
                attackCanceled = true;
                gp.mapManager.noLongerLeft(gp.obj[i]);
                gp.playSE(SFX.EQUIP);
                Entity pickedObject = gp.obj[i];
                String objectName = pickedObject.name;
                int pickedAmount = Math.max(1, pickedObject.amount);
                gp.ui.news.got(pickedObject, pickedAmount);
                switch (objectName) {
                    case "Potion" -> {
                        gp.obj[i] = null;
                        break;
                    }
                    case "Boots" -> {
                        gp.obj[i] = null;
                        gp.player.speed += 1;
                        gp.bootsUnlocked = true;
                        break;
                    }
                    case "Key" -> {
                        gp.playSE(SFX.EQUIP);
                        hasKey++;
                        gp.obj[i] = null;

                    }
                    case "Tent" -> {
                        gp.playSE(SFX.EQUIP);
                        break;
                    }
                    case "Spell book" -> {
                        gp.playSE(SFX.EQUIP);
                        gp.obj[i] = null;
                        break;
                    }
                    default -> { }
                }
                if (pickedObject.removeOnPickup && gp.obj[i] == pickedObject) {
                    gp.obj[i] = null;
                }
            }
        }
    }

    public void lookAt(Entity n) {
        int dx = n.getCenterX() - getCenterX(), dy = n.getCenterY() - getCenterY();
        if (Math.abs(dx) >= Math.abs(dy)) direction = dx >= 0 ? DIR_RIGHT : DIR_LEFT;
        else direction = dy >= 0 ? DIR_DOWN : DIR_UP;
    }

    private void interactNPC(int i) {
        if (gp.keyH.enterPressed) {
            if (i != 999) {
                attackCanceled = true;
                learned("talk");
                gp.npc[i].speak();
            } else {
                Entity n = talkTarget();
                if (n != null) {
                    attackCanceled = true;
                    lookAt(n);
                    learned("talk");
                    n.speak();
                }
            }
        }
    }

    /** Some things can be used from a step away, like people: a board one reads. */
    private void reachObject() {
        if (talkTarget() != null) return;
        map.Decks.Deck rolled = gp.eHandler.secrets.decks.rolledNear(this);
        if (rolled != null) {
            gp.nearbyInteractable = rolled.bridge.bundle();
            if (!keyH.enterPressed) return;
            attackCanceled = true;
            keyH.enterPressed = false;
            rolled.bridge.bundle().interact();
            Bits.dust(gp, rolled.end.rollX(), rolled.end.rollY(), 4);
            gp.nearbyInteractable = null;
            return;
        }
        for (tile.interactiveTile t : gp.iTile) {
            if (t == null || !t.isUsable() || !inReachOf(t, t.interactRange) || !facing(t) || gp.eHandler.secrets.apart(this, t)) continue;
            gp.nearbyInteractable = t;
            if (!keyH.enterPressed) return;
            attackCanceled = true;
            keyH.enterPressed = false;
            t.interact();
            return;
        }
        for (Entity e : gp.obj) {
            if (e == null || e.onlyDecoration || e.type != TYPE_OBSTACLE && !GroundItem.isGear(e) || !inReachOf(e, e.interactRange) || !facing(e) || gp.eHandler.secrets.apart(this, e)) continue;
            gp.nearbyInteractable = e;
            if (!keyH.enterPressed) return;
            attackCanceled = true;
            keyH.enterPressed = false;
            e.interact();
            return;
        }
    }

    /** How far it is to what blocks the way of a thing, not to its middle: a board is wide. */
    private boolean inReachOf(Entity e, int range) {
        if (range <= 0) return false;
        int x = e.worldX + e.solidArea.x, y = e.worldY + e.solidArea.y;
        for (gfx.geom.Rect own : new gfx.geom.Rect[] { solidArea, feetArea }) {
            int fx = worldX + own.x + own.width / 2, fy = worldY + own.y + own.height / 2;
            int dx = Math.max(Math.max(x - fx, 0), fx - x - e.solidArea.width), dy = Math.max(Math.max(y - fy, 0), fy - y - e.solidArea.height);
            if (dx * dx + dy * dy <= range * range) return true;
        }
        return false;
    }

    private boolean facing(Entity e) {
        int x = e.worldX + e.solidArea.x, y = e.worldY + e.solidArea.y;
        return switch (direction) {
            case DIR_UP    -> y < getCenterY();
            case DIR_DOWN  -> y + e.solidArea.height > getCenterY();
            case DIR_LEFT  -> x < getCenterX();
            default        -> x + e.solidArea.width > getCenterX();
        };
    }

    /** The one Enter would talk to: the nearest in reach, if you look their way or stand right next to them. */
    public Entity talkTarget() {
        Entity best = null;
        double nearest = Double.MAX_VALUE;
        for (Entity n : gp.npc) {
            if (n == null || n.interactRange <= 0) continue;
            int dx = n.getCenterX() - getCenterX(), dy = n.getCenterY() - getCenterY();
            double d = Math.hypot(dx, dy);
            if (d > Math.max(n.interactRange, gp.tileSize * 1.5) || d >= nearest) continue;
            int ahead = switch (direction) {
                case DIR_DOWN  -> dy;
                case DIR_UP    -> -dy;
                case DIR_LEFT  -> -dx;
                default        -> dx;
            };
            if (ahead <= 0 && d > gp.tileSize * 1.25 || gp.eHandler.secrets.apart(this, n)) continue;
            best = n;
            nearest = d;
        }
        return best;
    }

    /** Whether a click on somebody is close enough to talk to them. */
    public boolean canTalkTo(Entity n) {
        return n != null && n.interactRange > 0 && !gp.eHandler.secrets.apart(this, n)
                && Math.hypot(n.getCenterX() - getCenterX(), n.getCenterY() - getCenterY()) <= Math.max(n.interactRange, gp.tileSize * 2.5);
    }

    private void damageInteractiveTile(int i) {
        if (gp.iTile[i] != null && gp.iTile[i].destructible && gp.iTile[i].isCorrectItem(this) && !gp.iTile[i].invincible) {
            Entity tile = gp.iTile[i];
            if (tile instanceof tile.IT_GrassPatch plant) {
                boolean fire = flung != null ? swing.thrown() == ThrowStyle.FIRE : move == Move.CUT && cut == DashAttack.FIRE;
                double way = flung != null || move == Move.CUT ? attackAngle
                    : Math.atan2(plant.worldY + gp.tileSize / 2 - getCenterY(), plant.middleX() - getCenterX()) + (swingFlip ? -0.8 : 0.8); // along with the blade
                if (plant.hit(flung != null || move != Move.SWING, fire, way) && gp.iTile[i] == plant) gp.iTile[i] = null;
                return;
            }
            gp.iTile[i] = null;
            if (tile instanceof tile.Breakable breakable) {
                breakable.spawnDestroyBurst();
                gp.mapManager.broke(breakable);
            } else {
                generateParticle(tile, tile);
            }
            gp.screenShake.shakeLight();

            if (tile instanceof tile.IT_Pot && Math.random() < 0.3) {
                for (int j = 0; j < gp.obj.length; j++) {
                    if (gp.obj[j] != null) continue;
                    gp.obj[j] = new object.OBJ_Heart(gp);
                    gp.obj[j].worldX = tile.worldX - gp.tileSize / 4;
                    gp.obj[j].worldY = tile.worldY;
                    break;
                }
            }
        }
    }

    // Inventory methods
    public void selectItem() {
        int itemIndex = gp.ui.getItemIndexOnSlot();
        if (itemIndex < inventory.size()) {
            Entity selectedItem = inventory.get(itemIndex);

            if (selectedItem.type == TYPE_SWORD || selectedItem.type == TYPE_BOOK) {
                currentWeapon = selectedItem;
                attack = getAttack();
                gp.ui.news.aside("Equipped " + selectedItem.name + ".");
                gp.playSE(SFX.MONSTER_HIT); // equip sound
            } else if (selectedItem.type == TYPE_SHIELD) {
                currentShield = selectedItem;
                defense = getDefense();
                gp.ui.news.aside("Equipped " + selectedItem.name + ".");
                gp.playSE(SFX.MONSTER_HIT);
            } else if (selectedItem.type == TYPE_CONSUMABLE) {
                attackCanceled = true;
                if (selectedItem.use(this) && !"Potion".equals(selectedItem.name)) {
                    gp.ui.news.aside("Used " + selectedItem.name + ".");
                    gp.playSE(SFX.LEVEL_UP); // generic use sound
                    if (selectedItem.amount > 1) {
                        selectedItem.amount--;
                    } else {
                        inventory.remove(itemIndex);
                    }
                }
            }
        }
    }

    /** By its name or its id; a fine piece also counts as an ordinary one. */
    private static boolean isCalled(Entity item, String what) {
        return what.equalsIgnoreCase(item.name) || what.equalsIgnoreCase(item.itemId) || what.equalsIgnoreCase(data.ItemFactory.base(item.itemId));
    }

    /** One thing in the bag becomes another, in the same place and still in the hand. False if it is not in the bag. */
    public boolean exchange(Entity old, Entity now) {
        int i = inventory.indexOf(old);
        if (i < 0) return false;
        inventory.set(i, now);
        if (currentWeapon == old) currentWeapon = now;
        if (currentShield == old) currentShield = now;
        getAttack();
        getDefense();
        getPlayerAttackImages();
        return true;
    }

    public int searchItemInInventory(String itemName) {
        int itemIndex = 999;
        for (int i = 0; i < inventory.size(); i++) {
            Entity item = inventory.get(i);
            if (isCalled(item, itemName)) {
                itemIndex = i;
                break;
            }
        }
        return itemIndex;
    }

    /** Something handed over by somebody. The first sword goes straight into the hand. */
    public void receive(Entity item) {
        if (!canObtainItem(item) || currentWeapon != null || item.type != TYPE_SWORD) return;
        currentWeapon = item;
        attack = getAttack();
        getPlayerAttackImages();
        gp.playSE(SFX.EQUIP);
        gp.ui.news.got(item, 1);
    }

    /** How many more things fit into the bag. The place of a thrown sword is kept. */
    public int freeSlots() { return Math.max(0, maxInventorySize - inventory.size() - (thrown.isAway() ? 1 : 0)); }

    public boolean hasRoomFor(Entity item) {
        return freeSlots() > 0 || item.stackable && searchItemInInventory(item.name) != 999;
    }

    /** Put something into the bag and say so. Boots are put on. False if there is no room. */
    public boolean take(Entity item) {
        int amount = Math.max(1, item.amount);
        if (!canObtainItem(item)) return false;
        gp.playSE(SFX.EQUIP);
        gp.ui.news.got(item, amount);
        if ("boots".equals(item.itemId)) gp.bootsUnlocked = true;
        return true;
    }

    /** A present: into the bag, or at your feet if that is full. */
    public void take(String itemId) {
        Entity item = data.ItemFactory.create(gp, itemId);
        if (item == null || take(item)) return;
        gp.ui.news.no("Your bag is full. It lies on the ground.");
        GoldDrop.item(gp, item, getCenterX(), worldY + gp.tileSize - 8);
    }

    public int countOf(String itemId) {
        int n = 0;
        for (Entity e : inventory) if (isCalled(e, itemId)) n += Math.max(1, e.amount);
        return n;
    }

    /** Take that many out of the bag; they must be in it. */
    public void spend(String itemId, int count) {
        for (int i = inventory.size() - 1; i >= 0 && count > 0; i--) {
            Entity e = inventory.get(i);
            if (!isCalled(e, itemId)) continue;
            int had = Math.max(1, e.amount), used = Math.min(had, count);
            count -= used;
            if (used == had) inventory.remove(i);
            else e.amount = had - used;
        }
    }

    public boolean canObtainItem(Entity item) {
        if (item == null) {
            System.err.println("canObtainItem() called with null item!");
            return false;
        }
        boolean canObtain = false;
        int pickupAmount = Math.max(1, item.amount);
        // CHECK IF ITEM IS STACKABLE
        if (item.stackable) {
            int index = searchItemInInventory(item.name);
            if (index != 999) {
                inventory.get(index).amount += pickupAmount;
                canObtain = true;
            } else {
                if (freeSlots() > 0) {
                    inventory.add(item);
                    canObtain = true;
                }
            }
        } else {
            if (freeSlots() > 0) {
                inventory.add(item);
                canObtain = true;
            }
        }
        return canObtain;
    }

    public int getCurrentWeaponSlot() {
        int currentWeaponSlot = 0;
        for (int i = 0; i < inventory.size(); i++) {
            if (inventory.get(i) == currentWeapon) {
                currentWeaponSlot = i;
            }
        }
        return currentWeaponSlot;
    }

    public int getCurrentShieldSlot() {
        int currentShieldSlot = 0;
        for (int i = 0; i < inventory.size(); i++) {
            if (inventory.get(i) == currentShield) {
                currentShieldSlot = i;
            }
        }
        return currentShieldSlot;
    }

    /** Throw the chosen thing from the bag on the ground in front of you, one of them or all. It lies there until somebody takes it. */
    public void dropItem(boolean all) { dropItem(gp.ui.getItemIndexOnSlot(), all, null); }

    /** @param aim a place in the world to throw it to, or as near as possible; null for just ahead */
    public void dropItem(int index, boolean all, int[] aim) {
        if (index < 0 || index >= inventory.size()) return;
        Entity item = inventory.get(index), part = item;
        int[] spot = isSwimming || playerDying ? null : aim == null ? freeSpot() : spotNear(aim[0], aim[1]);
        String no = item instanceof object.OBJ_Key || "Key".equals(item.name) ? "You had better keep the key."
            : "boots".equalsIgnoreCase(item.itemId) ? "You are wearing them."
            : isSwimming ? "Not here in the water." : spot == null ? "There is no room for it here." : null;
        if (no == null && item.amount > 1 && !all) {
            Entity one = item.itemId == null ? null : gp.saveLoad.getObject(item.itemId);
            if (one != null) part = one;                      // otherwise all of them together
        }
        if (no == null) {
            part.worldX = spot[0] - gp.tileSize / 2;
            part.worldY = spot[1] - gp.tileSize * 3 / 4;
            part.tmxId = 0;
            GroundItem.toss(part, getCenterX(), worldY + gp.tileSize - 8);
            if (!gp.mapManager.leave(part)) no = "There is no room for it here.";
        }
        if (no != null) {
            gp.ui.news.no(no);
            gp.playSE(SFX.PLAYER_HIT, 0.4f, 1f);
            return;
        }
        if (part != item) item.amount--;
        else {
            boolean held = item == currentWeapon || item == currentShield;
            unequipIfCurrent(item);
            inventory.remove(index);
            if (held) {
                getAttack();
                getDefense();
                getPlayerAttackImages();
            }
        }
        gp.ui.news.aside("You put down the " + part.name + (part.amount > 1 ? " (" + part.amount + ")" : "") + ".");
        gp.playSE(SFX.WEAPON_SWING, 0.4f, 1.3f);
        if (!attacking && aim != null) {
            int dx = spot[0] - getCenterX(), dy = spot[1] - getCenterY();
            direction = Math.abs(dx) >= Math.abs(dy) ? dx >= 0 ? DIR_RIGHT : DIR_LEFT : dy >= 0 ? DIR_DOWN : DIR_UP;
        }
    }

    /** The free place nearest to this one, at most three tiles away; if there is none, any around the feet. */
    private int[] spotNear(int x, int y) {
        int fx = getCenterX(), fy = worldY + solidArea.y + solidArea.height / 2;
        double far = Math.hypot(x - fx, y - fy), k = far < 1 ? 1 : Math.max(gp.tileSize, Math.min(gp.tileSize * 3, far)) / far;
        x = fx + (int) ((x - fx) * k);
        y = far < 1 ? fy + gp.tileSize : fy + (int) ((y - fy) * k);
        for (int r = 0; r <= gp.tileSize * 5 / 4; r += gp.tileSize / 4) {
            for (int i = 0; i < (r == 0 ? 1 : 12); i++) {
                int sx = x + (int) (Math.cos(i * Math.PI / 6) * r), sy = y + (int) (Math.sin(i * Math.PI / 6) * r);
                if (Math.hypot(sx - fx, sy - fy) >= gp.tileSize * 0.8 && roomAt(fx, fy, sx, sy)) return new int[]{ sx, sy };
            }
        }
        return freeSpot();
    }

    /** Somewhere around the feet where a thing can lie and be reached again, looking ahead first. Null if there is nowhere. */
    int[] freeSpot() {
        int fx = getCenterX(), fy = worldY + solidArea.y + solidArea.height / 2;
        double ahead = main.MouseHandler.angleForDirection(direction);
        for (int far = gp.tileSize; far <= gp.tileSize * 2; far += gp.tileSize / 2) {
            for (int i = 0; i < 12; i++) {
                double a = ahead + (i + 1) / 2 * (i % 2 == 0 ? 1 : -1) * Math.PI / 6;
                int x = fx + (int) (Math.cos(a) * far), y = fy + (int) (Math.sin(a) * far * 0.85);
                if (roomAt(fx, fy, x, y)) return new int[]{ x, y };
            }
        }
        return null;
    }

    private boolean blocks(int x, int y) { return gp.cChecker.rectHitsCollision(this, new gfx.geom.Rect(x - 2, y - 2, 4, 4)); }
    public boolean isHopping() { return hop.isOn(); }

    boolean roomAt(int fx, int fy, int x, int y) {
        int T = gp.tileSize;
        if (x < T / 2 || y < T || x > gp.tileM.currentMapCols * T - T / 2 || y > gp.tileM.currentMapRows * T - T / 2) return false;
        if (gp.weather.isWater(x / T, y / T) || gp.eHandler.isInWaterZone(x - 8, y - 8, 16, 16)) return false;
        int steps = Math.max(4, (int) (Math.hypot(x - fx, y - fy) / 12));
        for (int s = 1; s <= steps; s++) if (blocks(fx + (x - fx) * s / steps, fy + (y - fy) * s / steps)) return false; // no wall between
        if (blocks(x - 14, y) || blocks(x + 14, y)) return false;
        for (Entity e : gp.obj) {
            if (e == null || e.lightSource || e == thrown.item()) continue;
            if (e.type == TYPE_OBSTACLE ? covers(e, x, y, 18) : Math.abs(e.getCenterX() - x) < 38 && Math.abs(GroundItem.foot(e) - y) < 30) return false;
        }
        for (Entity e : gp.iTile) if (e != null && e.collision && covers(e, x, y, 14)) return false;
        for (Entity e : gp.npc) if (e != null && covers(e, x, y, 14)) return false;
        return true;
    }

    private static boolean covers(Entity e, int x, int y, int more) {
        int left = e.worldX + e.solidArea.x, top = e.worldY + e.solidArea.y;
        return x > left - more && x < left + e.solidArea.width + more && y > top - more && y < top + e.solidArea.height + more;
    }

    final Swim swim = new Swim(gp, this);
    public boolean swimsBelow(tile.IT_Bridge b) { return swim.isBelow(b); }
    /** At once, also out of a dash. */
    void halts() {
        if (dashing) {
            dashing = false;
            dashCounter = evadeRecovery = 0;
            invincibleCounter = 54;
            nextAttack = Attack.NONE;
        }
        speed = defaultSpeed + bootSpeed();
        currentSpeed = inertiaVelX = inertiaVelY = 0f;
    }
    void dive(int x, int y) { hop.throwTo(x, y, 18, gp.tileSize / 2); }
    /** Carried on through the water. */
    void glide(float fast, float dx, float dy) {
        double far = Math.max(1, Math.hypot(dx, dy));
        currentSpeed = fast;
        inertiaVelX = (float) (dx / far * fast);
        inertiaVelY = (float) (dy / far * fast);
    }

    private final Hop hop = new Hop(gp, this);   // down from a cliff
    private final Climber climber = new Climber(gp, this); // on vines, ladders and steps
    private Sprite[][] climbFrames;
    private Entity pulling;             // the sword or shield somebody is about to have

    /** Begin to take a sword or shield that is in the ground. */
    void pullOut(Entity item) {
        if (pulling != null || dashing || attacking || playerDying || thrown.item() == item) return;
        if (!hasRoomFor(item)) {
            gp.ui.news.no("Your bag is full.");
            return;
        }
        pulling = item;
        item.pull = 0;
        charge = 0;
        lookAt(item);
    }

    /** Begin to pull at the sword in a stone. */
    public boolean pullAt(object.OBJ_SwordStone stone) {
        if (pulling != null || dashing || attacking || playerDying) return false;
        pulling = stone;
        charge = 0;
        lookAt(stone);
        return true;
    }

    /** From now on this is what is in the hand. */
    public void hold(Entity weapon) {
        if (!inventory.contains(weapon)) return;
        currentWeapon = weapon;
        getAttack();
        getPlayerAttackImages();
    }

    private void letGo() {
        bow.drop();
        if (pulling instanceof object.OBJ_SwordStone stone) stone.letGo();
        if (pulling != null) pulling.pull = 0;
        pulling = null;
    }

    /** The hero stands still and pulls. */
    private void updatePull() {
        Entity item = pulling;
        keyH.enterPressed = false;
        gp.mouseH.leftClicked = false;
        gp.nearbyInteractable = null;
        currentSpeed = 0;
        updateWindDownOrIdle();
        if (!java.util.Arrays.asList(gp.obj).contains(item)) {
            letGo();
            return;
        }
        if (item instanceof object.OBJ_SwordStone stone) {
            if (stone.pull()) letGo();
            return;
        }
        GroundItem.pulling(item, ++item.pull);
        if (item.pull < (item.type == TYPE_SHIELD ? GroundItem.PULL_SHIELD : GroundItem.PULL)) return;
        letGo();
        if (!canObtainItem(item)) return;
        for (int i = 0; i < gp.obj.length; i++) if (gp.obj[i] == item) gp.obj[i] = null;
        gp.mapManager.noLongerLeft(item);
        gp.playSE(SFX.EQUIP);
        gp.ui.news.got(item, 1);
        if (item.type == TYPE_SHIELD && currentShield == null) {
            currentShield = item;
            getDefense();
        } else if (item.type != TYPE_SHIELD && currentWeapon == null) {
            currentWeapon = item;
            getAttack();
            getPlayerAttackImages();
        }
    }

    /** Clears currentWeapon/currentShield if they point at this item, so leaving it (drop, sell,
     *  quest consume) can never leave the player attacking/blocking with an item no longer held. */
    public void unequipIfCurrent(Entity item) {
        if (currentWeapon == item) currentWeapon = null;
        if (currentShield == item) currentShield = null;
    }

    // Rendering methods
    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        Sprite stands = getIdleFrame(DIR_DOWN, 1);
        if (isSwimming || isHidden() || stands == null || stands.isHeadless() || gp.fall.heroDeep() > 0) return;
        GroundShadow.Feet f = GroundShadow.feet(stands);
        int px = Math.max(1, (int) Math.round(gp.scale));
        if (hop.isOn()) {
            hop.drawShadow(g2, Math.round(f.ground() * gp.tileSize / px) * px - px, px);
            return;
        }
        int x = screenX + worldX - gp.getCamWorldX() + gp.tileSize / 2, y = screenY + worldY - gp.getCamWorldY();
        if (climber.isHolding()) {
            GroundShadow.below(g2, x, y + Math.round(f.ground() * gp.tileSize / px) * px - px, 17f, gp.climb.height(this), px, 1f);
            return;
        }
        GroundShadow.oval(g2, x, y + Math.round(f.ground() * gp.tileSize / px) * px - px, climber.isOnSteps() ? 13 : 17, climber.lift() / (float) px, px, 1f);
    }

    @Override
    public void draw(GdxRenderer g2) { gp.fall.drawHero(g2, () -> drawSelf(g2)); }

    private void drawSelf(GdxRenderer g2) {
        // Normally screenX/screenY (the player's fixed on-screen anchor) is exactly where the player
        // draws, the camera IS the player. During a locked-camera cutscene (see ui.BossIntroCutscene)
        // the camera can pan away from the player's real position; this offset shifts the player's
        // draw position the opposite way so it stays visually anchored at its real WORLD position
        // (appears to get left behind / recede into the distance) instead of following the camera
        // around the screen. Zero whenever the camera isn't locked (normal play).
        int camOffsetX = worldX - gp.getCamWorldX();
        int camOffsetY = worldY - gp.getCamWorldY();

        // ── DEATH ANIMATION ──
        if (playerDying) {
            int drawX = screenX + camOffsetX;
            int drawY = screenY + camOffsetY;
            Sprite deathImg = null;
            if (deathFrames != null && deathDirection >= 0 && deathDirection < deathFrames.length
                    && deathFrames[deathDirection] != null && playerDeathFrame < deathFrames[deathDirection].length) {
                deathImg = deathFrames[deathDirection][playerDeathFrame];
            }
            if (deathImg != null) {
                // Fade out during the hold phase (after all frames played)
                int holdTick = playerDeathCounter - (DEATH_TOTAL_FRAMES * deathTicksPerFrame());
                if (holdTick > 0) {
                    float fadeAlpha = Math.max(0.15f, 1f - (holdTick / (float) DEATH_HOLD_DELAY));
                    g2.setAlpha(fadeAlpha);
                }
                g2.drawImage(deathImg, drawX, drawY, gp.tileSize, gp.tileSize);
                g2.setAlpha(1f);
            }
            return;
        }

        if (isHidden()) return;
        Sprite image;
        int tempScreenX = screenX + camOffsetX + swim.wobble();
        int tempScreenY = screenY + camOffsetY - hop.lift() - climber.lift() - swim.lift() - gp.games.heroHop() - gp.passage.fallsFrom() + gp.fall.heroDeep() + gp.eHandler.secrets.sinks(this);
        int frame = Math.max(1, spriteNum);

        int drawW = (int)(gp.tileSize * spriteScale);
        int drawH = (int)(gp.tileSize * spriteScale);

        if (attacking) {
            image = getAttackFrame(direction, frame);
        } else if (hitAnimCounter > 0 && hitFrames != null && hitAnimDirection >= 0 && hitAnimDirection < hitFrames.length
                   && hitFrames[hitAnimDirection] != null && hitAnimFrame < hitFrames[hitAnimDirection].length) {
            image = hitFrames[hitAnimDirection][hitAnimFrame];
        } else if (swim.picture(climbFrames) != null) {
            image = swim.picture(climbFrames);
        } else if (isSwimming && getSwimFrame(direction, frame) != null) {
            image = getSwimFrame(direction, frame);
        } else if (climber.isHolding()) {
            image = climber.picture(climbFrames);
        } else if (!movingThisFrame) {
            image = getIdleFrame(direction, frame);
        } else {
            image = getWalkFrameImage(direction, frame);
        }

        // Fallback to first walk frame if null
        if (image == null) {
            image = getWalkFrameImage(direction, 1);
            drawW = gp.tileSize;
            drawH = gp.tileSize;
        }

        int drawX = tempScreenX + animOffsetX;
        int drawY = tempScreenY + animOffsetY;

        if (dashing) {
            // Subtle directional lean, character leans into the evade
            float t = (dashDuration - dashCounter) / (float)Math.max(1, dashDuration);
            float lean = (float)Math.sin(t * Math.PI) * 0.06f; // subtle
            if (direction == DIR_LEFT || direction == DIR_RIGHT) {
                drawW = (int)(gp.tileSize * (1.0f + lean));
                drawH = (int)(gp.tileSize * (1.0f - lean * 0.4f));
            } else {
                drawW = (int)(gp.tileSize * (1.0f - lean * 0.4f));
                drawH = (int)(gp.tileSize * (1.0f + lean));
            }
            drawX = tempScreenX - (drawW - gp.tileSize) / 2;
            drawY = tempScreenY - (drawH - gp.tileSize) / 2;

        }

        float drawAlpha = 1f;
        if (invincible && !dashing && !hop.isOn() && move != Move.CUT && !(pulling instanceof object.OBJ_SwordStone)) drawAlpha *= (invincibleCounter % 4 < 2) ? 0.5f : 0.85f;
        if (drawAlpha < 1.0f) g2.setAlpha(Math.max(0f, drawAlpha));
        boolean armed = !isSwimming;
        int armsX = drawX, armsY = drawY;
        if (armed) behindHills(g2, gp.tileSize * 3 / 2, () -> drawArms(g2, armsX, armsY, true));
        if (isPushing() && !isSwimming && movingThisFrame && !attacking && !dashing && !climber.isHolding()) drawPushing(g2, drawX, drawY);
        else g2.drawImage(image, drawX, drawY, drawW, drawH);
        if (armed) behindHills(g2, gp.tileSize * 3 / 2, () -> drawArms(g2, armsX, armsY, false));
        g2.setAlpha(1f);
    }

    /** Sword and bow; the bow lies over the sword if both are on the back. */
    private void drawArms(GdxRenderer g2, int x, int y, boolean behindBody) {
        if (!behindBody) combatFx.drawCarried(g2, x, y, false);
        bow.draw(g2, x, y, behindBody);
        if (behindBody) combatFx.drawCarried(g2, x, y, true);
    }

    public Sprite getIdleFrame(int dir, int frame) {
        if (idleFrames != null && dir >= 0 && dir < idleFrames.length && idleFrames[dir] != null) {
            int idx = frame - 1;
            if (idx >= 0 && idx < idleFrames[dir].length) return idleFrames[dir][idx];
            return idleFrames[dir][0]; // fallback first frame
        }
        return null;
    }

    private Sprite getAttackFrame(int dir, int frame) {
        Sprite[][] frames = switch (comboStep) {
            case 1  -> attackFrames2 != null ? attackFrames2 : attackFrames;
            case 2  -> attackFrames3 != null ? attackFrames3 : attackFrames;
            default -> attackFrames;
        };
        if (frames != null && dir >= 0 && dir < frames.length && frames[dir] != null) {
            int idx = frame - 1;
            if (idx >= 0 && idx < frames[dir].length) return frames[dir][idx];
            return frames[dir][0];
        }
        return null;
    }

    // getWalkFrameImage is inherited from Entity (uses walkFrames array with legacy fallback)

    // Utility methods
    public int getAttack() {
        if (currentWeapon != null) {
            attackArea = currentWeapon.attackArea;
            return attack = strenght + currentWeapon.attackValue;
        }
        attackArea = new gfx.geom.Rect(0, 0, 20, 20); // a new one: the old belongs to the weapon that was put away
        return attack = strenght;
    }

    public int getDefense() {
        int shield = currentShield == null ? 0 : currentShield.defenseValue;
        return defense = shield + Math.max(0, dexterity - 1) + (thickSkinUnlocked ? 2 : 0);
    }

    /** Armour takes away a share of a blow, never all of it: 12 halve it, 6 take a third. */
    private static final float HALVES = 12f;
    private float hurtRest = 0.5f;          // what rounding left over goes into the next blow, so every point of armour counts

    /** What is left of a blow after the armour and the skills: the one way to work out what the player loses. */
    public int soften(int power) {
        // Last Stand: +6 defense when below 20% HP
        int armour = defense + (lastStandUnlocked && life <= maxLife * 0.2f ? 6 : 0);
        float through = power * HALVES / (HALVES + Math.max(0, armour)) * damageTakenMultiplier + hurtRest;
        int damage = Math.max(1, (int) through);
        hurtRest = Math.max(0f, through - damage);
        // Mana Shield: spend 2 mana to block up to 4 damage
        if (manaShieldUnlocked && mana >= 2 && damage > 1) {
            mana -= 2;
            damage = Math.max(1, damage - 4);
        }
        return damage;
    }

    /** Enough experience for the next level: everything that comes with it is there at once, without stopping the game. */
    public void checkLevelUp() {
        int before = level, hearts = 0, points = 0;
        int[] grown = new int[3];
        while (exp >= nextLevelExp) {
            exp -= nextLevelExp;  // subtract, XP bar resets each level
            level++;
            nextLevelExp = Math.round((4 + level * 3) * 1.5f); // 15, 20, 24, 29...
            points += level % 5 == 0 ? 2 : 1;
            hearts++;
            grown[(level - 2) % 3]++;
        }
        if (level == before) return;
        skillPoints += points;
        maxLife += hearts;
        strenght += grown[0];
        dexterity += grown[1];
        maxMana += grown[2];
        mana = Math.min(maxMana, mana + grown[2]);
        life = Math.min(maxLife, life + hearts * 5);
        attack = getAttack();
        defense = getDefense();
        String gains = "+" + hearts + " life";
        String[] names = {"strength", "dexterity", "mana"};
        for (int i = 0; i < 3; i++) if (grown[i] > 0) gains += "  +" + grown[i] + " " + names[i];
        showLevelUp(gains);
    }

    /**
     * Build the level-up options of multiplayer. There the pick is authorised server-side, and the
     * server only grants the four stats it tracks.
     */
    private void generateLevelUpChoices() {
        java.util.List<String[]> pool = new java.util.ArrayList<>(java.util.Arrays.asList(
            new String[]{"maxLife",   "+2 Max HP",    "2"},
            new String[]{"strenght",  "+1 Strength",  "1"},
            new String[]{"dexterity", "+1 Dexterity", "1"},
            new String[]{"maxMana",   "+1 Max Mana",  "1"}
        ));

        java.util.Collections.shuffle(pool);

        levelUpOptions = new String[3];
        levelUpValues = new int[3];
        levelUpStatKeys = new String[3];

        for (int i = 0; i < 3; i++) {
            levelUpStatKeys[i] = pool.get(i)[0];
            levelUpOptions[i] = pool.get(i)[1];
            levelUpValues[i] = Integer.parseInt(pool.get(i)[2]);
        }
        levelUpChoice = 0;
    }

    /**
     * Open the level-up stat-pick screen for a level the SERVER already granted (multiplayer).
 * The client does not touch level, XP or skill points here, those arrived via player_stats;
     * this only presents the four server-grantable stats, and the pick becomes a level_choice
     * request (see KeyHandler.handleLevelUpState).
     */
    public void beginServerLevelUpChoice() {
        showLevelUp("Choose a stat");
        generateLevelUpChoices();
        gp.gameState = GamePanel.levelUpState;
    }

    private void showLevelUp(String gains) {
        gp.playSE(SFX.LEVEL_UP);
        spawnLevelUpBoom();
        combatFx.ring(getCenterX(), getCenterY(), COLOR_LEVELUP_MSG);
        gp.screenShake.shakeLight();
        levelUpBannerText = gains;
        levelUpBannerTimer = LEVEL_UP_SHOWS;
    }

    public static final int LEVEL_UP_SHOWS = 150;

    private void spawnLevelUpBoom() {
        // Main radial burst
        for (int i = 0; i < 20; i++) {
            double a = (Math.PI * 2.0 * i) / 20.0;
            int dx = (int)Math.round(Math.cos(a) * 3);
            int dy = (int)Math.round(Math.sin(a) * 3);
            Particle p = gp.particlePool.get();
            p.setWithPosition(this, this, COLOR_COMBO_PALE, 8, 2, 28, dx, dy, Particle.STYLE_SPARK);
            gp.particleList.add(p);
        }

        // Secondary shock ring
        for (int i = 0; i < 12; i++) {
            double a = (Math.PI * 2.0 * i) / 12.0;
            int dx = (int)Math.round(Math.cos(a) * 2);
            int dy = (int)Math.round(Math.sin(a) * 2);
            Particle p = gp.particlePool.get();
            p.setWithPosition(this, this, COLOR_LEVELUP_RING, 6, 2, 20, dx, dy, Particle.STYLE_HIT);
            gp.particleList.add(p);
        }
    }

    private int getDashCooldownMax() {
        int cd = dashCooldownMax - dashCooldownBonus;
        return Math.max(36, cd);
    }

    public int getTeleportCooldownMax() {
        int cd = main.KeyHandler.TELEPORT_COOLDOWN_MAX - teleportCooldownBonus;
        return Math.max(25, cd);
    }

    public int getShockwaveCooldownMax() {
        return SHOCKWAVE_COOLDOWN_MAX;
    }

    public int getVoidSnareCooldownMax() {
        return VOID_SNARE_COOLDOWN_MAX;
    }

    public int getFrostNovaCooldownMax() {
        return FROST_NOVA_COOLDOWN_MAX;
    }

    public int getOverdriveCooldownMax() {
        return OVERDRIVE_COOLDOWN_MAX;
    }

    public int getShockwaveCooldown() {
        return shockwaveCooldown;
    }

    public int getVoidSnareCooldown() {
        return voidSnareCooldown;
    }

    public int getFrostNovaCooldown() {
        return frostNovaCooldown;
    }

    public int getOverdriveCooldown() {
        return overdriveCooldown;
    }

    private float getTotalMeleeMultiplier() {
        float total = meleeDamageMultiplier;
        if (overdriveTimer > 0) {
            total *= 1.35f;
        }
        if (berserkerFuryUnlocked && life <= maxLife * 0.3f) {
            total *= 1.5f;
        }
        return total;
    }

    public void applySkillNodeEffect(String nodeId) {
        applySkillNodeEffect(nodeId, true);
    }

    /**
     * @param announce false when restoring a save, so re-applying each unlocked node's effect
     *                 doesn't replay the "Unlocked skill" message + sound for every node.
     */
    public void applySkillNodeEffect(String nodeId, boolean announce) {
        switch (nodeId) {
            case "VITALITY_CORE" -> {
                maxLife += 4;
                life = maxLife;
            }
            case "BLADE_MASTERY" -> meleeDamageMultiplier += 0.15f;
            case "AETHER_RESERVE" -> {
                maxMana += 2;
                mana = maxMana;
            }
            case "WINDSTEP" -> {
                dashUnlocked = true;
                dashCooldownBonus += 12;
            }
            case "PHASE_TUNING" -> teleportCooldownBonus += 25;
            case "IRON_WILL" -> damageTakenMultiplier *= 0.85f;
            case "SHOCKWAVE" -> shockwaveUnlocked = true;
            case "VOID_SNARE" -> voidSnareUnlocked = true;
            case "FROST_NOVA" -> frostNovaUnlocked = true;
            case "OVERDRIVE" -> overdriveUnlocked = true;
            case "QUICK_RECOVERY" -> {
                dashCooldownBonus += 16;
                defaultSpeed += 1;
                speed = defaultSpeed;
            }
            case "ARCANE_MASTERY" -> {
                maxMana += 3;
                mana = maxMana;
            }
            case "SOUL_REAPER" -> soulReaperUnlocked = true;
            case "BERSERKER_FURY" -> berserkerFuryUnlocked = true;
            case "SHADOW_STEP" -> shadowStepUnlocked = true;
            case "MOMENTUM" -> {
                defaultSpeed += 1;
                speed = defaultSpeed;
                dashCooldownBonus += 6;
            }
            case "MANA_SIPHON" -> manaSiphonUnlocked = true;
            case "MANA_SHIELD" -> manaShieldUnlocked = true;
            case "THICK_SKIN" -> {
                thickSkinUnlocked = true;
                defense = getDefense();
            }
            case "STRONG_ARM" -> strongArmUnlocked = true;
            case "CALL_BACK" -> callBackUnlocked = true;
            case "QUICK_HANDS" -> quickHandsUnlocked = true;
            case "THORNS" -> thornsUnlocked = true;
            case "SECOND_WIND" -> {
                secondWindUnlocked = true;
                secondWindAvailable = true;
            }
            case "VAMPIRIC_STRIKE" -> vampiricStrikeUnlocked = true;
            case "LAST_STAND" -> lastStandUnlocked = true;
            case "UNDYING_WILL" -> undyingWillUnlocked = true;
            default -> {
                return;
            }
        }

        if (announce) {
            gp.ui.addMessage("Unlocked skill: " + nodeId.replace('_', ' '), new Color(120, 210, 255));
            gp.playSE(SFX.MENU_SELECT);
        }
    }

    // Stored stat keys for level-up application
    public String[] levelUpStatKeys;

    /** Apply the selected level-up stat boost. Called from KeyHandler / MouseHandler. */
    public void applyLevelUpChoice() {
        if (levelUpStatKeys == null) return;
        String key = levelUpStatKeys[levelUpChoice];
        int val = levelUpValues[levelUpChoice];

        // In multiplayer the level was granted by the server and the pick is authorised there too:
        // send it and let the server's player_stats be the only thing that changes our stats. We
        // deliberately do NOT apply the +1 locally, a client mutating its own stats is exactly
        // what this closes. Both input paths (keyboard and mouse) funnel through here, so this one
        // guard covers them. The feedback (particles/shake) below still plays.
        boolean serverOwns = gp.multiplayerMode
                && gp.mpClient != null && gp.mpClient.isConnected();
        if (serverOwns) {
            gp.mpClient.sendLevelChoice(key);
        } else {
            switch (key) {
                case "maxLife" -> { maxLife += val; life = maxLife; }
                case "strenght" -> { strenght += val; attack = getAttack(); }
                case "dexterity" -> { dexterity += val; defense = getDefense(); }
                case "maxMana" -> { maxMana += val; mana = maxMana; }
            }
        }
        // Particle burst on stat gain
        for (int i = 0; i < 8; i++) {
            Particle p = gp.particlePool.get();
            int dx = (int)(Math.cos(i * Math.PI / 4) * 2);
            int dy = (int)(Math.sin(i * Math.PI / 4) * 2);
            p.setWithPosition(this, this, new Color(255, 220, 80), 6, 2, 20, dx, dy, Particle.STYLE_SPARK);
            gp.particleList.add(p);
        }
        gp.screenShake.shakeLight();
        gp.gameState = GamePanel.playState;
    }

    // Particle methods
    @Override
    public Color getParticleColor() {
        if (dashParticle) {
            return new Color(170, 145, 110); // earthy dust
        }
        return new Color(210, 32, 45);
    }

    @Override
    public int getParticleSize() {
        if (dashParticle) {
            return 5;
        }
        return 10;
    }

    @Override
    public int getParticleSpeed() {
        if (dashParticle) {
            return 1;
        }
        return 2;
    }

    @Override
    public int getParticleMaxLife() {
        if (dashParticle) {
            return 10;
        }
        return 24;
    }

    @Override
    public int getParticleStyle() {
        if (dashParticle) {
            return Particle.STYLE_DUST;
        }
        return Particle.STYLE_BLOOD;
    }

}