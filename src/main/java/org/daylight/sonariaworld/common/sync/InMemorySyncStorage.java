package org.daylight.sonariaworld.common.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** Volatile storage useful for tests and as a session cache reference. */
public final class InMemorySyncStorage implements SyncStorage {
    public record ConflictCopy(SyncRecord local, SyncRecord remote) {
        public ConflictCopy {
            Objects.requireNonNull(local, "local");
            Objects.requireNonNull(remote, "remote");
        }
    }

    private final ReplicaId replicaId;
    private final Map<RecordKey, SyncRecord> records = new TreeMap<>();
    private final List<SyncRecord> backups = new ArrayList<>();
    private final List<ConflictCopy> conflicts = new ArrayList<>();
    private long lastSequence;

    public InMemorySyncStorage() {
        this(ReplicaId.generate());
    }

    public InMemorySyncStorage(ReplicaId replicaId) {
        this.replicaId = Objects.requireNonNull(replicaId, "replicaId");
    }

    @Override
    public ReplicaId replicaId() {
        return replicaId;
    }

    @Override
    public synchronized Map<RecordKey, SyncRecord> loadAll() {
        return new TreeMap<>(records);
    }

    @Override
    public synchronized Optional<SyncRecord> load(RecordKey key) {
        return Optional.ofNullable(records.get(key));
    }

    @Override
    public synchronized void save(SyncRecord record) {
        Objects.requireNonNull(record, "record");
        records.put(record.key(), record);
    }

    @Override
    public synchronized void remove(RecordKey key) {
        records.remove(Objects.requireNonNull(key, "key"));
    }

    @Override
    public synchronized long nextSequence() {
        if (lastSequence == Long.MAX_VALUE) {
            throw new IllegalStateException("Replica sequence exhausted");
        }
        return ++lastSequence;
    }

    @Override
    public synchronized void flush() {
    }

    @Override
    public synchronized void backup(SyncRecord record, String reason) {
        backups.add(Objects.requireNonNull(record, "record"));
    }

    @Override
    public synchronized void saveConflict(SyncRecord local, SyncRecord remote) {
        conflicts.add(new ConflictCopy(local, remote));
    }

    public synchronized List<SyncRecord> backups() {
        return List.copyOf(backups);
    }

    public synchronized List<ConflictCopy> conflicts() {
        return List.copyOf(conflicts);
    }

    @Override
    public synchronized void close() throws IOException {
        flush();
    }
}
