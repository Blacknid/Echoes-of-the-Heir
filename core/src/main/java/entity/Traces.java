package entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import gfx.Color;
import gfx.GdxRenderer;
import main.GamePanel;

/** What the Heir brings along from another place: water in the clothes, ash or dust on the shoulders. */
public final class Traces {

    private static final Color WATER = new Color(150, 200, 225), ASH = new Color(178, 184, 200), DUST = new Color(196, 170, 132), PRINT = new Color(22, 24, 38);
    private static final int DRIES = 7 * 60, PRINTS = 10;

    private static final class Print { int x, y, age; boolean flat; }
    private static final class Scrape { int x, y, wide, age; boolean across; }
    private static final int FADES = 4 * 60;
    private static final class Bit { float x, y, vx, vy; int age, falls; Color color; }

    private final GamePanel gp;
    private final Random random = new Random();
    private final List<Print> prints = new ArrayList<>();
    private final List<Bit> bits = new ArrayList<>();
    private final List<Scrape> scrapes = new ArrayList<>();   // where something heavy was pushed over soft ground
    private Color what;
    private int wet, shakes;             // footprints to come; ticks in which something still falls off
    private boolean swam, other;

    public Traces(GamePanel gp) { this.gp = gp; }

    public void clear() {
        prints.clear();
        scrapes.clear();
        bits.clear();
        wet = shakes = 0;
    }

    /** @param from the sounds of the place they come from; @param rain whether it rained on them there */
    public void arrive(String from, boolean rain) {
        clear();
        String a = from == null ? "" : from;
        if (rain || a.contains("lake")) soak();
        else if (a.contains("woods")) shake(ASH);
        else if (a.contains("cave") || a.contains("dungeon")) shake(DUST);
    }

    private void soak() {
        if (gp.eManager.isRainy() && !gp.worldGuide.isIndoors(gp.mapManager.currentMapId)) return; // it would not show
        wet = PRINTS;
        what = WATER;
        shakes = 150;
    }

    private void shake(Color c) {
        what = c;
        shakes = 80;
    }

    /** A foot comes down. */
    void step(Player p) {
        if (wet <= 0 || p.isSwimming) return;
        wet--;
        other = !other;
        Print f = new Print();
        f.flat = p.direction == Entity.DIR_LEFT || p.direction == Entity.DIR_RIGHT;
        int aside = other ? 6 : -6;
        f.x = p.getCenterX() + (f.flat ? 0 : aside);
        f.y = p.worldY + gp.tileSize - 8 + (f.flat ? aside / 2 : 0);
        f.age = (PRINTS - wet) * 12;     // drier from step to step
        prints.add(f);
    }

    /** A big crate was pushed on a little: two grooves behind it. */
    void scrape(Entity e, boolean across) {
        int foot = e.worldY + e.solidArea.y + e.solidArea.height;
        tile.TileManager.Ground on = gp.tileM.groundAt(e.getCenterX() / gp.tileSize, Math.max(0, foot - 4) / gp.tileSize);
        if (on != tile.TileManager.Ground.GRASS && on != tile.TileManager.Ground.DIRT) return;
        Scrape s = new Scrape();
        s.x = e.getCenterX();
        s.y = foot;
        s.wide = e.solidArea.width / 2 - 6;
        s.across = across;
        scrapes.add(s);
    }

    public void update() {
        Player p = gp.player;
        scrapes.removeIf(s -> ++s.age > FADES);
        if (swam && !p.isSwimming && !p.playerDying) soak();
        swam = p.isSwimming;
        if (swam) wet = shakes = 0;
        prints.removeIf(f -> ++f.age > DRIES);
        bits.removeIf(b -> {
            b.x += b.vx;
            b.y += b.vy;
            if (b.color == WATER) b.vy += 0.22f;
            return ++b.age > b.falls;
        });
        if (shakes <= 0) return;
        shakes--;
        if (random.nextInt(what == WATER ? 7 : 3) != 0) return;
        Bit b = new Bit();
        b.color = what;
        b.x = p.getCenterX() + random.nextInt(25) - 12;
        b.y = p.worldY + gp.tileSize * 3 / 8 + random.nextInt(14);
        b.vx = what == WATER ? 0f : random.nextFloat() * 0.8f - 0.4f;
        b.vy = what == WATER ? 0.4f : 0.5f + random.nextFloat() * 0.4f;
        b.falls = what == WATER ? 14 : 34;
        bits.add(b);
    }

    private int px() { return Bits.pixel(gp) * 2; }

    /** Under everybody. */
    public void drawOnGround(GdxRenderer g2) {
        int p = px();
        g2.setColor(PRINT);
        for (Scrape s : scrapes) {
            g2.setAlpha(0.3f * Math.round((1f - s.age / (float) FADES) * 4f) / 4f);
            int x = Math.floorDiv(s.x, p) * p - gp.viewLeft(), y = Math.floorDiv(s.y, p) * p - gp.viewTop(), w = s.wide / p * p;
            for (int side = -1; side <= 1; side += 2) {
                if (s.across) g2.fillRect(x - 5, y - (side < 0 ? p : 5 * p), 12, p);
                else g2.fillRect(x + side * w, y - 3 * p, p, 12);
            }
        }
        for (Print f : prints) {
            g2.setAlpha(0.45f * Math.round((1f - f.age / (float) DRIES) * 4f) / 4f);
            int x = Math.floorDiv(f.x, p) * p - gp.getCamWorldX() + gp.player.screenX, y = Math.floorDiv(f.y, p) * p - gp.getCamWorldY() + gp.player.screenY;
            g2.fillRect(x, y, 2 * p, p);
            g2.fillRect(x + (f.flat ? p : 0), y + p, 2 * p, p);
        }
        g2.setAlpha(1f);
    }

    public void draw(GdxRenderer g2) {
        int p = px();
        for (Bit b : bits) {
            g2.setColor(b.color);
            g2.setAlpha(b.age > b.falls * 2 / 3 ? 0.5f : 0.9f);
            g2.fillRect(Math.floorDiv((int) b.x, p) * p - gp.getCamWorldX() + gp.player.screenX, Math.floorDiv((int) b.y, p) * p - gp.getCamWorldY() + gp.player.screenY, p, p);
        }
        g2.setAlpha(1f);
    }
}
