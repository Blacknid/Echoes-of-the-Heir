package entity;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import java.io.IOException;

import main.GamePanel;
import util.ResourceCache;

public class Entity {

    protected GamePanel gp;

    private ai.Walker walker;
    /** Its own legs, for everybody who walks by itself. */
    public ai.Walker walker() { return walker != null ? walker : (walker = new ai.Walker(gp, this)); }

    // Ticks somebody on an errand has been as near to the goal as they can get without being there.
    private int unreachableCounter = 0;
    private static final int UNREACHABLE_GIVE_UP_LIMIT = 90; // ~1.5s at 60 ticks/sec

    public static final int DIR_DOWN  = 0;
    public static final int DIR_LEFT  = 1;
    public static final int DIR_RIGHT = 2;
    public static final int DIR_UP    = 3;
    public static final int DIR_ANY   = -1; // for event checks (any facing)

    // Hysteresis margin for axis-lock direction picking (faceTowardPlayer, directChase): the
    // current axis must be beaten by more than this factor before switching, so standing near a
    // ~45 degree angle doesn't flicker the facing direction back and forth every frame.
    protected static final double DIRECTION_HYSTERESIS = 1.3;
    // Below this many pixels of separation on an axis, ignore it when deciding facing direction
    // avoids flickering left/right (or up/down) from sub-tile jitter at point-blank range.
    private static final int DIRECTION_DEADZONE = 6;



    public int worldX, worldY;
    public boolean alive = true;
    public boolean dying = false;
    boolean hpBarOn = false;
    /** What a blow on it sounds like, see {@link audio.SFX#material}. */
    public int hitSound = -1;

    // ── Remote-driven movement (multiplayer mob puppets) ──────────────────────────────────────
    /**
     * Set on a monster whose position is owned by someone else (the BLE host, or the TCP server)
     * rather than by local AI. While true, {@link #update()} must not run this entity's AI, and
     * {@link #stepRemoteInterp()} eases worldX/worldY toward the last received snapshot instead.
     * See main.BleMultiplayerSession's "Mob authority" class doc for why mobs are owned by one
     * peer: without it each client ran its own AI and the same mob stood somewhere different on
     * every screen.
     */
    public boolean remoteControlled = false;
    /** Interpolation endpoints for the remote snapshot, in world pixels. */
    public float riStartX, riStartY, riEndX, riEndY;
    public long riStartNs, riDurationNs;
    public boolean riReady = false;

    /**
     * Advances the remote-position ease. Snapshots arrive far slower than the frame rate (they're
     * throttled to the network's cadence), so applying one straight to worldX/worldY reads as
     * teleporting; this is a plain lerp between the last two, matching how BLE remote players are
     * smoothed (see BleMultiplayerSession's applyUpdate, which notes the same tradeoff). Clamped
     * at t=1 rather than extrapolating, so a dropped update leaves a mob standing still instead of
     * drifting through a wall.
     */
    public void stepRemoteInterp() {
        if (!riReady || riDurationNs <= 0) return;
        float t = (System.nanoTime() - riStartNs) / (float) riDurationNs;
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        worldX = Math.round(riStartX + (riEndX - riStartX) * t);
        worldY = Math.round(riStartY + (riEndY - riStartY) * t);
    }



    public Sprite up1, up2, up3, up4, up5, up6, up7,
        down1, down2, down3, down4, down5, down6, down7,
        left1, left2, left3, left4, left5, left6, left7, left8,
        right1, right2, right3, right4, right5, right6, right7, right8;
    public Sprite[][] walkFrames;   // walk animation per direction
    public Sprite[][] idleFrames;   // idle animation per direction
    public Sprite[][] attackFrames;  // attack animation per direction (combo step 0)
    public Sprite[][] attackFrames2; // combo step 1, 1-tile sprites
    public Sprite[][] attackFrames3; // combo step 2, 1-tile sprites

    public java.util.HashMap<String, Sprite[][]> activityAnimations;   // key → [dir][frame]
    public java.util.HashMap<String, Integer> activityAnimSpeeds;             // key → ticks between frames
    public String  currentActivity = null;       // active animation key (null = use default walk/idle)
    public int     activitySpriteNum = 1;        // current frame (1-based, bouncing)
    public int     activitySpriteCounter = 0;    // tick counter for frame advance
    private int    activityFrameDirection = 1;   // +1 or -1 (bounce direction)

    // Data-driven "npcs.json" activity key to switch to for as long as this NPC is being talked to
    // (e.g. the blacksmith stops forging and just idles while you're mid-conversation). Null = no
    // override, currentActivity is left entirely to the normal state machine.
    public String dialogueActivity = null;
    private String preDialogueActivity = null;
    private boolean dialogueActivityActive = false;

    // Forced idleDirection to switch to for as long as this NPC is being talked to (e.g. explorer
    // faces direction 2 normally but direction 1 while in conversation). -1 = no override, idle
    // facing is left entirely to the normal idleDirection value.
    public int dialogueIdleDirection = -1;
    private int preDialogueIdleDirection = -1;
    private boolean dialogueIdleDirectionActive = false;

    public int direction = DIR_DOWN;

    public int idleDirection = -1;          // -1 = use current direction; >= 0 = forced idle dir
    public int idleSpriteNum = 1;
    public int idleSpriteCounter = 0;
    private int idleFrameDirection = 1;
    public int idleAnimationInterval = 24;  // ticks between idle frame advances (~0.4 s at 60 UPS)
    protected boolean entityIdle = true;

    public int spriteCounter = 0;
    public int spriteNum = 1;
    public int walkFrameCount = 3;
    public int animationFrameInterval = 8;
    private int walkFrameDirection = 1;

    // ── libGDX-backed animation (walk / idle / activity) ──
    // These wrap the existing walkFrames/idleFrames/activityAnimations arrays in
    // gfx.SpriteAnimation (LOOP_PINGPONG = the old 1..N..1 bounce). Frames are advanced by a float
    // stateTime (fixed 60-UPS step) and the resulting index is written back into spriteNum /
    // idleSpriteNum / activitySpriteNum so the existing draw code (which reads those) is unchanged.
    private gfx.SpriteAnimation[] walkAnim;
    private gfx.SpriteAnimation[] idleAnim;
    private final java.util.HashMap<String, gfx.SpriteAnimation[]> activityAnim = new java.util.HashMap<>();
    private float walkStateTime = 0f, idleStateTime = 0f, activityStateTime = 0f;
    private static final float DT = 1f / 60f; // fixed sim step (swap to Gdx.graphics.getDeltaTime() for real delta)
    public int actionLockCounter = 0;
    public int invincibleCounter = 0;
    public int invincibleDuration = 10; // frames of i-frames after hit (short for combo-friendly combat)

    /**
     * Id of the player whose hit started the current i-frame window (local player = -1 in
     * single-player, otherwise the multiplayer player id). I-frames exist to stop ONE attacker's
     * single swing from registering on several consecutive frames — they were never meant to make
     * a monster immune to everybody. In co-op the shared window did exactly that: whoever swung
     * second inside the 10-frame gap had their hit silently dropped, so two players attacking the
     * same mob together each lost roughly half their damage for no visible reason. Tracking the
     * owner lets a different attacker through immediately while still blocking the same one, see
     * {@link #isInvincibleTo(int)}.
     */
    public int invincibleOwnerPid = -1;

    /**
     * Whether this entity is currently immune to a hit from {@code attackerPid}. Immune only to
     * the attacker that opened the window; anyone else may land a hit on the same frame, which is
     * what lets two players attack a mob simultaneously.
     */
    public boolean isInvincibleTo(int attackerPid) {
        return invincible && invincibleOwnerPid == attackerPid;
    }
    public int shotAvailableCounter = 0;
    protected int dyingCounter = 0;
    protected int dyingBlinkTicks = 14, dyingFadeTicks = 12; // bosses take longer
    int hpBarCounter = 0;
    public int crowdControlTimer = 0;

    public boolean slowed = false;              // movement speed halved (e.g. Canvas Moth dust)
    public int     slowedTimer = 0;             // frames remaining
    public boolean rooted = false;              // cannot move (e.g. Hollow Stump grab)
    public int     rootedTimer = 0;             // frames remaining
    public boolean phasing = false;             // toggles invulnerability on a cycle (Portrait Ghost, Drowned Sketch)
    public int     phasingCycleCounter  = 0;    // current position within the cycle
    public int     phasingCycleDuration = 180;  // frames per full cycle (half vulnerable, half invulnerable)

    public boolean deathRewardsQueued = false;
    public int deathRewardExp = 0;
    public int deathRewardQuestKills = 0;
    public int deathRewardCoins = 0;
    /** How often it has a real gold nugget on it, 0..1. Bosses always do. */
    public float nuggetChance = 0f;



    public int hitFlashCounter = 0;
    private static final int HIT_FLASH_DURATION = 6;
    public int attackWindupFlash = 0;
    private static final Color HP_BAR_BG = new Color(43, 24, 20), HP_BAR_LOST = new Color(246, 222, 160);
    private static final Color HP_BAR_FG = new Color(200, 44, 48), HP_BAR_SHINE = new Color(240, 104, 84);
    private static final Color SPARK_COLOR_1 = new Color(255, 235, 120);
    private static final Color SPARK_COLOR_2 = new Color(255, 200, 80);
    private static final Color COIN_MSG_COLOR = new Color(255, 210, 90);
    // (Hit-flash/telegraph now tint on the GPU via the batch, no intermediate buffer needed.)



    public int footstepParticleCounter = 0;


    
    public String dialogues[][];
    public int dialogueIndex = 0;
    public int dialogueSet = 0;
    public java.util.HashMap<String, Integer> dialogueNameMap = null; // named dialogue key → set index


    
    public String[][] ensureDialogues() {
        if (dialogues == null) {
            dialogues = new String[32][20]; // the last set is for small talk
        }
        return dialogues;
    }


    
    public Sprite image, image1, image2, image3, compas_image;



    public Rect solidArea = new Rect(0, 0, 48, 48);
    public Rect attackArea = new Rect(0, 0, 0, 0);
    public int solidAreaDefaultX, solidAreaDefaultY;

    // Optional polygon hurtbox for hit-detection only (tile/movement collision still uses solidArea).
    // Set via setOctagonHurt() in subclass constructors. Stored in local entity space (origin = worldX/worldY).
    public gfx.geom.IntPolygon hurtPolygon = null;

    /** The part of the picture that can be hit, with its corners cut off. */
    public void setHurtBox(int x, int y, int w, int h) {
        int cut = Math.min(w, h) / 4;
        hurtPolygon = new gfx.geom.IntPolygon(
            new int[]{x + cut, x + w - cut, x + w, x + w, x + w - cut, x + cut, x, x},
            new int[]{y, y, y + cut, y + h - cut, y + h, y + h, y + h - cut, y + cut}, 8);
    }

    /** The same for a thing that is as square as its picture. */
    public void setHurtRect(int x, int y, int w, int h) {
        hurtPolygon = new gfx.geom.IntPolygon(new int[]{x, x + w, x + w, x}, new int[]{y, y, y + h, y + h}, 4);
    }

    /** Replace hurtPolygon with a regular octagon. cx/cy are the center offset from worldX/worldY; r is the radius. */
    public void setOctagonHurt(int cx, int cy, int r) {
        setOctagonHurt(cx, cy, r, r);
    }

    /** Same as {@link #setOctagonHurt(int, int, int)}, but lets the octagon be taller/wider than it is wide/tall. */
    public void setOctagonHurt(int cx, int cy, int rx, int ry) {
        int[] xs = new int[8];
        int[] ys = new int[8];
        int cutX = (int) Math.round(rx * 0.2);
        int cutY = (int) Math.round(ry * 0.2);
        xs[0] = cx - rx + cutX; ys[0] = cy - ry;
        xs[1] = cx + rx - cutX; ys[1] = cy - ry;
        xs[2] = cx + rx;        ys[2] = cy - ry + cutY;
        xs[3] = cx + rx;        ys[3] = cy + ry - cutY;
        xs[4] = cx + rx - cutX; ys[4] = cy + ry;
        xs[5] = cx - rx + cutX; ys[5] = cy + ry;
        xs[6] = cx - rx;        ys[6] = cy + ry - cutY;
        xs[7] = cx - rx;        ys[7] = cy - ry + cutY;
        hurtPolygon = new gfx.geom.IntPolygon(xs, ys, 8);
    }
    public boolean collisionOn = false;
    public boolean invincible = false;
    public boolean attacking = false;
    public boolean collision = false;
    public boolean sleep = false;
    public boolean drawing = true;
    public boolean onPath = false;
    public boolean knockBack = false;          // true while being pushed by an attack
    public int knockBackPower = 0;             // magnitude of the push (for debug display)
    // Knockback: callers set knockBackVectorX/Y as the INITIAL burst velocity (pixels/frame), a
    // quick pop in the hit direction. Entity.update() then decays it every frame (knockBackDecay),
    // so the motion is fast-then-slow instead of a constant slide, and stops itself once the
    // velocity trails off (or on collision) rather than needing a separate travel-distance budget.
    public int knockBackVectorX = 0;
    public int knockBackVectorY = 0;
    public double knockBackRemaining = 0;      // distance left to travel (legacy; unused by the decay model, kept for any external readers)
    private float knockBackVelX = 0f, knockBackVelY = 0f;   // current (decaying) sub-pixel velocity
    private float knockBackAccumX = 0f, knockBackAccumY = 0f; // sub-pixel remainder carried between frames
    private static final float KNOCKBACK_DECAY = 0.80f;     // velocity multiplier applied every frame
    private static final float KNOCKBACK_STOP_SPEED = 0.4f; // stop once speed drops below this (px/frame)
    // Callers' power values were tuned for the old constant-speed slide; multiply the initial pop so
    // the new decay-based burst covers a comparable total distance before it tails off.
    private static final float KNOCKBACK_BURST_MULTIPLIER = 3.2f;
    public boolean fleeing = false;            // AI state: running away from player
    public int fleeCounter = 0;
    public int fleeDuration = 60;
    public boolean frontalArmor = false;       // blocks 50% of frontal hits (Painted Guard, Painted Crab)
    public int     rootOnContactDuration = 0; // roots the player on contact for N frames (Hollow Stump)
    public int alertTick = 0;                 // counts down from ALERT_DURATION when monster first spots player
    public boolean everAggroed = false;       // true once monster has spotted player; resets only when it loses the player
    public Entity loot;
    public boolean opened = false;



    public int type;
    public static final int TYPE_PLAYER = 0;
    public static final int TYPE_NPC = 1;
    public static final int TYPE_MONSTER = 2;
    public static final int TYPE_SWORD = 3;
    public static final int TYPE_BOOK = 4;
    public static final int TYPE_SHIELD = 5;
    public static final int TYPE_CONSUMABLE = 6;
    public static final int TYPE_PICKUP_ONLY = 7;
    public static final int TYPE_OBSTACLE = 8;
    public static final int TYPE_BUFFS = 9;
    public static final int TYPE_ENDING = 10;
    public static final int TYPE_UTILITY = 11;



    public String name;
    public int defaultSpeed = 1;
    public int speed;
    // Multiplies the walk-cycle frame rate independently of movement speed, normally 1 (animation
    // cadence tracks movement speed like every other entity); raise it for a slow-moving entity
    // whose walk animation should still read at a normal pace (e.g. Inkblot).
    public float animSpeedMultiplier = 1f;
    public int maxLife; //maximul teoretic de viata
    public int life; //viata curenta
    public int maxMana; //maximul teoretic de mana
    public int mana; //mana curenta
    public int level;
    public int strenght;
    public int dexterity;
    public int attack; //cat atac se da asupra entitatilor
    public int defense;
    public int exp;
    public int nextLevelExp;
    public int coin;
    public Entity currentWeapon;
    public Entity currentShield;
    public Projectile projectile;
    public boolean lightSource = false;
    public int lightRadius = 0;
    public int lightRise = 0;       // so many pixels above the middle of its tile the light is, for tall ones
    // Shadow casting (Stage 2 lighting): objects (trees, crates, statues) opt in so their sprite
    // silhouette casts a dynamic shadow away from nearby lights. Characters cast by default (see
    // castsShadow()); this flag lets solid decorative objects join in without being characters.
    public boolean castsShadow = false;
    public gfx.Color lightColor = null; // custom light tint (null = default orange)
    public boolean eventLayerLight = false; // transient static light loaded from the TMX Events layer
    /** Only there to be looked at: nobody can take it. Property "pickup" = false of an item on the map. */
    public boolean onlyDecoration = false;
    public boolean removeOnPickup = true;   // for touch-pickups in the Objects layer; remove from world after a successful pickup

    // TILED / EDITOR METADATA
    public String objectId = null;      // persistent ID set from Tiled 'id' property
    public boolean invisible = false;   // set from Tiled 'invisible' property (no draw)
    public int aggroRange = 160;        // aggro distance in pixels (default ~2.5 tiles)
    /** What one does with it, for the tag over it: "Read". Null: no tag. */
    public String verb;
    /** Thrown by a bouncy mushroom, and not down yet. */
    public Flight flight;
    public int interactRange = 0;       // if > 0, player can interact when within this radius (facing the NPC)
    /** Put down by the player: the map it lies on, otherwise null. */
    public String leftOn;
    /** Ticks since then, see {@link GroundItem}. */
    int lying = GroundItem.SETTLED;
    /** Where the hand was that threw it, seen from its place; and for how long somebody has been pulling at it. */
    int fromX, fromY, pull;
    /** The light of something rare on the ground, or null. */
    public gfx.Color glow;
    boolean justLeft;                   // not to be picked up again before the player has gone away once
    public int depthSortYOffset = 0;    // added to entityY in depth sort, positive pushes entity to draw in front of lower tiles
    public int tmxId = 0;               // this entity's object id in the map file; 0 = it did not come from there
    public int wanderRadius = 0;        // max wander pixel offset from spawn (0 = free)
    public Rect confinementZone = null; // if set, monster cannot leave this rectangle (world pixels)
    public boolean staticNPC = false;   // NPC never wanders or follows paths, stays in place
    public boolean guardMode  = false;  // Static from spawn; faces the player every tick. Set onPath=true to unlock movement.
    public String portraitPath = null;  // optional portrait image path (e.g. "/res/NPC/alucard_portrait.png")
    public int walkToCol = -1;          // after interaction: walk to this tile column, then re-enter guardMode (-1 = unused)
    public int walkToRow = -1;          // after interaction: walk to this tile row
    public int walkToDialogueSet = -1;  // dialogue set to use after arriving at walkTo destination (-1 = keep existing logic)

    // ── NPC STEP CHAIN: sequence of (dialogueSet, walkToCol, walkToRow) steps ──
    // Each step is int[3]: {dialogueSet, col, row}.  col/row < 0 means "stay here" (final step).
    public final java.util.ArrayList<int[]> npcSteps = new java.util.ArrayList<>();
    public int npcStepIndex = 0;

    public String onSpeakQuestId = null;   // quest id to progress when player talks to this NPC
    public int    onSpeakQuestAmount = 1;  // how much to add to that quest on each speak

    public String requiredItem = null;          // item name the player must have to trigger alternate dialogue
    public int    requiredItemDialogueSet = -1; // which dialogue set to use when the player has the item
    public boolean requiredItemConsumed = false; // if true, the item is removed from inventory on delivery
    public String requiredItemQuestId = null;   // quest id progressed when required item is delivered
    public int    requiredItemQuestAmount = 1;  // how much to add on delivery
    public int    requiredItemPostQuestSet = -1; // dialogue set used after the delivery phase is complete
    public int    requiredItemRewardCoins = 0;  // coin reward granted on delivery
    public String requiredItemRewardItemId = null; // ItemFactory id granted on delivery
    public String requiredItemRewardFragmentId = null; // MemoryJournal id granted on delivery

    public String  giveItemId          = null;  // ItemFactory id to give on first interaction
    public int     giveItemDialogueSet  = 0;    // dialogue set played while giving
    public boolean giveItemGiven        = false; // true after item was given once
    public String  giveItemQuestId      = null; // quest added when the first gift is given
    public String  giveItemQuestName    = null;
    public String  giveItemQuestDesc    = null;
    public int     giveItemQuestTarget  = 1;

    public String  giveItem2Id         = null;  // ItemFactory id to give after NPC finishes helping (post-walk)
    public int     giveItem2DialogueSet = -1;   // dialogue set played while giving item 2 (-1 = use walkToDialogueSet)
    public boolean giveItem2Given       = false; // true after item 2 was given

    // ── SHOP SYSTEM ── (null shopItems = this NPC is not a vendor)
    public java.util.List<ui.ShopListing> shopItems = null; // stock for sale, set by NPCFactory from npcs.json "shop.items"
    public float   shopSellMultiplier   = 0.5f;  // fraction of listed price paid when the PLAYER sells TO this vendor
    public String  shopId               = null;  // key used to persist remaining stock across saves (defaults to objectId)

    // ── MEMORY FRAGMENT SYSTEM ──
    public String   
    memoryFragmentId   = null;   // unique ID (e.g. "kings_face")
    public String   memoryFragmentName = null;   // display name ("His Last Expression")
    public String[] memoryFragmentText = null;   // 1–5 lines of flashback text
    public boolean  memoryFragmentClaimed = false;
    // Trigger conditions, checked to decide if the fragment can be claimed
    public int    fragmentRequiredCount = -1;     // minimum fragment count (-1 = no requirement)
    public String fragmentRequiredItem  = null;   // player must hold this item
    public int    fragmentRequiredBoss  = -1;     // boss # that must be defeated (1–4, -1 = none)
    public String fragmentRequiredQuest = null;   // quest ID that must be complete

    public String[] dialogueChoices    = null;   // option texts (null = linear dialogue)
    public int      selectedChoice     = 0;      // cursor index during choice selection
    public int[]    choiceNextSet      = null;   // dialogue set to jump to per choice index
    public String   choiceResultKey    = null;   // key to store chosen option in GameState



    public WeaponTraits traits = WeaponTraits.PLAIN; // for weapons
    public String monsterId;                         // its id in monsters.json
    public boolean questOnly;                        // only there while a quest is after it (monsters.json: questOnly)
    public String drop;                              // what it may leave behind, and how often (monsters.json: drop, dropChance)
    public float dropChance;
    public String slainBy;                           // the move that hit it last, see Player.way
    int burnTicks = 0, burnDamage = 0;               // on fire, see Player.ignite
    public int attackValue; //pentru arme: cat adauga la atac cand e echipata
    public int defenseValue; //pentru scuturi: cat adauga la aparare cand e echipat
    public String itemId = null; // stable ItemFactory identifier for save/load and Tiled references
    public String description = "";
    public int useCost; //DOAR pentru consumabile: cat mana consuma cand e folosita
    public boolean stackable = false; //daca un item poate fi adunat intr-un stack de n iteme
    public int amount = 1; //stack-ul incepe initial de la 1, fie ca e stackable sau nu
    public float working_power; //cat ia din durabilitatea obiectului (toporul ia mai mult din durabilitatea lemnului decat o sabie)
    public String tool_type; //pentru ce e folosita unealta (topor pentru lemn)
    public float spriteScale = 1.0f;           // 1.0 = normal size, 2.0 = double (boss phase scaling)

    public Entity(GamePanel gp) {
        this.gp = gp;
    }



    public int getLeftX() { return worldX + solidArea.x; }
    public int getRightX() { return worldX + solidArea.x + solidArea.width; }
    public int getTopY() { return worldY + solidArea.y; }
    public int getBottomY() { return worldY + solidArea.y + solidArea.height; }
    public int getCol() { return (worldX + solidArea.x) / gp.tileSize; }
    public int getRow() { return (worldY + solidArea.y) / gp.tileSize; }
    public int getCenterX() { return worldX + solidArea.x + solidArea.width / 2; }    
    public int getCenterY() { return worldY + solidArea.y + solidArea.height / 2; }    
    public int getTileCol() { return getCenterX() / gp.tileSize; }    
    public int getTileRow() { return getCenterY() / gp.tileSize; } 

    public int getMaxLife() { return maxLife; }
    public int getLife() { return life; }
    public void setLife(int life) { this.life = life; }
    public int getAttack() { return attack; }
    public int getDefense() { return defense; }
    public boolean isInvincible() { return invincible; }
    public boolean isDying() { return dying; }

    public Sprite getWalkFrame(int direction, int frameIndex) { return getWalkFrameImage(direction, frameIndex); }
    public int getSpriteNum() { return spriteNum; }
    public int getDirection() { return direction; }

    public boolean isOnPath() { return onPath; }
    public void setOnPath(boolean onPath) { this.onPath = onPath; }
    public int getSpeed() { return speed; }
    public void setSpeed(int speed) { this.speed = speed; }
    
    public void resetCounter() {
        spriteCounter = 0;
        spriteNum = 1;
        actionLockCounter = 0;
        invincibleCounter = 0;
        shotAvailableCounter = 0;
        dyingCounter = 0;
        hpBarCounter = 0;
    }
    public void setAction() {}
    public void speak() {}
    /** Re-evaluate which data-driven activity/dialogueSet state is active. Called every update()
     *  regardless of staticNPC (unlike setAction(), which static NPCs skip entirely). No-op by
     *  default; overridden by NPC_Generic. */
    public void tickActivityState() {}

    /**
     * Checks if the player has the required item; if so, starts the alternate dialogue.
 * Call at the top of speak(), returns true if the item dialogue was triggered.
     */
    protected boolean checkRequiredItemDialogue() {
        if (requiredItem != null && requiredItemDialogueSet >= 0) {
            int itemIndex = gp.player.searchItemInInventory(requiredItem);
            if (itemIndex == 999) return false;

            if (requiredItemConsumed && itemIndex < gp.player.inventory.size()) {
                Entity item = gp.player.inventory.get(itemIndex);
                if (item.amount > 1) item.amount--;
                else gp.player.inventory.remove(itemIndex);
            }

            if (requiredItemQuestId != null && gp.questManager != null) {
                gp.questManager.progress(requiredItemQuestId, Math.max(1, requiredItemQuestAmount));
            }

            if (requiredItemRewardCoins > 0) {
                gp.player.coin += requiredItemRewardCoins;
                gp.ui.news.coins(requiredItemRewardCoins);
            }

            if (requiredItemRewardItemId != null) {
                Entity rewardItem = data.ItemFactory.create(gp, requiredItemRewardItemId);
                if (rewardItem != null) {
                    if (gp.player.canObtainItem(rewardItem)) {
                        gp.ui.news.got(rewardItem, 1);
                    } else {
                        gp.ui.news.no("Your bag is full: no room for the " + rewardItem.name + ".");
                    }
                }
            }

            if (requiredItemRewardFragmentId != null && gp.memoryJournal != null) {
                data.MemoryJournal.MemoryFragment fragment = gp.memoryJournal.collect(requiredItemRewardFragmentId);
                if (fragment == null && !gp.memoryJournal.has(requiredItemRewardFragmentId)) {
                    gp.memoryJournal.addById(requiredItemRewardFragmentId);
                    gp.ui.news.memory(requiredItemRewardFragmentId);
                } else if (fragment != null) {
                    gp.ui.news.memory(fragment.name);
                }
            }

            int deliveryDialogueSet = requiredItemDialogueSet;
            if (requiredItemPostQuestSet >= 0) walkToDialogueSet = requiredItemPostQuestSet;
            requiredItemDialogueSet = -1;
            requiredItem = null;
            startDialogue(this, deliveryDialogueSet);
            return true;
        }
        return false;
    }
    public void syncQuestDrivenNpcState() {
        if (gp == null || gp.questManager == null) return;

        if (giveItemQuestId != null && gp.questManager.hasQuest(giveItemQuestId)) {
            giveItemGiven = true;
        }

        String completionQuestId = (requiredItemQuestId != null && !requiredItemQuestId.isBlank())
                ? requiredItemQuestId : giveItemQuestId;
        if (completionQuestId != null && gp.questManager.isComplete(completionQuestId)) {
            giveItemGiven = true;
            if (requiredItemPostQuestSet >= 0) walkToDialogueSet = requiredItemPostQuestSet;
            requiredItemDialogueSet = -1;
        }
    }
    public void setLoot(Entity loot) {}
    public void facePlayer() {
        direction = switch (gp.player.direction) {
            case DIR_UP -> DIR_DOWN;
            case DIR_DOWN -> DIR_UP;
            case DIR_LEFT -> DIR_RIGHT;
            case DIR_RIGHT -> DIR_LEFT;
            default -> direction;
        };
    }
    /**
     * Turns this entity to face toward the player's actual position, ignoring the player's facing
 * direction. Picks a single cardinal axis (never diagonal) and applies hysteresis, both for
     * switching axis (e.g. horizontal to vertical) and for flipping sign on the current axis (e.g.
 * left to right), so standing right next to the player, where dx/dy are tiny and noisy as they
     * shuffle around, doesn't flicker the facing direction every frame.
     */
    public void faceTowardPlayer() {
        // Centers, not worldX/worldY corners, entities whose hitbox is offset from their sprite's
        // top-left (e.g. a boss anchored upper-center for a floating sprite) would otherwise compare
        // against a point far from where their actual hitbox sits, making "level with the player"
        // visually mean something different than dy == 0.
        int dx = gp.player.getCenterX() - getCenterX();
        int dy = gp.player.getCenterY() - getCenterY();

        // Deadzone: too close on both axes to meaningfully tell a direction apart, keep facing
        // whatever direction was already chosen instead of reacting to sub-pixel noise.
        if (Math.abs(dx) < DIRECTION_DEADZONE && Math.abs(dy) < DIRECTION_DEADZONE) return;

        boolean currentlyHorizontal = direction == DIR_LEFT || direction == DIR_RIGHT;
        boolean horizontalDominant = currentlyHorizontal
                ? Math.abs(dx) >= Math.abs(dy) * DIRECTION_HYSTERESIS
                : Math.abs(dx) * DIRECTION_HYSTERESIS > Math.abs(dy);

        if (horizontalDominant) {
            if (direction == DIR_RIGHT && dx < -DIRECTION_DEADZONE) direction = DIR_LEFT;
            else if (direction == DIR_LEFT && dx > DIRECTION_DEADZONE) direction = DIR_RIGHT;
            else if (direction != DIR_LEFT && direction != DIR_RIGHT) direction = dx >= 0 ? DIR_RIGHT : DIR_LEFT;
        } else {
            if (direction == DIR_DOWN && dy < -DIRECTION_DEADZONE) direction = DIR_UP;
            else if (direction == DIR_UP && dy > DIRECTION_DEADZONE) direction = DIR_DOWN;
            else if (direction != DIR_UP && direction != DIR_DOWN) direction = dy >= 0 ? DIR_DOWN : DIR_UP;
        }
    }
    /**
     * Called on walkTo arrival. Loads the next step's walkTo coords so the
     * next speak() will know where to send the NPC (and which dialogue to play).
     */
    protected void advanceNpcStep() {
        if (npcSteps.isEmpty()) return;
        // npcStepIndex points at the next step to load after the walk that just finished
        if (npcStepIndex < npcSteps.size()) {
            int[] step = npcSteps.get(npcStepIndex);
            walkToDialogueSet = step[0];
            walkToCol = step[1];
            walkToRow = step[2];
            npcStepIndex++; // advance now so next arrival loads the one after this
        }
    }
    public void interact() { if (GroundItem.isGear(this) && !onlyDecoration) gp.player.pullOut(this); }
    public void damageReaction() {}

    /** True if this is about to hurt the player, within so many ticks, where they stand now. */
    public boolean strikesSoon(int ticks) { return false; }
    /** The player got away from that at the last moment: this one strike cannot hurt any more. */
    public void wasDodged() {}
    /** Too big to be pushed. Being pushed also stops what it is doing, so quick swings would never let it act. */
    protected boolean holdsGround;
    /** For the ones with a health bar of their own at the top of the screen. */
    public boolean shouldShowHpBar() { return false; }
    public void drawBossHPBar(GdxRenderer g2) {}

    /** Whether running into it hurts. */
    public boolean hurtsByTouch() { return true; }
    /** Size and place of the current picture, for one that has bigger pictures for some things it does. */
    protected float poseScale() { return spriteScale; }
    protected int poseX() { return 0; }
    protected int poseY() { return 0; }
    /** True if there are pictures of it dying, so that it need not blink. */
    protected boolean playsDeath() { return false; }

    /**
     * Called right before a melee hit would apply damage to this entity. Return true to dodge the
 * hit entirely (no damage, no knockback, no hit reaction), the caller is responsible for
     * whatever visual/sound the dodge itself needs. Default: never dodges.
     */
    public boolean tryDodgeIncomingHit() { return false; }
    /** How much of a blow it stops: 0 = nothing, 1 = half of it, 2 = all. @param breaks a heavy blow, that no guard withstands */
    public int shields(boolean front, boolean breaks) { return frontalArmor && front ? 1 : 0; }
    /** It has stopped a blow completely. */
    public void hasBlocked() { }
    /** How much of one that fades out is still there. */
    protected float fadedTo() { return 0.25f; }
    public boolean use(Entity entity) { return false; }
    public void startDialogue(Entity entity, int setNum) {
        // Server-hosted NPC mid-interaction: its dialogue text lives on the server and hasn't
        // arrived yet, so opening the box now would show an empty or stale set. Quest steps reach
        // here via their no-named-dialogue fallback; let them fall through to the server's own
        // choice of line instead. applyServerDialogue() calls this again once the lines land, by
        // which point awaitingServerDialogue is false and this guard is out of the way.
        if (entity instanceof NPC_Generic g && g.serverDriven && g.awaitingServerDialogue) {
            return;
        }
        gp.gameState = GamePanel.dialogueState;
        gp.ui.npc = entity;
        dialogueSet = setNum;

        // Swap to the dialogue-only facing direction (e.g. explorer faces direction 2 normally but
        // direction 1 while being talked to). Restored in endDialogueActivity(), called when
        // dialogue closes.
        if (dialogueIdleDirection >= 0 && !dialogueIdleDirectionActive) {
            preDialogueIdleDirection = idleDirection;
            idleDirection = dialogueIdleDirection;
            dialogueIdleDirectionActive = true;
        }

        // Swap to the dialogue-only activity (e.g. blacksmith stops forging and just idles while
        // being talked to). Restored in endDialogueActivity(), called when dialogue closes.
        if (dialogueActivity != null && !dialogueActivityActive) {
            preDialogueActivity = currentActivity;
            currentActivity = dialogueActivity;
            activitySpriteNum = 1;
            activitySpriteCounter = 0;
            dialogueActivityActive = true;
        }

        // Cutscene-style framing: turn the NPC toward the player and set the dialogue camera to zoom
        // in and recenter on the midpoint of player+NPC. ONLY for real world NPCs, event-driven
        // dialogues (DialogueTrigger, healing pool, campfire, etc.) speak through a placeholder
        // eventMaster Entity with no world position, so framing on it would fling the camera to
        // (0,0). Those keep the camera centered on the player (neutral dialogue camera).
        // Also skips scripted cutscene dialogue, which sets cutsceneState and owns its own camera.
        if (gp.gameState == GamePanel.dialogueState && entity instanceof NPC_Generic) {
            entity.faceTowardPlayer();
            float pSx = gp.player.screenX + gp.tileSize / 2f;
            float pSy = gp.player.screenY + gp.tileSize / 2f;
            float nSx = entity.worldX - gp.player.worldX + gp.player.screenX + gp.tileSize / 2f;
            float nSy = entity.worldY - gp.player.worldY + gp.player.screenY + gp.tileSize / 2f;
            float midX = (pSx + nSx) / 2f, midY = (pSy + nSy) / 2f;
            gp.dlgZoomTarget = GamePanel.DLG_ZOOM;
            gp.dlgPanTargetX = (gp.screenWidth  / 2f) - midX;
            gp.dlgPanTargetY = (gp.screenHeight / 2f) - midY;
            gp.dlgBarsTarget = 1f;
        } else {
            // Non-NPC dialogue: keep the view centered on the player, no zoom/pan/bars.
            gp.dlgZoomTarget = 1f;
            gp.dlgPanTargetX = 0f;
            gp.dlgPanTargetY = 0f;
            gp.dlgBarsTarget = 0f;
        }
        // Auto-progress a quest when the player starts talking to this NPC
        if (entity.onSpeakQuestId != null && gp.questManager != null) {
            gp.questManager.progress(entity.onSpeakQuestId, entity.onSpeakQuestAmount);
        }
    }

    /** Restore whatever activity/idle direction was active before {@link #startDialogue} swapped
     *  them out. Called when dialogue with this NPC ends. No-op if no override was active. */
    public void endDialogueActivity() {
        if (dialogueIdleDirectionActive) {
            idleDirection = preDialogueIdleDirection;
            dialogueIdleDirectionActive = false;
        }
        if (!dialogueActivityActive) return;
        currentActivity = preDialogueActivity;
        activitySpriteNum = 1;
        activitySpriteCounter = 0;
        dialogueActivityActive = false;
    }

    /** Start dialogue by named key. Resolves via dialogueNameMap, falls back to parseInt, then 0. */
    public void startNamedDialogue(Entity entity, String dialogueName) {
        // Server-hosted NPC: we don't have the lines, the server does. Record which named set was
        // asked for (NPC_Generic.speak sends it with npc_interact) instead of opening a box on
        // dialogue text this process never received.
        if (entity instanceof NPC_Generic g && g.serverDriven) {
            g.serverDialogueRequest = dialogueName;
            return;
        }
        if (dialogueName == null) { startDialogue(entity, 0); return; }
        if (entity.dialogueNameMap != null) {
            Integer idx = entity.dialogueNameMap.get(dialogueName);
            if (idx != null) { startDialogue(entity, idx); return; }
        }
        try { startDialogue(entity, Integer.parseInt(dialogueName)); }
        catch (NumberFormatException e) { startDialogue(entity, 0); }
    }
    public boolean isRooted() { return false; }
    /** Whether this one is on a high bridge or below; see map.Decks. */
    public map.Decks.Place deckPlace;

    public void checkCollision() {
        
        collisionOn = false;
        gp.cChecker.checkTile(this);
        gp.cChecker.checkObject(this, false);
        gp.cChecker.checkEntity(this, gp.npc);
        gp.cChecker.checkEntity(this, gp.monster);
        gp.cChecker.checkEntity(this, gp.iTile);
        boolean contactPlayer = gp.cChecker.checkPlayer(this);

        if (type == TYPE_MONSTER && contactPlayer && hurtsByTouch() && !gp.player.invincible && !gp.eHandler.secrets.apart(this, gp.player)) {
            int damage = gp.player.soften(attack);
            int knockbackPower = Math.max(1, (attack + 1) / 2);
            gp.player.onHitByEnemy(damage, worldX, worldY, knockbackPower);

            // Grab: root the player if this monster has a rootOnContactDuration
            if (rootOnContactDuration > 0 && !gp.player.rooted) {
                gp.player.rooted = true;
                gp.player.rootedTimer = rootOnContactDuration;
            }
        }
    }
    public Color getParticleColor() {
        Color color = null;
        return color;
    }
    public int getParticleSize() {
        int size = 0; // pixels
        return size;
    }
    public int getParticleSpeed() {
        return 0;
    }
    public int getParticleMaxLife() {
        return 0;
    }
    public int getParticleStyle() {
        return Particle.STYLE_DEFAULT;
    }
    /** Sprite used by image-based particle styles (e.g. STYLE_IMAGE_DEBRIS). Null = no image. */
    public Sprite getParticleImage() {
        return null;
    }
    public void generateParticle ( Entity generator, Entity target ) {

        Color color = generator.getParticleColor();
        int size = generator.getParticleSize();
        int particleSpeed = generator.getParticleSpeed();
        int particleMaxLife = generator.getParticleMaxLife();
        int style = generator.getParticleStyle();
        Sprite image = generator.getParticleImage();

        Particle p1 = gp.particlePool.get();
        p1.setWithPosition(generator, target, color, size, particleSpeed, particleMaxLife, -1, -1, style);
        p1.image = image;
        gp.particleList.add(p1);

        Particle p2 = gp.particlePool.get();
        p2.setWithPosition(generator, target, color, size, particleSpeed, particleMaxLife, 0, -1, style);
        p2.image = image;
        gp.particleList.add(p2);

        Particle p3 = gp.particlePool.get();
        p3.setWithPosition(generator, target, color, size, particleSpeed, particleMaxLife, 1, -1, style);
        p3.image = image;
        gp.particleList.add(p3);

        Particle p4 = gp.particlePool.get();
        p4.setWithPosition(generator, target, color, size, particleSpeed, particleMaxLife, 0, 1, style);
        p4.image = image;
        gp.particleList.add(p4);

    } 
    public void update() {
        if (crowdControlTimer > 0) {
            crowdControlTimer--;
            if (invincible) {
                invincibleCounter++;
                if (invincibleCounter > invincibleDuration) {
                    invincible = false;
                    invincibleOwnerPid = -1;
                    invincibleCounter = 0;
                }
            }
            if (hitFlashCounter > 0) hitFlashCounter--;
            return;
        }

        // handling knockback first, check collision before moving to prevent wall phasing
        if (tickKnockback()) {
            // i-frames must still count down during knockback, otherwise a fresh hit re-arming
            // knockback every swing (see Player.damageMonster) freezes invincible permanently and
            // the target can never be damaged again after the first hit.
            if (invincible) {
                invincibleCounter++;
                if (invincibleCounter > invincibleDuration) {
                    invincible = false;
                    invincibleOwnerPid = -1;
                    invincibleCounter = 0;
                }
            }
            if (hitFlashCounter > 0) hitFlashCounter--;
            return;
        }

        if (slowedTimer > 0 && --slowedTimer == 0) slowed = false;
        if (rootedTimer > 0 && --rootedTimer == 0) rooted = false;
        if (phasing) {
            if (++phasingCycleCounter >= phasingCycleDuration) phasingCycleCounter = 0;
            boolean shouldBeInvulnerable = phasingCycleCounter < phasingCycleDuration / 2;
            if (shouldBeInvulnerable != invincible) {
                invincible = shouldBeInvulnerable;
                invincibleCounter = 0;
            }
        }
        if (rooted) {
            if (invincible) { invincibleCounter++; if (invincibleCounter > invincibleDuration) { invincible = false; invincibleOwnerPid = -1; invincibleCounter = 0; } }
            if (hitFlashCounter > 0) hitFlashCounter--;
            if (shotAvailableCounter < 30) shotAvailableCounter++;
            return;
        }

        int previousWorldX = worldX;
        int previousWorldY = worldY;

        // Activity-state evaluation (which animation/dialogueSet is active) must run every frame
        // regardless of staticNPC, setAction() itself is skipped for static NPCs (they never
        // wander), but a stationary NPC (e.g. the blacksmith) still needs its activity re-evaluated
        // continuously so state changes (quest progress) pick a new animation without requiring an
        // interaction first.
        tickActivityState();
        if (!staticNPC && (!guardMode || onPath)) setAction();
        if (guardMode && !onPath) faceTowardPlayer();
        checkCollision();

        if (!collisionOn && !onPath && !staticNPC && !guardMode && (walker == null || !walker.walked())) {
            int moveSpeed = slowed ? Math.max(1, speed / 2) : speed;
            switch (direction) {
                case DIR_UP -> worldY -= moveSpeed;
                case DIR_DOWN -> worldY += moveSpeed;
                case DIR_LEFT -> worldX -= moveSpeed;
                case DIR_RIGHT -> worldX += moveSpeed;
                default -> {
                }
            }
        }
        if (confinementZone != null) {
            int solidLeft   = worldX + solidArea.x;
            int solidRight  = worldX + solidArea.x + solidArea.width;
            int solidTop    = worldY + solidArea.y;
            int solidBottom = worldY + solidArea.y + solidArea.height;
            boolean hitBoundary = false;
            if (solidLeft < confinementZone.x) {
                worldX = confinementZone.x - solidArea.x;
                hitBoundary = true;
            } else if (solidRight > confinementZone.x + confinementZone.width) {
                worldX = confinementZone.x + confinementZone.width - solidArea.x - solidArea.width;
                hitBoundary = true;
            }
            if (solidTop < confinementZone.y) {
                worldY = confinementZone.y - solidArea.y;
                hitBoundary = true;
            } else if (solidBottom > confinementZone.y + confinementZone.height) {
                worldY = confinementZone.y + confinementZone.height - solidArea.y - solidArea.height;
                hitBoundary = true;
            }
            if (hitBoundary) {
                actionLockCounter = 0;
                onPath = false;
                direction = switch (direction) {
                    case DIR_UP -> DIR_DOWN;
                    case DIR_DOWN -> DIR_UP;
                    case DIR_LEFT -> DIR_RIGHT;
                    case DIR_RIGHT -> DIR_LEFT;
                    default -> direction;
                };
            }
        }

        boolean movedThisFrame = worldX != previousWorldX || worldY != previousWorldY;

        if (movedThisFrame && gp.tileParticleEmitter != null) {
            footstepParticleCounter++;
            if (footstepParticleCounter >= gp.tileParticleEmitter.getEmitInterval()) {
                footstepParticleCounter = 0;
                int col = getCenterX() / gp.tileSize;
                int row = (worldY + gp.tileSize - 1) / gp.tileSize; // feet row
                int tileType = gp.tileM.getTileType(col, row);
                gp.tileParticleEmitter.emit(worldX, worldY, tileType, direction);
            }
        } else {
            footstepParticleCounter = 0;
        }

        if (movedThisFrame) {
            entityIdle = false;
            // Reset idle/activity cycles so they restart cleanly next time the entity stops.
            idleSpriteNum = 1; idleStateTime = 0f;
            activitySpriteNum = 1; activityStateTime = 0f;
            // Advance the walk cycle by the fixed sim step; cadence tied to speed (48/speed ticks).
            advanceWalk();
        } else {
            spriteNum = 1;
            walkStateTime = 0f;
            entityIdle = true;
            advanceIdle();
            advanceActivity();
        }

        if (invincible) {
            invincibleCounter++;
            if (invincibleCounter > invincibleDuration) {
                invincible = false;
                invincibleOwnerPid = -1;
                invincibleCounter = 0;
            }
        }
        if (hitFlashCounter > 0) hitFlashCounter--;
        if (alertTick > 0) alertTick--;
        if (shotAvailableCounter < 30) {
            shotAvailableCounter++;
        }
    }

    /**
     * Advances idle and activity animation counters without running any AI or movement.
     * Safe to call during dialogue state so NPC animations keep playing while talking.
     */
    public void tickAnimations() {
        entityIdle = true;
        advanceIdle();
        advanceActivity();
    }

    // ── Animation advance helpers (libGDX-backed, fixed 60-UPS step) ──
    // Each rebuilds its SpriteAnimation lazily if the backing frame array changed, advances a float
    // stateTime, and writes the resulting 1-based index back into the *SpriteNum field the draw code
    // reads.

    private gfx.SpriteAnimation animFor(Sprite[] frames, gfx.SpriteAnimation cached, float durationSec,
                                         com.badlogic.gdx.graphics.g2d.Animation.PlayMode mode) {
        if (frames == null || frames.length == 0) return null;
        // Rebuild if missing or frame array identity/length changed.
        if (cached == null || cached.frameCount() != frames.length) {
            return new gfx.SpriteAnimation(frames, durationSec, mode);
        }
        cached.setFrameDuration(durationSec);
        return cached;
    }

    private void advanceWalk() {
        int dir = direction;
        Sprite[] frames = (walkFrames != null && dir >= 0 && dir < walkFrames.length) ? walkFrames[dir] : null;
        if (frames == null || frames.length == 0) {
            // Legacy entities (Object/Item) store frames in named up1/down1/... fields, not walkFrames,
            // and animate via getWalkFrameImage(dir, spriteNum). Keep the old tick-based bounce here.
            advanceLegacyWalkCounter();
            return;
        }
        if (walkAnim == null || walkAnim.length != walkFrames.length) walkAnim = new gfx.SpriteAnimation[walkFrames.length];
        int ticksPerFrame = Math.max(2, (int) (48 / Math.max(1, speed) / Math.max(0.01f, animSpeedMultiplier)));
        float dur = gfx.SpriteAnimation.durationForTicks(ticksPerFrame);
        walkAnim[dir] = animFor(frames, walkAnim[dir], dur,
                com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP);
        walkStateTime += DT;
        if (walkAnim[dir] != null) spriteNum = walkAnim[dir].getFrameIndex(walkStateTime) + 1;
    }

    /** Old counter/bounce for legacy named-field entities (walkFrames == null). */
    private void advanceLegacyWalkCounter() {
        spriteCounter++;
        int walkInterval = Math.max(2, (int) (48 / Math.max(1, speed) / Math.max(0.01f, animSpeedMultiplier)));
        if (spriteCounter > walkInterval) {
            int maxWalkFrames = Math.max(1, Math.min(walkFrameCount, 8));
            if (maxWalkFrames == 1) {
                spriteNum = 1;
            } else {
                spriteNum += walkFrameDirection;
                if (spriteNum >= maxWalkFrames) { spriteNum = maxWalkFrames; walkFrameDirection = -1; }
                if (spriteNum <= 1)             { spriteNum = 1;             walkFrameDirection =  1; }
            }
            spriteCounter = 0;
        }
    }

    private void advanceIdle() {
        if (idleFrames == null) return;
        int dir = (idleDirection >= 0) ? idleDirection : direction;
        Sprite[] frames = (dir >= 0 && dir < idleFrames.length) ? idleFrames[dir] : null;
        if (frames == null || frames.length == 0) return;
        if (idleAnim == null || idleAnim.length != idleFrames.length) idleAnim = new gfx.SpriteAnimation[idleFrames.length];
        idleAnim[dir] = animFor(frames, idleAnim[dir], gfx.SpriteAnimation.durationForTicks(idleAnimationInterval),
                com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP);
        idleStateTime += DT;
        if (idleAnim[dir] != null) idleSpriteNum = idleAnim[dir].getFrameIndex(idleStateTime) + 1;
    }

    private void advanceActivity() {
        if (currentActivity == null || activityAnimations == null) return;
        Sprite[][] actFrames = activityAnimations.get(currentActivity);
        if (actFrames == null) return;
        int dir = (idleDirection >= 0) ? idleDirection : direction;
        Sprite[] frames = (dir >= 0 && dir < actFrames.length) ? actFrames[dir] : null;
        if (frames == null || frames.length == 0) return;
        int interval = idleAnimationInterval;
        if (activityAnimSpeeds != null) {
            Integer customSpeed = activityAnimSpeeds.get(currentActivity);
            if (customSpeed != null) interval = customSpeed;
        }
        gfx.SpriteAnimation[] anims = activityAnim.get(currentActivity);
        if (anims == null || anims.length != actFrames.length) {
            anims = new gfx.SpriteAnimation[actFrames.length];
            activityAnim.put(currentActivity, anims);
        }
        anims[dir] = animFor(frames, anims[dir], gfx.SpriteAnimation.durationForTicks(interval),
                com.badlogic.gdx.graphics.g2d.Animation.PlayMode.LOOP);
        activityStateTime += DT;
        if (anims[dir] != null) activitySpriteNum = anims[dir].getFrameIndex(activityStateTime) + 1;
    }

    public void draw(GdxRenderer g2) {

        if (GroundItem.draws(this)) {
            GroundItem.draw(g2, this);
            return;
        }
        Sprite currentSprite = null;
        
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + gp.tileSize > gp.getCamWorldX() - gp.player.screenX &&
            worldX - gp.tileSize < gp.getCamWorldX() + (gp.screenWidth - gp.player.screenX) &&
            worldY + gp.tileSize > gp.getCamWorldY() - gp.player.screenY &&
            worldY - gp.tileSize < gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) {

            int drawW = (int)(gp.tileSize * poseScale());
            int drawH = drawW;

            currentSprite = resolveCurrentSprite();

            // Preserve the sprite's own aspect ratio instead of always stretching it into a square
            // tileSize x tileSize box. A source frame taller than wide (e.g. a standing NPC's 32x48
            // idle frame) was previously squashed vertically to fit that square, visibly "pressed
            // down" relative to the actual sheet. Keep width at the normal tileSize*spriteScale and
            // scale height to match the sprite's real proportions instead.
            if (currentSprite != null && currentSprite.getWidth() > 0) {
                float aspect = currentSprite.getHeight() / (float) currentSprite.getWidth();
                drawH = Math.round(drawW * aspect);
            }

            // Monster HP Bar, never draw once the monster is dying/dead, even if hpBarOn was still
            // set from the killing hit (a lingering bar with residual HP looks like a bug).
            if (type == TYPE_MONSTER && hpBarOn && !dying && alive) {
                gfx.geom.Rect head = ui.HeadTop.of(this);
                int px = Math.max(1, (int) Math.round(gp.scale));
                drawHpBar(g2, screenX + Math.floorDiv(head.x + head.width / 2 - gp.tileSize / 2 - worldX, px) * px, screenY + Math.floorDiv(head.y - worldY, px) * px - 7 * px);

                hpBarCounter++;
                if (hpBarCounter > 300) {
                    hpBarCounter = 0;
                    hpBarOn = false;
                }
            }

            if (invincible) {
                if (!phasing || life < maxLife) { // one that only fades out was not hit
                    hpBarOn = true;
                    hpBarCounter = 0;
                }
                // Phasing monsters: more transparent during invulnerable phase
                if (phasing) changeAlpha(g2, fadedTo());
                else if (type != TYPE_MONSTER) changeAlpha(g2, 0.4F); // monsters flash instead, see below
            }
            if (dying) {
                if (hitFlashCounter > 0 && gp.globalHitstopTimer == 0) hitFlashCounter--; // update() no longer runs for it
                int deathJitter = Math.max(0, 6 - dyingCounter / 4);
                if (deathJitter > 0 && !playsDeath()) {
                    screenX += (int) ((Math.random() * (deathJitter * 2 + 1)) - deathJitter);
                    screenY += (int) ((Math.random() * (deathJitter * 2 + 1)) - deathJitter);
                }

                dyingAnimation(g2);
                if (shrinksAway()) {
                    int px = Math.max(1, (int) Math.round(gp.scale)), fullW = drawW, fullH = drawH;
                    drawW = Math.round(drawW * dyingSize() / (2 * px)) * 2 * px;
                    drawH = Math.round(drawH * dyingSize() / px) * px;
                    // where it stood, not where its picture ends
                    if (shadowFeet != null) {
                        screenX += Math.round((shadowFeet.middle() - 0.5f) * (fullW - drawW));
                        screenY -= Math.round((1f - shadowFeet.ground()) * (fullH - drawH));
                    }
                }
            }
                
            // Shadows are a consequence of light: the sprite's own pixels are drawn into the occluder
            // mask (drawOccluder) and the light shader ray-marches them. No hardcoded blob shadow, the
            // old oval drop-shadow was a fake "shadow object" independent of any light and is removed.

            // While the world holds its breath after a hit, the one that was hit shivers.
            if (hitFlashCounter > 0 && gp.globalHitstopTimer > 0 && !dying) {
                screenX += (gp.globalHitstopTimer % 2 == 0 ? 1 : -1) * (int) Math.round(gp.scale);
            }
            int drawX = screenX - (drawW - gp.tileSize) / 2 + poseX();
            int drawY = screenY - (drawH - gp.tileSize) + poseY();
            // Safe guard against null images
            if (currentSprite != null) {
                g2.drawImage(currentSprite, drawX, drawY, drawW, drawH);
            }

            // ATTACK TELEGRAPH: tint sprite red when about to attack.
            // GPU-native: redraw the sprite tinted red at telegraphAlpha, the sprite's own alpha
            // masks the tint to its silhouette (equivalent to the old SRC_ATOP buffer composite).
            if (attackWindupFlash > 0 && currentSprite != null && hitFlashCounter == 0) {
                float telegraphAlpha = Math.min(0.7f, attackWindupFlash / 20f * 0.7f);
                g2.drawImageTinted(currentSprite, drawX, drawY, drawW, drawH,
                        TELEGRAPH_TINT, telegraphAlpha);
                attackWindupFlash--;
            }

            // HIT FLASH: tint sprite white when recently damaged (same GPU-native silhouette tint).
            if (dying && shrinksAway() && dyingCounter <= DYING_WHITE && currentSprite != null) {
                g2.drawImageFlash(currentSprite, drawX, drawY, drawW, drawH, 1f);
            } else if (hitFlashCounter > 0 && currentSprite != null && drawW > 0) {
                g2.setAlpha(1F);
                g2.drawImageFlash(currentSprite, drawX, drawY, drawW, drawH, hitFlashCounter / (float) HIT_FLASH_DURATION);
            }

            g2.setAlpha(1F);
        }
    }

    /** Its life can be seen above its head right now. */
    public boolean showsLife() { return type == TYPE_MONSTER && hpBarOn && !dying && alive; }

    private float hpShown = -1f; // runs after the real value, so that you see what a hit took

    private void drawHpBar(GdxRenderer g2, int x, int y) {
        int px = Math.max(1, (int) Math.round(gp.scale)), w = gp.tileSize - 2 * px;
        if (hpShown < life || hpShown > maxLife) hpShown = life;
        else if (hitFlashCounter == 0) hpShown = Math.max(life, hpShown - maxLife * 0.03f);
        int now = life <= 0 ? 0 : Math.max(px, Math.round(w * life / (float) maxLife) / px * px);
        int before = Math.round(w * hpShown / maxLife) / px * px;
        g2.setColor(HP_BAR_BG);
        g2.fillRect(x, y + px, gp.tileSize, 3 * px);
        g2.fillRect(x + px, y, w, 5 * px);
        g2.setColor(HP_BAR_LOST);
        g2.fillRect(x + px, y + px, before, 3 * px);
        g2.setColor(HP_BAR_FG);
        g2.fillRect(x + px, y + px, now, 3 * px);
        g2.setColor(HP_BAR_SHINE);
        g2.fillRect(x + px, y + px, now, px);
    }

    private static final Color TELEGRAPH_TINT = new Color(255, 60, 60);

    /** The picture to show for this entity in a menu, also for someone who only has activity sheets. */
    public Sprite portraitSprite() {
        Sprite s = resolveCurrentSprite();
        if (s != null || activityAnimations == null) return s;
        for (Sprite[][] directions : activityAnimations.values()) {
            for (Sprite[] frames : directions) {
                if (frames != null && frames.length > 0 && frames[0] != null) return frames[0];
            }
        }
        return null;
    }

    public int tileSize() { return gp.tileSize; }

    /** One quiet picture of it, always the same whatever it is doing: to see how tall it is. */
    public Sprite standingSprite() {
        if (currentActivity == null && idleFrames != null && idleFrames.length > 0 && idleFrames[0] != null && idleFrames[0].length > 0) return idleFrames[0][0];
        Sprite[][] doing = currentActivity == null || activityAnimations == null ? null : activityAnimations.get(currentActivity);
        if (doing != null) for (Sprite[] side : doing) if (side != null && side.length > 0) return side[0];
        Sprite s = getWalkFrameImage(DIR_DOWN, 1);
        return s != null ? s : portraitSprite();
    }

    /** The area the picture covers in the world; what the map editor lets you click on. */
    public gfx.geom.Rect artBounds() {
        Sprite s = portraitSprite();
        int w = (int) (gp.tileSize * spriteScale);
        int h = s == null || s.getWidth() == 0 ? w : Math.round(w * (s.getHeight() / (float) s.getWidth()));
        return new gfx.geom.Rect(worldX - (w - gp.tileSize) / 2, worldY - (h - gp.tileSize), w, h); // as in draw()
    }

    /**
     * Resolve the sprite frame this entity would draw THIS frame, activity → idle → walk fallback,
     * mirroring the selection order in {@link #draw}. Extracted so the shadow-occluder pass casts the
     * exact silhouette the entity renders (same pose, same facing), keeping shadow and sprite in sync.
     */

    protected Sprite resolveCurrentSprite() {
        Sprite s = null;
        if (entityIdle && currentActivity != null && activityAnimations != null) {
            Sprite[][] actFrames = activityAnimations.get(currentActivity);
            if (actFrames != null) {
                int actDir = (idleDirection >= 0) ? idleDirection : direction;
                if (actDir >= 0 && actDir < actFrames.length && actFrames[actDir] != null) {
                    int idx = activitySpriteNum - 1;
                    if (idx >= 0 && idx < actFrames[actDir].length) s = actFrames[actDir][idx];
                }
            }
        }
        if (s == null && entityIdle && idleFrames != null) {
            int idleDir = (idleDirection >= 0) ? idleDirection : direction;
            if (idleDir >= 0 && idleDir < idleFrames.length && idleFrames[idleDir] != null) {
                int idx = idleSpriteNum - 1;
                if (idx >= 0 && idx < idleFrames[idleDir].length) s = idleFrames[idleDir][idx];
            }
        }
        if (s == null) s = getWalkFrameImage(direction, spriteNum);
        if (s == null) s = getWalkFrameImage(direction, 1);
        return s;
    }

    /**
     * Whether this entity casts a shadow. Overridden per-type; default: NPCs, monsters, and the player
     * cast (solid characters), pickups/projectiles/particles don't. Objects opt in via lightOccluder.
     */
    public boolean castsShadow() {
        return type == TYPE_PLAYER || type == TYPE_NPC || type == TYPE_MONSTER || castsShadow;
    }

    /**
     * Ground shadow pass, called once per frame by RenderPipeline BEFORE any entity draws, so
     * shadows always sit under everyone regardless of depth-sort order. No-op by default; overridden
     * by types that draw a background-anchored shadow (currently IT_Prop, which draws real shadow
     * art from its sheet rather than a procedural shape).
     */
    public void drawGroundShadowPass(GdxRenderer g2) {
        boolean person = this instanceof NPC_Generic || type == TYPE_NPC;
        if (GroundItem.draws(this)) {
            GroundItem.shadow(g2, this);
            return;
        }
        if (type >= TYPE_SWORD && type != TYPE_OBSTACLE && down1 != null) {
            GroundShadow.lying(g2, down1, worldX - gp.viewLeft(), worldY - gp.viewTop(), gp.tileSize);
            return;
        }
        if (!person && type != TYPE_MONSTER || !drawing) return;
        if (!gp.isEntityInViewport(this, gp.tileSize)) return;
        String doing = entityIdle ? currentActivity == null ? "idle" : currentActivity : "walk";
        GroundShadow.Feet known = standsAt();
        if (known != null) {
            shadowFeet = known;
            shadowAspect = 1f;
        } else if (shadowFeet == null || !doing.equals(shadowFor)) { // not at every step, or it would tremble
            Sprite s = resolveCurrentSprite();
            if (s == null || s.isHeadless() || s.getWidth() == 0) return;
            shadowFor = doing;
            shadowFeet = person ? GroundShadow.feet(s, 0.1f) : GroundShadow.feet(s); // only the shoes of people, not what they hold
            shadowAspect = s.getHeight() / (float) s.getWidth();
        }
        float size = dying && shrinksAway() ? dyingSize() : 1f;
        if (size <= 0f) return;
        float alpha = dying && !shrinksAway() ? Math.max(0f, 1f - dyingCounter / (float) Math.max(1, dyingBlinkTicks + dyingFadeTicks)) : phasing && invincible ? fadedTo() * 1.2f : 1f;
        if (shadowFeet.width() <= 0f || alpha <= 0f) return;
        int px = Math.max(1, (int) Math.round(gp.scale)), w = (int) (gp.tileSize * poseScale()), h = Math.round(w * shadowAspect);
        int x = worldX - gp.getCamWorldX() + gp.player.screenX, y = worldY - gp.getCamWorldY() + gp.player.screenY;
        int climbs = poseY() < 0 ? map.Climb.NONE : gp.climb.of(this);
        if (map.Climb.isHold(climbs)) {
            GroundShadow.below(g2, x - (w - gp.tileSize) / 2 + poseX() + Math.round(shadowFeet.middle() * w / px) * px, y - (h - gp.tileSize) + Math.round(shadowFeet.ground() * h / px) * px - px,
                Math.max(9f, Math.min(24f, shadowFeet.width() * w / px + 3)), gp.climb.height(this), px, alpha);
            return;
        }
        if (climbs == map.Climb.STEPS) size *= 0.8f;
        GroundShadow.oval(g2, x - (w - gp.tileSize) / 2 + poseX() + Math.round(shadowFeet.middle() * w / px) * px,
            y - (h - gp.tileSize) + Math.round(shadowFeet.ground() * h / px) * px - px,
            (person ? Math.max(17f, Math.min(24f, shadowFeet.width() * w / px + 7)) : Math.max(8f, shadowFeet.width() * w / px + 1)) * size, -poseY() / (float) px, px, alpha);
    }
    private GroundShadow.Feet shadowFeet;

    /** Where it stands in the world: at its feet, not at its body. */
    public gfx.geom.Rect ground() {
        int ts = gp.tileSize, tall = ts * 18 / 64, w = (int) (ts * poseScale()), wide = Math.max(ts / 4, solidArea.width), x = getCenterX(), foot = worldY + ts;
        if (shadowFeet != null && shadowFeet.width() > 0f) {
            x = worldX - (w - ts) / 2 + Math.round(shadowFeet.middle() * w);
            foot = worldY + ts - Math.round((1f - shadowFeet.ground()) * w * shadowAspect);
            wide = Math.max(ts / 4, Math.min(wide, Math.round(shadowFeet.width() * w) + ts / 8));
        }
        return new gfx.geom.Rect(x - wide / 2, foot - tall, wide, tall);
    }

    /** The files of its pictures have changed while it is there. */
    public void refreshLook() {}

    /** Where its feet are in all of its pictures, for the shadow; null = look at the one it shows. */
    protected GroundShadow.Feet standsAt() { return null; }
    private String shadowFor;
    private float shadowAspect;

    /**
     * Draw this entity's silhouette into the shadow-occluder mask (Stage 2 lighting). The occluder pass
     * clears to transparent and draws every caster's current sprite in solid black; the light shader then
     * ray-marches this mask so lit pixels behind a silhouette fall into shadow. We draw the SAME frame at
     * the SAME screen rect as {@link #draw}, so the cast shadow matches the visible pose. Color/tint are
 * ignored, only the sprite's alpha (its true silhouette, including canopy gaps) matters.
     */
    public void drawOccluder(GdxRenderer g2) {
        if (!castsShadow()) return;
        Sprite s = resolveCurrentSprite();
        if (s == null) return;
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;
        int drawW = (int)(gp.tileSize * poseScale());
        int drawH = drawW;
        // Match draw()'s aspect-preserving size exactly, so the occluder silhouette lines up with
        // the visible sprite instead of a squashed-to-square version of it.
        if (s.getWidth() > 0) {
            drawH = Math.round(drawW * (s.getHeight() / (float) s.getWidth()));
        }
        int drawX = screenX - (drawW - gp.tileSize) / 2 + poseX();
        int drawY = screenY - (drawH - gp.tileSize) + poseY();
        // Solid black tint at full alpha: the sprite's own alpha carves the silhouette into the mask.
        g2.drawImageTinted(s, drawX, drawY, drawW, drawH, Color.BLACK, 1f);
    }


    protected Sprite getWalkFrameImage(int dir, int frame) {
        // Try new array-based storage first (Player, Monster, NPC)
        if (walkFrames != null && dir >= 0 && dir < walkFrames.length && walkFrames[dir] != null) {
            int idx = frame - 1;
            if (idx >= 0 && idx < walkFrames[dir].length) return walkFrames[dir][idx];
        }
        // Fall back to legacy named fields (Object/Item classes)
        return switch (dir) {
            case DIR_UP -> switch (frame) {
                case 1 -> up1;  case 2 -> up2;  case 3 -> up3;  case 4 -> up4;
                case 5 -> up5;  case 6 -> up6;  case 7 -> up7;  default -> null;
            };
            case DIR_DOWN -> switch (frame) {
                case 1 -> down1; case 2 -> down2; case 3 -> down3; case 4 -> down4;
                case 5 -> down5; case 6 -> down6; case 7 -> down7; default -> null;
            };
            case DIR_LEFT -> switch (frame) {
                case 1 -> left1; case 2 -> left2; case 3 -> left3; case 4 -> left4;
                case 5 -> left5; case 6 -> left6; case 7 -> left7; case 8 -> left8;
                default -> null;
            };
            case DIR_RIGHT -> switch (frame) {
                case 1 -> right1; case 2 -> right2; case 3 -> right3; case 4 -> right4;
                case 5 -> right5; case 6 -> right6; case 7 -> right7; case 8 -> right8;
                default -> null;
            };
            default -> null;
        };
    }

    /**
     * Unified sprite access: returns a sprite for the given animation type, direction, and frame.
     * New entities should use this instead of legacy named fields.
     * @param type "walk", "idle", or "attack"
     * @param dir direction constant (DIR_DOWN, DIR_LEFT, DIR_RIGHT, DIR_UP)
     * @param frame 0-based frame index
     * @return the sprite image, or null if not available
     */
    public Sprite getSprite(String type, int dir, int frame) {
        Sprite[][] frames = switch (type) {
            case "walk" -> walkFrames;
            case "idle" -> idleFrames;
            case "attack" -> attackFrames;
            default -> {
                if (activityAnimations != null) yield activityAnimations.get(type);
                yield null;
            }
        };
        if (frames != null && dir >= 0 && dir < frames.length && frames[dir] != null) {
            if (frame >= 0 && frame < frames[dir].length) return frames[dir][frame];
        }
        // Walk fallback: try legacy named fields (1-based)
        if ("walk".equals(type)) {
            return getWalkFrameImage(dir, frame + 1);
        }
        return null;
    }
    
    public void dyingAnimation(GdxRenderer g2) {
        boolean steps = gp.ticks() != dyingTick && (!slowEnd || gp.timeMoves()); // drawn more often than that
        dyingTick = gp.ticks();
        if (steps) dyingCounter++;

        // Phase 1 (first dyingBlinkTicks): its pictures, or white and then smaller, see dyingSize()
        if (dyingCounter <= dyingBlinkTicks) {
            changeAlpha(g2, 1f);
            if (steps && dyingCounter == DYING_WHITE && !playsDeath()) Bits.burst(gp, this);
        }
        // Phase 2 (then dyingFadeTicks): fade out
        else if (dyingCounter <= dyingBlinkTicks + dyingFadeTicks) {
            float alpha = shrinksAway() ? 1f : 1f - ((dyingCounter - dyingBlinkTicks) / (float) dyingFadeTicks);
            changeAlpha(g2, Math.max(0f, alpha));
        }
        // Phase 3: emit death burst particles and remove
        else {
            changeAlpha(g2, 0f); // it has faded out already
            if (!alive) return; // still drawn while the world waits, for example during a memory
            grantQueuedDeathRewards();

            Bits.experience(gp, this, deathRewardExp);
            alive = false;
        }
    }

    private static final int DYING_WHITE = 5;
    private int dyingTick = -1;

    private boolean shrinksAway() { return !playsDeath() && !(this instanceof Boss); }

    /** One without pictures of its death gets smaller in four steps. */
    private float dyingSize() {
        if (dyingCounter <= DYING_WHITE) return 1f;
        float t = (dyingCounter - DYING_WHITE) / (float) Math.max(1, dyingBlinkTicks + dyingFadeTicks - DYING_WHITE);
        return Math.max(0f, 1f - (float) Math.ceil(t * 4f) / 4f + 0.12f * (1f - t));
    }

    public void applyCrowdControl(int frames) {
        if (frames > crowdControlTimer) {
            crowdControlTimer = frames;
        }
    }

    /**
     * Advances an in-progress knockback by one frame: fast burst that decays every frame instead of
     * a constant-speed slide, stopping once the velocity trails off or a collision is hit. Callers
     * trigger a knockback by setting {@code knockBackVectorX/Y} (initial pixels/frame in the hit
     * direction) and {@code knockBack = true}; everything else is handled here.
     *
     * @return true if a knockback was active and handled this frame (caller should skip its normal
     *         movement/update logic for the frame, same as the old inline block did).
     */
    /** Blows do not move it, for now. */
    protected boolean standsFirm() { return holdsGround; }

    protected boolean tickKnockback() {
        if (!knockBack) return false;
        if (standsFirm()) {
            knockBack = false;
            knockBackVectorX = 0;
            knockBackVectorY = 0;
            knockBackRemaining = 0;
            return false;
        }

        // A caller just triggered this knockback this frame: seed the burst velocity from the
        // vector they set, then clear it so it isn't re-seeded every frame while decaying.
        // Scaled up (BURST_MULTIPLIER) since callers tuned their power values for the old
        // constant-speed slide, the decay model needs a punchier initial pop to cover a similar
        // total distance before it tails off.
        if (knockBackVectorX != 0 || knockBackVectorY != 0) {
            knockBackVelX = knockBackVectorX * KNOCKBACK_BURST_MULTIPLIER;
            knockBackVelY = knockBackVectorY * KNOCKBACK_BURST_MULTIPLIER;
            knockBackAccumX = 0f;
            knockBackAccumY = 0f;
            knockBackVectorX = 0;
            knockBackVectorY = 0;
            spawnKnockbackBurst();
        }

        // Sub-pixel accumulation: at high decay the per-frame step can be well under 1px, so we
        // carry the fractional remainder forward instead of losing it to int truncation, the
        // burst still reads as smooth motion as it tails off, not a jump then a dead stop.
        knockBackAccumX += knockBackVelX;
        knockBackAccumY += knockBackVelY;
        int stepX = (int) knockBackAccumX;
        int stepY = (int) knockBackAccumY;
        knockBackAccumX -= stepX;
        knockBackAccumY -= stepY;

        int nextX = worldX + stepX;
        int nextY = worldY + stepY;
        if (type == TYPE_MONSTER && gp.eHandler.secrets.falls(this, nextX - worldX, nextY - worldY)) {
            knockBack = false;
            return true;
        }
        gp.cChecker.checkTileNext(this, nextX, nextY);
        // checkTileNext only guards against static map/tile geometry, also block sliding into any
        // solid object/interactive tile/NPC/monster, so a knockback never shoves an entity through
        // (or on top of) something else solid.
        if (!collisionOn && gp.cChecker.isSolidAt(this, nextX, nextY)) {
            collisionOn = true;
        }
        if (!collisionOn) {
            worldX = nextX;
            worldY = nextY;
        }

        // Fast burst that quickly tails off, rather than a constant-speed slide.
        knockBackVelX *= KNOCKBACK_DECAY;
        knockBackVelY *= KNOCKBACK_DECAY;

        double speed = Math.hypot(knockBackVelX, knockBackVelY);
        if (speed < KNOCKBACK_STOP_SPEED || collisionOn) {
            knockBack = false;
            knockBackVelX = 0f;
            knockBackVelY = 0f;
            knockBackAccumX = 0f;
            knockBackAccumY = 0f;
            knockBackRemaining = 0;
            knockBackPower = 0;
            // stop any active chase so monster isn't immediately drawn back
            onPath = false;
        }
        return true;
    }

    /**
     * Small puff of bob1-3 particles at the moment a knockback starts, selling the "impact burst"
 *, a quick scatter roughly opposite the push direction, like debris kicked up by the hit.
     */
    private void spawnKnockbackBurst() {
        if (gp.particlePool == null) return;
        Bits.kick(gp, getCenterX(), worldY + gp.tileSize - 8, Math.atan2(-knockBackVelY, -knockBackVelX), 3);
    }

    public void beginDeath(int rewardExp, int rewardQuestKills, int rewardCoins) {
        if (dying || !alive) return;

        dying = true;
        collision = false;
        onPath = false;
        knockBack = false;
        speed = 0;
        crowdControlTimer = 0;
        dyingCounter = 0;
        life = 0;
        hpBarOn = false;
        deathRewardExp = Math.max(0, rewardExp);
        deathRewardQuestKills = Math.max(0, rewardQuestKills);
        deathRewardCoins = Math.max(0, rewardCoins);
        deathRewardsQueued = true;
        if (type == TYPE_MONSTER && gp.questManager != null) gp.questManager.killed(this);
        if (type == TYPE_MONSTER && gp.games != null) gp.games.wishes.killed(this);
        slowEnd = type == TYPE_MONSTER && monsterId != null && data.MonsterFactory.isBoss(monsterId) && gp.player.sessionPlayerId() < 0; // not while others play along
        if (slowEnd) {
            gp.triggerHitstop(LAST_STOP);
            gp.slowWorld(LAST_SLOW);
        }
    }

    /** White for a moment, for those that draw themselves. */
    protected void flashOfLastBlow(GdxRenderer g2, Sprite picture, int x, int y, int size) {
        if (hitFlashCounter <= 0 || picture == null) return;
        g2.drawImageFlash(picture, x, y, size, size, Math.min(1f, hitFlashCounter / 6f));
        if (gp.timeMoves()) hitFlashCounter--;
    }

    /** The last blow on a boss: everything stands still, and then goes on slowly for a moment. */
    private static final int LAST_STOP = 16, LAST_SLOW = 66;
    private boolean slowEnd;

    private static final double GOLD_CHANCE = 0.6;

    /** Not every monster has gold on it, but then there is more, so that it comes to the same in the end. */
    static int goldToDrop(int worth, boolean always) {
        if (always || worth <= 0) return worth;
        return Math.random() < GOLD_CHANCE ? (int) (worth / GOLD_CHANCE + Math.random()) : 0;
    }

    /** It died where nobody sees it: what it had is there at once. */
    void isGone() {
        grantQueuedDeathRewards();
        alive = dying = false;
    }

    private void grantQueuedDeathRewards() {
        if (!deathRewardsQueued) return;

        deathRewardsQueued = false;

        if (type == TYPE_MONSTER) {
            if (name != null) {
                gp.ui.news.aside((name.startsWith("The ") ? "" : "The ") + name + " is beaten");
            }
            // In multiplayer, XP, coins and the level-up are the server's to grant: it credits
            // them on the authoritative kill and pushes back player_stats (with leveledUp when a
            // level was gained). Awarding them here too would let a client mint its own XP/gold,
            // which is exactly what we're closing, so skip the local award and let the server's
            // player_stats be the only thing that changes these.
            boolean serverOwnsRewards = gp.multiplayerMode
                    && gp.mpClient != null && gp.mpClient.isConnected();
            if (!serverOwnsRewards) {
                if (deathRewardExp > 0) {
                    gp.player.exp += deathRewardExp;
                    gp.player.checkLevelUp();
                }
                if (main.Headless.isEnabled()) gp.player.coin += deathRewardCoins;
                else {
                    boolean boss = this instanceof Boss || this instanceof BossMonster || this instanceof BOSS_WitheredTree;
                    GoldDrop.scatter(gp, goldToDrop(deathRewardCoins, boss), getCenterX(), worldY + gp.tileSize - 8);
                    if (boss || Math.random() < nuggetChance) GoldDrop.nugget(gp, getCenterX(), worldY + gp.tileSize - 8);
                    if (drop != null && Math.random() < dropChance) GoldDrop.item(gp, data.ItemFactory.create(gp, drop), getCenterX(), worldY + gp.tileSize - 8);
                }
            }
        }
    }
    public void changeAlpha(GdxRenderer g2, float alphaValue) {
        g2.setAlpha(alphaValue);
    }
    public Sprite setup(String imagePath, int width, int height) {
        return ResourceCache.loadScaledImageIfPresent(imagePath + ".png", width, height);
    }
    public int getDetected(Entity user, Entity target[], String targetName) {
        int index = 999;
        
        int nextWorldX = user.getLeftX();
        int nextWorldY = user.getTopY();

        switch (user.direction) {
            case DIR_UP -> nextWorldY = user.getTopY() - gp.player.speed;
            case DIR_DOWN -> nextWorldY = user.getBottomY() + gp.player.speed;
            case DIR_LEFT -> nextWorldX = user.getLeftX() - gp.player.speed;
            case DIR_RIGHT -> nextWorldX = user.getRightX() + gp.player.speed;
            default -> {
            }
        }

        int col = nextWorldX / gp.tileSize;
        int row = nextWorldY / gp.tileSize;

        for (int i = 0; i < target.length; i++) {
            if (target[i] != null) {
                if (target[i].getCol() == col &&
                    target[i].getRow() == row && 
                    target[i].name.equals(targetName)) {
                    index = i;
                    break;
                }
            }
        }
        return index;
    }
    
    // ── Walking by itself ────────────────────────────────────────────────────

    /** One tick on the way to a tile, or to the player if they stand there. */
    public void searchPath(int goalCol, int goalRow) {
        if (goalCol == gp.player.getTileCol() && goalRow == gp.player.getTileRow() && type != TYPE_NPC && !(this instanceof NPC_Generic)) {
            walker().go(gp.player.getCenterX(), gp.player.getCenterY(), true);
            return;
        }
        if (getTileCol() == goalCol && getTileRow() == goalRow) {
            onPath = false;
            if (walkToCol == goalCol && walkToRow == goalRow) {
                guardMode = true;
                walkToCol = -1;
                walkToRow = -1;
                advanceNpcStep();
            }
            return;
        }
        walker().go(goalCol * gp.tileSize + gp.tileSize / 2, goalRow * gp.tileSize + gp.tileSize / 2, false);
        if (!walker().cannotGetThere()) unreachableCounter = 0;
        else if (++unreachableCounter > UNREACHABLE_GIVE_UP_LIMIT) {
            unreachableCounter = 0;
            onPath = false;
        }
    }

    /** Straight at a tile, whatever is there. Returns whether it got any further. */
    protected boolean directChase(int goalCol, int goalRow) {
        return walker().step(goalCol * gp.tileSize + gp.tileSize / 2 - getCenterX(), goalRow * gp.tileSize + gp.tileSize / 2 - getCenterY());
    }

    public boolean isPlayerInRange(int range) {
        int dx = Math.abs(getCenterX() - gp.player.getCenterX());
        int dy = Math.abs(getCenterY() - gp.player.getCenterY());
        return dx < range && dy < range;
    } 
    public Sprite[][] loadSheetVariable(String path, int[] framesPerRow) {
        int rowsWanted = framesPerRow.length;
        int maxColsWanted = 0;
        for (int f : framesPerRow) if (f > maxColsWanted) maxColsWanted = f;

        try {
            Sprite sheet = ResourceCache.loadImage(path + ".png");

            // Determine if the sheet is arranged in multiple rows as requested,
            // otherwise treat it as a single-row strip and duplicate that row
            // across the expected directions.
            //
            // Cell width and height are derived INDEPENDENTLY from the sheet's width/height
            // NOT assumed square. A sheet whose frames are e.g. 32x48 (taller than wide, like a
            // standing-character idle sheet) previously had its cell width wrongly derived from
            // cellHeight (48), computing only sheet.getWidth()/48 = 4 columns instead of the real
            // 6, which sliced two real frames' worth of pixels into one wrong, overlapping crop
            // exactly the "bugged sprite" look. Width must come from the sheet's own width divided
            // by how many columns are actually expected.
            int rowsActual;
            int cellHeight;
            if (sheet.getHeight() % rowsWanted == 0 && sheet.getHeight() / rowsWanted > 0) {
                rowsActual = rowsWanted;
                cellHeight = sheet.getHeight() / rowsWanted;
            } else {
                // Fallback: single-row strip
                rowsActual = 1;
                cellHeight = sheet.getHeight();
            }

            int cellWidth = Math.max(1, sheet.getWidth() / Math.max(1, maxColsWanted));
            int colsActual = Math.max(1, sheet.getWidth() / cellWidth);

            Sprite[][] frames = new Sprite[rowsWanted][];

            for (int y = 0; y < rowsWanted; y++) {
                int expected = framesPerRow[y];
                if (colsActual <= 0) {
                    // No frames available, leave nulls; draw code guards against null sprites.
                    frames[y] = new Sprite[expected];
                    continue;
                }

                int available = Math.min(expected, colsActual);
                Sprite[] temp = new Sprite[available];

                for (int x = 0; x < available; x++) {
                    int srcRow = (rowsActual == rowsWanted) ? y : 0;
                    int sx = x * cellWidth;
                    int sy = srcRow * cellHeight;
                    int sw = Math.min(cellWidth, sheet.getWidth() - sx);
                    int sh = Math.min(cellHeight, sheet.getHeight() - sy);

                    // Zero-copy sub-region (no padding buffer needed on the GPU); report tileSize logical.
                    // Scale to tileSize WIDTH but preserve the crop's own aspect ratio for height,
                    // instead of forcing a square, a non-square source frame (e.g. 32x48, taller
                    // than wide) previously got squashed to fit tileSize x tileSize here, then drawn
                    // at that squashed shape forever after. Entity.draw() reads this sprite's actual
                    // width/height back out to size the on-screen draw, so the real proportions need
                    // to survive this step.
                    Sprite crop = sheet.getSubimage(sx, sy, sw, sh);
                    int outH = Math.max(1, Math.round(gp.tileSize * (sh / (float) sw)));
                    temp[x] = util.UtilityTool.scaleImage(crop, gp.tileSize, outH);
                }

                // Fill expected count, pad by duplicating last available frame if needed
                frames[y] = new Sprite[expected];
                for (int x = 0; x < expected; x++) {
                    if (x < temp.length) frames[y][x] = temp[x];
                    else frames[y][x] = temp[temp.length - 1];
                }
            }

            return frames;
        } catch (IOException e) {
            // Fallback to original (scaled full-sheet) behaviour for compatibility
            Sprite sheet = setup(path, gp.tileSize * maxColsWanted, gp.tileSize * rowsWanted);
            Sprite[][] frames = new Sprite[rowsWanted][];

            for (int y = 0; y < rowsWanted; y++) {
                frames[y] = new Sprite[framesPerRow[y]];
                for (int x = 0; x < framesPerRow[y]; x++) {
                    frames[y][x] = sheet.getSubimage(
                            x * gp.tileSize,
                            y * gp.tileSize,
                            gp.tileSize,
                            gp.tileSize
                    );
                }
            }
            return frames;
        }
    }
    public Sprite[][] loadSpriteMatrix(
        String path,
        int spriteWidth,
        int spriteHeight
    ) {

        Sprite sheet;

        try {
            sheet = ResourceCache.loadImage(path + ".png");
        } catch (IOException e) {
            throw new RuntimeException("Failed to load spritesheet: " + path, e);
        }

        // NOTE: `spriteWidth`/`spriteHeight` are expected to be the native
        // cell sizes authored in the spritesheet (e.g. 32x32). Callers should
        // pass Config.originalTileSize for native sheets. If the sheet image
        // dimensions are not exact multiples of the provided cell size, we
        // continue with floor-division but emit a warning to help debugging
        // resource mismatches (e.g. fruit_trader looking incorrect).
        if (sheet.getWidth() % spriteWidth != 0 || sheet.getHeight() % spriteHeight != 0) {
            System.out.println("[Entity] Warning: sprite sheet dimensions not multiples of given cell size for '" + path + "' (sheet: "
                + sheet.getWidth() + "x" + sheet.getHeight() + ", cell: " + spriteWidth + "x" + spriteHeight + ")");
        }

        int columns = Math.max(1, sheet.getWidth() / spriteWidth);
        int rows = Math.max(1, sheet.getHeight() / spriteHeight);
        // Check if there's a partial extra row (e.g. 400px / 128 = 3 but 4th row visible)
        int remainderH = sheet.getHeight() - rows * spriteHeight;
        if (remainderH > spriteHeight / 2) {
            rows++; // include the partial row
        }

        Sprite[][] matrix = new Sprite[rows][columns];

        for (int y = 0; y < rows; y++) {
            int srcY = y * spriteHeight;
            int srcH = Math.min(spriteHeight, sheet.getHeight() - srcY);
            for (int x = 0; x < columns; x++) {
                if (srcH == spriteHeight) {
                    matrix[y][x] = sheet.getSubimage(
                            x * spriteWidth,
                            srcY,
                            spriteWidth,
                            spriteHeight
                    );
                } else {
                    // Partial row: take the available sub-region but report the full cell as logical
                    // size (GPU pads transparently, no buffer copy needed).
                    matrix[y][x] = sheet.getSubimage(x * spriteWidth, srcY, spriteWidth, srcH)
                            .withLogicalSize(spriteWidth, spriteHeight);
                }
            }
        }

        return matrix;
    }
}
