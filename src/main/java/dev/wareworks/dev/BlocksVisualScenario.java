package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.function.BiConsumer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.tterrag.registrate.util.entry.BlockEntry;

import dev.wareworks.Wareworks;
import dev.wareworks.client.render.FluidBayRenderer;
import dev.wareworks.client.render.RackBayRenderer;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.crane.CraneDoorBlock;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.listdesk.ListDeskBlock;
import dev.wareworks.content.requester.SchematicannonRequesterBlock;
import dev.wareworks.content.requester.SchematicannonRequesterBlockEntity;
import dev.wareworks.content.selector.RecipeSelectorBlock;
import dev.wareworks.content.station.WarehouseCrafterFeederBlock;
import dev.wareworks.content.station.WarehouseHomePointBlock;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseOptimizerBlock;
import dev.wareworks.content.station.WarehouseOutputBlock;
import dev.wareworks.content.station.WarehouseOutputBlockEntity;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseStockKeeperBlock;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.storage.BayColumn;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.content.storage.RackBayBlock;
import dev.wareworks.content.storage.RackBayBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.port.PortSettings;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksCreativeTabs;
import dev.wareworks.registry.WareworksItems;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Scenario "blocks": close-ups of every static Wareworks block model and the item icons (M4, visual
 * polish).
 * <p>
 * A row of exhibits along +X, {@value #SPACING} blocks apart, each turned so that the side a player stands at faces the
 * front camera (+Z): the dock with its parked crane (aisle side), a straight run of rails and the corner, tee, cross
 * and closed shapes a rail draws itself as (M21, ADR-033), the controller (display),
 * the interface (framed aisle plate; brass port at the back), input and output (aisle openings; intake on top, pull port at
 * the back), since M11 the copper-bodied production station (aisle opening) and, since M20, the same station with its
 * <b>stopped</b> lamp burning, since issue #34 the Crafter Feeder in all six facings, each with the shaft axis a
 * placement gives it, since ADR-085 the Recipe Selector and the Ender Recipe Selector (each facing north, and every
 * facing of both models checked against the block's shape on the client), and since issue #45 the Schematicannon
 * Requester in all six facings with a Warehouse Remote standing in its cradle, and since issue #77 the Fluid Intake and
 * the Fluid Output after the ports (aisle openings to the front). The warehouse terminal is the one
 * exhibit whose front is <b>not</b> its aisle side: since ADR-022 a player stands at its screen and the crane loads it
 * through the opposite face, so the front camera sees the screen and the back camera sees the arm port.
 * <p>
 * Since M28 the three <b>rack bays</b> are exhibits too, one per material and each at a different fill level, because
 * the two things only a human can judge about them are whether the material reads from across the room and whether the
 * load on the pallet reads as a fill level at all. A fourth exhibit is a three by three <b>wall</b> of wooden bays
 * at every step from empty to full, with its own camera far enough back to hold all nine: a single bay says nothing
 * about the question the block exists for, which is whether a wall of them reads as racking.
 * <p>
 * Since M29 a <b>rack yard</b> stands well past the right end of the row, far enough out that none of the row's own
 * shots can see it: a lone bay, the same three by three wall, a long run, a wall of mixed tiers and two runs meeting
 * at a corner. It exists for the one question M29 asks — whether bays <b>join</b> into a rack wall — and it answers
 * it twice: the shots are judged by eye, and the yard also asserts the derived join flags of every bay it builds, so
 * a wall that looks right for the wrong reason still fails the run.
 * <p>
 * Shots per pass: the row from above and from far away (distant z-fighting shows there), a front and a back
 * close-up of every exhibit, a front view of every rack yard exhibit plus a look along the long run at the height the
 * crane's arm works at, two <b>player-eye</b> views of the terminal (M10 look pass: the screen side and the aisle side
 * as a standing player sees them, which the slightly raised close-ups above flatten), and a chest screen with every
 * Wareworks item in creative tab order (item icons). Before the screen the client rebuilds the creative tabs and checks
 * that the Wareworks tab lists the items in building order with the stacker crane as icon.
 */
public final class BlocksVisualScenario implements VisualScenario {
    public static final String NAME = "blocks";

    /** Blocks between two exhibits along X. */
    private static final int SPACING = 3;
    private static final int CLEAR_MARGIN = 3;
    private static final int CLEAR_HEIGHT = 8;
    private static final int SCENE_READY_TIMEOUT_TICKS = 200;
    private static final int SCREEN_TIMEOUT_TICKS = 100;
    /** Ticks with the screen open before the shot, so item icons and the background have rendered. */
    private static final int SCREEN_SETTLE_TICKS = 10;
    /**
     * A four-row chest: since the List Desk (issue #59) the twenty-eight items no longer fit three rows; since the two
     * fluid stations (issue #77) it holds thirty-two, since the Fluid Filling Station (ADR-095) thirty-three.
     */
    private static final int CHEST_SLOTS = 36;
    /** Rows of {@link #CHEST_SLOTS}. */
    private static final int CHEST_ROWS = 4;
    /**
     * First slot the items start at: the chest's first, since the List Desk (issue #59) made them twenty-eight, one
     * more than three rows hold. The crane door's sill and part (issue #64) had made twenty-seven fill a three-row chest
     * exactly (ADR-085's two Recipe Selectors made them twenty-five, ADR-083's three upgrade kits twenty-three, issue
     * #45 twenty, issue #46 nineteen; the middle row's first slot was first while eighteen fitted after it).
     */
    private static final int FIRST_ITEM_SLOT = 0;
    /** Door parts on the crane door exhibit's sill, so its closed curtains show over four blocks (issue #64). */
    private static final int DOOR_EXHIBIT_PARTS = 3;

    /** Close-up cameras relative to an exhibit's block centre: to the side, above and in front of or behind it. */
    private static final double CLOSE_SIDE = 1.4;
    private static final double CLOSE_HEIGHT = 1.8;
    private static final double FRONT_DISTANCE = 2.3;
    private static final double BACK_DISTANCE = 2.1;
    private static final double LOOK_HEIGHT = 0.45;
    private static final double BLOCK_CENTER = 0.5;
    /**
     * Overview cameras: above the row in front of it, and far away.
     * <p>
     * The distance is what the widest exhibit row needs, not a round number: with the terminal as the seventh exhibit
     * (M6) the row spanned {@code 6 · }{@value #SPACING}{@code  + 1} blocks, and from 8 blocks away the dock's mast ran
     * out of the frame at the left edge — which is what the committed {@code docs/screenshots/blocks.png} showed until
     * M8. Since M17 the accepting warehouse port is the <b>tenth</b> exhibit and the row spans
     * {@code 9 · }{@value #SPACING}{@code  + 1} blocks, and the row distance grew with it, because at 10 blocks the
     * dock's mast ran out of the frame again, exactly as it did before M8. Since M20 the stopped production station is
     * the twelfth exhibit and the row spans {@code 11 · }{@value #SPACING}{@code  + 1} blocks, which is what these
     * distances were sized for.
     * <p>
     * <b>They no longer frame the whole row</b>, and deliberately so: M21 gave the rail its four junction shapes and a
     * closed one, and M21's home point two lamp states, so the row is now <b>nineteen</b> exhibits and
     * {@code 18 · }{@value #SPACING}{@code  + 1} blocks wide. Pulling the overview cameras back far enough for that
     * would make every block in {@code blocks-row} too small to judge, which is the one thing those two shots exist
     * for; the per-exhibit close-ups are what carries the check now. The overviews stay as the two shots that show
     * z-fighting and the row's left end.
     */
    private static final double ROW_HEIGHT = 5.5;
    private static final double ROW_DISTANCE = 15.0;
    private static final double FAR_HEIGHT = 10.0;
    private static final double FAR_DISTANCE = 26.0;

    /**
     * Player-eye views of the warehouse terminal (M10 look pass). The close-ups above stand 1.8 blocks up and look down
     * at the block, which is exactly the angle that hides whether a screen reads as a screen; these two stand on the
     * ground at vanilla eye height and look almost straight at the face a player would be reading.
     */
    private static final String TERMINAL_LABEL = "terminal";
    private static final double EYE_HEIGHT = 1.62;
    private static final double EYE_DISTANCE = 2.0;
    /** Looked at slightly above the block centre, so the screen rather than the floor sits in the middle of the frame. */
    private static final double EYE_LOOK_HEIGHT = 0.62;

    /** Rank of the accepting port exhibit: an overflow of strength 0, i.e. the weakest one a board can name (M17). */
    private static final int ACCEPT_EXHIBIT_RANK = -1;

    /**
     * The rack wall exhibit (M28): three bays wide and three high, so the uprights and shelves of neighbouring bays
     * meet and a player can see whether that reads as racking rather than as a row of boxes.
     */
    private static final String WALL_LABEL = "bay_wall";
    private static final int WALL_WIDTH = 3;
    private static final int WALL_HEIGHT = 3;
    /** Camera for the wall: far enough back and high enough to hold all nine bays, which the close-ups cannot. */
    private static final double WALL_DISTANCE = 6.0;
    private static final double WALL_HEIGHT_EYE = 2.0;
    private static final double WALL_LOOK_HEIGHT = 1.2;

    /**
     * The rack yard (M29 step 12): the exhibits that only make sense wider than one block, standing
     * {@value #YARD_GAP} blocks past the right end of the row so that neither overview shot reaches them.
     */
    private static final int YARD_GAP = 16;
    /** Blocks of air between two yard exhibits, so one wall's uprights never touch the next one's. */
    private static final int YARD_SPACING = 4;
    /** Yard cameras: player eye height, and far enough back that the exhibit's own width fits the frame. */
    private static final double YARD_MARGIN = 2.6;
    private static final double YARD_LOOK_HEIGHT = 1.4;
    /**
     * The filter exhibit (issue #49): an empty bay with a filter has to show the filter where the stock would stand,
     * a filled bay its stock, an empty bay without a filter nothing. Checked on the client against what
     * {@code RackBayRenderer#displayedItem} decides, not only shot. Right of the rack bays stand the fluid bays (issue
     * #61), asked the same through {@code FluidBayRenderer}, with the fluid in place of the stored item.
     */
    private static final String BAY_FILTERS_LABEL = "bay_filters";
    private static final int BAY_FILTER_COLUMNS = 4;
    private static final int BAY_FILTER_ITEM_COLUMN = 0;
    private static final int BAY_FILTER_FILLED_COLUMN = 1;
    private static final int BAY_FILTER_NONE_COLUMN = 2;
    private static final int BAY_FILTER_CREATE_COLUMN = 3;
    /** Fill step of the filled column: half full, so the cartons and the item in front of them both show. */
    private static final int BAY_FILTER_FILL_STEP = 2;
    /** Rows bottom to top; brass under andesite under wood is the one order the column rule allows. */
    private static final List<BlockEntry<RackBayBlock>> BAY_FILTER_ROWS = List.of(WareworksBlocks.RACK_BAY_BRASS,
            WareworksBlocks.RACK_BAY_ANDESITE, WareworksBlocks.RACK_BAY_WOOD);
    /** The plain item filter of each row's first column: a block item, then two flat items. */
    private static final List<Item> BAY_FILTER_ITEMS = List.of(Items.OAK_LOG, Items.IRON_INGOT, Items.REDSTONE);
    /** The tank columns of the filter exhibit, counted from the first one right of the rack bays (issue #61). */
    private static final int TANK_FILTER_COLUMNS = 4;
    private static final int TANK_FILTER_BUCKET_COLUMN = 0;
    private static final int TANK_FILTER_FILLED_COLUMN = 1;
    private static final int TANK_FILTER_NONE_COLUMN = 2;
    private static final int TANK_FILTER_LIST_COLUMN = 3;
    /** Rows bottom to top; brass under copper is the one order the column rule allows. */
    private static final List<BlockEntry<FluidBayBlock>> TANK_FILTER_ROWS =
            List.of(WareworksBlocks.FLUID_BAY_BRASS, WareworksBlocks.FLUID_BAY_COPPER);
    private static final double TANK_FILTER_SHARE = 0.5;
    private static final int BAY_FILTER_WIDTH = BAY_FILTER_COLUMNS + TANK_FILTER_COLUMNS;
    /**
     * The front camera of the filter exhibit. Its own distance, because the yard's width rule would stand it past the
     * {@code filterItemRenderDistance} the filter items are cut off at.
     */
    private static final double BAY_FILTER_FRONT_DISTANCE = 5.6;
    /** The close camera of the filter exhibit: near enough that the items read, far enough for all twenty bays. */
    private static final double BAY_FILTER_CLOSE_DISTANCE = 4.2;
    private static final double BAY_FILTER_CLOSE_HEIGHT = 1.5;
    /** Ticks the client gets for the filters' update packets before the display check fails. */
    private static final int BAY_FILTER_SYNC_TIMEOUT_TICKS = 100;
    /**
     * Client ticks the close camera is held after the filter exhibit's draw records are cleared, so several frames are
     * rendered there before {@link #checkBayFilters} reads what each bay really drew.
     */
    private static final int BAY_FILTER_DRAW_WAIT_TICKS = 5;
    /**
     * When ({@code Util#getNanos}) the filter exhibit's draw records were last cleared; client thread only. A bay's
     * draw counts for the check only if it happened after this.
     */
    private static long bayFilterDrawsSince = Long.MIN_VALUE;
    /** The long run seen from inside the aisle at the height the crane's arm reaches through a bay. */
    private static final String RUN_LABEL = "bay_run";
    private static final double AISLE_EYE_OFFSET = 1.6;
    private static final double AISLE_ALONG_OFFSET = 2.2;
    private static final double ARM_HEIGHT = 1.65;
    /** The corner seen from the inside of the L, where a player would stand. */
    private static final String CORNER_LABEL = "bay_corner";
    /**
     * The fluid bays (M30 step 5, issue #21). A tank's level <b>is</b> its readout, so the yard carries two exhibits
     * no single-block close-up can answer: a row through every level from empty to full, and a run that mixes tanks
     * into a rack wall, where the seam post between a tank and a rack is half of each.
     */
    private static final String TANK_LEVELS_LABEL = "tank_levels";
    private static final String TANK_RUN_LABEL = "tank_run";
    /** The shares the level row is filled to, left to right: empty, a drop, and then quarters up to the brim. */
    private static final double[] TANK_LEVEL_SHARES = {0.0, -1.0, 0.25, 0.5, 0.75, 1.0};
    /** What a share of {@code -1} means: one millibucket, the smallest amount a bay can hold at all. */
    private static final int TANK_DROP_MILLIBUCKETS = 1;
    /** Two fluids a player tells apart without reading anything: one glows, one does not. */
    private static final Fluid TANK_FIRST_FLUID = Fluids.LAVA;
    private static final Fluid TANK_SECOND_FLUID = Fluids.WATER;
    /** How the mixed run alternates: a rack bay wherever this is false, a tank wherever it is true. */
    private static final boolean[] TANK_RUN_PATTERN = {false, true, true, false, true, false, false};
    private static final int TANK_RUN_HEIGHT = 2;
    /**
     * A camera one block past Create's default {@code filterItemRenderDistance}, where every tank of the level row
     * must <b>still</b> be drawn: the fluid is the whole of a bay's readout, so this renderer deliberately keeps the
     * vanilla view distance where the rack bay's and the interface's are cut to ten blocks, and that is measured here
     * rather than claimed ({@code client.render.FluidBayRenderer}, ADR-053).
     */
    private static final double TANK_FAR_DISTANCE = 11.0;
    /** Vanilla's own bound ({@code BlockEntityRenderer#getViewDistance}), which this renderer must not fall below. */
    private static final int VANILLA_VIEW_DISTANCE = 64;
    private static final double TANK_FAR_EYE_HEIGHT = 3.0;
    private static final double CORNER_EYE = 6.0;
    private static final double CORNER_SIDE = 2.5;

    /** One exhibit: its label and how it is placed at its position (server thread). */
    private record Exhibit(String label, BiConsumer<ServerLevel, BlockPos> placer) {
    }

    /**
     * One rack yard exhibit: its label, how many blocks of the yard's X axis it takes and how it is built from its
     * left-hand bottom corner.
     */
    private record YardExhibit(String label, int width, BiConsumer<ServerLevel, BlockPos> placer) {
    }

    private static final List<YardExhibit> YARD = List.of(
            // A bay on its own: both uprights whole, which is the frame every other exhibit is measured against.
            new YardExhibit("bay_alone", 1, (level, pos) -> run(level, pos, WareworksBlocks.RACK_BAY_WOOD, 1, 1,
                    Direction.NORTH, 2)),
            // The three by three wall the issue was written about, so the M28 shot and this one are the same picture.
            new YardExhibit("bay_square", 3, (level, pos) -> run(level, pos, WareworksBlocks.RACK_BAY_WOOD, 3, 3,
                    Direction.NORTH, -1)),
            // A long run, which is where an upright that is drawn twice or not at all shows up at once.
            new YardExhibit(RUN_LABEL, 7, (level, pos) -> run(level, pos, WareworksBlocks.RACK_BAY_WOOD, 7, 2,
                    Direction.NORTH, -1)),
            // A wall whose rows are three materials: brass at the bottom, then andesite, then wood, which is the one
            // order the column rule allows. The seam between two tiers is the one place a shared upright is half one
            // material and half the other.
            new YardExhibit("bay_tiers", 4, BlocksVisualScenario::tierWall),
            // Issue #49: what an empty bay shows. Rows brass, andesite and wood (the legal order); columns an empty bay
            // with an item filter, a filled bay whose filter is a List Filter (the stock must win), an empty bay
            // without a filter (nothing) and an empty bay whose filter is a Create filter item (drawn as that item).
            // Right of them (issue #61), rows brass and copper tank: empty with a water bucket (the bucket), water with
            // a lava bucket filter (only the water), empty without a filter (nothing) and empty with a List Filter.
            new YardExhibit(BAY_FILTERS_LABEL, BAY_FILTER_WIDTH, BlocksVisualScenario::filterWall),
            // Two runs meeting at a right angle. They face different ways, so they do not join - which is the point:
            // a corner is two racks, and it has to look like two racks.
            new YardExhibit(CORNER_LABEL, 4, BlocksVisualScenario::corner),
            // Every level a tank can show, left to right: empty, one millibucket, a quarter, half, three quarters and
            // full. The one shot that answers whether a level reads as a level, and whether an almost-empty tank
            // still says it holds something.
            new YardExhibit(TANK_LEVELS_LABEL, TANK_LEVEL_SHARES.length, BlocksVisualScenario::tankLevels),
            // Tanks set into a rack wall, two high. Joining is across families (ADR-050), so a tank and a rack share
            // their uprights: this is the shot that says whether a seam post that is half brass rack and half copper
            // tank reads as one post, and whether the beams of a mixed wall run on through it.
            new YardExhibit(TANK_RUN_LABEL, TANK_RUN_PATTERN.length, BlocksVisualScenario::tankRun));

    private static final List<Exhibit> EXHIBITS = List.of(
            new Exhibit("dock", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.STACKER_CRANE.getDefaultState()
                    .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.SOUTH))),
            // Since M21 the rail's picture follows the rails around it (ADR-033), so every shape it can draw gets an
            // exhibit: a straight run with an end at each end, a corner, a tee, a cross, and a closed rail cutting a
            // line in two. The connection flags are never set here - they are derived when the block is placed, which
            // is exactly what these five exhibits check.
            new Exhibit("rail", (level, pos) -> rails(level, pos, Direction.NORTH, Direction.SOUTH)),
            new Exhibit("rail_corner", (level, pos) -> rails(level, pos, Direction.NORTH, Direction.EAST)),
            new Exhibit("rail_tee", (level, pos) -> rails(level, pos, Direction.NORTH, Direction.EAST,
                    Direction.SOUTH)),
            new Exhibit("rail_cross", (level, pos) -> rails(level, pos, Direction.NORTH, Direction.EAST,
                    Direction.SOUTH, Direction.WEST)),
            new Exhibit("rail_closed", (level, pos) -> {
                rails(level, pos, Direction.NORTH, Direction.SOUTH);
                level.setBlockAndUpdate(pos, rail().setValue(WarehouseRailBlock.CLOSED, true));
            }),
            // The crane door (issue #64), after the rails as in the creative tab: a sill on its own, then a sill with
            // three parts on it, both crossing the front camera's line so their closed curtains face it.
            new Exhibit("crane_door_sill", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.CRANE_DOOR_SILL.getDefaultState().setValue(WarehouseRailBlock.AXIS,
                            Direction.Axis.Z))),
            new Exhibit("crane_door", (level, pos) -> {
                level.setBlockAndUpdate(pos, WareworksBlocks.CRANE_DOOR_SILL.getDefaultState()
                        .setValue(WarehouseRailBlock.AXIS, Direction.Axis.Z));
                for (int y = 1; y <= DOOR_EXHIBIT_PARTS; y++)
                    level.setBlockAndUpdate(pos.above(y), WareworksBlocks.CRANE_DOOR.getDefaultState()
                            .setValue(CraneDoorBlock.AXIS, Direction.Axis.Z));
            }),
            new Exhibit("controller", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_CONTROLLER
                    .getDefaultState().setValue(WarehouseControllerBlock.FACING, Direction.NORTH))),
            new Exhibit("interface", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_INTERFACE
                    .getDefaultState().setValue(WarehouseInterfaceBlock.FACING, Direction.NORTH))),
            // The three rack bays (M28, issue #20). FACING points into the rack depth exactly as an interface's does,
            // so NORTH turns the open front - the window onto the load, with the arm port above it - towards the
            // front camera. Each one is shown at a different fill level, so one row of shots answers both questions
            // at once: whether the three materials are told apart, and whether a load can be read as a level.
            new Exhibit("bay_wood", (level, pos) -> bay(level, pos, WareworksBlocks.RACK_BAY_WOOD.getDefaultState(), 0)),
            new Exhibit("bay_andesite",
                    (level, pos) -> bay(level, pos, WareworksBlocks.RACK_BAY_ANDESITE.getDefaultState(), 2)),
            new Exhibit("bay_brass", (level, pos) -> bay(level, pos,
                    WareworksBlocks.RACK_BAY_BRASS.getDefaultState(), RackBayBlock.FILL_LEVELS)),
            // The two fluid bays (M30 step 5, issue #21): the rack bay's frame with a tank where its pallet goes,
            // open towards the aisle over the width of the arm port. Each is shown with a different fluid at a
            // different level, so the close-ups answer both halves of the look at once - the vessel, which is a
            // model, and the level, which is the only thing in this mod a renderer answers in full.
            new Exhibit("tank_copper", (level, pos) -> tank(level, pos, WareworksBlocks.FLUID_BAY_COPPER,
                    Direction.NORTH, TANK_FIRST_FLUID, 0.5)),
            new Exhibit("tank_brass", (level, pos) -> tank(level, pos, WareworksBlocks.FLUID_BAY_BRASS,
                    Direction.NORTH, TANK_SECOND_FLUID, 0.25)),
            new Exhibit("input", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_INPUT
                    .getDefaultState().setValue(WarehouseInputBlock.FACING, Direction.SOUTH))),
            new Exhibit("output", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_OUTPUT
                    .getDefaultState().setValue(WarehouseOutputBlock.FACING, Direction.SOUTH))),
            // The same port in the accepting direction (M17, issue #12): the andesite ring around the aisle opening and
            // the andesite spout on the back are the one cue a player reads without goggles and without the crosshair
            // resting on the block. Placed by setting the <b>rank</b>, never the block state, because the state is
            // derived from it — which is also what makes this exhibit a check of that derivation.
            new Exhibit("port_accept", (level, pos) -> {
                level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_OUTPUT.getDefaultState()
                        .setValue(WarehouseOutputBlock.FACING, Direction.SOUTH));
                if (!(level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port)
                        || !port.setPortRank(ACCEPT_EXHIBIT_RANK))
                    throw new VisualTestException("the accepting port exhibit could not be configured at " + pos);
            }),
            // And in the collecting direction (M18, issue #13): the same geometry with a <b>copper</b> ring and spout,
            // Create's "moves things through itself" material, which is what a port that fetches out of a machine does.
            // Placed by setting the rank to the collect sentinel, so this exhibit checks that derivation as well.
            new Exhibit("port_collect", (level, pos) -> {
                level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_OUTPUT.getDefaultState()
                        .setValue(WarehouseOutputBlock.FACING, Direction.SOUTH));
                if (!(level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port)
                        || !port.setPortRank(PortSettings.COLLECT_RANK))
                    throw new VisualTestException("the collecting port exhibit could not be configured at " + pos);
            }),
            // The two fluid stations (issue #77) face the aisle like the ports, so their openings look at the front
            // camera and the back camera sees the pipe side.
            new Exhibit("fluid_intake", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.FLUID_INTAKE
                    .getDefaultState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH))),
            new Exhibit("fluid_output", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.FLUID_OUTPUT
                    .getDefaultState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH))),
            // The Fluid Filling Station (ADR-095) too: its open chamber with the grate and the nozzle is on the back,
            // where the player stands.
            new Exhibit("fluid_filling_station", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.FLUID_FILLING_STATION.getDefaultState()
                            .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH))),
            // The terminal's FACING is its intake port, and its screen sits opposite (display = back, the default), so a
            // port towards -Z turns the screen towards the front camera: the side a player reads (ADR-022).
            new Exhibit(TERMINAL_LABEL, (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_TERMINAL
                    .getDefaultState().setValue(WarehouseTerminalBlock.FACING, Direction.NORTH))),
            // The production station faces the aisle like input and output, so its opening looks at the front camera.
            new Exhibit("production", (level, pos) -> level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_PRODUCTION
                    .getDefaultState().setValue(WarehouseProductionBlock.FACING, Direction.SOUTH))),
            // The same station with the safety stop holding one of its products (M20): the brass ring around both
            // openings becomes a lit rose quartz lamp, the colour the stock keeper's pause lamp burns in. It is the only
            // state of this block that differs from its item model, which is why it gets an exhibit of its own.
            new Exhibit("production_stopped", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                            .setValue(WarehouseProductionBlock.FACING, Direction.SOUTH)
                            .setValue(WarehouseProductionBlock.STOPPED, true))),
            // The Crafter Feeder (issue #34): one exhibit per facing, each with the shaft axis that facing takes when
            // it is placed against a neighbour's shaft, so the front and back shots of the six together show every face
            // of both models - the dark opening towards the Crafter, the recessed gearbox panels with the shaft's ends
            // in them, the casing slabs - and the shaft through them with and without Flywheel.
            feederExhibit("feeder_south", Direction.SOUTH, false),
            feederExhibit("feeder_north", Direction.NORTH, true),
            feederExhibit("feeder_east", Direction.EAST, true),
            feederExhibit("feeder_west", Direction.WEST, false),
            feederExhibit("feeder_up", Direction.UP, true),
            feederExhibit("feeder_down", Direction.DOWN, false),
            // The two Recipe Selectors (ADR-085), after the feeder as in the creative tab. A selector is a plate set
            // against a machine; facing north, the face with its lamp looks at the front camera and the side that
            // touches the machine at the back camera. Every other facing is checked on the client against the block's
            // own shape (checkSelectorModels).
            selectorExhibit("recipe_selector", WareworksBlocks.RECIPE_SELECTOR),
            selectorExhibit("ender_recipe_selector", WareworksBlocks.ENDER_RECIPE_SELECTOR),
            // The stock keeper faces the aisle like the stations, so its panel looks at the front camera. Its lamp is
            // shown lit, which is the only state that differs from the item model (M15).
            new Exhibit("stock_keeper", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.WAREHOUSE_STOCK_KEEPER.getDefaultState()
                            .setValue(WarehouseStockKeeperBlock.FACING, Direction.SOUTH)
                            .setValue(WarehouseStockKeeperBlock.LIT, true))),
            // The optimizer faces the aisle like the keeper beside it, so its panel with the three rising steps looks
            // at the front camera (issue #46). It has one state, which is its item model.
            new Exhibit("optimizer", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.WAREHOUSE_OPTIMIZER.getDefaultState()
                            .setValue(WarehouseOptimizerBlock.FACING, Direction.SOUTH))),
            // The home point faces the aisle like the stations, so its plate looks at the front camera. Shown with the
            // green lamp burning, i.e. "the crane waits here" (M21, ADR-034).
            new Exhibit("home_point", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.WAREHOUSE_HOME_POINT.getDefaultState()
                            .setValue(WarehouseHomePointBlock.FACING, Direction.SOUTH)
                            .setValue(WarehouseHomePointBlock.LIT, true))),
            // And with the red lamp, the one state a player has to act on: a second home point, or one the crane
            // cannot drive to. It is the only state of this block that differs from its item model.
            new Exhibit("home_point_refused", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.WAREHOUSE_HOME_POINT.getDefaultState()
                            .setValue(WarehouseHomePointBlock.FACING, Direction.SOUTH)
                            .setValue(WarehouseHomePointBlock.REFUSED, true))),
            // The Schematicannon Requester (issue #45) in all six facings, each with a Warehouse Remote standing in its
            // cradle, so the remote's renderer is seen to turn with the model. Facing north, its back - the cradle,
            // the lamp and the grace box - looks at the front camera; facing south the back camera sees it. Without a
            // cannon in front every one shows the red lamp, which is a real state; the dark one is the item model.
            requesterExhibit("requester_north", Direction.NORTH),
            requesterExhibit("requester_south", Direction.SOUTH),
            requesterExhibit("requester_east", Direction.EAST),
            requesterExhibit("requester_west", Direction.WEST),
            requesterExhibit("requester_up", Direction.UP),
            requesterExhibit("requester_down", Direction.DOWN),
            // The List Desk (issue #59) facing south, so its slanted plate and the clipboard drawn on it tilt towards
            // the front camera; the back camera sees the andesite column under the plate.
            new Exhibit("list_desk", (level, pos) -> level.setBlockAndUpdate(pos,
                    WareworksBlocks.LIST_DESK.getDefaultState().setValue(ListDeskBlock.FACING, Direction.SOUTH))),
            // Last, because it is the only exhibit wider than its own block: a wall of wooden bays running through
            // every fill step from empty to full, left to right and bottom to top. It is built from the middle
            // column outwards and upwards so that every bay is placed beside one that is already standing, which is
            // how a player builds one (BayColumn#placementFacing).
            new Exhibit(WALL_LABEL, BlocksVisualScenario::wall));

    /**
     * A Crafter Feeder exhibit facing {@code facing}, its shaft axis picked by {@code alongFirst} as Create's
     * {@code DirectionalAxisKineticBlock} reads it.
     */
    private static Exhibit feederExhibit(String label, Direction facing, boolean alongFirst) {
        return new Exhibit(label, (level, pos) -> level.setBlockAndUpdate(pos,
                WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER.getDefaultState()
                        .setValue(WarehouseCrafterFeederBlock.FACING, facing)
                        .setValue(WarehouseCrafterFeederBlock.AXIS_ALONG_FIRST_COORDINATE, alongFirst)));
    }

    /** A Recipe Selector exhibit of {@code tier}, facing north: its machine would stand behind it. */
    private static Exhibit selectorExhibit(String label, BlockEntry<RecipeSelectorBlock> tier) {
        return new Exhibit(label, (level, pos) -> level.setBlockAndUpdate(pos, tier.getDefaultState()
                .setValue(RecipeSelectorBlock.FACING, Direction.NORTH)));
    }

    /** A Schematicannon Requester exhibit facing {@code facing}, with a Warehouse Remote in its cradle. */
    private static Exhibit requesterExhibit(String label, Direction facing) {
        return new Exhibit(label, (level, pos) -> {
            level.setBlockAndUpdate(pos, WareworksBlocks.SCHEMATICANNON_REQUESTER.getDefaultState()
                    .setValue(SchematicannonRequesterBlock.FACING, facing));
            if (!(level.getBlockEntity(pos) instanceof SchematicannonRequesterBlockEntity requester)
                    || !requester.showRemote(new ItemStack(WareworksItems.WAREHOUSE_REMOTE.get())))
                throw new VisualTestException("no remote in the requester exhibit at " + pos);
        });
    }

    /** A rail at {@code pos} with one rail on each named side, so the middle one draws the shape those sides make. */
    private static void rails(ServerLevel level, BlockPos pos, Direction... sides) {
        level.setBlockAndUpdate(pos, rail());
        for (Direction side : sides)
            level.setBlockAndUpdate(pos.relative(side), rail());
    }

    /** One rack bay exhibit: facing the front camera, filled to {@code fillStep} of its own capacity. */
    private static void bay(ServerLevel level, BlockPos pos, BlockState bay, int fillStep) {
        bay(level, pos, bay, Direction.NORTH, fillStep);
    }

    /**
     * One rack bay, turned onto {@code facing} and filled to {@code fillStep} of its own capacity. The joins are
     * derived here rather than left to the scheduled repair tick, so a wall is right in the same server step it is
     * built in and no shot can be taken of a half-finished one.
     */
    private static void bay(ServerLevel level, BlockPos pos, BlockState bay, Direction facing, int fillStep) {
        level.setBlockAndUpdate(pos, BayColumn.withJoins(level, pos,
                bay.setValue(RackBayBlock.FACING, facing)));
        if (fillStep <= 0)
            return;
        if (!(level.getBlockEntity(pos) instanceof RackBayBlockEntity entity))
            throw new VisualTestException("no rack bay block entity at " + pos);
        long capacity = entity.capacityFor(ItemKey.of(Items.COBBLESTONE));
        int amount = (int) Math.max(1, capacity * fillStep / RackBayBlock.FILL_LEVELS);
        ItemStack rest = entity.insert(new ItemStack(Items.COBBLESTONE, amount), false);
        if (!rest.isEmpty())
            throw new VisualTestException("the bay at " + pos + " refused " + rest.getCount() + " of its own capacity");
        int shown = level.getBlockState(pos).getValue(RackBayBlock.FILL);
        if (shown != fillStep)
            throw new VisualTestException("the bay at " + pos + " shows fill " + shown + " instead of " + fillStep);
    }

    /**
     * A rectangle of bays of one tier, {@code width} by {@code height}, all facing {@code facing} and filled to
     * {@code fill} — or, for {@code fill < 0}, through every step from empty to full, which is what makes one shot
     * answer both questions a wall raises.
     * <p>
     * It is built left to right and bottom to top, so every bay but the first is placed beside one that already
     * stands, and then every bay's derived join flags are <b>asserted</b> against the wall it was built into. That
     * assertion is the automated half of M29 step 12: a wall whose uprights happen to look right while the flags are
     * wrong fails here rather than two milestones later.
     */
    private static void run(ServerLevel level, BlockPos pos, BlockEntry<RackBayBlock> tier, int width, int height,
                            Direction facing, int fill) {
        int steps = RackBayBlock.FILL_LEVELS + 1;
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                BlockPos at = along(pos, facing, column).above(row);
                bay(level, at, tier.getDefaultState(), facing,
                        fill >= 0 ? fill : (row * width + column) % steps);
            }
        }
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++)
                assertJoins(level, along(pos, facing, column).above(row), column > 0, column < width - 1);
        }
    }

    /** {@code pos} moved {@code steps} bays to the right of a rack facing {@code facing}, as the aisle sees it. */
    private static BlockPos along(BlockPos pos, Direction facing, int steps) {
        return pos.relative(facing.getClockWise(), steps);
    }

    /**
     * Fails unless the bay at {@code pos} derived exactly the joins the wall around it calls for
     * ({@code TieredBay#LEFT}).
     */
    private static void assertJoins(ServerLevel level, BlockPos pos, boolean left, boolean right) {
        if (!(level.getBlockState(pos).getBlock() instanceof RackBayBlock))
            throw new VisualTestException("no rack bay at " + pos);
        assertBayJoins(level, pos, left, right);
    }

    /**
     * The same for a bay of any family, which is what a mixed wall needs: joining reaches across families, so a tank
     * at the end of a rack run has to carry the same flags a rack bay there would ({@code TieredBay#LEFT}).
     */
    private static void assertBayJoins(ServerLevel level, BlockPos pos, boolean left, boolean right) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(RackBayBlock.LEFT) || !state.hasProperty(RackBayBlock.RIGHT))
            throw new VisualTestException("no bay at " + pos + ", but " + state);
        if (state.getValue(RackBayBlock.LEFT) != left || state.getValue(RackBayBlock.RIGHT) != right)
            throw new VisualTestException("the bay at " + pos + " joined left="
                    + state.getValue(RackBayBlock.LEFT) + " right=" + state.getValue(RackBayBlock.RIGHT)
                    + " instead of left=" + left + " right=" + right);
    }

    /** The mixed-tier exhibit: brass on the ground, andesite over it, wood on top - the one legal order. */
    private static void tierWall(ServerLevel level, BlockPos pos) {
        List<BlockEntry<RackBayBlock>> rows = List.of(WareworksBlocks.RACK_BAY_BRASS,
                WareworksBlocks.RACK_BAY_ANDESITE, WareworksBlocks.RACK_BAY_WOOD);
        for (int row = 0; row < rows.size(); row++)
            run(level, pos.above(row), rows.get(row), 4, 1, Direction.NORTH, rows.size() - row);
    }

    /** The Create filter item of the last column, one per row: Package, Attribute and List Filter. */
    private static Item createFilter(int row) {
        return switch (row) {
            case 0 -> AllItems.PACKAGE_FILTER.get();
            case 1 -> AllItems.ATTRIBUTE_FILTER.get();
            default -> AllItems.FILTER.get();
        };
    }

    /**
     * The filter exhibit (issues #49 and #61): {@value #BAY_FILTER_COLUMNS} rack columns by three tiers and
     * {@value #TANK_FILTER_COLUMNS} tank columns by two, see {@link #YARD}. The filled
     * bay is filled first and given its List Filter afterwards, a filter its cobblestone would not pass: the stock must
     * still be what the bay shows. Every filter is checked to have been taken.
     */
    private static void filterWall(ServerLevel level, BlockPos pos) {
        for (int row = 0; row < BAY_FILTER_ROWS.size(); row++) {
            BlockState state = BAY_FILTER_ROWS.get(row).getDefaultState();
            for (int column = 0; column < BAY_FILTER_COLUMNS; column++) {
                bay(level, along(pos, Direction.NORTH, column).above(row), state, Direction.NORTH,
                        column == BAY_FILTER_FILLED_COLUMN ? BAY_FILTER_FILL_STEP : 0);
            }
            setBayFilter(level, along(pos, Direction.NORTH, BAY_FILTER_ITEM_COLUMN).above(row),
                    new ItemStack(BAY_FILTER_ITEMS.get(row)));
            setBayFilter(level, along(pos, Direction.NORTH, BAY_FILTER_FILLED_COLUMN).above(row),
                    new ItemStack(AllItems.FILTER.get()));
            setBayFilter(level, along(pos, Direction.NORTH, BAY_FILTER_CREATE_COLUMN).above(row),
                    new ItemStack(createFilter(row)));
        }
        for (int row = 0; row < TANK_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < TANK_FILTER_COLUMNS; column++) {
                tank(level, tankFilterPos(pos, row, column), TANK_FILTER_ROWS.get(row), Direction.NORTH,
                        TANK_SECOND_FLUID, column == TANK_FILTER_FILLED_COLUMN ? TANK_FILTER_SHARE : 0.0);
            }
            setTankFilter(level, tankFilterPos(pos, row, TANK_FILTER_BUCKET_COLUMN),
                    new ItemStack(Items.WATER_BUCKET));
            setTankFilter(level, tankFilterPos(pos, row, TANK_FILTER_FILLED_COLUMN),
                    new ItemStack(Items.LAVA_BUCKET));
            setTankFilter(level, tankFilterPos(pos, row, TANK_FILTER_LIST_COLUMN),
                    new ItemStack(AllItems.FILTER.get()));
        }
        // The top row has no tanks above the rack bays' third row, so there the rack run ends with its last column.
        for (int row = 0; row < BAY_FILTER_ROWS.size(); row++) {
            int width = row < TANK_FILTER_ROWS.size() ? BAY_FILTER_WIDTH : BAY_FILTER_COLUMNS;
            for (int column = 0; column < width; column++)
                assertBayJoins(level, along(pos, Direction.NORTH, column).above(row), column > 0, column < width - 1);
        }
    }

    private static BlockPos tankFilterPos(BlockPos base, int row, int column) {
        return along(base, Direction.NORTH, BAY_FILTER_COLUMNS + column).above(row);
    }

    private static void setTankFilter(ServerLevel level, BlockPos pos, ItemStack filter) {
        if (!(level.getBlockEntity(pos) instanceof FluidBayBlockEntity bay))
            throw new VisualTestException("no fluid bay block entity at " + pos);
        if (!bay.setStoreFilter(filter) || !bay.storeFilterView().is(filter.getItem()))
            throw new VisualTestException("the fluid bay at " + pos + " did not take the filter " + filter);
    }

    private static void setBayFilter(ServerLevel level, BlockPos pos, ItemStack filter) {
        if (!(level.getBlockEntity(pos) instanceof RackBayBlockEntity bay))
            throw new VisualTestException("no rack bay block entity at " + pos);
        if (!bay.setStoreFilter(filter) || !bay.storeFilterView().is(filter.getItem()))
            throw new VisualTestException("the bay at " + pos + " did not take the filter " + filter);
    }

    /**
     * One fluid bay at {@code pos}, turned onto {@code facing} and filled to {@code share} of its own capacity - or,
     * for a negative share, to {@value #TANK_DROP_MILLIBUCKETS} mB, which is the smallest thing a tank can be asked to
     * show. The joins are derived here rather than left to a later tick, so a wall is right in the server step it is
     * built in, and what the bay really took is checked, because a shot of a tank that refused its fluid would look
     * exactly like a shot of an empty one.
     */
    private static void tank(ServerLevel level, BlockPos pos, BlockEntry<FluidBayBlock> tier, Direction facing,
                             Fluid fluid, double share) {
        level.setBlockAndUpdate(pos, BayColumn.withJoins(level, pos,
                tier.getDefaultState().setValue(FluidBayBlock.FACING, facing)));
        if (!(level.getBlockEntity(pos) instanceof FluidBayBlockEntity bay))
            throw new VisualTestException("no fluid bay block entity at " + pos);
        if (share == 0.0)
            return;
        int wanted = share < 0.0 ? TANK_DROP_MILLIBUCKETS : (int) Math.round(share * bay.capacity());
        int filled = bay.fill(new FluidStack(fluid, wanted), false);
        if (filled != wanted)
            throw new VisualTestException("the fluid bay at " + pos + " took " + filled + " of " + wanted + " mB");
        if (bay.storedFluid().filter(FluidKey.of(fluid)::equals).isEmpty())
            throw new VisualTestException("the fluid bay at " + pos + " holds " + bay.storedFluidOrNull()
                    + " instead of the fluid it was given");
    }

    /** The level row: one copper tank per share of {@link #TANK_LEVEL_SHARES}, all holding the same fluid. */
    private static void tankLevels(ServerLevel level, BlockPos pos) {
        for (int column = 0; column < TANK_LEVEL_SHARES.length; column++) {
            tank(level, along(pos, Direction.NORTH, column), WareworksBlocks.FLUID_BAY_COPPER, Direction.NORTH,
                    TANK_FIRST_FLUID, TANK_LEVEL_SHARES[column]);
        }
    }

    /**
     * The mixed run: {@value #TANK_RUN_HEIGHT} rows of {@link #TANK_RUN_PATTERN}, tanks and rack bays side by side and
     * all facing the camera, with the two fluids alternating so that neither row is one colour. Every bay's derived
     * join flags are asserted afterwards, tanks included - a wall that happens to look joined while the flags are
     * wrong fails here rather than in a screenshot nobody compares.
     */
    private static void tankRun(ServerLevel level, BlockPos pos) {
        int width = TANK_RUN_PATTERN.length;
        for (int row = 0; row < TANK_RUN_HEIGHT; row++) {
            for (int column = 0; column < width; column++) {
                BlockPos at = along(pos, Direction.NORTH, column).above(row);
                if (TANK_RUN_PATTERN[column]) {
                    tank(level, at, WareworksBlocks.FLUID_BAY_BRASS, Direction.NORTH,
                            (column + row) % 2 == 0 ? TANK_FIRST_FLUID : TANK_SECOND_FLUID,
                            0.25 + 0.25 * ((column + row) % 3));
                } else {
                    bay(level, at, WareworksBlocks.RACK_BAY_BRASS.getDefaultState(), Direction.NORTH,
                            1 + (column + row) % RackBayBlock.FILL_LEVELS);
                }
            }
        }
        for (int row = 0; row < TANK_RUN_HEIGHT; row++) {
            for (int column = 0; column < width; column++)
                assertBayJoins(level, along(pos, Direction.NORTH, column).above(row), column > 0, column < width - 1);
        }
    }

    /** The corner exhibit: a run facing the camera and a second one turning away from it, two bays high. */
    private static void corner(ServerLevel level, BlockPos pos) {
        run(level, pos, WareworksBlocks.RACK_BAY_WOOD, 4, 2, Direction.NORTH, 2);
        // The second run starts one block in front of the first one's left end and runs towards the camera, so the
        // inside of the L is the aisle a player stands in.
        run(level, pos.south(), WareworksBlocks.RACK_BAY_WOOD, 3, 2, Direction.EAST, 3);
    }

    /** The rack wall exhibit: {@value #WALL_WIDTH} by {@value #WALL_HEIGHT} wooden bays, every fill step once. */
    private static void wall(ServerLevel level, BlockPos pos) {
        int steps = RackBayBlock.FILL_LEVELS + 1;
        for (int row = 0; row < WALL_HEIGHT; row++) {
            for (int column = 0; column < WALL_WIDTH; column++) {
                int index = row * WALL_WIDTH + column;
                bay(level, pos.offset(column - WALL_WIDTH / 2, row, 0),
                        WareworksBlocks.RACK_BAY_WOOD.getDefaultState(), index % steps);
            }
        }
    }

    private static BlockState rail() {
        return WareworksBlocks.WAREHOUSE_RAIL.getDefaultState()
                .setValue(WarehouseRailBlock.AXIS, Direction.Axis.Z);
    }

    /** The creative tab contents as checked on the client; the chest screen shows them in this order. */
    private volatile List<Item> tabItems = List.of();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void setup(VisualScript script) {
        // The row and the rack yard reach further from the origin than the client's view distance since issue #45 made
        // the row six exhibits longer, so the client is asked for them from the middle of the scene.
        double middle = yardEnd() / 2.0;
        script.server("blocks: clear the area and place the exhibits", BlocksVisualScenario::build)
                .camera(CameraView.of("middle", middle, FAR_HEIGHT, FAR_DISTANCE, middle, BLOCK_CENTER, BLOCK_CENTER))
                .until("blocks: wait until the client has every exhibit", BlocksVisualScenario::clientReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .client("blocks: check both Recipe Selector models in every facing",
                        BlocksVisualScenario::checkSelectorModels);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        double rowCenter = (EXHIBITS.size() - 1) * SPACING / 2.0 + BLOCK_CENTER;
        script.shotFrom(CameraView.of("row", rowCenter, ROW_HEIGHT, ROW_DISTANCE, rowCenter, BLOCK_CENTER, BLOCK_CENTER),
                "blocks");
        script.shotFrom(CameraView.of("far", rowCenter, FAR_HEIGHT, FAR_DISTANCE, rowCenter, BLOCK_CENTER, BLOCK_CENTER),
                "blocks");
        for (int i = 0; i < EXHIBITS.size(); i++) {
            double x = i * SPACING + BLOCK_CENTER;
            String label = EXHIBITS.get(i).label();
            script.shotFrom(CameraView.of("front", x - CLOSE_SIDE, CLOSE_HEIGHT, BLOCK_CENTER + FRONT_DISTANCE, x, LOOK_HEIGHT,
                    BLOCK_CENTER), label);
            script.shotFrom(CameraView.of("back", x + CLOSE_SIDE, CLOSE_HEIGHT, BLOCK_CENTER - BACK_DISTANCE, x, LOOK_HEIGHT,
                    BLOCK_CENTER), label);
            if (label.equals(TERMINAL_LABEL))
                terminalEyeShots(script, x);
            if (label.equals(WALL_LABEL))
                script.shotFrom(CameraView.of("wall", x, WALL_HEIGHT_EYE, BLOCK_CENTER + WALL_DISTANCE, x,
                        WALL_LOOK_HEIGHT, BLOCK_CENTER), WALL_LABEL);
        }
        yardShots(script);
        script.client("blocks: check the creative tab on the client", this::checkCreativeTab)
                .server("blocks: open a chest screen with every Wareworks item", this::openItemScreen)
                .until("blocks: the client shows the chest screen",
                        context -> context.minecraft().screen instanceof ContainerScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SCREEN_SETTLE_TICKS)
                .shot("items-gui")
                .client("blocks: close the chest screen", context -> {
                    LocalPlayer player = context.minecraft().player;
                    if (player != null)
                        player.closeContainer();
                })
                .until("blocks: the chest screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS);
    }

    /**
     * The rack yard (M29 step 12): every wall seen from the aisle at player eye height, plus a look <b>along</b> the
     * long run at the height the crane's arm works at — the view a player has while walking a warehouse, and the one
     * that says whether the uprights line up into a rack rather than into a fence.
     */
    private static void yardShots(VisualScript script) {
        for (int i = 0; i < YARD.size(); i++) {
            YardExhibit exhibit = YARD.get(i);
            double center = yardX(i) + (exhibit.width() - 1) / 2.0 + BLOCK_CENTER;
            double distance = exhibit.label().equals(BAY_FILTERS_LABEL) ? BAY_FILTER_FRONT_DISTANCE
                    : BLOCK_CENTER + YARD_MARGIN + exhibit.width();
            script.shotFrom(CameraView.of("front", center, EYE_HEIGHT, distance, center, YARD_LOOK_HEIGHT,
                    BLOCK_CENTER), exhibit.label());
            if (exhibit.label().equals(RUN_LABEL)) {
                double left = yardX(i) + BLOCK_CENTER;
                double right = yardX(i) + exhibit.width() - 1 + BLOCK_CENTER;
                script.shotFrom(CameraView.of("aisle", left - AISLE_ALONG_OFFSET, ARM_HEIGHT,
                        BLOCK_CENTER + AISLE_EYE_OFFSET, right, ARM_HEIGHT, BLOCK_CENTER), exhibit.label());
            }
            if (exhibit.label().equals(TANK_LEVELS_LABEL)) {
                // The same row from one block past the distance every other renderer of this mod is cut to, with the
                // client's own per-frame list counted at both cameras: the level is the readout, so it has to be
                // there at both of them.
                script.client("blocks: measure the fluid bay budget from the aisle",
                        context -> measureTankBudget(context, "front"));
                script.camera(CameraView.of("far", center, TANK_FAR_EYE_HEIGHT, BLOCK_CENTER + TANK_FAR_DISTANCE,
                                center, YARD_LOOK_HEIGHT, BLOCK_CENTER))
                        .client("blocks: measure the fluid bay budget past the filter cap",
                                context -> measureTankBudget(context, "far"))
                        .shot(TANK_LEVELS_LABEL + "-far");
            }
            if (exhibit.label().equals(BAY_FILTERS_LABEL)) {
                // Issue #49: close enough that the items read, and the renderer's own decision checked for every bay
                // at this very camera, together with whether it draws the bay here at all.
                script.until("blocks: wait until the client has the filter exhibit's filters and stock",
                                context -> bayFilterMismatch(context) == null, BAY_FILTER_SYNC_TIMEOUT_TICKS)
                        .camera(CameraView.of("close", center, BAY_FILTER_CLOSE_HEIGHT,
                                BLOCK_CENTER + BAY_FILTER_CLOSE_DISTANCE, center, BAY_FILTER_CLOSE_HEIGHT, BLOCK_CENTER))
                        .client("blocks: clear what the filter exhibit's bays drew so far",
                                BlocksVisualScenario::forgetBayFilterDraws)
                        .waitTicks(BAY_FILTER_DRAW_WAIT_TICKS)
                        .client("blocks: check what every bay of the filter exhibit shows",
                                BlocksVisualScenario::checkBayFilters)
                        .shot(BAY_FILTERS_LABEL + "-close");
                // Issue #61: past filterItemRenderDistance an empty tank draws no filter item, while a filled one still
                // draws its fluid. No shot, the check reads the draw records.
                script.camera(CameraView.of("beyond", center, TANK_FAR_EYE_HEIGHT, BLOCK_CENTER + TANK_FAR_DISTANCE,
                                center, YARD_LOOK_HEIGHT, BLOCK_CENTER))
                        .client("blocks: clear what the filter exhibit's bays drew so far",
                                BlocksVisualScenario::forgetBayFilterDraws)
                        .waitTicks(BAY_FILTER_DRAW_WAIT_TICKS)
                        .client("blocks: check the tanks of the filter exhibit past the filter cap",
                                BlocksVisualScenario::checkTankFiltersBeyondCap);
            }
            if (exhibit.label().equals(CORNER_LABEL)) {
                // The inside of the L, where the aisles of both runs meet: the second run starts at the first one's
                // left end and turns towards the camera, so a player stands off the left end and looks back at it.
                double corner = yardX(i) + BLOCK_CENTER;
                script.shotFrom(CameraView.of("inside", corner - CORNER_SIDE, EYE_HEIGHT, BLOCK_CENTER + CORNER_EYE,
                        corner + 1.5, YARD_LOOK_HEIGHT, BLOCK_CENTER + 1.5), exhibit.label());
            }
        }
    }

    /**
     * The two player-eye views of the terminal at column {@code x}: {@code eye-display} from the screen side (+Z, where
     * the player stands) and {@code eye-aisle} from the intake side (-Z, where the crane's arm comes from).
     */
    private static void terminalEyeShots(VisualScript script, double x) {
        script.shotFrom(CameraView.of("eye-display", x, EYE_HEIGHT, BLOCK_CENTER + EYE_DISTANCE, x, EYE_LOOK_HEIGHT,
                BLOCK_CENTER), TERMINAL_LABEL);
        script.shotFrom(CameraView.of("eye-aisle", x, EYE_HEIGHT, BLOCK_CENTER - EYE_DISTANCE, x, EYE_LOOK_HEIGHT,
                BLOCK_CENTER), TERMINAL_LABEL);
    }

    @Override
    public String status(VisualContext context) {
        return "exhibits=" + EXHIBITS.size() + " yard=" + YARD.size() + " screen="
                + (context.minecraft().screen == null ? "none" : context.minecraft().screen.getClass().getSimpleName());
    }

    // --- build (server thread) -------------------------------------------------------------------------------------

    private static void build(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos column = new BlockPos(0, level.getMinBuildHeight(), 0);
        if (!level.isLoaded(column))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos origin = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(origin);
        int lastX = (EXHIBITS.size() - 1) * SPACING;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-CLEAR_MARGIN, 0, -CLEAR_MARGIN),
                origin.offset(yardEnd() + CLEAR_MARGIN, CLEAR_HEIGHT, CLEAR_MARGIN + YARD_SPACING)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        for (int i = 0; i < EXHIBITS.size(); i++)
            EXHIBITS.get(i).placer().accept(level, origin.offset(i * SPACING, 0, 0));
        for (int i = 0; i < YARD.size(); i++)
            YARD.get(i).placer().accept(level, origin.offset(yardX(i), 0, 0));
        LOGGER.info(PREFIX + "blocks: {} exhibits and {} rack yard walls, last column x={}", EXHIBITS.size(),
                YARD.size(), lastX);
    }

    /** The index of the named yard exhibit, so a client step can find the blocks it built. */
    private static int yardIndex(String label) {
        for (int i = 0; i < YARD.size(); i++) {
            if (YARD.get(i).label().equals(label))
                return i;
        }
        throw new VisualTestException("no yard exhibit called " + label);
    }

    /** The x offset of yard exhibit {@code index} from the scene origin. */
    private static int yardX(int index) {
        int x = (EXHIBITS.size() - 1) * SPACING + YARD_GAP;
        for (int i = 0; i < index; i++)
            x += YARD.get(i).width() + YARD_SPACING;
        return x;
    }

    /** The rightmost block the scene uses, which is what the cleared area has to reach. */
    private static int yardEnd() {
        return yardX(YARD.size() - 1) + YARD.getLast().width() + YARD_SPACING;
    }

    private void openItemScreen(MinecraftServer server, VisualContext context) {
        List<Item> items = tabItems;
        if (items.isEmpty())
            throw new VisualTestException("the creative tab was not checked before the item screen");
        SimpleContainer container = new SimpleContainer(CHEST_SLOTS);
        for (int i = 0; i < items.size(); i++)
            container.setItem(FIRST_ITEM_SLOT + i, new ItemStack(items.get(i)));
        ServerPlayer player = context.serverPlayer(server);
        OptionalInt menu = player.openMenu(new SimpleMenuProvider(
                (containerId, inventory, owner) -> new ChestMenu(MenuType.GENERIC_9x4, containerId, inventory,
                        container, CHEST_ROWS),
                Component.literal(Wareworks.NAME)));
        if (menu.isEmpty())
            throw new VisualTestException("the chest screen with the Wareworks items could not be opened");
    }

    // --- client ---------------------------------------------------------------------------------------------------------

    private static boolean clientReady(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            return false;
        for (int i = 0; i < EXHIBITS.size(); i++) {
            if (level.getBlockState(context.origin().offset(i * SPACING, 0, 0)).isAir())
                return false;
        }
        for (int i = 0; i < YARD.size(); i++) {
            if (level.getBlockState(context.origin().offset(yardX(i), 0, 0)).isAir())
                return false;
        }
        return true;
    }

    /**
     * What the level row costs the client at the camera that is currently set, measured on the client's own per-frame
     * render list rather than argued about - the discipline {@code BaysVisualScenario} established for the rack bay's
     * renderer, applied to the one block of this mod whose <b>whole</b> readout a renderer draws.
     * <p>
     * Registering a block entity renderer puts every block of that type into its chunk section's per-frame list
     * whether anything is drawn or not, and vanilla's bound is 64 blocks. The other renderers of this mod cut that to
     * Create's {@code filterItemRenderDistance}, ten blocks, because they draw a <b>detail</b> of a block that is
     * visible without them. {@code FluidBayRenderer} keeps the vanilla bound, because beyond a cut a fluid bay would
     * show an <b>empty tank</b> — the whole readout gone (ADR-053). So this measures the opposite of a cap: every tank
     * of the row must be drawn at both cameras, including the one past ten blocks, and the renderer's own answer must
     * not have fallen below vanilla's bound.
     */
    private static void measureTankBudget(VisualContext context, String label) {
        Minecraft minecraft = context.minecraft();
        int fromX = yardX(yardIndex(TANK_LEVELS_LABEL));
        List<FluidBayBlockEntity> row = new ArrayList<>();
        minecraft.levelRenderer.iterateVisibleBlockEntities(be -> {
            if (!(be instanceof FluidBayBlockEntity bay))
                return;
            int x = bay.getBlockPos().getX() - context.origin().getX();
            if (x >= fromX && x < fromX + TANK_LEVEL_SHARES.length
                    && bay.getBlockPos().getY() == context.origin().getY())
                row.add(bay);
        });
        if (row.size() != TANK_LEVEL_SHARES.length)
            throw new VisualTestException("only " + row.size() + " of the " + TANK_LEVEL_SHARES.length
                    + " tanks of the level row are in the client's per-frame list at the " + label + " camera");
        BlockEntityRenderer<FluidBayBlockEntity> renderer =
                minecraft.getBlockEntityRenderDispatcher().getRenderer(row.getFirst());
        if (renderer == null)
            throw new VisualTestException("the fluid bay block entity type has no renderer");
        Frustum frustum = minecraft.levelRenderer.getFrustum();
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        int drawn = 0;
        for (FluidBayBlockEntity bay : row) {
            if (frustum.isVisible(renderer.getRenderBoundingBox(bay)) && renderer.shouldRender(bay, camera))
                drawn++;
        }
        LOGGER.info(PREFIX + "blocks: fluid bay budget {}: {} of {} tanks drawn, view distance {} blocks", label,
                drawn, row.size(), renderer.getViewDistance());
        if (renderer.getViewDistance() < VANILLA_VIEW_DISTANCE)
            throw new VisualTestException("the fluid bay renderer answers a view distance of "
                    + renderer.getViewDistance() + " blocks, so a bay's level is hidden before vanilla's "
                    + VANILLA_VIEW_DISTANCE + " blocks (ADR-053 keeps the vanilla bound)");
        if (drawn != row.size())
            throw new VisualTestException("only " + drawn + " of " + row.size()
                    + " tanks of the level row are drawn at the " + label + " camera, so the level is not the readout"
                    + " there");
    }

    /**
     * What is wrong with the filter exhibit as the client's rack bay renderer sees it, or {@code null} when every bay
     * shows what issue #49 asks for: the item filter in column {@value #BAY_FILTER_ITEM_COLUMN}, the cobblestone (not
     * the List Filter) in column {@value #BAY_FILTER_FILLED_COLUMN}, nothing in column {@value #BAY_FILTER_NONE_COLUMN}
     * and the Create filter item in column {@value #BAY_FILTER_CREATE_COLUMN}.
     */
    private static String bayFilterMismatch(VisualContext context) {
        Minecraft minecraft = context.minecraft();
        ClientLevel level = minecraft.level;
        if (level == null)
            return "no client level";
        BlockPos base = context.origin().offset(yardX(yardIndex(BAY_FILTERS_LABEL)), 0, 0);
        for (int row = 0; row < BAY_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < BAY_FILTER_COLUMNS; column++) {
                BlockPos pos = along(base, Direction.NORTH, column).above(row);
                if (!(level.getBlockEntity(pos) instanceof RackBayBlockEntity bay))
                    return "no client rack bay at " + pos;
                if (!(minecraft.getBlockEntityRenderDispatcher().getRenderer(bay) instanceof RackBayRenderer renderer))
                    return "the rack bay at " + pos + " has no RackBayRenderer";
                ItemStack shown = renderer.displayedItem(bay);
                Item expected = switch (column) {
                    case BAY_FILTER_ITEM_COLUMN -> BAY_FILTER_ITEMS.get(row);
                    case BAY_FILTER_FILLED_COLUMN -> Items.COBBLESTONE;
                    case BAY_FILTER_CREATE_COLUMN -> createFilter(row);
                    default -> null;
                };
                boolean right = expected == null ? shown.isEmpty() : !shown.isEmpty() && shown.is(expected);
                if (!right)
                    return "the bay at row " + row + " column " + column + " shows " + shown + " instead of "
                            + (expected == null ? "nothing" : BuiltInRegistries.ITEM.getKey(expected))
                            + " (stored " + bay.storedKeyOrNull() + ", filter " + bay.storeFilterView() + ")";
            }
        }
        return tankFilterMismatch(context, level, base);
    }

    /** The item an empty tank of the filter exhibit has to show in {@code column}, or {@code null} for none. */
    private static Item expectedTankItem(int column) {
        return switch (column) {
            case TANK_FILTER_BUCKET_COLUMN -> Items.WATER_BUCKET;
            case TANK_FILTER_LIST_COLUMN -> AllItems.FILTER.get();
            default -> null;
        };
    }

    /** {@link #bayFilterMismatch} for the tanks (issue #61): the filled one holds water and shows no item. */
    private static String tankFilterMismatch(VisualContext context, ClientLevel level, BlockPos base) {
        for (int row = 0; row < TANK_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < TANK_FILTER_COLUMNS; column++) {
                BlockPos pos = tankFilterPos(base, row, column);
                if (!(level.getBlockEntity(pos) instanceof FluidBayBlockEntity bay))
                    return "no client fluid bay at " + pos;
                if (!(context.minecraft().getBlockEntityRenderDispatcher().getRenderer(bay)
                        instanceof FluidBayRenderer renderer))
                    return "the fluid bay at " + pos + " has no FluidBayRenderer";
                boolean filled = column == TANK_FILTER_FILLED_COLUMN;
                FluidKey stored = bay.storedFluidOrNull();
                if (filled ? !FluidKey.of(TANK_SECOND_FLUID).equals(stored) || !bay.storeFilterView()
                        .is(Items.LAVA_BUCKET) : stored != null)
                    return "the tank at row " + row + " column " + column + " holds " + stored + " with filter "
                            + bay.storeFilterView() + " on the client";
                ItemStack shown = renderer.displayedItem(bay);
                Item expected = expectedTankItem(column);
                boolean right = expected == null ? shown.isEmpty() : !shown.isEmpty() && shown.is(expected);
                if (!right)
                    return "the tank at row " + row + " column " + column + " shows " + shown + " instead of "
                            + (expected == null ? "no item" : BuiltInRegistries.ITEM.getKey(expected))
                            + " (filter " + bay.storeFilterView() + ")";
            }
        }
        return null;
    }

    /**
     * What every tank of the filter exhibit really drew since {@link #forgetBayFilterDraws}, at a camera where all of
     * them are in the frustum: the fluid exactly where there is fluid, and the filter item exactly where the tank is
     * empty and filtered and {@code withinCap}. Returns one entry per tank.
     */
    private static List<String> checkTankDraws(VisualContext context, boolean withinCap) {
        Minecraft minecraft = context.minecraft();
        ClientLevel level = minecraft.level;
        BlockPos base = context.origin().offset(yardX(yardIndex(BAY_FILTERS_LABEL)), 0, 0);
        Frustum frustum = minecraft.levelRenderer.getFrustum();
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        List<String> shown = new ArrayList<>();
        for (int row = 0; row < TANK_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < TANK_FILTER_COLUMNS; column++) {
                String where = "the tank at row " + row + " column " + column;
                FluidBayBlockEntity bay = (FluidBayBlockEntity) level.getBlockEntity(tankFilterPos(base, row, column));
                FluidBayRenderer renderer =
                        (FluidBayRenderer) minecraft.getBlockEntityRenderDispatcher().getRenderer(bay);
                if (!frustum.isVisible(renderer.getRenderBoundingBox(bay)) || !renderer.shouldRender(bay, camera))
                    throw new VisualTestException(where + " is not drawn at this camera of the filter exhibit");
                ItemStack item = withinCap ? renderer.displayedItem(bay) : ItemStack.EMPTY;
                ItemStack drawn = bay.lastDrawnItem();
                boolean drawnSince = drawn != null && bay.lastDrawnNanos() >= bayFilterDrawsSince;
                if (item.isEmpty() && drawnSince)
                    throw new VisualTestException(where + " should draw no item but drew " + drawn);
                if (!item.isEmpty() && !drawnSince)
                    throw new VisualTestException(where + " should show " + item + " but drew nothing in the "
                            + BAY_FILTER_DRAW_WAIT_TICKS + " ticks at the camera");
                if (!item.isEmpty() && !ItemStack.matches(drawn, item))
                    throw new VisualTestException(where + " drew " + drawn + " instead of " + item);
                boolean filled = column == TANK_FILTER_FILLED_COLUMN;
                boolean fluidSince = bay.lastDrawnFluid() != null && bay.lastDrawnFluidNanos() >= bayFilterDrawsSince;
                if (filled != fluidSince || filled && !FluidKey.of(TANK_SECOND_FLUID).equals(bay.lastDrawnFluid()))
                    throw new VisualTestException(where + (filled ? " should have drawn its water but drew "
                            : " should draw no fluid but drew ") + (fluidSince ? bay.lastDrawnFluid() : "none"));
                shown.add(row + "/" + column + "=" + (filled ? "fluid " : "")
                        + (item.isEmpty() ? (filled ? "only" : "nothing")
                                : BuiltInRegistries.ITEM.getKey(item.getItem()).toString()));
            }
        }
        return shown;
    }

    /** Issue #61: past {@code filterItemRenderDistance} no tank draws an item, and the filled ones keep their fluid. */
    private static void checkTankFiltersBeyondCap(VisualContext context) {
        List<String> shown = checkTankDraws(context, false);
        LOGGER.info(PREFIX + "blocks: CHECK PASS past the filter item distance no fluid bay draws its filter and the "
                + "filled ones still draw their fluid (issue #61): {}", shown);
    }

    /**
     * Clears every filter exhibit bay's draw record ({@code RackBayBlockEntity#recordDrawn}) at the close camera and
     * notes when, so {@link #checkBayFilters} sees only frames rendered from there.
     */
    private static void forgetBayFilterDraws(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            throw new VisualTestException("no client level");
        BlockPos base = context.origin().offset(yardX(yardIndex(BAY_FILTERS_LABEL)), 0, 0);
        for (int row = 0; row < BAY_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < BAY_FILTER_COLUMNS; column++) {
                BlockPos pos = along(base, Direction.NORTH, column).above(row);
                if (!(level.getBlockEntity(pos) instanceof RackBayBlockEntity bay))
                    throw new VisualTestException("no client rack bay at " + pos);
                bay.forgetDrawn();
            }
        }
        for (int row = 0; row < TANK_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < TANK_FILTER_COLUMNS; column++) {
                BlockPos pos = tankFilterPos(base, row, column);
                if (!(level.getBlockEntity(pos) instanceof FluidBayBlockEntity bay))
                    throw new VisualTestException("no client fluid bay at " + pos);
                bay.forgetDrawn();
            }
        }
        bayFilterDrawsSince = Util.getNanos();
    }

    /**
     * Issue #49 on the client: every bay of the filter exhibit shows what {@link #bayFilterMismatch} asks for, at the
     * close camera every one of them is inside the frustum and within the renderer's view distance, and the renderer
     * <b>really drew</b> it in the frames since {@link #forgetBayFilterDraws}: a bay that should show an item has a
     * draw record of exactly that stack from those frames, and a bay that should show nothing has none. So a renderer
     * that decides right but returns before drawing (the bug of issue #49) fails here, not only in the screenshot.
     */
    private static void checkBayFilters(VisualContext context) {
        String mismatch = bayFilterMismatch(context);
        if (mismatch != null)
            throw new VisualTestException(mismatch);
        Minecraft minecraft = context.minecraft();
        ClientLevel level = minecraft.level;
        BlockPos base = context.origin().offset(yardX(yardIndex(BAY_FILTERS_LABEL)), 0, 0);
        Frustum frustum = minecraft.levelRenderer.getFrustum();
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        List<String> shown = new ArrayList<>();
        for (int row = 0; row < BAY_FILTER_ROWS.size(); row++) {
            for (int column = 0; column < BAY_FILTER_COLUMNS; column++) {
                BlockPos pos = along(base, Direction.NORTH, column).above(row);
                RackBayBlockEntity bay = (RackBayBlockEntity) level.getBlockEntity(pos);
                RackBayRenderer renderer =
                        (RackBayRenderer) minecraft.getBlockEntityRenderDispatcher().getRenderer(bay);
                if (!frustum.isVisible(renderer.getRenderBoundingBox(bay)) || !renderer.shouldRender(bay, camera))
                    throw new VisualTestException("the rack bay at row " + row + " column " + column
                            + " is not drawn at the close camera of the filter exhibit");
                ItemStack item = renderer.displayedItem(bay);
                ItemStack drawn = bay.lastDrawnItem();
                boolean drawnSince = drawn != null && bay.lastDrawnNanos() >= bayFilterDrawsSince;
                if (item.isEmpty() && drawnSince)
                    throw new VisualTestException("the rack bay at row " + row + " column " + column
                            + " should show nothing but drew " + drawn + " at the close camera");
                if (!item.isEmpty() && !drawnSince)
                    throw new VisualTestException("the rack bay at row " + row + " column " + column + " should show "
                            + item + " but drew nothing in the " + BAY_FILTER_DRAW_WAIT_TICKS
                            + " ticks at the close camera");
                if (!item.isEmpty() && !ItemStack.matches(drawn, item))
                    throw new VisualTestException("the rack bay at row " + row + " column " + column + " drew "
                            + drawn + " instead of " + item);
                shown.add(row + "/" + column + "="
                        + (item.isEmpty() ? "nothing" : BuiltInRegistries.ITEM.getKey(item.getItem()).toString()));
            }
        }
        LOGGER.info(PREFIX + "blocks: CHECK PASS rack bays show stock first, else their filter, else nothing, "
                + "and drew exactly that (issue #49): {}", shown);
        List<String> tanks = checkTankDraws(context, true);
        LOGGER.info(PREFIX + "blocks: CHECK PASS fluid bays show their fluid first, else their filter item, else "
                + "nothing, and drew exactly that (issue #61): {}", tanks);
    }

    /** How far a Recipe Selector's model reaches from the face it is set against at most: its lamp (6 px). */
    private static final double SELECTOR_MAX_DEPTH = 6.0 / 16.0;
    /** How far it reaches at least: its plate (3 px). */
    private static final double SELECTOR_MIN_DEPTH = 3.0 / 16.0;
    /** The plate's span across the face: 2 px to 14 px, as the block's shape. */
    private static final double SELECTOR_SPAN_MIN = 2.0 / 16.0;
    private static final double SELECTOR_SPAN_MAX = 14.0 / 16.0;
    private static final double MODEL_EPSILON = 1.0e-4;

    /**
     * Both Recipe Selector models in all six facings (ADR-085): the baked model of every state is not the missing model,
     * and its quads lie against the face {@code FACING} points at (the machine's), span the plate's 12 px across it and
     * reach no further than the lamp. A wrong blockstate rotation puts the plate on another face and fails here, for the
     * facings no exhibit shows.
     */
    private static void checkSelectorModels(VisualContext context) {
        Minecraft minecraft = context.minecraft();
        BakedModel missing = minecraft.getModelManager().getMissingModel();
        int stride = DefaultVertexFormat.BLOCK.getVertexSize() / Integer.BYTES;
        List<String> checked = new ArrayList<>();
        List<Direction> sides = new ArrayList<>(List.of(Direction.values()));
        sides.add(null);
        for (BlockEntry<RecipeSelectorBlock> tier : List.of(WareworksBlocks.RECIPE_SELECTOR,
                WareworksBlocks.ENDER_RECIPE_SELECTOR)) {
            for (Direction facing : Direction.values()) {
                BlockState state = tier.getDefaultState().setValue(RecipeSelectorBlock.FACING, facing);
                BakedModel model = minecraft.getBlockRenderer().getBlockModel(state);
                if (model == missing)
                    throw new VisualTestException("the model of " + state + " is missing");
                double[] min = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
                double[] max = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
                int quads = 0;
                for (Direction side : sides) {
                    for (BakedQuad quad : model.getQuads(state, side, RandomSource.create(42L))) {
                        quads++;
                        int[] vertices = quad.getVertices();
                        for (int start = 0; start + 2 < vertices.length; start += stride) {
                            for (int axis = 0; axis < 3; axis++) {
                                double value = Float.intBitsToFloat(vertices[start + axis]);
                                min[axis] = Math.min(min[axis], value);
                                max[axis] = Math.max(max[axis], value);
                            }
                        }
                    }
                }
                if (quads == 0)
                    throw new VisualTestException("the model of " + state + " has no quads");
                int along = facing.getAxis().ordinal();
                boolean positive = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                double touching = positive ? max[along] : min[along];
                double depth = max[along] - min[along];
                if (Math.abs(touching - (positive ? 1.0 : 0.0)) > MODEL_EPSILON
                        || depth < SELECTOR_MIN_DEPTH - MODEL_EPSILON || depth > SELECTOR_MAX_DEPTH + MODEL_EPSILON)
                    throw new VisualTestException("the model of " + state + " does not lie against its " + facing
                            + " face: " + describeBounds(min, max));
                for (int axis = 0; axis < 3; axis++) {
                    if (axis != along && (Math.abs(min[axis] - SELECTOR_SPAN_MIN) > MODEL_EPSILON
                            || Math.abs(max[axis] - SELECTOR_SPAN_MAX) > MODEL_EPSILON))
                        throw new VisualTestException("the model of " + state + " does not span the plate across its "
                                + facing + " face: " + describeBounds(min, max));
                }
                checked.add(BuiltInRegistries.BLOCK.getKey(tier.get()).getPath() + "/" + facing.getSerializedName()
                        + " " + describeBounds(min, max));
            }
        }
        LOGGER.info(PREFIX + "blocks: CHECK PASS both Recipe Selector models lie against the face they point at in "
                + "every facing: {}", checked);
    }

    private static String describeBounds(double[] min, double[] max) {
        return String.format(Locale.ROOT, "[%.3f %.3f %.3f]..[%.3f %.3f %.3f]", min[0], min[1], min[2], max[0],
                max[1], max[2]);
    }

    /** Rebuilds the creative tabs like the creative inventory does and checks the Wareworks tab's order and icon. */
    private void checkCreativeTab(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            throw new VisualTestException("no client level for the creative tab check");
        CreativeModeTabs.tryRebuildTabContents(level.enabledFeatures(), true, level.registryAccess());
        CreativeModeTab tab = WareworksCreativeTabs.BASE.get();
        List<Item> shown = tab.getDisplayItems().stream().map(ItemStack::getItem).toList();
        Item icon = tab.getIconItem().getItem();
        LOGGER.info(PREFIX + "blocks: creative tab icon {}, items {}", BuiltInRegistries.ITEM.getKey(icon),
                shown.stream().map(BuiltInRegistries.ITEM::getKey).toList());
        List<Item> expected = List.of(WareworksBlocks.STACKER_CRANE.asItem(), WareworksBlocks.WAREHOUSE_RAIL.asItem(),
                // The crane door's sill and part directly after the rail (issue #64).
                WareworksBlocks.CRANE_DOOR_SILL.asItem(), WareworksBlocks.CRANE_DOOR.asItem(),
                WareworksBlocks.WAREHOUSE_CONTROLLER.asItem(), WareworksBlocks.WAREHOUSE_INTERFACE.asItem(),
                WareworksBlocks.RACK_BAY_WOOD.asItem(), WareworksBlocks.RACK_BAY_ANDESITE.asItem(),
                WareworksBlocks.RACK_BAY_BRASS.asItem(),
                // The two fluid bays follow the item ones, weakest first (M30, issue #21).
                WareworksBlocks.FLUID_BAY_COPPER.asItem(), WareworksBlocks.FLUID_BAY_BRASS.asItem(),
                WareworksBlocks.WAREHOUSE_INPUT.asItem(), WareworksBlocks.WAREHOUSE_OUTPUT.asItem(),
                // The two fluid stations right after the warehouse output (issue #77).
                WareworksBlocks.FLUID_INTAKE.asItem(), WareworksBlocks.FLUID_OUTPUT.asItem(),
                // The Fluid Filling Station right after the fluid output, its sibling (ADR-095).
                WareworksBlocks.FLUID_FILLING_STATION.asItem(),
                WareworksBlocks.WAREHOUSE_TERMINAL.asItem(), WareworksBlocks.WAREHOUSE_PRODUCTION.asItem(),
                // The Crafter Feeder directly after the station whose machine it is (issue #34).
                WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER.asItem(),
                // The Recipe Selector after the feeder, the Ender Recipe Selector after it (ADR-085).
                WareworksBlocks.RECIPE_SELECTOR.asItem(), WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem(),
                WareworksBlocks.WAREHOUSE_STOCK_KEEPER.asItem(), WareworksBlocks.WAREHOUSE_OPTIMIZER.asItem(),
                WareworksBlocks.WAREHOUSE_HOME_POINT.asItem(),
                // The Schematicannon Requester (issue #45), then the List Desk as the last block (issue #59).
                WareworksBlocks.SCHEMATICANNON_REQUESTER.asItem(), WareworksBlocks.LIST_DESK.asItem(),
                // Items that are not blocks follow every block: the three upgrade kits (ADR-083), the Crane Beacon,
                // the Crane Fluid Tank (issue #70), the hand truck (issue #37) and the Warehouse Remote (issue #44).
                WareworksItems.RACK_UPGRADE_KIT_ANDESITE.asItem(), WareworksItems.RACK_UPGRADE_KIT_BRASS.asItem(),
                WareworksItems.FLUID_BAY_UPGRADE_KIT_BRASS.asItem(), WareworksItems.CRANE_BEACON.asItem(),
                WareworksItems.CRANE_FLUID_TANK.asItem(), WareworksItems.HAND_TRUCK.asItem(),
                WareworksItems.WAREHOUSE_REMOTE.asItem());
        if (!shown.equals(expected) || icon != WareworksBlocks.STACKER_CRANE.asItem())
            throw new VisualTestException("unexpected creative tab: icon " + icon + ", items " + shown);
        tabItems = shown;
    }
}
