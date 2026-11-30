package dev.wareworks.content.crane;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllSoundEvents;

import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The placement rules of the crane door (issue #64, design §5.1), shared by the blocks and their items.
 * <ul>
 * <li>A sill only goes into a <b>straight</b> run of rails, and its axis is that run's, not the look direction (only a
 * sill without any connected neighbour follows the look). A neighbour counts when it really connects by the rail rules
 * ({@link WarehouseRailBlock#connectsTowards}): a closed rail or a dock facing away is no neighbour.</li>
 * <li>A sill used on an open rail replaces it in one {@code setBlock}, so the warehouse never sees a gap; a closed rail
 * is never swapped, because the sill is never closed and could silently join two warehouses.</li>
 * <li>A door part needs a sill or another part below it and copies its axis.</li>
 * </ul>
 */
public final class CraneDoorPlacement {
    /** What {@link #swapRail} did. */
    public enum SwapResult {
        SWAPPED, NOT_A_RAIL, CLOSED_RAIL, NOT_STRAIGHT
    }

    private CraneDoorPlacement() {
    }

    /** Where a swap's payout waits for its placement to stand: one level and cell. */
    private record SwapCell(Level level, BlockPos pos) {
    }

    /** A swap's payout: who swapped, and whether a rail goes back to them (not in creative). */
    private record Payout(@Nullable Player player, boolean giveBack) {
    }

    /**
     * Server thread only: swaps whose placement has not stood or fallen yet. A click settles its entry inside its own
     * call; whatever is left is cleared at the end of every server tick and when the server stops, so no level or
     * player is ever held past its tick ({@link #register}).
     */
    private static final Map<SwapCell, Payout> PENDING_PAYOUTS = new HashMap<>();

    /**
     * The axis of the straight run through {@code pos}: {@code lookAxis} without any connected (loaded) neighbour, the
     * one axis all connections lie on, or empty at a corner, a junction or a cross.
     */
    public static Optional<Direction.Axis> straightRunAxis(Level level, BlockPos pos, Direction.Axis lookAxis) {
        Set<Direction.Axis> axes = EnumSet.noneOf(Direction.Axis.class);
        BlockPos.MutableBlockPos cursor = pos.mutable();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            cursor.setWithOffset(pos, direction);
            if (level.isLoaded(cursor)
                    && WarehouseRailBlock.connectsTowards(level.getBlockState(cursor), direction.getOpposite()))
                axes.add(direction.getAxis());
        }
        if (axes.isEmpty())
            return Optional.of(lookAxis);
        if (axes.size() == 1)
            return Optional.of(axes.iterator().next());
        return Optional.empty();
    }

    /** Whether a door part may stand on {@code below}: a sill or another part. */
    public static boolean supportsDoorPart(BlockState below) {
        return below.getBlock() instanceof CraneDoorSillBlock || below.getBlock() instanceof CraneDoorBlock;
    }

    /** The door axis of a sill or a part. */
    public static Direction.Axis axisOf(BlockState doorBlock) {
        if (doorBlock.getBlock() instanceof CraneDoorSillBlock)
            return doorBlock.getValue(WarehouseRailBlock.AXIS);
        if (doorBlock.getBlock() instanceof CraneDoorBlock)
            return doorBlock.getValue(CraneDoorBlock.AXIS);
        throw new IllegalArgumentException("not a crane door block: " + doorBlock);
    }

    /** Whether {@code state} is a rail a sill can be swapped in for (open or closed), i.e. any rail but a sill. */
    public static boolean isSwappableRail(BlockState state) {
        return state.getBlock() instanceof WarehouseRailBlock && !(state.getBlock() instanceof CraneDoorSillBlock);
    }

    /**
     * Replaces the rail at {@code pos} by an open, dry sill along the straight run, in one {@code setBlock} with no air
     * in between. Gives nothing back and takes nothing: the caller does that.
     */
    public static SwapResult swapRail(Level level, BlockPos pos, Direction.Axis lookAxis) {
        BlockState rail = level.getBlockState(pos);
        if (!isSwappableRail(rail))
            return SwapResult.NOT_A_RAIL;
        if (rail.getValue(WarehouseRailBlock.CLOSED))
            return SwapResult.CLOSED_RAIL;
        Optional<Direction.Axis> axis = straightRunAxis(level, pos, lookAxis);
        if (axis.isEmpty())
            return SwapResult.NOT_STRAIGHT;
        BlockState sill = WareworksBlocks.CRANE_DOOR_SILL.getDefaultState()
                .setValue(WarehouseRailBlock.AXIS, axis.get())
                .setValue(WarehouseRailBlock.CLOSED, false).setValue(WarehouseRailBlock.WATERLOGGED, false);
        level.setBlock(pos, WarehouseRailBlock.withConnections(level, pos, sill), Block.UPDATE_ALL);
        return SwapResult.SWAPPED;
    }

    /**
     * Server: records the payout of the swap {@code player} is about to make at {@code pos} (a rail back unless
     * {@code giveBack} is false). It is paid by {@link #payOutSwap} when the sill's {@code onPlace} sees the rail it
     * replaced, which is the exact sign that the placement stood: without NeoForge's block-snapshot capture
     * {@code setBlock} runs {@code onPlace} at once; inside it (a player's click) {@code onPlaceItemIntoWorld} calls it
     * only after the {@code EntityPlaceEvent} passed, and a cancel restores the rail, which runs the sill's
     * {@code onRemove} ({@link #forgetSwap}) instead.
     */
    public static void expectSwap(Level level, BlockPos pos, @Nullable Player player, boolean giveBack) {
        PENDING_PAYOUTS.put(new SwapCell(level, pos.immutable()), new Payout(player, giveBack));
    }

    /** Server: drops the payout recorded at {@code pos}, paid or not. */
    public static void forgetSwap(Level level, BlockPos pos) {
        PENDING_PAYOUTS.remove(new SwapCell(level, pos));
    }

    /**
     * Server, from the sill's {@code onPlace} over a rail: pays the payout recorded at {@code pos}, exactly once (the
     * rail back into the player's inventory, popped into the world for a dead or removed player or without one; nothing
     * in creative), with the place sound and game event. A sill set over a rail without a recorded swap (a command, a
     * schematic) pays nothing.
     */
    public static void payOutSwap(Level level, BlockPos pos, BlockState sill) {
        Payout payout = PENDING_PAYOUTS.remove(new SwapCell(level, pos));
        if (payout == null)
            return;
        Player player = payout.player();
        if (payout.giveBack()) {
            ItemStack rail = new ItemStack(WareworksBlocks.WAREHOUSE_RAIL.get());
            if (player == null || player.isRemoved() || !player.isAlive())
                Block.popResource(level, pos, rail);
            else
                player.getInventory().placeItemBackInInventory(rail);
        }
        SoundType sound = sill.getSoundType(level, pos, player);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F,
                sound.getPitch() * 0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, sill));
    }

    /** Game bus: clears the pending payouts at the end of every server tick and when the server stops. */
    public static void register(IEventBus gameBus) {
        gameBus.addListener(ServerTickEvent.Post.class, event -> PENDING_PAYOUTS.clear());
        gameBus.addListener(ServerStoppedEvent.class, event -> PENDING_PAYOUTS.clear());
    }

    /** Server: a refused placement or swap tells the player why (action bar) and plays Create's deny sound. */
    public static void refuse(Level level, BlockPos pos, @Nullable Player player, String key) {
        if (player instanceof ServerPlayer serverPlayer)
            serverPlayer.displayClientMessage(WareworksLang.translateDirect(key), true);
        AllSoundEvents.DENY.playOnServer(level, pos);
    }
}
