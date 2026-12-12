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

    // cells where a travel line is hidden (own colour, or sewn over later by a darker thread)
    private boolean[] hide; private int gw, gh; private double cell;
    int travels, jumps, trims;

    Emitter(Pattern p, Settings s) { this.p = p; this.s = s; }

    // cells this colour has already sewn: a travel run over them would sit on top and show
    private boolean[] sewn;
    // cells a later, darker thread covers almost completely: travel there is always hidden
    private boolean[] coveredLater;

    void setHiddenArea(boolean[] hide, int gw, int gh, double cell) {
        setHiddenArea(hide, null, gw, gh, cell);
    }

    void setHiddenArea(boolean[] hide, boolean[] coveredLater, int gw, int gh, double cell) {
        this.hide = hide; this.coveredLater = coveredLater; this.gw = gw; this.gh = gh; this.cell = cell;
        this.sewn = new boolean[gw * gh];
    }

    private void markSewn(double x0, double y0, double x1, double y1) {
        if (sewn == null) return;
        double d = Math.hypot(x1 - x0, y1 - y0);
        int n = Math.max(1, (int) Math.ceil(d / (cell * 0.75)));
        for (int k = 0; k <= n; k++) {
            int gx = (int) ((x0 + (x1 - x0) * k / n) / cell), gy = (int) ((y0 + (y1 - y0) * k / n) / cell);
            if (gx >= 0 && gy >= 0 && gx < gw && gy < gh) sewn[gy * gw + gx] = true;
        }
    }

    boolean canTravel(double x0, double y0, double x1, double y1) {
        double d = Math.hypot(x1 - x0, y1 - y0);
        return d <= s.freeTravelMm || (d <= s.maxTravelMm && (hide == null ? d <= s.connectMm : hiddenPath(x0, y0, x1, y1)));
    }

    private boolean hiddenPath(double x0, double y0, double x1, double y1) {
        if (hide == null) return false;
        double d = Math.hypot(x1 - x0, y1 - y0);
        int n = (int) Math.ceil(d / (cell * 0.75));
        double overSewn = 0, stepLen = d / Math.max(1, n);
        for (int k = 1; k < n; k++) {
            double x = x0 + (x1 - x0) * k / n, y = y0 + (y1 - y0) * k / n;
            int gx = (int) (x / cell), gy = (int) (y / cell);
            if (gx < 0 || gy < 0 || gx >= gw || gy >= gh || !hide[gy * gw + gx]) return false;
            int i = gy * gw + gx;
            if (sewn != null && sewn[i] && (coveredLater == null || !coveredLater[i])) {
                overSewn += stepLen;
                if (overSewn > s.maxTravelOverSewnMm) return false;
            }
        }
        return true;
    }

    boolean hasPos() { return has; }
    double x() { return x; }
    double y() { return y; }

    void moveTo(double nx, double ny) {
        double d = has ? Math.hypot(nx - x, ny - y) : Double.MAX_VALUE;
        if (!needJump && d < 1e-3) return;
        // tiny hops (next row) are always sewn; longer ones only if they stay hidden
        if (!needJump && d <= s.freeTravelMm) { stitchTo(nx, ny); return; }
        if (!needJump && d <= s.connectMm && (hide == null || hiddenPath(x, y, nx, ny))) { stitchTo(nx, ny); return; }
        if (!needJump && d <= s.maxTravelMm && hiddenPath(x, y, nx, ny)) {
            travels++; stitchTo(nx, ny); return;
        }
        jumps++;
        if (has && !needJump && d > s.trimMm) { tieOff(); p.add(Pattern.TRIM, x, y); trims++; }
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
        markSewn(x, y, nx, ny);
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
