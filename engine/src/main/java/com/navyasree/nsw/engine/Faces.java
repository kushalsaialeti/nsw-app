package com.navyasree.nsw.engine;

/** Finds the face areas of a portrait (skin blobs plus the eyes, brows, lips and
 *  beard inside them) so they can be stitched with extra care: sharper, with
 *  finer tiles and shorter stitches. Works on the analysis grid, no ML needed. */
final class Faces {
    private Faces() {}

    static boolean[] detect(float[] lab, boolean[] fg, int w, int h, double cellMm) {
        int n = w * h;
        boolean[] skin = new boolean[n];
        int cnt = 0;
        for (int i = 0; i < n; i++) {
            skin[i] = fg[i] && Palette.isSkin(lab[i * 3], lab[i * 3 + 1], lab[i * 3 + 2]);
            if (skin[i]) cnt++;
        }
        if (cnt == 0) return null;
        // tidy speckles, then keep blobs at least ~15x15 mm (a face at any practical size)
        byte[] lb = new byte[n];
        for (int i = 0; i < n; i++) lb[i] = (byte) (skin[i] ? 1 : 0);
        Regions.majority(lb, fg, w, h, 2);
        for (int i = 0; i < n; i++) skin[i] = lb[i] == 1;
        Regions.Components c = Regions.label(skin, w, h);
        int minArea = (int) (225 / (cellMm * cellMm));
        boolean any = false;
        for (int i = 0; i < n; i++) {
            if (skin[i] && c.area[c.label[i]] < minArea) skin[i] = false;
            any |= skin[i];
        }
        if (!any) return null;
        // closing (dilate then erode by 4 mm) pulls eyes, brows, lips and beard into the face
        int r = Math.max(1, (int) Math.round(4.0 / cellMm));
        boolean[] closed = erode(Fill.dilate(skin, w, h, r), w, h, r);
        // small margin so the face outline itself is included
        boolean[] face = Fill.dilate(closed, w, h, Math.max(1, (int) Math.round(1.5 / cellMm)));
        for (int i = 0; i < n; i++) face[i] &= fg[i];
        return face;
    }

    /** Patterned areas (local lightness spread over ~1.5 mm above stdThr), outside faces. */
    static boolean[] texture(float[] lab, boolean[] fg, boolean[] face, int w, int h, double cellMm, double stdThr) {
        int n = w * h;
        float[] L = new float[n], L2 = new float[n];
        for (int i = 0; i < n; i++) { L[i] = lab[i * 3]; L2[i] = L[i] * L[i]; }
        int r = Math.max(1, (int) Math.round(0.75 / cellMm));
        float[] m = Filters.boxBlur(L, w, h, r), m2 = Filters.boxBlur(L2, w, h, r);
        boolean[] t = new boolean[n];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            double var = m2[i] - m[i] * m[i];
            t[i] = fg[i] && (face == null || !face[i]) && var > stdThr * stdThr;
            any |= t[i];
        }
        if (!any) return null;
        // smooth the mask: close small gaps, drop specks
        int rr = Math.max(1, (int) Math.round(1.0 / cellMm));
        t = erode(Fill.dilate(t, w, h, rr), w, h, rr);
        for (int i = 0; i < n; i++) t[i] &= fg[i] && (face == null || !face[i]);
        return t;
    }

    /** Two-sided unsharp mask (0.5 mm) inside patterned areas, limited to +-12 L. */
    static void sharpenTexture(float[] lab, boolean[] tex, int w, int h, double cellMm, double amount) {
        int n = w * h;
        float[] L = new float[n];
        for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        int r = Math.max(1, (int) Math.round(0.5 / cellMm));
        float[] b = Filters.boxBlur(Filters.boxBlur(L, w, h, r), w, h, r);
        for (int i = 0; i < n; i++) {
            if (!tex[i]) continue;
            double d = amount * (L[i] - b[i]);
            // bright flowers (jasmine): add bud texture but don't grey them down
            double lo = L[i] > 75 ? -5 : -12;
            d = Math.max(lo, Math.min(12, d));
            lab[i * 3] = (float) Math.max(0, Math.min(100, L[i] + d));
        }
    }

    static boolean[] erode(boolean[] m, int w, int h, int r) {
        boolean[] inv = new boolean[m.length];
        for (int i = 0; i < m.length; i++) inv[i] = !m[i];
        boolean[] d = Fill.dilate(inv, w, h, r);
        for (int i = 0; i < m.length; i++) d[i] = !d[i];
        return d;
    }

    /** Unsharp mask + local contrast on lightness inside the face only. */
    static void sharpen(float[] lab, boolean[] face, int w, int h, double cellMm, double amount, double localContrast, double maxLift) {
        int n = w * h;
        float[] L = new float[n];
        for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        int r1 = Math.max(1, (int) Math.round(0.75 / cellMm));
        int r2 = Math.max(2, (int) Math.round(4.0 / cellMm));
        float[] b1 = Filters.boxBlur(Filters.boxBlur(L, w, h, r1), w, h, r1);
        float[] b2 = Filters.boxBlur(Filters.boxBlur(L, w, h, r2), w, h, r2);
        for (int i = 0; i < n; i++) {
            if (!face[i]) continue;
            double delta = amount * (L[i] - b1[i]) + localContrast * (L[i] - b2[i]);
            // deepen eyes, brows and lip lines fully; brighten shine only a little, or
            // highlights on cheeks and forehead turn into white blobs in thread
            if (delta > maxLift) delta = maxLift;
            double l = L[i] + delta;
            lab[i * 3] = (float) Math.max(0, Math.min(100, l));
        }
    }

    /** Eyes, brows, nostrils, lip line and lips inside a face: cells clearly darker than the
     *  surrounding skin (over ~3 mm) or clearly redder than it, grown by ~0.5 mm. These get the
     *  finest mosaic and the shortest stitches so the expression survives in thread. */
    static boolean[] features(float[] lab, boolean[] face, int w, int h, double cellMm, double darkThr, double redThr) {
        int n = w * h;
        float[] L = new float[n], A = new float[n], m = new float[n];
        for (int i = 0; i < n; i++) { L[i] = lab[i * 3]; A[i] = lab[i * 3 + 1]; m[i] = face[i] ? 1f : 0f; }
        float[] Lm = new float[n], Am = new float[n];
        for (int i = 0; i < n; i++) { Lm[i] = L[i] * m[i]; Am[i] = A[i] * m[i]; }
        int r = Math.max(2, (int) Math.round(3.0 / cellMm));
        float[] bm = Filters.boxBlur(Filters.boxBlur(m, w, h, r), w, h, r);
        float[] bL = Filters.boxBlur(Filters.boxBlur(Lm, w, h, r), w, h, r);
        float[] bA = Filters.boxBlur(Filters.boxBlur(Am, w, h, r), w, h, r);
        // features live inside the head: away from the face outline (hair line, jaw) and not
        // down on the neck/necklace, which skin blobs often include. Per blob, keep the top
        // part, about 1.3x as tall as the blob is wide.
        boolean[] inner = erode(face, w, h, Math.max(1, (int) Math.round(1.5 / cellMm)));
        Regions.Components fc = Regions.label(face, w, h);
        int nc = fc.area.length;
        int[] x0 = new int[nc], x1 = new int[nc], y0 = new int[nc];
        java.util.Arrays.fill(x0, Integer.MAX_VALUE); java.util.Arrays.fill(y0, Integer.MAX_VALUE);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!face[i]) continue;
                int k = fc.label[i];
                if (k < 0) continue;
                x0[k] = Math.min(x0[k], x); x1[k] = Math.max(x1[k], x); y0[k] = Math.min(y0[k], y);
            }
        boolean[] f = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (!inner[i] || bm[i] < 0.05f) continue;
            int k = fc.label[i];
            if (k < 0 || i / w > y0[k] + 1.3 * (x1[k] - x0[k] + 1)) continue;
            float meanL = bL[i] / bm[i], meanA = bA[i] / bm[i];
            f[i] = L[i] < meanL - darkThr || A[i] > meanA + redThr;
        }
        // drop single specks (skin noise), then grow a little so whole features are covered
        boolean[] core = erode(Fill.dilate(f, w, h, 1), w, h, 1);
        Regions.Components c = Regions.label(core, w, h);
        int minPx = (int) Math.ceil(0.5 / (cellMm * cellMm));
        for (int i = 0; i < n; i++) if (core[i] && c.area[c.label[i]] < minPx) core[i] = false;
        boolean[] g = Fill.dilate(core, w, h, Math.max(1, (int) Math.round(0.5 / cellMm)));
        for (int i = 0; i < n; i++) g[i] &= face[i];
        return g;
    }

    /** Extra crispness for the features themselves (two-sided, small radius). */
    /** Lips and other clearly red feature parts get more saturated (embroidery loses colour). */
    static void boostLips(float[] lab, boolean[] face, boolean[] feat, int w, int h, double cellMm, double boost) {
        int n = w * h;
        float[] m = new float[n], A = new float[n];
        for (int i = 0; i < n; i++) { boolean sk = face[i] && !feat[i]; m[i] = sk ? 1f : 0f; A[i] = sk ? lab[i * 3 + 1] : 0f; }
        int r = Math.max(2, (int) Math.round(3.0 / cellMm));
        float[] bm = Filters.boxBlur(Filters.boxBlur(m, w, h, r), w, h, r);
        float[] bA = Filters.boxBlur(Filters.boxBlur(A, w, h, r), w, h, r);
        for (int i = 0; i < n; i++) {
            if (!feat[i] || bm[i] < 0.05f) continue;
            float skinA = bA[i] / bm[i];
            float extra = lab[i * 3 + 1] - skinA;
            if (extra < 4) continue;
            double t = Math.min(1, (extra - 4) / 6);           // fade in, no hard edge
            double k = 1 + (boost - 1) * t;
            lab[i * 3 + 1] = (float) Math.min(70, lab[i * 3 + 1] * k);
            lab[i * 3 + 2] = (float) (lab[i * 3 + 2] * (1 + (k - 1) * 0.5));
        }
    }

    static void sharpenFeatures(float[] lab, boolean[] feat, int w, int h, double cellMm, double amount) {
        int n = w * h;
        float[] L = new float[n];
        for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        int r = Math.max(1, (int) Math.round(0.4 / cellMm));
        float[] b = Filters.boxBlur(Filters.boxBlur(L, w, h, r), w, h, r);
        for (int i = 0; i < n; i++) {
            if (!feat[i]) continue;
            double d = amount * (L[i] - b[i]);
            d = Math.max(-12, Math.min(6, d));
            lab[i * 3] = (float) Math.max(0, Math.min(100, L[i] + d));
        }
    }

    /** Evens out the colour (not the lightness) of skin: blotchy pink/yellow speckle in a
     *  photo turns into patches of different threads once dithered. Features keep theirs. */
    static void smoothSkinColour(float[] lab, boolean[] face, boolean[] feat, int w, int h, double cellMm, double radiusMm, double shine) {
        int n = w * h;
        float[] m = new float[n], A = new float[n], B = new float[n];
        for (int i = 0; i < n; i++) {
            boolean skin = face[i] && (feat == null || !feat[i]);
            m[i] = skin ? 1f : 0f; A[i] = lab[i * 3 + 1] * m[i]; B[i] = lab[i * 3 + 2] * m[i];
        }
        int r = Math.max(1, (int) Math.round(radiusMm / cellMm));
        float[] bm = Filters.boxBlur(Filters.boxBlur(m, w, h, r), w, h, r);
        float[] bA = Filters.boxBlur(Filters.boxBlur(A, w, h, r), w, h, r);
        float[] bB = Filters.boxBlur(Filters.boxBlur(B, w, h, r), w, h, r);
        // shine: flash highlights on foreheads and cheeks become pale thread patches; keep
        // only part of how far they rise above the skin around them (~4 mm)
        float[] bL = null;
        if (shine < 1) {
            float[] Lm = new float[n];
            for (int i = 0; i < n; i++) Lm[i] = lab[i * 3] * m[i];
            int r4 = Math.max(2, (int) Math.round(4.0 / cellMm));
            float[] bm4 = Filters.boxBlur(Filters.boxBlur(m, w, h, r4), w, h, r4);
            bL = Filters.boxBlur(Filters.boxBlur(Lm, w, h, r4), w, h, r4);
            for (int i = 0; i < n; i++) bL[i] = bm4[i] > 0.05f ? bL[i] / bm4[i] : lab[i * 3];
        }
        for (int i = 0; i < n; i++) {
            if (m[i] == 0f || bm[i] < 0.2f) continue;
            float a = bA[i] / bm[i], b = bB[i] / bm[i];
            // a bindi, a tilak or a lip corner is real colour, not blotch: leave it alone
            if (Math.hypot(lab[i * 3 + 1] - a, lab[i * 3 + 2] - b) > 16) continue;
            lab[i * 3 + 1] = a;
            lab[i * 3 + 2] = b;
            if (bL != null) {
                float over = lab[i * 3] - bL[i] - 3;
                if (over > 0) lab[i * 3] -= (float) (over * (1 - shine));
            }
        }
    }
}
