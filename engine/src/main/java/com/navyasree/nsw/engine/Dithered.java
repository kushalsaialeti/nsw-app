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
    static boolean[] features;
    /** Thread kept for lips and bindis only (-1: none). */
    static int featureOnly = -1;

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
                // facial features: finest tiles of all
                if (features != null) {
                    int ft = Math.max(1, (int) Math.round(s.featureTileMm / s.cellMm));
                    if (ft < fine) {
                        byte[] ff = tileDither(lab, fg, pal, kFg, gw, gh, ft, s);
                        for (int i = 0; i < n; i++) if (features[i]) lbl[i] = ff[i];
                    }
                }
            } else lbl = coarse;
        } else {
            lbl = diffuse(lab, fg, pal, kFg, gw, gh, (float) s.ditherNoise, s.ditherCandidates);
        }
        if (featureOnly >= 0) {
            // the lip thread stays on lips and bindis: elsewhere (a reddish ear, a cheek) use
            // the nearest other thread
            for (int i = 0; i < n; i++) {
                if ((lbl[i] & 255) != featureOnly || (features != null && features[i])) continue;
                int best = -1; double bd = Double.MAX_VALUE;
                for (int c = 0; c < kFg; c++) {
                    if (c == featureOnly) continue;
                    double dl = lab[i * 3] - pal[c * 3], da = lab[i * 3 + 1] - pal[c * 3 + 1], db = lab[i * 3 + 2] - pal[c * 3 + 2];
                    double dd = dl * dl + da * da + db * db;
                    if (dd < bd) { bd = dd; best = c; }
                }
                lbl[i] = (byte) best;
            }
        }
        for (int i = 0; i < n; i++) if (!fg[i]) lbl[i] = (byte) (bgThread ? bgIdx : -1);
        if (s.isolatedMm2 > 0) {
            // far-off scraps of a thread each cost a trim on the machine: fold them into the
            // threads around them (pieces within half the trim distance count as one group)
            int reach = (int) Math.round(s.trimMm / 2 / s.cellMm);
            int minIso = (int) Math.ceil(s.isolatedMm2 / (s.cellMm * s.cellMm));
            int simIso = (int) Math.ceil(s.isolatedSimilarMm2 / (s.cellMm * s.cellMm));
            int merged = Regions.mergeIsolated(lbl, features, lab, pal, kAll, bgIdx, gw, gh, reach, minIso,
                    simIso, s.isolatedSimilarDE);
            if (System.getProperty("nsw.debug") != null) System.out.printf("isolated scraps merged: %d%n", merged);
        }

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
        Fill.face = face;
        int layerMinPx = Math.max(1, minPx / Math.max(1, s.topIslandFactor));

        // ---- phase A: plan every layer and record what its thread covers ----
        Fill.Plan[] plans = new Fill.Plan[kAll];
        boolean[] covered = s.fillGaps ? new boolean[n] : null;
        float[] cumA = new float[n];
        for (int oi = 0; oi < kAll; oi++) {
            int c = order[oi];
            p.update("Planning colour " + (oi + 1) + " of " + kAll, 30 + 30 * oi / kAll);
            Layer L = layer(c, lbl, face, cumA, total, covExp, gw, gh, mixR, s);
            if (L == null) continue;
            plans[oi] = Fill.plan(L.dom, L.d, gw, gh, cell, ANGLES[oi % ANGLES.length], s.rowSpacingMm, s, oi * 0.37, layerMinPx);
            commit(L, plans[oi], cumA, gw, gh, cell, mixR, s);
            if (covered != null) Fill.markCoverage(plans[oi], covered, gw, gh, cell, s.threadWidthMm * s.coverageWidth);
        }
        // ---- gaps: first lengthen runs into neighbouring uncovered cells (no new runs) ----
        boolean[] hole = null;
        if (covered != null) {
            boolean[] inDesign = new boolean[n];
            for (int i = 0; i < n; i++) inDesign[i] = lbl[i] != -1;
            int ext = 0;
            for (int oi = kAll - 1; oi >= 0; oi--)      // darker threads first: they sit on top
                if (plans[oi] != null) ext += Fill.extendIntoHoles(plans[oi], covered, inDesign, gw, gh, cell, s.gapExtendMm);
            if (System.getProperty("nsw.debug") != null) System.out.printf("run ends extended: %d cells%n", ext);
            hole = new boolean[n];
            int holes = 0, design = 0;
            for (int i = 0; i < n; i++) {
                if (lbl[i] == -1) continue;
                design++;
                if (!covered[i]) { hole[i] = true; holes++; }
            }
            // only real holes (>= ~1 mm²) get patch stitches; specks are closed by the extension
            Regions.Components hc = Regions.label(hole, gw, gh);
            int minHole = (int) Math.ceil(1.0 / (cell * cell));
            for (int i = 0; i < n; i++) if (hole[i] && hc.area[hc.label[i]] < minHole) hole[i] = false;
            if (System.getProperty("nsw.debug") != null)
                System.out.printf("gaps before patching: %.2f%% of design cells%n", 100.0 * holes / Math.max(1, design));
        }

        // ---- phase B: sew each layer, then its patches ----
        for (int oi = 0; oi < kAll; oi++) {
            int c = order[oi];
            p.update("Stitching colour " + (oi + 1) + " of " + kAll, 60 + 35 * oi / kAll);
            Layer L = layer(c, lbl, face, cum, total, covExp, gw, gh, mixR, s);
            if (L == null) continue;
            commit(L, plans[oi], cum, gw, gh, cell, mixR, s);
            em.setHiddenArea(Fill.dilate(L.hide, gw, gh, s.travelDilate), L.later, gw, gh, cell);
            em.ownStrong = L.own;
            int rgb = ColorLab.toRgb(pal[c * 3], pal[c * 3 + 1], pal[c * 3 + 2]);
            stop++;
            pat.threads.add(new Pattern.Thread(rgb, String.format("%03d", stop),
                    c == bgIdx ? "Background" : String.format("#%06X", rgb)));
            if (stop > 1) em.colorChange();
            int tr0 = em.trims, j0 = em.jumps, v0 = em.travels;
            Fill.sew(em, plans[oi], s);
            if (hole != null) {
                boolean[] pm = new boolean[n];
                boolean anyP = false;
                for (int i = 0; i < n; i++) if (hole[i] && (lbl[i] & 255) == c) { pm[i] = true; anyP = true; }
                if (anyP) {
                    pm = Fill.dilate(pm, gw, gh, 1);
                    for (int i = 0; i < n; i++) pm[i] &= lbl[i] != -1;
                    Fill.Plan patch = Fill.plan(pm, null, gw, gh, cell, ANGLES[oi % ANGLES.length], s.rowSpacingMm, s, oi * 0.37 + 0.5, 1);
                    Fill.sew(em, patch, s);
                }
            }
            if (System.getProperty("nsw.debug") != null)
                System.out.printf("stop %2d L=%5.1f rgb=%06X trims=%d jumps=%d travels=%d%n", stop, pal[c * 3], rgb,
                        em.trims - tr0, em.jumps - j0, em.travels - v0);
        }
        em.finish();
        pat.name = "design";
        Engine.Result r = new Engine.Result();
        r.pattern = Pattern.centred(pat, s.minStitchMm);
        r.gridW = gw; r.gridH = gh; r.cellMm = cell;
        r.target = new int[n];
        for (int i = 0; i < n; i++) r.target[i] = fg[i] ? ColorLab.toRgb(lab[i * 3], lab[i * 3 + 1], lab[i * 3 + 2])
                : (bgThread ? s.backgroundRgb : 0xFFFFFF);
        r.colorsUsed = stop;
        return r;
    }

    static final class Layer { float[] f, d; boolean[] dom, hide, later, own; }

    /** Density and travel maps of one thread layer; advances cum (shares of lighter threads). */
    static Layer layer(int c, byte[] lbl, boolean[] face, float[] cum, float[] total, double covExp,
                       int gw, int gh, int mixR, Settings s) {
        int n = gw * gh;
        float[] f = new float[n];
        boolean any = false;
        for (int i = 0; i < n; i++) if ((lbl[i] & 255) == c) { f[i] = 1f; any = true; }
        if (!any) return null;
        float[] fb1 = Filters.boxBlur(f, gw, gh, mixR);
        float[] fb2 = Filters.boxBlur(fb1, gw, gh, mixR);
        if (face != null && s.faceMixPasses == 1) for (int i = 0; i < n; i++) fb2[i] = face[i] ? fb1[i] : fb2[i];
        else if (face != null && s.faceMixPasses == 0) for (int i = 0; i < n; i++) fb2[i] = face[i] ? f[i] : fb2[i];
        if (features != null && s.featureMixPasses < 2) {
            float[] src = s.featureMixPasses == 0 ? f : fb1;
            for (int i = 0; i < n; i++) if (features[i]) fb2[i] = src[i];
        }
        f = fb2;
        Layer L = new Layer();
        L.f = f;
        L.d = new float[n]; L.dom = new boolean[n]; L.hide = new boolean[n]; L.later = new boolean[n]; L.own = new boolean[n];
        for (int i = 0; i < n; i++) {
            float cm = cum[i] + f[i];       // cum holds what the lighter threads really cover
            float want = cm > 1e-4f ? Math.min(1f, f[i] / cm) : 0f;
            // thread is wider than the row spacing, so a share p of the rows covers more
            // than p of the area: invert coverage = 1 - (1 - p)^(width / spacing)
            L.d[i] = want >= 1f ? 1f : (float) (1 - Math.pow(1 - want, covExp));
            // in unblended features a thread wider than its tile spills onto its neighbours,
            // so sew them a little thinner
            if (features != null && features[i] && s.featureMixPasses < 2) L.d[i] *= (float) s.featureDensity;
            L.dom[i] = L.d[i] > 0.06f;
            // hidden travel: own area, or where later (darker) threads will cover most of it
            L.later[i] = (total[i] - cm) > (float) s.hiddenUnderLater;
            L.hide[i] = L.d[i] > (float) s.travelCoverage || L.later[i];
            L.own[i] = L.d[i] >= (float) s.faceTravelOwn;
        }
        return L;
    }

    /**
     * Adds the share this layer really covers to cum. Runs too short to sew (tiny mosaic tiles
     * on faces) and areas below the minimum density are dropped by the planner; if their share
     * were still counted, the darker threads on top would be sewn thinner than needed and bare
     * fabric would show through in rows (pale stripes across foreheads and cheeks).
     */
    static void commit(Layer L, Fill.Plan plan, float[] cum, int gw, int gh, double cell, int mixR, Settings s) {
        int n = gw * gh;
        boolean[] rows = new boolean[n];
        if (plan != null) Fill.markCoverage(plan, rows, gw, gh, cell, s.rowSpacingMm * 0.5);
        float[] r = new float[n];
        for (int i = 0; i < n; i++) r[i] = rows[i] ? 1f : 0f;
        r = Filters.boxBlur(Filters.boxBlur(r, gw, gh, mixR), gw, gh, mixR);
        for (int i = 0; i < n; i++) {
            float f = L.f[i];
            if (f <= 0f) continue;
            float d = L.d[i];
            float k = d > 1e-3f ? Math.min(1f, r[i] / d) : 0f;
            cum[i] += f * k;
        }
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
