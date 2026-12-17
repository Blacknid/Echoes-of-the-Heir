// Puddles, worked out per ART pixel. The picture of a puddle only says how wet it has to be before
// each pixel is under water (red, 1 = last of all), so puddles grow, join up and dry with no frames.
// In the water: the sky with drifting clouds, rings of drops, and whoever stands behind it upside down.
// A copy lives in gfx/shader/ShaderSources.java as the fallback.
#ifdef GL_ES
  #ifdef GL_FRAGMENT_PRECISION_HIGH
    precision highp float;
  #else
    precision mediump float;
  #endif
#endif
varying vec2 v_screen;       // game pixels, top left of the view = 0
varying vec2 v_uv;
uniform sampler2D u_texture;
uniform sampler2D u_mirror;  // people and trees upside down, one pixel per art pixel of the view
uniform vec2  u_mirrorSize;
uniform vec2  u_texel;       // size of one art pixel in the puddle picture
uniform vec2  u_view;        // world position of the top left corner, in game pixels
uniform float u_px;          // game pixels per art pixel
uniform float u_wet;         // 0..1
uniform float u_rain;        // how hard it rains, 0..1
uniform float u_time;        // seconds
uniform vec2  u_clouds;      // how far the clouds have moved, in art pixels
uniform float u_flash;       // lightning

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
// How far under water the pixel is that many art pixels away; below 0 = dry.
float depth(vec2 off) {
    vec4 t = texture2D(u_texture, v_uv + off * u_texel);
    return t.a < 0.5 ? -1.0 : u_wet - t.r;
}
void main() {
    vec2 p = floor((v_screen + u_view) / u_px);
    vec2 view = p - floor(u_view / u_px);
    float checker = mod(p.x + p.y, 2.0);
    float d = depth(vec2(0.0));
    if (d <= 0.0) { // wet earth around it, its edge broken up
        float near = d + 0.13 * u_wet;
        if (near <= 0.0 || (near < 0.05 && checker > 0.5)) discard;
        gl_FragColor = vec4(0.07, 0.06, 0.09, 0.30);
        return;
    }
    bool bank = depth(vec2(0.0, -1.0)) <= 0.0;
    if (bank) { gl_FragColor = vec4(0.07, 0.08, 0.12, 0.72); return; }
    bool underBank = depth(vec2(0.0, -2.0)) <= 0.0;
    bool front = depth(vec2(0.0, 1.0)) <= 0.0;

    // The sky: three tones of cloud, flattened because the water is seen at an angle.
    vec2 c = (p + u_clouds) / vec2(22.0, 8.0);
    float cloud = noise(c) * 0.65 + noise(c * 2.3 + 17.0) * 0.35 + (checker - 0.5) * 0.05;
    vec3 low = mix(vec3(0.24, 0.42, 0.60), vec3(0.25, 0.34, 0.43), u_rain);
    vec3 mid = mix(vec3(0.38, 0.58, 0.74), vec3(0.36, 0.47, 0.56), u_rain);
    vec3 top = mix(vec3(0.74, 0.86, 0.93), vec3(0.54, 0.66, 0.73), u_rain);
    vec3 color = cloud > 0.62 ? top : cloud > 0.45 ? mid : low;
    if (underBank) color *= 0.72;
    float alpha = d < 0.08 ? 0.62 : 0.82;

    // Rings of falling drops: in each field one after the other, always at another place.
    vec2 cell = floor(p / vec2(17.0, 11.0));
    float beat = u_time * (0.8 + 0.5 * hash(cell + 5.0)) + hash(cell) * 9.0;
    float n = floor(beat), age = fract(beat);
    vec2 middle = vec2(5.0 + floor(hash(cell + n) * 7.0), 4.0 + floor(hash(cell + n + 40.0) * 3.0));
    vec2 from = p - cell * vec2(17.0, 11.0) - middle;
    float radius = floor(age * 9.0);
    bool falls = hash(cell + n + 80.0) < u_rain && radius < 6.0;
    float ring = abs(length(from * vec2(1.0, 1.9)) - radius);
    bool onRing = falls && ring < 0.65;

    // Upside down, shaken sideways by the rings and the wind.
    float shake = floor(sin(p.y * 1.3 + floor(u_time * 8.0) * 0.9) * (0.4 + 0.8 * u_rain) + 0.5);
    if (falls && ring < 1.6) shake += 1.0;
    vec4 seen = texture2D(u_mirror, vec2((view.x + shake + 0.5) / u_mirrorSize.x, 1.0 - (view.y + 0.5) / u_mirrorSize.y));
    if (seen.a > 0.5) { color = mix(color * 0.55, seen.rgb * vec3(0.62, 0.72, 0.84), 0.72); alpha = 0.88; }

    if (front && hash(p + 3.0) > 0.25) { color = mix(color, vec3(0.78, 0.89, 0.95), 0.55); alpha = 0.7; }
    if (onRing) color = mix(color, vec3(0.86, 0.95, 1.0), 0.75 * (1.0 - age));
    // A glint here and there.
    if (hash(vec2(floor(p.x / 3.0), p.y) + floor(u_time * 2.5) * 7.0) > 0.988) color = mix(color, vec3(0.95, 0.99, 1.0), 0.7);
    gl_FragColor = vec4(min(color + u_flash * 0.5, 1.0), alpha);
}
