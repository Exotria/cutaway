package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.compat.create.CreateClientCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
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
 * Reads the thread-safe {@code cachedState} and snapshotted {@code ModelData}, delegates render
 * layers, falls back to Create static {@code PartialModel}s for kinetic shafts/cogwheels, applies
 * {@link QuadTransformers#settingMaxEmissivity()} for fullbright readability, and wraps lookups
 * in {@code try/catch} so misbehaving modded blocks never crash the client.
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
        ModelData wrapped = extraData.get(ProxyBlockEntity.WRAPPED_MODEL_DATA_PROP);
        if (wrapped == null) {
            wrapped = ModelData.EMPTY;
        }
        try {
            BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
            BakedModel targetModel = dispatcher.getBlockModel(cached);
            List<BakedQuad> quads = targetModel.getQuads(cached, side, rand, wrapped, renderType);

            // Create kinetic blocks (shafts, cogwheels) have empty baked BlockState models because
            // they normally render via Flywheel/BER; bake their static PartialModel directly here.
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
