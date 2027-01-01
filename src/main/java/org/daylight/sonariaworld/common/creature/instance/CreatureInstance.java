package org.daylight.sonariaworld.common.creature.instance;

import org.daylight.sonariaworld.common.player.PlayerId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Data-agnostic prototype of one creature instance ("сторка"). The payload is serialized by
 * {@link CreatureRecordCodec} and stored as a real sync record; future features can extend the
 * appearance/vitals/progression fields without touching the sync or menu transport layers.
 */
public record CreatureInstance(
    UUID id,
    String species,
    PlayerId owner,
    long createdAt,
    long updatedAt,
    String skin,
    int palette,
    int health,
    int maxHealth,
    int stamina,
    int maxStamina,
    Map<String, CreatureLocation> locations
) {
    public CreatureInstance {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(species, "species");
        Objects.requireNonNull(owner, "owner");
        if (species.isBlank()) {
            throw new IllegalArgumentException("species must not be blank");
        }
        if (createdAt < 0L || updatedAt < 0L) {
            throw new IllegalArgumentException("timestamps must not be negative");
        }
        skin = skin == null || skin.isBlank() ? "default" : skin;
        if (palette < 0) {
            throw new IllegalArgumentException("palette must not be negative");
        }
        if (maxHealth <= 0 || maxStamina <= 0) {
            throw new IllegalArgumentException("max vitals must be positive");
        }
        if (health < 0 || health > maxHealth || stamina < 0 || stamina > maxStamina) {
            throw new IllegalArgumentException("vitals out of range");
        }
        locations = Collections.unmodifiableMap(new LinkedHashMap<>(
            locations == null ? Map.of() : locations
        ));
    }

    public static CreatureInstance createLissiceous(UUID id, PlayerId owner) {
        long now = System.currentTimeMillis();
        return new CreatureInstance(
            id, "lissiceous", owner, now, now,
            "default", 0,
            68, 100, 44, 60,
            Map.of()
        );
    }

    public CreatureLocation location(String worldKey) {
        return locations.get(worldKey);
    }

    public CreatureInstance withLocation(String worldKey, CreatureLocation location) {
        Objects.requireNonNull(worldKey, "worldKey");
        Objects.requireNonNull(location, "location");
        Map<String, CreatureLocation> updated = new LinkedHashMap<>(locations);
        updated.put(worldKey, location);
        return new CreatureInstance(
            id, species, owner, createdAt, System.currentTimeMillis(),
            skin, palette, health, maxHealth, stamina, maxStamina, updated
        );
    }
}

