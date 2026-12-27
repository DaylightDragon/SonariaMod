package org.daylight.sonariaworld.common.movement;

public final class MovementControllers {
    private static final MovementController TANK = new TankMovementController();
    private static final MovementController HYBRID = new HybridMovementController();
    private static final MovementController FALLBACK = new FallbackMovementController();

    private MovementControllers() {
    }

    public static MovementController forMode(MovementMode mode) {
        return switch (mode) {
            case TANK -> TANK;
            case HYBRID -> HYBRID;
            case FALLBACK -> FALLBACK;
            case UNCHANGED -> throw new IllegalArgumentException("UNCHANGED uses vanilla LocalPlayer input directly");
        };
    }
}
