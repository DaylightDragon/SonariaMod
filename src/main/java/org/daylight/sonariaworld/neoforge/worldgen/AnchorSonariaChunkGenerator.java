package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.daylight.sonariaworld.common.worldgen.AnchorLayout;

/**
 * Dedicated codec id for the anchored circular world; shares all routing/terrain machinery with
 * {@link CombinedSonariaChunkGenerator} but uses {@link AnchorBiomeSource} for the fixed map layout.
 * The optional {@code radius} field (blocks, default 400 / diameter 800) controls the circle size and is editable
 * through the Create World "Customize" screen.
 */
public final class AnchorSonariaChunkGenerator extends CombinedSonariaChunkGenerator {
    public static final int DEFAULT_RADIUS = (int) AnchorLayout.DEFAULT_RADIUS;
    public static final int MIN_RADIUS = (int) AnchorLayout.MIN_RADIUS;
    public static final int MAX_RADIUS = (int) AnchorLayout.MAX_RADIUS;

    public static final MapCodec<AnchorSonariaChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
            Codec.intRange(MIN_RADIUS, MAX_RADIUS).optionalFieldOf("radius", DEFAULT_RADIUS)
                .forGetter(AnchorSonariaChunkGenerator::radius)
        ).apply(instance, instance.stable(AnchorSonariaChunkGenerator::new))
    );

    private final int radius;

    public AnchorSonariaChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, DEFAULT_RADIUS);
    }

    public AnchorSonariaChunkGenerator(BiomeSource biomeSource, int radius) {
        super(biomeSource);
        this.radius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius));
    }

    public int radius() {
        return this.radius;
    }

    public AnchorSonariaChunkGenerator withRadius(int newRadius) {
        return new AnchorSonariaChunkGenerator(this.getBiomeSource(), newRadius);
    }

    @Override
    protected double anchorRadius() {
        return this.radius;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }
}
