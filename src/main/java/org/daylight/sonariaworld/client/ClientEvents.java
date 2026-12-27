package org.daylight.sonariaworld.client;

import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityEvent;
import org.daylight.sonariaworld.client.debug.ClientHitboxDebugState;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.player.MorphDimensions;
import net.minecraft.client.Minecraft;

public final class ClientEvents {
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
        if (mc.level == null || mc.player == null) {
            ClientMovementState.reset();
            if (mc.level == null) {
                ClientMorphManager.clear();
                ClientHitboxDebugState.clear();
            }
            return;
        }
        ClientMorphManager.tickClient(mc.level);
    }
}
