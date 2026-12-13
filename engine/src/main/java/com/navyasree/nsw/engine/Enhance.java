package com.navyasree.nsw.engine;

/** One-tap photo enhancement before stitching: stretch lightness to the full
 *  range (1st..99th percentile of the subject), lift the midtones a little so
 *  faces read well in thread, add vibrance to clothes and jewellery, and tone skin
 *  down toward soft peach (thread makes skin look more orange than a photo). Tuned
 *  against a Wilcom photo-stitch of the same picture. */
final class Enhance {
    private Enhance() {}

    static void apply(float[] lab, byte[] mask, int n, Settings s) {
        int[] hist = new int[1001];
        int cnt = 0;
        for (int i = 0; i < n; i++) {
            if (mask != null && (mask[i] & 255) < 128) continue;
            int b = (int) Math.max(0, Math.min(1000, lab[i * 3] * 10));
            hist[b]++; cnt++;
        }
        if (cnt < 100) return;
        double lo = pct(hist, cnt, 0.01) / 10.0, hi = pct(hist, cnt, 0.99) / 10.0;
        if (hi - lo < 20) return;
        double outLo = Math.min(lo, 4), outHi = hi;      // deepen shadows only; keep highlights natural
        for (int i = 0; i < n; i++) {
            double l = lab[i * 3];
            l = outLo + (l - lo) * (outHi - outLo) / (hi - lo);
            l = Math.max(0, Math.min(100, l));
            // midtone lift: strongest at L=50, none at black or white
            double t = l / 100.0;
            l += s.enhanceLift * 4 * t * (1 - t);
            // shadow lift: dark clothes and hair open up (peak +shadowLift at L 30, none above 60),
            // so their pattern and texture still read in thread
            if (l < 60) l += s.shadowLift * Math.sin(Math.PI * l / 60.0);
            double a = lab[i * 3 + 1], b = lab[i * 3 + 2];
            double c = Math.sqrt(a * a + b * b);
            boolean skin = Palette.isSkin(lab[i * 3], (float) a, (float) b);
            lab[i * 3] = (float) Math.max(0, Math.min(100, l));
            double boost;
            if (skin) {
                // thread makes skin look more orange than the photo: tone it toward a soft peach
                boost = s.skinChroma;
            } else if (l < 25) {
                // near-black (hair, beard): neutral, so it reads as black hair, not brown mud
                boost = s.darkChroma;
            } else {
                // vivid for pinks, reds, purples and teals; yellows and olive greens keep their
                // own colour (boosting them turns leaves and gold into mustard)
                double warmYellow = Math.max(0, Math.min(1, (b - 8) / 15.0));
                double vivid = s.legacyVibrance
                        ? 1 + s.enhanceVibrance * Math.max(0, 1 - c / 70.0)
                        : 1 + s.enhanceVibrance * Math.max(0, 1 - c / 90.0) * (1 - warmYellow);
                // whites (jasmine, garlands, shirts): a camera's warm cast turns into cream thread,
                // so near-neutral light tones lose their tint; pale colours (a light blue shirt)
                // keep theirs. Faded in over lightness and chroma: a hard cut between "white" and
                // "vivid" turns one pale shirt into grey patches next to bright blue folds.
                double lw = clamp01((l - 62) / 16.0), cw = clamp01((26 - c) / 14.0);
                double white = 1 - (1 - s.whiteChroma) * clamp01((18 - c) / 10.0);
                double w = lw * cw;
                boost = w * white + (1 - w) * vivid;
            }
            a *= boost; b *= boost;
            if (!skin && s.tealToGreen > 0 && c > 4) {
                // blue-teal fabrics read greener in thread (and in the Wilcom stitch-out):
                // rotate hues around 235 degrees toward 200
                double hue = Math.toDegrees(Math.atan2(b, a));
                if (hue < 0) hue += 360;
                // only clearly coloured teal (the kurta), not dull blue-teal brocade (the jacket)
                double wgt = Math.max(0, 1 - Math.abs(hue - 232) / 40.0) * Math.max(0, Math.min(1, (c - 9) / 6.0));
                if (wgt > 0) {
                    double nh = Math.toRadians(hue - s.tealToGreen * wgt), cc = Math.hypot(a, b);
                    a = cc * Math.cos(nh); b = cc * Math.sin(nh);
                }
            }
            if (!skin && s.foliageDarken > 0 && c > 8) {
                // leaves and flower greens (hue ~90-130): a little darker, so bunches stand out
                double hue = Math.toDegrees(Math.atan2(b, a));
                if (hue < 0) hue += 360;
                double wgt = Math.max(0, 1 - Math.abs(hue - 100) / 28.0);
                if (wgt > 0 && lab[i * 3] > 35) lab[i * 3] = (float) Math.max(0, lab[i * 3] - s.foliageDarken * wgt);
            }
            lab[i * 3 + 1] = (float) a;
            lab[i * 3 + 2] = (float) b;
        }
    }

    /** The gentle enhancement used for faces (v1.4 behaviour). */
    static Settings faceSettings(Settings s) {
        Settings f = s.copy();
        f.shadowLift = 0;
        f.enhanceVibrance = 0.20;
        f.legacyVibrance = true;
        f.whiteChroma = 1.0;
        f.darkChroma = 1.0;
        f.tealToGreen = 0;
        f.foliageDarken = 0;
        return f;
    }

    private static double clamp01(double v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    private static int pct(int[] h, int cnt, double q) {
        long target = (long) (cnt * q), acc = 0;
        for (int i = 0; i < h.length; i++) { acc += h[i]; if (acc > target) return i; }
        return h.length - 1;
    }
}
