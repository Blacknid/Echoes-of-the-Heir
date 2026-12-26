// The light in the mouth of a cave: from inside there is only light where the land begins, from outside only light
// where the cave begins. It lies over everything, the hero too, and depends only on where they are.
// The result covers the picture: rgb is added, a is how much of the picture is lost (GdxRenderer.BLEND_OVER_LIT).
// A copy lives in gfx/shader/ShaderSources.java as the fallback.
#ifdef GL_ES
  #ifdef GL_FRAGMENT_PRECISION_HIGH
    precision highp float;
  #else
    precision mediump float;
  #endif
#endif
varying vec2 v_screen;     // logical pixels, top left = 0
uniform vec2  u_view;      // seen from the light: the top left corner of the screen, for tiles of 64 pixels
uniform vec2  u_hero;      // seen from the light: the middle of the hero. Below it is the cave
uniform float u_scale;     // 64 / size of a tile
uniform float u_time;      // seconds, moves in small steps

const vec3 CORE = vec3(1.0, 0.975, 0.89);
const vec3 GOLD = vec3(1.0, 0.74, 0.36);

float hash(vec2 p) {
    p = mod(p, 251.0);
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float bell(float x) { return exp(-x * x); }
// What is there (rgb added, a covered) with k of a colour over it, and with k of the golden glow.
vec4 cover(vec4 c, vec3 with, float k) { return vec4(mix(c.rgb, with, k), 1.0 - (1.0 - c.a) * (1.0 - k)); }
vec4 glow(vec4 c, float k) { return vec4(c.rgb + (1.0 - c.rgb) * GOLD * k * (1.0 - 0.3 * c.a), 1.0 - (1.0 - c.a) * (1.0 - 0.72 * k)); }

vec4 fromInside(vec2 p) {
    float near = 1.0 - smoothstep(0.0, 560.0, abs(u_hero.y));
    float s = 1.0 + 0.4 * near, d = max(0.0, p.y);
    vec4 c = vec4(0.0, 0.0, 0.012, 0.25);                                     // a little darker than the map
    c = cover(c, vec3(0.05, 0.04, 0.055), 1.0 - smoothstep(38.0, 122.0, p.y)); // nothing beyond the mouth
    float r = length(vec2(p.x / 1.1, d));
    float above = bell(p.x / (200.0 * s)) * (1.0 - smoothstep(-110.0, 150.0, p.y));
    float fan = bell(p.x / (120.0 * s + d * 0.4)) * exp(-d / (230.0 * s));
    c = glow(c, clamp(0.4 * exp(-r / (170.0 * s)) + 0.4 * fan + 0.5 * above, 0.0, 1.0));
    return cover(c, CORE, clamp(max(exp(-pow(r / (125.0 * s), 2.2)) * 1.15, above * 1.1), 0.0, 1.0));
}
vec4 fromOutside(vec2 p) {
    float wave = 0.30 * sin(p.x / 71.0) + 0.2 * sin(p.x / 31.0 + 1.0), road = bell(p.x / 230.0), d = max(0.0, -p.y);
    float fan = bell(p.x / (200.0 + d * 0.55)) * exp(-d / 215.0), wide = exp(-length(vec2(p.x / 1.9, d)) / 230.0);
    vec4 c = glow(vec4(0.0), clamp(0.5 * fan + 0.42 * wide, 0.0, 1.0));
    float k = smoothstep(-166.0 + wave * 50.0 * (1.0 - road) - road * 40.0, 38.0 - road * 80.0, p.y);
    return cover(c, CORE, clamp(max(k, bell(length(vec2(p.x / 1.25, d)) / 165.0) * 1.02), 0.0, 1.0));
}
void main() {
    vec2 p = floor((v_screen * u_scale + u_view) / 4.0) * 4.0 + 2.0;          // dots as big as those of the pictures
    float h = u_hero.y / 64.0;                                                // tiles into the cave
    float out1 = 1.0 - smoothstep(-3.1, 2.0, h);
    vec2 q = p - u_hero;
    // the other side comes from around the hero
    float seen = out1 <= 0.0 || out1 >= 1.0 ? out1 : clamp(out1 * 2.3 - 0.05 - length(vec2(q.x / 1.4, q.y)) / 512.0, 0.0, 1.0);
    vec4 c = vec4(0.0);
    if (seen < 1.0) c = fromInside(p);
    if (seen > 0.0) c = mix(c, fromOutside(p), seen);
    // and while they walk through, the light is all around them
    float b = (1.0 - smoothstep(0.0, 3.1, h)) * smoothstep(-7.8, -1.1, h);
    if (b > 0.0) {
        float at = min(-u_hero.y, 40.0);
        c = glow(c, exp(-length(vec2(p.x / 1.6, q.y - min(-u_hero.y, 70.0))) / mix(260.0, 520.0, out1)) * b * 0.6);
        c = cover(c, CORE, clamp(exp(-pow(length(vec2(p.x / 1.55, q.y - at)) / mix(190.0, 330.0 + 260.0 * b, smoothstep(0.1, 0.5, out1)), 1.6)) * b * 1.12, 0.0, 1.0));
    }
    // dust rises in the light of the cave
    vec2 cell = floor((p + vec2(0.0, u_time * 14.0)) / vec2(68.0, 60.0));
    vec2 in1 = floor((p + vec2(0.0, floor(u_time * 14.0 / 4.0) * 4.0) - cell * vec2(68.0, 60.0)) / 4.0);
    vec2 dot1 = floor(vec2(hash(cell + 3.0), hash(cell.yx + 17.0)) * vec2(15.0, 13.0)) + 1.0;
    if (in1.x == dot1.x && in1.y == dot1.y && p.y > 40.0) {
        float shines = bell(p.x / (200.0 + p.y * 0.4)) * (1.0 - out1) * (0.4 + 0.4 * sin(u_time * 2.0 + hash(cell + 41.0) * 6.3)) * (1.0 - smoothstep(420.0, 640.0, p.y));
        c = cover(c, CORE, clamp(shines, 0.0, 1.0));
    }
    gl_FragColor = c;
}
