package org.daylight.sonariaworld.common.creature.instance;

import org.daylight.sonariaworld.common.player.PlayerId;
import org.daylight.sonariaworld.common.sync.RecordKey;
import org.daylight.sonariaworld.common.sync.SyncEngine;
import org.daylight.sonariaworld.common.sync.SyncRecord;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Real creature-instance storage built on the data-agnostic {@link SyncEngine} foundation.
 * Slot order is simply creation time + UUID for now; future slots can build on the same records.
 */
public final class CreatureInstanceStore implements AutoCloseable {
    private final SyncEngine engine;

    public CreatureInstanceStore(SyncEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    public SyncEngine engine() {
        return engine;
    }

    public List<CreatureInstance> listByOwner(PlayerId owner) throws IOException {
        Objects.requireNonNull(owner, "owner");
        List<CreatureInstance> result = new ArrayList<>();
        for (SyncRecord record : engine.allRecords().values()) {
            if (record.deleted() || !CreatureRecordCodec.RECORD_TYPE.equals(record.key().type())) {
                continue;
            }
            try {
                CreatureInstance instance = CreatureRecordCodec.decode(record.payload());
                if (instance.owner().equals(owner)) {
                    result.add(instance);
                }
            } catch (IOException ignored) {
                // Invalid records are ignored here; validator/storage handles remote corruption.
            }
        }
        result.sort(Comparator.comparingLong(CreatureInstance::createdAt)
            .thenComparing(instance -> instance.id().toString()));
        return List.copyOf(result);
    }

    public Optional<CreatureInstance> firstSlot(PlayerId owner) throws IOException {
        List<CreatureInstance> owned = listByOwner(owner);
        return owned.isEmpty() ? Optional.empty() : Optional.of(owned.getFirst());
    }

    public CreatureInstance createLissiceous(PlayerId owner) throws IOException {
        Objects.requireNonNull(owner, "owner");
        if (firstSlot(owner).isPresent()) {
            throw new IllegalStateException("Slot 01 is already occupied");
        }
        CreatureInstance instance = CreatureInstance.createLissiceous(UUID.randomUUID(), owner);
        record(instance);
        engine.flush();
        return instance;
    }

    public Optional<CreatureInstance> deleteFirstSlot(PlayerId owner) throws IOException {
        Optional<CreatureInstance> current = firstSlot(owner);
        if (current.isEmpty()) {
            return Optional.empty();
        }
        engine.deleteLocal(key(current.get().id()));
        engine.flush();
        return current;
    }

    public CreatureInstance saveLocation(CreatureInstance instance, String worldKey, CreatureLocation location) throws IOException {
        Objects.requireNonNull(instance, "instance");
        Objects.requireNonNull(worldKey, "worldKey");
        Objects.requireNonNull(location, "location");
        CreatureInstance updated = instance.withLocation(worldKey, location);
        record(updated);
        engine.flush();
        return updated;
    }

    public Optional<CreatureInstance> get(UUID id) throws IOException {
        RecordKey key = key(Objects.requireNonNull(id, "id"));
        Optional<SyncRecord> record = engine.get(key);
        if (record.isEmpty() || record.get().deleted()) {
            return Optional.empty();
        }
        return Optional.of(CreatureRecordCodec.decode(record.get().payload()));
    }

    private void record(CreatureInstance instance) throws IOException {
        engine.recordLocal(
            key(instance.id()),
            CreatureRecordCodec.encode(instance),
            instance.updatedAt()
        );
    }

    private static RecordKey key(UUID id) {
        return new RecordKey(CreatureRecordCodec.RECORD_TYPE, id.toString());
    }

    @Override
    public void close() throws IOException {
        engine.close();
    }
}

