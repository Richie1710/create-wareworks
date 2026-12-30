package dev.wareworks.content.selector;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.content.logistics.filter.FilterItem;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.item.ItemHelper;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The one way a Recipe Selector writes a filter (ADR-085, ADR-101): shared by the machine role ({@link SelectorMachine})
 * and the output role ({@link SelectorOutlet}), so both follow the same rules. A filter that already names the item is
 * left alone, a filter item (List, Attribute or Package Filter) is never overwritten (I6, because
 * {@link FilteringBehaviour#setFilter} would not give it back), a busy machine is not switched when the caller asks for
 * an idle one, and every write is read back.
 */
final class SelectorFilterWrite {
    private SelectorFilterWrite() {
    }

    /** What {@code filter} names now ({@link ItemStack#EMPTY} without a filter). */
    static ItemStack current(@Nullable FilteringBehaviour filter) {
        return filter == null ? ItemStack.EMPTY : filter.getFilter();
    }

    /** Whether {@code filter} names exactly {@code item} (the item, never its components). */
    static boolean reads(@Nullable FilteringBehaviour filter, Item item) {
        return ItemHelper.sameItem(current(filter), new ItemStack(item));
    }

    /** Whether {@code filter} holds a List, Attribute or Package Filter, which a selector never overwrites (I6). */
    static boolean holdsFilterItem(@Nullable FilteringBehaviour filter) {
        return current(filter).getItem() instanceof FilterItem;
    }

    /**
     * Another Recipe Selector that writes the filter at {@code filterPos} (I8): one of its six neighbours whose
     * selector serves it, other than {@code caller}. Six bounded lookups, never a chunk load.
     */
    static Optional<BlockPos> otherWriter(Level level, BlockPos filterPos, BlockPos caller) {
        for (Direction side : Direction.values()) {
            BlockPos neighbour = filterPos.relative(side);
            if (neighbour.equals(caller) || !level.isLoaded(neighbour))
                continue;
            if (level.getBlockEntity(neighbour) instanceof RecipeSelectorBlockEntity selector
                    && !selector.isRemoved() && selector.machinePos().equals(filterPos))
                return Optional.of(neighbour);
        }
        return Optional.empty();
    }

    /**
     * Sets {@code filter} to {@code result}: already set, never over a filter item, only when {@code idle} says so,
     * and read back. {@code beforeWrite} runs right before the write, so the caller can record its pending selection
     * before {@link FilteringBehaviour#setFilter} notifies the neighbours (design §6.1).
     */
    static SelectorMachine.ApplyResult apply(@Nullable FilteringBehaviour filter, Item result, BooleanSupplier idle,
            Runnable beforeWrite) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(idle, "idle");
        Objects.requireNonNull(beforeWrite, "beforeWrite");
        if (filter == null)
            return SelectorMachine.ApplyResult.REFUSED;
        if (reads(filter, result))
            return SelectorMachine.ApplyResult.ALREADY;
        if (holdsFilterItem(filter))
            return SelectorMachine.ApplyResult.FILTER_ITEM;
        if (!idle.getAsBoolean())
            return SelectorMachine.ApplyResult.BUSY;
        beforeWrite.run();
        if (!filter.setFilter(new ItemStack(result)))
            return SelectorMachine.ApplyResult.REFUSED;
        return reads(filter, result) ? SelectorMachine.ApplyResult.SET : SelectorMachine.ApplyResult.REFUSED;
    }
}
