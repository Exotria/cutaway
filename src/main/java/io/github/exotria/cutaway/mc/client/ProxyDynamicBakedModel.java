package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.core.math.DraftingFloorMath;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayTags;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.compat.create.CreateClientCompat;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.IDynamicBakedModel;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Chunk-baked {@link IDynamicBakedModel} for {@code cutaway:proxy_block}.
 * Respects per-player {@code Y-Ceiling Clip} and {@code Mechanics Only} cutaway view filters,
 * bakes Create static {@code PartialModel}s for shafts/cogwheels, applies fullbright emissivity,
 * and wraps lookups in {@code try/catch} for crash safety.
 */
public final class ProxyDynamicBakedModel implements IDynamicBakedModel {

    private static final IQuadTransformer MAX_EMISSIVE = QuadTransformers.settingMaxEmissivity();

    private final TextureAtlasSprite fallbackParticle;
    private final BakedModel fallbackCube;

    public ProxyDynamicBakedModel(TextureAtlasSprite fallbackParticle, BakedModel fallbackCube) {
        this.fallbackParticle = fallbackParticle;
        this.fallbackCube = fallbackCube;
    }

    @Override
    public @NotNull List<BakedQuad> getQuads(
        @Nullable BlockState state,
        @Nullable Direction side,
        @NotNull RandomSource rand,
        @NotNull ModelData extraData,
        @Nullable RenderType renderType
    ) {
        BlockState cached = extraData.get(ProxyBlockEntity.CACHED_STATE_PROP);
        if (cached == null || cached.isAir()) {
            return List.of();
        }
        if (isFilteredOutForLocalPlayer(cached, extraData.get(ProxyBlockEntity.TARGET_POS_PROP))) {
            return List.of();
        }
        ModelData wrapped = extraData.get(ProxyBlockEntity.WRAPPED_MODEL_DATA_PROP);
        if (wrapped == null) {
            wrapped = ModelData.EMPTY;
        }
        try {
            BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
            BakedModel targetModel = dispatcher.getBlockModel(cached);
            List<BakedQuad> quads = targetModel.getQuads(cached, side, rand, wrapped, renderType);

            if (quads.isEmpty()) {
                BakedModel kineticPartial = CreateClientCompat.resolveStaticKineticModel(cached);
                if (kineticPartial != null) {
                    quads = kineticPartial.getQuads(cached, side, rand, ModelData.EMPTY, renderType);
                }
            }

            if (CutawayConfig.CLIENT_SPEC.isLoaded() && CutawayConfig.CLIENT.fullbrightProxyQuads.get()) {
                return MAX_EMISSIVE.process(quads);
            }
            return quads;
        } catch (Throwable ignored) {
            return fallbackCube.getQuads(Blocks.GLASS.defaultBlockState(), side, rand, ModelData.EMPTY, renderType);
        }
    }

    @Override
    public @NotNull ChunkRenderTypeSet getRenderTypes(
        @NotNull BlockState state,
        @NotNull RandomSource rand,
        @NotNull ModelData data
    ) {
        BlockState cached = data.get(ProxyBlockEntity.CACHED_STATE_PROP);
        if (cached == null || cached.isAir()) {
            return ChunkRenderTypeSet.none();
        }
        if (isFilteredOutForLocalPlayer(cached, data.get(ProxyBlockEntity.TARGET_POS_PROP))) {
            return ChunkRenderTypeSet.none();
        }
        if (cached.getRenderShape() == net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED) {
            return ChunkRenderTypeSet.none();
        }
        ModelData wrapped = data.get(ProxyBlockEntity.WRAPPED_MODEL_DATA_PROP);
        if (wrapped == null) {
            wrapped = ModelData.EMPTY;
        }
        try {
            BakedModel kineticPartial = CreateClientCompat.resolveStaticKineticModel(cached);
            if (kineticPartial != null) {
                return ChunkRenderTypeSet.of(RenderType.cutoutMipped());
            }
            BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
            return dispatcher.getBlockModel(cached).getRenderTypes(cached, rand, wrapped);
        } catch (Throwable ignored) {
            return ChunkRenderTypeSet.of(RenderType.translucent());
        }
    }

    static boolean isFilteredOutForLocalPlayer(BlockState cached, @Nullable BlockPos targetPos) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        if (!snap.hasRoom()) {
            return false;
        }
        if ("MECHANICS_ONLY".equals(snap.viewFilterLabel()) && cached.is(CutawayTags.HULL_DECORATIVE)) {
            return true;
        }
        if (snap.hasCeilingClip() && targetPos != null) {
            int approxProxyY = targetPos.getY() * Math.max(1, snap.strideY());
            if (DraftingFloorMath.isHiddenByCeilingClip(approxProxyY, snap.draftingFloorY(), snap.ceilingClipOffset())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean useAmbientOcclusion() {
        return false;
    }

    @Override
    public boolean isGui3d() {
        return true;
    }

    @Override
    public boolean usesBlockLight() {
        return true;
    }

    @Override
    public boolean isCustomRenderer() {
        return false;
    }

    @Override
    public @NotNull TextureAtlasSprite getParticleIcon() {
        return fallbackParticle;
    }

    @Override
    public @NotNull TextureAtlasSprite getParticleIcon(@NotNull ModelData data) {
        BlockState cached = data.get(ProxyBlockEntity.CACHED_STATE_PROP);
        if (cached != null && !cached.isAir()) {
            try {
                return Minecraft.getInstance().getBlockRenderer().getBlockModel(cached).getParticleIcon(ModelData.EMPTY);
            } catch (Throwable ignored) {
                return fallbackParticle;
            }
        }
        return fallbackParticle;
    }

    @Override
    public @NotNull ItemOverrides getOverrides() {
        return ItemOverrides.EMPTY;
    }
}
