package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.core.math.Obb;
import org.daylight.sonariaworld.common.network.NetworkIds;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

public record DebugHitboxPayload(int ownerId, boolean clear, List<DebugBox> boxes) implements CustomPacketPayload {
    public static final Type<DebugHitboxPayload> TYPE = new Type<>(NetworkIds.id("debug_hitbox"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DebugHitboxPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeVarInt(payload.ownerId());
            buf.writeBoolean(payload.clear());
            buf.writeVarInt(payload.boxes().size());
            for (DebugBox box : payload.boxes()) {
                buf.writeUtf(box.id());
                buf.writeByte(box.kind());
                buf.writeBoolean(box.active());
                buf.writeFloat(box.center().x);
                buf.writeFloat(box.center().y);
                buf.writeFloat(box.center().z);
                buf.writeFloat(box.rotation().x);
                buf.writeFloat(box.rotation().y);
                buf.writeFloat(box.rotation().z);
                buf.writeFloat(box.rotation().w);
                buf.writeFloat(box.halfExtents().x);
                buf.writeFloat(box.halfExtents().y);
                buf.writeFloat(box.halfExtents().z);
            }
        },
        buf -> {
            int ownerId = buf.readVarInt();
            boolean clear = buf.readBoolean();
            int count = buf.readVarInt();
            List<DebugBox> boxes = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String id = buf.readUtf();
                byte kind = buf.readByte();
                boolean active = buf.readBoolean();
                Vector3f center = new Vector3f(buf.readFloat(), buf.readFloat(), buf.readFloat());
                Quaternionf rotation = new Quaternionf(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
                Vector3f half = new Vector3f(buf.readFloat(), buf.readFloat(), buf.readFloat());
                boxes.add(new DebugBox(id, kind, active, center, rotation, half));
            }
            return new DebugHitboxPayload(ownerId, clear, boxes);
        }
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record DebugBox(String id, byte kind, boolean active, Vector3f center, Quaternionf rotation, Vector3f halfExtents) {
        public static DebugBox from(String id, byte kind, boolean active, Obb obb) {
            return new DebugBox(id, kind, active, new Vector3f(obb.center), new Quaternionf(obb.rotation), new Vector3f(obb.halfExtents));
        }
    }
}
