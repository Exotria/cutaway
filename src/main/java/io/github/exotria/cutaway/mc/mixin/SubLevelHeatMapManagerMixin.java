package io.github.exotria.cutaway.mc.mixin;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.heat.SubLevelHeatMapManager;
import io.github.exotria.cutaway.mc.sable.SableGuardRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents Sable 2.0.x from running connectivity flood-fill splits on Cutaway's air-gapped
 * ProxyView host sub-levels or frozen real target sub-levels during active editing sessions.
 */
@Mixin(value = SubLevelHeatMapManager.class, remap = false)
public abstract class SubLevelHeatMapManagerMixin {

    @Shadow
    @Final
    private ServerSubLevel subLevel;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void cutaway$suppressSplittingOnTrackedSublevels(CallbackInfo ci) {
        if (this.subLevel != null && SableGuardRegistry.isSplittingSuppressed(this.subLevel.getUniqueId())) {
            ci.cancel();
        }
    }
}
