package dev.wareworks.content.crane;

import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * The Crane Door Sill's item (issue #64, design §5.1).
 * <ul>
 * <li><b>Used on a rail</b> (not a sill, not sneaking): swaps it for a sill in one step
 * ({@link CraneDoorPlacement#swapRail}), so the warehouse never sees a gap; one sill is used and the rail goes back into
 * the player's inventory (neither in creative). A closed rail and a rail at a corner, junction or cross are refused with
 * a message. The server decides; the client only swings.</li>
 * <li><b>Sneak-used on a rail</b>, or <b>placed anywhere else</b>: ordinary placement, so a player can extend a run;
 * only into a straight run of rails ({@link CraneDoorPlacement#straightRunAxis}), refused with a message at a corner, a
 * junction or a cross.</li>
 * </ul>
 * On the server {@code ItemStack#useOn} runs inside NeoForge's placement capture, which posts the
 * {@code EntityPlaceEvent} only <b>after</b> this method returned and, if a protection mod cancels it, puts the rail and
 * the sill stack back. So the rail is not given here: the swap records its payout
 * ({@link CraneDoorPlacement#expectSwap}) and the sill's {@code onPlace} over the rail pays it, which runs only once the
 * placement stood; a cancelled swap gives nothing.
 */
public class CraneDoorSillItem extends BlockItem {
    public CraneDoorSillItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (!CraneDoorPlacement.isSwappableRail(level.getBlockState(pos))
                || player != null && player.isSecondaryUseActive())
            return super.useOn(context);
        if (level.isClientSide)
            return InteractionResult.SUCCESS; // the server decides; this only swings the arm
        ItemStack stack = context.getItemInHand();
        if (player != null && !player.mayUseItemAt(pos, context.getClickedFace(), stack))
            return InteractionResult.FAIL;
        CraneDoorPlacement.expectSwap(level, pos, player, player == null || !player.hasInfiniteMaterials());
        CraneDoorPlacement.SwapResult result = CraneDoorPlacement.swapRail(level, pos,
                context.getHorizontalDirection().getAxis());
        // A refused swap pays nothing: its entry goes. A swap that stood without a capturing hook was paid inside
        // setBlock already (the entry is gone, the forget is a no-op); with one it waits for the event's verdict
        // (onPlace pays, a restore forgets).
        if (result != CraneDoorPlacement.SwapResult.SWAPPED || !level.captureBlockSnapshots)
            CraneDoorPlacement.forgetSwap(level, pos);
        if (result != CraneDoorPlacement.SwapResult.SWAPPED) {
            // NOT_A_RAIL cannot happen here: isSwappableRail was checked above on the same state.
            CraneDoorPlacement.refuse(level, pos, player, result == CraneDoorPlacement.SwapResult.CLOSED_RAIL
                    ? WareworksLang.CRANE_DOOR_SILL_CLOSED_RAIL : WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
            return InteractionResult.FAIL;
        }
        stack.consume(1, player); // NeoForge puts it back if the placement event is cancelled
        return InteractionResult.SUCCESS;
    }

    /**
     * Refuses a sill outside a straight run of rails, with a message; both sides answer alike from the world. A click
     * into a cell that cannot take a block at all is left to vanilla, which refuses it without a message.
     */
    @Override
    public InteractionResult place(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!context.canPlace())
            return super.place(context);
        if (CraneDoorPlacement.straightRunAxis(level, pos, context.getHorizontalDirection().getAxis()).isEmpty()) {
            if (!level.isClientSide)
                CraneDoorPlacement.refuse(level, pos, context.getPlayer(), WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
            return InteractionResult.FAIL;
        }
        return super.place(context);
    }
}
