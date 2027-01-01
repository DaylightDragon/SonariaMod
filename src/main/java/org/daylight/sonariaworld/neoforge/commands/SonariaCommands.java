package org.daylight.sonariaworld.neoforge.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.creature.CreatureRuntime;
import org.daylight.sonariaworld.common.creature.CreatureRuntimeManager;
import org.daylight.sonariaworld.common.entity.OlatuaEntity;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.network.payload.TriggerAnimationPayload;
import org.daylight.sonariaworld.common.player.PlayerMorphService;
import org.daylight.sonariaworld.common.player.PlayerMovementService;
import org.daylight.sonariaworld.common.player.PlayerProfile;
import org.daylight.sonariaworld.common.player.PlayerProfileService;
import org.daylight.sonariaworld.common.player.SessionFlowService;
import org.daylight.sonariaworld.common.player.SessionPhase;
import org.daylight.sonariaworld.common.player.SessionService;
import org.daylight.sonariaworld.common.player.SpawnService;
import org.daylight.sonariaworld.common.registry.EntityRegistry;
import org.daylight.sonariaworld.common.worldgen.ArchDesertField;
import org.daylight.sonariaworld.common.worldgen.LayeredPlateauField;
import org.daylight.sonariaworld.common.worldgen.OasisField;
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;
import org.daylight.sonariaworld.common.worldgen.SwampField;
import org.daylight.sonariaworld.common.worldgen.TundraField;
import org.daylight.sonariaworld.common.worldgen.VolcanoField;
import org.daylight.sonariaworld.neoforge.worldgen.AllModBiomesBiomeSource;
import org.daylight.sonariaworld.neoforge.worldgen.CombinedSonariaChunkGenerator;
import org.daylight.sonariaworld.neoforge.debug.DebugHitboxService;

import java.util.List;
import java.util.stream.Stream;

public final class SonariaCommands {
    private static final List<String> STAT_KEYS = List.of("hp", "max_hp", "walk_speed", "run_speed", "speed", "jump", "scale", "turn_speed");
    private static final List<String> SKINS = List.of("default", "alt");

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_SPECIES = SuggestionProviders.serverOnly(
        (server, context, builder) -> SuggestionContext.suggest(CreatureDefinitions.ids(), builder)
    );

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_CLIPS = SuggestionProviders.serverOnly(
        (server, context, builder) -> {
            String species = null;
            if (context.getSource().entity() instanceof Player player) {
                species = PlayerMorphService.getSpecies(player);
            }
            return SuggestionContext.suggest(
                species != null ? CreatureDefinitions.animationNames(species) : CreatureDefinitions.allAnimationNames(),
                builder
            );
        }
    );

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_STAT_KEYS = SuggestionProviders.serverOnly(
        (server, context, builder) -> SuggestionContext.suggest(STAT_KEYS, builder)
    );

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_SKINS = SuggestionProviders.serverOnly(
        (server, context, builder) -> SuggestionContext.suggest(SKINS, builder)
    );

    private SonariaCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(
            Commands.literal("sonaria")
                // Open to all players for now (no op permission gate).
                .executes(ctx -> showHelp(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> showHelp(ctx.getSource())))
                .then(Commands.literal("menu").executes(ctx -> openMenu(ctx.getSource())))
                .then(Commands.literal("species")
                    .executes(ctx -> listSpecies(ctx.getSource()))
                    .then(Commands.literal("list").executes(ctx -> listSpecies(ctx.getSource()))))
                .then(Commands.literal("morph")
                    .then(Commands.argument("species", StringArgument.word())
                        .suggests(SUGGEST_SPECIES)
                        .executes(ctx -> morph(ctx.getSource(), StringArgument.getString(ctx, "species"), 0))
                        .then(Commands.argument("variant", IntegerArgument.integer())
                            .executes(ctx -> morph(ctx.getSource(),
                                StringArgument.getString(ctx, "species"),
                                IntegerArgument.getInteger(ctx, "variant"))))))
                .then(Commands.literal("unmorph").executes(ctx -> unmorph(ctx.getSource())))
                .then(Commands.literal("attack").executes(ctx -> attack(ctx.getSource())))
                .then(Commands.literal("mode")
                    .then(Commands.literal("tank").executes(ctx -> mode(ctx.getSource(), MovementMode.TANK)))
                    .then(Commands.literal("hybrid").executes(ctx -> mode(ctx.getSource(), MovementMode.HYBRID)))
                    .then(Commands.literal("fallback").executes(ctx -> mode(ctx.getSource(), MovementMode.FALLBACK)))
                    .then(Commands.literal("unchanged").executes(ctx -> mode(ctx.getSource(), MovementMode.UNCHANGED))))
                .then(Commands.literal("anim")
                    .executes(ctx -> listAnimations(ctx.getSource()))
                    .then(Commands.literal("list").executes(ctx -> listAnimations(ctx.getSource())))
                    .then(Commands.argument("clip", StringArgument.word())
                        .suggests(SUGGEST_CLIPS)
                        .executes(ctx -> playAnimation(ctx.getSource(), StringArgument.getString(ctx, "clip")))))
                .then(Commands.literal("debug")
                    .then(Commands.literal("hitboxes").executes(ctx -> toggleHitboxes(ctx.getSource())))
                    .then(Commands.literal("runtime").executes(ctx -> runtimeInfo(ctx.getSource())))
                    .then(Commands.literal("selftest").executes(ctx -> selfTest(ctx.getSource()))))
                .then(Commands.literal("profile")
                    .then(Commands.literal("species")
                        .then(Commands.argument("species", StringArgument.word())
                            .suggests(SUGGEST_SPECIES)
                            .executes(ctx -> setProfileSpecies(ctx.getSource(), StringArgument.getString(ctx, "species")))))
                    .then(Commands.literal("variant")
                        .then(Commands.argument("variant", IntegerArgument.integer())
                            .executes(ctx -> setProfileVariant(ctx.getSource(), IntegerArgument.getInteger(ctx, "variant")))))
                    .then(Commands.literal("skin")
                        .then(Commands.argument("skin", StringArgument.word())
                            .suggests(SUGGEST_SKINS)
                            .executes(ctx -> setProfileSkin(ctx.getSource(), StringArgument.getString(ctx, "skin")))))
                    .then(Commands.literal("stat")
                        .then(Commands.argument("key", StringArgument.word())
                            .suggests(SUGGEST_STAT_KEYS)
                            .then(Commands.argument("value", FloatArgument.floatArg())
                                .executes(ctx -> setProfileStat(ctx.getSource(),
                                    StringArgument.getString(ctx, "key"),
                                    FloatArgument.getFloat(ctx, "value"))))))
                    .then(Commands.literal("show").executes(ctx -> showProfile(ctx.getSource()))))
                .then(Commands.literal("phase")
                    .then(Commands.literal("menu").executes(ctx -> setPhase(ctx.getSource(), SessionPhase.MENU)))
                    .then(Commands.literal("playing").executes(ctx -> setPhase(ctx.getSource(), SessionPhase.PLAYING))))
                .then(Commands.literal("spawn")
                    .then(Commands.literal("save").executes(ctx -> saveSpawn(ctx.getSource())))
                    .then(Commands.literal("return").executes(ctx -> returnSpawn(ctx.getSource())))
                    .then(Commands.literal("mob")
                        .then(Commands.argument("species", StringArgument.word())
                            .suggests(SUGGEST_SPECIES)
                            .executes(ctx -> spawnMob(ctx.getSource(), StringArgument.getString(ctx, "species"))))))
                .then(Commands.literal("worldgen")
                    .then(Commands.literal("arch")
                        .executes(ctx -> gotoArch(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoArch(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("oasis")
                        .executes(ctx -> gotoOasis(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoOasis(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("plateau")
                        .executes(ctx -> gotoPlateau(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoPlateau(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("tunnel")
                        .executes(ctx -> gotoRimTunnel(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoRimTunnel(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("waterfall")
                        .executes(ctx -> gotoWaterfall(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoWaterfall(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("redwood")
                        .executes(ctx -> gotoRedwoodMountain(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoRedwoodMountain(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("redwoodpond")
                        .executes(ctx -> gotoRedwoodPond(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoRedwoodPond(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("tundra")
                        .executes(ctx -> gotoTundra(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoTundra(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("swamp")
                        .executes(ctx -> gotoSwamp(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoSwamp(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("volcano")
                        .executes(ctx -> gotoVolcano(ctx.getSource(), 8))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoVolcano(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("plains")
                        .executes(ctx -> gotoPlains(ctx.getSource(), 12))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoPlains(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("plainsbig")
                        .executes(ctx -> gotoPlainsBig(ctx.getSource(), 10))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoPlainsBig(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("mountains")
                        .executes(ctx -> gotoMountains(ctx.getSource(), 6))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoMountains(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("flowercave")
                        .executes(ctx -> gotoFlowerCave(ctx.getSource(), 6))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoFlowerCave(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("floating")
                        .executes(ctx -> gotoFloating(ctx.getSource(), 8))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoFloating(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius")))))
                    .then(Commands.literal("reef")
                        .executes(ctx -> gotoReef(ctx.getSource(), 8))
                        .then(Commands.argument("cellRadius", IntegerArgument.integer())
                            .executes(ctx -> gotoReef(ctx.getSource(), IntegerArgument.getInteger(ctx, "cellRadius"))))))
        );
    }

    private static ServerPlayer player(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return source.getPlayerOrException();
    }

    private static int showHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Sonaria commands: /sonaria help, species, morph <species> [variant], unmorph, attack, mode tank|hybrid|fallback|unchanged, anim [clip], debug hitboxes|runtime|selftest, profile species|variant|skin|stat|show, phase menu|playing, spawn save|return|mob <species>, worldgen arch|oasis|plateau|tunnel|waterfall|redwood|redwoodpond|tundra|swamp|volcano|plains|plainsbig|mountains|flowercave|floating|reef [cellRadius]"), false);
        source.sendSuccess(() -> Component.literal("Species: " + String.join(", ", CreatureDefinitions.ids())), false);
        return 1;
    }

    private static int listSpecies(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("Available species: " + String.join(", ", CreatureDefinitions.ids())), false);
        return 1;
    }

    private static int listAnimations(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        String species = PlayerMorphService.getSpecies(player);
        if (species == null) {
            source.sendFailure(Component.literal("You are not morphed; available clips across species: " + String.join(", ", CreatureDefinitions.allAnimationNames())));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Clips for " + species + ": " + String.join(", ", CreatureDefinitions.animationNames(species))), false);
        return 1;
    }

    private static int morph(CommandSourceStack source, String species, int variant) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        if (CreatureDefinitions.get(species).isEmpty()) {
            source.sendFailure(Component.literal("Unknown species: " + species + ". Available: " + String.join(", ", CreatureDefinitions.ids())));
            return 0;
        }
        MovementMode previousMode = PlayerMorphService.movementMode(player);
        PlayerMorphService.setMorph(player, species, variant);
        if (previousMode != MovementMode.TANK && previousMode != MovementMode.HYBRID) {
            PlayerMorphService.setMovementMode(player, MovementMode.TANK);
        }
        CreatureRuntimeManager.getOrCreate(player, CreatureDefinitions.getOrThrow(species));
        source.sendSuccess(() -> Component.literal("Morphed into " + species + " (variant " + variant + ")"), false);
        return 1;
    }

    private static int unmorph(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        MovementMode previousMode = PlayerMorphService.movementMode(player);
        PlayerMorphService.unmorph(player);
        if (previousMode == MovementMode.TANK || previousMode == MovementMode.HYBRID) {
            PlayerMorphService.setMovementMode(player, MovementMode.UNCHANGED);
        }
        source.sendSuccess(() -> Component.literal("Unmorphed"), false);
        return 1;
    }

    private static int attack(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        String species = PlayerMorphService.getSpecies(player);
        if (species == null) {
            source.sendFailure(Component.literal("You are not morphed"));
            return 0;
        }
        CreatureRuntime runtime = CreatureRuntimeManager.getOrCreate(player, CreatureDefinitions.getOrThrow(species));
        if (!runtime.startAttack()) {
            source.sendFailure(Component.literal("This species has no attack hitbox"));
            return 0;
        }
        String attackAnimation = runtime.attackAnimation();
        if (attackAnimation != null) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new TriggerAnimationPayload(player.getId(), attackAnimation));
        }
        source.sendSuccess(() -> Component.literal(attackAnimation != null
            ? "Attack started: " + attackAnimation
            : "Attack started (fallback timing, no animation)"), false);
        return 1;
    }

    private static int mode(CommandSourceStack source, MovementMode mode) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        PlayerMorphService.setMovementMode(player, mode);
        source.sendSuccess(() -> Component.literal("Movement mode: " + mode), false);
        return 1;
    }

    private static int playAnimation(CommandSourceStack source, String clip) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        String species = PlayerMorphService.getSpecies(player);
        if (species == null) {
            source.sendFailure(Component.literal("You are not morphed"));
            return 0;
        }
        CreatureRuntime runtime = CreatureRuntimeManager.getOrCreate(player, CreatureDefinitions.getOrThrow(species));
        if (!runtime.debugPlayAnimation(clip)) {
            source.sendFailure(Component.literal("Unknown clip: " + clip + ". Available: " + String.join(", ", CreatureDefinitions.animationNames(species))));
            return 0;
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new TriggerAnimationPayload(player.getId(), clip));
        return 1;
    }

    private static int toggleHitboxes(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        boolean enabled = DebugHitboxService.toggle(player);
        source.sendSuccess(() -> Component.literal("Hitbox debug: " + (enabled ? "ON" : "OFF")), false);
        return 1;
    }

    private static int runtimeInfo(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        CreatureRuntime runtime = CreatureRuntimeManager.runtime(player.getId());
        if (runtime == null) {
            source.sendFailure(Component.literal("No creature runtime attached"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
            "Creature=" + runtime.definition().id()
                + " clip=" + runtime.currentAnimation()
                + " attacking=" + runtime.isAttacking()
                + " hitboxes=" + runtime.hitboxes().size()
                + " poseBones=" + runtime.pose().boneMatrices().size()
        ), false);
        return 1;
    }

    private static int selfTest(CommandSourceStack source) {
        try {
            org.daylight.sonariaworld.common.creature.CreatureDefinition definition =
                CreatureDefinitions.getOrThrow("olatua");
            CreatureRuntime runtime = new CreatureRuntime(-999, definition);
            org.daylight.sonariaworld.common.core.math.Transform root =
                new org.daylight.sonariaworld.common.core.math.Transform();
            runtime.tick(0.05f, false, root);
            runtime.tick(0.05f, true, root);
            boolean attackStarted = runtime.startAttack();
            int activeFrames = 0;
            for (int i = 0; i < 15; i++) {
                runtime.tick(0.05f, false, root);
                if (runtime.hasActiveAttack()) {
                    activeFrames++;
                }
            }
            boolean finite = true;
            for (var hitbox : runtime.hitboxes()) {
                float x = hitbox.obb().center.x;
                float y = hitbox.obb().center.y;
                float z = hitbox.obb().center.z;
                if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
                    finite = false;
                }
            }
            boolean ok = attackStarted && activeFrames > 0 && finite && !runtime.hitboxes().isEmpty();
            final int activeFramesFinal = activeFrames;
            final boolean finiteFinal = finite;
            source.sendSuccess(() -> Component.literal(
                "Self-test " + (ok ? "OK" : "FAILED")
                    + ": attackStarted=" + attackStarted
                    + ", activeFrames=" + activeFramesFinal
                    + ", hitboxes=" + runtime.hitboxes().size()
                    + ", finite=" + finiteFinal
                    + ", clip=" + runtime.currentAnimation()
            ), false);
            return ok ? 1 : 0;
        } catch (Exception e) {
            source.sendFailure(Component.literal("Self-test exception: " + e));
            e.printStackTrace();
            return 0;
        }
    }

    private static int openMenu(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        SessionFlowService.enterMenuFromGame(player);
        source.sendSuccess(() -> Component.literal("Opening lobby menu"), false);
        return 1;
    }

    private static int setProfileSpecies(CommandSourceStack source, String species) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (CreatureDefinitions.get(species).isEmpty()) {
            source.sendFailure(Component.literal("Unknown species: " + species + ". Available: " + String.join(", ", CreatureDefinitions.ids())));
            return 0;
        }
        PlayerMorphService.setMorph(player(source), species, PlayerProfileService.get(player(source)).variant());
        return 1;
    }

    private static int setProfileVariant(CommandSourceStack source, int variant) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        PlayerProfile profile = PlayerProfileService.get(player);
        profile.setVariant(variant);
        if (PlayerMorphService.isMorphed(player)) {
            PlayerMorphService.setMorph(player, profile.species(), variant);
        }
        return 1;
    }

    private static int setProfileSkin(CommandSourceStack source, String skin) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlayerProfileService.get(player(source)).setSkin(skin);
        source.sendSuccess(() -> Component.literal("Skin set: " + skin), false);
        return 1;
    }

    private static int setProfileStat(CommandSourceStack source, String key, float value) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        PlayerProfileService.get(player).setStat(key, value);
        PlayerMovementService.apply(player);
        source.sendSuccess(() -> Component.literal("Stat " + key + " = " + value), false);
        return 1;
    }

    private static int showProfile(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        PlayerProfile profile = PlayerProfileService.get(player);
        source.sendSuccess(() -> Component.literal(
            "Profile: species=" + profile.species()
                + " variant=" + profile.variant()
                + " skin=" + profile.skin()
                + " stats=" + profile.stats()
                + " movement=" + PlayerMovementService.statsFor(player)
        ), false);
        return 1;
    }

    private static int setPhase(CommandSourceStack source, SessionPhase phase) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        SessionService.setPhase(player(source), phase);
        source.sendSuccess(() -> Component.literal("Session phase: " + phase), false);
        return 1;
    }

    private static int saveSpawn(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        SpawnService.setSavedPoint(player, new SpawnService.SpawnPoint(
            player.level().dimension().identifier(),
            player.getX(), player.getY(), player.getZ(),
            player.getYRot(), player.getXRot()
        ));
        source.sendSuccess(() -> Component.literal("Spawn point saved"), false);
        return 1;
    }

    private static int returnSpawn(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        boolean ok = SpawnService.spawnAtSavedPoint(player);
        source.sendSuccess(() -> Component.literal(ok ? "Returned to saved spawn" : "Failed to return to spawn"), false);
        return ok ? 1 : 0;
    }

    private static int spawnMob(CommandSourceStack source, String species) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (CreatureDefinitions.get(species).isEmpty()) {
            source.sendFailure(Component.literal("Unknown species: " + species + ". Available: " + String.join(", ", CreatureDefinitions.ids())));
            return 0;
        }
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        net.minecraft.resources.Identifier typeId = net.minecraft.resources.Identifier.fromNamespaceAndPath(
            org.daylight.sonariaworld.SonariaWorldCommon.MOD_ID, species);
        EntityType<?> type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(typeId);
        if (type == null) {
            source.sendFailure(Component.literal("Species has no entity type: " + species));
            return 0;
        }
        Entity entity = type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (entity == null) {
            source.sendFailure(Component.literal("Failed to create entity for " + species));
            return 0;
        }
        entity.setPos(player.getX() + 2.0, player.getY(), player.getZ());
        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal("Spawned " + species + " (" + entity.getId() + ")"), false);
        return 1;
    }

    private static int gotoArch(CommandSourceStack source, int cellRadius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        ArchDesertField field = new ArchDesertField(level.getSeed(), borderGrid, ArchDesertField.Style.MIXED);
        ArchDesertField.Oasis oasis = field.nearestOasis(player.getBlockX(), player.getBlockZ(), Math.max(0, cellRadius));
        if (oasis == null) {
            // Larger Oasis landmarks replace the central styles; fall back to the nearest one if no small basin is near.
            return gotoOasis(source, cellRadius);
        }
        double viewX = oasis.centerX + Math.max(oasis.radius, oasis.radius * oasis.aspect) * 1.8 + 4.0;
        double viewZ = oasis.centerZ;
        int topY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yawToOasis = (float) Math.toDegrees(Math.atan2(oasis.centerZ - viewZ, oasis.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, topY + 1.0, viewZ, java.util.Set.of(), yawToOasis, 12.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest desert oasis pond at (%.0f, water y=%d, %.0f), pond radius=%.1f. Teleported to the shore.",
            oasis.centerX, (int) Math.floor(oasis.waterLevel), oasis.centerZ, oasis.radius
        )), false);
        return 1;
    }

    private static LayeredPlateauField layeredField(ServerLevel level) {
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        return new LayeredPlateauField(level.getSeed(), borderGrid);
    }

    private static int gotoPlateau(CommandSourceStack source, int cellRadius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        LayeredPlateauField field = layeredField(level);
        LayeredPlateauField.PlateauSite site = field.nearestPlateau(player.getBlockX(), player.getBlockZ(), Math.max(0, cellRadius));
        if (site == null) {
            source.sendFailure(Component.literal("No layered plateau found within " + cellRadius + " grid cells"));
            return 0;
        }
        double angle = 0.65;
        double distance = site.radius * 1.85 + 24.0;
        double viewX = site.centerX + Math.cos(angle) * distance;
        double viewZ = site.centerZ + Math.sin(angle) * distance;
        int blockX = (int) Math.floor(viewX);
        int blockZ = (int) Math.floor(viewZ);
        int topY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, blockX, blockZ);
        double viewY = Math.max(topY + 1, LayeredPlateauField.SEA_LEVEL) + 0.5;
        float yawToPlateau = (float) Math.toDegrees(Math.atan2(site.centerZ - viewZ, site.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, viewY, viewZ, java.util.Set.of(), yawToPlateau, 10.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest layered plateau at (%.0f, y=%d..%d, %.0f), radius=%.0f, lobes=%d, levels=%d. Teleported to (%.0f, %.0f).",
            site.centerX, site.baseY, site.topY, site.centerZ, site.radius, site.lobeCount(), site.levels, viewX, viewZ
        )), false);
        return 1;
    }

    private static int gotoRimTunnel(CommandSourceStack source, int cellRadius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        LayeredPlateauField field = layeredField(level);
        LayeredPlateauField.PlateauSite site = field.nearestTunneledPlateau(player.getBlockX(), player.getBlockZ(),
            Math.max(0, cellRadius));
        if (site == null) {
            source.sendFailure(Component.literal("No rim-tunnel plateau found within " + cellRadius + " grid cells"));
            return 0;
        }
        LayeredPlateauField.RimTunnel tunnel = site.rimTunnels[0];
        double viewX = tunnel.outerMouthX + tunnel.dirX * 11.0;
        double viewZ = tunnel.outerMouthZ + tunnel.dirZ * 11.0;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        double viewY = Math.max(ground + 1.0, tunnel.centerY + 1.0);
        float yaw = (float) Math.toDegrees(Math.atan2(tunnel.outerMouthZ - viewZ, tunnel.outerMouthX - viewX)) - 90.0F;
        float pitch = (float) Math.toDegrees(Math.atan2(tunnel.centerY - viewY,
            Math.hypot(tunnel.outerMouthX - viewX, tunnel.outerMouthZ - viewZ)));
        player.teleportTo(level, viewX, viewY, viewZ, java.util.Set.of(), yaw, pitch, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Plateau (%.0f, %.0f) has %d rim tunnel(s); mouth near (%.0f, y=%.0f, %.0f). Teleported to (%.0f, %.0f).",
            site.centerX, site.centerZ, site.rimTunnels.length, tunnel.outerMouthX, tunnel.centerY,
            tunnel.outerMouthZ, viewX, viewZ
        )), false);
        return 1;
    }
    private static int gotoWaterfall(CommandSourceStack source, int cellRadius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        LayeredPlateauField field = layeredField(level);
        LayeredPlateauField.Waterfall fall = field.nearestWaterfall(player.getBlockX(), player.getBlockZ(),
            Math.max(0, cellRadius));
        if (fall == null) {
            source.sendFailure(Component.literal("No bench-pond waterfall found within " + cellRadius + " pond cells"));
            return 0;
        }
        double lipX = fall.lipX + 0.5;
        double lipZ = fall.lipZ + 0.5;
        double lx = fall.lowerPond.centerX;
        double lz = fall.lowerPond.centerZ;
        double dx = lx - lipX;
        double dz = lz - lipZ;
        double len = Math.max(1.0e-3, Math.hypot(dx, dz));
        double mx = (lipX + lx) * 0.5;
        double mz = (lipZ + lz) * 0.5;
        double perpX = -dz / len;
        double perpZ = dx / len;
        double viewX = mx + perpX * 11.0;
        double viewZ = mz + perpZ * 11.0;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        double viewY = Math.max(ground + 1.0, fall.lowerLevel + 2.0);
        float yaw = (float) Math.toDegrees(Math.atan2(lipZ - viewZ, lipX - viewX)) - 90.0F;
        float pitch = (float) Math.toDegrees(Math.atan2((fall.upperLevel + fall.lowerLevel) * 0.5 - viewY,
            Math.hypot(lipX - viewX, lipZ - viewZ)));
        player.teleportTo(level, viewX, viewY, viewZ, java.util.Set.of(), yaw, pitch, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Waterfall lip at (%.0f, y=%d..%d, %.0f) into lower pond at (%.0f, y=%d, %.0f). Teleported to (%.0f, %.0f).",
            lipX, fall.upperLevel, fall.lowerLevel, lipZ, lx, fall.lowerLevel, lz, viewX, viewZ
        )), false);
        return 1;
    }
    private static int gotoOasis(CommandSourceStack source, int cellRadius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator ? 512 : 0;
        OasisField.Site site;
        if (level.getChunkSource().getGenerator() instanceof org.daylight.sonariaworld.neoforge.worldgen.OasisChunkGenerator
            && borderGrid == 0) {
            site = new OasisField(level.getSeed(), 0, true).siteAt(0, 0);
        } else {
            OasisField field = borderGrid > 0 ? OasisField.sharedField(level.getSeed(), borderGrid)
                : new OasisField(level.getSeed(), 0);
            site = field.nearestSite(player.getBlockX(), player.getBlockZ(), Math.max(0, cellRadius));
        }
        if (site == null) {
            source.sendFailure(Component.literal("No Oasis landmark found within " + cellRadius + " grid cells"));
            return 0;
        }
        double dirX = Math.cos(site.entryAngle);
        double dirZ = Math.sin(site.entryAngle);
        double distance = site.reach * 0.90;
        double viewX = site.centerX + dirX * distance;
        double viewZ = site.centerZ + dirZ * distance;
        int topY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yawToOasis = (float) Math.toDegrees(Math.atan2(site.centerZ - viewZ, site.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, topY + 1.0, viewZ, java.util.Set.of(), yawToOasis, 8.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Oasis landmark at (%.0f, ground y=%d, %.0f), scale=%.2f, reach=%.0f, decks=%d. Teleported to the entrance view.",
            site.centerX, site.groundY, site.centerZ, site.scale, site.reach, site.decks.length
        )), false);
        return 1;
    }

    private static int gotoRedwoodMountain(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        RedwoodsField field = new RedwoodsField(level.getSeed());
        RedwoodsField.Mountain m = field.nearestMountain(player.getBlockX(), player.getBlockZ(), Math.max(0, cellRadius));
        if (m == null) {
            source.sendFailure(Component.literal("No Redwoods mountain found within " + cellRadius + " grid cells"));
            return 0;
        }
        double angle = 0.72;
        double distance = m.mainRadius * 1.9 + 26.0;
        double viewX = m.centerX + Math.cos(angle) * distance;
        double viewZ = m.centerZ + Math.sin(angle) * distance;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        double viewY = Math.max(ground + 2.0, m.baseY + m.mainHeight * 0.55);
        float yaw = (float) Math.toDegrees(Math.atan2(m.centerZ - viewZ, m.centerX - viewX)) - 90.0F;
        float pitch = (float) Math.toDegrees(Math.atan2(m.baseY + m.mainHeight * 0.35 - viewY,
            Math.hypot(m.centerX - viewX, m.centerZ - viewZ)));
        player.teleportTo(level, viewX, viewY, viewZ, java.util.Set.of(), yaw, pitch, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Redwoods mountain at (%.0f, base y=%.0f, %.0f), radius=%.0f, height=%.0f, primitives=%d. Teleported to (%.0f, %.0f).",
            m.centerX, m.baseY, m.centerZ, m.mainRadius, m.mainHeight, m.primitivesCount(), viewX, viewZ
        )), false);
        return 1;
    }

    private static int gotoTundra(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        TundraField field = new TundraField(level.getSeed());
        TundraField.LayeredRidge ridge = field.nearestRidge(player.getBlockX(), player.getBlockZ(),
            Math.max(0, cellRadius));
        if (ridge == null) {
            source.sendFailure(Component.literal("No Tundra ridge found within " + cellRadius + " ridge cells"));
            return 0;
        }
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(ridge.centerX), (int) Math.floor(ridge.centerZ));
        double viewY = Math.max(ground + 8.0, ridge.maxY + 8.0);
        player.teleportTo(level, ridge.centerX, viewY, ridge.centerZ, java.util.Set.of(), 0.0F, 25.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Tundra layered ridge at (%.0f, top y~%d, %.0f), layers=%d. Teleported above it.",
            ridge.centerX, ridge.topMax, ridge.centerZ, ridge.layerCount
        )), false);
        return 1;
    }

    private static int gotoSwamp(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        SwampField field = new SwampField(level.getSeed(), AllModBiomesBiomeSource.REGION_BLOCKS);
        int radius = Math.max(0, cellRadius);
        SwampField.Landmark landmark = field.nearestCrystal(player.getBlockX(), player.getBlockZ(), radius);
        if (landmark != null) {
            double viewY = landmark.crystalTop() + 5.0;
            player.teleportTo(level, landmark.x(), viewY, landmark.z(), java.util.Set.of(), 35.0F, 24.0F, true);
            source.sendSuccess(() -> Component.literal(String.format(
                "Nearest Swamp crystal cluster at (%.0f, top y~%d, %.0f), ground y~%d, spire=%d. Teleported above it.",
                landmark.x(), landmark.crystalTop(), landmark.z(), landmark.groundTop(),
                landmark.crystalTop() - landmark.groundTop()
            )), false);
            return 1;
        }
        int dryRadius = Math.min(360, Math.max(96, radius * 20));
        int[] spot = field.nearestDrySpot(player.getBlockX(), player.getBlockZ(), dryRadius);
        if (spot == null) {
            source.sendFailure(Component.literal("No Swamp crystal or dry island found within " + radius + " crystal cells"));
            return 0;
        }
        player.teleportTo(level, spot[0] + 0.5, spot[1] + 9.0, spot[2] + 0.5, java.util.Set.of(), 0.0F, 28.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "No crystal within %d cells; teleported above nearest dry Swamp island at (%d, ground y=%d, %d).",
            radius, spot[0], spot[1], spot[2]
        )), false);
        return 1;
    }

    private static int gotoVolcano(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        VolcanoField field = new VolcanoField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        VolcanoField.Landmark lm = field.nearestVolcano(player.getBlockX(), player.getBlockZ(), radius);
        if (lm == null) {
            source.sendFailure(Component.literal("No extinct volcano found within " + radius + " volcano cells"));
            return 0;
        }
        double ex = lm.entranceX();
        double ez = lm.entranceZ();
        int gy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(ex), (int) Math.floor(ez));
        float yaw = (float) Math.toDegrees(Math.atan2(lm.z() - ez, lm.x() - ex)) - 90.0F;
        player.teleportTo(level, ex + 0.5, gy + 1.0, ez + 0.5, java.util.Set.of(), yaw, 6.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Extinct Volcano center (%.0f, rim y~%d, %.0f), radius=%d. Entrance at (%.0f, %.0f); teleported to the entrance mouth.",
            lm.x(), lm.rimTop(), lm.z(), lm.radius(), ex, ez
        )), false);
        return 1;
    }

    private static int gotoPlains(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        org.daylight.sonariaworld.common.worldgen.PlainsField field =
            new org.daylight.sonariaworld.common.worldgen.PlainsField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        org.daylight.sonariaworld.common.worldgen.PlainsField.FormationSite site =
            field.nearestFormation(player.getBlockX(), player.getBlockZ(), radius);
        if (site == null) {
            source.sendFailure(Component.literal("No plains rock formation found within " + radius + " grid cells"));
            return 0;
        }
        double angle = 0.65;
        double distance = site.reach * 1.25 + 11.0;
        double viewX = site.centerX + Math.cos(angle) * distance;
        double viewZ = site.centerZ + Math.sin(angle) * distance;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yaw = (float) Math.toDegrees(Math.atan2(site.centerZ - viewZ, site.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, Math.max(ground + 3, 82), viewZ, java.util.Set.of(), yaw, 12.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Plains formation type=%d at (%.0f, top y~%d, %.0f), reach=%.0f. Teleported to (%.0f, %.0f).",
            site.type, site.centerX, site.topEstimate, site.centerZ, site.reach, viewX, viewZ
        )), false);
        return 1;
    }

    private static int gotoPlainsBig(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        org.daylight.sonariaworld.common.worldgen.PlainsField field =
            new org.daylight.sonariaworld.common.worldgen.PlainsField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        org.daylight.sonariaworld.common.worldgen.PlainsField.FormationSite site =
            field.nearestBigFormation(player.getBlockX(), player.getBlockZ(), radius);
        if (site == null) {
            source.sendFailure(Component.literal("No large Plains massif found within " + radius + " mega cells"));
            return 0;
        }
        double angle = 0.65;
        double distance = site.reach * 1.18 + 15.0;
        double viewX = site.centerX + Math.cos(angle) * distance;
        double viewZ = site.centerZ + Math.sin(angle) * distance;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yaw = (float) Math.toDegrees(Math.atan2(site.centerZ - viewZ, site.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, Math.max(ground + 5, 88), viewZ, java.util.Set.of(), yaw, 14.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest large Plains massif type=%d at (%.0f, top y~%d, %.0f), reach=%.0f. Teleported to (%.0f, %.0f).",
            site.type, site.centerX, site.topEstimate, site.centerZ, site.reach, viewX, viewZ
        )), false);
        return 1;
    }

    private static int gotoMountains(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        org.daylight.sonariaworld.common.worldgen.MountainsField field =
            new org.daylight.sonariaworld.common.worldgen.MountainsField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        org.daylight.sonariaworld.common.worldgen.MountainsField.Site site =
            field.nearestMassif(player.getBlockX(), player.getBlockZ(), radius);
        if (site == null) {
            source.sendFailure(Component.literal("No mountain massif found within " + radius + " massif cells"));
            return 0;
        }
        double angle = 0.60;
        double distance = site.reach * 1.12 + 18.0;
        double viewX = site.centerX + Math.cos(angle) * distance;
        double viewZ = site.centerZ + Math.sin(angle) * distance;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yaw = (float) Math.toDegrees(Math.atan2(site.centerZ - viewZ, site.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, Math.max(ground + 8, 96), viewZ, java.util.Set.of(), yaw, 10.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Mountains massif type=%d at (%.0f, top y~%d, %.0f), reach=%.0f. Teleported to (%.0f, %.0f).",
            site.type, site.centerX, site.topEstimate, site.centerZ, site.reach, viewX, viewZ
        )), false);
        return 1;
    }

    private static int gotoFlowerCave(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        org.daylight.sonariaworld.common.worldgen.FlowerCaveField field =
            new org.daylight.sonariaworld.common.worldgen.FlowerCaveField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        org.daylight.sonariaworld.common.worldgen.FlowerCaveField.Complex complex =
            field.nearestComplex(player.getBlockX(), player.getBlockZ(), radius);
        if (complex == null) {
            source.sendFailure(Component.literal("No Flower Cave complex found within " + radius + " complex cells"));
            return 0;
        }
        double angle = 0.78;
        double distance = complex.reach() * 1.08 + 12.0;
        double viewX = complex.centerX - Math.cos(angle) * distance;
        double viewZ = complex.centerZ - Math.sin(angle) * distance;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yaw = (float) Math.toDegrees(Math.atan2(complex.centerZ - viewZ, complex.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, Math.max(ground + 10, complex.topEstimate + 8), viewZ,
            java.util.Set.of(), yaw, 16.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Flower Cave complex at (%.0f, top y~%d, %.0f), reach=%.0f. Teleported to (%.0f, %.0f).",
            complex.centerX, complex.topEstimate, complex.centerZ, complex.reach(), viewX, viewZ
        )), false);
        return 1;
    }

    private static int gotoFloating(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        org.daylight.sonariaworld.common.worldgen.FloatingIslandsField field =
            new org.daylight.sonariaworld.common.worldgen.FloatingIslandsField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        org.daylight.sonariaworld.common.worldgen.FloatingIslandsField.Cluster cluster =
            field.nearestCluster(player.getBlockX(), player.getBlockZ(), radius);
        if (cluster == null) {
            source.sendFailure(Component.literal("No floating island cluster found within " + radius + " island cells"));
            return 0;
        }
        org.daylight.sonariaworld.common.worldgen.FloatingIslandsField.Island chosen = cluster.islands[0];
        for (org.daylight.sonariaworld.common.worldgen.FloatingIslandsField.Island isl : cluster.islands) {
            if (isl.main) {
                chosen = isl;
                break;
            }
        }
        final org.daylight.sonariaworld.common.worldgen.FloatingIslandsField.Island main = chosen;
        double angle = 0.72;
        double distance = main.topRadius * 2.1 + 28.0;
        double viewX = main.centerX + Math.cos(angle) * distance;
        double viewZ = main.centerZ + Math.sin(angle) * distance;
        float yaw = (float) Math.toDegrees(Math.atan2(main.centerZ - viewZ, main.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, main.topY + 14.0, viewZ, java.util.Set.of(), yaw, 12.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Floating Islands cluster at (%.0f, %.0f): %d islands, %d bridges, main top y=%d. Teleported to view.",
            cluster.centerX, cluster.centerZ, cluster.islands.length, cluster.bridges.length, main.topY
        )), false);
        return 1;
    }

    private static int gotoReef(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        int borderGrid = level.getChunkSource().getGenerator() instanceof CombinedSonariaChunkGenerator
            ? AllModBiomesBiomeSource.REGION_BLOCKS : 0;
        org.daylight.sonariaworld.common.worldgen.FloatingIslandsField field =
            new org.daylight.sonariaworld.common.worldgen.FloatingIslandsField(level.getSeed(), borderGrid);
        int radius = Math.max(0, cellRadius);
        org.daylight.sonariaworld.common.worldgen.FloatingIslandsField.Reef reef =
            field.nearestReef(player.getBlockX(), player.getBlockZ(), radius);
        if (reef == null) {
            source.sendFailure(Component.literal("No reef found within " + radius + " reef cells"));
            return 0;
        }
        double angle = 0.65;
        double distance = reef.reach + 12.0;
        double viewX = reef.centerX + Math.cos(angle) * distance;
        double viewZ = reef.centerZ + Math.sin(angle) * distance;
        float yaw = (float) Math.toDegrees(Math.atan2(reef.centerZ - viewZ, reef.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, org.daylight.sonariaworld.common.worldgen.FloatingIslandsField.WATER_Y + 7.0,
            viewZ, java.util.Set.of(), yaw, 22.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest reef at (%.0f, %.0f), top y~%d, reach=%.0f. Teleported above the water.",
            reef.centerX, reef.centerZ, reef.topEstimate, reef.reach
        )), false);
        return 1;
    }

    private static int gotoRedwoodPond(CommandSourceStack source, int cellRadius)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        RedwoodsField field = new RedwoodsField(level.getSeed());
        RedwoodsField.ForestPond pond = field.nearestPond(player.getBlockX(), player.getBlockZ(),
            Math.max(0, cellRadius));
        if (pond == null) {
            source.sendFailure(Component.literal("No Redwoods pond found within " + cellRadius + " pond cells"));
            return 0;
        }
        double distance = Math.max(pond.radius, pond.radius * pond.aspect) * 1.8 + 5.0;
        double viewX = pond.centerX + distance;
        double viewZ = pond.centerZ;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            (int) Math.floor(viewX), (int) Math.floor(viewZ));
        float yaw = (float) Math.toDegrees(Math.atan2(pond.centerZ - viewZ, pond.centerX - viewX)) - 90.0F;
        player.teleportTo(level, viewX, ground + 1.0, viewZ, java.util.Set.of(), yaw, 18.0F, true);
        source.sendSuccess(() -> Component.literal(String.format(
            "Nearest Redwoods pond at (%.0f, water y=%d, %.0f), radius=%.1f. Teleported to the shore.",
            pond.centerX, pond.waterLevel, pond.centerZ, pond.radius
        )), false);
        return 1;
    }
}
