package org.daylight.sonariaworld.common.worldgen;

/**
 * Vanilla-like climate-space biome layout and border metric for the combined all-biomes world.
 *
 * <p>Two smooth climate noises (a broad continental-like wave and a smaller shoulder wave) form a continuous 2D
 * climate point at every world column. Mod biomes are assigned deterministic centres around a circle in climate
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
    private static final double WEIGHT1 = 0.72;
    private static final double WEIGHT2 = 0.28;
    private static final double CENTER_RADIUS = 0.58;
    private static final double CENTER_ROTATION = 0.65;

    private static volatile int biomeCount = 1;

    private static final ThreadLocal<double[]> CLIMATE_GRAD_BUF = ThreadLocal.withInitial(() -> new double[8]);

    private BiomeBorderField() {
    }

    public static void setBiomeCount(int count) {
        biomeCount = Math.max(1, count);
    }

    public static int biomeCount() {
        return biomeCount;
    }

    /** Climate-space centre of the biome with the given sorted mod-biome index. */
    private static double centerX(int index, int count) {
        if (count <= 1) {
            return 0.0;
        }
        return CENTER_RADIUS * Math.cos(CENTER_ROTATION + index * (Math.PI * 2.0 / count));
    }

    private static double centerZ(int index, int count) {
        if (count <= 1) {
            return 0.0;
        }
        return CENTER_RADIUS * Math.sin(CENTER_ROTATION + index * (Math.PI * 2.0 / count));
    }

    private static double climateA(double x, double z) {
        return WEIGHT1 * valueNoise(x * FREQ1 + 17.3, z * FREQ1 - 8.4)
            + WEIGHT2 * valueNoise(x * FREQ2 - 4.1, z * FREQ2 + 12.7);
    }

    private static double climateB(double x, double z) {
        return WEIGHT1 * valueNoise(x * FREQ1 - 31.7, z * FREQ1 + 21.3)
            + WEIGHT2 * valueNoise(x * FREQ2 + 9.6, z * FREQ2 - 3.2);
    }

    /** Writes [a, b, da/dx, da/dz, db/dx, db/dz] into {@code out}. */
    private static void climateWithGradient(double x, double z, double[] out) {
        double a1 = valueNoiseD(x * FREQ1 + 17.3, z * FREQ1 - 8.4, out, 0);
        double a2 = valueNoiseD(x * FREQ2 - 4.1, z * FREQ2 + 12.7, out, 2);
        double b1 = valueNoiseD(x * FREQ1 - 31.7, z * FREQ1 + 21.3, out, 4);
        double b2 = valueNoiseD(x * FREQ2 + 9.6, z * FREQ2 - 3.2, out, 6);
        double a = WEIGHT1 * a1 + WEIGHT2 * a2;
        double b = WEIGHT1 * b1 + WEIGHT2 * b2;
        double adx = WEIGHT1 * FREQ1 * out[0] + WEIGHT2 * FREQ2 * out[2];
        double adz = WEIGHT1 * FREQ1 * out[1] + WEIGHT2 * FREQ2 * out[3];
        double bdx = WEIGHT1 * FREQ1 * out[4] + WEIGHT2 * FREQ2 * out[6];
        double bdz = WEIGHT1 * FREQ1 * out[5] + WEIGHT2 * FREQ2 * out[7];
        out[0] = a;
        out[1] = b;
        out[2] = adx;
        out[3] = adz;
        out[4] = bdx;
        out[5] = bdz;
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
        double grad = Math.sqrt(gradX * gradX + gradZ * gradZ);
        if (grad < 1.0e-6) {
            return 100000.0;
        }
        return distClimate / grad;
    }

    /**
     * Clumpy multi-scale transition patch noise in roughly [-1, 1]: broad ~15-20 block tongues with ~6-8 block
     * lobes and a little ~3 block roughness. Used to dither surface materials across a soft border belt so the
     * biome ground colour changes through interlocking ragged patches like vanilla biome borders.
     */
    public static double patchNoise(double x, double z) {
        return 0.57 * valueNoise(x * 0.045 + 7.3, z * 0.045 - 3.9)
            + 0.33 * valueNoise(x * 0.11 - 12.1, z * 0.11 + 6.4)
            + 0.10 * valueNoise(x * 0.32 + 2.2, z * 0.32 - 9.8);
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
