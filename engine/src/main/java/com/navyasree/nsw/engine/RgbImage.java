package com.navyasree.nsw.engine;

/** Plain RGB image (0xRRGGBB per pixel) with an optional foreground mask
 *  (0 = background, 255 = subject). Android and desktop both fill this. */
public final class RgbImage {
    public final int width, height;
    public final int[] rgb;
    public byte[] mask;   // may be null

    public RgbImage(int width, int height, int[] rgb) {
        this.width = width; this.height = height; this.rgb = rgb;
    }

    public int maskAt(int x, int y) {
        return mask == null ? 255 : (mask[y * width + x] & 255);
    }

    /** Area-average resample (box filter), good for shrinking photos. */
    public RgbImage resize(int nw, int nh) {
        int[] out = new int[nw * nh];
        byte[] om = mask == null ? null : new byte[nw * nh];
        double sx = (double) width / nw, sy = (double) height / nh;
        for (int y = 0; y < nh; y++) {
            double y0 = y * sy, y1 = y0 + sy;
            int iy0 = (int) y0, iy1 = Math.min(height, (int) Math.ceil(y1));
            for (int x = 0; x < nw; x++) {
                double x0 = x * sx, x1 = x0 + sx;
                int ix0 = (int) x0, ix1 = Math.min(width, (int) Math.ceil(x1));
                double r = 0, g = 0, b = 0, m = 0, wsum = 0;
                for (int yy = iy0; yy < iy1; yy++) {
                    double wy = Math.min(yy + 1, y1) - Math.max(yy, y0);
                    if (wy <= 0) continue;
                    int row = yy * width;
                    for (int xx = ix0; xx < ix1; xx++) {
                        double wx = Math.min(xx + 1, x1) - Math.max(xx, x0);
                        if (wx <= 0) continue;
                        double w = wx * wy;
                        int p = rgb[row + xx];
                        r += ((p >> 16) & 255) * w; g += ((p >> 8) & 255) * w; b += (p & 255) * w;
                        if (mask != null) m += (mask[row + xx] & 255) * w;
                        wsum += w;
                    }
                }
                int i = y * nw + x;
                out[i] = ((int) (r / wsum + 0.5) << 16) | ((int) (g / wsum + 0.5) << 8) | (int) (b / wsum + 0.5);
                if (om != null) om[i] = (byte) (int) (m / wsum + 0.5);
            }
        }
        RgbImage res = new RgbImage(nw, nh, out);
        res.mask = om;
        return res;
    }

    public RgbImage crop(int x0, int y0, int w, int h) {
        int[] out = new int[w * h];
        byte[] om = mask == null ? null : new byte[w * h];
        for (int y = 0; y < h; y++) {
            System.arraycopy(rgb, (y0 + y) * width + x0, out, y * w, w);
            if (om != null) System.arraycopy(mask, (y0 + y) * width + x0, om, y * w, w);
        }
        RgbImage r = new RgbImage(w, h, out);
        r.mask = om;
        return r;
    }
}
