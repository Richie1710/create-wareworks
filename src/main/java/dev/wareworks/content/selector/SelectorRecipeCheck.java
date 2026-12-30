package dev.wareworks.content.selector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import com.simibubi.create.AllRecipeTypes;
import com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity;
import com.simibubi.create.content.processing.recipe.ProcessingOutput;
import com.simibubi.create.content.processing.recipe.ProcessingRecipe;
import com.simibubi.create.infrastructure.config.AllConfigs;

import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.FluidNeeds;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionPattern;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

/**
 * The pattern check of a Recipe Selector station (ADR-085, design §10): would the machine, with its filter set to the
 * pattern's result item, make exactly the pattern's result from exactly the pattern's ingredients, every time?
 * <p>
 * <b>It only evaluates recipes, it runs none</b> (ADR-059, {@code RecipeExecutionBoundaryTest}): it looks recipes up
 * and reads what they make, the same lists the machine itself reads, and nothing else.
 * <ul>
 * <li>A recipe <b>passes</b> when it would run with the filter set: its result item is the pattern's result and its
 * ingredients are in the pattern (the saw: its first ingredient takes a pattern item, as {@code SawBlockEntity#getRecipes}
 * asks; a basin: every ingredient takes its own pattern item). The candidates are the machine's own recipe types,
 * mirrored from Create: the saw's cutting and (if the server allows it) stonecutting recipes; the Mixer's mixing and
 * shapeless crafting recipes of two or more ingredients; the Press's compacting and square crafting recipes; a basin
 * without an operator both. Recipes Create ignores in automation never pass where the machine ignores them: at the
 * saw all of them, at a basin only the crafting recipes it borrows (Create filters only those).</li>
 * <li>{@link Verdict#VALID} iff at least one recipe passes and every passing one has exactly one output, the result
 * item, with no chance and the pattern's per-run count, and consumes exactly the pattern's per-run items. Several
 * passing recipes must agree ({@link Verdict#AMBIGUOUS} otherwise), because the machine may take any of them.</li>
 * <li>A pattern that makes a fluid (issue #91, ADR-099) is judged the same way against the basin recipes that make
 * only that fluid, by one run in millibuckets: Create matches such a recipe by testing the fluid against the filter,
 * which holds the fluid's filled bucket ({@code BasinRecipe#match}), so a recipe making that bucket as an item passes
 * the same filter and is judged beside them (two shapes: {@link Verdict#AMBIGUOUS}).</li>
 * </ul>
 * Why it is part of the line's safety (I3): a wrong or uncertain yield would complete an order early, with items still
 * in the line, or never.
 */
public final class SelectorRecipeCheck {
    /** The outcome of a check. Saved nowhere; the screen shows it by {@link #langKey()}. */
    public enum Verdict {
        VALID,
        /** No recipe of the machine makes the result from the pattern's ingredients. */
        NO_RECIPE,
        /** The machine makes another amount, or from another amount, than the pattern says. */
        WRONG_COUNT,
        /** The machine makes the result only by chance, or with byproducts of chance. */
        CHANCE,
        /** Several recipes of the machine make the result with different amounts. */
        AMBIGUOUS,
        /** Only a stonecutting recipe would make it, and the server does not let saws stonecut. */
        STONECUTTING_OFF,
        /**
         * The recipe makes an item and a fluid, or more than one fluid, or needs more fluids than a pattern holds: no
         * pattern can describe it. (Before issue #55 it was every recipe with a fluid; before issue #91 every recipe that
         * made a fluid.)
         */
        FLUID,
        /**
         * The recipe needs fluids and the pattern's fluid cells are not exactly those: a fluid or an amount differs, one
         * is missing or one is too many (issue #55, ADR-089). Appended: verdicts travel by ordinal.
         */
        FLUID_MISMATCH,
        /**
         * The pattern has fluid cells at a station of an Ender Recipe Selector: a far factory is served by packages,
         * which carry items only (issue #55, ADR-089). Appended.
         */
        FLUID_FAR;

        /** The relative lang key, {@code gui.production.selector.check.<name>}. */
        public String langKey() {
            return "gui.production.selector.check." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** The three Create recipe switches a check mirrors; {@link #fromServer()} reads them from Create's config. */
    public record Options(boolean stonecuttingOnSaw, boolean shapelessInMixer, boolean squareInPress) {
        public static Options fromServer() {
            return new Options(AllConfigs.server().recipes.allowStonecuttingOnSaw.get(),
                    AllConfigs.server().recipes.allowShapelessInMixer.get(),
                    AllConfigs.server().recipes.allowShapedSquareInPress.get());
        }
    }

    /** One output of a recipe: the stack it makes and its chance (1 for every crafting result). */
    public record Output(ItemStack stack, float chance) {
        public Output {
            Objects.requireNonNull(stack, "stack");
        }
    }

    /** One fluid a recipe makes: the registry id of its source form, as a pattern stores it, and its amount. */
    public record FluidOutput(String fluid, int millibuckets) {
        public FluidOutput {
            Objects.requireNonNull(fluid, "fluid");
        }
    }

    /** Stands for a fluid result the old constructor did not name: it matches no pattern's fluid. */
    private static final FluidOutput UNNAMED_FLUID = new FluidOutput("", 0);

    /**
     * One recipe as the check sees it: its item ingredients (one item each), its outputs, the fluid ingredients it
     * takes (issue #55), the fluids it makes (issue #91), and whether it is a stonecutting recipe (which a saw takes only
     * where the server allows it).
     */
    public record Candidate(List<Ingredient> ingredients, List<Output> outputs, List<FluidNeeds.Need> fluidNeeds,
                            List<FluidOutput> fluidResults, boolean stonecutting) {
        public Candidate {
            ingredients = List.copyOf(ingredients);
            outputs = List.copyOf(outputs);
            fluidNeeds = List.copyOf(fluidNeeds);
            fluidResults = List.copyOf(fluidResults);
        }

        /**
         * A candidate that only says whether it involves a fluid, as before issue #55: {@code fluid} marks a recipe that
         * makes one beside its outputs, which no pattern can fit.
         */
        public Candidate(List<Ingredient> ingredients, List<Output> outputs, boolean fluid, boolean stonecutting) {
            this(ingredients, outputs, List.of(), fluid ? List.of(UNNAMED_FLUID) : List.of(), stonecutting);
        }

        /** Whether it needs or makes a fluid: the Ender Recipe Selector's veto ({@link #canMake}). */
        public boolean fluid() {
            return !fluidResults.isEmpty() || !fluidNeeds.isEmpty();
        }

        /**
         * Whether no pattern can fit it: it makes an item and a fluid, or more than one fluid, or needs more fluids than
         * a pattern has cells.
         */
        boolean beyondPatterns() {
            return (!outputs.isEmpty() && !fluidResults.isEmpty()) || fluidResults.size() > 1
                    || fluidNeeds.size() > FluidNeeds.MAX_NEEDS;
        }

        /** The fluid result of a recipe that makes one fluid and no item, which a pattern's fluid result describes. */
        Optional<FluidOutput> onlyFluid() {
            return outputs.isEmpty() && fluidResults.size() == 1 ? Optional.of(fluidResults.get(0)) : Optional.empty();
        }

        /** Whether it makes the fluid {@code fluid} and no item: the fluids a basin's filter is tested against. */
        boolean makesOnlyFluids(String fluid) {
            if (!outputs.isEmpty())
                return false;
            for (FluidOutput output : fluidResults) {
                if (output.fluid().equals(fluid))
                    return true;
            }
            return false;
        }

        /** The item the machine's filter is tested against: the first output's. */
        Item primary() {
            return outputs.isEmpty() ? null : outputs.get(0).stack().getItem();
        }
    }

    private SelectorRecipeCheck() {
    }

    /** The object a cached verdict depends on: a {@code /reload} replaces it. */
    public static Object recipeSet(Level level) {
        return Objects.requireNonNull(level, "level").getRecipeManager();
    }

    /** {@link #check(Level, SelectorMachine.Kind, ProductionPattern, Options)} with the server's own Create config. */
    public static Verdict check(Level level, SelectorMachine.Kind kind, ProductionPattern<ItemKey> pattern) {
        return check(level, kind, pattern, Options.fromServer());
    }

    /** Checks {@code pattern} against the recipes of the machine kind {@code kind}. */
    public static Verdict check(Level level, SelectorMachine.Kind kind, ProductionPattern<ItemKey> pattern,
            Options options) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(options, "options");
        if (pattern.hasChoices())
            return Verdict.NO_RECIPE;
        Target target = Target.of(pattern);
        // A fluid result is named by its filled bucket in the basin's filter; a fluid without one cannot be a result.
        if (target.item() == null)
            return Verdict.NO_RECIPE;
        List<Candidate> candidates = new ArrayList<>(candidatesFor(level, kind, target.item(), options));
        if (target.fluid() != null)
            candidates.addAll(candidatesForFluid(level, kind, target.fluid(), options));
        return judge(kind, candidates, pattern, options);
    }

    /**
     * What a basin's filter set for {@code pattern} lets through: the item (a fluid result's filled bucket) and the fluid
     * (a fluid result, or the fluid of a filled bucket result). Either may be null.
     */
    private record Target(Item item, String fluid) {
        static Target of(ProductionPattern<ItemKey> pattern) {
            if (pattern.makesFluid()) {
                String fluid = pattern.fluidResult().orElseThrow().fluid();
                return new Target(FluidResults.bucketOf(fluid).map(ItemKey::getItem).orElse(null), fluid);
            }
            ItemKey result = pattern.result().key();
            return new Target(result.getItem(), fluidOfBucket(result));
        }

        boolean matches(Candidate candidate) {
            return (item != null && candidate.primary() == item) || (fluid != null && candidate.makesOnlyFluids(fluid));
        }
    }

    /**
     * The fluid {@code key} holds when it is that fluid's own filled bucket ({@link FluidResults#bucketOf} gives it
     * back), else null: a basin's filter holding it lets that fluid's recipes through too.
     */
    private static String fluidOfBucket(ItemKey key) {
        Optional<FluidStack> contained = FluidUtil.getFluidContained(key.toStack());
        if (contained.isEmpty() || contained.get().isEmpty())
            return null;
        String fluid = PatternFluids.idOf(contained.get().getFluid());
        return FluidResults.bucketOf(fluid).filter(key::equals).isPresent() ? fluid : null;
    }

    /**
     * The verdict over a list of candidates (recipes of the machine whose output may be the result), pure apart from
     * the ingredients' item tests: what {@link #check} decides once it has looked the recipes up. Public for the
     * GameTests, which also feed it recipes no data pack has (a chance output).
     */
    public static Verdict judge(SelectorMachine.Kind kind, List<Candidate> candidates, ProductionPattern<ItemKey> pattern,
            Options options) {
        Target target = Target.of(pattern);
        int perRun = pattern.resultPerRun();
        Map<ItemKey, Integer> items = aggregate(pattern.ingredients());
        int patternItems = 0;
        for (int count : items.values())
            patternItems += count;
        List<Candidate> passing = new ArrayList<>();
        boolean stonecuttingWould = false;
        boolean fluidWould = false;
        boolean fluidMismatch = false;
        boolean countMismatch = false;
        for (Candidate candidate : candidates) {
            if (!target.matches(candidate) || !ingredientsFit(kind, candidate, items))
                continue;
            if (candidate.stonecutting() && !options.stonecuttingOnSaw()) {
                stonecuttingWould = true;
                continue;
            }
            if (candidate.beyondPatterns()) {
                fluidWould = true;
                continue;
            }
            if (!FluidNeeds.fit(candidate.fluidNeeds(), pattern.fluids())) {
                // The fluids pair up but their amounts and the result differ from one run: the pattern is written as
                // several runs (issue #91, spec D6), which is a count, not a fluid, mistake.
                if (fitsIgnoringAmounts(candidate.fluidNeeds(), pattern.fluids())
                        && madeOf(candidate) != perRun && fluidShaped(candidate) == pattern.makesFluid())
                    countMismatch = true;
                else
                    fluidMismatch = true;
                continue;
            }
            passing.add(candidate);
        }
        if (fluidWould)
            return Verdict.FLUID;
        if (passing.isEmpty()) {
            if (stonecuttingWould)
                return Verdict.STONECUTTING_OFF;
            if (countMismatch)
                return Verdict.WRONG_COUNT;
            return fluidMismatch ? Verdict.FLUID_MISMATCH : Verdict.NO_RECIPE;
        }
        // A shape is (kind, made, consumed, fluid needs): the kind tells an item result from a fluid one, so a fluid
        // recipe beside a recipe of its filled bucket is never one shape (issue #91, R9).
        Set<List<Integer>> shapes = new LinkedHashSet<>();
        for (Candidate candidate : passing) {
            for (Output output : candidate.outputs()) {
                if (output.chance() < 1.0F)
                    return Verdict.CHANCE;
            }
            int consumed = kind == SelectorMachine.Kind.SAW ? 1 : candidate.ingredients().size();
            List<Integer> shape = new ArrayList<>(List.of(fluidShaped(candidate) ? SHAPE_FLUID : SHAPE_ITEM,
                    madeOf(candidate), consumed));
            candidate.fluidNeeds().stream().map(FluidNeeds.Need::millibuckets).sorted().forEach(shape::add);
            shapes.add(shape);
        }
        if (shapes.size() > 1)
            return Verdict.AMBIGUOUS;
        List<Integer> shape = shapes.iterator().next();
        // The one recipe makes the other kind of result than the pattern (a bucket item for a fluid pattern): the
        // pattern's result is not what the machine makes.
        if (shape.get(0) != (pattern.makesFluid() ? SHAPE_FLUID : SHAPE_ITEM))
            return Verdict.NO_RECIPE;
        return shape.get(1) == perRun && shape.get(2) == patternItems ? Verdict.VALID : Verdict.WRONG_COUNT;
    }

    private static final int SHAPE_ITEM = 0;
    private static final int SHAPE_FLUID = 1;

    /** Whether the candidate makes one fluid and no item, so its run is counted in millibuckets. */
    private static boolean fluidShaped(Candidate candidate) {
        return candidate.onlyFluid().isPresent();
    }

    /** What one run of the candidate makes in its own unit: millibuckets, the one output's count, or -1. */
    private static int madeOf(Candidate candidate) {
        Optional<FluidOutput> fluid = candidate.onlyFluid();
        if (fluid.isPresent())
            return fluid.get().millibuckets();
        return candidate.outputs().size() == 1 ? candidate.outputs().get(0).stack().getCount() : -1;
    }

    /** {@link FluidNeeds#fit} with every amount left out: the same fluids, paired one to one. */
    private static boolean fitsIgnoringAmounts(List<FluidNeeds.Need> needs, List<FluidCell> cells) {
        List<FluidNeeds.Need> anyAmount = needs.stream().map(need -> new FluidNeeds.Need(need.accepts(), 1)).toList();
        List<FluidCell> anyCell = cells.stream().map(cell -> new FluidCell(cell.fluid(), 1)).toList();
        return FluidNeeds.fit(anyAmount, anyCell);
    }

    /**
     * The far factory's veto (design §7.6 step 7): whether the machine kind {@code kind} could make {@code result} from
     * {@code contents}, the items of one package. True when at least one recipe of the machine makes the result as a
     * pattern check could accept it (one output, no chance, no fluid, stonecutting only where the server allows it) and
     * <b>every</b> item kind in the package is an ingredient of such a recipe (the saw: its first ingredient). Counts
     * are not checked here: the warehouse's pattern check did that before the order was made, and a package may hold
     * any part of an order. Evaluates only.
     */
    public static boolean canMake(Level level, SelectorMachine.Kind kind, Item result, Collection<ItemStack> contents) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(contents, "contents");
        Options options = Options.fromServer();
        List<Candidate> usable = new ArrayList<>();
        for (Candidate candidate : candidatesFor(level, kind, result, options)) {
            if (candidate.fluid() || (candidate.stonecutting() && !options.stonecuttingOnSaw())
                    || candidate.outputs().size() != 1)
                continue;
            boolean chance = false;
            for (Output output : candidate.outputs())
                chance |= output.chance() < 1.0F;
            if (!chance && !candidate.ingredients().isEmpty())
                usable.add(candidate);
        }
        if (usable.isEmpty())
            return false;
        for (ItemStack stack : contents) {
            if (stack.isEmpty())
                continue;
            boolean used = false;
            for (Candidate candidate : usable) {
                List<Ingredient> ingredients = kind == SelectorMachine.Kind.SAW
                        ? List.of(candidate.ingredients().get(0)) : candidate.ingredients();
                for (Ingredient ingredient : ingredients)
                    used |= ingredient.test(stack);
                if (used)
                    break;
            }
            if (!used)
                return false;
        }
        return true;
    }

    /**
     * Whether a candidate would run on the pattern's ingredients: the saw needs its first ingredient to take one of
     * them; a basin needs every ingredient to take a pattern item of its own (the pattern holds the recipe).
     */
    private static boolean ingredientsFit(SelectorMachine.Kind kind, Candidate candidate, Map<ItemKey, Integer> items) {
        List<Ingredient> ingredients = candidate.ingredients();
        if (ingredients.isEmpty())
            return false;
        if (kind == SelectorMachine.Kind.SAW) {
            for (ItemKey key : items.keySet()) {
                if (ingredients.get(0).test(key.toStack()))
                    return true;
            }
            return false;
        }
        List<ItemKey> keys = new ArrayList<>(items.keySet());
        int[] left = new int[keys.size()];
        for (int i = 0; i < keys.size(); i++)
            left[i] = items.get(keys.get(i));
        int[] assigned = new int[ingredients.size()];
        java.util.Arrays.fill(assigned, -1);
        return assign(ingredients, keys, left, assigned, 0);
    }

    /** Backtracking: gives each ingredient from {@code index} on a pattern item with some left (at most 9 x few). */
    private static boolean assign(List<Ingredient> ingredients, List<ItemKey> keys, int[] left, int[] assigned,
            int index) {
        if (index == ingredients.size())
            return true;
        Ingredient ingredient = ingredients.get(index);
        for (int key = 0; key < keys.size(); key++) {
            if (left[key] == 0 || !ingredient.test(keys.get(key).toStack()))
                continue;
            left[key]--;
            assigned[index] = key;
            if (assign(ingredients, keys, left, assigned, index + 1))
                return true;
            left[key]++;
        }
        return false;
    }

    private static Map<ItemKey, Integer> aggregate(List<ProductionEntry<ItemKey>> entries) {
        Map<ItemKey, Integer> items = new LinkedHashMap<>();
        for (ProductionEntry<ItemKey> entry : entries)
            items.merge(entry.key(), entry.count(), Integer::sum);
        return items;
    }

    // --- the machine's own recipe lists --------------------------------------------------------------------------

    /**
     * The candidate lists of each recipe set (review fix, Create API 1): per {@link RecipeManager} instance, which a
     * {@code /reload} replaces, and per machine kind and {@link Options}, every candidate by its result item. One scan
     * of all recipes fills a kind's map; every later check, and every veto of a box a port offers again and again, is a
     * map lookup, the way Create's own {@code RecipeFinder} caches the saw's and the basins' searches. Weak keys, so an
     * old recipe set goes with its server.
     */
    private static final Map<RecipeManager, Map<IndexKey, Index>> INDEX = new WeakHashMap<>();

    /**
     * A machine kind's candidates: by result item, and the recipes that make fluids and no item by each fluid's registry
     * id (issue #91). A recipe that makes an item and a fluid is listed under its item only.
     */
    public record Index(Map<Item, List<Candidate>> byItem, Map<String, List<Candidate>> byFluid) {
        public Index {
            byItem = Map.copyOf(byItem);
            byFluid = Map.copyOf(byFluid);
        }
    }

    private record IndexKey(SelectorMachine.Kind kind, Options options) {
    }

    /**
     * Every recipe of the machine kind whose result item is {@code result}, as candidates: from the cache of the
     * level's current recipe set, filled on the first lookup of the kind and options. Public for the GameTests, which
     * check that a second lookup does not scan again.
     */
    public static List<Candidate> candidatesFor(Level level, SelectorMachine.Kind kind, Item result, Options options) {
        return indexOf(level, kind, options).byItem().getOrDefault(result, List.of());
    }

    /**
     * Every recipe of the machine kind that makes the fluid {@code fluid} (its registry id) and no item, as candidates,
     * from the same cache as {@link #candidatesFor} (issue #91).
     */
    public static List<Candidate> candidatesForFluid(Level level, SelectorMachine.Kind kind, String fluid,
            Options options) {
        Objects.requireNonNull(fluid, "fluid");
        return indexOf(level, kind, options).byFluid().getOrDefault(fluid, List.of());
    }

    private static Index indexOf(Level level, SelectorMachine.Kind kind, Options options) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(options, "options");
        RecipeManager recipes = level.getRecipeManager();
        Map<IndexKey, Index> perSet;
        synchronized (INDEX) {
            perSet = INDEX.computeIfAbsent(recipes, ignored -> new ConcurrentHashMap<>());
        }
        return perSet.computeIfAbsent(new IndexKey(kind, options),
                key -> index(kind, recipes.getRecipes(), options, level.registryAccess()));
    }

    /**
     * The candidates among {@code recipes} the machine kind {@code kind} would take, by result item; recipes Create
     * ignores in automation are left out exactly where the machine leaves them out (review fix, Create API 2): the saw
     * for every recipe ({@code SawBlockEntity#getRecipes}), the Mixer and the Press only for the crafting recipes they
     * borrow, never for their own mixing and compacting recipes ({@code #matchStaticFilters} of both). Public for the
     * GameTests, which feed it recipes no data pack has.
     */
    public static Index index(SelectorMachine.Kind kind, Iterable<? extends RecipeHolder<?>> recipes, Options options,
            HolderLookup.Provider registries) {
        Map<Item, List<Candidate>> byItem = new HashMap<>();
        Map<String, List<Candidate>> byFluid = new HashMap<>();
        for (RecipeHolder<?> holder : recipes) {
            if (!accepts(kind, holder, options))
                continue;
            Candidate candidate = candidateOf(holder.value(), registries);
            if (candidate == null)
                continue;
            if (candidate.primary() != null) {
                byItem.computeIfAbsent(candidate.primary(), ignored -> new ArrayList<>()).add(candidate);
                continue;
            }
            Set<String> fluids = new LinkedHashSet<>();
            for (FluidOutput output : candidate.fluidResults())
                fluids.add(output.fluid());
            for (String fluid : fluids)
                byFluid.computeIfAbsent(fluid, ignored -> new ArrayList<>()).add(candidate);
        }
        return new Index(frozen(byItem), frozen(byFluid));
    }

    private static <T> Map<T, List<Candidate>> frozen(Map<T, List<Candidate>> found) {
        Map<T, List<Candidate>> frozen = new HashMap<>(found.size());
        found.forEach((key, list) -> frozen.put(key, List.copyOf(list)));
        return frozen;
    }

    /** Whether the machine kind would take {@code holder} at all, mirroring Create's static recipe filters. */
    private static boolean accepts(SelectorMachine.Kind kind, RecipeHolder<?> holder, Options options) {
        RecipeType<?> type = holder.value().getType();
        return switch (kind) {
            case SAW -> (type == AllRecipeTypes.CUTTING.getType() || type == RecipeType.STONECUTTING)
                    && !AllRecipeTypes.shouldIgnoreInAutomation(holder);
            case MIXER_BASIN -> mixerTakes(holder, options);
            case PRESS_BASIN -> pressTakes(holder, options);
            case BASIN_ALONE -> mixerTakes(holder, options) || pressTakes(holder, options);
        };
    }

    /** {@code MechanicalMixerBlockEntity#matchStaticFilters}: the automation filter only on the crafting branch. */
    private static boolean mixerTakes(RecipeHolder<?> holder, Options options) {
        Recipe<?> recipe = holder.value();
        if (recipe.getType() == AllRecipeTypes.MIXING.getType())
            return true;
        return recipe instanceof CraftingRecipe && !(recipe instanceof ShapedRecipe) && options.shapelessInMixer()
                && nonEmpty(recipe.getIngredients()).size() > 1 && !MechanicalPressBlockEntity.canCompress(recipe)
                && !AllRecipeTypes.shouldIgnoreInAutomation(holder);
    }

    /** {@code MechanicalPressBlockEntity#matchStaticFilters}: the automation filter only on the crafting branch. */
    private static boolean pressTakes(RecipeHolder<?> holder, Options options) {
        Recipe<?> recipe = holder.value();
        if (recipe.getType() == AllRecipeTypes.COMPACTING.getType())
            return true;
        return recipe instanceof CraftingRecipe && !(recipe instanceof MechanicalCraftingRecipe)
                && options.squareInPress() && MechanicalPressBlockEntity.canCompress(recipe)
                && !AllRecipeTypes.shouldIgnoreInAutomation(holder);
    }

    /** A recipe as a candidate, or {@code null} if it makes neither an item nor a fluid. */
    private static Candidate candidateOf(Recipe<?> recipe, HolderLookup.Provider registries) {
        List<Ingredient> ingredients = nonEmpty(recipe.getIngredients());
        if (recipe instanceof ProcessingRecipe<?, ?> processing) {
            List<Output> outputs = new ArrayList<>();
            for (ProcessingOutput output : processing.getRollableResults())
                outputs.add(new Output(output.getStack(), output.getChance()));
            List<FluidOutput> fluids = new ArrayList<>();
            for (FluidStack fluid : processing.getFluidResults()) {
                if (!fluid.isEmpty())
                    fluids.add(new FluidOutput(PatternFluids.idOf(fluid.getFluid()), fluid.getAmount()));
            }
            if (outputs.isEmpty() && fluids.isEmpty())
                return null;
            List<FluidNeeds.Need> needs = new ArrayList<>(processing.getFluidIngredients().size());
            for (SizedFluidIngredient fluid : processing.getFluidIngredients())
                needs.add(needOf(fluid));
            return new Candidate(ingredients, outputs, needs, fluids, false);
        }
        ItemStack made = recipe.getResultItem(registries);
        if (made.isEmpty())
            return null;
        return new Candidate(ingredients, List.of(new Output(made, 1.0F)), false,
                recipe.getType() == RecipeType.STONECUTTING);
    }

    /** A recipe's fluid ingredient as the check pairs it: the fluids it accepts by registry id, and its amount. */
    private static FluidNeeds.Need needOf(SizedFluidIngredient fluid) {
        return new FluidNeeds.Need(id -> acceptsFluid(fluid, id), fluid.amount());
    }

    private static boolean acceptsFluid(SizedFluidIngredient fluid, String id) {
        Optional<Fluid> found = PatternFluids.resolve(id);
        return found.isPresent() && fluid.ingredient().test(new FluidStack(found.get(), FluidType.BUCKET_VOLUME));
    }

    private static List<Ingredient> nonEmpty(List<Ingredient> ingredients) {
        List<Ingredient> kept = new ArrayList<>(ingredients.size());
        for (Ingredient ingredient : ingredients) {
            if (!ingredient.isEmpty())
                kept.add(ingredient);
        }
        return kept;
    }
}
