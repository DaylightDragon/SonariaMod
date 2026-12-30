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
import org.daylight.sonariaworld.common.worldgen.BiomeBorderField;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Dynamic biome source that automatically includes every biome in the {@code sonariaworld} namespace.
 *
 * <p>Newly added mod biomes are picked up from the datapack biome registry without editing any preset JSON.
 * The Overworld is split into 512x512 block regions (multiples of chunks, so no chunk straddles a biome border);
 * region (cx, cz) uses {@code floorMod(cx + cz, biomeCount)} of the sorted mod-biome list, so every mod biome appears
 * in a regular pattern and adjacent regions use different biomes whenever at least two exist.</p>
 *
 * <p>World presets are decoded while the worldgen datapack registry is still loading, at which point the biome
 * context is a {@code ConcurrentHolderGetter} (not a listable {@link HolderLookup}). The actual biome list is
 * therefore resolved on first use at runtime: from the frozen lookup when the preset was loaded with one, or from
 * the active server's frozen registry access otherwise (integrated-server world creation uses the preset instance
 * decoded during datapack loading directly).</p>
 */
public final class AllModBiomesBiomeSource extends BiomeSource {
    /** Block size of one biome region; multiple of 16 so chunks never cross biome borders. */
    public static final int REGION_BLOCKS = 512;
    /** Maximum noise warp applied to chunk-aligned biome region borders (blocks, approximate). */
    public static final double MAX_BORDER_WARP = 120.0;

    public static final MapCodec<AllModBiomesBiomeSource> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            RegistryOps.retrieveGetter(Registries.BIOME)
        ).apply(instance, AllModBiomesBiomeSource::new)
    );

    private final HolderGetter<Biome> getter;
    private volatile Object cachedLookupKey;
    private volatile List<Holder<Biome>> cachedModBiomes;

    public AllModBiomesBiomeSource(HolderGetter<Biome> getter) {
        this.getter = getter;
    }

    public HolderGetter<Biome> getter() {
        return this.getter;
    }

    @Override
    protected MapCodec<AllModBiomesBiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return this.modBiomes().stream();
    }

    /** Biome for a block position, quantised to the containing 4-block quart cell for consistency with chunk biomes. */
    public Holder<Biome> biomeAtBlock(int blockX, int blockZ) {
        return this.biomeAtQuart(QuartPos.fromBlock(blockX), QuartPos.fromBlock(blockZ));
    }

    /**
     * Block-resolution biome holder from the same continuous climate contour; used for visual surface materials so
     * the ground-colour border is smooth at block resolution instead of stair-stepping along 4x4 quart cells.
     */
    public Holder<Biome> biomeAtBlockSmooth(int blockX, int blockZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        if (biomes.isEmpty()) {
            throw new IllegalStateException("No sonariaworld biomes are loaded for " + SonariaWorldCommon.MOD_ID);
        }
        if (BiomeBorderField.biomeCount() != biomes.size()) {
            BiomeBorderField.setBiomeCount(biomes.size());
        }
        int index = BiomeBorderField.biomeIndexAt(blockX + 0.5, blockZ + 0.5, REGION_BLOCKS, biomes.size());
        return biomes.get(index);
    }

    /** Biome for a block position using only the low-frequency climate (ignores fine 17/8/4-block border jitter). */
    public Holder<Biome> biomeAtBlockLow(int blockX, int blockZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        if (biomes.isEmpty()) {
            throw new IllegalStateException("No sonariaworld biomes are loaded for " + SonariaWorldCommon.MOD_ID);
        }
        if (BiomeBorderField.biomeCount() != biomes.size()) {
            BiomeBorderField.setBiomeCount(biomes.size());
        }
        int index = BiomeBorderField.lowBiomeIndexAt(blockX + 0.5, blockZ + 0.5, REGION_BLOCKS, biomes.size());
        return biomes.get(index);
    }

    /** Biome for a noise/quart position; continuous warped cell layout, no chunk-edge quantisation. */
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
        return this.biomeAtQuart(quartX, quartZ);
    }

    private Holder<Biome> biomeAtQuart(int quartX, int quartZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        if (biomes.isEmpty()) {
            throw new IllegalStateException("No sonariaworld biomes are loaded for " + SonariaWorldCommon.MOD_ID);
        }
        if (BiomeBorderField.biomeCount() != biomes.size()) {
            BiomeBorderField.setBiomeCount(biomes.size());
        }
        // Sample the quart-cell centre so the 4x4 biome cells approximate the continuous climate contour.
        int index = BiomeBorderField.biomeIndexAt(quartX * 4.0 + 2.0, quartZ * 4.0 + 2.0,
            REGION_BLOCKS, biomes.size());
        return biomes.get(index);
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
                lookup.listElements()
                    .filter(ref -> ref.key().identifier().getNamespace().equals(SonariaWorldCommon.MOD_ID))
                    .filter(ref -> {
                        String path = ref.key().identifier().getPath();
                        return !path.equals("sea") && !path.equals("oasis") && !path.equals("plains_grove")
                            && !path.equals("plains_highlands")
                            && !path.equals("redwoods_flat") && !path.equals("redwoods_highlands")
                            && !path.equals("redwoods_forest");
                    })
                    .sorted(Comparator.comparing(ref -> ref.key().identifier().toString()))
                    .forEach(found::add);
                cached = List.copyOf(found);
                this.cachedLookupKey = key;
                this.cachedModBiomes = cached;
                int archIndex = -1;
                int redwoodsIndex = -1;
                int tundraIndex = -1;
                int swampIndex = -1;
                int volcanoIndex = -1;
                int layeredIndex = -1;
                int plainsIndex = -1;
                int mountainsIndex = -1;
                int flowerCaveIndex = -1;
                int floatingIslandsIndex = -1;
                for (int i = 0; i < cached.size(); i++) {
                    String path = cached.get(i).unwrapKey().map(k -> k.identifier().getPath()).orElse("");
                    if (path.equals("arch_desert")) {
                        archIndex = i;
                    } else if (path.equals("redwoods")) {
                        redwoodsIndex = i;
                    } else if (path.equals("tundra")) {
                        tundraIndex = i;
                    } else if (path.equals("swamp")) {
                        swampIndex = i;
                    } else if (path.equals("extinct_volcano")) {
                        volcanoIndex = i;
                    } else if (path.equals("layered_plateau_desert")) {
                        layeredIndex = i;
                    } else if (path.equals("plains")) {
                        plainsIndex = i;
                    } else if (path.equals("mountains")) {
                        mountainsIndex = i;
                    } else if (path.equals("flower_cave")) {
                        flowerCaveIndex = i;
                    } else if (path.equals("floating_islands")) {
                        floatingIslandsIndex = i;
                    }
                }
                BiomeBorderField.setBiomeCount(cached.size());
                BiomeBorderField.setArchIndex(archIndex);
                BiomeBorderField.setRedwoodsIndex(redwoodsIndex);
                BiomeBorderField.setTundraIndex(tundraIndex);
                BiomeBorderField.setSwampIndex(swampIndex);
                BiomeBorderField.setVolcanoIndex(volcanoIndex);
                BiomeBorderField.setLayeredIndex(layeredIndex);
                BiomeBorderField.setPlainsIndex(plainsIndex);
                BiomeBorderField.setMountainsIndex(mountainsIndex);
                BiomeBorderField.setFlowerCaveIndex(flowerCaveIndex);
                BiomeBorderField.setFloatingIslandsIndex(floatingIslandsIndex);
                BiomeBorderField.setSeaIndex(-1);
                BiomeBorderField.setAnchorLayout(null);
            }
            return cached;
        }
    }

    /** Stable cache key: the decoded lookup itself, or the active server when decoding used a concurrent getter. */
    private Object lookupKey() {
        if (this.getter instanceof HolderLookup<?>) {
            return this.getter;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            return server;
        }
        throw new IllegalStateException("No biome registry available yet for " + SonariaWorldCommon.MOD_ID + " biome source");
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
