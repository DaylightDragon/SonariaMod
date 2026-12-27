package org.daylight.sonariaworld.neoforge.commands;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.daylight.sonariaworld.common.creature.CreatureBearer;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.creature.CreatureRuntime;
import org.daylight.sonariaworld.common.creature.CreatureRuntimeManager;
import org.daylight.sonariaworld.common.entity.OlatuaEntity;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.network.payload.TriggerAnimationPayload;
import org.daylight.sonariaworld.common.player.PlayerMorphService;
import org.daylight.sonariaworld.common.player.PlayerProfile;
import org.daylight.sonariaworld.common.player.PlayerProfileService;
import org.daylight.sonariaworld.common.player.SessionPhase;
import org.daylight.sonariaworld.common.player.SessionService;
import org.daylight.sonariaworld.common.player.SpawnService;
import org.daylight.sonariaworld.common.registry.EntityRegistry;
import org.daylight.sonariaworld.neoforge.debug.DebugHitboxService;

public final class SonariaCommands {
    private SonariaCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(
            Commands.literal("sonaria")
                .requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.literal("morph")
                    .then(Commands.argument("species", StringArgument.word())
                        .executes(ctx -> morph(ctx.getSource(), StringArgument.getString(ctx, "species"), 0))
                        .then(Commands.argument("variant", IntegerArgument.integer())
                            .executes(ctx -> morph(ctx.getSource(),
                                StringArgument.getString(ctx, "species"),
                                IntegerArgument.getInteger(ctx, "variant"))))))
                .then(Commands.literal("unmorph").executes(ctx -> unmorph(ctx.getSource())))
                .then(Commands.literal("attack").executes(ctx -> attack(ctx.getSource())))
                .then(Commands.literal("mode")
                    .then(Commands.literal("vanilla").executes(ctx -> mode(ctx.getSource(), MovementMode.VANILLA_LIKE)))
                    .then(Commands.literal("tank").executes(ctx -> mode(ctx.getSource(), MovementMode.TANK))))
                .then(Commands.literal("anim")
                    .then(Commands.argument("clip", StringArgument.word())
                        .executes(ctx -> playAnimation(ctx.getSource(), StringArgument.getString(ctx, "clip")))))
                .then(Commands.literal("debug")
                    .then(Commands.literal("hitboxes").executes(ctx -> toggleHitboxes(ctx.getSource())))
                    .then(Commands.literal("runtime").executes(ctx -> runtimeInfo(ctx.getSource())))
                    .then(Commands.literal("selftest").executes(ctx -> selfTest(ctx.getSource()))))
                .then(Commands.literal("profile")
                    .then(Commands.literal("species")
                        .then(Commands.argument("species", StringArgument.word())
                            .executes(ctx -> setProfileSpecies(ctx.getSource(), StringArgument.getString(ctx, "species")))))
                    .then(Commands.literal("variant")
                        .then(Commands.argument("variant", IntegerArgument.integer())
                            .executes(ctx -> setProfileVariant(ctx.getSource(), IntegerArgument.getInteger(ctx, "variant")))))
                    .then(Commands.literal("skin")
                        .then(Commands.argument("skin", StringArgument.word())
                            .executes(ctx -> setProfileSkin(ctx.getSource(), StringArgument.getString(ctx, "skin")))))
                    .then(Commands.literal("stat")
                        .then(Commands.argument("key", StringArgument.word())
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
                            .executes(ctx -> spawnMob(ctx.getSource(), StringArgument.getString(ctx, "species"))))))
        );
    }

    private static ServerPlayer player(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return source.getPlayerOrException();
    }

    private static int morph(CommandSourceStack source, String species, int variant) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        if (!CreatureDefinitions.get(species).isPresent()) {
            source.sendFailure(Component.literal("Unknown species: " + species));
            return 0;
        }
        PlayerMorphService.setMorph(player, species, variant);
        CreatureRuntimeManager.getOrCreate(player, CreatureDefinitions.getOrThrow(species));
        source.sendSuccess(() -> Component.literal("Morphed into " + species + " (variant " + variant + ")"), false);
        return 1;
    }

    private static int unmorph(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = player(source);
        PlayerMorphService.unmorph(player);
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
            source.sendFailure(Component.literal("This species has no attack animation"));
            return 0;
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
            new TriggerAnimationPayload(player.getId(), runtime.definition().attackAnimation()));
        source.sendSuccess(() -> Component.literal("Attack started: " + runtime.definition().attackAnimation()), false);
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
            source.sendFailure(Component.literal("Unknown clip: " + clip));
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

    private static int setProfileSpecies(CommandSourceStack source, String species) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (CreatureDefinitions.get(species).isEmpty()) {
            source.sendFailure(Component.literal("Unknown species: " + species));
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
        PlayerProfileService.get(player(source)).setStat(key, value);
        source.sendSuccess(() -> Component.literal("Stat " + key + " = " + value), false);
        return 1;
    }

    private static int showProfile(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlayerProfile profile = PlayerProfileService.get(player(source));
        source.sendSuccess(() -> Component.literal(
            "Profile: species=" + profile.species()
                + " variant=" + profile.variant()
                + " skin=" + profile.skin()
                + " stats=" + profile.stats()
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
            source.sendFailure(Component.literal("Unknown species: " + species));
            return 0;
        }
        ServerPlayer player = player(source);
        ServerLevel level = player.level();
        if ("olatua".equals(species)) {
            OlatuaEntity entity = new OlatuaEntity(EntityRegistry.OLATUA.get(), level);
            entity.setPos(player.getX() + 2.0, player.getY(), player.getZ());
            level.addFreshEntity(entity);
            source.sendSuccess(() -> Component.literal("Spawned olatua (" + entity.getId() + ")"), false);
            return 1;
        }
        return 0;
    }
}


