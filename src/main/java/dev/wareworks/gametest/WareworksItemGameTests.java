package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.simibubi.create.AllRecipeTypes;
import com.simibubi.create.content.kinetics.crafter.MechanicalCraftingInput;
import com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe;
import com.simibubi.create.content.kinetics.crafter.RecipeGridHandler;
import com.tterrag.registrate.util.entry.ItemProviderEntry;
import com.tterrag.registrate.util.entry.RegistryEntry;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneJobSummary;
import dev.wareworks.content.display.CraneStatusDisplaySource;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksCreativeTabs;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Item-level content checks (M4, ingredients pinned in M9): every Wareworks block item has its recipe loaded by the
 * server's recipe manager with exactly the ingredients it should have, the recipes cannot be confused with one another,
 * and the creative tab lists the items in building order with the stacker crane as icon.
 * <p>
 * Recipes are hand-written JSON in {@code data/wareworks/recipe/<item>.json} (1.21.1 format). A recipe whose JSON does
 * not parse, or that names an item or tag that does not exist, is skipped by the recipe manager with a "Parsing error
 * loading recipe" log line; {@link #recipesLoaded} turns that into a test failure, and also pins every ingredient, so a
 * later silent rebalance fails here instead of shipping.
 * <p>
 * Create's items are looked up by id inside the tests, never in a static initializer: this holder class is loaded while
 * NeoForge scans for {@link GameTestHolder} annotations, which need not be after Create has filled the item registry.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class WareworksItemGameTests {
    /** Mechanical crafting yields one crane; shaped recipes as rebalanced in M9 (ADR-015). */
    private static final int ONE = 1;
    /** Rails per craft since the M9 rebalance (was 8): aisle length is capacity, so it carries a real cost. */
    private static final int RAILS_PER_CRAFT = 4;
    /** Crane door parts per craft (issue #64): a door is usually several parts high. */
    private static final int CRANE_DOOR_PARTS_PER_CRAFT = 2;
    /** Width of the crane's mechanical crafting pattern (3 x 4, mirrored accepted). */
    private static final int CRANE_WIDTH = 3;

    private static final TagKey<Item> IRON_PLATES = itemTag("c", "plates/iron");
    private static final TagKey<Item> BRASS_NUGGETS = itemTag("c", "nuggets/brass");
    /** The rack bays' two material tags (M28): any plank for the wooden one, any brass sheet for the brass one. */
    private static final TagKey<Item> BRASS_PLATES = itemTag("c", "plates/brass");
    private static final TagKey<Item> PLANKS = itemTag("minecraft", "planks");
    /** The copper fluid bay's material (M30): any copper sheet, which in Create is the fluid material. */
    private static final TagKey<Item> COPPER_PLATES = itemTag("c", "plates/copper");
    /** The List Desk's top (issue #59): any wooden slab. */
    private static final TagKey<Item> WOODEN_SLABS = itemTag("minecraft", "wooden_slabs");

    private static final String ANDESITE_ALLOY = "andesite_alloy";
    private static final String ANDESITE_CASING = "andesite_casing";
    private static final String ANDESITE_FUNNEL = "andesite_funnel";
    private static final String BRASS_CASING = "brass_casing";
    private static final String BRASS_FUNNEL = "brass_funnel";
    private static final String BRASS_HAND = "brass_hand";
    private static final String BRASS_NUGGET = "brass_nugget";
    private static final String BRASS_SHEET = "brass_sheet";
    private static final String CLIPBOARD = "clipboard";
    private static final String COGWHEEL = "cogwheel";
    private static final String COMPARATOR = "comparator";
    private static final String COPPER_CASING = "copper_casing";
    private static final String COPPER_SHEET = "copper_sheet";
    private static final String CRAFTER = "crafter";
    private static final String ELECTRON_TUBE = "electron_tube";
    private static final String EMPTY_SCHEMATIC = "empty_schematic";
    private static final String FILTER = "filter";
    private static final String FLUID_PIPE = "fluid_pipe";
    private static final String FLUID_TANK = "fluid_tank";
    private static final String GLASS_PANE = "glass_pane";
    private static final String GLOWSTONE_DUST = "glowstone_dust";
    private static final String ENDER_PEARL = "ender_pearl";
    private static final String INDUSTRIAL_IRON_BLOCK = "industrial_iron_block";
    private static final String IRON_SHEET = "iron_sheet";
    private static final String LARGE_COGWHEEL = "large_cogwheel";
    private static final String MECHANICAL_PUMP = "mechanical_pump";
    private static final String NIXIE_TUBE = "nixie_tube";
    private static final String PRECISION_MECHANISM = "precision_mechanism";
    private static final String ROSE_QUARTZ_LAMP = "rose_quartz_lamp";
    private static final String SHAFT = "shaft";
    private static final String SPOUT = "spout";
    private static final String TRANSMITTER = "transmitter";
    /** A plank for the wooden rack bay's grid; any one of {@link #PLANKS} would do. */
    private static final String OAK_PLANKS = "oak_planks";

    /** A recipe the mod must ship: recipe id = item id, recipe type, result count and the exact ingredients. */
    private record ExpectedRecipe(ItemProviderEntry<?, ?> block, RecipeType<?> type, int count, List<IngredientSpec> ingredients) {
    }

    /**
     * One ingredient slot as written in the recipe JSON: either an exact item ({@code "item": ...}) or an item tag
     * ({@code "tag": ...}). Matching is deliberately strict — a tag where an item is expected (or the other way round)
     * is a different recipe, even when both accept the same stack today.
     */
    private record IngredientSpec(ResourceLocation item, TagKey<Item> tag) {
        static IngredientSpec of(String createPath) {
            return new IngredientSpec(createId(createPath), null);
        }

        /** A vanilla item, for the ingredients that are not Create's ({@code minecraft:comparator}, the Crafter). */
        static IngredientSpec ofVanilla(String path) {
            return new IngredientSpec(ResourceLocation.withDefaultNamespace(path), null);
        }

        static IngredientSpec ofTag(TagKey<Item> tag) {
            return new IngredientSpec(null, tag);
        }

        boolean matches(Ingredient ingredient) {
            if (ingredient.isCustom())
                return false;
            Ingredient.Value[] values = ingredient.getValues();
            if (values.length != 1)
                return false;
            if (tag != null)
                return values[0] instanceof Ingredient.TagValue tagValue && tagValue.tag().equals(tag);
            return values[0] instanceof Ingredient.ItemValue itemValue
                    && itemValue.item().is(BuiltInRegistries.ITEM.get(item));
        }

        @Override
        public String toString() {
            return tag != null ? "#" + tag.location() : item.toString();
        }
    }

    private WareworksItemGameTests() {
    }

    /**
     * A pour trip's goggle row (issue #70, ADR-093) is the pour key with the <b>fluid's</b> name and the millibuckets,
     * not the filling key with the bucket's name: "Pouring Water 750 mB" ({@code LangConsistencyTest} checks the
     * English text; a dedicated server only resolves the vanilla fluid name).
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void craneJobPourNamesTheFluid(GameTestHelper helper) {
        Component row = WareworksLang.craneJob(JobType.POUR, LocationKind.PRODUCTION, Items.WATER_BUCKET, 750)
                .component();
        if (!(row.getContents() instanceof TranslatableContents translatable)) {
            helper.fail("the pour row is not a translatable component: " + row.getString());
            return;
        }
        helper.assertValueEqual(translatable.getKey(), WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_POUR),
                "the pour row's lang key");
        helper.assertValueEqual(translatable.getArgs().length, 2, "the pour row's argument count");
        helper.assertValueEqual(argumentText(translatable.getArgs()[0]), "Water", "the pour row names the fluid");
        helper.assertValueEqual(argumentText(translatable.getArgs()[1]), "750", "the pour row's millibuckets");
        Component fill = WareworksLang.craneJob(JobType.FILL, LocationKind.PRODUCTION, Items.WATER_BUCKET, 1)
                .component();
        helper.assertValueEqual(argumentText(((TranslatableContents) fill.getContents()).getArgs()[0]),
                "Water Bucket", "a fill trip still names the bucket");

        // The Crane Status display's job row says the same: the fluid and its millibuckets, not "Water Bucket x750".
        RackPosition bay = RackPosition.of(3, 0, Side.RIGHT);
        RackPosition station = RackPosition.of(0, 0, Side.LEFT);
        Component display = CraneStatusDisplaySource.jobLine(new CraneJobSummary(JobType.POUR, Items.WATER_BUCKET, 750,
                bay, station, LocationKind.PRODUCTION));
        helper.assertValueEqual(display.getString(), "Pouring Water 750 mB", "the display's pour row");
        Component item = CraneStatusDisplaySource.jobLine(new CraneJobSummary(JobType.RETRIEVE, Items.WATER_BUCKET, 2,
                bay, station, LocationKind.PRODUCTION));
        helper.assertValueEqual(item.getString(), "Water Bucket x2", "an item trip's display row is unchanged");
        helper.succeed();
    }

    private static String argumentText(Object argument) {
        return argument instanceof Component component ? component.getString() : String.valueOf(argument);
    }

    /**
     * Every Wareworks item has exactly the recipe it should have — type, result count, ingredients — and no other
     * Wareworks recipe exists.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void recipesLoaded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RecipeManager recipes = level.getRecipeManager();
        HolderLookup.Provider registries = level.registryAccess();
        List<ExpectedRecipe> expected = expectedRecipes();

        for (ExpectedRecipe recipe : expected) {
            Item item = recipe.block().asItem();
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            Optional<RecipeHolder<?>> holder = recipes.byKey(id);
            helper.assertTrue(holder.isPresent(), "recipe " + id + " is not loaded (see 'Parsing error loading recipe' in the log)");
            helper.assertValueEqual(holder.get().value().getType(), recipe.type(), "recipe type of " + id);
            ItemStack result = holder.get().value().getResultItem(registries);
            helper.assertTrue(result.is(item), "recipe " + id + " makes " + result);
            helper.assertValueEqual(result.getCount(), recipe.count(), "result count of " + id);
            assertIngredients(helper, id, holder.get(), recipe.ingredients());
        }
        // Recipe-unlock advancements. Without one, vanilla never lists the recipe in the recipe book: RecipeCollection
        // only keeps recipes the player's RecipeBook contains, and nothing else puts them there. Create's own
        // mechanical crafting recipes ship no advancement either (mechanical crafting has no vanilla recipe-book
        // category), so the stacker crane has none and is found through JEI/EMI only.
        ServerAdvancementManager advancements = level.getServer().getAdvancements();
        for (ExpectedRecipe recipe : expected) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(recipe.block().asItem());
            ResourceLocation advancementId = ResourceLocation.fromNamespaceAndPath(id.getNamespace(),
                    "recipes/misc/" + id.getPath());
            AdvancementHolder holder = advancements.get(advancementId);
            if (recipe.type() != RecipeType.CRAFTING) {
                helper.assertTrue(holder == null, "mechanical crafting cannot appear in the recipe book, so "
                        + advancementId + " must not exist");
                continue;
            }
            helper.assertTrue(holder != null, "missing recipe unlock advancement " + advancementId
                    + ": the recipe would never show up in the vanilla recipe book");
            helper.assertValueEqual(holder.value().rewards().recipes(), List.of(id),
                    "recipes unlocked by " + advancementId);
        }

        for (RegistryEntry<Item, Item> entry : Wareworks.registrate().<Item, Item>getAll(Registries.ITEM))
            helper.assertTrue(recipes.byKey(entry.getId()).isPresent(), "item " + entry.getId() + " has no recipe");
        long wareworksRecipes = recipes.getRecipeIds().filter(id -> id.getNamespace().equals(Wareworks.ID)).count();
        helper.assertValueEqual(wareworksRecipes, (long) expected.size(), "number of wareworks recipes");
        helper.succeed();
    }

    /**
     * No two Wareworks recipes can be confused: each one's own grid crafts exactly its own block, and no two of them
     * share an ingredient set. The andesite family is the reason — input, output and interface are built from the same
     * andesite casing and funnel, so the output carries brass nuggets (M9) instead of differing from the input only by
     * arrangement, and none of the three shadows another in the crafting table.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void recipesAreUnambiguous(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RecipeManager recipes = level.getRecipeManager();

        ItemStack casing = stack(ANDESITE_CASING);
        ItemStack funnel = stack(ANDESITE_FUNNEL);
        ItemStack nugget = stack(BRASS_NUGGET);
        ItemStack none = ItemStack.EMPTY;

        // Input: funnel over casing. Output: casing over funnel, flanked by brass nuggets. Interface: shapeless.
        CraftingInput input = grid(1, 2, funnel, casing);
        CraftingInput output = grid(3, 2, none, casing, none, nugget, funnel, nugget);
        CraftingInput anInterface = grid(3, 1, casing, funnel, nugget);
        assertCrafts(helper, recipes, level, input, WareworksBlocks.WAREHOUSE_INPUT.asItem(), ONE);
        assertCrafts(helper, recipes, level, output, WareworksBlocks.WAREHOUSE_OUTPUT.asItem(), ONE);
        assertCrafts(helper, recipes, level, anInterface, WareworksBlocks.WAREHOUSE_INTERFACE.asItem(), ONE);

        // The remaining shaped recipes, each on its own grid.
        ItemStack tube = stack(ELECTRON_TUBE);
        ItemStack nixie = stack(NIXIE_TUBE);
        ItemStack brass = stack(BRASS_CASING);
        ItemStack mechanism = stack(PRECISION_MECHANISM);
        ItemStack alloy = stack(ANDESITE_ALLOY);
        ItemStack iron = stack(INDUSTRIAL_IRON_BLOCK);
        CraftingInput controller = grid(3, 3, none, nixie, none, tube, brass, tube, none, mechanism, none);
        CraftingInput terminal = grid(3, 3, nixie, none, nixie, tube, brass, tube, none, mechanism, none);
        CraftingInput rail = grid(3, 3, none, iron, none, alloy, iron, alloy, none, stack(SHAFT), none);
        ItemStack brassFunnel = stack(BRASS_FUNNEL);
        CraftingInput production = grid(3, 3, none, brassFunnel, none, brassFunnel, brass, brassFunnel, none, alloy,
                none);
        assertCrafts(helper, recipes, level, controller, WareworksBlocks.WAREHOUSE_CONTROLLER.asItem(), ONE);
        assertCrafts(helper, recipes, level, terminal, WareworksBlocks.WAREHOUSE_TERMINAL.asItem(), ONE);
        assertCrafts(helper, recipes, level, rail, WareworksBlocks.WAREHOUSE_RAIL.asItem(), RAILS_PER_CRAFT);
        CraftingInput keeper = grid(3, 3, none, vanilla(COMPARATOR), none, tube, brass, tube, none, alloy, none);
        // The home point is the cheapest member of all, because it holds nothing: andesite plus the lamp a player sees
        // on it (M21, ADR-034).
        CraftingInput homePoint = grid(3, 2, none, stack(ROSE_QUARTZ_LAMP), none, alloy, casing, alloy);
        // The three rack bays: the same open frame three times, so each one's grid has to craft its own tier and
        // nothing else (M28). The wooden one is the only Wareworks recipe built from a vanilla material, which is
        // what makes it buildable before any machine exists.
        ItemStack plank = vanilla(OAK_PLANKS);
        ItemStack sheet = stack(BRASS_SHEET);
        CraftingInput woodBay = grid(3, 3, plank, plank, plank, alloy, none, alloy, plank, plank, plank);
        CraftingInput andesiteBay = grid(3, 3, alloy, alloy, alloy, casing, none, casing, alloy, alloy, alloy);
        CraftingInput brassBay = grid(3, 3, sheet, sheet, sheet, brass, none, brass, sheet, sheet, sheet);
        assertCrafts(helper, recipes, level, woodBay, WareworksBlocks.RACK_BAY_WOOD.asItem(), ONE);
        assertCrafts(helper, recipes, level, andesiteBay, WareworksBlocks.RACK_BAY_ANDESITE.asItem(), ONE);
        assertCrafts(helper, recipes, level, brassBay, WareworksBlocks.RACK_BAY_BRASS.asItem(), ONE);
        // The two fluid bays (M30): the same vessel, CLOSED, which is what keeps a tank's grid out of a rack's way -
        // the brass fluid bay differs from the brass rack bay by its filled middle and by a copper casing, not by
        // arrangement alone. The sheet in the middle is deliberately the shell's own material.
        ItemStack copperSheet = stack(COPPER_SHEET);
        ItemStack copperCasing = stack(COPPER_CASING);
        CraftingInput copperTank = grid(3, 3, copperSheet, copperSheet, copperSheet, copperCasing, copperSheet,
                copperCasing, copperSheet, copperSheet, copperSheet);
        CraftingInput brassTank = grid(3, 3, sheet, sheet, sheet, copperCasing, sheet, copperCasing, sheet, sheet,
                sheet);
        assertCrafts(helper, recipes, level, copperTank, WareworksBlocks.FLUID_BAY_COPPER.asItem(), ONE);
        assertCrafts(helper, recipes, level, brassTank, WareworksBlocks.FLUID_BAY_BRASS.asItem(), ONE);
        assertCrafts(helper, recipes, level, production, WareworksBlocks.WAREHOUSE_PRODUCTION.asItem(), ONE);
        // The crafter feeder is a column - mechanism, casing, the vanilla Crafter it feeds (issue #34) - so no other
        // grid of brass casing and precision mechanism can be mistaken for it.
        CraftingInput feeder = grid(1, 3, mechanism, brass, vanilla(CRAFTER));
        assertCrafts(helper, recipes, level, feeder, WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER.asItem(), ONE);
        assertCrafts(helper, recipes, level, keeper, WareworksBlocks.WAREHOUSE_STOCK_KEEPER.asItem(), ONE);
        // The Recipe Selector (ADR-085) is a column - a List Filter over an andesite casing over an electron tube -
        // the filter it sets, and no Create recipe uses that column.
        CraftingInput selector = grid(1, 3, stack(FILTER), casing, tube);
        assertCrafts(helper, recipes, level, selector, WareworksBlocks.RECIPE_SELECTOR.asItem(), ONE);
        // The Ender Recipe Selector (ADR-085) is the local one's upgrade, a column again: an ender pearl over the
        // Recipe Selector over a brass casing.
        CraftingInput enderSelector = grid(1, 3, vanilla(ENDER_PEARL),
                new ItemStack(WareworksBlocks.RECIPE_SELECTOR.asItem()), brass);
        assertCrafts(helper, recipes, level, enderSelector, WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem(), ONE);
        // The optimizer (issue #46) is the keeper's shape with Create's brass hand on top, the crane's own grabber: it
        // is the block that sets the crane moving stock about, where the keeper's comparator only reads it.
        CraftingInput optimizer = grid(3, 3, none, stack(BRASS_HAND), none, tube, brass, tube, none, alloy, none);
        assertCrafts(helper, recipes, level, optimizer, WareworksBlocks.WAREHOUSE_OPTIMIZER.asItem(), ONE);
        assertCrafts(helper, recipes, level, homePoint, WareworksBlocks.WAREHOUSE_HOME_POINT.asItem(), ONE);
        // The Schematicannon Requester (issue #45) is the keeper's shape once more, with Create's empty schematic on
        // top: the one Create item that says "a schematic", and no other Wareworks recipe uses it.
        CraftingInput requester = grid(3, 3, none, stack(EMPTY_SCHEMATIC), none, tube, brass, tube, none, alloy,
                none);
        assertCrafts(helper, recipes, level, requester, WareworksBlocks.SCHEMATICANNON_REQUESTER.asItem(), ONE);
        // The hand truck (issue #37): a handle (shaft) on an andesite frame, an iron nose plate between two cogwheels
        // as wheels. Any iron sheet would do; Create's is the one a player has.
        ItemStack cog = stack(COGWHEEL);
        CraftingInput handTruck = grid(3, 3, none, stack(SHAFT), none, none, alloy, none, cog, stack(IRON_SHEET), cog);
        assertCrafts(helper, recipes, level, handTruck, WareworksItems.HAND_TRUCK.asItem(), ONE);
        // The Warehouse Remote (issue #44): Create's transmitter as the aerial over an ender pearl in a brass shell.
        CraftingInput remote = grid(3, 3, none, stack(TRANSMITTER), none, sheet, vanilla(ENDER_PEARL), sheet, none,
                sheet, none);
        assertCrafts(helper, recipes, level, remote, WareworksItems.WAREHOUSE_REMOTE.asItem(), ONE);
        // The three upgrade kits (ADR-083): each is its target bay's grid less what the old bay keeps, so a kit is
        // the bay's frame material in two columns around the casings, and the fluid kit the brass tank's shell.
        CraftingInput andesiteKit = grid(3, 2, alloy, casing, alloy, alloy, casing, alloy);
        CraftingInput brassKit = grid(3, 2, sheet, brass, sheet, sheet, brass, sheet);
        CraftingInput fluidKit = grid(3, 3, sheet, sheet, sheet, none, sheet, none, sheet, sheet, sheet);
        assertCrafts(helper, recipes, level, andesiteKit, WareworksItems.RACK_UPGRADE_KIT_ANDESITE.asItem(), ONE);
        assertCrafts(helper, recipes, level, brassKit, WareworksItems.RACK_UPGRADE_KIT_BRASS.asItem(), ONE);
        assertCrafts(helper, recipes, level, fluidKit, WareworksItems.FLUID_BAY_UPGRADE_KIT_BRASS.asItem(), ONE);
        // The Crane Beacon: a column of glass pane, glowstone dust and a brass sheet.
        CraftingInput beacon = grid(1, 3, vanilla(GLASS_PANE), vanilla(GLOWSTONE_DUST), sheet);
        assertCrafts(helper, recipes, level, beacon, WareworksItems.CRANE_BEACON.asItem(), ONE);
        // The Crane Fluid Tank (issue #70): a fluid tank, a mechanical pump and two fluid pipes, in any arrangement.
        CraftingInput fluidTank = grid(2, 2, stack(FLUID_TANK), stack(FLUID_PIPE), stack(MECHANICAL_PUMP),
                stack(FLUID_PIPE));
        assertCrafts(helper, recipes, level, fluidTank, WareworksItems.CRANE_FLUID_TANK.asItem(), ONE);
        // The fluid filling station (ADR-095): a spout over a copper casing between two brass nuggets.
        CraftingInput fillingStation = grid(3, 2, none, stack(SPOUT), none, nugget, stack(COPPER_CASING), nugget);
        assertCrafts(helper, recipes, level, fillingStation, WareworksBlocks.FLUID_FILLING_STATION.asItem(), ONE);

        // The crane is mechanical crafting. MechanicalCraftingRecipe#matches rejects every input that is not a
        // MechanicalCraftingInput, so the grid has to be built the way a crafter tower builds it.
        ItemStack[] cranePattern = {
                stack(IRON_SHEET), tube, none,
                stack(IRON_SHEET), mechanism, stack(BRASS_HAND),
                stack(IRON_SHEET), brass, none,
                alloy, stack(LARGE_COGWHEEL), alloy };
        ResourceLocation craneId = BuiltInRegistries.ITEM.getKey(WareworksBlocks.STACKER_CRANE.asItem());
        MechanicalCraftingInput crane = crafterGrid(level.registryAccess(), CRANE_WIDTH, cranePattern);
        RecipeType<MechanicalCraftingRecipe> mechanical = AllRecipeTypes.MECHANICAL_CRAFTING.getType();
        Optional<RecipeHolder<MechanicalCraftingRecipe>> craneRecipe = recipes.getRecipeFor(mechanical, crane, level);
        helper.assertTrue(craneRecipe.isPresent(), "the stacker crane pattern crafts nothing in a mechanical crafter");
        helper.assertValueEqual(craneRecipe.get().id(), craneId, "recipe found for the stacker crane pattern");

        // The recipe ships accept_mirrored, which is live behaviour and not decoration: MechanicalCraftingRecipe#matches
        // delegates to the vanilla pattern (which tries the horizontal mirror) only while acceptsMirrored(), and runs a
        // hand-rolled scan without any symmetry otherwise. The crane's pattern is not symmetrical, so the two branches
        // disagree about the mirror image — without this assertion a flipped flag would ship unnoticed.
        MechanicalCraftingInput mirroredCrane = crafterGrid(level.registryAccess(), CRANE_WIDTH,
                mirrorRows(CRANE_WIDTH, cranePattern));
        Optional<RecipeHolder<MechanicalCraftingRecipe>> mirrored = recipes.getRecipeFor(mechanical, mirroredCrane, level);
        helper.assertTrue(mirrored.isPresent(),
                "the mirrored stacker crane pattern crafts nothing: accept_mirrored is no longer in effect");
        helper.assertValueEqual(mirrored.get().id(), craneId, "recipe found for the mirrored stacker crane pattern");

        // ... and none of it makes a Wareworks block in a crafting table. The whole 3 x 4 pattern cannot even be laid
        // out in one (and is a different recipe type anyway), so what a player can really hit is a 3 x 3 window of it.
        assertNoWareworksRecipe(helper, recipes, level, grid(CRANE_WIDTH, 4, cranePattern), "the 3 x 4 crane pattern");
        for (int top = 0; top + 3 <= 4; top++) {
            ItemStack[] window = Arrays.copyOfRange(cranePattern, top * CRANE_WIDTH, (top + 3) * CRANE_WIDTH);
            assertNoWareworksRecipe(helper, recipes, level, grid(CRANE_WIDTH, 3, window),
                    "rows " + top + "-" + (top + 2) + " of the crane pattern");
        }

        // No two Wareworks recipes share an ingredient set (ADR-015): the hard rule is that none of them may be
        // reachable from another's grid, the house rule above it is that they differ by what they cost rather than by
        // arrangement alone. Signatures are the accepted item ids, so a tag and an item spelling of the same stack
        // collide instead of slipping through.
        Map<String, ResourceLocation> byIngredients = new HashMap<>();
        for (ExpectedRecipe recipe : expectedRecipes()) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(recipe.block().asItem());
            String signature = signatureOf(recipes.byKey(id).orElseThrow());
            ResourceLocation clash = byIngredients.put(signature, id);
            helper.assertTrue(clash == null, id + " and " + clash + " are made from the same ingredients ["
                    + signature + "]: they would differ only by arrangement");
        }
        helper.succeed();
    }

    /** The creative tab lists the items in building order and shows the stacker crane as its icon. */
    @GameTest(template = EMPTY_7X5X7)
    public static void creativeTabOrderAndIcon(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CreativeModeTabs.tryRebuildTabContents(level.enabledFeatures(), false, level.registryAccess());
        CreativeModeTab tab = WareworksCreativeTabs.BASE.get();
        List<Item> shown = tab.getDisplayItems().stream().map(ItemStack::getItem).toList();
        helper.assertValueEqual(shown, List.of(WareworksBlocks.STACKER_CRANE.asItem(), WareworksBlocks.WAREHOUSE_RAIL.asItem(),
                // The crane door's sill and part directly after the rail (issue #64): the sill is a rail.
                WareworksBlocks.CRANE_DOOR_SILL.asItem(), WareworksBlocks.CRANE_DOOR.asItem(),
                WareworksBlocks.WAREHOUSE_CONTROLLER.asItem(), WareworksBlocks.WAREHOUSE_INTERFACE.asItem(),
                // The three rack bays stand directly after the interface, weakest first (M28, issue #20): an
                // interface turns somebody else's inventory into a storage location, a bay is one.
                WareworksBlocks.RACK_BAY_WOOD.asItem(), WareworksBlocks.RACK_BAY_ANDESITE.asItem(),
                WareworksBlocks.RACK_BAY_BRASS.asItem(),
                // The two fluid bays follow the item ones, weakest first (M30, issue #21): the same block for the
                // other kind of goods, and there is deliberately no wooden and no andesite one.
                WareworksBlocks.FLUID_BAY_COPPER.asItem(), WareworksBlocks.FLUID_BAY_BRASS.asItem(),
                WareworksBlocks.WAREHOUSE_INPUT.asItem(), WareworksBlocks.WAREHOUSE_OUTPUT.asItem(),
                // The fluid intake and output right after the item ports (issue #77): the same stations for fluid.
                WareworksBlocks.FLUID_INTAKE.asItem(), WareworksBlocks.FLUID_OUTPUT.asItem(),
                // The fluid filling station right after the fluid output (ADR-095): it shares the output's kind.
                WareworksBlocks.FLUID_FILLING_STATION.asItem(),
                WareworksBlocks.WAREHOUSE_TERMINAL.asItem(), WareworksBlocks.WAREHOUSE_PRODUCTION.asItem(),
                // The crafter feeder directly after the station whose machine it is (issue #34).
                WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER.asItem(),
                // The Recipe Selector after the feeder (ADR-085): the other way a station gets its machine to make
                // the right thing.
                WareworksBlocks.RECIPE_SELECTOR.asItem(),
                // The Ender Recipe Selector right after the local one, of which it is the upgrade.
                WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem(),
                WareworksBlocks.WAREHOUSE_STOCK_KEEPER.asItem(),
                // The optimizer directly after the keeper (issue #46): both act on what the warehouse holds.
                WareworksBlocks.WAREHOUSE_OPTIMIZER.asItem(), WareworksBlocks.WAREHOUSE_HOME_POINT.asItem(),
                // The Schematicannon Requester (issue #45): it reaches out of the warehouse to another machine.
                WareworksBlocks.SCHEMATICANNON_REQUESTER.asItem(),
                // The List Desk is the last block (issue #59): it stands outside the warehouse and writes the lists
                // a terminal reads.
                WareworksBlocks.LIST_DESK.asItem(),
                // The three upgrade kits are the first items after the blocks (ADR-083), rack kits weakest first,
                // then the fluid kit.
                WareworksItems.RACK_UPGRADE_KIT_ANDESITE.asItem(), WareworksItems.RACK_UPGRADE_KIT_BRASS.asItem(),
                WareworksItems.FLUID_BAY_UPGRADE_KIT_BRASS.asItem(),
                // The Crane Beacon right after the kits: it is the crane's own upgrade, and the Crane Fluid Tank, the
                // other upgrade of the same slot, right after it (issue #70).
                WareworksItems.CRANE_BEACON.asItem(), WareworksItems.CRANE_FLUID_TANK.asItem(),
                // The hand truck is no block, so it stands after every block (issue #37), and the Warehouse Remote
                // after it (issue #44).
                WareworksItems.HAND_TRUCK.asItem(), WareworksItems.WAREHOUSE_REMOTE.asItem()),
                "creative tab order");
        helper.assertTrue(tab.getIconItem().is(WareworksBlocks.STACKER_CRANE.asItem()), "creative tab icon: " + tab.getIconItem());
        helper.succeed();
    }

    /**
     * The recipes as they must be on disk (M9 rebalance): the crane shows its grabber (brass hand), the rail is a
     * mechanical track (shaft) at half the old yield, the terminal sits at controller tier (precision mechanism) and
     * the output is the brass member of the andesite family (brass nuggets).
     */
    private static List<ExpectedRecipe> expectedRecipes() {
        return List.of(
                new ExpectedRecipe(WareworksBlocks.STACKER_CRANE, AllRecipeTypes.MECHANICAL_CRAFTING.getType(), ONE,
                        List.of(IngredientSpec.ofTag(IRON_PLATES), IngredientSpec.ofTag(IRON_PLATES),
                                IngredientSpec.ofTag(IRON_PLATES), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(PRECISION_MECHANISM), IngredientSpec.of(BRASS_HAND),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(LARGE_COGWHEEL), IngredientSpec.of(ANDESITE_ALLOY))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_RAIL, RecipeType.CRAFTING, RAILS_PER_CRAFT,
                        List.of(IngredientSpec.of(INDUSTRIAL_IRON_BLOCK), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(INDUSTRIAL_IRON_BLOCK), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(SHAFT))),
                // The crane door (issue #64), andesite tier: the sill is a rail in an andesite casing with an iron
                // plate, a door part is andesite alloy between two iron plates (two parts per craft).
                new ExpectedRecipe(WareworksBlocks.CRANE_DOOR_SILL, RecipeType.CRAFTING, ONE,
                        List.of(new IngredientSpec(WareworksBlocks.WAREHOUSE_RAIL.getId(), null),
                                IngredientSpec.of(ANDESITE_CASING), IngredientSpec.ofTag(IRON_PLATES))),
                new ExpectedRecipe(WareworksBlocks.CRANE_DOOR, RecipeType.CRAFTING, CRANE_DOOR_PARTS_PER_CRAFT,
                        List.of(IngredientSpec.ofTag(IRON_PLATES), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.ofTag(IRON_PLATES))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_CONTROLLER, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(NIXIE_TUBE), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(PRECISION_MECHANISM))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_INTERFACE, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(ANDESITE_CASING), IngredientSpec.of(ANDESITE_FUNNEL),
                                IngredientSpec.ofTag(BRASS_NUGGETS))),
                // The three rack bays (M28, issue #20): one rack in three materials, and the ladder is "the same
                // frame, one material up". The wooden one is deliberately the cheapest block this mod has after the
                // rail - planks and two andesite alloy, no machine anywhere in its chain - because the owner settled
                // that a bay comes before the crane: a better barrel, built long before a warehouse exists.
                new ExpectedRecipe(WareworksBlocks.RACK_BAY_WOOD, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(PLANKS), IngredientSpec.ofTag(PLANKS),
                                IngredientSpec.ofTag(PLANKS), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.ofTag(PLANKS),
                                IngredientSpec.ofTag(PLANKS), IngredientSpec.ofTag(PLANKS))),
                new ExpectedRecipe(WareworksBlocks.RACK_BAY_ANDESITE, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.of(ANDESITE_CASING),
                                IngredientSpec.of(ANDESITE_CASING), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.of(ANDESITE_ALLOY))),
                new ExpectedRecipe(WareworksBlocks.RACK_BAY_BRASS, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.of(BRASS_CASING),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES))),
                // The two fluid bays (M30, issue #21): the same vessel in two materials, and a CLOSED one — a tank has
                // no open front, which is also what keeps each of these grids out of the rack bays' way. The casing
                // stays copper in both, because in Create fluids are copper, so the ladder is "the same tank, one
                // material up" and the copper one is buildable the day a player has a pump.
                new ExpectedRecipe(WareworksBlocks.FLUID_BAY_COPPER, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(COPPER_PLATES), IngredientSpec.ofTag(COPPER_PLATES),
                                IngredientSpec.ofTag(COPPER_PLATES), IngredientSpec.of(COPPER_CASING),
                                IngredientSpec.ofTag(COPPER_PLATES), IngredientSpec.of(COPPER_CASING),
                                IngredientSpec.ofTag(COPPER_PLATES), IngredientSpec.ofTag(COPPER_PLATES),
                                IngredientSpec.ofTag(COPPER_PLATES))),
                new ExpectedRecipe(WareworksBlocks.FLUID_BAY_BRASS, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.of(COPPER_CASING),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.of(COPPER_CASING),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_INPUT, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(ANDESITE_FUNNEL), IngredientSpec.of(ANDESITE_CASING))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_OUTPUT, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(ANDESITE_CASING), IngredientSpec.ofTag(BRASS_NUGGETS),
                                IngredientSpec.of(ANDESITE_FUNNEL), IngredientSpec.ofTag(BRASS_NUGGETS))),
                // The fluid intake (issue #77): a fluid tank over a copper casing, unlocked by the copper fluid bay.
                new ExpectedRecipe(WareworksBlocks.FLUID_INTAKE, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(FLUID_TANK), IngredientSpec.of(COPPER_CASING))),
                // The fluid output (issue #77): a copper casing over a fluid tank between two brass nuggets.
                new ExpectedRecipe(WareworksBlocks.FLUID_OUTPUT, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(COPPER_CASING), IngredientSpec.ofTag(BRASS_NUGGETS),
                                IngredientSpec.of(FLUID_TANK), IngredientSpec.ofTag(BRASS_NUGGETS))),
                // The fluid filling station (ADR-095): a spout over a copper casing between two brass nuggets.
                new ExpectedRecipe(WareworksBlocks.FLUID_FILLING_STATION, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(SPOUT), IngredientSpec.ofTag(BRASS_NUGGETS),
                                IngredientSpec.of(COPPER_CASING), IngredientSpec.ofTag(BRASS_NUGGETS))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_TERMINAL, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(NIXIE_TUBE), IngredientSpec.of(NIXIE_TUBE),
                                IngredientSpec.of(ELECTRON_TUBE), IngredientSpec.of(BRASS_CASING),
                                IngredientSpec.of(ELECTRON_TUBE), IngredientSpec.of(PRECISION_MECHANISM))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_PRODUCTION, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(BRASS_FUNNEL), IngredientSpec.of(BRASS_FUNNEL),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.of(BRASS_FUNNEL),
                                IngredientSpec.of(ANDESITE_ALLOY))),
                // The crafter feeder (issue #34): a vanilla Crafter in a brass casing with a precision mechanism,
                // because it is brass-tier automation around a machine the player already owns.
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(PRECISION_MECHANISM), IngredientSpec.of(BRASS_CASING),
                                IngredientSpec.ofVanilla(CRAFTER))),
                // The Recipe Selector (ADR-085): andesite tier, the List Filter it stands for and an electron tube.
                new ExpectedRecipe(WareworksBlocks.RECIPE_SELECTOR, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(FILTER), IngredientSpec.of(ANDESITE_CASING),
                                IngredientSpec.of(ELECTRON_TUBE))),
                // The Ender Recipe Selector (ADR-085): the local one, an ender pearl (by tag, as Create's own Wand of
                // Symmetry asks for it) and a brass casing for the far tier.
                new ExpectedRecipe(WareworksBlocks.ENDER_RECIPE_SELECTOR, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(Tags.Items.ENDER_PEARLS),
                                new IngredientSpec(
                                        BuiltInRegistries.ITEM.getKey(WareworksBlocks.RECIPE_SELECTOR.asItem()), null),
                                IngredientSpec.of(BRASS_CASING))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_STOCK_KEEPER, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofVanilla(COMPARATOR), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(ANDESITE_ALLOY))),
                // The optimizer (issue #46): the keeper's tier, with the crane's brass hand in place of its comparator.
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_OPTIMIZER, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(BRASS_HAND), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(ANDESITE_ALLOY))),
                new ExpectedRecipe(WareworksBlocks.WAREHOUSE_HOME_POINT, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(ROSE_QUARTZ_LAMP), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(ANDESITE_CASING), IngredientSpec.of(ANDESITE_ALLOY))),
                // The Schematicannon Requester (issue #45): the keeper's tier, with an empty schematic in place of its
                // comparator, because it serves a Schematicannon.
                new ExpectedRecipe(WareworksBlocks.SCHEMATICANNON_REQUESTER, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(EMPTY_SCHEMATIC), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.of(ELECTRON_TUBE),
                                IngredientSpec.of(ANDESITE_ALLOY))),
                // The List Desk (issue #59): a wooden top over an andesite casing, with the clipboard it writes on.
                new ExpectedRecipe(WareworksBlocks.LIST_DESK, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(WOODEN_SLABS), IngredientSpec.ofTag(WOODEN_SLABS),
                                IngredientSpec.ofTag(WOODEN_SLABS), IngredientSpec.of(CLIPBOARD),
                                IngredientSpec.of(ANDESITE_CASING))),
                // The hand truck (issue #37): andesite tier, cheaper than any warehouse block, because carrying a
                // chest across a base is early-game work.
                new ExpectedRecipe(WareworksItems.HAND_TRUCK, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(SHAFT), IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.of(COGWHEEL),
                                IngredientSpec.ofTag(IRON_PLATES), IngredientSpec.of(COGWHEEL))),
                // The Warehouse Remote (issue #44): brass tier with an ender pearl, because it reaches a terminal from
                // afar, and Create's transmitter, the part of its own linked controller that sends.
                new ExpectedRecipe(WareworksItems.WAREHOUSE_REMOTE, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(TRANSMITTER), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofVanilla(ENDER_PEARL), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES))),
                // The three upgrade kits (ADR-083): the target bay's recipe less what carries over from the old bay -
                // the andesite kit is the andesite bay without the wood bay's two alloys, the brass kit the brass bay
                // less two sheets for the frame the old bay keeps, the fluid kit the brass tank without the two copper
                // casings both fluid tiers share. A kit is always cheaper than a new bay of its target tier.
                new ExpectedRecipe(WareworksItems.RACK_UPGRADE_KIT_ANDESITE, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.of(ANDESITE_CASING),
                                IngredientSpec.of(ANDESITE_ALLOY), IngredientSpec.of(ANDESITE_ALLOY),
                                IngredientSpec.of(ANDESITE_CASING), IngredientSpec.of(ANDESITE_ALLOY))),
                new ExpectedRecipe(WareworksItems.RACK_UPGRADE_KIT_BRASS, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.of(BRASS_CASING),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.of(BRASS_CASING), IngredientSpec.ofTag(BRASS_PLATES))),
                new ExpectedRecipe(WareworksItems.FLUID_BAY_UPGRADE_KIT_BRASS, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES), IngredientSpec.ofTag(BRASS_PLATES),
                                IngredientSpec.ofTag(BRASS_PLATES))),
                // The Crane Beacon: a glass pane over glowstone dust on a brass sheet, unlocked by the crane dock.
                new ExpectedRecipe(WareworksItems.CRANE_BEACON, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.ofVanilla(GLASS_PANE), IngredientSpec.ofVanilla(GLOWSTONE_DUST),
                                IngredientSpec.ofTag(BRASS_PLATES))),
                // The Crane Fluid Tank (issue #70): shapeless, a fluid tank, a mechanical pump and two fluid pipes,
                // unlocked by the crane dock.
                new ExpectedRecipe(WareworksItems.CRANE_FLUID_TANK, RecipeType.CRAFTING, ONE,
                        List.of(IngredientSpec.of(FLUID_TANK), IngredientSpec.of(MECHANICAL_PUMP),
                                IngredientSpec.of(FLUID_PIPE), IngredientSpec.of(FLUID_PIPE))));
    }

    /** Asserts that the recipe's filled slots are exactly the expected ingredients, in any order and with duplicates. */
    private static void assertIngredients(GameTestHelper helper, ResourceLocation id, RecipeHolder<?> holder,
            List<IngredientSpec> expected) {
        List<Ingredient> actual = holder.value().getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).toList();
        helper.assertValueEqual(actual.size(), expected.size(), "number of ingredients of " + id);
        List<IngredientSpec> open = new ArrayList<>(expected);
        for (Ingredient ingredient : actual) {
            boolean matched = false;
            for (Iterator<IngredientSpec> it = open.iterator(); it.hasNext();) {
                if (it.next().matches(ingredient)) {
                    it.remove();
                    matched = true;
                    break;
                }
            }
            helper.assertTrue(matched, "recipe " + id + " has an unexpected ingredient " + describe(ingredient)
                    + "; still expected: " + open);
        }
        helper.assertTrue(open.isEmpty(), "recipe " + id + " is missing the ingredients " + open);
    }

    /** Asserts that this grid crafts exactly that item in a crafting table, and nothing else. */
    private static void assertCrafts(GameTestHelper helper, RecipeManager recipes, ServerLevel level, CraftingInput input,
            Item expected, int count) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(expected);
        Optional<RecipeHolder<CraftingRecipe>> found = recipes.getRecipeFor(RecipeType.CRAFTING, input, level);
        helper.assertTrue(found.isPresent(), "the grid of " + id + " crafts nothing");
        helper.assertValueEqual(found.get().id(), id, "recipe found for the grid of " + id);
        ItemStack result = found.get().value().assemble(input, level.registryAccess());
        helper.assertTrue(result.is(expected), "the grid of " + id + " makes " + result);
        helper.assertValueEqual(result.getCount(), count, "result count for the grid of " + id);
    }

    /** Asserts that this grid makes no Wareworks block in a crafting table (other mods' recipes are their business). */
    private static void assertNoWareworksRecipe(GameTestHelper helper, RecipeManager recipes, ServerLevel level,
            CraftingInput input, String what) {
        Optional<RecipeHolder<CraftingRecipe>> found = recipes.getRecipeFor(RecipeType.CRAFTING, input, level);
        boolean ours = found.isPresent() && found.get().id().getNamespace().equals(Wareworks.ID);
        helper.assertTrue(!ours, what + " must not craft a Wareworks block in a crafting table, but makes "
                + found.map(RecipeHolder::id).orElse(null));
    }

    /** The same pattern with every row reversed, i.e. the horizontal mirror image a mechanical crafter also accepts. */
    private static ItemStack[] mirrorRows(int width, ItemStack... items) {
        ItemStack[] mirrored = new ItemStack[items.length];
        for (int slot = 0; slot < items.length; slot++) {
            int row = slot / width;
            int column = slot % width;
            mirrored[row * width + (width - 1 - column)] = items[slot];
        }
        return mirrored;
    }

    /**
     * A recipe's ingredients as one order-independent string, used to compare two recipes' costs. Each ingredient is
     * resolved to the item ids it actually accepts, not to the way the JSON spells it, so that {@code #c:nuggets/brass}
     * and {@code create:brass_nugget} — the same cost and the same grid to a player — collide here. The strict
     * item-vs-tag comparison stays where it belongs: in {@link IngredientSpec#matches}, which pins the JSON.
     */
    private static String signatureOf(RecipeHolder<?> holder) {
        return holder.value().getIngredients().stream().filter(ingredient -> !ingredient.isEmpty())
                .map(WareworksItemGameTests::acceptedItems).sorted().collect(Collectors.joining(", "));
    }

    /** The item ids an ingredient accepts, sorted — a tag resolved through the server's registry, an item as itself. */
    private static String acceptedItems(Ingredient ingredient) {
        return Arrays.stream(ingredient.getItems()).map(ItemStack::getItem).map(BuiltInRegistries.ITEM::getKey)
                .map(String::valueOf).distinct().sorted().collect(Collectors.joining("|"));
    }

    private static String describe(Ingredient ingredient) {
        if (ingredient.isCustom())
            return "custom ingredient";
        return Arrays.stream(ingredient.getValues()).map(value -> {
            if (value instanceof Ingredient.TagValue tag)
                return "#" + tag.tag().location();
            if (value instanceof Ingredient.ItemValue item)
                return String.valueOf(BuiltInRegistries.ITEM.getKey(item.item().getItem()));
            return value.toString();
        }).sorted().collect(Collectors.joining("|"));
    }

    private static CraftingInput grid(int width, int height, ItemStack... items) {
        return CraftingInput.of(width, height, List.of(items));
    }

    /**
     * The same grid as {@link #grid}, but as the {@link MechanicalCraftingInput} a crafter tower would hand to the
     * recipe manager. Create builds one only from a {@code GroupedItems}, whose grid is filled through its public NBT
     * form; its y axis points up, so pattern row {@code r} (0 = top) sits at {@code y = -r}.
     */
    private static MechanicalCraftingInput crafterGrid(HolderLookup.Provider registries, int width, ItemStack... items) {
        ListTag grid = new ListTag();
        for (int slot = 0; slot < items.length; slot++) {
            if (items[slot].isEmpty())
                continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("x", slot % width);
            entry.putInt("y", -(slot / width));
            entry.put("item", items[slot].saveOptional(registries));
            grid.add(entry);
        }
        CompoundTag tag = new CompoundTag();
        tag.put("Grid", grid);
        RecipeGridHandler.GroupedItems grouped = RecipeGridHandler.GroupedItems.read(tag, registries);
        grouped.calcStats();
        return MechanicalCraftingInput.of(grouped);
    }

    private static ItemStack stack(String createPath) {
        return new ItemStack(BuiltInRegistries.ITEM.get(createId(createPath)));
    }

    /** A vanilla item stack, for the one ingredient that is not Create's ({@code minecraft:comparator}). */
    private static ItemStack vanilla(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(path)));
    }

    private static ResourceLocation createId(String path) {
        return ResourceLocation.fromNamespaceAndPath("create", path);
    }

    private static TagKey<Item> itemTag(String namespace, String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }
}
