package io.github.exotria.cutaway.mc.mixin;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.compat.create.CreateCompat;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/**
 * Conditionally mixed into {@link ProxyBlockEntity} only when Create is installed, delegating
 * Engineer's Goggles tooltips directly to the mirrored real BlockEntity (RPM, SU, fluid tanks).
 */
@Mixin(value = ProxyBlockEntity.class, remap = false)
public abstract class ProxyBlockEntityGogglesMixin implements IHaveGoggleInformation {

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        ProxyBlockEntity self = (ProxyBlockEntity) (Object) this;
        return CreateCompat.delegateGoggleTooltip(
            self.getLevel(),
            self.getTargetLocalPos(),
            tooltip,
            isPlayerSneaking
        );
    }
}
