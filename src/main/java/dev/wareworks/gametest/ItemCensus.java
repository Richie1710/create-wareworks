package dev.wareworks.gametest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllEntityTypes;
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
import dev.wareworks.content.remote.WarehouseRemoteItem;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.WarehouseStationBlockEntity;
import dev.wareworks.content.storage.PalletEntity;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.registry.WareworksDataComponents;
import dev.wareworks.registry.WareworksEntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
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
 * Counts every item of a GameTest by exact identity ({@link ItemKey}: item and components), for the item conservation
 * invariant ({@code docs/warehouse-system.md} §8): all inventories with an item capability (chests, hoppers, depots), all
 * station buffers, all crane handling heads, the claws of Create mechanical arms and all item entities inside the test
 * bounds. Nothing is counted twice: stations and docks are read through their own API, arms through their save data
 * ({@link MechanicalArmFixture#heldItem}), everything else through {@code Capabilities.ItemHandler.BLOCK} — where the
 * second half of a <b>double</b> chest is skipped, because both halves answer the same handler — but only while the half
 * that is counted lies inside the bounds itself ({@link #isSecondChestHalf}).
 * <p>
 * <b>A Create package counts as its contents and the box itself counts as nothing</b> (M26), wherever it turns up — in
 * an inventory, in a station buffer, on a handling head, in an arm's claw, or lying in the world as a
 * {@link PackageEntity}, which is a {@code LivingEntity} and therefore invisible to the item-entity sweep. That is the
 * only rule under which packing and unpacking conserve items: a Packager builds the box out of nothing and destroys it
 * again on the way in, so counting the box would report 64 iron vanishing into one {@code create:package}. The
 * expectation builders ({@link #of}, {@link #change}) apply the same rule, so a test states what it fed in the terms it
 * fed it and the census agrees. See {@link #add(Map, ItemStack, long)}.
 * <p>
 * <b>A pallet counts as its contents and the pallet itself as nothing</b> (M28): the load of a broken rack bay lies in
 * the world as one {@link PalletEntity}, which is neither an {@code ItemEntity} nor a block with an item capability,
 * so without this branch a broken brass bay could delete 65 536 items while every conservation test reported PASS. A
 * pallet is a new <b>carrier</b>, exactly as a package is, and not a fifth place an item can be
 * ({@code docs/warehouse-system.md} §8).
 * <p>
 * <b>What a container item holds is not counted here</b> (M30): the fluid inside a bucket is {@link FluidCensus}'s
 * business, and the two censuses only state something true together ({@link FluidCensus#assertConserved}). The one
 * place this census has to know about fluid at all is {@link #exchange}, the declared and verified container
 * exchange — the only move under which an item in this mod legitimately changes identity.
 * <p>
 * <b>Players are counted only when a test names them</b> (M32, issue #24): everything in their inventory (main slots,
 * armour and offhand) and on their cursor. A GameTest's mock and fake players are no entities of the level, so no
 * sweep above can see them, and a craft at a warehouse terminal moves items between the terminal's buffer and the
 * crafting player's own inventory — without this term every craft would read as items vanishing from the buffer.
 * <p>
 * A census reads every block position of the test bounds once, which is fine for tests (a few thousand lookups).
 */
final class ItemCensus {
    private ItemCensus() {
    }

    /**
     * Positive counts per item key inside the test bounds, plus everything {@code players} hold
     * ({@link #addPlayer}).
     */
    static Map<ItemKey, Long> take(GameTestHelper helper, Player... players) {
        ServerLevel level = helper.getLevel();
        AABB bounds = helper.getBounds();
        BoundingBox box = new BoundingBox(Mth.floor(bounds.minX), Mth.floor(bounds.minY), Mth.floor(bounds.minZ),
                Mth.ceil(bounds.maxX) - 1, Mth.ceil(bounds.maxY) - 1, Mth.ceil(bounds.maxZ) - 1);
        Map<ItemKey, Long> counts = new HashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(),
                box.maxZ())) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null)
                continue;
            if (be instanceof WarehouseStationBlockEntity station) {
                InventorySnapshot<ItemKey> buffer = station.bufferedItems();
                for (ItemKey key : buffer.keys())
                    add(counts, key, buffer.count(key));
                // A fluid output's fitted stock tank (issue #77) is a plain item, like a dock's: its fluid is the
                // output's stock tank, which FluidCensus reads through the output's null view.
                if (station instanceof FluidOutputBlockEntity output)
                    add(counts, output.fittedTankItem());
            } else if (be instanceof StackerCraneBlockEntity crane) {
                for (HeldItems.Entry entry : crane.heldItems().entries())
                    add(counts, entry.key(), entry.count());
                // A fitted Crane Beacon is an item in the dock's upgrade slot, and so is a fitted Crane Fluid Tank
                // (issue #70): the plain item, because its fluid is in the dock's tank, which FluidCensus reads
                // through the dock's null view. Taken out, the item carries the fluid and is another key.
                add(counts, crane.beacon());
                add(counts, crane.fluidTankItem());
            } else if (be instanceof ArmBlockEntity arm) {
                add(counts, MechanicalArmFixture.heldItem(arm, level.registryAccess()));
            } else {
                // Both halves of a double chest answer the <b>same</b> 54-slot handler, so only one of them may be counted
                // (M18, issue #13, which needs a real double chest to prove that a collecting port never reads an
                // inventory its own aisle already indexes). The right half is the one skipped; a single chest is counted
                // as it always was.
                if (isSecondChestHalf(level.getBlockState(pos), pos, box))
                    continue;
                IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos.immutable(), null);
                if (handler == null)
                    continue;
                for (int slot = 0; slot < handler.getSlots(); slot++)
                    add(counts, handler.getStackInSlot(slot));
            }
        }
        for (ItemEntity entity : helper.getEntities(EntityType.ITEM))
            add(counts, entity.getItem());
        // A package lying in the world is never an ItemEntity: NeoForge swaps it for a PackageEntity, a LivingEntity
        // the sweep above cannot see (Item#hasCustomEntity, NeoForgeEventHandler#onEntityJoinWorld). That swap is
        // deferred by one server task, so a test that drops a package must let a tick pass before it counts again.
        for (PackageEntity entity : helper.getEntities(AllEntityTypes.PACKAGE.get()))
            add(counts, entity.getBox());
        // The load of a broken rack bay: one entity carrying one item type and a count, which no sweep above can see
        // (M28). It is read through the entity's own API rather than its item capability, so that a census never
        // depends on a capability registration being present.
        for (PalletEntity pallet : helper.getEntities(WareworksEntityTypes.PALLET.get()))
            pallet.carriedKey().ifPresent(key -> add(counts, key, pallet.carriedCount()));
        for (Player player : players)
            addPlayer(counts, player);
        return counts;
    }

    /**
     * What {@code player} holds: every slot of the inventory (main slots, armour, offhand) and the stack on the cursor
     * of the menu they have open — and of their own inventory menu as well when that is another one, because a cursor
     * stack belongs to a menu and not to the player, so a test that swaps the open menu must not lose it.
     */
    private static void addPlayer(Map<ItemKey, Long> counts, Player player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
            add(counts, inventory.getItem(slot));
        add(counts, player.containerMenu.getCarried());
        if (player.inventoryMenu != player.containerMenu)
            add(counts, player.inventoryMenu.getCarried());
    }

    /**
     * Whether {@code state} at {@code pos} is the half of a double chest whose contents the other half already reports —
     * which is only true when that other half is inside {@code box} and is really visited.
     * <p>
     * A double chest straddling the census boundary with its counted half outside would otherwise vanish from the census
     * entirely, and an item lost or duplicated inside it would stop failing the run (M18 review). That is exactly the
     * boundary a scenario puts a player's machine on.
     */
    private static boolean isSecondChestHalf(BlockState state, BlockPos pos, BoundingBox box) {
        if (!state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) != ChestType.RIGHT)
            return false;
        return box.isInside(pos.relative(ChestBlock.getConnectedDirection(state)));
    }

    /**
     * Fails the test unless the census equals {@code expected} exactly (no missing, extra or changed keys), counting
     * what {@code players} hold as well.
     */
    static void assertEquals(GameTestHelper helper, Map<ItemKey, Long> expected, String context, Player... players) {
        Map<ItemKey, Long> actual = take(helper, players);
        if (!actual.equals(expected))
            helper.fail("item conservation violated (" + context + "): expected " + describe(expected) + " but found "
                    + describe(actual));
    }

    /**
     * A mutable expectation map from key/count pairs ({@code ItemKey, Number, ItemKey, Number, ...}). A package key
     * contributes its contents, exactly as the census counts it.
     */
    static Map<ItemKey, Long> of(Object... keyCounts) {
        Map<ItemKey, Long> expected = new HashMap<>();
        for (int i = 0; i + 1 < keyCounts.length; i += 2)
            add(expected, (ItemKey) keyCounts[i], ((Number) keyCounts[i + 1]).longValue());
        return expected;
    }

    /**
     * Adds {@code delta} (may be negative) to {@code key} in an expectation map, dropping zero counts. A package key
     * again contributes its contents, so feeding one box of 64 iron changes the expectation by 64 iron.
     */
    static void change(Map<ItemKey, Long> expected, ItemKey key, long delta) {
        add(expected, key, delta);
    }

    /**
     * Declares a <b>container exchange</b> on an item expectation — {@code containers} fewer of {@code filled} and
     * that many more of {@code empty} — after verifying against the game that this is really what emptying
     * {@code filled} does (M30, issue #21).
     * <p>
     * An exchange is the one move that changes the item census while the fluid census stands still: the fluid leaves
     * the container and enters the bay's tank, both of which {@link FluidCensus} counts, so the <b>fluid expectation
     * is not touched here</b> and a transfer that lost a drop still fails {@link FluidCensus#assertConserved}. It is
     * also the only move in this mod under which an item legitimately changes identity, which is why it may not simply
     * be written by hand: a test that declared {@code lava_bucket -> glass_bottle} would make its own census agree
     * with a bug.
     * <p>
     * The verification is {@link FluidContainers#drained}, i.e. the <b>same routine the bay uses</b>, run on a
     * single-item probe that touches nothing in the world. A test can therefore declare only the exchange the game
     * performs, and never a fake one — the discipline M28 used for the pallet branch, applied to the first carrier in
     * this mod that is not an item at all.
     */
    static void exchange(GameTestHelper helper, Map<ItemKey, Long> expected, ItemKey filled, ItemKey empty,
            long containers) {
        if (containers <= 0)
            helper.fail("an exchange moves at least one container, not " + containers);
        FluidContainers.Drained drained = FluidContainers.drained(filled).orElse(null);
        if (drained == null)
            helper.fail("declared the exchange " + filled + " -> " + empty + ", but the game refuses to empty "
                    + filled + " at all, so no bay could perform it");
        else if (!drained.emptied().equals(empty))
            helper.fail("declared the exchange " + filled + " -> " + empty + ", but emptying " + filled
                    + " really yields " + drained.emptied() + " and " + drained.millibuckets() + " mB of "
                    + drained.fluid());
        change(expected, filled, -containers);
        change(expected, empty, containers);
    }

    /**
     * Declares the <b>fill</b> of a fill trip on an item expectation — {@code containers} fewer of {@code empty} and that
     * many more of {@code filled} — after verifying against the game that this is really what filling {@code empty}
     * with {@code filled}'s fluid gives, and what draining it gives back (M31, issue #21, ADR-073).
     * <p>
     * The mirror of {@link #exchange}: the fluid leaves a bay's tank and enters the containers, both of which
     * {@link FluidCensus} counts, so the fluid expectation is not touched here. The verification is
     * {@link FluidContainers#fillsBack}, the <b>same routine the bay uses</b>, so a test cannot declare a fill the game
     * would not make.
     */
    static void fill(GameTestHelper helper, Map<ItemKey, Long> expected, ItemKey empty, ItemKey filled,
            long containers) {
        if (containers <= 0)
            helper.fail("a fill moves at least one container, not " + containers);
        FluidContainers.Drained contents = FluidContainers.drained(filled).orElse(null);
        if (contents == null || !contents.emptied().equals(empty))
            helper.fail("declared the fill " + empty + " -> " + filled + ", but emptying " + filled + " does not give "
                    + empty + " back" + (contents == null ? "" : " (it gives " + contents.emptied() + ")"));
        else if (FluidContainers.fillsBack(empty, contents.fluid()).map(FluidContainers.Filled::filled)
                .filter(filled::equals).isEmpty())
            helper.fail("declared the fill " + empty + " -> " + filled + ", but filling " + empty + " with "
                    + contents.fluid() + " does not give " + filled);
        change(expected, empty, -containers);
        change(expected, filled, containers);
    }

    private static void add(Map<ItemKey, Long> counts, ItemStack stack) {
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
     * <p>
     * A Warehouse Remote (issue #44) counts without its link: linking, relinking and unlinking change the stack's
     * components, not the items there are.
     */
    private static void add(Map<ItemKey, Long> counts, ItemStack stack, long copies) {
        if (stack.isEmpty() || copies == 0)
            return;
        if (WarehouseRemoteItem.link(stack) != null) {
            ItemStack unlinked = stack.copy();
            unlinked.remove(WareworksDataComponents.REMOTE_LINK.get());
            put(counts, ItemKey.of(unlinked), copies);
            return;
        }
        if (HandTruckItem.isLoaded(stack)) {
            addLoadedTruck(counts, stack, copies);
            return;
        }
        if (!PackageItem.isPackage(stack)) {
            put(counts, ItemKey.of(stack), copies);
            return;
        }
        stack.getOrDefault(AllDataComponents.PACKAGE_CONTENTS, ItemContainerContents.EMPTY)
                .nonEmptyStream()
                .forEach(held -> add(counts, held, copies * held.getCount()));
    }

    /**
     * A loaded hand truck (issue #37) counts as the empty truck plus what the carried container holds, and the carried
     * container itself as nothing — it is a block, not an item, before and after the truck. Under that rule loading and
     * unloading conserve items exactly; a truck that tips over adds the container's block item, which a test declares.
     * A carried pallet (ADR-084) counts as its item times its count, as a {@link PalletEntity} does, so lifting it,
     * carrying it, putting it into a bay and setting it down again all conserve exactly.
     */
    private static void addLoadedTruck(Map<ItemKey, Long> counts, ItemStack truck, long copies) {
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

    /** Counts {@code amount} items of {@code key}, a package again as its contents. */
    private static void add(Map<ItemKey, Long> counts, ItemKey key, long amount) {
        if (key.getItem() instanceof PackageItem || key.getItem() instanceof HandTruckItem
                || key.getItem() instanceof WarehouseRemoteItem) {
            add(counts, key.toStack(), amount);
            return;
        }
        put(counts, key, amount);
    }

    private static void put(Map<ItemKey, Long> counts, ItemKey key, long amount) {
        long value = counts.getOrDefault(key, 0L) + amount;
        if (value == 0)
            counts.remove(key);
        else
            counts.put(key, value);
    }

    /**
     * A stable, readable rendering of a census, sorted by the keys' text. Unequal keys with the same text — one item
     * split into several keys, the symptom of a hash that breaks its key's equality (issue #27) — are listed as one
     * entry with their sum and every part, never folded into the last one seen.
     */
    static <K> String describe(Map<K, Long> counts) {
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
}
