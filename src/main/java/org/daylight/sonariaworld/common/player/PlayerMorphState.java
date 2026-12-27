package org.daylight.sonariaworld.common.player;

public final class PlayerMorphState {
    private boolean morphed;
    private String species;
    private int variant;

    public boolean morphed() {
        return morphed;
    }

    public void setMorphed(boolean morphed) {
        this.morphed = morphed;
    }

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
}
