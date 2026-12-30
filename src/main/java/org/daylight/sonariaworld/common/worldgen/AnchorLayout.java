package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Hand-anchored circular world layout: biome regions are grown around fixed target points roughly matching the
 * reference world map, with a small per-seed positional jitter and seed-dependent smooth edge warp. The whole
 * continent fits inside a configurable-radius circle (default radius 400 blocks = 800-block diameter); outside is
 * infinite ocean. All anchor positions and noise features scale proportionally with the configured radius.
 */
public final class AnchorLayout {
    public enum Kind {
        ARCH, VOLCANO, FLOATING, LAYERED, MOUNTAINS, PLAINS, REDWOODS, SWAMP, TUNDRA, FLOWER_CAVE,
        FLOWER_CAVE_EXTRA, LAYERED_EXTRA, MOUNTAINS_EXTRA, SEA, SEA_CHANNEL, OASIS
    }

    /** Canonical layout radius; biome target coordinates are defined in this radius-1000 space. */
    public static final double WORLD_RADIUS = 1000.0;
    /** Default radius of the circular world region (diameter 800 blocks). */
    public static final double DEFAULT_RADIUS = 400.0;
    public static final double MIN_RADIUS = 200.0;
    public static final double MAX_RADIUS = 5000.0;
    /** Extra size multiplier for the guaranteed anchor-world Mountains massif (only the forced massif). */
    public static final double FORCED_MOUNTAIN_BOOST = 1.30;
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
    // Lake 0 (Arch Desert central water body) is replaced by the forced Oasis landmark: its old protect centre keeps
    // the exact previous biome layout, while AnchorFeatureCarver only carves the Ozero lake (index 1).
    private static final double[][] BASE_LAKES = {
        {470.0, 70.0, 44.0, 35.0},    // Arch Desert central spot (now Oasis instead of lake)
        {760.0, -270.0, 46.0, 36.0}   // Arch Desert east lake ("Ozero", reference map)
    };

    // Central guaranteed river path from the inner sea inlet through the middle toward the outer ocean.
    private static final double[][] BASE_RIVER = {
        {-360.0, -500.0}, {-300.0, -410.0}, {-190.0, -300.0}, {-70.0, -170.0},
        {45.0, -40.0}, {95.0, 120.0}, {55.0, 290.0}, {-35.0, 430.0}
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
        // Narrow clean-sea channel polyline from the Plains/clean-sea border down around Swamp's east/south
        // side toward Volcano/Redwoods (the reference sketch's "no water at all here" zone). These points are
        // polyline nodes of an explicit SEA_CHANNEL tube, not Voronoi sites; see channelWeight().
        {Kind.SEA_CHANNEL, -340.0, -560.0},
        {Kind.SEA_CHANNEL, -235.0, -465.0},
        {Kind.SEA_CHANNEL, -195.0, -380.0},
        {Kind.SEA_CHANNEL, -180.0, -280.0},
        {Kind.SEA_CHANNEL, -200.0, -190.0},
        {Kind.SEA_CHANNEL, -235.0, -115.0},
        {Kind.SEA_CHANNEL, -300.0, -70.0},
        {Kind.SEA_CHANNEL, -400.0, -40.0},
        {Kind.SEA_CHANNEL, -520.0, -30.0},
        {Kind.SEA_CHANNEL, -620.0, -40.0},
        {Kind.SEA_CHANNEL, -690.0, 80.0},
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
        {Kind.ARCH, 690.0, 60.0},
        {Kind.ARCH, 380.0, 150.0},
        // Lower-right: Flower Cave complex in its own large biome (replaces the earlier placeholder).
        {Kind.FLOWER_CAVE, 680.0, 300.0},
        // Extra Flower Cave biome region sites (not forced landmarks) hugging the lower-right coast.
        {Kind.FLOWER_CAVE_EXTRA, 500.0, 430.0},
        {Kind.FLOWER_CAVE_EXTRA, 840.0, 220.0},
        {Kind.FLOWER_CAVE_EXTRA, 600.0, 580.0}
    };

    // Power-diagram (additively weighted Voronoi) biases in canonical radius-1000 space, squared units.
    // Positive values give a biome more territory, negative values give territory away; boundaries remain clean
    // deformed Voronoi borders (no extra sites/fragments). Anchored constrained biomes get room for one large landmark.
    private static final double BIAS_ARCH = -9000.0;
    private static final double BIAS_VOLCANO = 0.0;
    private static final double BIAS_FLOATING = -3000.0;
    private static final double BIAS_LAYERED = 34000.0;
    private static final double BIAS_MOUNTAINS = 16000.0;
    private static final double BIAS_PLAINS = 0.0;
    private static final double BIAS_REDWOODS = -22000.0;
    private static final double BIAS_SWAMP = 0.0;
    private static final double BIAS_TUNDRA = 0.0;
    private static final double BIAS_FLOWER = 10000.0;
    private static final double BIAS_FLOWER_EXTRA = 3000.0;
    private static final double BIAS_SEA = 8000.0;
    private static final double SEA_CHANNEL_HALF_WIDTH = 58.0;
    private static final double SEA_CHANNEL_FADE = 0.58;
    private static final double LAKE_PROTECT_BIAS = 19000.0;

    private static double biasForKind(Kind kind) {
        return switch (kind) {
            case ARCH -> BIAS_ARCH;
            case VOLCANO -> BIAS_VOLCANO;
            case FLOATING -> BIAS_FLOATING;
            case LAYERED, LAYERED_EXTRA -> BIAS_LAYERED;
            case MOUNTAINS, MOUNTAINS_EXTRA -> BIAS_MOUNTAINS;
            case PLAINS -> BIAS_PLAINS;
            case REDWOODS -> BIAS_REDWOODS;
            case SWAMP -> BIAS_SWAMP;
            case TUNDRA -> BIAS_TUNDRA;
            case FLOWER_CAVE -> BIAS_FLOWER;
            case FLOWER_CAVE_EXTRA -> BIAS_FLOWER_EXTRA;
            case SEA -> BIAS_SEA;
            case SEA_CHANNEL -> 0.0;
            case OASIS -> LAKE_PROTECT_BIAS;
        };
    }

    private static final int FORCED_KIND_COUNT = 8;
    private static final double[] FORCED_CELL_SIZES = {
        MountainsField.MASSIF_CELL, 380.0, LayeredPlateauField.PLATEAU_CELL,
        FloatingIslandsField.ISLAND_CELL, TundraField.RIDGE_CELL, PlainsField.MEGA_CELL,
        FlowerCaveField.COMPLEX_CELL, OasisField.SITE_CELL
    };

    private final long seed;
    private final double radius;
    private final double scale;
    private final int n;
    private final double[] cx;
    private final double[] cz;
    private final int[] owner;
    private final int[] group;
    private final double[] bias;
    private final double[][] pairLen;
    private final ArchDesertField.SeedNoise noise;
    private final LakeAnchor[] lakes;
    private final double[] channelX;
    private final double[] channelZ;
    private final double[] riverX;
    private final double[] riverZ;
    private final double[][] plainsStructures;
    private double[][] forcedX;
    private double[][] forcedZ;
    private long[][] forcedCellX;
    private long[][] forcedCellZ;

    private AnchorLayout(long seed, double radius, int n, double[] cx, double[] cz, int[] owner, int[] group,
                         double[] bias, LakeAnchor[] lakes, double[] channelX, double[] channelZ,
                         double[] riverX, double[] riverZ, double[][] plainsStructures,
                         double[][] forcedX, double[][] forcedZ, long[][] forcedCellX, long[][] forcedCellZ) {
        this.seed = seed;
        this.radius = radius;
        this.scale = radius / WORLD_RADIUS;
        this.n = n;
        this.cx = cx;
        this.cz = cz;
        this.owner = owner;
        this.group = group;
        this.bias = bias;
        this.pairLen = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                this.pairLen[i][j] = Math.hypot(cx[i] - cx[j], cz[i] - cz[j]);
            }
        }
        this.noise = new ArchDesertField.SeedNoise(seed ^ WARP_SALT);
        this.lakes = lakes;
        this.channelX = channelX;
        this.channelZ = channelZ;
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
     * Extra size boost for the guaranteed anchor-world Mountains massif, ramping from 1.0 at the minimum radius 200
     * to 1.30 at radius 300+. (Floating Islands use normal full size, see FloatingIslandsField.)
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
        List<Double> biasList = new ArrayList<>();
        List<double[]> centers = new ArrayList<>();
        List<double[]> channelList = new ArrayList<>();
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
            if (kind == Kind.SEA_CHANNEL) {
                channelList.add(new double[]{x, z});
                continue;
            }
            centers.add(new double[]{x, z});
            int g = BiomeBorderField.groupForOwner(index);
            ownerList.add(new int[]{index, g});
            forceMaskList.add(forceMaskForKind(kind));
            biasList.add(biasForKind(kind) * s * s);
        }
        Random featureRng = new Random(seed ^ FEATURE_SALT);
        LakeAnchor[] lakes = new LakeAnchor[BASE_LAKES.length];
        for (int i = 0; i < lakes.length; i++) {
            double[] b = BASE_LAKES[i];
            double x = b[0] * s + (featureRng.nextDouble() * 2.0 - 1.0) * 12.0 * s;
            double z = b[1] * s + (featureRng.nextDouble() * 2.0 - 1.0) * 12.0 * s;
            lakes[i] = new LakeAnchor(x, z, b[2] * s, b[3] * s);
        }
        // Reserve small Arch Desert owner cells around every guaranteed lake so borderline lakes never turn into
        // odd cut-outs on a neighbouring biome border. High local bias keeps the lake + rim safe in all seeds.
        int lakeArchIndex = BiomeBorderField.archIndex();
        if (lakeArchIndex >= 0) {
            int lakeGroup = BiomeBorderField.groupForOwner(lakeArchIndex);
            for (int i = 0; i < lakes.length; i++) {
                LakeAnchor lake = lakes[i];
                centers.add(new double[]{lake.x(), lake.z()});
                ownerList.add(new int[]{lakeArchIndex, lakeGroup});
                // The first (central) lake slot becomes the forced Oasis landmark; Ozero stays a protected lake.
                forceMaskList.add(i == 0 ? FORCE_OASIS : 0);
                biasList.add(LAKE_PROTECT_BIAS * s * s);
            }
        }
        int n = centers.size();
        double[] cx = new double[n];
        double[] cz = new double[n];
        int[] owner = new int[n];
        int[] group = new int[n];
        int[] siteForceMask = new int[n];
        double[] bias = new double[n];
        for (int i = 0; i < n; i++) {
            cx[i] = centers.get(i)[0];
            cz[i] = centers.get(i)[1];
            owner[i] = ownerList.get(i)[0];
            group[i] = ownerList.get(i)[1];
            siteForceMask[i] = forceMaskList.get(i);
            bias[i] = biasList.get(i);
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

        double[] channelX = new double[channelList.size()];
        double[] channelZ = new double[channelList.size()];
        for (int i = 0; i < channelList.size(); i++) {
            channelX[i] = channelList.get(i)[0];
            channelZ[i] = channelList.get(i)[1];
        }
        // Build the layout first so constrained anchor landmarks can refine their centres to the largest
        // inscribed circle inside their biome region and size themselves to the available space.
        AnchorLayout layout = new AnchorLayout(seed, radius, n, cx, cz, owner, group, bias, lakes,
            channelX, channelZ, riverX, riverZ, plainsStructures, new double[FORCED_KIND_COUNT][], new double[FORCED_KIND_COUNT][],
            new long[FORCED_KIND_COUNT][], new long[FORCED_KIND_COUNT][]);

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
                double fx = cx[i];
                double fz = cz[i];
                if (kind == 0 || kind == 1 || kind == 2 || kind == 6 || kind == 7) {
                    // Mountains, Volcano, Layered Plateau, Flower Cave and Oasis: one large landmark fitted
                    // into the available biome space of the constrained circular world.
                    double[] fitted = layout.refineForcedCenter(owner[i], fx, fz);
                    fx = fitted[0];
                    fz = fitted[1];
                }
                forcedGroups.get(kind).add(new double[]{fx, fz});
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
        layout.forcedX = forcedX;
        layout.forcedZ = forcedZ;
        layout.forcedCellX = forcedCellX;
        layout.forcedCellZ = forcedCellZ;
        return layout;
    }


    /**
     * Moves a forced anchor landmark to the point inside its anchor biome region with the largest physical clearance
     * to the nearest biome border / outer coast. Border distance is measured in real block space by ray-marching
     * {@link #biomeIndexAt}, so the domain warp's ragged coastline/border notches are respected.
     */
    private double[] refineForcedCenter(int ownerIndex, double x0, double z0) {
        int count = BiomeBorderField.biomeCount();
        if (count <= 1 || ownerIndex < 0 || ownerIndex >= count) {
            return new double[]{x0, z0};
        }
        double maxMove = 190.0 * this.scale;
        double cap = Math.max(8.0, 0.36 * this.radius);
        // Stage 1: cheap coarse search over an 11x11 lattice clipped to a circle around the original anchor.
        int coarseSteps = 5;
        double coarseStep = maxMove / coarseSteps;
        double[] candX = new double[8];
        double[] candZ = new double[8];
        double[] candScore = new double[8];
        java.util.Arrays.fill(candScore, Double.NEGATIVE_INFINITY);
        for (int ix = -coarseSteps; ix <= coarseSteps; ix++) {
            for (int iz = -coarseSteps; iz <= coarseSteps; iz++) {
                if (ix * ix + iz * iz > coarseSteps * coarseSteps) {
                    continue;
                }
                double dx = coarseStep * ix;
                double dz = coarseStep * iz;
                double px = x0 + dx;
                double pz = z0 + dz;
                double clearance = physicalClearance(ownerIndex, px, pz, cap, 24,
                    Math.max(1.5, cap / 28.0));
                double score = clearance - 0.015 * Math.hypot(dx, dz);
                // Keep the eight best distinct coarse candidates for accurate re-evaluation.
                int worst = 0;
                for (int i = 1; i < candScore.length; i++) {
                    if (candScore[i] < candScore[worst]) {
                        worst = i;
                    }
                }
                if (score > candScore[worst]) {
                    candScore[worst] = score;
                    candX[worst] = px;
                    candZ[worst] = pz;
                }
            }
        }
        // Stage 2: accurately evaluate the best coarse candidates (dense rays, fine step).
        double bestScore = Double.NEGATIVE_INFINITY;
        double bx = x0;
        double bz = z0;
        for (int i = 0; i < candScore.length; i++) {
            if (candScore[i] == Double.NEGATIVE_INFINITY) {
                continue;
            }
            double px = candX[i];
            double pz = candZ[i];
            double clearance = physicalClearance(ownerIndex, px, pz, cap, 48, 1.0);
            double score = clearance - 0.015 * Math.hypot(px - x0, pz - z0);
            if (score > bestScore) {
                bestScore = score;
                bx = px;
                bz = pz;
            }
        }
        // Stage 3: hill-climb around the best accurate candidate with a halving span.
        double span = coarseStep * 0.5;
        for (int level = 0; level < 4; level++) {
            double cx0 = bx;
            double cz0 = bz;
            double bestNeighbor = bestScore;
            double nxBest = bx;
            double nzBest = bz;
            for (int ix = -1; ix <= 1; ix++) {
                for (int iz = -1; iz <= 1; iz++) {
                    if (ix == 0 && iz == 0) {
                        continue;
                    }
                    double px = cx0 + ix * span;
                    double pz = cz0 + iz * span;
                    if (Math.hypot(px - x0, pz - z0) > maxMove) {
                        continue;
                    }
                    double clearance = physicalClearance(ownerIndex, px, pz, cap, 36, 1.25);
                    double score = clearance - 0.015 * Math.hypot(px - x0, pz - z0);
                    if (score > bestNeighbor) {
                        bestNeighbor = score;
                        nxBest = px;
                        nzBest = pz;
                    }
                }
            }
            if (bestNeighbor > bestScore) {
                bestScore = bestNeighbor;
                bx = nxBest;
                bz = nzBest;
            }
            span *= 0.5;
            if (span < 0.75) {
                break;
            }
        }
        return new double[]{bx, bz};
    }

    /** Real-block clearance from (x,z) to the nearest border of the current anchor biome or outer coast. */
    public double fitRadius(double x, double z) {
        int owner = biomeIndexAt(x, z, true);
        double cap = Math.max(8.0, 0.36 * this.radius);
        return Math.max(0.0, physicalClearance(owner, x, z, cap, 48, 1.0) - 1.5);
    }

    /**
     * Physical inscribed-circle radius around (x,z) inside the given owner biome, measured by marching outward along
     * {@code dirs} evenly spaced rays and binary-searching each first border exit. Returns 0 outside the owner biome.
     */
    private double physicalClearance(int ownerIndex, double x, double z, double cap, int dirs, double step) {
        if (biomeIndexAt(x, z, true) != ownerIndex) {
            return 0.0;
        }
        double best = cap;
        for (int k = 0; k < dirs; k++) {
            double angle = (k + 0.5) * (Math.PI * 2.0 / dirs) + 0.137;
            double ux = Math.cos(angle);
            double uz = Math.sin(angle);
            double prev = 0.0;
            double r = step;
            while (r <= best && r <= cap) {
                if (biomeIndexAt(x + ux * r, z + uz * r, true) != ownerIndex) {
                    double lo = prev;
                    double hi = r;
                    for (int it = 0; it < 5; it++) {
                        double mid = (lo + hi) * 0.5;
                        if (biomeIndexAt(x + ux * mid, z + uz * mid, true) == ownerIndex) {
                            lo = mid;
                        } else {
                            hi = mid;
                        }
                    }
                    if (lo < best) {
                        best = lo;
                    }
                    break;
                }
                prev = r;
                r += step;
            }
            if (best <= 1.0) {
                return 0.0;
            }
        }
        return best;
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

    /** Shortest physical distance from (x,z) to the guaranteed anchor river polyline. */
    public double riverDistance(double x, double z) {
        int n = Math.min(this.riverX.length, this.riverZ.length);
        if (n == 0) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        if (n == 1) {
            return Math.hypot(x - this.riverX[0], z - this.riverZ[0]);
        }
        for (int i = 0; i + 1 < n; i++) {
            double ax = this.riverX[i];
            double az = this.riverZ[i];
            double vx = this.riverX[i + 1] - ax;
            double vz = this.riverZ[i + 1] - az;
            double len2 = vx * vx + vz * vz;
            double t = len2 < 1.0e-9 ? 0.0 : ((x - ax) * vx + (z - az) * vz) / len2;
            t = Math.max(0.0, Math.min(1.0, t));
            double d = Math.hypot(x - (ax + vx * t), z - (az + vz * t));
            if (d < best) {
                best = d;
            }
        }
        return best;
    }

    private static int indexForKind(Kind kind) {
        return switch (kind) {
            case ARCH -> BiomeBorderField.archIndex();
            case VOLCANO -> BiomeBorderField.volcanoIndex();
            case FLOATING -> BiomeBorderField.floatingIslandsIndex();
            case LAYERED, LAYERED_EXTRA -> BiomeBorderField.layeredIndex();
            case MOUNTAINS, MOUNTAINS_EXTRA -> BiomeBorderField.mountainsIndex();
            case PLAINS -> BiomeBorderField.plainsIndex();
            case REDWOODS -> BiomeBorderField.redwoodsIndex();
            case SWAMP -> BiomeBorderField.swampIndex();
            case TUNDRA -> BiomeBorderField.tundraIndex();
            case FLOWER_CAVE, FLOWER_CAVE_EXTRA -> BiomeBorderField.flowerCaveIndex();
            case SEA, SEA_CHANNEL -> BiomeBorderField.seaIndex();
            case OASIS -> BiomeBorderField.archIndex();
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
            case OASIS -> FORCE_OASIS;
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
            // Additive power-diagram bias: effective squared distance = d^2 - bias[i].
            double d = dx * dx + dz * dz - this.bias[i];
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
            double effectiveJ = dx * dx + dz * dz - this.bias[j];
            double m = (effectiveJ - d1sq) / (2.0 * len);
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
            double d = dx * dx + dz * dz - this.bias[i];
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best < 0 ? -1 : this.owner[best];
    }

    /** Shortest distance from (x,z) to the SEA_CHANNEL polyline in physical blocks. */
    private double channelDistance(double x, double z) {
        int count = this.channelX.length;
        if (count == 0) {
            return Double.MAX_VALUE;
        }
        if (count == 1) {
            return Math.hypot(x - this.channelX[0], z - this.channelZ[0]);
        }
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < count; i++) {
            double ax = this.channelX[i];
            double az = this.channelZ[i];
            double bx = this.channelX[i + 1];
            double bz = this.channelZ[i + 1];
            double vx = bx - ax;
            double vz = bz - az;
            double len2 = vx * vx + vz * vz;
            double t = len2 < 1.0e-9 ? 0.0 : ((x - ax) * vx + (z - az) * vz) / len2;
            t = Math.max(0.0, Math.min(1.0, t));
            double d = Math.hypot(x - (ax + vx * t), z - (az + vz * t));
            if (d < best) {
                best = d;
            }
        }
        return best;
    }

    /**
     * Smooth clean-sea weight of the sea channel at (x,z): 1 in the core, fading smoothly to 0 at its edge.
     * The channel is a long strait with distinctly varying width along its course (narrow passages alternating
     * with broad bays) and a multi-octave ragged shoreline matching the anchor biome border style.
     */
    private double channelWeight(double x, double z) {
        if (this.channelX.length == 0) {
            return 0.0;
        }
        // Distance to the polyline and arc-length position of the closest point (physical blocks).
        double best = Double.MAX_VALUE;
        double bestAlong = 0.0;
        double alongAcc = 0.0;
        for (int i = 0; i + 1 < this.channelX.length; i++) {
            double ax = this.channelX[i];
            double az = this.channelZ[i];
            double bx = this.channelX[i + 1];
            double bz = this.channelZ[i + 1];
            double vx = bx - ax;
            double vz = bz - az;
            double len = Math.hypot(vx, vz);
            if (len < 1.0e-9) {
                continue;
            }
            double t = ((x - ax) * vx + (z - az) * vz) / (len * len);
            t = Math.max(0.0, Math.min(1.0, t));
            double d = Math.hypot(x - (ax + vx * t), z - (az + vz * t));
            if (d < best) {
                best = d;
                bestAlong = alongAcc + len * t;
            }
            alongAcc += len;
        }
        if (best == Double.MAX_VALUE) {
            return 0.0;
        }
        double cx = x / this.scale;
        double cz = z / this.scale;
        double along = bestAlong / this.scale;
        // Width varies distinctly along the strait: narrow passages (~48%) alternate with broad bays (~178%).
        double widthNoise = 0.98
            + 0.54 * this.noise.noise2(along * 0.0125 + 3.7, 1.9)
            + 0.30 * this.noise.noise2(along * 0.0310 - 5.2, 7.4)
            + 0.16 * this.noise.noise2(along * 0.0820 + 8.6, 4.1);
        double widthFactor = Math.max(0.48, Math.min(1.78, widthNoise));
        // Ragged shoreline: large bays/peninsulas plus smaller notches, clamped so the strait never pinches shut.
        double edgeCanonical = 11.0 * this.noise.noise2(cx * 0.022 + 11.3, cz * 0.022 - 4.7)
            + 7.0 * this.noise.noise2(cx * 0.052 - 3.1, cz * 0.052 + 8.2)
            + 4.5 * this.noise.noise2(cx * 0.115 + 7.4, cz * 0.115 - 2.9)
            + 2.6 * this.noise.noise2(cx * 0.26 - 5.6, cz * 0.26 + 6.3)
            + 1.4 * this.noise.noise2(cx * 0.56 + 1.8, cz * 0.56 - 8.8);
        double half = Math.max(22.0, SEA_CHANNEL_HALF_WIDTH * widthFactor + edgeCanonical) * this.scale;
        if (best >= half) {
            return 0.0;
        }
        double t = Math.max(0.0, Math.min(1.0, (half - best) / (half * SEA_CHANNEL_FADE)));
        return t * t * (3.0 - 2.0 * t);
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
        if (sea >= 0 && this.channelWeight(x, z) >= BiomeBorderField.OCEAN_BIOME_MIN_WEIGHT) {
            return sea;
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
        double channelW = this.channelWeight(x, z);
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
                out[6] = Math.max(w, channelW);
            }
            return;
        }
        if (out.length > 6 && outerW > 0.0) {
            out[6] = outerW;
        }
        if (channelW > 0.0 && out.length > 6) {
            out[6] = Math.max(out[6], channelW);
        }
        if (group >= 0 && group < out.length) {
            out[group] = landWeight(margin) * (1.0 - outerW) * (1.0 - channelW);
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
        double best = Math.min(margin, outerDist);
        if (this.channelX.length > 0) {
            // Conservative edge for clearance checks: account for the widest (1.78x) noisy shoreline.
            double channelEdge = channelDistance(x, z)
                - (SEA_CHANNEL_HALF_WIDTH * 1.78 + 26.0) * this.scale;
            if (channelEdge < best) {
                best = Math.max(0.0, channelEdge);
            }
        }
        return Math.max(0.0, best);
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
    public static final int FORCE_OASIS = 128;

    private static int forcedKindIndex(int kindMask) {
        return switch (kindMask) {
            case FORCE_MOUNTAINS -> 0;
            case FORCE_VOLCANO -> 1;
            case FORCE_LAYERED -> 2;
            case FORCE_FLOATING -> 3;
            case FORCE_TUNDRA -> 4;
            case FORCE_PLAINS -> 5;
            case FORCE_FLOWER_CAVE -> 6;
            case FORCE_OASIS -> 7;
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

    public double[] forcedOasis(long cellX, long cellZ) {
        return forcedForCell(FORCE_OASIS, OasisField.SITE_CELL, cellX, cellZ);
    }

    /** Coordinates of the single guaranteed anchor-world Oasis landmark, or {@code null} outside anchor worlds. */
    public double[] forcedOasis() {
        if (this.forcedX.length <= 7 || this.forcedX[7].length == 0) {
            return null;
        }
        return new double[]{this.forcedX[7][0], this.forcedZ[7][0]};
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
