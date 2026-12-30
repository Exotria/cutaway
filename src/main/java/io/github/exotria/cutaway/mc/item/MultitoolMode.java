package io.github.exotria.cutaway.mc.item;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

import java.util.Locale;

/**
 * Modes selectable on the single zero-durability Drafting Multitool's radial wheel.
 */
public enum MultitoolMode implements StringRepresentable {
    OPEN_CONSOLE("open_console"),
    PROJECT("project"),
    SEAM_SEPARATOR("seam_separator"),
    SELECT("select"),
    TRANSFORM("transform"),
    ROTATE("rotate");

    public static final Codec<MultitoolMode> CODEC = StringRepresentable.fromEnum(MultitoolMode::values);
    public static final StreamCodec<ByteBuf, MultitoolMode> STREAM_CODEC =
        ByteBufCodecs.idMapper(i -> values()[Math.floorMod(i, values().length)], Enum::ordinal);

    private final String id;

    MultitoolMode(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public Component displayName() {
        return Component.translatable("cutaway.mode." + id.toLowerCase(Locale.ROOT));
    }

    public MultitoolMode next() {
        MultitoolMode[] all = values();
        return all[(ordinal() + 1) % all.length];
    }
}
