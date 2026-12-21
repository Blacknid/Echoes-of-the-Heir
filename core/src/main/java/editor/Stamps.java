package editor;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import gfx.GdxRenderer;
import gfx.Sprite;
import main.GamePanel;
import util.ResourceCache;

/** Pieces of a map that were given a name, for all maps: {@code tools/stamps/<name>.json} and a picture. Players do not get them. */
final class Stamps {

    static final class Stamp {
        final String name;
        private Clip clip;
        private Sprite picture;

        Stamp(String name) { this.name = name; }
    }

    private static final int PICTURE = 128; // pixels at most

    private final GamePanel gp;
    private final MapEditor editor;
    private List<Stamp> all;
    private final List<Stamp> unpainted = new ArrayList<>(); // their pictures are made when there is something to draw with

    Stamps(GamePanel gp, MapEditor editor) {
        this.gp = gp;
        this.editor = editor;
    }

    static File folder() { return new File(ResourceCache.getDevSourceDir(), "../../tools/stamps"); }

    private static File file(String name, String ending) { return new File(folder(), name + ending); }

    List<Stamp> all() {
        if (all != null) return all;
        all = new ArrayList<>();
        File[] files = folder().listFiles((d, n) -> n.endsWith(".json") && !n.equals(Finder.FILE));
        if (files == null) return all;
        Arrays.sort(files);
        for (File f : files) all.add(new Stamp(f.getName().substring(0, f.getName().length() - 5)));
        return all;
    }

    /** Look at the folder again. */
    void forget() { all = null; }

    void keep(String wish, Clip clip) {
        String name = wish.replaceAll("[^\\p{L}\\p{N} _-]", "").trim();
        if (name.isEmpty()) {
            editor.say("It needs a name");
            return;
        }
        String free = name;
        for (int n = 2; file(free, ".json").exists() || (free + ".json").equalsIgnoreCase(Finder.FILE); n++) free = name + " " + n;
        try {
            Files.createDirectories(folder().toPath());
            Files.writeString(file(free, ".json").toPath(), write(clip));
        } catch (IOException e) {
            editor.say("NOT KEPT: " + e.getMessage());
            return;
        }
        forget();
        for (Stamp s : all()) if (s.name.equals(free)) {
            s.clip = clip;
            unpainted.add(s);
        }
        editor.say("Kept as \"" + free + "\"");
    }

    /** Null, and a word about it, if its file is broken. */
    Clip clip(Stamp s) {
        if (s.clip != null) return s.clip;
        try {
            return s.clip = read(Files.readString(file(s.name, ".json").toPath()));
        } catch (IOException | RuntimeException e) {
            editor.say("\"" + s.name + "\" cannot be read");
            System.out.println("[MapEditor] stamp " + s.name + ": " + e);
            return null;
        }
    }

    void remove(Stamp s) {
        file(s.name, ".json").delete();
        file(s.name, ".png").delete();
        forget();
        editor.say("Threw away \"" + s.name + "\"");
    }

    // ── The file ─────────────────────────────────────────────────────────────

    static String write(Clip c) throws IOException {
        StringWriter text = new StringWriter();
        JsonWriter out = new JsonWriter(text);
        out.setOutputType(JsonWriter.OutputType.json);
        out.object().set("w", c.w).set("h", c.h).array("tilesets");
        for (String t : c.tilesets) out.value(t);
        out.pop().array("layers");
        for (Clip.Layer l : c.layers) {
            StringBuilder cells = new StringBuilder();
            for (long v : l.cells()) cells.append(cells.length() == 0 ? "" : ",").append(v);
            out.object().set("name", l.name()).set("index", l.index()).set("cells", cells.toString()).pop();
        }
        out.pop().array("things");
        for (Clip.Thing t : c.things) out.object().set("type", t.type()).set("value", t.value()).set("x", t.x()).set("y", t.y()).set("block", t.block()).pop();
        out.pop().array("walls");
        for (Clip.Wall w : c.walls) out.object().set("x", w.x()).set("y", w.y()).set("block", w.block()).pop();
        out.pop().pop();
        out.flush();
        return text.toString();
    }

    static Clip read(String text) {
        JsonValue in = new JsonReader().parse(text);
        Clip c = new Clip(in.getInt("w"), in.getInt("h"));
        for (JsonValue t : in.get("tilesets")) c.tilesets.add(t.asString());
        for (JsonValue l : in.get("layers")) {
            long[] cells = Arrays.stream(l.getString("cells").split(",")).mapToLong(Long::parseLong).toArray();
            if (cells.length != c.w * c.h) throw new IllegalArgumentException("a layer has the wrong size");
            c.layers.add(new Clip.Layer(l.getString("name"), l.getInt("index"), cells));
        }
        for (JsonValue t : in.get("things")) c.things.add(new Clip.Thing(t.getString("type"), t.getString("value"), t.getString("block"), t.getInt("x"), t.getInt("y")));
        for (JsonValue w : in.get("walls")) c.walls.add(new Clip.Wall(w.getString("block"), w.getDouble("x"), w.getDouble("y")));
        return c;
    }

    // ── The picture ──────────────────────────────────────────────────────────

    Sprite picture(Stamp s) {
        if (s.picture == null && !unpainted.contains(s) && file(s.name, ".png").exists()) {
            Texture t = new Texture(new FileHandle(file(s.name, ".png")));
            t.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            s.picture = new Sprite(t);
        }
        return s.picture;
    }

    /** Called while a frame is drawn. */
    void paintPicture(GdxRenderer g2) {
        if (unpainted.isEmpty()) return;
        Stamp s = unpainted.remove(0);
        int ts = gp.tileSize, w = Math.min(2048, s.clip.w * ts), h = Math.min(2048, s.clip.h * ts);
        int step = 2; // the art's pixels are at least two wide
        while (Math.max(w, h) / step > PICTURE) step *= 2;
        FrameBuffer target = new FrameBuffer(Pixmap.Format.RGBA8888, w, h, false);
        g2.beginOffscreenEmpty(target);
        g2.setAlpha(1f);
        editor.selection.drawClip(g2, s.clip, 0, 0, true);
        g2.flush();
        Pixmap big = Pixmap.createFromFrameBuffer(0, 0, w, h);
        g2.endOffscreen(target);
        target.dispose();
        Pixmap small = new Pixmap(w / step, h / step, Pixmap.Format.RGBA8888);
        small.setBlending(Pixmap.Blending.None);
        for (int x = 0; x < w / step; x++) for (int y = 0; y < h / step; y++) {
            int c = big.getPixel(x * step, h - 1 - y * step); // upside down
            small.drawPixel(x, y, (c & 0xFF) < 100 ? 0 : c | 0xFF);
        }
        PixmapIO.writePNG(new FileHandle(file(s.name, ".png")), small);
        big.dispose();
        small.dispose();
    }
}
