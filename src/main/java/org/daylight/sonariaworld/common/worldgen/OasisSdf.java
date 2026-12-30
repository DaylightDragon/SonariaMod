package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;

/**
 * Smooth signed-distance-field builder for the Oasis rock mass. All tower bodies, roots, supports, bridge arches,
 * canopy domes/saddles and erosion cuts are combined with smooth union / smooth subtraction, then sampled per block
 * column to produce vertical solid intervals. This gives marching-cubes-like organic blending between shapes
 * instead of separate stacked primitives and planar pads.
 */
final class OasisSdf {
    private static final int ELLIPSOID = 0;
    private static final int CAPSULE = 1;
    private static final int FRUSTUM = 2;

    static final class Shape {
        int kind;
        double cx, cy, cz;
        double rx, ry, rz;
        double ax, ay, az;
        double bx, by, bz;
        double rx0, rz0, rx1, rz1;
        double cos = 1.0, sin = 0.0;
        double lobeAmp, phase, phase2;
        double tiltX, tiltZ;
        double minX, minY, minZ, maxX, maxY, maxZ;
        boolean subtract;
    }

    private final List<Shape> shapes = new ArrayList<>();
    private final double smoothK;
    private final double cutK;
    private final double noiseAmp;

    OasisSdf(double smoothK, double noiseAmp) {
        this.smoothK = smoothK;
        this.cutK = Math.max(1.0, smoothK * 0.75);
        this.noiseAmp = noiseAmp;
    }

    int size() {
        return this.shapes.size();
    }

    private void updateBounds(Shape s) {
        if (s.kind == ELLIPSOID) {
            double horiz = Math.max(s.rx, s.rz) * (1.0 + s.lobeAmp * 1.8) + 0.6;
            double tilt = Math.max(Math.abs(s.tiltX), Math.abs(s.tiltZ)) * (horiz + Math.abs(s.ry));
            s.minX = s.cx - horiz;
            s.maxX = s.cx + horiz;
            s.minZ = s.cz - horiz;
            s.maxZ = s.cz + horiz;
            s.minY = s.cy - s.ry - tilt - 0.8;
            s.maxY = s.cy + s.ry + tilt + 0.8;
        } else if (s.kind == CAPSULE) {
            double r = Math.max(s.rx, s.rz) + 0.8;
            s.minX = Math.min(s.ax, s.bx) - r;
            s.maxX = Math.max(s.ax, s.bx) + r;
            s.minZ = Math.min(s.az, s.bz) - r;
            s.maxZ = Math.max(s.az, s.bz) + r;
            s.minY = Math.min(s.ay, s.by) - r;
            s.maxY = Math.max(s.ay, s.by) + r;
        } else {
            double maxR = Math.max(Math.max(s.rx0, s.rz0), Math.max(s.rx1, s.rz1));
            double r = maxR * (1.0 + s.lobeAmp * 1.8) + 0.8;
            s.minX = Math.min(s.ax, s.bx) - r;
            s.maxX = Math.max(s.ax, s.bx) + r;
            s.minZ = Math.min(s.az, s.bz) - r;
            s.maxZ = Math.max(s.az, s.bz) + r;
            s.minY = Math.min(s.ay, s.by) - r - 1.0;
            s.maxY = Math.max(s.ay, s.by) + r + 1.0;
        }
    }

    void addEllipsoid(double cx, double cy, double cz, double rx, double ry, double rz, double angle,
                      double lobeAmp, double phase, double phase2, double tiltX, double tiltZ) {
        Shape s = new Shape();
        s.kind = ELLIPSOID;
        s.cx = cx;
        s.cy = cy;
        s.cz = cz;
        s.rx = rx;
        s.ry = ry;
        s.rz = rz;
        s.cos = Math.cos(angle);
        s.sin = Math.sin(angle);
        s.lobeAmp = lobeAmp;
        s.phase = phase;
        s.phase2 = phase2;
        s.tiltX = tiltX;
        s.tiltZ = tiltZ;
        this.updateBounds(s);
        this.shapes.add(s);
    }

    void addCapsule(double ax, double ay, double az, double bx, double by, double bz, double ra, double rb,
                    double phase) {
        Shape s = new Shape();
        s.kind = CAPSULE;
        s.ax = ax;
        s.ay = ay;
        s.az = az;
        s.bx = bx;
        s.by = by;
        s.bz = bz;
        s.rx = ra;
        s.rz = rb;
        s.phase = phase;
        this.updateBounds(s);
        this.shapes.add(s);
    }

    void addFrustum(double ax, double ay, double az, double bx, double by, double bz,
                    double rx0, double rz0, double rx1, double rz1, double angle,
                    double lobeAmp, double phase, double phase2) {
        Shape s = new Shape();
        s.kind = FRUSTUM;
        s.ax = ax;
        s.ay = ay;
        s.az = az;
        s.bx = bx;
        s.by = by;
        s.bz = bz;
        s.rx0 = rx0;
        s.rz0 = rz0;
        s.rx1 = rx1;
        s.rz1 = rz1;
        s.cos = Math.cos(angle);
        s.sin = Math.sin(angle);
        s.lobeAmp = lobeAmp;
        s.phase = phase;
        s.phase2 = phase2;
        this.updateBounds(s);
        this.shapes.add(s);
    }

    void addCutEllipsoid(double cx, double cy, double cz, double rx, double ry, double rz, double angle,
                         double phase, double phase2) {
        Shape s = new Shape();
        s.kind = ELLIPSOID;
        s.cx = cx;
        s.cy = cy;
        s.cz = cz;
        s.rx = rx;
        s.ry = ry;
        s.rz = rz;
        s.cos = Math.cos(angle);
        s.sin = Math.sin(angle);
        s.lobeAmp = 0.10;
        s.phase = phase;
        s.phase2 = phase2;
        s.subtract = true;
        this.updateBounds(s);
        this.shapes.add(s);
    }

    void addPrimitive(PrimitiveSculpt.Prim p) {
        double angle = Math.atan2(p.sin, p.cos);
        if (p.kind == PrimitiveSculpt.BLOB) {
            this.addEllipsoid(p.cx, p.cy, p.cz, p.a, p.b, p.c, angle, 0.11, p.phase, p.phase2, 0.0, 0.0);
        } else if (p.kind == PrimitiveSculpt.DISC) {
            this.addEllipsoid(p.cx, p.cy, p.cz, p.a, Math.max(0.6, p.c * 0.88), p.b, angle,
                0.08, p.phase, p.phase2, p.tx, p.tz);
        } else if (p.kind == PrimitiveSculpt.CONE) {
            double scale = Math.max(0.35, p.round);
            double topTilt = 0.5 * (p.tx + p.tz);
            this.addFrustum(p.cx, p.cy, p.cz, p.cx + p.tx, p.c, p.cz + p.tz,
                p.a * scale, p.b * scale, p.a, p.b, angle, 0.10, p.phase, p.phase2);
        } else {
            double h = p.c - p.cy;
            this.addFrustum(p.cx, p.cy, p.cz, p.cx + p.tx * h, p.c, p.cz + p.tz * h,
                p.a, p.b, p.a, p.b, angle, 0.10, p.phase, p.phase2);
        }
    }

    void addCut(PrimitiveSculpt.Cut c) {
        double angle = Math.atan2(c.sin, c.cos);
        this.addCutEllipsoid(c.cx, c.cy, c.cz, c.rx, c.ry, c.rz, angle, c.phase, c.phase2);
    }

    private static double smin(double a, double b, double k) {
        double h = Math.max(k - Math.abs(a - b), 0.0) / k;
        return Math.min(a, b) - h * h * k * 0.25;
    }

    private static double smax(double a, double b, double k) {
        return -smin(-a, -b, k);
    }

    private double distance(Shape s, double px, double py, double pz) {
        if (s.kind == ELLIPSOID) {
            double dx = px - s.cx;
            double dz = pz - s.cz;
            double u = dx * s.cos + dz * s.sin;
            double v = -dx * s.sin + dz * s.cos;
            double dy = py - s.cy - (dx * s.tiltX + dz * s.tiltZ);
            double qh = Math.sqrt((u / s.rx) * (u / s.rx) + (v / s.rz) * (v / s.rz));
            if (s.lobeAmp > 0.0) {
                double theta = Math.atan2(v / s.rz, u / s.rx);
                double lobe = 1.0 + s.lobeAmp * (Math.sin(3.0 * theta + s.phase)
                    + 0.60 * Math.sin(5.0 * theta + s.phase2));
                qh /= Math.max(0.68, lobe);
            }
            double q = Math.sqrt(qh * qh + (dy / s.ry) * (dy / s.ry));
            return (q - 1.0) * Math.min(s.rx, Math.min(s.ry, s.rz));
        }
        if (s.kind == CAPSULE) {
            double vx = s.bx - s.ax;
            double vy = s.by - s.ay;
            double vz = s.bz - s.az;
            double len2 = vx * vx + vy * vy + vz * vz;
            double t = len2 <= 1.0e-8 ? 0.0
                : ((px - s.ax) * vx + (py - s.ay) * vy + (pz - s.az) * vz) / len2;
            if (t < 0.0) {
                t = 0.0;
            } else if (t > 1.0) {
                t = 1.0;
            }
            double qx = px - (s.ax + vx * t);
            double qy = py - (s.ay + vy * t);
            double qz = pz - (s.az + vz * t);
            double rad = s.rx + (s.rz - s.rx) * t;
            return Math.sqrt(qx * qx + qy * qy + qz * qz) - rad;
        }
        double h = s.by - s.ay;
        if (Math.abs(h) < 1.0e-4) {
            h = h < 0.0 ? -1.0e-4 : 1.0e-4;
        }
        double t = (py - s.ay) / h;
        double tc = t < 0.0 ? 0.0 : (t > 1.0 ? 1.0 : t);
        double cx = s.ax + (s.bx - s.ax) * tc;
        double cz = s.az + (s.bz - s.az) * tc;
        double dx = px - cx;
        double dz = pz - cz;
        double u = dx * s.cos + dz * s.sin;
        double v = -dx * s.sin + dz * s.cos;
        double rx = s.rx0 + (s.rx1 - s.rx0) * tc;
        double rz = s.rz0 + (s.rz1 - s.rz0) * tc;
        double qh = Math.sqrt((u / rx) * (u / rx) + (v / rz) * (v / rz));
        if (s.lobeAmp > 0.0) {
            double theta = Math.atan2(v / rz, u / rx);
            double lobe = 1.0 + s.lobeAmp * (Math.sin(3.0 * theta + s.phase)
                + 0.60 * Math.sin(5.0 * theta + s.phase2));
            qh /= Math.max(0.68, lobe);
        }
        double dr = (qh - 1.0) * Math.min(rx, rz);
        // Signed distance to the two end caps: positive outside, negative inside the frustum height.
        double dy = Math.max(-t * h, (t - 1.0) * h);
        return Math.max(dr, dy);
    }

    /**
     * Evaluates the smooth field at one world column and appends solid intervals {loBlock, hiBlock}.
     */
    void evaluate(double px, double pz, ArchDesertField.SeedNoise noise, double warpAmp, double wxPhase,
                  double wzPhase, int groundTop, List<int[]> out) {
        if (this.shapes.isEmpty()) {
            return;
        }
        double wx = px + warpAmp * noise.noise2(px * 0.042 + wxPhase, pz * 0.042 + wzPhase)
            + 0.35 * warpAmp * noise.noise2(px * 0.13 - wzPhase, pz * 0.13 + wxPhase);
        double wz = pz + warpAmp * noise.noise2(px * 0.042 - wzPhase + 17.0, pz * 0.042 + wxPhase - 9.0)
            + 0.35 * warpAmp * noise.noise2(px * 0.13 + wxPhase, pz * 0.13 - wzPhase);
        double margin = this.smoothK + this.noiseAmp + 1.5;
        List<Shape> solid = new ArrayList<>();
        List<Shape> cuts = new ArrayList<>();
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Shape s : this.shapes) {
            double m = s.subtract ? this.cutK + 1.0 : margin;
            if (wx < s.minX - m || wx > s.maxX + m || wz < s.minZ - m || wz > s.maxZ + m) {
                continue;
            }
            if (s.subtract) {
                cuts.add(s);
            } else {
                solid.add(s);
                if (s.minY < minY) {
                    minY = s.minY;
                }
                if (s.maxY > maxY) {
                    maxY = s.maxY;
                }
            }
        }
        if (solid.isEmpty()) {
            return;
        }
        int yLo = Math.max(groundTop + 1, (int) Math.floor(minY - margin));
        int yHi = (int) Math.ceil(maxY + margin);
        int runStart = Integer.MIN_VALUE;
        int prevY = Integer.MIN_VALUE;
        for (int y = yLo; y <= yHi; y++) {
            double py = y + 0.5;
            double d = 1.0e6;
            for (int i = 0; i < solid.size(); i++) {
                double ds = this.distance(solid.get(i), wx, py, wz);
                d = i == 0 ? ds : smin(d, ds, this.smoothK);
            }
            for (int i = 0; i < cuts.size(); i++) {
                double dc = this.distance(cuts.get(i), wx, py, wz);
                d = smax(d, -dc, this.cutK);
            }
            if (this.noiseAmp > 0.0) {
                double n = 0.62 * noise.noise2(wx * 0.115 + py * 0.071, wz * 0.115 - py * 0.052)
                    + 0.38 * noise.noise2(wx * 0.27 - py * 0.113, wz * 0.27 + py * 0.091);
                d += this.noiseAmp * n;
            }
            boolean isSolid = d < 0.0;
            if (isSolid) {
                if (runStart == Integer.MIN_VALUE) {
                    runStart = y;
                }
                prevY = y;
            } else if (runStart != Integer.MIN_VALUE) {
                out.add(new int[]{runStart, prevY});
                runStart = Integer.MIN_VALUE;
            }
        }
        if (runStart != Integer.MIN_VALUE) {
            out.add(new int[]{runStart, prevY});
        }
    }
}
