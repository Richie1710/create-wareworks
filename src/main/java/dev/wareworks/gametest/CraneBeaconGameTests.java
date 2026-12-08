package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneBeaconItem;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.advancements.critereon.BlockPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.AdventureModePredicate;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.ArmorDyeRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The Crane Beacon and the dock's upgrade slot: fitted with a click through the server's real dispatch
 * ({@link ClickingPlayer}, {@code ServerPlayerGameMode#useItemOn}), taken out with a wrench, dropped once when the dock
 * breaks, kept through a save, and carried by a schematic only when it is fitted.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneBeaconGameTests {
    private static final BlockPos DOCK = new BlockPos(3, BASE_Y, 3);
    private static final BlockPos STAND = new BlockPos(3, BASE_Y, 5);
    private static final Direction FACING = Direction.NORTH;
    private static final int BLUE = DyeColor.BLUE.getTextureDiffuseColor() & 0xFFFFFF;

    private CraneBeaconGameTests() {
    }

    /** A survival player's click fits one beacon and uses it up; a second click is refused and uses nothing. */
    @GameTest(template = EMPTY_7X5X7)
    public static void beaconFitsOnceAndIsConsumed(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_BEACON.asStack(3));
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);

        InteractionResult fitted = click(helper, player, sideHit(helper));
        helper.assertTrue(fitted.consumesAction(), "the beacon is fitted: " + fitted);
        helper.assertTrue(WareworksItems.CRANE_BEACON.isIn(dock.beacon()), "the dock holds a beacon: " + dock.beacon());
        helper.assertValueEqual(dock.beacon().getCount(), 1, "exactly one beacon is fitted");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 2, "one beacon was used up");
        ItemCensus.assertEquals(helper, census, "after fitting", player);

        player.told.clear();
        InteractionResult refused = click(helper, player, sideHit(helper));
        helper.assertTrue(refused == InteractionResult.FAIL, "a second beacon is refused: " + refused);
        helper.assertValueEqual(player.getMainHandItem().getCount(), 2, "the refused beacon is kept");
        helper.assertValueEqual(dock.beacon().getCount(), 1, "still one beacon fitted");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_BEACON_ALREADY_FITTED)),
                "the player is told why: " + player.toldKeys());
        ItemCensus.assertEquals(helper, census, "after the refusal", player);
        helper.succeed();
    }

    /** An undyed beacon is industrial yellow; a dyed one has exactly its {@code DYED_COLOR}. */
    @GameTest(template = EMPTY_7X5X7)
    public static void beaconColourIsYellowUnlessDyed(GameTestHelper helper) {
        helper.assertValueEqual(CraneBeaconItem.colorOf(WareworksItems.CRANE_BEACON.asStack()), 0xFFB000,
                "an undyed beacon is industrial yellow");
        helper.assertValueEqual(CraneBeaconItem.colorOf(blueBeacon()), BLUE, "a dyed beacon has its dye");
        ItemStack odd = WareworksItems.CRANE_BEACON.asStack();
        odd.set(DataComponents.DYED_COLOR, new DyedItemColor(0x123456, true));
        helper.assertValueEqual(CraneBeaconItem.colorOf(odd), 0x123456, "any dyed colour is read as it is");
        helper.succeed();
    }

    /**
     * Vanilla's dye recipe ({@code ArmorDyeRecipe}, found through the recipe manager) colours a beacon with a dye: the
     * beacon is in {@code #minecraft:dyeable}.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void vanillaDyeRecipeColoursTheBeacon(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CraftingInput input = CraftingInput.of(2, 1,
                List.of(WareworksItems.CRANE_BEACON.asStack(), new ItemStack(Items.BLUE_DYE)));
        RecipeHolder<CraftingRecipe> recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
                .orElse(null);
        helper.assertTrue(recipe != null, "a crafting recipe takes a beacon and a dye");
        helper.assertTrue(recipe.value() instanceof ArmorDyeRecipe, "it is vanilla's dye recipe: " + recipe.value());
        ItemStack dyed = recipe.value().assemble(input, level.registryAccess());
        helper.assertTrue(WareworksItems.CRANE_BEACON.isIn(dyed), "the result is a beacon: " + dyed);
        helper.assertValueEqual(dyed.getCount(), 1, "one beacon");
        helper.assertValueEqual(CraneBeaconItem.colorOf(dyed), BLUE, "the beacon is blue");
        helper.succeed();
    }

    /** A creative player fits a beacon and keeps the one in hand. */
    @GameTest(template = EMPTY_7X5X7)
    public static void creativeFitConsumesNothing(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setGameMode(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_BEACON.asStack(1));
        helper.assertTrue(click(helper, player, sideHit(helper)).consumesAction(), "the beacon is fitted");
        helper.assertTrue(WareworksItems.CRANE_BEACON.isIn(dock.beacon()), "the dock holds a beacon");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "nothing was used up in creative mode");
        helper.succeed();
    }

    /** A wrench takes a fitted beacon out with its colour, instead of turning the aisle. */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchTakesTheBeaconOutWithItsColour(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, blueBeacon());
        helper.assertTrue(click(helper, player, sideHit(helper)).consumesAction(), "the blue beacon is fitted");
        helper.assertTrue(player.getMainHandItem().isEmpty(), "the hand is empty");
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);

        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        ItemCensus.change(census, ItemKey.of(AllItems.WRENCH.asStack()), 1);
        InteractionResult result = click(helper, player, topHit(helper));
        helper.assertTrue(result.consumesAction(), "the wrench answers: " + result);
        helper.assertTrue(dock.beacon().isEmpty(), "the beacon is out: " + dock.beacon());
        helper.assertValueEqual(facing(helper), FACING, "the aisle did not turn");
        int found = -1;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (WareworksItems.CRANE_BEACON.isIn(stack)) {
                helper.assertTrue(found < 0, "only one beacon came back");
                found = slot;
                helper.assertValueEqual(stack.getCount(), 1, "one beacon came back");
                DyedItemColor colour = stack.get(DataComponents.DYED_COLOR);
                helper.assertTrue(colour != null && colour.rgb() == BLUE, "the beacon keeps its colour: " + colour);
                helper.assertValueEqual(CraneBeaconItem.colorOf(stack), BLUE, "colorOf reads the dye");
            }
        }
        helper.assertTrue(found >= 0, "the beacon went to the player");
        ItemCensus.assertEquals(helper, census, "after the wrench", player);
        helper.succeed();
    }

    /** Without a beacon the wrench turns the aisle as it always did. */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchRotatesAgainWithoutABeacon(GameTestHelper helper) {
        placeDock(helper);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        click(helper, player, topHit(helper));
        helper.assertTrue(facing(helper) != FACING, "the aisle turned: " + facing(helper));
        helper.succeed();
    }

    /** Breaking the dock drops the fitted beacon exactly once, with its colour. */
    @GameTest(template = EMPTY_7X5X7)
    public static void breakingTheDockDropsTheBeaconOnce(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        dock.setBeacon(blueBeacon());
        helper.getLevel().destroyBlock(helper.absolutePos(DOCK), true);
        helper.runAfterDelay(1, () -> {
            int beacons = 0;
            for (ItemEntity entity : helper.getEntities(EntityType.ITEM)) {
                ItemStack stack = entity.getItem();
                if (WareworksItems.CRANE_BEACON.isIn(stack)) {
                    beacons += stack.getCount();
                    helper.assertValueEqual(CraneBeaconItem.colorOf(stack), BLUE, "the dropped beacon keeps its colour");
                }
            }
            helper.assertValueEqual(beacons, 1, "exactly one beacon was dropped");
            helper.succeed();
        });
    }

    /** A sneaking wrench takes the dock away and gives the beacon back once, as its own item. */
    @GameTest(template = EMPTY_7X5X7)
    public static void sneakWrenchReturnsTheBeaconOnce(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        dock.setBeacon(blueBeacon());
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        click(helper, player, sideHit(helper));
        helper.assertBlockNotPresent(WareworksBlocks.STACKER_CRANE.get(), DOCK);
        helper.runAfterDelay(1, () -> {
            helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_BEACON.get()), 1,
                    "the player got the beacon back once");
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.STACKER_CRANE.asItem()), 1,
                    "and the dock");
            for (ItemEntity entity : helper.getEntities(EntityType.ITEM))
                helper.assertFalse(WareworksItems.CRANE_BEACON.isIn(entity.getItem()), "no beacon lies on the floor");
            helper.succeed();
        });
    }

    /** A full save and a load into a new block entity keep the beacon with its colour. */
    @GameTest(template = EMPTY_7X5X7)
    public static void beaconSurvivesSaveAndLoad(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        dock.setBeacon(blueBeacon());
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag saved = dock.saveWithFullMetadata(registries);
        helper.assertTrue(saved.contains(StackerCraneBlockEntity.UPGRADES_TAG), "the save carries the beacon");
        StackerCraneBlockEntity loaded = fresh(helper);
        loaded.loadWithComponents(saved, registries);
        helper.assertTrue(ItemStack.matches(loaded.beacon(), dock.beacon()), "the same beacon: " + loaded.beacon());

        // A save without the key is a dock without a beacon.
        dock.setBeacon(ItemStack.EMPTY);
        CompoundTag empty = dock.saveWithFullMetadata(registries);
        helper.assertFalse(empty.contains(StackerCraneBlockEntity.UPGRADES_TAG), "nothing is written without one");
        loaded.loadWithComponents(empty, registries);
        helper.assertTrue(loaded.beacon().isEmpty(), "a save without a beacon clears it: " + loaded.beacon());
        helper.succeed();
    }

    /**
     * A schematic carries the beacon only when one is fitted and then asks the Schematicannon for exactly that stack;
     * a schematic tag without one leaves the beacon of a dock that already stands alone.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicCarriesTheBeaconOnlyWhenFitted(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        BlockState state = helper.getBlockState(DOCK);

        CompoundTag bare = new CompoundTag();
        dock.writeSafe(bare, registries);
        helper.assertFalse(bare.contains(StackerCraneBlockEntity.UPGRADES_TAG), "no beacon, no key");
        ItemRequirement none = dock.getRequiredItems(state);
        helper.assertTrue(none.getRequiredItems().stream()
                .noneMatch(required -> WareworksItems.CRANE_BEACON.isIn(required.stack)), "no beacon required");

        ItemStack blue = blueBeacon();
        dock.setBeacon(blue);
        CompoundTag fitted = new CompoundTag();
        dock.writeSafe(fitted, registries);
        helper.assertTrue(fitted.contains(StackerCraneBlockEntity.UPGRADES_TAG), "a fitted beacon is written");
        ItemRequirement required = dock.getRequiredItems(state);
        long beacons = required.getRequiredItems().stream()
                .filter(entry -> WareworksItems.CRANE_BEACON.isIn(entry.stack)).count();
        helper.assertValueEqual(beacons, 1L, "one beacon is required");
        ItemRequirement.StackRequirement entry = required.getRequiredItems().stream()
                .filter(e -> WareworksItems.CRANE_BEACON.isIn(e.stack)).findFirst().orElseThrow();
        helper.assertTrue(entry instanceof ItemRequirement.StrictNbtStackRequirement, "the colour must match");
        helper.assertTrue(entry.matches(blue), "the blue beacon satisfies it");
        helper.assertFalse(entry.matches(WareworksItems.CRANE_BEACON.asStack()), "an undyed one does not");
        helper.assertValueEqual(required.getRequiredItems().size(), none.getRequiredItems().size() + 1,
                "nothing else is added");

        // A fresh dock printed from the schematic gets the beacon.
        StackerCraneBlockEntity printed = fresh(helper);
        printed.loadWithComponents(fitted, registries);
        helper.assertTrue(ItemStack.matches(printed.beacon(), blue), "the printed dock has the beacon");

        // A schematic without the key, printed onto a standing dock, leaves its beacon alone.
        dock.loadWithComponents(bare, registries);
        helper.assertTrue(ItemStack.matches(dock.beacon(), blue), "the standing dock keeps its beacon");

        // A schematic with its own beacon, printed onto a dock that has another one: that one drops, nothing vanishes.
        dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
        dock.loadWithComponents(fitted, registries);
        helper.assertTrue(ItemStack.matches(dock.beacon(), blue), "the printed beacon is fitted");
        long dropped = helper.getEntities(EntityType.ITEM).stream()
                .filter(item -> ItemStack.matches(item.getItem(), WareworksItems.CRANE_BEACON.asStack())).count();
        helper.assertValueEqual(dropped, 1L, "the undyed beacon dropped");
        helper.succeed();
    }

    /**
     * An adventure player may not change a dock: a beacon that may be placed on the dock but carries no breaking rights
     * is refused with the action bar line and kept. (A beacon without {@code can_place_on} never reaches the item:
     * NeoForge passes it before {@code onItemUseFirst}.)
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void beaconRefusedWhereThePlayerMayNotBuild(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setGameMode(GameType.ADVENTURE);
        ItemStack placing = WareworksItems.CRANE_BEACON.asStack();
        placing.set(DataComponents.CAN_PLACE_ON, new AdventureModePredicate(List.of(BlockPredicate.Builder.block()
                .of(WareworksBlocks.STACKER_CRANE.get()).build()), true));
        player.setItemInHand(InteractionHand.MAIN_HAND, placing);
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);
        InteractionResult refused = click(helper, player, sideHit(helper));
        helper.assertTrue(refused == InteractionResult.FAIL, "the beacon is refused: " + refused);
        helper.assertTrue(dock.beacon().isEmpty(), "nothing is fitted: " + dock.beacon());
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the beacon is kept");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED)),
                "the player is told why: " + player.toldKeys());
        ItemCensus.assertEquals(helper, census, "after the refusal", player);
        helper.succeed();
    }

    /**
     * A claim mod or a logger cancels the place event the beacon posts, as for a rack upgrade kit: nothing is fitted,
     * the beacon is kept and the player is told why.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void beaconFitRefusedWhenThePlaceEventIsCancelled(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_BEACON.asStack());
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);
        InteractionResult refused;
        Consumer<BlockEvent.EntityPlaceEvent> claim = claimOnDock(helper);
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
        try {
            refused = click(helper, player, sideHit(helper));
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertTrue(refused == InteractionResult.FAIL, "the beacon is refused: " + refused);
        helper.assertTrue(dock.beacon().isEmpty(), "nothing is fitted: " + dock.beacon());
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the beacon is kept");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED)),
                "the player is told why: " + player.toldKeys());
        ItemCensus.assertEquals(helper, census, "after the refusal", player);
        helper.succeed();
    }

    /**
     * Taking the beacon out with a plain wrench passes the same checks as fitting it: when another mod cancels the
     * place event, the beacon stays in the dock with its colour, the player gets nothing and is told why, and the
     * aisle does not turn.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchTakeOutRefusedWhenThePlaceEventIsCancelled(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ItemStack blue = blueBeacon();
        dock.setBeacon(blue);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);
        InteractionResult refused;
        Consumer<BlockEvent.EntityPlaceEvent> claim = claimOnDock(helper);
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
        try {
            refused = click(helper, player, topHit(helper));
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertTrue(refused == InteractionResult.FAIL, "the take-out is refused: " + refused);
        helper.assertTrue(ItemStack.matches(dock.beacon(), blue), "the beacon stays in the dock: " + dock.beacon());
        helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_BEACON.get()), 0,
                "the player got no beacon");
        helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "nothing was dropped");
        helper.assertValueEqual(facing(helper), FACING, "the aisle did not turn");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED)),
                "the player is told why: " + player.toldKeys());
        ItemCensus.assertEquals(helper, census, "after the refused take-out", player);
        helper.succeed();
    }

    /**
     * A sneaking wrench whose break another mod cancels leaves the dock standing: the beacon stays in its slot, the
     * player gets nothing, nothing is dropped.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void sneakWrenchKeepsTheBeaconWhenTheBreakIsCancelled(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        ItemStack blue = blueBeacon();
        dock.setBeacon(blue);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);
        BlockPos absolute = helper.absolutePos(DOCK);
        Consumer<BlockEvent.BreakEvent> claim = event -> {
            if (event.getPos().equals(absolute))
                event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, claim);
        try {
            click(helper, player, sideHit(helper));
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertBlockPresent(WareworksBlocks.STACKER_CRANE.get(), DOCK);
        helper.assertTrue(helper.getBlockEntity(DOCK) == dock, "the same dock stands");
        helper.assertTrue(ItemStack.matches(dock.beacon(), blue), "the beacon is back in its slot: " + dock.beacon());
        helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_BEACON.get()), 0,
                "the player got no beacon");
        helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "nothing was dropped");
        ItemCensus.assertEquals(helper, census, "after the cancelled break", player);
        helper.succeed();
    }

    /** A client packet without the key means nothing is fitted: it clears a beacon the client had. */
    @GameTest(template = EMPTY_7X5X7)
    public static void clientPacketWithoutUpgradesClearsTheBeacon(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        dock.setBeacon(blueBeacon());
        CompoundTag withBeacon = dock.getUpdateTag(registries);
        helper.assertTrue(withBeacon.contains(StackerCraneBlockEntity.UPGRADES_TAG), "the packet carries the beacon");
        StackerCraneBlockEntity client = fresh(helper);
        client.handleUpdateTag(withBeacon, registries);
        helper.assertTrue(ItemStack.matches(client.beacon(), dock.beacon()), "the client sees the beacon");

        dock.setBeacon(ItemStack.EMPTY);
        CompoundTag without = dock.getUpdateTag(registries);
        helper.assertFalse(without.contains(StackerCraneBlockEntity.UPGRADES_TAG), "no key without a beacon");
        client.handleUpdateTag(without, registries);
        helper.assertTrue(client.beacon().isEmpty(), "the packet without the key cleared it: " + client.beacon());
        helper.succeed();
    }

    /** {@code clearContent} (commands that copy or delete the block entity) empties the slot, and nothing drops. */
    @GameTest(template = EMPTY_7X5X7)
    public static void clearContentEmptiesTheSlotWithoutADrop(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper);
        dock.setBeacon(blueBeacon());
        dock.clearContent();
        helper.assertTrue(dock.beacon().isEmpty(), "the slot is empty: " + dock.beacon());
        helper.setBlock(DOCK, Blocks.AIR);
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "nothing was dropped");
            helper.succeed();
        });
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    private static StackerCraneBlockEntity placeDock(GameTestHelper helper) {
        helper.setBlock(DOCK, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, FACING));
        if (!(helper.getBlockEntity(DOCK) instanceof StackerCraneBlockEntity dock)) {
            helper.fail("no dock at " + DOCK, DOCK);
            throw new IllegalStateException("unreachable");
        }
        return dock;
    }

    /** A claim on the dock's position: cancels every place event there. */
    private static Consumer<BlockEvent.EntityPlaceEvent> claimOnDock(GameTestHelper helper) {
        BlockPos absolute = helper.absolutePos(DOCK);
        return event -> {
            if (event.getPos().equals(absolute))
                event.setCanceled(true);
        };
    }

    private static StackerCraneBlockEntity fresh(GameTestHelper helper) {
        return new StackerCraneBlockEntity(WareworksBlockEntityTypes.STACKER_CRANE.get(), helper.absolutePos(DOCK),
                helper.getBlockState(DOCK));
    }

    private static ItemStack blueBeacon() {
        ItemStack stack = WareworksItems.CRANE_BEACON.asStack();
        stack.set(DataComponents.DYED_COLOR, new DyedItemColor(BLUE, true));
        return stack;
    }

    private static Direction facing(GameTestHelper helper) {
        return helper.getBlockState(DOCK).getValue(HorizontalKineticBlock.HORIZONTAL_FACING);
    }

    /** A hit on the dock's south face, away from the mast height value box on top. */
    private static BlockHitResult sideHit(GameTestHelper helper) {
        BlockPos absolute = helper.absolutePos(DOCK);
        return new BlockHitResult(Vec3.atCenterOf(absolute).add(0, -0.4, 0.5), Direction.SOUTH, absolute, false);
    }

    /** A hit on the centre of the dock's top face, as {@code AisleFixture#wrenchTopFace} turns a dock. */
    private static BlockHitResult topHit(GameTestHelper helper) {
        BlockPos absolute = helper.absolutePos(DOCK);
        return new BlockHitResult(Vec3.atCenterOf(absolute).add(0, 0.5, 0), Direction.UP, absolute, false);
    }

    private static InteractionResult click(GameTestHelper helper, ClickingPlayer player, BlockHitResult hit) {
        return player.gameMode.useItemOn(player, helper.getLevel(), player.getItemInHand(InteractionHand.MAIN_HAND),
                InteractionHand.MAIN_HAND, hit);
    }
}
