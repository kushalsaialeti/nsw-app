package com.navyasree.nsw.engine;

import java.util.ArrayList;
import java.util.List;

/** The finished design: a list of needle commands in millimetres (x right,
 *  y down, centred on the design) and the thread used for each colour stop. */
public final class Pattern {
    public static final byte STITCH = 0, JUMP = 1, TRIM = 2, COLOR_CHANGE = 3, END = 4;

    public static final class Thread {
        public final int rgb; public final String code; public final String name;
        public Thread(int rgb, String code, String name) { this.rgb = rgb; this.code = code; this.name = name; }
        public String hex() { return String.format("#%06X", rgb & 0xFFFFFF); }
    }

    public String name = "design";
    public final List<Thread> threads = new ArrayList<>();
    private byte[] cmd = new byte[1 << 16];
    private float[] xs = new float[1 << 16], ys = new float[1 << 16];
    private int size;

    public int size() { return size; }
    public byte cmd(int i) { return cmd[i]; }
    public float x(int i) { return xs[i]; }
    public float y(int i) { return ys[i]; }

    public void add(byte c, double x, double y) {
        if (size == cmd.length) {
            int n = size * 2;
            cmd = java.util.Arrays.copyOf(cmd, n);
            xs = java.util.Arrays.copyOf(xs, n);
            ys = java.util.Arrays.copyOf(ys, n);
        }
        cmd[size] = c; xs[size] = (float) x; ys[size] = (float) y; size++;
    }

    /** Nudges the last needle position (a fraction of a millimetre, to line a stitch up). */
    void moveLast(double x, double y) {
        if (size == 0) return;
        xs[size - 1] = (float) x; ys[size - 1] = (float) y;
    }

    public double lastX() { return size == 0 ? 0 : xs[size - 1]; }
    public double lastY() { return size == 0 ? 0 : ys[size - 1]; }

    /** Copy of p moved so the centre of its extents is (0,0). */
    public static Pattern centred(Pattern p) { return centred(p, 0); }

    /** Copy of p moved so the centre of its extents is (0,0), with every point put on the
     *  0.1 mm grid that DST, EXP and PES files use. A stitch that comes out shorter than
     *  minMm on that grid is dropped (a machine sews it as a knot or a thread break), unless
     *  it is the first stitch after a jump, trim or colour change. */
    public static Pattern centred(Pattern p, double minMm) {
        double[] e = p.extents();
        double cx = Math.round((e[0] + e[2]) * 5) / 10.0, cy = Math.round((e[1] + e[3]) * 5) / 10.0;
        Pattern q = new Pattern();
        q.name = p.name;
        q.threads.addAll(p.threads);
        long lx = 0, ly = 0;
        byte lc = -1;
        for (int i = 0; i < p.size; i++) {
            long gx = Math.round((p.xs[i] - cx) * 10), gy = Math.round((p.ys[i] - cy) * 10);
            if (minMm > 0 && p.cmd[i] == STITCH && lc == STITCH
                    && Math.hypot(gx - lx, gy - ly) < minMm * 10 - 1e-6) continue;
            q.add(p.cmd[i], gx / 10.0, gy / 10.0);
            if (p.cmd[i] == STITCH || p.cmd[i] == JUMP) { lx = gx; ly = gy; }
            lc = p.cmd[i];
        }
        return q;
    }

    /** [minX, minY, maxX, maxY] over stitches and jumps, mm. */
    public double[] extents() {
        double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = -Double.MAX_VALUE, d = -Double.MAX_VALUE;
        for (int i = 0; i < size; i++) {
            if (cmd[i] != STITCH && cmd[i] != JUMP) continue;
            a = Math.min(a, xs[i]); b = Math.min(b, ys[i]); c = Math.max(c, xs[i]); d = Math.max(d, ys[i]);
        }
        if (a == Double.MAX_VALUE) return new double[4];
        return new double[]{a, b, c, d};
    }
}
