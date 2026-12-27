package org.daylight.sonariaworld.common.movement;

public final class TankMovementController implements MovementController {
    @Override
    public MovementMode mode() {
        return MovementMode.TANK;
    }

    @Override
    public MovementCommand evaluate(InputState input, float turnSpeedDegreesPerTick) {
        float forward = input.forwardAxis();
        float turn = input.turnAxis() * turnSpeedDegreesPerTick;
        return new MovementCommand(forward, 0, turn, 0, input.jump(), input.sprint(), false);
    }
}
