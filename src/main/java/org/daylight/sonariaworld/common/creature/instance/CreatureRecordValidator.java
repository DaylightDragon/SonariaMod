package org.daylight.sonariaworld.common.creature.instance;

import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.sync.RecordValidator;
import org.daylight.sonariaworld.common.sync.SyncRecord;
import org.daylight.sonariaworld.common.sync.ValidationResult;

import java.io.IOException;

/** Domain validation for creature records arriving from another replica. */
public final class CreatureRecordValidator implements RecordValidator {
    @Override
    public ValidationResult validate(SyncRecord incoming, SyncRecord current) {
        if (!CreatureRecordCodec.RECORD_TYPE.equals(incoming.key().type())) {
            return ValidationResult.ok();
        }
        if (incoming.deleted()) {
            return ValidationResult.ok();
        }
        CreatureInstance instance;
        try {
            instance = CreatureRecordCodec.decode(incoming.payload());
        } catch (IOException e) {
            return ValidationResult.rejected(e.getMessage());
        }
        if (!instance.id().toString().equals(incoming.key().id())) {
            return ValidationResult.rejected("creature id does not match record key");
        }
        if (CreatureDefinitions.get(instance.species()).isEmpty()) {
            return ValidationResult.rejected("unknown species: " + instance.species());
        }
        if (instance.owner().value().isBlank()) {
            return ValidationResult.rejected("blank owner");
        }
        if (instance.health() < 0 || instance.health() > instance.maxHealth()
            || instance.stamina() < 0 || instance.stamina() > instance.maxStamina()) {
            return ValidationResult.rejected("vitals out of range");
        }
        if (instance.locations().size() > 64) {
            return ValidationResult.rejected("too many world locations");
        }
        if (current != null) {
            try {
                CreatureInstance existing = CreatureRecordCodec.decode(current.payload());
                if (!existing.id().equals(instance.id())) {
                    return ValidationResult.rejected("creature id changed");
                }
                if (!existing.owner().equals(instance.owner())) {
                    return ValidationResult.rejected("creature owner changed");
                }
            } catch (IOException ignored) {
                // Current copy is invalid/corrupt; incoming validated copy may replace it.
            }
        }
        return ValidationResult.ok();
    }
}
