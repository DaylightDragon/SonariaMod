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

    public static final int FORMATION_CELL = 152;
    /** Large rock massifs (arch groups, giant mesas, colossal towers); one every ~450-550 blocks inside Plains. */
    public static final int MEGA_CELL = 360;
    public static final int POND_CELL = 112;
    public static final int SPRING_CELL = 176;
    public static final double FORMATION_CHANCE = 0.55;
    public static final double MEGA_CHANCE = 0.55;
    public static final double POND_CHANCE = 0.64;
    public static final double SPRING_CHANCE = 0.26;
    private static final int FORMATION_CACHE_LIMIT = 2048;

    private static final long NOISE_SALT = 0x50A1A5E5L;
    private static final long FORMATION_SALT = 0x7C1D4A93L;
    private static final long MEGA_SALT = 0x4B1D7E55L;
    private static final long POND_SALT = 0x2D9B6F41L;
    private static final long SPRING_SALT = 0x6E4C8B27L;

    private static final ConcurrentHashMap<Long, PlainsField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, PlainsField> COMBINED_FEATURE_FIELDS = new ConcurrentHashMap<>();
    private static final double MAX_FORMATION_REACH = 170.0;
    private static final double MAX_MEGA_REACH = 160.0;
    private static final double MAX_POND_REACH = 32.0;
    private static final double MAX_SPRING_REACH = 38.0;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<FormationSite>> formationCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<FormationSite>> megaCache = new ConcurrentHashMap<>();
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
        int mcx0 = Math.floorDiv((int) Math.floor(minX - MAX_MEGA_REACH), MEGA_CELL);
        int mcx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_MEGA_REACH), MEGA_CELL);
        int mcz0 = Math.floorDiv((int) Math.floor(minZ - MAX_MEGA_REACH), MEGA_CELL);
        int mcz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_MEGA_REACH), MEGA_CELL);
        for (int cx = mcx0; cx <= mcx1; cx++) {
            for (int cz = mcz0; cz <= mcz1; cz++) {
                FormationSite site = this.megaFormationAt(cx, cz);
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
        // Modest rounded rock knoll with a small top basin and short chute; deliberately NOT a wide flat mesa.
        double moundR = 6.5 + rng.nextDouble() * 3.0;
        double aspect = 0.84 + rng.nextDouble() * 0.30;
        double angle = rng.nextDouble() * Math.PI;
        double basinR = moundR * (0.22 + rng.nextDouble() * 0.08);
        double fallAngle = rng.nextDouble() * Math.PI * 2.0;
        double fx = Math.cos(fallAngle);
        double fz = Math.sin(fallAngle);
        double poolR = 4.0 + rng.nextDouble() * 1.4;
        double poolAspect = 0.82 + rng.nextDouble() * 0.32;
        double poolAngle = rng.nextDouble() * Math.PI;
        double poolDist = moundR * 1.0 + poolR * 0.72;
        double poolCx = centerX + fx * poolDist;
        double poolCz = centerZ + fz * poolDist;
        BasinShape pool = new BasinShape(poolCx, poolCz, poolR, poolAspect,
            Math.cos(poolAngle), Math.sin(poolAngle), rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0);
        double reach = Math.max(moundR * 1.42 + 3.0, poolDist + pool.reach + 2.0);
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
                (int) Math.floor(centerX + Math.cos(a) * moundR * 0.65),
                (int) Math.floor(centerZ + Math.sin(a) * moundR * 0.65)));
        }
        int topY = (int) Math.floor(baseC) + 4 + rng.nextInt(2);
        topY = Math.max(topY, (int) Math.floor(maxFoot) + 2);
        topY = Math.max(topY, poolWaterY + 3);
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

    /** Leaning column handle: axis passes through (x,z) at height refY and shifts by tilt per block. */
    static final class Cyl {
        final double x, z, top, rx, rz, tiltX, tiltZ, refY;

        Cyl(double x, double z, double top, double rx, double rz, double tiltX, double tiltZ, double refY) {
            this.x = x;
            this.z = z;
            this.top = top;
            this.rx = rx;
            this.rz = rz;
            this.tiltX = tiltX;
            this.tiltZ = tiltZ;
            this.refY = refY;
        }

        double xAt(double y) {
            return this.x + this.tiltX * (y - this.refY);
        }

        double zAt(double y) {
            return this.z + this.tiltZ * (y - this.refY);
        }

        double xAtFrac(double baseTop, double frac) {
            return this.xAt(baseTop + (this.top - baseTop) * frac);
        }

        double zAtFrac(double baseTop, double frac) {
            return this.zAt(baseTop + (this.top - baseTop) * frac);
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
        /** True for rare large massifs (type 4 colossal arch group, 5 giant mesa, 6 rock tower). */
        public final boolean big;
        public final double reach;
        public final int topEstimate;
        final Primitive[] prims;
        final Cut[] cuts;
        final double wxPhase;
        final double wzPhase;
        final double warpAmp;

        FormationSite(long cellX, long cellZ, double centerX, double centerZ, int type, boolean big, double reach,
                      int topEstimate, Primitive[] prims, Cut[] cuts, double wxPhase, double wzPhase,
                      double warpAmp) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.type = type;
            this.big = big;
            this.reach = reach;
            this.topEstimate = topEstimate;
            this.prims = prims;
            this.cuts = cuts;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
            this.warpAmp = warpAmp;
        }
    }

    public FormationSite megaFormationAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<FormationSite> cached = this.megaCache.get(key);
        if (cached == null) {
            if (this.megaCache.size() > FORMATION_CACHE_LIMIT) {
                this.megaCache.clear();
            }
            cached = Optional.ofNullable(this.computeMegaFormation(cellX, cellZ));
            this.megaCache.put(key, cached);
        }
        return cached.orElse(null);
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

        Cyl cyl(double x, double z, double rx, double rz, double angle, double topBlockY, double round) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            // Slight lean so columns are not perfectly vertical geometric extrusions (max ~3.4 blocks sideways).
            double height = Math.max(1.0, topBlockY - this.baseTop);
            double shift = (0.35 + this.rng.nextDouble() * 0.75) * Math.min(3.4, height * 0.085);
            double leanAngle = this.rng.nextDouble() * Math.PI * 2.0;
            double tiltX = Math.cos(leanAngle) * shift / height;
            double tiltZ = Math.sin(leanAngle) * shift / height;
            double refY = this.baseTop + 1.0;
            this.prims.add(new Primitive(PRIM_CYL, x, refY, z, rx, rz, topBlockY,
                Math.cos(angle), Math.sin(angle), phase, phase2, round, tiltX, tiltZ));
            this.touch(x + tiltX * height * 0.5, z + tiltZ * height * 0.5,
                Math.max(rx, rz) + shift * 0.5);
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(topBlockY + 1.0));
            return new Cyl(x, z, topBlockY, rx, rz, tiltX, tiltZ, refY);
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
            double shearX = (this.rng.nextDouble() * 2.0 - 1.0) * 0.16;
            double shearZ = (this.rng.nextDouble() * 2.0 - 1.0) * 0.16;
            this.prims.add(new Primitive(PRIM_BLOB, x, yBoundary, z, rx, ry, rz,
                Math.cos(angle), Math.sin(angle), phase, phase2, 0.0, shearX, shearZ));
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
            archImpl(x0, z0, top0, x1, z1, top1, 0.50, 0.72,
                (1.65 + this.rng.nextDouble() * 1.15) * this.scale,
                (2.2 + this.rng.nextDouble() * 4.2) * this.scale, 3.0 * this.scale);
        }

        void archBig(double x0, double z0, double top0, double x1, double z1, double top1,
                     double fracLo, double fracHi, double tubeRadius, double upAmp) {
            archImpl(x0, z0, top0, x1, z1, top1, fracLo, fracHi, tubeRadius, upAmp, 2.5 * this.scale);
        }

        private void archImpl(double x0, double z0, double top0, double x1, double z1, double top1,
                              double fracLo, double fracHi, double tube, double upAmp, double bowAmp) {
            double dx = x1 - x0;
            double dz = z1 - z0;
            double len = Math.max(1.0, Math.hypot(dx, dz));
            double px = -dz / len;
            double pz = dx / len;
            double bow = (this.rng.nextDouble() * 2.0 - 1.0) * bowAmp;
            double y0 = this.baseTop + (top0 - this.baseTop)
                * (fracLo + this.rng.nextDouble() * (fracHi - fracLo));
            double y1 = this.baseTop + (top1 - this.baseTop)
                * (fracLo + this.rng.nextDouble() * (fracHi - fracLo));
            int seg = clampInt((int) Math.round(len / 2.2), 8, 20);
            for (int i = 0; i <= seg; i++) {
                double t = i / (double) seg;
                double x = x0 + dx * t + px * bow * 4.0 * t * (1.0 - t);
                double z = z0 + dz * t + pz * bow * 4.0 * t * (1.0 - t);
                double y = y0 + (y1 - y0) * t + upAmp * 4.0 * t * (1.0 - t);
                double taper = 0.78 + 0.34 * Math.sin(Math.PI * t);
                double r = tube * taper;
                this.blob(x, y + 0.5, z, r * 1.06, r, r * 0.96, i * 0.73);
            }
        }

        void window(double x, double z, double rx, double rz, double angle, double topY, boolean through) {
            double h = Math.max(1.0, topY - this.baseTop);
            double yMid = this.baseTop + h * (0.56 + this.rng.nextDouble() * 0.18);
            windowAt(x, z, rx, rz, angle, yMid, through);
        }

        void windowAt(double x, double z, double rx, double rz, double angle, double yMid, boolean through) {
            double cutRx = Math.max(1.1, Math.min(rx * 0.56, 2.4 * this.scale));
            double cutRy = (2.0 + this.rng.nextDouble() * 2.0) * clamp(this.scale, 0.9, 1.25);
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
            cave(x, z, rx, rz, topY, minFrac, maxFrac, 1.0);
        }

        void cave(double x, double z, double rx, double rz, double topY, double minFrac, double maxFrac,
                  double radiusMul) {
            double h = Math.max(1.0, topY - this.baseTop);
            double yMid = this.baseTop + Math.max(1.5, h * (minFrac + this.rng.nextDouble() * (maxFrac - minFrac)));
            double dir = this.rng.nextDouble() * Math.PI * 2.0;
            double dist = (rx + rz) * 0.39;
            double cxCut = x + Math.cos(dir) * dist;
            double czCut = z + Math.sin(dir) * dist;
            double r = (1.55 + this.rng.nextDouble() * 1.25) * this.scale * radiusMul;
            double ry = (1.4 + this.rng.nextDouble() * 1.3) * Math.min(radiusMul, 1.8);
            this.cut(cxCut, yMid, czCut, r * 1.15, ry, r, dir);
        }

        /** Random negative-primitive bite (lobed ellipsoid cut) gnawing a notch/hole out of a column side. */
        void randomBite(Cyl c, Random rng, double sizeMul) {
            double frac = 0.12 + rng.nextDouble() * 0.74;
            double y = this.baseTop + (c.top - this.baseTop) * frac;
            double a = rng.nextDouble() * Math.PI * 2.0;
            double dist = Math.max(c.rx, c.rz) * (0.62 + rng.nextDouble() * 0.62);
            double bx = c.xAt(y) + Math.cos(a) * dist;
            double bz = c.zAt(y) + Math.sin(a) * dist;
            double size = Math.max(c.rx, c.rz) * (0.34 + rng.nextDouble() * 0.34) * sizeMul;
            double ry = Math.max(1.1, size * (0.62 + rng.nextDouble() * 0.55));
            this.cut(bx, y, bz, size * (1.0 + rng.nextDouble() * 0.35), ry,
                size * (0.95 + rng.nextDouble() * 0.35), rng.nextDouble() * Math.PI);
        }

        /** Random bite out of a disc/table rim so caps are not clean circles/ellipses. */
        void capBite(double x, double y, double z, double rx, double rz, Random rng, double sizeMul) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double bx = x + Math.cos(a) * rx * (0.72 + rng.nextDouble() * 0.36);
            double bz = z + Math.sin(a) * rz * (0.72 + rng.nextDouble() * 0.36);
            double size = (1.0 + rng.nextDouble() * 1.45) * this.scale * sizeMul;
            double ry = (0.9 + rng.nextDouble() * 1.3) * sizeMul;
            this.cut(bx, y - rng.nextDouble() * 1.8 * this.scale, bz, size * (0.85 + rng.nextDouble() * 0.55),
                ry, size * (0.85 + rng.nextDouble() * 0.55), rng.nextDouble() * Math.PI);
        }

        /** Small spiral of 1-block-rise mossy shelves wrapping a column side: theoretical climbing steps. */
        void climbSteps(Cyl c, Random rng, double startAngle, int steps) {
            double dir = rng.nextBoolean() ? 1.0 : -1.0;
            double a = startAngle;
            double rad = Math.max(c.rx, c.rz);
            for (int i = 0; i < steps; i++) {
                double y = this.baseTop + 1.0 + i * 1.0;
                if (y >= c.top - 1.0) {
                    break;
                }
                double dist = rad * (1.28 - 0.08 * i) + 0.35 * rng.nextDouble();
                double sx = c.xAt(y) + Math.cos(a) * dist;
                double sz = c.zAt(y) + Math.sin(a) * dist;
                double rr = rad * (0.66 + rng.nextDouble() * 0.26);
                this.disc(sx, sz, y, rr, rr * (0.72 + rng.nextDouble() * 0.28),
                    (0.8 + rng.nextDouble() * 0.35) * this.scale, a + rng.nextDouble() * 0.6,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.03, (rng.nextDouble() * 2.0 - 1.0) * 0.03);
                a += dir * (0.50 + rng.nextDouble() * 0.26);
            }
        }
    }

    private FormationSite computeFormation(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, FORMATION_SALT, cellX, cellZ), 0x2F6E2B1L, 0L, 0L));
        double cellCenterX = cellX * FORMATION_CELL + FORMATION_CELL * 0.5;
        double cellCenterZ = cellZ * FORMATION_CELL + FORMATION_CELL * 0.5;
        if (this.cellTouchesHighlands(cellCenterX, cellCenterZ, FORMATION_CELL)) {
            return this.computeHighlandCluster(cellX, cellZ, rng);
        }
        PlainsSubBiomes.StructureProfile profile = PlainsSubBiomes.structureProfile(this.anchorWorld(), false);
        if (rng.nextDouble() > profile.formationChance()) {
            return null;
        }
        double featureScale = AnchorLayout.featureScale() * profile.formationScale();
        for (int attempt = 0; attempt < 4; attempt++) {
            double cx = cellX * FORMATION_CELL + FORMATION_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 40.0;
            double cz = cellZ * FORMATION_CELL + FORMATION_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 40.0;
            if (this.borderGrid > 0 && !this.centerInPlainsBiome(cx, cz)) {
                continue;
            }
            double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            double rugged = this.ruggedness(cx, cz);
            double scale = (0.78 + rng.nextDouble() * 0.44) * (0.84 + 0.34 * rugged) * featureScale;
            int type = rng.nextInt(4);
            double estReach = 34.0 * scale + 4.0;
            if (this.overlapsPond(cx, cz, estReach, 0.85) || this.overlapsSpring(cx, cz, estReach)
                || this.overlapsMegaFormation(cx, cz, estReach)) {
                continue;
            }
            if (this.borderGrid > 0) {
                double preRoute = estReach + 18.0;
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - preRoute), (int) Math.floor(cz - preRoute),
                    (int) Math.ceil(cx + preRoute), (int) Math.ceil(cz + preRoute))) {
                    continue;
                }
            }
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
                double routeReach = reach + 18.0;
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - routeReach), (int) Math.floor(cz - routeReach),
                    (int) Math.ceil(cx + routeReach), (int) Math.ceil(cz + routeReach))) {
                    continue;
                }
            }
            if (this.overlapsPond(cx, cz, reach, 0.92) || this.overlapsSpring(cx, cz, reach)
                || this.overlapsMegaFormation(cx, cz, reach)) {
                continue;
            }
            return new FormationSite(cellX, cellZ, cx, cz, type, false, reach, fb.topEstimate,
                fb.prims.toArray(new Primitive[0]), fb.cuts.toArray(new Cut[0]),
                rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0, warpAmp);
        }
        return null;
    }

    /** True when this field runs inside the anchored circular world. */
    private boolean anchorWorld() {
        return this.borderGrid > 0 && BiomeBorderField.anchorLayout() != null;
    }

    /** True when a point lies in the anchored Plains highlands sub-biome (reference yellow zone). */
    private boolean highlandsAt(double x, double z) {
        return this.anchorWorld() && PlainsSubBiomes.isHighlands(this.seed, x, z);
    }

    /** True when any interior sample of the square cell (half-size cell/2) overlaps the highlands ellipse. */
    private boolean cellTouchesHighlands(double centerX, double centerZ, double cellSize) {
        if (!this.anchorWorld()) {
            return false;
        }
        double d = cellSize * 0.4;
        for (int ix = -1; ix <= 1; ix++) {
            for (int iz = -1; iz <= 1; iz++) {
                if (this.highlandsAt(centerX + ix * d, centerZ + iz * d)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Very dense cluster of mostly big rock formations packed into one formation cell inside the Plains highlands:
     * 2-4 giant arches/mesas/towers per cell (plus the normal mega grid) so the yellow highlands read as a crowded
     * rocky highland rather than open meadow.
     */
    private FormationSite computeHighlandCluster(long cellX, long cellZ, Random rng) {
        double featureScale = Math.max(AnchorLayout.featureScale(), 0.85);
        double centerX = cellX * FORMATION_CELL + FORMATION_CELL * 0.5;
        double centerZ = cellZ * FORMATION_CELL + FORMATION_CELL * 0.5;
        int count = 5 + rng.nextInt(2) + (rng.nextDouble() < 0.35 ? 1 : 0); // 5-7 big formations per cell
        List<Primitive> prims = new ArrayList<>();
        List<Cut> cuts = new ArrayList<>();
        int topEstimate = (int) Math.floor(this.baseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ)));
        double reach = 0.0;
        int mainType = 4 + rng.nextInt(3);
        double cellLimit = FORMATION_CELL * 0.42;
        for (int k = 0; k < count; k++) {
            double sx = 0.0;
            double sz = 0.0;
            boolean placed = false;
            for (int test = 0; test < 10; test++) {
                double tx = centerX + (rng.nextDouble() * 2.0 - 1.0) * cellLimit;
                double tz = centerZ + (rng.nextDouble() * 2.0 - 1.0) * cellLimit;
                if (this.centerInPlainsBiome(tx, tz) && this.highlandsAt(tx, tz)) {
                    sx = tx;
                    sz = tz;
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                continue;
            }
            double rugged = this.ruggedness(sx, sz);
            double baseH = this.baseHeight((int) Math.floor(sx), (int) Math.floor(sz));
            double scale = (0.68 + rng.nextDouble() * 0.34) * (0.88 + 0.20 * rugged) * featureScale;
            FormBuilder fb = new FormBuilder(sx, sz, baseH, scale, rng);
            int type = 4 + rng.nextInt(3);
            switch (type) {
                case 4 -> buildColossalArch(fb, rng);
                case 5 -> buildGiantMesa(fb, rng);
                default -> buildRockTower(fb, rng);
            }
            if (this.borderGrid > 0) {
                double subReach = fb.reach + 10.0;
                if (this.overlapsHigherPriorityRoute((int) Math.floor(sx - subReach),
                    (int) Math.floor(sz - subReach), (int) Math.ceil(sx + subReach),
                    (int) Math.ceil(sz + subReach))) {
                    continue;
                }
            }
            prims.addAll(fb.prims);
            cuts.addAll(fb.cuts);
            topEstimate = Math.max(topEstimate, fb.topEstimate);
            reach = Math.max(reach, Math.hypot(sx - centerX, sz - centerZ) + fb.reach);
        }
        if (prims.isEmpty()) {
            return null;
        }
        double rugged = this.ruggedness(centerX, centerZ);
        double warpAmp = 1.5 + 0.8 * rugged;
        reach += warpAmp * 1.5 + 2.5;
        if (this.anchorWorld() && OasisField.combinedFeatureIntersects(this.seed,
            (int) Math.floor(centerX - reach - 12.0), (int) Math.floor(centerZ - reach - 12.0),
            (int) Math.ceil(centerX + reach + 12.0), (int) Math.ceil(centerZ + reach + 12.0))) {
            // The scattered cluster's bounding footprint would swallow the guaranteed Oasis zone; drop the whole
            // cell so Plains terrain/route chunks never intrude into the Oasis biome.
            return null;
        }
        return new FormationSite(cellX, cellZ, centerX, centerZ, mainType, true, reach, topEstimate,
            prims.toArray(new Primitive[0]), cuts.toArray(new Cut[0]),
            rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0, warpAmp);
    }

    private FormationSite computeMegaFormation(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, MEGA_SALT, cellX, cellZ), 0x5D3C217BL, 0L, 0L));
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedPlains(MEGA_CELL, cellX, cellZ);
        boolean highlandMega = this.cellTouchesHighlands(cellX * MEGA_CELL + MEGA_CELL * 0.5,
            cellZ * MEGA_CELL + MEGA_CELL * 0.5, MEGA_CELL);
        PlainsSubBiomes.StructureProfile profile =
            PlainsSubBiomes.structureProfile(this.anchorWorld(), highlandMega);
        if (forced == null && rng.nextDouble() > profile.megaChance()) {
            return null;
        }
        int attempts = forced == null ? 14 : 1;
        double featureScale = (forced != null || highlandMega)
            ? Math.max(AnchorLayout.featureScale(), 0.85) : AnchorLayout.featureScale();
        for (int attempt = 0; attempt < attempts; attempt++) {
            double cx = forced != null ? forced[0]
                : cellX * MEGA_CELL + MEGA_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 84.0;
            double cz = forced != null ? forced[1]
                : cellZ * MEGA_CELL + MEGA_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 84.0;
            if (forced == null && this.borderGrid > 0 && !this.centerInPlainsBiome(cx, cz)) {
                continue;
            }
            double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            double rugged = this.ruggedness(cx, cz);
            double scale = (1.03 + rng.nextDouble() * 0.32) * (0.94 + 0.16 * rugged) * featureScale;
            int type = 4 + rng.nextInt(3);
            double estReach = 52.0 * scale;
            if (forced == null && !highlandMega
                && (this.overlapsPond(cx, cz, estReach, 1.0) || this.overlapsSpring(cx, cz, estReach))) {
                continue;
            }
            if (forced == null && this.borderGrid > 0) {
                double preRoute = estReach + 18.0;
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - preRoute), (int) Math.floor(cz - preRoute),
                    (int) Math.ceil(cx + preRoute), (int) Math.ceil(cz + preRoute))) {
                    continue;
                }
            }
            FormBuilder fb = new FormBuilder(cx, cz, baseH, scale, rng);
            switch (type) {
                case 4 -> buildColossalArch(fb, rng);
                case 5 -> buildGiantMesa(fb, rng);
                default -> buildRockTower(fb, rng);
            }
            double warpAmp = 1.8 + 1.0 * rugged;
            double reach = fb.reach + warpAmp * 1.5 + 3.0;
            if (forced == null && this.borderGrid > 0) {
                double routeReach = reach + 18.0;
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - routeReach), (int) Math.floor(cz - routeReach),
                    (int) Math.ceil(cx + routeReach), (int) Math.ceil(cz + routeReach))) {
                    continue;
                }
            }
            if (forced == null && !highlandMega
                && (this.overlapsPond(cx, cz, reach, 1.0) || this.overlapsSpring(cx, cz, reach))) {
                continue;
            }
            return new FormationSite(cellX, cellZ, cx, cz, type, true, reach, fb.topEstimate,
                fb.prims.toArray(new Primitive[0]), fb.cuts.toArray(new Cut[0]),
                rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0, warpAmp);
        }
        return null;
    }

    /** True when a normal formation would overlap any accepted large massif. */
    private boolean overlapsMegaFormation(double cx, double cz, double reach) {
        long mcx = Math.floorDiv((long) Math.floor(cx), MEGA_CELL);
        long mcz = Math.floorDiv((long) Math.floor(cz), MEGA_CELL);
        for (long dx = -1; dx <= 1; dx++) {
            for (long dz = -1; dz <= 1; dz++) {
                FormationSite big = this.megaFormationAt(mcx + dx, mcz + dz);
                if (big == null) {
                    continue;
                }
                double ddx = big.centerX - cx;
                double ddz = big.centerZ - cz;
                double r = reach + big.reach + 4.0;
                if (ddx * ddx + ddz * ddz < r * r) {
                    return true;
                }
            }
        }
        return false;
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
        if (this.anchorWorld() && OasisField.combinedFeatureIntersects(this.seed,
            minX - 8, minZ - 8, maxX + 8, maxZ + 8)) {
            return true;
        }
        if (VolcanoField.combinedSiteCoreIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (TundraField.combinedRidgeBlocks(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (LayeredPlateauField.combinedFootprintOverlaps(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (MountainsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (FloatingIslandsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        return VolcanoField.combinedRidgeCoreIntersects(this.seed, minX, minZ, maxX, maxZ);
    }

    private void buildPillarCluster(FormBuilder fb, Random rng) {
        int n = 3 + rng.nextInt(5);
        double spread = (5.5 + rng.nextDouble() * 8.0) * fb.scale;
        Cyl[] cols = new Cyl[n];
        double[] ptop = new double[n];
        double[] prx = new double[n];
        double[] prz = new double[n];
        double[] pang = new double[n];
        double[] ppx = new double[n];
        double[] ppz = new double[n];
        for (int i = 0; i < n; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? rng.nextDouble() * 2.6 * fb.scale
                : spread * (0.28 + 0.72 * Math.pow(rng.nextDouble(), 0.85));
            double px = fb.cx + Math.cos(ang) * dist;
            double pz = fb.cz + Math.sin(ang) * dist;
            double rb = (1.35 + rng.nextDouble() * 2.55) * fb.scale;
            double ra = rb * (0.70 + rng.nextDouble() * 0.66);
            if (rng.nextDouble() < 0.18) {
                ra *= 1.24;
                rb *= 1.16;
            }
            double capMax = 6.4 * fb.scale;
            if (ra > capMax) ra = capMax;
            if (rb > capMax) rb = capMax;
            double h = (i == 0 ? 10.0 + rng.nextDouble() * 13.0 : 5.0 + rng.nextDouble() * 18.0) * fb.scale;
            ppx[i] = px;
            ppz[i] = pz;
            prx[i] = ra;
            prz[i] = rb;
            pang[i] = rng.nextDouble() * Math.PI;
            ptop[i] = fb.baseTop + Math.floor(h);
        }
        int plinths = 1 + rng.nextInt(3);
        for (int j = 0; j < plinths; j++) {
            double ox = (rng.nextDouble() * 2.0 - 1.0) * spread * 0.55;
            double oz = (rng.nextDouble() * 2.0 - 1.0) * spread * 0.55;
            double orx = (3.6 + rng.nextDouble() * 4.2) * fb.scale;
            double orz = orx * (0.58 + rng.nextDouble() * 0.48);
            fb.blob(fb.cx + ox, fb.baseH + 1.3 + rng.nextDouble() * 1.6, fb.cz + oz,
                orx, 1.7 + rng.nextDouble() * 1.8, orz, rng.nextDouble() * Math.PI);
        }
        for (int i = 0; i < n; i++) {
            if (rng.nextDouble() < 0.82) {
                fb.blob(ppx[i], fb.baseH + 1.2 + rng.nextDouble() * 1.2, ppz[i],
                    prx[i] * (1.08 + rng.nextDouble() * 0.28), 1.5 + rng.nextDouble() * 1.4,
                    prz[i] * (1.08 + rng.nextDouble() * 0.28), rng.nextDouble() * Math.PI);
            }
            cols[i] = fb.cyl(ppx[i], ppz[i], prx[i], prz[i], pang[i], ptop[i],
                0.9 + rng.nextDouble() * 2.0);
        }
        int stubs = 1 + rng.nextInt(4);
        for (int s = 0; s < stubs; s++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = spread * (0.55 + rng.nextDouble() * 0.85);
            double sx = fb.cx + Math.cos(ang) * dist;
            double sz = fb.cz + Math.sin(ang) * dist;
            double sr = (0.8 + rng.nextDouble() * 1.25) * fb.scale;
            double sh = (2.0 + rng.nextDouble() * 5.5) * fb.scale;
            if (rng.nextDouble() < 0.55) {
                fb.blob(sx, fb.baseH + 1.0 + rng.nextDouble() * 0.8, sz, sr * 1.5, 1.1 + rng.nextDouble() * 0.9,
                    sr * 1.4, rng.nextDouble() * Math.PI);
            }
            fb.cyl(sx, sz, sr, sr * (0.72 + rng.nextDouble() * 0.42), rng.nextDouble() * Math.PI,
                fb.baseTop + Math.floor(sh + 1.0), 0.8 + rng.nextDouble() * 1.1);
        }
        int caps = 1 + rng.nextInt(3);
        for (int k = 0; k < caps; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double topBlock = ptop[i] - rng.nextDouble() * 1.6;
            double drx = Math.min(11.0 * fb.scale, prx[i] * (1.32 + rng.nextDouble() * 1.25));
            double drz = Math.min(9.2 * fb.scale, prz[i] * (1.28 + rng.nextDouble() * 1.18));
            fb.disc(c.xAt(topBlock), c.zAt(topBlock), topBlock, drx, drz,
                (1.05 + rng.nextDouble() * 1.15) * fb.scale,
                pang[i] + (rng.nextDouble() - 0.5) * 0.85,
                (rng.nextDouble() * 2.0 - 1.0) * 0.045, (rng.nextDouble() * 2.0 - 1.0) * 0.045);
            if (rng.nextDouble() < 0.24) {
                double lower = topBlock - (2.5 + rng.nextDouble() * 4.0) * fb.scale;
                if (lower > fb.baseTop + 3.0) {
                    fb.disc(c.xAt(lower), c.zAt(lower), lower, drx * (0.62 + rng.nextDouble() * 0.22),
                        drz * (0.62 + rng.nextDouble() * 0.22), (0.9 + rng.nextDouble() * 0.8) * fb.scale,
                        pang[i] + (rng.nextDouble() - 0.5) * 0.9,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
                }
            }
        }
        int shelves = rng.nextInt(3);
        for (int k = 0; k < shelves; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double frac = 0.32 + rng.nextDouble() * 0.38;
            double shTop = fb.baseTop + (ptop[i] - fb.baseTop) * frac;
            fb.disc(c.xAt(shTop), c.zAt(shTop), shTop, prx[i] * (1.15 + rng.nextDouble() * 0.55),
                prz[i] * (1.12 + rng.nextDouble() * 0.50), (0.85 + rng.nextDouble() * 0.75) * fb.scale,
                pang[i] + (rng.nextDouble() - 0.5) * 0.9,
                (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
        }
        int arches = 1 + (n >= 4 && rng.nextDouble() < 0.45 ? 1 : 0);
        for (int k = 0; k < arches; k++) {
            int a = rng.nextInt(n);
            int b = -1;
            for (int t = 0; t < 14; t++) {
                int cand = rng.nextInt(n);
                if (cand == a) continue;
                double dx = ppx[cand] - ppx[a];
                double dz = ppz[cand] - ppz[a];
                double d = Math.hypot(dx, dz);
                if (d > (prx[a] + prz[a] + prx[cand] + prz[cand]) * 0.36 && d < spread * 2.3) {
                    b = cand;
                    break;
                }
            }
            if (b < 0) b = (a + 1 + rng.nextInt(n - 1)) % n;
            Cyl c0 = cols[a];
            Cyl c1 = cols[b];
            double f = 0.52 + rng.nextDouble() * 0.14;
            fb.arch(c0.xAtFrac(fb.baseTop, f), c0.zAtFrac(fb.baseTop, f), prx[a], prz[a], pang[a], ptop[a],
                c1.xAtFrac(fb.baseTop, f), c1.zAtFrac(fb.baseTop, f), prx[b], prz[b], pang[b], ptop[b]);
        }
        int windows = 1 + rng.nextInt(2);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(n);
            double frac = 0.48 + rng.nextDouble() * 0.24;
            Cyl c = cols[i];
            fb.windowAt(c.xAtFrac(fb.baseTop, frac), c.zAtFrac(fb.baseTop, frac),
                prx[i], prz[i], pang[i], fb.baseTop + (ptop[i] - fb.baseTop) * frac, rng.nextBoolean());
        }
        int caves = 2 + rng.nextInt(3);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double frac = 0.12 + rng.nextDouble() * 0.34;
            fb.cave(c.xAtFrac(fb.baseTop, frac), c.zAtFrac(fb.baseTop, frac),
                prx[i], prz[i], ptop[i], frac, Math.min(0.78, frac + 0.16));
        }
        fb.climbSteps(cols[rng.nextInt(n)], rng, rng.nextDouble() * Math.PI * 2.0, 3 + rng.nextInt(2));
        int edgeBites = 1 + rng.nextInt(3);
        for (int k = 0; k < edgeBites; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double top = ptop[i] - rng.nextDouble() * 1.2;
            fb.capBite(c.xAt(top), top, c.zAt(top), prx[i] * 2.1, prz[i] * 2.1, rng, 1.0);
        }
        int bites = 2 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(n)], rng, 1.0);
        }
        scatterFootBoulders(fb, rng, fb.cx, fb.cz, spread * 0.55 + 3.0 * fb.scale, 2 + rng.nextInt(3));
    }
    private void buildMesaTables(FormBuilder fb, Random rng) {
        int n = 2 + rng.nextInt(4);
        double spread = (7.0 + rng.nextDouble() * 11.0) * fb.scale;
        Cyl[] trunks = new Cyl[n];
        double[] ttop = new double[n];
        double[] trx = new double[n];
        double[] trz = new double[n];
        double[] tang = new double[n];
        for (int i = 0; i < n; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? rng.nextDouble() * 3.0 * fb.scale
                : spread * (0.22 + 0.78 * Math.pow(rng.nextDouble(), 0.9));
            double tx = fb.cx + Math.cos(ang) * dist;
            double tz = fb.cz + Math.sin(ang) * dist;
            double trunkRx = (1.65 + rng.nextDouble() * 2.25) * fb.scale;
            double trunkRz = trunkRx * (0.72 + rng.nextDouble() * 0.42);
            double trunkAng = rng.nextDouble() * Math.PI;
            double top = fb.baseTop + Math.floor((5.5 + rng.nextDouble() * 16.5) * fb.scale);
            if (i == 0) top += Math.floor(2.5 * fb.scale);
            trx[i] = trunkRx; trz[i] = trunkRz; tang[i] = trunkAng; ttop[i] = top;
            if (rng.nextDouble() < 0.68) {
                double brx = trunkRx * (1.35 + rng.nextDouble() * 0.55);
                fb.blob(tx + (rng.nextDouble() - 0.5) * 2.2 * fb.scale, fb.baseH + 1.2 + rng.nextDouble() * 1.4,
                    tz + (rng.nextDouble() - 0.5) * 2.2 * fb.scale, brx, 1.7 + rng.nextDouble() * 1.8,
                    brx * (0.62 + rng.nextDouble() * 0.38), rng.nextDouble() * Math.PI);
            }
            trunks[i] = fb.cyl(tx, tz, trunkRx, trunkRz, trunkAng, top, 0.9 + rng.nextDouble() * 1.8);
        }
        int plinths = 1 + rng.nextInt(3);
        for (int j = 0; j < plinths; j++) {
            double ox = (rng.nextDouble() * 2.0 - 1.0) * spread * 0.6;
            double oz = (rng.nextDouble() * 2.0 - 1.0) * spread * 0.6;
            fb.blob(fb.cx + ox, fb.baseH + 1.2 + rng.nextDouble() * 1.3, fb.cz + oz,
                (3.2 + rng.nextDouble() * 3.6) * fb.scale, 1.5 + rng.nextDouble() * 1.6,
                (2.4 + rng.nextDouble() * 3.0) * fb.scale, rng.nextDouble() * Math.PI);
        }
        for (int i = 0; i < n; i++) {
            Cyl trunk = trunks[i];
            double capRx = Math.min(11.5 * fb.scale, trx[i] * (1.55 + rng.nextDouble() * 1.35));
            double capRz = Math.min(9.5 * fb.scale, trz[i] * (1.50 + rng.nextDouble() * 1.30));
            double capThick = (1.05 + rng.nextDouble() * 1.15) * fb.scale;
            double topBlock = ttop[i] - rng.nextDouble() * 0.9;
            double offA = rng.nextDouble() * Math.PI * 2.0;
            double offD = rng.nextDouble() * 0.55 * fb.scale;
            double capX = trunk.xAt(topBlock) + Math.cos(offA) * offD;
            double capZ = trunk.zAt(topBlock) + Math.sin(offA) * offD;
            double capAng = tang[i] + (rng.nextDouble() - 0.75) * 0.85;
            double tiltX = (rng.nextDouble() * 2.0 - 1.0) * 0.048;
            double tiltZ = (rng.nextDouble() * 2.0 - 1.0) * 0.048;
            fb.disc(capX, capZ, topBlock, capRx, capRz, capThick, capAng, tiltX, tiltZ);
            if (rng.nextDouble() < 0.38) {
                fb.capBite(capX, topBlock, capZ, capRx, capRz, rng, 1.0);
            }
            if (rng.nextDouble() < 0.48) {
                int secondTop = (int) Math.floor(topBlock - (2.5 + rng.nextDouble() * 4.5) * fb.scale);
                if (secondTop > fb.baseTop + 2) {
                    double sAng = tang[i] + (rng.nextDouble() - 0.5) * 1.1;
                    double sOff = capRx * (0.10 + rng.nextDouble() * 0.18);
                    double sX = trunk.xAt(secondTop) + Math.cos(sAng) * sOff;
                    double sZ = trunk.zAt(secondTop) + Math.sin(sAng) * sOff;
                    fb.disc(sX, sZ, secondTop, capRx * (0.58 + rng.nextDouble() * 0.28),
                        capRz * (0.58 + rng.nextDouble() * 0.28), capThick * (0.62 + rng.nextDouble() * 0.25),
                        capAng + (rng.nextDouble() - 0.5) * 0.9,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.045, (rng.nextDouble() * 2.0 - 1.0) * 0.045);
                }
            }
            if (rng.nextDouble() < 0.32) {
                double shelfFrac = 0.28 + rng.nextDouble() * 0.34;
                double shelfTop = fb.baseTop + (ttop[i] - fb.baseTop) * shelfFrac;
                fb.disc(trunk.xAt(shelfTop), trunk.zAt(shelfTop), shelfTop, trx[i] * (1.05 + rng.nextDouble() * 0.5),
                    trz[i] * (1.0 + rng.nextDouble() * 0.45), (0.75 + rng.nextDouble() * 0.7) * fb.scale,
                    tang[i] + (rng.nextDouble() - 0.5) * 0.8,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
            }
            if (rng.nextDouble() < 0.55) {
                double sAng = rng.nextDouble() * Math.PI * 2.0;
                double dist = capRx * (0.62 + rng.nextDouble() * 0.46);
                double sx = capX + Math.cos(sAng) * dist;
                double sz = capZ + Math.sin(sAng) * dist;
                double sr = (0.9 + rng.nextDouble() * 1.25) * fb.scale;
                double sh = (ttop[i] - fb.baseTop) * (0.35 + rng.nextDouble() * 0.42);
                Cyl side = fb.cyl(sx, sz, sr, sr * (0.74 + rng.nextDouble() * 0.42), rng.nextDouble() * Math.PI,
                    fb.baseTop + Math.floor(sh + 1.0), 0.8 + rng.nextDouble() * 1.1);
                if (rng.nextDouble() < 0.45) {
                    double sTop = side.top - rng.nextDouble() * 0.5;
                    fb.disc(side.xAt(sTop), side.zAt(sTop), sTop, sr * (1.25 + rng.nextDouble() * 0.4),
                        sr * (1.15 + rng.nextDouble() * 0.35), (0.75 + rng.nextDouble() * 0.5) * fb.scale,
                        rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.04,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.04);
                }
            }
            if (rng.nextDouble() < 0.64) {
                double fr = 0.10 + rng.nextDouble() * 0.34;
                fb.cave(trunk.xAtFrac(fb.baseTop, fr), trunk.zAtFrac(fb.baseTop, fr),
                    trx[i], trz[i], ttop[i], fr, Math.min(0.72, fr + 0.16));
            }
            if (rng.nextDouble() < 0.34 && ttop[i] - fb.baseTop > 9.0 * fb.scale) {
                double fr = 0.44 + rng.nextDouble() * 0.24;
                double wy = fb.baseTop + (ttop[i] - fb.baseTop) * fr;
                fb.windowAt(trunk.xAt(wy), trunk.zAt(wy), trx[i], trz[i], tang[i], wy, rng.nextBoolean());
            }
        }
        if (n >= 2 && rng.nextDouble() < 0.42) {
            int a = rng.nextInt(n);
            int b = (a + 1 + rng.nextInt(n - 1)) % n;
            Cyl c0 = trunks[a];
            Cyl c1 = trunks[b];
            double f = 0.46 + rng.nextDouble() * 0.14;
            fb.archBig(c0.xAtFrac(fb.baseTop, f), c0.zAtFrac(fb.baseTop, f), ttop[a],
                c1.xAtFrac(fb.baseTop, f), c1.zAtFrac(fb.baseTop, f), ttop[b], 0.42, 0.58,
                (1.5 + rng.nextDouble() * 0.8) * fb.scale, (1.8 + rng.nextDouble() * 2.2) * fb.scale);
        }
        fb.climbSteps(trunks[0], rng, rng.nextDouble() * Math.PI * 2.0, 3 + rng.nextInt(2));
        int bites = 2 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(trunks[rng.nextInt(n)], rng, 0.9);
        }
        scatterFootBoulders(fb, rng, fb.cx, fb.cz, spread * 0.5 + 3.0 * fb.scale, 2 + rng.nextInt(3));
    }

    private void buildArchCluster(FormBuilder fb, Random rng) {
        int n = 3 + rng.nextInt(4);
        double spacing = (6.5 + rng.nextDouble() * 8.5) * fb.scale;
        double dirAng = rng.nextDouble() * Math.PI * 2.0;
        double dx = Math.cos(dirAng);
        double dz = Math.sin(dirAng);
        double px = -dz;
        double pz = dx;
        Cyl[] cols = new Cyl[n];
        double[] cx = new double[n];
        double[] cz = new double[n];
        double[] ctop = new double[n];
        double[] crx = new double[n];
        double[] crz = new double[n];
        double[] cang = new double[n];
        for (int i = 0; i < n; i++) {
            double u = (i - (n - 1) * 0.5) * spacing * (0.72 + rng.nextDouble() * 0.38);
            double v = (rng.nextDouble() * 2.0 - 1.0) * spacing * (0.45 + rng.nextDouble() * 0.55);
            double x = fb.cx + dx * u + px * v;
            double z = fb.cz + dz * u + pz * v;
            double r = (1.7 + rng.nextDouble() * 2.0) * fb.scale;
            double rz = r * (0.72 + rng.nextDouble() * 0.40);
            double ang = rng.nextDouble() * Math.PI;
            double top = fb.baseTop + Math.floor((8.0 + rng.nextDouble() * 15.0) * fb.scale);
            cx[i] = x; cz[i] = z; crx[i] = r; crz[i] = rz; cang[i] = ang; ctop[i] = top;
            if (rng.nextDouble() < 0.66) {
                fb.blob(x + (rng.nextDouble() - 0.5) * 2.0 * fb.scale, fb.baseH + 1.2 + rng.nextDouble() * 1.3,
                    z + (rng.nextDouble() - 0.5) * 2.0 * fb.scale, r * (1.3 + rng.nextDouble() * 0.4),
                    1.8 + rng.nextDouble() * 1.5, rz * (1.3 + rng.nextDouble() * 0.4), rng.nextDouble() * Math.PI);
            }
            cols[i] = fb.cyl(x, z, r, rz, ang, top, 0.9 + rng.nextDouble() * 1.8);
        }
        int plinths = 1 + rng.nextInt(3);
        for (int k = 0; k < plinths; k++) {
            fb.blob(fb.cx + (rng.nextDouble() * 2.0 - 1.0) * spacing * 0.7,
                fb.baseH + 1.2 + rng.nextDouble() * 1.5, fb.cz + (rng.nextDouble() * 2.0 - 1.0) * spacing * 0.7,
                (3.2 + rng.nextDouble() * 3.2) * fb.scale, 1.8 + rng.nextDouble() * 1.7,
                (2.4 + rng.nextDouble() * 2.8) * fb.scale, rng.nextDouble() * Math.PI);
        }
        int stubs = 1 + rng.nextInt(3);
        for (int s = 0; s < stubs; s++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = spacing * (0.5 + rng.nextDouble() * 0.75);
            double sx = fb.cx + Math.cos(ang) * dist;
            double sz = fb.cz + Math.sin(ang) * dist;
            double sr = (0.85 + rng.nextDouble() * 1.3) * fb.scale;
            double sh = (2.0 + rng.nextDouble() * 6.5) * fb.scale;
            fb.cyl(sx, sz, sr, sr * (0.7 + rng.nextDouble() * 0.5), rng.nextDouble() * Math.PI,
                fb.baseTop + Math.floor(sh + 1.0), 0.8 + rng.nextDouble() * 1.1);
        }
        int arches = 1 + rng.nextInt(3);
        for (int k = 0; k < arches; k++) {
            int a = rng.nextInt(n);
            int b = -1;
            double best = 1.0e9;
            for (int t = 0; t < 16; t++) {
                int cand = rng.nextInt(n);
                if (cand == a) continue;
                double d = Math.hypot(cx[cand] - cx[a], cz[cand] - cz[a]);
                double minD = (crx[a] + crz[a] + crx[cand] + crz[cand]) * 0.34;
                if (d > minD && d < spacing * 2.5) {
                    b = cand;
                    break;
                }
                if (d < best && d > minD) {
                    best = d;
                    b = cand;
                }
            }
            if (b < 0) b = (a + 1 + rng.nextInt(n - 1)) % n;
            double f = 0.48 + rng.nextDouble() * 0.18;
            fb.arch(cols[a].xAtFrac(fb.baseTop, f), cols[a].zAtFrac(fb.baseTop, f), crx[a], crz[a], cang[a], ctop[a],
                cols[b].xAtFrac(fb.baseTop, f), cols[b].zAtFrac(fb.baseTop, f), crx[b], crz[b], cang[b], ctop[b]);
        }
        int caps = 1 + rng.nextInt(2);
        for (int k = 0; k < caps; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double topBlock = ctop[i] - rng.nextDouble() * 0.8;
            double capR = Math.min(10.5 * fb.scale, crx[i] * (1.35 + rng.nextDouble() * 0.8));
            double capRz = Math.min(8.5 * fb.scale, crz[i] * (1.3 + rng.nextDouble() * 0.75));
            fb.disc(c.xAt(topBlock), c.zAt(topBlock), topBlock, capR, capRz,
                (0.95 + rng.nextDouble() * 0.95) * fb.scale, rng.nextDouble() * Math.PI,
                (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
            if (rng.nextDouble() < 0.45) {
                fb.capBite(c.xAt(topBlock), topBlock, c.zAt(topBlock), capR, capRz, rng, 1.0);
            }
        }
        int windows = 1 + rng.nextInt(2);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(n);
            double fr = 0.46 + rng.nextDouble() * 0.26;
            double wy = fb.baseTop + (ctop[i] - fb.baseTop) * fr;
            fb.windowAt(cols[i].xAt(wy), cols[i].zAt(wy), crx[i], crz[i], cang[i], wy, rng.nextBoolean());
        }
        int caves = 2 + rng.nextInt(3);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(n);
            double fr = 0.10 + rng.nextDouble() * 0.34;
            fb.cave(cols[i].xAtFrac(fb.baseTop, fr), cols[i].zAtFrac(fb.baseTop, fr),
                crx[i], crz[i], ctop[i], fr, Math.min(0.72, fr + 0.16));
        }
        fb.climbSteps(cols[rng.nextInt(n)], rng, rng.nextDouble() * Math.PI * 2.0, 3 + rng.nextInt(2));
        int bites = 2 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(n)], rng, 1.0);
        }
        scatterFootBoulders(fb, rng, fb.cx, fb.cz, spacing * 0.8 + 3.0 * fb.scale, 2 + rng.nextInt(3));
    }

    private void buildTotemFin(FormBuilder fb, Random rng) {
        int fins = 1 + rng.nextInt(3);
        List<Cyl> cols = new ArrayList<>();
        double spread = (5.0 + rng.nextDouble() * 5.5) * fb.scale;
        for (int i = 0; i < fins; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? rng.nextDouble() * 1.8 * fb.scale
                : spread * (0.35 + rng.nextDouble() * 0.75);
            double x = fb.cx + Math.cos(ang) * dist;
            double z = fb.cz + Math.sin(ang) * dist;
            double rx = (2.2 + rng.nextDouble() * 2.0) * fb.scale;
            double rz = rx * (0.38 + rng.nextDouble() * 0.36);
            double angle = rng.nextDouble() * Math.PI;
            double hScale = i == 0 ? 1.0 : 0.48 + rng.nextDouble() * 0.50;
            double top = fb.baseTop + Math.floor((11.0 + rng.nextDouble() * 16.0) * fb.scale * hScale + 2.0);
            if (rng.nextDouble() < 0.72) {
                fb.blob(x + (rng.nextDouble() - 0.5) * 1.8, fb.baseH + 1.2 + rng.nextDouble() * 1.3,
                    z + (rng.nextDouble() - 0.5) * 1.8, rx * (1.25 + rng.nextDouble() * 0.35),
                    1.7 + rng.nextDouble() * 1.5, rz * (1.45 + rng.nextDouble() * 0.45), rng.nextDouble() * Math.PI);
            }
            Cyl main = fb.cyl(x, z, rx, rz, angle, top, 0.9 + rng.nextDouble() * 1.8);
            cols.add(main);
            if (rng.nextDouble() < 0.55) {
                double fr = 0.45 + rng.nextDouble() * 0.30;
                double wy = fb.baseTop + (top - fb.baseTop) * fr;
                fb.windowAt(main.xAt(wy), main.zAt(wy), rx, rz, angle, wy, rng.nextDouble() < 0.74);
            }
            if (rng.nextDouble() < 0.40) {
                fb.cave(main.xAtFrac(fb.baseTop, 0.12), main.zAtFrac(fb.baseTop, 0.12), rx, rz, top, 0.06, 0.30,
                    0.85 + rng.nextDouble() * 0.4);
            }
            if (rng.nextDouble() < 0.52) {
                double capY = top - rng.nextDouble() * 1.0;
                double cr = Math.min(8.5 * fb.scale, rx * (1.25 + rng.nextDouble() * 0.62));
                double crz = Math.min(7.0 * fb.scale, rz * (1.6 + rng.nextDouble() * 0.85));
                fb.disc(main.xAt(capY), main.zAt(capY), capY, cr, crz,
                    (0.9 + rng.nextDouble() * 0.85) * fb.scale, angle + (rng.nextDouble() - 0.5) * 0.7,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.045, (rng.nextDouble() * 2.0 - 1.0) * 0.045);
                if (rng.nextDouble() < 0.4) {
                    fb.capBite(main.xAt(capY), capY, main.zAt(capY), cr, crz, rng, 1.0);
                }
            }
            if (i > 0 && rng.nextDouble() < 0.34) {
                Cyl base = cols.get(0);
                double f = 0.42 + rng.nextDouble() * 0.18;
                fb.arch(base.xAtFrac(fb.baseTop, f), base.zAtFrac(fb.baseTop, f), base.rx, base.rz, angle, base.top,
                    main.xAtFrac(fb.baseTop, f), main.zAtFrac(fb.baseTop, f), rx, rz, angle, top);
            }
            int finlets = rng.nextInt(3);
            for (int f = 0; f < finlets; f++) {
                double a = rng.nextDouble() * Math.PI * 2.0;
                double d = rx * (1.4 + rng.nextDouble() * 1.2);
                double sx = main.xAtFrac(fb.baseTop, 0.2) + Math.cos(a) * d;
                double sz = main.zAtFrac(fb.baseTop, 0.2) + Math.sin(a) * d;
                double sr = (0.75 + rng.nextDouble() * 1.0) * fb.scale;
                double sh = (2.0 + rng.nextDouble() * 7.0) * fb.scale * hScale;
                fb.cyl(sx, sz, sr, sr * (0.55 + rng.nextDouble() * 0.55), rng.nextDouble() * Math.PI,
                    fb.baseTop + Math.floor(sh + 1.0), 0.8 + rng.nextDouble() * 1.2);
            }
        }
        int bites = 1 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols.get(rng.nextInt(cols.size())), rng, 0.95);
        }
        if (rng.nextDouble() < 0.55) {
            Cyl c = cols.get(0);
            double y2 = fb.baseTop + (c.top - fb.baseTop) * (0.24 + rng.nextDouble() * 0.22);
            fb.cut(c.xAt(y2) + (rng.nextDouble() * 2.0 - 1.0) * c.rx * 0.25, y2,
                c.zAt(y2) + (rng.nextDouble() * 2.0 - 1.0) * c.rx * 0.25,
                c.rx * (0.35 + rng.nextDouble() * 0.2), 1.4 + rng.nextDouble() * 1.3,
                c.rz * 2.0 + 1.2, rng.nextDouble() * Math.PI);
        }
        fb.climbSteps(cols.get(0), rng, rng.nextDouble() * Math.PI * 2.0, 3 + rng.nextInt(2));
        scatterFootBoulders(fb, rng, fb.cx, fb.cz, spread * 0.6 + 2.5 * fb.scale, 1 + rng.nextInt(3));
    }

    // ---------------------------------------------------------------------------------------------
    // Rare large massifs (same primitive/smooth-union system, grand scale)
    // ---------------------------------------------------------------------------------------------

    /** Type 4: two or three massive pillars bridged by thick organic arches, giant table caps and oval windows. */
    private void buildColossalArch(FormBuilder fb, Random rng) {
        int mains = 2 + rng.nextInt(3);
        double dirAng = rng.nextDouble() * Math.PI * 2.0;
        double dx = Math.cos(dirAng);
        double dz = Math.sin(dirAng);
        double px = -dz;
        double pz = dx;
        double spacing = (17.0 + rng.nextDouble() * 11.0) * fb.scale;
        double bow = (rng.nextDouble() * 2.0 - 1.0) * 5.0 * fb.scale;
        Cyl[] mainCols = new Cyl[mains];
        double[] mainTop = new double[mains];
        double[] mainRx = new double[mains];
        double[] mainRz = new double[mains];
        double[] mainAng = new double[mains];
        double[] mainX = new double[mains];
        double[] mainZ = new double[mains];
        for (int i = 0; i < mains; i++) {
            double t = mains == 1 ? 0.5 : i / (double) (mains - 1);
            double u = (i - (mains - 1) * 0.5) * spacing * (0.88 + rng.nextDouble() * 0.24);
            double v = bow * 4.0 * t * (1.0 - t) + (rng.nextDouble() * 2.0 - 1.0) * 4.0 * fb.scale;
            double x = fb.cx + dx * u + px * v;
            double z = fb.cz + dz * u + pz * v;
            double r = (4.0 + rng.nextDouble() * 2.6) * fb.scale;
            double rz = r * (0.78 + rng.nextDouble() * 0.34);
            double a = rng.nextDouble() * Math.PI;
            double top = fb.baseTop + Math.floor((36.0 + rng.nextDouble() * 14.0) * fb.scale);
            mainX[i] = x; mainZ[i] = z; mainRx[i] = r; mainRz[i] = rz; mainAng[i] = a; mainTop[i] = top;
            fb.blob(x, fb.baseH + 2.0 + rng.nextDouble() * 1.4, z, r * (1.35 + rng.nextDouble() * 0.28),
                2.5 + rng.nextDouble() * 1.8, rz * (1.35 + rng.nextDouble() * 0.28), rng.nextDouble() * Math.PI);
            mainCols[i] = fb.cyl(x, z, r, rz, a, top, 1.1 + rng.nextDouble() * 1.8);
        }
        int plinths = 2 + rng.nextInt(3);
        for (int j = 0; j < plinths; j++) {
            double ox = (rng.nextDouble() * 2.0 - 1.0) * spacing * mains * 0.45;
            double oz = (rng.nextDouble() * 2.0 - 1.0) * spacing * mains * 0.45;
            double orx = (4.5 + rng.nextDouble() * 5.5) * fb.scale;
            fb.blob(fb.cx + ox, fb.baseH + 1.8 + rng.nextDouble() * 1.8, fb.cz + oz, orx,
                2.2 + rng.nextDouble() * 2.2, orx * (0.62 + rng.nextDouble() * 0.42), rng.nextDouble() * Math.PI);
        }
        List<Cyl> all = new ArrayList<>();
        List<Double> allTop = new ArrayList<>();
        for (int i = 0; i < mains; i++) {
            all.add(mainCols[i]);
            allTop.add(mainTop[i]);
        }
        int sats = 3 + rng.nextInt(4);
        for (int s = 0; s < sats; s++) {
            Cyl anchor = mainCols[rng.nextInt(mains)];
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = (2.5 + rng.nextDouble() * 11.0) * fb.scale;
            double sx = anchor.xAtFrac(fb.baseTop, 0.2) + Math.cos(a) * (anchor.rx + d);
            double sz = anchor.zAtFrac(fb.baseTop, 0.2) + Math.sin(a) * (anchor.rz + d);
            double sr = (1.7 + rng.nextDouble() * 2.1) * fb.scale;
            double srz = sr * (0.72 + rng.nextDouble() * 0.4);
            double sTop = fb.baseTop + Math.floor((8.0 + rng.nextDouble() * 22.0) * fb.scale);
            if (rng.nextDouble() < 0.55) {
                fb.blob(sx, fb.baseH + 1.6 + rng.nextDouble() * 1.2, sz, sr * 1.5, 1.9 + rng.nextDouble() * 1.5,
                    srz * 1.5, rng.nextDouble() * Math.PI);
            }
            Cyl sat = fb.cyl(sx, sz, sr, srz, rng.nextDouble() * Math.PI, sTop, 0.9 + rng.nextDouble() * 1.5);
            all.add(sat);
            allTop.add(sTop);
            if (rng.nextDouble() < 0.35) {
                double cy = sTop - rng.nextDouble() * 0.8;
                fb.disc(sat.xAt(cy), sat.zAt(cy), cy, sr * (1.3 + rng.nextDouble() * 0.5),
                    srz * (1.3 + rng.nextDouble() * 0.45), (0.9 + rng.nextDouble() * 0.8) * fb.scale,
                    rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.04,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.04);
            }
        }
        int arches = 2 + rng.nextInt(3);
        for (int k = 0; k < arches; k++) {
            int count = all.size();
            int a = rng.nextInt(count);
            int b = -1;
            double best = 1.0e9;
            for (int t = 0; t < 20; t++) {
                int cand = rng.nextInt(count);
                if (cand == a) continue;
                Cyl ca = all.get(a);
                Cyl cb = all.get(cand);
                double ya = fb.baseTop + (ca.top - fb.baseTop) * 0.5;
                double yb = fb.baseTop + (cb.top - fb.baseTop) * 0.5;
                double d = Math.hypot(ca.xAt(ya) - cb.xAt(yb), ca.zAt(ya) - cb.zAt(yb));
                double minD = (ca.rx + ca.rz + cb.rx + cb.rz) * 0.30;
                if (d > minD && d < spacing * 2.4) {
                    b = cand;
                    break;
                }
                if (d > minD && d < best) {
                    best = d;
                    b = cand;
                }
            }
            if (b < 0) b = (a + 1 + rng.nextInt(count - 1)) % count;
            Cyl ca = all.get(a);
            Cyl cb = all.get(b);
            double f = 0.34 + rng.nextDouble() * 0.30;
            double tube = (1.9 + rng.nextDouble() * 1.1) * fb.scale;
            double up = (2.5 + rng.nextDouble() * 3.5) * fb.scale;
            fb.archBig(ca.xAtFrac(fb.baseTop, f), ca.zAtFrac(fb.baseTop, f), allTop.get(a),
                cb.xAtFrac(fb.baseTop, f), cb.zAtFrac(fb.baseTop, f), allTop.get(b), f - 0.05, f + 0.12, tube, up);
        }
        int caps = 0;
        int capCount = Math.max(2, mains - 1 + rng.nextInt(2));
        for (int k = 0; k < mains && caps < capCount; k++) {
            if (k > 0 && rng.nextDouble() < 0.25) continue;
            Cyl c = mainCols[k];
            double top = mainTop[k] - rng.nextDouble() * 1.4;
            double capR = Math.min(19.0, mainRx[k] * (1.55 + rng.nextDouble() * 0.58));
            double capRz = capR * (0.72 + rng.nextDouble() * 0.22);
            double offA = rng.nextDouble() * Math.PI * 2.0;
            double offD = capR * (0.04 + rng.nextDouble() * 0.14);
            double cx = c.xAt(top) + Math.cos(offA) * offD;
            double cz = c.zAt(top) + Math.sin(offA) * offD;
            double thick = (1.8 + rng.nextDouble() * 1.2) * fb.scale;
            fb.disc(cx, cz, top, capR, capRz, thick, mainAng[k] + (rng.nextDouble() - 0.5) * 0.8,
                (rng.nextDouble() * 2.0 - 1.0) * 0.036, (rng.nextDouble() * 2.0 - 1.0) * 0.036);
            caps++;
            if (rng.nextDouble() < 0.55) fb.capBite(cx, top, cz, capR, capRz, rng, 1.25);
            if (rng.nextDouble() < 0.48 && top - 4.0 * fb.scale > fb.baseTop) {
                double shelfTop = top - (5.0 + rng.nextDouble() * 7.0) * fb.scale;
                fb.disc(c.xAt(shelfTop), c.zAt(shelfTop), shelfTop, capR * (0.60 + rng.nextDouble() * 0.22),
                    capRz * (0.60 + rng.nextDouble() * 0.22), thick * (0.70 + rng.nextDouble() * 0.25),
                    mainAng[k] + (rng.nextDouble() - 0.5) * 0.9,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.036, (rng.nextDouble() * 2.0 - 1.0) * 0.036);
            }
        }
        int shelves = 2 + rng.nextInt(3);
        for (int k = 0; k < shelves; k++) {
            int i = rng.nextInt(all.size());
            Cyl c = all.get(i);
            double top = allTop.get(i);
            double fr = 0.26 + rng.nextDouble() * 0.42;
            double sy = fb.baseTop + (top - fb.baseTop) * fr;
            double rad = Math.min(11.0, Math.max(c.rx, c.rz) * (1.25 + rng.nextDouble() * 0.6));
            fb.disc(c.xAt(sy), c.zAt(sy), sy, rad, rad * (0.68 + rng.nextDouble() * 0.26),
                (0.9 + rng.nextDouble() * 0.8) * fb.scale, rng.nextDouble() * Math.PI,
                (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
        }
        int windows = 2 + rng.nextInt(3);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(all.size());
            Cyl c = all.get(i);
            double top = allTop.get(i);
            double fr = 0.38 + rng.nextDouble() * 0.34;
            double wy = fb.baseTop + (top - fb.baseTop) * fr;
            fb.windowAt(c.xAt(wy), c.zAt(wy), c.rx, c.rz, rng.nextDouble() * Math.PI, wy, rng.nextBoolean());
        }
        int caves = 4 + rng.nextInt(4);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(all.size());
            Cyl c = all.get(i);
            double top = allTop.get(i);
            double fr = 0.08 + rng.nextDouble() * 0.42;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), c.rx, c.rz, top, fr,
                Math.min(0.74, fr + 0.16), 1.25 + rng.nextDouble() * 0.45);
        }
        fb.climbSteps(mainCols[0], rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(2));
        if (rng.nextBoolean()) {
            fb.climbSteps(mainCols[rng.nextInt(mains)], rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(2));
        }
        int bites = 5 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            int i = rng.nextInt(all.size());
            fb.randomBite(all.get(i), rng, 1.15);
        }
        for (int i = 0; i < mains; i++) {
            scatterFootBoulders(fb, rng, mainX[i], mainZ[i], mainRx[i], 1 + rng.nextInt(2));
        }
    }

    /** Type 5: cluster of thick trunks carrying enormous tilted mushroom tables/shelves. */
    private void buildGiantMesa(FormBuilder fb, Random rng) {
        int n = 3 + rng.nextInt(4);
        double dirAng = rng.nextDouble() * Math.PI * 2.0;
        double dx = Math.cos(dirAng);
        double dz = Math.sin(dirAng);
        double spread = (13.0 + rng.nextDouble() * 15.0) * fb.scale;
        Cyl[] trunks = new Cyl[n];
        double[] tops = new double[n];
        double[] rxs = new double[n];
        double[] rzs = new double[n];
        double[] angs = new double[n];
        double[] xs = new double[n];
        double[] zs = new double[n];
        for (int i = 0; i < n; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? rng.nextDouble() * 3.5 * fb.scale
                : spread * (0.24 + 0.76 * Math.pow(rng.nextDouble(), 0.80));
            double x = fb.cx + Math.cos(ang) * dist;
            double z = fb.cz + Math.sin(ang) * dist;
            double r = (3.2 + rng.nextDouble() * 2.6) * fb.scale;
            double rz = r * (0.76 + rng.nextDouble() * 0.34);
            double a = rng.nextDouble() * Math.PI;
            double top = fb.baseTop + Math.floor((27.0 + rng.nextDouble() * 23.0) * fb.scale);
            xs[i] = x; zs[i] = z; rxs[i] = r; rzs[i] = rz; angs[i] = a; tops[i] = top;
            fb.blob(x + (rng.nextDouble() - 0.5) * 2.5 * fb.scale, fb.baseH + 1.8 + rng.nextDouble() * 1.6,
                z + (rng.nextDouble() - 0.5) * 2.5 * fb.scale, r * (1.30 + rng.nextDouble() * 0.25),
                2.3 + rng.nextDouble() * 1.8, rz * (1.30 + rng.nextDouble() * 0.25), rng.nextDouble() * Math.PI);
            trunks[i] = fb.cyl(x, z, r, rz, a, top, 1.0 + rng.nextDouble() * 1.8);
        }
        int plinths = 2 + rng.nextInt(3);
        for (int j = 0; j < plinths; j++) {
            double ox = (rng.nextDouble() * 2.0 - 1.0) * spread * 0.7;
            double oz = (rng.nextDouble() * 2.0 - 1.0) * spread * 0.7;
            fb.blob(fb.cx + ox, fb.baseH + 1.6 + rng.nextDouble() * 1.7, fb.cz + oz,
                (4.0 + rng.nextDouble() * 4.5) * fb.scale, 2.0 + rng.nextDouble() * 2.0,
                (3.0 + rng.nextDouble() * 3.8) * fb.scale, rng.nextDouble() * Math.PI);
        }
        int sats = 2 + rng.nextInt(4);
        for (int s = 0; s < sats; s++) {
            Cyl anchor = trunks[rng.nextInt(n)];
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = anchor.rx + (1.0 + rng.nextDouble() * 7.0) * fb.scale;
            double sx = anchor.xAtFrac(fb.baseTop, 0.15) + Math.cos(a) * d;
            double sz = anchor.zAtFrac(fb.baseTop, 0.15) + Math.sin(a) * d;
            double sr = (1.6 + rng.nextDouble() * 2.0) * fb.scale;
            double sh = (7.0 + rng.nextDouble() * 20.0) * fb.scale;
            fb.cyl(sx, sz, sr, sr * (0.72 + rng.nextDouble() * 0.4), rng.nextDouble() * Math.PI,
                fb.baseTop + Math.floor(sh + 1.0), 0.9 + rng.nextDouble() * 1.3);
        }
        for (int i = 0; i < n; i++) {
            Cyl trunk = trunks[i];
            double capR = Math.min(19.0, rxs[i] * (1.70 + rng.nextDouble() * 0.80));
            double capRz = capR * (0.72 + rng.nextDouble() * 0.22);
            double topBlock = tops[i] - rng.nextDouble() * 1.0;
            double offA = rng.nextDouble() * Math.PI * 2.0;
            double offD = capR * (0.04 + rng.nextDouble() * 0.13);
            double cx = trunk.xAt(topBlock) + Math.cos(offA) * offD;
            double cz = trunk.zAt(topBlock) + Math.sin(offA) * offD;
            double thick = (1.6 + rng.nextDouble() * 1.3) * fb.scale;
            double capAngle = angs[i] + (rng.nextDouble() - 0.6) * 0.8;
            fb.disc(cx, cz, topBlock, capR, capRz, thick, capAngle,
                (rng.nextDouble() * 2.0 - 1.0) * 0.045, (rng.nextDouble() * 2.0 - 1.0) * 0.045);
            if (rng.nextDouble() < 0.52) fb.capBite(cx, topBlock, cz, capR, capRz, rng, 1.2);
            if (rng.nextDouble() < 0.55) {
                double shelfTop = topBlock - (4.5 + rng.nextDouble() * 8.5) * fb.scale;
                if (shelfTop > fb.baseTop + 2.0) {
                    double sOffA = rng.nextDouble() * Math.PI * 2.0;
                    double sOffD = capR * (0.08 + rng.nextDouble() * 0.22);
                    fb.disc(trunk.xAt(shelfTop) + Math.cos(sOffA) * sOffD,
                        trunk.zAt(shelfTop) + Math.sin(sOffA) * sOffD, shelfTop,
                        capR * (0.58 + rng.nextDouble() * 0.24), capRz * (0.58 + rng.nextDouble() * 0.24),
                        thick * (0.66 + rng.nextDouble() * 0.30), capAngle + (rng.nextDouble() - 0.5) * 0.9,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.045, (rng.nextDouble() * 2.0 - 1.0) * 0.045);
                }
            }
            if (rng.nextDouble() < 0.38) {
                double fr = 0.25 + rng.nextDouble() * 0.28;
                double sy = fb.baseTop + (tops[i] - fb.baseTop) * fr;
                fb.disc(trunk.xAt(sy), trunk.zAt(sy), sy, rxs[i] * (1.05 + rng.nextDouble() * 0.35),
                    rzs[i] * (1.0 + rng.nextDouble() * 0.35), (0.85 + rng.nextDouble() * 0.75) * fb.scale,
                    angs[i] + (rng.nextDouble() - 0.5) * 0.8,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
            }
            if (rng.nextDouble() < 0.50) {
                double fr = 0.34 + rng.nextDouble() * 0.36;
                double wy = fb.baseTop + (tops[i] - fb.baseTop) * fr;
                fb.windowAt(trunk.xAt(wy), trunk.zAt(wy), rxs[i], rzs[i], angs[i], wy, rng.nextBoolean());
            }
            if (rng.nextDouble() < 0.66) {
                double fr = 0.10 + rng.nextDouble() * 0.34;
                fb.cave(trunk.xAtFrac(fb.baseTop, fr), trunk.zAtFrac(fb.baseTop, fr), rxs[i], rzs[i], tops[i], fr,
                    Math.min(0.74, fr + 0.16), 1.2 + rng.nextDouble() * 0.45);
            }
        }
        int bridges = 1 + rng.nextInt(2);
        for (int k = 0; k < bridges; k++) {
            int a = rng.nextInt(n);
            int b = -1;
            double best = 1.0e9;
            for (int t = 0; t < 18; t++) {
                int cand = rng.nextInt(n);
                if (cand == a) continue;
                double d = Math.hypot(xs[cand] - xs[a], zs[cand] - zs[a]);
                if (d < spread * 2.6 && d > (rxs[a] + rzs[a] + rxs[cand] + rzs[cand]) * 0.3) {
                    b = cand;
                    break;
                }
                if (d < best) {
                    best = d;
                    b = cand;
                }
            }
            if (b < 0) b = (a + 1 + rng.nextInt(n - 1)) % n;
            Cyl c0 = trunks[a];
            Cyl c1 = trunks[b];
            double f = 0.42 + rng.nextDouble() * 0.18;
            fb.archBig(c0.xAtFrac(fb.baseTop, f), c0.zAtFrac(fb.baseTop, f), tops[a],
                c1.xAtFrac(fb.baseTop, f), c1.zAtFrac(fb.baseTop, f), tops[b], f - 0.05, f + 0.12,
                (1.9 + rng.nextDouble() * 1.0) * fb.scale, (2.2 + rng.nextDouble() * 3.0) * fb.scale);
        }
        fb.climbSteps(trunks[0], rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(2));
        if (rng.nextBoolean()) {
            fb.climbSteps(trunks[rng.nextInt(n)], rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(2));
        }
        int bites = 4 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(trunks[rng.nextInt(n)], rng, 1.1);
        }
        for (int i = 0; i < n; i++) {
            if (rng.nextDouble() < 0.55) {
                scatterFootBoulders(fb, rng, xs[i], zs[i], rxs[i], 1 + rng.nextInt(2));
            }
        }
    }

    /** Type 6: one colossal tower with stacked oval windows plus satellite columns and arches. */
    private void buildRockTower(FormBuilder fb, Random rng) {
        double rx = (5.4 + rng.nextDouble() * 3.0) * fb.scale;
        double rz = rx * (0.78 + rng.nextDouble() * 0.25);
        double angle = rng.nextDouble() * Math.PI;
        double top = fb.baseTop + Math.floor((42.0 + rng.nextDouble() * 18.0) * fb.scale);
        fb.blob(fb.cx, fb.baseH + 2.2 + rng.nextDouble() * 1.4, fb.cz, rx * (1.30 + rng.nextDouble() * 0.25),
            2.8 + rng.nextDouble() * 1.8, rz * (1.30 + rng.nextDouble() * 0.25), rng.nextDouble() * Math.PI);
        Cyl tower = fb.cyl(fb.cx, fb.cz, rx, rz, angle, top, 1.4 + rng.nextDouble() * 1.6);
        List<Cyl> cols = new ArrayList<>();
        List<Double> tops = new ArrayList<>();
        cols.add(tower);
        tops.add(top);
        if (rng.nextDouble() < 0.62) {
            double ta = rng.nextDouble() * Math.PI * 2.0;
            double tr = (4.3 + rng.nextDouble() * 2.4) * fb.scale;
            double trz = tr * (0.78 + rng.nextDouble() * 0.25);
            double td = (rx + rz) * (0.48 + rng.nextDouble() * 0.22);
            double tx = fb.cx + Math.cos(ta) * td;
            double tz = fb.cz + Math.sin(ta) * td;
            double tTop = fb.baseTop + Math.floor((30.0 + rng.nextDouble() * 24.0) * fb.scale);
            fb.blob(tx, fb.baseH + 2.0 + rng.nextDouble() * 1.3, tz, tr * 1.35, 2.5 + rng.nextDouble() * 1.7,
                trz * 1.35, rng.nextDouble() * Math.PI);
            Cyl twin = fb.cyl(tx, tz, tr, trz, rng.nextDouble() * Math.PI, tTop, 1.2 + rng.nextDouble() * 1.5);
            cols.add(twin);
            tops.add(tTop);
        }
        int sats = 3 + rng.nextInt(4);
        for (int s = 0; s < sats; s++) {
            Cyl anchor = cols.get(rng.nextInt(cols.size()));
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = anchor.rx + (1.5 + rng.nextDouble() * 9.0) * fb.scale;
            double sx = anchor.xAtFrac(fb.baseTop, 0.15) + Math.cos(a) * d;
            double sz = anchor.zAtFrac(fb.baseTop, 0.15) + Math.sin(a) * d;
            double sr = (1.7 + rng.nextDouble() * 2.1) * fb.scale;
            double sTop = fb.baseTop + Math.floor((9.0 + rng.nextDouble() * 22.0) * fb.scale);
            if (rng.nextDouble() < 0.5) {
                fb.blob(sx, fb.baseH + 1.5 + rng.nextDouble() * 1.2, sz, sr * 1.45, 1.7 + rng.nextDouble() * 1.4,
                    sr * 1.3, rng.nextDouble() * Math.PI);
            }
            Cyl sat = fb.cyl(sx, sz, sr, sr * (0.72 + rng.nextDouble() * 0.36), rng.nextDouble() * Math.PI,
                sTop, 0.9 + rng.nextDouble() * 1.5);
            cols.add(sat);
            tops.add(sTop);
        }
        int baseBlobs = 1 + rng.nextInt(3);
        for (int b = 0; b < baseBlobs; b++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = (3.0 + rng.nextDouble() * 6.0) * fb.scale;
            double bx = fb.cx + Math.cos(a) * d;
            double bz = fb.cz + Math.sin(a) * d;
            double br = (2.0 + rng.nextDouble() * 2.6) * fb.scale;
            fb.blob(bx, fb.baseH + 1.3 + rng.nextDouble() * 1.4, bz, br, 1.4 + rng.nextDouble() * 1.4,
                br * (0.65 + rng.nextDouble() * 0.4), rng.nextDouble() * Math.PI);
        }
        int arches = 1 + rng.nextInt(3);
        for (int k = 0; k < arches; k++) {
            int count = cols.size();
            int a = rng.nextInt(count);
            int b = -1;
            double best = 1.0e9;
            for (int t = 0; t < 20; t++) {
                int cand = rng.nextInt(count);
                if (cand == a) continue;
                Cyl ca = cols.get(a);
                Cyl cb = cols.get(cand);
                double ya = fb.baseTop + (ca.top - fb.baseTop) * 0.5;
                double yb = fb.baseTop + (cb.top - fb.baseTop) * 0.5;
                double d = Math.hypot(ca.xAt(ya) - cb.xAt(yb), ca.zAt(ya) - cb.zAt(yb));
                double minD = (ca.rx + ca.rz + cb.rx + cb.rz) * 0.28;
                if (d > minD && d < 30.0 * fb.scale) {
                    b = cand;
                    break;
                }
                if (d > minD && d < best) {
                    best = d;
                    b = cand;
                }
            }
            if (b < 0) b = (a + 1 + rng.nextInt(count - 1)) % count;
            Cyl ca = cols.get(a);
            Cyl cb = cols.get(b);
            double f = 0.34 + rng.nextDouble() * 0.32;
            fb.archBig(ca.xAtFrac(fb.baseTop, f), ca.zAtFrac(fb.baseTop, f), tops.get(a),
                cb.xAtFrac(fb.baseTop, f), cb.zAtFrac(fb.baseTop, f), tops.get(b), f - 0.05, f + 0.12,
                (1.8 + rng.nextDouble() * 0.9) * fb.scale, (2.2 + rng.nextDouble() * 3.2) * fb.scale);
        }
        for (int i = 0; i < cols.size(); i++) {
            Cyl c = cols.get(i);
            double topY = tops.get(i);
            if (rng.nextDouble() < 0.62) {
                double capR = Math.min(17.5, Math.max(c.rx, c.rz) * (1.35 + rng.nextDouble() * 0.50));
                double capY = topY - rng.nextDouble() * 1.0;
                double capAng = rng.nextDouble() * Math.PI;
                fb.disc(c.xAt(capY), c.zAt(capY), capY, capR, capR * (0.72 + rng.nextDouble() * 0.22),
                    (1.3 + rng.nextDouble() * 1.0) * fb.scale, capAng,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
                if (rng.nextDouble() < 0.45) {
                    fb.capBite(c.xAt(capY), capY, c.zAt(capY), capR, capR * 0.85, rng, 1.1);
                }
            }
            if (rng.nextDouble() < 0.42) {
                double shelfY = topY - (6.0 + rng.nextDouble() * 10.0) * fb.scale;
                if (shelfY > fb.baseTop + 3.0) {
                    double sr = Math.min(12.5, Math.max(c.rx, c.rz) * (1.1 + rng.nextDouble() * 0.45));
                    fb.disc(c.xAt(shelfY), c.zAt(shelfY), shelfY, sr, sr * (0.68 + rng.nextDouble() * 0.24),
                        (1.0 + rng.nextDouble() * 0.8) * fb.scale, rng.nextDouble() * Math.PI,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
                }
            }
        }
        int windows = 2 + rng.nextInt(3);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(cols.size());
            Cyl c = cols.get(i);
            double fr = 0.28 + rng.nextDouble() * 0.46;
            double wy = fb.baseTop + (tops.get(i) - fb.baseTop) * fr;
            fb.windowAt(c.xAt(wy), c.zAt(wy), c.rx, c.rz, rng.nextDouble() * Math.PI, wy, rng.nextBoolean());
        }
        int caves = 4 + rng.nextInt(4);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(cols.size());
            Cyl c = cols.get(i);
            double fr = 0.08 + rng.nextDouble() * 0.44;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), c.rx, c.rz, tops.get(i), fr,
                Math.min(0.74, fr + 0.16), 1.2 + rng.nextDouble() * 0.5);
        }
        fb.climbSteps(cols.get(0), rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(3));
        if (rng.nextBoolean()) {
            fb.climbSteps(cols.get(rng.nextInt(cols.size())), rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(2));
        }
        int bites = 4 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols.get(rng.nextInt(cols.size())), rng, 1.15);
        }
        scatterFootBoulders(fb, rng, fb.cx, fb.cz, rx + 5.0 * fb.scale, 2 + rng.nextInt(3));
    }

    /** A few small rounded foot boulders hugging a big formation base. */
    private void scatterFootBoulders(FormBuilder fb, Random rng, double cx, double cz, double radius, int count) {
        for (int i = 0; i < count; i++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = radius * (1.18 + rng.nextDouble() * 0.38);
            double bx = cx + Math.cos(a) * d;
            double bz = cz + Math.sin(a) * d;
            double br = (1.0 + rng.nextDouble() * 0.9) * fb.scale;
            double bh = 1.0 + rng.nextDouble() * 1.5;
            fb.cyl(bx, bz, br, br * (0.78 + rng.nextDouble() * 0.35), rng.nextDouble() * Math.PI,
                fb.baseTop + bh, 1.1 + rng.nextDouble() * 0.8);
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
                // Tilted elliptical cylinder: horizontal cross-section shifts linearly with y (tilt per block).
                double ut = p.tx * p.cos + p.tz * p.sin;
                double vt = -p.tx * p.sin + p.tz * p.cos;
                double sTop = p.c - p.cy;
                double uTop = u - ut * sTop;
                double vTop = v - vt * sTop;
                double qTop = Math.sqrt((uTop / p.a) * (uTop / p.a) + (vTop / p.b) * (vTop / p.b));
                if (qTop > 2.6) {
                    continue;
                }
                double theta = Math.atan2(vTop / p.b, uTop / p.a);
                double lobe = 1.0 + 0.13 * Math.sin(3.0 * theta + p.phase)
                    + 0.075 * Math.sin(5.0 * theta + p.phase2)
                    + 0.075 * this.noise.noise2(wx * 0.10 + p.phase2, wz * 0.10 - p.phase);
                double lobeC = clamp(lobe, 0.62, 1.35);
                double a2 = p.a * p.a;
                double b2 = p.b * p.b;
                double A = (ut * ut) / a2 + (vt * vt) / b2;
                double B = -2.0 * ((u * ut) / a2 + (v * vt) / b2);
                double C0 = (u * u) / a2 + (v * v) / b2 - lobeC * lobeC;
                double yLo;
                double yHi;
                if (A < 1.0e-9) {
                    if (C0 > 0.0) {
                        continue;
                    }
                    yLo = p.cy - 1.0e9;
                    yHi = p.cy + 1.0e9;
                } else {
                    double disc = B * B - 4.0 * A * C0;
                    if (disc < 0.0) {
                        continue;
                    }
                    double sq = Math.sqrt(disc);
                    yLo = p.cy + (-B - sq) / (2.0 * A);
                    yHi = p.cy + (-B + sq) / (2.0 * A);
                }
                if (yHi < minSolid) {
                    continue;
                }
                double topN = 1.0 * this.noise.noise2(wx * 0.13 + p.phase2, wz * 0.13 + p.phase)
                    + 0.45 * this.noise.noise2(wx * 0.29 - p.phase, wz * 0.29 + p.phase2);
                double qqTop = Math.min(1.0, qTop / lobeC);
                double drop = p.round * qqTop * qqTop * qqTop;
                hi = (int) Math.floor(p.c + 0.5 + topN - drop);
                int hiCyl = (int) Math.floor(yHi - 0.5 + 1.0e-6);
                int loCyl = (int) Math.ceil(yLo - 0.5 - 1.0e-6);
                if (hiCyl < hi) {
                    hi = hiCyl;
                }
                lo = Math.max(minSolid, loCyl);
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
                double cy = p.cy + 0.35 * this.noise.noise2(wx * 0.12 + p.phase, wz * 0.12 + p.phase2)
                    + dx * p.tx + dz * p.tz;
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
        double dropStart = sp.moundR * 0.86;
        double dropEnd = dropStart + 2.0;
        boolean topChannel = groove && along <= dropStart;
        boolean dropSlot = groove && along > dropStart && along <= dropEnd;
        boolean rib = perpBase > perpLimit && perpBase <= 2.5
            && along >= sp.moundR * 0.28 && along <= dropEnd;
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
            int rimTop = sp.topY + (int) Math.floor(0.75 * (0.5 + 0.5 * this.noise.noise2(
                x * 0.15 + sp.phase1, z * 0.15 + sp.phase2)));
            lows = new int[]{groundTop + 1};
            highs = new int[]{rimTop};
        } else if (inPoolFoot && poolS < 1.0) {
            // The plunge pool is carved into the foot of the knoll where they touch; keep the pool water open.
            lows = new int[0];
            highs = new int[0];
        } else if (ms < 1.0) {
            final double capEnd = 0.54;
            double t = clamp((ms - capEnd) / (1.0 - capEnd), 0.0, 1.0);
            // Gentle rounded dome profile (mostly linear + smoothed ends), not a flat-topped cylinder.
            double roundProfile = 0.65 * t + 0.35 * t * t * (3.0 - 2.0 * t);
            double drop = sp.topY - groundTop - 0.5;
            double n = this.noise.noise2(x * 0.14 + sp.phase1, z * 0.14 - sp.phase2)
                + 0.4 * this.noise.noise2(x * 0.31 + sp.phase2, z * 0.31 + sp.phase1);
            int top = (int) Math.floor(sp.topY - drop * roundProfile + 0.45 * n * (0.25 + 0.75 * t) + 0.35);
            if (ms <= capEnd) {
                top = Math.max(top, sp.topY); // small cap only: seals the tiny top basin and chute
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
        int megaCellX = Math.floorDiv(x, MEGA_CELL);
        int megaCellZ = Math.floorDiv(z, MEGA_CELL);
        for (int cx = megaCellX - 1; cx <= megaCellX + 1; cx++) {
            for (int cz = megaCellZ - 1; cz <= megaCellZ + 1; cz++) {
                FormationSite site = this.megaFormationAt(cx, cz);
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
        int megaCellX = Math.floorDiv(x, MEGA_CELL);
        int megaCellZ = Math.floorDiv(z, MEGA_CELL);
        for (int fx = megaCellX - 1; fx <= megaCellX + 1; fx++) {
            for (int fz = megaCellZ - 1; fz <= megaCellZ + 1; fz++) {
                FormationSite site = this.megaFormationAt(fx, fz);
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
            // Lush meadow first: open grass with moss; only organic soil patches (podzol/coarse dirt), never bare
            // stone or basalt fields on the open plain. Rock surfaces exist only on the actual rock formations.
            double broad = this.noise.noise2(x * 0.017 + 17.3, z * 0.017 - 6.8)
                + 0.40 * this.noise.noise2(x * 0.0065 - 5.4, z * 0.0065 + 11.2);
            double detail = this.noise.noise2(x * 0.075 + 2.9, z * 0.075 - 9.1);
            if (broad > 0.05) {
                return detail > 0.30 ? MOSS : GRASS;
            }
            if (broad > -0.16) {
                return detail > 0.15 ? MOSS : (detail < -0.42 ? PODZOL : GRASS);
            }
            if (broad > -0.32) {
                return detail > 0.22 ? MOSS : (detail < -0.12 ? PODZOL : COARSE_DIRT);
            }
            return detail > 0.25 ? MOSS : (detail < -0.22 ? COARSE_DIRT : PODZOL);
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

    /** Nearest accepted rare large massif within {@code maxCellRadius} {@link #MEGA_CELL} cells. */
    public FormationSite nearestBigFormation(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, MEGA_CELL);
        int baseCellZ = Math.floorDiv(z, MEGA_CELL);
        FormationSite best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    FormationSite site = this.megaFormationAt(cx, cz);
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
