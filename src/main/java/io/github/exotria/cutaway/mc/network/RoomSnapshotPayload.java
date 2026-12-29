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

/**
 * Server-to-client snapshot syncing active CutawayRoom status, per-player virtual Drafting Floor
 * and Y-Ceiling Clip, view filters, dual-model selection highlights, Tier 1 support warnings,
 * and rich Timeline rows (including hover-to-highlight footprints & transform arrow vectors).
 */
public record RoomSnapshotPayload(
    boolean openScreen,
    boolean hasRoom,
    String roomState,
    String viewModeLabel,
    String tickModeLabel,
    int strideX,
    int strideY,
    int strideZ,
    int openSeamsCount,
    int overlayMask,
    int selectionColor,
    boolean hasDraftingFloor,
    int draftingFloorY,
    boolean hasCeilingClip,
    int ceilingClipOffset,
    String viewFilterLabel,
    boolean dimUnselected,
    boolean useHingePivot,
    boolean symmetryEnabled,
    BlockPos proxyBoundsMin,
    BlockPos proxyBoundsMax,
    List<BlockPos> selectedRealCoords,
    List<BlockPos> selectedProxyCoords,
    List<BlockPos> invalidRealCoords,
    List<BlockPos> invalidProxyCoords,
    List<TimelineRow> timelineRows
) implements CustomPacketPayload {

    public record TimelineRow(
        long entryId,
        String kind,
        String state,
        String actorName,
        int actorColor,
        String summary,
        String revertedBy,
        boolean canRevert,
        boolean canRedo,
        String visualOpType,
        BlockPos visualDeltaOrPivot,
        int visualAxisOrdinal,
        int visualQuarterTurns,
        List<BlockPos> footprintProxyCoords
    ) {}

    public static final Type<RoomSnapshotPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "room_snapshot"));

    public static final StreamCodec<FriendlyByteBuf, RoomSnapshotPayload> STREAM_CODEC = StreamCodec.of(
        RoomSnapshotPayload::encode,
        RoomSnapshotPayload::decode
    );

    public static RoomSnapshotPayload empty(boolean openScreen) {
        return new RoomSnapshotPayload(
            openScreen, false, "NONE", "NONE", "PAUSED",
            1, 1, 1, 0, 0, 0x3BA7FF,
            false, 64, false, 4, "ALL", false, false, false,
            BlockPos.ZERO, BlockPos.ZERO,
            List.of(), List.of(), List.of(), List.of(), List.of()
        );
    }

    private static void encode(FriendlyByteBuf buf, RoomSnapshotPayload p) {
        buf.writeBoolean(p.openScreen);
        buf.writeBoolean(p.hasRoom);
        buf.writeUtf(p.roomState, 32);
        buf.writeUtf(p.viewModeLabel, 32);
        buf.writeUtf(p.tickModeLabel, 32);
        buf.writeVarInt(p.strideX);
        buf.writeVarInt(p.strideY);
        buf.writeVarInt(p.strideZ);
        buf.writeVarInt(p.openSeamsCount);
        buf.writeVarInt(p.overlayMask);
        buf.writeInt(p.selectionColor);
        buf.writeBoolean(p.hasDraftingFloor);
        buf.writeVarInt(p.draftingFloorY);
        buf.writeBoolean(p.hasCeilingClip);
        buf.writeVarInt(p.ceilingClipOffset);
        buf.writeUtf(p.viewFilterLabel, 24);
        buf.writeBoolean(p.dimUnselected);
        buf.writeBoolean(p.useHingePivot);
        buf.writeBoolean(p.symmetryEnabled);
        buf.writeBlockPos(p.proxyBoundsMin);
        buf.writeBlockPos(p.proxyBoundsMax);
        writePosList(buf, p.selectedRealCoords);
        writePosList(buf, p.selectedProxyCoords);
        writePosList(buf, p.invalidRealCoords);
        writePosList(buf, p.invalidProxyCoords);
        buf.writeVarInt(p.timelineRows.size());
        for (TimelineRow r : p.timelineRows) {
            buf.writeVarLong(r.entryId);
            buf.writeUtf(r.kind, 24);
            buf.writeUtf(r.state, 24);
            buf.writeUtf(r.actorName, 48);
            buf.writeInt(r.actorColor);
            buf.writeUtf(r.summary, 128);
            buf.writeUtf(r.revertedBy == null ? "" : r.revertedBy, 48);
            buf.writeBoolean(r.canRevert);
            buf.writeBoolean(r.canRedo);
            buf.writeUtf(r.visualOpType == null ? "NONE" : r.visualOpType, 16);
            buf.writeBlockPos(r.visualDeltaOrPivot == null ? BlockPos.ZERO : r.visualDeltaOrPivot);
            buf.writeVarInt(r.visualAxisOrdinal);
            buf.writeVarInt(r.visualQuarterTurns);
            writePosList(buf, r.footprintProxyCoords == null ? List.of() : r.footprintProxyCoords);
        }
    }

    private static RoomSnapshotPayload decode(FriendlyByteBuf buf) {
        boolean openScreen = buf.readBoolean();
        boolean hasRoom = buf.readBoolean();
        String roomState = buf.readUtf(32);
        String viewModeLabel = buf.readUtf(32);
        String tickModeLabel = buf.readUtf(32);
        int sx = buf.readVarInt();
        int sy = buf.readVarInt();
        int sz = buf.readVarInt();
        int openSeams = buf.readVarInt();
        int overlayMask = buf.readVarInt();
        int selColor = buf.readInt();
        boolean hasFloor = buf.readBoolean();
        int floorY = buf.readVarInt();
        boolean hasClip = buf.readBoolean();
        int clipOff = buf.readVarInt();
        String filterLabel = buf.readUtf(24);
        boolean dimUnsel = buf.readBoolean();
        boolean hinge = buf.readBoolean();
        boolean sym = buf.readBoolean();
        BlockPos minB = buf.readBlockPos();
        BlockPos maxB = buf.readBlockPos();
        List<BlockPos> selReal = readPosList(buf);
        List<BlockPos> selProxy = readPosList(buf);
        List<BlockPos> invReal = readPosList(buf);
        List<BlockPos> invProxy = readPosList(buf);
        int rowCount = Math.min(200, buf.readVarInt());
        List<TimelineRow> rows = new ArrayList<>(rowCount);
        for (int i = 0; i < rowCount; i++) {
            rows.add(new TimelineRow(
                buf.readVarLong(),
                buf.readUtf(24),
                buf.readUtf(24),
                buf.readUtf(48),
                buf.readInt(),
                buf.readUtf(128),
                buf.readUtf(48),
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readUtf(16),
                buf.readBlockPos(),
                buf.readVarInt(),
                buf.readVarInt(),
                readPosList(buf)
            ));
        }
        return new RoomSnapshotPayload(
            openScreen, hasRoom, roomState, viewModeLabel, tickModeLabel,
            sx, sy, sz, openSeams, overlayMask, selColor,
            hasFloor, floorY, hasClip, clipOff, filterLabel, dimUnsel, hinge, sym,
            minB, maxB,
            selReal, selProxy, invReal, invProxy, rows
        );
    }

    private static void writePosList(FriendlyByteBuf buf, List<BlockPos> list) {
        buf.writeVarInt(list.size());
        for (BlockPos pos : list) {
            buf.writeBlockPos(pos);
        }
    }

    private static List<BlockPos> readPosList(FriendlyByteBuf buf) {
        int n = Math.min(8192, buf.readVarInt());
        List<BlockPos> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(buf.readBlockPos());
        }
        return out;
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
