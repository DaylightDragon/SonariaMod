package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.creature.pose.ProceduralPoseState;
import org.daylight.sonariaworld.common.network.NetworkIds;

/** Server-authoritative smoothed procedural pose for visual rendering of a creature/morphed player. */
public record SecondaryPosePayload(int entityId, float steer, float lookYawDeg, float lookPitchDeg)
    implements CustomPacketPayload {
    public static final Type<SecondaryPosePayload> TYPE = new Type<>(NetworkIds.id("secondary_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SecondaryPosePayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeVarInt(payload.entityId());
            buf.writeFloat(payload.steer());
            buf.writeFloat(payload.lookYawDeg());
            buf.writeFloat(payload.lookPitchDeg());
        },
        buf -> new SecondaryPosePayload(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat())
    );

    public ProceduralPoseState state() {
        return new ProceduralPoseState(steer, lookYawDeg, lookPitchDeg);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
