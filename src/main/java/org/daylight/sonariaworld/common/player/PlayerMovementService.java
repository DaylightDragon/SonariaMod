package org.daylight.sonariaworld.common.player;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.common.creature.CreatureDefinition;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.movement.CreatureMovementStats;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.movement.MovementStatsCache;
import org.daylight.sonariaworld.common.network.payload.MovementModePayload;
import org.daylight.sonariaworld.common.network.payload.MovementStatsPayload;

/**
 * Resolves a player's effective creature movement stats (species data + profile overrides),
 * registers them for the Player#getSpeed speed scaling while morphed outside of UNCHANGED debug
 * mode, and syncs the stats to the owning client.
 */
public final class PlayerMovementService {
    private PlayerMovementService() {
    }

    public static CreatureMovementStats statsFor(Player player) {
        String species = PlayerMorphService.getSpecies(player);
        if (species == null) {
            return CreatureMovementStats.DEFAULT;
        }
        CreatureDefinition definition = CreatureDefinitions.get(species).orElse(null);
        float baseWalk = definition != null
            ? definition.walkSpeed()
            : CreatureMovementStats.DEFAULT_WALK_SPEED;
        float baseRun = definition != null
            ? definition.runSpeed()
            : CreatureMovementStats.DEFAULT_RUN_SPEED;
        float baseTurn = definition != null
            ? definition.turnSpeed()
            : CreatureMovementStats.DEFAULT_TURN_SPEED_DEGREES_PER_TICK;

        PlayerProfile profile = PlayerProfileService.get(player);
        float walk = profile.stat("walk_speed", baseWalk);
        float run = profile.stat("run_speed", baseRun);
        if (profile.stats().containsKey("speed")) {
            // Legacy single-speed profile override: sets walk and derives run at the vanilla-like ratio.
            float legacy = profile.stat("speed", baseWalk);
            if (!profile.stats().containsKey("walk_speed")) {
                walk = legacy;
            }
            if (!profile.stats().containsKey("run_speed")) {
                run = legacy * CreatureMovementStats.DEFAULT_RUN_SPEED_MULTIPLIER;
            }
        }
        float turn = profile.stat("turn_speed", baseTurn);
        return new CreatureMovementStats(walk, run, turn);
    }

    public static void apply(ServerPlayer player) {
        CreatureMovementStats stats = statsFor(player);
        MovementMode mode = PlayerMorphService.movementMode(player);
        boolean active = PlayerMorphService.isMorphed(player) && mode != MovementMode.UNCHANGED;

        if (active) {
            MovementStatsCache.set(player.getId(), stats);
        } else {
            MovementStatsCache.remove(player.getId());
        }

        // Creatures can step up a full block; restore the vanilla player step height when unmorphed.
        AttributeInstance stepHeight = player.getAttribute(Attributes.STEP_HEIGHT);
        if (stepHeight != null) {
            double target = PlayerMorphService.isMorphed(player)
                ? CreatureMovementStats.CREATURE_STEP_HEIGHT
                : Attributes.STEP_HEIGHT.value().getDefaultValue();
            if (Math.abs(stepHeight.getBaseValue() - target) > 1.0e-6) {
                stepHeight.setBaseValue(target);
            }
        }

        // Keep the client's movement mode authoritative on login / respawn / morph as well, so a fresh client
        // always starts in the server-side default (UNCHANGED) instead of a stale local mode.
        PacketDistributor.sendToPlayer(player, new MovementModePayload(mode));
        PacketDistributor.sendToPlayer(
            player,
            new MovementStatsPayload(
                player.getId(),
                active,
                stats.walkSpeed(),
                stats.runSpeed(),
                stats.turnSpeedDegreesPerTick()
            )
        );
    }

    public static void clear(ServerPlayer player) {
        MovementStatsCache.remove(player.getId());
    }
}
