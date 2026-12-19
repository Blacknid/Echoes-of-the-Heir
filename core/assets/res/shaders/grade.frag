// Final color grade for the captured scene: gentle filmic S-curve contrast, warm-highlight/cool-shadow
// split-tone, and a touch of saturation. u_warmth scales the whole effect (0 = passthrough).
#ifdef GL_ES
precision mediump float;
#endif
varying vec2 v_uv;
uniform sampler2D u_scene;
uniform float u_warmth;
uniform float u_grey;    // 0..1, how much of the color is gone
void main() {
    vec3 c = texture2D(u_scene, v_uv).rgb;
    float lum = dot(c, vec3(0.299, 0.587, 0.114));
    vec3 curved = mix(c, smoothstep(0.0, 1.0, c), 0.35);
    vec3 warm = vec3(1.06, 1.0, 0.92);
    vec3 cool = vec3(0.94, 0.98, 1.08);
    vec3 tone = mix(cool, warm, lum);
    vec3 graded = curved * mix(vec3(1.0), tone, u_warmth);
    graded = mix(vec3(lum), graded, 1.0 + 0.12 * u_warmth);
    // a place that has lost its color, a little colder.
    float l = dot(graded, vec3(0.299, 0.587, 0.114));
    float ink = smoothstep(0.03, 0.14, min(graded.r, graded.b) - graded.g); // living ink keeps its violet
    graded = mix(graded, l * vec3(1.00, 1.04, 1.12), 0.88 * u_grey * (1.0 - ink));
    gl_FragColor = vec4(clamp(graded, 0.0, 1.0), 1.0);
}
