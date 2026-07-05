package org.daylight.sonariaworld.data;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import org.daylight.sonariaworld.data.coordinatesystems.InterpolatedCoords;

@Getter
@Setter
@Accessors(chain = true)
public class ClientPlayerState extends AbstractPlayerState {
    private LivingEntity morphEntity;
    private MorphVisualsInfo morphVisualsInfo = new MorphVisualsInfo(this);
    private InterpolatedCoords realPlayerCoords = new InterpolatedCoords();
    private EntityDimensions realPlayerDimensions = EntityDimensions.fixed(0.5f, 0.5f); // temp initialization TODO

    public ClientPlayerState() {
        super();
    }
}
