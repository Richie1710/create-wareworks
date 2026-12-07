package dev.wareworks.content.crane;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The Crane Beacon: an upgrade fitted into a stacker crane dock's one upgrade slot ({@link CraneUpgrades}), drawn as a
 * rotating beacon on the crane's mast head.
 * <p>
 * The item is in {@code #minecraft:dyeable}, so vanilla's dye recipe colours it and mixes colours like leather armour;
 * the colour lives in {@link DataComponents#DYED_COLOR}. An undyed beacon is industrial yellow ({@link #DEFAULT_COLOR}).
 * The dock keeps the whole stack, so a beacon taken out again has its colour.
 * <p>
 * The click is answered in {@link #onItemUseFirst}, which NeoForge runs before the clicked block's own use, like the
 * rack upgrade kits.
 */
public class CraneBeaconItem extends Item {
    /** The colour of an undyed beacon, {@code 0xRRGGBB}: industrial yellow. */
    public static final int DEFAULT_COLOR = 0xFFB000;

    public CraneBeaconItem(Properties properties) {
        super(properties);
    }

    /** The beacon's colour as {@code 0xRRGGBB}: its dye, or {@link #DEFAULT_COLOR} when it is not dyed. */
    public static int colorOf(ItemStack stack) {
        DyedItemColor dyed = stack.get(DataComponents.DYED_COLOR);
        return dyed != null ? dyed.rgb() & 0xFFFFFF : DEFAULT_COLOR;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return CraneUpgrades.fit(stack, context);
    }
}
