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
varying vec2 v_screen;     // art pixels, top left = 0 (LightBeams draws this into a texture of that size)
uniform vec2  u_camera;    // world position of the top left corner, in art pixels
uniform float u_time;      // seconds, moves in small steps
uniform vec3  u_color;     // beam colour
uniform vec4  u_shape;     // lean, width (art px), length of a patch (art px), drift per second
uniform float u_beam;      // strongest beam alpha
uniform float u_shade;     // strongest shade alpha, 0 = none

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
void main() {
    vec2 p = floor(v_screen) + u_camera;
    float d = dither(p);

    // Beams: long slanted stripes, broken up into patches that slowly come and go.
    float across = (p.x + p.y * u_shape.x) / u_shape.y;
    float stripes = noise(vec2(across + u_time * u_shape.w, 7.0)) * 0.65
                  + noise(vec2(across * 2.7 - u_time * u_shape.w, 31.0)) * 0.35;
    float patches = noise(vec2(across * 0.22, p.y / u_shape.z) + vec2(u_time * 0.02, 3.0));
    float light = smoothstep(0.48, 0.85, stripes) * smoothstep(0.30, 0.85, patches);
    float level = min(floor(light * 4.0 + d), 4.0) / 4.0;

    // Shade: big soft shapes wandering over the ground.
    float dark = 0.0;
    if (u_shade > 0.0) {
        float cover = noise(p / vec2(150.0, 100.0) + vec2(u_time * 0.035, u_time * 0.012)) * 0.75
                    + noise(p / vec2(48.0, 36.0) + vec2(u_time * 0.05, 0.0)) * 0.25;
        dark = min(floor(smoothstep(0.52, 0.74, cover) * 2.0 + d), 2.0) / 2.0;
    }

    float beam = level * u_beam, shade = dark * u_shade * (1.0 - level);
    gl_FragColor = beam >= shade ? vec4(u_color, beam) : vec4(0.05, 0.10, 0.22, shade);
}
