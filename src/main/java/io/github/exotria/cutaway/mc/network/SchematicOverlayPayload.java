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
 * Server-to-client payload carrying an active Schematic Ghost Overlay aligned to the exploded
 * {@code ProxyView}: cyan boxes for missing schematic blocks, amber for mismatched blocks
 * (Design Doc Section 2B &amp; Milestone 5).
 */
public record SchematicOverlayPayload(
    boolean active,
    String schematicName,
    float completionPercent,
    List<BlockPos> missingProxyCoords,
    List<BlockPos> mismatchedProxyCoords
) implements CustomPacketPayload {

    public static final Type<SchematicOverlayPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "schematic_overlay"));

    public static final StreamCodec<FriendlyByteBuf, SchematicOverlayPayload> STREAM_CODEC = StreamCodec.of(
        SchematicOverlayPayload::encode,
        SchematicOverlayPayload::decode
    );

    public static SchematicOverlayPayload cleared() {
        return new SchematicOverlayPayload(false, "", 0f, List.of(), List.of());
    }

    private static void encode(FriendlyByteBuf buf, SchematicOverlayPayload p) {
        buf.writeBoolean(p.active);
        buf.writeUtf(p.schematicName == null ? "" : p.schematicName, 96);
        buf.writeFloat(p.completionPercent);
        writePosList(buf, p.missingProxyCoords);
        writePosList(buf, p.mismatchedProxyCoords);
    }

    private static SchematicOverlayPayload decode(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        String name = buf.readUtf(96);
        float pct = buf.readFloat();
        List<BlockPos> missing = readPosList(buf);
        List<BlockPos> mismatched = readPosList(buf);
        return new SchematicOverlayPayload(active, name, pct, missing, mismatched);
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
