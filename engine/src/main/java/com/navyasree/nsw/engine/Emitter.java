package com.navyasree.nsw.engine;

/** Turns "go here" / "sew to here" requests into machine commands:
 *  travel stitches for short moves, jumps for medium ones, trims with lock
 *  stitches for long ones, and splitting of long stitches. */
final class Emitter {
    private final Pattern p;
    private final Settings s;
    private boolean has;          // do we have a needle position yet?
    private boolean needJump = true;
    private double x, y, lx, ly;  // current and previous needle position

    Emitter(Pattern p, Settings s) { this.p = p; this.s = s; }

    boolean hasPos() { return has; }
    double x() { return x; }
    double y() { return y; }

    void moveTo(double nx, double ny) {
        double d = has ? Math.hypot(nx - x, ny - y) : Double.MAX_VALUE;
        if (!needJump && d < 1e-3) return;
        if (!needJump && d <= s.connectMm) { stitchTo(nx, ny); return; }
        if (has && !needJump && d > s.trimMm) { tieOff(); p.add(Pattern.TRIM, x, y); }
        p.add(Pattern.JUMP, nx, ny);
        lx = x; ly = y; x = nx; y = ny; has = true;
        boolean trimmed = needJump || d > s.trimMm;
        needJump = false;
        p.add(Pattern.STITCH, nx, ny);
        if (trimmed) tieIn();
    }

    void stitchTo(double nx, double ny) {
        if (!has) { moveTo(nx, ny); return; }
        double d = Math.hypot(nx - x, ny - y);
        if (d < s.minStitchMm) return;
        int parts = (int) Math.ceil(d / (s.stitchMm * 1.5));
        for (int k = 1; k <= parts; k++) {
            double tx = x + (nx - x) * k / parts, ty = y + (ny - y) * k / parts;
            p.add(Pattern.STITCH, tx, ty);
        }
        lx = x; ly = y; x = nx; y = ny;
    }

    void colorChange() {
        if (has) { tieOff(); p.add(Pattern.TRIM, x, y); }
        p.add(Pattern.COLOR_CHANGE, x, y);
        needJump = true;
    }

    void finish() {
        if (has) { tieOff(); p.add(Pattern.TRIM, x, y); }
        p.add(Pattern.END, x, y);
    }

    private void tieIn() {
        if (!s.tieStitches) return;
        double t = 0.5;
        p.add(Pattern.STITCH, x + t, y);
        p.add(Pattern.STITCH, x, y);
    }

    private void tieOff() {
        if (!s.tieStitches) return;
        double dx = x - lx, dy = y - ly, d = Math.hypot(dx, dy);
        if (d < 1e-6) { dx = 1; dy = 0; d = 1; }
        double t = 0.5;
        p.add(Pattern.STITCH, x - dx / d * t, y - dy / d * t);
        p.add(Pattern.STITCH, x, y);
    }
}
