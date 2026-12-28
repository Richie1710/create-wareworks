package dev.wareworks.content.station;

import java.util.Optional;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.storage.StorageFilterBehaviour;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.Tags;

/**
 * The fluid filter of a fluid output (issue #77, ADR-094): which fluid each redstone pulse orders. Create's own filter
 * slot ({@link #forFluids()}), clicked with a filled container; an empty hand clears it.
 * <p>
 * <b>Only a container whose fluid travels through its own bucket exactly</b> is accepted
 * ({@link #acceptsAsFilter}, {@link FluidContainers#roundTripsThroughBucket}): a crane job names its fluid by the filled
 * bucket (ADR-093), so a fluid without a bucket, or with data components a plain bucket does not carry, could be
 * ordered but never delivered. A stick, a List Filter and the Crane Fluid Tank (which has no item fluid capability) are
 * refused with Create's own "invalid item" message.
 * <p>
 * <b>A Crane Fluid Tank or a wrench bypasses the slot</b> ({@link #bypassesInput}). Create's
 * {@code ValueSettingsInputHandler} cancels the right-click as soon as a box's {@code testHit} hits, before any
 * {@code canShortInteract} check, so an item's own {@code useOn} would never run on the box; a bypassing behaviour is
 * skipped there and in {@code ValueSettingsClient#tick}, and its box is drawn passive. The tank's fitting and the
 * wrench's rotation and pick-up therefore work on the whole face, boxes included. {@code canShortInteract} keeps
 * Create's rule (a Mechanical Arm is placed, not set as the filter).
 * <p>
 * Saved under Create's {@code Filter} key, only while set; safe NBT, so a schematic and a clipboard carry it.
 */
public class FluidOutputFilterBehaviour extends FilteringBehaviour {
    private ItemStack readFilter = ItemStack.EMPTY;
    private Optional<FluidKey> readFluid = Optional.empty();

    public FluidOutputFilterBehaviour(SmartBlockEntity be, ValueBoxTransform slot) {
        super(be, slot);
        forFluids();
        withPredicate(FluidOutputFilterBehaviour::acceptsAsFilter);
    }

    /** Whether {@code stack} may be the filter: a filled container whose fluid round-trips through its bucket. */
    public static boolean acceptsAsFilter(ItemStack stack) {
        return FluidContainers.contentsOf(stack).map(contents -> acceptsFluid(contents.fluid())).orElse(false);
    }

    /** Whether {@code fluid} may be a fluid output's filter fluid: it travels through its own bucket exactly. */
    public static boolean acceptsFluid(FluidKey fluid) {
        return FluidContainers.roundTripsThroughBucket(fluid);
    }

    /** Whether a click with {@code stack} skips the boxes: a Crane Fluid Tank, or any wrench. */
    public static boolean bypasses(ItemStack stack) {
        if (stack.isEmpty())
            return false;
        return stack.getItem() instanceof CraneFluidTankItem || stack.is(Tags.Items.TOOLS_WRENCH)
                || AllItems.WRENCH.isIn(stack);
    }

    /**
     * Writes Create's {@code Filter} entry only while a filter is set, as a sample of one, and none of Create's amount
     * keys (this slot has no amount): an output at its defaults hands a schematic print nothing.
     */
    @Override
    public void write(CompoundTag nbt, HolderLookup.Provider registries, boolean clientPacket) {
        StorageFilterBehaviour.writeSample(this, nbt, registries);
    }

    @Override
    public boolean bypassesInput(ItemStack mainhandItem) {
        return bypasses(mainhandItem);
    }

    /**
     * The fluid the filter names; empty without a filter, and for a stored filter that no longer passes (a mod changed
     * its bucket). Cached against the filter stack, which Create replaces on every change.
     */
    public Optional<FluidKey> filterFluid() {
        ItemStack filter = getFilter();
        if (filter != readFilter) {
            readFilter = filter;
            readFluid = FluidContainers.contentsOf(filter).map(FluidContainers.Contents::fluid)
                    .filter(FluidOutputFilterBehaviour::acceptsFluid);
        }
        return readFluid;
    }
}
