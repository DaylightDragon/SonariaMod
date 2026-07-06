package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;
import org.jspecify.annotations.NonNull;

public record MorphRotationDistributionPayload(
        String playerId,
        float yaw,
        float pitch,
        float roll,
        float headYaw,
        float headPitch
) implements CustomPacketPayload {
    public static final Type<MorphRotationDistributionPayload> TYPE =
            new Type<>(NetworkIds.MORPH_ROTATION_UPDATE_DISTRIBUTION);

    public static final StreamCodec<RegistryFriendlyByteBuf, MorphRotationDistributionPayload> STREAM_CODEC =
            StreamCodec.of(
                    MorphRotationDistributionPayload::write,
                    MorphRotationDistributionPayload::read
            );

    private static void write(
            RegistryFriendlyByteBuf buf,
            MorphRotationDistributionPayload payload
    ) {
        buf.writeUtf(payload.playerId());
        buf.writeFloat(payload.yaw());
        buf.writeFloat(payload.pitch());
        buf.writeFloat(payload.roll());
        buf.writeFloat(payload.headYaw());
        buf.writeFloat(payload.headPitch());
    }

    private static MorphRotationDistributionPayload read(RegistryFriendlyByteBuf buf) {
        return new MorphRotationDistributionPayload(
                buf.readUtf(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat()
        );
    }

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
