package org.daylight.sonariaworld.client;

public record ClientMorphState(boolean morphed, String species, int variant) {
    public static final ClientMorphState NONE = new ClientMorphState(false, "", 0);
}
