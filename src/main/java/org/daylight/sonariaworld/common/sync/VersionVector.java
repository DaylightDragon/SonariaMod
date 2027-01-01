package org.daylight.sonariaworld.common.sync;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Causal version of a single record: a compact map of {@code replica -> last counter written by
 * that replica}. It is not a history and not a git branch list; each replica only replaces its own
 * entry when it edits the record.
 */
public final class VersionVector {
    public enum Relation {
        EQUAL,
        NEWER,
        OLDER,
        CONCURRENT
    }

    private static final VersionVector EMPTY = new VersionVector(new TreeMap<>());

    private final SortedMap<ReplicaId, Long> entries;

    private VersionVector(SortedMap<ReplicaId, Long> entries) {
        this.entries = Collections.unmodifiableSortedMap(entries);
    }

    public static VersionVector empty() {
        return EMPTY;
    }

    public static VersionVector of(Map<ReplicaId, Long> source) {
        Objects.requireNonNull(source, "source");
        TreeMap<ReplicaId, Long> sorted = new TreeMap<>();
        for (Map.Entry<ReplicaId, Long> entry : source.entrySet()) {
            ReplicaId replicaId = Objects.requireNonNull(entry.getKey(), "replicaId");
            Long counter = Objects.requireNonNull(entry.getValue(), "counter");
            if (counter <= 0L) {
                throw new IllegalArgumentException("Version counters must be positive: " + replicaId + "=" + counter);
            }
            sorted.put(replicaId, counter);
        }
        return sorted.isEmpty() ? EMPTY : new VersionVector(sorted);
    }

    public long get(ReplicaId replicaId) {
        return entries.getOrDefault(replicaId, 0L);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /** Sorted immutable view; order is stable for hashing/storage. */
    public SortedMap<ReplicaId, Long> entries() {
        return entries;
    }

    /**
     * Sets this replica's own counter. It must advance relative to the current entry so a record
     * can never accidentally move backwards in its causal history.
     */
    public VersionVector withCounter(ReplicaId writer, long counter) {
        Objects.requireNonNull(writer, "writer");
        long current = get(writer);
        if (counter <= current) {
            throw new IllegalArgumentException(
                "Counter for " + writer + " must advance: " + counter + " <= " + current
            );
        }
        TreeMap<ReplicaId, Long> copy = new TreeMap<>(entries);
        copy.put(writer, counter);
        return new VersionVector(copy);
    }

    /** Version-only max join for callers that merge payloads themselves. Does not merge data. */
    public VersionVector joinMax(VersionVector other) {
        Objects.requireNonNull(other, "other");
        TreeMap<ReplicaId, Long> copy = new TreeMap<>(entries);
        for (Map.Entry<ReplicaId, Long> entry : other.entries.entrySet()) {
            copy.merge(entry.getKey(), entry.getValue(), Math::max);
        }
        return new VersionVector(copy);
    }

    /** Relation of {@code this} relative to {@code other}. */
    public Relation relationTo(VersionVector other) {
        Objects.requireNonNull(other, "other");
        boolean thisGreater = false;
        boolean otherGreater = false;
        for (ReplicaId replicaId : entries.keySet()) {
            long mine = entries.get(replicaId);
            long theirs = other.get(replicaId);
            if (mine > theirs) {
                thisGreater = true;
            } else if (theirs > mine) {
                otherGreater = true;
            }
        }
        for (ReplicaId replicaId : other.entries.keySet()) {
            if (entries.containsKey(replicaId)) {
                continue;
            }
            if (other.entries.get(replicaId) > 0L) {
                otherGreater = true;
            }
        }
        if (thisGreater && otherGreater) {
            return Relation.CONCURRENT;
        }
        if (thisGreater) {
            return Relation.NEWER;
        }
        if (otherGreater) {
            return Relation.OLDER;
        }
        return Relation.EQUAL;
    }

    public boolean isStrictlyNewerThan(VersionVector other) {
        return relationTo(other) == Relation.NEWER;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof VersionVector vector && entries.equals(vector.entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }

    @Override
    public String toString() {
        return entries.toString();
    }
}
