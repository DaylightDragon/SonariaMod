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

    public static final int RIDGE_CELL = 400;
    public static final double RIDGE_CHANCE = 0.78;
    public static final int POND_CELL = 176;
    public static final double POND_CHANCE = 0.26;
    private static final double POND_INFLUENCE = 1.6;
    private static final double POND_HEIGHT_INFLUENCE = 2.3;
    private static final int RIDGE_QUERY_MARGIN = 360;
    private static final int CACHE_LIMIT = 2048;

    private static final long SALT = 0x7D4A2C19L;
    private static final long RIDGE_SALT = 0x3B1E9A71L;
    private static final long POND_SALT = 0x6C2D8E53L;
    private static final ConcurrentHashMap<Long, TundraField> RAW_SAMPLERS = new ConcurrentHashMap<>();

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
        private final double step;
        private final double tiltU;
        private final double tiltV;
        private final double bend;
        private final double twist;
        private final double skyPhase1;
        private final double skyPhase2;
        private final double heightPhase2;
        private final double heightPhase3;
        private final double[] lobeAmp;
        private final double[] lobePhase;
        private final double[] segQ;
        private final double[] segH0;
        private final double[] segH1;
        private final int[] segType;
        private final double topD;
        private final double summitExtra;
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
                     double halfWid, int baseFloor, double step, double tiltU, double tiltV, double bend,
                     double twist, double skyPhase1, double skyPhase2, double heightPhase2, double heightPhase3,
                     double[] lobeAmp, double[] lobePhase, double[] segQ, double[] segH0, double[] segH1,
                     int[] segType, double topD, double summitExtra, Shelf[] shelves, int layerCount) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.cos = Math.cos(yaw);
            this.sin = Math.sin(yaw);
            this.halfLen = halfLen;
            this.halfWid = halfWid;
            this.baseFloor = baseFloor;
            this.step = step;
            this.tiltU = tiltU;
            this.tiltV = tiltV;
            this.bend = bend;
            this.twist = twist;
            this.skyPhase1 = skyPhase1;
            this.skyPhase2 = skyPhase2;
            this.heightPhase2 = heightPhase2;
            this.heightPhase3 = heightPhase3;
            this.lobeAmp = lobeAmp;
            this.lobePhase = lobePhase;
            this.segQ = segQ;
            this.segH0 = segH0;
            this.segH1 = segH1;
            this.segType = segType;
            this.topD = topD;
            this.summitExtra = summitExtra;
            this.shelves = shelves;
            this.layerCount = layerCount;
            double maxSegH = 0.0;
            for (double h : segH1) {
                maxSegH = Math.max(maxSegH, h);
            }
            this.topHeightRaw = maxSegH + summitExtra;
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
            this.maxY = baseFloor + 2.0 + (maxSegH + summitExtra) * 1.08 + tiltExt + 14.0;
            this.topMax = (int) Math.floor(this.maxY);
        }

        public boolean intersectsXZ(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        /** Normalised ellipse coordinates around the bent ridge spine; out[0]=theta, out[1]=rad. */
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

        /** Wavy angular-lobe contour with a twist: contours bend/spiral along the flanks instead of being plain ovals. */
        private double edgeAt(double theta, double rad) {
            double turned = theta + this.twist * rad;
            double edge = 1.0;
            edge += this.lobeAmp[0] * Math.cos(2.0 * turned + this.lobePhase[0]);
            edge += this.lobeAmp[1] * Math.cos(3.0 * turned + this.lobePhase[1]);
            edge += this.lobeAmp[2] * Math.cos(4.0 * turned + this.lobePhase[2]);
            return Math.max(0.55, edge);
        }

        /** Longitudinal elevation factor: uneven summits and slightly descending/varying terraces along the ridge. */
        private double skyline(double u) {
            double un = u / this.halfLen;
            return 0.87
                + 0.08 * Math.cos(un * Math.PI * 2.3 + this.skyPhase1)
                + 0.05 * Math.cos(un * Math.PI * 4.4 + this.skyPhase2);
        }

        /** Angular elevation factor: makes contour bands wavy/ever-so-slightly diagonal around the sides. */
        private double heightFactor(double theta) {
            return 0.92
                + 0.05 * Math.cos(2.0 * theta + this.heightPhase2)
                + 0.03 * Math.cos(3.0 * theta + this.heightPhase3);
        }

        /**
         * Raw radial profile in blocks above the base foot, before longitudinal/angular warping and tilt.
         * Segments are ordered from outer edge (q=0, d=1) to summit (q=1, d=0):
         *   type 1 = broad smooth ramp band (~20 degrees, eased),
         *   type 0 = narrow rounded cliff riser (keeps rocky layered ledges),
         *   type 2 = flat-ish bench between transitions.
         * The inner top-bench region additionally carries a rounded summit dome of height summitExtra.
         */
        private double profileRaw(double d) {
            if (d >= 1.0) {
                return Double.NEGATIVE_INFINITY;
            }
            double q = 1.0 - d;
            if (q < 0.0) {
                q = 0.0;
            }
            int idx = 0;
            while (idx < this.segQ.length - 1 && q > this.segQ[idx]) {
                idx++;
            }
            double q0 = idx == 0 ? 0.0 : this.segQ[idx - 1];
            double q1 = this.segQ[idx];
            double t = q1 > q0 ? clamp((q - q0) / (q1 - q0), 0.0, 1.0) : 1.0;
            double h;
            int type = this.segType[idx];
            if (type == 1) {
                double e = t - 0.04 * Math.sin(2.0 * Math.PI * t);
                h = this.segH0[idx] + (this.segH1[idx] - this.segH0[idx]) * e;
            } else if (type == 0) {
                h = this.segH0[idx] + (this.segH1[idx] - this.segH0[idx]) * smoothstep(0.0, 1.0, t);
            } else {
                h = this.segH1[idx];
            }
            if (d < this.topD) {
                double x = d / this.topD;
                h += this.summitExtra * (1.0 - Math.pow(x, 1.8));
            }
            return h;
        }

        private double terraceHeight(double u, double v, double theta, double d) {
            double raw = this.profileRaw(d);
            if (raw == Double.NEGATIVE_INFINITY) {
                return Double.NEGATIVE_INFINITY;
            }
            double scale = this.skyline(u) * this.heightFactor(theta);
            return 2.0 + raw * scale + this.tiltU * u + this.tiltV * v;
        }

        /**
         * Top Y of an active overhanging arc balcony attached to a cliff riser, or NaN. The balcony hugs the top of
         * its cliff (innerD), protrudes a constant block distance over a curved arc mask and follows the local
         * (warped/tilted) bench height.
         */
        private double activeShelfTop(Shelf s, double u, double v, double theta, double d) {
            if (d < s.innerD - 0.075) {
                return Double.NaN;
            }
            double arc = Math.cos(s.freq * theta + s.phase);
            double rawMask = (arc - s.threshold) / (1.0 - s.threshold);
            if (rawMask <= 0.0) {
                return Double.NaN;
            }
            double mask = rawMask >= 1.0 ? 1.0 : rawMask * rawMask * (3.0 - 2.0 * rawMask);
            double edge = this.edgeAt(theta, s.innerD);
            double ct = Math.cos(theta);
            double st = Math.sin(theta);
            double rlen = Math.sqrt(this.halfLen * ct * this.halfLen * ct + this.halfWid * st * this.halfWid * st);
            double allowed = s.innerD + (s.protrude * mask) / (Math.max(8.0, rlen) * edge);
            if (d > allowed) {
                return Double.NaN;
            }
            double scale = this.skyline(u) * this.heightFactor(theta);
            return this.baseFloor + 2.0 + s.topRaw * scale - 0.45 + this.tiltU * u + this.tiltV * v;
        }

        /** Top solid block Y at a column (MIN_VALUE if no ridge terrain/shelf covers it). */
        public int topBlockY(int x, int z) {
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
            int best = Integer.MIN_VALUE;
            double h = this.terraceHeight(u, v, theta, d);
            if (h != Double.NEGATIVE_INFINITY) {
                best = this.baseFloor + (int) Math.floor(h - 0.5);
            }
            for (Shelf s : this.shelves) {
                double top = this.activeShelfTop(s, u, v, theta, d);
                if (!Double.isNaN(top)) {
                    int sy = (int) Math.floor(top - 0.5);
                    if (sy > best) {
                        best = sy;
                    }
                }
            }
            return best;
        }

        /** True if the point (block x,y,z) lies inside the terraced ridge or one of its arc balconies. */
        public boolean containsBlock(int x, int y, int z) {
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
            double h = this.terraceHeight(u, v, theta, d);
            if (h != Double.NEGATIVE_INFINITY && py <= this.baseFloor + h) {
                return true;
            }
            for (Shelf s : this.shelves) {
                double top = this.activeShelfTop(s, u, v, theta, d);
                if (!Double.isNaN(top) && py <= top && py >= top - s.thickness) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Shelf {
        final int level;
        final double topRaw;
        final double innerD;
        final double protrude;
        final double freq;
        final double phase;
        final double threshold;
        final double thickness;

        Shelf(int level, double topRaw, double innerD, double protrude, double freq, double phase, double threshold,
              double thickness) {
            this.level = level;
            this.topRaw = topRaw;
            this.innerD = innerD;
            this.protrude = protrude;
            this.freq = freq;
            this.phase = phase;
            this.threshold = threshold;
            this.thickness = thickness;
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

    private LayeredRidge computeRidge(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, RIDGE_SALT, cellX, cellZ), 0x51ED270BL, 0L, 0L));
        if (rng.nextDouble() > RIDGE_CHANCE) {
            return null;
        }
        double centerX = cellX * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 18.0;
        double centerZ = cellZ * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 18.0;
        double halfLen = 150.0 + rng.nextDouble() * 50.0;
        if (this.borderGrid > 0) {
            int tundraIdx = BiomeBorderField.tundraIndex();
            int count = BiomeBorderField.biomeCount();
            if (tundraIdx >= 0 && count > 1
                && BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != tundraIdx) {
                return null;
            }
        }
        double yaw = rng.nextDouble() * Math.PI;
        double base = this.rawBaseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        int baseFloor = (int) Math.floor(base);
        int layers = 6 + rng.nextInt(2);
        double step = 8.5 + rng.nextDouble() * 2.2;
        double tiltU = (rng.nextDouble() * 2.0 - 1.0) * 0.045;
        double tiltV = (rng.nextDouble() * 2.0 - 1.0) * 0.030;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * halfLen * 0.18;
        double twist = (rng.nextDouble() * 2.0 - 1.0) * 0.65;
        double skyPhase1 = rng.nextDouble() * Math.PI * 2.0;
        double skyPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double heightPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double heightPhase3 = rng.nextDouble() * Math.PI * 2.0;
        double summitExtra = 11.0 + rng.nextDouble() * 9.0;
        double[] lobeAmp = {
            0.07 + rng.nextDouble() * 0.07,
            0.04 + rng.nextDouble() * 0.05,
            0.015 + rng.nextDouble() * 0.03
        };
        double[] lobePhase = {
            rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0
        };
        int rampCount = 2 + rng.nextInt(2);
        boolean[] isRamp = new boolean[layers];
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
        for (int i = 0; i < rampCount; i++) {
            isRamp[order[i]] = true;
        }
        List<Double> endWidths = new ArrayList<>();
        List<Double> h0s = new ArrayList<>();
        List<Double> h1s = new ArrayList<>();
        List<Integer> types = new ArrayList<>();
        List<double[]> cliffShelfSpecs = new ArrayList<>();
        double totalWidth = 0.0;
        double topWidth = 7.0;
        for (int k = 0; k < layers; k++) {
            double transW;
            if (isRamp[k]) {
                double angleDeg = 17.0 + rng.nextDouble() * 5.0;
                transW = step / Math.tan(Math.toRadians(angleDeg));
            } else {
                transW = 2.2 + rng.nextDouble() * 1.8;
            }
            totalWidth += transW;
            endWidths.add(totalWidth);
            h0s.add(k * step);
            h1s.add((k + 1) * step);
            types.add(isRamp[k] ? 1 : 0);
            if (!isRamp[k]) {
                double protrude = 8.0 + rng.nextDouble() * 9.0;
                double freq = (rng.nextDouble() < 0.45) ? 1.0 : 2.0;
                double phase = rng.nextDouble() * Math.PI * 2.0;
                double threshold = -0.20 + rng.nextDouble() * 0.50;
                double thickness = 4.5 + rng.nextDouble() * 2.5;
                cliffShelfSpecs.add(new double[]{k, totalWidth, protrude, freq, phase, threshold, thickness});
            }
            if (k < layers - 1) {
                double benchW = 2.0 + rng.nextDouble() * 2.8;
                totalWidth += benchW;
                endWidths.add(totalWidth);
                h0s.add((k + 1) * step);
                h1s.add((k + 1) * step);
                types.add(2);
            } else {
                topWidth = 6.5 + rng.nextDouble() * 3.5;
                totalWidth += topWidth;
                endWidths.add(totalWidth);
                h0s.add((k + 1) * step);
                h1s.add((k + 1) * step);
                types.add(2);
            }
        }
        double halfWid = clamp(totalWidth, 70.0, 115.0);
        double topD = topWidth / totalWidth;
        int segCount = endWidths.size();
        double[] segQ = new double[segCount];
        double[] segH0 = new double[segCount];
        double[] segH1 = new double[segCount];
        int[] segType = new int[segCount];
        for (int i = 0; i < segCount; i++) {
            segQ[i] = endWidths.get(i) / totalWidth;
            segH0[i] = h0s.get(i);
            segH1[i] = h1s.get(i);
            segType[i] = types.get(i);
        }
        Shelf[] shelves = new Shelf[cliffShelfSpecs.size()];
        for (int i = 0; i < shelves.length; i++) {
            double[] sp = cliffShelfSpecs.get(i);
            int level = (int) sp[0];
            double innerD = 1.0 - sp[1] / totalWidth;
            shelves[i] = new Shelf(level, (level + 1) * step, innerD, sp[2], sp[3], sp[4], sp[5], sp[6]);
        }
        return new LayeredRidge(cellX, cellZ, centerX, centerZ, yaw, halfLen, halfWid, baseFloor, step,
            tiltU, tiltV, bend, twist, skyPhase1, skyPhase2, heightPhase2, heightPhase3, lobeAmp, lobePhase,
            segQ, segH0, segH1, segType, topD, summitExtra, shelves, layers);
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
        double sizeRoll = rng.nextDouble();
        double radius;
        if (sizeRoll < 0.48) {
            radius = 9.0 + rng.nextDouble() * 5.0;
        } else if (sizeRoll < 0.82) {
            radius = 14.0 + rng.nextDouble() * 7.0;
        } else {
            radius = 20.0 + rng.nextDouble() * 7.0;
        }
        double aspect = 0.55 + rng.nextDouble() * 0.42;
        double reach = Math.max(radius, radius * aspect) * 2.6 + 22.0;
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
        List<LayeredRidge> hit = new ArrayList<>();
        int ridgeTop = Integer.MIN_VALUE;
        for (LayeredRidge ridge : ridges) {
            if (x + 0.5 < ridge.minX || x + 0.5 > ridge.maxX || z + 0.5 < ridge.minZ || z + 0.5 > ridge.maxZ) {
                continue;
            }
            int top = ridge.topBlockY(x, z);
            if (top > Integer.MIN_VALUE) {
                hit.add(ridge);
                ridgeTop = Math.max(ridgeTop, top);
            }
        }
        int topSolid = Math.max(groundTop, ridgeTop);
        double altitude = clamp((topSolid - 80.0) / 50.0, 0.0, 1.0);
        double snowNoise = 0.68 * this.noise.noise2(x * 0.018 + 17.3, z * 0.018 - 8.4)
            + 0.27 * this.noise.noise2(x * 0.045 - 4.2, z * 0.045 + 7.1)
            + 0.05 * this.noise.noise2(x * 0.12 + 1.1, z * 0.12 - 5.5);
        boolean snowTop = snowNoise + 1.0 * altitude > 0.50;
        return new ColumnPlan(base, height, groundTop, topSolid, waterLevel, activePond, activeS, snowTop,
            hit.toArray(new LayeredRidge[0]));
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
        for (LayeredRidge ridge : plan.ridges) {
            if (ridge.containsBlock(x, y, z)) {
                return true;
            }
        }
        return false;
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
