package io.github.exotria.cutaway.mc.compat.create;

import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.kinetics.simpleRelays.ShaftBlock;
import com.simibubi.create.content.kinetics.steamEngine.PoweredShaftBlock;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Client-only Create 6.0.10 rendering helper that resolves static Flywheel {@code PartialModel}s
 * for kinetic blocks whose static {@code BlockState} model is empty (e.g. shafts and cogwheels),
 * baking them directly into proxy chunk meshes with zero per-frame BER cost.
 */
public final class CreateClientCompat {

    private CreateClientCompat() {}

    @Nullable
    public static BakedModel resolveStaticKineticModel(BlockState state) {
        if (!CreateCompat.isLoaded() || state == null || state.isAir()) {
            return null;
        }
        return Impl.resolve(state);
    }

    private static final class Impl {
        @Nullable
        static BakedModel resolve(BlockState state) {
            try {
                Block block = state.getBlock();
                if (block instanceof PoweredShaftBlock) {
                    return AllPartialModels.POWERED_SHAFT.get();
                }
                if (block instanceof ShaftBlock) {
                    return AllPartialModels.SHAFT.get();
                }
                if (block instanceof CogWheelBlock cog) {
                    return cog.isLargeCog()
                        ? AllPartialModels.SHAFTLESS_LARGE_COGWHEEL.get()
                        : AllPartialModels.COGWHEEL.get();
                }
            } catch (Throwable ignored) {
                return null;
            }
            return null;
        }
    }
}
