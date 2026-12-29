package dev.wareworks.client.compat.jei;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * JEI's runtime for as long as JEI has one, behind methods that name no JEI type (issue #24, slice 4, ADR-063).
 * <p>
 * Wareworks itself asks nothing of the runtime: the "+" works through {@link TerminalCraftTransferHandler}, which JEI
 * calls. The visual harness does — its {@code jei} scenario opens JEI's recipe screen over a warehouse terminal the way
 * a player's R key does, and reads where JEI believes the terminal's window ends — and it may not name a JEI type
 * itself, so that it loads no JEI class in a run without JEI. Its {@code listdesk-jei} scenario also asks JEI's ghost
 * handlers for their drop targets over a List Desk and drops an item on one the way JEI does at the end of a drag
 * ({@link #ghostTargets}, {@link #dropGhost}). This class is that door: JEI hands the runtime to
 * {@link WareworksJeiPlugin#onRuntimeAvailable} once it has started in a world and takes it back when it stops
 * ({@link WareworksJeiPlugin#onRuntimeUnavailable}), on leaving the world and before a restart after a resource reload.
 * <p>
 * Only JEI's public API is used here. Client thread, like everything JEI does.
 */
public final class JeiRuntimeAccess {
    /** The runtime JEI last handed over, or {@code null} while JEI has none (no world, or restarting). */
    @Nullable
    private static volatile IJeiRuntime runtime;

    private JeiRuntimeAccess() {
    }

    /** JEI started ({@code runtime}) or stopped ({@code null}). */
    static void runtime(@Nullable IJeiRuntime value) {
        runtime = value;
    }

    /** Whether JEI has started in the current world and not stopped since. */
    public static boolean available() {
        return runtime != null;
    }

    /**
     * Opens JEI's recipe screen on the recipes that make {@code output}, as JEI's "show recipes" key over the item
     * does, over the screen that is open now. JEI puts the recipe categories the open menu has a transfer handler for
     * first, so over a warehouse terminal the crafting recipes come first.
     *
     * @return whether JEI was asked; {@code false} while JEI has no runtime or for an empty stack
     */
    public static boolean showRecipesMaking(ItemStack output) {
        IJeiRuntime current = runtime;
        if (current == null || output.isEmpty())
            return false;
        IFocus<ItemStack> focus = current.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT,
                VanillaTypes.ITEM_STACK, output.copy());
        current.getRecipesGui().show(focus);
        return true;
    }

    /**
     * Opens JEI's recipe screen on the recipes of the one category {@code category} that make {@code output}, for a
     * harness that has to reach a category JEI would not show first.
     *
     * @return whether JEI knows the category and has such a recipe
     */
    public static boolean showRecipesMaking(ItemStack output, ResourceLocation category) {
        IJeiRuntime current = runtime;
        if (current == null || output.isEmpty())
            return false;
        Optional<RecipeType<?>> type = current.getJeiHelpers().getRecipeType(category);
        return type.isPresent() && showRecipes(current, type.get(), output);
    }

    /**
     * Opens JEI's recipe screen on the one recipe {@code recipe} of category {@code category}, for a harness that has to
     * reach a recipe whose output is a fluid (issue #82), which no item focus finds.
     *
     * @return whether JEI knows the category and holds that recipe
     */
    public static boolean showRecipe(ResourceLocation category, ResourceLocation recipe) {
        IJeiRuntime current = runtime;
        if (current == null)
            return false;
        Optional<RecipeType<?>> type = current.getJeiHelpers().getRecipeType(category);
        return type.isPresent() && showRecipe(current, type.get(), recipe);
    }

    private static <T> boolean showRecipe(IJeiRuntime current, RecipeType<T> type, ResourceLocation recipe) {
        List<T> recipes = current.getRecipeManager().createRecipeLookup(type).get()
                .filter(candidate -> candidate instanceof RecipeHolder<?> holder && holder.id().equals(recipe))
                .toList();
        if (recipes.isEmpty())
            return false;
        current.getRecipesGui().showRecipes(current.getRecipeManager().getRecipeCategory(type), recipes, List.of());
        return true;
    }

    /** Whether the running JEI knows the recipe category {@code category}, for a harness that skips what JEI lacks. */
    public static boolean knowsCategory(ResourceLocation category) {
        IJeiRuntime current = runtime;
        return current != null && current.getJeiHelpers().getRecipeType(category).isPresent();
    }

    private static <T> boolean showRecipes(IJeiRuntime current, RecipeType<T> type, ItemStack output) {
        IFocus<ItemStack> focus = current.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT,
                VanillaTypes.ITEM_STACK, output.copy());
        List<T> recipes = current.getRecipeManager().createRecipeLookup(type).limitFocus(List.of(focus)).get()
                .toList();
        if (recipes.isEmpty())
            return false;
        current.getRecipesGui().showRecipes(current.getRecipeManager().getRecipeCategory(type), recipes,
                List.of(focus));
        return true;
    }

    /** Whether {@code screen} is JEI's recipe screen. */
    public static boolean isRecipeScreen(@Nullable Screen screen) {
        IJeiRuntime current = runtime;
        return current != null && screen != null && screen == current.getRecipesGui();
    }

    /** The screen JEI's recipe screen goes back to when it closes: the one it was opened over. */
    public static Optional<Screen> recipeScreenParent() {
        IJeiRuntime current = runtime;
        return current == null ? Optional.empty() : current.getRecipesGui().getParentScreen();
    }

    /**
     * Where JEI believes {@code screen}'s window is ({@code IScreenHelper#getGuiProperties}): JEI places its ingredient
     * list right of this rectangle. Empty while JEI has no runtime or does not handle the screen.
     */
    public static Optional<Rect2i> windowArea(Screen screen) {
        IJeiRuntime current = runtime;
        if (current == null)
            return Optional.empty();
        Optional<IGuiProperties> properties = current.getScreenHelper().getGuiProperties(screen);
        return properties.map(gui -> new Rect2i(gui.guiLeft(), gui.guiTop(), gui.guiXSize(), gui.guiYSize()));
    }

    /** The areas beside {@code screen}'s window that JEI keeps its overlays out of; empty while JEI has no runtime. */
    public static List<Rect2i> exclusionAreas(Screen screen) {
        IJeiRuntime current = runtime;
        return current == null ? List.of() : current.getScreenHelper().getGuiExclusionAreas(screen).toList();
    }

    /**
     * The drop targets every ghost handler JEI has for {@code screen} offers {@code ingredient} (an {@link ItemStack},
     * say), asked as JEI asks while it draws a drag ({@code doStart} false). Empty while JEI has no runtime, has no
     * handler for the screen, or does not know the ingredient.
     */
    public static List<Rect2i> ghostTargets(Screen screen, Object ingredient) {
        IJeiRuntime current = runtime;
        if (current == null)
            return List.of();
        Optional<ITypedIngredient<Object>> typed = current.getIngredientManager().createTypedIngredient(ingredient);
        if (typed.isEmpty())
            return List.of();
        List<Rect2i> areas = new ArrayList<>();
        for (IGhostIngredientHandler<Screen> handler : current.getScreenHelper().getGhostIngredientHandlers(screen))
            for (IGhostIngredientHandler.Target<Object> target : handler.getTargetsTyped(screen, typed.get(), false))
                areas.add(target.getArea());
        return areas;
    }

    /**
     * Drops {@code ingredient} at {@code (x, y)} over {@code screen} as JEI does at the end of a drag: the targets are
     * asked for with {@code doStart} true from every handler, the first whose area holds the point accepts the
     * ingredient, then every handler hears {@code onComplete}.
     *
     * @return whether a target accepted it; {@code false} while JEI has no runtime, a handler or the ingredient
     */
    public static boolean dropGhost(Screen screen, Object ingredient, int x, int y) {
        IJeiRuntime current = runtime;
        if (current == null)
            return false;
        Optional<ITypedIngredient<Object>> typed = current.getIngredientManager().createTypedIngredient(ingredient);
        if (typed.isEmpty())
            return false;
        List<IGhostIngredientHandler<Screen>> handlers = current.getScreenHelper().getGhostIngredientHandlers(screen);
        List<IGhostIngredientHandler.Target<Object>> targets = new ArrayList<>();
        for (IGhostIngredientHandler<Screen> handler : handlers)
            targets.addAll(handler.getTargetsTyped(screen, typed.get(), true));
        boolean accepted = false;
        for (IGhostIngredientHandler.Target<Object> target : targets)
            if (target.getArea().contains(x, y)) {
                target.accept(typed.get().getIngredient());
                accepted = true;
                break;
            }
        handlers.forEach(IGhostIngredientHandler::onComplete);
        return accepted;
    }
}
