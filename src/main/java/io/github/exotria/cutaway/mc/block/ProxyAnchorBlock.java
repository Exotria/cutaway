package io.github.exotria.cutaway.mc.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

/**
 * Invisible, non-targetable physics anchor block placed at a reserved plot coordinate inside each
 * Cutaway ProxyView sub-level.
 *
 * <p>Sable 2.0.7 treats blocks whose {@link CollisionContext#empty()} collision shape is empty as
 * zero-mass non-solid blocks and immediately purges any sub-level whose mass tracker is invalid.
 * Returning a tiny non-empty shape for {@link CollisionContext#empty()} gives the proxy host
 * permanent non-zero mass and a fixed center of mass, while returning {@link Shapes#empty()} for
 * entity collisions keeps the proxy space completely pass-through.
 */
public class ProxyAnchorBlock extends Block {

    private static final VoxelShape PHYSICS_ANCHOR_SHAPE = Block.box(7.0, 7.0, 7.0, 9.0, 9.0, 9.0);

    public ProxyAnchorBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull RenderShape getRenderShape(@NotNull BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public @NotNull VoxelShape getShape(
        @NotNull BlockState state,
        @NotNull BlockGetter level,
        @NotNull BlockPos pos,
        @NotNull CollisionContext context
    ) {
        return Shapes.empty();
    }

    @Override
    public @NotNull VoxelShape getCollisionShape(
        @NotNull BlockState state,
        @NotNull BlockGetter level,
        @NotNull BlockPos pos,
        @NotNull CollisionContext context
    ) {
        return context == CollisionContext.empty() ? PHYSICS_ANCHOR_SHAPE : Shapes.empty();
    }
}
