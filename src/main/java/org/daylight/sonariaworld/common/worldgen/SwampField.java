package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java analytic model for the Swamp biome: a slightly raised, soggy basin (+3..6 blocks over water level) cut by
 * a tangled maze of shallow, organic channels and pools around irregular mossy islands. It provides mud/moss/podzol
 * island surfaces, shallow varied-depth water, decorative glowing crystal clusters on dry islands, and an underground
 * network of curved worm tunnels with small lit chambers. All cave spaces stay strictly below {@link #CAVE_TOP_CAP}
 * and at least four blocks below any local ground/bed surface, so they can never connect to or flood from the swamp
 * water.
 */
public final class SwampField {
    public static final int MIN_Y = -64;
    public static final int MAX_Y = 220;
    public static final int GEN_DEPTH = 384;
    public static final int SEA_LEVEL = 63;
    /** Fixed swamp water surface: islands sit a few blocks above it, channels are 1..4 blocks deep. */
    public static final int WATER_Y = 80;
    /** Absolute highest cave-air block; keeps a multi-block rock seal below the shallowest possible water bed. */
    public static final int CAVE_TOP_CAP = WATER_Y - 9;
    public static final int MAX_WATER_DEPTH = 4;
    private static final double WATER_EDGE = 0.43;

    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int STONE = 2;
    public static final int TUFF = 3;
    public static final int DEEPSLATE = 4;
    public static final int MUD = 5;
    public static final int CLAY = 6;
    public static final int GRAVEL = 7;
    public static final int DIRT = 8;
    public static final int ROOTED_DIRT = 9;
    public static final int GRASS = 10;
    public static final int MOSS = 11;
    public static final int PODZOL = 12;
    public static final int COARSE_DIRT = 13;
    public static final int SAND = 14;
    public static final int WATER = 15;
    public static final int CRYSTAL_CORE = 16;
    public static final int CRYSTAL_TIP = 17;
    public static final int CRYSTAL_BAND = 18;
    public static final int GLOWSTONE = 19;
    public static final int MOSSY_COBBLE = 20;
    public static final int CRYSTAL_RESIN = 21;
    public static final int CRYSTAL_GLASS = 22;
    public static final int CRYSTAL_GLASS_PALE = 23;
    public static final int MATERIAL_COUNT = 24;

    private static final int CRYSTAL_CELL = 72;
    private static final int CAVE_CELL = 96;
    private static final long SALT = 0x5A17B0A7L;
    private static final long CRYSTAL_SALT = 0x2C9E7F11L;
    private static final long CAVE_SALT = 0x71D3A549L;
    private static final long EDGE_SALT = 0x3E91C2B7L;
    private static final int CACHE_LIMIT = 4096;
    private static final ConcurrentHashMap<Long, SwampField> RAW_SAMPLERS = new ConcurrentHashMap<>();

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, CrystalSite> crystalCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<SwampNode>> nodeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<TunnelEdge>> edgeCache = new ConcurrentHashMap<>();

    public SwampField(long seed) {
        this(seed, 0);
    }

    /**
     * @param borderGrid when positive (combined-world region size), terrain height blends to the shared Arch Desert
     *                   base near region borders and water/crystals/caves stay clear of biome border strips.
     */
    public SwampField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, SALT, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    /** Raw swamp base height for the combined-world global height blend (cached sampler per seed). */
    public static double rawCombinedHeight(long seed, int x, int z) {
        SwampField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new SwampField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    private double rawBaseHeight(int x, int z) {
        double macro = fbm2(x * 0.0068 + 3.1, z * 0.0068 - 7.4, 2);
        double medium = this.noise.noise2(x * 0.021 - 12.7, z * 0.021 + 5.3);
        double detail = this.noise.noise2(x * 0.055 + 8.6, z * 0.055 + 14.2);
        return 83.25 + 0.95 * macro + 0.55 * medium + 0.20 * detail;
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

    /** Smooth 0..1 swamp weight in the combined world (1 in standalone worlds). */
    public double swampWeight(int x, int z) {
        if (this.borderGrid <= 0) {
            return 1.0;
        }
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.swampIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return 1.0;
        }
        double[] weights = new double[3];
        BiomeBorderField.lowSpecialWeights(x + 0.5, z + 0.5, RedwoodsField.BORDER_WARP_FLAT,
            RedwoodsField.BORDER_BLEND, weights);
        return weights[2];
    }

    // ---------------------------------------------------------------------------------------------
    // Tangled water network
    // ---------------------------------------------------------------------------------------------

    /**
     * 0..1 water potential: two smooth warped meander channel families (long primary rivers + shorter connectors)
     * plus broad noisy pools, creating readable mossy islands cut by winding shallow water belts. Low-frequency
     * district variation leaves some districts wetter (wider channels, more pools) and others solid island land.
     */
    public double waterFactor(int x, int z) {
        double wx = x + 19.0 * fbm2(x * 0.0080 + 11.3, z * 0.0080 - 4.8, 2);
        double wz = z + 19.0 * fbm2(x * 0.0080 - 17.1, z * 0.0080 + 9.2, 2);
        double widthMod = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.0065 + 9.1, z * 0.0065 - 5.2), 0.0, 1.0);
        double a = this.noise.noise2(wx * 0.0108 + 2.4, wz * 0.0108 - 6.1);
        double b = this.noise.noise2(wx * 0.0225 + 37.7, wz * 0.0225 - 12.1);
        double thrA = 0.085 + 0.115 * widthMod;
        double thrB = 0.060 + 0.065 * widthMod;
        double chanA = 1.0 - smoothstep(0.0, thrA, Math.abs(a));
        // Wet districts grow extra connector channels and broad pools; dry districts keep only primary rivers,
        // leaving large continuous island land masses instead of shredding everything into tiny fragments.
        double district = 0.5 + 0.5 * this.noise.noise2(x * 0.0042 - 3.7, z * 0.0042 + 6.6);
        double wetGate = smoothstep(0.34, 0.70, district);
        double chanB = (1.0 - smoothstep(0.0, thrB, Math.abs(b))) * (0.35 + 0.62 * wetGate);
        double poolN = fbm2(wx * 0.0084 + 51.1, wz * 0.0084 - 27.3, 2);
        double pool = smoothstep(0.10, 0.30, poolN) * (0.62 + 0.38 * wetGate);
        double factor = Math.max(chanA, Math.max(chanB * 0.98, pool));
        return clamp(factor, 0.0, 1.0);
    }

    private int waterDepth(double wf, int x, int z) {
        double center = clamp((wf - WATER_EDGE) / (1.0 - WATER_EDGE), 0.0, 1.0);
        double shape = Math.pow(center, 0.72);
        double broad = 0.5 + 0.5 * this.noise.noise2(x * 0.036 + 21.4, z * 0.036 - 11.8);
        double medium = 0.5 + 0.5 * this.noise.noise2(x * 0.080 - 6.3, z * 0.080 + 9.1);
        double detail = 0.5 + 0.5 * this.noise.noise2(x * 0.155 + 4.4, z * 0.155 - 2.8);
        double raw = 0.80 + shape * (1.40 + 0.95 * broad + 0.55 * medium + 0.35 * detail);
        return clamp((int) Math.floor(raw), 1, MAX_WATER_DEPTH);
    }

    // ---------------------------------------------------------------------------------------------
    // Decorative surface crystals
    // ---------------------------------------------------------------------------------------------

    public static final class CrystalShard {
        final double centerX;
        final double centerZ;
        final double radiusX;
        final double radiusZ;
        final int height;
        final double angle;
        final double tiltX;
        final double tiltZ;

        CrystalShard(double centerX, double centerZ, double radiusX, double radiusZ, int height, double angle,
                     double tiltX, double tiltZ) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radiusX = radiusX;
            this.radiusZ = radiusZ;
            this.height = height;
            this.angle = angle;
            this.tiltX = tiltX;
            this.tiltZ = tiltZ;
        }

        int topAt(double x, double z, int groundTop) {
            double dx = x + 0.5 - this.centerX;
            double dz = z + 0.5 - this.centerZ;
            double c = Math.cos(this.angle);
            double s = Math.sin(this.angle);
            double lu = dx * c + dz * s;
            double lv = -dx * s + dz * c;
            double r2 = (lu / this.radiusX) * (lu / this.radiusX)
                + (lv / this.radiusZ) * (lv / this.radiusZ);
            if (r2 >= 1.0) {
                return 0;
            }
            double r = Math.sqrt(r2);
            // Faceted crystal profile: broad prismatic body, then a tapered pointed crown.
            double profile = r < 0.40 ? 1.0 : 1.0 - Math.pow((r - 0.40) / 0.60, 1.25);
            double h = this.height * profile + dx * this.tiltX + dz * this.tiltZ;
            if (h < 0.65) {
                return 0;
            }
            return groundTop + Math.max(1, (int) Math.round(h));
        }
    }

    public static final class CrystalSite {
        final long cellX;
        final long cellZ;
        final double centerX;
        final double centerZ;
        final CrystalShard[] shards;

        CrystalSite(long cellX, long cellZ, double centerX, double centerZ, CrystalShard[] shards) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.shards = shards;
        }
    }

    public record Landmark(double x, double z, int crystalTop, int groundTop) {
    }

    private static final CrystalSite NONE_CRYSTAL = new CrystalSite(0, 0, 0, 0, new CrystalShard[0]);

    private CrystalSite crystalSite(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        CrystalSite cached = this.crystalCache.get(key);
        if (cached != null) {
            return cached == NONE_CRYSTAL ? null : cached;
        }
        if (this.crystalCache.size() > CACHE_LIMIT) {
            this.crystalCache.clear();
        }
        CrystalSite computed = computeCrystalSite(cellX, cellZ);
        this.crystalCache.put(key, computed == null ? NONE_CRYSTAL : computed);
        return computed;
    }

    private CrystalSite computeCrystalSite(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, CRYSTAL_SALT, cellX, cellZ), 0x6C8E9CF5L, 0L, 0L));
        if (rng.nextDouble() > 0.55) {
            return null;
        }
        double centerX = 0.0;
        double centerZ = 0.0;
        boolean found = false;
        double cellCenterX = cellX * CRYSTAL_CELL + CRYSTAL_CELL * 0.5;
        double cellCenterZ = cellZ * CRYSTAL_CELL + CRYSTAL_CELL * 0.5;
        for (int attempt = 0; attempt < 6; attempt++) {
            double cx = cellCenterX + (rng.nextDouble() * 2.0 - 1.0) * 23.0;
            double cz = cellCenterZ + (rng.nextDouble() * 2.0 - 1.0) * 23.0;
            if (this.borderGrid > 0) {
                if (this.swampWeight((int) Math.floor(cx), (int) Math.floor(cz)) < 0.35) {
                    continue;
                }
                if (BiomeBorderField.withinBorderClearance(cx, cz, this.borderGrid, 3.0)) {
                    continue;
                }
            }
            if (!this.isDryArea(cx, cz, 4.8)) {
                continue;
            }
            centerX = cx;
            centerZ = cz;
            found = true;
            break;
        }
        if (!found) {
            return null;
        }
        boolean giant = rng.nextDouble() < 0.22;
        double tallest = giant ? 12.0 + rng.nextDouble() * 4.5 : 5.5 + rng.nextDouble() * 4.0;
        int count = 2 + rng.nextInt(3);
        CrystalShard[] shards = new CrystalShard[count];
        int built = 0;
        for (int i = 0; i < count; i++) {
            double sx;
            double sz;
            if (i == 0) {
                sx = centerX;
                sz = centerZ;
            } else {
                sx = Double.NaN;
                sz = Double.NaN;
                for (int attempt = 0; attempt < 5; attempt++) {
                    double dir = rng.nextDouble() * Math.PI * 2.0;
                    double off = 1.8 + rng.nextDouble() * 1.6;
                    double cx = centerX + Math.cos(dir) * off;
                    double cz = centerZ + Math.sin(dir) * off;
                    if (this.waterFactor((int) Math.floor(cx), (int) Math.floor(cz)) < 0.39) {
                        sx = cx;
                        sz = cz;
                        break;
                    }
                }
                if (Double.isNaN(sx)) {
                    continue;
                }
            }
            double angle = rng.nextDouble() * Math.PI;
            double radius = i == 0 ? (giant ? 1.65 : 1.35) + rng.nextDouble() * 0.5 : 0.75 + rng.nextDouble() * 0.5;
            double height = i == 0 ? tallest : tallest * (0.30 + rng.nextDouble() * 0.42);
            double tiltAngle = rng.nextDouble() * Math.PI * 2.0;
            double tilt = 0.08 + rng.nextDouble() * 0.16;
            double tiltX = Math.cos(tiltAngle) * tilt;
            double tiltZ = Math.sin(tiltAngle) * tilt;
            shards[built++] = new CrystalShard(sx, sz, radius, radius * (0.74 + rng.nextDouble() * 0.34),
                Math.max(2, (int) Math.round(height)), angle, tiltX, tiltZ);
        }
        CrystalShard[] trimmed = built == count ? shards : java.util.Arrays.copyOf(shards, built);
        return new CrystalSite(cellX, cellZ, centerX, centerZ, trimmed);
    }

    private int crystalTopAt(int x, int z, int groundTop, double swampWeight) {
        if (swampWeight < 0.35) {
            return 0;
        }
        int cx0 = Math.floorDiv(x, CRYSTAL_CELL);
        int cz0 = Math.floorDiv(z, CRYSTAL_CELL);
        int best = 0;
        for (int cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (int cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                CrystalSite site = this.crystalSite(cx, cz);
                if (site == null) {
                    continue;
                }
                for (CrystalShard shard : site.shards) {
                    int top = shard.topAt(x, z, groundTop);
                    if (top > best) {
                        best = top;
                    }
                }
            }
        }
        return best;
    }

    /** Finds the nearest valid crystal landmark near (x,z) within {@code cellRadius} crystal cells. */
    public Landmark nearestCrystal(int x, int z, int cellRadius) {
        int cx0 = Math.floorDiv(x, CRYSTAL_CELL);
        int cz0 = Math.floorDiv(z, CRYSTAL_CELL);
        Landmark best = null;
        double bestDist = Double.MAX_VALUE;
        int r = Math.max(0, cellRadius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CrystalSite site = this.crystalSite(cx0 + dx, cz0 + dz);
                if (site == null) {
                    continue;
                }
                double dist = Math.hypot(site.centerX - x, site.centerZ - z);
                if (dist >= bestDist) {
                    continue;
                }
                ColumnPlan plan = this.planColumn((int) Math.floor(site.centerX), (int) Math.floor(site.centerZ));
                if (plan.crystalTop <= 0) {
                    continue;
                }
                bestDist = dist;
                best = new Landmark(site.centerX, site.centerZ, plan.crystalTop, plan.groundTop);
            }
        }
        return best;
    }

    // ---------------------------------------------------------------------------------------------
    // Underground worm tunnels + lit chambers
    // ---------------------------------------------------------------------------------------------

    /** Winding spiral cave-entrance ramp: curved stepped passage from the surface down to a chamber. */
    public static final class EntranceRamp {
        static final int GRID = 15;
        static final int MAX_LAYERS = 5;
        final double[] xs;
        final double[] zs;
        final double[] floorYs;
        final double[] radii;
        final double[] heights;
        /** Precomputed per-column coil layers (up to {@link #MAX_LAYERS} vertically separated coils per column). */
        final int gridMinX;
        final int gridMinZ;
        final double[] layerMinF = new double[GRID * GRID * MAX_LAYERS];
        final int[] layerMaxCeil = new int[GRID * GRID * MAX_LAYERS];
        final byte[] layerCount = new byte[GRID * GRID];

        EntranceRamp(double[] xs, double[] zs, double[] floorYs, double[] radii, double[] heights,
                     double centerX, double centerZ) {
            this.xs = xs;
            this.zs = zs;
            this.floorYs = floorYs;
            this.radii = radii;
            this.heights = heights;
            this.gridMinX = (int) Math.floor(centerX) - GRID / 2;
            this.gridMinZ = (int) Math.floor(centerZ) - GRID / 2;
            java.util.Arrays.fill(this.layerMinF, Double.NaN);
            for (int gx = 0; gx < GRID; gx++) {
                for (int gz = 0; gz < GRID; gz++) {
                    double px = this.gridMinX + gx + 0.5;
                    double pz = this.gridMinZ + gz + 0.5;
                    int cell = gx * GRID + gz;
                    int count = 0;
                    double[] bestDist = new double[MAX_LAYERS];
                    java.util.Arrays.fill(bestDist, Double.MAX_VALUE);
                    for (int i = 0; i < xs.length - 1; i++) {
                        double ax = xs[i];
                        double az = zs[i];
                        double ex = xs[i + 1] - ax;
                        double ez = zs[i + 1] - az;
                        double len2 = ex * ex + ez * ez;
                        double t = len2 <= 1.0e-9 ? 0.0 : ((px - ax) * ex + (pz - az) * ez) / len2;
                        t = clamp(t, 0.0, 1.0);
                        double qx = px - (ax + ex * t);
                        double qz = pz - (az + ez * t);
                        double r = radii[i] + (radii[i + 1] - radii[i]) * t;
                        double d2 = qx * qx + qz * qz;
                        if (d2 >= r * r) {
                            continue;
                        }
                        double f = floorYs[i] + (floorYs[i + 1] - floorYs[i]) * t;
                        int target = -1;
                        for (int k = 0; k < count; k++) {
                            int idx = cell * MAX_LAYERS + k;
                            if (Math.abs(this.layerMinF[idx] - f) < 2.0) {
                                target = k;
                                break;
                            }
                        }
                        if (target < 0 && count < MAX_LAYERS) {
                            target = count++;
                            int idx = cell * MAX_LAYERS + target;
                            this.layerMinF[idx] = f;
                            this.layerMaxCeil[idx] = 3;
                        }
                        if (target >= 0 && d2 < bestDist[target]) {
                            double baseH = heights[i] + (heights[i + 1] - heights[i]) * t;
                            double cross = Math.sqrt(Math.max(0.0, 1.0 - d2 / (r * r)));
                            int ceilH = Math.max(3, (int) Math.round(baseH * (0.55 + 0.45 * cross)));
                            bestDist[target] = d2;
                            this.layerMinF[cell * MAX_LAYERS + target] = f;
                            this.layerMaxCeil[cell * MAX_LAYERS + target] = ceilH;
                        }
                    }
                    this.layerCount[cell] = (byte) count;
                }
            }
        }
    }

    public record RampSlab(int x, int y, int z) {
    }

    public static final class SwampNode {
        final long cellX;
        final long cellZ;
        final double centerX;
        final double centerZ;
        final int floorY;
        final boolean chamber;
        final double radiusX;
        final double radiusZ;
        final double height;
        final boolean lit;
        final EntranceRamp ramp;
        final long lightSeed;

        SwampNode(long cellX, long cellZ, double centerX, double centerZ, int floorY, boolean chamber,
                  double radiusX, double radiusZ, double height, boolean lit, EntranceRamp ramp, long lightSeed) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.floorY = floorY;
            this.chamber = chamber;
            this.radiusX = radiusX;
            this.radiusZ = radiusZ;
            this.height = height;
            this.lit = lit;
            this.ramp = ramp;
            this.lightSeed = lightSeed;
        }
    }

    public static final class TunnelEdge {
        final double[] xs;
        final double[] zs;
        final double[] floorYs;
        final double[] heights;
        final double[] radii;
        final boolean hasRoom;
        final double roomX;
        final double roomZ;
        final double roomFloorY;
        final double roomRadius;
        final double roomHeight;
        final boolean roomLit;
        final long roomSeed;

        TunnelEdge(double[] xs, double[] zs, double[] floorYs, double[] heights, double[] radii,
                   boolean hasRoom, double roomX, double roomZ, double roomFloorY, double roomRadius,
                   double roomHeight, boolean roomLit, long roomSeed) {
            this.xs = xs;
            this.zs = zs;
            this.floorYs = floorYs;
            this.heights = heights;
            this.radii = radii;
            this.hasRoom = hasRoom;
            this.roomX = roomX;
            this.roomZ = roomZ;
            this.roomFloorY = roomFloorY;
            this.roomRadius = roomRadius;
            this.roomHeight = roomHeight;
            this.roomLit = roomLit;
            this.roomSeed = roomSeed;
        }
    }

    public record LightSpot(int x, int y, int z, int material) {
    }

    private SwampNode nodeAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<SwampNode> cached = this.nodeCache.get(key);
        if (cached == null) {
            if (this.nodeCache.size() > CACHE_LIMIT) {
                this.nodeCache.clear();
            }
            cached = Optional.ofNullable(computeNode(cellX, cellZ));
            this.nodeCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private SwampNode computeNode(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, CAVE_SALT, cellX, cellZ), 0x4A7C15F3L, 0L, 0L));
        if (rng.nextDouble() > 0.78) {
            return null;
        }
        double centerX = cellX * CAVE_CELL + CAVE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 20.0;
        double centerZ = cellZ * CAVE_CELL + CAVE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 20.0;
        if (this.borderGrid > 0) {
            if (this.swampWeight((int) Math.floor(centerX), (int) Math.floor(centerZ)) < 0.40) {
                return null;
            }
            if (BiomeBorderField.withinBorderClearance(centerX, centerZ, this.borderGrid, 8.0)) {
                return null;
            }
        }
        double rawBase = this.rawBaseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        int floorY = clamp((int) Math.floor(rawBase) - 20 + rng.nextInt(3) - 1, 58, 65);
        boolean chamber = rng.nextDouble() < 0.64;
        double rx = chamber ? 4.2 + rng.nextDouble() * 2.3 : 2.1 + rng.nextDouble() * 0.7;
        double rz = chamber ? 4.2 + rng.nextDouble() * 2.3 : 2.1 + rng.nextDouble() * 0.7;
        double height = chamber ? 4.4 + rng.nextDouble() * 1.1 : 3.7 + rng.nextDouble() * 0.8;
        boolean lit = rng.nextDouble() < (chamber ? 0.78 : 0.20);
        double rampRoll = rng.nextDouble();
        EntranceRamp ramp = null;
        if (chamber && rampRoll < 0.62 && this.isDryArea(centerX, centerZ, 7.0, 0.36)) {
            ramp = this.buildEntranceRamp(centerX, centerZ, floorY, rng);
        }
        long lightSeed = mix(this.seed, 0x7AB1E5D9L, cellX, cellZ);
        return new SwampNode(cellX, cellZ, centerX, centerZ, floorY, chamber, rx, rz, height, lit, ramp, lightSeed);
    }

    /**
     * Builds a gently descending spiral ramp from the dry island surface down to the chamber floor. It winds about
     * three turns inside the dry area around the node, so the descent is a winding walkable path (~0.35 block per
     * block horizontally, half-block steps via bottom slabs) rather than a vertical shaft.
     */
    private EntranceRamp buildEntranceRamp(double centerX, double centerZ, int floorY, SiteRandom rng) {
        double rawBase = this.rawBaseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double surfaceStart = rawBase + 1.15;
        int samples = 57;
        for (int attempt = 0; attempt < 3; attempt++) {
            double startAngle = rng.nextDouble() * Math.PI * 2.0;
            int dir = rng.nextBoolean() ? 1 : -1;
            double turns = 2.75 + rng.nextDouble() * 0.40;
            double sweep = turns * Math.PI * 2.0;
            double rBase = 3.95 + rng.nextDouble() * 0.30;
            double wobblePhase = rng.nextDouble() * Math.PI * 2.0;
            double wobblePhase2 = rng.nextDouble() * Math.PI * 2.0;
            double[] xs = new double[samples];
            double[] zs = new double[samples];
            double[] fy = new double[samples];
            double[] rr = new double[samples];
            double[] hh = new double[samples];
            boolean ok = true;
            for (int i = 0; i < samples; i++) {
                double t = i / (double) (samples - 1);
                double ang = startAngle + dir * sweep * t;
                double rad = rBase + 0.22 * Math.sin(t * Math.PI * 2.0 * 1.35 + wobblePhase)
                    + 0.10 * Math.sin(t * Math.PI * 2.0 * 0.65 + wobblePhase2);
                double x = centerX + Math.cos(ang) * rad;
                double z = centerZ + Math.sin(ang) * rad;
                xs[i] = x;
                zs[i] = z;
                fy[i] = surfaceStart + (floorY - surfaceStart) * t;
                rr[i] = 1.50 + 0.10 * Math.sin(t * 11.0 + wobblePhase);
                hh[i] = 3.05 + 0.28 * Math.sin(t * 9.0 + wobblePhase2);
                double outer = rad + 1.85;
                double inner = Math.max(0.0, rad - 1.85);
                if (this.waterFactor((int) Math.floor(x), (int) Math.floor(z)) >= 0.38
                    || this.waterFactor((int) Math.floor(centerX + Math.cos(ang) * outer),
                        (int) Math.floor(centerZ + Math.sin(ang) * outer)) >= 0.38
                    || this.waterFactor((int) Math.floor(centerX + Math.cos(ang) * inner),
                        (int) Math.floor(centerZ + Math.sin(ang) * inner)) >= 0.38) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return new EntranceRamp(xs, zs, fy, rr, hh, centerX, centerZ);
            }
        }
        return null;
    }

    private TunnelEdge edgeAt(long cellX, long cellZ, int dir) {
        long key = pack(cellX, cellZ) ^ ((long) (dir + 1) * 0x9E3779B97F4A7C15L);
        Optional<TunnelEdge> cached = this.edgeCache.get(key);
        if (cached == null) {
            if (this.edgeCache.size() > CACHE_LIMIT) {
                this.edgeCache.clear();
            }
            cached = Optional.ofNullable(computeEdge(cellX, cellZ, dir));
            this.edgeCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private TunnelEdge computeEdge(long cellX, long cellZ, int dir) {
        SwampNode a = this.nodeAt(cellX, cellZ);
        SwampNode b = dir == 0 ? this.nodeAt(cellX + 1, cellZ) : this.nodeAt(cellX, cellZ + 1);
        if (a == null || b == null) {
            return null;
        }
        long hs = mix(mix(this.seed, EDGE_SALT, cellX, cellZ), dir == 0 ? 0x11L : 0x97L, 0L, 0L);
        SiteRandom rng = new SiteRandom(hs);
        if (rng.nextDouble() > 0.72) {
            return null;
        }
        int n = 11;
        double[] xs = new double[n];
        double[] zs = new double[n];
        double[] fy = new double[n];
        double[] hh = new double[n];
        double[] rr = new double[n];
        double dx = b.centerX - a.centerX;
        double dz = b.centerZ - a.centerZ;
        double len = Math.max(1.0, Math.hypot(dx, dz));
        double px = -dz / len;
        double pz = dx / len;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * Math.min(17.0, len * 0.18);
        double wobble = (rng.nextDouble() * 2.0 - 1.0) * 4.0;
        double floorBump = 0.4 + rng.nextDouble() * 0.7;
        double baseH = 4.1 + rng.nextDouble() * 1.0;
        double baseR = 2.05 + rng.nextDouble() * 0.55;
        for (int i = 0; i < n; i++) {
            double t = i / (double) (n - 1);
            double curve = Math.sin(Math.PI * t) * bend + Math.sin(Math.PI * 2.0 * t) * wobble;
            xs[i] = a.centerX + dx * t + px * curve;
            zs[i] = a.centerZ + dz * t + pz * curve;
            fy[i] = a.floorY + (b.floorY - a.floorY) * t + Math.sin(Math.PI * t) * floorBump;
            hh[i] = baseH;
            rr[i] = baseR;
        }
        double roomX = xs[5];
        double roomZ = zs[5];
        double roomFloor = fy[5];
        double roomRadius = 0.0;
        double roomHeight = 0.0;
        boolean roomLit = false;
        long roomSeed = 0L;
        boolean hasRoom = rng.nextDouble() < 0.38;
        if (hasRoom) {
            roomRadius = 2.7 + rng.nextDouble() * 0.8;
            roomHeight = 4.1 + rng.nextDouble() * 0.8;
            roomLit = rng.nextDouble() < 0.74;
            roomSeed = mix(hs, 0xBEEF1234L, 0x51L, 0x77L);
            if (this.borderGrid > 0 && BiomeBorderField.withinBorderClearance(roomX, roomZ, this.borderGrid, 6.0)) {
                hasRoom = false;
            }
        }
        return new TunnelEdge(xs, zs, fy, hh, rr, hasRoom, roomX, roomZ, roomFloor, roomRadius, roomHeight,
            roomLit, roomSeed);
    }

    private static final class Span {
        int lo;
        int hi;

        Span(int lo, int hi) {
            this.lo = lo;
            this.hi = hi;
        }
    }

    private static void addSpan(List<Span> spans, int lo, int hi, int minY, int maxY) {
        int a = Math.max(minY, lo);
        int b = Math.min(maxY, hi);
        if (b >= a) {
            spans.add(new Span(a, b));
        }
    }

    private static int[] mergeSpans(List<Span> spans) {
        if (spans.isEmpty()) {
            return new int[0];
        }
        spans.sort((a, b) -> Integer.compare(a.lo, b.lo));
        List<int[]> out = new ArrayList<>();
        int lo = spans.get(0).lo;
        int hi = spans.get(0).hi;
        for (int i = 1; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s.lo <= hi + 1) {
                hi = Math.max(hi, s.hi);
            } else {
                out.add(new int[]{lo, hi});
                lo = s.lo;
                hi = s.hi;
            }
        }
        out.add(new int[]{lo, hi});
        int[] res = new int[out.size() * 2];
        for (int i = 0; i < out.size(); i++) {
            res[i * 2] = out.get(i)[0];
            res[i * 2 + 1] = out.get(i)[1];
        }
        return res;
    }

    private int[] computeCaveIntervals(int x, int z, int groundTop, boolean water, double swampWeight) {
        if (swampWeight < 0.30) {
            return new int[0];
        }
        int safeMax = Math.min(CAVE_TOP_CAP, groundTop - 4);
        if (safeMax < 50) {
            return new int[0];
        }
        List<Span> spans = new ArrayList<>();
        int cellX = Math.floorDiv(x, CAVE_CELL);
        int cellZ = Math.floorDiv(z, CAVE_CELL);
        double px = x + 0.5;
        double pz = z + 0.5;
        for (int cx = cellX - 1; cx <= cellX + 1; cx++) {
            for (int cz = cellZ - 1; cz <= cellZ + 1; cz++) {
                SwampNode node = this.nodeAt(cx, cz);
                if (node != null) {
                    double dx = px - node.centerX;
                    double dz = pz - node.centerZ;
                    double d2 = (dx / node.radiusX) * (dx / node.radiusX)
                        + (dz / node.radiusZ) * (dz / node.radiusZ);
                    if (d2 < 1.0) {
                        double h = d2 < 0.70 ? node.height
                            : Math.max(2.0, node.height * (1.0 - (d2 - 0.70) / 0.30 * 0.60));
                        int top = node.floorY + (int) Math.floor(h) - 1;
                        addSpan(spans, node.floorY, top, MIN_Y + 1, safeMax);
                    }
                    if (node.ramp != null && !water && this.waterFactor(x, z) < 0.40) {
                        EntranceRamp ramp = node.ramp;
                        int gx = x - ramp.gridMinX;
                        int gz = z - ramp.gridMinZ;
                        if (gx >= 0 && gz >= 0 && gx < EntranceRamp.GRID && gz < EntranceRamp.GRID) {
                            int cell = gx * EntranceRamp.GRID + gz;
                            int layers = ramp.layerCount[cell];
                            for (int k = 0; k < layers; k++) {
                                int li = cell * EntranceRamp.MAX_LAYERS + k;
                                double f = ramp.layerMinF[li];
                                if (Double.isNaN(f)) {
                                    continue;
                                }
                                double halfSurface = Math.round(f * 2.0) / 2.0;
                                int floor = (int) Math.floor(halfSurface);
                                int extra = halfSurface - floor > 0.25 ? 1 : 0;
                                int ceil = floor + ramp.layerMaxCeil[li] + extra;
                                if (ceil > MAX_Y) {
                                    continue;
                                }
                                if (floor <= groundTop) {
                                    addSpan(spans, floor, Math.min(ceil, groundTop), MIN_Y + 1, groundTop);
                                }
                            }
                        }
                    }
                }
                for (int dir = 0; dir < 2; dir++) {
                    TunnelEdge edge = this.edgeAt(cx, cz, dir);
                    if (edge == null) {
                        continue;
                    }
                    int segBest = -1;
                    double bestD2 = Double.MAX_VALUE;
                    double bestT = 0.0;
                    for (int i = 0; i < edge.xs.length - 1; i++) {
                        double ax = edge.xs[i];
                        double az = edge.zs[i];
                        double ex = edge.xs[i + 1] - ax;
                        double ez = edge.zs[i + 1] - az;
                        double len2 = ex * ex + ez * ez;
                        double t = len2 <= 1.0e-9 ? 0.0 : ((px - ax) * ex + (pz - az) * ez) / len2;
                        t = clamp(t, 0.0, 1.0);
                        double qx = px - (ax + ex * t);
                        double qz = pz - (az + ez * t);
                        double d2s = qx * qx + qz * qz;
                        if (d2s < bestD2) {
                            bestD2 = d2s;
                            segBest = i;
                            bestT = t;
                        }
                    }
                    if (segBest >= 0) {
                        double r = edge.radii[segBest] + (edge.radii[segBest + 1] - edge.radii[segBest]) * bestT;
                        double dist = Math.sqrt(bestD2);
                        if (dist < r) {
                            double f = edge.floorYs[segBest]
                                + (edge.floorYs[segBest + 1] - edge.floorYs[segBest]) * bestT;
                            double baseH = edge.heights[segBest]
                                + (edge.heights[segBest + 1] - edge.heights[segBest]) * bestT;
                            double cross = Math.sqrt(Math.max(0.0, 1.0 - (dist / r) * (dist / r)));
                            int floor = (int) Math.round(f);
                            int ceil = floor + Math.max(1, (int) Math.round(baseH * (0.55 + 0.45 * cross)));
                            addSpan(spans, floor, ceil, MIN_Y + 1, safeMax);
                        }
                    }
                    if (edge.hasRoom) {
                        double dx = px - edge.roomX;
                        double dz = pz - edge.roomZ;
                        double d2 = (dx * dx + dz * dz) / (edge.roomRadius * edge.roomRadius);
                        if (d2 < 1.0) {
                            double h = d2 < 0.68 ? edge.roomHeight
                                : Math.max(2.2, edge.roomHeight * (1.0 - (d2 - 0.68) / 0.32 * 0.58));
                            int rfloor = (int) Math.round(edge.roomFloorY);
                            int top = rfloor + (int) Math.floor(h) - 1;
                            addSpan(spans, rfloor, top, MIN_Y + 1, safeMax);
                        }
                    }
                }
            }
        }
        return mergeSpans(spans);
    }

    private void addRoomLights(List<LightSpot> out, double centerX, double centerZ, int floorY,
                               double rx, double rz, double height, long lightSeed,
                               int minX, int minZ, int maxX, int maxZ) {
        long h = lightSeed;
        // Floor crystal cluster: a main faceted spire with two smaller side shards.
        double offAngle = ((h >>> 8) & 0xFFFF) / 65536.0 * Math.PI * 2.0;
        double offDist = 0.10 + ((h >>> 24) & 0xFF) / 255.0 * 0.18;
        int cx = (int) Math.floor(centerX + Math.cos(offAngle) * rx * offDist);
        int cz = (int) Math.floor(centerZ + Math.sin(offAngle) * rz * offDist);
        int mainHeight = 2 + (int) ((h >>> 3) & 1L);
        h = mix(h, 0x11L, 1L, 0L);
        for (int k = 0; k < mainHeight; k++) {
            int mat;
            if (k == mainHeight - 1) {
                mat = CRYSTAL_TIP;
            } else if (k == 1 && ((h >>> 5) & 1L) == 0L) {
                mat = CRYSTAL_BAND;
            } else if (k == 0 && ((h >>> 7) & 1L) == 0L) {
                mat = CRYSTAL_RESIN;
            } else {
                mat = CRYSTAL_CORE;
            }
            addLightSpot(out, new LightSpot(cx, floorY + k, cz, mat), minX, minZ, maxX, maxZ);
        }
        for (int s = 0; s < 2; s++) {
            h = mix(h, 0x22L, s, 0L);
            double ang = ((h >>> 12) & 0xFFFF) / 65536.0 * Math.PI * 2.0;
            int sx = (int) Math.floor(centerX + Math.cos(ang) * rx * 0.42);
            int sz = (int) Math.floor(centerZ + Math.sin(ang) * rz * 0.42);
            int sh = 1 + (int) ((h >>> 4) & 1L);
            addLightSpot(out, new LightSpot(sx, floorY, sz,
                ((h >>> 6) & 1L) == 0L ? CRYSTAL_RESIN : CRYSTAL_CORE), minX, minZ, maxX, maxZ);
            if (sh > 1) {
                addLightSpot(out, new LightSpot(sx, floorY + 1, sz,
                    ((h >>> 8) & 1L) == 0L ? CRYSTAL_TIP : CRYSTAL_GLASS), minX, minZ, maxX, maxZ);
            }
        }
        // Embedded ceiling glowstone (validated by the generator against the actual cave roof).
        int glowCount = 1 + (int) ((lightSeed >>> 17) & 1L);
        for (int g = 0; g < glowCount; g++) {
            long gh = mix(lightSeed, 0x33L, g, 0L);
            double ang = ((gh >>> 10) & 0xFFFF) / 65536.0 * Math.PI * 2.0;
            double frac = 0.22 + ((gh >>> 28) & 0xFF) / 255.0 * 0.30;
            int gx = (int) Math.floor(centerX + Math.cos(ang) * rx * frac);
            int gz = (int) Math.floor(centerZ + Math.sin(ang) * rz * frac);
            int gy = floorY + (int) Math.floor(height);
            addLightSpot(out, new LightSpot(gx, gy, gz, GLOWSTONE), minX, minZ, maxX, maxZ);
        }
    }

    private static void addLightSpot(List<LightSpot> out, LightSpot spot, int minX, int minZ, int maxX, int maxZ) {
        if (spot.x() >= minX && spot.x() <= maxX && spot.z() >= minZ && spot.z() <= maxZ) {
            out.add(spot);
        }
    }

    private static void addRampLights(List<LightSpot> out, EntranceRamp ramp,
                                      int minX, int minZ, int maxX, int maxZ) {
        for (int i = 5; i < ramp.xs.length - 2; i += 9) {
            int lx = (int) Math.floor(ramp.xs[i]);
            int lz = (int) Math.floor(ramp.zs[i]);
            int gy = (int) Math.floor(ramp.floorYs[i]) + 3;
            addLightSpot(out, new LightSpot(lx, gy, lz, GLOWSTONE), minX, minZ, maxX, maxZ);
        }
    }

    /**
     * Bottom-slab positions for the half-block steps of spiral entrance ramps. The terrain carve starts at the slab
     * cell (air) and keeps the full block below solid; the generator turns these positions into bottom slabs so the
     * ramp surface descends in 0.5-block steps (walkable up/down in Minecraft without jumping).
     */
    public List<RampSlab> rampSlabsNear(int minX, int minZ, int maxX, int maxZ) {
        List<RampSlab> out = new ArrayList<>();
        int margin = 8;
        int cMinX = Math.floorDiv(minX - margin, CAVE_CELL);
        int cMaxX = Math.floorDiv(maxX + margin, CAVE_CELL);
        int cMinZ = Math.floorDiv(minZ - margin, CAVE_CELL);
        int cMaxZ = Math.floorDiv(maxZ + margin, CAVE_CELL);
        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                SwampNode node = this.nodeAt(cx, cz);
                if (node == null || node.ramp == null) {
                    continue;
                }
                EntranceRamp ramp = node.ramp;
                int x0 = Math.max(minX, ramp.gridMinX);
                int x1 = Math.min(maxX, ramp.gridMinX + EntranceRamp.GRID - 1);
                int z0 = Math.max(minZ, ramp.gridMinZ);
                int z1 = Math.min(maxZ, ramp.gridMinZ + EntranceRamp.GRID - 1);
                for (int x = x0; x <= x1; x++) {
                    int gx = x - ramp.gridMinX;
                    for (int z = z0; z <= z1; z++) {
                        int gz = z - ramp.gridMinZ;
                        int cell = gx * EntranceRamp.GRID + gz;
                        int layers = ramp.layerCount[cell];
                        for (int k = 0; k < layers; k++) {
                            int li = cell * EntranceRamp.MAX_LAYERS + k;
                            double f = ramp.layerMinF[li];
                            if (Double.isNaN(f)) {
                                continue;
                            }
                            double half = Math.round(f * 2.0) / 2.0;
                            int floor = (int) Math.floor(half);
                            if (half - floor <= 0.25) {
                                continue;
                            }
                            out.add(new RampSlab(x, floor, z));
                        }
                    }
                }
            }
        }
        return out;
    }

    /** Light/crystal spots to place inside lit chambers and mid-tunnel rooms within the queried block rectangle. */
    public List<LightSpot> caveLightsNear(int minX, int minZ, int maxX, int maxZ) {
        List<LightSpot> out = new ArrayList<>();
        int margin = 14;
        int cMinX = Math.floorDiv(minX - margin, CAVE_CELL);
        int cMaxX = Math.floorDiv(maxX + margin, CAVE_CELL);
        int cMinZ = Math.floorDiv(minZ - margin, CAVE_CELL);
        int cMaxZ = Math.floorDiv(maxZ + margin, CAVE_CELL);
        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                SwampNode node = this.nodeAt(cx, cz);
                if (node != null) {
                    if (node.lit) {
                        addRoomLights(out, node.centerX, node.centerZ, node.floorY, node.radiusX, node.radiusZ,
                            node.height, node.lightSeed, minX, minZ, maxX, maxZ);
                    }
                    if (node.ramp != null) {
                        addRampLights(out, node.ramp, minX, minZ, maxX, maxZ);
                    }
                }
                for (int dir = 0; dir < 2; dir++) {
                    TunnelEdge edge = this.edgeAt(cx, cz, dir);
                    if (edge != null && edge.hasRoom && edge.roomLit) {
                        addRoomLights(out, edge.roomX, edge.roomZ, (int) Math.round(edge.roomFloorY),
                            edge.roomRadius, edge.roomRadius, edge.roomHeight, edge.roomSeed,
                            minX, minZ, maxX, maxZ);
                    }
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning / terrain materials
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(
        double baseHeight,
        int groundTop,
        int waterLevel,
        int topSolid,
        boolean water,
        boolean wetCapable,
        boolean shoreStep,
        double waterFactor,
        int crystalTop,
        int[] caveLow,
        int[] caveHigh
    ) {
        public boolean inCave(int y) {
            for (int i = 0; i < this.caveLow.length; i++) {
                if (y >= this.caveLow[i] && y <= this.caveHigh[i]) {
                    return true;
                }
            }
            return false;
        }
    }

    public ColumnPlan planColumn(int x, int z) {
        double base = this.baseHeight(x, z);
        double sw = this.swampWeight(x, z);
        double wf = this.waterFactor(x, z);
        boolean wetCapable = sw > 0.35 && base >= WATER_Y + 2.15;
        boolean water = wetCapable && wf >= WATER_EDGE;
        boolean shoreStep = false;
        int groundTop;
        int waterLevel;
        if (water) {
            waterLevel = WATER_Y;
            int depth = this.waterDepth(wf, x, z);
            groundTop = waterLevel - depth;
        } else {
            waterLevel = Integer.MIN_VALUE;
            double shore = wetCapable ? smoothstep(0.22, WATER_EDGE, wf) : 0.0;
            double crown = (1.0 - smoothstep(0.02, 0.30, wf)) * (sw > 0.35 ? 1.25 : 0.0);
            double h = base - shore * 1.10 + crown;
            groundTop = (int) Math.floor(h);
            if (wetCapable) {
                groundTop = Math.max(groundTop, WATER_Y + 1);
                // Flush water-level landing shelves along selected shoreline stretches so players can climb out
                // of the water calmly (solid block at Y=80, air above at Y=81).
                if (wf >= 0.20 && this.shoreAccessSelected(x, z) && this.adjacentToWater(x, z)) {
                    shoreStep = true;
                    groundTop = WATER_Y;
                }
            }
        }
        int crystalTop = 0;
        if (!water && !shoreStep && sw > 0.35) {
            crystalTop = this.crystalTopAt(x, z, groundTop, sw);
        }
        int[] caves = this.computeCaveIntervals(x, z, groundTop, water, sw);
        int[] caveLow = new int[caves.length / 2];
        int[] caveHigh = new int[caves.length / 2];
        boolean shaftAtColumn = false;
        for (int i = 0; i < caveLow.length; i++) {
            caveLow[i] = caves[i * 2];
            caveHigh[i] = caves[i * 2 + 1];
            if (caveHigh[i] >= groundTop) {
                shaftAtColumn = true;
            }
        }
        if (shaftAtColumn) {
            crystalTop = 0; // never float a crystal over an open sinkhole shaft
        }
        int topSolid = water ? waterLevel : Math.max(groundTop, crystalTop);
        return new ColumnPlan(base, groundTop, waterLevel, topSolid, water, wetCapable, shoreStep, wf,
            crystalTop, caveLow, caveHigh);
    }

    /** Slow shoreline patch selector for water-level landing shelves (about half of the shoreline). */
    private boolean shoreAccessSelected(int x, int z) {
        double access = this.noise.noise2(x * 0.031 + 57.3, z * 0.031 - 19.7)
            + 0.45 * this.noise.noise2(x * 0.085 - 14.2, z * 0.085 + 8.6);
        return access > -0.02;
    }

    /** True if a 4-neighbour column is an actual water column (same wet-capable rules as {@link #planColumn}). */
    private boolean adjacentToWater(int x, int z) {
        if (this.waterFactor(x + 1, z) >= WATER_EDGE && this.isWetCapableAt(x + 1, z)) {
            return true;
        }
        if (this.waterFactor(x - 1, z) >= WATER_EDGE && this.isWetCapableAt(x - 1, z)) {
            return true;
        }
        if (this.waterFactor(x, z + 1) >= WATER_EDGE && this.isWetCapableAt(x, z + 1)) {
            return true;
        }
        return this.waterFactor(x, z - 1) >= WATER_EDGE && this.isWetCapableAt(x, z - 1);
    }

    private boolean isWetCapableAt(int x, int z) {
        if (this.swampWeight(x, z) <= 0.35) {
            return false;
        }
        return this.baseHeight(x, z) >= WATER_Y + 2.15;
    }

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || hashRoll(this.seed ^ 0x19B0A7L, x, y, z) < 0.55 ? BEDROCK : STONE;
        }
        if (y > plan.topSolid) {
            if (plan.water && y <= plan.waterLevel) {
                return WATER;
            }
            return AIR;
        }
        if (plan.inCave(y)) {
            return AIR;
        }
        if (y <= plan.groundTop) {
            return this.groundMaterial(plan, x, y, z);
        }
        if (plan.crystalTop > 0 && y <= plan.crystalTop) {
            return this.crystalMaterial(plan, x, y, z);
        }
        if (plan.water && y <= plan.waterLevel) {
            return WATER;
        }
        return AIR;
    }

    private int crystalMaterial(ColumnPlan plan, int x, int y, int z) {
        int rel = y - plan.groundTop;
        int height = plan.crystalTop - plan.groundTop;
        if (rel >= height) {
            return CRYSTAL_TIP;
        }
        // Dark magma spiral bands wrap every facet family.
        int band = Math.floorMod(y + (x >> 1) + (z >> 1), 5);
        if (band == 0) {
            return CRYSTAL_BAND;
        }
        double facet = hashRoll(this.seed ^ 0x5A17C0FFEEL, x, 0, z);
        if (facet < 0.44) {
            // Amber resin prism with a glowing core seam and occasional glassy facet.
            if (band == 2) {
                return CRYSTAL_CORE;
            }
            if (band == 4 && facet < 0.14) {
                return CRYSTAL_GLASS;
            }
            return CRYSTAL_RESIN;
        } else if (facet < 0.66) {
            // Glowing shroomlight prism with a resin seam.
            if (band == 3) {
                return CRYSTAL_RESIN;
            }
            return CRYSTAL_CORE;
        } else if (facet < 0.82) {
            // Stained-glass facet: orange glass with pale yellow crown streaks.
            if (rel >= height - 2) {
                return ((x + y + z) & 1) == 0 ? CRYSTAL_GLASS_PALE : CRYSTAL_GLASS;
            }
            if (band == 2) {
                return CRYSTAL_RESIN;
            }
            return ((x + y + z) & 1) == 0 ? CRYSTAL_GLASS : CRYSTAL_GLASS_PALE;
        } else {
            // Resin-dominant ridge with alternating glowing and glassy blocks.
            if (band == 1 || band == 3) {
                return facet < 0.93 ? CRYSTAL_RESIN : CRYSTAL_GLASS;
            }
            return band == 4 ? CRYSTAL_GLASS_PALE : CRYSTAL_CORE;
        }
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        if (plan.water) {
            return this.bedMaterial(depth, x, y, z);
        }
        double shore = plan.wetCapable() ? smoothstep(0.22, WATER_EDGE, plan.waterFactor()) : 0.0;
        if (depth == 0) {
            if (plan.shoreStep()) {
                // Rocky landing shelf flush with the water surface; non-soil material keeps trees/bushes off it.
                double n = this.noise.noise2(x * 0.11 + 2.2, z * 0.11 - 7.1);
                if (n > 0.24) {
                    return GRAVEL;
                }
                if (n > 0.02) {
                    return CLAY;
                }
                if (n > -0.22) {
                    return TUFF;
                }
                if (n > -0.42) {
                    return STONE;
                }
                return MOSSY_COBBLE;
            }
            if (shore > 0.58) {
                double n = this.noise.noise2(x * 0.045 + 13.1, z * 0.045 - 4.8);
                double m = this.noise.noise2(x * 0.033 + 5.2, z * 0.033 + 11.7);
                if (n > 0.28) {
                    return MUD;
                }
                if (n > 0.02) {
                    return m > 0.05 ? CLAY : MUD;
                }
                if (n > -0.26) {
                    return m < -0.05 ? GRAVEL : MOSS;
                }
                if (n > -0.50) {
                    return m > 0.22 ? TUFF : GRAVEL;
                }
                return MOSS;
            }
            double broad = this.noise.noise2(x * 0.021 + 17.3, z * 0.021 - 8.4);
            double patch = this.noise.noise2(x * 0.045 - 5.6, z * 0.045 + 12.1);
            if (broad > 0.0) {
                return patch > 0.36 ? MOSS : GRASS;
            }
            if (broad > -0.24) {
                return patch > 0.28 ? MOSS : (patch < -0.40 ? MUD : GRASS);
            }
            if (broad > -0.44) {
                return patch > 0.32 ? PODZOL : (patch < -0.30 ? MUD : GRASS);
            }
            return patch > 0.16 ? ROOTED_DIRT : (patch < -0.20 ? MUD : PODZOL);
        }
        if (depth <= 3) {
            double patch = this.noise.noise2(x * 0.06 + 11.0, z * 0.06 - 4.0);
            if (patch > 0.34) {
                return MUD;
            }
            if (patch < -0.38) {
                return ROOTED_DIRT;
            }
            return depth == 1 && patch > 0.05 ? MUD : DIRT;
        }
        if (depth <= 6) {
            return this.noise.noise2(x * 0.04 - 2.1, z * 0.04 + 7.3) > 0.1 ? MUD : DIRT;
        }
        return this.rockBand(x, y, z);
    }

    private int bedMaterial(int depth, int x, int y, int z) {
        if (depth == 0) {
            double n = this.noise.noise2(x * 0.052 + 21.4, z * 0.052 - 9.6);
            if (n > 0.18) {
                return MUD;
            }
            if (n > -0.10) {
                double g = this.noise.noise2(x * 0.047 - 3.3, z * 0.047 + 8.1);
                return g > 0.15 ? GRAVEL : CLAY;
            }
            double g = this.noise.noise2(x * 0.080 + 1.7, z * 0.080 - 2.4);
            return g > 0.0 ? GRAVEL : CLAY;
        }
        if (depth <= 2) {
            double n = this.noise.noise2(x * 0.045 + 3.7, z * 0.045 - 8.2);
            if (n > 0.24) {
                return MUD;
            }
            if (n < -0.24) {
                return GRAVEL;
            }
            return CLAY;
        }
        if (depth <= 4) {
            return this.noise.noise2(x * 0.035 - 6.1, z * 0.035 + 4.4) > 0.0 ? MUD : DIRT;
        }
        return this.rockBand(x, y, z);
    }

    private int rockBand(int x, int y, int z) {
        double band = y + 2.4 * this.noise.noise2(x * 0.013 + 5.7, z * 0.013 - 2.1)
            + 0.7 * this.noise.noise2(x * 0.042 - 8.3, z * 0.042 + 3.9);
        int idx = Math.floorMod((int) Math.floor(band), 11);
        return switch (idx) {
            case 1, 6 -> TUFF;
            case 3, 9 -> DEEPSLATE;
            case 5 -> MUD;
            case 7 -> MOSSY_COBBLE;
            default -> STONE;
        };
    }

    /** True if a point and several surrounding rings are safely dry island land (used for crystal sites). */
    public boolean isDryArea(double px, double pz, double radius) {
        return this.isDryArea(px, pz, radius, 0.38);
    }

    private boolean isDryArea(double px, double pz, double radius, double limit) {
        if (this.waterFactor((int) Math.floor(px), (int) Math.floor(pz)) >= limit - 0.02) {
            return false;
        }
        for (int ring = 1; ring <= 3; ring++) {
            double r = radius * (ring / 3.0);
            int samples = 12 + ring * 5;
            double phase = ring * 0.37;
            for (int i = 0; i < samples; i++) {
                double a = phase + i * (Math.PI * 2.0 / samples);
                int x = (int) Math.floor(px + Math.cos(a) * r);
                int z = (int) Math.floor(pz + Math.sin(a) * r);
                if (this.waterFactor(x, z) >= limit) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean isDryLand(int x, int z) {
        ColumnPlan plan = this.planColumn(x, z);
        return !plan.water && plan.groundTop >= WATER_Y + 1;
    }

    /** Finds the nearest dry swamp island spot near (x,z) for the teleport command; null if none within maxRadius. */
    public int[] nearestDrySpot(int x, int z, int maxRadius) {
        int limit = Math.max(0, maxRadius);
        for (int r = 0; r <= limit; r += 4) {
            for (int dx = -r; dx <= r; dx += 4) {
                for (int dz = -r; dz <= r; dz += 4) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int px = x + dx;
                    int pz = z + dz;
                    if (this.borderGrid > 0 && this.swampWeight(px, pz) < 0.35) {
                        continue;
                    }
                    if (this.waterFactor(px, pz) >= 0.40) {
                        continue;
                    }
                    if (this.baseHeight(px, pz) < WATER_Y + 1.8) {
                        continue;
                    }
                    ColumnPlan plan = this.planColumn(px, pz);
                    if (!plan.water && plan.groundTop >= WATER_Y + 1 && plan.crystalTop == 0) {
                        return new int[]{px, plan.groundTop + 1, pz};
                    }
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static long pack(long a, long b) {
        return (a << 32) ^ (b & 0xFFFFFFFFL);
    }

    private static double hashRoll(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static int clamp(int value, int min, int max) {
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

    private static final class SiteRandom {
        private long state;

        SiteRandom(long seed) {
            this.state = seed;
        }

        int nextInt(int bound) {
            return (int) Long.remainderUnsigned(this.nextLong(), bound);
        }

        boolean nextBoolean() {
            return (this.nextLong() & 1L) != 0L;
        }

        double nextDouble() {
            return (this.nextLong() >>> 11) * 0x1.0p-53;
        }

        private long nextLong() {
            long z = (this.state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }
    }
}
