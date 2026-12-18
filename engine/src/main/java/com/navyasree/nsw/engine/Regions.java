package com.navyasree.nsw.engine;

/** Clean-up of label maps: majority smoothing, merging of tiny islands, and
 *  connected-component labelling. Tiny islands are what cause hundreds of
 *  extra trims on a real machine, so they are folded into their neighbours. */
public final class Regions {
    private Regions() {}

    /** Replace each label with the most common label in its 3x3 neighbourhood. */
    public static void majority(byte[] lab, boolean[] use, int w, int h, int passes) {
        int[] cnt = new int[256];
        for (int p = 0; p < passes; p++) {
            byte[] out = lab.clone();
            for (int y = 1; y < h - 1; y++)
                for (int x = 1; x < w - 1; x++) {
                    int i = y * w + x;
                    if (!use[i]) continue;
                    int best = lab[i] & 255, bc = 0;
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int j = i + dy * w + dx;
                            if (!use[j]) continue;
                            int v = lab[j] & 255;
                            int c = ++cnt[v];
                            if (c > bc) { bc = c; best = v; }
                        }
                    if (bc >= 5) out[i] = (byte) best;
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) cnt[lab[i + dy * w + dx] & 255] = 0;
                }
            System.arraycopy(out, 0, lab, 0, lab.length);
        }
    }

    /** Islands (4-connected) smaller than minPx get the most common label on their border. */
    public static void mergeSmall(byte[] lab, boolean[] use, int w, int h, int minPx) {
        int n = w * h;
        int[] comp = new int[n];
        java.util.Arrays.fill(comp, -1);
        int[] stack = new int[n];
        int[] members = new int[n];
        int[] nb = new int[256];
        int id = 0;
        for (int s = 0; s < n; s++) {
            if (!use[s] || comp[s] >= 0) continue;
            int v = lab[s];
            int sp = 0, mc = 0;
            stack[sp++] = s; comp[s] = id;
            while (sp > 0) {
                int i = stack[--sp];
                members[mc++] = i;
                int x = i % w, y = i / w;
                if (x > 0) sp = push(i - 1, v, lab, use, comp, id, stack, sp);
                if (x < w - 1) sp = push(i + 1, v, lab, use, comp, id, stack, sp);
                if (y > 0) sp = push(i - w, v, lab, use, comp, id, stack, sp);
                if (y < h - 1) sp = push(i + w, v, lab, use, comp, id, stack, sp);
            }
            if (mc < minPx) {
                java.util.Arrays.fill(nb, 0);
                int best = -1, bc = 0;
                for (int k = 0; k < mc; k++) {
                    int i = members[k], x = i % w, y = i / w;
                    int[] js = {x > 0 ? i - 1 : -1, x < w - 1 ? i + 1 : -1, y > 0 ? i - w : -1, y < h - 1 ? i + w : -1};
                    for (int j : js) {
                        if (j < 0 || !use[j] || lab[j] == v) continue;
                        int c = ++nb[lab[j] & 255];
                        if (c > bc) { bc = c; best = lab[j] & 255; }
                    }
                }
                if (best >= 0) for (int k = 0; k < mc; k++) lab[members[k]] = (byte) best;
            }
            id++;
        }
    }

    private static int push(int j, int v, byte[] lab, boolean[] use, int[] comp, int id, int[] stack, int sp) {
        if (use[j] && comp[j] < 0 && lab[j] == v) { comp[j] = id; stack[sp++] = j; }
        return sp;
    }

    /** 8-connected components of a boolean mask. Returns label array (−1 = off);
     *  stats[4*id..] = minX, minY, maxX, maxY; areas[id]. */
    public static final class Components {
        public int[] label; public int count; public int[] bbox; public int[] area;
    }

    public static Components label(boolean[] m, int w, int h) {
        int n = w * h;
        Components c = new Components();
        c.label = new int[n];
        java.util.Arrays.fill(c.label, -1);
        int[] stack = new int[n];
        int[] bbox = new int[1024 * 4];
        int[] area = new int[1024];
        int id = 0;
        for (int s = 0; s < n; s++) {
            if (!m[s] || c.label[s] >= 0) continue;
            if (id * 4 + 4 > bbox.length) { bbox = java.util.Arrays.copyOf(bbox, bbox.length * 2); area = java.util.Arrays.copyOf(area, area.length * 2); }
            int x0 = w, y0 = h, x1 = -1, y1 = -1, a = 0;
            int sp = 0; stack[sp++] = s; c.label[s] = id;
            while (sp > 0) {
                int i = stack[--sp];
                int x = i % w, y = i / w;
                a++;
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy; if (yy < 0 || yy >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx; if (xx < 0 || xx >= w) continue;
                        int j = yy * w + xx;
                        if (m[j] && c.label[j] < 0) { c.label[j] = id; stack[sp++] = j; }
                    }
                }
            }
            bbox[id * 4] = x0; bbox[id * 4 + 1] = y0; bbox[id * 4 + 2] = x1; bbox[id * 4 + 3] = y1;
            area[id] = a;
            id++;
        }
        c.count = id; c.bbox = bbox; c.area = area;
        return c;
    }

    /** Folds far-off scraps of a thread into the threads around them. Pieces of one thread
     *  closer than {@code reachPx} to each other form one cluster (the needle can hop between
     *  them without a trim); a cluster smaller than {@code minPx} cells costs a trim to reach
     *  and adds almost nothing to the picture, so each of its cells takes the nearby thread
     *  whose colour is closest to the photo there. Cells in {@code keep} (eyes, lips) and the
     *  label {@code skip} (background) are left alone. Returns the number of clusters merged. */
    public static int mergeIsolated(byte[] lbl, boolean[] keep, float[] lab, float[] pal, int kAll, int skip,
                                    int w, int h, int reachPx, int minPx) {
        return mergeIsolated(lbl, keep, lab, pal, kAll, skip, w, h, reachPx, minPx, 0, 0);
    }

    /** As above; clusters up to {@code similarPx} cells are also folded in when a thread
     *  bordering them is within {@code similarDE} (CIELAB ΔE) of their own thread, since
     *  swapping between two near-identical threads does not show but saves the trim. */
    public static int mergeIsolated(byte[] lbl, boolean[] keep, float[] lab, float[] pal, int kAll, int skip,
                                    int w, int h, int reachPx, int minPx, int similarPx, double similarDE) {
        int n = w * h, merged = 0;
        boolean[] m = new boolean[n];
        int[] cnt = new int[n];
        for (int c = 0; c < kAll; c++) {
            if (c == skip) continue;
            boolean any = false;
            for (int i = 0; i < n; i++) { m[i] = (lbl[i] & 255) == c && lbl[i] != -1; any |= m[i]; }
            if (!any) continue;
            boolean[] reach = dilateSquare(m, w, h, reachPx);
            Components cc = label(reach, w, h);
            java.util.Arrays.fill(cnt, 0, cc.count, 0);
            boolean[] protect = new boolean[cc.count];
            for (int i = 0; i < n; i++) if (m[i]) {
                int id = cc.label[i];
                cnt[id]++;
                if (keep != null && keep[i]) protect[id] = true;
            }
            boolean[] drop = new boolean[cc.count];
            boolean anyDrop = false;
            boolean[] near = null;
            if (similarPx > minPx && similarDE > 0) {
                // which clusters border a near-identical thread
                near = new boolean[cc.count];
                double t2 = similarDE * similarDE;
                boolean[] close = new boolean[kAll];
                for (int o = 0; o < kAll; o++) {
                    if (o == c || o == skip) continue;
                    double dl = pal[c * 3] - pal[o * 3], da = pal[c * 3 + 1] - pal[o * 3 + 1], db = pal[c * 3 + 2] - pal[o * 3 + 2];
                    close[o] = dl * dl + da * da + db * db <= t2;
                }
                for (int i = 0; i < n; i++) {
                    if (!m[i]) continue;
                    int id = cc.label[i];
                    if (near[id] || cnt[id] >= similarPx) continue;
                    int x = i % w, y = i / w;
                    for (int yy = Math.max(0, y - 1); yy <= Math.min(h - 1, y + 1) && !near[id]; yy++)
                        for (int xx = Math.max(0, x - 1); xx <= Math.min(w - 1, x + 1); xx++) {
                            int v = lbl[yy * w + xx];
                            if (v != -1 && close[v & 255]) { near[id] = true; break; }
                        }
                }
            }
            for (int id = 0; id < cc.count; id++) {
                if (cnt[id] == 0 || protect[id]) continue;
                if (cnt[id] < minPx || (near != null && near[id] && cnt[id] < similarPx)) { drop[id] = true; anyDrop = true; merged++; }
            }
            if (!anyDrop) continue;
            byte[] before = lbl.clone();
            for (int i = 0; i < n; i++) {
                if (!m[i] || !drop[cc.label[i]]) continue;
                int x = i % w, y = i / w, best = -1;
                double bd = Double.MAX_VALUE;
                for (int r = 1; r <= 6 && best < 0; r++)          // nearest ring that has other threads
                    for (int yy = Math.max(0, y - r); yy <= Math.min(h - 1, y + r); yy++)
                        for (int xx = Math.max(0, x - r); xx <= Math.min(w - 1, x + r); xx++) {
                            int v = before[yy * w + xx];
                            if (v == -1) continue;
                            int o = v & 255;
                            if (o == c || o == skip) continue;
                            double dl = lab[i * 3] - pal[o * 3], da = lab[i * 3 + 1] - pal[o * 3 + 1], db = lab[i * 3 + 2] - pal[o * 3 + 2];
                            double d = dl * dl + da * da + db * db;
                            if (d < bd) { bd = d; best = o; }
                        }
                if (best >= 0) lbl[i] = (byte) best;
            }
        }
        return merged;
    }

    /** Square dilation by r cells (separable running counts, linear time). */
    static boolean[] dilateSquare(boolean[] m, int w, int h, int r) {
        int n = w * h;
        int[] row = new int[n];
        for (int y = 0; y < h; y++) {
            int c = 0, o = y * w;
            for (int x = 0; x < Math.min(w, r); x++) if (m[o + x]) c++;
            for (int x = 0; x < w; x++) {
                if (x + r < w && m[o + x + r]) c++;
                if (x - r - 1 >= 0 && m[o + x - r - 1]) c--;
                row[o + x] = c;
            }
        }
        boolean[] out = new boolean[n];
        for (int x = 0; x < w; x++) {
            int c = 0;
            for (int y = 0; y < Math.min(h, r); y++) if (row[y * w + x] > 0) c++;
            for (int y = 0; y < h; y++) {
                if (y + r < h && row[(y + r) * w + x] > 0) c++;
                if (y - r - 1 >= 0 && row[(y - r - 1) * w + x] > 0) c--;
                out[y * w + x] = c > 0;
            }
        }
        return out;
    }
}
