package com.navyasree.nsw.engine;

import java.util.ArrayList;
import java.util.List;

/** Production numbers for the worksheet, measured on the finished pattern. */
public final class Stats {
    /** Top thread used per mm of stitch path (covers take-up through fabric). Calibrated
     *  on a Wilcom worksheet of a similar photo design. */
    public static final double THREAD_FACTOR = 2.35;
    public static final double BOBBIN_FACTOR = 0.344;

    public int stitches, trims, jumps, colors, colorChanges;
    public double maxStitch, minStitch = Double.MAX_VALUE, maxJump;
    public double left, right, up, down, endX, endY, pathMm;
    public final List<int[]> stopStitches = new ArrayList<>();   // [stitches]
    public final List<Double> stopPath = new ArrayList<>();

    public double widthMm() { return left + right; }
    public double heightMm() { return up + down; }
    public double threadM() { return pathMm * THREAD_FACTOR / 1000.0; }
    public double bobbinM() { return threadM() * BOBBIN_FACTOR; }
    public double stopThreadM(int i) { return stopPath.get(i) * THREAD_FACTOR / 1000.0; }

    public static Stats of(Pattern p) {
        Stats s = new Stats();
        double[] e = p.extents();
        s.left = -e[0]; s.right = e[2]; s.up = -e[1]; s.down = e[3];
        int curSt = 0; double curPath = 0;
        boolean prevStitch = false; double px = 0, py = 0;
        for (int i = 0; i < p.size(); i++) {
            byte c = p.cmd(i);
            double x = p.x(i), y = p.y(i);
            switch (c) {
                case Pattern.STITCH: {
                    s.stitches++; curSt++;
                    if (prevStitch) {
                        double d = Math.hypot(x - px, y - py);
                        if (d > 0.05) {
                            curPath += d;
                            s.maxStitch = Math.max(s.maxStitch, d);
                            s.minStitch = Math.min(s.minStitch, d);
                        }
                    }
                    prevStitch = true; px = x; py = y;
                    break;
                }
                case Pattern.JUMP:
                    s.jumps++;
                    s.maxJump = Math.max(s.maxJump, Math.min(12.1, Math.hypot(x - px, y - py)));
                    prevStitch = true; px = x; py = y;   // the needle lands here
                    break;
                case Pattern.TRIM:
                    s.trims++; prevStitch = false;
                    break;
                case Pattern.COLOR_CHANGE:
                    s.stopStitches.add(new int[]{curSt}); s.stopPath.add(curPath);
                    curSt = 0; curPath = 0; s.colorChanges++; prevStitch = false;
                    break;
                default:
                    break;
            }
            if (c == Pattern.STITCH || c == Pattern.JUMP) { s.endX = x; s.endY = y; }
        }
        s.stopStitches.add(new int[]{curSt}); s.stopPath.add(curPath);
        s.colors = s.stopStitches.size();
        for (double d : s.stopPath) s.pathMm += d;
        if (s.minStitch == Double.MAX_VALUE) s.minStitch = 0;
        return s;
    }
}
