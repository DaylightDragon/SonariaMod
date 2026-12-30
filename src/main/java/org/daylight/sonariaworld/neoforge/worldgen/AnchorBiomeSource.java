package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.worldgen.AnchorLayout;
import org.daylight.sonariaworld.common.worldgen.BiomeBorderField;
import org.daylight.sonariaworld.common.worldgen.OasisField;
import org.daylight.sonariaworld.common.worldgen.PlainsSubBiomes;
import org.daylight.sonariaworld.common.worldgen.RedwoodsSubBiomes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Biome source for the anchored circular world: all mod biomes (including the special sea-only biome) are placed on a
 * fixed 2k-diameter continent layout with a small per-seed anchor jitter and seed-dependent edge warping. Outside the
 * circle is infinite sea; the biome source and the combined chunk generator share the same static layout.
 */
public final class AnchorBiomeSource extends BiomeSource {
    public static final MapCodec<AnchorBiomeSource> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            RegistryOps.retrieveGetter(Registries.BIOME)
        ).apply(instance, AnchorBiomeSource::new)
    );

    private final HolderGetter<Biome> getter;
    private volatile Object cachedLookupKey;
    private volatile List<Holder<Biome>> cachedModBiomes;
    private volatile int plainsGroveIndex = -1;
    private volatile int plainsHighlandsIndex = -1;
    private volatile int redwoodsFlatIndex = -1;
    private volatile int redwoodsHighlandsIndex = -1;
    private volatile int redwoodsForestIndex = -1;
    private volatile Holder<Biome> oasisBiome;

    public AnchorBiomeSource(HolderGetter<Biome> getter) {
        this.getter = getter;
    }

    @Override
    protected MapCodec<? extends AnchorBiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        List<Holder<Biome>> biomes = this.modBiomes();
        Holder<Biome> oasis = this.oasisBiome;
        return oasis == null ? biomes.stream() : Stream.concat(biomes.stream(), Stream.of(oasis));
    }

    public Holder<Biome> biomeAtBlock(int blockX, int blockZ) {
        return this.biomeAtQuart(QuartPos.fromBlock(blockX), QuartPos.fromBlock(blockZ));
    }

    public Holder<Biome> biomeAtBlockSmooth(int blockX, int blockZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        int index = BiomeBorderField.biomeIndexAt(blockX + 0.5, blockZ + 0.5, 512, biomes.size());
        return this.resolveBiome(biomes, index, blockX + 0.5, blockZ + 0.5);
    }

    public Holder<Biome> biomeAtBlockLow(int blockX, int blockZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        int index = BiomeBorderField.lowBiomeIndexAt(blockX + 0.5, blockZ + 0.5, 512, biomes.size());
        return biomes.get(index);
    }

    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
        return this.biomeAtQuart(quartX, quartZ);
    }

    private Holder<Biome> biomeAtQuart(int quartX, int quartZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        double x = quartX * 4.0 + 2.0;
        double z = quartZ * 4.0 + 2.0;
        int index = BiomeBorderField.biomeIndexAt(x, z, 512, biomes.size());
        return this.resolveBiome(biomes, index, x, z);
    }

    private Holder<Biome> resolveBiome(List<Holder<Biome>> biomes, int index, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout != null && index == BiomeBorderField.archIndex() && this.oasisBiome != null
            && OasisField.anchorZoneContains(layout.seed(), x, z)) {
            return this.oasisBiome;
        }
        return biomes.get(this.resolveSubBiome(index, x, z));
    }

    /** Resolves anchored Plains and Redwoods regions into their shared-code sub-biomes. */
    private int resolveSubBiome(int index, double x, double z) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return index;
        }
        long seed = layout.seed();
        if (index == BiomeBorderField.plainsIndex()) {
            return switch (PlainsSubBiomes.subtypeAt(seed, x, z)) {
                case HIGHLANDS -> this.plainsHighlandsIndex >= 0 ? this.plainsHighlandsIndex : index;
                case GROVE -> this.plainsGroveIndex >= 0 ? this.plainsGroveIndex : index;
                default -> index;
            };
        }
        if (index == BiomeBorderField.redwoodsIndex()) {
            return switch (RedwoodsSubBiomes.subtypeAt(seed, x, z)) {
                case FLAT -> this.redwoodsFlatIndex >= 0 ? this.redwoodsFlatIndex : index;
                case HIGHLANDS -> this.redwoodsHighlandsIndex >= 0 ? this.redwoodsHighlandsIndex : index;
                case FOREST -> this.redwoodsForestIndex >= 0 ? this.redwoodsForestIndex : index;
                default -> index;
            };
        }
        return index;
    }

    /** Called by the chunk generator as soon as the world seed is known, rebinding the layout jitter/edge warp. */
    public void updateSeed(long seed) {
        this.updateSeed(seed, AnchorLayout.DEFAULT_RADIUS);
    }

    /** Rebinds both world seed and configured circle radius (blocks). */
    public void updateSeed(long seed, double radius) {
        this.modBiomes();
        BiomeBorderField.updateAnchorSeed(seed, radius);
    }

    private List<Holder<Biome>> modBiomes() {
        Object key = this.lookupKey();
        List<Holder<Biome>> cached = this.cachedModBiomes;
        if (cached != null && key == this.cachedLookupKey) {
            return cached;
        }
        synchronized (this) {
            cached = this.cachedModBiomes;
            if (cached == null || key != this.cachedLookupKey) {
                HolderLookup<Biome> lookup = resolveLookup(key);
                List<Holder<Biome>> found = new ArrayList<>();
                Holder<Biome> oasisHolder = null;
                List<Holder.Reference<Biome>> refs = lookup.listElements()
                    .filter(ref -> ref.key().identifier().getNamespace().equals(SonariaWorldCommon.MOD_ID))
                    .sorted(Comparator.comparing(ref -> ref.key().identifier().toString()))
                    .toList();
                for (Holder.Reference<Biome> ref : refs) {
                    if (ref.key().identifier().getPath().equals("oasis")) {
                        oasisHolder = ref;
                    } else {
                        found.add(ref);
                    }
                }
                cached = List.copyOf(found);
                this.oasisBiome = oasisHolder;
                this.cachedLookupKey = key;
                this.cachedModBiomes = cached;
                int arch = -1, redwoods = -1, tundra = -1, swamp = -1, volcano = -1, layered = -1;
                int plains = -1, mountains = -1, flowerCave = -1, floating = -1, sea = -1, plainsGrove = -1;
                int plainsHighlands = -1, redwoodsFlat = -1, redwoodsHighlands = -1, redwoodsForest = -1;
                for (int i = 0; i < cached.size(); i++) {
                    String path = cached.get(i).unwrapKey().map(k -> k.identifier().getPath()).orElse("");
                    switch (path) {
                        case "arch_desert" -> arch = i;
                        case "redwoods" -> redwoods = i;
                        case "tundra" -> tundra = i;
                        case "swamp" -> swamp = i;
                        case "extinct_volcano" -> volcano = i;
                        case "layered_plateau_desert" -> layered = i;
                        case "plains" -> plains = i;
                        case "plains_grove" -> plainsGrove = i;
                        case "plains_highlands" -> plainsHighlands = i;
                        case "redwoods_flat" -> redwoodsFlat = i;
                        case "redwoods_highlands" -> redwoodsHighlands = i;
                        case "redwoods_forest" -> redwoodsForest = i;
                        case "mountains" -> mountains = i;
                        case "flower_cave" -> flowerCave = i;
                        case "floating_islands" -> floating = i;
                        case "sea" -> sea = i;
                        default -> {
                        }
                    }
                }
                this.plainsGroveIndex = plainsGrove;
                this.plainsHighlandsIndex = plainsHighlands;
                this.redwoodsFlatIndex = redwoodsFlat;
                this.redwoodsHighlandsIndex = redwoodsHighlands;
                this.redwoodsForestIndex = redwoodsForest;
                BiomeBorderField.setBiomeCount(cached.size());
                BiomeBorderField.setArchIndex(arch);
                BiomeBorderField.setRedwoodsIndex(redwoods);
                BiomeBorderField.setTundraIndex(tundra);
                BiomeBorderField.setSwampIndex(swamp);
                BiomeBorderField.setVolcanoIndex(volcano);
                BiomeBorderField.setLayeredIndex(layered);
                BiomeBorderField.setPlainsIndex(plains);
                BiomeBorderField.setMountainsIndex(mountains);
                BiomeBorderField.setFlowerCaveIndex(flowerCave);
                BiomeBorderField.setFloatingIslandsIndex(floating);
                BiomeBorderField.setSeaIndex(sea);
                BiomeBorderField.setAnchorLayout(AnchorLayout.create(0L));
            }
            return cached;
        }
    }

    private Object lookupKey() {
        if (this.getter instanceof HolderLookup<?>) {
            return this.getter;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            return server;
        }
        throw new IllegalStateException("No biome registry available yet for " + SonariaWorldCommon.MOD_ID + " anchor biome source");
    }

    @SuppressWarnings("unchecked")
    private static HolderLookup<Biome> resolveLookup(Object key) {
        if (key instanceof HolderLookup<?> lookup) {
            return (HolderLookup<Biome>) lookup;
        }
        if (key instanceof MinecraftServer server) {
            return server.registryAccess().lookupOrThrow(Registries.BIOME);
        }
        throw new IllegalStateException("Unexpected biome lookup key: " + key);
    }

    @Override
    public NoiseBiomeResolver createResolver(Climate.Sampler sampler) {
        return (quartX, quartY, quartZ) -> this.biomeAtQuart(quartX, quartZ);
    }
}
