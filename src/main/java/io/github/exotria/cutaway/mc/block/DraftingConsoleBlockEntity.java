package io.github.exotria.cutaway.mc.block;

import io.github.exotria.cutaway.mc.CutawayRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Backing BlockEntity for the Drafting Console / Anchor block (Milestone 1-2 foundation;
 * will host Survival drop-routing anchor inventory and Console screen binding).
 */
public class DraftingConsoleBlockEntity extends BlockEntity {

    public DraftingConsoleBlockEntity(BlockPos pos, BlockState state) {
        super(CutawayRegistries.DRAFTING_CONSOLE_BE.get(), pos, state);
    }
}
