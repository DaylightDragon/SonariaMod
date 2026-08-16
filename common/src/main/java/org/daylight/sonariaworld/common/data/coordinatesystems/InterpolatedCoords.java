package org.daylight.sonariaworld.common.data.coordinatesystems;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;
import net.minecraft.world.level.Level;

@Getter
@Setter
@ToString
@Accessors(chain = true)
public class InterpolatedCoords {
    @Setter(AccessLevel.NONE)
    private InterpolatedDouble x = new InterpolatedDouble();
    @Setter(AccessLevel.NONE)
    private InterpolatedDouble y = new InterpolatedDouble();
    @Setter(AccessLevel.NONE)
    private InterpolatedDouble z = new InterpolatedDouble();

    @Setter(AccessLevel.NONE)
    private InterpolatedFloat yaw = new InterpolatedFloat();
    @Setter(AccessLevel.NONE)
    private InterpolatedFloat pitch = new InterpolatedFloat();
    @Setter(AccessLevel.NONE)
    private InterpolatedFloat roll = new InterpolatedFloat();

    private Level world = null;
}
