package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * Dedicated codec id for the anchored circular world; shares all routing/terrain machinery with
 * {@link CombinedSonariaChunkGenerator} but uses {@link AnchorBiomeSource} for the fixed map layout.
 */
public final class AnchorSonariaChunkGenerator extends CombinedSonariaChunkGenerator {
    public static final MapCodec<AnchorSonariaChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(AnchorSonariaChunkGenerator::new))
    );

    public AnchorSonariaChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }
}
