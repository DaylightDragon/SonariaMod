package org.daylight.sonariaworld.common.mixin;

import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.ModOptions;
import org.daylight.sonariaworld.common.mixinrelated.IdHolder;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
public class PlayerIdHolderMixin implements IdHolder {
    @Override
    public String sonaria$getId() {
        Player player = (Player)(Object) this;
        switch (ModOptions.getPlayerIdType()) {
            case UUID -> {
                return player.getStringUUID();
            }
            case USERNAME -> {
                return player.getGameProfile().name();
            }
            default -> {
                return null;
            }
        }
    }
}
