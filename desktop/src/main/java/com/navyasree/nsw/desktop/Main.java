package com.navyasree.nsw.desktop;

import com.navyasree.nsw.engine.*;
import com.navyasree.nsw.engine.io.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;

/** Desktop test tool:
 *  java -cp ... com.navyasree.nsw.desktop.Main photo.jpg outDir [mask.png] [widthMm] [colors] */
public final class Main {
    public static void main(String[] a) throws Exception {
        if (a.length == 1 && a[0].equals("--selftest")) { selfTest(); return; }
        if (a.length == 2 && a[0].equals("--sample")) {   // synthetic test picture for the phone smoke test
            RgbImage s = sample();
            BufferedImage bi = new BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_RGB);
            bi.setRGB(0, 0, s.width, s.height, s.rgb, 0, s.width);
            ImageIO.write(bi, "jpg", new File(a[1]));
            return;
        }
        if (a.length < 2) {
            System.err.println("usage: Main photo outDir [mask.png|-] [widthMm] [colors]");
            System.exit(2);
        }
        File photo = new File(a[0]), outDir = new File(a[1]);
        outDir.mkdirs();
        RgbImage img = load(photo);
        Settings s = new Settings();
        if (img.exactMask) {
            System.out.println("transparent background: using it as the cut-out");
        } else if (a.length > 2 && !a[2].equals("-")) {
            RgbImage m = load(new File(a[2]));
            img.mask = new byte[img.width * img.height];
            for (int i = 0; i < img.mask.length; i++) img.mask[i] = (byte) ((m.rgb[i] >> 8) & 255);
        } else s.removeBackground = false;
        if (a.length > 3) s.widthMm = Double.parseDouble(a[3]);
        if (a.length > 4) s.colors = Integer.parseInt(a[4]);
        // tuning overrides: -Dnsw.<field>=<value> for any public Settings field
        for (java.lang.reflect.Field f : Settings.class.getFields()) {
            String v = System.getProperty("nsw." + f.getName());
            if (v == null) continue;
            Class<?> t = f.getType();
            if (t == double.class) f.setDouble(s, Double.parseDouble(v));
            else if (t == int.class) f.setInt(s, Integer.parseInt(v));
            else if (t == boolean.class) f.setBoolean(s, Boolean.parseBoolean(v));
        }
        String base = photo.getName().replaceAll("\\.[^.]+$", "");
        Engine.Result r = Engine.convert(img, s, (step, pct) -> System.out.println(pct + "% " + step));
        r.pattern.name = base;
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(outDir, base + ".dst")))) {
            DstWriter.write(r.pattern, o);
        }
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(outDir, base + ".exp")))) {
            ExpWriter.write(r.pattern, o);
        }
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(outDir, base + ".pes")))) {
            PesWriter.write(r.pattern, o);
        }
        Worksheet.Info info = new Worksheet.Info();
        info.designName = base;
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(outDir, base + "_worksheet.pdf")))) {
            Worksheet.write(r.pattern, info, o);
        }
        BufferedImage tg = new BufferedImage(r.gridW, r.gridH, BufferedImage.TYPE_INT_RGB);
        tg.setRGB(0, 0, r.gridW, r.gridH, r.target, 0, r.gridW);
        ImageIO.write(tg, "png", new File(outDir, base + "_target.png"));
        // coverage check: same preview on bright magenta "fabric" (any magenta = fabric showing)
        if (System.getProperty("nsw.coverage") != null) {
            Preview cv = Preview.render(r.pattern, 4.0, -1, 0xFF00FF);
            save(cv, new File(outDir, base + "_coverage.png"));
        }
        Preview pv = Preview.render(r.pattern, 4.0, -1, 0xFAFAF8);
        save(pv, new File(outDir, base + "_preview.png"));
        System.out.println("done in " + r.millis + " ms, commands " + r.pattern.size());
    }

    /** Synthetic "portrait" (gradient background, skin-coloured head, dark hair and
     *  a teal shirt) run through the whole pipeline; fails loudly if anything is off. */
    static RgbImage sample() {
        int w = 600, h = 450;
        int[] px = new int[w * h];
        byte[] m = new byte[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int c = (120 + x / 6) << 16 | (140 + y / 8) << 8 | 160;
                double hx = (x - 300) / 90.0, hy = (y - 170) / 115.0;
                boolean head = hx * hx + hy * hy < 1, hair = head && y < 110;
                boolean shirt = y > 270 && Math.abs(x - 300) < 200 - (y - 270) / 3;
                if (shirt) c = 0x1E6464; else if (hair) c = 0x201814; else if (head) c = 0xC8885F;
                if ((x / 20 + y / 20) % 7 == 0 && shirt) c = 0xE0D8C0;   // pattern on the shirt
                px[y * w + x] = c;
                m[y * w + x] = (byte) (head || shirt ? 255 : 0);
            }
        RgbImage img = new RgbImage(w, h, px);
        img.mask = m;
        return img;
    }

    static void selfTest() throws Exception {
        RgbImage img = sample();
        Settings s = new Settings();
        s.widthMm = 150; s.colors = 8;
        Engine.Result r = Engine.convert(img, s, null);
        Stats st = Stats.of(r.pattern);
        ByteArrayOutputStream dst = new ByteArrayOutputStream(), pdf = new ByteArrayOutputStream();
        DstWriter.write(r.pattern, dst);
        Worksheet.write(r.pattern, new Worksheet.Info(), pdf);
        System.out.printf("selftest: %d stitches, %d colours, %d trims, %.0fx%.0f mm, dst %d B, pdf %d B, %d ms%n",
                st.stitches, st.colors, st.trims, st.widthMm(), st.heightMm(), dst.size(), pdf.size(), r.millis);
        check(st.stitches > 5000, "too few stitches");
        check(st.colors >= 3 && st.colors <= 8, "unexpected colour count " + st.colors);
        check(Math.abs(st.widthMm() - 150) < 15, "width off: " + st.widthMm());
        check(st.maxStitch <= 12.1, "stitch too long");
        byte[] d = dst.toByteArray();
        check(new String(d, 0, 3, java.nio.charset.StandardCharsets.US_ASCII).equals("LA:"), "bad DST header");
        check((d.length - 512) % 3 == 0 && (d[d.length - 1] & 255) == 0xF3, "bad DST body");
        byte[] p = pdf.toByteArray();
        check(new String(p, 0, 8, java.nio.charset.StandardCharsets.US_ASCII).startsWith("%PDF-1.4"), "bad PDF");
        System.out.println("selftest OK");
    }

    static void check(boolean ok, String msg) {
        if (!ok) throw new IllegalStateException("selftest failed: " + msg);
    }

    static RgbImage load(File f) throws IOException {
        BufferedImage bi = ImageIO.read(f);
        int w = bi.getWidth(), h = bi.getHeight();
        int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
        if (!bi.getColorModel().hasAlpha()) for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
        return RgbImage.fromArgb(w, h, px);
    }

    static void save(Preview pv, File f) throws IOException {
        BufferedImage bi = new BufferedImage(pv.width, pv.height, BufferedImage.TYPE_INT_RGB);
        bi.setRGB(0, 0, pv.width, pv.height, pv.rgb, 0, pv.width);
        ImageIO.write(bi, "png", f);
    }
}
