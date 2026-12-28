package dev.wareworks.content.station;

import java.util.List;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsFormatter;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;

import dev.wareworks.core.port.FluidAmountSteps;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The amount one redstone pulse at a fluid output orders (issue #77, ADR-094), {@value FluidAmountSteps#MIN_MB} to
 * {@value FluidAmountSteps#MAX_MB} mB, default {@value FluidAmountSteps#DEFAULT_MB}.
 * <p>
 * <b>Set on Create's board, not with the wheel.</b> Create 6.0.10 has no mouse-wheel stepping on value boxes
 * ({@code ScrollValueHandler} only animates the wrench cog): a value is set on the {@code ValueSettingsScreen} board
 * that holding use on the box opens. The board has three rows ({@link FluidAmountSteps}): single millibuckets 1 to 40,
 * steps of 25 up to 1000 and steps of 100 up to 4000. The default of one bucket is row 2, column 10; 250 mB is row 1,
 * column 10. Inside the board the wheel moves one column and Shift one milestone.
 * <p>
 * <b>A Crane Fluid Tank or a wrench bypasses the box</b> ({@link FluidOutputFilterBehaviour#bypasses}), for the same
 * reason as on the filter slot: {@code ValueSettingsInputHandler} would otherwise cancel the click at {@code testHit}
 * and open the hold board instead of fitting the tank.
 * <p>
 * Saved under {@value #AMOUNT_TAG} only away from the default (a missing key reads as the default, a value out of range is clamped), not under
 * Create's {@code ScrollValue}; safe NBT, so a schematic and a clipboard carry it.
 */
public class FluidAmountBehaviour extends ScrollValueBehaviour {
    /** Save, packet and schematic key of the amount. */
    public static final String AMOUNT_TAG = "AmountMb";
    /** Create's clipboard key of this box. */
    public static final String CLIPBOARD_KEY = "FluidAmount";

    public FluidAmountBehaviour(SmartBlockEntity be, ValueBoxTransform slot) {
        super(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_AMOUNT), be, slot);
        between(FluidAmountSteps.MIN_MB, FluidAmountSteps.MAX_MB);
        value = FluidAmountSteps.DEFAULT_MB;
        withFormatter(String::valueOf);
    }

    /** The amount per pulse, in millibuckets. */
    public int amountMb() {
        return FluidAmountSteps.clamp(value);
    }

    @Override
    public boolean bypassesInput(ItemStack mainhandItem) {
        return FluidOutputFilterBehaviour.bypasses(mainhandItem);
    }

    @Override
    public ValueSettingsBoard createBoard(Player player, BlockHitResult hitResult) {
        List<Component> rows = List.of(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_AMOUNT_ROW_ONES),
                WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_AMOUNT_ROW_QUARTERS),
                WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_AMOUNT_ROW_HUNDREDS));
        return new ValueSettingsBoard(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_AMOUNT),
                FluidAmountSteps.MAX_COLUMN, FluidAmountSteps.MILESTONE, rows,
                new ValueSettingsFormatter(settings -> Component.literal(
                        FluidAmountSteps.mbOf(settings.row(), settings.value()) + " mB")));
    }

    @Override
    public ValueSettings getValueSettings() {
        int[] cell = FluidAmountSteps.settingsOf(amountMb());
        return new ValueSettings(cell[0], cell[1]);
    }

    @Override
    public void setValueSettings(Player player, ValueSettings valueSetting, boolean ctrlDown) {
        int mb = FluidAmountSteps.mbOf(valueSetting.row(), valueSetting.value());
        if (mb == amountMb())
            return;
        setValue(mb);
        playFeedbackSound(this);
    }

    @Override
    public void write(CompoundTag nbt, HolderLookup.Provider registries, boolean clientPacket) {
        // Only away from the default: an output at its defaults hands a schematic print nothing.
        if (amountMb() != FluidAmountSteps.DEFAULT_MB)
            nbt.putInt(AMOUNT_TAG, amountMb());
    }

    @Override
    public void read(CompoundTag nbt, HolderLookup.Provider registries, boolean clientPacket) {
        value = nbt.contains(AMOUNT_TAG, Tag.TAG_ANY_NUMERIC) ? FluidAmountSteps.clamp(nbt.getInt(AMOUNT_TAG))
                : FluidAmountSteps.DEFAULT_MB;
    }

    @Override
    public String getClipboardKey() {
        return CLIPBOARD_KEY;
    }
}
