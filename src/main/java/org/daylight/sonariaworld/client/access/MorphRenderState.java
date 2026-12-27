package org.daylight.sonariaworld.client.access;

import net.minecraft.world.entity.LivingEntity;

public interface MorphRenderState {
    void sonaria$setRealPlayerEntity(LivingEntity entity);

    LivingEntity sonaria$getRealPlayerEntity();
}
