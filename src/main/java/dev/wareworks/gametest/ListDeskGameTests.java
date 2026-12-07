package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.equipment.clipboard.ClipboardContent;
import com.simibubi.create.content.equipment.clipboard.ClipboardEntry;
import com.simibubi.create.content.equipment.clipboard.ClipboardOverrides.ClipboardType;
import com.simibubi.create.content.schematics.cannon.MaterialChecklist;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ClipboardList;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskAction;
import dev.wareworks.content.listdesk.ListDeskBlock;
import dev.wareworks.content.listdesk.ListDeskBlockEntity;
import dev.wareworks.content.listdesk.ListDeskClipboard;
import dev.wareworks.content.listdesk.ListDeskMenu;
import dev.wareworks.content.listdesk.ListDeskStatus;
import dev.wareworks.content.station.WarehouseOptimizerBlock;
import dev.wareworks.content.station.WarehouseOptimizerBlockEntity;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.DeskList;
import dev.wareworks.core.listdesk.DeskSync;
import dev.wareworks.core.listdesk.ListDeskLimits;
import dev.wareworks.core.terminal.ListEntry;
import dev.wareworks.network.ListDeskActionPayload;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * The List Desk (issue #59, spec §5.1, §5.3 to §5.9, §6): as a block (no item capability, a list lost on a break while
 * the clipboard drops, saves that keep the list and never print the clipboard), and through its menu: every action
 * validated on the server, clipboards written in the Schematicannon's format and read back, foreign and hostile
 * clipboards bounded, and every change pushed to every open screen.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class ListDeskGameTests {
    private static final double DROP_RADIUS = 2.0;
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey GLASS = ItemKey.of(Items.GLASS);
    private static final ItemKey TORCH = ItemKey.of(Items.TORCH);
    private static final ItemKey PEARL = ItemKey.of(Items.ENDER_PEARL);
    private static final ItemKey COBBLE = ItemKey.of(Items.COBBLESTONE);
    private static final ItemKey STONE = ItemKey.of(Items.STONE);
    private static final ItemKey LOG = ItemKey.of(Items.OAK_LOG);
    private static final ItemKey DIAMOND = ItemKey.of(Items.DIAMOND);
    private static final int IRON_AMOUNT = 64;
    private static final int GLASS_AMOUNT = 32;
    private static final int OTHER_CONTAINER_ID = 9999;
    /** A string that costs a ghost more than its 2 KiB (owner's decision 2026-12-07). */
    private static final int OVERSIZED_CHARS = 2_000;
    /** A string that keeps a ghost below 2 KiB but fills the 128 KiB list in a few dozen entries. */
    private static final int LARGE_CHARS = 1_400;
    /** A CJK character: three bytes of UTF-8, three bytes of a client's NBT read. */
    private static final String CJK = "\u5009";
    private static final int MOVED_AWAY = 10;
    private static final int MANY_ITEMS = 130;
    private static final int HALF_OF_TOO_MUCH = 600_000;

    private ListDeskGameTests() {
    }

    // --- the block -----------------------------------------------------------------------------------------------

    /**
     * Breaking a desk drops a plain desk and the clipboard in its slot and nothing else: the list is gone, and the
     * desk item carries no data, so a desk placed from it starts empty. A sneak-wrench gives the desk to the player
     * and leaves the clipboard on the floor; {@code clearContent} empties the slot without a drop.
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
        ItemStack droppedDesk = ItemStack.EMPTY;
        for (ItemEntity dropped : helper.getEntities(EntityType.ITEM)) {
            ItemStack stack = dropped.getItem();
            if (stack.is(WareworksBlocks.LIST_DESK.asItem())) {
                helper.assertTrue(!stack.has(DataComponents.CUSTOM_DATA)
                        && !stack.has(DataComponents.BLOCK_ENTITY_DATA),
                        "the dropped desk carries nothing of its list: " + stack.getComponents());
                droppedDesk = stack.copy();
            }
        }
        helper.killAllEntitiesOfClass(ItemEntity.class);
        // Placed again from the very item that dropped, as a player would: the list does not come back.
        ClickingPlayer placer = ClickingPlayer.at(helper, new BlockPos(3, BASE_Y, 5));
        placer.setItemInHand(InteractionHand.MAIN_HAND, droppedDesk);
        BlockPos below = pos.below();
        BlockHitResult onFloor = new BlockHitResult(Vec3.atCenterOf(helper.absolutePos(below)).add(0.0, 0.5, 0.0),
                Direction.UP, helper.absolutePos(below), false);
        ((BlockItem) droppedDesk.getItem()).place(new BlockPlaceContext(
                new UseOnContext(placer, InteractionHand.MAIN_HAND, onFloor)));
        helper.assertTrue(deskAt(helper, pos).list().isEmpty(), "a desk placed from the dropped item has no list");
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
        // The standing desk the print lands on holds another list and another clipboard.
        desk.list().replace(List.of(new DeskLine<>(DIAMOND, 3)));
        ItemStack standingClipboard = clipboard(entry(DIAMOND, false));
        desk.clipboardSlot().setStackInSlot(0, standingClipboard.copy());
        desk.loadWithComponents(safe, helper.getLevel().registryAccess());
        helper.assertTrue(ItemStack.matches(desk.clipboard(), standingClipboard),
                "a print over a standing desk keeps that desk's clipboard");
        helper.assertValueEqual(desk.list().lines(), lines, "and replaces its list with the printed one");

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

    /**
     * The list through Create's own schematic code (spec §5.8): Schematic and Quill's instant upload saves on the
     * server and carries the list, never the clipboard, both into a fresh print and over a standing desk. An ordinary
     * save is taken on the client, whose desk never holds the list (the client packet carries none), so its file holds
     * an empty list: a desk printed fresh from it is empty, and a print from it over a standing desk leaves that desk's
     * list and clipboard alone.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskListTravelsOnlyInTheInstantUpload(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        BlockPos source = new BlockPos(1, BASE_Y, 1);
        BlockPos freshCopy = new BlockPos(5, BASE_Y, 1);
        BlockPos standingPos = new BlockPos(1, BASE_Y, 5);
        BlockPos clientCopy = new BlockPos(5, BASE_Y, 5);
        ListDeskBlockEntity desk = placeDesk(helper, source);
        desk.list().add(IRON);
        desk.list().setAmount(0, IRON, IRON_AMOUNT);
        desk.list().add(GLASS);
        desk.list().setAmount(1, GLASS, GLASS_AMOUNT);
        desk.clipboardSlot().setStackInSlot(0, clipboard(entry(IRON, false)));
        List<DeskLine<ItemKey>> lines = desk.list().lines();

        String server = SchematicPrint.save(helper, "list_desk", source, source);
        SchematicPrint.print(helper, server, freshCopy, false);
        ListDeskBlockEntity fresh = deskAt(helper, freshCopy);
        helper.assertValueEqual(fresh.list().lines(), lines, "a print from the instant upload carries the list");
        helper.assertTrue(fresh.clipboard().isEmpty(), "and never the clipboard");

        ListDeskBlockEntity standing = placeDesk(helper, standingPos);
        List<DeskLine<ItemKey>> standingLines = List.of(new DeskLine<>(DIAMOND, 3));
        standing.list().replace(standingLines);
        ItemStack standingClipboard = clipboard(entry(DIAMOND, false));
        standing.clipboardSlot().setStackInSlot(0, standingClipboard.copy());
        SchematicPrint.print(helper, server, standingPos, true);
        helper.assertValueEqual(standing.list().lines(), lines,
                "a print from the instant upload over a standing desk replaces its list");
        helper.assertTrue(ItemStack.matches(standing.clipboard(), standingClipboard), "and keeps its clipboard");

        // What the client level holds: no list (never sent) and an empty slot (the client packet carries none).
        String client = SchematicPrint.rewrite(helper, server, "list_desk_client", data -> {
            data.put(ListDeskBlockEntity.LINES_TAG, new ListTag());
            data.put(ListDeskBlockEntity.CLIPBOARD_TAG, new ItemStackHandler(1).serializeNBT(registries));
        });
        SchematicPrint.print(helper, client, clientCopy, false);
        helper.assertTrue(deskAt(helper, clientCopy).list().isEmpty(),
                "a desk printed from an ordinary, client-side save has no list");
        standing.list().replace(standingLines);
        SchematicPrint.print(helper, client, standingPos, true);
        helper.assertValueEqual(standing.list().lines(), standingLines,
                "a print from a client-side save over a standing desk leaves its list");
        helper.assertTrue(ItemStack.matches(standing.clipboard(), standingClipboard), "and its clipboard");
        helper.succeed();
    }

    // --- the menu ------------------------------------------------------------------------------------------------

    /**
     * The menu and every check of {@code ListDeskMenu#submit} (spec §5.8): the clipboard slot, the line edits with
     * their refusals and clamps, Clear as one action, hostile payloads, the budget of 8 actions per tick, reach, and an
     * action payload carrying an empty stack, which must decode to "no key" instead of disconnecting the sender.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskBlockAndMenu(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        int id = menu.containerId;
        helper.startSequence().thenExecute(() -> {
            Slot slot = menu.getSlot(0);
            helper.assertTrue(slot.mayPlace(AllBlocks.CLIPBOARD.asStack()), "the slot takes a Create clipboard");
            helper.assertFalse(slot.mayPlace(new ItemStack(Items.IRON_INGOT)), "and no iron ingot");
            ItemStack rest = slot.safeInsert(AllBlocks.CLIPBOARD.asStack(2));
            helper.assertValueEqual(slot.getItem().getCount(), 1, "one clipboard goes into the slot");
            helper.assertValueEqual(rest.getCount(), 1, "the second stays on the cursor");
            desk.clipboardSlot().setStackInSlot(0, ItemStack.EMPTY);

            helper.assertValueEqual(add(player, id, IRON), Optional.of(true), "iron is listed");
            helper.assertValueEqual(desk.list().lines(), List.of(new DeskLine<>(IRON, 1)), "with amount 1");
            helper.assertValueEqual(add(player, id, IRON), Optional.of(false), "iron is listed once only");
            assertStatus(helper, menu, ListDeskStatus.Kind.ALREADY_LISTED, "the duplicate is named");
            amount(player, id, 0, IRON, 0);
            helper.assertValueEqual(desk.list().lines().get(0).amount(), 1, "amount 0 is clamped to 1");
            amount(player, id, 0, IRON, 2_000_000);
            helper.assertValueEqual(desk.list().lines().get(0).amount(), ListDeskLimits.MAX_AMOUNT,
                    "2 000 000 is clamped to 1 000 000");
            helper.assertValueEqual(replace(player, id, 0, IRON, GLASS), Optional.of(true), "the ghost is replaced");
            helper.assertValueEqual(desk.list().lines(), List.of(new DeskLine<>(GLASS, 1)),
                    "a new ghost starts at amount 1");
            add(player, id, IRON);
            helper.assertValueEqual(replace(player, id, 1, IRON, GLASS), Optional.of(false),
                    "glass stands at line 0 already");
            assertStatus(helper, menu, ListDeskStatus.Kind.ALREADY_LISTED, "and is named");
            helper.assertValueEqual(remove(player, id, 1, IRON), Optional.of(true), "line 1 is removed");
            helper.assertTrue(remove(player, id, 0, GLASS).isEmpty(), "the ninth action in a tick is dropped");
        }).thenIdle(1).thenExecute(() -> {
            helper.assertValueEqual(remove(player, id, 0, GLASS), Optional.of(true), "line 0 is removed");
            helper.assertTrue(desk.list().isEmpty(), "the list is empty");
        }).thenIdle(1).thenExecute(() -> {
            for (ItemKey key : List.of(IRON, GLASS, TORCH, PEARL, COBBLE))
                desk.list().add(key);
            helper.assertValueEqual(ListDeskMenu.submit(player, id, ListDeskAction.CLEAR, 0, Optional.empty(), 0),
                    Optional.of(true), "Clear empties a list of five");
            assertStatus(helper, menu, ListDeskStatus.Kind.CLEARED, "and says so");
            helper.assertTrue(desk.list().isEmpty(), "the list is empty");
            List<ItemKey> seven = List.of(IRON, GLASS, TORCH, PEARL, COBBLE, STONE, LOG);
            for (ItemKey key : seven)
                helper.assertValueEqual(add(player, id, key), Optional.of(true), "Clear cost one action: " + key);
            helper.assertTrue(add(player, id, DIAMOND).isEmpty(), "and the budget is spent after eight");
        }).thenIdle(1).thenExecute(() -> {
            List<DeskLine<ItemKey>> before = desk.list().lines();
            helper.assertTrue(add(player, OTHER_CONTAINER_ID, DIAMOND).isEmpty(), "another menu id");
            helper.assertTrue(add(null, id, DIAMOND).isEmpty(), "no player");
            helper.assertTrue(add(playerAt(helper, pos), id, DIAMOND).isEmpty(), "another player's menu");
            int size = desk.list().size();
            for (int index : new int[] {-1, ListDeskLimits.MAX_ENTRIES, size})
                helper.assertValueEqual(replace(player, id, index, IRON, DIAMOND), Optional.of(false),
                        "no line at index " + index);
            helper.assertValueEqual(ListDeskMenu.submit(player, id, ListDeskAction.SET_ITEM, 0, Optional.of(DIAMOND),
                    0), Optional.of(false), "a replace without the key the screen saw");
            helper.assertValueEqual(remove(player, id, -1, IRON), Optional.of(false), "no line at -1 to remove");
            helper.assertValueEqual(ListDeskMenu.submit(player, id, ListDeskAction.ADD_ITEM, 0, Optional.empty(), 0),
                    Optional.of(false), "an add without a key");
            helper.assertValueEqual(desk.list().lines(), before, "none of it changed the list");
            assertActionPayloadDecodesAnEmptyStack(helper);
        }).thenIdle(1).thenExecute(() -> {
            for (int i = 0; i < ListDeskLimits.MAX_ACTIONS_PER_TICK; i++)
                helper.assertTrue(amount(player, id, 0, IRON, 2 + i).isPresent(), "amount action " + i);
            helper.assertTrue(amount(player, id, 0, IRON, 100).isEmpty(), "the ninth action in a fresh tick");
            helper.assertValueEqual(desk.list().lines().get(0).amount(), 1 + ListDeskLimits.MAX_ACTIONS_PER_TICK,
                    "the eighth amount stands");
        }).thenIdle(1).thenExecute(() -> {
            List<DeskLine<ItemKey>> before = desk.list().lines();
            Vec3 away = Vec3.atCenterOf(helper.absolutePos(pos)).add(MOVED_AWAY, 0.0, 0.0);
            player.moveTo(away.x, away.y, away.z);
            helper.assertValueEqual(add(player, id, DIAMOND), Optional.of(false), "out of reach");
            helper.assertValueEqual(desk.list().lines(), before, "the list is unchanged");
        }).thenSucceed();
    }

    /**
     * A written clipboard is the Schematicannon's: 7 entries a page and an unticked {@code ">>>"}, icons of count 1,
     * the amount in {@code itemAmount} and in a text that is never blank and never carries a click event, type
     * {@code WRITTEN}, read-only, page 0; the copied values and the name survive, and the old stack is not touched.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskWritesTheCannonsFormat(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        List<DeskLine<ItemKey>> lines = List.of(new DeskLine<>(IRON, 64), new DeskLine<>(GLASS, 32),
                new DeskLine<>(TORCH, 16), new DeskLine<>(PEARL, 16), new DeskLine<>(COBBLE, 1),
                new DeskLine<>(STONE, 2), new DeskLine<>(LOG, 3), new DeskLine<>(DIAMOND, 4));
        desk.list().replace(lines);
        CompoundTag copied = new CompoundTag();
        copied.putInt("Test", 1);
        ItemStack before = AllBlocks.CLIPBOARD.asStack();
        before.set(AllDataComponents.CLIPBOARD_CONTENT, ClipboardContent.EMPTY.setCopiedValues(copied));
        before.set(DataComponents.CUSTOM_NAME, Component.literal("My list"));
        ItemStack beforeCopy = before.copy();
        desk.clipboardSlot().setStackInSlot(0, before);
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);

        helper.assertValueEqual(ListDeskMenu.submit(player, menu.containerId, ListDeskAction.WRITE, 0,
                Optional.empty(), 0), Optional.of(true), "a fresh clipboard is written at once");
        assertStatus(helper, menu, ListDeskStatus.Kind.WRITTEN, "the window says it was written");
        helper.assertValueEqual(menu.status().count(), lines.size(), "with the number of entries");
        ItemStack written = desk.clipboard();

        List<DeskLine<ItemKey>> read = new ArrayList<>();
        for (ListEntry<ItemKey> entry : ClipboardList.read(written))
            if (entry.orderable())
                read.add(new DeskLine<>(entry.key().orElseThrow(), entry.amount()));
        helper.assertValueEqual(read, lines, "a terminal reads the desk's lines in order");

        ClipboardContent content = written.get(AllDataComponents.CLIPBOARD_CONTENT);
        helper.assertTrue(content != null, "the clipboard carries content");
        List<Integer> pageSizes = content.pages().stream().map(List::size).toList();
        helper.assertValueEqual(pageSizes, List.of(ListDeskLimits.ENTRIES_PER_PAGE + 1, 1),
                "7 entries and a separator, then the last entry");
        ClipboardEntry separator = content.pages().get(0).get(ListDeskLimits.ENTRIES_PER_PAGE);
        helper.assertTrue(separator.icon.isEmpty(), "the separator has no icon");
        helper.assertValueEqual(separator.text.getString(), ">>>", "the separator reads >>>");
        helper.assertFalse(separator.checked, "and is not ticked");
        ClipboardEntry pearl = null;
        ClipboardEntry iron = null;
        for (List<ClipboardEntry> page : content.pages()) {
            for (ClipboardEntry entry : page) {
                helper.assertFalse(entry.text.getString().isBlank(), "no entry text is blank");
                helper.assertFalse(hasClickEvent(entry.text), "no entry text carries a click event: " + entry.text);
                if (entry.icon.isEmpty())
                    continue;
                helper.assertValueEqual(entry.icon.getCount(), 1, "every icon has count 1");
                if (PEARL.matches(entry.icon))
                    pearl = entry;
                if (IRON.matches(entry.icon))
                    iron = entry;
            }
        }
        if (pearl == null || iron == null) {
            helper.fail("the pearl and the iron entries are written");
            return;
        }
        int stack = ListDeskClipboard.textStackSize(PEARL);
        String pearlText = pearl.text.getString();
        helper.assertTrue(pearlText.endsWith(" x16 | " + 16 / stack + "▤ +" + 16 % stack),
                "the pearl's text counts stacks of " + stack + ": " + pearlText);
        helper.assertTrue(iron.text.getString().endsWith(" x64 | 1▤ +0"),
                "the iron's text: " + iron.text.getString());
        helper.assertValueEqual(content.type(), ClipboardType.WRITTEN, "type WRITTEN");
        helper.assertTrue(content.readOnly(), "read-only");
        helper.assertValueEqual(content.previouslyOpenedPage(), 0, "opened on page 0");
        helper.assertValueEqual(content.copiedValues(), Optional.of(copied), "the copied values stay");
        helper.assertValueEqual(written.get(DataComponents.CUSTOM_NAME), Component.literal("My list"),
                "the name stays");
        helper.assertTrue(ItemStack.matches(before, beforeCopy), "the old stack object is untouched");
        helper.succeed();
    }

    /**
     * Writing never destroys writing (spec §5.5): a clipboard that carries anything is written only by
     * {@code WRITE_OVERWRITE}; an empty list, an empty slot and an item that only carries the component are refused,
     * while Load reads that item all the same.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskWritesOnlyOverABlankClipboard(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        desk.list().replace(List.of(new DeskLine<>(IRON, IRON_AMOUNT)));
        desk.clipboardSlot().setStackInSlot(0, AllBlocks.CLIPBOARD.asStack());
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        int id = menu.containerId;
        ItemStack[] firstWrite = new ItemStack[1];
        helper.startSequence().thenExecute(() -> {
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE), Optional.of(true),
                    "a fresh clipboard is written");
            firstWrite[0] = desk.clipboard().copy();
            helper.assertFalse(ListDeskClipboard.isBlank(firstWrite[0]), "a written clipboard is not blank");
            desk.list().replace(List.of(new DeskLine<>(GLASS, GLASS_AMOUNT)));
            // The cooldown: no load, write or clear of this menu for 10 ticks after one that changed something,
            // while line edits go on.
            helper.assertTrue(action(player, id, ListDeskAction.WRITE_OVERWRITE).isEmpty(),
                    "a confirmed Write right after a write is dropped");
            helper.assertTrue(action(player, id, ListDeskAction.CLEAR).isEmpty(), "and so is a Clear");
            helper.assertTrue(ItemStack.matches(desk.clipboard(), firstWrite[0]), "the clipboard is unchanged");
            helper.assertValueEqual(desk.list().lines(), List.of(new DeskLine<>(GLASS, GLASS_AMOUNT)),
                    "and the list too");
            helper.assertValueEqual(amount(player, id, 0, GLASS, GLASS_AMOUNT + 1), Optional.of(true),
                    "a line edit is not held back");
            desk.list().setAmount(0, GLASS, GLASS_AMOUNT);
        }).thenIdle(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS - 2).thenExecute(() -> {
            helper.assertTrue(action(player, id, ListDeskAction.WRITE_OVERWRITE).isEmpty(),
                    "the cooldown still holds before 10 ticks");
        }).thenIdle(2).thenExecute(() -> {
            ItemStack first = desk.clipboard().copy();
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE), Optional.of(false),
                    "a written clipboard is not written over by a plain Write");
            assertStatus(helper, menu, ListDeskStatus.Kind.NOT_BLANK, "the window says why");
            helper.assertTrue(ItemStack.matches(desk.clipboard(), first), "the clipboard is unchanged");
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE_OVERWRITE), Optional.of(true),
                    "the confirmed Write writes over it");
            helper.assertValueEqual(orderable(desk.clipboard()), List.of(new DeskLine<>(GLASS, GLASS_AMOUNT)),
                    "with the new list, once the cooldown is over");
        }).thenIdle(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS).thenExecute(() -> {

            ItemStack note = clipboard(new ClipboardEntry(false, Component.literal("Notes")));
            helper.assertFalse(ListDeskClipboard.isBlank(note), "a hand-written note is writing");
            desk.clipboardSlot().setStackInSlot(0, note.copy());
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE), Optional.of(false),
                    "a note is not written over");
            assertStatus(helper, menu, ListDeskStatus.Kind.NOT_BLANK, "the note is protected");
            helper.assertTrue(ItemStack.matches(desk.clipboard(), note), "the note stays");

            desk.list().clear();
            desk.clipboardSlot().setStackInSlot(0, AllBlocks.CLIPBOARD.asStack());
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE), Optional.of(false), "an empty list");
            assertStatus(helper, menu, ListDeskStatus.Kind.LIST_EMPTY, "is not written");
        }).thenIdle(1).thenExecute(() -> {
            desk.list().replace(List.of(new DeskLine<>(IRON, IRON_AMOUNT)));
            desk.clipboardSlot().setStackInSlot(0, ItemStack.EMPTY);
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE), Optional.of(false), "no clipboard");
            assertStatus(helper, menu, ListDeskStatus.Kind.NO_CLIPBOARD, "says so");

            ItemStack paper = new ItemStack(Items.PAPER);
            paper.set(AllDataComponents.CLIPBOARD_CONTENT, new ClipboardContent(ClipboardType.WRITTEN,
                    List.of(List.of(entry(DIAMOND, 7))), true));
            desk.clipboardSlot().setStackInSlot(0, paper.copy());
            helper.assertTrue(desk.clipboardSlot().isItemValid(0, paper), "the slot takes any clipboard to read");
            helper.assertValueEqual(action(player, id, ListDeskAction.WRITE), Optional.of(false),
                    "only Create's clipboard is written");
            assertStatus(helper, menu, ListDeskStatus.Kind.NOT_CREATE_CLIPBOARD, "the window names it");
            helper.assertTrue(ItemStack.matches(desk.clipboard(), paper), "the paper is unchanged");
            helper.assertValueEqual(action(player, id, ListDeskAction.LOAD_REPLACE), Optional.of(true),
                    "while Load reads it");
            helper.assertValueEqual(desk.list().lines(), List.of(new DeskLine<>(DIAMOND, 7)), "its entry");
        }).thenSucceed();
    }

    /** Two lists that differ in one amount make two clipboards that never stack (spec §3.1). */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskAmountsMakeTheClipboardsDiffer(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        desk.list().replace(List.of(new DeskLine<>(IRON, 64)));
        desk.clipboardSlot().setStackInSlot(0, AllBlocks.CLIPBOARD.asStack());
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        ItemStack[] a = new ItemStack[1];
        helper.startSequence().thenExecute(() -> {
            helper.assertValueEqual(action(player, menu.containerId, ListDeskAction.WRITE), Optional.of(true),
                    "first");
            a[0] = desk.clipboard().copy();
            helper.assertValueEqual(amount(player, menu.containerId, 0, IRON, 32), Optional.of(true), "iron 32");
            desk.clipboardSlot().setStackInSlot(0, AllBlocks.CLIPBOARD.asStack());
        }).thenIdle(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS).thenExecute(() -> {
            helper.assertValueEqual(action(player, menu.containerId, ListDeskAction.WRITE), Optional.of(true),
                    "second");
            ItemStack b = desk.clipboard().copy();
            helper.assertFalse(ItemStack.matches(a[0], b), "the clipboards differ");
            helper.assertFalse(ItemStack.isSameItemSameComponents(a[0], b), "and never stack");
        }).thenSucceed();
    }

    /**
     * Ghosts keep their components exactly through a write and a load (an enchanted book, a named sword, a damaged
     * pickaxe), and the Warehouse Optimizer imports the same keys from the written clipboard.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskKeepsComponentsExactly(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        Holder<Enchantment> sharpness = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.SHARPNESS);
        ItemStack book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(sharpness, 5));
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("Excalibur"));
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        pickaxe.setDamageValue(100);
        List<ItemStack> originals = List.of(book, sword, pickaxe);
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        for (ItemStack original : originals)
            helper.assertValueEqual(add(player, menu.containerId, ItemKey.of(original)), Optional.of(true),
                    "listed: " + original);
        desk.clipboardSlot().setStackInSlot(0, AllBlocks.CLIPBOARD.asStack());
        helper.assertValueEqual(action(player, menu.containerId, ListDeskAction.WRITE), Optional.of(true), "written");
        ItemStack written = desk.clipboard().copy();
        ClipboardEntry bookEntry = written.get(AllDataComponents.CLIPBOARD_CONTENT).pages().get(0).get(0);
        helper.assertTrue(ItemStack.isSameItemSameComponents(bookEntry.icon, book),
                "the book's icon keeps its enchantment");
        ItemStack hover = hoverStack(bookEntry.text);
        helper.assertTrue(hover.is(Items.ENCHANTED_BOOK), "the hover shows the book: " + hover);
        helper.assertTrue(hover.isComponentsPatchEmpty(), "but carries no components: " + hover.getComponentsPatch());

        BlockPos secondPos = new BlockPos(1, BASE_Y, 3);
        ListDeskBlockEntity second = placeDesk(helper, secondPos);
        second.clipboardSlot().setStackInSlot(0, written.copy());
        Player other = playerAt(helper, secondPos);
        ListDeskMenu otherMenu = openMenu(other, second);
        helper.assertValueEqual(action(other, otherMenu.containerId, ListDeskAction.LOAD), Optional.of(true),
                "the empty second desk loads it");
        List<ItemKey> keys = second.list().lines().stream().map(DeskLine::key).toList();
        helper.assertValueEqual(keys, desk.list().lines().stream().map(DeskLine::key).toList(), "the same keys");
        for (int i = 0; i < originals.size(); i++)
            helper.assertTrue(ItemStack.isSameItemSameComponents(keys.get(i).toStack(), originals.get(i)),
                    "exactly the original: " + originals.get(i));

        BlockPos optimizerPos = new BlockPos(5, BASE_Y, 3);
        helper.setBlock(optimizerPos, WareworksBlocks.WAREHOUSE_OPTIMIZER.getDefaultState()
                .setValue(WarehouseOptimizerBlock.FACING, Direction.NORTH));
        WarehouseOptimizerBlockEntity optimizer = WareworksBlockEntityTypes.WAREHOUSE_OPTIMIZER.getNullable(
                helper.getLevel(), helper.absolutePos(optimizerPos));
        if (optimizer == null) {
            helper.fail("missing optimizer block entity", optimizerPos);
            return;
        }
        helper.assertTrue(optimizer.importClipboard(written).isPresent(), "the optimizer reads the clipboard");
        helper.assertValueEqual(optimizer.rows().keys(), keys, "and lists the same keys");
        helper.succeed();
    }

    /**
     * A real Schematicannon checklist loads as its open lines with the missing amounts, in its order; done lines (amount
     * 0) are skipped and counted; the warning and both kinds of {@code ">>>"} are no items; the clipboard is untouched;
     * a desk with a list is replaced only by {@code LOAD_REPLACE}.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskLoadsAMaterialChecklist(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        List<Item> open = List.of(Items.GLASS, Items.STONE, Items.COBBLESTONE, Items.OAK_PLANKS, Items.OAK_LOG,
                Items.BRICKS, Items.SAND, Items.GRAVEL, Items.TORCH);
        List<Item> done = List.of(Items.DIRT, Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND, Items.EMERALD,
                Items.REDSTONE);
        MaterialChecklist checklist = new MaterialChecklist();
        checklist.blocksNotLoaded = true;
        for (int i = 0; i < open.size(); i++)
            checklist.required.put(open.get(i), 10 + i);
        for (int i = 0; i < done.size(); i++) {
            checklist.required.put(done.get(i), 3 + i);
            checklist.gathered.put(done.get(i), 3 + i);
        }
        checklist.gathered.put(Items.GLASS, 4);
        ItemStack clipboard = checklist.createWrittenClipboard();
        List<Integer> pageSizes = clipboard.get(AllDataComponents.CLIPBOARD_CONTENT).pages().stream()
                .map(List::size).toList();
        helper.assertValueEqual(pageSizes, List.of(1 + 7 + 1, 2 + 5 + 1, 1),
                "warning, 7 open, >>>; 2 open, 5 done, >>>; 1 done");
        List<Item> sorted = new ArrayList<>(open);
        sorted.sort(Comparator.comparing(item -> item.getDescription().getString().toLowerCase(Locale.ENGLISH)));
        List<DeskLine<ItemKey>> expected = new ArrayList<>();
        for (Item item : sorted)
            expected.add(new DeskLine<>(ItemKey.of(item),
                    item == Items.GLASS ? 6 : checklist.required.getInt(item)));

        desk.clipboardSlot().setStackInSlot(0, clipboard.copy());
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        int id = menu.containerId;
        helper.assertValueEqual(action(player, id, ListDeskAction.LOAD), Optional.of(true), "the checklist loads");
        helper.assertValueEqual(desk.list().lines(), expected, "its open lines, missing amounts, its order");
        assertStatus(helper, menu, ListDeskStatus.Kind.LOADED_PARTLY, "some lines were left out");
        helper.assertValueEqual(menu.status().count(), open.size(), "nine lines taken");
        helper.assertValueEqual(menu.status().skippedDone(), done.size(), "the six done lines");
        helper.assertValueEqual(menu.status().cutOff(), 0, "nothing cut off");
        helper.assertTrue(ItemStack.matches(desk.clipboard(), clipboard), "the clipboard is untouched");

        helper.startSequence().thenIdle(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS).thenExecute(() -> {
            helper.assertValueEqual(action(player, id, ListDeskAction.LOAD), Optional.of(false), "a second Load");
            assertStatus(helper, menu, ListDeskStatus.Kind.DESK_NOT_EMPTY, "asks for the confirmation");
            helper.assertValueEqual(desk.list().lines(), expected, "the list is unchanged");
            add(player, id, DIAMOND);
            helper.assertValueEqual(action(player, id, ListDeskAction.LOAD_REPLACE), Optional.of(true),
                    "the confirmed Load");
            helper.assertValueEqual(desk.list().lines(), expected, "replaces the list");
        }).thenSucceed();
    }

    /**
     * A foreign clipboard is bounded (spec §5.6, Review Focus 3): duplicates are summed at their first place and
     * clamped, a ticked line asking for something comes back, the list is cut at 128 with the rest counted, and a
     * clipboard of notes only leaves the list alone.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskLoadMergesAndCuts(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        int id = menu.containerId;

        ItemStack editing = AllBlocks.CLIPBOARD.asStack();
        editing.set(AllDataComponents.CLIPBOARD_CONTENT, new ClipboardContent(ClipboardType.EDITING,
                List.of(List.of(amountEntry(IRON, HALF_OF_TOO_MUCH, false), amountEntry(IRON, HALF_OF_TOO_MUCH, false),
                        amountEntry(GLASS, 5, true))), false));
        desk.clipboardSlot().setStackInSlot(0, editing);
        helper.assertValueEqual(action(player, id, ListDeskAction.LOAD), Optional.of(true), "a hand-written list");
        helper.assertValueEqual(desk.list().lines(),
                List.of(new DeskLine<>(IRON, ListDeskLimits.MAX_AMOUNT), new DeskLine<>(GLASS, 5)),
                "iron summed and clamped, the ticked glass back");
        assertStatus(helper, menu, ListDeskStatus.Kind.LOADED, "all of it was taken");

        List<ClipboardEntry> entries = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (entries.size() == MANY_ITEMS)
                break;
            if (item != Items.AIR)
                entries.add(amountEntry(ItemKey.of(item), 1, false));
        }
        List<List<ClipboardEntry>> pages = new ArrayList<>();
        for (int start = 0; start < entries.size(); start += ListDeskLimits.ENTRIES_PER_PAGE)
            pages.add(entries.subList(start, Math.min(entries.size(), start + ListDeskLimits.ENTRIES_PER_PAGE)));
        helper.assertValueEqual(pages.size(), 19, "130 items over 19 pages");
        ItemStack many = AllBlocks.CLIPBOARD.asStack();
        many.set(AllDataComponents.CLIPBOARD_CONTENT, new ClipboardContent(ClipboardType.WRITTEN, pages, true));
        desk.clipboardSlot().setStackInSlot(0, many);
        helper.startSequence().thenIdle(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS).thenExecute(() -> {
            helper.assertValueEqual(action(player, id, ListDeskAction.LOAD_REPLACE), Optional.of(true), "130 items");
            helper.assertValueEqual(desk.list().size(), ListDeskLimits.MAX_ENTRIES, "are cut at 128");
            assertStatus(helper, menu, ListDeskStatus.Kind.LOADED_PARTLY, "and reported");
            helper.assertValueEqual(menu.status().cutOff(), MANY_ITEMS - ListDeskLimits.MAX_ENTRIES, "two cut off");
        }).thenIdle(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS).thenExecute(() -> {
            List<DeskLine<ItemKey>> before = desk.list().lines();
            ItemStack notes = clipboard(new ClipboardEntry(false, Component.literal("Buy bread")),
                    new ClipboardEntry(true, Component.literal("Call home")));
            desk.clipboardSlot().setStackInSlot(0, notes);
            helper.assertValueEqual(action(player, id, ListDeskAction.LOAD_REPLACE), Optional.of(false), "only notes");
            assertStatus(helper, menu, ListDeskStatus.Kind.NOTHING_TO_LOAD, "name no item");
            helper.assertValueEqual(desk.list().lines(), before, "the list before stays");
        }).thenSucceed();
    }

    /**
     * The byte budget (spec §5.8, limits lowered by the owner on 2026-12-07 and counted as a client's NBT read charges
     * them since): a ghost over 2 KiB is refused, the list stops at 128 KiB, a load counts what it left out for size,
     * and a schematic print drops an oversized line. The heaviest clipboard the desk can write, 128 entries of the
     * longest item id at the largest amount whose ghosts fill the budget, stays below a quarter of the 2 MiB quota at
     * which Minecraft drops a connection reading it (a placed clipboard's block entity is read as one tag). The real
     * sizes are logged.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskRefusesOversizedGhosts(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        Player player = playerAt(helper, pos);
        ListDeskMenu menu = openMenu(player, desk);
        int id = menu.containerId;
        var registries = helper.getLevel().registryAccess();
        ItemKey oversized = paper(OVERSIZED_CHARS, 0);
        int ironBytes = ListDeskClipboard.ghostNbtBytes(IRON, registries);
        int oversizedBytes = ListDeskClipboard.ghostNbtBytes(oversized, registries);
        int largeBytes = ListDeskClipboard.ghostNbtBytes(paper(LARGE_CHARS, 0), registries);
        helper.assertTrue(oversizedBytes > ListDeskLimits.MAX_GHOST_BYTES, "the oversized paper: " + oversizedBytes);
        helper.assertTrue(largeBytes <= ListDeskLimits.MAX_GHOST_BYTES, "a large paper still fits: " + largeBytes);

        helper.startSequence().thenExecute(() -> {
            helper.assertValueEqual(add(player, id, oversized), Optional.of(false), "a ghost over 2 KiB");
            assertStatus(helper, menu, ListDeskStatus.Kind.GHOST_TOO_LARGE, "is refused");
            helper.assertTrue(desk.list().isEmpty(), "and not listed");
            int listed = 0;
            ItemKey next = paper(LARGE_CHARS, listed);
            while (listed < ListDeskLimits.MAX_ENTRIES && desk.list().add(next) == DeskList.Edit.CHANGED) {
                listed++;
                next = paper(LARGE_CHARS, listed);
            }
            long total = desk.list().bytes();
            helper.assertTrue(listed < ListDeskLimits.MAX_ENTRIES, "the byte budget ends the list first");
            helper.assertValueEqual(add(player, id, next), Optional.of(false), "one more large paper");
            assertStatus(helper, menu, ListDeskStatus.Kind.LIST_TOO_LARGE, "passes 128 KiB");
            Wareworks.LOGGER.info("listDeskRefusesOversizedGhosts: plain iron {} bytes, {}-char paper {} bytes, "
                    + "{}-char paper {} bytes, {} large papers listed in {} bytes (limits {} / {})", ironBytes,
                    OVERSIZED_CHARS, oversizedBytes, LARGE_CHARS, largeBytes, listed, total,
                    ListDeskLimits.MAX_GHOST_BYTES, ListDeskLimits.MAX_LIST_BYTES);

            int papersNbt = readBytes(ListDeskClipboard.written(AllBlocks.CLIPBOARD.asStack(),
                    desk.list().lines()), registries);

            // The measure charges what a client's read charges: three bytes for a CJK character, one for ASCII.
            int asciiBytes = ListDeskClipboard.ghostNbtBytes(heavy(Items.PAPER, 300, 0), registries);
            int cjkBytes = ListDeskClipboard.ghostNbtBytes(heavyText(Items.PAPER, CJK.repeat(300)), registries);
            helper.assertValueEqual(cjkBytes - asciiBytes, 600, "300 CJK characters cost 600 bytes more than ASCII");
            ItemStack books = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(
                    registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 5));
            int bookGhost = ListDeskClipboard.ghostNbtBytes(ItemKey.of(books), registries);
            helper.assertTrue((long) bookGhost * ListDeskLimits.MAX_ENTRIES <= ListDeskLimits.MAX_LIST_BYTES,
                    "128 enchanted books fit the list: " + bookGhost + " bytes each");

            // Why the limits are what they are: the heaviest clipboard the desk can write. Every entry carries
            // Create's fixed text (name, hover, amounts) besides its ghost, so the worst case is the most entries, of
            // the longest item id at the largest amount, whose ghosts share the whole budget between them.
            Item longest = BuiltInRegistries.ITEM.stream()
                    .max(Comparator.comparingInt(item -> BuiltInRegistries.ITEM.getKey(item).toString().length()))
                    .orElseThrow();
            int share = ListDeskLimits.MAX_LIST_BYTES / ListDeskLimits.MAX_ENTRIES;
            int chars = 0;
            helper.assertTrue(ListDeskClipboard.ghostNbtBytes(heavy(longest, 0, 0), registries) > 0, "measurable");
            while (ListDeskClipboard.ghostNbtBytes(heavy(longest, chars + 1, 0), registries) <= share - 4)
                chars++;
            List<DeskLine<ItemKey>> worst = new ArrayList<>();
            for (int i = 0; i < ListDeskLimits.MAX_ENTRIES; i++)
                worst.add(new DeskLine<>(heavy(longest, chars, i), ListDeskLimits.MAX_AMOUNT));
            desk.list().replace(worst);
            helper.assertValueEqual(desk.list().size(), ListDeskLimits.MAX_ENTRIES, "the worst case fits the list");
            long worstGhosts = desk.list().bytes();
            helper.assertTrue(worstGhosts > ListDeskLimits.MAX_LIST_BYTES - ListDeskLimits.MAX_ENTRIES * 8L,
                    "and fills its budget: " + worstGhosts);
            ItemStack heaviest = ListDeskClipboard.written(AllBlocks.CLIPBOARD.asStack(), desk.list().lines());
            int heaviestNbt = readBytes(heaviest, registries);
            ItemStack book = fullBookAndQuill();
            List<DeskLine<ItemKey>> plainLines = new ArrayList<>();
            for (int i = 0; i < ListDeskLimits.MAX_ENTRIES; i++)
                plainLines.add(new DeskLine<>(ItemKey.of(longest), ListDeskLimits.MAX_AMOUNT));
            int plainNbt = readBytes(ListDeskClipboard.written(AllBlocks.CLIPBOARD.asStack(), plainLines), registries);
            Wareworks.LOGGER.info("listDeskRefusesOversizedGhosts: 300 ASCII characters {} bytes, 300 CJK {}, an "
                    + "enchanted book {}", asciiBytes, cjkBytes, bookGhost);
            Wareworks.LOGGER.info("listDeskRefusesOversizedGhosts: the clipboard of the large papers {} bytes in NBT; "
                    + "the heaviest clipboard ({} entries of {}, {} ghost bytes) {} bytes in NBT and {} on the "
                    + "network; the same {} entries without data {} in NBT; a full Book and Quill {} in NBT and {} "
                    + "on the network", papersNbt, ListDeskLimits.MAX_ENTRIES, BuiltInRegistries.ITEM.getKey(longest),
                    worstGhosts, heaviestNbt, networkBytes(heaviest, registries), ListDeskLimits.MAX_ENTRIES, plainNbt,
                    readBytes(book, registries), networkBytes(book, registries));
            helper.assertTrue(heaviestNbt < NBT_READ_QUOTA / 4,
                    "the heaviest clipboard " + heaviestNbt + " stays below a quarter of the 2 MiB read quota");

            desk.list().clear();
            desk.clipboardSlot().setStackInSlot(0, clipboard(amountEntry(IRON, 3, false),
                    amountEntry(oversized, 1, false)));
            helper.assertValueEqual(action(player, id, ListDeskAction.LOAD), Optional.of(true), "a load");
            helper.assertValueEqual(desk.list().lines(), List.of(new DeskLine<>(IRON, 3)), "takes the iron");
            assertStatus(helper, menu, ListDeskStatus.Kind.LOADED_PARTLY, "and leaves the paper out");
            helper.assertValueEqual(menu.status().tooLarge(), 1, "counted once");

            CompoundTag tag = new CompoundTag();
            ListTag lines = new ListTag();
            for (ItemKey key : List.of(IRON, oversized)) {
                CompoundTag line = new CompoundTag();
                key.saveTo(line, "Item", registries);
                line.putInt("Amount", 2);
                lines.add(line);
            }
            tag.put(ListDeskBlockEntity.LINES_TAG, lines);
            ListDeskBlockEntity printed = placeDesk(helper, new BlockPos(1, BASE_Y, 1));
            printed.loadWithComponents(tag, registries);
            helper.assertValueEqual(printed.list().lines(), List.of(new DeskLine<>(IRON, 2)),
                    "a print drops the oversized line");
        }).thenSucceed();
    }

    /** Every edit reaches every open screen, and a status goes to the player whose action it answers only. */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskPushesEveryChangeToEveryOpenScreen(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        Player a = playerAt(helper, pos);
        Player b = playerAt(helper, pos);
        ListDeskMenu menuA = openMenu(a, desk);
        ListDeskMenu menuB = openMenu(b, desk);
        helper.assertFalse(menuA.takeChanges().isEmpty(), "A is sent the whole list first");
        helper.assertFalse(menuB.takeChanges().isEmpty(), "and B");

        helper.assertValueEqual(add(a, menuA.containerId, IRON), Optional.of(true), "A lists iron");
        List<DeskSync.Chunk<DeskLine<ItemKey>>> toB = menuB.takeChanges();
        helper.assertValueEqual(toB, List.of(new DeskSync.Chunk<>(1, 0, List.of(new DeskLine<>(IRON, 1)))),
                "B is sent the new line");
        helper.assertTrue(menuB.takeChanges().isEmpty(), "and nothing more");
        helper.assertFalse(menuA.takeChanges().isEmpty(), "A is sent its own line");

        helper.assertValueEqual(add(a, menuA.containerId, IRON), Optional.of(false), "A lists iron again");
        List<DeskSync.Chunk<DeskLine<ItemKey>>> toA = menuA.takeChanges();
        helper.assertValueEqual(toA.size(), 1, "A is answered");
        helper.assertTrue(toA.get(0).lines().isEmpty(), "without lines");
        assertStatus(helper, menuA, ListDeskStatus.Kind.ALREADY_LISTED, "with the refusal");
        helper.assertTrue(menuB.takeChanges().isEmpty(), "B is sent nothing");
        assertStatus(helper, menuB, ListDeskStatus.Kind.NONE, "and never A's status");
        helper.succeed();
    }

    /** An edit aimed at a line another player moved is refused (Review Focus 6). */
    @GameTest(template = EMPTY_7X5X7)
    public static void listDeskRefusesAnEditOnAMovedLine(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        ListDeskBlockEntity desk = placeDesk(helper, pos);
        desk.list().replace(List.of(new DeskLine<>(IRON, 1), new DeskLine<>(GLASS, 1), new DeskLine<>(TORCH, 1)));
        Player a = playerAt(helper, pos);
        Player b = playerAt(helper, pos);
        ListDeskMenu menuA = openMenu(a, desk);
        ListDeskMenu menuB = openMenu(b, desk);
        helper.assertValueEqual(remove(a, menuA.containerId, 0, IRON), Optional.of(true), "A removes the first line");
        List<DeskLine<ItemKey>> after = List.of(new DeskLine<>(GLASS, 1), new DeskLine<>(TORCH, 1));
        helper.assertValueEqual(add(b, menuB.containerId, TORCH), Optional.of(false), "B lists the torch again");
        assertStatus(helper, menuB, ListDeskStatus.Kind.ALREADY_LISTED, "and is told so");
        helper.assertValueEqual(amount(b, menuB.containerId, 1, GLASS, 50), Optional.of(false),
                "B's amount for the line it saw at 1");
        assertStatus(helper, menuB, ListDeskStatus.Kind.NONE, "is refused quietly, the old message cleared");
        helper.assertValueEqual(desk.list().lines(), after, "and changes nothing");
        helper.assertValueEqual(remove(b, menuB.containerId, 1, GLASS), Optional.of(false), "B's removal too");
        helper.assertValueEqual(desk.list().lines(), after, "the torch stays");
        helper.assertValueEqual(replace(b, menuB.containerId, 1, GLASS, DIAMOND), Optional.of(false),
                "B's ghost dropped on the glass it saw at 1");
        assertStatus(helper, menuB, ListDeskStatus.Kind.NONE, "is refused quietly");
        helper.assertValueEqual(desk.list().lines(), after, "and the torch now at 1 is not replaced");
        helper.assertValueEqual(replace(b, menuB.containerId, 1, TORCH, DIAMOND), Optional.of(true),
                "a replace aimed at the torch it sees now lands");
        helper.assertValueEqual(desk.list().lines(), List.of(new DeskLine<>(GLASS, 1), new DeskLine<>(DIAMOND, 1)),
                "on the torch's line");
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

    private static Player playerAt(GameTestHelper helper, BlockPos pos) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 center = Vec3.atCenterOf(helper.absolutePos(pos));
        player.moveTo(center.x, center.y, center.z);
        return player;
    }

    /** The menu a player has open, as {@code ListDeskBlockEntity#openScreen} builds it on the server. */
    private static ListDeskMenu openMenu(Player player, ListDeskBlockEntity desk) {
        ListDeskMenu menu = ListDeskMenu.create(player.containerMenu.containerId + 1, player.getInventory(), desk);
        player.containerMenu = menu;
        return menu;
    }

    private static Optional<Boolean> add(Player player, int containerId, ItemKey key) {
        return ListDeskMenu.submit(player, containerId, ListDeskAction.ADD_ITEM, 0, Optional.of(key), 0);
    }

    private static Optional<Boolean> remove(Player player, int containerId, int index, ItemKey seen) {
        return ListDeskMenu.submit(player, containerId, ListDeskAction.REMOVE, index, Optional.of(seen), 0);
    }

    private static Optional<Boolean> replace(Player player, int containerId, int index, ItemKey seen, ItemKey key) {
        return ListDeskMenu.submit(player, containerId, ListDeskAction.SET_ITEM, index, Optional.of(key),
                Optional.of(seen), 0);
    }

    private static Optional<Boolean> amount(Player player, int containerId, int index, ItemKey seen, long amount) {
        return ListDeskMenu.submit(player, containerId, ListDeskAction.SET_AMOUNT, index, Optional.of(seen), amount);
    }

    private static Optional<Boolean> action(Player player, int containerId, ListDeskAction action) {
        return ListDeskMenu.submit(player, containerId, action, 0, Optional.empty(), 0);
    }

    private static void assertStatus(GameTestHelper helper, ListDeskMenu menu, ListDeskStatus.Kind kind,
            String message) {
        helper.assertValueEqual(menu.status().kind(), kind, message);
    }

    /** The orderable entries of a clipboard as desk lines, in order. */
    private static List<DeskLine<ItemKey>> orderable(ItemStack clipboard) {
        List<DeskLine<ItemKey>> lines = new ArrayList<>();
        for (ListEntry<ItemKey> entry : ClipboardList.read(clipboard))
            if (entry.orderable())
                lines.add(new DeskLine<>(entry.key().orElseThrow(), entry.amount()));
        return Collections.unmodifiableList(lines);
    }

    /** The stack of the first SHOW_ITEM hover in {@code text} or its siblings, however deep; empty if there is none. */
    private static ItemStack hoverStack(Component text) {
        HoverEvent hover = text.getStyle().getHoverEvent();
        if (hover != null) {
            HoverEvent.ItemStackInfo info = hover.getValue(HoverEvent.Action.SHOW_ITEM);
            if (info != null)
                return info.getItemStack();
        }
        for (Component sibling : text.getSiblings()) {
            ItemStack found = hoverStack(sibling);
            if (!found.isEmpty())
                return found;
        }
        return ItemStack.EMPTY;
    }

    /** Whether {@code text} or any of its siblings, however deep, carries a click event. */
    private static boolean hasClickEvent(Component text) {
        if (text.getStyle().getClickEvent() != null)
            return true;
        for (Component sibling : text.getSiblings())
            if (hasClickEvent(sibling))
                return true;
        return false;
    }

    /**
     * An action payload crafted with an empty stack for its key decodes to "no key" and reads the whole buffer, so a
     * hostile client cannot disconnect itself through a {@code DecoderException}; the plain round trip of a payload
     * without a key does the same.
     */
    private static void assertActionPayloadDecodesAnEmptyStack(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            ListDeskActionPayload.STREAM_CODEC.encode(buffer, new ListDeskActionPayload(7,
                    Optional.of(ListDeskAction.ADD_ITEM), 3, Optional.empty(), Optional.empty(), 5L));
            ListDeskActionPayload read = ListDeskActionPayload.STREAM_CODEC.decode(buffer);
            helper.assertTrue(read.key().isEmpty(), "a payload without a key reads without one");
            helper.assertTrue(read.seen().isEmpty(), "and without a seen key");
            helper.assertValueEqual(read.action(), Optional.of(ListDeskAction.ADD_ITEM), "the action by name");
            helper.assertValueEqual(read.index(), 3, "the index");
            helper.assertValueEqual(read.amount(), 5L, "the amount");
            helper.assertValueEqual(buffer.readableBytes(), 0, "and reads the whole buffer");

            buffer.clear();
            ListDeskActionPayload.STREAM_CODEC.encode(buffer, ListDeskActionPayload.replace(7, 2, IRON, GLASS));
            ListDeskActionPayload replaced = ListDeskActionPayload.STREAM_CODEC.decode(buffer);
            helper.assertValueEqual(replaced.action(), Optional.of(ListDeskAction.SET_ITEM), "a replace by name");
            helper.assertValueEqual(replaced.index(), 2, "its index");
            helper.assertValueEqual(replaced.key(), Optional.of(GLASS), "its new ghost");
            helper.assertValueEqual(replaced.seen(), Optional.of(IRON), "the key the screen saw");
            helper.assertValueEqual(buffer.readableBytes(), 0, "and the replace reads the whole buffer");

            buffer.clear();
            buffer.writeVarInt(7);
            buffer.writeUtf(ListDeskAction.ADD_ITEM.name(), 24);
            buffer.writeVarInt(0);
            buffer.writeBoolean(true);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, ItemStack.EMPTY);
            buffer.writeBoolean(true);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, ItemStack.EMPTY);
            buffer.writeVarLong(1L);
            ListDeskActionPayload crafted = ListDeskActionPayload.STREAM_CODEC.decode(buffer);
            helper.assertTrue(crafted.key().isEmpty(), "a crafted empty stack decodes to no key");
            helper.assertTrue(crafted.seen().isEmpty(), "and to no seen key");
            helper.assertValueEqual(buffer.readableBytes(), 0, "without leaving bytes behind");
        } finally {
            buffer.release();
        }
    }

    /** The NBT quota of one network read ({@code FriendlyByteBuf.DEFAULT_NBT_QUOTA}), a block entity tag included. */
    private static final int NBT_READ_QUOTA = 2 * 1024 * 1024;

    /** What a client's NBT read of {@code stack} charges against its quota, in bytes. */
    private static int readBytes(ItemStack stack, RegistryAccess registries) {
        return Math.toIntExact(ListDeskClipboard.nbtReadBytes(stack.save(registries)));
    }

    /** {@code stack} as {@code ItemStack.STREAM_CODEC} sends it, in bytes. */
    private static int networkBytes(ItemStack stack, RegistryAccess registries) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            ItemStack.STREAM_CODEC.encode(buffer, stack);
            return buffer.readableBytes();
        } finally {
            buffer.release();
        }
    }

    /** A Book and Quill as full as vanilla lets a player write it: every page at its full edit length. */
    private static ItemStack fullBookAndQuill() {
        List<Filterable<String>> pages = new ArrayList<>();
        for (int i = 0; i < WritableBookContent.MAX_PAGES; i++) {
            pages.add(Filterable.passThrough(
                    "x".repeat(WritableBookContent.PAGE_EDIT_LENGTH)));
        }
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        book.set(DataComponents.WRITABLE_BOOK_CONTENT,
                new WritableBookContent(pages));
        return book;
    }

    /** A paper whose custom data carries {@code chars} characters, made distinct by {@code index}. */
    private static ItemKey paper(int chars, int index) {
        return heavy(Items.PAPER, chars, index);
    }

    /** {@code item} whose custom data carries {@code chars} characters, made distinct by {@code index}. */
    private static ItemKey heavy(Item item, int chars, int index) {
        return heavyText(item, "x".repeat(chars), index);
    }

    /** {@code item} whose custom data carries {@code text}. */
    private static ItemKey heavyText(Item item, String text) {
        return heavyText(item, text, 0);
    }

    /** {@code item} whose custom data carries {@code text}, made distinct by {@code index}. */
    private static ItemKey heavyText(Item item, String text, int index) {
        CompoundTag data = new CompoundTag();
        data.putString("Text", text);
        data.putInt("Index", index);
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return ItemKey.of(stack);
    }

    /** One entry of a hand-written clipboard asking for one, ticked off or not. */
    private static ClipboardEntry entry(ItemKey key, boolean checked) {
        return amountEntry(key, 1, checked);
    }

    /** One entry of a hand-written clipboard, asking for {@code amount}. */
    private static ClipboardEntry entry(ItemKey key, int amount) {
        return amountEntry(key, amount, false);
    }

    private static ClipboardEntry amountEntry(ItemKey key, int amount, boolean checked) {
        MutableComponent text = Component.literal(BuiltInRegistries.ITEM.getKey(key.getItem()).getPath());
        return new ClipboardEntry(checked, text).displayItem(key.toStack(), amount);
    }

    /** A written clipboard with {@code entries} on one page, the shape the Schematicannon writes. */
    private static ItemStack clipboard(ClipboardEntry... entries) {
        ItemStack stack = AllBlocks.CLIPBOARD.asStack();
        stack.set(AllDataComponents.CLIPBOARD_CONTENT,
                new ClipboardContent(ClipboardType.WRITTEN, List.of(List.of(entries)), true));
        return stack;
    }
}
