package com.navyasree.nsw.engine;

/** Plain RGB image (0xRRGGBB per pixel) with an optional foreground mask
 *  (0 = background, 255 = subject). Android and desktop both fill this. */
public final class RgbImage {
    public final int width, height;
    public final int[] rgb;
    public byte[] mask;   // may be null
    /** The mask came from the picture's own transparency (an exact cut-out), not from a
     *  segmentation model: use it as it is instead of snapping it to photo edges. */
    public boolean exactMask;

    /**
     * Picture from ARGB pixels (Android {@code getPixels}, Java {@code getRGB}). If the picture
     * has a transparent background (a cut-out PNG or WebP), the transparency becomes the mask
     * and the colours are laid over white: under transparent pixels phones keep black or
     * leftover colours that must never be stitched.
     */
    public static RgbImage fromArgb(int w, int h, int[] argb) {
        int n = w * h, clear = 0;
        for (int i = 0; i < n; i++) if ((argb[i] >>> 24) < 16) clear++;
        int[] rgb = new int[n];
        // a real cut-out: at least 2% fully transparent
        if (clear < n / 50) {
            for (int i = 0; i < n; i++) rgb[i] = argb[i] & 0xFFFFFF;
            return new RgbImage(w, h, rgb);
        }
        byte[] m = new byte[n];
        for (int i = 0; i < n; i++) {
            int a = argb[i] >>> 24, p = argb[i];
            int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            r = (r * a + 255 * (255 - a) + 127) / 255;
            g = (g * a + 255 * (255 - a) + 127) / 255;
            b = (b * a + 255 * (255 - a) + 127) / 255;
            rgb[i] = (r << 16) | (g << 8) | b;
            m[i] = (byte) a;
        }
        RgbImage img = new RgbImage(w, h, rgb);
        img.mask = m;
        img.exactMask = true;
        return img;
    }

    public RgbImage(int width, int height, int[] rgb) {
        this.width = width; this.height = height; this.rgb = rgb;
    }

    public int maskAt(int x, int y) {
        return mask == null ? 255 : (mask[y * width + x] & 255);
    }

    /** Area-average resample (box filter) for shrinking; smooth (bilinear) interpolation
     *  when the picture has to be enlarged, so a small photo does not turn into blocks. */
    public RgbImage resize(int nw, int nh) {
        if (nw > width || nh > height) return upscale(nw, nh);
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
        res.exactMask = exactMask;
        return res;
    }

    private RgbImage upscale(int nw, int nh) {
        int[] out = new int[nw * nh];
        byte[] om = mask == null ? null : new byte[nw * nh];
        double sx = (double) width / nw, sy = (double) height / nh;
        for (int y = 0; y < nh; y++) {
            double fy = Math.max(0, Math.min(height - 1, (y + 0.5) * sy - 0.5));
            int y0 = (int) fy, y1 = Math.min(height - 1, y0 + 1);
            double ty = fy - y0;
            for (int x = 0; x < nw; x++) {
                double fx = Math.max(0, Math.min(width - 1, (x + 0.5) * sx - 0.5));
                int x0 = (int) fx, x1 = Math.min(width - 1, x0 + 1);
                double tx = fx - x0;
                double w00 = (1 - tx) * (1 - ty), w10 = tx * (1 - ty), w01 = (1 - tx) * ty, w11 = tx * ty;
                int a = rgb[y0 * width + x0], b = rgb[y0 * width + x1], c = rgb[y1 * width + x0], d = rgb[y1 * width + x1];
                int r = (int) (((a >> 16) & 255) * w00 + ((b >> 16) & 255) * w10 + ((c >> 16) & 255) * w01 + ((d >> 16) & 255) * w11 + 0.5);
                int g = (int) (((a >> 8) & 255) * w00 + ((b >> 8) & 255) * w10 + ((c >> 8) & 255) * w01 + ((d >> 8) & 255) * w11 + 0.5);
                int bl = (int) ((a & 255) * w00 + (b & 255) * w10 + (c & 255) * w01 + (d & 255) * w11 + 0.5);
                int i = y * nw + x;
                out[i] = (r << 16) | (g << 8) | bl;
                if (om != null) {
                    double m = (mask[y0 * width + x0] & 255) * w00 + (mask[y0 * width + x1] & 255) * w10
                            + (mask[y1 * width + x0] & 255) * w01 + (mask[y1 * width + x1] & 255) * w11;
                    om[i] = (byte) (int) (m + 0.5);
                }
            }
        }
        RgbImage res = new RgbImage(nw, nh, out);
        res.mask = om;
        res.exactMask = exactMask;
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
        r.exactMask = exactMask;
        return r;
    }
}
