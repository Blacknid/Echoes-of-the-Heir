package gfx.geom;

/**
 * Cone (circular-sector) hitbox: apex at a point, extending {@code radius} px toward
 * {@code centerAngle} (radians, atan2 convention, 0=+X/right, +PI/2=+Y/down under the yDown
 * camera) with a total angular spread of {@code halfAngle*2}. Modeled as an {@link IntPolygon}
 * triangle fan (apex + arc points) so it is drawable via the existing
 * {@code GdxRenderer.fill(Shape)}/{@code draw(Shape)} IntPolygon dispatch with no renderer
 * changes, and so broad-phase {@code intersects(Rect)} reuses IntPolygon's vertex/edge sampling.
 * {@link #contains} is overridden with exact sector math (radius + angle test) rather than the
 * fan's even-odd approximation, since precise hit-detection matters more than the fan does here.
 */
public class Cone extends IntPolygon {

    public final double apexX, apexY;
    public final double radius;
    public final double centerAngle; // radians
    public final double halfAngle;   // radians, half of total spread

    private static final int ARC_SEGMENTS = 10;

    public Cone(double apexX, double apexY, double radius, double centerAngle, double halfAngle) {
        super(new int[ARC_SEGMENTS + 2], new int[ARC_SEGMENTS + 2], ARC_SEGMENTS + 2);
        this.apexX = apexX; this.apexY = apexY;
        this.radius = radius; this.centerAngle = centerAngle; this.halfAngle = halfAngle;

        xpoints[0] = (int) Math.round(apexX);
        ypoints[0] = (int) Math.round(apexY);
        for (int i = 0; i <= ARC_SEGMENTS; i++) {
            double t = -halfAngle + (2 * halfAngle) * i / (double) ARC_SEGMENTS;
            double a = centerAngle + t;
            xpoints[i + 1] = (int) Math.round(apexX + radius * Math.cos(a));
            ypoints[i + 1] = (int) Math.round(apexY + radius * Math.sin(a));
        }
    }

    // ── Exact overlap: what the swing touches, it touches everywhere, not only at corners ──

    @Override public boolean intersects(double rx, double ry, double rw, double rh) {
        if (rw <= 0 || rh <= 0) return false;
        return touches(new double[]{rx, rx + rw, rx + rw, rx}, new double[]{ry, ry, ry + rh, ry + rh}, 4);
    }

    /** Whether it overlaps a polygon whose corners are moved by dx, dy. */
    public boolean touches(IntPolygon p, int dx, int dy) {
        double[] xs = new double[p.npoints], ys = new double[p.npoints];
        for (int i = 0; i < p.npoints; i++) {
            xs[i] = p.xpoints[i] + dx;
            ys[i] = p.ypoints[i] + dy;
        }
        return touches(xs, ys, p.npoints);
    }

    /** Whether it overlaps any shape of the map. */
    public boolean touches(Shape s) {
        if (s instanceof Rect r) return intersects(r.x, r.y, r.width, r.height);
        if (s instanceof Polygon p) return touches(p.xs, p.ys, p.n);
        if (s instanceof IntPolygon p) return touches(p, 0, 0);
        Rect b = getBounds();
        if (!s.intersects(b.x, b.y, b.width, b.height)) return false;
        if (s.contains(apexX, apexY)) return true;
        for (double d = 4; d < radius + 4; d += 4) {
            int n = Math.max(1, (int) (halfAngle * d / 4));
            double r = Math.min(d, radius);
            for (int i = -n; i <= n; i++) {
                double a = centerAngle + halfAngle * i / n;
                if (s.contains(apexX + Math.cos(a) * r, apexY + Math.sin(a) * r)) return true;
            }
        }
        return false;
    }

    private boolean touches(double[] xs, double[] ys, int n) {
        if (n == 0) return false;
        boolean apexInside = false;
        double lx = Math.cos(centerAngle - halfAngle) * radius, ly = Math.sin(centerAngle - halfAngle) * radius;
        double rx = Math.cos(centerAngle + halfAngle) * radius, ry = Math.sin(centerAngle + halfAngle) * radius;
        boolean whole = halfAngle >= Math.PI;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            if (contains(xs[i], ys[i])) return true;
            double ax = xs[j] - apexX, ay = ys[j] - apexY, bx = xs[i] - apexX, by = ys[i] - apexY; // seen from the apex
            if ((ay > 0) != (by > 0) && 0 < ax + (0 - ay) / (by - ay) * (bx - ax)) apexInside = !apexInside;
            if (!whole && (crosses(ax, ay, bx, by, lx, ly) || crosses(ax, ay, bx, by, rx, ry))) return true;
            // where the edge comes nearest, and where it goes through the arc
            double ex = bx - ax, ey = by - ay, len = ex * ex + ey * ey;
            if (len == 0) continue;
            double near = -(ax * ex + ay * ey) / len;
            double px = ax + ex * near, py = ay + ey * near, left = radius * radius - px * px - py * py;
            if (left < 0) continue;
            double half = Math.sqrt(left / len);
            for (double t : new double[]{near, near - half + 1e-9, near + half - 1e-9}) {
                if (t >= 0 && t <= 1 && contains(apexX + ax + ex * t, apexY + ay + ey * t)) return true;
            }
        }
        return apexInside;
    }

    /** Whether the line a-b crosses the one from the apex to c. */
    private static boolean crosses(double ax, double ay, double bx, double by, double cx, double cy) {
        double a = cx * ay - cy * ax, b = cx * by - cy * bx;
        if ((a > 0) == (b > 0)) return false;
        double t = a / (a - b), x = ax + (bx - ax) * t, y = ay + (by - ay) * t, along = x * cx + y * cy;
        return along >= 0 && along <= cx * cx + cy * cy;
    }

    private static double wrapPi(double a) {
        while (a > Math.PI)  a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    /** Exact sector containment (distance + angle), independent of the fan approximation. */
    @Override public boolean contains(double px, double py) {
        double dx = px - apexX, dy = py - apexY;
        double distSq = dx * dx + dy * dy;
        if (distSq > radius * radius) return false;
        if (distSq == 0) return true;
        double delta = Math.abs(wrapPi(Math.atan2(dy, dx) - centerAngle));
        return delta <= halfAngle;
    }
}
