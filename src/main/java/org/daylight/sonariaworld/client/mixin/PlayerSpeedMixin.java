package org.daylight.sonariaworld.client.mixin;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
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
 *
 * <p>Creature walk_speed and run_speed are independent values: when sprinting, the vanilla
 * {@code minecraft:sprinting} +30% attribute modifier is removed from the multiplier before
 * applying runSpeed, so runSpeed is used as configured (other modifiers such as potions or
 * slowness still scale it normally).</p>
 */
@Mixin(Player.class)
public abstract class PlayerSpeedMixin {
    private static final Identifier SPRINTING_MODIFIER_ID = Identifier.withDefaultNamespace("sprinting");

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
        double multiplier = attribute.getValue() / baseValue;
        boolean sprinting = player.isSprinting();
        if (sprinting) {
            AttributeModifier sprintModifier = attribute.getModifier(SPRINTING_MODIFIER_ID);
            if (sprintModifier != null && sprintModifier.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL) {
                double divisor = 1.0 + sprintModifier.amount();
                if (divisor > 1.0e-6) {
                    multiplier /= divisor;
                }
            }
        }
        float targetSpeed = sprinting ? stats.runSpeed() : stats.walkSpeed();
        cir.setReturnValue((float) (targetSpeed * multiplier));
    }
}
