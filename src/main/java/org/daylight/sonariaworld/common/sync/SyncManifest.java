package org.daylight.sonariaworld.common.sync;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** Metadata snapshot of a replica used for handshake/diff planning without sending payloads. */
public final class SyncManifest {
    private static final SyncManifest EMPTY = new SyncManifest(new TreeMap<>());

    private final NavigableMap<RecordKey, RecordSummary> entries;

    private SyncManifest(NavigableMap<RecordKey, RecordSummary> entries) {
        this.entries = Collections.unmodifiableNavigableMap(entries);
    }

    public static SyncManifest empty() {
        return EMPTY;
    }

    public static SyncManifest of(Collection<SyncRecord> records) {
        Objects.requireNonNull(records, "records");
        TreeMap<RecordKey, RecordSummary> map = new TreeMap<>();
        for (SyncRecord record : records) {
            Objects.requireNonNull(record, "record");
            map.put(record.key(), record.summary());
        }
        return map.isEmpty() ? EMPTY : new SyncManifest(map);
    }

    public static SyncManifest from(Map<RecordKey, RecordSummary> source) {
        Objects.requireNonNull(source, "source");
        TreeMap<RecordKey, RecordSummary> map = new TreeMap<>();
        for (Map.Entry<RecordKey, RecordSummary> entry : source.entrySet()) {
            map.put(Objects.requireNonNull(entry.getKey(), "key"), Objects.requireNonNull(entry.getValue(), "summary"));
        }
        return map.isEmpty() ? EMPTY : new SyncManifest(map);
    }

    /** Nullable entry lookup. */
    public RecordSummary get(RecordKey key) {
        return entries.get(key);
    }

    public Optional<RecordSummary> find(RecordKey key) {
        return Optional.ofNullable(entries.get(key));
    }

    public NavigableMap<RecordKey, RecordSummary> entries() {
        return entries;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }
}
