package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Scoped {@code canSurvive} suppression strictly inside frozen Cutaway real targets so builders
 * can place floating WIP torches, repeaters, and rails until session validation/close.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockBehaviourCanSurviveMixin {

    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
    private void cutaway$suppressSupportPopOffInFrozenTarget(
        LevelReader level,
        BlockPos pos,
        CallbackInfoReturnable<Boolean> cir
    ) {
        if (level instanceof ServerLevel serverLevel
            && CutawayRoomManager.hasAnyActiveRoom(serverLevel)
            && CutawayRoomManager.get(serverLevel).isPosInFrozenTarget(pos)) {
            cir.setReturnValue(true);
        }
    }
}
