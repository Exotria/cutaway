package io.github.exotria.cutaway.mc.network;

import io.github.exotria.cutaway.mc.CutawayMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Lightweight server-to-client beacon syncing active Cutaway rooms in the current dimension to all
 * nearby players — including outsiders who have not yet joined the room — so the client can render
 * an unmistakable external indicator explaining that a Cutaway Drafting Room is active and how to enter.
 */
public record ActiveRoomsBeaconPayload(List<RoomBeacon> rooms) implements CustomPacketPayload {

    public record RoomBeacon(
        UUID roomId,
        BlockPos realCenter,
        BlockPos proxyMin,
        BlockPos proxyMax,
        String membersLabel,
        int memberCount,
        boolean localPlayerJoined
    ) {}

    public static final Type<ActiveRoomsBeaconPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "active_rooms_beacon"));

    public static final StreamCodec<FriendlyByteBuf, ActiveRoomsBeaconPayload> STREAM_CODEC = StreamCodec.of(
        ActiveRoomsBeaconPayload::encode,
        ActiveRoomsBeaconPayload::decode
    );

    public static ActiveRoomsBeaconPayload empty() {
        return new ActiveRoomsBeaconPayload(List.of());
    }

    private static void encode(FriendlyByteBuf buf, ActiveRoomsBeaconPayload payload) {
        buf.writeVarInt(payload.rooms.size());
        for (RoomBeacon b : payload.rooms) {
            buf.writeUUID(b.roomId);
            buf.writeBlockPos(b.realCenter);
            buf.writeBlockPos(b.proxyMin);
            buf.writeBlockPos(b.proxyMax);
            buf.writeUtf(b.membersLabel == null ? "" : b.membersLabel, 64);
            buf.writeVarInt(b.memberCount);
            buf.writeBoolean(b.localPlayerJoined);
        }
    }

    private static ActiveRoomsBeaconPayload decode(FriendlyByteBuf buf) {
        int count = Math.min(32, buf.readVarInt());
        List<RoomBeacon> rooms = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            rooms.add(new RoomBeacon(
                buf.readUUID(),
                buf.readBlockPos(),
                buf.readBlockPos(),
                buf.readBlockPos(),
                buf.readUtf(64),
                buf.readVarInt(),
                buf.readBoolean()
            ));
        }
        return new ActiveRoomsBeaconPayload(rooms);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
