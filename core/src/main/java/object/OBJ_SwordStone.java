package object;

import audio.SFX;
import entity.Bits;
import entity.Entity;
import entity.GroundItem;
import entity.PieceArt;
import gfx.Color;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import tile.SecretArt;

/** An old stone with a sword in it. It lets go only of somebody who is strong enough; each try before that says how near they are. */
public class OBJ_SwordStone extends Entity {

    /** The rocks of the maps have pixels twice as big as people and things to carry; so has this one. */
    private static final int ART_W = 48, ART_H = 48, PX = 4, SMALL = 2, SLIT_X = 23, SLIT_Y = 22, FOOT = 43;
    private static final int WHOLE = 0, BROKEN = 1, CRACK = 2, WITH_SWORD = 3, FRAMES = 4;
    private static final int TRIES = 78, BREAKS = 96, TAKES = 196;       // ticks: a try in vain; the stone gives way; the sword is theirs
    private static final Color GOLD = new Color(255, 230, 120), WHITE = new Color(255, 252, 236);
    /** For GamePanel.shopStock: kept with the save on whatever map one is. */
    public static final String TRIED = "oath:tried", TAKEN = "oath:taken";

    private static volatile java.util.Set<String> placed;                // the maps that have such a stone
    private static boolean looking;

    private final int needs;
    private final Entity sword;
    /** One of SecretArt.PLACES; empty: as the map. */
    public String style = "";
    private int step;                                                     // of the pull that goes on, 0 = nobody pulls

    public OBJ_SwordStone(GamePanel gp, String swordId, int needs) {
        super(gp);
        this.needs = Math.max(1, needs);
        Entity made = data.ItemFactory.create(gp, swordId);
        sword = made != null && made.type == TYPE_SWORD ? made : data.ItemFactory.create(gp, "heirs_oath");
        type = TYPE_OBSTACLE;
        name = "Sword in a stone";
        verb = "Pull";
        collision = true;
        interactRange = gp.tileSize * 3 / 4;
        int ts = gp.tileSize;
        solidArea.setBounds(-ts * 3 / 8, ts / 16, ts * 7 / 4, ts * 7 / 8);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
    }

    private String mark() { return "swordstone" + worldX / gp.tileSize + "_" + worldY / gp.tileSize; }
    public boolean isEmpty() { return gp.eHandler.isMarked(mark()); }
    private boolean gives() { return gp.player.level >= needs; }

    /** How loose it sits, 0 to 1. It changes with every third level. */
    private double loose() { return gives() ? 1 : Math.min(0.9, gp.player.level / 3 * 3 / (double) needs); }

    @Override
    public void interact() {
        if (isEmpty()) {
            gp.playSE(SFX.STEP_STONE, 0.5f, 0.8f);
            gp.thoughts.show("Only the stone is left. It looks relieved.");
            return;
        }
        if (gives() && gp.player.freeSlots() < 1) {
            gp.ui.addMessage("Your bag is full.", new Color(255, 170, 120));
            return;
        }
        if (gp.player.pullAt(this)) step = 0;
    }

    /** Whoever pulled was hit, or went away. */
    public void letGo() { if (step < BREAKS) step = 0; }

    /** One tick of pulling. True when it is over. */
    public boolean pull() {
        step++;
        int x = worldX + gp.tileSize / 2, y = top() + SLIT_Y * PX;
        return gives() ? comesOut(x, y) : staysIn(x, y);
    }

    private boolean staysIn(int x, int y) {
        if (step == 10 || step == 30 || step == 50) {
            gp.playSE(SFX.SCRAPE, 0.4f, 0.8f + step / 100f);
            Bits.dust(gp, x, y, 2);
            if (loose() >= 0.5) gp.screenShake.shake(2f, 6);
        }
        if (step == 64) {
            gp.playSE(SFX.THUD, 0.5f, 1.2f);
            Bits.dust(gp, x, y, 3);
        }
        if (step < TRIES) return false;
        step = 0;
        double near = loose();
        gp.thoughts.show(near < 0.35 ? "It does not move at all." : near < 0.7 ? "It moved a little! I am not strong enough yet." : "Almost... I felt it let go for a moment.");
        gp.ui.addMessage("The stone waits for level " + needs + ".", GOLD, 200);
        gp.shopStock.put(TRIED, 1);
        return true;
    }

    private boolean comesOut(int x, int y) {
        if (step < BREAKS) {
            gp.player.invincible = true;                                  // nobody spoils this
            gp.player.invincibleCounter = 0;
            if (step % 14 == 8) {
                gp.playSE(SFX.SCRAPE, 0.45f, 0.8f + step / 120f);
                gp.screenShake.shake(1f + step / 24f, 9);
                Bits.dust(gp, x, y, 3);
            }
            if (step == 40) gp.playSE(SFX.CRACK, 0.9f, 1f);
            if (step == 70) gp.playSE(SFX.CRACK + 1, 1f, 0.9f);
            return false;
        }
        if (step == BREAKS) {
            gp.eHandler.mark(mark());
            gp.shopStock.put(TAKEN, 1);
            gp.player.canObtainItem(sword);                               // at once, so that no save falls between
            Sprite s = art(BROKEN);
            if (s != null) Bits.breakUp(gp, SecretArt.folder(gp, style) + "sword_stone", s, PieceArt.Kind.CLAY, x, worldY + gp.tileSize, 100, 90, PX);
            gp.playSE(SFX.BREAK_CLAY, 1f, 0.6f);
            gp.playSE(SFX.METAL, 1f, 1.3f);
            gp.playSE(SFX.LEVEL_UP, 0.8f, 0.9f);
            gp.screenShake.shakeMedium();
        }
        gp.player.invincible = true;
        gp.player.invincibleCounter = 30;
        gp.player.direction = DIR_DOWN;
        if (step == BREAKS + 34) {
            gp.playSE(SFX.MEMORY, 0.7f, 1f);
            gp.ui.addMessage(sword.name, GOLD, 260);
        }
        if (step < TAKES) return false;
        step = 0;
        gp.player.invincibleCounter = 61;                                 // no blinking afterwards
        gp.player.hold(sword);
        gp.thoughts.show("It is warm. As if somebody had only just put it down.");
        return true;
    }

    // ── How it looks ─────────────────────────────────────────────────────────

    private int left() { return worldX + gp.tileSize / 2 - SLIT_X * PX - PX / 2; }
    private int top() { return worldY + gp.tileSize - FOOT * PX; }
    private Sprite art(int frame) { return SecretArt.frame(gp, style, "sword_stone", FRAMES, frame); }
    private Color glow() { return sword.glow == null ? GOLD : sword.glow; }

    @Override
    public void draw(GdxRenderer g2) {
        if (!gp.isEntityInViewport(this, gp.tileSize * 2)) return;
        boolean empty = isEmpty();
        int x = left() - gp.viewLeft(), y = top() - gp.viewTop();
        Sprite s = art(empty ? BROKEN : WHOLE);
        if (s != null) g2.drawImage(s, x, y, ART_W * PX, ART_H * PX);
        if (empty) {
            if (step >= BREAKS) raised(g2);
            return;
        }
        boolean gives = gives();
        light(g2, x, y, gives);
        int up = 0, aside = 0;
        if (step > 0) {
            int t = step % 20;
            if ((step < 60 || gives) && t >= 10 && t < 18) aside = t / 2 % 2 == 0 ? SMALL : -SMALL;
            if (gives) up = step / 30;
            else if (step < 64) up = (int) Math.round(Math.min(1, step / 50.0) * loose() * 2);
        }
        drawIn(g2, sword, x + SLIT_X * PX + aside, y + SLIT_Y * PX, up, PX);
        twinkles(g2, x + SLIT_X * PX, y + SLIT_Y * PX, 4);
    }

    /** What shines out of the crack, from the slit down. */
    private void light(GdxRenderer g2, int x, int y, boolean gives) {
        Sprite crack = art(CRACK);
        if (crack == null) return;
        int all = FOOT - SLIT_Y, beat = (int) (gp.ticks() / 9 % 8);
        int shines = (int) Math.round(all * loose() * (gives ? 1 : 0.8));
        for (int i = 1; i <= shines; i++) {
            boolean bright = i % 8 == beat || step > 60 && gives;
            Sprite row = crack.getSubimage(0, SLIT_Y + i, ART_W, 1);
            int ry = y + (SLIT_Y + i) * PX;
            if (step > 40 && gives && i < step / 4) g2.drawImageTinted(row, x + PX, ry, ART_W * PX, PX, glow(), 1f);
            g2.drawImageTinted(row, x, ry, ART_W * PX, PX, bright ? WHITE : glow(), bright ? 1f : 0.75f);
        }
    }

    /** A sword that is in the stone as far as it goes, or pulled out by some pixels. x, y: the slit. */
    public static void drawIn(GdxRenderer g2, Entity sword, int x, int y, int up, int px) {
        Sprite s = util.ResourceCache.loadImageIfPresent("/res/materials/" + sword.itemId + "_stuck.png");
        if (s == null || s.isHeadless()) {
            GroundItem.drawStuck(g2, sword, x, y - up * px, 0, Math.max(1, px / 2)); // one that a mod brought along
            return;
        }
        int w = s.nativeWidth(), h = Math.min(s.nativeHeight(), s.nativeHeight() - 3 + up);
        g2.drawImage(s.getSubimage(0, 0, w, h), x - w / 2 * px, y - (h - 1) * px, w * px, h * px);
    }

    /** Specks of light that rise slowly. */
    private void twinkles(GdxRenderer g2, int x, int y, int count) {
        for (int i = 0; i < count; i++) {
            long t = gp.ticks() + i * 41L + worldX;
            int age = (int) (t % 160), turn = (int) (t / 160 % 997);
            if (age > 120 || age > 90 && age / 4 % 2 == 0) continue;
            int sx = Math.floorMod(turn * 37 + i * 53, 45) - 22 + (int) Math.round(Math.sin(age / 15.0 + i));
            g2.setColor(age < 14 || age > 70 ? glow() : WHITE);
            g2.fillRect(x + sx * SMALL, y - (age / 4 - 6) * SMALL, SMALL, age < 70 ? 2 * SMALL : SMALL);
        }
    }

    /** Held up high by the player, in front of long rays of light. */
    private void raised(GdxRenderer g2) {
        int t = step - BREAKS, hx = gp.player.getCenterX() / SMALL * SMALL - gp.viewLeft(), hy = gp.player.worldY / SMALL * SMALL - gp.viewTop();
        double way = Math.min(1, t / 26.0), ease = 1 - (1 - way) * (1 - way);
        int fromX = left() + SLIT_X * PX - gp.viewLeft(), fromY = top() + 14 * PX - gp.viewTop();
        int x = (int) (fromX + (hx - fromX) * ease) / SMALL * SMALL, y = (int) (fromY + (hy - 13 * SMALL - fromY) * ease - Math.sin(way * Math.PI) * 24) / SMALL * SMALL;
        double strong = Math.min(1, t / 20.0) * Math.min(1, (TAKES - step) / 22.0);
        for (int r = 0; r < 12; r++) {
            double a = r * Math.PI / 6 + t * 0.006;
            int len = (int) ((r % 2 == 0 ? 46 : 30) * strong);
            for (int d = 12; d < len; d++) {
                if (d > len * 0.6 && (d + r) % 2 == 0) continue;
                g2.setAlpha((float) (0.75 * strong * (1 - d / (double) len) + 0.15));
                g2.setColor(d < 20 ? WHITE : glow());
                g2.fillRect(x + (int) Math.round(Math.cos(a) * d) * SMALL, y + (int) Math.round(Math.sin(a) * d) * SMALL, d < len / 2 ? 2 * SMALL : SMALL, SMALL);
            }
        }
        g2.setAlpha(1f);
        GroundItem.drawHeld(g2, sword, x, y, -90, SMALL, t < 10 ? 0.8f : t / 8 % 6 == 0 ? 0.35f : 0f);
        twinkles(g2, x, y + 14 * SMALL, 6);
    }

    /** For GamePanel.collectLights. */
    public void addLight(environment.Lightning light) {
        if (!gp.isEntityInViewport(this, gp.tileSize * 4)) return;
        int ts = gp.tileSize, x = worldX + ts / 2, y = worldY - ts / 4;
        float beat = 0.05f * (float) Math.sin(gp.ticks() / 40.0);
        if (step >= BREAKS) light.addLight(gp.player.getCenterX(), gp.player.worldY - ts / 2, ts * 5, glow(), 0.9f);
        else if (!isEmpty()) light.addLight(x, y, ts * 5 / 2 + step, glow(), 0.6f + 0.25f * (float) loose() + beat);
    }

    /** Like the rocks of the maps it stands in its own grass or shade, which is in the picture. */
    @Override public void drawGroundShadowPass(GdxRenderer g2) { }

    @Override public Rect artBounds() { return new Rect(left(), top() - 4 * PX, ART_W * PX, (ART_H + 4) * PX); }
    @Override public Sprite portraitSprite() { return art(WITH_SWORD); }

    // ── What people know of it ───────────────────────────────────────────────

    public static boolean wasTaken(GamePanel gp) { return gp.shopStock.containsKey(TAKEN); }
    public static boolean wasTried(GamePanel gp) { return gp.shopStock.containsKey(TRIED) || wasTaken(gp); }

    /** Whether there is one somewhere: nobody talks of a stone that is on no map. The maps are looked through once, on the side. */
    public static boolean isSomewhere(GamePanel gp) {
        if (wasTried(gp)) return true;
        for (Entity e : gp.obj) if (e instanceof OBJ_SwordStone) return true;
        if (placed != null) return !placed.isEmpty();
        if (looking) return false;
        looking = true;
        java.util.Map<String, String> maps = new java.util.HashMap<>(gp.mapManager.mapRegistry);
        Thread t = new Thread(() -> {
            java.util.Set<String> found = new java.util.HashSet<>();
            maps.forEach((id, path) -> {
                try (java.io.InputStream in = util.ResourceCache.openClasspathStream(path)) {
                    if (in != null && new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).contains("type=\"SwordStone\"")) found.add(id);
                } catch (java.io.IOException e) {
                    System.out.println("[SwordStone] " + id + ": " + e.getMessage());
                }
            });
            placed = found;
        }, "SwordStone-Maps");
        t.setDaemon(true);
        t.start();
        return false;
    }
}
