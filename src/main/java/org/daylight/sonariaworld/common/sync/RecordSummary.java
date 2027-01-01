package org.daylight.sonariaworld.common.sync;

import java.util.Objects;

/** Lightweight manifest entry exchanged before deciding which records need to be transferred. */
public record RecordSummary(VersionVector version, String contentHash, boolean deleted, long updatedAt) {
    public RecordSummary {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(contentHash, "contentHash");
    }

    public static RecordSummary of(SyncRecord record) {
        Objects.requireNonNull(record, "record");
        return new RecordSummary(record.version(), record.contentHash(), record.deleted(), record.updatedAt());
    }
}
