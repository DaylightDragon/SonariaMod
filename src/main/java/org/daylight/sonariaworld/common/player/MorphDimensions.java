package org.daylight.sonariaworld.common.player;

import net.minecraft.world.entity.Pose;
import org.daylight.sonariaworld.common.creature.CreatureDefinition;

public final class MorphDimensions {
    private MorphDimensions() {
    }

    public static net.minecraft.world.entity.EntityDimensions forMorph(CreatureDefinition definition, Pose pose) {
        float width = definition.width();
        float height = definition.height();
        float eye = height * 0.85f;
        return switch (pose) {
            case CROUCHING -> net.minecraft.world.entity.EntityDimensions.scalable(width, height * 0.85f).withEyeHeight(eye * 0.85f);
            case SWIMMING, FALL_FLYING, SPIN_ATTACK -> net.minecraft.world.entity.EntityDimensions.scalable(width, Math.min(width, height * 0.5f)).withEyeHeight(height * 0.35f);
            case SLEEPING -> net.minecraft.world.entity.EntityDimensions.fixed(0.2f, 0.2f);
            default -> net.minecraft.world.entity.EntityDimensions.scalable(width, height).withEyeHeight(eye);
        };
    }

    public static net.minecraft.world.entity.EntityDimensions normalPlayer(Pose pose) {
        return switch (pose) {
            case CROUCHING -> net.minecraft.world.entity.EntityDimensions.scalable(0.6f, 1.5f).withEyeHeight(1.27f);
            case SWIMMING, FALL_FLYING, SPIN_ATTACK -> net.minecraft.world.entity.EntityDimensions.scalable(0.6f, 0.6f).withEyeHeight(0.4f);
            case SLEEPING -> net.minecraft.world.entity.EntityDimensions.fixed(0.2f, 0.2f);
            default -> net.minecraft.world.entity.EntityDimensions.scalable(0.6f, 1.8f).withEyeHeight(1.62f);
        };
    }
}
