package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.daylight.sonariaworld.client.ClientMovementState;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Abstract sprint impulse for morphed TANK/HYBRID movement.
 *
 * <p>Vanilla sprint logic ({@code LocalPlayer#aiStep}, {@code canStartSprinting},
 * {@code shouldStopRunSprinting}) requires {@code ClientInput#hasForwardImpulse()} - raw W / positive
 * camera-forward input. While morphed in an independent-body-yaw mode, the abstract movement input
 * overrides it: TANK may sprint from any WASD direction (including S while looking forward), while
 * HYBRID only counts forward W movement (W, W+A, W+D; not S or pure strafing). Sprint key and
 * double-tap sprint then work accordingly, and all other vanilla sprint conditions (crouch, item use,
 * collisions, food, water, etc.) still apply.</p>
 */
@Mixin(ClientInput.class)
public abstract class ClientInputMixin {
    @Shadow
    public Input keyPresses;

    @Inject(method = "hasForwardImpulse", at = @At("HEAD"), cancellable = true)
    private void sonaria$hasAbstractForwardImpulse(CallbackInfoReturnable<Boolean> cir) {
        MovementMode mode = ClientMovementState.mode();
        if (!mode.hasIndependentBodyYaw()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !ClientMorphService.get(minecraft.player).morphed()) {
            return;
        }
        Input keys = this.keyPresses;
        if (keys == null) {
            return;
        }
        boolean abstractForward = mode == MovementMode.TANK
            ? (keys.forward() || keys.backward() || keys.left() || keys.right())
            : (keys.forward() && !keys.backward());
        if (abstractForward) {
            cir.setReturnValue(true);
        }
    }
}
