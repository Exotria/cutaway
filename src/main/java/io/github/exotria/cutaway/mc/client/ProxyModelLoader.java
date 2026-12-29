package io.github.exotria.cutaway.mc.client;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import io.github.exotria.cutaway.mc.CutawayMod;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.geometry.IGeometryBakingContext;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry;
import org.jetbrains.annotations.NotNull;

import java.util.function.Function;

/**
 * Custom NeoForge geometry loader registered under {@code cutaway:proxy_model}.
 */
public final class ProxyModelLoader implements IGeometryLoader<ProxyModelLoader.ProxyGeometry> {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "proxy_model");
    private static final Material FALLBACK_PARTICLE = new Material(
        TextureAtlas.LOCATION_BLOCKS,
        ResourceLocation.withDefaultNamespace("block/light_blue_stained_glass")
    );
    private static final ResourceLocation FALLBACK_CUBE_MODEL =
        ResourceLocation.withDefaultNamespace("block/light_blue_stained_glass");

    @Override
    public @NotNull ProxyGeometry read(@NotNull JsonObject jsonObject, @NotNull JsonDeserializationContext context) {
        return new ProxyGeometry();
    }

    public static final class ProxyGeometry implements IUnbakedGeometry<ProxyGeometry> {
        @Override
        public @NotNull BakedModel bake(
            @NotNull IGeometryBakingContext context,
            @NotNull ModelBaker baker,
            @NotNull Function<Material, TextureAtlasSprite> spriteGetter,
            @NotNull ModelState modelState,
            @NotNull ItemOverrides overrides
        ) {
            TextureAtlasSprite particle = spriteGetter.apply(FALLBACK_PARTICLE);
            BakedModel fallbackCube = baker.bake(FALLBACK_CUBE_MODEL, modelState, spriteGetter);
            return new ProxyDynamicBakedModel(particle, fallbackCube);
        }
    }
}
