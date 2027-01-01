package org.daylight.sonariaworld.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.daylight.sonariaworld.client.debug.ClientHitboxDebugState;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.movement.MovementStatsCache;
import org.daylight.sonariaworld.common.network.payload.BodyYawRequestPayload;
import org.daylight.sonariaworld.common.network.payload.ToggleMovementModePayload;
import org.daylight.sonariaworld.common.player.MorphDimensions;

public final class ClientEvents {
    private static int lastBodyYawPlayerId = Integer.MIN_VALUE;
    private static float lastSentBodyYaw = Float.NaN;

    private ClientEvents() {
    }

    public static void onEntitySize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player player) || !player.isAddedToLevel()) {
            return;
        }
        ClientMorphState state = ClientMorphService.get(player);
        if (!state.morphed()) {
            return;
        }
        CreatureDefinitions.get(state.species()).ifPresent(definition ->
            event.setNewSize(MorphDimensions.forMorph(definition, event.getPose()))
        );
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientSessionFlowManager.tick(mc);
        if (mc.level == null || mc.player == null) {
            ClientMovementState.reset();
            lastBodyYawPlayerId = Integer.MIN_VALUE;
            lastSentBodyYaw = Float.NaN;
            if (mc.level == null) {
                ClientMorphManager.clear();
                ClientHitboxDebugState.clear();
                ClientBodyYawService.clear();
                ClientSecondaryPoseService.clear();
                MovementStatsCache.clear();
            }
            return;
        }
        ClientMorphManager.tickClient(mc.level);
        ClientHitboxDebugState.renderAll();

        while (ClientSetup.OPEN_MENU.consumeClick()) {
            ClientSessionFlowManager.requestOpenMenu();
        }

        while (ClientSetup.TOGGLE_MOVEMENT_MODE.consumeClick()) {
            MovementMode mode = ClientMovementState.mode();
            if ((mode == MovementMode.TANK || mode == MovementMode.HYBRID) && mc.getConnection() != null) {
                ClientPacketDistributor.sendToServer(new ToggleMovementModePayload());
            }
        }

        // Front camera is disabled while morphed; if the morph state arrived while already in it, leave it.
        if (mc.options.getCameraType() == CameraType.THIRD_PERSON_FRONT
            && ClientMorphService.get(mc.player).morphed()) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }

        Player player = mc.player;
        float bodyYaw = ClientMovementState.getOrInitBodyYaw(player.getId(), player.getYRot());
        boolean changed = lastBodyYawPlayerId != player.getId()
            || Float.isNaN(lastSentBodyYaw)
            || Math.abs(wrapDegrees(bodyYaw - lastSentBodyYaw)) > 0.25f;
        if (changed && mc.getConnection() != null) {
            lastBodyYawPlayerId = player.getId();
            lastSentBodyYaw = bodyYaw;
            ClientPacketDistributor.sendToServer(new BodyYawRequestPayload(bodyYaw));
        }
    }

    private static float wrapDegrees(float angle) {
        float wrapped = angle % 360.0f;
        if (wrapped >= 180.0f) {
            wrapped -= 360.0f;
        }
        if (wrapped < -180.0f) {
            wrapped += 360.0f;
        }
        return wrapped;
    }
}
