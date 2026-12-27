package org.daylight.sonariaworld.common.movement;

/**
 * Technical fallback movement: pure vanilla player-style camera-relative input with immediate
 * body alignment to the look direction. Does not use creature turn speed; move speed still comes
 * from the creature stats.
 *
 * Also hosts the shared vanilla input-shaping helper used by the hybrid and fallback controllers.
 */
public final class FallbackMovementController implements MovementController {
    private static final float VANILLA_INPUT_SCALE = 0.98f;

    @Override
    public MovementMode mode() {
        return MovementMode.FALLBACK;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        float[] shaped = shapeVanillaInput(input, context.inputModifiers());
        return new MovementCommand(shaped[0], shaped[1], context.cameraYaw(), input.jump(), input.sprint());
    }

    /**
     * Applies the vanilla LocalPlayer#modifyInput pipeline to the raw key state and returns
     * {left/strafe, forward}. Positive strafe is left, matching Minecraft's xxa convention.
     */
    static float[] shapeVanillaInput(InputState input, MovementInputModifiers modifiers) {
        float left = input.leftAxis();
        float forward = input.forwardAxis();
        float lengthSq = left * left + forward * forward;
        if (lengthSq <= 1.0e-7f) {
            return new float[]{0.0f, 0.0f};
        }

        // KeyboardInput normalizes the raw move vector.
        float invLength = 1.0f / (float) Math.sqrt(lengthSq);
        left *= invLength;
        forward *= invLength;

        float moveLength = VANILLA_INPUT_SCALE;
        if (modifiers.usingItem()) {
            moveLength *= modifiers.itemUseSpeedMultiplier();
        }
        if (modifiers.movingSlowly()) {
            moveLength *= modifiers.sneakingSpeedFactor();
        }
        moveLength = modifyInputSpeedForSquareMovement(left, forward, moveLength);
        return new float[]{left * moveLength, forward * moveLength};
    }

    private static float modifyInputSpeedForSquareMovement(float dirX, float dirY, float length) {
        if (length <= 0.0f) {
            return 0.0f;
        }
        float absX = Math.abs(dirX);
        float absY = Math.abs(dirY);
        float tan = absY > absX ? absX / absY : absY / absX;
        float distanceToUnitSquare = (float) Math.sqrt(1.0f + tan * tan);
        return Math.min(length * distanceToUnitSquare, 1.0f);
    }
}
