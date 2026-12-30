package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

/** Client request to toggle between TANK and HYBRID when one of those modes is currently active. */
public record ToggleMovementModePayload() implements CustomPacketPayload {
    public static final Type<ToggleMovementModePayload> TYPE = new Type<>(NetworkIds.id("toggle_movement_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ToggleMovementModePayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
        },
        buf -> new ToggleMovementModePayload()
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
