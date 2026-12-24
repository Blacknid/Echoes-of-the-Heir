package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import entity.Fall;
import entity.PieceArt;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A piece of floor with cracks. One kind gives way to blows, to the hero who jumps down on it and to a big crate that falls
 * there: all of it, for good. The other gives way under the feet, tile by tile, and grows back. Below is only a pit, or
 * another place. Monsters and crates fall in; see {@link Fall}.
 */
public class IT_CrackedFloor extends interactiveTile {

    private static final int SOFT = 3;                            // hits it bears; the next one breaks it
    private static final int BEARS = 42, GONE = 300, BACK = 24;   // ticks from a step until a tile falls; until it is back; that takes so long

    private final int cols, rows, w, h;
    private final String signal;
    /** It crumbles where somebody steps. */
    public boolean underFeet;
    /** Only a strong blow breaks it. */
    public boolean strong;
    /** One gets somewhere through it. */
    public boolean away;
    public String map = "", spot = "";
    public int col = -1, row = -1;
    /** "ground", "slabs", or empty: what fits the place. */
    public String look = "";

    private final int[][] since;                                  // ticks since somebody stepped on it, or 0
    private int hits, shakes, struckAt = -100, trickle = 90, brokeAt = -100;
    private FloorArt art;
    private String artKey = "";

    public IT_CrackedFloor(GamePanel gp, int worldX, int worldY, int w, int h, String signal) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.w = w;
        this.h = h;
        this.signal = signal;
        cols = Math.max(1, w / gp.tileSize);
        rows = Math.max(1, h / gp.tileSize);
        since = new int[cols][rows];
        depthSortYOffset = -gp.tileSize;
        setHurtRect(0, 0, w, h);
        fitsHole();
    }

    private String mark() { return markAt(worldX / gp.tileSize, worldY / gp.tileSize); }
    public static String markAt(int col, int row) { return "hole" + col + "_" + row; }
    public boolean isBroken() { return !underFeet && gp.eHandler.isMarked(mark()); }
    @Override public String signal() { return signal; }

    /** In a session with others it is only a floor: everybody would have to fall at once. */
    private boolean alone() { return !gp.multiplayerMode && (gp.bleSession == null || !gp.bleSession.isActive()); }

    /** One can fall through it to another place. */
    public boolean leadsAway() { return away && !map.isBlank(); }

    /** The hero cannot walk into it: only a pit, which was broken open. */
    private boolean stops() { return !underFeet && !leadsAway(); }

    // ── Its tiles ────────────────────────────────────────────────────────────

    private boolean isOpen(int c, int r) { return underFeet ? since[c][r] >= BEARS && since[c][r] < GONE : isBroken() && lid(c, r) == null; }

    /** The big crate that lies in it there. */
    private Breakable lid(int c, int r) {
        if (!stops()) return null;
        for (interactiveTile t : gp.iTile) if (t instanceof Breakable b && b.isSunkAt(worldX / gp.tileSize + c, worldY / gp.tileSize + r)) return b;
        return null;
    }

    /** The tile of it, open or not, or null: {column, row}. */
    private int[] tileAt(int x, int y) {
        int c = Math.floorDiv(x - worldX, gp.tileSize), r = Math.floorDiv(y - worldY, gp.tileSize);
        return c < 0 || r < 0 || c >= cols || r >= rows ? null : new int[] { c, r };
    }

    public boolean isOpenAt(int x, int y) {
        int[] at = tileAt(x, y);
        return at != null && isOpen(at[0], at[1]);
    }

    private Rect box(int c, int r) { return new Rect(worldX + c * gp.tileSize, worldY + r * gp.tileSize, gp.tileSize, gp.tileSize); }

    /** The open tile that whoever stands here falls into, or null. */
    public Rect under(Rect feet) {
        int x = feet.x + feet.width / 2, y = feet.y + feet.height / 2, in = 5;
        int[] at = tileAt(x, y);
        if (at == null || !isOpen(at[0], at[1])) return null;
        Rect b = box(at[0], at[1]);
        boolean left = x - b.x < in && !isOpenAt(b.x - 4, y), right = b.x + b.width - x < in && !isOpenAt(b.x + b.width + 4, y);
        return left || right || y - b.y < in && !isOpenAt(x, b.y - 4) ? null : b;
    }

    /** The first open tile that this touches, or null. */
    public Rect touched(Rect r) {
        for (int c = 0; c < cols; c++) for (int k = 0; k < rows; k++) if (isOpen(c, k) && box(c, k).intersects(r)) return box(c, k);
        return null;
    }

    /** The lower edge of the pit here: what is in it is not seen below that. */
    public int edgeBelow(int x, int y) {
        int[] at = tileAt(x, y);
        if (at == null) return worldY + h;
        int r = at[1];
        while (r + 1 < rows && isOpen(at[0], r + 1)) r++;
        return worldY + (r + 1) * gp.tileSize - gp.tileSize / 8;
    }

    /** All of it, for those who walk around it; of one that is open only what is open. */
    public void addTo(java.util.List<Rect> solid, boolean onlyOpen) {
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) if (isOpen(c, r) || !onlyOpen && underFeet) solid.add(box(c, r));
    }

    private void fitsHole() {
        int ts = gp.tileSize, c0 = cols, c1 = -1, r0 = rows, r1 = -1;
        if (stops() && isBroken()) for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) if (isOpen(c, r)) {
            c0 = Math.min(c0, c);
            c1 = Math.max(c1, c);
            r0 = Math.min(r0, r);
            r1 = Math.max(r1, r);
        }
        collision = c1 >= 0;
        if (collision) solidArea.setBounds(c0 * ts + ts / 8, r0 * ts + ts / 8, (c1 - c0 + 1) * ts - ts / 4, (r1 - r0 + 1) * ts - ts / 4);
        else solidArea.setBounds(0, 0, w, h);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    // ── It gives way ─────────────────────────────────────────────────────────

    @Override
    public void onAttackHit(Entity player) {
        if (underFeet || isBroken() || !alone()) return;
        if (gp.player.breaksWalls()) breaks();
        else if (gp.player.attackCone == null || gp.cChecker.checkEntityConeAll(gp.player.attackCone, gp.monster).isEmpty()) struck(); // in a fight nobody aims at the floor
    }

    private void struck() {
        if (gp.ticks() - struckAt < 8) return;
        struckAt = gp.ticks();
        if (!strong && ++hits > SOFT) {
            breaks();
            return;
        }
        shakes = 8;
        Bits.dust(gp, worldX + w / 2.0, worldY + h / 2.0, 4 + hits);
        if (!strong) crumble(cols / 2, rows / 2, 1 + hits);
        gp.playSE(SFX.THUD, 0.6f, (leadsAway() ? 0.9f : 1.3f) - 0.08f * hits);
        gp.playSE(SFX.WOOD, 0.3f, 0.55f);
    }

    /** Somebody or something heavy comes down here. */
    public boolean isUnder(int x, int y) {
        int more = gp.tileSize / 4;
        return !isBroken() && x >= worldX - more && y >= worldY - more && x <= worldX + w + more && y <= worldY + h + more;
    }

    /** From above: this breaks it whatever it is like. */
    public void crashes(int x, int y) {
        if (!alone()) return;
        if (!underFeet) {
            breaks();
            return;
        }
        int[] at = tileAt(x, y);
        if (at != null && since[at[0]][at[1]] < BEARS) opens(at[0], at[1]);
    }

    void breaks() {
        if (isBroken()) return;
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) crumble(c, r, w * h > 4 * gp.tileSize * gp.tileSize ? 6 : 9);
        gp.eHandler.mark(mark());
        brokeAt = gp.ticks();
        fitsHole();
        gp.playSE(SFX.BREAK_CLAY, 1f, 0.55f);
        gp.playSE(SFX.THUD, 1f, 0.7f);
        gp.screenShake.shakeMedium();
        if (leadsAway()) gp.eHandler.secrets.found();
        Rect hole = new Rect(worldX + solidArea.x, worldY + solidArea.y, solidArea.width, solidArea.height);
        if (stops() && hole.intersects(gp.player.ground())) gp.player.isThrownAside(hole, isIn(gp.player.ground(), artBounds()));
        gp.eHandler.secrets.send(signal);
    }

    private void opens(int c, int r) {
        since[c][r] = BEARS;
        crumble(c, r, 9);
        gp.playSE(SFX.BREAK_CLAY, 0.6f, 0.7f);
        gp.screenShake.shakeLight();
    }

    private void crumble(int c, int r, int many) {
        picture();
        Rect b = box(c, r);
        String key = SecretArt.folder(gp, style) + (hasSlabs(gp, look, style) ? "slabs" : "ground" + gp.mapManager.currentMapId + worldX + "_" + worldY);
        if (many > 4) Bits.cavesIn(gp, key, art.whole(), b, gp.tileSize / CrackArt.ART, many);
        else Bits.breakUp(gp, key, art.whole(), PieceArt.Kind.CLAY, b.x + b.width / 2, b.y + b.height * 3 / 4, b.width / 2, b.height / 3, gp.tileSize / CrackArt.ART, many);
    }

    /** As if nobody had ever been here. */
    public void heal() {
        hits = 0;
        for (int[] column : since) java.util.Arrays.fill(column, 0);
    }

    /** Once a tick, also far away. */
    public void tick() {
        if (shakes > 0) shakes--;
        fitsHole();
        if (!alone()) return;
        if (underFeet) tickTiles();
        if (!underFeet && !isBroken()) {
            trickles();
            return;
        }
        for (int i = 0; i < gp.monster.length; i++) {
            Entity m = gp.monster[i];
            if (m == null || !Fall.canFall(m) || gp.eHandler.secrets.decks.apart(this, m)) continue;
            Rect at = under(m.ground());
            if (at != null) gp.fall.takes(m, this, at);
        }
        for (interactiveTile t : gp.iTile) {
            if (!(t instanceof Breakable b) || !b.stands()) continue;
            Rect a = b.solidArea, at = under(new Rect(b.worldX + a.x, b.worldY + a.y, a.width, a.height));
            if (at != null) takes(b, at.x + at.width / 2, at.y + at.height / 2);
        }
        if (underFeet && !leadsAway() && gp.fall.mayTakeHero()) {
            Rect at = under(gp.player.ground());
            if (at != null) gp.fall.takesHero(this, at);
        }
    }

    /** A crate comes into the pit. A big one lies in it like a lid, if nobody needs the way through. */
    void takes(Breakable b, int x, int y) {
        if (b.isHeavy() && stops()) b.fills(Math.floorDiv(x, gp.tileSize), Math.floorDiv(y, gp.tileSize));
        else b.fallsInto(this, x, y);
        fitsHole();
    }

    private void tickTiles() {
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            if (since[c][r] == 0) {
                if (!isSteppedOn(c, r)) continue;
                gp.playSE(SFX.STEP_STONE, 0.7f, 0.7f);
                Bits.dust(gp, worldX + (c + 0.5) * gp.tileSize, worldY + (r + 0.7) * gp.tileSize, 3);
            }
            if (since[c][r] >= GONE - 1 && since[c][r] < GONE && isBusy(box(c, r))) continue;
            since[c][r]++;
            if (since[c][r] == BEARS) opens(c, r);
            if (since[c][r] == GONE) gp.playSE(SFX.STEP_STONE, 0.35f, 0.6f);
            if (since[c][r] >= GONE + BACK) since[c][r] = 0;
        }
    }

    private boolean isSteppedOn(int c, int r) {
        Rect b = box(c, r);
        if (!gp.player.isHopping() && isIn(gp.player.ground(), b) && !gp.eHandler.secrets.decks.apart(this, gp.player)) return true;
        for (Entity m : gp.monster) if (m != null && Fall.canFall(m) && isIn(m.ground(), b) && !gp.eHandler.secrets.decks.apart(this, m)) return true;
        for (interactiveTile t : gp.iTile) if (t instanceof Breakable k && k.stands() && isIn(k.ground(), b)) return true;
        return false;
    }

    private static boolean isIn(Rect feet, Rect box) { return box.contains(feet.x + feet.width / 2, feet.y + feet.height / 2); }

    private boolean isBusy(Rect b) {
        if (gp.player.ground().intersects(b) || gp.fall.isIn(b)) return true;
        for (Entity m : gp.monster) if (m != null && m.alive && m.ground().intersects(b)) return true;
        return false;
    }

    /** Where it goes down to another place some dust falls into it now and then. */
    private void trickles() {
        if (!leadsAway() || --trickle > 0) return;
        trickle = 140 + (int) (Math.random() * 180);
        if (Math.hypot(gp.player.getCenterX() - worldX - w / 2.0, gp.player.getCenterY() - worldY - h / 2.0) > gp.tileSize * 4) return;
        Bits.dust(gp, worldX + w / 2.0 + (Math.random() - 0.5) * 20, worldY + h / 2.0, 2 + hits);
        gp.playSE(SFX.STEP_STONE, 0.15f, 0.5f);
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    /** Slabs, if nobody has said it: only in caves the ground is of stone. */
    public static boolean hasSlabs(GamePanel gp, String look, String style) { return look.isEmpty() ? !FloorArt.isStone(gp, style) : look.equals("slabs"); }

    private Sprite picture() {
        boolean slabs = hasSlabs(gp, look, style);
        String key = SecretArt.folder(gp, style) + slabs + underFeet;
        if (!slabs && gp.mapEditor.isActive()) for (int l = 0; l < gp.tileM.mapLayers.size(); l++) for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            int x = worldX / gp.tileSize + c, y = worldY / gp.tileSize + r;
            if (x >= 0 && y >= 0 && x < gp.tileM.currentMapCols && y < gp.tileM.currentMapRows) key += "," + gp.tileM.getRawGid(l, x, y);
        }
        if (art == null || !key.equals(artKey)) art = new FloorArt(gp, style, worldX / gp.tileSize, worldY / gp.tileSize, cols, rows, slabs, underFeet);
        artKey = key;
        int[][] stage = new int[cols][rows];
        boolean broken = isBroken();
        for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) stage[c][r] = underFeet ? stageOf(since[c][r]) : broken ? FloorArt.OPEN : hits;
        return art.picture(stage);
    }

    private static int stageOf(int ticks) {
        if (ticks < BEARS) return ticks == 0 ? 0 : 1 + ticks * 2 / BEARS;
        return ticks < GONE ? FloorArt.OPEN : 3 - (ticks - GONE) * 4 / (BACK + 1);
    }

    @Override
    public void drawFlat(GdxRenderer g2) {
        int ts = gp.tileSize, x = worldX - gp.viewLeft(), y = worldY - gp.viewTop(), px = ts / CrackArt.ART;
        if (x + w < -ts || y + h < -ts || x > gp.screenWidth + ts || y > gp.screenHeight + ts) return;
        Sprite s = picture();
        g2.drawImage(s, x + (shakes / 2 % 2) * px, y, w, h);
        if (underFeet) for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) if (since[c][r] > BEARS / 3 && since[c][r] < BEARS && since[c][r] / 3 % 2 == 0) // it shakes before it falls
            g2.drawImage(s.getSubimage(c * CrackArt.ART, r * CrackArt.ART, CrackArt.ART, CrackArt.ART), x + c * ts + px, y + r * ts, ts, ts);
        if (stops() && isBroken()) for (int c = 0; c < cols; c++) for (int r = 0; r < rows; r++) {
            Breakable b = lid(c, r);
            if (b != null) b.drawLid(g2, x + c * ts, y + r * ts);
        }
    }

    /** What the mouse is about to place. */
    @Override public void draw(GdxRenderer g2) { if (gp.mapEditor.isActive()) drawFlat(g2); }
    @Override public Sprite portraitSprite() { return FloorArt.icon(gp, style); }
    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }
}
