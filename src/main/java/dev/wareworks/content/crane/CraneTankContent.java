package dev.wareworks.content.crane;

import java.util.Objects;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.wareworks.content.fluid.FluidKey;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * What a Crane Fluid Tank item carries (issue #70, ADR-093): the value of the item component
 * {@code wareworks:crane_tank_content}, a fluid id, the fluid's data components and its millibuckets.
 * <p>
 * The owner's rule (14.12.): a tank taken out of a dock with a wrench, or dropped when the dock breaks, keeps its
 * fluid in this component, and fitting it again moves the fluid back into the dock's {@link CraneTank}. The fluid is
 * kept whole, components included (a potion fluid comes back as the same potion), so a wrench out-and-in never changes
 * the fluid's {@link FluidKey}. Nothing but a dock reads or writes it: the item has no fluid handler, so an Item Drain,
 * a Spout or a bucket never reach the content.
 * <p>
 * <b>The decode never fails on the amount or the components</b>: a failed decode would make {@code ItemStack.parse}
 * drop the whole tank out of a player's inventory. The constructor clamps the amount into
 * {@code 0..}{@link CraneTank#CAPACITY_MB}; only a creative client or an edited save can write more. The components are
 * read leniently (a patch this game cannot read, e.g. of a removed mod, reads as none). A fluid id this game does not
 * know reads as no fluid when the content is used ({@link #fluidKey()}).
 * <p>
 * Synced to clients in full, like every Wareworks component: a creative client sends whole stacks back.
 *
 * @param fluid        the fluid's registry id
 * @param components   the fluid's data component patch ({@link DataComponentPatch#EMPTY} for a plain fluid)
 * @param millibuckets how much of it, {@code 0..}{@link CraneTank#CAPACITY_MB}
 */
public record CraneTankContent(ResourceLocation fluid, DataComponentPatch components, int millibuckets) {
    public static final Codec<CraneTankContent> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("fluid").forGetter(CraneTankContent::fluid),
            DataComponentPatch.CODEC.lenientOptionalFieldOf("components", DataComponentPatch.EMPTY)
                    .forGetter(CraneTankContent::components),
            Codec.INT.fieldOf("amount").forGetter(CraneTankContent::millibuckets))
            .apply(instance, CraneTankContent::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, CraneTankContent> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, CraneTankContent::fluid,
            DataComponentPatch.STREAM_CODEC, CraneTankContent::components,
            ByteBufCodecs.VAR_INT, CraneTankContent::millibuckets,
            CraneTankContent::new);

    public CraneTankContent {
        Objects.requireNonNull(fluid, "fluid");
        components = components == null ? DataComponentPatch.EMPTY : components;
        millibuckets = Math.max(0, Math.min(CraneTank.CAPACITY_MB, millibuckets));
    }

    /** The content of {@code fluid}, components included, at {@code millibuckets}. */
    public static CraneTankContent of(FluidKey fluid, int millibuckets) {
        return new CraneTankContent(BuiltInRegistries.FLUID.getKey(fluid.getFluid()),
                fluid.toStack().getComponentsPatch(), millibuckets);
    }

    /**
     * The fluid as a key with its components, or empty for an id this game does not know (its mod was removed) or for
     * no fluid.
     */
    public Optional<FluidKey> fluidKey() {
        return BuiltInRegistries.FLUID.getHolder(fluid).filter(found -> found.value() != Fluids.EMPTY)
                .map(holder -> FluidKey.of(new FluidStack(holder, 1, components)));
    }
}
