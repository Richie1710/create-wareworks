package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.equipment.clipboard.ClipboardContent;
import com.simibubi.create.content.equipment.clipboard.ClipboardEntry;
import com.simibubi.create.content.equipment.clipboard.ClipboardOverrides.ClipboardType;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskBlock;
import dev.wareworks.content.listdesk.ListDeskBlockEntity;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The List Desk as a block (issue #59, spec §5.1, §5.8, §5.9): no item capability, a list that is lost on a break while
 * the clipboard in its slot drops, a sneak-wrench that gives the desk to the player and the clipboard to the floor,
 * {@code Clearable} without a drop, and a save that keeps list and clipboard while a schematic and a client packet
 * carry no clipboard.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class ListDeskGameTests {
    private static final double DROP_RADIUS = 2.0;
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey GLASS = ItemKey.of(Items.GLASS);
    private static final int IRON_AMOUNT = 64;
    private static final int GLASS_AMOUNT = 32;

    private ListDeskGameTests() {
    }

    /**
     * Breaking a desk drops a plain desk and the clipboard in its slot and nothing else: the list is gone, and the
     * desk item carries no data. A sneak-wrench gives the desk to the player and leaves the clipboard on the floor;
     * {@code clearContent} empties the slot without a drop.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskBreakDropsOnlyTheClipboard(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        helper.assertTrue(helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(pos),
                null) == null, "a list desk must expose no item capability at all");
        ItemStack clipboard = clipboard(entry(IRON, false));
        fill(desk, clipboard);
        helper.assertTrue(desk.clipboardSlot().getSlotLimit(0) == 1, "the slot holds one clipboard");
        helper.assertFalse(desk.clipboardSlot().isItemValid(0, new ItemStack(Items.IRON_INGOT)),
                "the slot takes clipboards only");

        // A real break: Level#destroyBlock reaches IBE.onRemove and so ListDeskBlockEntity#destroy.
        helper.assertTrue(helper.getLevel().destroyBlock(helper.absolutePos(pos), true), "the desk is broken");
        helper.assertValueEqual(ItemCensus.take(helper),
                ItemCensus.of(ItemKey.of(WareworksBlocks.LIST_DESK.asItem()), 1L, ItemKey.of(clipboard), 1L),
                "a broken desk drops itself and its clipboard, nothing else");
        for (ItemEntity dropped : helper.getEntities(EntityType.ITEM)) {
            ItemStack stack = dropped.getItem();
            if (stack.is(WareworksBlocks.LIST_DESK.asItem()))
                helper.assertTrue(!stack.has(DataComponents.CUSTOM_DATA)
                        && !stack.has(DataComponents.BLOCK_ENTITY_DATA),
                        "the dropped desk carries nothing of its list: " + stack.getComponents());
        }
        helper.assertTrue(placeDesk(helper, pos).list().isEmpty(), "a desk placed again starts with an empty list");
        helper.killAllEntitiesOfClass(ItemEntity.class);
        helper.setBlock(pos, Blocks.AIR);

        // A sneak-wrench by a survival player: the desk into the inventory, the clipboard onto the floor.
        BlockPos wrenched = new BlockPos(1, BASE_Y, 1);
        ListDeskBlockEntity second = placeDesk(helper, wrenched);
        fill(second, clipboard);
        ClickingPlayer player = ClickingPlayer.at(helper, new BlockPos(1, BASE_Y, 3));
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        BlockState state = helper.getBlockState(wrenched);
        ((ListDeskBlock) state.getBlock()).onSneakWrenched(state, context(helper, player, wrenched));
        helper.assertBlockPresent(Blocks.AIR, wrenched);
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.LIST_DESK.asItem()), 1,
                "the player holds the desk");
        helper.assertItemEntityPresent(AllBlocks.CLIPBOARD.asItem(), wrenched, DROP_RADIUS);
        helper.assertValueEqual(ItemCensus.take(helper, player),
                ItemCensus.of(ItemKey.of(WareworksBlocks.LIST_DESK.asItem()), 1L, ItemKey.of(clipboard), 1L,
                        ItemKey.of(AllItems.WRENCH.asStack()), 1L),
                "a sneak-wrenched desk: the desk with the player, the clipboard on the floor");
        helper.killAllEntitiesOfClass(ItemEntity.class);

        // Clearable (commands, structures): the slot is emptied and nothing drops.
        BlockPos cleared = new BlockPos(5, BASE_Y, 5);
        ListDeskBlockEntity third = placeDesk(helper, cleared);
        fill(third, clipboard);
        third.clearContent();
        helper.assertTrue(third.clipboard().isEmpty(), "clearContent empties the slot");
        helper.assertTrue(third.clipboardSlot().getStackInSlot(0).isEmpty(), "and the slot reads empty");
        AABB around = new AABB(helper.absolutePos(cleared)).inflate(DROP_RADIUS);
        helper.assertTrue(helper.getLevel().getEntities(EntityType.ITEM, around, entity -> true).isEmpty(),
                "clearContent drops nothing");
        helper.succeed();
    }

    /**
     * A save keeps the list and the clipboard; a schematic ({@code writeSafe}) carries the list and never the clipboard,
     * and its print over a standing desk keeps that desk's clipboard; a client packet carries neither; an empty desk
     * hands a print nothing.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskSavesItsListButNeverPrintsItsClipboard(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        desk.list().add(IRON);
        desk.list().setAmount(0, IRON, IRON_AMOUNT);
        desk.list().add(GLASS);
        desk.list().setAmount(1, GLASS, GLASS_AMOUNT);
        ItemStack clipboard = clipboard(entry(IRON, false), entry(GLASS, true));
        desk.clipboardSlot().setStackInSlot(0, clipboard.copy());
        List<DeskLine<ItemKey>> lines = desk.list().lines();
        helper.assertValueEqual(lines, List.of(new DeskLine<>(IRON, IRON_AMOUNT), new DeskLine<>(GLASS, GLASS_AMOUNT)),
                "the list as written");

        CompoundTag saved = desk.saveWithFullMetadata(helper.getLevel().registryAccess());
        helper.assertTrue(saved.contains(ListDeskBlockEntity.LINES_TAG), "a save writes the list");
        helper.assertTrue(saved.contains(ListDeskBlockEntity.CLIPBOARD_TAG), "a save writes the clipboard slot");
        ListDeskBlockEntity copy = loadCopy(helper, desk, saved);
        helper.assertValueEqual(copy.list().lines(), lines, "the list after a save");
        helper.assertTrue(ItemStack.matches(copy.clipboard(), clipboard), "the clipboard after a save");

        CompoundTag safe = new CompoundTag();
        desk.writeSafe(safe, helper.getLevel().registryAccess());
        helper.assertTrue(safe.contains(ListDeskBlockEntity.LINES_TAG), "a schematic carries the list");
        helper.assertFalse(safe.contains(ListDeskBlockEntity.CLIPBOARD_TAG), "a schematic never carries the clipboard");
        desk.loadWithComponents(safe, helper.getLevel().registryAccess());
        helper.assertTrue(ItemStack.matches(desk.clipboard(), clipboard),
                "a print over a standing desk keeps that desk's clipboard");
        helper.assertValueEqual(desk.list().lines(), lines, "and gives it the printed list");

        CompoundTag update = desk.getUpdateTag(helper.getLevel().registryAccess());
        helper.assertFalse(update.contains(ListDeskBlockEntity.LINES_TAG), "a client packet carries no list");
        helper.assertFalse(update.contains(ListDeskBlockEntity.CLIPBOARD_TAG), "a client packet carries no clipboard");

        BlockPos emptyPos = new BlockPos(1, BASE_Y, 1);
        ListDeskBlockEntity empty = placeDesk(helper, emptyPos);
        CompoundTag emptySafe = new CompoundTag();
        empty.writeSafe(emptySafe, helper.getLevel().registryAccess());
        helper.assertTrue(emptySafe.isEmpty(), "an empty desk hands a print nothing: " + emptySafe);
        helper.succeed();
    }

    // --- helpers -----------------------------------------------------------------------------------------------------

    private static ListDeskBlockEntity placeDesk(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, WareworksBlocks.LIST_DESK.getDefaultState().setValue(ListDeskBlock.FACING,
                Direction.NORTH));
        return deskAt(helper, pos);
    }

    private static ListDeskBlockEntity deskAt(GameTestHelper helper, BlockPos pos) {
        ListDeskBlockEntity be = WareworksBlockEntityTypes.LIST_DESK.getNullable(helper.getLevel(),
                helper.absolutePos(pos));
        if (be == null)
            helper.fail("missing list desk block entity", pos);
        return be;
    }

    /** A list of 64 iron and {@code clipboard} in the slot. */
    private static void fill(ListDeskBlockEntity desk, ItemStack clipboard) {
        desk.list().add(IRON);
        desk.list().setAmount(0, IRON, IRON_AMOUNT);
        desk.clipboardSlot().setStackInSlot(0, clipboard.copy());
    }

    private static ListDeskBlockEntity loadCopy(GameTestHelper helper, ListDeskBlockEntity live, CompoundTag tag) {
        BlockEntity loaded = BlockEntity.loadStatic(live.getBlockPos(), live.getBlockState(), tag,
                helper.getLevel().registryAccess());
        if (!(loaded instanceof ListDeskBlockEntity desk)) {
            helper.fail("a saved desk must load again as one");
            return live;
        }
        return desk;
    }

    private static UseOnContext context(GameTestHelper helper, ClickingPlayer player, BlockPos pos) {
        BlockPos absolute = helper.absolutePos(pos);
        Vec3 hit = Vec3.atCenterOf(absolute).add(0.0, 0.5, 0.0);
        return new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, Direction.UP, absolute, false));
    }

    /** One entry of a hand-written clipboard, ticked off or not. */
    private static ClipboardEntry entry(ItemKey key, boolean checked) {
        return new ClipboardEntry(checked, Component.literal(BuiltInRegistries.ITEM.getKey(key.getItem()).getPath()))
                .displayItem(key.toStack(), 1);
    }

    /** A written clipboard with {@code entries} on one page, the shape the Schematicannon writes. */
    private static ItemStack clipboard(ClipboardEntry... entries) {
        ItemStack stack = AllBlocks.CLIPBOARD.asStack();
        stack.set(AllDataComponents.CLIPBOARD_CONTENT,
                new ClipboardContent(ClipboardType.WRITTEN, List.of(List.of(entries)), true));
        return stack;
    }
}
