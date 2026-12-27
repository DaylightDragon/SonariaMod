package org.daylight.sonariaworld.common.movement;

/**
 * Default creature movement: behaves like vanilla player movement (camera-relative WASD,
 * body faces the look direction, vanilla input scaling/sneak/item-use/square-movement rules)
 * while the actual ground speed comes from the creature's synced movement stats via the
 * player's MOVEMENT_SPEED attribute.
 *
 * This controller is the extension point for future creature-specific movement features
 * (inertia, turn penalties, surface modifiers, stamina, etc.); those should read from
 * MovementContext#stats and stay independent from rendering and Minecraft client classes.
 */
public final class CreatureMovementController implements MovementController {
    private static final float VANILLA_INPUT_SCALE = 0.98f;

    @Override
    public MovementMode mode() {
        return MovementMode.CREATURE;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        float[] shaped = shapeVanillaInput(input, context.inputModifiers());
        return new MovementCommand(shaped[0], shaped[1], context.cameraYaw(), input.jump(), input.sprint());
    }

    /**
     * Applies the vanilla LocalPlayer#modifyInput pipeline to the raw key state and returns
     * {left/strafe, forward}, both in the range where vanilla interprets positive strafe as left.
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
