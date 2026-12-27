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

    public float strafeAxis() {
        return (right ? 1 : 0) - (left ? 1 : 0);
    }

    public float turnAxis() {
        return (left ? 1 : 0) - (right ? 1 : 0);
    }
}
