package com.navyasree.nsw.engine;

/** Snaps a coarse person mask (phone segmentation models run at ~256 px) to
 *  the real edges of the photo with a guided filter, then removes stray
 *  blobs and fills small holes. */
public final class MaskRefine {
    private MaskRefine() {}

    /** He et al. guided filter: guide I and input p in 0..1, radius r, regulariser eps. */
    public static float[] guided(float[] I, float[] p, int w, int h, int r, float eps) {
        int n = w * h;
        float[] Ip = new float[n], II = new float[n];
        for (int i = 0; i < n; i++) { Ip[i] = I[i] * p[i]; II[i] = I[i] * I[i]; }
        float[] mI = Filters.boxBlur(I, w, h, r), mp = Filters.boxBlur(p, w, h, r);
        float[] mIp = Filters.boxBlur(Ip, w, h, r), mII = Filters.boxBlur(II, w, h, r);
        float[] a = new float[n], b = new float[n];
        for (int i = 0; i < n; i++) {
            float cov = mIp[i] - mI[i] * mp[i], var = mII[i] - mI[i] * mI[i];
            a[i] = cov / (var + eps);
            b[i] = mp[i] - a[i] * mI[i];
        }
        float[] ma = Filters.boxBlur(a, w, h, r), mb = Filters.boxBlur(b, w, h, r);
        float[] q = new float[n];
        for (int i = 0; i < n; i++) q[i] = Math.max(0f, Math.min(1f, ma[i] * I[i] + mb[i]));
        return q;
    }

    /** Near the mask edge, pixels whose colour clearly belongs to the background (and to
     *  nothing in the sure-person area) are moved to the background. This removes the
     *  wall or curtain patches that segmentation models often leave around heads. */
    static void colourCheck(boolean[] fg, float[] p, float[] lab, int w, int h, double cellMm) {
        int n = w * h;
        int band = Math.max(2, (int) Math.round(10.0 / cellMm));     // 10 mm band
        boolean[] bgm = new boolean[n];
        for (int i = 0; i < n; i++) bgm[i] = !fg[i];
        boolean[] nearBg = Fill.dilate(bgm, w, h, band);
        boolean[] core = new boolean[n], sureBg = new boolean[n];
        for (int i = 0; i < n; i++) { core[i] = fg[i] && !nearBg[i]; sureBg[i] = !fg[i] && p[i] < 0.15f; }
        int coreN = 0, bgN = 0;
        for (int i = 0; i < n; i++) { if (core[i]) coreN++; if (sureBg[i]) bgN++; }
        if (coreN < 500 || bgN < 500) return;
        float[] cf = Palette.kmeans(lab, core, null, 12, 3);
        float[] cb = Palette.kmeans(lab, sureBg, null, 6, 5);
        int changed = 0;
        for (int i = 0; i < n; i++) {
            if (!fg[i] || core[i] || !nearBg[i]) continue;
            double df = Double.MAX_VALUE, db = Double.MAX_VALUE;
            for (int c = 0; c < cf.length / 3; c++) df = Math.min(df, Palette.dist(lab, i, cf, c));
            for (int c = 0; c < cb.length / 3; c++) db = Math.min(db, Palette.dist(lab, i, cb, c));
            // squared distances: background must be clearly closer (ratio 0.5 in ΔE) and close in absolute terms
            if (db < 0.25 * df && db < 100) { fg[i] = false; changed++; }
        }
        if (changed == 0) return;
        // tidy: a couple of majority passes on the changed band
        for (int pass = 0; pass < 2; pass++) {
            boolean[] o = fg.clone();
            for (int y = 1; y < h - 1; y++)
                for (int x = 1; x < w - 1; x++) {
                    int i = y * w + x;
                    if (!nearBg[i] || core[i]) continue;
                    int c = 0;
                    for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) if (fg[i + dy * w + dx]) c++;
                    o[i] = c >= 5;
                }
            System.arraycopy(o, 0, fg, 0, n);
        }
    }

    /** Refines mask (0..255) in place on the grid, using lightness L (0..100) and chroma as guide. */
    public static boolean[] refine(byte[] mask, float[] lab, int w, int h, double cellMm) {
        int n = w * h;
        float[] p = new float[n], I = new float[n];
        for (int i = 0; i < n; i++) {
            p[i] = (mask[i] & 255) / 255f;
            // guide: lightness plus a bit of colour so a dark suit on a dark wall still separates
            float c = (float) Math.sqrt(lab[i * 3 + 1] * lab[i * 3 + 1] + lab[i * 3 + 2] * lab[i * 3 + 2]);
            I[i] = Math.min(1f, (lab[i * 3] + 0.4f * c) / 110f);
        }
        int r1 = Math.max(2, (int) Math.round(6.0 / cellMm));     // ~6 mm: coarse correction
        int r2 = Math.max(1, (int) Math.round(1.5 / cellMm));     // ~1.5 mm: fine edges
        float[] q = guided(I, p, w, h, r1, 0.004f);
        q = guided(I, q, w, h, r2, 0.002f);
        boolean[] fg = new boolean[n];
        for (int i = 0; i < n; i++) fg[i] = q[i] >= 0.5f;
        colourCheck(fg, p, lab, w, h, cellMm);
        // keep only sizeable person blobs, fill small holes
        int minBlob = (int) (n * 0.01);
        Regions.Components c = Regions.label(fg, w, h);
        for (int i = 0; i < n; i++) if (fg[i] && c.area[c.label[i]] < minBlob) fg[i] = false;
        boolean[] bg = new boolean[n];
        for (int i = 0; i < n; i++) bg[i] = !fg[i];
        Regions.Components cb = Regions.label(bg, w, h);
        int maxHole = (int) Math.round(25.0 / (cellMm * cellMm));  // holes < 25 mm² are filled
        for (int i = 0; i < n; i++) if (bg[i] && cb.area[cb.label[i]] < maxHole) fg[i] = true;
        return fg;
    }
}
