package org.daylight.sonariaworld.common.worldgen;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Single global combined-world terrain height field shared by every combined biome delegate: the low-frequency
 * Arch desert base everywhere near borders, smoothly blending to unique Redwoods hills or Tundra terrain deep inside
 * the corresponding low-frequency biome region. Because all delegates evaluate the same function, chunk delegate
 * choice and jagged local biome borders can never create terrain cliffs.
 */
public final class CombinedTerrainHeight {
    private static final ConcurrentHashMap<Long, ArchDesertField> RAW_ARCH = new ConcurrentHashMap<>();
    private static final ThreadLocal<double[]> WEIGHTS = ThreadLocal.withInitial(() -> new double[2]);

    private CombinedTerrainHeight() {
    }

    public static double height(long seed, int x, int z) {
        ArchDesertField archField = RAW_ARCH.computeIfAbsent(seed, s -> new ArchDesertField(s, 0));
        double arch = archField.baseHeight(x, z);
        double[] w = WEIGHTS.get();
        BiomeBorderField.lowSpecialWeights(x, z, RedwoodsField.BORDER_WARP_FLAT, RedwoodsField.BORDER_BLEND, w);
        double height = arch;
        if (w[0] > 0.0) {
            height += (RedwoodsField.rawCombinedHeight(seed, x, z) - arch) * w[0];
        }
        if (w[1] > 0.0) {
            height += (TundraField.rawCombinedHeight(seed, x, z) - arch) * w[1];
        }
        return height;
    }
}
