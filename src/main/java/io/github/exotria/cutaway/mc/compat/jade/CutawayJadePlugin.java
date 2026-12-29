package io.github.exotria.cutaway.mc.compat.jade;

import io.github.exotria.cutaway.mc.CutawayMod;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.block.ProxyBlock;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.JadeIds;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Optional Jade integration: displays the underlying original block's name, icon, and mod for
 * {@code cutaway:proxy_block} (via {@code usePickedResult}) along with a subtle "Cutaway Proxy"
 * sub-notice, and hides {@code cutaway:proxy_anchor}.
 */
@WailaPlugin
public final class CutawayJadePlugin implements IWailaPlugin {

    public static final ResourceLocation PROXY_NOTICE_UID =
        ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "proxy_notice");

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.usePickedResult(CutawayRegistries.PROXY_BLOCK.get());
        registration.hideTarget(CutawayRegistries.PROXY_ANCHOR.get());
        registration.registerBlockComponent(ProxyNoticeProvider.INSTANCE, ProxyBlock.class);
    }

    private enum ProxyNoticeProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            if (accessor.getBlockEntity() instanceof ProxyBlockEntity proxyBe) {
                BlockState cached = proxyBe.getCachedState();
                if (cached != null && !cached.isAir() && accessor.getPickedResult().isEmpty()) {
                    tooltip.replace(JadeIds.CORE_OBJECT_NAME, cached.getBlock().getName());
                }
            }
            tooltip.add(Component.translatable("cutaway.jade.proxy_notice")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.ITALIC));
        }

        @Override
        public ResourceLocation getUid() {
            return PROXY_NOTICE_UID;
        }
    }
}
