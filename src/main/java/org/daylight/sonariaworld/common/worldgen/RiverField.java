package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Feature-based deterministic hydrology network shared by the Redwoods biome and the combined all-biomes world.
 *
 * <p>Instead of one global level-set line, water bodies are independent finite features placed on two coarse grids:
 * organic lakes (round/medium, elongated and big, each with one flat water level), finite winding river segments with
 * rounded end pools and water surfaces that follow local terrain height (varying smoothly along the course), and
 * occasional lake outlets: narrow rivers flowing out of a lake whose water surface blends smoothly from the lake
 * level to the local terrain level. All features are deterministic analytic functions of the world seed, biome
 * density and terrain-height sampler, so chunks agree without cross-chunk state.</p>
 */
public final class RiverField {
    /** Returns approximate dry terrain height at a world block column. */
    @FunctionalInterface
    public interface TerrainHeight {
        double height(int blockX, int blockZ);
    }

    /** Returns feature density multiplier at a column (e.g. lower in deserts). */
    @FunctionalInterface
    public interface Density {
        double at(int blockX, int blockZ);
    }

    public static final int LAKE_CELL = 160;
    public static final int RIVER_CELL = 384;
    public static final double LAKE_CHANCE = 0.36;
    public static final double RIVER_CHANCE = 0.64;
    public static final double OUTLET_CHANCE = 0.42;
    public static final double BRIDGE_CHANCE = 0.14;
    public static final double RIVER_BASIN_CHANCE = 0.50;
    public static final double RIVER_BRANCH_CHANCE = 0.45;
    private static final int RIVER_SAMPLES = 25;
    private static final int RIVER_WIDTH_SAMPLES = 81;
    private static final int RIVER_BRANCH_SAMPLES = 19;
    private static final int OUTLET_SAMPLES = 21;
    private static final int OUTLET_WIDTH_SAMPLES = 41;
    private static final int RIVER_QUERY_MARGIN = 180;
    private static final double TAU = Math.PI * 2.0;
    /** Maximum adaptive bank width (blocks) used to grade shoreline slopes smoothly into steep terrain. */
    private static final double MAX_ADAPTIVE_BANK = 30.0;

    private static final long LAKE_SALT = 0x51E1A9D3L;
    private static final long RIVER_SALT = 0x7A31D6E57L;
    private static final int CACHE_LIMIT = 2048;

    private final long seed;
    private final TerrainHeight terrain;
    private final Density density;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<Lake>> lakeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<River>> riverCache = new ConcurrentHashMap<>();

    public RiverField(long seed) {
        this(seed, (x, z) -> 75.0, (x, z) -> 1.0);
    }

    public RiverField(long seed, TerrainHeight terrain, Density density) {
        this.seed = seed;
        this.terrain = terrain;
        this.density = density;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, 0x51A7EEDL, 0L, 0L));
    }

    public long seed() {
        return this.seed;
    }

    public enum Mode {
        NONE,
        CHANNEL,
        ISLAND,
        BANK
    }

    /** Per-column water-body description. {@code waterY} is the top water block Y (integer plane). */
    public record ColumnSample(Mode mode, double bankFactor, int bedY, int islandTop, int waterY) {
        public boolean isWater() {
            return this.mode == Mode.CHANNEL || this.mode == Mode.ISLAND;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Lakes and lake outlets
    // ---------------------------------------------------------------------------------------------

    private Lake lakeAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Lake> cached = this.lakeCache.get(key);
        if (cached == null) {
            if (this.lakeCache.size() > CACHE_LIMIT) {
                this.lakeCache.clear();
            }
            Lake computed = computeLake(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.lakeCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Lake computeLake(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, LAKE_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        double centerX = cellX * LAKE_CELL + LAKE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        double centerZ = cellZ * LAKE_CELL + LAKE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        double dens = clamp(this.density.at((int) Math.floor(centerX), (int) Math.floor(centerZ)), 0.0, 1.0);
        if (rng.nextDouble() > LAKE_CHANCE * dens) {
            return null;
        }
        double typeRoll = rng.nextDouble();
        double radius;
        double aspect;
        if (typeRoll < 0.32) {
            radius = 8.0 + rng.nextDouble() * 5.0;
            aspect = 0.74 + rng.nextDouble() * 0.31;
        } else if (typeRoll < 0.70) {
            radius = 18.0 + rng.nextDouble() * 14.0;
            aspect = 0.32 + rng.nextDouble() * 0.20;
        } else {
            radius = 15.0 + rng.nextDouble() * 9.0;
            aspect = 0.72 + rng.nextDouble() * 0.30;
        }
        double yaw = rng.nextDouble() * Math.PI;
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        double offX = rng.nextDouble() * 200.0 - 100.0;
        double offZ = rng.nextDouble() * 200.0 - 100.0;
        double off2X = rng.nextDouble() * 200.0 - 100.0;
        double off2Z = rng.nextDouble() * 200.0 - 100.0;
        double phase = rng.nextDouble() * Math.PI * 2.0;
        // Flat lake water plane from the median terrain around the nominal shore.
        double[] rim = new double[24];
        for (int i = 0; i < 24; i++) {
            double theta = i * (Math.PI * 2.0 / 24.0);
            double u = Math.cos(theta) * radius * 1.16;
            double v = Math.sin(theta) * radius * aspect * 1.16;
            int px = (int) Math.floor(centerX + u * cos - v * sin);
            int pz = (int) Math.floor(centerZ + u * sin + v * cos);
            rim[i] = this.terrain.height(px, pz);
        }
        java.util.Arrays.sort(rim);
        if (rim[23] - rim[0] > 26.0) {
            return null; // too steep for a flat lake plane without a deep artificial pit into the hillside
        }
        double median = rim[11] * 0.5 + rim[12] * 0.5;
        int waterY = (int) Math.floor(median) - 1;
        double bankExtra = 4.0 + Math.max(radius, radius * aspect) * 0.16;
        Lake lake = new Lake(cellX, cellZ, centerX, centerZ, radius, aspect, cos, sin, waterY,
            offX, offZ, off2X, off2Z, phase, bankExtra);
        if (rng.nextDouble() < OUTLET_CHANCE * dens) {
            lake.outlet = this.createOutlet(lake, rng);
        }
        return lake;
    }

    public final class Lake {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        private final double cos;
        private final double sin;
        public final int waterY;
        private final double offX;
        private final double offZ;
        private final double off2X;
        private final double off2Z;
        private final double phase;
        private final double bankExtra;
        private final double outerReach;
        final double minX;
        final double maxX;
        final double minZ;
        final double maxZ;
        River outlet;

        Lake(long cellX, long cellZ, double centerX, double centerZ, double radius, double aspect, double cos,
             double sin, int waterY, double offX, double offZ, double off2X, double off2Z, double phase,
             double bankExtra) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.waterY = waterY;
            this.offX = offX;
            this.offZ = offZ;
            this.off2X = off2X;
            this.off2Z = off2Z;
            this.phase = phase;
            this.bankExtra = bankExtra;
            this.outerReach = Math.max(radius, radius * aspect) * 1.5 + MAX_ADAPTIVE_BANK + 3.0;
            this.minX = centerX - this.outerReach;
            this.maxX = centerX + this.outerReach;
            this.minZ = centerZ - this.outerReach;
            this.maxZ = centerZ + this.outerReach;
        }

        public double shapeDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double au = u / this.radius;
            double av = v / (this.radius * this.aspect);
            double rad = Math.sqrt(au * au + av * av);
            if (rad < 1.0e-6) {
                return 0.0;
            }
            double theta = Math.atan2(av, au);
            double shape = 1.0
                + 0.15 * RiverField.this.noise.noise2(px * 0.060 + this.offX, pz * 0.060 + this.offZ)
                + 0.07 * RiverField.this.noise.noise2(px * 0.150 + this.off2X, pz * 0.150 + this.off2Z)
                + 0.09 * Math.sin(3.0 * theta + this.phase);
            return rad * Math.max(0.55, shape);
        }

        public double[] edgePoint(double dirX, double dirZ, double targetShape) {
            double max = Math.max(this.radius, this.radius * this.aspect) * 1.7 + 5.0;
            double last = 0.0;
            for (double d = 0.0; d <= max; d += 0.5) {
                double px = this.centerX + dirX * d;
                double pz = this.centerZ + dirZ * d;
                if (this.shapeDistance(px, pz) >= targetShape) {
                    return new double[]{px, pz};
                }
                last = d;
            }
            return new double[]{this.centerX + dirX * last, this.centerZ + dirZ * last};
        }

        private ColumnSample sampleAt(double px, double pz) {
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ) {
                return null;
            }
            double sd = this.shapeDistance(px, pz);
            if (sd < 1.0) {
                if (sd < 0.74) {
                    double islandNoise = 0.65 * RiverField.this.noise.noise2(px * 0.050 + 71.2, pz * 0.050 - 19.3)
                        + 0.35 * RiverField.this.noise.noise2(px * 0.120 - 4.8, pz * 0.120 + 8.6);
                    if (islandNoise > 0.53) {
                        int islandTop = this.waterY + 1 + Math.min(3, (int) Math.floor((islandNoise - 0.53) * 5.0));
                        int bedY = this.waterY - (2 + (int) Math.min(4.0, this.radius * 0.14));
                        return new ColumnSample(Mode.ISLAND, 0.0, bedY, islandTop, this.waterY);
                    }
                }
                // Organic center-deep lake bed: deeper in a wandering central trough, shallower toward the shore,
                // with broad pool + medium ripple noise breaking up a clean bowl shape.
                double warp = 0.16 * RiverField.this.noise.noise2(px * 0.034 + 31.7, pz * 0.034 - 17.3);
                double radial = 1.0 - clamp(sd + warp * 0.35, 0.0, 1.0);
                double poolNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                    px * 0.026 + 19.4, pz * 0.026 - 8.7), 0.0, 1.0);
                double rippleNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                    px * 0.075 - 5.1, pz * 0.075 + 12.6), 0.0, 1.0);
                double fineNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                    px * 0.22 - 9.2, pz * 0.22 + 4.6), 0.0, 1.0);
                double depth = 1.8 + Math.pow(radial, 0.90)
                    * (1.4 + Math.min(4.0, this.radius * 0.15) + 1.8 * poolNoise + 0.9 * rippleNoise
                    + 0.6 * fineNoise);
                int bedY = this.waterY - softBedDepth(depth);
                return new ColumnSample(Mode.CHANNEL, 0.0, bedY, 0, this.waterY);
            }
            double avgRadius = Math.max(this.radius * 0.62, this.radius * this.aspect);
            double dPhys = (sd - 1.0) * avgRadius;
            double terrainH = RiverField.this.terrain.height((int) Math.floor(px), (int) Math.floor(pz));
            double diff = Math.abs(terrainH - this.waterY);
            double localBank = Math.max(this.bankExtra, Math.min(MAX_ADAPTIVE_BANK, diff * 1.6 + 2.0));
            if (dPhys >= localBank) {
                return null;
            }
            double t = smoothstep(0.0, 1.0, dPhys / localBank);
            int bedY = this.waterY - (2 + (int) Math.min(4.0, this.radius * 0.14));
            return new ColumnSample(Mode.BANK, t, bedY, 0, this.waterY);
        }
    }

    private River createOutlet(Lake lake, SiteRandom rng) {
        double angle = rng.nextDouble() * TAU;
        double dirX = Math.cos(angle);
        double dirZ = Math.sin(angle);
        double[] start = lake.edgePoint(dirX, dirZ, 0.88);
        double length = 52.0 + rng.nextDouble() * 58.0;
        int n = OUTLET_SAMPLES;
        double[][] path = meanderPath(rng, angle, length, 0.55, n);
        double[] xs = new double[n];
        double[] zs = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = start[0] + path[0][i];
            zs[i] = start[1] + path[1][i];
        }
        double[] surface = new double[n];
        double surfOffX = rng.nextDouble() * 200.0 - 100.0;
        double surfOffZ = rng.nextDouble() * 200.0 - 100.0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) (n - 1);
            double raw = this.terrain.height((int) Math.floor(xs[i]), (int) Math.floor(zs[i]))
                - this.riverSurfaceOffset(xs[i], zs[i], surfOffX, surfOffZ);
            double w = smoothstep(0.0, 0.58, t);
            surface[i] = lake.waterY + (raw - lake.waterY) * w;
        }
        double baseWidth = 1.60 + rng.nextDouble() * 1.60;
        limitSurfaceSlope(surface, length);
        double[] widths = this.buildRiverWidths(rng, OUTLET_WIDTH_SAMPLES, baseWidth, length, false, null);
        return new River(-1L, -1L, xs, zs, surface, widths, lake.waterY, null);
    }

    /** Builds a smoothly meandering polyline with several random heading oscillations and resamples it evenly. */
    /** Linear lookup into a per-course profile array by normalised course position t in [0, 1]. */
    private static double sampleArray(double[] values, double t) {
        double p = clamp(t, 0.0, 1.0) * (values.length - 1);
        int i = (int) Math.floor(p);
        if (i >= values.length - 1) {
            return values[values.length - 1];
        }
        double f = p - i;
        return values[i] + (values[i + 1] - values[i]) * f;
    }

    /**
     * Limits vertical change along the water profile to <1 block per block of course, so adjacent columns differ by
     * at most one water level (allows clean pre-baked lip water states without fluid updates).
     */
    private static void limitSurfaceSlope(double[] surface, double length) {
        double maxStep = 0.85 * length / Math.max(1, surface.length - 1);
        for (int i = 1; i < surface.length; i++) {
            surface[i] = clamp(surface[i], surface[i - 1] - maxStep, surface[i - 1] + maxStep);
        }
    }
    private static double[][] meanderPath(SiteRandom rng, double baseAngle, double length, double wanderScale,
                                          int samples) {
        double amp1 = (0.30 + 0.42 * rng.nextDouble()) * wanderScale;
        double amp2 = (0.12 + 0.26 * rng.nextDouble()) * wanderScale;
        double amp3 = (0.04 + 0.12 * rng.nextDouble()) * wanderScale;
        double f1 = 0.55 + 0.75 * rng.nextDouble();
        double f2 = 1.30 + 1.10 * rng.nextDouble();
        double f3 = 2.50 + 1.80 * rng.nextDouble();
        double p1 = rng.nextDouble() * TAU;
        double p2 = rng.nextDouble() * TAU;
        double p3 = rng.nextDouble() * TAU;
        double drift = (rng.nextDouble() * 2.0 - 1.0) * 0.45 * wanderScale;
        int rawSteps = Math.max(48, (int) Math.ceil(length / 1.5));
        double step = length / rawSteps;
        double[] rx = new double[rawSteps + 1];
        double[] rz = new double[rawSteps + 1];
        double x = 0.0;
        double z = 0.0;
        for (int i = 0; i < rawSteps; i++) {
            double t = (i + 0.5) / rawSteps;
            double heading = baseAngle + drift * (t - 0.5)
                + amp1 * Math.sin(TAU * f1 * t + p1)
                + amp2 * Math.sin(TAU * f2 * t + p2)
                + amp3 * Math.sin(TAU * f3 * t + p3);
            x += Math.cos(heading) * step;
            z += Math.sin(heading) * step;
            rx[i + 1] = x;
            rz[i + 1] = z;
        }
        return resamplePath(rx, rz, samples);
    }

    private static double[][] resamplePath(double[] rx, double[] rz, int samples) {
        double[] cum = new double[rx.length];
        for (int i = 1; i < rx.length; i++) {
            cum[i] = cum[i - 1] + Math.hypot(rx[i] - rx[i - 1], rz[i] - rz[i - 1]);
        }
        double total = cum[cum.length - 1];
        double[] ox = new double[samples];
        double[] oz = new double[samples];
        int seg = 0;
        for (int i = 0; i < samples; i++) {
            double target = total * i / (double) (samples - 1);
            while (seg < rx.length - 2 && cum[seg + 1] < target) {
                seg++;
            }
            double span = cum[seg + 1] - cum[seg];
            double u = span <= 1.0e-9 ? 0.0 : (target - cum[seg]) / span;
            ox[i] = rx[seg] + (rx[seg + 1] - rx[seg]) * u;
            oz[i] = rz[seg] + (rz[seg + 1] - rz[seg]) * u;
        }
        return new double[][]{ox, oz};
    }

    /**
     * Width profile along the river arc: multi-scale pools/riffles, an optional gentle downstream trend and an
     * occasional broad lake-like basin bulge (smooth bell with noisy lobes). Writes the basin mask when requested.
     */
    private double[] buildRiverWidths(SiteRandom rng, int samples, double baseWidth, double length,
                                      boolean allowBasin, double[] basinMask) {
        double off1x = rng.nextDouble() * 200.0 - 100.0;
        double off1z = rng.nextDouble() * 200.0 - 100.0;
        double off2x = rng.nextDouble() * 200.0 - 100.0;
        double off2z = rng.nextDouble() * 200.0 - 100.0;
        double off3x = rng.nextDouble() * 200.0 - 100.0;
        double off3z = rng.nextDouble() * 200.0 - 100.0;
        double trend = (rng.nextDouble() * 2.0 - 1.0) * 0.32;
        boolean basin = allowBasin && rng.nextDouble() < RIVER_BASIN_CHANCE;
        double basinT = 0.22 + rng.nextDouble() * 0.56;
        double basinHalfLenBlocks = 15.0 + rng.nextDouble() * 25.0;
        double basinHalfT = basinHalfLenBlocks / Math.max(40.0, length);
        double basinRadius = 5.5 + rng.nextDouble() * 11.5;
        double basinSkew = (rng.nextDouble() * 2.0 - 1.0) * 0.30;
        double[] widths = new double[samples];
        for (int i = 0; i < samples; i++) {
            double t = i / (double) (samples - 1);
            double s = t * length;
            double endFade = 0.75 + 0.25 * smoothstep(0.0, 0.09, Math.min(t, 1.0 - t));
            double v1 = clamp(0.5 + 0.5 * this.noise.noise2(s * 0.032 + off1x, off1z + s * 0.010), 0.0, 1.0);
            double v2 = clamp(0.5 + 0.5 * this.noise.noise2(s * 0.075 + off2x, off2z - s * 0.015), 0.0, 1.0);
            double v3 = clamp(0.5 + 0.5 * this.noise.noise2(s * 0.130 + off3x, off3z + s * 0.020), 0.0, 1.0);
            double var = 0.38 + 0.58 * v1 + 0.36 * v2 + 0.24 * v3;
            double trendFactor = 1.0 + trend * (t - 0.5);
            double hw = baseWidth * endFade * var * trendFactor;
            double mask = 0.0;
            if (basin) {
                double u = (t - basinT) / basinHalfT;
                u *= (1.0 + basinSkew * u);
                if (Math.abs(u) < 1.0) {
                    double c = 0.5 + 0.5 * Math.cos(Math.PI * u);
                    mask = Math.pow(c, 0.68);
                    double lobe = 0.82 + 0.36 * clamp(
                        0.5 + 0.5 * this.noise.noise2(s * 0.055 + off3x, off3z - s * 0.025), 0.0, 1.0);
                    hw += basinRadius * mask * lobe;
                }
            }
            if (basinMask != null) {
                basinMask[i] = mask;
            }
            widths[i] = Math.max(1.25, hw);
        }
        return widths;
    }
    // ---------------------------------------------------------------------------------------------
    // Standalone finite river segments
    // ---------------------------------------------------------------------------------------------

    private River riverAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<River> cached = this.riverCache.get(key);
        if (cached == null) {
            if (this.riverCache.size() > CACHE_LIMIT) {
                this.riverCache.clear();
            }
            River computed = computeRiver(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.riverCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private River computeRiver(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, RIVER_SALT, cellX, cellZ), 0xD1B54A32L, 0L, 0L));
        double cellCenterX = cellX * RIVER_CELL + RIVER_CELL * 0.5;
        double cellCenterZ = cellZ * RIVER_CELL + RIVER_CELL * 0.5;
        double dens = clamp(this.density.at((int) Math.floor(cellCenterX), (int) Math.floor(cellCenterZ)), 0.0, 1.0);
        if (rng.nextDouble() > RIVER_CHANCE * dens) {
            return null;
        }
        double length = 180.0 + rng.nextDouble() * 160.0;
        double angle = rng.nextDouble() * TAU;
        double wanderScale = 0.68 + rng.nextDouble() * 0.50;
        int n = RIVER_SAMPLES;
        double[][] rel = meanderPath(rng, angle, length, wanderScale, n);
        double[] rx = rel[0];
        double[] rz = rel[1];
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, rx[i]);
            maxX = Math.max(maxX, rx[i]);
            minZ = Math.min(minZ, rz[i]);
            maxZ = Math.max(maxZ, rz[i]);
        }
        double midX = (minX + maxX) * 0.5;
        double midZ = (minZ + maxZ) * 0.5;
        double halfExtentX = (maxX - minX) * 0.5;
        double halfExtentZ = (maxZ - minZ) * 0.5;
        double jitterX = Math.max(0.0, RIVER_CELL * 0.5 - halfExtentX - 8.0);
        double jitterZ = Math.max(0.0, RIVER_CELL * 0.5 - halfExtentZ - 8.0);
        double centerX = cellCenterX + (rng.nextDouble() * 2.0 - 1.0) * jitterX;
        double centerZ = cellCenterZ + (rng.nextDouble() * 2.0 - 1.0) * jitterZ;
        double[] xs = new double[n];
        double[] zs = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = centerX + rx[i] - midX;
            zs[i] = centerZ + rz[i] - midZ;
        }
        double[] raw = new double[n];
        for (int i = 0; i < n; i++) {
            raw[i] = this.terrain.height((int) Math.floor(xs[i]), (int) Math.floor(zs[i]));
        }
        // Smooth the height profile so the river surface follows the broad terrain without chasing every dune.
        for (int pass = 0; pass < 2; pass++) {
            double[] next = raw.clone();
            for (int i = 1; i < n - 1; i++) {
                next[i] = raw[i - 1] * 0.25 + raw[i] * 0.5 + raw[i + 1] * 0.25;
            }
            next[0] = raw[0] * 0.72 + raw[1] * 0.28;
            next[n - 1] = raw[n - 1] * 0.72 + raw[n - 2] * 0.28;
            raw = next;
        }
        double surfaceOffX = rng.nextDouble() * 200.0 - 100.0;
        double surfaceOffZ = rng.nextDouble() * 200.0 - 100.0;
        double[] surface = new double[n];
        for (int i = 0; i < n; i++) {
            surface[i] = raw[i] - this.riverSurfaceOffset(xs[i], zs[i], surfaceOffX, surfaceOffZ);
        }
        double widthRoll = rng.nextDouble();
        double baseWidth = widthRoll < 0.50 ? 1.7 + rng.nextDouble() * 1.0
            : (widthRoll < 0.85 ? 2.7 + rng.nextDouble() * 1.6 : 4.3 + rng.nextDouble() * 1.7);
        double[] basinMask = new double[RIVER_WIDTH_SAMPLES];
        double[] width = this.buildRiverWidths(rng, RIVER_WIDTH_SAMPLES, baseWidth, length, true, basinMask);
        int basinCenter = -1;
        double bestMask = 0.0;
        for (int i = 0; i < basinMask.length; i++) {
            if (basinMask[i] > bestMask) {
                bestMask = basinMask[i];
                basinCenter = i;
            }
        }
        if (basinCenter >= 0 && bestMask > 0.35) {
            double lakeT = basinCenter / (double) (basinMask.length - 1);
            double lakeLevel = sampleArray(surface, lakeT);
            for (int i = 0; i < n; i++) {
                double t = i / (double) (n - 1);
                double m = 0.82 * sampleArray(basinMask, t);
                surface[i] = surface[i] * (1.0 - m) + lakeLevel * m;
            }
        }
        limitSurfaceSlope(surface, length);
        River river = new River(cellX, cellZ, xs, zs, surface, width, -1, null);
        if (rng.nextDouble() < RIVER_BRANCH_CHANCE) {
            river.branch = this.createBranch(river, rng, length);
        }
        if (rng.nextDouble() < BRIDGE_CHANCE) {
            river.bridge = this.createBridge(river, rng);
        }
        return river;
    }

    /** A narrower Y-fork tributary splitting from the main river channel at a shared water level. */
    private River createBranch(River main, SiteRandom rng, double mainLength) {
        int n = RIVER_BRANCH_SAMPLES;
        int mainN = main.xs.length;
        int idx = Math.max(2, Math.min(mainN - 3,
            (int) Math.round((0.28 + rng.nextDouble() * 0.40) * (mainN - 1))));
        double fx = main.xs[idx];
        double fz = main.zs[idx];
        double tx = main.xs[idx + 1] - main.xs[idx - 1];
        double tz = main.zs[idx + 1] - main.zs[idx - 1];
        double tlen = Math.hypot(tx, tz);
        if (tlen < 1.0e-4) {
            return null;
        }
        double baseAngle = Math.atan2(tz, tx);
        double side = rng.nextDouble() < 0.5 ? -1.0 : 1.0;
        double branchAngle = baseAngle + side * (0.45 + rng.nextDouble() * 0.45);
        double branchLen = Math.min(150.0, mainLength * (0.26 + rng.nextDouble() * 0.24));
        double[][] rel = meanderPath(rng, branchAngle, branchLen, 0.55 + rng.nextDouble() * 0.25, n);
        double[] xs = new double[n];
        double[] zs = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = fx + rel[0][i];
            zs[i] = fz + rel[1][i];
        }
        double[] raw = new double[n];
        for (int i = 0; i < n; i++) {
            raw[i] = this.terrain.height((int) Math.floor(xs[i]), (int) Math.floor(zs[i]));
        }
        for (int pass = 0; pass < 2; pass++) {
            double[] next = raw.clone();
            for (int i = 1; i < n - 1; i++) {
                next[i] = raw[i - 1] * 0.25 + raw[i] * 0.5 + raw[i + 1] * 0.25;
            }
            next[0] = raw[0] * 0.72 + raw[1] * 0.28;
            next[n - 1] = raw[n - 1] * 0.72 + raw[n - 2] * 0.28;
            raw = next;
        }
        double offX = rng.nextDouble() * 200.0 - 100.0;
        double offZ = rng.nextDouble() * 200.0 - 100.0;
        double forkSurf = sampleArray(main.surface, idx / (double) (mainN - 1));
        double[] surface = new double[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) (n - 1);
            double target = raw[i] - this.riverSurfaceOffset(xs[i], zs[i], offX, offZ);
            double w = smoothstep(0.0, 0.35, t);
            surface[i] = forkSurf + (target - forkSurf) * w;
        }
        limitSurfaceSlope(surface, branchLen);
        double mainWidth = main.widthAtT(idx / (double) (mainN - 1));
        double baseWidth = Math.max(1.35, mainWidth * (0.50 + rng.nextDouble() * 0.22));
        double[] widths = this.buildRiverWidths(rng, 41, baseWidth, branchLen, false, null);
        return new River(main.cellX, main.cellZ, xs, zs, surface, widths, -1, null);
    }
    private double riverSurfaceOffset(double x, double z, double offX, double offZ) {
        double n = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.028 + offX, z * 0.028 + offZ), 0.0, 1.0);
        double n2 = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.061 - offZ * 0.3, z * 0.061 + offX * 0.3), 0.0, 1.0);
        return 0.85 + 1.35 * (0.72 * n + 0.28 * n2);
    }

    private RiverBridge createBridge(River river, SiteRandom rng) {
        int idx = 5 + (int) Math.floor(rng.nextDouble() * Math.max(1, river.xs.length - 10));
        idx = Math.min(river.xs.length - 2, Math.max(1, idx));
        double width = river.widthAtT(idx / (double) (river.xs.length - 1));
        if (width > 5.2 || width < 1.6) {
            return null;
        }
        int minY = (int) Math.floor(river.surface[Math.max(0, idx - 1)]);
        int maxY = minY;
        for (int j = Math.max(0, idx - 1); j <= Math.min(river.xs.length - 1, idx + 1); j++) {
            int wy = (int) Math.floor(river.surface[j]);
            minY = Math.min(minY, wy);
            maxY = Math.max(maxY, wy);
        }
        if (maxY - minY > 1) {
            return null; // keep the deck flush with local banks instead of spanning a steep step
        }
        double tx = river.xs[idx + 1] - river.xs[idx - 1];
        double tz = river.zs[idx + 1] - river.zs[idx - 1];
        double tlen = Math.sqrt(tx * tx + tz * tz);
        if (tlen < 1.0e-4) {
            return null;
        }
        tx /= tlen;
        tz /= tlen;
        double dirX = -tz;
        double dirZ = tx;
        int waterY = (int) Math.floor(river.surface[idx]);
        double halfSpan = width + 1.8 + rng.nextDouble() * 0.8;
        double halfWidth = 1.15 + rng.nextDouble() * 0.55;
        return new RiverBridge(river.xs[idx], river.zs[idx], dirX, dirZ, halfSpan, waterY, halfWidth);
    }

    public final class River {
        final long cellX;
        final long cellZ;
        final double[] xs;
        final double[] zs;
        final double[] surface;
        final double[] widths;
        final int forcedWaterY;
        final Lake sourceLake;
        RiverBridge bridge;
        River branch;
        final double minX;
        final double maxX;
        final double minY;
        final double maxY;
        final double minZ;
        final double maxZ;

        River(long cellX, long cellZ, double[] xs, double[] zs, double[] surface, double[] widths,
              int forcedWaterY, Lake sourceLake) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.xs = xs;
            this.zs = zs;
            this.surface = surface;
            this.widths = widths;
            this.forcedWaterY = forcedWaterY;
            this.sourceLake = sourceLake;
            double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z0 = Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
            double maxW = 0.0;
            double maxS = -Double.MAX_VALUE, minS = Double.MAX_VALUE;
            for (int i = 0; i < xs.length; i++) {
                x0 = Math.min(x0, xs[i]);
                x1 = Math.max(x1, xs[i]);
                z0 = Math.min(z0, zs[i]);
                z1 = Math.max(z1, zs[i]);
                maxS = Math.max(maxS, surface[i]);
                minS = Math.min(minS, surface[i]);
            }
            for (double width : widths) {
                maxW = Math.max(maxW, width);
            }
            double pad = maxW * 2.4 + 40.0;
            this.minX = x0 - pad;
            this.maxX = x1 + pad;
            this.minZ = z0 - pad;
            this.maxZ = z1 + pad;
            this.minY = minS - 16.0;
            this.maxY = maxS + 9.0;
        }

        double widthAtT(double t) {
            return sampleArray(this.widths, t);
        }

        private ColumnSample sampleAt(double px, double pz) {
            ColumnSample own = this.sampleOwnPathAt(px, pz);
            if (this.branch == null) {
                return own;
            }
            ColumnSample b = this.branch.sampleAt(px, pz);
            if (b == null) {
                return own;
            }
            if (own == null) {
                return b;
            }
            if (b.isWater() && !own.isWater()) {
                return b;
            }
            if (own.isWater()) {
                return own;
            }
            return b.bankFactor() < own.bankFactor() ? b : own;
        }

        private ColumnSample sampleOwnPathAt(double px, double pz) {
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ) {
                return null;
            }
            int segments = this.xs.length - 1;
            double bestD2 = Double.MAX_VALUE;
            int bestSeg = 0;
            double bestT = 0.0;
            for (int i = 0; i < segments; i++) {
                double ax = this.xs[i];
                double az = this.zs[i];
                double dx = this.xs[i + 1] - ax;
                double dz = this.zs[i + 1] - az;
                double len2 = dx * dx + dz * dz;
                double t = len2 <= 1.0e-9 ? 0.0 : ((px - ax) * dx + (pz - az) * dz) / len2;
                t = clamp(t, 0.0, 1.0);
                double qx = px - (ax + dx * t);
                double qz = pz - (az + dz * t);
                double d2 = qx * qx + qz * qz;
                if (d2 < bestD2) {
                    bestD2 = d2;
                    bestSeg = i;
                    bestT = t;
                }
            }
            double d = Math.sqrt(bestD2);
            double globalT = (bestSeg + bestT) / segments;
            double hw = sampleArray(this.widths, globalT);
            double surf = this.surface[bestSeg] + (this.surface[bestSeg + 1] - this.surface[bestSeg]) * bestT;
            double bankExtra = 4.5 + Math.min(hw, 4.2) * 1.4 + Math.max(0.0, hw - 4.2) * 0.5;
            // Wider lake-like stretches get an irregular, noise-warped shoreline instead of a smooth crescent.
            double edge = 0.0;
            if (hw > 2.6) {
                double k = Math.min(1.0, (hw - 2.6) / 4.5);
                edge = k * (hw * 0.09 * RiverField.this.noise.noise2(px * 0.062 + 41.7, pz * 0.062 - 17.9)
                    + hw * 0.045 * RiverField.this.noise.noise2(px * 0.145 - 9.1, pz * 0.145 + 5.2));
            }
            double dEff = Math.max(0.0, d + edge);
            int waterY = (int) Math.floor(surf);
            double terrainH = RiverField.this.terrain.height((int) Math.floor(px), (int) Math.floor(pz));
            double diff = Math.abs(terrainH - waterY);
            double localBank = Math.max(bankExtra, Math.min(MAX_ADAPTIVE_BANK, diff * 1.6 + 2.0));
            if (dEff >= hw + localBank) {
                return null;
            }
            // (waterY is computed before the adaptive bank check so terrain height differences can widen the bank.)
            double bx0 = this.xs[bestSeg];
            double bz0 = this.zs[bestSeg];
            double bdx = this.xs[bestSeg + 1] - bx0;
            double bdz = this.zs[bestSeg + 1] - bz0;
            double bqx = px - (bx0 + bdx * bestT);
            double bqz = pz - (bz0 + bdz * bestT);
            double sideSign = (bdx * bqz - bdz * bqx) >= 0.0 ? 1.0 : -1.0;
            double signedD = sideSign * d;
            double acrossNorm = clamp(dEff / Math.max(1.0, hw), 0.0, 1.0);
            double acrossSigned = clamp((signedD + sideSign * edge) / Math.max(1.0, hw), -1.35, 1.35);
            // Deep channel trough wanders slightly left/right of centerline instead of a perfect symmetric V.
            double troughShift = 0.24 * RiverField.this.noise.noise2(px * 0.034 + 5.7, pz * 0.034 - 9.1)
                + 0.10 * RiverField.this.noise.noise2(px * 0.090 - 14.3, pz * 0.090 + 6.2);
            double distFromTrough = clamp(Math.abs(acrossSigned - troughShift) / 1.05, 0.0, 1.0);
            double crossProfile = clamp((1.0 - Math.pow(distFromTrough, 1.55))
                * (1.0 - Math.pow(acrossNorm, 2.4)), 0.0, 1.0);
            // Broad pools/riffles along the river + medium/large detail noise: organic, irregular center depth.
            double poolNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                px * 0.022 + 37.1, pz * 0.022 - 21.3), 0.0, 1.0);
            double riffleNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                px * 0.060 + 13.7, pz * 0.060 + 7.4), 0.0, 1.0);
            double detailNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                px * 0.130 - 6.3, pz * 0.130 + 2.8), 0.0, 1.0);
            double fineNoise = clamp(0.5 + 0.5 * RiverField.this.noise.noise2(
                px * 0.23 + 9.1, pz * 0.23 - 3.7), 0.0, 1.0);
            double shallow = 1.05 + hw * 0.10 + riffleNoise * 0.65;
            double deep = shallow + (1.8 + hw * 0.42 + (hw > 5.0 ? (hw - 5.0) * 0.075 : 0.0))
                * (0.78 + 0.30 * poolNoise) + 0.9 * riffleNoise + 0.75 * detailNoise + 0.55 * fineNoise;
            double depthRaw = shallow + (deep - shallow) * crossProfile;
            int depth = softBedDepth(depthRaw);
            int bedY = waterY - depth;
            if (dEff < hw) {
                if (hw >= 3.6 && d < hw * 0.62) {
                    double islandNoise = 0.65 * RiverField.this.noise.noise2(px * 0.052 + 71.2, pz * 0.052 - 19.3)
                        + 0.35 * RiverField.this.noise.noise2(px * 0.120 - 4.8, pz * 0.120 + 8.6);
                    if (islandNoise > 0.58) {
                        int islandTop = waterY + 1 + Math.min(2, (int) Math.floor((islandNoise - 0.58) * 4.0));
                        return new ColumnSample(Mode.ISLAND, 0.0, bedY, islandTop, waterY);
                    }
                }
                return new ColumnSample(Mode.CHANNEL, 0.0, bedY, 0, waterY);
            }
            double f = smoothstep(0.0, 1.0, (dEff - hw) / localBank);
            return new ColumnSample(Mode.BANK, f, bedY, 0, waterY);
        }
    }
    // ---------------------------------------------------------------------------------------------
    // Query API
    // ---------------------------------------------------------------------------------------------

    /** Samples all lakes/outlets/rivers near a column and returns the governing water body or bank. */
    public ColumnSample sample(int blockX, int blockZ) {
        double px = blockX + 0.5;
        double pz = blockZ + 0.5;
        ColumnSample bestWater = null;
        boolean bestWaterIsLake = false;
        ColumnSample bestBank = null;

        // Lakes and their outlets (outlets can extend far past their lake cell, so query with a generous margin).
        int lakeMinX = Math.floorDiv(blockX - 180, LAKE_CELL);
        int lakeMaxX = Math.floorDiv(blockX + 180, LAKE_CELL);
        int lakeMinZ = Math.floorDiv(blockZ - 180, LAKE_CELL);
        int lakeMaxZ = Math.floorDiv(blockZ + 180, LAKE_CELL);
        for (int cx = lakeMinX; cx <= lakeMaxX; cx++) {
            for (int cz = lakeMinZ; cz <= lakeMaxZ; cz++) {
                Lake lake = this.lakeAt(cx, cz);
                if (lake == null) {
                    continue;
                }
                ColumnSample lakeSample = lake.sampleAt(px, pz);
                if (lakeSample != null) {
                    if (lakeSample.isWater()) {
                        if (!bestWaterIsLake) {
                            bestWater = lakeSample;
                            bestWaterIsLake = true;
                        }
                    } else if (bestBank == null || lakeSample.bankFactor() < bestBank.bankFactor()) {
                        bestBank = lakeSample;
                    }
                }
                if (lake.outlet != null) {
                    ColumnSample outletSample = lake.outlet.sampleAt(px, pz);
                    if (outletSample != null) {
                        if (outletSample.isWater()) {
                            if (bestWater == null) {
                                bestWater = outletSample;
                                bestWaterIsLake = false;
                            }
                        } else if (bestBank == null || outletSample.bankFactor() < bestBank.bankFactor()) {
                            bestBank = outletSample;
                        }
                    }
                }
            }
        }

        // Standalone finite rivers.
        int riverMinX = Math.floorDiv(blockX - RIVER_QUERY_MARGIN, RIVER_CELL);
        int riverMaxX = Math.floorDiv(blockX + RIVER_QUERY_MARGIN, RIVER_CELL);
        int riverMinZ = Math.floorDiv(blockZ - RIVER_QUERY_MARGIN, RIVER_CELL);
        int riverMaxZ = Math.floorDiv(blockZ + RIVER_QUERY_MARGIN, RIVER_CELL);
        for (int cx = riverMinX; cx <= riverMaxX; cx++) {
            for (int cz = riverMinZ; cz <= riverMaxZ; cz++) {
                River river = this.riverAt(cx, cz);
                if (river == null) {
                    continue;
                }
                ColumnSample riverSample = river.sampleAt(px, pz);
                if (riverSample == null) {
                    continue;
                }
                if (riverSample.isWater()) {
                    if (bestWater == null) {
                        bestWater = riverSample;
                        bestWaterIsLake = false;
                    }
                } else if (bestBank == null || riverSample.bankFactor() < bestBank.bankFactor()) {
                    bestBank = riverSample;
                }
            }
        }
        return bestWater != null ? bestWater : bestBank;
    }

    /** Returns the lake whose centre is closest to the query point (for preview/commands). */
    public Lake nearestLake(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, LAKE_CELL);
        int baseCellZ = Math.floorDiv(z, LAKE_CELL);
        Lake best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r <= maxCellRadius; r++) {
            for (int cx = baseCellX - r; cx <= baseCellX + r; cx++) {
                for (int cz = baseCellZ - r; cz <= baseCellZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseCellX) != r && Math.abs(cz - baseCellZ) != r) {
                        continue;
                    }
                    Lake lake = lakeAt(cx, cz);
                    if (lake == null) {
                        continue;
                    }
                    double dx = lake.centerX - x;
                    double dz = lake.centerZ - z;
                    double d = dx * dx + dz * dz;
                    if (d < bestDistance) {
                        bestDistance = d;
                        best = lake;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    /** Natural rock bridges whose bounds intersect the box. */
    public List<RiverBridge> bridgesNear(int minX, int minZ, int maxX, int maxZ) {
        List<RiverBridge> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX - 128, RIVER_CELL);
        int cellMaxX = Math.floorDiv(maxX + 128, RIVER_CELL);
        int cellMinZ = Math.floorDiv(minZ - 128, RIVER_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + 128, RIVER_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                River river = this.riverAt(cx, cz);
                if (river != null && river.bridge != null && river.bridge.intersects(minX, minZ, maxX, maxZ)) {
                    out.add(river.bridge);
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Bridge geometry
    // ---------------------------------------------------------------------------------------------

    /** One low natural land-bridge / causeway flush with the banks across a narrow river stretch. */
    public static final class RiverBridge {
        public final double centerX;
        public final double centerZ;
        public final double dirX;
        public final double dirZ;
        public final double halfSpan;
        public final int waterY;
        public final double halfWidth;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;

        RiverBridge(double centerX, double centerZ, double dirX, double dirZ, double halfSpan, int waterY,
                    double halfWidth) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.halfSpan = halfSpan;
            this.waterY = waterY;
            this.halfWidth = halfWidth;
            double pad = Math.max(halfSpan, halfWidth) + 2.5;
            this.minX = centerX - pad;
            this.maxX = centerX + pad;
            this.minZ = centerZ - pad;
            this.maxZ = centerZ + pad;
            this.minY = waterY;
            this.maxY = waterY + 1.0;
        }

        public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        public boolean contains(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py >= this.maxY
                || pz < this.minZ || pz > this.maxZ) {
                return false;
            }
            double rx = px - this.centerX;
            double rz = pz - this.centerZ;
            double along = (rx * this.dirX + rz * this.dirZ) / this.halfSpan;
            double perp = (-rx * this.dirZ + rz * this.dirX) / this.halfWidth;
            return Math.pow(Math.abs(along), 2.6) + Math.pow(Math.abs(perp), 2.6) <= 1.0;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static double bezier(double p0, double p1, double p2, double p3, double t) {
        double u = 1.0 - t;
        return u * u * u * p0 + 3.0 * u * u * t * p1 + 3.0 * u * t * t * p2 + t * t * t * p3;
    }

    private static double[] sampleBezierX(double p0, double p1, double p2, double p3, int n) {
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = bezier(p0, p1, p2, p3, i / (double) (n - 1));
        }
        return out;
    }

    private static double[] sampleBezierZ(double p0, double p1, double p2, double p3, int n) {
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = bezier(p0, p1, p2, p3, i / (double) (n - 1));
        }
        return out;
    }

    private static long pack(long cellX, long cellZ) {
        return (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    /** Soft-saturating organic depth: 2 at shallow edge, smoothly approaching ~12 in the deepest basin centers. */
    private static int softBedDepth(double depthRaw) {
        double soft = 2.0 + 12.5 * (1.0 - Math.exp(-Math.max(0.0, depthRaw - 1.0) / 8.5));
        return Math.max(2, Math.min(12, (int) Math.floor(soft)));
    }
    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static long mix(long seed, long salt, long a, long b) {
        long h = seed ^ (salt * 0x9E3779B97F4A7C15L);
        h ^= a * 0xC2B2AE3D27D4EB4FL;
        h = Long.rotateLeft(h, 27) * 0x3C79AC492BA7B653L;
        h ^= b * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        return h ^ (h >>> 33);
    }

    private static final class SiteRandom {
        private long state;

        SiteRandom(long seed) {
            this.state = seed;
        }

        long nextLong() {
            this.state += 0x9E3779B97F4A7C15L;
            long z = this.state;
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        double nextDouble() {
            return (this.nextLong() >>> 11) * 0x1.0p-53;
        }
    }

    /** Debug/preview helper: counts columns of each mode + bridges in a square. */
    public int[] debugStats(int centerX, int centerZ, int halfSize) {
        int channel = 0;
        int island = 0;
        int bank = 0;
        for (int x = centerX - halfSize; x <= centerX + halfSize; x += 2) {
            for (int z = centerZ - halfSize; z <= centerZ + halfSize; z += 2) {
                ColumnSample s = this.sample(x, z);
                if (s == null) {
                    continue;
                }
                switch (s.mode()) {
                    case CHANNEL -> channel++;
                    case ISLAND -> island++;
                    case BANK -> bank++;
                    default -> {
                    }
                }
            }
        }
        return new int[]{channel, island, bank,
            this.bridgesNear(centerX - halfSize, centerZ - halfSize, centerX + halfSize, centerZ + halfSize).size()};
    }
}
