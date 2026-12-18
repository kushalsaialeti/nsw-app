package com.navyasree.nsw.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Photo -> embroidery conversion ("colour photo stitch").
 *
 * How it works, in short:
 * <ol>
 *   <li>Crop to the subject, shrink the photo to a 0.25 mm grid, lift contrast/saturation, sharpen.</li>
 *   <li>Pick thread colours with k-means in Lab (details weighted up). The background, if
 *       removed, becomes its own light thread.</li>
 *   <li>Every pixel is described by its two nearest threads: the lighter one is the
 *       <em>base</em> (stitched at full density), the darker one is the <em>top</em>,
 *       stitched over it at a density equal to its share. That is how thread colours
 *       blend into smooth skin tones and shading, the way premium photo stitch does.</li>
 *   <li>Each thread is sewn as one colour stop, light to dark. Base and top passes use
 *       different angles so the layers interlock, and rows are offset like bricks.</li>
 *   <li>Regions are sewn nearest-first; short moves become travel stitches, longer ones
 *       jumps, and long ones get a trim with lock stitches.</li>
 * </ol>
 */
public final class Engine {

    public interface Progress { void update(String step, int percent); }

    public static final class Result {
        public Pattern pattern;
        public int gridW, gridH;
        public double cellMm;
        public long millis;
        /** The picture the stitches are trying to reproduce (grid size, background replaced). */
        public int[] target;
        /** Thread colours the engine chose (it decides the count itself when Settings.colors is 0). */
        public int colorsUsed;
    }

    private static final double[] ANGLES = {45, 135, 0, 90, 22.5, 112.5, 67.5, 157.5};

    public static Result convert(RgbImage src, Settings s, Progress p) {
        long t0 = System.currentTimeMillis();
        if (p == null) p = (a, b) -> { };
        p.update("Preparing photo", 2);
        boolean useMask = s.removeBackground && src.mask != null;
        RgbImage img = src;
        if (useMask && s.cropToSubject) img = cropToRefinedMask(img, s);

        int gw = (int) Math.round(s.widthMm / s.cellMm);
        int gh = (int) Math.round((double) img.height * gw / img.width);
        RgbImage g = img.resize(gw, gh);
        int n = gw * gh;

        // ---- colour space + adjustments ----
        p.update("Analysing colours", 10);
        float[] lab = new float[n * 3];
        for (int i = 0; i < n; i++) ColorLab.toLab(g.rgb[i], lab, i * 3);
        float[] L = new float[n];
        for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        float[] Lb = Filters.boxBlur(Filters.boxBlur(L, gw, gh, 2), gw, gh, 2);
        for (int i = 0; i < n; i++) {
            double l = lab[i * 3];
            l = l + s.sharpen * (l - Lb[i]);
            l = 50 + (l - 50) * s.contrast;
            lab[i * 3] = (float) Math.max(0, Math.min(100, l));
            lab[i * 3 + 1] *= (float) s.saturation;
            lab[i * 3 + 2] *= (float) s.saturation;
        }
        // faces get the gentle v1.4 enhancement (no shadow lift: a face's shadows are what give
        // it shape); clothes, hair and flowers get the stronger one. Both are computed here and
        // the face version is put back once faces are found.
        float[] labFace = null;
        float[] labRaw = lab.clone();     // the mask is refined on the photo's own colours
        if (s.autoEnhance) {
            if (s.faceBoost && s.faceGentleEnhance) {
                labFace = lab.clone();
                Enhance.apply(labFace, useMask ? g.mask : null, n, Enhance.faceSettings(s));
            }
            Enhance.apply(lab, useMask ? g.mask : null, n, s);
        }
        boolean[] fg;
        if (useMask) {
            p.update("Cutting out the people", 15);
            fg = MaskRefine.refine(g.mask, labRaw, gw, gh, s.cellMm, src.exactMask);
        } else {
            fg = new boolean[n];
            Arrays.fill(fg, true);
        }
        boolean[] face = s.faceBoost ? Faces.detect(labFace != null ? labFace : lab, fg, gw, gh, s.cellMm) : null;
        if (face != null && labFace != null) {
            // soft 2 mm hand-over between the face and the rest, so no seam shows
            float[] wgt = new float[n];
            for (int i = 0; i < n; i++) wgt[i] = face[i] ? 1f : 0f;
            int rr = Math.max(1, (int) Math.round(1.0 / s.cellMm));
            wgt = Filters.boxBlur(Filters.boxBlur(wgt, gw, gh, rr), gw, gh, rr);
            for (int i = 0; i < n; i++) {
                float t = wgt[i];
                if (t <= 0f) continue;
                for (int c = 0; c < 3; c++) lab[i * 3 + c] = lab[i * 3 + c] * (1 - t) + labFace[i * 3 + c] * t;
            }
            for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        }
        if (face != null) {
            p.update("Sharpening faces", 17);
            Faces.sharpen(lab, face, gw, gh, s.cellMm, s.faceSharpen, s.faceLocalContrast, s.faceMaxLift);
            for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        }
        boolean[] features = null;
        if (face != null && s.faceFeatures) {
            features = Faces.features(lab, face, gw, gh, s.cellMm, s.featureDark, s.featureRed);
            if (s.featureSharpen > 0) Faces.sharpenFeatures(lab, features, gw, gh, s.cellMm, s.featureSharpen);
            if (s.lipBoost > 1) Faces.boostLips(lab, face, features, gw, gh, s.cellMm, s.lipBoost);
            if (System.getProperty("nsw.debug") != null) {
                int fc = 0, ff = 0; for (int i = 0; i < n; i++) { if (face[i]) fc++; if (features[i]) ff++; }
                System.out.printf("face features: %.1f%% of face%n", 100.0 * ff / Math.max(1, fc));
            }
        }
        if (face != null && s.skinSmoothMm > 0) Faces.smoothSkinColour(lab, face, features, gw, gh, s.cellMm, s.skinSmoothMm, s.faceShine);
        Dithered.features = features;
        Fill.features = features;
                boolean[] texture = s.textureBoost ? Faces.texture(lab, fg, face, gw, gh, s.cellMm, s.textureStd) : null;
        if (texture != null) {
            p.update("Sharpening patterns and flowers", 18);
            Faces.sharpenTexture(lab, texture, gw, gh, s.cellMm, s.textureSharpen);
            for (int i = 0; i < n; i++) L[i] = lab[i * 3];
        }
        float[] detail = Filters.edgeStrength(L, gw, gh);
        if (face != null) for (int i = 0; i < n; i++) if (face[i]) detail[i] = Math.max(detail[i], (float) s.faceColorWeight);

        // ---- palette ----
        boolean bgThread = useMask && s.stitchBackground;
        int kFg;
        if (s.colors <= 0) {
            p.update("Choosing thread colours", 18);
            kFg = Palette.autoCount(lab, fg, detail, s.autoMinColors, s.autoMaxColors - (bgThread ? 1 : 0), s.autoTargetDeltaE);
        } else kFg = Math.max(2, s.colors - (bgThread ? 1 : 0));
        float[] cen = Palette.kmeans(lab, fg, detail, kFg, 7);
        kFg = cen.length / 3;
        if (s.rescueColors > 0) {
            int room = (s.colors > 0 ? s.colors : s.autoMaxColors) - (bgThread ? 1 : 0) - kFg;
            if (room > 0)
                cen = Palette.rescue(lab, fg, cen, kFg, Math.min(room, s.rescueColors), s.rescueDeltaE, s.rescueShare);
            kFg = cen.length / 3;
        }
        if (face != null && s.faceShades > 0 && s.colors <= 0) {
            // skin tones in between the chosen threads show up as stripes of two alternating
            // threads; give the faces a few shades of their own where they are far off
            boolean[] skin = new boolean[n];
            for (int i = 0; i < n; i++) skin[i] = face[i] && fg[i] && (features == null || !features[i]);
            cen = Palette.rescue(lab, skin, cen, kFg, s.faceShades, s.faceShadeDeltaE, 0.04);
            kFg = cen.length / 3;
        }
        int featureOnly = -1;
        if (features != null && s.featureShades > 0 && s.colors <= 0) {
            // lips, eye whites and the darkest eye parts are small but they carry the face;
            // when no thread is close to them, give them threads of their own
            cen = Palette.rescue(lab, features, cen, kFg, s.featureShades, s.featureShadeDeltaE, 0.03);
            kFg = cen.length / 3;
            // lips (and bindis): clearly redder than the face's skin; one thread just for them
            double sa = 0; int sn = 0;
            for (int i = 0; i < n; i++) if (face[i] && !features[i]) { sa += lab[i * 3 + 1]; sn++; }
            if (sn > 0) {
                float redA = (float) (sa / sn + 14);
                boolean[] red = new boolean[n];
                for (int i = 0; i < n; i++) red[i] = features[i] && lab[i * 3 + 1] > redA;
                int before = kFg;
                cen = Palette.rescue(lab, red, cen, kFg, 1, 6, 0.2);
                kFg = cen.length / 3;
                if (kFg > before) featureOnly = before;
            }
        }
        int kAll = kFg + (bgThread ? 1 : 0);
        float[] pal = Arrays.copyOf(cen, kAll * 3);
        if (bgThread) {
            if (s.autoBackground) {
                // background thread from the photo's own backdrop: its average colour,
                // made light and soft so the people stand out
                double bl = 0, ba = 0, bb = 0; int bn = 0;
                for (int i = 0; i < n; i++) if (!fg[i]) { bl += lab[i * 3]; ba += lab[i * 3 + 1]; bb += lab[i * 3 + 2]; bn++; }
                if (bn > 0) {
                    bl /= bn; ba /= bn; bb /= bn;
                    double c = Math.hypot(ba, bb), keep = c > 1e-6 ? Math.min(6.0, c * 0.5) / c : 0;
                    // a white studio backdrop or cut-out stays white (up to L 97), others a soft light tone
                    pal[kFg * 3] = (float) Math.max(88, Math.min(bl >= 96 ? 97 : 94, bl + 10));
                    pal[kFg * 3 + 1] = (float) (ba * keep);
                    pal[kFg * 3 + 2] = (float) (bb * keep);
                    s = s.copy();
                    s.backgroundRgb = ColorLab.toRgb(pal[kFg * 3], pal[kFg * 3 + 1], pal[kFg * 3 + 2]);
                } else ColorLab.toLab(s.backgroundRgb, pal, kFg * 3);
            } else ColorLab.toLab(s.backgroundRgb, pal, kFg * 3);
        }
        int bgIdx = bgThread ? kFg : -1;

        if (s.layerModel == 2) {
            Dithered.texture = texture;
            Dithered.featureOnly = featureOnly;
            Result r2 = Dithered.stitch(g, lab, fg, face, pal, kFg, bgIdx, bgThread, gw, gh, s, p);
            r2.millis = System.currentTimeMillis() - t0;
            p.update("Done", 100);
            return r2;
        }

        // ---- base / top assignment ----
        p.update("Building colour layers", 25);
        byte[] base = new byte[n];
        byte[] top = new byte[n];
        float[] topW = new float[n];
        for (int i = 0; i < n; i++) {
            top[i] = -1;
            if (!fg[i]) { base[i] = (byte) bgIdx; continue; }
            int a = -1, b = -1; double da = Double.MAX_VALUE, db = Double.MAX_VALUE;
            for (int c = 0; c < kFg; c++) {
                double d = Palette.dist(lab, i, pal, c);
                if (d < da) { db = da; b = a; da = d; a = c; } else if (d < db) { db = d; b = c; }
            }
            if (b < 0 || s.blend <= 0) { base[i] = (byte) a; continue; }
            // position of the pixel along the line from thread a to thread b
            double ux = pal[b * 3] - pal[a * 3], uy = pal[b * 3 + 1] - pal[a * 3 + 1], uz = pal[b * 3 + 2] - pal[a * 3 + 2];
            double px = lab[i * 3] - pal[a * 3], py = lab[i * 3 + 1] - pal[a * 3 + 1], pz = lab[i * 3 + 2] - pal[a * 3 + 2];
            double t = (ux * px + uy * py + uz * pz) / Math.max(1e-6, ux * ux + uy * uy + uz * uz);
            t = Math.max(0, Math.min(0.5, t)) * s.blend;     // share of thread b (a is nearer)
            int lighter = pal[a * 3] >= pal[b * 3] ? a : b;
            int darker = lighter == a ? b : a;
            double wDark = darker == b ? t : 1 - t;
            base[i] = (byte) lighter;
            if (wDark > 0.06) { top[i] = (byte) darker; topW[i] = (float) wDark; }
        }
        Regions.majority(base, fg, gw, gh, s.smoothPasses);
        int minPx = (int) Math.max(1, s.minRegionMm2 / (s.cellMm * s.cellMm));
        Regions.mergeSmall(base, fg, gw, gh, minPx);
        // a pixel's top thread must stay darker than its (possibly changed) base
        for (int i = 0; i < n; i++) {
            if (top[i] >= 0 && (top[i] == base[i] || pal[top[i] * 3] > pal[(base[i] & 255) * 3])) {
                top[i] = -1; topW[i] = 0;
            }
        }

        // order threads light -> dark (background first)
        Integer[] order = new Integer[kAll];
        for (int c = 0; c < kAll; c++) order[c] = c;
        final float[] palF = pal;
        final int bgF = bgIdx;
        Arrays.sort(order, (x, y) -> {
            if (x == bgF) return -1;
            if (y == bgF) return 1;
            return Float.compare(palF[y * 3], palF[x * 3]);
        });

        int[] rank = new int[256];
        java.util.Arrays.fill(rank, -1);
        for (int oi = 0; oi < kAll; oi++) rank[order[oi]] = oi;

        // ---- stitches ----
        Pattern pat = new Pattern();
        Emitter em = new Emitter(pat, s);
        double cell = s.cellMm;
        int stop = 0;
        for (int oi = 0; oi < kAll; oi++) {
            int c = order[oi];
            p.update("Stitching colour " + (oi + 1) + " of " + kAll, 30 + 65 * oi / kAll);
            boolean[] bm = new boolean[n];
            boolean anyB = false;
            for (int i = 0; i < n; i++) if ((base[i] & 255) == c && (c != bgIdx || !fg[i])) { bm[i] = true; anyB = true; }
            float[] cov = null;
            boolean anyT = false;
            if (c != bgIdx) {
                cov = new float[n];
                for (int i = 0; i < n; i++) if (top[i] == c) { cov[i] = topW[i]; anyT = true; }
                if (anyT) cov = Filters.boxBlur(Filters.boxBlur(cov, gw, gh, 1), gw, gh, 1);
            }
            if (!anyB && !anyT) continue;
            // where may this thread travel unseen? its own area, plus anything a later
            // (darker) thread will cover at full density
            boolean[] hide = new boolean[n];
            for (int i = 0; i < n; i++) {
                int bi = base[i] & 255;
                hide[i] = bm[i] || (anyT && cov[i] > (float) s.travelCoverage) || (bi != 255 && rank[bi] > oi);
            }
            em.setHiddenArea(Fill.dilate(hide, gw, gh, s.travelDilate), gw, gh, cell);
            int rgb = ColorLab.toRgb(pal[c * 3], pal[c * 3 + 1], pal[c * 3 + 2]);
            stop++;
            pat.threads.add(new Pattern.Thread(rgb, String.format("%03d", stop),
                    c == bgIdx ? "Background" : String.format("#%06X", rgb)));
            if (stop > 1) em.colorChange();
            double ang = ANGLES[oi % ANGLES.length];
            int tr0 = em.trims, j0 = em.jumps, v0 = em.travels;
            if (anyB) {
                Fill.fill(em, bm, null, gw, gh, cell, ang, s.rowSpacingMm, s, oi * 0.37, minPx);
            }
            if (anyT) {
                boolean[] tm = new boolean[n];
                for (int i = 0; i < n; i++) tm[i] = cov[i] > 0.07f;
                Fill.fill(em, tm, cov, gw, gh, cell, ang + 90, s.topRowSpacingMm, s, oi * 0.61 + 0.5, minPx);
            }
            if (System.getProperty("nsw.debug") != null)
                System.out.printf("stop %2d L=%5.1f base=%b top=%b trims=%d jumps=%d travels=%d%n", stop, pal[c * 3],
                        anyB, anyT, em.trims - tr0, em.jumps - j0, em.travels - v0);
        }
        em.finish();
        // centre the design on (0,0)
        pat.name = "design";
        Result r = new Result();
        r.pattern = Pattern.centred(pat, s.minStitchMm);
        r.gridW = gw; r.gridH = gh; r.cellMm = cell;
        r.target = new int[n];
        for (int i = 0; i < n; i++) r.target[i] = fg[i] ? ColorLab.toRgb(lab[i * 3], lab[i * 3 + 1], lab[i * 3 + 2])
                : (bgThread ? s.backgroundRgb : 0xFFFFFF);
        r.colorsUsed = kAll;
        r.millis = System.currentTimeMillis() - t0;
        p.update("Done", 100);
        return r;
    }

    /** Crop to the people using a cleaned-up mask computed quickly at 1 mm resolution,
     *  so stray blobs in the raw segmentation do not widen the crop. */
    static RgbImage cropToRefinedMask(RgbImage img, Settings s) {
        double cell = 1.0;
        int w = (int) Math.round(s.widthMm / cell), h = (int) Math.round((double) img.height * w / img.width);
        RgbImage g = img.resize(w, h);
        float[] lab = new float[w * h * 3];
        for (int i = 0; i < w * h; i++) ColorLab.toLab(g.rgb[i], lab, i * 3);
        boolean[] fg = MaskRefine.refine(g.mask, lab, w, h, cell, img.exactMask);
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if (fg[y * w + x]) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
        if (x1 < 0) return img;
        double m = s.cropMarginFraction;
        int mx = (int) ((x1 - x0) * m), my = (int) ((y1 - y0) * m);
        x0 = Math.max(0, x0 - mx); y0 = Math.max(0, y0 - my); x1 = Math.min(w - 1, x1 + mx); y1 = Math.min(h - 1, y1 + my);
        double sx = (double) img.width / w, sy = (double) img.height / h;
        int px0 = (int) Math.floor(x0 * sx), py0 = (int) Math.floor(y0 * sy);
        int px1 = Math.min(img.width, (int) Math.ceil((x1 + 1) * sx)), py1 = Math.min(img.height, (int) Math.ceil((y1 + 1) * sy));
        return img.crop(px0, py0, px1 - px0, py1 - py0);
    }

    static RgbImage cropToMask(RgbImage img, double margin) {
        int x0 = img.width, y0 = img.height, x1 = -1, y1 = -1;
        for (int y = 0; y < img.height; y++)
            for (int x = 0; x < img.width; x++)
                if ((img.mask[y * img.width + x] & 255) >= 128) {
                    if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y;
                }
        if (x1 < 0) return img;
        int mx = (int) ((x1 - x0) * margin), my = (int) ((y1 - y0) * margin);
        x0 = Math.max(0, x0 - mx); y0 = Math.max(0, y0 - my);
        x1 = Math.min(img.width - 1, x1 + mx); y1 = Math.min(img.height - 1, y1 + my);
        return img.crop(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    /** Helper used by Fill to keep the list of runs for one region. */
    static final class Run {
        final double v, u0, u1;   // row offset and start/end along the row (mm, rotated frame)
        final int row;
        Run(double v, double u0, double u1, int row) { this.v = v; this.u0 = u0; this.u1 = u1; this.row = row; }
    }

    static final class Region {
        final List<Run> runs = new ArrayList<>();
    }
}
