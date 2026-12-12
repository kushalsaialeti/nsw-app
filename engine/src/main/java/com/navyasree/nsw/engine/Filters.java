package com.navyasree.nsw.engine;

/** Small, allocation-light image filters on float planes. */
public final class Filters {
    private Filters() {}

    /** Box blur with radius r (separable, edge-clamped). */
    public static float[] boxBlur(float[] src, int w, int h, int r) {
        float[] tmp = new float[w * h], out = new float[w * h];
        float inv = 1f / (2 * r + 1);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            float acc = 0;
            for (int k = -r; k <= r; k++) acc += src[row + clamp(k, w)];
            for (int x = 0; x < w; x++) {
                tmp[row + x] = acc * inv;
                acc += src[row + clamp(x + r + 1, w)] - src[row + clamp(x - r, w)];
            }
        }
        for (int x = 0; x < w; x++) {
            float acc = 0;
            for (int k = -r; k <= r; k++) acc += tmp[clamp(k, h) * w + x];
            for (int y = 0; y < h; y++) {
                out[y * w + x] = acc * inv;
                acc += tmp[clamp(y + r + 1, h) * w + x] - tmp[clamp(y - r, h) * w + x];
            }
        }
        return out;
    }

    private static int clamp(int v, int n) { return v < 0 ? 0 : (v >= n ? n - 1 : v); }

    /** Sobel gradient magnitude, scaled to 0..1 (used to protect fine details). */
    public static float[] edgeStrength(float[] L, int w, int h) {
        float[] e = new float[w * h];
        float max = 1e-3f;
        for (int y = 1; y < h - 1; y++)
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                float gx = (L[i - w + 1] + 2 * L[i + 1] + L[i + w + 1]) - (L[i - w - 1] + 2 * L[i - 1] + L[i + w - 1]);
                float gy = (L[i + w - 1] + 2 * L[i + w] + L[i + w + 1]) - (L[i - w - 1] + 2 * L[i - w] + L[i - w + 1]);
                float m = (float) Math.sqrt(gx * gx + gy * gy);
                e[i] = m;
                if (m > max) max = m;
            }
        float scale = 1f / (max * 0.35f);
        for (int i = 0; i < e.length; i++) e[i] = Math.min(1f, e[i] * scale);
        return e;
    }
}
