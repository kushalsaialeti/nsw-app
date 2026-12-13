package com.navyasree.nsw.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Tatami-style fill of one colour layer.
 *
 *  <p>With a coverage map the rows are thinned by ordered dithering, so a thread
 *  sewn at 40% coverage lets 60% of the thread underneath show through.
 *
 *  <p>Path planning: runs (row pieces) are linked into <em>chains</em> that walk
 *  down the region row by row, back and forth, like a person sewing a column.
 *  Chains are then sewn nearest-first using a spatial index. This keeps the
 *  needle moving in short hops, so very few jumps and trims are needed. */
final class Fill {
    private Fill() {}

    private static final int[] BAYER8 = {0, 4, 2, 6, 1, 5, 3, 7};

    /** Face area (grid) for the layer being sewn; runs inside get shorter stitches. Set by the caller. */
    static boolean[] face;
    static boolean[] features;
    static int faceW;
    static double faceCell;

    static final class Run {
        final int row; final double v; double u0, u1;
        Run(int row, double v, double u0, double u1) { this.row = row; this.v = v; this.u0 = u0; this.u1 = u1; }
    }

    /** Planned stitch runs of one layer (one angle), ready to be checked and sewn. */
    static final class Plan {
        final List<List<Run>> regions = new ArrayList<>();
        double ca, sa, seed, spacing; boolean top;
    }

    static void fill(Emitter em, boolean[] mask, float[] cov, int gw, int gh, double cell,
                     double angleDeg, double spacing, Settings s, double seed, int minPx) {
        sew(em, plan(mask, cov, gw, gh, cell, angleDeg, spacing, s, seed, minPx), s);
    }

    static Plan plan(boolean[] mask, float[] cov, int gw, int gh, double cell,
                     double angleDeg, double spacing, Settings s, double seed, int minPx) {
        Plan plan = new Plan();
        boolean top = cov != null;
        faceW = gw; faceCell = cell;
        // join nearby islands of the same layer into one region (gaps < ~1 mm)
        boolean[] joined = dilate(mask, gw, gh, top ? 4 : 2);
        Regions.Components comps = Regions.label(joined, gw, gh);
        int[] area = new int[comps.count];
        for (int i = 0; i < mask.length; i++) if (mask[i]) area[comps.label[i]]++;
        double a = Math.toRadians(angleDeg);
        double ca = Math.cos(a), sa = Math.sin(a);
        double step = cell * 0.5;
        double minRun = top ? s.minRunMm : 0.3;
        plan.ca = ca; plan.sa = sa; plan.seed = seed; plan.top = top; plan.spacing = spacing;
        List<List<Run>> regions = plan.regions;
        for (int id = 0; id < comps.count; id++) {
            if (area[id] < (top ? minPx * s.topIslandFactor : minPx)) continue;
            int x0 = comps.bbox[id * 4], y0 = comps.bbox[id * 4 + 1];
            int x1 = comps.bbox[id * 4 + 2] + 1, y1 = comps.bbox[id * 4 + 3] + 1;
            double vmin = Double.MAX_VALUE, vmax = -Double.MAX_VALUE, umin = Double.MAX_VALUE, umax = -Double.MAX_VALUE;
            for (int k = 0; k < 4; k++) {
                double x = ((k & 1) == 0 ? x0 : x1) * cell, y = ((k & 2) == 0 ? y0 : y1) * cell;
                double u = x * ca + y * sa, v = -x * sa + y * ca;
                vmin = Math.min(vmin, v); vmax = Math.max(vmax, v);
                umin = Math.min(umin, u); umax = Math.max(umax, u);
            }
            List<Run> runs = new ArrayList<>();
            int k0 = (int) Math.ceil(vmin / spacing), k1 = (int) Math.floor(vmax / spacing);
            for (int k = k0; k <= k1; k++) {
                double v = k * spacing;
                float thr = top ? (BAYER8[Math.floorMod(k, 8)] + 0.5f) / 8f : 0f;
                double runStart = Double.NaN;
                for (double u = umin; u <= umax + step; u += step) {
                    boolean in = false;
                    if (u <= umax) {
                        double x = u * ca - v * sa, y = u * sa + v * ca;
                        int gx = (int) (x / cell), gy = (int) (y / cell);
                        if (gx >= x0 && gx < x1 && gy >= y0 && gy < y1) {
                            int i = gy * gw + gx;
                            float t = thr;
                            if (top && s.ditherSegMm > 0) {
                                // vary the threshold along the row in stitch-long segments
                                // (interleaved-gradient noise) -> irregular mosaic, no stripes
                                long j = (long) Math.floor((u + seed * 7.3) / s.ditherSegMm);
                                double h = 0.06711056 * k + 0.00583715 * j * 17.0;
                                h = h - Math.floor(h);
                                t = (float) ((52.9829189 * h) - Math.floor(52.9829189 * h));
                                t = 0.03f + 0.94f * t;
                            }
                            in = mask[i] && comps.label[i] == id && (!top || cov[i] > t);
                        }
                    }
                    if (in && Double.isNaN(runStart)) runStart = u;
                    else if (!in && !Double.isNaN(runStart)) {
                        double ue = u - step;
                        double mr = minRun, rs = runStart, re = ue;
                        if (top && s.runInsetMm > 0) { rs += s.runInsetMm; re -= s.runInsetMm; }
                        if (face != null && top) {
                            double um = (runStart + ue) / 2, fx = um * ca - v * sa, fy = um * sa + v * ca;
                            int fgx = (int) (fx / cell), fgy = (int) (fy / cell);
                            if (fgx >= 0 && fgy >= 0 && fgx < gw && fgy < gh && face[fgy * gw + fgx]) {
                                mr = features != null && features[fgy * gw + fgx] ? s.featureMinRunMm : s.faceMinRunMm;
                                // pull the ends in so the thread's width does not spill over the
                                // neighbouring tiles (short runs on faces would otherwise darken them)
                                rs = runStart + s.faceInsetMm; re = ue - s.faceInsetMm;
                            }
                        }
                        if (re - rs >= mr) runs.add(new Run(k, v, rs, re));
                        runStart = Double.NaN;
                    }
                }
            }
            if (!runs.isEmpty()) regions.add(runs);
        }
        return plan;
    }

    /** Sew a plan: chains region by region, all chains nearest-first. */
    static void sew(Emitter em, Plan plan, Settings s) {
        List<Run[]> chains = new ArrayList<>();
        int maxRowGap = plan.top ? 9 : 2;
        for (List<Run> runs : plan.regions) buildChains(runs, maxRowGap, s.connectMm, chains);
        em.setRows(plan.ca, plan.sa, plan.spacing);
        sewChains(em, chains, plan.ca, plan.sa, s, plan.seed);
    }

    /** Lengthens run ends that stop just short of an uncovered cell (closes hairline seams
     *  between neighbouring colours without adding any new runs, so no extra trims). */
    static int extendIntoHoles(Plan plan, boolean[] covered, boolean[] inDesign, int gw, int gh, double cell, double maxExt) {
        int ext = 0;
        double step = cell;
        for (List<Run> runs : plan.regions)
            for (Run r : runs) {
                for (int side = 0; side < 2; side++) {
                    double grown = 0;
                    while (grown + step <= maxExt + 1e-9) {
                        double u = side == 0 ? r.u1 + step * 0.75 : r.u0 - step * 0.75;
                        double x = u * plan.ca - r.v * plan.sa, y = u * plan.sa + r.v * plan.ca;
                        int gx = (int) (x / cell), gy = (int) (y / cell);
                        if (gx < 0 || gy < 0 || gx >= gw || gy >= gh) break;
                        int i = gy * gw + gx;
                        if (covered[i] || !inDesign[i]) break;
                        if (side == 0) r.u1 += step; else r.u0 -= step;
                        covered[i] = true; grown += step; ext++;
                    }
                }
            }
        return ext;
    }

    /** Marks grid cells covered by the plan's thread (runs drawn ~thread width wide). */
    static void markCoverage(Plan plan, boolean[] covered, int gw, int gh, double cell, double halfWidth) {
        double step = cell * 0.5;
        for (List<Run> runs : plan.regions)
            for (Run r : runs) {
                for (double u = r.u0 - halfWidth; u <= r.u1 + halfWidth + 1e-9; u += step) {
                    for (double t = -halfWidth; t <= halfWidth + 1e-9; t += step) {
                        double v = r.v + t;
                        double x = u * plan.ca - v * plan.sa, y = u * plan.sa + v * plan.ca;
                        int gx = (int) (x / cell), gy = (int) (y / cell);
                        if (gx >= 0 && gy >= 0 && gx < gw && gy < gh) covered[gy * gw + gx] = true;
                    }
                }
            }
    }

    /** Link runs into back-and-forth columns. */
    private static void buildChains(List<Run> runs, int maxRowGap, double tol, List<Run[]> out) {
        int n = runs.size();
        int minRow = runs.get(0).row, maxRow = runs.get(n - 1).row;
        int rows = maxRow - minRow + 1;
        int[] rowStart = new int[rows + 1];
        for (Run r : runs) rowStart[r.row - minRow + 1]++;
        for (int i = 0; i < rows; i++) rowStart[i + 1] += rowStart[i];
        boolean[] used = new boolean[n];
        List<Run> chain = new ArrayList<>();
        for (int s0 = 0; s0 < n; s0++) {
            if (used[s0]) continue;
            chain.clear();
            int cur = s0; used[cur] = true; chain.add(runs.get(cur));
            while (true) {
                Run c = runs.get(cur);
                int best = -1; double bestOv = -Double.MAX_VALUE;
                for (int row = c.row + 1; row <= c.row + maxRowGap && row <= maxRow; row++) {
                    int ri = row - minRow;
                    for (int j = rowStart[ri]; j < rowStart[ri + 1]; j++) {
                        if (used[j]) continue;
                        Run r = runs.get(j);
                        double ov = Math.min(c.u1, r.u1) - Math.max(c.u0, r.u0);
                        if (ov > -tol && ov > bestOv) { bestOv = ov; best = j; }
                    }
                    if (best >= 0) break;
                }
                if (best < 0) break;
                used[best] = true; chain.add(runs.get(best)); cur = best;
            }
            out.add(chain.toArray(new Run[0]));
        }
    }

    /** Sew chains nearest-first; each chain may be sewn from either end. */
    private static void sewChains(Emitter em, List<Run[]> chains, double ca, double sa, Settings s, double seed) {
        int n = chains.size();
        if (n == 0) return;
        // endpoints in mm: start of first run (forward), and the far end of the last run
        double[] ex = new double[n * 2], ey = new double[n * 2];
        for (int i = 0; i < n; i++) {
            Run[] c = chains.get(i);
            Run f = c[0], l = c[c.length - 1];
            boolean lastForward = (c.length % 2) == 1;      // run k sewn forward if k even
            xy(f.u0, f.v, ca, sa, ex, ey, i * 2);
            xy(lastForward ? l.u1 : l.u0, l.v, ca, sa, ex, ey, i * 2 + 1);
        }
        SpatialIndex idx = new SpatialIndex(ex, ey, 6.0);
        boolean[] done = new boolean[n];
        double px = em.hasPos() ? em.x() : ex[0], py = em.hasPos() ? em.y() : ey[0];
        int[] cand = new int[12];
        for (int k = 0; k < n; k++) {
            // prefer the nearest chain we can reach without a trim (short hop or hidden travel).
            // Chains are sewn top row first where possible: rows sewn in the other direction
            // lap over their neighbours the other way, and where two such chains meet the
            // seam shows as a long line across the fill. Reverse only when it saves a jump.
            int cn = idx.kNearest(px, py, cand, s.maxTravelMm);
            int e = -1;
            for (int pass = 0; pass < 2 && e < 0; pass++) {
                for (int q = 0; q < cn && e < 0; q++)
                    if ((cand[q] & 1) == pass && (!em.hasPos() || em.canTravel(px, py, ex[cand[q]], ey[cand[q]]))) e = cand[q];
                // no straight hidden move: try hidden detours to the few nearest chains
                for (int q = 0, tried = 0; q < cn && tried < 4 && e < 0; q++)
                    if ((cand[q] & 1) == pass) { tried++; if (em.canReach(px, py, ex[cand[q]], ey[cand[q]])) e = cand[q]; }
            }
            if (e < 0) {
                // a jump either way: start the nearest chain at its top
                for (int q = 0; q < cn && e < 0; q++) if ((cand[q] & 1) == 0) e = cand[q];
                if (e < 0) e = cn > 0 ? cand[0] : idx.nearest(px, py);
            }
            int ci = e / 2;
            boolean reverse = (e & 1) == 1;
            done[ci] = true;
            idx.remove(ci * 2); idx.remove(ci * 2 + 1);
            sewChain(em, chains.get(ci), reverse, ca, sa, s, seed);
            px = em.x(); py = em.y();
        }
    }

    private static void sewChain(Emitter em, Run[] c, boolean reverse, double ca, double sa, Settings s, double seed) {
        int m = c.length;
        for (int q = 0; q < m; q++) {
            int k = reverse ? m - 1 - q : q;
            Run r = c[k];
            double L = s.stitchMm;
            if (face != null) {
                double um = (r.u0 + r.u1) / 2, fx = um * ca - r.v * sa, fy = um * sa + r.v * ca;
                int fgx = (int) (fx / faceCell), fgy = (int) (fy / faceCell);
                if (fgx >= 0 && fgy >= 0 && fgx < faceW && fgy * faceW + fgx < face.length && face[fgy * faceW + fgx])
                    L = features != null && features[fgy * faceW + fgx] ? s.featureStitchMm : s.faceStitchMm;
            }
            boolean forward = (k % 2 == 0) != reverse;
            double a = forward ? r.u0 : r.u1, b = forward ? r.u1 : r.u0;
            emit(em, a, r.v, ca, sa, true);
            double phase = (Math.floorMod(r.row, 3) / 3.0 + seed) * L;
            double lo = Math.min(a, b), hi = Math.max(a, b);
            long k0 = (long) Math.ceil((lo - phase) / L), k1 = (long) Math.floor((hi - phase) / L);
            double edge = Math.max(s.minStitchMm, L * 0.25);
            if (forward) {
                for (long j = k0; j <= k1; j++) {
                    double u = phase + j * L;
                    if (u - lo >= edge && hi - u >= edge) emit(em, u, r.v, ca, sa, false);
                }
            } else {
                for (long j = k1; j >= k0; j--) {
                    double u = phase + j * L;
                    if (u - lo >= edge && hi - u >= edge) emit(em, u, r.v, ca, sa, false);
                }
            }
            emit(em, b, r.v, ca, sa, false);
        }
    }

    private static void xy(double u, double v, double ca, double sa, double[] ox, double[] oy, int i) {
        ox[i] = u * ca - v * sa; oy[i] = u * sa + v * ca;
    }

    private static void emit(Emitter em, double u, double v, double ca, double sa, boolean move) {
        double x = u * ca - v * sa, y = u * sa + v * ca;
        if (move) em.moveTo(x, y); else em.stitchTo(x, y);
    }

    static boolean[] dilate(boolean[] m, int w, int h, int r) {
        if (r <= 0) return m;
        boolean[] t = new boolean[m.length], o = new boolean[m.length];
        for (int y = 0; y < h; y++) {
            int last = -1_000_000;
            for (int x = 0; x < w; x++) { if (m[y * w + x]) last = x; t[y * w + x] = x - last <= r; }
            last = 1_000_000;
            for (int x = w - 1; x >= 0; x--) { if (m[y * w + x]) last = x; if (last - x <= r) t[y * w + x] = true; }
        }
        for (int x = 0; x < w; x++) {
            int last = -1_000_000;
            for (int y = 0; y < h; y++) { if (t[y * w + x]) last = y; o[y * w + x] = y - last <= r; }
            last = 1_000_000;
            for (int y = h - 1; y >= 0; y--) { if (t[y * w + x]) last = y; if (last - y <= r) o[y * w + x] = true; }
        }
        return o;
    }

    /** Uniform-grid index of points for repeated nearest-neighbour queries with removal. */
    static final class SpatialIndex {
        final double[] x, y; final double cs; final int gw, gh; final double ox, oy;
        final int[][] cells; final int[] cellCount; final boolean[] alive; int aliveCount;

        SpatialIndex(double[] x, double[] y, double cs) {
            this.x = x; this.y = y; this.cs = cs;
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (int i = 0; i < x.length; i++) {
                minX = Math.min(minX, x[i]); minY = Math.min(minY, y[i]); maxX = Math.max(maxX, x[i]); maxY = Math.max(maxY, y[i]);
            }
            ox = minX; oy = minY;
            gw = (int) ((maxX - minX) / cs) + 1; gh = (int) ((maxY - minY) / cs) + 1;
            cells = new int[gw * gh][];
            cellCount = new int[gw * gh];
            alive = new boolean[x.length];
            Arrays.fill(alive, true); aliveCount = x.length;
            for (int i = 0; i < x.length; i++) {
                int c = cell(x[i], y[i]);
                if (cells[c] == null) cells[c] = new int[4];
                if (cellCount[c] == cells[c].length) cells[c] = Arrays.copyOf(cells[c], cells[c].length * 2);
                cells[c][cellCount[c]++] = i;
            }
        }

        int cell(double px, double py) {
            int cx = Math.max(0, Math.min(gw - 1, (int) ((px - ox) / cs)));
            int cy = Math.max(0, Math.min(gh - 1, (int) ((py - oy) / cs)));
            return cy * gw + cx;
        }

        void remove(int i) { if (alive[i]) { alive[i] = false; aliveCount--; } }

        /** Up to out.length nearest live points within maxD, closest first. Returns count. */
        int kNearest(double px, double py, int[] out, double maxD) {
            int k = out.length, cnt = 0;
            double[] dd = new double[k];
            int cx = Math.max(0, Math.min(gw - 1, (int) ((px - ox) / cs)));
            int cy = Math.max(0, Math.min(gh - 1, (int) ((py - oy) / cs)));
            int maxR = (int) Math.ceil(maxD / cs) + 1;
            for (int r = 0; r <= maxR; r++) {
                if (cnt == k && (r - 1) * cs > Math.sqrt(dd[k - 1])) break;
                for (int yy = cy - r; yy <= cy + r; yy++) {
                    if (yy < 0 || yy >= gh) continue;
                    for (int xx = cx - r; xx <= cx + r; xx++) {
                        if (xx < 0 || xx >= gw) continue;
                        if (Math.max(Math.abs(xx - cx), Math.abs(yy - cy)) != r) continue;
                        int c = yy * gw + xx;
                        for (int m = 0; m < cellCount[c]; m++) {
                            int i = cells[c][m];
                            if (!alive[i]) continue;
                            double d = (x[i] - px) * (x[i] - px) + (y[i] - py) * (y[i] - py);
                            if (d > maxD * maxD) continue;
                            if (cnt < k) { cnt++; }
                            else if (d >= dd[k - 1]) continue;
                            int pos = cnt - 1;
                            while (pos > 0 && dd[pos - 1] > d) { dd[pos] = dd[pos - 1]; out[pos] = out[pos - 1]; pos--; }
                            dd[pos] = d; out[pos] = i;
                        }
                    }
                }
            }
            return cnt;
        }

        int nearest(double px, double py) {
            int cx = Math.max(0, Math.min(gw - 1, (int) ((px - ox) / cs)));
            int cy = Math.max(0, Math.min(gh - 1, (int) ((py - oy) / cs)));
            int best = -1; double bd = Double.MAX_VALUE;
            int maxR = Math.max(gw, gh);
            for (int r = 0; r <= maxR; r++) {
                // once a hit is closer than the ring's inner edge, we are done
                if (best >= 0 && (r - 1) * cs > Math.sqrt(bd)) break;
                for (int yy = cy - r; yy <= cy + r; yy++) {
                    if (yy < 0 || yy >= gh) continue;
                    for (int xx = cx - r; xx <= cx + r; xx++) {
                        if (xx < 0 || xx >= gw) continue;
                        if (Math.max(Math.abs(xx - cx), Math.abs(yy - cy)) != r) continue;
                        int c = yy * gw + xx;
                        for (int k = 0; k < cellCount[c]; k++) {
                            int i = cells[c][k];
                            if (!alive[i]) continue;
                            double d = (x[i] - px) * (x[i] - px) + (y[i] - py) * (y[i] - py);
                            if (d < bd) { bd = d; best = i; }
                        }
                    }
                }
            }
            return best;
        }
    }
}
