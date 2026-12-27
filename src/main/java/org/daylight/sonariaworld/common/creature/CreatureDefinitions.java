package org.daylight.sonariaworld.common.creature;

import com.google.gson.JsonObject;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.core.animation.AnimationAssets;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of playable/spawnable creature species.
 * Intentionally independent from menus, spawn logic, rendering and networking.
 */
public final class CreatureDefinitions {
    private static final Map<String, CreatureDefinition> DEFINITIONS = new LinkedHashMap<>();

    private CreatureDefinitions() {
    }

    public static synchronized void init() {
        if (!DEFINITIONS.isEmpty()) {
            return;
        }
        for (String id : List.of("olatua", "lissiceous")) {
            try {
                JsonObject json = AnimationAssets.readJson("data/sonariaworld/creatures/" + id + ".json");
                DEFINITIONS.put(id, CreatureDefinition.parse(id, json));
            } catch (Exception e) {
                SonariaWorldCommon.LOGGER.error("Failed to load creature definition {}", id, e);
            }
        }
        SonariaWorldCommon.LOGGER.info("Loaded {} creature definitions", DEFINITIONS.size());
    }

    public static Optional<CreatureDefinition> get(String id) {
        init();
        return Optional.ofNullable(DEFINITIONS.get(id));
    }

    public static CreatureDefinition getOrThrow(String id) {
        return get(id).orElseThrow(() -> new IllegalArgumentException("Unknown creature species: " + id));
    }

    public static Collection<CreatureDefinition> all() {
        init();
        return Collections.unmodifiableCollection(DEFINITIONS.values());
    }

    public static Collection<String> ids() {
        init();
        return Collections.unmodifiableSet(DEFINITIONS.keySet());
    }

    public static Collection<String> animationNames(String species) {
        CreatureDefinition definition = DEFINITIONS.get(species);
        if (definition == null) {
            return List.of();
        }
        return definition.animations().keySet();
    }

    public static Collection<String> allAnimationNames() {
        init();
        return DEFINITIONS.values().stream()
            .flatMap(definition -> definition.animations().keySet().stream())
            .distinct()
            .toList();
    }
}
