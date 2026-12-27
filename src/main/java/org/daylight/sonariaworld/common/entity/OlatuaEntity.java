package org.daylight.sonariaworld.common.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.daylight.sonariaworld.common.ModAnimations;
import org.daylight.sonariaworld.common.creature.CreatureBearer;

/**
 * A normal, AI-driven creature. Uses the same server runtime/hitbox/animation definition as player morphs.
 */
public class OlatuaEntity extends PathfinderMob implements GeoEntity, CreatureBearer {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public OlatuaEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    public String creatureDefinitionId() {
        return "olatua";
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(
            "Main",
            5,
            state -> state.setAndContinue(state.isMoving() ? ModAnimations.WALKING : ModAnimations.IDLE)
        ).triggerableAnim("attack", ModAnimations.ATTACK));
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FloatGoal(this));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10.0F));
        this.goalSelector.addGoal(7, new RandomStrollGoal(this, 0.5D, 80));
        this.goalSelector.addGoal(8, new RandomLookAroundGoal(this));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
