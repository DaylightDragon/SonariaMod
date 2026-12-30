package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure analytic placement and sculpting field for the desert Oasis landmark.
 *
 * <p>An Oasis site is one huge terraced sandstone framework surrounding a low lush basin with a pond and a
 * waterfall. All geometry is deterministic per world seed and site cell, built from vertical-interval primitives
 * (leaning columns, wide-based or inverted cones, rounded slabs, ellipsoid blobs) carved by lobed ellipsoid cuts.
 * Flat walkable decks, bridges and spiral stair pads are separate rounded-box primitives that are immune to erosion
 * cuts, so climbing routes and shelves stay connected while the surrounding rock gets its overhangs, holes and
 * noise-eaten pockets.</p>
 *
 * <p>Placement modes:</p>
 * <ul>
 *   <li>Anchor World: one forced site from {@link AnchorLayout} (canonical desert centre), sized to the available
 *       biome space; no random sites anywhere else.</li>
 *   <li>Combined ({@code borderGrid > 0}): rare sites inside the general desert biome, kept clear of biome borders,
 *       shared water, small oasis basins/relief and every higher-priority landmark route.</li>
 *   <li>Standalone general desert ({@code borderGrid == 0}): the same rare grid without biome/border checks.</li>
 * </ul>
 */
public final class OasisField {
    public static final int MIN_Y = ArchDesertField.MIN_Y;
    public static final int MAX_Y = ArchDesertField.MAX_Y;
    public static final int SEA_LEVEL = ArchDesertField.SEA_LEVEL;

    /** Global vertical scale (+30% height everywhere) so decks, arches, canopies and routes have airy clearance. */
    public static final double V_SCALE = 1.30;
    private static final int LV1 = (int) Math.round(14.0 * V_SCALE);
    private static final int LV2 = (int) Math.round(28.0 * V_SCALE);
    private static final int LV3 = (int) Math.round(42.0 * V_SCALE);

    public static final int SITE_CELL = 640;
    public static final double SITE_CHANCE = 0.30;
    /** Rough canonical footprint radius (blocks at scale 1.0) used for anchor fitting and pre-checks. */
    public static final double CANONICAL_REACH = 80.0;
    /** Conservative maximum influence radius (reach + terrain blend) for chunk routing queries. */
    public static final double MAX_INFLUENCE = 128.0;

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
    public static final int GRASS = 13;
    public static final int MOSS = 14;
    public static final int PODZOL = 15;
    public static final int COARSE_DIRT = 16;
    public static final int ROOTED_DIRT = 17;
    public static final int DIRT = 18;
    public static final int MATERIAL_COUNT = 19;

    public static final byte KIND_ROCK = 0;
    public static final byte KIND_DECK = 1;
    public static final byte KIND_STAIR = 2;
    public static final byte KIND_BRIDGE = 3;
    public static final byte KIND_SHELF = 4;
    public static final byte KIND_SHELL = 5;
    public static final byte KIND_ROOF = 6;

    private static final long SITE_SALT = 0x0A51F1E1L;
    private static final long NOISE_SALT = 0x0A515EEDL;
    private static final long BEDROCK_SALT = 0xB3D20C0AL;
    private static final int CACHE_LIMIT = 512;
    private static final int MAX_STAIRS = 512;

    private static final ConcurrentHashMap<FieldKey, OasisField> SHARED_FIELDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ZoneKey, Zone> ANCHOR_ZONES = new ConcurrentHashMap<>();
    private static final ThreadLocal<Boolean> SUPPRESS_QUERY = ThreadLocal.withInitial(() -> false);

    private record FieldKey(long seed, int borderGrid, boolean anchor, long anchorSeed, long anchorRadiusBits) {
    }

    private final long seed;
    private final int borderGrid;
    private final boolean singleSite;
    private final ArchDesertField base;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<Site>> siteCache = new ConcurrentHashMap<>();

    public OasisField(long seed, int borderGrid) {
        this(seed, borderGrid, false);
    }

    public OasisField(long seed, int borderGrid, boolean singleSite) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.singleSite = singleSite;
        this.base = new ArchDesertField(seed, borderGrid, ArchDesertField.Style.PLAIN);
        this.noise = new ArchDesertField.SeedNoise(mix(seed, NOISE_SALT, 0x0A51L, 0x1F1EL));
    }

    public long seed() {
        return this.seed;
    }

    public ArchDesertField.SeedNoise noise() {
        return this.noise;
    }

    /** Shared per-world field (same sites for chunk routing, generation, getBaseColumn and river protection). */
    public static OasisField sharedField(long seed, int borderGrid) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        FieldKey key = new FieldKey(seed, borderGrid, layout != null, layout == null ? 0L : layout.seed(),
            layout == null ? 0L : Double.doubleToLongBits(layout.radius()));
        return SHARED_FIELDS.computeIfAbsent(key, k -> new OasisField(seed, borderGrid));
    }

    /** Field used for combined-world routing and protection queries, cached per seed. */
    public static OasisField combinedField(long seed) {
        return sharedField(seed, 512);
    }

    public static boolean combinedFeatureIntersects(long seed, int minX, int minZ, int maxX, int maxZ) {
        return combinedField(seed).featureIntersects(minX, minZ, maxX, maxZ);
    }

    /** True when any site influence circle overlaps the box. */
    public boolean intersectsBox(int minX, int minZ, int maxX, int maxZ) {
        return featureIntersects(minX, minZ, maxX, maxZ);
    }

    public static boolean protectedColumn(long seed, int x, int z) {
        return combinedField(seed).isProtectedColumn(x, z);
    }

    /**
     * True when a small mixed-desert feature (low relief hill/knob or small oasis basin) at the given centre and
     * radius would intersect any Oasis site influence footprint. Used by {@link ArchDesertField} to keep those minor
     * features out of Oasis footprints so the Oasis overlay never slices a relief mound or pond at its outer edge.
     */
    public static boolean overlapsOasisInfluence(long seed, int borderGrid, double cx, double cz, double radius) {
        if (SUPPRESS_QUERY.get()) {
            return false;
        }
        SUPPRESS_QUERY.set(true);
        try {
            OasisField field = sharedField(seed, borderGrid);
            double reach = MAX_INFLUENCE + radius + 4.0;
            int cx0 = Math.floorDiv((int) Math.floor(cx - reach), SITE_CELL);
            int cx1 = Math.floorDiv((int) Math.ceil(cx + reach), SITE_CELL);
            int cz0 = Math.floorDiv((int) Math.floor(cz - reach), SITE_CELL);
            int cz1 = Math.floorDiv((int) Math.ceil(cz + reach), SITE_CELL);
            for (int cellX = cx0; cellX <= cx1; cellX++) {
                for (int cellZ = cz0; cellZ <= cz1; cellZ++) {
                    Site site = field.siteAt(cellX, cellZ);
                    if (site != null && Math.hypot(site.centerX - cx, site.centerZ - cz)
                        < site.influenceRadius + radius + 3.0) {
                        return true;
                    }
                }
            }
            return false;
        } finally {
            SUPPRESS_QUERY.set(false);
        }
    }

    private boolean featureIntersects(int minX, int minZ, int maxX, int maxZ) {
        int cx0 = Math.floorDiv((int) Math.floor(minX - MAX_INFLUENCE), SITE_CELL);
        int cx1 = Math.floorDiv((int) Math.ceil(maxX + MAX_INFLUENCE), SITE_CELL);
        int cz0 = Math.floorDiv((int) Math.floor(minZ - MAX_INFLUENCE), SITE_CELL);
        int cz1 = Math.floorDiv((int) Math.ceil(maxZ + MAX_INFLUENCE), SITE_CELL);
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                Site site = siteAt(cx, cz);
                if (site != null && circleOverlapsBox(site.centerX, site.centerZ, site.influenceRadius + 1.0,
                    minX, minZ, maxX, maxZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isProtectedColumn(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        int cx0 = Math.floorDiv((int) Math.floor(x - MAX_INFLUENCE - 2), SITE_CELL);
        int cx1 = Math.floorDiv((int) Math.ceil(x + MAX_INFLUENCE + 2), SITE_CELL);
        int cz0 = Math.floorDiv((int) Math.floor(z - MAX_INFLUENCE - 2), SITE_CELL);
        int cz1 = Math.floorDiv((int) Math.ceil(z + MAX_INFLUENCE + 2), SITE_CELL);
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                Site site = siteAt(cx, cz);
                if (site != null) {
                    double dx = px - site.centerX;
                    double dz = pz - site.centerZ;
                    double r = site.influenceRadius + 2.0;
                    if (dx * dx + dz * dz <= r * r) {
                        return true;
                    }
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

    // ---------------------------------------------------------------------------------------------
    // Anchor zone (biome lookup hook)
    // ---------------------------------------------------------------------------------------------

    private record ZoneKey(long seed, long radiusBits) {
    }

    private record Zone(double centerX, double centerZ, double radius) {
    }

    /**
     * True when the point lies inside the circular Anchor World oasis biome zone around the forced oasis landmark.
     * Used by the anchor biome source to resolve {@code sonariaworld:oasis} inside the desert climate region.
     */
    public static boolean anchorZoneContains(long seed, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return false;
        }
        ZoneKey key = new ZoneKey(seed, Double.doubleToLongBits(layout.radius()));
        Zone zone = ANCHOR_ZONES.get(key);
        if (zone == null) {
            Zone computed = computeAnchorZone(layout);
            if (computed == null) {
                return false;
            }
            ANCHOR_ZONES.put(key, computed);
            if (ANCHOR_ZONES.size() > 32) {
                ANCHOR_ZONES.clear();
                ANCHOR_ZONES.put(key, computed);
            }
            zone = computed;
        }
        double dx = x - zone.centerX;
        double dz = z - zone.centerZ;
        return dx * dx + dz * dz <= zone.radius * zone.radius;
    }

    private static Zone computeAnchorZone(AnchorLayout layout) {
        double[] forced = layout.forcedOasis();
        if (forced == null) {
            return null;
        }
        long cellX = Math.floorDiv((long) Math.floor(forced[0]), SITE_CELL);
        long cellZ = Math.floorDiv((long) Math.floor(forced[1]), SITE_CELL);
        OasisField field = new OasisField(layout.seed(), 512);
        Site site = field.siteAt(cellX, cellZ);
        if (site == null) {
            return null;
        }
        return new Zone(site.centerX, site.centerZ, site.zoneRadius);
    }

    public static double anchorZoneRadius(long seed) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return 0.0;
        }
        Zone zone = ANCHOR_ZONES.get(new ZoneKey(seed, Double.doubleToLongBits(layout.radius())));
        if (zone == null) {
            anchorZoneContains(seed, 0.0, 3.4e38);
            zone = ANCHOR_ZONES.get(new ZoneKey(seed, Double.doubleToLongBits(layout.radius())));
        }
        return zone == null ? 0.0 : zone.radius;
    }

    // ---------------------------------------------------------------------------------------------
    // Site data
    // ---------------------------------------------------------------------------------------------

    public static final class Pad {
        public final double cx;
        public final double cz;
        public final int topBlock;
        public final int thickness;
        public final double halfW;
        public final double halfL;
        public final double cos;
        public final double sin;
        public final double power;
        public final byte kind;
        public final double boundRadius;
        /** Positive-biased radial lobes: radius is 1..1+lobeAmp+lobeAmp2 so the outline bulges organically. */
        public final double lobeAmp;
        public final double lobeAmp2;
        public final double lobeFreq;
        public final double lobeFreq2;
        public final double lobePhase;
        public final double lobePhase2;

        Pad(double cx, double cz, int topBlock, int thickness, double halfW, double halfL, double angle,
            double power, byte kind) {
            this(cx, cz, topBlock, thickness, halfW, halfL, angle, power, kind, 0.0, 0.0, 2.0, 5.0, 0.0, 0.0);
        }

        Pad(double cx, double cz, int topBlock, int thickness, double halfW, double halfL, double angle,
            double power, byte kind, double lobeAmp, double lobeAmp2, double lobeFreq, double lobeFreq2,
            double lobePhase, double lobePhase2) {
            this.cx = cx;
            this.cz = cz;
            this.topBlock = topBlock;
            this.thickness = thickness;
            this.halfW = halfW;
            this.halfL = halfL;
            this.cos = Math.cos(angle);
            this.sin = Math.sin(angle);
            this.power = power;
            this.kind = kind;
            this.lobeAmp = lobeAmp;
            this.lobeAmp2 = lobeAmp2;
            this.lobeFreq = lobeFreq;
            this.lobeFreq2 = lobeFreq2;
            this.lobePhase = lobePhase;
            this.lobePhase2 = lobePhase2;
            this.boundRadius = Math.hypot(halfW, halfL) * (1.0 + lobeAmp + lobeAmp2);
        }

        public boolean contains(double px, double pz) {
            double dx = px - this.cx;
            double dz = pz - this.cz;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double au = Math.abs(u) / this.halfW;
            double av = Math.abs(v) / this.halfL;
            double maxNorm = 1.0 + this.lobeAmp + this.lobeAmp2;
            if (au > maxNorm || av > maxNorm) {
                return false;
            }
            double q = this.power == 2.0
                ? Math.sqrt(au * au + av * av)
                : Math.pow(Math.pow(au, this.power) + Math.pow(av, this.power), 1.0 / this.power);
            double shape = 1.0;
            if (this.lobeAmp > 0.0 || this.lobeAmp2 > 0.0) {
                double theta = Math.atan2(v, u);
                shape += this.lobeAmp * 0.5 * (1.0 + Math.sin(this.lobeFreq * theta + this.lobePhase))
                    + this.lobeAmp2 * 0.5 * (1.0 + Math.sin(this.lobeFreq2 * theta + this.lobePhase2));
            }
            return q <= shape;
        }

        public int lowBlock() {
            return this.topBlock - this.thickness + 1;
        }
    }

    public static final class PondLobe {
        public final double ox;
        public final double oz;
        public final double rx;
        public final double rz;
        final double cos;
        final double sin;
        final double phase;
        final double phase2;
        public final double bound;

        PondLobe(double ox, double oz, double rx, double rz, double angle, double phase, double phase2) {
            this.ox = ox;
            this.oz = oz;
            this.rx = rx;
            this.rz = rz;
            this.cos = Math.cos(angle);
            this.sin = Math.sin(angle);
            this.phase = phase;
            this.phase2 = phase2;
            this.bound = Math.hypot(ox, oz) + Math.max(rx, rz) * 1.20;
        }

        double q(double dx, double dz) {
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.rx;
            double b = v / this.rz;
            double rad = Math.sqrt(a * a + b * b);
            double theta = Math.atan2(b, a);
            double shape = 1.0 + 0.10 * Math.sin(3.0 * theta + this.phase)
                + 0.055 * Math.sin(5.0 * theta + this.phase2);
            return rad / shape;
        }
    }

    /**
     * Analytic curved rock sheet ("sail"): canopy/arch sheet with eroded holes, or a curved walkable ramp wing
     * descending from a tower deck to the plaza ground. Evaluated per column in planColumn and merged with pads
     * and primitives.
     */
    public static final class Shell {
        public final boolean ramp;
        public final double ax, az, bx, bz, dx, dz, chord, nx, nz, bow;
        public final double yStart, yEnd, arch, holdT, wEnd, wMid, thickEnd, thickMid, crown;
        public final double widthPower, widthSkew, wingAmp, edgeAmp, edgeFreq;
        public final double phase, phase2;
        final double[] holes; // {t0, vFrac (-1..1 of wMid), rt blocks, rv blocks} groups of 4

        Shell(boolean ramp, double ax, double az, double bx, double bz, double bow,
              double yStart, double yEnd, double arch, double holdT, double wEnd, double wMid,
              double thickEnd, double thickMid, double crown, double widthPower, double widthSkew,
              double wingAmp, double edgeAmp, double edgeFreq, double phase, double phase2, double[] holes) {
            this.ramp = ramp;
            this.ax = ax;
            this.az = az;
            this.bx = bx;
            this.bz = bz;
            double ddx = bx - ax;
            double ddz = bz - az;
            double len = Math.max(1.0e-6, Math.hypot(ddx, ddz));
            this.chord = len;
            this.dx = ddx / len;
            this.dz = ddz / len;
            this.nx = -this.dz;
            this.nz = this.dx;
            this.bow = bow;
            this.yStart = yStart;
            this.yEnd = yEnd;
            this.arch = arch;
            this.holdT = holdT;
            this.wEnd = wEnd;
            this.wMid = wMid;
            this.thickEnd = thickEnd;
            this.thickMid = thickMid;
            this.crown = crown;
            this.widthPower = widthPower;
            this.widthSkew = widthSkew;
            this.wingAmp = wingAmp;
            this.edgeAmp = edgeAmp;
            this.edgeFreq = edgeFreq;
            this.phase = phase;
            this.phase2 = phase2;
            this.holes = holes == null ? new double[0] : holes;
        }

        /** Evaluates this shell at a block column; writes {loBlock, hiBlock} into out and returns true if solid. */
        public boolean eval(double px, double pz, int[] out) {
            double along = (px - this.ax) * this.dx + (pz - this.az) * this.dz;
            double t = along / this.chord;
            if (t < 0.0 || t > 1.0) {
                return false;
            }
            double camber = this.bow * 4.0 * t * (1.0 - t);
            double cx = this.ax + this.dx * along + this.nx * camber;
            double cz = this.az + this.dz * along + this.nz * camber;
            double v = (px - cx) * this.nx + (pz - cz) * this.nz;
            double sinT = Math.sin(Math.PI * t);
            double profile = Math.pow(Math.max(0.0, sinT), this.widthPower);
            double skew = 1.0 + this.widthSkew * Math.cos(Math.PI * t);
            double wing = 1.0 + this.wingAmp * Math.sin(2.0 * Math.PI * t + this.phase * 0.73 + 1.1)
                + this.wingAmp * 0.55 * Math.sin(4.0 * Math.PI * t + this.phase2 * 0.61 + 0.4);
            double wBase = this.wEnd + (this.wMid - this.wEnd) * Math.max(0.0, profile * skew * wing);
            if (wBase <= 0.4) {
                return false;
            }
            // Independent wavy modulation per side (sign of v), so both edges read as irregular eroded rock.
            double sideShift = v >= 0.0 ? 0.0 : 1.35;
            double edge = 1.0
                + this.edgeAmp * (0.72 * Math.sin(along * 0.15 * this.edgeFreq + this.phase + sideShift)
                    + 0.42 * Math.sin(along * 0.34 * this.edgeFreq + this.phase2 - sideShift * 0.7)
                    + 0.28 * Math.sin(along * 0.58 * this.edgeFreq + this.phase * 1.7 + 1.9));
            double q = Math.abs(v) / (wBase * Math.max(0.5, edge));
            if (q >= 1.0) {
                return false;
            }
            if (!this.ramp) {
                for (int i = 0; i + 3 < this.holes.length; i += 4) {
                    double dt = t * this.chord - this.holes[i] * this.chord;
                    double dv = v - this.holes[i + 1] * this.wMid;
                    double ex = dt / this.holes[i + 2];
                    double ez = dv / this.holes[i + 3];
                    double rad = Math.sqrt(ex * ex + ez * ez);
                    double ang = Math.atan2(ez, ex);
                    int hi = i / 4;
                    double wobble = 1.0 + 0.20 * Math.sin(3.0 * ang + this.phase + hi * 1.7)
                        + 0.11 * Math.sin(5.0 * ang + this.phase2 + hi * 2.3);
                    if (rad < wobble) {
                        return false;
                    }
                }
            }
            double topY;
            if (this.ramp) {
                if (t <= this.holdT) {
                    topY = this.yStart;
                } else {
                    double u = (t - this.holdT) / (1.0 - this.holdT);
                    topY = this.yStart + (this.yEnd - this.yStart) * u;
                }
            } else {
                topY = this.yStart + (this.yEnd - this.yStart) * t + this.arch * Math.sin(Math.PI * t);
            }
            topY -= this.crown * q * q;
            int hi = (int) Math.floor(topY + 1.0e-6);
            double thick = this.thickEnd + (this.thickMid - this.thickEnd) * Math.sin(Math.PI * t);
            thick *= 1.0 - 0.45 * q * q;
            int hblocks = Math.max(1, (int) Math.round(thick));
            int lo = hi - hblocks + 1;
            if (hi < lo) {
                return false;
            }
            out[0] = lo;
            out[1] = hi;
            return true;
        }

        /** Distance from a point to the curved centreline, used to keep outer spires out of ramp wings. */
        public double distanceToCenterline(double px, double pz) {
            double along = clamp((px - this.ax) * this.dx + (pz - this.az) * this.dz, 0.0, this.chord);
            double t = along / this.chord;
            double camber = this.bow * 4.0 * t * (1.0 - t);
            double cx = this.ax + this.dx * along + this.nx * camber;
            double cz = this.az + this.dz * along + this.nz * camber;
            return Math.hypot(px - cx, pz - cz);
        }
    }

    /**
     * Thick organic rock canopy built from smooth-blended dome blobs, saddle webs and lobed vertical erosion holes
     * (same construction family as Flower Cave's domes/saddles). This replaces the earlier thin planar "shell sails"
     * that read as stretched straight checkerboard planes.
     */
    public static final class Canopy {
        public static final class Dome {
            final double cx, cy, cz, rx, rz, ryTop, ryBot;
            final double cos, sin, phase, phase2;

            Dome(double cx, double cy, double cz, double rx, double rz, double ryTop, double ryBot,
                 double angle, double phase, double phase2) {
                this.cx = cx;
                this.cy = cy;
                this.cz = cz;
                this.rx = rx;
                this.rz = rz;
                this.ryTop = ryTop;
                this.ryBot = ryBot;
                this.cos = Math.cos(angle);
                this.sin = Math.sin(angle);
                this.phase = phase;
                this.phase2 = phase2;
            }
        }

        public static final class Saddle {
            final double x0, z0, x1, z1, width, topA, topB, botA, botB, bulge, phase;

            Saddle(double x0, double z0, double x1, double z1, double width,
                   double topA, double topB, double botA, double botB, double bulge, double phase) {
                this.x0 = x0;
                this.z0 = z0;
                this.x1 = x1;
                this.z1 = z1;
                this.width = width;
                this.topA = topA;
                this.topB = topB;
                this.botA = botA;
                this.botB = botB;
                this.bulge = bulge;
                this.phase = phase;
            }
        }

        public static final class Hole {
            final double cx, cy, cz, rx, ry, rz;
            final double cos, sin, phase, phase2;

            Hole(double cx, double cy, double cz, double rx, double ry, double rz, double angle,
                 double phase, double phase2) {
                this.cx = cx;
                this.cy = cy;
                this.cz = cz;
                this.rx = rx;
                this.ry = ry;
                this.rz = rz;
                this.cos = Math.cos(angle);
                this.sin = Math.sin(angle);
                this.phase = phase;
                this.phase2 = phase2;
            }
        }

        final Dome[] domes;
        final Saddle[] saddles;
        final Hole[] holes;
        final double warpAmp, wxPhase, wzPhase;

        public Canopy(Dome[] domes, Saddle[] saddles, Hole[] holes,
                      double warpAmp, double wxPhase, double wzPhase) {
            this.domes = domes;
            this.saddles = saddles;
            this.holes = holes;
            this.warpAmp = warpAmp;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
        }

        /** Appends solid roof intervals {loBlock, hiBlock} at a world column after smooth union and hole carving. */
        public void evaluate(double px, double pz, ArchDesertField.SeedNoise noise, List<int[]> out) {
            if (this.domes.length == 0) {
                return;
            }
            double wx = px + this.warpAmp * noise.noise2(px * 0.042 + this.wxPhase, pz * 0.042 + this.wzPhase)
                + 0.35 * this.warpAmp * noise.noise2(px * 0.13 - this.wzPhase, pz * 0.13 + this.wxPhase);
            double wz = pz + this.warpAmp * noise.noise2(px * 0.042 - this.wzPhase + 17.0,
                pz * 0.042 + this.wxPhase - 9.0)
                + 0.35 * this.warpAmp * noise.noise2(px * 0.13 + this.wxPhase, pz * 0.13 - this.wzPhase);
            List<int[]> spans = new ArrayList<>(this.domes.length + this.saddles.length);
            for (Dome d : this.domes) {
                double dx = wx - d.cx;
                double dz = wz - d.cz;
                double u = dx * d.cos + dz * d.sin;
                double v = -dx * d.sin + dz * d.cos;
                double q = Math.sqrt((u / d.rx) * (u / d.rx) + (v / d.rz) * (v / d.rz));
                if (q > 1.5) {
                    continue;
                }
                double theta = Math.atan2(v / d.rz, u / d.rx);
                double lobe = 1.0 + 0.10 * Math.sin(3.0 * theta + d.phase)
                    + 0.06 * Math.sin(5.0 * theta + d.phase2)
                    + 0.075 * noise.noise2(wx * 0.065 + d.phase, wz * 0.065 - d.phase2)
                    + 0.040 * noise.noise2(wx * 0.170 - d.phase2, wz * 0.170 + d.phase);
                double qo = q / Math.max(0.66, lobe);
                if (qo >= 1.0) {
                    continue;
                }
                double root = Math.sqrt(Math.max(0.0, 1.0 - qo * qo));
                double topN = 0.34 * noise.noise2(wx * 0.10 + d.phase, wz * 0.10 - d.phase2);
                double botN = 0.26 * noise.noise2(wx * 0.13 - d.phase2, wz * 0.13 + d.phase);
                double top = d.cy + d.ryTop * root + topN;
                double bot = d.cy - d.ryBot * root + botN;
                int hi = (int) Math.floor(top - 0.5 + 1.0e-6);
                int lo = (int) Math.ceil(bot - 0.5 - 1.0e-6);
                if (hi >= lo) {
                    spans.add(new int[]{lo, hi});
                }
            }
            for (Saddle s : this.saddles) {
                double vx = s.x1 - s.x0;
                double vz = s.z1 - s.z0;
                double len2 = vx * vx + vz * vz;
                if (len2 < 1.0e-6) {
                    continue;
                }
                double sdx = wx - s.x0;
                double sdz = wz - s.z0;
                double t = (sdx * vx + sdz * vz) / len2;
                if (t <= 0.0 || t >= 1.0) {
                    continue;
                }
                double cross = Math.abs(sdx * vz - sdz * vx) / Math.sqrt(len2);
                double lobe = 1.0 + 0.09 * Math.sin(2.0 * Math.PI * t + s.phase)
                    + 0.05 * noise.noise2(wx * 0.075 + s.phase, wz * 0.075 - s.phase);
                double w = s.width * Math.max(0.72, lobe);
                if (cross >= w) {
                    continue;
                }
                double rd = cross / w;
                double u = Math.sqrt(Math.max(0.0, 1.0 - rd * rd));
                double ts = t * t * (3.0 - 2.0 * t);
                double topC = s.topA + (s.topB - s.topA) * ts + s.bulge * Math.sin(Math.PI * t);
                double botC = s.botA + (s.botB - s.botA) * ts - 0.25 * s.bulge * Math.sin(Math.PI * t);
                double mid = 0.5 * (topC + botC);
                double half = 0.5 * (topC - botC) * Math.pow(u, 0.62);
                double n = 0.30 * noise.noise2(wx * 0.11 + s.phase, wz * 0.11 + s.phase);
                int hi = (int) Math.floor(mid + half + n - 0.5 + 1.0e-6);
                int lo = (int) Math.ceil(mid - half + n - 0.5 - 1.0e-6);
                if (hi >= lo) {
                    spans.add(new int[]{lo, hi});
                }
            }
            if (spans.isEmpty()) {
                return;
            }
            spans.sort((a, b) -> Integer.compare(a[0], b[0]));
            List<int[]> merged = new ArrayList<>(spans.size());
            int curLo = spans.get(0)[0];
            int curHi = spans.get(0)[1];
            for (int i = 1; i < spans.size(); i++) {
                int[] sp = spans.get(i);
                if (sp[0] <= curHi + 2) {
                    if (sp[1] > curHi) {
                        curHi = sp[1];
                    }
                } else {
                    merged.add(new int[]{curLo, curHi});
                    curLo = sp[0];
                    curHi = sp[1];
                }
            }
            merged.add(new int[]{curLo, curHi});
            for (Hole h : this.holes) {
                double dx = wx - h.cx;
                double dz = wz - h.cz;
                double u = dx * h.cos + dz * h.sin;
                double v = -dx * h.sin + dz * h.cos;
                double q = Math.sqrt((u / h.rx) * (u / h.rx) + (v / h.rz) * (v / h.rz));
                if (q > 1.45) {
                    continue;
                }
                double theta = Math.atan2(v / h.rz, u / h.rx);
                double lobe = 1.0 + 0.13 * Math.sin(3.0 * theta + h.phase)
                    + 0.08 * Math.sin(5.0 * theta + h.phase2)
                    + 0.08 * noise.noise2(wx * 0.09 + h.phase, wz * 0.09 - h.phase2);
                double qo = q / Math.max(0.62, lobe);
                if (qo >= 1.0) {
                    continue;
                }
                double half = h.ry * Math.sqrt(Math.max(0.0, 1.0 - qo * qo));
                int hlo = (int) Math.floor(h.cy - half - 0.5 + 1.0e-6);
                int hhi = (int) Math.floor(h.cy + half - 0.5 - 1.0e-6);
                if (hhi < hlo) {
                    continue;
                }
                List<int[]> next = new ArrayList<>(merged.size() + 2);
                for (int[] m : merged) {
                    if (hhi < m[0] || hlo > m[1]) {
                        next.add(m);
                    } else {
                        if (hlo > m[0]) {
                            next.add(new int[]{m[0], hlo - 1});
                        }
                        if (hhi < m[1]) {
                            next.add(new int[]{hhi + 1, m[1]});
                        }
                    }
                }
                merged = next;
                if (merged.isEmpty()) {
                    return;
                }
            }
            for (int[] m : merged) {
                if (m[1] >= m[0]) {
                    out.add(m);
                }
            }
        }
    }

    public record TowerInfo(double x, double z, double baseRadius, double trunkRadius, double deckRadius,
                            double height, int topY, int[] deckTops) {
    }

    public record DeckInfo(double x, double z, int topBlock, double radius, int level) {
    }

    public record SupportInfo(double x, double z, double radius) {
    }

    public static final class Site {
        public final long cellX;
        public final long cellZ;
        public final boolean forced;
        public final double centerX;
        public final double centerZ;
        public final int groundY;
        public final int waterY;
        public final double scale;
        public final double reach;
        public final double influenceRadius;
        public final double basinRadius;
        public final double plazaRadius;
        public final double zoneRadius;
        public final double entryAngle;
        final PrimitiveSculpt.Prim[] prims;
        final PrimitiveSculpt.Cut[] cuts;
        final OasisSdf sdf;
        public final Pad[] pads;
        public final PondLobe[] pondLobes;
        public final Shell[] shells;
        public final Canopy canopy;
        public final TowerInfo[] towers;
        public final DeckInfo[] decks;
        public final SupportInfo[] supports;
        public final double[] pathX;
        public final double[] pathZ;
        public final double pathHalfWidth;
        public final double fallX;
        public final double fallZ;
        public final int fallTopY;
        public final int topEstimate;
        public final int peakStartY;
        public final double warpAmp;
        public final double wxPhase;
        public final double wzPhase;

        Site(long cellX, long cellZ, boolean forced, double centerX, double centerZ, int groundY, double scale,
             double reach, double influenceRadius, double basinRadius, double plazaRadius, double zoneRadius,
             double entryAngle,
             PrimitiveSculpt.Prim[] prims, PrimitiveSculpt.Cut[] cuts, OasisSdf sdf, Pad[] pads, PondLobe[] pondLobes,
             Shell[] shells, Canopy canopy, TowerInfo[] towers, DeckInfo[] decks, SupportInfo[] supports, double[] pathX,
             double[] pathZ, double pathHalfWidth, double fallX, double fallZ, int fallTopY, int topEstimate,
             int peakStartY, double warpAmp, double wxPhase, double wzPhase) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.forced = forced;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.groundY = groundY;
            this.waterY = groundY;
            this.scale = scale;
            this.reach = reach;
            this.influenceRadius = influenceRadius;
            this.basinRadius = basinRadius;
            this.plazaRadius = plazaRadius;
            this.zoneRadius = zoneRadius;
            this.entryAngle = entryAngle;
            this.prims = prims;
            this.cuts = cuts;
            this.sdf = sdf;
            this.pads = pads;
            this.pondLobes = pondLobes;
            this.shells = shells;
            this.canopy = canopy;
            this.towers = towers;
            this.decks = decks;
            this.supports = supports;
            this.pathX = pathX;
            this.pathZ = pathZ;
            this.pathHalfWidth = pathHalfWidth;
            this.fallX = fallX;
            this.fallZ = fallZ;
            this.fallTopY = fallTopY;
            this.topEstimate = topEstimate;
            this.peakStartY = peakStartY;
            this.warpAmp = warpAmp;
            this.wxPhase = wxPhase;
            this.wzPhase = wzPhase;
        }

        public int primCount() {
            return this.prims.length;
        }

        public int cutCount() {
            return this.cuts.length;
        }

        public int padCount() {
            return this.pads.length;
        }

        public boolean inInfluence(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            return dx * dx + dz * dz <= this.influenceRadius * this.influenceRadius;
        }

        /** Normalised pond distance (&lt; 1 inside the water, 1 at the nominal shore). */
        public double pondQ(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double best = Double.MAX_VALUE;
            for (PondLobe lobe : this.pondLobes) {
                double q = lobe.q(dx - lobe.ox, dz - lobe.oz);
                if (q < best) {
                    best = q;
                }
            }
            return best;
        }

        public int pondDepth(double q) {
            double t = clamp((1.0 - q) / 0.85, 0.0, 1.0);
            return 1 + (int) Math.floor(t * 3.4 + 0.2);
        }

        public double pathDistance(double px, double pz) {
            double best = Double.MAX_VALUE;
            for (int i = 0; i < this.pathX.length - 1; i++) {
                double ax = this.pathX[i];
                double az = this.pathZ[i];
                double bx = this.pathX[i + 1];
                double bz = this.pathZ[i + 1];
                double vx = bx - ax;
                double vz = bz - az;
                double len2 = vx * vx + vz * vz;
                double t = len2 <= 1.0e-9 ? 0.0 : clamp(((px - ax) * vx + (pz - az) * vz) / len2, 0.0, 1.0);
                double qx = ax + vx * t;
                double qz = az + vz * t;
                double d = Math.hypot(px - qx, pz - qz);
                if (d < best) {
                    best = d;
                }
            }
            return best;
        }
    }

    public static final class ColumnPlan {
        public final int groundY;
        public final int topSolid;
        public final int waterLevel;
        public final int[] spanLow;
        public final int[] spanHigh;
        public final byte[] spanKind;
        public final boolean pond;
        public final boolean basin;
        public final boolean plaza;
        public final boolean path;
        public final boolean exposedRock;
        public final int surfaceMaterial;
        public final int fillMaterial;
        public final int sandMaterial;
        public final int sandCapDepth;

        ColumnPlan(int groundY, int topSolid, int waterLevel, int[] spanLow, int[] spanHigh, byte[] spanKind,
                   boolean pond, boolean basin, boolean plaza, boolean path, boolean exposedRock, int surfaceMaterial,
                   int fillMaterial, int sandMaterial, int sandCapDepth) {
            this.groundY = groundY;
            this.topSolid = topSolid;
            this.waterLevel = waterLevel;
            this.spanLow = spanLow;
            this.spanHigh = spanHigh;
            this.spanKind = spanKind;
            this.pond = pond;
            this.basin = basin;
            this.plaza = plaza;
            this.path = path;
            this.exposedRock = exposedRock;
            this.surfaceMaterial = surfaceMaterial;
            this.fillMaterial = fillMaterial;
            this.sandMaterial = sandMaterial;
            this.sandCapDepth = sandCapDepth;
        }

        public boolean hasSpans() {
            return this.spanLow.length > 0;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Site lookup / placement
    // ---------------------------------------------------------------------------------------------

    public Site siteAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<Site> cached = this.siteCache.get(key);
        if (cached == null) {
            if (this.siteCache.size() > CACHE_LIMIT) {
                this.siteCache.clear();
            }
            cached = Optional.ofNullable(this.computeSite(cellX, cellZ));
            this.siteCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    /** Finds the site whose centre is nearest to the query point, searching at most maxCellRadius grid cells. */
    public Site nearestSite(int x, int z, int maxCellRadius) {
        int baseCellX = Math.floorDiv(x, SITE_CELL);
        int baseCellZ = Math.floorDiv(z, SITE_CELL);
        Site best = null;
        double bestD = Double.MAX_VALUE;
        int limit = Math.max(0, maxCellRadius);
        for (int r = 0; r <= limit; r++) {
            for (int cx = baseCellX - r; cx <= baseCellX + r; cx++) {
                for (int cz = baseCellZ - r; cz <= baseCellZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseCellX) != r && Math.abs(cz - baseCellZ) != r) {
                        continue;
                    }
                    Site site = this.siteAt(cx, cz);
                    if (site == null) {
                        continue;
                    }
                    double d = Math.hypot(site.centerX - x, site.centerZ - z);
                    if (d < bestD) {
                        bestD = d;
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

    public Site nearestSite(double x, double z) {
        int baseCellX = Math.floorDiv((int) Math.floor(x), SITE_CELL);
        int baseCellZ = Math.floorDiv((int) Math.floor(z), SITE_CELL);
        Site best = null;
        double bestD = Double.MAX_VALUE;
        for (int r = 0; r <= 2; r++) {
            for (int cx = baseCellX - r; cx <= baseCellX + r; cx++) {
                for (int cz = baseCellZ - r; cz <= baseCellZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseCellX) != r && Math.abs(cz - baseCellZ) != r) {
                        continue;
                    }
                    Site site = siteAt(cx, cz);
                    if (site != null) {
                        double d = Math.hypot(site.centerX - x, site.centerZ - z);
                        if (d < bestD) {
                            bestD = d;
                            best = site;
                        }
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    public Site activeSite(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        int cx0 = Math.floorDiv((int) Math.floor(x - MAX_INFLUENCE - 2), SITE_CELL);
        int cx1 = Math.floorDiv((int) Math.ceil(x + MAX_INFLUENCE + 2), SITE_CELL);
        int cz0 = Math.floorDiv((int) Math.floor(z - MAX_INFLUENCE - 2), SITE_CELL);
        int cz1 = Math.floorDiv((int) Math.ceil(z + MAX_INFLUENCE + 2), SITE_CELL);
        Site best = null;
        double bestD = Double.MAX_VALUE;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                Site site = siteAt(cx, cz);
                if (site != null && site.inInfluence(px, pz)) {
                    double d = Math.hypot(px - site.centerX, pz - site.centerZ);
                    if (d < bestD) {
                        bestD = d;
                        best = site;
                    }
                }
            }
        }
        return best;
    }

    private Site computeSite(long cellX, long cellZ) {
        if (this.singleSite) {
            if (cellX != 0 || cellZ != 0) {
                return null;
            }
            Random rng = new Random(mix(mix(this.seed, SITE_SALT, 0L, 0L), 0x51A7517EL, 0L, 0L));
            return new SiteBuilder(cellX, cellZ, 8.0, 8.0, 1.02, false, rng).build();
        }
        boolean anchor = BiomeBorderField.isAnchorWorld();
        if (anchor) {
            AnchorLayout layout = BiomeBorderField.anchorLayout();
            if (layout == null) {
                return null;
            }
            double[] forced = layout.forcedOasis();
            if (forced == null) {
                return null;
            }
            long fcx = Math.floorDiv((long) Math.floor(forced[0]), SITE_CELL);
            long fcz = Math.floorDiv((long) Math.floor(forced[1]), SITE_CELL);
            if (fcx != cellX || fcz != cellZ) {
                return null;
            }
            double avail = layout.fitRadius(forced[0], forced[1]);
            double scale = clamp((avail - 4.0) / 95.0, 0.30, 1.04);
            Random rng = new Random(mix(mix(this.seed, SITE_SALT, cellX, cellZ), 0x51A70A51L, 0L, 0L));
            Site site = new SiteBuilder(cellX, cellZ, forced[0], forced[1], scale, true, rng).build();
            if (site == null) {
                return null;
            }
            // Refuse a forced site that would be sliced by its biome border: shrink once and retry.
            if (site.reach + 7.0 * site.scale > avail && scale > 0.30) {
                double fit = Math.max(0.30, ((avail - 4.0) * 0.90) / 95.0);
                Site fitted = new SiteBuilder(cellX, cellZ, forced[0], forced[1], Math.min(scale, fit), true,
                    new Random(mix(mix(this.seed, SITE_SALT, cellX, cellZ), 0x51A70A51L, 0L, 0L))).build();
                if (fitted != null) {
                    return fitted;
                }
            }
            return site;
        }
        Random rng = new Random(mix(mix(this.seed, SITE_SALT, cellX, cellZ), 0x6F1A2B3CL, 0L, 0L));
        if (rng.nextDouble() > SITE_CHANCE) {
            return null;
        }
        boolean combined = this.borderGrid > 0;
        int attempts = combined ? 8 : 4;
        for (int attempt = 0; attempt < attempts; attempt++) {
            double margin = combined ? 150.0 : 110.0;
            double cx = cellX * SITE_CELL + margin + rng.nextDouble() * (SITE_CELL - 2.0 * margin);
            double cz = cellZ * SITE_CELL + margin + rng.nextDouble() * (SITE_CELL - 2.0 * margin);
            double scale = 1.0 + 0.14 * rng.nextDouble();
            double pre = (CANONICAL_REACH + 14.0) * scale;
            if (combined) {
                if (!this.centerInArchBiome(cx, cz)) {
                    rng.nextDouble();
                    continue;
                }
                if (!BiomeBorderField.withinBorderClearance(cx, cz, this.borderGrid, pre + 10.0)) {
                    rng.nextDouble();
                    continue;
                }
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - pre), (int) Math.floor(cz - pre),
                    (int) Math.ceil(cx + pre), (int) Math.ceil(cz + pre))) {
                    continue;
                }
            }
            if (combined && this.overlapsOcean(cx, cz, pre)) {
                continue;
            }
            Site site = new SiteBuilder(cellX, cellZ, cx, cz, scale, false, rng).build();
            if (site == null) {
                continue;
            }
            if (combined) {
                if (!BiomeBorderField.withinBorderClearance(cx, cz, this.borderGrid, site.influenceRadius + 8.0)) {
                    continue;
                }
                if (this.overlapsHigherPriorityRoute((int) Math.floor(cx - site.influenceRadius),
                    (int) Math.floor(cz - site.influenceRadius),
                    (int) Math.ceil(cx + site.influenceRadius), (int) Math.ceil(cz + site.influenceRadius))) {
                    continue;
                }
            }
            if (combined && this.overlapsOcean(cx, cz, site.influenceRadius)) {
                continue;
            }
            return site;
        }
        return null;
    }

    private boolean centerInArchBiome(double cx, double cz) {
        int count = BiomeBorderField.biomeCount();
        int idx = BiomeBorderField.archIndex();
        if (count <= 1 || idx < 0 || idx >= count) {
            return false;
        }
        return BiomeBorderField.lowBiomeIndexAt(cx, cz, this.borderGrid, count) == idx
            || BiomeBorderField.biomeIndexAt(cx, cz, this.borderGrid, count) == idx;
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
        if (VolcanoField.combinedRidgeCoreIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (MountainsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (FlowerCaveField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        if (FloatingIslandsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ)) {
            return true;
        }
        return PlainsField.combinedFeatureIntersects(this.seed, minX, minZ, maxX, maxZ);
    }

    private boolean overlapsOcean(double cx, double cz, double radius) {
        int ix = (int) Math.floor(cx);
        int iz = (int) Math.floor(cz);
        if (FloatingIslandsField.combinedWaterLevel(this.seed, ix, iz) != Integer.MIN_VALUE
            || FloatingIslandsField.combinedOceanWeight(this.seed, ix, iz) > 0.0) {
            return true;
        }
        double[] fractions = {0.55, 0.85, 1.0};
        for (double f : fractions) {
            double r = radius * f;
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8.0;
                int x = (int) Math.floor(cx + Math.cos(a) * r);
                int z = (int) Math.floor(cz + Math.sin(a) * r);
                if (FloatingIslandsField.combinedWaterLevel(this.seed, x, z) != Integer.MIN_VALUE
                    || FloatingIslandsField.combinedOceanWeight(this.seed, x, z) > 0.0) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning (terrain + structure spans)
    // ---------------------------------------------------------------------------------------------

    public ColumnPlan planColumn(Site site, int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double dx = px - site.centerX;
        double dz = pz - site.centerZ;
        double dist = Math.hypot(dx, dz);
        ArchDesertField.ColumnPlan basePlan = this.base.planColumn(x, z, List.of());

        // Organic, noise-perturbed plaza footprint instead of a perfect material/height circle.
        double edgeN = 0.60 * this.noise.noise2(px * 0.050 + 11.2, pz * 0.050 - 5.8)
            + 0.28 * this.noise.noise2(px * 0.130 - 3.7, pz * 0.130 + 8.1)
            + 0.12 * this.noise.noise2(px * 0.290 + 9.1, pz * 0.290 - 4.6);
        double plazaEdgeR = site.plazaRadius * (1.02 + 0.085 * edgeN);
        boolean basin = dist <= site.basinRadius;
        boolean plaza = dist <= plazaEdgeR;
        double pathDist = site.pathDistance(px, pz);
        boolean path = !basin && pathDist <= site.pathHalfWidth;
        double blendFrom = plazaEdgeR;
        double blendTo = site.influenceRadius;
        double w = dist <= blendFrom ? 1.0 : (dist >= blendTo ? 0.0 : smoothstep(blendTo, blendFrom, dist));
        if (path) {
            // The entry track stays level inside the influence blend.
            double corridor = clamp(1.0 - (pathDist - site.pathHalfWidth) / 2.5, 0.0, 1.0);
            w = Math.max(w, corridor);
        }
        // Organic terraced plaza shelves inside the footprint; outside they blend smoothly into the dunes.
        double baseH = this.base.baseHeight(x, z);
        int localGround = this.localGroundTop(site.centerX, site.centerZ, site.groundY, site.scale, px, pz);
        double height = baseH + (localGround - baseH) * w;
        int topSolid;
        int waterLevel = Integer.MIN_VALUE;
        boolean pond = false;
        int surfaceMaterial = 0;
        int fillMaterial = SANDSTONE;
        boolean exposedRock = false;
        int sandMaterial = basePlan.sandMaterial();
        int sandCapDepth = basePlan.sandCapDepth();

        if (plaza) {
            topSolid = localGround;
            double q = site.pondQ(px, pz);
            if (basin) {
                pond = q < 1.0;
                if (pond) {
                    int depth = site.pondDepth(q);
                    topSolid = site.waterY - depth;
                    waterLevel = site.waterY;
                    surfaceMaterial = depth >= 3 ? CLAY : SAND;
                    fillMaterial = depth >= 2 ? CLAY : SAND;
                } else {
                    surfaceMaterial = this.basinSurfaceMaterial(site, x, z, q, path);
                    fillMaterial = switch (surfaceMaterial) {
                        case MOSS -> DIRT;
                        case RED_SAND -> RED_SANDSTONE;
                        default -> SANDSTONE;
                    };
                }
            } else if (path) {
                surfaceMaterial = this.pathSurfaceMaterial(x, z);
                fillMaterial = surfaceMaterial == RED_SAND ? RED_SANDSTONE : SANDSTONE;
            } else {
                surfaceMaterial = this.plazaSurfaceMaterial(x, z);
                fillMaterial = surfaceMaterial == RED_SAND ? RED_SANDSTONE
                    : (surfaceMaterial == MOSS ? DIRT : SANDSTONE);
            }
            exposedRock = false;
        } else {
            topSolid = (int) Math.floor(height);
            exposedRock = basePlan.exposedRock() && !path;
            if (path) {
                surfaceMaterial = this.pathSurfaceMaterial(x, z);
                fillMaterial = surfaceMaterial == RED_SAND ? RED_SANDSTONE : SANDSTONE;
                sandCapDepth = 0;
            } else {
                surfaceMaterial = basePlan.sandMaterial();
                fillMaterial = SANDSTONE;
            }
        }
        if (waterLevel == Integer.MIN_VALUE && topSolid < 0) {
            topSolid = 0;
        }

        // Structure spans (only above terrain/water surface).
        int groundTop = waterLevel == Integer.MIN_VALUE ? topSolid : Math.max(topSolid, waterLevel);
        List<int[]> rawRock = new ArrayList<>();
        if (site.sdf != null && dist <= site.reach + 10.0) {
            site.sdf.evaluate(px, pz, this.noise, site.warpAmp, site.wxPhase, site.wzPhase, groundTop, rawRock);
        }
        // Pads (decks, bridge decks, stair pads, connectors) are carved into the smooth SDF rock as flat walkable
        // floors with guaranteed headroom above them. Structural cores (tower trunks, pillar/support columns) are
        // never carved away, so upper towers/canopies stay attached while balconies/galleries open around them.
        boolean structuralCore = false;
        for (TowerInfo t : site.towers) {
            if (Math.hypot(px - t.x(), pz - t.z()) <= t.trunkRadius() * 1.10 + 0.35 * site.scale) {
                structuralCore = true;
                break;
            }
        }
        if (!structuralCore) {
            for (SupportInfo sp : site.supports) {
                if (Math.hypot(px - sp.x(), pz - sp.z()) <= sp.radius() * 0.98) {
                    structuralCore = true;
                    break;
                }
            }
        }
        List<int[]> shellSpans = new ArrayList<>();
        int[] scratch = new int[2];
        int[] scratch2 = new int[2];
        int rampTop = Integer.MIN_VALUE;
        for (Shell shell : site.shells) {
            if (shell.eval(px, pz, scratch)) {
                // Prune tiny detached shell islands (1-4 blocks left between erosion holes / near edges).
                int neighbours = 0;
                if (shell.eval(px + 1.0, pz, scratch2)) neighbours++;
                if (shell.eval(px - 1.0, pz, scratch2)) neighbours++;
                if (shell.eval(px, pz + 1.0, scratch2)) neighbours++;
                if (shell.eval(px, pz - 1.0, scratch2)) neighbours++;
                if (shell.eval(px + 2.0, pz, scratch2)) neighbours++;
                if (shell.eval(px - 2.0, pz, scratch2)) neighbours++;
                if (shell.eval(px, pz + 2.0, scratch2)) neighbours++;
                if (shell.eval(px, pz - 2.0, scratch2)) neighbours++;
                if (neighbours < 4) {
                    continue;
                }
                int lo = Math.max(groundTop + 1, scratch[0]);
                int hi = scratch[1];
                if (hi >= lo) {
                    shellSpans.add(new int[]{lo, hi, KIND_SHELL});
                    if (hi > rampTop) {
                        rampTop = hi;
                    }
                }
            }
        }
        List<int[]> padSpans = new ArrayList<>();
        List<int[]> carveIntervals = new ArrayList<>();
        int maxWalkTop = rampTop;
        int maxStairTop = Integer.MIN_VALUE;
        for (Pad pad : site.pads) {
            double pdx = px - pad.cx;
            double pdz = pz - pad.cz;
            if (pdx * pdx + pdz * pdz > (pad.boundRadius + 1.0) * (pad.boundRadius + 1.0)) {
                continue;
            }
            if (pad.contains(px, pz)) {
                int lo = pad.lowBlock();
                if (lo <= groundTop) {
                    lo = groundTop + 1;
                }
                if (lo <= pad.topBlock) {
                    // A descending ramp's corridor always wins over an overhanging deck floor: skip the deck pad
                    // slice here so the ramp remains a continuous walkable slope instead of creating a 2+ block step.
                    if (rampTop != Integer.MIN_VALUE && pad.kind == KIND_DECK
                        && pad.topBlock > rampTop && pad.topBlock <= rampTop + 4) {
                        continue;
                    }
                    padSpans.add(new int[]{lo, pad.topBlock, pad.kind});
                    if (pad.topBlock > maxWalkTop) {
                        maxWalkTop = pad.topBlock;
                    }
                    if (pad.kind == KIND_STAIR && pad.topBlock > maxStairTop) {
                        maxStairTop = pad.topBlock;
                    }
                }
            }
        }
        if (!structuralCore && maxWalkTop != Integer.MIN_VALUE) {
            carveIntervals.add(new int[]{maxWalkTop + 1, maxWalkTop + 4});
        }
        if (maxStairTop != Integer.MIN_VALUE) {
            // Stair treads must cut headroom through any higher deck pad / rock / support overhanging the spiral.
            carveIntervals.add(new int[]{maxStairTop + 1, maxStairTop + 3});
        }
        // Union rock, pad floors and ramp shells first; walkable headroom is carved afterwards so rock/canopy
        // overhangs never close a walkable corridor.
        List<int[]> carvedRock = rawRock;
        List<int[]> all = new ArrayList<>(carvedRock.size() + padSpans.size() + shellSpans.size());
        for (int[] s : carvedRock) {
            all.add(new int[]{s[0], s[1], KIND_ROCK});
        }
        for (int[] p : padSpans) {
            all.add(new int[]{p[0], p[1], p[2]});
        }
        for (int[] sh : shellSpans) {
            all.add(new int[]{sh[0], sh[1], sh[2]});
        }
        all.sort((a, b) -> Integer.compare(a[0], b[0]));
        int count = all.size();
        int[] lows = new int[count];
        int[] highs = new int[count];
        byte[] kinds = new byte[count];
        int m = 0;
        for (int[] s : all) {
            if (m > 0 && s[0] <= highs[m - 1] + 1) {
                if (s[1] > highs[m - 1]) {
                    highs[m - 1] = s[1];
                    if (s[2] != KIND_ROCK) {
                        kinds[m - 1] = (byte) s[2];
                    }
                } else if (s[1] == highs[m - 1] && s[2] != KIND_ROCK) {
                    kinds[m - 1] = (byte) s[2];
                }
            } else {
                lows[m] = s[0];
                highs[m] = s[1];
                kinds[m] = (byte) s[2];
                m++;
            }
        }
        int[] lowArr = new int[m];
        int[] highArr = new int[m];
        byte[] kindArr = new byte[m];
        System.arraycopy(lows, 0, lowArr, 0, m);
        System.arraycopy(highs, 0, highArr, 0, m);
        System.arraycopy(kinds, 0, kindArr, 0, m);
        if (!carveIntervals.isEmpty() && m > 0) {
            List<int[]> spans = new ArrayList<>(m);
            for (int i = 0; i < m; i++) {
                spans.add(new int[]{lowArr[i], highArr[i], kindArr[i]});
            }
            for (int[] cv : carveIntervals) {
                int clo = cv[0];
                int chi = cv[1];
                List<int[]> next = new ArrayList<>(spans.size() + 2);
                for (int[] sp : spans) {
                    if (chi < sp[0] || clo > sp[1]) {
                        next.add(sp);
                    } else {
                        if (clo > sp[0]) {
                            next.add(new int[]{sp[0], clo - 1, sp[2]});
                        }
                        if (chi < sp[1]) {
                            next.add(new int[]{chi + 1, sp[1], sp[2]});
                        }
                    }
                }
                spans = next;
                if (spans.isEmpty()) {
                    break;
                }
            }
            lowArr = new int[spans.size()];
            highArr = new int[spans.size()];
            kindArr = new byte[spans.size()];
            for (int i = 0; i < spans.size(); i++) {
                lowArr[i] = spans.get(i)[0];
                highArr[i] = spans.get(i)[1];
                kindArr[i] = (byte) spans.get(i)[2];
            }
        }
        return new ColumnPlan(site.groundY, topSolid, waterLevel, lowArr, highArr, kindArr, pond, basin, plaza, path,
            exposedRock, surfaceMaterial, fillMaterial, sandMaterial, sandCapDepth);
    }

    /**
     * Organic terraced ground height inside the Oasis footprint. The pond/basin core stays at {@code groundY};
     * outward there are broad uneven sandstone shelves (1-2 block steps, wide gentle ramps) instead of one huge
     * perfectly flat plaza disc.
     */
    private int localGroundTop(double cx, double cz, int groundY, double scale, double px, double pz) {
        double dist = Math.hypot(px - cx, pz - cz);
        double basinR = 26.0 * scale;
        double n1 = this.noise.noise2(px * 0.032 + 17.3, pz * 0.032 - 8.1);
        double n2 = this.noise.noise2(px * 0.078 - 4.2, pz * 0.078 + 9.6);
        double n3 = this.noise.noise2(px * 0.19 + 2.7, pz * 0.19 - 5.3);
        if (dist <= basinR * 0.90) {
            return groundY;
        }
        // Follow the natural desert dune height outside the damp pond basin; only a subtle organic dune
        // undulation and damp rim bumps remain. No raised circular plateau / stepped ring around the oasis.
        double baseH = this.base.baseHeight((int) Math.floor(px), (int) Math.floor(pz));
        double dune = (0.55 + 0.45 * scale) * (0.55 * n1 + 0.30 * n2 + 0.15 * n3);
        double target = baseH + dune;
        double blend = smoothstep(basinR * 0.90, basinR * 1.75 + 7.0 + 4.0 * n2, dist);
        double h = groundY + (target - groundY) * blend;
        // Keep the pond rim at/above water level on low sides; the correction fades organically outward so
        // it never reads as a circular ring.
        double shore = 1.0 - smoothstep(basinR * 1.00, basinR * 1.45 + 5.0 * n1, dist);
        if (h < groundY) {
            h += (groundY - h) * shore;
        }
        double bumps = 0.65 * smoothstep(basinR * 0.90, basinR * 1.10, dist)
            * (1.0 - smoothstep(basinR * 1.25, basinR * 1.70, dist)) * (0.5 + 0.5 * n2);
        return (int) Math.floor(h + bumps);
    }

    private int plazaSurfaceMaterial(int x, int z) {
        double n = 0.55 * this.noise.noise2(x * 0.065 + 3.1, z * 0.065 - 8.4)
            + 0.30 * this.noise.noise2(x * 0.15 - 6.2, z * 0.15 + 4.9)
            + 0.15 * this.noise.noise2(x * 0.31 + 9.7, z * 0.31 - 2.1);
        if (n > 0.52) {
            return SMOOTH_SANDSTONE;
        }
        return n > -0.10 ? SAND : RED_SAND;
    }

    private int basinSurfaceMaterial(Site site, int x, int z, double q, boolean path) {
        if (q < 1.16) {
            // Sandy/clay shore hugging the pond.
            return q < 1.08 ? CLAY : SAND;
        }
        if (path) {
            return this.pathSurfaceMaterial(x, z);
        }
        // Damp moss only hugs the moist rim right around the pond/basin; the rest stays dry sand/red sand.
        double n = 0.55 * this.noise.noise2(x * 0.075 + 13.7, z * 0.075 - 4.2)
            + 0.30 * this.noise.noise2(x * 0.17 - 8.1, z * 0.17 + 6.4)
            + 0.15 * this.noise.noise2(x * 0.34 + 2.2, z * 0.34 - 9.9);
        double wet = clamp(1.62 - q, 0.0, 1.0);
        if (wet > 0.08 && n + 0.28 * wet > 0.18) {
            return MOSS;
        }
        if (q < 1.28 && n < -0.18) {
            return CLAY;
        }
        return n > 0.05 ? SAND : RED_SAND;
    }

    private int pathSurfaceMaterial(int x, int z) {
        double n = this.noise.noise2(x * 0.13 + 4.1, z * 0.13 - 2.7);
        if (n > 0.28) {
            return SMOOTH_SANDSTONE;
        }
        if (n < -0.30) {
            return RED_SAND;
        }
        return SAND;
    }

    /** Terrain material for a column plan created by {@link #planColumn(Site, int, int)}. */
    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y > plan.topSolid) {
            if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
                return WATER;
            }
            return AIR;
        }
        if (y <= MIN_Y + 3 && this.isBedrock(x, y, z)) {
            return BEDROCK;
        }
        if (y < 28) {
            return STONE;
        }
        int depth = plan.topSolid - y;
        if (plan.pond) {
            if (depth == 0) {
                return plan.surfaceMaterial;
            }
            if (depth <= 1) {
                return SAND;
            }
            if (depth <= 3) {
                return SANDSTONE;
            }
            return this.base.strataMaterial(x, y, z);
        }
        if (plan.basin) {
            if (depth == 0) {
                return plan.surfaceMaterial;
            }
            if (depth <= 2) {
                return plan.fillMaterial;
            }
            if (depth <= 4) {
                return SANDSTONE;
            }
            return this.base.strataMaterial(x, y, z);
        }
        if (plan.plaza) {
            if (depth == 0) {
                return plan.surfaceMaterial;
            }
            if (depth <= 2) {
                return plan.fillMaterial;
            }
            if (depth <= 4) {
                return SANDSTONE;
            }
            return this.base.strataMaterial(x, y, z);
        }
        if (plan.path) {
            if (depth == 0) {
                return plan.surfaceMaterial;
            }
            if (depth <= 2) {
                return plan.surfaceMaterial == SMOOTH_SANDSTONE ? SANDSTONE : RED_SANDSTONE;
            }
            if (depth <= 4) {
                return SANDSTONE;
            }
            return this.base.strataMaterial(x, y, z);
        }
        if (plan.exposedRock) {
            return this.base.strataMaterial(x, y, z);
        }
        if (depth < plan.sandCapDepth) {
            return plan.sandMaterial;
        }
        return this.base.strataMaterial(x, y, z);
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

    private static final int[] OASIS_BANDS = {
        RED_SANDSTONE, RED_SANDSTONE, RED_SANDSTONE, RED_SANDSTONE,
        SMOOTH_RED_SANDSTONE, SMOOTH_RED_SANDSTONE,
        SANDSTONE, SANDSTONE, SANDSTONE,
        RED_SANDSTONE, RED_SANDSTONE, RED_SANDSTONE,
        CUT_RED_SANDSTONE, SMOOTH_RED_SANDSTONE, SMOOTH_RED_SANDSTONE,
        SANDSTONE, SMOOTH_SANDSTONE,
        RED_SANDSTONE, RED_SANDSTONE, RED_SANDSTONE
    };

    /** Red/orange-dominant layered sandstone bands for the Oasis rock body (thin pale strata as accents). */
    private int structureStrata(int x, int y, int z) {
        double band = y
            + 2.9 * this.noise.noise2(x * 0.0115 + 3.7, z * 0.0115 - 5.2)
            + 0.9 * this.noise.noise2(x * 0.040 - 7.3, z * 0.040 + 4.6);
        int idx = Math.floorMod((int) Math.floor(band), OASIS_BANDS.length);
        return OASIS_BANDS[idx];
    }

    /** Material of a structure span block at {@code y} between {@code lo..hi} of the given span kind. */
    public int structureMaterial(Site site, int x, int y, int z, int lo, int hi, byte kind) {
        boolean top = y == hi;
        if (top) {
            if (kind == KIND_DECK || kind == KIND_BRIDGE || kind == KIND_SHELF || kind == KIND_SHELL) {
                // Walkable decks/bridges/shelves/ramp tops: natural pale smooth sandstone paving (no checkerboard).
                double n = this.noise.noise2(x * 0.09 + 21.3, z * 0.09 - 7.7);
                return n > 0.10 ? SMOOTH_SANDSTONE : SANDSTONE;
            }
            if (kind == KIND_STAIR) {
                return (this.noise.noise2(x * 0.12, z * 0.12) > 0.15) ? SMOOTH_SANDSTONE : RED_SANDSTONE;
            }
            // Rock top: bright red-orange sand caps on high peaks, striated red sandstone elsewhere.
            if (y >= site.peakStartY) {
                return (this.noise.noise2(x * 0.16 + 3.0, z * 0.16 - 2.0) > -0.15) ? RED_SAND : SMOOTH_RED_SANDSTONE;
            }
            return this.structureStrata(x, y, z);
        }
        int depth = hi - y;
        if (depth == 1 && (kind == KIND_DECK || kind == KIND_BRIDGE || kind == KIND_SHELF || kind == KIND_STAIR
            || kind == KIND_SHELL)) {
            // Thin smooth lip right under a walkable cap; the bulk below stays striped.
            return (this.noise.noise2(x * 0.08 + 4.0, z * 0.08 - 9.0) > 0.0)
                ? SMOOTH_RED_SANDSTONE : RED_SANDSTONE;
        }
        if (y <= lo + 1) {
            return (this.noise.noise2(x * 0.07 - 3.0, z * 0.07 + 6.0) > 0.1)
                ? RED_SANDSTONE : SMOOTH_RED_SANDSTONE;
        }
        return this.structureStrata(x, y, z);
    }

    // ---------------------------------------------------------------------------------------------
    // Site builder
    // ---------------------------------------------------------------------------------------------

    private final class SiteBuilder {
        /** Deferred deck pad specification (offset/distorted ring pads are built after bridge/stairs are known). */
        static final class DeckSpec {
            final int towerIndex;
            final double tx;
            final double tz;
            final double deckR;
            final double trunkRadius;
            final int topBlock;
            final int level;
            final boolean skyDeck;

            DeckSpec(int towerIndex, double tx, double tz, double deckR, double trunkRadius, int topBlock, int level,
                     boolean skyDeck) {
                this.towerIndex = towerIndex;
                this.tx = tx;
                this.tz = tz;
                this.deckR = deckR;
                this.trunkRadius = trunkRadius;
                this.topBlock = topBlock;
                this.level = level;
                this.skyDeck = skyDeck;
            }

            double basePadR(double scale) {
                return this.deckR + 4.1 * scale;
            }
        }

        final long cellX;
        final long cellZ;
        final double cx;
        final double cz;
        final double s;
        final boolean forced;
        final Random rng;
        final List<PrimitiveSculpt.Prim> prims = new ArrayList<>();
        final List<PrimitiveSculpt.Cut> cuts = new ArrayList<>();
        final OasisSdf sdf;
        final List<Pad> pads = new ArrayList<>();
        final List<PondLobe> lobes = new ArrayList<>();
        final List<TowerInfo> towers = new ArrayList<>();
        final List<TowerInfo> outerPillars = new ArrayList<>();
        final List<DeckInfo> decks = new ArrayList<>();
        final List<SupportInfo> supports = new ArrayList<>();
        final List<Shell> shells = new ArrayList<>();
        final List<Canopy.Dome> canopyDomes = new ArrayList<>();
        final List<Canopy.Saddle> canopySaddles = new ArrayList<>();
        final List<Canopy.Hole> canopyHoles = new ArrayList<>();
        Canopy canopy;
        final List<DeckSpec> deckSpecs = new ArrayList<>();
        final java.util.Map<Long, Double> landingAngles = new java.util.HashMap<>();
        final java.util.Map<Integer, Double> rampAngles = new java.util.HashMap<>();
        final java.util.Map<Integer, Double> outerPillarOffsets = new java.util.HashMap<>();
        final int gy;
        double entryAngle;
        double reach;
        int topEstimate;
        int maxTowerTop;
        double fallX, fallZ, fallAngle;
        int fallTopY;
        double pondBound;
        double warpAmp, wxPhase, wzPhase;

        SiteBuilder(long cellX, long cellZ, double cx, double cz, double scale, boolean forced, Random rng) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.cx = cx;
            this.cz = cz;
            this.s = scale;
            this.forced = forced;
            this.rng = rng;
            this.sdf = new OasisSdf(Math.max(1.35, Math.min(2.8, 2.2 * scale)), 0.22);
            this.gy = this.computeGroundY();
            this.entryAngle = rng.nextDouble() * Math.PI * 2.0;
            this.reach = 0.0;
            this.topEstimate = this.gy;
            this.maxTowerTop = this.gy;
        }

        int computeGroundY() {
            double sum = 0.0;
            int n = 0;
            double r = 24.0 * this.s;
            sum += base.baseHeight((int) Math.floor(cx), (int) Math.floor(cz));
            n++;
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4.0;
                sum += base.baseHeight((int) Math.floor(cx + Math.cos(a) * r), (int) Math.floor(cz + Math.sin(a) * r));
                n++;
            }
            return (int) Math.round(sum / n);
        }

        void trackReach(double px, double pz, double radius) {
            double d = Math.hypot(px - cx, pz - cz) + radius;
            if (d > reach) {
                reach = d;
            }
        }

        void addPrim(PrimitiveSculpt.Prim p, double boundRadius, double topY) {
            prims.add(p);
            sdf.addPrimitive(p);
            trackReach(p.cx, p.cz, boundRadius);
            if (topY > topEstimate) {
                topEstimate = (int) Math.ceil(topY);
            }
        }

        void addPad(double px, double pz, int topBlock, int thickness, double halfW, double halfL, double angle,
                    double power, byte kind) {
            addPad(px, pz, topBlock, thickness, halfW, halfL, angle, power, kind, 0.0, 0.0, 2.0, 5.0, 0.0, 0.0);
        }

        void addPad(double px, double pz, int topBlock, int thickness, double halfW, double halfL, double angle,
                    double power, byte kind, double lobeAmp, double lobeAmp2, double lobeFreq, double lobeFreq2,
                    double lobePhase, double lobePhase2) {
            Pad pad = new Pad(px, pz, topBlock, thickness, halfW, halfL, angle, power, kind,
                lobeAmp, lobeAmp2, lobeFreq, lobeFreq2, lobePhase, lobePhase2);
            pads.add(pad);
            trackReach(px, pz, pad.boundRadius);
            if (topBlock > topEstimate) {
                topEstimate = topBlock;
            }
        }

        boolean nearSupport(double x, double z, double radius) {
            for (SupportInfo sp : supports) {
                if (Math.hypot(x - sp.x(), z - sp.z()) < sp.radius() + radius + 1.0 * s) {
                    return true;
                }
            }
            return false;
        }

        void addCut(double x, double yBlockCenter, double z, double rx, double ry, double rz, double angle) {
            double maxR = Math.max(rx, Math.max(ry, rz));
            if (nearSupport(x, z, maxR)) {
                return;
            }
            PrimitiveSculpt.Cut cut = PrimitiveSculpt.cut(x, yBlockCenter - 0.5, z, rx, ry, rz, angle,
                rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0);
            cuts.add(cut);
            sdf.addCut(cut);
            trackReach(x, z, Math.max(rx, rz) * 1.25);
        }

        Site build() {
            double sc = this.s;
            this.warpAmp = 2.1 * sc;
            this.wxPhase = rng.nextDouble() * 360.0;
            this.wzPhase = rng.nextDouble() * 360.0;

            // Pond lobes (irregular union of two ellipses around the basin centre).
            double pa = rng.nextDouble() * Math.PI;
            double p1rx = (13.2 + 1.8 * rng.nextDouble()) * sc;
            double p1rz = (10.6 + 1.8 * rng.nextDouble()) * sc;
            this.lobes.add(new PondLobe((rng.nextDouble() * 2.0 - 1.0) * 1.5 * sc,
                (rng.nextDouble() * 2.0 - 1.0) * 1.5 * sc, p1rx, p1rz, pa,
                rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0));
            double a2 = pa + 1.2 + rng.nextDouble() * 1.4;
            double od = (6.2 + 2.4 * rng.nextDouble()) * sc;
            this.lobes.add(new PondLobe(Math.cos(a2) * od, Math.sin(a2) * od,
                (6.0 + 2.0 * rng.nextDouble()) * sc, (5.0 + 1.6 * rng.nextDouble()) * sc,
                rng.nextDouble() * Math.PI, rng.nextDouble() * Math.PI * 2.0,
                rng.nextDouble() * Math.PI * 2.0));
            for (PondLobe lobe : this.lobes) {
                this.pondBound = Math.max(this.pondBound, lobe.bound);
                trackReach(cx + lobe.ox, cz + lobe.oz, lobe.bound);
            }

            // Ring towers around the basin (D, E, A, B, C, F), leaving the entry gap around angle 0.
            double[] relAngles = {0.55, 1.45, 2.30, 3.18, 4.10, 5.65};
            double[] ringR = {43.0, 48.0, 34.0, 41.0, 46.0, 46.0};
            double[] baseR = {9.4, 8.6, 11.4, 9.6, 9.0, 7.6};
            double[] heights = {50.0 * V_SCALE, 44.0 * V_SCALE, 70.0 * V_SCALE, 54.0 * V_SCALE,
                46.0 * V_SCALE, 52.0 * V_SCALE};
            int[][] deckLevels = {{LV1, LV2}, {LV1, LV2}, {LV1, LV2, LV3}, {LV1, LV2}, {LV1, LV2}, {LV1}};
            // Per-tower vertical deck offsets (canonical blocks, scaled by site scale): bridges between towers
            // become inclined ramps/arches instead of a flat horizontal grid of beams.
            int[] deckShifts = {0, 3, 1, 4, -1, 2};

            for (int i = 0; i < relAngles.length; i++) {
                double ang = this.entryAngle + relAngles[i] + (rng.nextDouble() * 2.0 - 1.0) * 0.04;
                double rr = ringR[i] * sc * (0.96 + 0.08 * rng.nextDouble());
                double tx = cx + Math.cos(ang) * rr;
                double tz = cz + Math.sin(ang) * rr;
                this.buildTower(i, tx, tz, baseR[i], heights[i], deckLevels[i], deckShifts[i]);
            }

            // Spring pillar and waterfall shelf between towers A and B, standing at the pond shore.
            this.buildSpringPillar();

            // Three outer rock pillars carrying long high hanging bridges from tower upper decks (skyline arches).
            TowerInfo towerE = towers.get(1);
            TowerInfo towerD = towers.get(0);
            TowerInfo towerC = towers.get(4);
            double[] outer1 = this.buildOuterPillar(2.00, 66.0, 50.0 * V_SCALE, LV2 + 2, towerE.x(), towerE.z());
            double[] outer2 = this.buildOuterPillar(-0.45, 62.0, 48.0 * V_SCALE, LV2 - 2, towerD.x(), towerD.z());
            double[] outer3 = this.buildOuterPillar(4.75, 68.0, 44.0 * V_SCALE, LV2 + 1, towerC.x(), towerC.z());
            double holdE = towerE.trunkRadius() * 1.10 + 2.2 * sc;
            double holdD = towerD.trunkRadius() * 1.10 + 2.2 * sc;
            double holdC = towerC.trunkRadius() * 1.10 + 2.2 * sc;
            this.buildOuterBridge(towerE.x(), towerE.z(), outer1[0], outer1[1],
                towerE.deckTops()[1], (int) outer1[2], 1.0, holdE, 0.0, new double[]{0.30, 0.70});
            this.buildOuterBridge(towerD.x(), towerD.z(), outer2[0], outer2[1],
                towerD.deckTops()[1], (int) outer2[2], 1.0, holdD, 0.0, new double[]{0.18, 0.82});
            this.buildOuterBridge(towerC.x(), towerC.z(), outer3[0], outer3[1],
                towerC.deckTops()[1], (int) outer3[2], 0.95, holdC, 0.0, new double[]{0.30, 0.70});

            // Sky deck on tower F (+55) reachable by the high diagonal sky bridge from tower A.
            int deckSky = this.buildSkyDeck(towers.get(5));

            // Bridges between neighbouring towers at matching deck levels (L1 ring circuit + three higher spans);
            // per-tower deck offsets turn every span into a gently inclined curved connection.
            int[][] bridges = {
                {0, 1, 0}, {1, 2, 0}, {2, 3, 0}, {3, 4, 0}, {4, 5, 0},
                {0, 1, 1}, {2, 3, 1}, {3, 4, 1}
            };
            for (int[] b : bridges) {
                this.buildBridge(b[0], b[1], b[2]);
            }

            // Diagonal cross-center bridges: two randomized +28 spans crossing above the basin and one high
            // +42 sky bridge from tower A to the new F sky deck.
            int[][] crossPairs = {{0, 4}, {0, 3}, {1, 4}}; // D-C, D-B, E-C: all cross near the basin center
            int first = rng.nextInt(crossPairs.length);
            int second = (first + 1 + rng.nextInt(crossPairs.length - 1)) % crossPairs.length;
            int[][] picked = {crossPairs[first], crossPairs[second]};
            for (int[] pair : picked) {
                TowerInfo ta = towers.get(pair[0]);
                TowerInfo tb = towers.get(pair[1]);
                this.buildOuterBridge(ta.x(), ta.z(), tb.x(), tb.z(), ta.deckTops()[1], tb.deckTops()[1], 1.12,
                    ta.trunkRadius() * 1.10 + 2.2 * sc, tb.trunkRadius() * 1.10 + 2.2 * sc,
                    new double[]{0.18 + rng.nextDouble() * 0.05, 0.82 - rng.nextDouble() * 0.05});
            }
            TowerInfo towerA = towers.get(2);
            TowerInfo towerF = towers.get(5);
            this.buildOuterBridge(towerA.x(), towerA.z(), towerF.x(), towerF.z(),
                towerA.deckTops()[2], deckSky, 1.15,
                towerA.trunkRadius() * 1.10 + 2.2 * sc, towerF.trunkRadius() * 1.10 + 2.2 * sc,
                new double[]{0.14, 0.86});

            // Thick organic rock canopies (smooth dome/saddle blobs with lobed erosion holes) and climbable outward
            // ramp wings (ramp directions are recorded for deck pads).
            this.buildCanopies(picked);
            this.buildRampWings();

            // Spiral stairs on the towers that need them (D, A, B); phased after all bridges are known and with
            // landing angles chosen so offset deck rings still catch the stair tops. E and C use ramp wings.
            this.buildTowerStairs(0, towers.get(0));
            this.buildTowerStairs(2, towers.get(2));
            this.buildTowerStairs(3, towers.get(3));

            // Offset/distorted deck rings around towers and pillars (built after stairs/bridges/ramps are known).
            this.buildDeckGeometry();

            // Outer free-standing spires (silhouette ring, never blocking the entry path or the ramp wings).
            this.buildOuterSpires();

            // Cuts: big windows, clustered noise-eaten bites, scalloped shelf rims (pads stay intact).
            for (TowerInfo tower : towers) {
                this.addTowerCuts(tower);
            }
            for (TowerInfo pillar : outerPillars) {
                this.addTowerCuts(pillar);
            }
            for (DeckInfo deck : decks) {
                if (deck.level() > 0) {
                    this.addDeckRimCuts(deck);
                }
            }

            // Entry path polyline from the outer rim to the basin edge.
            double outerR = Math.max(reach * 0.86, 52.0 * sc);
            double innerR = 24.0 * sc;
            double startX = cx + Math.cos(entryAngle) * outerR;
            double startZ = cz + Math.sin(entryAngle) * outerR;
            double endX = cx + Math.cos(entryAngle + 0.22) * innerR;
            double endZ = cz + Math.sin(entryAngle + 0.22) * innerR;
            double midR = (outerR + innerR) * 0.5;
            double side = (rng.nextBoolean() ? 1.0 : -1.0) * (6.0 + 5.0 * rng.nextDouble()) * sc;
            double ctrlX = cx + Math.cos(entryAngle) * midR - Math.sin(entryAngle) * side;
            double ctrlZ = cz + Math.sin(entryAngle) * midR + Math.cos(entryAngle) * side;
            int samples = 24;
            double[] pathX = new double[samples + 1];
            double[] pathZ = new double[samples + 1];
            for (int i = 0; i <= samples; i++) {
                double t = i / (double) samples;
                double u = 1.0 - t;
                pathX[i] = u * u * startX + 2 * u * t * ctrlX + t * t * endX;
                pathZ[i] = u * u * startZ + 2 * u * t * ctrlZ + t * t * endZ;
            }
            double pathHalfWidth = 3.0 * sc;

            double basinR = 26.0 * sc;
            double plazaR = 84.0 * sc;
            double reachFinal = reach + 2.2 * sc;
            double influenceR = Math.max(reachFinal + 8.0 * sc, plazaR + 10.0 * sc);
            double zoneR = reachFinal + 7.0 * sc;
            if (topEstimate > maxTowerTop) {
                maxTowerTop = topEstimate;
            }
            int peakStart = gy + Math.max(8, (int) Math.round((maxTowerTop - gy) * 0.72));

            return new Site(cellX, cellZ, forced, cx, cz, gy, sc, reachFinal, influenceR, basinR, plazaR, zoneR,
                entryAngle, prims.toArray(new PrimitiveSculpt.Prim[0]), cuts.toArray(new PrimitiveSculpt.Cut[0]),
                this.sdf, pads.toArray(new Pad[0]), lobes.toArray(new PondLobe[0]), shells.toArray(new Shell[0]),
                this.canopy,
                towers.toArray(new TowerInfo[0]), decks.toArray(new DeckInfo[0]),
                supports.toArray(new SupportInfo[0]), pathX, pathZ, pathHalfWidth, fallX, fallZ, fallTopY,
                topEstimate, peakStart, warpAmp, wxPhase, wzPhase);
        }

        void buildTower(int index, double tx, double tz, double canonicalBaseR, double canonicalHeight,
                        int[] deckLevels, int deckShift) {
            double sc = this.s;
            double br = canonicalBaseR * sc * (0.95 + 0.10 * rng.nextDouble());
            int topH = Math.max(18, (int) Math.round(canonicalHeight * sc * (0.93 + 0.14 * rng.nextDouble())));
            double tr = br * 0.92;
            double deckR = br * 1.05;
            double phase = rng.nextDouble() * Math.PI * 2.0;
            double phase2 = rng.nextDouble() * Math.PI * 2.0;
            double ellipseAngle = rng.nextDouble() * 0.5 - 0.25;
            double leanX = (rng.nextDouble() * 2.0 - 1.0) * 0.016;
            double leanZ = (rng.nextDouble() * 2.0 - 1.0) * 0.016;
            int[] deckTops = new int[deckLevels.length];
            for (int i = 0; i < deckLevels.length; i++) {
                deckTops[i] = gy + Math.max(7, (int) Math.round((deckLevels[i] + deckShift) * sc));
            }

            // Massive main body: a truncated cone that either expands upward (flared crown) or tapers slightly,
            // ending high so the tower reads as a huge column with a smaller orange pinnacle, not a tall pine cone.
            double trunkTop = gy + topH * (0.80 + 0.05 * rng.nextDouble());
            double expand = 0.94 + 0.12 * rng.nextDouble();
            double topScale = 0.96 + 0.08 * rng.nextDouble();
            addPrim(PrimitiveSculpt.cone(tx, gy - Math.max(10.0, 16.0 * sc), tz, trunkTop, tr * topScale, tr * topScale * 0.94,
                expand, ellipseAngle, 0.35 * sc, 0.25 * sc, phase, phase2),
                tr * topScale * Math.max(1.0, expand) * 1.35 + topH * 0.01, trunkTop + 2.0 * sc);

            // Root swell ring (kept inside the stair ring so the spiral stair stays open from the ground up) plus
            // small organic root lobes around the base.
            addPrim(PrimitiveSculpt.cone(tx, gy - Math.max(10.0, 16.0 * sc), tz, gy + Math.min(topH * 0.24, 8.0 * sc * V_SCALE),
                tr * 0.97, tr * 0.93, 0.98, ellipseAngle, 0.25 * sc, 0.2 * sc, phase + 1.1, phase2 + 0.4),
                tr * 1.25, gy + 9.0 * sc * V_SCALE);
            for (int rb = 0; rb < 2; rb++) {
                double ra = rng.nextDouble() * Math.PI * 2.0;
                double ro = tr * (0.50 + 0.10 * rng.nextDouble());
                addPrim(PrimitiveSculpt.blob(tx + Math.cos(ra) * ro, gy + (2.2 + 1.5 * rng.nextDouble()) * sc,
                    tz + Math.sin(ra) * ro, br * (0.26 + 0.08 * rng.nextDouble()),
                    (3.0 + 1.6 * rng.nextDouble()) * sc, br * (0.24 + 0.08 * rng.nextDouble()), ra,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.12, (rng.nextDouble() * 2.0 - 1.0) * 0.12,
                    phase + 4.0 + rb, phase2 + 1.8 + rb), br * 0.55, gy + 7.0 * sc);
            }

            // Organic swelling bulge on one flank.
            double bulgeAng = rng.nextDouble() * Math.PI * 2.0;
            double bulgeR = tr * (0.92 + 0.28 * rng.nextDouble());
            double bulgeY = gy + topH * (0.26 + 0.20 * rng.nextDouble());
            addPrim(PrimitiveSculpt.blob(tx + Math.cos(bulgeAng) * tr * 0.62, bulgeY,
                tz + Math.sin(bulgeAng) * tr * 0.62, br * (0.42 + 0.18 * rng.nextDouble()),
                Math.max(2.4 * sc, topH * 0.13), br * (0.40 + 0.18 * rng.nextDouble()), bulgeAng,
                (rng.nextDouble() * 2.0 - 1.0) * 0.1, (rng.nextDouble() * 2.0 - 1.0) * 0.1,
                phase + 2.3, phase2 + 0.7), br * 0.85, bulgeY + topH * 0.16);

            // Main orange peak: a smaller wide-based cone emerging from the top of the column.
            double peakBottom = trunkTop - 2.0 * sc;
            double peakTop = gy + topH;
            double peakTopR = (1.1 + 0.5 * rng.nextDouble()) * sc;
            double peakScale = Math.max(2.2, (tr * 0.94) / peakTopR);
            addPrim(PrimitiveSculpt.cone(tx, peakBottom, tz, peakTop, peakTopR, peakTopR * 0.9, peakScale,
                ellipseAngle, (rng.nextDouble() * 2.0 - 1.0) * 0.75 * sc, (rng.nextDouble() * 2.0 - 1.0) * 0.6 * sc,
                phase + 0.4, phase2 + 2.1), tr * 1.4, peakTop + 1.5 * sc);
            int topY = (int) Math.ceil(peakTop + 1.0);
            maxTowerTop = Math.max(maxTowerTop, topY);
            topEstimate = Math.max(topEstimate, (int) Math.ceil(peakTop + 1.5 * sc));

            // Secondary smaller pinnacle beside the main peak on most towers.
            if (canonicalHeight > 36.0 && rng.nextDouble() < 0.72) {
                double a2 = rng.nextDouble() * Math.PI * 2.0;
                double off = tr * (0.36 + 0.26 * rng.nextDouble());
                double top2 = gy + topH * (0.90 + 0.08 * rng.nextDouble());
                double r2 = (0.7 + 0.35 * rng.nextDouble()) * sc;
                double sc2 = Math.max(2.0, (tr * 0.46) / r2);
                addPrim(PrimitiveSculpt.cone(tx + Math.cos(a2) * off, trunkTop - 2.0 * sc,
                    tz + Math.sin(a2) * off, top2, r2, r2 * 0.9, sc2, a2,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.5 * sc, (rng.nextDouble() * 2.0 - 1.0) * 0.5 * sc,
                    phase + 3.2, phase2 + 1.4), tr * 1.2, top2 + 1.0);
                topEstimate = Math.max(topEstimate, (int) Math.ceil(top2 + 1.0));
            }

            // Decks: recorded here, built as offset/distorted ring pads after stairs/bridges are known.
            int[] deckTopArr = new int[deckLevels.length];
            for (int i = 0; i < deckLevels.length; i++) {
                int deckTop = deckTops[i];
                deckTopArr[i] = deckTop;
                deckSpecs.add(new DeckSpec(index, tx, tz, deckR, tr, deckTop, deckLevels[i], false));
            }
            // Extra stacked cap discs above the highest deck (Desert Plateau-like stacked shelves, clear of stairs).
            if (canonicalHeight > 40.0) {
                int topDeck = deckTops[deckTops.length - 1];
                int caps = 1 + rng.nextInt(2);
                for (int c = 0; c < caps; c++) {
                    double capY = topDeck + (5.0 + c * 4.5 + rng.nextDouble() * 1.5) * sc * V_SCALE;
                    if (capY > peakTop - 8.0 * sc * V_SCALE) {
                        break;
                    }
                    double cr = tr * (1.15 - 0.18 * c) * (0.9 + 0.2 * rng.nextDouble());
                    addPrim(PrimitiveSculpt.disc(tx + (rng.nextDouble() * 2.0 - 1.0) * 1.2 * sc, capY,
                        tz + (rng.nextDouble() * 2.0 - 1.0) * 1.2 * sc, cr, cr * (0.86 + 0.2 * rng.nextDouble()),
                        (1.2 + 0.5 * rng.nextDouble()) * sc, rng.nextDouble() * Math.PI,
                        (rng.nextDouble() * 2.0 - 1.0) * 0.3 * sc, (rng.nextDouble() * 2.0 - 1.0) * 0.3 * sc,
                        phase + 5.1 + c, phase2 + 2.6 + c), cr + 1.5 * sc, capY + 2.0 * sc);
                }
            }

            // Spiral stairs are generated after all bridges (see buildTowerStairs) so their phase can avoid
            // bridge exits; E/C use ramp wings instead and reach their upper decks through L2 bridges.
            towers.add(new TowerInfo(tx, tz, br, tr, deckR, topH, gy + topH, deckTopArr));
        }

        double angularDiff(double a, double b) {
            double d = (a - b) % (Math.PI * 2.0);
            if (d > Math.PI) d -= Math.PI * 2.0;
            if (d < -Math.PI) d += Math.PI * 2.0;
            return Math.abs(d);
        }

        java.util.List<Double> bridgeExitAnglesAt(TowerInfo tower, int topBlock) {
            java.util.List<Double> out = new java.util.ArrayList<>();
            double tx = tower.x();
            double tz = tower.z();
            double minD = tower.trunkRadius() * 0.55;
            double maxD = tower.deckRadius() + 12.0 * this.s;
            for (Pad pad : pads) {
                if (pad.kind != KIND_BRIDGE || Math.abs(pad.topBlock - topBlock) > 3) {
                    continue;
                }
                double dx = pad.cx - tx;
                double dz = pad.cz - tz;
                double d = Math.hypot(dx, dz);
                if (d < minD || d > maxD) {
                    continue;
                }
                out.add(Math.atan2(dz, dx));
            }
            return out;
        }

        long deckKey(int towerIndex, int topBlock) {
            return ((long) towerIndex << 32) ^ (topBlock & 0xFFFFFFFFL);
        }

        /** Spiral stairs for a multi-level tower, phased to avoid bridge exits and align deck ring protrusions. */
        void buildTowerStairs(int towerIndex, TowerInfo tower) {
            double sc = this.s;
            double tx = tower.x();
            double tz = tower.z();
            int[] deckTops = tower.deckTops();
            int maxDeckTop = deckTops[deckTops.length - 1];
            int rise = maxDeckTop - gy;
            if (rise <= 0) {
                return;
            }
            int nPads = Math.min(MAX_STAIRS, 2 * rise);
            double maxPadR = 0.0;
            for (DeckSpec ds : deckSpecs) {
                if (ds.towerIndex == towerIndex) {
                    maxPadR = Math.max(maxPadR, ds.basePadR(sc));
                }
            }
            if (maxPadR <= 0.0) {
                maxPadR = tower.deckRadius() + 4.1 * sc;
            }
            double halfW = 2.4 * sc;
            double halfL = 2.8 * sc;
            // The spiral treads sit just outside the deck pad radius, so their clearance carves can never bite
            // through the inner walkable ring; a short radial landing connector joins each deck to its stair.
            double sr = maxPadR + halfL + 0.6 * sc;
            double spacing = 1.5 * sc;
            double dTheta = spacing / sr;
            java.util.Map<Integer, java.util.List<Double>> bridgeAngles = new java.util.HashMap<>();
            for (int top : deckTops) {
                bridgeAngles.put(top, bridgeExitAnglesAt(tower, top));
            }
            double bestDir = 1.0;
            double bestStart = 0.0;
            double bestScore = Double.MAX_VALUE;
            for (int attempt = 0; attempt < 480; attempt++) {
                double dir = (attempt & 1) == 0 ? 1.0 : -1.0;
                double start = rng.nextDouble() * Math.PI * 2.0;
                double score = 0.0;
                boolean bad = false;
                for (int i = 0; i < nPads && !bad; i++) {
                    double th = start + dir * dTheta * i;
                    int tb = gy + 1 + (i / 2);
                    if (tb > maxDeckTop) {
                        tb = maxDeckTop;
                    }
                    double px = tx + Math.cos(th) * sr;
                    double pz = tz + Math.sin(th) * sr;
                    for (Pad other : pads) {
                        if (other.kind != KIND_BRIDGE) {
                            continue;
                        }
                        double need = other.boundRadius + 0.7 * halfL + halfW;
                        if (Math.hypot(px - other.cx, pz - other.cz) > need) {
                            continue;
                        }
                        // Same-height or one-block-offset pads merge into gentle steps (good for connecting a
                        // staircase landing to a bridge). Two or three blocks offset would form a wall or block
                        // head room; four or more blocks still leave clear passage below/above.
                        int diff = tb - other.topBlock;
                        if (Math.abs(diff) >= 2 && Math.abs(diff) <= 3) {
                            score += 1000000.0;
                            if (score >= bestScore) {
                                bad = true;
                                break;
                            }
                        }
                    }
                }
                if (bad) {
                    continue;
                }
                // Align staircase landings near bridge exits and keep each deck's required connection angles
                // clustered in a semicircle whenever possible, so the offset/distorted ring can cover them with
                // a connected outer rim while still retracting on the opposite free side.
                for (int top : deckTops) {
                    int iFirst = -1;
                    for (int i = 0; i < nPads; i++) {
                        int tb = Math.min(maxDeckTop, gy + 1 + (i / 2));
                        if (tb == top) {
                            iFirst = i;
                            break;
                        }
                    }
                    if (iFirst < 0) {
                        continue;
                    }
                    double landing = start + dir * dTheta * iFirst;
                    java.util.List<Double> exits = bridgeAngles.get(top);
                    java.util.List<Double> angles = new java.util.ArrayList<>(exits);
                    angles.add(landing);
                    java.util.Collections.sort(angles);
                    double largestGap = 0.0;
                    for (int k = 0; k < angles.size(); k++) {
                        double a = angles.get(k);
                        double b = (k + 1 < angles.size()) ? angles.get(k + 1)
                            : angles.get(0) + Math.PI * 2.0;
                        largestGap = Math.max(largestGap, b - a);
                    }
                    double targetGap = Math.PI + 0.15;
                    if (largestGap < targetGap) {
                        score += (targetGap - largestGap) * 800.0;
                    }
                    if (!exits.isEmpty()) {
                        double minDist = Math.PI;
                        for (double a : exits) {
                            minDist = Math.min(minDist, angularDiff(landing, a));
                        }
                        score += minDist * 50.0;
                    }
                }
                if (score < bestScore) {
                    bestScore = score;
                    bestDir = dir;
                    bestStart = start;
                    if (score == 0.0) {
                        break;
                    }
                }
            }
            for (int top : deckTops) {
                double landing = bestStart;
                for (int i = 0; i < nPads; i++) {
                    int tb = Math.min(maxDeckTop, gy + 1 + (i / 2));
                    if (tb == top) {
                        landing = bestStart + bestDir * dTheta * i;
                        landingAngles.put(deckKey(towerIndex, top), landing);
                        break;
                    }
                }
                // Short radial landing bridge from the inner deck ring out to the spiral top tread.
                double rMid = maxPadR + 0.25 * sc;
                addPad(tx + Math.cos(landing) * rMid, tz + Math.sin(landing) * rMid, top, 3,
                    1.8 * sc, 1.4 * sc, landing, 3.0, KIND_DECK);
            }
            for (int i = 0; i < nPads; i++) {
                double th = bestStart + bestDir * dTheta * i;
                int tb = gy + 1 + (i / 2);
                if (tb > maxDeckTop) {
                    tb = maxDeckTop;
                }
                double px = tx + Math.cos(th) * sr;
                double pz = tz + Math.sin(th) * sr;
                addPad(px, pz, tb, 2, halfW, halfL, th, 4.0, KIND_STAIR);
            }
        }

        void addShell(Shell shell) {
            this.shells.add(shell);
            if (shell.ramp) {
                trackReach(shell.ax, shell.az, shell.wMid);
                trackReach(shell.bx, shell.bz, shell.wEnd + 1.0 * s);
                if (shell.yStart > this.topEstimate) {
                    this.topEstimate = (int) Math.ceil(shell.yStart);
                }
                return;
            }
            double mx = (shell.ax + shell.bx) * 0.5 + shell.nx * shell.bow;
            double mz = (shell.az + shell.bz) * 0.5 + shell.nz * shell.bow;
            double half = Math.hypot(shell.bx - shell.ax, shell.bz - shell.az) * 0.5;
            trackReach(mx, mz, half + shell.wMid + 2.0 * s);
            trackReach(shell.ax, shell.az, shell.wEnd + 1.0 * s);
            trackReach(shell.bx, shell.bz, shell.wEnd + 1.0 * s);
            double top = Math.max(shell.yStart, shell.yEnd) + shell.arch + 2.0;
            if (top > this.topEstimate) {
                this.topEstimate = (int) Math.ceil(top);
            }
        }

        double[] makeShellHoles(int count, double chord, double wMid, double fromT, double toT) {
            double[] holes = new double[count * 4];
            for (int i = 0; i < count; i++) {
                double baseT = fromT + (toT - fromT) * (i + 0.5) / count;
                double t0 = clamp(baseT + (rng.nextDouble() * 2.0 - 1.0) * (toT - fromT) / (count * 3.0), 0.22, 0.78);
                double vf = (rng.nextDouble() * 2.0 - 1.0) * 0.42;
                double rt = (4.6 + 2.8 * rng.nextDouble()) * s;
                double rv = (2.5 + 1.9 * rng.nextDouble()) * s;
                holes[i * 4] = t0;
                holes[i * 4 + 1] = vf;
                holes[i * 4 + 2] = rt;
                holes[i * 4 + 3] = rv;
            }
            return holes;
        }

        int buildSkyDeck(TowerInfo tower) {
            double sc = this.s;
            int deckTop = gy + Math.max(7, (int) Math.round((LV3 + 2) * sc));
            deckSpecs.add(new DeckSpec(5, tower.x(), tower.z(), tower.deckRadius(), tower.trunkRadius(),
                deckTop, LV3, true));
            return deckTop;
        }

        void buildCanopies(int[][] pickedPairs) {
            // Main organic rock canopy spanning A-F across the pond center, plus a secondary canopy along a
            // randomized cross-center pair. Each canopy is a smooth cluster of thick dome blobs, saddle webs and
            // lobed erosion holes (Flower-Cave-like dome/saddle construction) instead of a thin planar sheet.
            this.addCanopyPair(towers.get(2), towers.get(5), true);
            int[] pair = pickedPairs[rng.nextInt(pickedPairs.length)];
            this.addCanopyPair(towers.get(pair[0]), towers.get(pair[1]), false);
            Canopy built = new Canopy(
                this.canopyDomes.toArray(new Canopy.Dome[0]),
                this.canopySaddles.toArray(new Canopy.Saddle[0]),
                this.canopyHoles.toArray(new Canopy.Hole[0]),
                this.warpAmp, this.wxPhase, this.wzPhase);
            // Feed canopy domes/saddles/holes into the shared smooth SDF field so they blend seamlessly into
            // tower trunks, root arches and each other (no separate planar/slab roof layer).
            for (Canopy.Dome d : built.domes) {
                double ry = Math.max(0.8, 0.5 * (d.ryTop + d.ryBot));
                double cyc = d.cy + 0.5 * (d.ryTop - d.ryBot);
                this.sdf.addEllipsoid(d.cx, cyc, d.cz, d.rx, ry, d.rz, Math.atan2(d.sin, d.cos),
                    0.11, d.phase, d.phase2, 0.0, 0.0);
            }
            for (Canopy.Saddle sd : built.saddles) {
                double y0 = 0.5 * (sd.topA + sd.botA);
                double y1 = 0.5 * (sd.topB + sd.botB);
                double rad = sd.width * 0.62;
                this.sdf.addCapsule(sd.x0, y0, sd.z0, sd.x1, y1, sd.z1, rad, rad, sd.phase);
            }
            for (Canopy.Hole h : built.holes) {
                this.sdf.addCutEllipsoid(h.cx, h.cy, h.cz, h.rx, h.ry, h.rz,
                    Math.atan2(h.sin, h.cos), h.phase, h.phase2);
            }
            this.canopy = null;
            for (Canopy.Dome d : this.canopyDomes) {
                this.trackReach(d.cx, d.cz, Math.max(d.rx, d.rz) * 1.40);
                int top = (int) Math.ceil(d.cy + d.ryTop + 4.0 * this.s);
                if (top > this.topEstimate) {
                    this.topEstimate = top;
                }
            }
            for (Canopy.Saddle sd : this.canopySaddles) {
                this.trackReach(sd.x0, sd.z0, sd.width * 1.35);
                this.trackReach(sd.x1, sd.z1, sd.width * 1.35);
            }
        }

        void addCanopyPair(TowerInfo a, TowerInfo b, boolean primary) {
            double sc = this.s;
            double ax = a.x();
            double az = a.z();
            double bx = b.x();
            double bz = b.z();
            double dx = bx - ax;
            double dz = bz - az;
            double chord = Math.hypot(dx, dz);
            if (chord < 8.0) {
                return;
            }
            double chordAngle = Math.atan2(dz, dx);
            double nx = -dz / chord;
            double nz = dx / chord;
            double bowSign = rng.nextBoolean() ? 1.0 : -1.0;
            double bow = bowSign * (primary ? (2.2 + 4.5 * rng.nextDouble()) : (1.8 + 4.0 * rng.nextDouble())) * sc;
            double halfWidth = (primary ? (10.2 + 2.6 * rng.nextDouble()) : (8.4 + 2.4 * rng.nextDouble())) * sc;
            double baseCy = gy + (primary ? (35.8 + 1.2 * rng.nextDouble()) : (34.8 + 1.2 * rng.nextDouble()))
                * sc * V_SCALE;
            double arch = (primary ? (1.4 + 1.2 * rng.nextDouble()) : (1.2 + 1.1 * rng.nextDouble())) * sc * V_SCALE;
            int mainCount = primary ? 5 + rng.nextInt(2) : 4 + rng.nextInt(2);
            double[] dcx = new double[mainCount];
            double[] dcz = new double[mainCount];
            double[] dcy = new double[mainCount];
            double[] drx = new double[mainCount];
            double[] dryT = new double[mainCount];
            double[] dryB = new double[mainCount];
            for (int i = 0; i < mainCount; i++) {
                double f = (i + 0.5) / mainCount;
                double t = clamp(0.06 + 0.88 * f + (rng.nextDouble() * 2.0 - 1.0) * 0.035, 0.04, 0.96);
                double lat = bow * 4.0 * t * (1.0 - t)
                    + (rng.nextDouble() * 2.0 - 1.0) * (primary ? 1.5 : 1.2) * sc;
                dcx[i] = ax + dx * t + nx * lat;
                dcz[i] = az + dz * t + nz * lat;
                double taper = 0.72 + 0.28 * Math.sin(Math.PI * t);
                drx[i] = halfWidth * (0.75 + 0.30 * rng.nextDouble()) * taper;
                double drz = (chord / mainCount) * (0.95 + 0.40 * rng.nextDouble()) * (primary ? 0.88 : 0.92);
                dryT[i] = (2.4 + 1.2 * rng.nextDouble()) * sc * (0.84 + 0.32 * Math.sin(Math.PI * t))
                    * V_SCALE;
                dryB[i] = (3.1 + 1.3 * rng.nextDouble()) * sc * V_SCALE;
                dcy[i] = baseCy + arch * Math.sin(Math.PI * t)
                    + (rng.nextDouble() * 2.0 - 1.0) * 0.7 * sc * V_SCALE;
                if (dcy[i] - dryB[i] < gy + 31.0 * sc * V_SCALE) {
                    dcy[i] = gy + 31.0 * sc * V_SCALE + dryB[i];
                }
                double angle = chordAngle + Math.PI * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 0.45;
                this.canopyDomes.add(new Canopy.Dome(dcx[i], dcy[i], dcz[i], drx[i], drz, dryT[i], dryB[i],
                    angle, rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0));
            }
            // Irregular side lobes make the canopy outline scalloped rather than a clean oval.
            int sideCount = primary ? 3 + rng.nextInt(2) : 2 + rng.nextInt(2);
            for (int k = 0; k < sideCount; k++) {
                double t = 0.14 + 0.72 * rng.nextDouble();
                double side = rng.nextBoolean() ? 1.0 : -1.0;
                double lat = bow * 4.0 * t * (1.0 - t) + side * halfWidth * (0.42 + 0.28 * rng.nextDouble());
                double sx = ax + dx * t + nx * lat;
                double sz = az + dz * t + nz * lat;
                double srx = (4.2 + 2.2 * rng.nextDouble()) * sc;
                double srz = (3.8 + 2.1 * rng.nextDouble()) * sc;
                double sryT = (1.8 + 0.9 * rng.nextDouble()) * sc * V_SCALE;
                double sryB = (2.5 + 1.1 * rng.nextDouble()) * sc * V_SCALE;
                double scy = baseCy + arch * Math.sin(Math.PI * t)
                    + (rng.nextDouble() * 2.0 - 1.0) * 1.2 * sc * V_SCALE;
                if (scy - sryB < gy + 31.2 * sc * V_SCALE) {
                    scy = gy + 31.2 * sc * V_SCALE + sryB;
                }
                this.canopyDomes.add(new Canopy.Dome(sx, scy, sz, srx, srz, sryT, sryB,
                    rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0,
                    rng.nextDouble() * Math.PI * 2.0));
            }
            // Broad smooth saddle webs merging consecutive domes into one continuous vaulted mass.
            for (int i = 0; i + 1 < mainCount; i++) {
                double width = Math.min(drx[i], drx[i + 1]) * 0.90;
                double topA = dcy[i] + dryT[i] * 0.60;
                double topB = dcy[i + 1] + dryT[i + 1] * 0.60;
                double botA = dcy[i] - dryB[i] * 0.60;
                double botB = dcy[i + 1] - dryB[i + 1] * 0.60;
                double bulge = (0.6 + 1.2 * rng.nextDouble()) * sc * V_SCALE;
                this.canopySaddles.add(new Canopy.Saddle(dcx[i], dcz[i], dcx[i + 1], dcz[i + 1], width,
                    topA, topB, botA, botB, bulge, rng.nextDouble() * Math.PI * 2.0));
            }
            // Intentional large erosion holes (lobed vertical ellipsoids cutting through the roof thickness).
            int holeCount = primary ? 3 + rng.nextInt(2) : 2 + rng.nextInt(2);
            for (int h = 0; h < holeCount; h++) {
                double f = (h + 0.5) / holeCount;
                double t = clamp(0.26 + 0.48 * f + (rng.nextDouble() * 2.0 - 1.0) * 0.04, 0.22, 0.78);
                double lat = bow * 4.0 * t * (1.0 - t)
                    + (rng.nextDouble() * 2.0 - 1.0) * halfWidth * 0.34;
                double hx = ax + dx * t + nx * lat;
                double hz = az + dz * t + nz * lat;
                double hrx = (2.2 + 1.6 * rng.nextDouble()) * sc;
                double hrz = (2.6 + 1.8 * rng.nextDouble()) * sc;
                double hry = (6.5 + 2.4 * rng.nextDouble()) * sc * V_SCALE;
                double hcy = baseCy + arch * Math.sin(Math.PI * t);
                this.canopyHoles.add(new Canopy.Hole(hx, hcy, hz, hrx, hry, hrz,
                    rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0,
                    rng.nextDouble() * Math.PI * 2.0));
            }
        }

        void buildRampWings() {
            this.buildRampWing(1, towers.get(1), towers.get(1).deckTops()[0]);
            this.buildRampWing(4, towers.get(4), towers.get(4).deckTops()[0]);
        }

        void buildRampWing(int towerIndex, TowerInfo tower, int deckTop) {
            double sc = this.s;
            double ang = Math.atan2(tower.z() - cz, tower.x() - cx);
            double groundAng = ang - 0.80 + (rng.nextDouble() * 2.0 - 1.0) * 0.05;
            double groundR = 76.0 * sc;
            double gx = cx + Math.cos(groundAng) * groundR;
            double gz = cz + Math.sin(groundAng) * groundR;
            double chord = Math.hypot(gx - tower.x(), gz - tower.z());
            this.rampAngles.put(towerIndex, Math.atan2(gz - tower.z(), gx - tower.x()));
            double padR = tower.deckRadius() + 4.1 * sc;
            double holdT = clamp((padR + 1.5 * sc) / Math.max(1.0, chord), 0.10, 0.34);
            // Bow the wing outward so it sweeps around the plaza instead of cutting toward the basin.
            double dx = (gx - tower.x()) / chord;
            double dz = (gz - tower.z()) / chord;
            double nx = -dz;
            double nz = dx;
            double midX = (tower.x() + gx) * 0.5;
            double midZ = (tower.z() + gz) * 0.5;
            double bowAmt = (6.0 + 3.0 * rng.nextDouble()) * sc;
            double side1 = Math.hypot(midX + nx * bowAmt - cx, midZ + nz * bowAmt - cz);
            double side2 = Math.hypot(midX - nx * bowAmt - cx, midZ - nz * bowAmt - cz);
            double bow = side1 >= side2 ? bowAmt : -bowAmt;
            int endY = OasisField.this.localGroundTop(cx, cz, gy, sc, gx, gz);
            addShell(new Shell(true, tower.x(), tower.z(), gx, gz, bow, deckTop, endY, 0.0, holdT,
                6.5 * sc, 9.0 * sc, Math.max(1.8, 2.4 * sc), Math.max(2.5, 4.5 * sc), 1.25 * sc,
                0.68, 0.0, 0.0, 0.035, 2.6,
                rng.nextDouble() * Math.PI * 2.0, rng.nextDouble() * Math.PI * 2.0, null));
            supports.add(new SupportInfo(gx, gz, 3.0 * sc));
        }

        /** True when a lobed elliptical-squircle ring displaced by {@code offset} covers every required point. */
        boolean ringCovers(double bx, double bz, double dir, double offset, double a, double aspect, double power,
                           double lobeAmp, double lobeAmp2, double lobeFreq, double lobeFreq2,
                           double lobePhase, double lobePhase2, java.util.List<double[]> req) {
            double b = a * aspect;
            double pcx = bx + Math.cos(dir) * offset;
            double pcz = bz + Math.sin(dir) * offset;
            double cosD = Math.cos(dir);
            double sinD = Math.sin(dir);
            for (double[] r : req) {
                for (int j = -2; j <= 2; j++) {
                    double ang = r[0] + j * 0.5 * r[2];
                    double px = bx + Math.cos(ang) * r[1];
                    double pz = bz + Math.sin(ang) * r[1];
                    double dx = px - pcx;
                    double dz = pz - pcz;
                    double u = dx * cosD + dz * sinD;
                    double v = -dx * sinD + dz * cosD;
                    double au = Math.abs(u) / a;
                    double av = Math.abs(v) / b;
                    double maxNorm = 1.0 + lobeAmp + lobeAmp2;
                    if (au > maxNorm || av > maxNorm) {
                        return false;
                    }
                    double q = power == 2.0
                        ? Math.sqrt(au * au + av * av)
                        : Math.pow(Math.pow(au, power) + Math.pow(av, power), 1.0 / power);
                    // Lobes only add outward bulges, so connectivity is guaranteed by the base squircle itself;
                    // never let a narrow lobe tip be the sole contact for a bridge/landing.
                    if (q > 1.0) {
                        return false;
                    }
                }
            }
            return true;
        }

        /**
         * Picks an offset, distorted, lobed ring pad around {@code (bx, bz)}. The offset direction and size are
         * maximised only while every required walkable connection point stays covered, so rings can retract fully
         * inside the pillar on free sides without ever disconnecting a bridge, ramp or staircase landing.
         * Returns {padCx, padCz, dirAngle, aspect, power, offset, lobeAmp, lobeAmp2, lobeFreq, lobeFreq2,
         * lobePhase, lobePhase2}.
         */
        double[] chooseRingPad(double bx, double bz, double basePadR, java.util.List<double[]> req) {
            double sc = this.s;
            double maxLimit = basePadR * 0.62;
            double bestScore = -1.0;
            double bestDir = 0.0;
            double bestOffset = 0.0;
            double bestAspect = 1.0;
            double bestPower = 2.4;
            double bestLobe1 = 0.0;
            double bestLobe2 = 0.0;
            double bestFreq1 = 2.0;
            double bestFreq2 = 5.0;
            double bestPhase1 = 0.0;
            double bestPhase2 = 0.0;
            double[] aspectStarts = {0.72 + 0.26 * rng.nextDouble(), 0.86 + 0.14 * rng.nextDouble(), 1.0};
            for (double aspect : aspectStarts) {
                double power = 2.0 + 0.55 * rng.nextDouble();
                double lobe1 = 0.08 + 0.08 * rng.nextDouble();
                double lobe2 = 0.03 + 0.04 * rng.nextDouble();
                double freq1 = 2 + rng.nextInt(3);
                double freq2 = 5 + rng.nextInt(3);
                double phase1 = rng.nextDouble() * Math.PI * 2.0;
                double phase2 = rng.nextDouble() * Math.PI * 2.0;
                int samples = 72;
                double phase = rng.nextDouble() * (Math.PI * 2.0 / samples);
                double roundBest = -1.0;
                double roundDir = 0.0;
                double roundOffset = 0.0;
                for (int k = 0; k < samples; k++) {
                    double dir = phase + k * (Math.PI * 2.0 / samples);
                    if (!ringCovers(bx, bz, dir, 0.0, basePadR, aspect, power,
                        lobe1, lobe2, freq1, freq2, phase1, phase2, req)) {
                        continue;
                    }
                    double off = maxLimit;
                    if (!ringCovers(bx, bz, dir, maxLimit, basePadR, aspect, power,
                        lobe1, lobe2, freq1, freq2, phase1, phase2, req)) {
                        double lo = 0.0;
                        double hi = maxLimit;
                        for (int it = 0; it < 16; it++) {
                            double mid = (lo + hi) * 0.5;
                            if (ringCovers(bx, bz, dir, mid, basePadR, aspect, power,
                                lobe1, lobe2, freq1, freq2, phase1, phase2, req)) {
                                lo = mid;
                            } else {
                                hi = mid;
                            }
                        }
                        off = lo;
                    }
                    double score = off * (0.78 + 0.44 * rng.nextDouble());
                    if (score > roundBest) {
                        roundBest = score;
                        roundDir = dir;
                        roundOffset = off;
                    }
                }
                if (roundBest >= 0.0) {
                    bestScore = roundBest;
                    bestDir = roundDir;
                    bestOffset = roundOffset;
                    bestAspect = aspect;
                    bestPower = power;
                    bestLobe1 = lobe1;
                    bestLobe2 = lobe2;
                    bestFreq1 = freq1;
                    bestFreq2 = freq2;
                    bestPhase1 = phase1;
                    bestPhase2 = phase2;
                    break;
                }
            }
            if (bestScore < 0.0) {
                bestDir = rng.nextDouble() * Math.PI * 2.0;
                bestOffset = 0.0;
                bestAspect = 1.0;
                bestPower = 2.2;
                bestLobe1 = 0.0;
                bestLobe2 = 0.0;
                bestFreq1 = 2.0;
                bestFreq2 = 5.0;
                bestPhase1 = 0.0;
                bestPhase2 = 0.0;
            } else {
                bestOffset = Math.max(0.0, bestOffset - 0.04 * sc);
            }
            double pcx = bx + Math.cos(bestDir) * bestOffset;
            double pcz = bz + Math.sin(bestDir) * bestOffset;
            return new double[]{pcx, pcz, bestDir, bestAspect, bestPower, bestOffset,
                bestLobe1, bestLobe2, bestFreq1, bestFreq2, bestPhase1, bestPhase2};
        }

        /**
         * Builds offset, distorted deck rings around towers (and the F sky deck). Each ring is an elliptical squircle
         * shifted toward its staircase landing / bridge exits, with the opposite rim allowed to retract inside the
         * pillar so from some sides the ring does not stick out at all.
         */
        void buildDeckGeometry() {
            double sc = this.s;
            for (DeckSpec spec : deckSpecs) {
                double basePadR = spec.basePadR(sc);
                Double landing = landingAngles.get(deckKey(spec.towerIndex, spec.topBlock));
                Double ramp = spec.level == LV1 ? rampAngles.get(spec.towerIndex) : null;
                double effRock = spec.trunkRadius * 1.10 + 0.40 * sc;
                java.util.List<double[]> req = new java.util.ArrayList<>();
                java.util.List<Double> exits = new java.util.ArrayList<>();
                double minD = spec.trunkRadius * 0.98;
                double maxD = minD + 4.5 * sc;
                for (Pad pad : pads) {
                    if (pad.kind != KIND_BRIDGE || Math.abs(pad.topBlock - spec.topBlock) > 3) {
                        continue;
                    }
                    double dx = pad.cx - spec.tx;
                    double dz = pad.cz - spec.tz;
                    double d = Math.hypot(dx, dz);
                    if (d < minD - 1.5 * sc || d > maxD + 2.0 * sc) {
                        continue;
                    }
                    double a = Math.atan2(dz, dx);
                    boolean dup = false;
                    for (double e : exits) {
                        if (angularDiff(a, e) < 0.30) {
                            dup = true;
                            break;
                        }
                    }
                    if (!dup) {
                        exits.add(a);
                    }
                }
                double bridgeReach = effRock + Math.max(1.2, 1.5 * sc);
                for (double a : exits) {
                    req.add(new double[]{a, bridgeReach, 0.24});
                }
                if (landing != null) {
                    // The landing connector spans basePadR-1.55*sc..basePadR+2.05*sc; keep the inner ring rim
                    // under its inward end so the connector always welds to the walkable deck.
                    req.add(new double[]{landing, basePadR - 0.25 * sc, 0.26});
                }
                if (ramp != null) {
                    req.add(new double[]{ramp, bridgeReach, 0.26});
                }
                // Keep the walkable rim continuous between required connection directions: either a full ring
                // (when connections surround the pillar) or an arc along the cluster side, leaving the opposite
                // free side able to retract inside the pillar.
                if (!req.isEmpty()) {
                    java.util.List<Double> keyAngles = new java.util.ArrayList<>();
                    for (double[] r : req) {
                        keyAngles.add(r[0]);
                    }
                    java.util.Collections.sort(keyAngles);
                    double largestGap = -1.0;
                    int gapIndex = 0;
                    for (int i = 0; i < keyAngles.size(); i++) {
                        double a = keyAngles.get(i);
                        double b = (i + 1 < keyAngles.size()) ? keyAngles.get(i + 1) : keyAngles.get(0) + Math.PI * 2.0;
                        double gap = b - a;
                        if (gap > largestGap) {
                            largestGap = gap;
                            gapIndex = i;
                        }
                    }
                    double rimReach = effRock + Math.max(1.2, 1.5 * sc);
                    if (largestGap < Math.PI) {
                        for (int k = 0; k < 24; k++) {
                            req.add(new double[]{k * (Math.PI * 2.0 / 24.0), rimReach, 0.03});
                        }
                    } else if (keyAngles.size() > 1) {
                        double from = keyAngles.get((gapIndex + 1) % keyAngles.size());
                        double to = keyAngles.get(gapIndex);
                        if (to <= from) {
                            to += Math.PI * 2.0;
                        }
                        double arc = to - from;
                        int steps = Math.max(1, (int) Math.ceil(arc / 0.11));
                        for (int k = 1; k < steps; k++) {
                            req.add(new double[]{from + arc * k / steps, rimReach, 0.03});
                        }
                    }
                }
                double[] ring = chooseRingPad(spec.tx, spec.tz, basePadR, req);
                double padCx = ring[0];
                double padCz = ring[1];
                double dir = ring[2];
                double aspect = ring[3];
                double power = ring[4];
                addPad(padCx, padCz, spec.topBlock, 3, basePadR, basePadR * aspect, dir, power, KIND_DECK,
                    ring[6], ring[7], ring[8], ring[9], ring[10], ring[11]);
                // Rounded belly under the shifted pad.
                double halfThick = (1.55 + 0.55 * rng.nextDouble()) * sc;
                double bellyR = Math.max(spec.trunkRadius * 0.55, basePadR - 2.6 * sc);
                double bellyRz = Math.max(spec.trunkRadius * 0.5, basePadR * aspect - 2.2 * sc);
                double ph = rng.nextDouble() * Math.PI * 2.0;
                double ph2 = rng.nextDouble() * Math.PI * 2.0;
                addPrim(PrimitiveSculpt.disc(padCx, spec.topBlock - 1.35 * sc - halfThick, padCz, bellyR, bellyRz,
                    halfThick, dir, (rng.nextDouble() * 2.0 - 1.0) * 0.32 * sc,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.32 * sc, ph, ph2),
                    Math.max(bellyR, bellyRz) + 0.5 * sc, spec.topBlock + 1.0);
                decks.add(new DeckInfo(padCx, padCz, spec.topBlock, basePadR, spec.level));
            }
        }

        void buildSpringPillar() {
            double sc = this.s;
            double ang = this.entryAngle + 2.75 + (rng.nextDouble() * 2.0 - 1.0) * 0.04;
            double rr = 17.0 * sc;
            double sx = cx + Math.cos(ang) * rr;
            double sz = cz + Math.sin(ang) * rr;
            double r = 4.0 * sc;
            double h = 25.0 * sc * V_SCALE;
            double ph = rng.nextDouble() * Math.PI * 2.0;
            addPrim(PrimitiveSculpt.cyl(sx, gy - Math.max(10.0, 16.0 * sc), sz, r * 0.72, r * 0.68, gy + h * 0.86,
                ang, 0.01, -0.01, 1.4 * sc, 0.15 * sc, 0.1 * sc, ph, ph + 1.3), r * 1.3, gy + h * 0.9);
            addPrim(PrimitiveSculpt.cone(sx, gy - Math.max(10.0, 16.0 * sc), sz, gy + 8.0 * sc * V_SCALE, r * 0.74, r * 0.70, 1.42,
                ang, 0.15 * sc, 0.1 * sc, ph + 0.6, ph + 2.2), r * 1.55, gy + 9.0 * sc * V_SCALE);
            double topR = 0.75 * sc;
            addPrim(PrimitiveSculpt.cone(sx, gy + h * 0.60, sz, gy + h, topR, topR * 0.9,
                Math.max(2.0, (r * 0.62) / topR), ang, 0.3 * sc, -0.25 * sc, ph + 2.1, ph + 0.8),
                r * 1.1, gy + h + 1.0);
            supports.add(new SupportInfo(sx, sz, r * 1.5));

            // Waterfall shelf extending from the spring pillar over the pond.
            int shelfTop = gy + Math.max(13, (int) Math.round(19.0 * sc * V_SCALE));
            double inward = ang + Math.PI;
            double shelfDist = 6.8 * sc;
            double shx = sx + Math.cos(inward) * shelfDist;
            double shz = sz + Math.sin(inward) * shelfDist;
            double shR = 5.4 * sc;
            addPad(shx, shz, shelfTop, 2, shR * 1.05, shR, inward, 2.5, KIND_SHELF);
            double halfThick = 1.85 * sc;
            addPrim(PrimitiveSculpt.disc(shx, shelfTop - 1.0 * sc - halfThick, shz, shR * 1.28, shR * 1.18,
                halfThick, inward, 0.3 * sc, -0.2 * sc, ph + 4.1, ph + 0.3), shR * 1.35, shelfTop + 1.0);
            // Thick bridge root joining the shelf into the pillar.
            double mx = (sx + shx) * 0.5;
            double mz = (sz + shz) * 0.5;
            addPrim(PrimitiveSculpt.blob(mx, shelfTop - 3.1 * sc, mz, 3.4 * sc, 2.4 * sc, 3.0 * sc,
                inward, 0.0, 0.0, ph + 3.0, ph + 1.2), 4.0 * sc, shelfTop - 0.5 * sc);

            this.fallAngle = inward;
            double fallR = Math.max(5.5 * sc, rr - shelfDist - 3.0 * sc);
            this.fallX = cx + Math.cos(ang) * fallR;
            this.fallZ = cz + Math.sin(ang) * fallR;
            this.fallTopY = shelfTop;
        }

        double[] buildOuterPillar(double relAngle, double ringFactor, double canonicalHeight, double deckOffset,
                                  double towerX, double towerZ) {
            double sc = this.s;
            double ang = this.entryAngle + relAngle + (rng.nextDouble() * 2.0 - 1.0) * 0.03;
            double rr = ringFactor * sc;
            double px = cx + Math.cos(ang) * rr;
            double pz = cz + Math.sin(ang) * rr;
            double br = (3.5 + 1.1 * rng.nextDouble()) * sc;
            double h = canonicalHeight * sc * (0.93 + 0.12 * rng.nextDouble());
            int deckTop = gy + Math.max(7, (int) Math.round(deckOffset * sc));
            double phase = rng.nextDouble() * Math.PI * 2.0;
            double phase2 = rng.nextDouble() * Math.PI * 2.0;
            // Slender organic pillar with a flared root and a pointed orange peak.
            addPrim(PrimitiveSculpt.cone(px, gy - Math.max(10.0, 16.0 * sc), pz, gy + h * 0.82, br * 0.92, br * 0.86,
                0.95 + 0.12 * rng.nextDouble(), ang, 0.25 * sc, 0.2 * sc, phase, phase2), br * 1.3, gy + h * 0.85);
            addPrim(PrimitiveSculpt.cone(px, gy - Math.max(10.0, 16.0 * sc), pz, gy + Math.min(h * 0.25, 9.0 * sc * V_SCALE),
                br * 0.90, br * 0.85, 1.32, ang, 0.2 * sc, 0.15 * sc, phase + 1.2, phase2 + 0.5), br * 1.45,
                gy + 10.0 * sc * V_SCALE);
            double topR = (0.85 + 0.35 * rng.nextDouble()) * sc;
            addPrim(PrimitiveSculpt.cone(px, gy + h * 0.78, pz, gy + h, topR, topR * 0.9,
                Math.max(2.0, (br * 0.82) / topR), ang, (rng.nextDouble() * 2.0 - 1.0) * 0.5 * sc,
                (rng.nextDouble() * 2.0 - 1.0) * 0.45 * sc, phase + 2.4, phase2 + 0.8), br * 1.2, gy + h + 1.0);
            // Offset/distorted shelf at bridge height: connectivity to the bridge is enforced while the opposite
            // rim can retract into the pillar so some sides show no ring at all.
            double bridgeAng = Math.atan2(towerZ - pz, towerX - px);
            double padR = br + 3.0 * sc;
            double bridgeR = br * 1.08 + 1.0 * sc;
            java.util.List<double[]> req = new java.util.ArrayList<>();
            req.add(new double[]{bridgeAng, bridgeR, 0.26});
            double[] ring = chooseRingPad(px, pz, padR, req);
            double pcx = ring[0];
            double pcz = ring[1];
            double offsetDir = ring[2];
            double aspect = ring[3];
            double power = ring[4];
            addPad(pcx, pcz, deckTop, 3, padR, padR * aspect, offsetDir, power, KIND_DECK,
                ring[6], ring[7], ring[8], ring[9], ring[10], ring[11]);
            double halfThick = (1.9 + 0.6 * rng.nextDouble()) * sc;
            double over = (1.5 + 1.5 * rng.nextDouble()) * sc;
            addPrim(PrimitiveSculpt.disc(pcx, deckTop - 1.3 * sc - halfThick, pcz, padR + over,
                (padR + over * (0.8 + 0.25 * rng.nextDouble())) * aspect, halfThick, offsetDir,
                (rng.nextDouble() * 2.0 - 1.0) * 0.3 * sc, (rng.nextDouble() * 2.0 - 1.0) * 0.3 * sc,
                phase + 3.3, phase2 + 1.7), padR + over + 1.0 * sc, deckTop + 1.0);
            supports.add(new SupportInfo(px, pz, br * 1.35));
            TowerInfo info = new TowerInfo(px, pz, br, br * 0.90, padR, h, gy + (int) h, new int[]{deckTop});
            outerPillars.add(info);
            decks.add(new DeckInfo(pcx, pcz, deckTop, padR, -1));
            // Land the bridge on the guaranteed ring-pad rim point facing the tower (the pillar trunk itself keeps
            // rising above the deck, so a bridge aimed at the pillar axis would dead-end inside rock).
            return new double[]{px + Math.cos(bridgeAng) * bridgeR, pz + Math.sin(bridgeAng) * bridgeR, deckTop};
        }

        int bridgeTopAt(int startTop, int endTop, double archH, double t, double holdStart, double holdEnd) {
            double mid = Math.max(1e-6, 1.0 - holdStart - holdEnd);
            double u = clamp((t - holdStart) / mid, 0.0, 1.0);
            double ts = u * u * (3.0 - 2.0 * u);
            double s = Math.sin(Math.PI * u);
            return (int) Math.round(startTop + (endTop - startTop) * ts + archH * s * s);
        }

        double bridgeArchHeight(int samples, double sc, int startTop, int endTop,
                                double holdStart, double holdEnd) {
            double desired = (1.4 + 1.5 * rng.nextDouble()) * sc;
            // Keep the per-sample vertical change below one block (including the smoothstep/arch slopes) so
            // consecutive bridge pads round to a walkable 1-block staircase and can never create a 2-block step.
            double midSamples = samples * Math.max(0.05, 1.0 - holdStart - holdEnd);
            double room = 0.86 * midSamples - 1.5 * Math.abs(endTop - startTop);
            double limit = Math.max(0.2, room / Math.PI);
            return Math.min(desired, limit);
        }

        double bridgeHold(double trunkRadius, double chord) {
            double dist = trunkRadius * 1.10 + 2.2 * this.s;
            return Math.min(0.30, dist / Math.max(1.0, chord));
        }

        void buildOuterBridge(double ax, double az, double bx, double bz, int startTop, int endTop, double widthMul,
                              double startHoldDist, double endHoldDist, double[] supportTs) {
            double sc = this.s;
            double dx = bx - ax;
            double dz = bz - az;
            double chord = Math.hypot(dx, dz);
            if (chord < 4.0) {
                return;
            }
            double nx = -dz / chord;
            double nz = dx / chord;
            double bow = (rng.nextBoolean() ? 1.0 : -1.0) * (3.0 + 2.5 * rng.nextDouble()) * sc;
            double mx = (ax + bx) * 0.5 + nx * bow;
            double mz = (az + bz) * 0.5 + nz * bow;
            int samples = Math.max(8, (int) Math.ceil(chord / (2.05 * sc)));
            double holdStart = Math.min(0.32, startHoldDist / Math.max(1.0, chord));
            double holdEnd = Math.min(0.32, endHoldDist / Math.max(1.0, chord));
            if (holdStart + holdEnd > 0.54) {
                double k = 0.54 / (holdStart + holdEnd);
                holdStart *= k;
                holdEnd *= k;
            }
            double archH = this.bridgeArchHeight(samples, sc, startTop, endTop, holdStart, holdEnd);
            double spacing = chord / samples;
            double[] xs = new double[samples + 1];
            double[] zs = new double[samples + 1];
            for (int i = 0; i <= samples; i++) {
                double t = i / (double) samples;
                double u = 1.0 - t;
                xs[i] = u * u * ax + 2 * u * t * mx + t * t * bx;
                zs[i] = u * u * az + 2 * u * t * mz + t * t * bz;
            }
            for (int i = 0; i <= samples; i++) {
                double t = i / (double) samples;
                double px = xs[i];
                double pz = zs[i];
                double tanX;
                double tanZ;
                if (i == 0) {
                    tanX = xs[1] - xs[0];
                    tanZ = zs[1] - zs[0];
                } else if (i == samples) {
                    tanX = xs[i] - xs[i - 1];
                    tanZ = zs[i] - zs[i - 1];
                } else {
                    tanX = xs[i + 1] - xs[i - 1];
                    tanZ = zs[i + 1] - zs[i - 1];
                }
                double tangentAngle = Math.atan2(tanZ, tanX);
                int sampleTop = this.bridgeTopAt(startTop, endTop, archH, t, holdStart, holdEnd);
                addPad(px, pz, sampleTop, 2, Math.max(2.2 * sc, spacing * 0.82), 2.5 * sc * widthMul, tangentAngle,
                    4.0, KIND_BRIDGE);
                double arch = Math.sin(Math.PI * t);
                double ry = (1.8 + 1.0 * arch) * sc * 1.15;
                double cyBlob = sampleTop - (1.75 + 0.9 * arch) * sc * 1.15;
                addPrim(PrimitiveSculpt.blob(px, cyBlob, pz, Math.max(2.3 * sc, spacing * 0.78), ry,
                    2.65 * sc * widthMul, tangentAngle, 0.0, 0.0, rng.nextDouble() * Math.PI * 2.0,
                    rng.nextDouble() * Math.PI * 2.0), 3.4 * sc, cyBlob + ry + 0.5);
            }
            for (double t0 : supportTs) {
                double t = t0;
                double px = (1 - t) * (1 - t) * ax + 2 * t * (1 - t) * mx + t * t * bx;
                double pz = (1 - t) * (1 - t) * az + 2 * t * (1 - t) * mz + t * t * bz;
                double minPondQ = 1.0;
                for (int tries = 0; tries < 8; tries++) {
                    minPondQ = 1.0;
                    for (PondLobe lobe : lobes) {
                        minPondQ = Math.min(minPondQ, lobe.q(px - cx - lobe.ox, pz - cz - lobe.oz));
                    }
                    if (minPondQ >= 1.32 && distToPath(px, pz) >= 5.5 * sc) {
                        break;
                    }
                    double dir = t < 0.5 ? -1.0 : 1.0;
                    t = clamp(t + dir * 0.05, 0.06, 0.94);
                    px = (1 - t) * (1 - t) * ax + 2 * t * (1 - t) * mx + t * t * bx;
                    pz = (1 - t) * (1 - t) * az + 2 * t * (1 - t) * mz + t * t * bz;
                }
                if (minPondQ < 1.18 || distToPath(px, pz) < 5.0 * sc) {
                    continue; // keep the pond and the entry track clear of support columns
                }
                double sr = (3.4 + 0.9 * rng.nextDouble()) * sc;
                int supportTop = this.bridgeTopAt(startTop, endTop, archH, t, holdStart, holdEnd);
                double topY = supportTop - 1.8 * sc * 1.15;
                double ph = rng.nextDouble() * Math.PI * 2.0;
                addPrim(PrimitiveSculpt.cone(px, gy - Math.max(10.0, 16.0 * sc), pz, topY, sr * 0.86, sr * 0.84, 1.42, ang(px, pz),
                    0.12 * sc, 0.1 * sc, ph, ph + 1.7), sr * 1.55, topY + 1.0);
                addPrim(PrimitiveSculpt.blob(px, supportTop - 2.2 * sc * 1.15, pz, sr * 1.3, 1.8 * sc * 1.15,
                    sr * 1.25, ang(px, pz), 0.0, 0.0, ph + 2.9, ph + 0.5), sr * 1.55, supportTop);
                supports.add(new SupportInfo(px, pz, sr * 1.3));
            }
        }

        double ang(double x, double z) {
            return rng.nextDouble() * Math.PI;
        }

        void buildBridge(int ai, int bi, int levelIndex) {
            double sc = this.s;
            TowerInfo a = towers.get(ai);
            TowerInfo b = towers.get(bi);
            int startTop = a.deckTops()[levelIndex];
            int endTop = b.deckTops()[levelIndex];
            double ax = a.x();
            double az = a.z();
            double bx = b.x();
            double bz = b.z();
            double dx = bx - ax;
            double dz = bz - az;
            double chord = Math.hypot(dx, dz);
            if (chord < 4.0) {
                return;
            }
            double nx = -dz / chord;
            double nz = dx / chord;
            double bow = (rng.nextBoolean() ? 1.0 : -1.0) * (2.5 + 3.2 * rng.nextDouble()) * sc;
            double mx = (ax + bx) * 0.5 + nx * bow;
            double mz = (az + bz) * 0.5 + nz * bow;
            int samples = Math.max(6, (int) Math.ceil(chord / (2.05 * sc)));
            double holdStart = this.bridgeHold(a.trunkRadius(), chord);
            double holdEnd = this.bridgeHold(b.trunkRadius(), chord);
            if (holdStart + holdEnd > 0.54) {
                double k = 0.54 / (holdStart + holdEnd);
                holdStart *= k;
                holdEnd *= k;
            }
            double archH = this.bridgeArchHeight(samples, sc, startTop, endTop, holdStart, holdEnd);
            double spacing = chord / samples;
            double[] xs = new double[samples + 1];
            double[] zs = new double[samples + 1];
            for (int i = 0; i <= samples; i++) {
                double t = i / (double) samples;
                double u = 1.0 - t;
                xs[i] = u * u * ax + 2 * u * t * mx + t * t * bx;
                zs[i] = u * u * az + 2 * u * t * mz + t * t * bz;
            }
            for (int i = 0; i <= samples; i++) {
                double t = i / (double) samples;
                double px = xs[i];
                double pz = zs[i];
                double tanX;
                double tanZ;
                if (i == 0) {
                    tanX = xs[1] - xs[0];
                    tanZ = zs[1] - zs[0];
                } else if (i == samples) {
                    tanX = xs[i] - xs[i - 1];
                    tanZ = zs[i] - zs[i - 1];
                } else {
                    tanX = xs[i + 1] - xs[i - 1];
                    tanZ = zs[i + 1] - zs[i - 1];
                }
                double tangentAngle = Math.atan2(tanZ, tanX);
                // Inclined/arched walkable deck sample (step <= 1 block between consecutive samples).
                int sampleTop = this.bridgeTopAt(startTop, endTop, archH, t, holdStart, holdEnd);
                addPad(px, pz, sampleTop, 2, Math.max(2.2 * sc, spacing * 0.82), 2.55 * sc, tangentAngle, 4.0,
                    KIND_BRIDGE);
                // Thick petal blob below, deepest at mid-span -> hanging arch underside.
                double arch = Math.sin(Math.PI * t);
                double ry = (1.65 + 0.85 * arch) * sc * 1.15;
                double cyBlob = sampleTop - (1.75 + 0.8 * arch) * sc * 1.15;
                addPrim(PrimitiveSculpt.blob(px, cyBlob, pz, Math.max(2.3 * sc, spacing * 0.78), ry,
                    2.65 * sc, tangentAngle, (rng.nextDouble() * 2.0 - 1.0) * 0.08,
                    (rng.nextDouble() * 2.0 - 1.0) * 0.08, rng.nextDouble() * Math.PI * 2.0,
                    rng.nextDouble() * Math.PI * 2.0), 3.4 * sc, cyBlob + ry + 0.5);
            }
            // Thick supporting columns under longer spans.
            int supportCount = chord > 34.0 * sc ? 2 : (chord > 16.0 * sc ? 1 : 0);
            for (int k = 0; k < supportCount; k++) {
                double t = supportCount == 1 ? 0.5 : (k == 0 ? 0.34 : 0.66);
                t += (rng.nextDouble() * 2.0 - 1.0) * 0.035;
                double px = (1 - t) * (1 - t) * ax + 2 * t * (1 - t) * mx + t * t * bx;
                double pz = (1 - t) * (1 - t) * az + 2 * t * (1 - t) * mz + t * t * bz;
                // Keep supports out of the pond and off the entry track.
                for (int tries = 0; tries < 4; tries++) {
                    double q = 1.0;
                    for (PondLobe lobe : lobes) {
                        q = Math.min(q, lobe.q(px - cx - lobe.ox, pz - cz - lobe.oz));
                    }
                    boolean onPath = this.distToPath(px, pz) < 5.5 * sc;
                    if (q > 1.25 && !onPath) {
                        break;
                    }
                    t = clamp(t + 0.09, 0.12, 0.88);
                    px = (1 - t) * (1 - t) * ax + 2 * t * (1 - t) * mx + t * t * bx;
                    pz = (1 - t) * (1 - t) * az + 2 * t * (1 - t) * mz + t * t * bz;
                }
                double sr = (3.2 + 0.9 * rng.nextDouble()) * sc;
                int supportTop = this.bridgeTopAt(startTop, endTop, archH, t, holdStart, holdEnd);
                double topY = supportTop - 1.8 * sc * 1.15;
                double ph = rng.nextDouble() * Math.PI * 2.0;
                addPrim(PrimitiveSculpt.cone(px, gy - Math.max(10.0, 16.0 * sc), pz, topY, sr * 0.82, sr * 0.80, 1.42,
                    rng.nextDouble() * Math.PI, 0.1 * sc, 0.1 * sc, ph, ph + 1.9), sr * 1.55, topY + 1.0);
                addPrim(PrimitiveSculpt.blob(px, supportTop - 2.1 * sc * 1.15, pz, sr * 1.25, 1.7 * sc * 1.15,
                    sr * 1.2, rng.nextDouble() * Math.PI, 0.0, 0.0, ph + 2.7, ph + 0.4), sr * 1.5, supportTop);
                supports.add(new SupportInfo(px, pz, sr * 1.25));
            }
        }

        double distToPath(double px, double pz) {
            // Coarse estimate used only while placing supports before the final path polyline exists.
            double ang = Math.atan2(pz - cz, px - cx);
            double r = Math.hypot(px - cx, pz - cz);
            if (r < 24.0 * s) {
                return 0.0;
            }
            double d = Math.abs(Math.atan2(Math.sin(ang - entryAngle), Math.cos(ang - entryAngle)));
            return d * r;
        }

        void buildOuterSpires() {
            double sc = this.s;
            double[] rel = {0.95, 1.25, 2.75, 3.65, 4.25, 5.25};
            for (double relAng : rel) {
                double ang = entryAngle + relAng + (rng.nextDouble() * 2.0 - 1.0) * 0.08;
                double br = (2.8 + 1.8 * rng.nextDouble()) * sc;
                double h = (16.0 + 16.0 * rng.nextDouble()) * sc * V_SCALE;
                double rr = (57.0 + 6.0 * rng.nextDouble()) * sc;
                boolean ok = false;
                for (int attempt = 0; attempt < 3 && !ok; attempt++) {
                    double px = cx + Math.cos(ang) * rr;
                    double pz = cz + Math.sin(ang) * rr;
                    double clearance = 999.0;
                    for (TowerInfo t : towers) {
                        double need = (t.deckRadius() + 3.9 * sc) + br * 1.55 + 1.5 * sc;
                        clearance = Math.min(clearance, Math.hypot(px - t.x(), pz - t.z()) - need);
                    }
                    for (TowerInfo t : outerPillars) {
                        double need = t.deckRadius() + br * 1.55 + 2.0 * sc;
                        clearance = Math.min(clearance, Math.hypot(px - t.x(), pz - t.z()) - need);
                    }
                    for (Shell shell : shells) {
                        if (shell.ramp) {
                            clearance = Math.min(clearance,
                                shell.distanceToCenterline(px, pz) - (shell.wMid + br * 1.5 + 3.0 * sc));
                        }
                    }
                    if (clearance > 0.0) {
                        double ph = rng.nextDouble() * Math.PI * 2.0;
                        double topR = (0.65 + 0.3 * rng.nextDouble()) * sc;
                        addPrim(PrimitiveSculpt.cone(px, gy - Math.max(10.0, 16.0 * sc), pz, gy + h * 0.58, br * 0.86, br * 0.82,
                            1.32, ang, 0.2 * sc, 0.15 * sc, ph, ph + 1.7), br * 1.35, gy + h * 0.6);
                        addPrim(PrimitiveSculpt.cyl(px, gy - Math.max(10.0, 16.0 * sc), pz, br * 0.58, br * 0.54,
                            gy + h * 0.9, ang, 0.012, -0.01, 1.3 * sc, 0.2 * sc, 0.1 * sc, ph + 1.0, ph + 2.4),
                            br * 0.95, gy + h * 0.92);
                        double pScale = Math.max(2.0, (br * 0.5) / topR);
                        addPrim(PrimitiveSculpt.cone(px, gy + h * 0.62, pz, gy + h, topR, topR * 0.9, pScale,
                            ang, 0.4 * sc, 0.3 * sc, ph + 2.6, ph + 0.9), br * 0.8, gy + h + 1.0);
                        if (rng.nextDouble() < 0.55) {
                            double capY = gy + h * (0.46 + 0.12 * rng.nextDouble());
                            addPrim(PrimitiveSculpt.disc(px + Math.cos(ang) * br * 0.3, capY, pz + Math.sin(ang) * br * 0.3,
                                br * 1.5, br * 1.35, 1.0 * sc, ang, 0.2 * sc, -0.15 * sc, ph + 3.1, ph + 1.2),
                                br * 2.0, capY + 1.5);
                        }
                        ok = true;
                    } else {
                        rr += 3.5 * sc;
                    }
                }
            }
        }

        void addTowerCuts(TowerInfo tower) {
            double sc = this.s;
            double tx = tower.x();
            double tz = tower.z();
            double tr = tower.trunkRadius();
            int topY = tower.topY();
            double height = topY - gy;
            int[] deckTops = tower.deckTops();
            boolean slender = tower.baseRadius() < 6.0 * sc;

            // Ground-level through-arch in wide tower bases (skipped on slender bridge pillars, where it would
            // sever the column from its root).
            if (!slender && height > 34.0 * sc) {
                double archY = gy + (3.6 + 0.8 * rng.nextDouble()) * sc;
                addCut(tx, archY, tz, tr * 2.4, (2.7 + 0.7 * rng.nextDouble()) * sc,
                    (2.6 + 0.7 * rng.nextDouble()) * sc, rng.nextDouble() * Math.PI);
            }

            // Large oval through-windows (one on shorter/slender towers, two on taller wide ones).
            int windows = (!slender && height > 42.0 * sc * V_SCALE) ? 2 : 1;
            double lastWy = -9999.0;
            for (int w = 0; w < windows; w++) {
                double winRy = (2.4 + 1.0 * rng.nextDouble()) * sc;
                double winRz = (2.2 + 0.9 * rng.nextDouble()) * sc;
                double wy = gy + height * (w == 0 ? 0.46 + 0.08 * rng.nextDouble() : 0.60 + 0.06 * rng.nextDouble());
                for (int guard = 0; guard < 5; guard++) {
                    boolean bad = Math.abs(wy - lastWy) < 7.0 * sc;
                    for (int d : deckTops) {
                        if (Math.abs(wy - d) < 4.2 * sc) {
                            bad = true;
                            break;
                        }
                    }
                    if (!bad) {
                        break;
                    }
                    wy += 4.0 * sc;
                }
                // Keep cuts clear of the tapered peak / top crown so no peak cap can be severed and float.
                double maxWy = gy + height * 0.60 - winRy * 1.3;
                if (windows > 1) {
                    maxWy = gy + height * 0.68 - winRy * 1.3;
                }
                wy = clamp(wy, gy + 8.0 * sc, Math.max(gy + 8.0 * sc, maxWy));
                lastWy = wy;
                double winAng = rng.nextDouble() * Math.PI;
                addCut(tx, wy, tz, tr * 2.25, winRy, winRz, winAng);
            }

            // Clustered noise-eaten bites on the outer flank.
            int clusters = (!slender && height > 30.0 * sc) ? 2 : 1;
            for (int c = 0; c < clusters; c++) {
                double baseAng = rng.nextDouble() * Math.PI * 2.0;
                double cy = gy + height * (0.20 + 0.28 * rng.nextDouble());
                boolean adjusted = true;
                for (int guard = 0; guard < 5 && adjusted; guard++) {
                    adjusted = false;
                    for (int d : deckTops) {
                        if (Math.abs(cy - d) < 4.4 * sc || Math.abs(cy - lastWy) < 4.5 * sc) {
                            cy += 4.2 * sc;
                            adjusted = true;
                            break;
                        }
                    }
                }
                cy = clamp(cy, gy + 7.0 * sc, topY - 6.0 * sc);
                int n = 4 + rng.nextInt(3);
                double bend = (rng.nextDouble() - 0.5) * 1.6 * sc;
                for (int k = 0; k < n; k++) {
                    double phi = baseAng + (rng.nextDouble() - 0.5) * 0.9;
                    double rad = tr * (0.88 + 0.10 * rng.nextDouble());
                    double px = tx + Math.cos(phi) * rad - Math.sin(phi) * bend * (rng.nextDouble() * 2 - 1);
                    double pz = tz + Math.sin(phi) * rad + Math.cos(phi) * bend * (rng.nextDouble() * 2 - 1);
                    double py = cy + (rng.nextDouble() * 2.0 - 1.0) * 2.4 * sc;
                    addCut(px, py, pz, (1.2 + 1.3 * rng.nextDouble()) * sc, (1.1 + 1.1 * rng.nextDouble()) * sc,
                        (1.2 + 1.3 * rng.nextDouble()) * sc, rng.nextDouble() * Math.PI);
                }
            }
            // A second small pocket / entry arch on one side of the trunk near the lower third.
            if (!slender && height > 26.0 * sc) {
                double pa = rng.nextDouble() * Math.PI * 2.0;
                double pr = tr * 0.86;
                addCut(tx + Math.cos(pa) * pr, gy + height * 0.36, tz + Math.sin(pa) * pr,
                    (1.7 + 0.8 * rng.nextDouble()) * sc, (2.0 + 0.8 * rng.nextDouble()) * sc,
                    (1.6 + 0.8 * rng.nextDouble()) * sc, rng.nextDouble() * Math.PI);
            }
        }

        void addDeckRimCuts(DeckInfo deck) {
            double sc = this.s;
            double radius = deck.radius();
            if (radius < 8.0 * sc) {
                return;
            }
            int bites = radius > 10.5 * sc ? 2 : 1;
            for (int i = 0; i < bites; i++) {
                double a = rng.nextDouble() * Math.PI * 2.0;
                double r = radius + (1.4 + 1.5 * rng.nextDouble()) * sc;
                double px = deck.x() + Math.cos(a) * r;
                double pz = deck.z() + Math.sin(a) * r;
                double py = deck.topBlock() - 2.2 * sc;
                addCut(px, py, pz, (1.7 + 1.0 * rng.nextDouble()) * sc, (1.5 + 0.7 * rng.nextDouble()) * sc,
                    (1.7 + 1.0 * rng.nextDouble()) * sc, a + (rng.nextDouble() * 0.8 - 0.4));
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Math helpers
    // ---------------------------------------------------------------------------------------------

    private static List<int[]> subtractIntervals(List<int[]> spans, List<int[]> cuts) {
        if (spans.isEmpty() || cuts.isEmpty()) {
            return spans;
        }
        List<int[]> current = new ArrayList<>(spans);
        for (int[] cut : cuts) {
            int clo = cut[0];
            int chi = cut[1];
            if (chi < clo) {
                continue;
            }
            List<int[]> next = new ArrayList<>(current.size() + 2);
            for (int[] sp : current) {
                if (chi < sp[0] || clo > sp[1]) {
                    next.add(sp);
                } else {
                    if (clo > sp[0]) {
                        next.add(new int[]{sp[0], clo - 1});
                    }
                    if (chi < sp[1]) {
                        next.add(new int[]{chi + 1, sp[1]});
                    }
                }
            }
            current = next;
            if (current.isEmpty()) {
                break;
            }
        }
        return current;
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        if (edge0 == edge1) {
            return x < edge0 ? 0.0 : 1.0;
        }
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static long mix(long seed, long a, long b, long c) {
        long h = seed ^ 0x9E3779B97F4A7C15L;
        h ^= a * 0xBF58476D1CE4E5B9L;
        h ^= Long.rotateLeft(b * 0x94D049BB133111EBL, 27);
        h ^= Long.rotateLeft(c * 0xD6E8FEB86659FD93L, 41);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return h;
    }
}
