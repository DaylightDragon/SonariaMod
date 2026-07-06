package org.daylight.sonariaworld.common.data.systems;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.data.AbstractPlayerState;
import org.daylight.sonariaworld.common.data.CreatureCharacter;
import org.daylight.sonariaworld.common.data.MorphVisualsInfo;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.data.coordinatesystems.CoordinateSystemComponent;
import org.daylight.sonariaworld.common.data.coordinatesystems.Hitbox;
import org.daylight.sonariaworld.common.data.coordinatesystems.SpatialHash3D;
import org.daylight.sonariaworld.common.mixinrelated.IdHolder;
import org.daylight.sonariaworld.common.util.PlayerLookup;

import java.util.ArrayList;
import java.util.List;

public class InteractionManager {
    private InteractionManager() {}

    public static void onPlayerAttack(MinecraftServer server, Player attacker) {
        SpatialHash3D spatialHash = ServerSpatialSystems.getSpatialHash(attacker.level());
        List<Hitbox> possiblyAffected = new ArrayList<>();

        AbstractPlayerState state = PlayerStateService.get(attacker);
        if(state.getMorphVisualsInfo().getHitboxHolder().isEmpty()) return;
        a: for(CoordinateSystemComponent component : state.getMorphVisualsInfo().getHitboxHolder().get().getHitboxes()) {
            if(component instanceof Hitbox hitbox) {
                if(hitbox.getHitboxType() == Hitbox.HitboxType.ATTACK) {
                    for(Hitbox possiblyAffectedHitbox : spatialHash.query(SpatialHash3D.computeWorldAABB(hitbox))) {
                        if(possiblyAffectedHitbox.intersects(hitbox)) {
                            possiblyAffected.add(possiblyAffectedHitbox);
//                            break a;
                        }
                    }
                }
            }
        }

        String attackerPlayerId = ((IdHolder) attacker).sonaria$getId();

        for(Hitbox hitbox : possiblyAffected) {
            if(hitbox.getHitboxType() != Hitbox.HitboxType.DAMAGE_ABSORPTION) continue;
            CoordinateSystemComponent root = hitbox.getRoot();
            if(root instanceof MorphVisualsInfo creatureVisualsInfo) {
                String victimPlayerId = creatureVisualsInfo.getState().getPlayerId();
                if(!attackerPlayerId.equals(victimPlayerId)) {
                    onEntityDamaged(server, creatureVisualsInfo, 10);
                    break;
                }
            } else {
                // idk
            }
        }
    }

    public static void onEntityDamaged(MinecraftServer server, MorphVisualsInfo creatureGhostInfo, float damage) {
        AbstractPlayerState state = PlayerStateService.get(creatureGhostInfo.getState().getPlayerId());
        CreatureCharacter survivalStats = state.getCharacter();
        survivalStats.setHp(survivalStats.getHp() - damage);

        System.out.println("Damaged " + creatureGhostInfo.getState().getPlayerId() + " by " + damage + " hp");

        Player player = PlayerLookup.server(server, creatureGhostInfo.getState().getPlayerId());
        if(player == null) return;
    }
}
