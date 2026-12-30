package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java analytic model for the Extinct Volcano biome (inactive volcano): a raised dark basaltic lowland dotted with small
 * dark ponds, tall black spires, narrow multi-peaked mini-ridges, cooled magma flow ridges and large terraced
 * blackstone/basalt volcano cones with a closed summit lava lake. Each large volcano is hollow under the lava/crater
 * floor: a large irregular dome cavity with a continuous base floor, terraced 3-4 block mini-mounds connected by
 * half-slab ramp paths, shallow water pools, interior spires, hanging pale stalactites and at least one gently
 * sloped slab-stepped entrance tunnel leading in from the outside.
 * No lava exists outside the summit crater; exterior "flowing magma" is represented by raised cooled flow ridges
 * with embedded magma blocks.
 */
public final class VolcanoField {
    public static final int MIN_Y = -64;
    public static final int MAX_Y = 240;
    public static final int GEN_DEPTH = 384;
    public static final int SEA_LEVEL = 63;

    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int BLACKSTONE = 2;
    public static final int BASALT = 3;
    public static final int SMOOTH_BASALT = 4;
    public static final int POLISHED_BLACKSTONE = 5;
    public static final int POLISHED_BLACKSTONE_BRICKS = 6;
    public static final int DEEPSLATE = 7;
    public static final int TUFF = 8;
    public static final int STONE = 9;
    public static final int GRAVEL = 10;
    public static final int COARSE_DIRT = 11;
    public static final int DIRT = 12;
    public static final int PODZOL = 13;
    public static final int GRASS = 14;
    public static final int SOUL_SOIL = 15;
    public static final int MAGMA = 16;
    public static final int OBSIDIAN = 17;
    public static final int WATER = 18;
    public static final int LAVA = 19;
    public static final int CALCITE = 20;
    public static final int DRIPSTONE = 21;
    public static final int GLOWSTONE = 22;
    public static final int MUD = 23;
    public static final int MATERIAL_COUNT = 24;

    public static final int FLUID_NONE = 0;
    public static final int FLUID_WATER = 1;
    public static final int FLUID_LAVA = 2;
    public static final int SPIRE_NEEDLE = 0;
    public static final int SPIRE_PILLAR = 1;
    public static final int SPIRE_BLADE = 2;

    private static final int VOLCANO_CELL = 380;
    private static final int RIDGE_CELL = 124;
    private static final int POND_CELL = 56;
    private static final int FLOW_CELL = 96;
    private static final int SPIRE_CELL = 30;
    private static final int CACHE_LIMIT = 4096;

    private static final long VOLCANO_SALT = 0x7A1C0A5EL;
    private static final long RIDGE_SALT = 0x3D9F1C27L;
    private static final long POND_SALT = 0x51E3A7B9L;
    private static final long FLOW_SALT = 0x2B8C4D61L;
    private static final long SPIRE_SALT = 0x6C2D9F15L;

    private static final ConcurrentHashMap<Long, VolcanoField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, VolcanoField> COMBINED_SAMPLERS = new ConcurrentHashMap<>();
    /** Matches AllModBiomesBiomeSource.REGION_BLOCKS used by the combined world generator. */
    private static final int COMBINED_REGION_BLOCKS = 512;
    /** Core raw-weight footprint around a volcano site (hollow, roof, entrances, flank spires): 1 inside, fades out. */
    /** Horizontal distance outside the organic cone footprint over which the forced raw core fades to global terrain. */
    private static final double CORE_FADE_BLOCKS = 14.0;
    /** Small safety margin used when testing whether a chunk touches the analytic cone footprint. */
    private static final double CORE_ROUTE_MARGIN = 0.015;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<VolcanoSite>> volcanoCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<RidgeSite>> ridgeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<PondSite>> pondCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<FlowSite>> flowCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<SpireSite>> spireCache = new ConcurrentHashMap<>();

    public VolcanoField(long seed) {
        this(seed, 0);
    }

    public VolcanoField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, 0x5A17B0A7L, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    public static double rawCombinedHeight(long seed, int x, int z) {
        VolcanoField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new VolcanoField(s, 0));
        return field.rawExteriorHeight(x, z);
    }

    private static VolcanoField combinedSampler(long seed) {
        return COMBINED_SAMPLERS.computeIfAbsent(seed, s -> new VolcanoField(s, COMBINED_REGION_BLOCKS));
    }

    /** Raw combined-world volcano/ridge exterior height using combined-accepted sites only (no phantom mounds). */
    public static double combinedRawHeight(long seed, int x, int z) {
        return combinedSampler(seed).rawExteriorHeight(x, z);
    }

    /**
     * 1.0 across the actual organic volcano cone footprint (plus its narrow entrance tunnel strips) and a short
     * smooth fade to 0 just outside it (CORE_FADE_BLOCKS). Combined terrain height uses max(smooth blend weight, core
     * mask) so accepted combined volcano cones keep exact raw analytic heights near a biome border without forcing a
     * wide circular volcanic ring into the neighbouring biome.
     */
    public static double combinedCoreMask(long seed, int x, int z) {
        return combinedSampler(seed).coreMaskAt(x, z);
    }

    /** True if any accepted combined volcano core (site cones and mini-ridges) overlaps the given block box. */
    public static boolean combinedCoreIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        return combinedSampler(seed).coreIntersects(minX, minZ, maxX, maxZ);
    }

    /** True if an accepted combined volcano cone (incl. hollow, tunnels, flank spires, site flows) touches the box. */
    public static boolean combinedSiteCoreIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        return combinedSampler(seed).siteCoreIntersects(minX, minZ, maxX, maxZ);
    }

    /** True if an accepted combined volcano mini-ridge footprint touches the box. */
    public static boolean combinedRidgeCoreIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        return combinedSampler(seed).ridgeCoreIntersects(minX, minZ, maxX, maxZ);
    }

    private double coreMaskAt(int x, int z) {
        if (this.borderGrid <= 0) {
            return 0.0;
        }
        double px = x + 0.5;
        double pz = z + 0.5;
        double best = 0.0;
        long cx0 = Math.floorDiv((long) x, VOLCANO_CELL);
        long cz0 = Math.floorDiv((long) z, VOLCANO_CELL);
        for (long cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                double dx = px - s.centerX;
                double dz = pz - s.centerZ;
                double quickR = s.radius * 1.22 + CORE_FADE_BLOCKS + 4.0;
                if (dx * dx + dz * dz > quickR * quickR) {
                    continue;
                }
                double d = s.localD(x, z);
                if (d <= 1.0) {
                    return 1.0;
                }
                // keep only the narrow entrance-tunnel mouth strip on exact raw lowland level; no broad circle
                for (EntranceTunnel en : s.entrances) {
                    if (en == null) {
                        continue;
                    }
                    int ix = x - en.gridMinX;
                    int iz = z - en.gridMinZ;
                    if (ix >= 0 && iz >= 0 && ix < en.gridW && iz < en.gridH
                        && en.floorAir[ix * en.gridH + iz] >= 0) {
                        return 1.0;
                    }
                }
                double outer = 1.0 + CORE_FADE_BLOCKS / s.radius;
                if (d < outer) {
                    double mask = 1.0 - smoothstep(1.0, outer, d);
                    if (mask > best) {
                        best = mask;
                    }
                }
            }
        }
        long rx0 = Math.floorDiv((long) x, RIDGE_CELL);
        long rz0 = Math.floorDiv((long) z, RIDGE_CELL);
        for (long cx = rx0 - 1; cx <= rx0 + 1; cx++) {
            for (long cz = rz0 - 1; cz <= rz0 + 1; cz++) {
                RidgeSite r = this.ridgeSiteAt(cx, cz);
                if (r == null) {
                    continue;
                }
                double mask = r.maskAt(x, z);
                if (mask > best) {
                    best = mask;
                    if (best >= 1.0) {
                        return 1.0;
                    }
                }
            }
        }
        return best;
    }

    /** True if any real feature of the site touches the inclusive chunk box (no broad circular safe radius). */
    private boolean siteFeaturesTouchChunk(VolcanoSite s, int minX, int minZ, int maxX, int maxZ) {
        // (note: localD works on block coordinates and internally adds the 0.5 centre offset)
        // organic cone footprint (sample coarse first, refine near the outline so no sliver is missed)
        double minD = Double.MAX_VALUE;
        for (int i = 0; i <= 4; i++) {
            int x = minX + (int) Math.round(i * 15.0 / 4.0);
            for (int j = 0; j <= 4; j++) {
                int z = minZ + (int) Math.round(j * 15.0 / 4.0);
                minD = Math.min(minD, s.localD(x, z));
            }
        }
        if (minD <= 1.0 + CORE_ROUTE_MARGIN) {
            return true;
        }
        if (minD <= 1.20) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (s.localD(x, z) <= 1.0 + CORE_ROUTE_MARGIN) {
                        return true;
                    }
                }
            }
        }
        for (EntranceTunnel en : s.entrances) {
            if (en == null) {
                continue;
            }
            int x0 = Math.max(minX, en.gridMinX);
            int x1 = Math.min(maxX, en.gridMinX + en.gridW - 1);
            int z0 = Math.max(minZ, en.gridMinZ);
            int z1 = Math.min(maxZ, en.gridMinZ + en.gridH - 1);
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    if (en.floorAir[(x - en.gridMinX) * en.gridH + (z - en.gridMinZ)] >= 0) {
                        return true;
                    }
                }
            }
        }
        for (FlowPath flow : s.flows) {
            if (flow.touches(minX, minZ, maxX, maxZ)) {
                return true;
            }
        }
        for (SpireSite sp : s.flankSpires) {
            double r = Math.max(sp.radiusX, sp.radiusZ) * 1.26 + 1.0;
            double dx = Math.max(0.0, Math.max(minX + 0.5 - sp.centerX, sp.centerX - (maxX + 0.5)));
            double dz = Math.max(0.0, Math.max(minZ + 0.5 - sp.centerZ, sp.centerZ - (maxZ + 0.5)));
            if (dx * dx + dz * dz <= r * r) {
                return true;
            }
        }
        return false;
    }

    private boolean coreIntersects(int minX, int minZ, int maxX, int maxZ) {
        return this.siteCoreIntersects(minX, minZ, maxX, maxZ)
            || this.ridgeCoreIntersects(minX, minZ, maxX, maxZ);
    }

    private boolean siteCoreIntersects(int minX, int minZ, int maxX, int maxZ) {
        if (this.borderGrid <= 0) {
            return false;
        }
        double maxPad = 110.0 * 1.24 + 8.0;
        long cx0 = Math.floorDiv((long) Math.floor(minX - maxPad), VOLCANO_CELL);
        long cx1 = Math.floorDiv((long) Math.ceil(maxX + maxPad), VOLCANO_CELL);
        long cz0 = Math.floorDiv((long) Math.floor(minZ - maxPad), VOLCANO_CELL);
        long cz1 = Math.floorDiv((long) Math.ceil(maxZ + maxPad), VOLCANO_CELL);
        for (long cx = cx0; cx <= cx1; cx++) {
            for (long cz = cz0; cz <= cz1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                double bound = s.radius * 1.24 + 8.0;
                double nx = clamp(s.centerX, minX + 0.5, maxX + 0.5);
                double nz = clamp(s.centerZ, minZ + 0.5, maxZ + 0.5);
                double dx = nx - s.centerX;
                double dz = nz - s.centerZ;
                if (dx * dx + dz * dz > bound * bound) {
                    continue;
                }
                if (this.siteFeaturesTouchChunk(s, minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean ridgeCoreIntersects(int minX, int minZ, int maxX, int maxZ) {
        if (this.borderGrid <= 0) {
            return false;
        }
        double ridgePad = 46.0 + 4.0 + 4.0;
        long rx0 = Math.floorDiv((long) Math.floor(minX - ridgePad), RIDGE_CELL);
        long rx1 = Math.floorDiv((long) Math.ceil(maxX + ridgePad), RIDGE_CELL);
        long rz0 = Math.floorDiv((long) Math.floor(minZ - ridgePad), RIDGE_CELL);
        long rz1 = Math.floorDiv((long) Math.ceil(maxZ + ridgePad), RIDGE_CELL);
        for (long cx = rx0; cx <= rx1; cx++) {
            for (long cz = rz0; cz <= rz1; cz++) {
                RidgeSite r = this.ridgeSiteAt(cx, cz);
                if (r == null) {
                    continue;
                }
                double bound = r.halfLen + 6.0;
                double nx = clamp(r.centerX, minX + 0.5, maxX + 0.5);
                double nz = clamp(r.centerZ, minZ + 0.5, maxZ + 0.5);
                double dx = nx - r.centerX;
                double dz = nz - r.centerZ;
                if (dx * dx + dz * dz > bound * bound) {
                    continue;
                }
                if (ridgeTouchesChunk(r, minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True if the actual narrow rotated ridge footprint intersects the chunk box. */
    private static boolean ridgeTouchesChunk(RidgeSite r, int minX, int minZ, int maxX, int maxZ) {
        double minD = Double.MAX_VALUE;
        for (int i = 0; i <= 4; i++) {
            int x = minX + (int) Math.round(i * 15.0 / 4.0);
            for (int j = 0; j <= 4; j++) {
                int z = minZ + (int) Math.round(j * 15.0 / 4.0);
                if (ridgeAt(r, x, z)) {
                    return true;
                }
            }
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (ridgeAt(r, x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean ridgeAt(RidgeSite r, int x, int z) {
        double dx = x + 0.5 - r.centerX;
        double dz = z + 0.5 - r.centerZ;
        double u = (dx * r.dirX + dz * r.dirZ) / (r.halfLen + 1.0);
        if (u <= -1.0 || u >= 1.0) {
            return false;
        }
        double vWorld = -dx * r.dirZ + dz * r.dirX;
        double spine = r.bend * (1.0 - u * u);
        double v = (vWorld - spine) / (r.halfWid + 1.0);
        return v > -1.0 && v < 1.0;
    }

    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawExteriorHeight(x, z);
    }

    private double rawExteriorHeight(int x, int z) {
        return this.lowBase(x, z) + Math.max(this.volcanoHeightAt(x, z), this.ridgeHeightAt(x, z));
    }

    /** Actual terrain base before flows/ponds: raw exterior standalone, global combined height in combined worlds. */
    private double surfaceBaseHeightAt(int x, int z) {
        if (this.borderGrid > 0) {
            return this.baseHeight(x, z);
        }
        return this.rawExteriorHeight(x, z);
    }

    /** Smooth dark lowland base rolling hills (around 68..80). */
    private double lowBase(int x, int z) {
        double macro = fbm2(x * 0.0045 + 13.7, z * 0.0045 - 6.2, 2);
        double medium = this.noise.noise2(x * 0.015 - 4.1, z * 0.015 + 9.3);
        double detail = this.noise.noise2(x * 0.050 + 7.4, z * 0.050 - 3.8);
        return 73.4 + 5.6 * macro + 2.8 * medium + 1.1 * detail;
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

    // =============================================================================================
    // Volcano sites
    // =============================================================================================

    public static final class FlowPath {
        final int minX;
        final int minZ;
        final int w;
        final int h;
        final float[] added;

        FlowPath(int minX, int minZ, int w, int h, float[] added) {
            this.minX = minX;
            this.minZ = minZ;
            this.w = w;
            this.h = h;
            this.added = added;
        }

        float heightAt(int x, int z) {
            int ix = x - this.minX;
            int iz = z - this.minZ;
            if (ix < 0 || iz < 0 || ix >= this.w || iz >= this.h) {
                return 0.0f;
            }
            return this.added[ix * this.h + iz];
        }

        boolean touches(int minX, int minZ, int maxX, int maxZ) {
            return maxX >= this.minX && minX < this.minX + this.w
                && maxZ >= this.minZ && minZ < this.minZ + this.h;
        }
    }

    public static final class EntranceSlab {
        final int x;
        final int y;
        final int z;
        final int style;

        EntranceSlab(int x, int y, int z, int style) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.style = style;
        }

        public int x() {
            return this.x;
        }

        public int y() {
            return this.y;
        }

        public int z() {
            return this.z;
        }

        public int style() {
            return this.style;
        }
    }

    public static final class StalactiteSpot {
        final int x;
        final int z;
        final int calciteLen;
        final int dripLen;
        final int style;

        StalactiteSpot(int x, int z, int calciteLen, int dripLen, int style) {
            this.x = x;
            this.z = z;
            this.calciteLen = calciteLen;
            this.dripLen = dripLen;
            this.style = style;
        }

        public int x() {
            return this.x;
        }

        public int z() {
            return this.z;
        }

        public int calciteLen() {
            return this.calciteLen;
        }

        public int dripLen() {
            return this.dripLen;
        }

        public int style() {
            return this.style;
        }
    }

    public static final class GlowSpot {
        final int x;
        final int z;

        GlowSpot(int x, int z) {
            this.x = x;
            this.z = z;
        }

        public int x() {
            return this.x;
        }

        public int z() {
            return this.z;
        }
    }

    public static final class TreeSpot {
        final int x;
        final int z;
        final int baseSolidY;
        final int height;
        final int bendAt;
        final int bendDX;
        final int bendDZ;
        final double radius;
        final double halfThick;
        final long seed;

        TreeSpot(int x, int z, int baseSolidY, int height, int bendAt, int bendDX, int bendDZ,
                 double radius, double halfThick, long seed) {
            this.x = x;
            this.z = z;
            this.baseSolidY = baseSolidY;
            this.height = height;
            this.bendAt = bendAt;
            this.bendDX = bendDX;
            this.bendDZ = bendDZ;
            this.radius = radius;
            this.halfThick = halfThick;
            this.seed = seed;
        }

        public int x() {
            return this.x;
        }

        public int z() {
            return this.z;
        }

        public int baseSolidY() {
            return this.baseSolidY;
        }

        public int height() {
            return this.height;
        }

        public int bendAt() {
            return this.bendAt;
        }

        public int bendDX() {
            return this.bendDX;
        }

        public int bendDZ() {
            return this.bendDZ;
        }

        public double radius() {
            return this.radius;
        }

        public double halfThick() {
            return this.halfThick;
        }

        public long seed() {
            return this.seed;
        }
    }

    public final class EntranceTunnel {
        final double[] xs;
        final double[] zs;
        final double[] floorYs;
        final double[] radii;
        final double[] heights;
        final int gridMinX;
        final int gridMinZ;
        final int gridW;
        final int gridH;
        final int[] floorAir;
        final int[] ceilAir;
        final boolean[] slab;
        final int startX;
        final int startZ;
        final int endX;
        final int endZ;

        EntranceTunnel(double[] xs, double[] zs, double[] floorYs, double[] radii, double[] heights,
                       double centerRadius, int[] gridMinXOut) {
            this.xs = xs;
            this.zs = zs;
            this.floorYs = floorYs;
            this.radii = radii;
            this.heights = heights;
            double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
            double minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
            for (int i = 0; i < xs.length; i++) {
                minX = Math.min(minX, xs[i]);
                maxX = Math.max(maxX, xs[i]);
                minZ = Math.min(minZ, zs[i]);
                maxZ = Math.max(maxZ, zs[i]);
            }
            double maxR = 0;
            for (double r : radii) {
                maxR = Math.max(maxR, r);
            }
            this.gridMinX = (int) Math.floor(minX - maxR - 1.0);
            this.gridMinZ = (int) Math.floor(minZ - maxR - 1.0);
            this.gridW = (int) Math.ceil(maxX + maxR + 1.0) - this.gridMinX + 1;
            this.gridH = (int) Math.ceil(maxZ + maxR + 1.0) - this.gridMinZ + 1;
            gridMinXOut[0] = this.gridMinX;
            gridMinXOut[1] = this.gridMinZ;
            this.floorAir = new int[this.gridW * this.gridH];
            this.ceilAir = new int[this.gridW * this.gridH];
            this.slab = new boolean[this.gridW * this.gridH];
            java.util.Arrays.fill(this.floorAir, -1);
            HashSet<Long> candidates = new HashSet<>();
            for (int i = 0; i < xs.length - 1; i++) {
                double ax = xs[i], az = zs[i], bx = xs[i + 1], bz = zs[i + 1];
                double r = Math.max(radii[i], radii[i + 1]) + 0.5;
                int x0 = (int) Math.floor(Math.min(ax, bx) - r);
                int x1 = (int) Math.ceil(Math.max(ax, bx) + r);
                int z0 = (int) Math.floor(Math.min(az, bz) - r);
                int z1 = (int) Math.ceil(Math.max(az, bz) + r);
                double ex = bx - ax, ez = bz - az;
                double len2 = ex * ex + ez * ez;
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        double px = x + 0.5, pz = z + 0.5;
                        double t = len2 <= 1.0e-9 ? 0.0 : ((px - ax) * ex + (pz - az) * ez) / len2;
                        t = clamp(t, 0.0, 1.0);
                        double qx = px - (ax + ex * t);
                        double qz = pz - (az + ez * t);
                        if (qx * qx + qz * qz <= r * r) {
                            candidates.add(pack(x, z));
                        }
                    }
                }
            }
            for (long key : candidates) {
                int x = (int) (key >> 32);
                int z = (int) (key & 0xFFFFFFFFL);
                double px = x + 0.5, pz = z + 0.5;
                int bestSeg = -1;
                double bestD2 = Double.MAX_VALUE;
                double bestT = 0.0;
                for (int i = 0; i < xs.length - 1; i++) {
                    double ax = xs[i], az = zs[i];
                    double ex = xs[i + 1] - ax, ez = zs[i + 1] - az;
                    double len2 = ex * ex + ez * ez;
                    double t = len2 <= 1.0e-9 ? 0.0 : ((px - ax) * ex + (pz - az) * ez) / len2;
                    t = clamp(t, 0.0, 1.0);
                    double qx = px - (ax + ex * t);
                    double qz = pz - (az + ez * t);
                    double d2 = qx * qx + qz * qz;
                    if (d2 < bestD2) {
                        bestD2 = d2;
                        bestSeg = i;
                        bestT = t;
                    }
                }
                if (bestSeg < 0) {
                    continue;
                }
                double r = radii[bestSeg] + (radii[bestSeg + 1] - radii[bestSeg]) * bestT;
                if (bestD2 >= r * r) {
                    continue;
                }
                double f = floorYs[bestSeg] + (floorYs[bestSeg + 1] - floorYs[bestSeg]) * bestT;
                double baseH = heights[bestSeg] + (heights[bestSeg + 1] - heights[bestSeg]) * bestT;
                double cross = Math.sqrt(Math.max(0.0, 1.0 - bestD2 / (r * r)));
                double half = Math.round(f * 2.0) / 2.0;
                int floor = (int) Math.floor(half);
                boolean hasSlab = half - floor > 0.25;
                int extra = hasSlab ? 1 : 0;
                int ceil = floor + Math.max(3, (int) Math.round(baseH * (0.55 + 0.45 * cross)) + extra);
                int ix = x - this.gridMinX, iz = z - this.gridMinZ;
                int idx = ix * this.gridH + iz;
                this.floorAir[idx] = floor;
                this.ceilAir[idx] = ceil;
                this.slab[idx] = hasSlab;
            }
            this.startX = (int) Math.floor(xs[0]);
            this.startZ = (int) Math.floor(zs[0]);
            this.endX = (int) Math.floor(xs[xs.length - 1]);
            this.endZ = (int) Math.floor(zs[zs.length - 1]);
        }

        boolean covers(int x, int z) {
            int ix = x - this.gridMinX, iz = z - this.gridMinZ;
            if (ix < 0 || iz < 0 || ix >= this.gridW || iz >= this.gridH) {
                return false;
            }
            return this.floorAir[ix * this.gridH + iz] >= 0;
        }

        int floorAirAt(int x, int z) {
            return this.floorAir[(x - this.gridMinX) * this.gridH + (z - this.gridMinZ)];
        }

        int ceilAirAt(int x, int z) {
            return this.ceilAir[(x - this.gridMinX) * this.gridH + (z - this.gridMinZ)];
        }

        boolean slabAt(int x, int z) {
            return this.slab[(x - this.gridMinX) * this.gridH + (z - this.gridMinZ)];
        }
    }

    public final class SpireSite {
        final double centerX;
        final double centerZ;
        final double radiusX;
        final double radiusZ;
        final double angle;
        final double height;
        final double baseY;
        final double bendX;
        final double bendZ;
        final double phase;
        final int kind;

        SpireSite(double centerX, double centerZ, double radius, double height, int baseY, double angle,
                  double bendX, double bendZ, double phase) {
            this(centerX, centerZ, radius, height, baseY, angle, bendX, bendZ, phase, SPIRE_NEEDLE, 0.0);
        }

        SpireSite(double centerX, double centerZ, double radius, double height, int baseY, double angle,
                  double bendX, double bendZ, double phase, int kind, double zAspect) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radiusX = radius;
            this.kind = kind;
            this.radiusZ = radius * (zAspect > 0.0 ? zAspect : (0.72 + 0.25 * this_hash(centerX, centerZ, 0x17L)));
            this.angle = angle;
            this.height = height;
            this.baseY = baseY;
            this.bendX = bendX;
            this.bendZ = bendZ;
            this.phase = phase;
        }

        private double this_hash(double a, double b, long salt) {
            long h = mix(VolcanoField.this.seed, salt, (long) Math.floor(a * 7.0), (long) Math.floor(b * 11.0));
            return (h >>> 11) * 0x1.0p-53;
        }

        /** Absolute top block y for column, or 0 if outside the spire footprint / too low. */
        int topAt(int x, int z) {
            double dx = x + 0.5 - this.centerX;
            double dz = z + 0.5 - this.centerZ;
            double c = Math.cos(this.angle), s = Math.sin(this.angle);
            double u = dx * c + dz * s;
            double v = -dx * s + dz * c;
            double r = Math.sqrt((u / this.radiusX) * (u / this.radiusX)
                + (v / this.radiusZ) * (v / this.radiusZ));
            if (r >= 1.0) {
                return 0;
            }
            double theta = Math.atan2(v / this.radiusZ, u / this.radiusX);
            double lobeAmp = this.kind == SPIRE_PILLAR ? 0.035 : (this.kind == SPIRE_BLADE ? 0.08 : 0.14);
            double lobe = 1.0 + lobeAmp * Math.sin(3.0 * theta + this.phase)
                + lobeAmp * 0.55 * Math.sin(5.0 * theta + this.phase * 1.7);
            double rr = r / Math.max(0.72, Math.min(1.22, lobe));
            if (rr >= 1.0) {
                return 0;
            }
            double prof;
            double jag;
            if (this.kind == SPIRE_PILLAR) {
                // smooth, thick rounded pillar / blunt tooth
                prof = Math.pow(Math.max(0.0, 1.0 - Math.pow(rr, 3.0)), 0.55);
                jag = 1.0 + 0.030 * VolcanoField.this.noise.noise2(x * 0.22 + this.phase * 2.0,
                    z * 0.22 - this.phase * 1.5)
                    + 0.018 * VolcanoField.this.noise.noise2(x * 0.48 - this.phase, z * 0.48 + this.phase);
            } else if (this.kind == SPIRE_BLADE) {
                // tilted narrow fin / blade ridge
                prof = Math.pow(1.0 - rr, 0.66);
                jag = 1.0 + 0.070 * VolcanoField.this.noise.noise2(x * 0.25 + this.phase * 3.0,
                    z * 0.25 - this.phase * 2.0);
            } else {
                // sharp jagged needle (original)
                prof = Math.pow(1.0 - rr, 0.78);
                jag = 1.0 + 0.10 * VolcanoField.this.noise.noise2(x * 0.31 + this.phase * 3.0,
                    z * 0.31 - this.phase * 2.0);
            }
            double lean = (dx * this.bendX + dz * this.bendZ) * this.height;
            double h = this.height * prof * jag + lean;
            if (h < 0.95) {
                return 0;
            }
            return (int) Math.round(this.baseY + h);
        }
    }

    public final class VolcanoSite {
        final long cellX;
        final long cellZ;
        final double centerX;
        final double centerZ;
        final double radius;
        final double aspect;
        final double cos;
        final double sin;
        final double height;
        final double craterR;
        final double rimR;
        final double craterDepth;
        final double hollowR;
        final int baseY;
        final int lavaY;
        static final int TIERS = 5;
        final int[] tierY = new int[TIERS];
        final double phase2;
        final double phase3;
        final double phase5;
        final double phaseTierX;
        final double phaseTierZ;
        final double phasePoolX;
        final double phasePoolZ;
        final double phaseRoofX;
        final double phaseRoofZ;
        final double phaseRoughX;
        final double phaseRoughZ;
        final double phaseEdgeX;
        final double phaseEdgeZ;
        final int spireFamily;
        final EntranceTunnel[] entrances;
        final List<SpireSite> flankSpires = new ArrayList<>();
        final List<SpireSite> interiorSpires = new ArrayList<>();
        final List<StalactiteSpot> stalactites = new ArrayList<>();
        final List<GlowSpot> glowSpots = new ArrayList<>();
        final List<TreeSpot> trees = new ArrayList<>();
        final List<FlowPath> flows = new ArrayList<>();
        final List<InteriorMound> interiorMounds = new ArrayList<>();
        final List<InteriorArc> interiorArcs = new ArrayList<>();
        static final double ARC_OUTER_T = 0.88;
        static final double ARC_SHELF_SPLIT = 0.34;

        static final class InteriorArc {
            final double angCenter;
            final double halfSpan;
            final double innerT;
            final int step;
            final int terraces;
            final int topHeight;
            final double phase1;
            final double phase2;
            final double noiseX;
            final double noiseZ;
            final double rampHalfWidth;
            final double rampAngle;
            final double rampTStart;
            final double rampTEnd;

            InteriorArc(double angCenter, double halfSpan, double innerT, int step, int terraces, int topHeight,
                        double phase1, double phase2, double noiseX, double noiseZ,
                        double rampHalfWidth, double rampAngle, double rampTStart, double rampTEnd) {
                this.angCenter = angCenter;
                this.halfSpan = halfSpan;
                this.innerT = innerT;
                this.step = step;
                this.terraces = terraces;
                this.topHeight = topHeight;
                this.phase1 = phase1;
                this.phase2 = phase2;
                this.noiseX = noiseX;
                this.noiseZ = noiseZ;
                this.rampHalfWidth = rampHalfWidth;
                this.rampAngle = rampAngle;
                this.rampTStart = rampTStart;
                this.rampTEnd = rampTEnd;
            }
        }

        static final class InteriorMound {
            final double cx;
            final double cz;
            final double rx;
            final double rz;
            final double cos;
            final double sin;
            final int step;
            final int topHeight;
            final int startBaseY;
            final int topGroundY;
            final double rampHalfWidth;
            final double rampStartU;
            final double plateauU;
            final int rampSign;
            final double phase1;
            final double phase2;
            final double noiseX;
            final double noiseZ;

            InteriorMound(double cx, double cz, double rx, double rz, double cos, double sin, int step,
                          int topHeight, int startBaseY, int topGroundY, double rampHalfWidth, double rampStartU,
                          double plateauU, int rampSign, double phase1, double phase2, double noiseX,
                          double noiseZ) {
                this.cx = cx;
                this.cz = cz;
                this.rx = rx;
                this.rz = rz;
                this.cos = cos;
                this.sin = sin;
                this.step = step;
                this.topHeight = topHeight;
                this.startBaseY = startBaseY;
                this.topGroundY = topGroundY;
                this.rampHalfWidth = rampHalfWidth;
                this.rampStartU = rampStartU;
                this.plateauU = plateauU;
                this.rampSign = rampSign;
                this.phase1 = phase1;
                this.phase2 = phase2;
                this.noiseX = noiseX;
                this.noiseZ = noiseZ;
            }
        }

        VolcanoSite(long cellX, long cellZ, double centerX, double centerZ, double radius, double aspect,
                    double cos, double sin, double height, double craterR, double rimR, double craterDepth,
                    double hollowR, SiteRandom rng) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.height = height;
            this.craterR = craterR;
            this.rimR = rimR;
            this.craterDepth = craterDepth;
            this.hollowR = hollowR;
            this.baseY = (int) Math.floor(VolcanoField.this.lowBase((int) Math.floor(centerX),
                (int) Math.floor(centerZ)));
            this.lavaY = (int) Math.floor(this.baseY + height - craterDepth * 0.55);
            int interiorBase = this.baseY + (int) Math.floor(height * 0.09);
            for (int t = 0; t < TIERS; t++) {
                // one continuous floor level; the layered interior terrain comes from 3-4 block terraced mounds + ramps
                this.tierY[t] = interiorBase;
            }
            this.phase2 = rng.nextDouble() * Math.PI * 2.0;
            this.phase3 = rng.nextDouble() * Math.PI * 2.0;
            this.phase5 = rng.nextDouble() * Math.PI * 2.0;
            this.phaseTierX = rng.nextDouble() * 180.0 - 90.0;
            this.phaseTierZ = rng.nextDouble() * 180.0 - 90.0;
            this.phasePoolX = rng.nextDouble() * 180.0 - 90.0;
            this.phasePoolZ = rng.nextDouble() * 180.0 - 90.0;
            this.phaseRoofX = rng.nextDouble() * 180.0 - 90.0;
            this.phaseRoofZ = rng.nextDouble() * 180.0 - 90.0;
            this.phaseRoughX = rng.nextDouble() * 180.0 - 90.0;
            this.phaseRoughZ = rng.nextDouble() * 180.0 - 90.0;
            this.phaseEdgeX = rng.nextDouble() * 180.0 - 90.0;
            this.phaseEdgeZ = rng.nextDouble() * 180.0 - 90.0;
            this.spireFamily = rng.nextInt(4);
            int entranceCount = 1 + (rng.nextDouble() < 0.35 ? 1 : 0);
            this.entrances = new EntranceTunnel[entranceCount];
            double firstAngle = rng.nextDouble() * Math.PI * 2.0;
            for (int e = 0; e < entranceCount; e++) {
                double ang = firstAngle + (e == 0 ? 0.0 : Math.PI * (0.75 + rng.nextDouble() * 0.5));
                this.entrances[e] = this.buildEntrance(ang, rng);
            }
            this.buildFlankSpires(rng);
            this.buildInteriorArcs(rng);
            this.buildInteriorMounds(rng);
            this.buildInteriorSpires(rng);
            this.buildTrees(rng);
            this.buildStalactites(rng);
            this.buildGlowSpots(rng);
            this.buildVolcanoFlows(rng);
        }

        double localD(double x, double z) {
            double dx = x + 0.5 - this.centerX;
            double dz = z + 0.5 - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double rr = Math.sqrt((u / this.radius) * (u / this.radius)
                + (v / (this.radius * this.aspect)) * (v / (this.radius * this.aspect)));
            if (rr < 1.0e-6) {
                return 0.0;
            }
            double theta = Math.atan2(v / this.aspect, u);
            double edge = 1.0
                + 0.085 * Math.sin(2.0 * theta + this.phase2)
                + 0.055 * Math.sin(3.0 * theta + this.phase3)
                + 0.030 * Math.sin(5.0 * theta + this.phase5)
                + 0.035 * VolcanoField.this.noise.noise2(x * 0.020 + this.phaseEdgeX,
                    z * 0.020 + this.phaseEdgeZ);
            return rr / clamp(edge, 0.80, 1.20);
        }

        /** Height above lowland base of the exterior volcano surface (terraced, crater-bowl included). */
        double profileHeight(int x, int z) {
            double d = this.localD(x, z);
            if (d >= 1.0) {
                return 0.0;
            }
            double h;
            if (d <= this.rimR) {
                if (d >= this.craterR) {
                    double rimT = (d - this.craterR) / Math.max(1.0e-6, this.rimR - this.craterR);
                    h = this.height + 1.6 * Math.sin(Math.PI * rimT);
                } else {
                    double t = smoothstep(0.0, this.craterR, d);
                    h = this.height - this.craterDepth * (1.0 - t);
                }
            } else {
                double q = clamp((d - this.rimR) / (1.0 - this.rimR), 0.0, 1.0);
                // irregular terrace outlines: slowly warped radial coordinate shifts benches/risers in and out
                q = clamp(q + 0.070 * VolcanoField.this.noise.noise2(x * 0.016 + this.phaseTierX,
                    z * 0.016 + this.phaseTierZ)
                    + 0.030 * VolcanoField.this.noise.noise2(x * 0.045 - this.phase3,
                    z * 0.045 + this.phase5), 0.0, 1.0);
                final int levels = 6;
                double s = q * levels;
                int k = (int) Math.floor(s);
                double f = s - k;
                double drop;
                if (q >= 0.999999) {
                    drop = levels;
                } else {
                    if (k >= levels) {
                        k = levels - 1;
                    }
                    drop = k + smoothstep(0.68, 1.0, f);
                }
                h = this.height * (1.0 - drop / levels);
                h = Math.max(0.0, h);
                // asymmetric shoulder bulges: one flank can be higher/more massive than the opposite one
                double dx = x + 0.5 - this.centerX;
                double dz = z + 0.5 - this.centerZ;
                double u = dx * this.cos + dz * this.sin;
                double v = -dx * this.sin + dz * this.cos;
                double theta = Math.atan2(v / this.aspect, u);
                double shoulder = smoothstep(0.0, 0.30, q) * (1.0 - 0.55 * q);
                h *= 1.0 + shoulder * (0.085 * Math.sin(2.0 * theta + this.phase2)
                    + 0.050 * Math.sin(3.0 * theta + this.phase3));
                h = Math.max(0.0, h);
            }
            double rough = 1.1 * VolcanoField.this.noise.noise2(x * 0.052 + this.phaseRoughX,
                z * 0.052 + this.phaseRoughZ)
                + 0.55 * VolcanoField.this.noise.noise2(x * 0.135 - this.phaseRoughZ,
                z * 0.135 + this.phaseRoughX);
            double roughFade = d < this.rimR ? 0.45 : (0.35 + 0.65 * (1.0 - clamp(d, 0.0, 1.0)));
            h += rough * roughFade * (d < 1.0 ? 1.0 : 0.0);
            return Math.max(0.0, h);
        }

        int interiorTier(double x, int z) {
            return this.interiorTier(x, (double) z);
        }

        int interiorTier(double x, double z) {
            double d = this.localD((int) Math.floor(x), (int) Math.floor(z));
            double nn = VolcanoField.this.noise.noise2(x * 0.042 + this.phaseTierX,
                z * 0.042 + this.phaseTierZ);
            double u = (1.0 - d / this.hollowR) * TIERS + 0.95 * nn;
            int t = (int) Math.floor(u);
            if (t < 0) {
                t = 0;
            }
            if (t > TIERS - 1) {
                t = TIERS - 1;
            }
            return t;
        }

        double poolNoise(int x, int z) {
            return 0.72 * VolcanoField.this.noise.noise2(x * 0.052 + this.phasePoolX,
                z * 0.052 + this.phasePoolZ)
                + 0.28 * VolcanoField.this.noise.noise2(x * 0.125 - this.phasePoolZ,
                z * 0.125 + this.phasePoolX);
        }

        double exteriorApprox(int x, int z) {
            return VolcanoField.this.lowBase(x, z) + this.profileHeight(x, z);
        }

        /** Approximate ceiling first solid block y for hollow geometry at a column (for site planning). */
        int approxCeilY(int x, int z, int roofShell) {
            return (int) Math.floor(this.exteriorApprox(x, z)) - roofShell + 1;
        }

        double localX(double localAngle, double radial) {
            return this.centerX + (Math.cos(localAngle) * radial) * this.cos
                - (Math.sin(localAngle) * radial * this.aspect) * this.sin;
        }

        double localZ(double localAngle, double radial) {
            return this.centerZ + (Math.cos(localAngle) * radial) * this.sin
                + (Math.sin(localAngle) * radial * this.aspect) * this.cos;
        }

        EntranceTunnel buildEntrance(double angle, SiteRandom rng) {
            double startR = this.radius * (1.04 + rng.nextDouble() * 0.04);
            double a0 = angle;
            double sx = this.localX(a0, startR);
            double sz = this.localZ(a0, startR);
            double startGround = VolcanoField.this.lowBase((int) Math.floor(sx), (int) Math.floor(sz));
            double startHalf = Math.floor(startGround) + 1.0;
            double a1 = a0 + (rng.nextDouble() - 0.5) * 0.30;
            double endR = this.radius * this.hollowR * (0.70 + rng.nextDouble() * 0.10);
            double ex = this.localX(a1, endR);
            double ez = this.localZ(a1, endR);
            int endTier = this.interiorTier(ex, ez);
            double endHalf = this.tierY[endTier] + 1.0;
            for (int tries = 0; tries < 10; tries++) {
                double d = this.localD((int) Math.floor(ex), (int) Math.floor(ez));
                int ceil = this.approxCeilY((int) Math.floor(ex), (int) Math.floor(ez), 9);
                if (d < this.hollowR * 0.86 && ceil >= this.tierY[endTier] + 5) {
                    break;
                }
                endR *= 0.86;
                ex = this.localX(a1, endR);
                ez = this.localZ(a1, endR);
                endTier = this.interiorTier(ex, ez);
                endHalf = this.tierY[endTier] + 1.0;
            }
            int samples = 25;
            double[] xs = new double[samples];
            double[] zs = new double[samples];
            double[] fy = new double[samples];
            double[] rr = new double[samples];
            double[] hh = new double[samples];
            double bendAmp = 0.10 + rng.nextDouble() * 0.10;
            double bendPhase = rng.nextDouble() * Math.PI * 2.0;
            double curvePhase = rng.nextDouble() * Math.PI * 2.0;
            for (int i = 0; i < samples; i++) {
                double t = i / (double) (samples - 1);
                double ang = a0 + (a1 - a0) * t
                    + bendAmp * Math.sin(Math.PI * t) * Math.sin(bendPhase + Math.PI * 0.5 * t)
                    + 0.035 * (Math.sin(2.0 * Math.PI * t + curvePhase) - Math.sin(curvePhase))
                    * Math.sin(Math.PI * t);
                double rad = startR + (endR - startR) * t;
                xs[i] = this.localX(ang, rad);
                zs[i] = this.localZ(ang, rad);
                if (t > 0.61) {
                    fy[i] = endHalf;
                } else {
                    double ft = t / 0.61;
                    fy[i] = startHalf + (endHalf - startHalf) * ft
                        + 0.22 * Math.sin(Math.PI * ft * 2.0 + bendPhase) * Math.sin(Math.PI * ft);
                }
                rr[i] = 2.35 + 0.55 * Math.sin(Math.PI * t) + 0.10 * Math.sin(t * 13.0 + bendPhase);
                hh[i] = 4.2 + 0.7 * Math.sin(Math.PI * t) + 0.2 * Math.sin(t * 9.0 + curvePhase);
            }
            int[] gmin = new int[2];
            return new EntranceTunnel(xs, zs, fy, rr, hh, endR, gmin);
        }

        int pickSpireKind(SiteRandom rng, int family, boolean rim) {
            double r = rng.nextDouble();
            if (family == 0) {
                return r < 0.62 ? SPIRE_NEEDLE : (r < 0.88 ? SPIRE_BLADE : SPIRE_PILLAR);
            }
            if (family == 1) {
                return r < 0.22 ? SPIRE_NEEDLE : (r < 0.70 ? SPIRE_PILLAR : SPIRE_BLADE);
            }
            if (family == 2) {
                return r < 0.52 ? SPIRE_NEEDLE : (r < 0.78 ? SPIRE_BLADE : SPIRE_PILLAR);
            }
            return r < 0.40 ? SPIRE_NEEDLE : (r < 0.68 ? SPIRE_PILLAR : SPIRE_BLADE);
        }

        void buildFlankSpires(SiteRandom rng) {
            int family = this.spireFamily;
            int count;
            double clusterA = 0.0, clusterB = 0.0;
            if (family == 0) {
                count = 14 + rng.nextInt(7); // dense needle crown near the rim
            } else if (family == 1) {
                count = 8 + rng.nextInt(6); // sparse giants, mostly thick pillars/blades
            } else if (family == 2) {
                count = 18 + rng.nextInt(8); // clustered groups on two sectors
                clusterA = rng.nextDouble() * Math.PI * 2.0;
                clusterB = clusterA + Math.PI + (rng.nextDouble() - 0.5) * 0.8;
            } else {
                count = 15 + rng.nextInt(9); // mixed spread forest
            }
            double hScale = family == 1 ? 1.22 : (family == 0 ? 0.90 : 1.0);
            for (int i = 0; i < count; i++) {
                double ang;
                if (family == 2 && rng.nextDouble() < 0.72) {
                    double base = rng.nextBoolean() ? clusterA : clusterB;
                    ang = base + (rng.nextDouble() * 2.0 - 1.0) * 0.48;
                } else {
                    ang = rng.nextDouble() * Math.PI * 2.0;
                }
                double df;
                if (family == 0) {
                    df = this.rimR + 0.02 + rng.nextDouble() * 0.34;
                } else {
                    df = this.rimR + 0.04 + rng.nextDouble() * (0.94 - this.rimR - 0.04);
                }
                double px = this.centerX + (Math.cos(ang) * this.cos - Math.sin(ang) * this.sin)
                    * this.radius * df;
                double pz = this.centerZ + (Math.cos(ang) * this.sin + Math.sin(ang) * this.cos)
                    * this.radius * df * this.aspect;
                if (this.entranceNear(px, pz, 4.5)) {
                    continue;
                }
                int kind = this.pickSpireKind(rng, family, false);
                double h;
                double rad;
                double zAspect = 0.0;
                double bend;
                if (kind == SPIRE_PILLAR) {
                    h = (10.0 + rng.nextDouble() * 14.0) * hScale;
                    rad = 2.2 + rng.nextDouble() * 2.0 + h * 0.035;
                    zAspect = 0.78 + rng.nextDouble() * 0.24;
                    bend = 0.006 + rng.nextDouble() * 0.022;
                } else if (kind == SPIRE_BLADE) {
                    h = (11.0 + rng.nextDouble() * 15.0) * hScale;
                    rad = 2.0 + rng.nextDouble() * 1.7 + h * 0.020;
                    zAspect = 0.42 + rng.nextDouble() * 0.24;
                    bend = 0.012 + rng.nextDouble() * 0.045;
                } else {
                    double hRoll = rng.nextDouble();
                    h = (hRoll < 0.62 ? 8.0 + rng.nextDouble() * 9.0
                        : (hRoll < 0.90 ? 14.0 + rng.nextDouble() * 9.0 : 22.0 + rng.nextDouble() * 12.0)) * hScale;
                    if (df < this.rimR + 0.16) {
                        h = Math.max(h, 16.0 + rng.nextDouble() * 12.0);
                    }
                    rad = 0.65 + h * 0.040 + rng.nextDouble() * 0.28;
                    bend = 0.025 + rng.nextDouble() * 0.075;
                }
                int base = (int) Math.floor(this.exteriorApprox((int) Math.floor(px), (int) Math.floor(pz)));
                double ba = rng.nextDouble() * Math.PI * 2.0;
                this.flankSpires.add(new SpireSite(px, pz, rad, h, base, ba,
                    Math.cos(ba + rng.nextDouble() * 2.0) * bend, Math.sin(ba) * bend,
                    rng.nextDouble() * 6.28, kind, zAspect));
            }
            int rimCount = family == 1 ? 2 + rng.nextInt(3)
                : (family == 0 ? 5 + rng.nextInt(4) : 3 + rng.nextInt(5));
            for (int i = 0; i < rimCount; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double df = this.rimR + 0.02 + rng.nextDouble() * 0.10;
                double px = this.centerX + (Math.cos(ang) * this.cos - Math.sin(ang) * this.sin)
                    * this.radius * df;
                double pz = this.centerZ + (Math.cos(ang) * this.sin + Math.sin(ang) * this.cos)
                    * this.radius * df * this.aspect;
                if (this.entranceNear(px, pz, 5.0)) {
                    continue;
                }
                int kind = this.pickSpireKind(rng, family, true);
                double h;
                double rad;
                double zAspect = 0.0;
                double bend;
                if (kind == SPIRE_PILLAR) {
                    h = (14.0 + rng.nextDouble() * 14.0) * hScale;
                    rad = 2.4 + rng.nextDouble() * 2.0 + h * 0.030;
                    zAspect = 0.78 + rng.nextDouble() * 0.22;
                    bend = 0.006 + rng.nextDouble() * 0.020;
                } else if (kind == SPIRE_BLADE) {
                    h = (16.0 + rng.nextDouble() * 16.0) * hScale;
                    rad = 2.3 + rng.nextDouble() * 1.7 + h * 0.020;
                    zAspect = 0.42 + rng.nextDouble() * 0.22;
                    bend = 0.010 + rng.nextDouble() * 0.038;
                } else {
                    h = 18.0 + rng.nextDouble() * 17.0;
                    rad = 0.85 + h * 0.045 + rng.nextDouble() * 0.30;
                    bend = 0.02 + rng.nextDouble() * 0.07;
                }
                int base = (int) Math.floor(this.exteriorApprox((int) Math.floor(px), (int) Math.floor(pz)));
                double ba = rng.nextDouble() * Math.PI * 2.0;
                this.flankSpires.add(new SpireSite(px, pz, rad, h, base, ba,
                    Math.cos(ba + rng.nextDouble() * 2.0) * bend, Math.sin(ba) * bend,
                    rng.nextDouble() * 6.28, kind, zAspect));
            }
        }
        boolean entranceNear(double px, double pz, double dist) {
            for (EntranceTunnel en : this.entrances) {
                if (en == null) {
                    continue;
                }
                for (int i = 0; i < en.xs.length; i++) {
                    double dx = px - en.xs[i], dz = pz - en.zs[i];
                    if (dx * dx + dz * dz <= dist * dist) {
                        return true;
                    }
                }
            }
            return false;
        }

        double localAngle(double x, double z) {
            double dx = x - this.centerX;
            double dz = z - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = (-dx * this.sin + dz * this.cos) / this.aspect;
            return Math.atan2(v, u);
        }

        double localRadius(double x, double z) {
            double dx = x - this.centerX;
            double dz = z - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = (-dx * this.sin + dz * this.cos) / this.aspect;
            return Math.sqrt(u * u + v * v);
        }

        static double wrapAngle(double a) {
            while (a > Math.PI) {
                a -= Math.PI * 2.0;
            }
            while (a < -Math.PI) {
                a += Math.PI * 2.0;
            }
            return a;
        }

        void buildInteriorArcs(SiteRandom rng) {
            int wanted = 2;
            int tries = 0;
            double[] entranceAngles = new double[this.entrances.length];
            for (int i = 0; i < this.entrances.length; i++) {
                EntranceTunnel en = this.entrances[i];
                if (en != null) {
                    entranceAngles[i] = this.localAngle(en.xs[en.xs.length - 1], en.zs[en.zs.length - 1]);
                }
            }
            while (this.interiorArcs.size() < wanted && tries++ < 120) {
                double halfSpan = 0.55 + rng.nextDouble() * 0.45;
                double center = rng.nextDouble() * Math.PI * 2.0;
                boolean ok = true;
                for (double ea : entranceAngles) {
                    if (Math.abs(wrapAngle(ea - center)) < halfSpan + 0.24) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    continue;
                }
                for (InteriorArc other : this.interiorArcs) {
                    if (Math.abs(wrapAngle(center - other.angCenter)) < halfSpan + other.halfSpan + 0.16) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    continue;
                }
                double innerT = 0.46 + rng.nextDouble() * 0.08;
                int step = 3 + rng.nextInt(2);
                int terraces = rng.nextDouble() < 0.68 ? 2 : 1;
                int topHeight = step * terraces;
                double rampAngle = center + (rng.nextDouble() * 2.0 - 1.0) * halfSpan * 0.55;
                double rampHalfWidth = 0.85 + rng.nextDouble() * 0.30;
                double rampTStart = 0.28 + rng.nextDouble() * 0.05;
                double rampTEnd = 0.85 + rng.nextDouble() * 0.015;
                this.interiorArcs.add(new InteriorArc(center, halfSpan, innerT, step, terraces, topHeight,
                    rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0,
                    rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0,
                    rampHalfWidth, rampAngle, rampTStart, rampTEnd));
            }
        }

        boolean arcBlocksPoint(double px, double pz, double margin) {
            int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
            double t = this.localD(ix, iz) / this.hollowR;
            double ang = this.localAngle(px, pz);
            double rr = this.localRadius(px, pz);
            for (InteriorArc arc : this.interiorArcs) {
                double ad = wrapAngle(ang - arc.angCenter);
                if (Math.abs(ad) <= arc.halfSpan + 0.12 && t > arc.innerT - 0.10 - margin) {
                    return true;
                }
                double rampDiff = wrapAngle(ang - arc.rampAngle);
                double perp = rr * Math.abs(Math.sin(rampDiff));
                if (Math.cos(rampDiff) > 0.0 && perp <= arc.rampHalfWidth + 1.5 + margin
                    && t >= arc.rampTStart - 0.06 && t <= ARC_OUTER_T + 0.04) {
                    return true;
                }
            }
            return false;
        }
        void buildInteriorMounds(SiteRandom rng) {
            int wanted = this.interiorArcs.isEmpty() ? 5 + rng.nextInt(2) : 3 + rng.nextInt(2);
            int tries = 0;
            while (this.interiorMounds.size() < wanted && tries++ < wanted * 34) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double hf = 0.06 + rng.nextDouble() * 0.42;
                double rad = this.radius * this.hollowR * hf;
                double px = this.localX(ang, rad);
                double pz = this.localZ(ang, rad);
                int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
                if (this.localD(ix, iz) >= this.hollowR * 0.72) {
                    continue;
                }
                if (this.arcBlocksPoint(px, pz, 0.0)) {
                    continue;
                }
                double dir = rng.nextDouble() * Math.PI;
                double dirX = Math.cos(dir), dirZ = Math.sin(dir);
                boolean elongated = rng.nextDouble() < 0.50;
                double rx = elongated ? 12.0 + rng.nextDouble() * 8.0 : 7.0 + rng.nextDouble() * 6.0;
                double rz = elongated ? 4.2 + rng.nextDouble() * 2.2 : rx * (0.70 + rng.nextDouble() * 0.28);
                int tier = this.interiorTier(px, pz);
                int floor = this.tierY[tier];
                int ceil = this.approxCeilY(ix, iz, 9);
                int available = ceil - floor - 4;
                int step = 3 + rng.nextInt(2);
                if (available < step) {
                    continue;
                }
                // Single 3-4 block step per mound (multi-tier terrace relief comes from the curved interior arcs,
                // whose two-stage ramps keep both shelves walkable); a two-tier mound's lower shelf has too little
                // radial room for its own gentle ramp and would sit isolated.
                int terraces = 1;
                int topHeight = step;
                int plateauBaseY = this.tierY[tier];
                int topGroundY = plateauBaseY + topHeight;
                double topThreshold = terraces == 2 ? 0.48 : 0.74;
                double rampHalfWidth = 0.85 + rng.nextDouble() * 0.30;
                double qTarget = topThreshold * 0.62;
                double vTerm = rampHalfWidth / rz;
                double uFrac = Math.sqrt(Math.max(0.015, qTarget * qTarget - vTerm * vTerm));
                double plateauU = rx * uFrac;
                if (this.entranceNear(px, pz, Math.max(rx, rz) + 4.0)) {
                    continue;
                }
                boolean fits = true;
                for (int k = 0; k < 8 && fits; k++) {
                    double aa = k * Math.PI / 4.0;
                    double ex = px + Math.cos(aa) * rx * dirX + Math.sin(aa) * rz * (-dirZ);
                    double ez = pz + Math.cos(aa) * rx * dirZ + Math.sin(aa) * rz * dirX;
                    if (this.localD((int) Math.floor(ex), (int) Math.floor(ez)) >= this.hollowR * 0.86
                        || this.arcBlocksPoint(ex, ez, 0.7)) {
                        fits = false;
                    }
                }
                if (!fits) {
                    continue;
                }
                int firstTry = rng.nextBoolean() ? 1 : -1;
                int rampSign = 0;
                double rampStartU = 0.0;
                int startBaseY = 0;
                for (int attempt = 0; attempt < 2 && rampSign == 0; attempt++) {
                    int cand = attempt == 0 ? firstTry : -firstTry;
                    double startU = plateauU + (topHeight + 3) * 2.2 + 2.0;
                    int candStartBase = 0;
                    for (int iter = 0; iter < 4; iter++) {
                        int minBase = Integer.MAX_VALUE;
                        for (int da = -1; da <= 1; da++) {
                            for (int db = -1; db <= 1; db++) {
                                double su = startU + da * 1.4;
                                double sv = db * (rampHalfWidth + 0.6);
                                double tx = px + dirX * cand * su - dirZ * sv;
                                double tz = pz + dirZ * cand * su + dirX * sv;
                                minBase = Math.min(minBase, this.tierY[this.interiorTier(tx, tz)]);
                            }
                        }
                        candStartBase = minBase;
                        double totalRise = topGroundY - candStartBase;
                        double nextU = plateauU + Math.max(4.0, totalRise * 2.2 + 2.0);
                        if (Math.abs(nextU - startU) < 0.01) {
                            break;
                        }
                        startU = nextU;
                    }
                    double sx = px + dirX * cand * startU;
                    double sz = pz + dirZ * cand * startU;
                    double mx = px + dirX * cand * ((plateauU + startU) * 0.5);
                    double mz = pz + dirZ * cand * ((plateauU + startU) * 0.5);

                    if (this.localD((int) Math.floor(sx), (int) Math.floor(sz)) >= this.hollowR * 0.90
                        || this.localD((int) Math.floor(mx), (int) Math.floor(mz)) >= this.hollowR * 0.88) {
                        continue;
                    }
                    if (this.entranceNear(sx, sz, rampHalfWidth + 3.0)
                        || this.entranceNear(mx, mz, rampHalfWidth + 2.0)) {
                        continue;
                    }
                    boolean blocked = false;
                    for (int j = 0; j <= 6 && !blocked; j++) {
                        double u = plateauU + (startU - plateauU) * (j / 6.0);
                        double tx = px + dirX * cand * u;
                        double tz = pz + dirZ * cand * u;
                        if (this.localD((int) Math.floor(tx), (int) Math.floor(tz)) >= this.hollowR * 0.90
                            || this.arcBlocksPoint(tx, tz, 0.4)) {
                            blocked = true;
                            break;
                        }
                        for (InteriorMound om : this.interiorMounds) {
                            double qx = (tx - om.cx) * om.cos + (tz - om.cz) * om.sin;
                            double qz = -(tx - om.cx) * om.sin + (tz - om.cz) * om.cos;
                            double qq = Math.sqrt((qx / (om.rx * 1.10)) * (qx / (om.rx * 1.10))
                                + (qz / (om.rz * 1.10)) * (qz / (om.rz * 1.10)));
                            if (qq < 1.0) {
                                blocked = true;
                                break;
                            }
                        }
                    }
                    if (!blocked) {
                        rampSign = cand;
                        rampStartU = startU;
                        startBaseY = candStartBase;
                    }
                }
                if (rampSign == 0) {
                    continue;
                }
                boolean blocksRamp = false;
                for (InteriorMound om : this.interiorMounds) {
                    for (int j = 0; j <= 6 && !blocksRamp; j++) {
                        double u = om.plateauU + (om.rampStartU - om.plateauU) * (j / 6.0);
                        double tx = om.cx + om.cos * om.rampSign * u;
                        double tz = om.cz + om.sin * om.rampSign * u;
                        double qx = (tx - px) * dirX + (tz - pz) * dirZ;
                        double qz = -(tx - px) * dirZ + (tz - pz) * dirX;
                        double qq = Math.sqrt((qx / (rx * 1.02)) * (qx / (rx * 1.02))
                            + (qz / (rz * 1.02)) * (qz / (rz * 1.02)));
                        if (qq < 1.0) {
                            blocksRamp = true;
                            break;
                        }
                    }
                    if (blocksRamp) {
                        break;
                    }
                }
                if (blocksRamp) {
                    continue;
                }
                boolean crowded = false;
                for (InteriorMound other : this.interiorMounds) {
                    double dx = px - other.cx, dz = pz - other.cz;
                    double minD = (Math.max(rx, rz) + Math.max(other.rx, other.rz)) * 0.36 + 2.0;
                    if (dx * dx + dz * dz < minD * minD) {
                        crowded = true;
                        break;
                    }
                }
                if (crowded) {
                    continue;
                }
                this.interiorMounds.add(new InteriorMound(px, pz, rx, rz, dirX, dirZ, step, topHeight,
                    startBaseY, topGroundY, rampHalfWidth, rampStartU, plateauU, rampSign,
                    rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0,
                    rng.nextDouble() * 180.0 - 90.0, rng.nextDouble() * 180.0 - 90.0));
            }
        }

        boolean inInteriorRampCorridor(int x, int z) {
            double px = x + 0.5;
            double pz = z + 0.5;
            for (InteriorMound m : this.interiorMounds) {
                double dx = px - m.cx;
                double dz = pz - m.cz;
                double u = dx * m.cos + dz * m.sin;
                double v = -dx * m.sin + dz * m.cos;
                double ur = u * m.rampSign;
                if (Math.abs(v) <= m.rampHalfWidth && ur > m.plateauU && ur < m.rampStartU) {
                    return true;
                }
            }
            if (!this.interiorArcs.isEmpty()) {
                double t = this.localD(x, z) / this.hollowR;
                if (t >= 0.0 && t <= ARC_OUTER_T) {
                    double ang = this.localAngle(px, pz);
                    double rr = this.localRadius(px, pz);
                    for (InteriorArc arc : this.interiorArcs) {
                        if (t < arc.rampTStart) {
                            continue;
                        }
                        double diff = wrapAngle(ang - arc.rampAngle);
                        if (Math.cos(diff) > 0.0 && rr * Math.abs(Math.sin(diff)) <= arc.rampHalfWidth) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        boolean nearInteriorRampCorridor(double px, double pz, double margin) {
            int bx = (int) Math.floor(px);
            int bz = (int) Math.floor(pz);
            int r = (int) Math.ceil(margin) + 1;
            double m2 = margin * margin;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > m2) {
                        continue;
                    }
                    if (this.inInteriorRampCorridor(bx + dx, bz + dz)) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * Absolute interior floor height encoded as {@code 2*groundTopY + (slabFlag ? 1 : 0)}, or
         * {@code Integer.MIN_VALUE} to use the regular tier floor. Mound terraces are 3-4 blocks high and their
         * ramps interpolate absolute heights in half-block steps, so crossing base-tier boundaries never adds a cliff.
         */
        int interiorGroundAbsHalf(int x, int z) {
            for (EntranceTunnel en : this.entrances) {
                if (en != null && en.covers(x, z)) {
                    return Integer.MIN_VALUE; // keep tunnel floor flush with tier floor
                }
            }
            int best = Integer.MIN_VALUE;
            if (!this.interiorArcs.isEmpty()) {
                int baseFloor = this.tierY[this.interiorTier(x, z)];
                double px = x + 0.5;
                double pz = z + 0.5;
                double t = this.localD(x, z) / this.hollowR;
                double ang = this.localAngle(px, pz);
                double rr = this.localRadius(px, pz);
                for (InteriorArc arc : this.interiorArcs) {
                    if (t < arc.rampTStart - 0.02 || t > ARC_OUTER_T + 0.02) {
                        continue;
                    }
                    double rampDiff = wrapAngle(ang - arc.rampAngle);
                    double rampPerp = rr * Math.abs(Math.sin(rampDiff));
                    if (Math.cos(rampDiff) > 0.0 && rampPerp <= arc.rampHalfWidth
                        && t >= arc.rampTStart && t <= ARC_OUTER_T) {
                        double tIn = arc.innerT;
                        double tMid = tIn + ARC_SHELF_SPLIT * (ARC_OUTER_T - tIn);
                        double h;
                        if (arc.terraces > 1) {
                            if (t <= tIn) {
                                double frac = (t - arc.rampTStart) / Math.max(0.05, tIn - arc.rampTStart);
                                h = arc.step * Math.max(0.0, Math.min(1.0, frac));
                            } else if (t <= tMid) {
                                h = arc.step; // flush with the lower shelf
                            } else if (t <= arc.rampTEnd) {
                                double frac = (t - tMid) / Math.max(0.05, arc.rampTEnd - tMid);
                                h = arc.step + (arc.topHeight - arc.step) * Math.max(0.0, Math.min(1.0, frac));
                            } else {
                                h = arc.topHeight; // flat landing on top of the arc terrace
                            }
                        } else if (t <= tIn) {
                            double frac = (t - arc.rampTStart) / Math.max(0.05, tIn - arc.rampTStart);
                            h = arc.topHeight * Math.max(0.0, Math.min(1.0, frac));
                        } else {
                            h = arc.topHeight;
                        }
                        int ah = 2 * baseFloor + (int) Math.floor(2.0 * h + 0.5);
                        if (ah > best) {
                            best = ah;
                        }
                        continue;
                    }
                    double ad = wrapAngle(ang - arc.angCenter);
                    double span = arc.halfSpan * (0.94 + 0.06 * Math.sin(ad * 5.0 + arc.phase1));
                    if (Math.abs(ad) > span) {
                        continue;
                    }
                    double tInner = arc.innerT
                        + 0.032 * Math.sin(ad * 3.0 + arc.phase1)
                        + 0.030 * VolcanoField.this.noise.noise2(px * 0.075 + arc.noiseX, pz * 0.075 + arc.noiseZ);
                    double tOuter = ARC_OUTER_T
                        + 0.022 * VolcanoField.this.noise.noise2(px * 0.06 - arc.noiseZ, pz * 0.06 + arc.noiseX);
                    if (t < tInner || t > tOuter) {
                        continue;
                    }
                    int h;
                    if (arc.terraces > 1) {
                        double width = tOuter - tInner;
                        double tMid = tInner + ARC_SHELF_SPLIT * width
                            + 0.014 * Math.sin(ad * 6.0 + arc.phase2);
                        h = t < tMid ? arc.step : arc.topHeight;
                    } else {
                        h = arc.step;
                    }
                    int ah = 2 * (baseFloor + h);
                    if (ah > best) {
                        best = ah;
                    }
                }
                if (best != Integer.MIN_VALUE) {
                    return best;
                }
            }
            for (InteriorMound m : this.interiorMounds) {
                double dx = x + 0.5 - m.cx;
                double dz = z + 0.5 - m.cz;
                double u = dx * m.cos + dz * m.sin;
                double v = -dx * m.sin + dz * m.cos;
                double ur = u * m.rampSign;
                if (Math.abs(v) <= m.rampHalfWidth && ur > m.plateauU && ur < m.rampStartU) {
                    double t = (m.rampStartU - ur) / (m.rampStartU - m.plateauU);
                    double startHalf = 2.0 * m.startBaseY;
                    double endHalf = 2.0 * m.topGroundY;
                    int ah = (int) Math.floor(startHalf + t * (endHalf - startHalf) + 0.5);
                    if (ah > best) {
                        best = ah;
                    }
                    continue;
                }
                double q = Math.sqrt((u / m.rx) * (u / m.rx) + (v / m.rz) * (v / m.rz));
                if (q >= 1.30) {
                    continue;
                }
                double theta = Math.atan2(v / m.rz, u / m.rx);
                double edge = 1.0 + 0.12 * Math.sin(3.0 * theta + m.phase1)
                    + 0.06 * Math.sin(5.0 * theta + m.phase2)
                    + 0.08 * VolcanoField.this.noise.noise2(x * 0.10 + m.noiseX, z * 0.10 + m.noiseZ);
                double qq = q / Math.max(0.74, Math.min(1.26, edge));
                if (qq >= 1.0) {
                    continue;
                }
                int groundY = Integer.MIN_VALUE;
                if (m.topHeight > m.step) {
                    if (qq < 0.48) {
                        groundY = m.topGroundY;
                    } else if (qq < 0.82) {
                        groundY = m.topGroundY - m.step;
                    }
                } else if (qq < 0.74) {
                    groundY = m.topGroundY;
                }
                if (groundY != Integer.MIN_VALUE) {
                    int ah = 2 * groundY;
                    if (ah > best) {
                        best = ah;
                    }
                }
            }
            return best;
        }
        void buildInteriorSpires(SiteRandom rng) {
            int wanted = 8 + (int) (rng.nextDouble() * 6.0);
            for (int tries = 0; tries < wanted * 4 && this.interiorSpires.size() < wanted; tries++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double hf = 0.12 + rng.nextDouble() * 0.72;
                double rad = this.radius * this.hollowR * hf;
                double px = this.centerX + (Math.cos(ang) * this.cos - Math.sin(ang) * this.sin) * rad;
                double pz = this.centerZ + (Math.cos(ang) * this.sin + Math.sin(ang) * this.cos) * rad * this.aspect;
                int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
                if (this.localD(ix, iz) >= this.hollowR * 0.94) {
                    continue;
                }
                if (this.entranceNear(px, pz, 6.0)) {
                    continue;
                }
                if (this.poolNoise(ix, iz) > 0.12) {
                    continue;
                }
                int tier = this.interiorTier(px, pz);
                int floor = this.tierY[tier];
                int ceil = this.approxCeilY(ix, iz, 9);
                int absHalf = this.interiorGroundAbsHalf(ix, iz);
                if (absHalf == Integer.MIN_VALUE) {
                    absHalf = floor * 2;
                } else if ((absHalf & 1) != 0) {
                    continue; // keep spires off slab ramp steps
                }
                int base = absHalf / 2;
                if (ceil < base + 7) {
                    continue;
                }
                double h = 3.0 + rng.nextDouble() * 7.0;
                h = Math.min(h, ceil - base - 3.5);
                if (h < 2.0) {
                    continue;
                }
                boolean fat = rng.nextDouble() < 0.30;
                int kind = fat ? SPIRE_PILLAR : SPIRE_NEEDLE;
                double rr = fat ? 1.5 + h * 0.10 + rng.nextDouble() * 0.35
                    : 0.65 + h * 0.07 + rng.nextDouble() * 0.25;
                double zAspect = fat ? 0.82 + rng.nextDouble() * 0.18 : 0.0;
                double ba = rng.nextDouble() * Math.PI * 2.0;
                double bend = fat ? 0.008 + rng.nextDouble() * 0.02 : 0.015 + rng.nextDouble() * 0.05;
                if (this.nearInteriorRampCorridor(px, pz, rr + 1.2)) {
                    continue; // never block a terraced ramp with a spire
                }
                double sx = px, sz = pz;
                boolean inside = true;
                for (int k = 0; k < this.interiorSpires.size(); k++) {
                    SpireSite other = this.interiorSpires.get(k);
                    double dx = sx - other.centerX, dz = sz - other.centerZ;
                    if (dx * dx + dz * dz < (rr + other.radiusX + 1.5) * (rr + other.radiusX + 1.5)) {
                        inside = false;
                        break;
                    }
                }
                if (!inside) {
                    continue;
                }
                this.interiorSpires.add(new SpireSite(px, pz, rr, h, base, ba,
                    Math.cos(ba + rng.nextDouble()) * bend, Math.sin(ba) * bend, rng.nextDouble() * 6.28,
                    kind, zAspect));
            }
        }

        void buildTrees(SiteRandom rng) {
            int wanted = 4 + rng.nextInt(3);
            int tries = 0;
            while (this.trees.size() < wanted && tries++ < 170) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double hf = 0.16 + rng.nextDouble() * 0.64;
                double rad = this.radius * this.hollowR * hf;
                double px = this.localX(ang, rad);
                double pz = this.localZ(ang, rad);
                int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
                if (this.localD(ix, iz) >= this.hollowR * 0.82) {
                    continue;
                }
                if (this.entranceNear(px, pz, 6.0)) {
                    continue;
                }
                if (this.poolNoise(ix, iz) > 0.04) {
                    continue;
                }
                double soil = VolcanoField.this.noise.noise2(ix * 0.055 + 31.2, iz * 0.055 - 17.8);
                if (soil <= 0.24) {
                    continue;
                }

                int tier = this.interiorTier(px, pz);
                int floor = this.tierY[tier];
                int ceil = this.approxCeilY(ix, iz, 9);
                int absHalf = this.interiorGroundAbsHalf(ix, iz);
                if (absHalf == Integer.MIN_VALUE) {
                    absHalf = floor * 2;
                } else if ((absHalf & 1) != 0) {
                    continue;
                }
                int base = absHalf / 2;
                int height = 5 + rng.nextInt(3);
                if (ceil < base + height + 5) {
                    continue;
                }
                double radius = 2.3 + rng.nextDouble() * 1.2;
                if (this.nearInteriorRampCorridor(px, pz, radius + 0.8)) {
                    continue; // keep tree trunks/canopies off the walkable ramps
                }
                boolean crowded = false;
                for (TreeSpot other : this.trees) {
                    double dx = px - other.x, dz = pz - other.z;
                    if (dx * dx + dz * dz < 25.0) {
                        crowded = true;
                        break;
                    }
                }
                for (SpireSite sp : this.interiorSpires) {
                    double dx = px - sp.centerX, dz = pz - sp.centerZ;
                    double rr = sp.radiusX + radius + 1.5;
                    if (dx * dx + dz * dz < rr * rr) {
                        crowded = true;
                        break;
                    }
                }
                if (crowded) {
                    continue;
                }
                int bendAt = 2 + rng.nextInt(Math.max(1, height - 3));
                int dir = rng.nextInt(4);
                int bdx = dir == 0 ? 1 : (dir == 1 ? -1 : 0);
                int bdz = dir == 2 ? 1 : (dir == 3 ? -1 : 0);
                double halfThick = 1.5 + rng.nextDouble() * 0.5;
                long tseed = mix(mix(this.cellX, this.cellZ, (long) ix, (long) iz), 0x7A3E91L, 0L, 0L);
                this.trees.add(new TreeSpot(ix, iz, base, height, bendAt, bdx, bdz, radius, halfThick, tseed));
            }
        }

        void buildStalactites(SiteRandom rng) {
            int wanted = 26 + (int) (rng.nextDouble() * 16.0);
            for (int tries = 0; tries < wanted * 3 && this.stalactites.size() < wanted; tries++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double hf = rng.nextDouble() * 0.88;
                double rad = this.radius * this.hollowR * hf;
                double px = this.centerX + (Math.cos(ang) * this.cos - Math.sin(ang) * this.sin) * rad;
                double pz = this.centerZ + (Math.cos(ang) * this.sin + Math.sin(ang) * this.cos) * rad * this.aspect;
                int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
                if (this.localD(ix, iz) >= this.hollowR * 0.95) {
                    continue;
                }
                if (this.entranceNear(px, pz, 5.0)) {
                    continue;
                }
                int tier = this.interiorTier(px, pz);
                int floor = this.tierY[tier];
                int ceil = this.approxCeilY(ix, iz, 9);
                if (ceil < floor + 7) {
                    continue;
                }
                if (this.nearInteriorRampCorridor(px, pz, 1.6)) {
                    continue; // keep stalactites clear of ramp walking corridors
                }
                int calcite = rng.nextDouble() < 0.55 ? 1 + rng.nextInt(2) : 0;
                int drip = 1 + rng.nextInt(3);
                int style = rng.nextInt(3);
                this.stalactites.add(new StalactiteSpot(ix, iz, calcite, drip, style));
            }
        }

        void buildGlowSpots(SiteRandom rng) {
            int wanted = 34 + (int) (rng.nextDouble() * 16.0);
            for (int i = 0; i < wanted; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double hf = rng.nextDouble() * 0.82;
                double rad = this.radius * this.hollowR * hf;
                int gx = (int) Math.floor(this.centerX
                    + (Math.cos(ang) * this.cos - Math.sin(ang) * this.sin) * rad);
                int gz = (int) Math.floor(this.centerZ
                    + (Math.cos(ang) * this.sin + Math.sin(ang) * this.cos) * rad * this.aspect);
                if (this.localD(gx, gz) < this.hollowR * 0.9) {
                    this.glowSpots.add(new GlowSpot(gx, gz));
                }
            }
            for (EntranceTunnel en : this.entrances) {
                if (en == null) {
                    continue;
                }
                for (int i = 3; i < en.xs.length - 2; i += 5) {
                    this.glowSpots.add(new GlowSpot((int) Math.floor(en.xs[i]), (int) Math.floor(en.zs[i])));
                }
            }
        }

        void buildVolcanoFlows(SiteRandom rng) {
            int count = 3 + (int) (rng.nextDouble() * 3.0);
            for (int f = 0; f < count; f++) {
                double a0 = rng.nextDouble() * Math.PI * 2.0;
                double d0 = 0.30 + rng.nextDouble() * 0.20;
                double d1 = 0.95 + rng.nextDouble() * 0.18;
                double bendDir = rng.nextBoolean() ? 1.0 : -1.0;
                double bendAmp = 0.14 + rng.nextDouble() * 0.18;
                double phase = rng.nextDouble() * Math.PI * 2.0;
                double width = 1.8 + rng.nextDouble() * 1.2;
                double height = 1.8 + rng.nextDouble() * 1.6;
                int samples = 15;
                double[] fx = new double[samples];
                double[] fz = new double[samples];
                double[] rr = new double[samples];
                for (int i = 0; i < samples; i++) {
                    double t = i / (double) (samples - 1);
                    double dist = this.radius * (d0 + (d1 - d0) * t);
                    double ang = a0 + bendDir * bendAmp * Math.sin(Math.PI * t) * 1.8
                        + 0.07 * Math.sin(3.0 * Math.PI * t + phase);
                    fx[i] = this.centerX + (Math.cos(ang) * this.cos - Math.sin(ang) * this.sin) * dist;
                    fz[i] = this.centerZ + (Math.cos(ang) * this.sin + Math.sin(ang) * this.cos)
                        * dist * this.aspect;
                    rr[i] = width * (0.72 + 0.35 * Math.sin(Math.PI * t) + 0.18 * Math.sin(t * 10.0 + phase));
                }
                FlowPath path = buildFlowPath(fx, fz, rr, height);
                if (path != null) {
                    this.flows.add(path);
                }
            }
        }
    }

    private VolcanoSite volcanoSiteAt(long cx, long cz) {
        long key = pack(cx, cz);
        Optional<VolcanoSite> cached = this.volcanoCache.get(key);
        if (cached == null) {
            if (this.volcanoCache.size() > CACHE_LIMIT) {
                this.volcanoCache.clear();
            }
            cached = Optional.ofNullable(this.computeVolcano(cx, cz));
            this.volcanoCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private VolcanoSite computeVolcano(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, VOLCANO_SALT, cellX, cellZ), 0x4A7C15F3L, 0L, 0L));
        // Combined worlds spread volcanoes out more so each cone reads as a landmark instead of a continuous field;
        // the dedicated standalone Extinct Volcano preset keeps its dense showcase spacing.
        double chance = this.borderGrid > 0 ? 0.46 : 0.86;
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedVolcano(VOLCANO_CELL, cellX, cellZ);
        if (anchor != null && forced == null) {
            return null; // anchored world places only its guaranteed landmark volcanoes
        }
        if (forced == null && rng.nextDouble() > chance) {
            return null;
        }
        double centerX;
        double centerZ;
        if (forced != null) {
            centerX = forced[0];
            centerZ = forced[1];
        } else {
            centerX = cellX * VOLCANO_CELL + VOLCANO_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 40.0;
            centerZ = cellZ * VOLCANO_CELL + VOLCANO_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 40.0;
        }
        if (this.borderGrid > 0) {
            int count = BiomeBorderField.biomeCount();
            int idx = BiomeBorderField.volcanoIndex();
            if (count <= 1 || idx < 0 || idx >= count) {
                return null;
            }
            if (BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != idx
                && BiomeBorderField.biomeIndexAt(centerX, centerZ, this.borderGrid, count) != idx) {
                return null;
            }
        }
        double radiusRoll = rng.nextDouble();
        double aspect = 0.88 + rng.nextDouble() * 0.24;
        double angle = rng.nextDouble() * Math.PI;
        double heightRoll = rng.nextDouble();
        double craterR = 0.19 + rng.nextDouble() * 0.05;
        double rimW = 0.05 + rng.nextDouble() * 0.03;
        double craterDepthRoll = rng.nextDouble();
        double hollowR = 0.62 + rng.nextDouble() * 0.08;
        double featureScale = AnchorLayout.featureScale();
        double fullRadius = 84.0 + radiusRoll * 26.0;
        double fullHeight = 64.0 + heightRoll * 28.0;
        double fullCraterDepth = 12.0 + craterDepthRoll * 4.0;
        double radius;
        double height;
        double craterDepth;
        if (forced != null && BiomeBorderField.isAnchorWorld() && anchor != null) {
            // Anchor World: fill the available volcano biome while shrinking only as much as needed for the
            // footprint to stay inside it; never grow beyond the natural all-biomes cone size in large worlds.
            double avail = Math.max(10.0, anchor.fitRadius(centerX, centerZ));
            radius = Math.min(fullRadius, avail / 1.12);
            double sizeFactor = radius / fullRadius;
            height = fullHeight * sizeFactor;
            craterDepth = fullCraterDepth * sizeFactor;
        } else {
            radius = fullRadius * featureScale;
            height = fullHeight * featureScale;
            craterDepth = fullCraterDepth * featureScale;
        }
        return new VolcanoSite(cellX, cellZ, centerX, centerZ, radius, aspect, Math.cos(angle),
            Math.sin(angle), height, craterR, craterR + rimW, craterDepth, hollowR, rng);
    }


    private boolean combinedVolcanoLowBiomeAt(double x, double z) {
        if (this.borderGrid <= 0) {
            return true;
        }
        int idx = BiomeBorderField.volcanoIndex();
        int count = BiomeBorderField.biomeCount();
        if (idx < 0 || idx >= count || count <= 1) {
            return false;
        }
        return BiomeBorderField.lowBiomeIndexAt(x, z, this.borderGrid, count) == idx;
    }


    /** Exterior height used to anchor spires: raw terrain standalone, blended global height in combined worlds. */
    private double spireBaseHeightAt(double x, double z) {
        int fx = (int) Math.floor(x);
        int fz = (int) Math.floor(z);
        if (this.borderGrid > 0) {
            return this.baseHeight(fx, fz);
        }
        return this.rawExteriorHeight(fx, fz);
    }


    public double volcanoHeightAt(int x, int z) {
        long cx0 = Math.floorDiv(x, VOLCANO_CELL);
        long cz0 = Math.floorDiv(z, VOLCANO_CELL);
        double best = 0.0;
        for (long cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s != null) {
                    double h = s.profileHeight(x, z);
                    if (h > best) {
                        best = h;
                    }
                }
            }
        }
        return best;
    }

    // =============================================================================================
    // Mini-ridges
    // =============================================================================================

    public final class RidgeSite {
        final long cellX;
        final long cellZ;
        final double centerX;
        final double centerZ;
        final double dirX;
        final double dirZ;
        final double halfLen;
        final double halfWid;
        final double height;
        final double baseY;
        final double bend;
        final double[] peakS;
        final double[] peakW;
        final double[] peakH;
        final double jagPhase;

        RidgeSite(long cellX, long cellZ, double centerX, double centerZ, double angle, double halfLen,
                  double halfWid, double height, double baseY, double bend, double[] peakS, double[] peakW,
                  double[] peakH, double jagPhase) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.dirX = Math.cos(angle);
            this.dirZ = Math.sin(angle);
            this.halfLen = halfLen;
            this.halfWid = halfWid;
            this.height = height;
            this.baseY = baseY;
            this.bend = bend;
            this.peakS = peakS;
            this.peakW = peakW;
            this.peakH = peakH;
            this.jagPhase = jagPhase;
        }

        double heightAt(int x, int z) {
            double dx = x + 0.5 - this.centerX;
            double dz = z + 0.5 - this.centerZ;
            double u = (dx * this.dirX + dz * this.dirZ) / this.halfLen;
            if (u <= -1.0 || u >= 1.0) {
                return 0.0;
            }
            double vWorld = -dx * this.dirZ + dz * this.dirX;
            double spine = this.bend * (1.0 - u * u);
            double v = (vWorld - spine) / this.halfWid;
            if (v <= -1.0 || v >= 1.0) {
                return 0.0;
            }
            double crest = 0.0;
            for (int i = 0; i < this.peakS.length; i++) {
                double d = Math.abs(u - this.peakS[i]) / this.peakW[i];
                if (d < 1.0) {
                    double p = this.peakH[i] * Math.pow(1.0 - d, 1.45);
                    if (p > crest) {
                        crest = p;
                    }
                }
            }
            // continuous narrow wall keeps the ridge connected between jagged towers (reference-style ridge silhouette)
            double wall = 0.26 + 0.74 * crest;
            double env = 1.0 - Math.pow(Math.abs(u), 6.0);
            double cross = Math.pow(Math.max(0.0, 1.0 - Math.abs(v)), 1.58);
            double jag = 1.0 + 0.13 * VolcanoField.this.noise.noise2(x * 0.25 + this.jagPhase,
                z * 0.25 - this.jagPhase)
                + 0.05 * VolcanoField.this.noise.noise2(x * 0.55 - this.jagPhase, z * 0.55 + this.jagPhase);
            return Math.max(0.0, this.height * wall * env * cross * jag);
        }

        double maskAt(int x, int z) {
            double dx = x + 0.5 - this.centerX;
            double dz = z + 0.5 - this.centerZ;
            double u = (dx * this.dirX + dz * this.dirZ) / (this.halfLen + 3.0);
            double v = (-dx * this.dirZ + dz * this.dirX) / (this.halfWid + 3.0);
            double q = Math.sqrt(u * u + v * v);
            if (q >= 1.35) {
                return 0.0;
            }
            return q <= 1.0 ? 1.0 : 1.0 - smoothstep(1.0, 1.35, q);
        }
    }

    private RidgeSite ridgeSiteAt(long cx, long cz) {
        long key = pack(cx, cz);
        Optional<RidgeSite> cached = this.ridgeCache.get(key);
        if (cached == null) {
            if (this.ridgeCache.size() > CACHE_LIMIT) {
                this.ridgeCache.clear();
            }
            cached = Optional.ofNullable(this.computeRidge(cx, cz));
            this.ridgeCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private RidgeSite computeRidge(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, RIDGE_SALT, cellX, cellZ), 0x6D2B79F5L, 0L, 0L));
        if (rng.nextDouble() > 0.66) {
            return null;
        }
        double centerX = cellX * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 26.0;
        double centerZ = cellZ * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 26.0;
        if (this.borderGrid > 0) {
            int count = BiomeBorderField.biomeCount();
            int idx = BiomeBorderField.volcanoIndex();
            if (count <= 1 || idx < 0 || idx >= count) {
                return null;
            }
            if (BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != idx
                && BiomeBorderField.biomeIndexAt(centerX, centerZ, this.borderGrid, count) != idx) {
                return null;
            }
        }
        double halfLen = 20.0 + rng.nextDouble() * 26.0;
        if (this.volcanoHeightAt((int) Math.floor(centerX), (int) Math.floor(centerZ)) > 0.35) {
            return null;
        }
        double angle = rng.nextDouble() * Math.PI;
        double halfWid = 2.3 + rng.nextDouble() * 2.2;
        double height = 20.0 + rng.nextDouble() * 20.0;
        int peaks = 4 + rng.nextInt(3);
        double[] peakS = new double[peaks];
        double[] peakW = new double[peaks];
        double[] peakH = new double[peaks];
        for (int i = 0; i < peaks; i++) {
            double s = -0.74 + 1.48 * i / (double) (peaks - 1);
            peakS[i] = s + (rng.nextDouble() - 0.5) * 0.10;
            peakW[i] = 0.075 + rng.nextDouble() * 0.085;
            peakH[i] = (i == 1 ? 1.0 : 0.46 + rng.nextDouble() * 0.46);
        }
        peakH[1 + rng.nextInt(peaks - 1)] = 1.0;
        double baseY = this.lowBase((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double bend = (rng.nextDouble() * 2.0 - 1.0) * 0.22 * halfWid;
        return new RidgeSite(cellX, cellZ, centerX, centerZ, angle, halfLen, halfWid, height, baseY, bend,
            peakS, peakW, peakH, rng.nextDouble() * 6.28);
    }

    public double ridgeHeightAt(int x, int z) {
        long cx0 = Math.floorDiv(x, RIDGE_CELL);
        long cz0 = Math.floorDiv(z, RIDGE_CELL);
        double best = 0.0;
        for (long cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                RidgeSite s = this.ridgeSiteAt(cx, cz);
                if (s != null) {
                    double h = s.heightAt(x, z);
                    if (h > best) {
                        best = h;
                    }
                }
            }
        }
        return best;
    }

    // =============================================================================================
    // Small ponds
    // =============================================================================================

    private static final double POND_INFLUENCE = 1.12;
    private static final double POND_HEIGHT_INFLUENCE = 1.85;

    public final class PondSite {
        final double centerX;
        final double centerZ;
        final double radius;
        final double aspect;
        final double cos;
        final double sin;
        final int waterLevel;
        final double floorY;
        final double offX;
        final double offZ;
        final double off2X;
        final double off2Z;
        final double phase;
        final double outerRadius;

        PondSite(double centerX, double centerZ, double radius, double aspect, double cos, double sin,
                 int waterLevel, double floorY, double offX, double offZ, double off2X, double off2Z,
                 double phase) {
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
            this.off2X = off2X;
            this.off2Z = off2Z;
            this.phase = phase;
            this.outerRadius = Math.max(radius, radius * aspect) * (POND_HEIGHT_INFLUENCE / 0.78) + 5.0;
        }

        public double shapeDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.radius;
            double b = v / (this.radius * this.aspect);
            double rad = Math.sqrt(a * a + b * b);
            if (rad < 1.0e-6) {
                return 0.0;
            }
            double theta = Math.atan2(v / (this.radius * this.aspect), u / this.radius);
            double shape = 1.0
                + 0.17 * VolcanoField.this.noise.noise2(px * 0.075 + this.offX, pz * 0.075 + this.offZ)
                + 0.08 * VolcanoField.this.noise.noise2(px * 0.18 + this.off2X, pz * 0.18 + this.off2Z)
                + 0.06 * Math.sin(3.0 * theta + this.phase);
            return rad * Math.max(0.80, Math.min(1.28, shape));
        }

        public double adjustHeight(double base, double s) {
            if (s >= POND_HEIGHT_INFLUENCE) {
                return base;
            }
            double bank = Math.max(this.waterLevel, Math.min(base, this.waterLevel + 1.8));
            if (s < 0.80) {
                double t = smoothstep(0.15, 0.80, s);
                return this.floorY + (this.waterLevel - 0.9 - this.floorY) * t;
            }
            if (s < 1.0) {
                double t = smoothstep(0.80, 1.0, s);
                return (this.waterLevel - 0.9) + (bank - (this.waterLevel - 0.9)) * t;
            }
            double shoreFloor = Math.max(base, this.waterLevel);
            if (s < POND_INFLUENCE) {
                double t = smoothstep(1.0, POND_INFLUENCE, s);
                return bank + (shoreFloor - bank) * t;
            }
            double t = smoothstep(POND_INFLUENCE, POND_HEIGHT_INFLUENCE, s);
            return shoreFloor + (base - shoreFloor) * t;
        }

        boolean mayAffect(int minX, int minZ, int maxX, int maxZ) {
            double cx = clamp(this.centerX, minX, maxX + 1.0);
            double cz = clamp(this.centerZ, minZ, maxZ + 1.0);
            double dx = cx - this.centerX;
            double dz = cz - this.centerZ;
            return dx * dx + dz * dz <= this.outerRadius * this.outerRadius;
        }
    }

    private PondSite pondAt(long cx, long cz) {
        long key = pack(cx, cz);
        Optional<PondSite> cached = this.pondCache.get(key);
        if (cached == null) {
            if (this.pondCache.size() > CACHE_LIMIT) {
                this.pondCache.clear();
            }
            cached = Optional.ofNullable(this.computePond(cx, cz));
            this.pondCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private PondSite computePond(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, POND_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > 0.50) {
            return null;
        }
        double centerX = cellX * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 12.0;
        double centerZ = cellZ * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 12.0;
        double radius = 2.4 + rng.nextDouble() * 2.6;
        double aspect = 0.65 + rng.nextDouble() * 0.35;
        if (this.borderGrid > 0) {
            if (BiomeBorderField.withinBorderClearance(centerX, centerZ, this.borderGrid, radius * 2.5 + 8.0)) {
                return null;
            }
            if (!this.combinedVolcanoLowBiomeAt(centerX, centerZ)) {
                return null;
            }
        }
        // reject ponds on volcano or ridge slopes
        if (this.volcanoHeightAt((int) Math.floor(centerX), (int) Math.floor(centerZ)) > 0.15
            || this.ridgeHeightAt((int) Math.floor(centerX), (int) Math.floor(centerZ)) > 0.15) {
            return null;
        }
        if (this.nearEntrance(centerX, centerZ, 9.0)) {
            return null;
        }
        double angle = rng.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double minRim = Double.MAX_VALUE;
        double maxRim = -Double.MAX_VALUE;
        double rimScale = radius * 1.45;
        for (int i = 0; i < 20; i++) {
            double theta = i * (Math.PI * 2.0 / 20.0);
            double u = Math.cos(theta) * rimScale;
            double v = Math.sin(theta) * rimScale * aspect;
            double rx = centerX + u * cos - v * sin;
            double rz = centerZ + u * sin + v * cos;

            int px = (int) Math.floor(rx);
            int pz = (int) Math.floor(rz);
            double h = this.surfaceBaseHeightAt(px, pz);
            minRim = Math.min(minRim, h);
            maxRim = Math.max(maxRim, h);
        }
        if (maxRim - minRim > 2.4) {
            return null;
        }
        int waterLevel = (int) Math.floor(minRim) - 1;
        double centerHeight = this.surfaceBaseHeightAt((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double floorY = Math.min(waterLevel - 1.4, centerHeight - 0.55);
        return new PondSite(centerX, centerZ, radius, aspect, cos, sin, waterLevel, floorY,
            rng.nextDouble() * 200.0 - 100.0, rng.nextDouble() * 200.0 - 100.0,
            rng.nextDouble() * 200.0 - 100.0, rng.nextDouble() * 200.0 - 100.0,
            rng.nextDouble() * Math.PI * 2.0);
    }

    private PondSite activePond(int x, int z, double[] outS) {
        long cx0 = Math.floorDiv(x, POND_CELL);
        long cz0 = Math.floorDiv(z, POND_CELL);
        PondSite best = null;
        double bestS = Double.MAX_VALUE;
        for (long cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                PondSite p = this.pondAt(cx, cz);
                if (p != null) {
                    double s = p.shapeDistance(x + 0.5, z + 0.5);
                    if (s < POND_HEIGHT_INFLUENCE && s < bestS) {
                        bestS = s;
                        best = p;
                    }
                }
            }
        }
        outS[0] = bestS;
        return best;
    }

    private boolean nearEntrance(double x, double z, double dist) {
        long cx0 = Math.floorDiv((long) Math.floor(x), VOLCANO_CELL);
        long cz0 = Math.floorDiv((long) Math.floor(z), VOLCANO_CELL);
        for (long cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                VolcanoSite vs = this.volcanoSiteAt(cx, cz);
                if (vs == null) {
                    continue;
                }
                for (EntranceTunnel en : vs.entrances) {
                    if (en == null) {
                        continue;
                    }
                    double ddx = Math.min(Math.abs(x - en.xs[0]), Math.abs(x - en.xs[en.xs.length - 1]));
                    double ddz = Math.min(Math.abs(z - en.zs[0]), Math.abs(z - en.zs[en.zs.length - 1]));
                    if (ddx * ddx + ddz * ddz <= dist * dist) {
                        return true;
                    }
                    for (int i = 0; i < en.xs.length; i++) {
                        double dx = x - en.xs[i], dz = z - en.zs[i];
                        if (dx * dx + dz * dz <= dist * dist) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    // =============================================================================================
    // Cooled magma flow ridges
    // =============================================================================================

    public final class FlowSite {
        final FlowPath path;

        FlowSite(FlowPath path) {
            this.path = path;
        }
    }

    private FlowPath buildFlowPath(double[] fx, double[] fz, double[] rr, double height) {
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        double maxR = 0;
        for (int i = 0; i < fx.length; i++) {
            minX = Math.min(minX, fx[i]);
            maxX = Math.max(maxX, fx[i]);
            minZ = Math.min(minZ, fz[i]);
            maxZ = Math.max(maxZ, fz[i]);
            maxR = Math.max(maxR, rr[i]);
        }
        int gx0 = (int) Math.floor(minX - maxR - 1.0);
        int gz0 = (int) Math.floor(minZ - maxR - 1.0);
        int w = (int) Math.ceil(maxX + maxR + 1.0) - gx0 + 1;
        int h = (int) Math.ceil(maxZ + maxR + 1.0) - gz0 + 1;
        if (w <= 0 || h <= 0 || w > 160 || h > 160) {
            return null;
        }
        float[] added = new float[w * h];
        for (int i = 0; i < fx.length - 1; i++) {
            double ax = fx[i], az = fz[i], bx = fx[i + 1], bz = fz[i + 1];
            double maxRi = Math.max(rr[i], rr[i + 1]) + 0.5;
            int x0 = Math.max(gx0, (int) Math.floor(Math.min(ax, bx) - maxRi));
            int x1 = Math.min(gx0 + w - 1, (int) Math.ceil(Math.max(ax, bx) + maxRi));
            int z0 = Math.max(gz0, (int) Math.floor(Math.min(az, bz) - maxRi));
            int z1 = Math.min(gz0 + h - 1, (int) Math.ceil(Math.max(az, bz) + maxRi));
            double ex = bx - ax, ez = bz - az;
            double len2 = ex * ex + ez * ez;
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    double px = x + 0.5, pz = z + 0.5;
                    double t = len2 <= 1.0e-9 ? 0.0 : ((px - ax) * ex + (pz - az) * ez) / len2;
                    t = clamp(t, 0.0, 1.0);
                    double qx = px - (ax + ex * t);
                    double qz = pz - (az + ez * t);
                    double r = rr[i] + (rr[i + 1] - rr[i]) * t;
                    double d2 = qx * qx + qz * qz;
                    if (d2 >= r * r) {
                        continue;
                    }
                    double cross = Math.sqrt(1.0 - d2 / (r * r));
                    double hn = height * (0.42 + 0.58 * cross);
                    int idx = (x - gx0) * h + (z - gz0);
                    if (hn > added[idx]) {
                        added[idx] = (float) hn;
                    }
                }
            }
        }
        return new FlowPath(gx0, gz0, w, h, added);
    }

    private FlowSite flowSiteAt(long cx, long cz) {
        long key = pack(cx, cz);
        Optional<FlowSite> cached = this.flowCache.get(key);
        if (cached == null) {
            if (this.flowCache.size() > CACHE_LIMIT) {
                this.flowCache.clear();
            }
            cached = Optional.ofNullable(this.computeFlow(cx, cz));
            this.flowCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private FlowSite computeFlow(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, FLOW_SALT, cellX, cellZ), 0x2545F491L, 0L, 0L));
        if (rng.nextDouble() > 0.42) {
            return null;
        }
        double cx = cellX * FLOW_CELL + FLOW_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
        double cz = cellZ * FLOW_CELL + FLOW_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
        double length = 32.0 + rng.nextDouble() * 36.0;
        if (this.borderGrid > 0 && !this.combinedVolcanoLowBiomeAt(cx, cz)) {
            return null;
        }
        if (this.volcanoHeightAt((int) Math.floor(cx), (int) Math.floor(cz)) > 0.3
            || this.ridgeHeightAt((int) Math.floor(cx), (int) Math.floor(cz)) > 0.3) {
            return null;
        }
        double angle = rng.nextDouble() * Math.PI * 2.0;
        double bendAmp = 0.25 + rng.nextDouble() * 0.35;
        double phase = rng.nextDouble() * Math.PI * 2.0;
        double width = 1.7 + rng.nextDouble() * 1.2;
        double height = 1.3 + rng.nextDouble() * 1.3;
        int samples = 17;
        double[] fx = new double[samples];
        double[] fz = new double[samples];
        double[] rr = new double[samples];
        double x = cx, z = cz;
        for (int i = 0; i < samples; i++) {
            double t = i / (double) (samples - 1);
            double a = angle + bendAmp * Math.sin(Math.PI * t) * 1.5 + 0.15 * Math.sin(2.4 * Math.PI * t + phase);
            double dist = (t - 0.5) * length;
            fx[i] = cx + Math.cos(a) * dist + Math.cos(angle) * 0.0;
            fz[i] = cz + Math.sin(a) * dist;
            rr[i] = width * (0.65 + 0.35 * Math.sin(Math.PI * t) + 0.14 * Math.sin(t * 9.0 + phase));
        }
        FlowPath path = buildFlowPath(fx, fz, rr, height);
        return path == null ? null : new FlowSite(path);
    }

    private double flowHeightAt(int x, int z) {
        double best = 0.0;
        long fx0 = Math.floorDiv(x, FLOW_CELL);
        long fz0 = Math.floorDiv(z, FLOW_CELL);
        for (long cx = fx0 - 1; cx <= fx0 + 1; cx++) {
            for (long cz = fz0 - 1; cz <= fz0 + 1; cz++) {
                FlowSite fs = this.flowSiteAt(cx, cz);
                if (fs != null) {
                    float h = fs.path.heightAt(x, z);
                    if (h > best) {
                        best = h;
                    }
                }
            }
        }
        long vx0 = Math.floorDiv(x, VOLCANO_CELL);
        long vz0 = Math.floorDiv(z, VOLCANO_CELL);
        for (long cx = vx0 - 1; cx <= vx0 + 1; cx++) {
            for (long cz = vz0 - 1; cz <= vz0 + 1; cz++) {
                VolcanoSite vs = this.volcanoSiteAt(cx, cz);
                if (vs != null) {
                    for (FlowPath path : vs.flows) {
                        if (path.touches(x, z, x, z)) {
                            float h = path.heightAt(x, z);
                            if (h > best) {
                                best = h;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    // =============================================================================================
    // Exterior spires
    // =============================================================================================

    private SpireSite spireSiteAt(long cx, long cz) {
        long key = pack(cx, cz);
        Optional<SpireSite> cached = this.spireCache.get(key);
        if (cached == null) {
            if (this.spireCache.size() > CACHE_LIMIT) {
                this.spireCache.clear();
            }
            cached = Optional.ofNullable(this.computeSpire(cx, cz));
            this.spireCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private SpireSite computeSpire(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, SPIRE_SALT, cellX, cellZ), 0x1B873593L, 0L, 0L));
        if (rng.nextDouble() > 0.68) {
            return null;
        }
        double centerX = cellX * SPIRE_CELL + SPIRE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 16.0;
        double centerZ = cellZ * SPIRE_CELL + SPIRE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 16.0;
        if (this.volcanoHeightAt((int) Math.floor(centerX), (int) Math.floor(centerZ)) > 0.5) {
            return null; // volcano flank spires are supplied by the volcano site itself
        }
        if (this.ridgeHeightAt((int) Math.floor(centerX), (int) Math.floor(centerZ)) > 0.8) {
            return null;
        }
        double kRoll = rng.nextDouble();
        int kind = kRoll < 0.56 ? SPIRE_NEEDLE : (kRoll < 0.80 ? SPIRE_PILLAR : SPIRE_BLADE);
        double h;
        double rad;
        double zAspect = 0.0;
        if (kind == SPIRE_PILLAR) {
            h = 6.0 + rng.nextDouble() * 16.0;
            rad = 2.0 + rng.nextDouble() * 2.0;
            zAspect = 0.80 + rng.nextDouble() * 0.20;
        } else if (kind == SPIRE_BLADE) {
            h = 9.0 + rng.nextDouble() * 18.0;
            rad = 2.0 + rng.nextDouble() * 1.8;
            zAspect = 0.42 + rng.nextDouble() * 0.22;
        } else {
            double hRoll = rng.nextDouble();
            h = hRoll < 0.60 ? 5.0 + rng.nextDouble() * 7.0
                : (hRoll < 0.90 ? 12.0 + rng.nextDouble() * 10.0 : 22.0 + rng.nextDouble() * 14.0);
            rad = 0.58 + h * 0.038 + rng.nextDouble() * 0.28;
        }
        double angle = rng.nextDouble() * Math.PI;
        double baseH = this.spireBaseHeightAt(centerX, centerZ);
        // keep spires out of pond water centers
        double[] outS = new double[1];
        long pcx = Math.floorDiv((int) Math.floor(centerX), POND_CELL);
        long pcz = Math.floorDiv((int) Math.floor(centerZ), POND_CELL);
        for (long cx = pcx - 1; cx <= pcx + 1; cx++) {
            for (long cz = pcz - 1; cz <= pcz + 1; cz++) {
                PondSite p = this.pondAt(cx, cz);
                if (p != null) {
                    double s = p.shapeDistance(centerX, centerZ);
                    if (s < POND_INFLUENCE * 0.92) {
                        return null;
                    }
                }
            }
        }
        double ba = rng.nextDouble() * Math.PI * 2.0;
        double bend = kind == SPIRE_PILLAR ? 0.010 + rng.nextDouble() * 0.030
            : (kind == SPIRE_BLADE ? 0.018 + rng.nextDouble() * 0.055
                : 0.025 + rng.nextDouble() * 0.085);
        return new SpireSite(centerX, centerZ, rad, h, (int) Math.floor(baseH), angle,
            Math.cos(ba) * bend, Math.sin(ba) * bend, rng.nextDouble() * 6.28, kind, zAspect);
    }

    /** Exterior spire top block y at column (0 if none). */
    public int exteriorSpireTopAt(int x, int z) {
        int best = 0;
        long cx0 = Math.floorDiv(x, SPIRE_CELL);
        long cz0 = Math.floorDiv(z, SPIRE_CELL);
        for (long cx = cx0 - 1; cx <= cx0 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz0 + 1; cz++) {
                SpireSite s = this.spireSiteAt(cx, cz);
                if (s != null) {
                    int top = s.topAt(x, z);
                    if (top > best) {
                        best = top;
                    }
                }
            }
        }
        long vx0 = Math.floorDiv(x, VOLCANO_CELL);
        long vz0 = Math.floorDiv(z, VOLCANO_CELL);
        for (long cx = vx0 - 1; cx <= vx0 + 1; cx++) {
            for (long cz = vz0 - 1; cz <= vz0 + 1; cz++) {
                VolcanoSite vs = this.volcanoSiteAt(cx, cz);
                if (vs != null) {
                    for (SpireSite s : vs.flankSpires) {
                        int top = s.topAt(x, z);
                        if (top > best) {
                            best = top;
                        }
                    }
                }
            }
        }
        return best;
    }

    // =============================================================================================
    // Column planning
    // =============================================================================================

    public record ColumnPlan(
        double baseHeight,
        int groundTop,
        int exteriorTop,
        int topSolid,
        int spireTop,
        int interiorSpireTop,
        int fluidLevel,
        int fluidType,
        int[] airLow,
        int[] airHigh,
        boolean interior,
        boolean volcanicRock,
        boolean benchTop,
        int flowCrustDepth,
        boolean hollow,
        boolean rampSlab
    ) {
        public boolean inAir(int y) {
            for (int i = 0; i < this.airLow.length; i++) {
                if (y >= this.airLow[i] && y <= this.airHigh[i]) {
                    return true;
                }
            }
            return false;
        }
    }

    private int roofShellNoise(VolcanoSite site, int x, int z) {
        double n = VolcanoField.this.noise.noise2(x * 0.055 + site.phaseRoofX, z * 0.055 + site.phaseRoofZ);
        return 8 + (int) Math.floor(1.8 * (0.5 + 0.5 * n));
    }

    private int interiorPoolDepth(VolcanoSite site, int x, int z, int tier, int floorBlockY) {
        if (site.interiorGroundAbsHalf(x, z) != Integer.MIN_VALUE) {
            return 0; // keep water pools on the flat tier floor, never inside ramped terraced mounds
        }
        if (site.localD(x, z) < site.craterR + 0.03) {
            return 0; // keep crater area dry below the lava lake (rock seal)
        }
        for (EntranceTunnel en : site.entrances) {
            if (en == null) {
                continue;
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (en.covers(x + dx, z + dz)) {
                        return 0; // keep interior pools clear of entrance tunnels (no water leaking into passages)
                    }
                }
            }
        }
        if (site.poolNoise(x, z) < 0.27) {
            return 0;
        }
        // avoid interior spires and stalactites
        for (SpireSite s : site.interiorSpires) {
            double dx = x + 0.5 - s.centerX, dz = z + 0.5 - s.centerZ;
            double rr = s.radiusX + 1.2;
            if (dx * dx + dz * dz < rr * rr) {
                return 0;
            }
        }
        // all 4 neighbors must belong to this hollow region and have floor tier >= current tier
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int nx = x + d[0], nz = z + d[1];
            double nd = site.localD(nx, nz);
            if (nd >= site.hollowR) {
                continue; // rock/shell outside hollow contains water
            }
            int nt = site.interiorTier(nx, nz);
            if (site.tierY[nt] < floorBlockY) {
                return 0;
            }
            // if neighbor is a different tier and lower (shouldn't happen after check); also require it is actually hollow
            int roughExterior = (int) Math.floor(site.exteriorApprox(nx, nz));
            int ceilB = roughExterior - roofShellNoise(site, nx, nz) + 1;
            if (ceilB < site.tierY[nt] + 4) {
                // neighbor not hollow -> solid rock (safe)
                continue;
            }
        }
        double pn = site.poolNoise(x, z);
        return pn > 0.46 ? 2 : 1;
    }

    private int interiorSpireTopAt(VolcanoSite site, int x, int z) {
        int best = 0;
        for (SpireSite s : site.interiorSpires) {
            int top = s.topAt(x, z);
            if (top > best) {
                best = top;
            }
        }
        return best;
    }

    public ColumnPlan planColumn(int x, int z) {
        // dominant volcano
        VolcanoSite dominant = null;
        double domH = 0.0;
        long vx0 = Math.floorDiv(x, VOLCANO_CELL);
        long vz0 = Math.floorDiv(z, VOLCANO_CELL);
        for (long cx = vx0 - 1; cx <= vx0 + 1; cx++) {
            for (long cz = vz0 - 1; cz <= vz0 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s != null) {
                    double h = s.profileHeight(x, z);
                    if (h > domH) {
                        domH = h;
                        dominant = s;
                    }
                }
            }
        }
        double ridgeH = this.ridgeHeightAt(x, z);
        double exterior = this.borderGrid > 0 ? this.baseHeight(x, z)
            : this.lowBase(x, z) + Math.max(domH, ridgeH);
        double[] outS = new double[1];
        PondSite pond = this.activePond(x, z, outS);
        double pondS = outS[0];
        double noFlow = pond != null ? pond.adjustHeight(exterior, pondS) : exterior;
        double flowH = (pond == null || pondS >= POND_INFLUENCE) ? this.flowHeightAt(x, z) : 0.0;
        double height = noFlow + flowH;
        int noFlowFloor = (int) Math.floor(noFlow);
        int terrainFloor = (int) Math.floor(height);
        int flowCrust = Math.max(0, terrainFloor - noFlowFloor);
        if (flowH > 0.15 && flowCrust == 0) {
            flowCrust = 1;
            terrainFloor = Math.max(terrainFloor, noFlowFloor + 1);
        }

        // entrance tunnels (any nearby volcano site)
        EntranceTunnel tunnel = null;
        VolcanoSite tunnelSite = null;
        for (long cx = vx0 - 1; cx <= vx0 + 1 && tunnel == null; cx++) {
            for (long cz = vz0 - 1; cz <= vz0 + 1 && tunnel == null; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                for (EntranceTunnel en : s.entrances) {
                    if (en != null && en.covers(x, z)) {
                        tunnel = en;
                        tunnelSite = s;
                        break;
                    }
                }
            }
        }

        int groundTop;
        int exteriorTop;
        int topSolid;
        int fluidLevel = Integer.MIN_VALUE;
        int fluidType = FLUID_NONE;
        int spireTop = 0;
        int interiorSpireTop = 0;
        boolean interior = false;
        boolean volcanicRock = false;
        boolean benchTop = false;
        boolean hollow = false;
        boolean rampSlab = false;
        List<int[]> spans = new ArrayList<>();

        // pond water (only lowland, no volcano hollow)
        boolean pondWater = false;
        if (pond != null && pondS < POND_INFLUENCE && terrainFloor < pond.waterLevel && domH <= 0.05) {
            pondWater = true;
        }

        // crater lava lake (closed summit crater; may sit above a hollow interior with a rock seal between)
        boolean craterLava = false;
        if (dominant != null && domH > 0.0) {
            double d = dominant.localD(x, z);
            if (d < dominant.craterR && terrainFloor < dominant.lavaY) {
                craterLava = true;
            }
        }

        if (dominant != null && domH > 0.0) {
            double d = dominant.localD(x, z);
            if (d < dominant.hollowR) {
                int tier = dominant.interiorTier(x, z);
                int floorBlock = dominant.tierY[tier];
                int roofBlocks = this.roofShellNoise(dominant, x, z);
                int ceilY = terrainFloor - roofBlocks + 1;
                if (ceilY >= floorBlock + 4) {
                    hollow = true;
                    interior = true;
                    int poolDepth = craterLava ? 0
                        : this.interiorPoolDepth(dominant, x, z, tier, floorBlock);
                    int absHalf = poolDepth == 0 ? dominant.interiorGroundAbsHalf(x, z) : Integer.MIN_VALUE;
                    if (absHalf != Integer.MIN_VALUE) {
                        int maxGround = ceilY - 4;
                        int gh = absHalf / 2;
                        if (gh > maxGround) {
                            absHalf = maxGround * 2;
                        }
                        groundTop = absHalf / 2;
                        rampSlab = (absHalf & 1) != 0;
                    } else {
                        groundTop = floorBlock - poolDepth;
                        rampSlab = false;
                    }
                    exteriorTop = terrainFloor;
                    if (craterLava) {
                        fluidType = FLUID_LAVA;
                        fluidLevel = dominant.lavaY;
                    } else if (poolDepth > 0) {
                        fluidType = FLUID_WATER;
                        fluidLevel = floorBlock;
                    }
                    int airStart = poolDepth > 0 ? floorBlock + 1 : groundTop + 1;
                    spans.add(new int[]{airStart, ceilY - 1});
                    interiorSpireTop = this.interiorSpireTopAt(dominant, x, z);
                    if (interiorSpireTop > groundTop && interiorSpireTop >= ceilY) {
                        interiorSpireTop = Math.max(groundTop, ceilY - 2);
                    }
                    if (interiorSpireTop <= groundTop) {
                        interiorSpireTop = 0;
                    }
                    volcanicRock = true;
                } else {
                    groundTop = terrainFloor;
                    exteriorTop = terrainFloor;
                }
            } else {
                groundTop = terrainFloor;
                exteriorTop = terrainFloor;
            }
        } else {
            groundTop = terrainFloor;
            exteriorTop = terrainFloor;
        }

        if (!hollow) {
            if (pondWater) {
                fluidType = FLUID_WATER;
                fluidLevel = pond.waterLevel;
                groundTop = terrainFloor;
                exteriorTop = terrainFloor;
            } else {
                if (craterLava) {
                    fluidType = FLUID_LAVA;
                    fluidLevel = dominant.lavaY;
                    groundTop = terrainFloor;
                    exteriorTop = terrainFloor;
                }
                // volcano exterior rock/soil flags
                if (dominant != null && domH > 2.0) {
                    volcanicRock = true;
                    double d = dominant.localD(x, z);
                    if (d > dominant.rimR) {
                        double q = clamp((d - dominant.rimR) / (1.0 - dominant.rimR), 0.0, 1.0);
                        double s = q * 6.0;
                        int k = (int) Math.floor(s);
                        double f = s - k;
                        benchTop = q < 0.999 && f < 0.68;
                    }
                } else if (ridgeH > 0.8) {
                    volcanicRock = true;
                }
            }
        }

        // entrance tunnel carving
        if (tunnel != null) {
            int tFloorAir = tunnel.floorAirAt(x, z);
            int tCeilAir = tunnel.ceilAirAt(x, z);
            if (!hollow) {
                // tunnel through exterior ground
                if (tFloorAir <= exteriorTop) {
                    int high = Math.min(tCeilAir, exteriorTop);
                    if (high >= tFloorAir) {
                        spans.add(new int[]{tFloorAir, high});
                        groundTop = tFloorAir - 1;
                        volcanicRock = true;
                        interior = false;
                        hollow = false;
                        if (fluidType == FLUID_WATER && fluidLevel >= tFloorAir) {
                            // tunnel cuts into water; skip leaking slots by keeping water outside
                        }
                    }
                }
            } else {
                int interiorFloorBlock = (hollow && fluidType == FLUID_WATER) ? fluidLevel : groundTop;
                int low = Math.max(tFloorAir, interiorFloorBlock + 1);
                int high = Math.min(tCeilAir, exteriorTop);
                if (high >= low) {
                    spans.add(new int[]{low, high});
                }
            }
            // keep spires away from the entrance corridor
            spireTop = 0;
        } else {
            spireTop = this.exteriorSpireTopAt(x, z);
        }
        if (hollow) {
            topSolid = Math.max(exteriorTop, spireTop);
        } else if (fluidType != FLUID_NONE) {
            topSolid = Math.max(exteriorTop, spireTop);
        } else {
            topSolid = Math.max(Math.max(groundTop, exteriorTop), spireTop);
        }
        int[] merged = mergeSpans(spans);
        int[] lows = new int[merged.length / 2];
        int[] highs = new int[merged.length / 2];
        for (int i = 0; i < lows.length; i++) {
            lows[i] = merged[i * 2];
            highs[i] = merged[i * 2 + 1];
        }
        return new ColumnPlan(exterior, groundTop, exteriorTop, topSolid, spireTop, interiorSpireTop,
            fluidLevel, fluidType, lows, highs, interior, volcanicRock, benchTop, flowCrust, hollow, rampSlab);
    }

    private static int[] mergeSpans(List<int[]> spans) {
        if (spans.isEmpty()) {
            return new int[0];
        }
        spans.sort((a, b) -> Integer.compare(a[0], b[0]));
        List<int[]> out = new ArrayList<>();
        int lo = spans.get(0)[0];
        int hi = spans.get(0)[1];
        for (int i = 1; i < spans.size(); i++) {
            int[] s = spans.get(i);
            if (s[0] <= hi + 1) {
                hi = Math.max(hi, s[1]);
            } else {
                out.add(new int[]{lo, hi});
                lo = s[0];
                hi = s[1];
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

    // =============================================================================================
    // Terrain materials
    // =============================================================================================

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || hashRoll(this.seed ^ 0x19B0A7L, x, y, z) < 0.55 ? BEDROCK : STONE;
        }
        int fluidLevel = plan.fluidLevel();
        int limit = Math.max(plan.topSolid(), fluidLevel == Integer.MIN_VALUE ? plan.topSolid() : fluidLevel);
        if (y > limit) {
            return AIR;
        }
        if (plan.interiorSpireTop() > plan.groundTop() && y > plan.groundTop()
            && y <= plan.interiorSpireTop()) {
            return this.spireMaterial(x, y, z, plan.groundTop(), plan.interiorSpireTop());
        }
        if (plan.inAir(y)) {
            return AIR;
        }
        if (y <= plan.groundTop()) {
            return this.groundMaterial(plan, x, y, z);
        }
        if (plan.hollow()) {
            if (y <= plan.exteriorTop()) {
                if (plan.fluidType() == FLUID_WATER && y <= fluidLevel) {
                    return WATER;
                }
                return this.aboveGroundMaterial(plan, x, y, z);
            }
            if (plan.spireTop() > plan.exteriorTop() && y <= plan.spireTop()) {
                return this.spireMaterial(x, y, z, plan.exteriorTop(), plan.spireTop());
            }
            if (plan.fluidType() == FLUID_LAVA && y <= fluidLevel) {
                return LAVA;
            }
            return AIR;
        }
        if (plan.spireTop() > plan.exteriorTop() && y > plan.exteriorTop() && y <= plan.spireTop()) {
            return this.spireMaterial(x, y, z, plan.exteriorTop(), plan.spireTop());
        }
        if (plan.fluidType() != FLUID_NONE && y <= fluidLevel) {
            return plan.fluidType() == FLUID_LAVA ? LAVA : WATER;
        }
        if (y <= plan.exteriorTop()) {
            return this.aboveGroundMaterial(plan, x, y, z);
        }
        return AIR;
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop() - y;
        if (plan.flowCrustDepth() > 0 && depth < plan.flowCrustDepth() && !plan.interior()
            && plan.exteriorTop() == plan.groundTop()) {
            return this.flowMaterial(x, y, z, depth);
        }
        if (plan.interior()) {
            return this.interiorGroundMaterial(plan, x, y, z, depth);
        }
        if (plan.volcanicRock()) {
            return this.rockGroundMaterial(plan, x, y, z, depth);
        }
        return this.lowlandGroundMaterial(plan, x, y, z, depth);
    }

    private int aboveGroundMaterial(ColumnPlan plan, int x, int y, int z) {
        if (plan.flowCrustDepth() > 0
            && y > plan.exteriorTop() - plan.flowCrustDepth() && plan.spireTop() <= plan.exteriorTop()) {
            return this.flowMaterial(x, y, z, plan.exteriorTop() - y);
        }
        // Exterior roof/ground top block is crack-free rock; deeper cliff/roof strata carry magma veins.
        return this.rockStrataMaterial(x, y, z, y < plan.exteriorTop());
    }

    private int flowMaterial(int x, int y, int z, int depth) {
        if (depth <= 0) {
            double crest = this.noise.noise2(x * 0.075 + 3.1, z * 0.075 - 8.4)
                + 0.35 * this.noise.noise2(x * 0.20 - 5.2, z * 0.20 + 4.7);
            if (crest > 0.22 && hashRoll(this.seed ^ 0x51F0A7L, x, 0, z) < 0.72) {
                return MAGMA;
            }
            int pick = (int) (hashRoll(this.seed ^ 0x71A0B3L, x, depth, z) * 5);
            return pick <= 2 ? BLACKSTONE : (pick == 3 ? BASALT : SMOOTH_BASALT);
        }
        int pick = (int) (hashRoll(this.seed ^ 0x51F0A7L, x, depth, z) * 5);
        return pick <= 1 ? BLACKSTONE : (pick == 2 ? BASALT : (pick == 3 ? POLISHED_BLACKSTONE : SMOOTH_BASALT));
    }

    private int rockGroundMaterial(ColumnPlan plan, int x, int y, int z, int depth) {
        if (depth <= 0) {
            if (plan.benchTop()) {
                double soil = this.noise.noise2(x * 0.060 + 21.7, z * 0.060 - 13.4);
                if (soil > 0.26) {
                    return this.soilTopMaterial(x, z);
                }
            }
            int rock = this.rockStrataMaterial(x, y, z, false);
            if (rock == MAGMA) {
                return MAGMA;
            }
            return rock;
        }
        if (depth <= 3 && plan.benchTop()) {
            double soil = this.noise.noise2(x * 0.060 + 21.7, z * 0.060 - 13.4);
            if (soil > 0.26) {
                int p = (depth + (int) (hashRoll(this.seed ^ 0x2222L, x, depth, z) * 3)) % 3;
                return p == 0 ? COARSE_DIRT : (p == 1 ? SOUL_SOIL : GRAVEL);
            }
        }
        return this.rockStrataMaterial(x, y, z, true);
    }

    private int soilTopMaterial(int x, int z) {
        double n = this.noise.noise2(x * 0.085 + 11.1, z * 0.085 - 6.3);
        if (n > 0.34) {
            return GRASS;
        }
        if (n > 0.14) {
            return COARSE_DIRT;
        }
        if (n > -0.06) {
            return PODZOL;
        }
        if (n > -0.28) {
            return SOUL_SOIL;
        }
        return GRAVEL;
    }

    private int lowlandGroundMaterial(ColumnPlan plan, int x, int y, int z, int depth) {
        if (depth <= 0) {
            double broad = this.noise.noise2(x * 0.032 + 4.1, z * 0.032 - 9.7);
            double patch = this.noise.noise2(x * 0.058 - 13.2, z * 0.058 + 6.6);
            if (broad > 0.20) {
                return patch > 0.24 ? COARSE_DIRT : (patch < -0.30 ? PODZOL : GRASS);
            }
            if (broad > -0.05) {
                return patch > 0.26 ? PODZOL : (patch < -0.28 ? SOUL_SOIL : GRASS);
            }
            if (broad > -0.30) {
                return patch > 0.16 ? SOUL_SOIL : (patch < -0.18 ? COARSE_DIRT : GRASS);
            }
            if (broad > -0.48) {
                return patch > 0.08 ? COARSE_DIRT : SOUL_SOIL;
            }
            return patch < -0.14 ? GRAVEL : BASALT;
        }
        if (depth <= 2) {
            double n = this.noise.noise2(x * 0.06 + 7.3, z * 0.06 - 2.9);
            if (n > 0.25) {
                return GRAVEL;
            }
            if (n > -0.10) {
                return COARSE_DIRT;
            }
            if (n > -0.38) {
                return SOUL_SOIL;
            }
            return BASALT;
        }
        if (depth <= 4) {
            int pick = (int) (hashRoll(this.seed ^ 0x3131L, x, depth, z) * 4);
            return pick == 0 ? DIRT : (pick == 1 ? GRAVEL : (pick == 2 ? BASALT : TUFF));
        }
        return this.rockStrataMaterial(x, y, z, true);
    }

    private int interiorGroundMaterial(ColumnPlan plan, int x, int y, int z, int depth) {
        if (depth <= 0) {
            if (plan.fluidType() != FLUID_NONE) {
                return this.noise.noise2(x * 0.09 + 4.4, z * 0.09 - 8.1) > -0.10 ? SOUL_SOIL : MUD;
            }
            double soil = this.noise.noise2(x * 0.055 + 31.2, z * 0.055 - 17.8);
            if (soil > 0.22) {
                int top = this.soilTopMaterial(x, z);
                return top == GRAVEL ? SOUL_SOIL : top;
            }
            double rock = this.noise.noise2(x * 0.085 - 5.2, z * 0.085 + 9.4);
            if (rock > 0.30) {
                return BLACKSTONE;
            }
            if (rock > 0.0) {
                return BASALT;
            }
            if (rock > -0.35) {
                return SMOOTH_BASALT;
            }
            return DEEPSLATE;
        }
        if (depth <= 2) {
            if (hashRoll(this.seed ^ 0x77A1L, x, y, z) < 0.025) {
                return GLOWSTONE; // ember flecks embedded in terrace/riser rock, lighting the lower interior
            }
            double n = this.noise.noise2(x * 0.065 + 9.7, z * 0.065 - 4.1);
            return n > 0.12 ? BASALT : (n > -0.25 ? BLACKSTONE : SMOOTH_BASALT);
        }
        return this.rockStrataMaterial(x, y, z, true);
    }
    private static final int[] STRATA = {BLACKSTONE, BASALT, SMOOTH_BASALT, POLISHED_BLACKSTONE, DEEPSLATE,
        TUFF, BLACKSTONE, BASALT, DEEPSLATE, POLISHED_BLACKSTONE_BRICKS};

    private int rockStrataMaterial(int x, int y, int z, boolean withCracks) {
        double band = y * 0.9 + 2.8 * this.noise.noise2(x * 0.016 + 5.7, z * 0.016 - 2.1)
            + 0.9 * this.noise.noise2(x * 0.050 - 8.3, z * 0.050 + 3.9);
        int idx = Math.floorMod((int) Math.floor(band), 12);
        int base = STRATA[Math.floorMod(idx, STRATA.length)];
        if (!withCracks) {
            return base;
        }
        if (this.noise.noise2(x * 0.023 + 17.3, z * 0.023 - 9.1) > 0.03) {
            double crackN = this.noise.noise2(x * 0.060 + 4.1 + y * 0.018, z * 0.060 - 7.7 - y * 0.012);
            double crack2 = this.noise.noise2(x * 0.140 - 11.3 - y * 0.025, z * 0.140 + 2.6 + y * 0.020);
            double width = 0.010 + 0.007 * (0.5 + 0.5 * this.noise.noise2(x * 0.02 + 9.0, z * 0.02 - 3.0));
            if (Math.abs(crackN) < width || (Math.abs(crack2) < width * 0.55
                && this.noise.noise2(x * 0.045 + 1.7, z * 0.045 + 7.1) > 0.18)) {
                return MAGMA;
            }
        }
        return base;
    }

    private int spireMaterial(int x, int y, int z, int baseY, int topY) {
        int rel = y - baseY;
        int height = Math.max(1, topY - baseY);
        if (rel >= height) {
            return (hashRoll(this.seed ^ 0x5712EL, x, 0, z) < 0.5) ? POLISHED_BLACKSTONE : DEEPSLATE;
        }
        double frac = rel / (double) height;
        int pick = (int) (hashRoll(this.seed ^ 0x9911C0L, x, y, z) * 10);
        if (frac > 0.78) {
            return pick <= 4 ? DEEPSLATE : (pick <= 8 ? POLISHED_BLACKSTONE : BASALT);
        }
        if (pick <= 4) {
            return BLACKSTONE;
        }
        if (pick <= 7) {
            return BASALT;
        }
        if (pick <= 9) {
            return DEEPSLATE;
        }
        return TUFF;
    }

    // =============================================================================================
    // Generator helper queries (entrance slabs, stalactites, glow spots)
    // =============================================================================================

    public List<EntranceSlab> entranceSlabsNear(int minX, int minZ, int maxX, int maxZ) {
        List<EntranceSlab> out = new ArrayList<>();
        long cx0 = Math.floorDiv(minX, VOLCANO_CELL);
        long cx1 = Math.floorDiv(maxX, VOLCANO_CELL);
        long cz0 = Math.floorDiv(minZ, VOLCANO_CELL);
        long cz1 = Math.floorDiv(maxZ, VOLCANO_CELL);
        for (long cx = cx0 - 1; cx <= cx1 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz1 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                for (EntranceTunnel en : s.entrances) {
                    if (en == null) {
                        continue;
                    }
                    int x0 = Math.max(minX, en.gridMinX);
                    int x1 = Math.min(maxX, en.gridMinX + en.gridW - 1);
                    int z0 = Math.max(minZ, en.gridMinZ);
                    int z1 = Math.min(maxZ, en.gridMinZ + en.gridH - 1);
                    for (int x = x0; x <= x1; x++) {
                        for (int z = z0; z <= z1; z++) {
                            int idx = (x - en.gridMinX) * en.gridH + (z - en.gridMinZ);
                            if (en.slab[idx] && en.floorAir[idx] >= 0) {
                                int style = (int) (hashRoll(this.seed ^ 0x51AB5L, x, 0, z) * 3);
                                out.add(new EntranceSlab(x, en.floorAir[idx], z, style));
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    public List<StalactiteSpot> stalactitesNear(int minX, int minZ, int maxX, int maxZ) {
        List<StalactiteSpot> out = new ArrayList<>();
        long cx0 = Math.floorDiv(minX, VOLCANO_CELL);
        long cx1 = Math.floorDiv(maxX, VOLCANO_CELL);
        long cz0 = Math.floorDiv(minZ, VOLCANO_CELL);
        long cz1 = Math.floorDiv(maxZ, VOLCANO_CELL);
        for (long cx = cx0 - 1; cx <= cx1 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz1 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                for (StalactiteSpot sp : s.stalactites) {
                    if (sp.x >= minX && sp.x <= maxX && sp.z >= minZ && sp.z <= maxZ) {
                        out.add(sp);
                    }
                }
            }
        }
        return out;
    }

    public List<TreeSpot> treeSpotsNear(int minX, int minZ, int maxX, int maxZ) {
        List<TreeSpot> out = new ArrayList<>();
        int margin = 10;
        long cx0 = Math.floorDiv(minX - margin, VOLCANO_CELL);
        long cx1 = Math.floorDiv(maxX + margin, VOLCANO_CELL);
        long cz0 = Math.floorDiv(minZ - margin, VOLCANO_CELL);
        long cz1 = Math.floorDiv(maxZ + margin, VOLCANO_CELL);
        for (long cx = cx0 - 1; cx <= cx1 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz1 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                for (TreeSpot t : s.trees) {
                    if (t.x + 10 >= minX && t.x - 10 <= maxX && t.z + 10 >= minZ && t.z - 10 <= maxZ) {
                        out.add(t);
                    }
                }
            }
        }
        return out;
    }

    public List<GlowSpot> glowSpotsNear(int minX, int minZ, int maxX, int maxZ) {
        List<GlowSpot> out = new ArrayList<>();
        long cx0 = Math.floorDiv(minX, VOLCANO_CELL);
        long cx1 = Math.floorDiv(maxX, VOLCANO_CELL);
        long cz0 = Math.floorDiv(minZ, VOLCANO_CELL);
        long cz1 = Math.floorDiv(maxZ, VOLCANO_CELL);
        for (long cx = cx0 - 1; cx <= cx1 + 1; cx++) {
            for (long cz = cz0 - 1; cz <= cz1 + 1; cz++) {
                VolcanoSite s = this.volcanoSiteAt(cx, cz);
                if (s == null) {
                    continue;
                }
                for (GlowSpot g : s.glowSpots) {
                    if (g.x >= minX && g.x <= maxX && g.z >= minZ && g.z <= maxZ) {
                        out.add(g);
                    }
                }
            }
        }
        return out;
    }

    // =============================================================================================
    // Commands / landmarks
    // =============================================================================================

    public record Landmark(double x, double z, int rimTop, int radius, double entranceX, double entranceZ) {
    }

    public Landmark nearestVolcano(double x, double z, int cellRadius) {
        long cx0 = Math.floorDiv((long) Math.floor(x), VOLCANO_CELL);
        long cz0 = Math.floorDiv((long) Math.floor(z), VOLCANO_CELL);
        int r = Math.max(0, cellRadius);
        Landmark best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                VolcanoSite s = this.volcanoSiteAt(cx0 + dx, cz0 + dz);
                if (s == null) {
                    continue;
                }
                double d = Math.hypot(s.centerX - x, s.centerZ - z);
                if (d < bestD) {
                    bestD = d;
                    int rimTop = (int) Math.floor(s.baseY + s.height);
                    double ex = s.entrances[0] != null ? s.entrances[0].startX + 0.5 : s.centerX;
                    double ez = s.entrances[0] != null ? s.entrances[0].startZ + 0.5 : s.centerZ;
                    best = new Landmark(s.centerX, s.centerZ, rimTop, (int) Math.round(s.radius), ex, ez);
                }
            }
        }
        return best;
    }

    // =============================================================================================
    // Helpers
    // =============================================================================================

    private static long pack(long a, long b) {
        return (a << 32) ^ (b & 0xFFFFFFFFL);
    }

    static long mix(long seed, long salt, long a, long b) {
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
