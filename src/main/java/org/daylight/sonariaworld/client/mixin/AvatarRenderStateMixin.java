package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.daylight.sonariaworld.client.access.MorphRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public class AvatarRenderStateMixin implements MorphRenderState {
    @Unique
    private LivingEntity sonaria$realPlayerEntity;

    @Override
    public void sonaria$setRealPlayerEntity(LivingEntity entity) {
        this.sonaria$realPlayerEntity = entity;
    }

    @Override
    public LivingEntity sonaria$getRealPlayerEntity() {
        return this.sonaria$realPlayerEntity;
    }
}
