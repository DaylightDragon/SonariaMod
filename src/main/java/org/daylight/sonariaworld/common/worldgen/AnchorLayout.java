package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Hand-anchored circular world layout: biome regions are grown around fixed target points roughly matching the
 * reference world map, with a small per-seed positional jitter and seed-dependent smooth edge warp. The whole
 * continent fits inside a configurable-radius circle (default radius 1000 blocks = 2000-block diameter); outside is
 * infinite ocean. All anchor positions and noise features scale proportionally with the configured radius.
 */
public final class AnchorLayout {
    public enum Kind {
        ARCH, VOLCANO, FLOATING, LAYERED, MOUNTAINS, PLAINS, REDWOODS, SWAMP, TUNDRA, FLOWER_CAVE,
        FLOWER_CAVE_EXTRA, SEA
    }

    /** Default radius of the circular world region (diameter 2000 blocks). */
    public static final double WORLD_RADIUS = 1000.0;
    public static final double DEFAULT_RADIUS = 300.0;
    public static final double MIN_RADIUS = 200.0;
    public static final double MAX_RADIUS = 5000.0;
    /** Extra size multiplier for the guaranteed anchor-world Mountains massif (only the forced massif). */
    public static final double FORCED_MOUNTAIN_BOOST = 1.30;
    /** Extra size multiplier for the guaranteed anchor-world Floating Islands cluster (only non-fallback attempts). */
    public static final double FORCED_FLOATING_BOOST = 1.30;
    /** Smooth outer coast ramp width inside the ragged circular coast (blocks, scaled with radius). */
    public static final double OUTER_COAST_WIDTH = 45.0;
    /** Ragged coast base radius before multi-octave noise (blocks, scaled with radius). */
    private static final double OUTER_COAST_BASE = 968.0;
    /** Inner sea / floating sea coast ramp width (blocks, scaled with radius). */
    public static final double SEA_COAST_WIDTH = 45.0;
    /** Land height blend width from a biome border (blocks, scaled with radius). */
    public static final double LAND_BLEND_WIDTH = 68.0;
    /** Small per-site positional jitter from the target anchor point (blocks, scaled with radius). */
    private static final double SITE_JITTER = 10.0;
    private static final long JITTER_SALT = 0x51A7C0DEL;
    private static final long WARP_SALT = 0x2C9E4B71L;
    private static final long FEATURE_SALT = 0x7E4A9D23L;

    // Guaranteed water landmarks (base targets, small per-seed jitter): {x, z, rx, rz}.
    private static final double[][] BASE_LAKES = {
        {470.0, 70.0, 32.0, 27.0},    // Arch Desert oasis lake
        {760.0, -270.0, 34.0, 29.0}   // Arch Desert east lake ("Ozero", reference map)
    };

    // Central guaranteed river path from the inner sea inlet through the middle toward the outer ocean.
    private static final double[][] BASE_RIVER = {
        {-360.0, -500.0}, {-300.0, -410.0}, {-190.0, -300.0}, {-70.0, -170.0},
        {45.0, -40.0}, {95.0, 120.0}, {85.0, 300.0}, {145.0, 480.0},
        {190.0, 650.0}, {250.0, 830.0}, {330.0, 1000.0}
    };

    // Guaranteed Plains rock complexes at the two "tut gory (plains)" notes on the reference map.
    private static final double[][] BASE_PLAINS_STRUCTURES = {
        {150.0, -690.0},
        {-130.0, -470.0}
    };

    public record LakeAnchor(double x, double z, double rx, double rz) {
    }

    // Target anchors (x east, z south) matching the handwritten reference map (lands fit in radius ~850 at default).
    private static final Object[][] BASE_SITES = {
        // Top: large Plains (contains two guaranteed Plains rock structure spots, not a separate Mountains biome).
        {Kind.PLAINS, -20.0, -790.0},
        {Kind.PLAINS, -300.0, -700.0},
        {Kind.PLAINS, 230.0, -690.0},
        {Kind.PLAINS, -40.0, -500.0},
        // Small Mountains biome with a forced mountain just east/south-east of Floating Islands.
        {Kind.MOUNTAINS, 475.0, -265.0},
        // Upper-left sea inlet ("clean sea", no floating islands, reefs only).
        {Kind.SEA, -400.0, -650.0},
        {Kind.SEA, -590.0, -520.0},
        {Kind.SEA, -370.0, -500.0},
        // Left: Swamp and far-left Volcano.
        {Kind.SWAMP, -540.0, -250.0},
        {Kind.SWAMP, -390.0, -350.0},
        {Kind.VOLCANO, -800.0, -40.0},
        // Center / lower-left: Redwoods.
        {Kind.REDWOODS, -240.0, 230.0},
        {Kind.REDWOODS, -580.0, 140.0},
        {Kind.REDWOODS, 40.0, 210.0},
        {Kind.REDWOODS, -90.0, 500.0},
        // Bottom: Tundra (with forced long ridges).
        {Kind.TUNDRA, -330.0, 710.0},
        {Kind.TUNDRA, -40.0, 780.0},
        {Kind.TUNDRA, 260.0, 690.0},
        // Top-right: small Desert Plateau ("Desert Plato" on the reference map).
        {Kind.LAYERED, 640.0, -540.0},
        // Center-right: Floating Islands sea pocket.
        {Kind.FLOATING, 320.0, -390.0},
        // Center-right / north: Arch Desert including the "Ozero" lake and "Dunes" part. The old lower-right Arch
        // site now belongs to Flower Cave so the huge Flower Cave complex has room.
        {Kind.ARCH, 380.0, -100.0},
        {Kind.ARCH, 700.0, -360.0},
        {Kind.FLOWER_CAVE_EXTRA, 690.0, 60.0},
        {Kind.ARCH, 380.0, 150.0},
        // Lower-right: Flower Cave complex in its own large biome (replaces the earlier placeholder).
        {Kind.FLOWER_CAVE, 680.0, 300.0},
        // Extra Flower Cave biome region sites (not forced landmarks) so the biome is large enough for the 2x cave.
        {Kind.FLOWER_CAVE_EXTRA, 470.0, 380.0},
        {Kind.FLOWER_CAVE_EXTRA, 820.0, 160.0},
        {Kind.FLOWER_CAVE_EXTRA, 600.0, 560.0}
    };

    private static final int FORCED_KIND_COUNT = 7;
    private static final double[] FORCED_CELL_SIZES = {
        MountainsField.MASSIF_CELL, 380.0, LayeredPlateauField.PLATEAU_CELL,
        FloatingIslandsField.ISLAND_CELL, TundraField.RIDGE_CELL, PlainsField.MEGA_CELL,
        FlowerCaveField.COMPLEX_CELL
    };

    private final long seed;
    private final double radius;
    private final double scale;
    private final int n;
    private final double[] cx;
    private final double[] cz;
    private final int[] owner;
    private final int[] group;
    private final double[][] pairLen;
    private final ArchDesertField.SeedNoise noise;
    private final LakeAnchor[] lakes;
    private final double[] riverX;
    private final double[] riverZ;
    private final double[][] plainsStructures;
    private final double[][] forcedX;
    private final double[][] forcedZ;
    private final long[][] forcedCellX;
    private final long[][] forcedCellZ;

    private AnchorLayout(long seed, double radius, int n, double[] cx, double[] cz, int[] owner, int[] group,
                         LakeAnchor[] lakes, double[] riverX, double[] riverZ, double[][] plainsStructures,
                         double[][] forcedX, double[][] forcedZ, long[][] forcedCellX, long[][] forcedCellZ) {
        this.seed = seed;
        this.radius = radius;
        this.scale = radius / WORLD_RADIUS;
        this.n = n;
        this.cx = cx;
        this.cz = cz;
        this.owner = owner;
        this.group = group;
        this.pairLen = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                this.pairLen[i][j] = Math.hypot(cx[i] - cx[j], cz[i] - cz[j]);
            }
        }
        this.noise = new ArchDesertField.SeedNoise(seed ^ WARP_SALT);
        this.lakes = lakes;
        this.riverX = riverX;
        this.riverZ = riverZ;
        this.plainsStructures = plainsStructures;
        this.forcedX = forcedX;
        this.forcedZ = forcedZ;
        this.forcedCellX = forcedCellX;
        this.forcedCellZ = forcedCellZ;
    }

    public long seed() {
        return this.seed;
    }

    public double radius() {
        return this.radius;
    }

    public double scale() {
        return this.scale;
    }

    /** Scales landmark/terrain feature sizes with the circle radius (clamped, 1.0 at the old 1000-block radius). */
    public static double featureScale() {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return 1.0;
        }
        return Math.max(0.08, Math.min(1.0, layout.scale()));
    }

    /**
     * Extra boost for the anchor-world Mountains massif and Floating Islands cluster. The boost ramps in from 1.0 at
     * the minimum radius 200 up to 1.30 at radius 300+, so tiny worlds keep enough room for both guaranteed landmarks.
     */
    public static double forcedLandmarkBoost() {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return 1.0;
        }
        double t = Math.max(0.0, Math.min(1.0, (layout.scale() - MIN_RADIUS / WORLD_RADIUS) / (0.30 - MIN_RADIUS / WORLD_RADIUS)));
        return 1.0 + (FORCED_MOUNTAIN_BOOST - 1.0) * t;
    }

    public static AnchorLayout create(long seed) {
        return create(seed, DEFAULT_RADIUS);
    }

    public static AnchorLayout create(long seed, double requestedRadius) {
        double radius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, requestedRadius));
        double s = radius / WORLD_RADIUS;
        List<int[]> ownerList = new ArrayList<>();
        List<Integer> forceMaskList = new ArrayList<>();
        List<double[]> centers = new ArrayList<>();
        Random jitter = new Random(seed ^ JITTER_SALT);
        for (Object[] def : BASE_SITES) {
            Kind kind = (Kind) def[0];
            int index = indexForKind(kind);
            // Always consume jitter randomness so other sites keep deterministic offsets per seed.
            double jx = (jitter.nextDouble() * 2.0 - 1.0) * SITE_JITTER * s;
            double jz = (jitter.nextDouble() * 2.0 - 1.0) * SITE_JITTER * s;
            if (index < 0) {
                continue;
            }
            double x = (Double) def[1] * s + jx;
            double z = (Double) def[2] * s + jz;
            centers.add(new double[]{x, z});
            int g = BiomeBorderField.groupForOwner(index);
            ownerList.add(new int[]{index, g});
            forceMaskList.add(forceMaskForKind(kind));
        }
        int n = centers.size();
        double[] cx = new double[n];
        double[] cz = new double[n];
        int[] owner = new int[n];
        int[] group = new int[n];
        int[] siteForceMask = new int[n];
        for (int i = 0; i < n; i++) {
            cx[i] = centers.get(i)[0];
            cz[i] = centers.get(i)[1];
            owner[i] = ownerList.get(i)[0];
            group[i] = ownerList.get(i)[1];
            siteForceMask[i] = forceMaskList.get(i);
        }
        Random featureRng = new Random(seed ^ FEATURE_SALT);
        LakeAnchor[] lakes = new LakeAnchor[BASE_LAKES.length];
        for (int i = 0; i < lakes.length; i++) {
            double[] b = BASE_LAKES[i];
            double x = b[0] * s + (featureRng.nextDouble() * 2.0 - 1.0) * 12.0 * s;
            double z = b[1] * s + (featureRng.nextDouble() * 2.0 - 1.0) * 12.0 * s;
            lakes[i] = new LakeAnchor(x, z, b[2] * s, b[3] * s);
        }
        double[] riverX = new double[BASE_RIVER.length];
        double[] riverZ = new double[BASE_RIVER.length];
        for (int i = 0; i < riverX.length; i++) {
            double[] b = BASE_RIVER[i];
            double j = i == 0 || i == riverX.length - 1 ? 30.0 : 16.0;
            riverX[i] = b[0] * s + (featureRng.nextDouble() * 2.0 - 1.0) * j * s;
            riverZ[i] = b[1] * s + (featureRng.nextDouble() * 2.0 - 1.0) * j * s;
        }
        double[][] plainsStructures = new double[BASE_PLAINS_STRUCTURES.length][2];
        for (int i = 0; i < plainsStructures.length; i++) {
            double[] b = BASE_PLAINS_STRUCTURES[i];
            plainsStructures[i][0] = b[0] * s + (featureRng.nextDouble() * 2.0 - 1.0) * SITE_JITTER * s;
            plainsStructures[i][1] = b[1] * s + (featureRng.nextDouble() * 2.0 - 1.0) * SITE_JITTER * s;
        }

        // Pre-assign one unique feature-grid cell to every forced anchor. At default radius every anchor already
        // lands in its own cell; at very small custom radii two scaled anchors can share a cell, so later ones are
        // mapped to the nearest free neighbouring cell while keeping their real anchor coordinates.
        List<List<double[]>> forcedGroups = new ArrayList<>(FORCED_KIND_COUNT);
        for (int k = 0; k < FORCED_KIND_COUNT; k++) {
            forcedGroups.add(new ArrayList<>());
        }
        for (int i = 0; i < n; i++) {
            int kind = forcedKindIndex(siteForceMask[i]);
            if (kind >= 0) {
                forcedGroups.get(kind).add(new double[]{cx[i], cz[i]});
            }
        }
        for (double[] p : plainsStructures) {
            forcedGroups.get(5).add(p);
        }
        double[][] forcedX = new double[FORCED_KIND_COUNT][];
        double[][] forcedZ = new double[FORCED_KIND_COUNT][];
        long[][] forcedCellX = new long[FORCED_KIND_COUNT][];
        long[][] forcedCellZ = new long[FORCED_KIND_COUNT][];
        for (int k = 0; k < FORCED_KIND_COUNT; k++) {
            List<double[]> list = forcedGroups.get(k);
            int size = list.size();
            forcedX[k] = new double[size];
            forcedZ[k] = new double[size];
            forcedCellX[k] = new long[size];
            forcedCellZ[k] = new long[size];
            Set<Long> used = new HashSet<>();
            for (int i = 0; i < size; i++) {
                double x = list.get(i)[0];
                double z = list.get(i)[1];
                long ox = Math.floorDiv((long) Math.floor(x), (long) FORCED_CELL_SIZES[k]);
                long oz = Math.floorDiv((long) Math.floor(z), (long) FORCED_CELL_SIZES[k]);
                long cellX = ox;
                long cellZ = oz;
                if (!used.add(packCell(ox, oz))) {
                    double best = Double.MAX_VALUE;
                    for (int r = 1; r <= 8; r++) {
                        for (int dx = -r; dx <= r; dx++) {
                            for (int dz = -r; dz <= r; dz++) {
                                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                                    continue;
                                }
                                long nx = ox + dx;
                                long nz = oz + dz;
                                if (used.contains(packCell(nx, nz))) {
                                    continue;
                                }
                                double d = (double) dx * dx + (double) dz * dz;
                                if (d < best) {
                                    best = d;
                                    cellX = nx;
                                    cellZ = nz;
                                }
                            }
                        }
                        if (best < Double.MAX_VALUE) {
                            break;
                        }
                    }
                    used.add(packCell(cellX, cellZ));
                }
                forcedX[k][i] = x;
                forcedZ[k][i] = z;
                forcedCellX[k][i] = cellX;
                forcedCellZ[k][i] = cellZ;
            }
        }
        return new AnchorLayout(seed, radius, n, cx, cz, owner, group, lakes, riverX, riverZ,
            plainsStructures, forcedX, forcedZ, forcedCellX, forcedCellZ);
    }

    private static long packCell(long x, long z) {
        return (x << 32) ^ (z & 0xFFFFFFFFL);
    }

    public LakeAnchor[] lakes() {
        return this.lakes;
    }

    public double[] riverX() {
        return this.riverX;
    }

    public double[] riverZ() {
        return this.riverZ;
    }

    private static int indexForKind(Kind kind) {
        return switch (kind) {
            case ARCH -> BiomeBorderField.archIndex();
            case VOLCANO -> BiomeBorderField.volcanoIndex();
            case FLOATING -> BiomeBorderField.floatingIslandsIndex();
            case LAYERED -> BiomeBorderField.layeredIndex();
            case MOUNTAINS -> BiomeBorderField.mountainsIndex();
            case PLAINS -> BiomeBorderField.plainsIndex();
            case REDWOODS -> BiomeBorderField.redwoodsIndex();
            case SWAMP -> BiomeBorderField.swampIndex();
            case TUNDRA -> BiomeBorderField.tundraIndex();
            case FLOWER_CAVE, FLOWER_CAVE_EXTRA -> BiomeBorderField.flowerCaveIndex();
            case SEA -> BiomeBorderField.seaIndex();
        };
    }

    private static int forceMaskForKind(Kind kind) {
        return switch (kind) {
            case MOUNTAINS -> FORCE_MOUNTAINS;
            case VOLCANO -> FORCE_VOLCANO;
            case LAYERED -> FORCE_LAYERED;
            case FLOATING -> FORCE_FLOATING;
            case TUNDRA -> FORCE_TUNDRA;
            case FLOWER_CAVE -> FORCE_FLOWER_CAVE;
            default -> 0;
        };
    }

    private void warp(double x, double z, boolean fine, double[] out) {
        // Layout is defined in canonical default-radius space and scaled to the configured circle radius.
        double cx = x / this.scale;
        double cz = z / this.scale;
        // Multi-octave domain warp: broad lobes plus progressively finer ragged hooks/notches on every biome border.
        double wx = cx
            + 44.0 * this.noise.noise2(cx * 0.0026 + 11.3, cz * 0.0026 - 7.9)
            + 46.0 * this.noise.noise2(cx * 0.0056 - 4.2, cz * 0.0056 + 6.1)
            + 58.0 * this.noise.noise2(cx * 0.0105 + 9.2, cz * 0.0105 - 3.6)
            + 40.0 * this.noise.noise2(cx * 0.020 - 6.4, cz * 0.020 + 4.7)
            + 22.0 * this.noise.noise2(cx * 0.038 + 7.7, cz * 0.038 - 9.1);
        double wz = cz
            + 44.0 * this.noise.noise2(cx * 0.0026 - 5.7, cz * 0.0026 + 13.4)
            + 46.0 * this.noise.noise2(cx * 0.0056 + 9.2, cz * 0.0056 - 3.6)
            + 58.0 * this.noise.noise2(cx * 0.0105 - 7.1, cz * 0.0105 + 8.3)
            + 40.0 * this.noise.noise2(cx * 0.020 + 3.8, cz * 0.020 - 5.2)
            + 22.0 * this.noise.noise2(cx * 0.038 - 2.9, cz * 0.038 + 6.8);
        if (fine) {
            // Extra fine ragged layers (all-biomes style): large notches/bays plus small jagged hooks on every border.
            wx += 20.0 * this.noise.noise2(cx * 0.058 + 2.8, cz * 0.058 - 8.2)
                + 15.0 * this.noise.noise2(cx * 0.115 - 7.7, cz * 0.115 + 1.9)
                + 11.0 * this.noise.noise2(cx * 0.24 + 4.4, cz * 0.24 - 6.1)
                + 7.0 * this.noise.noise2(cx * 0.52 - 1.8, cz * 0.52 + 8.3)
                + 4.5 * this.noise.noise2(cx * 1.10 + 9.6, cz * 1.10 - 3.7);
            wz += 20.0 * this.noise.noise2(cx * 0.058 - 6.4, cz * 0.058 + 4.7)
                + 15.0 * this.noise.noise2(cx * 0.115 + 5.1, cz * 0.115 - 8.6)
                + 11.0 * this.noise.noise2(cx * 0.24 - 3.2, cz * 0.24 + 7.5)
                + 7.0 * this.noise.noise2(cx * 0.52 + 6.9, cz * 0.52 - 2.4)
                + 4.5 * this.noise.noise2(cx * 1.10 - 8.3, cz * 1.10 + 5.4);
        }
        out[0] = wx * this.scale;
        out[1] = wz * this.scale;
    }

    /** Multi-octave ragged outer coastline radius around the anchor: many noise layers, never a clean circle. */
    private double outerCoastRadius(double x, double z) {
        double cx = x / this.scale;
        double cz = z / this.scale;
        double n = 42.0 * this.noise.noise2(cx * 0.0021 + 31.7, cz * 0.0021 - 14.2)
            + 28.0 * this.noise.noise2(cx * 0.0046 - 7.3, cz * 0.0046 + 19.8)
            + 18.0 * this.noise.noise2(cx * 0.0098 + 11.1, cz * 0.0098 - 5.4)
            + 12.0 * this.noise.noise2(cx * 0.021 - 16.4, cz * 0.021 + 8.7)
            + 9.0 * this.noise.noise2(cx * 0.044 + 3.2, cz * 0.044 - 9.1)
            + 6.5 * this.noise.noise2(cx * 0.095 - 12.6, cz * 0.095 + 4.3)
            + 4.5 * this.noise.noise2(cx * 0.20 + 8.3, cz * 0.20 - 2.7)
            + 3.0 * this.noise.noise2(cx * 0.44 - 5.9, cz * 0.44 + 7.2)
            + 1.8 * this.noise.noise2(cx * 0.95 + 2.4, cz * 0.95 - 6.8);
        return Math.max(0.92 * this.radius, Math.min(1.02 * this.radius, (OUTER_COAST_BASE + n) * this.scale));
    }

    private int nearest(double px, double pz, double[] d1sqOut) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < this.n; i++) {
            double dx = px - this.cx[i];
            double dz = pz - this.cz[i];
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (d1sqOut != null) {
            d1sqOut[0] = bestD;
        }
        return best;
    }

    /** Approximate distance in blocks from the column to the nearest border with a different biome owner. */
    private double ownerMargin(int first, double px, double pz, double d1sq) {
        int owner0 = this.owner[first];
        double best = Double.MAX_VALUE;
        for (int j = 0; j < this.n; j++) {
            if (this.owner[j] == owner0) {
                continue;
            }
            double len = this.pairLen[first][j];
            if (len < 1.0e-9) {
                continue;
            }
            double dx = px - this.cx[j];
            double dz = pz - this.cz[j];
            double m = ((dx * dx + dz * dz) - d1sq) / (2.0 * len);
            if (m < best) {
                best = m;
            }
        }
        return best == Double.MAX_VALUE ? 1.0e9 : best;
    }

    private double innerOceanWeight(double margin) {
        if (margin <= 0.0) {
            return 0.0;
        }
        double width = SEA_COAST_WIDTH * this.scale;
        if (margin >= width) {
            return 1.0;
        }
        double t = margin / width;
        double s = t * t * (3.0 - 2.0 * t);
        return 1.0 - (1.0 - s) * (1.0 - s);
    }

    private double outerOceanWeight(double r, double coastRadius) {
        double width = OUTER_COAST_WIDTH * this.scale;
        double start = coastRadius - width;
        if (r <= start) {
            return 0.0;
        }
        if (r >= coastRadius) {
            return 1.0;
        }
        double t = (r - start) / width;
        double s = t * t * (3.0 - 2.0 * t);
        return 1.0 - (1.0 - s) * (1.0 - s);
    }

    private double landWeight(double margin) {
        if (margin <= 0.0) {
            return 0.0;
        }
        double width = LAND_BLEND_WIDTH * this.scale;
        if (margin >= width) {
            return 1.0;
        }
        double t = margin / width;
        return t * t * (3.0 - 2.0 * t);
    }

    private int nearestNonOceanOwnerWarped(double px, double pz) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < this.n; i++) {
            if (this.group[i] == 6) {
                continue;
            }
            double dx = px - this.cx[i];
            double dz = pz - this.cz[i];
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best < 0 ? -1 : this.owner[best];
    }

    /** Full/smooth (fine=true) or chunk-route low-frequency (fine=false) anchor biome at a world column. */
    public int biomeIndexAt(double x, double z, boolean fine) {
        if (this.n == 0) {
            return 0;
        }
        double r = Math.hypot(x, z);
        int sea = BiomeBorderField.seaIndex();
        double coastR = outerCoastRadius(x, z);
        if (r >= coastR) {
            return sea >= 0 ? sea : this.owner[0];
        }
        double[] wp = new double[2];
        warp(x, z, fine, wp);
        double[] d1 = new double[1];
        int first = nearest(wp[0], wp[1], d1);
        if (first < 0) {
            return 0;
        }
        double outerW = outerOceanWeight(r, coastR);
        int group = this.group[first];
        if (group == 6) {
            double margin = ownerMargin(first, wp[0], wp[1], d1[0]);
            double w = Math.max(innerOceanWeight(margin), outerW);
            if (w >= BiomeBorderField.OCEAN_BIOME_MIN_WEIGHT) {
                return this.owner[first];
            }
            int alt = nearestNonOceanOwnerWarped(wp[0], wp[1]);
            if (alt >= 0) {
                return alt;
            }
            return this.owner[first];
        }
        if (outerW >= BiomeBorderField.OCEAN_BIOME_MIN_WEIGHT && sea >= 0) {
            return sea;
        }
        return this.owner[first];
    }

    /** Smooth combined-terrain blend weights; same contract as {@link BiomeBorderField#lowSpecialWeights}. */
    public void fillWeights(double x, double z, double[] out) {
        for (int i = 0; i < out.length; i++) {
            out[i] = 0.0;
        }
        if (this.n == 0) {
            return;
        }
        double r = Math.hypot(x, z);
        double coastR = outerCoastRadius(x, z);
        double outerW = outerOceanWeight(r, coastR);
        if (r >= coastR) {
            if (out.length > 6) {
                out[6] = 1.0;
            }
            return;
        }
        double[] wp = new double[2];
        warp(x, z, false, wp);
        double[] d1 = new double[1];
        int first = nearest(wp[0], wp[1], d1);
        if (first < 0) {
            return;
        }
        int group = this.group[first];
        double margin = ownerMargin(first, wp[0], wp[1], d1[0]);
        if (group == 6) {
            double w = Math.max(innerOceanWeight(margin), outerW);
            if (out.length > 6) {
                out[6] = w;
            }
            return;
        }
        if (out.length > 6 && outerW > 0.0) {
            out[6] = outerW;
        }
        if (group >= 0 && group < out.length) {
            out[group] = landWeight(margin) * (1.0 - outerW);
        }
    }

    public int nearestNonOceanOwner(double x, double z) {
        double[] wp = new double[2];
        warp(x, z, false, wp);
        return nearestNonOceanOwnerWarped(wp[0], wp[1]);
    }

    public double borderDistance(double x, double z, boolean fine) {
        if (this.n == 0) {
            return 0.0;
        }
        double r = Math.hypot(x, z);
        double outerDist = outerCoastRadius(x, z) - r;
        if (outerDist <= 0.0) {
            return 0.0;
        }
        double[] wp = new double[2];
        warp(x, z, fine, wp);
        double[] d1 = new double[1];
        int first = nearest(wp[0], wp[1], d1);
        if (first < 0) {
            return 0.0;
        }
        double margin = ownerMargin(first, wp[0], wp[1], d1[0]);
        return Math.max(0.0, Math.min(margin, outerDist));
    }

    // ------------------------------------------------------------------------------------------
    // Feature anchor lookups (guaranteed landmarks)
    // ------------------------------------------------------------------------------------------

    public double[] forcedForCell(int kindMask, double cellSize, long cellX, long cellZ) {
        int kind = forcedKindIndex(kindMask);
        if (kind < 0) {
            return null;
        }
        long[] cellsX = this.forcedCellX[kind];
        long[] cellsZ = this.forcedCellZ[kind];
        for (int i = 0; i < cellsX.length; i++) {
            if (cellsX[i] == cellX && cellsZ[i] == cellZ) {
                return new double[]{this.forcedX[kind][i], this.forcedZ[kind][i]};
            }
        }
        return null;
    }

    public static final int FORCE_MOUNTAINS = 1;
    public static final int FORCE_VOLCANO = 2;
    public static final int FORCE_LAYERED = 4;
    public static final int FORCE_FLOATING = 8;
    public static final int FORCE_TUNDRA = 16;
    public static final int FORCE_PLAINS = 32;
    public static final int FORCE_FLOWER_CAVE = 64;

    private static int forcedKindIndex(int kindMask) {
        return switch (kindMask) {
            case FORCE_MOUNTAINS -> 0;
            case FORCE_VOLCANO -> 1;
            case FORCE_LAYERED -> 2;
            case FORCE_FLOATING -> 3;
            case FORCE_TUNDRA -> 4;
            case FORCE_PLAINS -> 5;
            case FORCE_FLOWER_CAVE -> 6;
            default -> -1;
        };
    }

    private static int kindMaskFor(int biomeIndex) {
        if (biomeIndex == BiomeBorderField.mountainsIndex()) return FORCE_MOUNTAINS;
        if (biomeIndex == BiomeBorderField.volcanoIndex()) return FORCE_VOLCANO;
        if (biomeIndex == BiomeBorderField.layeredIndex()) return FORCE_LAYERED;
        if (biomeIndex == BiomeBorderField.floatingIslandsIndex()) return FORCE_FLOATING;
        if (biomeIndex == BiomeBorderField.tundraIndex()) return FORCE_TUNDRA;
        if (biomeIndex == BiomeBorderField.flowerCaveIndex()) return FORCE_FLOWER_CAVE;
        return 0;
    }

    /** Returns {x,z} of an anchored site for a feature grid cell, or null. */
    public double[] forcedMountains(double cellSize, long cellX, long cellZ) {
        return forcedForCell(FORCE_MOUNTAINS, cellSize, cellX, cellZ);
    }

    public double[] forcedVolcano(double cellSize, long cellX, long cellZ) {
        return forcedForCell(FORCE_VOLCANO, cellSize, cellX, cellZ);
    }

    public double[] forcedLayered(double cellSize, long cellX, long cellZ) {
        return forcedForCell(FORCE_LAYERED, cellSize, cellX, cellZ);
    }

    public double[] forcedFloating(long cellX, long cellZ) {
        return forcedForCell(FORCE_FLOATING, FloatingIslandsField.ISLAND_CELL, cellX, cellZ);
    }

    public double[] forcedTundra(double cellSize, long cellX, long cellZ) {
        return forcedForCell(FORCE_TUNDRA, cellSize, cellX, cellZ);
    }

    public double[] forcedPlains(double cellSize, long cellX, long cellZ) {
        return forcedForCell(FORCE_PLAINS, cellSize, cellX, cellZ);
    }

    public double[] forcedFlowerCave(long cellSize, long cellX, long cellZ) {
        return forcedForCell(FORCE_FLOWER_CAVE, cellSize, cellX, cellZ);
    }

    /** Jittered anchor centers of a given owner kind, for diagnostics and forced feature probes. */
    public List<double[]> sitesOfKind(Kind kind) {
        int idx = indexForKind(kind);
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < this.n; i++) {
            if (this.owner[i] == idx) {
                out.add(new double[]{this.cx[i], this.cz[i]});
            }
        }
        return out;
    }

    /** Jittered anchor centers of the guaranteed Plains rock structure complexes. */
    public List<double[]> plainsStructureSites() {
        List<double[]> out = new ArrayList<>();
        for (double[] p : this.plainsStructures) {
            out.add(new double[]{p[0], p[1]});
        }
        return out;
    }
}
