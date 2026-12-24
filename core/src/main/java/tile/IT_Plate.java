package tile;

import audio.SFX;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;

/**
 * A stone plate in the floor. It goes down under the player, a crate, a barrel or a vase, some also under a monster; a heavy
 * one only under a big crate. The sign in it glows while it counts. When all plates with the same signal are down at once, the signal is sent and they stay down.
 */
public class IT_Plate extends interactiveTile implements Presses {

    public final String signal;
    private final boolean heavy;
    /** 0: once pressed it stays so for good; -1: its signal counts only while it is pressed; else so many seconds longer. */
    public int stays;
    /** Monsters on it count as well, but not what flies. */
    public boolean monstersToo;
    private static final int UP = 9, DEEP = 6;                    // ticks for a step up; how deep it can go, in ticks down
    private int deep, rises;
    private float glow;
    private boolean down;
    private int ticks;

    public IT_Plate(GamePanel gp, int col, int row, String signal, boolean heavy) {
        super(gp, col, row);
        this.signal = signal;
        this.heavy = heavy;
    }

    public boolean isDown() { return down; }
    @Override public int stays() { return stays; }
    @Override public String signal() { return signal; }

    /** Looks what stands on it. Not only near the player: a plate that is down stays so when one walks away. */
    public void sense() {
        boolean solved = stays == 0 && !signal.isEmpty() && gp.eHandler.isMarked(signal), now = solved || isPressed();
        if (now != down && ticks > 2 && !solved) gp.playSE(now ? SFX.THUD : SFX.STEP_STONE, now ? 0.55f : 0.8f, now ? 1.5f : 1.2f);
        if (ticks < 3) {                                            // it is found like this
            ticks++;
            deep = now ? DEEP : 0;
        } else if (now && deep < DEEP) {
            if (++deep == DEEP) reachesGround();
        } else if (!now && deep > 0 && ++rises >= UP / 3) {
            rises = 0;
            deep--;
        }
        down = now;
        float want = lit(solved);
        glow += Math.max(-0.12f, Math.min(0.2f, want - glow));
    }

    private void reachesGround() {
        int ts = gp.tileSize;
        entity.Bits.dust(gp, worldX + ts / 4.0, worldY + ts - 8, heavy ? 5 : 2);
        entity.Bits.dust(gp, worldX + ts * 3 / 4.0, worldY + ts - 8, heavy ? 5 : 2);
        if (!heavy) return;
        gp.playSE(SFX.THUD, 0.9f, 0.7f);
        gp.screenShake.shakeLight();
    }

    /** How bright its sign is: 0..1. */
    private float lit(boolean solved) {
        if (solved) return 0.6f;
        int left = stays > 0 && !signal.isEmpty() ? gp.eHandler.secrets.left(signal) : 0;
        if (left > 0 && !down) return left > 180 || left / (left > 60 ? 15 : 8) % 2 == 0 ? 0.85f : 0f; // soon it is over
        return down ? 1f : 0f;
    }

    /** 0: up, 1: half, 2: down. */
    private int step() { return deep >= DEEP ? 2 : deep >= DEEP / 2 ? 1 : 0; }

    /** Somebody it takes down with it. */
    public boolean carries(entity.Entity e) {
        if (deep < DEEP / 2 || !(e instanceof entity.Player || e.type == entity.Entity.TYPE_MONSTER && e.alive || e instanceof Breakable b && b.stands())) return false;
        return e.type == entity.Entity.TYPE_MONSTER ? stands(e) : isOn(e);
    }
    /** ... by so many pixels. */
    public int sinks() { return gp.tileSize / 16; }

    public void addLight(environment.Lightning l) {
        if (glow > 0.05f && gp.isEntityInViewport(this, gp.tileSize)) l.addLight(worldX + gp.tileSize / 2, worldY + gp.tileSize / 2, gp.tileSize, LIGHT[place()], 0.35f * glow);
    }

    private static final gfx.Color[] LIGHT = { new gfx.Color(130, 190, 255), new gfx.Color(120, 235, 210), new gfx.Color(255, 180, 90), new gfx.Color(190, 160, 255), new gfx.Color(255, 225, 130) };
    private int place() {
        String f = SecretArt.folder(gp, style);
        for (int i = 0; i < LIGHT.length; i++) if (f.endsWith("/" + SecretArt.PLACES.get(i) + "/")) return i;
        return 0;
    }

    private boolean stands(entity.Entity m) {
        Rect f = m.ground();
        return new Rect(worldX + 4, worldY + 4, gp.tileSize - 8, gp.tileSize - 8).contains(f.x + f.width / 2, f.y + f.height / 2) && !gp.eHandler.secrets.decks.apart(this, m);
    }

    private boolean isPressed() {
        if (monstersToo && !heavy) for (entity.Entity m : gp.monster) if (m != null && m.alive && !m.dying && (m.monsterId == null || !data.MonsterFactory.flies(m.monsterId)) && stands(m)) return true;
        if (!heavy && isOn(gp.player)) return true;
        for (interactiveTile t : gp.iTile) if (t instanceof Breakable b && b.stands() && (!heavy || b.isHeavy()) && isOn(b)) return true;
        return false;
    }

    /** The middle of where it stands counts. */
    private boolean isOn(entity.Entity e) {
        Rect a = e instanceof entity.Player p ? p.feetArea : e.solidArea;
        int x = e.worldX + a.x + a.width / 2 - worldX, y = e.worldY + a.y + a.height / 2 - worldY, rim = gp.tileSize / 16;
        return x >= rim && y >= rim && x < gp.tileSize - rim && y < gp.tileSize - rim && !gp.eHandler.secrets.decks.apart(this, e);
    }

    @Override
    public void drawFlat(GdxRenderer g2) {
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop();
        Sprite s = SecretArt.frame(gp, style, "plate", 8, (heavy ? 4 : 0) + step());
        if (s != null) g2.drawImage(s, x, y, gp.tileSize, gp.tileSize);
        Sprite sign = glow <= 0.02f ? null : SecretArt.frame(gp, style, "plate", 8, heavy ? 7 : 3);
        if (sign == null) return;
        g2.setAlpha(glow);
        g2.drawImage(sign, x, y - (step() == 2 ? 0 : step() == 1 && heavy ? 1 : step() == 1 ? 0 : heavy ? 2 : 1) * gp.tileSize / 16, gp.tileSize, gp.tileSize);
        g2.setAlpha(1f);
    }

    @Override public void draw(GdxRenderer g2) { if (gp.mapEditor.isActive()) drawFlat(g2); } // what the mouse is about to place
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "plate", 8, heavy ? 4 : 0); }
}
