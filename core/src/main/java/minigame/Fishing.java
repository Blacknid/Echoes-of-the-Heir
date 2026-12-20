package minigame;

import java.util.Random;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.input.InputBindings;
import util.ResourceCache;

/**
 * Fishing at the shore of any water whose map is in fish.json. One sees the fish: aim, throw near one, wait until it has
 * made up its mind, pull, and bring it in. How it looks in the windows is in {@link FishingLook}.
 */
public final class Fishing extends MiniGame {

    public static final String ROD = "fishing_rod";
    private static final int THROW = 26, BITE = 48, LAND = 40;

    enum Phase { AIM, THROW, WAIT, BITE, REEL, LAND, SHOW }

    Random random = new Random();
    Phase phase = Phase.AIM;
    /** Ticks in this phase. */
    int t;
    /** best: the heaviest of its kind before this one. Weights are in grams. */
    int grams, best;
    int dirX, dirY;                                                 // where the water is
    float power;
    boolean record, first, trophy;
    FishBook.Fish fish;
    ReelRules reel;
    Shoal.Shadow biter;
    String title = "", line = "";

    private int bob, pecks, turn, coins, facing, baseX, baseY, nearest, farthest;
    private double floatX, floatY, hookX, hookY, landX, landY;
    private boolean spot, held, comes, slipped;
    private final Shoal shoal;
    private final FishingLook look;

    Fishing(Games games) {
        super(games);
        shoal = new Shoal(gp);
        look = new FishingLook(this);
    }

    @Override public String id() { return "fishing"; }
    @Override protected String[] rules() { return new String[] { "Hold to lift the net, let go to lower it.", "Keep the fish inside!" }; }

    // ── Where one can fish ───────────────────────────────────────────────────

    /** While walking around: is there water ahead? */
    void look() {
        if (gp.gameState != main.GamePanel.playState) { spot = false; return; }
        if (gp.ticks() % 5 == 0) {
            spot = findSpot();
            if (spot && catchesLeft() > 0) gather();
            else if (!shoal.all.isEmpty() && (gp.mapEditor.isActive() || farAway() || catchesLeft() == 0)) shoal.all.clear();
        }
        shoal.tick(this::water, null);
    }

    private boolean farAway() {
        Shoal.Shadow s = shoal.all.get(0);
        return Math.hypot(s.x - gp.player.getCenterX(), s.y - gp.player.getCenterY()) > gp.tileSize * 13;
    }

    /** A few fish where the float could land. */
    private void gather() {
        int want = Math.min(3, catchesLeft());
        if (!shoal.all.isEmpty() && farAway()) shoal.all.clear();
        if (shoal.all.size() >= want) return;
        int d = (nearest + farthest) / 2;
        shoal.add(baseX + dirX * d, baseY + dirY * d, 0, gp.tileSize * 5 / 2, 9 + random.nextInt(7), this::water);
    }

    public boolean canStart() { return spot && games.running() == null; }
    public int catchesLeft() { return games.left(gp.mapManager.currentMapId, FishBook.perMap()); }

    private boolean findSpot() {
        if (gp.player == null || gp.player.isSwimming || gp.mapEditor.isActive() || gp.player.playerDying || gp.player.countOf(ROD) == 0) return false;
        if (!games.allowed() || !FishBook.has(gp.mapManager.currentMapId)) return false;
        int ts = gp.tileSize, dx = 0, dy = 0;
        switch (gp.player.direction) {
            case Entity.DIR_UP -> dy = -1;
            case Entity.DIR_DOWN -> dy = 1;
            case Entity.DIR_LEFT -> dx = -1;
            default -> dx = 1;
        }
        int x = gp.player.getCenterX(), y = gp.player.worldY + ts * 5 / 8, step = ts / 8, from = -1;
        for (int d = ts / 4; d <= ts * 7 / 4 && from < 0; d += step) if (water(x + dx * d, y + dy * d)) from = d;
        if (from < 0) return false;
        int to = from;
        while (to < from + ts * 9 / 2 && water(x + dx * (to + step), y + dy * (to + step))) to += step;
        if (to - from < ts * 5 / 8) return false;                       // a puddle
        for (Entity m : gp.monster) if (m != null && m.alive && !m.dying && Math.hypot(m.getCenterX() - x, m.getCenterY() - y) < ts * 7) return false;
        baseX = x;
        baseY = y;
        dirX = dx;
        dirY = dy;
        farthest = Math.min(to - step, from + ts * (dy != 0 ? 3 : 4));  // must still be on the screen
        nearest = Math.min(from + ts * 5 / 8, farthest);
        return true;
    }

    private boolean water(int x, int y) {
        int c = Math.floorDiv(x, gp.tileSize), r = Math.floorDiv(y, gp.tileSize);
        if (gp.eHandler.secrets.hasWays() && gp.eHandler.secrets.isOnWay(x, y)) return false;
        return gp.weather.isWater(c, r) || gp.eHandler.isInWaterZone(x - 2, y - 2, 4, 4) && !gp.weather.isCovered(c, r);
    }

    /** The key was pressed at the shore. */
    public void start() {
        if (!canStart()) return;
        if (catchesLeft() == 0) {
            gp.ui.addMessage("The water is quiet. Come back later.", T.dim());
            spot = false;
            return;
        }
        gp.player.attacking = false;
        facing = gp.player.direction;
        games.start(this);
        aim();
    }

    /** As long as the key is down the arm goes back and the mark on the water moves. */
    private void aim() {
        gp.player.direction = facing;
        phase = Phase.AIM;
        t = 0;
        power = 0;
        fish = null;
        biter = null;
        comes = false;
        gather();
    }

    private void cast() {
        phase = Phase.THROW;
        t = 0;
        held = true;
        int d = Math.round(nearest + (farthest - nearest) * power);
        floatX = baseX + dirX * d + (dirX == 0 ? random.nextInt(9) - 4 : 0);
        floatY = baseY + dirY * d + (dirY == 0 ? random.nextInt(9) - 4 : 0);
        gp.playSE(SFX.WEAPON_SWING, 0.5f, 1.45f - power * 0.35f);
    }

    /** The game ends, in whatever way. */
    @Override void over() {
        gp.player.direction = facing;
        biter = null;
        bob = 0;
    }

    // ── One tick ─────────────────────────────────────────────────────────────

    @Override public void tick() {
        t++;
        if (!games.held()) held = false;
        shoal.tick(this::water, phase == Phase.WAIT || phase == Phase.BITE || phase == Phase.REEL ? biter : null);
        switch (phase) {
            case AIM -> {
                if (!games.held()) { cast(); break; }
                power = 1 - Math.abs(t % 110 / 55f - 1);
                if (t % 11 == 0) gp.playSE(SFX.MENU_CURSOR, 0.25f, 0.8f + power * 0.8f);
            }
            case THROW -> {
                if (t < THROW) break;
                splash(0.6f);
                phase = Phase.WAIT;
                t = 0;
            }
            case WAIT -> waiting();
            case BITE -> {
                bob = 3 + t / 4 % 2;
                if (t % 12 == 0) Bits.ring(gp, (int) floatX, (int) floatY, 20);
                if (t > BITE) { scare(); away("Too late. It took the bait."); }
            }
            case REEL -> reeling(games.held() && !held);
            case LAND -> { if (t >= LAND) caught(); }
            case SHOW -> {
                if (fish == null) break;
                if (t < 34 && t % 4 == 0 && grams > 0) gp.playSE(SFX.MENU_CURSOR, 0.3f, 0.8f + t / 40f);
                if (t == 34 && (trophy || record || first)) gp.playSE(trophy || fish.rarity() == FishBook.Rarity.LEGENDARY ? SFX.VICTORY : SFX.GOT_GEM, 0.7f, 1.1f);
            }
        }
    }

    /** A fish notices the float, comes, pecks at it once or more, and then bites. */
    private void waiting() {
        boolean rain = gp.eManager.isRainy();
        if (biter == null) {
            bob = 0;
            if (t < (rain ? 24 : 45)) return;
            fish = FishBook.next(gp.mapManager.currentMapId, gp.eManager.isNight(), rain, power, random);
            if (fish == null) { away("Nothing lives here."); return; }
            weigh();
            for (Shoal.Shadow s : shoal.all) {
                double d = Math.hypot(s.x - floatX, s.y - floatY);
                if (!s.leaving && d < gp.tileSize * 2.5 && (biter == null || d < Math.hypot(biter.x - floatX, biter.y - floatY))) biter = s;
            }
            if (biter == null) biter = shoal.add((int) floatX, (int) floatY, 40, gp.tileSize * 2, 10, this::water);
            if (biter == null) biter = shoal.add((int) floatX, (int) floatY, 0, 6, 10, this::water);
            if (biter == null) { away("Nothing bites here."); return; }
            biter.length = fish.junk() ? 8 : Math.round(8 + fish.strength() * 1.6f + fish.size(grams) * 5);
            pecks = 1 + random.nextInt(rain ? 2 : 3);
            comes = true;
            turn = 0;
            return;
        }
        double dx = floatX - biter.x, dy = floatY - biter.y, d = Math.hypot(dx, dy), nose = biter.length * 0.8;
        bob = !comes && turn > 26 ? 1 : 0;                              // it only touched it
        if (comes) {
            biter.wantAngle = Math.atan2(dy, dx);
            biter.speed = d > 60 ? 1.1 : d > nose + 18 ? 0.55 : 1.5;    // comes, slows down, looks, and darts at it
            if (d > nose + 8 && d < nose + 18 && turn < 26) { turn++; biter.speed = 0.06; }
            if (d > nose + 2) { shoal.forward(biter); return; }
            if (pecks-- > 0) {
                comes = false;
                turn = 34 + random.nextInt(36);
                gp.playSE(SFX.DROP + random.nextInt(3), 0.6f, 1.2f);
                Bits.ring(gp, (int) floatX, (int) floatY, 18);
            } else {
                phase = Phase.BITE;
                t = 0;
                splash(0.9f);
                gp.playSE(SFX.STEP_WATER, 1f, 0.7f);
            }
        } else {                                                        // backs off a little, still looking at it
            biter.swim += 0.12;
            if (d < nose + 22) {
                biter.x -= dx / Math.max(1, d) * 0.8;
                biter.y -= dy / Math.max(1, d) * 0.8;
            }
            if (--turn <= 0) { comes = true; turn = 0; }
        }
    }

    /** How heavy it is. Really big ones are seldom, and stay far from the shore. */
    private void weigh() {
        float u = (float) Math.pow(random.nextFloat(), 1.7 - power * 0.6);
        grams = fish.junk() ? 0 : fish.from() + Math.round(u * (fish.to() - fish.from()));
        coins = fish.id().equals("coins") ? fish.from() + random.nextInt(fish.to() - fish.from() + 1) : 0;
        trophy = fish.trophy(grams);
        landX = baseX + dirX * Math.max(nearest - 24, 20);
        landY = baseY + dirY * Math.max(nearest - 24, 20);
    }

    private void reeling(boolean hold) {
        ReelRules.Mood was = reel.mood;
        reel.tick(hold);
        boolean leaps = reel.mood == ReelRules.Mood.LEAP, runs = reel.mood == ReelRules.Mood.RUN;
        double near = Math.max(-0.25, (reel.close - 32) / 68), side = Math.sin(t * 0.045) * (runs ? 34 : 16) * (1 - Math.max(0, near) * 0.6);
        double mx = (floatX + (landX - floatX) * near + Math.abs(dirY) * side - hookX) * 0.09;
        double my = (floatY + (landY - floatY) * near + Math.abs(dirX) * side * 0.7 - hookY) * 0.09;
        hookX += mx;
        hookY += my;
        biter.seen = leaps ? 0 : 1;
        if (!leaps) {
            if (Math.hypot(mx, my) > 0.15) biter.wantAngle = Math.atan2(my, mx);
            biter.angle += Math.max(-0.14, Math.min(0.14, Math.IEEEremainder(biter.wantAngle - biter.angle, Math.PI * 2)));
            biter.swim += runs ? 0.42 : 0.22;
            biter.x = hookX;
            biter.y = hookY;
            if (reel.inside() && t % Math.max(5, 12 - (int) (reel.close / 14)) == 0) gp.playSE(SFX.MENU_CURSOR, 0.3f, 0.7f + reel.close / 110f);
            if (t % (runs ? 7 : 24) == 0) splash(runs ? 0.5f : 0.3f);
        } else if (!reel.gaveLine && !slipped) {
            slipped = true;
            gp.playSE(SFX.CREAK, 0.7f, 1.5f);
        }
        if (reel.mood != was) {
            if (leaps || was == ReelRules.Mood.LEAP) {
                gp.playSE(SFX.STEP_WATER + 1, 1f, 0.65f);
                Bits.splash(gp, (int) hookX, (int) hookY, leaps ? -Math.PI / 2 : Math.PI / 2);
                if (leaps) slipped = false;
                else if (reel.gaveLine) gp.playSE(SFX.GOT_GEM, 0.35f, 1.5f);
            }
            if (runs) gp.playSE(SFX.SWING_HEAVY, 0.35f, 1.6f);
        }
        if (reel.caught()) {
            phase = Phase.LAND;
            t = 0;
            shoal.all.remove(biter);
            Bits.splash(gp, (int) hookX, (int) hookY, Math.atan2(gp.player.worldY - hookY, gp.player.getCenterX() - hookX));
            gp.playSE(SFX.STEP_WATER, 1f, 0.65f);
            gp.playSE(SFX.SWING_HEAVY, 0.5f, 1.2f);
            gp.player.direction = Entity.DIR_DOWN;                      // look, everybody!
        } else if (reel.gone()) {
            scare();
            away("It got away.");
        }
    }

    private void splash(float loud) {
        boolean hooked = phase == Phase.REEL;
        gp.playSE(SFX.STEP_WATER + random.nextInt(3), loud, 0.9f + random.nextFloat() * 0.3f);
        Bits.foam(gp, (int) (hooked ? hookX : floatX), (int) (hooked ? hookY : floatY), loud > 0.5f ? 5 : 2);
    }

    private void scare() {
        for (Shoal.Shadow s : shoal.all) if (s == biter || random.nextInt(3) == 0) shoal.flee(s, baseX, baseY);
        biter = null;
    }

    private void away(String why) {
        title = why;
        line = "";
        first = record = trophy = false;
        grams = 0;
        fish = null;
        show();
    }

    private void show() {
        phase = Phase.SHOW;
        t = 0;
        held = true;
        chosen = catchesLeft() > 0 ? 0 : 1;
    }

    private void caught() {
        games.use(gp.mapManager.currentMapId);
        games.add(id(), "played", 1);
        record = first = false;
        if (fish.id().equals("coins")) {
            gp.player.coin += coins;
            title = "A small purse!";
            line = "+" + coins + " coins";
        } else {
            Entity got = data.ItemFactory.create(gp, fish.id());
            gp.player.take(fish.id());
            title = got == null ? fish.id() : got.name;
            line = fish.junk() ? "Somebody lost that." : "";
            if (!fish.junk()) {
                first = games.record("fish", fish.id()) == 0;
                games.add("fish", fish.id(), 1);
                best = games.record("fishg", fish.id());
                record = games.best("fishg", fish.id(), grams) && best > 0;
                if (trophy) games.add("fishtrophy", fish.id(), 1);
                games.wishes.caught(fish, grams);
            }
        }
        gp.playSE(SFX.GOT_GEM, 0.8f, 1.1f);
        show();
    }

    // ── Keys ─────────────────────────────────────────────────────────────────

    @Override public void confirm() {
        switch (phase) {
            case WAIT -> { if (t > 12) { scare(); away("Too soon. There was nothing yet."); } }
            case BITE -> {
                reel = new ReelRules(fish.strength(), random);
                phase = Phase.REEL;
                t = 0;
                bob = 2;
                held = false;
                hookX = floatX;
                hookY = floatY;
                gp.playSE(SFX.SWING_HEAVY, 0.5f, 1.4f);
                Bits.splash(gp, (int) floatX, (int) floatY, -Math.PI / 2);
            }
            case SHOW -> { if (t > 14) press(chosen); }
            default -> { }
        }
    }

    void press(int i) {
        if (i == 0 && catchesLeft() > 0) aim();
        else games.end();
    }

    @Override public void move(int dx, int dy) {
        if (phase != Phase.SHOW || catchesLeft() == 0) return;
        chosen = 1 - chosen;
        gp.playSE(SFX.MENU_CURSOR);
    }

    @Override public void click(int x, int y) {
        if (phase == Phase.SHOW) px.click(x, y); else confirm();
    }

    @Override public void interrupted() {
        gp.ui.addMessage("You drop the line.", T.red());
        games.end();
    }

    // ── In the world ─────────────────────────────────────────────────────────

    private static final Color WOOD = new Color(122, 76, 40), WOOD_HI = new Color(168, 112, 58), DARK = new Color(36, 20, 14);
    private static final Color LINE = new Color(230, 236, 242), RED = new Color(224, 72, 60), WHITE = new Color(255, 244, 220), RING = new Color(214, 236, 246);

    private int screenX(double wx) { return (int) Math.floor(wx / 2) * 2 - gp.viewLeft(); }
    private int screenY(double wy) { return (int) Math.floor(wy / 2) * 2 - gp.viewTop(); }

    private void dot(GdxRenderer g2, double wx, double wy, int w, int h, Color c) {
        g2.setColor(c);
        g2.fillRect(screenX(wx), screenY(wy), w * 2, h * 2);
    }

    static Color colorOf(FishBook.Rarity r) {
        return switch (r) {
            case COMMON -> new Color(206, 190, 160);
            case UNCOMMON -> new Color(126, 200, 112);
            case RARE -> new Color(110, 178, 240);
            case LEGENDARY -> new Color(255, 190, 70);
        };
    }

    private static Sprite picture(FishBook.Fish f) {
        if (f == null) return null;
        if (f.id().equals("coins")) return ResourceCache.loadImageIfPresent("/res/ui/hud/coin.png");
        return ResourceCache.loadImageIfPresent((f.junk() && !f.id().equals("old_boot") ? "/res/materials/" : "/res/fish/") + f.id() + ".png");
    }

    private boolean isRunning() { return games.running() == this; }

    /** Below everybody: the fish in the water, and where the float will land. */
    void drawOnWater(GdxRenderer g2) {
        if (!shoal.all.isEmpty()) shoal.draw(g2, this::water);
        if (!isRunning() || phase != Phase.AIM) return;
        double d = nearest + (farthest - nearest) * power, x = baseX + dirX * d, y = baseY + dirY * d;
        g2.setAlpha(0.8f);
        int r = 5 + t / 10 % 2;
        for (int cx = -1; cx <= 1; cx += 2) for (int cy = -1; cy <= 1; cy += 2) {
            dot(g2, x + cx * r * 2 - (cx > 0 ? 4 : 0), y + cy * r * 1.4, 3, 1, WHITE);
            dot(g2, x + cx * r * 2, y + cy * r * 1.4 - (cy > 0 ? 2 : 0), 1, 2, WHITE);
        }
        dot(g2, x - 1, y, 1, 1, RED);
        g2.setAlpha(1f);
    }

    /** Right before the player is drawn: what is held up stands behind them. */
    void drawBehindPlayer(GdxRenderer g2) {
        if (!isRunning() || fish == null || phase != Phase.SHOW && phase != Phase.LAND) return;
        int x = gp.player.getCenterX(), y = gp.player.worldY - 2;
        if (phase == Phase.LAND) {
            if (t > LAND / 2) flying(g2, x, y);
            return;
        }
        if (fish.rarity().ordinal() > 0 || trophy) rays(g2, x, y);
        boolean struggles = !fish.junk() && (t % 130 < 46 || t < 60);   // then it rests, and struggles again
        Wriggle.draw(g2, picture(fish), screenX(x), screenY(y - Math.min(8, t) + (struggles ? t / 4 % 2 * 2 : 0)), 2, false,
                t * (struggles ? 0.55 : 0.16), fish.junk() ? 0 : struggles ? 2.6 : 0.7, 0);
    }

    private void rays(GdxRenderer g2, int x, int y) {
        Color c = colorOf(fish.rarity());
        int rays = fish.rarity().ordinal() > 1 || trophy ? 12 : 7, far = Math.min(22, 8 + t / 2);
        for (int i = 0; i < rays; i++) {
            double a = i * Math.PI * 2 / rays + t * 0.008;
            for (int k = 8; k < far; k++) {
                if ((k + i * 3 + t / 6) % 4 == 0) continue;
                g2.setAlpha(0.6f * (1 - k / 24f));
                dot(g2, x + Math.cos(a) * k * 3, y + Math.sin(a) * k * 2.6, k < 13 ? 1 : 2, k < 13 ? 1 : 2, c);
            }
        }
        g2.setAlpha(1f);
    }

    /** Out of the water, in a high bow into the player's hands. */
    private void flying(GdxRenderer g2, int x, int y) {
        double u = Math.min(1, t / (double) LAND), fx = hookX + (x - hookX) * u, fy = hookY + (y - 8 - hookY) * u - Math.sin(u * Math.PI) * 84;
        Wriggle.draw(g2, picture(fish), screenX(fx), screenY(fy), 2, x > hookX, t * 0.7, fish.junk() ? 0 : 2.5, (0.5 - u) * (fish.junk() ? 0 : 1.1));
    }

    private double leapX() { return (reel.since / (double) ReelRules.LEAP - 0.5) * 30; }
    private double leapY() { return -Math.sin(reel.since * Math.PI / ReelRules.LEAP) * 58; }
    private boolean leaps() { return phase == Phase.REEL && reel.mood == ReelRules.Mood.LEAP; }

    @Override public void drawInWorld(GdxRenderer g2) {
        if (phase == Phase.SHOW) return;
        tackle(g2, 1f, 0.75f, true);
        if (phase == Phase.LAND && t <= LAND / 2) flying(g2, gp.player.getCenterX(), gp.player.worldY - 2);
        if (leaps()) Wriggle.draw(g2, picture(fish), screenX(hookX + leapX()), screenY(hookY + leapY()), 2, true, reel.since * 0.6, fish.junk() ? 0 : 3,
                fish.junk() ? 0 : (0.5 - reel.since / (double) ReelRules.LEAP) * 1.3);
    }

    /** Rod, line and float. In the dark line and float are drawn once more over the night, or nobody could see the bite. */
    void tackle(GdxRenderer g2, float floats, float lines, boolean rod) {
        g2.setAlpha(1f);
        int sx = dirX, sy = dirY;
        boolean fights = phase == Phase.REEL || phase == Phase.BITE, leaps = leaps();
        int hx = gp.player.getCenterX() + (sx == 0 ? 10 : sx * 10), hy = gp.player.worldY + gp.tileSize / 2 + 6;
        float back = phase == Phase.AIM ? 0.4f + power * 0.8f : phase == Phase.THROW ? Math.max(0, 1 - t / 10f) : phase == Phase.LAND ? 0.8f : fights ? 0.22f : 0;
        double angle = Math.toRadians(sx != 0 ? 42 + back * 80 : sy < 0 ? 78 + back * 20 : 38 + back * 60);
        double bend = phase == Phase.THROW && t < 14 ? -0.03 : phase != Phase.REEL ? 0 : leaps ? reel.gaveLine ? 0.004 : 0.055 : (reel.inside() ? 0.042 : 0.03) + t / 3 % 2 * 0.004;
        double ex = hx, ey = hy;
        for (int i = 0; i < 17; i++) {
            double a = angle - i * bend, wx = hx + Math.round(Math.cos(a) * i * 2) * (sx < 0 ? -1 : 1), wy = hy - Math.round(Math.sin(a) * i * 2);
            if (rod && (sy >= 0 || i > 3)) {
                dot(g2, wx, wy + 2, 1, 1, DARK);
                dot(g2, wx, wy, 1, 1, i < 4 ? DARK : i % 3 == 0 ? WOOD_HI : WOOD);
            }
            ex = wx;
            ey = wy;
        }
        if (phase == Phase.SHOW || phase == Phase.AIM || phase == Phase.LAND || phase == Phase.THROW && t < 8) return;
        double u = phase == Phase.THROW ? (t - 8) / (double) (THROW - 8) : 1;
        double toX = (phase == Phase.REEL ? hookX : floatX) + (leaps ? leapX() + 18 : 0), toY = (phase == Phase.REEL ? hookY : floatY) + (leaps ? leapY() : 0);
        double fx = ex + (toX - ex) * u, fy = ey + (toY - ey) * u - Math.sin(u * Math.PI) * (46 + power * 30);
        double sag = leaps && reel.gaveLine ? 22 : fights ? 2 : phase == Phase.THROW ? 4 : 12;
        boolean shakes = phase == Phase.REEL && !leaps && !reel.inside();
        g2.setAlpha(lines);
        int n = Math.max(8, (int) Math.hypot(fx - ex, fy - ey) / 3);
        for (int i = 0; i <= n; i++) {
            double v = i / (double) n;
            dot(g2, ex + (fx - ex) * v, ey + (fy - ey) * v + Math.sin(v * Math.PI) * sag + (shakes && (i + t) % 6 < 2 ? 2 : 0), 1, 1, shakes ? RED : LINE);
        }
        if (phase != Phase.REEL) drawFloat(g2, fx, fy, floats);         // else it is under water with the fish
        g2.setAlpha(1f);
    }

    private void drawFloat(GdxRenderer g2, double fx, double fy, float alpha) {
        int wave = t % 70;
        if (phase != Phase.THROW && (wave < 28 || phase != Phase.WAIT)) {
            int r = 4 + (phase == Phase.WAIT ? wave / 4 : t / 2 % 9);
            g2.setAlpha(alpha * Math.max(0.1f, 0.55f - r * 0.045f));
            dot(g2, fx - r * 2, fy + 4, 2, 1, RING);
            dot(g2, fx + r * 2 - 2, fy + 4, 2, 1, RING);
            dot(g2, fx - r, fy + 4 - r / 2 - 1, r, 1, RING);
            dot(g2, fx - r, fy + 4 + r / 2 + 1, r, 1, RING);
        }
        g2.setAlpha(alpha);
        int sink = phase == Phase.THROW ? 0 : bob + (phase == Phase.WAIT && time / 24 % 2 == 0 ? 1 : 0), tall = Math.max(0, 5 - sink);
        if (tall == 0) return;
        dot(g2, fx - 4, fy - 6 + sink * 2, 4, tall + (phase == Phase.THROW ? 1 : 0), DARK);
        dot(g2, fx - 2, fy - 4 + sink * 2, 2, Math.min(2, tall), RED);
        if (tall > 3) dot(g2, fx - 2, fy + sink * 2, 2, 1, WHITE);
    }

    // ── Over the world ───────────────────────────────────────────────────────

    @Override public void draw(GdxRenderer g2) {
        if (gp.eManager.hasDayAndNight() && gp.eManager.dayState != gp.eManager.day && phase != Phase.SHOW) tackle(g2, 0.7f, 0.22f, false);
        begin(g2);
        look.draw(g2);
        px.end();
    }

    /** The small hint over the player at the shore. */
    public void drawHint(GdxRenderer g2) {
        if (!canStart() || gp.nearbyInteractable != null) return;
        begin(g2);
        String key = gp.keyHints.key(gp.keyH.onController ? InputBindings.INTERACT : InputBindings.FISH), text = catchesLeft() > 0 ? "Fish" : "Quiet water";
        int kw = ui.KeyHints.width(px, key), w = kw + px.textWidth(text) + 14;
        int x = (gp.player.worldX + gp.tileSize / 2 - gp.viewLeft()) / px.p - w / 2, y = (gp.player.worldY - gp.viewTop()) / px.p - 22;
        px.box(x, y, w, 20, T.panel(), T.edgeLo());
        ui.KeyHints.cap(px, key, x + 4, y + 4, false);
        px.text(text, x + kw + 9, y + 7, catchesLeft() > 0 ? T.text() : T.dim());
        px.end();
    }
}
