package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.daylight.sonariaworld.client.access.LocalPlayerAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerAccessorMixin implements LocalPlayerAccessor {
    @Invoker("itemUseSpeedMultiplier")
    abstract float sonaria$invokeItemUseSpeedMultiplier();

    @Invoker("isControlledCamera")
    abstract boolean sonaria$invokeIsControlledCamera();

    @Override
    public float sonaria$itemUseSpeedMultiplier() {
        return this.sonaria$invokeItemUseSpeedMultiplier();
    }

    @Override
    public boolean sonaria$isControlledCamera() {
        return this.sonaria$invokeIsControlledCamera();
    }
}
