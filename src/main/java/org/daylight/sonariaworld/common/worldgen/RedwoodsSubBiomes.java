package org.daylight.sonariaworld.common.worldgen;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Sub-biome split inside the anchored Redwoods region, mirroring {@link PlainsSubBiomes}: three thematic zones
 * (flat sparse wood, mountain massifs, dense forest around the river lake) around the base simple river zone.
 * All zones share the same Redwoods terrain/mountain/pond code through {@link StructureProfile}; ordinary worlds
 * always use the main Redwoods biome and profile.
 */
public final class RedwoodsSubBiomes {
    public enum Subtype {
        MAIN,
        SIMPLE,
        FLAT,
        HIGHLANDS,
        FOREST
    }

    /**
     * Shared Redwoods generation profile: every subtype reuses the same terrain, mountain and pond builders;
     * only density/scale parameters differ.
     */
    public record StructureProfile(double mountainChance, double mountainScale, double pondChance) {
    }

    public static final StructureProfile NORMAL = new StructureProfile(
        RedwoodsField.MOUNTAIN_CHANCE, 1.0, RedwoodsField.POND_CHANCE);
    public static final StructureProfile ANCHOR_SIMPLE = new StructureProfile(0.12, 0.55, 0.20);
    public static final StructureProfile ANCHOR_FLAT = new StructureProfile(0.04, 0.45, 0.08);
    public static final StructureProfile ANCHOR_HIGHLANDS = new StructureProfile(1.0, 1.05, 0.10);
    public static final StructureProfile ANCHOR_FOREST = new StructureProfile(0.06, 0.50, 0.22);

    // Canonical layout coordinates (radius 1000 space) of the zone centers/radii.
    public static final double FLAT_CX = -630.0;
    public static final double FLAT_CZ = 180.0;
    public static final double FLAT_RX = 230.0;
    public static final double FLAT_RZ = 310.0;
    public static final double HIGHLANDS_CX = -225.0;
    public static final double HIGHLANDS_CZ = 120.0;
    public static final double HIGHLANDS_RX = 185.0;
    public static final double HIGHLANDS_RZ = 145.0;
    public static final double FOREST_CX = -30.0;
    public static final double FOREST_CZ = 510.0;
    public static final double FOREST_RX = 250.0;
    public static final double FOREST_RZ = 195.0;

    private static final long ZONE_SALT = 0x7D3A5B91L;
    private static final ConcurrentHashMap<Long, ArchDesertField.SeedNoise> ZONE_NOISE = new ConcurrentHashMap<>();

    private RedwoodsSubBiomes() {
    }

    private static ArchDesertField.SeedNoise zoneNoise(long seed) {
        return ZONE_NOISE.computeIfAbsent(seed, s -> new ArchDesertField.SeedNoise(s ^ ZONE_SALT));
    }

    private static double ellipseQ(long seed, double cx, double cz, double rx, double rz,
                                   double x, double z, double phase) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null || layout.seed() != seed) {
            return Double.MAX_VALUE;
        }
        double s = layout.scale();
        double dx = (x - cx * s) / (rx * s);
        double dz = (z - cz * s) / (rz * s);
        double r = Math.sqrt(dx * dx + dz * dz);
        if (r > 1.8) {
            return r;
        }
        double canonicalX = x / s;
        double canonicalZ = z / s;
        ArchDesertField.SeedNoise noise = zoneNoise(seed);
        double edge = 0.10 * noise.noise2(canonicalX * 0.014 + phase, canonicalZ * 0.014 - phase * 0.7)
            + 0.05 * noise.noise2(canonicalX * 0.044 - phase * 0.5, canonicalZ * 0.044 + phase * 1.3);
        return r + edge;
    }

    private static double flatQ(long seed, double x, double z) {
        return ellipseQ(seed, FLAT_CX, FLAT_CZ, FLAT_RX, FLAT_RZ, x, z, 3.7);
    }

    private static double highlandsQ(long seed, double x, double z) {
        return ellipseQ(seed, HIGHLANDS_CX, HIGHLANDS_CZ, HIGHLANDS_RX, HIGHLANDS_RZ, x, z, 11.3);
    }

    private static double forestQ(long seed, double x, double z) {
        return ellipseQ(seed, FOREST_CX, FOREST_CZ, FOREST_RX, FOREST_RZ, x, z, 23.9);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    /** Single subtype resolver reused by biome lookup and Redwoods structure generation. */
    public static Subtype subtypeAt(long seed, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null || layout.seed() != seed) {
            return Subtype.MAIN;
        }
        if (flatQ(seed, x, z) < 1.0) {
            return Subtype.FLAT;
        }
        if (highlandsQ(seed, x, z) < 1.0) {
            return Subtype.HIGHLANDS;
        }
        if (forestQ(seed, x, z) < 1.0) {
            return Subtype.FOREST;
        }
        return Subtype.SIMPLE;
    }

    public static boolean isSubtype(long seed, double x, double z, Subtype subtype) {
        return subtypeAt(seed, x, z) == subtype;
    }

    /** True if any sample of the cell square touches the given subtype zone (used to seed highland mountains). */
    public static boolean touchesSubtype(long seed, double centerX, double centerZ, double halfSize, Subtype subtype) {
        if (BiomeBorderField.anchorLayout() == null) {
            return false;
        }
        double d = halfSize * 0.8;
        for (int ix = -1; ix <= 1; ix++) {
            for (int iz = -1; iz <= 1; iz++) {
                if (subtypeAt(seed, centerX + ix * d, centerZ + iz * d) == subtype) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Smooth 0..1 flat-zone weight used to flatten terrain heights continuously at the zone border. */
    public static double flatWeight(long seed, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null || layout.seed() != seed) {
            return 0.0;
        }
        double q = flatQ(seed, x, z);
        if (q >= 1.12) {
            return 0.0;
        }
        if (q <= 0.86) {
            return 1.0;
        }
        return 1.0 - smoothstep(0.86, 1.12, q);
    }

    /** Shared structure profile for ordinary worlds or anchored Redwoods subtypes. */
    public static StructureProfile structureProfile(boolean anchorWorld, Subtype subtype) {
        if (!anchorWorld || subtype == Subtype.MAIN) {
            return NORMAL;
        }
        return switch (subtype) {
            case FLAT -> ANCHOR_FLAT;
            case HIGHLANDS -> ANCHOR_HIGHLANDS;
            case FOREST -> ANCHOR_FOREST;
            default -> ANCHOR_SIMPLE;
        };
    }
}
