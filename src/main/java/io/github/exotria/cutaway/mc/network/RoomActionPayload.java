package io.github.exotria.cutaway.mc.network;

import io.github.exotria.cutaway.mc.CutawayMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * Client-to-server control panel action packet covering View, Tick & Diag, Transform, and Timeline tabs.
 */
public record RoomActionPayload(Action action, long param) implements CustomPacketPayload {

    public enum Action {
        REQUEST_SYNC,
        SET_VIEW_MODE_COMPACT,
        SET_VIEW_MODE_STRIDE2,
        SET_VIEW_MODE_DECK,
        RESET_SEAMS,
        PERSONAL_UNDO,
        PERSONAL_REDO,
        COLLAPSE_ROOM,
        TOGGLE_OVERLAY_SUPPORT,
        TOGGLE_OVERLAY_GLUE,
        TOGGLE_OVERLAY_CONNECTORS,
        TOGGLE_OVERLAY_COM,
        ROTATE_SELECTION_Y_CW,
        ROTATE_SELECTION_Y_CCW,
        ROTATE_SELECTION_X_CW,
        ROTATE_SELECTION_Z_CW,
        MIRROR_SELECTION_X,
        MIRROR_SELECTION_Z,
        STEP_TICK_1,
        STEP_TICK_10,
        TOGGLE_LIVE_TICK,
        REVERT_ENTRY,
        REDO_ENTRY,
        CLEAR_SELECTION,
        TOGGLE_DRAFTING_FLOOR,
        FLOOR_UP,
        FLOOR_DOWN,
        TOGGLE_CEILING_CLIP,
        CEILING_UP,
        CEILING_DOWN,
        CYCLE_VIEW_FILTER,
        TOGGLE_DIM_UNSELECTED,
        TOGGLE_HINGE_PIVOT,
        TOGGLE_SYMMETRY_PLANE,
        SELECT_Y_SLICE,
        SELECT_CONNECTED,
        EXPORT_BLUEPRINT,
        PING_TWIN,
        // Milestone 4 additions: Allowlisted Dry-Run 1t & Recursive Floating Auto-Glue
        RUN_DRY_RUN_1T,
        RUN_AUTO_GLUE,
        // Milestone 5 additions: Schematic Ghost Overlay loader
        LOAD_LATEST_OVERLAY,
        CLEAR_OVERLAY,
        // Proxy positioning controls
        SHIFT_PROXY_POS_X,
        SHIFT_PROXY_NEG_X,
        SHIFT_PROXY_POS_Y,
        SHIFT_PROXY_NEG_Y,
        SHIFT_PROXY_POS_Z,
        SHIFT_PROXY_NEG_Z,
        RELOCATE_PROXY_AUTO
    }

    public static final Type<RoomActionPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "room_action"));

    private static final StreamCodec<ByteBuf, Action> ACTION_CODEC =
        ByteBufCodecs.idMapper(i -> Action.values()[Math.floorMod(i, Action.values().length)], Enum::ordinal);

    public static final StreamCodec<ByteBuf, RoomActionPayload> STREAM_CODEC = StreamCodec.composite(
        ACTION_CODEC, RoomActionPayload::action,
        ByteBufCodecs.VAR_LONG, RoomActionPayload::param,
        RoomActionPayload::new
    );

    public RoomActionPayload(Action action) {
        this(action, 0L);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
