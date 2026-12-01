package dev.wareworks.client.compat.jei;

import java.util.ArrayList;
import java.util.List;

import dev.wareworks.client.gui.ListDeskScreen;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

/**
 * JEI's ghost drag onto the List Desk (issue #59): an item dragged out of JEI's ingredient list and dropped on a cell
 * of the desk's screen does what a left click there with that item on the cursor does, so it adds the item as a new
 * entry on the "+" cell, replaces the entry of a filled cell, or selects the entry that already has the item.
 * <p>
 * The targets are every visible filled cell and the "+" cell ({@link ListDeskScreen#ghostTargetAreas()}), computed
 * whenever JEI asks, so a scrolled list or a sync from the server is never answered with old areas; asking has no side
 * effect. Only item stacks are offered targets: a fluid or any other ingredient type gets none. On a drop the screen
 * resolves the cell under the centre of the target's area at that moment ({@link ListDeskScreen#acceptGhost}), with a
 * copy of the stack of count 1; nothing is taken from anyone and nothing moves but the ghost.
 * <p>
 * Uses only API present in every JEI the mod accepts (19.8.4.110 and newer).
 */
final class ListDeskGhostHandler implements IGhostIngredientHandler<ListDeskScreen> {
    @Override
    public <I> List<Target<I>> getTargetsTyped(ListDeskScreen gui, ITypedIngredient<I> ingredient, boolean doStart) {
        if (ingredient.getType() != VanillaTypes.ITEM_STACK)
            return List.of();
        List<Target<I>> targets = new ArrayList<>();
        for (Rect2i area : gui.ghostTargetAreas())
            targets.add(new CellTarget<>(gui, area));
        return targets;
    }

    @Override
    public void onComplete() {
    }

    /** One cell of the desk's screen as a drop target. */
    private record CellTarget<I>(ListDeskScreen gui, Rect2i area) implements Target<I> {
        @Override
        public Rect2i getArea() {
            return area;
        }

        @Override
        public void accept(I ingredient) {
            if (!(ingredient instanceof ItemStack stack) || stack.isEmpty())
                return;
            double centreX = area.getX() + area.getWidth() / 2.0;
            double centreY = area.getY() + area.getHeight() / 2.0;
            gui.acceptGhost(centreX, centreY, stack.copyWithCount(1));
        }
    }
}
