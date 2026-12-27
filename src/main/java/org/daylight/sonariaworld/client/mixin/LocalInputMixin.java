package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import org.daylight.sonariaworld.client.ClientMovementState;
import org.daylight.sonariaworld.client.access.JumpingAccessor;
import org.daylight.sonariaworld.common.movement.InputState;
import org.daylight.sonariaworld.common.movement.MovementCommand;
import org.daylight.sonariaworld.common.movement.MovementControllers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the active movement controller to the local player's standard movement inputs.
 * Vanilla physics, collision and networking remain intact.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalInputMixin {
    @Inject(method = "applyInput", at = @At("HEAD"), cancellable = true)
    private void sonaria$applyCustomInput(CallbackInfo ci) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        Input input = self.input.keyPresses;
        InputState state = new InputState(
            input.forward(), input.backward(), input.left(), input.right(),
            input.jump(), input.shift(), input.sprint()
        );
        MovementCommand command = MovementControllers.forMode(ClientMovementState.mode()).evaluate(state, 6.0f);
        if (command.turnYawDelta() != 0.0f) {
            self.setYRot(self.getYRot() + command.turnYawDelta());
        }
        self.xxa = command.moveStrafe();
        self.zza = command.moveForward();
        ((JumpingAccessor) (Object) this).sonaria$setJumping(command.jump());
        self.yBobO = self.yBob;
        self.xBobO = self.xBob;
        self.xBob = self.xBob + (self.getXRot() - self.xBob) * 0.5f;
        self.yBob = self.yBob + (self.getYRot() - self.yBob) * 0.5f;
        ci.cancel();
    }
}
