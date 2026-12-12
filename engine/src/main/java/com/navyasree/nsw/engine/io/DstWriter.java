package com.navyasree.nsw.engine.io;

import com.navyasree.nsw.engine.Pattern;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Tajima DST writer. 512-byte text header, then 3-byte records of moves in
 *  0.1 mm (max ±12.1 mm per record). A trim is written as three short jumps,
 *  which is how Tajima-compatible machines recognise it. */
public final class DstWriter {
    private DstWriter() {}

    public static void write(Pattern p, OutputStream out) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(p.size() * 3 + 64);
        int records = 0, colorChanges = 0;
        int cx = 0, cy = 0;               // current position, 0.1 mm, y up
        int minX = 0, maxX = 0, minY = 0, maxY = 0;
        for (int i = 0; i < p.size(); i++) {
            byte c = p.cmd(i);
            int tx = Math.round(p.x(i) * 10), ty = Math.round(-p.y(i) * 10);
            switch (c) {
                case Pattern.STITCH:
                case Pattern.JUMP: {
                    int dx = tx - cx, dy = ty - cy;
                    int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / 121.0));
                    int px = cx, py = cy;
                    for (int k = 1; k <= steps; k++) {
                        int nx = cx + (int) Math.round((double) dx * k / steps);
                        int ny = cy + (int) Math.round((double) dy * k / steps);
                        boolean last = k == steps;
                        // a long stitch is split into jumps followed by the final stitch
                        body.write(encode(nx - px, ny - py, (c == Pattern.STITCH && last) ? 0x03 : 0x83), 0, 3);
                        records++; px = nx; py = ny;
                    }
                    cx = tx; cy = ty;
                    minX = Math.min(minX, cx); maxX = Math.max(maxX, cx);
                    minY = Math.min(minY, cy); maxY = Math.max(maxY, cy);
                    break;
                }
                case Pattern.TRIM:
                    body.write(encode(2, 2, 0x83), 0, 3);
                    body.write(encode(-4, -4, 0x83), 0, 3);
                    body.write(encode(2, 2, 0x83), 0, 3);
                    records += 3;
                    break;
                case Pattern.COLOR_CHANGE:
                    body.write(encode(0, 0, 0xC3), 0, 3);
                    records++; colorChanges++;
                    break;
                case Pattern.END:
                default:
                    break;
            }
        }
        body.write(new byte[]{0, 0, (byte) 0xF3}, 0, 3);
        records++;

        StringBuilder h = new StringBuilder();
        String label = p.name == null ? "design" : p.name;
        if (label.length() > 16) label = label.substring(0, 16);
        h.append(String.format("LA:%-16s\r", label));
        h.append(String.format("ST:%7d\r", records));
        h.append(String.format("CO:%3d\r", colorChanges));
        h.append(String.format("+X:%5d\r", maxX));
        h.append(String.format("-X:%5d\r", -minX));
        h.append(String.format("+Y:%5d\r", maxY));
        h.append(String.format("-Y:%5d\r", -minY));
        h.append(String.format("AX:%s%5d\r", cx < 0 ? "-" : "+", Math.abs(cx)));
        h.append(String.format("AY:%s%5d\r", cy < 0 ? "-" : "+", Math.abs(cy)));
        h.append("MX:+    0\rMY:+    0\rPD:******\r");
        byte[] head = new byte[512];
        java.util.Arrays.fill(head, (byte) ' ');
        byte[] hb = h.toString().getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(hb, 0, head, 0, hb.length);
        head[hb.length] = 0x1A;
        out.write(head);
        body.writeTo(out);
    }

    static byte[] encode(int x, int y, int flags) {
        int b0 = 0, b1 = 0, b2 = 0;
        if (x > 40) { b2 |= 0x04; x -= 81; }
        if (x < -40) { b2 |= 0x08; x += 81; }
        if (x > 13) { b1 |= 0x04; x -= 27; }
        if (x < -13) { b1 |= 0x08; x += 27; }
        if (x > 4) { b0 |= 0x04; x -= 9; }
        if (x < -4) { b0 |= 0x08; x += 9; }
        if (x > 1) { b1 |= 0x01; x -= 3; }
        if (x < -1) { b1 |= 0x02; x += 3; }
        if (x > 0) { b0 |= 0x01; }
        if (x < 0) { b0 |= 0x02; }
        if (y > 40) { b2 |= 0x20; y -= 81; }
        if (y < -40) { b2 |= 0x10; y += 81; }
        if (y > 13) { b1 |= 0x20; y -= 27; }
        if (y < -13) { b1 |= 0x10; y += 27; }
        if (y > 4) { b0 |= 0x20; y -= 9; }
        if (y < -4) { b0 |= 0x10; y += 9; }
        if (y > 1) { b1 |= 0x80; y -= 3; }
        if (y < -1) { b1 |= 0x40; y += 3; }
        if (y > 0) { b0 |= 0x80; }
        if (y < 0) { b0 |= 0x40; }
        b2 |= flags;
        return new byte[]{(byte) b0, (byte) b1, (byte) b2};
    }
}
