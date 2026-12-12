package com.navyasree.nsw.engine.io;

import com.navyasree.nsw.engine.Pattern;
import com.navyasree.nsw.engine.Preview;
import com.navyasree.nsw.engine.Stats;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Production worksheet PDF: page 1 is the summary (preview, machine data,
 *  stop sequence), then a colour film with six stops per page. */
public final class Worksheet {
    private Worksheet() {}

    public static final class Info {
        public String designName = "design";
        public String machineFormat = "Tajima (DST)";
        public String fabric = "Custom Fabric";
        public String topping = "";
        public String backing = "Tear Away x 2";
        public Date saved = new Date();
    }

    private static final double M = 22;     // page margin, pt

    public static void write(Pattern p, Info info, OutputStream out) throws IOException {
        Stats st = Stats.of(p);
        PdfWriter pdf = new PdfWriter();
        pdf.title = info.designName + " - production worksheet";
        double W = PdfWriter.A4_W, H = PdfWriter.A4_H;
        int filmPages = (st.colors + 5) / 6;
        int total = 1 + filmPages;
        String saved = new SimpleDateFormat("dd/MM/yyyy hh:mm:ss a", Locale.ENGLISH).format(info.saved);
        String printed = new SimpleDateFormat("dd/MM/yyyy hh:mm:ss a", Locale.ENGLISH).format(new Date());
        double wIn = st.widthMm() / 25.4, hIn = st.heightMm() / 25.4;

        // ---------- page 1 ----------
        PdfWriter.Page pg = pdf.newPage(W, H);
        header(pg, "Production Worksheet", info, st, wIn, hIn, W);
        footer(pg, saved, printed, 1, total, W, H);
        double top = M + 104, bottom = H - M - 16;
        double panelX = W - M - 190;
        pg.stroke(0x000000).lineWidth(0.6).rect(M, top, W - 2 * M, bottom - top, false, true);
        pg.line(panelX, top, panelX, bottom);
        // preview
        Preview pv = Preview.render(p, 2.6, -1, 0xFFFFFF);
        double aw = panelX - M - 16, ah = bottom - top - 16;
        double sc = Math.min(aw / pv.width, ah / pv.height);
        double iw = pv.width * sc, ih = pv.height * sc;
        double ix = M + 8 + (aw - iw) / 2, iy = top + 8 + (ah - ih) / 2;
        pg.image(pv.rgb, pv.width, pv.height, ix, iy, iw, ih);
        pg.stroke(0xCC2222).lineWidth(0.8).rect(ix, iy, iw, ih, false, true);
        pg.stroke(0x22AA22).lineWidth(0.5);
        pg.line(ix + iw / 2, top + 2, ix + iw / 2, bottom - 2);
        pg.line(M + 2, iy + ih / 2, panelX - 2, iy + ih / 2);
        pg.stroke(0x000000).fill(0x000000);
        // machine data
        String[][] rows = {
                {"Machine format:", info.machineFormat}, {"Color changes:", "" + st.colorChanges},
                {"Stops:", "" + st.colors}, {"Trims:", String.format(Locale.ENGLISH, "%,d", st.trims)},
                {"Fabric:", info.fabric}, {"Required stabilizer:", "Topping: " + info.topping},
                {"", "Backing: " + info.backing}, {"Appliqués:", "0"},
                {"Left:", mm(st.left)}, {"Right:", mm(st.right)}, {"Up:", mm(st.up)}, {"Down:", mm(st.down)},
                {"EndX:", String.format(Locale.ENGLISH, "%.2f in", st.endX / 25.4)},
                {"EndY:", String.format(Locale.ENGLISH, "%.2f in", -st.endY / 25.4)},
                {"Area", String.format(Locale.ENGLISH, "%.2f in²", wIn * hIn)},
                {"Max stitch:", mm1(st.maxStitch)}, {"Min stitch:", mm1(st.minStitch)}, {"Max jump:", mm1(st.maxJump)},
                {"Total thread:", String.format(Locale.ENGLISH, "%,.1f m (%,.0f ft)", st.threadM(), st.threadM() * 3.28084)},
                {"Total bobbin:", String.format(Locale.ENGLISH, "%,.1f m (%,.0f ft)", st.bobbinM(), st.bobbinM() * 3.28084)},
        };
        double y = top + 12;
        for (String[] r : rows) {
            pg.text(panelX + 4, y, 7.6, false, r[0]);
            pg.text(panelX + 84, y, 7.6, false, r[1]);
            y += 10.6;
        }
        y += 2;
        pg.line(panelX, y - 7, W - M, y - 7);
        pg.text(panelX + 4, y + 3, 8, true, "Stop Sequence:");
        y += 15;
        pg.text(panelX + 4, y, 7.6, true, "#").text(panelX + 20, y, 7.6, true, "Color")
                .textRight(panelX + 128, y, 7.6, true, "St.").text(panelX + 136, y, 7.6, true, "Code");
        y += 11;
        double rowH = Math.min(11, (bottom - y - 6) / Math.max(1, st.colors));
        for (int i = 0; i < st.colors; i++) {
            int rgb = i < p.threads.size() ? p.threads.get(i).rgb : 0;
            String code = i < p.threads.size() ? p.threads.get(i).code : String.format("%03d", i + 1);
            pg.fill(0).text(panelX + 4, y, 7.4, false, (i + 1) + ".");
            pg.fill(rgb).stroke(0x555555).lineWidth(0.4).rect(panelX + 20, y - 7, 52, 8, true, true);
            pg.fill(0).stroke(0);
            pg.textRight(panelX + 128, y, 7.4, false, String.format(Locale.ENGLISH, "%,d", st.stopStitches.get(i)[0]));
            pg.text(panelX + 136, y, 7.4, false, code);
            pg.text(panelX + 158, y, 6.4, false, hex(rgb));
            y += rowH;
        }

        // ---------- colour film ----------
        for (int fp = 0; fp < filmPages; fp++) {
            PdfWriter.Page f = pdf.newPage(W, H);
            header(f, "Color Film", info, st, wIn, hIn, W);
            footer(f, saved, printed, fp + 2, total, W, H);
            double cellH = (bottom - top) / 6;
            for (int j = 0; j < 6; j++) {
                int i = fp * 6 + j;
                if (i >= st.colors) break;
                double y0 = top + j * cellH;
                f.stroke(0).lineWidth(0.6).rect(M, y0, W - 2 * M, cellH, false, true);
                Preview t = Preview.render(p, 0.9, i, 0xFFFFFF);
                double tw = 210, tsc = Math.min(tw / t.width, (cellH - 10) / t.height);
                f.image(t.rgb, t.width, t.height, W - M - t.width * tsc - 6, y0 + 5, t.width * tsc, t.height * tsc);
                int rgb = i < p.threads.size() ? p.threads.get(i).rgb : 0;
                String code = i < p.threads.size() ? p.threads.get(i).code : String.format("%03d", i + 1);
                String name = i < p.threads.size() ? p.threads.get(i).name : "";
                f.fill(rgb).stroke(0x333333).rect(M + 8, y0 + 8, 40, 26, true, true).fill(0).stroke(0);
                String[][] lines = {{"Stop #:", "" + (i + 1)}, {"Element:", "Photo fill"}, {"Code:", code},
                        {"Name:", name}, {"Chart:", hex(rgb)},
                        {"Stitches:", String.format(Locale.ENGLISH, "%,d", st.stopStitches.get(i)[0])},
                        {"Thread used:", String.format(Locale.ENGLISH, "%,.1f m (%,.0f ft)", st.stopThreadM(i), st.stopThreadM(i) * 3.28084)}};
                for (int k = 0; k < lines.length; k++) {
                    double yy = y0 + 16 + k * 11.5;
                    f.text(M + 60, yy, 8.4, false, lines[k][0]);
                    f.text(M + 130, yy, 8.4, false, lines[k][1]);
                }
            }
        }
        pdf.write(out);
    }

    private static void header(PdfWriter.Page pg, String title, Info info, Stats st, double wIn, double hIn, double W) {
        double h = 98;
        pg.stroke(0).fill(0).lineWidth(0.6).rect(M, M, W - 2 * M, h, false, true);
        pg.text(M + 6, M + 18, 15, true, title);
        pg.text(M + 6, M + 31, 8, false, "NSW app - Navyasree Software - Photo Stitch");
        pg.text(M + 6, M + 58, 21, true, "*" + info.designName.toUpperCase(Locale.ENGLISH) + "*");
        pg.text(M + 6, M + 76, 8, false, "Design:");
        pg.text(M + 42, M + 77, 11, true, info.designName);
        pg.text(M + 6, M + 91, 8, false, "Title:");
        double bx = W - M - 150;
        pg.line(bx - 6, M, bx - 6, M + h);
        String[][] r = {{"Stitches:", String.format(Locale.ENGLISH, "%,d", st.stitches)},
                {"Height:", String.format(Locale.ENGLISH, "%.2f in (%.0f mm)", hIn, st.heightMm())},
                {"Width:", String.format(Locale.ENGLISH, "%.2f in (%.0f mm)", wIn, st.widthMm())},
                {"Colors:", "" + st.colors}, {"Colorway:", "Colorway 1"}, {"Machine:", info.machineFormat}};
        for (int i = 0; i < r.length; i++) {
            pg.text(bx, M + 13 + i * 14, 8, false, r[i][0]);
            pg.text(bx + 50, M + 13 + i * 14, 8, false, r[i][1]);
        }
    }

    private static void footer(PdfWriter.Page pg, String saved, String printed, int page, int total, double W, double H) {
        pg.stroke(0).line(M, H - M - 10, W - M, H - M - 10);
        pg.text(M, H - M, 7, false, "Authors:");
        pg.text(M + 90, H - M, 7, false, "Design last saved : " + saved);
        pg.text(M + 290, H - M, 7, false, "Date printed: " + printed);
        pg.textRight(W - M, H - M, 7, false, "Page " + page + " of " + total);
    }

    private static String mm(double v) { return String.format(Locale.ENGLISH, "%.1f mm", v); }
    private static String mm1(double v) { return String.format(Locale.ENGLISH, "%.1f mm", v); }
    private static String hex(int rgb) { return String.format("#%06X", rgb & 0xFFFFFF); }
}
