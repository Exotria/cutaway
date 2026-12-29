package io.github.exotria.cutaway.mc.block;

import io.github.exotria.cutaway.mc.CutawayRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

/**
 * Backing BlockEntity for the Drafting Console / Anchor block.
 * Hosts a 27-slot Survival drop-routing anchor inventory so popped invalid blocks or mined items
 * collect safely in the nearby Drafting Console first before overflowing to the player
 * (Design Doc Section 7D / Milestone 4).
 */
public class DraftingConsoleBlockEntity extends BlockEntity {

    private final SimpleContainer anchorInventory = new SimpleContainer(27);

    public DraftingConsoleBlockEntity(BlockPos pos, BlockState state) {
        super(CutawayRegistries.DRAFTING_CONSOLE_BE.get(), pos, state);
    }

    public SimpleContainer getAnchorInventory() {
        return anchorInventory;
    }

    /**
     * Attempts to insert {@code stack} into the anchor chest, returning any leftover remainder.
     */
    public ItemStack insertDrop(ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack remainder = anchorInventory.addItem(stack.copy());
        if (remainder.getCount() != stack.getCount()) {
            setChanged();
        }
        return remainder;
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        NonNullList<ItemStack> items = NonNullList.withSize(anchorInventory.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) {
            items.set(i, anchorInventory.getItem(i));
        }
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        NonNullList<ItemStack> items = NonNullList.withSize(anchorInventory.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        for (int i = 0; i < items.size(); i++) {
            anchorInventory.setItem(i, items.get(i));
        }
    }
}
