package org.daylight.sonariaworld.common.movement;

public final class MovementControllers {
    private static final MovementController CREATURE = new CreatureMovementController();
    private static final MovementController TANK = new TankMovementController();

    private MovementControllers() {
    }

    public static MovementController forMode(MovementMode mode) {
        return switch (mode) {
            case CREATURE -> CREATURE;
            case TANK -> TANK;
            case UNCHANGED -> throw new IllegalArgumentException("UNCHANGED uses vanilla LocalPlayer input directly");
        };
    }
}
