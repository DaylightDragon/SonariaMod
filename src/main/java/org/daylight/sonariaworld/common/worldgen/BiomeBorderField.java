package org.daylight.sonariaworld.common.worldgen;

/**
 * Vanilla-like climate-space biome layout and border metric for the combined all-biomes world.
 *
 * <p>Seven octaves of climate noise (broad 680/230-block waves, a 64-block ragged-edge wave and 34/17/8/4-block
 * jagged-border waves) form a continuous 2D climate point at every world column. Mod biomes are assigned deterministic centres around a circle in climate
 * space (one per loaded mod biome, so future biomes automatically participate) and each column picks the nearest
 * centre, similar to vanilla multi-noise biome placement. This yields irregular natural contours with no grid cells
 * and no chunk alignment. The nearest-vs-second-nearest boundary margin and the analytic climate gradient give an
 * approximate real-space distance to the nearest biome border, used for terrain blending and feature corridors.</p>
 */
public final class BiomeBorderField {
    /** Conservative safety factor converting approximate real border distance to a cleared corridor threshold. */
    public static final double WARP_DISTANCE_SAFETY = 1.25;
    private static final double FREQ1 = 1.0 / 680.0;
    private static final double FREQ2 = 1.0 / 230.0;
    private static final double FREQ3 = 1.0 / 64.0;
    private static final double FREQ4 = 1.0 / 34.0;
    private static final double FREQ5 = 1.0 / 17.0;
    private static final double FREQ6 = 1.0 / 8.0;
    private static final double FREQ7 = 1.0 / 4.0;
    private static final double FREQ8 = 1.0 / 2.2;
    private static final double FREQ9 = 1.0 / 1.3;
    private static final double WEIGHT1 = 0.5962176;
    private static final double WEIGHT2 = 0.2318624;
    private static final double WEIGHT3 = 0.11292;
    private static final double WEIGHT4 = 0.028;
    private static final double WEIGHT5 = 0.030;
    private static final double WEIGHT6 = 0.024;
    private static final double WEIGHT7 = 0.018;
    private static final double WEIGHT8 = 0.010;
    private static final double WEIGHT9 = 0.004;
    private static final double CENTER_RADIUS = 0.58;
    private static final double VOLCANO_CENTER_RADIUS = 0.66;
    /** The Floating Islands ocean biome gets a larger share (closer to the climate-space origin). */
    private static final double FLOATING_CENTER_RADIUS = 0.42;
    /** Ocean coast transition width in real blocks, measured from the smooth Voronoi border via climate gradient. */
    private static final double OCEAN_COAST_WIDTH = 110.0;
    private static final double CENTER_ROTATION = 0.65;

    private static volatile int biomeCount = 1;
    private static volatile int redwoodsIndex = -1;
    private static volatile int tundraIndex = -1;
    private static volatile int swampIndex = -1;
    private static volatile int volcanoIndex = -1;
    private static volatile int layeredIndex = -1;
    private static volatile int plainsIndex = -1;
    private static volatile int mountainsIndex = -1;
    private static volatile int floatingIslandsIndex = -1;

    private static final ThreadLocal<double[]> CLIMATE_GRAD_BUF = ThreadLocal.withInitial(() -> new double[36]);
    private static final ThreadLocal<double[]> CLIMATE_SMOOTH_BUF = ThreadLocal.withInitial(() -> new double[20]);

    private BiomeBorderField() {
    }

    public static void setBiomeCount(int count) {
        biomeCount = Math.max(1, count);
    }

    public static int biomeCount() {
        return biomeCount;
    }

    /** Index of the Redwoods biome in the sorted dynamic mod-biome list (-1 if it is not loaded). */
    public static void setRedwoodsIndex(int index) {
        redwoodsIndex = index;
    }

    public static int redwoodsIndex() {
        return redwoodsIndex;
    }

    public static void setTundraIndex(int index) {
        tundraIndex = index;
    }

    public static int tundraIndex() {
        return tundraIndex;
    }

    public static void setSwampIndex(int index) {
        swampIndex = index;
    }

    public static int swampIndex() {
        return swampIndex;
    }

    public static void setVolcanoIndex(int index) {
        volcanoIndex = index;
    }

    public static int volcanoIndex() {
        return volcanoIndex;
    }

    /** Index of the Layered Plateau Desert biome in the sorted dynamic mod-biome list (-1 if not loaded). */
    public static void setLayeredIndex(int index) {
        layeredIndex = index;
    }

    public static int layeredIndex() {
        return layeredIndex;
    }

    /** Index of the Plains biome in the sorted dynamic mod-biome list (-1 if not loaded). */
    public static void setPlainsIndex(int index) {
        plainsIndex = index;
    }

    public static int plainsIndex() {
        return plainsIndex;
    }

    /** Index of the Mountains biome in the sorted dynamic mod-biome list (-1 if not loaded). */
    public static void setMountainsIndex(int index) {
        mountainsIndex = index;
    }

    public static int mountainsIndex() {
        return mountainsIndex;
    }

    /** Index of the Floating Islands (ocean) biome in the sorted dynamic mod-biome list (-1 if not loaded). */
    public static void setFloatingIslandsIndex(int index) {
        floatingIslandsIndex = index;
    }

    public static int floatingIslandsIndex() {
        return floatingIslandsIndex;
    }

    /**
     * Smooth 0..1 combined terrain blend weights in one low-frequency climate evaluation:
     * {@code out[0] = Redwoods weight}, {@code out[1] = Tundra weight}, {@code out[2] = Swamp weight},
     * {@code out[3] = Volcano weight}, {@code out[4] = Plains weight (only when the array has length >= 5)},
     * {@code out[5] = Mountains weight (length >= 6)}, {@code out[6] = Floating Islands ocean weight (length >= 7)}.
     * At most one is nonzero (the low-frequency biome must be that biome and the point must be at least flatMargin
     * inside its smooth border); all are 0 near any smooth border (shared Arch desert base floor).
     */
    public static void lowSpecialWeights(double x, double z, double flatMargin, double blendMargin, double[] out) {
        out[0] = 0.0;
        out[1] = 0.0;
        if (out.length > 2) {
            out[2] = 0.0;
        }
        if (out.length > 3) {
            out[3] = 0.0;
        }
        if (out.length > 4) {
            out[4] = 0.0;
        }
        if (out.length > 5) {
            out[5] = 0.0;
        }
        if (out.length > 6) {
            out[6] = 0.0;
        }
        int count = biomeCount;
        if (count <= 1) {
            return;
        }
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d2 = d1;
                second = first;
                d1 = d;
                first = i;
            } else if (d < d2) {
                d2 = d;
                second = i;
            }
        }
        if (second < 0) {
            return;
        }
        int group = first == redwoodsIndex && redwoodsIndex >= 0 ? 0
            : (first == tundraIndex && tundraIndex >= 0 ? 1
                : (first == swampIndex && swampIndex >= 0 && out.length > 2 ? 2
                    : (first == volcanoIndex && volcanoIndex >= 0 && out.length > 3 ? 3
                        : (first == plainsIndex && plainsIndex >= 0 && out.length > 4 ? 4
                            : (first == mountainsIndex && mountainsIndex >= 0 && out.length > 5 ? 5
                                : (first == floatingIslandsIndex && floatingIslandsIndex >= 0 && out.length > 6
                                    ? 6 : -1))))));
        if (group < 0) {
            return;
        }
        double vx = centerX(first, count) - centerX(second, count);
        double vz = centerZ(first, count) - centerZ(second, count);
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 1.0e-9) {
            return;
        }
        double gap = Math.max(0.0, d2 - d1);
        if (group == 6) {
            // Ocean coast is measured in real blocks (continuous gap / gradient of the linear bisector gap) over the
            // low-frequency climate field. This avoids both Voronoi-corner jumps and climate-gradient-dependent pinch
            // points, giving one uniform gentle beach/coast profile all around the ocean biome.
            double c1x = centerX(first, count);
            double c1z = centerZ(first, count);
            double c2x = centerX(second, count);
            double c2z = centerZ(second, count);
            double dist1 = Math.sqrt(d1);
            double dist2 = Math.sqrt(d2);
            double gapDist = Math.max(0.0, dist2 - dist1);
            double v1x = a - c1x;
            double v1z = b - c1z;
            double v2x = a - c2x;
            double v2z = b - c2z;
            double inv1 = 1.0 / Math.max(1.0e-9, dist1);
            double inv2 = 1.0 / Math.max(1.0e-9, dist2);
            double gradX = (v2x * g[2] + v2z * g[4]) * inv2 - (v1x * g[2] + v1z * g[4]) * inv1;
            double gradZ = (v2x * g[3] + v2z * g[5]) * inv2 - (v1x * g[3] + v1z * g[5]) * inv1;
            double gradMag = Math.sqrt(gradX * gradX + gradZ * gradZ);
            double distBlocks = gradMag > 1.0e-9 ? gapDist / gradMag : OCEAN_COAST_WIDTH * 2.0;
            if (distBlocks <= 0.0) {
                return;
            }
            if (distBlocks >= OCEAN_COAST_WIDTH) {
                out[6] = 1.0;
                return;
            }
            double ot = distBlocks / OCEAN_COAST_WIDTH;
            double os = ot * ot * (3.0 - 2.0 * ot);
            // Mild boost pushes the shoreline a little inward while keeping the beach ramp gentle.
            out[6] = 1.0 - (1.0 - os) * (1.0 - os);
            return;
        }
        // Continuous margin: squared bisector gap normalized by a layout constant instead of the local 2*len, which
        // jumps when the second-nearest biome changes at a Voronoi corner and used to cause terrain cliff bands.
        double margin = gap / standardGapNorm(count);
        if (margin <= flatMargin) {
            return;
        }
        if (margin >= flatMargin + blendMargin) {
            out[group] = 1.0;
            return;
        }
        double t = (margin - flatMargin) / blendMargin;
        out[group] = t * t * (3.0 - 2.0 * t);
    }

    /**
     * Smooth 0..1 terrain blend weight: 0 outside/near the low-frequency Redwoods region, smoothly rising to 1 deep
     * inside it. Used by both desert and forest height samplers so combined-world terrain is one continuous global
     * height field regardless of which chunk delegate generates a column (no cliffs at jagged biome borders).
     */
    public static double lowRedwoodsWeight(double x, double z, double flatMargin, double blendMargin) {
        int count = biomeCount;
        int red = redwoodsIndex;
        if (count <= 1 || red < 0 || red >= count) {
            return 0.0;
        }
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d2 = d1;
                second = first;
                d1 = d;
                first = i;
            } else if (d < d2) {
                d2 = d;
                second = i;
            }
        }
        if (first != red || second < 0) {
            return 0.0;
        }
        double vx = centerX(first, count) - centerX(second, count);
        double vz = centerZ(first, count) - centerZ(second, count);
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 1.0e-9) {
            return 0.0;
        }
        double margin = Math.max(0.0, (d2 - d1) / (2.0 * len));
        if (margin <= flatMargin) {
            return 0.0;
        }
        if (margin >= flatMargin + blendMargin) {
            return 1.0;
        }
        double t = (margin - flatMargin) / blendMargin;
        return t * t * (3.0 - 2.0 * t);
    }

    /** Climate-space centre radius; closer to the origin gives the biome a larger Voronoi share. */
    private static double centerRadius(int index) {
        if (index == floatingIslandsIndex && floatingIslandsIndex >= 0) {
            return FLOATING_CENTER_RADIUS;
        }
        return index == volcanoIndex && volcanoIndex >= 0 ? VOLCANO_CENTER_RADIUS : CENTER_RADIUS;
    }

    /**
     * Optional custom ring slot (angular order) for the 9-biome layout. Reordering slots controls which biomes are
     * Voronoi neighbours: arch - volcano - layered - plains - redwoods - swamp - tundra - mountains - floating
     * islands - arch. That puts the floating-islands ocean next to Mountains (and Arch Desert) instead of between
     * Volcano and Layered Plateau. Other biome counts fall back to sorted index order.
     */
    private static int ringSlot(int index, int count) {
        if (count == 9 && redwoodsIndex >= 0 && tundraIndex >= 0 && swampIndex >= 0 && volcanoIndex >= 0
            && layeredIndex >= 0 && plainsIndex >= 0 && mountainsIndex >= 0 && floatingIslandsIndex >= 0) {
            if (index == volcanoIndex) return 1;
            if (index == layeredIndex) return 2;
            if (index == plainsIndex) return 3;
            if (index == redwoodsIndex) return 4;
            if (index == swampIndex) return 5;
            if (index == tundraIndex) return 6;
            if (index == mountainsIndex) return 7;
            if (index == floatingIslandsIndex) return 8;
            return 0; // arch desert / remaining fallback
        }
        return index;
    }

    /** Climate-space centre of the biome with the given sorted mod-biome index. */
    private static double centerX(int index, int count) {
        if (count <= 1) {
            return 0.0;
        }
        return centerRadius(index) * Math.cos(CENTER_ROTATION + ringSlot(index, count) * (Math.PI * 2.0 / count));
    }

    private static double centerZ(int index, int count) {
        if (count <= 1) {
            return 0.0;
        }
        return centerRadius(index) * Math.sin(CENTER_ROTATION + ringSlot(index, count) * (Math.PI * 2.0 / count));
    }

    /** Typical 2*centre-distance normalisation so margins stay continuous across Voronoi corner second-neighbour swaps. */
    private static double standardGapNorm(int count) {
        return 4.0 * CENTER_RADIUS * Math.sin(Math.PI / Math.max(2, count));
    }

    /**
     * Gap between the nearest and second-nearest low-frequency climate biome centres at (x,z). Unlike
     * {@code (d2-d1)/(2*len)} this value is continuous everywhere (including Voronoi corners where the second-nearest
     * biome identity changes), so it is used for all smooth terrain blend weights and proximity probes.
     */
    public static double lowGap(double x, double z) {
        int count = biomeCount;
        if (count <= 1) {
            return 1.0;
        }
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d2 = d1;
                d1 = d;
            } else if (d < d2) {
                d2 = d;
            }
        }
        if (d2 == Double.MAX_VALUE) {
            return 1.0;
        }
        return Math.max(0.0, d2 - d1);
    }

    private static double climateA(double x, double z) {
        return WEIGHT1 * valueNoise(x * FREQ1 + 17.3, z * FREQ1 - 8.4)
            + WEIGHT2 * valueNoise(x * FREQ2 - 4.1, z * FREQ2 + 12.7)
            + WEIGHT3 * valueNoise(x * FREQ3 + 3.1, z * FREQ3 - 5.7)
            + WEIGHT4 * valueNoise(x * FREQ4 + 7.9, z * FREQ4 - 2.6)
            + WEIGHT5 * valueNoise(x * FREQ5 + 11.07, z * FREQ5 - 4.33)
            + WEIGHT6 * valueNoise(x * FREQ6 + 14.24, z * FREQ6 - 6.06)
            + WEIGHT7 * valueNoise(x * FREQ7 + 17.41, z * FREQ7 - 7.79)
            + WEIGHT8 * valueNoise(x * FREQ8 + 21.37, z * FREQ8 - 9.11)
            + WEIGHT9 * valueNoise(x * FREQ9 + 24.83, z * FREQ9 - 10.47);
    }

    private static double climateB(double x, double z) {
        return WEIGHT1 * valueNoise(x * FREQ1 - 31.7, z * FREQ1 + 21.3)
            + WEIGHT2 * valueNoise(x * FREQ2 + 9.6, z * FREQ2 - 3.2)
            + WEIGHT3 * valueNoise(x * FREQ3 - 14.2, z * FREQ3 + 8.9)
            + WEIGHT4 * valueNoise(x * FREQ4 - 11.3, z * FREQ4 + 5.5)
            + WEIGHT5 * valueNoise(x * FREQ5 - 13.71, z * FREQ5 + 6.79)
            + WEIGHT6 * valueNoise(x * FREQ6 - 16.12, z * FREQ6 + 8.08)
            + WEIGHT7 * valueNoise(x * FREQ7 - 18.53, z * FREQ7 + 9.37)
            + WEIGHT8 * valueNoise(x * FREQ8 - 22.91, z * FREQ8 + 11.63)
            + WEIGHT9 * valueNoise(x * FREQ9 - 26.17, z * FREQ9 + 12.89);
    }

    /** Writes [a, b, da/dx, da/dz, db/dx, db/dz] into {@code out}. */
    private static void climateWithGradient(double x, double z, double[] out) {
        double a1 = valueNoiseD(x * FREQ1 + 17.3, z * FREQ1 - 8.4, out, 0);
        double a2 = valueNoiseD(x * FREQ2 - 4.1, z * FREQ2 + 12.7, out, 2);
        double a3 = valueNoiseD(x * FREQ3 + 3.1, z * FREQ3 - 5.7, out, 8);
        double a4 = valueNoiseD(x * FREQ4 + 7.9, z * FREQ4 - 2.6, out, 12);
        double a5 = valueNoiseD(x * FREQ5 + 11.07, z * FREQ5 - 4.33, out, 16);
        double a6 = valueNoiseD(x * FREQ6 + 14.24, z * FREQ6 - 6.06, out, 20);
        double a7 = valueNoiseD(x * FREQ7 + 17.41, z * FREQ7 - 7.79, out, 24);
        double a8 = valueNoiseD(x * FREQ8 + 21.37, z * FREQ8 - 9.11, out, 28);
        double a9 = valueNoiseD(x * FREQ9 + 24.83, z * FREQ9 - 10.47, out, 32);
        double b1 = valueNoiseD(x * FREQ1 - 31.7, z * FREQ1 + 21.3, out, 4);
        double b2 = valueNoiseD(x * FREQ2 + 9.6, z * FREQ2 - 3.2, out, 6);
        double b3 = valueNoiseD(x * FREQ3 - 14.2, z * FREQ3 + 8.9, out, 10);
        double b4 = valueNoiseD(x * FREQ4 - 11.3, z * FREQ4 + 5.5, out, 14);
        double b5 = valueNoiseD(x * FREQ5 - 13.71, z * FREQ5 + 6.79, out, 18);
        double b6 = valueNoiseD(x * FREQ6 - 16.12, z * FREQ6 + 8.08, out, 22);
        double b7 = valueNoiseD(x * FREQ7 - 18.53, z * FREQ7 + 9.37, out, 26);
        double b8 = valueNoiseD(x * FREQ8 - 22.91, z * FREQ8 + 11.63, out, 30);
        double b9 = valueNoiseD(x * FREQ9 - 26.17, z * FREQ9 + 12.89, out, 34);
        double a = WEIGHT1 * a1 + WEIGHT2 * a2 + WEIGHT3 * a3 + WEIGHT4 * a4 + WEIGHT5 * a5 + WEIGHT6 * a6
            + WEIGHT7 * a7 + WEIGHT8 * a8 + WEIGHT9 * a9;
        double b = WEIGHT1 * b1 + WEIGHT2 * b2 + WEIGHT3 * b3 + WEIGHT4 * b4 + WEIGHT5 * b5 + WEIGHT6 * b6
            + WEIGHT7 * b7 + WEIGHT8 * b8 + WEIGHT9 * b9;
        double adxLow = WEIGHT1 * FREQ1 * out[0] + WEIGHT2 * FREQ2 * out[2] + WEIGHT3 * FREQ3 * out[8];
        double adzLow = WEIGHT1 * FREQ1 * out[1] + WEIGHT2 * FREQ2 * out[3] + WEIGHT3 * FREQ3 * out[9];
        double bdxLow = WEIGHT1 * FREQ1 * out[4] + WEIGHT2 * FREQ2 * out[6] + WEIGHT3 * FREQ3 * out[10];
        double bdzLow = WEIGHT1 * FREQ1 * out[5] + WEIGHT2 * FREQ2 * out[7] + WEIGHT3 * FREQ3 * out[11];
        double adx = adxLow + WEIGHT4 * FREQ4 * out[12] + WEIGHT5 * FREQ5 * out[16] + WEIGHT6 * FREQ6 * out[20]
            + WEIGHT7 * FREQ7 * out[24] + WEIGHT8 * FREQ8 * out[28] + WEIGHT9 * FREQ9 * out[32];
        double adz = adzLow + WEIGHT4 * FREQ4 * out[13] + WEIGHT5 * FREQ5 * out[17] + WEIGHT6 * FREQ6 * out[21]
            + WEIGHT7 * FREQ7 * out[25] + WEIGHT8 * FREQ8 * out[29] + WEIGHT9 * FREQ9 * out[33];
        double bdx = bdxLow + WEIGHT4 * FREQ4 * out[14] + WEIGHT5 * FREQ5 * out[18] + WEIGHT6 * FREQ6 * out[22]
            + WEIGHT7 * FREQ7 * out[26] + WEIGHT8 * FREQ8 * out[30] + WEIGHT9 * FREQ9 * out[34];
        double bdz = bdzLow + WEIGHT4 * FREQ4 * out[15] + WEIGHT5 * FREQ5 * out[19] + WEIGHT6 * FREQ6 * out[23]
            + WEIGHT7 * FREQ7 * out[27] + WEIGHT8 * FREQ8 * out[31] + WEIGHT9 * FREQ9 * out[35];
        out[0] = a;
        out[1] = b;
        out[2] = adx;
        out[3] = adz;
        out[4] = bdx;
        out[5] = bdz;
        out[6] = adxLow;
        out[7] = adzLow;
        out[8] = bdxLow;
        out[9] = bdzLow;
    }
    /** Index of the nearest biome centre in climate space. */
    public static int biomeIndexAt(double x, double z, int regionBlocks, int count) {
        if (count <= 1) {
            return 0;
        }
        double a = climateA(x, z);
        double b = climateB(x, z);
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** Low-frequency (680/230/64/34-block) climate point + gradient used for smooth terrain height blending. */
    private static void climateLowWithGradient(double x, double z, double[] out) {
        double a1 = valueNoiseD(x * FREQ1 + 17.3, z * FREQ1 - 8.4, out, 0);
        double a2 = valueNoiseD(x * FREQ2 - 4.1, z * FREQ2 + 12.7, out, 2);
        double b1 = valueNoiseD(x * FREQ1 - 31.7, z * FREQ1 + 21.3, out, 4);
        double b2 = valueNoiseD(x * FREQ2 + 9.6, z * FREQ2 - 3.2, out, 6);
        double a3 = valueNoiseD(x * FREQ3 + 3.1, z * FREQ3 - 5.7, out, 8);
        double b3 = valueNoiseD(x * FREQ3 - 14.2, z * FREQ3 + 8.9, out, 10);
        double a4 = valueNoiseD(x * FREQ4 + 7.9, z * FREQ4 - 2.6, out, 12);
        double b4 = valueNoiseD(x * FREQ4 - 11.3, z * FREQ4 + 5.5, out, 14);
        double a = WEIGHT1 * a1 + WEIGHT2 * a2 + WEIGHT3 * a3 + WEIGHT4 * a4;
        double b = WEIGHT1 * b1 + WEIGHT2 * b2 + WEIGHT3 * b3 + WEIGHT4 * b4;
        double adxLow = WEIGHT1 * FREQ1 * out[0] + WEIGHT2 * FREQ2 * out[2] + WEIGHT3 * FREQ3 * out[8];
        double adzLow = WEIGHT1 * FREQ1 * out[1] + WEIGHT2 * FREQ2 * out[3] + WEIGHT3 * FREQ3 * out[9];
        double bdxLow = WEIGHT1 * FREQ1 * out[4] + WEIGHT2 * FREQ2 * out[6] + WEIGHT3 * FREQ3 * out[10];
        double bdzLow = WEIGHT1 * FREQ1 * out[5] + WEIGHT2 * FREQ2 * out[7] + WEIGHT3 * FREQ3 * out[11];
        out[0] = a;
        out[1] = b;
        out[2] = adxLow + WEIGHT4 * FREQ4 * out[12];
        out[3] = adzLow + WEIGHT4 * FREQ4 * out[13];
        out[4] = bdxLow + WEIGHT4 * FREQ4 * out[14];
        out[5] = bdzLow + WEIGHT4 * FREQ4 * out[15];
        out[6] = adxLow;
        out[7] = adzLow;
        out[8] = bdxLow;
        out[9] = bdzLow;
    }

    /**
     * Unsigned low-frequency climate-space margin to the nearest Voronoi border (0 on the smooth border, grows
     * smoothly inside). Terrain height blending uses this directly instead of dividing by a noisy local gradient.
     */
    public static double lowBorderMargin(double x, double z) {
        int count = biomeCount;
        if (count <= 1) {
            return 1.0;
        }
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d2 = d1;
                second = first;
                d1 = d;
                first = i;
            } else if (d < d2) {
                d2 = d;
                second = i;
            }
        }
        if (second < 0) {
            return 1.0;
        }
        double vx = centerX(first, count) - centerX(second, count);
        double vz = centerZ(first, count) - centerZ(second, count);
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 1.0e-9) {
            return 1.0;
        }
        return Math.max(0.0, (d2 - d1) / (2.0 * len));
    }

    /** Index of the nearest biome centre using only the low-frequency climate (no 8/4-block jitter). */
    public static int lowBiomeIndexAt(double x, double z, int regionBlocks, int count) {
        if (count <= 1) {
            return 0;
        }
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * Smooth approximate real-space distance to the border of the low-frequency climate contour (no fine 17/8/4-block
     * jitter). Used for terrain height blending so border-hugging terrain stays smooth instead of chasing every jag.
     */
    public static double borderDistanceSmooth(double x, double z, int regionBlocks) {
        int count = biomeCount;
        if (count <= 1) {
            return Double.MAX_VALUE;
        }
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d2 = d1;
                second = first;
                d1 = d;
                first = i;
            } else if (d < d2) {
                d2 = d;
                second = i;
            }
        }
        if (second < 0) {
            return Double.MAX_VALUE;
        }
        double vx = centerX(first, count) - centerX(second, count);
        double vz = centerZ(first, count) - centerZ(second, count);
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 1.0e-9) {
            return Double.MAX_VALUE;
        }
        double ux = vx / len;
        double uz = vz / len;
        double distClimate = Math.max(0.0, (d2 - d1) / (2.0 * len));
        double gradX = ux * g[2] + uz * g[4];
        double gradZ = ux * g[3] + uz * g[5];
        double fullGrad = Math.sqrt(gradX * gradX + gradZ * gradZ);
        double lowX = ux * g[6] + uz * g[8];
        double lowZ = ux * g[7] + uz * g[9];
        double lowGrad = Math.sqrt(lowX * lowX + lowZ * lowZ);
        double grad = Math.max(fullGrad, lowGrad);
        if (grad < 1.0e-6) {
            return 100000.0;
        }
        return distClimate / grad;
    }

    /**
     * Approximate real-space distance in blocks to the nearest border with a different biome. Zero exactly on the
     * climate-space Voronoi bisector; large where no other biome can be reached nearby.
     */
    public static double borderDistanceWarped(double x, double z, int regionBlocks) {
        int count = biomeCount;
        if (count <= 1) {
            return Double.MAX_VALUE;
        }
        double[] g = CLIMATE_GRAD_BUF.get();
        climateWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        double adx = g[2];
        double adz = g[3];
        double bdx = g[4];
        double bdz = g[5];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double dx = a - centerX(i, count);
            double dz = b - centerZ(i, count);
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d2 = d1;
                second = first;
                d1 = d;
                first = i;
            } else if (d < d2) {
                d2 = d;
                second = i;
            }
        }
        if (second < 0) {
            return Double.MAX_VALUE;
        }
        double vx = centerX(first, count) - centerX(second, count);
        double vz = centerZ(first, count) - centerZ(second, count);
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 1.0e-9) {
            return Double.MAX_VALUE;
        }
        double ux = vx / len;
        double uz = vz / len;
        // Climate-space distance to the bisector between nearest and second-nearest biome centres.
        double distClimate = (d2 - d1) / (2.0 * len);
        if (distClimate < 0.0) {
            distClimate = 0.0;
        }
        double gradX = ux * adx + uz * bdx;
        double gradZ = ux * adz + uz * bdz;
        double fullGrad = Math.sqrt(gradX * gradX + gradZ * gradZ);
        // Near jagged high-frequency jitter the local gradient can cancel almost to zero while the border is
        // actually close; keep the low-frequency gradient as a conservative lower bound on slope.
        double lowGradX = ux * g[6] + uz * g[8];
        double lowGradZ = ux * g[7] + uz * g[9];
        double lowGrad = Math.sqrt(lowGradX * lowGradX + lowGradZ * lowGradZ);
        double grad = Math.max(fullGrad, lowGrad);
        if (grad < 1.0e-6) {
            return 100000.0;
        }
        return distClimate / grad;
    }


    public static boolean withinBorderClearance(double x, double z, int regionBlocks, double clearanceBlocks) {
        if (regionBlocks <= 0) {
            return false;
        }
        return borderDistanceWarped(x, z, regionBlocks) < clearanceBlocks * WARP_DISTANCE_SAFETY;
    }

    /**
     * True if an axis-aligned feature bounding box may intersect a biome-border corridor. Fast-rejects far features,
     * then samples a 16-block grid inside the box (including corners/edges) so irregular borders crossing a large
     * massif, plateau or formation footprint are still detected.
     */
    public static boolean boxIntersectsBorderZone(double minX, double minZ, double maxX, double maxZ,
                                                  int regionBlocks, double clearanceBlocks) {
        if (regionBlocks <= 0) {
            return false;
        }
        double limit = clearanceBlocks * WARP_DISTANCE_SAFETY;
        double centerX = (minX + maxX) * 0.5;
        double centerZ = (minZ + maxZ) * 0.5;
        double radius = Math.hypot(maxX - minX, maxZ - minZ) * 0.5;
        if (borderDistanceWarped(centerX, centerZ, regionBlocks) > radius * 1.25 + limit + 18.0) {
            return false;
        }
        int nx = Math.max(1, (int) Math.ceil((maxX - minX) / 16.0));
        int nz = Math.max(1, (int) Math.ceil((maxZ - minZ) / 16.0));
        for (int ix = 0; ix <= nx; ix++) {
            double px = minX + (maxX - minX) * (ix / (double) nx);
            for (int iz = 0; iz <= nz; iz++) {
                double pz = minZ + (maxZ - minZ) * (iz / (double) nz);
                if (borderDistanceWarped(px, pz, regionBlocks) < limit) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double valueNoiseD(double x, double z, double[] out, int offset) {
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        double fx = x - xi;
        double fz = z - zi;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);
        double du = 6.0 * fx * (1.0 - fx);
        double dv = 6.0 * fz * (1.0 - fz);
        double n00 = hashUnit(xi, zi);
        double n10 = hashUnit(xi + 1, zi);
        double n01 = hashUnit(xi, zi + 1);
        double n11 = hashUnit(xi + 1, zi + 1);
        double a = n00 + (n10 - n00) * u;
        double b = n01 + (n11 - n01) * u;
        double value = a + (b - a) * v;
        double dx = ((n10 - n00) + ((n11 - n01) - (n10 - n00)) * v) * du;
        double dz = (b - a) * dv;
        out[offset] = dx;
        out[offset + 1] = dz;
        return value;
    }

    private static double valueNoise(double x, double z) {
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        double fx = x - xi;
        double fz = z - zi;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);
        double n00 = hashUnit(xi, zi);
        double n10 = hashUnit(xi + 1, zi);
        double n01 = hashUnit(xi, zi + 1);
        double n11 = hashUnit(xi + 1, zi + 1);
        double a = n00 + (n10 - n00) * u;
        double b = n01 + (n11 - n01) * u;
        return a + (b - a) * v;
    }

    private static double hashUnit(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }
}
