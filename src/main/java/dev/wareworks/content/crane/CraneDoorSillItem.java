package dev.wareworks.content.crane;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;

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
 * the sill stack back. So the rail is given back (with the place sound) only in a task after that, once the sill still
 * stands: a cancelled swap gives nothing ({@link #settleSwap}).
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
        CraneDoorPlacement.SwapResult result = CraneDoorPlacement.swapRail(level, pos,
                context.getHorizontalDirection().getAxis());
        if (result != CraneDoorPlacement.SwapResult.SWAPPED) {
            // NOT_A_RAIL cannot happen here: isSwappableRail was checked above on the same state.
            CraneDoorPlacement.refuse(level, pos, player, result == CraneDoorPlacement.SwapResult.CLOSED_RAIL
                    ? WareworksLang.CRANE_DOOR_SILL_CLOSED_RAIL : WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
            return InteractionResult.FAIL;
        }
        boolean giveBack = player == null || !player.hasInfiniteMaterials();
        stack.consume(1, player);
        MinecraftServer server = level.getServer();
        if (server == null)
            settleSwap(level, pos, player, giveBack);
        else
            server.tell(new TickTask(server.getTickCount(), () -> settleSwap(level, pos, player, giveBack)));
        return InteractionResult.SUCCESS;
    }

    /**
     * After the placement event: if the sill still stands, the swap was not cancelled, so the rail goes back (dropped
     * without a player, or if the player has left) and the place sound and game event follow.
     */
    private void settleSwap(Level level, BlockPos pos, @Nullable Player player, boolean giveBack) {
        BlockState sill = level.getBlockState(pos);
        if (!(sill.getBlock() instanceof CraneDoorSillBlock))
            return;
        if (giveBack) {
            ItemStack rail = new ItemStack(WareworksBlocks.WAREHOUSE_RAIL.get());
            if (player == null || player.isRemoved())
                Block.popResource(level, pos, rail);
            else
                player.getInventory().placeItemBackInInventory(rail);
        }
        SoundType sound = sill.getSoundType(level, pos, player);
        level.playSound(null, pos, getPlaceSound(sill, level, pos, player), SoundSource.BLOCKS,
                (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, sill));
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
