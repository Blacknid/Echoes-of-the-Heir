package map;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import entity.Entity;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.geom.Rect;
import main.GamePanel;
import tile.IT_Crystal;
import tile.IT_Lamp;
import tile.IT_Statue;
import tile.interactiveTile;

/** The beams of the lamps: they go straight on at the height of their lamp, turn at mirror statues, and end at walls, higher hills, shut gates, crates and crystals. */
public final class Beams {

    private static final int LONGEST = 40, EVERY = 4, STEP = 8, THICK = 28;     // tiles; ticks; pixels; a thinner wall is only a fence or a shore
    private static final int THICK_BELOW = 96;                                  // on lower ground only a house rises up to it
    /** Pixels above the ground, where the glass of a lamp is. */
    private static final int HIGH = tile.SecretArt.FACE_HIGH;
    private static final Color CORE = new Color(255, 250, 222), GLOW = new Color(255, 222, 128);

    private final GamePanel gp;
    private final List<Ray> rays = new ArrayList<>();
    private int count, lookedAt = -100, drawn;

    private static final double FAST = 128;                                     // pixels a tick
    /** A straight way of the light: from the middle of a thing, so far. {@code before}: how far it has come until there, {@code hit}: what it ends at. */
    private record Leg(Entity from, int way, int far, int before, Entity hit) {
        int end() { return before + far; }
    }
    private static final class Way {
        List<Leg> legs = List.of();
        double reached;
    }
    private final java.util.Map<IT_Lamp, Way> ways = new java.util.LinkedHashMap<>();
    private record Hit(int way, int step) {}
    private final java.util.Map<Entity, Hit> lit = new java.util.IdentityHashMap<>();

    Beams(GamePanel gp) { this.gp = gp; }

    void clear() {
        count = 0;
        ways.clear();
        lit.clear();
        lookedAt = -100;
    }

    /** Where they go now. */
    void tick() {
        boolean quiet = !gp.eHandler.isSettled();                               // it shone before anybody came
        if (quiet || Math.abs(gp.ticks() - lookedAt) >= EVERY || turns()) {
            lookedAt = gp.ticks();
            trace(false);
        }
        for (Way w : ways.values()) w.reached = quiet ? Integer.MAX_VALUE : Math.min(w.reached + FAST, w.legs.isEmpty() ? 0 : w.legs.get(w.legs.size() - 1).end());
        shine(quiet, false);
    }

    private boolean turns() {
        for (Entity e : lit.keySet()) if (e instanceof IT_Statue s && s.isTurning()) return true;
        return false;
    }

    /**
     * As far as the light has come.
     * @param shown only to be seen, in the editor: no crystal is solved by it
     */
    private void shine(boolean quiet, boolean shown) {
        count = 0;
        lit.clear();
        for (Way w : ways.values()) {
            int step = 0;
            for (Leg l : w.legs) {
                if (w.reached <= l.before) break;
                draw(l, (int) Math.min(l.far, w.reached - l.before));
                if (w.reached < l.end() || l.hit == null) break;
                if (l.hit instanceof IT_Crystal || l.hit instanceof IT_Statue s && s.isMirror() && !s.isTurning()) lit.putIfAbsent(l.hit, new Hit(l.way, step++));
            }
        }
        for (interactiveTile t : gp.iTile) {
            Hit h = t instanceof IT_Crystal || t instanceof IT_Statue ? lit.get(t) : null;
            if (t instanceof IT_Crystal c) {
                if (!shown) c.shone(h != null, h == null ? 0 : h.step, quiet);
            } else if (t instanceof IT_Statue s && s.isMirror()) s.shone(h == null ? -1 : h.way, h == null ? 0 : h.step, quiet);
        }
    }

    /** @param all as if all lamps were burning, for the editor */
    private void trace(boolean all) {
        List<Entity> solid = null;
        Set<IT_Lamp> on = new HashSet<>();
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof IT_Lamp lamp) || !all && !lamp.isOn()) continue;
            if (solid == null) solid = solid();
            on.add(lamp);
            Way w = ways.computeIfAbsent(lamp, k -> new Way());
            List<Leg> now = follow(lamp, solid);
            w.reached = Math.min(w.reached, same(w.legs, now));
            w.legs = now;
        }
        ways.keySet().retainAll(on);
    }

    /** How far the light still goes as it did. */
    private static double same(List<Leg> old, List<Leg> now) {
        for (int i = 0; i < old.size() && i < now.size(); i++) {
            Leg a = old.get(i), b = now.get(i);
            if (a.from != b.from || a.way != b.way) return a.before;
            if (a.far != b.far || a.hit != b.hit) return a.before + Math.min(a.far, b.far);
        }
        return old.isEmpty() || now.isEmpty() ? 0 : Math.min(old.get(old.size() - 1).end(), now.get(now.size() - 1).end());
    }

    private List<Entity> solid() {
        List<Entity> out = new ArrayList<>();
        for (Entity[] some : new Entity[][] { gp.iTile, gp.obj }) for (Entity e : some) if (e != null && e.collision && e.solidArea.width > 0 && !(e instanceof tile.IT_CrackedFloor)) out.add(e);
        return out;
    }

    private List<Leg> follow(IT_Lamp lamp, List<Entity> solid) {
        List<Leg> legs = new ArrayList<>();
        int before = 0;
        Entity from = lamp;
        int way = lamp.way, left = LONGEST * gp.tileSize, half = gp.tileSize / 2;
        Set<String> been = new HashSet<>();
        while (left > 0 && been.add(from.worldX + " " + from.worldY + " " + way)) {
            int x = from.worldX + half, y = from.worldY + half, dx = way == Entity.DIR_LEFT ? -1 : way == Entity.DIR_RIGHT ? 1 : 0, dy = way == Entity.DIR_UP ? -1 : way == Entity.DIR_DOWN ? 1 : 0;
            Entity[] met = new Entity[1];
            int far = way(from, solid, x, y, dx, dy, way, left, met);
            Entity hit = met[0];
            if (hit instanceof IT_Statue || hit instanceof IT_Crystal || hit instanceof IT_Lamp) far = Math.max(0, dx != 0 ? Math.abs(hit.worldX + half - x) - (hit instanceof IT_Crystal ? 18 : 26) : Math.abs(hit.worldY + half - y) - 6);
            legs.add(new Leg(from, way, far, before, hit));
            before += far;
            left -= far;
            if (!(hit instanceof IT_Statue s) || !s.isMirror() || s.isTurning()) break;
            from = s;
            way = s.looks();
        }
        return legs;
    }

    private void draw(Leg l, int far) {
        int half = gp.tileSize / 2, dx = l.way == Entity.DIR_LEFT ? -1 : l.way == Entity.DIR_RIGHT ? 1 : 0, dy = l.way == Entity.DIR_UP ? -1 : l.way == Entity.DIR_DOWN ? 1 : 0;
        add(l.from.worldX + half, l.from.worldY + half, dx, dy, dx != 0 ? l.from instanceof IT_Lamp ? 32 : 26 : dy < 0 ? 32 : l.from instanceof IT_Lamp ? 14 : 8, far);
        if (dy == 0) return;
        for (int i = count - 1; i >= 0 && rays.get(i).worldX == l.from.worldX + half && rays.get(i).tall > 0; i--) { // over the body of a statue it is only a glow
            Ray r = rays.get(i);
            Entity body = dy > 0 && l.from instanceof IT_Statue ? l.from : dy < 0 && l.hit instanceof IT_Statue ? l.hit : null;
            r.pale = body != null && r.worldY >= body.worldY + half && r.worldY < body.worldY + half + BODY;
        }
    }
    private static final int BODY = 96;                                         // pixels from its face to its foot

    private record Thing(Entity e, int far) {}

    /**
     * How many pixels it goes. It keeps the height it starts from: lower ground, with all that stands on it, lies below it, so that it
     * goes from hill to hill. What rises above that height stops it, and on its own height walls and things do.
     *
     * @param met what it ends at, if that is a thing
     */
    private int way(Entity from, List<Entity> solid, int x0, int y0, int dx, int dy, int way, int most, Entity[] met) {
        int t = gp.tileSize, height = ground(x0, y0), behind = 0, over = 0, last = 0, next = 0;
        List<Thing> things = new ArrayList<>();
        for (Entity e : solid) {
            int ex = e.worldX + e.solidArea.x, ey = e.worldY + e.solidArea.y, w = e.solidArea.width, h = e.solidArea.height;
            if (e == from || (dx != 0 ? y0 < ey || y0 >= ey + h : x0 < ex || x0 >= ex + w)) continue;
            int d = dx > 0 ? ex - x0 : dx < 0 ? x0 - ex - w : dy > 0 ? ey - y0 : y0 - ey - h;
            if (d >= 0 && d < most) things.add(new Thing(e, d));
        }
        things.sort(java.util.Comparator.comparingInt(Thing::far));
        environment.HillFront hills = gp.renderPipeline == null ? null : gp.renderPipeline.hillFront();
        for (int d = STEP; d < most + STEP; d += STEP) {
            int x = x0 + dx * d, y = y0 + dy * d, col = Math.floorDiv(x, t), row = Math.floorDiv(y, t);
            for (; next < things.size() && things.get(next).far() < d; next++) {
                Entity e = things.get(next).e();
                if (over > 0 || ground(e.worldX + e.solidArea.x + e.solidArea.width / 2, e.worldY + e.solidArea.y + e.solidArea.height / 2) != height) continue;
                met[0] = e;
                return things.get(next).far();
            }
            if (d >= most) break;
            if (x < 0 || y < 0 || x >= gp.tileM.currentMapCols * t || y >= gp.tileM.currentMapRows * t) return d;
            Cliffs.Cliff hill = hillAt(col, row);
            int here = hill == null ? 0 : gp.cliffs.total(hill);
            if (here > height) return d;
            // The edge of a hill made from single tiles: whether it goes out over the lower ground there, or comes to the next hill.
            boolean edge = hill != null && !gp.cliffs.shape(hill).isInside(col, row);
            if (hill == null && hillAt(col, row - 1) == null && hills != null && hills.isRock(col, row)) {
                int is = crosses(hills, col, row, dx, dy, way);
                if (is != 0 && is != last) {
                    last = is;
                    over += is;
                    if (over < 0) return d;
                }
                edge = last != 0 || over > 0;
            } else {
                last = 0;
                // The wall of such an edge may stand a tile before it, or behind it.
                edge |= hill == null && hills != null && (crosses(hills, col + dx, row + dy, dx, dy, way) > 0 || d > t && crosses(hills, col - dx, row - dy, dx, dy, way) != 0);
            }
            Rect at = new Rect(x - 2, y - 2, 4, 4);
            boolean wall = !edge && gp.cChecker.hitsWall(at) && !gp.eHandler.isWaterThere(at) && !gp.weather.isWater(col, row);
            behind = wall ? behind + STEP : 0;
            if (behind >= (over > 0 || here < height ? THICK_BELOW : THICK)) return d - behind + STEP;
        }
        return most;
    }

    /** Where it cannot be told from this tile, the next ones of the same rock tell it. */
    private int crosses(environment.HillFront hills, int col, int row, int dx, int dy, int way) {
        for (int i = 0; i < 3 && hills.isRock(col, row); i++, col += dx, row += dy) {
            int is = hills.crosses(col, row, way);
            if (is != 0) return is;
        }
        return 0;
    }

    private Cliffs.Cliff hillAt(int col, int row) {
        Cliffs.Cliff c = gp.cliffs == null || gp.cliffs.isEmpty() ? null : gp.cliffs.under(col, row);
        return c == null || c.room() ? null : c;
    }

    /** How high the ground is on which something stands here, up to the very edge of a hill. */
    private int ground(int x, int y) {
        int col = Math.floorDiv(x, gp.tileSize), row = Math.floorDiv(y, gp.tileSize);
        Cliffs.Cliff c = hillAt(col, row);
        return c != null && gp.cliffs.shape(c).isTop(col, row) ? gp.cliffs.total(c) : 0;
    }

    private void add(int x, int y, int dx, int dy, int start, int far) {
        if (far <= start) return;
        if (dx != 0) {
            ray().set(dx > 0 ? x + start : x - far, y, far - start, 0);
            return;
        }
        for (int d = start; d < far; d += gp.tileSize / 4) {                    // in pieces, so that people stand before some and behind others
            int part = Math.min(gp.tileSize / 4, far - d);
            ray().set(x, dy > 0 ? y + d : y - d - part, 0, part);
        }
    }

    private Ray ray() {
        if (count == rays.size()) rays.add(new Ray(gp));
        return rays.get(count++);
    }

    public boolean isOn() { return count > 0; }

    /** One is seen across this part of the world. */
    public boolean isOver(int x, int y, int w, int h) {
        int up = HIGH * gp.tileSize / 64, side = 8;
        for (int i = 0; i < count; i++) {
            Ray r = rays.get(i);
            int left = r.wide > 0 ? r.worldX : r.worldX - side, right = r.wide > 0 ? r.worldX + r.wide : r.worldX + side;
            int top = r.worldY - up - (r.wide > 0 ? side : 0), bottom = r.worldY - up + (r.wide > 0 ? side : r.tall);
            if (left < x + w && right > x && top < y + h && bottom > y) return true;
        }
        return false;
    }

    /** One goes over this piece of ground or ends on it. */
    public boolean touches(Rect r) {
        for (int i = 0; i < count; i++) if (new Rect(rays.get(i).worldX, rays.get(i).worldY, Math.max(1, rays.get(i).wide), Math.max(1, rays.get(i).tall)).intersects(r)) return true;
        return false;
    }

    public static boolean isBeam(Entity e) { return e instanceof Ray; }

    /** Everything to draw, sorted in with people and things. */
    public List<? extends Entity> toDraw() {
        if (gp.mapEditor.isActive() && ++drawn % 6 == 0) {                      // time stands still in the editor
            trace(true);
            for (Way w : ways.values()) w.reached = Integer.MAX_VALUE;
            shine(true, true);
            lookedAt = -100;                                                    // only the lamps that burn, once it is closed
        }
        return rays.subList(0, count);
    }

    private static final int LIGHTS = 22;                                       // at most: the screen has room for 50 of all kinds

    /** They light up what is beside them, and a crystal glows. */
    public void addLights(environment.Lightning l) {
        for (interactiveTile c : gp.iTile) if (c instanceof tile.IT_CrackedWall w) w.addLight(l); else if (c instanceof tile.IT_Plate p) p.addLight(l);
        if (count == 0) return;
        int t = gp.tileSize, left = gp.viewLeft() - t, top = gp.viewTop() - t, right = left + gp.screenWidth + 2 * t, bottom = top + gp.screenHeight + 2 * t, seen = 0;
        for (int i = 0; i < count; i++) seen += rays.get(i).inside(left, top, right, bottom);
        int each = Math.max(t * 5 / 4, seen / LIGHTS + 1), next = 0;
        for (int i = 0; i < count; i++) {
            Ray r = rays.get(i);
            int far = r.inside(left, top, right, bottom), x = Math.max(left, r.worldX), y = Math.max(top, r.worldY) - HIGH * t / 64;
            for (; next < far; next += each) l.addLight(r.wide > 0 ? x + next : r.worldX, r.wide > 0 ? r.worldY - HIGH * t / 64 : y + next, t * 3 / 2, GLOW, 0.24f);
            next -= far;
        }
        for (interactiveTile c : gp.iTile) if (c instanceof IT_Crystal k && k.isDown() && gp.isEntityInViewport(k, t)) l.addLight(k.worldX + t / 2, k.worldY + t / 2 - HIGH, t * 2, GLOW, 0.6f);
        for (interactiveTile c : gp.iTile) if (c instanceof IT_Statue s && s.awake() > 0f && gp.isEntityInViewport(s, t)) l.addLight(s.worldX + t / 2, s.worldY + t / 2 - HIGH, t * 2, GLOW, 0.2f * s.awake());
    }

    /** A straight part of one. */
    private static final class Ray extends Entity {

        private int wide, tall;
        private boolean pale;

        Ray(GamePanel gp) {
            super(gp);
            solidArea.setBounds(0, 0, 0, 0);
        }

        void set(int x, int y, int wide, int tall) {
            worldX = x;
            worldY = y;
            this.wide = wide;
            this.tall = tall;
            pale = false;
            depthSortYOffset = tall / 2 + 6;
        }

        /** How much of it is within these borders. */
        int inside(int left, int top, int right, int bottom) {
            if (worldX > right || worldY > bottom || worldX + wide < left || worldY + tall < top) return 0;
            return wide > 0 ? Math.min(right, worldX + wide) - Math.max(left, worldX) : Math.min(bottom, worldY + tall) - Math.max(top, worldY);
        }

        @Override
        public void draw(GdxRenderer g2) {
            int px = Math.max(1, (int) Math.round(gp.scale)), x = worldX - gp.viewLeft(), y = worldY - HIGH * gp.tileSize / 64 - gp.viewTop();
            if (x > gp.screenWidth || y > gp.screenHeight || x + wide < 0 || y + tall < 0) return;
            int beat = gp.ticks() / 12 % 4;
            if (pale) {
                band(g2, x, y, 2 * px, GLOW, 0.16f);
                band(g2, x, y, px, CORE, 0.3f);
                g2.setAlpha(1f);
                return;
            }
            band(g2, x, y, 4 * px, GLOW, 0.14f + 0.02f * beat);
            band(g2, x, y, 2 * px, GLOW, 0.34f);
            band(g2, x, y, px, CORE, 0.9f);
            g2.setColor(CORE);
            int run = 48, at = gp.ticks() * 2 % run;                            // sparks of dust that hang in it
            for (int d = at / (2 * px) * 2 * px; d < Math.max(wide, tall); d += run) {
                int aside = ((worldX + worldY + d / run * 5) % 3 - 1) * 2 * px;
                g2.setAlpha(0.5f);
                g2.fillRect(wide > 0 ? x + d : x + aside, wide > 0 ? y + aside : y + d, 2 * px, 2 * px);
            }
            g2.setAlpha(1f);
        }

        /** So many pixels to both sides of the line. */
        private void band(GdxRenderer g2, int x, int y, int side, Color c, float alpha) {
            g2.setColor(c);
            g2.setAlpha(alpha);
            if (wide > 0) g2.fillRect(x, y - side, wide, 2 * side);
            else g2.fillRect(x - side, y, 2 * side, tall);
        }
    }
}
