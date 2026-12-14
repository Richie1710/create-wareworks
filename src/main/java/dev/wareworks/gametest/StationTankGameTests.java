package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.StationTank;
import dev.wareworks.content.station.StationTankSides;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.core.production.StationTankFaces.Face;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The production station's tank (issue #70, ADR-093): two compartments of 2000 mB, filled only by a crane's pour,
 * drained only through its sided capability by Create pipes and pumps. Which face drains which compartment is
 * {@code StationTankFaces}' rule (JUnit), and the world side of each face is checked here, because no JUnit of this
 * repository loads Minecraft classes.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class StationTankGameTests {
    private static final BlockPos STATION = new BlockPos(3, BASE_Y, 3);
    /** Ticks a test waits before reading {@link LogCapture}: log4j may deliver an event on another thread. */
    private static final int LOG_TICKS = 3;
    /** The creative motor's speed for the drain test: fast enough to move a bucket well inside the time limit. */
    private static final int FAST_RPM = 128;
    /** The speed for the two-fluid test: slow, so the back pump is still on the water while the test watches. */
    private static final int SLOW_RPM = 16;
    /** What the two-fluid test lets the back pump move before it is satisfied: well short of the 2000 mB of water. */
    private static final int WATCHED_MB = 500;

    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);

    private StationTankGameTests() {
    }

    // --- faces ------------------------------------------------------------------------------------------------------

    /**
     * Every world side at every horizontal facing, against a table written by hand: left and right are the observer's
     * standing in the aisle and looking at the station. Each placed station's capability answers through exactly that
     * face's stable view.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void sideMappingAtEveryFacing(GameTestHelper helper) {
        Map<Direction, Map<Direction, Face>> table = new EnumMap<>(Direction.class);
        table.put(Direction.NORTH, faces(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST));
        table.put(Direction.EAST, faces(Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH));
        table.put(Direction.SOUTH, faces(Direction.SOUTH, Direction.NORTH, Direction.WEST, Direction.EAST));
        table.put(Direction.WEST, faces(Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH));
        for (Map.Entry<Direction, Map<Direction, Face>> facing : table.entrySet()) {
            WarehouseProductionBlockEntity station = placeStation(helper, STATION, facing.getKey());
            for (Map.Entry<Direction, Face> expected : facing.getValue().entrySet()) {
                Direction side = expected.getKey();
                helper.assertValueEqual(StationTankSides.faceOf(side, facing.getKey()),
                        Optional.of(expected.getValue()), side + " of a station facing " + facing.getKey());
                IFluidHandler handler = handlerAt(helper, STATION, side);
                if (expected.getValue() == Face.AISLE)
                    helper.assertTrue(handler == null, "the aisle side " + side + " answers no handler");
                else
                    helper.assertTrue(handler != null && handler == station.tank().view(side, facing.getKey())
                                    && handler == handlerAt(helper, STATION, side),
                            "the " + side + " side of a station facing " + facing.getKey()
                                    + " answers the same view of its face every time");
            }
        }
        removeStation(helper, STATION);
        helper.succeed();
    }

    private static Map<Direction, Face> faces(Direction aisle, Direction back, Direction left, Direction right) {
        Map<Direction, Face> faces = new EnumMap<>(Direction.class);
        faces.put(aisle, Face.AISLE);
        faces.put(back, Face.BACK);
        faces.put(left, Face.LEFT);
        faces.put(right, Face.RIGHT);
        faces.put(Direction.UP, Face.TOP);
        faces.put(Direction.DOWN, Face.BOTTOM);
        return faces;
    }

    /** The aisle face answers nothing, every other face and a {@code null} query answer, at two facings. */
    @GameTest(template = EMPTY_7X5X7)
    public static void aisleFaceHasNoHandler(GameTestHelper helper) {
        for (Direction facing : List.of(Direction.NORTH, Direction.EAST)) {
            placeStation(helper, STATION, facing);
            helper.assertTrue(handlerAt(helper, STATION, facing) == null,
                    "a station facing " + facing + " answers no fluid handler at its aisle side");
            helper.assertTrue(handlerAt(helper, STATION, null) != null,
                    "but a null query, or no fluid census could see the tank");
            for (Direction side : Direction.values())
                if (side != facing)
                    helper.assertTrue(handlerAt(helper, STATION, side) != null,
                            "a station facing " + facing + " answers at " + side);
        }
        removeStation(helper, STATION);
        helper.succeed();
    }

    /** {@code fill} is 0 on every face and for a {@code null} query, empty or not: only a crane fills the tank. */
    @GameTest(template = EMPTY_7X5X7)
    public static void pipesCannotFillTheStation(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        for (int round = 0; round < 2; round++) {
            List<Direction> sides = new ArrayList<>(List.of(Direction.values()));
            sides.add(null);
            for (Direction side : sides) {
                if (side == Direction.NORTH)
                    continue;
                IFluidHandler view = handlerAt(helper, STATION, side);
                helper.assertValueEqual(view.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 0,
                        "a pipe at " + side + " fills nothing (round " + round + ")");
                helper.assertValueEqual(view.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.SIMULATE), 0,
                        "not even a simulation at " + side);
            }
            // The second round with water already bound: a pipe cannot top it up either.
            if (round == 0)
                station.pourIntoTank(WATER, 1000, false);
        }
        helper.assertValueEqual(station.residue(WATER), 1000L, "only the pour is in the tank");
        helper.assertTrue(station.tank().compartment(1).isEmpty(), "and nothing in the second compartment");
        removeStation(helper, STATION);
        helper.succeed();
    }

    // --- pours and room ---------------------------------------------------------------------------------------------

    @GameTest(template = EMPTY_7X5X7)
    public static void pourFillsTheMatchingCompartment(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        helper.assertValueEqual(station.pourIntoTank(WATER, 1500, true), 1500, "a simulated pour");
        helper.assertTrue(station.tank().isEmpty(), "changes nothing");
        helper.assertValueEqual(station.pourIntoTank(WATER, 1500, false), 1500, "the first pour fits");
        helper.assertValueEqual(station.pourIntoTank(WATER, 1000, false), 500, "the second is 500 short");
        assertCompartment(helper, station, 0, Fluids.WATER, StationTank.CAPACITY);
        helper.assertTrue(station.tank().compartment(1).isEmpty(), "the water stays in its own compartment");
        helper.assertValueEqual(station.tankRoomFor(WATER, Set.of()), 0L, "no room left for water");
        helper.assertValueEqual(station.pourIntoTank(LAVA, 1000, false), 1000, "lava fits the empty compartment");
        assertCompartment(helper, station, 1, Fluids.LAVA, 1000);
        helper.assertValueEqual(station.tankRoomFor(LAVA, Set.of()), 1000L, "and has 1000 mB of room left");
        removeStation(helper, STATION);
        helper.succeed();
    }

    @GameTest(template = EMPTY_7X5X7)
    public static void boundStationRefusesAThirdFluid(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        FluidKey honey = honey();
        station.pourIntoTank(WATER, 250, false);
        station.pourIntoTank(LAVA, 250, false);
        helper.assertValueEqual(station.tankRoomFor(honey, Set.of()), -1L, "no compartment is left for honey");
        helper.assertValueEqual(station.pourIntoTank(honey, 1000, false), 0, "and a pour of it takes nothing");
        helper.assertValueEqual(station.tankRoomFor(WATER, Set.of()), 1750L, "water still has its room");
        removeStation(helper, STATION);
        helper.succeed();
    }

    @GameTest(template = EMPTY_7X5X7)
    public static void inboundFluidClaimsAnEmptyCompartment(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        FluidKey honey = honey();
        station.pourIntoTank(WATER, 500, false);
        helper.assertValueEqual(station.tankRoomFor(honey, Set.of(LAVA)), -1L,
                "lava on its way has claimed the empty compartment, so honey has none");
        helper.assertValueEqual(station.tankRoomFor(LAVA, Set.of(honey)), -1L, "and the other way round");
        helper.assertValueEqual(station.tankRoomFor(LAVA, Set.of()), (long) StationTank.CAPACITY,
                "with nothing else inbound lava has a whole compartment");
        helper.assertValueEqual(station.tankRoomFor(LAVA, Set.of(LAVA)), (long) StationTank.CAPACITY,
                "a fluid never claims a compartment against itself");
        helper.assertValueEqual(station.tankRoomFor(LAVA, Set.of(WATER)), (long) StationTank.CAPACITY,
                "and a bound fluid claims nothing more");
        removeStation(helper, STATION);
        helper.succeed();
    }

    // --- draining through Create ------------------------------------------------------------------------------------

    /**
     * What a face view and the {@code null} view show is a copy: a caller that changes the stack it was given changes
     * nothing in the compartment.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void handlersShowACopyOfTheFluid(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        station.pourIntoTank(WATER, 1000, false);
        for (Direction side : new Direction[] { null, Direction.UP, Direction.SOUTH }) {
            FluidStack shown = handlerAt(helper, STATION, side).getFluidInTank(0);
            helper.assertTrue(shown.is(Fluids.WATER) && shown.getAmount() == 1000,
                    "the view of " + side + " shows the water: " + shown.getAmount());
            shown.setAmount(1);
            assertCompartment(helper, station, 0, Fluids.WATER, 1000);
        }
        removeStation(helper, STATION);
        helper.succeed();
    }

    /**
     * A real Create Mechanical Pump at the back, a pipe and a Create Fluid Tank: the pump drains the station's bucket
     * of water through the back face into the tank. Both fluid censuses hold the same 1000 mB.
     */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 200)
    public static void pumpDrainsTheStationTank(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        station.pourIntoTank(WATER, 1000, false);
        Map<FluidKey, Long> before = FluidCensus.of(WATER, 1000);
        FluidCensus.assertEquals(helper, before, "the poured bucket");
        BlockPos tank = placePumpLine(helper, Direction.NORTH, FAST_RPM);
        helper.succeedWhen(() -> {
            helper.assertTrue(station.tank().isEmpty(), "the station is not empty yet");
            FluidStack inTank = createdTankContents(helper, tank);
            helper.assertTrue(inTank.is(Fluids.WATER) && inTank.getAmount() == 1000,
                    "the Create tank holds 1000 mB of water: " + inTank.getAmount());
            FluidCensus.assertEquals(helper, before, "after the pump");
        });
    }

    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 400)
    public static void twoFluidsLeaveByTheirOwnFaces(GameTestHelper helper) {
        twoFluids(helper, Direction.NORTH);
    }

    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 400)
    public static void twoFluidsLeaveByTheirOwnFacesFacingEast(GameTestHelper helper) {
        twoFluids(helper, Direction.EAST);
    }

    /**
     * Water in the first compartment, lava in the second: the back and the bottom give only water, the left, the right
     * and the top only lava; then a running pump on the back moves water and never a drop of lava.
     */
    private static void twoFluids(GameTestHelper helper, Direction facing) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, facing);
        station.pourIntoTank(WATER, StationTank.CAPACITY, false);
        station.pourIntoTank(LAVA, StationTank.CAPACITY, false);
        for (Direction side : Direction.values()) {
            if (side == facing)
                continue;
            Face face = StationTankSides.faceOf(side, facing).orElseThrow();
            boolean water = face == Face.BACK || face == Face.BOTTOM;
            IFluidHandler view = handlerAt(helper, STATION, side);
            FluidStack drained = view.drain(1000, FluidAction.SIMULATE);
            helper.assertTrue(drained.is(water ? Fluids.WATER : Fluids.LAVA) && drained.getAmount() == 1000,
                    face + " (" + side + ") of a station facing " + facing + " drains " + (water ? "water" : "lava"));
            FluidStack other = new FluidStack(water ? Fluids.LAVA : Fluids.WATER, 1000);
            helper.assertTrue(view.drain(other, FluidAction.SIMULATE).isEmpty(),
                    face + " (" + side + ") never gives the other fluid");
            helper.assertValueEqual(view.getTanks(), 1, "a face shows one compartment");
        }
        BlockPos tank = placePumpLine(helper, facing, SLOW_RPM);
        helper.onEachTick(() -> {
            if (station.residue(LAVA) != StationTank.CAPACITY)
                helper.fail("the back pump moved lava: " + station.residue(LAVA) + " mB left");
            IFluidHandler created = handlerAt(helper, tank, null);
            if (created != null && created.getFluidInTank(0).is(Fluids.LAVA))
                helper.fail("lava reached the Create tank");
        });
        helper.succeedWhen(() -> {
            FluidStack inTank = createdTankContents(helper, tank);
            helper.assertTrue(inTank.is(Fluids.WATER) && inTank.getAmount() >= WATCHED_MB,
                    "the back pump has moved " + WATCHED_MB + " mB of water: " + inTank.getAmount());
            helper.assertTrue(station.residue(WATER) > 0, "water is still bound while the test watches");
        });
    }

    // --- persistence and loss ---------------------------------------------------------------------------------------

    @GameTest(template = EMPTY_7X5X7)
    public static void tankSurvivesSaveAndLoad(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        helper.assertFalse(station.saveWithFullMetadata(registries)
                .contains(WarehouseProductionBlockEntity.STATION_TANK_TAG), "an empty tank writes nothing");
        station.pourIntoTank(WATER, 1500, false);
        station.pourIntoTank(LAVA, 700, false);
        CompoundTag saved = station.saveWithFullMetadata(registries);
        WarehouseProductionBlockEntity loaded = fresh(helper);
        loaded.loadWithComponents(saved, registries);
        for (int i = 0; i < StationTank.COMPARTMENTS; i++)
            helper.assertTrue(FluidStack.matches(loaded.tank().compartment(i), station.tank().compartment(i)),
                    "compartment " + i + " loads as saved: " + loaded.tank().compartment(i).getAmount());

        // An amount beyond the compartment is clamped.
        CompoundTag tooMuch = saved.copy();
        compartmentTag(tooMuch, 0).putInt("Amount", 9999);
        loaded.loadWithComponents(tooMuch, registries);
        assertCompartment(helper, loaded, 0, Fluids.WATER, StationTank.CAPACITY);

        // A full save without the key empties the tank.
        CompoundTag empty = saved.copy();
        empty.remove(WarehouseProductionBlockEntity.STATION_TANK_TAG);
        loaded.loadWithComponents(empty, registries);
        helper.assertTrue(loaded.tank().isEmpty(), "a save without a tank empties it");

        // A fluid this game does not know loads empty, with one warning naming it.
        CompoundTag unknown = saved.copy();
        compartmentTag(unknown, 0).getCompound("Fluid").putString("id", "wareworks:no_such_fluid");
        // The capture is closed before any assertion, so a failing one never leaves its appender on the root logger.
        LogCapture log = LogCapture.ofWarnings();
        try {
            loaded.loadWithComponents(unknown, registries);
        } catch (RuntimeException | Error thrown) {
            log.closeAndTake();
            throw thrown;
        }
        helper.runAfterDelay(LOG_TICKS, () -> {
            List<String> recorded = log.closeAndTake();
            helper.assertTrue(loaded.tank().compartment(0).isEmpty(), "the unknown fluid's compartment loads empty");
            assertCompartment(helper, loaded, 1, Fluids.LAVA, 700);
            long naming = recorded.stream().filter(line -> line.contains("wareworks:no_such_fluid")).count();
            helper.assertValueEqual(naming, 1L, "warning lines naming the unknown fluid: " + recorded);
            removeStation(helper, STATION);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_7X5X7)
    public static void breakingLosesTheFluidWithALogLine(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        station.pourIntoTank(WATER, 1500, false);
        station.pourIntoTank(LAVA, 700, false);
        Map<FluidKey, Long> expected = FluidCensus.of(WATER, 1500, LAVA, 700);
        FluidCensus.assertEquals(helper, expected, "before the break");
        ServerLevel level = helper.getLevel();
        // The capture is closed before any assertion, so a failing one never leaves its appender on the root logger.
        LogCapture log = LogCapture.ofInfo();
        boolean broken;
        try {
            broken = level.destroyBlock(helper.absolutePos(STATION), true);
        } catch (RuntimeException | Error thrown) {
            log.closeAndTake();
            throw thrown;
        }
        helper.runAfterDelay(LOG_TICKS, () -> {
            List<String> recorded = log.closeAndTake();
            helper.assertTrue(broken, "the station is broken");
            helper.assertTrue(LogCapture.firstContaining(recorded, "minecraft:water", "1500") != null,
                    "a log line names the water and its millibuckets: " + recorded);
            helper.assertTrue(LogCapture.firstContaining(recorded, "minecraft:lava", "700") != null,
                    "and one the lava: " + recorded);
            FluidCensus.change(expected, WATER, -1500);
            FluidCensus.change(expected, LAVA, -700);
            FluidCensus.assertEquals(helper, expected, "after the break, by exactly what the tank held");
            helper.succeed();
        });
    }

    // --- goggles ----------------------------------------------------------------------------------------------------

    @GameTest(template = EMPTY_7X5X7)
    public static void gogglesShowBothCompartments(GameTestHelper helper) {
        WarehouseProductionBlockEntity station = placeStation(helper, STATION, Direction.NORTH);
        helper.assertTrue(station.tankGoggleRows().isEmpty(),
                "a station without fluid patterns and with an empty tank says nothing about a tank");
        station.pourIntoTank(WATER, 1500, false);
        station.pourIntoTank(LAVA, 700, false);
        List<LangBuilder> rows = station.tankGoggleRows();
        helper.assertValueEqual(rows.size(), 4, "two compartments, each with its leftover row");
        assertTankRow(helper, rows.get(0), 1, "Water", 1500, WareworksLang.GOGGLES_STATION_TANK_FACES_BACK_BOTTOM);
        assertKey(helper, rows.get(1), WareworksLang.GOGGLES_STATION_TANK_LEFTOVER);
        assertTankRow(helper, rows.get(2), 2, "Lava", 700, WareworksLang.GOGGLES_STATION_TANK_FACES_SIDES_TOP);
        assertKey(helper, rows.get(3), WareworksLang.GOGGLES_STATION_TANK_LEFTOVER);

        // The lava pumped out through a side: the water is then pumped out everywhere but the aisle.
        handlerAt(helper, STATION, Direction.UP).drain(700, FluidAction.EXECUTE);
        rows = station.tankGoggleRows();
        helper.assertValueEqual(rows.size(), 3, "a filled and an empty compartment");
        assertTankRow(helper, rows.get(0), 1, "Water", 1500, WareworksLang.GOGGLES_STATION_TANK_FACES_ALL);
        assertKey(helper, rows.get(2), WareworksLang.GOGGLES_STATION_TANK_EMPTY);
        helper.assertValueEqual(argumentText(translatable(helper, rows.get(2)).getArgs()[0]), "2",
                "the empty row names its compartment");
        removeStation(helper, STATION);
        helper.succeed();
    }

    private static void assertTankRow(GameTestHelper helper, LangBuilder row, int compartment, String fluid, int mb,
                                      String facesKey) {
        assertKey(helper, row, WareworksLang.GOGGLES_STATION_TANK);
        Object[] args = translatable(helper, row).getArgs();
        helper.assertValueEqual(args.length, 5, "a tank row's argument count");
        helper.assertValueEqual(argumentText(args[0]), String.valueOf(compartment), "the compartment number");
        helper.assertValueEqual(argumentText(args[1]), fluid, "the fluid");
        helper.assertValueEqual(argumentText(args[2]), WareworksLang.number(mb).component().getString(),
                "the millibuckets");
        helper.assertValueEqual(argumentText(args[3]),
                WareworksLang.number(StationTank.CAPACITY).component().getString(), "the capacity");
        helper.assertTrue(args[4] instanceof Component faces
                        && faces.getContents() instanceof TranslatableContents named
                        && named.getKey().equals(WareworksLang.key(facesKey)),
                "the faces of compartment " + compartment + " are " + facesKey + ": " + args[4]);
    }

    private static void assertKey(GameTestHelper helper, LangBuilder row, String relativeKey) {
        helper.assertValueEqual(translatable(helper, row).getKey(), WareworksLang.key(relativeKey), "a goggle row");
    }

    private static TranslatableContents translatable(GameTestHelper helper, LangBuilder row) {
        Component component = row.component();
        if (!(component.getContents() instanceof TranslatableContents translatable))
            throw new AssertionError("not a translatable row: " + component.getString());
        return translatable;
    }

    private static String argumentText(Object argument) {
        return argument instanceof Component component ? component.getString() : String.valueOf(argument);
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    private static WarehouseProductionBlockEntity placeStation(GameTestHelper helper, BlockPos pos, Direction facing) {
        removeStation(helper, pos);
        helper.setBlock(pos, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, facing));
        WarehouseProductionBlockEntity be = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION.getNullable(
                helper.getLevel(), helper.absolutePos(pos));
        if (be == null)
            throw new AssertionError("no production station at " + pos);
        return be;
    }

    private static void removeStation(GameTestHelper helper, BlockPos pos) {
        Clearable.tryClear(helper.getLevel().getBlockEntity(helper.absolutePos(pos)));
        helper.setBlock(pos, Blocks.AIR);
    }

    private static WarehouseProductionBlockEntity fresh(GameTestHelper helper) {
        return new WarehouseProductionBlockEntity(WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION.get(),
                helper.absolutePos(STATION), helper.getBlockState(STATION));
    }

    private static IFluidHandler handlerAt(GameTestHelper helper, BlockPos pos, Direction side) {
        return helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(pos), side);
    }

    /** What the Create Fluid Tank holds (empty while it has not formed its handler yet). */
    private static FluidStack createdTankContents(GameTestHelper helper, BlockPos tank) {
        IFluidHandler handler = handlerAt(helper, tank, null);
        return handler == null ? FluidStack.EMPTY : handler.getFluidInTank(0);
    }

    private static CompoundTag compartmentTag(CompoundTag save, int entry) {
        ListTag list = save.getCompound(WarehouseProductionBlockEntity.STATION_TANK_TAG).getList("Compartments",
                Tag.TAG_COMPOUND);
        return list.getCompound(entry);
    }

    private static void assertCompartment(GameTestHelper helper, WarehouseProductionBlockEntity station, int index,
                                          net.minecraft.world.level.material.Fluid fluid, int mb) {
        FluidStack held = station.tank().compartment(index);
        helper.assertTrue(held.is(fluid) && held.getAmount() == mb,
                "compartment " + index + " holds " + mb + " mB of " + fluid + ": " + held.getAmount());
    }

    private static FluidKey honey() {
        return FluidKey.of(AllFluids.HONEY.get().getSource());
    }

    /**
     * A Create Mechanical Pump on the station's back face pushing away from it, a pipe with exactly its two
     * connections and a Create Fluid Tank after it; a cogwheel beside the pump turned by a creative motor at
     * {@code rpm}, placed last so the pump starts with everything in place.
     *
     * @return the Create tank's position
     */
    private static BlockPos placePumpLine(GameTestHelper helper, Direction facing, int rpm) {
        Direction away = facing.getOpposite();
        BlockPos pump = STATION.relative(away);
        BlockPos pipe = pump.relative(away);
        BlockPos tank = pipe.relative(away);
        BlockPos cog = pump.relative(facing.getClockWise());
        BlockPos motor = cog.relative(away);
        helper.setBlock(tank, AllBlocks.FLUID_TANK.getDefaultState());
        BlockState pipeState = AllBlocks.FLUID_PIPE.getDefaultState();
        for (Direction side : Direction.values())
            pipeState = pipeState.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), side.getAxis() == away.getAxis());
        helper.getLevel().setBlock(helper.absolutePos(pipe), pipeState,
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.setBlock(pump, AllBlocks.MECHANICAL_PUMP.getDefaultState().setValue(BlockStateProperties.FACING, away));
        helper.setBlock(cog, AllBlocks.COGWHEEL.getDefaultState().setValue(CogWheelBlock.AXIS, away.getAxis()));
        helper.setBlock(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, facing));
        if (helper.getLevel().getBlockEntity(helper.absolutePos(motor)) instanceof CreativeMotorBlockEntity be)
            be.generatedSpeed.setValue(rpm);
        return tank;
    }
}
