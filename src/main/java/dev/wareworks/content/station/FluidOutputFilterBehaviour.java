package dev.wareworks.content.station;

import java.util.List;
import java.util.Optional;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsFormatter;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.utility.AdventureUtil;

import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.storage.StorageFilterBehaviour;
import dev.wareworks.core.port.PortSettings;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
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
 * <p>
 * <b>The hold board sets whether a pulse may start production</b> (issue #84, ADR-098): row 0 "From stock only" (the
 * default, the behaviour of every output before), row 1 "From stock, else make it" ({@link #makeFluid()}). The board's
 * column means nothing ({@value PortSettings#NO_VALUE} in every cell) and the slot has no amount: a pulse orders the
 * amount box's millibuckets. Because the board is reachable ({@link #acceptsValueSettings()} is constant), Create's
 * {@code ValueSettingsInputHandler} cancels a real player's short click on the server and leaves it to the client's
 * release ({@code ValueSettingsClient#tick} sends a {@code ValueSettingsPacket}, whose server side calls
 * {@code onShortInteract}); a short click still sets the filter, through that path. A {@code FakePlayer} (a Deployer)
 * reaches the amount box first, since Create skips the hit test for one, so it never set this filter and still does
 * not.
 * <p>
 * The option is saved under {@value #MAKE_FLUID_TAG} only while on, so an output at its defaults still hands a
 * schematic print nothing; a print, a load or a data merge without the tag turns it off, exactly as such a tag replaces
 * the filter. In clipboard data it is written always, on or off, and Create's generic {@code Row}/{@code Value} pair is
 * never written or read (the clipboard trap of {@code RequestFilterBehaviour}): a funnel's "exactly" must not switch
 * the option on, and an output's option must not change a funnel's amount or mode.
 */
public class FluidOutputFilterBehaviour extends FilteringBehaviour {
    /** Save, client-packet, schematic and clipboard key of the option (issue #84, ADR-098). */
    public static final String MAKE_FLUID_TAG = "MakeFluid";
    /** Board row of "From stock only". */
    public static final int STOCK_ONLY_ROW = 0;
    /** Board row of "From stock, else make it". */
    public static final int MAKE_ROW = 1;
    /** Create's generic value-settings keys, never carried in this slot's clipboard data. */
    private static final String CLIPBOARD_ROW_TAG = "Row";
    private static final String CLIPBOARD_VALUE_TAG = "Value";

    private ItemStack readFilter = ItemStack.EMPTY;
    private Optional<FluidKey> readFluid = Optional.empty();
    private boolean makeFluid;
    /** A clipboard paste is running: Create's generic {@code Row} (a funnel's "exactly") must not set the option. */
    private boolean pastingClipboard;
    private Runnable makeFluidCallback = () -> {
    };

    public FluidOutputFilterBehaviour(SmartBlockEntity be, ValueBoxTransform slot) {
        super(be, slot);
        forFluids();
        withPredicate(FluidOutputFilterBehaviour::acceptsAsFilter);
    }

    /** Called whenever the option changes (server: the warehouse re-reads the output). */
    public FluidOutputFilterBehaviour withMakeFluidCallback(Runnable callback) {
        this.makeFluidCallback = callback;
        return this;
    }

    /** Whether a pulse the stock cannot serve may start production of the filter fluid. */
    public boolean makeFluid() {
        return makeFluid;
    }

    /**
     * Sets the option as the hold board would.
     *
     * @return whether it changed
     */
    public boolean setMakeFluid(boolean on) {
        if (on == makeFluid)
            return false;
        makeFluid = on;
        blockEntity.setChanged();
        blockEntity.sendData();
        makeFluidCallback.run();
        return true;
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
        if (makeFluid)
            nbt.putBoolean(MAKE_FLUID_TAG, true);
    }

    /**
     * Create's read, then the option: a missing {@value #MAKE_FLUID_TAG} reads as off, so a print, a load or a data
     * merge without it turns the option off, as such a tag replaces the filter. No callback runs (a load is no change a
     * player made).
     */
    @Override
    public void read(CompoundTag nbt, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(nbt, registries, clientPacket);
        makeFluid = nbt.getBoolean(MAKE_FLUID_TAG);
    }

    // --- board ---------------------------------------------------------------------------------------------------

    /** Two rows for the option; the column is no setting (one cell, {@value PortSettings#NO_VALUE}). */
    @Override
    public ValueSettingsBoard createBoard(Player player, BlockHitResult hitResult) {
        return new ValueSettingsBoard(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_MAKE_BOARD), 1, 1,
                List.of(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_MAKE_STOCK_ONLY),
                        WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_MAKE_OR_MAKE)),
                new ValueSettingsFormatter(this::formatValue));
    }

    @Override
    public MutableComponent formatValue(ValueSettings value) {
        return Component.literal(PortSettings.NO_VALUE);
    }

    /** The cursor opens on the current option. */
    @Override
    public ValueSettings getValueSettings() {
        return new ValueSettings(makeFluid ? MAKE_ROW : STOCK_ONLY_ROW, 1);
    }

    /**
     * Reads the row only (row 0 off, any other row on) and never touches Create's {@code count} or {@code upTo}, which
     * this slot does not use. Ignored during a clipboard paste: there {@code Row} is Create's generic pair.
     */
    @Override
    public void setValueSettings(Player player, ValueSettings settings, boolean ctrlDown) {
        if (pastingClipboard)
            return;
        if (setMakeFluid(settings.row() != STOCK_ONLY_ROW))
            playFeedbackSound(this);
    }

    /** Constant, so the option stays reachable whatever sits in the slot (a bucket does not stack). */
    @Override
    public boolean acceptsValueSettings() {
        return true;
    }

    /** Constant too, so Create's renderer always shows {@link #getAmountTip()}, the only hint that the board exists. */
    @Override
    public boolean isCountVisible() {
        return true;
    }

    @Override
    public MutableComponent getAmountTip() {
        return WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_MAKE_TIP);
    }

    /** No count: the amount per pulse is on its own box. */
    @Override
    public MutableComponent getCountLabelForValueBox() {
        return Component.literal("");
    }

    /**
     * A player in adventure mode does not interact with the slot: Create's {@code ValueSettingsInputHandler} already
     * refuses such a click ({@code canInteract}), and Create's clipboard paste asks only this, so without it an adventure
     * player could switch the option and the filter with a clipboard.
     */
    @Override
    public boolean mayInteract(Player player) {
        return !AdventureUtil.isAdventure(player) && super.mayInteract(player);
    }

    // --- clipboard -----------------------------------------------------------------------------------------------

    /** Create's filter entry, the option always (on or off), and never Create's generic {@code Row}/{@code Value}. */
    @Override
    public boolean writeToClipboard(HolderLookup.Provider registries, CompoundTag tag, Direction side) {
        super.writeToClipboard(registries, tag, side);
        tag.remove(CLIPBOARD_ROW_TAG);
        tag.remove(CLIPBOARD_VALUE_TAG);
        tag.putBoolean(MAKE_FLUID_TAG, makeFluid);
        return true;
    }

    /**
     * Create's paste (the filter), with its generic {@code Row} ignored, then the option from {@value #MAKE_FLUID_TAG}
     * when the clipboard has it (a funnel's clipboard has not, and leaves the option as it is). A player who may not
     * interact changes nothing.
     */
    @Override
    public boolean readFromClipboard(HolderLookup.Provider registries, CompoundTag tag, Player player, Direction side,
                                     boolean simulate) {
        if (!mayInteract(player))
            return false;
        boolean result;
        pastingClipboard = true;
        try {
            result = super.readFromClipboard(registries, tag, player, side, simulate);
        } finally {
            pastingClipboard = false;
        }
        boolean hasOption = tag.contains(MAKE_FLUID_TAG, Tag.TAG_BYTE);
        if (hasOption && !simulate && !getWorld().isClientSide)
            setMakeFluid(tag.getBoolean(MAKE_FLUID_TAG));
        return result || hasOption;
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
