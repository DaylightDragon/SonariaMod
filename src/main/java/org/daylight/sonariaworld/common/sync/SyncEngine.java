package org.daylight.sonariaworld.common.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Data-agnostic symmetric synchronization engine for one replica.
 *
 * <p>Payloads are opaque bytes. Feature code writes records through {@link #recordLocal}, exchanges
 * {@link SyncManifest}s and records, and plugs schema/domain checks via {@link RecordValidator}.
 * Version ordering is causal (version vectors); {@code updatedAt} is metadata only except as a
 * configurable conflict tie-breaker.</p>
 */
public final class SyncEngine implements AutoCloseable {
    public static final int DEFAULT_MAX_PAYLOAD_BYTES = 8 * 1024 * 1024;
    private static final System.Logger LOG = System.getLogger("sonariaworld.sync");

    private final SyncStorage storage;
    private final ReplicaId replicaId;
    private final RecordValidator validator;
    private final ConflictResolver conflictResolver;
    private final boolean rejectEmptyLivePayload;
    private final int maxPayloadBytes;
    private final Map<RecordKey, SyncRecord> records = new TreeMap<>();
    private final Set<RecordKey> dirty = new LinkedHashSet<>();

    private SyncEngine(Builder builder) throws IOException {
        this.storage = builder.storage;
        this.replicaId = storage.replicaId();
        this.validator = builder.validator;
        this.conflictResolver = builder.conflictResolver;
        this.rejectEmptyLivePayload = builder.rejectEmptyLivePayload;
        this.maxPayloadBytes = builder.maxPayloadBytes;
        for (Map.Entry<RecordKey, SyncRecord> entry : storage.loadAll().entrySet()) {
            SyncRecord record = entry.getValue();
            if (!record.key().equals(entry.getKey())) {
                LOG.log(System.Logger.Level.WARNING, "Ignoring storage entry with mismatched key: " + entry.getKey());
                continue;
            }
            if (record.version().isEmpty() || !record.matchesHash()) {
                LOG.log(System.Logger.Level.WARNING, "Ignoring invalid stored sync record: " + record.key());
                continue;
            }
            records.put(record.key(), record);
        }
    }

    public static Builder builder(SyncStorage storage) {
        return new Builder(storage);
    }

    public ReplicaId replicaId() {
        return replicaId;
    }

    public SyncStorage storage() {
        return storage;
    }

    public synchronized Optional<SyncRecord> get(RecordKey key) {
        return Optional.ofNullable(records.get(Objects.requireNonNull(key, "key")));
    }

    public synchronized Map<RecordKey, SyncRecord> allRecords() {
        return new TreeMap<>(records);
    }

    public synchronized SyncManifest manifest() {
        return SyncManifest.of(records.values());
    }

    /** Saves a new local payload version and marks it dirty for the next outgoing diff. */
    public SyncRecord recordLocal(String type, String id, byte[] payload) throws IOException {
        return recordLocal(new RecordKey(type, id), payload);
    }

    public SyncRecord recordLocal(RecordKey key, byte[] payload) throws IOException {
        return recordLocal(key, payload, System.currentTimeMillis());
    }

    public synchronized SyncRecord recordLocal(RecordKey key, byte[] payload, long updatedAt) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(payload, "payload");
        if (payload.length > maxPayloadBytes) {
            throw new IllegalArgumentException("Payload too large: " + payload.length + " > " + maxPayloadBytes);
        }
        if (rejectEmptyLivePayload && payload.length == 0) {
            throw new IllegalArgumentException("Empty live payload is not allowed for " + key);
        }
        SyncRecord current = records.get(key);
        long sequence = storage.nextSequence();
        VersionVector base = current == null ? VersionVector.empty() : current.version();
        VersionVector version = base.withCounter(replicaId, sequence);
        SyncRecord record = SyncRecord.create(key, version, updatedAt, payload, false);
        storage.save(record);
        records.put(key, record);
        dirty.add(key);
        return record;
    }

    /** Creates/advances a tombstone so deletion propagates and stale copies cannot resurrect it. */
    public synchronized SyncRecord deleteLocal(RecordKey key) throws IOException {
        Objects.requireNonNull(key, "key");
        SyncRecord current = records.get(key);
        long sequence = storage.nextSequence();
        VersionVector base = current == null ? VersionVector.empty() : current.version();
        VersionVector version = base.withCounter(replicaId, sequence);
        SyncRecord tombstone = SyncRecord.create(key, version, System.currentTimeMillis(), new byte[0], true);
        storage.save(tombstone);
        records.put(key, tombstone);
        dirty.add(key);
        return tombstone;
    }

    public synchronized Set<RecordKey> dirtyKeys() {
        return Set.copyOf(dirty);
    }

    public synchronized List<SyncRecord> pendingChanges() {
        List<SyncRecord> result = new ArrayList<>(dirty.size());
        for (RecordKey key : dirty) {
            SyncRecord record = records.get(key);
            if (record != null) {
                result.add(record);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Marks a sent local version as acknowledged. If the record changed again while in flight, the
     * key remains dirty for the newer version.
     */
    public synchronized boolean acknowledge(RecordKey key, VersionVector sentVersion) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(sentVersion, "sentVersion");
        SyncRecord current = records.get(key);
        if (current != null && current.version().equals(sentVersion)) {
            return dirty.remove(key);
        }
        return false;
    }

    /**
     * Compares local records with a remote manifest and returns only the records to send and keys
     * to request. No payloads from the remote side are needed for this step.
     */
    public synchronized SyncPlan planSync(SyncManifest remote) {
        Objects.requireNonNull(remote, "remote");
        List<SyncRecord> toSend = new ArrayList<>();
        List<RecordKey> toRequest = new ArrayList<>();
        TreeSet<RecordKey> keys = new TreeSet<>(records.keySet());
        keys.addAll(remote.entries().keySet());
        for (RecordKey key : keys) {
            SyncRecord local = records.get(key);
            RecordSummary summary = remote.get(key);
            if (local == null) {
                if (summary != null && !summary.deleted()) {
                    toRequest.add(key);
                }
                continue;
            }
            if (summary == null) {
                if (!local.deleted()) {
                    toSend.add(local);
                }
                continue;
            }
            VersionVector.Relation relation = local.version().relationTo(summary.version());
            switch (relation) {
                case OLDER -> toRequest.add(key);
                case NEWER -> toSend.add(local);
                case EQUAL -> {
                    if (!local.contentHash().equals(summary.contentHash())
                        || local.deleted() != summary.deleted()) {
                        toSend.add(local);
                        toRequest.add(key);
                    }
                }
                case CONCURRENT -> {
                    toSend.add(local);
                    toRequest.add(key);
                }
            }
        }
        return new SyncPlan(toSend, toRequest);
    }

    /**
     * Validates and applies an incoming remote record. Causal newer versions replace older ones;
     * concurrent versions go through {@link ConflictResolver} with both copies archived first.
     */
    public synchronized ApplyResult applyRemote(SyncRecord incoming) throws IOException {
        Objects.requireNonNull(incoming, "incoming");
        if (!incoming.matchesHash()) {
            return ApplyResult.of(ApplyResult.Status.REJECTED, "content hash mismatch");
        }
        if (incoming.version().isEmpty()) {
            return ApplyResult.of(ApplyResult.Status.REJECTED, "empty version vector");
        }
        if (incoming.payload().length > maxPayloadBytes) {
            return ApplyResult.of(ApplyResult.Status.REJECTED, "payload too large");
        }
        if (!incoming.deleted() && rejectEmptyLivePayload && incoming.payload().length == 0) {
            return ApplyResult.of(ApplyResult.Status.REJECTED, "empty live payload");
        }
        SyncRecord current = records.get(incoming.key());
        ValidationResult validation;
        try {
            validation = validator.validate(incoming, current);
        } catch (RuntimeException e) {
            validation = ValidationResult.rejected("validator error: " + e.getMessage());
        }
        if (validation == null || !validation.valid()) {
            return ApplyResult.of(
                ApplyResult.Status.REJECTED,
                validation == null ? "validator returned null" : validation.reason()
            );
        }
        if (current == null) {
            saveIncoming(incoming);
            return ApplyResult.of(ApplyResult.Status.APPLIED, "new record");
        }
        VersionVector.Relation relation = incoming.version().relationTo(current.version());
        if (relation == VersionVector.Relation.OLDER) {
            return ApplyResult.of(ApplyResult.Status.IGNORED_OLD, "incoming version is older");
        }
        if (relation == VersionVector.Relation.EQUAL) {
            if (current.contentHash().equals(incoming.contentHash()) && current.deleted() == incoming.deleted()) {
                return ApplyResult.of(ApplyResult.Status.UP_TO_DATE, "already up to date");
            }
            storage.saveConflict(current, incoming);
            return ApplyResult.of(
                ApplyResult.Status.CONFLICT_KEPT_LOCAL,
                "same version vector with different content"
            );
        }
        if (relation == VersionVector.Relation.NEWER) {
            storage.backup(current, "replaced");
            saveIncoming(incoming);
            return ApplyResult.of(ApplyResult.Status.APPLIED, "incoming version is newer");
        }

        // Concurrent branches: archive both before any automatic resolution.
        ConflictResolver.Decision decision;
        try {
            decision = conflictResolver.resolve(current, incoming);
        } catch (RuntimeException e) {
            decision = ConflictResolver.Decision.DEFER;
        }
        storage.saveConflict(current, incoming);
        if (decision == ConflictResolver.Decision.ACCEPT_REMOTE) {
            saveIncoming(incoming);
            return ApplyResult.of(
                ApplyResult.Status.CONFLICT_ACCEPTED_REMOTE,
                "concurrent conflict resolved to remote"
            );
        }
        return ApplyResult.of(
            ApplyResult.Status.CONFLICT_KEPT_LOCAL,
            decision == ConflictResolver.Decision.DEFER ? "deferred conflict" : "kept local on conflict"
        );
    }

    public synchronized void flush() throws IOException {
        storage.flush();
    }

    @Override
    public synchronized void close() throws IOException {
        storage.close();
    }

    private void saveIncoming(SyncRecord incoming) throws IOException {
        storage.save(incoming);
        records.put(incoming.key(), incoming);
        dirty.remove(incoming.key());
    }

    public static final class Builder {
        private final SyncStorage storage;
        private RecordValidator validator = RecordValidator.acceptAll();
        private ConflictResolver conflictResolver = ConflictResolver.lastUpdatedWins();
        private boolean rejectEmptyLivePayload = true;
        private int maxPayloadBytes = DEFAULT_MAX_PAYLOAD_BYTES;

        private Builder(SyncStorage storage) {
            this.storage = Objects.requireNonNull(storage, "storage");
        }

        public Builder validator(RecordValidator validator) {
            this.validator = Objects.requireNonNull(validator, "validator");
            return this;
        }

        public Builder conflictResolver(ConflictResolver conflictResolver) {
            this.conflictResolver = Objects.requireNonNull(conflictResolver, "conflictResolver");
            return this;
        }

        public Builder rejectEmptyLivePayload(boolean reject) {
            this.rejectEmptyLivePayload = reject;
            return this;
        }

        public Builder maxPayloadBytes(int maxPayloadBytes) {
            if (maxPayloadBytes <= 0) {
                throw new IllegalArgumentException("maxPayloadBytes must be positive");
            }
            this.maxPayloadBytes = maxPayloadBytes;
            return this;
        }

        public SyncEngine build() throws IOException {
            return new SyncEngine(this);
        }
    }
}
