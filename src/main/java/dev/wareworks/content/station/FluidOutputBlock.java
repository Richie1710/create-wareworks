package dev.wareworks.content.station;

import com.mojang.serialization.MapCodec;

import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * The fluid output (issue #77, ADR-094): fluid leaves the warehouse here without a bucket. It stands in the rack wall
 * facing the aisle like a warehouse output; every rising redstone edge orders the amount set on its box, a crane with a
 * Crane Fluid Tank pours it into the output's released tank, and the player's pump draws it off on any other face.
 * <p>
 * {@link #POWERED} stores the last seen signal exactly as on the warehouse output ({@link WarehouseOutputBlock}): placing
 * the block initialises it from the current signal ({@link #getStateForPlacement} for players, {@link #onPlace} for
 * every other placement, which keeps a stored or default state), so placing an output next to a powered block, holding
 * a signal and a chunk reload never count as a pulse. Only the rising edge reaches the block entity.
 * <p>
 * Everything else (placement facing the player, the wrench rotation, no ticker, removal) is
 * {@link WarehouseStationBlock}'s; the tanks, the filter and the amount are {@link FluidOutputBlockEntity}'s.
 */
public class FluidOutputBlock extends WarehouseStationBlock<FluidOutputBlockEntity> {
    public static final MapCodec<FluidOutputBlock> CODEC = simpleCodec(FluidOutputBlock::new);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public FluidOutputBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(POWERED, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(POWERED));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return super.getStateForPlacement(context)
                .setValue(POWERED, context.getLevel().hasNeighborSignal(context.getClickedPos()));
    }

    /**
     * A new output (not a state change of an existing one) takes the current signal into {@link #POWERED} without
     * acting, so the next unrelated neighbour update is no false rising edge (as {@code WarehouseOutputBlock#onPlace}).
     */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level.isClientSide || oldState.is(this))
            return;
        boolean powered = level.hasNeighborSignal(pos);
        if (state.getValue(POWERED) != powered)
            level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_ALL);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock, BlockPos neighborPos,
                                   boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (level.isClientSide)
            return;
        boolean powered = level.hasNeighborSignal(pos);
        if (state.getValue(POWERED) == powered)
            return;
        level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
        withBlockEntityDo(level, pos, output -> output.onRedstoneChanged(powered));
    }

    @Override
    public Class<FluidOutputBlockEntity> getBlockEntityClass() {
        return FluidOutputBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends FluidOutputBlockEntity> getBlockEntityType() {
        return WareworksBlockEntityTypes.FLUID_OUTPUT.get();
    }
}
