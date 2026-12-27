package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.movement.MovementMode;
import org.daylight.sonariaworld.common.network.NetworkIds;

public record MovementModePayload(MovementMode mode) implements CustomPacketPayload {
    public static final Type<MovementModePayload> TYPE = new Type<>(NetworkIds.id("movement_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MovementModePayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> buf.writeEnum(payload.mode()),
        buf -> new MovementModePayload(buf.readEnum(MovementMode.class))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
