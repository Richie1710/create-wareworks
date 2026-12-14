package dev.wareworks.content.crane;

import java.util.List;
import java.util.Optional;

import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.registry.WareworksDataComponents;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The Crane Fluid Tank (issue #70, ADR-093): an upgrade fitted into a stacker crane dock's upgrade slot
 * ({@link CraneUpgrades}) beside a Crane Beacon. A crane with a tank pumps fluid out of a Fluid Bay and pours it into
 * a production station's tank ({@link CraneTank}, {@value CraneTank#CAPACITY_MB} mB of one fluid).
 * <p>
 * <b>The item keeps its fluid</b> (owner, 14.12.): a tank taken out with a wrench, or dropped when its dock breaks,
 * carries the fluid in {@link WareworksDataComponents#CRANE_TANK_CONTENT}, and fitting it again moves the fluid back
 * into the dock. Only a dock fills or empties it: the item has <b>no</b> {@code Capabilities.FluidHandler.ITEM}, so an
 * Item Drain, a Spout, a bucket or a pipe never reach the content and the tank is no portable fluid carrier.
 * <p>
 * The click is answered in {@link #onItemUseFirst}, which NeoForge runs before the clicked block's own use, like the
 * beacon and the rack upgrade kits.
 */
public class CraneFluidTankItem extends Item {
    public CraneFluidTankItem(Properties properties) {
        super(properties);
    }

    /** The fluid {@code stack} keeps, or empty for an empty tank (or another item). */
    public static Optional<CraneTankContent> content(ItemStack stack) {
        CraneTankContent content = stack.get(WareworksDataComponents.CRANE_TANK_CONTENT.get());
        return content == null || content.millibuckets() <= 0 ? Optional.empty() : Optional.of(content);
    }

    /** A new Crane Fluid Tank keeping {@code millibuckets} of {@code fluid}; an empty one without a fluid or amount. */
    public static ItemStack withContent(Optional<FluidKey> fluid, int millibuckets) {
        return setContent(WareworksItems.CRANE_FLUID_TANK.asStack(), fluid, millibuckets);
    }

    /**
     * {@code stack} itself with its content replaced: {@code millibuckets} of {@code fluid}, or no content without a
     * fluid or amount (the component is removed, so an empty tank is the plain item and stacks with a new one).
     */
    public static ItemStack setContent(ItemStack stack, Optional<FluidKey> fluid, int millibuckets) {
        if (fluid.isEmpty() || millibuckets <= 0)
            stack.remove(WareworksDataComponents.CRANE_TANK_CONTENT.get());
        else
            stack.set(WareworksDataComponents.CRANE_TANK_CONTENT.get(), CraneTankContent.of(fluid.get(), millibuckets));
        return stack;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return CraneUpgrades.fit(stack, context);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        content(stack).ifPresent(content -> {
            Component name = content.fluidKey().map(FluidKey::hoverName)
                    .orElseGet(() -> Component.literal(content.fluid().toString()));
            tooltip.add(WareworksLang.translateDirect(WareworksLang.CRANE_TANK_HOLDS, name,
                    WareworksLang.number(content.millibuckets())).withStyle(ChatFormatting.GRAY));
        });
    }
}
