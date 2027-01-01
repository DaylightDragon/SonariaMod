package org.daylight.sonariaworld.common.sync;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Durable backing store for one replica. Payloads are opaque bytes; implementations only persist
 * the generic sync envelope and metadata. A local store must always exist even when a shared
 * transport point is used.
 */
public interface SyncStorage extends AutoCloseable {
    ReplicaId replicaId();

    Map<RecordKey, SyncRecord> loadAll() throws IOException;

    Optional<SyncRecord> load(RecordKey key) throws IOException;

    void save(SyncRecord record) throws IOException;

    void remove(RecordKey key) throws IOException;

    /** Allocates a monotonically increasing per-replica counter. */
    long nextSequence();

    /** Persists metadata/queued sequence state. */
    void flush() throws IOException;

    /** Keeps a last-good copy before it is replaced by an incoming record. */
    void backup(SyncRecord record, String reason) throws IOException;

    /** Archives both versions of a pending/resolved conflict for recovery/manual resolution. */
    void saveConflict(SyncRecord local, SyncRecord remote) throws IOException;

    @Override
    void close() throws IOException;
}
