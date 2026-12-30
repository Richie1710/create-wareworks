package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.wareworks.Wareworks;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity.ReturnInputBinding;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of Recipe Selector stations that make a fluid (issue #91, ADR-099): the station's <b>fluid return</b>, a
 * Fluid Intake bound with a sneak-click of the selector item like the item return input, its refusals and its
 * persistence.
 * <p>
 * Layout ({@code aisle_16x10x7}): the {@link AisleFixture} aisle at z = 3 with {@value #RAILS} rails and no motor;
 * station A at 0 right, its return input at 1 right, two Fluid Intakes at 2 and 3 right, station B at 4 right, and a
 * second Warehouse Input at 1 left (station B's return input, or a block that is no intake).
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class SelectorFluidGameTests {
    private static final int AISLE_Z = 3;
    private static final int RAILS = 5;
    private static final int TIMEOUT_TICKS = 400;
    private static final int SETTLE_TICKS = 10;

    private static final RackPosition STATION_A = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition RETURN_A = new RackPosition(1, 0, Side.RIGHT);
    private static final RackPosition INTAKE = new RackPosition(2, 0, Side.RIGHT);
    private static final RackPosition SECOND_INTAKE = new RackPosition(3, 0, Side.RIGHT);
    private static final RackPosition STATION_B = new RackPosition(4, 0, Side.RIGHT);
    private static final RackPosition RETURN_B = new RackPosition(1, 0, Side.LEFT);

    /** The station's machine tag (what a pre-#91 save lacks) and the controller's memory of its selector stations. */
    private static final String RECIPE_SELECTOR_TAG = WarehouseProductionBlockEntity.RECIPE_SELECTOR_TAG;
    private static final String STATION_FLUID_RETURN = "FluidReturnInput";
    private static final String SELECTOR_LAST_SEEN_TAG = "SelectorLastSeen";
    private static final String SEEN_FLUID_RETURN = "FluidReturn";

    private static final ItemKey MAGMA = ItemKey.of(Items.MAGMA_BLOCK);
    private static final ItemKey PLANK = ItemKey.of(Items.OAK_PLANKS);
    private static final String LAVA_ID = "minecraft:lava";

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
    private static ProductionOrder<ItemKey, RackPosition> fluidOrderInLine(RackPosition station, RackPosition intake) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 1, 1));
        return new ProductionOrder<ItemKey, RackPosition>(UUID.randomUUID(), station, null, 1000, lines,
                ProductionOrderState.DELIVERED, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), Optional.of(intake), 1, Optional.of(LAVA_ID));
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
            this.helper = helper;
            aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(false);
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
