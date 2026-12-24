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
    private MonsterAttack other;                // the one of its two attacks that is not its turn, or null
    private MonsterAttack closeOne;
    private int beside, rage;                   // ticks the player has been right beside it; percent of its life
    private MonsterAttack strike;               // null: it only hurts when touched
    String calls;                               // at half its life it calls this many of these, once
    int callsHowMany;
    // How it fights, see readStyle
    private int guards, callsNearby, dodges;    // guards: 1 = stops half of a blow from the front, 2 = all of it
    private boolean circles, aimsAhead;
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
        this.lightRise = template.lightRise;
        this.phasingCycleDuration = template.phasingCycleDuration;
    }

    /** The attack, and the pictures for being hit and dying, if monsters.json has them. */
    void readPoses(java.util.Map<String, String> def, MonsterSheet look) {
        strike = MonsterAttack.of(gp, this, def, look);
        other = closeOne = strike == null ? null : MonsterAttack.closeOf(gp, this, def, look);
        rage = MonsterFactory.intVal(def, "rage", 0);
        if (look != null) {
            moves = new MonsterMoves(gp, this, look, def);
            hurtFrames = look.sides(MonsterSheet.Act.HIT);
            deathFrames = look.sides(MonsterSheet.Act.DIE);
            colours = def.getOrDefault("colours", "place").trim().toLowerCase(java.util.Locale.ROOT);
            if (colours.equals("life") || colours.equals("attack")) {
                versions = new MonsterSheet[look.versions()];       // all of them now, not in the middle of a fight
                for (int v = 0; v < versions.length; v++) versions[v] = MonsterSheet.of(def, v, gp.tileSize);
                worn = -1;
                wear(0);
            }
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

    /** monsters.json: guards, dodges, circles, aimsAhead, callsNearby. */
    void readStyle(java.util.Map<String, String> def) {
        String g = def.getOrDefault("guards", "no").trim().toLowerCase(java.util.Locale.ROOT);
        guards = switch (g) { case "all" -> 2; case "half" -> 1; default -> 0; };
        dodges = Math.round(100 * MonsterFactory.floatVal(def, "dodges", 0f));
        circles = MonsterFactory.boolVal(def, "circles", false);
        aimsAhead = MonsterFactory.boolVal(def, "aimsAhead", isRanged());
        callsNearby = MonsterFactory.intVal(def, "callsNearby", isBoss() || isTrap() ? 0 : 5) * gp.tileSize;
    }

    private boolean isRanged() { return aiBehavior.equals("ranged_archer") || aiBehavior.equals("phasing_ranged"); }
    private boolean isTrap()   { return aiBehavior.equals("stationary_trap"); }
    private boolean isBoss()   { return strike != null && strike.isBoss(); }
    public boolean circles()   { return circles; }
    boolean aimsAhead()        { return aimsAhead; }

    // ── What it says in the fight ─────────────────────────────────────────────

    private int[] linesAt = {};                 // percent of its life, from the highest down
    private String[] lines = {};
    private int said;

    /** monsters.json: lines, like "99=First words.|50=Half of it is gone.|0=The last ones." */
    void readLines(String all) {
        if (all == null || all.isBlank()) return;
        java.util.TreeMap<Integer, String> found = new java.util.TreeMap<>(java.util.Comparator.reverseOrder());
        for (String one : all.split("\\|")) {
            int eq = one.indexOf('=');
            try {
                found.put(Integer.parseInt(one.substring(0, Math.max(0, eq)).trim()), one.substring(eq + 1).trim());
            } catch (NumberFormatException e) {
                System.out.println("[MonsterFactory] " + name + ": a line needs a number and '=' before it: " + one);
            }
        }
        linesAt = found.keySet().stream().mapToInt(Integer::intValue).toArray();
        lines = found.values().toArray(new String[0]);
    }

    /** Says what fits the life it has left. After one heavy blow only the last of several. */
    private void speaks() {
        int now = said;
        while (now < lines.length && life * 100L <= (long) maxLife * linesAt[now]) now++;
        if (now == said) return;
        said = now;
        gp.thoughts.shout(lines[now - 1], 150);
    }

    @Override
    public void beginDeath(int rewardExp, int rewardQuestKills, int rewardCoins) {
        super.beginDeath(rewardExp, rewardQuestKills, rewardCoins);
        speaks();
    }

    // ── Colour versions that change while it is there ────────────────────────

    private String colours = "";
    private MonsterSheet[] versions;            // null: it keeps the one it has got
    private int worn;

    private void wear(int version) {
        if (version == worn) return;
        worn = version;
        MonsterSheet look = versions[version];
        moves.wears(look);
        walkFrames = look.sides(MonsterSheet.Act.WALK);
        hurtFrames = look.sides(MonsterSheet.Act.HIT);
        deathFrames = look.sides(MonsterSheet.Act.DIE);
        if (strike != null) strike.wears(look);
        if (other != null) other.wears(look);
    }

    /** The next one with each part of its life that is gone, or another one for each blow. */
    private void changeColours() {
        if (versions == null) return;
        if (colours.equals("life")) wear(Math.max(0, Math.min(versions.length - 1, (int) ((1f - life / (float) maxLife) * versions.length))));
        else if (strike != null) wear(Math.max(0, strike.blows - 1) % versions.length);
    }

    @Override
    public void draw(gfx.GdxRenderer g2) {
        if (strike != null && alive && !dying) strike.drawMarks(g2);
        super.draw(g2);
    }

    @Override
    protected boolean standsFirm() { return super.standsFirm() || digsIn || isBoss() || strike != null && strike.angry(); }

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
        if (gp.bossIntroCutscene != null && gp.bossIntroCutscene.getBoss() == this) { // it is being shown
            direction = DIR_DOWN;
            onPath = false;
            animate();
            return;
        }
        speaks();
        watch();
        if (joinsIn > 0 && --joinsIn == 0 && mayJoin()) startsToFight(false);
        if (guardDown > 0) guardDown--;
        if (wonders > 0) wonders--;
        if (provoked > 0) provoked--;
        if (everAggroed || onPath) noise = 0;
        boolean free = !gp.player.rooted;
        super.update();
        if (moves != null && rootOnContactDuration > 0 && free && gp.player.rooted && isPlayerInRange(2 * gp.tileSize)) moves.grabs();
        animate();
    }

    /** The part of a tick that is only about its pictures. */
    public void animate() {
        if (hurtTicks > 0) hurtTicks--;
        changeColours();
        if (moves != null) moves.tick(strike != null && strike.running());
    }

    @Override
    public void stepRemoteInterp() {
        super.stepRemoteInterp();
        if (moves != null) moves.tick(false);
    }

    /** Whether it knows of nobody and has nothing to do. */
    boolean isBored() { return !everAggroed && !onPath && !fleeing && !guardMode && noise == 0 && provoked == 0; }

    @Override
    public gfx.Sprite standingSprite() { return moves != null ? moves.standing() : super.standingSprite(); }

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
        if (s == null && moves != null && !dying && isGuarding()) s = moves.guarding();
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
        if (hopLeft > 0) {
            onPath = true;
            hops();
            return;
        }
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
        if (strike != null) strike.interrupt(isBoss() ? gp.player.blowBreaks() : gp.player.swingStaggers());
        if (rage > 0 && life > 0 && life * 100L <= (long) maxLife * rage) rages();
        hitAt = gp.ticks();
        if (!isTrap()) ai.Pack.call(gp, this, callsNearby);
        if (aiBehavior.equals("pack_hunter")) atBay = AT_BAY;   // no use running from somebody who has already got it
        switch (aiBehavior) {
            case "stationary_trap" -> { /* stationary, no flee reaction */ }
            case "ranged_archer", "phasing_ranged" -> {
                if (!everAggroed) startsToFight(false);
                if (life <= maxLife * fleeThreshold) {
                    fleeing = true; onPath = false; fleeCounter = 0; speed = defaultSpeed + 1;
                }
            }
            default -> {
                if (!everAggroed) startsToFight(false);
                else onPath = true;
                if (life <= maxLife * fleeThreshold) {
                    fleeing = true; onPath = false; fleeCounter = 0; speed = defaultSpeed + 1;
                }
            }
        }
    }

    /** Which of its two attacks is next: the one all around it for somebody who stays at its side or gets behind it, the other for the rest. */
    private void chooses() {
        if (other == null || strike.running()) return;
        beside = distance() < gp.tileSize * 1.8 ? beside + 1 : 0;
        boolean near = beside > 0 && (strike.angry() || isBehindMe() || beside > 40);
        if (near == (strike == closeOne)) return;
        MonsterAttack next = other;
        next.follows(strike);
        other = strike;
        strike = next;
    }

    /** Once, when so much of its life is gone. */
    private void rages() {
        rage = 0;
        strike.rages();
        if (other != null) other.rages();
        speed = ++defaultSpeed;
        gp.playSE(audio.SFX.CHARGED, 1f, 0.5f);
        gp.screenShake.shake(6f, 18);
        gp.stirring.slam(getCenterX(), worldY + gp.tileSize, 4);
        gp.ui.addMessage(name + " is furious!", new gfx.Color(255, 160, 110));
        attackWindupFlash = 18;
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

        chooses();
        if (strike != null && strike.consider()) {
            if (!everAggroed) startsToFight(true);
            onPath = true;
            return;
        }
        if (strike != null && everAggroed && !isBoss() && prowls()) {
            onPath = true;
            return;
        }

        if (onPath) {
            if (!everAggroed) everAggroed = true;
            if (loses()) {
                givesUp();
            } else if (!takesItsSide()) {
                searchPath(gp.player.getTileCol(), gp.player.getTileRow());
            }
        } else {
            if (notices() || provoked > 0) {
                if (!everAggroed) startsToFight(true);
                onPath = true;
            } else {
                everAggroed = false;
                randomMovement();
            }
        }
    }

    private static final int LETS_GO = 3, CLOSE = 5;     // tiles beyond its own range; quarters of a tile
    private boolean view;
    private int viewAt = -100;

    /** How far it sees, in pixels; one that has found the player keeps them in sight a little longer. */
    public int sees() { return everAggroed ? provoked > 0 ? Math.max(gp.tileSize * 14, aggroRange) : aggroRange + LETS_GO * gp.tileSize : aggroRange; }

    private double distance() { return Math.hypot(gp.player.getCenterX() - getCenterX(), gp.player.getCenterY() - getCenterY()); }

    /** Nothing between it and the player. Looked up a few times a second. */
    private boolean hasView() {
        if (gp.ticks() - viewAt >= 8) {
            viewAt = gp.ticks();
            view = ai.Sight.isFree(gp, this, gp.player);
        }
        return view;
    }

    /** It finds the player: in a circle around it, in high grass and behind its back not as far, and never through a wall or a hill. */
    private boolean notices() {
        double far = distance(), sees = aggroRange;
        if (far < Math.min(aggroRange, gp.tileSize * CLOSE / 4)) return hasView();
        if (gp.player.inHighGrass()) sees /= 2;
        if (isBehindMe()) sees *= 0.7;
        return far < sees && hasView();
    }

    private boolean isBehindMe() {
        int dx = gp.player.getCenterX() - getCenterX(), dy = gp.player.getCenterY() - getCenterY();
        return switch (direction) {
            case DIR_UP -> dy > Math.abs(dx);
            case DIR_DOWN -> -dy > Math.abs(dx);
            case DIR_LEFT -> dx > Math.abs(dy);
            default -> -dx > Math.abs(dy);
        };
    }

    /** The one it fights has got too far away. */
    private boolean loses() {
        if (distance() > sees()) return true;
        if (provoked > 0 || isBoss() || hasView()) return false;
        return gp.ticks() - viewedAt > (sawPlayer ? FOLLOWS : 300);
    }

    // ── Finding, following and losing the player ─────────────────────────────

    private static final int FOLLOWS = 50;                              // ticks it still knows where the player goes, out of sight
    private int viewedAt, seenX, seenY, homeX, homeY, joinsIn;
    private boolean sawPlayer, hasHome;
    private double leadX, leadY;
    private int playerX, playerY;

    /** How fast the player walks, in pixels a tick. */
    double leadX() { return leadX; }
    double leadY() { return leadY; }

    /** Each tick: where the player is and which way they walk. */
    private void watch() {
        int x = gp.player.getCenterX(), y = gp.player.getCenterY(), dx = x - playerX, dy = y - playerY;
        playerX = x;
        playerY = y;
        if (Math.abs(dx) > 12 || Math.abs(dy) > 12) dx = dy = 0;        // thrown or put somewhere else
        leadX += (dx - leadX) * 0.2;
        leadY += (dy - leadY) * 0.2;
        if (!everAggroed) return;
        if (hasView()) {
            viewedAt = gp.ticks();
            sawPlayer = true;
        }
        if (gp.ticks() - viewedAt <= FOLLOWS) {
            seenX = x;
            seenY = y;
        }
    }

    /** From now on it fights. @param calls the others near it hear of it */
    private void startsToFight(boolean calls) {
        if (!hasHome) {
            homeX = noise > 0 ? postX : getCenterX();
            homeY = noise > 0 ? postY : getCenterY();
            hasHome = true;
        }
        everAggroed = onPath = true;
        alertTick = 60;
        viewedAt = gp.ticks();
        sawPlayer = false;
        seenX = gp.player.getCenterX();
        seenY = gp.player.getCenterY();
        if (calls) ai.Pack.call(gp, this, callsNearby);
    }

    /** It has lost the player: it goes where it saw them last, looks around there, and then home. */
    private void givesUp() {
        onPath = everAggroed = false;
        speed = defaultSpeed;
        if (isTrap() || isBoss()) return;
        comesFor(seenX, seenY);
        if (hasHome) {
            postX = homeX;
            postY = homeY;
        }
        hasHome = false;
    }

    /** One near it has found the player. */
    public boolean mayJoin() { return alive && !dying && !everAggroed && !fleeing && !guardMode && !remoteControlled && !isTrap() && !isBoss(); }

    public void joins() {
        if (joinsIn > 0) return;
        joinsIn = 10 + random.nextInt(22);
        provoked = Math.max(provoked, 240);
    }

    // ── Around the player ────────────────────────────────────────────────────

    private int round = random.nextBoolean() ? 1 : -1, roundFor, spotAt = -100, spotX, spotY;
    private boolean spot;

    /** While it waits for its turn it keeps its distance and goes slowly around the player. False if that is not the time for it. */
    private boolean prowls() {
        double far = distance();
        int ring = strike.waitsAt();
        if (!strike.holdsBack() || far > ring * 1.35 || !hasView()) return false;
        speed = defaultSpeed;
        if (--roundFor <= 0) {
            roundFor = 70 + random.nextInt(110);
            if (random.nextInt(3) == 0) round = -round;
        }
        double at = ai.Pack.side(gp, this, gp.tileSize * 5);
        if (circles && !ai.Pack.isBait(gp, this, gp.tileSize * 5)) {    // round to their back, the shorter way
            double toBack = ai.Pack.turn(ai.Pack.playerLooks(gp) + Math.PI - at);
            if (Math.abs(toBack) > 0.35) round = toBack > 0 ? 1 : -1;
            else round = 0;
        } else if (round == 0) round = 1;
        at += round * (circles ? 0.5 : 0.25);
        double dx = gp.player.getCenterX() + Math.cos(at) * ring - getCenterX(), dy = gp.player.getCenterY() + Math.sin(at) * ring - getCenterY();
        if (Math.hypot(dx, dy) < 4) walker().step(0, 0);
        else if (!walker().step(dx, dy)) round = -round;
        faceTowardPlayer();
        return true;
    }

    /** One of several comes from a side of its own. False if it is alone or there is no way. */
    private boolean takesItsSide() {
        if (strike == null || isBoss() || strike.angry()) return false;
        double far = distance();
        int ring = strike.waitsAt();
        if (far > gp.tileSize * 6 || far < ring * 1.2) return false;
        if (gp.ticks() - spotAt >= 12) {
            spotAt = gp.ticks();
            spot = hasView() && ai.Pack.others(gp, this, gp.tileSize * 6) > 0;
            if (spot) {
                double at = ai.Pack.side(gp, this, gp.tileSize * 6);
                spotX = gp.player.getCenterX() + (int) (Math.cos(at) * ring);
                spotY = gp.player.getCenterY() + (int) (Math.sin(at) * ring);
                spot = gp.pFinder.clear(this, getCenterX(), getCenterY(), spotX, spotY, true, false) && ai.Sight.isFree(gp, spotX, spotY, gp.player.getCenterX(), gp.player.getCenterY());
            }
        }
        if (!spot) return false;
        walker().go(spotX, spotY, false);
        return true;
    }

    // ── Guarding and dodging ─────────────────────────────────────────────────

    private static final int BROKEN = 80, HOP = 11;                     // ticks
    private int guardDown, hopLeft, hopReady;
    private double hopAngle;

    private boolean isGuarding() {
        if (guards == 0 || !everAggroed || fleeing || guardDown > 0 || remoteControlled || crowdControlTimer > 0 || distance() > gp.tileSize * 2.8) return false;
        return strike == null || (guards == 1 ? strike.isCovered() : !strike.running() && !strike.angry() && strike.sinceEnd() > 30);
    }

    @Override
    public int shields(boolean front, boolean breaks) {
        if (!front || !isGuarding()) return super.shields(front, breaks);
        if (isBoss()) breaks = gp.player.blowBreaks();
        if (!breaks) return guards;
        guardDown = BROKEN;
        if (strike != null) strike.staggered(BROKEN / 2);
        gp.playSE(audio.SFX.METAL, 1.4f, 0.6f);
        return 0;
    }

    @Override
    public void hasBlocked() {
        if (strike != null) strike.riposte();
    }

    /** It jumps aside from a charged blow. */
    @Override
    public boolean tryDodgeIncomingHit() {
        if (hopLeft > 0) return true;
        if (dodges == 0 || !gp.player.blowIsCharged() || !everAggroed || gp.ticks() < hopReady || strike != null && strike.running() || random.nextInt(100) >= dodges) return false;
        double out = ai.Pack.angle(gp, this);
        int side = random.nextBoolean() ? 1 : -1;
        for (int k = 0; k < 2; k++, side = -side) {
            hopAngle = out + side * Math.PI / 2.6;
            int far = gp.tileSize * 3 / 2;
            if (!gp.pFinder.clear(this, getCenterX(), getCenterY(), getCenterX() + (int) (Math.cos(hopAngle) * far), getCenterY() + (int) (Math.sin(hopAngle) * far), true, false)) continue;
            hopLeft = HOP;
            hopReady = gp.ticks() + 150;
            gp.playSE(audio.SFX.DASH, 0.6f, 1.3f);
            return true;
        }
        return false;
    }

    private void hops() {
        hopLeft--;
        int was = speed;
        speed = Math.max(3, gp.tileSize / 7);
        walker().step(Math.cos(hopAngle) * 99, Math.sin(hopAngle) * 99);
        speed = was;
        faceTowardPlayer();
    }

    private void setActionRanged() {
        if (shootCooldown > 0) shootCooldown--;

        int dx = getCenterX() - gp.player.getCenterX();
        int dy = getCenterY() - gp.player.getCenterY();
        double dist = distance() / gp.tileSize;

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

        if (everAggroed ? !loses() : notices()) {
            if (!everAggroed) startsToFight(true);
            onPath = true;
            boolean vanished = phasing && phasingCycleCounter < phasingCycleDuration / 2;
            if (vanished) {
                shootCooldown = Math.max(shootCooldown, 24);
                if (phasingCycleCounter == phasingCycleDuration / 4) comesBackElsewhere();
            }
            if (dist < fleeDist) tooNear++;
            else if (dist > fleeDist + 0.7) tooNear = 0;
            boolean atBay = tooNear > 45 || tooNear > 0 && gp.ticks() - hitAt < 50;     // no getting away: then it shoots right here
            if (atBay && shootCooldown > 26) shootCooldown = 26;
            if (shootCooldown <= AIMS && hasView() && (isInLine() || shootCooldown < AIMS && wasInLine) && (dist < preferredDist + 1.5 && dist >= fleeDist || atBay)) {
                wasInLine = true;
                digsIn = atBay;
                speed = 0;
                walker().step(0, 0);
                facePlayer(dx - (int) aheadX(), dy - (int) aheadY());
                tryShoot();
                return;
            }
            wasInLine = digsIn = false;
            if (shootCooldown < AIMS) shootCooldown = AIMS;
            if (dist < fleeDist) {
                speed = defaultSpeed + 1;
                walker().head(away() + (solidArea.hashCode() % 2 == 0 ? 1 : -1) * Math.PI / 3, 30); // back and to the side
            } else if (dist > preferredDist || !hasView()) {
                speed = defaultSpeed;
                searchPath(gp.player.getTileCol(), gp.player.getTileRow());
            } else {
                speed = defaultSpeed;
                getsInLine();
                facePlayer(dx, dy);
            }
        } else if (everAggroed) {
            digsIn = false;
            givesUp();
        } else {
            onPath = false;
            speed = defaultSpeed;
            randomMovement();
        }
    }

    private static final int AIMS = 20;                                 // ticks it stands still before it shoots
    private static final double SLANT = 0.36;                           // so much its shots may fly aside, for each pixel ahead
    private int tooNear, hitAt = -1000, shots, lineAt, lineX, lineY;
    private boolean wasInLine, digsIn;                                  // digsIn: it shoots although the player is right there, and blows do not push it

    /** How far the player will have got when the shot arrives. */
    private double aheadX() { return aimsAhead && projectile != null ? leadX * shotTakes() : 0; }
    private double aheadY() { return aimsAhead && projectile != null ? leadY * shotTakes() : 0; }
    private double shotTakes() { return Math.min(45, distance() / Math.max(1, projectile.speed)) + Math.max(0, shootCooldown); }

    /** From here a shot would hit. */
    private boolean isInLine() {
        double dx = Math.abs(gp.player.getCenterX() + aheadX() - getCenterX()), dy = Math.abs(gp.player.getCenterY() + aheadY() - getCenterY());
        return Math.min(dx, dy) <= Math.max(dx, dy) * SLANT + gp.tileSize / 6.0;
    }

    /** To where it can shoot from: beside, above or below the player. After two shots on another side. */
    private void getsInLine() {
        if (gp.ticks() > lineAt || Math.hypot(lineX - getCenterX(), lineY - getCenterY()) < gp.tileSize / 4.0) {
            if (shots < 2 && isInLine()) {                              // it only waits: some steps to and fro
                walker().step(0, 0);
                return;
            }
            boolean other = shots >= 2;
            shots = 0;
            lineAt = gp.ticks() + 100;
            double best = 1e9, now = ai.Pack.angle(gp, this), far = (fleeDist + preferredDist) / 2.0 * gp.tileSize + gp.tileSize / 4.0;
            lineX = getCenterX();
            lineY = getCenterY();
            for (int k = 0; k < 4; k++) {
                double a = k * Math.PI / 2, off = Math.abs(ai.Pack.turn(a - now));
                if (other && off < Math.PI / 4) continue;
                int x = gp.player.getCenterX() + (int) (Math.cos(a) * far), y = gp.player.getCenterY() + (int) (Math.sin(a) * far);
                double worth = off + random.nextDouble() * 0.4;
                if (worth >= best || !hasRoom(x, y)) continue;
                best = worth;
                lineX = x;
                lineY = y;
            }
        }
        walker().go(lineX, lineY, false);
    }

    /** It fits there, and the player can be seen from there. */
    private boolean hasRoom(int x, int y) {
        gfx.geom.Rect z = confinementZone;
        if (z != null && (x < z.x + gp.tileSize / 2 || y < z.y + gp.tileSize / 2 || x > z.x + z.width - gp.tileSize / 2 || y > z.y + z.height - gp.tileSize / 2)) return false;
        return gp.pFinder.fits(this, x, y) && ai.Sight.isFree(gp, x, y, gp.player.getCenterX(), gp.player.getCenterY());
    }

    /** One that fades out comes back beside or behind the player. */
    private void comesBackElsewhere() {
        if (!hasView() || guardMode) return;
        double back = ai.Pack.playerLooks(gp) + Math.PI;
        int first = random.nextInt(3);
        for (int k = 0; k < 3; k++) {
            double a = back + ((first + k) % 3 - 1) * Math.PI / 2, far = gp.tileSize * (fleeDist + 0.9);
            int x = gp.player.getCenterX() + (int) (Math.cos(a) * far), y = gp.player.getCenterY() + (int) (Math.sin(a) * far);
            if (!hasRoom(x, y) || !gp.pFinder.clear(this, gp.player.getCenterX(), gp.player.getCenterY(), x, y, true, true)) continue;
            int wasX = worldX, wasY = worldY;
            worldX += x - getCenterX();
            worldY += y - getCenterY();
            if (gp.eHandler.secrets.apart(this, gp.player)) {           // up on a hill, or below it
                worldX = wasX;
                worldY = wasY;
                continue;
            }
            tooNear = 0;
            faceTowardPlayer();
            return;
        }
    }

    /** It is gone for a moment when it changes its place. */
    @Override
    protected float fadedTo() {
        if (!isRanged() || !everAggroed) return super.fadedTo();
        return super.fadedTo() * Math.min(1f, Math.abs(phasingCycleCounter - phasingCycleDuration / 4) / 16f);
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
            double ax = gp.player.getCenterX() + aheadX() - getCenterX(), ay = gp.player.getCenterY() + aheadY() - getCenterY();
            boolean upright = direction == DIR_UP || direction == DIR_DOWN;
            double side = (upright ? ax : ay) / Math.max(gp.tileSize / 2.0, Math.abs(upright ? ay : ax));
            p.drift((float) Math.max(-SLANT, Math.min(SLANT, side)));
            shots++;
            tooNear = 0;
            digsIn = false;
            gp.projectilesList.add(p);
            shootCooldown = shootCooldownMax;
            if (moves != null) moves.shoots();
        }
    }

    void facePlayer(int dx, int dy) {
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
        if (looksFor == 0 && !there && noise < (goesBack ? 3 * GOES_MOST : GOES_MOST) && !walker().cannotGetThere()) {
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

    private static final int RUNS_ALONE = 150, AT_BAY = 300;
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
        } else if (everAggroed && onPath && !isBored() && provoked > 0) {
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
