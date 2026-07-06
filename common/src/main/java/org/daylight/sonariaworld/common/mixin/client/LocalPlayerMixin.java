package org.daylight.sonariaworld.common.mixin.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.morph.*;
import org.daylight.sonariaworld.common.network.client.ClientMorphRotationSender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void morph$movementTick(CallbackInfo ci) {
        if((Object) this instanceof LocalPlayer) {
            MorphMovementController.tick((Player) (Object)this);
            ClientMorphRotationSender.tick();
        }
    }
}
