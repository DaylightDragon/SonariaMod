package org.daylight.sonariaworld.common.movement;

/**
 * Raw input snapshot, independent from keyboard/GLFW/Minecraft input classes.
 */
public record InputState(
    boolean forward,
    boolean backward,
    boolean left,
    boolean right,
    boolean jump,
    boolean crouch,
    boolean sprint
) {
    public float forwardAxis() {
        return (forward ? 1 : 0) - (backward ? 1 : 0);
    }

    /**
     * Vanilla-local strafe: positive is LEFT (matches Minecraft's xxa convention).
     */
    public float leftAxis() {
        return (left ? 1 : 0) - (right ? 1 : 0);
    }

    public boolean hasMoveInput() {
        return forward || backward || left || right;
    }
}
