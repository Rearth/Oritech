#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Glow;
uniform sampler2D Stars;
uniform sampler2D Streamers;
uniform sampler2D Barbels;
uniform sampler2D Swirl;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 vertexPerFaceColorBack;
in vec4 vertexPerFaceColorFront;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

// AlienDeityEntity.Mood ordinal, packed in the vertex alpha byte.
const int STUNNED = 1;
const int INVESTIGATING = 2;
const int CONSUMING = 3;
const int ANGRY = 4;
const int HAPPY = 5;
const int CHARGING = 6;
const int FIRING = 7;
const int TEMPTED = 8;
const int RESTING = 9;

// The joints and inner leg segments share these four starfield strips.
bool isLegInterior(ivec2 p) {
    if (p.y < 1 || p.y >= 114) return false;
    return (p.x >= 315 && p.x < 381) ||
    (p.x >= 663 && p.x < 721 && p.y < 98) ||
    (p.x >= 785 && p.x < 819 && p.y < 89) ||
    (p.x >= 821 && p.x < 893 && p.y < 84);
}

// The painted clouds sway with the 48-frame sheet while the outer rim stays fixed.
vec3 swirlFrame(ivec2 pixel, int frame) {
    ivec2 tile = ivec2(frame % 8, frame / 8);
    vec3 swirl = texelFetch(Swirl, tile * 104 + pixel, 0).rgb;
    vec2 offset = vec2(pixel) - 51.5;
    float radius = length(offset);
    float angle = 0.26 * sin(float(frame) * 6.2831853 / 48.0 + radius * 0.07)
    * (1.0 - smoothstep(33.0, 43.0, radius));
    mat2 rotation = mat2(cos(angle), sin(angle), -sin(angle), cos(angle));
    ivec2 source = ivec2(rotation * offset + 52.0);
    vec3 painted = texelFetch(Sampler0, ivec2(453, 1) + source, 0).rgb;
    return mix(painted, swirl, 0.4);
}

// Several depths of screen-projected stars drift behind the painted vortex.
vec3 portal(vec2 local, float time) {
    vec2 view = (gl_FragCoord.xy - 0.5 * ScreenSize) / ScreenSize.y;
    vec3 sky = vec3(0.0);
    for (int i = 1; i <= 5; i++) {
        float depth = float(i);
        float a = depth * 2.4 + time * (0.012 * depth);
        mat2 spin = mat2(cos(a), sin(a), -sin(a), cos(a));
        vec2 uv = spin * (view * (1.0 + depth) + local * 0.15);
        sky += texture(Stars, fract(uv + vec2(0.0, time * 0.009 * depth))).rgb / (depth + 0.5);
    }
    return sky;
}

vec3 palette(int mood, vec3 base) {
    if (mood == STUNNED) return vec3(1.0, 0.7, 0.12);
    if (mood == INVESTIGATING) return vec3(0.35, 0.55, 1.0);
    if (mood == CONSUMING) return vec3(0.85, 0.25, 1.0);
    if (mood == ANGRY || mood == CHARGING || mood == FIRING) return vec3(1.0, 0.12, 0.06);
    if (mood == TEMPTED) return vec3(0.08, 1.0, 0.94);
    if (mood == RESTING) return vec3(0.42, 0.86, 0.52);
    if (mood == HAPPY) return vec3(0.32, 1.0, 0.48);
    return base;
}

void main() {
    vec2 pixel = texCoord0 * vec2(1024, 512);
    ivec2 p = ivec2(pixel);
    float time = GameTime * 1200.0;
    int row = int(mod(floor(time * 10.0), 16.0)) * 82;
    vec4 base = texture(Sampler0, texCoord0);
    vec4 glow = texture(Glow, texCoord0);

    // Both faces of each paper-thin strand share a frame in the sheets.
    if ((p.y >= 355 && p.y < 393 && p.x >= 65 && p.x < 993) ||
        (p.y >= 397 && p.y < 435 && p.x >= 1 && p.x < 557)) {
        base = texelFetch(Streamers, ivec2(p.x, row + p.y - 355), 0);
    } else if (p.x >= 975 && p.x < 1011 && p.y >= 1 && p.y < 83) {
        base = texelFetch(Barbels, ivec2(p.x - 975, row + p.y - 1), 0);
    } else if (p.x >= 167 && p.x < 241 && p.y >= 159 && p.y < 241) {
        base = texelFetch(Barbels, ivec2(p.x - 129, row + p.y - 159), 0);
    }
    if (base.a < 0.1) discard;

    vec4 light = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
    int mood = int(round(255.0 * (1.0 - light.a)));
    float pulse = 0.5 + 0.5 * sin(time * (mood == ANGRY ? 8.0 : mood == RESTING ? 0.9 : 3.0));
    vec3 tint = palette(mood, glow.rgb);
    // Recolor cyan seams only. Keep the starfield's violet highlights.
    if (mood > 0 && glow.g > glow.r && glow.b > glow.r)
    glow.rgb = tint * max(glow.g, glow.b) * (0.95 + 0.35 * pulse);

    vec3 color = mix(base.rgb * light.rgb * lightMapColor.rgb, glow.rgb, glow.a);
    if (p.x >= 453 && p.x < 661 && p.y >= 1 && p.y < 105) {
        vec2 local = vec2(mod(pixel.x - 453.0, 104.0), pixel.y - 1.0) / 104.0 - 0.5;
        // The rear atlas island is a horizontal mirror of the front.
        ivec2 pos = ivec2(p.x < 557 ? p.x - 453 : 660 - p.x, p.y - 1);
        float phase = mod(time * 4.0, 48.0);
        int frame = int(phase);
        vec3 clouds = mix(swirlFrame(pos, frame), swirlFrame(pos, (frame + 1) % 48), fract(phase));
        color = clouds * 1.08 + portal(local, time);
        if (mood == CONSUMING) color += tint * (0.15 + 0.45 * pulse);
        if ((mood == CHARGING || mood == FIRING) && p.x < 557) {
            float power = mood == FIRING ? 1.0 : 0.55;
            float wave = 0.5 + 0.5 * sin(length(local) * 32.0 + time * 10.0);
            color += power * (vec3(0.65, 0.24, 1.0) * (0.55 + 0.45 * wave)
            + vec3(1.0, 0.84, 1.0) * exp(-16.0 * dot(local, local)));
        }
    } else if (isLegInterior(p)) {
        // Keep the tiny emissive stars in front of the continuous sky.
        vec3 interior = base.rgb + 0.8 * portal(vec2(0.0), time);
        color = mix(interior, glow.rgb, glow.a);
    }

    color = mix(overlayColor.rgb, color * ColorModulator.rgb, overlayColor.a);
    fragColor = apply_fog(vec4(color, ColorModulator.a), sphericalVertexDistance,
            cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
            FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
