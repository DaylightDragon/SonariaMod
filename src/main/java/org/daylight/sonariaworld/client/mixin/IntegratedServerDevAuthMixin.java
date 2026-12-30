package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Development-only convenience for local multiplayer testing: dev clients have no real Minecraft session
 * (access token "0"), so a LAN/direct connection to a dev-hosted integrated server fails with "Invalid session".
 * Disable online authentication on the integrated server only outside production builds; production behaviour is
 * untouched. Dedicated dev servers already use online-mode=false via run/server.properties.
 */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerDevAuthMixin {
    @Inject(method = "initServer", at = @At("RETURN"))
    private void sonaria$allowOfflineDevClients(CallbackInfoReturnable<Boolean> cir) {
        if (!FMLEnvironment.isProduction()) {
            ((MinecraftServer) (Object) this).setUsesAuthentication(false);
        }
    }
}
