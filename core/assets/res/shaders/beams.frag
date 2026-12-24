// Light beams and drifting shade over the world, drawn through the sprite batch on every graphics
// level. Everything is worked out per ART pixel in world space, then cut into a few brightness steps
// with a dotted (ordered dither) edge, so it belongs to the pixel art and stays put when you walk.
// A copy lives in gfx/shader/ShaderSources.java as the fallback.
#ifdef GL_ES
  #ifdef GL_FRAGMENT_PRECISION_HIGH
    precision highp float;
  #else
    precision mediump float;
  #endif
#endif
varying vec2 v_screen;     // pixels of the tile sheets, top left = 0 (LightBeams draws this into a texture of that size)
uniform vec2  u_camera;    // world position of the top left corner, in the same pixels
uniform float u_time;      // seconds, moves in small steps
uniform vec3  u_color;     // beam colour
uniform vec4  u_shape;     // lean, width, length of a patch, drift per second
uniform float u_coarse;    // 1 = dots as big as those of the pictures: 2 x 2 pixels of a sheet. Width and length are in dots
uniform float u_beam;      // strongest beam alpha
uniform float u_shade;     // strongest shade alpha, 0 = none
uniform sampler2D u_room;  // one dot per tile: black on the rock around a cave, where no light falls
uniform vec2  u_land;      // size of the map in big dots, 0 = the light falls everywhere
uniform vec4  u_spots[6];  // sun spots, in big dots: middle, half width (0 = none), 1 = with shadows of leaves
uniform vec4  u_spotColor; // their colour and strongest alpha

float hash(vec2 p) {
    p = mod(p, 251.0);
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
// 4x4 Bayer pattern, 0..1
float dither(vec2 p) {
    vec2 a = mod(p, 2.0), b = mod(floor(p / 2.0), 2.0);
    float lo = a.x * 2.0 + a.y * 3.0 - a.x * a.y * 4.0;
    float hi = b.x * 2.0 + b.y * 3.0 - b.x * b.y * 4.0;
    return (lo * 4.0 + hi + 0.5) / 16.0;
}
// Sun spots: x = how light it is here, y = 1 where a bit of pollen floats.
vec2 sunSpots(vec2 p) {
    vec2 found = vec2(0.0);
    for (int i = 0; i < 6; i++) {
        vec4 s = u_spots[i];
        if (s.z < 1.0) continue;
        vec2 q = p - s.xy;
        // the patch on the ground: an uneven edge, and leaves that move above the hole
        float edge = length(q / vec2(s.z, s.z * 0.62)) + (noise((p + 700.0) / 6.0) - 0.5) * 0.5;
        float spot = 1.0 - smoothstep(0.62, 0.96, edge);
        float leaves = noise((p + 900.0) / vec2(8.0, 6.0) + vec2(sin(u_time * 0.8) * 0.4, sin(u_time * 0.5) * 0.3));
        spot *= 1.0 - s.w * 0.75 * smoothstep(0.46, 0.62, leaves);
        // the beam above it gets narrower and is lost further up
        float up = clamp(-q.y / (s.z * 2.2 + 40.0), 0.0, 1.0);
        float x = q.x + q.y * u_shape.x;
        float wide = s.z * mix(0.90, 0.55, up);
        float front = s.z * 0.55 * sqrt(max(0.0, 1.0 - x * x / (s.z * s.z)));
        float beam = 0.0;
        if (q.y < front && abs(x) < wide) {
            float stripes = noise(vec2((x + 300.0) / 6.0, 5.0 + u_time * 0.10)) * 0.6 + noise(vec2((x + 300.0) / 2.5, 40.0 + u_time * 0.15)) * 0.4;
            beam = (0.2 + 0.8 * smoothstep(0.35, 0.7, stripes)) * (1.0 - smoothstep(0.75, 1.0, abs(x) / wide)) * (1.0 - smoothstep(0.30, 1.0, up));
        }
        found.x = max(found.x, min(1.0, spot * 0.8 + beam * 0.5));
        // pollen sinks through the light, one pixel each
        vec2 grid = vec2(p.x, p.y - floor(u_time * 2.0)) + 800.0;
        vec2 at = floor(grid / 15.0), here = grid - at * 15.0;
        vec2 dot1 = floor(vec2(hash(at + 3.0), hash(at.yx + 17.0)) * 14.0);
        float shines = step(0.4, fract(hash(at + 29.0) * 5.0 + u_time * 0.12));
        if (beam + spot > 0.15 && hash(at + 41.0) < 0.6 && here.x == dot1.x && here.y == dot1.y) found.y = max(found.y, shines);
    }
    return found;
}
void main() {
    vec2 p = floor(v_screen) + u_camera;
    vec2 big = floor(p / 2.0);
    if (u_coarse > 0.5) p = big;
    float d = dither(p);
    float room = u_land.x < 1.0 ? 1.0 : smoothstep(0.35, 0.95, texture2D(u_room, (big + 0.5) / u_land).r);

    // Beams: long slanted stripes, broken up into patches that slowly come and go.
    float across = (p.x + p.y * u_shape.x) / u_shape.y;
    float stripes = noise(vec2(across + u_time * u_shape.w, 7.0)) * 0.65
                  + noise(vec2(across * 2.7 - u_time * u_shape.w, 31.0)) * 0.35;
    float patches = noise(vec2(across * 0.22, p.y / u_shape.z) + vec2(u_time * 0.02, 3.0));
    float light = smoothstep(0.48, 0.85, stripes) * smoothstep(0.30, 0.85, patches) * room;
    float level = min(floor(light * 4.0 + d), 4.0) / 4.0;

    // Shade: big soft shapes wandering over the ground.
    float dark = 0.0;
    if (u_shade > 0.0) {
        float cover = noise(p / vec2(150.0, 100.0) + vec2(u_time * 0.035, u_time * 0.012)) * 0.75
                    + noise(p / vec2(48.0, 36.0) + vec2(u_time * 0.05, 0.0)) * 0.25;
        dark = min(floor(smoothstep(0.52, 0.74, cover) * 2.0 + d), 2.0) / 2.0;
    }

    float beam = level * u_beam, shade = dark * u_shade * (1.0 - level);
    vec2 sun = sunSpots(big) * room;
    float spot = sun.y > 0.5 ? 0.9 : min(floor(sun.x * 5.0 + dither(big)), 5.0) / 5.0 * u_spotColor.a;
    if (spot > beam && spot > shade) gl_FragColor = vec4(u_spotColor.rgb, spot);
    else gl_FragColor = beam >= shade ? vec4(u_color, beam) : vec4(0.05, 0.10, 0.22, shade);
}
