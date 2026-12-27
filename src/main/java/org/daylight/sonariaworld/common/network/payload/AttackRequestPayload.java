package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

public record AttackRequestPayload() implements CustomPacketPayload {
    public static final Type<AttackRequestPayload> TYPE = new Type<>(NetworkIds.id("attack_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AttackRequestPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
        },
        buf -> new AttackRequestPayload()
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
