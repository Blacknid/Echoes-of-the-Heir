package entity;

import data.MonsterMoves;
import data.MonsterSheet;
import data.MonsterSheet.Act;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;

import main.GamePanel;

/**
 * Shared base for boss enemies: which picture of its sheet it shows, a name-tagged HP bar, and a
 * simple telegraphed melee attack.
 *
 * To add a new boss: extend this class, name its sheet in sheets() and call dress(...) in the
 * constructor, set the stat fields, and override setAction() for custom AI (or just call
 * chaseAndAttack(range) for simple melee chasers). MODDING.md tells how such a sheet is made.
 */
public abstract class Boss extends Entity {
    { dyingBlinkTicks = 24; dyingFadeTicks = 20; holdsGround = true; }

    private static final Color HP_FG = new Color(220, 50, 30);

    private MonsterSheet look, deathLook;   // now, and when it dies: always as in its last form
    private MonsterMoves moves;             // standing, walking and waiting

    // Attack animation state: the first half of its pictures until the blow lands, then the others.
    protected boolean attackingNow = false;
    private int attackTick = 0;
    protected int attackCooldownTimer = 0;
    private boolean attackHitApplied = false;
    private boolean attackDodged = false;
    private static final int WARNING = 11;  // a red glint this long before it lands

    protected int attackHitTick = 18;       // it lands so many ticks after it began
    protected int attackTicks = 36;         // and is over after so many
    protected int attackCooldown = 60;      // ticks between attacks
    protected int attackRange;              // pixels; set from solidArea/tileSize in subclass

    // Cone hitbox for the attack, same shape/math as the player's melee cone (gfx.geom.Cone).
    // Override these three in a subclass constructor to resize the cone for that boss, e.g.
    // attackConeRadiusScale = 1.5; attackConeHalfAngle = Math.toRadians(45);
    protected double attackConeRadiusScale = 1.35; // x gp.tileSize
    protected double attackConeHalfAngle = Math.toRadians(55); // half-spread, radians
    protected double attackAngle = 0.0;
    public gfx.geom.Cone attackCone;

    protected boolean isHurt = false;
    private int hurtTimer = 0;
    protected int hurtDuration = 16;

    // Set true in a subclass constructor if this boss has a BossIntroTrigger somewhere (see
    // ui.BossIntroCutscene), its HP bar then stays hidden until that intro has actually played once,
    // instead of just popping in whenever the player wanders within range. Bosses with no intro
    // cutscene leave this false and keep the old range-only behavior. Set by BossIntroCutscene.finish().
    protected boolean requiresIntroForHpBar = false;
    private boolean introSeen = false;

    /** Called once by BossIntroCutscene when its intro for this boss finishes. */
    public void markIntroSeen() {
        introSeen = true;
    }

    // ─── Phase 2 ─────────────────────────────────────────────────────────────────────────────────
    // At phase2HealthFraction of max life (0 = no phase 2), the boss transitions once: optionally
    // renames itself, optionally heals back to full, and, from then on, periodically summons
    // minions, teleports, and/or attacks faster, per whichever of the fields below a subclass set.
    // Everything phase-2-related is opt-in (defaults are all "off"); set only what a given boss needs.
    protected float phase2HealthFraction = 0f;
    protected String phase2Name = null;                 // non-null: rename on transition
    protected boolean phase2FullHeal = false;            // true: heal to maxLife on transition
    protected float phase2AttackCooldownMultiplier = 1f; // < 1 = attacks more often after transition
    protected int phase2ChangeTicks = 0;                 // > 0: it stands still for so long, shows the DIE row of its first sheet and cannot be hurt
    private boolean phase2Active = false;
    private int changing = 0;

    // Minion summoning: opt in by setting summonMonsterId (null = disabled).
    protected String summonMonsterId = null;
    protected int summonIntervalMinTicks = 300;  // 5s at 60 ticks/sec
    protected int summonIntervalMaxTicks = 420;  // 7s at 60 ticks/sec
    protected int summonMaxAlive = 3;            // cap on this boss's own live summons at once
    private int summonTimer = 0;
    private final java.util.List<Entity> liveSummons = new java.util.ArrayList<>();

    // Dash-evade: opt in by setting evadeDashChance > 0. When the player's melee would hit this
    // boss, there's a evadeDashChance chance it dashes away instead of taking the hit.
    protected int dashMove = 0;                          // which of the own moves of its sheet shows it
    protected float evadeDashChance = 0f;
    protected int evadeDashDurationTicks = 14;
    protected int evadeDashDistanceTiles = 2;
    private boolean evadingNow = false;
    private int evadeDashTimer = 0;

    // Teleport: opt in by setting teleportIntervalMinTicks/MaxTicks > 0. It vanishes in place, and
    // appears at the new spot with the same pictures backwards, see updateTeleport().
    protected int vanishMove = 1;
    private static final int TELEPORT_TICKS = 54;        // each of the two
    protected int teleportIntervalMinTicks = 0;
    protected int teleportIntervalMaxTicks = 0;
    protected int teleportMinDistanceTiles = 3;
    protected int teleportMaxDistanceTiles = 6;
    private int teleportTimer = 0;
    private static final int TELEPORT_NONE = 0, TELEPORT_VANISHING = 1, TELEPORT_REAPPEARING = 2;
    private int teleportPhase = TELEPORT_NONE;
    private int teleportFrameCounter = 0;

    private final java.util.Random bossRandom = new java.util.Random();

    public Boss(GamePanel gp) {
        super(gp);
        type = TYPE_MONSTER;
        hpBarOn = true;
    }

    /**
     * Sets the visual size (spriteScale) and a same-size square hitbox, horizontally centered and
     * flush with the bottom of the tile (like a character standing on the ground). hitboxSize is a
 * final on-screen pixel size, it does NOT grow with spriteScale (a bigger sprite doesn't need
     * a proportionally bigger hitbox).
     */
    protected void setScale(float scale, int hitboxSize) {
        setScale(scale, hitboxSize, 0.5f, 1f);
    }

    /**
     * Sets the visual size (spriteScale) and hitbox together, so they never drift apart no matter
 * how big spriteScale is. hitboxSize is a final on-screen pixel size, it does NOT grow with
     * spriteScale, so just pick a small tight box directly (e.g. 20-24px).
     *
     * anchorX/anchorY place the hitbox's center as a simple fraction of the drawn sprite: 0 = left/top
     * edge, 1 = right/bottom edge, 0.5 = middle. E.g. (0.5, 0.5) centers it in the sprite; (0.5, 0.3)
 * puts it in the upper-center, handy for sprites like ghosts that float instead of standing on
 * the ground. No pixel math, no native-frame coordinates, just eyeball where on the sprite you
     * want it and adjust the fraction.
     */
    protected void setScale(float scale, int hitboxSize, float anchorX, float anchorY) {
        setScale(scale, hitboxSize, hitboxSize, anchorX, anchorY);
    }

    /** Same as the 4-arg overload, but lets the hitbox be taller/wider than it is wide/tall. */
    protected void setScale(float scale, int hitboxWidth, int hitboxHeight, float anchorX, float anchorY) {
        spriteScale = scale;
        int drawSize = (int) (gp.tileSize * scale);
        int spriteLeft = -(drawSize - gp.tileSize) / 2;   // draw()'s sprite offset, relative to worldX/Y
        int spriteTop  = -(drawSize - gp.tileSize);
        int centerX = spriteLeft + Math.round(drawSize * anchorX);
        int centerY = spriteTop  + Math.round(drawSize * anchorY);
        solidArea.x = centerX - hitboxWidth / 2;
        solidArea.y = centerY - hitboxHeight / 2;
        solidArea.width = hitboxWidth;
        solidArea.height = hitboxHeight;
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        setOctagonHurt(centerX, centerY, hitboxWidth / 2, hitboxHeight / 2);
    }

    /** The sheet of its first form and, if it looks different then, the one of its second. */
    protected abstract MonsterSheet[] sheets();

    /**
     * Puts its first look on. The sheet decides how large it is drawn.
     * @param stride pixels it covers in one round of its walk
     * @param hover art pixels between it and its shadow
     */
    protected void dress(int stride, int hover) {
        moves = new MonsterMoves(gp, this, sheets()[0], stride, hover, false, () -> !isPlayerInRange(aggroRange));
        refreshLook();
    }

    /** Also when the files have changed. */
    @Override
    public void refreshLook() {
        MonsterSheet[] all = sheets();
        deathLook = all[all.length - 1];
        boolean second = phase2Active && changing == 0;
        look = second ? deathLook : all[0];
        copies = second ? phase2Copies : 0;
        spriteScale = look.scale;
        moves.wears(look);
    }

    // In its second form it is followed by so many copies that do what it did a moment ago.
    protected int phase2Copies = 0;
    private int copies = 0;
    private static final int COPY_LAG = 8;
    private static final float[] COPY_ALPHA = {0.4f, 0.22f};
    private record Moment(int x, int y, Sprite picture) { }
    private final java.util.ArrayList<Moment> past = new java.util.ArrayList<>();

    private void remember() {
        if (copies == 0) return;
        past.add(0, new Moment(worldX, worldY, resolveCurrentSprite()));
        while (past.size() > copies * COPY_LAG + 1) past.remove(past.size() - 1);
    }

    // When set > range, the boss backs off to this distance between attacks instead of sitting in
    // the player's face, then closes in to `range` again once its attack is off cooldown, for a
    // hit-and-run feel. 0 (default) disables this and the boss just stays at melee range, unchanged.
    protected int keepDistance = 0;

    /** Simple reusable AI: chase the player, attack when in range and off cooldown. */
    protected void chaseAndAttack(int range) {
        if (attackingNow) return;

        if (attackCooldownTimer > 0) attackCooldownTimer--;

        if (!isPlayerInRange(aggroRange)) {
            onPath = false;
            return;
        }

        int dx = Math.abs(getCenterX() - gp.player.getCenterX());
        int dy = Math.abs(getCenterY() - gp.player.getCenterY());
        double dist = Math.sqrt((double) dx * dx + (double) dy * dy);

        // Retreat phase: attack is on cooldown and the player is already closer than the preferred
        // hover distance, back away instead of continuing to close in.
        if (keepDistance > range && attackCooldownTimer > 0 && dist < keepDistance) {
            onPath = true;
            double away = Math.atan2(getCenterY() - gp.player.getCenterY(), getCenterX() - gp.player.getCenterX());
            boolean moved = moveFreelyToward(getCenterX() + Math.cos(away) * gp.tileSize,
                                              getCenterY() + Math.sin(away) * gp.tileSize);
            if (moved || dist > range) return; // couldn't move at all (fully boxed in) -> fall through to fighting
        }

        if (dist <= range) {
            onPath = false;
            faceTowardPlayer();
            if (attackCooldownTimer <= 0) startAttack();
        } else {
            onPath = true;
            searchPath(gp.player.getTileCol(), gp.player.getTileRow());
        }
    }

    /**
     * Moves this entity directly toward (targetX, targetY) at its current `speed`, checking X and Y
     * collision independently (like the player's own movement) so a wall blocking one axis doesn't
 * stop movement on the other, the entity slides along walls/corners instead of freezing or
     * flip-flopping direction. Diagonal movement is normalized so it isn't faster than cardinal.
     * Also sets `direction` from whichever axis actually moved more, for the 4-way walk sprite.
     * Returns true if the entity moved on either axis this frame.
     */
    protected boolean moveFreelyToward(double targetX, double targetY) {
        double dx = targetX - getCenterX();
        double dy = targetY - getCenterY();
        double len = Math.hypot(dx, dy);
        if (len < 1.0) return false;

        double nx = dx / len, ny = dy / len;
        boolean diagonal = Math.abs(nx) > 0.05 && Math.abs(ny) > 0.05;
        double scale = diagonal ? speed * 0.7071 : speed;
        int stepX = (int) Math.round(nx * scale);
        int stepY = (int) Math.round(ny * scale);

        boolean movedX = stepX != 0 && tryMove(stepX, 0);
        boolean movedY = stepY != 0 && tryMove(0, stepY);

        if (Math.abs(stepX) >= Math.abs(stepY)) {
            if (movedX) direction = stepX < 0 ? DIR_LEFT : DIR_RIGHT;
            else if (movedY) direction = stepY < 0 ? DIR_UP : DIR_DOWN;
        } else {
            if (movedY) direction = stepY < 0 ? DIR_UP : DIR_DOWN;
            else if (movedX) direction = stepX < 0 ? DIR_LEFT : DIR_RIGHT;
        }

        return movedX || movedY;
    }

    /**
     * Attempts to move by (dx, dy) on this single axis. Mirrors Player.moveAxis: checkCollision()
     * does a "swept" check that extends the probe by `speed` pixels in the entity's CURRENT
 * `direction`, so it must run BEFORE worldX/worldY change, predicting the step rather than
     * checking it after the fact (checking post-move would probe a step beyond where we actually
     * are). `direction` is only used for that check here, not left mutated by it.
     */
    private boolean tryMove(int dx, int dy) {
        int savedDir = direction;
        direction = dx != 0 ? (dx < 0 ? DIR_LEFT : DIR_RIGHT) : (dy < 0 ? DIR_UP : DIR_DOWN);
        checkCollision();
        boolean blocked = collisionOn;
        direction = savedDir;
        if (blocked) return false;
        worldX += dx;
        worldY += dy;
        return true;
    }

    public boolean isAttackingNow() {
        return attackingNow;
    }

    /** Whether this boss's HP bar overlay should currently be drawn (see RenderPipeline.drawBossHpBars). */
    @Override
    public boolean shouldShowHpBar() {
        if (gp.bossIntroCutscene != null && gp.bossIntroCutscene.getBoss() == this) return false;
        if (requiresIntroForHpBar && !introSeen && life >= maxLife) return false; // a fight that began without it shows the bar too
        return hpBarOn && alive && !dying && isPlayerInRange(16 * gp.tileSize);
    }

    protected void startAttack() {
        attackingNow = true;
        attackTick = 0;
        attackHitApplied = attackDodged = false;
        attackCone = null;
        onPath = false;
        speed = 0;
        // Cardinal-only attack angle (matches `direction`, already axis-locked by faceTowardPlayer())
        // so the cone always points exactly up/down/left/right, never at a free diagonal angle.
        attackAngle = switch (direction) {
            case DIR_UP -> -Math.PI / 2;
            case DIR_DOWN -> Math.PI / 2;
            case DIR_LEFT -> Math.PI;
            default -> 0; // DIR_RIGHT
        };
    }

    /** Advances the attack animation and applies damage on the hit frame. Call from update(). */
    protected void updateAttack() {
        attackTick++;
        if (attackTick == attackHitTick - WARNING) gp.player.warnOf(this);

        if (attackTick >= attackTicks) {
            attackingNow = false;
            speed = defaultSpeed;
            attackCooldownTimer = attackCooldown;
            attackCone = null;
            return;
        }
        if (attackTick == attackHitTick) {
            attackHitApplied = true;
            onAttackHit();
        }
    }

    @Override
    public boolean strikesSoon(int ticks) {
        if (!attackingNow || attackHitApplied || attackDodged || attackHitTick - attackTick > ticks) return false;
        gfx.geom.Cone cone = new gfx.geom.Cone(getCenterX(), getCenterY(), gp.tileSize * attackConeRadiusScale, attackAngle, attackConeHalfAngle);
        return gp.cChecker.checkEntityCone(this, cone, new Entity[]{gp.player}) != 999;
    }

    /** The player slipped away at the last moment, so this one cannot hurt any more. */
    @Override
    public void wasDodged() { attackDodged = true; }

    @Override
    public boolean hurtsByTouch() { return false; }

    /** Called once, when the attack lands. Default: cone-hitbox melee damage, same shape as the player's attack. */
    protected void onAttackHit() {
        double radius = gp.tileSize * attackConeRadiusScale;
        attackCone = new gfx.geom.Cone(getCenterX(), getCenterY(), radius, attackAngle, attackConeHalfAngle);

        int hit = gp.cChecker.checkEntityCone(this, attackCone, new Entity[]{gp.player});
        if (hit != 999 && !gp.player.invincible && !attackDodged) gp.player.hurtBy(this);
    }

    @Override
    public void damageReaction() {
        isHurt = true;
        hurtTimer = hurtDuration;
    }

    /** While the camera of its intro stands still in front of it, in each tick from 1 on. */
    protected void onShown(int tick) {}

    /** While it turns into its second form, in each tick from 1 on. */
    protected void onChanging(int tick) {}

    /** Called once, the moment the death animation finishes. Override to set defeat flags, advance quests, trigger map transitions, etc. */
    protected void onDefeated() {}

    /** Prevents contact damage, bosses only hurt the player via their telegraphed attacks. */
    @Override
    public void checkCollision() {
        collisionOn = false;
        gp.cChecker.checkTile(this);
        gp.cChecker.checkObject(this, false);
        gp.cChecker.checkEntity(this, gp.npc);
        gp.cChecker.checkEntity(this, gp.monster);
        gp.cChecker.checkEntity(this, gp.iTile);
        gp.cChecker.checkPlayer(this);
    }

    @Override
    public void update() {
        if (tickKnockback()) return;

        // While this boss is the subject of an intro cutscene, freeze in a plain idle-down pose
        // instead of running its normal AI, the camera is showing it off, not fighting it yet.
        // Clears every flag currentSprite() would otherwise prioritize over idle (in case the boss
        // was mid-attack/hurt/evade/teleport at the exact moment the cutscene trigger fired).
        shownFor = 0;
        if (gp.bossIntroCutscene != null && gp.bossIntroCutscene.getBoss() == this) {
            shownFor = gp.bossIntroCutscene.heldFor();
            if (shownFor > 0) onShown(shownFor);
            onPath = false;
            direction = DIR_DOWN;
            attackingNow = false;
            isHurt = false;
            evadingNow = false;
            teleportPhase = TELEPORT_NONE;
            speed = defaultSpeed;
            moves.tick(true); // it still breathes
            return;
        }

        if (isHurt) {
            hurtTimer--;
            if (hurtTimer <= 0) isHurt = false;
        }

        checkPhase2Transition();
        if (changing > 0) {
            updateChange();
            return;
        }
        updateSummons();

        if (evadingNow) {
            updateEvadeDash();
        } else if (teleportPhase != TELEPORT_NONE) {
            updateTeleport();
        } else {
            updateTeleportTimer();
            if (attackingNow) {
                updateAttack();
            } else {
                setAction();
            }
        }
        moves.tick(attackingNow || evadingNow || teleportPhase != TELEPORT_NONE);
        remember();

        if (invincible) {
            invincibleCounter++;
            if (invincibleCounter > invincibleDuration) {
                invincible = false;
                invincibleCounter = 0;
            }
        }
        if (hitFlashCounter > 0) hitFlashCounter--;
    }

    @Override
    public void stepRemoteInterp() {
        super.stepRemoteInterp();
        moves.tick(false);
        remember();
    }

    /**
     * One-time phase-2 transition at phase2HealthFraction of max life: optional rename, optional
 * full heal, optional faster attacks, then (if summonMonsterId is set) starts periodic minion
     * summoning. All fields default to "off"; a subclass only needs to set the ones it wants.
     */
    private void checkPhase2Transition() {
        if (phase2Active || changing > 0 || phase2HealthFraction <= 0f || dying) return;
        if (life > maxLife * phase2HealthFraction) return;
        if (phase2ChangeTicks <= 0) {
            enterPhase2();
            refreshLook();
            return;
        }
        changing = phase2ChangeTicks;
        attackingNow = evadingNow = isHurt = false;
        attackCone = null;
        teleportPhase = TELEPORT_NONE;
        onPath = false;
        direction = DIR_DOWN; // so that you see it, wherever you stand
        speed = 0;
    }

    /** It gets its new name and its life back in the middle of the change, and its new looks at the end. */
    private void updateChange() {
        invincible = true;
        invincibleCounter = 0;
        if (hitFlashCounter > 0) hitFlashCounter--;
        changing--;
        onChanging(phase2ChangeTicks - changing);
        if (!phase2Active && changing <= phase2ChangeTicks / 2) enterPhase2();
        if (changing > 0) return;
        refreshLook();
        invincible = false;
        speed = defaultSpeed;
        attackCooldownTimer = Math.max(attackCooldownTimer, 30);
    }

    private void enterPhase2() {
        phase2Active = true;
        if (phase2Name != null) name = phase2Name;
        if (phase2FullHeal) life = maxLife;
        attackCooldown = Math.max(1, Math.round(attackCooldown * phase2AttackCooldownMultiplier));
        if (summonMonsterId != null) summonTimer = randomInterval(summonIntervalMinTicks, summonIntervalMaxTicks);
        if (teleportIntervalMinTicks > 0) teleportTimer = randomInterval(teleportIntervalMinTicks, teleportIntervalMaxTicks);
    }

    private int randomInterval(int min, int max) {
        int span = Math.max(1, max - min);
        return min + bossRandom.nextInt(span);
    }

    private void updateSummons() {
        if (summonMonsterId == null || !phase2Active) return;
        liveSummons.removeIf(m -> m == null || !m.alive || m.dying);
        summonTimer--;
        if (summonTimer <= 0) {
            summonTimer = randomInterval(summonIntervalMinTicks, summonIntervalMaxTicks);
            if (liveSummons.size() < summonMaxAlive) spawnSummon();
        }
    }

    // Summons never land within this many tiles of the player (Chebyshev distance), even if that
    // spot is otherwise a valid ring tile around the boss, spawning right on top of the player
    // feels like a cheap surprise hit rather than a fair "something new joined the fight" moment.
    private static final int SUMMON_MIN_PLAYER_DIST_TILES = 2;

    /** Spawns summonMonsterId at a free tile near the boss (but not right on top of the player), in the first open gp.monster[] slot. */
    private void spawnSummon() {
        int slot = -1;
        for (int i = 0; i < gp.monster.length; i++) {
            if (gp.monster[i] == null) { slot = i; break; }
        }
        if (slot < 0) return;

        int bossCol = getCenterX() / gp.tileSize;
        int bossRow = getCenterY() / gp.tileSize;
        int playerCol = gp.player.getTileCol();
        int playerRow = gp.player.getTileRow();
        int[][] ring = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1},{2,0},{-2,0},{0,2},{0,-2}};
        for (int[] off : ring) {
            int col = bossCol + off[0];
            int row = bossRow + off[1];
            if (col < 0 || row < 0 || col >= gp.maxWorldCol || row >= gp.maxWorldRow) continue;
            if (Math.max(Math.abs(col - playerCol), Math.abs(row - playerRow)) < SUMMON_MIN_PLAYER_DIST_TILES) continue;
            gfx.geom.Rect probe = new gfx.geom.Rect(col * gp.tileSize + 12, row * gp.tileSize + 8, 40, 48);
            if (gp.cChecker.rectHitsCollision(probe)) continue;

            Entity summon = data.MonsterFactory.create(gp, summonMonsterId, col, row);
            if (summon == null) return;
            summon.exp = 0; // boss-summoned minions don't award XP on death, unlike naturally-spawned ones
            gp.monster[slot] = summon;
            liveSummons.add(summon);
            return;
        }
    }

    /**
     * Rolls evadeDashChance and, if it hits, dashes this boss away from the player instead of
 * taking the incoming hit, see Entity.tryDodgeIncomingHit(). Only usable once phase 2 has
     * started and the boss isn't already mid-attack/evade/teleport.
     */
    @Override
    public boolean tryDodgeIncomingHit() {
        if (!phase2Active || changing > 0 || evadeDashChance <= 0f) return false;
        if (attackingNow || evadingNow || teleportPhase != TELEPORT_NONE || dying) return false;
        if (bossRandom.nextFloat() >= evadeDashChance) return false;

        evadingNow = true;
        evadeDashTimer = evadeDashDurationTicks;
        double away = Math.atan2(getCenterY() - gp.player.getCenterY(), getCenterX() - gp.player.getCenterX());
        evadeDashTargetX = getCenterX() + Math.cos(away) * gp.tileSize * evadeDashDistanceTiles;
        evadeDashTargetY = getCenterY() + Math.sin(away) * gp.tileSize * evadeDashDistanceTiles;
        return true;
    }

    private double evadeDashTargetX, evadeDashTargetY;

    private void updateEvadeDash() {
        evadeDashTimer--;
        moveFreelyToward(evadeDashTargetX, evadeDashTargetY);
        if (evadeDashTimer <= 0) evadingNow = false;
    }

    /** Ticks down to the next teleport once phase 2 is active; starts the vanish when it fires. */
    private void updateTeleportTimer() {
        if (teleportIntervalMinTicks <= 0 || !phase2Active || attackingNow) return;
        teleportTimer--;
        if (teleportTimer <= 0) {
            teleportPhase = TELEPORT_VANISHING;
            teleportFrameCounter = 0;
            onPath = false;
            speed = 0;
        }
    }

    /**
     * It vanishes in place, then a new spot is picked near the player, where it appears again with
     * the same pictures backwards.
     */
    private void updateTeleport() {
        if (teleportPhase == TELEPORT_VANISHING) {
            teleportFrameCounter++;
            if (teleportFrameCounter >= TELEPORT_TICKS) {
                relocateNearPlayer();
                teleportPhase = TELEPORT_REAPPEARING;
                teleportFrameCounter = 0;
            }
        } else { // TELEPORT_REAPPEARING
            teleportFrameCounter++;
            if (teleportFrameCounter >= TELEPORT_TICKS) {
                teleportPhase = TELEPORT_NONE;
                teleportTimer = randomInterval(teleportIntervalMinTicks, teleportIntervalMaxTicks);
            }
        }
    }

    /** Picks a random spot teleportMinDistanceTiles..teleportMaxDistanceTiles from the player and moves the boss there directly. */
    private void relocateNearPlayer() {
        for (int attempt = 0; attempt < 20; attempt++) {
            double angle = bossRandom.nextDouble() * Math.PI * 2;
            int dist = teleportMinDistanceTiles + bossRandom.nextInt(Math.max(1, teleportMaxDistanceTiles - teleportMinDistanceTiles + 1));
            int col = gp.player.getTileCol() + (int) Math.round(Math.cos(angle) * dist);
            int row = gp.player.getTileRow() + (int) Math.round(Math.sin(angle) * dist);
            if (col < 0 || row < 0 || col >= gp.maxWorldCol || row >= gp.maxWorldRow) continue;

            gfx.geom.Rect probe = new gfx.geom.Rect(col * gp.tileSize + solidArea.x, row * gp.tileSize + solidArea.y,
                    solidArea.width, solidArea.height);
            if (gp.cChecker.rectHitsCollision(probe)) continue;

            worldX = col * gp.tileSize;
            worldY = row * gp.tileSize;
            return;
        }
    }

    private static final int SHOWN_FROM = 14, SHOWN_TICKS = 96; // when it plays its waiting pictures for the camera
    private int shownFor = 0;

    /** 1 while it is there, less while it vanishes or appears. */
    private float presence() {
        if (teleportPhase == TELEPORT_NONE) return 1f;
        float gone = Math.min(1f, teleportFrameCounter / (float) TELEPORT_TICKS);
        return teleportPhase == TELEPORT_VANISHING ? 1f - gone : gone;
    }

    @Override
    protected Sprite resolveCurrentSprite() {
        if (dying) return MonsterSheet.at(deathLook.row(Act.DIE, dyingCounter * 4 < dyingBlinkTicks ? direction : DIR_DOWN), dyingCounter, dyingBlinkTicks); // it turns to you
        if (changing > 0) return MonsterSheet.at(look.row(Act.DIE, direction), phase2ChangeTicks - changing, phase2ChangeTicks);
        if (shownFor > SHOWN_FROM && shownFor < SHOWN_FROM + SHOWN_TICKS) return MonsterSheet.at(look.row(Act.WAIT, direction), shownFor - SHOWN_FROM, SHOWN_TICKS);
        if (teleportPhase != TELEPORT_NONE) return MonsterSheet.at(look.own(vanishMove, direction), Math.round((1f - presence()) * TELEPORT_TICKS), TELEPORT_TICKS);
        if (evadingNow) return MonsterSheet.at(look.own(dashMove, direction), evadeDashDurationTicks - evadeDashTimer, evadeDashDurationTicks);
        if (attackingNow) return MonsterSheet.atBlow(look.row(Act.ATTACK, direction), attackTick, attackHitTick, attackTicks);
        if (isHurt) return MonsterSheet.at(look.row(Act.HIT, direction), hurtDuration - hurtTimer, hurtDuration);
        return moves.picture();
    }

    @Override
    protected boolean playsDeath() { return true; }

    @Override
    protected GroundShadow.Feet standsAt() {
        GroundShadow.Feet feet = moves.feet();
        return feet == null || teleportPhase == TELEPORT_NONE ? feet : new GroundShadow.Feet(feet.middle(), feet.ground(), presence() < 0.2f ? 0f : feet.width() * presence());
    }

    @Override
    public void draw(GdxRenderer g2) {
        int drawSize = (int) (gp.tileSize * spriteScale);
        int screenX = worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = worldY - gp.getCamWorldY() + gp.player.screenY;

        if (worldX + drawSize < gp.getCamWorldX() - gp.player.screenX
                || worldX - drawSize > gp.getCamWorldX() + (gp.screenWidth - gp.player.screenX)
                || worldY + drawSize < gp.getCamWorldY() - gp.player.screenY
                || worldY - drawSize > gp.getCamWorldY() + (gp.screenHeight - gp.player.screenY)) {
            return;
        }

        Sprite sprite = resolveCurrentSprite();

        int drawX = screenX - (drawSize - gp.tileSize) / 2;
        int drawY = screenY - (drawSize - gp.tileSize);

        if (dying) {
            boolean wasAlive = alive;
            dyingAnimation(g2);
            if (wasAlive && !alive) onDefeated();
            if (sprite != null) g2.drawImage(sprite, drawX, drawY, drawSize, drawSize);
            flashOfLastBlow(g2, sprite, drawX, drawY, drawSize);
            changeAlpha(g2, 1f);
            return;
        }

        for (int i = copies; i > 0; i--) {
            if (past.size() <= i * COPY_LAG) continue;
            Moment m = past.get(i * COPY_LAG);
            if (m.picture == null || m.picture == sprite && m.x == worldX && m.y == worldY) continue;
            changeAlpha(g2, COPY_ALPHA[Math.min(i, COPY_ALPHA.length) - 1]);
            g2.drawImage(m.picture, drawX + m.x - worldX, drawY + m.y - worldY, drawSize, drawSize);
        }
        changeAlpha(g2, 1f);

        if (sprite != null) {
            g2.drawImage(sprite, drawX, drawY, drawSize, drawSize);
        }

        if (hitFlashCounter > 0 && sprite != null) {
            float flashAlpha = Math.min(1f, hitFlashCounter / 6f * 0.8f);
            g2.drawImageFlash(sprite, drawX, drawY, drawSize, drawSize, flashAlpha);
        }

        changeAlpha(g2, 1f);
    }

    /**
     * Drawn as a separate overlay pass (see RenderPipeline) after all world/depth-tile layers, not
 * inline inside draw(), draw() runs interleaved with Y-sorted depth tiles (tall foliage, walls,
     * overhangs that draw in front of entities standing behind them), so a bar emitted from inside it
     * could get painted over by a depth tile sorted after this boss. This bar is a fixed screen
     * overlay anyway (not tied to the boss's world position beyond which boss it belongs to), so it
     * belongs in a pass that always runs after everything else in the world.
     */
    @Override
    public void drawBossHPBar(GdxRenderer g2) {
        float part = Math.max(0f, life / (float) maxLife);
        hpTrail = hpTrail < part ? part : Math.max(part, hpTrail - 0.005f);
        gp.ui.drawBossBar(g2, name, null, part, hpTrail, HP_FG, phase2Active ? 0f : phase2HealthFraction);
    }

    private float hpTrail = 1f; // runs after the real value, so that you see what a hit took
}
