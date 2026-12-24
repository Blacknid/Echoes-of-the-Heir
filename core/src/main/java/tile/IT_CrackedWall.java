package tile;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import entity.PieceArt;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import map.Ambush;

/**
 * A piece of wall with cracks in it. They grow with every hit until it breaks for good; a spin, a dash attack, a heavy sword
 * or a big crate that falls on it break it at once. Behind it is the floor that was painted there, or a hole in the rock,
 * which may lead to another place. The cracks are painted into the tiles of the wall itself, see {@link CrackArt}.
 */
public class IT_CrackedWall extends interactiveTile implements Hole {

    /** FLOOR: the wall is gone, one sees what is painted there. HOLE: a dark one stays. AWAY: one can walk into it. */
    public enum Behind { FLOOR, HOLE, AWAY;
        public static Behind of(String s) { return "hole".equals(s) ? HOLE : "away".equals(s) ? AWAY : FLOOR; }
    }

    private static final Color GLOW = new Color(255, 214, 140);
    private static final int SOFT = 3;                            // hits it bears; the next one breaks it

    private final int w, h;
    private final boolean rock;
    private final String signal;
    public Behind behind = Behind.FLOOR;
    /** Where it leads, if it does. */
    public String map = "", spot = "";
    public int col = -1, row = -1;
    /** Only a strong blow breaks it. */
    public boolean strong;
    /** Who comes out of it, and whether the signal waits until they are beaten. */
    public String monster = "";
    public int count;
    public boolean afterFight;

    private final Ambush ambush;
    private boolean sent;                                         // the monsters
    private int hits, shakes, struckAt = -100, trickle = 60;

    public IT_CrackedWall(GamePanel gp, int worldX, int worldY, int w, int h, boolean rock, String signal) {
        super(gp, worldX / gp.tileSize, worldY / gp.tileSize);
        this.worldX = worldX;
        this.worldY = worldY;
        this.w = w;
        this.h = h;
        this.rock = rock;
        this.signal = signal;
        ambush = new Ambush(gp);
        solidArea.setBounds(0, 0, w, h);
        solidAreaDefaultX = solidAreaDefaultY = 0;
        setHurtRect(0, 0, w, h);
        depthSortYOffset = h - gp.tileSize;
        collision = true;
    }

    private String mark() { return markAt(worldX / gp.tileSize, worldY / gp.tileSize); }
    public static String markAt(int col, int row) { return "cracked" + col + "_" + row; }
    public boolean isBroken() { return gp.eHandler.isMarked(mark()); }

    /** One can walk into it. */
    public boolean isOpen() { return behind != Behind.HOLE && isBroken(); }
    /** ... and gets somewhere else. */
    public boolean leadsAway() { return behind == Behind.AWAY && !map.isBlank() && isBroken(); }

    /** The free way through the wall. */
    public Rect way() {
        if (behind == Behind.FLOOR) return artBounds();
        int wide = Math.max(gp.tileSize, CrackArt.half(w * CrackArt.ART / gp.tileSize) * 2 * px());
        return new Rect(worldX + (w - wide) / 2, worldY, wide, h);
    }

    /** Who is in here goes to the other place. */
    public Rect mouth() {
        Rect r = way();
        int ts = gp.tileSize;
        return new Rect(r.x + ts / 8, r.y, r.width - ts / 4, r.height - ts * 9 / 16);
    }

    /** Where it stands in front of others, or behind them. */
    public int bottom() { return worldY + h; }

    @Override public String map() { return map; }
    @Override public String spot() { return spot; }
    @Override public int col() { return col; }
    @Override public int row() { return row; }

    private int px() { return gp.tileSize / CrackArt.ART; }

    @Override public String signal() { return signal; }
    @Override public void unsolved() { if (afterFight) sent = false; }

    /** As if nobody had ever hit it. */
    public void heal() {
        hits = 0;
        sent = false;
        ambush.vanish();
    }

    @Override
    public void update() {
        super.update();
        if (shakes > 0) shakes--;
        collision = !isOpen();
        if (isBroken() || --trickle > 0) return;                  // now and then something trickles out of it
        trickle = 130 + (int) (Math.random() * 170);
        double far = Math.hypot(gp.player.getCenterX() - worldX - w / 2.0, gp.player.getCenterY() - worldY - h);
        if (far > gp.tileSize * 4) return;
        Bits.dust(gp, worldX + w / 2.0 + (Math.random() - 0.5) * 20, foot() - 6, 2 + hits);
        if (hits > 0) gp.playSE(SFX.STEP_WOOD, 0.18f, 0.5f);
    }

    /** Once a tick, also far away. */
    public void tick() {
        if (!isBroken()) return;
        if (!sent && afterFight && !monster.isBlank() && !signal.isEmpty() && !gp.eHandler.isMarked(signal)) release(); // somebody began again in the middle of it
        if (!sent) return;
        ambush.tick();
        if (afterFight && ambush.isOver()) gp.eHandler.secrets.send(signal);
    }

    private void release() {
        sent = true;
        int ts = gp.tileSize;
        ambush.start(monster, Math.max(1, count), new Rect(worldX - ts, worldY + h - ts / 2, w + 2 * ts, ts * 5 / 2), false);
    }

    public void drawPuddles(GdxRenderer g2) { ambush.draw(g2); }

    /** Where the rock ends, in world pixels. */
    private int foot() { return worldY + h - (looks == null ? 0 : (looks.length - 1 - end) * px()); }

    // ── Blows ────────────────────────────────────────────────────────────────

    @Override
    public void onAttackHit(Entity player) {
        if (isBroken()) return;
        if (gp.player.breaksWalls()) breaks();
        else struck(!strong);
    }

    /** A blow, or a big crate that is pushed against it. @param grows whether the cracks grow by it */
    public void struck(boolean grows) {
        if (isBroken() || gp.ticks() - struckAt < 8) return;
        struckAt = gp.ticks();
        if (grows && ++hits > SOFT) {
            breaks();
            return;
        }
        shakes = 8;
        Bits.dust(gp, worldX + w / 2.0, foot() - 6, 4 + hits);
        if (grows) crumble(1 + hits, false);
        gp.playSE(SFX.THUD, 0.6f, 1.3f - 0.1f * hits);            // hollow
        gp.playSE(SFX.WOOD, 0.3f, 0.6f);
    }

    /** Something heavy comes down here. */
    public boolean isUnder(Rect r) { return !isBroken() && new Rect(worldX - 12, worldY - 12, w + 24, h + 24).intersects(r); }

    public void breaks() {
        if (isBroken()) return;
        look();
        crumble(9, true);
        gp.eHandler.mark(mark());
        collision = !isOpen();
        gp.playSE(SFX.BREAK_CLAY, 1f, 0.6f);
        gp.playSE(SFX.THUD, 0.9f, 0.8f);
        gp.screenShake.shakeMedium();
        gp.eHandler.secrets.found();
        if (!monster.isBlank()) release();
        if (monster.isBlank() || !afterFight) gp.eHandler.secrets.send(signal);
    }

    /** Stones in the colours of this wall. */
    private void crumble(int many, boolean all) {
        look();
        int ts = gp.tileSize;
        Sprite s = stone != null ? stone : SecretArt.frame(gp, style, "rock", 1, 0);
        if (s == null || s.isHeadless()) return;
        String key = "wall:" + stoneKey;
        int px = Math.max(1, ts / s.nativeWidth());
        if (!all) {
            Bits.breakUp(gp, key, s, PieceArt.Kind.CLAY, worldX + w / 2, foot(), ts / 2, ts / 2, px, many);
            return;
        }
        for (int y = 0; y < h; y += ts) for (int x = 0; x < w; x += ts) Bits.breakUp(gp, key, s, PieceArt.Kind.CLAY, worldX + x + ts / 2, Math.min(foot(), worldY + y + ts), ts, ts, px, w * h > 4 * ts * ts ? 4 : many);
    }

    // ── Looking like the wall ────────────────────────────────────────────────

    private int[][][] like;                 // for each of its tiles the cell of the wall it looks like, or null: a rock
    private boolean own;                    // it looks like the tiles that are there anyway
    private int[][] looks;                  // the colours of the wall, in art pixels; 0 = nothing may be painted there
    private int end;                        // the last row of them with rock in it
    private boolean stands;                 // on the ground, not in the middle of a wall
    private String key = "", stoneKey = "";
    private int known = -1;
    private Sprite stone;

    private boolean isWall(int col, int row) {
        int ts = gp.tileSize;
        return col >= 0 && row >= 0 && col < gp.tileM.currentMapCols && row < gp.tileM.currentMapRows
            && gp.cChecker.wallHits(new Rect(col * ts + ts / 4, row * ts + ts / 4, ts / 2, ts / 2));
    }

    /** Behind a hole the wall goes on, so what is there is the wall. Otherwise the floor is painted there, and it looks like the wall beside it. */
    private void findLook() {
        int ts = gp.tileSize, c0 = worldX / ts, r0 = worldY / ts, cols = Math.max(1, w / ts), rows = Math.max(1, h / ts);
        like = new int[cols][rows][];
        own = !rock && behind != Behind.FLOOR;
        if (rock) return;
        for (int c = 0; c < cols; c++) {
            for (int r = 0; r < rows; r++) {
                int near = c * 2 < cols ? c0 - 1 : c0 + cols, other = c * 2 < cols ? c0 + cols : c0 - 1;
                int[][] beside = { { near, r0 + r }, { other, r0 + r }, { c0 + c, r0 - 1 }, { c0 + c, r0 + rows } };
                if (own) like[c][r] = new int[] { c0 + c, r0 + r };
                for (int[] b : beside) if (like[c][r] == null && isWall(b[0], b[1])) like[c][r] = b;
            }
        }
    }

    /** What it is painted into, worked out again when the walls change. */
    private void look() {
        boolean plan = gp.mapEditor.isActive();
        if (looks != null && !plan && known == gp.cChecker.wallsVersion()) return;
        known = gp.cChecker.wallsVersion();
        findLook();
        int ts = gp.tileSize;
        StringBuilder k = new StringBuilder(gp.mapManager.currentMapId).append(worldX / ts).append(',').append(worldY / ts).append(' ').append(w / ts).append('x').append(h / ts).append(rock).append(own).append(known);
        if (rock) k.append(SecretArt.folder(gp, style));
        else for (int[][] c : like) for (int[] cell : c) for (int l = 0; cell != null && l < gp.tileM.mapLayers.size(); l++) k.append(' ').append(gp.tileM.getRawGid(l, cell[0], cell[1]));
        if (k.toString().equals(key) && looks != null) return;
        key = k.toString();
        stands = rock || !gp.cChecker.wallHits(new Rect(worldX + w / 2 - 8, worldY + h + 2, 16, ts / 4));
        stone = null;
        Sprite.beginPixelBatch();
        try {
            readWall();
        } finally {
            Sprite.endPixelBatch();
        }
    }

    private void readWall() {
        int art = CrackArt.ART, ts = gp.tileSize;
        looks = new int[h / ts * art][w / ts * art];
        Sprite block = SecretArt.frame(gp, style, "rock", 1, 0);
        for (int c = 0; c < like.length; c++) for (int r = 0; r < like[c].length; r++) {
            int[] cell = like[c][r];
            if (cell != null) readTile(cell[0], cell[1], c * art, r * art);
            else if (block != null && !block.isHeadless()) for (int y = 0; y < art; y++) for (int x = 0; x < art; x++) {
                int p = block.getRGB(x * block.nativeWidth() / art, y * block.nativeHeight() / art);
                looks[r * art + y][c * art + x] = isGrass(p) ? GRASS : p | 255 << 24;
            }
        }
        sortGrass();
        end = looks.length - 1;
        for (int y = 0; y < looks.length; y++) {
            int rocks = 0;
            for (int p : looks[y]) if (p != 0) rocks++;
            if (rocks * 5 >= looks[y].length * 2) end = y;
        }
    }

    private static boolean isGrass(int p) {
        int g = p >> 8 & 255;
        return g > (p >> 16 & 255) + 4 && g > (p & 255) + 4;
    }

    /** The colours of the wall in this cell: of the uppermost layer that fills most of it, and what grows over it is left out. */
    private void readTile(int col, int row, int toX, int toY) {
        int art = CrackArt.ART, ts = gp.tileSize, px = px(), most = -1;
        int[][] seen = new int[art][art];
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            Tile t = gp.tileM.getTileByGID(gp.tileM.mapLayers.get(l)[col][row]);
            if (t == null || t.image == null || t.image.isHeadless() || t.image.nativeWidth() != t.image.nativeHeight()) continue;
            long raw = gp.tileM.getRawGid(l, col, row);
            int size = t.image.nativeWidth(), full = 0;
            int[][] here = new int[art][art];
            for (int y = 0; y < art; y++) for (int x = 0; x < art; x++) {
                int sx = (raw & TileManager.GID_FLIP_H) != 0 ? art - 1 - x : x, sy = (raw & TileManager.GID_FLIP_V) != 0 ? art - 1 - y : y;
                if ((raw & TileManager.GID_FLIP_D) != 0) {
                    int was = sx;
                    sx = sy;
                    sy = was;
                }
                int p = t.image.getRGB(sx * size / art, sy * size / art);
                if ((p >>> 24) < 200) continue;
                here[y][x] = p | 255 << 24;
                full++;
            }
            boolean wall = full * 5 >= art * art * 2;
            for (int y = 0; y < art; y++) for (int x = 0; x < art; x++) {
                if (wall) seen[y][x] = here[y][x];
                else if (here[y][x] != 0) seen[y][x] = isGrass(here[y][x]) ? 0 : here[y][x]; // a plant before it stays
            }
            if (!wall) continue;
            most = l;
            stone = t.image;
            stoneKey = gp.mapManager.currentMapId + gp.tileM.mapLayers.get(l)[col][row];
        }
        if (most < 0) return;
        int low = art;                                             // no rock far below what blocks: there it is the ground
        for (int y = 0; y < art; y++) if (gp.cChecker.wallHits(new Rect(col * ts + ts / 2 - 4, row * ts + y * px, 8, px))) low = y + 5;
        for (int y = 0; y < art; y++) for (int x = 0; x < art; x++) if (y < low && seen[y][x] != 0) looks[toY + y][toX + x] = isGrass(seen[y][x]) ? GRASS : seen[y][x];
    }

    private static final int GRASS = 1;

    /** Moss on a stone breaks out with it. Grass that hangs down from the top or grows up from the ground stays before it. */
    private void sortGrass() {
        int rows = looks.length, cols = looks[0].length;
        boolean[][] known = new boolean[rows][cols];
        for (int y = 0; y < rows; y++) for (int x = 0; x < cols; x++) {
            if (looks[y][x] != GRASS || known[y][x]) continue;
            java.util.List<int[]> patch = new java.util.ArrayList<>(java.util.List.of(new int[] { x, y }));
            known[y][x] = true;
            boolean moss = true;
            int red = 0, green = 0, blue = 0, stones = 0;
            for (int i = 0; i < patch.size(); i++) for (int d = 0; d < 4; d++) {
                int nx = patch.get(i)[0] + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = patch.get(i)[1] + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (!rock && (ny < 0 || ny >= rows)) moss = false;
                if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) continue;
                int p = looks[ny][nx];
                if (p == 0) moss = false;
                else if (p != GRASS) {
                    red += p >> 16 & 255;
                    green += p >> 8 & 255;
                    blue += p & 255;
                    stones++;
                } else if (!known[ny][nx]) {
                    known[ny][nx] = true;
                    patch.add(new int[] { nx, ny });
                }
            }
            int like = !moss || !rock && patch.size() > 70 || stones == 0 ? 0 : 255 << 24 | red / stones << 16 | green / stones << 8 | blue / stones;
            for (int[] at : patch) looks[at[1]][at[0]] = like;
        }
    }

    private Sprite art(int stage) { return CrackArt.of(key + stands, worldX / gp.tileSize * 31 + worldY / gp.tileSize * 17 + w + h, stands, () -> looks)[stage]; }

    @Override
    public void draw(GdxRenderer g2) {
        boolean plan = gp.mapEditor.isActive();
        if (isBroken() && !plan) {
            if (behind != Behind.FLOOR) drawHole(g2);
            return;
        }
        if (!gp.isEntityInViewport(this, Math.max(w, h) + gp.tileSize)) return;
        look();
        int ts = gp.tileSize, x0 = worldX - gp.viewLeft() + (shakes > 0 ? shakes / 2 % 2 * 4 - 2 : 0), y0 = worldY - gp.viewTop();
        Sprite block = SecretArt.frame(gp, style, "rock", 1, 0);
        for (int c = 0; c < like.length; c++) {
            for (int r = 0; r < like[c].length; r++) {
                int x = x0 + c * ts, y = y0 + r * ts;
                if (like[c][r] == null) {
                    if (block != null) g2.drawImage(block, x, y, ts, ts);
                } else if (!own) drawTiles(g2, like[c][r][0], like[c][r][1], x, y);
            }
        }
        g2.drawImage(art(plan ? 1 : hits), x0, y0, w, h);
    }

    /** Who walks in is drawn before it, see Player.inHole. */
    private void drawHole(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, Math.max(w, h) + gp.tileSize)) return;
        look();
        int ts = gp.tileSize, x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        if (rock) {
            Sprite block = SecretArt.frame(gp, style, "rock", 1, 0);
            for (int c = 0; c < w; c += ts) for (int r = 0; r < h && block != null; r += ts) g2.drawImage(block, x + c, y + r, ts, ts);
        }
        g2.drawImage(art(CrackArt.STAGES), x, y, w, h);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        if (!rock || isBroken() && behind == Behind.FLOOR) return;
        entity.GroundShadow.box(g2, worldX - gp.viewLeft(), worldY - gp.viewTop() + h, w, 4);
    }

    /** Light from the other side. */
    public void addLight(environment.Lightning l) {
        if (behind != Behind.AWAY || !gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        boolean open = isBroken();
        l.addLight(worldX + w / 2, worldY + h - gp.tileSize / 2 - (open ? 0 : h / 4), gp.tileSize * (open ? 2 : 5) / (open ? 1 : 4), GLOW, open ? 0.3f : 0.4f + 0.06f * hits + 0.05f * (float) Math.sin(gp.ticks() / 23.0));
    }

    private void drawTiles(GdxRenderer g2, int col, int row, int x, int y) {
        for (int l = 0; l < gp.tileM.mapLayers.size(); l++) {
            Tile t = gp.tileM.getTileByGID(gp.tileM.mapLayers.get(l)[col][row]);
            if (t == null || t.image == null) continue;
            long raw = gp.tileM.getRawGid(l, col, row);
            if ((raw & TileManager.GID_FLIP_ALL) == 0) g2.drawImage(t.image, x, y - t.drawOffsetY);
            else g2.drawTileFlipped(t.image, x, y - t.drawOffsetY, t.image.getWidth(), t.image.getHeight(),
                (raw & TileManager.GID_FLIP_H) != 0, (raw & TileManager.GID_FLIP_V) != 0, (raw & TileManager.GID_FLIP_D) != 0);
        }
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, w, h); }

    /** For the menu of the editor: cracks in a stone of this place. */
    @Override
    public Sprite portraitSprite() {
        Sprite s = SecretArt.frame(gp, style, "rock", 1, 0);
        if (s == null || s.isHeadless()) return s;
        return CrackArt.icon(SecretArt.folder(gp, style), s);
    }
}
