#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

// texCoord0.x carries (frame + local x); the frame loops every 2048, so every motion uses whole turns.
const float TAU = 6.2831853;

float hash(float n) { return fract(sin(n * 12.9898) * 43758.5453); }

void main() {
    vec2 size = 1.0 / max(fwidth(texCoord0), vec2(1e-5));
    vec2 uv = vec2(fract(texCoord0.x), texCoord0.y);
    float phase = floor(texCoord0.x) / 2048.0 * TAU;
    vec2 px = uv * size;

    float radius = min(14.0, min(size.x, size.y) * 0.25);
    vec2 q = abs(px - size * 0.5) - size * 0.5 + radius;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    float mask = 1.0 - smoothstep(-1.0, 0.5, d);
    if (mask <= 0.0) discard;

    // liquid: two warped waves blend the accent with a cooler and a warmer neighbour
    vec2 w = uv + 0.09 * vec2(sin(uv.y * 6.0 + phase * 5.0), cos(uv.x * 5.0 - phase * 4.0));
    float a = 0.5 + 0.5 * sin(w.x * 4.0 + w.y * 3.0 + phase * 3.0);
    float b = 0.5 + 0.5 * sin(w.x * 2.0 - w.y * 5.0 - phase * 2.0);
    vec3 accent = vertexColor.rgb;
    vec3 tint = mix(mix(accent, accent.bgr * 0.6 + vec3(0.1, 0.25, 0.6), a), accent.brg, b * 0.35);
    // frosted dark: cool vertical gradient, a soft wash of the accent, light from above and fine grain
    vec3 color = mix(vec3(0.115, 0.122, 0.18), vec3(0.028, 0.030, 0.050), uv.y);
    color = mix(color, tint, 0.05 + 0.08 * a * b);
    color += (1.0 - smoothstep(0.0, 0.5, uv.y)) * 0.045;
    color += (fract(sin(dot(floor(px), vec2(12.9898, 78.233))) * 43758.5453) - 0.5) * 0.028;

    // glass: bright bevel (stronger on the top left), a faint colour split and a slow sheen
    float rim = smoothstep(-9.0, 0.0, d);
    float light = 0.5 + 0.5 * dot(normalize(px - size * 0.5 + 1e-3), normalize(vec2(-0.6, -0.8)));
    color += rim * rim * (0.05 + 0.22 * light * light) * mix(vec3(1.0), tint, 0.45);
#ifdef PARTICLES
    // particles: one rising mote per lane
    for (int i = 0; i < 18; i++) {
        float n = float(i);
        float y = fract(hash(n + 7.0) - phase / TAU * (2.0 + mod(n, 4.0)));
        float x = hash(n) + 0.02 * sin(phase * 9.0 + n);
        float dist = length(px - vec2(x, y) * size);
        float r = 1.0 + 1.8 * hash(n + 3.0);
        color += mix(tint, vec3(1.0), 0.5) * exp(-dist * dist / (r * r)) * sin(y * 3.14159) * 0.35;
    }
#endif

    float alpha = mix(0.76, 0.94, rim) * mask;
    fragColor = vec4(color, alpha * vertexColor.a) * ColorModulator;
    // the GUI pipeline binds a sampler; its value is unused
    fragColor.rgb += texture(Sampler0, vec2(0.5)).rgb * 0.0;
}
