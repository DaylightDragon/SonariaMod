package org.daylight.sonariaworld.common.entity.hitboxes.species;

import org.daylight.sonariaworld.common.data.coordinatesystems.CoordinateSystemComponent;
import org.daylight.sonariaworld.common.data.coordinatesystems.Hitbox;
import org.daylight.sonariaworld.common.entity.CreaturePose;
import org.daylight.sonariaworld.common.entity.hitboxes.HitboxHolder;

import java.util.ArrayList;
import java.util.List;

public class LissiceousHitboxes implements HitboxHolder {
    private boolean initialized = false;
    private List<CoordinateSystemComponent> hitboxes = new ArrayList<>();
    private Hitbox hb1;
    private Hitbox ahb2;

    @Override
    public List<CoordinateSystemComponent> getHitboxes() {
        return hitboxes;
    }

    public void init(CoordinateSystemComponent parentSystem) {
        if(initialized) return;

        hb1 = new Hitbox(parentSystem, Hitbox.HitboxType.DAMAGE_ABSORPTION);
        hb1.setLocalPosition(0, 0, 0); // here because is static
        hb1.setLocalRotation(0, 0, 0); // here because is static

        ahb2 = new Hitbox(parentSystem, Hitbox.HitboxType.ATTACK);
        ahb2.setLocalPosition(0, 0, 1.2f);
        ahb2.setLocalRotation(0, 0, 0);
        ahb2.setSize(1f, 0.8f, 1f);

        hitboxes.add(hb1);
        hitboxes.add(ahb2);

        updateForPose(CreaturePose.STANDING);

        initialized = true;
    }

    public void updateForPose(CreaturePose pose) {
        switch (pose) {
            case STANDING, WALKING -> {
                hb1.setSize(1, 1, 3);
            }
            case LYING -> {
                hb1.setSize(1, 0.8f, 3);
            }
            case SITTING -> {
                hb1.setSize(1, 0.6f, 3);
            }
            default -> {
                hb1.setSize(1, 1, 3);
            }
        }
    }
}
