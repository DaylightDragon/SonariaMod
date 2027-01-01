package org.daylight.sonariaworld.neoforge.debug;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.common.creature.CreatureRuntime;
import org.daylight.sonariaworld.common.creature.CreatureRuntimeManager;
import org.daylight.sonariaworld.common.core.hitbox.HitboxKind;
import org.daylight.sonariaworld.common.network.payload.DebugHitboxPayload;
import org.daylight.sonariaworld.common.player.PlayerId;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Sends the server-authoritative hitbox snapshot only to players that explicitly enabled debug rendering.
 */
public final class DebugHitboxService {
    private static final Set<PlayerId> SUBSCRIBERS = new HashSet<>();
    private static final Map<PlayerId, Set<Integer>> SENT_OWNERS = new HashMap<>();

    private DebugHitboxService() {
    }

    public static boolean toggle(ServerPlayer player) {
        PlayerId id = PlayerId.of(player);
        if (SUBSCRIBERS.remove(id)) {
            SENT_OWNERS.remove(id);
            PacketDistributor.sendToPlayer(player, new DebugHitboxPayload(-1, true, List.of()));
            return false;
        }
        SUBSCRIBERS.add(id);
        SENT_OWNERS.put(id, new HashSet<>());
        return true;
    }

    public static boolean isEnabled(ServerPlayer player) {
        return SUBSCRIBERS.contains(PlayerId.of(player));
    }

    public static void tick(MinecraftServer server) {
        if (SUBSCRIBERS.isEmpty()) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerId playerId = PlayerId.of(player);
            if (!SUBSCRIBERS.contains(playerId)) {
                continue;
            }
            ServerLevel level = player.level();
            Set<Integer> sent = SENT_OWNERS.computeIfAbsent(playerId, id -> new HashSet<>());
            Set<Integer> current = new HashSet<>();
            for (Map.Entry<Integer, CreatureRuntime> entry : CreatureRuntimeManager.runtimes().entrySet()) {
                int ownerId = entry.getKey();
                Entity owner = level.getEntity(ownerId);
                if (owner == null) {
                    continue;
                }
                current.add(ownerId);
                CreatureRuntime runtime = entry.getValue();
                List<DebugHitboxPayload.DebugBox> boxes = new ArrayList<>(runtime.hitboxes().size());
                for (var hitbox : runtime.hitboxes()) {
                    byte kind = hitbox.definition().kind() == HitboxKind.ATTACK ? (byte) 1 : (byte) 0;
                    boxes.add(DebugHitboxPayload.DebugBox.from(
                        hitbox.definition().id(), kind, hitbox.active(), hitbox.obb()
                    ));
                }
                PacketDistributor.sendToPlayer(player, new DebugHitboxPayload(ownerId, false, boxes));
            }
            for (Integer oldOwner : new ArrayList<>(sent)) {
                if (!current.contains(oldOwner)) {
                    PacketDistributor.sendToPlayer(player, new DebugHitboxPayload(oldOwner, true, List.of()));
                }
            }
            sent.clear();
            sent.addAll(current);
        }
    }

    public static void remove(ServerPlayer player) {
        PlayerId id = PlayerId.of(player);
        SUBSCRIBERS.remove(id);
        SENT_OWNERS.remove(id);
    }

    public static void clear() {
        SUBSCRIBERS.clear();
        SENT_OWNERS.clear();
    }
}
