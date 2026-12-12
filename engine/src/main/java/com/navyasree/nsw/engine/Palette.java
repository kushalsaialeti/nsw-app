package com.navyasree.nsw.engine;

import java.util.Random;

/** Picks thread colours with k-means++ in Lab space. Pixels are weighted so
 *  that small but important details (eyes, lips, jewellery) still get a
 *  colour of their own instead of being swallowed by big flat areas. */
public final class Palette {
    private Palette() {}

    /**
     * @param lab   pixel Lab values, 3 floats per pixel
     * @param use   which pixels take part (null = all)
     * @param detail per-pixel weight boost (edge strength 0..1), may be null
     * @param k     number of colours wanted
     * @return k centres, 3 floats each
     */
    public static float[] kmeans(float[] lab, boolean[] use, float[] detail, int k, long seed) {
        int n = lab.length / 3;
        // sample up to 60k pixels for speed (phones!)
        int cnt = 0;
        for (int i = 0; i < n; i++) if (use == null || use[i]) cnt++;
        int step = Math.max(1, cnt / 60000);
        int m = 0;
        float[] s = new float[(cnt / step + 1) * 3];
        float[] w = new float[cnt / step + 1];
        int c = 0;
        for (int i = 0; i < n; i++) {
            if (use != null && !use[i]) continue;
            if (c++ % step != 0) continue;
            s[m * 3] = lab[i * 3]; s[m * 3 + 1] = lab[i * 3 + 1]; s[m * 3 + 2] = lab[i * 3 + 2];
            float L = lab[i * 3], A = lab[i * 3 + 1], B = lab[i * 3 + 2];
            boolean skin = L > 25 && L < 88 && A > 4 && B > 6 && B < 3.2f * A + 10 && A < 40;
            w[m] = 1f + (detail == null ? 0f : 3f * detail[i]) + (skin ? 1.5f : 0f);
            m++;
        }
        if (m == 0) return new float[k * 3];
        k = Math.min(k, m);
        Random rnd = new Random(seed);
        float[] cen = new float[k * 3];
        // k-means++ seeding
        int first = rnd.nextInt(m);
        System.arraycopy(s, first * 3, cen, 0, 3);
        double[] d = new double[m];
        for (int j = 0; j < m; j++) d[j] = dist(s, j, cen, 0);
        for (int ci = 1; ci < k; ci++) {
            double tot = 0;
            for (int j = 0; j < m; j++) tot += d[j] * w[j];
            double r = rnd.nextDouble() * tot;
            int pick = m - 1;
            for (int j = 0; j < m; j++) { r -= d[j] * w[j]; if (r <= 0) { pick = j; break; } }
            System.arraycopy(s, pick * 3, cen, ci * 3, 3);
            for (int j = 0; j < m; j++) d[j] = Math.min(d[j], dist(s, j, cen, ci));
        }
        int[] asg = new int[m];
        for (int it = 0; it < 25; it++) {
            double[] acc = new double[k * 4];
            boolean changed = false;
            for (int j = 0; j < m; j++) {
                int best = 0; double bd = Double.MAX_VALUE;
                for (int ci = 0; ci < k; ci++) {
                    double dd = dist(s, j, cen, ci);
                    if (dd < bd) { bd = dd; best = ci; }
                }
                if (asg[j] != best) { asg[j] = best; changed = true; }
                acc[best * 4] += s[j * 3] * w[j]; acc[best * 4 + 1] += s[j * 3 + 1] * w[j];
                acc[best * 4 + 2] += s[j * 3 + 2] * w[j]; acc[best * 4 + 3] += w[j];
            }
            for (int ci = 0; ci < k; ci++) {
                if (acc[ci * 4 + 3] > 0) {
                    cen[ci * 3] = (float) (acc[ci * 4] / acc[ci * 4 + 3]);
                    cen[ci * 3 + 1] = (float) (acc[ci * 4 + 1] / acc[ci * 4 + 3]);
                    cen[ci * 3 + 2] = (float) (acc[ci * 4 + 2] / acc[ci * 4 + 3]);
                } else {   // empty cluster: re-seed on a random sample
                    System.arraycopy(s, rnd.nextInt(m) * 3, cen, ci * 3, 3);
                }
            }
            if (!changed && it > 2) break;
        }
        return cen;
    }

    static double dist(float[] a, int i, float[] b, int j) {
        double dl = a[i * 3] - b[j * 3], da = a[i * 3 + 1] - b[j * 3 + 1], db = a[i * 3 + 2] - b[j * 3 + 2];
        return dl * dl + da * da + db * db;
    }
}
