package entity;

import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ObjectPool.Poolable;

public class Particle extends Entity implements Poolable {

    Entity generator;
    Color color;
    int size;
    int xd;
    int yd;
    int style = STYLE_DEFAULT;
    int initialLife;
    float fx;
    float fy;
    float velocityX;
    float velocityY;

    public static final int STYLE_DEFAULT = 0;
    public static final int STYLE_BLOOD = 1;
    public static final int STYLE_HIT = 2;
    public static final int STYLE_DUST = 3;
    public static final int STYLE_SPARK = 4;
    public static final int STYLE_TRAIL = 5;
    public static final int STYLE_BOB = 6;
    // Static one-shot stamp at a fixed world point (e.g. Strike_impact.png where a swing hit a wall/
    // object), no movement, no tumble. Plays through `frames` (if set) as a simple flipbook over its
    // lifetime, else just shows `image` and fades.
    public static final int STYLE_IMPACT = 8;
    // Water droplet: quick outward burst that arcs under gravity and falls back down (unlike STYLE_BOB's
    // gentle rise), used for swim dashes instead of the dust bob burst.
    public static final int STYLE_SPLASH = 9;

    /** A piece of something broken: {@link #frames} holds its angles. See {@link Bits}. */
    static final int STYLE_PIECE = 10;
    /** What a drop leaves on the ground. */
    static final int STYLE_SPOT = 11;
    /** Light that flies to the player. */
    static final int STYLE_EXP = 12;
    static final int STYLE_RING = 13, STYLE_FOAM = 14;         // on the water
    static final int STYLE_FLASH = 15;
    static final int STYLE_SEED = 16;

    int px;              // size of one art pixel
    float z, vz;         // height above the ground, and how fast it rises
    float turn, spin;
    int waits;           // STYLE_EXP: ticks before it sets off
    int wide, tall;      // STYLE_FLASH: size of the picture
    boolean big, light;
    private boolean bounced;
    boolean part, clay;  // STYLE_PIECE: cut out of the thing itself, see Bits.fallApart
    float heavy, slides; // ... 0 to 1; how it turns while it slides over the ground
    map.Brink brink;     // the hill it is up on
    private map.Brink.Fall fell; // over its edge
    private map.Brink behind; // the hill it fell behind
    private int from, stuck; // ... and from how high; ticks in the wall at the foot
    private boolean floats, deep;                               // on the water; in the pit of a cracked floor
    java.util.List<Sprite[]> chips; // ... what splits off when it lands

    public Sprite image;
    public Sprite[] frames; // STYLE_IMPACT: optional flipbook, played once over the particle's life

    private static final Color WHITE = new Color(255, 255, 255), BLACK = new Color(0, 0, 0), DUST = new Color(206, 190, 160);

    public Particle(GamePanel gp, Entity generator, Color color, int size, int speed, int maxLife, int xd, int yd) {

        super(gp);

        this.generator = generator;
        this.color = color;
        this.size = size;
        this.speed = speed;
        this.maxLife = maxLife;
        this.xd = xd;
        this.yd = yd;
        this.style = STYLE_DEFAULT;

        life = maxLife;
        initialLife = maxLife;
        // Only set world coordinates if generator is provided
        if (generator != null) {
            int offset = (gp.tileSize / 2) - (size / 2);
            worldX = generator.worldX + offset;
            worldY = generator.worldY + offset;
            fx = worldX;
            fy = worldY;
        }
    }

    /**
     * Throw it from a point on the ground, z above it. From then on fx, fy is the point on the ground below it.
     * Speeds are world pixels a tick; px is the size of one art pixel.
     */
    void launch(int style, Color color, double x, double y, double z, double vx, double vy, double vz, int lifeTicks, int px) {
        generator = null;
        this.style = style;
        this.color = color;
        this.px = px;
        this.z = (float) z;
        this.vz = (float) vz;
        size = 0;
        fx = (float) x;
        fy = (float) y;
        velocityX = (float) vx;
        velocityY = (float) vy;
        life = initialLife = lifeTicks;
        alive = true;
        worldX = (int) fx;
        worldY = (int) fy;
        solidArea.x = solidArea.width = solidArea.height = 0;   // sorted by the point on the ground
        solidArea.y = gp.tileSize;
        depthSortYOffset = -gp.tileSize;
    }

    /** Falls to the ground, with a shadow below it. */
    private boolean falls() {
        return style == STYLE_PIECE || style == STYLE_BLOOD || style == STYLE_SPLASH || style == STYLE_EXP || style == STYLE_HIT || style == STYLE_DEFAULT;
    }

    private boolean onTheGround() { return style == STYLE_SPOT || style == STYLE_RING || style == STYLE_FOAM; }

    /** It has come down: under everybody, like the ground. */
    private boolean lies() { return style == STYLE_PIECE && z <= 0f && vz == 0f && waits <= 0; }
    /** In the air, above a point on the ground: sorted there. */
    public boolean isAbove() { return falls(); }

    public void update() {
        if (style == STYLE_PIECE && waits > 0) {                // the moment of the blow
            waits--;
            return;
        }
        if (lies() && life > 4) Bits.kicked(gp, this);
        if (falls()) {
            fall();
        } else {
            fx += velocityX;
            fy += velocityY;
            switch (style) {
                case STYLE_SPARK -> { velocityX *= 0.85f; velocityY *= 0.85f; }
                case STYLE_TRAIL -> { velocityX *= 0.92f; velocityY = velocityY * 0.92f - 0.04f; }
                case STYLE_BOB   -> { velocityX *= 0.88f; velocityY = velocityY * 0.90f - 0.06f; }
                case STYLE_SEED  -> { z = Math.max(2f, z + vz * (float) Math.sin(life * 0.07 + size)); velocityY *= 0.98f; velocityX += (gp.weather.lean(worldX, worldY) * 1.4f + Math.signum(velocityX) * 0.3f - velocityX) * 0.02f; }
                case STYLE_DUST  -> { velocityX *= 0.92f; velocityY *= 0.92f; z += 0.12f; }
                default -> { }
            }
        }
        worldX = (int) fx;
        worldY = (int) fy;
        if (--life <= 0) alive = false;
    }

    private void fall() {
        if (style == STYLE_EXP && --waits <= 0) {               // to the player, faster and faster
            float dx = gp.player.getCenterX() - fx, dy = gp.player.getCenterY() + 10 - fy, far = (float) Math.hypot(dx, dy);
            float pace = Math.min(11f, 1.5f - waits * 0.28f);
            z += (10 - z) * 0.1f;
            if (far <= pace + 6) {
                alive = false;
                gp.player.gotExperience();
                return;
            }
            fx += dx / far * pace;
            fy += dy / far * pace;
            return;
        }
        if (deep) {
            fx += velocityX *= 0.9f;
            fy += velocityY *= 0.9f;
            turn += spin;
            return;
        }
        boolean moves = velocityX != 0f || velocityY != 0f;
        if (fell != null && stuck < 60 && (blocked(gp, fx, fy) || brink == null && map.Brink.isRock(gp, (int) fx, (int) fy))) { // it came down at the wall: out of it
            stuck++;
            fx += fell.x() * 1.5f + velocityX * 0.3f;
            fy += fell.y() * 1.5f;
        } else if (moves) {
            if (style == STYLE_PIECE) {                         // off the walls
                if (stops(fx + velocityX, fy)) velocityX *= -0.5f;
                if (stops(fx, fy + velocityY)) velocityY *= -0.5f;
            }
            fx += velocityX;
            fy += velocityY;
        }
        if (brink != null) goesOver();
        if (behind != null && (z <= 0f || behind.hides(fell, (int) fx, (int) (fy - z), (int) (from - z)))) {
            alive = false;
            return;
        }
        if (z > 0f || vz > 0f) {
            z += vz;
            vz -= light ? 0.07f : 0.26f;
            if (light) {                                        // a leaf sails from side to side
                vz = Math.max(vz, fell == null ? -0.55f : -1.3f);
                velocityX = velocityX * 0.96f + (float) Math.sin(life * 0.14) * 0.05f;
                velocityY *= 0.94f;
            }
            turn += spin;
            if (z > 0f) return;
            z = 0f;
            land();
        } else if (moves) {
            velocityX *= part ? 0.86f : 0.8f;
            velocityY *= part ? 0.86f : 0.8f;
            turn += slides;
            slides *= 0.86f;
            if (Math.hypot(velocityX, velocityY) < 0.08) velocityX = velocityY = slides = 0f;
        }
    }

    /** Over the edge of the hill: the ground is so much further down now. On the screen it goes on from where it is. */
    private void goesOver() {
        for (int i = 0; i < 4 && brink != null; i++) {
            map.Brink.Fall f = brink.beyond((int) fx, (int) fy);
            if (f == null) return;
            if (f.down() == 0) {                                // from a bridge to its hill
                brink = f.next();
                continue;
            }
            fell = f;
            map.Brink was = brink;
            behind = f.hidden() ? brink : null;
            brink = f.next();
            fy += f.down();
            z += f.down();
            worldX = (int) fx;
            worldY = (int) fy;
            was.left(this);
            from = (int) z;
            life += light ? 90 : 30;
            initialLife = Math.max(initialLife, life);
            bounced = false;
            stuck = 0;
            if (f.hidden()) return;
        }
    }

    private boolean stops(float x, float y) {
        boolean wall = blocked(gp, x, y);
        if (brink != null) return brink.stops((int) x, (int) y, wall);
        if (map.Brink.isRock(gp, (int) x, (int) y)) return true;
        return wall && !gp.eHandler.isWaterThere(new gfx.geom.Rect((int) x - 1, (int) y - 1, 2, 2)) && !gp.weather.isWater(Math.floorDiv((int) x, gp.tileSize), Math.floorDiv((int) y, gp.tileSize)); // the shore
    }

    private void land() {
        if (style == STYLE_PIECE && gp.eHandler.secrets.openAt((int) fx, (int) fy) != null) { // smaller and darker until it is gone
            deep = true;
            life = initialLife = SHRINKS - 8;
            chips = null;
            vz = -1f;
            return;
        }
        if (style == STYLE_PIECE && Bits.isWet(gp, this)) {     // clay sinks, wood and leaves swim
            floats = !clay;
            alive = floats;
            chips = null;
            vz = spin = slides = 0f;
            velocityX *= 0.15f;
            velocityY *= 0.15f;
            if (heavy > 0.3f) Bits.plop(gp, (int) fx, (int) fy);
            else Bits.ring(gp, (int) fx, (int) fy, 10);
            return;
        }
        if (fell != null && !bounced && style == STYLE_PIECE && !light) Bits.fellDown(gp, this);
        switch (style) {
            case STYLE_BLOOD -> {
                alive = false;
                Bits.spot(gp, this);
            }
            case STYLE_SPLASH -> {
                alive = false;
                if (big) Bits.ring(gp, (int) fx, (int) fy, 10);
            }
            default -> {
                float hit = -vz;
                if (chips != null) Bits.splits(gp, this);
                if (light || hit < 1.3f || part && bounced) {
                    vz = spin = 0f;
                    velocityX *= 0.5f;
                    velocityY *= 0.5f;
                    if (part) turn = Math.round(turn);
                    else if (!light) turn = Math.round(turn / 8f) * 8 + (big ? 1 : 0); // nothing comes to rest on its edge
                } else {
                    bounced = true;
                    vz = hit * (part ? 0.38f - 0.12f * heavy : 0.42f);
                    spin *= -0.6f;
                    velocityX *= 0.6f;
                    velocityY *= 0.6f;
                }
            }
        }
    }

    private static final gfx.geom.Rect POINT = new gfx.geom.Rect(0, 0, 4, 4);

    static boolean blocked(GamePanel gp, float x, float y) {
        POINT.x = (int) x - 2;
        POINT.y = (int) y - 2;
        return gp.cChecker.rectHitsCollision(POINT);
    }

    /** Shadows, and what lies flat on the ground: under everybody. */
    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (onTheGround()) paint(g2);
        else if (lies() && px > 0) {
            if (!light && !floats) {                            // a thin dark line on the side away from the light
                Sprite s = frames[shrunk() * PieceArt.TURNS + Math.floorMod(Math.round(turn), PieceArt.TURNS)];
                g2.drawImageTinted(s, left(fx) - s.getWidth() / 2 * px, top(fy) - s.getHeight() / 2 * px, s.getWidth() * px, s.getHeight() * px, SHADOW, 0.28f);
            }
            paint(g2);
        } else if (falls() && px > 0 && waits <= 0 && !light && !deep && style != STYLE_SPLASH) {
            float width = style == STYLE_PIECE ? (frames[0].getWidth() - 3) * 0.75f * PieceArt.SIZE[shrunk()] : style == STYLE_EXP ? 4 : 2;
            GroundShadow.oval(g2, left(fx), top(fy), width, z / px, px, 1f);
        }
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (onTheGround() || lies() && px > 0) return;
        if (style == STYLE_IMPACT) gp.player.behindHills(g2, gp.tileSize * 7 / 2, () -> paint(g2)); // where the hero struck a wall
        else paint(g2);
    }

    private static final Color SHADOW = new Color(20, 24, 40);

    /** On screen, on the same raster as the rest of the world. */
    private int left(float x) { return Math.floorDiv((int) x, px) * px - gp.getCamWorldX() + gp.player.screenX; }
    private int top(float y)  { return Math.floorDiv((int) y, px) * px - gp.getCamWorldY() + gp.player.screenY; }

    /** At the end it gets smaller in steps: 0 = full size ... PieceArt.SIZES - 1 = the smallest. */
    private int shrunk() { return life >= SHRINKS ? 0 : Math.min(PieceArt.SIZES - 1, (SHRINKS - Math.max(1, life)) * PieceArt.SIZES / SHRINKS); }
    private static final int SHRINKS = 32;

    private int x0, y0;
    private void dots(GdxRenderer g2, int x, int y, int w, int h, Color c) {
        g2.setColor(c);
        g2.fillRect(x0 + x * px, y0 + y * px, w * px, h * px);
    }

    private static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
            Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    private void paint(GdxRenderer g2) {
        if (px <= 0) px = Bits.pixel(gp);
        x0 = left(fx + size / 2f);
        y0 = top(fy + size / 2f - z) + (floats && (initialLife - life + worldX) / 22 % 2 == 0 ? px : 0);
        float t = initialLife > 0 ? Math.max(0f, Math.min(1f, life / (float) initialLife)) : 1f; // 1 -> 0
        float steps = (float) Math.ceil(t * 4f) / 4f;
        Color c = color == null ? DUST : color;
        g2.setAlpha(1f);
        switch (style) {
            case STYLE_PIECE -> {
                if (frames == null) break;
                Sprite s = frames[shrunk() * PieceArt.TURNS + Math.floorMod(Math.round(turn), PieceArt.TURNS)];
                if (deep) g2.setShade(Math.max(0.15f, steps));
                g2.drawImage(s, x0 - s.getWidth() / 2 * px, y0 - (s.getHeight() / 2 + 1) * px, s.getWidth() * px, s.getHeight() * px);
                if (deep) g2.setShade(1f);
            }
            case STYLE_FLASH -> {
                if (life > 2) g2.drawImage(image, x0 - wide / 2, y0 - tall, wide, tall);
                g2.drawImageFlash(image, x0 - wide / 2, y0 - tall, wide, tall, life > 2 ? 1f : 0.5f);
            }
            case STYLE_BLOOD -> {
                int n = big ? 3 : 2, tail = Math.min(2, Math.round(Math.abs(vz) / 1.6f)), up = vz < 0 ? tail : 0;
                dots(g2, -1, -1 - up, n, n + tail, mix(c, BLACK, 0.45f));
                dots(g2, -1, -1 - up, n - 1, n - 1 + tail, c);
                if (big) dots(g2, -1, -1, 1, 1, mix(c, WHITE, 0.45f));
            }
            case STYLE_SPOT -> {
                g2.setAlpha(Math.min(1f, (float) Math.ceil(t * 6f) / 3f) * 0.75f);
                Color dark = mix(c, BLACK, 0.4f);
                dots(g2, -1, 0, big ? 5 : 3, big ? 2 : 1, dark);
                if (big) {
                    dots(g2, 0, -1, 2, 1, dark);
                    dots(g2, 0, 0, 2, 1, mix(c, BLACK, 0.15f));
                }
                dots(g2, big ? 6 : 3, big ? 1 : -1, 1, 1, dark);
            }
            case STYLE_HIT -> {                                  // a little star
                int arm = t > 0.66f ? 2 : t > 0.33f ? 1 : 0;
                dots(g2, -arm, 0, 2 * arm + 1, 1, c);
                dots(g2, 0, -arm, 1, 2 * arm + 1, c);
                dots(g2, 0, 0, 1, 1, WHITE);
            }
            case STYLE_SPARK -> {                                // a stroke along its way
                int len = Math.max(1, Math.round((size > 5 ? 5 : 3) * t));
                double v = Math.hypot(velocityX, velocityY), ux = v == 0 ? 1 : velocityX / v, uy = v == 0 ? 0 : velocityY / v;
                for (int i = len; i >= 0; i--) {
                    dots(g2, (int) Math.round(-ux * i), (int) Math.round(-uy * i), 1, 1, i == 0 ? WHITE : i == 1 ? mix(c, WHITE, 0.4f) : mix(c, BLACK, i * 0.1f));
                }
            }
            case STYLE_SPLASH -> {
                int tall = Math.abs(vz) > 1.2f ? 3 : 2;
                dots(g2, -1, -1, big ? 3 : 2, tall, c);
                dots(g2, -1, -1, 1, tall - 1, WHITE);
            }
            case STYLE_RING -> {
                int r = Math.round((initialLife > 12 ? 13 : 4) * (1f - t)) + 1, parts = 4 * r + 8;
                g2.setAlpha(steps * 0.8f);
                for (int i = 0; i < parts; i++) {
                    double a = 2 * Math.PI * i / parts;
                    if (t >= 0.5f || i % 3 != 0) dots(g2, (int) Math.round(Math.cos(a) * r), (int) Math.round(Math.sin(a) * r * 0.45), 1, 1, c);
                }
            }
            case STYLE_FOAM -> {
                g2.setAlpha(steps * 0.8f);
                dots(g2, 0, 0, t > 0.5f ? big ? 4 : 2 : 1, 1, c);
                if (big && t > 0.6f) dots(g2, 1, -1, 2, 1, WHITE);
            }
            case STYLE_EXP -> {
                if (life / 5 % 3 == 0) {
                    dots(g2, -2, 0, 6, 2, mix(c, BLACK, 0.2f));
                    dots(g2, 0, -2, 2, 6, mix(c, BLACK, 0.2f));
                }
                dots(g2, -1, 0, 4, 2, c);
                dots(g2, 0, -1, 2, 4, c);
                dots(g2, 0, 0, 2, 2, WHITE);
            }
            case STYLE_DUST, STYLE_TRAIL, STYLE_BOB -> {         // a puff: grows, shrinks, is gone
                int r = t > 0.8f ? 1 : t > 0.3f ? big || style == STYLE_BOB ? 3 : 2 : 1;
                if (style == STYLE_TRAIL) r = t > 0.5f ? 1 : 0;
                g2.setAlpha(t > 0.5f ? 0.8f : 0.5f);
                for (int y = -r; y <= r; y++) {                  // row by row, as it can be seen through
                    int half = Math.abs(y) == r && r > 0 ? r - 1 : r;
                    dots(g2, -half, y, 2 * half + 1, 1, y == r ? mix(c, BLACK, 0.22f) : y == -r ? mix(c, WHITE, 0.4f) : c);
                }
            }
            case STYLE_SEED -> {
                g2.setAlpha(t < 0.2f ? 0.5f : 0.95f);
                dots(g2, 0, 0, big ? 2 : 1, big ? 2 : 1, c);
                dots(g2, 0, big ? 2 : 1, 1, 1, mix(c, BLACK, 0.45f));
            }
            case STYLE_IMPACT -> {
                Sprite frame = frames != null && frames.length > 0 ? frames[Math.min(frames.length - 1, (int) ((1f - t) * frames.length))] : image;
                if (frame == null) break;
                g2.setAlpha(Math.min(1f, (float) Math.ceil(t * 12f) / 3f));
                g2.drawImage(frame, worldX - gp.getCamWorldX() + gp.player.screenX, worldY - gp.getCamWorldY() + gp.player.screenY, size, size);
            }
            default -> {
                int n = shrunk() < 2 ? 2 : 1;
                dots(g2, 0, 2 - n, n, n, c);
                dots(g2, 0, 1, n, 1, mix(c, BLACK, 0.3f));
            }
        }
        g2.setAlpha(1f);
    }

    public void set(Entity generator, Color color, int size, int speed, int maxLife, int xd, int yd) {
        setWithPosition(generator, generator, color, size, speed, maxLife, xd, yd);
    }

    public void setWithPosition(Entity generator, Entity positionEntity, Color color, int size, int speed, int maxLife, int xd, int yd) {
        setWithPosition(generator, positionEntity, color, size, speed, maxLife, xd, yd,
            (generator != null ? generator.getParticleStyle() : STYLE_DEFAULT));
    }

    public void setWithPosition(Entity generator, Entity positionEntity, Color color, int size, int speed, int maxLife, int xd, int yd, int style) {
        this.generator = generator;
        this.color = color;
        this.size = size;
        this.speed = speed;
        this.maxLife = maxLife;
        this.xd = xd;
        this.yd = yd;
        this.style = style;
        this.life = maxLife;
        this.initialLife = maxLife;
        this.alive = true;
        int offset = (gp.tileSize / 2) - (size / 2);
        // Position particles at the positionEntity (e.g., where the hit occurred, not where the projectile came from)
        this.fx = positionEntity.worldX + offset;
        this.fy = positionEntity.worldY + offset;
        this.worldX = (int) this.fx;
        this.worldY = (int) this.fy;

        float randomX = (float) ((Math.random() - 0.5) * 0.6);
        float randomY = (float) ((Math.random() - 0.5) * 0.6);
        this.velocityX = xd * speed + randomX;
        this.velocityY = yd * speed + randomY;
        if (!falls() && style != STYLE_DUST) return;
        if (style == STYLE_BLOOD || color == null) {            // everybody bleeds in their own colour
            Sprite s = positionEntity.type == TYPE_MONSTER ? positionEntity.portraitSprite() : null;
            if (s != null && !s.isHeadless()) color = PieceArt.palette(s)[2];
        }
        launch(style, color, positionEntity.worldX + gp.tileSize / 2 + randomX * 20, positionEntity.worldY + gp.tileSize - 8 + randomY * 10,
            gp.tileSize * 0.4, xd * speed * 0.55 + randomX * 2, yd * speed * 0.3 + randomY, style == STYLE_DUST ? 0 : 1.2 + Math.random() * 1.8,
            Math.max(30, maxLife * 2), Bits.pixel(gp));
        big = Math.random() < 0.4;
        if (style != STYLE_DUST) brink = map.Brink.of(gp, positionEntity, positionEntity.worldX + gp.tileSize / 2, positionEntity.worldY + gp.tileSize - 8);
    }

    /** Static one-shot image stamp at a fixed world point (centered), fading out over lifeTicks. */
    public void setAsImpact(Sprite sprite, int centerX, int centerY, int size, int lifeTicks) {
        setAsImpact(sprite, null, centerX, centerY, size, lifeTicks);
    }

    /**
     * Static one-shot stamp at a fixed world point (centered). If {@code frames} is non-null, plays
     * through them once as a flipbook over {@code lifeTicks}; otherwise just shows {@code sprite}.
     */
    public void setAsImpact(Sprite sprite, Sprite[] frames, int centerX, int centerY, int size, int lifeTicks) {
        this.generator = null;
        this.image = sprite;
        this.frames = frames;
        this.color = null;
        this.size = size;
        this.style = STYLE_IMPACT;
        this.life = lifeTicks;
        this.initialLife = lifeTicks;
        this.alive = true;
        this.fx = centerX - size / 2f;
        this.fy = centerY - size / 2f;
        this.worldX = (int) this.fx;
        this.worldY = (int) this.fy;
        this.velocityX = 0f;
        this.velocityY = 0f;
        // renderSorter/tile-interleave both key off "bottom edge" (tiles use worldY + tileSize; see
        // TileManager's sortY). worldY here is the sprite's TOP-LEFT corner (centerY - size/2), so
        // solidArea.height = size makes the sort key resolve to the stamp's BOTTOM edge
        // (centerY + size/2), at least as deep as the wall tile it's stamped on, so it draws in
        // front of that tile instead of being hidden behind it (the class-default 48px box put the
        // key well above the tile's own bottom-edge key, which is why it drew underneath).
        this.solidArea.x = 0;
        this.solidArea.y = 0;
        this.solidArea.width = size;
        this.solidArea.height = size;
    }

    @Override
    public void reset() {
        alive = deep = false;
        generator = null;
        color = null;
        size = 0;
        xd = 0;
        yd = 0;
        style = STYLE_DEFAULT;
        initialLife = 0;
        fx = 0;
        fy = 0;
        velocityX = 0;
        velocityY = 0;
        life = 0;
        worldX = 0;
        worldY = 0;
        image = null;
        frames = null;
        z = vz = turn = spin = 0;
        px = waits = 0;
        big = light = part = clay = bounced = floats = false;
        brink = null;
        fell = null;
        behind = null;
        from = stuck = 0;
        heavy = slides = 0f;
        chips = null;
        depthSortYOffset = 0;
        // setAsImpact() customizes solidArea for correct Y-sorting; restore the class default so a
        // pooled reuse for any other style (which never touches solidArea) isn't left with it.
        solidArea.x = 0;
        solidArea.y = 0;
        solidArea.width = 48;
        solidArea.height = 48;
    }

}
