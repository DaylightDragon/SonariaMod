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
    public static final int RIVER_CELL = 256;
    public static final double LAKE_CHANCE = 0.36;
    public static final double RIVER_CHANCE = 0.84;
    public static final double OUTLET_CHANCE = 0.42;
    public static final double BRIDGE_CHANCE = 0.14;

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
            this.outerReach = Math.max(radius, radius * aspect) * 1.5 + bankExtra + 3.0;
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
                double depth = 2.2 + (1.0 - Math.min(1.0, sd)) * (1.8 + Math.min(3.2, this.radius * 0.12));
                int bedY = this.waterY - Math.max(2, (int) Math.floor(depth));
                return new ColumnSample(Mode.CHANNEL, 0.0, bedY, 0, this.waterY);
            }
            double avgRadius = Math.max(this.radius * 0.62, this.radius * this.aspect);
            double dPhys = (sd - 1.0) * avgRadius;
            if (dPhys >= this.bankExtra) {
                return null;
            }
            double t = smoothstep(0.0, 1.0, dPhys / this.bankExtra);
            int bedY = this.waterY - (2 + (int) Math.min(4.0, this.radius * 0.14));
            return new ColumnSample(Mode.BANK, t, bedY, 0, this.waterY);
        }
    }

    private River createOutlet(Lake lake, SiteRandom rng) {
        double angle = rng.nextDouble() * Math.PI * 2.0;
        double dirX = Math.cos(angle);
        double dirZ = Math.sin(angle);
        double[] start = lake.edgePoint(dirX, dirZ, 0.88);
        double length = 42.0 + rng.nextDouble() * 50.0;
        double perpX = -dirZ;
        double perpZ = dirX;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * length * 0.30;
        double p0x = start[0];
        double p0z = start[1];
        double p3x = p0x + dirX * length;
        double p3z = p0z + dirZ * length;
        double p1x = p0x + dirX * length * 0.35 + perpX * bend;
        double p1z = p0z + dirZ * length * 0.35 + perpZ * bend;
        double p2x = p0x + dirX * length * 0.68 + perpX * bend * 0.75;
        double p2z = p0z + dirZ * length * 0.68 + perpZ * bend * 0.75;
        double[] surface = new double[9];
        double[] width = new double[9];
        double baseWidth = 1.70 + rng.nextDouble() * 1.45;
        double surfOffX = rng.nextDouble() * 200.0 - 100.0;
        double surfOffZ = rng.nextDouble() * 200.0 - 100.0;
        for (int i = 0; i < 9; i++) {
            double t = i / 8.0;
            double px = bezier(p0x, p1x, p2x, p3x, t);
            double pz = bezier(p0z, p1z, p2z, p3z, t);
            double raw = this.terrain.height((int) Math.floor(px), (int) Math.floor(pz))
                - this.riverSurfaceOffset(px, pz, surfOffX, surfOffZ);
            double w = smoothstep(0.0, 0.58, t);
            surface[i] = lake.waterY + (raw - lake.waterY) * w;
            double endFade = 0.78 + 0.22 * smoothstep(0.0, 0.12, Math.min(t, 1.0 - t));
            double var = 0.82 + 0.30 * clamp(0.5 + 0.5 * this.noise.noise2(px * 0.040 + 13.7, pz * 0.040 - 6.1), 0.0, 1.0);
            width[i] = baseWidth * endFade * var;
        }
        return new River(-1L, -1L, sampleBezierX(p0x, p1x, p2x, p3x, 9), sampleBezierZ(p0z, p1z, p2z, p3z, 9),
            surface, width, lake.waterY, null);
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
        double cx = cellX * RIVER_CELL + RIVER_CELL * 0.5;
        double cz = cellZ * RIVER_CELL + RIVER_CELL * 0.5;
        double dens = clamp(this.density.at((int) Math.floor(cx), (int) Math.floor(cz)), 0.0, 1.0);
        if (rng.nextDouble() > RIVER_CHANCE * dens) {
            return null;
        }
        double length = 120.0 + rng.nextDouble() * 105.0;
        double maxJitter = Math.max(3.0, RIVER_CELL * 0.5 - length * 0.5 - 10.0);
        cx += (rng.nextDouble() * 2.0 - 1.0) * maxJitter;
        cz += (rng.nextDouble() * 2.0 - 1.0) * maxJitter;
        double angle = rng.nextDouble() * Math.PI * 2.0;
        double dirX = Math.cos(angle);
        double dirZ = Math.sin(angle);
        double perpX = -dirZ;
        double perpZ = dirX;
        double bend1 = (rng.nextDouble() * 2.0 - 1.0) * length * 0.26;
        double bend2 = (rng.nextDouble() * 2.0 - 1.0) * length * 0.26;
        double p0x = cx - dirX * length * 0.5;
        double p0z = cz - dirZ * length * 0.5;
        double p3x = cx + dirX * length * 0.5;
        double p3z = cz + dirZ * length * 0.5;
        double p1x = p0x + dirX * length * 0.33 + perpX * bend1;
        double p1z = p0z + dirZ * length * 0.33 + perpZ * bend1;
        double p2x = p0x + dirX * length * 0.67 + perpX * bend2;
        double p2z = p0z + dirZ * length * 0.67 + perpZ * bend2;
        int n = 17;
        double[] xs = sampleBezierX(p0x, p1x, p2x, p3x, n);
        double[] zs = sampleBezierZ(p0z, p1z, p2z, p3z, n);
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
        double baseWidth = widthRoll < 0.55 ? 2.0 + rng.nextDouble() * 1.2
            : (widthRoll < 0.86 ? 3.2 + rng.nextDouble() * 1.5 : 4.8 + rng.nextDouble() * 1.8);
        double[] width = new double[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) (n - 1);
            double endFade = 0.78 + 0.22 * smoothstep(0.0, 0.11, Math.min(t, 1.0 - t));
            double var = 0.82 + 0.34 * clamp(0.5 + 0.5 * this.noise.noise2(
                xs[i] * 0.040 + 13.7, zs[i] * 0.040 - 6.1), 0.0, 1.0);
            width[i] = baseWidth * endFade * var;
        }
        River river = new River(cellX, cellZ, xs, zs, surface, width, -1, null);
        if (rng.nextDouble() < BRIDGE_CHANCE) {
            river.bridge = this.createBridge(river, rng);
        }
        return river;
    }

    private double riverSurfaceOffset(double x, double z, double offX, double offZ) {
        double n = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.028 + offX, z * 0.028 + offZ), 0.0, 1.0);
        double n2 = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.061 - offZ * 0.3, z * 0.061 + offX * 0.3), 0.0, 1.0);
        return 0.85 + 1.35 * (0.72 * n + 0.28 * n2);
    }

    private RiverBridge createBridge(River river, SiteRandom rng) {
        int idx = 6 + (int) Math.floor(rng.nextDouble() * 6.0);
        idx = Math.min(river.xs.length - 2, Math.max(1, idx));
        double width = river.widths[idx];
        if (width > 4.7 || width < 1.5) {
            return null;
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
        double halfSpan = width + 2.5;
        double narrow = 1.0 - clamp((width - 1.5) / 3.2, 0.0, 1.0);
        double rise = 2.2 + 1.5 * narrow + rng.nextDouble() * 0.7;
        double halfWidth = 1.15 + rng.nextDouble() * 0.45;
        double halfThick = 0.78 + rng.nextDouble() * 0.30;
        return new RiverBridge(river.xs[idx], river.zs[idx], dirX, dirZ, halfSpan, waterY, rise, halfWidth, halfThick);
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
                maxW = Math.max(maxW, widths[i]);
                maxS = Math.max(maxS, surface[i]);
                minS = Math.min(minS, surface[i]);
            }
            double pad = maxW * 2.4 + 12.0;
            this.minX = x0 - pad;
            this.maxX = x1 + pad;
            this.minZ = z0 - pad;
            this.maxZ = z1 + pad;
            this.minY = minS - 9.0;
            this.maxY = maxS + 9.0;
        }

        private ColumnSample sampleAt(double px, double pz) {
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
            double hw = this.widths[bestSeg] + (this.widths[bestSeg + 1] - this.widths[bestSeg]) * bestT;
            double surf = this.surface[bestSeg] + (this.surface[bestSeg + 1] - this.surface[bestSeg]) * bestT;
            double bankExtra = 4.5 + hw * 1.4;
            if (d >= hw + bankExtra) {
                return null;
            }
            int waterY = (int) Math.floor(surf);
            double globalT = (bestSeg + bestT) / (double) segments;
            int depth = Math.max(2, (int) Math.floor(2.0 + hw * 0.38));
            int bedY = waterY - depth;
            if (d < hw) {
                if (hw >= 3.2 && d < hw * 0.62) {
                    double islandNoise = 0.65 * RiverField.this.noise.noise2(px * 0.052 + 71.2, pz * 0.052 - 19.3)
                        + 0.35 * RiverField.this.noise.noise2(px * 0.120 - 4.8, pz * 0.120 + 8.6);
                    if (islandNoise > 0.58) {
                        int islandTop = waterY + 1 + Math.min(2, (int) Math.floor((islandNoise - 0.58) * 4.0));
                        return new ColumnSample(Mode.ISLAND, 0.0, bedY, islandTop, waterY);
                    }
                }
                return new ColumnSample(Mode.CHANNEL, 0.0, bedY, 0, waterY);
            }
            double f = smoothstep(0.0, 1.0, (d - hw) / bankExtra);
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
        int riverMinX = Math.floorDiv(blockX - 122, RIVER_CELL);
        int riverMaxX = Math.floorDiv(blockX + 122, RIVER_CELL);
        int riverMinZ = Math.floorDiv(blockZ - 122, RIVER_CELL);
        int riverMaxZ = Math.floorDiv(blockZ + 122, RIVER_CELL);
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

    /** One natural rounded rock bridge spanning a narrow river stretch. */
    public static final class RiverBridge {
        public final double centerX;
        public final double centerZ;
        public final double dirX;
        public final double dirZ;
        public final double halfSpan;
        public final int waterY;
        public final double baseY;
        public final double rise;
        public final double halfWidth;
        public final double halfThick;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;

        RiverBridge(double centerX, double centerZ, double dirX, double dirZ, double halfSpan, int waterY,
                    double rise, double halfWidth, double halfThick) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.halfSpan = halfSpan;
            this.waterY = waterY;
            this.baseY = waterY + 1.1;
            this.rise = rise;
            this.halfWidth = halfWidth;
            this.halfThick = halfThick;
            double pad = Math.max(halfSpan, halfWidth) + 2.5;
            this.minX = centerX - pad;
            this.maxX = centerX + pad;
            this.minZ = centerZ - pad;
            this.maxZ = centerZ + pad;
            this.minY = this.baseY - halfThick - 2.0;
            this.maxY = this.baseY + rise + halfThick + 2.0;
        }

        public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        public boolean contains(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY
                || pz < this.minZ || pz > this.maxZ) {
                return false;
            }
            double rx = px - this.centerX;
            double rz = pz - this.centerZ;
            double along = rx * this.dirX + rz * this.dirZ;
            double t = along / this.halfSpan;
            if (t < -1.0 || t > 1.0) {
                return false;
            }
            double perp = -rx * this.dirZ + rz * this.dirX;
            double centerY = this.baseY + this.rise * (1.0 - t * t);
            double dy = py - centerY;
            double q = (perp / this.halfWidth) * (perp / this.halfWidth)
                + (dy / this.halfThick) * (dy / this.halfThick);
            return q < 1.0;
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
