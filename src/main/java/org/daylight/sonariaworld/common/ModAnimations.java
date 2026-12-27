package org.daylight.sonariaworld.common;

import com.geckolib.animation.RawAnimation;

public final class ModAnimations {
    public static final RawAnimation IDLE = RawAnimation.begin().thenLoop("misc.idle");
    public static final RawAnimation WALKING = RawAnimation.begin().thenLoop("move.walk");
    public static final RawAnimation ATTACK = RawAnimation.begin().thenPlay("attack.bite");

    private ModAnimations() {
    }
}
