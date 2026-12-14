package com.nachtraben.soundstage.client.render;

// Which way a face's texture runs seen from outside, as a vanilla cube's: U to the right, V down a side, south on top.
final class FaceUv {
    private FaceUv() {
    }

    static boolean uRunsLeft(float nx, float ny, float nz, float dx, float dy, float dz) {
        if (isHorizontal(nx, ny, nz)) return dx < 0f;
        return dx * nz - dz * nx < 0f;
    }

    static boolean vRunsUp(float nx, float ny, float nz, float dx, float dy, float dz) {
        if (isHorizontal(nx, ny, nz)) return (ny > 0f ? dz : -dz) < 0f;
        return dy > 0f;
    }

    private static boolean isHorizontal(float nx, float ny, float nz) {
        return Math.abs(ny) > Math.max(Math.abs(nx), Math.abs(nz));
    }
}
