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
    private static final ThreadLocal<double[]> WEIGHTS = ThreadLocal.withInitial(() -> new double[8]);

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
        if (w[2] > 0.0) {
            // Swamp rises to its plateau base quickly inside the smooth Swamp region so its shallow water network
            // covers most of the biome even where the Arch base is much lower; w=0 at the border keeps it seamless.
            double ws = 1.0 - Math.pow(1.0 - w[2], 8.0);
            height += (SwampField.rawCombinedHeight(seed, x, z) - arch) * ws;
        }
        if (w.length > 3) {
            // Volcano cones get their own dense raw-height core mask so accepted combined sites keep exact hollow,
            // crater lava, water and entrance geometry even near smooth biome borders; outer slopes/lowlands use the
            // smooth weight blend. combinedRawHeight uses combined-accepted sites only (no rejected raw-site mounds).
            double wv = w[3] > 0.0 ? 1.0 - Math.pow(1.0 - w[3], 6.0) : 0.0;
            double coreMask = VolcanoField.combinedCoreMask(seed, x, z);
            double eff = Math.max(wv, coreMask);
            if (eff > 0.0) {
                height += (VolcanoField.combinedRawHeight(seed, x, z) - arch) * eff;
            }
        }
        if (w.length > 4 && w[4] > 0.0) {
            height += (PlainsField.rawCombinedHeight(seed, x, z) - arch) * w[4];
        }
        if (w.length > 5 && w[5] > 0.0) {
            height += (MountainsField.rawCombinedHeight(seed, x, z) - arch) * w[5];
        }
        if (w.length > 6 && w[6] > 0.0) {
            // Floating Islands biome is a real ocean: the shared terrain height sinks to its sea floor over a wide
            // dedicated coastal blend and the combined generator floods any column below sea level.
            height += (FloatingIslandsField.rawCombinedHeight(seed, x, z) - arch) * w[6];
        }
        if (w.length > 7 && w[7] > 0.0) {
            height += (FlowerCaveField.rawCombinedHeight(seed, x, z) - arch) * w[7];
        }
        return height;
    }
}
