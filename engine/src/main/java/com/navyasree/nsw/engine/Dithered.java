package com.navyasree.nsw.engine;

import java.util.Arrays;

/**
 * Layer model v1.1: "dithered density layers", the way premium colour photo stitch looks.
 *
 * <ol>
 *   <li>The photo is error-diffused (serpentine Floyd–Steinberg in Lab) into the thread
 *       palette on the 0.25 mm grid, so every small area gets the right mix of threads.</li>
 *   <li>Each thread's share f is averaged over ~1 mm.</li>
 *   <li>Threads are sewn light to dark. A later layer hides part of the earlier ones, so to
 *       make thread c show exactly f_c, its density is d_c = f_c / (f_1 + ... + f_c):
 *       the lightest thread present is sewn solid, darker ones progressively thinner.</li>
 *   <li>Density is produced by thinning fill rows with ordered dithering.</li>
 * </ol>
 */
final class Dithered {
    private Dithered() {}

    /** Patterned areas (set by the engine): dithered on the fine tile grid like faces. */
    static boolean[] texture;

    private static final double[] ANGLES = {45, 135, 0, 90, 22.5, 112.5, 67.5, 157.5, 30, 120, 60, 150};

    static Engine.Result stitch(RgbImage g, float[] lab, boolean[] fg, boolean[] face, float[] pal, int kFg, int bgIdx,
                                boolean bgThread, int gw, int gh, Settings s, Engine.Progress p) {
        int n = gw * gh;
        int kAll = kFg + (bgThread ? 1 : 0);
        p.update("Mixing thread colours", 25);
        byte[] lbl;
        int tile = (int) Math.round(s.tileMm / s.cellMm);
        if (tile >= 2) {
            // mosaic: dither on a tile grid so each tile is one thread; where the photo has
            // fine detail (eyes, lips, jewellery, edges) use tiles half that size
            byte[] coarse = tileDither(lab, fg, pal, kFg, gw, gh, tile, s);
            int fine = Math.max(1, (int) Math.round(Math.min(s.tileMm / 2, face != null ? s.faceTileMm : 99) / s.cellMm));
            if (s.adaptiveTiles && fine < tile) {
                byte[] fineL = tileDither(lab, fg, pal, kFg, gw, gh, fine, s);
                float[] L = new float[n];
                for (int i = 0; i < n; i++) L[i] = lab[i * 3];
                float[] edge = Filters.edgeStrength(L, gw, gh);
                lbl = coarse;
                int tw = (gw + tile - 1) / tile, th = (gh + tile - 1) / tile;
                for (int ty = 0; ty < th; ty++)
                    for (int tx = 0; tx < tw; tx++) {
                        float mx = 0;
                        for (int y = ty * tile; y < Math.min(gh, ty * tile + tile); y++)
                            for (int x = tx * tile; x < Math.min(gw, tx * tile + tile); x++) mx = Math.max(mx, edge[y * gw + x]);
                        boolean inFace = false;
                        if (texture != null)
                            for (int y = ty * tile; y < Math.min(gh, ty * tile + tile) && !inFace; y++)
                                for (int x = tx * tile; x < Math.min(gw, tx * tile + tile); x++) if (texture[y * gw + x]) { inFace = true; break; }
                        if (face != null)
                            for (int y = ty * tile; y < Math.min(gh, ty * tile + tile) && !inFace; y++)
                                for (int x = tx * tile; x < Math.min(gw, tx * tile + tile); x++) if (face[y * gw + x]) { inFace = true; break; }
                        if (mx < (float) s.detailEdge && !inFace) continue;
                        for (int y = ty * tile; y < Math.min(gh, ty * tile + tile); y++)
                            for (int x = tx * tile; x < Math.min(gw, tx * tile + tile); x++) lbl[y * gw + x] = fineL[y * gw + x];
                    }
            } else lbl = coarse;
        } else {
            lbl = diffuse(lab, fg, pal, kFg, gw, gh, (float) s.ditherNoise, s.ditherCandidates);
        }
        for (int i = 0; i < n; i++) if (!fg[i]) lbl[i] = (byte) (bgThread ? bgIdx : -1);

        // light -> dark, background first
        Integer[] order = new Integer[kAll];
        for (int c = 0; c < kAll; c++) order[c] = c;
        Arrays.sort(order, (x, y) -> {
            if (x == bgIdx) return -1;
            if (y == bgIdx) return 1;
            return Float.compare(pal[y * 3], pal[x * 3]);
        });

        int mixR = Math.max(1, (int) Math.round(s.mixMm / s.cellMm / 2));
        int minPx = (int) Math.max(1, s.minRegionMm2 / (s.cellMm * s.cellMm));
        float[] cum = new float[n];          // f_1 + ... + f_c so far
        final double covExp = s.rowSpacingMm / s.threadWidthMm;
        float[] total = new float[n];        // all threads' shares (1 inside the design)
        for (int i = 0; i < n; i++) total[i] = lbl[i] == -1 ? 0f : 1f;
        total = Filters.boxBlur(Filters.boxBlur(total, gw, gh, mixR), gw, gh, mixR);

        Pattern pat = new Pattern();
        Emitter em = new Emitter(pat, s);
        em.face = face;
        double cell = s.cellMm;
        int stop = 0;
        for (int oi = 0; oi < kAll; oi++) {
            int c = order[oi];
            p.update("Stitching colour " + (oi + 1) + " of " + kAll, 30 + 65 * oi / kAll);
            float[] f = new float[n];
            boolean any = false;
            for (int i = 0; i < n; i++) if ((lbl[i] & 255) == c) { f[i] = 1f; any = true; }
            if (!any) continue;
            float[] fb1 = Filters.boxBlur(f, gw, gh, mixR);
            float[] fb2 = Filters.boxBlur(fb1, gw, gh, mixR);
            // faces: tiles are tiny, so a lighter blend keeps most of each tile solid
            // (partial-density rows are what show as stripes on foreheads)
            if (face != null && s.faceMixPasses == 1) {
                for (int i = 0; i < n; i++) fb2[i] = face[i] ? fb1[i] : fb2[i];
            }
            f = fb2;
            float[] d = new float[n];
            boolean[] dom = new boolean[n];
            boolean[] hide = new boolean[n];
            boolean[] later = new boolean[n];
            for (int i = 0; i < n; i++) {
                cum[i] += f[i];
                float want = cum[i] > 1e-4f ? Math.min(1f, f[i] / cum[i]) : 0f;
                // thread is wider than the row spacing, so a share p of the rows covers more
                // than p of the area: invert coverage = 1 - (1 - p)^(width / spacing)
                d[i] = want >= 1f ? 1f : (float) (1 - Math.pow(1 - want, covExp));
                dom[i] = d[i] > 0.06f;
                // hidden travel: own area, or where later (darker) threads will cover most of it
                later[i] = (total[i] - cum[i]) > (float) s.hiddenUnderLater;
                hide[i] = d[i] > (float) s.travelCoverage || later[i];
            }
            em.setHiddenArea(Fill.dilate(hide, gw, gh, s.travelDilate), later, gw, gh, cell);
            boolean[] own = new boolean[n];
            for (int i = 0; i < n; i++) own[i] = d[i] >= (float) s.faceTravelOwn;
            em.ownStrong = own;
            int rgb = ColorLab.toRgb(pal[c * 3], pal[c * 3 + 1], pal[c * 3 + 2]);
            stop++;
            pat.threads.add(new Pattern.Thread(rgb, String.format("%03d", stop),
                    c == bgIdx ? "Background" : String.format("#%06X", rgb)));
            if (stop > 1) em.colorChange();
            int tr0 = em.trims, j0 = em.jumps, v0 = em.travels;
            Fill.face = face;
            Fill.fill(em, dom, d, gw, gh, cell, ANGLES[oi % ANGLES.length], s.rowSpacingMm, s, oi * 0.37,
                    Math.max(1, minPx / Math.max(1, s.topIslandFactor)));
            if (System.getProperty("nsw.debug") != null)
                System.out.printf("stop %2d L=%5.1f rgb=%06X trims=%d jumps=%d travels=%d%n", stop, pal[c * 3], rgb,
                        em.trims - tr0, em.jumps - j0, em.travels - v0);
        }
        em.finish();
        pat.name = "design";
        Engine.Result r = new Engine.Result();
        r.pattern = Pattern.centred(pat);
        r.gridW = gw; r.gridH = gh; r.cellMm = cell;
        r.target = new int[n];
        for (int i = 0; i < n; i++) r.target[i] = fg[i] ? ColorLab.toRgb(lab[i * 3], lab[i * 3 + 1], lab[i * 3 + 2])
                : (bgThread ? s.backgroundRgb : 0xFFFFFF);
        r.colorsUsed = stop;
        return r;
    }

    /** Average the photo over tile x tile cells, dither those, and paint the result back. */
    static byte[] tileDither(float[] lab, boolean[] fg, float[] pal, int k, int gw, int gh, int tile, Settings s) {
        int tw = (gw + tile - 1) / tile, th = (gh + tile - 1) / tile;
        float[] tl = new float[tw * th * 3];
        boolean[] tfg = new boolean[tw * th];
        int[] tc = new int[tw * th];
        for (int y = 0; y < gh; y++)
            for (int x = 0; x < gw; x++) {
                int i = y * gw + x;
                if (!fg[i]) continue;
                int t = (y / tile) * tw + x / tile;
                tl[t * 3] += lab[i * 3]; tl[t * 3 + 1] += lab[i * 3 + 1]; tl[t * 3 + 2] += lab[i * 3 + 2]; tc[t]++;
            }
        for (int t = 0; t < tw * th; t++)
            if (tc[t] > 0) { tl[t * 3] /= tc[t]; tl[t * 3 + 1] /= tc[t]; tl[t * 3 + 2] /= tc[t]; tfg[t] = true; }
        byte[] tlab = diffuse(tl, tfg, pal, k, tw, th, (float) s.ditherNoise, s.ditherCandidates);
        byte[] out = new byte[gw * gh];
        for (int y = 0; y < gh; y++)
            for (int x = 0; x < gw; x++) out[y * gw + x] = tlab[(y / tile) * tw + x / tile];
        return out;
    }

    /** Serpentine Floyd–Steinberg error diffusion in Lab, foreground pixels only. */
    static byte[] diffuse(float[] lab, boolean[] fg, float[] pal, int k, int w, int h, float noise, int cand) {
        float[] cd = new float[Math.max(1, cand)];
        int[] ci = new int[Math.max(1, cand)];
        java.util.Random rnd = new java.util.Random(11);
        int n = w * h;
        float[] e = new float[n * 3];
        byte[] out = new byte[n];
        for (int y = 0; y < h; y++) {
            boolean ltr = (y & 1) == 0;
            for (int xi = 0; xi < w; xi++) {
                int x = ltr ? xi : w - 1 - xi;
                int i = y * w + x;
                if (!fg[i]) continue;
                float nz = noise > 0 ? (float) (rnd.nextGaussian() * noise) : 0f;
                float L = lab[i * 3] + e[i * 3] + nz, A = lab[i * 3 + 1] + e[i * 3 + 1], B = lab[i * 3 + 2] + e[i * 3 + 2];
                // candidates: the threads nearest the pixel's true colour, so dithering mixes
                // neighbouring tones instead of sprinkling far-off colours (pink dots on skin)
                int nc = Math.min(cand, k);
                for (int q = 0; q < nc; q++) { cd[q] = Float.MAX_VALUE; ci[q] = -1; }
                for (int c = 0; c < k; c++) {
                    float dl = lab[i * 3] - pal[c * 3], da = lab[i * 3 + 1] - pal[c * 3 + 1], db = lab[i * 3 + 2] - pal[c * 3 + 2];
                    float dd = dl * dl + da * da + db * db;
                    if (dd < cd[nc - 1]) {
                        int pos = nc - 1;
                        while (pos > 0 && cd[pos - 1] > dd) { cd[pos] = cd[pos - 1]; ci[pos] = ci[pos - 1]; pos--; }
                        cd[pos] = dd; ci[pos] = c;
                    }
                }
                int best = ci[0]; float bd = Float.MAX_VALUE;
                for (int q = 0; q < nc; q++) {
                    int c = ci[q];
                    if (c < 0) continue;
                    float dl = L - pal[c * 3], da = A - pal[c * 3 + 1], db = B - pal[c * 3 + 2];
                    float dd = dl * dl + da * da + db * db;
                    if (dd < bd) { bd = dd; best = c; }
                }
                out[i] = (byte) best;
                // clamp the error so it cannot run away into streaks
                float el = clamp(L - nz - pal[best * 3]), ea = clamp(A - pal[best * 3 + 1]), eb = clamp(B - pal[best * 3 + 2]);
                int dx = ltr ? 1 : -1;
                spread(e, fg, w, h, x + dx, y, el, ea, eb, 7f / 16);
                spread(e, fg, w, h, x - dx, y + 1, el, ea, eb, 3f / 16);
                spread(e, fg, w, h, x, y + 1, el, ea, eb, 5f / 16);
                spread(e, fg, w, h, x + dx, y + 1, el, ea, eb, 1f / 16);
            }
        }
        return out;
    }

    private static float clamp(float v) { return v > 25 ? 25 : (v < -25 ? -25 : v); }

    private static void spread(float[] e, boolean[] fg, int w, int h, int x, int y, float el, float ea, float eb, float f) {
        if (x < 0 || x >= w || y >= h) return;
        int j = y * w + x;
        if (!fg[j]) return;
        e[j * 3] += el * f; e[j * 3 + 1] += ea * f; e[j * 3 + 2] += eb * f;
    }
}
