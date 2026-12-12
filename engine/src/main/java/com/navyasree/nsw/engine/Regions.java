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
}
