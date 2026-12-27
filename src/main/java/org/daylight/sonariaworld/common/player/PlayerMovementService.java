package org.daylight.sonariaworld.common.player;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.creature.CreatureDefinition;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.movement.CreatureMovementStats;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.network.payload.MovementStatsPayload;

/**
 * Resolves a player's effective creature movement stats (species data + profile overrides),
 * applies the movement speed attribute while morphed outside of UNCHANGED debug mode, and syncs
 * the stats to the owning client.
 */
public final class PlayerMovementService {
    private static final Identifier SPEED_MODIFIER_ID = Identifier.fromNamespaceAndPath(
        SonariaWorldCommon.MOD_ID, "creature_movement_speed"
    );

    private PlayerMovementService() {
    }

    public static CreatureMovementStats statsFor(Player player) {
        String species = PlayerMorphService.getSpecies(player);
        if (species == null) {
            return CreatureMovementStats.DEFAULT;
        }
        CreatureDefinition definition = CreatureDefinitions.get(species).orElse(null);
        float baseSpeed = definition != null
            ? definition.movementSpeed()
            : CreatureMovementStats.DEFAULT_MOVEMENT_SPEED;
        float baseTurn = definition != null
            ? definition.turnSpeed()
            : CreatureMovementStats.DEFAULT_TURN_SPEED_DEGREES_PER_TICK;

        PlayerProfile profile = PlayerProfileService.get(player);
        float speed = profile.stat("speed", baseSpeed);
        float turn = profile.stat("turn_speed", baseTurn);
        return new CreatureMovementStats(speed, turn);
    }

    public static void apply(ServerPlayer player) {
        CreatureMovementStats stats = statsFor(player);
        boolean useCreatureSpeed = PlayerMorphService.isMorphed(player)
            && PlayerMorphService.movementMode(player) != MovementMode.UNCHANGED;

        AttributeInstance attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute != null) {
            if (useCreatureSpeed) {
                double amount = stats.movementSpeed() - attribute.getBaseValue();
                attribute.addOrUpdateTransientModifier(new AttributeModifier(
                    SPEED_MODIFIER_ID,
                    amount,
                    AttributeModifier.Operation.ADD_VALUE
                ));
            } else {
                attribute.removeModifier(SPEED_MODIFIER_ID);
            }
        }

        PacketDistributor.sendToPlayer(player, new MovementStatsPayload(stats.movementSpeed(), stats.turnSpeedDegreesPerTick()));
    }

    public static void clear(ServerPlayer player) {
        AttributeInstance attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute != null) {
            attribute.removeModifier(SPEED_MODIFIER_ID);
        }
    }
}
