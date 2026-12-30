package dev.wareworks.content.selector;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.pipes.SmartFluidPipeBlockEntity;
import com.simibubi.create.content.logistics.funnel.AbstractFunnelBlock;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An output of a selector station whose filter a Recipe Selector sets to the station's line key (issue #88, ADR-101):
 * a brass funnel or brass belt funnel (items), or a Smart Fluid Pipe (fluids, by the filled bucket of a fluid line).
 * <p>
 * Like {@link SelectorMachine}, a resolved outlet is a view of one block entity in one tick and holds nothing over a
 * tick. It has no idleness of its own: whether a line may switch is always the machine's call, so {@link #apply} never
 * answers {@link SelectorMachine.ApplyResult#BUSY}. The write itself is {@link SelectorFilterWrite}'s, the same as the
 * machine's (never over a filter item, read back).
 */
public final class SelectorOutlet {
    /** What kind of output a selector serves. Saved by {@link #name()}, so a constant is never renamed. */
    public enum Kind {
        /** A brass funnel or a brass belt funnel: its item filter. */
        FUNNEL,
        /** A Smart Fluid Pipe: its fluid filter. */
        SMART_PIPE;

        /** The kind saved as {@code name}, if it is one. */
        public static Optional<Kind> byName(String name) {
            if (name == null)
                return Optional.empty();
            String upper = name.toUpperCase(Locale.ROOT);
            for (Kind kind : values()) {
                if (kind.name().equals(upper))
                    return Optional.of(kind);
            }
            return Optional.empty();
        }
    }

    /** Why a block is no output a selector could serve. */
    public enum Refusal {
        /** Nothing with a filter a selector knows as an output. */
        NO_OUTLET,
        /** An andesite funnel or andesite belt funnel: it has no filter. */
        NOT_FILTERING
    }

    private final Level level;
    private final BlockPos pos;
    private final Kind kind;
    private final BlockEntity block;
    private final FilteringBehaviour filter;

    private SelectorOutlet(Level level, BlockPos pos, Kind kind, BlockEntity block, FilteringBehaviour filter) {
        this.level = level;
        this.pos = pos.immutable();
        this.kind = kind;
        this.block = block;
        this.filter = filter;
    }

    /**
     * The output at {@code pos}, if a selector can serve it there: a brass funnel, a brass belt funnel or a Smart Fluid
     * Pipe with its filter. The caller has checked {@code level.isLoaded(pos)}.
     */
    public static Optional<SelectorOutlet> resolve(Level level, BlockPos pos) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || be.isRemoved())
            return Optional.empty();
        Kind kind;
        if (be instanceof FunnelBlockEntity) {
            BlockState state = be.getBlockState();
            if (!AllBlocks.BRASS_FUNNEL.has(state) && !AllBlocks.BRASS_BELT_FUNNEL.has(state))
                return Optional.empty();
            kind = Kind.FUNNEL;
        } else if (be instanceof SmartFluidPipeBlockEntity) {
            kind = Kind.SMART_PIPE;
        } else {
            return Optional.empty();
        }
        FilteringBehaviour filter = BlockEntityBehaviour.get(be, FilteringBehaviour.TYPE);
        if (filter == null)
            return Optional.empty();
        return Optional.of(new SelectorOutlet(level, pos, kind, be, filter));
    }

    /** Why the block at {@code pos} is no output a selector serves; meaningful only where {@link #resolve} found none. */
    public static Refusal refusalAt(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof FunnelBlockEntity ? Refusal.NOT_FILTERING : Refusal.NO_OUTLET;
    }

    /**
     * Whether the cell {@code plate} is beside a Basin (one of its four horizontal neighbours is one). A selector's
     * plate there would stand where the Basin's spout may turn (R5). Four bounded reads, never a chunk load.
     */
    public static boolean besideABasin(Level level, BlockPos plate) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos neighbour = plate.relative(side);
            if (!level.isLoaded(neighbour))
                continue;
            if (AllBlocks.BASIN.has(level.getBlockState(neighbour))
                    || level.getBlockEntity(neighbour) instanceof BasinBlockEntity)
                return true;
        }
        return false;
    }

    public Kind kind() {
        return kind;
    }

    /** Where the filter is: the funnel or the pipe itself. */
    public BlockPos filterPos() {
        return pos;
    }

    /** The block's name, as the game shows it (Brass Funnel, Brass Belt Funnel, Smart Fluid Pipe). */
    public Component name() {
        return block.getBlockState().getBlock().getName();
    }

    /** The outlet's filter (never {@code null} for a resolved outlet). */
    public FilteringBehaviour filter() {
        return filter;
    }

    /** What the filter names now. */
    public ItemStack currentFilter() {
        return SelectorFilterWrite.current(filter);
    }

    /** Whether the filter names exactly {@code item} (the item, never its components). */
    public boolean filterReads(Item item) {
        return SelectorFilterWrite.reads(filter, item);
    }

    /** Whether the filter holds a List, Attribute or Package Filter, which a selector never overwrites (I6). */
    public boolean holdsFilterItem() {
        return SelectorFilterWrite.holdsFilterItem(filter);
    }

    /** Another Recipe Selector that writes this outlet's filter (I8), other than {@code caller}. */
    public Optional<BlockPos> otherWriter(BlockPos caller) {
        return SelectorFilterWrite.otherWriter(level, pos, caller);
    }

    /**
     * Whether this outlet feeds the machine at {@code machinePos} instead of taking its output (R10): a funnel (not a
     * belt funnel) that inserts into the block it is attached to, and that block is the machine.
     */
    public boolean feeds(BlockPos machinePos) {
        BlockState state = block.getBlockState();
        if (!(state.getBlock() instanceof FunnelBlock) || state.getBlock() instanceof BeltFunnelBlock)
            return false;
        if (state.getValue(FunnelBlock.EXTRACTING))
            return false;
        Direction facing = AbstractFunnelBlock.getFunnelFacing(state);
        return facing != null && pos.relative(facing.getOpposite()).equals(machinePos);
    }

    /**
     * Sets the filter to {@code result}: already set, never over a filter item, read back. Never
     * {@link SelectorMachine.ApplyResult#BUSY}: the caller has asked the machine whether the line may switch.
     * {@code beforeWrite} runs right before the write (design §6.1).
     */
    public SelectorMachine.ApplyResult apply(Item result, Runnable beforeWrite) {
        return SelectorFilterWrite.apply(filter, result, () -> true, beforeWrite);
    }
}
