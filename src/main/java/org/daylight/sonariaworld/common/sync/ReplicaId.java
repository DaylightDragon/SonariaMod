package org.daylight.sonariaworld.common.sync;

import java.util.Objects;
import java.util.UUID;

/**
 * Stable identity of one syncable storage replica (a client store, a server/world store, or an
 * optional shared storage point). Generated once per storage instance with a random UUID v4 and
 * persisted in the store metadata; never derived from player names, paths or machine ids.
 */
public record ReplicaId(UUID value) implements Comparable<ReplicaId> {
    public ReplicaId {
        Objects.requireNonNull(value, "value");
    }

    public static ReplicaId generate() {
        return new ReplicaId(UUID.randomUUID());
    }

    public static ReplicaId parse(String raw) {
        Objects.requireNonNull(raw, "raw");
        return new ReplicaId(UUID.fromString(raw));
    }

    @Override
    public String toString() {
        return value.toString();
    }

    @Override
    public int compareTo(ReplicaId other) {
        return value.compareTo(other.value);
    }
}
