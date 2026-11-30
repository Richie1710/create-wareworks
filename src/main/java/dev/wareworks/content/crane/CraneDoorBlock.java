package dev.wareworks.content.crane;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;

import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Crane door part (issue #64): one layer of a crane door, stacked on a {@link CraneDoorSillBlock} or on another part.
 * <p>
 * For the game it is a closed full block at every moment ({@link Shapes#block()}, never another shape), with the same
 * physics as the sill: light passes, sky light falls through, ambient occlusion treats it as open, not pathfindable.
 * It is not waterloggable at all. {@link #AXIS} is the door's travel axis, carried by every part so a stack works
 * without a sill too; a quarter turn swaps it, a mirror keeps it. The wrench does not turn it; sneak-wrench removal
 * stays as for every Create block. Parts never fall: there is no {@code canSurvive} rule.
 * <p>
 * Its block model draws nothing: the {@link CraneDoorBlockEntity} of the stack's lowest block draws the curtains.
 */
public class CraneDoorBlock extends Block implements IWrenchable, IBE<CraneDoorBlockEntity> {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;

    public CraneDoorBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(AXIS));
    }

    /**
     * The axis of the sill or part below, so a stack keeps one axis; {@code null} (not placed) without either below.
     * {@link CraneDoorItem} tells the player why before it gets here. A Schematicannon or {@code /setblock} writes
     * states directly and is never refused.
     */
    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState below = context.getLevel().getBlockState(context.getClickedPos().below());
        if (!CraneDoorPlacement.supportsDoorPart(below))
            return null;
        return defaultBlockState().setValue(AXIS, CraneDoorPlacement.axisOf(below));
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

    /** See {@link CraneDoorSillBlock#getShadeBrightness}: a door drawn open must not darken its surroundings. */
    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        if (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90)
            return state.setValue(AXIS, state.getValue(AXIS) == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        return state;
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state;
    }

    /** The wrench does not turn a door part: its axis belongs to the line it stands on. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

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
