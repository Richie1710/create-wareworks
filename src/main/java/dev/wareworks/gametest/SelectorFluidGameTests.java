package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.FluidMakeRefusal;
import dev.wareworks.content.controller.RequestRejection;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity.ReturnInputBinding;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.RecipeSelectorBlock;
import dev.wareworks.content.selector.RecipeSelectorBlockEntity;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.selector.SelectorRecipeCheck;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.SelectorHold;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.TerminalFluidOutcome;
import dev.wareworks.content.station.TerminalFluids;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SelectorGate;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SelectorWait;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.terminal.FluidAcknowledgement;
import dev.wareworks.core.terminal.FluidQuestion;
import dev.wareworks.core.terminal.FluidRowState;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * GameTests of Recipe Selector stations that make a fluid (issue #91, ADR-099): the station's <b>fluid return</b>, a
 * Fluid Intake bound with a sneak-click of the selector item like the item return input, its refusals and its
 * persistence.
 * <p>
 * Layout ({@code aisle_16x10x7}): the {@link AisleFixture} aisle at z = 3 with {@value #RAILS} rails and no motor;
 * station A at 0 right, its return input at 1 right, two Fluid Intakes at 2 and 3 right, station B at 4 right, and a
 * second Warehouse Input at 1 left (station B's return input, or a block that is no intake). The real-Basin test has its
 * own layout ({@link BasinRig}).
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class SelectorFluidGameTests {
    static final int AISLE_Z = 3;
    static final int RAILS = 5;
    private static final int TIMEOUT_TICKS = 400;
    private static final int CRANE_TIMEOUT_TICKS = 2400;
    private static final int SETTLE_TICKS = 10;
    /** The real Basin test: the crane's trips, two Mixer runs and the settle while the Basin still holds chocolate. */
    private static final int BASIN_TIMEOUT_TICKS = 3600;
    private static final int BASIN_SETTLE_TICKS = 100;
    static final int BASIN_RPM = 128;

    static final RackPosition STATION_A = new RackPosition(0, 0, Side.RIGHT);
    static final RackPosition RETURN_A = new RackPosition(1, 0, Side.RIGHT);
    static final RackPosition INTAKE = new RackPosition(2, 0, Side.RIGHT);
    private static final RackPosition SECOND_INTAKE = new RackPosition(3, 0, Side.RIGHT);
    private static final RackPosition STATION_B = new RackPosition(4, 0, Side.RIGHT);
    private static final RackPosition RETURN_B = new RackPosition(1, 0, Side.LEFT);
    /** {@link Hall#supplied}: sugar and cocoa beans, a copper bay for milk and an empty copper bay for what is made. */
    static final RackPosition SUPPLY_CHEST = new RackPosition(2, 0, Side.LEFT);
    static final RackPosition MILK_BAY = new RackPosition(3, 0, Side.LEFT);
    static final RackPosition MADE_BAY = new RackPosition(4, 0, Side.LEFT);
    /** {@link Hall#withoutFluidReturnExtras}: a terminal, a Stock Keeper and a Fluid Output for the R4 tests. */
    private static final RackPosition TERMINAL = new RackPosition(0, 0, Side.LEFT);
    private static final RackPosition KEEPER = new RackPosition(0, 1, Side.LEFT);
    private static final RackPosition FLUID_OUTPUT = new RackPosition(1, 1, Side.LEFT);
    /** {@link BasinRig}: the output the alloy order delivers to, and the Basin behind the right plane. */
    static final RackPosition BASIN_OUTPUT = new RackPosition(3, 0, Side.RIGHT);
    static final BlockPos BASIN = new BlockPos(8, BASE_Y, 6);

    /** The station's machine tag (what a pre-#91 save lacks) and the controller's memory of its selector stations. */
    private static final String RECIPE_SELECTOR_TAG = WarehouseProductionBlockEntity.RECIPE_SELECTOR_TAG;
    private static final String STATION_FLUID_RETURN = "FluidReturnInput";
    private static final String SELECTOR_LAST_SEEN_TAG = "SelectorLastSeen";
    private static final String SEEN_FLUID_RETURN = "FluidReturn";
    /** The fluid of a fluid line (R8), under the station's selector tag and under each last-seen entry. */
    private static final String SELECTION_FLUID = "SelectionFluid";

    private static final ItemKey MAGMA = ItemKey.of(Items.MAGMA_BLOCK);
    private static final ItemKey PLANK = ItemKey.of(Items.OAK_PLANKS);
    private static final String LAVA_ID = "minecraft:lava";
    private static final ItemKey LAVA_BUCKET = ItemKey.of(Items.LAVA_BUCKET);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    static final String MILK_ID = "minecraft:milk";
    static final String CHOCOLATE_ID = "create:chocolate";
    static final ItemKey SUGAR = ItemKey.of(Items.SUGAR);
    static final ItemKey COCOA = ItemKey.of(Items.COCOA_BEANS);
    static final ItemKey ANDESITE = ItemKey.of(Items.ANDESITE);
    static final ItemKey IRON_NUGGET = ItemKey.of(Items.IRON_NUGGET);
    static final ItemKey ALLOY = ItemKey.of(AllItems.ANDESITE_ALLOY.get());

    private SelectorFluidGameTests() {
    }

    // --- binding ---------------------------------------------------------------------------------------------------

    /**
     * A sneak-click with the linked Recipe Selector on a Fluid Intake binds it as the station's fluid return; the item
     * return input stays. Its action-bar line says whether the station still needs a return input for its items.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnBinds(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Clicker clicker = new Clicker(helper, WareworksBlocks.RECIPE_SELECTOR.asItem().getDefaultInstance());
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.select(hall.b(), false);
                    clicker.click(hall.aisle.rackPos(STATION_A));
                    clicker.click(hall.aisle.rackPos(INTAKE));
                    clicker.assertTold(WareworksLang.SELECTOR_BOUND_FLUID_RETURN);
                    helper.assertValueEqual(hall.a().selectorFluidReturn(), Optional.of(hall.abs(INTAKE)),
                            "the intake is station A's fluid return");
                    helper.assertValueEqual(hall.a().selectorReturnInput(), Optional.of(hall.abs(RETURN_A)),
                            "its item return input stays");
                    clicker.click(hall.aisle.rackPos(STATION_B));
                    clicker.click(hall.aisle.rackPos(SECOND_INTAKE));
                    clicker.assertTold(WareworksLang.SELECTOR_BOUND_FLUID_RETURN_NEEDS_INPUT);
                    helper.assertValueEqual(hall.b().selectorFluidReturn(), Optional.of(hall.abs(SECOND_INTAKE)),
                            "the second intake is station B's fluid return");
                    helper.assertTrue(hall.b().selectorReturnInput().isEmpty(), "B still has no item return input");
                })
                .thenSucceed();
    }

    /** A Warehouse Input is no fluid return: refused, nothing set. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnRefusesAnInput(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(RETURN_B)),
                            ReturnInputBinding.REFUSED_NOT_AN_INTAKE, "a Warehouse Input is no Fluid Intake");
                    helper.assertTrue(hall.a().selectorFluidReturn().isEmpty(), "nothing is bound");
                })
                .thenSucceed();
    }

    /**
     * An intake that is another station's fluid return is refused, also while that station is not loaded and only what
     * was last seen of it remembers the binding.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnRefusesATakenIntake(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.select(hall.b(), false);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.b(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "B binds the intake");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.REFUSED_INPUT_TAKEN, "A cannot take it from B");
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_B), true);
                    helper.assertValueEqual(hall.controller().selectorFluidReturnSeenForTest(STATION_B),
                            Optional.of(INTAKE), "the controller remembers B's fluid return");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.REFUSED_INPUT_TAKEN, "still refused while B is not loaded");
                    helper.assertTrue(hall.a().selectorFluidReturn().isEmpty(), "A has no fluid return");
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_B), false);
                })
                .thenSucceed();
    }

    /** While a bound fluid order of the station is in the line, its fluid return cannot be moved. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnRefusedWhileAFluidOrderIsInLine(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    helper.assertTrue(hall.controller().addProductionOrderForTest(fluidOrderInLine(STATION_A,
                            INTAKE)), "a bound lava order with its ingredient handed over");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(),
                            hall.abs(SECOND_INTAKE)), ReturnInputBinding.REFUSED_ENGAGED,
                            "its lava may be on its way back already");
                    helper.assertValueEqual(hall.a().selectorFluidReturn(), Optional.of(hall.abs(INTAKE)),
                            "a refusal keeps the old binding");
                })
                .thenSucceed();
    }

    /**
     * R10: each binding looks only at its own kind. An item order in the line never refuses the fluid return, a fluid
     * order in the line never refuses the item return input; the fluid order still keeps the selector from being
     * switched off, on the station and on its screen.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnNotRefusedForAnEngagedItemOrder(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertTrue(hall.controller().addProductionOrderForTest(itemOrderInLine(STATION_A,
                            RETURN_A)), "a bound plank order with its ingredient handed over");
                    helper.assertTrue(hall.controller().selectorStationEngaged(hall.abs(STATION_A)),
                            "station A is engaged");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "an item order in the line does not refuse the fluid return");

                    hall.select(hall.b(), false);
                    helper.assertTrue(hall.controller().addProductionOrderForTest(fluidOrderInLine(STATION_B,
                            SECOND_INTAKE)), "a bound lava order with its ingredient handed over");
                    helper.assertValueEqual(hall.controller().bindSelectorReturnInput(hall.b(), hall.abs(RETURN_B)),
                            ReturnInputBinding.BOUND, "a fluid order in the line does not refuse the return input");
                    helper.assertTrue(hall.controller().selectorStationEngaged(hall.abs(STATION_B)),
                            "the fluid order keeps station B engaged");
                    helper.assertValueEqual(hall.b().switchSelectorOff(),
                            WarehouseProductionBlockEntity.SelectorSwitchOff.REFUSED_ENGAGED,
                            "so its selector cannot be switched off");
                    Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                    Vec3 center = Vec3.atCenterOf(hall.abs(STATION_B));
                    player.moveTo(center.x, center.y, center.z);
                    ProductionMenu menu = ProductionMenu.create(player.containerMenu.containerId + 1,
                            player.getInventory(), hall.b());
                    helper.assertTrue(menu.screenState().selector().engaged(),
                            "the screen warns that switching off is refused");
                })
                .thenSucceed();
    }

    /** The Ender Recipe Selector's far factory sends no fluid back: its item refuses a Fluid Intake. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void enderSelectorRefusesAFluidIntake(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Clicker clicker = new Clicker(helper, WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem().getDefaultInstance());
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.a().setSelectorMode(SelectorMode.SLIPS,
                            Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "recipe slips");
                    clicker.click(hall.aisle.rackPos(STATION_A));
                    clicker.click(hall.aisle.rackPos(INTAKE));
                    clicker.assertTold(WareworksLang.SELECTOR_REFUSED_ENDER_INTAKE);
                    helper.assertTrue(hall.a().selectorFluidReturn().isEmpty(), "nothing is bound");
                })
                .thenSucceed();
    }

    /**
     * Spec D2, R7: a plain Recipe Selector item linked to a station that runs recipe slips cannot bind a Fluid Intake
     * either (the intake is not reserved), and a fluid return bound before slips came on is let go.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void slipsStationGetsNoFluidReturn(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Clicker clicker = new Clicker(helper, WareworksBlocks.RECIPE_SELECTOR.asItem().getDefaultInstance());
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "a station without a selector yet may bind one");
                    helper.assertValueEqual(hall.a().setSelectorMode(SelectorMode.SLIPS,
                            Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "recipe slips");
                    helper.assertTrue(hall.a().selectorFluidReturn().isEmpty(), "slips let the fluid return go");
                    clicker.click(hall.aisle.rackPos(STATION_A));
                    clicker.click(hall.aisle.rackPos(INTAKE));
                    clicker.assertTold(WareworksLang.SELECTOR_REFUSED_ENDER_INTAKE);
                    helper.assertTrue(hall.a().selectorFluidReturn().isEmpty(), "nothing is bound");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.REFUSED_SLIPS, "the controller refuses it too");
                    hall.select(hall.b(), false);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.b(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the intake is free for a local station");
                })
                .thenSucceed();
    }

    // --- bound fluid orders (Task 5) -------------------------------------------------------------------------------

    /**
     * A fluid order planned for a LOCAL selector station with a fluid return is bound at creation: one run of the
     * one-run chocolate pattern, returning through the station's Fluid Intake.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidOrderIsBoundToTheIntakeAtCreation(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        FluidKey chocolate = FluidKey.of(PatternFluids.resolve(CHOCOLATE_ID).orElseThrow());
        FluidKey milk = FluidKey.of(PatternFluids.resolve(MILK_ID).orElseThrow());
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.chocolatePattern(hall.a());
                    hall.selectMixer(hall.a());
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    helper.assertValueEqual(hall.bay(MILK_BAY).fill(new FluidStack(
                            PatternFluids.resolve(MILK_ID).orElseThrow(), 1000), false), 1000, "milk in its bay");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(hall.controller().countOf(SUGAR), 4L, "sugar in stock");
                    helper.assertValueEqual(hall.controller().countOf(COCOA), 4L, "cocoa in stock");
                    helper.assertValueEqual(hall.controller().availableFluid(milk), 1000L, "milk in stock");
                    helper.assertTrue(hall.controller().producibleFluids().contains(chocolate),
                            "the aisle can make chocolate");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.controller().makeFluid(chocolate, 250, StockAccess.PLAYER), 250L,
                            "250 mB of chocolate are made");
                    ProductionOrder<ItemKey, RackPosition> order = hall.onlyFluidOrder();
                    helper.assertTrue(order.selectorBound(), "the fluid order is bound to the line");
                    helper.assertValueEqual(order.selectorRuns(), 1, "for one run");
                    helper.assertValueEqual(order.selectorReturn(), Optional.of(INTAKE),
                            "returning through the station's Fluid Intake");
                })
                .thenSucceed();
    }

    /**
     * A bound fluid order is credited only from its own intake: lava a crane collected from another intake lands in a
     * bay and credits nothing; the same amount through the bound intake completes the order.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CRANE_TIMEOUT_TICKS)
    public static void selectorFluidOrderCreditedOnlyFromItsIntake(GameTestHelper helper) {
        Hall hall = new Hall(helper, true, true);
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrderInLine(STATION_A, INTAKE);
                    id[0] = order.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order),
                            "a bound lava order with its magma handed over");
                    helper.assertValueEqual(hall.aisle.fluidIntakeAt(SECOND_INTAKE).buffer().fill(LAVA, 1000, false),
                            1000, "1000 mB of lava into the intake that is not bound");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(hall.bay(MADE_BAY).millibuckets() + hall.bay(MILK_BAY).millibuckets(),
                            1000, "the crane stored the foreign lava");
                    helper.assertTrue(hall.aisle.dock().currentJob().isEmpty(), "and is done");
                })
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = hall.order(id[0]);
                    helper.assertTrue(order.isOpen(), "the foreign lava did not complete the order");
                    helper.assertValueEqual(order.produced(), 0L, "nor credit it at all");
                    helper.assertValueEqual(hall.aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 1000, false), 1000,
                            "1000 mB of lava into the bound intake");
                })
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = hall.order(id[0]);
                    helper.assertValueEqual(order.produced(), 1000L, "its own intake credits it");
                    helper.assertValueEqual(order.state(), ProductionOrderState.COMPLETE, "and completes it");
                })
                .thenSucceed();
    }

    /**
     * R1 in the world: the fluid return of a station with a queued fluid order and an item order behind it is broken.
     * The fluid order waits with FLUID_RETURN_MISSING, its deadline paused (it does not time out); the item order is
     * the head, the line switches to it and it is admitted.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnFaultPausesOnlyTheFluidOrder(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Arm arm = new Arm();
        UUID[] ids = new UUID[2];
        long[] deadline = new long[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.a().installTestSelectorArm(arm);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    hall.aisle.breakBlock(hall.aisle.rackPos(INTAKE));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.controller().fluidInputStations().size(), 1,
                        "the broken intake left the aisle"))
                .thenExecute(() -> {
                    deadline[0] = helper.getLevel().getGameTime() + 40L;
                    ProductionOrder<ItemKey, RackPosition> fluid = queuedOrder(STATION_A, null, 1000,
                            Optional.of(INTAKE), Optional.of(LAVA_ID), deadline[0]);
                    ProductionOrder<ItemKey, RackPosition> item = queuedOrder(STATION_A, PLANK, 4,
                            Optional.of(RETURN_A), Optional.empty(), Long.MAX_VALUE / 2);
                    ids[0] = fluid.id();
                    ids[1] = item.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(fluid), "the older lava order");
                    helper.assertTrue(hall.controller().addProductionOrderForTest(item), "the plank order behind it");
                })
                .thenWaitUntil(() -> {
                    SelectorGate.Decision<ItemKey> decision = hall.decision();
                    helper.assertValueEqual(decision.waitOf(ids[0]), SelectorWait.FLUID_RETURN_MISSING,
                            "the lava order waits for its fluid return");
                    helper.assertTrue(decision.paused().contains(ids[0]), "with its deadline paused");
                    helper.assertValueEqual(hall.a().selection(), Optional.of(PLANK), "the line switched to planks");
                    helper.assertTrue(decision.admitted().contains(ids[1]), "and the plank order is admitted");
                    helper.assertFalse(decision.admitted().contains(ids[0]), "the lava order is not");
                })
                .thenWaitUntil(() -> helper.assertTrue(helper.getLevel().getGameTime() > deadline[0] + 1L,
                        "past the lava order's deadline"))
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    helper.assertValueEqual(hall.order(ids[0]).state(), ProductionOrderState.WAITING_FOR_INGREDIENTS,
                            "the lava order did not time out");
                    helper.assertValueEqual(arm.switches, List.of(PLANK), "the machine was set to planks only");
                })
                .thenSucceed();
    }

    /**
     * R3: an unloaded station whose only open order is a bound fluid order keeps guarding its item return input (what
     * was last seen of it), never its Fluid Intake.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorUnloadedStationKeepsItemReturnGuarded(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    helper.assertTrue(hall.controller().addProductionOrderForTest(queuedOrder(STATION_A, null, 1000,
                            Optional.of(INTAKE), Optional.of(LAVA_ID), Long.MAX_VALUE / 2)), "a queued lava order");
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    WarehouseControllerBlockEntity controller = hall.controller();
                    controller.hideSelectorStationForTest(hall.abs(STATION_A), true);
                    helper.assertValueEqual(controller.selectorReturnRackForTest(STATION_A), Optional.of(RETURN_A),
                            "the unloaded station still returns its items through its return input");
                    helper.assertTrue(controller.selectorQuarantines(hall.abs(RETURN_A), PLANK),
                            "which stays guarded");
                    helper.assertFalse(controller.selectorQuarantines(hall.abs(INTAKE), PLANK),
                            "the Fluid Intake is no return input");
                    controller.hideSelectorStationForTest(hall.abs(STATION_A), false);
                })
                .thenSucceed();
    }

    /**
     * R3, review focus 3: while the line is set to the lava bucket for a bound lava order, a lava bucket at the item
     * return input is no product. It stays there, holds the station, and credits nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidLineQuarantinesItsBucketAtTheItemReturn(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Arm arm = new Arm();
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.a().installTestSelectorArm(arm);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrderInLine(STATION_A, INTAKE);
                    id[0] = order.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order), "a bound lava order");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.a().selection(), Optional.of(LAVA_BUCKET),
                        "the line is set to the lava bucket"))
                .thenExecute(() -> hall.aisle.insertAll(hall.aisle.handlerAt(hall.aisle.rackPos(RETURN_A)),
                        LAVA_BUCKET.toStack(1)))
                .thenWaitUntil(() -> {
                    Optional<SelectorHold> hold = hall.a().selectorHold();
                    helper.assertTrue(hold.isPresent(), "the bucket holds the station");
                    helper.assertValueEqual(hold.get().cause(), SelectorHold.Cause.UNEXPECTED_RETURN, "its cause");
                    helper.assertValueEqual(hold.get().unexpected(), Optional.of(LAVA_BUCKET), "the bucket");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.aisle.stationCount(RETURN_A, LAVA_BUCKET), 1L,
                            "it stays in the return input");
                    helper.assertValueEqual(hall.order(id[0]).produced(), 0L, "and credits nothing");
                    helper.assertTrue(hall.controller().selectorQuarantines(hall.abs(RETURN_A), LAVA_BUCKET),
                            "quarantined");
                })
                .thenSucceed();
    }

    /**
     * A bound fluid order that ends with an ingredient lost in the machine holds its station by its line key, the
     * fluid's filled bucket (a fluid order has no item result to name).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidOrderEndedWithLostIngredientsHoldsByBucket(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    // One of two magma handed over: no whole run, so the cancel ends it with one item lost.
                    List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 2, 1));
                    ProductionOrder<ItemKey, RackPosition> order = new ProductionOrder<ItemKey, RackPosition>(
                            UUID.randomUUID(), STATION_A, null, 1000, lines,
                            ProductionOrderState.WAITING_FOR_INGREDIENTS, Long.MAX_VALUE / 2, 0L, 0L,
                            Optional.empty(), 0L, false, Optional.empty(), Optional.of(INTAKE), 1,
                            Optional.of(LAVA_ID));
                    id[0] = order.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order), "half a lava run handed over");
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    Optional<ProductionOrder<ItemKey, RackPosition>> cancelled =
                            hall.controller().cancelProductionOrder(id[0]);
                    helper.assertTrue(cancelled.isPresent() && !cancelled.get().isOpen(), "the order is ended");
                    Optional<SelectorHold> hold = hall.a().selectorHold();
                    helper.assertTrue(hold.isPresent(), "the lost magma holds the station");
                    helper.assertValueEqual(hold.get().cause(), SelectorHold.Cause.LOST_INGREDIENTS, "its cause");
                    helper.assertValueEqual(hold.get().result(), LAVA_BUCKET, "named by the lava bucket");
                    helper.assertValueEqual(hold.get().orderId(), Optional.of(id[0]), "and the order");
                })
                .thenSucceed();
    }

    // --- persistence -----------------------------------------------------------------------------------------------

    /** What was last seen of a station keeps its fluid return across a save of the controller. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorLastSeenKeepsFluidReturnAcrossASave(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    ServerLevel level = helper.getLevel();
                    WarehouseControllerBlockEntity controller = hall.controller();
                    controller.hideSelectorStationForTest(hall.abs(STATION_A), true);
                    CompoundTag tag = controller.saveWithFullMetadata(level.registryAccess());
                    helper.assertTrue(tag.contains(SELECTOR_LAST_SEEN_TAG), "what was last seen is saved");
                    level.setBlockEntity(loadCopy(helper, controller, tag, WarehouseControllerBlockEntity.class));
                    helper.assertValueEqual(hall.controller().selectorFluidReturnSeenForTest(STATION_A),
                            Optional.of(INTAKE), "the loaded controller remembers the fluid return");
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.b(), hall.abs(INTAKE)),
                            ReturnInputBinding.REFUSED_INPUT_TAKEN, "and keeps it reserved");
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), false);
                })
                .thenSucceed();
    }

    /** A station and a controller saved before issue #91 have no fluid return: they load with none. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationWithoutFluidReturnLoadsFromAnOldSave(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    ServerLevel level = helper.getLevel();
                    WarehouseProductionBlockEntity station = hall.a();
                    CompoundTag stationTag = station.saveWithFullMetadata(level.registryAccess());
                    CompoundTag selector = stationTag.getCompound(RECIPE_SELECTOR_TAG);
                    helper.assertTrue(selector.contains(STATION_FLUID_RETURN, Tag.TAG_LONG),
                            "the station saves its fluid return");
                    selector.remove(STATION_FLUID_RETURN);
                    WarehouseProductionBlockEntity old = loadCopy(helper, station, stationTag,
                            WarehouseProductionBlockEntity.class);
                    helper.assertTrue(old.selectorFluidReturn().isEmpty(), "an old station has no fluid return");
                    helper.assertValueEqual(old.selectorReturnInput(), Optional.of(hall.abs(RETURN_A)),
                            "and keeps its return input");

                    WarehouseControllerBlockEntity controller = hall.controller();
                    controller.hideSelectorStationForTest(hall.abs(STATION_A), true);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(level.registryAccess());
                    ListTag seen = controllerTag.getList(SELECTOR_LAST_SEEN_TAG, Tag.TAG_COMPOUND);
                    boolean had = false;
                    for (int i = 0; i < seen.size(); i++) {
                        had |= seen.getCompound(i).contains(SEEN_FLUID_RETURN, Tag.TAG_COMPOUND);
                        seen.getCompound(i).remove(SEEN_FLUID_RETURN);
                    }
                    helper.assertTrue(had, "the controller saves the remembered fluid return");
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(hall.controller().selectorFluidReturnSeenForTest(STATION_A).isEmpty(),
                            "an old controller remembers no fluid return");
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), false);
                })
                .thenSucceed();
    }

    // --- fixtures --------------------------------------------------------------------------------------------------

    /** A bound lava order at {@code station} returning through {@code intake}, its one ingredient handed over. */
    // --- no fluid order without a fluid return (R4) ----------------------------------------------------------------

    /**
     * R4 at the terminal: station A makes chocolate in one run but has no fluid return; with none of it stocked, a
     * player's click is refused NO_FLUID_RETURN (not "not in stock") and nothing is ordered.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationWithoutFluidReturnRefusesTerminalFluid(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        hall.withoutFluidReturnExtras();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(hall::prepareWithoutFluidReturn)
                .thenWaitUntil(hall::assertReadyWithoutFluidReturn)
                .thenExecute(() -> {
                    TerminalFluidOutcome outcome = hall.controller().requestFill(hall.abs(TERMINAL), hall.chocolate(),
                            250, 64_000, StockAccess.PLAYER, FluidAcknowledgement.NONE);
                    helper.assertTrue(outcome.result().isPresent(), "the click is answered, not asked: " + outcome);
                    helper.assertValueEqual(outcome.result().get().rejection(),
                            Optional.of(RequestRejection.NO_FLUID_RETURN), "refused for the missing fluid return");
                    helper.assertTrue(hall.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * R4: the terminal keeps a chocolate cell at 0 mB that names the missing fluid return and is not makeable; once
     * the intake is bound the cell reads MAKEABLE.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationWithoutFluidReturnShowsATerminalCell(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        hall.withoutFluidReturnExtras();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(hall::prepareWithoutFluidReturn)
                .thenWaitUntil(hall::assertReadyWithoutFluidReturn)
                .thenExecute(() -> {
                    TerminalFluids.Row row = hall.chocolateRow();
                    helper.assertValueEqual(row.storedMb(), 0L, "none stored");
                    helper.assertValueEqual(row.state(), FluidRowState.NO_FLUID_RETURN, "the cell names the reason");
                    helper.assertFalse(row.makeableFluid(), "and is not makeable");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    TerminalFluids.Row bound = hall.chocolateRow();
                    helper.assertValueEqual(bound.state(), FluidRowState.MAKEABLE, "now it can be made");
                    helper.assertTrue(bound.makeableFluid(), "and says so");
                })
                .thenSucceed();
    }

    /**
     * R4 with chocolate in stock: 1000 mB in a bay and two empty buckets, 2000 mB asked by a player. The question serves
     * the stocked 1000 mB and offers no make; accepting it creates no production order.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationWithoutFluidReturnServesStockOnly(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        hall.withoutFluidReturnExtras();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(hall::prepareWithoutFluidReturn)
                .thenWaitUntil(hall::assertReadyWithoutFluidReturn)
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.bay(MADE_BAY).fill(new FluidStack(
                            PatternFluids.resolve(CHOCOLATE_ID).orElseThrow(), 1000), false), 1000,
                            "chocolate in its bay");
                    hall.aisle.insertAll(hall.aisle.handlerAt(hall.aisle.inventoryPos(SUPPLY_CHEST)),
                            new ItemStack(Items.BUCKET, 2));
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(hall.controller().availableFluid(hall.chocolate()), 1000L,
                            "the chocolate is indexed");
                    helper.assertValueEqual(hall.controller().countOf(ItemKey.of(Items.BUCKET)), 2L,
                            "two empty buckets");
                })
                .thenExecute(() -> {
                    TerminalFluidOutcome asked = hall.controller().requestFill(hall.abs(TERMINAL), hall.chocolate(),
                            2000, 64_000, StockAccess.PLAYER, FluidAcknowledgement.NONE);
                    helper.assertTrue(asked.question().isPresent(), "the click asks: " + asked);
                    FluidQuestion<ItemKey, FluidKey> question = asked.question().get();
                    helper.assertTrue(question.canFetch(), "what is stocked can be fetched");
                    helper.assertValueEqual(question.servedMb(), 1000L, "the stocked 1000 mB");
                    helper.assertTrue(question.makeFluid().isEmpty(), "no make is offered");
                    TerminalFluidOutcome accepted = hall.controller().requestFill(hall.abs(TERMINAL),
                            hall.chocolate(), 2000, 64_000, StockAccess.PLAYER, question.acknowledgement());
                    helper.assertTrue(accepted.result().isPresent() && accepted.result().get().request().isPresent(),
                            "the answer is a request: " + accepted);
                    helper.assertTrue(hall.controller().productionOrders().isEmpty(), "and no production order");
                })
                .thenSucceed();
    }

    /** R4 at a keeper: a FLUID row of 1000 mB chocolate reads NO_FLUID_RETURN, blocked, and orders nothing. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationWithoutFluidReturnRefusesKeeperFluidRow(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        hall.withoutFluidReturnExtras();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(hall::prepareWithoutFluidReturn)
                .thenWaitUntil(hall::assertReadyWithoutFluidReturn)
                .thenExecute(hall::keepChocolate)
                .thenWaitUntil(() -> helper.assertValueEqual(hall.controller().fluidRestockOutcomeOf(
                        hall.chocolate()), RestockOutcome.NO_FLUID_RETURN, "the chocolate row"))
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() * 2)
                .thenExecute(() -> {
                    RestockOutcome outcome = hall.controller().fluidRestockOutcomeOf(hall.chocolate());
                    helper.assertValueEqual(outcome, RestockOutcome.NO_FLUID_RETURN, "and stays so");
                    helper.assertTrue(outcome.isBlocked(), "blocked");
                    helper.assertTrue(hall.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /** R4 at a Fluid Output: "make it" for chocolate, one pulse, the make is refused NO_FLUID_RETURN, no order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationWithoutFluidReturnRefusesFluidOutputMake(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        hall.withoutFluidReturnExtras();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(hall::prepareWithoutFluidReturn)
                .thenWaitUntil(hall::assertReadyWithoutFluidReturn)
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = hall.aisle.fluidOutputAt(FLUID_OUTPUT);
                    output.filterBehaviour().setFilter(hall.chocolateBucket().toStack());
                    helper.assertTrue(output.setMakesFluid(true), "the output makes what is not stored");
                    output.onRedstoneChanged(true);
                })
                .thenWaitUntil(() -> {
                    Optional<FluidMakeRefusal> refusal = hall.controller()
                            .fluidMakeRefusalFor(hall.aisle.fluidOutputAt(FLUID_OUTPUT).demandId());
                    helper.assertTrue(refusal.isPresent(), "the make is refused");
                    helper.assertValueEqual(refusal.get().outcome(), RestockOutcome.NO_FLUID_RETURN,
                            "for the missing fluid return");
                })
                .thenExecute(() -> helper.assertTrue(hall.controller().productionOrders().isEmpty(),
                        "nothing is ordered"))
                .thenSucceed();
    }

    /** R4 healed: the keeper row reads NO_FLUID_RETURN; once the intake is bound, one bound restock order follows. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidReturnBoundHealsKeeperRow(GameTestHelper helper) {
        Hall hall = new Hall(helper, false, true);
        hall.withoutFluidReturnExtras();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(hall::prepareWithoutFluidReturn)
                .thenWaitUntil(hall::assertReadyWithoutFluidReturn)
                .thenExecute(hall::keepChocolate)
                .thenWaitUntil(() -> helper.assertValueEqual(hall.controller().fluidRestockOutcomeOf(
                        hall.chocolate()), RestockOutcome.NO_FLUID_RETURN, "the chocolate row"))
                .thenExecute(() -> helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(),
                        hall.abs(INTAKE)), ReturnInputBinding.BOUND, "the fluid return"))
                .thenWaitUntil(() -> helper.assertFalse(hall.controller().productionOrders().isEmpty(),
                        "the row orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = hall.onlyFluidOrder();
                    helper.assertTrue(order.isRestock(), "a restock order");
                    helper.assertTrue(order.selectorBound(), "bound to the line");
                    helper.assertValueEqual(order.selectorReturn(), Optional.of(INTAKE), "returning through the intake");
                })
                .thenSucceed();
    }

    // --- showing a fluid line by its fluid (R8) --------------------------------------------------------------------

    /**
     * R8: a switch to a bound lava order's bucket records the line's fluid; the station saves it and an older station
     * tag without it loads as an item line; what the controller last saw of the station follows it across a save (an
     * older controller tag loads none); a switch to an item line removes it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorFluidLineSavesSelectionFluid(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Arm arm = new Arm();
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.a().installTestSelectorArm(arm);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    ProductionOrder<ItemKey, RackPosition> order = queuedOrder(STATION_A, null, 1000,
                            Optional.of(INTAKE), Optional.of(LAVA_ID), Long.MAX_VALUE / 2);
                    id[0] = order.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order), "a queued lava order");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.a().selection(), Optional.of(LAVA_BUCKET),
                        "the line is set to the lava bucket"))
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    helper.assertValueEqual(hall.a().selectionFluid(), Optional.of(LAVA_ID), "for lava");
                    ServerLevel level = helper.getLevel();
                    CompoundTag stationTag = hall.a().saveWithFullMetadata(level.registryAccess());
                    WarehouseProductionBlockEntity loaded = loadCopy(helper, hall.a(), stationTag,
                            WarehouseProductionBlockEntity.class);
                    helper.assertValueEqual(loaded.selectionFluid(), Optional.of(LAVA_ID), "a saved station keeps it");
                    stationTag.getCompound(RECIPE_SELECTOR_TAG).remove(SELECTION_FLUID);
                    WarehouseProductionBlockEntity old = loadCopy(helper, hall.a(), stationTag,
                            WarehouseProductionBlockEntity.class);
                    helper.assertValueEqual(old.selection(), Optional.of(LAVA_BUCKET), "an older save keeps its line");
                    helper.assertTrue(old.selectionFluid().isEmpty(), "as an item line");
                    helper.assertValueEqual(hall.controller().selectorSelectionFluidSeenForTest(STATION_A),
                            Optional.of(LAVA_ID), "the controller saw the fluid line");
                    WarehouseControllerBlockEntity controller = hall.controller();
                    CompoundTag tag = controller.saveWithFullMetadata(level.registryAccess());
                    CompoundTag oldTag = tag.copy();
                    ListTag seen = oldTag.getList(SELECTOR_LAST_SEEN_TAG, Tag.TAG_COMPOUND);
                    for (int i = 0; i < seen.size(); i++)
                        seen.getCompound(i).remove(SELECTION_FLUID);
                    level.setBlockEntity(loadCopy(helper, controller, oldTag, WarehouseControllerBlockEntity.class));
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), true);
                    helper.assertTrue(hall.controller().selectorSelectionFluidSeenForTest(STATION_A).isEmpty(),
                            "an older controller save remembers no fluid");
                    level.setBlockEntity(loadCopy(helper, hall.controller(), tag,
                            WarehouseControllerBlockEntity.class));
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), true);
                    helper.assertValueEqual(hall.controller().selectorSelectionFluidSeenForTest(STATION_A),
                            Optional.of(LAVA_ID), "a saved controller remembers the fluid line");
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), false);
                    helper.assertTrue(hall.controller().cancelProductionOrder(id[0]).isPresent(),
                            "the lava order is cancelled");
                    helper.assertTrue(hall.controller().addProductionOrderForTest(queuedOrder(STATION_A, PLANK, 4,
                            Optional.of(RETURN_A), Optional.empty(), Long.MAX_VALUE / 2)), "a plank order");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.a().selection(), Optional.of(PLANK),
                        "the line switched to planks"))
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    helper.assertTrue(hall.a().selectionFluid().isEmpty(), "an item line has no fluid");
                    helper.assertTrue(hall.controller().selectorSelectionFluidSeenForTest(STATION_A).isEmpty(),
                            "and the controller sees none");
                })
                .thenSucceed();
    }

    /** R8: an order waiting behind a lava line names lava, not its bucket. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorWaitNamesTheFluid(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Arm arm = new Arm();
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.a().installTestSelectorArm(arm);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    helper.assertTrue(hall.controller().addProductionOrderForTest(fluidOrderInLine(STATION_A, INTAKE)),
                            "a lava order in the line");
                    ProductionOrder<ItemKey, RackPosition> planks = queuedOrder(STATION_A, PLANK, 4,
                            Optional.of(RETURN_A), Optional.empty(), Long.MAX_VALUE / 2);
                    id[0] = planks.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(planks), "a plank order behind it");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.a().selection(), Optional.of(LAVA_BUCKET),
                        "the line is set to the lava bucket"))
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    ProductionScreenState.OrderView view = null;
                    for (ProductionScreenState.OrderView found : hall.controller().productionOrderViews(
                            hall.controller().productionOrdersAt(hall.abs(STATION_A)))) {
                        if (found.id().equals(id[0]))
                            view = found;
                    }
                    helper.assertTrue(view != null, "the plank order has a line");
                    helper.assertValueEqual(view.selectorWait(), SelectorWait.BEHIND, "it waits behind the lava");
                    helper.assertValueEqual(view.selectorWaitFluid(), Optional.of(LAVA_ID), "named by its fluid");
                    WarehouseProductionBlockEntity station = hall.a();
                    station.onGoggleObserved();
                    helper.assertValueEqual(station.productionSummary().selector().headFluid(), Optional.of(LAVA_ID),
                            "the goggles name it too");
                })
                .thenSucceed();
    }

    /** Spec D3: the station goggles say where the fluid return is, or that a fluid pattern has none. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationGogglesShowFluidReturn(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.chocolatePattern(hall.a());
                    hall.selectMixer(hall.a());
                    helper.assertTrue(selectorGoggleKeys(hall.a()).contains(
                            WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN_NONE)),
                            "a fluid pattern without a fluid return is named: " + selectorGoggleKeys(hall.a()));
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    List<String> keys = selectorGoggleKeys(hall.a());
                    int row = keys.indexOf(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN));
                    helper.assertTrue(row >= 0, "the fluid return is named: " + keys);
                    helper.assertFalse(keys.contains(
                            WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN_NONE)),
                            "and no longer missing");
                    BlockPos intake = hall.abs(INTAKE);
                    helper.assertValueEqual(selectorGoggleArgs(hall.a(), row), List.of(intake.getX() + ", "
                            + intake.getY() + ", " + intake.getZ()), "by its position");
                })
                .thenSucceed();
    }

    /**
     * Spec D3 with R4: once the bound Fluid Intake is broken, the station's screen flags its fluid pattern again and its
     * goggles say the fluid return is not ready, exactly as the controller leaves the pattern out.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorStationShowsABrokenFluidReturnAsNotReady(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        ProductionMenu[] menu = new ProductionMenu[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.chocolatePattern(hall.a(), 2);
                    hall.selectMixer(hall.a());
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                    Vec3 center = Vec3.atCenterOf(hall.abs(STATION_A));
                    player.moveTo(center.x, center.y, center.z);
                    menu[0] = ProductionMenu.create(player.containerMenu.containerId + 1, player.getInventory(),
                            hall.a());
                    helper.assertTrue(menu[0].screenState().selector().fluidPatternsWithoutReturn().isEmpty(),
                            "a ready fluid return flags nothing");
                    helper.assertTrue(hall.a().selectorFluidReturnReady(), "and is ready");
                    helper.setBlock(hall.aisle.rackPos(INTAKE), Blocks.AIR.defaultBlockState());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.controller().fluidInputStations().size(), 1,
                        "the broken intake left the warehouse"))
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.a().selectorFluidReturn(), Optional.of(hall.abs(INTAKE)),
                            "the station still names its intake");
                    helper.assertFalse(hall.a().selectorFluidReturnReady(), "but it is not ready");
                    ProductionScreenState state = menu[0].screenState();
                    helper.assertValueEqual(state.selector().fluidPatternsWithoutReturn(), Set.of(2),
                            "the chocolate pattern is flagged again");
                    List<String> keys = selectorGoggleKeys(hall.a());
                    int row = keys.indexOf(WareworksLang.key(
                            WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN_NOT_READY));
                    helper.assertTrue(row >= 0, "the goggles say it is not ready: " + keys);
                    helper.assertFalse(keys.contains(WareworksLang.key(
                            WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN)), "and never call it bound");
                    BlockPos intake = hall.abs(INTAKE);
                    helper.assertValueEqual(selectorGoggleArgs(hall.a(), row), List.of(intake.getX() + ", "
                            + intake.getY() + ", " + intake.getZ()), "by its position");
                })
                .thenSucceed();
    }

    /**
     * R8: a lava order cancelled with its magma half handed over holds the lava line; the screen's hold names lava,
     * the station goggles say "Now making: Lava", not its bucket, and a Recipe Selector whose Basin filter is the lava
     * bucket names lava as its filter.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorHoldAndGogglesNameTheFluid(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Arm arm = new Arm();
        BlockPos basin = new BlockPos(13, BASE_Y, 3);
        BlockPos selector = basin.west();
        helper.setBlock(basin, AllBlocks.BASIN.getDefaultState());
        helper.setBlock(selector, WareworksBlocks.RECIPE_SELECTOR.getDefaultState()
                .setValue(RecipeSelectorBlock.FACING, Direction.EAST));
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.a().installTestSelectorArm(arm);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 2, 1));
                    ProductionOrder<ItemKey, RackPosition> order = new ProductionOrder<ItemKey, RackPosition>(
                            UUID.randomUUID(), STATION_A, null, 1000, lines,
                            ProductionOrderState.WAITING_FOR_INGREDIENTS, Long.MAX_VALUE / 2, 0L, 0L,
                            Optional.empty(), 0L, false, Optional.empty(), Optional.of(INTAKE), 1,
                            Optional.of(LAVA_ID));
                    id[0] = order.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order), "half a lava run handed over");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.a().selection(), Optional.of(LAVA_BUCKET),
                        "the line is set to the lava bucket"))
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    helper.assertTrue(hall.controller().cancelProductionOrder(id[0]).isPresent(), "the order ends");
                    helper.assertTrue(hall.a().selectorHold().isPresent(), "the lost magma holds the station");
                    Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                    Vec3 center = Vec3.atCenterOf(hall.abs(STATION_A));
                    player.moveTo(center.x, center.y, center.z);
                    ProductionScreenState.SelectorView view = ProductionMenu.create(
                            player.containerMenu.containerId + 1, player.getInventory(), hall.a()).screenState()
                            .selector();
                    helper.assertValueEqual(view.holdFluid(), Optional.of(LAVA_ID), "the screen's hold names lava");
                    helper.assertValueEqual(view.selectionFluid(), Optional.of(LAVA_ID), "and so does its line");
                    List<String> keys = selectorGoggleKeys(hall.a());
                    int row = keys.indexOf(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_MAKING));
                    helper.assertTrue(row >= 0, "the goggles say what the line makes: " + keys);
                    helper.assertTrue(keys.contains(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_HOLD)),
                            "and that it holds");
                    helper.assertValueEqual(selectorGoggleArgs(hall.a(), row), List.of(LAVA.hoverName().getString()),
                            "lava, not " + LAVA_BUCKET.toStack().getHoverName().getString());
                    RecipeSelectorBlockEntity plate = selectorAt(helper, selector);
                    plate.forceStationForTest(hall.abs(STATION_A));
                    helper.assertValueEqual(plate.armFor(LAVA_BUCKET, true), Optional.empty(),
                            "the Basin filter is the lava bucket");
                    helper.assertValueEqual(plate.createSummary().filterFluid(), Optional.of(LAVA_ID),
                            "the selector names its filter by the fluid");
                })
                .thenSucceed();
    }

    /** Spec D3: a VALID fluid-result pattern is flagged in the screen while the station has no fluid return. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorScreenFlagsAFluidPatternWithoutReturn(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.chocolatePattern(hall.a(), 2);
                    hall.selectMixer(hall.a());
                    Player player = helper.makeMockPlayer(GameType.SURVIVAL);
                    Vec3 center = Vec3.atCenterOf(hall.abs(STATION_A));
                    player.moveTo(center.x, center.y, center.z);
                    ProductionMenu menu = ProductionMenu.create(player.containerMenu.containerId + 1,
                            player.getInventory(), hall.a());
                    ProductionScreenState state = menu.screenState();
                    helper.assertValueEqual(state.selectorCheck(2), Optional.of(SelectorRecipeCheck.Verdict.VALID),
                            "the chocolate pattern passes the check");
                    helper.assertValueEqual(state.selector().fluidPatternsWithoutReturn(), Set.of(2),
                            "but is flagged without a fluid return");
                    helper.assertTrue(state.selector().fluidReturn().isEmpty(), "none is bound");
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    state = menu.screenState();
                    helper.assertTrue(state.selector().fluidPatternsWithoutReturn().isEmpty(), "nothing is flagged");
                    helper.assertValueEqual(state.selector().fluidReturn(), Optional.of(hall.abs(INTAKE)),
                            "the intake is shown");
                })
                .thenSucceed();
    }

    /**
     * R3, review focus 3 unloaded: while the station of a lava line is not loaded, a lava bucket at its item return
     * input is not expected; it is quarantined there and credits nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorUnloadedFluidLineQuarantinesItsBucket(GameTestHelper helper) {
        Hall hall = new Hall(helper);
        Arm arm = new Arm();
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    hall.a().installTestSelectorArm(arm);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrderInLine(STATION_A, INTAKE);
                    id[0] = order.id();
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order), "a bound lava order");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(hall.a().selection(), Optional.of(LAVA_BUCKET),
                        "the line is set to the lava bucket"))
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), true);
                    helper.assertFalse(hall.controller().selectorExpectedForTest(STATION_A).contains(LAVA_BUCKET),
                            "the bucket is not expected at the item return input");
                    helper.assertTrue(hall.controller().selectorQuarantines(hall.abs(RETURN_A), LAVA_BUCKET),
                            "it is quarantined there");
                    hall.aisle.insertAll(hall.aisle.handlerAt(hall.aisle.rackPos(RETURN_A)), LAVA_BUCKET.toStack(1));
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    helper.assertValueEqual(hall.aisle.stationCount(RETURN_A, LAVA_BUCKET), 1L,
                            "it stays in the return input");
                    helper.assertValueEqual(hall.order(id[0]).produced(), 0L, "and credits nothing");
                    hall.controller().hideSelectorStationForTest(hall.abs(STATION_A), false);
                })
                .thenSucceed();
    }

    // --- a real Basin and a save mid carry (Task 8) ----------------------------------------------------------------

    /**
     * Review focus 5: a real Basin under a Mechanical Mixer on a creative Blaze Burner, served by the real Recipe
     * Selector (placed and bound with real sneak-clicks), makes 250 mB of chocolate for a bound fluid order, then
     * switches to andesite alloy for the item order queued behind it. The filter changes away from the chocolate bucket
     * only in a tick after which the Basin was idle ({@link SelectorMachine#idle()}), both its tanks were empty and the
     * chocolate order was complete; it never names anything but the chocolate bucket and the alloy.
     * <p>
     * The order is completed first by 250 mB the test pours into the bound intake while the Basin still holds the
     * chocolate of its run: complete, but not empty, so the filter must stay. Only once that chocolate has left the
     * Basin (into the intake, where it lands as stock and credits nothing more) may the line switch.
     * <p>
     * The test carries between the warehouse and the machine, as the other real-Basin tests do
     * ({@code SelectorReturnContainerGameTests}): the sugar and cocoa out of the station's buffer and the milk out of its
     * tank (top face) into the Basin, the chocolate out of the Basin's output tank into the intake, the alloy out of the
     * Basin into the return input. A drain-and-pump route was not built: Create's Basin pours its spout only into a
     * block below the side it faces, and what this test pins is the filter rule, not Create's piping.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = BASIN_TIMEOUT_TICKS)
    public static void selectorSwitchesFromChocolateOnlyAfterTheBasinIsEmpty(GameTestHelper helper) {
        BasinRig rig = new BasinRig(helper);
        UUID[] ids = new UUID[2];
        rig.start()
                .thenExecute(() -> {
                    helper.assertValueEqual(rig.controller().makeFluid(rig.chocolate(), 250, StockAccess.PLAYER),
                            250L, "250 mB of chocolate ordered");
                    ids[0] = rig.onlyFluidOrder().id();
                    helper.assertTrue(rig.order(ids[0]).selectorBound(), "bound to the line");
                    helper.assertValueEqual(rig.order(ids[0]).selectorReturn(), Optional.of(INTAKE),
                            "returning through the bound intake");
                    RequestResult alloy = rig.controller().request(rig.abs(BASIN_OUTPUT), ALLOY, 1);
                    helper.assertTrue(alloy.isAccepted(), "the alloy order is accepted: " + alloy);
                    helper.assertValueEqual(alloy.producing(), 1, "and made");
                    ids[1] = rig.onlyItemOrder().id();
                    rig.watchSwitches(ids[0]);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(rig.basinFilter(), rig.chocolateBucket(),
                            "the Basin is set to chocolate first");
                    helper.assertValueEqual(rig.stationCount(SUGAR), 1, "the sugar is at the station");
                    helper.assertValueEqual(rig.stationCount(COCOA), 1, "the cocoa is at the station");
                    helper.assertValueEqual(rig.stationTank().drain(1000, IFluidHandler.FluidAction.SIMULATE)
                            .getAmount(), 250, "250 mB of milk poured into the station");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(rig.stationCount(ANDESITE), 0, "no alloy ingredient yet");
                    rig.carryIntoBasin(SUGAR, COCOA);
                    FluidStack milk = rig.stationTank().drain(250, IFluidHandler.FluidAction.EXECUTE);
                    helper.assertValueEqual(milk.getAmount(), 250, "the milk out of the station");
                    helper.assertValueEqual(rig.basin().getTanks().getFirst().getCapability().fill(milk,
                            IFluidHandler.FluidAction.EXECUTE), 250, "into the Basin");
                    rig.basin().notifyChangeOfContents();
                    rig.watch.observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.basinOutputMb(rig.chocolate()), 250,
                        "the Mixer made 250 mB of chocolate in the Basin"))
                .thenExecute(() -> {
                    helper.assertTrue(rig.order(ids[0]).isOpen(), "the chocolate order still waits for its return");
                    rig.fillIntake(250);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.order(ids[0]).state(),
                        ProductionOrderState.COMPLETE, "the landing completes the chocolate order"))
                .thenExecuteAfter(BASIN_SETTLE_TICKS, () -> {
                    helper.assertValueEqual(rig.basinOutputMb(rig.chocolate()), 250, "the Basin still holds it");
                    helper.assertValueEqual(rig.basinFilter(), rig.chocolateBucket(),
                            "so the filter stays on chocolate");
                    helper.assertValueEqual(rig.stationCount(ANDESITE), 0, "and no alloy ingredient is sent");
                    FluidStack made = rig.basin().getTanks().getSecond().getCapability().drain(250,
                            IFluidHandler.FluidAction.EXECUTE);
                    helper.assertValueEqual(made.getAmount(), 250, "the chocolate out of the Basin");
                    helper.assertValueEqual(rig.aisle.fluidIntakeAt(INTAKE).buffer().fill(rig.chocolate(), 250, false),
                            250, "into the intake");
                    rig.basin().notifyChangeOfContents();
                    rig.watch.observe();
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(rig.basinFilter(), ALLOY.getItem(),
                            "the line switched to alloy");
                    helper.assertValueEqual(rig.stationCount(ANDESITE), 1, "the andesite is at the station");
                    helper.assertValueEqual(rig.stationCount(IRON_NUGGET), 1, "the nugget is at the station");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(rig.order(ids[0]).produced(), 250L,
                            "the Basin's own chocolate landed as stock, credited nothing more");
                    rig.carryIntoBasin(ANDESITE, IRON_NUGGET);
                    rig.watch.observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.basinItems(ALLOY), 1, "the Mixer made the alloy"))
                .thenExecute(() -> {
                    rig.extractAll(rig.basin().getOutputInventory(), ALLOY);
                    rig.basin().notifyChangeOfContents();
                    rig.aisle.insertAll(rig.aisle.handlerAt(rig.aisle.rackPos(RETURN_A)), ALLOY.toStack(1));
                    rig.watch.observe();
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(rig.aisle.stationCount(BASIN_OUTPUT, ALLOY), 1L,
                            "the alloy reached the output");
                    helper.assertValueEqual(rig.order(ids[1]).state(), ProductionOrderState.COMPLETE,
                            "the alloy order is complete");
                    helper.assertValueEqual(rig.basinFilter(), ALLOY.getItem(), "the filter is the alloy");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(rig.watch.switches, 2, "set to chocolate once, then to alloy once");
                    helper.assertValueEqual(rig.bay(MADE_BAY).millibuckets(), 500,
                            "both 250 mB of chocolate are stored");
                    helper.assertValueEqual(rig.order(ids[0]).produced(), 250L, "the chocolate order once");
                    helper.assertTrue(rig.station().selectorHold().isEmpty(), "and the station never holds");
                })
                .thenSucceed();
    }

    /**
     * Review focus 4: the crane carries a picked collect out of station A's bound intake when dock and controller are
     * saved and replaced. The same job lands once and completes the bound order; its {@code selectorRuns} and
     * {@code selectorReturn} read back as before the save; a second landing out of the same intake, and a second save,
     * credit nothing more.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CRANE_TIMEOUT_TICKS)
    public static void selectorFluidCreditedOnceAfterSaveMidCarry(GameTestHelper helper) {
        Hall hall = new Hall(helper, true, true);
        UUID[] id = new UUID[1];
        int[] runs = new int[1];
        List<Optional<RackPosition>> returns = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(hall::assertReady)
                .thenExecute(() -> {
                    hall.select(hall.a(), true);
                    helper.assertValueEqual(hall.controller().bindSelectorFluidReturn(hall.a(), hall.abs(INTAKE)),
                            ReturnInputBinding.BOUND, "the fluid return");
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrderInLine(STATION_A, INTAKE);
                    id[0] = order.id();
                    runs[0] = order.selectorRuns();
                    returns.add(order.selectorReturn());
                    helper.assertTrue(hall.controller().addProductionOrderForTest(order), "a bound lava order");
                    helper.assertValueEqual(hall.aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 1000, false), 1000,
                            "1000 mB of lava into the bound intake");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.carrying(helper, hall.aisle, 1000))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = hall.aisle.dock();
                    WarehouseControllerBlockEntity controller = hall.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    level.setBlockEntity(loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class));
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(hall.aisle.dock() != dock && hall.controller() != controller, "both replaced");
                    helper.assertValueEqual(hall.aisle.dock().currentJob().map(TransportJob::id),
                            Optional.of(job.id()), "the same job id");
                    ProductionOrder<ItemKey, RackPosition> read = hall.order(id[0]);
                    helper.assertValueEqual(read.resultFluid(), Optional.of(LAVA_ID), "the order's fluid reads back");
                    helper.assertValueEqual(read.produced(), 0L, "nothing produced yet");
                    helper.assertTrue(read.selectorBound(), "still bound to the line");
                    helper.assertValueEqual(read.selectorRuns(), runs[0], "its runs read back");
                    helper.assertValueEqual(read.selectorReturn(), returns.getFirst(), "its fluid return reads back");
                })
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = hall.order(id[0]);
                    helper.assertValueEqual(order.produced(), 1000L, "credited once with the landing");
                    helper.assertValueEqual(order.state(), ProductionOrderState.COMPLETE, "and complete");
                    helper.assertTrue(hall.aisle.dock().currentJob().isEmpty(), "the crane is done");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.bay(MADE_BAY).millibuckets() + hall.bay(MILK_BAY).millibuckets(),
                            1000, "the lava is stored");
                    helper.assertValueEqual(hall.aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 1000, false), 1000,
                            "1000 mB more out of the same intake");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(hall.bay(MADE_BAY).millibuckets() + hall.bay(MILK_BAY).millibuckets(),
                            2000, "the second landing is stored too");
                    helper.assertTrue(hall.aisle.dock().currentJob().isEmpty(), "the crane is done");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(hall.order(id[0]).produced(), 1000L, "the second landing credits nothing");
                    WarehouseControllerBlockEntity controller = hall.controller();
                    CompoundTag tag = controller.saveWithFullMetadata(helper.getLevel().registryAccess());
                    helper.getLevel().setBlockEntity(loadCopy(helper, controller, tag,
                            WarehouseControllerBlockEntity.class));
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    ProductionOrder<ItemKey, RackPosition> read = hall.order(id[0]);
                    helper.assertValueEqual(read.produced(), 1000L, "still 1000 after a second save");
                    helper.assertValueEqual(read.state(), ProductionOrderState.COMPLETE, "and complete");
                })
                .thenSucceed();
    }

    /** The lang keys of {@code station}'s selector goggle rows, observed now. */
    private static List<String> selectorGoggleKeys(WarehouseProductionBlockEntity station) {
        station.onGoggleObserved();
        List<String> keys = new ArrayList<>();
        for (LangBuilder row : station.selectorGoggleRows()) {
            Component component = row.component();
            keys.add(component.getContents() instanceof TranslatableContents translatable ? translatable.getKey()
                    : "<literal> " + component.getString());
        }
        return keys;
    }

    /** The arguments of {@code station}'s selector goggle row at {@code index}, as plain strings. */
    private static List<String> selectorGoggleArgs(WarehouseProductionBlockEntity station, int index) {
        List<String> args = new ArrayList<>();
        List<LangBuilder> rows = station.selectorGoggleRows();
        if (index < rows.size() && rows.get(index).component().getContents() instanceof TranslatableContents row) {
            for (Object arg : row.getArgs())
                args.add(arg instanceof Component component ? component.getString() : String.valueOf(arg));
        }
        return args;
    }

    private static RecipeSelectorBlockEntity selectorAt(GameTestHelper helper, BlockPos pos) {
        if (helper.getBlockEntity(pos) instanceof RecipeSelectorBlockEntity found)
            return found;
        helper.fail("no Recipe Selector", pos);
        throw new IllegalStateException("unreachable");
    }

    private static ProductionOrder<ItemKey, RackPosition> fluidOrderInLine(RackPosition station, RackPosition intake) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 1, 1));
        return new ProductionOrder<ItemKey, RackPosition>(UUID.randomUUID(), station, null, 1000, lines,
                ProductionOrderState.DELIVERED, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), Optional.of(intake), 1, Optional.of(LAVA_ID));
    }

    /** A bound order at {@code station} with nothing handed over yet: an item order, or a fluid order without one. */
    private static ProductionOrder<ItemKey, RackPosition> queuedOrder(RackPosition station, ItemKey result, int amount,
            Optional<RackPosition> returnRack, Optional<String> fluid, long deadline) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 1, 0));
        return new ProductionOrder<ItemKey, RackPosition>(UUID.randomUUID(), station, result, amount, lines,
                ProductionOrderState.WAITING_FOR_INGREDIENTS, deadline, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), returnRack, 1, fluid);
    }

    /** A bound plank order at {@code station} returning through {@code input}, its one ingredient handed over. */
    private static ProductionOrder<ItemKey, RackPosition> itemOrderInLine(RackPosition station, RackPosition input) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 1, 1));
        return new ProductionOrder<ItemKey, RackPosition>(UUID.randomUUID(), station, PLANK, 4, lines,
                ProductionOrderState.DELIVERED, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), Optional.of(input), 1);
    }

    /** The test aisle of the class comment. */
    private static final class Hall {
        final GameTestHelper helper;
        final AisleFixture aisle;

        Hall(GameTestHelper helper) {
            this(helper, false, false);
        }

        /**
         * With {@code motor}, a crane that runs (a creative motor); with {@code supplied}, a Crane Fluid Tank, sugar and
         * cocoa beans in a chest and two empty copper Fluid Bays ({@link #MILK_BAY}, {@link #MADE_BAY}).
         */
        Hall(GameTestHelper helper, boolean motor, boolean supplied) {
            this.helper = helper;
            aisle = new AisleFixture(helper, AISLE_Z, RAILS);
            if (supplied) {
                for (RackPosition bay : List.of(MILK_BAY, MADE_BAY))
                    helper.setBlock(aisle.rackPos(bay), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                            .setValue(FluidBayBlock.FACING, aisle.sideDirection(bay)));
            }
            aisle.build(motor);
            if (motor)
                aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
            if (supplied) {
                aisle.storage(SUPPLY_CHEST, SUGAR.toStack(4), COCOA.toStack(4));
                aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
            }
            aisle.production(STATION_A);
            aisle.production(STATION_B);
            aisle.input(RETURN_A);
            aisle.input(RETURN_B);
            aisle.fluidIntake(INTAKE);
            aisle.fluidIntake(SECOND_INTAKE);
        }

        WarehouseControllerBlockEntity controller() {
            return aisle.controller();
        }

        WarehouseProductionBlockEntity a() {
            return aisle.productionAt(STATION_A);
        }

        WarehouseProductionBlockEntity b() {
            return aisle.productionAt(STATION_B);
        }

        BlockPos abs(RackPosition rack) {
            return aisle.absoluteRackPos(rack);
        }

        FluidBayBlockEntity bay(RackPosition rack) {
            return CraneTankPlanGameTests.bayAt(helper, aisle, rack);
        }

        ProductionOrder<ItemKey, RackPosition> order(UUID id) {
            Optional<ProductionOrder<ItemKey, RackPosition>> order = controller().productionOrder(id);
            if (order.isEmpty()) {
                helper.fail("order " + id + " is gone");
                throw new IllegalStateException("unreachable");
            }
            return order.get();
        }

        ProductionOrder<ItemKey, RackPosition> onlyFluidOrder() {
            List<ProductionOrder<ItemKey, RackPosition>> fluid = new ArrayList<>();
            for (ProductionOrder<ItemKey, RackPosition> order : controller().productionOrders()) {
                if (order.makesFluid())
                    fluid.add(order);
            }
            if (fluid.size() != 1) {
                helper.fail("expected exactly one fluid order, found " + fluid);
                throw new IllegalStateException("unreachable");
            }
            return fluid.getFirst();
        }

        SelectorGate.Decision<ItemKey> decision() {
            Optional<SelectorGate.Decision<ItemKey>> decision = controller().selectorDecision(abs(STATION_A));
            if (decision.isEmpty() || decision.get() == null) {
                helper.fail("station A has no selector decision");
                throw new IllegalStateException("unreachable");
            }
            return decision.get();
        }

        /** Slot 0 of {@code station}: Create's {@code mixing/chocolate}, one run. */
        void chocolatePattern(WarehouseProductionBlockEntity station) {
            chocolatePattern(station, 0);
        }

        /** Pattern slot {@code slot} of {@code station}: Create's {@code mixing/chocolate}, one run. */
        void chocolatePattern(WarehouseProductionBlockEntity station, int slot) {
            helper.assertTrue(station.setPatternEntry(slot, 0, SUGAR, 1), "sugar");
            helper.assertTrue(station.setPatternEntry(slot, 1, COCOA, 1), "cocoa");
            helper.assertValueEqual(station.editFluidCell(slot, 0, MILK_ID, 250),
                    WarehouseProductionBlockEntity.EditOutcome.CHANGED, "milk");
            helper.assertValueEqual(station.editFluidResult(slot, Optional.of(new FluidCell(CHOCOLATE_ID, 250))),
                    WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes chocolate");
        }

        /** Local mode over a Mixer and Basin (the kind known, no real machine), station A's return input bound. */
        void selectMixer(WarehouseProductionBlockEntity station) {
            helper.assertValueEqual(station.setSelectorMode(SelectorMode.LOCAL,
                    Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                    WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "local mode over a mixer");
            helper.assertValueEqual(controller().bindSelectorReturnInput(station, abs(RETURN_A)),
                    ReturnInputBinding.BOUND, "the return input");
        }

        /** A terminal, a Stock Keeper and a Fluid Output beside the hall (placed before the controller scans). */
        void withoutFluidReturnExtras() {
            aisle.terminal(TERMINAL);
            aisle.stockKeeper(KEEPER);
            aisle.fluidOutput(FLUID_OUTPUT);
        }

        /** Once recorded: station A makes chocolate over a mixer with no fluid return, and the milk bay is filled. */
        void prepareWithoutFluidReturn() {
            chocolatePattern(a());
            selectMixer(a());
            helper.assertValueEqual(bay(MILK_BAY).fill(new FluidStack(PatternFluids.resolve(MILK_ID).orElseThrow(),
                    1000), false), 1000, "milk in its bay");
        }

        /** {@link #prepareWithoutFluidReturn} indexed: milk, sugar and cocoa in stock, station A without a fluid return. */
        void assertReadyWithoutFluidReturn() {
            helper.assertValueEqual(controller().outputStations().size(), 1, "the terminal is recorded");
            helper.assertValueEqual(controller().countOf(SUGAR), 4L, "sugar in stock");
            helper.assertValueEqual(controller().countOf(COCOA), 4L, "cocoa in stock");
            helper.assertValueEqual(controller().availableFluid(FluidKey.of(PatternFluids.resolve(MILK_ID)
                    .orElseThrow())), 1000L, "milk in stock");
            helper.assertTrue(a().selectorFluidReturn().isEmpty(), "station A has no fluid return");
            helper.assertTrue(controller().fluidsWithoutReturn().contains(chocolate()),
                    "chocolate is made only without a fluid return");
            helper.assertFalse(controller().producibleFluids().contains(chocolate()), "so it is not producible");
        }

        FluidKey chocolate() {
            return FluidKey.of(PatternFluids.resolve(CHOCOLATE_ID).orElseThrow());
        }

        ItemKey chocolateBucket() {
            return FluidResults.bucketOf(CHOCOLATE_ID).orElseThrow();
        }

        /** The terminal's chocolate cell. */
        TerminalFluids.Row chocolateRow() {
            for (TerminalFluids.Row row : controller().terminalFluidRows()) {
                if (row.fluid().equals(chocolate()))
                    return row;
            }
            helper.fail("no chocolate cell in " + controller().terminalFluidRows());
            throw new IllegalStateException("unreachable");
        }

        /** Row 0 of the keeper keeps 1000 mB of chocolate (a FLUID row by its filled bucket). */
        void keepChocolate() {
            WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(KEEPER);
            keeper.editRule(0, StockKeeperRules.FIELD_ITEM, chocolateBucket(), 0L);
            keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 1000L);
        }

        void assertReady() {
            helper.assertValueEqual(controller().productionStations().size(), 2, "both stations are recorded");
            helper.assertValueEqual(controller().inputStations().size(), 2, "both inputs are recorded");
            helper.assertValueEqual(controller().fluidInputStations().size(), 2, "both intakes are recorded");
        }

        /** Local mode without a machine; with {@code returnInput}, station A's return input bound. */
        void select(WarehouseProductionBlockEntity station, boolean returnInput) {
            helper.assertValueEqual(station.setSelectorMode(SelectorMode.LOCAL, Optional.empty()),
                    WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "local mode");
            if (returnInput)
                helper.assertValueEqual(controller().bindSelectorReturnInput(station, abs(RETURN_A)),
                        ReturnInputBinding.BOUND, "the return input");
        }
    }

    /** The machine behind a selector in local mode, as {@code RecipeSelectorGameTests} plays it: one filter. */
    private static final class Arm implements WarehouseProductionBlockEntity.SelectorArm {
        Optional<ItemKey> filter = Optional.empty();
        final List<ItemKey> switches = new ArrayList<>();

        @Override
        public Optional<SelectorWait> arm(ItemKey target, boolean switching) {
            if (filter.equals(Optional.of(target)))
                return Optional.empty();
            filter = Optional.of(target);
            switches.add(target);
            return Optional.empty();
        }
    }

    /** A real player holding a selector item, sneak-clicking through the server's own dispatch. */
    private static final class Clicker {
        final GameTestHelper helper;
        final ClickingPlayer player;

        Clicker(GameTestHelper helper, ItemStack item) {
            this.helper = helper;
            this.player = ClickingPlayer.at(helper, new BlockPos(8, BASE_Y, 1));
            player.setItemInHand(InteractionHand.MAIN_HAND, item);
        }

        /** A sneak-click on the top face of the block at the test-relative {@code pos}. */
        void click(BlockPos pos) {
            BlockPos absolute = helper.absolutePos(pos);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute).relative(Direction.UP, 0.5),
                    Direction.UP, absolute, false);
            player.setShiftKeyDown(true);
            try {
                player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(),
                        InteractionHand.MAIN_HAND, hit);
            } finally {
                player.setShiftKeyDown(false);
            }
        }

        void assertTold(String key) {
            List<String> told = player.toldKeys();
            helper.assertTrue(!told.isEmpty() && told.get(told.size() - 1).equals(WareworksLang.key(key)),
                    "the player was told " + key + ", got " + (told.isEmpty() ? "nothing" : told.get(told.size() - 1)));
        }
    }

    /**
     * The aisle of {@link #selectorSwitchesFromChocolateOnlyAfterTheBasinIsEmpty}: station A at 0 right, its return
     * input at 1, the intake at 2 and an output at 3; sugar, cocoa beans, andesite and iron nuggets at 2 left, a milk
     * bay at 3 left and an empty copper bay at 4 left; a crane with a Crane Fluid Tank on a creative motor. Behind the
     * right plane at {@link #BASIN} a Basin on a creative Blaze Burner (kindled) under a Mechanical Mixer that its own
     * creative motor turns through a cogwheel; the selector goes on the Basin's west face.
     */
    static final class BasinRig {
        final GameTestHelper helper;
        final AisleFixture aisle;
        /** Where the Basin stands (test-relative); the burner is below it, the Mixer two above. */
        final BlockPos basinPos;
        SwitchWatch watch;

        BasinRig(GameTestHelper helper) {
            this(helper, BASIN);
        }

        BasinRig(GameTestHelper helper, BlockPos basin) {
            this.helper = helper;
            this.basinPos = basin.immutable();
            aisle = new AisleFixture(helper, AISLE_Z, RAILS);
            for (RackPosition bay : List.of(MILK_BAY, MADE_BAY))
                helper.setBlock(aisle.rackPos(bay), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                        .setValue(FluidBayBlock.FACING, aisle.sideDirection(bay)));
            aisle.build(true);
            aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
            aisle.storage(SUPPLY_CHEST, SUGAR.toStack(4), COCOA.toStack(4), ANDESITE.toStack(4),
                    IRON_NUGGET.toStack(4));
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
            aisle.production(STATION_A);
            aisle.input(RETURN_A);
            aisle.fluidIntake(INTAKE);
            aisle.output(BASIN_OUTPUT);
            // A creative burner keeps its heat level for good: its tick returns before it burns anything.
            helper.setBlock(basinPos.below(), AllBlocks.BLAZE_BURNER.getDefaultState()
                    .setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.KINDLED));
            if (helper.getBlockEntity(basinPos.below()) instanceof BlazeBurnerBlockEntity burner)
                burner.isCreative = true;
            else
                helper.fail("no Blaze Burner", basinPos.below());
            helper.setBlock(basinPos, AllBlocks.BASIN.getDefaultState());
            BlockPos mixer = basinPos.above(2);
            helper.setBlock(mixer, AllBlocks.MECHANICAL_MIXER.getDefaultState());
            helper.setBlock(mixer.east(), AllBlocks.COGWHEEL.getDefaultState());
            helper.setBlock(mixer.east().above(), AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(CreativeMotorBlock.FACING, Direction.DOWN));
            if (helper.getBlockEntity(mixer.east().above()) instanceof CreativeMotorBlockEntity motor)
                motor.generatedSpeed.setValue(BASIN_RPM);
            WarehouseProductionBlockEntity station = station();
            helper.assertTrue(station.setPatternEntry(0, 0, SUGAR, 1), "sugar");
            helper.assertTrue(station.setPatternEntry(0, 1, COCOA, 1), "cocoa");
            helper.assertValueEqual(station.editFluidCell(0, 0, MILK_ID, 250),
                    WarehouseProductionBlockEntity.EditOutcome.CHANGED, "milk");
            helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(CHOCOLATE_ID, 250))),
                    WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes chocolate");
            helper.assertTrue(station.setPatternEntry(1, 0, ANDESITE, 1), "andesite");
            helper.assertTrue(station.setPatternEntry(1, 1, IRON_NUGGET, 1), "an iron nugget");
            helper.assertTrue(station.setPatternEntry(1, ProductionPatterns.RESULT_ENTRY, ALLOY, 1),
                    "make andesite alloy");
        }

        /** The warehouse is ready and the milk stocked, then the selector is linked, bound and placed by sneak-clicks. */
        GameTestSequence start() {
            return helper.startSequence()
                    .thenWaitUntil(() -> {
                        aisle.assertReady(3, 1, 1);
                        helper.assertValueEqual(controller().fluidInputStations().size(), 1, "the intake");
                    })
                    .thenExecute(() -> {
                        helper.assertValueEqual(bay(MILK_BAY).fill(new FluidStack(milk(), 1000), false), 1000,
                                "milk in its bay");
                        select();
                    })
                    .thenWaitUntil(() -> {
                        helper.assertValueEqual(controller().availableFluid(FluidKey.of(milk())), 1000L,
                                "the milk is indexed");
                        helper.assertValueEqual(controller().countOf(SUGAR), 4L, "sugar in stock");
                        helper.assertValueEqual(controller().countOf(ANDESITE), 4L, "andesite in stock");
                        helper.assertTrue(helper.getBlockEntity(basinPos.above(2)) instanceof MechanicalMixerBlockEntity
                                mixer && mixer.getSpeed() != 0, "the Mixer turns");
                        helper.assertValueEqual(BasinBlockEntity.getHeatLevelOf(helper.getBlockState(basinPos.below())),
                                BlazeBurnerBlock.HeatLevel.KINDLED, "the Basin is heated");
                        helper.assertTrue(controller().producibleFluids().contains(chocolate()),
                                "the aisle can make chocolate");
                    });
        }

        /** Link the station, bind the return input and the intake, then place the selector on the Basin's west face. */
        private void select() {
            ClickingPlayer player = ClickingPlayer.at(helper, new BlockPos(8, BASE_Y, 1));
            player.setItemInHand(InteractionHand.MAIN_HAND, WareworksBlocks.RECIPE_SELECTOR.asItem()
                    .getDefaultInstance());
            sneakClick(player, aisle.rackPos(STATION_A), Direction.UP);
            ItemStack linked = player.getMainHandItem().copy();
            sneakClick(player, aisle.rackPos(RETURN_A), Direction.UP);
            assertTold(player, WareworksLang.SELECTOR_BOUND_RETURN_INPUT);
            sneakClick(player, aisle.rackPos(INTAKE), Direction.UP);
            assertTold(player, WareworksLang.SELECTOR_BOUND_FLUID_RETURN);
            player.setItemInHand(InteractionHand.MAIN_HAND, linked);
            sneakClick(player, basinPos, Direction.WEST);
            assertTold(player, WareworksLang.SELECTOR_PLACED);
            WarehouseProductionBlockEntity station = station();
            helper.assertValueEqual(station.selectorMode(), SelectorMode.LOCAL, "a real local selector");
            helper.assertValueEqual(station.selectorReturnInput(), Optional.of(abs(RETURN_A)), "the return input");
            helper.assertValueEqual(station.selectorFluidReturn(), Optional.of(abs(INTAKE)), "the fluid return");
            helper.assertValueEqual(station.selectorCheck(0), Optional.of(SelectorRecipeCheck.Verdict.VALID),
                    "the Mixer makes the chocolate pattern");
            helper.assertValueEqual(station.selectorCheck(1), Optional.of(SelectorRecipeCheck.Verdict.VALID),
                    "and the alloy pattern");
        }

        private void sneakClick(ClickingPlayer player, BlockPos pos, Direction face) {
            BlockPos absolute = helper.absolutePos(pos);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolute).relative(face, 0.5), face, absolute,
                    false);
            player.setShiftKeyDown(true);
            try {
                player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(),
                        InteractionHand.MAIN_HAND, hit);
            } finally {
                player.setShiftKeyDown(false);
            }
        }

        private void assertTold(ClickingPlayer player, String key) {
            List<String> told = player.toldKeys();
            helper.assertTrue(!told.isEmpty() && told.get(told.size() - 1).equals(WareworksLang.key(key)),
                    "the player was told " + key + ", got " + told);
        }

        /** From now on every tick checks the filter rule of the class's switch test (and once right away). */
        void watchSwitches(UUID chocolateOrder) {
            watch = new SwitchWatch(this, chocolateOrder);
            watch.observe();
            helper.onEachTick(watch::observe);
        }

        WarehouseControllerBlockEntity controller() {
            return aisle.controller();
        }

        WarehouseProductionBlockEntity station() {
            return aisle.productionAt(STATION_A);
        }

        BlockPos abs(RackPosition rack) {
            return aisle.absoluteRackPos(rack);
        }

        FluidBayBlockEntity bay(RackPosition rack) {
            return CraneTankPlanGameTests.bayAt(helper, aisle, rack);
        }

        Fluid milk() {
            return PatternFluids.resolve(MILK_ID).orElseThrow();
        }

        FluidKey chocolate() {
            return FluidKey.of(PatternFluids.resolve(CHOCOLATE_ID).orElseThrow());
        }

        Item chocolateBucket() {
            return FluidResults.bucketOf(CHOCOLATE_ID).orElseThrow().getItem();
        }

        BasinBlockEntity basin() {
            if (helper.getBlockEntity(basinPos) instanceof BasinBlockEntity basin)
                return basin;
            helper.fail("no Basin", basinPos);
            throw new IllegalStateException("unreachable");
        }

        SelectorMachine machine() {
            Optional<SelectorMachine> machine = SelectorMachine.resolve(helper.getLevel(),
                    helper.absolutePos(basinPos));
            if (machine.isEmpty()) {
                helper.fail("the Basin is no selector machine", basinPos);
                throw new IllegalStateException("unreachable");
            }
            return machine.get();
        }

        /** The item the Basin's recipe filter names ({@link Items#AIR} for none). */
        Item basinFilter() {
            return machine().currentFilter().getItem();
        }

        /** Millibuckets of {@code fluid} in the Basin's output tanks. */
        int basinOutputMb(FluidKey fluid) {
            IFluidHandler output = basin().getTanks().getSecond().getCapability();
            int total = 0;
            for (int tank = 0; tank < output.getTanks(); tank++) {
                if (fluid.matches(output.getFluidInTank(tank)))
                    total += output.getFluidInTank(tank).getAmount();
            }
            return total;
        }

        int basinItems(ItemKey key) {
            int total = 0;
            for (IItemHandler handler : List.of(basin().getInputInventory(), basin().getOutputInventory())) {
                for (int slot = 0; slot < handler.getSlots(); slot++) {
                    if (key.matches(handler.getStackInSlot(slot)))
                        total += handler.getStackInSlot(slot).getCount();
                }
            }
            return total;
        }

        int stationCount(ItemKey key) {
            IItemHandler handler = aisle.handlerAt(aisle.rackPos(STATION_A));
            int total = 0;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (key.matches(handler.getStackInSlot(slot)))
                    total += handler.getStackInSlot(slot).getCount();
            }
            return total;
        }

        /** The station's tank through its top face, where a player's pump draws it. */
        IFluidHandler stationTank() {
            IFluidHandler top = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, abs(STATION_A),
                    Direction.UP);
            if (top == null) {
                helper.fail("the station has no tank on its top face");
                throw new IllegalStateException("unreachable");
            }
            return top;
        }

        /** The player's machine: every {@code keys} item out of the station's buffer into the Basin. */
        void carryIntoBasin(ItemKey... keys) {
            for (ItemKey key : keys) {
                int taken = extractAll(aisle.handlerAt(aisle.rackPos(STATION_A)), key);
                helper.assertTrue(taken > 0, "the station holds " + key);
                ItemStack rest = ItemHandlerHelper.insertItem(basin().getInputInventory(), key.toStack(taken), false);
                helper.assertTrue(rest.isEmpty(), "the Basin takes " + key);
            }
            basin().notifyChangeOfContents();
        }

        int extractAll(IItemHandler handler, ItemKey key) {
            int taken = 0;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (key.matches(handler.getStackInSlot(slot)))
                    taken += handler.extractItem(slot, Integer.MAX_VALUE, false).getCount();
            }
            return taken;
        }

        /** {@code mb} of chocolate from the test's own stock into the bound intake. */
        void fillIntake(int mb) {
            helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fill(chocolate(), mb, false), mb,
                    mb + " mB of chocolate into the intake");
        }

        ProductionOrder<ItemKey, RackPosition> order(UUID id) {
            Optional<ProductionOrder<ItemKey, RackPosition>> order = controller().productionOrder(id);
            if (order.isEmpty()) {
                helper.fail("order " + id + " is gone");
                throw new IllegalStateException("unreachable");
            }
            return order.get();
        }

        ProductionOrder<ItemKey, RackPosition> onlyFluidOrder() {
            return only(true);
        }

        ProductionOrder<ItemKey, RackPosition> onlyItemOrder() {
            return only(false);
        }

        private ProductionOrder<ItemKey, RackPosition> only(boolean fluid) {
            List<ProductionOrder<ItemKey, RackPosition>> found = controller().productionOrders().stream()
                    .filter(order -> order.makesFluid() == fluid).toList();
            if (found.size() != 1) {
                helper.fail("expected exactly one " + (fluid ? "fluid" : "item") + " order, found " + found);
                throw new IllegalStateException("unreachable");
            }
            return found.getFirst();
        }
    }

    /**
     * The filter rule of the switch test, checked on every tick: the Basin's filter is first set to the chocolate
     * bucket, and changes from it only to the alloy, only when at the end of the tick before the Basin was idle, its
     * tanks were empty and the chocolate order was complete. The test calls {@link #observe()} again right after it
     * changes the Basin, so "the tick before" is what the selector saw.
     */
    private static final class SwitchWatch {
        final BasinRig rig;
        final UUID chocolateOrder;
        Item filter = Items.AIR;
        boolean idle;
        boolean tanksEmpty;
        boolean complete;
        int switches;

        SwitchWatch(BasinRig rig, UUID chocolateOrder) {
            this.rig = rig;
            this.chocolateOrder = chocolateOrder;
        }

        void observe() {
            SelectorMachine machine = rig.machine();
            Item now = machine.currentFilter().getItem();
            if (now != filter) {
                if (filter == Items.AIR) {
                    if (now != rig.chocolateBucket())
                        rig.helper.fail("the Basin was first set to " + now + ", not to the chocolate bucket");
                } else if (filter == rig.chocolateBucket()) {
                    if (now != ALLOY.getItem())
                        rig.helper.fail("the filter went from chocolate to " + now);
                    if (!idle || !tanksEmpty || !complete)
                        rig.helper.fail("the filter left chocolate after a tick with idle=" + idle + ", tanks empty="
                                + tanksEmpty + ", chocolate order complete=" + complete);
                } else {
                    rig.helper.fail("the filter changed from " + filter + " to " + now);
                }
                switches++;
            }
            filter = now;
            idle = machine.idle();
            BasinBlockEntity basin = rig.basin();
            tanksEmpty = basin.getTanks().getFirst().isEmpty() && basin.getTanks().getSecond().isEmpty();
            complete = complete || rig.controller().productionOrder(chocolateOrder)
                    .map(order -> order.state() == ProductionOrderState.COMPLETE).orElse(false);
        }
    }

    private static <T extends BlockEntity> T loadCopy(GameTestHelper helper, T live, CompoundTag tag, Class<T> type) {
        BlockEntity loaded = BlockEntity.loadStatic(live.getBlockPos(), live.getBlockState(), tag,
                helper.getLevel().registryAccess());
        if (!type.isInstance(loaded)) {
            helper.fail("a saved " + type.getSimpleName() + " must load again as one");
            return live;
        }
        return type.cast(loaded);
    }
}
