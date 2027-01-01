package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;
import org.daylight.sonariaworld.common.player.SessionPhase;

import java.util.UUID;

/** Server-to-client snapshot of the front-end flow and the first creature slot. */
public record SessionFlowPayload(
    SessionPhase phase,
    boolean setupRequired,
    String message,
    SlotView slot
) implements CustomPacketPayload {
    public static final Type<SessionFlowPayload> TYPE = new Type<>(NetworkIds.id("session_flow"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SessionFlowPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeEnum(payload.phase());
            buf.writeBoolean(payload.setupRequired());
            buf.writeUtf(payload.message() == null ? "" : payload.message());
            SlotView slot = payload.slot();
            buf.writeBoolean(slot.present());
            if (slot.present()) {
                buf.writeUUID(slot.id());
                buf.writeUtf(slot.species());
                buf.writeVarInt(slot.health());
                buf.writeVarInt(slot.maxHealth());
                buf.writeVarInt(slot.stamina());
                buf.writeVarInt(slot.maxStamina());
                buf.writeLong(slot.createdAt());
            }
        },
        buf -> {
            SessionPhase phase = buf.readEnum(SessionPhase.class);
            boolean setupRequired = buf.readBoolean();
            String message = buf.readUtf();
            SlotView slot;
            if (buf.readBoolean()) {
                slot = new SlotView(
                    true,
                    buf.readUUID(),
                    buf.readUtf(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readLong()
                );
            } else {
                slot = SlotView.empty();
            }
            return new SessionFlowPayload(phase, setupRequired, message, slot);
        }
    );

    public SessionFlowPayload {
        message = message == null ? "" : message;
        slot = slot == null ? SlotView.empty() : slot;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record SlotView(
        boolean present,
        UUID id,
        String species,
        int health,
        int maxHealth,
        int stamina,
        int maxStamina,
        long createdAt
    ) {
        private static final UUID ZERO_UUID = new UUID(0L, 0L);

        public static SlotView empty() {
            return new SlotView(false, ZERO_UUID, "", 0, 0, 0, 0, 0L);
        }
    }
}
