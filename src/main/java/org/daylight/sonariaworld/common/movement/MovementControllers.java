package org.daylight.sonariaworld.common.movement;

public final class MovementControllers {
    private static final MovementController VANILLA_LIKE = new VanillaLikeMovementController();
    private static final MovementController TANK = new TankMovementController();

    private MovementControllers() {
    }

    public static MovementController forMode(MovementMode mode) {
        return mode == MovementMode.TANK ? TANK : VANILLA_LIKE;
    }
}
