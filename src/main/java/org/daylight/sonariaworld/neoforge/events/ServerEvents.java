package org.daylight.sonariaworld.neoforge.events;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.creature.CreatureRuntimeManager;
import org.daylight.sonariaworld.common.movement.MovementStatsCache;
import org.daylight.sonariaworld.common.player.MorphDimensions;
import org.daylight.sonariaworld.common.player.PlayerMorphService;
import org.daylight.sonariaworld.common.player.PlayerMovementService;
import org.daylight.sonariaworld.common.player.PlayerProfileService;
import org.daylight.sonariaworld.common.player.SessionService;
import org.daylight.sonariaworld.common.player.SpawnService;
import org.daylight.sonariaworld.neoforge.debug.DebugHitboxService;

public final class ServerEvents {
    private ServerEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        for (ServerLevel level : server.getAllLevels()) {
            CreatureRuntimeManager.tickLevel(level, 0.05f);
        }
        CreatureRuntimeManager.prune(server);
        DebugHitboxService.tick(server);
    }

    @SubscribeEvent
    public static void onEntitySize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAddedToLevel()) {
            return;
        }
        String species = PlayerMorphService.getSpecies(player);
        if (species == null) {
            return;
        }
        EntityDimensions dimensions = MorphDimensions.forMorph(CreatureDefinitions.getOrThrow(species), event.getPose());
        event.setNewSize(dimensions);
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        PlayerMovementService.apply(event.getEntity());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        PlayerMovementService.apply(event.getEntity());
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            DebugHitboxService.remove(player);
            CreatureRuntimeManager.remove(player.getId());
            PlayerMovementService.clear(player);
            PlayerMorphService.clearPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        CreatureRuntimeManager.clear();
        DebugHitboxService.clear();
        MovementStatsCache.clear();
        PlayerMorphService.clear();
        PlayerProfileService.clear();
        SessionService.clear();
        SpawnService.clear();
    }
}
