package org.daylight.sonariaworld.common.creature;

import org.daylight.sonariaworld.common.core.hitbox.HitboxDefinition;
import org.daylight.sonariaworld.common.core.math.Obb;

public record WorldHitbox(HitboxDefinition definition, Obb obb, boolean active) {
}
