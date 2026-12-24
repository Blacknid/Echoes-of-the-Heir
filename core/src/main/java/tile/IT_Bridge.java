package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * Planks that come out, one after the other, once their signal was sent (without one the bridge is always there).
 * Where it lies, the water and the walls below no longer count. It leads along its longer side.
 * One from hill to hill is high: one can walk below it too (see {@link map.Decks}), and it is drawn after those who do.
 */
public class IT_Bridge extends interactiveTile {

    private static final int P = 4, PLANK = 4, ROUND = 64; // screen pixels of an art pixel, as big as those of the ground; art pixels: a step in length, and after so many the art repeats
    /** How wide the boards are, with the gap behind each. */
    private static final int[] BOARDS = {5, 4, 6, 5, 4, 5, 6, 4, 5, 5, 6, 4, 5};
    private static final int DONE = 1_000_000, FALLS = 7; // ticks: it has been there for long; until a plank is down

    public final String after;
    /** Which end gives it its height: left, right, top or bottom; empty = the one at the lower hill. */
    public final String from;
    /** At a hill of another height: empty = a ladder, "rolled" = one to kick down from above, "wall" = none. */
    public final String farEnd;
    private final int w, h;
    private static final gfx.Color SHADE = new gfx.Color(24, 24, 44);
    private int laid = -1;                               // ticks since the first plank; -1 = not yet
    private boolean known;
    private final Front front;
    private final Ladder ladder;
    private float unrolled = -1f;                       // how much of the ladder hangs down; less than zero = not known yet
    private float seen = 1f;                             // less while the player is below it
    private static final float THROUGH = 0.5f;
    private static final int POST = 6, TALL = 13, LOG = 9, SPAN = 33; // art pixels: a post, the logs between them, and about how far it is to the next

    public IT_Bridge(GamePanel gp, int worldX, int worldY, int w, int h, String after, String from, String farEnd) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.w = w;
        this.h = h;
        this.after = after;
        this.from = from;
        this.farEnd = farEnd;
        solidArea.setBounds(0, 0, 0, 0);
        front = new Front(gp);
        ladder = new Ladder(gp);
    }

    /** 0 the left or upper end, 1 the other one, -1 nobody said. */
    public int startsAt() { return from.equals(across() ? "left" : "top") ? 0 : from.equals(across() ? "right" : "bottom") ? 1 : -1; }

    private String mark() { return "ladder_" + worldX / gp.tileSize + "_" + worldY / gp.tileSize; }
    /** Nobody has to kick it down, or somebody has. */
    public boolean isLadderDown() { return !"rolled".equals(farEnd) || gp.eHandler.isMarked(mark()); }

    private boolean across() { return w >= h; }
    private int planks() { return Math.max(1, (across() ? w : h) / (PLANK * P)); }
    public boolean isOpen() { return laid >= opens; }
    /** At least its first plank is there. */
    public boolean isLaid() { return laid >= 0; }

    // ── How it is laid ───────────────────────────────────────────────────────

    private int opens;                                   // ticks after the first plank
    private float pace = 5f;                             // ticks from one plank to the next: a long one takes hardly longer than a short one
    private boolean backwards;                           // it begins at the end where the player is
    private map.Decks.Deck plan;                         // what it will be, while it is laid
    private int heard, landed;
    private float shaded = 1f;                           // the shadow of the hill comes last

    private boolean fromTheEnd() {
        int at = across() ? gp.player.getCenterX() - worldX : gp.player.worldY + gp.tileSize - worldY;
        return at > (across() ? w : h) / 2;
    }

    private void lay() {
        plan = gp.eHandler.secrets.decks.wouldBe(this);
        laid = heard = landed = 0;
        opens = Integer.MAX_VALUE;                       // for deck()
        backwards = fromTheEnd();
        int n = Math.max(1, lastDrawn() - firstDrawn());
        pace = Math.max(1.5f, Math.min(5f, 130f / n));
        opens = Math.round((n - 1) * pace) + FALLS + 2;
        unrolled = shaded = 0f;
    }

    private boolean isAllThere() { return isOpen() || laid < 0; } // or it is the plan in the map editor

    /** Ticks since the plank here came; less than 0 = not yet. In art pixels along the bridge. */
    private float age(int at) {
        if (isAllThere()) return DONE;
        int first = firstDrawn(), last = lastDrawn(), i = Math.max(0, Math.min(last - first - 1, Math.floorDiv(at, PLANK) - first));
        return laid - (backwards ? last - first - 1 - i : i) * pace;
    }

    /** How many planks have been there for so long. */
    private int reach(int ticks) { return laid < ticks ? 0 : Math.min(lastDrawn() - firstDrawn(), (int) ((laid - ticks) / pace) + 1); }
    private int from(int ticks) { return isAllThere() || !backwards ? firstDrawn() : lastDrawn() - reach(ticks); }
    private int to(int ticks) { return isAllThere() || backwards ? lastDrawn() : firstDrawn() + reach(ticks); }

    /** Art pixels above its place: it falls, and gives a little when it lands. */
    private static int above(float age) { return age >= FALLS + 3 ? 0 : age >= FALLS ? -1 : Math.round(8 * (1 - age * age / (FALLS * FALLS))); }

    /** In the world: where the next plank comes. */
    public int workX() { return across() ? worldX + tip() : worldX + w / 2; }
    public int workY() { return across() ? worldY + h / 2 : worldY + tip(); }
    private int tip() {
        if (laid < 0) return fromTheEnd() ? across() ? w : h : 0;
        return (backwards ? from(0) : to(0)) * PLANK * P;
    }

    private void lands() {
        int n = reach(FALLS);
        if (n <= landed) return;
        landed = n;
        int along = (backwards ? from(FALLS) : to(FALLS)) * PLANK * P, side = n % 2 == 0 ? 4 : (across() ? h : w) - 4;
        int x = across() ? worldX + along : worldX + side, y = across() ? worldY + side : worldY + along;
        if (laid - heard >= 5) {
            heard = laid;
            gp.playSE(SFX.WOOD, 0.45f, 0.82f + n * 7 % 5 * 0.05f);
        }
        if (n % 2 != 0 || !isInView()) return;
        if (plan != null) {
            int drop = drop(plan), foot = across() ? worldY + h + drop - 8 : y + drop;
            entity.Bits.crumbs(gp, SecretArt.folder(gp, style), SecretArt.frame(gp, style, "bridge", 1, 0), x, foot, drop);
        } else if (gp.eHandler.isInWaterZone(x - 4, y - 4, 8, 8)) entity.Bits.plop(gp, across() ? x : x + (side == 4 ? -14 : 14), across() ? worldY + h + 10 : y);
        else entity.Bits.dust(gp, x, y, 1);
    }

    private void ready() {
        laid = Math.max(laid, opens);
        plan = null;
        gp.playSE(SFX.THUD, 0.55f, 0.95f);
        if (!isInView()) return;
        gp.screenShake.shakeLight();
        int at = (backwards ? firstDrawn() : lastDrawn()) * PLANK * P;
        for (int i = 0; i < 3; i++) entity.Bits.dust(gp, across() ? worldX + at : worldX + w * i / 2.0, across() ? worldY + h * i / 2.0 : worldY + at, 3);
    }

    /** Goes on even when the player is far away from its corner. */
    public void tick() {
        if (laid < 0) {
            if (gp.eHandler.secrets.arrived(after)) {
                if (known) lay();
                else laid = DONE;
            }
        } else if (!isOpen()) {
            laid++;
            lands();
            if (isOpen()) ready();
        }
        known = true;
        map.Decks.Deck high = deck();
        if (high != null && isOpen()) trodden(high);
        swing();
        boolean down = isLadderDown();
        if (isLaid() && !isOpen()) return;
        shaded = Math.min(1f, shaded + 0.05f);
        unrolled = unrolled < 0 ? down ? 1f : 0f : down ? Math.min(1f, unrolled + 0.05f) : 0f;
    }

    @Override public String signal() { return after; }
    @Override public void unsolved() { if (after.isEmpty()) return;
        laid = -1;
        plan = null;
    }

    /** What it is as a high bridge, also while it is laid; null if it is none. */
    public map.Decks.Deck deck() {
        if (laid >= 0 && !isOpen()) return plan;
        return gp.eHandler.secrets.decks.of(this);
    }
    private map.DeckEnd end() {
        map.Decks.Deck d = deck();
        return d == null ? null : d.end;
    }

    /** Which planks there are: from this one to that one (without). At a hill of another height it ends sooner, or later, than it was drawn. */
    private int begin(map.DeckEnd e) { return e.across ? worldX : worldY; }
    private int firstPlank() {
        map.DeckEnd e = end();
        return e == null || e.dir > 0 ? 0 : Math.round((e.planks - (begin(e) + (across() ? 18 : 0))) / (float) (PLANK * P));
    }
    private int lastPlank() {
        map.DeckEnd e = end();
        return e == null || e.dir < 0 ? planks() : Math.max(firstPlank() + 1, Math.round((e.planks - (begin(e) - (across() ? 18 : e.isHidden() ? 14 : 0))) / (float) (PLANK * P)));
    }

    // ── Its end below a higher hill ──────────────────────────────────────────

    private static final int BESIDE = 14;                // art pixels of rail and beam on both sides of the planks
    private environment.HillEdge hills;
    private int[] rim;                                   // for each line of art pixels along it: where the hill begins; null = it goes below none
    private int deepest;                                 // as far as the planks go in
    private String rimOf = "";

    /** The higher hill begins over the planks, not below them. */
    private void lookAtRim() {
        map.DeckEnd e = end();
        String now = e == null || e.rise <= 0 || !e.across && !e.isHidden() ? "" : e.edge + " " + e.dir + " " + worldX + " " + worldY + " " + w + " " + h
            + " " + gp.cChecker.wallsVersion() + " " + System.identityHashCode(gp.cliffs) + gp.mapManager.currentMapId;
        if (now.equals(rimOf)) return;
        rimOf = now;
        rim = null;
        if (now.isEmpty()) return;
        if (hills == null) hills = new environment.HillEdge(gp);
        int wide = (across() ? h : w) / P;
        int[] found = hills.find(e.across, e.dir, e.edge, (across() ? worldY : worldX) - BESIDE * P, wide + 2 * BESIDE);
        deepest = e.edge;
        boolean any = false;
        for (int i = 0; i < found.length; i++) {
            if (found[i] == environment.HillEdge.NONE) found[i] = e.edge;
            else if (i >= BESIDE && i < BESIDE + wide) {
                any = true;
                deepest = e.dir > 0 ? Math.max(deepest, found[i]) : Math.min(deepest, found[i]);
            }
        }
        if (any) rim = found;
    }

    /** As far as it is drawn: a little below the hill, if it is one that is higher. */
    private int firstDrawn() {
        lookAtRim();
        return rim == null || end().dir > 0 ? firstPlank() : Math.min(firstPlank(), Math.floorDiv(deepest - begin(end()), PLANK * P));
    }
    private int lastDrawn() {
        lookAtRim();
        return rim == null || end().dir < 0 ? lastPlank() : Math.max(lastPlank(), Math.floorDiv(deepest - begin(end()) + PLANK * P - 1, PLANK * P));
    }

    /** A part of a picture on the screen, but nothing of it where the hill lies over it. */
    private void part(GdxRenderer g2, Sprite art, int x0, int y0, int x1, int y1, int sx0, int sy0, int sx1, int sy1) {
        if (rim == null) {
            g2.drawImage(art, x0, y0, x1, y1, sx0, sy0, sx1, sy1);
            return;
        }
        boolean across = across(), up = end().dir > 0;
        int left = gp.viewLeft(), top = gp.viewTop(), shift = across ? left : top, side = (across ? worldY - top : worldX - left) - BESIDE * P;
        int a = (across ? y0 : x0), b = across ? y1 : x1, from = across ? x0 : y0, to = across ? x1 : y1;
        for (int s = a; s < b; ) {
            int cut = cut(s - side) - shift, n = s + P;
            while (n < b && cut(n - side) - shift == cut) n += P;
            int f = up ? from : Math.max(from, cut), t = up ? Math.min(to, cut) : to;
            if (t > f) {
                if (across) g2.drawImage(art, f, s, t, n, sx0 + (f - from) / P, sy0 + (s - a) / P, sx0 + (t - from) / P, sy0 + (n - a) / P);
                else g2.drawImage(art, s, f, n, t, sx0 + (s - a) / P, sy0 + (f - from) / P, sx0 + (n - a) / P, sy0 + (t - from) / P);
            }
            s = n;
        }
    }

    private int cut(int side) { return rim[Math.max(0, Math.min(rim.length - 1, Math.floorDiv(side, P)))]; }

    /** Of the higher hill, on the last planks: wider the higher it is. */
    private void hillShade(GdxRenderer g2, float clear) {
        map.DeckEnd e = end();
        if (e == null || e.rise <= 0 || !isOpen() && !gp.mapEditor.isActive()) return;
        boolean across = across();
        int left = gp.viewLeft(), top = gp.viewTop(), wide = (across ? h : w), step = (across && e.dir > 0 ? 2 : 3) * Math.min(3, e.rise + 1) * P;
        g2.setColor(SHADE);
        for (int s = 0; s < wide; ) {
            int cut = rim == null ? e.planks : cut(s + BESIDE * P), n = s + P;
            while (n < wide && (rim == null || cut(n + BESIDE * P) == cut)) n += P;
            for (int k = 2; k > 0; k--) {
                int a = e.dir > 0 ? cut - k * step : cut, size = k * step;
                g2.setAlpha(clear * shaded * 0.2f);
                if (across) g2.fillRect(a - left, worldY + s - top, size, n - s);
                else g2.fillRect(worldX + s - left, a - top, n - s, size);
            }
            s = n;
        }
        g2.setAlpha(1f);
    }

    // ── The ladder ───────────────────────────────────────────────────────────

    /** What of the ladder is behind the planks, or the bundle on the hill that one kicks down. */
    private final class Ladder extends entity.Entity {
        Ladder(GamePanel gp) {
            super(gp);
            solidArea.setBounds(0, gp.tileSize, 0, 0);
            verb = "Kick down";
        }
        @Override public void draw(GdxRenderer g2) {
            map.DeckEnd e = end();
            if (e == null) return;
            if (e.kind == map.DeckEnd.Kind.ROLLED) bundle(g2, e);
            else ladder(g2, e, e.artTop(), IT_Bridge.this.worldY);
        }
        @Override public Rect artBounds() {
            map.DeckEnd e = end();
            return e == null ? new Rect(worldX, worldY, 0, 0) : new Rect(e.rollX() - 24, e.rollY() - 26, 48, 32);
        }
        @Override public void interact() {
            map.DeckEnd e = end();
            if (e == null || e.kind != map.DeckEnd.Kind.ROLLED) return;
            gp.eHandler.mark(mark());
            gp.playSE(SFX.WOOD, 0.9f, 0.7f);
            gp.playSE(SFX.THUD, 0.4f, 1.2f);
        }
    }

    /** Null if nothing of it has to be drawn before the planks. */
    public entity.Entity ladder() {
        map.DeckEnd e = end();
        if (e == null || !isOpen() || e.rise < 0 || e.kind == map.DeckEnd.Kind.WALL || e.isOpen() && e.isHidden()) return null;
        ladder.worldX = e.artX() - gp.tileSize / 2;
        ladder.worldY = (e.isOpen() ? e.artTop() : e.rollY()) - gp.tileSize;
        return ladder;
    }

    /** The rolled-up ladder, as something one can use. */
    public entity.Entity bundle() { return ladder; }

    private void bundle(GdxRenderer g2, map.DeckEnd e) {
        Sprite art = SecretArt.frame(gp, style, e.across ? "bridge_rope" : "bridge_ladder", 1, 0);
        int x = e.rollX() - gp.viewLeft() - 24, y = e.rollY() - gp.viewTop() - 26;
        if (e.across) {
            if (art != null) g2.drawImage(art, x, y, x + 12 * P, y + 10 * P, 0, 20, 12, 30);
            return;
        }
        if (art != null) g2.drawImage(art, x, y, x + 48, y + 32, 0, 12, 12, 20);
    }

    /** The part of it between these two heights in the world. */
    private void ladder(GdxRenderer g2, map.DeckEnd e, int from, int to) {
        if (e.across) {
            rope(g2, e, from, to);
            return;
        }
        Sprite art = SecretArt.frame(gp, style, "bridge_ladder", 1, 0);
        if (art == null) return;
        int top = Math.floorDiv(e.artTop(), P) * P, rows = (e.artFoot() - top) / P, x = Math.floorDiv(e.artX(), P) * P - 24 - gp.viewLeft(), hangs = Math.round(rows * Math.max(0f, unrolled));
        for (int r = 0; r < Math.min(rows, hangs); r++) {
            int y = top + r * P;
            if (y < from || y >= to) continue;
            int src = r < 4 ? r : r >= hangs - 3 ? 8 + r - (hangs - 3) : 4 + r % 4;
            g2.drawImage(art, x, y - gp.viewTop(), x + 48, y - gp.viewTop() + P, 0, src, 12, src + 1);
        }
    }

    private float swing;                                 // 0 to 1: how much the rope moves
    private int swings, climbedAt;

    private void swing() {
        map.DeckEnd e = end();
        if (e == null || !e.across || !e.isOpen()) return;
        boolean used = gp.eHandler.secrets.decks.rungs(gp.player) == e && gp.player.worldY != climbedAt;
        climbedAt = gp.player.worldY;
        swing += Math.max(-0.012f, Math.min(0.05f, (used ? 1f : 0f) - swing));
        swings = swing <= 0f ? 0 : swings + 1;
    }

    /** Beside a hill: a rope with rungs, seen from the side. It is tied to a post on the hill, or to the bridge. */
    private void rope(GdxRenderer g2, map.DeckEnd e, int from, int to) {
        Sprite art = SecretArt.frame(gp, style, "bridge_rope", 1, 0);
        if (art == null) return;
        boolean right = e.facing() > 0;
        int top = Math.floorDiv(e.artTop(), P) * P, rows = (e.artFoot() - top) / P, x = Math.floorDiv(e.ropeX(), P) * P - 4 * P - gp.viewLeft(), hangs = Math.round(rows * Math.max(0f, unrolled)), tied = e.rise > 0 ? 9 : 3;
        for (int r = tied; r < Math.min(rows, hangs); r++) {
            int y = top + r * P;
            if (y < from || y >= to) continue;
            int src = r >= hangs - 3 ? 6 + r - (hangs - 3) : (r - tied) % 6, aside = Math.round((float) Math.sin(swings * 0.11 - r * 0.16) * swing * 1.4f * r / rows) * P;
            g2.drawImage(art, x + aside, y - gp.viewTop(), x + aside + 8 * P, y - gp.viewTop() + P, 0, src, 8, src + 1);
        }
        for (int r = 0; r < tied && hangs > 0; r++) {
            int y = top + r * P, x0 = right ? x : x - 6 * P, src = (right ? 0 : 10) + r;
            if (y < from || y >= to) continue;
            if (e.rise < 0) g2.drawImage(art, x, y - gp.viewTop(), x + 8 * P, y - gp.viewTop() + P, 0, 10 + r, 8, 11 + r); // around the edge of the planks
            else g2.drawImage(art, x0, y - gp.viewTop(), x0 + 14 * P, y - gp.viewTop() + P, 8, src, 22, src + 1);
        }
    }

    /** The posts and the logs on the near side: in front of those who are on it. */
    private final class Front extends entity.Entity {
        Front(GamePanel gp) {
            super(gp);
            solidArea.setBounds(0, gp.tileSize, 0, 0);
        }
        @Override public void draw(GdxRenderer g2) {
            g2.setAlpha(seen);
            rail(g2, true);
            g2.setAlpha(1f);
        }
    }

    public entity.Entity front() {
        front.worldX = IT_Bridge.this.worldX;
        front.worldY = IT_Bridge.this.worldY + h + 2 - gp.tileSize;
        return front;
    }

    /** All that is seen of it from above, with its rails; null while no plank is there, or if it is far away. */
    public Rect drawnBounds() {
        if (laid < 0 || !isInView()) return null;
        int a = from(0) * PLANK * P, b = to(0) * PLANK * P, over = (TALL - 3) * P, side = 2 * P;
        return across() ? new Rect(worldX + a - side, worldY - over, b - a + 2 * side, h + over + 9 * P) : new Rect(worldX - side, worldY + a - over, w + 2 * side, b - a + over + side);
    }

    public boolean isInView() {
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop(), room = gp.tileSize * 2;
        return x < gp.screenWidth / gp.viewZoom + room && y < gp.screenHeight / gp.viewZoom + room && x + w > -room && y + h > -room;
    }

    /** Fade while the player is below. */
    public void showThrough(boolean below) { seen += Math.max(-0.05f, Math.min(0.05f, (below ? THROUGH : 1f) - seen)); }

    // ── How high it is: the shadow far below, and the legs ───────────────────

    private static final int CELL = 16, SLANT = 8;       // of the shadow; how far it goes aside for each tile of height
    private int[] ends;                                  // for each CELL along it: how far down the free ground goes, or -1
    private int endsFrom;
    private String endsOf = "";
    private final java.util.List<Leg> legs = new java.util.ArrayList<>();

    /** One tile of height is one tile on the screen, for the ground below it as well. */
    private int drop(map.Decks.Deck d) { return d.height * gp.tileSize; }

    /** Look again if the ground, the ladder or the bridge has changed. */
    private void lookBelow(map.Decks.Deck d) {
        map.DeckEnd e = d.end;
        String now = gp.cChecker.wallsVersion() + " " + d.height + " " + d.gap0 + " " + d.gap1 + " " + w + " " + h + (e == null ? "" : " " + e.planks) + style + gp.mapManager.currentMapId;
        if (now.equals(endsOf)) return;
        endsOf = now;
        legs.clear();
        int rim = 14, n = (d.gap1 - d.gap0 + 2 * rim) / CELL + 1;
        endsFrom = d.gap0 - rim;
        ends = new int[n];
        if (!d.across) return;
        int most = worldY + h + drop(d) + CELL;
        for (int i = 0; i < n; i++) {
            int x = Math.max(d.gap0, Math.min(d.gap1 - CELL, endsFrom + i * CELL)), y = worldY + h / 2;
            if (gp.cChecker.wallHits(new Rect(x, y, CELL, 8))) y = -1;
            else while (y < most && !gp.cChecker.wallHits(new Rect(x, y, CELL, 8))) y += 8;
            ends[i] = y;
        }
        int a = firstPlank() * PLANK, b = lastPlank() * PLANK, spans = Math.max(1, Math.round((b - a) / (float) SPAN));
        for (int i = 0; i <= spans; i++) {
            int x = worldX + (a - 1 + (b - a - POST + 2) * i / spans) * P;
            if (x < d.gap0 + 4 || x + POST * P > d.gap1 - 4) continue;
            int down = Math.min(end(x), end(x + POST * P));
            if (down >= worldY + h + drop(d) + 4) legs.add(new Leg(gp, x, worldY + h + drop(d))); // those behind them would never be seen
        }
    }

    private int end(int x) {
        int i = Math.floorDiv(x - endsFrom, CELL);
        return ends == null || i < 0 || i >= ends.length ? -1 : ends[i];
    }

    /** What holds it up. They are only seen: whoever walks there goes past them. */
    public java.util.List<? extends entity.Entity> legs() {
        map.Decks.Deck d = deck();
        if (d == null) return java.util.List.of();
        lookBelow(d);
        return isAllThere() ? legs : legs.stream().filter(l -> l.age() >= 0).toList();
    }

    private final class Leg extends entity.Entity {
        private final int foot;
        private float clear = 1f;                    // less while the player is behind it
        Leg(GamePanel gp, int x, int foot) {
            super(gp);
            this.foot = foot;
            worldX = x;
            worldY = foot - gp.tileSize;
            solidArea.setBounds(0, gp.tileSize, 0, 0);
        }
        /** It is let down once the planks above it lie. */
        private float age() { return IT_Bridge.this.age((worldX - IT_Bridge.this.worldX) / P + POST / 2) - FALLS; }
        @Override public Rect artBounds() { return new Rect(worldX, IT_Bridge.this.worldY, POST * P, foot - IT_Bridge.this.worldY); }
        @Override public void draw(GdxRenderer g2) {
            Sprite art = SecretArt.frame(gp, style, "bridge_legs", 1, 0);
            if (art == null) return;
            int x = worldX - gp.viewLeft(), from = IT_Bridge.this.worldY + h + 5 * P, most = (foot - 2 * P - from) / P, long_ = Math.max(1, Math.round(most * Math.min(1f, (age() + 1) / 14f))), to = from + long_ * P, top = gp.viewTop();
            boolean stands = long_ >= most;
            if (stands) to = foot - 2 * P;
            int feet = gp.player.worldY + gp.tileSize;
            boolean hides = feet < foot + 4 && feet > from && Math.abs(gp.player.getCenterX() - worldX - POST * P / 2) < 22 && gp.eHandler.secrets.decks.on(gp.player) == null;
            clear += Math.max(-0.06f, Math.min(0.06f, (hides ? 0.45f : 1f) - clear));
            g2.setAlpha(Math.min(seen, clear));
            g2.setShade(0.92f);
            for (int y = from; y < to; y += 16 * P) {
                int rows = Math.min(16, (to - y) / P);
                g2.drawImage(art, x, y - top, x + POST * P, y - top + rows * P, 0, 0, POST, rows);
            }
            if (stands) g2.drawImage(art, x - P, to - P - top, x + 7 * P, to + 3 * P - top, 0, 16, 8, 20);
            if (stands && to - from > 14 * P) { // braces up to the boards
                g2.drawImage(art, x - 8 * P, from - top, x + P, from + 10 * P - top, 8, 0, 17, 10);
                g2.drawImage(art, x + 5 * P, from - top, x + 14 * P, from + 10 * P - top, 20, 0, 29, 10);
            }
            g2.setShade(1f);
            if (stands && gp.eHandler.isInWaterZone(worldX, foot - 8, POST * P, 8)) {
                g2.setColor(new gfx.Color(222, 242, 255));
                g2.setAlpha(0.5f);
                g2.fillRect(x - 2 * P, foot - P - top, 10 * P, P);
            }
            g2.setAlpha(1f);
        }
    }

    /** 0 to 1: how much of its shadow falls on somebody whose feet are here, on the ground. */
    public float shadeAt(int x, int foot) {
        map.Decks.Deck d = deck();
        if (d == null) return 0f;
        lookBelow(d);
        if (!d.across) return 0f;
        int aside = SLANT * d.height, from = worldY + drop(d), to = from + h;
        if (x < d.gap0 || x > d.gap1 + aside || foot > end(Math.min(x, d.gap1 - 2)) + 8) return 0f;
        return Math.max(0f, Math.min(1f, Math.min(foot - from + 16, to - foot + 16) / 24f));
    }

    private void highShadow(GdxRenderer g2, map.Decks.Deck d) {
        if (!isInView()) return;
        lookBelow(d);
        int left = gp.viewLeft(), top = gp.viewTop(), aside = SLANT * d.height, soft = 2 * P;
        float strong = 0.33f - 0.03f * d.height;
        g2.setColor(SHADE);
        if (!d.across) { // it hides most of its shadow itself
            int from = Math.max(d.gap0 - 14, worldY + firstPlank() * PLANK * P) + drop(d) / 4, to = Math.min(d.gap1, worldY + lastPlank() * PLANK * P + (d.end == null ? 0 : drop(d) / 4));
            if (!isAllThere()) {
                from = Math.max(from, worldY + from(FALLS) * PLANK * P);
                to = Math.min(to, worldY + to(FALLS) * PLANK * P);
            }
            if (to <= from) return;
            g2.setAlpha(strong);
            g2.fillRect(worldX - left, from - top, w + 2 * P + aside, to - from);
            g2.setAlpha(strong / 2);
            g2.fillRect(worldX + w + 2 * P + aside - left, from - top, soft, to - from);
            g2.setAlpha(1f);
            return;
        }
        int y0 = worldY + drop(d), y1 = y0 + h;
        for (int i = 0; i < ends.length; i++) {
            int x = endsFrom + i * CELL, end = ends[i], wide = Math.min(CELL, d.gap1 + 14 - x);
            if (wide <= 0) break;
            if (!isAllThere() && age(Math.floorDiv(x + CELL / 2 - worldX, P)) < FALLS) continue;
            strip(g2, x - left, wide, y0 - soft, y0, end, top, strong / 2);
            strip(g2, x - left, wide, y0, y1, end, top, strong);
            strip(g2, x - left, wide, y1, y1 + soft, end, top, strong / 2);
        }
        g2.setAlpha(1f);
    }

    private static void strip(GdxRenderer g2, int x, int wide, int from, int to, int end, int top, float alpha) {
        int until = Math.min(to, end);
        if (until <= from) return;
        g2.setAlpha(alpha);
        g2.fillRect(x, from - top, wide, until - from);
    }

    // ── Somebody walks on it ─────────────────────────────────────────────────

    private final java.util.Map<entity.Entity, Integer> were = new java.util.WeakHashMap<>();
    private int quiet;

    /** Bits fall down to the ground, and it creaks. */
    private void trodden(map.Decks.Deck d) {
        if (quiet > 0) quiet--;
        if (!isInView()) return;
        trodden(d, gp.player);
        for (entity.Entity e : gp.monster) if (e != null) trodden(d, e);
        for (entity.Entity e : gp.npc) if (e != null) trodden(d, e);
    }

    private void trodden(map.Decks.Deck d, entity.Entity e) {
        int at = e.worldX * 31 + e.worldY;
        Integer was = were.put(e, at);
        if (was == null || was == at || gp.eHandler.secrets.decks.level(e, d) != map.Decks.UP || !d.box.contains(e.getCenterX(), e.worldY + gp.tileSize - 14)) return;
        if (Math.random() < 0.05) {
            int x = d.across ? e.getCenterX() + (int) (Math.random() * 40) - 20 : d.box.x + (Math.random() < 0.5 ? -10 : d.box.width + 10);
            int from = d.across ? worldY + h + 3 * P : e.worldY + gp.tileSize;
            if (!d.across || end(x) >= from + drop(d) - 16) entity.Bits.crumbs(gp, SecretArt.folder(gp, style), SecretArt.frame(gp, style, "bridge", 1, 0), x, from + drop(d) - 16 - (int) (Math.random() * 24), drop(d) - 20);
        }
        if (quiet > 0 || Math.random() > 0.03) return;
        quiet = 110 + (int) (Math.random() * 120);
        boolean below = gp.eHandler.secrets.decks.level(gp.player, d) == map.Decks.BELOW;
        double far = Math.hypot(gp.player.getCenterX() - e.getCenterX(), gp.player.getCenterY() - e.getCenterY()) / gp.tileSize;
        float gain = (below ? 0.34f : 0.18f) * (float) Math.max(0, 1 - far / 9);
        if (gain > 0.02f) gp.playSE(SFX.CREAK, gain, 1.15f + 0.25f * (float) Math.random());
    }

    /** Below the boards, with the ends of the logs that lie across it. */
    private void beam(GdxRenderer g2, int x, int y) {
        Sprite art = SecretArt.frame(gp, style, "bridge_legs", 1, 0);
        if (art == null || laid < 0 && !gp.mapEditor.isActive()) return;
        int a = firstDrawn() * PLANK, b = lastDrawn() * PLANK;
        for (int c = from(FALLS) * PLANK, end = to(FALLS) * PLANK; c < end; c += 8) {
            int n = Math.min(8, end - c);
            part(g2, art, x + c * P, y, x + (c + n) * P, y + 3 * P, 8, 12, 8 + n, 15);
        }
        int spans = Math.max(1, Math.round((b - a) / (float) SPAN));
        for (int i = 0; i < spans; i++) {
            int log = a + (b - a) * (2 * i + 1) / (2 * spans), at = x + (log - 3) * P;
            if (age(log) < FALLS) continue;
            part(g2, art, at, y - P, at + 6 * P, y + 4 * P, 16, 12, 22, 17);
        }
    }

    /** Logs with a post now and then: the far side, or the near one. One that leads down the screen has them on both sides, and its last posts in front. */
    private void rail(GdxRenderer g2, boolean near) {
        Sprite art = SecretArt.frame(gp, style, "bridge_posts", 1, 0);
        if (art == null || laid < 0 && !gp.mapEditor.isActive()) return;
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop(), a = firstDrawn() * PLANK, b = lastDrawn() * PLANK, from = from(FALLS) * PLANK, to = to(FALLS) * PLANK;
        if (!across()) {
            int left = x - 2 * P, right = x + w - (POST - 2) * P, last = y + b * P + P;
            if (near) {
                if (rim != null) return; // they are below the hill
                post(g2, art, left, last, b - 1);
                post(g2, art, right, last, b - 1);
                return;
            }
            for (int c = from; c < to; ) {
                int src = Math.floorMod(c, ROUND), n = Math.min(to - c, ROUND - src), at = y + c * P;
                part(g2, art, left, at, left + POST * P, at + n * P, 64, src, 64 + POST, src + n);
                part(g2, art, right, at, right + POST * P, at + n * P, 72, src, 72 + POST, src + n);
                c += n;
            }
            int spans = Math.max(1, Math.round((b - a) / (float) SPAN));
            for (int i = 0; i < spans; i++) {
                int at = a + (b - a - 4) * i / spans, foot = y + (at + 5) * P;
                post(g2, art, left, foot, at);
                post(g2, art, right, foot, at);
            }
            return;
        }
        int foot = near ? y + h + 3 * P : y + 2 * P;
        map.DeckEnd e = end();
        if (e != null && e.isOpen() && near == e.rise < 0) { // open where the ladder leads up or down
            if (e.dir < 0) a += 13;
            else b -= 13;
        }
        for (int c = Math.max(a, from), end = Math.min(b, to); c < end; ) {
            int src = Math.floorMod(c, ROUND), n = Math.min(end - c, ROUND - src);
            part(g2, art, x + c * P, foot - LOG * P, x + (c + n) * P, foot, src, 0, src + n, LOG);
            c += n;
        }
        int spans = Math.max(1, Math.round((b - a) / (float) SPAN));
        for (int i = rim != null && e.dir < 0 && a == firstDrawn() * PLANK ? 1 : 0, n = rim != null && e.dir > 0 && b == lastDrawn() * PLANK ? spans - 1 : spans; i <= n; i++) {
            int at = a - 1 + (b - a - POST + 2) * i / spans;
            post(g2, art, x + at * P, foot + P, at + POST / 2);
        }
    }

    /** @param at where along the bridge: it is put there once the planks lie */
    private void post(GdxRenderer g2, Sprite art, int x, int foot, int at) {
        float age = age(at) - FALLS;
        if (age < 0) return;
        foot -= Math.max(0, 4 - Math.round(age)) * P;
        part(g2, art, x, foot - TALL * P, x + POST * P, foot, 0, 16, POST, 16 + TALL);
    }

    /** The planks of a high bridge, over what is below. */
    public void drawHigh(GdxRenderer g2) {
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        map.DeckEnd e = end();
        Sprite more = SecretArt.frame(gp, style, "bridge_ladder", 1, 0);
        if (across() && e != null && more != null) { // it is held at the rock
            int end = x + (e.dir > 0 ? lastPlank() : firstPlank()) * PLANK * P, a = e.dir > 0 ? end - 24 : end + 24;
            g2.setAlpha(seen);
            if (rim == null && age((e.dir > 0 ? lastPlank() : firstPlank() + 1) * PLANK - 1) >= FALLS) g2.drawImage(more, a, y + h + P, end, y + h + 9 * P, 22, 0, 28, 8);
        }
        planks(g2, seen);
        g2.setAlpha(seen);
        if (across()) beam(g2, x, y + h + 3 * P);
        rail(g2, false);
        hillShade(g2, seen);
        g2.setAlpha(seen);
        if (e != null && e.isOpen()) ladder(g2, e, e.rise < 0 || e.isHidden() ? e.artTop() : worldY, Integer.MAX_VALUE);
        else if (e != null && isOpen() && e.kind == map.DeckEnd.Kind.ROLLED && e.rise < 0) bundle(g2, e);
        g2.setAlpha(1f);
    }

    @Override
    public void drawFlat(GdxRenderer g2) {
        map.Decks.Deck high = deck();
        if (high != null) highShadow(g2, high);
        else {
            planks(g2, 1f);
            if (isInView()) rail(g2, false);
        }
    }

    private void planks(GdxRenderer g2, float clear) {
        boolean plan = gp.mapEditor.isActive();
        Sprite all = SecretArt.frame(gp, style, "bridge", 1, 0);
        if (laid < 0 && !plan || all == null) return;
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        if (x > gp.screenWidth / gp.viewZoom || y > gp.screenHeight / gp.viewZoom || x + w < 0 || y + h < 0) return;
        int first = firstDrawn() * PLANK, last = lastDrawn() * PLANK; // art pixels, like all here
        int lo = plan ? first : from(0) * PLANK, hi = plan ? last : to(0) * PLANK, wide = (across() ? h : w) / P;
        boolean high = deck() != null;
        g2.setColor(SHADE); // it lies a little above the water
        g2.setAlpha(0.34f);
        if (!high && across()) g2.fillRect(x + lo * P, y + h + P, (hi - lo) * P, 3 * P);
        else if (!high) {
            g2.fillRect(x + w + 2 * P, y + lo * P, 2 * P, (hi - lo) * P);
            g2.fillRect(x, y + hi * P, w + 2 * P, 2 * P);
        }
        g2.setAlpha(clear);
        for (int from = Math.floorDiv(first, ROUND) * ROUND, i = 0; from < last; from += BOARDS[i], i = (i + 1) % BOARDS.length) {
            int a = Math.max(first, from), b = Math.min(last, from + BOARDS[i]);
            if (a >= b) continue;
            float since = plan ? DONE : age(a);
            if (since < 0) continue;
            int falls = Math.max(across() ? -1 : 0, above(since)) * P, src = Math.floorMod(a, ROUND); // it drops into place
            g2.setAlpha(clear * Math.min(1f, (since + 1) / 4f));
            for (int c = 0; c < wide; ) { // shaded on both sides, and as much between as needed
                int left = wide - c, side = Math.min(16, wide / 2), part = c == 0 || left <= side ? Math.min(side, left) : Math.min(16, left - side);
                int row = c == 0 ? 0 : left <= side ? 48 - left : 16;
                if (across()) part(g2, all, x + a * P, y + c * P - falls, x + b * P, y + (c + part) * P - falls, src, row, src + b - a, row + part);
                else part(g2, all, x + c * P, y + a * P - falls, x + (c + part) * P, y + b * P - falls, 64 + row, src, 64 + row + part, src + b - a);
                c += part;
            }
            if (across()) part(g2, all, x + a * P, y + h - falls, x + b * P, y + h + 3 * P - falls, src, 48, src + b - a, 51);
        }
        g2.setAlpha(clear);
        int[] ends = {first, last - 1};
        for (int at : ends) { // a dark line where it begins and ends
            if (!plan && age(at) < FALLS + 3 || rim != null && at == first == end().dir < 0) continue;
            if (across()) g2.drawImage(all, x + at * P, y, x + (at + 1) * P, y + h, 112, 0, 113, 48);
            else g2.drawImage(all, x, y + at * P, x + w, y + (at + 1) * P, 0, 52, 48, 53);
        }
        g2.setAlpha(1f);
    }

    @Override public void draw(GdxRenderer g2) { }
    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }

    @Override
    public Sprite portraitSprite() {
        Sprite s = SecretArt.frame(gp, style, "bridge", 1, 0);
        return s == null ? null : s.getSubimage(0, 0, 32, 32);
    }
}
