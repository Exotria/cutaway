package io.github.exotria.cutaway.mc.block;

import io.github.exotria.cutaway.mc.CutawayRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Lightweight, non-ticking BlockEntity backing each {@code cutaway:proxy_block}.
 * Stores a thread-safe cached {@link VoxelShape} and snapshotted {@link ModelData} so Sodium/Embeddium
 * worker threads never touch mutable real-level BlockEntities during chunk meshing.
 */
public class ProxyBlockEntity extends BlockEntity {

    public static final ModelProperty<BlockState> CACHED_STATE_PROP = new ModelProperty<>();
    public static final ModelProperty<ModelData> WRAPPED_MODEL_DATA_PROP = new ModelProperty<>();
    public static final ModelProperty<BlockPos> TARGET_POS_PROP = new ModelProperty<>();

    private static final VoxelShape FALLBACK_SHAPE = Block.box(2, 2, 2, 14, 14, 14);

    @Nullable
    private UUID targetSublevelId;
    private BlockPos targetLocalPos = BlockPos.ZERO;
    private BlockState cachedState = Blocks.AIR.defaultBlockState();
    private volatile VoxelShape cachedShape = FALLBACK_SHAPE;
    private volatile ModelData wrappedModelData = ModelData.EMPTY;
    @Nullable
    private transient BlockEntity clientDummyBe;
    @Nullable
    private transient BlockState clientDummyState;

    public ProxyBlockEntity(BlockPos pos, BlockState blockState) {
        super(CutawayRegistries.PROXY_BLOCK_ENTITY.get(), pos, blockState);
    }

    @Nullable
    public UUID getTargetSublevelId() {
        return targetSublevelId;
    }

    public BlockPos getTargetLocalPos() {
        return targetLocalPos;
    }

    public BlockState getCachedState() {
        return cachedState;
    }

    public VoxelShape getCachedShape() {
        return cachedShape;
    }

    @Nullable
    public BlockEntity getOrCreateClientDummyBe() {
        if (level == null || !level.isClientSide || cachedState == null || cachedState.isAir()) {
            return null;
        }
        if (clientDummyState == cachedState) {
            return clientDummyBe;
        }
        clientDummyState = cachedState;
        clientDummyBe = null;
        if (cachedState.getBlock() instanceof net.minecraft.world.level.block.EntityBlock entityBlock) {
            try {
                BlockEntity created = entityBlock.newBlockEntity(worldPosition, cachedState);
                if (created != null) {
                    created.setLevel(level);
                    clientDummyBe = created;
                }
            } catch (Throwable ignored) {
                clientDummyBe = null;
            }
        }
        return clientDummyBe;
    }

    public void setTarget(UUID sublevelId, BlockPos localPos, BlockState state) {
        this.targetSublevelId = sublevelId;
        this.targetLocalPos = localPos.immutable();
        this.cachedState = state == null ? Blocks.AIR.defaultBlockState() : state;
        this.clientDummyState = null;
        this.clientDummyBe = null;
        recomputeCachedShape();
        setChanged();
        if (level != null) {
            if (level.isClientSide) {
                requestModelDataUpdate();
            }
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    public void setWrappedModelData(ModelData data) {
        this.wrappedModelData = data == null ? ModelData.EMPTY : data;
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private void recomputeCachedShape() {
        if (cachedState == null || cachedState.isAir()) {
            this.cachedShape = FALLBACK_SHAPE;
            return;
        }
        try {
            VoxelShape shape = cachedState.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            this.cachedShape = (shape == null || shape.isEmpty()) ? FALLBACK_SHAPE : shape;
        } catch (Throwable ignored) {
            this.cachedShape = FALLBACK_SHAPE;
        }
    }

    @Override
    public @NotNull ModelData getModelData() {
        return ModelData.builder()
            .with(CACHED_STATE_PROP, cachedState)
            .with(WRAPPED_MODEL_DATA_PROP, wrappedModelData)
            .with(TARGET_POS_PROP, targetLocalPos)
            .build();
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (targetSublevelId != null) {
            tag.putUUID("TargetSublevel", targetSublevelId);
        }
        tag.putInt("TargetX", targetLocalPos.getX());
        tag.putInt("TargetY", targetLocalPos.getY());
        tag.putInt("TargetZ", targetLocalPos.getZ());
        tag.put("CachedState", NbtUtils.writeBlockState(cachedState));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide && !cachedState.isAir()) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("TargetSublevel")) {
            this.targetSublevelId = tag.getUUID("TargetSublevel");
        }
        this.targetLocalPos = new BlockPos(tag.getInt("TargetX"), tag.getInt("TargetY"), tag.getInt("TargetZ"));
        if (tag.contains("CachedState")) {
            this.cachedState = NbtUtils.readBlockState(
                registries.lookupOrThrow(Registries.BLOCK),
                tag.getCompound("CachedState")
            );
            this.clientDummyState = null;
            this.clientDummyBe = null;
        }
        recomputeCachedShape();
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(@NotNull HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public static VoxelShape fallbackShape() {
        return FALLBACK_SHAPE;
    }

    public static VoxelShape emptyShape() {
        return Shapes.empty();
    }
}
