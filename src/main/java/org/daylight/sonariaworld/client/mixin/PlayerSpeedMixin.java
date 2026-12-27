package org.daylight.sonariaworld.client.mixin;

import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.movement.CreatureMovementStats;
import org.daylight.sonariaworld.common.movement.MovementStatsCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies creature movement speed inside Player#getSpeed so walking physics uses it, while the
 * vanilla MOVEMENT_SPEED attribute (and therefore the FOV speed modifier) stays untouched.
 * Sprint/potion/slowness modifiers on the attribute still scale relative to the creature speed.
 */
@Mixin(Player.class)
public abstract class PlayerSpeedMixin {
    @Inject(method = "getSpeed", at = @At("HEAD"), cancellable = true)
    private void sonaria$applyCreatureSpeed(CallbackInfoReturnable<Float> cir) {
        Player player = (Player) (Object) this;
        CreatureMovementStats stats = MovementStatsCache.get(player.getId());
        if (stats == null) {
            return;
        }
        AttributeInstance attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) {
            return;
        }
        double baseValue = attribute.getBaseValue();
        if (baseValue <= 1.0e-6) {
            return;
        }
        float scaled = (float) (attribute.getValue() * (stats.movementSpeed() / baseValue));
        cir.setReturnValue(scaled);
    }
}
