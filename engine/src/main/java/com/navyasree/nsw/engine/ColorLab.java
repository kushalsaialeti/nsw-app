package com.navyasree.nsw.engine;

/** sRGB <-> CIELAB (D65). Colour decisions are made in Lab because distances
 *  there match how different two threads look to the eye. */
public final class ColorLab {
    private ColorLab() {}

    private static final double[] LIN = new double[256];
    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            LIN[i] = c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
    }

    private static double f(double t) {
        return t > 216.0 / 24389 ? Math.cbrt(t) : (24389.0 / 27 * t + 16) / 116;
    }

    /** Writes L, a, b into out[off..off+2]. */
    public static void toLab(int rgb, float[] out, int off) {
        double r = LIN[(rgb >> 16) & 255], g = LIN[(rgb >> 8) & 255], b = LIN[rgb & 255];
        double x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047;
        double y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b;
        double z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883;
        double fx = f(x), fy = f(y), fz = f(z);
        out[off] = (float) (116 * fy - 16);
        out[off + 1] = (float) (500 * (fx - fy));
        out[off + 2] = (float) (200 * (fy - fz));
    }

    public static int toRgb(double L, double A, double B) {
        double fy = (L + 16) / 116, fx = fy + A / 500, fz = fy - B / 200;
        double x = inv(fx) * 0.95047, y = inv(fy), z = inv(fz) * 1.08883;
        double r = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z;
        double g = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z;
        double b = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z;
        return (gam(r) << 16) | (gam(g) << 8) | gam(b);
    }

    private static double inv(double t) {
        double t3 = t * t * t;
        return t3 > 216.0 / 24389 ? t3 : (116 * t - 16) * 27 / 24389.0;
    }

    private static int gam(double c) {
        c = c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
        return Math.max(0, Math.min(255, (int) Math.round(c * 255)));
    }
}
