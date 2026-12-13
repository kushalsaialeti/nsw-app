package com.navyasree.nsw.engine;

/** Draws the design as real thread: every stitch is a rounded strand with a
 *  soft highlight along its middle and a darker edge, so the preview looks
 *  like the sewn piece rather than a flat picture. Pure Java, no Android. */
public final class Preview {
    public final int width, height;
    public final int[] rgb;

    private Preview(int w, int h, int bg) {
        width = w; height = h; rgb = new int[w * h];
        java.util.Arrays.fill(rgb, bg);
    }

    /** @param onlyStop draw just this colour stop (0-based), or -1 for all */
    public static Preview render(Pattern p, double pxPerMm, int onlyStop, int bgRgb) {
        double[] e = p.extents();
        double pad = 2;
        int w = (int) Math.ceil((e[2] - e[0] + 2 * pad) * pxPerMm);
        int h = (int) Math.ceil((e[3] - e[1] + 2 * pad) * pxPerMm);
        Preview pv = new Preview(Math.max(1, w), Math.max(1, h), bgRgb);
        double ox = -e[0] + pad, oy = -e[1] + pad;
        double halfW = Math.max(0.7, 0.21 * pxPerMm);   // thread ~0.42 mm wide
        int stop = 0;
        int col = p.threads.isEmpty() ? 0x333333 : p.threads.get(0).rgb;
        boolean prevStitch = false;
        double px = 0, py = 0;
        for (int i = 0; i < p.size(); i++) {
            byte c = p.cmd(i);
            if (c == Pattern.COLOR_CHANGE) {
                stop++;
                col = stop < p.threads.size() ? p.threads.get(stop).rgb : col;
                prevStitch = false;
                continue;
            }
            if (c == Pattern.TRIM || c == Pattern.END) { prevStitch = false; continue; }
            double x = (p.x(i) + ox) * pxPerMm, y = (p.y(i) + oy) * pxPerMm;
            if (c == Pattern.STITCH && prevStitch && (onlyStop < 0 || onlyStop == stop))
                pv.strand(px, py, x, y, halfW, col);
            prevStitch = c == Pattern.STITCH || c == Pattern.JUMP;
            px = x; py = y;
        }
        return pv;
    }

    private void strand(double x0, double y0, double x1, double y1, double hw, int col) {
        double dx = x1 - x0, dy = y1 - y0, len2 = dx * dx + dy * dy;
        if (len2 < 1e-6) return;
        int minX = (int) Math.max(0, Math.floor(Math.min(x0, x1) - hw - 1));
        int maxX = (int) Math.min(width - 1, Math.ceil(Math.max(x0, x1) + hw + 1));
        int minY = (int) Math.max(0, Math.floor(Math.min(y0, y1) - hw - 1));
        int maxY = (int) Math.min(height - 1, Math.ceil(Math.max(y0, y1) + hw + 1));
        int cr = (col >> 16) & 255, cg = (col >> 8) & 255, cb = col & 255;
        // strands only a pixel or two wide: shading across them (bright middle, dark edges)
        // beats against the pixel grid and paints false stripes (moire) over whole areas,
        // strongest where rows run level or upright. Draw such strands flat.
        double relief = Math.max(0, Math.min(1, (hw - 1.2) / 1.5));
        // light comes from the upper left: strands facing it are a bit brighter
        double len = Math.sqrt(len2);
        double facing = 0.92 + 0.08 * Math.abs((dx - dy) / (len * 1.4142));
        for (int yy = minY; yy <= maxY; yy++) {
            for (int xx = minX; xx <= maxX; xx++) {
                double qx = xx + 0.5 - x0, qy = yy + 0.5 - y0;
                double t = (qx * dx + qy * dy) / len2;
                t = t < 0 ? 0 : (t > 1 ? 1 : t);
                double ex = qx - t * dx, ey = qy - t * dy;
                double d = Math.sqrt(ex * ex + ey * ey);
                double a = hw + 0.5 - d;
                if (a <= 0) continue;
                if (a > 1) a = 1;
                // shading across the strand: bright centre, dark edges, darker strand ends
                double across = Math.min(1, d / hw);
                double along = Math.min(t, 1 - t) * len;
                // calibrated so that a solid fill averages to the thread's own colour
                double full = 1.10 * (1.12 - 0.42 * across * across) * (along < hw ? 0.85 + 0.15 * along / hw : 1);
                // flat strands: facing (0.92..1) is centred on 1 so light threads keep their own colour
                double shade = relief * facing * full + (1 - relief) * (facing + 0.04);
                double hi = relief * (12 * (1 - across) - 4);
                int r = clamp(cr * shade + hi), g = clamp(cg * shade + hi), b = clamp(cb * shade + hi);
                int i = yy * width + xx;
                int o = rgb[i];
                int or = (o >> 16) & 255, og = (o >> 8) & 255, ob = o & 255;
                r = (int) (or + (r - or) * a); g = (int) (og + (g - og) * a); b = (int) (ob + (b - ob) * a);
                rgb[i] = (r << 16) | (g << 8) | b;
            }
        }
    }

    private static int clamp(double v) { return v < 0 ? 0 : (v > 255 ? 255 : (int) v); }
}
