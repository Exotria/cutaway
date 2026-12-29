package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refreshes proxy ModelData when a real BlockEntity visually updates without changing its BlockState.
 */
@Mixin(ServerLevel.class)
public abstract class LevelSendBlockUpdatedMixin {

    @Inject(method = "sendBlockUpdated", at = @At("TAIL"))
    private void cutaway$onSendBlockUpdated(
        BlockPos pos,
        BlockState oldState,
        BlockState newState,
        int flags,
        CallbackInfo ci
    ) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (CutawayRoomManager.hasAnyActiveRoom(self)) {
            CutawayRoomManager.get(self).onRealBlockVisualUpdated(pos);
        }
    }
}
