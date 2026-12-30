package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the "Redwoods" forest biome.
 *
 * <p>Rolling brown-green forest hills with organic ponds are interrupted by rocky massifs assembled from tilted,
 * rounded primitives: tall vertical cylinders and horizontal box slabs/layers (a nod to the layered plateaus). The
 * primitives are smooth-unioned and edge-rounded, then spacious through-caves are carved: a wide tilted-slope tunnel
 * from one side of the mountain to the other plus a central chamber whose floor sits below a contained cave pool.
 * All terrain is deterministic per column/block, so chunks agree seamlessly.</p>
 */
public final class RedwoodsField {
    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;
    public static final int SEA_LEVEL = 63;
    private static final int STRATA_MIN_Y = 28;

    public static final int POND_CELL = 144;
    public static final double POND_CHANCE = 0.26;
    private static final int POND_QUERY_MARGIN = 120;
    public static final double POND_INFLUENCE = 1.6;
    public static final double POND_HEIGHT_INFLUENCE = 2.0;

    public static final int MOUNTAIN_CELL = 220;
    public static final double MOUNTAIN_CHANCE = 0.46;
    private static final int MOUNTAIN_QUERY_MARGIN = 140;

    /** Noise-cave scale (blocks, roughly one feature wavelength) and carved fraction of mountain volume. */
    public static final double MOUNTAIN_CAVE_SCALE = 26.0;
    public static final double MOUNTAIN_CAVE_DENSITY = 0.46;
    private static final double MOUNTAIN_CAVE_POOL_OFFSET = 5.5;
    private static final double CAVE_WALL_MARGIN = 4.0;

    private static final int CACHE_LIMIT = 1024;

    // Material ids (mapped to vanilla blocks by RedwoodsChunkGenerator; no custom blocks/textures).
    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int STONE = 2;
    public static final int DEEPSLATE = 3;
    public static final int TUFF = 4;
    public static final int DIRT = 5;
    public static final int GRASS = 6;
    public static final int PODZOL = 7;
    public static final int COARSE_DIRT = 8;
    public static final int ROOTED_DIRT = 9;
    public static final int MOSS = 10;
    public static final int GRAVEL = 11;
    public static final int SAND = 12;
    public static final int CLAY = 13;
    public static final int WATER = 14;
    public static final int MUD = 15;
    public static final int MOSSY_COBBLE = 16;
    public static final int ANDESITE = 17;
    public static final int MATERIAL_COUNT = 18;

    private static final int[] ROCK_MATERIALS = {STONE, TUFF, STONE, DEEPSLATE, MOSSY_COBBLE, STONE, TUFF, ANDESITE, DEEPSLATE, STONE};
    private static final int[] ROCK_THICKNESS = {4, 2, 3, 2, 1, 4, 2, 2, 2, 3};
    private static final int[] ROCK_LOOKUP;
    private static final int ROCK_PERIOD;

    private static final long NOISE_SALT = 0x4F0E57E5L;
    private static final long POND_SALT = 0x90A0D5F2L;
    private static final long MOUNTAIN_SALT = 0x4A0A17E5L;
    private static final long BEDROCK_SALT = 0xB3D20C0AL;
    private static final ConcurrentHashMap<Long, RedwoodsField> COMBINED_HILL_SAMPLERS = new ConcurrentHashMap<>();

    static {
        int total = 0;
        for (int t : ROCK_THICKNESS) {
            total += t;
        }
        ROCK_PERIOD = total;
        ROCK_LOOKUP = new int[total];
        int index = 0;
        for (int i = 0; i < ROCK_MATERIALS.length; i++) {
            for (int j = 0; j < ROCK_THICKNESS[i]; j++) {
                ROCK_LOOKUP[index++] = ROCK_MATERIALS[i];
            }
        }
    }

    /** Low-frequency climate-space margin: inside this the forest height is flat Arch desert base. */
    public static final double BORDER_WARP_FLAT = 0.045;
    /** Additional low-frequency climate-space margin over which forest terrain blends to raw forest hills. */
    public static final double BORDER_BLEND = 0.12;
    private static final double BORDER_SITE_CLEARANCE = 32.0;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField borderDesert;
    private final SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<ForestPond>> pondCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Mountain>> mountainCache = new ConcurrentHashMap<>();

    public RedwoodsField(long seed) {
        this(seed, 0);
    }

    /**
     * @param borderGrid when positive (combined-world region size), terrain height blends to the shared Arch Desert
     *                   base near region borders and ponds/mountains are kept clear of border strips.
     */
    public RedwoodsField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.borderDesert = borderGrid > 0 ? new ArchDesertField(seed) : null;
        this.noise = new SeedNoise(mix(seed, NOISE_SALT, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Base rolling forest hills
    // ---------------------------------------------------------------------------------------------

    public double baseHeight(int x, int z) {
        if (this.borderDesert != null) {
            return CombinedTerrainHeight.height(this.borderDesert.seed(), x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    /** Raw rolling forest hill height for the combined-world global height blend (cached sampler per seed). */
    public static double rawCombinedHeight(long seed, int x, int z) {
        RedwoodsField sampler = COMBINED_HILL_SAMPLERS.computeIfAbsent(seed, s -> new RedwoodsField(s, 0));
        double raw = sampler.rawBaseHeight(x, z);
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null || layout.seed() != seed) {
            return raw;
        }
        double flat = RedwoodsSubBiomes.flatWeight(seed, x, z);
        if (flat <= 0.0) {
            return raw;
        }
        double flatHeight = 76.0 + 1.3 * sampler.noise.noise2(x * 0.018 + 13.7, z * 0.018 - 6.1)
            + 0.6 * sampler.noise.noise2(x * 0.055 - 4.2, z * 0.055 + 9.3);
        return raw * (1.0 - flat) + flatHeight * flat;
    }

    /** True when this field runs inside the anchored circular world. */
    private boolean anchorWorld() {
        return this.borderGrid > 0 && BiomeBorderField.anchorLayout() != null;
    }

    private RedwoodsSubBiomes.StructureProfile anchorProfile(double x, double z) {
        return RedwoodsSubBiomes.structureProfile(true,
            RedwoodsSubBiomes.subtypeAt(this.seed, x, z));
    }

    double rawBaseHeight(int x, int z) {
        double wx = x + 46.0 * fbm2(x * 0.0030 + 11.7, z * 0.0030 - 7.3, 2);
        double wz = z + 46.0 * fbm2(x * 0.0030 - 23.1, z * 0.0030 + 5.4, 2);
        double macro = fbm2(wx * 0.0035, wz * 0.0035, 3);
        double medium = fbm2(wx * 0.0115 + 41.7, wz * 0.0115 - 17.3, 2);
        double detail = this.noise.noise2(wx * 0.038 + 9.1, wz * 0.038 + 3.3);
        double ridge = 1.0 - Math.abs(this.noise.noise2(wx * 0.017 - 8.2, wz * 0.017 + 14.6));
        return 75.0 + 14.0 * macro + 4.6 * medium + 2.2 * (ridge - 0.55) + 1.1 * detail;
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
    // Forest ponds
    // ---------------------------------------------------------------------------------------------

    public List<ForestPond> pondsNear(int minX, int minZ, int maxX, int maxZ) {
        int cellMinX = Math.floorDiv(minX - POND_QUERY_MARGIN, POND_CELL);
        int cellMaxX = Math.floorDiv(maxX + POND_QUERY_MARGIN, POND_CELL);
        int cellMinZ = Math.floorDiv(minZ - POND_QUERY_MARGIN, POND_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + POND_QUERY_MARGIN, POND_CELL);
        List<ForestPond> out = new ArrayList<>();
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                ForestPond pond = pondAt(cx, cz);
                if (pond != null && pond.mayAffect(minX, minZ, maxX, maxZ)) {
                    out.add(pond);
                }
            }
        }
        return out;
    }

    public ForestPond pondAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<ForestPond> cached = this.pondCache.get(key);
        if (cached == null) {
            if (this.pondCache.size() > CACHE_LIMIT) {
                this.pondCache.clear();
            }
            ForestPond computed = computePond(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.pondCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private ForestPond computePond(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, POND_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        double chanceRoll = rng.nextDouble();
        double centerX = cellX * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
        double centerZ = cellZ * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
        double pondChance = this.anchorWorld() ? this.anchorProfile(centerX, centerZ).pondChance() : POND_CHANCE;
        if (chanceRoll > pondChance) {
            return null;
        }
        double sizeRoll = rng.nextDouble();
        double radius;
        if (sizeRoll < 0.45) {
            radius = 9.0 + rng.nextDouble() * 5.0;
        } else if (sizeRoll < 0.80) {
            radius = 14.0 + rng.nextDouble() * 6.0;
        } else {
            radius = 20.0 + rng.nextDouble() * 7.0;
        }
        double aspect = 0.55 + rng.nextDouble() * 0.42;
        if (this.borderGrid > 0) {
            double reach = Math.max(radius, radius * aspect) * 2.6 + 20.0;
            if (BiomeBorderField.withinBorderClearance(centerX, centerZ, this.borderGrid, reach)) {
                return null;
            }
        }
        double angle = rng.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double minRim = Double.MAX_VALUE;
        double rimScale = radius * 1.48;
        for (int i = 0; i < 32; i++) {
            double theta = i * (Math.PI * 2.0 / 32.0);
            double u = Math.cos(theta) * rimScale;
            double v = Math.sin(theta) * rimScale * aspect;
            double px = centerX + u * cos - v * sin;
            double pz = centerZ + u * sin + v * cos;
            minRim = Math.min(minRim, baseHeight((int) Math.floor(px), (int) Math.floor(pz)));
        }
        int waterLevel = (int) Math.floor(minRim) - 1;
        double centerHeight = baseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double floorY = Math.min(waterLevel - 2.2 - Math.min(2.0, radius * 0.08), centerHeight - 0.6);
        return new ForestPond(centerX, centerZ, radius, aspect, cos, sin, waterLevel, floorY,
            rng.nextDouble() * 200.0 - 100.0, rng.nextDouble() * 200.0 - 100.0);
    }

    /** Finds the closest pond centre (searching pond-grid cells) for commands / previews. */
    public ForestPond nearestPond(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, POND_CELL);
        int baseCellZ = Math.floorDiv(z, POND_CELL);
        ForestPond best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r <= maxCellRadius; r++) {
            for (int cx = baseCellX - r; cx <= baseCellX + r; cx++) {
                for (int cz = baseCellZ - r; cz <= baseCellZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseCellX) != r && Math.abs(cz - baseCellZ) != r) {
                        continue;
                    }
                    ForestPond pond = pondAt(cx, cz);
                    if (pond == null) {
                        continue;
                    }
                    double dx = pond.centerX - x;
                    double dz = pond.centerZ - z;
                    double d = dx * dx + dz * dz;
                    if (d < bestDistance) {
                        bestDistance = d;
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

    public final class ForestPond {
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        private final double cos;
        private final double sin;
        public final int waterLevel;
        public final double floorY;
        private final double offX;
        private final double offZ;
        private final double outerRadius;

        ForestPond(double centerX, double centerZ, double radius, double aspect, double cos, double sin,
                   int waterLevel, double floorY, double offX, double offZ) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.waterLevel = waterLevel;
            this.floorY = floorY;
            this.offX = offX;
            this.offZ = offZ;
            this.outerRadius = Math.max(radius, radius * aspect) * (POND_HEIGHT_INFLUENCE / 0.78) + 8.0;
        }

        public double distance(int blockX, int blockZ) {
            return this.shapeDistance(blockX + 0.5, blockZ + 0.5);
        }

        public double shapeDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.radius;
            double b = v / (this.radius * this.aspect);
            double rad = Math.sqrt(a * a + b * b);
            double theta = Math.atan2(v / (this.radius * this.aspect), u / this.radius);
            double shape = 1.0
                + 0.18 * RedwoodsField.this.noise.noise2(px * 0.060 + this.offX, pz * 0.060 + this.offZ)
                + 0.09 * RedwoodsField.this.noise.noise2(px * 0.14 + this.offX * 1.7, pz * 0.14 + this.offZ * 1.7)
                + 0.07 * Math.sin(3.0 * theta + this.offX * 0.031);
            return rad * Math.max(0.78, Math.min(1.30, shape));
        }

        public double adjustHeight(double base, double s) {
            if (s >= POND_HEIGHT_INFLUENCE) {
                return base;
            }
            double bank = Math.max(this.waterLevel, Math.min(base, this.waterLevel + 2.5));
            if (s < 0.86) {
                double t = smoothstep(0.20, 0.86, s);
                double shallowRim = this.waterLevel - 0.8;
                return this.floorY + (shallowRim - this.floorY) * t;
            }
            if (s < 1.04) {
                double t = smoothstep(0.86, 1.04, s);
                return (this.waterLevel - 0.8) + (bank - (this.waterLevel - 0.8)) * t;
            }
            double shoreFloor = Math.max(base, this.waterLevel);
            if (s < POND_INFLUENCE) {
                double t = smoothstep(1.04, POND_INFLUENCE, s);
                return bank + (shoreFloor - bank) * t;
            }
            double t = smoothstep(POND_INFLUENCE, POND_HEIGHT_INFLUENCE, s);
            return shoreFloor + (base - shoreFloor) * t;
        }

        boolean mayAffect(int minX, int minZ, int maxX, int maxZ) {
            double closestX = clamp(this.centerX, minX, maxX + 1.0);
            double closestZ = clamp(this.centerZ, minZ, maxZ + 1.0);
            double dx = closestX - this.centerX;
            double dz = closestZ - this.centerZ;
            return dx * dx + dz * dz <= this.outerRadius * this.outerRadius;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Mountains assembled from tilted rounded primitives + through-caves
    // ---------------------------------------------------------------------------------------------

    /**
     * Places the guaranteed anchor-world highland mountain at the widest interior spot of the highlands zone
     * (maximizing biome-border clearance while staying away from the guaranteed river).
     */
    private double[] anchorHighlandMountainCenter(long cellX, long cellZ) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        double s = layout.scale();
        double minX = (RedwoodsSubBiomes.HIGHLANDS_CX - RedwoodsSubBiomes.HIGHLANDS_RX) * s;
        double maxX = (RedwoodsSubBiomes.HIGHLANDS_CX + RedwoodsSubBiomes.HIGHLANDS_RX) * s;
        double minZ = (RedwoodsSubBiomes.HIGHLANDS_CZ - RedwoodsSubBiomes.HIGHLANDS_RZ) * s;
        double maxZ = (RedwoodsSubBiomes.HIGHLANDS_CZ + RedwoodsSubBiomes.HIGHLANDS_RZ) * s;
        double step = Math.max(3.0, 7.0 * Math.max(s, 0.3));
        double bestScore = Double.NEGATIVE_INFINITY;
        double bestX = RedwoodsSubBiomes.HIGHLANDS_CX * s;
        double bestZ = RedwoodsSubBiomes.HIGHLANDS_CZ * s;
        double lakeX = AnchorWaterPlan.LAKE_CANONICAL_X * s;
        double lakeZ = AnchorWaterPlan.LAKE_CANONICAL_Z * s;
        for (double x = minX; x <= maxX; x += step) {
            for (double z = minZ; z <= maxZ; z += step) {
                if (!RedwoodsSubBiomes.isSubtype(this.seed, x, z, RedwoodsSubBiomes.Subtype.HIGHLANDS)) {
                    continue;
                }
                double river = layout.riverDistance(x, z);
                double lakeDist = Math.hypot(x - lakeX, z - lakeZ);
                // Prefer a slightly sea-side (western) interior spot with a broad forest buffer around the lake.
                double score = layout.borderDistance(x, z, true)
                    + 0.10 * Math.min(river, 120.0 + 40.0 * s)
                    + 0.37 * Math.min(lakeDist, 450.0 * s)
                    - 0.28 * x;
                if (score > bestScore) {
                    bestScore = score;
                    bestX = x;
                    bestZ = z;
                }
            }
        }
        double off = (((cellX * 7349L + cellZ * 9173L) & 7L) - 3.5) * 1.6 * s;
        double ox = bestX + off;
        double oz = bestZ - off * 0.6;
        if (RedwoodsSubBiomes.isSubtype(this.seed, ox, oz, RedwoodsSubBiomes.Subtype.HIGHLANDS)) {
            return new double[]{ox, oz};
        }
        return new double[]{bestX, bestZ};
    }

    public Mountain mountainAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<Mountain> cached = this.mountainCache.get(key);
        if (cached == null) {
            if (this.mountainCache.size() > CACHE_LIMIT) {
                this.mountainCache.clear();
            }
            Mountain computed = computeMountain(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.mountainCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Mountain computeMountain(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, MOUNTAIN_SALT, cellX, cellZ), 0xD1B54A32L, 0L, 0L));
        double chanceRoll = rng.nextDouble();
        double cellCenterX = cellX * MOUNTAIN_CELL + MOUNTAIN_CELL * 0.5;
        double cellCenterZ = cellZ * MOUNTAIN_CELL + MOUNTAIN_CELL * 0.5;
        boolean anchorWorld = this.anchorWorld();
        double centerX = cellCenterX + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
        double centerZ = cellCenterZ + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
        RedwoodsSubBiomes.StructureProfile profile = RedwoodsSubBiomes.NORMAL;
        if (anchorWorld) {
            AnchorLayout layout = BiomeBorderField.anchorLayout();
            boolean highlandCell = RedwoodsSubBiomes.touchesSubtype(this.seed, cellCenterX, cellCenterZ,
                MOUNTAIN_CELL * 0.5, RedwoodsSubBiomes.Subtype.HIGHLANDS);
            if (highlandCell) {
                profile = RedwoodsSubBiomes.ANCHOR_HIGHLANDS;
                double[] hc = this.anchorHighlandMountainCenter(cellX, cellZ);
                centerX = hc[0];
                centerZ = hc[1];
            } else {
                profile = this.anchorProfile(centerX, centerZ);
            }
        }
        if (chanceRoll > profile.mountainChance()) {
            return null;
        }
        double baseY = baseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double sizeRoll = rng.nextDouble();
        double mainRadius = (sizeRoll < 0.28 ? 18.0 + rng.nextDouble() * 6.0
            : (sizeRoll < 0.78 ? 24.0 + rng.nextDouble() * 8.0 : 32.0 + rng.nextDouble() * 8.0))
            * profile.mountainScale();
        if (profile == RedwoodsSubBiomes.ANCHOR_HIGHLANDS) {
            mainRadius = Math.max(mainRadius, 30.0 * profile.mountainScale());
        }
        if (anchorWorld && BiomeBorderField.anchorLayout().riverDistance(centerX, centerZ) < mainRadius + 16.0) {
            return null; // keep the guaranteed river/lake corridor clear for continuous water
        }
        double mainHeight = (28.0 + rng.nextDouble() * 18.0) * profile.mountainScale() + mainRadius * 0.25;
        int cylCount = 1 + (rng.nextDouble() < 0.72 ? 1 : 0) + (rng.nextDouble() < 0.34 ? 1 : 0);
        Primitive[] primitives = new Primitive[cylCount + 3];
        int pCount = 0;
        // Main tilted vertical cylinder.
        primitives[pCount++] = new Cylinder(centerX, centerZ, baseY - 16.0, baseY + mainHeight, mainRadius,
            (rng.nextDouble() * 2.0 - 1.0) * 8.0, (rng.nextDouble() * 2.0 - 1.0) * 8.0);
        double maxReach = mainRadius + 8.0;
        for (int i = 1; i < cylCount; i++) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double dist = mainRadius * (0.45 + rng.nextDouble() * 0.35);
            double cx = centerX + Math.cos(angle) * dist;
            double cz = centerZ + Math.sin(angle) * dist;
            double r = Math.max(9.0, mainRadius * (0.48 + rng.nextDouble() * 0.28));
            double h = mainHeight * (0.45 + rng.nextDouble() * 0.35);
            primitives[pCount++] = new Cylinder(cx, cz, baseY - 12.0, baseY + h, r,
                (rng.nextDouble() * 2.0 - 1.0) * 7.0, (rng.nextDouble() * 2.0 - 1.0) * 7.0);
            maxReach = Math.max(maxReach, dist + r + 8.0);
        }
        // Horizontal tilted rounded boxes / layered slabs, borrowing the stepped plateau ledge idea.
        int boxCount = 2 + (rng.nextDouble() < 0.55 ? 1 : 0);
        for (int i = 0; i < boxCount; i++) {
            double levelFrac = 0.20 + 0.25 * i + rng.nextDouble() * 0.10;
            if (levelFrac > 0.86) {
                levelFrac = 0.86;
            }
            double by = baseY + mainHeight * levelFrac;
            double bx = centerX + (rng.nextDouble() * 2.0 - 1.0) * mainRadius * 0.25;
            double bz = centerZ + (rng.nextDouble() * 2.0 - 1.0) * mainRadius * 0.25;
            double hx = mainRadius * (0.78 + rng.nextDouble() * 0.42);
            double hz = mainRadius * (0.52 + rng.nextDouble() * 0.36);
            double hy = 2.1 + rng.nextDouble() * 2.1;
            double yaw = rng.nextDouble() * Math.PI;
            double pitch = (rng.nextDouble() * 2.0 - 1.0) * 0.22;
            double roll = (rng.nextDouble() * 2.0 - 1.0) * 0.20;
            primitives[pCount++] = new Box(bx, by, bz, hx, hy, hz, yaw, pitch, roll);
            maxReach = Math.max(maxReach, Math.sqrt(hx * hx + hz * hz) + 8.0);
        }
        Primitive[] used = new Primitive[pCount];
        System.arraycopy(primitives, 0, used, 0, used.length);
        Mountain mountain = new Mountain(cellX, cellZ, centerX, centerZ, baseY, mainRadius, mainHeight, used, rng);
        if (this.borderGrid > 0 && !(this.anchorWorld()
            && profile == RedwoodsSubBiomes.ANCHOR_HIGHLANDS)
            && BiomeBorderField.boxIntersectsBorderZone(mountain.minX, mountain.minZ,
            mountain.maxX, mountain.maxZ, this.borderGrid, BORDER_SITE_CLEARANCE)) {
            return null;
        }
        return mountain;
    }

    public List<Mountain> mountainsNear(int minX, int minZ, int maxX, int maxZ) {
        int cellMinX = Math.floorDiv(minX - MOUNTAIN_QUERY_MARGIN, MOUNTAIN_CELL);
        int cellMaxX = Math.floorDiv(maxX + MOUNTAIN_QUERY_MARGIN, MOUNTAIN_CELL);
        int cellMinZ = Math.floorDiv(minZ - MOUNTAIN_QUERY_MARGIN, MOUNTAIN_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + MOUNTAIN_QUERY_MARGIN, MOUNTAIN_CELL);
        List<Mountain> out = new ArrayList<>();
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                Mountain m = mountainAt(cx, cz);
                if (m != null && m.intersects(minX, minZ, maxX, maxZ)) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** Finds the closest mountain centre searching at most maxCellRadius grid cells. */
    public Mountain nearestMountain(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, MOUNTAIN_CELL);
        int baseCellZ = Math.floorDiv(z, MOUNTAIN_CELL);
        Mountain best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r <= maxCellRadius; r++) {
            for (int cx = baseCellX - r; cx <= baseCellX + r; cx++) {
                for (int cz = baseCellZ - r; cz <= baseCellZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseCellX) != r && Math.abs(cz - baseCellZ) != r) {
                        continue;
                    }
                    Mountain m = mountainAt(cx, cz);
                    if (m == null) {
                        continue;
                    }
                    double dx = m.centerX - x;
                    double dz = m.centerZ - z;
                    double d = dx * dx + dz * dz;
                    if (d < bestDistance) {
                        bestDistance = d;
                        best = m;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    private interface Primitive {
        double sdf(double x, double y, double z);
        void expandBounds(double[] b);
    }

    private static final class Cylinder implements Primitive {
        final double cx;
        final double cz;
        final double baseY;
        final double topY;
        final double radius;
        final double tiltX;
        final double tiltZ;

        Cylinder(double cx, double cz, double baseY, double topY, double radius, double tiltX, double tiltZ) {
            this.cx = cx;
            this.cz = cz;
            this.baseY = baseY;
            this.topY = topY;
            this.radius = radius;
            this.tiltX = tiltX;
            this.tiltZ = tiltZ;
        }

        @Override
        public double sdf(double x, double y, double z) {
            double tc = clamp((y - this.baseY) / (this.topY - this.baseY), 0.0, 1.0);
            double ax = this.cx + this.tiltX * tc;
            double az = this.cz + this.tiltZ * tc;
            double dr = Math.sqrt((x - ax) * (x - ax) + (z - az) * (z - az)) - this.radius;
            double mid = (this.baseY + this.topY) * 0.5;
            double halfH = (this.topY - this.baseY) * 0.5;
            double dv = Math.abs(y - mid) - halfH;
            double qx = Math.max(dr, 0.0);
            double qy = Math.max(dv, 0.0);
            return Math.sqrt(qx * qx + qy * qy) + Math.min(Math.max(dr, dv), 0.0);
        }

        @Override
        public void expandBounds(double[] b) {
            double pad = this.radius + Math.max(Math.abs(this.tiltX), Math.abs(this.tiltZ)) + 6.0;
            b[0] = Math.min(b[0], this.cx - pad);
            b[1] = Math.max(b[1], this.cx + pad);
            b[2] = Math.min(b[2], this.cz - pad);
            b[3] = Math.max(b[3], this.cz + pad);
            b[4] = Math.min(b[4], this.baseY - 2.0);
            b[5] = Math.max(b[5], this.topY + 2.0);
        }
    }

    private static final class Box implements Primitive {
        final double cx;
        final double cy;
        final double cz;
        final double hx;
        final double hy;
        final double hz;
        final double ux, uy, uz;
        final double vx, vy, vz;
        final double wx, wy, wz;
        final double rounding = 1.7;

        Box(double cx, double cy, double cz, double hx, double hy, double hz, double yaw, double pitch, double roll) {
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.hx = hx;
            this.hy = hy;
            this.hz = hz;
            double cyaw = Math.cos(yaw), syaw = Math.sin(yaw);
            double cp = Math.cos(pitch), sp = Math.sin(pitch);
            double cr = Math.cos(roll), sr = Math.sin(roll);
            // Start with local axes along +X (u), +Z (v), +Y (w), yaw around Y.
            double u0x = cyaw, u0y = 0.0, u0z = syaw;
            double v0x = -syaw, v0y = 0.0, v0z = cyaw;
            double w0x = 0.0, w0y = 1.0, w0z = 0.0;
            // Pitch around v0.
            double u1x = u0x * cp + w0x * sp;
            double u1y = u0y * cp + w0y * sp;
            double u1z = u0z * cp + w0z * sp;
            double w1x = w0x * cp - u0x * sp;
            double w1y = w0y * cp - u0y * sp;
            double w1z = w0z * cp - u0z * sp;
            // Roll around u1.
            double v2x = v0x * cr + w1x * sr;
            double v2y = v0y * cr + w1y * sr;
            double v2z = v0z * cr + w1z * sr;
            double w2x = w1x * cr - v0x * sr;
            double w2y = w1y * cr - v0y * sr;
            double w2z = w1z * cr - v0z * sr;
            this.ux = u1x;
            this.uy = u1y;
            this.uz = u1z;
            this.vx = v2x;
            this.vy = v2y;
            this.vz = v2z;
            this.wx = w2x;
            this.wy = w2y;
            this.wz = w2z;
        }

        @Override
        public double sdf(double x, double y, double z) {
            double rx = x - this.cx;
            double ry = y - this.cy;
            double rz = z - this.cz;
            double lu = rx * this.ux + ry * this.uy + rz * this.uz;
            double lv = rx * this.vx + ry * this.vy + rz * this.vz;
            double lw = rx * this.wx + ry * this.wy + rz * this.wz;
            double qx = Math.abs(lu) - this.hx + this.rounding;
            double qy = Math.abs(lv) - this.hz + this.rounding;
            double qz = Math.abs(lw) - this.hy + this.rounding;
            double ox = Math.max(qx, 0.0);
            double oy = Math.max(qy, 0.0);
            double oz = Math.max(qz, 0.0);
            double outside = Math.sqrt(ox * ox + oy * oy + oz * oz);
            double inside = Math.min(Math.max(qx, Math.max(qy, qz)), 0.0);
            return outside + inside - this.rounding;
        }

        @Override
        public void expandBounds(double[] b) {
            double ex = Math.abs(this.ux) * this.hx + Math.abs(this.vx) * this.hz + Math.abs(this.wx) * this.hy;
            double ey = Math.abs(this.uy) * this.hx + Math.abs(this.vy) * this.hz + Math.abs(this.wy) * this.hy;
            double ez = Math.abs(this.uz) * this.hx + Math.abs(this.vz) * this.hz + Math.abs(this.wz) * this.hy;
            double pad = 5.0;
            b[0] = Math.min(b[0], this.cx - ex - pad);
            b[1] = Math.max(b[1], this.cx + ex + pad);
            b[2] = Math.min(b[2], this.cz - ez - pad);
            b[3] = Math.max(b[3], this.cz + ez + pad);
            b[4] = Math.min(b[4], this.cy - ey - pad);
            b[5] = Math.max(b[5], this.cy + ey + pad);
        }
    }

    public final class Mountain {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double baseY;
        public final double mainRadius;
        public final double mainHeight;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;
        public final double poolY;
        private final Primitive[] primitives;
        private final double smoothK;
        private final double outerOffX;
        private final double outerOffY;
        private final double outerOffZ;
        private final double caveOffX;
        private final double caveOffY;
        private final double caveOffZ;
        private final double poolOffX;
        private final double poolOffZ;
        private final double caveThreshold = 1.0 - MOUNTAIN_CAVE_DENSITY;

        Mountain(long cellX, long cellZ, double centerX, double centerZ, double baseY, double mainRadius,
                 double mainHeight, Primitive[] primitives, SiteRandom rng) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.baseY = baseY;
            this.mainRadius = mainRadius;
            this.mainHeight = mainHeight;
            this.primitives = primitives;
            this.smoothK = 5.0 + rng.nextDouble() * 2.0;
            this.poolY = baseY + MOUNTAIN_CAVE_POOL_OFFSET;
            this.outerOffX = rng.nextDouble() * 200.0 - 100.0;
            this.outerOffY = rng.nextDouble() * 200.0 - 100.0;
            this.outerOffZ = rng.nextDouble() * 200.0 - 100.0;
            this.caveOffX = rng.nextDouble() * 200.0 - 100.0;
            this.caveOffY = rng.nextDouble() * 200.0 - 100.0;
            this.caveOffZ = rng.nextDouble() * 200.0 - 100.0;
            this.poolOffX = rng.nextDouble() * 200.0 - 100.0;
            this.poolOffZ = rng.nextDouble() * 200.0 - 100.0;
            double[] b = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE,
                Double.MAX_VALUE, -Double.MAX_VALUE};
            for (Primitive p : primitives) {
                p.expandBounds(b);
            }
            this.minX = b[0] - 2.0;
            this.maxX = b[1] + 2.0;
            this.minZ = b[2] - 2.0;
            this.maxZ = b[3] + 2.0;
            this.minY = b[4] - 2.0;
            this.maxY = b[5] + 2.0;
        }

        public int primitivesCount() {
            return this.primitives.length;
        }

        /** Preview/diagnostic helper: true when the point is inside the smooth primitive hull before cave carving. */
        public boolean insideHull(double px, double py, double pz) {
            return this.hullSdf(px, py, pz) < 0.0;
        }

        /** Preview/diagnostic helper: remapped 3D cave noise at a point. */
        public double caveValue(double px, double py, double pz) {
            return this.caveNoise01(px, py, pz);
        }

        public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        public boolean columnInBounds(double px, double pz) {
            return px >= this.minX && px <= this.maxX && pz >= this.minZ && pz <= this.maxZ;
        }

        private double smoothMin(double a, double b, double k) {
            double h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
            return b + (a - b) * h - k * h * (1.0 - h);
        }

        /** Signed distance to the smooth-unioned primitive hull (negative inside). */
        private double hullSdf(double x, double y, double z) {
            double d = Double.MAX_VALUE;
            for (Primitive p : this.primitives) {
                double pd = p.sdf(x, y, z);
                if (d == Double.MAX_VALUE) {
                    d = pd;
                } else {
                    d = this.smoothMin(d, pd, this.smoothK);
                }
            }
            // Subtle edge undulation softens the primitive silhouettes without breaking the broad shapes.
            double n = RedwoodsField.this.noise.noise3((x + this.outerOffX) * 0.095,
                (y + this.outerOffY) * 0.115, (z + this.outerOffZ) * 0.095);
            return d + 0.85 * n;
        }

        /**
         * Free-form cave noise remapped to [0, 1]. Horizontal wavelength is controlled by
         * {@link RedwoodsField#MOUNTAIN_CAVE_SCALE}; vertical wavelength is slightly stretched so chambers stay broad.
         */
        private double caveNoise01(double x, double y, double z) {
            double s = 1.0 / MOUNTAIN_CAVE_SCALE;
            double n = 0.72 * RedwoodsField.this.noise.noise3(
                    (x + this.caveOffX) * s,
                    (y + this.caveOffY) * s * 0.82,
                    (z + this.caveOffZ) * s)
                + 0.28 * RedwoodsField.this.noise.noise3(
                    (x + this.caveOffX * 1.7 + 17.3) * s * 2.1,
                    (y + this.caveOffY * 0.7 - 9.1) * s * 2.25,
                    (z + this.caveOffZ * 1.3 + 5.2) * s * 2.1);
            return clamp(0.5 + 0.85 * n, 0.0, 1.0);
        }

        /** Broad underground pool mask; below poolY only noise-cave pockets inside these patches hold water. */
        private double poolMask(double x, double z) {
            return 0.68 * RedwoodsField.this.noise.noise2(
                    (x + this.poolOffX) * 0.024 + 11.3, (z + this.poolOffZ) * 0.024 - 7.1)
                + 0.32 * RedwoodsField.this.noise.noise2(
                    (x - this.poolOffZ) * 0.056 - 4.2, (z + this.poolOffX) * 0.056 + 8.7);
        }

        /**
         * Returns rock/water material at a world block, or AIR if outside the solid massif or inside a carved cave.
         * Caves are the upper tail (density {@link RedwoodsField#MOUNTAIN_CAVE_DENSITY}) of the 3D noise field; they
         * can break through the hull anywhere, producing an arbitrary number and placement of openings. Below
         * {@code poolY}, caves only carve in pool-mask patches and only away from the outer rock shell, so water is
         * enclosed by rock and cannot leak out through low openings.
         */
        public int materialAt(int x, int y, int z) {
            double px = x + 0.5;
            double py = y + 0.5;
            double pz = z + 0.5;
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY
                || pz < this.minZ || pz > this.maxZ) {
                return AIR;
            }
            double hull = this.hullSdf(px, py, pz);
            if (hull >= 0.0) {
                return AIR;
            }
            double cave = this.caveNoise01(px, py, pz);
            if (py <= this.poolY) {
                if (hull < -CAVE_WALL_MARGIN && this.poolMask(px, pz) > -0.05
                    && cave > this.caveThreshold - 0.045) {
                    return WATER;
                }
                return this.rockMaterial(x, y, z);
            }
            if (cave > this.caveThreshold) {
                return AIR;
            }
            return this.rockMaterial(x, y, z);
        }

        public boolean isRockAt(int x, int y, int z) {
            int m = this.materialAt(x, y, z);
            return m != AIR && m != WATER;
        }

        public int rockMaterial(int x, int y, int z) {
            double band = y + 2.8 * RedwoodsField.this.noise.noise2(x * 0.016 + 4.2, z * 0.016 - 7.5)
                + 0.8 * RedwoodsField.this.noise.noise2(x * 0.045 - 3.1, z * 0.045 + 8.9);
            int idx = Math.floorMod((int) Math.floor(band), ROCK_PERIOD);
            int mat = ROCK_LOOKUP[idx];
            // Occasional mossy/wet band variation keeps the palette brown-green rather than pure grey.
            double wet = RedwoodsField.this.noise.noise2(x * 0.028 + 31.0, z * 0.028 - 12.0);
            if (mat == STONE && wet > 0.46 && y > this.baseY + 8.0) {
                return MOSSY_COBBLE;
            }
            return mat;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning and materials
    // ---------------------------------------------------------------------------------------------

    public ColumnPlan planColumn(int x, int z, List<ForestPond> ponds, List<Mountain> mountains) {
        double base = baseHeight(x, z);
        ForestPond activePond = null;
        double activeS = Double.MAX_VALUE;
        for (int i = 0; i < ponds.size(); i++) {
            ForestPond pond = ponds.get(i);
            double s = pond.distance(x, z);
            if (s < POND_HEIGHT_INFLUENCE && s < activeS) {
                activePond = pond;
                activeS = s;
            }
        }
        double height = base;
        if (activePond != null) {
            height = activePond.adjustHeight(base, activeS);
        }
        int groundTop = (int) Math.floor(height);
        int waterLevel = Integer.MIN_VALUE;
        if (activePond != null && activeS < POND_INFLUENCE && groundTop < activePond.waterLevel) {
            waterLevel = activePond.waterLevel;
        }
        // Ordinary rolling forest hills are always soil-covered; real rocky strata belong to explicit Mountain
        // features. Slope-based rock exposure here turned normal hillsides into large treeless banded-rock patches.
        boolean exposedRock = false;

        List<Mountain> local = new ArrayList<>();
        int topSolid = groundTop;
        boolean mountainTop = false;
        double px = x + 0.5;
        double pz = z + 0.5;
        for (int i = 0; i < mountains.size(); i++) {
            Mountain m = mountains.get(i);
            if (!m.columnInBounds(px, pz)) {
                continue;
            }
            local.add(m);
            int yStart = Math.min(MAX_Y, (int) Math.floor(m.maxY));
            int yEnd = Math.max(groundTop + 1, (int) Math.floor(m.minY));
            for (int y = yStart; y >= yEnd; y--) {
                if (m.isRockAt(x, y, z)) {
                    if (y > topSolid) {
                        topSolid = y;
                        mountainTop = true;
                    }
                    break;
                }
            }
        }
        Mountain[] localArray = local.toArray(new Mountain[0]);
        return new ColumnPlan(base, height, groundTop, topSolid, waterLevel, activePond, activeS,
            exposedRock, mountainTop, localArray);
    }

    public ColumnPlan planColumn(int x, int z) {
        return planColumn(x, z, pondsNear(x, z, x, z), mountainsNear(x, z, x, z));
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y + 3 && isBedrock(x, y, z)) {
            return BEDROCK;
        }
        if (y < STRATA_MIN_Y) {
            return STONE;
        }
        int depth = plan.groundTop - y;
        if (plan.pond != null && plan.pondDistance < POND_INFLUENCE) {
            if (plan.pondDistance < 1.12) {
                if (depth == 0) {
                    if (plan.pondDistance < 0.55 && plan.waterLevel != Integer.MIN_VALUE) {
                        return CLAY;
                    }
                    return GRAVEL;
                }
                if (depth <= 2) {
                    return SAND;
                }
                if (depth <= 4) {
                    return GRAVEL;
                }
                return rockBandMaterial(x, y, z);
            }
            if (depth == 0) {
                return surfaceGroundMaterial(x, z);
            }
            if (depth <= 2) {
                return DIRT;
            }
            if (depth <= 4) {
                return GRAVEL;
            }
            return rockBandMaterial(x, y, z);
        }
        if (depth == 0) {
            if (plan.exposedRock) {
                return rockBandMaterial(x, y, z);
            }
            return surfaceGroundMaterial(x, z);
        }
        if (depth <= 3) {
            double patch = this.noise.noise2(x * 0.06 + 11.0, z * 0.06 - 4.0);
            if (patch > 0.35) {
                return PODZOL;
            }
            if (patch < -0.45) {
                return COARSE_DIRT;
            }
            return DIRT;
        }
        if (depth <= 5) {
            return DIRT;
        }
        return rockBandMaterial(x, y, z);
    }

    private int surfaceGroundMaterial(int x, int z) {
        double broad = this.noise.noise2(x * 0.026 + 17.3, z * 0.026 - 8.4);
        double patch = this.noise.noise2(x * 0.071 - 5.6, z * 0.071 + 12.1);
        if (broad > 0.34) {
            return MOSS;
        }
        if (broad < -0.34) {
            return PODZOL;
        }
        if (patch > 0.48) {
            return COARSE_DIRT;
        }
        if (patch < -0.52) {
            return ROOTED_DIRT;
        }
        return GRASS;
    }

    private int rockBandMaterial(int x, int y, int z) {
        double band = y + 2.6 * this.noise.noise2(x * 0.013 + 5.7, z * 0.013 - 2.1)
            + 0.8 * this.noise.noise2(x * 0.042 - 8.3, z * 0.042 + 3.9);
        int idx = Math.floorMod((int) Math.floor(band), ROCK_PERIOD);
        return ROCK_LOOKUP[idx];
    }

    private int mountainTopMaterial(int x, int z) {
        double n = this.noise.noise2(x * 0.034 + 23.1, z * 0.034 - 14.8);
        if (n > 0.22) {
            return MOSS;
        }
        if (n < -0.30) {
            return PODZOL;
        }
        return GRASS;
    }

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= plan.groundTop) {
            return groundMaterial(plan, x, y, z);
        }
        if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
            return WATER;
        }
        int foundWater = AIR;
        boolean foundRock = false;
        for (Mountain m : plan.mountains) {
            int mat = m.materialAt(x, y, z);
            if (mat == WATER) {
                foundWater = WATER;
            } else if (mat != AIR) {
                foundRock = true;
                if (y == plan.topSolid && plan.mountainTop) {
                    return mountainTopMaterial(x, z);
                }
                return mat;
            }
        }
        if (foundRock) {
            return STONE;
        }
        return foundWater;
    }

    private boolean isBedrock(int x, int y, int z) {
        if (y == MIN_Y) {
            return true;
        }
        if (y > MIN_Y + 3) {
            return false;
        }
        long h = mix(this.seed ^ BEDROCK_SALT, x, z, 0L);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (y == MIN_Y + 1) {
            return roll < 0.65;
        }
        if (y == MIN_Y + 2) {
            return roll < 0.35;
        }
        return roll < 0.12;
    }

    public record ColumnPlan(
        double baseHeight,
        double height,
        int groundTop,
        int topSolid,
        int waterLevel,
        ForestPond pond,
        double pondDistance,
        boolean exposedRock,
        boolean mountainTop,
        Mountain[] mountains
    ) {
    }

    // ---------------------------------------------------------------------------------------------
    // Noise / deterministic random helpers
    // ---------------------------------------------------------------------------------------------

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

    private static final class SeedNoise {
        private static final double[] GRAD_X = {1.0, -1.0, 0.0, 0.0, 0.70710678, -0.70710678, 0.70710678, -0.70710678};
        private static final double[] GRAD_Y = {0.0, 0.0, 1.0, -1.0, 0.70710678, 0.70710678, -0.70710678, -0.70710678};
        private static final int[] GRAD3 = {
            1, 1, 0, -1, 1, 0, 1, -1, 0, -1, -1, 0,
            1, 0, 1, -1, 0, 1, 1, 0, -1, -1, 0, -1,
            0, 1, 1, 0, -1, 1, 0, 1, -1, 0, -1, -1
        };
        private final int[] perm = new int[512];

        SeedNoise(long seed) {
            int[] p = new int[256];
            for (int i = 0; i < 256; i++) {
                p[i] = i;
            }
            long state = seed;
            for (int i = 255; i > 0; i--) {
                state += 0x9E3779B97F4A7C15L;
                long z = state;
                z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
                z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
                z ^= z >>> 31;
                int j = (int) Long.remainderUnsigned(z, i + 1);
                int tmp = p[i];
                p[i] = p[j];
                p[j] = tmp;
            }
            for (int i = 0; i < 512; i++) {
                this.perm[i] = p[i & 255];
            }
        }

        double noise2(double x, double y) {
            int xi = (int) Math.floor(x);
            int yi = (int) Math.floor(y);
            double xf = x - xi;
            double yf = y - yi;
            int X = xi & 255;
            int Y = yi & 255;
            double u = fade(xf);
            double v = fade(yf);
            int aa = this.perm[this.perm[X] + Y];
            int ba = this.perm[this.perm[X + 1] + Y];
            int ab = this.perm[this.perm[X] + Y + 1];
            int bb = this.perm[this.perm[X + 1] + Y + 1];
            double x1 = lerp(grad(aa, xf, yf), grad(ba, xf - 1.0, yf), u);
            double x2 = lerp(grad(ab, xf, yf - 1.0), grad(bb, xf - 1.0, yf - 1.0), u);
            return lerp(x1, x2, v) * 1.35;
        }

        private static double grad(int hash, double x, double y) {
            int g = hash & 7;
            return GRAD_X[g] * x + GRAD_Y[g] * y;
        }

        double noise3(double x, double y, double z) {
            int xi = (int) Math.floor(x);
            int yi = (int) Math.floor(y);
            int zi = (int) Math.floor(z);
            double xf = x - xi;
            double yf = y - yi;
            double zf = z - zi;
            int X = xi & 255;
            int Y = yi & 255;
            int Z = zi & 255;
            double u = fade(xf);
            double v = fade(yf);
            double w = fade(zf);
            int a = this.perm[X] + Y;
            int aa = this.perm[a] + Z;
            int ab = this.perm[a + 1] + Z;
            int b = this.perm[X + 1] + Y;
            int ba = this.perm[b] + Z;
            int bb = this.perm[b + 1] + Z;
            double x1 = lerp(grad3(this.perm[aa], xf, yf, zf), grad3(this.perm[ba], xf - 1.0, yf, zf), u);
            double x2 = lerp(grad3(this.perm[ab], xf, yf - 1.0, zf), grad3(this.perm[bb], xf - 1.0, yf - 1.0, zf), u);
            double y1 = lerp(x1, x2, v);
            double x3 = lerp(grad3(this.perm[aa + 1], xf, yf, zf - 1.0), grad3(this.perm[ba + 1], xf - 1.0, yf, zf - 1.0), u);
            double x4 = lerp(grad3(this.perm[ab + 1], xf, yf - 1.0, zf - 1.0), grad3(this.perm[bb + 1], xf - 1.0, yf - 1.0, zf - 1.0), u);
            double y2 = lerp(x3, x4, v);
            return lerp(y1, y2, w);
        }

        private static double grad3(int hash, double x, double y, double z) {
            int h = hash & 15;
            double u = h < 8 ? x : y;
            double v = h < 4 ? y : (h == 12 || h == 14 ? x : z);
            return ((h & 1) == 0 ? u : -u) + ((h & 2) == 0 ? v : -v);
        }

        private static double fade(double t) {
            return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
        }

        private static double lerp(double a, double b, double t) {
            return a + t * (b - a);
        }
    }
}
