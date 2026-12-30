package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared analytic primitive sculpting helpers used by the Mountains and Floating Islands fields.
 *
 * <p>All geometry is evaluated per column as vertical solid intervals and therefore needs no Minecraft imports and is
 * completely deterministic and chunk-boundary safe. Supported primitives: leaning/beveled/truncated elliptical
 * cylinders, tapered cones/frustums (both upward peaks and inverted hanging island bodies), tilted slabs and lobed
 * ellipsoid blobs. Negative primitives are lobed ellipsoid cuts applied after smooth-union merging of the positive
 * intervals.</p>
 */
final class PrimitiveSculpt {
    static final int CYL = 0;
    static final int DISC = 1;
    static final int BLOB = 2;
    static final int CONE = 3;

    private PrimitiveSculpt() {
    }

    static final class Prim {
        final int kind;
        final double cx, cy, cz;
        final double a, b, c;
        final double cos, sin;
        final double phase, phase2;
        final double round;
        final double tx, tz;
        final double tiltU, tiltV;

        Prim(int kind, double cx, double cy, double cz, double a, double b, double c,
             double angle, double phase, double phase2, double round, double tx, double tz,
             double tiltU, double tiltV) {
            this.kind = kind;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.a = a;
            this.b = b;
            this.c = c;
            this.cos = Math.cos(angle);
            this.sin = Math.sin(angle);
            this.phase = phase;
            this.phase2 = phase2;
            this.round = round;
            this.tx = tx;
            this.tz = tz;
            this.tiltU = tiltU;
            this.tiltV = tiltV;
        }
    }

    static final class Cut {
        final double cx, cy, cz;
        final double rx, ry, rz;
        final double cos, sin;
        final double phase, phase2;

        Cut(double cx, double cy, double cz, double rx, double ry, double rz,
            double angle, double phase, double phase2) {
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.cos = Math.cos(angle);
            this.sin = Math.sin(angle);
            this.phase = phase;
            this.phase2 = phase2;
        }
    }

    /** Leaning cylinder primitive. {@code refY} is the axis reference height, {@code topBlockY} the cap level. */
    static Prim cyl(double x, double refY, double z, double rx, double rz, double topBlockY,
                    double angle, double leanX, double leanZ, double bevel,
                    double tiltU, double tiltV, double phase, double phase2) {
        return new Prim(CYL, x, refY, z, rx, rz, topBlockY, angle, phase, phase2, bevel,
            leanX, leanZ, tiltU, tiltV);
    }

    /** Horizontal/tilted slab. {@code centerY} and {@code halfThick} use the continuous block-centre convention. */
    static Prim disc(double x, double centerY, double z, double rx, double rz, double halfThick,
                     double angle, double tiltX, double tiltZ, double phase, double phase2) {
        return new Prim(DISC, x, centerY, z, rx, rz, halfThick, angle, phase, phase2, 0.0,
            tiltX, tiltZ, 0.0, 0.0);
    }

    static Prim blob(double x, double centerY, double z, double rx, double ry, double rz,
                     double angle, double shearX, double shearZ, double phase, double phase2) {
        return new Prim(BLOB, x, centerY, z, rx, ry, rz, angle, phase, phase2, 0.0,
            shearX, shearZ, 0.0, 0.0);
    }

    /**
     * Tapered cone/frustum with a flat (optionally tilted/noisy) top. Radius at {@code topBlockY} is {@code (rx, rz)};
     * at {@code bottomBlockY} the radius is scaled by {@code bottomScale}. For {@code bottomScale > 1} the primitive
     * is a wide-based peak/cone narrowing toward a small flat top; for {@code bottomScale < 1} it is an inverted
     * tapering body (island underside / stalactite) hanging from the top.
     */
    static Prim cone(double x, double bottomBlockY, double z, double topBlockY, double rx, double rz,
                     double bottomScale, double angle, double topTiltU, double topTiltV,
                     double phase, double phase2) {
        return new Prim(CONE, x, bottomBlockY, z, rx, rz, topBlockY, angle, phase, phase2, bottomScale,
            topTiltU, topTiltV, topTiltU, topTiltV);
    }

    static Cut cut(double x, double yBlockCenter, double z, double rx, double ry, double rz, double angle,
                   double phase, double phase2) {
        return new Cut(x, yBlockCenter + 0.5, z, rx, ry, rz, angle, phase, phase2);
    }

    private static int hiBlock(double topSurface) {
        return (int) Math.floor(topSurface - 0.5 + 1.0e-6);
    }

    private static int loBlock(double bottomSurface) {
        return (int) Math.ceil(bottomSurface - 0.5 - 1.0e-6);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    /**
     * Appends solid intervals of one primitive set at column {@code (x, z)}, merged with a small smooth-union
     * tolerance and carved by the supplied negative cuts. {@code minSolid} is the lowest block allowed in any span
     * (normally {@code groundTop + 1}).
     */
    static void appendSpans(Prim[] prims, Cut[] cuts, double warpAmp, double wxPhase, double wzPhase,
                            ArchDesertField.SeedNoise noise, int x, int z, int groundTop, List<int[]> out) {
        appendSpansDetailed(prims, cuts, warpAmp, wxPhase, wzPhase, noise, x, z, groundTop, out, null);
    }

    /**
     * Detailed variant that additionally records for every emitted span whether its top block belongs to a steep
     * primitive side/flank (rock side, snow streaks) instead of a walkable flat cap/ledge (grass, snow cover).
     */
    static void appendSpansDetailed(Prim[] prims, Cut[] cuts, double warpAmp, double wxPhase, double wzPhase,
                                    ArchDesertField.SeedNoise noise, int x, int z, int groundTop,
                                    List<int[]> out, List<Byte> sideOut) {
        final int minSolid = groundTop + 1;
        if (prims.length == 0) {
            return;
        }
        double px = x + 0.5;
        double pz = z + 0.5;
        double wx = px + warpAmp * noise.noise2(px * 0.042 + wxPhase, pz * 0.042 + wzPhase)
            + 0.35 * warpAmp * noise.noise2(px * 0.13 - wzPhase, pz * 0.13 + wxPhase);
        double wz = pz + warpAmp * noise.noise2(px * 0.042 - wzPhase + 17.0, pz * 0.042 + wxPhase - 9.0)
            + 0.35 * warpAmp * noise.noise2(px * 0.13 + wxPhase, pz * 0.13 - wzPhase);
        int[] intervals = new int[Math.max(8, prims.length * 2)];
        boolean[] sides = new boolean[Math.max(8, prims.length)];
        int count = 0;
        for (Prim p : prims) {
            double dx = wx - p.cx;
            double dz = wz - p.cz;
            double u = dx * p.cos + dz * p.sin;
            double v = -dx * p.sin + dz * p.cos;
            int lo;
            int hi;
            boolean side = false;
            if (p.kind == CYL) {
                double ut = p.tx * p.cos + p.tz * p.sin;
                double vt = -p.tx * p.sin + p.tz * p.cos;
                double sTop = p.c - p.cy;
                double uTop = u - ut * sTop;
                double vTop = v - vt * sTop;
                double qTop = Math.sqrt((uTop / p.a) * (uTop / p.a) + (vTop / p.b) * (vTop / p.b));
                if (qTop > 3.1) {
                    continue;
                }
                double theta = Math.atan2(vTop / p.b, uTop / p.a);
                double lobe = 1.0 + 0.12 * Math.sin(3.0 * theta + p.phase)
                    + 0.07 * Math.sin(5.0 * theta + p.phase2)
                    + 0.075 * noise.noise2(wx * 0.10 + p.phase2, wz * 0.10 - p.phase);
                double lobeC = clamp(lobe, 0.62, 1.35);
                double a2 = p.a * p.a;
                double b2 = p.b * p.b;
                double ca = (ut * ut) / a2 + (vt * vt) / b2;
                double cb = -2.0 * ((u * ut) / a2 + (v * vt) / b2);
                double cc = (u * u) / a2 + (v * v) / b2 - lobeC * lobeC;
                double yLo;
                double yHi;
                if (ca < 1.0e-9) {
                    if (cc > 0.0) {
                        continue;
                    }
                    yLo = p.cy - 1.0e9;
                    yHi = p.cy + 1.0e9;
                } else {
                    double disc = cb * cb - 4.0 * ca * cc;
                    if (disc < 0.0) {
                        continue;
                    }
                    double sq = Math.sqrt(disc);
                    yLo = p.cy + (-cb - sq) / (2.0 * ca);
                    yHi = p.cy + (-cb + sq) / (2.0 * ca);
                }
                if (yHi < minSolid) {
                    continue;
                }
                double topN = 1.0 * noise.noise2(wx * 0.13 + p.phase2, wz * 0.13 + p.phase)
                    + 0.45 * noise.noise2(wx * 0.29 - p.phase, wz * 0.29 + p.phase2);
                double qqTop = Math.min(1.0, qTop / lobeC);
                double drop = p.round * qqTop * qqTop * qqTop;
                double slant = p.tiltU * (uTop / p.a) + p.tiltV * (vTop / p.b);
                hi = (int) Math.floor(p.c + 0.5 + topN - drop + slant);
                int hiCyl = (int) Math.floor(yHi - 0.5 + 1.0e-6);
                if (hiCyl < hi) {
                    hi = hiCyl;
                }
                lo = Math.max(minSolid, (int) Math.ceil(yLo - 0.5 - 1.0e-6));
                if (hi < lo) {
                    continue;
                }
                // A steeply slanted cap is treated as rock side rather than a flat grass/snow ledge.
                double slope = Math.sqrt(p.tiltU * p.tiltU + p.tiltV * p.tiltV)
                    / Math.max(1.0, Math.min(p.a, p.b));
                side = slope > 0.75;
            } else if (p.kind == CONE) {
                double q = Math.sqrt((u / p.a) * (u / p.a) + (v / p.b) * (v / p.b));
                double maxScale = Math.max(1.0, p.round);
                if (q > maxScale * 1.46 + 0.05) {
                    continue;
                }
                double theta = Math.atan2(v / p.b, u / p.a);
                double lobe = 1.0 + 0.10 * Math.sin(3.0 * theta + p.phase)
                    + 0.06 * Math.sin(5.0 * theta + p.phase2)
                    + 0.065 * noise.noise2(wx * 0.105 + p.phase2, wz * 0.105 - p.phase);
                double lobeC = clamp(lobe, 0.66, 1.34);
                double qq = q / lobeC;
                double bottom = p.cy;
                double top = p.c;
                double sBot = p.round;
                if (top <= bottom + 0.25) {
                    continue;
                }
                double slant = p.tiltU * (u / p.a) + p.tiltV * (v / p.b);
                double topN = 0.55 * noise.noise2(wx * 0.14 + p.phase2, wz * 0.14 + p.phase)
                    + 0.30 * noise.noise2(wx * 0.31 - p.phase, wz * 0.31 + p.phase2);
                int hiTop = (int) Math.floor(top + 0.5 + slant + topN);
                if (sBot >= 1.0 - 1.0e-6) {
                    if (qq <= 1.0) {
                        lo = (int) Math.ceil(bottom);
                        hi = hiTop;
                        side = false;
                    } else if (qq < sBot) {
                        double yBoundary = bottom + (top - bottom) * ((sBot - qq) / (sBot - 1.0));
                        lo = (int) Math.ceil(bottom);
                        hi = (int) Math.floor(yBoundary + 0.35 * topN);
                        side = true;
                    } else {
                        continue;
                    }
                } else {
                    if (qq >= 1.0) {
                        continue;
                    }
                    if (qq <= sBot) {
                        lo = (int) Math.ceil(bottom);
                    } else {
                        double yStart = bottom + (top - bottom) * ((qq - sBot) / (1.0 - sBot));
                        lo = (int) Math.ceil(yStart);
                    }
                    hi = hiTop;
                    side = false;
                }
                if (lo < minSolid) {
                    lo = minSolid;
                }
                if (hi < lo) {
                    continue;
                }
            } else if (p.kind == DISC) {
                double q = Math.sqrt((u / p.a) * (u / p.a) + (v / p.b) * (v / p.b));
                if (q > 1.38) {
                    continue;
                }
                double theta = Math.atan2(v / p.b, u / p.a);
                double lobe = 1.0 + 0.095 * Math.sin(3.0 * theta + p.phase)
                    + 0.055 * Math.sin(5.0 * theta + p.phase2)
                    + 0.070 * noise.noise2(wx * 0.11 + p.phase2, wz * 0.11 - p.phase);
                double qq = q / clamp(lobe, 0.66, 1.32);
                if (qq >= 1.0) {
                    continue;
                }
                double profile = Math.sqrt(Math.max(0.0, 1.0 - qq * qq * qq * qq));
                double half = p.c * profile * (1.0 + 0.20 * noise.noise2(
                    wx * 0.16 + p.phase, wz * 0.16 + p.phase2));
                if (half < 0.15) {
                    continue;
                }
                double cy = p.cy + dx * p.tx + dz * p.tz;
                double nTop = 0.42 * noise.noise2(wx * 0.15 + p.phase2, wz * 0.15 - p.phase);
                double nBot = 0.28 * noise.noise2(wx * 0.18 - p.phase, wz * 0.18 + p.phase2);
                lo = loBlock(cy - half + nBot);
                hi = hiBlock(cy + half + nTop);
                if (lo < minSolid) {
                    lo = minSolid;
                }
                if (hi < lo) {
                    continue;
                }
                side = false;
            } else {
                // BLOB: lobed ellipsoid. Params are a=rx (u), b=ry (vertical), c=rz (v).
                double q = Math.sqrt((u / p.a) * (u / p.a) + (v / p.c) * (v / p.c));
                if (q > 1.42) {
                    continue;
                }
                double theta = Math.atan2(v / p.c, u / p.a);
                double lobe = 1.0 + 0.09 * Math.sin(3.0 * theta + p.phase)
                    + 0.055 * Math.sin(5.0 * theta + p.phase2)
                    + 0.075 * noise.noise2(wx * 0.12 + p.phase2, wz * 0.12 - p.phase);
                double qq = q / clamp(lobe, 0.66, 1.34);
                if (qq >= 1.0) {
                    continue;
                }
                double half = p.b * Math.sqrt(Math.max(0.0, 1.0 - qq * qq))
                    * (1.0 + 0.14 * noise.noise2(wx * 0.15 + p.phase2, wz * 0.15 + p.phase));
                double cy = p.cy + 0.35 * noise.noise2(wx * 0.12 + p.phase, wz * 0.12 + p.phase2)
                    + dx * p.tx + dz * p.tz;
                lo = loBlock(cy - half);
                hi = hiBlock(cy + half);
                if (lo < minSolid) {
                    lo = minSolid;
                }
                if (hi < lo) {
                    continue;
                }
                double qSafe = Math.min(qq, 0.985);
                double slope = (p.b / Math.max(1.0, 0.5 * (p.a + p.c)))
                    * (qSafe / Math.sqrt(Math.max(1.0e-4, 1.0 - qSafe * qSafe)));
                side = slope > 1.0;
            }
            if (count + 2 > intervals.length) {
                int[] grown = new int[intervals.length * 2];
                System.arraycopy(intervals, 0, grown, 0, count);
                intervals = grown;
            }
            if (count / 2 + 1 > sides.length) {
                boolean[] grownS = new boolean[sides.length * 2];
                System.arraycopy(sides, 0, grownS, 0, count / 2);
                sides = grownS;
            }
            intervals[count++] = lo;
            intervals[count++] = hi;
            sides[count / 2 - 1] = side;
        }
        if (count == 0) {
            return;
        }
        int n = count / 2;
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        for (int i = 1; i < n; i++) {
            int key = order[i];
            int keyLo = intervals[key * 2];
            int j = i - 1;
            while (j >= 0 && intervals[order[j] * 2] > keyLo) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = key;
        }
        List<int[]> merged = new ArrayList<>();
        List<Boolean> mergedSide = new ArrayList<>();
        int curLo = intervals[order[0] * 2];
        int curHi = intervals[order[0] * 2 + 1];
        boolean curSide = sides[order[0]];
        for (int i = 1; i < n; i++) {
            int idx = order[i];
            int lo = intervals[idx * 2];
            int hi = intervals[idx * 2 + 1];
            boolean sd = sides[idx];
            if (lo <= curHi + 2) {
                if (hi > curHi) {
                    curHi = hi;
                    curSide = sd;
                } else if (hi == curHi) {
                    curSide = curSide && sd;
                }
            } else {
                merged.add(new int[]{curLo, curHi});
                mergedSide.add(curSide);
                curLo = lo;
                curHi = hi;
                curSide = sd;
            }
        }
        merged.add(new int[]{curLo, curHi});
        mergedSide.add(curSide);
        for (Cut c : cuts) {
            double dx = wx - c.cx;
            double dz = wz - c.cz;
            double u = dx * c.cos + dz * c.sin;
            double v = -dx * c.sin + dz * c.cos;
            double q = Math.sqrt((u / c.rx) * (u / c.rx) + (v / c.rz) * (v / c.rz));
            if (q > 1.42) {
                continue;
            }
            double theta = Math.atan2(v / c.rz, u / c.rx);
            double lobe = 1.0 + 0.09 * Math.sin(3.0 * theta + c.phase)
                + 0.055 * Math.sin(5.0 * theta + c.phase2)
                + 0.07 * noise.noise2(wx * 0.12 + c.phase2, wz * 0.12 - c.phase);
            double qq = q / clamp(lobe, 0.66, 1.34);
            if (qq >= 1.0) {
                continue;
            }
            double half = c.ry * Math.sqrt(Math.max(0.0, 1.0 - qq * qq))
                * (1.0 + 0.12 * noise.noise2(wx * 0.16 + c.phase, wz * 0.16 + c.phase2));
            int clo = loBlock(c.cy - half);
            int chi = hiBlock(c.cy + half);
            if (chi < clo) {
                continue;
            }
            List<int[]> next = new ArrayList<>(merged.size() + 1);
            List<Boolean> nextSide = new ArrayList<>(mergedSide.size() + 1);
            for (int i = 0; i < merged.size(); i++) {
                int[] span = merged.get(i);
                boolean sd = mergedSide.get(i);
                int lo = span[0];
                int hi = span[1];
                if (chi < lo || clo > hi) {
                    next.add(span);
                    nextSide.add(sd);
                } else if (clo <= lo && chi >= hi) {
                    // fully removed
                } else if (clo > lo && chi < hi) {
                    next.add(new int[]{lo, clo - 1});
                    nextSide.add(Boolean.TRUE);
                    next.add(new int[]{chi + 1, hi});
                    nextSide.add(sd);
                } else if (clo <= lo) {
                    next.add(new int[]{chi + 1, hi});
                    nextSide.add(sd);
                } else {
                    next.add(new int[]{lo, clo - 1});
                    nextSide.add(Boolean.TRUE);
                }
            }
            merged = next;
            mergedSide = nextSide;
            if (merged.isEmpty()) {
                return;
            }
        }
        for (int i = 0; i < merged.size(); i++) {
            int[] span = merged.get(i);
            if (span[1] >= minSolid && span[0] <= span[1]) {
                out.add(span);
                if (sideOut != null) {
                    sideOut.add(mergedSide.get(i) ? (byte) 1 : (byte) 0);
                }
            }
        }
    }
}
