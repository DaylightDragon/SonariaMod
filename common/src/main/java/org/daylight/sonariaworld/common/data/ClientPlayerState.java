package org.daylight.sonariaworld.common.data;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import org.daylight.sonariaworld.common.data.coordinatesystems.InterpolatedCoords;

@Getter
@Setter
@Accessors(chain = true)
public class ClientPlayerState extends AbstractPlayerState {
    private LivingEntity morphEntity;

    public ClientPlayerState() {
        super();
    }
}
