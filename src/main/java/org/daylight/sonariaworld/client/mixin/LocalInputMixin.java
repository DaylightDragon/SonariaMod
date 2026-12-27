package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Input;
import org.daylight.sonariaworld.client.ClientMovementState;
import org.daylight.sonariaworld.client.access.JumpingAccessor;
import org.daylight.sonariaworld.client.access.LocalPlayerAccessor;
import org.daylight.sonariaworld.common.movement.InputState;
import org.daylight.sonariaworld.common.movement.MovementCommand;
import org.daylight.sonariaworld.common.movement.MovementContext;
import org.daylight.sonariaworld.common.movement.MovementControllers;
import org.daylight.sonariaworld.common.movement.MovementInputModifiers;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the active movement controller to the local player's standard movement inputs.
 * Vanilla physics, collision and networking remain intact.
 * Camera orientation (yRot) is never changed by the controller; only movement input is produced.
 * In UNCHANGED mode this mixin does nothing, so vanilla applyInput runs untouched.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalInputMixin {
    @Inject(method = "applyInput", at = @At("HEAD"), cancellable = true)
    private void sonaria$applyCustomInput(CallbackInfo ci) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        MovementMode mode = ClientMovementState.mode();
        float cameraYaw = self.getYRot();

        if (!((LocalPlayerAccessor) (Object) self).sonaria$isControlledCamera()) {
            return;
        }

        if (mode == MovementMode.UNCHANGED) {
            // Debug mode: let LocalPlayer.applyInput run the exact vanilla pipeline.
            ClientMovementState.setBodyYaw(self.getId(), cameraYaw);
            return;
        }

        Input input = self.input.keyPresses;
        InputState state = new InputState(
            input.forward(), input.backward(), input.left(), input.right(),
            input.jump(), input.shift(), input.sprint()
        );

        float bodyYaw;
        if (mode.hasIndependentBodyYaw()) {
            bodyYaw = ClientMovementState.getOrInitBodyYaw(self.getId(), cameraYaw);
        } else {
            bodyYaw = cameraYaw;
            ClientMovementState.setBodyYaw(self.getId(), bodyYaw);
        }

        boolean usingItem = self.isUsingItem() && !self.isPassenger();
        MovementInputModifiers modifiers = new MovementInputModifiers(
            self.isMovingSlowly(),
            (float) self.getAttributeValue(Attributes.SNEAKING_SPEED),
            usingItem,
            usingItem ? ((LocalPlayerAccessor) (Object) self).sonaria$itemUseSpeedMultiplier() : 1.0f
        );

        MovementContext context = new MovementContext(
            cameraYaw,
            bodyYaw,
            ClientMovementState.stats(),
            modifiers
        );
        MovementCommand command = MovementControllers.forMode(mode).evaluate(state, context);

        self.xxa = command.moveStrafe();
        self.zza = command.moveForward();
        ((JumpingAccessor) (Object) this).sonaria$setJumping(command.jump());

        if (mode.hasIndependentBodyYaw()) {
            float newBodyYaw = command.bodyYaw();
            ClientMovementState.setBodyYaw(self.getId(), newBodyYaw);
            self.yBodyRotO = self.yBodyRot;
            self.yBodyRot = newBodyYaw;
        }

        self.yBobO = self.yBob;
        self.xBobO = self.xBob;
        self.xBob = self.xBob + (self.getXRot() - self.xBob) * 0.5f;
        self.yBob = self.yBob + (self.getYRot() - self.yBob) * 0.5f;
        ci.cancel();
    }
}
