package org.daylight.sonariaworld.neoforge.network;

import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.daylight.sonariaworld.client.ClientBodyYawService;
import org.daylight.sonariaworld.client.ClientMorphManager;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.daylight.sonariaworld.client.ClientMovementState;
import org.daylight.sonariaworld.client.ClientSecondaryPoseService;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.client.debug.ClientHitboxDebugState;
import org.daylight.sonariaworld.common.creature.CreatureRuntime;
import org.daylight.sonariaworld.common.creature.CreatureRuntimeManager;
import org.daylight.sonariaworld.common.network.payload.AttackRequestPayload;
import org.daylight.sonariaworld.common.network.payload.BodyYawRequestPayload;
import org.daylight.sonariaworld.common.network.payload.BodyYawSyncPayload;
import org.daylight.sonariaworld.common.network.payload.DebugHitboxPayload;
import org.daylight.sonariaworld.common.network.payload.MorphSyncPayload;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.network.payload.MovementModePayload;
import org.daylight.sonariaworld.common.network.payload.MovementStatsPayload;
import org.daylight.sonariaworld.common.network.payload.OpenMenuRequestPayload;
import org.daylight.sonariaworld.common.network.payload.SecondaryPosePayload;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;
import org.daylight.sonariaworld.common.network.payload.SessionFlowPayload;
import org.daylight.sonariaworld.common.network.payload.ToggleMovementModePayload;
import org.daylight.sonariaworld.common.network.payload.TriggerAnimationPayload;
import org.daylight.sonariaworld.common.player.PlayerMorphService;
import org.daylight.sonariaworld.common.player.SessionFlowService;

public final class NeoForgeNetwork {
    private NeoForgeNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(MorphSyncPayload.TYPE, MorphSyncPayload.STREAM_CODEC, NeoForgeNetwork::handleMorphSync);
        registrar.playToClient(TriggerAnimationPayload.TYPE, TriggerAnimationPayload.STREAM_CODEC, NeoForgeNetwork::handleTriggerAnimation);
        registrar.playToClient(MovementModePayload.TYPE, MovementModePayload.STREAM_CODEC, NeoForgeNetwork::handleMovementMode);
        registrar.playToClient(MovementStatsPayload.TYPE, MovementStatsPayload.STREAM_CODEC, NeoForgeNetwork::handleMovementStats);
        registrar.playToClient(DebugHitboxPayload.TYPE, DebugHitboxPayload.STREAM_CODEC, NeoForgeNetwork::handleDebugHitbox);
        registrar.playToClient(BodyYawSyncPayload.TYPE, BodyYawSyncPayload.STREAM_CODEC, NeoForgeNetwork::handleBodyYawSync);
        registrar.playToClient(SecondaryPosePayload.TYPE, SecondaryPosePayload.STREAM_CODEC, NeoForgeNetwork::handleSecondaryPose);
        registrar.playToClient(SessionFlowPayload.TYPE, SessionFlowPayload.STREAM_CODEC, NeoForgeNetwork::handleSessionFlow);
        registrar.playToServer(AttackRequestPayload.TYPE, AttackRequestPayload.STREAM_CODEC, NeoForgeNetwork::handleAttackRequest);
        registrar.playToServer(BodyYawRequestPayload.TYPE, BodyYawRequestPayload.STREAM_CODEC, NeoForgeNetwork::handleBodyYawRequest);
        registrar.playToServer(ToggleMovementModePayload.TYPE, ToggleMovementModePayload.STREAM_CODEC,
            NeoForgeNetwork::handleToggleMovementMode);
        registrar.playToServer(SessionActionPayload.TYPE, SessionActionPayload.STREAM_CODEC,
            NeoForgeNetwork::handleSessionAction);
        registrar.playToServer(OpenMenuRequestPayload.TYPE, OpenMenuRequestPayload.STREAM_CODEC,
            NeoForgeNetwork::handleOpenMenu);
    }

    private static void handleToggleMovementMode(ToggleMovementModePayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            MovementMode current = PlayerMorphService.movementMode(player);
            if (current == MovementMode.TANK) {
                PlayerMorphService.setMovementMode(player, MovementMode.HYBRID);
            } else if (current == MovementMode.HYBRID) {
                PlayerMorphService.setMovementMode(player, MovementMode.TANK);
            }
        });
    }

    private static void handleBodyYawSync(BodyYawSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientBodyYawService.set(payload.entityId(), payload.bodyYaw()));
    }

    private static void handleBodyYawRequest(BodyYawRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            if (Float.isFinite(payload.bodyYaw())) {
                PlayerMorphService.setBodyYaw(player, payload.bodyYaw());
            }
        });
    }

    private static void handleMorphSync(MorphSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                return;
            }
            var entity = mc.level.getEntity(payload.entityId());
            if (!(entity instanceof Player player)) {
                return;
            }
            ClientMorphService.set(payload.entityId(), payload.morphed(), payload.species(), payload.variant());
            player.refreshDimensions();
            if (!payload.morphed()) {
                ClientMorphManager.evict(payload.entityId());
                ClientSecondaryPoseService.remove(payload.entityId());
            }
        });
    }

    private static void handleSecondaryPose(SecondaryPosePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientSecondaryPoseService.set(payload.entityId(), payload.state()));
    }

    private static void handleSessionFlow(SessionFlowPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientSessionFlowManager.onFlowPayload(payload));
    }

    private static void handleSessionAction(SessionActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> SessionFlowService.handleAction(player, payload.action()));
    }

    private static void handleOpenMenu(OpenMenuRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> SessionFlowService.enterMenuFromGame(player));
    }

    private static void handleTriggerAnimation(TriggerAnimationPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientMorphManager.triggerAttackAnimation(payload.entityId()));
    }

    private static void handleMovementMode(MovementModePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientMovementState.setMode(payload.mode()));
    }

    private static void handleMovementStats(MovementStatsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var stats = new org.daylight.sonariaworld.common.movement.CreatureMovementStats(
                payload.walkSpeed(),
                payload.runSpeed(),
                payload.turnSpeedDegreesPerTick()
            );
            ClientMovementState.setStats(stats);
            if (payload.active()) {
                org.daylight.sonariaworld.common.movement.MovementStatsCache.set(payload.entityId(), stats);
            } else {
                org.daylight.sonariaworld.common.movement.MovementStatsCache.remove(payload.entityId());
            }
        });
    }

    private static void handleDebugHitbox(DebugHitboxPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientHitboxDebugState.update(payload));
    }

    private static void handleAttackRequest(AttackRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            CreatureRuntime runtime = CreatureRuntimeManager.runtime(player.getId());
            if (runtime != null && runtime.startAttack()) {
                String attackAnimation = runtime.attackAnimation();
                if (attackAnimation != null) {
                    PlayerMorphService.triggerAttackAnimation(player, attackAnimation);
                }
            }
        });
    }
}
