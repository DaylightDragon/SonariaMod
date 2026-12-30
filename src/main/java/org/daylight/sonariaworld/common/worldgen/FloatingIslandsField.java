package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the Floating Islands ocean biome ("Летающие острова").
 *
 * <p>The biome is a real ocean: a smooth sea floor below sea level, fully flooded to {@link #WATER_Y}. Floating
 * island clusters hover above the water with lush grass/moss plateaus, irregular multi-lobe outlines, tapered
 * inverted rock bodies, hanging stalactite cones, side shelves, small cave pockets, ponds and narrow waterfalls
 * pouring down to the sea. Some clusters have satellites connected by plank bridges with lantern lamp posts. Rare
 * reefs rise from the sea floor as coral/prismarine mounds, occasionally breaking the surface as tiny rocky islets.</p>
 *
 * <p>Islands and reefs are accepted only deep inside the ocean low-frequency region with a wide border clearance and
 * their chunks are routed to the floating-islands delegate in the combined world, so they never generate over other
 * biomes and are never sliced by chunk or biome borders.</p>
 */
public final class FloatingIslandsField {
    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;
    public static final int SEA_LEVEL = 63;
    /** Highest water block (block y == 62) of the ocean surface. */
    public static final int WATER_Y = 62;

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
    public static final int DIRT = 13;
    public static final int COARSE_DIRT = 14;
    public static final int ROOTED_DIRT = 15;
    public static final int GRASS = 16;
    public static final int MOSS = 17;
    public static final int PODZOL = 18;
    public static final int WATER = 19;
    public static final int PRISMARINE = 20;
    public static final int PRISMARINE_BRICKS = 21;
    public static final int SEA_LANTERN = 22;
    public static final int CORAL_PINK = 23;
    public static final int CORAL_PURPLE = 24;
    public static final int CORAL_RED = 25;
    public static final int CORAL_YELLOW = 26;
    public static final int CORAL_BLUE = 27;
    public static final int PLANKS = 28;
    public static final int PLANKS_DARK = 29;
    public static final int STONE_BRICKS = 30;
    public static final int SANDSTONE = 31;
    public static final int DARK_PRISMARINE = 32;
    public static final int RED_SAND = 33;
    public static final int RED_SANDSTONE = 34;
    public static final int SMOOTH_SANDSTONE = 35;
    public static final int SMOOTH_RED_SANDSTONE = 36;
    public static final int CUT_SANDSTONE = 37;
    public static final int CUT_RED_SANDSTONE = 38;
    public static final int MATERIAL_COUNT = 39;

    /** Dry coastal land palette styles chosen by the neighbouring land biome at combined borders. */
    public static final byte COAST_LUSH = 0;
    public static final byte COAST_DESERT = 1;
    public static final byte COAST_VOLCANIC = 2;

    // Span kinds stored in ColumnPlan.
    public static final byte SPAN_ISLAND = 0;
    public static final byte SPAN_REEF = 1;
    public static final byte SPAN_BRIDGE = 2;
    public static final byte SPAN_BRIDGE_ACCENT = 3;
    public static final byte SPAN_WATER = 4;

    public static final int ISLAND_CELL = 176;
    public static final int REEF_CELL = 112;
    public static final double ISLAND_CHANCE = 0.68;
    public static final double REEF_CHANCE = 0.42;
    private static final int CACHE_LIMIT = 2048;

    private static final long NOISE_SALT = 0x1F3A7C59L;
    private static final long CLUSTER_SALT = 0x5C2E8A13L;
    private static final long REEF_SALT = 0x27B4D91FL;
    private static final long CLUSTER_RANDOM_SALT = 0x6A91C3E7L;
    private static final long REEF_RANDOM_SALT = 0x394E7B21L;

    private static final ConcurrentHashMap<Long, FloatingIslandsField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, FloatingIslandsField> COMBINED_FEATURE_FIELDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, FloatingIslandsField> COMBINED_OCEAN_FIELDS = new ConcurrentHashMap<>();
    private static final ThreadLocal<double[]> OCEAN_WEIGHTS = ThreadLocal.withInitial(() -> new double[7]);
    private static final double MAX_CLUSTER_REACH = 115.0;
    private static final double MAX_REEF_REACH = 22.0;
    private static final double BORDER_CLEARANCE = 22.0;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<Cluster>> clusterCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Reef>> reefCache = new ConcurrentHashMap<>();

    public FloatingIslandsField(long seed) {
        this(seed, 0);
    }

    public FloatingIslandsField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, NOISE_SALT, 0x1F13L, 0x15A7L));
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Ocean base height and combined-world helpers
    // ---------------------------------------------------------------------------------------------

    public static double rawCombinedHeight(long seed, int x, int z) {
        FloatingIslandsField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new FloatingIslandsField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    public static boolean combinedFeatureIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        FloatingIslandsField field = COMBINED_FEATURE_FIELDS.computeIfAbsent(seed,
            s -> new FloatingIslandsField(s, 512));
        return field.featureIntersects(minX, minZ, maxX, maxZ);
    }

    /** Combined-world low-frequency ocean weight (0 outside the smooth ocean region). */
    public static double combinedOceanWeight(long seed, int x, int z) {
        double[] w = OCEAN_WEIGHTS.get();
        BiomeBorderField.lowSpecialWeights(x + 0.5, z + 0.5,
            RedwoodsField.BORDER_WARP_FLAT, RedwoodsField.BORDER_BLEND, w);
        return w[6];
    }

    /**
     * Combined-world ocean water level for a column: {@link #WATER_Y} when the global combined height field dips
     * below the sea surface inside the smooth ocean region, otherwise {@code Integer.MIN_VALUE}.
     */
    public static int combinedWaterLevel(long seed, int x, int z) {
        double h = CombinedTerrainHeight.height(seed, x, z);
        if (h >= WATER_Y) {
            return Integer.MIN_VALUE;
        }
        if (combinedOceanWeight(seed, x, z) <= 0.0) {
            // Other biomes always sit above sea level; this guard keeps unrelated low spots (if any) dry.
            FloatingIslandsField field = COMBINED_OCEAN_FIELDS.computeIfAbsent(seed,
                s -> new FloatingIslandsField(s, 512));
            return field.rawBaseHeight(x, z) < WATER_Y ? WATER_Y : Integer.MIN_VALUE;
        }
        return WATER_Y;
    }

    /** True if the chunk overlaps the smooth floating-islands ocean region (dry coastal slopes included). */
    public static boolean chunkUsesOcean(long seed, int minX, int minZ, int maxX, int maxZ) {
        for (int ix = 0; ix <= 4; ix++) {
            int x = minX + (maxX - minX) * ix / 4;
            for (int iz = 0; iz <= 4; iz++) {
                int z = minZ + (maxZ - minZ) * iz / 4;
                if (combinedOceanWeight(seed, x, z) > 0.002) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True if any sample in the inclusive box is a combined-world ocean column (used to skip whole foreign chunks). */
    public static boolean anyCombinedOcean(long seed, int minX, int minZ, int maxX, int maxZ) {
        if (combinedOceanWeight(seed, minX, minZ) > 0.0 || combinedOceanWeight(seed, maxX, minZ) > 0.0
            || combinedOceanWeight(seed, minX, maxZ) > 0.0 || combinedOceanWeight(seed, maxX, maxZ) > 0.0
            || combinedOceanWeight(seed, (minX + maxX) / 2, (minZ + maxZ) / 2) > 0.0) {
            return true;
        }
        for (int ix = 0; ix <= 4; ix++) {
            for (int iz = 0; iz <= 4; iz++) {
                int x = minX + (maxX - minX) * ix / 4;
                int z = minZ + (maxZ - minZ) * iz / 4;
                if (combinedOceanWeight(seed, x, z) > 0.0) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean featureIntersects(int minX, int minZ, int maxX, int maxZ) {
        int ccx0 = Math.floorDiv((int) Math.floor(minX - MAX_CLUSTER_REACH), ISLAND_CELL);
        int ccx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_CLUSTER_REACH), ISLAND_CELL);
        int ccz0 = Math.floorDiv((int) Math.floor(minZ - MAX_CLUSTER_REACH), ISLAND_CELL);
        int ccz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_CLUSTER_REACH), ISLAND_CELL);
        for (int cx = ccx0; cx <= ccx1; cx++) {
            for (int cz = ccz0; cz <= ccz1; cz++) {
                Cluster cluster = this.clusterAt(cx, cz);
                if (cluster != null && circleOverlapsBox(cluster.centerX, cluster.centerZ, cluster.reach + 2.0,
                    minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        int rcx0 = Math.floorDiv((int) Math.floor(minX - MAX_REEF_REACH), REEF_CELL);
        int rcx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_REEF_REACH), REEF_CELL);
        int rcz0 = Math.floorDiv((int) Math.floor(minZ - MAX_REEF_REACH), REEF_CELL);
        int rcz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_REEF_REACH), REEF_CELL);
        for (int cx = rcx0; cx <= rcx1; cx++) {
            for (int cz = rcz0; cz <= rcz1; cz++) {
                Reef reef = this.reefAt(cx, cz);
                if (reef != null && circleOverlapsBox(reef.centerX, reef.centerZ, reef.reach + 2.0,
                    minX, minZ, maxX, maxZ)) {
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

    /** Ocean floor base height; in combined mode this goes through the shared global height blend. */
    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    double rawBaseHeight(int x, int z) {
        double wx = x + 20.0 * this.fbm2(x * 0.0031 + 7.3, z * 0.0031 - 5.1, 2);
        double wz = z + 20.0 * this.fbm2(x * 0.0031 - 9.8, z * 0.0031 + 4.4, 2);
        double macro = this.fbm2(wx * 0.0042 + 3.1, wz * 0.0042 - 6.2, 3);
        double medium = this.fbm2(wx * 0.0150 - 4.8, wz * 0.0150 + 9.3, 2);
        double detail = this.noise.noise2(wx * 0.052 + 2.1, wz * 0.052 - 7.4);
        double h = 48.5 + 5.2 * macro + 2.6 * medium + 1.2 * detail;
        return clamp(h, 37.0, 59.0);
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
    // Site structures
    // ---------------------------------------------------------------------------------------------

    public static final class Pond {
        public final double centerX;
        public final double centerZ;
        public final double rx;
        public final double rz;
        public final int waterY;
        public final int maxDepth;
        final double cos;
        final double sin;
        final double phase1;
        final double phase2;

        Pond(double centerX, double centerZ, double rx, double rz, double angle, int waterY, int maxDepth,
             double phase1, double phase2) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.rx = rx;
            this.rz = rz;
            this.cos = Math.cos(angle);
            this.sin = Math.sin(angle);
            this.waterY = waterY;
            this.maxDepth = maxDepth;
            this.phase1 = phase1;
            this.phase2 = phase2;
        }

        public double shape(ArchDesertField.SeedNoise noise, double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double q = Math.sqrt((u / this.rx) * (u / this.rx) + (v / this.rz) * (v / this.rz));
            if (q > 1.8) {
                return 2.0;
            }
            double theta = Math.atan2(v / this.rz, u / this.rx);
            double lobe = 1.0 + 0.10 * Math.sin(3.0 * theta + this.phase1)
                + 0.06 * Math.sin(5.0 * theta + this.phase2)
                + 0.08 * noise.noise2(px * 0.13 + this.phase1, pz * 0.13 - this.phase2);
            return q / clamp(lobe, 0.68, 1.32);
        }

        public double maxRadius() {
            return Math.max(this.rx, this.rz);
        }
    }

    public static final class Post {
        public final int x;
        public final int yDeck;
        public final int z;

        Post(int x, int yDeck, int z) {
            this.x = x;
            this.yDeck = yDeck;
            this.z = z;
        }
    }

    public static final class Bridge {
        public final double x0, z0, x1, z1;
        public final double y0, y1;
        public final double arch;
        public final double halfWidth;
        public final double length;
        final double dx, dz, px, pz;
        public final Post[] posts;

        Bridge(double x0, double z0, double y0, double x1, double z1, double y1, double arch,
               double halfWidth, Post[] posts) {
            this.x0 = x0;
            this.z0 = z0;
            this.x1 = x1;
            this.z1 = z1;
            this.y0 = y0;
            this.y1 = y1;
            this.arch = arch;
            this.halfWidth = halfWidth;
            this.dx = x1 - x0;
            this.dz = z1 - z0;
            this.length = Math.max(1.0, Math.hypot(this.dx, this.dz));
            this.px = -this.dz / this.length;
            this.pz = this.dx / this.length;
            this.posts = posts;
        }

        double deckY(double t) {
            double c = clamp(t, 0.0, 1.0);
            return this.y0 + (this.y1 - this.y0) * c + this.arch * Math.sin(Math.PI * c);
        }

        void appendSpans(int x, int z, List<int[]> out) {
            double qx = x + 0.5 - this.x0;
            double qz = z + 0.5 - this.z0;
            double t = (qx * this.dx + qz * this.dz) / (this.length * this.length);
            if (t < -0.13 || t > 1.13) {
                return;
            }
            double perp = Math.abs(qx * this.px + qz * this.pz);
            if (perp > this.halfWidth + 0.55) {
                return;
            }
            double c = clamp(t, 0.0, 1.0);
            int deck = (int) Math.floor(this.deckY(t) + 0.5);
            boolean accent = t < 0.035 || t > 0.965
                || (Math.floor(c * this.length / 5.0) % 2.0 == 0.0 && perp > this.halfWidth - 0.45);
            out.add(new int[]{deck, deck, accent ? SPAN_BRIDGE_ACCENT : SPAN_BRIDGE});
            if (perp < 0.65 && (t >= -0.13 && t <= 0.10 || t >= 0.90 && t <= 1.13)) {
                // Thicker structural ribs under the bridge ends.
                out.add(new int[]{deck - 1, deck - 1, SPAN_BRIDGE_ACCENT});
            }
        }
    }

    public static final class Island {
        public final double centerX;
        public final double centerZ;
        public final int topY;
        public final double topRadius;
        public final double bottomY;
        public final double reach;
        public final boolean main;
        public final boolean tiny;
        public final Pond pond;
        final int[][] waterfallColumns;
        final int waterfallTop;
        final PrimitiveSculpt.Prim[] prims;
        final PrimitiveSculpt.Cut[] cuts;
        final double wxPhase;
        final double wzPhase;
        final double warpAmp;

        Island(double centerX, double centerZ, int topY, double topRadius, double bottomY, double reach,
               boolean main, boolean tiny, Pond pond, int[][] waterfallColumns, int waterfallTop,
               PrimitiveSculpt.Prim[] prims, PrimitiveSculpt.Cut[] cuts,
               double wxPhase, double wzPhase, double warpAmp) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.topY = topY;
            this.topRadius = topRadius;
            this.bottomY = bottomY;
            this.reach = reach;
            this.main = main;
            this.tiny = tiny;
            this.pond = pond;
            this.waterfallColumns = waterfallColumns;
            this.waterfallTop = waterfallTop;
            this.prims = prims;
            this.cuts = cuts;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
            this.warpAmp = warpAmp;
        }

        public boolean hasWaterfall() {
            return this.waterfallColumns != null && this.waterfallColumns.length > 0;
        }

        public int[][] waterfallColumns() {
            return this.waterfallColumns;
        }

        public int waterfallTop() {
            return this.waterfallTop;
        }

        boolean isWaterfallColumn(int x, int z) {
            if (this.waterfallColumns == null) {
                return false;
            }
            for (int[] c : this.waterfallColumns) {
                if (c[0] == x && c[1] == z) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Cluster {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double reach;
        public final Island[] islands;
        public final Bridge[] bridges;

        Cluster(long cellX, long cellZ, double centerX, double centerZ, double reach,
                Island[] islands, Bridge[] bridges) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.reach = reach;
            this.islands = islands;
            this.bridges = bridges;
        }
    }

    public static final class Reef {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double reach;
        public final int topEstimate;
        final PrimitiveSculpt.Prim[] prims;
        final PrimitiveSculpt.Cut[] cuts;
        final double wxPhase;
        final double wzPhase;
        final double warpAmp;

        Reef(long cellX, long cellZ, double centerX, double centerZ, double reach, int topEstimate,
             PrimitiveSculpt.Prim[] prims, PrimitiveSculpt.Cut[] cuts,
             double wxPhase, double wzPhase, double warpAmp) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.reach = reach;
            this.topEstimate = topEstimate;
            this.prims = prims;
            this.cuts = cuts;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
            this.warpAmp = warpAmp;
        }
    }

    public Cluster clusterAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Cluster> cached = this.clusterCache.get(key);
        if (cached == null) {
            if (this.clusterCache.size() > CACHE_LIMIT) {
                this.clusterCache.clear();
            }
            cached = Optional.ofNullable(this.computeCluster(cellX, cellZ));
            this.clusterCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    public Reef reefAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Reef> cached = this.reefCache.get(key);
        if (cached == null) {
            if (this.reefCache.size() > CACHE_LIMIT) {
                this.reefCache.clear();
            }
            cached = Optional.ofNullable(this.computeReef(cellX, cellZ));
            this.reefCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    // ---------------------------------------------------------------------------------------------
    // Cluster generation
    // ---------------------------------------------------------------------------------------------

    /**
     * Finds the open-sea centre with the largest radial clearance inside the anchor floating pocket. Samples a
     * coarse grid around the fixed anchor site, marks columns that are both floating-ocean owned and below sea level,
     * then probes 16 outward rays per candidate cell and returns the best centre (slightly biased toward the site).
     */
    private double[] forcedAnchorCenter(double fx, double fz) {
        double scale = Math.max(AnchorLayout.featureScale(), 0.20);
        int step = 4;
        int half = (int) Math.ceil(150.0 * scale / step);
        int n = half * 2 + 1;
        int cx0 = (int) Math.floor(fx);
        int cz0 = (int) Math.floor(fz);
        boolean[] usable = new boolean[n * n];
        boolean any = false;
        for (int ix = 0; ix < n; ix++) {
            int x = cx0 + (ix - half) * step;
            for (int iz = 0; iz < n; iz++) {
                int z = cz0 + (iz - half) * step;
                boolean ok = FloatingIslandsField.combinedOceanWeight(this.seed, x, z) > 0.0
                    && BiomeBorderField.biomeIndexAt(x + 0.5, z + 0.5, this.borderGrid,
                        BiomeBorderField.biomeCount()) == BiomeBorderField.floatingIslandsIndex()
                    && this.baseHeight(x, z) < WATER_Y - 1.0;
                if (ok) {
                    usable[ix * n + iz] = true;
                    any = true;
                }
            }
        }
        if (!any) {
            return new double[]{fx, fz};
        }
        int dirs = 16;
        double[] cos = new double[dirs];
        double[] sin = new double[dirs];
        for (int k = 0; k < dirs; k++) {
            double a = k * Math.PI * 2.0 / dirs;
            cos[k] = Math.cos(a);
            sin[k] = Math.sin(a);
        }
        int bestIx = half;
        int bestIz = half;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int ix = 0; ix < n; ix++) {
            for (int iz = 0; iz < n; iz++) {
                if (!usable[ix * n + iz]) {
                    continue;
                }
                int minRay = half;
                for (int k = 0; k < dirs && minRay > 0; k++) {
                    int clear = half;
                    for (int t = 1; t <= minRay; t++) {
                        int qx = ix + (int) Math.round(cos[k] * t);
                        int qz = iz + (int) Math.round(sin[k] * t);
                        if (qx < 0 || qz < 0 || qx >= n || qz >= n || !usable[qx * n + qz]) {
                            clear = t - 1;
                            break;
                        }
                    }
                    if (clear < minRay) {
                        minRay = clear;
                    }
                }
                int ox = (ix - half) * step;
                int oz = (iz - half) * step;
                double score = minRay * step - 0.15 * Math.hypot(ox, oz);
                if (score > bestScore) {
                    bestScore = score;
                    bestIx = ix;
                    bestIz = iz;
                }
            }
        }
        return new double[]{fx + (bestIx - half) * step, fz + (bestIz - half) * step};
    }

    private Cluster computeCluster(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, CLUSTER_SALT, cellX, cellZ), CLUSTER_RANDOM_SALT, 0L, 0L));
        double cellCx = cellX * ISLAND_CELL + ISLAND_CELL * 0.5;
        double cellCz = cellZ * ISLAND_CELL + ISLAND_CELL * 0.5;
        boolean nearMountains = this.nearMountains(cellCx, cellCz);
        double chance = nearMountains ? 1.0 : ISLAND_CHANCE;
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedFloating(cellX, cellZ);
        if (forced == null && rng.nextDouble() > chance) {
            return null;
        }
        int attempts = forced != null ? 64 : (nearMountains ? 26 : 14);
        double[] anchorCenter = null;
        if (forced != null && BiomeBorderField.isAnchorWorld()) {
            // The anchor's fixed floating site sits near a coast in the compact layout; find the widest usable
            // open-sea spot inside the pocket so the guaranteed islands can be full-size instead of tiny coastal
            // islets. Purely deterministic and cached with the cluster.
            anchorCenter = this.forcedAnchorCenter(forced[0], forced[1]);
        }
        for (int attempt = 0; attempt < attempts; attempt++) {
            // Near-mountain cells (and small custom-radius worlds) get extra fallback attempts with smaller
            // solo-ish islets so narrow coastal water pockets still receive floating islands.
            boolean fallbackSmall = (nearMountains && attempt >= 16) || (forced != null && attempt >= 14);
            boolean tinySmall = forced != null && attempt >= 28;
            boolean forcedSmall = forced != null && fallbackSmall;
            // Anchor worlds: keep floating islands at normal all-biomes size instead of shrinking them with the
            // world radius; small sea pockets still fall back to medium/tiny islets via the attempt loop.
            double featureScale = Math.max(1.0, AnchorLayout.featureScale());
            double cx;
            double cz;
            if (forced != null) {
                cx = anchorCenter != null ? anchorCenter[0] : forced[0];
                cz = anchorCenter != null ? anchorCenter[1] : forced[1];
                if (forcedSmall) {
                    double off = (tinySmall ? 28.0 : 18.0) * Math.max(AnchorLayout.featureScale(), 0.75);
                    if (tinySmall) {
                        int k = attempt - 28;
                        double rr = off * Math.sqrt((k + 0.5) / 36.0);
                        double aa = k * 2.399963229728653;
                        cx += Math.cos(aa) * rr;
                        cz += Math.sin(aa) * rr;
                    } else {
                        cx += (rng.nextDouble() * 2.0 - 1.0) * off;
                        cz += (rng.nextDouble() * 2.0 - 1.0) * off;
                    }
                }
            } else {
                cx = cellX * ISLAND_CELL + ISLAND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 14.0;
                cz = cellZ * ISLAND_CELL + ISLAND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 14.0;
            }
            if (this.borderGrid > 0) {
                if (!this.centerInOceanBiome(cx, cz, false) || !this.isOverSeaColumn((int) Math.floor(cx),
                    (int) Math.floor(cz))) {
                    continue;
                }
            }
            double mainR = tinySmall ? 4.5 + rng.nextDouble() * 3.0
                : (fallbackSmall ? 8.5 + rng.nextDouble() * 5.0 : 12.0 + rng.nextDouble() * 11.0);
            mainR = Math.max(tinySmall ? 1.5 : 3.2, mainR * featureScale);
            int mainTop = 108 + rng.nextInt(42);
            double mainDepth = Math.max(4.0,
                (16.0 + rng.nextDouble() * Math.min(38.0, Math.max(5.0, mainTop - 88.0))) * featureScale);
            // Pond parameters are decided before cuts so we can keep the pond basin pristine.
            Pond pond = null;
            int[][] fallCols = null;
            int fallTop = Integer.MIN_VALUE;
            if (mainR >= 14.5 && rng.nextDouble() < 0.52) {
                double pa = rng.nextDouble() * Math.PI * 2.0;
                double pR = clamp(mainR * (0.17 + rng.nextDouble() * 0.08), 2.4, 4.8);
                double prx = pR;
                double prz = pR * (0.76 + rng.nextDouble() * 0.38);
                double pcx = cx + Math.cos(pa) * mainR * 0.12;
                double pcz = cz + Math.sin(pa) * mainR * 0.12;
                int waterY = mainTop - 1;
                pond = new Pond(pcx, pcz, prx, prz, rng.nextDouble() * Math.PI, waterY,
                    2 + rng.nextInt(2), rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0);
                // Pick one or two adjacent waterfall columns inside the pond.
                int baseX = (int) Math.floor(pcx + Math.cos(pa) * prx * 0.30);
                int baseZ = (int) Math.floor(pcz + Math.sin(pa) * prz * 0.30);
                List<int[]> cols = new ArrayList<>();
                if (pond.shape(this.noise, baseX + 0.5, baseZ + 0.5) < 0.88) {
                    cols.add(new int[]{baseX, baseZ});
                    int[][] dirs = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
                    int start = rng.nextInt(4);
                    for (int di = 0; di < 4 && cols.size() < 2; di++) {
                        int[] d = dirs[(start + di) % 4];
                        int nx = baseX + d[0];
                        int nz = baseZ + d[1];
                        if (pond.shape(this.noise, nx + 0.5, nz + 0.5) < 0.88) {
                            cols.add(new int[]{nx, nz});
                        }
                    }
                }
                if (!cols.isEmpty()) {
                    fallCols = cols.toArray(new int[0][]);
                    fallTop = waterY;
                } else {
                    pond = null;
                }
            }
            List<Island> islands = new ArrayList<>();
            Island main = this.buildIsland(cx, cz, mainTop, mainR, mainDepth, true, false, pond,
                fallCols, fallTop, rng);
            islands.add(main);
            Island satellite = null;
            if (!forcedSmall && rng.nextDouble() < (nearMountains ? 0.88 : 0.55)) {
                double satR = Math.max(2.0, (7.5 + rng.nextDouble() * 6.5) * featureScale);
                double minDist = mainR * 0.80 + satR * 0.80 + 9.0 * Math.max(featureScale, 0.30);
                double satDist = Math.max(minDist, (30.0 + rng.nextDouble() * 10.0)
                    * Math.max(featureScale, 0.30));
                if (satDist <= 44.0 * Math.max(featureScale, 0.30)) {
                    double sa = rng.nextDouble() * Math.PI * 2.0;
                    double sx = cx + Math.cos(sa) * satDist;
                    double sz = cz + Math.sin(sa) * satDist;
                    int satTop = clampInt(mainTop + rng.nextInt(21) - 10, 102, 150);
                    double satDepth = Math.max(3.0, (12.0 + rng.nextDouble() * Math.min(26.0,
                        Math.max(4.0, satTop - 88.0))) * featureScale);
                    satellite = this.buildIsland(sx, sz, satTop, satR, satDepth, false, false, null,
                        null, Integer.MIN_VALUE, rng);
                    islands.add(satellite);
                }
            }
            // One or two tiny floating rock islets around the cluster for extra silhouette detail.
            int tinies = forcedSmall ? (tinySmall ? 0 : 1)
                : (nearMountains ? 2 + rng.nextInt(2) : 1 + rng.nextInt(2));
            for (int t = 0; t < tinies; t++) {
                double ta = rng.nextDouble() * Math.PI * 2.0;
                double td = (mainR + 10.0 * Math.max(featureScale, 0.30)) * (0.70 + rng.nextDouble() * 0.65);
                double tr = Math.max(1.2, (2.8 + rng.nextDouble() * 2.6) * featureScale);
                double tx = cx + Math.cos(ta) * td;
                double tz = cz + Math.sin(ta) * td;
                int tTop = clampInt(mainTop + rng.nextInt(25) - 15, 100, 152);
                islands.add(this.buildIsland(tx, tz, tTop, tr,
                    Math.max(2.5, (5.0 + rng.nextDouble() * 6.0) * featureScale), false, true,
                    null, null, Integer.MIN_VALUE, rng));
            }
            List<Bridge> bridges = new ArrayList<>();
            if (satellite != null && rng.nextDouble() < 0.78) {
                Bridge bridge = this.tryCreateBridge(main, satellite, rng);
                if (bridge != null) {
                    bridges.add(bridge);
                }
            }
            double reach = 0.0;
            for (Island isl : islands) {
                double d = Math.hypot(isl.centerX - cx, isl.centerZ - cz) + isl.reach;
                if (d > reach) {
                    reach = d;
                }
            }
            reach += Math.max(1.0, 2.0 * featureScale);
            if (reach > MAX_CLUSTER_REACH) {
                continue;
            }
            if (this.borderGrid > 0) {
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - reach),
                        (int) Math.floor(cz - reach), (int) Math.ceil(cx + reach),
                        (int) Math.ceil(cz + reach))
                    || !this.clusterOverSea(islands, bridges)) {
                    continue;
                }
            }
            return new Cluster(cellX, cellZ, cx, cz, reach,
                islands.toArray(new Island[0]), bridges.toArray(new Bridge[0]));
        }
        return null;
    }

    private Bridge tryCreateBridge(Island a, Island b, Random rng) {
        double dx = b.centerX - a.centerX;
        double dz = b.centerZ - a.centerZ;
        double len = Math.hypot(dx, dz);
        if (len < 1.0) {
            return null;
        }
        double ux = dx / len;
        double uz = dz / len;
        double ax = a.centerX + ux * a.topRadius * 0.62;
        double az = a.centerZ + uz * a.topRadius * 0.62;
        double bx = b.centerX - ux * b.topRadius * 0.62;
        double bz = b.centerZ - uz * b.topRadius * 0.62;
        double span = Math.hypot(bx - ax, bz - az);
        if (span < 8.0 || span > 42.0) {
            return null;
        }
        double y0 = a.topY;
        double y1 = b.topY;
        double arch = 0.8 + rng.nextDouble() * 1.5;
        double halfWidth = 1.15 + rng.nextDouble() * 0.45;
        double px = -uz;
        double pz = ux;
        List<Post> posts = new ArrayList<>();
        int count = Math.max(2, (int) Math.floor(span / 7.0));
        for (int i = 0; i < count; i++) {
            double ft = (i + 0.5) / count;
            double pxC = ax + (bx - ax) * ft;
            double pzC = az + (bz - az) * ft;
            double c = clamp(ft, 0.0, 1.0);
            double deckY = y0 + (y1 - y0) * c + arch * Math.sin(Math.PI * c);
            int side = (i % 2 == 0) ? 1 : -1;
            double off = (halfWidth + 0.55) * side;
            int postX = (int) Math.floor(pxC + px * off);
            int postZ = (int) Math.floor(pzC + pz * off);
            posts.add(new Post(postX, (int) Math.floor(deckY + 0.5), postZ));
        }
        return new Bridge(ax, az, y0, bx, bz, y1, arch, halfWidth, posts.toArray(new Post[0]));
    }

    private Island buildIsland(double cx, double cz, int topY, double topR, double depth,
                               boolean main, boolean tiny, Pond pond, int[][] fallCols, int fallTop, Random rng) {
        IslandBuilder ib = new IslandBuilder(cx, cz, topY, topR, rng);
        if (tiny) {
            double halfThick = 1.0 + rng.nextDouble() * 0.9;
            ib.disc(cx, cz, topY, topR * (0.9 + rng.nextDouble() * 0.4), topR * (0.75 + rng.nextDouble() * 0.35),
                halfThick, rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.05,
                (rng.nextDouble() * 2.0 - 1.0) * 0.05);
            double bx = cx + (rng.nextDouble() * 2.0 - 1.0) * topR * 0.25;
            double bz = cz + (rng.nextDouble() * 2.0 - 1.0) * topR * 0.25;
            ib.cone(bx, bz, topY - 1.0, topR * (0.62 + rng.nextDouble() * 0.25),
                topR * (0.62 + rng.nextDouble() * 0.25), 0.10 + rng.nextDouble() * 0.18,
                Math.max(68.0, topY - depth), (rng.nextDouble() * 2.0 - 1.0) * 0.8,
                (rng.nextDouble() * 2.0 - 1.0) * 0.8);
            int extra = 1 + rng.nextInt(2);
            for (int i = 0; i < extra; i++) {
                double a = rng.nextDouble() * Math.PI * 2.0;
                double d = topR * (0.2 + rng.nextDouble() * 0.45);
                double r = 0.9 + rng.nextDouble() * 1.8;
                ib.blob(cx + Math.cos(a) * d, topY - depth * (0.35 + rng.nextDouble() * 0.45),
                    cz + Math.sin(a) * d, r * 1.2, r * (0.9 + rng.nextDouble() * 0.8), r * 1.1, a);
            }
            double reach = ib.reach + 2.6;
            return new Island(cx, cz, topY, topR, topY - depth, reach, false, true, null, null,
                Integer.MIN_VALUE, ib.prims.toArray(new PrimitiveSculpt.Prim[0]),
                ib.cuts.toArray(new PrimitiveSculpt.Cut[0]), rng.nextDouble() * 360.0,
                rng.nextDouble() * 360.0, 1.1 + rng.nextDouble() * 0.5);
        }
        // Multi-lobe grassy top plateau.
        double mainRx = topR * (0.86 + rng.nextDouble() * 0.22);
        double mainRz = topR * (0.70 + rng.nextDouble() * 0.26);
        double mainAngle = rng.nextDouble() * Math.PI;
        double halfThick = (main ? 3.2 + rng.nextDouble() * 2.2 : 2.4 + rng.nextDouble() * 1.7);
        ib.disc(cx, cz, topY, mainRx, mainRz, halfThick, mainAngle,
            (rng.nextDouble() * 2.0 - 1.0) * 0.022, (rng.nextDouble() * 2.0 - 1.0) * 0.022);
        int lobes = main ? 2 + rng.nextInt(2) : 1 + rng.nextInt(2);
        for (int l = 0; l < lobes; l++) {
            double la = rng.nextDouble() * Math.PI * 2.0;
            double ld = topR * (0.28 + rng.nextDouble() * 0.34);
            double lx = cx + Math.cos(la) * ld;
            double lz = cz + Math.sin(la) * ld;
            double lrx = topR * (0.32 + rng.nextDouble() * 0.30);
            double lrz = lrx * (0.72 + rng.nextDouble() * 0.36);
            int ly = topY - (rng.nextDouble() < 0.42 ? 1 : 0);
            ib.disc(lx, lz, ly, lrx, lrz, halfThick * (0.55 + rng.nextDouble() * 0.35),
                rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.035,
                (rng.nextDouble() * 2.0 - 1.0) * 0.035);
        }
        // Low rolling grass mounds on the plateau surface so the top is not a flat table.
        int mounds = main ? 1 + rng.nextInt(3) : rng.nextInt(2);
        for (int m = 0; m < mounds; m++) {
            double ma = rng.nextDouble() * Math.PI * 2.0;
            double md = topR * (0.14 + rng.nextDouble() * 0.42);
            double mx = cx + Math.cos(ma) * md;
            double mz = cz + Math.sin(ma) * md;
            double mrx = topR * (0.15 + rng.nextDouble() * 0.16);
            double mrz = mrx * (0.72 + rng.nextDouble() * 0.38);
            if (pond != null && Math.hypot(mx - pond.centerX, mz - pond.centerZ)
                < pond.maxRadius() + Math.max(mrx, mrz) + 1.8) {
                continue;
            }
            ib.blob(mx, topY - 0.4 + rng.nextDouble() * 0.7, mz, mrx,
                1.2 + rng.nextDouble() * 1.5, mrz, ma);
        }
        // Tapered inverted rock body cones hanging under the plateau.
        int bodyCones = main ? 2 + rng.nextInt(2) : 1 + rng.nextInt(2);
        for (int b = 0; b < bodyCones; b++) {
            double ba = rng.nextDouble() * Math.PI * 2.0;
            double off = topR * (0.04 + rng.nextDouble() * 0.30) * (b == 0 ? 0.6 : 1.0);
            double bx = cx + Math.cos(ba) * off;
            double bz = cz + Math.sin(ba) * off;
            double brx = topR * (0.50 + rng.nextDouble() * 0.34);
            double brz = brx * (0.75 + rng.nextDouble() * 0.34);
            double bottom = Math.max(72.0, topY - depth * (0.62 + rng.nextDouble() * 0.32) - rng.nextDouble() * 4.0);
            ib.cone(bx, bz, topY - 2.0 - rng.nextDouble() * 2.0, brx, brz,
                0.10 + rng.nextDouble() * 0.16, bottom, (rng.nextDouble() * 2.0 - 1.0) * 1.3,
                (rng.nextDouble() * 2.0 - 1.0) * 1.3);
        }
        // Rounded side bulges.
        int sideBlobs = main ? 2 + rng.nextInt(2) : 1 + rng.nextInt(2);
        for (int b = 0; b < sideBlobs; b++) {
            double ba = rng.nextDouble() * Math.PI * 2.0;
            double d = topR * (0.28 + rng.nextDouble() * 0.32);
            double y = topY - (depth * (0.16 + rng.nextDouble() * 0.44));
            double r = topR * (0.26 + rng.nextDouble() * 0.20);
            ib.blob(cx + Math.cos(ba) * d, y, cz + Math.sin(ba) * d, r,
                r * (0.72 + rng.nextDouble() * 0.45), r * (0.78 + rng.nextDouble() * 0.35), ba);
        }
        // Hanging stalactite spikes beneath the body.
        int spikes = main ? 2 + rng.nextInt(3) : 1 + rng.nextInt(2);
        for (int s = 0; s < spikes; s++) {
            double sa = rng.nextDouble() * Math.PI * 2.0;
            double d = topR * (0.05 + rng.nextDouble() * 0.40);
            double sx = cx + Math.cos(sa) * d;
            double sz = cz + Math.sin(sa) * d;
            double sy = Math.max(84.0, topY - depth * (0.55 + rng.nextDouble() * 0.30));
            double bottom = Math.max(70.0, sy - 6.0 - rng.nextDouble() * 12.0);
            double sr = 1.2 + rng.nextDouble() * 1.9;
            ib.cone(sx, sz, sy, sr, sr * (0.75 + rng.nextDouble() * 0.35),
                0.03 + rng.nextDouble() * 0.08, bottom, (rng.nextDouble() * 2.0 - 1.0) * 0.7,
                (rng.nextDouble() * 2.0 - 1.0) * 0.7);
        }
        // Strata shelves jutting out of the sides.
        int shelves = rng.nextInt(3);
        for (int s = 0; s < shelves; s++) {
            double sa = rng.nextDouble() * Math.PI * 2.0;
            double d = topR * (0.28 + rng.nextDouble() * 0.30);
            double sy = topY - (5.0 + rng.nextDouble() * Math.max(3.0, depth * 0.58));
            if (sy < 78.0) {
                sy = 78.0;
            }
            double srx = topR * (0.34 + rng.nextDouble() * 0.28);
            ib.disc(cx + Math.cos(sa) * d, cz + Math.sin(sa) * d, sy, srx,
                srx * (0.66 + rng.nextDouble() * 0.32), 0.8 + rng.nextDouble() * 0.8,
                sa + rng.nextDouble() * 0.8, (rng.nextDouble() * 2.0 - 1.0) * 0.045,
                (rng.nextDouble() * 2.0 - 1.0) * 0.045);
        }
        // A couple of low mossy boulders on the plateau rim (kept clear of any pond).
        int boulders = main ? 1 + rng.nextInt(2) : rng.nextInt(2);
        for (int b = 0; b < boulders; b++) {
            double ba = rng.nextDouble() * Math.PI * 2.0;
            double d = topR * (0.52 + rng.nextDouble() * 0.24);
            double bx = cx + Math.cos(ba) * d;
            double bz = cz + Math.sin(ba) * d;
            if (pond != null && Math.hypot(bx - pond.centerX, bz - pond.centerZ)
                < pond.maxRadius() + 4.0) {
                continue;
            }
            double br = 1.1 + rng.nextDouble() * 1.7;
            ib.blob(bx, topY + br * 0.35, bz, br, br * (0.7 + rng.nextDouble() * 0.5), br * 0.9,
                rng.nextDouble() * Math.PI);
        }
        // Small cave pockets / side bites, kept away from the pond basin.
        int caves = main ? 3 + rng.nextInt(3) : 1 + rng.nextInt(2);
        for (int c = 0; c < caves; c++) {
            double ca = rng.nextDouble() * Math.PI * 2.0;
            double nearEdge = rng.nextDouble() < 0.48 ? 0.56 + rng.nextDouble() * 0.20
                : 0.10 + rng.nextDouble() * 0.42;
            double rad = topR * nearEdge;
            double ccx = cx + Math.cos(ca) * rad;
            double ccz = cz + Math.sin(ca) * rad;
            double ccy = topY - (6.0 + rng.nextDouble() * Math.max(2.0, depth * 0.48));
            double crx = 2.0 + rng.nextDouble() * 2.2;
            double cry = 1.4 + rng.nextDouble() * 1.5;
            double crz = 2.0 + rng.nextDouble() * 2.2;
            if (pond != null && Math.hypot(ccx - pond.centerX, ccz - pond.centerZ)
                < pond.maxRadius() + 5.0 + Math.max(crx, crz)) {
                continue;
            }
            ib.cut(ccx, ccy, ccz, crx, cry, crz, rng.nextDouble() * Math.PI);
            if (rng.nextDouble() < 0.42) {
                double da = rng.nextDouble() * Math.PI * 2.0;
                ib.cut(ccx + Math.cos(da) * 2.4, ccy - 0.6 + rng.nextDouble() * 1.2,
                    ccz + Math.sin(da) * 2.4, crx * (0.65 + rng.nextDouble() * 0.25),
                    cry * (0.75 + rng.nextDouble() * 0.25), crz * (0.65 + rng.nextDouble() * 0.25),
                    rng.nextDouble() * Math.PI);
            }
        }
        int bites = main ? 1 + rng.nextInt(2) : rng.nextInt(2);
        for (int b = 0; b < bites; b++) {
            double ba = rng.nextDouble() * Math.PI * 2.0;
            double d = topR * (0.42 + rng.nextDouble() * 0.36);
            double bx = cx + Math.cos(ba) * d;
            double bz = cz + Math.sin(ba) * d;
            double by = topY - (depth * (0.26 + rng.nextDouble() * 0.40));
            double rx = 2.4 + rng.nextDouble() * 3.0;
            double ry = 1.8 + rng.nextDouble() * 2.0;
            if (pond != null && Math.hypot(bx - pond.centerX, bz - pond.centerZ)
                < pond.maxRadius() + 5.0 + rx) {
                continue;
            }
            ib.cut(bx, by, bz, rx, ry, rx * (0.75 + rng.nextDouble() * 0.3), ba);
        }
        double warpAmp = (main ? 1.7 : 1.2) + rng.nextDouble() * 0.7;
        double reach = ib.reach + warpAmp * 1.5 + 2.0;
        double bottomY = Math.max(68.0, topY - depth);
        return new Island(cx, cz, topY, topR, bottomY, reach, main, false, pond, fallCols, fallTop,
            ib.prims.toArray(new PrimitiveSculpt.Prim[0]), ib.cuts.toArray(new PrimitiveSculpt.Cut[0]),
            rng.nextDouble() * 360.0, rng.nextDouble() * 360.0, warpAmp);
    }

    /** True when the column belongs to the combined ocean surface (smooth ocean weight + global height under sea). */
    private boolean isOverSeaColumn(int x, int z) {
        if (this.borderGrid <= 0) {
            return true;
        }
        return this.baseHeight(x, z) < WATER_Y - 1.0
            && FloatingIslandsField.combinedOceanWeight(this.seed, x, z) > 0.0;
    }

    /**
     * Islands must always hover over open sea. In combined mode the global height blend is checked around every
     * island footprint (and along bridges) so no floating island can ever generate over another biome's land.
     */
    private boolean clusterOverSea(List<Island> islands, List<Bridge> bridges) {
        for (Island isl : islands) {
            int cx = (int) Math.floor(isl.centerX);
            int cz = (int) Math.floor(isl.centerZ);
            if (!this.isOverSeaColumn(cx, cz)) {
                return false;
            }
            double ring = Math.min(isl.reach * 0.90, isl.topRadius * 1.35 + 2.0);
            for (int k = 0; k < 12; k++) {
                double a = k * Math.PI / 6.0;
                int x = (int) Math.floor(isl.centerX + Math.cos(a) * ring);
                int z = (int) Math.floor(isl.centerZ + Math.sin(a) * ring);
                if (!this.isOverSeaColumn(x, z)) {
                    return false;
                }
            }
        }
        for (Bridge br : bridges) {
            for (int i = 0; i <= 4; i++) {
                double t = i / 4.0;
                int x = (int) Math.floor(br.x0 + (br.x1 - br.x0) * t);
                int z = (int) Math.floor(br.z0 + (br.z1 - br.z0) * t);
                if (!this.isOverSeaColumn(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * True when the cell lies close to the Mountains biome (checked by ring sampling of the low-frequency climate
     * layout). Near-mountain ocean cells get guaranteed cluster chance, more placement attempts and richer clusters
     * (extra satellites/islets), so floating islands visibly gather along the mountain coast.
     */
    private boolean nearMountains(double x, double z) {
        if (this.borderGrid <= 0) {
            return false;
        }
        int midx = BiomeBorderField.mountainsIndex();
        int count = BiomeBorderField.biomeCount();
        if (midx < 0 || midx >= count || count <= 1) {
            return false;
        }
        double[] radii = {180.0, 350.0, 540.0};
        for (int r = 0; r < radii.length; r++) {
            for (int k = 0; k < 8; k++) {
                double a = k * Math.PI / 4.0 + r * 0.31;
                if (BiomeBorderField.lowBiomeIndexAt(x + Math.cos(a) * radii[r], z + Math.sin(a) * radii[r],
                    this.borderGrid, count) == midx) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean centerInOceanBiome(double cx, double cz, boolean allowSpecialSea) {
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.floatingIslandsIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return false;
        }
        if (BiomeBorderField.lowBiomeIndexAt(cx, cz, this.borderGrid, count) == idx
            || BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count) == idx) {
            return true;
        }
        int sea = BiomeBorderField.seaIndex();
        return allowSpecialSea && sea >= 0 && sea < count
            && (BiomeBorderField.lowBiomeIndexAt(cx, cz, this.borderGrid, count) == sea
                || BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count) == sea);
    }

    private boolean overlapsHigherPriorityRoute(int minX, int minZ, int maxX, int maxZ) {
        if (VolcanoField.combinedSiteCoreIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (MountainsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ)) {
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

    // ---------------------------------------------------------------------------------------------
    // Reef generation
    // ---------------------------------------------------------------------------------------------

    private Reef computeReef(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, REEF_SALT, cellX, cellZ), REEF_RANDOM_SALT, 0L, 0L));
        if (rng.nextDouble() > REEF_CHANCE) {
            return null;
        }
        for (int attempt = 0; attempt < 8; attempt++) {
            double cx = cellX * REEF_CELL + REEF_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
            double cz = cellZ * REEF_CELL + REEF_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
            if (this.borderGrid > 0 && (!this.centerInOceanBiome(cx, cz, true)
                || !this.isOverSeaColumn((int) Math.floor(cx), (int) Math.floor(cz)))) {
                continue;
            }
            double floorH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            if (floorH > WATER_Y - 2.0) {
                continue;
            }
            double preReach = 16.0;
            if (this.borderGrid > 0 && this.overlapsHigherPriorityRoute((int) Math.floor(cx - preReach),
                (int) Math.floor(cz - preReach), (int) Math.ceil(cx + preReach), (int) Math.ceil(cz + preReach))) {
                continue;
            }
            List<PrimitiveSculpt.Prim> prims = new ArrayList<>();
            List<PrimitiveSculpt.Cut> cuts = new ArrayList<>();
            double reach = 0.0;
            int topEstimate = (int) Math.floor(floorH);
            boolean peek = rng.nextDouble() < 0.48;
            int top = peek ? WATER_Y + 1 + rng.nextInt(4) : WATER_Y - 4 + rng.nextInt(4);
            if (top < floorH + 4.0) {
                top = (int) Math.ceil(floorH) + 4;
            }
            int lumps = 1 + rng.nextInt(3);
            for (int l = 0; l < lumps; l++) {
                double a = rng.nextDouble() * Math.PI * 2.0;
                double d = l == 0 ? rng.nextDouble() * 1.4 : 2.4 + rng.nextDouble() * 3.0;
                double lx = cx + Math.cos(a) * d;
                double lz = cz + Math.sin(a) * d;
                double topR = 1.5 + rng.nextDouble() * 1.7;
                double topRz = topR * (0.78 + rng.nextDouble() * 0.34);
                int lTop = l == 0 ? top : top - rng.nextInt(4);
                if (lTop < floorH + 3.5) {
                    lTop = (int) Math.ceil(floorH) + 4;
                }
                double lBottom = floorH - 1.8;
                // Narrow near-vertical coral/rock spire: only a small base collar instead of a huge seabed mound.
                double bottomScale = 0.86 + rng.nextDouble() * 0.34;
                double angle = rng.nextDouble() * Math.PI;
                double phase = rng.nextDouble() * Math.PI * 2.0;
                double phase2 = rng.nextDouble() * Math.PI * 2.0;
                prims.add(PrimitiveSculpt.cone(lx, lBottom, lz, lTop, topR, topRz, bottomScale, angle,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.6, (rng.nextDouble() * 2.0 - 1.0) * 0.6, phase, phase2));
                double headR = topR * (0.82 + rng.nextDouble() * 0.26);
                prims.add(PrimitiveSculpt.blob(lx + (rng.nextDouble() * 2.0 - 1.0) * 0.5,
                    lTop - 0.6 + rng.nextDouble() * 1.2, lz + (rng.nextDouble() * 2.0 - 1.0) * 0.5,
                    headR, 1.1 + rng.nextDouble() * 1.3, headR * (0.78 + rng.nextDouble() * 0.28),
                    rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.08,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.08, phase, phase2));
                if (rng.nextDouble() < 0.42) {
                    double ka = rng.nextDouble() * Math.PI * 2.0;
                    double kd = topR * (0.72 + rng.nextDouble() * 0.30);
                    double kr = topR * (0.34 + rng.nextDouble() * 0.26);
                    prims.add(PrimitiveSculpt.blob(lx + Math.cos(ka) * kd,
                        lTop - (2.0 + rng.nextDouble() * 4.0), lz + Math.sin(ka) * kd,
                        kr, kr * (0.85 + rng.nextDouble() * 0.45), kr * 0.9, ka,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.08, (rng.nextDouble() * 2.0 - 1.0) * 0.08,
                        phase, phase2));
                }
                if (l == 0 && peek && rng.nextDouble() < 0.55) {
                    double sr = 1.1 + rng.nextDouble() * 1.2;
                    prims.add(PrimitiveSculpt.disc(lx + (rng.nextDouble() * 2.0 - 1.0) * 1.2,
                        lTop + 0.5 - 0.7, lz + (rng.nextDouble() * 2.0 - 1.0) * 1.2, sr,
                        sr * (0.72 + rng.nextDouble() * 0.26), 0.7, rng.nextDouble() * Math.PI,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.06, (rng.nextDouble() * 2.0 - 1.0) * 0.06,
                        phase, phase2));
                }
                reach = Math.max(reach, Math.hypot(lx - cx, lz - cz)
                    + topR * Math.max(1.0, bottomScale) * 1.30 + 1.5);
                topEstimate = Math.max(topEstimate, lTop + 2);
            }
            int caveCuts = rng.nextInt(2);
            for (int c = 0; c < caveCuts; c++) {
                double a = rng.nextDouble() * Math.PI * 2.0;
                double d = rng.nextDouble() * 1.8;
                double y = floorH + 2.0 + rng.nextDouble() * Math.max(1.0, (top - floorH) * 0.45);
                cuts.add(PrimitiveSculpt.cut(cx + Math.cos(a) * d, y, cz + Math.sin(a) * d,
                    1.2 + rng.nextDouble() * 1.2, 0.9 + rng.nextDouble() * 0.9,
                    1.2 + rng.nextDouble() * 1.2, rng.nextDouble() * Math.PI,
                    rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0));
            }
            double warpAmp = 0.8 + rng.nextDouble() * 0.4;
            reach += warpAmp * 1.4 + 1.5;
            if (this.borderGrid > 0) {
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - reach),
                    (int) Math.floor(cz - reach), (int) Math.ceil(cx + reach), (int) Math.ceil(cz + reach))) {
                    continue;
                }
                boolean overSea = true;
                double rr = Math.min(reach * 0.65, 9.0);
                for (int k = 0; k < 6; k++) {
                    double a = k * Math.PI / 3.0;
                    if (!this.isOverSeaColumn((int) Math.floor(cx + Math.cos(a) * rr),
                        (int) Math.floor(cz + Math.sin(a) * rr))) {
                        overSea = false;
                        break;
                    }
                }
                if (!overSea) {
                    continue;
                }
            }
            return new Reef(cellX, cellZ, cx, cz, reach, topEstimate,
                prims.toArray(new PrimitiveSculpt.Prim[0]), cuts.toArray(new PrimitiveSculpt.Cut[0]),
                rng.nextDouble() * 360.0, rng.nextDouble() * 360.0, warpAmp);
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning and materials
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(
        int groundTop,
        int topSolid,
        int waterLevel,
        int[] spanLow,
        int[] spanHigh,
        byte[] spanKind,
        byte coastStyle
    ) {
        public boolean hasSpans() {
            return this.spanLow.length > 0;
        }
    }

    private static final class IslandBuilder {
        final double cx;
        final double cz;
        final int topY;
        final double topR;
        final Random rng;
        final List<PrimitiveSculpt.Prim> prims = new ArrayList<>();
        final List<PrimitiveSculpt.Cut> cuts = new ArrayList<>();
        double reach = 0.0;
        int topEstimate;

        IslandBuilder(double cx, double cz, int topY, double topR, Random rng) {
            this.cx = cx;
            this.cz = cz;
            this.topY = topY;
            this.topR = topR;
            this.rng = rng;
            this.topEstimate = topY + 1;
        }

        void touch(double x, double z, double radius) {
            double d = Math.hypot(x - this.cx, z - this.cz) + radius * 1.38 + 2.5;
            if (d > this.reach) {
                this.reach = d;
            }
        }

        void disc(double x, double z, double topBlockY, double rx, double rz, double halfThick,
                  double angle, double tiltX, double tiltZ) {
            double cy = topBlockY + 0.5 - halfThick;
            this.prims.add(PrimitiveSculpt.disc(x, cy, z, rx, rz, halfThick, angle, tiltX, tiltZ,
                this.rng.nextDouble() * Math.PI * 2.0, this.rng.nextDouble() * Math.PI * 2.0));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(topBlockY + 2.0));
        }

        void blob(double x, double yCenter, double z, double rx, double ry, double rz, double angle) {
            this.prims.add(PrimitiveSculpt.blob(x, yCenter, z, rx, ry, rz, angle,
                (this.rng.nextDouble() * 2.0 - 1.0) * 0.13, (this.rng.nextDouble() * 2.0 - 1.0) * 0.13,
                this.rng.nextDouble() * Math.PI * 2.0, this.rng.nextDouble() * Math.PI * 2.0));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(yCenter + ry + 1.0));
        }

        void cone(double x, double z, double topBlockY, double rx, double rz, double bottomScale,
                  double bottomY, double tiltU, double tiltV) {
            this.prims.add(PrimitiveSculpt.cone(x, bottomY, z, topBlockY, rx, rz, bottomScale,
                this.rng.nextDouble() * Math.PI, tiltU, tiltV,
                this.rng.nextDouble() * Math.PI * 2.0, this.rng.nextDouble() * Math.PI * 2.0));
            this.touch(x, z, Math.max(rx, rz) * Math.max(1.0, bottomScale));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(topBlockY + 2.0));
        }

        void cut(double x, double yCenter, double z, double rx, double ry, double rz, double angle) {
            this.cuts.add(PrimitiveSculpt.cut(x, yCenter, z, rx, ry, rz, angle,
                this.rng.nextDouble() * Math.PI * 2.0, this.rng.nextDouble() * Math.PI * 2.0));
        }
    }

    public ColumnPlan planColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double base = this.baseHeight(x, z);
        int groundTop = (int) Math.floor(base);
        int waterLevel = groundTop < WATER_Y ? WATER_Y : Integer.MIN_VALUE;
        byte coastStyle = COAST_LUSH;
        if (this.borderGrid > 0 && groundTop >= WATER_Y) {
            int other = BiomeBorderField.lowNearestNonOceanIndex(x + 0.5, z + 0.5);
            if (other >= 0) {
                if (other == BiomeBorderField.archIndex() || other == BiomeBorderField.layeredIndex()) {
                    coastStyle = COAST_DESERT;
                } else if (other == BiomeBorderField.volcanoIndex()) {
                    coastStyle = COAST_VOLCANIC;
                }
            }
        }
        List<int[]> spans = new ArrayList<>();

        int ccx = Math.floorDiv(x, ISLAND_CELL);
        int ccz = Math.floorDiv(z, ISLAND_CELL);
        for (int cx = ccx - 1; cx <= ccx + 1; cx++) {
            for (int cz = ccz - 1; cz <= ccz + 1; cz++) {
                Cluster cluster = this.clusterAt(cx, cz);
                if (cluster == null) {
                    continue;
                }
                double dcx = px - cluster.centerX;
                double dcz = pz - cluster.centerZ;
                if (dcx * dcx + dcz * dcz > (cluster.reach + 3.0) * (cluster.reach + 3.0)) {
                    continue;
                }
                for (Island isl : cluster.islands) {
                    double dx = px - isl.centerX;
                    double dz = pz - isl.centerZ;
                    if (dx * dx + dz * dz > (isl.reach + 2.0) * (isl.reach + 2.0)) {
                        continue;
                    }
                    this.appendIslandSpans(isl, x, z, groundTop, spans);
                }
                for (Bridge bridge : cluster.bridges) {
                    bridge.appendSpans(x, z, spans);
                }
            }
        }
        int rcx = Math.floorDiv(x, REEF_CELL);
        int rcz = Math.floorDiv(z, REEF_CELL);
        for (int cx = rcx - 1; cx <= rcx + 1; cx++) {
            for (int cz = rcz - 1; cz <= rcz + 1; cz++) {
                Reef reef = this.reefAt(cx, cz);
                if (reef == null) {
                    continue;
                }
                double dx = px - reef.centerX;
                double dz = pz - reef.centerZ;
                if (dx * dx + dz * dz > (reef.reach + 2.0) * (reef.reach + 2.0)) {
                    continue;
                }
                List<int[]> reefSpans = new ArrayList<>();
                PrimitiveSculpt.appendSpans(reef.prims, reef.cuts, reef.warpAmp, reef.wxPhase, reef.wzPhase,
                    this.noise, x, z, groundTop, reefSpans);
                for (int[] s : reefSpans) {
                    spans.add(new int[]{s[0], s[1], SPAN_REEF});
                }
            }
        }
        if (spans.isEmpty()) {
            int topSolid = Math.max(groundTop, waterLevel == Integer.MIN_VALUE ? groundTop : waterLevel);
            return new ColumnPlan(groundTop, topSolid, waterLevel, new int[0], new int[0], new byte[0], coastStyle);
        }
        spans.sort(Comparator.comparingInt(a -> a[0]));
        int n = spans.size();
        int[] lows = new int[n];
        int[] highs = new int[n];
        byte[] kinds = new byte[n];
        int topSolid = Math.max(groundTop, waterLevel == Integer.MIN_VALUE ? groundTop : waterLevel);
        for (int i = 0; i < n; i++) {
            int[] s = spans.get(i);
            lows[i] = s[0];
            highs[i] = s[1];
            kinds[i] = (byte) s[2];
            if (s[1] > topSolid) {
                topSolid = s[1];
            }
        }
        return new ColumnPlan(groundTop, topSolid, waterLevel, lows, highs, kinds, coastStyle);
    }

    private void appendIslandSpans(Island isl, int x, int z, int groundTop, List<int[]> out) {
        double px = x + 0.5;
        double pz = z + 0.5;
        List<int[]> local = new ArrayList<>();
        PrimitiveSculpt.appendSpans(isl.prims, isl.cuts, isl.warpAmp, isl.wxPhase, isl.wzPhase,
            this.noise, x, z, groundTop, local);
        int waterY = isl.pond == null ? Integer.MIN_VALUE : isl.pond.waterY;
        if (isl.pond != null) {
            double s = isl.pond.shape(this.noise, px, pz);
            if (s < 1.0) {
                int depth = 1 + (int) Math.floor((1.0 - s) * isl.pond.maxDepth);
                depth = Math.min(depth, isl.pond.maxDepth);
                int floorY = waterY - depth;
                boolean fall = isl.isWaterfallColumn(x, z);
                if (fall) {
                    // Waterfall column: keep the vertical shaft open from the pond down to the sea.
                    for (int[] span : local) {
                        if (span[1] < WATER_Y || span[0] > waterY) {
                            out.add(new int[]{span[0], span[1], SPAN_ISLAND});
                        }
                    }
                    out.add(new int[]{WATER_Y, waterY, SPAN_WATER});
                } else {
                    for (int[] span : local) {
                        if (span[0] <= floorY) {
                            out.add(new int[]{span[0], Math.min(span[1], floorY), SPAN_ISLAND});
                        }
                    }
                    out.add(new int[]{floorY + 1, waterY, SPAN_WATER});
                }
                return;
            }
        }
        for (int[] span : local) {
            out.add(new int[]{span[0], span[1], SPAN_ISLAND});
        }
    }

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || roll(this.seed ^ 0x91B0A7L, x, y, z) < 0.55 ? BEDROCK : STONE;
        }
        for (int i = 0; i < plan.spanLow.length; i++) {
            if (y >= plan.spanLow[i] && y <= plan.spanHigh[i]) {
                return switch (plan.spanKind[i]) {
                    case SPAN_ISLAND -> this.islandMaterial(plan, x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    case SPAN_REEF -> this.reefMaterial(plan, x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    case SPAN_BRIDGE -> PLANKS;
                    case SPAN_BRIDGE_ACCENT -> PLANKS_DARK;
                    case SPAN_WATER -> WATER;
                    default -> AIR;
                };
            }
        }
        if (y <= plan.groundTop) {
            return plan.waterLevel == Integer.MIN_VALUE ? this.coastalGroundMaterial(plan, x, y, z)
                : this.oceanFloorMaterial(plan, x, y, z);
        }
        if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
            return WATER;
        }
        return AIR;
    }

    private int islandMaterial(ColumnPlan plan, int x, int y, int z, int spanLo, int spanHi) {
        if (y == spanHi) {
            double green = this.noise.noise2(x * 0.075 + 9.3, z * 0.075 - 4.6)
                + 0.45 * this.noise.noise2(x * 0.19 - 3.1, z * 0.19 + 7.8);
            if (green > 0.38) {
                return MOSS;
            }
            if (green > -0.30) {
                return GRASS;
            }
            if (green > -0.58) {
                return PODZOL;
            }
            return this.islandRockBlock(x, y, z, spanLo, spanHi);
        }
        return this.islandRockBlock(x, y, z, spanLo, spanHi);
    }

    private int islandRockBlock(int x, int y, int z, int spanLo, int spanHi) {
        double band = y
            + 2.6 * this.noise.noise2(x * 0.024 + 8.7, z * 0.024 - 3.1)
            + 1.0 * this.noise.noise2(x * 0.067 - 5.2, z * 0.067 + 4.7);
        int bi = Math.floorMod((int) Math.floor(band), 13);
        boolean underside = y <= spanLo + 3;
        int base;
        if (underside) {
            base = switch (bi) {
                case 0, 1, 2, 3 -> DEEPSLATE;
                case 4, 5 -> TUFF;
                case 6, 7 -> STONE;
                case 8 -> DEEPSLATE;
                case 9, 10 -> ANDESITE;
                default -> DEEPSLATE;
            };
        } else {
            base = switch (bi) {
                case 0, 1, 2 -> STONE;
                case 3, 4 -> DEEPSLATE;
                case 5, 6 -> TUFF;
                case 7, 8 -> ANDESITE;
                case 9 -> COBBLE;
                case 10, 11 -> STONE;
                default -> DEEPSLATE;
            };
        }
        double moss = this.noise.noise2(x * 0.09 + 16.3, z * 0.09 - 12.4)
            + 0.35 * this.noise.noise2(x * 0.22 - 3.2, z * 0.22 + 8.6);
        if (moss > 0.36) {
            return MOSSY_COBBLE;
        }
        if (moss > 0.18 && y > spanLo + 2 && roll(this.seed ^ 0x71A2L, x, y, z) < 0.55) {
            return MOSSY_COBBLE;
        }
        if (roll(this.seed ^ 0x3C51L, x, y, z) < 0.055) {
            return COBBLE;
        }
        return base;
    }

    private int reefMaterial(ColumnPlan plan, int x, int y, int z, int spanLo, int spanHi) {
        int topDepth = spanHi - y;
        // 3D-ish patch noise (includes y) avoids vertical single-colour stripes on tall coral/rock spires.
        double p = this.noise.noise2(x * 0.16 + y * 0.21 + 4.1, z * 0.16 - y * 0.17 - 7.3)
            + 0.5 * this.noise.noise2(x * 0.31 - y * 0.25 + 1.7, z * 0.31 + y * 0.22 + 2.9);
        double q = this.noise.noise2(x * 0.22 + 8.2, z * 0.22 - 3.4);
        if (topDepth == 0) {
            if (spanHi > WATER_Y) {
                // Familiar tiny sandy/rocky reef islet with sparse coral crust on top.
                if (q > 0.42) return CORAL_PINK;
                if (q < -0.48) return CORAL_YELLOW;
                if (q > 0.18) return SAND;
                if (q < -0.26) return SANDSTONE;
                return STONE;
            }
            // Submerged reef summit: pale rock/prismarine with coral patches (not full-height stripes).
            if (q > 0.34) return CORAL_PINK;
            if (q < -0.38) return CORAL_YELLOW;
            if (p > 0.28) return PRISMARINE;
            if (p < -0.34) return SANDSTONE;
            return STONE;
        }
        if (topDepth <= 2) {
            if (spanHi > WATER_Y) {
                if (p > 0.34) return CORAL_RED;
                if (p < -0.34) return SANDSTONE;
                return q > 0.1 ? SAND : STONE;
            }
            if (p > 0.42) return CORAL_RED;
            if (p < -0.46) return CORAL_PURPLE;
            if (p > 0.16) return PRISMARINE_BRICKS;
            if (p < -0.16) return SANDSTONE;
            return PRISMARINE;
        }
        if (roll(this.seed ^ 0x5EAA1L, x, y, z) < 0.022) {
            return SEA_LANTERN;
        }
        if (p > 0.42) return PRISMARINE;
        if (p > 0.24) return DARK_PRISMARINE;
        if (p < -0.40) return GRAVEL;
        if (p < -0.22) return SANDSTONE;
        if (q > 0.38) return TUFF;
        return STONE;
    }

    private int coastalGroundMaterial(ColumnPlan plan, int x, int y, int z) {
        if (plan.coastStyle() == COAST_DESERT) {
            return this.desertCoastMaterial(plan, x, y, z);
        }
        if (plan.coastStyle() == COAST_VOLCANIC) {
            return this.volcanicCoastMaterial(plan, x, y, z);
        }
        int above = plan.groundTop - WATER_Y;
        int depth = plan.groundTop - y;
        double n = this.noise.noise2(x * 0.065 + 8.4, z * 0.065 - 3.1);
        if (above <= 1) {
            if (depth == 0) {
                double beach = this.noise.noise2(x * 0.075 + 2.1, z * 0.075 - 5.4);
                if (beach > 0.30) return GRAVEL;
                if (beach < -0.42) return CLAY;
                return SAND;
            }
            if (depth <= 2) return n < -0.24 ? SANDSTONE : SAND;
            if (depth <= 4) return SANDSTONE;
            if (depth <= 6) return depth == 5 ? STONE : SANDSTONE;
            return this.oceanFloorMaterial(plan, x, y, z);
        }
        if (above <= 3) {
            if (depth == 0) {
                if (n > 0.16) return GRASS;
                if (n > -0.12) return MOSS;
                if (n > -0.34) return SAND;
                return COARSE_DIRT;
            }
            if (depth <= 2) return n > -0.10 ? SAND : (n > -0.34 ? COARSE_DIRT : DIRT);
            if (depth <= 4) return SANDSTONE;
            if (depth <= 6) return STONE;
            return this.oceanFloorMaterial(plan, x, y, z);
        }
        // Lush coastal meadow above the beach, with normal soil/grass and vanilla biome features on top.
        if (depth == 0) {
            double broad = this.noise.noise2(x * 0.017 + 11.3, z * 0.017 - 6.8)
                + 0.40 * this.noise.noise2(x * 0.0065 - 5.4, z * 0.0065 + 11.2);
            double detail = this.noise.noise2(x * 0.075 + 2.9, z * 0.075 - 9.1);
            if (broad > 0.08) {
                return detail > 0.28 ? MOSS : GRASS;
            }
            if (broad > -0.12) {
                return detail > 0.12 ? MOSS : (detail < -0.42 ? PODZOL : GRASS);
            }
            if (broad > -0.34) {
                return detail > 0.20 ? MOSS : (detail < -0.10 ? PODZOL : COARSE_DIRT);
            }
            return detail > 0.22 ? MOSS : (detail < -0.24 ? COARSE_DIRT : PODZOL);
        }
        if (depth <= 2) {
            double sn = this.noise.noise2(x * 0.07 + 9.3, z * 0.07 - 3.7);
            if (sn > 0.24) return MOSS;
            if (sn > -0.05) return DIRT;
            if (sn > -0.34) return COARSE_DIRT;
            return PODZOL;
        }
        if (depth <= 4) {
            int pick = (int) (roll(this.seed ^ 0x4411L, x, depth, z) * 4.0);
            return pick == 0 ? ROOTED_DIRT : (pick == 1 ? COARSE_DIRT : (pick == 2 ? GRAVEL : DIRT));
        }
        return this.oceanFloorMaterial(plan, x, y, z);
    }

    /** Dry coastal slope next to Arch Desert / Layered Plateau: same pale/red sand + sandstone strata families. */
    private int desertCoastMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        int above = plan.groundTop - WATER_Y;
        double broad = this.noise.noise2(x * 0.017 + 17.3, z * 0.017 - 6.8)
            + 0.40 * this.noise.noise2(x * 0.0065 - 5.4, z * 0.0065 + 11.2);
        boolean pale = broad > 0.10;
        if (above <= 1 && depth <= 2) {
            if (depth == 0) {
                double beach = this.noise.noise2(x * 0.075 + 2.1, z * 0.075 - 5.4);
                if (beach > 0.30) return GRAVEL;
                return beach < -0.25 ? SANDSTONE : SAND;
            }
            return pale ? SANDSTONE : RED_SANDSTONE;
        }
        if (depth == 0) {
            return pale ? SAND : RED_SAND;
        }
        if (depth == 1) {
            double d = this.noise.noise2(x * 0.08 + 4.7, z * 0.08 - 7.2);
            return (pale ? d > -0.35 : d > 0.35) ? (pale ? SAND : RED_SAND)
                : (pale ? SANDSTONE : RED_SANDSTONE);
        }
        if (depth <= 3) {
            return pale ? SANDSTONE : RED_SANDSTONE;
        }
        double band = y + 2.6 * this.noise.noise2(x * 0.021 + 8.3, z * 0.021 - 5.1)
            + 0.9 * this.noise.noise2(x * 0.06 - 2.7, z * 0.06 + 6.4);
        int bi = Math.floorMod((int) Math.floor(band), 14);
        return switch (bi) {
            case 0, 1 -> SANDSTONE;
            case 2, 3 -> SMOOTH_SANDSTONE;
            case 4 -> RED_SANDSTONE;
            case 5, 6 -> SMOOTH_RED_SANDSTONE;
            case 7 -> CUT_SANDSTONE;
            case 8 -> CUT_RED_SANDSTONE;
            case 9 -> SANDSTONE;
            case 10 -> RED_SANDSTONE;
            case 11 -> STONE;
            case 12 -> TUFF;
            default -> RED_SANDSTONE;
        };
    }

    /** Dry coastal slope next to Extinct Volcano: dark stone/tuff/gravel with no soil. */
    private int volcanicCoastMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        double n = this.noise.noise2(x * 0.07 + 5.1, z * 0.07 - 3.8)
            + 0.4 * this.noise.noise2(x * 0.17 - 2.4, z * 0.17 + 8.9);
        if (depth == 0) {
            if (n > 0.34) return GRAVEL;
            if (n > 0.05) return TUFF;
            if (n > -0.24) return ANDESITE;
            return STONE;
        }
        if (depth <= 2) return n > 0.1 ? TUFF : STONE;
        double band = y + 2.4 * this.noise.noise2(x * 0.02 + 3.7, z * 0.02 - 6.2);
        int bi = Math.floorMod((int) Math.floor(band), 9);
        return switch (bi) {
            case 0, 1 -> TUFF;
            case 2, 3 -> ANDESITE;
            case 4 -> STONE;
            case 5 -> DEEPSLATE;
            case 6, 7 -> STONE;
            default -> COBBLE;
        };
    }

    private int oceanFloorMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        if (depth == 0) {
            double n = this.noise.noise2(x * 0.045 + 3.4, z * 0.045 - 7.1);
            double n2 = this.noise.noise2(x * 0.13 - 5.8, z * 0.13 + 2.9);
            if (plan.groundTop > WATER_Y - 5) {
                return n > 0.15 ? SAND : (n > -0.25 ? GRAVEL : SAND);
            }
            if (n > 0.30) {
                return SAND;
            }
            if (n > -0.08) {
                return n2 > 0.15 ? GRAVEL : SAND;
            }
            if (n > -0.40) {
                return n2 > 0.10 ? CLAY : GRAVEL;
            }
            return n2 > 0.25 ? MUD : GRAVEL;
        }
        if (depth <= 3) {
            if (plan.groundTop > WATER_Y - 5) {
                return depth <= 2 ? SAND : GRAVEL;
            }
            return depth == 1 ? (roll(this.seed ^ 0x27A1L, x, depth, z) < 0.5 ? SAND : GRAVEL)
                : (roll(this.seed ^ 0x27A1L, x, depth, z) < 0.5 ? CLAY : GRAVEL);
        }
        if (depth <= 6) {
            int pick = (int) (roll(this.seed ^ 0x6F31L, x, depth, z) * 3.0);
            return pick == 0 ? STONE : (pick == 1 ? ANDESITE : TUFF);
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

    public Cluster nearestCluster(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, ISLAND_CELL);
        int baseCellZ = Math.floorDiv(z, ISLAND_CELL);
        Cluster best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Cluster cluster = this.clusterAt(cx, cz);
                    if (cluster == null) {
                        continue;
                    }
                    double dx = cluster.centerX - x;
                    double dz = cluster.centerZ - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = cluster;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    public Reef nearestReef(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, REEF_CELL);
        int baseCellZ = Math.floorDiv(z, REEF_CELL);
        Reef best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Reef reef = this.reefAt(cx, cz);
                    if (reef == null) {
                        continue;
                    }
                    double dx = reef.centerX - x;
                    double dz = reef.centerZ - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = reef;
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
        long h = salt ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    private static int clampInt(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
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
