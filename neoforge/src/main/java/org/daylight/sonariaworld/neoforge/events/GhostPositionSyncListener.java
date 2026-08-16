package org.daylight.sonariaworld.neoforge.events;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.daylight.sonariaworld.common.data.AbstractPlayerState;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.data.coordinatesystems.InterpolatedCoords;
import org.daylight.sonariaworld.common.mixinrelated.IdHolder;
import org.joml.Vector3fc;

import java.util.HashMap;
import java.util.Map;

/**
 * Когда-то будет логирование всех передвижений
 */
public final class GhostPositionSyncListener {
    private static final double MOVEMENT_THRESHOLD_SQR = 1.0E-6;

    private static final Map<String, Vec3> LAST_APPLIED_POSITIONS =
            new HashMap<>();

    private GhostPositionSyncListener() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

//        if (player.level().isClientSide()) {
//            return;
//        }

        Vec3 currentPosition = player.position();

        Vec3 lastApplied =
                LAST_APPLIED_POSITIONS.get(((IdHolder) player).sonaria$getId());

        AbstractPlayerState state = PlayerStateService.get(player);
        InterpolatedCoords coords = state.getRealPlayerCoords();

        coords.setWorld(player.level());

        // Using setNewAndShift we only take new values and disconnect from O(old) values from mc
        // so that we don't inherit weird manipulated interpolation points and use own history
        coords.getX().setNewAndShift(player.getX());
        coords.getY().setNewAndShift(player.getY());
        coords.getZ().setNewAndShift(player.getZ());
        coords.getYaw().setNewAndShift(player.getYRot());
        coords.getPitch().setNewAndShift(player.getXRot());
        coords.getRoll().setNewAndShift(0);

//        System.out.println("Set realPlayerCoords to:\n" + coords);

        if (lastApplied != null
                && currentPosition.distanceToSqr(lastApplied)
                < MOVEMENT_THRESHOLD_SQR) {
            return;
        }

        LAST_APPLIED_POSITIONS.put(
                ((IdHolder) player).sonaria$getId(),
                currentPosition
        );

        PlayerStateService.onRealPlayerMovement(player);

//        CreatureGhostInfo ghostInfo = ServerPlayerManager.get(player).getGhostInfo();
//        ghostInfo.setPlayerWorld(player.level());
//        ghostInfo.setX(player.getX());
//        ghostInfo.setY(player.getY());
//        ghostInfo.setZ(player.getZ());
//        ghostInfo.setDirty(true);
//        ghostInfo.updateHitboxes();

//        Optional<HitboxHolder> hitboxHolder = ghostInfo.getHitboxHolder();
//        if(hitboxHolder.isPresent()) {
//            List<CoordinateSystemComponent> hitboxes = hitboxHolder.get().getHitboxes();
//            if(!hitboxes.isEmpty()) {
//                Hitbox hitbox = (Hitbox) hitboxes.getFirst();
//                Transform transform = hitbox.getWorldTransform();
//            } else {
////                System.out.println(ghostInfo);
//            }
//        }
    }

    public static String vec(Vector3fc v) {
        return String.format(
                "(%.3f, %.3f, %.3f)",
                v.x(),
                v.y(),
                v.z()
        );
    }

    public static void fullCleanup() {
        LAST_APPLIED_POSITIONS.clear();
    }
}
