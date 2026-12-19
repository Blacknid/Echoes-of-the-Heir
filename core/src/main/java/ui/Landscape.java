package ui;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import gfx.Color;
import gfx.GdxRenderer;

/**
 * The country the Heir walks through on the loading screen: sky, hills, water and road that go by at different
 * speeds. What each place looks like is in {@code res/data/landscapes.json}.
 *
 * <p>There is no strip that starts over: how it looks at the n-th spot follows from n.
 */
final class Landscape {

    private static JsonValue data;

    private final JsonValue look;
    private final Map<String, Color> colors = new HashMap<>();

    private PixelUi px;
    private GdxRenderer g;
    private int floor, bottom;            // where the feet are, and where the ground ends
    private float gone;                   // art pixels walked

    /** @param mapId where it leads; @param ambience that map's property of the same name, or null */
    Landscape(String mapId, String ambience) {
        JsonValue found = null;
        try {
            if (data == null) {
                try (InputStream in = util.ResourceCache.openClasspathStream("/res/data/landscapes.json")) { data = new JsonReader().parse(in); }
            }
            String name = ambience == null ? "" : ambience.split(",")[0].trim();
            found = data.get("places").get(data.get("maps").getString(mapId, name));
            if (found == null) found = data.get("places").child;
        } catch (Exception e) {
            System.out.println("[Landscape] " + e);
        }
        look = found;
    }

    private static int rgb(String hex) { return Integer.parseInt(hex.substring(1), 16); }

    private Color color(String hex) { return colors.computeIfAbsent(hex, h -> new Color(rgb(h) >> 16 & 255, rgb(h) >> 8 & 255, rgb(h) & 255)); }
    private Color color(JsonValue list, int i) { return color(list.getString(Math.floorMod(i, list.size))); }

    /** The light around the Heir, and how strong it is. */
    Color light() { return look == null ? Color.WHITE : color(look.getString("light", "#ffbe6e")); }
    float glow() { return look == null ? 0.05f : look.getFloat("glow", 0f); }

    private static int hash(int i, int salt) {
        int h = i * 374761393 + salt * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return (h ^ h >>> 16) & 0x7fffffff;
    }

    /** Everything behind the Heir. @param gone art pixels walked so far */
    void drawBehind(PixelUi px, GdxRenderer g, int floor, int bottom, float gone, int ticks) {
        this.px = px;
        this.g = g;
        this.floor = floor;
        this.bottom = bottom;
        this.gone = gone;
        if (look == null) return;
        sky(ticks);
        for (JsonValue hill = look.get("hills").child; hill != null; hill = hill.next) hills(hill);
        if (look.has("wall")) wall(look.get("wall"));
        if (look.has("water")) water(look.get("water"), ticks);
        haze();
        ground();
    }

    /** What passes between the Heir and us. */
    void drawBefore(int ticks) {
        if (look == null) return;
        for (JsonValue kind = look.get("air").child; kind != null; kind = kind.next) air(kind, ticks);
    }

    private void sky(int ticks) {
        JsonValue sky = look.get("sky");
        int high = floor - 10, each = high / sky.size + 1;
        for (int i = 0; i < sky.size; i++) {
            px.rect(0, i * each, px.w + 1, each, color(sky, i));
            if (i > 0) for (int x = 0; x <= px.w; x += 2) px.rect(x, i * each - 1, 1, 1, color(sky, i)); // the next one begins dotted
        }
        if (look.has("moon")) {
            Color moon = color(look.getString("moon"));
            for (int i = 0; i < 40; i++) {
                if ((ticks / 20 + i) % 11 != 0) px.rect(hash(i, 3) % px.w, hash(i, 4) % (high / 2), 1, 1, moon);
            }
            int mx = px.w * 3 / 4, my = 44;
            g.setAlpha(0.06f);
            for (int ring = 1; ring <= 3; ring++) disc(mx, my, 13 + ring * 7, moon);
            g.setAlpha(1f);
            disc(mx, my, 13, moon);
            g.setAlpha(0.12f);
            disc(mx - 4, my - 2, 3, Color.BLACK);
            disc(mx + 5, my + 4, 2, Color.BLACK);
            g.setAlpha(1f);
        }
        if (look.has("clouds")) {
            Color cloud = color(look.getString("clouds"));
            for (int i = first(0.03f, 150); ; i++) {
                int x = i * 150 - Math.round(gone * 0.03f), y = 18 + hash(i, 6) % 44;
                if (x > px.w) break;
                x += hash(i, 5) % 60;
                for (int k = 0; k < 5; k++) { // round on top, flat below
                    int r = 4 + hash(i, 7 + k) % 5 + (k == 2 ? 3 : 0);
                    for (int row = 0; row < r; row++) {
                        int half = (int) Math.sqrt(r * r - row * row);
                        px.rect(x + k * 9 - half, y - row, half * 2, 1, cloud);
                    }
                }
            }
        }
    }

    private void disc(int cx, int cy, int r, Color c) {
        for (int y = -r; y <= r; y++) {
            int half = (int) Math.sqrt(r * r - y * y + r * 0.8);
            px.rect(cx - half, cy + y, half * 2 + 1, 1, c);
        }
    }

    /** Number of the first spot of a layer that may still be seen. */
    private int first(float speed, int gap) { return (int) Math.floor(gone * speed / gap) - 3; }

    private void hills(JsonValue hill) {
        Color c = color(hill.getString("color"));
        float wave = hill.getFloat("wave");
        int height = hill.getInt("height"), foot = floor + hill.getInt("foot"), salt = height;
        boolean down = hill.getBoolean("down", false); // hanging from above
        int shift = Math.round(gone * hill.getFloat("speed"));
        for (int x = -(shift % 2); x <= px.w; x += 2) {
            float at = (x + shift) / wave;
            float h = 0.62f * soft(at, salt) + 0.28f * soft(at * 2.7f, salt + 1) + 0.1f * soft(at * 7f, salt + 2);
            int high = Math.round(height * (0.25f + 0.75f * h));
            px.rect(x, down ? 0 : foot - high, 2, down ? high : high + 10, c);
        }
    }

    private static float soft(float x, int salt) {
        int i = (int) Math.floor(x);
        float u = x - i, a = hash(i, salt) % 1000 / 999f, b = hash(i + 1, salt) % 1000 / 999f;
        return a + (b - a) * u * u * (3 - 2 * u);
    }

    private void wall(JsonValue wall) {
        float speed = wall.getFloat("speed");
        Color gap = color(wall.getString("gap"));
        JsonValue stone = wall.get("stone");
        px.rect(0, 0, px.w + 1, floor, gap);
        int away = Math.round(gone * speed);
        for (int row = 0; row * 9 < floor; row++) {
            for (int i = first(speed, 18); ; i++) {
                int x = i * 18 + row % 2 * 9 - away;
                if (x > px.w) break;
                px.rect(x, floor - 18 - row * 9, 17, 8, color(stone, hash(i, row)));
                px.rect(x + 1, floor - 18 - row * 9, 15, 1, color(stone, 1));
            }
        }
        g.setAlpha(0.16f);
        for (int i = 0; i < 5; i++) px.rect(0, 0, px.w + 1, floor * (5 - i) / 7, gap); // darker towards the ceiling
        g.setAlpha(1f);
    }

    private void water(JsonValue water, int ticks) {
        int top = floor + water.getInt("top"), foot = floor + water.getInt("foot"), n = water.get("colors").size, each = (foot - top) / n + 1;
        for (int i = 0; i < n; i++) px.rect(0, top + i * each, px.w + 1, each, color(water.get("colors"), i));
        Color glint = color(water.getString("glint"));
        for (int row = 0; row * 4 < foot - top - 2; row++) {
            float speed = 0.1f + 0.5f * row * 4 / (foot - top);
            int away = Math.round(gone * speed);
            for (int i = first(speed, 37); ; i++) {
                int x = i * 37 + hash(i, row) % 30 - away;
                if (x > px.w + 30) break;
                int beat = (ticks / 12 + hash(i, row + 50)) % 8;
                if (beat > 4) continue;
                g.setAlpha(beat == 0 || beat == 4 ? 0.25f : 0.5f);
                px.rect(x, top + 2 + row * 4, 3 + row + hash(i, row + 9) % 5, 1, glint);
            }
        }
        g.setAlpha(1f);
    }

    /** Air between here and the far country, so that the sky runs into the ground softly. */
    private void haze() {
        JsonValue sky = look.get("sky");
        Color far = color(sky, sky.size - 1);
        for (int i = 0; i < 6; i++) {
            g.setAlpha(0.07f * (i + 1));
            px.rect(0, floor - 12 - (6 - i) * 5, px.w + 1, 5, far);
        }
        g.setAlpha(1f);
    }

    private void ground() {
        JsonValue grass = look.get("ground"), road = look.get("road");
        px.rect(0, floor - 12, px.w + 1, bottom - floor + 12, color(grass, 1));
        px.rect(0, floor - 12, px.w + 1, 1, color(grass, 0));
        px.rect(0, floor - 4, px.w + 1, 9, color(road, 1));
        px.rect(0, floor - 4, px.w + 1, 1, color(road, 0));
        px.rect(0, floor + 13, px.w + 1, bottom - floor - 13, color(grass, 2));
        int away = Math.round(gone);
        for (int i = first(1f, 5); ; i++) {
            int x = i * 5 - away, h = hash(i, 31);
            if (x > px.w) break;
            if (h % 3 != 0) { // it grows over both edges of the road
                px.rect(x + h % 4, floor - 5, 2 + h % 3, 2, color(grass, 1));
                px.rect(x + h / 7 % 4, floor + 4, 2 + h / 5 % 3, 2, color(grass, 1));
            }
            if (h % 4 == 0) px.rect(x, floor - 2 + h / 11 % 6, 1 + h / 3 % 3, 1, color(road, 2));
            if (h % 5 == 0) px.rect(x, floor - 10 + h / 13 % 4, 2, 1, color(grass, 0));
            if (h % 3 == 0) px.rect(x + 1, floor + 12 + h / 17 % 2, 3, 1, color(grass, 1));
            int y = floor + 7 + h / 19 % Math.max(1, bottom - floor - 9);
            if (h % 2 == 0) px.rect(x, y, 2, 1, color(grass, y < floor + 13 ? 0 : 1));
        }
    }

    private void air(JsonValue kind, int ticks) {
        int n = kind.getInt("n") * px.w / 426, w = kind.get("size").getInt(0), h = kind.get("size").getInt(1);
        float sway = kind.getFloat("sway"), alpha = kind.getFloat("alpha", 0.9f), seconds = ticks / 60f;
        boolean blink = kind.getBoolean("blink", false);
        float wide = px.w + w * 2, high = bottom + h * 2;
        for (int i = 0; i < n; i++) {
            float pace = 0.7f + hash(i, w + 40) % 60 / 100f;
            float x = hash(i, w + 41) % 5000 + (kind.getFloat("x") * seconds - gone * 0.8f) * pace + (float) Math.sin(seconds * 1.3f * pace + i) * sway;
            float y = hash(i, w + 42) % 5000 + kind.getFloat("y") * pace * seconds + (float) Math.cos(seconds * pace + i * 2) * sway * 0.4f;
            float shine = blink ? 0.35f + 0.65f * Math.abs((float) Math.sin(seconds * 1.7f * pace + i * 1.9f)) : 1f;
            g.setAlpha(alpha * (float) Math.ceil(shine * 4) / 4f);
            int left = Math.round(x - (float) Math.floor(x / wide) * wide) - w, top = Math.round(y - (float) Math.floor(y / high) * high) - h;
            px.rect(left, top, w, h, color(kind.get("colors"), i));
        }
        g.setAlpha(1f);
    }
}
