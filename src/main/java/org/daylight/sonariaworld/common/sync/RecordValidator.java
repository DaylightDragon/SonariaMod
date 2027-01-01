package org.daylight.sonariaworld.common.sync;

/**
 * Optional feature-specific validation of incoming records. The sync engine already verifies
 * envelope integrity, hash and size limits; use this hook to parse the opaque payload and apply
 * schema/domain invariants (and reject suspicious empty resets).
 */
@FunctionalInterface
public interface RecordValidator {
    /**
     * @param incoming validated incoming record (never null)
     * @param current  current local record for the same key, or {@code null} if absent
     */
    ValidationResult validate(SyncRecord incoming, SyncRecord current);

    static RecordValidator acceptAll() {
        return (incoming, current) -> ValidationResult.ok();
    }
}
