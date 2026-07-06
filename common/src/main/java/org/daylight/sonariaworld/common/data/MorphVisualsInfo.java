package org.daylight.sonariaworld.common.data;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import org.daylight.sonariaworld.common.data.coordinatesystems.CoordinateSystemComponent;
import org.daylight.sonariaworld.common.data.coordinatesystems.InterpolatedCoords;
import org.daylight.sonariaworld.common.data.coordinatesystems.InterpolatedFloat;
import org.daylight.sonariaworld.common.entity.hitboxes.HitboxHolder;

import java.util.List;
import java.util.Optional;

@Getter
@Setter
@Accessors(chain = true)
@ToString
public class MorphVisualsInfo extends CoordinateSystemComponent {
    @Setter(AccessLevel.NONE)
    private AbstractPlayerState state;

    private InterpolatedCoords morphPosition = new InterpolatedCoords();

    @Setter(AccessLevel.NONE)
    private InterpolatedFloat morphHeadYaw = new InterpolatedFloat();
    @Setter(AccessLevel.NONE)
    private InterpolatedFloat morphHeadPitch = new InterpolatedFloat();

    private HitboxHolder hitboxHolder = null;

    public MorphVisualsInfo(AbstractPlayerState state) {
        this.state = state;

        morphPosition.getX().copyFrom(state.getRealPlayerCoords().getX());
        morphPosition.getY().copyFrom(state.getRealPlayerCoords().getY());
        morphPosition.getZ().copyFrom(state.getRealPlayerCoords().getZ());

        morphPosition.getYaw().copyFrom(state.getRealPlayerCoords().getYaw());
        morphPosition.getPitch().setAll(0f);
        morphPosition.getRoll().setAll(0f);

        morphHeadYaw.copyFrom(state.getRealPlayerCoords().getPitch());

        updateGlobal();
    }

    @Override
    protected List<CoordinateSystemComponent> getChildren() {
        if(hitboxHolder == null) return List.of();
        return hitboxHolder.getHitboxes();
    }

    @Override
    public Optional<CoordinateSystemComponent> getParentCoordinateSystem() {
        return Optional.empty();
    }

    public Optional<HitboxHolder> getHitboxHolder() {
        return Optional.ofNullable(hitboxHolder);
    }

    /**
     * Updates localTransform based on coords and degree rotations
     */
    @Override
    public void updateGlobal() {
        Minecraft minecraft = Minecraft.getInstance();

//        morphPosition.getX().copyFrom(state.getRealPlayerCoords().getX());
//        morphPosition.getY().copyFrom(state.getRealPlayerCoords().getY());
//        morphPosition.getZ().copyFrom(state.getRealPlayerCoords().getZ());

        float partialTick = minecraft
                .getDeltaTracker()
                .getGameTimeDeltaPartialTick(false);

        localTransform.position().set(
                morphPosition.getX().getInterpolated(partialTick),
                morphPosition.getY().getInterpolated(partialTick) + state.getRealPlayerDimensions().height() / 2,
                morphPosition.getZ().getInterpolated(partialTick)
        );

        localTransform.rotation()
                .identity()
                .rotateY((float)Math.toRadians(-morphPosition.getYaw().getInterpolatedRotation(partialTick)))
                .rotateX((float)Math.toRadians(morphPosition.getPitch().getInterpolatedRotation(partialTick)))
                .rotateZ((float)Math.toRadians(morphPosition.getRoll().getInterpolatedRotation(partialTick)));

        super.updateGlobal();
    }

    public void updateHitboxes() {
        for(CoordinateSystemComponent child : getChildren()) {
            child.setDirty(true);
            child.updateGlobal();
        }
    }

    @Override
    public Level getWorld() {
        if(getParentCoordinateSystem().isPresent()) return getParentCoordinateSystem().get().getWorld();
        return state.getRealPlayerCoords().getWorld();
    }

    @Override
    public CoordinateSystemComponent getRoot() {
        if(getParentCoordinateSystem().isPresent()) return getParentCoordinateSystem().get().getRoot();
        return null;
    }
}
