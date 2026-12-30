package org.daylight.sonariaworld.common.worldgen;

import java.util.concurrent.ConcurrentHashMap;

/** Pure-Java analytic plan for the guaranteed anchored river (path samples + smoothed water levels). */
public final class AnchorWaterPlan {
    private static final int RIVER_SPACING = 2;
    /** Canonical location of the guaranteed Redwoods forest lake (river widens into it). */
    public static final double LAKE_CANONICAL_X = -35.0;
    public static final double LAKE_CANONICAL_Z = 430.0;
    private static final ConcurrentHashMap<RiverCacheKey, RiverPlan> RIVER_CACHE = new ConcurrentHashMap<>();

    private record RiverCacheKey(long seed, double radius) {
    }

    public record RiverPlan(double[] xs, double[] zs, double[] waterY, double[] halfWidth,
                            double minX, double minZ, double maxX, double maxZ) {
    }

    private AnchorWaterPlan() {
    }

    public static RiverPlan river(long seed, AnchorLayout layout) {
        RiverCacheKey key = new RiverCacheKey(seed, layout.radius());
        return RIVER_CACHE.computeIfAbsent(key, k -> buildRiverPlan(layout, seed));
    }

    private static RiverPlan buildRiverPlan(AnchorLayout layout, long seed) {
        double[] wx = layout.riverX();
        double[] wz = layout.riverZ();
        int sub = 12;
        int rawN = (wx.length - 1) * sub + 1;
        double[] rx = new double[rawN];
        double[] rz = new double[rawN];
        int k = 0;
        for (int i = 0; i < wx.length - 1; i++) {
            double x0 = wx[Math.max(0, i - 1)], z0 = wz[Math.max(0, i - 1)];
            double x1 = wx[i], z1 = wz[i];
            double x2 = wx[i + 1], z2 = wz[i + 1];
            double x3 = wx[Math.min(wx.length - 1, i + 2)], z3 = wz[Math.min(wz.length - 1, i + 2)];
            for (int j = 0; j < sub; j++) {
                double t = j / (double) sub;
                double t2 = t * t, t3 = t2 * t;
                rx[k] = 0.5 * ((2 * x1) + (-x0 + x2) * t + (2 * x0 - 5 * x1 + 4 * x2 - x3) * t2
                    + (-x0 + 3 * x1 - 3 * x2 + x3) * t3);
                rz[k] = 0.5 * ((2 * z1) + (-z0 + z2) * t + (2 * z0 - 5 * z1 + 4 * z2 - z3) * t2
                    + (-z0 + 3 * z1 - 3 * z2 + z3) * t3);
                k++;
            }
        }
        rx[k] = wx[wx.length - 1];
        rz[k] = wz[wx.length - 1];
        double[] cum = new double[rawN];
        for (int i = 1; i < rawN; i++) {
            cum[i] = cum[i - 1] + Math.hypot(rx[i] - rx[i - 1], rz[i] - rz[i - 1]);
        }
        double total = cum[rawN - 1];
        int n = Math.max(2, (int) Math.ceil(total / RIVER_SPACING) + 1);
        double[] xs = new double[n];
        double[] zs = new double[n];
        int seg = 0;
        for (int i = 0; i < n; i++) {
            double target = total * i / (double) (n - 1);
            while (seg < rawN - 2 && cum[seg + 1] < target) {
                seg++;
            }
            double len = cum[seg + 1] - cum[seg];
            double f = len <= 1.0e-9 ? 0.0 : (target - cum[seg]) / len;
            xs[i] = rx[seg] + (rx[seg + 1] - rx[seg]) * f;
            zs[i] = rz[seg] + (rz[seg + 1] - rz[seg]) * f;
        }
        double[] rawWater = new double[n];
        for (int i = 0; i < n; i++) {
            double h = CombinedTerrainHeight.height(seed, (int) Math.floor(xs[i]), (int) Math.floor(zs[i]));
            rawWater[i] = Math.max(FloatingIslandsField.WATER_Y, Math.floor(h) - 2.0);
        }
        double[] smooth = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = 0;
            int count = 0;
            for (int j = -3; j <= 3; j++) {
                int idx = i + j;
                if (idx >= 0 && idx < n) {
                    sum += rawWater[idx];
                    count++;
                }
            }
            smooth[i] = sum / count;
        }
        for (int i = 1; i < n; i++) {
            smooth[i] = Math.max(smooth[i - 1] - 2.0, Math.min(smooth[i - 1] + 2.0, smooth[i]));
        }
        for (int i = n - 2; i >= 0; i--) {
            smooth[i] = Math.max(smooth[i + 1] - 2.0, Math.min(smooth[i + 1] + 2.0, smooth[i]));
        }
        double[] waterY = new double[n];
        double[] halfW = new double[n];
        // River width scales with the circle size but keeps a readable minimum in compact 800-diameter worlds.
        double widthScale = Math.max(0.85, Math.min(1.5, layout.scale()));
        // Forgotten Redwoods forest lake: the guaranteed river widens smoothly into a lake basin at (-35,430)
        // canonical (inside the dense-forest zone, left of the Arch border), then narrows back into the river.
        double targetX = LAKE_CANONICAL_X * layout.scale();
        double targetZ = LAKE_CANONICAL_Z * layout.scale();
        int lakeIdx = 0;
        double lakeBest = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double d = Math.hypot(xs[i] - targetX, zs[i] - targetZ);
            if (d < lakeBest) {
                lakeBest = d;
                lakeIdx = i;
            }
        }
        double[] arc = new double[n];
        for (int i = 1; i < n; i++) {
            arc[i] = arc[i - 1] + Math.hypot(xs[i] - xs[i - 1], zs[i] - zs[i - 1]);
        }
        double lakeScale = Math.max(0.30, layout.scale());
        double lakeHalf = 52.0 * lakeScale;
        double lakeAlong = 82.0 * lakeScale;
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            waterY[i] = Math.max(FloatingIslandsField.WATER_Y, Math.floor(smooth[i]));
            halfW[i] = (3.4 + 0.65 * Math.sin(i * 0.27 + layout.seed() * 0.001) + 0.40 * Math.sin(i * 0.11 + 1.7))
                * widthScale;
            double dAlong = Math.abs(arc[i] - arc[lakeIdx]);
            if (dAlong < lakeAlong) {
                double q = dAlong / lakeAlong;
                double bell = 0.5 + 0.5 * Math.cos(Math.PI * q);
                double lakeHalfAt = lakeHalf * Math.pow(bell, 0.55) * (0.88 + 0.12 * Math.sin(i * 0.37 + 1.3));
                if (lakeHalfAt > halfW[i]) {
                    halfW[i] = lakeHalfAt;
                }
            }
            minX = Math.min(minX, xs[i]);
            maxX = Math.max(maxX, xs[i]);
            minZ = Math.min(minZ, zs[i]);
            maxZ = Math.max(maxZ, zs[i]);
        }
        double lakePad = Math.max(12.0, lakeHalf + 12.0);
        return new RiverPlan(xs, zs, waterY, halfW, minX - lakePad, minZ - lakePad, maxX + lakePad, maxZ + lakePad);
    }
}
