#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexPerFaceColorBack;
layout(location = 3) out vec4 vertexPerFaceColorFront;
layout(location = 4) out vec4 lightMapColor;
layout(location = 6) out vec2 texCoord0;

const float SURROUND_OUTER_HALF = 0.438;
const float SURROUND_OUTER_Z = -0.400;
const float CONE_OUTER_RADIUS = 0.345;
const float CONE_REST_OUTER_Z = -0.425;
const float SURROUND_LENGTH = 0.11955450;
const float REST_THETA = 1.11438094;
const float REST_RADIUS = 0.05364167;
const vec2 REST_CENTRE = vec2(0.38536260, -0.38966887);
const vec2 REST_U = vec2(-0.96571595, -0.25960106);
const vec2 REST_P = vec2(0.25960106, -0.96571595);
const float SPIDER_SPAN = 0.282;
const float OUTLINE_STRAIGHT = 0.76;
const int SPIDER_CODE = 1;
const int SURROUND_CODE_BASE = 1000;
const int ROUND_SURROUND_CODE_BASE = 3000;
const int SURROUND_CODE_STEPS = 1000;

float rollHalfAngle(float k) {
    float t = sqrt(6.0 * (1.0 - k));
    for (int i = 0; i < 5; i++) {
        float f = sin(t) / t - k;
        float df = (t * cos(t) - sin(t)) / (t * t);
        t = clamp(t - f / df, 1e-3, 3.1);
    }
    return t;
}

vec4 surroundRoll(float moving, float s) {
    vec2 a = vec2(SURROUND_OUTER_HALF, SURROUND_OUTER_Z);
    vec2 chord = vec2(CONE_OUTER_RADIUS, CONE_REST_OUTER_Z + moving) - a;
    float c = length(chord);
    vec2 u = chord / c;
    vec2 p = vec2(-u.y, u.x);
    float k = c / SURROUND_LENGTH;
    if (k >= 0.9999) return vec4(a + chord * s, p);
    float theta = rollHalfAngle(k);
    float radius = c / (2.0 * sin(theta));
    vec2 centre = a + chord * 0.5 - p * radius * cos(theta);
    float phi = theta * (2.0 * s - 1.0);
    vec2 n = sin(phi) * u + cos(phi) * p;
    return vec4(centre + radius * n, n);
}

void moveSuspension(inout vec3 pos, inout vec3 normal, float weight, int code, float moving) {
    if (code >= SURROUND_CODE_BASE) {
        bool circular = code >= ROUND_SURROUND_CODE_BASE;
        int codeStep = code - (circular ? ROUND_SURROUND_CODE_BASE : SURROUND_CODE_BASE);
        float s = float(codeStep) / float(SURROUND_CODE_STEPS);
        float restPhi = REST_THETA * (2.0 * s - 1.0);
        vec2 restN = sin(restPhi) * REST_U + cos(restPhi) * REST_P;
        vec2 rest = REST_CENTRE + REST_RADIUS * restN;
        vec4 live = surroundRoll(moving, s);
        vec2 outline = pos.xy / rest.x;
        vec2 across = circular ? outline : outline - clamp(outline, -OUTLINE_STRAIGHT, OUTLINE_STRAIGHT);
        across = length(across) < 1e-6 ? normalize(outline) : normalize(across);
        vec2 tangent = vec2(-across.y, across.x);
        float ribSin = dot(normal.xy, tangent);
        float ribSlope = ribSin * inversesqrt(max(1e-4, 1.0 - ribSin * ribSin));
        float side = normal.z > 0.0 ? -1.0 : 1.0;
        pos.xy *= live.x / rest.x;
        pos.z += live.y - rest.y;
        normal = normalize(side * vec3(across * live.z, live.w) + vec3(tangent * ribSlope, 0.0));
        return;
    }
    pos.z += weight * moving;
    if (code == SPIDER_CODE && abs(normal.z) > 1e-4) {
        vec2 radial = length(pos.xy) < 1e-6 ? vec2(0.0) : normalize(pos.xy);
        float slope = -dot(normal.xy, radial) / normal.z - moving / SPIDER_SPAN;
        float side = normal.z > 0.0 ? -1.0 : 1.0;
        normal = side * normalize(vec3(radial * slope, -1.0));
    }
}

void main() {
    vec3 pos = Position;
    vec3 normal = Normal;
    if (abs(ModelOffset.z) >= 1e-6) moveSuspension(pos, normal, float(UV1.x) / 255.0, UV1.y, ModelOffset.z);

    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

    // A cached suspension is placed by ModelViewMat, so fog is measured where that puts the vertex.
    vec3 fogPosition = (ModelViewMat * vec4(pos, 1.0)).xyz;
    sphericalVertexDistance = fog_spherical_distance(fogPosition);
    cylindricalVertexDistance = fog_cylindrical_distance(fogPosition);

    vec2 light = minecraft_compute_light(Light0_Direction, Light1_Direction, normal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-light, Color);
    vertexPerFaceColorFront = minecraft_mix_light_separate(light, Color);

    lightMapColor = sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
}
