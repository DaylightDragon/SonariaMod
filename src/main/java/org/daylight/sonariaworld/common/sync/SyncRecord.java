package org.daylight.sonariaworld.common.sync;

import java.util.Arrays;
import java.util.Objects;

/**
 * Data-agnostic synchronized record. The payload is an opaque byte array owned by feature code;
 * this layer only understands the envelope: key, causal version, timestamp, content hash,
 * tombstone flag and integrity hash.
 */
public final class SyncRecord {
    private final RecordKey key;
    private final VersionVector version;
    private final long updatedAt;
    private final String contentHash;
    private final byte[] payload;
    private final boolean deleted;

    public SyncRecord(RecordKey key,
                      VersionVector version,
                      long updatedAt,
                      String contentHash,
                      byte[] payload,
                      boolean deleted) {
        this.key = Objects.requireNonNull(key, "key");
        this.version = Objects.requireNonNull(version, "version");
        if (updatedAt < 0L) {
            throw new IllegalArgumentException("updatedAt must not be negative");
        }
        this.updatedAt = updatedAt;
        this.contentHash = Objects.requireNonNull(contentHash, "contentHash");
        if (this.contentHash.isBlank()) {
            throw new IllegalArgumentException("contentHash must not be blank");
        }
        this.payload = Objects.requireNonNull(payload, "payload").clone();
        this.deleted = deleted;
    }

    public static SyncRecord create(RecordKey key,
                                    VersionVector version,
                                    long updatedAt,
                                    byte[] payload,
                                    boolean deleted) {
        Objects.requireNonNull(payload, "payload");
        return new SyncRecord(key, version, updatedAt, Hashes.sha256Hex(payload), payload, deleted);
    }

    public RecordKey key() {
        return key;
    }

    public VersionVector version() {
        return version;
    }

    public long updatedAt() {
        return updatedAt;
    }

    public String contentHash() {
        return contentHash;
    }

    public byte[] payload() {
        return payload.clone();
    }

    public boolean deleted() {
        return deleted;
    }

    public boolean matchesHash() {
        return contentHash.equalsIgnoreCase(Hashes.sha256Hex(payload));
    }

    public RecordSummary summary() {
        return RecordSummary.of(this);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SyncRecord record)) {
            return false;
        }
        return updatedAt == record.updatedAt
            && deleted == record.deleted
            && key.equals(record.key)
            && version.equals(record.version)
            && contentHash.equalsIgnoreCase(record.contentHash)
            && Arrays.equals(payload, record.payload);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(key, version, updatedAt, contentHash.toLowerCase(), deleted);
        return 31 * result + Arrays.hashCode(payload);
    }

    @Override
    public String toString() {
        return "SyncRecord{" + key + ", version=" + version + ", deleted=" + deleted
            + ", hash=" + contentHash + ", bytes=" + payload.length + "}";
    }
}
