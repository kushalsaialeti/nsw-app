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
    /** Face area: stricter travel rules. */
    boolean[] face;
    /** Cells where the current thread itself is dense (travel there blends in). */
    boolean[] ownStrong;

    // fill rows of the layer being sewn: direction and spacing (row k lies at v = k * spacing)
    private double rowCa = 1, rowSa = 0, rowSpacing = 0;

    void setRows(double ca, double sa, double spacing) { rowCa = ca; rowSa = sa; rowSpacing = spacing; }

    /** A travel stitch that runs along the fill rows would lie in the groove between two
     *  rows and show as a long line once the fill is sewn over it. Put such a stitch
     *  exactly on a row line instead, where the row sewn later covers it. */
    private void travelTo(double nx, double ny) {
        double dx = nx - x, dy = ny - y, d = Math.hypot(dx, dy);
        double v0 = -x * rowSa + y * rowCa, v1 = -nx * rowSa + ny * rowCa;
        // only a run that really stays within one row's groove (it may cross at most one row
        // line; a run at a slant crosses the rows and is covered anyway)
        if (rowSpacing > 0 && d > 0.8 && Math.abs(v1 - v0) <= rowSpacing) {
            double vs = Math.round((v0 + v1) / 2 / rowSpacing) * rowSpacing;
            double ax = x + (vs - v0) * -rowSa, ay = y + (vs - v0) * rowCa;
            double bx = nx + (vs - v1) * -rowSa, by = ny + (vs - v1) * rowCa;
            if (Math.hypot(ax - x, ay - y) >= s.minStitchMm) stitchTo(ax, ay); else { x = ax; y = ay; p.moveLast(ax, ay); }
            stitchTo(bx, by);
            if (Math.hypot(nx - x, ny - y) >= 1e-6) {
                if (Math.hypot(nx - x, ny - y) >= s.minStitchMm) stitchTo(nx, ny); else { x = nx; y = ny; p.moveLast(nx, ny); }
            }
            return;
        }
        stitchTo(nx, ny);
    }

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

    int routed;
    private int[] seen, from, queue;
    private int stamp;

    /** Can a travel stitch lie over this cell without showing? */
    private boolean cellOk(int i) {
        if (!hide[i]) return false;
        boolean later = coveredLater != null && coveredLater[i];
        if (face != null && face[i] && !later && (ownStrong == null || !ownStrong[i])) return false;
        // over finished stitches only where they are this same thread at high density
        return !(sewn != null && sewn[i] && !later && (ownStrong == null || !ownStrong[i]));
    }

    private boolean lineOk(double x0, double y0, double x1, double y1) {
        double d = Math.hypot(x1 - x0, y1 - y0);
        int n = Math.max(1, (int) Math.ceil(d / (cell * 0.75)));
        for (int k = 1; k < n; k++) {
            int gx = (int) ((x0 + (x1 - x0) * k / n) / cell), gy = (int) ((y0 + (y1 - y0) * k / n) / cell);
            if (gx < 0 || gy < 0 || gx >= gw || gy >= gh || !cellOk(gy * gw + gx)) return false;
        }
        return true;
    }

    /** Breadth-first search for a hidden path on the grid; sews it as a few straight hops. */
    /** True if a move from (x0,y0) can be sewn without a jump (straight or routed), nothing emitted. */
    boolean canReach(double x0, double y0, double x1, double y1) {
        if (canTravel(x0, y0, x1, y1)) return true;
        double d = Math.hypot(x1 - x0, y1 - y0);
        return hide != null && d <= s.routeMaxMm && route(x0, y0, x1, y1, false);
    }

    private boolean route(double x0, double y0, double x1, double y1, boolean emit) {
        int sx = (int) (x0 / cell), sy = (int) (y0 / cell), tx = (int) (x1 / cell), ty = (int) (y1 / cell);
        if (sx < 0 || sy < 0 || tx < 0 || ty < 0 || sx >= gw || sy >= gh || tx >= gw || ty >= gh) return false;
        int margin = (int) Math.ceil(s.routeMarginMm / cell);
        int bx0 = Math.max(0, Math.min(sx, tx) - margin), by0 = Math.max(0, Math.min(sy, ty) - margin);
        int bx1 = Math.min(gw - 1, Math.max(sx, tx) + margin), by1 = Math.min(gh - 1, Math.max(sy, ty) + margin);
        if (seen == null) { seen = new int[gw * gh]; from = new int[gw * gh]; queue = new int[gw * gh]; }
        stamp++;
        int straightCells = Math.max(Math.abs(tx - sx), Math.abs(ty - sy));
        int maxSteps = (int) (straightCells * 2.5) + 8;
        int start = sy * gw + sx, goal = ty * gw + tx;
        int qh = 0, qt = 0;
        queue[qt++] = start; seen[start] = stamp; from[start] = -1;
        int[] depth = this.depth == null || this.depth.length != gw * gh ? (this.depth = new int[gw * gh]) : this.depth;
        depth[start] = 0;
        boolean found = false;
        while (qh < qt) {
            int c = queue[qh++];
            if (c == goal) { found = true; break; }
            if (depth[c] >= maxSteps) continue;
            int cx = c % gw, cy = c / gw;
            for (int dy = -1; dy <= 1; dy++) {
                int yy = cy + dy; if (yy < by0 || yy > by1) continue;
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = cx + dx; if (xx < bx0 || xx > bx1 || (dx == 0 && dy == 0)) continue;
                    int j = yy * gw + xx;
                    if (seen[j] == stamp) continue;
                    if (j != goal && !cellOk(j)) continue;
                    seen[j] = stamp; from[j] = c; depth[j] = depth[c] + 1; queue[qt++] = j;
                }
            }
        }
        if (!found) return false;
        if (!emit) return true;
        // path cells goal -> start
        int len = 0;
        for (int c = goal; c != -1; c = from[c]) len++;
        int[] path = new int[len];
        int k = len - 1;
        for (int c = goal; c != -1; c = from[c]) path[k--] = c;
        // greedy straightening: from each waypoint hop to the farthest path cell still hidden, ≤ 3 mm
        double cx = x0, cy = y0;
        int i = 0;
        while (i < len - 1) {
            int best = i + 1;
            for (int j = len - 1; j > i + 1; j--) {
                double px = (path[j] % gw + 0.5) * cell, py = (path[j] / gw + 0.5) * cell;
                if (Math.hypot(px - cx, py - cy) <= 3.0 && lineOk(cx, cy, px, py)) { best = j; break; }
            }
            double px = best == len - 1 ? x1 : (path[best] % gw + 0.5) * cell;
            double py = best == len - 1 ? y1 : (path[best] / gw + 0.5) * cell;
            travelTo(px, py);
            cx = px; cy = py; i = best;
        }
        if (Math.hypot(x - x1, y - y1) > 1e-6) travelTo(x1, y1);
        return true;
    }

    private int[] depth;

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
            // faces show every stray line: travel there only under a later, covering thread
            if (face != null && face[i] && (coveredLater == null || !coveredLater[i])
                    && (ownStrong == null || !ownStrong[i])) return false;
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
        if (!needJump && d <= s.connectMm && (hide == null || hiddenPath(x, y, nx, ny))) { travelTo(nx, ny); return; }
        if (!needJump && d <= s.maxTravelMm && hiddenPath(x, y, nx, ny)) {
            travels++; travelTo(nx, ny); return;
        }
        // no straight hidden line: look for a hidden detour (like a digitiser routing
        // travel under the fill) before falling back to a jump
        if (!needJump && hide != null && d <= s.routeMaxMm && route(x, y, nx, ny, true)) {
            travels++; routed++; return;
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
