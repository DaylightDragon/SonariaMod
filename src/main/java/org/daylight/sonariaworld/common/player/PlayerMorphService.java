package org.daylight.sonariaworld.common.player;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.creature.CreatureRuntimeManager;
import org.daylight.sonariaworld.common.network.payload.BodyYawSyncPayload;
import org.daylight.sonariaworld.common.network.payload.MorphSyncPayload;
import org.daylight.sonariaworld.common.network.payload.MovementModePayload;
import org.daylight.sonariaworld.common.network.payload.TriggerAnimationPayload;
import org.daylight.sonariaworld.common.movement.MovementMode;

import java.util.HashMap;
import java.util.Map;

/**
 * Server-side morph state. Client-side mirror lives in client.ClientMorphService.
 */
public final class PlayerMorphService {
    private static final Map<PlayerId, PlayerMorphState> STATES = new HashMap<>();
    private static final Map<PlayerId, MovementMode> MOVEMENT_MODES = new HashMap<>();
    private static final Map<PlayerId, Float> BODY_YAW = new HashMap<>();

    private PlayerMorphService() {
    }

    public static PlayerMorphState get(Player player) {
        return STATES.computeIfAbsent(PlayerId.of(player), id -> new PlayerMorphState());
    }

    public static String getSpecies(Player player) {
        PlayerMorphState state = STATES.get(PlayerId.of(player));
        return state != null && state.morphed() ? state.species() : null;
    }

    public static boolean isMorphed(Player player) {
        return getSpecies(player) != null;
    }

    public static MovementMode movementMode(Player player) {
        return MOVEMENT_MODES.getOrDefault(PlayerId.of(player), MovementMode.DEFAULT);
    }

    public static float getBodyYaw(Player player) {
        return BODY_YAW.getOrDefault(PlayerId.of(player), player.getYRot());
    }

    public static void setBodyYaw(Player player, float bodyYaw) {
        BODY_YAW.put(PlayerId.of(player), bodyYaw);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new BodyYawSyncPayload(player.getId(), bodyYaw));
    }

    public static boolean setMorph(ServerPlayer player, String species, int variant) {
        if (CreatureDefinitions.get(species).isEmpty()) {
            return false;
        }
        PlayerProfile profile = PlayerProfileService.get(player);
        profile.setSpecies(species);
        profile.setVariant(variant);

        PlayerMorphState state = get(player);
        state.setMorphed(true);
        state.setSpecies(species);
        state.setVariant(variant);

        player.refreshDimensions();
        sync(player);
        PlayerMovementService.apply(player);
        return true;
    }

    public static void unmorph(ServerPlayer player) {
        PlayerMorphState state = get(player);
        state.setMorphed(false);
        state.setSpecies(null);
        state.setVariant(0);
        CreatureRuntimeManager.remove(player.getId());
        player.refreshDimensions();
        sync(player);
        PlayerMovementService.apply(player);
    }

    public static void sync(ServerPlayer player) {
        PlayerMorphState state = get(player);
        MorphSyncPayload payload = new MorphSyncPayload(
            player.getId(),
            state.morphed() ? state.species() : "",
            state.variant(),
            state.morphed()
        );
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, payload);
    }

    public static void syncTo(ServerPlayer player) {
        sync(player);
    }

    public static void triggerAttackAnimation(Player player, String animation) {
        if (animation == null) {
            return;
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new TriggerAnimationPayload(player.getId(), animation));
    }

    public static void setMovementMode(ServerPlayer player, MovementMode mode) {
        MOVEMENT_MODES.put(PlayerId.of(player), mode);
        PacketDistributor.sendToPlayer(player, new MovementModePayload(mode));
        PlayerMovementService.apply(player);
    }

    public static void clear() {
        STATES.clear();
        MOVEMENT_MODES.clear();
        BODY_YAW.clear();
    }

    public static void clearPlayer(ServerPlayer player) {
        PlayerId id = PlayerId.of(player);
        STATES.remove(id);
        MOVEMENT_MODES.remove(id);
        BODY_YAW.remove(id);
    }
}
