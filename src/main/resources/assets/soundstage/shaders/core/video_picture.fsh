#version 330

uniform sampler2D Planes;
uniform sampler2D Params;

layout(location = 0) out vec4 fragColor;

int param(int i) {
    vec4 t = texelFetch(Params, ivec2(i, 0), 0);
    return int(t.r * 255.0 + 0.5) * 256 + int(t.g * 255.0 + 0.5);
}

int plane(int x, int y) {
    return int(texelFetch(Planes, ivec2(x, y), 0).r * 255.0 + 0.5);
}

int channel(int value) {
    return clamp(((value + (1024 << 8)) >> 8) - 1024, 0, 255);
}

const float PI = 3.14159265;
const float SHARPEN = 0.15;

float lanczos(float t) {
    t = abs(t);
    if (t < 1e-4) return 1.0;
    if (t >= 3.0) return 0.0;
    float a = PI * t;
    return 3.0 * sin(a) * sin(a / 3.0) / (a * a);
}

void weights(float f, out float w[6]) {
    float l[8];
    for (int k = 0; k < 8; k++) l[k] = lanczos(f - float(k - 3));
    float sum = 0.0;
    for (int k = 0; k < 6; k++) {
        w[k] = (1.0 + 2.0 * SHARPEN) * l[k + 1] - SHARPEN * (l[k] + l[k + 2]);
        sum += w[k];
    }
    for (int k = 0; k < 6; k++) w[k] /= sum;
}

float lumaAt(int originX, int originY, ivec2 size, int x, int y) {
    return float(plane(originX + clamp(x, 0, size.x - 1), originY + clamp(y, 0, size.y - 1)));
}

// A chroma row's sample x of the plane Cb or Cr starts at: step apart a pixel, then that plane's offset.
float chroma(int left, int top, int spacing, int offset, ivec2 size, vec2 at) {
    vec2 base = floor(at);
    vec2 f = at - base;
    ivec2 i = ivec2(base);
    ivec2 last = size - 1;
    int x0 = clamp(i.x, 0, last.x), x1 = clamp(i.x + 1, 0, last.x);
    int y0 = clamp(i.y, 0, last.y), y1 = clamp(i.y + 1, 0, last.y);
    float a = mix(float(plane(spacing * (left + x0) + offset, top + y0)),
                  float(plane(spacing * (left + x1) + offset, top + y0)), f.x);
    float b = mix(float(plane(spacing * (left + x0) + offset, top + y1)),
                  float(plane(spacing * (left + x1) + offset, top + y1)), f.x);
    return mix(a, b, f.y);
}

vec3 scaled(ivec2 p, ivec2 picture, ivec2 target) {
    int originX = param(0);
    int originY = param(1);
    vec2 at = (vec2(p) + 0.5) * vec2(picture) / vec2(target) - 0.5;
    vec2 base = floor(at);
    vec2 f = at - base;
    ivec2 i = ivec2(base);
    float wx[6];
    float wy[6];
    weights(f.x, wx);
    weights(f.y, wy);
    float y = 0.0;
    for (int row = 0; row < 6; row++) {
        float line = 0.0;
        for (int col = 0; col < 6; col++) {
            line += wx[col] * lumaAt(originX, originY, picture, i.x - 2 + col, i.y - 2 + row);
        }
        y += wy[row] * line;
    }
    ivec2 chromaSize = (picture + 1) >> 1;
    vec2 chromaAt = (vec2(p) + 0.5) * vec2(picture) / vec2(target) * 0.5 - 0.5;
    int left = originX >> 1;
    int top = param(2) + (originY >> 1);
    int spacing = param(20);
    float cb = chroma(left, top, spacing, param(21), chromaSize, chromaAt) - 128.0;
    float cr = chroma(left, top, spacing, param(3), chromaSize, chromaAt) - 128.0;
    float ys = float(param(4)) * (y - float(param(5)));
    vec3 rgb = vec3(ys + float(param(6)) * cr,
                    ys - float(param(7)) * cb - float(param(8)) * cr,
                    ys + float(param(9)) * cb) / 256.0;
    return clamp(floor(rgb + 0.5), 0.0, 255.0);
}

// A sample deeper than 8 bits is two texels, its low byte then its high byte, its value shifted up by shift (P010).
int deepPlane(int x, int y, int shift) {
    float lo = texelFetch(Planes, ivec2(2 * x, y), 0).r;
    float hi = texelFetch(Planes, ivec2(2 * x + 1, y), 0).r;
    return (int(hi * 255.0 + 0.5) * 256 + int(lo * 255.0 + 0.5)) >> shift;
}

float deepChroma(int left, int top, int spacing, int offset, int shift, ivec2 size, vec2 at) {
    vec2 base = floor(at);
    vec2 f = at - base;
    ivec2 i = ivec2(base);
    ivec2 last = size - 1;
    int x0 = clamp(i.x, 0, last.x), x1 = clamp(i.x + 1, 0, last.x);
    int y0 = clamp(i.y, 0, last.y), y1 = clamp(i.y + 1, 0, last.y);
    float a = mix(float(deepPlane(spacing * (left + x0) + offset, top + y0, shift)),
                  float(deepPlane(spacing * (left + x1) + offset, top + y0, shift)), f.x);
    float b = mix(float(deepPlane(spacing * (left + x0) + offset, top + y1, shift)),
                  float(deepPlane(spacing * (left + x1) + offset, top + y1, shift)), f.x);
    return mix(a, b, f.y);
}

const float PQ_M1 = 0.1593017578125;
const float PQ_M2 = 78.84375;
const float PQ_C1 = 0.8359375;
const float PQ_C2 = 18.8515625;
const float PQ_C3 = 18.6875;

// PQ light scaled so 1.0 is 100 nits, the reference white the tone map works from.
vec3 pqToLight(vec3 e) {
    vec3 p = pow(clamp(e, 0.0, 1.0), vec3(1.0 / PQ_M2));
    return 100.0 * pow(max(p - PQ_C1, 0.0) / (PQ_C2 - PQ_C3 * p), vec3(1.0 / PQ_M1));
}

const float HLG_A = 0.17883277;
const float HLG_B = 0.28466892;
const float HLG_C = 0.55991073;

float hlgScene(float e) {
    return e <= 0.5 ? e * e / 3.0 : (exp((e - HLG_C) / HLG_A) + HLG_B) / 12.0;
}

// HLG's display light: the scene light with a 1.2 power on each component, 1000 nits at white.
vec3 hlgToLight(vec3 e) {
    vec3 scene = vec3(hlgScene(clamp(e.r, 0.0, 1.0)), hlgScene(clamp(e.g, 0.0, 1.0)), hlgScene(clamp(e.b, 0.0, 1.0)));
    return 10.0 * pow(scene, vec3(1.2));
}

// BT.2020 primaries to BT.709's, in linear light.
const mat3 GAMUT = mat3(
    1.660491, -0.124550, -0.018151,
   -0.587641,  1.132900, -0.100579,
   -0.072850, -0.008349,  1.118730);

float mobius(float x, float j, float peak) {
    if (x <= j) return x;
    float a = -j * j * (peak - 1.0) / (j * j - 2.0 * j + peak);
    float b = (j * j - 2.0 * j * peak + peak) / max(peak - 1.0, 1e-6);
    return (b * b + 2.0 * b * j + j * j) / (b - a) * (x + a) / (x + b);
}

// A plain 1/2.4 power, the inverse of a BT.1886 display, so the screen shows the tone-mapped light as it is.
float display(float l) {
    return pow(clamp(l, 0.0, 1.0), 1.0 / 2.4);
}

vec3 wide(ivec2 p, int bits, int transfer) {
    float unit = float(1 << (bits - 8));
    float top = float((1 << bits) - 1);
    bool full = param(18) != 0;
    float kr = float(param(16)) / 10000.0;
    float kb = float(param(17)) / 10000.0;
    int originX = param(0);
    int py = param(1) + p.y;
    int shift = param(22);
    float luma = float(deepPlane(originX + p.x, py, shift));
    ivec2 picture = ivec2(param(10), param(11));
    ivec2 chromaSize = (picture + 1) >> 1;
    vec2 at = vec2(float(p.x) * 0.5, (float(p.y) + 0.5) * 0.5 - 0.5);
    int left = originX >> 1;
    int row = param(2) + (param(1) >> 1);
    int spacing = param(20);
    float cb = deepChroma(left, row, spacing, param(21), shift, chromaSize, at);
    float cr = deepChroma(left, row, spacing, param(3), shift, chromaSize, at);
    float y = full ? luma / top : (luma - 16.0 * unit) / (219.0 * unit);
    float u = full ? (cb - 128.0 * unit) / top : (cb - 128.0 * unit) / (224.0 * unit);
    float v = full ? (cr - 128.0 * unit) / top : (cr - 128.0 * unit) / (224.0 * unit);
    float r = y + 2.0 * (1.0 - kr) * v;
    float b = y + 2.0 * (1.0 - kb) * u;
    float g = (y - kr * r - kb * b) / (1.0 - kr - kb);
    vec3 coded = vec3(r, g, b);
    if (transfer == 0) return floor(clamp(coded, 0.0, 1.0) * 255.0 + 0.5);
    vec3 light = GAMUT * (transfer == 1 ? pqToLight(coded) : hlgToLight(coded));
    float peak = float(param(19)) / 100.0;
    float sig = max(max(light.r, max(light.g, light.b)), 1e-6);
    light *= mobius(sig, 0.3, peak) / sig;
    return floor(vec3(display(light.r), display(light.g), display(light.b)) * 255.0 + 0.5);
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    int bits = param(14);
    if (bits > 8) {
        fragColor = vec4(wide(p, bits, param(15)) / 255.0, 1.0);
        return;
    }
    ivec2 picture = ivec2(param(10), param(11));
    ivec2 target = ivec2(param(12), param(13));
    if (target != picture && picture.x > 0 && picture.y > 0) {
        fragColor = vec4(scaled(p, picture, target) / 255.0, 1.0);
        return;
    }
    int originX = param(0);
    int py = param(1) + p.y;
    int cx = (originX >> 1) + (p.x >> 1);
    int cy = param(2) + (py >> 1);
    int luma = plane(originX + p.x, py);
    int spacing = param(20);
    int cb = plane(spacing * cx + param(21), cy) - 128;
    int cr = plane(spacing * cx + param(3), cy) - 128;
    int ys = param(4) * (luma - param(5)) + 128;
    int r = channel(ys + param(6) * cr);
    int g = channel(ys - param(7) * cb - param(8) * cr);
    int b = channel(ys + param(9) * cb);
    fragColor = vec4(vec3(r, g, b) / 255.0, 1.0);
}
