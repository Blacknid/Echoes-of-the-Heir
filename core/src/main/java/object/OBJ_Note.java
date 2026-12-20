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

    private final int look;
    /** One of SecretArt.PLACES; empty: as the map. */
    public String style = "";

    public OBJ_Note(GamePanel gp, String look, String text) {
        super(gp);
        this.look = Math.max(0, LOOKS.indexOf(look));
        type = TYPE_OBSTACLE;
        name = new String[] { "Note", "Sign", "Stone" }[this.look];
        collision = this.look > 0;
        int ts = gp.tileSize;
        if (this.look == 0) solidArea.setBounds(ts / 8, ts / 4, ts * 3 / 4, ts * 3 / 4);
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
        else if (look == 2) entity.GroundShadow.box(g2, x + 12, y - 2, 20, 2);
    }

    private void paint(GdxRenderer g2) {
        Sprite s = SecretArt.frame(gp, style, "notes", 3, look);
        if (s != null && gp.isEntityInViewport(this, 0)) g2.drawImage(s, worldX - gp.viewLeft(), worldY - gp.viewTop(), gp.tileSize, gp.tileSize);
    }

    @Override public Rect artBounds() { return new Rect(worldX, worldY, gp.tileSize, gp.tileSize); }
    @Override public Sprite portraitSprite() { return SecretArt.frame(gp, style, "notes", 3, look); }
}
