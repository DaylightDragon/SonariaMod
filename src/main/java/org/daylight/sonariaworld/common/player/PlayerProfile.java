package org.daylight.sonariaworld.common.player;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * User-editable creature appearance and gameplay parameters.
 * Kept independent from the morph/session/spawn modules on purpose.
 */
public final class PlayerProfile {
    private String species = "olatua";
    private int variant = 0;
    private String skin = "default";
    private final Map<String, Float> stats = new LinkedHashMap<>();

    public String species() {
        return species;
    }

    public void setSpecies(String species) {
        this.species = species;
    }

    public int variant() {
        return variant;
    }

    public void setVariant(int variant) {
        this.variant = variant;
    }

    public String skin() {
        return skin;
    }

    public void setSkin(String skin) {
        this.skin = skin;
    }

    public Map<String, Float> stats() {
        return stats;
    }

    public float stat(String key, float fallback) {
        return stats.getOrDefault(key, fallback);
    }

    public void setStat(String key, float value) {
        stats.put(key, value);
    }
}
