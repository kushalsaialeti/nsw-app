package com.navyasree.nsw.engine;

import java.util.Arrays;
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
            boolean skin = isSkin(L, A, B);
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

    /** Picks how many threads this photo needs: the smallest count (in steps of 2) whose
     *  palette reproduces the picture within targetDeltaE on average, or where adding
     *  two more threads improves things by less than 4%. Busy, colourful photos get more
     *  threads; simple ones fewer. */
    public static int autoCount(float[] lab, boolean[] use, float[] detail, int min, int max, double targetDeltaE) {
        int n = lab.length / 3;
        // fixed 16k-pixel sample for the scoring
        int cnt = 0;
        for (int i = 0; i < n; i++) if (use == null || use[i]) cnt++;
        int step = Math.max(1, cnt / 16000);
        float[] smp = new float[(cnt / step + 1) * 3];
        float[] wt = new float[cnt / step + 1];
        int m = 0, c = 0;
        double wsum = 0;
        for (int i = 0; i < n; i++) {
            if (use != null && !use[i]) continue;
            if (c++ % step != 0) continue;
            smp[m * 3] = lab[i * 3]; smp[m * 3 + 1] = lab[i * 3 + 1]; smp[m * 3 + 2] = lab[i * 3 + 2];
            // faces and fine detail count more: that is where people judge a portrait
            wt[m] = 1f + (isSkin(smp[m * 3], smp[m * 3 + 1], smp[m * 3 + 2]) ? 2f : 0f) + (detail == null ? 0f : 2f * detail[i]);
            wsum += wt[m];
            m++;
        }
        double prev = Double.MAX_VALUE;
        boolean prevSmall = false;
        int best = max;
        for (int k = min; k <= max; k += 2) {
            float[] cen = kmeans(lab, use, detail, k, 7);
            double err = 0;
            for (int j = 0; j < m; j++) {
                double bd = Double.MAX_VALUE;
                for (int q = 0; q < cen.length / 3; q++) bd = Math.min(bd, dist(smp, j, cen, q));
                err += Math.sqrt(bd) * wt[j];
            }
            err /= Math.max(1e-9, wsum);
            if (System.getProperty("nsw.debug") != null) System.out.printf("auto colours k=%d meanDE=%.2f%n", k, err);
            // stop when good enough, or after two small gains in a row (one alone is often
            // just k-means randomness)
            boolean small = (prev - err) / prev < 0.025;
            if (err <= targetDeltaE || (small && prevSmall)) { best = small && prevSmall ? k - 2 : k; break; }
            prevSmall = small;
            prev = err;
        }
        return best;
    }

    /** Adds threads for distinct colour groups the palette misses (green leaves, gem stones):
     *  pixels further than minDeltaE from every thread, if they make up at least minShare of
     *  the picture, get up to maxAdd extra thread colours. */
    public static float[] rescue(float[] lab, boolean[] use, float[] pal, int k, int maxAdd,
                                 double minDeltaE, double minShare) {
        int n = lab.length / 3;
        boolean[] far = new boolean[n];
        int cnt = 0, tot = 0;
        double t2 = minDeltaE * minDeltaE;
        for (int i = 0; i < n; i++) {
            if (use != null && !use[i]) continue;
            tot++;
            double bd = Double.MAX_VALUE;
            for (int c = 0; c < k; c++) bd = Math.min(bd, dist(lab, i, pal, c));
            if (bd > t2) { far[i] = true; cnt++; }
        }
        if (tot == 0 || cnt < minShare * tot) return Arrays.copyOf(pal, k * 3);
        int add = Math.min(maxAdd, Math.max(1, (int) (cnt / (minShare * tot * 2))));
        float[] extra = kmeans(lab, far, null, add, 13);
        float[] out = Arrays.copyOf(pal, (k + extra.length / 3) * 3);
        System.arraycopy(extra, 0, out, k * 3, extra.length);
        if (System.getProperty("nsw.debug") != null)
        {   System.out.printf("rescue: %d far pixels (%.1f%%) -> %d extra threads%n", cnt, 100.0 * cnt / tot, extra.length / 3);
            for (int c = 0; c < extra.length / 3; c++) System.out.printf("   + L%.0f a%.0f b%.0f%n", extra[c * 3], extra[c * 3 + 1], extra[c * 3 + 2]); }
        return out;
    }

    static boolean isSkin(float L, float A, float B) {
        return L > 25 && L < 88 && A > 4 && B > 6 && B < 3.2f * A + 10 && A < 40;
    }

    static double dist(float[] a, int i, float[] b, int j) {
        double dl = a[i * 3] - b[j * 3], da = a[i * 3 + 1] - b[j * 3 + 1], db = a[i * 3 + 2] - b[j * 3 + 2];
        return dl * dl + da * da + db * db;
    }
}
