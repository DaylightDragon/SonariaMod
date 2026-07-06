package org.daylight.sonariaworld.common.data;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityDimensions;
import org.daylight.sonariaworld.common.data.coordinatesystems.InterpolatedCoords;
import org.jetbrains.annotations.Nullable;

@Getter
@Setter
@NoArgsConstructor
@Accessors(chain = true)
public abstract class AbstractPlayerState {
    private String playerId;
    private boolean morphed = false;
    private Identifier entityIdentifier = null;
    private int entityVariant = 0;

    private InterpolatedCoords realPlayerCoords = new InterpolatedCoords();
    private EntityDimensions realPlayerDimensions = EntityDimensions.fixed(0.5f, 0.5f); // temp initialization TODO

    private CreatureCharacter character = new CreatureCharacter();
    private MorphVisualsInfo morphVisualsInfo = new MorphVisualsInfo(this);

    @Nullable
    public Identifier getEntityIdentifier() {
        return entityIdentifier;
    }
}
