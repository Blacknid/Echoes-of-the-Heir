package entity;

import gfx.Color;
import gfx.Sprite;
import java.util.ArrayList;
import java.util.List;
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
        map.Brink brink = map.Brink.at(gp, middle, foot);
        for (int i = 0; i < count; i++) {
            double angle = away + (Math.random() - 0.5) * (i % 4 == 3 ? 5.5 : 2.2);
            double speed = plant ? 0.4 + Math.random() * 0.9 : 1.1 + Math.random() * 2.1;
            Particle p = piece(gp, art[i % art.length], middle + (Math.random() - 0.5) * width * 0.6, foot - Math.random() * 10,
                Math.random() * height * 0.7, Math.cos(angle) * speed, Math.sin(angle) * speed * 0.75,
                plant ? 1.4 + Math.random() * 1.4 : 2.6 + Math.random() * 2.6, px);
            p.light = plant;
            p.brink = brink;
        }
        if (plant) return;
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + Math.random() * 0.6;
            puff(gp, middle + Math.cos(a) * width * 0.3, foot - 4 + Math.sin(a) * 8, Math.cos(a) * 0.9, Math.sin(a) * 0.4 - 0.15, DUST, 18 + (int) (Math.random() * 10));
        }
    }

    /** The floor there breaks and falls into the pit below it; only a few pieces jump out. */
    public static void cavesIn(GamePanel gp, String key, Sprite picture, gfx.geom.Rect at, int px, int count) {
        Sprite[][] art = gp.particlePool == null ? null : PieceArt.of(key, picture, PieceArt.Kind.CLAY);
        if (art == null) return;
        for (int i = 0; i < count; i++) {
            boolean out = i % 6 == 5;
            double angle = Math.random() * 2 * Math.PI, pace = out ? 1.2 + Math.random() * 0.8 : 0.3;
            piece(gp, art[i % art.length], at.x + at.width * (0.2 + 0.6 * Math.random()), at.y + at.height * (0.35 + 0.5 * Math.random()), 2,
                Math.cos(angle) * pace, Math.sin(angle) * pace * 0.75, out ? 2.4 + Math.random() : 0.2 + Math.random() * 1.1, px);
        }
        for (int i = 0; i < 3; i++) puff(gp, at.x + at.width * (i + 0.5) / 3, at.y + 8, (i - 1) * 0.4, -0.4, DUST, 18 + (int) (Math.random() * 10));
    }

    /**
     * It falls apart into what it was made of, every part from its own place.
     * @param x,y   where its picture is drawn, px the size of one art pixel
     * @param front the first row of the picture that is not its lid, foot: the row where it stands
     * @param away  the way the blow went
     * @param stop  ticks until it goes
     * @param who   what breaks
     */
    public static void fallApart(GamePanel gp, String key, Sprite picture, PieceArt.Kind kind, int x, int y, int front, int foot, int px, double away, int stop, Entity who) {
        List<PieceArt.Part> parts = gp.particlePool == null ? null : PieceArt.parts(key, picture);
        if (parts == null) {
            int w = picture == null ? gp.tileSize : picture.nativeWidth() * px / 2;
            breakUp(gp, key, picture, kind, x + (picture == null ? w : picture.nativeWidth() * px) / 2, y + foot * px, w, (foot - 4) * px, px, 8, away);
            return;
        }
        boolean big = px > pixel(gp), clay = kind == PieceArt.Kind.CLAY;
        float middle = picture.nativeWidth() / 2f, tall = (foot - front) * px;
        map.Brink brink = map.Brink.of(gp, who, x + middle * px, y + foot * px);
        List<Sprite[]> chips = new ArrayList<>();
        for (PieceArt.Part p : parts) if (p.weight() == 0f) chips.add(p.turns());
        for (PieceArt.Part p : parts) {
            boolean chip = p.weight() == 0f;
            for (int i = 0; i < (chip && big ? 2 : 1); i++) {
                double z = p.lid() ? tall : Math.max(1, (foot - p.y()) * px), ground = y + p.y() * px + z - (p.lid() ? 0 : 2);
                double angle = away + (Math.random() - 0.5) * (chip ? 3.2 : 1.9);
                double speed = chip ? 1.8 + Math.random() * 2.2 : (2.5 - p.weight()) * (0.7 + Math.random() * 1.1);
                double vx = Math.cos(angle) * speed + (p.x() - middle) * 0.13, vy = Math.sin(angle) * speed * 0.75 + (p.y() - (foot + front) / 2f) * 0.05;
                double vz = chip ? 2.4 + Math.random() * 2.2 : (p.lid() ? 1.5 : 0.9) + Math.random() * (1.9 - p.weight());
                if (big) { vx *= 1.25; vy *= 1.25; vz *= 1.15; }
                Particle one = piece(gp, p.turns(), x + p.x() * px, ground, z, vx, vy, vz, px);
                one.turn = 0f;
                one.spin = (float) ((vx < 0 ? -1 : 1) * (chip ? 0.35 + Math.random() * 0.4 : (0.06 + Math.random() * 0.16) * (1.6 - p.weight())));
                one.waits = stop;
                one.part = true;
                one.clay = clay;
                one.brink = brink;
                one.heavy = p.weight();
                if (clay && p.weight() > 0.5f) one.chips = chips;
                if (chip) one.life -= 50;
            }
        }
        Color[] c = PieceArt.palette(picture);
        Color dust = new Color((c[3].getRed() + 2 * DUST.getRed()) / 3, (c[3].getGreen() + 2 * DUST.getGreen()) / 3, (c[3].getBlue() + 2 * DUST.getBlue()) / 3);
        for (int i = 0, n = big ? 6 : 3; i < n; i++) {
            double side = i / (n - 1.0) - 0.5;
            puff(gp, x + (middle + side * middle) * px, y + foot * px - 2, side * 1.6 + Math.cos(away) * 0.4, Math.sin(away) * 0.25, dust, 14 + (int) (Math.random() * 8) + stop);
        }
    }

    /** A shard of clay lands and splits once more. */
    static void splits(GamePanel gp, Particle shard) {
        List<Sprite[]> chips = shard.chips;
        shard.chips = null;
        if (chips == null || chips.isEmpty() || Math.random() < 0.35) return;
        for (int i = 0; i < 2; i++) {
            double a = Math.random() * 2 * Math.PI, v = 0.5 + Math.random() * 0.8;
            Particle p = piece(gp, chips.get((int) (Math.random() * chips.size())), shard.fx, shard.fy, 2, shard.velocityX * 0.5 + Math.cos(a) * v, shard.velocityY * 0.5 + Math.sin(a) * v * 0.7, 0.9 + Math.random() * 0.8, shard.px);
            p.part = p.clay = true;
            p.brink = shard.brink;
            p.life -= 70;
        }
    }

    private static int clinkAt = -100, fellAt = -100, heardAt = -100;

    /** Open water under it, and no bridge. */
    static boolean isWet(GamePanel gp, Particle p) {
        int x = (int) p.fx, y = (int) p.fy, t = gp.tileSize;
        if (p.brink != null || !gp.eHandler.secrets.decks.isEmpty() && gp.eHandler.secrets.decks.on(p) != null || gp.eHandler.secrets.hasWays() && gp.eHandler.secrets.isOnWay(x, y)) return false;
        return gp.eHandler.isWaterThere(new gfx.geom.Rect(x - 1, y - 1, 2, 2)) || gp.weather.isWater(Math.floorDiv(x, t), Math.floorDiv(y, t));
    }

    /** From a hill: it comes down harder. */
    static void fellDown(GamePanel gp, Particle p) {
        if (p.heavy < 0.25f) return;
        puff(gp, p.fx - 4, p.fy, -0.5, -0.1, DUST, 14);
        puff(gp, p.fx + 4, p.fy, 0.5, -0.1, DUST, 15);
        if (p.heavy > 0.5f && !(p.clay && p.px <= pixel(gp)) && Math.abs(gp.ticks() - heardAt) > 60) { // once for each thing
            heardAt = gp.ticks();
            for (Entity m : gp.monster) if (m instanceof data.DataDrivenMonster d) d.hears((int) p.fx, (int) p.fy);
        }
        if (Math.abs(gp.ticks() - fellAt) < 4 || !gp.isEntityInViewport(p, 0)) return;
        fellAt = gp.ticks();
        gp.playSE(p.clay ? audio.SFX.BREAK_CLAY : audio.SFX.WOOD, p.clay ? 0.16f : 0.24f, (float) (p.clay ? 1.5 + Math.random() * 0.3 : 1.1 - 0.25 * p.heavy + Math.random() * 0.2));
    }

    /** Somebody's feet, or a crate, go through what lies there. */
    static void kicked(GamePanel gp, Particle p) {
        for (tile.Plants.Feet f : tile.Plants.walkers(gp)) {
            double fast = Math.hypot(f.vx(), f.vy());
            if (fast < 0.5 || p.fx < f.at().x - 3 || p.fx > f.at().x + f.at().width + 3 || p.fy < f.at().y - 3 || p.fy > f.at().y + f.at().height + 5) continue;
            if (gp.eHandler.secrets.apart(f.who(), p)) continue;
            double aside = Math.signum((p.fx - f.at().x - f.at().width / 2.0) * -f.vy() + (p.fy - f.at().y - f.at().height / 2.0) * f.vx());
            if (aside == 0) aside = Math.random() < 0.5 ? -1 : 1;
            double push = Math.min(3.2, 0.5 + fast * 0.55) * (1.25 - 0.5 * p.heavy), nx = f.vx() / fast, ny = f.vy() / fast;
            p.velocityX = (float) ((nx - ny * aside * 0.55) * push);
            p.velocityY = (float) ((ny + nx * aside * 0.55) * push * 0.8);
            p.slides = (float) ((p.velocityX < 0 ? -1 : 1) * (0.15 + Math.random() * 0.25));
            if (p.heavy > 0.3f && gp.ticks() - clinkAt > 26 && f.who() == gp.player) {
                clinkAt = gp.ticks();
                gp.playSE(audio.SFX.WOOD, 0.12f, p.clay ? 1.9f : 1.25f);
            }
            return;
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
        map.Brink brink = map.Brink.of(gp, m, middle, foot);
        for (int i = 0; i < count; i++) {
            double angle = i % 2 == 0 ? Math.random() * 2 * Math.PI : away + (Math.random() - 0.5) * 1.6, speed = 0.6 + Math.random() * 1.8;
            Particle p = piece(gp, art[i % art.length], middle + (Math.random() - 0.5) * 24, foot, 10 + Math.random() * 26,
                Math.cos(angle) * speed, Math.sin(angle) * speed * 0.7, 1.6 + Math.random() * 2.4, px);
            p.life -= 40;
            p.brink = brink;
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

    /** Light bursts apart where it hits something. */
    public static void glints(GamePanel gp, int x, int y, Color color, int count) {
        if (gp.particlePool == null) return;
        for (int i = 0; i < count; i++) {
            double a = Math.random() * 2 * Math.PI, fast = 0.6 + Math.random() * 1.2;
            puff(gp, x, y, Math.cos(a) * fast, Math.sin(a) * fast, color, 11 + (int) (Math.random() * 9));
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
