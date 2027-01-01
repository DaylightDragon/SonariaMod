package org.daylight.sonariaworld.common.creature.instance;

import java.util.Objects;

/** Last known location of a creature instance inside one world/dimension namespace. */
public record CreatureLocation(String worldKey, double x, double y, double z, float yaw, float pitch) {
    public CreatureLocation {
        Objects.requireNonNull(worldKey, "worldKey");
        if (worldKey.isBlank()) {
            throw new IllegalArgumentException("worldKey must not be blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Location coordinates must be finite");
        }
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("Location rotation must be finite");
        }
    }

    public boolean isValid() {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
            && Float.isFinite(yaw) && Float.isFinite(pitch);
    }
}
