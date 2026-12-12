package com.navyasree.nsw.engine.io;

import com.navyasree.nsw.engine.Pattern;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Brother / Baby Lock PES (version 1, PEC section only, which is what the
 *  machines read). Thread colours are matched to the 64-colour PEC chart,
 *  each design thread getting its own chart slot. Format details follow the
 *  open-source pyembroidery project (MIT licence). */
public final class PesWriter {
    private PesWriter() {}

    /** PEC chart colours, index 1..64. */
    static final int[] PEC = {0x0E1F7C, 0x0A55A3, 0x008777, 0x4B6BAF, 0xED171F, 0xD15C00, 0x913697, 0xE49ACB, 0x915FAC, 0x9ED67D, 0xE8A900, 0xFEBA35, 0xFFFF00, 0x70BC1F, 0xBA9800, 0xA8A8A8, 0x7D6F00, 0xFFFFB3, 0x4F5556, 0x000000, 0x0B3D91, 0x770176, 0x293133, 0x2A1301, 0xF64A8A, 0xB27624, 0xFCBBC5, 0xFE370F, 0xF0F0F0, 0x6A1C8A, 0xA8DDC4, 0x2584BB, 0xFEB343, 0xFFF36B, 0xD0A660, 0xD15400, 0x66BA49, 0x134A46, 0x878787, 0xD8CCC6, 0x435607, 0xFDD9DE, 0xF993BC, 0x003822, 0xB2AFD4, 0x686AB0, 0xEFE3B9, 0xF73866, 0xB54B64, 0x132B1A, 0xC70156, 0xFE9E32, 0xA8DEEB, 0x00673E, 0x4E2990, 0x2F7E20, 0xFFCCCC, 0xFFD911, 0x095BA6, 0xF0F970, 0xE3F35B, 0xFF9900, 0xFFF08D, 0xFFC8C8};

    private static final int[] BLANK = {0,0,0,0,0,0,240,255,255,255,255,15,8,0,0,0,0,16,4,0,0,0,0,32,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,2,0,0,0,0,64,4,0,0,0,0,32,8,0,0,0,0,16,240,255,255,255,255,15,0,0,0,0,0,0};

    public static void write(Pattern p, OutputStream out) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(p.size() * 2 + 4096);
        b.write("#PES0001".getBytes(StandardCharsets.US_ASCII));
        b.write(new byte[]{0x16, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        writePec(p, b);
        b.writeTo(out);
    }

    static void writePec(Pattern p, ByteArrayOutputStream b) throws IOException {
        // ---- header (512 bytes) ----
        String name = p.name == null ? "NSW" : p.name;
        if (name.length() > 8) name = name.substring(0, 8);
        b.write(String.format("LA:%-16s\r", name).getBytes(StandardCharsets.US_ASCII));
        for (int i = 0; i < 12; i++) b.write(0x20);
        b.write(0xFF); b.write(0x00);
        b.write(6); b.write(38);                  // icon stride (48/8) and height
        for (int i = 0; i < 12; i++) b.write(0x20);
        int[] idx = paletteIndices(p);
        int n = idx.length;
        b.write(n - 1);
        for (int v : idx) b.write(v);
        for (int i = n; i < 463; i++) b.write(0x20);

        // ---- stitch block ----
        double[] e = p.extents();
        ByteArrayOutputStream s = new ByteArrayOutputStream(p.size() * 2);
        encode(p, s);
        int len = 16 + s.size();   // block header (16 bytes) + stitches
        b.write(0); b.write(0);
        b.write(len & 255); b.write((len >> 8) & 255); b.write((len >> 16) & 255);
        b.write(0x31); b.write(0xFF); b.write(0xF0);
        le16(b, (int) Math.round((e[2] - e[0]) * 10));
        le16(b, (int) Math.round((e[3] - e[1]) * 10));
        le16(b, 0x1E0); le16(b, 0x1B0);
        s.writeTo(b);

        // ---- icons: whole design, then one per colour ----
        b.write(icon(p, e, -1));
        for (int c = 0; c < n; c++) b.write(icon(p, e, c));
    }

    private static void encode(Pattern p, ByteArrayOutputStream f) {
        boolean colorTwo = true, jumping = true, trimmed = true;
        int xx = 0, yy = 0;
        for (int i = 0; i < p.size(); i++) {
            byte c = p.cmd(i);
            if (c == Pattern.TRIM) { trimmed = true; continue; }
            if (c == Pattern.END) break;
            int x = Math.round(p.x(i) * 10), y = Math.round(p.y(i) * 10);
            if (c == Pattern.COLOR_CHANGE) {
                if (jumping) { stitch(f, 0, 0); jumping = false; }
                f.write(0xFE); f.write(0xB0); f.write(colorTwo ? 2 : 1);
                colorTwo = !colorTwo;
                trimmed = true;
                continue;
            }
            int dx = x - xx, dy = y - yy;
            final int bx = xx, by = yy;
            if (c == Pattern.JUMP) {
                // PEC long values reach ±2047 (204.7 mm); split longer moves
                int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / 2000.0));
                for (int k = 1; k <= steps; k++) {
                    int nx = bx + (int) Math.round((double) dx * k / steps), ny = by + (int) Math.round((double) dy * k / steps);
                    int flag = trimmed ? 0x20 : 0x10;
                    longVal(f, nx - xx, flag); longVal(f, ny - yy, flag);
                    xx = nx; yy = ny;
                }
                jumping = true; trimmed = false;
                continue;
            }
            // stitch
            if (jumping) { if (dx != 0 && dy != 0) stitch(f, 0, 0); jumping = false; }
            int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / 2000.0));
            for (int k = 1; k <= steps; k++) {
                int nx = bx + (int) Math.round((double) dx * k / steps), ny = by + (int) Math.round((double) dy * k / steps);
                stitch(f, nx - xx, ny - yy);
                xx = nx; yy = ny;
            }
            trimmed = false;
        }
        f.write(0xFF);
    }

    private static void stitch(ByteArrayOutputStream f, int dx, int dy) { value(f, dx); value(f, dy); }

    private static void value(ByteArrayOutputStream f, int v) {
        if (v > -64 && v < 63) f.write(v & 0x7F);
        else longVal(f, v, 0);
    }

    private static void longVal(ByteArrayOutputStream f, int v, int flag) {
        v &= 0x0FFF;
        v |= 0x8000;
        v |= flag << 8;
        f.write((v >> 8) & 0xFF); f.write(v & 0xFF);
    }

    private static void le16(ByteArrayOutputStream b, int v) { b.write(v & 255); b.write((v >> 8) & 255); }

    /** Unique nearest PEC chart slot (1..64) for each design thread. */
    static int[] paletteIndices(Pattern p) {
        int n = Math.max(1, p.threads.size());
        int[] out = new int[n];
        boolean[] used = new boolean[PEC.length];
        for (int t = 0; t < n; t++) {
            int rgb = p.threads.isEmpty() ? 0 : p.threads.get(t).rgb;
            int best = -1; long bd = Long.MAX_VALUE;
            for (int pass = 0; pass < 2 && best < 0; pass++)
                for (int k = 0; k < PEC.length; k++) {
                    if (pass == 0 && used[k]) continue;
                    long d = dist(rgb, PEC[k]);
                    if (d < bd) { bd = d; best = k; }
                }
            used[best] = true;
            out[t] = best + 1;
        }
        return out;
    }

    private static long dist(int a, int b) {
        long dr = ((a >> 16) & 255) - ((b >> 16) & 255), dg = ((a >> 8) & 255) - ((b >> 8) & 255), db = (a & 255) - (b & 255);
        long rm = (((a >> 16) & 255) + ((b >> 16) & 255)) / 2;
        return (((512 + rm) * dr * dr) >> 8) + 4 * dg * dg + (((767 - rm) * db * db) >> 8);
    }

    /** 48x38 1-bit icon of the design (stop = -1) or of one colour stop. */
    private static byte[] icon(Pattern p, double[] e, int stop) {
        byte[] g = new byte[BLANK.length];
        for (int i = 0; i < g.length; i++) g[i] = (byte) BLANK[i];
        double w = Math.max(1, e[2] - e[0]), h = Math.max(1, e[3] - e[1]);
        int buffer = stop < 0 ? 4 : 5;
        double scale = Math.min((48 - buffer) / w, (38 - buffer) / h);
        double cx = (e[0] + e[2]) / 2, cy = (e[1] + e[3]) / 2;
        int cur = 0;
        for (int i = 0; i < p.size(); i++) {
            byte c = p.cmd(i);
            if (c == Pattern.COLOR_CHANGE) { cur++; continue; }
            if (c != Pattern.STITCH || (stop >= 0 && cur != stop)) continue;
            int x = (int) ((p.x(i) - cx) * scale + 24), y = (int) ((p.y(i) - cy) * scale + 19);
            if (x < 0 || y < 0 || x >= 48 || y >= 38) continue;
            g[y * 6 + x / 8] |= (byte) (1 << (x % 8));
        }
        return g;
    }
}
