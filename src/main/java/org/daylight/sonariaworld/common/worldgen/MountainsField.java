package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the Mountains biome ("Горы").
 *
 * <p>High alpine meadow foothills surrounded by colossal primitive-sculpted mountain massifs: leaning/beveled and
 * truncated giant rock columns, wide-based cones, stacked rounded boulders, layers of protruding balcony shelves,
 * torus-like ring loops, joining arches, oval windows and cave pockets, carved by lobed negative bites. Everything is
 * smooth-unioned per column, warped by low-frequency noise and built from vertical solid intervals so chunk borders
 * (and shared biome borders in the combined world) can never slice a massif.</p>
 */
public final class MountainsField {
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
    public static final int DIRT = 11;
    public static final int COARSE_DIRT = 12;
    public static final int ROOTED_DIRT = 13;
    public static final int GRASS = 14;
    public static final int MOSS = 15;
    public static final int PODZOL = 16;
    public static final int SNOW_BLOCK = 17;
    public static final int WATER = 18;
    public static final int MATERIAL_COUNT = 19;

    public static final int MASSIF_CELL = 300;
    public static final int CRAG_CELL = 144;
    public static final double MASSIF_CHANCE = 0.84;
    public static final double CRAG_CHANCE = 0.60;
    private static final int CACHE_LIMIT = 2048;

    private static final long NOISE_SALT = 0x4D2B7A19L;
    private static final long MASSIF_SALT = 0x3E7C9A45L;
    private static final long CRAG_SALT = 0x61D4B82FL;

    private static final ConcurrentHashMap<Long, MountainsField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, MountainsField> COMBINED_FEATURE_FIELDS = new ConcurrentHashMap<>();
    private static final double MAX_MASSIF_REACH = 230.0;
    private static final double MAX_CRAG_REACH = 56.0;
    private static final double BORDER_CLEARANCE = 24.0;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<Site>> massifCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Site>> cragCache = new ConcurrentHashMap<>();

    public MountainsField(long seed) {
        this(seed, 0);
    }

    public MountainsField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, NOISE_SALT, 0x4D54L, 0x4E54L));
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Base foothill terrain
    // ---------------------------------------------------------------------------------------------

    public static double rawCombinedHeight(long seed, int x, int z) {
        MountainsField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new MountainsField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    /** True if any accepted combined-world mountain massif/crag footprint overlaps the inclusive block box. */
    public static boolean combinedFeatureIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        MountainsField field = COMBINED_FEATURE_FIELDS.computeIfAbsent(seed, s -> new MountainsField(s, 512));
        return field.featureIntersects(minX, minZ, maxX, maxZ);
    }

    private boolean featureIntersects(int minX, int minZ, int maxX, int maxZ) {
        int mcx0 = Math.floorDiv((int) Math.floor(minX - MAX_MASSIF_REACH), MASSIF_CELL);
        int mcx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_MASSIF_REACH), MASSIF_CELL);
        int mcz0 = Math.floorDiv((int) Math.floor(minZ - MAX_MASSIF_REACH), MASSIF_CELL);
        int mcz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_MASSIF_REACH), MASSIF_CELL);
        for (int cx = mcx0; cx <= mcx1; cx++) {
            for (int cz = mcz0; cz <= mcz1; cz++) {
                Site site = this.massifAt(cx, cz);
                if (site == null) {
                    continue;
                }
                if (site.footprintMask != null) {
                    // Sampled rock footprint: each hit sample can extend ~step blocks around its cell centre.
                    int pad = site.fpStep + 1;
                    int gx0 = Math.floorDiv(minX - pad - site.fpOriginX, site.fpStep) - 1;
                    int gx1 = Math.floorDiv(maxX + pad - site.fpOriginX, site.fpStep) + 1;
                    int gz0 = Math.floorDiv(minZ - pad - site.fpOriginZ, site.fpStep) - 1;
                    int gz1 = Math.floorDiv(maxZ + pad - site.fpOriginZ, site.fpStep) + 1;
                    for (int gx = Math.max(0, gx0); gx <= Math.min(site.fpCols - 1, gx1); gx++) {
                        int bx = site.fpOriginX + gx * site.fpStep;
                        if (bx + pad < minX || bx - pad > maxX) {
                            continue;
                        }
                        for (int gz = Math.max(0, gz0); gz <= Math.min(site.fpRows - 1, gz1); gz++) {
                            int bz = site.fpOriginZ + gz * site.fpStep;
                            if (bz + pad < minZ || bz - pad > maxZ) {
                                continue;
                            }
                            if (site.footprintMask[gx * site.fpRows + gz]) {
                                return true;
                            }
                        }
                    }
                } else if (circleOverlapsBox(site.centerX, site.centerZ, site.reach + 2.0,
                    minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        int ccx0 = Math.floorDiv((int) Math.floor(minX - MAX_CRAG_REACH), CRAG_CELL);
        int ccx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_CRAG_REACH), CRAG_CELL);
        int ccz0 = Math.floorDiv((int) Math.floor(minZ - MAX_CRAG_REACH), CRAG_CELL);
        int ccz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_CRAG_REACH), CRAG_CELL);
        for (int cx = ccx0; cx <= ccx1; cx++) {
            for (int cz = ccz0; cz <= ccz1; cz++) {
                Site site = this.cragAt(cx, cz);
                if (site != null && circleOverlapsBox(site.centerX, site.centerZ, site.reach + 2.0,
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

    public double ruggedness(double x, double z) {
        double n = 0.64 * this.noise.noise2(x * 0.0034 + 8.7, z * 0.0034 - 5.9)
            + 0.36 * this.noise.noise2(x * 0.0091 - 7.3, z * 0.0091 + 12.4);
        return smoothstep(-0.18, 0.28, n);
    }

    double rawBaseHeight(int x, int z) {
        double wx = x + 24.0 * this.fbm2(x * 0.0030 + 5.2, z * 0.0030 - 8.7, 2);
        double wz = z + 24.0 * this.fbm2(x * 0.0030 - 9.4, z * 0.0030 + 6.1, 2);
        double macro = this.fbm2(wx * 0.0038 + 2.1, wz * 0.0038 - 7.3, 3);
        double medium = this.fbm2(wx * 0.0140 - 4.6, wz * 0.0140 + 9.1, 2);
        double detail = this.noise.noise2(wx * 0.045 + 2.7, wz * 0.045 - 6.3);
        double rugged = this.ruggedness(wx, wz);
        double amp = 3.5 + 8.0 * rugged + 2.0 * rugged * rugged;
        return 73.5 + 1.0 * rugged + amp * (0.58 * macro + 0.29 * medium + 0.13 * detail);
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
    // Site caches and generation
    // ---------------------------------------------------------------------------------------------

    public static final class Site {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final int type;
        public final boolean massif;
        public final double reach;
        public final int topEstimate;
        final PrimitiveSculpt.Prim[] prims;
        final PrimitiveSculpt.Cut[] cuts;
        final double wxPhase;
        final double wzPhase;
        final double warpAmp;
        /** Coarse sampled rock-footprint mask for fitted anchor-world landmarks (null for natural sites). */
        int fpOriginX;
        int fpOriginZ;
        int fpStep;
        int fpCols;
        int fpRows;
        boolean[] footprintMask;

        Site(long cellX, long cellZ, double centerX, double centerZ, int type, boolean massif, double reach,
             int topEstimate, PrimitiveSculpt.Prim[] prims, PrimitiveSculpt.Cut[] cuts,
             double wxPhase, double wzPhase, double warpAmp) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.type = type;
            this.massif = massif;
            this.reach = reach;
            this.topEstimate = topEstimate;
            this.prims = prims;
            this.cuts = cuts;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
            this.warpAmp = warpAmp;
        }
    }

    public Site massifAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Site> cached = this.massifCache.get(key);
        if (cached == null) {
            if (this.massifCache.size() > CACHE_LIMIT) {
                this.massifCache.clear();
            }
            cached = Optional.ofNullable(this.computeMassif(cellX, cellZ));
            this.massifCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    public Site cragAt(long cellX, long cellZ) {
        long key = pack(cellX, cellZ);
        Optional<Site> cached = this.cragCache.get(key);
        if (cached == null) {
            if (this.cragCache.size() > CACHE_LIMIT) {
                this.cragCache.clear();
            }
            cached = Optional.ofNullable(this.computeCrag(cellX, cellZ));
            this.cragCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Site computeMassif(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, MASSIF_SALT, cellX, cellZ), 0x2A11F3L, 0L, 0L));
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedMountains(MASSIF_CELL, cellX, cellZ);
        if (forced == null) {
            // In the constrained anchor world only the single guaranteed anchor mountain exists per region;
            // in huge combined/standalone biomes natural mountains keep their full grid density.
            if (BiomeBorderField.isAnchorWorld() || rng.nextDouble() > MASSIF_CHANCE) {
                return null;
            }
        } else if (BiomeBorderField.isAnchorWorld()) {
            return this.computeAnchorMassif(cellX, cellZ, forced, anchor);
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            double cx = forced != null ? forced[0]
                : cellX * MASSIF_CELL + MASSIF_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 52.0;
            double cz = forced != null ? forced[1]
                : cellZ * MASSIF_CELL + MASSIF_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 52.0;
            if (this.borderGrid > 0 && !this.centerInMountainsBiome(cx, cz)) {
                continue;
            }
            double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            double rugged = this.ruggedness(cx, cz);
            double featureScale = AnchorLayout.featureScale()
                * (forced != null ? AnchorLayout.forcedLandmarkBoost() : 1.0);
            double scale = (0.92 + rng.nextDouble() * 0.42) * (0.92 + 0.20 * rugged) * featureScale;
            int type = rng.nextInt(4);
            double preReach = 95.0 * scale;
            if (forced == null && this.borderGrid > 0 && this.overlapsHigherPriorityRoute((int) Math.floor(cx - preReach),
                (int) Math.floor(cz - preReach), (int) Math.ceil(cx + preReach),
                (int) Math.ceil(cz + preReach))) {
                continue;
            }
            Builder fb = new Builder(cx, cz, baseH, scale, rng);
            switch (type) {
                case 0 -> this.buildCitadel(fb, rng);
                case 1 -> this.buildRidge(fb, rng);
                case 2 -> this.buildDome(fb, rng);
                default -> this.buildRingCrown(fb, rng);
            }
            fb.stabilizeProtrusions();
            double warpAmp = 1.9 + 0.8 * rugged;
            double reach = fb.reach + warpAmp * 1.6 + 3.0;
            if (forced == null && this.borderGrid > 0) {
                if (this.overlapsOceanWater(cx, cz, reach)
                    || this.overlapsHigherPriorityRoute((int) Math.floor(cx - reach), (int) Math.floor(cz - reach),
                        (int) Math.ceil(cx + reach), (int) Math.ceil(cz + reach))) {
                    continue;
                }
            }
            return new Site(cellX, cellZ, cx, cz, type, true, reach, fb.topEstimate,
                fb.prims.toArray(new PrimitiveSculpt.Prim[0]), fb.cuts.toArray(new PrimitiveSculpt.Cut[0]),
                rng.nextDouble() * 360.0, rng.nextDouble() * 360.0, warpAmp);
        }
        return null;
    }

    /**
     * Fits one grand mountain massif into the constrained anchor-world Mountains region: tries progressively
     * smaller scales (largest first) with deterministic per-attempt shapes and keeps the largest candidate whose
     * actual sculpted rock footprint (plus a small border margin) stays inside the biome owner.
     */
    private Site computeAnchorMassif(long cellX, long cellZ, double[] forced, AnchorLayout anchor) {
        double cx = forced[0];
        double cz = forced[1];
        if (this.borderGrid > 0 && !this.centerInMountainsBiome(cx, cz)) {
            return null;
        }
        int count = BiomeBorderField.biomeCount();
        int owner = BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count);
        double avail = Math.max(10.0, anchor != null ? anchor.fitRadius(cx, cz) : 40.0);
        long baseSeed = mix(mix(this.seed, MASSIF_SALT, cellX, cellZ), 0x2A11F3L, 0L, 0L);
        double rugged = this.ruggedness(cx, cz);
        int baseH = (int) Math.floor(this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz)));
        double[] factors = {1.70, 1.55, 1.41, 1.28, 1.16, 1.05, 0.95, 0.86, 0.78, 0.70, 0.63, 0.56, 0.50,
            0.44, 0.39, 0.34, 0.30, 0.26, 0.22, 0.19};
        Site smallest = null;
        // Two deterministic shapes per size step: if the first variant has a long arm poking over the border the
        // second can still fill that size step, so the single anchor mountain gets as large as the region allows.
        for (int variant = 0; variant < factors.length * 2; variant++) {
            double factor = factors[variant / 2];
            Random rng = new Random(mix(baseSeed, 0xABC123L + variant * 0x9E3779B97F4A7C15L, 0L, 0L));
            // Draw the same leading shape rolls as the natural path; only the base scale is fitted externally.
            double scaleRoll = 0.92 + rng.nextDouble() * 0.42;
            int type = rng.nextInt(4);
            double naturalScale = scaleRoll * (0.92 + 0.20 * rugged);
            // Fit only shrinks: fill the available anchor biome up to, but never beyond, the natural full-size
            // all-biomes massif scale (large circular worlds keep normal mountain sizes).
            double scale = Math.min(naturalScale, avail * factor / 70.0 * scaleRoll * (0.92 + 0.20 * rugged));
            scale = Math.max(0.08, Math.min(2.6, scale));
            Builder fb = new Builder(cx, cz, baseH, scale, rng);
            switch (type) {
                case 0 -> this.buildCitadel(fb, rng);
                case 1 -> this.buildRidge(fb, rng);
                case 2 -> this.buildDome(fb, rng);
                default -> this.buildRingCrown(fb, rng);
            }
            fb.stabilizeProtrusions();
            double warpAmp = 1.9 + 0.8 * rugged;
            double reach = fb.reach + warpAmp * 1.6 + 3.0;
            Site site = new Site(cellX, cellZ, cx, cz, type, true, reach, fb.topEstimate,
                fb.prims.toArray(new PrimitiveSculpt.Prim[0]), fb.cuts.toArray(new PrimitiveSculpt.Cut[0]),
                rng.nextDouble() * 360.0, rng.nextDouble() * 360.0, warpAmp);
            smallest = site;
            double fittedReach = this.anchorMassifFits(site, owner, avail);
            if (fittedReach > 0.0) {
                // Store the measured sculpted footprint radius (plus a safety margin) instead of the very
                // conservative builder reach, so route/overlap queries match the real mountain and never steal
                // chunks from a neighbouring floating-island sea pocket.
                Site fittedSite = new Site(cellX, cellZ, cx, cz, type, true, fittedReach, site.topEstimate,
                    site.prims, site.cuts, site.wxPhase, site.wzPhase, site.warpAmp);
                fittedSite.fpOriginX = site.fpOriginX;
                fittedSite.fpOriginZ = site.fpOriginZ;
                fittedSite.fpStep = site.fpStep;
                fittedSite.fpCols = site.fpCols;
                fittedSite.fpRows = site.fpRows;
                fittedSite.footprintMask = site.footprintMask;
                return fittedSite;
            }
        }
        return smallest;
    }

    /**
     * Returns the measured sculpted rock footprint radius plus a safety margin when the actual rock stays inside the
     * biome owner (step grid + 2-block boundary margin), or -1 when it protrudes outside.
     */
    private double anchorMassifFits(Site site, int owner, double avail) {
        int count = BiomeBorderField.biomeCount();
        double lim = Math.min(site.reach, avail * 1.8 + 10.0);
        int half = (int) Math.ceil(lim);
        int step = 2;
        int cells = (2 * half) / step + 2;
        boolean[] hit = new boolean[cells * cells];
        int minX = (int) Math.floor(site.centerX) - half;
        int minZ = (int) Math.floor(site.centerZ) - half;
        List<int[]> spans = new ArrayList<>();
        for (int gx = 0; gx < cells; gx++) {
            for (int gz = 0; gz < cells; gz++) {
                int bx = minX + gx * step;
                int bz = minZ + gz * step;
                double px = bx + 0.5;
                double pz = bz + 0.5;
                double dx = px - site.centerX;
                double dz = pz - site.centerZ;
                if (dx * dx + dz * dz > lim * lim) {
                    continue;
                }
                int groundTop = (int) Math.floor(this.baseHeight(bx, bz));
                spans.clear();
                PrimitiveSculpt.appendSpans(site.prims, site.cuts, site.warpAmp, site.wxPhase, site.wzPhase,
                    this.noise, bx, bz, groundTop, spans);
                if (!spans.isEmpty()) {
                    hit[gx * cells + gz] = true;
                }
            }
        }
        double[] mx = {-2.0, 0.0, 2.0, -1.5, 1.5, -1.5, 1.5, 0.0};
        double[] mz = {0.0, -2.0, 0.0, -1.5, -1.5, 1.5, 1.5, 2.0};
        double maxR = 0.0;
        for (int gx = 0; gx < cells; gx++) {
            for (int gz = 0; gz < cells; gz++) {
                if (!hit[gx * cells + gz]) {
                    continue;
                }
                int bx = minX + gx * step;
                int bz = minZ + gz * step;
                double dx = bx + 0.5 - site.centerX;
                double dz = bz + 0.5 - site.centerZ;
                double rr = Math.sqrt(dx * dx + dz * dz);
                if (rr > maxR) {
                    maxR = rr;
                }
                if (BiomeBorderField.biomeIndexAt(bx + 0.5, bz + 0.5, this.borderGrid, count) != owner) {
                    return -1.0;
                }
                boolean boundary = gx == 0 || gz == 0 || gx == cells - 1 || gz == cells - 1;
                if (!boundary) {
                    int stride = cells;
                    boundary = !(hit[(gx - 1) * stride + gz] && hit[(gx + 1) * stride + gz]
                        && hit[gx * stride + gz - 1] && hit[gx * stride + gz + 1]
                        && hit[(gx - 1) * stride + gz - 1] && hit[(gx + 1) * stride + gz + 1]
                        && hit[(gx - 1) * stride + gz + 1] && hit[(gx + 1) * stride + gz - 1]);
                }
                if (boundary) {
                    for (int k = 0; k < mx.length; k++) {
                        if (BiomeBorderField.biomeIndexAt(bx + 0.5 + mx[k], bz + 0.5 + mz[k], this.borderGrid, count)
                            != owner) {
                            return -1.0;
                        }
                    }
                }
            }
        }
        site.fpOriginX = minX;
        site.fpOriginZ = minZ;
        site.fpStep = step;
        site.fpCols = cells;
        site.fpRows = cells;
        site.footprintMask = hit;
        return maxR + 4.0;
    }

    private Site computeCrag(long cellX, long cellZ) {
        Random rng = new Random(mix(mix(this.seed, CRAG_SALT, cellX, cellZ), 0x71B9C4L, 0L, 0L));
        if (BiomeBorderField.isAnchorWorld() || rng.nextDouble() > CRAG_CHANCE) {
            return null;
        }
        for (int attempt = 0; attempt < 4; attempt++) {
            double cx = cellX * CRAG_CELL + CRAG_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 36.0;
            double cz = cellZ * CRAG_CELL + CRAG_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 36.0;
            if (this.borderGrid > 0 && !this.centerInMountainsBiome(cx, cz)) {
                continue;
            }
            double baseH = this.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            double rugged = this.ruggedness(cx, cz);
            double scale = (0.76 + rng.nextDouble() * 0.58) * (0.85 + 0.25 * rugged)
                * AnchorLayout.featureScale();
            int type = rng.nextInt(3);
            double preReach = 26.0 * scale + 4.0;
            if (this.overlapsMassif(cx, cz, preReach)) {
                continue;
            }
            if (this.borderGrid > 0 && this.overlapsHigherPriorityRoute((int) Math.floor(cx - preReach),
                (int) Math.floor(cz - preReach), (int) Math.ceil(cx + preReach),
                (int) Math.ceil(cz + preReach))) {
                continue;
            }
            Builder fb = new Builder(cx, cz, baseH, scale, rng);
            switch (type) {
                case 0 -> this.buildCragCluster(fb, rng);
                case 1 -> this.buildCragSpire(fb, rng);
                default -> this.buildCragBoulders(fb, rng);
            }
            fb.stabilizeProtrusions();
            double warpAmp = 0.9 + 0.4 * rugged;
            double reach = fb.reach + warpAmp * 1.4 + 2.0;
            if (this.overlapsMassif(cx, cz, reach)) {
                continue;
            }
            if (this.borderGrid > 0) {
                if (this.overlapsOceanWater(cx, cz, reach)
                    || this.overlapsHigherPriorityRoute((int) Math.floor(cx - reach), (int) Math.floor(cz - reach),
                        (int) Math.ceil(cx + reach), (int) Math.ceil(cz + reach))) {
                    continue;
                }
            }
            return new Site(cellX, cellZ, cx, cz, type, false, reach, fb.topEstimate,
                fb.prims.toArray(new PrimitiveSculpt.Prim[0]), fb.cuts.toArray(new PrimitiveSculpt.Cut[0]),
                rng.nextDouble() * 360.0, rng.nextDouble() * 360.0, warpAmp);
        }
        return null;
    }

    /**
     * Conservative check keeping mountain footprints off the sea: samples the footprint ring and rejects a site if
     * any sample lies in the smooth ocean region or on blended sea-floor height. Land-biome borders are safe because
     * all delegates share the global combined height and every footprint chunk is routed to the Mountains delegate.
     */
    private boolean overlapsOceanWater(double cx, double cz, double reach) {
        if (this.borderGrid <= 0) {
            return false;
        }
        // Only actual sea water is excluded: dry coastal slopes in the ocean region are valid land and may host
        // mountains (Chunk routing gives mountain footprints priority, and shared ocean fill handles any edge water).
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

    private boolean centerInMountainsBiome(double cx, double cz) {
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.mountainsIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return false;
        }
        return BiomeBorderField.lowBiomeIndexAt(cx, cz, this.borderGrid, count) == idx
            || BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count) == idx;
    }

    private boolean overlapsMassif(double cx, double cz, double reach) {
        long mcx = Math.floorDiv((long) Math.floor(cx), MASSIF_CELL);
        long mcz = Math.floorDiv((long) Math.floor(cz), MASSIF_CELL);
        for (long dx = -1; dx <= 1; dx++) {
            for (long dz = -1; dz <= 1; dz++) {
                Site big = this.massifAt(mcx + dx, mcz + dz);
                if (big == null) {
                    continue;
                }
                double ddx = big.centerX - cx;
                double ddz = big.centerZ - cz;
                double r = reach + big.reach + 5.0;
                if (ddx * ddx + ddz * ddz < r * r) {
                    return true;
                }
            }
        }
        return false;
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

    // ---------------------------------------------------------------------------------------------
    // Builder handles
    // ---------------------------------------------------------------------------------------------

    static final class Cyl {
        final double x, z, top, rx, rz, tiltX, tiltZ, refY, angle;

        Cyl(double x, double z, double top, double rx, double rz, double tiltX, double tiltZ,
            double refY, double angle) {
            this.x = x;
            this.z = z;
            this.top = top;
            this.rx = rx;
            this.rz = rz;
            this.tiltX = tiltX;
            this.tiltZ = tiltZ;
            this.refY = refY;
            this.angle = angle;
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

        double radiusAt(double worldAngle) {
            double rel = worldAngle - this.angle;
            double cs = Math.cos(rel);
            double sn = Math.sin(rel);
            return 1.0 / Math.sqrt((cs / this.rx) * (cs / this.rx) + (sn / this.rz) * (sn / this.rz));
        }
    }

    private final class Builder {
        final double cx;
        final double cz;
        final double baseH;
        final int baseTop;
        final double scale;
        final Random rng;
        final List<PrimitiveSculpt.Prim> prims = new ArrayList<>();
        final List<PrimitiveSculpt.Cut> cuts = new ArrayList<>();
        double reach = 0.0;
        int topEstimate;

        Builder(double cx, double cz, double baseH, double scale, Random rng) {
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

        Cyl cyl(double x, double z, double rx, double rz, double topY, double bevel, double tiltU, double tiltV) {
            tiltU = clamp(tiltU, -3.5, 3.5);
            tiltV = clamp(tiltV, -3.5, 3.5);
            double angle = this.rng.nextDouble() * Math.PI;
            double height = Math.max(1.0, topY - this.baseTop);
            double shift = (0.4 + this.rng.nextDouble() * 0.85) * Math.min(7.5, height * 0.09);
            double leanAngle = this.rng.nextDouble() * Math.PI * 2.0;
            double tiltX = Math.cos(leanAngle) * shift / height;
            double tiltZ = Math.sin(leanAngle) * shift / height;
            double refY = this.baseTop + 1.0;
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            this.prims.add(PrimitiveSculpt.cyl(x, refY, z, rx, rz, topY, angle, tiltX, tiltZ,
                bevel, tiltU, tiltV, phase, phase2));
            this.touch(x + tiltX * height * 0.5, z + tiltZ * height * 0.5, Math.max(rx, rz) + shift * 0.5);
            this.topEstimate = Math.max(this.topEstimate,
                (int) Math.floor(topY + Math.abs(tiltU) + Math.abs(tiltV) + 2.0));
            return new Cyl(x, z, topY, rx, rz, tiltX, tiltZ, refY, angle);
        }

        void cone(double x, double z, double topY, double rx, double rz, double bottomScale,
                  double bottomY, double tiltU, double tiltV) {
            double angle = this.rng.nextDouble() * Math.PI;
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            this.prims.add(PrimitiveSculpt.cone(x, bottomY, z, topY, rx, rz, bottomScale, angle,
                tiltU, tiltV, phase, phase2));
            this.touch(x, z, Math.max(rx, rz) * Math.max(1.0, bottomScale));
            this.topEstimate = Math.max(this.topEstimate,
                (int) Math.floor(topY + Math.abs(tiltU) + Math.abs(tiltV) + 2.0));
        }

        void disc(double x, double z, double topBlockY, double rx, double rz, double halfThick, double angle,
                  double tiltX, double tiltZ) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            double cy = topBlockY + 0.5 - halfThick;
            this.prims.add(PrimitiveSculpt.disc(x, cy, z, rx, rz, halfThick, angle, tiltX, tiltZ, phase, phase2));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(topBlockY + 2.0));
        }

        void blob(double x, double yCenter, double z, double rx, double ry, double rz, double angle) {
            double phase = this.rng.nextDouble() * Math.PI * 2.0;
            double phase2 = this.rng.nextDouble() * Math.PI * 2.0;
            double shearX = (this.rng.nextDouble() * 2.0 - 1.0) * 0.15;
            double shearZ = (this.rng.nextDouble() * 2.0 - 1.0) * 0.15;
            this.prims.add(PrimitiveSculpt.blob(x, yCenter, z, rx, ry, rz, angle,
                shearX, shearZ, phase, phase2));
            this.touch(x, z, Math.max(rx, rz));
            this.topEstimate = Math.max(this.topEstimate, (int) Math.floor(yCenter + ry + 1.0));
        }

        void cut(double x, double yBlockCenter, double z, double rx, double ry, double rz, double angle) {
            this.cuts.add(PrimitiveSculpt.cut(x, yBlockCenter, z, rx, ry, rz, angle,
                this.rng.nextDouble() * Math.PI * 2.0, this.rng.nextDouble() * Math.PI * 2.0));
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
            int seg = clampInt((int) Math.round(len / 2.6), 8, 22);
            for (int i = 0; i <= seg; i++) {
                double t = i / (double) seg;
                double x = x0 + dx * t + px * bow * 4.0 * t * (1.0 - t);
                double z = z0 + dz * t + pz * bow * 4.0 * t * (1.0 - t);
                double y = y0 + (y1 - y0) * t + upAmp * 4.0 * t * (1.0 - t);
                double taper = 0.76 + 0.36 * Math.sin(Math.PI * t);
                double r = tube * taper;
                this.blob(x, y, z, r * 1.06, r, r * 0.96, i * 0.71);
            }
        }

        void arch(double x0, double z0, double top0, double x1, double z1, double top1) {
            this.archImpl(x0, z0, top0, x1, z1, top1, 0.42, 0.70,
                (1.7 + this.rng.nextDouble() * 1.3) * this.scale,
                (2.4 + this.rng.nextDouble() * 4.4) * this.scale, 3.2 * this.scale);
        }

        void archBig(double x0, double z0, double top0, double x1, double z1, double top1,
                     double fracLo, double fracHi, double tube, double upAmp) {
            this.archImpl(x0, z0, top0, x1, z1, top1, fracLo, fracHi, tube, upAmp, 2.8 * this.scale);
        }

        /** Torus-like loop (or partial hook) built from a ring of merged blobs. */
        void ring(double x, double y, double z, double radius, double tube, double planeAngle,
                  double startAngle, double arcLen) {
            int seg = clampInt((int) Math.round(Math.abs(arcLen) * radius / 1.25), 10, 28);
            for (int i = 0; i <= seg; i++) {
                double t = startAngle + arcLen * (i / (double) seg);
                double hr = radius * Math.cos(t);
                double vy = radius * Math.sin(t);
                double bx = x + Math.cos(planeAngle) * hr;
                double bz = z + Math.sin(planeAngle) * hr;
                double by = y + vy;
                double taper = 0.84 + 0.28 * Math.sin(Math.PI * (i / (double) seg));
                double r = tube * taper;
                this.blob(bx, by, bz, r * 1.08, r, r * 1.02, planeAngle + t * 0.7);
            }
        }

        void ovalWindow(double x, double z, double yMid, double rx, double rz, double angle,
                        double cutRx, double cutRy, boolean through) {
            double cs = Math.cos(angle);
            double sn = Math.sin(angle);
            if (through) {
                this.cut(x, yMid, z, cutRx, cutRy, rz * 2.2 + 2.5, angle);
            } else {
                boolean alongX = this.rng.nextBoolean();
                double side = this.rng.nextBoolean() ? 1.0 : -1.0;
                double offX;
                double offZ;
                if (alongX) {
                    double off = side * rx * 0.70;
                    offX = cs * off;
                    offZ = sn * off;
                } else {
                    double off = side * rz * 0.70;
                    offX = -sn * off;
                    offZ = cs * off;
                }
                this.cut(x + offX, yMid, z + offZ, cutRx, cutRy, Math.max(cutRx, 1.7), angle);
            }
        }

        void cave(double x, double z, double rx, double rz, double topY, double minFrac, double maxFrac,
                  double radiusMul) {
            double h = Math.max(1.0, topY - this.baseTop);
            double yMid = this.baseTop + Math.max(1.5, h * (minFrac + this.rng.nextDouble() * (maxFrac - minFrac)));
            double dir = this.rng.nextDouble() * Math.PI * 2.0;
            double dist = (rx + rz) * 0.34;
            double cxCut = x + Math.cos(dir) * dist;
            double czCut = z + Math.sin(dir) * dist;
            double r = (2.0 + this.rng.nextDouble() * 1.7) * this.scale * radiusMul;
            double ry = (1.8 + this.rng.nextDouble() * 1.5) * Math.min(radiusMul, 1.9);
            this.cut(cxCut, yMid, czCut, r * 1.15, ry, r, dir);
        }

        void randomBite(Cyl c, Random rng, double sizeMul) {
            double frac = 0.12 + rng.nextDouble() * 0.72;
            double y = this.baseTop + (c.top - this.baseTop) * frac;
            double a = rng.nextDouble() * Math.PI * 2.0;
            double cr = c.radiusAt(a);
            double dist = cr * (0.62 + rng.nextDouble() * 0.58);
            double bx = c.xAt(y) + Math.cos(a) * dist;
            double bz = c.zAt(y) + Math.sin(a) * dist;
            double size = Math.max(c.rx, c.rz) * (0.28 + rng.nextDouble() * 0.30) * sizeMul;
            double ry = Math.max(1.3, size * (0.62 + rng.nextDouble() * 0.55));
            this.cut(bx, y, bz, size * (1.0 + rng.nextDouble() * 0.35), ry,
                size * (0.95 + rng.nextDouble() * 0.35), rng.nextDouble() * Math.PI);
        }

        void capBite(double x, double topY, double z, double rx, double rz, Random rng, double sizeMul) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double bx = x + Math.cos(a) * rx * (0.70 + rng.nextDouble() * 0.36);
            double bz = z + Math.sin(a) * rz * (0.70 + rng.nextDouble() * 0.36);
            double size = (1.3 + rng.nextDouble() * 1.8) * this.scale * sizeMul;
            double ry = (1.0 + rng.nextDouble() * 1.5) * sizeMul;
            this.cut(bx, topY - rng.nextDouble() * 1.8 * this.scale, bz,
                size * (0.85 + rng.nextDouble() * 0.55), ry, size * (0.85 + rng.nextDouble() * 0.55),
                rng.nextDouble() * Math.PI);
        }

        /** Horizontal shelf/balcony sticking out of a column side; its top blocks read as a grassy/snowy ledge. */
        void balcony(Cyl c, double angle, double frac, double sizeMul) {
            double y = this.baseTop + (c.top - this.baseTop) * frac;
            if (y < this.baseTop + 2.0 || y > c.top - 1.0) {
                return;
            }
            double cr = c.radiusAt(angle);
            double lenRad = (3.0 + this.rng.nextDouble() * 2.5) * this.scale * sizeMul;
            double tanHalf = (2.6 + this.rng.nextDouble() * 2.9) * this.scale * sizeMul;
            double outDist = cr + lenRad * 0.42;
            double bx = c.xAt(y) + Math.cos(angle) * outDist;
            double bz = c.zAt(y) + Math.sin(angle) * outDist;
            double top = y + (this.rng.nextDouble() * 0.8 - 0.3) * this.scale;
            this.disc(bx, bz, top, lenRad, tanHalf, (0.72 + this.rng.nextDouble() * 0.55) * this.scale,
                angle, (this.rng.nextDouble() * 2.0 - 1.0) * 0.035,
                (this.rng.nextDouble() * 2.0 - 1.0) * 0.035);
            if (this.rng.nextDouble() < 0.60) {
                double br = (1.2 + this.rng.nextDouble() * 1.0) * this.scale * sizeMul;
                this.blob(c.xAt(y - 2.0) + Math.cos(angle) * (cr + lenRad * 0.22), y - 1.7 - this.rng.nextDouble(),
                    c.zAt(y - 2.0) + Math.sin(angle) * (cr + lenRad * 0.22), br * 1.2, br * 0.8, br * 1.1, angle);
            }
        }

        /** Broad boulder/apron skirt merging all primitives into one wide mountain silhouette. */
        void mountainSkirt(double radius, double rise, int count) {
            for (int i = 0; i < count; i++) {
                double a = this.rng.nextDouble() * Math.PI * 2.0;
                double d = radius * (0.30 + this.rng.nextDouble() * 0.48);
                double br = radius * (0.28 + this.rng.nextDouble() * 0.20);
                double h = rise * (0.35 + this.rng.nextDouble() * 0.55);
                double by = this.baseTop + h * 0.36;
                this.blob(this.cx + Math.cos(a) * d, by, this.cz + Math.sin(a) * d,
                    br, h, br * (0.72 + this.rng.nextDouble() * 0.40), a + this.rng.nextDouble());
                if (this.rng.nextDouble() < 0.55) {
                    double sa = this.rng.nextDouble() * Math.PI * 2.0;
                    double sy = this.baseTop + h * (0.55 + this.rng.nextDouble() * 0.35);
                    double sr = br * (0.72 + this.rng.nextDouble() * 0.40);
                    this.disc(this.cx + Math.cos(sa) * d * 0.85, this.cz + Math.sin(sa) * d * 0.85, sy,
                        sr, sr * (0.64 + this.rng.nextDouble() * 0.32), (0.9 + this.rng.nextDouble() * 0.9) * this.scale,
                        sa, (this.rng.nextDouble() * 2.0 - 1.0) * 0.035,
                        (this.rng.nextDouble() * 2.0 - 1.0) * 0.035);
                }
            }
        }

        /** Spiral of overlapping walked shelves around a column; 1-1.2 block rise per step. */
        void ledgeSpiral(Cyl c, Random rng, double startAngle, int steps, double rise, double sizeMul) {
            double dir = rng.nextBoolean() ? 1.0 : -1.0;
            double a = startAngle;
            for (int i = 0; i < steps; i++) {
                double y = this.baseTop + 2.0 + i * rise;
                if (y >= c.top - 2.0) {
                    break;
                }
                double cr = c.radiusAt(a);
                double rr = (1.7 + rng.nextDouble() * 1.25) * this.scale * sizeMul;
                double sx = c.xAt(y) + Math.cos(a) * (cr + rr * 0.42);
                double sz = c.zAt(y) + Math.sin(a) * (cr + rr * 0.42);
                this.disc(sx, sz, y, rr, rr * (0.72 + rng.nextDouble() * 0.30),
                    (0.65 + rng.nextDouble() * 0.35) * this.scale, a,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.025, (rng.nextDouble() * 2.0 - 1.0) * 0.025);
                a += dir * (0.52 + rng.nextDouble() * 0.28);
            }
        }

        /**
         * Post-build pass fixing floating rounded parts: low overhanging blobs/shelves get a flared rock
         * buttress down to the ground; high detached bulges get lower connecting lobes that merge them smoothly
         * into the mountain body (never touching the ground).
         */
        void stabilizeProtrusions() {
            int original = this.prims.size();
            List<PrimitiveSculpt.Prim> source = new ArrayList<>(this.prims.subList(0, original));
            double lowBand = 15.0 * this.scale;
            double minBlobR = 2.8 * this.scale;
            for (PrimitiveSculpt.Prim p : source) {
                if (p.kind == PrimitiveSculpt.BLOB) {
                    double rx = p.a, ry = p.b, rz = p.c;
                    if (Math.max(rx, rz) < minBlobR) {
                        continue;
                    }
                    double bottom = p.cy - ry;
                    double above = bottom - this.baseTop;
                    if (above <= 1.5) {
                        continue;
                    }
                    if (this.groundedColumn(p.cx, p.cz, bottom)) {
                        continue;
                    }
                    if (above <= lowBand) {
                        // Low floating sphere/bulge: flared rock root straight down to the ground.
                        double topR = Math.max(2.2 * this.scale, Math.min(rx, rz) * 0.52);
                        this.cone(p.cx, p.cz, bottom + ry * 0.55, topR, topR * 0.86,
                            1.45 + this.rng.nextDouble() * 0.25, this.baseTop - 4.0,
                            (this.rng.nextDouble() * 2.0 - 1.0) * 0.6 * this.scale,
                            (this.rng.nextDouble() * 2.0 - 1.0) * 0.6 * this.scale);
                    } else {
                        // Higher bulge: bridge smoothly from the mountain body underneath (never to ground).
                        double dx = this.cx - p.cx;
                        double dz = this.cz - p.cz;
                        double len = Math.hypot(dx, dz);
                        if (len < 1.0e-4) {
                            dx = 1.0;
                            dz = 0.0;
                            len = 1.0;
                        }
                        double ux = dx / len;
                        double uz = dz / len;
                        for (int k = 1; k <= 2; k++) {
                            double t = k == 1 ? 0.32 : 0.58;
                            double ox = p.cx + ux * rx * t;
                            double oz = p.cz + uz * rz * t;
                            double oy = p.cy - ry * (0.55 + 0.55 * (k - 1)) - 0.8 * this.scale;
                            double sx = rx * (k == 1 ? 0.84 : 0.72);
                            double sy = ry * (k == 1 ? 0.85 : 0.72);
                            double sz = rz * (k == 1 ? 0.84 : 0.72);
                            this.blob(ox, oy, oz, sx, sy, sz, p.phase + k * 0.8);
                        }
                    }
                } else if (p.kind == PrimitiveSculpt.DISC) {
                    double rx = p.a, rz = p.b, halfThick = p.c;
                    if (Math.max(rx, rz) < 4.0 * this.scale) {
                        continue;
                    }
                    double bottom = p.cy - halfThick;
                    double above = bottom - this.baseTop;
                    if (above <= 2.5 || above > lowBand * 1.25) {
                        continue;
                    }
                    // Low wide shelf: support the outer rim with a flared rock root.
                    double outX = p.cx - this.cx;
                    double outZ = p.cz - this.cz;
                    double len = Math.hypot(outX, outZ);
                    if (len < 1.0e-4) {
                        double a = this.rng.nextDouble() * Math.PI * 2.0;
                        outX = Math.cos(a);
                        outZ = Math.sin(a);
                    } else {
                        outX /= len;
                        outZ /= len;
                    }
                    double rr = Math.min(rx, rz) * 0.42;
                    double topR = Math.max(2.2 * this.scale, rr * 0.48);
                    this.cone(p.cx + outX * rr * 0.55, p.cz + outZ * rr * 0.55,
                        bottom + halfThick * 1.1, topR, topR * 0.88,
                        1.50 + this.rng.nextDouble() * 0.25, this.baseTop - 4.0,
                        (this.rng.nextDouble() * 2.0 - 1.0) * 0.6 * this.scale,
                        (this.rng.nextDouble() * 2.0 - 1.0) * 0.6 * this.scale);
                }
            }
        }

        private boolean groundedColumn(double wx, double wz, double upToY) {
            List<int[]> spans = new ArrayList<>();
            PrimitiveSculpt.appendSpans(this.prims.toArray(new PrimitiveSculpt.Prim[0]),
                this.cuts.toArray(new PrimitiveSculpt.Cut[0]), 0.0, 0.0, 0.0, MountainsField.this.noise,
                (int) Math.floor(wx), (int) Math.floor(wz), this.baseTop, spans);
            int need = (int) Math.floor(upToY);
            for (int[] sp : spans) {
                if (sp[0] <= this.baseTop + 4 && sp[1] >= need - 2) {
                    return true;
                }
            }
            return false;
        }

        void footBoulders(double radius, int count) {
            for (int i = 0; i < count; i++) {
                double a = this.rng.nextDouble() * Math.PI * 2.0;
                double d = radius * (1.08 + this.rng.nextDouble() * 0.42);
                double bx = this.cx + Math.cos(a) * d;
                double bz = this.cz + Math.sin(a) * d;
                double br = (1.4 + this.rng.nextDouble() * 1.6) * this.scale;
                double bh = (1.2 + this.rng.nextDouble() * 1.6) * this.scale;
                if (this.rng.nextDouble() < 0.55) {
                    this.blob(bx, this.baseH + bh * 0.6, bz, br * 1.25, bh, br * 0.95, a);
                } else {
                    this.cyl(bx, bz, br, br * (0.72 + this.rng.nextDouble() * 0.4),
                        this.baseTop + bh * 1.5 + this.rng.nextDouble() * 2.0,
                        0.6 * this.scale, (this.rng.nextDouble() * 2.0 - 1.0) * 2.0,
                        (this.rng.nextDouble() * 2.0 - 1.0) * 2.0);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Builders: massifs
    // ---------------------------------------------------------------------------------------------

    private void buildCitadel(Builder fb, Random rng) {
        int n = 5 + rng.nextInt(4);
        double spread = (12.0 + rng.nextDouble() * 17.0) * fb.scale;
        Cyl[] cols = new Cyl[n];
        double[] ppx = new double[n];
        double[] ppz = new double[n];
        double[] prx = new double[n];
        double[] prz = new double[n];
        double[] ptop = new double[n];
        double[] pang = new double[n];
        for (int i = 0; i < n; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = i == 0 ? rng.nextDouble() * 3.2 * fb.scale
                : spread * (0.20 + 0.80 * Math.pow(rng.nextDouble(), 0.82));
            double px = fb.cx + Math.cos(ang) * dist;
            double pz = fb.cz + Math.sin(ang) * dist;
            double rb = (5.0 + rng.nextDouble() * 5.6) * fb.scale;
            double ra = rb * (0.72 + rng.nextDouble() * 0.56);
            double h = (i == 0 ? 62.0 + rng.nextDouble() * 50.0 : 28.0 + rng.nextDouble() * 62.0) * fb.scale;
            h = Math.min(h, 132.0);
            ppx[i] = px;
            ppz[i] = pz;
            prx[i] = rb;
            prz[i] = ra;
            pang[i] = rng.nextDouble() * Math.PI;
            ptop[i] = fb.baseTop + Math.floor(h);
            if (rng.nextDouble() < 0.26 && i > 0) {
                // Wide-based cone buttress rising into a narrow flat top.
                fb.cone(px, pz, ptop[i], prx[i] * (0.42 + rng.nextDouble() * 0.30),
                    prz[i] * (0.42 + rng.nextDouble() * 0.30), 1.9 + rng.nextDouble() * 1.5,
                    fb.baseTop - 3.0, (rng.nextDouble() * 2.0 - 1.0) * 1.5,
                    (rng.nextDouble() * 2.0 - 1.0) * 1.5);
            } else {
                double bevel = (0.8 + rng.nextDouble() * 2.2) * fb.scale;
                double tiltU = (rng.nextDouble() * 2.0 - 1.0) * Math.min(8.0, ra * 0.75);
                double tiltV = (rng.nextDouble() * 2.0 - 1.0) * Math.min(8.0, rb * 0.75);
                cols[i] = fb.cyl(px, pz, prx[i], prz[i], ptop[i], bevel, tiltU, tiltV);
                // Bulging boulder belts breaking up the column silhouette.
                int belts = 1 + rng.nextInt(3);
                for (int k = 0; k < belts; k++) {
                    double fy = 0.18 + rng.nextDouble() * 0.55;
                    double y = fb.baseTop + (ptop[i] - fb.baseTop) * fy;
                    double ba = rng.nextDouble() * Math.PI * 2.0;
                    double off = prx[i] * (0.15 + rng.nextDouble() * 0.35);
                    fb.blob(cols[i].xAt(y) + Math.cos(ba) * off, y, cols[i].zAt(y) + Math.sin(ba) * off,
                        prx[i] * (0.85 + rng.nextDouble() * 0.42), (2.4 + rng.nextDouble() * 3.6) * fb.scale,
                        prz[i] * (0.85 + rng.nextDouble() * 0.42), ba);
                }
            }
            if (rng.nextDouble() < 0.78) {
                fb.blob(px, fb.baseH + 1.6 + rng.nextDouble() * 2.0, pz,
                    prx[i] * (1.12 + rng.nextDouble() * 0.30), (2.0 + rng.nextDouble() * 2.8) * fb.scale,
                    prz[i] * (1.12 + rng.nextDouble() * 0.30), rng.nextDouble() * Math.PI);
            }
        }
        // Replace missing cone entries with handles pointing at their tops for shelf/window placement.
        for (int i = 0; i < n; i++) {
            if (cols[i] == null) {
                cols[i] = new Cyl(ppx[i], ppz[i], ptop[i], prx[i] * 0.5, prz[i] * 0.5, 0.0, 0.0,
                    fb.baseTop + 1.0, 0.0);
            }
        }
        double maxColH = 0.0;
        for (int i = 0; i < n; i++) {
            maxColH = Math.max(maxColH, ptop[i] - fb.baseTop);
        }
        // Broad central primitive core gluing all columns into one high mountain body.
        fb.cone(fb.cx, fb.cz, fb.baseTop + maxColH * 0.80, (8.5 + rng.nextDouble() * 4.0) * fb.scale,
            (7.0 + rng.nextDouble() * 3.5) * fb.scale, 2.1 + rng.nextDouble() * 0.9, fb.baseTop - 4.0,
            (rng.nextDouble() * 2.0 - 1.0) * 1.4, (rng.nextDouble() * 2.0 - 1.0) * 1.4);
        int sideCores = 1 + rng.nextInt(2);
        for (int c = 0; c < sideCores; c++) {
            double ca = rng.nextDouble() * Math.PI * 2.0;
            double cd = spread * (0.45 + rng.nextDouble() * 0.40);
            fb.cone(fb.cx + Math.cos(ca) * cd, fb.cz + Math.sin(ca) * cd,
                fb.baseTop + maxColH * (0.48 + rng.nextDouble() * 0.26),
                (5.5 + rng.nextDouble() * 3.0) * fb.scale, (4.8 + rng.nextDouble() * 2.6) * fb.scale,
                1.8 + rng.nextDouble() * 0.7, fb.baseTop - 3.0,
                (rng.nextDouble() * 2.0 - 1.0) * 1.4, (rng.nextDouble() * 2.0 - 1.0) * 1.4);
        }
        fb.mountainSkirt(spread * 1.15 + 11.0 * fb.scale, 36.0 * fb.scale, 5 + rng.nextInt(4));
        // Large table terraces / shoulders merged between columns.
        int shoulders = 3 + rng.nextInt(3);
        for (int k = 0; k < shoulders; k++) {
            int i = rng.nextInt(n);
            double y = fb.baseTop + (ptop[i] - fb.baseTop) * (0.22 + rng.nextDouble() * 0.44);
            double rr = (8.0 + rng.nextDouble() * 9.0) * fb.scale;
            double sx = cols[i].xAt(y) + (rng.nextDouble() * 2.0 - 1.0) * 5.0 * fb.scale;
            double sz = cols[i].zAt(y) + (rng.nextDouble() * 2.0 - 1.0) * 5.0 * fb.scale;
            fb.disc(sx, sz, y, rr, rr * (0.68 + rng.nextDouble() * 0.30),
                (1.2 + rng.nextDouble() * 1.5) * fb.scale, rng.nextDouble() * Math.PI,
                (rng.nextDouble() * 2.0 - 1.0) * 0.035, (rng.nextDouble() * 2.0 - 1.0) * 0.035);
            if (rng.nextDouble() < 0.6) {
                fb.capBite(sx, y, sz, rr, rr * 0.85, rng, 1.0);
            }
        }
        // Caps on top columns.
        for (int i = 0; i < n; i++) {
            if (rng.nextDouble() < 0.60) {
                double capR = Math.min(16.0, Math.max(prx[i], prz[i]) * (1.2 + rng.nextDouble() * 0.5));
                double cy = ptop[i] - rng.nextDouble() * 1.5 * fb.scale;
                fb.disc(cols[i].xAt(cy), cols[i].zAt(cy), cy, capR, capR * (0.68 + rng.nextDouble() * 0.25),
                    (1.1 + rng.nextDouble() * 1.1) * fb.scale, rng.nextDouble() * Math.PI,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.03, (rng.nextDouble() * 2.0 - 1.0) * 0.03);
            }
        }
        // Joining arches.
        int arches = 1 + rng.nextInt(3);
        for (int k = 0; k < arches; k++) {
            int a = rng.nextInt(n);
            int b = (a + 1 + rng.nextInt(Math.max(1, n - 1))) % n;
            Cyl c0 = cols[a];
            Cyl c1 = cols[b];
            double f = 0.34 + rng.nextDouble() * 0.30;
            fb.archBig(c0.xAtFrac(fb.baseTop, f), c0.zAtFrac(fb.baseTop, f), ptop[a],
                c1.xAtFrac(fb.baseTop, f), c1.zAtFrac(fb.baseTop, f), ptop[b],
                f - 0.05, f + 0.13, (1.8 + rng.nextDouble() * 1.4) * fb.scale,
                (2.4 + rng.nextDouble() * 3.8) * fb.scale);
        }
        // Protruding ring loops like handles on the giant columns.
        int rings = 2 + rng.nextInt(3);
        for (int k = 0; k < rings; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double y = fb.baseTop + (c.top - fb.baseTop) * (0.36 + rng.nextDouble() * 0.42);
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            double planeAngle = outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.55;
            double ringR = (3.4 + rng.nextDouble() * 3.6) * fb.scale;
            if (y - ringR < fb.baseTop + 1.0) {
                y = fb.baseTop + 2.0 + ringR;
            }
            double cr = c.radiusAt(planeAngle);
            double rx = c.xAt(y) + Math.cos(planeAngle) * (cr + ringR * 0.42);
            double rz = c.zAt(y) + Math.sin(planeAngle) * (cr + ringR * 0.42);
            double arc = rng.nextDouble() < 0.65 ? Math.PI * 2.0 : Math.PI * (1.35 + rng.nextDouble() * 0.35);
            fb.ring(rx, y, rz, ringR, (0.95 + rng.nextDouble() * 0.60) * fb.scale,
                planeAngle, rng.nextDouble() * Math.PI * 2.0, arc);
        }
        // Stacked balconies on facades (reference blockout shelves).
        int facades = 1 + rng.nextInt(2);
        for (int f = 0; f < facades; f++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            double a = outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.35;
            int count = 3 + rng.nextInt(4);
            for (int k = 0; k < count; k++) {
                double frac = 0.18 + 0.58 * ((k + rng.nextDouble() * 0.4) / count);
                fb.balcony(c, a + (rng.nextDouble() * 2.0 - 1.0) * 0.4, frac,
                    0.75 + rng.nextDouble() * 0.55);
            }
        }
        int balconies = 5 + rng.nextInt(5);
        for (int k = 0; k < balconies; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            fb.balcony(c, outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.95, 0.14 + rng.nextDouble() * 0.62,
                0.78 + rng.nextDouble() * 0.50);
        }
        // Oval windows.
        int windows = 2 + rng.nextInt(4);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double frac = 0.18 + rng.nextDouble() * 0.50;
            double y = fb.baseTop + (c.top - fb.baseTop) * frac;
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double cxw = c.xAt(y);
            double czw = c.zAt(y);
            double cr = c.radiusAt(angle);
            fb.ovalWindow(cxw, czw, y, prx[i], prz[i], angle,
                cr * (0.24 + rng.nextDouble() * 0.20), (2.6 + rng.nextDouble() * 3.4) * fb.scale, rng.nextBoolean());
        }
        // Caves and bites.
        int caves = 4 + rng.nextInt(4);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double fr = 0.08 + rng.nextDouble() * 0.44;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), prx[i], prz[i], ptop[i], fr,
                Math.min(0.72, fr + 0.16), 1.15 + rng.nextDouble() * 0.5);
        }
        int bites = 5 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(n)], rng, 1.1);
        }
        // Climbable spiral ledges on the main column and one flank.
        fb.ledgeSpiral(cols[0], rng, rng.nextDouble() * Math.PI * 2.0,
            clampInt((int) Math.floor((ptop[0] - fb.baseTop) / 5.5), 5, 14), 1.05 + rng.nextDouble() * 0.2, 1.0);
        if (n > 1) {
            fb.ledgeSpiral(cols[1 + rng.nextInt(n - 1)], rng, rng.nextDouble() * Math.PI * 2.0,
                4 + rng.nextInt(4), 1.05, 0.9);
        }
        // Outer satellite pinnacles.
        int pinnacles = 2 + rng.nextInt(3);
        for (int k = 0; k < pinnacles; k++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = spread * (1.05 + rng.nextDouble() * 0.28);
            double px = fb.cx + Math.cos(a) * d;
            double pz = fb.cz + Math.sin(a) * d;
            double rr = (2.0 + rng.nextDouble() * 2.8) * fb.scale;
            double h = (9.0 + rng.nextDouble() * 24.0) * fb.scale;
            fb.cyl(px, pz, rr, rr * (0.72 + rng.nextDouble() * 0.42), fb.baseTop + Math.floor(h),
                0.7 * fb.scale, (rng.nextDouble() * 2.0 - 1.0) * rr * 0.5,
                (rng.nextDouble() * 2.0 - 1.0) * rr * 0.5);
        }
        fb.footBoulders(spread + 6.0 * fb.scale, 4 + rng.nextInt(4));
    }

    private void buildRidge(Builder fb, Random rng) {
        int n = 6 + rng.nextInt(4);
        double totalLen = (54.0 + rng.nextDouble() * 44.0) * fb.scale;
        double baseAngle = rng.nextDouble() * Math.PI * 2.0;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * totalLen * 0.18;
        Cyl[] cols = new Cyl[n];
        double[] ptop = new double[n];
        double[] prx = new double[n];
        double[] prz = new double[n];
        double[] ppx = new double[n];
        double[] ppz = new double[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) (n - 1) - 0.5;
            double along = t * totalLen;
            double perp = bend * (1.0 - 4.0 * t * t)
                + (rng.nextDouble() * 2.0 - 1.0) * 4.0 * fb.scale;
            double px = fb.cx + Math.cos(baseAngle) * along - Math.sin(baseAngle) * perp;
            double pz = fb.cz + Math.sin(baseAngle) * along + Math.cos(baseAngle) * perp;
            double centerWeight = Math.max(0.0, 1.0 - Math.abs(t) * 1.7);
            double h = (26.0 + centerWeight * centerWeight * 74.0 + rng.nextDouble() * 20.0) * fb.scale;
            h = Math.min(h, 128.0);
            double rb = (4.8 + rng.nextDouble() * 4.4 + centerWeight * 2.6) * fb.scale;
            double ra = rb * (0.72 + rng.nextDouble() * 0.55);
            ppx[i] = px;
            ppz[i] = pz;
            prx[i] = rb;
            prz[i] = ra;
            ptop[i] = fb.baseTop + Math.floor(h);
            double bevel = (0.8 + rng.nextDouble() * 2.0) * fb.scale;
            double tiltU = (rng.nextDouble() * 2.0 - 1.0) * Math.min(8.0, ra * 0.7);
            double tiltV = (rng.nextDouble() * 2.0 - 1.0) * Math.min(8.0, rb * 0.7);
            if (i > 0 && i < n - 1 && rng.nextDouble() < 0.22) {
                fb.cone(px, pz, ptop[i], prx[i] * 0.45, prz[i] * 0.45, 1.8 + rng.nextDouble() * 1.3,
                    fb.baseTop - 2.0, (rng.nextDouble() * 2.0 - 1.0) * 1.4,
                    (rng.nextDouble() * 2.0 - 1.0) * 1.4);
                cols[i] = new Cyl(px, pz, ptop[i], prx[i] * 0.5, prz[i] * 0.5, 0.0, 0.0, fb.baseTop + 1.0, 0.0);
            } else {
                cols[i] = fb.cyl(px, pz, prx[i], prz[i], ptop[i], bevel, tiltU, tiltV);
                double bulgeY = fb.baseTop + (ptop[i] - fb.baseTop) * (0.24 + rng.nextDouble() * 0.42);
                double ba = rng.nextDouble() * Math.PI * 2.0;
                fb.blob(cols[i].xAt(bulgeY) + Math.cos(ba) * prx[i] * 0.25,
                    bulgeY, cols[i].zAt(bulgeY) + Math.sin(ba) * prz[i] * 0.25,
                    prx[i] * (0.92 + rng.nextDouble() * 0.35), (2.8 + rng.nextDouble() * 3.2) * fb.scale,
                    prz[i] * (0.92 + rng.nextDouble() * 0.35), ba);
            }
            if (rng.nextDouble() < 0.85) {
                fb.blob(px, fb.baseH + 1.6 + rng.nextDouble() * 2.2, pz,
                    prx[i] * (1.30 + rng.nextDouble() * 0.28), (3.0 + rng.nextDouble() * 3.4) * fb.scale,
                    prz[i] * (1.30 + rng.nextDouble() * 0.28), rng.nextDouble() * Math.PI);
            }
            if (rng.nextDouble() < 0.5) {
                double shY = fb.baseTop + (ptop[i] - fb.baseTop) * (0.18 + rng.nextDouble() * 0.26);
                double shR = Math.max(prx[i], prz[i]) * (1.7 + rng.nextDouble() * 0.9);
                fb.disc(cols[i].xAt(shY), cols[i].zAt(shY), shY, shR, shR * (0.68 + rng.nextDouble() * 0.25),
                    (1.0 + rng.nextDouble() * 1.0) * fb.scale, rng.nextDouble() * Math.PI,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.03, (rng.nextDouble() * 2.0 - 1.0) * 0.03);
            }
            if (i > 0) {
                // Saddle fill between neighbouring columns.
                int prev = i - 1;
                double mx = (ppx[prev] + ppx[i]) * 0.5;
                double mz = (ppz[prev] + ppz[i]) * 0.5;
                double minTop = Math.min(ptop[prev], ptop[i]);
                double y = fb.baseTop + (minTop - fb.baseTop) * (0.35 + rng.nextDouble() * 0.25);
                fb.blob(mx, y, mz, (5.0 + rng.nextDouble() * 4.0) * fb.scale,
                    (4.0 + rng.nextDouble() * 4.0) * fb.scale, (5.0 + rng.nextDouble() * 4.0) * fb.scale,
                    baseAngle + rng.nextDouble());
            }
        }
        double maxRidgeH = 0.0;
        for (int i = 0; i < n; i++) {
            maxRidgeH = Math.max(maxRidgeH, ptop[i] - fb.baseTop);
        }
        fb.cone(fb.cx, fb.cz, fb.baseTop + maxRidgeH * 0.78, (8.0 + rng.nextDouble() * 4.0) * fb.scale,
            (7.0 + rng.nextDouble() * 3.5) * fb.scale, 2.0 + rng.nextDouble() * 0.8, fb.baseTop - 4.0,
            (rng.nextDouble() * 2.0 - 1.0) * 1.3, (rng.nextDouble() * 2.0 - 1.0) * 1.3);
        int ridgeCores = 2 + rng.nextInt(2);
        for (int c = 0; c < ridgeCores; c++) {
            double t = (rng.nextDouble() - 0.5) * 0.80;
            double along = t * totalLen;
            double perp = bend * (1.0 - 4.0 * t * t);
            double px = fb.cx + Math.cos(baseAngle) * along - Math.sin(baseAngle) * perp;
            double pz = fb.cz + Math.sin(baseAngle) * along + Math.cos(baseAngle) * perp;
            double cw = Math.max(0.30, 1.0 - Math.abs(t) * 1.5);
            fb.cone(px, pz, fb.baseTop + maxRidgeH * (0.42 + 0.30 * cw + rng.nextDouble() * 0.08),
                (5.2 + rng.nextDouble() * 3.0) * fb.scale, (4.8 + rng.nextDouble() * 2.6) * fb.scale,
                1.8 + rng.nextDouble() * 0.8, fb.baseTop - 3.0,
                (rng.nextDouble() * 2.0 - 1.0) * 1.2, (rng.nextDouble() * 2.0 - 1.0) * 1.2);
        }
        int arches = 2 + rng.nextInt(3);
        for (int k = 0; k < arches; k++) {
            int a = rng.nextInt(n - 1);
            int b = Math.min(n - 1, a + 1 + rng.nextInt(2));
            double f = 0.30 + rng.nextDouble() * 0.36;
            fb.archBig(cols[a].xAtFrac(fb.baseTop, f), cols[a].zAtFrac(fb.baseTop, f), ptop[a],
                cols[b].xAtFrac(fb.baseTop, f), cols[b].zAtFrac(fb.baseTop, f), ptop[b],
                f - 0.05, f + 0.12, (1.7 + rng.nextDouble() * 1.2) * fb.scale,
                (2.2 + rng.nextDouble() * 3.4) * fb.scale);
        }
        int rings = 1 + rng.nextInt(2);
        for (int k = 0; k < rings; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double y = fb.baseTop + (c.top - fb.baseTop) * (0.36 + rng.nextDouble() * 0.36);
            double sideAngle = baseAngle + Math.PI * 0.5 + (rng.nextBoolean() ? 0.0 : Math.PI);
            if (Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0) {
                double toward = Math.atan2(c.z - fb.cz, c.x - fb.cx);
                sideAngle = Math.abs(Math.atan2(Math.sin(toward - sideAngle), Math.cos(toward - sideAngle)))
                    < Math.PI * 0.5 ? sideAngle : sideAngle + Math.PI;
            }
            double planeAngle = sideAngle + (rng.nextDouble() * 2.0 - 1.0) * 0.45;
            double ringR = (2.8 + rng.nextDouble() * 3.0) * fb.scale;
            if (y - ringR < fb.baseTop + 1.0) {
                y = fb.baseTop + 2.0 + ringR;
            }
            double cr = c.radiusAt(planeAngle);
            fb.ring(c.xAt(y) + Math.cos(planeAngle) * (cr + ringR * 0.42), y,
                c.zAt(y) + Math.sin(planeAngle) * (cr + ringR * 0.42), ringR,
                (0.82 + rng.nextDouble() * 0.55) * fb.scale, planeAngle,
                rng.nextDouble() * Math.PI * 2.0, Math.PI * (1.4 + rng.nextDouble() * 0.6));
        }
        int balconies = 6 + rng.nextInt(5);
        for (int k = 0; k < balconies; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double outBase = baseAngle + Math.PI * 0.5 + (rng.nextBoolean() ? 0.0 : Math.PI);
            if (Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0) {
                double toward = Math.atan2(c.z - fb.cz, c.x - fb.cx);
                outBase = Math.abs(Math.atan2(Math.sin(toward - outBase), Math.cos(toward - outBase)))
                    < Math.PI * 0.5 ? outBase : outBase + Math.PI;
            }
            double angle = outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.85;
            fb.balcony(c, angle, 0.16 + rng.nextDouble() * 0.62, 0.78 + rng.nextDouble() * 0.45);
        }
        if (rng.nextBoolean()) {
            int i = n / 2;
            Cyl c = cols[i];
            double toward = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx)
                : baseAngle + Math.PI * 0.5;
            double a = toward + (rng.nextDouble() * 2.0 - 1.0) * 0.45;
            int count = 3 + rng.nextInt(3);
            for (int k = 0; k < count; k++) {
                fb.balcony(c, a + (rng.nextDouble() * 2.0 - 1.0) * 0.35,
                    0.20 + 0.55 * ((k + rng.nextDouble() * 0.35) / count), 0.72 + rng.nextDouble() * 0.45);
            }
        }
        int windows = 2 + rng.nextInt(3);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double frac = 0.22 + rng.nextDouble() * 0.45;
            double y = fb.baseTop + (c.top - fb.baseTop) * frac;
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double cr = c.radiusAt(angle);
            fb.ovalWindow(c.xAt(y), c.zAt(y), y, prx[i], prz[i], angle,
                cr * (0.24 + rng.nextDouble() * 0.18), (2.4 + rng.nextDouble() * 3.0) * fb.scale, rng.nextBoolean());
        }
        int caves = 4 + rng.nextInt(4);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double fr = 0.08 + rng.nextDouble() * 0.42;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), prx[i], prz[i], ptop[i], fr,
                Math.min(0.70, fr + 0.16), 1.1 + rng.nextDouble() * 0.5);
        }
        int bites = 5 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(n)], rng, 1.05);
        }
        fb.ledgeSpiral(cols[n / 2], rng, baseAngle, 6 + rng.nextInt(5), 1.05, 0.95);
        fb.ledgeSpiral(cols[rng.nextInt(n)], rng, rng.nextDouble() * Math.PI * 2.0, 4 + rng.nextInt(3), 1.05, 0.85);
        fb.footBoulders(totalLen * 0.60, 5 + rng.nextInt(4));
    }

    private void buildDome(Builder fb, Random rng) {
        double peakH = (72.0 + rng.nextDouble() * 46.0) * Math.min(1.20, fb.scale);
        peakH = Math.min(peakH, 124.0);
        double baseR = (32.0 + rng.nextDouble() * 16.0) * fb.scale;
        int tiers = 5 + rng.nextInt(4);
        for (int t = 0; t < tiers; t++) {
            double f = t / (double) (tiers - 1);
            double y = fb.baseTop + peakH * (0.16 + 0.68 * f);
            double shrink = 1.0 - 0.64 * f;
            double rx = baseR * shrink * (0.82 + rng.nextDouble() * 0.32);
            double rz = baseR * shrink * (0.74 + rng.nextDouble() * 0.34);
            double ry = peakH * (0.17 + rng.nextDouble() * 0.10);
            double a = rng.nextDouble() * Math.PI * 2.0;
            double off = baseR * 0.20 * (1.0 - f) * rng.nextDouble();
            fb.blob(fb.cx + Math.cos(a) * off, y, fb.cz + Math.sin(a) * off,
                rx, ry, rz, rng.nextDouble() * Math.PI);
        }
        fb.cone(fb.cx, fb.cz, fb.baseTop + peakH * 0.90, baseR * (0.34 + rng.nextDouble() * 0.10),
            baseR * (0.28 + rng.nextDouble() * 0.10), 1.8 + rng.nextDouble() * 0.7, fb.baseTop - 4.0,
            (rng.nextDouble() * 2.0 - 1.0) * 1.4, (rng.nextDouble() * 2.0 - 1.0) * 1.4);
        fb.mountainSkirt(baseR * 1.08, peakH * 0.62, 6 + rng.nextInt(4));
        // Side buttress boulders forming broad shoulders.
        int buttresses = 5 + rng.nextInt(4);
        for (int k = 0; k < buttresses; k++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = baseR * (0.48 + rng.nextDouble() * 0.42);
            double br = (12.0 + rng.nextDouble() * 10.0) * fb.scale;
            double by = fb.baseTop + (10.0 + rng.nextDouble() * peakH * 0.36);
            fb.blob(fb.cx + Math.cos(a) * d, by, fb.cz + Math.sin(a) * d,
                br, (8.0 + rng.nextDouble() * 11.0) * fb.scale, br * (0.78 + rng.nextDouble() * 0.30),
                a + rng.nextDouble());
        }
        // Broad terrace shoulders around the massif base.
        int terraces = 2 + rng.nextInt(3);
        for (int k = 0; k < terraces; k++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = baseR * (0.55 + rng.nextDouble() * 0.45);
            double ty = fb.baseTop + (8.0 + rng.nextDouble() * peakH * 0.34);
            double tr = (8.0 + rng.nextDouble() * 7.0) * fb.scale;
            fb.disc(fb.cx + Math.cos(a) * d, fb.cz + Math.sin(a) * d, ty, tr,
                tr * (0.66 + rng.nextDouble() * 0.30), (1.2 + rng.nextDouble() * 1.2) * fb.scale,
                rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.03,
                (rng.nextDouble() * 2.0 - 1.0) * 0.03);
        }
        // Shoulder / summit columns and cones.
        int colsN = 2 + rng.nextInt(3);
        Cyl[] cols = new Cyl[colsN];
        double[] tops = new double[colsN];
        for (int i = 0; i < colsN; i++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = i == 0 ? (rng.nextDouble() * 4.0 * fb.scale) : baseR * (0.28 + rng.nextDouble() * 0.34);
            double px = fb.cx + Math.cos(a) * d;
            double pz = fb.cz + Math.sin(a) * d;
            double h = i == 0 ? peakH * (0.86 + rng.nextDouble() * 0.16) : peakH * (0.46 + rng.nextDouble() * 0.34);
            double rr = (i == 0 ? 3.8 + rng.nextDouble() * 3.0 : 2.6 + rng.nextDouble() * 3.0) * fb.scale;
            tops[i] = fb.baseTop + Math.floor(Math.min(130.0, h + 10.0 * fb.scale * i));
            if (rng.nextDouble() < 0.45) {
                fb.cone(px, pz, tops[i], rr * 0.5, rr * 0.42, 1.9 + rng.nextDouble() * 1.4,
                    fb.baseTop - 2.0, (rng.nextDouble() * 2.0 - 1.0) * 1.4,
                    (rng.nextDouble() * 2.0 - 1.0) * 1.4);
                cols[i] = new Cyl(px, pz, tops[i], rr * 0.5, rr * 0.42, 0.0, 0.0, fb.baseTop + 1.0, 0.0);
            } else {
                cols[i] = fb.cyl(px, pz, rr, rr * (0.72 + rng.nextDouble() * 0.45), tops[i],
                    (0.8 + rng.nextDouble() * 1.8) * fb.scale,
                    (rng.nextDouble() * 2.0 - 1.0) * Math.min(6.0, rr * 0.7),
                    (rng.nextDouble() * 2.0 - 1.0) * Math.min(6.0, rr * 0.7));
            }
        }
        // Summit caps / broad snow shelves.
        int caps = 2 + rng.nextInt(2);
        for (int k = 0; k < caps; k++) {
            int i = rng.nextInt(colsN);
            double capR = Math.min(15.0, Math.max(cols[i].rx, cols[i].rz) * (1.4 + rng.nextDouble() * 0.6));
            double cy = tops[i] - rng.nextDouble() * 1.5 * fb.scale;
            fb.disc(cols[i].xAt(cy), cols[i].zAt(cy), cy, capR, capR * (0.68 + rng.nextDouble() * 0.26),
                (1.2 + rng.nextDouble() * 1.0) * fb.scale, rng.nextDouble() * Math.PI,
                (rng.nextDouble() * 2.0 - 1.0) * 0.03, (rng.nextDouble() * 2.0 - 1.0) * 0.03);
            if (rng.nextDouble() < 0.55) {
                fb.capBite(cols[i].xAt(cy), cy, cols[i].zAt(cy), capR, capR * 0.82, rng, 1.0);
            }
        }
        // Arches between shoulder columns and rings on flanks.
        if (colsN >= 2) {
            int a = 0;
            int b = 1 + rng.nextInt(colsN - 1);
            double f = 0.35 + rng.nextDouble() * 0.25;
            fb.archBig(cols[a].xAtFrac(fb.baseTop, f), cols[a].zAtFrac(fb.baseTop, f), tops[a],
                cols[b].xAtFrac(fb.baseTop, f), cols[b].zAtFrac(fb.baseTop, f), tops[b],
                f - 0.05, f + 0.12, (1.7 + rng.nextDouble() * 1.2) * fb.scale,
                (2.2 + rng.nextDouble() * 3.2) * fb.scale);
        }
        int rings = 1 + rng.nextInt(2);
        for (int k = 0; k < rings; k++) {
            int i = rng.nextInt(colsN);
            Cyl c = cols[i];
            double y = fb.baseTop + (c.top - fb.baseTop) * (0.36 + rng.nextDouble() * 0.36);
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            double planeAngle = outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.5;
            double ringR = (3.0 + rng.nextDouble() * 3.2) * fb.scale;
            if (y - ringR < fb.baseTop + 1.0) {
                y = fb.baseTop + 2.0 + ringR;
            }
            double cr = c.radiusAt(planeAngle);
            fb.ring(c.xAt(y) + Math.cos(planeAngle) * (cr + ringR * 0.42), y,
                c.zAt(y) + Math.sin(planeAngle) * (cr + ringR * 0.42), ringR,
                (0.82 + rng.nextDouble() * 0.55) * fb.scale, planeAngle,
                rng.nextDouble() * Math.PI * 2.0, Math.PI * (1.4 + rng.nextDouble() * 0.6));
        }
        int balconies = 5 + rng.nextInt(5);
        for (int k = 0; k < balconies; k++) {
            int i = rng.nextInt(colsN);
            Cyl c = cols[i];
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            fb.balcony(c, outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.95,
                0.16 + rng.nextDouble() * 0.62, 0.8 + rng.nextDouble() * 0.5);
        }
        int windows = 2 + rng.nextInt(3);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(colsN);
            Cyl c = cols[i];
            double frac = 0.22 + rng.nextDouble() * 0.42;
            double y = fb.baseTop + (c.top - fb.baseTop) * frac;
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double cr = c.radiusAt(angle);
            fb.ovalWindow(c.xAt(y), c.zAt(y), y, c.rx, c.rz, angle,
                cr * (0.24 + rng.nextDouble() * 0.18), (2.4 + rng.nextDouble() * 3.0) * fb.scale, rng.nextBoolean());
        }
        int caves = 4 + rng.nextInt(4);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(colsN);
            Cyl c = cols[i];
            double fr = 0.08 + rng.nextDouble() * 0.42;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), c.rx, c.rz, tops[i], fr,
                Math.min(0.70, fr + 0.15), 1.1 + rng.nextDouble() * 0.45);
        }
        fb.ledgeSpiral(cols[0], rng, rng.nextDouble() * Math.PI * 2.0, 6 + rng.nextInt(5), 1.05, 0.95);
        int bites = 5 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(colsN)], rng, 1.05);
        }
        fb.footBoulders(baseR * 1.02, 4 + rng.nextInt(4));
    }

    private void buildRingCrown(Builder fb, Random rng) {
        int n = 4 + rng.nextInt(3);
        double spread = (11.0 + rng.nextDouble() * 15.0) * fb.scale;
        Cyl[] cols = new Cyl[n];
        double[] ptop = new double[n];
        double[] ppx = new double[n];
        double[] ppz = new double[n];
        for (int i = 0; i < n; i++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = i == 0 ? rng.nextDouble() * 3.0 * fb.scale
                : spread * (0.45 + 0.55 * rng.nextDouble());
            double px = fb.cx + Math.cos(a) * d;
            double pz = fb.cz + Math.sin(a) * d;
            double rb = (5.0 + rng.nextDouble() * 4.8) * fb.scale;
            double ra = rb * (0.72 + rng.nextDouble() * 0.5);
            double h = (i == 0 ? 48.0 + rng.nextDouble() * 52.0 : 26.0 + rng.nextDouble() * 48.0) * fb.scale;
            h = Math.min(h, 128.0);
            ppx[i] = px;
            ppz[i] = pz;
            ptop[i] = fb.baseTop + Math.floor(h);
            cols[i] = fb.cyl(px, pz, rb, ra, ptop[i], (0.9 + rng.nextDouble() * 2.0) * fb.scale,
                (rng.nextDouble() * 2.0 - 1.0) * Math.min(7.0, ra * 0.7),
                (rng.nextDouble() * 2.0 - 1.0) * Math.min(7.0, rb * 0.7));
            fb.blob(px, fb.baseH + 1.6 + rng.nextDouble() * 1.7, pz,
                rb * (1.15 + rng.nextDouble() * 0.24), (2.0 + rng.nextDouble() * 2.4) * fb.scale,
                ra * (1.15 + rng.nextDouble() * 0.24), rng.nextDouble() * Math.PI);
        }
        double maxCrownH = 0.0;
        for (int i = 0; i < n; i++) {
            maxCrownH = Math.max(maxCrownH, ptop[i] - fb.baseTop);
        }
        fb.cone(fb.cx, fb.cz, fb.baseTop + maxCrownH * 0.80, (8.0 + rng.nextDouble() * 4.0) * fb.scale,
            (6.8 + rng.nextDouble() * 3.4) * fb.scale, 2.0 + rng.nextDouble() * 0.8, fb.baseTop - 4.0,
            (rng.nextDouble() * 2.0 - 1.0) * 1.3, (rng.nextDouble() * 2.0 - 1.0) * 1.3);
        fb.mountainSkirt(spread * 1.12 + 10.0 * fb.scale, 34.0 * fb.scale, 5 + rng.nextInt(4));
        // Large loop rings crowning the massif.
        int rings = 3 + rng.nextInt(2);
        for (int k = 0; k < rings; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double y = fb.baseTop + (c.top - fb.baseTop) * (0.40 + rng.nextDouble() * 0.38);
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            double planeAngle = outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.5;
            double ringR = (4.6 + rng.nextDouble() * 4.4) * fb.scale;
            if (y - ringR < fb.baseTop + 1.0) {
                y = fb.baseTop + 2.0 + ringR;
            }
            double cr = c.radiusAt(planeAngle);
            fb.ring(c.xAt(y) + Math.cos(planeAngle) * (cr + ringR * 0.42), y,
                c.zAt(y) + Math.sin(planeAngle) * (cr + ringR * 0.42), ringR,
                (1.05 + rng.nextDouble() * 0.70) * fb.scale, planeAngle,
                rng.nextDouble() * Math.PI * 2.0, Math.PI * (1.55 + rng.nextDouble() * 0.45));
        }
        // Arches between columns.
        int arches = 1 + rng.nextInt(2);
        for (int k = 0; k < arches; k++) {
            int a = rng.nextInt(n);
            int b = (a + 1 + rng.nextInt(Math.max(1, n - 1))) % n;
            double f = 0.30 + rng.nextDouble() * 0.30;
            fb.archBig(cols[a].xAtFrac(fb.baseTop, f), cols[a].zAtFrac(fb.baseTop, f), ptop[a],
                cols[b].xAtFrac(fb.baseTop, f), cols[b].zAtFrac(fb.baseTop, f), ptop[b],
                f - 0.05, f + 0.13, (1.7 + rng.nextDouble() * 1.2) * fb.scale,
                (2.4 + rng.nextDouble() * 3.4) * fb.scale);
        }
        int balconies = 5 + rng.nextInt(5);
        for (int k = 0; k < balconies; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double outBase = Math.hypot(c.x - fb.cx, c.z - fb.cz) > 2.0
                ? Math.atan2(c.z - fb.cz, c.x - fb.cx) : rng.nextDouble() * Math.PI * 2.0;
            fb.balcony(c, outBase + (rng.nextDouble() * 2.0 - 1.0) * 0.95,
                0.14 + rng.nextDouble() * 0.64, 0.78 + rng.nextDouble() * 0.5);
        }
        int windows = 2 + rng.nextInt(3);
        for (int k = 0; k < windows; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double frac = 0.20 + rng.nextDouble() * 0.46;
            double y = fb.baseTop + (c.top - fb.baseTop) * frac;
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double cr = c.radiusAt(angle);
            fb.ovalWindow(c.xAt(y), c.zAt(y), y, c.rx, c.rz, angle,
                cr * (0.24 + rng.nextDouble() * 0.18), (2.4 + rng.nextDouble() * 3.0) * fb.scale, rng.nextBoolean());
        }
        int caves = 4 + rng.nextInt(4);
        for (int k = 0; k < caves; k++) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double fr = 0.08 + rng.nextDouble() * 0.42;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), c.rx, c.rz, ptop[i], fr,
                Math.min(0.70, fr + 0.16), 1.1 + rng.nextDouble() * 0.45);
        }
        int bites = 5 + rng.nextInt(5);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(n)], rng, 1.1);
        }
        fb.ledgeSpiral(cols[0], rng, rng.nextDouble() * Math.PI * 2.0, 6 + rng.nextInt(5), 1.05, 0.95);
        fb.footBoulders(spread + 6.0 * fb.scale, 3 + rng.nextInt(4));
    }

    // ---------------------------------------------------------------------------------------------
    // Builders: crags
    // ---------------------------------------------------------------------------------------------

    private void buildCragCluster(Builder fb, Random rng) {
        int n = 2 + rng.nextInt(4);
        double spread = (4.0 + rng.nextDouble() * 5.0) * fb.scale;
        Cyl[] cols = new Cyl[n];
        double[] tops = new double[n];
        for (int i = 0; i < n; i++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = i == 0 ? rng.nextDouble() * 2.0 * fb.scale : spread * (0.35 + 0.65 * rng.nextDouble());
            double px = fb.cx + Math.cos(a) * d;
            double pz = fb.cz + Math.sin(a) * d;
            double rb = (2.0 + rng.nextDouble() * 2.4) * fb.scale;
            double ra = rb * (0.72 + rng.nextDouble() * 0.48);
            double h = (i == 0 ? 12.0 + rng.nextDouble() * 14.0 : 6.0 + rng.nextDouble() * 17.0) * fb.scale;
            tops[i] = fb.baseTop + Math.floor(h);
            cols[i] = fb.cyl(px, pz, rb, ra, tops[i], (0.7 + rng.nextDouble() * 1.3) * fb.scale,
                (rng.nextDouble() * 2.0 - 1.0) * Math.min(4.0, ra * 0.6),
                (rng.nextDouble() * 2.0 - 1.0) * Math.min(4.0, rb * 0.6));
            if (rng.nextDouble() < 0.75) {
                fb.blob(px, fb.baseH + 1.0 + rng.nextDouble(), pz,
                    rb * (1.10 + rng.nextDouble() * 0.28), 1.4 + rng.nextDouble() * 1.4,
                    ra * (1.10 + rng.nextDouble() * 0.28), rng.nextDouble() * Math.PI);
            }
            if (rng.nextDouble() < 0.35) {
                double y = fb.baseTop + (tops[i] - fb.baseTop) * (0.35 + rng.nextDouble() * 0.35);
                double ba = rng.nextDouble() * Math.PI * 2.0;
                fb.blob(cols[i].xAt(y) + Math.cos(ba) * rb * 0.35, y,
                    cols[i].zAt(y) + Math.sin(ba) * ra * 0.35,
                    rb * (0.8 + rng.nextDouble() * 0.3), 1.8 + rng.nextDouble() * 2.2,
                    ra * (0.8 + rng.nextDouble() * 0.3), ba);
            }
        }
        if (rng.nextDouble() < 0.58) {
            int i = rng.nextInt(n);
            double rr = Math.min(7.5, Math.max(cols[i].rx, cols[i].rz) * (1.25 + rng.nextDouble() * 0.45));
            fb.disc(cols[i].xAt(tops[i]), cols[i].zAt(tops[i]), tops[i], rr, rr * (0.7 + rng.nextDouble() * 0.25),
                (0.9 + rng.nextDouble() * 0.9) * fb.scale, rng.nextDouble() * Math.PI,
                (rng.nextDouble() * 2.0 - 1.0) * 0.04, (rng.nextDouble() * 2.0 - 1.0) * 0.04);
        }
        if (n >= 2 && rng.nextDouble() < 0.45) {
            int a = rng.nextInt(n);
            int b = (a + 1 + rng.nextInt(n - 1)) % n;
            double f = 0.44 + rng.nextDouble() * 0.2;
            fb.archBig(cols[a].xAtFrac(fb.baseTop, f), cols[a].zAtFrac(fb.baseTop, f), tops[a],
                cols[b].xAtFrac(fb.baseTop, f), cols[b].zAtFrac(fb.baseTop, f), tops[b],
                f - 0.05, f + 0.12, (1.0 + rng.nextDouble() * 0.5) * fb.scale,
                (1.2 + rng.nextDouble() * 1.4) * fb.scale);
        }
        if (n > 0 && tops[0] - fb.baseTop > 14 && rng.nextDouble() < 0.30) {
            Cyl c = cols[rng.nextInt(n)];
            double y = fb.baseTop + (c.top - fb.baseTop) * 0.62;
            double planeAngle = rng.nextDouble() * Math.PI * 2.0;
            double ringR = (1.6 + rng.nextDouble() * 1.8) * fb.scale;
            if (y - ringR < fb.baseTop + 1.0) {
                y = fb.baseTop + 2.0 + ringR;
            }
            double cr = c.radiusAt(planeAngle);
            fb.ring(c.xAt(y) + Math.cos(planeAngle) * (cr + ringR * 0.12), y,
                c.zAt(y) + Math.sin(planeAngle) * (cr + ringR * 0.12), ringR,
                (0.5 + rng.nextDouble() * 0.28) * fb.scale, planeAngle,
                rng.nextDouble() * Math.PI * 2.0, Math.PI * (1.45 + rng.nextDouble() * 0.5));
        }
        int balconies = 1 + rng.nextInt(3);
        for (int k = 0; k < balconies; k++) {
            fb.balcony(cols[rng.nextInt(n)], rng.nextDouble() * Math.PI * 2.0,
                0.25 + rng.nextDouble() * 0.45, 0.85 + rng.nextDouble() * 0.35);
        }
        if (rng.nextDouble() < 0.45) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double frac = 0.34 + rng.nextDouble() * 0.28;
            double y = fb.baseTop + (c.top - fb.baseTop) * frac;
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double cr = c.radiusAt(angle);
            fb.ovalWindow(c.xAt(y), c.zAt(y), y, c.rx, c.rz, angle,
                cr * (0.26 + rng.nextDouble() * 0.16), 2.2 + rng.nextDouble() * 2.4, rng.nextBoolean());
        }
        if (rng.nextDouble() < 0.55) {
            int i = rng.nextInt(n);
            Cyl c = cols[i];
            double fr = 0.12 + rng.nextDouble() * 0.34;
            fb.cave(c.xAtFrac(fb.baseTop, fr), c.zAtFrac(fb.baseTop, fr), c.rx, c.rz, tops[i], fr,
                Math.min(0.68, fr + 0.16), 1.15);
        }
        int bites = 2 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(cols[rng.nextInt(n)], rng, 1.05);
        }
        if (rng.nextDouble() < 0.45) {
            fb.ledgeSpiral(cols[0], rng, rng.nextDouble() * Math.PI * 2.0, 3 + rng.nextInt(3), 1.05, 0.8);
        }
        fb.footBoulders(spread + 4.0 * fb.scale, 2 + rng.nextInt(3));
    }

    private void buildCragSpire(Builder fb, Random rng) {
        double rb = (2.8 + rng.nextDouble() * 2.6) * fb.scale;
        double ra = rb * (0.70 + rng.nextDouble() * 0.5);
        double top = fb.baseTop + Math.floor((16.0 + rng.nextDouble() * 20.0) * fb.scale);
        Cyl c = fb.cyl(fb.cx, fb.cz, rb, ra, top, (0.8 + rng.nextDouble() * 1.5) * fb.scale,
            (rng.nextDouble() * 2.0 - 1.0) * Math.min(5.0, ra * 0.65),
            (rng.nextDouble() * 2.0 - 1.0) * Math.min(5.0, rb * 0.65));
        fb.blob(fb.cx, fb.baseH + 1.2 + rng.nextDouble(), fb.cz, rb * 1.32, 1.8 + rng.nextDouble() * 1.8,
            ra * 1.32, rng.nextDouble() * Math.PI);
        int stubs = 1 + rng.nextInt(3);
        Cyl[] stubsCols = new Cyl[stubs];
        for (int i = 0; i < stubs; i++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = ((rb + ra) * 0.5 + 1.2 + rng.nextDouble() * 1.8) * fb.scale;
            double sr = (0.8 + rng.nextDouble() * 1.2) * fb.scale;
            double sh = 4.0 + rng.nextDouble() * 13.0;
            stubsCols[i] = fb.cyl(fb.cx + Math.cos(a) * d, fb.cz + Math.sin(a) * d, sr, sr * 0.82,
                fb.baseTop + Math.floor(sh), 0.5 * fb.scale, (rng.nextDouble() * 2.0 - 1.0) * 1.5,
                (rng.nextDouble() * 2.0 - 1.0) * 1.5);
        }
        int balconies = 1 + rng.nextInt(3);
        for (int k = 0; k < balconies; k++) {
            fb.balcony(c, rng.nextDouble() * Math.PI * 2.0, 0.32 + rng.nextDouble() * 0.40,
                0.8 + rng.nextDouble() * 0.4);
        }
        if (rng.nextDouble() < 0.5) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double y = fb.baseTop + (c.top - fb.baseTop) * (0.40 + rng.nextDouble() * 0.28);
            double cr = c.radiusAt(angle);
            fb.ovalWindow(c.xAt(y), c.zAt(y), y, c.rx, c.rz, angle,
                cr * (0.28 + rng.nextDouble() * 0.14), 2.5 + rng.nextDouble() * 2.2, rng.nextBoolean());
        }
        if (rng.nextDouble() < 0.35) {
            double planeAngle = rng.nextDouble() * Math.PI * 2.0;
            double ringR = (1.4 + rng.nextDouble() * 1.4) * fb.scale;
            double y = Math.max(fb.baseTop + 2.0 + ringR, fb.baseTop + (c.top - fb.baseTop) * 0.62);
            double cr = c.radiusAt(planeAngle);
            fb.ring(c.xAt(y) + Math.cos(planeAngle) * (cr + ringR * 0.12), y,
                c.zAt(y) + Math.sin(planeAngle) * (cr + ringR * 0.12), ringR,
                0.5 * fb.scale + rng.nextDouble() * 0.25, planeAngle,
                rng.nextDouble() * Math.PI * 2.0, Math.PI * (1.5 + rng.nextDouble() * 0.45));
        }
        if (rng.nextDouble() < 0.5) {
            fb.cave(c.xAtFrac(fb.baseTop, 0.25), c.zAtFrac(fb.baseTop, 0.25), rb, ra, top, 0.18, 0.35, 1.1);
        }
        int bites = 2 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(rng.nextDouble() < 0.7 ? c : stubsCols[rng.nextInt(stubs)], rng, 1.0);
        }
        if (rng.nextDouble() < 0.5) {
            fb.ledgeSpiral(c, rng, rng.nextDouble() * Math.PI * 2.0, 3 + rng.nextInt(3), 1.05, 0.8);
        }
        fb.footBoulders(((rb + ra) * 0.5 + 4.0 * fb.scale), 2 + rng.nextInt(3));
    }

    private void buildCragBoulders(Builder fb, Random rng) {
        int n = 3 + rng.nextInt(3);
        double spread = (4.0 + rng.nextDouble() * 4.0) * fb.scale;
        for (int i = 0; i < n; i++) {
            double a = rng.nextDouble() * Math.PI * 2.0;
            double d = i == 0 ? rng.nextDouble() * 1.5 * fb.scale : spread * (0.35 + 0.65 * rng.nextDouble());
            double bx = fb.cx + Math.cos(a) * d;
            double bz = fb.cz + Math.sin(a) * d;
            double rr = (2.2 + rng.nextDouble() * 2.6) * fb.scale * (i == 0 ? 1.15 : 1.0);
            double ry = (2.8 + rng.nextDouble() * (i == 0 ? 6.5 : 4.0)) * fb.scale;
            double by = fb.baseH + ry * (0.55 + rng.nextDouble() * 0.25);
            fb.blob(bx, by, bz, rr, ry, rr * (0.78 + rng.nextDouble() * 0.3), rng.nextDouble() * Math.PI);
        }
        double top = fb.baseTop + Math.floor((12.0 + rng.nextDouble() * 12.0) * fb.scale);
        double sr = (1.8 + rng.nextDouble() * 2.0) * fb.scale;
        Cyl c = fb.cyl(fb.cx + (rng.nextDouble() * 2.0 - 1.0) * 2.0 * fb.scale,
            fb.cz + (rng.nextDouble() * 2.0 - 1.0) * 2.0 * fb.scale, sr, sr * 0.8, top,
            0.8 * fb.scale, (rng.nextDouble() * 2.0 - 1.0) * 2.0, (rng.nextDouble() * 2.0 - 1.0) * 2.0);
        if (rng.nextDouble() < 0.65) {
            fb.disc(c.xAt(top), c.zAt(top), top, sr * (1.2 + rng.nextDouble() * 0.5),
                sr * (0.85 + rng.nextDouble() * 0.3), 0.9 * fb.scale + rng.nextDouble() * 0.6,
                rng.nextDouble() * Math.PI, (rng.nextDouble() * 2.0 - 1.0) * 0.04,
                (rng.nextDouble() * 2.0 - 1.0) * 0.04);
        }
        int balconies = rng.nextInt(3);
        for (int k = 0; k < balconies; k++) {
            fb.balcony(c, rng.nextDouble() * Math.PI * 2.0, 0.3 + rng.nextDouble() * 0.4, 0.8);
        }
        if (rng.nextDouble() < 0.4) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double y = fb.baseTop + (c.top - fb.baseTop) * 0.5;
            double cr = c.radiusAt(angle);
            fb.ovalWindow(c.xAt(y), c.zAt(y), y, c.rx, c.rz, angle, cr * 0.3, 2.2, rng.nextBoolean());
        }
        int bites = 2 + rng.nextInt(3);
        for (int k = 0; k < bites; k++) {
            fb.randomBite(c, rng, 1.0);
        }
        if (rng.nextDouble() < 0.4) {
            fb.ledgeSpiral(c, rng, rng.nextDouble() * Math.PI * 2.0, 3, 1.05, 0.75);
        }
        fb.footBoulders(spread + 3.0 * fb.scale, 2 + rng.nextInt(3));
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning and materials
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(int groundTop, int topSolid, int waterLevel, int[] rockLow, int[] rockHigh,
                             boolean[] rockTopSide) {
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

    public ColumnPlan planColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double base = this.baseHeight(x, z);
        int groundTop = (int) Math.floor(base);
        List<int[]> rockSpans = null;
        int mcx = Math.floorDiv(x, MASSIF_CELL);
        int mcz = Math.floorDiv(z, MASSIF_CELL);
        for (int cx = mcx - 1; cx <= mcx + 1; cx++) {
            for (int cz = mcz - 1; cz <= mcz + 1; cz++) {
                Site site = this.massifAt(cx, cz);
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
                this.appendSiteSpans(site, x, z, groundTop, rockSpans);
            }
        }
        int ccx = Math.floorDiv(x, CRAG_CELL);
        int ccz = Math.floorDiv(z, CRAG_CELL);
        for (int cx = ccx - 1; cx <= ccx + 1; cx++) {
            for (int cz = ccz - 1; cz <= ccz + 1; cz++) {
                Site site = this.cragAt(cx, cz);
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
                this.appendSiteSpans(site, x, z, groundTop, rockSpans);
            }
        }
        int[] lows;
        int[] highs;
        boolean[] topSide;
        if (rockSpans == null || rockSpans.isEmpty()) {
            lows = new int[0];
            highs = new int[0];
            topSide = new boolean[0];
        } else {
            rockSpans.sort(Comparator.comparingInt(a -> a[0]));
            List<int[]> merged = new ArrayList<>();
            for (int[] span : rockSpans) {
                if (merged.isEmpty() || span[0] > merged.get(merged.size() - 1)[1] + 2) {
                    merged.add(new int[]{span[0], span[1], span[2]});
                } else {
                    int[] last = merged.get(merged.size() - 1);
                    if (span[1] > last[1]) {
                        last[1] = span[1];
                        last[2] = span[2];
                    } else if (span[1] == last[1]) {
                        last[2] = last[2] == 1 && span[2] == 1 ? 1 : 0;
                    }
                }
            }
            final int clipGroundTop = groundTop;
            merged.removeIf(span -> span[1] <= clipGroundTop || span[0] > span[1]);
            if (merged.size() > 14) {
                merged = new ArrayList<>(merged.subList(0, 14));
            }
            lows = new int[merged.size()];
            highs = new int[merged.size()];
            topSide = new boolean[merged.size()];
            for (int i = 0; i < merged.size(); i++) {
                lows[i] = Math.max(merged.get(i)[0], groundTop + 1);
                highs[i] = merged.get(i)[1];
                topSide[i] = merged.get(i)[2] == 1;
            }
        }
        int topSolid = groundTop;
        for (int i = 0; i < highs.length; i++) {
            if (highs[i] > topSolid) {
                topSolid = highs[i];
            }
        }
        return new ColumnPlan(groundTop, topSolid, Integer.MIN_VALUE, lows, highs, topSide);
    }

    private void appendSiteSpans(Site site, int x, int z, int groundTop, List<int[]> out) {
        List<int[]> local = new ArrayList<>();
        List<Byte> sides = new ArrayList<>();
        PrimitiveSculpt.appendSpansDetailed(site.prims, site.cuts, site.warpAmp, site.wxPhase, site.wzPhase,
            this.noise, x, z, groundTop, local, sides);
        for (int i = 0; i < local.size(); i++) {
            int[] span = local.get(i);
            out.add(new int[]{span[0], span[1], sides.get(i)});
        }
    }

    /** Conservative footprint used to keep shared combined-world rivers from carving mountain rock. */
    public boolean protectedColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        int mcx = Math.floorDiv(x, MASSIF_CELL);
        int mcz = Math.floorDiv(z, MASSIF_CELL);
        for (int cx = mcx - 1; cx <= mcx + 1; cx++) {
            for (int cz = mcz - 1; cz <= mcz + 1; cz++) {
                Site site = this.massifAt(cx, cz);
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
        int ccx = Math.floorDiv(x, CRAG_CELL);
        int ccz = Math.floorDiv(z, CRAG_CELL);
        for (int cx = ccx - 1; cx <= ccx + 1; cx++) {
            for (int cz = ccz - 1; cz <= ccz + 1; cz++) {
                Site site = this.cragAt(cx, cz);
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

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || roll(this.seed ^ 0x91B0A7L, x, y, z) < 0.55 ? BEDROCK : STONE;
        }
        for (int i = 0; i < plan.rockLow.length; i++) {
            if (y >= plan.rockLow[i] && y <= plan.rockHigh[i]) {
                return this.rockMaterial(plan, x, y, z, plan.rockLow[i], plan.rockHigh[i], plan.rockTopSide[i]);
            }
        }
        if (y <= plan.groundTop) {
            return this.groundMaterial(plan, x, y, z);
        }
        return AIR;
    }

    private int rockMaterial(ColumnPlan plan, int x, int y, int z, int spanLo, int spanHi, boolean sideTop) {
        double snowLine = 122.0 + 9.0 * this.noise.noise2(x * 0.030 + 5.1, z * 0.030 - 2.4)
            + 4.0 * this.noise.noise2(x * 0.090 - 3.7, z * 0.090 + 8.2);
        if (y == spanHi) {
            if (sideTop) {
                // Steep flank/ellipsoid side: mostly bare strata with patchy snow streaks and mossy patches,
                // never a continuous grass or snow shell wrapping the whole flank.
                double patch = this.noise.noise2(x * 0.080 + 3.1, z * 0.080 - 7.7)
                    + 0.35 * this.noise.noise2(x * 0.21 - 5.2, z * 0.21 + 4.4);
                if (spanHi >= snowLine - 9.0 && patch > 0.02) {
                    return SNOW_BLOCK;
                }
                if (spanHi >= snowLine - 26.0 && patch > 0.38) {
                    return SNOW_BLOCK;
                }
                double mossPatch = this.noise.noise2(x * 0.090 + 21.3, z * 0.090 - 10.4)
                    + 0.3 * this.noise.noise2(x * 0.23 - 4.2, z * 0.23 + 15.6);
                if (mossPatch > 0.38 && spanHi < 178) {
                    return MOSSY_COBBLE;
                }
                return this.strataBlock(x, y, z);
            }
            if (spanHi >= snowLine) {
                double n = this.noise.noise2(x * 0.11 + 2.3, z * 0.11 - 7.9);
                if (n > -0.12) {
                    return SNOW_BLOCK;
                }
                if (n > -0.34) {
                    return this.strataBlock(x, y, z);
                }
                return MOSSY_COBBLE;
            }
            if (spanHi >= snowLine - 9.0) {
                double n = this.noise.noise2(x * 0.085 + 11.2, z * 0.085 - 4.7);
                if (n > -0.02) {
                    return SNOW_BLOCK;
                }
            }
            double green = this.noise.noise2(x * 0.055 + 12.7, z * 0.055 - 5.9)
                + 0.4 * this.noise.noise2(x * 0.17 - 3.1, z * 0.17 + 8.4);
            if (spanHi > 108) {
                if (green > 0.30) {
                    return MOSS;
                }
                if (green > 0.02) {
                    return GRASS;
                }
                if (green > -0.24) {
                    return this.strataBlock(x, y, z);
                }
                return SNOW_BLOCK;
            }
            if (green > 0.22) {
                return MOSS;
            }
            if (green > -0.30) {
                return GRASS;
            }
            return PODZOL;
        }
        // Patchy high snow/ice streaks clinging to rock faces (varying strongly with height so faces stay rock-striped).
        if (y > snowLine - 6.0) {
            double streak = this.noise.noise2(x * 0.075 + y * 0.095 - 3.4, z * 0.075 - y * 0.085 + 6.8)
                + 0.55 * this.noise.noise2(x * 0.16 - y * 0.12 + 2.1, z * 0.16 + y * 0.14 - 4.6);
            if (streak > 0.42) {
                return SNOW_BLOCK;
            }
        }
        return this.strataBlock(x, y, z);
    }

    private int strataBlock(int x, int y, int z) {
        double band = y
            + 2.8 * this.noise.noise2(x * 0.022 + 13.7, z * 0.022 - 4.1)
            + 1.0 * this.noise.noise2(x * 0.061 - 8.2, z * 0.061 + 2.7);
        int bi = Math.floorMod((int) Math.floor(band), 14);
        boolean high = y > 118;
        int base;
        if (high) {
            base = switch (bi) {
                case 0, 1, 2, 3 -> DEEPSLATE;
                case 4, 5 -> TUFF;
                case 6, 7 -> STONE;
                case 8, 9 -> DEEPSLATE;
                case 10, 11 -> COBBLE;
                case 12 -> ANDESITE;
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
                case 12 -> GRANITE;
                default -> DEEPSLATE;
            };
        }
        double moss = this.noise.noise2(x * 0.085 + 21.3, z * 0.085 - 10.4)
            + 0.35 * this.noise.noise2(x * 0.21 - 4.2, z * 0.21 + 15.6);
        if (moss > 0.40 && y < 165) {
            return MOSSY_COBBLE;
        }
        if (moss > 0.22 && y < 150 && roll(this.seed ^ 0x33A1L, x, y, z) < 0.55) {
            return MOSSY_COBBLE;
        }
        if (roll(this.seed ^ 0x5C12L, x, y, z) < 0.055) {
            return COBBLE;
        }
        return base;
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        if (depth == 0) {
            double broad = this.noise.noise2(x * 0.017 + 11.3, z * 0.017 - 6.8)
                + 0.40 * this.noise.noise2(x * 0.0065 - 5.4, z * 0.0065 + 11.2);
            double detail = this.noise.noise2(x * 0.075 + 2.9, z * 0.075 - 9.1);
            if (broad > 0.10) {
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
        int bi = Math.floorMod((int) Math.floor(band), 12);
        return switch (bi) {
            case 0, 1, 2 -> STONE;
            case 3, 4 -> DEEPSLATE;
            case 5 -> TUFF;
            case 6, 7 -> ANDESITE;
            case 8 -> GRANITE;
            case 9 -> COBBLE;
            default -> STONE;
        };
    }

    // ---------------------------------------------------------------------------------------------
    // Landmark helpers / utilities
    // ---------------------------------------------------------------------------------------------

    public Site nearestMassif(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, MASSIF_CELL);
        int baseCellZ = Math.floorDiv(z, MASSIF_CELL);
        Site best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Site site = this.massifAt(cx, cz);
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

    private static double smoothstep(double edge0, double edge1, double x) {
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
