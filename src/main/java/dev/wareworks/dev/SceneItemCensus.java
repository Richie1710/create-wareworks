package dev.wareworks.dev;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.logistics.box.PackageEntity;
import com.simibubi.create.content.logistics.box.PackageItem;

import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.head.HeldItems;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.handtruck.HandTruckItem;
import dev.wareworks.content.handtruck.HandTruckLoad;
import dev.wareworks.content.handtruck.HandTruckPallet;
import dev.wareworks.content.handtruck.HandTruckSpill;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.WarehouseStationBlockEntity;
import dev.wareworks.content.storage.PalletEntity;
import dev.wareworks.core.inventory.InventorySnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Counts every item of a scene by exact identity ({@link ItemKey}: item and data components), for the item conservation
 * invariant of {@code docs/warehouse-system.md} §8. The dev-harness counterpart of {@code gametest.ItemCensus}, which
 * needs a {@code GameTestHelper}.
 * <p>
 * Counted once each: all inventories reachable through {@code Capabilities.ItemHandler.BLOCK} (chests, hoppers), all
 * warehouse station buffers, all stacker crane handling heads, the claws of Create mechanical arms and all item entities
 * inside the box. Server thread only.
 * <p>
 * Nothing is counted twice: stations, docks and arms are read through their own API or save data, everything else
 * through the item capability — where the <b>second half of a double chest</b> is skipped, because both halves answer
 * the same 54-slot handler — but only while the half that is counted lies inside the box itself
 * ({@link #isSecondChestHalf}). The counterpart in {@code gametest.ItemCensus} makes the same
 * two exceptions, for the same reason (M18, issue #13, whose scenes need a real double chest and a real arm).
 * <p>
 * <b>A Create package counts as its contents and the box itself counts as nothing</b> (M26), wherever it turns up — in
 * an inventory, in a station buffer, on a handling head, in an arm's claw, or lying in the world as a
 * {@link PackageEntity}, which is a {@code LivingEntity} and therefore invisible to the item-entity sweep. That is the
 * only rule under which packing and unpacking conserve items: a Packager builds the box out of nothing and destroys it
 * again on the way in, so counting the box would report 64 iron vanishing into one {@code create:package}.
 * {@code gametest.ItemCensus} applies the same two rules, for the same reason. See {@link #add(Map, ItemStack, long)}.
 * <p>
 * <b>A pallet counts as its contents and the pallet itself as nothing</b> (M28): the load of a broken rack bay lies in
 * the world as one {@link PalletEntity}, which is neither an {@code ItemEntity} nor a block with an item capability, so
 * without this branch the whole robustness run would report PASS while a broken brass bay deleted 65 536 items. A
 * pallet is a new <b>carrier</b>, exactly as a package is, and not a fifth place an item can be (§8).
 * <p>
 * <b>A loaded hand truck counts as the empty truck plus what the carried container holds</b> (issue #37), and the
 * carried container itself as nothing: it is a block before it goes onto the truck and after it comes off, so under
 * this rule loading and unloading conserve items exactly. {@code gametest.ItemCensus} has the same rule.
 * <p>
 * <b>What a container item holds is not counted here</b> (M30): the fluid inside a bucket is {@link SceneFluidCensus}'s
 * business, and the two censuses only state something true together ({@link SceneFluidCensus#assertConserved}). The one
 * place this census has to know about fluid at all is {@link #exchanged}, the declared and verified container
 * exchange — the only move under which an item in this mod legitimately changes identity.
 * <p>
 * <b>What a player holds is counted only when the player is named</b> ({@link #take(ServerLevel, AABB, Player...)}):
 * every slot of the inventory and the stack on the cursor. A craft at a warehouse terminal (M32, issue #24) moves items
 * between the terminal's buffer and the crafting player's own inventory, so without this term every craft would read as
 * items vanishing from the buffer. {@code gametest.ItemCensus} has the same term.
 * <p>
 * A census reads every block position of the box once, so scenarios keep the box to their own aisle. The box is
 * inflated around that aisle and therefore normally spans several chunks: {@link #take} <b>refuses</b> to count while
 * any of them is missing instead of silently reading an unloaded chest as empty, which would report a conservation
 * violation for a chunk-loading race. A scenario waits for {@link #isFullyLoaded} before every census.
 */
final class SceneItemCensus {
    private SceneItemCensus() {
    }

    /**
     * Whether every chunk the census box touches is loaded. The aisle's own chunk is not enough: a box of an aisle at
     * a chunk border reaches the neighbouring chunks, and the rack wall and its inventories can sit in those.
     */
    static boolean isFullyLoaded(ServerLevel level, AABB box) {
        int y = Mth.floor(box.minY);
        int firstChunkX = SectionPos.blockToSectionCoord(Mth.floor(box.minX));
        int lastChunkX = SectionPos.blockToSectionCoord(Mth.ceil(box.maxX) - 1);
        int firstChunkZ = SectionPos.blockToSectionCoord(Mth.floor(box.minZ));
        int lastChunkZ = SectionPos.blockToSectionCoord(Mth.ceil(box.maxZ) - 1);
        for (int chunkX = firstChunkX; chunkX <= lastChunkX; chunkX++)
            for (int chunkZ = firstChunkZ; chunkZ <= lastChunkZ; chunkZ++)
                if (!level.isLoaded(new BlockPos(SectionPos.sectionToBlockCoord(chunkX), y,
                        SectionPos.sectionToBlockCoord(chunkZ))))
                    return false;
        return true;
    }

    /**
     * Positive counts per item key inside {@code box}, plus everything {@code players} hold ({@link #addPlayer}).
     *
     * @throws VisualTestException when a position of the box is not loaded ({@link #isFullyLoaded})
     */
    static Map<ItemKey, Long> take(ServerLevel level, AABB box, Player... players) {
        return take(level, box, false, players);
    }

    /**
     * {@link #take(ServerLevel, AABB, Player...)} under the <b>package mode rule</b> (issue #40): a sealed Create
     * package counts as its contents <b>and as itself</b>, by its exact identity (address, contents, style). In a
     * package-mode warehouse no Packager inside the scene builds or opens a box, so every box is a thing that must be
     * conserved on its own: a box duplicated, opened, re-addressed or swapped for another of the same contents changes
     * this census, where the contents-only rule would not see it.
     */
    static Map<ItemKey, Long> takeWithBoxes(ServerLevel level, AABB box, Player... players) {
        return take(level, box, true, players);
    }

    /**
     * Only the boxes of {@code box}, each by its exact identity: what {@link #takeWithBoxes} counts on top of
     * {@link #take(ServerLevel, AABB, Player...)}. For a scene whose standing expectation is the plain rule (the
     * robustness run) and that wants to follow its boxes as things of their own for a while (issue #40).
     */
    static Map<ItemKey, Long> boxes(ServerLevel level, AABB box, Player... players) {
        Map<ItemKey, Long> withBoxes = take(level, box, true, players);
        Map<ItemKey, Long> plain = take(level, box, false, players);
        Map<ItemKey, Long> result = new HashMap<>();
        withBoxes.forEach((key, count) -> {
            long difference = count - plain.getOrDefault(key, 0L);
            if (difference != 0L)
                result.put(key, difference);
        });
        return result;
    }

    private static Map<ItemKey, Long> take(ServerLevel level, AABB box, boolean boxes, Player... players) {
        Tally counts = new Tally(new HashMap<>(), boxes);
        BoundingBox bounds = new BoundingBox(Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                Mth.ceil(box.maxX) - 1, Mth.ceil(box.maxY) - 1, Mth.ceil(box.maxZ) - 1);
        for (BlockPos pos : BlockPos.betweenClosed(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(),
                bounds.maxY(), bounds.maxZ())) {
            if (!level.isLoaded(pos))
                throw new VisualTestException("the census box " + box + " reaches the unloaded position " + pos
                        + "; a census must wait until the whole box is loaded");
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof WarehouseStationBlockEntity station) {
                InventorySnapshot<ItemKey> buffer = station.bufferedItems();
                for (ItemKey key : buffer.keys())
                    add(counts, key, buffer.count(key));
                // A fluid output's fitted stock tank (issue #77) is a plain item, like a dock's: its fluid is the
                // output's stock tank, which SceneFluidCensus reads through the output's null view.
                if (station instanceof FluidOutputBlockEntity output)
                    add(counts, output.fittedTankItem());
            } else if (be instanceof StackerCraneBlockEntity crane) {
                for (HeldItems.Entry entry : crane.heldItems().entries())
                    add(counts, entry.key(), entry.count());
                // A fitted Crane Fluid Tank is an item in the dock's upgrade slot (issue #70): the plain item, because
                // its fluid is in the dock's tank, which SceneFluidCensus reads through the dock's null view. Taken
                // out, the item carries the fluid in a component and is another key.
                add(counts, crane.fluidTankItem());
                // A fitted Crane Beacon is an item in the dock too (issue #65), as gametest.ItemCensus counts it.
                add(counts, crane.beacon());
            } else if (be instanceof ArmBlockEntity arm) {
                add(counts, armClaw(arm, level.registryAccess()));
            } else if (be instanceof ItemDrainBlockEntity drain) {
                // A Create Item Drain holds the stack it is emptying (or stalling on) outside any item capability
                // (issue #55: a filled bucket waits there for the machine behind it).
                add(counts, drain.getHeldItemStack());
            } else {
                if (isSecondChestHalf(level.getBlockState(pos), pos, bounds))
                    continue;
                IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos.immutable(), null);
                if (handler == null)
                    continue;
                for (int slot = 0; slot < handler.getSlots(); slot++)
                    add(counts, handler.getStackInSlot(slot));
            }
        }
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, box))
            add(counts, entity.getItem());
        // A package lying in the world is never an ItemEntity: NeoForge swaps it for a PackageEntity, a LivingEntity
        // the sweep above cannot see (Item#hasCustomEntity, NeoForgeEventHandler#onEntityJoinWorld). That swap is
        // deferred by one server task, so a scenario that drops a package must let a tick pass before it counts again.
        for (PackageEntity entity : level.getEntitiesOfClass(PackageEntity.class, box))
            add(counts, entity.getBox());
        // The load of a broken rack bay: one entity carrying one item type and a count, which no sweep above can see
        // (M28). Read through the entity's own API rather than its item capability, so that a census never depends on
        // a capability registration being present.
        for (PalletEntity pallet : level.getEntitiesOfClass(PalletEntity.class, box))
            pallet.carriedKey().ifPresent(key -> add(counts, key, pallet.carriedCount()));
        for (Player player : players)
            addPlayer(counts, player);
        return counts.counts();
    }

    /**
     * What {@code player} holds: every slot of the inventory (main slots, armour, offhand) and the stack on the cursor
     * of the menu they have open — and of their own inventory menu as well when that is another one, because a cursor
     * stack belongs to a menu and not to the player.
     */
    private static void addPlayer(Tally counts, Player player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
            add(counts, inventory.getItem(slot));
        add(counts, player.containerMenu.getCarried());
        if (player.inventoryMenu != player.containerMenu)
            add(counts, player.inventoryMenu.getCarried());
    }

    /** NBT key of the stack in a Create mechanical arm's claw ({@code ArmBlockEntity#write}). */
    private static final String ARM_HELD_ITEM_TAG = "HeldItem";

    /**
     * The stack in a mechanical arm's claw. An arm has no item capability and no accessor for it, but it saves the stack,
     * so a census never has to wait for an arm to be empty.
     */
    private static ItemStack armClaw(ArmBlockEntity arm, HolderLookup.Provider registries) {
        return ItemStack.parseOptional(registries, arm.saveWithoutMetadata(registries).getCompound(ARM_HELD_ITEM_TAG));
    }

    /**
     * Whether {@code state} at {@code pos} is the half of a double chest whose contents the other half already reports —
     * which is only true when that other half is inside {@code bounds} and is really visited.
     * <p>
     * A double chest straddling the census boundary with its counted half outside would otherwise vanish from the census
     * entirely, and an item lost or duplicated inside it would stop failing the run (M18 review). That is exactly the
     * boundary a scenario puts a player's machine on.
     */
    private static boolean isSecondChestHalf(BlockState state, BlockPos pos, BoundingBox bounds) {
        if (!state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) != ChestType.RIGHT)
            return false;
        return bounds.isInside(pos.relative(ChestBlock.getConnectedDirection(state)));
    }

    /**
     * Fails the run unless the census of {@code box} and of {@code players} equals {@code expected} exactly, and logs
     * one PASS or FAIL line naming {@code step}. This is the evidence of the robustness run: the logs, not the
     * screenshots.
     *
     * @throws VisualTestException when an item was lost, duplicated or changed identity
     */
    static void assertEquals(ServerLevel level, AABB box, Map<ItemKey, Long> expected, String step,
            Player... players) {
        assertEquals(level, box, false, expected, step, players);
    }

    /**
     * {@link #assertEquals(ServerLevel, AABB, Map, String, Player...)} under the package mode rule
     * ({@link #takeWithBoxes}): {@code expected} must name every box as well as its contents, as
     * {@link #plusWithBoxes} and {@link #plusAllWithBoxes} build it.
     */
    static void assertEqualsWithBoxes(ServerLevel level, AABB box, Map<ItemKey, Long> expected, String step,
            Player... players) {
        assertEquals(level, box, true, expected, step, players);
    }

    private static void assertEquals(ServerLevel level, AABB box, boolean boxes, Map<ItemKey, Long> expected,
            String step, Player... players) {
        Map<ItemKey, Long> actual = take(level, box, boxes, players);
        if (actual.equals(expected)) {
            VisualTestHarness.LOGGER.info(VisualTestHarness.PREFIX + "robustness PASS: {} (items {})", step,
                    describe(actual));
            return;
        }
        String reason = step + ": expected " + describe(expected) + " but found " + describe(actual);
        VisualTestHarness.LOGGER.error(VisualTestHarness.PREFIX + "robustness FAIL: {}", reason);
        throw new VisualTestException("item conservation violated, " + reason);
    }

    /**
     * A stable, readable rendering of a census, sorted by the keys' text. Unequal keys with the same text — one item
     * split into several keys, the symptom of a hash that breaks its key's equality (issue #27) — are listed as one
     * entry with their sum and every part, never folded into the last one seen.
     */
    static String describe(Map<ItemKey, Long> counts) {
        Map<String, List<Long>> byText = new TreeMap<>();
        counts.forEach((key, count) -> byText.computeIfAbsent(String.valueOf(key), text -> new ArrayList<>())
                .add(count));
        StringJoiner out = new StringJoiner(", ", "{", "}");
        byText.forEach((text, parts) -> {
            if (parts.size() == 1) {
                out.add(text + "=" + parts.getFirst());
                return;
            }
            parts.sort(null); // the census map's order is not stable, and the message must be
            out.add(text + "=" + parts.stream().mapToLong(Long::longValue).sum() + " (split over " + parts.size()
                    + " unequal keys: " + parts + ")");
        });
        return out.toString();
    }

    /**
     * A copy of {@code counts} with {@code delta} added to {@code key} (zero counts are dropped). A package key
     * contributes its contents, exactly as the census counts it.
     */
    static Map<ItemKey, Long> plus(Map<ItemKey, Long> counts, ItemKey key, long delta) {
        Tally result = new Tally(new HashMap<>(counts), false);
        add(result, key, delta);
        return result.counts();
    }

    /**
     * {@link #plus} under the package mode rule ({@link #takeWithBoxes}): a package key contributes its contents
     * <b>and</b> itself; any other key just itself.
     */
    static Map<ItemKey, Long> plusWithBoxes(Map<ItemKey, Long> counts, ItemKey key, long delta) {
        Tally result = new Tally(new HashMap<>(counts), true);
        add(result, key, delta);
        return result.counts();
    }

    /**
     * A copy of {@code counts} with a <b>container exchange</b> applied — {@code containers} fewer of {@code filled}
     * and that many more of {@code empty} — after verifying against the game that this is really what emptying
     * {@code filled} does (M30, issue #21).
     * <p>
     * An exchange is the one move that changes the item census while the fluid census stands still: the fluid leaves
     * the container and enters the bay's tank, both of which {@link SceneFluidCensus} counts, so the <b>fluid
     * expectation is not touched here</b> and a transfer that lost a drop still fails
     * {@link SceneFluidCensus#assertConserved}. It is also the only move in this mod under which an item legitimately
     * changes identity, which is why it may not simply be written by hand: a scenario that declared
     * {@code lava_bucket -> glass_bottle} would make its own census agree with a bug.
     * <p>
     * The verification is {@link FluidContainers#drained}, i.e. the <b>same routine the bay uses</b>, run on a
     * single-item probe that touches nothing in the world. A scenario can therefore declare only the exchange the game
     * performs, and never a fake one.
     *
     * @throws VisualTestException when the game does not perform the declared exchange
     */
    static Map<ItemKey, Long> exchanged(Map<ItemKey, Long> counts, ItemKey filled, ItemKey empty, long containers) {
        if (containers <= 0)
            throw new VisualTestException("an exchange moves at least one container, not " + containers);
        FluidContainers.Drained drained = FluidContainers.drained(filled)
                .orElseThrow(() -> new VisualTestException("declared the exchange " + filled + " -> " + empty
                        + ", but the game refuses to empty " + filled + " at all, so no bay could perform it"));
        if (!drained.emptied().equals(empty))
            throw new VisualTestException("declared the exchange " + filled + " -> " + empty + ", but emptying "
                    + filled + " really yields " + drained.emptied() + " and " + drained.millibuckets() + " mB of "
                    + drained.fluid());
        Tally result = new Tally(new HashMap<>(counts), false);
        add(result, filled, -containers);
        add(result, empty, containers);
        return result.counts();
    }

    /** A copy of {@code counts} with every entry of {@code added} applied. */
    /**
     * {@code counts} after the <b>fill</b> of a fill trip (M31, issue #21): {@code containers} fewer of {@code empty} and
     * that many more of {@code filled}, verified against the routine the bay itself uses
     * ({@code FluidContainers#fillsBack}), so a scenario cannot declare a fill the game would not make. The fluid
     * expectation is not touched: the fluid moved from a tank into the containers, both of which the fluid census counts.
     */
    static Map<ItemKey, Long> filled(Map<ItemKey, Long> counts, ItemKey empty, ItemKey filled, long containers) {
        if (containers <= 0)
            throw new VisualTestException("a fill moves at least one container, not " + containers);
        FluidContainers.Drained contents = FluidContainers.drained(filled)
                .orElseThrow(() -> new VisualTestException("declared the fill " + empty + " -> " + filled
                        + ", but the game refuses to empty " + filled + " at all"));
        if (!contents.emptied().equals(empty) || FluidContainers.fillsBack(empty, contents.fluid())
                .map(FluidContainers.Filled::filled).filter(filled::equals).isEmpty())
            throw new VisualTestException("declared the fill " + empty + " -> " + filled + ", but filling " + empty
                    + " with " + contents.fluid() + " does not give " + filled + " and back");
        Tally result = new Tally(new HashMap<>(counts), false);
        add(result, empty, -containers);
        add(result, filled, containers);
        return result.counts();
    }

    static Map<ItemKey, Long> plusAll(Map<ItemKey, Long> counts, List<ItemStack> added) {
        Tally result = new Tally(new HashMap<>(counts), false);
        for (ItemStack stack : added)
            add(result, stack);
        return result.counts();
    }

    /** {@link #plusAll} under the package mode rule ({@link #takeWithBoxes}): every box counts as itself too. */
    static Map<ItemKey, Long> plusAllWithBoxes(Map<ItemKey, Long> counts, List<ItemStack> added) {
        Tally result = new Tally(new HashMap<>(counts), true);
        for (ItemStack stack : added)
            add(result, stack);
        return result.counts();
    }

    private static void add(Tally counts, ItemStack stack) {
        add(counts, stack, stack.getCount());
    }

    /**
     * Counts {@code copies} items of {@code stack}'s identity — or, when it is a Create package, the contents of
     * {@code copies} such boxes, because the box counts as nothing. {@code copies} may be negative (an expectation
     * being reduced).
     * <p>
     * The contents are read from the {@code create:package_contents} component, <b>never</b> through
     * {@link PackageItem#getContents}: that fills a fixed nine-slot {@code ItemStackHandler} from every slot the
     * component declares ({@code ItemHelper.fillItemStackHandler}), the component permits 256
     * ({@code ItemContainerContents.MAX_SIZE}), and {@code ItemStackHandler.setStackInSlot} throws out of range. A
     * crafted package with ten slots would make the census crash the run instead of reporting on it.
     * <p>
     * A package inside a package is counted the same way. The recursion always terminates: a data component is an
     * immutable value and cannot contain itself, and its depth is bounded by what NBT would accept.
     */
    private static void add(Tally counts, ItemStack stack, long copies) {
        if (stack.isEmpty() || copies == 0)
            return;
        if (HandTruckItem.isLoaded(stack)) {
            addLoadedTruck(counts, stack, copies);
            return;
        }
        if (!PackageItem.isPackage(stack)) {
            put(counts, ItemKey.of(stack), copies);
            return;
        }
        // Package mode's rule (takeWithBoxes): the box is a thing of its own as well as a carrier of its contents.
        if (counts.boxes())
            put(counts, ItemKey.of(stack), copies);
        stack.getOrDefault(AllDataComponents.PACKAGE_CONTENTS, ItemContainerContents.EMPTY)
                .nonEmptyStream()
                .forEach(held -> add(counts, held, copies * held.getCount()));
    }

    /**
     * A loaded hand truck: the empty truck plus the carried container's contents (class comment), or plus the carried
     * pallet's item times its count (ADR-084), as a {@link PalletEntity} counts.
     */
    private static void addLoadedTruck(Tally counts, ItemStack truck, long copies) {
        put(counts, ItemKey.of(HandTruckItem.emptied(truck)), copies);
        HandTruckLoad load = HandTruckItem.load(truck);
        if (load != null)
            for (ItemStack held : HandTruckSpill.contents(load,
                    ServerLifecycleHooks.getCurrentServer().registryAccess()))
                add(counts, held, copies * held.getCount());
        HandTruckPallet pallet = HandTruckItem.palletLoad(truck);
        if (pallet != null)
            add(counts, pallet.item(), copies * pallet.count());
    }

    /** Counts {@code amount} items of {@code key}, a package or a loaded hand truck again as its contents. */
    private static void add(Tally counts, ItemKey key, long amount) {
        if (key.getItem() instanceof PackageItem || key.getItem() instanceof HandTruckItem) {
            add(counts, key.toStack(), amount);
            return;
        }
        put(counts, key, amount);
    }

    private static void put(Tally tally, ItemKey key, long amount) {
        Map<ItemKey, Long> counts = tally.counts();
        long value = counts.getOrDefault(key, 0L) + amount;
        if (value == 0)
            counts.remove(key);
        else
            counts.put(key, value);
    }

    /**
     * A census being built: the counts and whether a package also counts as itself ({@link #takeWithBoxes}). Every
     * census before package mode (issue #40) uses the plain rule, {@code boxes = false}.
     */
    private record Tally(Map<ItemKey, Long> counts, boolean boxes) {
    }
}
