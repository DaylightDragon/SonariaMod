package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the first Sonaria desert biome ("Arch Desert").
 *
 * <p>The field is deterministic for a given world seed and is evaluated per block / per column, so neighbouring
 * chunks agree without any cross-chunk communication. It describes:
 * <ul>
 *     <li>smooth, low-frequency dunes, hummocks and directional mountain-wave foothills;</li>
 *     <li>a space-filling mountain potential (multi-layer stretched Perlin waves + amplitude envelope) that scales
 *     formation size, height and hill/knob density, and decides where the big formations appear;</li>
 *     <li>frequent small rock knobs and medium sandstone hills supplying continuous relief everywhere;</li>
 *     <li>larger formations built inside wave-deformed upside-down cups: the cups are only the allowed-space
 *     envelope; an inverted anisotropic noise scaffold (2-3 families of large horizontal rock sheets) is the rock,
 *     with sparse large subtractive windows and a coarse connectivity keep-mask;</li>
 *     <li>smooth sandstone aprons and plain-sandstone bases blending each formation into the surrounding dunes;</li>
 *     <li>small, closed oasis basins with a fixed local water table;</li>
 *     <li>a layered red / pale sandstone-strata palette (no terracotta) and bedrock / deep stone.</li>
 * </ul>
 *
 * <p>This class intentionally has no Minecraft dependencies so it can be unit-tested / previewed with plain Java.
 */
public final class ArchDesertField {
    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;
    public static final int SEA_LEVEL = 63;

    public static final int ARCH_CELL = 152;
    public static final int HILL_CELL = 66;
    public static final int KNOB_CELL = 30;
    public static final int OASIS_CELL = 120;
    public static final double ARCH_CHANCE = 0.88;
    public static final double HILL_CHANCE = 0.42;
    public static final double KNOB_CHANCE = 0.62;
    public static final double OASIS_CHANCE = 0.42;
    public static final double OASIS_ARCH_CHANCE = 0.55;
    public static final double OASIS_NOISE_SPUR_CHANCE = 0.33;
    private static final int ARCH_FOOTPRINT_MARGIN = 132;
    private static final int HILL_MARGIN = 72;
    private static final int KNOB_MARGIN = 50;
    private static final int OASIS_QUERY_MARGIN = 90;
    private static final int CACHE_LIMIT = 1024;

    /** Dimensionless elliptical distance below which the oasis basin / shore alters terrain. */
    public static final double OASIS_INFLUENCE = 1.6;
    /** Wider outer height blend so raised low-side banks return smoothly to the surrounding dune. */
    public static final double OASIS_HEIGHT_INFLUENCE = 2.0;
    /** Combined-world biome-border corridor kept free of oases/oasis arches. */
    public static final double OASIS_BORDER_CLEARANCE = 24.0;
    private static final double ROCK_SLOPE_THRESHOLD = 0.66;
    private static final int STRATA_MIN_Y = 28;

    // Fraction of the pre-noise cup volume (the merged solid cups before carving) that should remain as rock after
    // the spatial noise layers carve it. The rest is air, so air is always the larger share of the carved body.
    private static final double MIN_SOLID_FRACTION = 0.30;
    private static final double MAX_SOLID_FRACTION = 0.48;
    private static final double TARGET_SOLID_FRACTION = 0.39;

    // Material ids (mapped to vanilla block states by the NeoForge chunk generator).
    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int STONE = 2;
    public static final int RED_SAND = 3;
    public static final int SAND = 4;
    public static final int SANDSTONE = 5;
    public static final int RED_SANDSTONE = 6;
    public static final int SMOOTH_SANDSTONE = 7;
    public static final int CUT_SANDSTONE = 8;
    public static final int SMOOTH_RED_SANDSTONE = 9;
    public static final int CUT_RED_SANDSTONE = 10;
    public static final int WATER = 11;
    public static final int CLAY = 12;
    public static final int MATERIAL_COUNT = 13;

    // Rich layered sandstone strata for the larger mountains: pale/red sandstone bands with thin sand lenses.
    private static final int[] STRATA_MATERIALS = {
        RED_SANDSTONE,
        SANDSTONE,
        SMOOTH_SANDSTONE,
        RED_SAND,
        SANDSTONE,
        CUT_SANDSTONE,
        RED_SANDSTONE,
        SMOOTH_RED_SANDSTONE,
        SAND,
        RED_SANDSTONE,
        SANDSTONE,
        CUT_RED_SANDSTONE
    };
    private static final int[] STRATA_THICKNESS = {5, 4, 2, 1, 4, 1, 5, 3, 1, 4, 4, 1};
    private static final int[] STRATA_LOOKUP;
    private static final int STRATA_PERIOD;

    // Simpler plain-sandstone palette for aprons, bases, hills and small relief.
    private static final int[] SANDSTONE_MATERIALS = {
        SANDSTONE, SMOOTH_SANDSTONE, RED_SANDSTONE, SANDSTONE, CUT_SANDSTONE, SMOOTH_SANDSTONE, RED_SANDSTONE, SANDSTONE
    };
    private static final int[] SANDSTONE_THICKNESS = {4, 3, 2, 4, 1, 3, 2, 4};
    private static final int[] SANDSTONE_LOOKUP;
    private static final int SANDSTONE_PERIOD;

    private static final long NOISE_SALT = 0x51A7C0DEL;
    private static final long OASIS_SALT = 0x0A515EEDL;
    private static final long ARCH_SALT = 0xA2C4E55L;
    private static final long KNOB_SALT = 0x6B0B5A17L;
    private static final long HILL_SALT = 0x41A7C0DEL;
    private static final long BEDROCK_SALT = 0xB3D20C0AL;

    static {
        int total = 0;
        for (int t : STRATA_THICKNESS) {
            total += t;
        }
        STRATA_PERIOD = total;
        STRATA_LOOKUP = new int[total];
        int index = 0;
        for (int i = 0; i < STRATA_MATERIALS.length; i++) {
            for (int j = 0; j < STRATA_THICKNESS[i]; j++) {
                STRATA_LOOKUP[index++] = STRATA_MATERIALS[i];
            }
        }
        int sandTotal = 0;
        for (int t : SANDSTONE_THICKNESS) {
            sandTotal += t;
        }
        SANDSTONE_PERIOD = sandTotal;
        SANDSTONE_LOOKUP = new int[sandTotal];
        int sandIndex = 0;
        for (int i = 0; i < SANDSTONE_MATERIALS.length; i++) {
            for (int j = 0; j < SANDSTONE_THICKNESS[i]; j++) {
                SANDSTONE_LOOKUP[sandIndex++] = SANDSTONE_MATERIALS[i];
            }
        }
    }

    private final long seed;
    private final int borderGrid;
    private final Style style;
    private final SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<Formation>> formationCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Formation>> hillCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Formation>> knobCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Oasis>> oasisCache = new ConcurrentHashMap<>();

    /**
     * Desert content profile shared by all worlds and the Layered Plateau lowlands.
     *
     * <ul>
     *   <li>{@link #PLAIN} - clean dunes and strata only: no formations, no relief hills/knobs and no oasis basins.
     *       Used for the structureless anchor-world desert.</li>
     *   <li>{@link #MIXED} - general desert: dunes and strata plus small oasis water basins and low sandstone
     *       relief. Large cup formations and old oasis rock arches are disabled; giant Oasis landmarks are added by
     *       the separate oasis field on top of this base.</li>
     * </ul>
     */
    public enum Style {
        PLAIN, MIXED
    }

    public ArchDesertField(long seed) {
        this(seed, 0, Style.MIXED);
    }

    /** {@code borderGrid > 0} enables the shared combined-world Redwoods-hill height blend near biome borders. */
    public ArchDesertField(long seed, int borderGrid) {
        this(seed, borderGrid, Style.MIXED);
    }

    public ArchDesertField(long seed, int borderGrid, Style style) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.style = style == null ? Style.MIXED : style;
        this.noise = new SeedNoise(mix(seed, NOISE_SALT, 0x1234L, 0x5678L));
    }

    public Style style() {
        return this.style;
    }

    private boolean oasesEnabled() {
        return this.style == Style.MIXED;
    }

    private boolean reliefEnabled() {
        return this.style == Style.MIXED;
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Noise and height field
    // ---------------------------------------------------------------------------------------------

    /** Smooth rolling dunes and hills. Continuous for all (x, z); range is roughly 50..90. */
    public double baseHeight(int x, int z) {
        if (this.borderGrid <= 0) {
            return baseHeightCont(x, z);
        }
        return CombinedTerrainHeight.height(this.seed, x, z);
    }

    /**
     * Multi-layer directional wave field (mountain potential) sweeping across the desert. Values are high on broad
     * "mountain zone" swells and low between them, so big cave-network formations only appear where the wave
     * amplitude is high and smoothly dissolve into ordinary hills elsewhere.
     */
    public double mountainWave(double x, double z) {
        double u1 = x * 0.86 + z * 0.51;
        double v1 = -x * 0.51 + z * 0.86;
        double u2 = x * 0.42 - z * 0.91;
        double v2 = x * 0.91 + z * 0.42;
        // Main amplitude wave is stretched along the u1 direction (longer ridge wave along u1, shorter across it).
        double a = noise.noise2(u1 * 0.0014 + 13.7, v1 * 0.0030 - 8.3);
        double b = noise.noise2(u2 * 0.0040 - 21.1, v2 * 0.0058 + 5.7);
        double c = noise.noise2(x * 0.0105 + 31.3, z * 0.0105 - 17.9);
        // Stretched ridge component: very long along u1, shorter across, giving elongated mountain ranges.
        double d = noise.noise2(u1 * 0.0008 - 3.1, v1 * 0.0052 + 7.7);
        // Spatial amplitude envelope: along one and the same wave layer some stretches swell higher while others fade.
        double envelope = clamp(0.72 + 0.55 * noise.noise2(x * 0.0016 + 41.7, z * 0.0016 - 12.3), 0.35, 1.25);
        return envelope * (0.42 * a + 0.22 * b + 0.10 * c + 0.26 * d) + 0.05;
    }
    /** Mountain potential in [0, 1]; ~0 means gentle hill country, 1 means full mountain-zone core. */
    public double mountainPotential(double x, double z) {
        return smoothstep(-0.10, 0.20, mountainWave(x, z));
    }

    double baseHeightCont(double x, double z) {
        double wx = x + 34.0 * fbm2(x * 0.0034 + 11.3, z * 0.0034 - 7.1, 2);
        double wz = z + 34.0 * fbm2(x * 0.0034 - 23.7, z * 0.0034 + 5.9, 2);
        double macro = fbm2(wx * 0.0042, wz * 0.0042, 3);
        double hills = fbm2(wx * 0.0105 + 41.7, wz * 0.0105 - 17.3, 2);
        double dune = noise.noise2(wx * 0.021 + 9.1, wz * 0.021 + 3.3);
        double ridge = 1.0 - Math.abs(dune);
        // Fine hummocky relief so the dunes themselves are never flat between rock cups.
        double hum1 = noise.noise2(wx * 0.047 + 21.3, wz * 0.047 - 9.7);
        double humRidge = 1.0 - Math.abs(hum1);
        double hum2 = noise.noise2(wx * 0.091 - 3.1, wz * 0.091 + 14.2);
        // Broad foothill swell under mountain zones: raises the terrain smoothly so mountains grow out of highlands.
        double p = mountainPotential(x, z);
        double foothill = p * (11.0 + 5.5 * noise.noise2(x * 0.006 + 9.4, z * 0.006 - 3.6))
            + p * 2.5 * noise.noise2(x * 0.018 - 14.2, z * 0.018 + 8.7) + p * p * 3.0;
        return 70.0 + 15.0 * macro + 4.2 * hills + 2.6 * (ridge - 0.55)
            + 2.3 * (humRidge * humRidge - 0.38) + 1.15 * hum2 + foothill;
    }

    private double fbm2(double x, double y, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amplitude * noise.noise2(x * frequency, y * frequency);
            norm += amplitude;
            amplitude *= 0.5;
            frequency *= 2.0;
        }
        return sum / norm;
    }

    private int paleSandMaterial(int x, int z, double baseHeight, boolean coastalSmooth) {
        double pale = 0.62 * noise.noise2(x * 0.0072 + 51.3, z * 0.0072 - 19.1)
            + 0.22 * noise.noise2(x * 0.021 - 13.0, z * 0.021 + 7.0);
        if (coastalSmooth) {
            // No elevation bias along water shores: the base-height term would otherwise paint a systematic
            // red-sand ring at low shore elevations and pale sand higher up, following every coastline contour.
            return pale > 0.14 ? SAND : RED_SAND;
        }
        pale += 0.38 * clamp((baseHeight - 72.0) / 10.0, -1.0, 1.0);
        return pale > 0.22 ? SAND : RED_SAND;
    }

    /** Layered red / pale sandstone bands (with thin sand lenses) and gentle low-frequency undulation. */
    public int strataMaterial(int x, int y, int z) {
        double band = y
            + 3.4 * noise.noise2(x * 0.0105, z * 0.0105)
            + 1.0 * noise.noise2(x * 0.038 + 17.3, z * 0.038 - 5.1);
        int index = Math.floorMod((int) Math.floor(band), STRATA_PERIOD);
        return STRATA_LOOKUP[index];
    }

    /** Plain sandstone bands used for aprons, bases and the small desert relief (hills / rocks). */
    public int sandstoneMaterial(int x, int y, int z) {
        double band = y
            + 2.6 * noise.noise2(x * 0.013 + 5.7, z * 0.013 - 2.1)
            + 0.8 * noise.noise2(x * 0.042 - 8.3, z * 0.042 + 3.9);
        int index = Math.floorMod((int) Math.floor(band), SANDSTONE_PERIOD);
        return SANDSTONE_LOOKUP[index];
    }

    /** Formation material: simple relief and the low base stay plain sandstone, the upper body uses richer strata. */
    public int formationMaterial(Formation formation, int x, int y, int z) {
        if (formation.simple || y < formation.sandstoneBaseCut(x, z)) {
            return sandstoneMaterial(x, y, z);
        }
        return strataMaterial(x, y, z);
    }

    // ---------------------------------------------------------------------------------------------
    // Oases
    // ---------------------------------------------------------------------------------------------

    /** Oasis sites whose outer shore footprint may intersect the given box. */
    public List<Oasis> oasesNear(int minX, int minZ, int maxX, int maxZ) {
        if (!this.oasesEnabled()) {
            return new ArrayList<>();
        }
        int cellMinX = Math.floorDiv(minX - OASIS_QUERY_MARGIN, OASIS_CELL);
        int cellMaxX = Math.floorDiv(maxX + OASIS_QUERY_MARGIN, OASIS_CELL);
        int cellMinZ = Math.floorDiv(minZ - OASIS_QUERY_MARGIN, OASIS_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + OASIS_QUERY_MARGIN, OASIS_CELL);
        List<Oasis> out = new ArrayList<>();
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                Oasis oasis = oasisAt(cx, cz);
                if (oasis != null && oasis.mayAffect(minX, minZ, maxX, maxZ)) {
                    out.add(oasis);
                }
            }
        }
        if (this.borderGrid > 0) {
            // Oases are shared by the desert-like lowland fields; keep every oasis (and its rockwork) inside a single
            // biome/delegate region so another delegate (volcano/redwoods/tundra/swamp) never slices a lake at a
            // biome or chunk border.
            out.removeIf(oasis -> oasis.nearBorder(this.borderGrid, OASIS_BORDER_CLEARANCE));
        }
        if (this.oasesEnabled() && !out.isEmpty()) {
            // Giant Oasis landmarks replace everything in their footprint: small mixed-desert oases that would
            // intersect an Oasis influence radius are omitted consistently everywhere.
            out.removeIf(oasis -> OasisField.overlapsOasisInfluence(this.seed, this.borderGrid,
                oasis.centerX, oasis.centerZ, oasis.horizontalReach() + 4.0));
        }
        return out;
    }

    public Oasis oasisAt(long cellX, long cellZ) {
        if (!this.oasesEnabled()) {
            return null;
        }
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<Oasis> cached = this.oasisCache.get(key);
        if (cached == null) {
            if (this.oasisCache.size() > CACHE_LIMIT) {
                this.oasisCache.clear();
            }
            Oasis computed = computeOasis(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.oasisCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Oasis computeOasis(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, OASIS_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > OASIS_CHANCE) {
            return null;
        }
        double centerX = cellX * OASIS_CELL + OASIS_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 20.0;
        double centerZ = cellZ * OASIS_CELL + OASIS_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 20.0;
        // Mostly medium elongated ponds, with large lakes and rare very large oases.
        double sizeRoll = rng.nextDouble();
        double radius;
        if (sizeRoll < 0.46) {
            radius = 7.0 + rng.nextDouble() * 3.0;
        } else if (sizeRoll < 0.74) {
            radius = 10.0 + rng.nextDouble() * 5.0;
        } else if (sizeRoll < 0.87) {
            radius = 15.0 + rng.nextDouble() * 6.0;
        } else {
            radius = 22.0 + rng.nextDouble() * 6.0;
        }
        double aspect = 0.62 + rng.nextDouble() * 0.46;
        double angle = rng.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);

        // Lowest terrain point around the outer rim: keeps the water table enclosed by the surrounding dunes/banks.
        double minRim = Double.MAX_VALUE;
        double rimScale = radius * 1.48;
        for (int i = 0; i < 32; i++) {
            double theta = i * (Math.PI * 2.0 / 32.0);
            double u = Math.cos(theta) * rimScale;
            double v = Math.sin(theta) * rimScale * aspect;
            double px = centerX + u * cos - v * sin;
            double pz = centerZ + u * sin + v * cos;
            minRim = Math.min(minRim, baseHeightCont(px, pz));
        }
        int waterLevel = (int) Math.floor(minRim) - 1;
        double centerHeight = baseHeightCont(centerX, centerZ);
        double floorY = Math.min(waterLevel - 2.4, centerHeight - 0.6);
        return new Oasis(this, centerX, centerZ, radius, aspect, cos, sin, waterLevel, floorY, rng);
    }

    /** Oasis rock arches whose bounds intersect the given box (a subset of the nearby oases). */
    public List<OasisArch> oasisArchesNear(int minX, int minZ, int maxX, int maxZ) {
        // The old oasis rockwork (noise spurs / bank bridges) was removed together with the cup formations; oasis
        // basins now stay as clean ponds and large landmarks are built by OasisField.
        return new ArrayList<>();
    }

    /** Finds the oasis whose centre is closest to the query point, searching at most maxCellRadius grid cells. */
    public Oasis nearestOasis(int x, int z, int maxCellRadius) {
        if (!this.oasesEnabled()) {
            return null;
        }
        int baseCellX = Math.floorDiv(x, OASIS_CELL);
        int baseCellZ = Math.floorDiv(z, OASIS_CELL);
        Oasis best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Oasis oasis = oasisAt(cx, cz);
                    if (oasis == null) {
                        continue;
                    }
                    double ddx = oasis.centerX - x;
                    double ddz = oasis.centerZ - z;
                    double distance = ddx * ddx + ddz * ddz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = oasis;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning / terrain materials
    // ---------------------------------------------------------------------------------------------

    public ColumnPlan planColumn(int x, int z, List<Oasis> oases) {
        double base = baseHeight(x, z);
        Oasis active = null;
        double activeS = Double.MAX_VALUE;
        for (int i = 0; i < oases.size(); i++) {
            Oasis oasis = oases.get(i);
            double s = oasis.distance(x, z);
            if (s < OASIS_HEIGHT_INFLUENCE && s < activeS) {
                active = oasis;
                activeS = s;
            }
        }
        double height = base;
        if (active != null) {
            height = active.adjustHeight(base, activeS);
        }
        int topSolid = (int) Math.floor(height);
        int waterLevel = Integer.MIN_VALUE;
        if (active != null && activeS < OASIS_INFLUENCE) {
            int oasisWater = (int) Math.floor(active.waterLevel);
            if (topSolid < oasisWater) {
                waterLevel = oasisWater;
            }
        }

        // Exposure of strata on steep dune flanks; sampled from the smooth base height, never per-block noise.
        // The combined ocean coast ramp and sea-level crater basins are kept as smooth sand slopes instead: exposed
        // strata there read as a repeating striped pattern along every water shore, so coastal columns get a thick
        // sand cap and no strata-on-slope override.
        double gx = (baseHeight(x + 1, z) - baseHeight(x - 1, z)) * 0.5;
        double gz = (baseHeight(x, z + 1) - baseHeight(x, z - 1)) * 0.5;
        double slope = Math.sqrt(gx * gx + gz * gz);
        double rockBias = 0.10 * noise.noise2(x * 0.017 + 3.7, z * 0.017 - 8.2);
        boolean coastalSmooth = this.borderGrid > 0
            && FloatingIslandsField.combinedOceanWeight(this.seed, x, z) > 0.0;
        boolean exposedRock = active == null && !coastalSmooth && slope + rockBias > ROCK_SLOPE_THRESHOLD;

        int sandMaterial = paleSandMaterial(x, z, base, coastalSmooth);
        double capNoise = 0.5 + 0.5 * noise.noise2(x * 0.045 + 11.0, z * 0.045 - 4.0);
        int sandCapDepth = 2 + (int) Math.floor(capNoise * 2.4);
        if (coastalSmooth) {
            sandCapDepth = Math.max(sandCapDepth, 6);
        }
        return new ColumnPlan(base, height, topSolid, waterLevel, active, activeS, exposedRock, sandMaterial, sandCapDepth);
    }

    /** Material of a terrain column (ignores rock formations). Returns AIR above the terrain and WATER in oasis pools. */
    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y > plan.topSolid) {
            if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
                return WATER;
            }
            return AIR;
        }
        if (y <= MIN_Y + 3 && isBedrock(x, y, z)) {
            return BEDROCK;
        }
        if (y < STRATA_MIN_Y) {
            return STONE;
        }
        int depth = plan.topSolid - y;
        if (plan.oasis != null && plan.oasisDistance < OASIS_INFLUENCE) {
            if (plan.oasisDistance < 1.12) {
                if (depth <= 2) {
                    if (plan.oasisDistance < 0.75 && depth >= 1) {
                        return CLAY;
                    }
                    return SAND;
                }
                if (depth <= 4) {
                    return SANDSTONE;
                }
                return strataMaterial(x, y, z);
            }
            if (depth <= 2) {
                return SAND;
            }
            if (depth <= 4) {
                return SANDSTONE;
            }
            return strataMaterial(x, y, z);
        }
        if (plan.exposedRock) {
            return strataMaterial(x, y, z);
        }
        if (depth < plan.sandCapDepth) {
            return plan.sandMaterial;
        }
        return strataMaterial(x, y, z);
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

    /** Convenience sampler for previews / diagnostics. Prefer the batched generator path for real chunk builds. */
    public int materialAt(int x, int y, int z, List<Oasis> oases, List<Formation> formations) {
        ColumnPlan plan = planColumn(x, z, oases);
        int material = terrainMaterial(plan, x, y, z);
        if (material == AIR && formations != null) {
            for (int i = 0; i < formations.size(); i++) {
                if (formations.get(i).contains(x + 0.5, y + 0.5, z + 0.5)) {
                    return strataMaterial(x, y, z);
                }
            }
        }
        return material;
    }

    // ---------------------------------------------------------------------------------------------
    // Sculpted upside-down-cup formations
    // ---------------------------------------------------------------------------------------------

    /** Main formation sites. The old inverted-cup cave-network formations were removed from the desert family. */
    public Formation formationAt(long cellX, long cellZ) {
        return null;
    }

    /** Small frequent rock bumps supplying low desert relief (disabled in clean PLAIN deserts). */
    public Formation knobAt(long cellX, long cellZ) {
        if (!this.reliefEnabled()) {
            return null;
        }
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<Formation> cached = this.knobCache.get(key);
        if (cached == null) {
            if (this.knobCache.size() > CACHE_LIMIT) {
                this.knobCache.clear();
            }
            Formation computed = computeKnob(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.knobCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    /** Medium plain-sandstone hills / rock clusters scattered across the mixed desert. */
    public Formation hillAt(long cellX, long cellZ) {
        if (!this.reliefEnabled()) {
            return null;
        }
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<Formation> cached = this.hillCache.get(key);
        if (cached == null) {
            if (this.hillCache.size() > CACHE_LIMIT) {
                this.hillCache.clear();
            }
            Formation computed = computeHill(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.hillCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Formation computeFormation(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, ARCH_SALT, cellX, cellZ), 0xD1B54A32L, 0L, 0L));
        if (rng.nextDouble() > ARCH_CHANCE) {
            return null;
        }
        double centerX = cellX * ARCH_CELL + ARCH_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 20.0;
        double centerZ = cellZ * ARCH_CELL + ARCH_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 20.0;
        double potential = mountainPotential(centerX, centerZ);
        if (potential < 0.28) {
            return null;
        }

        double styleRoll = rng.nextDouble();
        FormationStyle style;
        double radiusU;
        double radiusV;
        double height;
        double topExp;
        if (styleRoll < 0.55) {
            style = FormationStyle.CUP;
            radiusU = 18.0 + rng.nextDouble() * 12.0;
            radiusV = 14.0 + rng.nextDouble() * 9.0;
            height = 24.0 + rng.nextDouble() * 16.0;
            topExp = 2.6 + rng.nextDouble() * 1.2;
        } else if (styleRoll < 0.80) {
            style = FormationStyle.FIN;
            radiusU = 25.0 + rng.nextDouble() * 11.0;
            radiusV = 9.0 + rng.nextDouble() * 5.0;
            height = 22.0 + rng.nextDouble() * 12.0;
            topExp = 2.4 + rng.nextDouble() * 0.9;
        } else {
            style = FormationStyle.MESA;
            radiusU = 22.0 + rng.nextDouble() * 12.0;
            radiusV = 17.0 + rng.nextDouble() * 11.0;
            height = 16.0 + rng.nextDouble() * 10.0;
            topExp = 3.8 + rng.nextDouble() * 1.6;
        }
        // Global size variation: small outcrops next to broad massifs.
        double ramp = 0.22 + 1.20 * Math.pow(potential, 1.35);
        double sizeScale = (0.80 + rng.nextDouble() * 0.40) * ramp;
        radiusU *= sizeScale;
        radiusV *= sizeScale;
        height *= sizeScale * 1.5;
        // Random orientation with a very gentle regional bias.
        double yaw = this.noise.noise2(centerX * 0.0020 + 4.1, centerZ * 0.0020 - 6.3) * 0.9
            + rng.nextDouble() * Math.PI;

        double baseY = baseHeightCont(centerX, centerZ);
        Cup main = new Cup(centerX, centerZ, yaw, radiusU, radiusV, height, topExp, baseY, true, rng);
        if (potential < 0.52) {
            // Transition-zone "proto mountain": a smooth plain-sandstone hill that gradually grows into a full
            // cave-network mountain as the mountain-wave amplitude rises.
            Formation proto = new Formation(this, cellX, cellZ, FormationStyle.HILL, main, new Cup[0], rng, true, false, potential);
            return overlapsOasis(proto) ? null : proto;
        }

        // 0-3 smaller sibling cups around the main one. They are merged with the main cup BEFORE noise carving,
        // so they form shoulders / attached lobes of one continuous rock volume.
        double satRoll = rng.nextDouble();
        int satCount = satRoll < 0.25 ? 0 : (satRoll < 0.65 ? 1 : (satRoll < 0.90 ? 2 : 3));
        Cup[] satellites = new Cup[satCount];
        for (int k = 0; k < satCount; k++) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double du = Math.cos(angle);
            double dv = Math.sin(angle);
            double rDirMain = 1.0 / Math.sqrt((du / radiusU) * (du / radiusU) + (dv / radiusV) * (dv / radiusV));
            double dirX = du * main.cosYaw - dv * main.sinYaw;
            double dirZ = du * main.sinYaw + dv * main.cosYaw;
            double sYaw = rng.nextDouble() * Math.PI;
            // 45% of siblings are stacked "tier" caps embedded into the flank of the main cup (they get a closed
            // underside, producing overhanging terraces / mushroom shoulders like stacked cups); the rest are
            // ground-rooted smaller cups merged at the base.
            boolean tier = rng.nextDouble() < 0.45;
            if (tier) {
                double dist = (0.25 + rng.nextDouble() * 0.35) * rDirMain;
                double scx = centerX + dirX * dist;
                double scz = centerZ + dirZ * dist;
                double level = 0.30 + rng.nextDouble() * 0.38;
                double sBaseY = baseY + height * level;
                double sHeight = height * (0.26 + rng.nextDouble() * 0.20);
                double sRadiusU = radiusU * (0.45 + rng.nextDouble() * 0.30);
                double sRadiusV = radiusV * (0.45 + rng.nextDouble() * 0.30);
                double sTopExp = 2.2 + rng.nextDouble() * 1.1;
                satellites[k] = new Cup(scx, scz, sYaw, sRadiusU, sRadiusV, sHeight, sTopExp, sBaseY, false, rng);
            } else {
                double dist = (0.48 + rng.nextDouble() * 0.40) * rDirMain;
                double scx = centerX + dirX * dist;
                double scz = centerZ + dirZ * dist;
                boolean medium = rng.nextDouble() < 0.25;
                double sHeight = medium ? 7.0 + rng.nextDouble() * 5.0 : 3.6 + rng.nextDouble() * 3.4;
                double sRadiusU = sHeight * (1.35 + rng.nextDouble() * 0.95);
                double sRadiusV = sHeight * (1.25 + rng.nextDouble() * 0.95);
                double sTopExp = 2.0 + rng.nextDouble() * 1.2;
                satellites[k] = new Cup(scx, scz, sYaw, sRadiusU, sRadiusV, sHeight, sTopExp,
                    baseHeightCont(scx, scz), true, rng);
            }
        }

        Formation formation = new Formation(this, cellX, cellZ, style, main, satellites, rng, false, false, potential);

        if (overlapsOasis(formation)) {
            return null;
        }

        formation.tuneCarving(this, rng);
        this.buildKeepMask(formation, 3);
        return formation;
    }

    /** True if the formation (cups or apron) would intrude on an oasis basin / shore. */
    private boolean overlapsOasis(Formation formation) {
        List<Oasis> oases = oasesNear((int) Math.floor(formation.minX) - 20, (int) Math.floor(formation.minZ) - 20,
            (int) Math.ceil(formation.maxX) + 20, (int) Math.ceil(formation.maxZ) + 20);
        for (int i = 0; i < oases.size(); i++) {
            Oasis oasis = oases.get(i);
            if (formation.apronThickness(oasis.centerX, oasis.centerZ) > 0.35) {
                return true;
            }
            double extra = oasis.avoidanceRadius();
            for (int c = 0; c < formation.cups.length; c++) {
                if (formation.cups[c].overlapsEllipse(oasis.centerX, oasis.centerZ, extra)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Formation computeKnob(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, KNOB_SALT, cellX, cellZ), 0xC6BC2796L, 0L, 0L));
        if (rng.nextDouble() > KNOB_CHANCE) {
            return null;
        }
        double centerX = cellX * KNOB_CELL + KNOB_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 10.0;
        double centerZ = cellZ * KNOB_CELL + KNOB_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 10.0;
        double potential = mountainPotential(centerX, centerZ);
        // Small terracotta-free rock cups: most are 2.6-5 tall, some 5-7.2, a few 7.2-9; slightly taller on highlands.
        double roll = rng.nextDouble();
        double height = (roll < 0.70 ? 2.6 + rng.nextDouble() * 2.4
            : (roll < 0.92 ? 5.0 + rng.nextDouble() * 2.2 : 7.2 + rng.nextDouble() * 1.8)) * (0.78 + 0.40 * potential);
        double radiusU = height * (1.35 + rng.nextDouble() * 0.85);
        double radiusV = height * (1.25 + rng.nextDouble() * 0.85);
        if (OasisField.overlapsOasisInfluence(this.seed, this.borderGrid, centerX, centerZ,
            Math.max(radiusU, radiusV) * 1.45 + 6.0)) {
            return null;
        }
        double topExp = 2.0 + rng.nextDouble() * 1.1;
        double yaw = rng.nextDouble() * Math.PI;
        double baseY = baseHeightCont(centerX, centerZ);
        Cup main = new Cup(centerX, centerZ, yaw, radiusU, radiusV, height, topExp, baseY, true, rng);
        Formation formation = new Formation(this, cellX, cellZ, FormationStyle.KNOB, main, new Cup[0], rng, true, true, potential);
        return overlapsOasis(formation) ? null : formation;
    }

    private Formation computeHill(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, HILL_SALT, cellX, cellZ), 0x9E3779B9L, 0L, 0L));
        double skipRoll = rng.nextDouble();
        double centerX = cellX * HILL_CELL + HILL_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 16.0;
        double centerZ = cellZ * HILL_CELL + HILL_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 16.0;
        double potential = mountainPotential(centerX, centerZ);
        if (skipRoll > Math.min(0.95, HILL_CHANCE * (0.66 + 0.78 * potential))) {
            return null;
        }
        // Medium sandstone hills / rock clusters: 5.5-9.5 tall mostly, sometimes 9.5-12.5; bigger on highlands.
        double height = (rng.nextDouble() < 0.65 ? 5.5 + rng.nextDouble() * 4.0 : 9.5 + rng.nextDouble() * 3.0)
            * (0.68 + 0.85 * potential);
        double radiusU = height * (1.25 + rng.nextDouble() * 0.75);
        double radiusV = height * (1.10 + rng.nextDouble() * 0.75);
        if (OasisField.overlapsOasisInfluence(this.seed, this.borderGrid, centerX, centerZ,
            Math.max(radiusU, radiusV) * 1.45 + 8.0)) {
            return null;
        }
        double topExp = 2.2 + rng.nextDouble() * 1.4;
        double yaw = rng.nextDouble() * Math.PI;
        double baseY = baseHeightCont(centerX, centerZ);
        Cup main = new Cup(centerX, centerZ, yaw, radiusU, radiusV, height, topExp, baseY, true, rng);
        Cup[] satellites;
        if (rng.nextDouble() < 0.35) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double sh = height * (0.45 + rng.nextDouble() * 0.25);
            double dist = 0.55 * Math.max(radiusU, radiusV);
            double scx = centerX + Math.cos(angle) * dist;
            double scz = centerZ + Math.sin(angle) * dist;
            satellites = new Cup[]{
                new Cup(scx, scz, rng.nextDouble() * Math.PI, sh * (1.25 + rng.nextDouble() * 0.60),
                    sh * (1.15 + rng.nextDouble() * 0.60), sh, 2.1 + rng.nextDouble() * 1.1,
                    baseHeightCont(scx, scz), true, rng)
            };
        } else {
            satellites = new Cup[0];
        }
        Formation formation = new Formation(this, cellX, cellZ, FormationStyle.HILL, main, satellites, rng, true, true, potential);
        return overlapsOasis(formation) ? null : formation;
    }

    private Formation computeKnobUnused(long cellX, long cellZ) {
        return null;
    }
    /** All formations (large sites + small knobs) whose bounding boxes intersect the horizontal box. */
    public List<Formation> formationsNear(int minX, int minZ, int maxX, int maxZ) {
        List<Formation> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX - ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        int cellMaxX = Math.floorDiv(maxX + ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        int cellMinZ = Math.floorDiv(minZ - ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                Formation formation = formationAt(cx, cz);
                if (formation != null && formation.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(formation);
                }
            }
        }
        int hillMinX = Math.floorDiv(minX - HILL_MARGIN, HILL_CELL);
        int hillMaxX = Math.floorDiv(maxX + HILL_MARGIN, HILL_CELL);
        int hillMinZ = Math.floorDiv(minZ - HILL_MARGIN, HILL_CELL);
        int hillMaxZ = Math.floorDiv(maxZ + HILL_MARGIN, HILL_CELL);
        for (int cx = hillMinX; cx <= hillMaxX; cx++) {
            for (int cz = hillMinZ; cz <= hillMaxZ; cz++) {
                Formation hill = hillAt(cx, cz);
                if (hill != null && hill.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(hill);
                }
            }
        }
        int knobMinX = Math.floorDiv(minX - KNOB_MARGIN, KNOB_CELL);
        int knobMaxX = Math.floorDiv(maxX + KNOB_MARGIN, KNOB_CELL);
        int knobMinZ = Math.floorDiv(minZ - KNOB_MARGIN, KNOB_CELL);
        int knobMaxZ = Math.floorDiv(maxZ + KNOB_MARGIN, KNOB_CELL);
        for (int cx = knobMinX; cx <= knobMaxX; cx++) {
            for (int cz = knobMinZ; cz <= knobMaxZ; cz++) {
                Formation knob = knobAt(cx, cz);
                if (knob != null && knob.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(knob);
                }
            }
        }
        return out;
    }

    /**
     * Only the simple ordinary relief of the Arch Desert (medium sandstone hills + small rock knobs, never the
     * large cave-network formations). Used by the Layered Plateau Desert to populate open lowlands with the same
     * mountain-free landscape as the previous biome.
     */
    public List<Formation> simpleReliefNear(int minX, int minZ, int maxX, int maxZ) {
        List<Formation> out = new ArrayList<>();
        int hillMinX = Math.floorDiv(minX - HILL_MARGIN, HILL_CELL);
        int hillMaxX = Math.floorDiv(maxX + HILL_MARGIN, HILL_CELL);
        int hillMinZ = Math.floorDiv(minZ - HILL_MARGIN, HILL_CELL);
        int hillMaxZ = Math.floorDiv(maxZ + HILL_MARGIN, HILL_CELL);
        for (int cx = hillMinX; cx <= hillMaxX; cx++) {
            for (int cz = hillMinZ; cz <= hillMaxZ; cz++) {
                Formation hill = hillAt(cx, cz);
                if (hill != null && hill.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(hill);
                }
            }
        }
        int knobMinX = Math.floorDiv(minX - KNOB_MARGIN, KNOB_CELL);
        int knobMaxX = Math.floorDiv(maxX + KNOB_MARGIN, KNOB_CELL);
        int knobMinZ = Math.floorDiv(minZ - KNOB_MARGIN, KNOB_CELL);
        int knobMaxZ = Math.floorDiv(maxZ + KNOB_MARGIN, KNOB_CELL);
        for (int cx = knobMinX; cx <= knobMaxX; cx++) {
            for (int cz = knobMinZ; cz <= knobMaxZ; cz++) {
                Formation knob = knobAt(cx, cz);
                if (knob != null && knob.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(knob);
                }
            }
        }
        return out;
    }

    /** Finds the closest large formation (ignores small knobs), searching at most maxCellRadius grid cells. */
    public Formation nearestFormation(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, ARCH_CELL);
        int baseCellZ = Math.floorDiv(z, ARCH_CELL);
        Formation best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Formation formation = formationAt(cx, cz);
                    if (formation == null) {
                        continue;
                    }
                    double ddx = formation.centerX - x;
                    double ddz = formation.centerZ - z;
                    double distance = ddx * ddx + ddz * ddz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = formation;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    /**
     * Samples which fraction of the pre-carve merged cup volume stays as rock after the noise layers carve it.
     * Only points with a positive pre-carve margin are counted, so the result is the retained fraction of the
     * actual solid body (not diluted by empty space around it).
     */
    double sampleSolidFraction(Formation formation) {
        int solid = 0;
        int total = 0;
        double stepXZ = 6.0;
        double stepY = 5.0;
        double topY = -Double.MAX_VALUE;
        for (int i = 0; i < formation.cups.length; i++) {
            Cup cup = formation.cups[i];
            double cupTop = cup.baseY + cup.height + cup.topMaxAmp;
            if (cupTop > topY) {
                topY = cupTop;
            }
        }
        for (double x = formation.minX; x <= formation.maxX; x += stepXZ) {
            for (double z = formation.minZ; z <= formation.maxZ; z += stepXZ) {
                if (!formation.inEnvelope(x, z)) {
                    continue;
                }
                int ground = (int) Math.floor(baseHeight((int) Math.floor(x), (int) Math.floor(z)));
                for (double y = ground + 2.0; y <= topY; y += stepY) {
                    double g = formation.preCarveG(x, y, z);
                    if (g <= 0.0) {
                        continue;
                    }
                    total++;
                    if (formation.solidWithG(g, x, y, z)) {
                        solid++;
                    }
                }
            }
        }
        return total == 0 ? 0.0 : solid / (double) total;
    }
    /**
     * Builds the coarse keep mask for a tuned network formation: only the largest connected rock component is
     * kept, all smaller detached islands are forbidden in {@link Formation#contains}.
     */
    void buildKeepMask(Formation formation, int step) {
        if (formation.network == null) {
            return;
        }
        double x0 = Math.floor(formation.minX);
        double y0 = Math.floor(formation.minY);
        double z0 = Math.floor(formation.minZ);
        int nx = Math.max(1, (int) Math.ceil((formation.maxX - x0) / step) + 1);
        int ny = Math.max(1, (int) Math.ceil((formation.maxY - y0) / step) + 1);
        int nz = Math.max(1, (int) Math.ceil((formation.maxZ - z0) / step) + 1);
        int size = nx * ny * nz;
        byte[] solid = new byte[size];
        for (int ix = 0; ix < nx; ix++) {
            double px = x0 + (ix + 0.5) * step;
            for (int iz = 0; iz < nz; iz++) {
                double pz = z0 + (iz + 0.5) * step;
                for (int iy = 0; iy < ny; iy++) {
                    double py = y0 + (iy + 0.5) * step;
                    double g = formation.preCarveG(px, py, pz);
                    if (g > -0.25 && formation.solidWithG(g, px, py, pz)) {
                        solid[(ix * ny + iy) * nz + iz] = 1;
                    }
                }
            }
        }
        int[] queue = new int[size];
        byte[] vis = new byte[size];
        int largestStart = -1;
        int largestSize = 0;
        for (int start = 0; start < size; start++) {
            if (solid[start] != 1 || vis[start] != 0) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = start;
            vis[start] = 1;
            int comp = 0;
            while (head < tail) {
                int cur = queue[head++];
                comp++;
                int iz = cur % nz;
                int t = cur / nz;
                int iy = t % ny;
                int ix = t / ny;
                if (ix + 1 < nx) {
                    int n = cur + ny * nz;
                    if (solid[n] == 1 && vis[n] == 0) { vis[n] = 1; queue[tail++] = n; }
                }
                if (ix > 0) {
                    int n = cur - ny * nz;
                    if (solid[n] == 1 && vis[n] == 0) { vis[n] = 1; queue[tail++] = n; }
                }
                if (iy + 1 < ny) {
                    int n = cur + nz;
                    if (solid[n] == 1 && vis[n] == 0) { vis[n] = 1; queue[tail++] = n; }
                }
                if (iy > 0) {
                    int n = cur - nz;
                    if (solid[n] == 1 && vis[n] == 0) { vis[n] = 1; queue[tail++] = n; }
                }
                if (iz + 1 < nz) {
                    int n = cur + 1;
                    if (solid[n] == 1 && vis[n] == 0) { vis[n] = 1; queue[tail++] = n; }
                }
                if (iz > 0) {
                    int n = cur - 1;
                    if (solid[n] == 1 && vis[n] == 0) { vis[n] = 1; queue[tail++] = n; }
                }
            }
            if (comp > largestSize) {
                largestSize = comp;
                largestStart = start;
            }
        }
        byte[] keep = new byte[size];
        if (largestStart >= 0) {
            int head = 0;
            int tail = 0;
            queue[tail++] = largestStart;
            keep[largestStart] = 1;
            while (head < tail) {
                int cur = queue[head++];
                int iz = cur % nz;
                int t = cur / nz;
                int iy = t % ny;
                int ix = t / ny;
                if (ix + 1 < nx) {
                    int n = cur + ny * nz;
                    if (solid[n] == 1 && keep[n] == 0) { keep[n] = 1; queue[tail++] = n; }
                }
                if (ix > 0) {
                    int n = cur - ny * nz;
                    if (solid[n] == 1 && keep[n] == 0) { keep[n] = 1; queue[tail++] = n; }
                }
                if (iy + 1 < ny) {
                    int n = cur + nz;
                    if (solid[n] == 1 && keep[n] == 0) { keep[n] = 1; queue[tail++] = n; }
                }
                if (iy > 0) {
                    int n = cur - nz;
                    if (solid[n] == 1 && keep[n] == 0) { keep[n] = 1; queue[tail++] = n; }
                }
                if (iz + 1 < nz) {
                    int n = cur + 1;
                    if (solid[n] == 1 && keep[n] == 0) { keep[n] = 1; queue[tail++] = n; }
                }
                if (iz > 0) {
                    int n = cur - 1;
                    if (solid[n] == 1 && keep[n] == 0) { keep[n] = 1; queue[tail++] = n; }
                }
            }
        }
        byte[] mask = new byte[size];
        for (int i = 0; i < size; i++) {
            if (keep[i] == 1) {
                mask[i] = 1;
            } else if (solid[i] == 1) {
                mask[i] = 2;
            }
        }
        formation.network.setKeepMask(mask, nx, ny, nz, x0, y0, z0, step);
    }
    /**
     * Coarse connectivity check used while tuning the carving: samples the final solid on a grid with the given
     * step and returns the fraction of solid samples that do not belong to the largest connected component.
     */
    double floatingFraction(Formation formation, int step) {
        int x0 = (int) Math.floor(formation.minX);
        int x1 = (int) Math.ceil(formation.maxX);
        int y0 = (int) Math.floor(formation.minY);
        int y1 = (int) Math.ceil(formation.maxY);
        int z0 = (int) Math.floor(formation.minZ);
        int z1 = (int) Math.ceil(formation.maxZ);
        int nx = Math.max(1, (x1 - x0) / step + 1);
        int ny = Math.max(1, (y1 - y0) / step + 1);
        int nz = Math.max(1, (z1 - z0) / step + 1);
        int size = nx * ny * nz;
        byte[] solid = new byte[size];
        int total = 0;
        for (int ix = 0; ix < nx; ix++) {
            double px = x0 + ix * step + 0.5;
            for (int iz = 0; iz < nz; iz++) {
                double pz = z0 + iz * step + 0.5;
                for (int iy = 0; iy < ny; iy++) {
                    double py = y0 + iy * step + 0.5;
                    if (formation.contains(px, py, pz)) {
                        solid[(ix * nz + iz) * ny + iy] = 1;
                        total++;
                    }
                }
            }
        }
        if (total == 0) {
            return 1.0;
        }
        int[] queue = new int[size];
        int largest = 0;
        for (int start = 0; start < size; start++) {
            if (solid[start] != 1) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = start;
            solid[start] = 2;
            int component = 0;
            while (head < tail) {
                int cur = queue[head++];
                component++;
                int iy = cur % ny;
                int t = cur / ny;
                int iz = t % nz;
                int ix = t / nz;
                if (ix + 1 < nx) {
                    int n = cur + nz * ny;
                    if (solid[n] == 1) { solid[n] = 2; queue[tail++] = n; }
                }
                if (ix > 0) {
                    int n = cur - nz * ny;
                    if (solid[n] == 1) { solid[n] = 2; queue[tail++] = n; }
                }
                if (iz + 1 < nz) {
                    int n = cur + ny;
                    if (solid[n] == 1) { solid[n] = 2; queue[tail++] = n; }
                }
                if (iz > 0) {
                    int n = cur - ny;
                    if (solid[n] == 1) { solid[n] = 2; queue[tail++] = n; }
                }
                if (iy + 1 < ny) {
                    int n = cur + 1;
                    if (solid[n] == 1) { solid[n] = 2; queue[tail++] = n; }
                }
                if (iy > 0) {
                    int n = cur - 1;
                    if (solid[n] == 1) { solid[n] = 2; queue[tail++] = n; }
                }
            }
            if (component > largest) {
                largest = component;
            }
        }
        return (total - largest) / (double) total;
    }
    // ---------------------------------------------------------------------------------------------
    // Value types
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(
        double baseHeight,
        double height,
        int topSolid,
        int waterLevel,
        Oasis oasis,
        double oasisDistance,
        boolean exposedRock,
        int sandMaterial,
        int sandCapDepth
    ) {
    }

    public enum FormationStyle {
        /** Rounded inverted-cup hill, the base archetype. */
        CUP,
        /** Narrow elongated massif: carve layers often punch window-like openings through it. */
        FIN,
        /** Broader, lower, flat-topped mesa with steep wavy sides. */
        MESA,
        /** Small frequent low bump / cup (3-6 blocks tall, rarely up to 10). */
        KNOB,
        /** Medium plain-sandstone hill / rock cluster filling the desert between main formations. */
        HILL
    }

    /**
     * Organic closed oasis basin: a noise-warped ellipse with an occasional sandstone rock arch spanning the water.
     * Distances are normalised elliptical radii (s = 1 at the nominal pond edge), slightly perturbed by low-frequency
     * shoreline noise so large ponds get bays and peninsulas instead of clean ellipses.
     */
    public static final class Oasis {
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        private final double cos;
        private final double sin;
        public final double waterLevel;
        public final double floorY;
        public final OasisArch arch;
        private final ArchDesertField field;
        private final SeedNoise noise;
        private final double shapeOffX;
        private final double shapeOffZ;
        private final double outerRadius;

        Oasis(ArchDesertField field, double centerX, double centerZ, double radius, double aspect, double cos, double sin,
              double waterLevel, double floorY, SiteRandom rng) {
            this.field = field;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.waterLevel = waterLevel;
            this.floorY = floorY;
            this.noise = field.noise;
            this.shapeOffX = rng.nextDouble() * 200.0 - 100.0;
            this.shapeOffZ = rng.nextDouble() * 200.0 - 100.0;
            this.outerRadius = Math.max(radius, radius * aspect) * OASIS_HEIGHT_INFLUENCE + 8.0;
            // Old bank-to-bank rockwork / noise spurs are retired (see oasisArchesNear); small basins stay clean.
            this.arch = null;
        }

        public double distance(double blockX, double blockZ) {
            return this.shapeDistance(blockX + 0.5, blockZ + 0.5);
        }

        /** Normalised shoreline distance for continuous world coordinates. */
        public double shapeDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.radius;
            double b = v / (this.radius * this.aspect);
            double rad = Math.sqrt(a * a + b * b);
            double shape = 1.0
                + 0.15 * this.noise.noise2(px * 0.080 + this.shapeOffX, pz * 0.080 + this.shapeOffZ)
                + 0.07 * this.noise.noise2(px * 0.190 + this.shapeOffX * 1.7, pz * 0.190 + this.shapeOffZ * 1.7);
            return rad * shape;
        }

        public double adjustHeight(double base, double s) {
            if (s >= OASIS_HEIGHT_INFLUENCE) {
                return base;
            }
            // Natural low sandy bank: raise low rim spots to water+1, cut high ones down to water+2.6. Up to the
            // outer shore influence the blended height never drops below water+1, so water cannot leak down a dune
            // slope; the wider outer blend returns smoothly to the original terrain outside the basin.
            double bank = Math.max(this.waterLevel, Math.min(base, this.waterLevel + 2.6));
            if (s < 0.86) {
                double t = smoothstep(0.20, 0.86, s);
                double shallowRim = this.waterLevel - 0.9;
                return this.floorY + (shallowRim - this.floorY) * t;
            }
            if (s < 1.04) {
                double t = smoothstep(0.86, 1.04, s);
                return (this.waterLevel - 0.9) + (bank - (this.waterLevel - 0.9)) * t;
            }
            double shoreFloor = Math.max(base, this.waterLevel);
            if (s < OASIS_INFLUENCE) {
                double t = smoothstep(1.04, OASIS_INFLUENCE, s);
                return bank + (shoreFloor - bank) * t;
            }
            double t = smoothstep(OASIS_INFLUENCE, OASIS_HEIGHT_INFLUENCE, s);
            return shoreFloor + (base - shoreFloor) * t;
        }

        public double avoidanceRadius() {
            return Math.max(this.radius, this.radius * this.aspect) * 1.7 + 4.0 + (this.arch != null ? 10.0 : 0.0);
        }

        /** Conservative horizontal footprint radius including outer bank and optional rockwork. */
        public double horizontalReach() {
            double reach = Math.max(this.radius, this.radius * this.aspect) * OASIS_HEIGHT_INFLUENCE + 8.0;
            if (this.arch != null) {
                reach = Math.max(reach, Math.max(
                    Math.max(Math.abs(this.arch.minX - this.centerX), Math.abs(this.arch.maxX - this.centerX)),
                    Math.max(Math.abs(this.arch.minZ - this.centerZ), Math.abs(this.arch.maxZ - this.centerZ))));
            }
            return reach;
        }

        /** True if this oasis or its rockwork would intersect a combined-world biome-border corridor. */
        public boolean nearBorder(int borderGrid, double clearance) {
            if (borderGrid <= 0) {
                return false;
            }
            return BiomeBorderField.withinBorderClearance(this.centerX, this.centerZ, borderGrid,
                this.horizontalReach() + clearance);
        }

        boolean mayAffect(int minX, int minZ, int maxX, int maxZ) {
            double closestX = clamp(this.centerX, minX, maxX + 1.0);
            double closestZ = clamp(this.centerZ, minZ, maxZ + 1.0);
            double dx = closestX - this.centerX;
            double dz = closestZ - this.centerZ;
            return dx * dx + dz * dz <= this.outerRadius * this.outerRadius;
        }
    }

    /**
     * Occasional sandstone rockwork above/over an oasis. Two kinds are chosen deterministically:
     * <ul>
     *     <li>{@link Kind#ARCH}: a complete low bridge crossing from bank to bank, following a gentle parabolic arc
     *     with a slight plan-view bow and mild noise-modulated thickness;</li>
     *     <li>{@link Kind#NOISE_SPUR}: a one-sided curved rock arm reaching from one bank over the water, whose lumpy
     *     core is surrounded by flattened anisotropic noise bands (horizontally broad, vertically thin sheets, like a
     *     small piece of Arch Desert's inverted rock scaffold) so some shelves/fins hang in the air over the pond.</li>
     * </ul>
     * Rock is only placed into open blocks (air/water), so it rests on existing banks without replacing terrain.
     */
    public static final class OasisArch {
        public enum Kind {
            ARCH,
            NOISE_SPUR
        }

        public final Kind kind;
        public final Oasis oasis;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;
        private final ArchDesertField field;
        private final SeedNoise noise;
        public final double ax;
        public final double az;
        public final double bx;
        public final double bz;
        public final double dirX;
        public final double dirZ;
        public final double length;
        public final double baseY;
        public final double rise;
        private final double fullLength;
        private final double tMax;
        private final double halfWidth;
        private final double halfHeight;
        private final double planCurve;
        private final double noiseOff1;
        private final double noiseOff2;
        private final double slabFreq;
        private final double slabWidth;
        private final double slabYScale;
        private final double slabOffX;
        private final double slabOffY;
        private final double slabOffZ;
        private final double slab2Freq;
        private final double slab2Width;
        private final double slab2YScale;
        private final double slab2Cos;
        private final double slab2Sin;
        private final double slab2OffX;
        private final double slab2OffY;
        private final double slab2OffZ;

        OasisArch(Oasis oasis, ArchDesertField field, SiteRandom rng, Kind kind) {
            this.kind = kind;
            this.oasis = oasis;
            this.field = field;
            this.noise = field.noise;
            double angle = rng.nextDouble() * Math.PI;
            double rayX = Math.cos(angle);
            double rayZ = Math.sin(angle);
            double reach = Math.max(oasis.radius, oasis.radius * oasis.aspect) * 1.7 + 4.0;
            double tA = this.findShore(oasis, rayX, rayZ, reach);
            double tB = this.findShore(oasis, -rayX, -rayZ, reach);
            double ax = oasis.centerX + rayX * tA;
            double az = oasis.centerZ + rayZ * tA;
            double bx = oasis.centerX - rayX * tB;
            double bz = oasis.centerZ - rayZ * tB;
            if (kind == Kind.NOISE_SPUR && rng.nextBoolean()) {
                double tx = ax;
                double tz = az;
                ax = bx;
                az = bz;
                bx = tx;
                bz = tz;
            }
            this.ax = ax;
            this.az = az;
            this.bx = bx;
            this.bz = bz;
            double dx = this.bx - this.ax;
            double dz = this.bz - this.az;
            this.fullLength = Math.max(1.0, Math.sqrt(dx * dx + dz * dz));
            this.dirX = dx / this.fullLength;
            this.dirZ = dz / this.fullLength;
            this.tMax = kind == Kind.NOISE_SPUR ? 0.58 + rng.nextDouble() * 0.18 : 1.0;
            this.length = this.fullLength * this.tMax;
            this.baseY = oasis.waterLevel + 0.4;
            this.rise = 4.2 + Math.min(3.2, this.length * 0.085) + rng.nextDouble() * 1.5;
            this.halfWidth = 1.15 + rng.nextDouble() * 0.65;
            this.halfHeight = 0.85 + rng.nextDouble() * 0.45;
            this.planCurve = (rng.nextBoolean() ? 1.0 : -1.0) * (1.5 + rng.nextDouble() * 2.2);
            this.noiseOff1 = rng.nextDouble() * 200.0 - 100.0;
            this.noiseOff2 = rng.nextDouble() * 200.0 - 100.0;
            this.slabFreq = 1.0 / (8.0 + rng.nextDouble() * 4.0);
            this.slabWidth = 0.19 + rng.nextDouble() * 0.11;
            this.slabYScale = 1.90 + rng.nextDouble() * 0.60;
            this.slabOffX = rng.nextDouble() * 200.0 - 100.0;
            this.slabOffY = rng.nextDouble() * 200.0 - 100.0;
            this.slabOffZ = rng.nextDouble() * 200.0 - 100.0;
            this.slab2Freq = 1.0 / (8.0 + rng.nextDouble() * 4.0);
            this.slab2Width = 0.16 + rng.nextDouble() * 0.09;
            this.slab2YScale = 2.00 + rng.nextDouble() * 0.60;
            double slabAngle = rng.nextDouble() * Math.PI;
            this.slab2Cos = Math.cos(slabAngle);
            this.slab2Sin = Math.sin(slabAngle);
            this.slab2OffX = rng.nextDouble() * 200.0 - 100.0;
            this.slab2OffY = rng.nextDouble() * 200.0 - 100.0;
            this.slab2OffZ = rng.nextDouble() * 200.0 - 100.0;
            double padW = kind == Kind.NOISE_SPUR ? this.halfWidth * 5.0 : this.halfWidth * 2.2;
            double padH = kind == Kind.NOISE_SPUR ? this.halfHeight * 3.8 : this.halfHeight * 2.2;
            double pad = Math.max(padW, padH) + Math.abs(this.planCurve) + 4.0;
            this.minX = Math.min(this.ax, this.bx) - pad;
            this.maxX = Math.max(this.ax, this.bx) + pad;
            this.minZ = Math.min(this.az, this.bz) - pad;
            this.maxZ = Math.max(this.az, this.bz) + pad;
            this.minY = this.baseY - padH - 3.0;
            this.maxY = this.baseY + this.rise * 1.5 + padH + 3.0;
        }

        private double findShore(Oasis oasis, double dx, double dz, double maxDistance) {
            for (double d = 0.5; d <= maxDistance; d += 0.25) {
                if (oasis.shapeDistance(oasis.centerX + dx * d, oasis.centerZ + dz * d) >= 1.08) {
                    return d;
                }
            }
            return maxDistance;
        }

        public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        public boolean contains(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY || pz < this.minZ || pz > this.maxZ) {
                return false;
            }
            double rx = px - this.ax;
            double rz = pz - this.az;
            double along = rx * this.dirX + rz * this.dirZ;
            double t = along / this.fullLength;
            if (t < 0.0 || t > this.tMax) {
                return false;
            }
            double u = t / this.tMax;
            double lateral = -rx * this.dirZ + rz * this.dirX
                - this.planCurve * Math.sin(Math.PI * u) * (this.kind == Kind.NOISE_SPUR ? 0.9 : 1.0);
            double s = along;
            double widthMod = 1.0 + (this.kind == Kind.NOISE_SPUR ? 0.26 : 0.16)
                * this.noise.noise2(s * 0.17 + this.noiseOff1, 0.37);
            double heightMod = 1.0 + (this.kind == Kind.NOISE_SPUR ? 0.22 : 0.14)
                * this.noise.noise2(s * 0.13 + this.noiseOff2, 4.1);
            double endDist = this.kind == Kind.NOISE_SPUR ? u : Math.min(u, 1.0 - u);
            double flare = 1.0 + (this.kind == Kind.NOISE_SPUR ? 0.22 : 0.28)
                * (1.0 - smoothstep(0.0, 0.12, endDist));
            double taper = this.kind == Kind.NOISE_SPUR ? 1.0 - 0.58 * smoothstep(0.58, 1.0, u) : 1.0;
            double hw = this.halfWidth * widthMod * flare * taper;
            double hh = this.halfHeight * heightMod * flare * taper;
            double centerY = this.kind == Kind.NOISE_SPUR
                ? this.baseY + this.rise * Math.sin(Math.PI * 0.72 * u) / Math.sin(Math.PI * 0.72)
                : this.baseY + this.rise * 4.0 * u * (1.0 - u);
            double dy = py - centerY;
            double coreW = this.kind == Kind.NOISE_SPUR ? hw * 0.64 : hw;
            double coreH = this.kind == Kind.NOISE_SPUR ? hh * 0.82 : hh;
            double radial = Math.sqrt((lateral / coreW) * (lateral / coreW) + (dy / coreH) * (dy / coreH));
            double lump = this.noise.noise3((px + this.noiseOff1) * 0.17, (py + this.noiseOff2) * 0.21,
                (pz + this.noiseOff1 * 0.7) * 0.17);
            if (radial < 1.0 + (this.kind == Kind.NOISE_SPUR ? 0.22 : 0.08) * lump) {
                return true;
            }
            if (this.kind != Kind.NOISE_SPUR) {
                return false;
            }
            // Flattened anisotropic noise sheets: two crossing families, broad horizontally and thin vertically
            // (y frequency scaled up), enveloping the thin curved anchor rib like a small Arch Desert scaffold.
            double envW = this.halfWidth * 4.8 * flare * taper;
            double envH = this.halfHeight * 3.4 * flare * taper;
            double env = (lateral / envW) * (lateral / envW) + (dy / envH) * (dy / envH);
            if (env >= 1.0) {
                return false;
            }
            double sheet1 = this.noise.noise3(
                (px + this.slabOffX) * this.slabFreq,
                (py + this.slabOffY) * this.slabFreq * this.slabYScale,
                (pz + this.slabOffZ) * this.slabFreq);
            if (Math.abs(sheet1) < this.slabWidth) {
                return true;
            }
            double rx2 = px * this.slab2Cos + pz * this.slab2Sin;
            double rz2 = -px * this.slab2Sin + pz * this.slab2Cos;
            double sheet2 = this.noise.noise3(
                (rx2 + this.slab2OffX) * this.slab2Freq,
                (py + this.slab2OffY) * this.slab2Freq * this.slab2YScale,
                (rz2 + this.slab2OffZ) * this.slab2Freq);
            return Math.abs(sheet2) < this.slab2Width;
        }

        public int material(int x, int y, int z) {
            return this.field.strataMaterial(x, y, z);
        }
    }

    /**
     * One upside-down-cup primitive. The footprint is an ellipse that shrinks with height like a rounded cup.
     * Its top is displaced by waves along local u and v (plus diagonal waves), and each of the four sides
     * (+u, -u, +v, -v) is displaced by wave noise over (tangential coordinate, height).
     */
    static final class Cup {
        private static final int SIDE_COUNT = 4;
        private static final int SIDE_TERMS = 3;

        final double centerX;
        final double centerZ;
        final double yaw;
        final double cosYaw;
        final double sinYaw;
        final double radiusU;
        final double radiusV;
        final double height;
        final double topExp;
        final double baseY;
        /** Ground-rooted cups continue their footprint down forever (buried skirt); tier cups close below baseY. */
        final boolean rooted;
        /** Characteristic size used to normalise the pre-noise boundary margin into a 0..1+ volume field. */
        final double charSize;

        private final int topN = 4;
        private final double[] topAmp = new double[4];
        private final double[] topKu = new double[4];
        private final double[] topKv = new double[4];
        private final double[] topPh = new double[4];
        final double topMaxAmp;

        private final double[] sideBias = new double[SIDE_COUNT];
        private final double[][] sideAmp = new double[SIDE_COUNT][SIDE_TERMS];
        private final double[][] sideKT = new double[SIDE_COUNT][SIDE_TERMS];
        private final double[][] sideKY = new double[SIDE_COUNT][SIDE_TERMS];
        private final double[][] sidePh = new double[SIDE_COUNT][SIDE_TERMS];
        final double sideOutU;
        final double sideOutV;
        final double extent;

        Cup(double centerX, double centerZ, double yaw, double radiusU, double radiusV,
            double height, double topExp, double baseY, boolean rooted, SiteRandom rng) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.yaw = yaw;
            this.cosYaw = Math.cos(yaw);
            this.sinYaw = Math.sin(yaw);
            this.radiusU = radiusU;
            this.radiusV = radiusV;
            this.height = height;
            this.topExp = topExp;
            this.baseY = baseY;
            this.rooted = rooted;
            this.charSize = Math.max(1.0, Math.min(Math.min(radiusU, radiusV), height));
            double twoPi = Math.PI * 2.0;

            // Top waves: one along u, one along v, two diagonal waves with different wavelengths.
            double topUnit = height * (0.055 + rng.nextDouble() * 0.055);
            double topMax = 0.0;
            for (int i = 0; i < this.topN; i++) {
                double amp;
                double ku;
                double kv;
                if (i == 0) {
                    amp = topUnit * (0.8 + rng.nextDouble() * 0.8);
                    double lambda = 10.0 + rng.nextDouble() * 22.0;
                    ku = (rng.nextBoolean() ? 1.0 : -1.0) * twoPi / lambda;
                    kv = 0.0;
                } else if (i == 1) {
                    amp = topUnit * (0.8 + rng.nextDouble() * 0.8);
                    double lambda = 10.0 + rng.nextDouble() * 22.0;
                    ku = 0.0;
                    kv = (rng.nextBoolean() ? 1.0 : -1.0) * twoPi / lambda;
                } else {
                    double angle = rng.nextDouble() * twoPi;
                    double lambda = i == 2 ? 12.0 + rng.nextDouble() * 20.0 : 7.0 + rng.nextDouble() * 10.0;
                    amp = topUnit * (i == 2 ? 0.6 + rng.nextDouble() * 0.8 : 0.25 + rng.nextDouble() * 0.45);
                    ku = Math.cos(angle) * twoPi / lambda;
                    kv = Math.sin(angle) * twoPi / lambda;
                }
                this.topAmp[i] = amp;
                this.topKu[i] = ku;
                this.topKv[i] = kv;
                this.topPh[i] = rng.nextDouble() * twoPi;
                topMax += amp;
            }
            this.topMaxAmp = topMax;

            // Four independent side waves so each side bulges, pinches and overhangs on its own.
            double minRadius = Math.min(radiusU, radiusV);
            double sideScale = 0.65 + rng.nextDouble() * 0.75;
            double sideAmpUnit = 0.18 + 0.05 * Math.min(minRadius, 28.0);
            for (int s = 0; s < SIDE_COUNT; s++) {
                double tangentRadius = s < 2 ? radiusU : radiusV;
                this.sideBias[s] = (rng.nextDouble() * 2.0 - 1.0) * (0.06 + rng.nextDouble() * 0.12) * tangentRadius;
                for (int k = 0; k < SIDE_TERMS; k++) {
                    this.sideAmp[s][k] = sideScale * sideAmpUnit * (0.55 + rng.nextDouble() * 0.75);
                    double lambdaT = 9.0 + rng.nextDouble() * 18.0;
                    double lambdaY = 8.0 + rng.nextDouble() * 16.0;
                    this.sideKT[s][k] = (rng.nextBoolean() ? 1.0 : -1.0) * twoPi / lambdaT;
                    this.sideKY[s][k] = (rng.nextBoolean() ? 1.0 : -1.0) * twoPi / lambdaY;
                    this.sidePh[s][k] = rng.nextDouble() * twoPi;
                }
            }
            this.sideOutU = Math.max(0.0, Math.max(sideMaxOut(0), sideMaxOut(1)));
            this.sideOutV = Math.max(0.0, Math.max(sideMaxOut(2), sideMaxOut(3)));
            this.extent = Math.max(radiusU + this.sideOutU, radiusV + this.sideOutV);
        }

        private double sideMaxOut(int side) {
            double sum = this.sideBias[side];
            for (int k = 0; k < SIDE_TERMS; k++) {
                sum += this.sideAmp[side][k];
            }
            return sum;
        }

        /**
         * Signed pre-noise boundary margin in blocks: positive inside the deformed cup. Points clearly outside the
         * reach ellipse (with the noise allowance taken into account) return a large negative value.
         */
        double margin(double px, double py, double pz, double noiseAllowance) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cosYaw + dz * this.sinYaw;
            double v = -dx * this.sinYaw + dz * this.cosYaw;
            double qx = u / (this.radiusU + this.sideOutU + noiseAllowance);
            double qy = v / (this.radiusV + this.sideOutV + noiseAllowance);
            if (qx * qx + qy * qy > 1.0) {
                return -1.0e9;
            }

            double top = 0.0;
            for (int i = 0; i < this.topN; i++) {
                top += this.topAmp[i] * Math.sin(this.topKu[i] * u + this.topKv[i] * v + this.topPh[i]);
            }
            double hy = py - this.baseY;
            double t = (hy - top) / this.height;
            if (t >= 1.0 || (!this.rooted && t <= -1.0)) {
                return -1.0e9;
            }
            double rx;
            double ry;
            if (t <= 0.0 && this.rooted) {
                rx = this.radiusU;
                ry = this.radiusV;
            } else {
                double tt = t < 0.0 ? -t : t;
                double tp = Math.pow(tt, this.topExp);
                double s = Math.pow(1.0 - tp, 1.0 / this.topExp);
                if (s <= 1.0e-4) {
                    return -1.0e9;
                }
                rx = this.radiusU * s;
                ry = this.radiusV * s;
            }

            double len = Math.sqrt(u * u + v * v);
            double margin;
            double side = 0.0;
            if (len < 1.0e-6) {
                margin = Math.min(rx, ry);
            } else {
                double un = u / rx;
                double vn = v / ry;
                double rho = Math.sqrt(un * un + vn * vn);
                double du = u / len;
                double dv = v / len;
                double a = du / rx;
                double c = dv / ry;
                double rDir = 1.0 / Math.sqrt(a * a + c * c);
                margin = rDir * (1.0 - rho);

                double nn = Math.sqrt(un * un + vn * vn);
                double cu = un / nn;
                double sv = vn / nn;
                double wpu = cu > 0.0 ? cu : 0.0;
                double wmu = cu < 0.0 ? -cu : 0.0;
                double wpv = sv > 0.0 ? sv : 0.0;
                double wmv = sv < 0.0 ? -sv : 0.0;
                double wsum = wpu + wmu + wpv + wmv;
                if (wpu > 0.0) {
                    side += wpu * (this.sideBias[0] + evalSide(0, v, hy));
                }
                if (wmu > 0.0) {
                    side += wmu * (this.sideBias[1] + evalSide(1, v, hy));
                }
                if (wpv > 0.0) {
                    side += wpv * (this.sideBias[2] + evalSide(2, u, hy));
                }
                if (wmv > 0.0) {
                    side += wmv * (this.sideBias[3] + evalSide(3, u, hy));
                }
                side /= wsum;
            }
            double b = margin + side;
            if (t > 0.0) {
                double topMargin = this.height * (1.0 - t);
                if (topMargin < b) {
                    b = topMargin;
                }
            } else if (!this.rooted) {
                double bottomMargin = this.height * (1.0 + t);
                if (bottomMargin < b) {
                    b = bottomMargin;
                }
            }
            return b;
        }

        private double evalSide(int side, double tangent, double hy) {
            double sum = 0.0;
            for (int k = 0; k < SIDE_TERMS; k++) {
                sum += this.sideAmp[side][k]
                    * Math.sin(this.sideKT[side][k] * tangent + this.sideKY[side][k] * hy + this.sidePh[side][k]);
            }
            return sum;
        }

        /** True if the point falls inside this cup's reach ellipse (no noise allowance). */
        boolean reachContains(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cosYaw + dz * this.sinYaw;
            double v = -dx * this.sinYaw + dz * this.cosYaw;
            double qx = u / (this.radiusU + this.sideOutU);
            double qy = v / (this.radiusV + this.sideOutV);
            return qx * qx + qy * qy <= 1.0;
        }

        /** Horizontal distance from the point to this cup's base footprint ellipse (0 inside, positive outside). */
        double outsideDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cosYaw + dz * this.sinYaw;
            double v = -dx * this.sinYaw + dz * this.cosYaw;
            double qx = u / this.radiusU;
            double qy = v / this.radiusV;
            if (qx * qx + qy * qy <= 1.0) {
                return 0.0;
            }
            double len = Math.sqrt(u * u + v * v);
            if (len < 1.0e-9) {
                return 0.0;
            }
            double du = u / len;
            double dv = v / len;
            double a = du / this.radiusU;
            double c = dv / this.radiusV;
            double rDir = 1.0 / Math.sqrt(a * a + c * c);
            return len - rDir;
        }

        boolean overlapsEllipse(double px, double pz, double extra) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cosYaw + dz * this.sinYaw;
            double v = -dx * this.sinYaw + dz * this.cosYaw;
            double ex = this.radiusU + this.sideOutU + extra;
            double ey = this.radiusV + this.sideOutV + extra;
            return (u / ex) * (u / ex) + (v / ey) * (v / ey) < 1.0;
        }
    }

    /**
     * One sculpted rock formation: a main cup plus optional sibling cups merged at the solid level before the
     * shared three-layer spatial noise carves / refills the volume.
     */
    public static final class Formation {
        public final long cellX;
        public final long cellZ;
        public final FormationStyle style;
        public final double centerX;
        public final double centerZ;
        public final double yaw;
        public final double radiusU;
        public final double radiusV;
        public final double height;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;
        public final boolean simple;
        /** True only for the ordinary lowland hill/knob relief shared by both desert variants. */
        public final boolean ordinaryRelief;
        /** World height below which this formation is built from plain sandstone to blend into the desert. */
        public final double sandstoneBaseY;
        /** Horizontal width and height of the smooth sandstone apron that spreads the base into the terrain. */
        public final double apronWidth;
        public final double apronHeight;
        /** Main cup's horizontal reach including side waves (display / preview helpers). */
        public final double reachU;
        public final double reachV;

        final Cup[] cups;
        private final SeedNoise noise;
        private final SculptLayers sculpt;
        private final NetworkLayers network;
        private final double apronFreq;
        private final double apronOffX;
        private final double apronOffZ;
        private final double apronReach;
        private double carveStrength;
        private double carveOffset;

        Formation(ArchDesertField field, long cellX, long cellZ, FormationStyle style,
                  Cup main, Cup[] satellites, SiteRandom rng, boolean simple, boolean ordinaryRelief, double potential) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.style = style;
            this.simple = simple;
            this.ordinaryRelief = ordinaryRelief;
            this.sandstoneBaseY = main.baseY + main.height * (0.14 + 0.34 * (1.0 - clamp(potential, 0.0, 1.0)));
            this.centerX = main.centerX;
            this.centerZ = main.centerZ;
            this.yaw = main.yaw;
            this.radiusU = main.radiusU;
            this.radiusV = main.radiusV;
            this.height = main.height;
            this.cups = new Cup[1 + satellites.length];
            this.cups[0] = main;
            System.arraycopy(satellites, 0, this.cups, 1, satellites.length);
            this.noise = field.noise;

            double baseScale = 0.5 * (main.radiusU + main.radiusV);
            double sculptScale = baseScale;
            if (simple) {
                sculptScale *= style == FormationStyle.HILL ? 0.85 : 0.62;
            }
            this.sculpt = new SculptLayers(rng, sculptScale);
            this.network = simple ? null : new NetworkLayers(rng, baseScale);
            if (simple) {
                if (style == FormationStyle.HILL) {
                    this.carveStrength = 0.75 + rng.nextDouble() * 0.45;
                    this.carveOffset = 0.12 + rng.nextDouble() * 0.12;
                } else {
                    this.carveStrength = 0.25 + rng.nextDouble() * 0.25;
                    this.carveOffset = 0.04 + rng.nextDouble() * 0.07;
                }
            } else {
                this.carveStrength = 1.75 + rng.nextDouble() * 1.0;
                this.carveOffset = 0.35 + rng.nextDouble() * 0.25;
            }
            // Smooth apron that spreads the base into the surrounding terrain. Larger for main massifs, smaller for
            // relief hills and tiny rock cups; always terracotta-free sandstone material.
            double pot = clamp(potential, 0.0, 1.0);
            if (style == FormationStyle.HILL) {
                double apronScale = 0.75 + 0.65 * pot;
                this.apronWidth = (8.0 + rng.nextDouble() * 8.0) * apronScale;
                this.apronHeight = (2.5 + rng.nextDouble() * 3.0) * apronScale;
                this.apronFreq = 1.0 / (6.0 + rng.nextDouble() * 6.0);
            } else if (style == FormationStyle.KNOB) {
                double apronScale = 0.85 + 0.35 * pot;
                this.apronWidth = (4.0 + rng.nextDouble() * 4.0) * apronScale;
                this.apronHeight = (1.2 + rng.nextDouble() * 1.5) * apronScale;
                this.apronFreq = 1.0 / (4.0 + rng.nextDouble() * 4.0);
            } else {
                double apronScale = 0.82 + 0.36 * pot;
                this.apronWidth = (16.0 + rng.nextDouble() * 12.0) * apronScale;
                this.apronHeight = (4.5 + rng.nextDouble() * 4.5) * apronScale;
                this.apronFreq = 1.0 / (10.0 + rng.nextDouble() * 10.0);
            }
            this.apronOffX = rng.nextDouble() * 200.0 - 100.0;
            this.apronOffZ = rng.nextDouble() * 200.0 - 100.0;
            this.apronReach = this.apronWidth * 1.35 + 3.0;

            // Rock is confined to the merged cups (no additive growth outside), so the bounding boxes only need a
            // small safety margin around the wave-deformed cup extents.
            double boundsAdd = 3.0;
            double bx0 = Double.MAX_VALUE;
            double bx1 = -Double.MAX_VALUE;
            double bz0 = Double.MAX_VALUE;
            double bz1 = -Double.MAX_VALUE;
            double by0 = Double.MAX_VALUE;
            double by1 = -Double.MAX_VALUE;
            for (int i = 0; i < this.cups.length; i++) {
                Cup cup = this.cups[i];
                double r = cup.extent + boundsAdd + this.apronReach;
                bx0 = Math.min(bx0, cup.centerX - r);
                bx1 = Math.max(bx1, cup.centerX + r);
                bz0 = Math.min(bz0, cup.centerZ - r);
                bz1 = Math.max(bz1, cup.centerZ + r);
                if (cup.rooted) {
                    by0 = Math.min(by0, cup.baseY - 30.0);
                } else {
                    by0 = Math.min(by0, cup.baseY - cup.height - cup.topMaxAmp - boundsAdd);
                }
                by1 = Math.max(by1, cup.baseY + cup.height + cup.topMaxAmp + boundsAdd);
            }
            this.minX = bx0;
            this.maxX = bx1;
            this.minZ = bz0;
            this.maxZ = bz1;
            this.minY = by0;
            this.maxY = by1;
            this.reachU = main.extent + boundsAdd + this.apronReach;
            this.reachV = main.extent + boundsAdd + this.apronReach;
        }

        public int cupCount() {
            return this.cups.length;
        }

        /** Fraction of the pre-carve cup volume that stays solid after the noise layers carve it. */
        public double solidFraction(ArchDesertField field) {
            return field.sampleSolidFraction(this);
        }

        public boolean intersectsXZ(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        /** Wavy height below which this formation shows plain sandstone instead of the richer layered strata. */
        public double sandstoneBaseCut(double x, double z) {
            return this.sandstoneBaseY + 2.5 * this.noise.noise2(x * 0.03 + 4.1, z * 0.03 - 7.3);
        }

        /**
         * Extra thickness (blocks) added smoothly above local terrain around the cups to form the spreading apron.
         * Evaluated per column in the generator; returns 0 far from the formation.
         */
        public double apronThickness(double px, double pz) {
            double dOut = Double.MAX_VALUE;
            for (int i = 0; i < this.cups.length; i++) {
                double d = this.cups[i].outsideDistance(px, pz);
                if (d < dOut) {
                    dOut = d;
                }
            }
            if (dOut < 0.0) {
                dOut = 0.0;
            }
            if (dOut >= this.apronWidth * 1.5) {
                return 0.0;
            }
            double n1 = this.noise.noise2((px + this.apronOffX) * this.apronFreq, (pz + this.apronOffZ) * this.apronFreq);
            double n2 = this.noise.noise2((px - this.apronOffZ) * this.apronFreq * 2.6 + 17.3,
                (pz + this.apronOffX) * this.apronFreq * 2.6 - 5.1);
            double localWidth = this.apronWidth * (0.78 + 0.45 * n1 + 0.20 * n2);
            double minWidth = this.apronWidth * 0.25;
            if (localWidth < minWidth) {
                localWidth = minWidth;
            }
            double t = dOut / localWidth;
            if (t >= 1.0) {
                return 0.0;
            }
            double f = 1.0 - t;
            f = f * f * (3.0 - 2.0 * f);
            double lobes = clamp(0.72 + 0.36 * n2, 0.35, 1.15);
            return this.apronHeight * f * lobes;
        }

        boolean inEnvelope(double px, double pz) {
            for (int i = 0; i < this.cups.length; i++) {
                if (this.cups[i].reachContains(px, pz)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Normalised pre-carve volume field: positive inside the merged cup union (about 1 near a cup core,
         * larger in very thick cores), zero at the deformed cup boundary, negative outside.
         */
        double preCarveG(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY || pz < this.minZ || pz > this.maxZ) {
                return -1.0e9;
            }
            double g = -1.0e9;
            for (int i = 0; i < this.cups.length; i++) {
                Cup cup = this.cups[i];
                double b = cup.margin(px, py, pz, 6.0);
                if (b > -1.0e8) {
                    double normalized = b / cup.charSize;
                    if (normalized > g) {
                        g = normalized;
                    }
                }
            }
            return g;
        }

        boolean solidWithG(double g, double px, double py, double pz) {
            if (this.network != null) {
                return this.network.isRock(this.noise, g, px, py, pz);
            }
            double n = this.sculpt.value(this.noise, px, py, pz);
            return g > this.carveOffset + this.carveStrength * n;
        }

        /**
         * Solid test for a world-space point. Rock exists only inside the merged cups (g > -0.25 tolerance), so
         * noise cannot create detached floating masses outside the body. Main formations use the inverted network
         * scaffold; simple hills/knobs use SculptLayers.
         */
        public boolean contains(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY || pz < this.minZ || pz > this.maxZ) {
                return false;
            }
            double g = this.preCarveG(px, py, pz);
            if (g <= -0.25) {
                return false;
            }
            if (this.network != null && this.network.isForbidden(px, py, pz)) {
                return false;
            }
            return this.solidWithG(g, px, py, pz);
        }

        void tuneCarving(ArchDesertField field, SiteRandom rng) {
            if (this.simple || this.network == null) {
                return;
            }
            double bestScore = Double.MAX_VALUE;
            double[] bestState = this.network.snapshot();
            for (int outer = 0; outer < 10; outer++) {
                double bestShift = this.network.shift;
                double bestError = Double.MAX_VALUE;
                for (int attempt = 0; attempt < 8; attempt++) {
                    double fraction = field.sampleSolidFraction(this);
                    double error = Math.abs(fraction - TARGET_SOLID_FRACTION);
                    if (error < bestError) {
                        bestError = error;
                        bestShift = this.network.shift;
                    }
                    if (fraction >= MIN_SOLID_FRACTION && fraction <= MAX_SOLID_FRACTION) {
                        break;
                    }
                    double adjust = clamp((fraction - TARGET_SOLID_FRACTION) * 0.9, -0.045, 0.045);
                    if (adjust > -0.006 && adjust < 0.006) {
                        adjust = fraction > TARGET_SOLID_FRACTION ? 0.006 : -0.006;
                    }
                    this.network.shift = clamp(this.network.shift + adjust, -0.14, 0.42);
                }
                this.network.shift = bestShift;
                double fraction = field.sampleSolidFraction(this);
                double floating = field.floatingFraction(this, 3);
                boolean inRange = fraction >= MIN_SOLID_FRACTION && fraction <= MAX_SOLID_FRACTION;
                double score = (inRange ? 0.0 : 10.0 + Math.abs(fraction - TARGET_SOLID_FRACTION)) + floating;
                if (score < bestScore) {
                    bestScore = score;
                    bestState = this.network.snapshot();
                }
                if (inRange && floating <= 0.004) {
                    return;
                }
                this.network.randomizeOffsets(rng);
            }
            this.network.restore(bestState);
        }
    }

    /**
     * Inverted "cave network as rock" generator used for the main formations.
     *
     * <p>Instead of carving tunnels out of a solid cup, the available-space envelope (union of cups, g &gt; 0) only
     * limits where rock may exist. Inside it, everything is built as solid rock wherever a large-scale anisotropic
     * noise scaffold says so:
     * <ul>
     *     <li>2-3 families of horizontally stretched, vertically compressed noise bands |n| &lt; w: each band is a
     *     wavy rock sheet; their union forms one connected 3D lattice with large horizontally-elongated air pockets
     *     ("caves") between the sheets;</li>
     *     <li>a low-frequency mask gates the allowed-space boundary (irregular, not a clean cup rim) and opens rare
     *     large subtractive windows that cut through the scaffold;</li>
     *     <li>medium additive and fine noise layers were removed to keep forms broad and clean; the legacy fields
     *     are still randomized/snapshotted for tuning state compatibility but are not evaluated;</li>
     *     <li>{@link #shift} is the global density control tuned to hit the desired rock / air ratio, and
     *     {@link #keepMask} forbids detached components after tuning.</li>
     * </ul>
     */
    static final class NetworkLayers {
        static final int MAX_FAMILIES = 3;
        final int families;
        final double[] freq = new double[MAX_FAMILIES];
        final double[] yScale = new double[MAX_FAMILIES];
        final double[] cos = new double[MAX_FAMILIES];
        final double[] sin = new double[MAX_FAMILIES];
        final double[] width = new double[MAX_FAMILIES];
        final double[] offX = new double[MAX_FAMILIES];
        final double[] offY = new double[MAX_FAMILIES];
        final double[] offZ = new double[MAX_FAMILIES];

        final double addFreq;
        final double addY;
        final double addCos;
        final double addSin;
        final double addWidth;
        final double[] addOff = new double[3];

        final double carveFreq;
        final double carveY;
        final double carveCos;
        final double carveSin;
        final double carveWidth;
        final double[] carveOff = new double[3];
        final double carveMaskFreq;
        final double carveMaskThreshold;
        final double[] carveMaskOff = new double[3];

        final double fineFreq;
        final double fineY;
        final double fineAmp;
        final double[] fineOff = new double[3];

        double shift;
        // Coarse keep mask built after tuning: 0 = empty, 1 = main connected component, 2 = detached fragment
        // (forbidden). It removes floating chunks left over from the noise scaffold.
        byte[] keepMask;
        int keepNx;
        int keepNy;
        int keepNz;
        double keepX0;
        double keepY0;
        double keepZ0;
        double keepStep;

        NetworkLayers(SiteRandom rng, double size) {
            this.families = rng.nextDouble() < 0.30 ? 3 : 2;
            for (int i = 0; i < this.families; i++) {
                double horiz = clamp(size * (1.45 + rng.nextDouble() * 0.85), 34.0, 74.0);
                this.freq[i] = 1.0 / horiz;
                this.yScale[i] = 1.90 + rng.nextDouble() * 0.55;
                double angle = rng.nextDouble() * Math.PI * 2.0;
                this.cos[i] = Math.cos(angle);
                this.sin[i] = Math.sin(angle);
                this.width[i] = 0.125 + rng.nextDouble() * 0.055;
            }
            double addHoriz = clamp(size * (0.55 + rng.nextDouble() * 0.30), 12.0, 26.0);
            this.addFreq = 1.0 / addHoriz;
            this.addY = 1.35 + rng.nextDouble() * 0.45;
            double addAngle = rng.nextDouble() * Math.PI * 2.0;
            this.addCos = Math.cos(addAngle);
            this.addSin = Math.sin(addAngle);
            this.addWidth = 0.055 + rng.nextDouble() * 0.045;

            double carveHoriz = clamp(size * (0.80 + rng.nextDouble() * 0.45), 22.0, 44.0);
            this.carveFreq = 1.0 / carveHoriz;
            this.carveY = 1.40 + rng.nextDouble() * 0.30;
            double carveAngle = rng.nextDouble() * Math.PI * 2.0;
            this.carveCos = Math.cos(carveAngle);
            this.carveSin = Math.sin(carveAngle);
            this.carveWidth = 0.065 + rng.nextDouble() * 0.045;
            this.carveMaskFreq = 1.0 / clamp(size * (1.30 + rng.nextDouble() * 0.80), 30.0, 70.0);
            this.carveMaskThreshold = 0.06 + rng.nextDouble() * 0.10;

            this.fineFreq = 1.0 / (6.0 + rng.nextDouble() * 4.0);
            this.fineY = 1.20 + rng.nextDouble() * 0.40;
            this.fineAmp = 0.018 + rng.nextDouble() * 0.014;

            this.randomizeOffsets(rng);
            this.shift = 0.0;
        }

        void randomizeOffsets(SiteRandom rng) {
            for (int i = 0; i < MAX_FAMILIES; i++) {
                this.offX[i] = rng.nextDouble() * 320.0 - 160.0;
                this.offY[i] = rng.nextDouble() * 320.0 - 160.0;
                this.offZ[i] = rng.nextDouble() * 320.0 - 160.0;
            }
            for (int i = 0; i < 3; i++) {
                this.addOff[i] = rng.nextDouble() * 320.0 - 160.0;
                this.carveOff[i] = rng.nextDouble() * 320.0 - 160.0;
                this.carveMaskOff[i] = rng.nextDouble() * 320.0 - 160.0;
                this.fineOff[i] = rng.nextDouble() * 320.0 - 160.0;
            }
        }

        double[] snapshot() {
            double[] out = new double[MAX_FAMILIES * 3 + 12 + 1];
            int k = 0;
            for (int i = 0; i < MAX_FAMILIES; i++) {
                out[k++] = this.offX[i];
                out[k++] = this.offY[i];
                out[k++] = this.offZ[i];
            }
            for (int i = 0; i < 3; i++) {
                out[k++] = this.addOff[i];
                out[k++] = this.carveOff[i];
                out[k++] = this.carveMaskOff[i];
                out[k++] = this.fineOff[i];
            }
            out[k] = this.shift;
            return out;
        }

        void restore(double[] state) {
            int k = 0;
            for (int i = 0; i < MAX_FAMILIES; i++) {
                this.offX[i] = state[k++];
                this.offY[i] = state[k++];
                this.offZ[i] = state[k++];
            }
            for (int i = 0; i < 3; i++) {
                this.addOff[i] = state[k++];
                this.carveOff[i] = state[k++];
                this.carveMaskOff[i] = state[k++];
                this.fineOff[i] = state[k++];
            }
            this.shift = state[k];
        }

        void setKeepMask(byte[] mask, int nx, int ny, int nz, double x0, double y0, double z0, double step) {
            this.keepMask = mask;
            this.keepNx = nx;
            this.keepNy = ny;
            this.keepNz = nz;
            this.keepX0 = x0;
            this.keepY0 = y0;
            this.keepZ0 = z0;
            this.keepStep = step;
        }

        boolean isForbidden(double px, double py, double pz) {
            if (this.keepMask == null) {
                return false;
            }
            int ix = (int) Math.floor((px - this.keepX0) / this.keepStep);
            int iy = (int) Math.floor((py - this.keepY0) / this.keepStep);
            int iz = (int) Math.floor((pz - this.keepZ0) / this.keepStep);
            if (ix < 0 || ix >= this.keepNx || iy < 0 || iy >= this.keepNy || iz < 0 || iz >= this.keepNz) {
                return false;
            }
            return this.keepMask[(ix * this.keepNy + iy) * this.keepNz + iz] == 2;
        }

        boolean isRock(SeedNoise noise, double g, double x, double y, double z) {
            // 1. Large scaffold: union of a few big horizontally stretched, vertically compressed rock sheets.
            double base = -1.0e9;
            for (int i = 0; i < this.families; i++) {
                double f = this.freq[i];
                double u = (x * this.cos[i] + z * this.sin[i] + this.offX[i]) * f;
                double v = (-x * this.sin[i] + z * this.cos[i] + this.offZ[i]) * f;
                double n = noise.noise3(u, (y + this.offY[i]) * f * this.yScale[i], v);
                double s = this.width[i] - Math.abs(n);
                if (s > base) {
                    base = s;
                }
            }
            double score = base;

            // Low-frequency mask drives both the irregular allowed-space gate and the sparse carving windows.
            double mask = noise.noise3(
                (x + this.carveMaskOff[0]) * this.carveMaskFreq,
                (y + this.carveMaskOff[1]) * this.carveMaskFreq * 1.2,
                (z + this.carveMaskOff[2]) * this.carveMaskFreq);
            if (g <= 0.03 + 0.22 * mask) {
                return false;
            }

            // 2. Large sparse subtractive windows cut through the scaffold (medium layers and fine ragged noise
            // were removed to keep the forms broad and clean).
            if (mask > this.carveMaskThreshold) {
                double cx = (x * this.carveCos + z * this.carveSin + this.carveOff[0]) * this.carveFreq;
                double cz = (-x * this.carveSin + z * this.carveCos + this.carveOff[2]) * this.carveFreq;
                double cn = noise.noise3(cx, (y + this.carveOff[1]) * this.carveFreq * this.carveY, cz);
                double cut = this.carveWidth - Math.abs(cn);
                if (cut > 0.0) {
                    score -= cut;
                }
            }
            return score > this.shift;
        }
    }
    /**
     * Three spatial noise layers used for simple relief (hills and knobs): large undulation, medium ribs and a
     * very small surface term. Returns large + 0.28*mid + 0.05*small; positive noise carves, negative noise keeps rock.
     */
    static final class SculptLayers {
        final double freqLarge;
        final double freqMid;
        final double freqSmall;
        /** Vertical anisotropy: large/medium outer carving layers are stretched horizontally. */
        final double largeY;
        final double midY;
        double offX;
        double offY;
        double offZ;

        SculptLayers(SiteRandom rng, double scaleRef) {
            double waveScale = clamp(scaleRef / 18.0, 0.32, 1.0);
            double largeWave = (26.0 + rng.nextDouble() * 16.0) * Math.max(0.32, waveScale);
            double midWave = (11.0 + rng.nextDouble() * 6.0) * Math.max(0.45, waveScale);
            double smallWave = (4.5 + rng.nextDouble() * 3.0) * Math.max(0.65, waveScale);
            this.freqLarge = 1.0 / largeWave;
            this.freqMid = 1.0 / midWave;
            this.freqSmall = 1.0 / smallWave;
            this.largeY = 1.45 + rng.nextDouble() * 0.40;
            this.midY = 1.15 + rng.nextDouble() * 0.25;
            this.randomizeOffsets(rng);
        }

        void randomizeOffsets(SiteRandom rng) {
            this.offX = rng.nextDouble() * 240.0 - 120.0;
            this.offY = rng.nextDouble() * 240.0 - 120.0;
            this.offZ = rng.nextDouble() * 240.0 - 120.0;
        }

        double value(SeedNoise noise, double x, double y, double z) {
            double large = clamp(noise.noise3(
                (x + this.offX) * this.freqLarge,
                (y + this.offY) * this.freqLarge * this.largeY,
                (z + this.offZ) * this.freqLarge), -1.0, 1.0);
            double mid = clamp(noise.noise3(
                (x + this.offX * 0.41 + 37.1) * this.freqMid,
                (y + this.offY * 0.63 + 21.7) * this.freqMid * this.midY,
                (z + this.offZ * 0.47 + 9.3) * this.freqMid), -1.0, 1.0);
            double small = clamp(noise.noise3(
                (x + this.offX * 0.23 + 13.3) * this.freqSmall,
                (y + this.offY * 0.31 + 7.9) * this.freqSmall,
                (z + this.offZ * 0.27 + 3.1) * this.freqSmall), -1.0, 1.0);
            return large + 0.28 * mid + 0.05 * small;
        }
    }
    // ---------------------------------------------------------------------------------------------
    // Deterministic PRNG + Perlin noise
    // ---------------------------------------------------------------------------------------------

    final class SiteRandom {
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
            return (nextLong() >>> 11) * 0x1.0p-53;
        }

        boolean nextBoolean() {
            return (nextLong() & 1L) != 0L;
        }
    }

    static final class SeedNoise {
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

        /** Classic 3D gradient noise, roughly in [-1, 1]. */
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
            return lerp(y1, y2, w) * 1.2;
        }

        private static double grad3(int hash, double x, double y, double z) {
            int h = hash % 12;
            if (h < 0) {
                h += 12;
            }
            int g = h * 3;
            return GRAD3[g] * x + GRAD3[g + 1] * y + GRAD3[g + 2] * z;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Math helpers
    // ---------------------------------------------------------------------------------------------

    private static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    private static double lerp(double a, double b, double t) {
        return a + t * (b - a);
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
        h ^= h >>> 33;
        return h;
    }
}
