package org.daylight.sonariaworld.client.mixin;

import org.daylight.sonariaworld.client.access.JumpingAccessor;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(LivingEntity.class)
public abstract class LivingEntityAccessorMixin implements JumpingAccessor {
    @Shadow
    protected boolean jumping;

    @Override
    public void sonaria$setJumping(boolean jumping) {
        this.jumping = jumping;
    }
}
