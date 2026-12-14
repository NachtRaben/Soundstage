#version 330
#extension GL_ARB_separate_shader_objects : require

#ifndef NO_FOG
#include <minecraft:fog.glsl>
#endif
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;
layout(location = 2) in vec2 edge;

layout(location = 0) out vec4 fragColor;

// How much of this pixel the picture covers: its edge spreads over the outermost pixel of what lies around it.
float edgeCover(vec2 e) {
    vec2 perPixel = vec2(length(vec2(dFdx(e.x), dFdy(e.x))), length(vec2(dFdx(e.y), dFdy(e.y))));
    vec2 inside = clamp(min(e, 1.0 - e) / max(perPixel, vec2(1e-6)) + 1.0, 0.0, 1.0);
    return inside.x * inside.y;
}

void main() {
    float cover = edgeCover(edge);
    if (cover <= 0.0) {
        discard;
    }
    vec4 color = texture(Sampler0, clamp(texCoord0, 0.0, 1.0)) * vertexColor * ColorModulator;
    // Premultiplied by coverage, so a blended draw lays the edge over whatever is already drawn there.
    color = vec4(color.rgb * cover, cover);
#ifdef NO_FOG
    fragColor = color;
#else
    float fragmentDistance = 1.0 / gl_FragCoord.w;
    fragColor = apply_fog(color, fragmentDistance, fragmentDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
            FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
#endif
}
