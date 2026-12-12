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
}
