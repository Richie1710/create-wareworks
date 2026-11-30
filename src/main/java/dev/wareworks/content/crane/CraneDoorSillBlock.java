package dev.wareworks.content.crane;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.block.IBE;

import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Crane door sill (issue #64): a warehouse rail that is, for the game, a closed full block at every moment, and carries
 * the lowest slats of a crane door in its own cell.
 * <p>
 * Because it <b>is</b> a {@link WarehouseRailBlock}, rail discovery finds it unchanged ({@code RailNetworkScan} asks
 * {@code instanceof}); its {@link #AXIS} is the door's travel axis (cosmetic for a plain rail, meaningful here, and
 * {@code rotate} already swaps it). Everything else about it is a wall:
 * <ul>
 * <li>collision and outline are {@link Shapes#block()} in every state, so temperature mods that read shapes (Cold
 *     Sweat, Tough As Nails) and mobs see a closed cell, also at rail level, and nothing ever changes that shape;</li>
 * <li>light passes ({@code getLightBlock} 0, sky light falls through) and ambient occlusion treats it as open
 *     ({@code getShadeBrightness} 1), because the client draws the door open while a crane passes;</li>
 * <li>it is not pathfindable and never waterlogged, and the wrench never closes it (a closed sill would cut the
 *     warehouse in two); sneak-wrench removal stays as for every Create block;</li>
 * <li>{@code isRedstoneConductor} stays the default, so it conducts a strong signal like every full block.</li>
 * </ul>
 * {@link #CLOSED} and {@code WATERLOGGED} are inherited and always {@code false}: a state that arrives with either (a
 * schematic, {@code /setblock}) is cleaned on placement.
 */
public class CraneDoorSillBlock extends WarehouseRailBlock implements IBE<CraneDoorBlockEntity> {
    public CraneDoorSillBlock(Properties properties) {
        super(properties);
    }

    /**
     * Open and dry, along the straight run it lands in ({@link CraneDoorPlacement#straightRunAxis}; the look direction
     * only without connected neighbours); {@code null} (not placed) at a corner, a junction or a cross.
     * {@link CraneDoorSillItem} tells the player why before it gets here.
     */
    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Optional<Direction.Axis> axis = CraneDoorPlacement.straightRunAxis(context.getLevel(), context.getClickedPos(),
                context.getHorizontalDirection().getAxis());
        if (axis.isEmpty())
            return null;
        BlockState state = defaultBlockState().setValue(AXIS, axis.get()).setValue(CLOSED, false)
                .setValue(WATERLOGGED, false);
        return withConnections(context.getLevel(), context.getClickedPos(), state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType pathComputationType) {
        return false;
    }

    /**
     * Vanilla answers 0.2 for every block with a full collision shape, which would darken the rail bed and the floor
     * around a door that the client draws open.
     */
    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    public boolean canPlaceLiquid(@Nullable Player player, BlockGetter level, BlockPos pos, BlockState state,
                                  Fluid fluid) {
        return false;
    }

    @Override
    public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state, FluidState fluidState) {
        return false;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return Fluids.EMPTY.defaultFluidState();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos).setValue(WATERLOGGED, false);
    }

    /**
     * A sill that arrives closed or waterlogged (a schematic, {@code /setblock}) is set again as open and dry; that
     * {@code setBlock} runs this method once more with the clean state, which then fills the connection flags like
     * any rail.
     */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (!level.isClientSide && (state.getValue(CLOSED) || state.getValue(WATERLOGGED))) {
            BlockState clean = state.setValue(CLOSED, false).setValue(WATERLOGGED, false);
            level.setBlock(pos, withConnections(level, pos, clean), Block.UPDATE_ALL);
            return;
        }
        super.onPlace(state, level, pos, oldState, movedByPiston);
        // A sill over a rail: if a player's swap is waiting for exactly this, its placement stood (CraneDoorSillItem).
        if (!level.isClientSide && CraneDoorPlacement.isSwappableRail(oldState))
            CraneDoorPlacement.payOutSwap(level, pos, state);
    }

    /** A swap cancelled after the fact (the rail restored over the sill) pays nothing (CraneDoorSillItem). */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && !newState.is(this))
            CraneDoorPlacement.forgetSwap(level, pos);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** The wrench never closes a sill: a closed sill would cut the warehouse in two. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    /** The lowest block of a door stack: its {@link CraneDoorBlockEntity} draws the stack's curtains. */
    @Override
    public Class<CraneDoorBlockEntity> getBlockEntityClass() {
        return CraneDoorBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends CraneDoorBlockEntity> getBlockEntityType() {
        return WareworksBlockEntityTypes.CRANE_DOOR.get();
    }

    /** The door only animates on the client (ADR-090 D1): the server gets no ticker at all. */
    @Override
    @Nullable
    public <S extends BlockEntity> BlockEntityTicker<S> getTicker(Level level, BlockState state,
            BlockEntityType<S> type) {
        return level.isClientSide ? IBE.super.getTicker(level, state, type) : null;
    }
}
