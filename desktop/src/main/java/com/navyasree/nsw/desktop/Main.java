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
        if (a.length < 2) {
            System.err.println("usage: Main photo outDir [mask.png|-] [widthMm] [colors]");
            System.exit(2);
        }
        File photo = new File(a[0]), outDir = new File(a[1]);
        outDir.mkdirs();
        RgbImage img = load(photo);
        Settings s = new Settings();
        if (a.length > 2 && !a[2].equals("-")) {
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
        Worksheet.Info info = new Worksheet.Info();
        info.designName = base;
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(outDir, base + "_worksheet.pdf")))) {
            Worksheet.write(r.pattern, info, o);
        }
        Preview pv = Preview.render(r.pattern, 4.0, -1, 0xFAFAF8);
        save(pv, new File(outDir, base + "_preview.png"));
        System.out.println("done in " + r.millis + " ms, commands " + r.pattern.size());
    }

    static RgbImage load(File f) throws IOException {
        BufferedImage bi = ImageIO.read(f);
        int w = bi.getWidth(), h = bi.getHeight();
        int[] px = bi.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) px[i] &= 0xFFFFFF;
        return new RgbImage(w, h, px);
    }

    static void save(Preview pv, File f) throws IOException {
        BufferedImage bi = new BufferedImage(pv.width, pv.height, BufferedImage.TYPE_INT_RGB);
        bi.setRGB(0, 0, pv.width, pv.height, pv.rgb, 0, pv.width);
        ImageIO.write(bi, "png", f);
    }
}
