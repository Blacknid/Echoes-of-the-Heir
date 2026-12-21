package entity;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import java.util.Random;

import audio.SFX;
import main.GamePanel;

/**
 * The Withered Tree, a 3-phase Ent boss with melee, stomp, and root attacks.
 * Uses 128×128 sprites rendered at 6× tileSize.
 * Phase 1 = Ent1 (Guardian), Phase 2 = Ent2 (Wrath), Phase 3 = Ent3 (Blight).
 *
 * Attack repertoire:
 *   - Melee Swing: close-range branch strike
 *   - Ground Stomp: AOE shockwave with expanding ring (all phases)
 *   - Root Barrage: roots erupt toward the player (Phase 2+)
 *   - Whirlwind Fury: rapid spinning multi-hit combo (Phase 3 only)
 */
public class BOSS_WitheredTree extends Entity {
    { dyingBlinkTicks = 55; dyingFadeTicks = 25; holdsGround = true; }

    // Phase thresholds (fraction of maxLife remaining)
    private static final float PHASE_2_THRESHOLD = 0.66f;
    private static final float PHASE_3_THRESHOLD = 0.33f;

    // Sprite storage per phase: [phase][direction][frame]
    private final Sprite[][][] phaseWalkFrames  = new Sprite[3][][];
    private final Sprite[][][] phaseIdleFrames  = new Sprite[3][][];
    private final Sprite[][][] phaseAttackFrames = new Sprite[3][][];
    private final Sprite[][][] phaseHurtFrames  = new Sprite[3][][];
    private final Sprite[][][] phaseDeathFrames = new Sprite[3][][];
    private final Sprite[][][] phaseSwingFrames = new Sprite[3][][];

    private int currentPhase = 0;

    private static final int ATK_MELEE       = 0;
    private static final int ATK_STOMP       = 1;
    private static final int ATK_ROOT        = 2;
    private static final int ATK_WHIRLWIND   = 3;
    private static final int ATK_LEAF_BOLT   = 4;
    private static final int ATK_TRIPLE_BOLT = 5;
    private static final int ATK_THORN_RING  = 6;

    private Sprite[][] leafBoltFrames; // [direction][frame]
    private static final int LEAF_BOLT_SPEED = 4;
    private static final int LEAF_BOLT_LIFE  = 120; // frames before disappearing
    private static final int LEAF_BOLT_RANGE = 260; // can fire from this far
    private int leafBoltCooldown = 0;
    private int volley = 0;                      // leaves that fly when the swing lands; 0 for a blow with the branch
    private static final int LEAF_BOLT_COOLDOWN = 40;

    private boolean bossAttacking = false;
    private int attackFrameCounter = 0;
    private int attackFrameIndex = 0;
    private int attackCooldown = 0;
    private static final int ATTACK_HIT_FRAME = 3;
    private boolean attackHitApplied = false;
    private int consecutiveMelees = 0; // track melee count for combo variety

    private boolean stompActive = false;
    private int stompTimer = 0;
    private float stompRingRadius = 0;
    private float stompRingMaxRadius;
    private static final int STOMP_TELEGRAPH_FRAMES = 42;
    private static final int STOMP_EXPAND_FRAMES = 16;
    private boolean stompDamageApplied = false;
    private int stompTelegraphTimer = 0;

    private boolean rootBarrageActive = false;
    private int rootBarrageTimer = 0;
    private int rootBarrageWave = 0;
    private static final int ROOT_WAVE_COUNT = 5;
    private static final int ROOT_WAVE_INTERVAL = 12;
    private static final int ROOT_WINDUP = 14;
    private int[] rootTargetX = new int[ROOT_WAVE_COUNT];
    private int[] rootTargetY = new int[ROOT_WAVE_COUNT];
    private int[] rootEruptTimer = new int[ROOT_WAVE_COUNT];
    private boolean[] rootErupted = new boolean[ROOT_WAVE_COUNT];

    private boolean whirlwindActive = false;
    private int whirlwindTimer = 0;

    private static final int WHIRLWIND_DURATION = 90;
    private static final int WHIRLWIND_HIT_INTERVAL = 15;
    private static final int WHIRLWIND_WINDUP = 26; // it spins up before it can hurt
    private float whirlwindAngle = 0;

    private boolean thornRingActive = false;
    private int thornRingTimer = 0;
    private static final int THORN_RING_WINDUP    = 24; // frames of telegraph before firing
    private static final int THORN_RING_DURATION  = 36; // total frames of the attack
    private static final int THORN_RING_SPEED      = 5;
    private static final int THORN_RING_BOLT_LIFE  = 100;
    private boolean thornRingFired = false;

    private boolean introPlayed = false;
    private int introTimer = 0;
    private static final int INTRO_DURATION = 80;

    private boolean enraged = false;
    private static final float ENRAGE_THRESHOLD = 0.15f;

    private boolean isHurt = false;
    private int hurtTimer = 0;
    private static final int HURT_DURATION = 20;

    private int idleFrameCounter = 0;
    private int idleFrameIndex = 0;
    private boolean isMoving = false;

    // Boss-specific sprite frame size (raw pixel size on the spritesheet)
    private static final int SPRITE_SIZE = 128;
    // Boss render scale: 6× the player tile size
    private static final int BOSS_SCALE = 6;

    private static final int[]   ATTACK_COOLDOWNS = {90, 60, 28};
    private int baseAttack = 4, baseDefense = 1; // one more in each later phase; monsters.json: attack, defense
    private static final int[]   SWING_FRAME_TICKS = {9, 8, 7}; // the branch lands on the fourth picture
    private static final int     WARNING = 11;   // a red glint this long before something lands
    private static final int     ROOT_REACH = 40;
    private static final int[]   PHASE_SPEED      = {1, 2, 3};
    private static final int     ATTACK_RANGE     = 96;
    private static final int     STOMP_RANGE      = 180; // the ring reaches a little further
    private static final double  WHIRLWIND_REACH  = ATTACK_RANGE * 1.3;

    // (Hit flash now tints on the GPU via the batch, no intermediate buffer fields needed.)

    private static final Random rng = new Random();

    private boolean phaseTransitioning = false;
    private int phaseTransitionTimer = 0;
    private static final int PHASE_TRANSITION_DURATION = 50;
    private int pendingPhase = -1;

    private float displayedHpRatio = 1f;
    private float targetHpRatio = 1f;

    private static final String[] PHASE_NAMES = {
        "The Guardian",
        "Wrath Awakened",
        "The Blight"
    };
    private int phaseNameTimer = 0;

    private static final Color PHASE_GREEN  = new Color(50, 180, 50);
    private static final Color PHASE_YELLOW = new Color(220, 180, 30);
    private static final Color PHASE_RED    = new Color(220, 50, 30);
    private static final Color LEAF_PARTICLE = new Color(90, 130, 50);
    private static final Color PHASE2_SPARK = new Color(120, 180, 50);
    private static final Color PHASE3_SPARK = new Color(180, 40, 40);
    private static final Color DANGER = new Color(255, 96, 84), DUST = new Color(206, 172, 118), DUST_DARK = new Color(132, 96, 62);
    private static final Color ROOT_DARK = new Color(38, 24, 18), ROOT_LIGHT = new Color(142, 98, 58);
    private static final Color ROOT_COLOR   = new Color(98, 64, 38);
    private static final Color ROOT_TIP     = new Color(50, 120, 30);
    private static final Color WHIRL_TRAIL  = new Color(100, 160, 60, 150);
    private static final Color THORN_COLOR  = new Color(180, 220, 60, 200);

    public BOSS_WitheredTree(GamePanel gp) {
        super(gp);

        type = TYPE_MONSTER;
        name = "The Withered Tree";
        collision = true;

        maxLife = 180;
        life = maxLife;
        attack = 6;
        defense = 2;
        exp = 4;
        defaultSpeed = 1;
        speed = defaultSpeed;
        walkFrameCount = 6;
        animationFrameInterval = 8;
        aggroRange = 8 * gp.tileSize;
        invincibleDuration = 15;

        stompRingMaxRadius = gp.tileSize * 3f;

        // Solid area at the tree's base (near worldX/worldY anchor).
        // The visual sprite is drawn offset upward, but the collision
        // footprint represents the trunk base where the tree stands.
        solidArea.x = 0;
        solidArea.y = 0;
        solidArea.width  = gp.tileSize;         // 64 at 64px tile
        solidArea.height = gp.tileSize;         // 64 at 64px tile
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        setOctagonHurt(solidArea.width / 2, solidArea.height / 2, solidArea.width / 2);

        attackArea.width  = gp.tileSize * 5 / 4; // 80 at 64px tile
        attackArea.height = gp.tileSize * 5 / 4; // 80 at 64px tile

        loadAllPhaseSprites();
        applyPhase(0);
    }


    private void loadAllPhaseSprites() {
        String[] prefixes = {"Ent1", "Ent2", "Ent3"};
        for (int p = 0; p < 3; p++) {
//            String pre  = prefixes[p];    nu avem neaparat nevoie de asa ceva, dar nu sterg pentru a intelege mai bine
            String base = "/res/bosses/" + prefixes[p];
            // Sheet rows: DOWN(0), RIGHT(1), LEFT(2), UP(3)
            // Game dirs:  DOWN(0), LEFT(1),  RIGHT(2), UP(3)
            // Swap rows 1 & 2 so sprites match direction constants
            phaseWalkFrames[p]   = swapLeftRight(loadSpriteMatrix(base + "/With_shadow/" + prefixes[p] + "_Walk_with_shadow",   SPRITE_SIZE, SPRITE_SIZE));
            phaseIdleFrames[p]   = swapLeftRight(loadSpriteMatrix(base + "/With_shadow/" + prefixes[p] + "_Idle_with_shadow",   SPRITE_SIZE, SPRITE_SIZE));
            phaseAttackFrames[p] = swapLeftRight(loadSpriteMatrix(base + "/With_shadow/" + prefixes[p] + "_Attack_with_shadow", SPRITE_SIZE, SPRITE_SIZE));
            phaseHurtFrames[p]   = swapLeftRight(loadSpriteMatrix(base + "/With_shadow/" + prefixes[p] + "_Hurt_with_shadow",   SPRITE_SIZE, SPRITE_SIZE));
            phaseDeathFrames[p]  = swapLeftRight(loadSpriteMatrix(base + "/With_shadow/" + prefixes[p] + "_Death_with_shadow",  SPRITE_SIZE, SPRITE_SIZE));
           // phaseSwingFrames[p]  = swapLeftRight(loadSpriteMatrix(base + "/Parts/" + prefixes[p] + "_Attack_swing", SPRITE_SIZE, SPRITE_SIZE));
        }

        // Load leaf projectile frames from Ent2's leaves spritesheet
        Sprite[][] leafSheet = swapLeftRight(loadSpriteMatrix("/res/bosses/Ent2/Parts/Ent2_Attack_leaves", SPRITE_SIZE, SPRITE_SIZE));
        // leafSheet is [4 directions][7 frames]; pick a single visible frame per direction for the projectile
        leafBoltFrames = new Sprite[4][2];
        for (int d = 0; d < 4 && d < leafSheet.length; d++) {
            leafBoltFrames[d][0] = leafSheet[d][3]; // mid-animation frame
            leafBoltFrames[d][1] = leafSheet[d][4]; // alternate for animation
        }
    }

    /** Swap rows 1 (LEFT) and 2 (RIGHT) to match game direction constants. */
    private static Sprite[][] swapLeftRight(Sprite[][] matrix) {
        if (matrix.length >= 3) {
            Sprite[] tmp = matrix[1];
            matrix[1] = matrix[2];
            matrix[2] = tmp;
        }
        return matrix;
    }

    /** From monsters.json: how hard it hits and how tough it is in its first phase. */
    public void setBase(int attack, int defense) {
        baseAttack = attack;
        baseDefense = defense;
        this.attack = attack + currentPhase;
        this.defense = defense + currentPhase;
    }

    private int walkSpeed() { return PHASE_SPEED[currentPhase] + (enraged ? 1 : 0); }

    private void applyPhase(int phase) {
        currentPhase = phase;
        walkFrames   = phaseWalkFrames[phase];
        idleFrames   = phaseIdleFrames[phase];
        attackFrames = phaseAttackFrames[phase];
        speed        = walkSpeed();
        defaultSpeed = speed;
        defense      = baseDefense + phase;
        attack       = baseAttack + phase;
    }

    private void checkPhaseTransition() {
        float hpPct = (float) life / maxLife;
        int target = currentPhase;
        if (hpPct <= PHASE_3_THRESHOLD && currentPhase < 2) target = 2;
        else if (hpPct <= PHASE_2_THRESHOLD && currentPhase < 1) target = 1;
        if (target != currentPhase) beginPhaseTransition(target);
    }

    private void beginPhaseTransition(int newPhase) {
        phaseTransitioning = true;
        phaseTransitionTimer = PHASE_TRANSITION_DURATION;
        pendingPhase = newPhase;
        bossAttacking = false;
        stompActive = false;
        rootBarrageActive = false;
        whirlwindActive = false;
        thornRingActive = false;
        attackFrameCounter = 0;
        speed = 0;
        invincible = true; // brief invulnerability during transition
        invincibleCounter = 0;

        // Dramatic screen shake
        gp.screenShake.shakeHeavy();
        gp.stirring.slam(getCenterX(), getCenterY() + gp.tileSize, 7);
        gp.triggerHitstop(8);
        gp.playSE(SFX.HIT_HEAVY, 1.5f, 0.65f);

        // Burst of particles in expanding ring
        int particleCount = (newPhase == 2) ? 32 : 24;
        Color c = (newPhase == 2) ? PHASE3_SPARK : PHASE2_SPARK;
        for (int i = 0; i < particleCount; i++) {
            Particle p = gp.particlePool.get();
            float angle = (float) (i * Math.PI * 2 / particleCount);
            int dx = (int) (Math.cos(angle) * 4);
            int dy = (int) (Math.sin(angle) * 4);
            p.setWithPosition(this, this, c, 8, 4, 30, dx, dy, Particle.STYLE_SPARK);
            gp.particleList.add(p);
        }

        // Show phase name
        phaseNameTimer = 80;
    }

    private void updatePhaseTransition() {
        phaseTransitionTimer--;
        invincible = true;          // until it is over
        invincibleCounter = 0;

        // At midpoint, actually switch phase
        if (phaseTransitionTimer == PHASE_TRANSITION_DURATION / 2) {
            transitionToPhase(pendingPhase);

            // Second wave of particles
            Color c = (pendingPhase == 2) ? PHASE3_SPARK : PHASE2_SPARK;
            for (int i = 0; i < 20; i++) {
                Particle p = gp.particlePool.get();
                int dx = rng.nextInt(7) - 3;
                int dy = rng.nextInt(7) - 3;
                p.setWithPosition(this, this, c, 6, 3, 25, dx, dy, Particle.STYLE_SPARK);
                gp.particleList.add(p);
            }
            gp.screenShake.shakeMedium();
        }

        if (phaseTransitionTimer <= 0) {
            phaseTransitioning = false;
            invincible = false;
            invincibleCounter = 0;
            invincibleDuration = 15;
            attackCooldown = 30; // brief pause before resuming
        }
    }

    private void transitionToPhase(int newPhase) {
        applyPhase(newPhase);
        crowdControlTimer = 30;
        bossAttacking = false;
        attackFrameCounter = 0;
    }


    private int chooseAttack(double dist) {
        // Phase 3: can use all attacks including whirlwind + leaf bolt + thorn ring
        if (currentPhase == 2) {
            // Enraged: frantic, fast attacks only
            if (enraged) {
                if (dist <= ATTACK_RANGE) {
                    return (consecutiveMelees < 2) ? ATK_MELEE : ATK_WHIRLWIND;
                }
                int enrageRoll = rng.nextInt(3);
                if (enrageRoll == 0) return ATK_THORN_RING;
                return rng.nextBoolean() ? ATK_TRIPLE_BOLT : ATK_ROOT;
            }
            int roll = rng.nextInt(100);
            if (dist <= ATTACK_RANGE && consecutiveMelees >= 2) {
                return rng.nextBoolean() ? ATK_STOMP : ATK_WHIRLWIND;
            }
            if (dist <= ATTACK_RANGE) {
                if (roll < 25) return ATK_MELEE;
                if (roll < 38) return ATK_STOMP;
                if (roll < 52) return ATK_WHIRLWIND;
                if (roll < 64) return ATK_TRIPLE_BOLT;
                if (roll < 77) return ATK_LEAF_BOLT;
                if (roll < 89) return ATK_ROOT;
                return ATK_THORN_RING;
            }
            if (dist <= STOMP_RANGE) {
                if (roll < 15) return ATK_STOMP;
                if (roll < 35) return ATK_ROOT;
                if (roll < 55) return ATK_TRIPLE_BOLT;
                if (roll < 75) return ATK_WHIRLWIND;
                return ATK_THORN_RING;
            }
            if (dist <= LEAF_BOLT_RANGE) return rng.nextBoolean() ? ATK_TRIPLE_BOLT : ATK_THORN_RING;
            return ATK_ROOT;
        }

        // Phase 2: melee, stomp, root, leaf bolt, triple bolt
        if (currentPhase == 1) {
            int roll = rng.nextInt(100);
            if (dist <= ATTACK_RANGE) {
                if (consecutiveMelees >= 3) return ATK_STOMP;
                if (roll < 35) return ATK_MELEE;
                if (roll < 55) return ATK_STOMP;
                if (roll < 75) return ATK_LEAF_BOLT;
                return ATK_ROOT;
            }
            if (dist <= STOMP_RANGE) {
                if (roll < 35) return ATK_STOMP;
                if (roll < 60) return ATK_LEAF_BOLT;
                if (roll < 80) return ATK_TRIPLE_BOLT;
                return ATK_ROOT;
            }
            if (dist <= LEAF_BOLT_RANGE) return rng.nextBoolean() ? ATK_LEAF_BOLT : ATK_TRIPLE_BOLT;
            return ATK_ROOT;
        }

        // Phase 1: melee, stomp, and leaf bolt at range
        if (dist <= ATTACK_RANGE) {
            if (consecutiveMelees >= 3) return ATK_STOMP;
            return (rng.nextInt(100) < 70) ? ATK_MELEE : ATK_STOMP;
        }
        if (dist <= STOMP_RANGE) {
            return (rng.nextInt(100) < 60) ? ATK_STOMP : ATK_LEAF_BOLT;
        }
        if (dist <= LEAF_BOLT_RANGE) return ATK_LEAF_BOLT;
        return ATK_MELEE; // will chase toward player
    }

    @Override
    public void setAction() {
        if (bossAttacking || stompActive || rootBarrageActive || whirlwindActive || thornRingActive) return;

        // Boss intro: first time player enters range, dramatic pause
        if (!introPlayed && isPlayerInRange(aggroRange)) {
            introPlayed = true;
            introTimer = INTRO_DURATION;
            hpBarOn = true;
            phaseNameTimer = 80;
            gp.screenShake.shakeLight();
            gp.playSE(SFX.HIT_HEAVY, 1.2f, 0.75f);
            // Leaf burst to announce presence
            for (int i = 0; i < 12; i++) {
                Particle p = gp.particlePool.get();
                int dx = rng.nextInt(5) - 2;
                int dy = -(rng.nextInt(3) + 1);
                p.setWithPosition(this, this, LEAF_PARTICLE, 5, 2, 25, dx, dy, Particle.STYLE_DEFAULT);
                gp.particleList.add(p);
            }
            return;
        }

        if (isPlayerInRange(aggroRange)) {
            // Use visual center for distance so attacks feel right relative to the sprite
            int dx = Math.abs(getCenterX() - gp.player.getCenterX());
            int dy = Math.abs(getVisualCenterY() - gp.player.getCenterY());
            double dist = Math.sqrt((double) dx * dx + (double) dy * dy);

            if (attackCooldown <= 0) {
                int atkType = chooseAttack(dist);
                if (atkType == ATK_MELEE && dist <= ATTACK_RANGE) {
                    consecutiveMelees++;
                    startAttack();
                } else if (atkType == ATK_STOMP && dist <= STOMP_RANGE) {
                    consecutiveMelees = 0;
                    startStomp();
                } else if (atkType == ATK_ROOT) {
                    consecutiveMelees = 0;
                    startRootBarrage();
                } else if (atkType == ATK_WHIRLWIND && dist <= STOMP_RANGE) {
                    consecutiveMelees = 0;
                    startWhirlwind();
                } else if (atkType == ATK_THORN_RING) {
                    consecutiveMelees = 0;
                    startThornRing();
                } else if (atkType == ATK_LEAF_BOLT && leafBoltCooldown <= 0) {
                    consecutiveMelees = 0;
                    fireLeafBolt();
                } else if (atkType == ATK_TRIPLE_BOLT && leafBoltCooldown <= 0) {
                    consecutiveMelees = 0;
                    fireTripleBolt();
                } else {
                    // Chase toward player
                    chasePlayer();
                }
            } else {
                chasePlayer();
            }
        } else {
            onPath = false;
            isMoving = false;
            actionLockCounter++;
            if (actionLockCounter >= 120) {
                direction = rng.nextInt(4);
                actionLockCounter = 0;
            }
        }
    }

    private void chasePlayer() {
        onPath = true;
        isMoving = true;
        int goalCol = gp.player.getTileCol();
        int goalRow = gp.player.getTileRow();
        searchPath(goalCol, goalRow);
    }

    private void startAttack() {
        volley = 0;
        bossAttacking = true;
        attackFrameCounter = 0;
        attackFrameIndex = 0;
        attackHitApplied = false;
        speed = 0;
        isMoving = false;
        faceBossTowardPlayer();
    }


    @Override
    public void update() {
        // Phase transition drama
        if (phaseTransitioning) {
            updatePhaseTransition();
            tickInvincibleAndFlash();
            return;
        }

        // Boss intro freeze
        if (introTimer > 0) {
            introTimer--;
            tickInvincibleAndFlash();
            return;
        }

        // Crowd control
        if (crowdControlTimer > 0) {
            crowdControlTimer--;
            tickInvincibleAndFlash();
            return;
        }
        // Knockback: shared burst-then-decay physics (see Entity.tickKnockback()).
        if (tickKnockback()) return;

        if (attackCooldown > 0) attackCooldown--;
        if (leafBoltCooldown > 0) leafBoltCooldown--;
        if (spent > 0) spent--;
        if (isHurt) { hurtTimer--; if (hurtTimer <= 0) isHurt = false; }

        // Smooth HP bar
        targetHpRatio = Math.max(0f, (float) life / maxLife);
        if (displayedHpRatio > targetHpRatio) {
            displayedHpRatio -= 0.005f;
            if (displayedHpRatio < targetHpRatio) displayedHpRatio = targetHpRatio;
        }

        // Phase name fade
        if (phaseNameTimer > 0) {
            phaseNameTimer--;
        }

        checkPhaseTransition();

        // Enrage at ≤15% HP
        if (!enraged && !dying && (float) life / maxLife <= ENRAGE_THRESHOLD) {
            enraged = true;
            speed = walkSpeed();
            defaultSpeed = speed;
            invincibleDuration = 8;
            gp.screenShake.shakeHeavy();
            gp.stirring.slam(getCenterX(), getCenterY() + gp.tileSize, 7);
            gp.playSE(SFX.HIT_HEAVY, 1.5f, 0.6f);
            for (int i = 0; i < 30; i++) {
                Particle ep = gp.particlePool.get();
                float angle = (float)(i * Math.PI * 2 / 30);
                int edx = (int)(Math.cos(angle) * 5);
                int edy = (int)(Math.sin(angle) * 5);
                ep.setWithPosition(this, this, PHASE3_SPARK, 7, 4, 35, edx, edy, Particle.STYLE_SPARK);
                gp.particleList.add(ep);
            }
            gp.ui.addMessage("The Withered Tree ENRAGES!", new Color(220, 50, 30));
            phaseNameTimer = 100;
        }

        // Phase 3: ambient rage particles
        if (currentPhase == 2 && !dying) {
            if (rng.nextInt(6) == 0) {
                Particle p = gp.particlePool.get();
                int dx = rng.nextInt(3) - 1;
                int dy = -(rng.nextInt(2) + 1);
                p.setWithPosition(this, this, PHASE3_SPARK, 4, 2, 18, dx, dy, Particle.STYLE_SPARK);
                gp.particleList.add(p);
            }
        }

        // Update active special attacks
        if (stompActive) {
            updateStomp();
            tickInvincibleAndFlash();
            return;
        }
        if (rootBarrageActive) {
            updateRootBarrage();
            tickInvincibleAndFlash();
            return;
        }
        if (whirlwindActive) {
            updateWhirlwind();
            tickInvincibleAndFlash();
            return;
        }
        if (thornRingActive) {
            updateThornRing();
            tickInvincibleAndFlash();
            return;
        }

        if (bossAttacking) {
            updateAttack();
        } else {
            int prevX = worldX, prevY = worldY;
            setAction();
            checkCollision();
            if (!collisionOn && !onPath) {
                switch (direction) {
                    case DIR_UP    -> worldY -= speed;
                    case DIR_DOWN  -> worldY += speed;
                    case DIR_LEFT  -> worldX -= speed;
                    case DIR_RIGHT -> worldX += speed;
                }
            }
            isMoving = (worldX != prevX || worldY != prevY);

            if (isMoving) {
                spriteCounter++;
                if (spriteCounter > animationFrameInterval) {
                    spriteNum++;
                    if (spriteNum > walkFrameCount) spriteNum = 1;
                    spriteCounter = 0;
                }
                // Walking leaf particles
                if (rng.nextInt(8) == 0) {
                    Particle p = gp.particlePool.get();
                    p.setWithPosition(this, this, LEAF_PARTICLE, 3, 1, 15,
                            rng.nextInt(3) - 1, -1, Particle.STYLE_DEFAULT);
                    gp.particleList.add(p);
                }
            } else {
                idleFrameCounter++;
                if (idleFrameCounter > 12) {
                    idleFrameIndex++;
                    if (idleFrames != null && direction >= 0 && direction < idleFrames.length
                            && idleFrames[direction] != null
                            && idleFrameIndex >= idleFrames[direction].length) {
                        idleFrameIndex = 0;
                    }
                    idleFrameCounter = 0;
                }
            }
        }

        tickInvincibleAndFlash();
    }

    private void tickInvincibleAndFlash() {
        if (invincible) {
            invincibleCounter++;
            if (invincibleCounter > invincibleDuration) {
                invincible = false;
                invincibleCounter = 0;
            }
        }
        if (hitFlashCounter > 0) hitFlashCounter--;
    }


    private void updateAttack() {
        attackFrameCounter++;
        int framesPerSprite = SWING_FRAME_TICKS[currentPhase];
        if (attackFrameCounter == ATTACK_HIT_FRAME * framesPerSprite - WARNING) gp.player.warnOf(this);
        int newIndex = attackFrameCounter / framesPerSprite;
        int maxFrames = safeLen(phaseAttackFrames[currentPhase], direction, 7);

        if (newIndex >= maxFrames) {
            bossAttacking = false;
            speed = walkSpeed();
            attackCooldown = ATTACK_COOLDOWNS[currentPhase];
            return;
        }
        attackFrameIndex = newIndex;

        if (attackFrameIndex == ATTACK_HIT_FRAME && !attackHitApplied) {
            attackHitApplied = true;
            spawnSwingParticle();
            if (volley > 0) throwLeaves();
            else if (playerWithin(ATTACK_RANGE)) strike(0);
        }
    }

    private void spawnSwingParticle() {
        BossSwingEffect swing = new BossSwingEffect(
                gp, this, phaseSwingFrames[currentPhase], direction, attackFrameIndex);
        gp.particleList.add(swing);
    }

    // ── Hurting the player ───────────────────────────────────────────────────

    private static final int ROOT_WARNING = 30;
    private static final int ROOT_RISES = 8;    // ticks from breaking the ground to hurting
    private int spent; // ticks in which nothing it does can hurt: the player slipped away at the last moment

    private double distanceToPlayer() {
        return Math.hypot(getCenterX() - gp.player.getCenterX(), getCenterY() - gp.player.getCenterY());
    }

    private boolean playerWithin(double distance) { return distanceToPlayer() <= distance; }

    private boolean strike(int extra) {
        if (gp.player.invincible || spent > 0) return false;
        gp.player.hurtBy(this, attack + extra);
        return true;
    }

    @Override
    public void wasDodged() { spent = 30; }

    @Override
    public boolean hurtsByTouch() { return false; }

    @Override
    public boolean strikesSoon(int ticks) {
        if (spent > 0 || phaseTransitioning || introTimer > 0 || dying) return false;
        if (stompActive) {
            int last = stompTimer + ticks - stompTelegraphTimer;
            for (int t = stompTimer + 1; t <= last && !stompDamageApplied; t++) if (ringTouchesPlayer(t)) return true;
            return false;
        }
        if (rootBarrageActive) {
            for (int i = 0; i < ROOT_WAVE_COUNT; i++) if (!rootErupted[i] && rootLandsIn(i) <= ticks && rootTouchesPlayer(i)) return true;
            return false;
        }
        if (whirlwindActive) {
            int next = whirlwindTimer < WHIRLWIND_HIT_INTERVAL ? WHIRLWIND_HIT_INTERVAL - whirlwindTimer
                     : WHIRLWIND_HIT_INTERVAL - whirlwindTimer % WHIRLWIND_HIT_INTERVAL;
            return next <= ticks && playerWithin(WHIRLWIND_REACH);
        }
        return bossAttacking && !thornRingActive && volley == 0 && !attackHitApplied
                && ATTACK_HIT_FRAME * SWING_FRAME_TICKS[currentPhase] - attackFrameCounter <= ticks && playerWithin(ATTACK_RANGE);
    }

    private float ringAt(int tick) { return stompRingMaxRadius * Math.min(1f, tick / (float) STOMP_EXPAND_FRAMES); }

    /** The wave of earth is a tile wide, behind the ring that is drawn. */
    private boolean ringTouchesPlayer(int tick) {
        if (tick < 1 || tick > STOMP_EXPAND_FRAMES) return false;
        double d = distanceToPlayer();
        return d <= ringAt(tick) && d >= ringAt(tick) - gp.tileSize;
    }

    private int rootLandsIn(int i) {
        return rootEruptTimer[i] > 0 ? ROOT_RISES - rootEruptTimer[i] : (i + 1) * ROOT_WAVE_INTERVAL + ROOT_RISES - 2 - rootBarrageTimer;
    }

    private boolean rootTouchesPlayer(int i) {
        return Math.hypot(rootTargetX[i] - gp.player.getCenterX(), rootTargetY[i] - gp.player.getCenterY()) < ROOT_REACH;
    }


    private void startStomp() {
        faceBossTowardPlayer();
        stompActive = true;
        stompTimer = 0;
        stompTelegraphTimer = STOMP_TELEGRAPH_FRAMES;
        stompDamageApplied = false;
        stompRingRadius = 0;
        speed = 0;
        isMoving = false;
        bossAttacking = true; // use attack animation
        attackFrameCounter = 0;
        attackFrameIndex = 0;
        attackHitApplied = false;
    }

    private void updateStomp() {
        if (stompTelegraphTimer > 0) {
            // Telegraph: boss raises up, warning ring pulses
            stompTelegraphTimer--;
            if (stompTelegraphTimer == WARNING) gp.player.warnOf(this);
            // Slight screen tremble during windup
            if (stompTelegraphTimer % 6 == 0) {
                gp.screenShake.shake(1.5f, 4);
            }
            // Update attack animation during telegraph
            attackFrameCounter++;
            attackFrameIndex = Math.min(attackFrameCounter / 14, ATTACK_HIT_FRAME - 1);
            return;
        }

        stompTimer++;

        // Impact frame
        if (stompTimer == 1) {
            gp.screenShake.shakeHeavy();
            gp.stirring.slam(getCenterX(), getCenterY() + gp.tileSize, 6);
            gp.triggerHitstop(5);
            gp.playSE(SFX.HIT_HEAVY, 1.6f, 0.6f);
            attackFrameIndex = ATTACK_HIT_FRAME;
            spawnSwingParticle();

            // Ground debris particles
            for (int i = 0; i < 20; i++) {
                Particle p = gp.particlePool.get();
                float angle = (float)(rng.nextDouble() * Math.PI * 2);
                int spd = rng.nextInt(3) + 2;
                int dx = (int)(Math.cos(angle) * spd);
                int dy = (int)(Math.sin(angle) * spd);
                Color debrisColor = rng.nextBoolean() ? ROOT_COLOR : LEAF_PARTICLE;
                p.setWithPosition(this, this, debrisColor, rng.nextInt(4) + 3, 3, 22, dx, dy, Particle.STYLE_HIT);
                gp.particleList.add(p);
            }
        }

        // Expanding shockwave ring
        if (stompTimer <= STOMP_EXPAND_FRAMES) {
            stompRingRadius = ringAt(stompTimer);
            if (!stompDamageApplied && ringTouchesPlayer(stompTimer)) stompDamageApplied = strike(1);
        }

        if (stompTimer >= STOMP_EXPAND_FRAMES + 10) {
            stompActive = false;
            bossAttacking = false;
            speed = walkSpeed();
            attackCooldown = ATTACK_COOLDOWNS[currentPhase] + 20;
        }
    }


    private void startRootBarrage() {
        faceBossTowardPlayer();
        rootBarrageActive = true;
        rootBarrageTimer = -ROOT_WINDUP;
        rootBarrageWave = 0;
        speed = 0;
        isMoving = false;
        bossAttacking = true;
        attackFrameCounter = 0;
        attackFrameIndex = 0;
        attackHitApplied = false;

        // Pre-calculate root target positions leading toward the player
        int bx = getCenterX();
        int by = getCenterY();
        int px = gp.player.getCenterX();
        int py = gp.player.getCenterY();
        for (int i = 0; i < ROOT_WAVE_COUNT; i++) {
            float t = (i + 1f) / ROOT_WAVE_COUNT;
            rootTargetX[i] = (int)(bx + (px - bx) * t) + rng.nextInt(gp.tileSize) - gp.tileSize / 2;
            rootTargetY[i] = (int)(by + (py - by) * t) + rng.nextInt(gp.tileSize) - gp.tileSize / 2;
            rootEruptTimer[i] = 0;
            rootErupted[i] = false;
        }

        gp.playSE(SFX.WEAPON_SWING);
    }

    private void updateRootBarrage() {
        rootBarrageTimer++;

        // Update attack animation
        attackFrameCounter++;
        attackFrameIndex = Math.min(attackFrameCounter / 8,
                safeLen(phaseAttackFrames[currentPhase], direction, 7) - 1);

        // Spawn roots at intervals
        if (rootBarrageWave < ROOT_WAVE_COUNT
                && rootBarrageTimer >= (rootBarrageWave + 1) * ROOT_WAVE_INTERVAL) {
            rootEruptTimer[rootBarrageWave] = 1;
            gp.screenShake.shake(2f, 5);
            rootBarrageWave++;
        }

        // Update each root eruption
        for (int i = 0; i < ROOT_WAVE_COUNT; i++) {
            if (rootEruptTimer[i] > 0) {
                rootEruptTimer[i]++;

                // Damage check at eruption moment
                if (rootEruptTimer[i] == ROOT_RISES && !rootErupted[i]) {
                    rootErupted[i] = true;
                    if (rootTouchesPlayer(i)) strike(0);

                    // Root burst particles
                    for (int j = 0; j < 6; j++) {
                        Particle p = gp.particlePool.get();
                        p.setWithPosition(this, this, ROOT_TIP, 4, 2, 15,
                                rng.nextInt(3) - 1, -(rng.nextInt(3) + 1), Particle.STYLE_HIT);
                        p.worldX = rootTargetX[i];
                        p.worldY = rootTargetY[i];
                        gp.particleList.add(p);
                    }
                }
            }
        }

        // End after all roots have erupted and animation finishes
        if (rootBarrageWave >= ROOT_WAVE_COUNT
                && rootBarrageTimer > ROOT_WAVE_COUNT * ROOT_WAVE_INTERVAL + 30) {
            rootBarrageActive = false;
            bossAttacking = false;
            speed = walkSpeed();
            attackCooldown = ATTACK_COOLDOWNS[currentPhase] + 10;
        }
    }


    private void startWhirlwind() {
        faceBossTowardPlayer();
        whirlwindActive = true;
        whirlwindTimer = -WHIRLWIND_WINDUP;
        whirlwindAngle = 0;
        speed = walkSpeed() + 1; // faster during whirlwind
        isMoving = true;
        bossAttacking = true;
        attackFrameCounter = 0;
        attackFrameIndex = 0;

        gp.playSE(SFX.WEAPON_SWING);
        gp.screenShake.shakeLight();
    }

    private void updateWhirlwind() {
        whirlwindTimer++;
        if (whirlwindTimer == WHIRLWIND_HIT_INTERVAL - WARNING) gp.player.warnOf(this);
        whirlwindAngle += 0.3f;

        // Rapidly cycle through attack frames for spinning effect
        attackFrameCounter++;
        int totalFrames = safeLen(phaseAttackFrames[currentPhase], direction, 7);
        attackFrameIndex = (attackFrameCounter / 3) % totalFrames;

        // Chase the player while spinning
        if (whirlwindTimer > 0) {
            directChase(gp.player.getTileCol(), gp.player.getTileRow());
            checkCollision();
        }

        // Cycle directions for visual spinning
        direction = Math.floorMod(whirlwindTimer / (whirlwindTimer < 0 ? 7 : 4), 4);

        // Periodic damage pulses
        if (whirlwindTimer > 0 && whirlwindTimer % WHIRLWIND_HIT_INTERVAL == 0) {
            if (playerWithin(WHIRLWIND_REACH)) strike(0);

            // Swing trail particles
            spawnSwingParticle();
        }

        // Whirlwind trail particles each frame
        if (whirlwindTimer % 3 == 0) {
            Particle p = gp.particlePool.get();
            float a = whirlwindAngle + rng.nextFloat();
            int pdx = (int)(Math.cos(a) * 3);
            int pdy = (int)(Math.sin(a) * 3);
            p.setWithPosition(this, this, WHIRL_TRAIL, 5, 2, 12, pdx, pdy, Particle.STYLE_TRAIL);
            gp.particleList.add(p);
        }

        if (whirlwindTimer >= WHIRLWIND_DURATION) {
            whirlwindActive = false;
            bossAttacking = false;
            speed = walkSpeed();
            // Dizzy pause after whirlwind
            attackCooldown = ATTACK_COOLDOWNS[currentPhase] + 40;
            crowdControlTimer = 20; // brief stun after spinning
        }
    }


    private void startThornRing() {
        faceBossTowardPlayer();
        thornRingActive = true;
        thornRingTimer = 0;
        thornRingFired = false;
        speed = 0;
        isMoving = false;
        bossAttacking = true;
        attackFrameCounter = 0;
        attackFrameIndex = 0;
        attackHitApplied = false;

        gp.playSE(SFX.WEAPON_SWING);
        gp.screenShake.shakeLight();
    }

    private void updateThornRing() {
        thornRingTimer++;
        if (thornRingTimer == THORN_RING_WINDUP - WARNING) gp.player.warnOf(this);

        // Update attack animation during windup
        attackFrameCounter++;
        int totalFrames = safeLen(phaseAttackFrames[currentPhase], direction, 7);
        attackFrameIndex = Math.min(attackFrameCounter / 5, totalFrames - 1);

        // Pulse particles during windup
        if (thornRingTimer < THORN_RING_WINDUP && thornRingTimer % 4 == 0) {
            for (int i = 0; i < 4; i++) {
                Particle pw = gp.particlePool.get();
                float angle = (float)(i * Math.PI / 2 + thornRingTimer * 0.05);
                int pdx = (int)(Math.cos(angle) * 2);
                int pdy = (int)(Math.sin(angle) * 2);
                pw.setWithPosition(this, this, THORN_COLOR, 4, 2, 14, pdx, pdy, Particle.STYLE_SPARK);
                gp.particleList.add(pw);
            }
        }

        // Fire at windup completion
        if (thornRingTimer == THORN_RING_WINDUP && !thornRingFired) {
            thornRingFired = true;
            gp.screenShake.shakeMedium();
            gp.stirring.slam(getCenterX(), getCenterY() + gp.tileSize, 5);
            gp.triggerHitstop(4);
            spawnSwingParticle();

            // Determine how many directions to fire: 8 if enraged, 4 otherwise
            int[] dirs;
            if (enraged) {
                dirs = new int[]{DIR_UP, DIR_DOWN, DIR_LEFT, DIR_RIGHT,
                                 rotateCW(DIR_UP), rotateCW(DIR_DOWN),
                                 rotateCW(DIR_LEFT), rotateCW(DIR_RIGHT)};
            } else {
                dirs = new int[]{DIR_UP, DIR_DOWN, DIR_LEFT, DIR_RIGHT};
            }

            for (int d : dirs) {
                Projectile bolt = gp.projectilePool.get();
                bolt.name = "Thorn";
                bolt.speed = THORN_RING_SPEED;
                bolt.maxLife = THORN_RING_BOLT_LIFE;
                bolt.attack = attack;
                bolt.alive = true;
                bolt.user = this;
                bolt.solidArea.x      = gp.tileSize * 20 / 64; // 20 at 64px
                bolt.solidArea.y      = gp.tileSize * 20 / 64;
                bolt.solidArea.width  = gp.tileSize * 24 / 64; // 24 at 64px
                bolt.solidArea.height = gp.tileSize * 24 / 64;
                bolt.solidAreaDefaultX = bolt.solidArea.x;
                bolt.solidAreaDefaultY = bolt.solidArea.y;
                // Reuse leaf bolt frames as stand-in visuals
                bolt.walkFrames = leafBoltFrames;
                bolt.set(getCenterX() - gp.tileSize / 2, getVisualCenterY() - gp.tileSize / 2,
                         d, true, this);
                gp.projectilesList.add(bolt);
            }

            // Burst of thorn particles
            for (int i = 0; i < 20; i++) {
                Particle p = gp.particlePool.get();
                float angle = (float)(i * Math.PI * 2 / 20);
                int pdx = (int)(Math.cos(angle) * (rng.nextInt(3) + 3));
                int pdy = (int)(Math.sin(angle) * (rng.nextInt(3) + 3));
                p.setWithPosition(this, this, THORN_COLOR, rng.nextInt(3) + 3, 2, 20,
                        pdx, pdy, Particle.STYLE_SPARK);
                gp.particleList.add(p);
            }
        }

        if (thornRingTimer >= THORN_RING_DURATION) {
            thornRingActive = false;
            bossAttacking = false;
            speed = walkSpeed();
            attackCooldown = ATTACK_COOLDOWNS[currentPhase] + 30;
        }
    }


    private void fireLeafBolt()   { startVolley(1, LEAF_BOLT_COOLDOWN); }
    private void fireTripleBolt() { startVolley(3, LEAF_BOLT_COOLDOWN + 20); }

    private void startVolley(int leaves, int cooldown) {
        startAttack();
        volley = leaves;
        leafBoltCooldown = cooldown;
    }

    private void throwLeaves() {
        int[] dirs = volley == 1 ? new int[] { direction } : new int[] { direction, rotateCW(direction), rotateCCW(direction) };
        for (int d : dirs) {
            Projectile bolt = gp.projectilePool.get();
            bolt.name = "Leaf Bolt";
            bolt.speed = LEAF_BOLT_SPEED + currentPhase; // faster in later phases
            bolt.maxLife = LEAF_BOLT_LIFE;
            bolt.attack = Math.max(1, attack - 1);
            bolt.alive = true;
            bolt.user = this;
            bolt.solidArea.x      = gp.tileSize * 24 / 64; // 24 at 64px
            bolt.solidArea.y      = gp.tileSize * 24 / 64;
            bolt.solidArea.width  = gp.tileSize / 4;        // 16 at 64px
            bolt.solidArea.height = gp.tileSize / 4;
            bolt.solidAreaDefaultX = bolt.solidArea.x;
            bolt.solidAreaDefaultY = bolt.solidArea.y;
            bolt.walkFrames = leafBoltFrames;
            // From the tree's body, not its feet
            bolt.set(getCenterX() - gp.tileSize / 2, getVisualCenterY() - gp.tileSize / 2, d, true, this);
            gp.projectilesList.add(bolt);
        }
        gp.playSE(SFX.WEAPON_SWING);

        for (int i = 0; i < 4 + 2 * dirs.length; i++) {
            Particle p = gp.particlePool.get();
            p.setWithPosition(this, this, LEAF_PARTICLE, 4, 2, 16, rng.nextInt(5) - 2, rng.nextInt(5) - 2, Particle.STYLE_DEFAULT);
            gp.particleList.add(p);
        }
    }

    private static int rotateCW(int dir) {
        return switch (dir) {
            case DIR_UP    -> DIR_RIGHT;
            case DIR_RIGHT -> DIR_DOWN;
            case DIR_DOWN  -> DIR_LEFT;
            case DIR_LEFT  -> DIR_UP;
            default        -> dir;
        };
    }

    private static int rotateCCW(int dir) {
        return switch (dir) {
            case DIR_UP    -> DIR_LEFT;
            case DIR_LEFT  -> DIR_DOWN;
            case DIR_DOWN  -> DIR_RIGHT;
            case DIR_RIGHT -> DIR_UP;
            default        -> dir;
        };
    }

    private void faceBossTowardPlayer() {
        int dx = gp.player.worldX - worldX;
        int dy = gp.player.worldY - worldY;
        if (Math.abs(dx) >= Math.abs(dy)) {
            direction = dx >= 0 ? DIR_RIGHT : DIR_LEFT;
        } else {
            direction = dy >= 0 ? DIR_DOWN : DIR_UP;
        }
    }


    @Override
    public void damageReaction() {
        isHurt = true;
        hurtTimer = HURT_DURATION;
        onPath = true;
        actionLockCounter = 0;
    }


    @Override
    public Color getParticleColor() { return LEAF_PARTICLE; }
    @Override
    public int getParticleSize()    { return 5; }
    @Override
    public int getParticleSpeed()   { return 2; }
    @Override
    public int getParticleMaxLife() { return 16; }
    @Override
    public int getParticleStyle()   { return Particle.STYLE_HIT; }


    /**
     * Override collision check to prevent the boss from dealing contact damage.
     * Boss only damages the player through performBossAttack() during its
     * attack animation. This also prevents directChase/followWaypoints from
     * applying accidental contact damage.
     */
    @Override
    public void checkCollision() {
        checkCollisionNoDamage();
    }

    private void checkCollisionNoDamage() {
        collisionOn = false;
        gp.cChecker.checkTile(this);
        gp.cChecker.checkObject(this, false);
        gp.cChecker.checkEntity(this, gp.npc);
        gp.cChecker.checkEntity(this, gp.monster);
        gp.cChecker.checkEntity(this, gp.iTile);
        gp.cChecker.checkPlayer(this); // detect collision but skip damage
    }

    // Visual center: with centered sprite drawing, visual center matches hitbox center.
    private int getVisualCenterY() {
        return getCenterY();
    }


    @Override
    public void draw(GdxRenderer g2) {
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;
        int drawSize = gp.tileSize * BOSS_SCALE;

        // Hitbox center in screen space, sprite is centered on this point
        int bossCX = screenX + solidArea.x + solidArea.width / 2;
        int bossCY = screenY + solidArea.y + solidArea.height / 2;

        // Viewport culling (wider margin for boss)
        if (worldX + drawSize < gp.getCamWorldX() - gp.player.screenX - gp.tileSize * 4
                || worldX - gp.tileSize * 4 > gp.getCamWorldX() + gp.player.screenX + gp.screenWidth
                || worldY + drawSize < gp.getCamWorldY() - gp.player.screenY - gp.tileSize * 4
                || worldY - gp.tileSize * 4 > gp.getCamWorldY() + gp.player.screenY + gp.screenHeight) {
            return;
        }

        drawGroundMarks(g2, bossCX, bossCY);

        Sprite currentSprite = getCurrentSprite();

        int drawW = drawSize;
        int drawH = drawSize;

        if (dying) {
            drawDeathSequence(g2, screenX, screenY, drawSize);
            return;
        }

        if (currentSprite != null) {
            int drawX = bossCX - drawW / 2;
            int drawY = bossCY - drawH / 2;
            g2.drawImage(currentSprite, drawX, drawY, drawW, drawH);
        }

        // Hit flash overlay, GPU-native white silhouette tint (no intermediate buffer).
        if (hitFlashCounter > 0 && currentSprite != null) {
            float flashAlpha = Math.min(1f, hitFlashCounter / 6f * 0.8f);
            int drawX = bossCX - drawSize / 2;
            int drawY = bossCY - drawSize / 2;
            g2.drawImageFlash(currentSprite, drawX, drawY, drawSize, drawSize, flashAlpha);
        }

        changeAlpha(g2, 1f);
    }


    private void drawGroundMarks(GdxRenderer g2, int cx, int cy) {
        int px = Math.max(1, (int) Math.round(gp.scale));
        cx = Math.floorDiv(cx, px) * px;
        cy = Math.floorDiv(cy, px) * px;
        if (stompActive && stompTelegraphTimer > 0) {
            GroundMarks.area(g2, cx, cy, (int) stompRingMaxRadius / px, 1f - stompTelegraphTimer / (float) STOMP_TELEGRAPH_FRAMES, px, DANGER);
        } else if (stompActive && stompTimer <= STOMP_EXPAND_FRAMES + 6) {
            int r = (int) stompRingRadius / px, late = stompTimer > STOMP_EXPAND_FRAMES ? 3 : 0;
            GroundMarks.ring(g2, cx, cy, r, 3, late, px, DUST);
            GroundMarks.ring(g2, cx, cy, r - 3, 4, late > 0 ? 4 : 2, px, DUST_DARK);
            GroundMarks.ring(g2, cx, cy, r - 10, 5, 4, px, DUST_DARK);
        }
        if (rootBarrageActive) {
            int dx = gp.player.screenX - gp.getCamWorldX(), dy = gp.player.screenY - gp.getCamWorldY();
            for (int i = 0; i < ROOT_WAVE_COUNT; i++) {
                int x = Math.floorDiv(rootTargetX[i] + dx, px) * px, y = Math.floorDiv(rootTargetY[i] + dy, px) * px, t = rootEruptTimer[i];
                if (!rootErupted[i] && rootLandsIn(i) < ROOT_WARNING) GroundMarks.area(g2, x, y, ROOT_REACH / px, 1f - rootLandsIn(i) / (float) ROOT_WARNING, px, DANGER);
                if (t > 0 && t < 30) GroundMarks.root(g2, x, y + 6 * px, 44, t < 20 ? Math.min(1f, t / 9f) : (30 - t) / 10f, px, ROOT_DARK, ROOT_COLOR, ROOT_LIGHT, ROOT_TIP);
            }
        }
        if (whirlwindActive) {
            int r = (int) WHIRLWIND_REACH / px;
            if (whirlwindTimer < 0) {
                GroundMarks.area(g2, cx, cy, r, 1f + whirlwindTimer / (float) WHIRLWIND_WINDUP, px, DANGER);
            } else {
                GroundMarks.ring(g2, cx, cy, r, 2, 0, px, LEAF_PARTICLE);
                for (int i = 0; i < 4; i++) GroundMarks.ring(g2, cx, cy, r - 6 - (whirlwindTimer + i * 9) % 36, 1, 3, px, WHIRL_TRAIL);
            }
        }
        if (thornRingActive && !thornRingFired) {
            float part = thornRingTimer / (float) THORN_RING_WINDUP;
            GroundMarks.ring(g2, cx, cy, Math.round(70 - 50 * part), 2, 2, px, THORN_COLOR); // drawn in, then thrown out
            GroundMarks.ring(g2, cx, cy, Math.round(84 - 50 * part), 1, 3, px, THORN_COLOR);
        }
    }

    private int deathDrawn = -1;

    private void drawDeathSequence(GdxRenderer g2, int screenX, int screenY, int drawSize) {
        int px = Math.max(1, (int) Math.round(gp.scale));
        // Shivers, by whole pixels, while it falls apart.
        if (dyingCounter < 45) {
            int by = dyingCounter < 25 ? 2 : 1;
            screenX += (dyingCounter / 2 % 2 == 0 ? by : -by) * px;
        }
        boolean steps = dyingCounter != deathDrawn;
        deathDrawn = dyingCounter;
        if (steps && dyingCounter % 3 == 0 && dyingCounter < dyingBlinkTicks) {
            for (int i = 0; i < (dyingCounter < 30 ? 1 : 4); i++) {
                Particle p = gp.particlePool.get();
                Color c = dyingCounter >= 30 && rng.nextInt(3) == 0 ? PHASE3_SPARK : rng.nextBoolean() ? LEAF_PARTICLE : ROOT_COLOR;
                p.setWithPosition(this, this, c, rng.nextInt(4) + 3, 3, 24, rng.nextInt(7) - 3, rng.nextInt(5) - 3, Particle.STYLE_HIT);
                gp.particleList.add(p);
            }
        }
        if (steps && dyingCounter == 30) gp.screenShake.shakeHeavy();
        if (steps && dyingCounter == 42) gp.screenShake.shakeMedium();

        dyingAnimation(g2);

        Sprite currentSprite = getCurrentSprite();
        if (currentSprite != null) {
            int drawX = screenX + solidArea.x + solidArea.width / 2 - drawSize / 2;
            int drawY = screenY + solidArea.y + solidArea.height / 2 - drawSize / 2;
            g2.drawImage(currentSprite, drawX, drawY, drawSize, drawSize);
        }
        changeAlpha(g2, 1f);
    }

    @Override
    protected boolean playsDeath() { return true; }

    @Override
    public void dyingAnimation(GdxRenderer g2) {
        boolean wasAlive = alive;
        super.dyingAnimation(g2);
        if (wasAlive && !alive) {
            // Boss defeated, advance quest and story flags before map transition.
            gp.boss1Defeated = true;
            gp.storyAct = Math.max(gp.storyAct, 1);
            if (gp.questManager != null) gp.questManager.progress("defeat_hollow_king", 1);
            // Transition to Shattered Lake at the Coming_from_boss1 spawn point
            gp.mapManager.nextSpawnId = "Coming_from_boss1";
            gp.mapManager.startTransition("shattered_lake", -1, -1);
        }
    }

    private Sprite getCurrentSprite() {
        if (dying) {
            int deathFrame = Math.min(dyingCounter / 9, 5);
            return safeFrameWithFallback(phaseDeathFrames[currentPhase], direction, deathFrame);
        }
        if (bossAttacking) {
            return safeFrameWithFallback(phaseAttackFrames[currentPhase], direction, attackFrameIndex);
        }
        if (isHurt) {
            int hurtFrame = Math.min((HURT_DURATION - hurtTimer) / 5, 3);
            return safeFrameWithFallback(phaseHurtFrames[currentPhase], direction, hurtFrame);
        }
        if (isMoving) {
            Sprite walk = getWalkFrameImage(direction, spriteNum);
            if (walk == null) walk = getWalkFrameImage(DIR_DOWN, spriteNum);
            if (walk == null) walk = safeFrameWithFallback(idleFrames, direction, 0);
            return walk;
        }
        // Idle
        Sprite idle = safeFrame(idleFrames, direction, idleFrameIndex);
        if (idle == null) idle = safeFrame(idleFrames, DIR_DOWN, idleFrameIndex);
        if (idle == null) idle = getWalkFrameImage(direction, 1);
        if (idle == null) idle = getWalkFrameImage(DIR_DOWN, 1);
        return idle;
    }

    /** safeFrame with automatic fallback to DIR_DOWN if the requested direction row doesn't exist. */
    private static Sprite safeFrameWithFallback(Sprite[][] frames, int dir, int frame) {
        Sprite img = safeFrame(frames, dir, frame);
        if (img == null) img = safeFrame(frames, DIR_DOWN, frame);
        if (img == null) img = safeFrame(frames, DIR_DOWN, 0);
        return img;
    }

    @Override
    public void drawBossHPBar(GdxRenderer g2) {
        Color bar = currentPhase == 0 ? PHASE_GREEN : currentPhase == 1 ? PHASE_YELLOW : PHASE_RED;
        String says = phaseNameTimer > 0 ? enraged ? "ENRAGED!" : PHASE_NAMES[phaseTransitioning ? pendingPhase : currentPhase] : null;
        gp.ui.drawBossBar(g2, name, says, Math.max(0f, life / (float) maxLife), displayedHpRatio, bar, PHASE_2_THRESHOLD, PHASE_3_THRESHOLD);
    }

    @Override
    public boolean shouldShowHpBar() { return introPlayed && alive && !dying && isPlayerInRange(20 * gp.tileSize); }


    private static Sprite safeFrame(Sprite[][] frames, int dir, int frame) {
        if (frames != null && dir >= 0 && dir < frames.length
                && frames[dir] != null && frame >= 0 && frame < frames[dir].length) {
            return frames[dir][frame];
        }
        return null;
    }

    private static int safeLen(Sprite[][] frames, int dir, int fallback) {
        if (frames != null && dir >= 0 && dir < frames.length && frames[dir] != null) {
            return frames[dir].length;
        }
        return fallback;
    }
}
