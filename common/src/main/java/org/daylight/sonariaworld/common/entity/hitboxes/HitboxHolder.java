package org.daylight.sonariaworld.common.entity.hitboxes;

import org.daylight.sonariaworld.common.data.coordinatesystems.CoordinateSystemComponent;
import org.daylight.sonariaworld.common.entity.CreaturePose;

import java.util.List;

public interface HitboxHolder {
    List<CoordinateSystemComponent> getHitboxes();
    void init(CoordinateSystemComponent parentSystem);
    void updateForPose(CreaturePose pose);
}
