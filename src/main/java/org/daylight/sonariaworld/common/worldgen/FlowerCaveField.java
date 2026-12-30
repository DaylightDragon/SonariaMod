package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the Flower Cave biome.
 *
 * <p>Each complex is a merged cluster of mossy rock domes: a large main dome, 2-3 leaning/overlapping satellite
 * domes, thick rounded connector arches, leaning exterior rock columns and a wide low apron/courtyard spilling out on
 * the entrance side. Everything is domain-warped and smooth-unioned per column into vertical solid intervals, carved
 * by large 3D-noise holes plus explicit arched entrances, side windows and roof oculi. Inside the main dome there is
 * a walkable green cavern floor with gentle height changes, a sunken pond, an open grass/moss contour-ring second
 * floor balcony with a wide central opening and stairwell/atrium gaps, and a helical spiral stair around a pillar. A shallow lagoon with rock reef
 * spires sits beside the complex; occasional complexes add a waterfall pouring from the roof oculus into the pond.</p>
 *
 * <p>All geometry is deterministic, chunk-boundary safe and computed per column, so combined-world chunks routed to
 * the Flower Cave delegate are never sliced by chunk or biome borders.</p>
 */
public final class FlowerCaveField {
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
    public static final int DIRT = 13;
    public static final int COARSE_DIRT = 14;
    public static final int ROOTED_DIRT = 15;
    public static final int GRASS = 16;
    public static final int MOSS = 17;
    public static final int PODZOL = 18;
    public static final int WATER = 19;
    public static final int COBBLED_DEEPSLATE = 20;
    public static final int STONE_SLAB = 21;
    public static final int MOSSY_COBBLESTONE_SLAB = 22;
    public static final int TUFF_SLAB = 23;
    public static final int COBBLED_DEEPSLATE_SLAB = 24;
    public static final int CALCITE = 25;
    public static final int DRIPSTONE = 26;
    public static final int MATERIAL_COUNT = 27;

    // Span kinds stored in ColumnPlan.
    public static final byte SPAN_ROCK = 0;
    public static final byte SPAN_SECOND = 1;
    public static final byte SPAN_STAIR = 2;
    public static final byte SPAN_STAIR_SLAB = 3;
    public static final byte SPAN_PILLAR = 4;
    public static final byte SPAN_APRON = 5;
    public static final byte SPAN_REEF = 6;
    public static final byte SPAN_FLOOR = 7;

    public static final byte DECOR_FLOWER = 0;
    public static final byte DECOR_PALM = 1;
    public static final byte DECOR_CRYSTAL = 2;
    public static final byte DECOR_MUSHROOM = 3;

    /** A deterministic decorative plant/crystal anchor; the generator resolves its support height from the column plan. */
    public record DecorSite(byte type, int x, int z, byte placement, int size, int colorA, int colorB) {
    }

    // Ground surface styles.
    public static final byte STYLE_NORMAL = 0;
    public static final byte STYLE_INTERIOR = 1;
    public static final byte STYLE_WATER_BED = 2;
    public static final byte STYLE_SHORE = 3;

    public static final int COMPLEX_CELL = 352;
    public static final int REEF_CELL = 88;
    public static final double COMPLEX_CHANCE = 0.86;
    public static final double REEF_CHANCE = 0.42;
    private static final int CACHE_LIMIT = 2048;
    private static final double MAX_COMPLEX_REACH = 320.0;
    private static final double MAX_REEF_REACH = 26.0;
    private static final double BORDER_CLEARANCE = 20.0;

    private static final long NOISE_SALT = 0x3B71E5A9L;
    private static final long COMPLEX_SALT = 0x6C29D4B7L;
    private static final long REEF_SALT = 0x1E8F3C65L;

    private static final ConcurrentHashMap<Long, FlowerCaveField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, FlowerCaveField> COMBINED_FEATURE_FIELDS = new ConcurrentHashMap<>();

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<Complex>> complexCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Reef>> reefCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, DecorSite[]> decorCache = new ConcurrentHashMap<>();

    public FlowerCaveField(long seed) {
        this(seed, 0);
    }

    public FlowerCaveField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, NOISE_SALT, 0x4643L, 0x4156L));
    }

    public long seed() {
        return this.seed;
    }

    private static final class Span {
        int lo;
        int hi;
        byte kind;

        Span(int lo, int hi, byte kind) {
            this.lo = lo;
            this.hi = hi;
            this.kind = kind;
        }
    }

    public record ColumnPlan(int groundTop, int topSolid, int waterLevel, int[] spanLow, int[] spanHigh,
                             byte[] spanKind, byte style, boolean interior) {
        public boolean hasSpans() {
            return this.spanLow.length > 0;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Base terrain and combined-world hooks
    // ---------------------------------------------------------------------------------------------

    public static double rawCombinedHeight(long seed, int x, int z) {
        FlowerCaveField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new FlowerCaveField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    public static boolean combinedFeatureIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        FlowerCaveField field = COMBINED_FEATURE_FIELDS.computeIfAbsent(seed,
            s -> new FlowerCaveField(s, 512));
        return field.featureIntersects(minX, minZ, maxX, maxZ);
    }

    private boolean featureIntersects(int minX, int minZ, int maxX, int maxZ) {
        int cx0 = Math.floorDiv((int) Math.floor(minX - MAX_COMPLEX_REACH), COMPLEX_CELL);
        int cx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_COMPLEX_REACH), COMPLEX_CELL);
        int cz0 = Math.floorDiv((int) Math.floor(minZ - MAX_COMPLEX_REACH), COMPLEX_CELL);
        int cz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_COMPLEX_REACH), COMPLEX_CELL);
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                Complex c = this.complexAt(cx, cz);
                if (c != null && circleOverlapsBox(c.centerX, c.centerZ, c.reach + 2.0,
                    minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        int rx0 = Math.floorDiv((int) Math.floor(minX - MAX_REEF_REACH), REEF_CELL);
        int rx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_REEF_REACH), REEF_CELL);
        int rz0 = Math.floorDiv((int) Math.floor(minZ - MAX_REEF_REACH), REEF_CELL);
        int rz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_REEF_REACH), REEF_CELL);
        for (int cx = rx0; cx <= rx1; cx++) {
            for (int cz = rz0; cz <= rz1; cz++) {
                Reef r = this.reefAt(cx, cz);
                if (r != null && circleOverlapsBox(r.centerX, r.centerZ, r.reach + 2.0,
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

    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    double rawBaseHeight(int x, int z) {
        double wx = x + 22.0 * this.fbm2(x * 0.0030 + 5.2, z * 0.0030 - 8.7, 2);
        double wz = z + 22.0 * this.fbm2(x * 0.0030 - 9.4, z * 0.0030 + 6.1, 2);
        double macro = this.fbm2(wx * 0.0040 + 2.1, wz * 0.0040 - 7.3, 3);
        double medium = this.fbm2(wx * 0.0135 - 4.6, wz * 0.0135 + 9.1, 2);
        double detail = this.noise.noise2(wx * 0.045 + 2.7, wz * 0.045 - 6.3);
        return 70.5 + 3.2 * macro + 1.8 * medium + 0.9 * detail;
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

    /** Conservative footprint used to keep shared combined-world rivers from carving Flower Cave landmarks. */
    public boolean protectedColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        int cx = Math.floorDiv(x, COMPLEX_CELL);
        int cz = Math.floorDiv(z, COMPLEX_CELL);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Complex c = this.complexAt(cx + ox, cz + oz);
                if (c != null) {
                    double dx = px - c.centerX;
                    double dz = pz - c.centerZ;
                    double r = c.reach + 1.0;
                    if (dx * dx + dz * dz <= r * r) {
                        return true;
                    }
                }
            }
        }
        int rx = Math.floorDiv(x, REEF_CELL);
        int rz = Math.floorDiv(z, REEF_CELL);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Reef r = this.reefAt(rx + ox, rz + oz);
                if (r != null) {
                    double dx = px - r.centerX;
                    double dz = pz - r.centerZ;
                    double rr = r.reach + 1.0;
                    if (dx * dx + dz * dz <= rr * rr) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Geometry data
    // ---------------------------------------------------------------------------------------------

    public static final class Dome {
        public double ox;
        public double oz;
        public double rx;
        public double rz;
        public double cy;
        public double ryTop;
        public double ryBot;
        public double innerRx;
        public double innerRz;
        public double innerRy;
        public double phase;
        public double phase2;
        public double rotX = 1.0;
        public double rotZ = 0.0;
        public boolean main;
    }

    private static double domeLocalX(Dome d, double dx, double dz) {
        return dx * d.rotX + dz * d.rotZ;
    }

    private static double domeLocalZ(Dome d, double dx, double dz) {
        return -dx * d.rotZ + dz * d.rotX;
    }

    static final class LeaningColumn {
        double bx;
        double bz;
        double lx;
        double lz;
        double refY;
        double topY;
        double radius;
        double capRx;
        double capRz;
        double capRy;
        double capY;
    }

    static final class Connector {
        double x0;
        double z0;
        double x1;
        double z1;
        double cy;
        double radius;
        double halfHeight;
    }

    /** Broad smooth web bridging two adjacent domes into one continuous rock surface (not a narrow tube). */
    static final class Saddle {
        double x0;
        double z0;
        double x1;
        double z1;
        double width;
        double topA;
        double topB;
        double bulge;
    }

    static final class Corridor {
        double x0;
        double z0;
        double x1;
        double z1;
        double radius;
        double archHeight;
    }

    static final class CutEllipsoid {
        double x;
        double y;
        double z;
        double rx;
        double ry;
        double rz;
        double angle;
    }

    static final class RoofHole {
        double ox;
        double oz;
        double radius;
        boolean main;
    }

    static final class Reef {
        final long cellX;
        final long cellZ;
        final double centerX;
        final double centerZ;
        final double reach;
        final int topEstimate;
        final PrimitiveSculpt.Prim[] prims;
        final PrimitiveSculpt.Cut[] cuts;
        final double wxPhase;
        final double wzPhase;
        final double warpAmp;

        Reef(long cellX, long cellZ, double centerX, double centerZ, double reach, int topEstimate,
             PrimitiveSculpt.Prim[] prims, PrimitiveSculpt.Cut[] cuts, double wxPhase, double wzPhase,
             double warpAmp) {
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

    public static final class Complex {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double reach;
        public final int topEstimate;
        public final int floorY;
        public final int secondFloorY;
        public final int mainTopY;
        public final boolean forced;
        public final int rise;
        public final double scale;
        public final int baseGround;
        public final Dome[] domes;
        public final LeaningColumn[] columns;
        public final Connector[] connectors;
        public final Saddle[] saddles;
        public final Corridor[] corridors;
        public final CutEllipsoid[] windows;
        public final RoofHole[] roofHoles;
        public final double warpAmp;
        public final double wxPhase;
        public final double wzPhase;
        public final double entranceAngle;
        public final double encX0;
        public final double encZ0;
        public final double encX1;
        public final double encZ1;
        public final double encRadius;
        public final double encCy;
        public final double encRy;
        public final boolean hasPond;
        public final double pondOx;
        public final double pondOz;
        public final double pondRx;
        public final double pondRz;
        public final double stairOx;
        public final double stairOz;
        public final double pillarR;
        public final double stairOuterR;
        public final double stairHoleR;
        public final double stairStartAngle;
        public final double atriumOx;
        public final double atriumOz;
        public final double atriumR;
        public final boolean hasWaterfall;
        public final boolean hasLagoon;
        public final double lagoonOx;
        public final double lagoonOz;
        public final double lagoonRx;
        public final double lagoonRz;
        public final int lagoonWaterY;
        public final Reef[] reefs;
        public final double apronRx;
        public final double apronRz;
        public final double apronOx;
        public final double apronOz;
        public final double hillPhase;

        Complex(long cellX, long cellZ, double centerX, double centerZ, double reach, int topEstimate, int floorY,
                int secondFloorY, int mainTopY, boolean forced, int rise, double scale, int baseGround,
                Dome[] domes, LeaningColumn[] columns, Connector[] connectors, Saddle[] saddles,
                Corridor[] corridors, CutEllipsoid[] windows,
                RoofHole[] roofHoles, double warpAmp, double wxPhase, double wzPhase, double entranceAngle,
                double encX0, double encZ0, double encX1, double encZ1, double encRadius, double encCy, double encRy,
                boolean hasPond, double pondOx, double pondOz, double pondRx, double pondRz,
                double stairOx, double stairOz, double pillarR, double stairOuterR, double stairHoleR,
                double stairStartAngle, double atriumOx, double atriumOz, double atriumR, boolean hasWaterfall,
                boolean hasLagoon, double lagoonOx, double lagoonOz, double lagoonRx, double lagoonRz,
                int lagoonWaterY, Reef[] reefs, double apronRx, double apronRz, double apronOx, double apronOz,
                double hillPhase) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.reach = reach;
            this.topEstimate = topEstimate;
            this.floorY = floorY;
            this.secondFloorY = secondFloorY;
            this.mainTopY = mainTopY;
            this.forced = forced;
            this.rise = rise;
            this.scale = scale;
            this.baseGround = baseGround;
            this.domes = domes;
            this.columns = columns;
            this.connectors = connectors;
            this.saddles = saddles;
            this.corridors = corridors;
            this.windows = windows;
            this.roofHoles = roofHoles;
            this.warpAmp = warpAmp;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
            this.entranceAngle = entranceAngle;
            this.encX0 = encX0;
            this.encZ0 = encZ0;
            this.encX1 = encX1;
            this.encZ1 = encZ1;
            this.encRadius = encRadius;
            this.encCy = encCy;
            this.encRy = encRy;
            this.hasPond = hasPond;
            this.pondOx = pondOx;
            this.pondOz = pondOz;
            this.pondRx = pondRx;
            this.pondRz = pondRz;
            this.stairOx = stairOx;
            this.stairOz = stairOz;
            this.pillarR = pillarR;
            this.stairOuterR = stairOuterR;
            this.stairHoleR = stairHoleR;
            this.stairStartAngle = stairStartAngle;
            this.atriumOx = atriumOx;
            this.atriumOz = atriumOz;
            this.atriumR = atriumR;
            this.hasWaterfall = hasWaterfall;
            this.hasLagoon = hasLagoon;
            this.lagoonOx = lagoonOx;
            this.lagoonOz = lagoonOz;
            this.lagoonRx = lagoonRx;
            this.lagoonRz = lagoonRz;
            this.lagoonWaterY = lagoonWaterY;
            this.reefs = reefs;
            this.apronRx = apronRx;
            this.apronRz = apronRz;
            this.apronOx = apronOx;
            this.apronOz = apronOz;
            this.hillPhase = hillPhase;
        }

        public double centerX() {
            return this.centerX;
        }

        public double centerZ() {
            return this.centerZ;
        }

        public int floorY() {
            return this.floorY;
        }

        public int secondFloorY() {
            return this.secondFloorY;
        }

        public double reach() {
            return this.reach;
        }
    }

    public Complex complexAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Complex> cached = this.complexCache.get(key);
        if (cached == null) {
            if (this.complexCache.size() > CACHE_LIMIT) {
                this.complexCache.clear();
            }
            cached = Optional.ofNullable(this.computeComplex(cellX, cellZ));
            this.complexCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Complex computeComplex(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, COMPLEX_SALT, cellX, cellZ), 0x2F71ACL, 0L, 0L));
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedFlowerCave(COMPLEX_CELL, cellX, cellZ);
        if (forced == null && BiomeBorderField.isAnchorWorld()) {
            // Anchor worlds are constrained: each biome hosts only the single fitted guaranteed complex.
            return null;
        }
        if (forced == null && rng.nextDouble() > COMPLEX_CHANCE) {
            return null;
        }
        int attempts = forced != null ? 1 : 6;
        for (int attempt = 0; attempt < attempts; attempt++) {
            double cx = forced != null ? forced[0]
                : cellX * COMPLEX_CELL + COMPLEX_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
            double cz = forced != null ? forced[1]
                : cellZ * COMPLEX_CELL + COMPLEX_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
            if (forced == null && this.borderGrid > 0 && !this.centerInFlowerCaveBiome(cx, cz)) {
                continue;
            }
            double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            int groundY = (int) Math.floor(baseH);
            double rawFeatureScale = AnchorLayout.featureScale();
            double scale;
            if (forced != null && BiomeBorderField.isAnchorWorld()) {
                // Fit one large Flower Cave complex into the available anchor biome space (footprint radius is
                // roughly 61 blocks per unit scale). Huge non-anchor biomes keep the normal x2 natural scale.
                double avail = anchor != null ? anchor.fitRadius(forced[0], forced[1]) : 70.0;
                double naturalMaxScale = 2.0 * 1.08;
                double targetScale = Math.max(0.55, Math.min(naturalMaxScale, avail * 0.94 / 61.0));
                scale = targetScale * (0.96 + rng.nextDouble() * 0.06);
            } else {
                scale = 2.0 * Math.max(rawFeatureScale, 0.76) * (0.94 + rng.nextDouble() * 0.14);
            }
            double preReach = 80.0 * scale;
            if (forced == null && this.borderGrid > 0
                && this.overlapsHigherPriorityRoute((int) Math.floor(cx - preReach),
                    (int) Math.floor(cz - preReach), (int) Math.ceil(cx + preReach),
                    (int) Math.ceil(cz + preReach))) {
                continue;
            }
            ComplexBuilder cb = new ComplexBuilder(cellX, cellZ, cx, cz, groundY, scale, forced != null, rng);
            Complex complex = cb.build();
            if (complex == null) {
                continue;
            }
            if (forced == null && this.borderGrid > 0) {
                if (this.overlapsOceanWater(cx, cz, complex.reach)
                    || this.overlapsHigherPriorityRoute((int) Math.floor(cx - complex.reach),
                        (int) Math.floor(cz - complex.reach), (int) Math.ceil(cx + complex.reach),
                        (int) Math.ceil(cz + complex.reach))) {
                    continue;
                }
            }
            return complex;
        }
        return null;
    }

    private boolean centerInFlowerCaveBiome(double cx, double cz) {
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.flowerCaveIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return false;
        }
        return BiomeBorderField.lowBiomeIndexAt(cx, cz, this.borderGrid, count) == idx
            || BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count) == idx;
    }

    private boolean overlapsHigherPriorityRoute(int minX, int minZ, int maxX, int maxZ) {
        if (BiomeBorderField.isAnchorWorld() && OasisField.combinedFeatureIntersects(this.seed,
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
        if (VolcanoField.combinedRidgeCoreIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        return MountainsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ);
    }

    private boolean overlapsOceanWater(double cx, double cz, double reach) {
        if (FloatingIslandsField.combinedWaterLevel(this.seed, (int) Math.floor(cx), (int) Math.floor(cz))
            != Integer.MIN_VALUE) {
            return true;
        }
        double[] rings = {0.55, 0.86, 1.0};
        for (double rf : rings) {
            double r = reach * rf;
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8.0;
                int x = (int) Math.floor(cx + Math.cos(a) * r);
                int z = (int) Math.floor(cz + Math.sin(a) * r);
                if (FloatingIslandsField.combinedWaterLevel(this.seed, x, z) != Integer.MIN_VALUE) {
                    return true;
                }
            }
        }
        return false;
    }

    private final class ComplexBuilder {
        final long cellX;
        final long cellZ;
        final double cx;
        final double cz;
        final int groundY;
        final double scale;
        final boolean forced;
        final Random rng;
        final List<Dome> domes = new ArrayList<>();
        final List<LeaningColumn> columns = new ArrayList<>();
        final List<Connector> connectors = new ArrayList<>();
        final List<Saddle> saddles = new ArrayList<>();
        final List<Corridor> corridors = new ArrayList<>();
        final List<CutEllipsoid> windows = new ArrayList<>();
        final List<RoofHole> roofHoles = new ArrayList<>();
        double reach = 0.0;
        int topEstimate;
        int mainTopY;
        int floorY;
        int rise;
        int secondFloorY;
        double entranceAngle;
        double encX0, encZ0, encX1, encZ1, encRadius, encCy, encRy;
        boolean hasPond;
        double pondOx, pondOz, pondRx, pondRz;
        double stairOx, stairOz, pillarR, stairOuterR, stairHoleR, stairStartAngle;
        double atriumOx, atriumOz, atriumR;
        boolean hasWaterfall;
        boolean hasLagoon;
        double lagoonOx, lagoonOz, lagoonRx, lagoonRz;
        int lagoonWaterY;
        double apronRx, apronRz, apronOx, apronOz;
        double warpAmp, wxPhase, wzPhase;

        ComplexBuilder(long cellX, long cellZ, double cx, double cz, int groundY, double scale, boolean forced,
                       Random rng) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.cx = cx;
            this.cz = cz;
            this.groundY = groundY;
            this.scale = scale;
            this.forced = forced;
            this.rng = rng;
            this.floorY = groundY;
            this.rise = Math.max(7, (int) Math.round(9.0 * scale));
            this.secondFloorY = this.floorY + this.rise;
            this.topEstimate = groundY;
        }

        Complex build() {
            double s = this.scale;
            double wall = Math.max(2.7, 3.6 * s);
            this.warpAmp = 2.8 + 1.05 * s;
            this.wxPhase = this.rng.nextDouble() * 360.0;
            this.wzPhase = this.rng.nextDouble() * 360.0;
            this.entranceAngle = this.rng.nextDouble() * Math.PI * 2.0;

            // Main dome.
            Dome main = new Dome();
            main.main = true;
            main.ox = 0.0;
            main.oz = 0.0;
            // Elongated, slightly rotated main dome (not a plain sphere): long axis follows the entrance side.
            double mainAngle = this.entranceAngle + (this.rng.nextDouble() * 2.0 - 1.0) * 0.30;
            main.rotX = Math.cos(mainAngle);
            main.rotZ = Math.sin(mainAngle);
            main.rx = (24.5 + this.rng.nextDouble() * 3.0) * s;
            main.rz = (17.0 + this.rng.nextDouble() * 2.5) * s;
            main.cy = this.groundY + 0.5 + 6.2 * s;
            double mainTopBlock = Math.round(this.groundY + (24.0 + this.rng.nextDouble() * 3.2) * s);
            this.mainTopY = (int) mainTopBlock;
            main.ryTop = (mainTopBlock + 0.5) - main.cy;
            main.ryBot = 14.0 * s;
            main.innerRx = Math.max(5.0, main.rx - wall);
            main.innerRz = Math.max(4.5, main.rz - wall);
            main.innerRy = Math.max(4.0, main.ryTop - wall);
            main.phase = this.rng.nextDouble() * Math.PI * 2.0;
            main.phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            this.domes.add(main);
            this.touch(0.0, 0.0, Math.max(main.rx, main.rz));

            // Satellites stay away from the entrance side; they overlap the main dome outer surface strongly.
            double[] angOffsets = {1.55, -1.45, 2.95, -2.75};
            int satCount = 2 + this.rng.nextInt(2);
            for (int i = 0; i < satCount; i++) {
                double ang = this.entranceAngle + angOffsets[i] + (this.rng.nextDouble() * 2.0 - 1.0) * 0.16;
                Dome sat = new Dome();
                sat.ox = Math.cos(ang) * 1.0;
                sat.oz = Math.sin(ang) * 1.0;
                sat.rx = (12.0 + this.rng.nextDouble() * 3.2) * s;
                sat.rz = (8.5 + this.rng.nextDouble() * 2.2) * s;
                double satAngle = ang + Math.PI * 0.5 + (this.rng.nextDouble() * 2.0 - 1.0) * 0.55;
                sat.rotX = Math.cos(satAngle);
                sat.rotZ = Math.sin(satAngle);
                // Keep satellite lobes distinct, using the main dome's directional radius because it is elongated.
                double bx = Math.cos(ang);
                double bz = Math.sin(ang);
                double dirLocalX = bx * main.rotX + bz * main.rotZ;
                double dirLocalZ = -bx * main.rotZ + bz * main.rotX;
                double mainDirR = 1.0 / Math.sqrt((dirLocalX / main.rx) * (dirLocalX / main.rx)
                    + (dirLocalZ / main.rz) * (dirLocalZ / main.rz));
                double dist = (mainDirR + 0.5 * (sat.rx + sat.rz)) * (0.90 + this.rng.nextDouble() * 0.09);
                sat.ox *= dist;
                sat.oz *= dist;
                sat.cy = this.groundY + 0.5 + (4.2 + this.rng.nextDouble() * 1.5) * s;
                int satTopBlock = (int) Math.round(this.groundY + (15.0 + this.rng.nextDouble() * 5.0) * s);
                sat.ryTop = (satTopBlock + 0.5) - sat.cy;
                sat.ryBot = 9.5 * s;
                sat.innerRx = Math.max(3.6, sat.rx - wall * 0.88);
                sat.innerRz = Math.max(3.2, sat.rz - wall * 0.88);
                sat.innerRy = Math.max(3.0, sat.ryTop - wall * 0.9);
                sat.phase = this.rng.nextDouble() * Math.PI * 2.0;
                sat.phase2 = this.rng.nextDouble() * Math.PI * 2.0;
                this.domes.add(sat);
                this.touch(sat.ox, sat.oz, Math.max(sat.rx, sat.rz));
                this.topEstimate = Math.max(this.topEstimate, satTopBlock);

                // Broad smooth saddle surface merging the main dome and satellite into one continuous mass
                // instead of a narrow connecting tube.
                Saddle sad = new Saddle();
                sad.x0 = 0.0;
                sad.z0 = 0.0;
                sad.x1 = sat.ox;
                sad.z1 = sat.oz;
                sad.width = Math.max(9.0 * s, 0.66 * Math.min(main.rx, sat.rx));
                sad.topA = main.cy + main.ryTop * 0.84;
                sad.topB = sat.cy + sat.ryTop * 0.84;
                sad.bulge = 0.07 * Math.min(main.ryTop, sat.ryTop);
                this.saddles.add(sad);

                // Arched walk-through corridor from the main inner chamber wall across the junction into the satellite.
                Corridor cor = new Corridor();
                double innerDir = 1.0 / Math.sqrt((dirLocalX / main.innerRx) * (dirLocalX / main.innerRx)
                    + (dirLocalZ / main.innerRz) * (dirLocalZ / main.innerRz));
                cor.x0 = bx * innerDir * 0.82;
                cor.z0 = bz * innerDir * 0.82;
                cor.x1 = sat.ox;
                cor.z1 = sat.oz;
                cor.radius = Math.max(2.85, 3.40 * s);
                cor.archHeight = Math.max(5.0, 5.95 * s);
                this.corridors.add(cor);
            }
            // Also merge close satellite pairs with broad saddle webs so the cluster reads as one continuous mass.
            for (int i = 1; i < this.domes.size(); i++) {
                for (int j = i + 1; j < this.domes.size(); j++) {
                    Dome a = this.domes.get(i);
                    Dome b = this.domes.get(j);
                    double dist = Math.hypot(b.ox - a.ox, b.oz - a.oz);
                    if (dist > (a.rx + b.rx) * 1.08) {
                        continue;
                    }
                    Saddle sad = new Saddle();
                    sad.x0 = a.ox;
                    sad.z0 = a.oz;
                    sad.x1 = b.ox;
                    sad.z1 = b.oz;
                    sad.width = Math.max(8.0 * s, 0.58 * Math.min(a.rx, b.rx));
                    sad.topA = a.cy + a.ryTop * 0.80;
                    sad.topB = b.cy + b.ryTop * 0.80;
                    sad.bulge = 0.06 * Math.min(a.ryTop, b.ryTop);
                    this.saddles.add(sad);
                }
            }
            this.topEstimate = Math.max(this.topEstimate, this.mainTopY);

            // Leaning exterior rock columns ("vertical pillars" from the reference).
            int colCount = 4 + this.rng.nextInt(3);
            for (int i = 0; i < colCount; i++) {
                double ang = this.entranceAngle + 0.82 + i * (Math.PI * 2.0 / colCount)
                    + (this.rng.nextDouble() * 2.0 - 1.0) * 0.28;
                double d = (main.rx * 0.86 + (this.rng.nextDouble() * 0.18) * main.rx);
                LeaningColumn col = new LeaningColumn();
                col.bx = Math.cos(ang) * d;
                col.bz = Math.sin(ang) * d;
                col.refY = this.groundY + 0.5;
                col.topY = Math.round(this.groundY + (13.0 + this.rng.nextDouble() * 10.0) * s);
                double height = Math.max(3.0, col.topY - col.refY);
                double leanAng = this.rng.nextDouble() * Math.PI * 2.0;
                double shift = (0.6 + this.rng.nextDouble() * 1.4) * s;
                col.lx = Math.cos(leanAng) * shift / height;
                col.lz = Math.sin(leanAng) * shift / height;
                col.radius = (2.3 + this.rng.nextDouble() * 1.25) * s;
                col.capRx = col.radius * 1.06;
                col.capRz = col.radius * 0.96;
                col.capRy = col.radius * 0.50;
                col.capY = col.topY + 0.5 - col.capRy * 0.34;
                this.columns.add(col);
                this.touch(col.bx + col.lx * height * 0.5, col.bz + col.lz * height * 0.5,
                    col.radius + shift * 0.5);
                this.topEstimate = Math.max(this.topEstimate, (int) Math.round(col.topY));
            }

            // Wide low apron/courtyard on the entrance side (yellow reference area).
            this.apronRx = this.rng.nextDouble() < 0.5 ? 1.50 * main.rx : 1.35 * main.rz;
            this.apronRz = this.rng.nextDouble() < 0.5 ? 1.35 * main.rx : 1.50 * main.rz;
            // More predictable: apron ellipse wider along the entrance direction.
            double apronA = main.rx * (1.52 + this.rng.nextDouble() * 0.16);
            double apronB = main.rz * (1.22 + this.rng.nextDouble() * 0.14);
            double ux = Math.cos(this.entranceAngle);
            double uz = Math.sin(this.entranceAngle);
            this.apronRx = apronA;
            this.apronRz = apronB;
            double aOff = (main.rx * 0.24);
            this.apronOx = ux * aOff;
            this.apronOz = uz * aOff;
            this.touch(this.apronOx, this.apronOz, Math.max(apronA, apronB));

            // Pond, spiral stair, central pillar and atrium/roof opening inside the main dome.
            double innerMin = Math.min(main.innerRx, main.innerRz);
            this.pillarR = Math.max(1.75, 2.0 * s);
            double stairWidth = Math.max(2.0, 2.15 * s);
            this.stairOuterR = this.pillarR + stairWidth;
            this.stairHoleR = this.stairOuterR + 0.02;
            this.stairStartAngle = this.entranceAngle + Math.PI * 0.92;
            double stairAng = this.entranceAngle + Math.PI * 0.86;
            double stairDist = innerMin * 0.40;
            this.stairOx = Math.cos(stairAng) * stairDist;
            this.stairOz = Math.sin(stairAng) * stairDist;

            this.hasPond = true;
            double pondAng = stairAng + Math.PI * 0.80;
            double pondDist = innerMin * 0.45;
            this.pondOx = Math.cos(pondAng) * pondDist;
            this.pondOz = Math.sin(pondAng) * pondDist;
            this.pondRx = Math.max(3.2, (4.4 + this.rng.nextDouble() * 0.9) * s);
            this.pondRz = Math.max(3.0, (4.0 + this.rng.nextDouble() * 0.9) * s);
            // Keep the pond fully inside the main inner ellipse and away from stairs.
            double sd = Math.hypot(this.pondOx - this.stairOx, this.pondOz - this.stairOz);
            double need = this.stairHoleR + Math.max(this.pondRx, this.pondRz) + 0.8;
            if (sd < need) {
                double push = need - sd;
                double dx = (this.pondOx - this.stairOx) / Math.max(1.0e-3, sd);
                double dz = (this.pondOz - this.stairOz) / Math.max(1.0e-3, sd);
                this.pondOx = Math.max(-0.55 * main.innerRx, Math.min(0.55 * main.innerRx,
                    this.pondOx + dx * push));
                this.pondOz = Math.max(-0.55 * main.innerRz, Math.min(0.55 * main.innerRz,
                    this.pondOz + dz * push));
            }
            this.atriumOx = this.pondOx * 0.86;
            this.atriumOz = this.pondOz * 0.86;
            this.atriumR = Math.max(3.7, Math.max(this.pondRx, this.pondRz) + 1.1);
            this.hasWaterfall = this.rng.nextDouble() < 0.42;

            // Roof holes: main oculus above the atrium/pond + one satellite skylight.
            RoofHole mainHole = new RoofHole();
            mainHole.ox = this.atriumOx;
            mainHole.oz = this.atriumOz;
            mainHole.radius = Math.max(2.6, 3.1 * s);
            mainHole.main = true;
            this.roofHoles.add(mainHole);
            int satHoleIdx = 1 + this.rng.nextInt(Math.max(1, this.domes.size() - 1));
            Dome satHoleDome = this.domes.get(satHoleIdx);
            RoofHole satHole = new RoofHole();
            satHole.ox = satHoleDome.ox * 0.72;
            satHole.oz = satHoleDome.oz * 0.72;
            satHole.radius = Math.max(2.1, 2.4 * s);
            satHole.main = false;
            this.roofHoles.add(satHole);

            // Side window cuts: two big lower windows and two upper windows facing the open entrance side,
            // plus one on the outermost satellite so the openings are never hidden behind neighbouring domes.
            addRadialWindow(this.entranceAngle + 0.70, main.rx, main.rz, this.floorY + 4.7 * s,
                3.3 * s, 6.0 * s, 2.5 * s);
            addRadialWindow(this.entranceAngle - 0.70, main.rx, main.rz, this.floorY + 4.9 * s,
                3.1 * s, 6.0 * s, 2.4 * s);
            addRadialWindow(this.entranceAngle + 0.52, main.rx, main.rz,
                this.floorY + this.rise + 5.0 * s, 3.2 * s, 6.0 * s, 2.5 * s);
            addRadialWindow(this.entranceAngle - 0.54, main.rx, main.rz,
                this.floorY + this.rise + 4.8 * s, 2.9 * s, 6.0 * s, 2.3 * s);
            if (this.domes.size() > 1) {
                Dome sat = this.domes.get(this.domes.size() - 1);
                double outAng = Math.atan2(sat.oz, sat.ox) + 0.48;
                double wx = sat.ox + Math.cos(outAng) * sat.rx * 0.90;
                double wz = sat.oz + Math.sin(outAng) * sat.rz * 0.90;
                CutEllipsoid win = new CutEllipsoid();
                win.x = wx;
                win.z = wz;
                win.y = this.groundY + 0.5 + 7.2 * s;
                win.rx = 2.9 * s;
                win.ry = 2.2 * s;
                win.rz = 5.4 * s;
                win.angle = outAng;
                this.windows.add(win);
            }

            // Entrance tunnel: from outside the apron through the main wall into the main chamber.
            double ex = Math.cos(this.entranceAngle);
            double ez = Math.sin(this.entranceAngle);
            double encLocalX = ex * main.rotX + ez * main.rotZ;
            double encLocalZ = -ex * main.rotZ + ez * main.rotX;
            double rDir = 1.0 / Math.sqrt((encLocalX / main.rx) * (encLocalX / main.rx)
                + (encLocalZ / main.rz) * (encLocalZ / main.rz));
            double innerDir = 1.0 / Math.sqrt((encLocalX / main.innerRx) * (encLocalX / main.innerRx)
                + (encLocalZ / main.innerRz) * (encLocalZ / main.innerRz));
            this.encX0 = this.cx + ex * (rDir + 14.0 * s);
            this.encZ0 = this.cz + ez * (rDir + 14.0 * s);
            this.encX1 = this.cx + ex * Math.max(1.0, innerDir - 2.5 * s);
            this.encZ1 = this.cz + ez * Math.max(1.0, innerDir - 2.5 * s);
            this.encRadius = Math.max(2.95, 3.55 * s);
            this.encCy = this.floorY + 0.5 + 3.05 * s;
            this.encRy = Math.max(2.75, 3.30 * s);
            this.touch((this.encX0 + this.encX1) * 0.5 - this.cx, (this.encZ0 + this.encZ1) * 0.5 - this.cz,
                Math.hypot(this.encX0 - this.encX1, this.encZ0 - this.encZ1) * 0.5 + this.encRadius);

            // Lagoon with reef spires beside the complex, in front of the entrance but between the satellite domes
            // and clear of the main chamber interior.
            this.hasLagoon = true;
            double lagAng = this.entranceAngle + 0.68 + (this.rng.nextDouble() * 2.0 - 1.0) * 0.10;
            this.lagoonRx = (17.5 + this.rng.nextDouble() * 4.5) * s;
            this.lagoonRz = (14.5 + this.rng.nextDouble() * 4.0) * s;
            double lcs = Math.cos(lagAng);
            double lsn = Math.sin(lagAng);
            double lagDirRadius = 1.0 / Math.sqrt((lcs / this.lagoonRx) * (lcs / this.lagoonRx)
                + (lsn / this.lagoonRz) * (lsn / this.lagoonRz));
            double lagDist = rDir + lagDirRadius * 0.82;
            this.lagoonOx = Math.cos(lagAng) * lagDist;
            this.lagoonOz = Math.sin(lagAng) * lagDist;
            int lagCenterGround = (int) Math.floor(this.baseHeightAt(this.cx + this.lagoonOx,
                this.cz + this.lagoonOz));
            this.lagoonWaterY = Math.min(this.floorY - 1, lagCenterGround - 2);
            this.touch(this.lagoonOx, this.lagoonOz, Math.max(this.lagoonRx, this.lagoonRz) * 1.12 + 7.0);

            // Lagoon reef spires.
            List<Reef> lagoonReefList = new ArrayList<>();
            int reefCount = 6 + this.rng.nextInt(3);
            for (int i = 0; i < reefCount; i++) {
                double a = this.rng.nextDouble() * Math.PI * 2.0;
                double d = 0.20 + Math.sqrt(this.rng.nextDouble()) * 0.68;
                double rx = this.cx + this.lagoonOx + Math.cos(a) * this.lagoonRx * d * 0.76;
                double rz = this.cz + this.lagoonOz + Math.sin(a) * this.lagoonRz * d * 0.76;
                Reef spire = makeReefSpire(rx, rz, this.lagoonWaterY - 3, this.lagoonWaterY,
                    (7.0 + this.rng.nextDouble() * 8.5) * Math.max(0.82, s),
                    (0.95 + this.rng.nextDouble() * 0.42) * Math.max(1.0, s * 0.75), this.rng);
                if (spire != null) {
                    lagoonReefList.add(spire);
                    this.touch(rx - this.cx, rz - this.cz, spire.reach);
                }
            }
            Reef[] reefsArr = lagoonReefList.toArray(new Reef[0]);

            double reachOut = this.reach + this.warpAmp * 1.8 + 5.0;
            return new Complex(this.cellX, this.cellZ, this.cx, this.cz, reachOut, this.topEstimate + 2,
                this.floorY, this.secondFloorY, this.mainTopY, this.forced, this.rise, this.scale, this.groundY,
                this.domes.toArray(new Dome[0]), this.columns.toArray(new LeaningColumn[0]),
                this.connectors.toArray(new Connector[0]), this.saddles.toArray(new Saddle[0]),
                this.corridors.toArray(new Corridor[0]),
                this.windows.toArray(new CutEllipsoid[0]),
                this.roofHoles.toArray(new RoofHole[0]), this.warpAmp, this.wxPhase, this.wzPhase,
                this.entranceAngle, this.encX0, this.encZ0, this.encX1, this.encZ1, this.encRadius, this.encCy,
                this.encRy, this.hasPond, this.pondOx, this.pondOz, this.pondRx, this.pondRz,
                this.stairOx, this.stairOz, this.pillarR, this.stairOuterR, this.stairHoleR,
                this.stairStartAngle, this.atriumOx, this.atriumOz, this.atriumR, this.hasWaterfall,
                this.hasLagoon, this.lagoonOx, this.lagoonOz, this.lagoonRx, this.lagoonRz, this.lagoonWaterY,
                reefsArr, this.apronRx, this.apronRz, this.apronOx, this.apronOz, this.rng.nextDouble() * 360.0);
        }

        private double baseHeightAt(double x, double z) {
            return FlowerCaveField.this.baseHeight((int) Math.floor(x), (int) Math.floor(z));
        }

        private void addRadialWindow(double dir, double rx, double rz, double y, double tanR, double radR,
                                     double ry) {
            double cs = Math.cos(dir);
            double sn = Math.sin(dir);
            double d = 1.0 / Math.sqrt((cs / rx) * (cs / rx) + (sn / rz) * (sn / rz));
            CutEllipsoid win = new CutEllipsoid();
            win.x = cs * d * 0.94;
            win.z = sn * d * 0.94;
            win.y = y;
            win.rx = radR;
            win.ry = ry;
            win.rz = tanR;
            win.angle = dir;
            this.windows.add(win);
        }

        private void touch(double ox, double oz, double radius) {
            double d = Math.hypot(ox, oz) + radius + 1.5;
            if (d > this.reach) {
                this.reach = d;
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Reef grid
    // ---------------------------------------------------------------------------------------------

    private Reef reefAt(long cellX, long cellZ) {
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

    private Reef computeReef(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, REEF_SALT, cellX, cellZ), 0x5A1F13L, 0L, 0L));
        if (rng.nextDouble() > REEF_CHANCE) {
            return null;
        }
        double cx = cellX * REEF_CELL + REEF_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        double cz = cellZ * REEF_CELL + REEF_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        if (this.borderGrid > 0) {
            if (!this.centerInFlowerCaveBiome(cx, cz)) {
                return null;
            }
            if (FloatingIslandsField.combinedWaterLevel(this.seed, (int) Math.floor(cx), (int) Math.floor(cz))
                != Integer.MIN_VALUE) {
                return null;
            }
            if (BiomeBorderField.borderDistanceWarped(cx, cz, this.borderGrid) < BORDER_CLEARANCE) {
                return null;
            }
        }
        double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
        int groundTop = (int) Math.floor(baseH);
        double scale = Math.max(0.72, AnchorLayout.featureScale()) * (0.82 + rng.nextDouble() * 0.36);
        Reef reef = makeReefCluster(cellX, cellZ, cx, cz, groundTop, groundTop, (6.0 + rng.nextDouble() * 6.0) * scale,
            2 + rng.nextInt(2), scale, rng);
        if (reef == null) {
            return null;
        }
        double reach = Math.max(reef.reach, 2.0);
        if (this.borderGrid > 0 && this.overlapsHigherPriorityRoute((int) Math.floor(cx - reach),
            (int) Math.floor(cz - reach), (int) Math.ceil(cx + reach), (int) Math.ceil(cz + reach))) {
            return null;
        }
        return reef;
    }

    private static Reef makeReefCluster(long cellX, long cellZ, double cx, double cz, int baseGround, int waterY,
                                        double height, int count, double scale, Random rng) {
        List<PrimitiveSculpt.Prim> prims = new ArrayList<>();
        List<PrimitiveSculpt.Cut> cuts = new ArrayList<>();
        double reach = 0.0;
        int topEstimate = baseGround;
        for (int i = 0; i < count; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? 0.0 : (1.6 + rng.nextDouble() * 2.8) * scale;
            double px = cx + Math.cos(ang) * dist;
            double pz = cz + Math.sin(ang) * dist;
            double h = height * (i == 0 ? 0.82 + rng.nextDouble() * 0.35 : 0.45 + rng.nextDouble() * 0.45);
            double r = (1.75 + rng.nextDouble() * 1.35) * scale * (i == 0 ? 1.0 : 0.72);
            double topY = baseGround + h;
            double refY = baseGround - 1.0 + 0.5;
            double leanAng = rng.nextDouble() * Math.PI * 2.0;
            double lean = (0.25 + rng.nextDouble() * 0.65) * scale;
            double tiltX = Math.cos(leanAng) * lean / Math.max(2.0, topY - refY);
            double tiltZ = Math.sin(leanAng) * lean / Math.max(2.0, topY - refY);
            prims.add(PrimitiveSculpt.cyl(px, refY, pz, r, r * (0.86 + rng.nextDouble() * 0.22), topY,
                rng.nextDouble() * Math.PI, tiltX, tiltZ, 0.34 + rng.nextDouble() * 0.18,
                rng.nextDouble() * 0.22 - 0.11, rng.nextDouble() * 0.22 - 0.11,
                rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0));
            // Rounded boulder crown cap.
            prims.add(PrimitiveSculpt.blob(px + Math.cos(leanAng) * lean * 0.55, topY + 0.3, pz + Math.sin(leanAng) * lean * 0.55,
                r * 1.10, r * (0.55 + rng.nextDouble() * 0.25), r * (0.92 + rng.nextDouble() * 0.18),
                rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.12,
                (rng.nextDouble() * 2.0 - 1.0) * 0.12, rng.nextDouble() * Math.PI * 2.0,
                rng.nextDouble() * Math.PI * 2.0));
            if (i == 0 && rng.nextDouble() < 0.6) {
                double side = rng.nextDouble() * Math.PI * 2.0;
                prims.add(PrimitiveSculpt.blob(px + Math.cos(side) * r * 0.85, baseGround + h * 0.48,
                    pz + Math.sin(side) * r * 0.85, r * 0.75, h * 0.25, r * 0.68,
                    side, 0.08, 0.08, rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0));
            }
            reach = Math.max(reach, dist + r * 2.1 + lean + 1.5);
            topEstimate = Math.max(topEstimate, (int) Math.ceil(topY + r * 0.9));
        }
        return new Reef(cellX, cellZ, cx, cz, reach, topEstimate, prims.toArray(new PrimitiveSculpt.Prim[0]),
            cuts.toArray(new PrimitiveSculpt.Cut[0]), rng.nextDouble() * 360.0, rng.nextDouble() * 360.0,
            0.7 + rng.nextDouble() * 0.57);
    }

    private static Reef makeReefSpire(double cx, double cz, int lagoonFloor, int waterY, double height,
                                      double radiusScale, Random rng) {
        double topY = waterY + height;
        List<PrimitiveSculpt.Prim> prims = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? 0.0 : 1.9 + rng.nextDouble() * 1.8;
            double px = cx + Math.cos(ang) * dist;
            double pz = cz + Math.sin(ang) * dist;
            double h = height * (i == 0 ? 1.0 : 0.48 + rng.nextDouble() * 0.35);
            double r = (1.65 + rng.nextDouble() * 1.0) * radiusScale * (i == 0 ? 1.0 : 0.72);
            double ty = lagoonFloor + h;
            double refY = lagoonFloor + 0.5;
            double leanAng = rng.nextDouble() * Math.PI * 2.0;
            double lean = 0.4 + rng.nextDouble() * 0.9;
            prims.add(PrimitiveSculpt.cyl(px, refY, pz, r, r * (0.86 + rng.nextDouble() * 0.2), ty,
                rng.nextDouble() * Math.PI, Math.cos(leanAng) * lean / Math.max(2.0, ty - refY),
                Math.sin(leanAng) * lean / Math.max(2.0, ty - refY), 0.36 + rng.nextDouble() * 0.15,
                rng.nextDouble() * 0.18 - 0.09, rng.nextDouble() * 0.18 - 0.09,
                rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0));
            prims.add(PrimitiveSculpt.blob(px + Math.cos(leanAng) * lean * 0.5, ty + 0.25,
                pz + Math.sin(leanAng) * lean * 0.5, r * 1.08, r * 0.58, r * 0.92,
                rng.nextDouble() * Math.PI, 0.08, 0.08, rng.nextDouble() * Math.PI * 2.0,
                rng.nextDouble() * Math.PI * 2.0));
        }
        double reach = radiusScale * 4.5 + 2.5;
        return new Reef(0L, 0L, cx, cz, reach, (int) Math.ceil(topY + 2.5), prims.toArray(new PrimitiveSculpt.Prim[0]),
            new PrimitiveSculpt.Cut[0], rng.nextDouble() * 360.0, rng.nextDouble() * 360.0, 0.65 + rng.nextDouble() * 0.4);
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning
    // ---------------------------------------------------------------------------------------------

    private Complex nearbyComplex(double px, double pz) {
        int ccx = Math.floorDiv((int) Math.floor(px), COMPLEX_CELL);
        int ccz = Math.floorDiv((int) Math.floor(pz), COMPLEX_CELL);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Complex c = this.complexAt(ccx + ox, ccz + oz);
                if (c == null) {
                    continue;
                }
                double dx = px - c.centerX;
                double dz = pz - c.centerZ;
                double r = c.reach + 6.0;
                if (dx * dx + dz * dz <= r * r) {
                    return c;
                }
            }
        }
        return null;
    }

    private double warpX(Complex c, double px, double pz) {
        return px + c.warpAmp * this.noise.noise2(px * 0.034 + c.wxPhase, pz * 0.034 + c.wzPhase)
            + 0.45 * c.warpAmp * this.noise.noise2(px * 0.086 - c.wzPhase, pz * 0.086 + c.wxPhase)
            + 1.15 * this.noise.noise2(px * 0.155 + 17.3, pz * 0.155 - 8.1);
    }

    private double warpZ(Complex c, double px, double pz) {
        return pz + c.warpAmp * this.noise.noise2(px * 0.034 - c.wzPhase + 13.1, pz * 0.034 + c.wxPhase - 7.7)
            + 0.45 * c.warpAmp * this.noise.noise2(px * 0.086 + c.wxPhase, pz * 0.086 - c.wzPhase)
            + 1.15 * this.noise.noise2(px * 0.155 - 5.4, pz * 0.155 + 9.6);
    }

    private double domeLobe(Dome d, double dx, double dz, double px, double pz) {
        double theta = Math.atan2(dz, dx);
        double wobble = 0.075 * Math.sin(3.0 * theta + d.phase) + 0.052 * Math.sin(5.0 * theta + d.phase2)
            + 0.050 * this.noise.noise2(px * 0.075 + d.phase, pz * 0.075 - d.phase2)
            + 0.028 * this.noise.noise2(px * 0.19 - d.phase2, pz * 0.19 + d.phase);
        return Math.max(0.68, 1.0 + wobble);
    }

    private static int blockLo(double centerLo) {
        return (int) Math.ceil(centerLo - 0.5 - 1.0e-6);
    }

    private static int blockHi(double centerHi) {
        return (int) Math.floor(centerHi - 0.5 + 1.0e-6);
    }

    private void addSpan(List<Span> spans, int lo, int hi, byte kind) {
        if (hi < lo) {
            return;
        }
        spans.add(new Span(Math.max(lo, MIN_Y + 4), Math.min(hi, MAX_Y - 2), kind));
    }

    private void addSpanClipped(List<Span> spans, int lo, int hi, byte kind, int floorClip) {
        if (hi < lo || hi <= floorClip) {
            return;
        }
        addSpan(spans, Math.max(lo, floorClip + 1), hi, kind);
    }

    private void subtractInterval(List<Span> spans, int lo, int hi) {
        if (hi < lo || spans.isEmpty()) {
            return;
        }
        List<Span> out = new ArrayList<>(spans.size() + 2);
        for (Span s : spans) {
            if (s.hi < lo || s.lo > hi) {
                out.add(s);
                continue;
            }
            if (s.lo < lo) {
                out.add(new Span(s.lo, lo - 1, s.kind));
            }
            if (s.hi > hi) {
                out.add(new Span(hi + 1, s.hi, s.kind));
            }
        }
        spans.clear();
        spans.addAll(out);
    }

    private static double distToSegment(double px, double pz, double x0, double z0, double x1, double z1,
                                        double[] outT) {
        double dx = x1 - x0;
        double dz = z1 - z0;
        double len2 = dx * dx + dz * dz;
        double t = len2 <= 1.0e-9 ? 0.0 : ((px - x0) * dx + (pz - z0) * dz) / len2;
        t = Math.max(0.0, Math.min(1.0, t));
        double nx = x0 + dx * t;
        double nz = z0 + dz * t;
        if (outT != null) {
            outT[0] = t;
        }
        return Math.hypot(px - nx, pz - nz);
    }

    private boolean inEllipse(double dx, double dz, double rx, double rz) {
        double qx = dx / rx;
        double qz = dz / rz;
        return qx * qx + qz * qz < 1.0;
    }

    private int mainFloorHeight(Complex c, double px, double pz, double lx, double lz) {
        int fy = c.floorY;
        // Pond basin with sunken floor.
        if (c.hasPond) {
            double pdx = lx - c.pondOx;
            double pdz = lz - c.pondOz;
            double pLobe = 1.0 + 0.07 * this.noise.noise2(px * 0.17 + 3.4, pz * 0.17 - 8.9);
            double qP = Math.sqrt((pdx / c.pondRx) * (pdx / c.pondRx)
                + (pdz / c.pondRz) * (pdz / c.pondRz)) / pLobe;
            if (qP < 1.0) {
                int depth = c.scale > 1.3 ? (qP < 0.46 ? 3 : 2) : (qP < 0.46 ? 2 : 1);
                return fy - depth;
            }
            if (qP < 1.14) {
                return fy;
            }
        }
        // Flat ring around the spiral stair and entrance-side corridor.
        if (Math.hypot(lx - c.stairOx, lz - c.stairOz) < c.stairOuterR + 1.4) {
            return fy;
        }
        double ex = Math.cos(c.entranceAngle);
        double ez = Math.sin(c.entranceAngle);
        double along = lx * ex + lz * ez;
        double across = Math.abs(-lx * ez + lz * ex);
        if (along > 0.0 && across < c.encRadius + 1.2) {
            return fy;
        }
        // Gentle raised mossy platforms/bumps on the main cavern floor.
        double bumpNoise = 0.68 * this.noise.noise2(px * 0.135 + 21.7, pz * 0.135 - 12.4)
            + 0.32 * this.noise.noise2(px * 0.33 - 4.2, pz * 0.33 + 7.8);
        Dome main = c.domes[0];
        double mx = domeLocalX(main, lx, lz);
        double mz = domeLocalZ(main, lx, lz);
        double qMain = Math.sqrt((mx / (main.innerRx * 0.86)) * (mx / (main.innerRx * 0.86))
            + (mz / (main.innerRz * 0.86)) * (mz / (main.innerRz * 0.86)));
        if (qMain < 0.92) {
            int bump = 0;
            if (bumpNoise > 0.24) {
                bump = 1;
            }
            if (bumpNoise > 0.56) {
                bump = 2;
            }
            bump = Math.min(bump, Math.max(1, (int) Math.round(bump * Math.min(1.0, c.scale + 0.15))));
            return fy + bump;
        }
        return fy;
    }

    private int satelliteFloorHeight(Complex c, double px, double pz, double lx, double lz) {
        int fy = c.floorY;
        double n = this.noise.noise2(px * 0.16 + 5.2, pz * 0.16 - 9.4);
        // Keep satellite floors near connections flat enough; one-block gentle rises elsewhere.
        double mainD = Math.hypot(lx, lz);
        if (mainD < c.domes[0].innerRx * 0.72) {
            return fy;
        }
        return n > 0.38 ? fy + 1 : fy;
    }

    private boolean insideRoofHole(Complex c, RoofHole h, double lx, double lz) {
        double dx = lx - h.ox;
        double dz = lz - h.oz;
        double ang = Math.atan2(dz, dx);
        double lobe = 1.0 + 0.10 * Math.sin(3.0 * ang + c.hillPhase) + 0.06 * Math.sin(5.0 * ang - c.hillPhase);
        return Math.hypot(dx, dz) < h.radius * lobe;
    }

    public ColumnPlan planColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double base = this.baseHeight(x, z);
        int baseGround = (int) Math.floor(base);
        int groundTop = baseGround;
        int waterLevel = Integer.MIN_VALUE;
        byte style = STYLE_NORMAL;
        boolean interior = false;
        List<Span> solid = new ArrayList<>();
        List<Span> interiorSpans = new ArrayList<>();
        List<Span> waterSpans = new ArrayList<>();

        Complex comp = this.nearbyComplex(px, pz);
        if (comp != null) {
            double wx = this.warpX(comp, px, pz);
            double wz = this.warpZ(comp, px, pz);
            double lx = wx - comp.centerX;
            double lz = wz - comp.centerZ;
            int floorClip = baseGround;

            // Outer dome rock spans.
            for (Dome dome : comp.domes) {
                double rawDx = lx - dome.ox;
                double rawDz = lz - dome.oz;
                double dx = domeLocalX(dome, rawDx, rawDz);
                double dz = domeLocalZ(dome, rawDx, rawDz);
                double q = Math.sqrt((dx / dome.rx) * (dx / dome.rx) + (dz / dome.rz) * (dz / dome.rz));
                double lobe = this.domeLobe(dome, dx, dz, px, pz);
                double qo = q / lobe;
                if (qo >= 1.0) {
                    continue;
                }
                double root = Math.sqrt(Math.max(0.0, 1.0 - qo * qo));
                double topNoise = 0.30 * this.noise.noise2(px * 0.11 + dome.phase, pz * 0.11 - dome.phase2);
                double topCenter = dome.cy + dome.ryTop * root + topNoise;
                double botCenter = dome.cy - dome.ryBot * root;
                int hi = blockHi(topCenter);
                int lo = blockLo(botCenter);
                if (hi >= lo) {
                    addSpan(solid, lo, hi, SPAN_ROCK);
                }
            }

            // Broad smooth saddle webs bridging adjacent domes into one continuous surface.
            for (Saddle sad : comp.saddles) {
                double vx = sad.x1 - sad.x0;
                double vz = sad.z1 - sad.z0;
                double len2 = vx * vx + vz * vz;
                if (len2 < 1.0e-6) {
                    continue;
                }
                double sdx = lx - sad.x0;
                double sdz = lz - sad.z0;
                double t = (sdx * vx + sdz * vz) / len2;
                if (t <= 0.0 || t >= 1.0) {
                    continue;
                }
                double cross = Math.abs(sdx * vz - sdz * vx) / Math.sqrt(len2);
                if (cross >= sad.width) {
                    continue;
                }
                double u = Math.sqrt(Math.max(0.0, 1.0 - (cross / sad.width) * (cross / sad.width)));
                double ts = t * t * (3.0 - 2.0 * t);
                double topBase = sad.topA + (sad.topB - sad.topA) * ts + sad.bulge * Math.sin(Math.PI * t);
                double baseCenter = comp.floorY + 0.5;
                double topCenter = baseCenter + (topBase - baseCenter) * Math.pow(u, 0.85);
                int hi = blockHi(topCenter);
                if (hi >= comp.floorY + 1) {
                    addSpan(solid, comp.floorY - 2, hi, SPAN_ROCK);
                }
            }

            // Thick rounded connector arches between domes.
            for (Connector con : comp.connectors) {
                double d = distToSegment(lx, lz, con.x0, con.z0, con.x1, con.z1, null);
                if (d >= con.radius) {
                    continue;
                }
                double f = Math.sqrt(Math.max(0.0, 1.0 - (d / con.radius) * (d / con.radius)));
                int hi = blockHi(con.cy + con.halfHeight * f);
                int lo = blockLo(con.cy - con.halfHeight * f);
                addSpan(solid, lo, hi, SPAN_ROCK);
            }

            // Leaning vertical exterior columns + rounded caps.
            for (LeaningColumn col : comp.columns) {
                // Cylinder axis at height y: base + lean * (y - refY).
                double a = col.lx * col.lx + col.lz * col.lz;
                double dx0 = lx - col.bx;
                double dz0 = lz - col.bz;
                // Solve directly in t = y - refY for center-line distance <= radius.
                if (a < 1.0e-8) {
                    if (dx0 * dx0 + dz0 * dz0 <= col.radius * col.radius) {
                        addSpan(solid, (int) Math.ceil(col.refY - 0.5), (int) Math.floor(col.topY - 0.5), SPAN_ROCK);
                    }
                } else {
                    double b = -2.0 * (dx0 * col.lx + dz0 * col.lz);
                    double c0 = dx0 * dx0 + dz0 * dz0 - col.radius * col.radius;
                    double disc = b * b - 4.0 * a * c0;
                    if (disc >= 0.0) {
                        double sq = Math.sqrt(disc);
                        double t1 = (-b - sq) / (2.0 * a);
                        double t2 = (-b + sq) / (2.0 * a);
                        double yLo = Math.max(col.refY - 1.0, col.refY + t1);
                        double yHi = Math.min(col.topY, col.refY + t2);
                        int lo = (int) Math.ceil(yLo - 0.5);
                        int hi = (int) Math.floor(yHi - 0.5);
                        if (hi >= lo) {
                            addSpan(solid, lo, hi, SPAN_ROCK);
                        }
                    }
                }
                double cdx = lx - (col.bx + col.lx * (col.capY - col.refY));
                double cdz = lz - (col.bz + col.lz * (col.capY - col.refY));
                double qx = cdx / col.capRx;
                double qz = cdz / col.capRz;
                double hq = 1.0 - qx * qx - qz * qz;
                if (hq > 0.0) {
                    double half = col.capRy * Math.sqrt(hq);
                    int lo = blockLo(col.capY - half);
                    int hi = blockHi(col.capY + half);
                    addSpan(solid, lo, hi, SPAN_ROCK);
                }
            }

            // Cavity, floors, roof holes and second-floor plate/stair geometry.
            Dome main = comp.domes[0];
            boolean mainCavity = false;
            int mainFloor = comp.floorY;
            int mainCeil = Integer.MIN_VALUE;
            double mainQIn = 2.0;
            boolean cavity = false;
            int cavityFloor = comp.floorY;
            int cavityCeil = Integer.MIN_VALUE;
            boolean pondHere = false;
            boolean satelliteCavity = false;

            for (Dome dome : comp.domes) {
                double rawDx = lx - dome.ox;
                double rawDz = lz - dome.oz;
                double dx = domeLocalX(dome, rawDx, rawDz);
                double dz = domeLocalZ(dome, rawDx, rawDz);
                double qIn = Math.sqrt((dx / dome.innerRx) * (dx / dome.innerRx)
                    + (dz / dome.innerRz) * (dz / dome.innerRz));
                double lobe = this.domeLobe(dome, dx, dz, px, pz);
                double qi = qIn / lobe;
                if (qi >= 1.0) {
                    continue;
                }
                double root = Math.sqrt(Math.max(0.0, 1.0 - qi * qi));
                double ceilNoise = 0.45 * this.noise.noise2(px * 0.093 + dome.phase2, pz * 0.093 - dome.phase);
                int ceilY = blockHi(dome.cy + dome.innerRy * root + ceilNoise);
                int fl;
                if (dome.main) {
                    fl = this.mainFloorHeight(comp, px, pz, lx, lz);
                    // Pond water sits at the main floor baseline.
                    if (comp.hasPond) {
                        double pdx = lx - comp.pondOx;
                        double pdz = lz - comp.pondOz;
                        double pLobe = 1.0 + 0.07 * this.noise.noise2(px * 0.17 + 3.4, pz * 0.17 - 8.9);
                        double qP = Math.sqrt((pdx / comp.pondRx) * (pdx / comp.pondRx)
                            + (pdz / comp.pondRz) * (pdz / comp.pondRz)) / pLobe;
                        pondHere = qP < 1.0;
                    }
                } else {
                    fl = this.satelliteFloorHeight(comp, px, pz, lx, lz);
                }
                if (ceilY < fl + 3) {
                    // Keep a minimum headroom near the walls by lifting the inner ceiling a little.
                    ceilY = fl + 3;
                }
                if (dome.main) {
                    mainCavity = true;
                    mainFloor = fl;
                    mainCeil = ceilY;
                    mainQIn = qi;
                    cavity = true;
                    cavityFloor = fl;
                    cavityCeil = ceilY;
                } else {
                    satelliteCavity = true;
                    if (!cavity || ceilY - fl > cavityCeil - cavityFloor) {
                        if (!mainCavity) {
                            cavity = true;
                            cavityFloor = fl;
                            cavityCeil = ceilY;
                        }
                    }
                }
            }

            // Interior floor/pond/ground override.
            if (mainCavity) {
                interior = true;
                groundTop = mainFloor;
                if (pondHere) {
                    waterLevel = comp.floorY;
                    style = STYLE_WATER_BED;
                } else {
                    style = STYLE_INTERIOR;
                }
                floorClip = groundTop;
            } else if (cavity) {
                interior = true;
                groundTop = cavityFloor;
                style = STYLE_INTERIOR;
                floorClip = groundTop;
            }

            // Walk-through arched corridors connecting the main chamber to every satellite dome.
            int corridorTop = Integer.MIN_VALUE;
            if (!pondHere) {
                for (Corridor cor : comp.corridors) {
                    double d = distToSegment(lx, lz, cor.x0, cor.z0, cor.x1, cor.z1, null);
                    if (d >= cor.radius) {
                        continue;
                    }
                    double f = Math.sqrt(Math.max(0.0, 1.0 - (d / cor.radius) * (d / cor.radius)));
                    int top = comp.floorY + 1 + (int) Math.floor(cor.archHeight * f);
                    if (top >= comp.floorY + 1) {
                        corridorTop = Math.max(corridorTop, top);
                        groundTop = comp.floorY;
                        style = STYLE_INTERIOR;
                        interior = true;
                    }
                }
            }

            // Clip outer rock to effective ground and carve chamber cavity.
            List<Span> clipped = new ArrayList<>(solid.size());
            for (Span s : solid) {
                if (s.hi > groundTop) {
                    clipped.add(new Span(Math.max(s.lo, groundTop + 1), s.hi, s.kind));
                }
            }
            solid = clipped;
            if (cavity) {
                subtractInterval(solid, Math.min(cavityFloor, mainCavity ? mainFloor : cavityFloor) + 1,
                    Math.max(cavityCeil, mainCavity ? mainCeil : cavityCeil));
            }
            // A satellite cavity can overlap the main cavity; carve both above their floors if present.
            // (The line above already uses the union of the selected cavity and main cavity when main exists.)
            if (satelliteCavity && mainCavity) {
                for (Dome dome : comp.domes) {
                    if (dome.main) {
                        continue;
                    }
                    double rawDx = lx - dome.ox;
                    double rawDz = lz - dome.oz;
                    double dx = domeLocalX(dome, rawDx, rawDz);
                    double dz = domeLocalZ(dome, rawDx, rawDz);
                    double qIn = Math.sqrt((dx / dome.innerRx) * (dx / dome.innerRx)
                        + (dz / dome.innerRz) * (dz / dome.innerRz));
                    double qi = qIn / this.domeLobe(dome, dx, dz, px, pz);
                    if (qi < 1.0) {
                        double root = Math.sqrt(Math.max(0.0, 1.0 - qi * qi));
                        int ceilY = blockHi(dome.cy + dome.innerRy * root);
                        subtractInterval(solid, Math.max(mainFloor, this.satelliteFloorHeight(comp, px, pz, lx, lz)) + 1,
                            ceilY);
                    }
                }
            }
            if (corridorTop != Integer.MIN_VALUE) {
                subtractInterval(solid, comp.floorY + 1, corridorTop);
            }

            // Roof holes: remove the roof shell above the cavity ceiling inside each oculus.
            if (mainCavity) {
                for (RoofHole h : comp.roofHoles) {
                    if (!h.main) {
                        continue;
                    }
                    if (this.insideRoofHole(comp, h, lx, lz)) {
                        subtractInterval(solid, mainCeil - 1, MAX_Y);
                    }
                }
            }
            if (satelliteCavity) {
                for (RoofHole h : comp.roofHoles) {
                    if (h.main) {
                        continue;
                    }
                    if (this.insideRoofHole(comp, h, lx, lz)) {
                        for (Dome dome : comp.domes) {
                            if (dome.main) {
                                continue;
                            }
                            double rawDx = lx - dome.ox;
                            double rawDz = lz - dome.oz;
                            double dx = domeLocalX(dome, rawDx, rawDz);
                            double dz = domeLocalZ(dome, rawDx, rawDz);
                            double qIn = Math.sqrt((dx / dome.innerRx) * (dx / dome.innerRx)
                                + (dz / dome.innerRz) * (dz / dome.innerRz));
                            if (qIn / this.domeLobe(dome, dx, dz, px, pz) < 1.0) {
                                double root = Math.sqrt(Math.max(0.0, 1.0 - qIn * qIn));
                                int ceilY = blockHi(dome.cy + dome.innerRy * root);
                                subtractInterval(solid, ceilY - 1, MAX_Y);
                            }
                        }
                    }
                }
            }

            // Side window ellipsoid cuts through dome shells.
            for (CutEllipsoid win : comp.windows) {
                double dx = lx - win.x;
                double dz = lz - win.z;
                double cs = Math.cos(win.angle);
                double sn = Math.sin(win.angle);
                double radial = dx * cs + dz * sn;
                double tangent = -dx * sn + dz * cs;
                double h2 = (radial / win.rx) * (radial / win.rx) + (tangent / win.rz) * (tangent / win.rz);
                if (h2 >= 1.0) {
                    continue;
                }
                // win.y is a block-centre-style world y offset from ground in the builder; convert via complex center.
                double cy = comp.centerZ * 0.0 + (win.y - comp.floorY) + comp.floorY;
                // win.y was built relative to complex floor in world coordinates (groundY + offsets).
                cy = win.y;
                double half = win.ry * Math.sqrt(1.0 - h2);
                int lo = blockLo(cy - half);
                int hi = blockHi(cy + half);
                subtractInterval(solid, lo, hi);
            }

            // Large organic 3D-noise holes through the shell.
            List<Span> holed = new ArrayList<>(solid.size());
            for (Span s : solid) {
                if (s.kind != SPAN_ROCK) {
                    holed.add(s);
                    continue;
                }
                int lo = s.lo;
                int runStart = Integer.MIN_VALUE;
                for (int y = lo; y <= s.hi; y++) {
                    boolean hole = false;
                    if (y >= comp.floorY + 1) {
                        double h = this.holeField(px, y, pz, comp);
                        double hfrac = (y - comp.floorY)
                            / (double) Math.max(1, comp.mainTopY - comp.floorY);
                        // Large random 3D-noise bites are strongest through the mid-height mass and slightly
                        // rarer at the roof/ground edge so the domes keep readable crowns and bases.
                        double edge = Math.min(1.0, Math.abs(hfrac - 0.46) * 1.9);
                        double threshold = 0.105 + 0.165 * edge;
                        hole = h > threshold;
                    }
                    if (hole) {
                        if (runStart != Integer.MIN_VALUE) {
                            holed.add(new Span(runStart, y - 1, s.kind));
                            runStart = Integer.MIN_VALUE;
                        }
                    } else if (runStart == Integer.MIN_VALUE) {
                        runStart = y;
                    }
                }
                if (runStart != Integer.MIN_VALUE) {
                    holed.add(new Span(runStart, s.hi, s.kind));
                }
            }
            solid = holed;

            // Entrance arched tunnel cut + flat walkable tunnel floor.
            double[] tOut = new double[1];
            double encD = distToSegment(px, pz, comp.encX0, comp.encZ0, comp.encX1, comp.encZ1, tOut);
            boolean inTunnelFoot = encD < comp.encRadius;
            if (inTunnelFoot) {
                double f = Math.sqrt(Math.max(0.0, 1.0 - (encD / comp.encRadius) * (encD / comp.encRadius)));
                double archCenter = comp.floorY + 0.5 + comp.encCy - (comp.floorY + 0.5);
                int archHi = blockHi(comp.encCy + comp.encRy * f);
                int archLo = comp.floorY + 1;
                if (archHi >= archLo) {
                    subtractInterval(solid, archLo, archHi);
                }
                // Tunnel floor flush with the main chamber floor.
                if (groundTop > comp.floorY) {
                    groundTop = comp.floorY;
                }
                if (groundTop < comp.floorY) {
                    addSpan(interiorSpans, groundTop + 1, comp.floorY, SPAN_FLOOR);
                }
                groundTop = Math.min(groundTop, comp.floorY);
                if (!mainCavity) {
                    style = STYLE_INTERIOR;
                    interior = true;
                }
                // Outer rock/fill spans must not poke into or replace the flush tunnel floor block itself.
                final int tunnelFloorClip = comp.floorY;
                solid.removeIf(sp -> sp.hi <= tunnelFloorClip);
                for (Span sp : solid) {
                    sp.lo = Math.max(sp.lo, tunnelFloorClip + 1);
                }
            }

            // Lagoon basin + shore ring (around the complex, carved into the base terrain).
            boolean lagoonColumn = false;
            if (comp.hasLagoon && !interior) {
                double ldx = lx - comp.lagoonOx;
                double ldz = lz - comp.lagoonOz;
                double lAng = Math.atan2(ldz, ldx);
                double lLobe = 1.0 + 0.10 * Math.sin(3.0 * lAng + comp.hillPhase)
                    + 0.06 * Math.sin(5.0 * lAng - comp.hillPhase)
                    + 0.06 * this.noise.noise2(px * 0.07 - 12.4, pz * 0.07 + 5.2);
                double qL = Math.sqrt((ldx / comp.lagoonRx) * (ldx / comp.lagoonRx)
                    + (ldz / comp.lagoonRz) * (ldz / comp.lagoonRz)) / Math.max(0.72, lLobe);
                if (qL < 1.16) {
                    lagoonColumn = true;
                    if (qL < 0.90) {
                        int depth = 2 + (qL < 0.48 ? 1 : 0);
                        groundTop = comp.lagoonWaterY - depth;
                        waterLevel = comp.lagoonWaterY;
                        style = STYLE_WATER_BED;
                        interior = false;
                    } else {
                        double t = (qL - 0.90) / 0.26;
                        t = Math.max(0.0, Math.min(1.0, t));
                        double smooth = t * t * (3.0 - 2.0 * t);
                        int rimMin = comp.lagoonWaterY + 1;
                        int natural = baseGround;
                        if (natural >= rimMin) {
                            groundTop = (int) Math.round(rimMin + (natural - rimMin) * smooth);
                            style = STYLE_SHORE;
                        } else {
                            groundTop = rimMin;
                            style = STYLE_SHORE;
                        }
                        waterLevel = Integer.MIN_VALUE;
                    }
                }
            }
            // If the lagoon lowered the effective ground (or a complex dome/bridge pokes into its basin), make
            // sure rock spans stay grounded instead of floating above the water.
            if (lagoonColumn) {
                for (Span sp : solid) {
                    if (sp.hi > groundTop && sp.lo > groundTop + 1) {
                        sp.lo = groundTop + 1;
                    }
                }
            }

            // Aprons / low courtyard mound merges into the ground on the entrance side.
            if (!interior && !lagoonColumn && comp.apronRx > 0.0 && waterLevel == Integer.MIN_VALUE) {
                double adx = lx - comp.apronOx;
                double adz = lz - comp.apronOz;
                double ex = Math.cos(comp.entranceAngle);
                double ez = Math.sin(comp.entranceAngle);
                double u = adx * ex + adz * ez;
                double v = -adx * ez + adz * ex;
                double aAng = Math.atan2(v, u);
                double aLobe = 1.0 + 0.10 * Math.sin(3.0 * aAng + comp.hillPhase)
                    + 0.05 * this.noise.noise2(px * 0.09 + 4.7, pz * 0.09 - 8.3);
                double qA = Math.sqrt((u / (comp.apronRx * 0.86)) * (u / (comp.apronRx * 0.86))
                    + (v / (comp.apronRz * 1.04)) * (v / (comp.apronRz * 1.04))) / Math.max(0.75, aLobe);
                if (qA < 1.0) {
                    int rise = (int) Math.round(Math.min(3.2, 2.0 * sRise(comp))
                        * Math.pow(1.0 - qA * qA, 0.75));
                    if (rise > 0) {
                        int top = Math.max(groundTop, baseGround) + rise;
                        boolean rockHere = false;
                        for (Span sp : solid) {
                            if (sp.lo <= top && sp.hi >= groundTop + 1) {
                                rockHere = true;
                                break;
                            }
                        }
                        if (!rockHere) {
                            addSpan(interiorSpans, groundTop + 1, top, SPAN_APRON);
                        }
                    }
                }
            }

            // Second floor plate + spiral stair + central pillar inside the main chamber.
            if (mainCavity) {
                double stairDist = Math.hypot(lx - comp.stairOx, lz - comp.stairOz);
                double stairAng = Math.atan2(lz - comp.stairOz, lx - comp.stairOx);
                boolean inStairBand = stairDist >= comp.pillarR && stairDist <= comp.stairOuterR;

                // Central pillar reaches the main chamber ceiling.
                if (stairDist < comp.pillarR) {
                    int pLo = comp.floorY;
                    int pHi = Math.max(mainCeil, comp.secondFloorY + 2);
                    addSpan(interiorSpans, Math.max(pLo, groundTop), pHi, SPAN_PILLAR);
                }

                // Spiral stair (two nested half-turns, 0.5-block quantised walking surface).
                if (inStairBand && mainQIn < 0.98) {
                    double twoPi = Math.PI * 2.0;
                    double rel = stairAng - comp.stairStartAngle;
                    rel = ((rel % twoPi) + twoPi) % twoPi;
                    double turns = 2.0;
                    for (int branch = 0; branch < 2; branch++) {
                        double p = (rel + branch * twoPi) / (twoPi * turns);
                        if (p < 0.0 || p > 1.0 + 1.0e-9) {
                            continue;
                        }
                        double surface = (comp.floorY + 1.0) + p * comp.rise;
                        double qs = Math.round(surface * 2.0) / 2.0;
                        boolean half = Math.abs(qs - Math.rint(qs)) > 1.0e-6;
                        int topBlock = half ? (int) Math.floor(qs) : (int) Math.rint(qs) - 1;
                        if (branch == 0) {
                            byte kind = half ? SPAN_STAIR_SLAB : SPAN_STAIR;
                            addSpan(interiorSpans, Math.max(comp.floorY, groundTop), topBlock, kind);
                        } else {
                            byte kind = half ? SPAN_STAIR_SLAB : SPAN_STAIR;
                            int lo = Math.max(comp.floorY, topBlock - 1);
                            addSpan(interiorSpans, lo, topBlock, kind);
                        }
                    }
                }

                // Open second-floor balcony ring: hugs the cave-wall contour at its outer edge, leaves a wide
                // wavy central opening down to the lower floor/pond, and keeps a short landing collar at the
                // spiral stair so the ring stays reachable.
                if (mainCeil >= comp.secondFloorY + 2) {
                    double innerNoise = this.noise.noise2(px * 0.115 - 4.1, pz * 0.115 + 9.7)
                        + 0.35 * this.noise.noise2(px * 0.30 + 2.3, pz * 0.30 - 6.4);
                    double inner = Math.max(0.56, Math.min(0.74, 0.665 + 0.055 * innerNoise));
                    double outer = 0.995;
                    boolean inStairHole = stairDist <= comp.stairHoleR;
                    boolean stairLanding = stairDist > comp.stairHoleR && stairDist <= comp.stairHoleR + 2.4;
                    // A short landing tongue runs radially outward from the stair hole across the central opening
                    // to join the contour ring, so the whole balcony is reachable from the top step.
                    double stairCxDist = Math.hypot(comp.stairOx, comp.stairOz);
                    double stairDirX = stairCxDist > 1.0e-6 ? comp.stairOx / stairCxDist : 1.0;
                    double stairDirZ = stairCxDist > 1.0e-6 ? comp.stairOz / stairCxDist : 0.0;
                    double alongStair = lx * stairDirX + lz * stairDirZ;
                    double acrossStair = Math.abs(-lx * stairDirZ + lz * stairDirX);
                    boolean stairBridge = alongStair >= stairCxDist - 1.0 && acrossStair <= 1.6;
                    boolean inAtrium = Math.hypot(lx - comp.atriumOx, lz - comp.atriumOz) < comp.atriumR
                        * (1.0 + 0.06 * this.noise.noise2(px * 0.17 - 5.1, pz * 0.17 + 3.3));
                    if (mainQIn < outer && (mainQIn > inner || stairLanding || stairBridge)
                        && !inStairHole && !inAtrium) {
                        addSpan(interiorSpans, comp.secondFloorY - 1, comp.secondFloorY, SPAN_SECOND);
                    }
                }
            }

            // Waterfall shaft through the main roof oculus into the pond.
            if (comp.hasWaterfall && mainCavity && comp.hasPond) {
                double wfDx = lx - comp.pondOx;
                double wfDz = lz - comp.pondOz;
                if (wfDx * wfDx + wfDz * wfDz < 1.0) {
                    int wfTop = Math.max(comp.secondFloorY + 2, comp.mainTopY - 2);
                    addSpan(waterSpans, comp.floorY + 1, wfTop, SPAN_FLOOR);
                }
            }
        } else {
            // Standalone reef outcrops across the biome.
            int rcx = Math.floorDiv(x, REEF_CELL);
            int rcz = Math.floorDiv(z, REEF_CELL);
            for (int ox = -1; ox <= 1; ox++) {
                for (int oz = -1; oz <= 1; oz++) {
                    Reef reef = this.reefAt(rcx + ox, rcz + oz);
                    if (reef == null) {
                        continue;
                    }
                    double dx = px - reef.centerX;
                    double dz = pz - reef.centerZ;
                    if (dx * dx + dz * dz > (reef.reach + 2.0) * (reef.reach + 2.0)) {
                        continue;
                    }
                    List<int[]> local = new ArrayList<>();
                    PrimitiveSculpt.appendSpans(reef.prims, reef.cuts, reef.warpAmp, reef.wxPhase, reef.wzPhase,
                        this.noise, x, z, groundTop, local);
                    for (int[] sp : local) {
                        addSpan(solid, sp[0], sp[1], SPAN_REEF);
                    }
                }
            }
        }

        // Complex-local reef spires inside the lagoon (computed against the lagoon bed, not the terrain).
        if (comp != null && comp.reefs.length > 0) {
            for (Reef reef : comp.reefs) {
                double dx = px - reef.centerX;
                double dz = pz - reef.centerZ;
                if (dx * dx + dz * dz > (reef.reach + 2.0) * (reef.reach + 2.0)) {
                    continue;
                }
                int reefBase = comp.lagoonWaterY - 4;
                List<int[]> local = new ArrayList<>();
                PrimitiveSculpt.appendSpans(reef.prims, reef.cuts, reef.warpAmp, reef.wxPhase, reef.wzPhase,
                    this.noise, x, z, reefBase, local);
                for (int[] sp : local) {
                    addSpan(interiorSpans, sp[0], sp[1], SPAN_REEF);
                }
            }
        }

        // Combine structure spans (outer carved shell + interior additions) and sort/clip.
        List<Span> all = new ArrayList<>(solid.size() + interiorSpans.size());
        all.addAll(solid);
        all.addAll(interiorSpans);
        if (!all.isEmpty()) {
            all.sort(Comparator.comparingInt(sp -> sp.lo));
            List<Span> merged = new ArrayList<>(all.size());
            int lastHigh = Integer.MIN_VALUE;
            for (Span sp : all) {
                if (sp.hi < sp.lo) {
                    continue;
                }
                int lo = sp.lo;
                int hi = sp.hi;
                if (!merged.isEmpty()) {
                    Span last = merged.get(merged.size() - 1);
                    if (lo <= last.hi + 1) {
                        if (last.kind == sp.kind) {
                            if (hi > last.hi) {
                                last.hi = hi;
                            }
                            continue;
                        }
                        if (lo <= last.hi) {
                            lo = last.hi + 1;
                        }
                    }
                }
                if (hi >= lo) {
                    merged.add(new Span(lo, hi, sp.kind));
                }
                lastHigh = Math.max(lastHigh, hi);
            }
            all = merged;
        }

        // Waterfall shaft columns are stored as water spans (material checks span kind; use negative kind flag?).
        // We convert water spans into SPAN_FLOOR-like marker handled by material: use a dedicated kind not exposed.
        // Instead water is decided by spanLow/High with kind SPAN_REEF? No: keep a separate array? Simplest: ground
        // water columns use style STYLE_WATER_BED and waterLevel; waterfall shaft uses explicit SPAN_WATER marker.
        // We append waterfall spans with a special kind value and handle it in terrainMaterial.
        for (Span ws : waterSpans) {
            all.add(new Span(ws.lo, ws.hi, SPAN_WATER_MARKER));
        }
        if (!all.isEmpty()) {
            all.sort(Comparator.comparingInt(sp -> sp.lo));
        }
        int n = all.size();
        int[] lows = new int[n];
        int[] highs = new int[n];
        byte[] kinds = new byte[n];
        int topSolid = groundTop;
        if (waterLevel != Integer.MIN_VALUE) {
            topSolid = Math.max(topSolid, waterLevel);
        }
        for (int i = 0; i < n; i++) {
            Span sp = all.get(i);
            lows[i] = sp.lo;
            highs[i] = sp.hi;
            kinds[i] = sp.kind;
            if (sp.hi > topSolid) {
                topSolid = sp.hi;
            }
        }
        return new ColumnPlan(groundTop, topSolid, waterLevel, lows, highs, kinds, style, interior);
    }

    // Waterfall water marker span kind (not part of public span kinds; mapped to WATER in terrainMaterial).
    private static final byte SPAN_WATER_MARKER = 42;

    private static double sRise(Complex c) {
        return Math.max(0.55, c.scale);
    }

    private double holeField(double x, int y, double z, Complex c) {
        double k = 1.0 / Math.sqrt(Math.max(0.8, c.scale));
        double nx = x * k;
        double ny = y * k;
        double nz = z * k;
        double n1 = this.noise.noise2(nx * 0.032 + 11.3 + c.wxPhase * 0.01, nz * 0.032 - 7.9);
        double n2 = this.noise.noise2(nx * 0.070 + ny * 0.055 - 4.2, nz * 0.070 - ny * 0.048 + 6.1);
        double n3 = this.noise.noise2(nx * 0.145 - ny * 0.080 + 9.2, nz * 0.145 + ny * 0.070 - 3.6);
        double n4 = this.noise.noise2(nx * 0.300 + ny * 0.160 + 2.4, nz * 0.300 - ny * 0.140 + 5.7);
        return 0.55 * n1 + 0.50 * n2 + 0.30 * n3 + 0.14 * n4;
    }

    // ---------------------------------------------------------------------------------------------
    // Materials
    // ---------------------------------------------------------------------------------------------

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || roll(this.seed ^ 0x91B0A7L, x, y, z) < 0.55 ? BEDROCK : STONE;
        }
        for (int i = 0; i < plan.spanLow.length; i++) {
            if (y >= plan.spanLow[i] && y <= plan.spanHigh[i]) {
                byte kind = plan.spanKind[i];
                if (kind == SPAN_WATER_MARKER) {
                    return WATER;
                }
                return switch (kind) {
                    case SPAN_ROCK -> this.rockMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i], plan);
                    case SPAN_SECOND -> this.secondFloorMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    case SPAN_STAIR, SPAN_STAIR_SLAB ->
                        this.stairMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i], kind == SPAN_STAIR_SLAB);
                    case SPAN_PILLAR -> this.pillarMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    case SPAN_APRON -> this.apronMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    case SPAN_REEF -> this.reefMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    case SPAN_FLOOR -> this.interiorFloorMaterial(x, y, z, plan.spanLow[i], plan.spanHigh[i]);
                    default -> AIR;
                };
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

    private int rockMaterial(int x, int y, int z, int spanLo, int spanHi, ColumnPlan plan) {
        boolean top = y == spanHi;
        boolean bottom = y == spanLo;
        if (top) {
            // Mossy/green rounded top with bare rock patches; interior plate cuts do not affect exterior roof caps.
            double green = this.noise.noise2(x * 0.085 + 12.7, z * 0.085 - 5.9)
                + 0.42 * this.noise.noise2(x * 0.21 - 3.1, z * 0.21 + 8.4);
            if (green > 0.06) {
                return MOSS;
            }
            if (green > -0.32) {
                return GRASS;
            }
            if (green > -0.52) {
                return MOSSY_COBBLE;
            }
            return this.strataBlock(x, y, z);
        }
        if (bottom && y < spanHi - 2) {
            // Lush underside of roof/arches: hanging moss/mossy cobble patches with some calcite/dripstone.
            double n = this.noise.noise2(x * 0.09 + 4.1, z * 0.09 - 7.7);
            if (n > 0.34) {
                return MOSS;
            }
            if (n > 0.02) {
                return MOSSY_COBBLE;
            }
            if (n < -0.42) {
                return CALCITE;
            }
            if (roll(this.seed ^ 0xA5312L, x, y, z) < 0.14) {
                return MOSS;
            }
            return (Math.floorMod(y + x + z, 3) == 0) ? DRIPSTONE : DEEPSLATE;
        }
        return this.strataBlock(x, y, z);
    }

    private int strataBlock(int x, int y, int z) {
        double band = y + 2.6 * this.noise.noise2(x * 0.024 + 13.7, z * 0.024 - 4.1)
            + 0.9 * this.noise.noise2(x * 0.066 - 8.2, z * 0.066 + 2.7);
        int bi = Math.floorMod((int) Math.floor(band), 13);
        int base = switch (bi) {
            case 0, 1, 2 -> STONE;
            case 3, 4 -> DEEPSLATE;
            case 5, 6 -> TUFF;
            case 7, 8 -> ANDESITE;
            case 9 -> COBBLE;
            case 10, 11 -> STONE;
            default -> DEEPSLATE;
        };
        double moss = this.noise.noise2(x * 0.075 + y * 0.055 + 21.3, z * 0.075 - y * 0.045 - 10.4)
            + 0.40 * this.noise.noise2(x * 0.18 - y * 0.07 - 4.2, z * 0.18 + y * 0.06 + 15.6);
        if (moss > 0.24) {
            return MOSS;
        }
        if (moss > 0.02) {
            return MOSSY_COBBLE;
        }
        if (moss > -0.14 && roll(this.seed ^ 0x1A2B3CL, x, y, z) < 0.55) {
            return MOSSY_COBBLE;
        }
        if (roll(this.seed ^ 0x5C12L, x, y, z) < 0.045) {
            return COBBLE;
        }
        if (roll(this.seed ^ 0x7E31L, x, y, z) < 0.018) {
            return CALCITE;
        }
        return base;
    }

    private int secondFloorMaterial(int x, int y, int z, int spanLo, int spanHi) {
        // Fully organic second-floor balcony: living moss/grass/podzol carpet over a rooted-dirt body, no stone.
        if (y == spanHi) {
            double n = this.noise.noise2(x * 0.12 + 7.2, z * 0.12 - 3.8)
                + 0.38 * this.noise.noise2(x * 0.33 - 2.1, z * 0.33 + 6.4);
            if (n > 0.10) {
                return MOSS;
            }
            if (n > -0.24) {
                return GRASS;
            }
            if (n > -0.46) {
                return PODZOL;
            }
            if (n > -0.66) {
                return ROOTED_DIRT;
            }
            return COARSE_DIRT;
        }
        double n = this.noise.noise2(x * 0.14 - 3.4, z * 0.14 + 5.9);
        if (y == spanLo) {
            if (n > 0.22) {
                return MOSS;
            }
            return n > -0.18 ? ROOTED_DIRT : COARSE_DIRT;
        }
        return n > 0.10 ? DIRT : ROOTED_DIRT;
    }

    private int stairMaterial(int x, int y, int z, int spanLo, int spanHi, boolean slab) {
        if (slab && y == spanHi) {
            return switch (Math.floorMod(x * 3 + z * 5, 4)) {
                case 0, 1 -> MOSSY_COBBLESTONE_SLAB;
                case 2 -> STONE_SLAB;
                default -> TUFF_SLAB;
            };
        }
        if (y == spanHi) {
            return switch (Math.floorMod(x * 3 + z * 5, 5)) {
                case 0, 1 -> MOSS;
                case 2 -> MOSSY_COBBLE;
                case 3 -> COBBLE;
                default -> STONE;
            };
        }
        return (Math.floorMod(y + x, 3) == 0) ? ROOTED_DIRT : MOSS;
    }

    private int pillarMaterial(int x, int y, int z, int spanLo, int spanHi) {
        if (y == spanHi) {
            return MOSS;
        }
        double band = y + 2.2 * this.noise.noise2(x * 0.05 + 3.1, z * 0.05 - 8.2);
        int bi = Math.floorMod((int) Math.floor(band), 9);
        if (bi <= 2) {
            return MOSS;
        }
        if (bi <= 4) {
            return MOSSY_COBBLE;
        }
        if (bi == 5) {
            return TUFF;
        }
        if (bi == 6) {
            return DEEPSLATE;
        }
        if (bi == 7) {
            return ANDESITE;
        }
        return STONE;
    }

    private int apronMaterial(int x, int y, int z, int spanLo, int spanHi) {
        int depth = spanHi - y;
        if (depth == 0) {
            double n = this.noise.noise2(x * 0.12 + 4.2, z * 0.12 - 7.4)
                + 0.4 * this.noise.noise2(x * 0.29 - 2.1, z * 0.29 + 5.3);
            if (n > 0.08) {
                return MOSS;
            }
            if (n > -0.34) {
                return GRASS;
            }
            if (n > -0.55) {
                return PODZOL;
            }
            return DIRT;
        }
        if (depth <= 2) {
            return depth == 1 ? DIRT : COARSE_DIRT;
        }
        return this.strataBlock(x, y, z);
    }

    private int reefMaterial(int x, int y, int z, int spanLo, int spanHi) {
        int depth = spanHi - y;
        if (depth == 0) {
            if (spanHi <= SEA_LEVEL) {
                // submerged reef top: sandy/rocky cap
                return roll(this.seed ^ 0x0CEA4L, x, y, z) < 0.55 ? GRAVEL : SAND;
            }
            double n = this.noise.noise2(x * 0.13 + 8.1, z * 0.13 - 2.6);
            if (n > 0.20) {
                return MOSS;
            }
            if (n > -0.25) {
                return GRASS;
            }
            return STONE;
        }
        if (depth <= 2) {
            return roll(this.seed ^ 0x4EEF1L, x, y, z) < 0.35 ? MOSSY_COBBLE : TUFF;
        }
        return this.strataBlock(x, y, z);
    }

    private int interiorFloorMaterial(int x, int y, int z, int spanLo, int spanHi) {
        if (y == spanHi) {
            double n = this.noise.noise2(x * 0.16 + 7.2, z * 0.16 - 8.9)
                + 0.28 * this.noise.noise2(x * 0.38 - 2.1, z * 0.38 + 5.4);
            if (n > 0.16) {
                return MOSS;
            }
            if (n > -0.34) {
                return GRASS;
            }
            if (n > -0.58) {
                return PODZOL;
            }
            return COARSE_DIRT;
        }
        return this.strataBlock(x, y, z);
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        byte style = plan.style();
        if (style == STYLE_WATER_BED) {
            if (depth == 0) {
                double n = this.noise.noise2(x * 0.16 + 3.4, z * 0.16 - 7.8);
                if (n > 0.30) {
                    return CLAY;
                }
                if (n > -0.05) {
                    return SAND;
                }
                if (n > -0.38) {
                    return GRAVEL;
                }
                return MUD;
            }
            if (depth <= 2) {
                int pick = (int) (roll(this.seed ^ 0x0BED01L, x, y, z) * 4.0);
                return pick == 0 ? CLAY : (pick == 1 ? SAND : (pick == 2 ? GRAVEL : DIRT));
            }
            return this.deepStrata(x, y, z);
        }
        if (style == STYLE_INTERIOR) {
            if (depth == 0) {
                double n = this.noise.noise2(x * 0.14 + 7.2, z * 0.14 - 8.9)
                    + 0.35 * this.noise.noise2(x * 0.36 - 2.4, z * 0.36 + 5.7);
                if (n > 0.02) {
                    return MOSS;
                }
                if (n > -0.34) {
                    return GRASS;
                }
                if (n > -0.56) {
                    return PODZOL;
                }
                return COARSE_DIRT;
            }
            if (depth <= 2) {
                double n = this.noise.noise2(x * 0.11 + 1.7, z * 0.11 - 4.4);
                return n > 0.15 ? DIRT : (n > -0.20 ? ROOTED_DIRT : COARSE_DIRT);
            }
            if (depth <= 4) {
                int pick = (int) (roll(this.seed ^ 0x4411L, x, depth, z) * 4.0);
                return pick == 0 ? ROOTED_DIRT : (pick == 1 ? COARSE_DIRT : (pick == 2 ? GRAVEL : DIRT));
            }
            return this.deepStrata(x, y, z);
        }
        if (style == STYLE_SHORE) {
            if (depth == 0) {
                double n = this.noise.noise2(x * 0.12 + 2.1, z * 0.12 - 5.4);
                if (n > 0.24) {
                    return GRASS;
                }
                if (n > -0.10) {
                    return SAND;
                }
                if (n > -0.38) {
                    return GRAVEL;
                }
                return MOSS;
            }
            if (depth <= 2) {
                return depth == 1 ? SAND : GRAVEL;
            }
            return this.deepStrata(x, y, z);
        }
        // Normal lush meadow floor.
        if (depth == 0) {
            double broad = this.noise.noise2(x * 0.017 + 11.3, z * 0.017 - 6.8)
                + 0.40 * this.noise.noise2(x * 0.0065 - 5.4, z * 0.0065 + 11.2);
            double detail = this.noise.noise2(x * 0.075 + 2.9, z * 0.075 - 9.1);
            if (broad > -0.02) {
                return detail > 0.24 ? MOSS : GRASS;
            }
            if (broad > -0.26) {
                return detail > 0.06 ? MOSS : (detail < -0.52 ? PODZOL : GRASS);
            }
            if (broad > -0.46) {
                return detail > 0.10 ? MOSS : (detail < -0.24 ? PODZOL : GRASS);
            }
            return detail > 0.16 ? MOSS : (detail < -0.34 ? COARSE_DIRT : PODZOL);
        }
        if (depth <= 2) {
            return depth == 1 ? DIRT : COARSE_DIRT;
        }
        if (depth <= 4) {
            return this.deepStrata(x, y, z);
        }
        return this.deepStrata(x, y, z);
    }

    private int deepStrata(int x, int y, int z) {
        int band = Math.floorMod(y + ((x * 3 + z * 5) & 7), 11);
        int h = (int) (roll(this.seed ^ 0x4411L, x, y, z) * 10.0);
        if (band <= 1) {
            return STONE;
        }
        if (band <= 3) {
            return DEEPSLATE;
        }
        if (band == 4) {
            return TUFF;
        }
        if (band == 5) {
            return ANDESITE;
        }
        if (band == 6) {
            return h < 4 ? COBBLE : STONE;
        }
        if (band == 7) {
            return MOSSY_COBBLE;
        }
        return h < 5 ? STONE : (h < 8 ? DEEPSLATE : TUFF);
    }

    // ---------------------------------------------------------------------------------------------
    // Decorative flora/feature anchors
    // ---------------------------------------------------------------------------------------------

    public DecorSite[] decorSites(Complex c) {
        long key = pack(c.cellX, c.cellZ);
        DecorSite[] cached = this.decorCache.get(key);
        if (cached != null) {
            return cached;
        }
        if (this.decorCache.size() > CACHE_LIMIT) {
            this.decorCache.clear();
        }
        Random rng = new Random(mix(mix(this.seed, 0x0DEC0A7EL, c.cellX, c.cellZ), 0x51A9L, 0L, 0L));
        List<DecorSite> out = new ArrayList<>();
        Dome main = c.domes[0];
        double s = c.scale;
        // Main lower chamber.
        addInteriorDecor(out, c, main, rng, 0, 10, 5, 6, 3);
        // Satellite chambers.
        for (int i = 1; i < c.domes.length; i++) {
            addInteriorDecor(out, c, c.domes[i], rng, i, 3, 0, 0, 1);
        }
        // Upper chamber (second floor plate) around the broad plate area.
        for (int i = 0; i < 4; i++) {
            int[] p = randomMainFloorSpot(c, rng, 0.66, true);
            if (p == null) {
                continue;
            }
            int type = i == 3 ? DECOR_PALM : (i == 2 ? DECOR_CRYSTAL : DECOR_FLOWER);
            out.add(makeSite(type, p[0], p[1], (byte) 1, rng, s));
        }
        // Exterior around the apron/courtyard.
        int extCount = 12;
        for (int i = 0; i < extCount; i++) {
            for (int attempt = 0; attempt < 8; attempt++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double r = (main.rx < main.rz ? main.rz : main.rx) * (1.04 + rng.nextDouble() * 0.34);
                int x = (int) Math.floor(c.centerX + Math.cos(ang) * r);
                int z = (int) Math.floor(c.centerZ + Math.sin(ang) * r);
                if (!exteriorDecorSpotOk(c, x + 0.5, z + 0.5)) {
                    continue;
                }
                int type;
                if (i < 4) {
                    type = DECOR_FLOWER;
                } else if (i < 7) {
                    type = DECOR_CRYSTAL;
                } else if (i < 9) {
                    type = DECOR_PALM;
                } else {
                    type = DECOR_MUSHROOM;
                }
                out.add(makeSite(type, x, z, (byte) 2, rng, s));
                break;
            }
        }
        DecorSite[] arr = out.toArray(new DecorSite[0]);
        this.decorCache.put(key, arr);
        return arr;
    }

    private void addInteriorDecor(List<DecorSite> out, Complex c, Dome dome, Random rng, int domeIndex,
                                  int flowers, int crystals, int palms, int mushrooms) {
        for (int i = 0; i < flowers; i++) {
            int[] p = randomDomeSpot(c, dome, rng, domeIndex == 0);
            if (p != null) {
                out.add(makeSite(DECOR_FLOWER, p[0], p[1], (byte) 0, rng, c.scale));
            }
        }
        for (int i = 0; i < palms; i++) {
            int[] p = randomDomeSpot(c, dome, rng, domeIndex == 0);
            if (p != null) {
                out.add(makeSite(DECOR_PALM, p[0], p[1], (byte) 0, rng, c.scale));
            }
        }
        for (int i = 0; i < crystals; i++) {
            int[] p = randomDomeSpot(c, dome, rng, domeIndex == 0);
            if (p != null) {
                out.add(makeSite(DECOR_CRYSTAL, p[0], p[1], (byte) 0, rng, c.scale));
            }
        }
        for (int i = 0; i < mushrooms; i++) {
            int[] p = randomDomeSpot(c, dome, rng, domeIndex == 0);
            if (p != null) {
                out.add(makeSite(DECOR_MUSHROOM, p[0], p[1], (byte) 0, rng, c.scale));
            }
        }
    }

    private DecorSite makeSite(int type, int x, int z, byte placement, Random rng, double s) {
        int size;
        int colorA = rng.nextInt(8);
        int colorB = (colorA + 1 + rng.nextInt(6)) % 8;
        switch (type) {
            case DECOR_FLOWER -> size = placement == 2 ? 8 + rng.nextInt(5) : 4 + rng.nextInt(3);
            case DECOR_PALM -> size = placement == 2 ? 7 + rng.nextInt(4) : 3 + rng.nextInt(3);
            case DECOR_CRYSTAL -> size = placement == 2 ? 5 + rng.nextInt(5) : 3 + rng.nextInt(4);
            default -> size = placement == 2 ? 3 + rng.nextInt(3) : 2 + rng.nextInt(3);
        }
        size = Math.max(2, (int) Math.round(size * Math.max(0.85, Math.min(2.2, s * 0.90))));
        return new DecorSite((byte) type, x, z, placement, size, colorA, colorB);
    }

    private int[] randomDomeSpot(Complex c, Dome dome, Random rng, boolean mainDome) {
        for (int attempt = 0; attempt < 24; attempt++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double q = Math.sqrt(rng.nextDouble()) * (mainDome ? 0.62 : 0.56);
            double u = Math.cos(ang) * q * dome.innerRx;
            double v = Math.sin(ang) * q * dome.innerRz;
            double ox = dome.ox + u * dome.rotX - v * dome.rotZ;
            double oz = dome.oz + u * dome.rotZ + v * dome.rotX;
            if (mainDome) {
                if (!mainSpotOk(c, ox, oz)) {
                    continue;
                }
            } else {
                if (mainDomeSpotClear(c, ox, oz)) {
                    continue;
                }
            }
            int x = (int) Math.floor(c.centerX + ox);
            int z = (int) Math.floor(c.centerZ + oz);
            return new int[]{x, z};
        }
        return null;
    }

    private boolean mainSpotOk(Complex c, double lx, double lz) {
        if (c.hasPond) {
            double pdx = lx - c.pondOx;
            double pdz = lz - c.pondOz;
            double qp = Math.sqrt((pdx / (c.pondRx + 1.2)) * (pdx / (c.pondRx + 1.2))
                + (pdz / (c.pondRz + 1.2)) * (pdz / (c.pondRz + 1.2)));
            if (qp < 1.0) {
                return false;
            }
        }
        if (Math.hypot(lx - c.stairOx, lz - c.stairOz) < c.stairOuterR + 1.6) {
            return false;
        }
        double ex = Math.cos(c.entranceAngle);
        double ez = Math.sin(c.entranceAngle);
        double along = lx * ex + lz * ez;
        double across = Math.abs(-lx * ez + lz * ex);
        return !(along > 0.5 && across < c.encRadius + 2.0);
    }

    private static boolean mainDomeSpotClear(Complex c, double ox, double oz) {
        Dome main = c.domes[0];
        double u = domeLocalX(main, ox, oz);
        double v = domeLocalZ(main, ox, oz);
        double q = Math.sqrt((u / main.innerRx) * (u / main.innerRx) + (v / main.innerRz) * (v / main.innerRz));
        return q < 0.72;
    }

    private int[] randomMainFloorSpot(Complex c, Random rng, double factor, boolean upper) {
        Dome main = c.domes[0];
        for (int attempt = 0; attempt < 30; attempt++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double q = Math.sqrt(rng.nextDouble()) * factor;
            double u = Math.cos(ang) * q * main.innerRx;
            double v = Math.sin(ang) * q * main.innerRz;
            double ox = u * main.rotX - v * main.rotZ;
            double oz = u * main.rotZ + v * main.rotX;
            if (!mainSpotOk(c, ox, oz)) {
                continue;
            }
            if (Math.hypot(ox - c.atriumOx, oz - c.atriumOz) < c.atriumR + 0.8) {
                continue;
            }
            return new int[]{(int) Math.floor(c.centerX + ox), (int) Math.floor(c.centerZ + oz)};
        }
        return null;
    }

    private boolean exteriorDecorSpotOk(Complex c, double px, double pz) {
        double lx = px - c.centerX;
        double lz = pz - c.centerZ;
        // Outside every dome footprint (with a margin so the stem stands on ground/apron, not inside rock).
        for (Dome dome : c.domes) {
            double rawDx = lx - dome.ox;
            double rawDz = lz - dome.oz;
            double dx = domeLocalX(dome, rawDx, rawDz);
            double dz = domeLocalZ(dome, rawDx, rawDz);
            double q = Math.sqrt((dx / (dome.rx + 2.5)) * (dx / (dome.rx + 2.5))
                + (dz / (dome.rz + 2.5)) * (dz / (dome.rz + 2.5)));
            if (q < 1.0) {
                return false;
            }
        }
        // Avoid lagoon basin.
        double ldx = lx - c.lagoonOx;
        double ldz = lz - c.lagoonOz;
        double ql = Math.sqrt((ldx / (c.lagoonRx * 1.18)) * (ldx / (c.lagoonRx * 1.18))
            + (ldz / (c.lagoonRz * 1.18)) * (ldz / (c.lagoonRz * 1.18)));
        if (ql < 1.0) {
            return false;
        }
        // Avoid entrance corridor.
        double d = distToSegment(px, pz, c.encX0, c.encZ0, c.encX1, c.encZ1, null);
        return d > c.encRadius + 2.4;
    }

    // ---------------------------------------------------------------------------------------------
    // Landmark queries
    // ---------------------------------------------------------------------------------------------

    public Complex nearestComplex(int x, int z, int maxCellRadius) {
        int baseX = Math.floorDiv(x, COMPLEX_CELL);
        int baseZ = Math.floorDiv(z, COMPLEX_CELL);
        Complex best = null;
        double bestD = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseX - radius; cx <= baseX + radius; cx++) {
                for (int cz = baseZ - radius; cz <= baseZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseX) != radius && Math.abs(cz - baseZ) != radius) {
                        continue;
                    }
                    Complex c = this.complexAt(cx, cz);
                    if (c == null) {
                        continue;
                    }
                    double dx = c.centerX - x;
                    double dz = c.centerZ - z;
                    double d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = c;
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
