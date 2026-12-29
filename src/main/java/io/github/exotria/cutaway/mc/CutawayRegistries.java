package io.github.exotria.cutaway.mc;

import io.github.exotria.cutaway.mc.block.DraftingConsoleBlock;
import io.github.exotria.cutaway.mc.block.DraftingConsoleBlockEntity;
import io.github.exotria.cutaway.mc.block.ProxyAnchorBlock;
import io.github.exotria.cutaway.mc.block.ProxyBlock;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.item.DraftingMultitoolItem;
import io.github.exotria.cutaway.mc.item.MultitoolMode;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Central NeoForge DeferredRegister declarations for Cutaway blocks, items, block entities,
 * data components, and creative tab.
 */
public final class CutawayRegistries {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CutawayMod.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CutawayMod.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CutawayMod.MOD_ID);
    public static final DeferredRegister<DataComponentType<?>> DATA_COMPONENTS =
        DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, CutawayMod.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
        DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CutawayMod.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<MultitoolMode>> MULTITOOL_MODE =
        DATA_COMPONENTS.register("multitool_mode", () -> DataComponentType.<MultitoolMode>builder()
            .persistent(MultitoolMode.CODEC)
            .networkSynchronized(MultitoolMode.STREAM_CODEC)
            .build());

    public static final DeferredBlock<ProxyBlock> PROXY_BLOCK = BLOCKS.register(
        "proxy_block",
        () -> new ProxyBlock(BlockBehaviour.Properties.of()
            .noOcclusion()
            .noCollission()
            .dynamicShape()
            .strength(1.0f, 3600000.0f)
            .isSuffocating((state, level, pos) -> false)
            .isViewBlocking((state, level, pos) -> false))
    );

    public static final DeferredBlock<ProxyAnchorBlock> PROXY_ANCHOR = BLOCKS.register(
        "proxy_anchor",
        () -> new ProxyAnchorBlock(BlockBehaviour.Properties.of()
            .noOcclusion()
            .dynamicShape()
            .strength(-1.0f, 3600000.0f)
            .noLootTable()
            .isSuffocating((state, level, pos) -> false)
            .isViewBlocking((state, level, pos) -> false))
    );

    public static final DeferredBlock<DraftingConsoleBlock> DRAFTING_CONSOLE = BLOCKS.register(
        "drafting_console",
        () -> new DraftingConsoleBlock(BlockBehaviour.Properties.of()
            .strength(2.5f)
            .sound(SoundType.WOOD)
            .noOcclusion())
    );

    public static final DeferredItem<BlockItem> DRAFTING_CONSOLE_ITEM = ITEMS.registerSimpleBlockItem(
        "drafting_console",
        DRAFTING_CONSOLE
    );

    public static final DeferredItem<DraftingMultitoolItem> DRAFTING_MULTITOOL = ITEMS.register(
        "drafting_multitool",
        () -> new DraftingMultitoolItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<io.github.exotria.cutaway.mc.item.RecursiveHoneyGlueItem> RECURSIVE_HONEY_GLUE = ITEMS.register(
        "recursive_honey_glue",
        () -> new io.github.exotria.cutaway.mc.item.RecursiveHoneyGlueItem(new Item.Properties().stacksTo(1).durability(256))
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ProxyBlockEntity>> PROXY_BLOCK_ENTITY =
        BLOCK_ENTITIES.register(
            "proxy_block",
            () -> BlockEntityType.Builder.of(ProxyBlockEntity::new, PROXY_BLOCK.get()).build(null)
        );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DraftingConsoleBlockEntity>> DRAFTING_CONSOLE_BE =
        BLOCK_ENTITIES.register(
            "drafting_console",
            () -> BlockEntityType.Builder.of(DraftingConsoleBlockEntity::new, DRAFTING_CONSOLE.get()).build(null)
        );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CUTAWAY_TAB = CREATIVE_TABS.register(
        "cutaway",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.cutaway"))
            .icon(() -> new ItemStack(DRAFTING_MULTITOOL.get()))
            .displayItems((params, output) -> {
                output.accept(DRAFTING_MULTITOOL.get());
                output.accept(RECURSIVE_HONEY_GLUE.get());
                output.accept(DRAFTING_CONSOLE_ITEM.get());
            })
            .build()
    );

    private CutawayRegistries() {}

    public static void register(IEventBus modBus) {
        DATA_COMPONENTS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        CREATIVE_TABS.register(modBus);
    }
}
