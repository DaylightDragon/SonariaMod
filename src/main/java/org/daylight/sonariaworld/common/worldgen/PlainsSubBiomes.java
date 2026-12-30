package org.daylight.sonariaworld.common.worldgen;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Sub-biome split inside the anchored Plains region: a large central-highland zone (the yellow reference-map area)
 * with very dense giant rock formations, plus scattered lush grove patches. Both are only active in the anchored
 * world; other worlds keep the original single Plains biome untouched.
 */
public final class PlainsSubBiomes {
    /** Plains subtype at a column: ordinary-world MAIN, or anchor-world CALM / GROVE / HIGHLANDS. */
    public enum Subtype {
        MAIN,
        CALM,
        GROVE,
        HIGHLANDS
    }

    /**
     * Structure-generation profile shared by all Plains subtypes. Every subtype reuses the same terrain and rock
     * builders in {@link PlainsField}; only these density/scale parameters differ.
     */
    public record StructureProfile(double formationChance, double megaChance, double formationScale,
                                   boolean highlandClusters) {
    }

    public static final StructureProfile NORMAL = new StructureProfile(
        PlainsField.FORMATION_CHANCE, PlainsField.MEGA_CHANCE, 1.0, false);
    /** Calm anchored Plains pieces (base meadow and grove): sparse small outcrops, no natural megas. */
    public static final StructureProfile ANCHOR_CALM = new StructureProfile(0.28, 0.0, 0.60, false);
    /** Anchored highlands zone: dense giant highland clusters and frequent megas. */
    public static final StructureProfile ANCHOR_HIGHLANDS = new StructureProfile(
        PlainsField.FORMATION_CHANCE, 0.92, 1.0, true);

    private static final long HIGHLAND_SALT = 0x5EED91A7L;
    private static final long GROVE_SALT = 0x2B7A4C63L;
    private static final ConcurrentHashMap<Long, ArchDesertField.SeedNoise> HIGHLAND_NOISE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, ArchDesertField.SeedNoise> GROVE_NOISE = new ConcurrentHashMap<>();

    private PlainsSubBiomes() {
    }

    private static ArchDesertField.SeedNoise highlandNoise(long seed) {
        return HIGHLAND_NOISE.computeIfAbsent(seed, s -> new ArchDesertField.SeedNoise(s ^ HIGHLAND_SALT));
    }

    private static ArchDesertField.SeedNoise groveNoise(long seed) {
        return GROVE_NOISE.computeIfAbsent(seed, s -> new ArchDesertField.SeedNoise(s ^ GROVE_SALT));
    }

    /** Single subtype resolver reused by biome lookup and structure generation. */
    public static Subtype subtypeAt(long seed, double x, double z) {
        if (BiomeBorderField.anchorLayout() == null) {
            return Subtype.MAIN;
        }
        if (isHighlands(seed, x, z)) {
            return Subtype.HIGHLANDS;
        }
        return isGrove(seed, x, z) ? Subtype.GROVE : Subtype.CALM;
    }

    /** Structure profile for ordinary worlds or anchored calm/highland pieces. */
    public static StructureProfile structureProfile(boolean anchorWorld, boolean highlands) {
        if (!anchorWorld) {
            return NORMAL;
        }
        return highlands ? ANCHOR_HIGHLANDS : ANCHOR_CALM;
    }

    /** Central Plains highlands (reference yellow zone): dense big rock structures, generous oval with ragged edge. */
    public static boolean isHighlands(long seed, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return false;
        }
        double scale = layout.scale();
        double cx = -36.0 * scale;
        double cz = -542.0 * scale;
        double rx = 334.0 * scale;
        double rz = 224.0 * scale;
        double dx = (x - cx) / rx;
        double dz = (z - cz) / rz;
        double canonicalX = x / scale;
        double canonicalZ = z / scale;
        ArchDesertField.SeedNoise noise = highlandNoise(layout.seed());
        double edge = 0.13 * noise.noise2(canonicalX * 0.016 + 9.1, canonicalZ * 0.016 - 4.3)
            + 0.06 * noise.noise2(canonicalX * 0.052 - 3.4, canonicalZ * 0.052 + 7.8);
        return Math.sqrt(dx * dx + dz * dz) + edge < 1.0;
    }

    /** Lush grove patches across the remaining anchored Plains meadow (denser trees). */
    public static boolean isGrove(long seed, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null || isHighlands(seed, x, z)) {
            return false;
        }
        double scale = layout.scale();
        double canonicalX = x / scale;
        double canonicalZ = z / scale;
        ArchDesertField.SeedNoise noise = groveNoise(layout.seed());
        double n = 0.68 * noise.noise2(canonicalX * 0.0065 + 4.2, canonicalZ * 0.0065 - 7.7)
            + 0.32 * noise.noise2(canonicalX * 0.017 - 9.1, canonicalZ * 0.017 + 3.4);
        return n > 0.10;
    }
}
