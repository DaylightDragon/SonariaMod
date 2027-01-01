package org.daylight.sonariaworld.common.sync;

import java.util.Objects;

/**
 * Data-agnostic key of one synchronized record. {@code type} is chosen by feature code (for example
 * {@code "player_profile"} or {@code "creature_core"}); {@code id} is usually a {@link
 * org.daylight.sonariaworld.common.player.PlayerId} value or a creature UUID.
 */
public record RecordKey(String type, String id) implements Comparable<RecordKey> {
    private static final int MAX_PART_LENGTH = 256;

    public RecordKey {
        type = normalize(type, "type");
        id = normalize(id, "id");
    }

    private static String normalize(String value, String field) {
        Objects.requireNonNull(value, field);
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("RecordKey " + field + " must not be blank");
        }
        if (trimmed.length() > MAX_PART_LENGTH) {
            throw new IllegalArgumentException(
                "RecordKey " + field + " is too long (" + trimmed.length() + " > " + MAX_PART_LENGTH + ")"
            );
        }
        if (trimmed.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("RecordKey " + field + " must not contain NUL");
        }
        return trimmed;
    }

    @Override
    public int compareTo(RecordKey other) {
        int byType = type.compareTo(other.type);
        return byType != 0 ? byType : id.compareTo(other.id);
    }

    @Override
    public String toString() {
        return type + "/" + id;
    }
}
