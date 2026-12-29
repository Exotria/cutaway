package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Grants a configurable scoped survival reach multiplier strictly when interacting with
 * {@code cutaway:proxy_block} so stride=2 air gaps don't halve effective building reach
 * (Design Doc Section 7D).
 */
@Mixin(Player.class)
public abstract class PlayerProxyReachMixin {

    @Shadow
    public abstract double blockInteractionRange();

    @Inject(method = "canInteractWithBlock", at = @At("HEAD"), cancellable = true)
    private void cutaway$scopedProxyReach(BlockPos pos, double distance, CallbackInfoReturnable<Boolean> cir) {
        Player self = (Player) (Object) this;
        if (self.level().isLoaded(pos) && self.level().getBlockState(pos).is(CutawayRegistries.PROXY_BLOCK.get())) {
            double multiplier = CutawayConfig.SERVER_SPEC.isLoaded()
                ? CutawayConfig.SERVER.proxyReachMultiplier.get()
                : 1.85;
            double boostedRange = this.blockInteractionRange() * multiplier + distance;
            boolean inRange = new AABB(pos).distanceToSqr(self.getEyePosition()) < boostedRange * boostedRange;
            cir.setReturnValue(inRange);
        }
    }
}
