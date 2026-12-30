package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.selector.SelectorRecipeCheck;
import dev.wareworks.content.station.CrafterRecipeCheck;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.production.CrafterPatternCheck;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.FluidNeeds;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockRuleEvaluation;
import dev.wareworks.core.stock.StockRuleStatus;
import dev.wareworks.network.ProductionPatternLayPayload;
import dev.wareworks.network.ProductionPatternPayload;
import dev.wareworks.network.ProductionScreenPayload;
import dev.wareworks.util.WareworksLang;
import io.netty.buffer.Unpooled;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * GameTests of a production pattern that <b>makes a fluid</b> (issue #82, ADR-096), slice "station": the pattern
 * slot's model, its save, the edit and lay payloads, the screen state and the server's refusals. What these prove in a
 * real world on top of the unit tests of {@code ProductionPattern}: a fluid result survives a save and a load of the real
 * block entity, an item result and a fluid result replace each other, a fluid result is never one of the pattern's own
 * fluid cells, a fluid without a bucket (Create's tea, a potion) is refused by every path that could write one, a save
 * without a fluid result is byte for byte what the build before issue #82 wrote, the Crafter Feeder and the Recipe
 * Selector refuse a fluid result, and a controller whose aisle holds a fluid pattern answers its item questions without
 * reading an item result that is not there. Nothing here moves an item or a fluid, and no fluid order is started.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidResultPatternGameTests {
    private static final int AISLE_Z = 3;
    private static final int RAILS = 5;
    private static final int TIMEOUT_TICKS = 600;

    private static final RackPosition STATION_RACK = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition ITEM_STATION_RACK = new RackPosition(3, 0, Side.RIGHT);
    private static final RackPosition KEEPER_RACK = new RackPosition(2, 0, Side.LEFT);

    private static final String MILK = "minecraft:milk";
    private static final String WATER = "minecraft:water";
    private static final String CHOCOLATE = "create:chocolate";
    private static final String LAVA = "minecraft:lava";
    private static final String TEA = "create:tea";
    private static final String POTION = "create:potion";

    private static final ItemKey SUGAR = ItemKey.of(Items.SUGAR);
    private static final ItemKey COCOA = ItemKey.of(Items.COCOA_BEANS);
    private static final ItemKey DIRT = ItemKey.of(Items.DIRT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final ItemKey OAK_LOG = ItemKey.of(Items.OAK_LOG);
    private static final ItemKey OAK_PLANKS = ItemKey.of(Items.OAK_PLANKS);
    private static final ItemKey MAGMA = ItemKey.of(Items.MAGMA_BLOCK);
    private static final ItemKey LAVA_BUCKET = ItemKey.of(Items.LAVA_BUCKET);

    /**
     * What {@link ProductionPatterns#save} wrote for {@link #itemOnlyStation()} on the build <b>before</b> issue #82
     * (captured from the unchanged build of commit 35b21a7): a station without a fluid result must keep saving exactly
     * this.
     */
    private static final String GOLDEN_ITEM_ONLY_STATION = "[{Entries:[{Count:1,Entry:0,Item:{id:\"minecraft:dirt\"}},"
            + "{Count:1,Entry:9,Item:{id:\"minecraft:mud\"}}],FluidCells:[{Cell:0,Fluid:\"minecraft:water\",Mb:250},"
            + "{Cell:1,Fluid:\"minecraft:lava\",Mb:100}],Slot:0},{Entries:[{Count:1,Entry:0,Item:{id:\"minecraft:oak_log\"}},"
            + "{Count:2,Entry:4,Item:{id:\"minecraft:oak_log\"}},{Count:12,Entry:9,Item:{id:\"minecraft:oak_planks\"}}],"
            + "Slot:1}]";

    private FluidResultPatternGameTests() {
    }

    // --- helpers -------------------------------------------------------------------------------------------------------

    private static AisleFixture aisle(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(false);
        aisle.production(STATION_RACK);
        aisle.production(ITEM_STATION_RACK);
        return aisle;
    }

    /** Slot 0: 4 sugar, 4 cocoa beans and 1000 mB of milk make 1000 mB of chocolate. */
    private static void chocolatePattern(GameTestHelper helper, WarehouseProductionBlockEntity station) {
        chocolateRuns(helper, station, 0, 4);
    }

    /**
     * Slot {@code slot}: Create's {@code mixing/chocolate} written as {@code runs} runs: {@code runs} sugar and cocoa
     * beans and {@code runs} x 250 mB of milk make {@code runs} x 250 mB of chocolate.
     */
    private static void chocolateRuns(GameTestHelper helper, WarehouseProductionBlockEntity station, int slot, int runs) {
        helper.assertTrue(station.setPatternEntry(slot, 0, SUGAR, runs), "sugar");
        helper.assertTrue(station.setPatternEntry(slot, 1, COCOA, runs), "cocoa");
        helper.assertValueEqual(station.editFluidCell(slot, 0, MILK, 250 * runs),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "milk");
        helper.assertValueEqual(station.editFluidResult(slot, Optional.of(new FluidCell(CHOCOLATE, 250 * runs))),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes chocolate");
    }

    /** The item ingredients of Create's chocolate recipe, as a made-up candidate takes them. */
    private static List<Ingredient> chocolateIngredients() {
        return List.of(Ingredient.of(Items.SUGAR), Ingredient.of(Items.COCOA_BEANS));
    }

    private static FluidNeeds.Need milkNeed(int millibuckets) {
        return new FluidNeeds.Need(MILK::equals, millibuckets);
    }

    /** A made-up mixing recipe: 1 sugar, 1 cocoa and 250 mB of milk make {@code millibuckets} of chocolate. */
    private static SelectorRecipeCheck.Candidate chocolateRecipe(int millibuckets) {
        return new SelectorRecipeCheck.Candidate(chocolateIngredients(), List.of(), List.of(milkNeed(250)),
                List.of(new SelectorRecipeCheck.FluidOutput(CHOCOLATE, millibuckets)), false);
    }

    private static ProductionPatterns itemOnlyStation() {
        ProductionPatterns patterns = new ProductionPatterns(4);
        patterns.setEntry(0, 0, DIRT, 1);
        patterns.setEntry(0, ProductionPatterns.RESULT_ENTRY, MUD, 1);
        patterns.setFluid(0, 0, WATER, 250);
        patterns.setFluid(0, 1, LAVA, 100);
        patterns.setEntry(1, 0, OAK_LOG, 1);
        patterns.setEntry(1, 4, OAK_LOG, 2);
        patterns.setEntry(1, ProductionPatterns.RESULT_ENTRY, OAK_PLANKS, 12);
        return patterns;
    }

    private static ProductionMenu openMenu(ClickingPlayer player, WarehouseProductionBlockEntity station) {
        ProductionMenu menu = ProductionMenu.create(player.containerMenu.containerId + 1, player.getInventory(),
                station);
        player.containerMenu = menu;
        return menu;
    }

    private static Optional<Boolean> submit(ClickingPlayer player, ProductionPatternPayload payload) {
        return ProductionMenu.submitPattern(player, payload.containerId(), payload.pattern(), payload.entry(),
                payload.key(), payload.count(), payload.fluid());
    }

    private static RegistryFriendlyByteBuf buffer(GameTestHelper helper) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess(),
                ConnectionType.NEOFORGE);
    }

    /** The click as the network handler receives it: through the payload's own codec. */
    private static ProductionPatternPayload sent(GameTestHelper helper, ProductionPatternPayload payload) {
        RegistryFriendlyByteBuf buffer = buffer(helper);
        ProductionPatternPayload.STREAM_CODEC.encode(buffer, payload);
        ProductionPatternPayload read = ProductionPatternPayload.STREAM_CODEC.decode(buffer);
        helper.assertValueEqual(buffer.readableBytes(), 0, "the click reads exactly what it wrote");
        helper.assertValueEqual(read, payload, "and reads it back unchanged");
        return read;
    }

    private static ProductionPatternLayPayload sentLay(GameTestHelper helper, ProductionPatternLayPayload payload) {
        RegistryFriendlyByteBuf buffer = buffer(helper);
        ProductionPatternLayPayload.STREAM_CODEC.encode(buffer, payload);
        ProductionPatternLayPayload read = ProductionPatternLayPayload.STREAM_CODEC.decode(buffer);
        helper.assertValueEqual(buffer.readableBytes(), 0, "the lay reads exactly what it wrote");
        helper.assertValueEqual(read, payload, "with its fluid result");
        return read;
    }

    private static ProductionScreenState roundTrip(GameTestHelper helper, ProductionScreenState state) {
        RegistryFriendlyByteBuf buffer = buffer(helper);
        ProductionScreenPayload.STREAM_CODEC.encode(buffer, new ProductionScreenPayload(1, state));
        ProductionScreenState read = ProductionScreenPayload.STREAM_CODEC.decode(buffer).state();
        helper.assertValueEqual(buffer.readableBytes(), 0, "the state reads exactly what it wrote");
        return read;
    }

    /** A machine recipe's lay: {@code input} in cell 0, the given fluid cells, and a fluid result instead of an item. */
    private static ProductionPatternLayPayload fluidLay(int containerId, int pattern, ItemKey input,
            List<FluidCell> fluids, Optional<ProductionEntry<ItemKey>> result, Optional<FluidCell> fluidResult) {
        List<List<ItemKey>> cells = new ArrayList<>(Collections.nCopies(9, List.of()));
        if (input != null)
            cells.set(0, List.of(input));
        return new ProductionPatternLayPayload(containerId, pattern, false, cells, Collections.nCopies(9, 1), result,
                Collections.nCopies(9, Optional.empty()), Optional.empty(), fluids, fluidResult);
    }

    // --- the model and its save ----------------------------------------------------------------------------------------

    /**
     * A fluid result survives a save and a load of the real block entity: the loaded station holds the same pattern,
     * which makes the fluid, counts in millibuckets and has no item result.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidresultsurvivessaveandload(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolatePattern(helper, station);
                    ProductionPattern<ItemKey> pattern = station.patterns().patternAt(0).orElseThrow();
                    helper.assertTrue(pattern.makesFluid(), "a complete pattern that makes a fluid");
                    helper.assertValueEqual(pattern.made(), Made.<ItemKey>fluid(CHOCOLATE), "chocolate");
                    helper.assertValueEqual(pattern.resultPerRun(), 1000, "1000 mB a run");
                    helper.assertValueEqual(pattern.itemResult(), Optional.empty(), "and no item");
                    helper.assertValueEqual(station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY),
                            Optional.empty(), "the item result entry is empty");
                    helper.assertValueEqual(station.patterns().patternCount(), 1, "one complete pattern");
                    helper.assertValueEqual(station.patterns().slotsWithoutResult(), List.of(), "it lacks nothing");

                    HolderLookup.Provider registries = helper.getLevel().registryAccess();
                    CompoundTag saved = station.saveWithFullMetadata(registries);
                    BlockEntity loaded = BlockEntity.loadStatic(station.getBlockPos(), station.getBlockState(), saved,
                            registries);
                    if (!(loaded instanceof WarehouseProductionBlockEntity copy)) {
                        helper.fail("the station must load as a production station: " + loaded);
                        return;
                    }
                    helper.assertValueEqual(copy.patterns().patternAt(0), Optional.of(pattern),
                            "the loaded station holds the same pattern");
                    helper.assertValueEqual(copy.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 1000)), "with its fluid result");
                    helper.assertValueEqual(copy.patterns().save(registries), station.patterns().save(registries),
                            "and saves the very same tag again");

                    // A hostile save: an amount past a run's bound and a blank id are clamped or dropped, never thrown.
                    ListTag hostile = station.patterns().save(registries).copy();
                    CompoundTag slot = hostile.getCompound(0);
                    slot.getCompound("FluidResult").putInt("Mb", 900000);
                    ProductionPatterns read = new ProductionPatterns(1);
                    read.load(hostile, registries);
                    helper.assertValueEqual(read.fluidResultAt(0), Optional.of(new FluidCell(CHOCOLATE, 1000)),
                            "an amount past 1000 mB is clamped");
                    slot.getCompound("FluidResult").putString("Fluid", "");
                    read.load(hostile, registries);
                    helper.assertValueEqual(read.fluidResultAt(0), Optional.empty(), "a blank fluid is dropped");
                    helper.assertValueEqual(read.slotsWithoutResult(), List.of(0), "and the slot lacks its result");
                })
                .thenSucceed();
    }

    /** An item result and a fluid result replace each other: a pattern makes one thing. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void itemresultclearsthefluidresult(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolatePattern(helper, station);
                    helper.assertTrue(station.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, MAGMA, 1),
                            "an item result");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0), Optional.empty(),
                            "clears the fluid result");
                    helper.assertValueEqual(station.patterns().patternAt(0).orElseThrow().made(),
                            Made.item(MAGMA), "the pattern makes the item now");

                    helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(CHOCOLATE, 500))),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "a fluid result again");
                    helper.assertValueEqual(station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY),
                            Optional.empty(), "clears the item result");
                    helper.assertValueEqual(station.patterns().patternAt(0).orElseThrow().made(),
                            Made.<ItemKey>fluid(CHOCOLATE), "and the pattern makes the fluid");
                    helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(CHOCOLATE, 500))),
                            WarehouseProductionBlockEntity.EditOutcome.UNCHANGED, "the same again changes nothing");

                    // A changed grid cell does not let a crafting recipe overwrite a fluid result (the result follows
                    // the grid only while it is empty or what the grid made).
                    helper.assertValueEqual(station.editPatternEntry(0, 0, OAK_LOG, 1),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "a log in cell 0");
                    helper.assertValueEqual(station.editPatternEntry(0, 1, null, 1),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "and nothing else in the grid");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 500)), "the fluid result stays");

                    helper.assertValueEqual(station.editFluidResult(0, Optional.empty()),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "cleared");
                    helper.assertValueEqual(station.patterns().patternAt(0), Optional.empty(), "no pattern without it");
                    helper.assertValueEqual(station.patterns().slotsWithoutResult(), List.of(0),
                            "and the slot lacks a result");
                    helper.assertValueEqual(station.editFluidResult(0, Optional.empty()),
                            WarehouseProductionBlockEntity.EditOutcome.UNCHANGED, "clearing twice changes nothing");
                })
                .thenSucceed();
    }

    /** A fluid result is never one of the pattern's own fluid cells, in either direction of the edit. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidresultequaltoafluidcellisrefused(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolatePattern(helper, station);
                    ProductionPattern<ItemKey> before = station.patterns().patternAt(0).orElseThrow();
                    helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(MILK, 1000))),
                            WarehouseProductionBlockEntity.EditOutcome.FLUID_RESULT_IS_INGREDIENT,
                            "milk cannot be the result of a pattern that takes milk");
                    helper.assertValueEqual(station.patterns().patternAt(0), Optional.of(before), "slot unchanged");
                    helper.assertValueEqual(station.editFluidCell(0, 1, CHOCOLATE, 250),
                            WarehouseProductionBlockEntity.EditOutcome.FLUID_RESULT_IS_INGREDIENT,
                            "nor can the result become a fluid cell");
                    helper.assertValueEqual(station.editFluidCell(0, 1, "create:flowing_chocolate", 250),
                            WarehouseProductionBlockEntity.EditOutcome.FLUID_RESULT_IS_INGREDIENT,
                            "not even as its flowing form");
                    helper.assertValueEqual(station.patterns().patternAt(0), Optional.of(before), "slot unchanged");
                    helper.assertFalse(station.patterns().setFluid(0, 1, CHOCOLATE, 250), "the model refuses it too");
                    helper.assertFalse(station.patterns().setFluidResult(0, Optional.of(new FluidCell(MILK, 5))),
                            "both ways");
                    helper.assertTrue(WarehouseProductionBlockEntity.EditOutcome.FLUID_RESULT_IS_INGREDIENT.langKey()
                            != null, "and a player is told why");
                })
                .thenSucceed();
    }

    /**
     * Review focus 5: a fluid without a bucket (Create's tea, its potion fluid) cannot come back through a Fluid Intake,
     * so no path may write it as a result: the edit payload's entry 12 and the recipe viewer's lay are refused with
     * their own reason and leave the slot as it was. Chocolate, which has a bucket, passes.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void bucketlessfluidresultisrefusedeverywhere(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        ProductionMenu[] menuBox = new ProductionMenu[1];
        ClickingPlayer[] playerBox = new ClickingPlayer[1];
        helper.startSequence()
                .thenExecute(() -> {
                    helper.assertTrue(FluidResults.canReturnThroughIntake(CHOCOLATE), "chocolate has a bucket");
                    helper.assertTrue(FluidResults.canReturnThroughIntake("minecraft:flowing_lava"),
                            "so has lava, also named flowing");
                    helper.assertFalse(FluidResults.canReturnThroughIntake(TEA), "tea has none");
                    helper.assertFalse(FluidResults.canReturnThroughIntake(POTION), "nor has a potion");
                    helper.assertFalse(FluidResults.canReturnThroughIntake("nomod:goo"), "an unknown fluid is none");

                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.rackPos(STATION_RACK));
                    ProductionMenu menu = openMenu(player, station);
                    menuBox[0] = menu;
                    playerBox[0] = player;
                    int id = menu.containerId;
                    helper.assertTrue(station.setPatternEntry(0, 0, SUGAR, 1), "an ingredient");

                    helper.assertValueEqual(submit(player, sent(helper,
                            ProductionPatternPayload.setFluidResult(id, 0, TEA, 250))), Optional.of(false),
                            "a forged entry 12 with tea is refused");
                    helper.assertValueEqual(player.toldKeys(),
                            List.of(WareworksLang.key(WareworksLang.PRODUCTION_EDIT_FLUID_NO_BUCKET)),
                            "and said over the hotbar");
                    helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(POTION, 250))),
                            WarehouseProductionBlockEntity.EditOutcome.FLUID_NO_BUCKET, "a potion fluid likewise");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0), Optional.empty(), "nothing written");
                    helper.assertValueEqual(submit(player, sent(helper,
                            ProductionPatternPayload.setFluidResult(id, 0, "nomod:goo", 250))), Optional.of(false),
                            "an unknown fluid is ignored");

                    helper.assertValueEqual(menu.lay(player, sentLay(helper, fluidLay(id, 1, SUGAR,
                            List.of(new FluidCell(WATER, 250)), Optional.empty(),
                            Optional.of(new FluidCell(TEA, 250))))), ProductionMenu.LayResult.FLUID_NO_BUCKET,
                            "a lay that makes tea is refused");
                    helper.assertValueEqual(station.patterns().filledCells(1), 0, "and the slot stays empty");
                    helper.assertValueEqual(station.patterns().fluidCells(1), List.of(), "without its water too");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    ProductionMenu menu = menuBox[0];
                    ClickingPlayer player = playerBox[0];
                    int id = menu.containerId;
                    helper.assertValueEqual(submit(player, sent(helper,
                            ProductionPatternPayload.setFluidResult(id, 0, CHOCOLATE, 5000))), Optional.of(true),
                            "chocolate is written");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 1000)), "with its amount clamped to 1000 mB");
                    helper.assertValueEqual(submit(player, sent(helper,
                            ProductionPatternPayload.setFluidResult(id, 0, TEA, 250))), Optional.of(false),
                            "tea over it is refused");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 1000)), "and the chocolate stays");
                    helper.assertValueEqual(submit(player, sent(helper,
                            ProductionPatternPayload.clearFluidResult(id, 0))), Optional.of(true), "a right click clears");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0), Optional.empty(), "and it is gone");
                })
                .thenSucceed();
    }

    /**
     * The station screen's result cell (issue #82): the payloads its clicks send, decided by
     * {@link ProductionPatternPayload#resultCellClick} as the screen decides them, and run through the codec and the
     * server. A chocolate bucket on an empty result sets a fluid result of 1000 mB; the same bucket again sets the
     * bucket item; a third time the fluid again; a right click clears it. Never both at once.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void screenclicktogglesfluidandbucketresult(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.rackPos(STATION_RACK));
                    ProductionMenu menu = openMenu(player, station);
                    int id = menu.containerId;
                    helper.assertTrue(station.setPatternEntry(0, 0, SUGAR, 4), "an ingredient");
                    ItemStack bucket = FluidResults.bucketOf(CHOCOLATE).orElseThrow().toStack();

                    ProductionPatternPayload first = click(helper, id, station, bucket, false);
                    helper.assertValueEqual(first.entry(), ProductionPatterns.FLUID_RESULT_ENTRY,
                            "a chocolate bucket on an empty result sends entry 12");
                    helper.assertValueEqual(first.count(), FluidCell.BUCKET_MB, "with 1000 mB");
                    helper.assertValueEqual(submit(player, sent(helper, first)), Optional.of(true), "and is written");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 1000)), "the slot makes 1000 mB of chocolate");
                    helper.assertValueEqual(station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY),
                            Optional.empty(), "and no item");

                    ProductionPatternPayload second = click(helper, id, station, bucket, false);
                    helper.assertValueEqual(second.entry(), ProductionPatterns.RESULT_ENTRY,
                            "the same bucket again sends entry 9");
                    helper.assertValueEqual(submit(player, sent(helper, second)), Optional.of(true), "written");
                    helper.assertValueEqual(station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY),
                            Optional.of(ItemKey.of(bucket)), "the slot makes the bucket item");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0), Optional.empty(),
                            "and no fluid any more");
                    helper.assertValueEqual(station.patterns().patternAt(0).orElseThrow().made(),
                            Made.item(ItemKey.of(bucket)), "an item pattern");

                    ProductionPatternPayload third = click(helper, id, station, bucket, false);
                    helper.assertValueEqual(third.entry(), ProductionPatterns.FLUID_RESULT_ENTRY,
                            "a third click turns it back into the fluid");
                    helper.assertValueEqual(submit(player, sent(helper, third)), Optional.of(true), "written");
                    helper.assertValueEqual(station.patterns().patternAt(0).orElseThrow().made(),
                            Made.<ItemKey>fluid(CHOCOLATE), "a fluid pattern again");
                    helper.assertValueEqual(station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY),
                            Optional.empty(), "never both");

                    ProductionPatternPayload magma = click(helper, id, station, new ItemStack(Items.MAGMA_BLOCK), false);
                    helper.assertValueEqual(magma.entry(), ProductionPatterns.RESULT_ENTRY, "an item sends entry 9");
                    ProductionPatternPayload cleared = click(helper, id, station, new ItemStack(Items.MAGMA_BLOCK),
                            true);
                    helper.assertValueEqual(cleared, ProductionPatternPayload.clearFluidResult(id, 0),
                            "a right click on the fluid result clears it");
                    helper.assertValueEqual(submit(player, sent(helper, cleared)), Optional.of(true), "written");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0), Optional.empty(), "gone");
                    helper.assertValueEqual(ProductionPatternPayload.resultCellClick(id, 0, ItemStack.EMPTY, false,
                            Optional.empty(), Optional.empty()), Optional.empty(),
                            "an empty hand on an empty result sends nothing");
                    helper.assertValueEqual(ProductionPatternPayload.resultCellClick(id, 0,
                            new ItemStack(Items.WATER_BUCKET), false, Optional.empty(), Optional.empty())
                            .orElseThrow().fluid(), Optional.of("minecraft:water"), "a water bucket names water");
                    helper.assertValueEqual(ProductionPatternPayload.resultCellClick(id, 0,
                            new ItemStack(Items.BUCKET), false, Optional.empty(), Optional.empty())
                            .orElseThrow().entry(), ProductionPatterns.RESULT_ENTRY,
                            "an empty bucket is an item result");
                })
                .thenSucceed();
    }

    /** The payload a click on slot 0's result cell sends, from what the station holds now. */
    private static ProductionPatternPayload click(GameTestHelper helper, int containerId,
            WarehouseProductionBlockEntity station, ItemStack carried, boolean rightClick) {
        Optional<ProductionPatternPayload> payload = ProductionPatternPayload.resultCellClick(containerId, 0, carried,
                rightClick, station.patterns().fluidResultAt(0),
                station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY)
                        .map(key -> station.patterns().countAt(0, ProductionPatterns.RESULT_ENTRY)));
        helper.assertTrue(payload.isPresent(), "the click sends something");
        return payload.orElseThrow();
    }

    /**
     * A station without a fluid result saves exactly what the build before issue #82 saved (golden tag captured from
     * the unchanged build), and an old save loads with no fluid result.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void oldsavewithoutfluidresultisbyteidentical(GameTestHelper helper) {
        helper.startSequence()
                .thenExecute(() -> {
                    HolderLookup.Provider registries = helper.getLevel().registryAccess();
                    ListTag saved = itemOnlyStation().save(registries);
                    ListTag golden;
                    try {
                        golden = (ListTag) new TagParser(new com.mojang.brigadier.StringReader(
                                GOLDEN_ITEM_ONLY_STATION)).readValue();
                    } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                        throw new IllegalStateException("the golden tag must parse", e);
                    }
                    helper.assertValueEqual(saved, golden, "the save is what the build before a fluid result wrote");
                    ProductionPatterns loaded = new ProductionPatterns(4);
                    loaded.load(golden, registries);
                    helper.assertValueEqual(loaded.fluidResultAt(0), Optional.empty(), "an old slot makes no fluid");
                    helper.assertValueEqual(loaded.fluidResultAt(1), Optional.empty(), "neither slot");
                    helper.assertValueEqual(loaded.patternAt(1).orElseThrow().made(), Made.item(OAK_PLANKS),
                            "and its pattern makes its item");
                    helper.assertValueEqual(loaded.save(registries), golden, "and saves back the very same tag");
                })
                .thenSucceed();
    }

    // --- the wire ------------------------------------------------------------------------------------------------------

    /**
     * The lay payload carries a fluid result through its codec; a payload with both an item and a fluid result is ill
     * formed; a payload written without the appended section reads with no fluid result; and the server lays a fluid
     * result with its cells, refuses one that is its own fluid cell and one beside an item result.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidresultlaypayloadroundtrips(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.rackPos(STATION_RACK));
                    ProductionMenu menu = openMenu(player, station);
                    int id = menu.containerId;

                    ProductionPatternLayPayload chocolate = fluidLay(id, 0, SUGAR, List.of(new FluidCell(MILK, 1000)),
                            Optional.empty(), Optional.of(new FluidCell(CHOCOLATE, 1000)));
                    helper.assertTrue(chocolate.wellFormed(), "a lay that makes a fluid is well formed");
                    ProductionPatternLayPayload both = fluidLay(id, 0, SUGAR, List.of(),
                            Optional.of(new ProductionEntry<>(MUD, 1)), Optional.of(new FluidCell(CHOCOLATE, 1000)));
                    helper.assertFalse(both.wellFormed(), "both results are no lay");
                    helper.assertValueEqual(ProductionMenu.submitLay(player, both), Optional.empty(),
                            "and the server drops it");
                    helper.assertValueEqual(menu.lay(player, both), ProductionMenu.LayResult.MIXED_RESULT,
                            "and refuses it even when it gets that far");
                    ProductionPatternLayPayload neither = fluidLay(id, 0, SUGAR, List.of(), Optional.empty(),
                            Optional.empty());
                    helper.assertFalse(neither.wellFormed(), "a machine lay without any result is none either");

                    // The bytes a build before issue #82 wrote: the same payload without its last section.
                    ProductionPatternLayPayload itemLay = fluidLay(id, 0, DIRT, List.of(new FluidCell(WATER, 250)),
                            Optional.of(new ProductionEntry<>(MUD, 1)), Optional.empty());
                    RegistryFriendlyByteBuf written = buffer(helper);
                    ProductionPatternLayPayload.STREAM_CODEC.encode(written, itemLay);
                    int length = written.readableBytes();
                    helper.assertValueEqual(written.getByte(length - 1), (byte) 0,
                            "an item lay ends with one zero byte for the missing fluid result");
                    RegistryFriendlyByteBuf old = buffer(helper);
                    old.writeBytes(written, length - 1);
                    ProductionPatternLayPayload readOld = ProductionPatternLayPayload.STREAM_CODEC.decode(old);
                    helper.assertValueEqual(old.readableBytes(), 0, "an old lay is read to its end");
                    helper.assertValueEqual(readOld, itemLay, "and reads as the same lay, without a fluid result");

                    helper.assertValueEqual(menu.lay(player, sentLay(helper, chocolate)), ProductionMenu.LayResult.LAID,
                            "chocolate is laid");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 1000)), "with its fluid result");
                    helper.assertValueEqual(station.patterns().fluidCells(0), List.of(new FluidCell(MILK, 1000)),
                            "its milk");
                    helper.assertValueEqual(station.patterns().keyAt(0, 0), Optional.of(SUGAR), "and its sugar");
                    helper.assertValueEqual(station.patterns().keyAt(0, ProductionPatterns.RESULT_ENTRY),
                            Optional.empty(), "and no item result");

                    helper.assertValueEqual(menu.lay(player, fluidLay(id, 0, SUGAR,
                            List.of(new FluidCell(CHOCOLATE, 250)), Optional.empty(),
                            Optional.of(new FluidCell("create:flowing_chocolate", 1000)))),
                            ProductionMenu.LayResult.MAKES_ITS_INGREDIENT, "a recipe that makes its own fluid");
                    helper.assertValueEqual(menu.lay(player, fluidLay(id, 0, SUGAR, List.of(), Optional.empty(),
                            Optional.of(new FluidCell("nomod:goo", 1000)))), ProductionMenu.LayResult.UNKNOWN_FLUID,
                            "an unknown fluid result");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0),
                            Optional.of(new FluidCell(CHOCOLATE, 1000)), "leave the slot as it was");

                    helper.assertValueEqual(menu.lay(player, fluidLay(id, 0, DIRT, List.of(new FluidCell(WATER, 250)),
                            Optional.of(new ProductionEntry<>(MUD, 1)), Optional.empty())),
                            ProductionMenu.LayResult.LAID, "an item lay over it");
                    helper.assertValueEqual(station.patterns().fluidResultAt(0), Optional.empty(),
                            "replaces the fluid result");
                    helper.assertValueEqual(station.patterns().patternAt(0).orElseThrow().made(), Made.item(MUD),
                            "with the item");
                })
                .thenSucceed();
    }

    /** The screen is told a slot's fluid result through the state's own codec, and that the slot lacks nothing. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidresultreachesthescreen(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.rackPos(STATION_RACK));
                    ProductionMenu menu = openMenu(player, station);
                    chocolatePattern(helper, station);
                    helper.assertTrue(station.setPatternEntry(2, 0, DIRT, 1), "an incomplete slot 2");
                    ProductionScreenState state = roundTrip(helper, menu.screenState());
                    helper.assertValueEqual(state.fluidResult(0), Optional.of(new FluidCell(CHOCOLATE, 1000)),
                            "the screen is told the fluid result");
                    helper.assertValueEqual(state.result(0), Optional.empty(), "and no item result");
                    helper.assertValueEqual(state.fluid(0, 0), Optional.of(new FluidCell(MILK, 1000)),
                            "beside its milk cell");
                    helper.assertFalse(state.lacksResult(0), "the slot lacks nothing");
                    helper.assertTrue(state.lacksResult(2), "the dirt slot does");
                    helper.assertValueEqual(state.fluidResult(1), Optional.empty(), "an empty slot makes nothing");
                    helper.assertValueEqual(state.fluidResult(-1), Optional.empty(), "nor does a slot out of range");
                })
                .thenSucceed();
    }

    // --- the checks that refuse it -------------------------------------------------------------------------------------

    /** A Crafter makes items only: a pattern that makes a fluid is refused like one with a fluid cell. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void crafterfeederrefusesafluidresult(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    helper.assertTrue(station.setPatternEntry(0, 0, MAGMA, 1), "a magma block");
                    helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(LAVA, 1000))),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes lava, with no fluid cell");
                    helper.assertValueEqual(CrafterRecipeCheck.check(helper.getLevel(), station.patterns(), 0).check(),
                            CrafterPatternCheck.FLUID_CELL, "a Crafter takes no fluid result");
                    helper.assertValueEqual(station.fluidsByResult().keySet(), Set.of(Made.<ItemKey>fluid(LAVA)),
                            "the warehouse is told the pattern by what it makes");
                    helper.assertTrue(station.stoppedProducts().isEmpty(), "and no item stop is read for it");
                })
                .thenSucceed();
    }

    /**
     * Issue #91: a Recipe Selector judges a fluid result like an item result, by one recipe run. Create's
     * {@code mixing/chocolate} makes 250 mB from 1 sugar, 1 cocoa and 250 mB of milk: that pattern is VALID, the same
     * recipe written as four runs is WRONG_COUNT, and at an Ender station (SLIPS) it is FLUID_FAR, since packages carry
     * no fluid.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorjudgesafluidresultasonerun(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolateRuns(helper, station, 0, 1);
                    chocolateRuns(helper, station, 1, 4);
                    ProductionPattern<ItemKey> oneRun = station.patterns().patternAt(0).orElseThrow();
                    ProductionPattern<ItemKey> fourRuns = station.patterns().patternAt(1).orElseThrow();
                    helper.assertValueEqual(SelectorRecipeCheck.check(helper.getLevel(),
                            SelectorMachine.Kind.MIXER_BASIN, oneRun), SelectorRecipeCheck.Verdict.VALID,
                            "one run of the chocolate recipe");
                    helper.assertValueEqual(SelectorRecipeCheck.check(helper.getLevel(),
                            SelectorMachine.Kind.MIXER_BASIN, fourRuns), SelectorRecipeCheck.Verdict.WRONG_COUNT,
                            "four runs in one pattern");
                    helper.assertValueEqual(station.setSelectorMode(SelectorMode.LOCAL,
                            Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "a local selector");
                    helper.assertValueEqual(station.selectorCheck(0), Optional.of(SelectorRecipeCheck.Verdict.VALID),
                            "the station's check of one run");
                    helper.assertValueEqual(station.selectorCheck(1),
                            Optional.of(SelectorRecipeCheck.Verdict.WRONG_COUNT), "and of four runs");

                    WarehouseProductionBlockEntity far = aisle.productionAt(ITEM_STATION_RACK);
                    chocolateRuns(helper, far, 0, 1);
                    helper.assertValueEqual(far.setSelectorMode(SelectorMode.SLIPS,
                            Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "an Ender selector");
                    helper.assertValueEqual(far.selectorCheck(0), Optional.of(SelectorRecipeCheck.Verdict.FLUID_FAR),
                            "a far factory gets no fluid");
                    helper.assertValueEqual(far.activePatterns(), List.of(), "so it is not offered there");
                })
                .thenSucceed();
    }

    /**
     * Issue #91: a selecting station offers a VALID fluid pattern once its machine kind is known (to itself; the aisle,
     * with no fluid return bound, names it as made only without one, R4); while the kind is unknown the check cannot
     * judge it, so it stays out. The four-run pattern is never offered.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorstationoffersavalidfluidpattern(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        FluidKey chocolate = FluidKey.of(PatternFluids.resolve(CHOCOLATE).orElseThrow());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().productionStations().size(), 2,
                        "both stations are members"))
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolateRuns(helper, station, 0, 1);
                    chocolateRuns(helper, station, 1, 4);
                    helper.assertValueEqual(station.setSelectorMode(SelectorMode.LOCAL, Optional.empty()),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "a selector, kind unknown");
                    helper.assertValueEqual(station.activeSlots().stream().map(slot -> slot.slot()).toList(),
                            List.of(), "no fluid pattern while the kind is unknown");
                    helper.assertFalse(aisle.controller().producibleFluids().contains(chocolate),
                            "and the aisle cannot make chocolate yet");
                    helper.assertValueEqual(station.setSelectorMode(SelectorMode.LOCAL,
                            Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                            WarehouseProductionBlockEntity.SelectorModeChange.UNCHANGED, "the kind becomes known");
                    helper.assertValueEqual(station.activeSlots().stream().map(slot -> slot.slot()).toList(),
                            List.of(0), "the one-run pattern is offered, the four-run one is not");
                    // R4: without a fluid return bound the aisle does not plan it, but knows the station makes it.
                    helper.assertTrue(aisle.controller().fluidsWithoutReturn().contains(chocolate),
                            "and the aisle knows the station makes chocolate");
                    helper.assertFalse(aisle.controller().producibleFluids().contains(chocolate),
                            "but plans none of it while the station has no fluid return");
                })
                .thenSucceed();
    }

    /**
     * Issue #91, R9: a fluid recipe and a recipe making the fluid's filled bucket both pass a bucket filter, so the
     * check cannot tell which one the machine runs: AMBIGUOUS, for the fluid pattern and for a bucket item pattern.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorfluidresultambiguouswithabucketrecipe(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolateRuns(helper, station, 0, 1);
                    ItemKey bucket = FluidResults.bucketOf(CHOCOLATE).orElseThrow();
                    helper.assertTrue(station.setPatternEntry(1, 0, SUGAR, 1), "sugar");
                    helper.assertTrue(station.setPatternEntry(1, 1, COCOA, 1), "cocoa");
                    helper.assertValueEqual(station.editFluidCell(1, 0, MILK, 250),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "milk");
                    helper.assertTrue(station.setPatternEntry(1, ProductionPatterns.RESULT_ENTRY, bucket, 1),
                            "makes a chocolate bucket");
                    SelectorRecipeCheck.Options options = SelectorRecipeCheck.Options.fromServer();
                    SelectorRecipeCheck.Candidate bucketRecipe = new SelectorRecipeCheck.Candidate(chocolateIngredients(),
                            List.of(new SelectorRecipeCheck.Output(bucket.toStack(), 1.0F)), List.of(milkNeed(250)),
                            List.of(), false);
                    List<SelectorRecipeCheck.Candidate> both = List.of(chocolateRecipe(250), bucketRecipe);
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN, both,
                            station.patterns().patternAt(0).orElseThrow(), options),
                            SelectorRecipeCheck.Verdict.AMBIGUOUS, "the fluid pattern");
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN, both,
                            station.patterns().patternAt(1).orElseThrow(), options),
                            SelectorRecipeCheck.Verdict.AMBIGUOUS, "the bucket item pattern");
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN,
                            List.of(bucketRecipe), station.patterns().patternAt(1).orElseThrow(), options),
                            SelectorRecipeCheck.Verdict.VALID, "the bucket recipe alone makes the bucket pattern");
                })
                .thenSucceed();
    }

    /**
     * Issue #91: a recipe that makes an item and a fluid, or two fluids, fits no pattern and stays FLUID.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectoritemandfluidrecipestaysfluid(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolateRuns(helper, station, 0, 1);
                    helper.assertTrue(station.setPatternEntry(1, 0, SUGAR, 1), "sugar");
                    helper.assertTrue(station.setPatternEntry(1, 1, COCOA, 1), "cocoa");
                    helper.assertValueEqual(station.editFluidCell(1, 0, MILK, 250),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "milk");
                    helper.assertTrue(station.setPatternEntry(1, ProductionPatterns.RESULT_ENTRY, MUD, 1), "makes mud");
                    SelectorRecipeCheck.Options options = SelectorRecipeCheck.Options.fromServer();
                    SelectorRecipeCheck.Candidate itemAndFluid = new SelectorRecipeCheck.Candidate(
                            chocolateIngredients(), List.of(new SelectorRecipeCheck.Output(MUD.toStack(), 1.0F)),
                            List.of(milkNeed(250)), List.of(new SelectorRecipeCheck.FluidOutput(CHOCOLATE, 250)), false);
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN,
                            List.of(itemAndFluid), station.patterns().patternAt(1).orElseThrow(), options),
                            SelectorRecipeCheck.Verdict.FLUID, "an item and a fluid");
                    SelectorRecipeCheck.Candidate twoFluids = new SelectorRecipeCheck.Candidate(chocolateIngredients(),
                            List.of(), List.of(milkNeed(250)), List.of(new SelectorRecipeCheck.FluidOutput(CHOCOLATE,
                                    250), new SelectorRecipeCheck.FluidOutput(WATER, 250)), false);
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN,
                            List.of(twoFluids), station.patterns().patternAt(0).orElseThrow(), options),
                            SelectorRecipeCheck.Verdict.FLUID, "two fluids");
                })
                .thenSucceed();
    }

    /**
     * Issue #91, spec D6: two recipes of the same shape make the same fluid from the same ingredients: the machine may
     * take either, and both make one run as written, so VALID. One making 500 mB instead disagrees: AMBIGUOUS.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectortwoidenticalfluidrecipesarevalid(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    chocolateRuns(helper, station, 0, 1);
                    ProductionPattern<ItemKey> oneRun = station.patterns().patternAt(0).orElseThrow();
                    SelectorRecipeCheck.Options options = SelectorRecipeCheck.Options.fromServer();
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN,
                            List.of(chocolateRecipe(250), chocolateRecipe(250)), oneRun, options),
                            SelectorRecipeCheck.Verdict.VALID, "two recipes of one shape");
                    helper.assertValueEqual(SelectorRecipeCheck.judge(SelectorMachine.Kind.MIXER_BASIN,
                            List.of(chocolateRecipe(250), chocolateRecipe(500)), oneRun, options),
                            SelectorRecipeCheck.Verdict.AMBIGUOUS, "and one that makes 500 mB");
                })
                .thenSucceed();
    }

    /**
     * An aisle with a fluid pattern and an item pattern: the controller's item questions (producible keys and amounts,
     * a restock pass with a keeper row on the lava bucket) never read an item result that is not there. The fluid
     * pattern is in the aisle's patterns, and lists no item.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void controllersurvivesafluidpatternintheaisle(GameTestHelper helper) {
        AisleFixture aisle = aisle(helper);
        aisle.stockKeeper(KEEPER_RACK);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().productionStations().size(), 2,
                        "both stations are members"))
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity fluid = aisle.productionAt(STATION_RACK);
                    helper.assertTrue(fluid.setPatternEntry(0, 0, MAGMA, 1), "a magma block");
                    helper.assertValueEqual(fluid.editFluidResult(0, Optional.of(new FluidCell(LAVA, 1000))),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes 1000 mB of lava");
                    WarehouseProductionBlockEntity item = aisle.productionAt(ITEM_STATION_RACK);
                    helper.assertTrue(item.setPatternEntry(0, 0, OAK_LOG, 1), "a log");
                    helper.assertTrue(item.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, OAK_PLANKS, 4),
                            "to planks");

                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.aislePatterns().stream()
                            .anyMatch(candidate -> candidate.pattern().makesFluid()), "the fluid pattern is offered");
                    helper.assertValueEqual(controller.producibleKeys(), Set.of(OAK_PLANKS),
                            "only the item is a producible key");
                    helper.assertFalse(controller.producibleKeys().contains(LAVA_BUCKET),
                            "the lava bucket is not: the pattern makes lava, not a bucket of it");
                    helper.assertValueEqual(controller.producibleAmounts().keySet(), Set.of(OAK_PLANKS),
                            "and so are the producible amounts");
                    helper.assertValueEqual(controller.producibleAmount(LAVA_BUCKET), 0L, "no bucket can be made");

                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(KEEPER_RACK);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, LAVA_BUCKET, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 4L);
                })
                .thenWaitUntil(() -> {
                    List<StockRuleEvaluation<ItemKey>> views = aisle.controller().stockRuleViewsAt(
                            aisle.absoluteRackPos(KEEPER_RACK));
                    helper.assertTrue(!views.isEmpty() && views.get(0).status() == StockRuleStatus.BELOW_MINIMUM,
                            "the lava row is judged short: " + views);
                })
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() + 20)
                .thenExecute(() -> {
                    // A FLUID row never reaches the item pass (issue #83, B1): the lava bucket is no item rule.
                    helper.assertValueEqual(aisle.controller().restockOutcomeOf(LAVA_BUCKET),
                            RestockOutcome.NOT_GOVERNING, "the lava row is not read as lava buckets");
                    // The fluid row restocks through the lava pattern (D3), but this aisle has no tank crane to
                    // collect the made lava, so it waits for one.
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(FluidKey.of(Fluids.LAVA)),
                            RestockOutcome.NO_TANK_CRANE, "the lava row waits for a tank crane");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "and nothing is ordered");
                })
                .thenSucceed();
    }
}
