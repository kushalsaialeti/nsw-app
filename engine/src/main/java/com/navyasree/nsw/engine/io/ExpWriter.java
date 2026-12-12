package com.navyasree.nsw.engine.io;

import com.navyasree.nsw.engine.Pattern;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Melco EXP writer: 2-byte signed moves in 0.1 mm (±127), 0x80-prefixed
 *  control codes for jump, trim and colour change. */
public final class ExpWriter {
    private ExpWriter() {}

    public static void write(Pattern p, OutputStream out) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(p.size() * 2 + 64);
        int cx = 0, cy = 0;
        for (int i = 0; i < p.size(); i++) {
            byte c = p.cmd(i);
            int tx = Math.round(p.x(i) * 10), ty = Math.round(-p.y(i) * 10);
            switch (c) {
                case Pattern.STITCH:
                case Pattern.JUMP: {
                    int dx = tx - cx, dy = ty - cy;
                    int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / 127.0));
                    int px = cx, py = cy;
                    for (int k = 1; k <= steps; k++) {
                        int nx = cx + (int) Math.round((double) dx * k / steps);
                        int ny = cy + (int) Math.round((double) dy * k / steps);
                        if (c == Pattern.JUMP || k < steps) { b.write(0x80); b.write(0x04); }
                        b.write((byte) (nx - px)); b.write((byte) (ny - py));
                        px = nx; py = ny;
                    }
                    cx = tx; cy = ty;
                    break;
                }
                case Pattern.TRIM:
                    b.write(0x80); b.write(0x80); b.write(0x07); b.write(0x00);
                    break;
                case Pattern.COLOR_CHANGE:
                    b.write(0x80); b.write(0x01); b.write(0x00); b.write(0x00);
                    break;
                default:
                    break;
            }
        }
        b.writeTo(out);
    }
}
