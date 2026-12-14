#version 330

uniform sampler2D Base;
uniform sampler2D Params;

layout(location = 0) out vec4 fragColor;

int param(int i) {
    vec4 t = texelFetch(Params, ivec2(i & 63, i >> 6), 0);
    return int(t.r * 255.0 + 0.5) * 256 + int(t.g * 255.0 + 0.5);
}

void main() {
    ivec2 size = textureSize(Base, 0);
    ivec2 p = ivec2(gl_FragCoord.xy);
    float wx[9];
    float wy[9];
    for (int i = 0; i < 9; i++) {
        wx[i] = 0.0;
        wy[i] = 0.0;
    }
    for (int k = -2; k <= 2; k++) {
        for (int j = -2; j <= 2; j++) {
            int sx = clamp(clamp(p.x + k, 0, size.x - 1) + j, 0, size.x - 1);
            int sy = clamp(clamp(p.y + k, 0, size.y - 1) + j, 0, size.y - 1);
            wx[sx - p.x + 4] += 1.0;
            wy[sy - p.y + 4] += 1.0;
        }
    }
    vec3 sum = vec3(0.0);
    for (int j = 0; j < 9; j++) {
        if (wy[j] == 0.0) continue;
        vec3 row = vec3(0.0);
        for (int i = 0; i < 9; i++) {
            if (wx[i] == 0.0) continue;
            row += wx[i] * floor(texelFetch(Base, ivec2(p.x + i - 4, p.y + j - 4), 0).rgb * 255.0 + 0.5);
        }
        sum += wy[j] * row;
    }
    float strength = float(param(69)) / 10000.0;
    fragColor = vec4(min(floor(sum / 625.0 * strength + 0.0001), vec3(255.0)) / 255.0, 1.0);
}
