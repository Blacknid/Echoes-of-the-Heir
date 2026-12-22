package entity;

import gfx.Color;
import gfx.Sprite;
import main.GamePanel;

/** Sends small things flying: pieces of what breaks, drops, light. How they fly and look is in {@link Particle}. */
public final class Bits {

    private static final int MOST_PIECES = 120;
    private static final Color DUST = new Color(206, 190, 160), WATER = new Color(120, 186, 236), FOAM = new Color(222, 242, 255),
            EXPERIENCE = new Color(178, 120, 240);

    private Bits() { }

    /**
     * Something breaks.
     * @param key  what to remember its pieces by, usually the path of its picture
     * @param foot the ground below its middle
     * @param px   size of one art pixel of it
     */
    public static void breakUp(GamePanel gp, String key, Sprite picture, PieceArt.Kind kind, int middle, int foot, int width, int height, int px) {
        breakUp(gp, key, picture, kind, middle, foot, width, height, px, kind == PieceArt.Kind.PLANT ? 8 : 7 + (int) (Math.random() * 3));
    }

    public static void breakUp(GamePanel gp, String key, Sprite picture, PieceArt.Kind kind, int middle, int foot, int width, int height, int px, int count) {
        breakUp(gp, key, picture, kind, middle, foot, width, height, px, count, Math.atan2(foot - height / 2 - gp.player.getCenterY(), middle - gp.player.getCenterX()));
    }

    /** @param away the way most of it flies, as an angle */
    public static void breakUp(GamePanel gp, String key, Sprite picture, PieceArt.Kind kind, int middle, int foot, int width, int height, int px, int count, double away) {
        if (gp.particlePool == null) return;
        Sprite[][] art = PieceArt.of(key, picture, kind);
        if (art == null) return;
        boolean plant = kind == PieceArt.Kind.PLANT;
        for (int i = 0; i < count; i++) {
            double angle = away + (Math.random() - 0.5) * (i % 4 == 3 ? 5.5 : 2.2);
            double speed = plant ? 0.4 + Math.random() * 0.9 : 1.1 + Math.random() * 2.1;
            Particle p = piece(gp, art[i % art.length], middle + (Math.random() - 0.5) * width * 0.6, foot - Math.random() * 10,
                Math.random() * height * 0.7, Math.cos(angle) * speed, Math.sin(angle) * speed * 0.75,
                plant ? 1.4 + Math.random() * 1.4 : 2.6 + Math.random() * 2.6, px);
            p.light = plant;
        }
        if (plant) return;
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + Math.random() * 0.6;
            puff(gp, middle + Math.cos(a) * width * 0.3, foot - 4 + Math.sin(a) * 8, Math.cos(a) * 0.9, Math.sin(a) * 0.4 - 0.15, DUST, 18 + (int) (Math.random() * 10));
        }
    }

    /** What has just been hit to pieces, white for a moment. */
    public static void flash(GamePanel gp, Sprite picture, int x, int y, int w, int h) {
        if (gp.particlePool == null || picture == null) return;
        Particle p = gp.particlePool.get();
        p.launch(Particle.STYLE_FLASH, null, x + w / 2, y + h, 0, 0, 0, 0, 5, pixel(gp));
        p.image = picture;
        p.wide = w;
        p.tall = h;
        gp.particleList.add(p);
    }

    /** A monster falls to pieces of its own colours. */
    static void burst(GamePanel gp, Entity m) {
        Sprite[][] art = gp.particlePool == null ? null : PieceArt.of("body:" + m.name, m.portraitSprite(), PieceArt.Kind.BODY);
        if (art == null) return;
        int px = pixel(gp), middle = m.worldX + gp.tileSize / 2, foot = m.worldY + gp.tileSize - 4 * px;
        double away = Math.atan2(m.getCenterY() - gp.player.getCenterY(), m.getCenterX() - gp.player.getCenterX());
        int count = m instanceof Boss ? 34 : 11;
        for (int i = 0; i < count; i++) {
            double angle = i % 2 == 0 ? Math.random() * 2 * Math.PI : away + (Math.random() - 0.5) * 1.6, speed = 0.6 + Math.random() * 1.8;
            piece(gp, art[i % art.length], middle + (Math.random() - 0.5) * 24, foot, 10 + Math.random() * 26,
                Math.cos(angle) * speed, Math.sin(angle) * speed * 0.7, 1.6 + Math.random() * 2.4, px).life -= 40;
        }
    }

    /** Light that jumps out and then flies to the player. It only shows what has been earned already. */
    static void experience(GamePanel gp, Entity from, int amount) {
        if (gp.particlePool == null || amount <= 0) return;
        int count = Math.min(14, 3 + amount / 3);
        for (int i = 0; i < count; i++) {
            double a = 2 * Math.PI * i / count + Math.random() * 0.5, speed = 0.9 + Math.random() * 0.9;
            Particle p = gp.particlePool.get();
            p.launch(Particle.STYLE_EXP, EXPERIENCE, from.getCenterX(), from.worldY + gp.tileSize - 8, 18,
                Math.cos(a) * speed, Math.sin(a) * speed * 0.7, 2 + Math.random() * 1.2, 300, pixel(gp));
            p.waits = 22 + i * 3;
            gp.particleList.add(p);
        }
    }

    /** Out of the water at the feet: drops fly one way, a ring runs out, foam stays behind. */
    public static void splash(GamePanel gp, int x, int foot, double away) {
        if (gp.particlePool == null) return;
        int px = pixel(gp);
        for (int i = 0; i < 12; i++) {
            double a = away + (Math.random() - 0.5) * 2.4, speed = 0.9 + Math.random() * 1.7;
            Particle p = gp.particlePool.get();
            p.launch(Particle.STYLE_SPLASH, WATER, x, foot, 4, Math.cos(a) * speed, Math.sin(a) * speed * 0.6, 1.8 + Math.random() * 2, 60, px);
            p.big = i % 3 == 0;
            gp.particleList.add(p);
        }
        ring(gp, x, foot, 26);
        foam(gp, x, foot, 5);
    }

    /** Something small falls into the water. */
    public static void plop(GamePanel gp, int x, int y) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < 6; i++) {
            double a = Math.random() * 2 * Math.PI, speed = 0.3 + Math.random() * 0.8;
            Particle p = gp.particlePool.get();
            p.launch(Particle.STYLE_SPLASH, WATER, x, y, 2, Math.cos(a) * speed, Math.sin(a) * speed * 0.6, 1.3 + Math.random() * 1.3, 50, pixel(gp));
            gp.particleList.add(p);
        }
        ring(gp, x, y, 26);
    }

    public static void ring(GamePanel gp, int x, int y, int life) {
        if (gp.particlePool == null) return;
        Particle p = gp.particlePool.get();
        p.launch(Particle.STYLE_RING, FOAM, x, y, 0, 0, 0, 0, life, pixel(gp));
        gp.particleList.add(p);
    }

    public static void foam(GamePanel gp, int x, int y, int count) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < count; i++) {
            Particle p = gp.particlePool.get();
            p.launch(Particle.STYLE_FOAM, FOAM, x + (Math.random() - 0.5) * 34, y + (Math.random() - 0.5) * 14, 0, 0, 0, 0, 24 + (int) (Math.random() * 22), pixel(gp));
            p.big = i % 2 == 0;
            gp.particleList.add(p);
        }
    }

    private static void puff(GamePanel gp, double x, double y, double vx, double vy, Color color, int life) {
        Particle p = gp.particlePool.get();
        p.launch(Particle.STYLE_DUST, color, x, y, 2, vx, vy, 0, life, pixel(gp));
        p.big = life % 2 == 0;
        gp.particleList.add(p);
    }

    /** A crumb of wood and some dust fall from high above. foot is where they come down. */
    public static void crumbs(GamePanel gp, String key, Sprite wood, int x, int foot, int high) {
        if (gp.particlePool == null || wood == null) return;
        Sprite[][] art = PieceArt.of("crumb:" + key, wood, PieceArt.Kind.WOOD);
        if (art == null) return;
        for (int i = 0, n = 1 + (int) (Math.random() * 2); i < n; i++) {
            Particle p = piece(gp, art[art.length - 1 - i % art.length], x + (Math.random() - 0.5) * 16, foot, high, (Math.random() - 0.5) * 0.3, 0, 0, pixel(gp));
            p.life -= 60;
        }
    }

    /** Dust where something is pushed, dropped or left behind. */
    public static void dust(GamePanel gp, double x, double y, int count) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < count; i++) {
            puff(gp, x + (Math.random() - 0.5) * 22, y, (Math.random() - 0.5) * 0.8, -0.1, DUST, 14 + (int) (Math.random() * 10));
        }
    }

    /** Berries fall out of a bush. */
    public static void berries(GamePanel gp, int x, int foot, int wide, int high, double way) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < 8; i++) {
            Particle p = gp.particlePool.get();
            double v = 0.3 + Math.random() * 0.9;
            p.launch(Particle.STYLE_BLOOD, i % 3 == 0 ? BERRY_LIGHT : BERRY, x + (Math.random() - 0.5) * wide, foot, high * (0.4 + Math.random()), Math.cos(way) * v + (Math.random() - 0.5) * 0.8, Math.sin(way) * v * 0.6 + 0.3,
                1.2 + Math.random() * 1.4, 90, pixel(gp));
            p.big = i % 2 == 0;
            gp.particleList.add(p);
        }
    }
    private static final Color BERRY = new Color(190, 44, 52), BERRY_LIGHT = new Color(232, 96, 88);

    /** White seeds that the wind takes along. */
    public static void seeds(GamePanel gp, int x, int foot, int high, float wind) {
        if (gp.particlePool == null) return;
        double way = wind == 0f ? (Math.random() < 0.5 ? -1 : 1) * 0.5 : Math.signum(wind) * (0.6 + Math.abs(wind));
        for (int i = 0; i < 9; i++) {
            Particle p = gp.particlePool.get();
            p.launch(Particle.STYLE_SEED, SEED, x + (Math.random() - 0.5) * 18, foot, high + (Math.random() - 0.5) * 14, way * (0.6 + Math.random() * 0.9), (Math.random() - 0.5) * 0.5,
                0.25 + Math.random() * 0.35, 110 + (int) (Math.random() * 80), pixel(gp));
            p.big = i % 3 == 0;
            gp.particleList.add(p);
        }
    }
    private static final Color SEED = new Color(244, 246, 240);

    /** A puff of coloured smoke to all sides. */
    public static void smoke(GamePanel gp, double x, double y, Color color, int count) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < count; i++) {
            double a = 2 * Math.PI * (i + Math.random()) / count, v = 0.5 + Math.random() * 1.1;
            puff(gp, x + Math.cos(a) * 10, y + Math.sin(a) * 14, Math.cos(a) * v, Math.sin(a) * v - 0.3, color, 16 + (int) (Math.random() * 14));
        }
    }

    /** Dust that is kicked up to one side. */
    static void kick(GamePanel gp, double x, double y, double away, int count) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < count; i++) {
            double a = away + Math.PI * 0.7 * (count < 2 ? 0 : i / (count - 1.0) - 0.5);
            puff(gp, x + Math.cos(a) * 6, y + Math.sin(a) * 4, Math.cos(a) * 1.1, Math.sin(a) * 0.7 - 0.2, DUST, 18 + (int) (Math.random() * 12));
        }
    }

    /** What a sword leaves in the ground. */
    static void hole(GamePanel gp, int x, int y, Color soil) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < 3; i++) {
            Particle p = gp.particlePool.get();
            p.launch(Particle.STYLE_SPOT, soil, x + (i - 1) * 7, y - (i == 1 ? 1 : 0) * 3, 0, 0, 0, 0, 260, pixel(gp));
            p.big = i == 1;
            gp.particleList.add(p);
        }
    }

    static void spot(GamePanel gp, Particle drop) {
        Particle p = gp.particlePool.get();
        p.launch(Particle.STYLE_SPOT, drop.color, drop.fx, drop.fy, 0, 0, 0, 0, 150 + (int) (Math.random() * 60), drop.px);
        p.big = drop.big;
        gp.particleList.add(p);
    }

    private static Particle piece(GamePanel gp, Sprite[] turns, double x, double y, double z, double vx, double vy, double vz, int px) {
        int there = 0;
        Particle oldest = null;
        for (Entity e : gp.particleList) {
            if (!(e instanceof Particle o) || o.style != Particle.STYLE_PIECE || !o.alive) continue;
            there++;
            if (oldest == null || o.life < oldest.life) oldest = o;
        }
        if (there >= MOST_PIECES) oldest.alive = false;
        Particle p = gp.particlePool.get();
        p.launch(Particle.STYLE_PIECE, null, x, y, z, vx, vy, vz, 150 + (int) (Math.random() * 50), px);
        p.frames = turns;
        p.turn = (float) (Math.random() * PieceArt.TURNS);
        p.spin = (float) ((Math.random() < 0.5 ? -1 : 1) * (0.2 + Math.random() * 0.35));
        gp.particleList.add(p);
        return p;
    }

    static int pixel(GamePanel gp) { return Math.max(1, (int) Math.round(gp.scale)); }
}
