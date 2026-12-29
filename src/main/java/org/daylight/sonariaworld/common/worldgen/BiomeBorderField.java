package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Vanilla-like climate-space biome layout and border metric for the combined all-biomes world.
 *
 * <p>Low-frequency climate noise forms a continuous 2D climate point at every world column. Biome centres are placed
 * on a fixed 16-slot ring in climate space (empty slots are ignored, not interpolated), and each column picks the
 * nearest centre. Known biomes therefore keep exactly the same centre/size/neighbours when future biomes are added;
 * new biomes occupy reserved empty slots instead of rotating or squeezing existing ones. The floating-islands ocean
 * biome owns three separate sea centres (interleaved between land biomes), producing several narrower seas rather than
 * one giant ocean, with one sea next to Mountains. Biome size is controlled by a centre's radius (closer to the origin
 * claims a larger Voronoi share) and adjacency by its slot position.</p>
 *
 * <p>Terrain blend margins use the continuous Voronoi gap {@code d2 - d1} (never the local {@code 2*len}) so terrain
 * heights stay continuous across Voronoi corners. The ocean weight uses the true real-block distance to the nearest
 * individual Voronoi border (minimum over every other centre of signed bisector distance divided by its block-space
 * gradient), giving one smooth, uniform coast profile without jumps at triple points.</p>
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
    private static final double CENTER_ROTATION = 0.65;

    // Fixed layout: 16 angular slots, existing biomes occupy fixed slots forever; empty slots are reserved for future
    // biomes so adding a biome never moves/rescales existing ones. Each sea slot is an independent sea patch.
    private static final int LAYOUT_SLOTS = 16;
    private static final double CENTER_RADIUS = 0.58;
    private static final double ARCH_CENTER_RADIUS = 0.600;
    private static final double VOLCANO_CENTER_RADIUS = 0.549;
    private static final double LAYERED_CENTER_RADIUS = 0.543;
    private static final double PLAINS_CENTER_RADIUS = 0.563;
    private static final double REDWOODS_CENTER_RADIUS = 0.584;
    private static final double SWAMP_CENTER_RADIUS = 0.670;
    private static final double TUNDRA_CENTER_RADIUS = 0.699;
    private static final double MOUNTAINS_CENTER_RADIUS = 0.780;
    private static final double FLOWER_CAVE_CENTER_RADIUS = 0.545;
    private static final double SEA_A_RADIUS = 0.645;
    private static final double SEA_B_RADIUS = 0.700;
    private static final double SEA_C_RADIUS = 0.739;
    private static final int SLOT_ARCH = 0;
    private static final int SLOT_VOLCANO = 1;
    private static final int SLOT_LAYERED = 2;
    private static final int SLOT_FLOWER_CAVE = 3;
    private static final int SLOT_PLAINS = 4;
    private static final int SLOT_REDWOODS = 5;
    private static final int SLOT_SEA_A = 6;
    private static final int SLOT_SWAMP = 8;
    private static final int SLOT_SEA_B = 9;
    private static final int SLOT_TUNDRA = 11;
    private static final int SLOT_MOUNTAINS = 12;
    private static final int SLOT_SEA_C = 14;
    private static final int[] FREE_SLOTS = {3, 7, 10, 13, 15};

    /**
     * Ocean coast transition width in climate-space signed bisector distance (continuous minimum over all other
     * centres). Using a fixed climate scale instead of dividing by the local climate gradient avoids gradient-cancel
     * spikes/cliffs and Voronoi-corner jumps; W=0.12 leaves ~49% of the ocean region flooded with gentle shores.
     */
    private static final double OCEAN_CLIMATE_MARGIN = 0.12;
    /** Fixed normalisation for non-ocean terrain blend margins (typical 2*centre distance in the 16-slot ring). */
    private static final double STANDARD_GAP_NORM = 0.58;
    /**
     * Minimum low-frequency ocean blend weight for a column to belong to the Floating Islands ocean biome. The outer
     * dry part of each sea Voronoi cell (weight below this) is assigned to the neighbouring land biome instead, so
     * narrow seas do not leave large isolated "floating islands" biome patches far inland inside desert/forest.
     * The remaining floating biome covers the actual water plus a narrow dry beach/coast strip.
     */
    public static final double OCEAN_BIOME_MIN_WEIGHT = 0.35;

    private static volatile int biomeCount = 1;
    private static volatile int archIndex = -1;
    private static volatile int redwoodsIndex = -1;
    private static volatile int tundraIndex = -1;
    private static volatile int swampIndex = -1;
    private static volatile int volcanoIndex = -1;
    private static volatile int layeredIndex = -1;
    private static volatile int plainsIndex = -1;
    private static volatile int mountainsIndex = -1;
    private static volatile int flowerCaveIndex = -1;
    private static volatile int floatingIslandsIndex = -1;
    private static volatile int seaIndex = -1;
    private static volatile AnchorLayout anchorLayout;

    private static final Object LAYOUT_LOCK = new Object();
    private static volatile int layoutRevision = 0;
    private static volatile Layout cachedLayout;

    private static final ThreadLocal<double[]> CLIMATE_GRAD_BUF = ThreadLocal.withInitial(() -> new double[36]);
    private static final ThreadLocal<double[]> CLIMATE_SMOOTH_BUF = ThreadLocal.withInitial(() -> new double[20]);

    private BiomeBorderField() {
    }

    private static void invalidateLayout() {
        layoutRevision++;
        cachedLayout = null;
    }

    public static void setBiomeCount(int count) {
        biomeCount = Math.max(1, count);
        invalidateLayout();
    }

    public static int biomeCount() {
        return biomeCount;
    }

    public static void setArchIndex(int index) {
        archIndex = index;
        invalidateLayout();
    }

    public static int archIndex() {
        return archIndex;
    }

    public static void setRedwoodsIndex(int index) {
        redwoodsIndex = index;
        invalidateLayout();
    }

    public static int redwoodsIndex() {
        return redwoodsIndex;
    }

    public static void setTundraIndex(int index) {
        tundraIndex = index;
        invalidateLayout();
    }

    public static int tundraIndex() {
        return tundraIndex;
    }

    public static void setSwampIndex(int index) {
        swampIndex = index;
        invalidateLayout();
    }

    public static int swampIndex() {
        return swampIndex;
    }

    public static void setVolcanoIndex(int index) {
        volcanoIndex = index;
        invalidateLayout();
    }

    public static int volcanoIndex() {
        return volcanoIndex;
    }

    public static void setLayeredIndex(int index) {
        layeredIndex = index;
        invalidateLayout();
    }

    public static int layeredIndex() {
        return layeredIndex;
    }

    public static void setPlainsIndex(int index) {
        plainsIndex = index;
        invalidateLayout();
    }

    public static int plainsIndex() {
        return plainsIndex;
    }

    public static void setMountainsIndex(int index) {
        mountainsIndex = index;
        invalidateLayout();
    }

    public static int mountainsIndex() {
        return mountainsIndex;
    }

    public static void setFlowerCaveIndex(int index) {
        flowerCaveIndex = index;
        invalidateLayout();
    }

    public static int flowerCaveIndex() {
        return flowerCaveIndex;
    }

    public static void setFloatingIslandsIndex(int index) {
        floatingIslandsIndex = index;
        invalidateLayout();
    }

    public static int floatingIslandsIndex() {
        return floatingIslandsIndex;
    }

    public static void setSeaIndex(int index) {
        seaIndex = index;
        invalidateLayout();
    }

    public static int seaIndex() {
        return seaIndex;
    }

    /** Activates (or clears) the hand-anchored circular world layout instead of the climate Voronoi layout. */
    public static void setAnchorLayout(AnchorLayout layout) {
        anchorLayout = layout;
        invalidateLayout();
    }

    public static AnchorLayout anchorLayout() {
        return anchorLayout;
    }

    public static boolean isAnchorWorld() {
        return anchorLayout != null;
    }

    /** Rebinds the active anchor layout to a world seed (jitter/edge noise are seed-dependent). */
    public static void updateAnchorSeed(long seed) {
        AnchorLayout current = anchorLayout;
        if (current != null) {
            updateAnchorSeed(seed, current.radius());
        }
    }

    /** Rebinds the active anchor layout to a world seed and circle radius (blocks). */
    public static void updateAnchorSeed(long seed, double radius) {
        AnchorLayout current = anchorLayout;
        if (current == null || current.seed() != seed || Math.abs(current.radius() - radius) > 1.0e-6) {
            anchorLayout = AnchorLayout.create(seed, radius);
            invalidateLayout();
        }
    }

    static boolean isOceanOwner(int owner) {
        return owner == floatingIslandsIndex || (seaIndex >= 0 && owner == seaIndex);
    }

    private static final class Layout {
        final int revision;
        final int n;
        final double[] cx;
        final double[] cz;
        final int[] owner;
        final int[] group;

        Layout(int revision, double[] cx, double[] cz, int[] owner, int[] group) {
            this.revision = revision;
            this.n = cx.length;
            this.cx = cx;
            this.cz = cz;
            this.owner = owner;
            this.group = group;
        }
    }

    private static boolean isSpecialIndex(int i) {
        return i == redwoodsIndex || i == tundraIndex || i == swampIndex || i == volcanoIndex
            || i == layeredIndex || i == plainsIndex || i == mountainsIndex || i == flowerCaveIndex
            || i == floatingIslandsIndex || (seaIndex >= 0 && i == seaIndex);
    }

    static int groupForOwner(int owner) {
        if (owner < 0) return -1;
        if (owner == redwoodsIndex) return 0;
        if (owner == tundraIndex) return 1;
        if (owner == swampIndex) return 2;
        if (owner == volcanoIndex) return 3;
        if (owner == plainsIndex) return 4;
        if (owner == mountainsIndex) return 5;
        if (isOceanOwner(owner)) return 6;
        if (owner == flowerCaveIndex) return 7;
        return -1;
    }

    private static Layout layout() {
        Layout l = cachedLayout;
        if (l != null && l.revision == layoutRevision) {
            return l;
        }
        synchronized (LAYOUT_LOCK) {
            l = cachedLayout;
            if (l != null && l.revision == layoutRevision) {
                return l;
            }
            int count = biomeCount;
            List<double[]> centers = new ArrayList<>();
            List<Integer> owners = new ArrayList<>();
            // {slot, radius, owner}
            if (count <= 1) {
                addCenter(centers, owners, 0, 0.0, 0.0, 0);
            } else {
                int usedArch = archIndex;
                if (usedArch < 0 || usedArch >= count || isSpecialIndex(usedArch)) {
                    usedArch = -1;
                    for (int i = 0; i < count; i++) {
                        if (!isSpecialIndex(i)) {
                            usedArch = i;
                            break;
                        }
                    }
                }
                if (usedArch >= 0) {
                    addSlotCenter(centers, owners, usedArch, SLOT_ARCH, ARCH_CENTER_RADIUS);
                }
                addKnown(centers, owners, volcanoIndex, count, SLOT_VOLCANO, VOLCANO_CENTER_RADIUS);
                addKnown(centers, owners, layeredIndex, count, SLOT_LAYERED, LAYERED_CENTER_RADIUS);
                addKnown(centers, owners, flowerCaveIndex, count, SLOT_FLOWER_CAVE, FLOWER_CAVE_CENTER_RADIUS);
                addKnown(centers, owners, plainsIndex, count, SLOT_PLAINS, PLAINS_CENTER_RADIUS);
                addKnown(centers, owners, redwoodsIndex, count, SLOT_REDWOODS, REDWOODS_CENTER_RADIUS);
                addKnown(centers, owners, floatingIslandsIndex, count, SLOT_SEA_A, SEA_A_RADIUS);
                addKnown(centers, owners, swampIndex, count, SLOT_SWAMP, SWAMP_CENTER_RADIUS);
                addKnown(centers, owners, floatingIslandsIndex, count, SLOT_SEA_B, SEA_B_RADIUS);
                addKnown(centers, owners, tundraIndex, count, SLOT_TUNDRA, TUNDRA_CENTER_RADIUS);
                addKnown(centers, owners, mountainsIndex, count, SLOT_MOUNTAINS, MOUNTAINS_CENTER_RADIUS);
                addKnown(centers, owners, floatingIslandsIndex, count, SLOT_SEA_C, SEA_C_RADIUS);
                // Future/unknown biome indices occupy the reserved free slots without moving any existing centre.
                int extra = 0;
                int freePtr = 0;
                for (int i = 0; i < count; i++) {
                    if (i == usedArch || isSpecialIndex(i)) {
                        continue;
                    }
                    double slot;
                    if (freePtr < FREE_SLOTS.length) {
                        while (freePtr < FREE_SLOTS.length && flowerCaveIndex >= 0
                            && FREE_SLOTS[freePtr] == SLOT_FLOWER_CAVE) {
                            freePtr++;
                        }
                        slot = freePtr < FREE_SLOTS.length ? FREE_SLOTS[freePtr++] : 15.0 + extra * 0.37;
                    } else {
                        slot = 15.0 + (extra - FREE_SLOTS.length + 1) * 0.37;
                    }
                    addSlotCenter(centers, owners, i, slot, CENTER_RADIUS);
                    extra++;
                }
            }
            // Sort by slot angle for deterministic iteration, not required for correctness.
            Integer[] order = new Integer[centers.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            List<Integer> finalOwners = owners;
            java.util.Arrays.sort(order, Comparator.comparingDouble(o -> Math.atan2(centers.get(o)[1], centers.get(o)[0])));
            int n = centers.size();
            double[] cx = new double[n];
            double[] cz = new double[n];
            int[] owner = new int[n];
            int[] group = new int[n];
            for (int i = 0; i < n; i++) {
                int src = order[i];
                cx[i] = centers.get(src)[0];
                cz[i] = centers.get(src)[1];
                owner[i] = finalOwners.get(src);
                group[i] = groupForOwner(owner[i]);
            }
            l = new Layout(layoutRevision, cx, cz, owner, group);
            cachedLayout = l;
            return l;
        }
    }

    private static void addKnown(List<double[]> centers, List<Integer> owners, int index, int count,
                                 double slot, double radius) {
        if (index >= 0 && index < count) {
            addSlotCenter(centers, owners, index, slot, radius);
        }
    }

    private static void addSlotCenter(List<double[]> centers, List<Integer> owners, int ownerIndex,
                                      double slot, double radius) {
        double angle = CENTER_ROTATION + slot * (Math.PI * 2.0 / LAYOUT_SLOTS);
        centers.add(new double[]{radius * Math.cos(angle), radius * Math.sin(angle)});
        owners.add(ownerIndex);
    }

    private static void addCenter(List<double[]> centers, List<Integer> owners, int ownerIndex,
                                  double x, double z, int unused) {
        centers.add(new double[]{x, z});
        owners.add(ownerIndex);
    }

    /**
     * Smooth 0..1 combined terrain blend weights in one low-frequency climate evaluation:
     * {@code out[0] = Redwoods weight}, {@code out[1] = Tundra weight}, {@code out[2] = Swamp weight},
     * {@code out[3] = Volcano weight}, {@code out[4] = Plains weight (length >= 5)},
     * {@code out[5] = Mountains weight (length >= 6)}, {@code out[6] = Floating Islands ocean weight (length >= 7)},
     * {@code out[7] = Flower Cave weight (length >= 8)}.
     * At most one nonzero group; ocean weight uses real-block distance to the nearest Voronoi border of the current
     * sea centre (minimum over all other centres) over a uniform 110-block coast ramp.
     */
    public static void lowSpecialWeights(double x, double z, double flatMargin, double blendMargin, double[] out) {
        out[0] = 0.0;
        out[1] = 0.0;
        if (out.length > 2) out[2] = 0.0;
        if (out.length > 3) out[3] = 0.0;
        if (out.length > 4) out[4] = 0.0;
        if (out.length > 5) out[5] = 0.0;
        if (out.length > 6) out[6] = 0.0;
        if (out.length > 7) out[7] = 0.0;
        if (biomeCount <= 1) {
            return;
        }
        if (anchorLayout != null) {
            anchorLayout.fillWeights(x, z, out);
            return;
        }
        Layout L = layout();
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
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
        if (first < 0 || second < 0) {
            return;
        }
        int group = L.group[first];
        if (group < 0 || group >= out.length) {
            return;
        }
        if (group == 6) {
            out[6] = oceanWeight(L, a, b, first, d1);
            return;
        }
        double gap = Math.max(0.0, d2 - d1);
        double margin = gap / STANDARD_GAP_NORM;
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
     * Ocean group weight at low-frequency climate (a,b) for nearest centre {@code first} at squared distance
     * {@code d1sq}: continuous minimum of signed bisector margins over every other centre, smoothstepped over
     * {@code OCEAN_CLIMATE_MARGIN} and boosted. No local-gradient division (which used to spike into coast cliffs).
     */
    private static double oceanWeight(Layout L, double a, double b, int first, double d1sq) {
        if (first < 0) {
            return 0.0;
        }
        double c1x = L.cx[first];
        double c1z = L.cz[first];
        double bestMargin = Double.MAX_VALUE;
        for (int j = 0; j < L.n; j++) {
            if (j == first) {
                continue;
            }
            double cjx = L.cx[j];
            double cjz = L.cz[j];
            double len = Math.hypot(c1x - cjx, c1z - cjz);
            if (len < 1.0e-9) {
                continue;
            }
            double vjx = a - cjx;
            double vjz = b - cjz;
            double djsq = vjx * vjx + vjz * vjz;
            double m = (djsq - d1sq) / (2.0 * len);
            if (m < bestMargin) {
                bestMargin = m;
            }
        }
        if (bestMargin == Double.MAX_VALUE || bestMargin <= 0.0) {
            return 0.0;
        }
        if (bestMargin >= OCEAN_CLIMATE_MARGIN) {
            return 1.0;
        }
        double ot = bestMargin / OCEAN_CLIMATE_MARGIN;
        double os = ot * ot * (3.0 - 2.0 * ot);
        return 1.0 - (1.0 - os) * (1.0 - os);
    }

    /** Nearest centre owner that is not part of the ocean group, for the dry outer sea Voronoi zone. */
    private static int nearestNonOceanOwner(Layout L, double a, double b) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            if (L.group[i] == 6) {
                continue;
            }
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best < 0 ? -1 : L.owner[best];
    }

    /** Smooth 0..1 terrain blend weight for Redwoods in combined mode. */
    public static double lowRedwoodsWeight(double x, double z, double flatMargin, double blendMargin) {
        int red = redwoodsIndex;
        if (biomeCount <= 1 || red < 0 || red >= biomeCount) {
            return 0.0;
        }
        if (anchorLayout != null) {
            double[] tmp = new double[7];
            anchorLayout.fillWeights(x, z, tmp);
            return tmp[0];
        }
        Layout L = layout();
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        int second = -1;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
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
        if (first < 0 || L.owner[first] != red || second < 0) {
            return 0.0;
        }
        double margin = Math.max(0.0, d2 - d1) / STANDARD_GAP_NORM;
        if (margin <= flatMargin) {
            return 0.0;
        }
        if (margin >= flatMargin + blendMargin) {
            return 1.0;
        }
        double t = (margin - flatMargin) / blendMargin;
        return t * t * (3.0 - 2.0 * t);
    }

    /** Continuous squared bisector gap between the nearest and second-nearest high-level centres. */
    public static double lowGap(double x, double z) {
        if (biomeCount <= 1) {
            return 1.0;
        }
        if (anchorLayout != null) {
            return anchorLayout.borderDistance(x, z, false) * 2.0;
        }
        Layout L = layout();
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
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

    /**
     * Nearest low-frequency biome owner that is not the Floating Islands ocean (the adjacent land biome for ocean
     * coast columns), or -1 when no land owner exists.
     */
    public static int lowNearestNonOceanIndex(double x, double z) {
        if (biomeCount <= 1) {
            return -1;
        }
        if (anchorLayout != null) {
            return anchorLayout.nearestNonOceanOwner(x, z);
        }
        Layout L = layout();
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int other = -1;
        double otherD = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            if (floatingIslandsIndex >= 0 && L.owner[i] == floatingIslandsIndex) {
                continue;
            }
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
            double d = dx * dx + dz * dz;
            if (d < otherD) {
                otherD = d;
                other = i;
            }
        }
        return other < 0 ? -1 : L.owner[other];
    }

    /** Nearest biome owner for a block position (full climate); quantised consistently with biome source. */
    public static int biomeIndexAt(double x, double z, int regionBlocks, int count) {
        if (biomeCount <= 1) {
            return 0;
        }
        if (anchorLayout != null) {
            return anchorLayout.biomeIndexAt(x, z, true);
        }
        Layout L = layout();
        double a = climateA(x, z);
        double b = climateB(x, z);
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best >= 0 && L.group[best] == 6) {
            double[] low = CLIMATE_SMOOTH_BUF.get();
            climateLowWithGradient(x, z, low);
            double la = low[0];
            double lb = low[1];
            int lowFirst = -1;
            double lowD1 = Double.MAX_VALUE;
            for (int i = 0; i < L.n; i++) {
                double dx = la - L.cx[i];
                double dz = lb - L.cz[i];
                double d = dx * dx + dz * dz;
                if (d < lowD1) {
                    lowD1 = d;
                    lowFirst = i;
                }
            }
            if (lowFirst < 0 || oceanWeight(L, la, lb, lowFirst, lowD1) < OCEAN_BIOME_MIN_WEIGHT) {
                int alt = nearestNonOceanOwner(L, a, b);
                if (alt >= 0) {
                    return alt;
                }
            }
        }
        return best < 0 ? 0 : L.owner[best];
    }

    /** Index of the nearest biome owner using only the low-frequency climate (no fine border jitter). */
    public static int lowBiomeIndexAt(double x, double z, int regionBlocks, int count) {
        if (biomeCount <= 1) {
            return 0;
        }
        if (anchorLayout != null) {
            return anchorLayout.biomeIndexAt(x, z, false);
        }
        Layout L = layout();
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best >= 0 && L.group[best] == 6
            && oceanWeight(L, a, b, best, bestD) < OCEAN_BIOME_MIN_WEIGHT) {
            int alt = nearestNonOceanOwner(L, a, b);
            if (alt >= 0) {
                return alt;
            }
        }
        return best < 0 ? 0 : L.owner[best];
    }

    /** Low-frequency normalized margin to nearest border (continuous gap / fixed norm). */
    public static double lowBorderMargin(double x, double z) {
        if (biomeCount <= 1) {
            return 1.0;
        }
        return lowGap(x, z) / STANDARD_GAP_NORM;
    }

    /**
     * Smooth approximate real-space distance (blocks) to the nearest border with a biome of a different owner, using
     * low-frequency climate and gradient. Used for terrain/feature border clearance.
     */
    public static double borderDistanceSmooth(double x, double z, int regionBlocks) {
        if (biomeCount <= 1) {
            return Double.MAX_VALUE;
        }
        if (anchorLayout != null) {
            return anchorLayout.borderDistance(x, z, false);
        }
        Layout L = layout();
        double[] g = CLIMATE_SMOOTH_BUF.get();
        climateLowWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        int first = -1;
        double d1 = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d1 = d;
                first = i;
            }
        }
        if (first < 0) {
            return Double.MAX_VALUE;
        }
        int owner = L.owner[first];
        double c1x = L.cx[first];
        double c1z = L.cz[first];
        double best = Double.MAX_VALUE;
        for (int j = 0; j < L.n; j++) {
            if (L.owner[j] == owner) {
                continue;
            }
            double cjx = L.cx[j];
            double cjz = L.cz[j];
            double vx = c1x - cjx;
            double vz = c1z - cjz;
            double len = Math.sqrt(vx * vx + vz * vz);
            if (len < 1.0e-9) {
                continue;
            }
            double dx = a - cjx;
            double dz = b - cjz;
            double djsq = dx * dx + dz * dz;
            double m = Math.max(0.0, (djsq - d1) / (2.0 * len));
            double ux = vx / len;
            double uz = vz / len;
            double gradX = ux * g[2] + uz * g[4];
            double gradZ = ux * g[3] + uz * g[5];
            double fullGrad = Math.sqrt(gradX * gradX + gradZ * gradZ);
            double lowGradX = ux * g[6] + uz * g[8];
            double lowGradZ = ux * g[7] + uz * g[9];
            double lowGrad = Math.sqrt(lowGradX * lowGradX + lowGradZ * lowGradZ);
            double grad = Math.max(fullGrad, lowGrad);
            if (grad < 1.0e-6) {
                continue;
            }
            double dist = m / grad;
            if (dist < best) {
                best = dist;
            }
        }
        return best == Double.MAX_VALUE ? 100000.0 : best;
    }

    /**
     * Approximate real-space distance in blocks to the nearest border with a biome of a different owner, using the
     * full climate including fine jagged border octaves. Zero exactly on a Voronoi bisector.
     */
    public static double borderDistanceWarped(double x, double z, int regionBlocks) {
        if (biomeCount <= 1) {
            return Double.MAX_VALUE;
        }
        if (anchorLayout != null) {
            return anchorLayout.borderDistance(x, z, true);
        }
        Layout L = layout();
        double[] g = CLIMATE_GRAD_BUF.get();
        climateWithGradient(x, z, g);
        double a = g[0];
        double b = g[1];
        double adx = g[2];
        double adz = g[3];
        double bdx = g[4];
        double bdz = g[5];
        int first = -1;
        double d1 = Double.MAX_VALUE;
        for (int i = 0; i < L.n; i++) {
            double dx = a - L.cx[i];
            double dz = b - L.cz[i];
            double d = dx * dx + dz * dz;
            if (d < d1) {
                d1 = d;
                first = i;
            }
        }
        if (first < 0) {
            return Double.MAX_VALUE;
        }
        int owner = L.owner[first];
        double c1x = L.cx[first];
        double c1z = L.cz[first];
        double best = Double.MAX_VALUE;
        for (int j = 0; j < L.n; j++) {
            if (L.owner[j] == owner) {
                continue;
            }
            double cjx = L.cx[j];
            double cjz = L.cz[j];
            double vx = c1x - cjx;
            double vz = c1z - cjz;
            double len = Math.sqrt(vx * vx + vz * vz);
            if (len < 1.0e-9) {
                continue;
            }
            double dx = a - cjx;
            double dz = b - cjz;
            double djsq = dx * dx + dz * dz;
            double m = Math.max(0.0, (djsq - d1) / (2.0 * len));
            double ux = vx / len;
            double uz = vz / len;
            double gradX = ux * adx + uz * bdx;
            double gradZ = ux * adz + uz * bdz;
            double fullGrad = Math.sqrt(gradX * gradX + gradZ * gradZ);
            double lowGradX = ux * g[6] + uz * g[8];
            double lowGradZ = ux * g[7] + uz * g[9];
            double lowGrad = Math.sqrt(lowGradX * lowGradX + lowGradZ * lowGradZ);
            double grad = Math.max(fullGrad, lowGrad);
            if (grad < 1.0e-6) {
                continue;
            }
            double dist = m / grad;
            if (dist < best) {
                best = dist;
            }
        }
        return best == Double.MAX_VALUE ? 100000.0 : best;
    }

    public static boolean withinBorderClearance(double x, double z, int regionBlocks, double clearanceBlocks) {
        if (regionBlocks <= 0) {
            return false;
        }
        return borderDistanceWarped(x, z, regionBlocks) < clearanceBlocks * WARP_DISTANCE_SAFETY;
    }

    /**
     * True if an axis-aligned feature bounding box may intersect a biome-border corridor. Fast-rejects far features,
     * then samples a 16-block grid inside the box (including corners/edges).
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
