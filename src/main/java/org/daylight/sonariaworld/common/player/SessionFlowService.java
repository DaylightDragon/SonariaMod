package org.daylight.sonariaworld.common.player;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.creature.instance.CreatureInstance;
import org.daylight.sonariaworld.common.creature.instance.CreatureInstanceStore;
import org.daylight.sonariaworld.common.creature.instance.CreatureLocation;
import org.daylight.sonariaworld.common.creature.instance.CreatureStoreManager;
import org.daylight.sonariaworld.common.creature.instance.WorldSetupState;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;
import org.daylight.sonariaworld.common.network.payload.SessionFlowPayload;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Server-side gatekeeper for the front-end flow. The menu itself is client-owned; the server only
 * stages the player, stores/validates real creature records, persists setup state and reports the
 * authoritative session phase + slot summary.
 */
public final class SessionFlowService {
    private static final double STAGE_MARGIN_ABOVE_WORLD = 48.0;
    private static final double FALLBACK_RADIUS = 100.0;
    private static final int MAX_SAFE_ATTEMPTS = 96;

    private static final Map<PlayerId, FrontendState> FRONTEND = new HashMap<>();

    private SessionFlowService() {
    }

    private static final class FrontendState {
        SessionPhase phase;
        boolean setupRequired;
        double originalX;
        double originalY;
        double originalZ;
        float originalYaw;
        float originalPitch;
        boolean originalInvulnerable;
        boolean originalFlying;
        boolean originalMayfly;
        boolean originalMayBuild;
        boolean originalInstabuild;
        boolean originalNoGravity;
        double stageX;
        double stageY;
        double stageZ;
    }

    private record SpawnTarget(ServerLevel level, CreatureLocation location) {
    }

    /** Called at the very start of PlayerList#placeNewPlayer before login packets/chunks are sent. */
    public static synchronized void prepareOnJoin(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        PlayerId id = PlayerId.of(player);
        FrontendState state = new FrontendState();
        captureOriginal(player, state);
        state.setupRequired = shouldShowSetup(server, player);
        state.phase = state.setupRequired ? SessionPhase.SETUP : SessionPhase.MAIN_MENU;
        stagePlayer(player, state, false);
        FRONTEND.put(id, state);
        SessionService.setPhase(player, state.phase);
    }

    private static void captureOriginal(ServerPlayer player, FrontendState state) {
        state.originalX = player.getX();
        state.originalY = player.getY();
        state.originalZ = player.getZ();
        state.originalYaw = player.getYRot();
        state.originalPitch = player.getXRot();
        Abilities abilities = player.getAbilities();
        state.originalInvulnerable = abilities.invulnerable;
        state.originalFlying = abilities.flying;
        state.originalMayfly = abilities.mayfly;
        state.originalMayBuild = abilities.mayBuild;
        state.originalInstabuild = abilities.instabuild;
        state.originalNoGravity = player.isNoGravity();
    }

    private static void stagePlayer(ServerPlayer player, FrontendState state, boolean teleportWithPacket) {
        ServerLevel level = player.level();
        MinecraftServer server = level.getServer();
        BlockPos spawn = level.getRespawnData().pos();
        state.stageX = spawn.getX() + 0.5;
        state.stageZ = spawn.getZ() + 0.5;
        state.stageY = level.getMaxY() + STAGE_MARGIN_ABOVE_WORLD;

        Abilities abilities = player.getAbilities();
        abilities.invulnerable = true;
        abilities.flying = true;
        abilities.mayfly = true;
        abilities.mayBuild = false;
        player.setNoGravity(true);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();

        if (teleportWithPacket && player.connection != null) {
            player.teleportTo(level, state.stageX, state.stageY, state.stageZ, Set.of(), 0.0f, 0.0f, false);
            player.onUpdateAbilities();
        } else {
            player.setPos(state.stageX, state.stageY, state.stageZ);
            player.setYRot(0.0f);
            player.setXRot(0.0f);
        }
    }

    private static void restoreAbilities(ServerPlayer player, FrontendState state) {
        Abilities abilities = player.getAbilities();
        abilities.invulnerable = state.originalInvulnerable;
        abilities.flying = state.originalFlying;
        abilities.mayfly = state.originalMayfly;
        abilities.mayBuild = state.originalMayBuild;
        abilities.instabuild = state.originalInstabuild;
        player.setNoGravity(state.originalNoGravity);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static void restoreOriginalPosition(ServerPlayer player, FrontendState state) {
        player.setPos(state.originalX, state.originalY, state.originalZ);
        player.setYRot(state.originalYaw);
        player.setXRot(state.originalPitch);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    /** Called from ServerEvents after the player has fully joined the world. */
    public static synchronized void onLoggedIn(ServerPlayer player) {
        sendFlow(player, "");
    }

    public static synchronized void onLoggedOut(ServerPlayer player) {
        PlayerId id = PlayerId.of(player);
        FrontendState state = FRONTEND.remove(id);
        if (state != null) {
            restoreAbilities(player, state);
            restoreOriginalPosition(player, state);
            if (player.connection != null) {
                player.onUpdateAbilities();
            }
        } else if (SessionService.phase(player) == SessionPhase.PLAYING) {
            savePlayerLocationToSlot(player);
        }
        SessionService.clearPlayer(player);
    }

    public static synchronized void onServerStopped() {
        FRONTEND.clear();
        CreatureStoreManager.close();
    }

    public static synchronized void onServerStopping(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            FrontendState state = FRONTEND.get(PlayerId.of(player));
            if (state != null) {
                restoreAbilities(player, state);
                restoreOriginalPosition(player, state);
            }
        }
        FRONTEND.clear();
    }

    public static synchronized void tick(MinecraftServer server) {
        if (FRONTEND.isEmpty()) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            FrontendState state = FRONTEND.get(PlayerId.of(player));
            if (state == null) {
                continue;
            }
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            if (player.getHealth() < player.getMaxHealth()) {
                player.setHealth(player.getMaxHealth());
            }
            if (player.getFoodData().getFoodLevel() < 20) {
                player.getFoodData().setFoodLevel(20);
            }
            double dx = player.getX() - state.stageX;
            double dy = player.getY() - state.stageY;
            double dz = player.getZ() - state.stageZ;
            if (dx * dx + dy * dy + dz * dz > 9.0) {
                player.teleportTo(player.level(), state.stageX, state.stageY, state.stageZ, Set.of(), 0.0f, 0.0f, false);
            }
        }
    }

    public static synchronized void handleAction(ServerPlayer player, SessionActionPayload.Action action) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        FrontendState state = FRONTEND.get(PlayerId.of(player));
        if (state == null) {
            return;
        }
        String message = "";
        try {
            switch (action) {
                case COMPLETE_SETUP -> {
                    if (state.phase != SessionPhase.SETUP) {
                        sendFlow(player, "Setup is not active");
                        return;
                    }
                    if (!canConfigure(server, player)) {
                        sendFlow(player, "Only the world host or an operator can configure this server");
                        return;
                    }
                    WorldSetupState.markComplete(server);
                    state.setupRequired = false;
                    state.phase = SessionPhase.MAIN_MENU;
                    SessionService.setPhase(player, state.phase);
                    message = "Configuration saved";
                }
                case CREATE_CREATURE -> {
                    if (state.phase != SessionPhase.MAIN_MENU) {
                        sendFlow(player, "Creature creation is only available in the lobby");
                        return;
                    }
                    CreatureInstanceStore store = CreatureStoreManager.get(server);
                    PlayerId id = PlayerId.of(player);
                    if (store.firstSlot(id).isPresent()) {
                        sendFlow(player, "Slot 01 is already occupied");
                        return;
                    }
                    store.createLissiceous(id);
                    message = "Lissiceous instance created";
                }
                case DELETE_CREATURE -> {
                    if (state.phase != SessionPhase.MAIN_MENU) {
                        sendFlow(player, "Slot changes are only available in the lobby");
                        return;
                    }
                    CreatureInstanceStore store = CreatureStoreManager.get(server);
                    if (store.deleteFirstSlot(PlayerId.of(player)).isEmpty()) {
                        sendFlow(player, "Slot 01 is already empty");
                        return;
                    }
                    message = "Slot 01 cleared";
                }
                case START -> {
                    if (state.phase != SessionPhase.MAIN_MENU) {
                        sendFlow(player, "Session is not in the lobby");
                        return;
                    }
                    CreatureInstanceStore store = CreatureStoreManager.get(server);
                    Optional<CreatureInstance> slot = store.firstSlot(PlayerId.of(player));
                    if (slot.isEmpty()) {
                        sendFlow(player, "Create a creature instance before starting");
                        return;
                    }
                    BeginResult result = beginPlaying(player, server, store, slot.get(), state);
                    if (!result.success()) {
                        sendFlow(player, result.message());
                        return;
                    }
                    FRONTEND.remove(PlayerId.of(player));
                    SessionService.setPhase(player, SessionPhase.PLAYING);
                    PacketDistributor.sendToPlayer(player, new SessionFlowPayload(
                        SessionPhase.PLAYING, false, result.message(), SessionFlowPayload.SlotView.empty()
                    ));
                    return;
                }
            }
        } catch (Exception e) {
            SonariaWorldCommon.LOGGER.warn("Front-end action {} failed for {}", action, player.getPlainTextName(), e);
            message = "Storage error: " + safeMessage(e);
        }
        sendFlow(player, message);
    }

    public static synchronized void enterMenuFromGame(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        PlayerId id = PlayerId.of(player);
        FrontendState existing = FRONTEND.get(id);
        if (existing != null) {
            sendFlow(player, "");
            return;
        }
        if (player.isDeadOrDying()) {
            return;
        }
        savePlayerLocationToSlot(player);
        FrontendState state = new FrontendState();
        captureOriginal(player, state);
        state.setupRequired = false;
        state.phase = SessionPhase.MAIN_MENU;
        FRONTEND.put(id, state);
        SessionService.setPhase(player, SessionPhase.MAIN_MENU);
        stagePlayer(player, state, true);
        sendFlow(player, "");
    }

    private record BeginResult(boolean success, String message) {
    }

    private static BeginResult beginPlaying(ServerPlayer player,
                                            MinecraftServer server,
                                            CreatureInstanceStore store,
                                            CreatureInstance instance,
                                            FrontendState state) throws IOException {
        SpawnTarget target = resolveStartTarget(player, server, instance);
        CreatureInstance updated = store.saveLocation(
            instance,
            worldKey(target.level()),
            target.location()
        );
        restoreAbilities(player, state);
        boolean teleported = player.teleportTo(
            target.level(),
            target.location().x(),
            target.location().y(),
            target.location().z(),
            Set.of(),
            target.location().yaw(),
            target.location().pitch(),
            true
        );
        if (!teleported) {
            // Could not move to target; keep player safe in staging.
            stagePlayer(player, state, true);
            return new BeginResult(false, "Could not find a safe spawn position");
        }
        if (player.connection != null) {
            player.onUpdateAbilities();
        }
        if (org.daylight.sonariaworld.common.creature.CreatureDefinitions.get(updated.species()).isPresent()) {
            PlayerMorphService.setMorph(player, updated.species(), 0);
        }
        return new BeginResult(true, "Session started");
    }

    private static SpawnTarget resolveStartTarget(ServerPlayer player, MinecraftServer server, CreatureInstance instance) {
        ServerLevel currentLevel = player.level();
        String currentWorldKey = worldKey(currentLevel);
        CreatureLocation stored = instance.location(currentWorldKey);
        if (stored != null && isValidSpawn(currentLevel, stored)) {
            return new SpawnTarget(currentLevel, stored);
        }
        ServerLevel overworld = server.overworld();
        CreatureLocation fallback = randomSafePoint(overworld);
        return new SpawnTarget(overworld, fallback);
    }

    private static CreatureLocation randomSafePoint(ServerLevel level) {
        LevelData.RespawnData respawn = level.getRespawnData();
        BlockPos spawn = respawn.pos();
        Random random = new Random();
        for (int attempt = 0; attempt < MAX_SAFE_ATTEMPTS; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = FALLBACK_RADIUS * Math.sqrt(random.nextDouble());
            int x = spawn.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = spawn.getZ() + (int) Math.round(Math.sin(angle) * radius);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (isSafeStand(level, x, y, z)) {
                float yaw = random.nextFloat() * 360.0f - 180.0f;
                return new CreatureLocation(worldKey(level), x + 0.5, y, z + 0.5, yaw, 0.0f);
            }
        }
        int x = spawn.getX();
        int z = spawn.getZ();
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new CreatureLocation(worldKey(level), x + 0.5, y, z + 0.5, respawn.yaw(), respawn.pitch());
    }

    private static boolean isValidSpawn(ServerLevel level, CreatureLocation location) {
        if (location == null || !location.isValid()) {
            return false;
        }
        if (!worldKey(level).equals(location.worldKey())) {
            return false;
        }
        if (!level.getWorldBorder().isWithinBounds(location.x(), location.z())) {
            return false;
        }
        int x = (int) Math.floor(location.x());
        int y = (int) Math.floor(location.y());
        int z = (int) Math.floor(location.z());
        return isSafeStand(level, x, y, z);
    }

    private static boolean isSafeStand(ServerLevel level, int x, int y, int z) {
        if (!level.isInsideBuildHeight(y) || y <= level.getMinY()) {
            return false;
        }
        BlockPos belowPos = new BlockPos(x, y - 1, z);
        BlockPos feetPos = new BlockPos(x, y, z);
        BlockPos headPos = new BlockPos(x, y + 1, z);
        BlockState below = level.getBlockState(belowPos);
        BlockState feet = level.getBlockState(feetPos);
        BlockState head = level.getBlockState(headPos);
        if (!below.isSolid() || !below.isFaceSturdy(level, belowPos, Direction.UP)) {
            return false;
        }
        if (!below.getFluidState().isEmpty()) {
            return false;
        }
        return feet.isAir() && head.isAir();
    }

    private static String worldKey(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    private static void savePlayerLocationToSlot(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return;
        }
        try {
            CreatureInstanceStore store = CreatureStoreManager.get(server);
            Optional<CreatureInstance> slot = store.firstSlot(PlayerId.of(player));
            if (slot.isEmpty()) {
                return;
            }
            ServerLevel level = player.level();
            String key = worldKey(level);
            store.saveLocation(
                slot.get(),
                key,
                new CreatureLocation(key, player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot())
            );
        } catch (Exception e) {
            SonariaWorldCommon.LOGGER.warn("Failed to save location into active creature slot", e);
        }
    }

    private static void sendFlow(ServerPlayer player, String message) {
        FrontendState state = FRONTEND.get(PlayerId.of(player));
        if (state == null) {
            return;
        }
        SessionFlowPayload.SlotView view = SessionFlowPayload.SlotView.empty();
        String finalMessage = message == null ? "" : message;
        try {
            MinecraftServer server = player.level().getServer();
            if (server != null) {
                CreatureInstanceStore store = CreatureStoreManager.get(server);
                Optional<CreatureInstance> slot = store.firstSlot(PlayerId.of(player));
                if (slot.isPresent()) {
                    CreatureInstance inst = slot.get();
                    view = new SessionFlowPayload.SlotView(
                        true, inst.id(), inst.species(),
                        inst.health(), inst.maxHealth(),
                        inst.stamina(), inst.maxStamina(),
                        inst.createdAt()
                    );
                }
            }
        } catch (Exception e) {
            SonariaWorldCommon.LOGGER.warn("Failed to read creature slot for menu", e);
            if (finalMessage.isEmpty()) {
                finalMessage = "Storage error: " + safeMessage(e);
            }
        }
        PacketDistributor.sendToPlayer(player, new SessionFlowPayload(
            state.phase, state.setupRequired, finalMessage, view
        ));
    }

    public static boolean isFrontend(ServerPlayer player) {
        return FRONTEND.containsKey(PlayerId.of(player));
    }

    private static boolean shouldShowSetup(MinecraftServer server, ServerPlayer player) {
        return !WorldSetupState.isComplete(server) && canConfigure(server, player);
    }

    private static boolean canConfigure(MinecraftServer server, ServerPlayer player) {
        NameAndId nameAndId = new NameAndId(player.getGameProfile());
        if (server.isSingleplayerOwner(nameAndId)) {
            return true;
        }
        return server.getProfilePermissions(nameAndId).hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    public static synchronized void clear() {
        FRONTEND.clear();
    }
}
