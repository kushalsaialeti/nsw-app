package com.navyasree.nsw.engine.io;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;

/** A tiny PDF writer: pages with text (Helvetica), lines, rectangles and RGB
 *  images. No dependencies, so the same code makes the worksheet on Android
 *  and on a PC. Coordinates are points (1/72 in) from the top-left. */
public final class PdfWriter {
    public static final double A4_W = 595.28, A4_H = 841.89;

    private static final class Img { int w, h; byte[] data; }

    public final class Page {
        final StringBuilder c = new StringBuilder();
        final List<Integer> images = new ArrayList<>();
        final double h;
        Page(double h) { this.h = h; }

        public Page fill(int rgb) { c.append(col(rgb)).append(" rg\n"); return this; }
        public Page stroke(int rgb) { c.append(col(rgb)).append(" RG\n"); return this; }
        public Page lineWidth(double w) { c.append(f(w)).append(" w\n"); return this; }

        public Page rect(double x, double y, double w, double hh, boolean fill, boolean stroke) {
            c.append(f(x)).append(' ').append(f(h - y - hh)).append(' ').append(f(w)).append(' ').append(f(hh)).append(" re ");
            c.append(fill && stroke ? "B" : fill ? "f" : "S").append('\n');
            return this;
        }

        public Page line(double x0, double y0, double x1, double y1) {
            c.append(f(x0)).append(' ').append(f(h - y0)).append(" m ").append(f(x1)).append(' ').append(f(h - y1)).append(" l S\n");
            return this;
        }

        /** y is the text baseline. */
        public Page text(double x, double y, double size, boolean bold, String s) {
            c.append("BT /").append(bold ? "F2" : "F1").append(' ').append(f(size)).append(" Tf ")
                    .append(f(x)).append(' ').append(f(h - y)).append(" Td (").append(esc(s)).append(") Tj ET\n");
            return this;
        }

        public Page textRight(double x, double y, double size, boolean bold, String s) {
            return text(x - width(s, size, bold), y, size, bold, s);
        }

        public Page image(int[] rgb, int iw, int ih, double x, double y, double w, double hh) {
            int id = addImage(rgb, iw, ih);
            images.add(id);
            c.append("q ").append(f(w)).append(" 0 0 ").append(f(hh)).append(' ').append(f(x)).append(' ')
                    .append(f(h - y - hh)).append(" cm /Im").append(id).append(" Do Q\n");
            return this;
        }
    }

    private final List<Page> pages = new ArrayList<>();
    private final List<Img> imgs = new ArrayList<>();
    public String title = "", author = "Navyasree Software";

    public Page newPage(double w, double h) { Page p = new Page(h); pages.add(p); pw.add(w); return p; }
    private final List<Double> pw = new ArrayList<>();

    private int addImage(int[] rgb, int w, int h) {
        byte[] raw = new byte[w * h * 3];
        for (int i = 0, j = 0; i < w * h; i++) {
            int v = rgb[i];
            raw[j++] = (byte) (v >> 16); raw[j++] = (byte) (v >> 8); raw[j++] = (byte) v;
        }
        Img im = new Img(); im.w = w; im.h = h; im.data = deflate(raw);
        imgs.add(im);
        return imgs.size() - 1;
    }

    /** Approximate Helvetica text width (average glyph widths), for right-aligning numbers. */
    public static double width(String s, double size, boolean bold) {
        double w = 0;
        for (char ch : s.toCharArray()) {
            if (ch >= '0' && ch <= '9') w += 556;
            else if (ch == ',' || ch == '.' || ch == ' ') w += 278;
            else if (Character.isUpperCase(ch)) w += bold ? 722 : 667;
            else w += bold ? 556 : 500;
        }
        return w * size / 1000.0;
    }

    public void write(OutputStream out) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        List<Integer> offs = new ArrayList<>();
        w(b, "%PDF-1.4\n%âãÏÓ\n");
        // object numbering: 1 catalog, 2 pages, 3 font, 4 bold font, 5 info,
        // then images, then (page, content) pairs
        int firstImg = 6, firstPage = firstImg + imgs.size();
        obj(b, offs, 1, "<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) kids.append(firstPage + i * 2).append(" 0 R ");
        obj(b, offs, 2, "<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>");
        obj(b, offs, 3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        obj(b, offs, 4, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        obj(b, offs, 5, "<< /Title (" + esc(title) + ") /Author (" + esc(author) + ") /Producer (NSW app) >>");
        for (int i = 0; i < imgs.size(); i++) {
            Img im = imgs.get(i);
            offs.add(b.size());
            w(b, (firstImg + i) + " 0 obj\n<< /Type /XObject /Subtype /Image /Width " + im.w + " /Height " + im.h
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /Length " + im.data.length + " >>\nstream\n");
            b.write(im.data);
            w(b, "\nendstream\nendobj\n");
        }
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            StringBuilder xo = new StringBuilder();
            for (int id : p.images) xo.append("/Im").append(id).append(' ').append(firstImg + id).append(" 0 R ");
            obj(b, offs, firstPage + i * 2, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + f(pw.get(i)) + " " + f(p.h)
                    + "] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> /XObject << " + xo + ">> >> /Contents "
                    + (firstPage + i * 2 + 1) + " 0 R >>");
            byte[] content = deflate(p.c.toString().getBytes(StandardCharsets.ISO_8859_1));
            offs.add(b.size());
            w(b, (firstPage + i * 2 + 1) + " 0 obj\n<< /Length " + content.length + " /Filter /FlateDecode >>\nstream\n");
            b.write(content);
            w(b, "\nendstream\nendobj\n");
        }
        int xref = b.size();
        int count = offs.size() + 1;
        w(b, "xref\n0 " + count + "\n0000000000 65535 f \n");
        for (int o : offs) w(b, String.format(Locale.ROOT, "%010d 00000 n \n", o));
        w(b, "trailer\n<< /Size " + count + " /Root 1 0 R /Info 5 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        b.writeTo(out);
    }

    private static void obj(ByteArrayOutputStream b, List<Integer> offs, int n, String body) throws IOException {
        offs.add(b.size());
        w(b, n + " 0 obj\n" + body + "\nendobj\n");
    }

    private static void w(ByteArrayOutputStream b, String s) throws IOException {
        b.write(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static byte[] deflate(byte[] in) {
        Deflater d = new Deflater(6);
        d.setInput(in); d.finish();
        ByteArrayOutputStream o = new ByteArrayOutputStream(in.length / 3 + 64);
        byte[] buf = new byte[65536];
        while (!d.finished()) { int n = d.deflate(buf); o.write(buf, 0, n); }
        d.end();
        return o.toByteArray();
    }

    static String f(double v) { return String.format(Locale.ROOT, "%.2f", v); }

    static String col(int rgb) {
        return f(((rgb >> 16) & 255) / 255.0) + " " + f(((rgb >> 8) & 255) / 255.0) + " " + f((rgb & 255) / 255.0);
    }

    static String esc(String s) {
        StringBuilder o = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch == '(' || ch == ')' || ch == '\\') o.append('\\');
            o.append(ch < 256 ? ch : '?');
        }
        return o.toString();
    }
}
