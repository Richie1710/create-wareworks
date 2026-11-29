package dev.wareworks.content.crane;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllSoundEvents;

import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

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
        BlockState sill = WareworksBlocks.CRANE_DOOR_SILL.getDefaultState().setValue(WarehouseRailBlock.AXIS, axis.get())
                .setValue(WarehouseRailBlock.CLOSED, false).setValue(WarehouseRailBlock.WATERLOGGED, false);
        level.setBlock(pos, WarehouseRailBlock.withConnections(level, pos, sill), Block.UPDATE_ALL);
        return SwapResult.SWAPPED;
    }

    /** Server: a refused placement or swap tells the player why (action bar) and plays Create's deny sound. */
    public static void refuse(Level level, BlockPos pos, @Nullable Player player, String key) {
        if (player instanceof ServerPlayer serverPlayer)
            serverPlayer.displayClientMessage(WareworksLang.translateDirect(key), true);
        AllSoundEvents.DENY.playOnServer(level, pos);
    }
}
