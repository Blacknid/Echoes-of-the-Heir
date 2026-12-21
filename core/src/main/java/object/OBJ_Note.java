package object;

import java.util.List;

import audio.SFX;
import entity.Entity;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.geom.Rect;
import main.GamePanel;
import tile.SecretArt;

/** A note, a sign or a stone with a few words on it. A "|" in the text begins a new page. */
public class OBJ_Note extends Entity {

    public static final List<String> LOOKS = List.of("paper", "sign", "stone");
    private static final int PAGE = 170; // letters that surely fit

    /** The stone is as rough as the rocks of the maps: {@code gravestone.png}, its foot in this row. */
    private static final int ART = 20, ART_FOOT = 18, PX = 4;

    private final int look;
    private float solid = 1f;          // less while the player is behind the stone
    /** One of SecretArt.PLACES; empty: as the map. */
    public String style = "";

    public OBJ_Note(GamePanel gp, String look, String text) {
        super(gp);
        this.look = Math.max(0, LOOKS.indexOf(look));
        type = TYPE_OBSTACLE;
        name = new String[] { "Note", "Sign", "Stone" }[this.look];
        verb = "Read";
        collision = this.look > 0;
        int ts = gp.tileSize;
        if (this.look == 0) solidArea.setBounds(ts / 8, ts / 4, ts * 3 / 4, ts * 3 / 4);
        else if (this.look == 2) solidArea.setBounds(0, ts / 2, ts, ts * 7 / 16);
        else solidArea.setBounds(ts / 5, ts * 5 / 8, ts * 3 / 5, ts * 5 / 16);
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;
        write(text);
    }

    private void write(String text) {
        String[] pages = ensureDialogues()[0];
        int n = 0;
        for (String page : (text.isBlank() ? "..." : text).split("\\|")) {
            StringBuilder line = new StringBuilder();
            for (String word : page.trim().split("(?<=\\s)")) {
                if (line.length() + word.length() > PAGE && n < pages.length - 1) {
                    pages[n++] = line.toString().trim();
                    line.setLength(0);
                }
                line.append(word);
            }
            if (n < pages.length && !line.toString().isBlank()) pages[n++] = line.toString().trim();
        }
    }

    /** Raised once this was read, see {@link map.EventHandler#mark}. */
    public String signal = "";

    @Override
    public void interact() {
        gp.eHandler.mark(signal);
        gp.playSE(SFX.MENU_SELECT, 0.6f, 0.8f);
        dialogueIndex = 0;
        startDialogue(this, 0);
    }

    @Override
    public void draw(GdxRenderer g2) {
        if (look > 0) paint(g2);
    }

    /** Paper lies on the floor, under everybody who steps on it. */
    public void drawFlat(GdxRenderer g2) {
        if (look == 0) paint(g2);
    }

    @Override
    public void drawGroundShadowPass(GdxRenderer g2) {
        int x = worldX - gp.viewLeft(), y = worldY - gp.viewTop() + gp.tileSize;
        if (look == 1) entity.GroundShadow.oval(g2, x + gp.tileSize / 2, y - 6, 14, 0, 2, 1f);
        else if (look == 2) entity.GroundShadow.oval(g2, x + gp.tileSize / 2, y - PX, 18, 0, PX, 1f);
    }

    private void paint(GdxRenderer g2) {
        Sprite stone = stone();
        if (stone != null) {
            if (!gp.isEntityInViewport(this, gp.tileSize)) return;
            int feet = gp.player.worldY + gp.tileSize;
            boolean behind = Math.abs(gp.player.getCenterX() - getCenterX()) < gp.tileSize / 2 && feet < worldY + gp.tileSize && feet > artY();
            solid += ((behind ? 0.45f : 1f) - solid) * 0.12f;
            if (solid < 0.98f) g2.setAlpha(solid);
            g2.drawImage(stone, artX() - gp.viewLeft(), artY() - gp.viewTop(), ART * PX, ART * PX);
            if (solid < 0.98f) g2.setAlpha(1f);
            return;
        }
        Sprite s = SecretArt.frame(gp, style, "notes", 3, look);
        if (s != null && gp.isEntityInViewport(this, 0)) g2.drawImage(s, worldX - gp.viewLeft(), worldY - gp.viewTop(), gp.tileSize, gp.tileSize);
    }

    private Sprite stone() { return look == 2 ? SecretArt.frame(gp, style, "gravestone", 1, 0) : null; }
    private int artX() { return worldX + (gp.tileSize - ART * PX) / 2; }
    private int artY() { return worldY + gp.tileSize - ART_FOOT * PX; }

    @Override
    public Rect artBounds() {
        return stone() == null ? new Rect(worldX, worldY, gp.tileSize, gp.tileSize) : new Rect(artX(), artY(), ART * PX, ART_FOOT * PX);
    }

    @Override
    public Sprite portraitSprite() {
        Sprite stone = stone();
        return stone != null ? stone : SecretArt.frame(gp, style, "notes", 3, look);
    }
}
