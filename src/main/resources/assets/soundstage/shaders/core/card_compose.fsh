#version 330

uniform sampler2D Base;
uniform sampler2D Bloom;
uniform sampler2D Layers;
uniform sampler2D Params;

layout(location = 0) out vec4 fragColor;

int param(int i) {
    vec4 t = texelFetch(Params, ivec2(i & 63, i >> 6), 0);
    return int(t.r * 255.0 + 0.5) * 256 + int(t.g * 255.0 + 0.5);
}

vec4 colour(int rg) {
    int a = param(rg);
    int b = param(rg + 1);
    return vec4(float(a >> 8), float(a & 255), float(b >> 8), float(b & 255)) / 255.0;
}

float cubic(float x) {
    x = abs(x);
    if (x <= 1.0) return (1.5 * x - 2.5) * x * x + 1.0;
    if (x < 2.0) return ((-0.5 * x + 2.5) * x - 4.0) * x + 2.0;
    return 0.0;
}

vec3 bicubic(ivec2 p, ivec2 card) {
    ivec2 size = textureSize(Base, 0);
    vec2 s = (vec2(p) + 0.5) * vec2(size) / vec2(card) - 0.5;
    vec2 i = floor(s);
    vec2 f = s - i;
    vec3 sum = vec3(0.0);
    for (int y = -1; y <= 2; y++) {
        float wy = cubic(float(y) - f.y);
        for (int x = -1; x <= 2; x++) {
            ivec2 at = clamp(ivec2(i) + ivec2(x, y), ivec2(0), size - 1);
            sum += cubic(float(x) - f.x) * wy * texelFetch(Base, at, 0).rgb;
        }
    }
    return clamp(sum, 0.0, 1.0);
}

float roundRect(vec2 q, vec2 origin, vec2 size, vec2 r) {
    vec2 centre = origin + size * 0.5;
    vec2 d = abs(q - centre) - (size * 0.5 - r);
    if (d.x > 0.0 && d.y > 0.0) {
        float dist = (length(d / r) - 1.0) * min(r.x, r.y);
        return clamp(0.5 - dist, 0.0, 1.0);
    }
    vec2 hi = origin + size;
    float cx = clamp(min(q.x + 0.5, hi.x) - max(q.x - 0.5, origin.x), 0.0, 1.0);
    float cy = clamp(min(q.y + 0.5, hi.y) - max(q.y - 0.5, origin.y), 0.0, 1.0);
    return cx * cy;
}

vec3 card(ivec2 p, ivec2 size) {
    vec3 c;
    float t = (float(p.y) + 0.5) / float(size.y);
    if ((param(1) & 1) != 0) {
        int darkness = param(10);
        float a = mix(float(darkness >> 8), float(darkness & 255), t) / 255.0;
        c = bicubic(p, size) * (1.0 - a);
    } else {
        c = mix(colour(204).rgb, colour(206).rgb, t);
    }
    vec2 q = vec2(p) + 0.5;
    float left = float(param(4));
    float right = float(param(5));
    float top = float(param(6));
    float bottom = float(param(7));
    if (q.y >= top - 2.0 && q.y <= bottom + 2.0) {
        int count = param(74) > 0 ? min(param(74), 48) : 48;
        bool split = (param(1) & 4) != 0;
        int from = param(75);
        float slot = (right - left) / float(count);
        float bw = slot * 0.62;
        int i0 = int(floor((q.x - left) / slot));
        float cover = 0.0;
        float rest = 0.0;
        for (int i = i0 - 1; i <= i0 + 1; i++) {
            if (i < 0 || i >= count) continue;
            float h = float(param(16 + i)) / 16.0;
            float x = left + float(i) * slot + (slot - bw) * 0.5;
            vec2 r = vec2(bw * 0.25, min(bw * 0.5, h) * 0.5);
            float k = roundRect(q, vec2(x, bottom - h), vec2(bw, h), r);
            if (split && i >= from) rest = max(rest, k);
            else cover = max(cover, k);
        }
        vec4 bar = colour(8);
        c = mix(c, bar.rgb, bar.a * cover);
        vec4 idle = colour(72);
        c = mix(c, idle.rgb, idle.a * rest);
    }
    int py = param(11);
    if (p.y >= py && p.y < py + param(12) && p.x >= param(4) && p.x < param(5)) {
        c = mix(c, vec3(1.0), 64.0 / 255.0);
        if (p.x < param(4) + param(13)) c = mix(c, vec3(1.0), 230.0 / 255.0);
    }
    return c;
}

vec3 pixels(ivec2 p, ivec2 size) {
    ivec2 low = textureSize(Base, 0);
    ivec2 scaled = p * low;
    ivec2 cell = min(low - 1, scaled / size);
    int from = param(71);
    bool gap = (scaled.x % size.x) * 1000 >= size.x * from || (scaled.y % size.y) * 1000 >= size.y * from;
    ivec3 sharp = ivec3(texelFetch(Base, cell, 0).rgb * 255.0 + 0.5);
    if (gap) sharp = (sharp * param(70)) >> 8;
    ivec3 glow = ivec3(texelFetch(Bloom, cell, 0).rgb * 255.0 + 0.5);
    return vec3(min(sharp + glow, ivec3(255))) / 255.0;
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    ivec2 size = ivec2(param(2), param(3));
    int mode = param(0);
    vec3 c;
    if (mode == 0) {
        c = card(p, size);
    } else {
        if (mode == 2) c = pixels(p, size);
        else c = texelFetch(Base, p, 0).rgb;
        int top = param(64);
        if (p.y >= top) {
            int keep = 256 - 190 * (p.y - top) / (size.y - top);
            c = vec3((ivec3(c * 255.0 + 0.5) * keep) >> 8) / 255.0;
        }
    }
    vec4 layer = texelFetch(Layers, p, 0);
    c = layer.rgb + c * (1.0 - layer.a);
    if (mode != 0) {
        int m = param(65);
        int by = param(66);
        if (p.y >= by && p.y < by + param(67) && p.x >= m && p.x < size.x - m) {
            ivec3 v = ivec3(c * 255.0 + 0.5);
            v = (v * 205 + 255 * 50) / 255;
            if ((param(1) & 2) == 0 && p.x < m + param(68)) v = (v * 25 + 255 * 230) / 255;
            c = vec3(v) / 255.0;
        }
    }
    fragColor = vec4(c, 1.0);
}
