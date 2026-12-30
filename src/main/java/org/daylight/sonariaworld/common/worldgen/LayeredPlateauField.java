package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic world description for the "Layered Plateau Desert" biome variation.
 *
 * <p>Independent from {@link ArchDesertField} terrain (only the shared vanilla sandstone palette and noise helper
 * are reused). It describes a dune desert interrupted by occasional layered sandstone plateaus of arbitrary size:
 * stepped terraces rise on the outside to a broad rim, then step back down inside toward a central basin. Small
 * closed ponds sit on flat terrace benches.</p>
 *
 * <p>Terrain uses a continuous noisy terrace potential per plateau lobe: outer and inner basin level sets are
 * nested, so lower footprints automatically contain higher ones while each contour has its own organic shape.
 * Quantised floors have deliberately unequal riser heights (6-16 blocks); selected risers spawn partial
 * intermediate shelves in sparse noise-gated patches at random heights, and flat benches get small dry erosion
 * pockets (1-2 blocks deep, shallower at patch edges) plus occasional flush ponds. Main terrace risers are beveled
 * with a few rounded micro-steps instead of hard square corners. Near the top, vertically elongated 3D erosion cuts
 * the ring contour and breaks the flat top surface; every plateau also contains several short separate worm-like
 * radial tunnels joining the outside environment with its real inner terrace floors (including the lowest one). Nearby
 * bench ponds at different heights also receive carved, bank-contained little waterfalls that drop from the upper pond
 * into the lower one without spilling onto the benches. Every column is deterministic for the world seed.</p>
 */
public final class LayeredPlateauField {
    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;
    public static final int SEA_LEVEL = 63;

    /** Coarse grid of plateau complexes; each cell holds one main plateau plus 0-2 attached satellite lobes. */
    public static final int PLATEAU_CELL = 170;
    public static final double PLATEAU_CHANCE = 0.68;
    /** Conservative horizontal reach of any plateau complex (used for neighbour-cell queries). */
    private static final int PLATEAU_QUERY_MARGIN = 320;

    /** Separate short worm-like radial tunnels connecting the outside environment with the inner basin floors. */
    private static final int RIM_TUNNEL_QUERY_MARGIN = 260;

    /** Periodic small ponds on flat terrace benches. */
    public static final int POND_CELL = 28;
    public static final double POND_CHANCE = 0.70;
    private static final int POND_QUERY_MARGIN = 16;

    private static final int CACHE_LIMIT = 2048;
    private static final int STRATA_MIN_Y = 28;
    private static final double ROCK_SLOPE_THRESHOLD = 0.66;

    // Density-controlled rare noise features (same idea as the sparse cave windows): each noise field stays at a
    // fixed spatial scale and is clamped to [0, 1]; a density parameter selects the top fraction of the noise
    // distribution (threshold derived from a normal quantile calibrated to the remapped Perlin distribution, mean
    // 0.50, sigma 0.11). Lower density -> rarer patches, same patch scale.
    private static final double NOISE_MEAN = 0.50;
    private static final double NOISE_SIGMA = 0.11;
    // 3D gradient noise (two-octave remapped) measured over sample volumes: mean ~0.502, sigma ~0.133.
    private static final double NOISE3_SIGMA = 0.133;

    /** Approximate fraction of flat terrace area affected by small-scale dry height erosion. */
    public static final double EROSION_DENSITY = 0.08;
    /** Approximate fraction of terrace area that reaches the deepest (2-block) erosion core. */
    public static final double EROSION_CORE_DENSITY = 0.02;
    /** Noise threshold above which erosion starts (1 block deep at patch edges). */
    public static final double EROSION_THRESHOLD = noiseThreshold(EROSION_DENSITY);
    /** Noise level mapped to the deepest erosion core (depths between threshold and peak ramp 1 -> 2 blocks). */
    private static final double EROSION_PEAK = noiseThreshold(EROSION_CORE_DENSITY);
    public static final int EROSION_MAX_DEPTH = 2;

    /** Approximate fraction of risers/cliffs on which a partial intermediate shelf appears. */
    public static final double SHELF_DENSITY = 0.16;
    /** Approximate fraction of cliff area that reaches the widest intermediate shelf. */
    public static final double SHELF_CORE_DENSITY = 0.04;
    private static final double SHELF_THRESHOLD = noiseThreshold(SHELF_DENSITY);
    private static final double SHELF_PEAK = noiseThreshold(SHELF_CORE_DENSITY);

    // Near-top 3D erosion (final generator pass): noise is clamped to [0,1], strongly elongated vertically, and
    // uses the same density-quantile threshold idea as the sparse cave windows. Short rim-to-basin tunnels are separate
    // deterministic worm-like radial paths built per plateau site (see RimTunnel).
    // Near the top rim only: vertically elongated 3D erosion (long vertical wavelength, shorter horizontal) that cuts
    // the ring contour and breaks up the perfectly flat top. Edge grooves stay shallow enough and keep a solid wall
    // margin so the rim is not sliced apart; interior top pits are only 1-3 blocks deep.
    public static final double TOP_EROSION_DENSITY = 0.10;
    public static final double TOP_EROSION_THRESHOLD = noise3Threshold(TOP_EROSION_DENSITY);
    public static final int TOP_EROSION_MAX_DEPTH = 8;
    public static final int TOP_EROSION_EDGE_DEPTH = 8;
    public static final int TOP_EROSION_INTERIOR_DEPTH = 3;
    public static final int TOP_EROSION_EDGE_REACH = 6;
    /** Solid blocks kept above every carved cavity (ceiling/roof). */
    public static final int EROSION_ROOF_THICKNESS = 3;
    /** Solid blocks kept behind/around every carved voxel so erosion never cuts a through-hole. */
    public static final int EROSION_WALL_MARGIN = 4;
    /** Larger than max carve depth + wall margin; used to build a height grid around each chunk. */
    public static final int EROSION_GRID_MARGIN = 18;

    // Terrace stair corner smoothing: around each main level threshold the height transitions over a small potential
    // band using a smoothstep and a few intermediate micro-levels, turning sheer 90-degree riser corners into rounded
    // beveled stair corners instead of a hard step.
    private static final double TERRACE_BEVEL = 0.32;
    private static final int TERRACE_BEVEL_STEPS = 3;

    private static final double WARP_AMPLITUDE = 13.0;

    private static final long NOISE_SALT = 0x7A11E5EEDL;
    private static final long PLATEAU_SALT = 0x91A7EA07L;
    private static final long POND_SALT = 0x90A0D50DL;
    private static final long BEDROCK_SALT = 0xB3D20C0AL;

    // Shared material ids with ArchDesertField (same chunk-state mapping in the generator).
    public static final int AIR = ArchDesertField.AIR;
    public static final int BEDROCK = ArchDesertField.BEDROCK;
    public static final int STONE = ArchDesertField.STONE;
    public static final int RED_SAND = ArchDesertField.RED_SAND;
    public static final int SAND = ArchDesertField.SAND;
    public static final int SANDSTONE = ArchDesertField.SANDSTONE;
    public static final int RED_SANDSTONE = ArchDesertField.RED_SANDSTONE;
    public static final int SMOOTH_SANDSTONE = ArchDesertField.SMOOTH_SANDSTONE;
    public static final int CUT_SANDSTONE = ArchDesertField.CUT_SANDSTONE;
    public static final int SMOOTH_RED_SANDSTONE = ArchDesertField.SMOOTH_RED_SANDSTONE;
    public static final int CUT_RED_SANDSTONE = ArchDesertField.CUT_RED_SANDSTONE;
    public static final int WATER = ArchDesertField.WATER;
    public static final int CLAY = ArchDesertField.CLAY;
    public static final int MATERIAL_COUNT = ArchDesertField.MATERIAL_COUNT;

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ArchDesertField landscape;
    private final ArchDesertField palette;
    private static final ConcurrentHashMap<Long, LayeredPlateauField> COMBINED_QUERY_FIELDS = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<PlateauSite>> siteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Pond>> pondCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<Waterfall>> waterfallCache = new ConcurrentHashMap<>();

    public LayeredPlateauField(long seed) {
        this(seed, 0);
    }

    /**
     * @param borderGrid when positive (combined-world biome region size), only plateau complexes whose centre lies in
     *                   the Layered Plateau biome are accepted; the combined generator routes chunks overlapping an
     *                   accepted site's footprint/tunnels to this biome so structures are never sliced at borders.
     */
    public LayeredPlateauField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, NOISE_SALT, 0x1234L, 0x5678L));
        // Ordinary lowland landscape (dunes, relief, oases in mixed worlds) comes from the shared Arch Desert base.
        // Anchor worlds use the clean structureless desert under their plateaus; other worlds keep small oasis basins.
        ArchDesertField.Style lowStyle = BiomeBorderField.isAnchorWorld()
            ? ArchDesertField.Style.PLAIN : ArchDesertField.Style.MIXED;
        this.landscape = new ArchDesertField(seed, borderGrid, lowStyle);
        this.palette = this.landscape;
    }

    public List<ArchDesertField.OasisArch> oasisArchesNear(int minX, int minZ, int maxX, int maxZ) {
        List<ArchDesertField.OasisArch> arches = this.landscape.oasisArchesNear(minX, minZ, maxX, maxZ);
        if (this.borderGrid > 0) {
            arches.removeIf(arch -> arch.oasis.nearBorder(this.borderGrid, ArchDesertField.OASIS_BORDER_CLEARANCE));
        }
        return arches;
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Dunes / base terrain
    // ---------------------------------------------------------------------------------------------

    /**
     * Base desert dunes come from {@link ArchDesertField#baseHeight(int, int)} so open lowlands and plateau bases
     * share the ordinary mountain-free landscape of the previous biome. Plateau terraces are absolute stepped
     * levels added on top.
     */
    public double baseHeight(double x, double z) {
        return this.landscape.baseHeight((int) Math.floor(x), (int) Math.floor(z));
    }

    private double fbm2(double x, double y, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amplitude * this.noise.noise2(x * frequency, y * frequency);
            norm += amplitude;
            amplitude *= 0.5;
            frequency *= 2.0;
        }
        return sum / norm;
    }

    /** Smooth domain warp shared by all plateau lobes so terraced shorelines are organic, not perfect ellipses. */
    private double warpX(double x, double z) {
        return x + 9.0 * this.noise.noise2(x * 0.013 + 3.7, z * 0.013 - 9.1)
            + 3.5 * this.noise.noise2(x * 0.042 - 5.2, z * 0.042 + 7.8);
    }

    private double warpZ(double x, double z) {
        return z + 9.0 * this.noise.noise2(x * 0.013 + 31.4, z * 0.013 + 15.6)
            + 3.5 * this.noise.noise2(x * 0.042 + 19.9, z * 0.042 - 12.3);
    }

    private int paleSandMaterial(int x, int z, double baseHeight) {
        double pale = 0.62 * this.noise.noise2(x * 0.0072 + 51.3, z * 0.0072 - 19.1)
            + 0.38 * clamp((baseHeight - 68.0) / 10.0, -1.0, 1.0)
            + 0.22 * this.noise.noise2(x * 0.021 - 13.0, z * 0.021 + 7.0);
        return pale > 0.10 ? SAND : RED_SAND;
    }

    public int strataMaterial(int x, int y, int z) {
        return this.palette.strataMaterial(x, y, z);
    }

    public int sandstoneMaterial(int x, int y, int z) {
        return this.palette.sandstoneMaterial(x, y, z);
    }

    // ---------------------------------------------------------------------------------------------
    // Plateau sites and lobes
    // ---------------------------------------------------------------------------------------------

    private static long cellKey(long cellX, long cellZ) {
        return (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
    }

    public PlateauSite siteAt(long cellX, long cellZ) {
        long key = cellKey(cellX, cellZ);
        Optional<PlateauSite> cached = this.siteCache.get(key);
        if (cached == null) {
            if (this.siteCache.size() > CACHE_LIMIT) {
                this.siteCache.clear();
            }
            PlateauSite computed = computeSite(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.siteCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private PlateauSite computeSite(long cellX, long cellZ) {
        long baseSeed = mix(mix(this.seed, PLATEAU_SALT, cellX, cellZ), 0x9E3779B97F4A7C15L, 0L, 0L);
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedLayered(PLATEAU_CELL, cellX, cellZ);
        if (forced == null && BiomeBorderField.isAnchorWorld()) {
            // Anchor worlds are constrained: only the single fitted guaranteed plateau exists.
            return null;
        }
        if (forced != null && BiomeBorderField.isAnchorWorld()) {
            return this.computeAnchorSite(cellX, cellZ, forced, anchor);
        }
        SiteRandom rng = new SiteRandom(baseSeed);
        if (forced == null && rng.nextDouble() > PLATEAU_CHANCE) {
            return null;
        }
        double centerX = forced != null ? forced[0]
            : cellX * PLATEAU_CELL + PLATEAU_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
        double centerZ = forced != null ? forced[1]
            : cellZ * PLATEAU_CELL + PLATEAU_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 28.0;
        if (this.borderGrid > 0) {
            int count = BiomeBorderField.biomeCount();
            int idx = BiomeBorderField.layeredIndex();
            if (count <= 1 || idx < 0 || idx >= count) {
                return null;
            }
            if (BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != idx
                && BiomeBorderField.biomeIndexAt(centerX, centerZ, this.borderGrid, count) != idx) {
                return null;
            }
        }

        // Arbitrary sizes: ~22% small mesas, 50% medium plateaus, 28% large massifs (scaled in small anchor worlds).
        double featureScale = AnchorLayout.featureScale();
        double sizeRoll = rng.nextDouble();
        double rawRadius = sizeRoll < 0.22 ? 30.0 + rng.nextDouble() * 16.0
            : (sizeRoll < 0.72 ? 46.0 + rng.nextDouble() * 30.0 : 76.0 + rng.nextDouble() * 32.0);
        double radius = Math.max(8.0, rawRadius * featureScale);
        double aspect = 0.66 + rng.nextDouble() * 0.62;
        double yaw = rng.nextDouble() * Math.PI;
        int step = Math.max(3, (int) Math.round((9 + (int) Math.floor(rng.nextDouble() * 5.0)) * featureScale));
        double nominalLevels = 2.3 + radius / 62.0 + rng.nextDouble() * 0.9;
        int levels = Math.max(3, Math.min(5, (int) Math.round(nominalLevels)));
        return this.buildPlateauSite(cellX, cellZ, centerX, centerZ, radius, aspect, yaw, step, levels,
            featureScale, rng, false);
    }

    /**
     * Fits one large plateau into the constrained anchor-world biome region. Tries progressively smaller radii
     * (largest first) with deterministic per-attempt shape randomness and keeps the largest candidate whose actual
     * noisy terrace footprint (including rim tunnels and a small border margin) stays inside the biome owner.
     * Terraces are made tall (4-5 levels with risers scaled to the footprint) so the single landmark reads as a
     * grand mesa rather than a low slab.
     */
    private PlateauSite computeAnchorSite(long cellX, long cellZ, double[] forced, AnchorLayout anchor) {
        double centerX = forced[0];
        double centerZ = forced[1];
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.layeredIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return null;
        }
        int owner = BiomeBorderField.biomeIndexAt(centerX, centerZ, this.borderGrid, count);
        if (owner != idx) {
            return null;
        }
        double avail = Math.max(10.0, anchor != null ? anchor.fitRadius(centerX, centerZ) : 40.0);
        long baseSeed = mix(mix(this.seed, PLATEAU_SALT, cellX, cellZ), 0x9E3779B97F4A7C15L, 0L, 0L);
        double[] factors = {1.05, 0.98, 0.91, 0.84, 0.77, 0.70, 0.63, 0.56, 0.50, 0.44, 0.39, 0.34, 0.30, 0.26, 0.22};
        PlateauSite smallest = null;
        for (int attempt = 0; attempt < factors.length; attempt++) {
            double radius = Math.max(7.0, Math.min(108.0, avail * factors[attempt]));
            SiteRandom rng = new SiteRandom(mix(baseSeed, 0x51A7E5L + attempt * 0x9E3779B9L, 0L, 0L));
            double aspect = 0.66 + rng.nextDouble() * 0.62;
            double yaw = rng.nextDouble() * Math.PI;
            double stepRoll = rng.nextDouble();
            int step = Math.max(4, (int) Math.round(4.0 + radius * 0.085 + stepRoll * 1.5));
            double levelRoll = rng.nextDouble();
            int levels = Math.max(4, Math.min(5, (int) Math.round(3.3 + radius / 42.0 + 0.6 * levelRoll)));
            double localScale = Math.max(0.32, Math.min(1.15, radius / 82.0));
            PlateauSite site = this.buildPlateauSite(cellX, cellZ, centerX, centerZ, radius, aspect, yaw, step,
                levels, localScale, rng, true);
            if (site == null) {
                continue;
            }
            smallest = site;
            double measured = this.anchorFootprintFits(site, owner);
            if (measured > 0.0) {
                site.anchorReach = measured;
                return site;
            }
        }
        return smallest;
    }

    private PlateauSite buildPlateauSite(long cellX, long cellZ, double centerX, double centerZ, double radius,
                                         double aspect, double yaw, int step, int levels, double localScale,
                                         SiteRandom rng, boolean compact) {
        // Average local dune height around the plateau so the terrace bases sit naturally in the landscape.
        double baseSum = 0.0;
        for (int i = 0; i < 8; i++) {
            double a = i * (Math.PI * 2.0 / 8.0);
            baseSum += baseHeight(centerX + Math.cos(a) * radius * 0.7, centerZ + Math.sin(a) * radius * 0.7);
        }
        baseSum += baseHeight(centerX, centerZ);
        int baseY = (int) Math.floor(baseSum / 9.0);

        int innerLevel = Math.max(1, (int) Math.round(levels * (0.12 + rng.nextDouble() * 0.26)));
        Lobe[] lobes = new Lobe[3];
        lobes[0] = new Lobe(centerX, centerZ, radius, aspect, yaw, levels, step, baseY, innerLevel, rng);

        // 0-2 attached satellite lobes: different sizes/heights merged by max(terraceY), giving arbitrary outlines.
        double satRoll = rng.nextDouble();
        int satCount = satRoll < 0.35 ? 0 : (satRoll < 0.80 ? 1 : 2);
        for (int i = 0; i < satCount; i++) {
            double angle = rng.nextDouble() * Math.PI * 2.0;
            // Anchor-world single landmark: keep satellites compact shoulders hugging the main mesa so the
            // plateau's footprint stays roughly circular and can fill the available biome space with a big centre.
            double dist = radius * (compact ? (0.28 + rng.nextDouble() * 0.22) : (0.48 + rng.nextDouble() * 0.34));
            double sx = centerX + Math.cos(angle) * dist;
            double sz = centerZ + Math.sin(angle) * dist;
            double sRadius = compact
                ? Math.max(Math.max(4.0, 16.0 * localScale), radius * (0.28 + rng.nextDouble() * 0.20))
                : Math.max(Math.max(4.0, 16.0 * localScale), radius * (0.36 + rng.nextDouble() * 0.32));
            double sAspect = compact ? 0.78 + rng.nextDouble() * 0.36 : 0.72 + rng.nextDouble() * 0.52;
            double sYaw = rng.nextDouble() * Math.PI;
            int sLevels = Math.max(3, levels - (1 + (int) Math.floor(rng.nextDouble() * 3.0)));
            // 60% satellites have their own shallow inner depression, 40% are flat-topped shoulders.
            int sInnerLevel = rng.nextDouble() < 0.60
                ? Math.max(1, (int) Math.round(sLevels * (0.25 + rng.nextDouble() * 0.35)))
                : sLevels;
            lobes[i + 1] = new Lobe(sx, sz, sRadius, sAspect, sYaw, sLevels, step, baseY, sInnerLevel, rng);
        }
        Lobe[] used = new Lobe[1 + satCount];
        System.arraycopy(lobes, 0, used, 0, used.length);
        RimTunnel[] tunnels = createRimTunnels(lobes[0], radius, rng, compact);
        PlateauSite site = new PlateauSite(cellX, cellZ, centerX, centerZ, radius, aspect, yaw, levels, step, baseY, used, tunnels);
        if (this.borderGrid > 0 && this.overlapsCombinedStructures(site)) {
            return null; // never place a plateau where a higher-priority volcano core or Tundra ridge would slice it
        }
        return site;
    }

    /**
     * Checks the actual noisy plateau footprint (and rim tunnels) plus a border margin against the biome owner.
     * Returns the measured footprint radius (plus safety margin), or -1 when the footprint protrudes outside.
     */
    private double anchorFootprintFits(PlateauSite site, int owner) {
        int count = BiomeBorderField.biomeCount();
        double lim = Math.min(site.reach, site.radius * 2.25 + WARP_AMPLITUDE + 6.0);
        int half = (int) Math.ceil(lim);
        int gridStep = 2;
        int cells = (2 * half) / gridStep + 2;
        boolean[] hit = new boolean[cells * cells];
        int minX = (int) Math.floor(site.centerX) - half;
        int minZ = (int) Math.floor(site.centerZ) - half;
        for (int gx = 0; gx < cells; gx++) {
            for (int gz = 0; gz < cells; gz++) {
                int bx = minX + gx * gridStep;
                int bz = minZ + gz * gridStep;
                double px = bx + 0.5;
                double pz = bz + 0.5;
                double dx = px - site.centerX;
                double dz = pz - site.centerZ;
                if (dx * dx + dz * dz > lim * lim) {
                    continue;
                }
                int terraceY = site.terraceYAt(warpX(px, pz), warpZ(px, pz), px, pz, this.noise);
                if (terraceY == Integer.MIN_VALUE || terraceY <= (int) Math.floor(baseHeight(px, pz))) {
                    continue;
                }
                hit[gx * cells + gz] = true;
            }
        }
        double maxR = 0.0;
        double[] mx = {-2.0, 0.0, 2.0, -1.5, 1.5, -1.5, 1.5, 0.0};
        double[] mz = {0.0, -2.0, 0.0, -1.5, -1.5, 1.5, 1.5, 2.0};
        for (int gx = 0; gx < cells; gx++) {
            for (int gz = 0; gz < cells; gz++) {
                if (!hit[gx * cells + gz]) {
                    continue;
                }
                int bx = minX + gx * gridStep;
                int bz = minZ + gz * gridStep;
                double rr = Math.hypot(bx + 0.5 - site.centerX, bz + 0.5 - site.centerZ);
                if (rr > maxR) {
                    maxR = rr;
                }
                if (BiomeBorderField.biomeIndexAt(bx + 0.5, bz + 0.5, this.borderGrid, count) != owner) {
                    return -1.0;
                }
                // Only boundary footprint samples need the outward margin check.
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
        for (RimTunnel tunnel : site.rimTunnels) {
            int samples = (int) Math.ceil(tunnel.maxLength / 4.0);
            for (int i = 0; i <= samples; i++) {
                double s = i * 4.0;
                double px = tunnel.centerXAt(s);
                double pz = tunnel.centerZAt(s);
                double rr = Math.hypot(px - site.centerX, pz - site.centerZ) + tunnel.radiusH + 1.0;
                if (rr > maxR) {
                    maxR = rr;
                }
                if (BiomeBorderField.biomeIndexAt(px, pz, this.borderGrid, count) != owner) {
                    return -1.0;
                }
            }
            double px = tunnel.outerMouthX;
            double pz = tunnel.outerMouthZ;
            double off = tunnel.radiusH + 2.0;
            double mouthR = Math.hypot(px - site.centerX, pz - site.centerZ) + off;
            if (mouthR > maxR) {
                maxR = mouthR;
            }
            if (BiomeBorderField.biomeIndexAt(px, pz, this.borderGrid, count) != owner
                || BiomeBorderField.biomeIndexAt(px + off, pz, this.borderGrid, count) != owner
                || BiomeBorderField.biomeIndexAt(px - off, pz, this.borderGrid, count) != owner
                || BiomeBorderField.biomeIndexAt(px, pz + off, this.borderGrid, count) != owner
                || BiomeBorderField.biomeIndexAt(px, pz - off, this.borderGrid, count) != owner) {
                return -1.0;
            }
        }
        return maxR + 4.0;
    }

    /**
     * Keeps accepted plateaus clear of higher-priority combined-world structures (volcano cones/ridges/flows and
     * Tundra ridge mountains) whose chunks route to their own delegates before the plateau footprint route; otherwise
     * those chunks would cut the plateau along its border.
     */
    private boolean overlapsCombinedStructures(PlateauSite site) {
        double minX = site.centerX - site.reach;
        double maxX = site.centerX + site.reach;
        double minZ = site.centerZ - site.reach;
        double maxZ = site.centerZ + site.reach;
        for (RimTunnel tunnel : site.rimTunnels) {
            minX = Math.min(minX, tunnel.minX());
            maxX = Math.max(maxX, tunnel.maxX());
            minZ = Math.min(minZ, tunnel.minZ());
            maxZ = Math.max(maxZ, tunnel.maxZ());
        }
        int x0 = (int) Math.floor(minX) - 2;
        int z0 = (int) Math.floor(minZ) - 2;
        int x1 = (int) Math.ceil(maxX) + 2;
        int z1 = (int) Math.ceil(maxZ) + 2;
        // Cheap prefilter over the whole footprint: most plateaus never touch a higher-priority structure.
        if (!VolcanoField.combinedSiteCoreIntersects(this.seed, x0, z0, x1, z1)
            && !TundraField.combinedRidgeZoneNear(this.seed, x0, z0, x1, z1)) {
            return false;
        }
        int chx0 = Math.floorDiv(x0, 16);
        int chx1 = Math.floorDiv(x1, 16);
        int chz0 = Math.floorDiv(z0, 16);
        int chz1 = Math.floorDiv(z1, 16);
        for (int chx = chx0; chx <= chx1; chx++) {
            for (int chz = chz0; chz <= chz1; chz++) {
                int cx0 = chx * 16;
                int cz0 = chz * 16;
                int cx1 = cx0 + 15;
                int cz1 = cz0 + 15;
                if (!siteFootprintTouchesChunk(site, cx0, cz0, cx1, cz1)) {
                    continue;
                }
                if (VolcanoField.combinedSiteCoreIntersects(this.seed, cx0, cz0, cx1, cz1)
                    || TundraField.combinedRidgeBlocks(this.seed, cx0, cz0, cx1, cz1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean siteFootprintTouchesChunk(PlateauSite site, int minX, int minZ, int maxX, int maxZ) {
        for (Lobe lobe : site.lobes) {
            double lobeReach = lobe.radius * Math.max(1.0, lobe.aspect) * 1.42 + WARP_AMPLITUDE + 4.0;
            double dx = Math.max(0.0, Math.max(minX - lobe.centerX, lobe.centerX - (maxX + 1.0)));
            double dz = Math.max(0.0, Math.max(minZ - lobe.centerZ, lobe.centerZ - (maxZ + 1.0)));
            if (dx * dx + dz * dz <= lobeReach * lobeReach) {
                return true;
            }
        }
        for (RimTunnel tunnel : site.rimTunnels) {
            if (tunnel.maxX() >= minX && tunnel.minX() <= maxX + 1.0
                && tunnel.maxZ() >= minZ && tunnel.minZ() <= maxZ + 1.0) {
                return true;
            }
        }
        return false;
    }

    /** Cached combined-world footprint query (used by other biome fields to avoid overlapping plateaus). */
    public static boolean combinedFootprintOverlaps(long seed, int minX, int minZ, int maxX, int maxZ) {
        LayeredPlateauField field = COMBINED_QUERY_FIELDS.computeIfAbsent(seed,
            s -> new LayeredPlateauField(s, 512));
        return field.intersectsFootprint(minX, minZ, maxX, maxZ);
    }

    /**
     * True if any accepted plateau complex's terrain footprint or rim tunnel overlaps the given inclusive block box.
     * Used by the combined chunk generator to route those chunks to the Layered Plateau delegate so large structures
     * (which may legally extend across a jagged biome border) are never sliced at a chunk wall.
     */
    public boolean intersectsFootprint(int minX, int minZ, int maxX, int maxZ) {
        if (this.borderGrid <= 0) {
            return false;
        }
        int cx0 = Math.floorDiv(minX - PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int cx1 = Math.floorDiv(maxX + PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int cz0 = Math.floorDiv(minZ - PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int cz1 = Math.floorDiv(maxZ + PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                PlateauSite site = this.siteAt(cx, cz);
                if (site == null) {
                    continue;
                }
                if (!Double.isNaN(site.anchorReach)) {
                    double dx = Math.max(0.0, Math.max(minX - site.centerX, site.centerX - maxX));
                    double dz = Math.max(0.0, Math.max(minZ - site.centerZ, site.centerZ - maxZ));
                    double r = site.anchorReach + 2.0;
                    if (dx * dx + dz * dz <= r * r) {
                        return true;
                    }
                    continue;
                }
                for (Lobe lobe : site.lobes) {
                    double lobeReach = lobe.radius * Math.max(1.0, lobe.aspect) * 1.42 + WARP_AMPLITUDE + 4.0;
                    double dx = Math.max(0.0, Math.max(minX - lobe.centerX, lobe.centerX - maxX));
                    double dz = Math.max(0.0, Math.max(minZ - lobe.centerZ, lobe.centerZ - maxZ));
                    if (dx * dx + dz * dz <= lobeReach * lobeReach) {
                        return true;
                    }
                }
                for (RimTunnel tunnel : site.rimTunnels) {
                    if (tunnel.maxX() >= minX && tunnel.minX() <= maxX + 1.0
                        && tunnel.maxZ() >= minZ && tunnel.minZ() <= maxZ + 1.0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Finds the closest plateau site that actually has at least one rim tunnel. */
    public PlateauSite nearestTunneledPlateau(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, PLATEAU_CELL);
        int baseCellZ = Math.floorDiv(z, PLATEAU_CELL);
        PlateauSite best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    PlateauSite site = siteAt(cx, cz);
                    if (site == null || site.rimTunnels.length == 0) {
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
    /**
     * Builds separate short worm-like tunnels for the inner terrace floors of a plateau. It samples the main-lobe
     * analytic terrain over the inner basin to find every flat inner terrace height that is actually present, then
     * creates one tunnel from a representative point on each present inner floor to the outside (plus an extra one
     * for the lowest floor when another separate point exists). Each tunnel starts at that floor, runs outward with
     * its own lateral/vertical wiggle and optional vertical slope, and is validated against the analytic terrain so
     * it has open inner air, a continuous roofed rock band across the rim and open outside air.
     */
    private RimTunnel[] createRimTunnels(Lobe main, double radius, SiteRandom rng, boolean compact) {
        // Collect flat points on each real inner terrace floor (main level heights below the rim top).
        @SuppressWarnings("unchecked")
        java.util.List<double[]>[] floorPoints = new java.util.List[main.levels];
        for (int k = 0; k < main.levels; k++) {
            floorPoints[k] = new ArrayList<>();
        }
        double innerRadius = main.innerRadius * 0.95;
        double step = 3.0;
        for (double ox = -innerRadius; ox <= innerRadius; ox += step) {
            for (double oz = -innerRadius; oz <= innerRadius; oz += step) {
                if (ox * ox + oz * oz > innerRadius * innerRadius) {
                    continue;
                }
                double px = main.innerCenterX + ox;
                double pz = main.innerCenterZ + oz;
                int top = rimTunnelTerrainTop(main, px, pz);
                for (int k = main.innerLevel; k < main.levels; k++) {
                    if (top == main.levelY[k]) {
                        floorPoints[k].add(new double[]{px, pz});
                        break;
                    }
                }
            }
        }
        List<RimTunnel> found = new ArrayList<>();
        for (int k = main.innerLevel; k < main.levels; k++) {
            List<double[]> points = floorPoints[k];
            if (points.isEmpty()) {
                continue;
            }
            boolean lowestPresent = found.isEmpty();
            int wanted = lowestPresent ? 2 : 1;
            for (int n = 0; n < wanted; n++) {
                RimTunnel tunnel = createRimTunnelForFloor(main, radius, main.levelY[k], points, rng, found, compact);
                if (tunnel != null) {
                    found.add(tunnel);
                }
            }
        }
        return found.toArray(new RimTunnel[0]);
    }

    private RimTunnel createRimTunnelForFloor(Lobe main, double radius, int targetFloor, List<double[]> points,
                                              SiteRandom rng, List<RimTunnel> existing, boolean compact) {
        int count = points.size();
        int start = (int) Math.floor(rng.nextDouble() * count);
        int attempts = Math.min(count, 12);
        for (int a = 0; a < attempts; a++) {
            double[] p = points.get((start + a) % count);
            double ox = p[0];
            double oz = p[1];
            double dx = ox - main.centerX;
            double dz = oz - main.centerZ;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1.0) {
                continue;
            }
            double baseAngle = Math.atan2(dz, dx);
            boolean tooClose = false;
            for (RimTunnel other : existing) {
                double odx = other.originX - main.centerX;
                double odz = other.originZ - main.centerZ;
                double olen = Math.hypot(odx, odz);
                if (olen > 1.0) {
                    double dot = (dx * odx + dz * odz) / (len * olen);
                    if (dot > Math.cos(0.55)) {
                        tooClose = true;
                        break;
                    }
                }
            }
            if (tooClose) {
                continue;
            }
            for (int jitter = 0; jitter < 2; jitter++) {
                double angle = baseAngle + (jitter == 0 ? 0.0 : (rng.nextDouble() - 0.5) * 0.36);
                RimTunnel tunnel = tryCreateWormTunnel(main, radius, ox, oz, targetFloor,
                    Math.cos(angle), Math.sin(angle), rng, compact);
                if (tunnel != null) {
                    return tunnel;
                }
            }
        }
        return null;
    }

    private RimTunnel tryCreateWormTunnel(Lobe main, double radius, double originX, double originZ,
                                          int targetFloor, double dirX, double dirZ, SiteRandom rng, boolean compact) {
        double radiusV = 2.1 + rng.nextDouble() * 0.4;
        double radiusH = 2.2 + rng.nextDouble() * 0.5;
        // Anchor-world plateaus are compact removed landmarks: keep their rim tunnels short so the outer mouths
        // emerge just outside the rim instead of carving long trenches across neighbouring biomes.
        double maxLength = compact ? radius * 0.80 + 5.0 : radius * 1.55 + 16.0;
        double slope = (rng.nextDouble() * 2.0 - 1.0) * (0.06 + rng.nextDouble() * 0.14);
        double latAmp = 2.2 + rng.nextDouble() * 2.6;
        double latPeriod = 15.0 + rng.nextDouble() * 17.0;
        double latPhase = rng.nextDouble() * Math.PI * 2.0;
        double vertAmp = 1.2 + rng.nextDouble() * 1.8;
        double vertPeriod = 14.0 + rng.nextDouble() * 16.0;
        double vertPhase = rng.nextDouble() * Math.PI * 2.0;
        double centerY = targetFloor + 0.8 + radiusV;
        RimTunnel candidate = new RimTunnel(originX, originZ, main.centerX, main.centerZ,
            dirX, dirZ, maxLength, radiusH, radiusV, centerY, radius, slope,
            latAmp, latPeriod, latPhase, vertAmp, vertPeriod, vertPhase, rng);
        if (!rimTunnelRayIsValid(main, candidate)) {
            return null;
        }
        double mouthS = 0.0;
        for (double s = 0.0; s <= maxLength; s += 1.0) {
            double px = candidate.centerXAt(s);
            double pz = candidate.centerZAt(s);
            int top = rimTunnelTerrainTop(main, px, pz);
            if (top >= candidate.centerYAt(s) - 0.5) {
                mouthS = s;
            }
        }
        double outerMouthX = candidate.centerXAt(mouthS + 2.0);
        double outerMouthZ = candidate.centerZAt(mouthS + 2.0);
        candidate.setOuterMouth(outerMouthX, outerMouthZ);
        return candidate;
    }

    private int rimTunnelTerrainTop(Lobe main, double px, double pz) {
        int bx = (int) Math.floor(px);
        int bz = (int) Math.floor(pz);
        int ground = (int) Math.floor(baseHeight(bx, bz));
        double rawX = bx + 0.5;
        double rawZ = bz + 0.5;
        int terrace = main.terraceYAt(warpX(rawX, rawZ), warpZ(rawX, rawZ), rawX, rawZ, this.noise);
        return Math.max(ground, terrace == Integer.MIN_VALUE ? ground : terrace);
    }

    private boolean rimTunnelRayIsValid(Lobe main, RimTunnel tunnel) {
        double rvMax = tunnel.radiusV * 1.22;
        double minRequiredMargin = EROSION_ROOF_THICKNESS + EROSION_MAX_DEPTH;
        int samples = (int) Math.ceil(tunnel.maxLength / 2.0);
        int run = 0;
        int bestRun = 0;
        boolean outerOpen = false;
        for (int i = 0; i <= samples; i++) {
            double s = i * 2.0;
            double px = tunnel.centerXAt(s);
            double pz = tunnel.centerZAt(s);
            double yC = tunnel.centerYAt(s);
            int top = rimTunnelTerrainTop(main, px, pz);
            double requiredTop = yC + rvMax + minRequiredMargin;
            if (top >= requiredTop) {
                run++;
                if (run > bestRun) {
                    bestRun = run;
                }
            } else {
                run = 0;
            }
            if (s > tunnel.maxLength - 8.0 && top < yC - 0.5) {
                outerOpen = true;
            }
        }
        if (bestRun < 4 || !outerOpen) {
            return false;
        }
        // Inner mouth must start in open air at the selected inner terrace floor.
        int innerTop = rimTunnelTerrainTop(main, tunnel.originX, tunnel.originZ);
        return innerTop < tunnel.centerYAt(0.0) - 1.0;
    }
    /** Rim tunnels whose horizontal bounds intersect the box. */
    public List<RimTunnel> rimTunnelsNear(int minX, int minZ, int maxX, int maxZ) {
        List<RimTunnel> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX - RIM_TUNNEL_QUERY_MARGIN, PLATEAU_CELL);
        int cellMaxX = Math.floorDiv(maxX + RIM_TUNNEL_QUERY_MARGIN, PLATEAU_CELL);
        int cellMinZ = Math.floorDiv(minZ - RIM_TUNNEL_QUERY_MARGIN, PLATEAU_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + RIM_TUNNEL_QUERY_MARGIN, PLATEAU_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                PlateauSite site = siteAt(cx, cz);
                if (site == null) {
                    continue;
                }
                for (RimTunnel tunnel : site.rimTunnels) {
                    if (tunnel.maxX() >= minX && tunnel.minX() <= maxX + 1.0
                        && tunnel.maxZ() >= minZ && tunnel.minZ() <= maxZ + 1.0) {
                        out.add(tunnel);
                    }
                }
            }
        }
        return out;
    }
    /** Finds the closest plateau complex centre, searching at most maxCellRadius grid cells. */
    public PlateauSite nearestPlateau(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, PLATEAU_CELL);
        int baseCellZ = Math.floorDiv(z, PLATEAU_CELL);
        PlateauSite best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    PlateauSite site = siteAt(cx, cz);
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

    /** All plateau sites whose centre lies in the given cell rectangle (used by previews / diagnostics). */
    public List<PlateauSite> sitesInCells(int minCellX, int minCellZ, int maxCellX, int maxCellZ) {
        List<PlateauSite> out = new ArrayList<>();
        for (int cx = minCellX; cx <= maxCellX; cx++) {
            for (int cz = minCellZ; cz <= maxCellZ; cz++) {
                PlateauSite site = siteAt(cx, cz);
                if (site != null) {
                    out.add(site);
                }
            }
        }
        return out;
    }

    /**
     * Small-scale erosion mask in exactly [0, 1] (two octaves of gradient noise, each remapped and clamped).
     * Values above {@link #EROSION_THRESHOLD} are eroded patches; the depth grows smoothly toward the patch core.
     */
    public double erosionNoise01(int x, int z) {
        double n1 = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.075 + 71.3, z * 0.075 - 22.7), 0.0, 1.0);
        double n2 = clamp(0.5 + 0.5 * this.noise.noise2(x * 0.170 - 37.1, z * 0.170 + 48.2), 0.0, 1.0);
        return clamp(0.78 * n1 + 0.22 * n2, 0.0, 1.0);
    }

    /**
     * Erosion depth in blocks for a flat terrace column: 0 outside patches, 1 near eroded patch edges and up to
     * {@link #EROSION_MAX_DEPTH} toward the centre where the erosion noise is strongest.
     */
    public int erosionDepth(int x, int z) {
        double n = erosionNoise01(x, z);
        if (n <= EROSION_THRESHOLD) {
            return 0;
        }
        double t = clamp((n - EROSION_THRESHOLD) / (EROSION_PEAK - EROSION_THRESHOLD), 0.0, 1.0);
        double ramp = smoothstep(0.0, 1.0, t);
        return Math.min(EROSION_MAX_DEPTH, (int) Math.ceil(ramp * EROSION_MAX_DEPTH));
    }

    private static double noise3Threshold(double coverage) {
        return quantileThreshold(coverage, NOISE3_SIGMA);
    }

    /** Noise value threshold for the upper tail fraction of the [0,1] remapped Perlin noise distribution. */
    private static double noiseThreshold(double coverage) {
        return quantileThreshold(coverage, NOISE_SIGMA);
    }

    private static double quantileThreshold(double coverage, double sigma) {
        double targetTail = clamp(coverage, 1.0e-4, 0.5);
        double targetCdf = 1.0 - targetTail;
        // Solve CDF(z) = 1 - coverage for the standard normal, then map z into the remapped noise units.
        double lo = -4.0;
        double hi = 4.0;
        for (int i = 0; i < 48; i++) {
            double mid = (lo + hi) * 0.5;
            if (normalCdf(mid) < targetCdf) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double z = (lo + hi) * 0.5;
        return clamp(NOISE_MEAN + sigma * z, 0.0, 1.0);
    }

    private static double normalCdf(double z) {
        return 0.5 * (1.0 + erf(z / Math.sqrt(2.0)));
    }

    private static double erf(double x) {
        double sign = x < 0.0 ? -1.0 : 1.0;
        double ax = Math.abs(x);
        double t = 1.0 / (1.0 + 0.3275911 * ax);
        double y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t
            - 0.284496736) * t + 0.254829592) * t * Math.exp(-ax * ax);
        return sign * y;
    }

    private int terraceCapMaterial(int x, int z) {
        double broad = this.noise.noise2(x * 0.012 + 23.1, z * 0.012 - 14.8);
        double detail = this.noise.noise2(x * 0.038 - 7.4, z * 0.038 + 9.6);
        if (broad > 0.16) {
            return RED_SANDSTONE;
        }
        if (detail > 0.24) {
            return SMOOTH_SANDSTONE;
        }
        return SANDSTONE;
    }
    /** Surface before ponds are applied: dune floor plus the highest quantised terrace level at this column. */
    public Surface surfaceWithoutPonds(int blockX, int blockZ) {
        double px = blockX + 0.5;
        double pz = blockZ + 0.5;
        double ground = baseHeight(px, pz);
        int groundY = (int) Math.floor(ground);
        double wx = warpX(px, pz);
        double wz = warpZ(px, pz);
        int bestTerrace = Integer.MIN_VALUE;
        int minCellX = Math.floorDiv(blockX - PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int maxCellX = Math.floorDiv(blockX + PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int minCellZ = Math.floorDiv(blockZ - PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int maxCellZ = Math.floorDiv(blockZ + PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        for (int cx = minCellX; cx <= maxCellX; cx++) {
            for (int cz = minCellZ; cz <= maxCellZ; cz++) {
                PlateauSite site = siteAt(cx, cz);
                if (site == null) {
                    continue;
                }
                double dx = px - site.centerX;
                double dz = pz - site.centerZ;
                if (dx * dx + dz * dz > site.reach * site.reach) {
                    continue;
                }
                int terraceY = site.terraceYAt(wx, wz, px, pz, this.noise);
                if (terraceY > bestTerrace) {
                    bestTerrace = terraceY;
                }
            }
        }
        boolean terrace = bestTerrace != Integer.MIN_VALUE && bestTerrace > groundY;
        int topSolid = Math.max(groundY, bestTerrace == Integer.MIN_VALUE ? groundY : bestTerrace);
        return new Surface(topSolid, groundY, terrace, bestTerrace);
    }

    // ---------------------------------------------------------------------------------------------
    // Ponds on flat terrace benches
    // ---------------------------------------------------------------------------------------------

    public Pond pondAt(long cellX, long cellZ) {
        long key = cellKey(cellX, cellZ);
        Optional<Pond> cached = this.pondCache.get(key);
        if (cached == null) {
            if (this.pondCache.size() > CACHE_LIMIT) {
                this.pondCache.clear();
            }
            Pond computed = computePond(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.pondCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Pond computePond(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, POND_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > POND_CHANCE) {
            return null;
        }
        double centerX = cellX * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 6.0;
        double centerZ = cellZ * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 6.0;
        double desiredRadius = 2.6 + rng.nextDouble() * 2.8; // 2.6..5.4 blocks before shrinking to the flat bench
        double aspect = 0.78 + rng.nextDouble() * 0.47;
        double yaw = rng.nextDouble() * Math.PI;
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        double off1x = rng.nextDouble() * 200.0 - 100.0;
        double off1z = rng.nextDouble() * 200.0 - 100.0;
        double off2x = rng.nextDouble() * 200.0 - 100.0;
        double off2z = rng.nextDouble() * 200.0 - 100.0;

        Surface center = surfaceWithoutPonds((int) Math.floor(centerX), (int) Math.floor(centerZ));
        if (!center.terrace()) {
            return null;
        }
        int benchY = center.topSolid();
        if (!sameFlatTerrace(centerX, centerZ, benchY)) {
            return null;
        }
        // Find how much flat bench is available around the candidate centre; shrink the pond to fit narrow terraces.
        double maxReach = desiredRadius * 1.36;
        double safeDistance = maxReach;
        for (int i = 0; i < 12; i++) {
            double angle = i * (Math.PI * 2.0 / 12.0);
            double d = 0.75;
            for (; d <= maxReach; d += 0.75) {
                if (!sameFlatTerrace(around(centerX, centerZ, cos, sin, angle, d, aspect), benchY)) {
                    safeDistance = Math.min(safeDistance, d - 0.75);
                    break;
                }
            }
        }
        double radius = Math.min(desiredRadius, safeDistance / 1.36);
        if (radius < 1.85) {
            return null;
        }
        return new Pond(centerX, centerZ, radius, aspect, cos, sin, benchY, off1x, off1z, off2x, off2z);
    }

    private static double[] around(double cx, double cz, double cos, double sin, double angle, double r, double aspect) {
        double u = Math.cos(angle) * r;
        double v = Math.sin(angle) * r * aspect;
        return new double[]{cx + u * cos - v * sin, cz + u * sin + v * cos};
    }

    private boolean sameFlatTerrace(double px, double pz, int benchY) {
        double[] point = {px, pz};
        return sameFlatTerrace(point, benchY);
    }

    private boolean sameFlatTerrace(double[] point, int benchY) {
        int bx = (int) Math.floor(point[0]);
        int bz = (int) Math.floor(point[1]);
        Surface s = surfaceWithoutPonds(bx, bz);
        return s.terrace() && s.topSolid() == benchY;
    }

    // ---------------------------------------------------------------------------------------------
    // Waterfalls between nearby ponds on different terrace floors
    // ---------------------------------------------------------------------------------------------

    public static final int STREAM_UPPER = 0;
    public static final int STREAM_FALL = 1;
    public static final int STREAM_LOWER = 2;

    /** One carved/carried cell of a waterfall waterway, with the two bank columns perpendicular to the path. */
    public record StreamCell(int x, int z, int kind, int bank1X, int bank1Z, int bank2X, int bank2Z) {
    }

    /** A contained little waterfall from a higher bench pond into a nearby lower bench pond. */
    public final class Waterfall {
        public final long sourceCellX;
        public final long sourceCellZ;
        public final int upperLevel;
        public final int lowerLevel;
        public final int lipX;
        public final int lipZ;
        public final List<StreamCell> cells;
        public final Pond upperPond;
        public final Pond lowerPond;
        final int minCellX;
        final int maxCellX;
        final int minCellZ;
        final int maxCellZ;

        Waterfall(long sourceCellX, long sourceCellZ, Pond upperPond, Pond lowerPond,
                  int upperLevel, int lowerLevel, int lipX, int lipZ, List<StreamCell> cells) {
            this.upperPond = upperPond;
            this.lowerPond = lowerPond;
            this.sourceCellX = sourceCellX;
            this.sourceCellZ = sourceCellZ;
            this.upperLevel = upperLevel;
            this.lowerLevel = lowerLevel;
            this.lipX = lipX;
            this.lipZ = lipZ;
            this.cells = cells;
            int x0 = Integer.MAX_VALUE;
            int x1 = Integer.MIN_VALUE;
            int z0 = Integer.MAX_VALUE;
            int z1 = Integer.MIN_VALUE;
            for (StreamCell cell : cells) {
                x0 = Math.min(x0, Math.min(cell.x(), Math.min(cell.bank1X(), cell.bank2X())));
                x1 = Math.max(x1, Math.max(cell.x(), Math.max(cell.bank1X(), cell.bank2X())));
                z0 = Math.min(z0, Math.min(cell.z(), Math.min(cell.bank1Z(), cell.bank2Z())));
                z1 = Math.max(z1, Math.max(cell.z(), Math.max(cell.bank1Z(), cell.bank2Z())));
            }
            this.minCellX = x0;
            this.maxCellX = x1;
            this.minCellZ = z0;
            this.maxCellZ = z1;
        }

        public boolean isPondCell(int x, int z) {
            double cx = x + 0.5;
            double cz = z + 0.5;
            return this.upperPond.shapeQ(cx, cz) < 1.0 || this.lowerPond.shapeQ(cx, cz) < 1.0;
        }

        public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return this.maxCellX >= minX && this.minCellX <= maxX
                && this.maxCellZ >= minZ && this.minCellZ <= maxZ;
        }
    }

    /** All waterfalls whose waterway bounds intersect the box. */
    public List<Waterfall> waterfallsNear(int minX, int minZ, int maxX, int maxZ) {
        List<Waterfall> out = new ArrayList<>();
        int margin = 52;
        int cellMinX = Math.floorDiv(minX - margin, POND_CELL);
        int cellMaxX = Math.floorDiv(maxX + margin, POND_CELL);
        int cellMinZ = Math.floorDiv(minZ - margin, POND_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + margin, POND_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                Waterfall waterfall = waterfallAt(cx, cz);
                if (waterfall != null && waterfall.intersects(minX, minZ, maxX, maxZ)) {
                    out.add(waterfall);
                }
            }
        }
        return out;
    }

    /** Finds the closest waterfall by pond-grid ring search (used by the debug teleport command). */
    public Waterfall nearestWaterfall(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, POND_CELL);
        int baseCellZ = Math.floorDiv(z, POND_CELL);
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            Waterfall best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    Waterfall waterfall = waterfallAt(cx, cz);
                    if (waterfall == null) {
                        continue;
                    }
                    double dx = waterfall.lipX + 0.5 - x;
                    double dz = waterfall.lipZ + 0.5 - z;
                    double distance = dx * dx + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = waterfall;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }
    private Waterfall waterfallAt(long cellX, long cellZ) {
        long key = cellKey(cellX, cellZ);
        Optional<Waterfall> cached = this.waterfallCache.get(key);
        if (cached == null) {
            if (this.waterfallCache.size() > CACHE_LIMIT) {
                this.waterfallCache.clear();
            }
            Waterfall computed = computeWaterfall(cellX, cellZ);
            cached = Optional.ofNullable(computed);
            this.waterfallCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private Waterfall computeWaterfall(long cellX, long cellZ) {
        Pond upper = pondAt(cellX, cellZ);
        if (upper == null) {
            return null;
        }
        List<Pond> candidates = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                long ox = cellX + dx;
                long oz = cellZ + dz;
                Pond lower = pondAt(ox, oz);
                if (lower == null || lower.benchY > upper.benchY - 3) {
                    continue;
                }
                double cx = lower.centerX - upper.centerX;
                double cz = lower.centerZ - upper.centerZ;
                double dist = Math.sqrt(cx * cx + cz * cz);
                if (dist > 42.0 || dist > upper.radius + lower.radius + 36.0) {
                    continue;
                }
                candidates.add(lower);
            }
        }
        candidates.sort((a, b) -> {
            double da = Math.hypot(a.centerX - upper.centerX, a.centerZ - upper.centerZ)
                + Math.max(0.0, a.benchY - upper.benchY) * 2.0;
            double db = Math.hypot(b.centerX - upper.centerX, b.centerZ - upper.centerZ)
                + Math.max(0.0, b.benchY - upper.benchY) * 2.0;
            return Double.compare(da, db);
        });
        for (Pond lower : candidates) {
            Waterfall waterfall = buildWaterfall(cellX, cellZ, upper, lower);
            if (waterfall != null) {
                return waterfall;
            }
        }
        return null;
    }

    private Waterfall buildWaterfall(long cellX, long cellZ, Pond upper, Pond lower) {
        int upperLevel = upper.benchY;
        int lowerLevel = lower.benchY;
        if (upperLevel - lowerLevel < 3) {
            return null;
        }
        double[] a = pondEdgeToward(upper, lower.centerX, lower.centerZ);
        double[] b = pondEdgeToward(lower, upper.centerX, upper.centerZ);
        List<int[]> path = gridPath(a[0], a[1], b[0], b[1]);
        if (path.size() < 2 || path.size() > 60) {
            return null;
        }
        while (!path.isEmpty() && upper.shapeQ(path.get(0)[0] + 0.5, path.get(0)[1] + 0.5) < 1.0) {
            path.remove(0);
        }
        while (!path.isEmpty() && lower.shapeQ(path.get(path.size() - 1)[0] + 0.5,
            path.get(path.size() - 1)[1] + 0.5) < 1.0) {
            path.remove(path.size() - 1);
        }
        if (path.size() < 2 || path.size() > 60) {
            return null;
        }
        // Reject paths crossing any other pond.
        int px0 = Integer.MAX_VALUE, px1 = Integer.MIN_VALUE, pz0 = Integer.MAX_VALUE, pz1 = Integer.MIN_VALUE;
        for (int[] cell : path) {
            px0 = Math.min(px0, cell[0]);
            px1 = Math.max(px1, cell[0]);
            pz0 = Math.min(pz0, cell[1]);
            pz1 = Math.max(pz1, cell[1]);
        }
        int pondMinX = Math.floorDiv(px0 - 8, POND_CELL);
        int pondMaxX = Math.floorDiv(px1 + 8, POND_CELL);
        int pondMinZ = Math.floorDiv(pz0 - 8, POND_CELL);
        int pondMaxZ = Math.floorDiv(pz1 + 8, POND_CELL);
        for (int cx = pondMinX; cx <= pondMaxX; cx++) {
            for (int cz = pondMinZ; cz <= pondMaxZ; cz++) {
                Pond other = pondAt(cx, cz);
                if (other == null || other == upper || other == lower) {
                    continue;
                }
                for (int[] cell : path) {
                    if (other.shapeQ(cell[0] + 0.5, cell[1] + 0.5) < 1.05) {
                        return null;
                    }
                }
            }
        }
        int n = path.size();
        int[] tops = new int[n];
        for (int i = 0; i < n; i++) {
            tops[i] = surfaceWithoutPonds(path.get(i)[0], path.get(i)[1]).topSolid();
        }
        int firstDrop = -1;
        for (int i = 0; i < n; i++) {
            if (tops[i] < upperLevel) {
                firstDrop = i;
                break;
            }
            if (tops[i] > upperLevel) {
                return null;
            }
        }
        if (firstDrop <= 0) {
            return null;
        }
        int lipIndex = firstDrop - 1;
        int lowerStart = -1;
        for (int i = lipIndex + 1; i < n; i++) {
            if (tops[i] < lowerLevel) {
                return null;
            }
            if (tops[i] == lowerLevel && lowerStart < 0) {
                lowerStart = i;
            }
        }
        if (lowerStart < 0 || lowerStart - lipIndex > 24) {
            return null;
        }
        // Build path key set for bank checks.
        java.util.HashSet<Long> pathKeys = new java.util.HashSet<>();
        for (int[] cell : path) {
            pathKeys.add(packCell(cell[0], cell[1]));
        }
        List<StreamCell> stream = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int[] cell = path.get(i);
            int[] prev = path.get(Math.max(0, i - 1));
            int[] next = path.get(Math.min(n - 1, i + 1));
            int tdx = next[0] - prev[0];
            int tdz = next[1] - prev[1];
            int b1x;
            int b1z;
            int b2x;
            int b2z;
            if (Math.abs(tdx) >= Math.abs(tdz)) {
                b1x = cell[0];
                b1z = cell[1] - 1;
                b2x = cell[0];
                b2z = cell[1] + 1;
            } else {
                b1x = cell[0] - 1;
                b1z = cell[1];
                b2x = cell[0] + 1;
                b2z = cell[1];
            }
            int kind = i < lipIndex ? STREAM_UPPER : (i == lipIndex ? STREAM_FALL : STREAM_LOWER);
            if (!bankAllows(b1x, b1z, kind, upper, lower, upperLevel, lowerLevel, pathKeys)
                || !bankAllows(b2x, b2z, kind, upper, lower, upperLevel, lowerLevel, pathKeys)) {
                return null;
            }
            stream.add(new StreamCell(cell[0], cell[1], kind, b1x, b1z, b2x, b2z));
        }
        int lipX = path.get(lipIndex)[0];
        int lipZ = path.get(lipIndex)[1];
        return new Waterfall(cellX, cellZ, upper, lower, upperLevel, lowerLevel, lipX, lipZ, stream);
    }

    private boolean bankAllows(int bx, int bz, int kind, Pond upper, Pond lower,
                               int upperLevel, int lowerLevel, java.util.HashSet<Long> pathKeys) {
        if (pathKeys.contains(packCell(bx, bz))) {
            return true;
        }
        double cx = bx + 0.5;
        double cz = bz + 0.5;
        boolean inUpper = upper.shapeQ(cx, cz) < 1.0;
        boolean inLower = lower.shapeQ(cx, cz) < 1.0;
        if (kind == STREAM_FALL) {
            // Full-height fall slot must not open sideways into either pond.
            return !inUpper && !inLower;
        }
        if (kind == STREAM_UPPER) {
            return !inLower;
        }
        // Lower channel may meet the lower pond; it must not cut back into the upper pond.
        return !inUpper;
    }

    private static long packCell(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private double[] pondEdgeToward(Pond pond, double targetX, double targetZ) {
        double dx = targetX - pond.centerX;
        double dz = targetZ - pond.centerZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0e-4) {
            dx = 1.0;
            dz = 0.0;
            len = 1.0;
        }
        dx /= len;
        dz /= len;
        double maxDist = pond.radius * Math.max(1.0, pond.aspect) * 1.8 + 4.0;
        for (double d = 0.0; d <= maxDist; d += 0.15) {
            double px = pond.centerX + dx * d;
            double pz = pond.centerZ + dz * d;
            if (pond.shapeQ(px, pz) >= 1.0) {
                return new double[]{px, pz};
            }
        }
        return new double[]{pond.centerX + dx * maxDist, pond.centerZ + dz * maxDist};
    }

    /** 4-connected digital line of grid cells from one point to another. */
    private static List<int[]> gridPath(double x0, double z0, double x1, double z1) {
        int startX = (int) Math.floor(x0);
        int startZ = (int) Math.floor(z0);
        int endX = (int) Math.floor(x1);
        int endZ = (int) Math.floor(z1);
        List<int[]> out = new ArrayList<>();
        out.add(new int[]{startX, startZ});
        int dxTotal = endX - startX;
        int dzTotal = endZ - startZ;
        int steps = Math.max(Math.abs(dxTotal), Math.abs(dzTotal));
        for (int i = 1; i <= steps; i++) {
            int nx = (int) Math.round(startX + dxTotal * (i / (double) steps));
            int nz = (int) Math.round(startZ + dzTotal * (i / (double) steps));
            int[] last = out.get(out.size() - 1);
            int lx = last[0];
            int lz = last[1];
            if (nx != lx && nz != lz) {
                // Insert one orthogonal intermediate cell to keep the waterway 4-connected.
                if (Math.abs(nx - lx) + Math.abs(nz - lz) <= 2) {
                    out.add(new int[]{nx, lz});
                } else {
                    out.add(new int[]{lx, nz});
                }
            }
            int[] prev = out.get(out.size() - 1);
            if (prev[0] != nx || prev[1] != nz) {
                out.add(new int[]{nx, nz});
            }
        }
        return out;
    }
    // ---------------------------------------------------------------------------------------------
    // Column planning / materials
    // ---------------------------------------------------------------------------------------------

    public ColumnPlan planColumn(int x, int z) {
        Surface surface = surfaceWithoutPonds(x, z);
        double px = x + 0.5;
        double pz = z + 0.5;

        Pond activePond = null;
        double activeQ = Double.MAX_VALUE;
        boolean shore = false;
        int minCellX = Math.floorDiv(x - POND_QUERY_MARGIN, POND_CELL);
        int maxCellX = Math.floorDiv(x + POND_QUERY_MARGIN, POND_CELL);
        int minCellZ = Math.floorDiv(z - POND_QUERY_MARGIN, POND_CELL);
        int maxCellZ = Math.floorDiv(z + POND_QUERY_MARGIN, POND_CELL);
        for (int cx = minCellX; cx <= maxCellX; cx++) {
            for (int cz = minCellZ; cz <= maxCellZ; cz++) {
                Pond pond = pondAt(cx, cz);
                if (pond == null) {
                    continue;
                }
                double q = pond.shapeQ(px, pz);
                if (q < activeQ) {
                    activeQ = q;
                    if (q < 1.0) {
                        activePond = pond;
                    }
                }
                if (q < 1.45 && pond.benchY == surface.topSolid()) {
                    shore = true;
                }
            }
        }

        boolean terrace = surface.terrace();
        boolean pondColumn = activePond != null;
        if (!terrace && !pondColumn && !shore) {
            // Open lowland: exactly the ordinary terrain generator of the previous Arch Desert biome (dunes,
            // hummocks, exposed strata and rare oases), without any large Arch mountain formations. Sandstone
            // hills and knobs are added on top in a separate relief pass (see landscapeReliefNear).
            List<ArchDesertField.Oasis> oases = this.landscape.oasesNear(x, z, x, z);
            if (this.borderGrid > 0) {
                oases.removeIf(oasis -> oasis.nearBorder(this.borderGrid, ArchDesertField.OASIS_BORDER_CLEARANCE));
            }
            ArchDesertField.ColumnPlan archPlan = this.landscape.planColumn(x, z, oases);
            return new ColumnPlan(surface.groundY(), archPlan.topSolid(), archPlan.waterLevel(),
                false, false, false, archPlan.sandMaterial(), 0, archPlan.exposedRock(), archPlan);
        }
        int topSolid;
        int waterLevel = Integer.MIN_VALUE;
        int sandMaterial = paleSandMaterial(x, z, surface.groundY());
        int sandCapDepth;

        if (activePond != null) {
            // Flush pond: water surface reaches the bench top block level; basin floor is 2-4 blocks lower.
            double inner = smoothstep(0.0, 0.90, 1.0 - activeQ);
            int extra = (int) Math.floor(inner * 2.0);
            topSolid = activePond.benchY - 2 - extra;
            waterLevel = activePond.benchY;
            sandMaterial = SAND;
            sandCapDepth = 1;
            terrace = true;
            shore = false;
        } else {
            topSolid = surface.topSolid();
            if (shore) {
                sandMaterial = SAND;
                sandCapDepth = 2;
            } else if (terrace) {
                double patch = 0.62 * this.noise.noise2(x * 0.025 + 17.3, z * 0.025 - 6.1)
                    + 0.38 * this.noise.noise2(x * 0.060 - 8.4, z * 0.060 + 13.7);
                sandCapDepth = patch > 0.30 ? (patch > 0.52 ? 2 : 1) : 0;
                int erosion = erosionDepth(x, z);
                if (erosion > 0) {
                    topSolid = Math.max(surface.groundY(), topSolid - erosion);
                }
            } else {
                double capNoise = 0.5 + 0.5 * this.noise.noise2(x * 0.045 + 11.0, z * 0.045 - 4.0);
                sandCapDepth = 2 + (int) Math.floor(capNoise * 2.4);
            }
        }

        boolean exposedRock = false;
        if (!terrace && !pondColumn && !shore) {
            double gx = (baseHeight(px + 1.0, pz) - baseHeight(px - 1.0, pz)) * 0.5;
            double gz = (baseHeight(px, pz + 1.0) - baseHeight(px, pz - 1.0)) * 0.5;
            double slope = Math.sqrt(gx * gx + gz * gz);
            double rockBias = 0.10 * this.noise.noise2(x * 0.017 + 3.7, z * 0.017 - 8.2);
            exposedRock = slope + rockBias > ROCK_SLOPE_THRESHOLD;
        }

        return new ColumnPlan(surface.groundY(), topSolid, waterLevel, terrace, activePond != null, shore,
            sandMaterial, sandCapDepth, exposedRock, null);
    }

    /** Material of one terrain column. Returns AIR above the surface and WATER in pond basins. */
    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (plan.archPlan() != null) {
            return this.landscape.terrainMaterial(plan.archPlan(), x, y, z);
        }
        if (y > plan.topSolid()) {
            if (plan.waterLevel() != Integer.MIN_VALUE && y <= plan.waterLevel()) {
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
        int depth = plan.topSolid() - y;
        if (plan.pond()) {
            boolean deepBottom = depth == 0 && plan.waterLevel() - plan.topSolid() >= 4;
            return deepBottom ? CLAY : SAND;
        }
        if (plan.pondShore()) {
            return depth < 2 ? SAND : strataMaterial(x, y, z);
        }
        if (plan.terrace()) {
            if (depth < plan.sandCapDepth()) {
                return plan.sandMaterial();
            }
            if (depth == 0) {
                return terraceCapMaterial(x, z);
            }
            return strataMaterial(x, y, z);
        }
        if (plan.exposedRock()) {
            return strataMaterial(x, y, z);
        }
        if (depth < plan.sandCapDepth()) {
            return plan.sandMaterial();
        }
        return strataMaterial(x, y, z);
    }

    /** Simple ordinary relief (Arch sandstone hills + knobs, no large formations) near a box. */
    public List<ArchDesertField.Formation> landscapeReliefNear(int minX, int minZ, int maxX, int maxZ) {
        return this.landscape.simpleReliefNear(minX, minZ, maxX, maxZ);
    }

    /**
     * Top solid Y of the ordinary lowland landscape at a column (Arch terrain + optional simple hill/knob relief),
     * used by {@code getBaseColumn}. Returns the plain terrain top for plateau/pond columns or oasis water columns.
     */
    public int lowlandReliefTop(ColumnPlan plan, int x, int z, List<ArchDesertField.Formation> relief) {
        if (plan.archPlan() == null) {
            return plan.topSolid();
        }
        int baseTop = plan.archPlan().topSolid();
        if (plan.archPlan().waterLevel() != Integer.MIN_VALUE && plan.archPlan().waterLevel() > baseTop) {
            return baseTop;
        }
        int top = baseTop;
        double px = x + 0.5;
        double pz = z + 0.5;
        for (int i = 0; i < relief.size(); i++) {
            ArchDesertField.Formation f = relief.get(i);
            if (px < f.minX || px > f.maxX || pz < f.minZ || pz > f.maxZ) {
                continue;
            }
            int extra = (int) Math.floor(f.apronThickness(px, pz));
            if (extra > 0 && baseTop + extra > top) {
                top = baseTop + extra;
            }
            int maxY = Math.min(MAX_Y, (int) Math.ceil(f.maxY));
            for (int y = maxY; y >= baseTop + 1 && y > top; y--) {
                if (f.contains(px, y + 0.5, pz)) {
                    top = y;
                    break;
                }
            }
        }
        return top;
    }

    private boolean isBedrock(int x, int y, int z) {
        if (y == MIN_Y) {
            return true;
        }
        if (y > MIN_Y + 3) {
            return false;
        }
        long h = mix(this.seed ^ BEDROCK_SALT, 0L, x, z);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (y == MIN_Y + 1) {
            return roll < 0.65;
        }
        if (y == MIN_Y + 2) {
            return roll < 0.35;
        }
        return roll < 0.12;
    }

    // ---------------------------------------------------------------------------------------------
    // 3D cliff / cave erosion (used by the generator and previews as a final carving pass)
    // ---------------------------------------------------------------------------------------------

    /**
     * Near-top erosion noise, clamped to [0,1] and strongly elongated vertically: horizontal wavelength ~12 blocks
     * (second octave ~6) against vertical wavelength ~62 blocks (second octave ~25).
     */
    public double topErosionNoise01(int x, int y, int z) {
        double n1 = clamp(0.5 + 0.5 * this.noise.noise3(x * 0.080 + 81.3, y * 0.016 - 17.4, z * 0.080 - 44.1), 0.0, 1.0);
        double n2 = clamp(0.5 + 0.5 * this.noise.noise3(x * 0.180 - 23.6, y * 0.040 + 9.8, z * 0.180 + 61.2), 0.0, 1.0);
        return clamp(0.80 * n1 + 0.20 * n2, 0.0, 1.0);
    }

    /** True for columns on the top two main terrace levels of a nearby plateau lobe (near-top erosion zone). */
    public boolean inTopZone(int blockX, int blockZ, int topSolid) {
        double px = blockX + 0.5;
        double pz = blockZ + 0.5;
        int minCellX = Math.floorDiv(blockX - PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int maxCellX = Math.floorDiv(blockX + PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int minCellZ = Math.floorDiv(blockZ - PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        int maxCellZ = Math.floorDiv(blockZ + PLATEAU_QUERY_MARGIN, PLATEAU_CELL);
        for (int cx = minCellX; cx <= maxCellX; cx++) {
            for (int cz = minCellZ; cz <= maxCellZ; cz++) {
                PlateauSite site = siteAt(cx, cz);
                if (site == null) {
                    continue;
                }
                double sdx = px - site.centerX;
                double sdz = pz - site.centerZ;
                if (sdx * sdx + sdz * sdz > site.reach * site.reach) {
                    continue;
                }
                for (Lobe lobe : site.lobes) {
                    int upperStart = lobe.levelY[Math.max(1, lobe.levels - 1)];
                    if (topSolid < upperStart) {
                        continue;
                    }
                    double dx = px - lobe.centerX;
                    double dz = pz - lobe.centerZ;
                    double bound = lobe.radius * Math.max(1.0, lobe.aspect) * 1.50;
                    if (dx * dx + dz * dz <= bound * bound) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Near-top 3D carve test for a terrace rock voxel. Vertically elongated erosion cuts the ring contour and makes
     * the top surface uneven: shallow 1-3 block pits interior, deeper edge grooves near open cliff/contour air,
     * always keeping a solid wall margin behind the opening so the rim is not sliced apart. Short radial
     * rim-to-basin tunnels are handled separately by {@link RimTunnel}.
     */
    public boolean carvesAt(int x, int y, int z, ColumnPlan plan, boolean topZone, CarveGrid grid) {
        if (!plan.terrace() || plan.pond() || plan.pondShore()) {
            return false;
        }
        int top = plan.topSolid();
        if (y > top || y < plan.groundY() + 2 || y < MIN_Y || y > MAX_Y) {
            return false;
        }
        if (grid.height(x, z) < y) {
            return false;
        }
        int depthFromTop = top - y;
        if (!topZone || depthFromTop >= TOP_EROSION_MAX_DEPTH) {
            return false;
        }
        if (topErosionNoise01(x, y, z) <= TOP_EROSION_THRESHOLD) {
            return false;
        }
        if (depthFromTop < TOP_EROSION_INTERIOR_DEPTH) {
            return true;
        }
        if (depthFromTop < TOP_EROSION_EDGE_DEPTH) {
            int[] open = nearestOpen(grid, x, z, y, TOP_EROSION_EDGE_REACH);
            return open != null && hasSolidBehind(grid, x, z, y, open[0], open[1]);
        }
        return false;
    }

    /** Offset of the nearest open (height &lt; y) column within maxRadius, or null. Result is {dx, dz}. */
    private static int[] nearestOpen(CarveGrid grid, int x, int z, int y, int maxRadius) {
        int bestD2 = Integer.MAX_VALUE;
        int bestDx = 0;
        int bestDz = 0;
        int r2 = maxRadius * maxRadius;
        for (int dx = -maxRadius; dx <= maxRadius; dx++) {
            for (int dz = -maxRadius; dz <= maxRadius; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 == 0 || d2 > r2 || d2 >= bestD2) {
                    continue;
                }
                if (grid.height(x + dx, z + dz) < y) {
                    bestD2 = d2;
                    bestDx = dx;
                    bestDz = dz;
                }
            }
        }
        if (bestD2 == Integer.MAX_VALUE) {
            return null;
        }
        return new int[]{bestDx, bestDz};
    }

    /** True if a fan of rays opposite the opening stays solid for the wall margin (prevents through-holes/slices). */
    private static boolean hasSolidBehind(CarveGrid grid, int x, int z, int y, int openDx, int openDz) {
        double len = Math.sqrt(openDx * openDx + openDz * openDz);
        if (len < 1.0e-6) {
            return false;
        }
        double bx = -openDx / len;
        double bz = -openDz / len;
        double[] fan = {-1.05, -0.52, 0.0, 0.52, 1.05};
        for (double angle : fan) {
            double c = Math.cos(angle);
            double s = Math.sin(angle);
            double rx = bx * c - bz * s;
            double rz = bx * s + bz * c;
            for (int d = 1; d <= EROSION_WALL_MARGIN; d++) {
                int sx = (int) Math.round(x + rx * d);
                int sz = (int) Math.round(z + rz * d);
                if (grid.height(sx, sz) < y) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Local pre-3D-erosion terrace top height grid around a chunk, cached for carve tests. */
    public static final class CarveGrid {
        final int minX;
        final int minZ;
        final int maxX;
        final int maxZ;
        final int nz;
        final int[] heights;

        public CarveGrid(LayeredPlateauField field, int minX, int minZ, int maxX, int maxZ) {
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
            int nx = Math.max(1, maxX - minX + 1);
            this.nz = Math.max(1, maxZ - minZ + 1);
            this.heights = new int[nx * this.nz];
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    this.heights[(x - minX) * this.nz + (z - minZ)] = field.surfaceWithoutPonds(x, z).topSolid();
                }
            }
        }

        public int height(int x, int z) {
            if (x < this.minX || x > this.maxX || z < this.minZ || z > this.maxZ) {
                return Integer.MIN_VALUE;
            }
            return this.heights[(x - this.minX) * this.nz + (z - this.minZ)];
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Value types
    // ---------------------------------------------------------------------------------------------

    /** Surface sample before ponds: dune ground plus the highest terrace top (or MIN if none). */
    public record Surface(int topSolid, int groundY, boolean terrace, int terraceY) {
    }

    public record ColumnPlan(
        int groundY,
        int topSolid,
        int waterLevel,
        boolean terrace,
        boolean pond,
        boolean pondShore,
        int sandMaterial,
        int sandCapDepth,
        boolean exposedRock,
        /** Non-null only in open lowlands; carries the ordinary Arch Desert column plan (dunes, strata, oases). */
        ArchDesertField.ColumnPlan archPlan
    ) {
    }

    public final class PlateauSite {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        /** Short worm-like tunnels from the outside rim into the actual inner terrace floors (1-4 per plateau). */
        public final RimTunnel[] rimTunnels;
        /** Main lobe nominal radius; satellite lobes may extend the footprint beyond this. */
        public final double radius;
        final double aspect;
        final double yaw;
        public final int levels;
        public final int step;
        public final int baseY;
        public final int topY;
        final Lobe[] lobes;
        final double reach;
        /** Actual measured footprint radius for the fitted anchor-world landmark (NaN for natural plateaus). */
        double anchorReach = Double.NaN;

        PlateauSite(long cellX, long cellZ, double centerX, double centerZ, double radius, double aspect, double yaw,
                    int levels, int step, int baseY, Lobe[] lobes, RimTunnel[] rimTunnels) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.rimTunnels = rimTunnels;
            this.radius = radius;
            this.aspect = aspect;
            this.yaw = yaw;
            this.levels = levels;
            this.step = step;
            this.baseY = baseY;
            int highest = baseY;
            for (Lobe lobe : lobes) {
                highest = Math.max(highest, lobe.levelY[lobe.levels]);
            }
            this.topY = highest;
            this.lobes = lobes;
            double r = 0.0;
            for (Lobe lobe : lobes) {
                double dx = lobe.centerX - centerX;
                double dz = lobe.centerZ - centerZ;
                double lobeReach = lobe.radius * Math.max(1.0, lobe.aspect) * 1.42 + WARP_AMPLITUDE + 4.0;
                r = Math.max(r, Math.sqrt(dx * dx + dz * dz) + lobeReach);
            }
            this.reach = r;
        }

        public int lobeCount() {
            return this.lobes.length;
        }

        public boolean hasRimTunnel() {
            return this.rimTunnels.length > 0;
        }

        /** Highest quantised terrace Y contributed by any lobe at this warped point, or MIN_VALUE. */
        int terraceYAt(double wx, double wz, double rawX, double rawZ, ArchDesertField.SeedNoise noise) {
            int best = Integer.MIN_VALUE;
            for (Lobe lobe : this.lobes) {
                int y = lobe.terraceYAt(wx, wz, rawX, rawZ, noise);
                if (y > best) {
                    best = y;
                }
            }
            return best;
        }
    }

    static final class Lobe {
        final double centerX;
        final double centerZ;
        final double radius;
        final double aspect;
        final double cos;
        final double sin;
        final int levels;
        final int[] levelY;
        /** Partial intermediate shelf height for riser k (between levelY[k-1] and levelY[k]), or -1 if none. */
        final int[] midY;
        final double ledgeOffX;
        final double ledgeOffZ;
        final int innerLevel;
        final double innerCenterX;
        final double innerCenterZ;
        final double innerRadius;
        final double innerAspect;
        final double innerCos;
        final double innerSin;
        final double shape1X;
        final double shape1Z;
        final double shape2X;
        final double shape2Z;
        final double innerShape1X;
        final double innerShape1Z;
        final double innerShape2X;
        final double innerShape2Z;
        final double quickRadius;
        final int baseY;

        Lobe(double centerX, double centerZ, double radius, double aspect, double yaw, int levels, int baseStep,
             int baseY, int innerLevel, SiteRandom rng) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = Math.cos(yaw);
            this.sin = Math.sin(yaw);
            this.levels = levels;
            this.innerLevel = innerLevel;
            this.baseY = baseY;
            // Floor heights are deliberately unequal: every riser is an independent 6..16 block cliff.
            this.levelY = new int[levels + 1];
            this.midY = new int[levels + 1];
            this.levelY[0] = baseY;
            this.midY[0] = -1;
            int shelves = 0;
            int maxShelves = levels >= 5 ? 3 : 2;
            for (int k = 1; k <= levels; k++) {
                int riser = Math.max(6, Math.min(16, baseStep + (int) Math.floor(rng.nextDouble() * 11.0) - 5));
                this.levelY[k] = this.levelY[k - 1] + riser;
                this.midY[k] = -1;
                // Only certain layers get a partial intermediate shelf (at most 2-3 per lobe), at a random height
                // inside that riser. The shelf appears only in noisy patches gated in terraceYAt().
                if (shelves < maxShelves && rng.nextDouble() < 0.62 && riser >= 8) {
                    double fraction = 0.32 + rng.nextDouble() * 0.36;
                    int mid = this.levelY[k - 1]
                        + Math.max(2, Math.min(riser - 2, (int) Math.round(riser * fraction)));
                    this.midY[k] = mid;
                    shelves++;
                }
            }
            this.ledgeOffX = rng.nextDouble() * 200.0 - 100.0;
            this.ledgeOffZ = rng.nextDouble() * 200.0 - 100.0;
            // Shaped inner bowl, shifted, slightly independent ellipse so its contours differ from the outer ones.
            double innerAngle = rng.nextDouble() * Math.PI * 2.0;
            double innerOffset = radius * (0.04 + rng.nextDouble() * 0.11);
            this.innerCenterX = centerX + Math.cos(innerAngle) * innerOffset;
            this.innerCenterZ = centerZ + Math.sin(innerAngle) * innerOffset;
            this.innerRadius = radius * (0.38 + rng.nextDouble() * 0.18);
            this.innerAspect = aspect * (0.78 + rng.nextDouble() * 0.44);
            double innerYaw = yaw + (rng.nextDouble() - 0.5) * 1.2;
            this.innerCos = Math.cos(innerYaw);
            this.innerSin = Math.sin(innerYaw);
            this.shape1X = rng.nextDouble() * 200.0 - 100.0;
            this.shape1Z = rng.nextDouble() * 200.0 - 100.0;
            this.shape2X = rng.nextDouble() * 200.0 - 100.0;
            this.shape2Z = rng.nextDouble() * 200.0 - 100.0;
            this.innerShape1X = rng.nextDouble() * 200.0 - 100.0;
            this.innerShape1Z = rng.nextDouble() * 200.0 - 100.0;
            this.innerShape2X = rng.nextDouble() * 200.0 - 100.0;
            this.innerShape2Z = rng.nextDouble() * 200.0 - 100.0;
            this.quickRadius = radius * Math.max(1.0, aspect) * 1.52;
        }

        int terraceYAt(double wx, double wz, double rawX, double rawZ, ArchDesertField.SeedNoise noise) {
            double dx = wx - this.centerX;
            double dz = wz - this.centerZ;
            if (dx * dx + dz * dz > this.quickRadius * this.quickRadius) {
                return Integer.MIN_VALUE;
            }
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double rad = Math.sqrt((u / this.radius) * (u / this.radius)
                + (v / (this.radius * this.aspect)) * (v / (this.radius * this.aspect)));
            double nx = (rawX - this.centerX) / this.radius;
            double nz = (rawZ - this.centerZ) / this.radius;
            // Outer shape: radial distance warped by radius-scaled noise. Contours of different levels are level sets
            // of the same noisy potential, so each lower footprint is a different shape and automatically contains
            // the higher ones.
            double w = rad
                + 0.24 * noise.noise2(nx * 1.7 + this.shape1X, nz * 1.7 + this.shape1Z)
                + 0.09 * noise.noise2(nx * 3.4 + this.shape2X, nz * 3.4 + this.shape2Z);
            double outerLevel = this.levels * smoothstep(1.08, 0.55, w);
            if (outerLevel < 0.10) {
                return Integer.MIN_VALUE;
            }

            // Inner basin potential: high at the shifted inner rim, low toward the centre, with its own noise so the
            // descending contours are independent shapes too. min(outer, inner) keeps every higher level nested.
            double idx = wx - this.innerCenterX;
            double idz = wz - this.innerCenterZ;
            double iu = idx * this.innerCos + idz * this.innerSin;
            double iv = -idx * this.innerSin + idz * this.innerCos;
            double radI = Math.sqrt((iu / this.innerRadius) * (iu / this.innerRadius)
                + (iv / (this.innerRadius * this.innerAspect)) * (iv / (this.innerRadius * this.innerAspect)));
            double inx = (rawX - this.innerCenterX) / this.innerRadius;
            double inz = (rawZ - this.innerCenterZ) / this.innerRadius;
            double wi = radI
                + 0.18 * noise.noise2(inx * 1.9 + this.innerShape1X, inz * 1.9 + this.innerShape1Z)
                + 0.05 * noise.noise2(inx * 3.8 + this.innerShape2X, inz * 3.8 + this.innerShape2Z);
            double innerValue = this.innerLevel + (this.levels - this.innerLevel) * smoothstep(0.0, 1.0, wi);

            double potential = Math.min(outerLevel, innerValue);
            if (potential <= 0.0) {
                return Integer.MIN_VALUE;
            }
            int k = (int) Math.floor(potential + 0.5);
            if (k > this.levels) {
                k = this.levels;
            }
            // Partial intermediate layer: where a separate noise patch opens, lift the top of the lower floor up
            // to a random in-between height (midY[k+1]) before the main upper cliff. The patch width varies with the
            // gate noise, so the intermediate shelf appears only in some places at a non-uniform height.
            int upperK = k + 1;
            if (upperK <= this.levels && this.midY[upperK] >= 0) {
                double gate = clamp(0.5 + 0.5 * noise.noise2(rawX * 0.045 + this.ledgeOffX,
                    rawZ * 0.045 + this.ledgeOffZ), 0.0, 1.0);
                double shelfWidth = 0.36 * smoothstep(SHELF_THRESHOLD, SHELF_PEAK, gate);
                if (shelfWidth > 0.0 && potential >= upperK - 0.5 - shelfWidth) {
                    return this.midY[upperK];
                }
            }
            return this.beveledTerraceY(potential);
        }

        /**
         * Maps the continuous terrace potential to an integer height using beveled stair corners. Far from a main
         * threshold it returns the flat level; within TERRACE_BEVEL potential units of a boundary between level n-1
         * and n it blends with smoothstep and quantises to TERRACE_BEVEL_STEPS micro-steps, so each riser is broken
         * into smaller rounded corner steps instead of one sharp 90-degree step.
         */
        private int beveledTerraceY(double potential) {
            double x = potential + 0.5;
            int nearestBoundary = (int) Math.round(x);
            if (nearestBoundary < 1) {
                nearestBoundary = 1;
            }
            if (nearestBoundary > this.levels) {
                nearestBoundary = this.levels;
            }
            double distance = Math.abs(x - nearestBoundary);
            if (distance >= TERRACE_BEVEL) {
                int k = (int) Math.floor(x);
                if (k < 1) {
                    return Integer.MIN_VALUE;
                }
                if (k > this.levels) {
                    k = this.levels;
                }
                return this.levelY[k];
            }
            double t = (x - (nearestBoundary - TERRACE_BEVEL)) / (2.0 * TERRACE_BEVEL);
            double u = smoothstep(0.0, 1.0, clamp(t, 0.0, 1.0));
            int low = this.levelY[nearestBoundary - 1];
            int high = this.levelY[nearestBoundary];
            int step = (int) Math.round(u * TERRACE_BEVEL_STEPS);
            if (step <= 0) {
                return low;
            }
            if (step >= TERRACE_BEVEL_STEPS) {
                return high;
            }
            return low + (int) Math.round((high - low) * (step / (double) TERRACE_BEVEL_STEPS));
        }
    }
    /**
     * Short worm-like radial tunnel connecting an actual inner terrace floor with the outside environment. Its
     * centreline starts exactly at the chosen floor point, then bends sideways and vertically (plus an optional
     * vertical slope) like a worm while passing through the rim rock.
     */
    public final class RimTunnel {
        public final double originX;
        public final double originZ;
        private final double siteCenterX;
        private final double siteCenterZ;
        public final double dirX;
        public final double dirZ;
        public final double maxLength;
        public final double radiusH;
        public final double radiusV;
        public final double centerY;
        public double outerMouthX;
        public double outerMouthZ;
        private final double siteRadius;
        private final double slope;
        private final double latAmp;
        private final double latPeriod;
        private final double latPhase;
        private final double vertAmp;
        private final double vertPeriod;
        private final double vertPhase;
        private final double offX;
        private final double offY;
        private final double offZ;

        RimTunnel(double originX, double originZ, double siteCenterX, double siteCenterZ, double dirX, double dirZ,
                  double maxLength, double radiusH, double radiusV, double centerY, double siteRadius,
                  double slope, double latAmp, double latPeriod, double latPhase,
                  double vertAmp, double vertPeriod, double vertPhase, SiteRandom rng) {
            this.originX = originX;
            this.originZ = originZ;
            this.siteCenterX = siteCenterX;
            this.siteCenterZ = siteCenterZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.maxLength = maxLength;
            this.radiusH = radiusH;
            this.radiusV = radiusV;
            this.centerY = centerY;
            this.siteRadius = siteRadius;
            this.slope = slope;
            this.latAmp = latAmp;
            this.latPeriod = latPeriod;
            this.latPhase = latPhase;
            this.vertAmp = vertAmp;
            this.vertPeriod = vertPeriod;
            this.vertPhase = vertPhase;
            this.outerMouthX = originX + dirX * maxLength;
            this.outerMouthZ = originZ + dirZ * maxLength;
            this.offX = rng.nextDouble() * 200.0 - 100.0;
            this.offY = rng.nextDouble() * 200.0 - 100.0;
            this.offZ = rng.nextDouble() * 200.0 - 100.0;
        }

        void setOuterMouth(double x, double z) {
            this.outerMouthX = x;
            this.outerMouthZ = z;
        }

        private double wiggleRamp(double s) {
            return smoothstep(0.0, 8.0, s);
        }

        private double lateralOffset(double s) {
            double ramp = this.wiggleRamp(s);
            double a = 2.0 * Math.PI * s / this.latPeriod + this.latPhase;
            double b = 2.0 * Math.PI * s / (this.latPeriod * 0.55) + this.latPhase * 1.7;
            return ramp * (this.latAmp * (Math.sin(a) - Math.sin(this.latPhase))
                + this.latAmp * 0.35 * (Math.sin(b) - Math.sin(this.latPhase * 1.7)));
        }

        private double verticalOffset(double s) {
            double ramp = this.wiggleRamp(s);
            double a = 2.0 * Math.PI * s / this.vertPeriod + this.vertPhase;
            return ramp * (this.slope * s + this.vertAmp * (Math.sin(a) - Math.sin(this.vertPhase)));
        }

        double centerXAt(double s) {
            return this.originX + this.dirX * s - this.dirZ * this.lateralOffset(s);
        }

        double centerZAt(double s) {
            return this.originZ + this.dirZ * s + this.dirX * this.lateralOffset(s);
        }

        double centerYAt(double s) {
            return this.centerY + this.verticalOffset(s);
        }

        public double minX() {
            double endX = this.originX + this.dirX * this.maxLength;
            return Math.min(this.originX, endX) - this.latAmp * 1.5 - this.radiusH * 2.3 - 2.0;
        }

        public double maxX() {
            double endX = this.originX + this.dirX * this.maxLength;
            return Math.max(this.originX, endX) + this.latAmp * 1.5 + this.radiusH * 2.3 + 2.0;
        }

        public double minZ() {
            double endZ = this.originZ + this.dirZ * this.maxLength;
            return Math.min(this.originZ, endZ) - this.latAmp * 1.5 - this.radiusH * 2.3 - 2.0;
        }

        public double maxZ() {
            double endZ = this.originZ + this.dirZ * this.maxLength;
            return Math.max(this.originZ, endZ) + this.latAmp * 1.5 + this.radiusH * 2.3 + 2.0;
        }

        public double minY() {
            double yEnd = this.centerY + Math.min(0.0, this.slope * this.maxLength);
            return yEnd - this.vertAmp * 2.2 - this.radiusV * 3.2 - 2.0;
        }

        public double maxY() {
            double yEnd = this.centerY + Math.max(0.0, this.slope * this.maxLength);
            return yEnd + this.vertAmp * 2.2 + this.radiusV * 3.2 + 2.0;
        }

        /** True if the world point lies inside this tunnel tube. */
        public boolean contains(double px, double py, double pz) {
            double rx = px - this.originX;
            double rz = pz - this.originZ;
            double s = rx * this.dirX + rz * this.dirZ;
            if (s < 0.0 || s > this.maxLength) {
                return false;
            }
            double perp = -rx * this.dirZ + rz * this.dirX;
            double pd = perp - this.lateralOffset(s);
            double dy = py - this.centerYAt(s);
            double distFromSite = Math.sqrt((px - this.siteCenterX) * (px - this.siteCenterX)
                + (pz - this.siteCenterZ) * (pz - this.siteCenterZ));
            double outerFlare = smoothstep(this.siteRadius * 0.82, this.siteRadius * 1.12, distFromSite);
            double innerFlare = smoothstep(this.siteRadius * 0.66, this.siteRadius * 0.35, distFromSite);
            double localH = this.radiusH * (1.0 + 0.45 * outerFlare + 0.30 * innerFlare);
            double localV = this.radiusV * (dy >= 0.0 ? 1.0 + 0.85 * outerFlare + 0.55 * innerFlare : 1.0);
            if (Math.abs(pd) > localH * 1.25 || Math.abs(dy) > localV * 1.25) {
                return false;
            }
            double n = noise.noise3(px * 0.13 + this.offX, py * 0.11 + this.offY, pz * 0.13 + this.offZ);
            double mod = 1.0 + 0.18 * n;
            double qx = pd / (localH * mod);
            if (Math.abs(qx) >= 1.0) {
                return false;
            }
            // Flat walkable floor across the tunnel width, arched ceiling above (no curved U-shaped bottom that
            // forces climbing/jumping sideways inside rim tunnels).
            double floorY = this.centerYAt(s) - this.radiusV;
            if (py < floorY) {
                return false;
            }
            double ceilY = this.centerYAt(s) + localV * mod * Math.sqrt(1.0 - qx * qx);
            return py < ceilY;
        }
    }
    public final class Pond {
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        final double cos;
        final double sin;
        public final int benchY;
        final double off1X;
        final double off1Z;
        final double off2X;
        final double off2Z;

        Pond(double centerX, double centerZ, double radius, double aspect, double cos, double sin, int benchY,
             double off1X, double off1Z, double off2X, double off2Z) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.benchY = benchY;
            this.off1X = off1X;
            this.off1Z = off1Z;
            this.off2X = off2X;
            this.off2Z = off2Z;
        }

        /** Normalised elliptical distance from the pond centre, warped by noise (1.0 at the water edge). */
        public double shapeQ(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double rad = Math.sqrt((u / this.radius) * (u / this.radius)
                + (v / (this.radius * this.aspect)) * (v / (this.radius * this.aspect)));
            double shape = 1.0
                + 0.15 * noise.noise2(px * 0.095 + this.off1X, pz * 0.095 + this.off1Z)
                + 0.07 * noise.noise2(px * 0.22 + this.off2X, pz * 0.22 + this.off2Z);
            return rad * shape;
        }
    }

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
