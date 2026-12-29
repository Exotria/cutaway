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
 * Server-to-client transient diagnostic flash packet used for:
 * <ul>
 *   <li>Auto-Glue ground-contact blocker highlights (red) or newly spawned glue boxes (green)</li>
 *   <li>Tier 2 Dry-Run 1-tick predicted changes (amber) and skipped unknown modded BEs (grey)</li>
 * </ul>
 */
public record DiagnosticFlashPayload(
    int colorRgb,
    int durationMs,
    List<BlockPos> boxMins,
    List<BlockPos> boxMaxs
) implements CustomPacketPayload {

    public static final Type<DiagnosticFlashPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "diagnostic_flash"));

    public static final StreamCodec<FriendlyByteBuf, DiagnosticFlashPayload> STREAM_CODEC = StreamCodec.of(
        DiagnosticFlashPayload::encode,
        DiagnosticFlashPayload::decode
    );

    private static void encode(FriendlyByteBuf buf, DiagnosticFlashPayload p) {
        buf.writeInt(p.colorRgb);
        buf.writeVarInt(p.durationMs);
        int n = Math.min(p.boxMins.size(), p.boxMaxs.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            buf.writeBlockPos(p.boxMins.get(i));
            buf.writeBlockPos(p.boxMaxs.get(i));
        }
    }

    private static DiagnosticFlashPayload decode(FriendlyByteBuf buf) {
        int color = buf.readInt();
        int duration = buf.readVarInt();
        int n = Math.min(512, buf.readVarInt());
        List<BlockPos> mins = new ArrayList<>(n);
        List<BlockPos> maxs = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            mins.add(buf.readBlockPos());
            maxs.add(buf.readBlockPos());
        }
        return new DiagnosticFlashPayload(color, duration, mins, maxs);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
