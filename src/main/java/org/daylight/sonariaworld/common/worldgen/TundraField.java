package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java analytic model for the Tundra biome: cold rolling olive-green hills, long layered mountain ridges built
 * from contour-following terraced profiles (mixed broad ~20-degree smooth ramp bands and steep cliff risers with
 * curved overhanging arc balconies), twisted wavy outlines, flat organic tundra ponds, sparse lowland snow patches,
 * snow caps on upper slopes and gray-green rock strata. Overhang gaps under arc balconies give open flat-floored
 * shelters; the shared river system can also carve tundra rivers.
 */
public final class TundraField {
    public static final int MIN_Y = -64;
    public static final int MAX_Y = 240;
    public static final int GEN_DEPTH = 384;
    public static final int SEA_LEVEL = 63;

    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int STONE = 2;
    public static final int ANDESITE = 3;
    public static final int TUFF = 4;
    public static final int DEEPSLATE = 5;
    public static final int MOSSY_COBBLE = 6;
    public static final int DIRT = 7;
    public static final int GRASS = 8;
    public static final int MOSS = 9;
    public static final int PODZOL = 10;
    public static final int COARSE_DIRT = 11;
    public static final int GRAVEL = 12;
    public static final int CLAY = 13;
    public static final int SNOW_BLOCK = 14;
    public static final int WATER = 15;
    public static final int MATERIAL_COUNT = 16;

    public static final int RIDGE_CELL = 320;
    public static final double RIDGE_CHANCE = 0.84;
    public static final int POND_CELL = 176;
    public static final double POND_CHANCE = 0.26;
    private static final double POND_INFLUENCE = 1.6;
    private static final double POND_HEIGHT_INFLUENCE = 2.3;
    private static final int RIDGE_QUERY_MARGIN = RIDGE_CELL + 310;
    private static final int CACHE_LIMIT = 2048;

    private static final long SALT = 0x7D4A2C19L;
    private static final long RIDGE_SALT = 0x3B1E9A71L;
    private static final long POND_SALT = 0x6C2D8E53L;
    private static final ConcurrentHashMap<Long, TundraField> RAW_SAMPLERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, TundraField> COMBINED_ROUTE_FIELDS = new ConcurrentHashMap<>();

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<LayeredRidge>> ridgeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<TundraPond>> pondCache = new ConcurrentHashMap<>();

    public TundraField(long seed) {
        this(seed, 0);
    }

    public TundraField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, SALT, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    public static double rawCombinedHeight(long seed, int x, int z) {
        TundraField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new TundraField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    /** Cheap combined-world prefilter: true if any accepted Tundra ridge bounding box overlaps the given box. */
    public static boolean combinedRidgeZoneNear(long seed, int minX, int minZ, int maxX, int maxZ) {
        TundraField field = COMBINED_ROUTE_FIELDS.computeIfAbsent(seed, s -> new TundraField(s, 512));
        return !field.ridgesNear(minX, minZ, maxX, maxZ).isEmpty();
    }

    /**
     * True if a Tundra ridge would claim the given block box in the combined chunk routing rule (ridge bbox overlap
     * AND any sample of the 5x5 grid has a positive smooth Tundra weight). Used by Layered Plateau acceptance so
     * plateaus are not placed underneath higher-priority ridge chunks and sliced.
     */
    public static boolean combinedRidgeBlocks(long seed, int minX, int minZ, int maxX, int maxZ) {
        TundraField field = COMBINED_ROUTE_FIELDS.computeIfAbsent(seed, s -> new TundraField(s, 512));
        if (field.ridgesNear(minX, minZ, maxX, maxZ).isEmpty()) {
            return false;
        }
        int count = BiomeBorderField.biomeCount();
        int tundraIdx = BiomeBorderField.tundraIndex();
        if (count <= 1 || tundraIdx < 0 || tundraIdx >= count) {
            return true;
        }
        double[] weights = new double[4];
        for (int ix = 0; ix < 5; ix++) {
            double px = minX + 0.5 + ix * (maxX - minX) / 4.0;
            for (int iz = 0; iz < 5; iz++) {
                double pz = minZ + 0.5 + iz * (maxZ - minZ) / 4.0;
                BiomeBorderField.lowSpecialWeights(px, pz, RedwoodsField.BORDER_WARP_FLAT,
                    RedwoodsField.BORDER_BLEND, weights);
                if (weights[1] > 0.0) {
                    return true;
                }
            }
        }
        return false;
    }

    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    private double rawBaseHeight(int x, int z) {
        double wx = x + 32.0 * fbm2(x * 0.0031 + 9.7, z * 0.0031 - 4.3, 2);
        double wz = z + 32.0 * fbm2(x * 0.0031 - 19.3, z * 0.0031 + 6.8, 2);
        double macro = fbm2(wx * 0.0034, wz * 0.0034, 3);
        double medium = fbm2(wx * 0.0100 + 27.3, wz * 0.0100 - 11.1, 2);
        double detail = this.noise.noise2(wx * 0.035 + 5.2, wz * 0.035 - 8.8);
        return 76.0 + 11.0 * macro + 4.2 * medium + 1.4 * detail;
    }

    private double fbm2(double x, double z, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amplitude * this.noise.noise2(x * frequency, z * frequency);
            norm += amplitude;
            amplitude *= 0.5;
            frequency *= 2.0;
        }
        return sum / norm;
    }

    // ---------------------------------------------------------------------------------------------
    // Layered ridges / mountains
    // ---------------------------------------------------------------------------------------------

    public static final class RidgeProfile {
        final double[] q;
        final double[] h0;
        final double[] h1;
        final int[] type;
        final double topD;
        final double summitExtra;
        final double totalWidth;
        final double[] cliffInnerD;
        final double[] cliffTopRaw;
        final int layers;

        RidgeProfile(double[] q, double[] h0, double[] h1, int[] type, double topD, double summitExtra,
                     double totalWidth, double[] cliffInnerD, double[] cliffTopRaw, int layers) {
            this.q = q;
            this.h0 = h0;
            this.h1 = h1;
            this.type = type;
            this.topD = topD;
            this.summitExtra = summitExtra;
            this.totalWidth = totalWidth;
            this.cliffInnerD = cliffInnerD;
            this.cliffTopRaw = cliffTopRaw;
            this.layers = layers;
        }

        /** Raw radial height profile in blocks above the base foot. Segments: ramp=1, cliff=0, bench=2. */
        double raw(double d) {
            if (d >= 1.0) {
                return Double.NEGATIVE_INFINITY;
            }
            double qq = 1.0 - d;
            if (qq < 0.0) {
                qq = 0.0;
            }
            int idx = 0;
            while (idx < this.q.length - 1 && qq > this.q[idx]) {
                idx++;
            }
            double q0 = idx == 0 ? 0.0 : this.q[idx - 1];
            double q1 = this.q[idx];
            double tt = q1 > q0 ? TundraField.clamp((qq - q0) / (q1 - q0), 0.0, 1.0) : 1.0;
            double h;
            int ty = this.type[idx];
            if (ty == 1) {
                double e = tt - 0.04 * Math.sin(2.0 * Math.PI * tt);
                h = this.h0[idx] + (this.h1[idx] - this.h0[idx]) * e;
            } else if (ty == 0) {
                h = this.h0[idx] + (this.h1[idx] - this.h0[idx]) * TundraField.smoothstep(0.0, 1.0, tt);
            } else {
                h = this.h1[idx];
            }
            if (d < this.topD) {
                double x = d / this.topD;
                h += this.summitExtra * (1.0 - Math.pow(x, 1.8));
            }
            return h;
        }
    }

    public static final class LayeredRidge {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        private final double cos;
        private final double sin;
        private final double halfLen;
        private final double halfWid;
        private final int baseFloor;
        private final double tiltU;
        private final double tiltV;
        private final double bend;
        private final double twist;
        private final double skyPhase1;
        private final double skyPhase2;
        private final double heightPhase2;
        private final double heightPhase3;
        private final double mixPhase2;
        private final double mixPhase3;
        private final double mixPhaseU;
        private final double warpAmp;
        private final double warpFreqU;
        private final double warpFreqV;
        private final double warpPhaseU;
        private final double warpPhaseV;
        private final double[] lobeAmp;
        private final double[] lobePhase;
        private final RidgeProfile profileA;
        private final RidgeProfile profileB;
        private final Shelf[] shelves;
        private final double topHeightRaw;
        public final int layerCount;
        public final double minX;
        public final double maxX;
        public final double minZ;
        public final double maxZ;
        public final double minY;
        public final double maxY;
        public final int topMax;

        LayeredRidge(long cellX, long cellZ, double centerX, double centerZ, double yaw, double halfLen,
                     double halfWid, int baseFloor, double tiltU, double tiltV, double bend, double twist,
                     double skyPhase1, double skyPhase2, double heightPhase2, double heightPhase3,
                     double mixPhase2, double mixPhase3, double mixPhaseU, double warpAmp, double warpFreqU,
                     double warpFreqV, double warpPhaseU, double warpPhaseV, double[] lobeAmp, double[] lobePhase,
                     RidgeProfile profileA, RidgeProfile profileB, Shelf[] shelves) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.cos = Math.cos(yaw);
            this.sin = Math.sin(yaw);
            this.halfLen = halfLen;
            this.halfWid = halfWid;
            this.baseFloor = baseFloor;
            this.tiltU = tiltU;
            this.tiltV = tiltV;
            this.bend = bend;
            this.twist = twist;
            this.skyPhase1 = skyPhase1;
            this.skyPhase2 = skyPhase2;
            this.heightPhase2 = heightPhase2;
            this.heightPhase3 = heightPhase3;
            this.mixPhase2 = mixPhase2;
            this.mixPhase3 = mixPhase3;
            this.mixPhaseU = mixPhaseU;
            this.warpAmp = warpAmp;
            this.warpFreqU = warpFreqU;
            this.warpFreqV = warpFreqV;
            this.warpPhaseU = warpPhaseU;
            this.warpPhaseV = warpPhaseV;
            this.lobeAmp = lobeAmp;
            this.lobePhase = lobePhase;
            this.profileA = profileA;
            this.profileB = profileB;
            this.shelves = shelves;
            this.layerCount = profileA.layers;
            double maxH = 0.0;
            for (double h : profileA.h1) {
                maxH = Math.max(maxH, h);
            }
            this.topHeightRaw = maxH + profileA.summitExtra;
            double lobeMax = 1.0;
            for (double a : lobeAmp) {
                lobeMax += Math.abs(a);
            }
            double maxProtrude = 0.0;
            for (Shelf s : shelves) {
                maxProtrude = Math.max(maxProtrude, s.protrude);
            }
            double extra = maxProtrude + 10.0;
            double uExt = halfLen * lobeMax + extra;
            double vExt = halfWid * lobeMax + Math.abs(bend) + extra;
            double ex = Math.abs(this.cos) * uExt + Math.abs(this.sin) * vExt;
            double ez = Math.abs(this.sin) * uExt + Math.abs(this.cos) * vExt;
            this.minX = centerX - ex;
            this.maxX = centerX + ex;
            this.minZ = centerZ - ez;
            this.maxZ = centerZ + ez;
            double tiltExt = Math.abs(tiltU) * halfLen * lobeMax
                + Math.abs(tiltV) * (halfWid * lobeMax + Math.abs(bend));
            this.minY = baseFloor - 40.0;
            this.maxY = baseFloor + 2.0 + (maxH + profileA.summitExtra) * 1.06 + tiltExt + warpAmp * 2.5 + 12.0;
            this.topMax = (int) Math.floor(this.maxY);
        }

        public boolean intersectsXZ(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        private double contourD(double u, double v, double[] out) {
            double un = u / this.halfLen;
            double c = 1.0 - un * un;
            double spine = c > 0.0 ? this.bend * c : 0.0;
            double qu = un;
            double qv = (v - spine) / this.halfWid;
            double rad = Math.sqrt(qu * qu + qv * qv);
            double theta = Math.atan2(qv, qu);
            double edge = this.edgeAt(theta, rad);
            if (out != null) {
                out[0] = theta;
                out[1] = rad;
            }
            return rad / edge;
        }

        private double edgeAt(double theta, double rad) {
            double turned = theta + this.twist * rad;
            double edge = 1.0;
            edge += this.lobeAmp[0] * Math.cos(2.0 * turned + this.lobePhase[0]);
            edge += this.lobeAmp[1] * Math.cos(3.0 * turned + this.lobePhase[1]);
            edge += this.lobeAmp[2] * Math.cos(4.0 * turned + this.lobePhase[2]);
            return Math.max(0.55, edge);
        }

        private double skyline(double u) {
            double un = u / this.halfLen;
            return 0.86
                + 0.09 * Math.cos(un * Math.PI * 2.3 + this.skyPhase1)
                + 0.05 * Math.cos(un * Math.PI * 4.4 + this.skyPhase2);
        }

        private double heightFactor(double theta) {
            return 0.90
                + 0.06 * Math.cos(2.0 * theta + this.heightPhase2)
                + 0.04 * Math.cos(3.0 * theta + this.heightPhase3);
        }

        /** Smooth radial/angular blend between two differently terraced profiles: cliffs on one flank become ramps on another. */
        private double profileMix(double theta, double u) {
            double un = u / this.halfLen;
            double m = 0.50
                + 0.30 * Math.cos(2.0 * theta + this.mixPhase2)
                + 0.12 * Math.cos(3.0 * theta + this.mixPhase3)
                + 0.08 * Math.cos(un * Math.PI * 2.0 + this.mixPhaseU);
            return clamp(m, 0.0, 1.0);
        }

        private double rawHeightAt(double theta, double d, double mix) {
            if (d >= 1.0) {
                return Double.NEGATIVE_INFINITY;
            }
            double a = this.profileA.raw(d);
            double b = this.profileB.raw(d);
            return a + (b - a) * mix;
        }

        /** Gentle multi-block undulation so terraces/shelves vary along and across the ridge rather than copied rings. */
        private double undulation(double u, double v) {
            double a = Math.sin(u * this.warpFreqU + this.warpPhaseU)
                * Math.cos(v * this.warpFreqV + this.warpPhaseV);
            double b = 0.40 * Math.sin(u * this.warpFreqU * 2.17 + this.warpPhaseV);
            return this.warpAmp * (a + b);
        }

        private double terraceHeight(double u, double v, double theta, double d, double mix) {
            double raw = this.rawHeightAt(theta, d, mix);
            if (raw == Double.NEGATIVE_INFINITY) {
                return Double.NEGATIVE_INFINITY;
            }
            double scale = this.skyline(u) * this.heightFactor(theta);
            return 2.0 + raw * scale + this.tiltU * u + this.tiltV * v + this.undulation(u, v);
        }

        private double shelfGate(Shelf s, double mix) {
            double p = s.profile == 0 ? 1.0 - mix : mix;
            return smoothstep(0.46, 0.72, p);
        }

        private double shelfArcMask(Shelf s, double theta) {
            double arc = Math.cos(s.freq * theta + s.phase);
            double rawMask = (arc - s.threshold) / (1.0 - s.threshold);
            if (rawMask <= 0.0) {
                return 0.0;
            }
            return rawMask >= 1.0 ? 1.0 : rawMask * rawMask * (3.0 - 2.0 * rawMask);
        }

        /**
         * Redesigned arc balcony: localized to sectors where its profile owns the cliff, smoothly tapered in
         * protrusion/thickness at arc ends, with an undulating underside (variable thickness bumps) and a top that
         * rounds gently down toward the outer lip. Returns top Y or NaN; optional thickOut receives local thickness.
         */
        private double activeShelfTop(Shelf s, double u, double v, double theta, double d, double mix, double[] thickOut) {
            if (d < s.innerD - 0.07) {
                return Double.NaN;
            }
            double gate = this.shelfGate(s, mix);
            if (gate <= 0.0) {
                return Double.NaN;
            }
            double mask = this.shelfArcMask(s, theta);
            if (mask <= 0.0) {
                return Double.NaN;
            }
            double gm = gate * mask;
            double edge = this.edgeAt(theta, s.innerD);
            double ct = Math.cos(theta);
            double st = Math.sin(theta);
            double rlen = Math.sqrt(this.halfLen * ct * this.halfLen * ct + this.halfWid * st * this.halfWid * st);
            double rough = 0.86 + 0.14 * Math.sin(theta * s.bumpFreq * 0.65 + s.bumpPhase2 + u * 0.035);
            double allowed = s.innerD + (s.protrude * gm * rough) / (Math.max(8.0, rlen) * edge);
            if (d > allowed) {
                return Double.NaN;
            }
            double start = s.innerD - 0.04;
            double f = clamp((d - start) / Math.max(0.04, allowed - start), 0.0, 1.0);
            double a = this.profileA.raw(s.innerD);
            double b = this.profileB.raw(s.innerD);
            double rawInner = a + (b - a) * mix;
            double scale = this.skyline(u) * this.heightFactor(theta);
            double drop = 1.8 * smoothstep(0.30, 1.0, f) * gm;
            double top = 2.0 + rawInner * scale - drop
                + this.tiltU * u + this.tiltV * v + this.undulation(u, v);
            if (thickOut != null) {
                double wave = 0.5 + 0.5 * Math.sin(theta * s.bumpFreq + s.bumpPhase + u * 0.045)
                    * Math.cos(1.6 * f * Math.PI + s.bumpPhase2);
                double thick = s.thickness * (0.30 + 0.70 * gm) * (1.0 - 0.28 * f)
                    + s.bumpAmp * gm * (0.35 + 0.65 * wave);
                thickOut[0] = Math.max(2.0, thick);
            }
            return top;
        }

        public int topBlockY(int x, int z) {
            return this.topBlockY(x, z, 1.0, 0.0);
        }

        /**
         * Top solid Y with a smooth low-frequency border fade: {@code fade=1} is the full mountain, {@code fade=0}
         * sinks dome + shelves into the local ground height. The fade comes from the smooth low-frequency Tundra
         * biome weight (never the noisy high-frequency border), avoiding 1-block column spikes.
         */
        public int topBlockY(int x, int z, double fade, double groundHeight) {
            if (fade <= 0.0) {
                return Integer.MIN_VALUE;
            }
            double px = x + 0.5;
            double pz = z + 0.5;
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ) {
                return Integer.MIN_VALUE;
            }
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double[] tr = new double[2];
            double d = this.contourD(u, v, tr);
            double theta = tr[0];
            double mix = this.profileMix(theta, u);
            double best = Double.NEGATIVE_INFINITY;
            double h = this.terraceHeight(u, v, theta, d, mix);
            if (h != Double.NEGATIVE_INFINITY) {
                best = this.baseFloor + h;
            }
            for (Shelf s : this.shelves) {
                double top = this.activeShelfTop(s, u, v, theta, d, mix, null);
                if (!Double.isNaN(top)) {
                    double worldTop = this.baseFloor + top;
                    if (worldTop > best) {
                        best = worldTop;
                    }
                }
            }
            if (best == Double.NEGATIVE_INFINITY) {
                return Integer.MIN_VALUE;
            }
            double blended = groundHeight + (best - groundHeight) * fade;
            return (int) Math.floor(blended - 0.5);
        }

        public boolean containsBlock(int x, int y, int z) {
            return this.containsBlock(x, y, z, 1.0, 0.0);
        }

        public boolean containsBlock(int x, int y, int z, double fade, double groundHeight) {
            if (fade <= 0.0) {
                return false;
            }
            double px = x + 0.5;
            double py = y + 0.5;
            double pz = z + 0.5;
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ
                || py < this.minY || py > this.maxY) {
                return false;
            }
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double[] tr = new double[2];
            double d = this.contourD(u, v, tr);
            double theta = tr[0];
            double mix = this.profileMix(theta, u);
            double h = this.terraceHeight(u, v, theta, d, mix);
            if (h != Double.NEGATIVE_INFINITY) {
                double domeTop = groundHeight + ((this.baseFloor + h) - groundHeight) * fade;
                if (py <= domeTop) {
                    return true;
                }
            }
            double[] thick = new double[1];
            for (Shelf s : this.shelves) {
                double top = this.activeShelfTop(s, u, v, theta, d, mix, thick);
                if (!Double.isNaN(top)) {
                    double rawTop = this.baseFloor + top;
                    double blendedTop = groundHeight + (rawTop - groundHeight) * fade;
                    double blendedThick = thick[0] * fade;
                    if (py <= blendedTop && py >= blendedTop - blendedThick) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
    public static final class Shelf {
        final int profile;
        final double innerD;
        final double topRaw;
        final double protrude;
        final double freq;
        final double phase;
        final double threshold;
        final double thickness;
        final double bumpAmp;
        final double bumpFreq;
        final double bumpPhase;
        final double bumpPhase2;

        Shelf(int profile, double innerD, double topRaw, double protrude, double freq, double phase, double threshold,
              double thickness, double bumpAmp, double bumpFreq, double bumpPhase, double bumpPhase2) {
            this.profile = profile;
            this.innerD = innerD;
            this.topRaw = topRaw;
            this.protrude = protrude;
            this.freq = freq;
            this.phase = phase;
            this.threshold = threshold;
            this.thickness = thickness;
            this.bumpAmp = bumpAmp;
            this.bumpFreq = bumpFreq;
            this.bumpPhase = bumpPhase;
            this.bumpPhase2 = bumpPhase2;
        }
    }
    private LayeredRidge ridgeAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<LayeredRidge> cached = this.ridgeCache.get(key);
        if (cached == null) {
            if (this.ridgeCache.size() > CACHE_LIMIT) {
                this.ridgeCache.clear();
            }
            cached = Optional.ofNullable(computeRidge(cellX, cellZ));
            this.ridgeCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private static RidgeProfile buildRidgeProfile(SiteRandom rng, int layers, double step, double summitExtra,
                                                   int rampCount, double featureScale) {
        int[] order = new int[layers];
        for (int i = 0; i < layers; i++) {
            order[i] = i;
        }
        for (int i = layers - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        boolean[] isRamp = new boolean[layers];
        int rc = Math.max(1, Math.min(layers - 1, rampCount));
        for (int i = 0; i < rc; i++) {
            isRamp[order[i]] = true;
        }
        List<Double> widths = new ArrayList<>();
        List<Double> h0s = new ArrayList<>();
        List<Double> h1s = new ArrayList<>();
        List<Integer> types = new ArrayList<>();
        double total = 0.0;
        double topWidth = 0.0;
        for (int k = 0; k < layers; k++) {
            double w;
            if (isRamp[k]) {
                double angleDeg = 17.0 + rng.nextDouble() * 5.0;
                w = step / Math.tan(Math.toRadians(angleDeg));
            } else {
                w = (2.2 + rng.nextDouble() * 1.8) * featureScale;
            }
            total += w;
            widths.add(w);
            h0s.add(k * step);
            h1s.add((k + 1) * step);
            types.add(isRamp[k] ? 1 : 0);
            if (k < layers - 1) {
                double benchW = (2.0 + rng.nextDouble() * 2.8) * featureScale;
                total += benchW;
                widths.add(benchW);
                h0s.add((k + 1) * step);
                h1s.add((k + 1) * step);
                types.add(2);
            } else {
                topWidth = (6.5 + rng.nextDouble() * 3.5) * featureScale;
                total += topWidth;
                widths.add(topWidth);
                h0s.add((k + 1) * step);
                h1s.add((k + 1) * step);
                types.add(2);
            }
        }
        int n = widths.size();
        double[] q = new double[n];
        double[] h0 = new double[n];
        double[] h1 = new double[n];
        int[] type = new int[n];
        double acc = 0.0;
        int cliffCount = 0;
        for (int i = 0; i < n; i++) {
            acc += widths.get(i);
            q[i] = acc / total;
            h0[i] = h0s.get(i);
            h1[i] = h1s.get(i);
            type[i] = types.get(i);
            if (type[i] == 0) {
                cliffCount++;
            }
        }
        double[] cliffInnerD = new double[cliffCount];
        double[] cliffTopRaw = new double[cliffCount];
        int ci = 0;
        for (int i = 0; i < n; i++) {
            if (type[i] == 0) {
                cliffInnerD[ci] = 1.0 - q[i];
                cliffTopRaw[ci] = h1[i];
                ci++;
            }
        }
        return new RidgeProfile(q, h0, h1, type, topWidth / total, summitExtra, total, cliffInnerD, cliffTopRaw,
            layers);
    }

    private static void addProfileShelves(SiteRandom rng, RidgeProfile profile, int profileIndex, List<Shelf> out,
                                          double featureScale) {
        for (int i = 0; i < profile.cliffInnerD.length; i++) {
            if (rng.nextDouble() > 0.72) {
                continue;
            }
            double innerD = profile.cliffInnerD[i];
            double topRaw = profile.cliffTopRaw[i];
            double protrude = (8.0 + rng.nextDouble() * 8.0) * featureScale;
            double freq = (rng.nextDouble() < 0.50) ? 1.0 : 2.0;
            double phase = rng.nextDouble() * Math.PI * 2.0;
            double threshold = -0.18 + rng.nextDouble() * 0.45;
            double thickness = Math.max(1.5, (5.5 + rng.nextDouble() * 2.5) * featureScale);
            double bumpAmp = Math.max(0.4, (1.1 + rng.nextDouble() * 1.2) * featureScale);
            double bumpFreq = 3.0 + rng.nextDouble() * 3.0;
            double bumpPhase = rng.nextDouble() * Math.PI * 2.0;
            double bumpPhase2 = rng.nextDouble() * Math.PI * 2.0;
            out.add(new Shelf(profileIndex, innerD, topRaw, protrude, freq, phase, threshold, thickness,
                bumpAmp, bumpFreq, bumpPhase, bumpPhase2));
        }
    }

    private LayeredRidge computeRidge(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, RIDGE_SALT, cellX, cellZ), 0x51ED270BL, 0L, 0L));
        AnchorLayout anchor = BiomeBorderField.anchorLayout();
        double[] forced = anchor == null ? null : anchor.forcedTundra(RIDGE_CELL, cellX, cellZ);
        if (forced == null && rng.nextDouble() > RIDGE_CHANCE) {
            return null;
        }
        double centerX = forced != null ? forced[0]
            : cellX * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 18.0;
        double centerZ = forced != null ? forced[1]
            : cellZ * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 18.0;
        double featureScale = AnchorLayout.featureScale();
        // Anchor World Tundra: make the guaranteed ridge chain much larger and orient the long axes mostly
        // east-west along the wide tundra band, producing a huge near-continuous mountain wall instead of modest
        // scattered hills. Normal/standalone worlds keep the original scaling and random yaw.
        boolean anchorWorld = anchor != null && this.borderGrid > 0;
        double ridgeScale = anchorWorld ? Math.min(1.15, featureScale * 2.25) : featureScale;
        double halfLen = Math.max(24.0, (110.0 + rng.nextDouble() * 45.0) * ridgeScale);
        if (this.borderGrid > 0) {
            int tundraIdx = BiomeBorderField.tundraIndex();
            int count = BiomeBorderField.biomeCount();
            if (tundraIdx >= 0 && count > 1
                && BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != tundraIdx) {
                return null;
            }
        }
        double yawRoll = rng.nextDouble();
        double yaw = anchorWorld ? (yawRoll * 2.0 - 1.0) * 0.22 : yawRoll * Math.PI;
        double base = this.rawBaseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        int baseFloor = (int) Math.floor(base);
        int layers = 6 + rng.nextInt(2);
        double step = Math.max(3.5, (8.5 + rng.nextDouble() * 2.2) * ridgeScale);
        double summitExtra = Math.max(3.0, (11.0 + rng.nextDouble() * 9.0) * ridgeScale);
        double tiltU = (rng.nextDouble() * 2.0 - 1.0) * 0.045;
        double tiltV = (rng.nextDouble() * 2.0 - 1.0) * 0.030;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * halfLen * (anchorWorld ? 0.10 : 0.18);
        double twist = (rng.nextDouble() * 2.0 - 1.0) * 0.65;
        double skyPhase1 = rng.nextDouble() * Math.PI * 2.0;
        double skyPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double heightPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double heightPhase3 = rng.nextDouble() * Math.PI * 2.0;
        double mixPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double mixPhase3 = rng.nextDouble() * Math.PI * 2.0;
        double mixPhaseU = rng.nextDouble() * Math.PI * 2.0;
        double warpAmp = 0.8 + rng.nextDouble() * 0.8;
        double warpFreqU = 0.025 + rng.nextDouble() * 0.020;
        double warpFreqV = 0.030 + rng.nextDouble() * 0.030;
        double warpPhaseU = rng.nextDouble() * Math.PI * 2.0;
        double warpPhaseV = rng.nextDouble() * Math.PI * 2.0;
        double[] lobeAmp = {
            0.06 + rng.nextDouble() * 0.07,
            0.035 + rng.nextDouble() * 0.05,
            0.012 + rng.nextDouble() * 0.03
        };
        double[] lobePhase = {
            rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0
        };
        int rampCountA = 2 + rng.nextInt(2);
        int rampCountB = rampCountA + (rng.nextDouble() < 0.5 ? 1 : -1);
        rampCountB = Math.max(1, Math.min(layers - 1, rampCountB));
        RidgeProfile profileA = buildRidgeProfile(rng, layers, step, summitExtra, rampCountA, ridgeScale);
        RidgeProfile profileB = buildRidgeProfile(rng, layers, step, summitExtra, rampCountB, ridgeScale);
        double halfWid = Math.max(12.0, clamp(Math.max(profileA.totalWidth, profileB.totalWidth), 58.0, 98.0)
            * ridgeScale);
        if (anchorWorld) {
            halfWid = Math.min(96.0, Math.max(24.0, halfWid));
        }
        List<Shelf> shelves = new ArrayList<>();
        addProfileShelves(rng, profileA, 0, shelves, ridgeScale);
        addProfileShelves(rng, profileB, 1, shelves, ridgeScale);
        Shelf[] shelfArray = shelves.toArray(new Shelf[0]);
        return new LayeredRidge(cellX, cellZ, centerX, centerZ, yaw, halfLen, halfWid, baseFloor,
            tiltU, tiltV, bend, twist, skyPhase1, skyPhase2, heightPhase2, heightPhase3,
            mixPhase2, mixPhase3, mixPhaseU, warpAmp, warpFreqU, warpFreqV, warpPhaseU, warpPhaseV,
            lobeAmp, lobePhase, profileA, profileB, shelfArray);
    }
    public List<LayeredRidge> ridgesNear(int minX, int minZ, int maxX, int maxZ) {
        List<LayeredRidge> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX - RIDGE_QUERY_MARGIN, RIDGE_CELL);
        int cellMaxX = Math.floorDiv(maxX + RIDGE_QUERY_MARGIN, RIDGE_CELL);
        int cellMinZ = Math.floorDiv(minZ - RIDGE_QUERY_MARGIN, RIDGE_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + RIDGE_QUERY_MARGIN, RIDGE_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                LayeredRidge ridge = ridgeAt(cx, cz);
                if (ridge != null && ridge.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(ridge);
                }
            }
        }
        return out;
    }

    /** Nearest ridge site centre (for the /sonaria worldgen tundra command). */
    public LayeredRidge nearestRidge(int x, int z, int maxCellRadius) {
        int baseX = Math.floorDiv(x, RIDGE_CELL);
        int baseZ = Math.floorDiv(z, RIDGE_CELL);
        LayeredRidge best = null;
        double bestD = Double.MAX_VALUE;
        for (int r = 0; r <= maxCellRadius; r++) {
            for (int cx = baseX - r; cx <= baseX + r; cx++) {
                for (int cz = baseZ - r; cz <= baseZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseX) != r && Math.abs(cz - baseZ) != r) {
                        continue;
                    }
                    LayeredRidge ridge = ridgeAt(cx, cz);
                    if (ridge == null) {
                        continue;
                    }
                    double dx = ridge.centerX - x;
                    double dz = ridge.centerZ - z;
                    double d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = ridge;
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
    // Ponds
    // ---------------------------------------------------------------------------------------------

    public final class TundraPond {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        private final double cos;
        private final double sin;
        public final int waterLevel;
        private final double floorY;
        private final double offX;
        private final double offZ;
        private final double off2X;
        private final double off2Z;
        private final double phase;
        private final double outerRadius;

        TundraPond(long cellX, long cellZ, double centerX, double centerZ, double radius, double aspect, double cos,
                   double sin, int waterLevel, double floorY, double offX, double offZ, double off2X, double off2Z,
                   double phase) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.waterLevel = waterLevel;
            this.floorY = floorY;
            this.offX = offX;
            this.offZ = offZ;
            this.off2X = off2X;
            this.off2Z = off2Z;
            this.phase = phase;
            this.outerRadius = Math.max(radius, radius * aspect) * (POND_HEIGHT_INFLUENCE / 0.78) + 8.0;
        }

        public double shapeDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.radius;
            double b = v / (this.radius * this.aspect);
            double rad = Math.sqrt(a * a + b * b);
            if (rad < 1.0e-6) {
                return 0.0;
            }
            double theta = Math.atan2(v / (this.radius * this.aspect), u / this.radius);
            double shape = 1.0
                + 0.17 * TundraField.this.noise.noise2(px * 0.060 + this.offX, pz * 0.060 + this.offZ)
                + 0.08 * TundraField.this.noise.noise2(px * 0.14 + this.off2X, pz * 0.14 + this.off2Z)
                + 0.07 * Math.sin(3.0 * theta + this.phase);
            return rad * Math.max(0.78, Math.min(1.30, shape));
        }

        public double adjustHeight(double base, double s) {
            if (s >= POND_HEIGHT_INFLUENCE) {
                return base;
            }
            double bank = Math.max(this.waterLevel, Math.min(base, this.waterLevel + 2.4));
            if (s < 0.84) {
                double t = smoothstep(0.18, 0.84, s);
                return this.floorY + (this.waterLevel - 0.9 - this.floorY) * t;
            }
            if (s < 1.04) {
                double t = smoothstep(0.84, 1.04, s);
                return (this.waterLevel - 0.9) + (bank - (this.waterLevel - 0.9)) * t;
            }
            double shoreFloor = Math.max(base, this.waterLevel);
            if (s < POND_INFLUENCE) {
                double t = smoothstep(1.04, POND_INFLUENCE, s);
                return bank + (shoreFloor - bank) * t;
            }
            double t = smoothstep(POND_INFLUENCE, POND_HEIGHT_INFLUENCE, s);
            return shoreFloor + (base - shoreFloor) * t;
        }

        boolean mayAffect(int minX, int minZ, int maxX, int maxZ) {
            double cx = clamp(this.centerX, minX, maxX + 1.0);
            double cz = clamp(this.centerZ, minZ, maxZ + 1.0);
            double dx = cx - this.centerX;
            double dz = cz - this.centerZ;
            return dx * dx + dz * dz <= this.outerRadius * this.outerRadius;
        }
    }

    private TundraPond pondAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<TundraPond> cached = this.pondCache.get(key);
        if (cached == null) {
            if (this.pondCache.size() > CACHE_LIMIT) {
                this.pondCache.clear();
            }
            cached = Optional.ofNullable(computePond(cellX, cellZ));
            this.pondCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private TundraPond computePond(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, POND_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > POND_CHANCE) {
            return null;
        }
        double centerX = cellX * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 26.0;
        double centerZ = cellZ * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 26.0;
        double featureScale = AnchorLayout.featureScale();
        double sizeRoll = rng.nextDouble();
        double radius;
        if (sizeRoll < 0.48) {
            radius = 9.0 + rng.nextDouble() * 5.0;
        } else if (sizeRoll < 0.82) {
            radius = 14.0 + rng.nextDouble() * 7.0;
        } else {
            radius = 20.0 + rng.nextDouble() * 7.0;
        }
        radius = Math.max(3.0, radius * featureScale);
        double aspect = 0.55 + rng.nextDouble() * 0.42;
        double reach = Math.max(radius, radius * aspect) * 2.6 + 22.0 * featureScale;
        if (this.borderGrid > 0) {
            if (BiomeBorderField.withinBorderClearance(centerX, centerZ, this.borderGrid, reach)) {
                return null;
            }
            // Combined mode may route a ridge-intersecting chunk to the Tundra delegate even outside the Tundra
            // biome; do not spawn Tundra-only ponds in those foreign-biome chunks.
            int tundraIdx = BiomeBorderField.tundraIndex();
            int biomeCount = BiomeBorderField.biomeCount();
            if (tundraIdx >= 0 && biomeCount > 1
                && BiomeBorderField.biomeIndexAt(centerX, centerZ, this.borderGrid, biomeCount) != tundraIdx) {
                return null;
            }
        }
        double angle = rng.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double minRim = Double.MAX_VALUE;
        double rimScale = radius * 1.48;
        for (int i = 0; i < 32; i++) {
            double theta = i * (Math.PI * 2.0 / 32.0);
            double u = Math.cos(theta) * rimScale;
            double v = Math.sin(theta) * rimScale * aspect;
            double px = centerX + u * cos - v * sin;
            double pz = centerZ + u * sin + v * cos;
            minRim = Math.min(minRim, this.baseHeight((int) Math.floor(px), (int) Math.floor(pz)));
        }
        int waterLevel = (int) Math.floor(minRim) - 1;
        double centerHeight = this.baseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double floorY = Math.min(waterLevel - 2.4, centerHeight - 0.7);
        double offX = rng.nextDouble() * 200.0 - 100.0;
        double offZ = rng.nextDouble() * 200.0 - 100.0;
        double off2X = rng.nextDouble() * 200.0 - 100.0;
        double off2Z = rng.nextDouble() * 200.0 - 100.0;
        double phase = rng.nextDouble() * Math.PI * 2.0;
        TundraPond pond = new TundraPond(cellX, cellZ, centerX, centerZ, radius, aspect, cos, sin, waterLevel,
            floorY, offX, offZ, off2X, off2Z, phase);
        return pond;
    }

    public List<TundraPond> pondsNear(int minX, int minZ, int maxX, int maxZ) {
        List<TundraPond> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX, POND_CELL);
        int cellMaxX = Math.floorDiv(maxX, POND_CELL);
        int cellMinZ = Math.floorDiv(minZ, POND_CELL);
        int cellMaxZ = Math.floorDiv(maxZ, POND_CELL);
        for (int cx = cellMinX - 1; cx <= cellMaxX + 1; cx++) {
            for (int cz = cellMinZ - 1; cz <= cellMaxZ + 1; cz++) {
                TundraPond pond = pondAt(cx, cz);
                if (pond != null && pond.mayAffect(minX, minZ, maxX, maxZ)) {
                    out.add(pond);
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning / terrain materials
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(
        double baseHeight,
        double height,
        int groundTop,
        int topSolid,
        int waterLevel,
        TundraPond pond,
        double pondDistance,
        boolean snowTop,
        double ridgeFade,
        double ridgeGround,
        LayeredRidge[] ridges
    ) {
    }

    public ColumnPlan planColumn(int x, int z, List<TundraPond> ponds, List<LayeredRidge> ridges) {
        double base = this.baseHeight(x, z);
        TundraPond activePond = null;
        double activeS = Double.MAX_VALUE;
        for (TundraPond pond : ponds) {
            double s = pond.shapeDistance(x + 0.5, z + 0.5);
            if (s < POND_HEIGHT_INFLUENCE && s < activeS) {
                activePond = pond;
                activeS = s;
            }
        }
        double height = base;
        if (activePond != null) {
            height = activePond.adjustHeight(base, activeS);
        }
        int groundTop = (int) Math.floor(height);
        int waterLevel = Integer.MIN_VALUE;
        if (activePond != null && activeS < POND_INFLUENCE && groundTop < activePond.waterLevel) {
            waterLevel = activePond.waterLevel;
        }
        double ridgeFade = this.ridgeBorderFade(x, z);
        double ridgeGround = height;
        List<LayeredRidge> hit = new ArrayList<>();
        int ridgeTop = Integer.MIN_VALUE;
        if (ridgeFade > 0.0) {
            for (LayeredRidge ridge : ridges) {
                if (x + 0.5 < ridge.minX || x + 0.5 > ridge.maxX
                    || z + 0.5 < ridge.minZ || z + 0.5 > ridge.maxZ) {
                    continue;
                }
                int top = ridge.topBlockY(x, z, ridgeFade, ridgeGround);
                if (top > groundTop) {
                    hit.add(ridge);
                    ridgeTop = Math.max(ridgeTop, top);
                }
            }
        }
        int topSolid = Math.max(groundTop, ridgeTop);
        double altitude = clamp((topSolid - 80.0) / 50.0, 0.0, 1.0);
        double snowNoise = 0.68 * this.noise.noise2(x * 0.018 + 17.3, z * 0.018 - 8.4)
            + 0.27 * this.noise.noise2(x * 0.045 - 4.2, z * 0.045 + 7.1)
            + 0.05 * this.noise.noise2(x * 0.12 + 1.1, z * 0.12 - 5.5);
        boolean snowTop = snowNoise + 1.0 * altitude > 0.50;
        return new ColumnPlan(base, height, groundTop, topSolid, waterLevel, activePond, activeS, snowTop,
            ridgeFade, ridgeGround, hit.toArray(new LayeredRidge[0]));
    }

    public ColumnPlan planColumn(int x, int z) {
        return this.planColumn(x, z, this.pondsNear(x, z, x, z), this.ridgesNear(x, z, x, z));
    }

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || hashRoll(this.seed ^ 0x51B0A7L, x, y, z) < 0.5 ? BEDROCK : STONE;
        }
        if (y > plan.topSolid) {
            if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
                return WATER;
            }
            return AIR;
        }
        if (y <= plan.groundTop) {
            return this.groundMaterial(plan, x, y, z);
        }
        if (this.ridgeSolid(plan, x, y, z)) {
            if (y == plan.topSolid) {
                return plan.snowTop ? SNOW_BLOCK : this.surfaceSoil(x, z);
            }
            return this.rockBandMaterial(x, y, z);
        }
        if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
            return WATER;
        }
        return AIR;
    }

    private boolean ridgeSolid(ColumnPlan plan, int x, int y, int z) {
        if (plan.ridgeFade <= 0.0) {
            return false;
        }
        for (LayeredRidge ridge : plan.ridges) {
            if (ridge.containsBlock(x, y, z, plan.ridgeFade, plan.ridgeGround)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Smooth 0..1 border fade for ridges from the low-frequency Tundra biome weight only. This weight is a smooth
     * climate-space blend (0 outside / near any border, rising to 1 deep inside) and is guaranteed to be positive
     * only inside smooth Tundra; using it avoids the noisy per-block border spikes of the high-frequency contour.
     */
    private double ridgeBorderFade(int x, int z) {
        if (this.borderGrid <= 0) {
            return 1.0;
        }
        int count = BiomeBorderField.biomeCount();
        int tundraIdx = BiomeBorderField.tundraIndex();
        if (count <= 1 || tundraIdx < 0 || tundraIdx >= count) {
            return 1.0;
        }
        double[] weights = new double[4];
        BiomeBorderField.lowSpecialWeights(x + 0.5, z + 0.5, RedwoodsField.BORDER_WARP_FLAT,
            RedwoodsField.BORDER_BLEND, weights);
        return weights[1];
    }
    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        if (plan.pond != null && plan.pondDistance < POND_INFLUENCE) {
            if (plan.pondDistance < 1.12) {
                if (depth == 0) {
                    return plan.pondDistance < 0.52 ? CLAY : GRAVEL;
                }
                if (depth <= 2) {
                    return GRAVEL;
                }
                if (depth <= 4) {
                    return CLAY;
                }
                return this.rockBandMaterial(x, y, z);
            }
            if (depth == 0) {
                return this.surfaceSoil(x, z);
            }
            if (depth <= 3) {
                return DIRT;
            }
            if (depth <= 5) {
                return GRAVEL;
            }
            return this.rockBandMaterial(x, y, z);
        }
        if (depth == 0) {
            return plan.snowTop ? SNOW_BLOCK : this.surfaceSoil(x, z);
        }
        if (depth <= 3) {
            double patch = this.noise.noise2(x * 0.06 + 11.0, z * 0.06 - 4.0);
            if (patch > 0.35) {
                return PODZOL;
            }
            if (patch > 0.12) {
                return COARSE_DIRT;
            }
            if (patch < -0.42) {
                return GRAVEL;
            }
            return DIRT;
        }
        if (depth <= 5) {
            return DIRT;
        }
        return this.rockBandMaterial(x, y, z);
    }

    private int surfaceSoil(int x, int z) {
        double broad = this.noise.noise2(x * 0.026 + 17.3, z * 0.026 - 8.4);
        double patch = this.noise.noise2(x * 0.075 - 5.6, z * 0.075 + 12.1);
        if (broad > 0.34) {
            return MOSS;
        }
        if (broad > 0.12) {
            return GRASS;
        }
        if (broad < -0.36) {
            return PODZOL;
        }
        if (patch > 0.48) {
            return COARSE_DIRT;
        }
        if (patch < -0.46) {
            return GRAVEL;
        }
        return GRASS;
    }

    private int rockBandMaterial(int x, int y, int z) {
        double band = y + 2.6 * this.noise.noise2(x * 0.013 + 5.7, z * 0.013 - 2.1)
            + 0.8 * this.noise.noise2(x * 0.042 - 8.3, z * 0.042 + 3.9);
        int idx = Math.floorMod((int) Math.floor(band), 10);
        int mat = switch (idx) {
            case 1, 8 -> TUFF;
            case 3, 7 -> ANDESITE;
            case 4 -> DEEPSLATE;
            case 6 -> MOSSY_COBBLE;
            default -> STONE;
        };
        if (mat == STONE && this.noise.noise2(x * 0.030 + 31.0, z * 0.030 - 12.0) > 0.44 && y > 78) {
            return MOSSY_COBBLE;
        }
        return mat;
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static double hashRoll(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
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
        return h ^ (h >>> 33);
    }

    private static final class SiteRandom {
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
            return (this.nextLong() >>> 11) * 0x1.0p-53;
        }

        int nextInt(int bound) {
            return (int) Math.floorMod(this.nextLong(), (long) bound);
        }
    }
}
