package org.daylight.sonariaworld.common.registry;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.entity.LissiceousEntity;
import org.daylight.sonariaworld.common.entity.OlatuaEntity;
import org.daylight.sonariaworld.common.creature.CreatureBearer;
import org.daylight.sonariaworld.common.movement.CreatureMovementStats;

import java.util.function.BiConsumer;

public final class EntityRegistry {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, SonariaWorldCommon.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<OlatuaEntity>> OLATUA = ENTITY_TYPES.register(
        "olatua",
        () -> EntityType.Builder.of(OlatuaEntity::new, MobCategory.CREATURE)
            .sized(0.9f, 1.0f)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, "olatua")))
    );

    public static final DeferredHolder<EntityType<?>, EntityType<LissiceousEntity>> LISSICEOUS = ENTITY_TYPES.register(
        "lissiceous",
        () -> EntityType.Builder.of(LissiceousEntity::new, MobCategory.CREATURE)
            .sized(1.2f, 1.75f)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, "lissiceous")))
    );

    private EntityRegistry() {
    }

    public static void registerAttributes(BiConsumer<EntityType<? extends net.minecraft.world.entity.LivingEntity>, AttributeSupplier> registrar) {
        registrar.accept(OLATUA.get(), PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 20.0D)
            .add(Attributes.MOVEMENT_SPEED, 0.23D)
            .add(Attributes.FOLLOW_RANGE, 16.0D)
            .add(Attributes.STEP_HEIGHT, CreatureMovementStats.CREATURE_STEP_HEIGHT)
            .build());
        registrar.accept(LISSICEOUS.get(), PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 20.0D)
            .add(Attributes.MOVEMENT_SPEED, 0.23D)
            .add(Attributes.FOLLOW_RANGE, 16.0D)
            .add(Attributes.STEP_HEIGHT, CreatureMovementStats.CREATURE_STEP_HEIGHT)
            .build());
    }
}
