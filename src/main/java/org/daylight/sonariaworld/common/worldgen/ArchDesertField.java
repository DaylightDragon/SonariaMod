package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure analytic world description for the first Sonaria desert biome ("Arch Desert").
 *
 * <p>The field is deterministic for a given world seed and is evaluated per block / per column, so neighbouring
 * chunks agree without any cross-chunk communication. It describes:
 * <ul>
 *     <li>smooth, low-frequency dunes and hills (no high-frequency surface noise);</li>
 *     <li>large natural sandstone arches / vaults built from swept tubes along curved quadratic Bezier spans,
 *     rooted in the terrain so every opening underneath is guaranteed to be large and walkable;</li>
 *     <li>small, closed oasis basins with a fixed local water table;</li>
 *     <li>a layered red / orange / pale sandstone-strata palette;</li>
 *     <li>bedrock and deep stone.</li>
 * </ul>
 *
 * <p>This class intentionally has no Minecraft dependencies so it can be unit-tested / previewed with plain Java.
 */
public final class ArchDesertField {
    public static final int MIN_Y = -64;
    public static final int GEN_DEPTH = 384;
    public static final int MAX_Y = MIN_Y + GEN_DEPTH - 1;
    public static final int SEA_LEVEL = 63;

    public static final int ARCH_CELL = 168;
    public static final int OASIS_CELL = 112;
    public static final double ARCH_CHANCE = 0.80;
    public static final double OASIS_CHANCE = 0.55;
    private static final int ARCH_FOOTPRINT_MARGIN = 68;
    private static final int OASIS_QUERY_MARGIN = 24;

    /** Dimensionless elliptical distance below which the oasis basin / shore alters terrain. */
    public static final double OASIS_INFLUENCE = 1.6;
    private static final double ROCK_SLOPE_THRESHOLD = 0.66;
    private static final int STRATA_MIN_Y = 28;
    /** Hard lower bound for the local tube radius after boundary waves; keeps every arch section solid and connected. */
    private static final double MIN_ROCK_RADIUS = 1.65;
    /** Fraction of the local tube radius that is always kept solid as a connective core against noise erosion. */
    private static final double CORE_RADIUS_FRACTION = 0.50;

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
    public static final int TERRACOTTA = 9;
    public static final int RED_TERRACOTTA = 10;
    public static final int ORANGE_TERRACOTTA = 11;
    public static final int BROWN_TERRACOTTA = 12;
    public static final int LIGHT_GRAY_TERRACOTTA = 13;
    public static final int WHITE_TERRACOTTA = 14;
    public static final int YELLOW_TERRACOTTA = 15;
    public static final int WATER = 16;
    public static final int CLAY = 17;
    public static final int MATERIAL_COUNT = 18;

    private static final int[] STRATA_MATERIALS = {
        RED_SANDSTONE,
        ORANGE_TERRACOTTA,
        SANDSTONE,
        WHITE_TERRACOTTA,
        RED_TERRACOTTA,
        SMOOTH_SANDSTONE,
        BROWN_TERRACOTTA,
        CUT_SANDSTONE,
        YELLOW_TERRACOTTA,
        SANDSTONE,
        RED_TERRACOTTA,
        LIGHT_GRAY_TERRACOTTA,
        TERRACOTTA
    };
    private static final int[] STRATA_THICKNESS = {5, 3, 4, 2, 5, 3, 3, 1, 2, 4, 3, 2, 3};
    private static final int[] STRATA_LOOKUP;
    private static final int STRATA_PERIOD;

    private static final long NOISE_SALT = 0x51A7C0DEL;
    private static final long OASIS_SALT = 0x0A515EEDL;
    private static final long ARCH_SALT = 0xA2C4E55L;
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
    }

    private final long seed;
    private final SeedNoise noise;

    public ArchDesertField(long seed) {
        this.seed = seed;
        this.noise = new SeedNoise(mix(seed, NOISE_SALT, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    // ---------------------------------------------------------------------------------------------
    // Noise and height field
    // ---------------------------------------------------------------------------------------------

    /** Smooth rolling dunes and hills. Continuous for all (x, z); range is roughly 50..90. */
    public double baseHeight(int x, int z) {
        return baseHeightCont(x, z);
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

    private int paleSandMaterial(int x, int z, double baseHeight) {
        double pale = 0.62 * noise.noise2(x * 0.0072 + 51.3, z * 0.0072 - 19.1)
            + 0.38 * clamp((baseHeight - 72.0) / 10.0, -1.0, 1.0)
            + 0.22 * noise.noise2(x * 0.021 - 13.0, z * 0.021 + 7.0);
        return pale > 0.22 ? SAND : RED_SAND;
    }

    /** Layered red / orange / pale sandstone bands with gentle, low-frequency undulation. */
    public int strataMaterial(int x, int y, int z) {
        double band = y
            + 3.4 * noise.noise2(x * 0.0105, z * 0.0105)
            + 1.0 * noise.noise2(x * 0.038 + 17.3, z * 0.038 - 5.1);
        int index = Math.floorMod((int) Math.floor(band), STRATA_PERIOD);
        return STRATA_LOOKUP[index];
    }

    // ---------------------------------------------------------------------------------------------
    // Oases
    // ---------------------------------------------------------------------------------------------

    /** Oasis sites whose outer shore footprint may intersect the given box. */
    public List<Oasis> oasesNear(int minX, int minZ, int maxX, int maxZ) {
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
        return out;
    }

    public Oasis oasisAt(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, OASIS_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > OASIS_CHANCE) {
            return null;
        }
        double centerX = cellX * OASIS_CELL + OASIS_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
        double centerZ = cellZ * OASIS_CELL + OASIS_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 24.0;
        double radius = 5.5 + rng.nextDouble() * 4.0;
        double aspect = 0.80 + rng.nextDouble() * 0.40;
        double angle = rng.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);

        // Lowest terrain point on the rim ring: guarantees the water table stays enclosed by at least one block.
        double minRim = Double.MAX_VALUE;
        double rimScale = radius * 1.45;
        for (int i = 0; i < 12; i++) {
            double theta = i * (Math.PI * 2.0 / 12.0);
            double u = Math.cos(theta) * rimScale;
            double v = Math.sin(theta) * rimScale * aspect;
            double px = centerX + u * cos - v * sin;
            double pz = centerZ + u * sin + v * cos;
            minRim = Math.min(minRim, baseHeightCont(px, pz));
        }
        int waterLevel = (int) Math.floor(minRim) - 1;
        double centerHeight = baseHeightCont(centerX, centerZ);
        double floorY = Math.min(waterLevel - 2.1, centerHeight - 0.4);
        return new Oasis(centerX, centerZ, radius, aspect, cos, sin, waterLevel, floorY);
    }

    private double baseHeightCont(double x, double z) {
        // Continuous height field used for per-block columns and sub-block site construction.
        double wx = x + 34.0 * fbm2(x * 0.0034 + 11.3, z * 0.0034 - 7.1, 2);
        double wz = z + 34.0 * fbm2(x * 0.0034 - 23.7, z * 0.0034 + 5.9, 2);
        double macro = fbm2(wx * 0.0042, wz * 0.0042, 3);
        double hills = fbm2(wx * 0.0105 + 41.7, wz * 0.0105 - 17.3, 2);
        double dune = noise.noise2(wx * 0.021 + 9.1, wz * 0.021 + 3.3);
        double ridge = 1.0 - Math.abs(dune);
        return 70.0 + 15.0 * macro + 4.2 * hills + 2.6 * (ridge - 0.55);
    }

    /** Finds the oasis whose centre is closest to the query point, searching at most maxCellRadius grid cells. */
    public Oasis nearestOasis(int x, int z, int maxCellRadius) {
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
            if (s < OASIS_INFLUENCE && s < activeS) {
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
        if (active != null) {
            int oasisWater = (int) Math.floor(active.waterLevel);
            if (topSolid < oasisWater) {
                waterLevel = oasisWater;
            }
        }

        // Exposure of strata on steep dune flanks; sampled from the smooth base height, never per-block noise.
        double gx = (baseHeight(x + 1, z) - baseHeight(x - 1, z)) * 0.5;
        double gz = (baseHeight(x, z + 1) - baseHeight(x, z - 1)) * 0.5;
        double slope = Math.sqrt(gx * gx + gz * gz);
        double rockBias = 0.10 * noise.noise2(x * 0.017 + 3.7, z * 0.017 - 8.2);
        boolean exposedRock = active == null && slope + rockBias > ROCK_SLOPE_THRESHOLD;

        int sandMaterial = paleSandMaterial(x, z, base);
        double capNoise = 0.5 + 0.5 * noise.noise2(x * 0.045 + 11.0, z * 0.045 - 4.0);
        int sandCapDepth = 2 + (int) Math.floor(capNoise * 2.4);
        return new ColumnPlan(base, height, topSolid, waterLevel, active, activeS, exposedRock, sandMaterial, sandCapDepth);
    }

    /** Material of a terrain column (ignores arches). Returns AIR above the terrain and WATER inside oasis pools. */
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
    public int materialAt(int x, int y, int z, List<Oasis> oases, List<Arc> arcs) {
        ColumnPlan plan = planColumn(x, z, oases);
        int material = terrainMaterial(plan, x, y, z);
        if (material == AIR && arcs != null) {
            for (int i = 0; i < arcs.size(); i++) {
                if (arcs.get(i).contains(x + 0.5, y + 0.5, z + 0.5)) {
                    return strataMaterial(x, y, z);
                }
            }
        }
        return material;
    }

    // ---------------------------------------------------------------------------------------------
    // Arches / vaults
    // ---------------------------------------------------------------------------------------------

    public ArchSite archSiteAt(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, ARCH_SALT, cellX, cellZ), 0xD1B54A32L, 0L, 0L));
        if (rng.nextDouble() > ARCH_CHANCE) {
            return null;
        }
        double centerX = cellX * ARCH_CELL + ARCH_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;
        double centerZ = cellZ * ARCH_CELL + ARCH_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 22.0;

        // Pick one of three silhouettes: classic bridge, tall slender window arch, or a wave / dragon-back bridge.
        double styleRoll = rng.nextDouble();
        ArchStyle style;
        double radius;
        double clearance;
        double halfSpan;
        double yWaveMax;
        double xzWaveMax;
        if (styleRoll < 0.42) {
            style = ArchStyle.BRIDGE;
            radius = 3.5 + rng.nextDouble() * 1.7;
            clearance = 15.0 + rng.nextDouble() * 11.0;
            halfSpan = 13.0 + rng.nextDouble() * 8.0;
            yWaveMax = 0.8 + rng.nextDouble() * 1.4;
            xzWaveMax = 1.0 + rng.nextDouble() * 2.5;
            halfSpan = Math.max(halfSpan, radius * 1.45 + 5.5);
        } else if (styleRoll < 0.68) {
            style = ArchStyle.TALL;
            radius = 3.1 + rng.nextDouble() * 1.4;
            clearance = 22.0 + rng.nextDouble() * 14.0;
            halfSpan = 10.5 + rng.nextDouble() * 4.5;
            yWaveMax = 0.8 + rng.nextDouble() * 1.6;
            xzWaveMax = 0.8 + rng.nextDouble() * 1.6;
            halfSpan = Math.max(halfSpan, radius * 1.35 + 6.5);
        } else {
            style = ArchStyle.WAVE;
            radius = 3.2 + rng.nextDouble() * 1.4;
            clearance = 14.5 + rng.nextDouble() * 4.0;
            halfSpan = 17.0 + rng.nextDouble() * 10.0;
            yWaveMax = 3.0 + rng.nextDouble() * 3.2;
            xzWaveMax = 2.5 + rng.nextDouble() * 3.5;
            halfSpan = Math.max(halfSpan, radius * 1.45 + 6.5);
        }

        double yaw = 0.48
            + 0.38 * noise.noise2(centerX * 0.0023 + 9.4, centerZ * 0.0023 - 3.1)
            + (rng.nextDouble() - 0.5) * 0.65;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * 0.16 * halfSpan;
        double warpPhase = rng.nextDouble() * 64.0;
        double asymmetry = (rng.nextDouble() - 0.5) * 0.34;

        // 58% single, 30% twin (two parallel spans), 12% gallery (three spans sharing the same rock field).
        double extraRoll = rng.nextDouble();
        int extraCount = extraRoll < 0.58 ? 0 : (extraRoll < 0.88 ? 1 : 2);

        List<Arc> arcs = new ArrayList<>(1 + extraCount);
        arcs.add(buildArcChecked(centerX, centerZ, yaw, halfSpan, radius, clearance, bend, warpPhase, asymmetry, yWaveMax, xzWaveMax, rng));
        if (extraCount > 0) {
            double dx = Math.cos(yaw);
            double dz = Math.sin(yaw);
            double nx = -dz;
            double nz = dx;
            double side0 = rng.nextBoolean() ? 1.0 : -1.0;
            for (int k = 0; k < extraCount; k++) {
                double side = k == 0 ? side0 : -side0;
                double radius2 = radius * (0.72 + rng.nextDouble() * 0.18);
                double clearance2;
                if (style == ArchStyle.TALL) {
                    clearance2 = Math.max(12.0, clearance * (0.62 + rng.nextDouble() * 0.28));
                } else if (style == ArchStyle.WAVE) {
                    clearance2 = Math.max(11.0, clearance * (0.78 + rng.nextDouble() * 0.25));
                } else {
                    clearance2 = Math.max(11.0, clearance * (0.68 + rng.nextDouble() * 0.25));
                }
                double halfSpan2 = Math.max(halfSpan * (0.62 + rng.nextDouble() * 0.20), radius2 * 1.35 + 6.0);
                double separation = (radius + radius2) * (1.40 + rng.nextDouble() * 0.25);
                double axisShift = (rng.nextDouble() - 0.5) * 0.24 * halfSpan;
                double yaw2 = yaw + (rng.nextDouble() - 0.5) * 0.14;
                double bend2 = (rng.nextDouble() * 2.0 - 1.0) * 0.12 * halfSpan2;
                double phase2 = rng.nextDouble() * 64.0;
                double asymmetry2 = (rng.nextDouble() - 0.5) * 0.30;
                double yWave2 = yWaveMax * (0.6 + rng.nextDouble() * 0.5);
                double xzWave2 = xzWaveMax * (0.6 + rng.nextDouble() * 0.5);
                double cx2 = centerX + nx * separation * side + dx * axisShift;
                double cz2 = centerZ + nz * separation * side + dz * axisShift;
                arcs.add(buildArcChecked(cx2, cz2, yaw2, halfSpan2, radius2, clearance2, bend2, phase2, asymmetry2, yWave2, xzWave2, rng));
            }
        }

        if (overlapsOasis(arcs)) {
            return null;
        }
        return new ArchSite(cellX, cellZ, style, centerX, centerZ, yaw, radius, clearance, halfSpan, bend, arcs);
    }

    private boolean overlapsOasis(List<Arc> arcs) {
        for (int a = 0; a < arcs.size(); a++) {
            Arc arc = arcs.get(a);
            List<Oasis> oases = oasesNear((int) Math.floor(arc.minX), (int) Math.floor(arc.minZ),
                (int) Math.ceil(arc.maxX), (int) Math.ceil(arc.maxZ));
            for (int i = 0; i < oases.size(); i++) {
                Oasis oasis = oases.get(i);
                double avoid = arc.maxRadius * 1.10 + oasis.avoidanceRadius() + 3.0;
                if (arc.minHorizontalDistanceSq(oasis.centerX, oasis.centerZ) < avoid * avoid) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Builds one swept rock span. The centreline is a quadratic Bezier from one buried foot to the other with
     * low-frequency sine waves layered on top:
     * <ul>
     *     <li>a vertical wave (plus a weaker second harmonic) lifts or lowers sections of the span, so one arch can
     *     have a high crest, saddles and humps instead of one symmetric dome;</li>
     *     <li>a horizontal wave bends the span out of plane;</li>
     *     <li>two radius waves modulate the tube thickness along its length, producing thin, eroded sections and
     *     thicker buttress knuckles while keeping a sane minimum thickness.</li>
     * </ul>
     */
    /**
     * Builds a span and validates that a comfortable walking gate (at least 9 blocks wide and 8 blocks tall) remains
     * open beneath its apex. If the wavy / leaning shape crowds that passage, the same arc is rebuilt with damped
     * waves so the silhouette suffers less, never the playable opening.
     */
    private Arc buildArcChecked(double centerX, double centerZ, double yaw, double halfSpan, double radius,
                                double clearance, double bend, double warpPhase, double asymmetry,
                                double yWaveMax, double xzWaveMax, SiteRandom rng) {
        double[] damps = {1.0, 0.65, 0.40, 0.25};
        Arc fallback = null;
        for (int attempt = 0; attempt < damps.length; attempt++) {
            double damp = damps[attempt];
            Arc arc = buildArc(centerX, centerZ, yaw, halfSpan, radius, clearance, bend, warpPhase, asymmetry,
                yWaveMax * damp, xzWaveMax * damp, damp, rng);
            fallback = arc;
            if (hasOpenPassage(arc)) {
                return arc;
            }
        }
        return fallback;
    }

    /** Checks a vertical gate perpendicular to the span beneath the apex: 9 wide x 8 tall must be free of arch rock. */
    private boolean hasOpenPassage(Arc arc) {
        int ground = (int) Math.floor(baseHeightCont(arc.apexX, arc.apexZ));
        double perpX = -arc.chordDirZ;
        double perpZ = arc.chordDirX;
        for (double d = -4.5; d <= 4.5; d += 1.5) {
            double px = arc.apexX + perpX * d;
            double pz = arc.apexZ + perpZ * d;
            for (int y = ground + 2; y <= ground + 8; y++) {
                if (arc.contains(px, y + 0.5, pz)) {
                    return false;
                }
            }
        }
        int firstSolid = -1;
        for (int y = ground + 9; y < ground + 90; y++) {
            if (arc.contains(arc.apexX, y + 0.5, arc.apexZ)) {
                firstSolid = y;
                break;
            }
        }
        if (firstSolid < 0) {
            return false;
        }
        // Under the apex column the first rock must sit above the gate, i.e. no stray belly of the arc dips into it.
        for (int y = ground + 2; y <= ground + 8; y++) {
            if (arc.contains(arc.apexX, y + 0.5, arc.apexZ)) {
                return false;
            }
        }
        return true;
    }

    private Arc buildArc(double centerX, double centerZ, double yaw, double halfSpan, double radius,
                         double clearance, double bend, double warpPhase, double asymmetry,
                         double yWaveMax, double xzWaveMax, double leanDamp, SiteRandom rng) {
        double yAmp = yWaveMax * (0.45 + 0.55 * rng.nextDouble());
        double yFreq = 1.0 + rng.nextDouble() * 1.8;
        double yPhase = rng.nextDouble() * Math.PI * 2.0;
        double y2Amp = yAmp * (0.25 + 0.25 * rng.nextDouble());
        double y2Freq = yFreq * (1.7 + rng.nextDouble() * 1.1);
        double y2Phase = rng.nextDouble() * Math.PI * 2.0;

        double xzAmp = xzWaveMax * (0.4 + 0.6 * rng.nextDouble());
        double xzFreq = 0.6 + rng.nextDouble() * 1.4;
        double xzPhase = rng.nextDouble() * Math.PI * 2.0;
        double axisAmp = xzWaveMax * 0.35 * (0.3 + 0.7 * rng.nextDouble());
        double axisFreq = 0.8 + rng.nextDouble() * 1.6;
        double axisPhase = rng.nextDouble() * Math.PI * 2.0;

        double rAmp1 = 0.12 + rng.nextDouble() * 0.18;
        double rFreq1 = 1.0 + rng.nextDouble() * 1.8;
        double rPhase1 = rng.nextDouble() * Math.PI * 2.0;
        double rAmp2 = 0.04 + rng.nextDouble() * 0.08;
        double rFreq2 = 2.2 + rng.nextDouble() * 2.2;
        double rPhase2 = rng.nextDouble() * Math.PI * 2.0;

        // A random lean shifts the upper part of the span sideways (arbitrary horizontal orientation).
        double leanX = (rng.nextDouble() * 2.0 - 1.0) * 0.20 * leanDamp;
        double leanZ = (rng.nextDouble() * 2.0 - 1.0) * 0.20 * leanDamp;

        double dx = Math.cos(yaw);
        double dz = Math.sin(yaw);
        double nx = -dz;
        double nz = dx;
        double p0x = centerX - dx * halfSpan;
        double p0z = centerZ - dz * halfSpan;
        double p2x = centerX + dx * halfSpan;
        double p2z = centerZ + dz * halfSpan;
        double p1x = centerX + nx * bend;
        double p1z = centerZ + nz * bend;

        double bury = 4.0 + 0.30 * radius;
        double foot0 = baseHeightCont(p0x, p0z) - bury;
        double foot2 = baseHeightCont(p2x, p2z) - bury;
        double footMid = 0.5 * (foot0 + foot2);
        double apexTarget = baseHeightCont(centerX, centerZ) + clearance + radius;
        double p1y = 2.0 * apexTarget - footMid;

        BoundaryWaves boundary = new BoundaryWaves(rng, radius);
        ErosionLayers erosion = new ErosionLayers(rng, radius);
        int count = 24;
        double[] xs = new double[count];
        double[] ys = new double[count];
        double[] zs = new double[count];
        double[] rs = new double[count];
        double twoPi = Math.PI * 2.0;
        for (int i = 0; i < count; i++) {
            double t = i / (double) (count - 1);
            double mt = 1.0 - t;
            double qx = mt * mt * p0x + 2.0 * mt * t * p1x + t * t * p2x;
            double qy = mt * mt * foot0 + 2.0 * mt * t * p1y + t * t * foot2;
            double qz = mt * mt * p0z + 2.0 * mt * t * p1z + t * t * p2z;
            double sine = Math.sin(Math.PI * t);
            double window = sine * Math.sqrt(sine); // zero at both feet, wide plateau in the middle

            double waveY = yAmp * Math.sin(twoPi * yFreq * t + yPhase)
                + y2Amp * Math.sin(twoPi * y2Freq * t + y2Phase);
            double waveXZ = xzAmp * Math.sin(twoPi * xzFreq * t + xzPhase);
            double waveAxis = axisAmp * Math.sin(twoPi * axisFreq * t + axisPhase);
            double relHeight = qy - footMid;
            xs[i] = qx + nx * window * waveXZ + dx * window * waveAxis + leanX * relHeight;
            ys[i] = qy + window * waveY;
            zs[i] = qz + nz * window * waveXZ + dz * window * waveAxis + leanZ * relHeight;

            double edge = 1.0 - 2.0 * t;
            double thickness = 1.0 + 0.20 * edge * edge + asymmetry * (-edge)
                + window * rAmp1 * Math.sin(twoPi * rFreq1 * t + rPhase1)
                + window * rAmp2 * Math.sin(twoPi * rFreq2 * t + rPhase2);
            rs[i] = radius * Math.max(0.66, thickness);
        }
        return new Arc(xs, ys, zs, rs, boundary, erosion, this.noise, warpPhase);
    }
    /** All arch arcs whose bounding boxes intersect the horizontal box. */
    public List<Arc> arcsNear(int minX, int minZ, int maxX, int maxZ) {
        int cellMinX = Math.floorDiv(minX - ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        int cellMaxX = Math.floorDiv(maxX + ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        int cellMinZ = Math.floorDiv(minZ - ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + ARCH_FOOTPRINT_MARGIN, ARCH_CELL);
        List<Arc> out = new ArrayList<>();
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                ArchSite site = archSiteAt(cx, cz);
                if (site == null) {
                    continue;
                }
                for (int i = 0; i < site.arcs.size(); i++) {
                    Arc arc = site.arcs.get(i);
                    if (arc.intersectsXZ(minX, minZ, maxX, maxZ)) {
                        out.add(arc);
                    }
                }
            }
        }
        return out;
    }

    /** Finds the arch site whose centre is closest to the query point, searching at most maxCellRadius grid cells. */
    public ArchSite nearestArchSite(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, ARCH_CELL);
        int baseCellZ = Math.floorDiv(z, ARCH_CELL);
        ArchSite best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int radius = 0; radius <= maxCellRadius; radius++) {
            for (int cx = baseCellX - radius; cx <= baseCellX + radius; cx++) {
                for (int cz = baseCellZ - radius; cz <= baseCellZ + radius; cz++) {
                    if (radius > 0 && Math.abs(cx - baseCellX) != radius && Math.abs(cz - baseCellZ) != radius) {
                        continue;
                    }
                    ArchSite site = archSiteAt(cx, cz);
                    if (site == null) {
                        continue;
                    }
                    double ddx = site.centerX - x;
                    double ddz = site.centerZ - z;
                    double distance = ddx * ddx + ddz * ddz;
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

    public enum ArchStyle {
        BRIDGE,
        TALL,
        WAVE
    }

    public record ArchSite(
        long cellX,
        long cellZ,
        ArchStyle style,
        double centerX,
        double centerZ,
        double yaw,
        double radius,
        double clearance,
        double halfSpan,
        double bend,
        List<Arc> arcs
    ) {
    }

    /** Small closed oasis basin. Distances are normalised elliptical radii (s = 1 at the nominal pond edge). */
    public static final class Oasis {
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        private final double cos;
        private final double sin;
        public final double waterLevel;
        public final double floorY;
        private final double outerRadius;

        Oasis(double centerX, double centerZ, double radius, double aspect, double cos, double sin,
              double waterLevel, double floorY) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.waterLevel = waterLevel;
            this.floorY = floorY;
            this.outerRadius = Math.max(radius, radius * aspect) * OASIS_INFLUENCE + 2.0;
        }

        public double distance(double blockX, double blockZ) {
            double dx = blockX + 0.5 - this.centerX;
            double dz = blockZ + 0.5 - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.radius;
            double b = v / (this.radius * this.aspect);
            return Math.sqrt(a * a + b * b);
        }

        public double adjustHeight(double base, double s) {
            if (s >= 1.0) {
                return base;
            }
            double t = smoothstep(0.38, 1.0, s);
            return this.floorY + (base - this.floorY) * t;
        }

        public double avoidanceRadius() {
            return Math.max(this.radius, this.radius * this.aspect) * 1.7 + 4.0;
        }

        boolean mayAffect(int minX, int minZ, int maxX, int maxZ) {
            double closestX = clamp(this.centerX, minX, maxX + 1.0);
            double closestZ = clamp(this.centerZ, minZ, maxZ + 1.0);
            double dx = closestX - this.centerX;
            double dz = closestZ - this.centerZ;
            return dx * dx + dz * dz <= this.outerRadius * this.outerRadius;
        }
    }

    /** A swept tube along a sampled quadratic Bezier curve. Solid where the distance to the polyline is within radius. */
    public static final class Arc {
        private final double[] xs;
        private final double[] ys;
        private final double[] zs;
        private final double[] radii;
        private final double[] segX;
        private final double[] segY;
        private final double[] segZ;
        private final double[] invLen2;
        private final BoundaryWaves boundary;
        private final ErosionLayers erosion;
        private final SeedNoise warp;
        private final double phase;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;
        public final double maxRadius;
        /** Horizontal chord direction (foot 0 towards foot N) and apex position, useful for diagnostics / previews. */
        public final double chordDirX;
        public final double chordDirZ;
        public final double apexX;
        public final double apexZ;
        public final double apexY;
        public final double footRadius;
        public final double apexRadius;

        Arc(double[] xs, double[] ys, double[] zs, double[] radii, BoundaryWaves boundary, ErosionLayers erosion,
            SeedNoise warp, double phase) {
            this.xs = xs;
            this.ys = ys;
            this.zs = zs;
            this.radii = radii;
            this.boundary = boundary;
            this.erosion = erosion;
            this.warp = warp;
            this.phase = phase;
            int n = xs.length;
            double cdx = xs[n - 1] - xs[0];
            double cdz = zs[n - 1] - zs[0];
            double cdLen = Math.sqrt(cdx * cdx + cdz * cdz);
            this.chordDirX = cdLen > 1.0E-9 ? cdx / cdLen : 1.0;
            this.chordDirZ = cdLen > 1.0E-9 ? cdz / cdLen : 0.0;
            int mid = n / 2;
            this.apexX = xs[mid];
            this.apexZ = zs[mid];
            this.apexY = ys[mid];
            this.apexRadius = radii[mid];
            this.footRadius = Math.max(radii[0], radii[n - 1]);
            this.segX = new double[n - 1];
            this.segY = new double[n - 1];
            this.segZ = new double[n - 1];
            this.invLen2 = new double[n - 1];
            double rMax = 0.0;
            for (int i = 0; i < n - 1; i++) {
                double sx = xs[i + 1] - xs[i];
                double sy = ys[i + 1] - ys[i];
                double sz = zs[i + 1] - zs[i];
                this.segX[i] = sx;
                this.segY[i] = sy;
                this.segZ[i] = sz;
                double len2 = sx * sx + sy * sy + sz * sz;
                this.invLen2[i] = len2 > 1.0E-9 ? 1.0 / len2 : 0.0;
            }
            double bx0 = Double.MAX_VALUE, bx1 = -Double.MAX_VALUE;
            double by0 = Double.MAX_VALUE, by1 = -Double.MAX_VALUE;
            double bz0 = Double.MAX_VALUE, bz1 = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                rMax = Math.max(rMax, radii[i]);
                bx0 = Math.min(bx0, xs[i]);
                bx1 = Math.max(bx1, xs[i]);
                by0 = Math.min(by0, ys[i]);
                by1 = Math.max(by1, ys[i]);
                bz0 = Math.min(bz0, zs[i]);
                bz1 = Math.max(bz1, zs[i]);
            }
            double outerAdd = boundary.maxAmp + erosion.maxGrow;
            double margin = rMax + outerAdd + 3.0; // + waves/growth + max warp displacement + block-centre slack
            this.maxRadius = rMax + outerAdd;
            this.minX = bx0 - margin;
            this.maxX = bx1 + margin;
            this.minY = by0 - margin;
            this.maxY = by1 + margin;
            this.minZ = bz0 - margin;
            this.maxZ = bz1 + margin;
        }

        public boolean intersectsXZ(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        public int sampleCount() {
            return this.xs.length;
        }

        public double sampleX(int index) {
            return this.xs[index];
        }

        public double sampleY(int index) {
            return this.ys[index];
        }

        public double sampleZ(int index) {
            return this.zs[index];
        }

        public double sampleRadius(int index) {
            return this.radii[index];
        }

        public boolean contains(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY || pz < this.minZ || pz > this.maxZ) {
                return false;
            }
            final double f = 1.0 / 30.0;
            double wx = px + 2.2 * this.warp.noise2(px * f + this.phase, pz * f + py * 0.035 + 7.3);
            double wz = pz + 2.2 * this.warp.noise2(px * f + 19.1, pz * f - this.phase + py * 0.035 + 3.7);
            double wy = py + 1.2 * this.warp.noise2(px * f * 1.7 + 31.7, pz * f * 1.7 + this.phase);
            double boundaryDelta = Double.NaN;
            double erosionDelta = Double.NaN;
            double maxAmp = this.boundary.maxAmp;
            double maxGrow = this.erosion.maxGrow;
            for (int i = 0; i < this.segX.length; i++) {
                double ddx = wx - this.xs[i];
                double ddy = wy - this.ys[i];
                double ddz = wz - this.zs[i];
                double t = (ddx * this.segX[i] + ddy * this.segY[i] + ddz * this.segZ[i]) * this.invLen2[i];
                if (t < 0.0) {
                    t = 0.0;
                } else if (t > 1.0) {
                    t = 1.0;
                }
                double ex = ddx - this.segX[i] * t;
                double ey = ddy - this.segY[i] * t;
                double ez = ddz - this.segZ[i] * t;
                double d2 = ex * ex + ey * ey + ez * ez;
                double r = this.radii[i] + (this.radii[i + 1] - this.radii[i]) * t;

                // Protected connective core: waves and noise erosion can never shrink a section below this radius.
                double core = Math.max(MIN_ROCK_RADIUS, r * CORE_RADIUS_FRACTION);
                if (d2 <= core * core) {
                    return true;
                }
                double outerLimit = r + maxAmp + maxGrow;
                if (d2 > outerLimit * outerLimit) {
                    continue;
                }
                if (Double.isNaN(boundaryDelta)) {
                    boundaryDelta = this.boundary.delta(px, py, pz);
                }
                // Positive boundary growth is capped relative to the local radius so nearby limbs never swell
                // together and close an opening; carving is naturally bounded by the protected core below.
                double body = Math.max(core, r + clamp(boundaryDelta, -0.58 * r, 0.42 * r));
                double possibleOuter = body + maxGrow;
                if (d2 > possibleOuter * possibleOuter) {
                    continue;
                }
                if (Double.isNaN(erosionDelta)) {
                    erosionDelta = Math.max(this.erosion.carve(this.warp, px, py, pz), -this.erosion.growCap);
                }
                double effective = Math.max(core, body - erosionDelta);
                if (d2 <= effective * effective) {
                    return true;
                }
            }
            return false;
        }

        double minHorizontalDistanceSq(double x, double z) {
            double best = Double.MAX_VALUE;
            for (int i = 0; i < this.xs.length - 1; i++) {
                double ax = this.xs[i];
                double az = this.zs[i];
                double bx = this.xs[i + 1] - ax;
                double bz = this.zs[i + 1] - az;
                double len2 = bx * bx + bz * bz;
                double t = len2 > 1.0E-9 ? ((x - ax) * bx + (z - az) * bz) / len2 : 0.0;
                if (t < 0.0) {
                    t = 0.0;
                } else if (t > 1.0) {
                    t = 1.0;
                }
                double dx = x - (ax + bx * t);
                double dz = z - (az + bz * t);
                best = Math.min(best, dx * dx + dz * dz);
            }
            return best;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Deterministic PRNG + Perlin noise
    // ---------------------------------------------------------------------------------------------

    /**
     * Directional sine waves that perturb the rock/air boundary of a tube. Three waves are aligned with the world
     * X / Y / Z axes and two more use arbitrary 3D orientations, so the same span gets rhythmic bulges and waists
     * from several directions instead of a perfect swept circle.
     */
    static final class BoundaryWaves {
        private final double[] dirX = new double[5];
        private final double[] dirY = new double[5];
        private final double[] dirZ = new double[5];
        private final double[] freq = new double[5];
        private final double[] phase = new double[5];
        private final double[] amp = new double[5];
        final double maxAmp;

        BoundaryWaves(SiteRandom rng, double radius) {
            // Slender arcs get proportionally gentler waviness so their openings stay readable.
            double waveScale = Math.max(0.70, Math.min(1.0, radius / 4.2));
            // X axis: long ripples running along X.
            this.set(0, 1.0, 0.0, 0.0, 11.0 + rng.nextDouble() * 16.0, waveScale * (0.35 + rng.nextDouble() * 0.55), rng);
            // Z axis: long ripples running along Z.
            this.set(1, 0.0, 0.0, 1.0, 11.0 + rng.nextDouble() * 16.0, waveScale * (0.35 + rng.nextDouble() * 0.55), rng);
            // Y axis: tighter horizontal erosion bands.
            this.set(2, 0.0, 1.0, 0.0, 7.0 + rng.nextDouble() * 10.0, waveScale * (0.30 + rng.nextDouble() * 0.40), rng);
            // Two arbitrary oblique plane orientations (random azimuth + elevation).
            for (int i = 3; i < 5; i++) {
                double azimuth = rng.nextDouble() * Math.PI * 2.0;
                double elevation = (rng.nextDouble() * 2.0 - 1.0) * 0.95;
                double cosEl = Math.cos(elevation);
                double dx = cosEl * Math.cos(azimuth);
                double dy = Math.sin(elevation);
                double dz = cosEl * Math.sin(azimuth);
                this.set(i, dx, dy, dz, 8.0 + rng.nextDouble() * 14.0, waveScale * (0.45 + rng.nextDouble() * 0.75), rng);
            }
            double total = 0.0;
            for (double a : this.amp) {
                total += a;
            }
            this.maxAmp = total;
        }

        private void set(int index, double dx, double dy, double dz, double wavelength, double amplitude, SiteRandom rng) {
            this.dirX[index] = dx;
            this.dirY[index] = dy;
            this.dirZ[index] = dz;
            this.freq[index] = Math.PI * 2.0 / wavelength;
            this.amp[index] = amplitude;
            this.phase[index] = rng.nextDouble() * Math.PI * 2.0;
        }

        double delta(double x, double y, double z) {
            double sum = 0.0;
            for (int i = 0; i < 5; i++) {
                sum += this.amp[i] * Math.sin(this.freq[i] * (this.dirX[i] * x + this.dirY[i] * y + this.dirZ[i] * z) + this.phase[i]);
            }
            return sum;
        }
    }

    /**
     * Hierarchical noise erosion applied to the solid tube volume, conceptually:
     * <ol>
     *     <li>start from a fully solid span (the swept tube);</li>
     *     <li>carve / add large 3D noise cavities (wavelength ~18-32 blocks);</li>
     *     <li>on the remainder carve / add medium noise scallops (wavelength ~7-12 blocks);</li>
     *     <li>finally add fine surface relief (wavelength ~3-4.5 blocks).</li>
     * </ol>
     * Positive values remove rock, negative values add it. The outer shell only is affected; the core radius in
     * {@link Arc#contains} stays solid, so the span can never be noise-punched into pieces or tiny speckled holes.
     */
    static final class ErosionLayers {
        final double largeAmp;
        final double midAmp;
        final double smallAmp;
        final double bias;
        final double largeFreq;
        final double midFreq;
        final double smallFreq;
        final double offX;
        final double offY;
        final double offZ;
        final double maxGrow;
        final double maxCarve;
        /** Cap on noise-driven radius growth (carving is allowed to go much deeper). */
        final double growCap;

        ErosionLayers(SiteRandom rng, double radius) {
            this.largeAmp = radius * (0.42 + rng.nextDouble() * 0.22);
            this.midAmp = radius * (0.20 + rng.nextDouble() * 0.12);
            this.smallAmp = radius * (0.07 + rng.nextDouble() * 0.05);
            this.bias = this.largeAmp * 0.22; // slightly biased towards carving, keeping rock/air ratio low
            double largeWave = 18.0 + rng.nextDouble() * 14.0;
            double midWave = 7.0 + rng.nextDouble() * 5.0;
            double smallWave = 2.8 + rng.nextDouble() * 1.7;
            this.largeFreq = 1.0 / largeWave;
            this.midFreq = 1.0 / midWave;
            this.smallFreq = 1.0 / smallWave;
            this.offX = rng.nextDouble() * 200.0 - 100.0;
            this.offY = rng.nextDouble() * 200.0 - 100.0;
            this.offZ = rng.nextDouble() * 200.0 - 100.0;
            double sum = this.largeAmp + this.midAmp + this.smallAmp;
            this.maxCarve = sum + this.bias;
            this.growCap = radius * 0.32;
            this.maxGrow = this.growCap;
        }

        double carve(SeedNoise noise, double x, double y, double z) {
            double large = clamp(noise.noise3(
                (x + this.offX) * this.largeFreq,
                (y + this.offY) * this.largeFreq,
                (z + this.offZ) * this.largeFreq), -1.0, 1.0);
            double mid = clamp(noise.noise3(
                (x + this.offX * 0.37 + 31.7) * this.midFreq,
                (y + this.offY * 0.61 + 17.3) * this.midFreq,
                (z + this.offZ * 0.43 + 5.9) * this.midFreq), -1.0, 1.0);
            double small = clamp(noise.noise3(
                (x + this.offX * 0.19 + 11.1) * this.smallFreq,
                (y + this.offY * 0.29 + 7.7) * this.smallFreq,
                (z + this.offZ * 0.23 + 3.3) * this.smallFreq), -1.0, 1.0);
            return this.largeAmp * large + this.midAmp * mid + this.smallAmp * small + this.bias;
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

        boolean nextBoolean() {
            return (nextLong() & 1L) != 0L;
        }
    }

    static final class SeedNoise {
        private static final double[] GRAD_X = {1.0, -1.0, 0.0, 0.0, 0.70710678, -0.70710678, 0.70710678, -0.70710678};
        private static final double[] GRAD_Y = {0.0, 0.0, 1.0, -1.0, 0.70710678, 0.70710678, -0.70710678, -0.70710678};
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

        private static final int[] GRAD3 = {
            1, 1, 0, -1, 1, 0, 1, -1, 0, -1, -1, 0,
            1, 0, 1, -1, 0, 1, 1, 0, -1, -1, 0, -1,
            0, 1, 1, 0, -1, 1, 0, 1, -1, 0, -1, -1
        };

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
