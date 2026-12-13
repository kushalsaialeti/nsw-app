package com.navyasree.nsw.app;

import android.content.Context;
import android.graphics.Bitmap;

import com.navyasree.nsw.engine.Engine;
import com.navyasree.nsw.engine.Pattern;
import com.navyasree.nsw.engine.Preview;
import com.navyasree.nsw.engine.RgbImage;
import com.navyasree.nsw.engine.Settings;
import com.navyasree.nsw.engine.Stats;
import com.navyasree.nsw.engine.io.DstWriter;
import com.navyasree.nsw.engine.io.ExpWriter;
import com.navyasree.nsw.engine.io.PesWriter;
import com.navyasree.nsw.engine.io.Worksheet;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** One photo in, one finished design folder out: DST, EXP, PES, PDF worksheet, preview PNG. */
final class Converter {
    private Converter() {}

    static final class Output {
        String name;
        File dir, dst, exp, pes, pdf, png;
        Bitmap preview;
        Stats stats;
        Pattern pattern;
        long millis;
        boolean maskUsed;
        String note;

        List<File> all() {
            List<File> l = new ArrayList<>();
            l.add(dst); l.add(exp); l.add(pes); l.add(pdf); l.add(png);
            return l;
        }
    }

    static Output run(Context ctx, Bitmap photo, String name, Settings s, String machine,
                      Engine.Progress progress) throws Exception {
        long t0 = System.currentTimeMillis();
        Output o = new Output();
        o.name = name;
        int w = photo.getWidth(), h = photo.getHeight();
        int[] px = new int[w * h];
        photo.getPixels(px, 0, w, 0, 0, w, h);
        if (!photo.hasAlpha()) for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
        // a cut-out picture (transparent background) brings its own exact mask
        RgbImage img = RgbImage.fromArgb(w, h, px);
        px = null;

        Settings run = s.copy();
        if (img.exactMask) {
            if (s.removeBackground) {
                o.maskUsed = true;
                o.note = "The picture's transparent background was used as the cut-out.";
            } else img.mask = null;     // stitch the whole picture, transparent parts as white
        } else if (s.removeBackground) {
            progress.update("Finding the people in the photo", 1);
            byte[] mask = null;
            try {
                mask = PersonMask.find(photo);
            } catch (Throwable e) {
                o.note = "Background removal was skipped: " + e.getMessage();
            }
            if (mask == null) {
                run.removeBackground = false;
                if (o.note == null) o.note = "No person found, so the whole picture was stitched.";
            } else {
                img.mask = mask;
                o.maskUsed = true;
            }
        }

        // a small picture stretched over a big design comes out soft: say so
        double pxPerMm = w / run.widthMm;
        if (pxPerMm < 2.0) {
            String tip = String.format(java.util.Locale.ENGLISH,
                    "The picture is small (%d x %d px) for a %.0f mm design, so details will be soft. "
                            + "For sharp faces use the original photo (at least %d px wide) or a smaller width.",
                    w, h, run.widthMm, (int) Math.ceil(run.widthMm * 3));
            o.note = o.note == null ? tip : o.note + " " + tip;
        }

        Engine.Result r = Engine.convert(img, run, progress);
        Pattern p = r.pattern;
        p.name = name.length() > 16 ? name.substring(0, 16) : name;
        o.pattern = p;
        o.stats = Stats.of(p);

        progress.update("Writing files", 96);
        o.dir = Files.designDir(ctx, name);
        o.dst = new File(o.dir, name + ".dst");
        o.exp = new File(o.dir, name + ".exp");
        o.pes = new File(o.dir, name + ".pes");
        o.pdf = new File(o.dir, name + "_worksheet.pdf");
        o.png = new File(o.dir, name + "_preview.png");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(o.dst))) { DstWriter.write(p, out); }
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(o.exp))) { ExpWriter.write(p, out); }
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(o.pes))) { PesWriter.write(p, out); }
        Worksheet.Info info = new Worksheet.Info();
        info.designName = name;
        info.machineFormat = machine;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(o.pdf))) { Worksheet.write(p, info, out); }

        progress.update("Drawing the preview", 98);
        Preview pv = Preview.render(p, 3.0, -1, 0xFAF8F5);
        int[] argb = pv.rgb;
        for (int i = 0; i < argb.length; i++) argb[i] |= 0xFF000000;
        o.preview = Bitmap.createBitmap(argb, pv.width, pv.height, Bitmap.Config.ARGB_8888);
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(o.png))) {
            o.preview.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        o.millis = System.currentTimeMillis() - t0;
        return o;
    }
}
