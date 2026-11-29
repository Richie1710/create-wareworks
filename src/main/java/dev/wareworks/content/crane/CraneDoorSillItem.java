package dev.wareworks.content.crane;

import com.simibubi.create.AllSoundEvents;

import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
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
 * <li><b>Used on a rail</b> (not a sill): swaps it for a sill in one step ({@link CraneDoorPlacement#swapRail}), so the
 * warehouse never sees a gap; the rail goes back into the player's inventory and one sill is used (neither in creative).
 * A closed rail and a rail at a corner, junction or cross are refused with a message. The server decides; the client
 * only swings.</li>
 * <li><b>Placed anywhere else</b>: only into a straight run of rails ({@link CraneDoorPlacement#straightRunAxis}),
 * refused with a message at a corner, a junction or a cross.</li>
 * </ul>
 */
public class CraneDoorSillItem extends BlockItem {
    public CraneDoorSillItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!CraneDoorPlacement.isSwappableRail(level.getBlockState(pos)))
            return super.useOn(context);
        if (level.isClientSide)
            return InteractionResult.SUCCESS; // the server decides; this only swings the arm
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        if (player != null && !player.mayUseItemAt(pos, context.getClickedFace(), stack))
            return InteractionResult.FAIL;
        CraneDoorPlacement.SwapResult result = CraneDoorPlacement.swapRail(level, pos,
                context.getHorizontalDirection().getAxis());
        switch (result) {
            case CLOSED_RAIL -> {
                refuse(level, pos, player, WareworksLang.CRANE_DOOR_SILL_CLOSED_RAIL);
                return InteractionResult.FAIL;
            }
            case NOT_STRAIGHT -> {
                refuse(level, pos, player, WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
                return InteractionResult.FAIL;
            }
            case NOT_A_RAIL -> {
                return InteractionResult.FAIL;
            }
            case SWAPPED -> {
            }
        }
        ItemStack rail = new ItemStack(WareworksBlocks.WAREHOUSE_RAIL.get());
        if (player == null)
            Block.popResource(level, pos, rail);
        else if (!player.hasInfiniteMaterials())
            player.getInventory().placeItemBackInInventory(rail);
        stack.consume(1, player);
        BlockState sill = level.getBlockState(pos);
        SoundType sound = sill.getSoundType(level, pos, player);
        level.playSound(null, pos, getPlaceSound(sill, level, pos, player), SoundSource.BLOCKS,
                (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, sill));
        return InteractionResult.SUCCESS;
    }

    /** Refuses a sill outside a straight run of rails, with a message; both sides answer alike from the world. */
    @Override
    public InteractionResult place(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (CraneDoorPlacement.straightRunAxis(level, pos, context.getHorizontalDirection().getAxis()).isEmpty()) {
            if (!level.isClientSide)
                refuse(level, pos, context.getPlayer(), WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
            return InteractionResult.FAIL;
        }
        return super.place(context);
    }

    /** Server: tells the player why (action bar) and plays Create's deny sound. */
    static void refuse(Level level, BlockPos pos, Player player, String key) {
        if (player instanceof ServerPlayer serverPlayer)
            serverPlayer.displayClientMessage(WareworksLang.translateDirect(key), true);
        AllSoundEvents.DENY.playOnServer(level, pos);
    }
}
