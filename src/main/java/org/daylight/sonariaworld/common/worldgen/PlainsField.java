package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the lush Plains biome ("Равнины").
 *
 * <p>Mostly gentle/flat green meadows with an internal flatness family (flat meadow, rolling grassland, rugged
 * outcrop land driven by a smooth low-frequency {@code ruggedness} field), winding dark soil/rock patches, shallow
 * sandy ponds/lakes and small rock-spring waterfalls. Craggy "strange mountains" are assembled deterministically from
 * simple rounded primitives (vertical columns, horizontal mushroom slabs, ellipsoid blobs and blob-chain arches),
 * smooth-unioned, warped by low-frequency noise, roughened with angular lobes and carved with oval windows and shallow
 * side cave pockets (usually not through). Every column is deterministic and chunk-boundary safe.</p>
 */
public final class PlainsField {
    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;
    public static final int SEA_LEVEL = 63;

    // Material ids (mapped to vanilla block states by the NeoForge generator).
    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int STONE = 2;
    public static final int DEEPSLATE = 3;
    public static final int TUFF = 4;
    public static final int ANDESITE = 5;
    public static final int GRANITE = 6;
    public static final int MOSSY_COBBLE = 7;
    public static final int COBBLE = 8;
    public static final int GRAVEL = 9;
    public static final int CLAY = 10;
    public static final int SAND = 11;
    public static final int MUD = 12;
    public static final int GRASS = 13;
    public static final int MOSS = 14;
    public static final int PODZOL = 15;
    public static final int DIRT = 16;
    public static final int COARSE_DIRT = 17;
    public static final int ROOTED_DIRT = 18;
    public static final int WATER = 19;
    public static final int BASALT = 20;
    public static final int MATERIAL_COUNT = 21;

    public static final int FORMATION_CELL = 132;
    public static final int POND_CELL = 112;
    public static final int SPRING_CELL = 176;
    public static final double FORMATION_CHANCE = 0.42;
    public static final double POND_CHANCE = 0.64;
    public static final double SPRING_CHANCE = 0.30;
    private static final int FORMATION_CACHE_LIMIT = 2048;

    private static final long NOISE_SALT = 0x50A1A5E5L;
    private static final long FORMATION_SALT = 0x7C1D4A93L;
    private static final long POND_SALT = 0x2D9B6F41L;
    private static final long SPRING_SALT = 0x6E4C8B27L;

    private static final ConcurrentHashMap<Long, PlainsField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, PlainsField> COMBINED_FEATURE_FIELDS = new ConcurrentHashMap<>();
    private static final double MAX_FORMATION_REACH = 64.0;
    private static final double MAX_POND_REACH = 32.0;
    private static final double MAX_SPRING_REACH = 38.0;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<FormationSite>> formationCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Pond>> pondCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<SpringSite>> springCache = new ConcurrentHashMap<>();

    public PlainsField(long seed) {
        this(seed, 0);
    }

    public PlainsField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, NOISE_SALT, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Base terrain height and internal flatness families
    // ---------------------------------------------------------------------------------------------

    public static double rawCombinedHeight(long seed, int x, int z) {
        PlainsField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new PlainsField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    /**
     * True if any accepted combined-world Plains feature (rock formation, pond or rock-spring waterfall) footprint
     * overlaps the given inclusive block box. Used by the combined chunk generator to route those chunks to the Plains
     * delegate so border-straddling formations/ponds are never sliced at a chunk wall.
     */
    public static boolean combinedFeatureIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        PlainsField field = COMBINED_FEATURE_FIELDS.computeIfAbsent(seed, s -> new PlainsField(s, 512));
        return field.featureIntersects(minX, minZ, maxX, maxZ);
    }

    private boolean featureIntersects(int minX, int minZ, int maxX, int maxZ) {
        int fcx0 = Math.floorDiv((int) Math.floor(minX - MAX_FORMATION_REACH), FORMATION_CELL);
        int fcx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_FORMATION_REACH), FORMATION_CELL);
        int fcz0 = Math.floorDiv((int) Math.floor(minZ - MAX_FORMATION_REACH), FORMATION_CELL);
        int fcz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_FORMATION_REACH), FORMATION_CELL);
        for (int cx = fcx0; cx <= fcx1; cx++) {
            for (int cz = fcz0; cz <= fcz1; cz++) {
                FormationSite site = this.formationAt(cx, cz);
                if (site == null) {
                    continue;
                }
                if (circleOverlapsBox(site.centerX, site.centerZ, site.reach + 2.0, minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        int pcx0 = Math.floorDiv((int) Math.floor(minX - MAX_POND_REACH), POND_CELL);
        int pcx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_POND_REACH), POND_CELL);
        int pcz0 = Math.floorDiv((int) Math.floor(minZ - MAX_POND_REACH), POND_CELL);
        int pcz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_POND_REACH), POND_CELL);
        for (int cx = pcx0; cx <= pcx1; cx++) {
            for (int cz = pcz0; cz <= pcz1; cz++) {
                Pond pond = this.pondAt(cx, cz);
                if (pond == null) {
                    continue;
                }
                if (circleOverlapsBox(pond.centerX, pond.centerZ, pond.shape.reach + 2.0, minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        int scx0 = Math.floorDiv((int) Math.floor(minX - MAX_SPRING_REACH), SPRING_CELL);
        int scx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_SPRING_REACH), SPRING_CELL);
        int scz0 = Math.floorDiv((int) Math.floor(minZ - MAX_SPRING_REACH), SPRING_CELL);
        int scz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_SPRING_REACH), SPRING_CELL);
        for (int cx = scx0; cx <= scx1; cx++) {
            for (int cz = scz0; cz <= scz1; cz++) {
                SpringSite spring = this.springAt(cx, cz);
                if (spring == null) {
                    continue;
                }
                if (circleOverlapsBox(spring.centerX, spring.centerZ, spring.reach + 2.0, minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean circleOverlapsBox(double cx, double cz, double r, int minX, int minZ, int maxX, int maxZ) {
        double nx = Math.max(minX, Math.min(cx, maxX + 1.0));
        double nz = Math.max(minZ, Math.min(cz, maxZ + 1.0));
        double dx = cx - nx;
        double dz = cz - nz;
        return dx * dx + dz * dz < r * r;
    }

    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    /**
     * Smooth low-frequency flatness family: 0 = almost flat meadow, 1 = rolling/rugged rocky grassland. Controls base
     * relief amplitude and rock formation scale; visible as soft sub-regions inside the single Plains biome.
     */
    public double ruggedness(double x, double z) {
        double n = 0.62 * this.noise.noise2(x * 0.0036 + 13.2, z * 0.0036 - 8.4)
            + 0.38 * this.noise.noise2(x * 0.0092 - 5.7, z * 0.0092 + 11.1);
        return smoothstep(-0.24, 0.26, n);
    }

    double rawBaseHeight(int x, int z) {
        double wx = x + 26.0 * this.fbm2(x * 0.0032 + 7.1, z * 0.0032 - 4.8, 2);
        double wz = z + 26.0 * this.fbm2(x * 0.0032 - 11.6, z * 0.0032 + 9.2, 2);
        double macro = this.fbm2(wx * 0.0040 + 2.4, wz * 0.0040 - 6.7, 3);
        double medium = this.fbm2(wx * 0.0125 - 8.1, wz * 0.0125 + 5.3, 2);
        double detail = this.noise.noise2(wx * 0.040 + 3.3, wz * 0.040 - 7.9);
        double rugged = this.ruggedness(wx, wz);
        double amp = 1.25 + 7.2 * rugged * rugged;
        return 69.4 + amp * (0.58 * macro + 0.30 * medium + 0.12 * detail) + 0.75 * medium;
    }

    private double fbm2(double x, double z, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amplitude * this.noise.noise2(x * frequency, z * frequency);
            norm += amplitude;
            amplitude *= 0.5;
            frequency *= 2.0;
        }
        return sum / norm;
    }

    // ---------------------------------------------------------------------------------------------
    // Shared pond-like basin shape (used by Plains ponds and rock-spring plunge pools)
    // ---------------------------------------------------------------------------------------------

    static final class BasinShape {
        final double cx;
        final double cz;
        final double radius;
        final double aspect;
        final double cos;
        final double sin;
        final double phase1;
        final double phase2;
        final double noiseX;
        final double noiseZ;
        final double reach;

        BasinShape(double cx, double cz, double radius, double aspect, double cos, double sin,
                   double phase1, double phase2, double noiseX, double noiseZ) {
            this.cx = cx;
            this.cz = cz;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.phase1 = phase1;
            this.phase2 = phase2;
            this.noiseX = noiseX;
            this.noiseZ = noiseZ;
            this.reach = radius * Math.max(1.0, aspect) * 1.38 + 1.0;
        }

        double shape(ArchDesertField.SeedNoise noise, double px, double pz) {
            double dx = px - this.cx;
            double dz = pz - this.cz;
            double u = dx * this.cos + dz * this.sin;
            double v = (-dx * this.sin + dz * this.cos) / this.aspect;
            double rr = Math.sqrt(u * u + v * v);
            double theta = Math.atan2(v, u);
            double edge = 1.0 + 0.13 * Math.sin(3.0 * theta + this.phase1)
                + 0.08 * Math.sin(5.0 * theta + this.phase2)
                + 0.11 * noise.noise2(px * 0.045 + this.noiseX, pz * 0.045 + this.noiseZ)
                + 0.06 * noise.noise2(px * 0.11 - this.noiseZ, pz * 0.11 + this.noiseX);
            return (rr / this.radius) / clamp(edge, 0.66, 1.38);
        }
    }

    public static final class Pond {
        public final long cellX;
        public final long cellZ;
        final BasinShape shape;
        final int waterY;
        final int maxDepth;
        public final double centerX;
        public final double centerZ;
        public final double radius;

        Pond(long cellX, long cellZ, BasinShape shape, int waterY, int maxDepth) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.shape = shape;
            this.waterY = waterY;
            this.maxDepth = maxDepth;
            this.centerX = shape.cx;
            this.centerZ = shape.cz;
            this.radius = shape.radius;
        }

        double shape(double px, double pz, ArchDesertField.SeedNoise noise) {
            return this.shape.shape(noise, px, pz);
        }

        public double outerReach() {
            return this.shape.reach;
        }

        public int waterY() {
            return this.waterY;
        }
    }

    public Pond pondAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Pond> cached = this.pondCache.get(key);
        if (cached == null) {
            if (this.pondCache.size() > FORMATION_CACHE_LIMIT) {
                this.pondCache.clear();
            }
            cached = Optional.ofNullable(this.computePond(cellX, cellZ));
            this.pondCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Pond computePond(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, POND_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > POND_CHANCE) {
            return null;
        }
        double centerX = cellX * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        double centerZ = cellZ * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        double sizeRoll = rng.nextDouble();
        double radius;
        if (sizeRoll < 0.30) {
            radius = 4.2 + rng.nextDouble() * 3.2;
        } else if (sizeRoll < 0.72) {
            radius = 7.4 + rng.nextDouble() * 4.4;
        } else if (sizeRoll < 0.93) {
            radius = 11.8 + rng.nextDouble() * 2.8;
        } else {
            radius = 14.6 + rng.nextDouble() * 1.4;
        }
        double aspect = 0.76 + rng.nextDouble() * 0.42;
        double angle = rng.nextDouble() * Math.PI;
        BasinShape shape = new BasinShape(centerX, centerZ, radius, aspect, Math.cos(angle), Math.sin(angle),
            rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0);
        if (this.borderGrid > 0) {
            if (!this.centerInPlainsBiome(centerX, centerZ)) {
                return null;
            }
            double routeReach = shape.reach + 18.0;
            int x0 = (int) Math.floor(centerX - routeReach);
            int z0 = (int) Math.floor(centerZ - routeReach);
            int x1 = (int) Math.ceil(centerX + routeReach);
            int z1 = (int) Math.ceil(centerZ + routeReach);
            if (this.overlapsHigherPriorityRoute(x0, z0, x1, z1)) {
                return null;
            }
        }
        double minRim = Double.MAX_VALUE;
        double rimDist = radius * Math.max(1.0, aspect) * 1.34 + 0.8;
        for (int i = 0; i < 20; i++) {
            double a = i * (Math.PI * 2.0 / 20.0);
            double px = centerX + Math.cos(a) * rimDist;
            double pz = centerZ + Math.sin(a) * rimDist;
            minRim = Math.min(minRim, this.baseHeight((int) Math.floor(px), (int) Math.floor(pz)));
        }
        int waterY = (int) Math.floor(minRim) - 1;
        int maxDepth = clampInt(2 + (int) Math.floor(radius / 6.5), 2, 4);
        return new Pond(cellX, cellZ, shape, waterY, maxDepth);
    }

    // ---------------------------------------------------------------------------------------------
    // Rock-spring waterfalls (small top basin + spillway notch + falling water slot + plunge pool)
    // ---------------------------------------------------------------------------------------------

    public static final class SpringSite {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        final double moundR;
        final double aspect;
        final double cos;
        final double sin;
        final double basinR;
        final int topY;
        final double fx;
        final double fz;
        final BasinShape pool;
        final int poolWaterY;
        final double phase1;
        final double phase2;
        final double noiseX;
        final double noiseZ;
        final double reach;

        SpringSite(long cellX, long cellZ, double centerX, double centerZ, double moundR, double aspect,
                   double cos, double sin, double basinR, int topY, double fx, double fz,
                   BasinShape pool, int poolWaterY, double phase1, double phase2, double noiseX, double noiseZ,
                   double reach) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.moundR = moundR;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.basinR = basinR;
            this.topY = topY;
            this.fx = fx;
            this.fz = fz;
            this.pool = pool;
            this.poolWaterY = poolWaterY;
            this.phase1 = phase1;
            this.phase2 = phase2;
            this.noiseX = noiseX;
            this.noiseZ = noiseZ;
            this.reach = reach;
        }

        public double outerReach() {
            return this.reach;
        }

        public int topY() {
            return this.topY;
        }

        public int poolWaterY() {
            return this.poolWaterY;
        }

        public double fallX() {
            return this.fx;
        }

        public double fallZ() {
            return this.fz;
        }

        double moundShape(ArchDesertField.SeedNoise noise, double px, double pz) {
            double wx = px + 1.2 * noise.noise2(px * 0.052 + this.phase1, pz * 0.052 + this.phase2)
                + 0.4 * noise.noise2(px * 0.13 - this.phase2, pz * 0.13 + this.phase1);
            double wz = pz + 1.2 * noise.noise2(px * 0.052 - this.phase2 + 17.0, pz * 0.052 + this.phase1 - 9.0)
                + 0.4 * noise.noise2(px * 0.13 + this.phase1, pz * 0.13 - this.phase2);
            double dx = wx - this.centerX;
            double dz = wz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = (-dx * this.sin + dz * this.cos) / this.aspect;
            double rr = Math.sqrt(u * u + v * v);
            double theta = Math.atan2(v, u);
            double edge = 1.0 + 0.11 * Math.sin(3.0 * theta + this.phase1)
                + 0.07 * Math.sin(5.0 * theta + this.phase2)
                + 0.07 * noise.noise2(px * 0.085 + this.noiseX, pz * 0.085 + this.noiseZ);
            return (rr / this.moundR) / clamp(edge, 0.68, 1.35);
        }
    }

    public SpringSite springAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<SpringSite> cached = this.springCache.get(key);
        if (cached == null) {
            if (this.springCache.size() > FORMATION_CACHE_LIMIT) {
                this.springCache.clear();
            }
            cached = Optional.ofNullable(this.computeSpring(cellX, cellZ));
            this.springCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private SpringSite computeSpring(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, SPRING_SALT, cellX, cellZ), 0x3A5C1E27L, 0L, 0L));
        if (rng.nextDouble() > SPRING_CHANCE) {
            return null;
        }
        double centerX = cellX * SPRING_CELL + SPRING_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
        double centerZ = cellZ * SPRING_CELL + SPRING_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
        double moundR = 7.5 + rng.nextDouble() * 4.5;
        double aspect = 0.82 + rng.nextDouble() * 0.36;
        double angle = rng.nextDouble() * Math.PI;
        double basinR = moundR * (0.30 + rng.nextDouble() * 0.10);
        double fallAngle = rng.nextDouble() * Math.PI * 2.0;
        double fx = Math.cos(fallAngle);
        double fz = Math.sin(fallAngle);
        double poolR = 4.2 + rng.nextDouble() * 1.9;
        double poolAspect = 0.82 + rng.nextDouble() * 0.32;
        double poolAngle = rng.nextDouble() * Math.PI;
        double poolDist = moundR * 1.02 + poolR * 0.72;
        double poolCx = centerX + fx * poolDist;
        double poolCz = centerZ + fz * poolDist;
        BasinShape pool = new BasinShape(poolCx, poolCz, poolR, poolAspect,
            Math.cos(poolAngle), Math.sin(poolAngle), rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0);
        double reach = Math.max(moundR * 1.44 + 3.2, poolDist + pool.reach + 2.0);
        if (this.borderGrid > 0) {
            if (!this.centerInPlainsBiome(centerX, centerZ)) {
                return null;
            }
            double routeReach = reach + 18.0;
            int x0 = (int) Math.floor(centerX - routeReach);
            int z0 = (int) Math.floor(centerZ - routeReach);
            int x1 = (int) Math.ceil(centerX + routeReach);
            int z1 = (int) Math.ceil(centerZ + routeReach);
            if (this.overlapsHigherPriorityRoute(x0, z0, x1, z1)) {
                return null;
            }
        }
        if (this.overlapsPond(centerX, centerZ, reach, 1.0)) {
            return null;
        }
        double minRim = Double.MAX_VALUE;
        double poolRim = pool.reach - 0.8;
        for (int i = 0; i < 18; i++) {
            double a = i * (Math.PI * 2.0 / 18.0);
            double px = poolCx + Math.cos(a) * poolRim;
            double pz = poolCz + Math.sin(a) * poolRim;
            minRim = Math.min(minRim, this.baseHeight((int) Math.floor(px), (int) Math.floor(pz)));
        }
        int poolWaterY = (int) Math.floor(minRim) - 1;
        double baseC = this.baseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double maxFoot = baseC;
        for (int i = 0; i < 8; i++) {
            double a = i * (Math.PI / 4.0);
            maxFoot = Math.max(maxFoot, this.baseHeight(
                (int) Math.floor(centerX + Math.cos(a) * moundR * 0.72),
                (int) Math.floor(centerZ + Math.sin(a) * moundR * 0.72)));
        }
        int topY = (int) Math.floor(baseC) + 7 + rng.nextInt(6);
        topY = Math.max(topY, (int) Math.floor(maxFoot) + 5);
        topY = Math.max(topY, poolWaterY + 4);
        return new SpringSite(cellX, cellZ, centerX, centerZ, moundR, aspect, Math.cos(angle), Math.sin(angle),
            basinR, topY, fx, fz, pool, poolWaterY, rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * 180.0 - 90.0,
            rng.nextDouble() * 180.0 - 90.0, reach);
    }

    private boolean overlapsPond(double cx, double cz, double reach, double factor) {
        int minX = Math.floorDiv((int) Math.floor(cx - reach - 26.0), POND_CELL);
        int maxX = Math.floorDiv((int) Math.ceil(cx + reach + 26.0), POND_CELL);
        int minZ = Math.floorDiv((int) Math.floor(cz - reach - 26.0), POND_CELL);
        int maxZ = Math.floorDiv((int) Math.ceil(cz + reach + 26.0), POND_CELL);
        for (int px = minX; px <= maxX; px++) {
            for (int pz = minZ; pz <= maxZ; pz++) {
                Pond pond = this.pondAt(px, pz);
                if (pond == null) {
                    continue;
                }
                double dx = pond.centerX - cx;
                double dz = pond.centerZ - cz;
                double r = reach + pond.shape.reach * factor;
                if (dx * dx + dz * dz < r * r) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean overlapsSpring(double cx, double cz, double reach) {
        int minX = Math.floorDiv((int) Math.floor(cx - reach - 34.0), SPRING_CELL);
        int maxX = Math.floorDiv((int) Math.ceil(cx + reach + 34.0), SPRING_CELL);
        int minZ = Math.floorDiv((int) Math.floor(cz - reach - 34.0), SPRING_CELL);
        int maxZ = Math.floorDiv((int) Math.ceil(cz + reach + 34.0), SPRING_CELL);
        for (int sx = minX; sx <= maxX; sx++) {
            for (int sz = minZ; sz <= maxZ; sz++) {
                SpringSite spring = this.springAt(sx, sz);
                if (spring == null) {
                    continue;
                }
                double dx = spring.centerX - cx;
                double dz = spring.centerZ - cz;
                double r = reach + spring.reach;
                if (dx * dx + dz * dz < r * r) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Primitive-sculpted rock formations
    // ---------------------------------------------------------------------------------------------

    private static final int PRIM_CYL = 0;
    private static final int PRIM_DISC = 1;
    private static final int PRIM_BLOB = 2;

    static final class Primitive {
        final int kind;
        final double cx, cy, cz;
        final double a, b, c;
        final double cos, sin;
        final double phase, phase2;
        final double round;
        final double tx, tz;

        Primitive(int kind, double cx, double cy, double cz, double a, double b, double c,
                  double cos, double sin, double phase, double phase2, double round, double tx, double tz) {
            this.kind = kind;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.a = a;
            this.b = b;
            this.c = c;
            this.cos = cos;
            this.sin = sin;
            this.phase = phase;
            this.phase2 = phase2;
            this.round = round;
            this.tx = tx;
            this.tz = tz;
        }
    }

    static final class Cut {
        final double cx, cy, cz;
        final double rx, ry, rz;
        final double cos, sin;
        final double phase, phase2;

        Cut(double cx, double cy, double cz, double rx, double ry, double rz, double cos, double sin,
            double phase, double phase2) {
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.cos = cos;
            this.sin = sin;
            this.phase = phase;
            this.phase2 = phase2;
        }
    }

    public static final class FormationSite {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final int type;
        public final double reach;
        public final int topEstimate;
        final Primitive[] prims;
        final Cut[] cuts;
        final double wxPhase;
        final double wzPhase;
        final double warpAmp;

        FormationSite(long cellX, long cellZ, double centerX, double centerZ, int type, double reach,
                      int topEstimate, Primitive[] prims, Cut[] cuts, double wxPhase, double wzPhase,
                      double warpAmp) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.type = type;
            this.reach = reach;
            this.topEstimate = topEstimate;
            this.prims = prims;
            this.cuts = cuts;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
            this.warpAmp = warpAmp;
        }
    }

    public FormationSite formationAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<FormationSite> cached = this.formationCache.get(key);
        if (cached == null) {
            if (this.formationCache.size() > FORMATION_CACHE_LIMIT) {
                this.formationCache.clear();
            }
            cached = Optional.ofNullable(this.computeFormation(cellX, cellZ));
            this.formationCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private int hiBlock(double topSurface) {
        return (int) Math.floor(topSurface - 0.5 + 1.0e-6);
    }

    private int loBlock(double bottomSurface) {
        return (int) Math.ceil(bottomSurface - 0.5 - 1.0e-6);
    }

    /** Builder collecting primitives/cutters for one formation and tracking its conservative footprint reach. */
    private final class FormBuilder {
        final double cx;
        final double cz;
        final double baseH;
        final int baseTop;
        final double scale;
        final Random rng;
        final List<Primitive> prims = new ArrayList<>();
        final List<Cut> cuts = new ArrayList<>();
        double reach = 0.0;
        int topEstimate;

        FormBuilder(double cx, double cz, double baseH, double scale, Random rng) {
            this.cx = cx;
            this.cz = cz;
            this.baseH = baseH;
            this.baseTop = (int) Math.floor(baseH);
            this.scale = scale;
            this.rng = rng;
            this.topEstimate = this.baseTop;
        }

        void touch(double x, double z, double radius) {
            double d = Math.hypot(x - this.cx, z - this.cz) + radius * 1.42 + 1.5;
            if (d > this.reach) {
                this.reach = d;
            }
        }

        double cyl(double x, double z, double rx, double rz, double angle, double topBlockY, double round) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            this.prims.add(new Primitive(PRIM_CYL, x, 0.0, z, rx, rz, topBlockY,
                Math.cos(angle), Math.sin(angle), phase, phase2, round, 0.0, 0.0));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(topBlockY + 1.0));
            return topBlockY;
        }

        void disc(double x, double z, double topBlockY, double rx, double rz, double thick, double angle,
                  double tiltX, double tiltZ) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            double cy = topBlockY + 0.5 - thick;
            this.prims.add(new Primitive(PRIM_DISC, x, cy, z, rx, rz, thick,
                Math.cos(angle), Math.sin(angle), phase, phase2, 0.0, tiltX, tiltZ));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(topBlockY + 1.0));
        }

        void blob(double x, double yBoundary, double z, double rx, double ry, double rz, double angle) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            this.prims.add(new Primitive(PRIM_BLOB, x, yBoundary, z, rx, ry, rz,
                Math.cos(angle), Math.sin(angle), phase, phase2, 0.0, 0.0, 0.0));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(yBoundary + ry + 1.0));
        }

        void cut(double x, double yBlockCenter, double z, double rx, double ry, double rz, double angle) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            this.cuts.add(new Cut(x, yBlockCenter + 0.5, z, rx, ry, rz,
                Math.cos(angle), Math.sin(angle), phase, phase2));
        }

        void arch(double x0, double z0, double rx0, double rz0, double ang0, double top0,
                  double x1, double z1, double rx1, double rz1, double ang1, double top1) {
            double dx = x1 - x0;
            double dz = z1 - z0;
            double len = Math.max(1.0, Math.hypot(dx, dz));
            double px = -dz / len;
            double pz = dx / len;
            double bow = (this.rng.nextDouble() * 2.0 - 1.0) * 3.0 * this.scale;
            double up = (2.2 + this.rng.nextDouble() * 4.2) * this.scale;
            double y0 = this.baseTop + (top0 - this.baseTop) * (0.50 + this.rng.nextDouble() * 0.22);
            double y1 = this.baseTop + (top1 - this.baseTop) * (0.50 + this.rng.nextDouble() * 0.22);
            int seg = clampInt((int) Math.round(len / 2.4), 7, 12);
            double tube = (1.65 + this.rng.nextDouble() * 1.15) * this.scale;
            for (int i = 0; i <= seg; i++) {
                double t = i / (double) seg;
                double x = x0 + dx * t + px * bow * 4.0 * t * (1.0 - t);
                double z = z0 + dz * t + pz * bow * 4.0 * t * (1.0 - t);
                double y = y0 + (y1 - y0) * t + up * 4.0 * t * (1.0 - t);
                double taper = 0.78 + 0.34 * Math.sin(Math.PI * t);
                double r = tube * taper;
                this.blob(x, y + 0.5, z, r * 1.06, r, r * 0.96, i * 0.73);
            }
        }

        void window(double x, double z, double rx, double rz, double angle, double topY, boolean through) {
            double h = Math.max(1.0, topY - this.baseTop);
            double yMid = this.baseTop + h * (0.56 + this.rng.nextDouble() * 0.18);
            double cutRx = Math.max(1.1, Math.min(rx * 0.56, 2.4 * this.scale));
            double cutRy = 2.0 + this.rng.nextDouble() * 2.0;
            double cs = Math.cos(angle);
            double sn = Math.sin(angle);
            if (through) {
                double cutRz = rz * 2.2 + 2.0;
                this.cut(x, yMid, z, cutRx, cutRy, cutRz, angle);
            } else {
                boolean alongX = this.rng.nextBoolean();
                double side = this.rng.nextBoolean() ? 1.0 : -1.0;
                double offX;
                double offZ;
                double sx;
                double sz;
                if (alongX) {
                    double off = side * rx * 0.72;
                    offX = cs * off;
                    offZ = sn * off;
                    sx = Math.max(1.1, rx * 0.60);
                    sz = Math.max(1.1, rx * 0.55);
                } else {
                    double off = side * rz * 0.72;
                    offX = -sn * off;
                    offZ = cs * off;
                    sx = Math.max(1.1, rz * 0.60);
                    sz = Math.max(1.1, rz * 0.55);
                }
                this.cut(x + offX, yMid, z + offZ, sx, cutRy, sz, angle);
            }
        }

        void cave(double x, double z, double rx, double rz, double topY, double minFrac, double maxFrac) {
            double h = Math.max(1.0, topY - this.baseTop);
            double yMid = this.baseTop + Math.max(1.5, h * (minFrac + this.rng.nextDouble() * (maxFrac - minFrac)));
            double dir = this.rng.nextDouble() * Math.PI * 2.0;
            double dist = (rx + rz) * 0.39;
            double cxCut = x + Math.cos(dir) * dist;
            double czCut = z + Math.sin(dir) * dist;
            double r = (1.55 + this.rng.nextDouble() * 1.25) * this.scale;
            double ry = 1.4 + this.rng.nextDouble() * 1.3;
            this.cut(cxCut, yMid, czCut, r * 1.15, ry, r, dir);
        }
    }

    private FormationSite computeFormation(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, FORMATION_SALT, cellX, cellZ), 0x2F6E2B1L, 0L, 0L));
        if (rng.nextDouble() > FORMATION_CHANCE) {
            return null;
        }
        double cx = cellX * FORMATION_CELL + FORMATION_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 34.0;
        double cz = cellZ * FORMATION_CELL + FORMATION_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 34.0;
        if (this.borderGrid > 0 && !this.centerInPlainsBiome(cx, cz)) {
            return null;
        }
        double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
        double rugged = this.ruggedness(cx, cz);
        double scale = (0.84 + rng.nextDouble() * 0.34) * (0.86 + 0.32 * rugged);
        int type = rng.nextInt(4);
        FormBuilder fb = new FormBuilder(cx, cz, baseH, scale, rng);
        switch (type) {
            case 0 -> buildPillarCluster(fb, rng);
            case 1 -> buildMesaTables(fb, rng);
            case 2 -> buildArchCluster(fb, rng);
            default -> buildTotemFin(fb, rng);
        }
        double warpAmp = 1.4 + 0.9 * rugged;
        double reach = fb.reach + warpAmp * 1.5 + 2.0;
        if (this.borderGrid > 0) {
            if (!this.centerInPlainsBiome(cx, cz)) {
                return null;
            }
            // Expand by one chunk margin: any chunk intersecting the feature footprint must not be claimed by a
            // higher-priority route (otherwise that chunk would route elsewhere and slice the feature).
            double routeReach = reach + 18.0;
            int x0 = (int) Math.floor(cx - routeReach);
            int z0 = (int) Math.floor(cz - routeReach);
            int x1 = (int) Math.ceil(cx + routeReach);
            int z1 = (int) Math.ceil(cz + routeReach);
            if (this.overlapsHigherPriorityRoute(x0, z0, x1, z1)) {
                return null;
            }
        }
        if (this.overlapsPond(cx, cz, reach, 0.92) || this.overlapsSpring(cx, cz, reach)) {
            return null;
        }
        return new FormationSite(cellX, cellZ, cx, cz, type, reach, fb.topEstimate,
            fb.prims.toArray(new Primitive[0]), fb.cuts.toArray(new Cut[0]),
            rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0, warpAmp);
    }

    /** True when a feature centre lies in the Plains biome (low-frequency or full jagged climate contour). */
    private boolean centerInPlainsBiome(double cx, double cz) {
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.plainsIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return false;
        }
        return BiomeBorderField.lowBiomeIndexAt(cx, cz, this.borderGrid, count) == idx
            || BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count) == idx;
    }

    private boolean overlapsHigherPriorityRoute(int minX, int minZ, int maxX, int maxZ) {
        if (VolcanoField.combinedSiteCoreIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (TundraField.combinedRidgeBlocks(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (LayeredPlateauField.combinedFootprintOverlaps(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        return VolcanoField.combinedRidgeCoreIntersects(this.seed, minX, minZ, maxX, maxZ);
    }

    private void buildPillarCluster(FormBuilder fb, Random rng) {
        int n = 2 + rng.nextInt(4);
        double[] px = new double[n];
        double[] pz = new double[n];
        double[] prx = new double[n];
        double[] prz = new double[n];
        double[] pang = new double[n];
        double[] ptop = new double[n];
        double spread = (4.5 + rng.nextDouble() * 6.5) * fb.scale;
        for (int i = 0; i < n; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? rng.nextDouble() * 2.2 * fb.scale
                : spread * (0.45 + 0.55 * rng.nextDouble());
            px[i] = fb.cx + Math.cos(ang) * dist;
            pz[i] = fb.cz + Math.sin(ang) * dist;
            double rb = (1.75 + rng.nextDouble() * 2.55) * fb.scale;
            double ra = rb * (0.72 + rng.nextDouble() * 0.62);
            if (ra > 5.8) {
                ra = 5.8;
            }
            if (rng.nextDouble() < 0.18) {
                ra *= 1.22;
                rb *= 1.18;
            }
            prx[i] = ra;
            prz[i] = rb;
            pang[i] = rng.nextDouble() * Math.PI;
            double h = (i == 0 ? 12.0 + rng.nextDouble() * 11.0 : 7.0 + rng.nextDouble() * 13.0) * fb.scale;
            ptop[i] = fb.baseTop + Math.floor(h);
        }
        if (rng.nextDouble() < 0.72) {
            int plinths = 1 + (rng.nextBoolean() ? 1 : 0);
            for (int j = 0; j < plinths; j++) {
                double ox = (rng.nextDouble() * 2.0 - 1.0) * 4.2 * fb.scale;
                double oz = (rng.nextDouble() * 2.0 - 1.0) * 4.2 * fb.scale;
                double orx = (5.4 + rng.nextDouble() * 4.4) * fb.scale;
                double orz = orx * (0.64 + rng.nextDouble() * 0.40);
                fb.blob(fb.cx + ox, fb.baseH + 1.5 + rng.nextDouble() * 1.2, fb.cz + oz,
                    orx, 2.1 + rng.nextDouble() * 1.8, orz, rng.nextDouble() * Math.PI);
            }
        }
        for (int i = 0; i < n; i++) {
            fb.blob(px[i], fb.baseH + 1.4 + rng.nextDouble() * 1.0, pz[i],
                prx[i] * 1.20, 1.8 + rng.nextDouble() * 1.2, prz[i] * 1.20, rng.nextDouble() * Math.PI);
            fb.cyl(px[i], pz[i], prx[i], prz[i], pang[i], ptop[i], 1.1 + rng.nextDouble() * 1.8);
        }
        int tables = 1 + rng.nextInt(2);
        for (int k = 0; k < tables; k++) {
            int i = rng.nextInt(n);
            double topBlock = ptop[i] - (k == 0 ? rng.nextDouble() * 1.5 : rng.nextDouble() * 4.0);
            double drx = Math.min(10.5 * fb.scale, prx[i] * (1.35 + rng.nextDouble() * 1.10));
            double drz = Math.min(8.5 * fb.scale, prz[i] * (1.35 + rng.nextDouble() * 1.00));
            fb.disc(px[i], pz[i], topBlock, drx, drz, (1.15 + rng.nextDouble() * 1.0) * fb.scale,
                pang[i] + (rng.nextDouble() - 0.5) * 0.7,
                (rng.nextDouble() * 2.0 - 1.0) * 0.032, (rng.nextDouble() * 2.0 - 1.0) * 0.032);
        }
        if (n >= 2 && rng.nextDouble() < 0.62) {
            int ib = n >= 3 && rng.nextBoolean() ? 2 : 1;
            fb.arch(px[0], pz[0], prx[0], prz[0], pang[0], ptop[0],
                px[ib], pz[ib], prx[ib], prz[ib], pang[ib], ptop[ib]);
        }
        int tallest = 0;
        for (int i = 1; i < n; i++) {
            if (ptop[i] > ptop[tallest]) {
                tallest = i;
            }
        }
        if (ptop[tallest] - fb.baseTop >= 12.0 && rng.nextDouble() < 0.68) {
            fb.window(px[tallest], pz[tallest], prx[tallest], prz[tallest], pang[tallest], ptop[tallest],
                rng.nextDouble() < 0.58);
        }
        int caves = 1 + rng.nextInt(2);
        for (int c = 0; c < caves; c++) {
            int i = rng.nextInt(n);
            fb.cave(px[i], pz[i], prx[i], prz[i], ptop[i], 0.06, 0.38);
        }
    }

    private void buildMesaTables(FormBuilder fb, Random rng) {
        int tables = 1 + rng.nextInt(3);
        for (int i = 0; i < tables; i++) {
            double offAng = rng.nextDouble() * Math.PI * 2.0;
            double offDist = i == 0 ? rng.nextDouble() * 2.5 * fb.scale
                : (11.0 + rng.nextDouble() * 8.0) * fb.scale;
            double tx = fb.cx + Math.cos(offAng) * offDist;
            double tz = fb.cz + Math.sin(offAng) * offDist;
            double trunkRx = (2.25 + rng.nextDouble() * 1.95) * fb.scale;
            double trunkRz = trunkRx * (0.78 + rng.nextDouble() * 0.36);
            double trunkAng = rng.nextDouble() * Math.PI;
            int tableTop = fb.baseTop + (int) Math.floor((8.5 + rng.nextDouble() * 11.5) * fb.scale);
            if (rng.nextDouble() < 0.70) {
                double brx = trunkRx * (1.55 + rng.nextDouble() * 0.35);
                fb.blob(tx + (rng.nextDouble() - 0.5) * 1.6, fb.baseH + 1.5 + rng.nextDouble() * 1.2,
                    tz + (rng.nextDouble() - 0.5) * 1.6, brx, 2.2 + rng.nextDouble() * 1.6,
                    brx * (0.68 + rng.nextDouble() * 0.32), rng.nextDouble() * Math.PI);
            }
            fb.cyl(tx, tz, trunkRx, trunkRz, trunkAng, tableTop - 1, 1.1 + rng.nextDouble() * 1.5);
            double capRx = Math.min(11.0 * fb.scale, trunkRx * (1.75 + rng.nextDouble() * 1.35));
            double capRz = Math.min(9.0 * fb.scale, trunkRz * (1.65 + rng.nextDouble() * 1.25));
            double capThick = (1.25 + rng.nextDouble() * 1.15) * fb.scale;
            fb.disc(tx, tz, tableTop, capRx, capRz, capThick,
                trunkAng + (rng.nextDouble() * 2.0 - 1.0) * 0.75,
                (rng.nextDouble() * 2.0 - 1.0) * 0.040, (rng.nextDouble() * 2.0 - 1.0) * 0.040);
            if (rng.nextDouble() < 0.58) {
                int secondTop = tableTop - (3 + rng.nextInt(4));
                if (secondTop > fb.baseTop + 4) {
                    fb.disc(tx, tz, secondTop, capRx * (0.68 + rng.nextDouble() * 0.24),
                        capRz * (0.68 + rng.nextDouble() * 0.24), capThick * (0.72 + rng.nextDouble() * 0.2),
                        trunkAng + (rng.nextDouble() * 2.0 - 1.0) * 0.9,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.036, (rng.nextDouble() * 2.0 - 1.0) * 0.036);
                }
            }
            if (rng.nextDouble() < 0.45) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double dist = capRx * (0.72 + rng.nextDouble() * 0.42);
                double sx = tx + Math.cos(ang) * dist;
                double sz = tz + Math.sin(ang) * dist;
                double sr = (1.1 + rng.nextDouble() * 1.15) * fb.scale;
                double sh = (tableTop - fb.baseTop) * (0.42 + rng.nextDouble() * 0.30);
                fb.cyl(sx, sz, sr, sr * (0.80 + rng.nextDouble() * 0.38), rng.nextDouble() * Math.PI,
                    fb.baseTop + sh, 0.9 + rng.nextDouble() * 1.2);
            }
            if (rng.nextDouble() < 0.78) {
                fb.cave(tx, tz, trunkRx, trunkRz, tableTop - 1, 0.12, 0.48);
            }
        }
    }

    private void buildArchCluster(FormBuilder fb, Random rng) {
        double dirAng = rng.nextDouble() * Math.PI * 2.0;
        double dx = Math.cos(dirAng);
        double dz = Math.sin(dirAng);
        double spacing = (10.0 + rng.nextDouble() * 10.0) * fb.scale;
        double x0 = fb.cx - dx * spacing * 0.5;
        double z0 = fb.cz - dz * spacing * 0.5;
        double x1 = fb.cx + dx * spacing * 0.5;
        double z1 = fb.cz + dz * spacing * 0.5;
        double r0 = (2.2 + rng.nextDouble() * 2.3) * fb.scale;
        double r1 = (2.2 + rng.nextDouble() * 2.3) * fb.scale;
        double rz0 = r0 * (0.72 + rng.nextDouble() * 0.42);
        double rz1 = r1 * (0.72 + rng.nextDouble() * 0.42);
        double a0 = rng.nextDouble() * Math.PI;
        double a1 = rng.nextDouble() * Math.PI;
        double t0 = fb.baseTop + (11.0 + rng.nextDouble() * 12.0) * fb.scale;
        double t1 = fb.baseTop + (9.0 + rng.nextDouble() * 13.0) * fb.scale;
        if (rng.nextDouble() < 0.75) {
            fb.blob(fb.cx, fb.baseH + 1.5 + rng.nextDouble() * 1.2, fb.cz,
                spacing * (0.38 + rng.nextDouble() * 0.22), 2.4 + rng.nextDouble() * 1.8,
                spacing * (0.22 + rng.nextDouble() * 0.20), rng.nextDouble() * Math.PI);
        }
        fb.cyl(x0, z0, r0, rz0, a0, t0, 1.0 + rng.nextDouble() * 1.6);
        fb.cyl(x1, z1, r1, rz1, a1, t1, 1.0 + rng.nextDouble() * 1.6);
        fb.arch(x0, z0, r0, rz0, a0, t0, x1, z1, r1, rz1, a1, t1);
        if (rng.nextDouble() < 0.55) {
            double capTop = Math.max(t0, t1) + rng.nextDouble() * 3.0;
            boolean left = rng.nextBoolean();
            double cx0 = left ? x0 : x1;
            double cz0 = left ? z0 : z1;
            double cr = (left ? r0 : r1) * (1.5 + rng.nextDouble() * 0.9);
            fb.disc(cx0, cz0, capTop, cr, cr * (0.72 + rng.nextDouble() * 0.34),
                (1.1 + rng.nextDouble() * 0.9) * fb.scale, rng.nextDouble() * Math.PI,
                (rng.nextDouble() * 2.0 - 1.0) * 0.035, (rng.nextDouble() * 2.0 - 1.0) * 0.035);
        }
        if (rng.nextDouble() < 0.55) {
            fb.window(t0 >= t1 ? x0 : x1, t0 >= t1 ? z0 : z1, t0 >= t1 ? r0 : r1, t0 >= t1 ? rz0 : rz1,
                t0 >= t1 ? a0 : a1, Math.max(t0, t1), rng.nextDouble() < 0.55);
        }
        fb.cave(x0, z0, r0, rz0, t0, 0.08, 0.42);
        if (rng.nextDouble() < 0.65) {
            fb.cave(x1, z1, r1, rz1, t1, 0.08, 0.42);
        }
        if (rng.nextDouble() < 0.45) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = spacing * (0.36 + rng.nextDouble() * 0.16);
            double sx = fb.cx + Math.cos(ang + 1.7) * dist;
            double sz = fb.cz + Math.sin(ang + 1.7) * dist;
            double sr = (1.2 + rng.nextDouble() * 1.1) * fb.scale;
            double sh = (8.0 + rng.nextDouble() * 9.0) * fb.scale;
            fb.cyl(sx, sz, sr, sr * (0.76 + rng.nextDouble() * 0.38), rng.nextDouble() * Math.PI,
                fb.baseTop + sh, 0.9 + rng.nextDouble() * 1.2);
        }
    }

    private void buildTotemFin(FormBuilder fb, Random rng) {
        double rx = (3.0 + rng.nextDouble() * 2.0) * fb.scale;
        double rz = (1.5 + rng.nextDouble() * 1.0) * fb.scale;
        double angle = rng.nextDouble() * Math.PI;
        double top = fb.baseTop + (14.0 + rng.nextDouble() * 14.0) * fb.scale;
        if (rng.nextDouble() < 0.75) {
            fb.blob(fb.cx + (rng.nextDouble() - 0.5) * 2.0, fb.baseH + 1.5 + rng.nextDouble() * 1.2,
                fb.cz + (rng.nextDouble() - 0.5) * 2.0, rx * (1.35 + rng.nextDouble() * 0.35),
                2.2 + rng.nextDouble() * 1.6, rz * (1.55 + rng.nextDouble() * 0.4), angle);
        }
        fb.cyl(fb.cx, fb.cz, rx, rz, angle, top, 1.0 + rng.nextDouble() * 1.6);
        if (rng.nextDouble() < 0.58) {
            double sx = fb.cx + (rng.nextDouble() * 2.0 - 1.0) * (rx + 1.8) * 0.62;
            double sz = fb.cz + (rng.nextDouble() * 2.0 - 1.0) * (rx + 1.8) * 0.62;
            double sr = rx * (0.55 + rng.nextDouble() * 0.25);
            fb.cyl(sx, sz, sr, sr * (0.62 + rng.nextDouble() * 0.35), rng.nextDouble() * Math.PI,
                fb.baseTop + (top - fb.baseTop) * (0.42 + rng.nextDouble() * 0.34),
                0.9 + rng.nextDouble() * 1.4);
        }
        fb.window(fb.cx, fb.cz, rx, rz, angle, top, true);
        if (rng.nextDouble() < 0.40) {
            double h = top - fb.baseTop;
            double y2 = fb.baseTop + h * (0.32 + rng.nextDouble() * 0.14);
            fb.cut(fb.cx + (rng.nextDouble() * 2.0 - 1.0) * rx * 0.16, y2, fb.cz, rx * 0.42,
                1.7 + rng.nextDouble() * 1.2, rz * 2.2 + 1.5, angle);
        }
        fb.cave(fb.cx, fb.cz, rx, rz, top, 0.06, 0.24);
        if (rng.nextDouble() < 0.42) {
            fb.disc(fb.cx, fb.cz, top - 1.0, rx * (1.35 + rng.nextDouble() * 0.45),
                rz * (1.65 + rng.nextDouble() * 0.60), (1.05 + rng.nextDouble() * 0.8) * fb.scale,
                angle + (rng.nextDouble() - 0.5) * 0.6,
                (rng.nextDouble() * 2.0 - 1.0) * 0.035, (rng.nextDouble() * 2.0 - 1.0) * 0.035);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Per-column rock interval evaluation (smooth-union of primitives, noise deformation, cuts)
    // ---------------------------------------------------------------------------------------------

    private void appendFormationSpans(FormationSite site, int x, int z, int groundTop, List<int[]> out) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double wx = px + site.warpAmp * this.noise.noise2(px * 0.042 + site.wxPhase, pz * 0.042 + site.wzPhase)
            + 0.35 * site.warpAmp * this.noise.noise2(px * 0.13 - site.wzPhase, pz * 0.13 + site.wxPhase);
        double wz = pz + site.warpAmp * this.noise.noise2(px * 0.042 - site.wzPhase + 17.0,
            pz * 0.042 + site.wxPhase - 9.0)
            + 0.35 * site.warpAmp * this.noise.noise2(px * 0.13 + site.wxPhase, pz * 0.13 - site.wzPhase);
        int[] intervals = new int[Math.max(8, site.prims.length * 2)];
        int count = 0;
        int minSolid = groundTop + 1;
        for (Primitive p : site.prims) {
            double dx = wx - p.cx;
            double dz = wz - p.cz;
            double u = dx * p.cos + dz * p.sin;
            double v = -dx * p.sin + dz * p.cos;
            int lo;
            int hi;
            if (p.kind == PRIM_CYL) {
                double q = Math.sqrt((u / p.a) * (u / p.a) + (v / p.b) * (v / p.b));
                if (q > 1.45) {
                    continue;
                }
                double theta = Math.atan2(v / p.b, u / p.a);
                double lobe = 1.0 + 0.13 * Math.sin(3.0 * theta + p.phase)
                    + 0.075 * Math.sin(5.0 * theta + p.phase2)
                    + 0.075 * this.noise.noise2(wx * 0.10 + p.phase2, wz * 0.10 - p.phase);
                double qq = q / clamp(lobe, 0.62, 1.35);
                if (qq >= 1.0) {
                    continue;
                }
                double topN = 1.0 * this.noise.noise2(wx * 0.13 + p.phase2, wz * 0.13 + p.phase)
                    + 0.45 * this.noise.noise2(wx * 0.29 - p.phase, wz * 0.29 + p.phase2);
                double drop = p.round * qq * qq * qq;
                hi = (int) Math.floor(p.c + 0.5 + topN - drop);
                lo = minSolid;
                if (hi < lo) {
                    continue;
                }
            } else if (p.kind == PRIM_DISC) {
                double q = Math.sqrt((u / p.a) * (u / p.a) + (v / p.b) * (v / p.b));
                if (q > 1.38) {
                    continue;
                }
                double theta = Math.atan2(v / p.b, u / p.a);
                double lobe = 1.0 + 0.095 * Math.sin(3.0 * theta + p.phase)
                    + 0.055 * Math.sin(5.0 * theta + p.phase2)
                    + 0.070 * this.noise.noise2(wx * 0.11 + p.phase2, wz * 0.11 - p.phase);
                double qq = q / clamp(lobe, 0.66, 1.32);
                if (qq >= 1.0) {
                    continue;
                }
                double profile = Math.sqrt(Math.max(0.0, 1.0 - qq * qq * qq * qq));
                double half = p.c * profile * (1.0 + 0.20 * this.noise.noise2(
                    wx * 0.16 + p.phase, wz * 0.16 + p.phase2));
                if (half < 0.15) {
                    continue;
                }
                double cy = p.cy + dx * p.tx + dz * p.tz;
                double nTop = 0.42 * this.noise.noise2(wx * 0.15 + p.phase2, wz * 0.15 - p.phase);
                double nBot = 0.28 * this.noise.noise2(wx * 0.18 - p.phase, wz * 0.18 + p.phase2);
                lo = this.loBlock(cy - half + nBot);
                hi = this.hiBlock(cy + half + nTop);
                if (lo < minSolid) {
                    lo = minSolid;
                }
                if (hi < lo) {
                    continue;
                }
            } else {
                double q = Math.sqrt((u / p.a) * (u / p.a) + (v / p.b) * (v / p.b));
                if (q > 1.42) {
                    continue;
                }
                double theta = Math.atan2(v / p.b, u / p.a);
                double lobe = 1.0 + 0.09 * Math.sin(3.0 * theta + p.phase)
                    + 0.055 * Math.sin(5.0 * theta + p.phase2)
                    + 0.075 * this.noise.noise2(wx * 0.12 + p.phase2, wz * 0.12 - p.phase);
                double qq = q / clamp(lobe, 0.66, 1.34);
                if (qq >= 1.0) {
                    continue;
                }
                double half = p.c * Math.sqrt(Math.max(0.0, 1.0 - qq * qq))
                    * (1.0 + 0.14 * this.noise.noise2(wx * 0.15 + p.phase2, wz * 0.15 + p.phase));
                double cy = p.cy + 0.35 * this.noise.noise2(wx * 0.12 + p.phase, wz * 0.12 + p.phase2);
                lo = this.loBlock(cy - half);
                hi = this.hiBlock(cy + half);
                if (lo < minSolid) {
                    lo = minSolid;
                }
                if (hi < lo) {
                    continue;
                }
            }
            if (count + 2 > intervals.length) {
                int[] grown = new int[intervals.length * 2];
                System.arraycopy(intervals, 0, grown, 0, count);
                intervals = grown;
            }
            intervals[count++] = lo;
            intervals[count++] = hi;
        }
        if (count == 0) {
            return;
        }
        // sort intervals by lower bound
        int n = count / 2;
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        // insertion sort by lo (small n)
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
        int curLo = intervals[order[0] * 2];
        int curHi = intervals[order[0] * 2 + 1];
        for (int i = 1; i < n; i++) {
            int lo = intervals[order[i] * 2];
            int hi = intervals[order[i] * 2 + 1];
            if (lo <= curHi + 2) { // smooth-union tolerance: bridges 1-block gaps between primitives
                if (hi > curHi) {
                    curHi = hi;
                }
            } else {
                merged.add(new int[]{curLo, curHi});
                curLo = lo;
                curHi = hi;
            }
        }
        merged.add(new int[]{curLo, curHi});
        // subtract oval windows / shallow cave pockets
        for (Cut c : site.cuts) {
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
                + 0.07 * this.noise.noise2(wx * 0.12 + c.phase2, wz * 0.12 - c.phase);
            double qq = q / clamp(lobe, 0.66, 1.34);
            if (qq >= 1.0) {
                continue;
            }
            double half = c.ry * Math.sqrt(Math.max(0.0, 1.0 - qq * qq))
                * (1.0 + 0.12 * this.noise.noise2(wx * 0.16 + c.phase, wz * 0.16 + c.phase2));
            int clo = this.loBlock(c.cy - half);
            int chi = this.hiBlock(c.cy + half);
            if (chi < clo) {
                continue;
            }
            List<int[]> next = new ArrayList<>(merged.size() + 1);
            for (int[] span : merged) {
                int lo = span[0];
                int hi = span[1];
                if (chi < lo || clo > hi) {
                    next.add(span);
                } else if (clo <= lo && chi >= hi) {
                    // fully removed
                } else if (clo > lo && chi < hi) {
                    next.add(new int[]{lo, clo - 1});
                    next.add(new int[]{chi + 1, hi});
                } else if (clo <= lo) {
                    next.add(new int[]{chi + 1, hi});
                } else {
                    next.add(new int[]{lo, clo - 1});
                }
            }
            merged = next;
            if (merged.isEmpty()) {
                return;
            }
        }
        for (int[] span : merged) {
            if (span[1] >= minSolid && span[0] <= span[1]) {
                out.add(span);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(
        int groundTop,
        int topSolid,
        int waterLevel,
        double pondS,
        int[] rockLow,
        int[] rockHigh
    ) {
        public boolean hasRock() {
            return this.rockLow.length > 0;
        }

        public boolean inRock(int y) {
            for (int i = 0; i < this.rockLow.length; i++) {
                if (y >= this.rockLow[i] && y <= this.rockHigh[i]) {
                    return true;
                }
            }
            return false;
        }
    }

    private record SpringEval(int groundTop, int waterLevel, double pondS, int[] rockLow, int[] rockHigh) {
    }

    private SpringEval evalSpring(SpringSite sp, int x, int z, double px, double pz, double baseH) {
        double dx = px - sp.centerX;
        double dz = pz - sp.centerZ;
        double poolS = sp.pool.shape(this.noise, px, pz);
        double ms = sp.moundShape(this.noise, px, pz);
        double along = dx * sp.fx + dz * sp.fz;
        double perpBase = Math.abs(-dx * sp.fz + dz * sp.fx);
        double perpLimit = 1.05 + 0.22 * this.noise.noise2(px * 0.17 + sp.phase1, pz * 0.17 - sp.phase2);
        boolean groove = along >= 0.0 && perpBase <= perpLimit;
        double dropStart = sp.moundR * 0.90;
        double dropEnd = sp.moundR * 1.20 + 0.9;
        boolean topChannel = groove && along <= dropStart;
        boolean dropSlot = groove && along > dropStart && along <= dropEnd;
        boolean rib = perpBase > perpLimit && perpBase <= 2.5
            && along >= sp.moundR * 0.55 && along <= dropEnd;
        boolean basin = Math.sqrt(dx * dx + dz * dz)
            < sp.basinR * (1.0 + 0.09 * this.noise.noise2(px * 0.13 + sp.phase1, pz * 0.13 + sp.phase2));
        boolean inPoolFoot = poolS < 1.22;
        if (!inPoolFoot && !basin && !topChannel && !dropSlot && !rib && ms >= 1.0) {
            return null;
        }
        int groundTop = (int) Math.floor(baseH);
        int waterLevel = Integer.MIN_VALUE;
        double pondS = -1.0;
        if (inPoolFoot) {
            pondS = poolS;
            if (poolS < 1.0) {
                int maxDepth = clampInt(2 + (int) Math.floor(sp.pool.radius / 4.5), 2, 4);
                int depth = 1 + (int) Math.floor((1.0 - poolS) * maxDepth);
                depth = Math.min(depth, maxDepth);
                groundTop = sp.poolWaterY - depth;
                waterLevel = sp.poolWaterY;
            } else {
                double t = smoothstep(1.0, 1.22, poolS);
                double shore = sp.poolWaterY + (baseH - sp.poolWaterY) * t;
                if (shore < sp.poolWaterY) {
                    shore = sp.poolWaterY;
                }
                groundTop = (int) Math.floor(shore);
            }
        }
        int[] lows;
        int[] highs;
        if (basin) {
            int floorTop = sp.topY - 2;
            if (floorTop >= groundTop + 2) {
                lows = new int[]{groundTop + 1};
                highs = new int[]{floorTop};
            } else {
                lows = new int[0];
                highs = new int[0];
            }
            waterLevel = Math.max(waterLevel, sp.topY);
        } else if (dropSlot) {
            lows = new int[0];
            highs = new int[0];
            waterLevel = sp.topY;
        } else if (topChannel) {
            if (sp.topY - 1 > groundTop) {
                lows = new int[]{groundTop + 1};
                highs = new int[]{sp.topY - 1};
            } else {
                lows = new int[0];
                highs = new int[0];
            }
            waterLevel = Math.max(waterLevel, sp.topY);
        } else if (rib) {
            int rimTop = sp.topY + (int) Math.floor(0.9 * (0.5 + 0.5 * this.noise.noise2(
                x * 0.15 + sp.phase1, z * 0.15 + sp.phase2)));
            lows = new int[]{groundTop + 1};
            highs = new int[]{rimTop};
        } else if (ms < 1.0) {
            double edge = smoothstep(0.70, 1.0, ms);
            double n = this.noise.noise2(x * 0.14 + sp.phase1, z * 0.14 - sp.phase2)
                + 0.4 * this.noise.noise2(x * 0.31 + sp.phase2, z * 0.31 + sp.phase1);
            int top = (int) Math.floor(sp.topY + 0.5 + 0.45 * n - 6.0 * edge);
            if (ms < 0.72) {
                top = Math.max(top, sp.topY); // inner rim plateau must hold the top basin water (contained at topY)
            }
            if (top > groundTop) {
                lows = new int[]{groundTop + 1};
                highs = new int[]{top};
            } else {
                lows = new int[0];
                highs = new int[0];
            }
        } else {
            // Outside the mound foot but inside the plunge-pool footprint: plain pool/shore terrain, no rock.
            lows = new int[0];
            highs = new int[0];
        }
        return new SpringEval(groundTop, waterLevel, pondS, lows, highs);
    }

    public ColumnPlan planColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double base = this.baseHeight(x, z);
        int groundTop = (int) Math.floor(base);
        int waterLevel = Integer.MIN_VALUE;
        double pondS = -1.0;

        int cellX = Math.floorDiv(x, SPRING_CELL);
        int cellZ = Math.floorDiv(z, SPRING_CELL);
        for (int sx = cellX - 1; sx <= cellX + 1; sx++) {
            for (int sz = cellZ - 1; sz <= cellZ + 1; sz++) {
                SpringSite sp = this.springAt(sx, sz);
                if (sp == null) {
                    continue;
                }
                double dx = px - sp.centerX;
                double dz = pz - sp.centerZ;
                if (dx * dx + dz * dz > (sp.reach + 2.0) * (sp.reach + 2.0)) {
                    continue;
                }
                SpringEval ev = this.evalSpring(sp, x, z, px, pz, base);
                if (ev != null) {
                    int top = Math.max(ev.groundTop, ev.waterLevel == Integer.MIN_VALUE ? ev.groundTop : ev.waterLevel);
                    for (int i = 0; i < ev.rockHigh.length; i++) {
                        if (ev.rockHigh[i] > top) {
                            top = ev.rockHigh[i];
                        }
                    }
                    return new ColumnPlan(ev.groundTop, top, ev.waterLevel, ev.pondS, ev.rockLow, ev.rockHigh);
                }
            }
        }

        int pondCellX = Math.floorDiv(x, POND_CELL);
        int pondCellZ = Math.floorDiv(z, POND_CELL);
        Pond activePond = null;
        double bestPondS = 1.22;
        for (int cx = pondCellX - 1; cx <= pondCellX + 1; cx++) {
            for (int cz = pondCellZ - 1; cz <= pondCellZ + 1; cz++) {
                Pond pond = this.pondAt(cx, cz);
                if (pond == null) {
                    continue;
                }
                double s = pond.shape(px, pz, this.noise);
                if (s < bestPondS) {
                    bestPondS = s;
                    activePond = pond;
                }
            }
        }
        if (activePond != null) {
            pondS = bestPondS;
            if (pondS < 1.0) {
                int depth = 1 + (int) Math.floor((1.0 - pondS) * activePond.maxDepth);
                depth = Math.min(depth, activePond.maxDepth);
                groundTop = activePond.waterY - depth;
                waterLevel = activePond.waterY;
            } else {
                double t = smoothstep(1.0, 1.22, pondS);
                double shore = activePond.waterY + (base - activePond.waterY) * t;
                if (shore < activePond.waterY) {
                    shore = activePond.waterY;
                }
                groundTop = (int) Math.floor(shore);
            }
        }

        List<int[]> rockSpans = null;
        int formCellX = Math.floorDiv(x, FORMATION_CELL);
        int formCellZ = Math.floorDiv(z, FORMATION_CELL);
        for (int cx = formCellX - 1; cx <= formCellX + 1; cx++) {
            for (int cz = formCellZ - 1; cz <= formCellZ + 1; cz++) {
                FormationSite site = this.formationAt(cx, cz);
                if (site == null) {
                    continue;
                }
                double dx = px - site.centerX;
                double dz = pz - site.centerZ;
                if (dx * dx + dz * dz > (site.reach + 2.0) * (site.reach + 2.0)) {
                    continue;
                }
                if (rockSpans == null) {
                    rockSpans = new ArrayList<>();
                }
                this.appendFormationSpans(site, x, z, groundTop, rockSpans);
            }
        }

        int[] lows;
        int[] highs;
        if (rockSpans == null || rockSpans.isEmpty()) {
            lows = new int[0];
            highs = new int[0];
        } else {
            rockSpans.sort(Comparator.comparingInt(a -> a[0]));
            List<int[]> merged = new ArrayList<>();
            for (int[] span : rockSpans) {
                if (merged.isEmpty() || span[0] > merged.get(merged.size() - 1)[1] + 1) {
                    merged.add(new int[]{span[0], span[1]});
                } else {
                    int[] last = merged.get(merged.size() - 1);
                    if (span[1] > last[1]) {
                        last[1] = span[1];
                    }
                }
            }
            final int clipGroundTop = groundTop;
            merged.removeIf(span -> span[1] <= clipGroundTop || span[0] > span[1]);
            if (merged.size() > 8) {
                merged = new ArrayList<>(merged.subList(0, 8));
            }
            lows = new int[merged.size()];
            highs = new int[merged.size()];
            for (int i = 0; i < merged.size(); i++) {
                lows[i] = Math.max(merged.get(i)[0], groundTop + 1);
                highs[i] = merged.get(i)[1];
            }
        }
        int topSolid = groundTop;
        if (waterLevel != Integer.MIN_VALUE && waterLevel > topSolid) {
            topSolid = waterLevel;
        }
        for (int i = 0; i < highs.length; i++) {
            if (highs[i] > topSolid) {
                topSolid = highs[i];
            }
        }
        return new ColumnPlan(groundTop, topSolid, waterLevel, pondS, lows, highs);
    }

    /** Cheap conservative footprint test used to keep shared rivers from carving plains formations/ponds/springs. */
    public boolean protectedColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        int pondCellX = Math.floorDiv(x, POND_CELL);
        int pondCellZ = Math.floorDiv(z, POND_CELL);
        for (int cx = pondCellX - 1; cx <= pondCellX + 1; cx++) {
            for (int cz = pondCellZ - 1; cz <= pondCellZ + 1; cz++) {
                Pond pond = this.pondAt(cx, cz);
                if (pond != null) {
                    double dx = px - pond.centerX;
                    double dz = pz - pond.centerZ;
                    double r = pond.shape.reach + 1.0;
                    if (dx * dx + dz * dz <= r * r) {
                        return true;
                    }
                }
            }
        }
        int springCellX = Math.floorDiv(x, SPRING_CELL);
        int springCellZ = Math.floorDiv(z, SPRING_CELL);
        for (int sx = springCellX - 1; sx <= springCellX + 1; sx++) {
            for (int sz = springCellZ - 1; sz <= springCellZ + 1; sz++) {
                SpringSite spring = this.springAt(sx, sz);
                if (spring != null) {
                    double dx = px - spring.centerX;
                    double dz = pz - spring.centerZ;
                    double r = spring.reach + 1.0;
                    if (dx * dx + dz * dz <= r * r) {
                        return true;
                    }
                }
            }
        }
        int formCellX = Math.floorDiv(x, FORMATION_CELL);
        int formCellZ = Math.floorDiv(z, FORMATION_CELL);
        for (int fx = formCellX - 1; fx <= formCellX + 1; fx++) {
            for (int fz = formCellZ - 1; fz <= formCellZ + 1; fz++) {
                FormationSite site = this.formationAt(fx, fz);
                if (site != null) {
                    double dx = px - site.centerX;
                    double dz = pz - site.centerZ;
                    double r = site.reach + 1.0;
                    if (dx * dx + dz * dz <= r * r) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Column materials
    // ---------------------------------------------------------------------------------------------

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || roll(this.seed ^ 0x91B0A7L, x, y, z) < 0.55 ? BEDROCK : STONE;
        }
        for (int i = 0; i < plan.rockLow.length; i++) {
            if (y >= plan.rockLow[i] && y <= plan.rockHigh[i]) {
                return this.rockMaterial(plan, x, y, z, plan.rockLow[i], plan.rockHigh[i]);
            }
        }
        if (y <= plan.groundTop) {
            return this.groundMaterial(plan, x, y, z);
        }
        if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
            return WATER;
        }
        return AIR;
    }

    private int rockMaterial(ColumnPlan plan, int x, int y, int z, int spanLo, int spanHi) {
        if (y == spanHi) {
            if (plan.waterLevel != Integer.MIN_VALUE && y < plan.waterLevel) {
                double n = this.noise.noise2(x * 0.12 + 4.1, z * 0.12 - 7.3);
                return n > 0.15 ? GRAVEL : (n > -0.25 ? CLAY : SAND);
            }
            double top = this.noise.noise2(x * 0.065 + 12.7, z * 0.065 - 5.9)
                + 0.4 * this.noise.noise2(x * 0.17 - 3.1, z * 0.17 + 8.4);
            if (top > 0.22) {
                return MOSS;
            }
            if (top > -0.28) {
                return GRASS;
            }
            return PODZOL;
        }
        int depthTop = spanHi - y;
        if (depthTop <= 2) {
            double n = this.noise.noise2(x * 0.10 + 7.1, z * 0.10 - 12.3);
            if (n > 0.20) {
                return MOSSY_COBBLE;
            }
            if (n > -0.10) {
                return STONE;
            }
            return TUFF;
        }
        double band = y
            + 2.8 * this.noise.noise2(x * 0.022 + 13.7, z * 0.022 - 4.1)
            + 1.0 * this.noise.noise2(x * 0.061 - 8.2, z * 0.061 + 2.7);
        int bi = Math.floorMod((int) Math.floor(band), 12);
        int base = switch (bi) {
            case 0, 1, 2 -> STONE;
            case 3, 4 -> DEEPSLATE;
            case 5 -> TUFF;
            case 6, 7 -> ANDESITE;
            case 8 -> GRANITE;
            case 9 -> MOSSY_COBBLE;
            case 10 -> STONE;
            default -> DEEPSLATE;
        };
        double moss = this.noise.noise2(x * 0.09 + 21.3, z * 0.09 - 10.4);
        if (moss > 0.38 && depthTop < 8) {
            return MOSSY_COBBLE;
        }
        if (moss < -0.48 && roll(this.seed ^ 0x33A1L, x, y, z) < 0.45) {
            return BASALT;
        }
        if (roll(this.seed ^ 0x5C12L, x, y, z) < 0.06) {
            return COBBLE;
        }
        return base;
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        if (plan.pondS >= 0.0 && depth <= 4) {
            if (depth == 0) {
                if (plan.pondS < 1.0) {
                    double n = this.noise.noise2(x * 0.11 + 4.4, z * 0.11 - 8.1);
                    if (n > 0.18) {
                        return SAND;
                    }
                    if (n > -0.12) {
                        return CLAY;
                    }
                    if (n > -0.38) {
                        return GRAVEL;
                    }
                    return MUD;
                }
                if (plan.pondS < 1.075) {
                    return SAND;
                }
                double n = this.noise.noise2(x * 0.10 + 2.7, z * 0.10 + 6.3);
                return n > 0.10 ? SAND : (n > -0.30 ? GRAVEL : GRASS);
            }
            if (plan.pondS < 1.0) {
                return depth <= 2 ? (roll(this.seed ^ 0x71A1L, x, depth, z) < 0.55 ? SAND : CLAY) : GRAVEL;
            }
            return depth <= 2 ? (roll(this.seed ^ 0x71A1L, x, depth, z) < 0.45 ? SAND : COARSE_DIRT) : STONE;
        }
        if (depth == 0) {
            double broad = this.noise.noise2(x * 0.021 + 17.3, z * 0.021 - 6.8)
                + 0.35 * this.noise.noise2(x * 0.0072 - 5.4, z * 0.0072 + 11.2);
            double detail = this.noise.noise2(x * 0.075 + 2.9, z * 0.075 - 9.1);
            if (broad > 0.34) {
                return GRASS;
            }
            if (broad > 0.08) {
                return detail > 0.22 ? MOSS : (detail < -0.34 ? PODZOL : GRASS);
            }
            if (broad > -0.22) {
                return detail > 0.30 ? MOSS : (detail < -0.10 ? COARSE_DIRT : PODZOL);
            }
            if (broad > -0.48) {
                return detail > 0.10 ? COARSE_DIRT : (detail < -0.20 ? BASALT : DEEPSLATE);
            }
            return detail > 0.15 ? GRAVEL : (detail < -0.25 ? DEEPSLATE : BASALT);
        }
        if (depth <= 2) {
            double n = this.noise.noise2(x * 0.07 + 9.3, z * 0.07 - 3.7);
            if (n > 0.24) {
                return MOSS;
            }
            if (n > -0.05) {
                return DIRT;
            }
            if (n > -0.34) {
                return COARSE_DIRT;
            }
            return PODZOL;
        }
        if (depth <= 4) {
            int pick = (int) (roll(this.seed ^ 0x4411L, x, depth, z) * 4.0);
            return pick == 0 ? ROOTED_DIRT : (pick == 1 ? COARSE_DIRT : (pick == 2 ? GRAVEL : DIRT));
        }
        double band = y + 2.4 * this.noise.noise2(x * 0.018 + 2.1, z * 0.018 - 7.7);
        int bi = Math.floorMod((int) Math.floor(band), 10);
        return switch (bi) {
            case 0, 1, 2 -> STONE;
            case 3, 4 -> DEEPSLATE;
            case 5 -> TUFF;
            case 6, 7 -> ANDESITE;
            case 8 -> GRANITE;
            default -> STONE;
        };
    }

    // ---------------------------------------------------------------------------------------------
    // Landmark helpers / utilities
    // ---------------------------------------------------------------------------------------------

    public FormationSite nearestFormation(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, FORMATION_CELL);
        int baseCellZ = Math.floorDiv(z, FORMATION_CELL);
        FormationSite best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    FormationSite site = this.formationAt(cx, cz);
                    if (site == null) {
                        continue;
                    }
                    double dx = site.centerX - x;
                    double dz = site.centerZ - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = site;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    public Pond nearestPond(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, POND_CELL);
        int baseCellZ = Math.floorDiv(z, POND_CELL);
        Pond best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Pond pond = this.pondAt(cx, cz);
                    if (pond == null) {
                        continue;
                    }
                    double dx = pond.centerX - x;
                    double dz = pond.centerZ - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = pond;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    public SpringSite nearestSpring(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, SPRING_CELL);
        int baseCellZ = Math.floorDiv(z, SPRING_CELL);
        SpringSite best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    SpringSite spring = this.springAt(cx, cz);
                    if (spring == null) {
                        continue;
                    }
                    double dx = spring.centerX - x;
                    double dz = spring.centerZ - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = spring;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    private static long pack(long a, long b) {
        return (a << 32) ^ (b & 0xFFFFFFFFL);
    }

    private static double roll(long salt, int x, int y, int z) {
        long h = salt ^ ((long) x * 0x9E3779B97F4A7C15L) ^ ((long) y * 0xC2B2AE3D27D4EB4FL)
            ^ ((long) z * 0x94D049BB133111EBL);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return ((h >>> 11) * 0x1.0p-53);
    }

    private static int clampInt(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 <= edge0) {
            return x < edge0 ? 0.0 : 1.0;
        }
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static long mix(long seed, long salt, long a, long b) {
        long h = seed ^ salt ^ (a * 0x9E3779B97F4A7C15L) ^ (b * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return h;
    }
}
