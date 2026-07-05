package org.daylight.sonariaworld.data.coordinatesystems;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

@Getter
@Setter
@Accessors(chain = true)
public class InterpolatedCoords {
    @Setter(AccessLevel.NONE)
    private InterpolatedDouble x;
    @Setter(AccessLevel.NONE)
    private InterpolatedDouble y;
    @Setter(AccessLevel.NONE)
    private InterpolatedDouble z;

    @Setter(AccessLevel.NONE)
    private InterpolatedFloat yaw;
    @Setter(AccessLevel.NONE)
    private InterpolatedFloat pitch;
    @Setter(AccessLevel.NONE)
    private InterpolatedFloat roll;

    private Level world;
}
